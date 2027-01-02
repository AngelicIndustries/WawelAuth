"""Drive a private Forge or Fabric 1.20.1 client through two synthetic issuers with McHarness and Xvfb."""
import argparse
import base64
from contextlib import closing, contextmanager, ExitStack
import json
from pathlib import Path
import re
import select
import socket
import socketserver
import shlex
import shutil
import struct
import sqlite3
import subprocess
import threading
import time
import zlib

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

from forge import HOST, environment, read, require, stop_group, wait
from forge1201 import ALPHA, BETA, Provider, arguments, check_status, commands, fixture, join, prepare, running

VERSION = "1.20.1-forge-47.4.29"
PLAYERS = {"first": ("WaAlpha", ALPHA), "second": ("WaBeta", BETA)}


# Both issuers deliberately use the same filenames. Give each a different skin and cape.
COLORS = {"first": ("18ea7c", "dc217f"), "second": ("f58b1e", "285bf4")}


def texture_png(color, height, width=64):
    def chunk(label, data):
        return struct.pack(">I", len(data)) + label + data + struct.pack(">I", zlib.crc32(label + data))

    rows = (bytes([0]) + bytes.fromhex(color) * width) * height
    return (bytes.fromhex("89504e470d0a1a0a") + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


class LoginFixture(Provider):
    def json_response(self, value):
        body = json.dumps(value).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def properties(self, name, identity):
        route = next(key for key, player in self.server.players.items() if player == (name, identity))
        root = f"http://{HOST}:{self.server.server_port}/{route}"
        skin = {"url": root + "/skin.png"}
        if route == "second":
            skin["metadata"] = {"model": "slim"}
        payload = {"profileId": identity.hex, "profileName": name,
                   "textures": {"SKIN": skin, "CAPE": {"url": root + "/cape.png"}}}
        value = base64.b64encode(json.dumps(payload).encode())
        signature = self.server.keys[route].sign(value, padding.PKCS1v15(), hashes.SHA1())
        return [{"name": "textures", "value": value.decode(), "signature": base64.b64encode(signature).decode()}]

    def do_GET(self):
        if self.path == "/broker" and getattr(self.server, "relay", None):
            self.server.relay.broker(self)
            return
        route, _, path = self.path.lstrip("/").partition("/")
        if route in PLAYERS:
            name, uid = self.server.players[route]
            # The launcher loads account settings and a public profile before the first join.
            if path == "minecraftservices/player/attributes":
                flags = {key: {"enabled": key in ("onlineChat", "multiplayerServer")}
                         for key in ("onlineChat", "multiplayerServer", "multiplayerRealms", "telemetry", "optionalTelemetry")}
                return self.json_response({"privileges": flags, "banStatus": {"bannedScopes": {}},
                                           "profanityFilterPreferences": {"profanityFilterOn": False}})
            if path == "minecraftservices/privacy/blocklist":
                return self.json_response({"blockedProfiles": []})
            profile = f"sessionserver/session/minecraft/profile/{uid.hex}"
            if path in (profile + "?unsigned=true", profile + "?unsigned=false"):
                properties = self.properties(name, uid)
                if path.endswith("?unsigned=true"):
                    for item in properties:
                        item.pop("signature", None)
                return self.json_response({"name": name, "id": uid.hex, "properties": properties})
        if route in PLAYERS and path in ("", "skin.png", "cape.png"):
            self.server.downloads.append((route, path))
            if not path:
                pem = self.server.keys[route].public_key().public_bytes(
                    serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
                body = json.dumps({"signaturePublickey": pem.decode(), "skinDomains": [HOST]}).encode()
            else:
                cape = path == "cape.png"
                if not cape and getattr(self.server, "hold_hd_skin", None):
                    self.server.hold_hd_skin.wait(4)
                    body = texture_png(COLORS[route][0], 128, 128)
                else:
                    body = texture_png(COLORS[route][cape], 32 if cape else 64)
            self.send_response(200)
            self.send_header("Content-Type", "image/png" if path else "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if self.path.endswith("/publickeys"):
            self.json_response({"profilePropertyKeys": [], "playerCertificateKeys": []})
        elif "/hasJoined?" in self.path:
            super().do_GET()
        else:
            self.send_error(404)

    def do_POST(self):
        route = self.path.split("/")[1]
        size = int(self.headers.get("Content-Length", 0))
        if route not in PLAYERS or not 0 < size < 4096:
            self.send_error(400)
            return
        body = json.loads(self.rfile.read(size))
        name, uid = self.server.players[route]
        token = "fixture-" + route
        profile = {"name": name, "id": uid.hex}
        if self.server.renewed:
            token += "-renewed"
        if (self.path == f"/{route}/authserver/authenticate" and body.get("username") == name
                and body.get("password") == "synthetic"):
            self.server.signins += 1
            self.server.client_id = body["clientToken"]
            self.send_response(200)
            self.end_headers()
            self.wfile.write(json.dumps({"accessToken": token, "clientToken": body["clientToken"],
                                         "availableProfiles": [profile], "selectedProfile": profile,
                                         "user": {"id": uid.hex, "properties": []}}).encode())
        elif (self.path == f"/{route}/authserver/validate" and body.get("accessToken") == token
              and (not self.server.expire or self.server.renewed)):
            self.send_response(204)
            self.end_headers()
        elif (self.path == f"/{route}/authserver/refresh" and self.server.expire and not self.server.renewed
              and body.get("clientToken") == self.server.client_id and body.get("selectedProfile") == profile
              and body.get("accessToken") == token):
            self.server.renewed = True
            self.send_response(200)
            self.end_headers()
            self.wfile.write(json.dumps(dict(accessToken=token + "-renewed", clientToken=self.server.client_id,
                                             selectedProfile=profile)).encode())
        elif (self.path == f"/{route}/sessionserver/session/minecraft/join" and body.get("accessToken") == token
              and (not self.server.expire or self.server.renewed)
              and body.get("selectedProfile") == uid.hex):
            self.server.joins[(f"/{route}/sessionserver/session/minecraft/hasJoined", name, body["serverId"])] = uid
            self.send_response(204)
            self.end_headers()
        else:
            self.send_response(403)
            self.end_headers()
            self.wfile.write(b'{"error":"ForbiddenOperationException","errorMessage":"Invalid credentials"}')


def launch_args(args, game):
    # Read only public distribution metadata, assets and libraries. Never read a launcher's profiles.
    libs = args.client / "libraries"
    fabric = getattr(args, "fabric_client", False)
    if fabric:
        # The pinned server installer supplies Loader, intermediary, Mixin and ASM.
        specs = []
        options, game_args = [], []
        main, version_name = "net.fabricmc.loader.impl.launch.knot.KnotClient", "1.20.1"
    else:
        forge = json.loads((args.client / "versions" / VERSION / (VERSION + ".json")).read_text())
        specs = [(forge, libs)]
        options = [s.replace("${library_directory}", str(libs)).replace("${classpath_separator}", ":")
                   .replace("${version_name}", VERSION) for s in forge["arguments"]["jvm"]]
        main, version_name, game_args = forge["mainClass"], VERSION, forge["arguments"]["game"]
    for version in ("net.minecraft/1.20.1", "org.lwjgl3/3.3.1"):
        specs.append((json.loads((args.fjord / "meta" / (version + ".json")).read_text()), args.fjord / "libraries"))
    classpath = {}
    for spec, base in specs:
        for item in spec["libraries"]:
            if "rules" in item and not any(r.get("os", {}).get("name", "linux") == "linux" and r["action"] == "allow"
                                           for r in item["rules"]):
                continue
            group, module, version, *extra = item["name"].split(":")
            jar = "-".join([module, version, *extra]) + ".jar"
            path = base / group.replace(".", "/") / module / version / jar
            key = (group, module, *extra)
            if key not in classpath:
                require(path.is_file(), "Missing library " + jar)
                classpath[key] = str(path)
    if fabric:
        client = args.fjord / "libraries/com/mojang/minecraft/1.20.1/minecraft-1.20.1-client.jar"
        require(client.is_file(), "Missing Minecraft 1.20.1 client")
        classpath["minecraft"] = str(client)
        for group in ("net/fabricmc", "org/ow2/asm"):
            for path in sorted((libs / group).glob("*/*/*.jar")):
                module = path.parent.parent.name
                require(module not in classpath, "Use a clean Fabric installation with one version of " + module)
                classpath[module] = str(path)
        require("fabric-loader" in classpath and "intermediary" in classpath, "Missing Fabric runtime libraries")
    username, uuid, token = "WAStartup", "91fb3cbeeb1c4c1aa061d2041439ab9f", "0"
    if getattr(args, "prepare_gallery", None):
        username = "Player"
    importing = getattr(args, "import_profile", False) and args.api_hosts
    if args.api_hosts or getattr(args, "e4mc_control", False):
        if args.api_hosts or game.parents[1].name.endswith("-guest"):
            username, uuid, token = "WaBeta", BETA.hex, "fixture-second"
        for key, suffix in (("auth", "authserver"), ("account", "api"),
                            ("session", "sessionserver"), ("services", "minecraftservices")):
            options.append(f"-Dminecraft.api.{key}.host={args.launcher_root}/{suffix}")
    if getattr(args, "lan", False):
        # Forge picks the multicast group from the JVM's wildcard address.
        options.extend(["-Djava.net.preferIPv4Stack=true", "-Djava.net.preferIPv6Addresses=false"])
    if getattr(args, "fixture_trust", None):
        options.append("-Djavax.net.ssl.trustStore=" + str(args.fixture_trust))
    return [str(args.java), "-XX:ActiveProcessorCount=4", "-Xmx1700m", "-Duser.home=" + str(game.parent),
            "-Djava.io.tmpdir=" + str(game.parent), *options, "-cp", ":".join(classpath.values()), main, *game_args,
            "--version", version_name, "--gameDir", str(game), "--assetsDir", str(args.fjord / "assets"),
            "--assetIndex", "5", "--username", username, "--uuid", uuid,
            "--accessToken", token, "--userType", "mojang" if importing else "legacy", "--width", "960", "--height", "540"]


def seed_providers(defaults, providers):
    for index, provider in enumerate(providers):
        if provider["apiRoot"].startswith("http://127.0.0.1:"):
            (defaults / f"fixture-{index}.json").write_text(json.dumps(provider))


def client_config(game, args, port, providers):
    for folder in ("mods", "config/wawelauth"):
        (game / folder).mkdir(parents=True)
    if getattr(args, "fabric_client", False) and args.fabric_api:
        shutil.copyfile(args.fabric_api, game / "mods/fabric-api.jar")
    if not getattr(args, "e4mc_control", False):
        shutil.copyfile(getattr(args, "client_wa", None) or args.wa, game / "mods/wawelauth.jar")
        for jar in getattr(args, "pack_jars", ()):
            shutil.copyfile(jar, game / "mods" / jar.name)
    if providers:
        defaults = game / "config/wawelauth/default-providers"
        defaults.mkdir()
        (game / "config/wawelauth/local.json").write_text(json.dumps({"useOsConfigDir": False}))
        seed_providers(defaults, providers)
    (game / "options.txt").write_text("version:3465\nguiScale:0\nrenderDistance:3\nsimulationDistance:5\n"
                                      "maxFps:30\nenableVsync:false\nskipMultiplayerWarning:true\n"
                                      "onboardAccessibility:false\ntutorialStep:none\nlang:en_us\n")

    if getattr(args, "dedicated_local", False):
        with (game / "options.txt").open("a") as options:
            options.write("key_wawelauth.key.accountmanager:key.keyboard.k\n")
    (game / "servers.dat").write_bytes(server_list(port, old_launcher=getattr(args, "api_hosts", False) and not getattr(args, "import_profile", False)))


def server_list(port, *, old_launcher=False):
    def utf(s):
        return struct.pack(">H", len(s)) + s.encode("ascii")

    address = utf(f"{HOST}:{port}")

    def entry(name, extra=b""):
        return b"\x08" + utf("name") + utf(name) + b"\x08" + utf("ip") + address + extra + b"\0"

    entries = [entry("WA 1.20.1")]
    if old_launcher:
        # An existing explicit Launcher binding (-2) remains usable. New choices go on the first entry.
        entries.append(entry("Existing binding", b"\x08" + utf("wawelOriginalServerIp") + address
                             + b"\x01" + utf("wawelLauncher") + b"\x01"))
    return b"\x0a\0\0\x09" + utf("servers") + b"\x0a" + struct.pack(">I", len(entries)) + b"".join(entries) + b"\0"


def client_files(instance, args, port, providers):
    # McHarness expects this relative directory. The launch command selects Java 17.
    game = instance / "run/client-java25"
    if game.exists():
        require(args.accounts or args.settings or getattr(args, "import_profile", False), "unexpected existing game directory")
        (game / "logs/latest.log").replace(game / "logs/previous.log")
    else:
        client_config(game, args, port, [] if args.accounts else providers)
        if args.accounts:
            defaults = instance.parent.parent / "data/wawelauth/default-providers"
            defaults.mkdir(parents=True, exist_ok=True)
            seed_providers(defaults, providers)
        (game / "harness").mkdir()
        if getattr(args, "prepare_gallery", None):
            args.prepare_gallery(game)
    launcher = instance / "modpackw"
    launcher.write_text('#!/bin/bash\nset -e\ncd run/client-java25\n'
                        'echo "$DISPLAY" > ../../display\necho "$XAUTHORITY" > ../../auth\n'
                        'echo "staying at the main menu" > harness/log.txt\nexec '
                        + shlex.join(launch_args(args, game)) + "\n")
    launcher.chmod(0o700)
    return game


@contextmanager
def client(root, args, port, providers, label, server, log):
    instance = root / "instances" / (root.name + "-" + label)
    game = client_files(instance, args, port, providers)
    env = environment(instance)
    env["MC_HARNESS_HOME"] = str(root)
    env["XDG_DATA_HOME"] = str(root / "data")
    if args.ncr_client:
        shutil.copyfile(args.ncr_client, game / "mods/nochatreports.jar")
    if label == "host" and args.relay:
        args.relay.install(game)
    commands = instance / "empty"
    commands.touch()
    runner = subprocess.Popen([args.mcharness / "scripts/run.sh", instance.name, commands], start_new_session=True,
                              env=env, stdout=subprocess.DEVNULL)
    try:
        yield Window(args, instance, game, env, runner, server, log, label)
    finally:
        with (game / "harness/log.txt").open("a") as f:
            f.write("1 quit\n")
        try:
            runner.wait(timeout=75)
        finally:
            stop_group(runner)
    require(runner.returncode == 0, "McHarness failed")


def require_ncr(log, side):
    require("nochatreports" in read(log).lower(), side + " did not load No Chat Reports")


class Window:
    def __init__(self, args, instance, game, env, runner, server, log, label):
        client_log = game / "logs/latest.log"
        wait(lambda: "textures/atlas/mob_effects.png-atlas" in read(client_log), "client resources", runner, 90)
        if getattr(args, "fabric_client", False) and not getattr(args, "e4mc_control", False):
            require(re.search(r"Reloading ResourceManager: .*\bwawelauth\b", read(client_log)),
                    "Fabric did not load WA textures and translations")
        if args.ncr_client:
            require_ncr(client_log, "client")
        display, auth = (read(instance / name).strip() for name in ("display", "auth"))
        require(re.fullmatch(r":[1-9]\d{2,}", display) and Path(auth).is_file()
                and Path(auth).parent.name.startswith("xvfb-run."), "missing private Xvfb display")
        env = dict(env, DISPLAY=display, XAUTHORITY=auth)
        time.sleep(5)
        window = subprocess.check_output(["xdotool", "search", "--onlyvisible", "--name", "Minecraft"],
                                         env=env, text=True, timeout=5).splitlines()[-1]
        self.args, self.runner, self.client_log = args, runner, client_log
        self.log, self.server = log, server
        self.env, self.window = env, window
        self.prefix = label + "-" if args.collisions or args.lan else ""
        if getattr(args, "import_profile", False) and not (game / "logs/previous.log").exists():
            self.shot("import-offer")
            self.popup(164)
            self.click(276, 338)
            time.sleep(.8)
            self.check_color("270x24+680+6", "ffff00", "import toast title")
            self.shot("import-toast")
        if not args.worlds and not (args.lan and label == "host"):
            self.click(480, 297)
            time.sleep(2)
            self.shot("multiplayer")

    def x(self, *params):
        subprocess.run(["xdotool", "windowfocus", self.window, *params], check=True, env=self.env, timeout=6)
        time.sleep(0.25)

    def type_input(self, text):
        # Keep fixture inputs out of process arguments and subprocess failure messages.
        subprocess.run(["xdotool", "windowfocus", self.window, "type", "--file", "-"], input=text,
                       text=True, check=True, env=self.env, timeout=6)
        time.sleep(0.25)

    def click(self, left, top):
        self.x("mousemove", "--window", self.window, str(left), str(top), "click", "1")

    def shot(self, name):
        if self.args.shots:
            subprocess.run(["import", "-window", self.window, str(self.args.shots / (self.prefix + name + ".png"))],
                           check=True, env=self.env, timeout=6)

    def check_color(self, region, color, label, *, present=True, timeout=5):
        # World lighting scales the RGB values. Check the hue over a patch of the rendered player.
        target = bytes.fromhex(color)

        def visible():
            pixels = subprocess.check_output(["import", "-window", self.window, "-crop", region, "-depth", "8", "rgb:-"],
                                             env=self.env, timeout=6)
            count = sum(max(pixel) > 70 and all(abs(a / max(pixel) - b / max(target)) < 0.1
                                                for a, b in zip(pixel, target))
                        for pixel in struct.iter_unpack("BBB", pixels))
            return (count >= 100) == present

        wait(visible, label, self.runner, timeout)

    def wait_for_copy(self, provider):
        # Match a solid patch left of the label, excluding both the code and disabled button.
        def enabled():
            patch = subprocess.check_output(["import", "-window", self.window, "-crop", "4x4+578+236",
                                             "-depth", "8", "rgb:-"], env=self.env, timeout=6)
            return patch == bytes.fromhex("34383b" * 16)
        wait(enabled, provider + " device prompt", self.runner, 24)

    def chat_check(self, index, name):
        # Chat and /me carry signable text. /list is a control with no signable arguments.
        # Stock NCR 2.2.6 on the server announces both flags yet delivers these fixture messages.
        expect_rejection = self.args.chat == "required" and not self.args.ncr_server
        missing = ("The server refused to deliver an unsigned message" if self.args.ncr_client
                   else "Chat disabled due to missing profile public key")
        for line, expected in [(f"hello{index}", f"<{name}> hello{index}"),
                               (f"/me wave{index}", f"* {name} wave{index}"),
                               ("/list", f"players online: {name}")]:
            start = len(read(self.client_log))
            self.x("key", "t")
            self.x("type", "--delay", "50", line)
            self.x("key", "Return")
            denied = expect_rejection and line != "/list"
            result = missing if denied else expected
            try:
                wait(lambda: result in read(self.client_log)[start:], f"{name} chat reply: {result}", self.runner, 7)
            except TimeoutError:
                self.shot("chat-timeout")
                raise
            require((missing in read(self.client_log)[start:]) == denied, "unexpected profile key response")
            if denied:
                require(line.split()[-1] not in read(self.log), "server broadcast a rejected message")
            elif line != "/list":
                # A stock Forge server labels unsigned messages even if the NCR client logs them differently.
                server_prefix = "" if self.args.ncr_server else "[Not Secure] "
                client_prefix = "" if self.args.ncr_client or self.args.ncr_server else "[Not Secure] "
                require(server_prefix + expected in read(self.log), "unexpected server chat log")
                require(client_prefix + "[CHAT] " + expected in read(self.client_log)[start:], "unexpected client chat log")
        print("Verified", name, "chat and /me", "rejected" if expect_rejection else "delivered",
              "and /list succeeded", flush=True)
        self.shot("chat-" + str(index))

    def popup(self, top, x=230):
        # Wait for the WA border and panel at the expected row count before entering text.
        def visible():
            strip = subprocess.check_output(["import", "-window", self.window, "-crop", f"1x5+{x}+{top}",
                                             "-depth", "8", "rgb:-"], env=self.env, timeout=6)
            return strip == bytes.fromhex("666a6d" * 2 + "222426" * 3)
        try:
            wait(visible, "WA popup", self.runner, 8)
        except TimeoutError:
            self.shot("popup-timeout")
            raise

    def login_form(self, *, offline=False):
        self.popup(154 if offline else 130)

    def registration_form(self):
        self.popup(82)

    def castle(self):
        self.click(728, 108)

    def picker(self, accounts, *, external=False):
        self.castle()
        self.picker_ready(accounts, external=external)

    def join_prompt(self, accounts):
        self.click(480, 100)
        self.join_selected()
        self.picker_ready(accounts, pending=True)

    def join_selected(self):
        self.click(271, 450)

    def picker_ready(self, accounts, *, lan=False, local=False, world=False, saved=False,
                     pending=False, external=False, bound=False):
        # Only worlds add a fallback choice. The empty list reserves one row of space.
        self.account_count, self.lan_row, self.pending = accounts, lan, pending
        self.external = external
        actions = (1 + saved) if world else (1 if lan else 3) + pending + 2 * local
        self.choices = accounts + int(world)
        rows = max(1, self.choices)
        status = not world and (bound or self.args.ncr_server or (external and self.args.chat == "required"))
        height = (32 if world else 56 if status else 42) + rows * 16 + actions * 21 - 3
        top = (270 - height) // 2 * 2
        self.popup(top, 286)
        self.row_top = top + (44 if world else 64)
        self.status_y = self.row_top + rows * 32 + 12
        self.action_top = self.row_top + rows * 32 + (36 if status else 8)
        self.last_action = actions - 1

    def pick_row(self, index):
        require(0 <= index < self.choices, "picker row does not exist")
        self.click(440, self.row_top + index * 32 + 16)

    def pick_action(self, index, x=440):
        self.click(x, self.action_top + index * 42 + 18)

    def footer(self):
        if not self.args.ncr_server and self.args.chat != "required":
            return
        color = "ccfdee" if self.args.ncr_server else "ff8c30"
        y = self.status_y

        def visible():
            pixels = subprocess.check_output(["import", "-window", self.window, "-crop", f"460x18+240+{y}",
                                              "-depth", "8", "rgb:-"], env=self.env, timeout=6)
            # Font blending on the multiplayer background varies by a few RGB levels.
            target = bytes.fromhex(color)
            return sum(all(abs(a - b) <= 6 for a, b in zip(pixel, target))
                       for pixel in struct.iter_unpack("BBB", pixels)) > 50

        wait(visible, f"picker footer {color}", self.runner, 5)
        if self.account_count == 1 and self.args.shots:
            self.x("mousemove", "--window", self.window, "315", str(y + 6))
            self.shot("chat-policy")
            self.x("mousemove", "--window", self.window, "820", "185")

    def manager_login(self, name, provider, *, stay=False):
        # Fixture providers sort between Ely.by and LittleSkin, and after Offline.
        self.pick_action(0)
        self.click(240, (106, 218)[provider])
        self.click(384, 482)
        self.login_form()
        self.type_input(name)
        self.x("key", "Tab")
        if name == "WaAlpha":
            self.type_input("rejected")
            self.x("key", "Return")
            time.sleep(0.5)
            self.shot("rejected")
        self.type_input("synthetic")
        self.x("key", "Return")
        self.manager_saved(name, stay)

    def add_offline(self, name):
        self.pick_action(0)
        self.click(240, 190)
        self.click(384, 482)
        self.login_form(offline=True)
        self.type_input(name)
        self.x("key", "Return")
        self.manager_saved(name, False)

    def manager_saved(self, name, stay):
        db = self.client_log.parents[1] / "config/wawelauth/client/accounts.db"
        if self.args.accounts:
            db = self.client_log.parents[5] / "data/wawelauth/accounts.db"

        def saved():
            if not db.is_file():
                return False
            with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
                return conn.execute("SELECT 1 FROM accounts WHERE profile_name=?", (name,)).fetchone()

        wait(saved, "manager saved " + name, self.runner, 10)
        if stay:
            return
        self.click(780, 482)
        self.picker_ready(self.account_count + 1, lan=self.lan_row, pending=self.pending,
                          external=self.external)
        self.shot("saved-" + name)

    def login(self, name, provider):
        self.manager_login(name, provider)
        self.pick_row(self.account_count - 1)  # WaAlpha then WaBeta in alphabetical order.
        if not self.pending:
            self.join_selected()

    def server_events(self, text):
        log = read(self.log)
        # An integrated server's log also contains the host's incoming chat.
        if self.args.lan:
            return sum(text in line and "[Server thread/" in line for line in log.splitlines())
        return log.count(text)

    def wait_for_play(self, count):
        if getattr(self.args, "fabric_client", False):
            # Creative LAN guests have no hearts. Wait for the top edge of the vanilla hotbar.
            self.check_color("300x8+330+496", "939393", "hotbar", timeout=30)
            return
        # FML describes a Fabric peer as vanilla even when both ends have WA.
        peer = "vanilla" if getattr(self.args, "fabric", False) else "modded"
        message = f"Connected to a {peer} server"
        wait(lambda: read(self.client_log).count(message) == count, "client play", self.runner)

    def joined(self, index, name, count, route):
        try:
            wait(lambda: self.server_events(name + " joined the game") == count, name + " join", self.server, 20)
        except TimeoutError:
            self.shot("join-timeout")
            raise
        self.wait_for_play(index + 1)
        # FML can finish while mods still block the first frame. Wait for the survival HUD before F5.
        if getattr(self.args, "pack_jars", ()):
            self.check_color("162x18+298+460", "ff1313", "health bar", timeout=30)
        time.sleep(2)
        self.x("key", "F5")
        try:
            self.check_color("70x55+445+240", COLORS[route][0], name + " world skin")
            self.check_color("70x95+445+295", COLORS[route][1], name + " cape")
        finally:
            self.shot("cape-" + str(index))
        self.x("key", "F5")
        self.x("key", "F5")

    def tab(self, index, routes):
        self.x("keydown", "Tab")
        try:
            for row, route in enumerate(routes):
                self.check_color(f"300x16+330+{20 + row * 18}", COLORS[route][0], route + " tab face")
        finally:
            self.shot("play-" + str(index))
            self.x("keyup", "Tab")

    def leave_game(self):
        self.x("key", "Escape")
        # Forge inserts another row above Disconnect and Save and Quit.
        self.click(480, 364 if getattr(self.args, "fabric_client", False) else 400)

    def disconnect(self, name, count):
        self.leave_game()
        wait(lambda: self.server_events(name + " left the game") == count, name + " disconnect", self.server)
        time.sleep(0.7)
        print("Verified", name, "join", count, flush=True)

    def quit(self):
        self.x("key", "Escape")
        time.sleep(0.6)
        self.click(580, 410)


def texture_fixtures(folder):
    from PIL import Image
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "skin.png").write_bytes(texture_png(COLORS["first"][0], 64))
    frames = [Image.new("RGB", (64, 32), "#" + colors[1]) for colors in COLORS.values()]
    for ext in ("gif", "png"):
        frames[0].save(folder / ("cape." + ext), save_all=True, append_images=frames[1:], duration=450, loop=0)


def image_dialog(ui, file, save=False):
    def find():
        result = subprocess.run(["xdotool", "search", "--onlyvisible", "--name",
                                 "(Select .* Image|Choose the picture|Save the cape|Save .* [Aa]s|Save Skin)"],
                                env=ui.env, capture_output=True, text=True, timeout=4)
        return result.stdout.splitlines()
    wait(find, "native image dialog", ui.runner, 10)
    window = find()[-1]
    time.sleep(.4)
    def send(*args):
        subprocess.run(["xdotool", "windowfocus", window, *args], check=True, env=ui.env, timeout=6)
        time.sleep(.3)
    # Paste the whole absolute path on the private X display, avoiding GTK's inline completion.
    send("key", "ctrl+a" if save else "ctrl+l")
    subprocess.run(["xclip", "-selection", "clipboard"], input=str(file).encode(), env=ui.env,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=6, check=True)
    send("key", "ctrl+a", "ctrl+v")
    time.sleep(.6)
    send("key", "Return")
    time.sleep(.6)
    if window in find():
        send("key", "Return")
    wait(lambda: window not in find(), "native dialog closed", ui.runner, 7)
    ui.x("mousemove", "--window", ui.window, "460", "100")
    time.sleep(.8)

def live_textures(ui, root, port):
    """Update the synthetic fixture through its account API while the same player stays in the world."""
    import http.client
    import ssl
    from forge1201_hosted import NAME, PASSWORD
    context = ssl.create_default_context(cafile=str(root / "issuer.pem"))

    def request(method, path, body=None, **headers):
        with closing(http.client.HTTPSConnection(HOST, port, context=context, timeout=10)) as conn:
            conn.request(method, "/auth/" + path, body, headers=headers)
            response = conn.getresponse()
            data = response.read()
            require(response.status == (200 if method == "POST" else 204), f"{method} returned {response.status}")
            return json.loads(data) if data else None

    login = request("POST", "authserver/authenticate", json.dumps(dict(username=NAME, password=PASSWORD)),
                    **{"Content-Type": "application/json"})
    route = "api/user/profile/" + login["selectedProfile"]["id"] + "/"
    headers = {"Authorization": "Bearer " + login["accessToken"]}
    skin, cape = COLORS["second"]
    ui.x("key", "F5")
    try:
        for kind, color, height in [("skin", skin, 64), ("cape", cape, 32)]:
            body = (b'--wa-test\r\nContent-Disposition: form-data; name="file"; filename="fixture.png"\r\n'
                    b'Content-Type: image/png\r\n\r\n' + texture_png(color, height) + b'\r\n--wa-test--\r\n')
            request("PUT", route + kind, body, **headers, **{"Content-Type": "multipart/form-data; boundary=wa-test"})
        ui.check_color("70x55+445+240", skin, "live skin")
        ui.check_color("70x95+445+295", cape, "live cape")
        ui.shot("live-textures")

        def public(path):
            with closing(http.client.HTTPSConnection(HOST, port, context=context, timeout=10)) as conn:
                conn.request("GET", path)
                response = conn.getresponse()
                require(response.status == 200, "missing public fixture route")
                return response.read()

        info = json.loads(public("/__server-info"))
        [player] = info["server"]["connectedPlayers"]
        require(player["name"] == NAME and info["server"]["playersOnline"] == 1, "incorrect public roster")
        require(info["modlist"] and all("filename" in row for row in info["modlist"]), "missing mod list")
        require(player["avatarUrl"].startswith("/__player-avatar.png?uuid=")
                and public(player["avatarUrl"]).startswith(b"\x89PNG"), "missing Local Auth avatar")
        print("Verified public roster, mod list and avatar", flush=True)
        ui.tab("live", ["second"])
        request("DELETE", route + "cape", **headers)
        ui.check_color("70x95+445+295", cape, "removed cape", present=False)
        ui.check_color("70x55+445+240", skin, "retained skin")
        ui.shot("live-skin")
        request("DELETE", route + "skin", **headers)
        try:
            ui.check_color("70x55+445+240", skin, "removed skin", present=False)
        finally:
            ui.shot("live-reset")
    finally:
        ui.x("key", "F5")
        ui.x("key", "F5")
    require(ui.server_events(NAME + " joined the game") == 1, "unexpected reconnect")
    print("Verified live Local Auth uploads, Tab face and removal without reconnecting", flush=True)


def dedicated_account(ui):
    from forge1201_hosted import dedicated_factors
    game = ui.client_log.parents[1]
    folder = game / "art"
    folder.mkdir()
    for name, color, height in zip(("skin", "cape"), COLORS["first"], (64, 32)):
        (folder / (name + ".png")).write_bytes(texture_png(color, height))

    ui.pick_action(0)  # Manage Accounts with the newly bound local account selected.
    time.sleep(.8)
    ui.shot("dedicated-manager")
    dedicated_factors(ui)
    ui.shot("dedicated-reauthenticated")

    def stored():
        db = ui.log.parent / "config/wawelauth/data/wawelauth.db"
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute("SELECT skin_hash, cape_hash FROM profiles").fetchone()

    for index, name in enumerate(("skin", "cape")):
        ui.click((392, 450)[index], 366)
        image_dialog(ui, folder / (name + ".png"))
        ui.shot("dedicated-" + name + "-preview")
        ui.click(600, (434, 404)[index])
        wait(lambda: stored()[index], "server saved " + name, ui.server, 10)
        region = ("102x154+472+84", "26x42+664+145")[index]
        ui.check_color(region, COLORS["first"][index], "manager " + name)
        ui.shot("dedicated-" + name)
        print("Verified native", name, "upload and manager preview", flush=True)
    ui.x("key", "Escape")
    ui.picker_ready(1, local=True, external=True)
    ui.footer()


def reopen_lan(host, port, count):
    host.x("key", "Escape")
    host.click(580, 305)
    host.shot("reopen-" + str(count))
    host.click(480, 340)
    host.x("type", str(port))
    host.click(320, 503)
    wait(lambda: read(host.client_log).count("Started serving on " + str(port)) == count,
         "reopen on the original LAN port", host.runner, 10)
    time.sleep(1)


def manage_lan(host, guest, port, providers):
    relay = host.args.relay
    offset = 24 if relay else 0

    def advertised(index):
        provider = providers[index]
        check_status(port, [dict(provider, sessionServerUrl=provider["apiRoot"] + "/sessionserver")],
                     fabric=host.args.fabric_client)

    def return_as_guest(index):
        time.sleep(2)
        guest.shot("reopened-" + str(index))
        # Exercise actual play through the private relay after the initial direct LAN join.
        guest.click(480, 100 if relay else 242)
        guest.click(271, 450)
        # Discovered worlds prompt on each join. A saved relay remembers the first choice.
        if not relay or index == 1:
            guest.picker_ready(1, lan=not relay, pending=True)
            guest.pick_row(0)
        guest.joined(index, "WaBeta", index + 1, "second")

    def check_mode(value):
        start = len(read(guest.client_log))
        guest.x("key", "t")
        guest.type_input("/data get entity @s playerGameType")
        guest.x("key", "Return")
        wait(lambda: "WaBeta has the following entity data: " + str(value) in read(guest.client_log)[start:],
             "guest game mode " + str(value), guest.runner, 6)

    host.x("key", "Escape")
    host.shot("pause")
    host.click(840, 32)
    host.popup(98 - offset)
    host.shot("manage")
    if relay:
        relay.copy(host, 1)
    host.click(480, 276 + offset)  # LAN Access
    host.popup(108, 290)
    host.click(480, 212)  # Allow First
    host.click(480, 244)  # Stop allowing Second
    advertised(0)
    host.click(480, 394)
    host.popup(98 - offset)
    guest.tab(1, ["first", "second"])  # The connected guest keeps playing.
    host.click(480, 228 + offset)
    host.click(480, 228 + offset)  # Survival -> Spectator -> Creative for future joins
    host.click(480, 350 + offset)  # Enable cheats
    host.shot("changed")
    host.click(480, 276 + offset)
    host.popup(108, 290)
    host.click(480, 212)
    host.click(480, 244)
    host.click(480, 394)
    host.popup(98 - offset)
    advertised(1)
    check_mode(0)
    guest.disconnect("WaBeta", 1)
    return_as_guest(1)
    check_mode(1)
    with socket.create_connection((HOST, port), timeout=5) as pending:
        host.click(350, 402 + offset)  # Stop LAN
        wait(lambda: guest.server_events("WaBeta left the game") == 2, "guest disconnect on stop", host.runner, 10)
        require(pending.recv(1) == b"", "pending LAN connection survived shutdown")
    time.sleep(1)
    if relay:
        wait(lambda: relay.closed == 1, "e4mc relay shutdown", host.runner, 8)
    guest.shot("stopped")
    host.shot("private")
    with socket.socket() as client:
        client.settimeout(2)
        require(client.connect_ex((HOST, port)) != 0, "LAN listener still open")
    # The network namespace has no other servers. Wait longer than the 1.5 s announcement interval.
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as listener:
        listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        listener.bind(("", 4445))
        listener.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP,
                            socket.inet_aton("224.0.2.60") + socket.inet_aton("0.0.0.0"))
        require(not select.select([listener], [], [], 2.5)[0], "LAN announcements continued after stop")
    require("WaAlpha left the game" not in read(host.client_log), "host disconnected")
    reopen_lan(host, port, 3 if relay else 2)
    advertised(1)
    if relay:
        relay.check(host, 2, providers[1])
        host.x("key", "Escape")
        host.click(840, 32)
        host.popup(98 - offset)
        relay.copy(host, 2)
        host.click(592, 402 + offset)
        host.x("key", "Escape")
    guest.click(480, 328)  # Back to Server List
    return_as_guest(2)
    guest.tab(2, ["first", "second"])
    print("Verified live LAN access, stop and same-port reopen", flush=True)


def lan(host, root, args, issuer, providers):
    world = host.client_log.parents[1] / "saves/New World/wawelauth"
    host.click(480, 246)
    time.sleep(3)
    host.click(718, 128)
    host.picker_ready(0, world=True)
    host.pick_action(0)
    host.click(240, 104)
    host.click(384, 482)
    host.login_form()
    host.x("type", "WaAlpha")
    host.x("key", "Tab")
    host.x("type", "synthetic")
    host.x("key", "Return")
    host.check_color("102x154+472+84", COLORS["first"][0], "host manager skin")
    host.click(780, 482)
    host.picker_ready(1, world=True)
    host.pick_row(1)
    # Survival and cheats must stay unchanged for the permission checks. Keep slimes away from the idle host.
    host.click(480, 244)  # Normal -> Hard
    host.click(480, 244)  # Hard -> Peaceful
    host.shot("difficulty")
    host.click(480, 25)
    host.click(320, 95)
    host.click(744, 245)
    host.click(320, 505)
    wait(lambda: "WaAlpha joined the game" in read(host.client_log), "LAN host", host.runner)
    time.sleep(1.6)
    host.x("key", "Escape")
    host.click(580, 305)
    host.click(480, 50)
    host.popup(108, 290)
    # Keep only Second. In particular, the host's own provider cannot admit guests.
    for y in (180, 212, 276, 308):
        host.click(480, y)
    host.shot("access")
    host.click(480, 394)
    host.click(320, 503)
    match = wait(lambda: re.search(r"Started serving on (\d+)", read(host.client_log)),
                 "LAN publication", host.runner)
    port = int(match.group(1))
    time.sleep(1)
    if args.relay:
        args.relay.stop_during_lookup(host)
        reopen_lan(host, port, 2)
        args.relay.check(host, 1, providers[1])
    settings = json.loads((world / "world.json").read_text())
    require(settings["account"]["name"] == "WaAlpha" and settings["lanProviders"]["first"] is False,
            "world selection lost when changing LAN access")
    check_status(port, [dict(providers[1], sessionServerUrl=providers[1]["apiRoot"] + "/sessionserver")],
                 fabric=args.fabric_client)
    lookups = ["/second/sessionserver/session/minecraft/hasJoined"]
    # Vanilla would allow an unverified LAN player to proceed with a fallback profile.
    join(port, issuer, "WaAbsent", None, None, "requires a verified account", expected_paths=lookups)
    require(json.loads((world / "lan-names.json").read_text()) == [], "refused player claimed a name")
    issuer.lookups.clear()
    saved_port = args.relay.tcp if args.relay else port
    with client(root, args, saved_port, providers, "guest", host.runner, host.client_log) as guest:
        try:
            guest.click(480, 242)  # Discovered LAN row below the saved server and scanning label
            guest.click(271, 450)
            guest.picker_ready(0, lan=True, pending=True)
            guest.shot("lan-picker")
            guest.login("WaBeta", 1)
            guest.joined(0, "WaBeta", 1, "second")
            guest.tab(0, ["first", "second"])
            host.tab(0, ["first", "second"])
            saved = guest.client_log.parents[1] / "servers.dat"
            require(b"wawelAccountId" not in saved.read_bytes(), "LAN selection changed saved server bindings")
            manage_lan(host, guest, port, providers)
            guest.disconnect("WaBeta", 3)
            if args.relay:
                require(guest.server_events("WaBeta[QuicStreamAddress") == 2, "expected two relayed guest joins")
                print("Verified two e4mc guest joins and distinct copied addresses", flush=True)
            require((b"wawelAccountId" in saved.read_bytes()) == bool(args.relay),
                    "unexpected saved server binding after rejoining")
            guest.quit()
        except Exception:
            guest.shot("failure")
            host.shot("failure")
            guest.x("key", "Escape")
            guest.quit()
            raise
        finally:
            host.leave_game()
            time.sleep(2)
            host.click(580, 410)
    require(not issuer.joins and issuer.lookups == lookups * 3,
            "unexpected LAN verification route")
    names = json.loads((world / "lan-names.json").read_text())
    require([(p["id"], p["name"], p["issuer"]) for p in names] ==
            [(str(BETA), "WaBeta", providers[1]["apiRoot"] + "/sessionserver")], "wrong LAN guest ownership")


def worlds(ui):
    game = ui.client_log.parents[1]
    world = game / "saves/New World"
    settings = world / "wawelauth/world.json"
    profile = "34aa4ceb-7585-3c32-9d38-3e6e68d6a53b"  # OfflinePlayer:WorldTest
    skin = game / "green.png"
    skin.write_bytes(texture_png(COLORS["first"][0], 64))

    def joined(name, count):
        wait(lambda: read(ui.client_log).count(name + " joined the game") == count, name + " local join", ui.runner)
        time.sleep(1.5)
        if name == "WorldTest":
            ui.x("key", "F5")
            try:
                ui.check_color("50x40+455+245", COLORS["first"][0], "offline player skin")
            finally:
                ui.shot("world-player-" + str(count))
            ui.x("key", "F5", "F5")

    def command(line, expected):
        start = len(read(ui.client_log))
        ui.x("key", "t")
        ui.type_input(line)
        ui.x("key", "Return")
        wait(lambda: expected in read(ui.client_log)[start:], "command " + line, ui.runner, 6)

    def leave():
        start = len(read(ui.client_log))
        ui.leave_game()
        wait(lambda: "All dimensions are saved" in read(ui.client_log)[start:], "world save", ui.runner, 15)
        time.sleep(1)

    ui.click(480, 246)  # Fresh instance opens Create World directly.
    time.sleep(3)
    ui.click(480, 300)  # Enable commands for inventory checks.
    ui.x("mousemove", "--window", ui.window, "718", "128")
    time.sleep(.3)
    ui.shot("world-create")
    ui.click(718, 128)
    ui.picker_ready(0, world=True)
    ui.pick_action(0)
    ui.click(240, 190)
    ui.click(384, 482)
    ui.login_form(offline=True)
    ui.x("type", "WorldTest")
    ui.x("key", "Return")
    time.sleep(.6)
    ui.click(392, 366)
    image_dialog(ui, skin)
    ui.popup(68)
    ui.click(600, 434)
    ui.check_color("102x154+472+84", COLORS["first"][0], "custom offline skin")
    ui.click(780, 482)
    ui.picker_ready(1, world=True)
    ui.shot("world-picker")
    ui.pick_row(1)
    ui.check_color("24x24+706+116", COLORS["first"][0], "creation screen face")
    ui.click(480, 25)
    ui.click(320, 95)  # Flat
    ui.click(744, 245)  # No structures
    ui.click(320, 505)
    joined("WorldTest", 1)
    require(json.loads(settings.read_text())["account"] == dict(provider="Offline Account", uuid=profile,
                                                               name="WorldTest"), "wrong saved profile")
    command("/give @s emerald 7", "Gave 7 [Emerald] to WorldTest")
    leave()
    require((world / "playerdata" / (profile + ".dat")).is_file(), "missing offline player data")
    print("Verified new world, offline identity and custom skin", flush=True)

    for launcher in (True, False):
        ui.click(480, 246)
        time.sleep(.9)
        if launcher:
            ui.check_color("24x24+714+124", COLORS["first"][0], "world list face")
            ui.x("mousemove", "--window", ui.window, "726", "136")
            ui.shot("world-list")
        ui.click(726, 136)
        ui.picker_ready(1, world=True, saved=True)
        if launcher:
            ui.shot("world-saved-picker")
            ui.pick_action(1)
            ui.popup(108, 290)
            ui.shot("world-access")
            ui.click(480, 394)
            ui.picker_ready(1, world=True, saved=True)
        ui.pick_row(0 if launcher else 1)
        ui.check_color("24x24+714+124", COLORS["first"][0], "updated world list face", present=not launcher)
        ui.click(235, 130)
        joined("WAStartup" if launcher else "WorldTest", 1 if launcher else 2)
        if launcher:
            require("account" not in json.loads(settings.read_text()), "launcher did not clear selection")
            command("/data get entity @s Inventory", "WAStartup has the following entity data: []")
        else:
            command("/data get entity @s Inventory", 'id: "minecraft:emerald", Count: 7b')
        ui.shot("world-launcher" if launcher else "world-restored")
        leave()
    print("Verified launcher inventory isolation and return to WorldTest", flush=True)
    ui.click(580, 410)


def textures(ui):
    game = ui.client_log.parents[1]
    db = game / "config/wawelauth/client/accounts.db"
    folder = game / "art"
    texture_fixtures(folder)

    def selected():
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute("SELECT local_skin_path, local_skin_model, local_cape_path FROM accounts "
                                "WHERE profile_name='Preview'").fetchone()

    def drop(file):
        # Send a real text/uri-list drag from a small GTK window on McHarness's Xvfb display.
        source = """import gi, sys
gi.require_version('Gtk','3.0')
from gi.repository import Gtk, Gdk
w = Gtk.Window(title="Fixture drag")
w.move(10, 20)
w.set_decorated(False)
w.set_default_size(90, 68)
w.drag_source_set(Gdk.ModifierType.BUTTON1_MASK, [], Gdk.DragAction.COPY)
w.drag_source_add_uri_targets()
w.connect("drag-data-get", lambda _, ctx, data, info, t: data.set_uris([sys.argv[1]]))
w.show_all()
Gtk.main()"""
        with subprocess.Popen(["python3", "-c", source, file.as_uri()], env=dict(ui.env, GDK_BACKEND="x11")) as widget:
            try:
                time.sleep(.9)
                require(widget.poll() is None, "GTK drag fixture could not start")
                steps = ["mousemove", "50", "55", "mousedown", "1"]
                for i in range(1, 21):
                    steps.extend(["mousemove", str(50 + i * 25), str(55 + i * 15), "sleep", ".05"])
                ui.x(*steps, "sleep", ".2", "mouseup", "1")
            finally:
                widget.terminate()

    def animated(name, region="26x42+664+145"):
        for i, colors in enumerate(COLORS.values()):
            ui.check_color(region, colors[1], name + " frame " + str(i))
            ui.shot(name + "-" + str(i))

    ui.click(928, 30)
    ui.click(240, 190)
    ui.click(384, 482)
    ui.login_form(offline=True)
    ui.x("type", "Preview")
    ui.x("key", "Return")
    time.sleep(.6)
    ui.shot("offline")
    ui.x("mousemove", "--window", ui.window, "392", "366")
    time.sleep(.4)
    ui.shot("drop-hint")
    drop(folder / "missing.png")
    ui.shot("invalid-drop")
    drop(folder / "skin.png")
    ui.popup(180, 250)
    ui.shot("drop")
    ui.click(374, 290)
    ui.popup(68)
    ui.shot("drop-preview")
    ui.x("key", "Escape")
    require(selected()[0] is None, "drop applied before confirmation")
    ui.click(392, 366)
    image_dialog(ui, folder / "skin.png")
    ui.shot("preview-slim")
    ui.click(450, 380)
    ui.shot("preview-classic")
    ui.click(392, 380)
    ui.click(600, 434)
    wait(lambda: selected()[:2] == (str(folder / "skin.png"), "SLIM"), "slim skin saved", ui.runner, 6)
    ui.check_color("102x154+472+84", COLORS["first"][0], "applied skin")
    ui.shot("applied")
    # At this yaw the same side of the solid green head covers the patch throughout the sweep.
    # Scaling normals by the mirrored GUI transform used to make it flash between light and dark.
    samples = []
    for x in range(312, 324, 2):
        ui.x("mousemove", "--window", ui.window, str(x), "250")
        pixels = subprocess.check_output(["import", "-window", ui.window, "-crop", "8x8+516+111",
                                          "-depth", "8", "rgb:-"], env=ui.env, timeout=6)
        green = pixels[1::3]
        samples.append(sum(green) // len(green))
    require(min(samples) > 75 and max(samples) - min(samples) <= 8, f"unstable head shading: {samples}")
    ui.shot("head-side")
    ui.click(804, 238)
    ui.shot("default-elytra")
    ui.click(804, 238)
    ui.click(804, 238)
    for ext in ("gif", "png"):
        ui.click(450, 366)
        image_dialog(ui, folder / ("cape." + ext))
        ui.shot(ext + "-preview")
        if ext == "gif":
            ui.click(692, 312)
            # Sample outside the narrow cape, where only a wing can have the artwork color.
            animated("draft-elytra", "22x56+505+218")
        ui.click(600, 404)
        wait(lambda: selected()[2] == str(folder / ("cape." + ext)), "cape saved", ui.runner, 6)
        animated(ext)
        if ext == "png":
            ui.click(804, 238)
            animated("manager-elytra", "22x56+633+145")
            ui.click(804, 238)
            ui.check_color("28x44+664+144", COLORS["first"][0], "wings hidden")
            ui.click(804, 238)
        ui.click(566, 366)
        ui.shot("remove")
        ui.click(600, 306)
        wait(lambda: selected()[2] is None, "cape reset", ui.runner, 6)
    ui.click(390, 244)
    ui.shot("menu")
    ui.click(467, 346)
    ui.shot("creator")
    ui.click(237, 128)
    image_dialog(ui, folder / "cape.gif")
    time.sleep(.5)
    ui.shot("artwork")
    ui.click(235, 220)
    ui.popup(146, 586)  # The player model must stay behind the picker.
    ui.shot("color")
    ui.click(472, 214)
    ui.x("key", "ctrl+a", "BackSpace", "Return")
    ui.popup(146, 586)  # Invalid hex cannot submit, and the editor must keep focus.
    ui.type_input("0000ff")
    swatch = "30x16+594+206"
    ui.check_color(swatch, "0000ff", "edited color")
    ui.click(608, 174)
    for row, end, expected in ((250, 630, "ff00ff"), (314, 310, "ff0000")):
        ui.x("mousemove", "--window", ui.window, "460", str(row), "mousedown", "1")
        ui.x("mousemove", "--window", ui.window, str(end), str(row), "mouseup", "1")
        ui.check_color(swatch, expected, "RGB slider drag")
    ui.click(461, 282)
    ui.shot("rgb")
    ui.click(579, 364)
    ui.click(257, 264)
    ui.shot("scaled")
    ui.click(850, 346)
    animated("creator-elytra", "28x78+726+207")
    ui.click(112, 310)
    ui.check_color("28x78+726+207", "ff7500", "plain wings")
    ui.shot("plain-elytra")
    ui.click(112, 310)
    ui.click(482, 446)
    image_dialog(ui, folder / "result.png", save=True)
    from PIL import Image
    result = folder / "result.png"
    wait(result.is_file, "creator export", ui.runner, 8)
    with Image.open(result) as image:
        require(image.n_frames == 2 and image.width > 64, "incorrect animated export")
    ui.click(668, 446)
    wait(lambda: selected()[2] is not None, "creator applied", ui.runner, 8)
    ui.shot("created")
    ui.x("key", "Escape")
    time.sleep(.5)
    ui.shot("back")
    ui.click(508, 366)
    ui.x("key", "Escape")
    require(selected()[0] is not None, "cancel reset cleared skin")
    ui.click(508, 366)
    ui.click(600, 306)
    wait(lambda: selected()[0] is None, "skin reset", ui.runner, 6)
    ui.x("key", "Escape")
    ui.x("key", "Escape")
    time.sleep(.6)
    ui.click(580, 412)


def manager_settings(ui, capture_menu=False):
    ui.click(928, 30)
    ui.click(390, 244)
    if capture_menu:
        ui.shot("menu")
    ui.click(467, 314)
    ui.popup(38)


def settings(ui, shared):
    folder = ui.client_log.parents[1] / "config/wawelauth"
    config = folder / "local.json"
    original = config.read_bytes()
    manager_settings(ui, capture_menu=True)
    ui.shot("config")
    ui.click(665, 108)
    ui.click(665, 156)
    ui.x("mousemove", "730", "450")
    ui.shot("pending")
    ui.click(480, 416)
    ui.popup(70)
    ui.shot("credential-rules")
    ui.x("key", "ctrl+a")
    ui.type_input("example")
    ui.x("key", "Return")
    ui.type_input("[")
    ui.click(640, 432)
    ui.popup(70)
    ui.shot("invalid")
    ui.click(480, 432)  # Restore credential defaults in the editor.
    ui.click(640, 432)
    ui.popup(38)
    ui.click(358, 464)
    require(config.read_bytes() == original, "Cancel wrote settings")
    ui.x("key", "Escape")
    if ui.args.fabric_client:
        # Fabric Loader has no Mods screen. Reopen from the multiplayer manager.
        manager_settings(ui)
    else:
        ui.x("key", "Escape")
        time.sleep(.7)
        ui.click(380, 343)  # Mods
        ui.click(110, 190)  # Wawel Auth
        ui.shot("mods")
        ui.click(105, 457)
        ui.popup(38)
        ui.shot("mods-config")
    ui.click(665, 108)
    ui.click(665, 156)
    ui.click(480, 272)
    ui.popup(70)
    ui.type_input("example")
    ui.click(640, 432)
    ui.popup(38)
    require(config.read_bytes() == original, "rule editor saved an unfinished draft")
    ui.click(600, 464)
    saved = json.loads(config.read_text())
    require(saved["debugMode"] and saved["useOsConfigDir"] and
            saved["providerRules"] == {"disableSkinUpload": ["example"]}, "wrong settings after save")
    if not ui.args.fabric_client:
        ui.click(580, 505)
        ui.click(480, 297)
        time.sleep(1)
        ui.click(928, 30)
    ui.click(240, 190)  # Offline
    ui.click(384, 482)
    ui.login_form(offline=True)
    ui.type_input("SettingsTest")
    ui.x("key", "Return")
    time.sleep(.5)
    require(not shared.exists(), "switched stores before restart")
    ui.x("key", "Escape")
    ui.quit()
    print("Verified settings, invalid line, reset, cancel and save")


def settings_restart(ui, shared):
    folder = ui.client_log.parents[1] / "config/wawelauth"
    for db, count in ((folder / "client/accounts.db", 1), (shared, 0)):
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            require(conn.execute("SELECT count(*) FROM accounts").fetchone()[0] == count,
                    "unexpected account movement across restart")
    manager_settings(ui)
    ui.shot("restarted")
    ui.click(480, 320)
    ui.popup(70)
    ui.shot("file-typo")
    ui.click(480, 432)
    ui.click(640, 432)
    ui.popup(38)
    ui.click(480, 272)
    ui.popup(70)
    ui.shot("saved-rule")
    ui.click(480, 432)
    ui.click(640, 432)
    ui.popup(38)
    ui.click(600, 464)
    saved = json.loads((folder / "local.json").read_text())
    require(saved["debugMode"] and saved["useOsConfigDir"] and not saved.get("providerRules"),
            "reset did not remove the override")
    ui.x("key", "Escape")
    ui.quit()
    print("Verified separate account stores after restart and reset of saved rule")


def manager(ui, issuer):
    # Query only counts in this replay's disposable instance. Never open the OS account store.
    db = ui.client_log.parents[1] / "config/wawelauth/client/accounts.db"

    def count(query):
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute(query).fetchone()[0]

    accounts = "SELECT count(*) FROM accounts"
    review = "SELECT count(*) FROM providers WHERE name='Review'"
    renamed = "SELECT count(*) FROM providers WHERE name='Renamed'"

    def spinner():
        pixels = subprocess.check_output(["import", "-window", ui.window, "-crop", "14x14+420+236",
                                          "-depth", "8", "rgb:-"], env=ui.env, timeout=6)
        return {i for i, pixel in enumerate(struct.iter_unpack("BBB", pixels)) if min(pixel) > 245}

    ui.picker(0)
    issuer.hold_hd_skin = threading.Event()
    try:
        ui.manager_login("WaAlpha", 0, stay=True)
        first = wait(spinner, "texture spinner", ui.runner, 3)
        ui.shot("loading")
        wait(lambda: spinner() - first, "spinner animation", ui.runner, 2)
    finally:
        issuer.hold_hd_skin.set()
    ui.x("mousemove", "--window", ui.window, "800", "90")
    ui.check_color("102x154+472+84", COLORS["first"][0], "HD preview skin")
    wait(lambda: not spinner(), "spinner hidden", ui.runner, 4)
    ui.shot("logo-tooltip")
    ui.x("mousemove", "--window", ui.window, "442", "312")
    ui.shot("uuid-tooltip")
    ui.x("mousemove", "--window", ui.window, "522", "118")
    try:
        ui.check_color("102x154+472+84", COLORS["first"][0], "preview skin")
        ui.check_color("28x26+664+102", COLORS["first"][0], "adult model above cape")
        ui.check_color("102x154+630+84", COLORS["first"][1], "preview cape")
    finally:
        ui.shot("manager")
    # The floating player stays full brightness and the panorama shows through around it.
    toggle = subprocess.check_output(["import", "-window", ui.window, "-crop", "44x44+782+216",
                                      "-depth", "8", "rgb:-"], env=ui.env, timeout=6)
    pixels = list(struct.iter_unpack("BBB", toggle))
    require(pixels.count((52, 56, 59)) < 100 and pixels.count((176, 176, 183)) > 20,
            "preview toggle has a solid button background or tinted icon")
    ui.click(390, 244)
    ui.popup(262, 388)
    ui.shot("manager-menu")
    ui.x("key", "Escape")
    # Editing a different provider leaves the selected account visible and inactive behind it.
    ui.click(142, 78)  # Ely.by
    ui.popup(184)
    ui.shot("managed-provider")
    ui.check_color("92x78+478+100", COLORS["first"][0], "player behind provider settings")
    ui.click(355, 316)  # Replace the dialog, keeping the same manager backdrop.
    ui.popup(62)
    ui.shot("managed-proxy")
    ui.check_color("92x146+478+100", COLORS["first"][0], "preview covered by proxy dialog", present=False)
    ui.x("key", "Escape")
    ui.check_color("102x154+472+84", COLORS["first"][0], "return from provider proxy")
    ui.click(804, 238)
    ui.check_color("22x56+633+145", COLORS["first"][1], "signed cape on elytra")
    ui.shot("signed-elytra")
    ui.click(804, 238)
    ui.check_color("28x44+664+144", COLORS["first"][0], "cape hidden")
    ui.click(804, 238)
    ui.check_color("28x44+664+144", COLORS["first"][1], "cape restored")
    ui.click(464, 482)
    ui.popup(164)  # One additional line for the provider session warning
    ui.shot("remove-online")
    ui.x("key", "Escape")
    require(count(accounts) == 1, "cancel removed online account")
    ui.click(240, 190)  # Offline
    ui.click(384, 482)
    ui.shot("offline-form")
    ui.login_form(offline=True)
    ui.x("type", "Preview")
    ui.x("key", "Return")
    time.sleep(.5)
    ui.shot("offline-account")
    wait(lambda: count(accounts) == 2, "offline account not added", ui.runner, 5)
    ui.click(424, 482)
    ui.shot("remove")
    ui.popup(176)
    ui.x("key", "Return")
    ui.popup(176)
    ui.x("key", "Escape")
    require(count(accounts) == 2, "cancel removed account")
    ui.click(424, 482)
    ui.popup(176)
    ui.click(600, 325)
    time.sleep(.5)
    ui.shot("removed")
    wait(lambda: count(accounts) == 1, "offline account not removed", ui.runner, 5)
    ui.click(236, 250)
    ui.popup(154, 250)
    ui.x("type", "Review")
    ui.x("key", "Tab")
    ui.x("type", f"http://127.0.0.1:{issuer.server_port}/first")
    ui.click(600, 348)
    time.sleep(.8)
    ui.shot("review")
    require(count(review) == 0, "discovery saved an unconfirmed provider")
    ui.x("key", "Return")
    require(count(review) == 0, "Enter trusted a provider")
    ui.click(600, 332)
    wait(lambda: count(review) == 1, "provider not saved", ui.runner, 5)
    ui.click(142, 218)
    ui.shot("edit")
    ui.popup(144)
    ui.x("key", "ctrl+a")
    ui.x("type", "Renamed")
    ui.click(318, 358)
    ui.shot("renamed")
    wait(lambda: count(renamed) == 1 and count(review) == 0, "provider not renamed", ui.runner, 5)
    ui.popup(144)
    ui.click(610, 310)
    ui.popup(178)
    ui.shot("delete")
    # The underlying EditBox must not bleed through the confirmation above the warning.
    gap = subprocess.check_output(["import", "-window", ui.window, "-crop", "76x6+224+234",
                                   "-depth", "8", "rgb:-"], env=ui.env, timeout=6)
    require(gap == bytes.fromhex("222426") * (76 * 6), "provider name visible through confirmation")
    ui.x("key", "Escape")
    ui.popup(144)
    require(count(renamed) == 1, "cancel removed provider")
    ui.click(610, 310)
    ui.popup(178)
    ui.click(600, 325)
    wait(lambda: count(renamed) == 0 and count(accounts) == 1, "provider removal failed", ui.runner, 5)
    ui.x("key", "Escape")
    ui.picker_ready(1)
    ui.pick_action(0)
    time.sleep(.6)
    ui.shot("bound")
    ui.check_color("102x154+472+84", COLORS["first"][0], "unchanged account selection")
    ui.x("key", "Escape")
    ui.picker_ready(1)
    # Home reaches the first saved account. Shift+Enter edits without joining.
    ui.x("key", "Home", "shift+Return")
    ui.check_color("102x154+472+84", COLORS["first"][0], "keyboard edit opens the selected provider")
    ui.x("key", "Escape")
    ui.picker_ready(1)
    ui.x("key", "Escape")
    require(not issuer.joins and " joined the game" not in read(ui.log), "manager triggered a join")
    ui.quit()


def proxies(ui, port, issuer):
    # The fixture can only reach the test's own game port. Provider probes receive a canned reply.
    class Endpoint(socketserver.StreamRequestHandler):
        def handle(self):
            self.request.settimeout(8)
            first = self.rfile.readline(512)
            if not first:
                return  # TCP reachability check
            while self.rfile.readline(2048) not in (b"", b"\r\n"):
                pass
            if first.startswith(f"GET http://{HOST}:{issuer.server_port}/first".encode()):
                self.server.provider = True
                self.wfile.write(b"HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n")
                return
            if first != f"CONNECT {HOST}:{port} HTTP/1.1\r\n".encode():
                print("Unexpected loopback fixture destination", first.split()[:2], flush=True)
                return
            self.server.tunnels += 1
            print("Loopback game connection", self.server.tunnels, flush=True)
            if self.server.reject:
                self.wfile.write(b"HTTP/1.1 403 Forbidden\r\n\r\n")
                return
            with socket.create_connection((HOST, port), timeout=5) as game:
                self.wfile.write(b"HTTP/1.1 200 OK\r\n\r\n")
                while True:
                    ready, _, _ = select.select([self.request, game], [], [], 15)
                    if not ready:
                        return
                    for source in ready:
                        data = source.recv(65536)
                        if not data:
                            return
                        (game if source is self.request else self.request).sendall(data)

    with socketserver.ThreadingTCPServer((HOST, 0), Endpoint) as endpoint:
        endpoint.provider = endpoint.reject = False
        endpoint.tunnels = 0
        worker = threading.Thread(target=endpoint.serve_forever, daemon=True)
        worker.start()
        try:
            def configure(game):
                ui.popup(62)
                if game:
                    ui.x("type", HOST)
                    ui.x("key", "Tab")
                    ui.x("type", str(endpoint.server_address[1]))
                else:
                    ui.x("type", f"{HOST}:{endpoint.server_address[1]}")
                ui.click(320, 176)  # enabled
                if game:
                    ui.click(624, 176)  # SOCKS to HTTP
                ui.click(268, 438)  # Test
                wait(lambda: endpoint.tunnels if game else endpoint.provider, "test through proxy", ui.runner, 6)
                time.sleep(.5)
                ui.shot("server-proxy" if game else "provider-proxy")
                ui.click(408, 438)  # Apply

            ui.click(928, 30)
            ui.click(144, 105)  # First
            ui.popup(184)
            ui.click(355, 316)
            configure(False)
            db = ui.client_log.parents[1] / "config/wawelauth/client/accounts.db"

            def provider():
                with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
                    return conn.execute("SELECT proxy_enabled, proxy_port FROM providers WHERE name='First'").fetchone()

            require(provider() == (1, endpoint.server_address[1]), "provider proxy not saved")
            ui.click(320, 176)
            ui.click(408, 438)
            require(provider()[0] == 0, "provider proxy not disabled")
            ui.click(695, 438)
            ui.x("key", "Escape")
            ui.picker(0)
            ui.pick_action(1)
            configure(True)
            require(b"wawelServerProxy" in (db.parents[3] / "servers.dat").read_bytes(), "server proxy not saved")
            # The parent server list can refresh the badge as soon as Apply changes the route.
            # Check each action against its own starting point, independent of background pings.
            before = endpoint.tunnels
            ui.click(695, 438)
            ui.picker_ready(0)
            wait(lambda: endpoint.tunnels > before, "picker using saved route", ui.runner, 6)
            before = endpoint.tunnels
            ui.manager_login("WaAlpha", 0)
            wait(lambda: endpoint.tunnels > before, "picker refresh after managing accounts", ui.runner, 6)
            ui.pick_row(0)
            before = endpoint.tunnels
            ui.join_selected()
            ui.joined(0, "WaAlpha", 1, "first")
            require(endpoint.tunnels == before + 1, "game did not use saved route")
            before = endpoint.tunnels
            ui.disconnect("WaAlpha", 1)
            wait(lambda: endpoint.tunnels > before, "server badge through saved route", ui.runner, 6)
            ui.x("mousemove", "--window", ui.window, "728", "108")
            time.sleep(.5)
            ui.shot("proxy-castle")
            before = endpoint.tunnels
            endpoint.reject = True
            ui.click(480, 100)
            ui.click(271, 450)
            wait(lambda: endpoint.tunnels > before, "proxy refusal", ui.runner, 6)
            time.sleep(2)
            ui.shot("proxy-refused")
            require(read(ui.log).count(" joined the game") == 1, "proxy refusal fell back to direct join")
            ui.click(480, 328)  # Back to Server List
            ui.quit()
        finally:
            endpoint.shutdown()
            worker.join()


def drive(ui, args, issuer):
    for index, (name, count) in enumerate([("WaAlpha", 1), ("WaBeta", 1), ("WaAlpha", 2)]):
        if index < 2:
            ui.x("mousemove", "--window", ui.window, "728", "108")
            ui.shot(f"castle-{index}")
            ui.x("keydown", "Shift_L")
            ui.shot(f"castle-details-{index}")
            ui.x("keyup", "Shift_L")
        before = list(issuer.downloads)
        ui.picker(index, external=index > 0)
        if index:
            ui.footer()
        if index == 0:
            ui.x("key", "Escape")
            ui.join_prompt(0)
            ui.x("key", "Home", "Return")  # An empty picker must not silently choose the launcher.
            ui.picker_ready(0, pending=True)
            ui.shot("join-cancel")
            ui.pick_action(ui.last_action)
            saved = (ui.client_log.parents[1] / "servers.dat").read_bytes()
            require(b"wawelAccountId" not in saved and b"wawelLauncher" not in saved, "cancel bound an identity")
            ui.join_prompt(0)
            ui.login(name, 0)
        elif index == 1:
            ui.login(name, 1)
        else:
            ui.pick_row(0)
            ui.join_selected()
        route = "second" if index == 1 else "first"
        ui.joined(index, name, count, route)
        ui.tab(index, [route])
        if args.chat:
            ui.chat_check(index, name)
        ui.disconnect(name, count)
        if index == 2:
            require(issuer.downloads == before, "cached rejoin fetched provider metadata or textures again")
    saved = ui.client_log.parents[1] / "servers.dat"
    require(b"wawelAccountId" in saved.read_bytes(), "no binding before Shift-click")
    ui.x("mousemove", "--window", ui.window, "676", "108", "keydown", "Shift_L")
    ui.shot("account-clear")
    ui.x("click", "1", "keyup", "Shift_L")
    wait(lambda: b"wawelAccountId" not in saved.read_bytes(), "Shift-click clear binding", ui.runner, 6)
    ui.x("mousemove", "--window", ui.window, "728", "108")
    ui.shot("castle-cleared")
    ui.quit()


def imported_profile(root, args, issuer, port, providers, server, log):
    for number in (1, 2):
        with client(root, args, port, providers, "first", server, log) as ui:
            game = ui.client_log.parents[1]
            try:
                if number == 1:
                    ui.join_prompt(1)
                    ui.shot("import-picker")
                    ui.pick_row(0)
                else:
                    ui.click(480, 100)
                    ui.join_selected()
                ui.joined(0, "WaBeta", number, "second")
                ui.tab(number, ["second"])
                ui.disconnect("WaBeta", number)
                saved = (game / "servers.dat").read_bytes()
                require(b"wawelLauncher" not in saved and b"wawelAccountId" in saved and str(BETA).encode() in saved,
                        "import must bind the saved profile")
                require(issuer.signins == 0, "unexpected provider sign-in during import")
                client_log = read(ui.client_log)
                require("Failed to verify authentication" not in client_log
                        and "Couldn't look up profile properties" not in client_log,
                        "launcher failed to load its account or public profile from the fixture")
                with closing(sqlite3.connect((game / "config/wawelauth/client/accounts.db").as_uri() + "?mode=ro",
                                             uri=True)) as db:
                    require(db.execute("SELECT profile_name FROM accounts").fetchall() == [("WaBeta",)],
                            "import created duplicate profiles")
            except Exception:
                ui.shot("import-last")
                raise
            ui.quit()
    # Same game directory with a different, offline launch. Keep the binding but refuse to use it.
    offline = argparse.Namespace(**vars(args))
    offline.api_hosts = False
    with client(root, offline, port, providers, "first", server, log) as ui:
        try:
            ui.click(480, 100)
            ui.join_selected()
            ui.picker_ready(1, pending=True, bound=True)
            ui.pick_row(0)
            ui.check_color(f"460x18+240+{ui.status_y}", "ff5555", "missing launcher warning")
            ui.shot("import-inactive")
            ui.x("mousemove", "--window", ui.window, "430", str(ui.status_y + 5))
            ui.shot("import-inactive-detail")
            ui.x("key", "Escape")
            require((game / "servers.dat").read_bytes() == saved, "inactive profile changed saved binding")
            require(read(log).count(" joined the game") == 2 and not issuer.signins, "unexpected third login")
        except Exception:
            ui.shot("import-last")
            raise
        ui.quit()
    print("Verified import, direct rejoin after restart and inactive launcher handling", flush=True)


def launcher_hosts(ui, issuer):
    # Only the second saved entry has a pre-existing Launcher binding. Leave it intact for the return trip.
    for index, (route, count) in enumerate((("second", 1), ("first", 1), ("second", 2))):
        if index == 1:
            ui.picker(0)
            ui.login("WaAlpha", 0)
        else:
            ui.click(480, 172)
            if index == 2:
                ui.shot("back-to-launcher")
            ui.join_selected()
        name = PLAYERS[route][0]
        ui.joined(index, name, count, route)
        ui.tab(index, [route])
        ui.disconnect(name, count)
    require(issuer.signins == 1, "unexpected password sign-in during launcher switch")
    db = ui.client_log.parents[1] / "config/wawelauth/client/accounts.db"
    with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
        require(conn.execute("SELECT profile_name FROM accounts").fetchall() == [("WaAlpha",)],
                "launcher account was imported")
    # The same profile saved in WA must appear as an ordinary account after WaAlpha.
    ui.picker(1, external=True)
    ui.footer()
    ui.manager_login("WaBeta", 1)
    require(issuer.signins == 2, "missing explicit launcher profile sign-in")
    ui.check_color(f"16x16+296+{ui.row_top + 40}", COLORS["second"][0], "saved WaBeta face")
    ui.shot("saved-launcher-profile")
    ui.pick_row(1)
    saved = (ui.client_log.parents[1] / "servers.dat").read_bytes()
    require(saved.count(b"wawelLauncher") == 1 and saved.count(b"wawelAccountId") == 1
            and str(BETA).encode() in saved, "saving WaBeta changed the old binding or chose Launcher")
    ui.quit()


def check_chat(clients):
    names = ", ".join(name for _, name, _ in clients)
    for ui, name, route in clients:
        for line in ("hello" + route, "/list"):
            ui.x("key", "t")
            ui.x("type", "--delay", "50", line)
            ui.x("key", "Return")
        for viewer, _, _ in clients:
            wait(lambda: f"<{name}> hello{route}" in read(viewer.client_log), "peer chat " + name, viewer.runner, 8)
        wait(lambda: "players online: " + names in read(ui.client_log), "player names in /list", ui.runner, 8)


def check_collision_views(clients, server):
    # The single bedrock layer ends at y=-63. Face the other player, then show their back.
    def pose(first_yaw, second_yaw):
        server.stdin.write(f"tp WaAlpha 0.5 -63 0.5 {first_yaw} 0\ntp WaAlpha_2 0.5 -63 4.5 {second_yaw} 0\n")
        server.stdin.flush()
        time.sleep(1)

    server.stdin.write("time set noon\nweather clear\n")
    pose(0, 180)
    for ui, name, route in clients:
        other = "second" if route == "first" else "first"
        try:
            ui.check_color("44x90+458+288", COLORS[other][0], name + " sees " + other)
        finally:
            ui.shot("peer")
        ui.tab(0, ["first", "second"])
    for ui, name, route in clients:
        other, yaw = ("second", 0) if route == "first" else ("first", 180)
        pose(yaw, yaw)
        try:
            ui.check_color("44x90+458+288", COLORS[other][1], name + " sees " + other + " cape")
        finally:
            ui.shot("peer-cape")
    pose(0, 180)
    check_chat(clients)
    for ui, _, _ in clients:
        ui.shot("chat")


def collide(first, second, server):
    clients = [(first, "WaAlpha", "first"), (second, "WaAlpha_2", "second")]
    for ui, name, route in clients:
        ui.picker(0)
        ui.login("WaAlpha", 0 if route == "first" else 1)
        ui.joined(0, name, 1, route)

    check_collision_views(clients, server)
    # Completing the original name must address the other provider, even though our own
    # assigned name is the literal username. Exercise the client parser as well as the server.
    first.x("key", "t")
    first.x("type", "--delay", "50", "/msg WaAlpha@s")
    time.sleep(0.7)
    first.shot("qualified-completion")
    first.x("key", "Tab")
    first.x("type", "--delay", "50", " wa-qualified-message")
    first.x("key", "Return")
    wait(lambda: "wa-qualified-message" in read(second.client_log), "provider-qualified /msg", second.runner, 8)

    # Exercise vanilla's automatic XP criterion and team selectors with both original names online.
    def console(*lines):
        return commands(server, first.log, *lines)

    # The xp criterion tracks totalExperience. Vanilla's "set points" only changes level progress.
    console("team add primary", "team add suffix", "team join primary WaAlpha", "team join suffix WaAlpha_2",
            "scoreboard objectives add WaXP xp", "experience add WaAlpha@First 3 points", "experience add WaAlpha@Second 5 points",
            "op WaAlpha_2")
    ops = first.log.parent / "ops.json"
    require([(row["uuid"], row["name"]) for row in json.loads(ops.read_text())] == [(str(BETA), "WaAlpha_2")],
            "wrong live operator")
    console("deop WaAlpha_2")
    require(not json.loads(ops.read_text()), "live operator was not removed")

    def assigned_score(team, value):
        check = f"execute as @a[team={team}] if score @s WaXP matches {value} run say wa-score-ok"
        wait(lambda: "wa-score-ok" in console(check), f"{team} XP and team", server, 5)

    assigned_score("primary", 3)
    assigned_score("suffix", 5)
    for ui, name, _ in clients:
        ui.disconnect(name, 1)
    first.quit()
    second.picker(1)
    second.shot("remembered")
    second.x("key", "Escape")
    second.join_selected()
    second.joined(1, "WaAlpha_2", 2, "second")
    second.tab(1, ["second"])
    assigned_score("suffix", 5)
    print("Verified live suffix moderation, separate automatic scores and team on rejoin", flush=True)
    second.disconnect("WaAlpha_2", 2)
    second.quit()


def local_providers(issuer, collisions=False):
    issuer.players = dict(PLAYERS)
    if collisions:
        issuer.players["second"] = ("WaAlpha", BETA)
    issuer.keys = {key: rsa.generate_private_key(public_exponent=65537, key_size=2048) for key in PLAYERS}
    issuer.downloads = []
    issuer.signins = 0
    issuer.expire = issuer.renewed = False
    providers = [dict(name=key.capitalize(), apiRoot=f"http://{HOST}:{issuer.server_port}/{key}") for key in PLAYERS]
    return providers, [dict(p, sessionServerUrl=p["apiRoot"] + "/sessionserver") for p in providers]


def browser_providers():
    directory = Path(__file__).resolve().parents[2] / "src/main/resources/assets/wawelauth/default-providers"
    providers = []
    for slug in ("elyby", "littleskin"):
        data = json.loads((directory / (slug + ".json")).read_text())
        providers.append(dict(name=data["name"], apiRoot=data["apiRoot"]))
    return providers, [dict(p, sessionServerUrl=p["apiRoot"] + "/sessionserver") for p in providers]


def browser_prompts(root, args):
    providers, servers = browser_providers()
    port = prepare(root, args, servers, gui=True)
    with running(root, args.java, 1) as (server, log):
        check_status(port, servers, fabric=args.fabric)
        with client(root, args, port, providers, "browser", server, log) as ui:
            ui.picker(0)
            ui.shot("providers")
            for index, provider in enumerate(providers):
                ui.pick_action(0)
                ui.click(240, 78 + index * 28)
                ui.click(384, 482)
                ui.popup(142)
                # Sample the active Copy button, never the code. No screenshots while the form is open.
                ui.wait_for_copy(provider["name"])
                ui.click(345, 358)
                ui.x("key", "Escape")
                ui.picker_ready(0)
                print("Verified", provider["name"], "device prompt and cancellation", flush=True)
            ui.shot("cancelled")
            ui.x("key", "Escape")
            ui.quit()
    require(json.loads((root / "world/data/wawelauth-names.json").read_text()) == [], "unexpected admission")


def shared_accounts(root, args, issuer, port, providers, server, log, secure_chat):
    def launch(label):
        return client(root, args, port, providers, label, server, log)

    def verify_join(ui, index):
        game = ui.client_log.parents[1]
        ui.joined(0, "WaAlpha", index + 1, "first")
        ui.tab(0, ["first"])
        ui.disconnect("WaAlpha", index + 1)
        require(issuer.signins == 1 and issuer.renewed == (index > 0), "unexpected sign-in or renewal count")
        require((root / "data/wawelauth/accounts.db").is_file(), "account store missing")
        saved = (game / "servers.dat").read_bytes()
        require(b"wawelAccountId" in saved and b"wawelLauncher" not in saved
                and b"fixture-first" not in saved and b"synthetic" not in saved,
                "invalid server binding")

    issuer.expire = False
    with launch("saved") as ui:
        ui.prefix = "0-"
        ui.picker(0)
        ui.login("WaAlpha", 0)
        verify_join(ui, 0)
        ui.quit()

    issuer.expire = True
    with launch("saved") as first:
        first.prefix = "1-"
        wait(lambda: issuer.renewed, "startup renewal before rejoining", first.runner, 8)
        first.click(480, 100)
        first.join_selected()
        verify_join(first, 1)
        first.x("key", "Escape")  # Leave this game at the title screen while the other instance deletes the account.

        with launch("other") as ui:
            ui.prefix = "2-"
            game = ui.client_log.parents[1]
            ui.join_prompt(1)
            ui.shot("shared")
            saved = (game / "servers.dat").read_bytes()
            require(b"wawelAccountId" not in saved and b"wawelLauncher" not in saved, "binding leaked")
            ui.pick_row(0)
            verify_join(ui, 2)
            ui.check_color("20x20+676+98", COLORS["first"][0], "bound server face")
            ui.castle()
            ui.picker_ready(1, bound=secure_chat)  # Selected profile has no secure chat key.
            ui.pick_action(0)
            ui.shot("remove-manager")
            ui.click(464, 482)
            ui.popup(164)
            ui.click(600, 330)
            wait(lambda: b"wawelAccountId" not in (game / "servers.dat").read_bytes(),
                 "clear binding after deletion", ui.runner, 8)
            ui.click(780, 482)
            ui.picker_ready(0)
            ui.x("key", "Escape")
            time.sleep(.5)
            ui.check_color("20x20+676+98", COLORS["first"][0], "cleared server face", present=False)
            ui.quit()

        first_list = first.client_log.parents[1] / "servers.dat"
        require(b"wawelAccountId" in first_list.read_bytes(), "other instance rewrote the first server list")
        first.click(480, 297)
        wait(lambda: b"wawelAccountId" not in first_list.read_bytes(), "reconcile on reopening Multiplayer", first.runner, 8)
        first.join_prompt(0)
        first.shot("deleted-elsewhere")
        first.x("key", "Escape")
        first.quit()
    require(not issuer.joins and read(log).count(" joined the game") == 3, "unexpected join")
    print("Verified startup renewal, direct rejoin and deletion across two running clients", flush=True)


def replay(root, issuer, args):
    providers, servers = local_providers(issuer, args.collisions)
    if args.settings:
        from proxy_fixture import port
        shared = root / "data/wawelauth/accounts.db"
        for check in (settings, settings_restart):
            with client(root, args, port(), providers, "first", None, None) as ui:
                try:
                    check(ui, shared)
                except Exception:
                    ui.shot("last")
                    raise
            if check is settings:
                # Simulate a manual mistake while the game is closed. The editor must stay reachable.
                config = ui.client_log.parents[1] / "config/wawelauth/local.json"
                saved = json.loads(config.read_text())
                saved["providerRules"]["disableCapeUpload"] = ["["]
                config.write_text(json.dumps(saved))
        return
    if args.dedicated_local or args.dedicated_account:
        from types import SimpleNamespace
        from https_fixture import loopback_certificate
        from forge1201_hosted import dedicated_replay
        port = prepare(root, args, [], gui=True)
        if args.dedicated_account:
            with (root / "server.properties").open("a") as properties:
                properties.write("enforce-secure-profile=true\n")
        config = root / "config/wawelauth"
        args.fixture_trust, provision = loopback_certificate(root)
        provision(SimpleNamespace(db=config / "data/wawelauth.db"))
        (config / "server.json").write_text(json.dumps(dict(
            wawelAuthEnabled=True, publicBaseUrl=f"https://{HOST}:{port}",
            http={"useExternalCertificate": True}, registration={"policy": "OPEN"},
            enablePublicPage=True, enablePublicInfoApi=True, enablePublicModList=True)))
        with running(root, args.java, 1) as (server, log):
            with client(root, args, port, providers, "first", server, log) as ui:
                try:
                    dedicated_replay(ui, lambda: live_textures(ui, root, port), account=dedicated_account if args.dedicated_account else None)
                except Exception:
                    if not args.dedicated_account:
                        ui.shot("last")
                    raise
        return
    if args.hosted or args.local_auth:
        import forge1201_hosted
        with ExitStack() as stack:
            hosted = stack.enter_context(forge1201_hosted.service(root, issuer.keys["first"]))
            args.fixture_trust = hosted.trust
            status = stack.enter_context(forge1201_hosted.local_status(hosted))
            ui = stack.enter_context(client(root, args, status.server_address[1], providers, "first", None, None))
            if args.local_auth:
                forge1201_hosted.local_replay(ui, hosted)
            else:
                forge1201_hosted.replay(ui, hosted)
        return
    if args.api_hosts:
        args.launcher_root = providers[1]["apiRoot"]
    port = prepare(root, args, servers, gui=True)
    if args.plugin_forms:
        import forge1201_plugins
        forge1201_plugins.install(root, args.java)
        with running(root, args.java, 1, wa=False) as (server, log):
            with client(root, args, port, providers, "first", server, log) as ui:
                forge1201_plugins.replay(ui)
        return
    if args.chat:
        with (root / "server.properties").open("a") as properties:
            properties.write("enforce-secure-profile=" + str(args.chat == "required").lower() + "\n")
    if args.ncr_server:
        shutil.copyfile(args.ncr_server, root / "mods/nochatreports.jar")
    with running(root, args.java, 1) as (server, log):
        if args.ncr_server:
            require_ncr(log, "server")
        response = check_status(port, servers, fabric=args.fabric)
        require(response.get("preventsChatReports", False) is bool(args.ncr_server),
                "unexpected server reporting announcement")
        if args.chat:
            # Stock NCR 2.2.6 advertises secure chat even with enforce-secure-profile=false.
            secure = response.get("enforcesSecureChat", False)
            require(secure is (args.chat == "required" or bool(args.ncr_server)),
                    f"unexpected secure chat announcement {secure!r}")
            print("Verified", args.chat, "secure chat flag", secure, "NCR server", bool(args.ncr_server), flush=True)
        if args.import_profile:
            imported_profile(root, args, issuer, port, providers, server, log)
            return
        if args.accounts:
            shared_accounts(root, args, issuer, port, providers, server, log, response.get("enforcesSecureChat", False))
            return
        with ExitStack() as stack:
            def launch(label):
                return stack.enter_context(client(root, args, port, providers, label, server, log))

            first = launch("first")
            if args.proxies:
                try:
                    proxies(first, port, issuer)
                except Exception:
                    first.shot("last")
                    raise
                return
            if args.textures:
                try:
                    textures(first)
                except Exception:
                    first.shot("last")
                    raise
                return
            if args.manager:
                manager(first, issuer)
                return
            if args.api_hosts:
                launcher_hosts(first, issuer)
            elif args.collisions:
                collide(first, launch("second"), server)
            else:
                drive(first, args, issuer)
    entries = json.loads((root / "world/data/wawelauth-names.json").read_text())
    expected = {(name + ("_2" if args.collisions and uid == BETA else ""), name, str(uid), p["apiRoot"] + "/sessionserver")
                for p, (name, uid) in zip(providers, issuer.players.values())}
    require(len(entries) == 2 and {(e["name"], e["original"], e["id"], e["issuer"]) for e in entries} == expected,
            "wrong owners")
    require(not issuer.joins, "unconsumed fixture joins")
    print("Provider requests", issuer.downloads, flush=True)
    viewers = 2 if args.collisions else 1
    for key in PLAYERS:
        # The manager also reads the metadata root to discover the provider's account actions.
        require(issuer.downloads.count((key, "")) >= viewers, f"missing provider metadata for {key}")
        for path in ("skin.png", "cape.png"):
            require(issuer.downloads.count((key, path)) == viewers, f"texture cache or download failure {key}/{path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("client", "fjord", "mcharness"):
        parser.add_argument("--" + name, required=True, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--chat", choices=("required", "optional"),
                        help="exercise chat, /me and /list with secure profiles required or optional")
    for side in ("client", "server"):
        parser.add_argument("--ncr-" + side, type=lambda value: Path(value).resolve(strict=True),
                            help="No Chat Reports 1.20.1 jar for the isolated " + side)
    parser.add_argument("--import-profile", action="store_true", help="import a synthetic launcher profile and rejoin after restart")
    parser.add_argument("--api-hosts", action="store_true", help="switch between a custom authlib environment and WA")
    parser.add_argument("--proxies", action="store_true", help="check provider and game proxy forms against loopback")
    parser.add_argument("--live-plugin", choices=("authme", "limboauth", "limboauth-veto"), help="real Paper or Velocity plugin runtime")
    parser.add_argument("--server-java", type=lambda value: Path(value).resolve(strict=True),
                        help="Java executable for Paper or Velocity")
    parser.add_argument("--plugin-forms", action="store_true", help="client-side AuthMe and LimboAuth dialogs with synthetic commands")
    parser.add_argument("--e4mc-control", action="store_true", help="compare stock e4mc with WA absent from both games")
    parser.add_argument("--e4mc", nargs=2, metavar=("JAR", "NATIVE"), help="add a local Quiclime relay to --lan")
    parser.add_argument("--lan", action="store_true", help="exercise Open to LAN in a private loopback-only network namespace")
    parser.add_argument("--worlds", action="store_true", help="switch singleplayer owners and check separate inventories")
    parser.add_argument("--dedicated-account", action="store_true", help="exercise native two-step login, recovery and texture uploads")
    parser.add_argument("--dedicated-local", action="store_true", help="register and join a real WA dedicated host")
    parser.add_argument("--local-auth", action="store_true", help="review a local provider from the server picker")
    parser.add_argument("--hosted", action="store_true", help="exercise hosted accounts and two-step verification over loopback HTTPS")
    parser.add_argument("--textures", action="store_true", help="exercise native image dialogs and the cape editor")
    parser.add_argument("--settings", action="store_true", help="check settings from the manager and, on Forge, the Mods list")
    parser.add_argument("--manager", action="store_true", help="exercise the WA manager and signed previews")
    parser.add_argument("--accounts", action="store_true", help="check global accounts, local server choices and renewal across three launches")
    parser.add_argument("--collisions", action="store_true", help="join simultaneously with two same-name accounts")
    parser.add_argument("--browser-prompts", action="store_true",
                        help="request live Ely.by and LittleSkin codes, cancel both without opening a browser")
    parser.add_argument("--shots", type=Path, help="new directory for synthetic screenshots")
    parser.add_argument("--client-wa", type=lambda s: Path(s).resolve(strict=True),
                        help="use a client jar for the other loader (Fabric client on Forge or Forge client on Fabric)")
    args = arguments(parser, allow_fabric=True)
    args.fabric_client = not args.fabric if args.client_wa else args.fabric
    if args.fabric and args.plugin_forms:
        parser.error("This scenario requires a Forge server")
    if args.client_wa and (args.lan or args.worlds or args.live_plugin):
        parser.error("This replay uses only a client jar. Select its loader directly.")
    if args.import_profile:
        args.api_hosts = True
    if args.e4mc_control and not args.e4mc:
        parser.error("--e4mc-control needs --e4mc")
    if args.e4mc and args.fabric_client and not args.fabric_api:
        parser.error("Fabric e4mc needs --fabric-api")
    if args.e4mc and not args.lan:
        parser.error("--e4mc needs --lan")
    forms = (args.lan, args.worlds, args.dedicated_account, args.dedicated_local, args.textures, args.manager, args.settings, args.proxies, args.hosted, args.local_auth, args.plugin_forms, bool(args.live_plugin))
    if args.api_hosts and (any(forms) or args.accounts or args.browser_prompts or args.collisions or args.chat
                           or args.ncr_client or args.ncr_server):
        parser.error("--api-hosts is a separate launcher check")
    if sum(forms) > 1:
        parser.error("choose one GUI replay")
    if any(forms) and (args.accounts or args.browser_prompts or args.collisions or args.chat or args.ncr_client or args.ncr_server):
        parser.error("form replays run separately from the sign-in and join checks")
    if bool(args.live_plugin) != bool(args.server_java):
        parser.error("use --live-plugin and --server-java together")
    if args.accounts and (args.browser_prompts or args.collisions or args.chat or args.ncr_client or args.ncr_server):
        parser.error("--accounts is a separate restart check")
    if args.browser_prompts and (args.collisions or args.chat or args.ncr_client or args.ncr_server):
        parser.error("--browser-prompts is a separate sign-in check")
    # Reopening a bound external account on these servers includes the missing chat key notice.
    if args.dedicated_account or (args.api_hosts and not args.import_profile):
        args.chat = "required"
    if args.collisions:
        if args.chat == "required":
            parser.error("--collisions needs optional chat for the two synthetic players")
        args.chat = "optional"
    if args.shots:
        args.shots.mkdir(mode=0o700)
    with fixture(LoginFixture) as (root, issuer):
        subprocess.run([args.mcharness / "scripts/check-space.sh", root, "--bare"], check=True)
        if args.browser_prompts:
            browser_prompts(root, args)
            print("PASS:", "Fabric" if args.fabric_client else "Forge", "1.20.1 browser prompts")
            return
        if args.lan:
            require(socket.if_nameindex() == [(1, "lo")], "LAN replay requires an isolated loopback-only namespace")
            providers, _ = local_providers(issuer)
            issuer.expected_ip = None
            with ExitStack() as stack:
                args.relay = None
                if args.e4mc:
                    from forge1201_e4mc import relay
                    args.relay = stack.enter_context(relay(root, args, issuer))
                if args.e4mc_control:
                    args.launcher_root = providers[1]["apiRoot"]
                    args.relay.release.set()
                with client(root, args, 1, providers, "host", None, None) as host:
                    if args.e4mc_control:
                        args.relay.control_game(host, root, args, client)
                    else:
                        lan(host, root, args, issuer, providers)
        elif args.worlds:
            providers, _ = local_providers(issuer)
            with client(root, args, 1, providers, "first", None, None) as ui:
                worlds(ui)
        elif args.live_plugin:
            import forge1201_live_plugins
            providers, _ = local_providers(issuer, False)
            forge1201_live_plugins.run(root, args, lambda endpoint: client(
                root, args, endpoint.port, providers, "first", endpoint.process, endpoint.log))
        else:
            replay(root, issuer, args)
    modes = {"import_profile": "launcher profile import", "lan": "LAN guest access", "worlds": "singleplayer accounts", "dedicated_account": "native account management", "dedicated_local": "native Local Auth", "settings": "client settings", "plugin_forms": "plugin dialogs", "local_auth": "local provider trust", "api_hosts": "launcher API overrides", "accounts": "shared accounts", "hosted": "hosted accounts", "proxies": "proxy settings",
             "textures": "texture editors", "manager": "account manager", "collisions": "simultaneous assigned names"}
    mode = args.live_plugin or next((name for flag, name in modes.items() if getattr(args, flag)), "account switching")
    print("PASS:", "Fabric" if args.fabric_client else "Forge", "1.20.1", mode, "and cleanup")


if __name__ == "__main__":
    main()
