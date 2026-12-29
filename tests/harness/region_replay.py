"""Check a region-only PortalGun and ChickenChunks import in a disposable Forge world."""
import argparse
from copy import copy
import hashlib
import json
from pathlib import Path
import shutil
import signal
import tempfile

from catalog import pins
from dedicated import prepare_probe
from forge import FORGE_1614, read, require, terminate, wait
from inventory_saves import CORE, LIB
from legacy_import import approve_import
from region_owners import EXPORT, hints, scan

JARS = {
    "portalgun": pins("REGION_OWNERS"),
    "ichun": {"18236a63620280880ccac38f216c126573784bdd101f41e929f0bc92da057a6b"},
}
LOADER_JARS = {
    "chickenchunks": {"4bf193e3b9a91bceef65e82f6a27ee5c050d29552ef7e1606f222a79571fc44e"},
    "core": {key for key, value in CORE.items() if value == "1.0.7.47"},
    "lib": {key for key, value in LIB.items() if value == "1.1.3.138"},
}


def run_step(server, generation, phase, expected, loaders):
    (server.root / "wa-region-step").write_text(phase)
    result = server.root / "wa-region-result"
    result.write_text("")
    try:
        with server.running(generation):
            found = wait(lambda: read(result), phase, server.process, 20)
            print(phase, found)
            require(found == expected, "expected " + expected)
    except Exception:
        print(read(server.log)[-4800:])
        raise
    evidence = {(row["id"], row["fields"].get("owner")) for row in
                hints(server.root / "world/region/r.0.0.mca") if "owner" in row["fields"]}
    wanted = {("PortalGun.portal_entityturret", "WaFirst")}
    if loaders:
        wanted.update({("ChickenChunkLoader", "WaStable"), ("ChickenSpotLoader", "WaStable")})
    require(evidence == wanted, f"unexpected saved owners {evidence}")


def channels(attacks, namesake, owner, loader):
    def keys(name):
        return f"def,coopA,coopB,{name}_A,{name}_B"
    return f"attack={attacks} channels={keys(namesake)}/{keys(owner)} loader={loader}"


def replay(args):
    FORGE_1614.verify(args.runtime)
    jars = []
    loaders = bool(args.chickenchunks)
    require(all(bool(getattr(args, name)) == loaders for name in LOADER_JARS),
            "supply --chickenchunks, --core and --lib together")
    inputs = JARS | LOADER_JARS if loaders else JARS
    for flag, known in inputs.items():
        jar = getattr(args, flag)
        require(hashlib.sha256(jar.read_bytes()).hexdigest() in known, f"unexpected {flag} build")
        jars.append(jar)
    with tempfile.TemporaryDirectory(prefix="wa-region-replay-") as tmp:
        root = Path(tmp)
        stock = copy(args)
        stock.wa = None
        old = prepare_probe(root, stock, "RegionOwnerProbe", jars)
        run_step(old, 1, "seed", channels("0001", "WaFirst", "WaFirst", "WaStable"), loaders)
        run_step(old, 2, "reload", channels("0011", "WaFirst", "Changed", "WaStable"), loaders)
        target = root / "import"
        target.mkdir()
        server = prepare_probe(target, args, "RegionOwnerProbe", jars)
        config = server.root / "config/wawelauth/server.json"
        config.write_text(json.dumps({**json.loads(config.read_text()), "uniquePlayerNames": True}))
        world = server.root / "world"
        (world / "region").mkdir(parents=True)
        region = Path("region/r.0.0.mca")
        shutil.copyfile(old.root / "world" / region, world / region)
        # Keep Forge's block mappings, without any original playerdata or mod indexes.
        shutil.copyfile(old.root / "world/level.dat", world / "level.dat")
        export = world / EXPORT
        require(scan(world, export) == 0, "region export failed")
        run_step(server, 1, "pending", "pending", loaders)
        review = server.db.parent / "server-names-review.json"
        approve_import(server.db, review, ["WaFirst", "WaStable"] if loaders else ["WaFirst"])
        # Original spelling, case variant, renamed owner, unrelated player.
        expected = channels("1101", "WaFirst_2", "WaFirst", "WaStable_2" if loaders else "WaStable")
        run_step(server, 2, "assigned", expected, loaders)
        require(not review.exists(), "review not archived")
        export.unlink()
        run_step(server, 3, "assigned", expected, loaders)
        require(not review.exists(), "review reopened")
    require(not root.exists(), "scratch world retained")
    print("PASS: region-only import preserves turret and personal channels" +
          (" and reserves the inactive loader name" if loaders else ""))


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "wa", "angel", "dependencies", *JARS, *LOADER_JARS):
        parser.add_argument("--" + option, required=option not in LOADER_JARS, type=lambda p: Path(p).resolve(strict=True))
    parser.set_defaults(wa_disabled=False)
    replay(parser.parse_args())
