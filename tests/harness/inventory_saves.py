"""Replay NEI or Galacticraft inventory persistence on dedicated Forge without WA."""
import argparse
import hashlib
from pathlib import Path
import shutil
import signal
import socket
import tempfile

from dedicated import install_probe
from forge import FORGE_1614, HOST, Server, prepare_server, read, require, terminate, wait

NEI = {
    "e46d5f5c03bbf94e34efa28c45146c9d1b7b0f16d726149681801ee99c4edf7b": "2.8.178",
    "3399e9db02cb0e655c35ff4e8fe305449fa73a8a8a8afc0a41aaf717ef9ecec0": "2.9.32",
    "6ae17827c0cd1ac7c46e036900ac73cc7f42976e3747555c695f500add0d94e3": "2.9.43",
}
GALACTICRAFT = {
    "32489c155276596798011f15f27b5ba52fa32272b7065d9707209a10f19a4888": "3.4.41",
    "ad4daaf8e68e31c42c19f82e4108f98d83aa51068b603b98569c70d807e8c96f": "3.5.10",
}
UNIMIXINS = "ad0ea4f92daf7bf7ec5c10e16258425e47929126954aea5d80df69ce26cd7318"
CORE = "95f40043e641c6a68b0055b11df956c3e10770f50a79d7a80fd83a065ec80594"


def fixture(args):
    FORGE_1614.verify(args.runtime)
    digest = hashlib.sha256(args.nei.read_bytes()).hexdigest()
    version = NEI.get(digest)
    require(version or not args.reproduce, "expected a pinned NEI release for the name-keyed control")
    require(hashlib.sha256(args.core.read_bytes()).hexdigest() == CORE, "expected CodeChickenCore 1.5.3")
    print("NEI", version or digest, "CodeChickenCore 1.5.3, no WA")
    jars = [args.core, args.nei]
    if args.galacticraft:
        gc = hashlib.sha256(args.galacticraft.read_bytes()).hexdigest()
        require(gc in GALACTICRAFT or not args.reproduce, "expected a pinned Galacticraft release")
        print("Galacticraft", GALACTICRAFT.get(gc, gc))
        require(hashlib.sha256(args.unimixins.read_bytes()).hexdigest() == UNIMIXINS, "expected UniMixins 0.3.1")
        jars.extend([args.galacticraft, args.unimixins])
        probe, prefix = "GcInventoryProbe", "wa-gcinv"
        steps = ("renamed=empty/empty namesake=mask/boots control=mask/boots", "control=empty/empty") if args.reproduce else (
            "renamed=mask/boots namesake=empty/empty control=mask/boots", "control=mask/boots")
    else:
        probe, prefix = "NeiSaveProbe", "wa-nei"
        reload = "control=388 renamed=empty namesake=264" if args.reproduce else (
            "control=388 renamed=264 namesake=empty")
        steps = ("owner=empty control=empty", reload)
    return jars, probe, prefix, steps


def replay(args):
    jars, probe, prefix, steps = fixture(args)
    with tempfile.TemporaryDirectory(prefix=prefix + "-save-") as tmp:
        root = Path(tmp).resolve()
        with socket.socket() as sock:
            sock.bind((HOST, 0))
            port = sock.getsockname()[1]
        server = Server(root / "primary", args.java, port, "stock")
        mods = server.root / "mods"
        prepare_server(args.runtime, server.root, port, mods, "stock")
        mods.mkdir()
        for jar in jars:
            shutil.copyfile(jar, mods / jar.name)
        install_probe(root, args, server, probe)
        result = server.root / (prefix + "-result")
        for generation, (step, wanted) in enumerate(zip(("seed", "reload"), steps), 1):
            (server.root / (prefix + "-step")).write_text(step)
            result.write_text("")
            try:
                with server.running(generation):
                    found = wait(lambda: read(result), prefix + " result", server.process, 10)
                    print(step, found)
            except Exception:
                print(read(server.log)[-3200:])
                raise
            require(found == wanted, "expected " + wanted + ", got " + found)
            if not args.galacticraft and generation == 1:
                files = server.root / "world/NEI/players"
                names = sorted(f.name for f in files.glob("*.dat") if f.stat().st_size)
                print("Player saves", names)
                if args.reproduce:
                    require(names == ["WaFirst.dat", "WaStable.dat"], "unexpected NEI save names")
        if args.galacticraft and args.reproduce:
            disk = read(server.root / "wa-gcinv-disk")
            print("GC inventory on disk", disk)
            require("wastable" in disk and disk.count("Slot:") == 1 and "Slot:-56b" in disk,
                    "expected only GC slot zero (encoded as byte 200)")
    require(not root.exists(), "scratch world retained")
    print("Reproduced original behavior" if args.reproduce else "PASS: inventory follows UUID")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "nei", "core"):
        parser.add_argument("--" + option, required=True, type=lambda p: Path(p).resolve(strict=True))
    for option in ("galacticraft", "unimixins"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True))
    parser.add_argument("--reproduce", action="store_true", help="expect the pinned releases' original behavior")
    args = parser.parse_args()
    if bool(args.galacticraft) != bool(args.unimixins):
        parser.error("supply --galacticraft and --unimixins together")
    replay(args)
