"""Drive a private Forge 1.20.1 client through two synthetic issuers with McHarness and Xvfb."""
import argparse
import base64
import json
from pathlib import Path
import re
import shlex
import shutil
import struct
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
COLORS = {"WaAlpha": ("18ea7c", "dc217f"), "WaBeta": ("f58b1e", "285bf4")}


def texture_png(color, height):
    def chunk(label, data):
        return struct.pack(">I", len(data)) + label + data + struct.pack(">I", zlib.crc32(label + data))

    rows = (bytes([0]) + bytes.fromhex(color) * 64) * height
    return (bytes.fromhex("89504e470d0a1a0a") + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


class LoginFixture(Provider):
    def properties(self, name, identity):
        route = next(key for key, player in PLAYERS.items() if player == (name, identity))
        root = f"http://{HOST}:{self.server.server_port}/{route}"
        skin = {"url": root + "/skin.png"}
        if name == "WaBeta":
            skin["metadata"] = {"model": "slim"}
        payload = {"profileId": identity.hex, "profileName": name,
                   "textures": {"SKIN": skin, "CAPE": {"url": root + "/cape.png"}}}
        value = base64.b64encode(json.dumps(payload).encode())
        signature = self.server.keys[route].sign(value, padding.PKCS1v15(), hashes.SHA1())
        return [{"name": "textures", "value": value.decode(), "signature": base64.b64encode(signature).decode()}]

    def do_GET(self):
        route, _, path = self.path.lstrip("/").partition("/")
        if route in PLAYERS and path in ("", "skin.png", "cape.png"):
            self.server.downloads.append((route, path))
            if not path:
                pem = self.server.keys[route].public_key().public_bytes(
                    serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
                body = json.dumps({"signaturePublickey": pem.decode(), "skinDomains": [HOST]}).encode()
            else:
                cape = path == "cape.png"
                body = texture_png(COLORS[PLAYERS[route][0]][cape], 32 if cape else 64)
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
        name, uid = PLAYERS[route]
        token = "fixture-" + route
        if (self.path == f"/{route}/authserver/authenticate" and body.get("username") == name
                and body.get("password") == "synthetic"):
            profile = {"name": name, "id": uid.hex}
            self.send_response(200)
            self.end_headers()
            self.wfile.write(json.dumps({"accessToken": token, "clientToken": body["clientToken"],
                                         "availableProfiles": [profile], "selectedProfile": profile,
                                         "user": {"id": uid.hex, "properties": []}}).encode())
        elif (self.path == f"/{route}/sessionserver/session/minecraft/join" and body.get("accessToken") == token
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
    return [str(args.java), "-XX:ActiveProcessorCount=4", "-Xmx1700m", "-Duser.home=" + str(game),
            *options, "-cp", ":".join(classpath.values()), forge["mainClass"], *forge["arguments"]["game"],
            "--version", VERSION, "--gameDir", str(game), "--assetsDir", str(args.fjord / "assets"),
            "--assetIndex", "5", "--username", "WAStartup", "--uuid", "91fb3cbeeb1c4c1aa061d2041439ab9f",
            "--accessToken", "0", "--userType", "legacy", "--width", "960", "--height", "540"]


def client_config(game, args, port, providers):
    for folder in ("mods", "config/wawelauth"):
        (game / folder).mkdir(parents=True)
    shutil.copyfile(args.wa, game / "mods/wawelauth.jar")
    (game / "config/wawelauth/client-providers.json").write_text(json.dumps({"providers": providers}))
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
    client_config(game, args, port, providers)
    (game / "harness").mkdir()
    launcher = instance / "modpackw"
    launcher.write_text('#!/bin/bash\nset -e\ncd run/client-java25\n'
                        'echo "$DISPLAY" > ../../display\necho "$XAUTHORITY" > ../../auth\n'
                        'echo "staying at the main menu" > harness/log.txt\nexec '
                        + shlex.join(launch_args(args, game)) + "\n")
    launcher.chmod(0o700)
    return game


def drive(args, instance, game, env, runner, server, log):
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

    def x(*params):
        subprocess.run(["xdotool", "windowfocus", window, *params], check=True, env=env, timeout=6)
        time.sleep(0.25)

    def click(left, top):
        x("mousemove", "--window", window, str(left), str(top), "click", "1")

    def shot(name):
        if args.shots:
            subprocess.run(["import", "-window", window, str(args.shots / (name + ".png"))],
                           check=True, env=env, timeout=6)

    def check_color(region, color, label):
        # World lighting scales the RGB values. Check the hue over a patch of the rendered player.
        target = bytes.fromhex(color)

        def visible():
            pixels = subprocess.check_output(["import", "-window", window, "-crop", region, "-depth", "8", "rgb:-"],
                                             env=env, timeout=6)
            return sum(max(pixel) > 70 and all(abs(a / max(pixel) - b / max(target)) < 0.1
                                                 for a, b in zip(pixel, target))
                       for pixel in struct.iter_unpack("BBB", pixels)) >= 100

        wait(visible, label, runner, 5)

    def chat_check(index, name):
        # Chat and /me carry signable text. /list is a control with no signable arguments.
        # Stock NCR 2.2.6 on the server announces both flags yet delivers these fixture messages.
        expect_rejection = args.chat == "required" and not args.ncr_server
        missing = ("The server refused to deliver an unsigned message" if args.ncr_client
                   else "Chat disabled due to missing profile public key")
        for line, expected in [(f"hello{index}", f"<{name}> hello{index}"),
                               (f"/me wave{index}", f"* {name} wave{index}"),
                               ("/list", f"players online: {name}")]:
            start = len(read(client_log))
            x("key", "t")
            x("type", "--delay", "50", line)
            x("key", "Return")
            denied = expect_rejection and line != "/list"
            result = missing if denied else expected
            try:
                wait(lambda: result in read(client_log)[start:], f"{name} chat reply: {result}", runner, 7)
            except TimeoutError:
                shot("chat-timeout")
                raise
            require((missing in read(client_log)[start:]) == denied, "unexpected profile key response")
            if denied:
                require(line.split()[-1] not in read(log), "server broadcast a rejected message")
            elif line != "/list":
                # A stock Forge server labels unsigned messages even if the NCR client logs them differently.
                server_prefix = "" if args.ncr_server else "[Not Secure] "
                client_prefix = "" if args.ncr_client or args.ncr_server else "[Not Secure] "
                require(server_prefix + expected in read(log), "unexpected server chat log")
                require(client_prefix + "[CHAT] " + expected in read(client_log)[start:], "unexpected client chat log")
        print("Verified", name, "chat and /me", "rejected" if expect_rejection else "delivered",
              "and /list succeeded", flush=True)
        shot("chat-" + str(index))

    def popup(top):
        # Wait for the WA border and panel at the expected row count before entering text.
        def visible():
            strip = subprocess.check_output(["import", "-window", window, "-crop", f"1x5+230+{top}",
                                             "-depth", "8", "rgb:-"], env=env, timeout=6)
            return strip == bytes.fromhex("666a6d" * 2 + "222426" * 3)
        wait(visible, "WA popup", runner, 8)

    def picker(index):
        click(480, 100)
        click(850, 30)
        popup(110 - index * 24)

    def footer(top, launcher=False):
        if not args.chat:
            return
        # The server announcement and the selected account determine the picker hint.
        warning = not launcher and args.chat == "required"
        color = "ccfdee" if args.ncr_server else ("ff8c30" if warning else "aaaaaa")
        y = 454 - top

        def visible():
            pixels = subprocess.check_output(["import", "-window", window, "-crop", f"460x18+240+{y}",
                                              "-depth", "8", "rgb:-"], env=env, timeout=6)
            # Font blending on the multiplayer background varies by a few RGB levels.
            target = bytes.fromhex(color)
            return sum(all(abs(a - b) <= 6 for a, b in zip(pixel, target))
                       for pixel in struct.iter_unpack("BBB", pixels)) > 50

        wait(visible, f"picker footer {color}", runner, 5)
        if top == 86 and args.shots and (args.ncr_server or warning):
            x("mousemove", "--window", window, "315", str(y + 6))
            shot("chat-policy")
            x("mousemove", "--window", window, "820", "185")

    def login(name, y):
        click(440, y)
        popup(132)
        x("type", "--delay", "40", name)
        x("key", "Tab")
        if name == "WaAlpha":
            x("type", "rejected")
            x("key", "Return")
            time.sleep(0.5)
            shot("rejected")
        x("type", "--delay", "40", "synthetic")
        x("key", "Return")
        top = 86 if name == "WaAlpha" else 62
        popup(top)
        footer(top)
        shot("selected-" + name)

    click(480, 297)
    time.sleep(2)
    shot("multiplayer")
    for index, (name, count) in enumerate([("WaAlpha", 1), ("WaBeta", 1), ("WaAlpha", 2)]):
        picker(index)
        if index == 0:
            login(name, 260)
            click(600, 415)
        elif index == 1:
            login(name, 332)
            click(333, 438)  # Done, then use vanilla Join Server.
            click(271, 450)
        else:
            click(430, 158)
            footer(62, launcher=True)
            shot("launcher")
            click(430, 207)
            footer(62)
            click(598, 436)
        try:
            wait(lambda: read(log).count(name + " joined the game") == count, name + " join", server, 20)
        except TimeoutError:
            shot("join-timeout")
            raise
        wait(lambda: read(client_log).count("Connected to a modded server") == index + 1, name + " play", runner)
        time.sleep(2)
        x("key", "F5")
        try:
            check_color("70x55+445+240", COLORS[name][0], name + " world skin")
            check_color("70x95+445+295", COLORS[name][1], name + " cape")
        finally:
            shot("cape-" + str(index))
        x("key", "F5")
        x("key", "F5")
        x("keydown", "Tab")
        try:
            check_color("300x32+330+2", COLORS[name][0], name + " tab face")
        finally:
            shot("play-" + str(index))
            x("keyup", "Tab")
        if args.chat:
            chat_check(index, name)
        x("key", "Escape")
        click(480, 400)
        wait(lambda: read(log).count(name + " left the game") == count, name + " disconnect", server)
        time.sleep(0.7)
        print("Verified", name, "join", count, flush=True)
    x("key", "Escape")
    time.sleep(0.6)
    click(580, 393)


def local_providers(issuer):
    issuer.keys = {key: rsa.generate_private_key(public_exponent=65537, key_size=2048) for key in PLAYERS}
    issuer.downloads = []
    providers = [dict(name=key.capitalize(), apiRoot=f"http://{HOST}:{issuer.server_port}/{key}") for key in PLAYERS]
    return providers, [dict(p, sessionServerUrl=p["apiRoot"] + "/sessionserver") for p in providers]


def replay(root, issuer, args):
    env = environment(root)
    env["MC_HARNESS_HOME"] = str(root)
    instance = root / "instances" / root.name
    providers, servers = local_providers(issuer)
    port = prepare(root, args, servers, gui=True)
    if args.chat:
        with (root / "server.properties").open("a") as properties:
            properties.write("enforce-secure-profile=" + str(args.chat == "required").lower() + "\n")
    game = client_files(instance, args, port, providers)
    for target, jar in ((root, args.ncr_server), (game, args.ncr_client)):
        if jar:
            shutil.copyfile(jar, target / "mods/nochatreports.jar")
    commands = root / "empty"
    commands.touch()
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
        runner = subprocess.Popen([args.mcharness / "scripts/run.sh", instance.name, commands], start_new_session=True,
                                  env=env, stdout=subprocess.DEVNULL)
        try:
            drive(args, instance, game, env, runner, server, log)
        finally:
            with (game / "harness/log.txt").open("a") as f:
                f.write("1 quit\n")
            try:
                runner.wait(timeout=75)
            finally:
                stop_group(runner)
        require(runner.returncode == 0, "McHarness failed")
    entries = json.loads((root / "world/data/wawelauth-names.json").read_text())
    expected = {(name, str(uid), p["apiRoot"] + "/sessionserver")
                for p, (name, uid) in zip(providers, PLAYERS.values())}
    require({(e["name"], e["id"], e["issuer"]) for e in entries} == expected, "wrong owners")
    require(not issuer.joins, "unconsumed fixture joins")
    print("Provider requests", issuer.downloads, flush=True)
    for key in PLAYERS:
        for path in ("", "skin.png", "cape.png"):
            require(issuer.downloads.count((key, path)) == 1, f"texture cache or download failure {key}/{path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("client", "fjord", "mcharness"):
        parser.add_argument("--" + name, required=True, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--chat", choices=("required", "optional"),
                        help="exercise chat, /me and /list with secure profiles required or optional")
    for side in ("client", "server"):
        parser.add_argument("--ncr-" + side, type=lambda value: Path(value).resolve(strict=True),
                            help="No Chat Reports Forge 1.20.1 jar for the isolated " + side)
    parser.add_argument("--shots", type=Path, help="new directory for synthetic screenshots")
    args = arguments(parser)
    if args.shots:
        args.shots.mkdir(mode=0o700)
    with fixture(LoginFixture) as (root, issuer):
        subprocess.run([args.mcharness / "scripts/check-space.sh", root, "--bare"], check=True)
        replay(root, issuer, args)
    print("PASS: Forge 1.20.1 graphical account selection, switching and cleanup")


if __name__ == "__main__":
    main()
