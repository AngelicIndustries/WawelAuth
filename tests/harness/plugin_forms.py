"""Shared 1.7.10 client interactions for the plugin login scenarios."""
from forge import read, require, wait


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
FORM = "industries.angelic.wawelauth.client.gui.PluginLoginScreen"
CONFIRM = "industries.angelic.wawelauth.client.gui.PluginLoginControls$Logout"


def screen(c, expected="none"):
    start = len(read(c.log))
    c.append("wait 10")
    c.append("chatstate")
    c.action("observe")
    require("chatstate screen=" + expected + " " in read(c.log)[start:], "expected screen " + expected)


def focus(c):
    screen(c, FORM)
    c.append("key 15")
    c.action("observe")


def register(c, value):
    c.append("type " + value)
    c.append("key 15")
    c.append("type " + value)
    c.append("press 10")
