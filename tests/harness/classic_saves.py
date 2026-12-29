"""Replay Baubles equipment and Thaumcraft research across a dedicated Forge restart."""
import argparse
import hashlib
from pathlib import Path
import signal
import tempfile
import uuid

from dedicated import prepare_gtnh, prepare_probe
from forge import FORGE_1614, read, require, terminate, wait

BAUBLES = "05ae8f11b8f9012ebebbf179227b010829739c6284e30da5dd3db220ee682f8a"
THAUMCRAFT = "3dba9786966974701578a658d1bb369bf35bdf5f363079f5ac9c4910a39113be"
SUFFIXES = ("baub", "baubback", "thaum", "thaumback")


def stem(number):
    return str(uuid.UUID(int=number))


def stage(world, patched):
    data = world / "playerdata"
    legacy = world / "players"
    legacy.mkdir(exist_ok=True)
    owners = [stem(1), stem(2)] if patched else ["WaFirst", "WaStable"]
    saved = {p.name for p in data.iterdir() if p.suffix[1:] in SUFFIXES and p.stat().st_size}
    require(saved == {owner + "." + ext for owner in owners for ext in SUFFIXES}, "unexpected files " + str(saved))
    print("Primary and backup files", sorted(saved))
    untouched = {}

    def place(path, content):
        with path.open("xb") as dest:
            dest.write(content)
        if patched:
            untouched[path] = content

    for ext in SUFFIXES:
        content = (data / (owners[0] + "." + ext)).read_bytes()
        # Forge UUID conversion, name-only saves, pre-1.7.10 saves and backup-only recovery.
        place(data / (stem(4) + "." + ext), content)
        if patched:
            place(data / ("WaFirst." + ext), content)
        if ext.endswith("back"):
            place(data / ((stem(6) if patched else "WaBackup") + "." + ext), content)
        else:
            place(legacy / ("WaLegacy." + ext), content)
    return untouched


def verify_files(server, patched, untouched, expanded=False):
    data = server.root / "world/playerdata"
    for path, content in untouched.items():
        require(path.read_bytes() == content, "changed save " + path.name)
    for ext in SUFFIXES:
        require((data / (stem(4) + "." + ext)).exists() == patched, "wrong UUID conversion for " + ext)
    for ext in ("baub", "thaum"):
        for name in ("WaConvert", "WaLegacy"):
            imported = not patched and not (expanded and ext == "baub" and name == "WaLegacy")
            require((data / (name + "." + ext)).exists() == imported, "unexpected import for " + name)
    if patched:
        log = read(server.log)
        for mod in ("Baubles", "Thaumcraft"):
            # Expanded never reads players/. It warns only about actual playerdata files.
            if expanded and mod == "Baubles":
                require("Unclaimed name-only Baubles equipment for WaFirst" in log, "missing equipment warning")
                continue
            for name in ("WaFirst", "WaLegacy"):
                warning = f"Unclaimed name-only {mod} save for {name}"
                require(warning in log, "missing warning " + warning)
        print("UUID pair intact, name-only and pre-1.7.10 saves preserved and reported")
    else:
        print("UUID saves converted to names, original UUID primaries and backups removed")


def prepare(root, args):
    if not args.gtnh:
        jars = [args.baubles, args.thaumcraft]
        for jar, pin in zip(jars, (BAUBLES, THAUMCRAFT)):
            require(hashlib.sha256(jar.read_bytes()).hexdigest() == pin, "unexpected jar " + jar.name)
        return prepare_probe(root, args, "ClassicSaveProbe", jars)

    return prepare_gtnh(root, args, "ClassicSaveProbe")


def replay(args):
    FORGE_1614.verify(args.runtime)
    patched = not args.reproduce
    if patched:
        steps = ("owner=-- cache=uuid shared=false control=--",
                 "control=RN reused=-- renamed=RN namesake=-- uuid=RN legacy=-- backup=RN")
    else:
        legacy = "-N" if args.gtnh else "RN"
        steps = ("owner=-- cache=name shared=true control=--",
                 f"control=RN reused=RN renamed=-- namesake=RN uuid=RN legacy={legacy} backup=RN")
    with tempfile.TemporaryDirectory(prefix="wa-classic-save-") as tmp:
        root = Path(tmp).resolve()
        server = prepare(root, args)
        result = server.root / "wa-classic-result"
        for generation, phase in enumerate(("seed", "reload"), 1):
            (server.root / "wa-classic-step").write_text(phase)
            result.write_text("")
            try:
                with server.running(generation):
                    found = wait(lambda: read(result), "classic save result", server.process, 180 if args.gtnh else 10)
                    print(phase, found)
            except Exception:
                print(read(server.log)[-4200:])
                raise
            require(found == steps[generation - 1], "expected " + steps[generation - 1])
            if args.gtnh:
                mixins = read(server.root / "logs/fml-server-latest.log")
                for marker in ("Mixing thaumcraft.MixinPlayerFiles from mixins.wawelauth.late.json",
                               "from mixins.salisarcana.late.json into thaumcraft.common.lib.events.EventHandlerEntity",
                               "Mixing baubles.MixinEventHandlerEntity from mixins.wawelauth.late.json"):
                    require(marker in mixins, "missing transformer evidence: " + marker)
                print("Verified WA and Salis Arcana on Thaumcraft and WA on BaublesExpanded")
            if phase == "seed":
                untouched = stage(server.root / "world", patched)
            else:
                verify_files(server, patched, untouched, bool(args.gtnh))
    require(not root.exists(), "scratch world retained")
    print("PASS: ring and Nitor research follow UUID" if patched else "Reproduced original behavior")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "baubles", "thaumcraft", "gtnh", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option in ("java", "runtime", "mcharness"))
    parser.add_argument("--reproduce", action="store_true", help="require the original name-based behavior")
    parser.add_argument("--wa-disabled", action="store_true", help="run with WA server module off")
    args = parser.parse_args()
    if args.gtnh:
        if args.baubles or args.thaumcraft or not args.wa or not args.angel or args.reproduce != args.wa_disabled:
            parser.error("--gtnh replaces --baubles and --thaumcraft and requires WA and AngelLib. Use --wa-disabled --reproduce for the control")
    elif not args.baubles or not args.thaumcraft:
        parser.error("supply --baubles and --thaumcraft or --gtnh")
    elif len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if args.wa_disabled and not args.wa:
        parser.error("--wa-disabled requires the WA jars")
    if args.wa_disabled and not args.reproduce:
        parser.error("pair --wa-disabled with --reproduce")
    replay(args)
