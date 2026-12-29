"""Replay Mariculture jewelry and material caches on a disposable Forge server."""
import argparse
import hashlib
from pathlib import Path
import signal
import tempfile
import uuid

from dedicated import prepare_probe, repack_control
from forge import FORGE_1614, read, require, terminate, wait

MARICULTURE = "a46e14f4e6073fb7cf1f139826bf36c93a94a459ef10c103f0b0bf68ef0013b4"
ENCHIRIDION = "af168f67ea58a05664a43104bca81bd57ee8c7a0f292ebe14cd310c469bbfd15"
PREFIX = "Mariculture-Mirror-"


def replay(args):
    FORGE_1614.verify(args.runtime)
    require(hashlib.sha256(args.mariculture.read_bytes()).hexdigest() == MARICULTURE,
            "expected Mariculture Deluxe 1.2.4.2a")
    require(hashlib.sha256(args.enchiridion.read_bytes()).hexdigest() == ENCHIRIDION,
            "expected Enchiridion 2.0.2a")
    cache = "name" if args.reproduce else "uuid"
    transfer = "renamed=empty namesake=red" if args.reproduce else "renamed=red namesake=empty"
    steps = [("seed", f"owner=red cache={cache}"), ("reload", "control=blue")]
    with tempfile.TemporaryDirectory(prefix="wa-mirror-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_probe(root, args, "MaricultureProbe", [args.mariculture, args.enchiridion])
        if args.repack_control:
            repack_control(server, args.mariculture)
        folder = server.root / "world/data"
        result = server.root / "wa-mirror-result"
        for generation, (phase, expected) in enumerate(steps, 1):
            (server.root / "wa-mirror-step").write_text(phase)
            result.write_text("")
            try:
                with server.running(generation):
                    found = wait(lambda: read(result), "mirror result", server.process, 10)
                    print(phase, found)
            except Exception:
                print(read(server.log)[-6000:])
                raise
            wanted = f"{expected} {transfer} shared=blue offlineCache=name"
            require(found == wanted, "expected " + wanted)
            if phase == "seed":
                names = ["WaFirst", "WaStable", "WaRenamed"] if args.reproduce else [
                    str(uuid.UUID(int=i)) for i in (1, 2, 3)]
                files = {p.name for p in folder.glob(PREFIX + "*.dat") if p.stat().st_size}
                print("Mirror saves", sorted(files))
                require(files == {PREFIX + name + ".dat" for name in names + ["PlayerOffline"]},
                        "wrong mirror filenames")
                if not args.reproduce:
                    # Replace the empty namesake save with only an ambiguous legacy file.
                    (folder / (PREFIX + names[2] + ".dat")).unlink()
                    legacy = folder / (PREFIX + "WaFirst.dat")
                    preserved = (folder / (PREFIX + names[1] + ".dat")).read_bytes()
                    with legacy.open("xb") as dest:
                        dest.write(preserved)
            elif not args.reproduce:
                require(legacy.read_bytes() == preserved, "name-only mirror was changed")
                require("Unclaimed name-only Mariculture mirror" in read(server.log), "missing legacy warning")
                print("Name-only mirror preserved and reported")
    require(not root.exists(), "scratch world retained")
    print("Reproduced original behavior" if args.reproduce else "PASS: per-player mirrors by UUID and shared offline mode")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "mariculture", "enchiridion", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option not in ("wa", "angel", "dependencies"))
    parser.add_argument("--reproduce", action="store_true", help="expect original name-based ownership")
    parser.add_argument("--wa-disabled", action="store_true", help="run with WA server module off")
    parser.add_argument("--repack-control", action="store_true", help="expect WA to skip a repacked Mariculture jar")
    args = parser.parse_args()
    if args.repack_control and not (args.wa and args.reproduce and not args.wa_disabled):
        parser.error("--repack-control requires active WA and --reproduce")
    if len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if args.wa_disabled and not (args.wa and args.reproduce):
        parser.error("--wa-disabled requires the WA jars and --reproduce")
    replay(args)
