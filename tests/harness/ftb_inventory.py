"""Replay FTB Utilities player snapshots and named inventory templates on dedicated Forge."""
import argparse
import hashlib
from pathlib import Path
import shlex
import signal
import socket
import tempfile
import uuid
import zipfile

from dedicated import prepare_probe
from forge import FORGE_1614, HOST, read, require, terminate, wait

FTBLIB = "cde5ea6cac1df49a070eb4c59e36b08b4c06594d81d7f5d8c6242713d7a80649"
FTBU = "9784de3286db91b654c1f718dad8bf8b3e5f7940cd661aa3af688b6a98e5c5fe"


def replay(args):
    FORGE_1614.verify(args.runtime)
    jars = [args.ftblib, args.ftbu]
    for jar, pin in zip(jars, (FTBLIB, FTBU)):
        require(hashlib.sha256(jar.read_bytes()).hexdigest() == pin, "unexpected jar " + jar.name)
    reload = ("control=388 renamed=unchanged namesake=264 kit=266 stale=unchanged" if args.reproduce else
              "control=388 renamed=264 namesake=unchanged kit=266 stale=266")
    with tempfile.TemporaryDirectory(prefix="wa-ftb-inv-") as tmp, socket.socket() as guard:
        root = Path(tmp).resolve()
        # FTBU starts a legacy badge fetch. Point HTTP clients at a reserved, non-listening local port.
        guard.bind((HOST, 0))
        port = guard.getsockname()[1]
        flags = f"-Dhttp.proxyHost={HOST} -Dhttp.proxyPort={port}"
        wrapper = root / "java"
        wrapper.write_text(f'#!/bin/sh\nexec {shlex.quote(str(args.java))} {flags} "$@"\n')
        wrapper.chmod(0o700)
        server = prepare_probe(root, args, "FtbInventoryProbe", jars)
        if args.repack_control:
            # Change only the disposable archive's comment, preserving every class and the FML version.
            with zipfile.ZipFile(server.root / "mods" / args.ftbu.name, "a") as copy:
                copy.comment = b"WA repack control"
            print("Repacked FTBU, same FML version")
        server.java = wrapper
        result = server.root / "wa-ftb-result"
        folder = server.root / "local/ftbu/playerinvs"
        before = {}
        for generation, phase in enumerate(("seed", "reload"), 1):
            (server.root / "wa-ftb-step").write_text(phase)
            result.write_text("")
            try:
                with server.running(generation):
                    found = wait(lambda: read(result), "FTBU result", server.process, 10)
                    print(phase, found)
            except Exception:
                print(read(server.log)[-7500:])
                raise
            wanted = "owner=264 control=388 kit=266" if phase == "seed" else reload
            require(found == wanted, "expected " + wanted)
            if phase == "seed":
                names = ["WaFirst", "WaStable"] if args.reproduce else [str(uuid.UUID(int=i)) for i in (1, 2)]
                paths = {p.relative_to(folder).as_posix() for p in folder.rglob("*.dat") if p.stat().st_size}
                print("Snapshots", sorted(paths))
                require(paths == {name + ".dat" for name in names + ["custom/WaKit"]}, "unexpected snapshots")
                if not args.reproduce:
                    # Even a valid name-only snapshot is not proof of the current owner's identity.
                    with (folder / "WaFirst.dat").open("xb") as dest:
                        dest.write((folder / (names[1] + ".dat")).read_bytes())
                before = {p: p.read_bytes() for p in folder.rglob("*.dat")}
            else:
                require(before == {p: p.read_bytes() for p in folder.rglob("*.dat")}, "load changed a snapshot")
                if not args.reproduce:
                    require("Unclaimed name-only FTB Utilities inventory " in read(server.log), "missing legacy warning")
                    print("Legacy name-only snapshot preserved and reported")
    require(not root.exists(), "scratch world retained")
    print("Reproduced original behavior" if args.reproduce else "PASS: UUID snapshots and shared template")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "ftblib", "ftbu", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option not in ("wa", "angel", "dependencies"))
    parser.add_argument("--reproduce", action="store_true", help="expect stock name-based behavior")
    parser.add_argument("--wa-disabled", action="store_true", help="disable WA on the dedicated server")
    parser.add_argument("--repack-control", action="store_true", help="expect WA to skip a repacked FTBU jar")
    args = parser.parse_args()
    if args.repack_control and not (args.wa and args.reproduce and not args.wa_disabled):
        parser.error("--repack-control requires active WA and --reproduce")
    if len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if args.wa_disabled and not (args.wa and args.reproduce):
        parser.error("--wa-disabled requires the WA jars and --reproduce")
    replay(args)
