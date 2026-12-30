"""Client-only plugin forms on loopback Velocity, LimboAuth and two vanilla 1.7.10 servers."""
import base64
import hashlib
import re
import secrets
import subprocess
import time
from urllib.parse import parse_qs, urlsplit
from pathlib import Path
import shutil

from cryptography.hazmat.primitives.hashes import SHA1
from cryptography.hazmat.primitives.twofactor.totp import TOTP

from plugin_forms import FORM, PLUGIN_BUTTON, enter, focus, leave, register, screen, select
from proxy_fixture import VELOCITY, port, velocity, velocity_plugin
from forge import Distribution, Server, arguments, prepare_server, read, require, run, wait

VANILLA = Distribution("Vanilla", "minecraft-1.7.10-server.jar", ("nogui",),
                       "c70870f00c4024d829e154f7e5f4e885b02dd87991726a3308d81f513972f3fc")
PLUGINS = {
    "limboapi-1.2.0.jar": "25582ebf5567fec1c20a03ad2c6e01fa05911a76749c67e7b0192acf508f7d31",
    # Elytrium's dev-build uses the generic Velocity Ratelimiter API. The release has the same file name.
    "limboauth-1.1.14.jar": "38ffe327987a54a38fb07e467a17a95b8e80989123f9f17aa2e75562ca8224fc",
}


def proxy(root, args, first, second):
    server = velocity(root, args, first, second, "NONE",
                      ("Loaded plugin limboapi 1.2.0", "Loaded plugin limboauth 1.1.14"))
    config = root / "plugins/limboauth/config.yml"
    config.parent.mkdir(parents=True)
    for name, digest in PLUGINS.items():
        source = args.runtime / name
        require(hashlib.sha256(source.read_bytes()).hexdigest() == digest, "wrong " + name)
        shutil.copyfile(source, root / "plugins" / name)
    # Generate all stock messages first. Partial configs leave {PRFX} unexpanded.
    with server.running(0):
        pass
    timeout = "15000" if args.registration_timeout else "120000"
    data = config.read_text()
    for key, value in (("force-offline-mode", "true"), ("force-offline-uuid", "true"),
                       ("auth-time", timeout), ("qr-generator-url", '"http://127.0.0.1/"'),
                       ("destroy-session", "TRUE"), ("totp", "TRUE")):
        data, count = re.subn(r"^( +"+key+r": )[^\n]+", r"\g<1>"+value, data, count=1, flags=re.M)
        require(count == 1, "missing setting " + key)
    config.write_text(data.replace("  mod:\n    enabled: true", "  mod:\n    enabled: false"))
    dependencies = [root / "plugins" / name for name in PLUGINS]
    velocity_plugin(root, args, "LimboVeto", [root / VELOCITY.jar, *dependencies], ("limboauth",))
    return server


NAME = "WaAlpha"
JOINED = NAME + " joined the game"
REGISTER = "LimboAuth >> Please, register using /register <password> <repeat password>"
LOGIN = "LimboAuth >> Please, login using /login <password>, you have 3 attempts."
CODE = "LimboAuth >> Please, enter your 2FA key using /2fa <key>"


def response(c, start, message):
    wait(lambda: message in read(c.output)[start:], "expected " + message, c.process, 15)


def admitted(c, server, start):
    wait(lambda: JOINED in read(server.log)[start:], "backend " + server.root.name, server.process)
    c.expect(NAME, 0, server.identity(NAME))
    screen(c)
    print("Verified client identity and arrival at", server.root.name)


def cooldown():
    # Stock LimboAuth spaces commands by five seconds, including enrollment and verification.
    time.sleep(5.4)


TOOLS = "industries.angelic.wawelauth.client.gui.LimboAuthScreen"


def open_controls(c, logout=False):
    # The left # opens 2FA. The red icon to its right opens logout directly.
    position = "40 16" if logout else PLUGIN_BUTTON
    c.append("gui menu")
    c.append("wait 6")  # Let Minecraft release the cursor before positioning it for the tooltip.
    c.append("mouse " + position)
    c.append("wait 5")
    c.append("shot limbo_hover_" + ("logout" if logout else "factor"))
    c.append("click " + position)
    c.append("mouse 0 0")
    screen(c, TOOLS)


def enroll(c, password):
    # Read only the newly generated QR of this synthetic player. Never open a server URL.
    cooldown()
    start = len(read(c.output))
    open_controls(c)
    c.append("shot limbo_tools")
    c.append("press 1")
    screen(c, TOOLS)
    c.append("shot limbo_enable")
    c.append("type " + password)
    c.append("press 10")
    c.append("wait 40")
    screen(c, TOOLS)
    c.append("shot limbo_enrollment")
    c.action("observe")
    shot = c.game / "screenshots/harness_limbo_enrollment.png"
    wait(lambda: shot.is_file(), "enrollment form", c.process, 5)
    try:
        qr = subprocess.run(["zbarimg", "--nodbus", "--quiet", "--raw", str(shot)],
                            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=5)
        require(qr.returncode == 0, "unreadable authenticator QR")
        uri = urlsplit(qr.stdout.decode().strip())
        require(uri.scheme == "otpauth" and uri.netloc == "totp" and NAME in uri.path, "wrong QR label")
        token, = parse_qs(uri.query)["secret"]
        authenticator = TOTP(base64.b32decode(token), 6, SHA1(), 30)
    finally:
        shot.unlink(missing_ok=True)
    c.append("press 12")
    screen(c, TOOLS)
    c.append("press 12")
    screen(c)
    for path in (c.output, c.game / "logs/latest.log", c.game / "logs/fml-client-latest.log"):
        log = read(path)
        require(token not in log and "Your recovery codes" not in log and "Your 2FA token" not in log,
                "enrollment material appeared in game output")
    require("Click here to open 2FA" not in read(c.output)[start:], "external QR link leaked into chat")
    return authenticator


def disable_factor(c, authenticator):
    cooldown()
    open_controls(c)
    c.append("press 2")
    screen(c, TOOLS)
    c.append("type " + authenticator.generate(int(time.time())).decode())
    c.append("press 10")
    c.append("wait 40")
    screen(c, TOOLS)
    c.append("shot limbo_disabled")
    c.append("press 4")
    screen(c)


def logout(c, server, disconnect=True):
    cooldown()
    before = len(read(server.log))
    open_controls(c, logout=True)
    c.append("shot limbo_logout")
    c.append("click 142 131")  # Click the label at GUI scale 2.
    c.append("mouse 0 0")
    screen(c, TOOLS)
    if not disconnect:
        c.append("shot limbo_stay")
        c.append("press 10")
        c.append("wait 40")
        screen(c, TOOLS)
        c.append("shot limbo_connected")
        c.append("press 4")
        screen(c)
        require(NAME + " left the game" not in read(server.log)[before:], "unchecked logout disconnected")
        c.expect(NAME, 0, server.identity(NAME))
        print("Cleared the remembered session and stayed connected")
        return
    # Cancel while unchecked. Reopening must restore the default before confirmation.
    c.append("press 4")
    screen(c)
    require(NAME + " left the game" not in read(server.log)[before:], "cancel disconnected the player")
    open_controls(c, logout=True)
    c.append("press 10")
    wait(lambda: NAME + " left the game" in read(server.log)[before:], "confirmed logout", server.process, 15)
    screen(c, "net.minecraft.client.gui.GuiMultiplayer")
    require(c.action("observe") == "absent", "still connected after logout")
    print("Cancelled logout, then confirmed and returned to Multiplayer")


def switch(c, network, source, target, dismiss=False):
    # A vanilla backend can send a literal prompt. Never submit anything to it.
    prompt = "Please, login with the command: /login <password>"
    start = len(read(c.output))
    source.console('tellraw ' + NAME + ' {"text":"' + prompt + '"}')
    response(c, start, prompt)
    screen(c, FORM)
    if dismiss:
        c.append("key 1")
        screen(c)

    start = len(read(target.log))
    network.console("send " + NAME + " " + target.root.name)
    admitted(c, target, start)
    # The fresh menu may expose proxy management, never the old backend sign-in.
    open_controls(c)
    c.append("press 4")
    screen(c)
    print("Cleared", "dismissed" if dismiss else "open", "prompt on transfer")


def veto(c, network, first, second, mark, password, authenticator):
    cancelled = "Harness declined post-authorization"
    require(cancelled not in read(network.log), "veto fired before valid second factor")
    start = len(read(c.output))
    submitted = int(time.time())
    c.append("type " + authenticator.generate(submitted).decode())
    c.append("press 10")
    wait(lambda: cancelled in read(network.log), "post-authorization event", network.process, 15)
    wait(lambda: c.action("disconnect") == "Harness admission declined", "veto reason", c.process, 15)
    screen(c, "net.minecraft.client.gui.GuiDisconnected")
    require(c.action("observe") == "absent", "player present after veto")
    # LimboAuth reports successful verification before it fires PostAuthorizationEvent.
    if "LimboAuth >> Successfully logged in!" in read(c.output)[start:]:
        print("Observed login success chat followed by denial")
    cooldown()
    enter(c, network, NAME, LOGIN)
    focus(c)
    start = len(read(c.output))
    c.append("type " + password)
    c.append("press 10")
    response(c, start, CODE)
    screen(c, FORM)
    cooldown()
    # Make a fresh code even when a fast reconnect falls within the previous time step.
    wait(lambda: int(time.time()) // 30 > submitted // 30, "next authenticator step", c.process, 32)
    for backend, offset in ((first, mark), (second, 0)):
        require(NAME not in read(backend.log)[offset:], "backend saw vetoed player")
    print("Veto preserved the reason, cleared the form and required both factors on retry")


def exercise(c, network, first, second):
    select(c, network, NAME)
    c.append("guiscale 2")
    c.append("resize 854 480")
    enter(c, network, NAME, REGISTER)
    focus(c)
    c.append("shot limbo_register")
    require(JOINED not in read(first.log), "premature admission")
    start = len(read(c.output))
    register(c, secrets.token_hex(1))
    response(c, start, "You entered a too short password")
    screen(c, FORM)
    c.append("shot limbo_retry")
    cooldown()
    password = secrets.token_hex(10)
    register(c, password)
    response(c, start, "LimboAuth >> Successfully registered!")
    admitted(c, first, 0)
    print("Retried registration in the form")
    authenticator = enroll(c, password)
    print("Enrolled the test authenticator")
    logout(c, first, disconnect=False)
    leave(c, first, NAME)
    cooldown()
    mark = len(read(first.log))
    enter(c, network, NAME, LOGIN)
    focus(c)
    c.append("shot limbo_login")
    start = len(read(c.output))
    c.append("type " + secrets.token_hex(8))
    c.append("press 10")
    response(c, start, "entered the wrong password")
    screen(c, FORM)
    require(JOINED not in read(first.log)[mark:], "backend reached with a rejected login")
    cooldown()
    start = len(read(c.output))
    c.append("type " + password)
    c.append("press 10")
    response(c, start, CODE)
    screen(c, FORM)
    c.append("shot limbo_code")
    require(JOINED not in read(first.log)[mark:], "backend reached before second factor")
    cooldown()
    start = len(read(c.output))
    c.append("type " + authenticator.generate(int(time.time()) - 3600).decode())
    c.append("press 10")
    response(c, start, CODE)
    screen(c, FORM)
    c.append("shot limbo_code_retry")
    require(JOINED not in read(first.log)[mark:], "unexpected admission")
    cooldown()
    veto(c, network, first, second, mark, password, authenticator)
    start = len(read(c.output))
    c.append("type " + authenticator.generate(int(time.time())).decode())
    c.append("press 10")
    response(c, start, "LimboAuth >> Successfully logged in!")
    admitted(c, first, mark)
    require("Harness allowed post-authorization" in read(network.log), "missing retry approval")
    print("Verified second factor and retry")
    switch(c, network, first, second)
    switch(c, network, second, first, dismiss=True)
    disable_factor(c, authenticator)
    print("Disabled the factor from the pause menu")
    logout(c, first)
    cooldown()
    mark = len(read(first.log))
    enter(c, network, NAME, LOGIN)
    focus(c)
    require(JOINED not in read(first.log)[mark:], "session was restored after logout")
    c.append("type " + password)
    c.append("press 10")
    admitted(c, first, mark)
    print("Logout required a fresh login. Password alone worked after turning off 2FA")
    leave(c, first, NAME)
    cooldown()
    mark = len(read(first.log))
    c.action("join")
    admitted(c, first, mark)
    print("Restored session stayed quiet")
    leave(c, first, NAME)
    for path in (c.output, network.log, first.log, second.log, c.game / "logs/latest.log"):
        require(password not in read(path), "fixture value appeared in game output")


def registration_timeout(c, network, first):
    select(c, network, NAME)
    c.append("guiscale 2")
    c.append("resize 854 480")
    enter(c, network, NAME, REGISTER)
    focus(c)
    c.append("type " + secrets.token_hex(4))
    wait(lambda: c.action("observe") == "absent", "first registration timeout", c.process, 30)
    screen(c, FORM)
    c.append("key 1")
    screen(c, "net.minecraft.client.gui.GuiDisconnected")
    require(c.action("observe") == "absent", "escape reconnected")
    print("Cancelled draft returned to the disconnect reason")
    enter(c, network, NAME, REGISTER)
    focus(c)
    password = secrets.token_hex(10)
    c.append("type " + password)
    c.append("key 15")
    c.append("type " + password[:5])
    wait(lambda: c.action("observe") == "absent", "registration timeout", c.process, 30)
    screen(c, FORM)
    c.append("shot draft_disconnected")
    c.append("wait 6")
    c.append("press 10")
    screen(c, FORM)
    require(c.action("observe") == "absent", "mismatching confirmation reconnected")
    c.append("type " + password[5:])
    c.append("wait 5")
    c.append("shot draft_complete")
    start = len(read(c.output))
    c.append("press 10")
    c.expect(NAME, 0, network.identity(NAME))
    response(c, start, REGISTER)
    screen(c, FORM)
    c.append("shot draft_confirm")
    c.action("observe")
    require(JOINED not in read(first.log), "registration was submitted before confirmation")
    c.append("press 10")
    response(c, start, "LimboAuth >> Successfully registered!")
    admitted(c, first, 0)
    for log in (c.output, network.log, first.log, c.game / "logs/latest.log"):
        require(password not in read(log), "fixture value appeared in game output")
    print("Verified manual reconnect and registration after a real timeout")
    leave(c, first, NAME)


def scenario(root, args, c, dist):
    def backend(name):
        server = Server(root / name, args.java, port(), "stock", dist)
        prepare_server(args.runtime, server.root, server.port, None, "stock", dist)
        server.jvm_args = ("-Xmx512m", "-XX:ActiveProcessorCount=2")
        return server
    first = backend("first")
    with first.running(1):
        second = backend("second")
        with second.running(1):
            network = proxy(root / "proxy", args, first, second)
            with network.running(1):
                if args.registration_timeout:
                    registration_timeout(c, network, first)
                else:
                    exercise(c, network, first, second)


if __name__ == "__main__":
    parser = arguments(__doc__, distribution=VANILLA)
    parser.add_argument("--proxy-java", type=Path, required=True)
    parser.add_argument("--registration-timeout", action="store_true", help="keep an unfinished form through a real timeout")
    parser.set_defaults(mode="stock")
    args = parser.parse_args()
    require(shutil.which('zbarimg'), 'install ZBar for the disposable authenticator test')
    args.proxies = args.runtime
    VELOCITY.verify(args.runtime)
    run(args, scenario)
