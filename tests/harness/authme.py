"""Exercise client-only AuthMe forms on an unmodified, offline-mode loopback Crucible server."""
import hashlib
from pathlib import Path
import secrets
import shutil
import socket

from forge import CRUCIBLE, HOST, Server, arguments, prepare_server, read, require, run, wait
from server_status import replies

AUTHME = "d03928587e4cce944f5fe7bce4d7baf975ede3d047d0cba96a339a4ea05f29f0"


def select(c, server, name):
    c.action(f"ping {server.port}")
    wait(lambda: c.action("status") == "stock", "stock server ping", c.process, 12)
    c.action(f"open {name} OFF stock")
    require(c.action("pick") == server.identity(name), "wrong offline player")
    print("Selected", name)


def enter(c, server, name, expected):
    start = len(read(c.output))
    c.action("join")
    c.expect(name, 0, server.identity(name))
    wait(lambda: expected in read(c.output)[start:], "plugin response " + expected, c.process, 15)
    require("[CHAT] [Wawel Auth] Follow" not in read(c.output)[start:], "unexpected reminder")
    print("Verified", expected)


def leave(c, server, name):
    start = len(read(server.log))
    c.action("leave")
    wait(lambda: name + " left the game" in read(server.log)[start:], "logout", server.process)
    require(c.action("observe") == "absent", "client still connected")


PLUGIN_BUTTON = "16 16"  # Center of the plugin button in the pause menu.
FORM = "industries.angelic.wawelauth.client.gui.AuthMeScreen"
CONFIRM = "industries.angelic.wawelauth.client.gui.AuthMeControls$Logout"


def screen(c, expected="none"):
    start = len(read(c.log))
    c.append("wait 10")
    c.append("chatstate")
    c.action("observe")
    require("chatstate screen=" + expected + " " in read(c.log)[start:], "expected screen " + expected)


def open_picker(c):
    c.append("screen net.minecraft.client.gui.GuiMultiplayer")
    c.append("mouse 340 87")
    c.append("wait 12")
    c.append("click 340 87")
    screen(c, "industries.angelic.wawelauth.client.gui.VanillaAccountPickerScreen")


def cycle_assistance(c, modes):
    open_picker(c)
    c.append("shot assistance_initial")
    for mode in modes:
        c.append("press 8")
        c.append("wait 4")
        c.append("shot assistance_" + mode)
    c.append("key 1")
    screen(c, "net.minecraft.client.gui.GuiMultiplayer")
    c.append("key 1")
    c.action("observe")
    print("Cycled picker assistance through", ", ".join(modes))


def focus(c):
    screen(c, FORM)
    c.append("key 15")
    c.action("observe")


def register(c, value):
    c.append("type " + value)
    c.append("key 15")
    c.append("type " + value)
    c.append("press 10")


def scenario(root, args, c, dist):
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    server = Server(root / "server", args.java, port, "stock", dist)
    prepare_server(args.runtime, server.root, port, None, "stock", dist)
    # Crucible's command audit otherwise records plugin password arguments, even on loopback.
    (server.root / "spigot.yml").write_text("commands:\n  log: false\n")
    plugins = server.root / "plugins"
    config = plugins / "AuthMe/config.yml"
    config.parent.mkdir(parents=True)
    shutil.copyfile(args.authme, plugins / "AuthMe.jar")
    config.write_text("settings:\n    sessions:\n        enabled: true\n    restrictions:\n        timeout: 120\n")
    with server.running(1):
        require("AuthMe 5.4.0 build n.1877 correctly enabled!" in read(server.log), "wrong plugin")
        require(not list((server.root / "mods").rglob("*.jar")), "unexpected server mod")
        for marked in (False, True):
            require(set(replies(port, marked)) == {"none"}, "server advertised WA")
        select(c, server, "WaAlpha")
        c.append("guiscale 2")
        c.append("resize 854 480")
        enter(c, server, "WaAlpha", "Please, register")
        screen(c, FORM)
        c.append("shot register")
        c.append("press 0")
        c.append("wait 4")
        c.append("type Example")
        c.append("wait 4")
        c.append("shot masked")
        c.append("click 324 122")
        c.append("wait 4")
        c.append("shot visibility")
        c.append("press 1")  # Switching back clears the example and resets visibility.
        c.append("click 215 110")
        # Random test-only value in a private disposable instance, never an existing credential.
        register(c, secrets.token_hex(2))
        wait(lambda: "Your password is too short or too long!" in read(c.output),
             "stock length rejection", c.process, 10)
        screen(c, FORM)
        c.append("shot registration_retry")
        # No click or tab change. The form should have cleared both fields and refocused the first.
        value = secrets.token_hex(10)
        register(c, value)
        wait(lambda: "Successfully registered!" in read(c.output), "registration", c.process, 10)
        screen(c)
        print("Retried registration in the same form after a length rejection")
        c.append("gui menu")
        c.append("wait 4")
        c.append("shot signed_in")
        c.append("mouse " + PLUGIN_BUTTON)
        c.append("wait 4")
        c.append("shot logout_hover")
        c.append("click " + PLUGIN_BUTTON)
        screen(c, CONFIRM)
        c.append("shot confirm_logout")
        c.append("press 1")
        screen(c)
        require("Logged out successfully!" not in read(c.output), "cancel logged out")
        print("Cancelled logout after registration")
        leave(c, server, "WaAlpha")
        enter(c, server, "WaAlpha", "Logged-in due to Session Reconnection")
        start = len(read(c.output))
        screen(c)
        c.append("screen net.minecraft.client.gui.GuiChat")
        c.append("wait 4")
        c.append("shot chat_menu")
        c.append("click " + PLUGIN_BUTTON)
        screen(c, "net.minecraft.client.gui.GuiChat")
        c.append("key 1")
        screen(c)
        print("Chat has no plugin button")
        c.append("gui menu")
        c.append("click " + PLUGIN_BUTTON)
        screen(c, CONFIRM)
        c.append("press 0")
        wait(lambda: "Logged out successfully!" in read(c.output)[start:], "confirmed logout", c.process, 8)
        print("Confirmed logout after session restoration")
        wait(lambda: "Please, login" in read(c.output)[start:], "plugin logout", c.process, 12)
        screen(c, FORM)
        c.append("shot login")
        c.append("key 1")
        c.append("wait 120")
        screen(c)
        print("Dismissed login stayed closed through reminders")
        c.append("gui menu")
        c.append("mouse 90 20")
        c.append("wait 4")
        c.append("shot signed_out")
        c.append("click " + PLUGIN_BUTTON)
        screen(c, FORM)
        c.append("key 1")
        leave(c, server, "WaAlpha")
        enter(c, server, "WaAlpha", "Please, login")
        focus(c)
        c.append("type " + value)
        c.append("key 28")
        wait(lambda: "Successful login!" in read(c.output)[start:], "sign-in", c.process, 10)
        screen(c)
        print("Signed in after logout")
        start = len(read(c.output))
        c.append("gui menu")
        c.append("click " + PLUGIN_BUTTON)
        screen(c, CONFIRM)
        c.append("key 1")
        screen(c)
        require("Logged out successfully!" not in read(c.output)[start:], "escape logged out")
        for logfile in (c.output, server.log, c.game / "logs/latest.log", server.root / "logs/latest.log"):
            require(value not in read(logfile), "fixture value appeared in game output")
        print("Verified game logs")
        leave(c, server, "WaAlpha")
        select(c, server, "WaBeta")
        cycle_assistance(c, ("off", "authme", "auto"))
        enter(c, server, "WaBeta", "Please, register")
        screen(c, FORM)
        c.append("key 1")
        leave(c, server, "WaBeta")
        cycle_assistance(c, ("off",))
        enter(c, server, "WaBeta", "Please, register")
        screen(c)
        start = len(read(c.log))
        c.append("gui menu")
        c.append("click " + PLUGIN_BUTTON)
        c.append("wait 3")
        c.append("press 4")  # Back to game, still on the pause menu
        wait(lambda: "pressed 4 on GuiIngameMenu" in read(c.log)[start:], "disabled server assistance", c.process, 6)
        print("Server opt-out suppressed the popup and menu button")
        leave(c, server, "WaBeta")

        # Reopen the saved row without resetting its sign-in setting.
        open_picker(c)
        c.append("shot account_picker")
        c.append("key 199")
        c.append("key 28")
        screen(c, "net.minecraft.client.gui.GuiMultiplayer")
        c.append("mouse 215 82")
        c.append("wait 4")
        c.append("click 215 82")
        c.append("press 1")
        c.expect("WaAlpha", 0, server.identity("WaAlpha"))
        start = len(read(c.output))
        c.append("chat /logout")
        wait(lambda: "Please, login" in read(c.output)[start:], "login after account change", c.process, 15)
        screen(c)
        print("Disabled assistance survived switching back to WaAlpha")
        leave(c, server, "WaAlpha")


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--authme", type=Path, required=True)
    parser.set_defaults(mode="stock", server="crucible")
    args = parser.parse_args()
    require(args.server == "crucible", "requires Crucible")
    require(hashlib.sha256(args.authme.read_bytes()).hexdigest() == AUTHME, "expected AuthMe 5.4.0-b1877")
    run(args, scenario)
