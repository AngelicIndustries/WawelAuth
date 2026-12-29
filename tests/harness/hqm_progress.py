"""Replay HQM team membership and quest progress across a dedicated Forge restart."""
import argparse
from contextlib import closing
from copy import copy
import hashlib
import json
from pathlib import Path
import signal
import sqlite3
import tempfile
import uuid

from catalog import pins
from dedicated import prepare_probe
from forge import FORGE_1614, read, require, terminate, wait

HQM = pins("HQM_NAMES")
OWNER = "owner+quest+reward+book"
MEMBER = "member+quest"


def verify_directory(db, phase):
    with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as connection:
        rows = list(connection.execute("SELECT profile_uuid, issuer, original, name FROM server_names ORDER BY profile_uuid"))
        if phase == "transfer":
            holds = list(connection.execute("SELECT name FROM server_name_holds ORDER BY name"))
            require(holds == [("WaHeld",), ("WaRoster",)], f"unexpected unresolved names {holds}")
    if phase == "pending":
        require(not rows, f"unapproved HQM assignments {rows}")
        return
    upstream = "WaRenamed" if phase == "reload" else "WaFirst"
    expected = [(str(uuid.UUID(int=1)), "local", upstream, "WaFirst"),
                (str(uuid.UUID(int=2)), "local", "WaStable", "WaStable"),
                (str(uuid.UUID(int=3)), "https://second.invalid", "WaFirst", "WaFirst_2")]
    require(rows == expected, f"unexpected HQM fixture assignments {rows}")
    print("Assignments", [(issuer, original, name) for _, issuer, original, name in rows])


def approve_import(db, review):
    plan = json.loads(review.read_text())
    require(not plan["approved"] and not plan["players"], "expected unapproved name-only review")
    names = plan["legacyNames"]
    require(sorted(row["name"] for row in names) == ["WaFirst", "WaHeld", "WaRoster", "WaStable"],
            f"unexpected legacy roster {names}")
    require(all(row["source"] and not row["uuid"] and not row["provider"] and not row["original"] for row in names),
            "legacy roster must not assume ownership")
    # Simulate an operator identifying two owners in the disposable local profile store.
    ids = {"WaFirst": 1, "WaStable": 2}
    with closing(sqlite3.connect(db.as_uri() + "?mode=rw", uri=True)) as connection, connection:
        for row in names:
            name = row["name"]
            if name not in ids:
                continue
            profile = str(uuid.UUID(int=ids[name]))
            user = str(uuid.UUID(int=100 + ids[name]))
            connection.execute("INSERT INTO users(uuid, username, password_hash, password_salt, created_at) "
                               "VALUES (?, ?, '', '', 0)", (user, name))
            connection.execute("INSERT INTO profiles(uuid, name, owner_uuid, created_at) VALUES (?, ?, ?, 0)",
                               (profile, name, user))
            row.update(uuid=profile, provider="local", original=name)
    plan["approved"] = True
    review.write_text(json.dumps(plan))


def prepare(root, args):
    root.mkdir(exist_ok=True)
    server = prepare_probe(root, args, "HqmProgressProbe", [args.hqm])
    if args.wa:
        config = server.root / "config/wawelauth/server.json"
        config.write_text(json.dumps({**json.loads(config.read_text()), "uniquePlayerNames": not args.reproduce}))
        if not args.reproduce:
            (server.root / "wa-hqm-assigned").touch()
    return server


def run_step(server, generation, phase, expected):
    (server.root / "wa-hqm-step").write_text(phase)
    result = server.root / "wa-hqm-result"
    result.write_text("")
    try:
        with server.running(generation):
            found = wait(lambda: read(result), "HQM progress", server.process, 10)
            print(phase, found)
    except Exception:
        print(read(server.log)[-4800:])
        raise
    require(found == expected, "expected " + expected)
    if (server.root / "wa-hqm-assigned").exists():
        verify_directory(server.db, phase)


def replay(args):
    FORGE_1614.verify(args.runtime)
    version = HQM.get(hashlib.sha256(args.hqm.read_bytes()).hexdigest())
    require(version, "expected a pinned HQM build")
    print("HQM", version)
    with tempfile.TemporaryDirectory(prefix="wa-hqm-progress-") as tmp:
        root = Path(tmp).resolve()
        seed_args = copy(args)
        if args.unassigned:
            seed_args.wa = None
        server = prepare(root, seed_args)
        run_step(server, 1, "legacy" if args.unassigned else "seed",
                 f"owner={OWNER} member={MEMBER}" + (" namesake=fresh" if args.assigned else ""))
        save = server.root / "wa-hqm-world/HardcoreQuesting/players.dat"
        require(save.is_file() and save.stat().st_size > 0, "missing HQM progress file")
        if args.unassigned:
            # Simulate an isolated pre-WA HQM import with no playerdata, cache or server name directory.
            saved = save.read_bytes()
            server = prepare(root / "import", args)
            world = server.root / "world"
            require(not world.exists() and not server.db.exists(), "expected fresh WA world and database")
            imported = world / "HardcoreQuesting/players.dat"
            imported.parent.mkdir(parents=True)
            imported.write_bytes(saved)
            print("HQM-only import into fresh world", len(saved), "bytes")
            review = server.db.parent / "server-names-review.json"
            run_step(server, 2, "pending", "migration pending")
            require(imported.read_bytes() == saved, "HQM import changed during review")
            approve_import(server.db, review)
            for generation in (3, 4):
                run_step(server, generation, "transfer",
                         f"namesake=fresh member={MEMBER} returning={OWNER} held=WaHeld_2")
                require(not review.exists(), "completed review not archived or reopened")
                require(imported.read_bytes() == saved, "HQM import changed during load")
        else:
            renamed, namesake = ("fresh", OWNER) if args.reproduce else (OWNER, "fresh")
            run_step(server, 2, "reload", f"namesake={namesake} member={MEMBER} renamed={renamed}")
    require(not root.exists(), "scratch world retained")
    if args.unassigned:
        print("PASS: HQM-only import pauses joins, restores reviewed owners and reserves unresolved names")
    elif args.assigned:
        print("PASS: stable server names preserve HQM progress")
    else:
        print("Reproduced original behavior")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("mcharness", "runtime", "java", "hqm", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True),
                            required=option not in ("wa", "angel", "dependencies"))
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--reproduce", action="store_true", help="use raw profile names and expect stock behavior")
    mode.add_argument("--assigned", action="store_true", help="reserve names through the WA directory")
    mode.add_argument("--unassigned", action="store_true", help="import only stock players.dat into a fresh WA world")
    parser.set_defaults(wa_disabled=False)
    args = parser.parse_args()
    if len({bool(args.wa), bool(args.angel), bool(args.dependencies)}) > 1:
        parser.error("supply --wa, --angel and --dependencies together")
    if not args.reproduce and not args.wa:
        parser.error("--assigned and --unassigned require the WA jars")
    replay(args)
