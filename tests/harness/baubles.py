"""Exercise BaublesExpanded through same-name joins, renames and world restarts."""
import hashlib
import json
from pathlib import Path
import shutil
import tempfile

from collisions import LOCAL, NAME, OTHER, leave, observe, select
from dedicated import install_probe, prepare_probe
from forge import FORGE_1614, arguments, read, require, run, wait
from server_names import paired_servers

BAUBLES = {
    "78708c2967bd89edc4135b424dd1212d2efea88c7142aad7fb9b627499b387d3": "2.2.30-GTNH",
    "77949d2141af0c28871d6dbf3ee58ae28f4f5b1c2de545afc7f197732da428f4": "2.3.2-GTNH",
}
MARKER = {LOCAL: "diamond", OTHER: "emerald"}
FIXED = "shared=false follows=true intact=true rebound=owner"
NATIVE = "shared=true follows=false intact=false rebound=namesake"


def check_cache(server, disabled=False):
    facts = wait(lambda: read(server.root / "wa-baubles-cache"), "equipment cache", server.process, 10)
    print("Cache", facts)
    require(facts == (NATIVE if disabled else FIXED), "unexpected equipment cache behavior")


def cache_only(args):
    FORGE_1614.verify(args.runtime)
    with tempfile.TemporaryDirectory(prefix="wa-baubles-test-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_probe(root, args, "BaublesProbe", (args.baubles,))
        (server.root / "wa-baubles-step").write_text("read")
        with server.running(1):
            check_cache(server, args.wa_disabled)
    require(not root.exists(), "scratch world retained")
    print("PASS: Baubles cache and cleanup")


def visit(actor, primary, other, issuer, name, seed):
    identity = select(actor, primary, f"{NAME} OFF local {issuer} {other.port}")
    require(identity == (primary if issuer == LOCAL else other).identity(NAME), "wrong provider")
    result = primary.root / "wa-baubles-result"
    result.write_text("")
    (primary.root / "wa-baubles-step").write_text(MARKER[issuer] if seed else "read")
    actor.action("join")
    actor.expect(name, 0, identity)
    reply = wait(lambda: read(result), "login slot", primary.process, 10)
    uid, slot = reply.split()
    require(uid == identity, "wrong server player")
    expected = "item." + MARKER[issuer]
    require(slot == ("empty" if seed else expected), f"{issuer} loaded {slot} on join as {name}")
    observe(actor, "equipment", expected, ("empty",))
    print("Equipment", issuer, name, slot, "client", expected)
    leave(actor, primary, name)


def replay(root, args, actor, dist):
    primary, other = paired_servers(root, args, actor, dist)
    shutil.copyfile(args.baubles, primary.root / "mods" / args.baubles.name)
    install_probe(root, args, primary, "BaublesProbe")
    settings = primary.root / "config/wawelauth/server.json"
    config = json.loads(settings.read_text())
    (primary.root / "wa-baubles-step").write_text("read")
    players = primary.root / "world/playerdata"
    legacy = {}
    with other.running(1):
        for generation, unique in enumerate((True, False, True), 1):
            settings.write_text(json.dumps({**config, "uniquePlayerNames": unique}))
            (primary.root / "wa-baubles-cache").write_text("")
            with primary.running(generation):
                check_cache(primary)
                for issuer in ((LOCAL, OTHER) if generation == 1 else (OTHER, LOCAL)):
                    name = NAME + "_2" if unique and issuer == OTHER else NAME
                    if generation == 1 and issuer == OTHER:
                        # With no UUID save yet, an old name-only file must not become Zeta's equipment.
                        original = (players / (primary.identity(NAME) + ".baub")).read_bytes()
                        for stem in (NAME, name):
                            for suffix in (".baub", ".baubback"):
                                path = players / (stem + suffix)
                                require(not path.exists(), "unexpected name-based file")
                                legacy[path] = original
                                path.write_bytes(original)
                    visit(actor, primary, other, issuer, name, generation == 1)
                warning = "Unclaimed name-only Baubles equipment for "
                require(read(primary.log).count(warning) == int(generation == 1), "wrong legacy warning count")
            if generation == 2:
                # Leave only Zeta's backup for the rename back to the suffixed name.
                key = other.identity(NAME)
                require((players / (key + ".baubback")).is_file(), "missing backup")
                (players / (key + ".baub")).rename(root / "zeta-primary")
            for path, data in legacy.items():
                require(path.read_bytes() == data, "legacy equipment changed")


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--baubles", required=True, type=lambda p: Path(p).resolve(strict=True))
    parser.add_argument("--cache-only", dest="dependencies", type=lambda p: Path(p).resolve(strict=True),
                        help="run only the dedicated cache probe using dependencies from this directory")
    parser.add_argument("--wa-disabled", action="store_true", help="native control for --cache-only")
    parser.set_defaults(mode="baubles", scores=None)
    options = parser.parse_args()
    require(hashlib.sha256(options.baubles.read_bytes()).hexdigest() in BAUBLES, "expected BaublesExpanded 2.2.30 or 2.3.2")
    options.extra_mods = (options.baubles,)
    require(options.server == "forge", "the Baubles probe requires Forge 1614")
    if options.dependencies:
        cache_only(options)
    else:
        require(not options.wa_disabled, "--wa-disabled requires --cache-only")
        run(options, replay)
