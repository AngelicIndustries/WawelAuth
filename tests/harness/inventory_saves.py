"""Replay NEI or Galacticraft inventory persistence on dedicated Forge."""
import argparse
import hashlib
from pathlib import Path
import shutil
import signal
import socket
import tempfile

from dedicated import install_probe, prepare_probe
from forge import FORGE_1614, HOST, Server, prepare_server, read, require, terminate, wait

NEI = {
    "dfc653c7eec153fffa896d718b55af29fe68893bc324346951d2f79968bd3852": "1.0.4.102",
    "664e4e72dd046fb87400a5f357e5d46c409b812cbb73f237cdb337fd9c13a132": "1.0.4.107",
    "02132194cc650d927f0e77169005edc2e737c3b082f6855fec0572ccccbda54e": "1.0.4.83",
    "27d0f0c8fee56045945f9527d9775b00b7d74cd3c97aa2e781050c3bb009dd3e": "1.0.5.120-JADED_PATCHED",
    "3ebbc2f82b61812aa158375005a47da4d450bec870860fcbf015a64de74cde1c": "1.0.5.120",
    "436ca907e170d7438545a79b2a4d7231fe4d4a85823c8f79090deddc208a4058": "2.4.13",
    "e46d5f5c03bbf94e34efa28c45146c9d1b7b0f16d726149681801ee99c4edf7b": "2.8.178",
    "3399e9db02cb0e655c35ff4e8fe305449fa73a8a8a8afc0a41aaf717ef9ecec0": "2.9.32",
    "f6831be7a6110aab68801066ae13e413cd6b41c2c7a258ff72281061486fad42": "2.9.35",
    "6ae17827c0cd1ac7c46e036900ac73cc7f42976e3747555c695f500add0d94e3": "2.9.43",
}
UNLISTED_NEI = "ce2da970b4421cf9e29479a42993e14a5a910c6c5de897c72658c7847b5eac99"  # 2.9.34-GTNH
GALACTICRAFT = {
    "32489c155276596798011f15f27b5ba52fa32272b7065d9707209a10f19a4888": "3.4.41",
    "ad4daaf8e68e31c42c19f82e4108f98d83aa51068b603b98569c70d807e8c96f": "3.5.10",
}
UNIMIXINS = "ad0ea4f92daf7bf7ec5c10e16258425e47929126954aea5d80df69ce26cd7318"
CORE = {
    "96453a8432ddf748444929054f7b60be8597c27c7396b6bedade06e0e2b214fd": "1.1.13",
    "6a009859c63103490b3741e54aeb87aba1e77253bde710140fa1585dc6f2434d": "1.0.4.29",
    "c4c83f6866e73d6988b4e3934ece899e30d80bdfd7398fc46e9b1722ba9aa270": "1.0.6.41",
    "47e6dcd327be2ea2fde3f484128f57fbe4bde92bc675550152d233c309985333": "1.0.6.43",
    "dea5913e44c0d6165ad745ba2f803cd38b2258c919e0902230d15e949df9c2b6": "1.0.7.46",
    "3d1527c54e84dc8ae2f7d1109e646420e82bd3b09a811641f1f9a810c46c5f93": "1.0.7.47",
    "95f40043e641c6a68b0055b11df956c3e10770f50a79d7a80fd83a065ec80594": "1.5.3",
}
LIB = {
    "84e43f40a2530c83583260ba6bda0a06d90e93db01894e15d99b5da0b5941925": "1.1.10",
    "8441378f467c67487a8499771061ba8d91751d3cdf65276da6413c0ccb1b7cfd": "1.1.3.127",
    "656267cc5c84631f000d4a8b1f3a92efb91d87cedd783a1c3ca14bef724e7a02": "1.1.3.136",
    "4a0d192a34e7ef3e7af039f64dc6426bd0a5a343aae4dd1107b2043a616a77f7": "1.1.3.138",
    "7967608b79942386d676aa10e36d8e789aea4e8c63e9b75c4bedf84506244e1a": "1.1.3.140",
}


def fixture(args):
    FORGE_1614.verify(args.runtime)
    digest = hashlib.sha256(args.nei.read_bytes()).hexdigest()
    version = NEI.get(digest)
    if args.wa and args.reproduce and not args.wa_disabled:
        require(digest == UNLISTED_NEI, "expected unlisted NEI 2.9.34 for the selector control")
        version = "2.9.34"
    require(version or not args.reproduce, "expected a pinned NEI release for the name-keyed control")
    core = CORE.get(hashlib.sha256(args.core.read_bytes()).hexdigest())
    require(core, "expected a known CodeChickenCore release")
    print("NEI", version or digest, "CodeChickenCore", core)
    jars = [args.core, args.nei]
    if args.lib:
        lib = LIB.get(hashlib.sha256(args.lib.read_bytes()).hexdigest())
        require(lib, "expected a known CodeChickenLib release")
        print("CodeChickenLib", lib)
        jars.append(args.lib)
    else:
        require(core == "1.5.3", "supply --lib for legacy CodeChickenCore")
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
    return jars, probe, prefix, steps, version


def replay(args):
    jars, probe, prefix, steps, version = fixture(args)
    with tempfile.TemporaryDirectory(prefix=prefix + "-save-") as tmp:
        root = Path(tmp).resolve()
        if args.wa:
            server = prepare_probe(root, args, probe, jars)
            # ModularUI 2 refuses NEI 1.x. No client UI is needed on this dedicated server.
            if version and version.startswith("1."):
                ui, = (server.root / "mods").glob("modularui2-*.jar")
                ui.rename(root / ui.name)
            if not args.reproduce:
                (server.root / "wa-nei-uuid").touch()
        else:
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
        legacy = None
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
                elif args.wa:
                    owner = "00000000-0000-0001-0000-000000000002.dat"
                    control = "00000000-0000-0005-0000-000000000006.dat"
                    require(names == [owner, control], "expected exactly two UUID saves")
                    legacy = (files / control).read_bytes()
                    with (files / "WaFirst.dat").open("xb") as dest:
                        dest.write(legacy)
            if legacy is not None and generation == 2:
                require((files / "WaFirst.dat").read_bytes() == legacy, "name-only save was changed")
                require("Unclaimed name-only NEI save WaFirst.dat" in read(server.log), "missing legacy warning")
                print("Name-only emerald save preserved and reported")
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
    for option in ("galacticraft", "unimixins", "lib", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True))
    parser.add_argument("--reproduce", action="store_true", help="expect the pinned releases' original behavior")
    parser.add_argument("--wa-disabled", action="store_true", help="run with WA server module off")
    args = parser.parse_args()
    if len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if args.wa_disabled and not args.wa:
        parser.error("--wa-disabled requires the WA jars")
    if args.wa and (args.galacticraft or (args.wa_disabled and not args.reproduce)):
        parser.error("use WA for NEI only and pair --wa-disabled with --reproduce")
    if bool(args.galacticraft) != bool(args.unimixins):
        parser.error("supply --galacticraft and --unimixins together")
    replay(args)
