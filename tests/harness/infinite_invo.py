"""Exercise InfiniteInvo slot unlocks and name-only restores on dedicated Forge."""
import argparse
import hashlib
from pathlib import Path
import signal
import tempfile

from dedicated import prepare_probe
from forge import FORGE_1614, read, require, terminate, wait

INFINITE_INVO = "14472b0616947722d7dbe29bd82067218e4c3788b31e21822153bb2c22dde57c"


def replay(args):
    FORGE_1614.verify(args.runtime)
    require(hashlib.sha256(args.infinite_invo.read_bytes()).hexdigest() == INFINITE_INVO, "expected InfiniteInvo 1.0.52")
    expected = {
        "seed": "xp=1 item=1",
        "reload": ("xp=0 item=0 namesake=1 other=1 conflict=8 legacy=6 nbt=5" if args.reproduce else
                   "xp=1 item=1 namesake=0 other=0 conflict=4 legacy=0 nbt=5"),
        "verify": ("legacy=null conflict=null stable=8 nbt=5 death=null living=null" if args.reproduce else
                   "legacy=6 conflict=8 stable=4 nbt=5 death=3 living=3"),
    }
    with tempfile.TemporaryDirectory(prefix="wa-invo-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_probe(root, args, "InfiniteInvoProbe", [args.infinite_invo])
        (server.root / "config/infiniteinvo.cfg").write_text(
            'general {\n    B:"Hide Updates"=true\n    B:"Pay to Unlock"=true\n'
            '    I:"No. Start Unlocked"=27\n    I:"Max Invo Size"=54\n'
            '    B:"Persistent Unlocks"=true\n    I:"Unlock cost"=1\n}\n')
        result = server.root / "wa-invo-result"
        for generation, (phase, wanted) in enumerate(expected.items(), 1):
            (server.root / "wa-invo-step").write_text(phase)
            result.write_text("")
            try:
                with server.running(generation):
                    found = wait(lambda: read(result), "slot unlocks", server.process, 15)
                    print(phase, found, flush=True)
            except Exception:
                print(read(server.log)[-4200:])
                raise
            require(found == wanted, "expected " + wanted)
            if phase == "reload":
                warning = "Unclaimed name-only InfiniteInvo slot unlocks for WaLegacy"
                require(read(server.log).count(warning) == (0 if args.reproduce else 1), "unexpected legacy warning count")
            require((server.root / "world/data/SlotUnlockCache").is_file(), "missing unlock cache")
    require(not root.exists(), "scratch world retained")
    print("Reproduced name-based slot restore" if args.reproduce else "PASS: UUID slot restore and legacy preservation")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "infinite-invo", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option not in ("wa", "angel", "dependencies"))
    parser.add_argument("--reproduce", action="store_true", help="expect slot restore by name")
    parser.add_argument("--wa-disabled", action="store_true", help="run with WA server module off")
    args = parser.parse_args()
    if len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if args.wa_disabled and not args.wa:
        parser.error("supply WA jars for --wa-disabled")
    if args.reproduce != (not args.wa or args.wa_disabled):
        parser.error("use --reproduce only for stock and --wa-disabled runs")
    replay(args)
