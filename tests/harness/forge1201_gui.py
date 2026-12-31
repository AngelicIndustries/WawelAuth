"""Drive a private Forge 1.20.1 client through two synthetic issuers with McHarness and Xvfb."""
import argparse
import base64
from contextlib import closing, contextmanager, ExitStack
import json
from pathlib import Path
import re
import shlex
import shutil
import struct
import sqlite3
import subprocess
import time
import zlib

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

from forge import HOST, environment, read, require, stop_group, wait
from forge1201 import ALPHA, BETA, Provider, arguments, check_status, fixture, prepare, running

VERSION = "1.20.1-forge-47.4.29"
PLAYERS = {"first": ("WaAlpha", ALPHA), "second": ("WaBeta", BETA)}


# Both issuers deliberately use the same filenames. Give each a different skin and cape.
COLORS = {"first": ("18ea7c", "dc217f"), "second": ("f58b1e", "285bf4")}


def texture_png(color, height):
    def chunk(label, data):
        return struct.pack(">I", len(data)) + label + data + struct.pack(">I", zlib.crc32(label + data))

    rows = (bytes([0]) + bytes.fromhex(color) * 64) * height
    return (bytes.fromhex("89504e470d0a1a0a") + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


class LoginFixture(Provider):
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
        route, _, path = self.path.lstrip("/").partition("/")
        if route in PLAYERS:
            name, uid = self.server.players[route]
            if path == f"sessionserver/session/minecraft/profile/{uid.hex}?unsigned=false":
                body = json.dumps({"name": name, "id": uid.hex, "properties": self.properties(name, uid)}).encode()
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
                return
        if route in PLAYERS and path in ("", "skin.png", "cape.png"):
            self.server.downloads.append((route, path))
            if not path:
                pem = self.server.keys[route].public_key().public_bytes(
                    serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
                body = json.dumps({"signaturePublickey": pem.decode(), "skinDomains": [HOST]}).encode()
            else:
                cape = path == "cape.png"
                body = texture_png(COLORS[route][cape], 32 if cape else 64)
            self.send_response(200)
            self.send_header("Content-Type", "image/png" if path else "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if self.path.endswith("/publickeys"):
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b'{"profilePropertyKeys":[],"playerCertificateKeys":[]}')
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
    forge = json.loads((args.client / "versions" / VERSION / (VERSION + ".json")).read_text())
    libs = args.client / "libraries"
    specs = [(forge, libs)]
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
    options = [s.replace("${library_directory}", str(libs)).replace("${classpath_separator}", ":")
               .replace("${version_name}", VERSION) for s in forge["arguments"]["jvm"]]
    return [str(args.java), "-XX:ActiveProcessorCount=4", "-Xmx1700m", "-Duser.home=" + str(game.parent),
            *options, "-cp", ":".join(classpath.values()), forge["mainClass"], *forge["arguments"]["game"],
            "--version", VERSION, "--gameDir", str(game), "--assetsDir", str(args.fjord / "assets"),
            "--assetIndex", "5", "--username", "WAStartup", "--uuid", "91fb3cbeeb1c4c1aa061d2041439ab9f",
            "--accessToken", "0", "--userType", "legacy", "--width", "960", "--height", "540"]


def seed_providers(defaults, providers):
    for index, provider in enumerate(providers):
        if provider["apiRoot"].startswith("http://127.0.0.1:"):
            (defaults / f"fixture-{index}.json").write_text(json.dumps(provider))


def client_config(game, args, port, providers):
    for folder in ("mods", "config/wawelauth"):
        (game / folder).mkdir(parents=True)
    shutil.copyfile(args.wa, game / "mods/wawelauth.jar")
    if providers:
        defaults = game / "config/wawelauth/default-providers"
        defaults.mkdir()
        (game / "config/wawelauth/local.json").write_text(json.dumps({"useOsConfigDir": False}))
        seed_providers(defaults, providers)
    (game / "options.txt").write_text("version:3465\nguiScale:2\nrenderDistance:3\nsimulationDistance:5\n"
                                      "maxFps:30\nenableVsync:false\nskipMultiplayerWarning:true\n"
                                      "onboardAccessibility:false\nlang:en_us\n")

    def utf(s):
        return struct.pack(">H", len(s)) + s.encode("ascii")

    (game / "servers.dat").write_bytes(b"\x0a\0\0\x09" + utf("servers") + b"\x0a\0\0\0\1\x08" + utf("name")
                                       + utf("WA Forge 1.20.1") + b"\x08" + utf("ip") + utf(f"{HOST}:{port}") + b"\0\0")


def client_files(instance, args, port, providers):
    # McHarness expects this relative directory. The launch command selects Java 17.
    game = instance / "run/client-java25"
    if game.exists():
        require(args.accounts, "unexpected existing game directory")
        (game / "logs/latest.log").replace(game / "logs/previous.log")
    else:
        client_config(game, args, port, [] if args.accounts else providers)
        if args.accounts:
            defaults = instance.parent.parent / "data/wawelauth/default-providers"
            defaults.mkdir(parents=True, exist_ok=True)
            seed_providers(defaults, providers)
        (game / "harness").mkdir()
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


class Window:
    def __init__(self, args, instance, game, env, runner, server, log, label):
        client_log = game / "logs/latest.log"
        wait(lambda: "textures/atlas/mob_effects.png-atlas" in read(client_log), "client resources", runner, 90)
        if args.ncr_client:
            require("NoChatReports" in read(client_log), "client did not load No Chat Reports")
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
        self.prefix = label + "-" if args.collisions else ""
        self.click(480, 297)
        time.sleep(2)
        self.shot("multiplayer")

    def x(self, *params):
        subprocess.run(["xdotool", "windowfocus", self.window, *params], check=True, env=self.env, timeout=6)
        time.sleep(0.25)

    def click(self, left, top):
        self.x("mousemove", "--window", self.window, str(left), str(top), "click", "1")

    def shot(self, name):
        if self.args.shots:
            subprocess.run(["import", "-window", self.window, str(self.args.shots / (self.prefix + name + ".png"))],
                           check=True, env=self.env, timeout=6)

    def check_color(self, region, color, label):
        # World lighting scales the RGB values. Check the hue over a patch of the rendered player.
        target = bytes.fromhex(color)

        def visible():
            pixels = subprocess.check_output(["import", "-window", self.window, "-crop", region, "-depth", "8", "rgb:-"],
                                             env=self.env, timeout=6)
            return sum(max(pixel) > 70 and all(abs(a / max(pixel) - b / max(target)) < 0.1
                                                 for a, b in zip(pixel, target))
                       for pixel in struct.iter_unpack("BBB", pixels)) >= 100

        wait(visible, label, self.runner, 5)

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

    def popup(self, top):
        # Wait for the WA border and panel at the expected row count before entering text.
        def visible():
            strip = subprocess.check_output(["import", "-window", self.window, "-crop", f"1x5+230+{top}",
                                             "-depth", "8", "rgb:-"], env=self.env, timeout=6)
            return strip == bytes.fromhex("666a6d" * 2 + "222426" * 3)
        wait(visible, "WA popup", self.runner, 8)

    def picker(self, index):
        self.click(480, 100)
        self.click(850, 30)
        self.popup(110 - index * 24)

    def footer(self, top, launcher=False):
        if not self.args.chat:
            return
        # The server announcement and the selected account determine the picker hint.
        warning = not launcher and self.args.chat == "required"
        color = "ccfdee" if self.args.ncr_server else ("ff8c30" if warning else "aaaaaa")
        y = 454 - top

        def visible():
            pixels = subprocess.check_output(["import", "-window", self.window, "-crop", f"460x18+240+{y}",
                                              "-depth", "8", "rgb:-"], env=self.env, timeout=6)
            # Font blending on the multiplayer background varies by a few RGB levels.
            target = bytes.fromhex(color)
            return sum(all(abs(a - b) <= 6 for a, b in zip(pixel, target))
                       for pixel in struct.iter_unpack("BBB", pixels)) > 50

        wait(visible, f"picker footer {color}", self.runner, 5)
        if top == 86 and self.args.shots and (self.args.ncr_server or warning):
            self.x("mousemove", "--window", self.window, "315", str(y + 6))
            self.shot("chat-policy")
            self.x("mousemove", "--window", self.window, "820", "185")

    def login(self, name, y, top):
        self.click(440, y)
        self.popup(132)
        self.x("type", "--delay", "40", name)
        self.x("key", "Tab")
        if name == "WaAlpha":
            self.x("type", "rejected")
            self.x("key", "Return")
            time.sleep(0.5)
            self.shot("rejected")
        self.x("type", "--delay", "40", "synthetic")
        self.x("key", "Return")
        self.popup(top)
        self.footer(top)
        self.shot("selected-" + name)

    def joined(self, index, name, count, route):
        try:
            wait(lambda: read(self.log).count(name + " joined the game") == count, name + " join", self.server, 20)
        except TimeoutError:
            self.shot("join-timeout")
            raise
        wait(lambda: read(self.client_log).count("Connected to a modded server") == index + 1, name + " play", self.runner)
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

    def disconnect(self, name, count):
        self.x("key", "Escape")
        self.click(480, 400)
        wait(lambda: read(self.log).count(name + " left the game") == count, name + " disconnect", self.server)
        time.sleep(0.7)
        print("Verified", name, "join", count, flush=True)

    def quit(self):
        self.x("key", "Escape")
        time.sleep(0.6)
        self.click(580, 393)


def manager(ui, issuer):
    # Query only counts in this replay's disposable instance. Never open the OS account store.
    db = ui.client_log.parents[1] / "config/wawelauth/client/accounts.db"

    def count(query):
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute(query).fetchone()[0]

    accounts = "SELECT count(*) FROM accounts"
    review = "SELECT count(*) FROM providers WHERE name='Review'"
    renamed = "SELECT count(*) FROM providers WHERE name='Renamed'"
    ui.picker(0)
    ui.login("WaAlpha", 260, 86)
    ui.click(333, 415)
    ui.click(928, 30)
    ui.x("mousemove", "--window", ui.window, "522", "118")
    try:
        ui.check_color("102x154+472+84", COLORS["first"][0], "preview skin")
        ui.check_color("28x26+664+102", COLORS["first"][0], "adult model above cape")
        ui.check_color("102x154+630+84", COLORS["first"][1], "preview cape")
    finally:
        ui.shot("manager")
    ui.click(804, 238)
    ui.check_color("28x44+664+144", COLORS["first"][0], "cape hidden")
    ui.click(804, 238)
    ui.check_color("28x44+664+144", COLORS["first"][1], "cape restored")
    ui.click(240, 190)  # Offline
    ui.click(384, 482)
    ui.shot("offline-form")
    ui.popup(156)
    ui.x("type", "Preview")
    ui.x("key", "Return")
    time.sleep(.5)
    ui.shot("offline-account")
    require(count(accounts) == 2, "offline account not added")
    ui.click(424, 482)
    ui.shot("remove")
    ui.popup(176)
    ui.x("key", "Escape")
    require(count(accounts) == 2, "cancel removed account")
    ui.click(424, 482)
    ui.popup(176)
    ui.click(600, 325)
    time.sleep(.5)
    ui.shot("removed")
    require(count(accounts) == 1, "offline account not removed")
    ui.click(236, 250)
    ui.popup(134)
    ui.x("type", "Review")
    ui.x("key", "Tab")
    ui.x("type", f"http://127.0.0.1:{issuer.server_port}/first")
    ui.click(600, 367)
    time.sleep(.8)
    ui.shot("review")
    require(count(review) == 0, "discovery saved an unconfirmed provider")
    ui.click(600, 367)
    require(count(review) == 1, "provider not saved")
    ui.click(142, 218)
    ui.shot("edit")
    ui.popup(134)
    ui.x("key", "ctrl+a")
    ui.x("type", "Renamed")
    ui.click(318, 367)
    ui.shot("renamed")
    require(count(renamed) == 1 and count(review) == 0, "provider not renamed")
    ui.click(142, 218)
    ui.popup(134)
    ui.click(462, 317)
    ui.popup(176)
    ui.shot("delete")
    ui.click(600, 325)
    require(count(renamed) == 0 and count(accounts) == 1, "provider removal failed")
    ui.x("key", "Escape")
    ui.picker(1)
    ui.click(600, 143)
    time.sleep(.6)
    ui.shot("bound")
    ui.check_color("102x154+472+84", COLORS["first"][0], "unchanged account selection")
    ui.x("key", "Escape")
    ui.popup(86)
    ui.x("key", "Escape")
    require(not issuer.joins and " joined the game" not in read(ui.log), "manager triggered a join")
    ui.quit()


def drive(ui, args):
    for index, (name, count) in enumerate([("WaAlpha", 1), ("WaBeta", 1), ("WaAlpha", 2)]):
        ui.picker(index)
        if index == 0:
            ui.login(name, 260, 86)
            ui.click(600, 415)
        elif index == 1:
            ui.login(name, 332, 62)
            ui.click(333, 438)  # Done, then use vanilla Join Server.
            ui.click(271, 450)
        else:
            ui.click(430, 158)
            ui.footer(62, launcher=True)
            ui.shot("launcher")
            ui.click(430, 207)
            ui.footer(62)
            ui.click(598, 436)
        route = "second" if index == 1 else "first"
        ui.joined(index, name, count, route)
        ui.tab(index, [route])
        if args.chat:
            ui.chat_check(index, name)
        ui.disconnect(name, count)
    ui.quit()


def collide(first, second, server):
    clients = [(first, "WaAlpha", "first"), (second, "WaAlpha_2", "second")]
    for ui, name, route in clients:
        ui.picker(0)
        ui.login("WaAlpha", 260 if route == "first" else 308, 86)
        ui.click(600, 415)
        ui.joined(0, name, 1, route)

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
    for ui, name, route in clients:
        for line in ("hello" + route, "/list"):
            ui.x("key", "t")
            ui.x("type", "--delay", "50", line)
            ui.x("key", "Return")
        for viewer, _, _ in clients:
            wait(lambda: f"<{name}> hello{route}" in read(viewer.client_log), "peer chat " + name, viewer.runner, 8)
        wait(lambda: "players online: WaAlpha, WaAlpha_2" in read(ui.client_log), "both names in /list", ui.runner, 8)
    for ui, name, _ in clients:
        ui.shot("chat")
        ui.disconnect(name, 1)
    first.quit()
    second.picker(1)
    second.shot("remembered")
    second.click(600, 415)
    second.joined(1, "WaAlpha_2", 2, "second")
    second.tab(1, ["second"])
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
        check_status(port, servers)
        with client(root, args, port, providers, "browser", server, log) as ui:
            ui.picker(0)
            ui.shot("providers")
            for index, provider in enumerate(providers):
                ui.click(440, 260 + 48 * index)
                ui.popup(142)
                # Sample the active Copy button, never the code. No screenshots while the form is open.
                ui.wait_for_copy(provider["name"])
                ui.click(345, 358)
                ui.popup(110)
                print("Verified", provider["name"], "device prompt and cancellation", flush=True)
            ui.shot("cancelled")
            ui.x("key", "Escape")
            ui.quit()
    require(json.loads((root / "world/data/wawelauth-names.json").read_text()) == [], "unexpected admission")


def shared_accounts(root, args, issuer, port, providers, server, log):
    # Both game directories have their own servers.dat but share a disposable OS data directory.
    for index, label in enumerate(("saved", "saved", "other")):
        issuer.expire = index > 0
        with client(root, args, port, providers, label, server, log) as ui:
            ui.prefix = f"{index}-"
            game = ui.client_log.parents[1]
            if not index:
                ui.picker(0)
                ui.login("WaAlpha", 260, 86)
                ui.click(600, 415)
            elif index == 1:
                ui.click(480, 100)
                ui.click(271, 450)
            else:
                ui.picker(1)
                ui.shot("shared")
                require(b"wawelAccountId" not in (game / "servers.dat").read_bytes(), "binding leaked")
                ui.click(430, 238)
                ui.click(600, 415)
            ui.joined(0, "WaAlpha", index + 1, "first")
            ui.tab(0, ["first"])
            ui.disconnect("WaAlpha", index + 1)
            require(issuer.signins == 1 and issuer.renewed == (index > 0), "unexpected sign-in or renewal count")
            require((root / "data/wawelauth/accounts.db").is_file(), "account store missing")
            saved = (game / "servers.dat").read_bytes()
            require(b"wawelAccountId" in saved and b"fixture-first" not in saved and b"synthetic" not in saved,
                    "invalid server binding")
            if index == 1:
                ui.picker(1)
                ui.click(430, 182)
                ui.shot("launcher")
                require(b"wawelAccountId" not in (game / "servers.dat").read_bytes(), "launcher retained binding")
                ui.x("key", "Escape")
            ui.quit()
    require(not issuer.joins and read(log).count(" joined the game") == 3, "unexpected join")
    print("Verified direct rejoin, renewal, launcher reset and shared account in second game directory", flush=True)


def replay(root, issuer, args):
    providers, servers = local_providers(issuer, args.collisions)
    port = prepare(root, args, servers, gui=True)
    if args.chat:
        with (root / "server.properties").open("a") as properties:
            properties.write("enforce-secure-profile=" + str(args.chat == "required").lower() + "\n")
    if args.ncr_server:
        shutil.copyfile(args.ncr_server, root / "mods/nochatreports.jar")
    with running(root, args.java, 1) as (server, log):
        if args.ncr_server:
            require("NoChatReports" in read(log), "server did not load No Chat Reports")
        response = check_status(port, servers)
        require(response.get("preventsChatReports", False) is bool(args.ncr_server),
                "unexpected server reporting announcement")
        if args.chat:
            # Stock NCR 2.2.6 advertises secure chat even with enforce-secure-profile=false.
            secure = response.get("enforcesSecureChat", False)
            require(secure is (args.chat == "required" or bool(args.ncr_server)),
                    f"unexpected secure chat announcement {secure!r}")
            print("Verified", args.chat, "secure chat flag", secure, "NCR server", bool(args.ncr_server), flush=True)
        if args.accounts:
            shared_accounts(root, args, issuer, port, providers, server, log)
            return
        with ExitStack() as stack:
            def launch(label):
                return stack.enter_context(client(root, args, port, providers, label, server, log))

            first = launch("first")
            if args.manager:
                manager(first, issuer)
                return
            if args.collisions:
                collide(first, launch("second"), server)
            else:
                drive(first, args)
    entries = json.loads((root / "world/data/wawelauth-names.json").read_text())
    expected = {(name + ("_2" if args.collisions and uid == BETA else ""), name, str(uid), p["apiRoot"] + "/sessionserver")
                for p, (name, uid) in zip(providers, issuer.players.values())}
    require(len(entries) == 2 and {(e["name"], e["original"], e["id"], e["issuer"]) for e in entries} == expected,
            "wrong owners")
    require(not issuer.joins, "unconsumed fixture joins")
    print("Provider requests", issuer.downloads, flush=True)
    viewers = 2 if args.collisions else 1
    for key in PLAYERS:
        for path in ("", "skin.png", "cape.png"):
            require(issuer.downloads.count((key, path)) == viewers, f"texture cache or download failure {key}/{path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("client", "fjord", "mcharness"):
        parser.add_argument("--" + name, required=True, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--chat", choices=("required", "optional"),
                        help="exercise chat, /me and /list with secure profiles required or optional")
    for side in ("client", "server"):
        parser.add_argument("--ncr-" + side, type=lambda value: Path(value).resolve(strict=True),
                            help="No Chat Reports Forge 1.20.1 jar for the isolated " + side)
    parser.add_argument("--manager", action="store_true", help="exercise the WA manager and signed previews")
    parser.add_argument("--accounts", action="store_true", help="check global accounts, local server choices and renewal across three launches")
    parser.add_argument("--collisions", action="store_true", help="join simultaneously with two same-name accounts")
    parser.add_argument("--browser-prompts", action="store_true",
                        help="request live Ely.by and LittleSkin codes, cancel both without opening a browser")
    parser.add_argument("--shots", type=Path, help="new directory for synthetic screenshots")
    args = arguments(parser)
    if args.manager and (args.accounts or args.browser_prompts or args.collisions or args.chat or args.ncr_client or args.ncr_server):
        parser.error("--manager is a separate account manager check")
    if args.accounts and (args.browser_prompts or args.collisions or args.chat or args.ncr_client or args.ncr_server):
        parser.error("--accounts is a separate restart check")
    if args.browser_prompts and (args.collisions or args.chat or args.ncr_client or args.ncr_server):
        parser.error("--browser-prompts is a separate sign-in check")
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
            print("PASS: Forge 1.20.1 browser prompts")
            return
        replay(root, issuer, args)
    mode = "account manager" if args.manager else "simultaneous assigned names" if args.collisions else "account switching"
    print("PASS: Forge 1.20.1", "shared accounts" if args.accounts else mode, "and cleanup")


if __name__ == "__main__":
    main()
