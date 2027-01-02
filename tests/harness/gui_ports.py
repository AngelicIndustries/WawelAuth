"""Compare the packaged WA interfaces on Minecraft 1.7.10 and Forge 1.20.1."""
import argparse
from copy import copy
import hashlib
import json
import re
import signal
from pathlib import Path
import subprocess
import tempfile
import time
import zipfile

from forge import read, require, wait
import gui_gallery as gallery


# Forge 1.7.10 has separate categories where 1.20.1 uses one settings page or native controls.
# Capture each modern screen once, including when refreshing an individual legacy category.
MODERN_REUSE = {
    "local_settings": "config",
    "client_settings": "config",
    "skin_settings": "skin_options",
}
HOVERS = {
    "logo": ("Manager logo", 401, 45, "offline"),
    "uuid": ("Copy UUID", 216, 156, "offline"),
    "gear": ("Provider settings", 70, 52, "offline"),
    "motion": ("Preview mode", 401, 118, "offline"),
    "skin": ("Skin action", 195, 183, "offline"),
    "logout": ("Remove account action", 212, 242, "offline"),
    "trust": ("Refresh a local provider", 192, 242, "local open"),
}


def scenes():
    for group, key, title, versions in gallery.scenes(include_rules=True):
        variant = "shared" if "shared" in versions else "standalone"
        if versions[variant]:
            yield group, key, title, variant, versions[variant]
    for name, (title, _, _, actions) in HOVERS.items():
        yield "Tooltips", "hover_" + name, title, "standalone", actions


MODERN = {
    "ConfirmScreen": "import orphan", "ServerDropScreen": "hint confirm",
    "ManagerScreen": "accounts local menu textures toast " + " ".join("hover_" + key for key in HOVERS),
    "SignInScreen": "offline_login login device device_retry challenge after",
    "RegistrationScreen": "register invite", "RemoveAccountPopup": "remove",
    "CredentialsScreen": "credentials delete_account delete_only",
    "ProviderScreen": "add review long_review managed settings delete_provider",
    "ProxyScreen": "provider_proxy proxy", "PickerScreen": "picker", "WorldPicker": "world",
    "LanAccessScreen": "lan", "CapeScreen": "creator", "ColorScreen": "color",
    "ManageLanScreen": "manage_lan",
    "TextureScreen": "drop cape preview reset remove_cape", "LocalAuthScreen": "trust conflict",
    "FactorScreen": gallery.COMMON["FactorScreen"], "PluginForm": gallery.COMMON["PluginLoginScreen"],
    "PluginTools": gallery.COMMON["PluginToolsScreen"], "SettingsScreen": "config local_settings client_settings",
    "SkinCustomizationScreen": "skin_options skin_settings", "Rules": " ".join(gallery.RULE_VIEWS),
}


def check_modern(key, state):
    require(key in MODERN.get(state, "").split(), f"unexpected modern screen for {key}: {state}")


def install_probe(game, args):
    from forge1201_gui import VERSION, launch_args, texture_png

    version = forge_version(VERSION)
    mc = args.client / "libraries/net/minecraftforge"
    jars = [mc / mod / version / f"{mod}-{version}{suffix}.jar"
            for mod, suffix in [("forge", "-universal"), ("forge", "-client"), ("javafmllanguage", "")]]
    cmd = launch_args(args, game)
    cp = ":".join([cmd[cmd.index("-cp") + 1], *map(str, jars)])
    classes = game.parent / "probe"
    src = Path(__file__).parent
    subprocess.run([args.java.with_name("javac"), "--release", "17", "-proc:none", "-classpath", cp,
                    "-d", classes, src / "GalleryFixture.java", src / "ForgeGallery.java"], check=True)
    with zipfile.ZipFile(game / "mods/gallery.jar", "w") as jar:
        jar.writestr("pack.mcmeta", '{"pack":{"description":"WA gallery","pack_format":15}}')
        jar.writestr("META-INF/mods.toml", 'modLoader="javafml"\nloaderVersion="[47,)"\nlicense="MIT"\n'
                     '[[mods]]\nmodId="wagallery"\nversion="1"\ndisplayName="WA gallery probe"\n')
        for file in classes.rglob("*.class"):
            jar.write(file, file.relative_to(classes))
    (game / "harness/wa-gallery").touch()
    (game / "config/wawelauth/local.json").write_text('{"useOsConfigDir":false}')
    (game.parent / "sample.png").write_bytes(gallery.SKIN)
    (game.parent / "cape.png").write_bytes(texture_png("285bf4", 32))


def forge_version(version):
    return version.replace("-forge-", "-")


def fjord_client(root, fjord, version):
    """Expose the installed Forge profile in launch_args' layout without writing to Fjord."""
    libraries = fjord / "libraries"
    release = forge_version(version)
    installer = libraries / "net/minecraftforge/forge" / release / f"forge-{release}-installer.jar"
    require(installer.is_file(), "Launch Forge in Fjord once or pass --client with a prepared Forge profile")
    profile = root / "versions" / version
    profile.mkdir(parents=True)
    with zipfile.ZipFile(installer) as archive:
        (profile / (version + ".json")).write_bytes(archive.read("version.json"))
    (root / "libraries").symlink_to(libraries, target_is_directory=True)
    return root


def modern(args):
    from forge1201_gui import VERSION, client

    launch = copy(args)
    launch.wa = args.modern_wa
    launch.shots = args.out
    launch.api_hosts = launch.accounts = launch.settings = launch.collisions = launch.lan = False
    launch.worlds = True
    launch.ncr_client = None
    launch.prepare_gallery = lambda game: install_probe(game, launch)
    with tempfile.TemporaryDirectory(prefix="wa-gallery-modern-") as tmp:
        root = Path(tmp).resolve()
        if launch.client is None:
            launch.client = fjord_client(root / "client", args.fjord, VERSION)
        with client(root, launch, 25565, [], "gallery", None, None) as ui:
            folder = ui.client_log.parents[1] / "harness"

            def request(key, actions):
                draft = folder / "gallery.tmp"
                draft.write_text((key + " " + actions).strip())
                draft.replace(folder / "gallery.request")

                def result():
                    ack = read(folder / "gallery.response")
                    return ack[len(key)+1:] if ack.startswith(key + " ") else None

                return wait(result, key, ui.runner, 12)

            try:
                ui.x("mousemove", "--window", ui.window, "4", "4")
                selected = {MODERN_REUSE.get(key, key) for key in args.only or ()}
                for _, key, _, _, actions in sorted(scenes(), key=lambda row: row[1] == "toast"):
                    if key in MODERN_REUSE or selected and key not in selected:
                        continue
                    if key.startswith("hover_"):
                        _, x, y, _ = HOVERS[key[6:]]
                        ui.x("mousemove", "--window", ui.window, str(x*2), str(y*2))
                    state = request(key, actions)
                    print(key, state, flush=True)
                    check_modern(key, state)
                    if key == "toast":
                        time.sleep(0.4)
                    ui.shot("modern_" + key)
                    if key.startswith("hover_"):
                        ui.x("mousemove", "--window", ui.window, "4", "4")
                    (args.out / f"modern_{key}.txt").write_text(state)
            except Exception:
                print(read(ui.client_log)[-2000:])
                raise
            finally:
                if ui.runner.poll() is None:
                    request("quit", "")
                    ui.click(580, 410)


def capture(args):
    selected = set(args.only) if args.only else {key for _, key, *_ in scenes()}
    args.gallery = args.without_modular_ui = True
    with tempfile.TemporaryDirectory(prefix="wa-gallery-legacy-") as tmp:
        with gallery.client(Path(tmp).resolve(), args) as actor:
            gallery.replay(actor, args.out, "standalone", selected, HOVERS, include_rules=True)
    modern(args)


def main():
    signal.signal(signal.SIGTERM, gallery.terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=Path("build/reports/gui-ports"))
    for name in ("wa", "angel", "modern-wa", "mcharness", "java", "client", "fjord"):
        parser.add_argument("--" + name, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--list", action="store_true")
    parser.add_argument("--render-only", action="store_true")
    parser.add_argument("--check-frames", action="store_true")
    parser.add_argument("--only", nargs="+", metavar="VIEW")
    args = parser.parse_args()
    if args.list:
        for group, key, title, _, _ in scenes():
            print(f"{key:22} both     {group} / {title}")
        return
    args.out = args.out.resolve()
    stamp = args.out / "ports.json"
    if args.render_only:
        if args.only:
            parser.error("--only needs a capture")
    else:
        if not all((args.wa, args.angel, args.modern_wa, args.mcharness, args.java, args.fjord)):
            parser.error("capture needs --wa --angel --modern-wa --mcharness --java --fjord")
        if args.only and not set(args.only) <= {key for _, key, *_ in scenes()}:
            parser.error("unknown view ID, see --list")
        builds = {name: hashlib.sha256(jar.read_bytes()).hexdigest() for name, jar in
                  [("legacy", args.wa), ("modern", args.modern_wa), ("angel", args.angel)]}
        args.out.mkdir(parents=True, exist_ok=True)
        if any(args.out.iterdir()):
            if not stamp.exists() or json.loads(stamp.read_text()) != builds:
                parser.error("use an empty output directory when changing builds")
        elif args.only:
            parser.error("run a full capture before refreshing individual views")
        stamp.write_text(json.dumps(builds, indent=2) + "\n")
        capture(args)
    render(args.out, json.loads(stamp.read_text()), args.check_frames)


# Extract the flat top edges of WA controls at GUI scale 2. Ignore text, blinking
# cursors, player poses and the changing title panorama. Hover is still the same role.
FILLS = {bytes.fromhex(color): role for role, colors in {
    "secondary": ["34383b", "42474b"], "primary": ["2b4a43", "365c53"], "disabled": ["282b2d"]
}.items() for color in colors}


def controls(image, box):
    from PIL import Image

    crop = image.crop(box)
    # Downsample exactly one pixel per logical pixel. Avoid interpolating glyph edges.
    crop = crop.resize((crop.width // 2, crop.height // 2), Image.Resampling.NEAREST)
    pixels = crop.tobytes()
    result = []
    for fill, role in FILLS.items():
        # A 16px uninterrupted row borders each button above its centered label.
        for match in re.finditer(b"(?:" + re.escape(fill) + b"){16,}", pixels):
            if match.start() % 3:
                continue
            y, x = divmod(match.start() // 3, crop.width)
            length = len(match[0]) // 3
            if not y or x + length >= crop.width or y + 6 >= crop.height:
                continue
            above = match.start() - crop.width * 3
            if fill in pixels[above:match.end()-crop.width*3]:
                continue
            # Skip short, single-row accents.
            if all(pixels[i:i+3] == fill for i in (match.start()+crop.width*15, match.end()-3+crop.width*15)):
                result.append((x, y, length, role))
    return sorted(result)


def manager_visible(image, nested):
    # The Providers heading is above all manager dialogs at 480 x 270. The
    # opaque mint glyphs are dimmed once per popup, independently of the panorama.
    color = (66, 78, 74) if nested else (112, 137, 129)
    heading = image.crop((128, 42, 228, 56))
    return any(rgb == color and count >= 300 for count, rgb in heading.getcolors(1400))


def compare_manage_lan(a, b, left, right):
    # 1.20.1 inserts one 14-GUI-pixel heading before Cheats. The centered
    # frame grows by 14 physical pixels on each side at GUI scale 2.
    if not left or right != (left[0], left[1] - 14, left[2], left[3] + 14):
        return "difference", f"Expected a taller modern LAN frame. Legacy {left} · Modern {right}"
    rows = sorted(controls(a, left), key=lambda item: item[1])
    expected = [(x, y + (14 if i >= 2 else 0), width, role) for i, (x, y, width, role) in enumerate(rows)]
    if len(rows) != 5 or sorted(expected) != controls(b, right):
        return "difference", "LAN controls differ beyond the modern cheats heading."
    return "match", ("Five controls aligned around the extra heading on 1.20.1. Cheats apply to everyone "
                     "on modern and to new players on legacy. Preview without an active LAN session.")


def compare(key, legacy, modern):
    from PIL import Image

    with Image.open(legacy) as a, Image.open(modern) as b:
        a, b = a.convert("RGB"), b.convert("RGB")
    if key in ("config", "local_settings", "client_settings"):
        return "review", "Forge 1.7.10 splits settings into categories. The modern page combines local settings and provider rules."
    if key in ("skin_settings", "skin_options"):
        return "review", "Minecraft 1.20.1 provides native skin layer controls. The same screen covers both legacy views."
    if key in gallery.RULE_VIEWS:
        return "review", "Compare the list entries in the Forge array editor with one rule per line on 1.20.1."
    if key in ("accounts", "textures", "local", "toast") or key.startswith("hover_"):
        return "review", "Compare these full screens visually."
    left, right = gallery.frame_bounds(a), gallery.frame_bounds(b)
    if key == "manage_lan":
        return compare_manage_lan(a, b, left, right)
    if not left or left != right:
        return "difference", f"Outer frame differs in pixels. Legacy {left} · Modern {right}"
    x, y, end, bottom = left
    if key in ("offline_login", "login", "remove", "register", "invite", "credentials", "delete_account",
               "delete_only", "add", "managed", "settings", "delete_provider", "provider_proxy", "creator",
               "reset", "remove_cape", "drop", "preview", "cape"):
        nested = key in ("delete_account", "delete_only", "delete_provider")
        if not all(manager_visible(image, nested) for image in (a, b)):
            return "difference", "The expected dimmed account manager is missing."
    first, second = controls(a, left), controls(b, right)
    if first != second:
        return "difference", "Button placement or color differs."
    description = f"Same {(end-x)//2} × {(bottom-y)//2} frame at ({x//2}, {y//2})"
    if first:
        description += f" · {len(first)} matching button top edge" + ("s" if len(first) != 1 else "")
    return "match", description + "."


def render(out, builds, strict):
    for name in ("legacy", "modern", "angel"):
        require(re.fullmatch("[a-f0-9]{64}", builds[name]), "invalid build fingerprint")
    catalog, differences = [], []
    for group, key, title, variant, _ in scenes():
        path = out / f"{variant}_{key}.png"
        gallery.check_state("accounts" if key.startswith("hover_") else key, variant,
                            path.with_suffix(".txt").read_text().strip())
        other = out / f"modern_{MODERN_REUSE.get(key, key)}.png"
        check_modern(key, other.with_suffix(".txt").read_text().strip())
        images = {"legacy": gallery.image_uri(path), "modern": gallery.image_uri(other)}
        status, note = compare(key, path, other)
        if status == "difference":
            differences.append(f"{key} · {note}")
        if key == "world":
            note += " Both ports show the effective fallback separately from pinned accounts."
        if group in ("Two-step verification", "Plugin prompts"):
            note += " All codes and setup keys are synthetic."
        catalog.append(dict(group=group, key=key, title=title, images=images, note=note, status=status))
        if key in MODERN_REUSE:
            del images["modern"]
            catalog[-1]["modernFrom"] = MODERN_REUSE[key]
    build = " · ".join(builds[name][:12] for name in ("legacy", "modern"))
    # Match keyboard navigation to the sidebar, including port-specific additions.
    groups = list(dict.fromkeys(row["group"] for row in catalog))
    catalog.sort(key=lambda row: groups.index(row["group"]))
    gallery.write_html(out, build, catalog)
    print(", ".join(f"{sum(row['status'] == key for row in catalog)} {label}" for key, label in
                    [("match", "matched"), ("difference", "different"), ("review", "visual review"), ("single", "unpaired")]))
    if differences:
        print("\n".join(differences))
        require(not strict, "Mismatched WA dialogs. See " + str(out / "index.html"))


if __name__ == "__main__":
    main()
