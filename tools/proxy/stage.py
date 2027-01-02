"""Stage a fresh, offline Velocity names.db from the SHA-256 of an operator-reviewed report."""
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import re
import sqlite3
import sys
import tempfile

from plan import PROXY, REVIEW_ERRORS, arguments, closed, digest, pairs, plan, report_bytes, verify_inputs


def rows(report):
    names = [(uid, owner["issuer"], owner["original"], owner["name"])
             for uid, owner in report["proposal"]["keep"].items()]
    holds = []
    prior = report["servers"].get(PROXY, {}).get("holds", {})
    for name in report["proposal"]["reserve"]:
        if name in prior:
            # Preserve the original reservation verbatim, including on repeated expansions.
            holds.append((name, prior[name]))
            continue
        sources = {server["holds"][name] for server in report["servers"].values() if name in server["holds"]}
        holds.append((name, ", ".join(sorted(sources))))
    return sorted(names), holds


def build(path, names, holds):
    # Only the two portable tables from SqliteDatabase. Velocity initializes the rest on startup.
    with closing(sqlite3.connect(path)) as db, db:
        db.execute("CREATE TABLE server_names (profile_uuid TEXT PRIMARY KEY NOT NULL, "
                   "issuer TEXT NOT NULL, original TEXT NOT NULL, name TEXT NOT NULL UNIQUE COLLATE NOCASE)")
        db.execute("CREATE TABLE server_name_holds (name TEXT PRIMARY KEY NOT NULL, source TEXT NOT NULL)")
        db.executemany("INSERT INTO server_names VALUES (?, ?, ?, ?)", names)
        db.executemany("INSERT INTO server_name_holds VALUES (?, ?)", holds)
    closed(path)
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        if (db.execute("PRAGMA integrity_check").fetchall() != [("ok",)]
                or db.execute("SELECT * FROM server_names ORDER BY profile_uuid").fetchall() != names
                or db.execute("SELECT * FROM server_name_holds ORDER BY name").fetchall() != holds):
            raise ValueError("staged database did not match the approved records")


def stage(args):
    if not re.fullmatch("[0-9a-f]{64}", args.approve):
        raise ValueError("supply the SHA-256 of the reviewed JSON report")
    parent = args.output.parent.resolve(strict=True)
    output = parent / args.output.name
    roots = list(pairs(args.servers).values())
    if getattr(args, "proxy", None):
        roots.append(args.proxy)
    if any(parent.is_relative_to(Path(root).resolve(strict=True)) for root in roots):
        raise ValueError("stage outside the source snapshots")
    if os.path.lexists(output):
        raise ValueError("output already exists")
    closed(output)
    report = plan(args)
    if report["status"] != "review":
        raise ValueError("migration blocked, regenerate and inspect the report")
    if hashlib.sha256(report_bytes(report)).hexdigest() != args.approve:
        raise ValueError("inputs or report changed, regenerate and review the plan")
    names, holds = rows(report)
    with tempfile.TemporaryDirectory(dir=parent, prefix=".wa-stage-") as temp:
        path = Path(temp) / "names.db"
        build(path, names, holds)
        path.chmod(0o600)
        checksum = digest(path)
        verify_inputs(args, report)
        closed(output)
        # Publish only a complete file. A concurrent creator must never be overwritten.
        os.link(path, output)
    return dict(plan_sha256=args.approve, database_sha256=checksum, names=len(names), holds=len(holds),
                galacticraft="--galacticraft" in report["rules"], enderStorage="--enderstorage" in report["rules"])


def main():
    cli = arguments(__doc__)
    cli.add_argument("--approve", required=True, metavar="SHA256", help="digest of the reviewed plan file")
    cli.add_argument("--output", required=True, type=Path, help="new database path in a private staging directory")
    args = cli.parse_args()
    try:
        receipt = stage(args)
    except (*REVIEW_ERRORS, sqlite3.Error) as error:
        print(f"Cannot stage migration: {error}", file=sys.stderr)
        return 1
    print(json.dumps(receipt, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
