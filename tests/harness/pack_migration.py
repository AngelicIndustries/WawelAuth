"""Check the offline name cutover against a real GTNH server world on Forge 1614."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import tempfile
from uuid import UUID

from dedicated import prepare_gtnh
from ender_storage import run_step
from forge import Server, require, terminate
from velocity_worlds import directory, enable_names, manifest

TOOLS = Path(__file__).resolve().parents[2] / "tools/proxy"
FIRST, CREW, SECOND = (str(UUID(int=i)) for i in range(1, 4))
OWNERS = {
    FIRST: dict(name="Jack", original="Jack", issuer="https://first.invalid/sessionserver"),
    SECOND: dict(name="Jack_2", original="Jack", issuer="https://second.invalid/sessionserver"),
    CREW: dict(name="Crew", original="Crew", issuer="https://first.invalid/sessionserver"),
}
RESULT = "station=Jack_2 guests=[Jack_2, Crew] second=Jack_2/388/388 first=Jack/264/264 public=global/265/265"


def review(storage):
    expected = [
        ("spacestation_901.dat/owner", "Jack_2", SECOND),
        ("spacestation_901.dat/invite", "Jack_2", SECOND),
        ("spacestation_901.dat/invite", "Crew", CREW),
    ]
    for name, uid in (("Jack", FIRST), ("Jack_2", SECOND)):
        for channel in ("item", "liquid"):
            expected.append((f"123|{name}|{channel}", name, uid))
    actual = [(r["source"].split("#")[-1], r["name"], r.get("assigned_uuid")) for r in storage]
    require(sorted(actual) == sorted(expected), "wrong pack ownership evidence: " + str(actual))


def migrate(root, args, source):
    before = manifest(source)
    inputs = ["--wa", args.wa, "--java", args.proxy_java, f"pack={source.root}"]

    def run(tool, *options):
        result = subprocess.run([sys.executable, "-B", TOOLS / tool, *options, *inputs],
                                capture_output=True, timeout=90)
        require(result.returncode == 0, (result.stderr or result.stdout).decode()[:4000])
        return result.stdout

    raw = run("plan.py")
    plan = json.loads(raw)
    require(plan["rules"] == ["--galacticraft", "--enderstorage"]
            and plan["proposal"] == dict(keep=OWNERS, reserve=[]), "wrong proposed GTNH directory")
    review(plan["servers"]["pack"]["storage"])
    staged = root / "names.db"
    receipt = json.loads(run("stage.py", "--approve", hashlib.sha256(raw).hexdigest(), "--output", staged))
    expected = {(uid, row["issuer"], row["original"], row["name"]) for uid, row in OWNERS.items()}
    require(receipt["database_sha256"] == hashlib.sha256(staged.read_bytes()).hexdigest()
            and directory(staged) == (expected, {}), "wrong staged directory")
    print("Verified station owner, invites and four private channels in the GTNH plan")
    # Both runtimes initialize the same portable tables. Reload the copy on Forge with only
    # the staged names, so an old WA database cannot hide a missing assignment.
    target = Server(root / "trial", source.java, source.port, "local")
    target.jvm_args, target.start_timeout = source.jvm_args, source.start_timeout
    shutil.copytree(source.root, target.root)
    shutil.copyfile(staged, target.db)
    run_step(target, 2, "pack-reload", RESULT)
    require(directory(target.db) == (expected, {}), "directory changed on restart")
    require(manifest(source) == before, "GTNH source changed")


def replay(args):
    with tempfile.TemporaryDirectory(prefix="wa-pack-migration-") as tmp:
        root = Path(tmp).resolve()
        server = prepare_gtnh(root, args, "EnderStorageProbe")
        enable_names(server)
        (server.root / "wa-ender-assigned").touch()
        run_step(server, 1, "pack-seed", RESULT)
        migrate(root, args, server)
    print("PASS: GTNH 2.9.3 station, private items and fluids, public channel and cleanup")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("runtime", "java", "proxy-java", "gtnh", "wa", "angel", "mcharness", "dependencies"):
        parser.add_argument("--" + name, type=lambda path: Path(path).resolve(strict=True),
                            required=name != "dependencies")
    parser.set_defaults(wa_disabled=False)
    replay(parser.parse_args())
