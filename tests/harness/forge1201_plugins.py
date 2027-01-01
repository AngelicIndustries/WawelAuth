"""Client-only plugin dialogs with literal stock replies and synthetic, fixed commands on loopback."""
import json
from pathlib import Path
import subprocess
import time
from zipfile import ZipFile

from forge import read, require, wait


def install(root, java):
    (root / "mods/wawelauth.jar").unlink()
    properties = root / "server.properties"
    properties.write_text(properties.read_text().replace("online-mode=true", "online-mode=false"))
    classes = root / "commands"
    libraries = [str(path) for path in (root / "libraries").rglob("*.jar")]
    subprocess.run([java.with_name("javac"), "-proc:none", "-cp", ":".join(libraries), "-d", classes,
                    Path(__file__).with_name("PluginCommands.java")], check=True)
    with ZipFile(root / "mods/waforms.jar", "w") as mod:
        mod.writestr("META-INF/mods.toml", '''modLoader="javafml"
loaderVersion="[47,)"
license="MIT"
[[mods]]
modId="waforms"
version="1"
displayName="WA synthetic plugin commands"
displayTest="IGNORE_ALL_VERSION"
''')
        for path in classes.rglob("*.class"):
            mod.write(path, path.relative_to(classes))


class PluginWindow:
    def __init__(self, ui):
        self.ui = ui

    def bounds(self):
        strip = subprocess.check_output(["import", "-window", self.ui.window, "-crop", "1x540+230+0",
                                         "-depth", "8", "rgb:-"], env=self.ui.env, timeout=6)
        border = bytes.fromhex("666a6d") * 2
        panel = bytes.fromhex("222426") * 3
        start, end = strip.find(border + panel), strip.rfind(panel + border)
        if 0 <= start < end:
            return start // 3, end // 3 + 5

    def popup(self):
        return wait(self.bounds, "plugin popup", self.ui.runner, 6)

    def enter(self, text, tabs=False):
        top, _ = self.popup()
        self.ui.click(334, top + (150 if tabs else 102))
        self.ui.type_input(text)
        self.ui.x("key", "Return")

    def accept(self):
        _, bottom = self.popup()
        self.ui.click(600, bottom - 38)

    def pause(self, slot):
        self.ui.x("key", "Escape")
        self.ui.click(32 + 48 * slot, 32)
        self.popup()


def replay(ui):
    game = ui.client_log.parents[1]
    events = []
    register = "Please, register to the server with the command: /register <password> <ConfirmPassword>"
    login = "Please, login with the command: /login <password>"
    limbo = "LimboAuth >> "

    def console(line):
        ui.server.stdin.write(line + "\n")
        ui.server.stdin.flush()

    def say(text):
        console("tellraw @a " + json.dumps(dict(text=text, color="aqua")))
        time.sleep(.45)

    def sent(action=None):
        if action:
            events.append(action)
            wait(lambda: read(ui.log).count("WA forms fixture accepted ") >= len(events), action, ui.server, 5)
        actual = [line.split("WA forms fixture accepted ", 1)[1] for line in read(ui.log).splitlines()
                  if "WA forms fixture accepted " in line]
        require(actual == events, "unexpected plugin commands " + repr(actual))
        if action:
            print("Verified command", action, flush=True)

    def joined(n):
        wait(lambda: read(ui.log).count("WAStartup joined the game") == n, "join", ui.runner, 15)
        time.sleep(1.6)

    form = PluginWindow(ui)
    bounds, popup, enter, accept, pause = form.bounds, form.popup, form.enter, form.accept, form.pause
    ui.click(480, 100)
    ui.click(850, 30)
    ui.picker_ready(0, 0)
    ui.shot("plugin-setting")
    for mode in (b"off", b"authme", b"limboauth", None):
        ui.pick_action(2)
        saved = (game / "servers.dat").read_bytes()
        require((b"wawelPluginForms" in saved) == (mode is not None) and (mode is None or mode in saved),
                "unexpected plugin setting")
    ui.x("key", "Escape")
    ui.join_prompt(0, 0)
    ui.shot("choose-launcher")
    ui.pick_row(0)
    joined(1)
    require(b"wawelLauncher" in (game / "servers.dat").read_bytes(), "launcher selection not saved")
    say("<player> " + login)
    require(not bounds(), "opened from a prefixed message")
    say(register)
    top, _ = popup()
    ui.shot("authme-register")
    ui.click(334, top + 150)
    ui.x("type", "synthetic")
    console("kick WAStartup Registration timeout")
    wait(lambda: "WAStartup left the game" in read(ui.log), "timeout", ui.server)
    time.sleep(1)
    top, _ = popup()
    ui.shot("interrupted")
    ui.click(334, top + 150)
    ui.x("type", "synthetic")
    accept()
    joined(2)
    say(register)
    popup()
    sent()
    ui.shot("registration-restored")
    accept()
    sent("register")
    say("Successfully registered!")
    say(login)
    enter("synthetic", True)
    sent("login")
    say("Please submit your two-factor authentication code with /2fa code <code>")
    enter("007123")
    sent("authme-code")
    say("Successful login!")
    pause(0)
    ui.shot("authme-logout")
    accept()
    sent("logout")
    say("Logged out successfully!")
    ui.disconnect("WAStartup", 2)
    ui.click(480, 100)
    ui.click(271, 450)
    joined(3)
    say(limbo + "Please, login using /login <password>, you have 3 attempts.")
    popup()
    ui.shot("limbo-login")
    enter("synthetic")
    sent("login")
    say(limbo + "You've entered the wrong password, you have 2 attempts left.")
    ui.shot("limbo-rejected")
    enter("synthetic")
    sent("login")
    say(limbo + "Please, enter your 2FA key using /2fa <key>")
    enter("007123")
    sent("limbo-code")
    say(limbo + "Successfully logged in!")
    pause(0)
    ui.shot("limbo-tools")
    ui.click(345, popup()[0] + 102)
    enter("synthetic")
    sent("enable")
    say(limbo + "Successfully enabled 2FA!")
    say(limbo + "Your 2FA token (Click to copy): " + "A" * 32)
    say(limbo + "Your recovery codes (Click to copy): aaaa-bbbb-cccc-dddd")
    ui.shot("limbo-key")
    ui.x("key", "Escape")
    popup()
    accept()
    ui.shot("limbo-codes")
    ui.x("key", "Escape")
    popup()
    accept()
    require("aaaa-bbbb" not in read(ui.client_log) and "A" * 32 not in read(ui.client_log),
            "setup data leaked to chat log")
    pause(0)
    ui.click(600, popup()[0] + 102)
    enter("007123")
    sent("disable")
    say(limbo + "Successfully disabled 2FA!")
    ui.x("key", "Escape")
    pause(1)
    ui.shot("limbo-logout")
    accept()
    sent("destroy")
    say(limbo + "Your session is now destroyed, you'll need to log in again after reconnecting.")
    wait(lambda: read(ui.log).count("WAStartup left the game") == 3, "logout disconnect", ui.server, 6)
    time.sleep(.8)
    ui.click(480, 100)
    ui.click(850, 30)
    ui.picker_ready(0, 0)
    ui.pick_action(2)  # Automatic -> Disabled
    ui.x("key", "Escape")
    ui.x("key", "Escape")
    time.sleep(.6)
    ui.click(480, 297)  # Reopen from the title screen and load servers.dat again.
    time.sleep(1)
    ui.click(480, 100)
    ui.click(271, 450)
    joined(4)
    say(login)
    wait(lambda: read(ui.client_log).count("[CHAT] " + login) >= 2, "disabled login prompt", ui.runner, 5)
    require(not bounds(), "disabled plugin forms opened after reload")
    ui.disconnect("WAStartup", 4)
    print("Verified disabled setting on a fresh server list", flush=True)

    # Plain servers supply no WA provider list. Bind an offline row, clear it, then pick it on Join.
    ui.click(928, 30)
    ui.click(240, 190)
    ui.click(384, 482)
    ui.login_form(offline=True)
    ui.type_input("WorldTest")
    ui.x("key", "Return")
    time.sleep(.6)
    ui.x("key", "Escape")
    ui.click(480, 100)
    ui.click(850, 30)
    ui.picker_ready(1, 0)
    ui.pick_row(1)
    ui.x("key", "Escape")
    saved = game / "servers.dat"
    require(b"wawelAccountId" in saved.read_bytes() and b"wawelLauncher" not in saved.read_bytes(),
            "offline account did not replace Launcher")
    ui.x("mousemove", "--window", ui.window, "676", "108", "keydown", "Shift_L")
    ui.x("click", "1", "keyup", "Shift_L")
    wait(lambda: b"wawelAccountId" not in saved.read_bytes(), "clear offline account", ui.runner, 6)
    ui.join_prompt(1, 0)
    ui.shot("choose-offline")
    ui.pick_row(1)
    wait(lambda: ui.server_events("WorldTest joined the game") == 1, "offline profile", ui.runner, 15)
    time.sleep(1.6)
    say(login)
    require(not bounds(), "changing accounts lost the server opt-out")
    ui.disconnect("WorldTest", 1)
    profile = ui.log.parent / "world/playerdata/34aa4ceb-7585-3c32-9d38-3e6e68d6a53b.dat"
    require(profile.is_file(), "unexpected offline profile UUID")
    print("Verified selected offline account and server preference after switching", flush=True)
    require("synthetic" not in read(ui.client_log).replace(str(game), ""), "command input in client log")
    sent()
    ui.quit()
