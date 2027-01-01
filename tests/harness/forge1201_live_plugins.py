"""Forge client-only checks against disposable Paper and Velocity plugin installations."""
import base64
import hashlib
import re
import shutil
import subprocess
import time
from types import SimpleNamespace
from urllib.parse import parse_qs, urlsplit

from cryptography.hazmat.primitives.hashes import SHA1
from cryptography.hazmat.primitives.twofactor.totp import TOTP

import authme_totp
import limboauth
from forge import HOST, Distribution, Server, private_game, read, require, wait
from forge1201_plugins import PluginWindow
from proxy_fixture import port

VANILLA = Distribution("Vanilla", "minecraft-1.20.1-server.jar", ("nogui",),
                       "3af73a9dc5a102e38147946360dd27d4d70bae7055bf91cf2151cd5d121b79e0")
NAME = "WAStartup"
PASSWORD = "WaFixture987654x"


def backend(root, args):
    root.mkdir()
    private_game(root, root)
    shutil.copyfile(args.runtime / VANILLA.jar, root / VANILLA.jar)
    shutil.copyfile(args.eula, root / "eula.txt")
    server = Server(root, args.java, port(), "stock", VANILLA)
    server.jvm_args = ("-Xmx1G", "-XX:ActiveProcessorCount=4")
    (root / "server.properties").write_text(
        f"server-ip={HOST}\nserver-port={server.port}\nonline-mode=false\nenforce-secure-profile=false\n"
        "enable-query=false\nenable-rcon=false\nview-distance=3\nsimulation-distance=3\n"
        "generate-structures=false\nlevel-seed=913\nlevel-type=minecraft:flat\nallow-nether=false\nspawn-monsters=false\n"
        'generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1}]}\n')
    return server


def paper(root, args):
    dist = authme_totp.PAPER
    dist.verify(args.runtime)
    plugins = {n: h for n, h in authme_totp.PLUGINS.items() if not n.startswith("ViaRewind")}
    server = authme_totp.prepare(root, SimpleNamespace(java=args.server_java, runtime=args.runtime),
                                 dist, plugins=plugins, eula=args.eula)
    cached = args.runtime / "mojang_1.21.11.jar"
    if cached.exists():
        require(hashlib.sha256(cached.read_bytes()).hexdigest() ==
                "f83b8e093865806f931c7e34aae41b177d4c076335263dd124c75d6d65dd1726", "wrong Paper cache")
        (root / "cache").mkdir()
        shutil.copyfile(cached, root / "cache" / cached.name)
    return server


def response(ui, start, text):
    wait(lambda: text in read(ui.client_log)[start:], text, ui.runner, 18)
    print("Received", text)


def join(ui, prompt):
    start = len(read(ui.client_log))
    ui.click(480, 100)
    ui.click(271, 450)
    if b"wawelLauncher" not in (ui.client_log.parents[1] / "servers.dat").read_bytes():
        ui.picker_ready(0, pending=True)
        ui.pick_row(0)
    response(ui, start, prompt)
    return PluginWindow(ui)


def register(ui, network=None, *, interrupt=False):
    form = join(ui, limboauth.REGISTER if network else "Please, register")
    top, _ = form.popup()
    ui.shot("register")
    ui.click(334, top + (102 if network else 150))
    ui.type_input(PASSWORD)
    if interrupt:
        # Let LimboAuth's own deadline expire with only the first field filled.
        wait(lambda: "has disconnected" in read(network.log), "registration timeout", network.process, 22)
        time.sleep(1)
        ui.click(334, form.popup()[0] + 150)
        ui.type_input(PASSWORD)
        start = len(read(ui.client_log))
        form.accept()
        response(ui, start, limboauth.REGISTER)
        form.popup()
        require("Successfully registered!" not in read(ui.client_log), "registration sent on reconnect")
        form.accept()
    else:
        ui.x("key", "Tab")
        ui.type_input(PASSWORD)
        ui.x("key", "Return")
    response(ui, 0, "Successfully registered!")
    wait(lambda: not form.bounds(), "registration closed", ui.runner, 6)
    return form


def chat(ui, command):
    ui.x("key", "t")
    ui.type_input(command)
    ui.x("key", "Return")


def code(authenticator, ui, previous=-1):
    wait(lambda: int(time.time()) // 30 > previous and time.time() % 30 < 26,
         "fresh authenticator period", ui.runner, 40)
    return authenticator.generate(int(time.time())).decode()


def authme_flow(ui):
    register(ui)
    # Enroll only the newly created fixture player. No further screenshots after setup begins.
    start = len(read(ui.client_log))
    chat(ui, "/2fa add")
    match = wait(lambda: re.search(r"Your secret code is ([A-Z2-7]+)\.", read(ui.client_log)[start:]),
                 "AuthMe enrollment", ui.runner, 12)
    authenticator = TOTP(base64.b32decode(match.group(1)), 6, SHA1(), 30)
    chat(ui, "/2fa confirm " + code(authenticator, ui))
    response(ui, start, "Successfully enabled two-factor authentication")
    enrolled = int(time.time()) // 30
    ui.disconnect(NAME, 1)
    form = join(ui, "Please, login")
    form.enter(PASSWORD, True)
    response(ui, start, "Please submit your two-factor authentication code")
    form.enter(code(authenticator, ui, enrolled))
    response(ui, start, "Successful login!")
    form.pause(0)
    form.accept()
    response(ui, start, "Logged out successfully!")
    ui.disconnect(NAME, 2)


def qr(ui):
    # Decode locally in memory. Never open the link in the plugin message.
    image = subprocess.check_output(["import", "-window", ui.window, "png:-"], env=ui.env, timeout=6)
    result = subprocess.run(["zbarimg", "--nodbus", "--quiet", "--raw", "-"], input=image,
                            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=5)
    if result.returncode:
        return None
    uri = urlsplit(result.stdout.decode().strip())
    require(uri.scheme == "otpauth" and uri.netloc == "totp" and NAME in uri.path, "wrong QR label")
    token, = parse_qs(uri.query)["secret"]
    log = read(ui.client_log)
    require(all(s not in log for s in (token, "Your recovery codes", "Your 2FA token", "Click here to open 2FA")),
            "setup data in chat log")
    return TOTP(base64.b32decode(token), 6, SHA1(), 30)


def admitted(server, count):
    wait(lambda: read(server.log).count(NAME + " joined the game") == count,
         "arrival at " + server.root.name, server.process, 18)
    time.sleep(1)
    print("Joined", server.root.name)


def logout(form, server):
    limboauth.cooldown()
    start = len(read(server.log))
    form.pause(1)
    form.accept()
    wait(lambda: NAME + " left the game" in read(server.log)[start:], "logout", server.process, 12)
    time.sleep(1)


def challenge(ui):
    limboauth.cooldown()
    form = join(ui, limboauth.LOGIN)
    start = len(read(ui.client_log))
    form.enter(PASSWORD)
    response(ui, start, limboauth.CODE)
    form.popup()
    limboauth.cooldown()
    return form


def denial_visible(ui):
    # Reviewed "Harness admission declined" at 960x540, GUI scale 2. Only compare the white
    # pixels of the reason line, ignoring shadows, the background and the cursor position.
    pixels = subprocess.check_output(["import", "-window", ui.window, "-crop", "400x32+280+242",
                                      "-depth", "8", "gray:-"], env=ui.env, timeout=6)
    mask = bytes(v > 200 for v in pixels)
    return hashlib.sha256(mask).hexdigest() == "d5e11756628e2fd3ab745f3fd2b9f07d1fb7212485546e4eb60e25b1ed065857"


def veto(ui, network, first, second, authenticator, form):
    before = [(server, len(read(server.log))) for server in (first, second)]
    cancelled = "Harness declined post-authorization"
    require(cancelled not in read(network.log), "unexpected veto during registration")
    start = len(read(ui.client_log))
    form.enter(code(authenticator, ui))
    submitted = int(time.time()) // 30
    wait(lambda: cancelled in read(network.log), "post-authorization veto", network.process, 15)
    wait(lambda: denial_visible(ui), "Harness admission declined on disconnect screen", ui.runner, 8)
    require(not form.bounds(), "stale login form after veto")
    ui.shot("post-authorization-denial")
    if "LimboAuth >> Successfully logged in!" in read(ui.client_log)[start:]:
        print("Received login success before denial")
    ui.click(480, 328)  # Back to Server List
    retry = challenge(ui)
    for server, offset in before:
        require(NAME not in read(server.log)[offset:], "backend saw declined player")
    print("Verified refusal and fresh two-step prompt before backend admission")
    return retry, submitted


def limbo_flow(ui, network, first, second, test_veto):
    form = register(ui, network, interrupt=not test_veto)
    admitted(first, 1)
    limboauth.cooldown()
    form.pause(0)
    ui.click(345, form.popup()[0] + 102)
    form.enter(PASSWORD)
    authenticator = wait(lambda: qr(ui), "enrollment QR", ui.runner, 10)
    form.accept()
    form.accept()
    require(not form.bounds(), "recovery codes still open")
    print("Completed LimboAuth enrollment")
    logout(form, first)
    form = challenge(ui)
    previous = -1
    if test_veto:
        form, previous = veto(ui, network, first, second, authenticator, form)
    form.enter(code(authenticator, ui, previous))
    admitted(first, 2)
    if test_veto:
        require("Harness allowed post-authorization" in read(network.log), "missing retry approval")
    # Leave a backend form open across a transfer. No command is sent to either backend.
    prompt = "Please, login with the command: /login <password>"
    first.console('tellraw ' + NAME + ' {"text":"' + prompt + '"}')
    response(ui, 0, prompt)
    form.popup()
    network.console("send " + NAME + " second")
    admitted(second, 1)
    require(not form.bounds(), "old backend form still open")
    require("Duplicate handler name" not in read(ui.client_log), "duplicate Forge filter on backend change")
    limboauth.cooldown()
    form.pause(0)
    ui.click(600, form.popup()[0] + 102)
    form.enter(code(authenticator, ui))
    # The result is consumed by the dialog. Prove the change with a fresh password-only login.
    time.sleep(1)
    ui.x("key", "Escape")
    logout(form, second)
    start = len(read(ui.client_log))
    limboauth.cooldown()
    form = join(ui, limboauth.LOGIN)
    form.enter(PASSWORD)
    admitted(first, 3)
    require(limboauth.CODE not in read(ui.client_log)[start:], "second factor still enabled")
    logout(form, first)
    require("Error executing task on Client" not in read(ui.client_log), "failed client task")


def run(root, args, launch):
    if args.live_plugin == "authme":
        server = paper(root / "paper", args)
        with server.running(1):
            require("AuthMe 6.1.0 build n.2795 successfully enabled!" in read(server.log), "AuthMe startup")
            with launch(server) as ui:
                authme_flow(ui)
                ui.quit()
    else:
        VANILLA.verify(args.runtime)
        first, second = (backend(root / name, args) for name in ("first", "second"))
        test_veto = args.live_plugin == "limboauth-veto"
        options = SimpleNamespace(runtime=args.runtime, proxies=args.runtime, proxy_java=args.server_java,
                                  mcharness=args.mcharness, registration_timeout=not test_veto)
        network = limboauth.proxy(root / "velocity", options, first, second, veto_plugin=test_veto)
        with first.running(1), second.running(1), network.running(1), launch(network) as ui:
            limbo_flow(ui, network, first, second, test_veto)
            ui.quit()
