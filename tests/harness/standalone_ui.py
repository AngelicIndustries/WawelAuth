"""Drive WA's standalone account screens using a disposable Minecraft client."""
from argparse import ArgumentParser
from contextlib import closing
import base64
import sqlite3
from pathlib import Path
import json
import re
import shutil
import signal
import socket
import struct
import tempfile
import zlib

from forge import (CRUCIBLE, HOST, Server, client, prepare_server, read, receipt, registration_screen,
                   require, terminate, wait)

MANAGER = "StandaloneAccountManagerScreen"
LOGIN = "VanillaLoginScreen"
PICKER = "VanillaAccountPickerScreen"
PROXY = "StandaloneProxyScreen"

# Include populated lists, provider-specific actions, feedback, and a dirty form.
RESIZE_SHOTS = {"two_accounts", "remove_account", "offline_login", "preview", "picker", "proxy_draft", "lan",
                "local_manager", "validation", "factor"}


# 64x64 RGBA checkerboard. Exercise the real image decoder without needing an image library.
SKIN = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAgklEQVR42u3YsRUAEBBEwatJG8rRhFqUoik6IOYmEF"
    "5gov82Shvr9Gavx/f6fQAAAAAAAACJAX7/4O0eAAAAAAAAyAygBAEAAAAAAAB7gBIEAAAAAAAA7AFKEAAAAAAAALAH"
    "KEEAAAAAAADAHqAEAQAAAAAAAHuAEgQAAAAAAAC+A9hDmFJKpd1+bwAAAABJRU5ErkJggg=="
)


def renderer_skin():
    """Keep overlays transparent. Some 1.7 renderers clear the whole hat quadrant on opaque test images."""
    def chunk(name, data):
        return struct.pack(">I", len(data)) + name + data + struct.pack(">I", zlib.crc32(name + data))

    def pixel(x, y):
        if (y < 16 and x < 32) or (16 <= y < 32 and x < 56) or (48 <= y and 16 <= x < 48):
            return b"\x32\x73\xaa\xff" if (x // 4 + y // 4) % 2 else b"\xca\x88\x4b\xff"
        return bytes(4)

    rows = b"".join(b"\0" + b"".join(pixel(x, y) for x in range(64)) for y in range(64))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, 64, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def saved_skin(actor):
    database = actor.game / "config/wawelauth/client/accounts.db"
    with closing(sqlite3.connect(database.as_uri() + "?mode=ro", uri=True)) as db:
        return db.execute("SELECT local_skin_path, local_skin_model FROM accounts "
                          "WHERE profile_name='WaBeta'").fetchone()


def replay(actor, args, registered=False):
    def action(command):
        actor.counter += 1
        actor.append(f"waui {actor.counter} {command}")
        try:
            return wait(lambda: receipt(read(actor.log), actor.counter), command, actor.process, 20)
        except RuntimeError as error:
            failures = re.findall(r"^\d+ (?:failed|tick failed|unknown).*", read(actor.log), re.M)
            raise RuntimeError(f"{command}: {failures[-1] if failures else error}") from error

    def capture(shot, viewport=None):
        if not args.shots:
            return
        name = "standalone_" + shot
        actor.append("wait 5")
        actor.append("shot " + name)
        wait(lambda: " shot " + name + "\n" in read(actor.log), "capture " + name, actor.process, 10)
        source = actor.game / ("screenshots/harness_" + name + ".png")
        require(source.is_file() and source.stat().st_size > 0, "missing " + name)
        if viewport:
            with source.open("rb") as png:
                header = png.read(24)
            require(header[12:16] == b"IHDR" and struct.unpack(">II", header[16:24]) == viewport[:2],
                    "wrong screenshot dimensions for " + name)
        shutil.copyfile(source, args.shots / (shot + ".png"))

    def check_sizes(screen, shot):
        def viewport():
            actor.append("wait 4")  # Allow rebuilt rows to be positioned and drawn.
            return tuple(map(int, action("viewport " + screen).split()))

        def resize(target):
            width, height, scale, _, _ = target
            actor.append(f"guiscale {scale}")
            actor.append(f"resize {width} {height}")
            actual = viewport()
            require(actual == target, f"{screen}: expected {target}, got {actual}")

        original = viewport()
        capture(shot, original)
        if shot in RESIZE_SHOTS:
            try:
                for width, height in ((320, 240), (640, 360)):
                    target = (2 * width, 2 * height, 2, width, height)
                    resize(target)
                    capture(f"{shot}_{width}x{height}", target)
            finally:
                resize(original)
            print("Verified", shot, "at 320x240 and 640x360, restored original viewport")

    def expect(screen, shot=None):
        def ready():
            nonlocal current
            current = action("state")
            return current == screen

        current = None
        try:
            wait(ready, screen, actor.process, 8)
        except TimeoutError as error:
            raise RuntimeError(f"expected {screen}, saw {current}") from error
        print("Verified", screen, shot or "")
        if shot:
            if args.sizes:
                check_sizes(screen, shot)
            else:
                capture(shot)

    def click(button):
        # Allow the screen to lay out dynamic account rows before testing mouse hits.
        actor.append("wait 3")
        action(f"click {button}")

    def check_preview(label, toggle):
        if not args.check_renderer:
            return
        modes = ["CAPE"] + (["ELYTRA"] if args.check_renderer == "elytra" else []) + ["NONE", "CAPE"]
        for i, mode in enumerate(modes):
            if i:
                click(toggle)
            actor.append("wait 5")
            state = action("preview")
            require(state.startswith(mode + "/SLIM/"), f"{label} expected {mode} with slim skin, got {state}")
            if i != len(modes) - 1:
                capture(label + "_" + mode.lower())
        print("Verified", label, state)

    def escape(target):
        actor.append("key 1")
        expect(target)

    def proxy_buttons(dirty):
        for button, enabled in ((3, dirty), (4, dirty), (5, not dirty)):
            require(action(f"enabled {button}") == str(enabled).lower(), f"wrong proxy button state for {button}")

    if registered:
        action("registered")
        expect(MANAGER, "local_manager")
        click(9)
        expect("StandaloneCredentials", "credentials")
        click(0)
        expect("StandaloneCredentials", "validation")
        click(2)
        expect("FactorScreen")
        wait(lambda: action("factor") == "OFF", "fresh two-step status", actor.process, 12)
        expect("FactorScreen", "factor")
        escape(MANAGER)
        escape("menu")
        return

    action("seed")
    if args.animated_cape:
        home = actor.game.parents[1] / "home"
        actor.append("guiscale 2")
        actor.append("resize 960 540")
        expect(MANAGER)
        failures = []
        for i, source in enumerate(args.animated_cape):
            gif = source.suffix.lower() == ".gif"
            shutil.copyfile(source, home / ("fixture.gif" if gif else "fixture.png"))
            action("dialog " + ("openGif" if gif else "open"))
            click(17)
            expect("StandaloneTextureScreen", f"cape_{i}_preview")
            click(5)
            expect(MANAGER)
            wait(lambda: action("capeFrame") != "none", "registered cape", actor.process, 12)
            frames = set()
            for sample in range(12):
                actor.append(f"wait {1 + sample % 4}")
                frames.add(action("capeFrame"))
                if sample in (1, 5, 9):
                    capture(f"cape_{i}_manager_{sample}")
            print(f"Cape {i}: {len(frames)} distinct texture samples")
            if "none" in frames or len(frames) < 2:
                failures.append(i)
            click(19)
            expect("StandaloneTextureScreen")
            click(5)
            expect(MANAGER)
            require(action("capeFrame") == "none", "cape remained after removal")
        require(not failures, f"frozen or missing cape(s): {failures}")
        escape("menu")
        return
    expect(MANAGER, "manager")
    if args.shots:
        *_, width, height = map(int, action("viewport " + MANAGER).split())
        panel = max(316, min(360, width - 8))
        actor.append(f"mouse {(width - panel) // 2 + panel - 18} {(height - 240) // 2 + 31}")
        capture("logo_tooltip")
        actor.append(f"mouse {(width - panel) // 2 + 152} {(height - 240) // 2 + 141}")
        capture("uuid_tooltip")
        actor.append("mouse 3 3")
    click(2)
    expect(LOGIN, "offline_login")
    actor.append("type WaCancelled")
    escape(MANAGER)
    action("accounts 1")
    click(2)
    expect(LOGIN)
    actor.append("type WaBeta")
    actor.append("key 28")
    expect(MANAGER, "two_accounts")
    click(5)
    expect("RemoveConfirmation", "remove_account")
    actor.append("key 28")
    actor.append("wait 3")
    expect("RemoveConfirmation")
    escape(MANAGER)
    action("accounts 2")
    home = actor.game.parents[1] / "home"
    skin = home / "fixture.png"
    image = renderer_skin() if args.check_renderer else SKIN
    with skin.open("xb") as handle:
        handle.write(image)
    action("skinfile")
    expect("StandaloneTextureScreen", "drop")
    click(1)
    expect("StandaloneTextureScreen")
    escape(MANAGER)
    require(saved_skin(actor)[0] is None, "dropped skin changed the account without confirmation")
    action("dialog cancel")
    click(16)
    wait(lambda: action("dialogDone") == "true", "cancel Open", actor.process, 10)
    expect(MANAGER)
    require(saved_skin(actor)[0] is None, "cancelled dialog changed the account")
    action("dialog open")
    click(16)
    expect("StandaloneTextureScreen", "preview")
    if args.check_renderer:
        click(6)
        actor.append("wait 5")
        require(action("preview").startswith("CAPE/CLASSIC/"), "classic preview missing")
        capture("upload_classic")
    click(7)  # Slim
    check_preview("upload", 8)
    click(5)  # Apply
    wait(lambda: saved_skin(actor) == (str(skin), "SLIM"), "saved skin", actor.process, 10)
    actor.append("wait 8")
    expect(MANAGER, "applied_skin")
    check_preview("applied", 15)
    click(10)
    expect(MANAGER, "menu_open")
    action("dialog saveSkin")
    for key in (208, 208, 208, 208, 28):  # Open folder, config, creator, save skin.
        actor.append(f"key {key}")
    exported = home / "WaBeta-skin.png"
    wait(lambda: exported.is_file() and exported.read_bytes() == image, "lossless skin export", actor.process, 10)
    expect(MANAGER)
    click(10)
    actor.append("wait 4")
    for key in (208, 208, 208, 28):
        actor.append(f"key {key}")
    expect("StandaloneCapeCreator")
    action("dialog open")
    click(1)
    wait(lambda: action("enabled 8") == "true", "cape image loaded", actor.process, 12)
    check_preview("creator", 10)
    action("dialog saveCape")
    click(8)
    cape = home / "fixture-cape.png"
    wait(lambda: cape.is_file() and cape.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"),
         "cape creator export", actor.process, 12)
    escape(MANAGER)
    click(18)
    expect("StandaloneTextureScreen")
    escape(MANAGER)
    require(saved_skin(actor) == (str(skin), "SLIM"), "cancel reset cleared the skin")
    click(18)
    click(5)
    wait(lambda: saved_skin(actor)[0] is None, "confirmed skin reset", actor.process, 10)
    actor.append("wait 8")
    expect(MANAGER)
    click(1)
    expect("VanillaAddProviderScreen", "add_provider")
    escape(MANAGER)
    click("settings")
    expect("VanillaProviderSettingsScreen", "provider_settings")
    click(0)
    expect(PROXY, "provider_proxy")
    actor.append("type 127.0.0.1")
    actor.append("key 15")  # Tab to the separate port field
    actor.append("type 0")
    actor.append("key 28")
    actor.append("wait 4")
    expect(PROXY, "proxy_invalid_port")
    proxy_buttons(True)
    click(4)
    proxy_buttons(False)
    escape(MANAGER)
    escape("menu")

    action("picker")
    expect(PICKER, "picker")
    # Each saved row has a choose and an edit control. Close precedes the footer.
    alpha, edit_beta = 0, 3
    manage = 2 * 2 + 1
    click(manage + 1)  # Server Proxy
    expect(PROXY, "server_proxy")
    proxy_buttons(False)
    actor.append("type 127.0.0.1:1080")
    click(0)
    expect(PROXY, "proxy_draft")
    proxy_buttons(True)
    click(4)
    proxy_buttons(False)
    click(5)
    expect(PICKER)
    click(manage)
    expect(MANAGER)
    escape("menu")

    action("picker")
    expect(PICKER)
    click(alpha)
    expect("menu")
    action("saved")
    action("picker")
    expect(PICKER, "bound_picker")
    action("accounts 2")
    click(edit_beta)  # Remove WaBeta while WaAlpha stays bound
    expect(MANAGER)
    click(5)
    expect("RemoveConfirmation")
    click(1)
    expect(MANAGER)
    action("accounts 1")
    escape("menu")
    action("saved")
    if args.lan:
        action("lan")
        expect("StandaloneLanScreen", "lan")
        escape("menu")


def main():
    signal.signal(signal.SIGTERM, terminate)
    parser = ArgumentParser(description=__doc__)
    for name in ("mcharness", "wa", "angel"):
        parser.add_argument("--" + name, type=lambda path: Path(path).resolve(strict=True), required=name != "angel")
    parser.add_argument("--shots", type=Path, help="new directory for exported synthetic-account screenshots")
    parser.add_argument("--sizes", action="store_true",
                        help="check visible buttons and replay selected screens at 320x240 and 640x360 GUI units")
    parser.add_argument("--animated-cape", action="append", type=Path,
                        help="test an animated GIF or APNG on a disposable offline account (repeatable)")
    parser.add_argument("--extra-mod", dest="extra_mods", action="append", default=[],
                        type=lambda p: Path(p).resolve(strict=True), help="additional client jar (repeatable)")
    parser.add_argument("--check-renderer", choices=("cape", "elytra"),
                        help="verify preview isolation, skin models and equipment in each editor")
    parser.add_argument("--without-modular-ui", action="store_true")
    parser.add_argument("--lan", action="store_true", help="open LAN settings on an empty scratch world")
    parser.add_argument("--runtime", type=lambda p: Path(p).resolve(strict=True),
                        help="use a local Crucible fixture to test the registered-account panels instead")
    parser.add_argument("--java", type=lambda p: Path(p).resolve(strict=True), help="server Java 8 executable")
    args = parser.parse_args()
    require((args.mcharness / "probe/src/harness/WawelStandaloneVerbs.java").is_file(), "missing standalone UI probe")
    if args.animated_cape and (args.runtime or args.lan):
        parser.error("use --animated-cape separately from --runtime and --lan")
    if args.check_renderer and (args.runtime or args.animated_cape):
        parser.error("use --check-renderer with the offline editor replay")
    if bool(args.runtime) != bool(args.java) or (args.runtime and args.lan):
        parser.error("supply --runtime and --java together, separately from --lan")
    if args.runtime:
        CRUCIBLE.verify(args.runtime)
    if args.shots:
        args.shots.mkdir(mode=0o700, parents=True)
    with tempfile.TemporaryDirectory(prefix="wa-standalone-") as tmp:
        root = Path(tmp).resolve()
        if args.runtime:
            from https_fixture import loopback_certificate
            args.fixture_trust, provision = loopback_certificate(root)
        with client(root, args) as actor:
            if args.runtime:
                with socket.socket() as sock:
                    sock.bind((HOST, 0))
                    port = sock.getsockname()[1]
                server = Server(root / "server", args.java, port, "local", CRUCIBLE)
                prepare_server(args.runtime, server.root, port, actor.game / "mods", "local", CRUCIBLE)
                config = server.root / "config/wawelauth/server.json"
                settings = json.loads(read(config))
                settings["publicBaseUrl"] = f"https://{HOST}:{port}"
                settings.setdefault("http", {})["useExternalCertificate"] = True
                config.write_text(json.dumps(settings))
                provision(server)
                (actor.game / "harness/wa-https").touch()
                with server.running(1):
                    registration_screen(actor, server, "OPEN")
                    replay(actor, args, registered=True)
            else:
                replay(actor, args)
    print("PASS: standalone account screens and cleanup")


if __name__ == "__main__":
    main()
