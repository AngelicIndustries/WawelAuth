"""Capture WA's ModularUI and standalone interfaces, or rebuild the static comparison from a capture."""
import argparse
import base64
from copy import copy
import hashlib
import json
from pathlib import Path
import re
import shutil
import signal
import struct
import tempfile

from forge import client, read, receipt, require, terminate, wait
from standalone_ui import SKIN

# key, label, classic actions, standalone actions (omitted means identical commands, None means no screen).
SCENES = {
    "Accounts": [
        ("accounts", "Offline accounts", "offline"),
        ("offline_login", "Add offline account", "offline login"),
        ("remove", "Remove account", "offline remove"),
        ("local", "Local account", "local open"),
        ("login", "Password sign-in", "custom login"),
        ("device", "Browser sign-in code", None, "device"),
        ("device_retry", "Expired browser code", None, "deviceRetry"),
        ("challenge", "Two-step sign-in", "local open login challenge"),
        ("after", "After registration", "local open after"),
        ("register", "Open registration", "local open register"),
        ("invite", "Registration by invitation", "local invite register"),
        ("credentials", "Credentials", "local open credentials"),
        ("delete_account", "Delete server account", "local open credentials deleteAccount"),
        ("delete_only", "Delete-only provider", None, "local deleteOnly credentials overlappingDelete"),
        ("import", "Import launcher profile", "import"),
    ],
    "Providers": [
        ("add", "Add provider", "offline add"),
        ("review", "Review provider fingerprint", "offline review", "offline add review"),
        ("long_review", "Scrollable provider address", None, "offline add longReview"),
        ("managed", "Built-in provider", "offline managed"),
        ("settings", "Custom provider", "custom edit"),
        ("delete_provider", "Delete provider", "custom edit deleteProvider"),
        ("orphan", "Unused local provider", "orphan"),
        ("provider_proxy", "Provider proxy", "offline providerProxy", "offline managed settingsProxy"),
    ],
    "Servers and worlds": [
        ("picker", "Server account picker", "picker"),
        ("trust", "Review local provider", None, "picker trust"),
        ("conflict", "Local fingerprint conflict", None, "picker conflict"),
        ("proxy", "Server proxy", "proxy"),
        ("world", "World account picker", "world"),
        ("lan", "LAN access", "lan"),
        ("hint", "Drag a server", "serverHint"),
        ("confirm", "Add dropped server", "serverConfirm"),
    ],
    "Skins and capes": [
        ("menu", "Manager menu", "offline menu"),
        ("creator", "Cape creator", "offline creator"),
        ("textures", "Skin and cape controls", "offline"),
        ("android", "Android file picker notice", "offline android", None),
        ("color", "Cape color", "offline creator color"),
        ("drop", "Choose dropped image type", "offline drop"),
        ("cape", "Cape preview", "offline cape"),
        ("preview", "Skin preview", "offline preview"),
        ("reset", "Reset skin", "offline reset"),
        ("remove_cape", "Remove cape", "offline resetCape"),
    ],
}
# These screens use the same renderer in both configurations. Capture each once.
SHARED = {
    "Two-step verification": [
        ("factor_off", "Set up verification", "factorOFF"),
        ("factor_verify", "Scan and confirm", "factorVERIFY"),
        ("factor_recovery", "Save recovery codes", "factorRECOVERY"),
        ("factor_manage", "Manage verification", "factorMANAGE"),
        ("factor_replace", "Replace authenticator", "factorREPLACE"),
        ("factor_recovered", "Replace after recovery", "factorRECOVERED"),
        ("factor_regenerate", "Replace recovery codes", "factorREGENERATE"),
        ("factor_on", "Disable verification", "factorON"),
        ("factor_removed", "Verification disabled", "factorREMOVED"),
    ],
    "Plugin prompts": [
        (plugin.lower() + "_" + key.lower(), label + " · " + title, plugin + "_" + key)
        for plugin, label in [("AUTHME", "AuthMe"), ("LIMBOAUTH", "LimboAuth")]
        for key, title in [("LOGIN", "Login"), ("REGISTER", "Register"), ("CODE", "Authenticator code"),
                           ("RECONNECT", "Reconnect"), ("LOGOUT", "Log out")]
    ] + [
        ("limbo_" + key.lower(), "LimboAuth · " + title, "LIMBOAUTH_" + key)
        for key, title in [("MENU", "Two-step settings"), ("ENABLE", "Enable"), ("KEY", "Setup key"),
                           ("CODES", "Recovery codes"), ("DISABLE", "Disable"), ("DONE", "Confirmation")]
    ],
    "Game settings": [
        ("config", "Wawel Auth configuration", "config"),
        ("local_settings", "Local settings", "config localConfig"),
        ("client_settings", "Client settings", "config clientConfig"),
        ("skin_settings", "Skin layer settings", "config skinConfig"),
        ("skin_options", "Skin customization", "skinOptions"),
        ("manage_lan", "Manage LAN", "manageLan"),
        ("toast", "Account notification", "offline toast"),
    ],
}


# Older ModularUI baselines predate these settings. Include them only for current port comparisons.
RULE_VIEWS = {
    "rule_" + rule.lower(): (label + " restrictions", "config rule" + rule)
    for rule, label in [("SKIN", "Skin"), ("CAPE", "Cape"), ("RESET", "Texture reset"), ("CREDENTIALS", "Credentials")]
}


def scenes(*, include_rules=False):
    for group, items in SCENES.items():
        for key, title, classic, *other in items:
            yield group, key, title, {"classic": classic, "standalone": other[0] if other else classic}
    for group, items in SHARED.items():
        for key, title, action in items:
            yield group, key, title, {"shared": action}
    if include_rules:
        for key, (title, action) in RULE_VIEWS.items():
            yield "Game settings", key, title, {"shared": action}


# Several dialogs have the same parent. Verify the frontmost panel before exporting the screenshot.
CLASSIC = {
    "account_manager": "accounts local textures",
    "login": "offline_login login challenge after", "confirm_remove": "remove", "register": "register invite",
    "credentials": "credentials", "confirm_delete_server_account": "delete_account",
    "launcher_import": "import", "add_provider": "add", "confirm_provider": "review",
    "provider_settings": "managed settings", "confirm_delete_provider": "delete_provider",
    "confirm_remove_provider": "orphan", "provider_proxy": "provider_proxy",
    "server_picker": "picker world", "server_proxy": "proxy", "lan_access": "lan",
    "drop_hint": "hint", "drop_confirm": "confirm", "account_manager_menu": "menu",
    "texture_picker_unsupported": "android", "cape_creator": "creator", "cape_color": "color", "texture_drop": "drop",
    "texture_upload": "cape preview", "confirm_texture_reset": "reset remove_cape",
}
STANDALONE = {
    "StandaloneAccountManagerScreen": "accounts local menu textures",
    "StandaloneCapeCreator": "creator", "StandaloneCapeColorPicker": "color", "VanillaLoginScreen": "offline_login login device device_retry challenge after",
    "RemoveConfirmation": "remove", "VanillaRegistrationScreen": "register invite",
    "StandaloneCredentials": "credentials delete_account delete_only", "StandaloneConfirmScreen": "import orphan",
    "VanillaAddProviderScreen": "add review long_review", "VanillaProviderSettingsScreen": "managed settings delete_provider",
    "StandaloneProxyScreen": "proxy provider_proxy", "VanillaAccountPickerScreen": "picker world",
    "LegacyLocalAuthScreen": "trust conflict",
    "StandaloneLanScreen": "lan", "StandaloneServerDropScreen": "hint confirm",
    "StandaloneTextureScreen": "drop cape preview reset remove_cape",
}
COMMON = {
    "FactorScreen": "factor_off factor_verify factor_recovery factor_manage factor_replace factor_recovered factor_regenerate factor_on factor_removed",
    "PluginLoginScreen": "authme_login authme_register authme_code authme_reconnect "
                         "limboauth_login limboauth_register limboauth_code limboauth_reconnect",
    "PluginToolsScreen": "authme_logout limboauth_logout limbo_menu limbo_enable limbo_key limbo_codes limbo_disable limbo_done",
    "StandaloneAccountManagerScreen": "toast", "GuiSkinCustomization": "skin_options", "ConfigGui": "config", "GuiConfig": "local_settings client_settings skin_settings", "GuiManageLan": "manage_lan",
}


def check_state(key, variant, actual):
    if key in RULE_VIEWS:
        require(variant == "shared" and actual == "GuiEditArray", f"unexpected rule editor for {key}: {actual}")
        return
    expected = {"classic": CLASSIC, "standalone": STANDALONE, "shared": COMMON}[variant]
    if variant == "classic":
        actual = actual.partition("/wawelauth_")[2]
    require(key in expected.get(actual, "").split(), f"unexpected screen for {variant} {key}: {actual}")


def frame_bounds(image):
    """Find the front dialog's undimmed PopupFrame.BORDER, ignoring the panorama behind it."""
    border = (0x66, 0x6A, 0x6D)
    pixels = image.convert("RGB").load()
    # All dialogs have an uninterrupted horizontal edge at least 100 physical pixels long.
    edges = []
    for y in range(image.height):
        if not any(pixels[x, y] == border for x in range(0, image.width, 100)):
            continue
        xs = [x for x in range(image.width) if pixels[x, y] == border]
        if len(xs) >= 100:
            edges.append((y, xs))
    if len(edges) < 2:
        return None
    top, first = edges[0]
    bottom = edges[-1][0]
    sides = [x for x in first if all(pixels[x, y] == border for y in range(top, bottom + 1))]
    if sides and sides[-1] - sides[0] >= 99:
        return sides[0], top, sides[-1] + 1, bottom + 1


def check_frames(out):
    from PIL import Image

    count, differences = 0, []
    for _, key, _, versions in scenes():
        if not (versions.get("classic") and versions.get("standalone")) or key in ("accounts", "local", "textures"):
            continue
        with Image.open(out / f"classic_{key}.png") as before, Image.open(out / f"standalone_{key}.png") as after:
            a, b = frame_bounds(before), frame_bounds(after)
        if a is None or a != b:
            differences.append(f"{key}: ModularUI {a}, standalone {b}")
        count += 1
    require(not differences, "Missing or mismatched popup bounds in pixels\n" + "\n".join(differences))
    print(f"Matched {count} popup frames")


def replay(actor, target, renderer, selected, hovers=None, *, include_rules=False):
    def step(command):
        actor.counter += 1
        actor.append(f"wagallery {actor.counter} {command}")
        try:
            return wait(lambda: receipt(read(actor.log), actor.counter), command, actor.process, 12)
        except Exception:
            print("Probe:", read(actor.log).splitlines()[-5:])
            raise

    home = actor.game.parents[1] / "home"
    (home / "sample.png").write_bytes(SKIN)
    if hovers:
        from forge1201_gui import texture_png
        (home / "cape.png").write_bytes(texture_png("285bf4", 32))
    actor.append("guiscale 2")
    actor.append("resize 960 540")
    actor.append("wait 8")
    step(renderer)
    rows = list(scenes(include_rules=include_rules))
    for name, (title, _, _, actions) in (hovers or {}).items():
        rows.append(("Tooltips", "hover_" + name, title, {"standalone": actions}))
    # Capture local tooltips before background revalidation of the unreachable demo issuer.
    # Leave the notification until last so it cannot obscure another scene.
    rows.sort(key=lambda row: -1 if row[1] == "hover_trust" else int(row[1] == "toast"))
    for group, key, title, versions in rows:
        variant = "shared" if renderer == "standalone" and "shared" in versions else renderer
        commands = versions.get(variant)
        if not commands or selected and key not in selected:
            continue
        print(variant, key, end=" ", flush=True)
        step("back")
        actor.append("wait 4")
        for command in commands.split():
            step(command)
            actor.append("wait 5")
        if key.startswith("hover_"):
            _, x, y, _ = hovers[key[6:]]
            actor.append(f"mouse {x} {y}")
        elif commands.startswith("config") or hovers:
            actor.append("mouse 3 3")
        actor.append("wait 7")
        state = step("state")
        if key.startswith("hover_"):
            step("tooltip")
        print(state, flush=True)
        check_state("accounts" if key.startswith("hover_") else key, variant, state)
        name = variant + "_" + key
        actor.append("shot " + name)
        wait(lambda: " shot " + name + "\n" in read(actor.log), name, actor.process, 12)
        source = actor.game / ("screenshots/harness_" + name + ".png")
        require(struct.unpack(">II", source.read_bytes()[16:24]) == (960, 540), "unexpected screenshot dimensions")
        shutil.copyfile(source, target / (name + ".png"))
        (target / (name + ".txt")).write_text(state)
    step("back")


def capture(args):
    args.gallery = True
    for renderer in ("standalone", "classic"):
        if args.only and not any(key in args.only and (versions.get(renderer) or
                                 renderer == "standalone" and versions.get("shared"))
                                 for _, key, _, versions in scenes()):
            continue
        launch = copy(args)
        launch.without_modular_ui = renderer == "standalone"
        if renderer == "classic":
            launch.wa = args.classic_wa
        with tempfile.TemporaryDirectory(prefix="wa-gallery-") as tmp:
            with client(Path(tmp).resolve(), launch) as actor:
                replay(actor, args.out, renderer, args.only)


NOTES = {
    "drop": "The same sample image is offered as a skin or cape.",
    "manage_lan": "Preview with no active LAN session.",
}


def image_uri(path):
    data = path.read_bytes()
    require(data.startswith(b"\x89PNG\r\n\x1a\n") and data[12:16] == b"IHDR"
            and data[16:24] == struct.pack(">II", 960, 540)
            and data[-12:] == b"\x00\x00\x00\x00IEND\xaeB\x60\x82", "invalid capture " + str(path))
    return "data:image/png;base64," + base64.b64encode(data).decode("ascii")


def render(out):
    build = (out / "build.txt").read_text().strip()
    require(re.fullmatch(r"[0-9a-f]{64}", build), "invalid build fingerprint")
    baseline = out / "classic-build.txt"
    if baseline.exists():
        classic = baseline.read_text().strip()
        require(re.fullmatch(r"[0-9a-f]{64}", classic), "invalid reference fingerprint")
        build = classic[:12] + " → " + build[:12]
    else:
        build = build[:12]
    catalog = []
    for group, key, title, versions in scenes():
        images = {}
        for variant, actions in versions.items():
            if not actions:
                continue
            stem = variant + "_" + key
            path = out / (stem + ".png")
            check_state(key, variant, (out / (stem + ".txt")).read_text().strip())
            images[variant] = image_uri(path)
        note = NOTES.get(key, "")
        if group in ("Two-step verification", "Plugin prompts"):
            note = "Preview with synthetic data. All codes and setup keys are examples."
        catalog.append(dict(group=group, key=key, title=title, images=images, note=note))
    write_html(out, build, catalog)


def write_html(out, build, catalog):
    html = Path(__file__).with_suffix(".html").read_text()
    html = html.replace("__BUILD__", build).replace("__SCENES__", json.dumps(catalog).replace("<", "\\u003c"))
    tmp = out / "index.html.tmp"
    tmp.write_text(html, encoding="utf-8")
    tmp.replace(out / "index.html")
    print(f"{len(catalog)} views, {sum(len(item['images']) for item in catalog)} screenshots in {out / 'index.html'}")


def main():
    signal.signal(signal.SIGTERM, terminate)
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--out", type=Path, default=Path("build/reports/gui-gallery"))
    for name in ("mcharness", "wa", "angel"):
        p.add_argument("--" + name, type=lambda path: Path(path).resolve(strict=True))
    p.add_argument("--classic-wa", type=lambda path: Path(path).resolve(strict=True),
                   help="reference jar with the original ModularUI screens (WA ba02a1a)")
    p.add_argument("--only", nargs="+", metavar="VIEW", help="refresh just these views in a matching capture")
    p.add_argument("--list", action="store_true", help="list view IDs without launching Minecraft")
    p.add_argument("--render-only", action="store_true", help="rebuild the page from a complete capture")
    p.add_argument("--check-frames", action="store_true", help="compare popup positions and sizes (requires Pillow)")
    args = p.parse_args()
    args.out = args.out.resolve()
    keys = {key for _, key, _, _ in scenes()}
    if args.list:
        for group, key, title, _ in scenes():
            print(f"{key:22} {group} / {title}")
        return
    if args.render_only:
        if args.only:
            p.error("--only is a capture option")
    else:
        if not (args.mcharness and args.wa and args.classic_wa and args.angel):
            p.error("capture needs --mcharness, --wa, --classic-wa and --angel")
        if args.only and not set(args.only) <= keys:
            p.error("unknown view ID, see --list")
        stamps = {args.out / file: hashlib.sha256(jar.read_bytes()).hexdigest()
                  for file, jar in (("build.txt", args.wa), ("classic-build.txt", args.classic_wa))}
        if args.out.exists() and any(args.out.iterdir()):
            if any(not stamp.is_file() or stamp.read_text().strip() != digest for stamp, digest in stamps.items()):
                p.error("use a new output directory for a different WA build")
        elif args.only:
            p.error("run a full capture before refreshing individual views")
        args.out.mkdir(parents=True, exist_ok=True)
        for stamp, digest in stamps.items():
            stamp.write_text(digest + "\n")
        capture(args)
    render(args.out)
    if args.check_frames:
        check_frames(args.out)


if __name__ == "__main__":
    main()
