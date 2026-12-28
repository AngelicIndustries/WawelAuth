"""Dedicated Forge test for OpenBlocks ownership before and after a world reload."""
import hashlib
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile

from forge import FORGE, FORGE_1614, HOST, Server, arguments, prepare_server, read, require, wait

BUILDS = {
    "bf7dc845b023e72ea6df24b70557cd42d6f3df91c5bc978d2561c711c963cb52": "1.12.22",
    "32bb13253c45231100cb4f1f16bd95610354f230b848304b7e5b82a4d61af47a": "1.13.6",
}
OPENMODS = "b9bd3adacea71cb2c4c52143d513d2570fd33e9d5ac7a071c7e94edbfb1ed283"


def expected(step, version):
    # Each triple is the original player, the same UUID renamed and a namesake with a different UUID.
    if step == "control":
        owned = "stored=true owned=110" if version == "1.13.6" else "stored=false owned=101"
        return f"control {owned} historical=101 blank=000"
    return f"{step} stored=true owned=110 historical=000 blank=000"


def prepare(root, args):
    # Reuse Forge's private world setup without creating a client or copying a modpack.
    mods = root / "mods"
    mods.mkdir()
    sources = [args.wa, args.angel]
    for pattern in ("gtnhlib-*.jar", "modularui2-*.jar", "*unimixins-all*.jar"):
        jar, = args.dependencies.glob(pattern)
        sources.append(jar)
    for source in sources:
        (mods / source.name).symlink_to(source)
    cache = args.dependencies.parent / "falsepattern"
    if cache.is_dir():
        (root / "falsepattern").symlink_to(cache, target_is_directory=True)
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    mode = "disabled" if args.wa_disabled else "local"
    server = Server(root / "primary", args.java, port, mode)
    prepare_server(args.runtime, server.root, port, mods, mode)
    target = server.root / "mods"
    for mod in (args.openblocks, args.openmods):
        shutil.copyfile(mod, target / mod.name)
    classes = root / "classes"
    classes.mkdir()
    source = args.mcharness / "probe/server/GraveProbe.java"
    subprocess.run(["javac", "--release", "8", "-proc:none", "-cp", args.runtime / FORGE,
                    "-d", classes, source], check=True)
    subprocess.run(["jar", "cf", target / "grave-probe.jar", "-C", classes, "."], check=True)
    return server


def replay(args):
    require(args.server == "forge", "the dedicated grave probe requires Forge 1614")
    FORGE_1614.verify(args.runtime)
    version = BUILDS.get(hashlib.sha256(args.openblocks.read_bytes()).hexdigest())
    require(version, "expected OpenBlocks 1.12.22-GTNH or 1.13.6-GTNH")
    if args.upgrade_to:
        target = BUILDS.get(hashlib.sha256(args.upgrade_to.read_bytes()).hexdigest())
        require((version, target) == ("1.12.22", "1.13.6"), "expected OpenBlocks 1.12.22 -> 1.13.6")
    require(hashlib.sha256(args.openmods.read_bytes()).hexdigest() == OPENMODS, "expected OpenModsLib 0.10.15")
    with tempfile.TemporaryDirectory(prefix="wa-graves-") as tmp:
        root = Path(tmp).resolve()
        server = prepare(root, args)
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
