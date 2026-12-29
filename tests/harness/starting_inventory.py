"""Check StartingInventory first-join grants and marker files on dedicated Forge."""
import argparse
import hashlib
from pathlib import Path
import signal
import tempfile
import uuid

from dedicated import prepare_probe
from forge import FORGE_1614, read, require, terminate, wait

STARTING_INVENTORY = "1d021aa5310d7796b84bafdec0f1a93e927fa207feb92bd80567b08004da357a"
CORE = {
    "6d11dfe0f637b11ddf9ade03548290a0b16c3a2d12ca9747d5cbed573f3d63df": "6.15",
    "c023c00cd531887b45c8d2650559159510a192fc0f016f769b1cc492d8c47810": "6.16",
}


def markers(directory, patched, reload):
    if patched:
        expected = {str(uuid.UUID(int=i)) for i in (1, 2)}
        if reload:
            expected.update((str(uuid.UUID(int=3)), "WaFirst"))
    else:
        expected = {"WaFirst", "WaStable"}
        if reload:
            expected.add("WaRenamed")
    found = {p.stem for p in directory.glob("*.si")}
    require(found == expected, "unexpected markers " + str(found))
    for name in expected:
        require((directory / (name + ".si")).read_text().strip() == "I was here!", "bad marker " + name)
    print("Markers", sorted(found))


def replay(args):
    FORGE_1614.verify(args.runtime)
    jars = [args.starting_inventory, args.core]
    require(hashlib.sha256(args.starting_inventory.read_bytes()).hexdigest() == STARTING_INVENTORY,
            "expected StartingInventory 1.7.10.r03")
    core = CORE.get(hashlib.sha256(args.core.read_bytes()).hexdigest())
    require(core, "expected bspkrsCore 6.15 or 6.16")
    print("StartingInventory 1.7.10.r03 bspkrsCore", core)
    patched = not args.reproduce
    reload = "control=0 renamed=0 namesake=1 repeat=0" if patched else "control=0 renamed=1 namesake=0 repeat=0"
    with tempfile.TemporaryDirectory(prefix="wa-starting-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_probe(root, args, "StartingInventoryProbe", jars)
        (server.root / "config/startingInventory.txt").write_text("minecraft:diamond, 1\n")
        (server.root / "config/bspkrsCore.cfg").write_text("general {\n    B:allowUpdateCheck=false\n}\n")
        result = server.root / "wa-starting-result"
        directory = server.root / "world/StartingInv"
        legacy = directory / "WaFirst.si"
        for generation, phase in enumerate(("seed", "reload"), 1):
            (server.root / "wa-starting-step").write_text(phase)
            result.write_text("")
            try:
                with server.running(generation):
                    found = wait(lambda: read(result), "starter kits", server.process, 15)
                    print(phase, found)
            except Exception:
                print(read(server.log)[-4200:])
                raise
            wanted = "first=1 control=1 repeat=0" if phase == "seed" else reload
            require(found == wanted, "expected " + wanted)
            markers(directory, patched, phase == "reload")
            if patched and phase == "seed":
                # Preserve a genuine legacy marker alongside the UUID files.
                with legacy.open("xb") as dest:
                    dest.write((directory / (str(uuid.UUID(int=1)) + ".si")).read_bytes())
                before = legacy.read_bytes(), legacy.stat().st_mtime_ns
            elif patched:
                require((legacy.read_bytes(), legacy.stat().st_mtime_ns) == before, "name-only marker changed")
                warning = "Unclaimed name-only StartingInventory marker for WaFirst"
                require(read(server.log).count(warning) == 1, "expected one legacy marker warning")
                print("Name-only marker preserved and reported")
    require(not root.exists(), "scratch world retained")
    print("PASS: one kit per UUID" if patched else "Reproduced one kit per name")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "starting-inventory", "core", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option not in ("wa", "angel", "dependencies"))
    parser.add_argument("--reproduce", action="store_true", help="expect one kit per name")
    parser.add_argument("--wa-disabled", action="store_true", help="run with WA server module off")
    args = parser.parse_args()
    if len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if args.wa_disabled and not (args.wa and args.reproduce):
        parser.error("pair --wa-disabled with the WA jars and --reproduce")
    replay(args)
