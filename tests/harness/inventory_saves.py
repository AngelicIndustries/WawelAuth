"""Replay NEI or Galacticraft inventory persistence on dedicated Forge."""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import signal
import tempfile

from dedicated import prepare_gtnh, prepare_probe, repack_control
from forge import FORGE_1614, read, require, terminate, wait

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
    "95498ff89095e492beacff1b34f05a107eec18985b6b2c5f368eca4f824dcd37": "3.0.12.454",
    "8c8b588e9f7199342308d53ad097275aa3999154da0854b4a178a71d65629282": "3.0.12.498",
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


# Project Ozone distributes three matched jars. GTNH bundles these in one.
GC_COMPANIONS = {
    "3.0.12.454": ("5ade06014de0838761882db4ee94d10cef0631290b02f1311c6588a150e99fdd",
                   "64c874ac6e860f6a9ea0743b6ab5c177a04251f02b85d33611b88eff1f310f8c"),
    "3.0.12.498": ("a30fcd761b0ffa163743728e7684ea48a0835520744de0082c66253e8430119e",
                   "131439c499e9747cf723c1a7daaaa4b2d2c612f2f25bfc9c7da4af70b44fa6c0"),
}


def galacticraft_mods(core):
    version = GALACTICRAFT.get(hashlib.sha256(core.read_bytes()).hexdigest())
    require(version, "expected a pinned Galacticraft release")
    print("Galacticraft", version)
    result = [core]
    for mod, pin in zip(("Galacticraft-Planets", "MicdoodleCore"), GC_COMPANIONS.get(version, ())):
        companion = core.with_name(f"{mod}-1.7-{version}.jar")
        require(hashlib.sha256(companion.read_bytes()).hexdigest() == pin, f"expected {mod} {version}")
        result.append(companion)
    return result


def gc_steps(args):
    if args.reproduce:
        return "renamed=empty/empty namesake=mask/boots control=mask/boots", "control=empty/empty"
    return ("namesake=empty renamed=10 repeat=empty control=10 repeat=empty",) * 2


def fixture(args):
    FORGE_1614.verify(args.runtime)
    if args.gtnh:
        return [], "GcInventoryProbe", "wa-gcinv", gc_steps(args), None
    digest = hashlib.sha256(args.nei.read_bytes()).hexdigest()
    version = NEI.get(digest)
    if args.wa and args.reproduce and not args.wa_disabled and not args.galacticraft:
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
        jars.extend(galacticraft_mods(args.galacticraft))
        mixins = args.unimixins
        if args.wa:
            mixins, = args.dependencies.glob("*unimixins-all*.jar")
        require(hashlib.sha256(mixins.read_bytes()).hexdigest() == UNIMIXINS, "expected UniMixins 0.3.1")
        if not args.wa:
            jars.append(mixins)
        probe, prefix = "GcInventoryProbe", "wa-gcinv"
        steps = gc_steps(args)
    else:
        probe, prefix = "NeiSaveProbe", "wa-nei"
        reload = "control=388 renamed=empty namesake=264" if args.reproduce else (
            "control=388 renamed=264 namesake=empty")
        steps = ("owner=empty control=empty", reload)
    return jars, probe, prefix, steps, version


def check_gc_review(server):
    before = len(read(server.log))
    server.console("wawelauth names preview")
    wait(lambda: "server-equipment-review.json" in read(server.log)[before:],
         "Galacticraft equipment review", server.process, 15)
    report = json.loads((server.db.parent / "server-equipment-review.json").read_text())
    owners = [group for group in report["legacy"] if "data/GCInv_savefile.dat#wafirst" in group["files"]]
    require(len(owners) == 1 and owners[0]["status"] == "unmatched", "legacy equipment missing or claimed")
    print("Legacy Galacticraft owner listed for review")


def replay(args):
    jars, probe, prefix, steps, version = fixture(args)
    with tempfile.TemporaryDirectory(prefix=prefix + "-save-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_gtnh(root, args, probe) if args.gtnh else prepare_probe(root, args, probe, jars)
        if args.repack_control:
            repack_control(server, args.galacticraft)
        if args.wa:
            # ModularUI 2 refuses NEI 1.x. No client UI is needed on this dedicated server.
            if version and version.startswith("1."):
                ui, = (server.root / "mods").glob("modularui2-*.jar")
                ui.rename(root / ui.name)
            if not args.reproduce:
                (server.root / (prefix + "-uuid")).touch()
        legacy = None
        result = server.root / (prefix + "-result")
        for generation, (step, wanted) in enumerate(zip(("seed", "reload"), steps), 1):
            (server.root / (prefix + "-step")).write_text(step)
            result.write_text("")
            try:
                with server.running(generation):
                    found = wait(lambda: read(result), prefix + " result", server.process, 180 if args.gtnh else 10)
                    print(step, found)
                    if probe == "GcInventoryProbe" and generation == 2 and not args.reproduce:
                        check_gc_review(server)
            except Exception:
                for crash in (server.root / "crash-reports").glob("*.txt"):
                    print(read(crash)[:2200])
                print(read(server.log)[-3200:])
                raise
            require(found == wanted, "expected " + wanted + ", got " + found)
            if probe == "GcInventoryProbe" and not args.reproduce:
                log = read(server.log)
                require("Unclaimed Galacticraft inventory record wafirst" in log, "missing legacy warning")
                if generation == 2:
                    require("Keeping pending Galacticraft save" in log, "occupied login was not tested")
                    # GTNH defers map writes. Check the final file after the server has flushed and stopped.
                    legacy_gc = server.root / "wa-gcinv-legacy.dat"
                    final_gc = server.root / "world/data/GCInv_savefile.dat"
                    require(gzip.decompress(final_gc.read_bytes()) == gzip.decompress(legacy_gc.read_bytes()),
                            "expected exactly the original unclaimed Galacticraft record after restore")
                    print("Equipped items preserved and only the unclaimed record remains on disk")
            if probe == "NeiSaveProbe" and generation == 1:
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
        if probe == "GcInventoryProbe" and args.reproduce:
            disk = read(server.root / "wa-gcinv-disk")
            print("GC inventory on disk", disk)
            require("wastable" in disk and disk.count("Slot:") == 1 and "Slot:-56b" in disk,
                    "expected only GC slot zero (encoded as byte 200)")
    require(not root.exists(), "scratch world retained")
    print("Reproduced original behavior" if args.reproduce else "PASS: inventory follows UUID")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java"):
        parser.add_argument("--" + option, required=True, type=lambda p: Path(p).resolve(strict=True))
    for option in ("nei", "core", "gtnh", "galacticraft", "unimixins", "lib", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True))
    parser.add_argument("--reproduce", action="store_true", help="expect the pinned releases' original behavior")
    parser.add_argument("--wa-disabled", action="store_true", help="run with WA server module off")
    parser.add_argument("--repack-control", action="store_true", help="check that WA skips modified Galacticraft")
    args = parser.parse_args()
    if args.repack_control and not (args.galacticraft and args.wa and args.reproduce and not args.wa_disabled):
        parser.error("--repack-control requires --galacticraft with active WA and --reproduce")
    if args.gtnh:
        if args.nei or args.core or args.lib or args.galacticraft or args.unimixins:
            parser.error("--gtnh supplies all mod jars except WA and AngelLib")
        if not args.wa or not args.angel or args.wa_disabled != args.reproduce:
            parser.error("--gtnh requires WA and AngelLib. Use --wa-disabled --reproduce for the control")
    elif not args.nei or not args.core:
        parser.error("supply --nei and --core or --gtnh")
    elif len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if args.wa_disabled and not args.wa:
        parser.error("--wa-disabled requires the WA jars")
    if args.wa_disabled and not args.reproduce:
        parser.error("pair --wa-disabled with --reproduce")
    if args.galacticraft:
        if args.wa and (args.wa_disabled or args.repack_control) != args.reproduce:
            parser.error("use --wa-disabled --reproduce for the WA control")
        if args.wa and args.unimixins:
            parser.error("WA takes UniMixins from --dependencies")
        if not args.wa and not (args.unimixins and args.reproduce):
            parser.error("the stock Galacticraft control requires --unimixins and --reproduce")
    elif args.unimixins:
        parser.error("--unimixins requires --galacticraft")
    replay(args)
