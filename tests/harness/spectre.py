"""Replay two personal Random Things rooms across an isolated Forge restart."""
import argparse
from copy import copy
import gzip
import hashlib
import json
from pathlib import Path
import shutil
import signal
import tempfile

from dedicated import prepare_probe
from forge import FORGE_1614, read, require, terminate, wait
from legacy_import import approve_import

RANDOM_THINGS = {
    "c60aa318787341b4bcebc8c4f97c340bed0285955f1183fc1749fd70235f771b": "2.2.4",
    "2f25fd1126335f7140ddabe633d24c8d3fd8211d004293b798034af1e21013a2": "2.7.15",
}
SAVE = "world/data/SpectreHandler.dat"


def prepare(root, args, version):
    root.mkdir(exist_ok=True)
    jars = [args.random_things]
    if not args.wa and version == "2.7.15":
        mixins, = args.dependencies.glob("*unimixins-all*.jar")
        jars.append(mixins)
    server = prepare_probe(root, args, "SpectreProbe", jars)
    (server.root / "config/RandomThings.cfg").write_text("settings {\n    I:SpectreDimensionID=2\n}\n")
    if args.wa:
        config = server.root / "config/wawelauth/server.json"
        config.write_text(json.dumps({**json.loads(config.read_text()), "uniquePlayerNames": True}))
        (server.root / "wa-spectre-assigned").touch()
    return server


def run_step(server, generation, phase, wanted):
    (server.root / "wa-spectre-step").write_text(phase)
    result = server.root / "wa-spectre-result"
    result.write_text("")
    try:
        with server.running(generation):
            found = wait(lambda: read(result), "Spectre rooms", server.process, 15)
            print(phase, found)
    except Exception:
        print(read(server.log)[-6400:])
        raise
    require(found == wanted, "expected " + wanted)


def verify_rooms(path, names):
    # Check the saved map independently of the player's teleport destination. In
    # particular, a held name must keep its original room even after a restart.
    data = gzip.decompress(path.read_bytes())
    require(data.startswith(b"\x0a\x00\x00\x0a\x00\x04data"), "missing WorldSavedData wrapper")
    require(b"\x09\x00\x0aplayerList\x0a" + len(names).to_bytes(4, "big") in data, "wrong room count")
    for index, name in enumerate(names):
        owner = b"\x08\x00\x0aplayerName" + len(name).to_bytes(2, "big") + name.encode("ascii")
        position = b"\x03\x00\x08position" + index.to_bytes(4, "big")
        require(owner + position in data or position + owner in data, "wrong Spectre room for " + name)


def replay(args):
    FORGE_1614.verify(args.runtime)
    version = RANDOM_THINGS[hashlib.sha256(args.random_things.read_bytes()).hexdigest()]
    print("Random Things", version)
    with tempfile.TemporaryDirectory(prefix="wa-spectre-") as tmp:
        root = Path(tmp).resolve()
        seed = copy(args)
        if args.unassigned:
            seed.wa = None
        server = prepare(root, seed, version)
        run_step(server, 1, "seed", "WaFirst/0/57 WaStable/1/133")
        storage = server.root / SAVE
        names = ["WaFirst", "WaStable"]
        verify_rooms(storage, names)
        expected = "WaFirst/0/57 WaRenamed/2/0 WaStable/1/133"
        if args.unassigned:
            server = prepare(root / "import", args, version)
            imported = server.root / SAVE
            imported.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(storage, imported)
            shutil.copytree(storage.parents[1] / "DIM2", server.root / "world/DIM2")
            review = server.db.parent / "server-names-review.json"
            run_step(server, 2, "pending", "migration pending")
            verify_rooms(imported, names)
            require(all(row["source"] == "RandomThings" for row in json.loads(review.read_text())["legacyNames"]),
                    "unexpected legacy name source")
            approve_import(server.db, review)
            expected = "WaFirst_2/2/0 WaFirst/0/57 WaStable_2/3/0"
            names.extend(["WaFirst_2", "WaStable_2"])
        else:
            names.append("WaRenamed")
        for generation, phase in enumerate(("transfer", "restart"), 3 if args.unassigned else 2):
            run_step(server, generation, phase, expected)
            verify_rooms(server.root / SAVE, names)
            if args.unassigned:
                require(not review.exists(), "review reopened or left unarchived")
    require(not root.exists(), "scratch world retained")
    print("PASS", version, "legacy room review" if args.unassigned else "stock name reuse reproduced")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "random-things", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option not in ("wa", "angel"))
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--reproduce", action="store_true", help="use raw player names")
    mode.add_argument("--unassigned", action="store_true", help="import stock SpectreHandler and room data")
    parser.set_defaults(wa_disabled=False)
    args = parser.parse_args()
    if args.unassigned != bool(args.wa) or args.unassigned != bool(args.angel):
        parser.error("supply --wa and --angel only for --unassigned")
    replay(args)
