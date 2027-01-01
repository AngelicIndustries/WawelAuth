"""Exercise client-only AuthMe two-step login through ViaRewind on an isolated Paper server."""
import base64
import hashlib
import re
import secrets
import shutil
import socket
import time

from cryptography.hazmat.primitives.hashes import SHA1
from cryptography.hazmat.primitives.twofactor.totp import TOTP

from plugin_forms import CONFIRM, FORM, PLUGIN_BUTTON, enter, focus, leave, register, screen, select
from forge import HOST, Distribution, Server, arguments, private_game, read, require, run, wait

PAPER = Distribution("Paper", "paper-1.21.11-133.jar", ("--nogui", "--nojline"),
                     "2b1e11c038d4ea44d7932c3bbd00c41b120f7e5b7824dd008fdc4dd18e5e8db1",
                     "Loading Paper 1.21.11-133-")
PLUGINS = {
    "AuthMe-6.1.0-Paper.jar": "5fcab1fe8c3bc367880c7d4c2d10788c5e654963f51e3e807acb3ada0d60ce07",
    "ViaVersion-5.13.2.jar": "89272f936bc2248a0329a35962f1d8ef56ce0fb4f1bab203ecb6145502f4dc00",
    "ViaBackwards-5.13.2.jar": "5fa205c1fc9d2c87553bae9ef6f97a1519f4c17c71b5438ae58a46ac0e600dc0",
    "ViaRewind-4.2.1.jar": "6a3e948325025d521c881fc1be55aca4069ad58e1e8eca00aea90f0c2d4f74a6",
}


def prepare(root, args, dist, *, plugins=PLUGINS, eula=None):
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    server = Server(root, args.java, port, "stock", dist)
    server.start_timeout = 210
    server.jvm_args = ("-Xmx1536m", "-XX:ActiveProcessorCount=4")
    root.mkdir()
    private_game(root, root)
    shutil.copyfile(args.runtime / dist.jar, root / dist.jar)
    shutil.copyfile(eula or args.runtime / "eula.txt", root / "eula.txt")
    (root / "server.properties").write_text(
        f"server-ip={HOST}\nserver-port={port}\nonline-mode=false\nenforce-secure-profile=false\n"
        "enable-query=false\nenable-rcon=false\nview-distance=3\nsimulation-distance=3\n"
        "generate-structures=false\nlevel-type=minecraft:flat\nallow-nether=false\nlevel-seed=913\n"
        'generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1}]}\n')
    (root / "spigot.yml").write_text("commands:\n  log: false\n")
    config = root / "plugins/AuthMe/config.yml"
    config.parent.mkdir(parents=True)
    for name, digest in plugins.items():
        source = args.runtime / name
        require(hashlib.sha256(source.read_bytes()).hexdigest() == digest, "wrong " + name)
        shutil.copyfile(source, root / "plugins" / name)
    # Clients predating Paper dialogs use chat prompts.
    config.write_text("""settings:
    sessions:
        enabled: false
    restrictions:
        loginTimeout: 180
        registerTimeout: 180
    registration:
        dialog:
            preJoin:
                enable: false
            postJoin:
                enable: false
""")
    return server


def enroll(c):
    # The external test authenticator sees only the response to setup on this new fixture account.
    # Never follow the QR link or include the enrollment message in diagnostics.
    start = len(read(c.output))
    c.append("chat /2fa add")
    response = wait(lambda: re.search(r"Your secret code is ([A-Z2-7]+)\.", read(c.output)[start:]),
                    "fixture enrollment", c.process, 12)
    authenticator = TOTP(base64.b32decode(response.group(1)), 6, SHA1(), 30)
    now = int(time.time())
    c.append("chat /2fa confirm " + authenticator.generate(now).decode())
    wait(lambda: "Successfully enabled two-factor authentication" in read(c.output)[start:],
         "enrollment confirmation", c.process, 12)
    return authenticator, now // 30


def exercise(c, server):
    select(c, server, "WaAlpha")
    c.append("guiscale 2")
    c.append("resize 854 480")
    enter(c, server, "WaAlpha", "Please, register")
    focus(c)
    password = secrets.token_hex(10)
    register(c, password)
    wait(lambda: "Successfully registered!" in read(c.output), "registration", c.process, 12)
    screen(c)
    print("Registered a disposable player")
    authenticator, enrolled = enroll(c)
    print("Confirmed enrollment with the external test authenticator")
    leave(c, server, "WaAlpha")
    enter(c, server, "WaAlpha", "Please, login")
    focus(c)
    start = len(read(c.output))
    c.append("type " + password)
    c.append("press 10")
    wait(lambda: "Please submit your two-factor authentication code" in read(c.output)[start:],
         "AuthMe challenge", c.process, 12)
    screen(c, FORM)
    print("Received the two-factor challenge")
    c.append("shot challenge")
    # A single negative fixture, deliberately outside the valid time window.
    c.append("type " + authenticator.generate(int(time.time()) - 3600).decode())
    c.append("press 10")
    wait(lambda: "Invalid code!" in read(c.output)[start:], "expired code response", c.process, 12)
    screen(c, FORM)
    require("Successful login!" not in read(c.output)[start:], "unexpected early sign-in")
    print("Expired code rejected in the same screen")
    c.append("shot retry")
    # Confirmation consumes its code. Wait for a fresh period and leave time for delivery.
    wait(lambda: int(time.time()) // 30 > enrolled and time.time() % 30 < 26,
         "new authenticator period", c.process, 40)
    c.append("type " + authenticator.generate(int(time.time())).decode())
    c.append("press 10")
    wait(lambda: "Successful login!" in read(c.output)[start:], "two-factor sign-in", c.process, 12)
    screen(c)
    c.append("gui menu")
    c.append("wait 4")
    c.append("click " + PLUGIN_BUTTON)
    screen(c, CONFIRM)
    c.append("press 0")
    screen(c)
    print("Completed two-step sign-in and cancelled logout")
    leave(c, server, "WaAlpha")
    for logfile in (c.output, server.log, c.game / "logs/latest.log", server.root / "logs/latest.log"):
        require(password not in read(logfile), "fixture password appeared in game output")


def scenario(root, args, c, dist):
    server = prepare(root / "paper", args, dist)
    with server.running(1):
        require("AuthMe 6.1.0 build n.2795 successfully enabled!" in read(server.log), "wrong AuthMe")
        exercise(c, server)


if __name__ == "__main__":
    parser = arguments(__doc__, distribution=PAPER)
    parser.set_defaults(mode="stock")
    args = parser.parse_args()
    require("eula=true" in read(args.runtime / "eula.txt").splitlines(), "use an EULA-accepted installation")
    run(args, scenario)
