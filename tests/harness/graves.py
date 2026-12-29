"""Dedicated Forge and Crucible test for OpenBlocks ownership before and after a world reload."""
import hashlib
from pathlib import Path
import shutil
import tempfile

from catalog import pins
from dedicated import prepare_probe
from forge import arguments, read, require, wait
from region_owners import hints

BUILDS = pins("OPENBLOCKS")
OPENMODS = "b9bd3adacea71cb2c4c52143d513d2570fd33e9d5ac7a071c7e94edbfb1ed283"


def expected(step, version):
    # Each triple is the original player, the same UUID renamed and a namesake with a different UUID.
    if step == "control":
        owned = "stored=true owned=110" if version != "1.12.22" else "stored=false owned=101"
        return f"control {owned} historical=101 blank=000"
    return f"{step} stored=true owned=110 historical=000 blank=000"


def replay(args):
    require(not args.bootstrap_crucible, "use a provisioned --runtime for dedicated probes")
    version = BUILDS.get(hashlib.sha256(args.openblocks.read_bytes()).hexdigest())
    require(version, "expected a pinned OpenBlocks release")
    if args.upgrade_to:
        target = BUILDS.get(hashlib.sha256(args.upgrade_to.read_bytes()).hexdigest())
        require((version, target) == ("1.12.22", "1.13.6"), "expected OpenBlocks 1.12.22 -> 1.13.6")
    require(hashlib.sha256(args.openmods.read_bytes()).hexdigest() == OPENMODS, "expected OpenModsLib 0.10.15")
    with tempfile.TemporaryDirectory(prefix="wa-graves-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_probe(root, args, "GraveProbe", (args.openblocks, args.openmods))
        steps = ("control",) if args.wa_disabled else ("place", "reload")
        for generation, step in enumerate(steps, 1):
            if step == "reload" and args.upgrade_to:
                mods = server.root / "mods"
                (mods / args.openblocks.name).rename(root / "previous.jar")
                shutil.copyfile(args.upgrade_to, mods / args.upgrade_to.name)
                version = target
            (server.root / "wa-grave-step").write_text(step)
            result = server.root / "wa-grave-result"
            result.write_text("")
            with server.running(generation):
                found = wait(lambda: read(result), "grave result", server.process, 10)
                print("OpenBlocks", version, found)
                require(found == expected(step, version), "expected " + expected(step, version))
            if step == "place":
                entries = [row["fields"].get("OwnerUUID") for row in hints(server.root / "world/region/r.0.0.mca")
                           if row["kind"] == "TileEntities" and row["position"] == [0, 4, 0]]
                require(entries == ["00000000-0000-0001-0000-000000000002"], f"wrong grave on disk {entries}")
                print("Region grave owner verified")
    require(not root.exists(), "scratch world retained")
    print("PASS: OpenBlocks grave ownership and cleanup")


if __name__ == "__main__":
    parser = arguments(__doc__)
    for option in ("dependencies", "openblocks", "openmods"):
        parser.add_argument("--" + option, required=True, type=lambda p: Path(p).resolve(strict=True))
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--wa-disabled", action="store_true", help="check ownership with the server module off")
    mode.add_argument("--upgrade-to", type=lambda p: Path(p).resolve(strict=True),
                      help="load the old grave with the 1.13.6-GTNH jar after the first save")
    replay(parser.parse_args())
