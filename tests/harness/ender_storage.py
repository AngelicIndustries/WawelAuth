"""Replay personal EnderStorage chests and tanks across a dedicated Forge restart."""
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
from inventory_saves import CORE, LIB, NEI
from legacy_import import approve_import

ENDER = {
    "31a232d9b0b038c2f6f0afb23e3007c726ebe12bcefd5c2a6ad25cd6e6d232e8": "1.4.5.24",
    "a8b1209284c584a539f657bafc00c2bbb6cffb3bf06630f6f01fff977ea0b846": "1.4.7.37",
    "62727a1558e0a5c80994964616271a5a0a8e84bdceba62b5ab1978a89c5d489f": "1.4.13",
    "723343fb0893c940c5962212faf03d876667a98848898d275c578d15ff73508c": "1.8.9",
}
GTNH_CORE = "5064be7071cb761dc677e5139bd0034a9c01dd2361aa3ecd6d65ebbb61a9771a"


def fixture(args):
    FORGE_1614.verify(args.runtime)
    version = ENDER[hashlib.sha256(args.ender.read_bytes()).hexdigest()]
    core = {**CORE, GTNH_CORE: "1.4.24"}[hashlib.sha256(args.core.read_bytes()).hexdigest()]
    lib = LIB[hashlib.sha256(args.lib.read_bytes()).hexdigest()] if args.lib else None
    print("EnderStorage", version, "CodeChickenCore", core, "CodeChickenLib", lib)
    require(bool(lib) == (core != "1.4.24"), "supply --lib for legacy CodeChickenCore only")
    jars = [args.ender, args.core] + ([args.lib] if args.lib else [])
    # On Blightfall CE the pack's NEI supplies the early CodeChickenLib dependency declaration.
    if core == "1.1.13":
        require(args.nei and NEI.get(hashlib.sha256(args.nei.read_bytes()).hexdigest()) == "2.4.13",
                "supply --nei with Blightfall CE's NEI 2.4.13")
        jars.append(args.nei)
    return jars, version == "1.4.5.24"


def prepare(root, args, jars, chest_only):
    root.mkdir(exist_ok=True)
    server = prepare_probe(root, args, "EnderStorageProbe", jars)
    if chest_only:
        (server.root / "wa-ender-chest-only").touch()
        print("Chest only. Incompatible tank tile on Forge 1614")
    if args.wa:
        config = server.root / "config/wawelauth/server.json"
        config.write_text(json.dumps({**json.loads(config.read_text()), "uniquePlayerNames": not args.reproduce}))
        if not args.reproduce:
            (server.root / "wa-ender-assigned").touch()
    return server


def run_step(server, generation, step, wanted):
    (server.root / "wa-ender-step").write_text(step)
    result = server.root / "wa-ender-result"
    result.write_text("")
    try:
        with server.running(generation):
            found = wait(lambda: read(result), "EnderStorage", server.process, 10)
            print(step, found)
    except Exception:
        print(read(server.log)[-4800:])
        raise
    if (server.root / "wa-ender-chest-only").exists() and step != "pending":
        wanted = " ".join(pair.rsplit("/", 1)[0] for pair in wanted.split())
    require(found == wanted, "expected " + wanted)


def verify_keys(storage, chest_only):
    active = (storage / "lock.dat").read_bytes()[0]
    require(active in (0, 1), "unexpected EnderStorage save index")
    nbt = gzip.decompress((storage / f"data{active + 1}.dat").read_bytes())
    for owner in ("WaFirst", "WaStable", "global"):
        for kind in (("item",) if chest_only else ("item", "liquid")):
            key = f"123|{owner}|{kind}".encode()
            require(bytes((10, 0, len(key))) + key in nbt, f"missing saved channel {key}")


def replay(args):
    jars, chest_only = fixture(args)
    with tempfile.TemporaryDirectory(prefix="wa-ender-storage-") as tmp:
        root = Path(tmp).resolve()
        seed = copy(args)
        if args.unassigned:
            seed.wa = None
        server = prepare(root, seed, jars, chest_only)
        run_step(server, 1, "seed", "owner=WaFirst/264/264 control=WaStable/388/388 public=global/265/265")
        storage = server.root / "world/EnderStorage"
        verify_keys(storage, chest_only)
        if args.unassigned:
            server = prepare(root / "import", args, jars, chest_only)
            imported = server.root / "world/EnderStorage"
            shutil.copytree(storage, imported)
            review = server.db.parent / "server-names-review.json"
            run_step(server, 2, "pending", "migration pending")
            verify_keys(imported, chest_only)
            approve_import(server.db, review)
            for generation, phase in enumerate(("transfer", "restart"), 3):
                run_step(server, generation, phase, "namesake=WaFirst_2/0/0 renamed=WaFirst/264/264 "
                         "control=WaStable_2/0/0 public=global/265/265 literal=global_2/0/0")
                require(not review.exists(), "review reopened or left unarchived")
                verify_keys(imported, chest_only)
        else:
            private = ("namesake=WaFirst_2/0/0 renamed=WaFirst/264/264" if args.assigned
                       else "namesake=WaFirst/264/264 renamed=WaRenamed/0/0")
            literal = "global_2/0/0" if args.assigned else "global/265/265"
            run_step(server, 2, "reload", private + " control=WaStable/388/388 public=global/265/265 literal=" + literal)
    require(not root.exists(), "scratch world retained")
    print("Reproduced original behavior" if args.reproduce else "PASS: separate personal and public storage")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "ender", "core", "lib", "nei", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option not in ("lib", "nei", "wa", "angel", "dependencies"))
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--reproduce", action="store_true", help="use raw player names")
    mode.add_argument("--assigned", action="store_true", help="use WA server names")
    mode.add_argument("--unassigned", action="store_true", help="import only stock EnderStorage data")
    parser.set_defaults(wa_disabled=False)
    args = parser.parse_args()
    if len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if not args.reproduce and not args.wa:
        parser.error("--assigned and --unassigned require the WA jars")
    replay(args)
