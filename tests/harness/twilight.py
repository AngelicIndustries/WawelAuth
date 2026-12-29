"""Dedicated Forge replay for Twilight Forest's Charm of Keeping."""
import hashlib
from pathlib import Path
import shutil
import tempfile

from baubles import BAUBLES
from dedicated import prepare_probe
from forge import FORGE_1614, arguments, read, require, wait

BUILDS = {
    "958d07dbcb66958700eb4acd3a31b5119cccdb5dbf90850a964f51017c0c3130": "2.7.47",
    "5e7fdba10ad0528b16f5a575c3cf57b6059da1e52b36a762f4f5542c20f7f451": "2.8.8",
    "b7c62d06bfb20f6a91199ecdc7df5229329304712bb9efa4ad8884811c1e4b29": "2.8.10",
}
UNSUPPORTED = "84eb70c61c8e73e2dc7c5e5a332789f379ed1b31bf70b51f25146affb182a818"


def expected(step, disabled, version):
    # Triples cover namesake, renamed owner, repeat. Each pair is main inventory and equipment.
    if step == "bare":
        return "bare reuse=10/00/00" if disabled else "bare reuse=00/10/00"
    if step == "death":
        reuse = "11/00/00" if disabled else "00/11/00"
        unrelated = "01/00/00" if disabled else "00/11/00"
        logout = "01/00/00" if disabled else "00/01/00"
        if disabled and version == "2.7.47":
            # The old name receives the equipment before the effect dereferences a missing main inventory.
            unrelated = logout = "01NPE/00/00"
        cache = "1/0" if disabled else "0/1"
        return f"death distinct=00/11/00 reuse={reuse} unrelated={unrelated} logout={logout} cache={cache}"
    saved = "1/0" if disabled else "0/1"
    return f"reload saved={saved} backup={saved} respawn=00/00/00"


def saved_files(root, disabled):
    primary = root / "probe-data"
    backup = root / "probe-backup"
    backup.mkdir()
    key = "WaTwin" if disabled else "00000000-0000-0001-0000-000000000002"
    require({p.name for p in primary.iterdir()} == {key + ".tf", key + ".tfback"}, "unexpected storage keys")
    shutil.copyfile(primary / (key + ".tfback"), backup / (key + ".tfback"))
    legacy = {}
    if not disabled:
        # Seed valid name-only records. They must survive untouched and grant nothing to the new namesake.
        for folder, suffix in ((primary, ".tf"), (backup, ".tfback")):
            old = folder / ("WaTwin" + suffix)
            legacy[old] = (folder / (key + suffix)).read_bytes()
            old.write_bytes(legacy[old])
    return legacy


def replay(args):
    require(args.server == "forge", "the dedicated charm probe requires Forge 1614")
    FORGE_1614.verify(args.runtime)
    digest = hashlib.sha256(args.twilight.read_bytes()).hexdigest()
    if args.version_control:
        require(not args.baubles and digest == UNSUPPORTED, "version control requires 2.7.45 without Baubles")
        version = "2.7.45 (unpatched control)"
    else:
        version = BUILDS.get(digest)
        require(version, "expected a pinned Twilight Forest release")
    jars = [args.twilight]
    if args.baubles:
        require(hashlib.sha256(args.baubles.read_bytes()).hexdigest() in BAUBLES, "expected a pinned BaublesExpanded release")
        jars.append(args.baubles)
    with tempfile.TemporaryDirectory(prefix="wa-charm-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_probe(root, args, "KeepingProbe", jars)
        legacy = {}
        steps = ("death", "reload") if args.baubles else ("bare",)
        for generation, step in enumerate(steps, 1):
            (server.root / "wa-charm-step").write_text(step)
            result = server.root / "wa-charm-result"
            result.write_text("")
            with server.running(generation):
                found = wait(lambda: read(result), "charm result", server.process, 10)
                print("Twilight Forest", version, found)
                wanted = expected(step, args.wa_disabled or args.version_control, version)
                require(found == wanted, "expected " + wanted)
            if step == "death":
                legacy = saved_files(server.root, args.wa_disabled)
        for path, original in legacy.items():
            require(path.read_bytes() == original, "legacy data changed")
    require(not root.exists(), "scratch world retained")
    print("PASS: Twilight Forest recovery and cleanup")


if __name__ == "__main__":
    parser = arguments(__doc__)
    for option in ("dependencies", "twilight"):
        parser.add_argument("--" + option, required=True, type=lambda p: Path(p).resolve(strict=True))
    parser.add_argument("--baubles", type=lambda p: Path(p).resolve(strict=True),
                        help="include equipment, logout and file recovery tests")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--wa-disabled", action="store_true", help="run the native control")
    mode.add_argument("--version-control", action="store_true", help="check that WA skips Twilight Forest 2.7.45")
    replay(parser.parse_args())
