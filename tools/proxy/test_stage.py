"""Offline staging tests. Pass the assembled WA mod jar and use JDK 25 on PATH."""
from argparse import Namespace
from contextlib import closing
import hashlib
import json
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
from unittest.mock import patch
from uuid import UUID

import stage
from test_plan import player


def run(wa):
    with tempfile.TemporaryDirectory() as work:
        root = Path(work)
        uid = UUID(int=1)
        endpoint = "https://issuer.test/Case/sessionserver"
        mapping = "--local=first=https://ISSUER.test/Case/sessionserver/"
        first, second = root / "first", root / "second"
        for server, issuer, held in ((first, "local", "station"), (second, endpoint, "storage")):
            folder = server / "world/playerdata"
            folder.mkdir(parents=True)
            (folder.parent / "level.dat").touch()
            (folder / f"{uid}.dat").write_bytes(player(uid))
            path = server / "config/wawelauth/data/wawelauth.db"
            path.parent.mkdir(parents=True)
            with closing(sqlite3.connect(path)) as db, db:
                db.execute("CREATE TABLE server_names(profile_uuid, issuer, original, name)")
                db.execute("CREATE TABLE server_name_holds(name, source)")
                db.execute("CREATE TABLE user_list_provider_bindings(profile_uuid, list_type, provider_key)")
                db.execute("CREATE TABLE unrelated(value)")
                db.execute("INSERT INTO unrelated VALUES ('excluded')")
                db.execute("INSERT INTO server_names VALUES (?, ?, 'Jack', 'Jack_2')", (str(uid), issuer))
                db.execute("INSERT INTO server_name_holds VALUES ('Unclaimed', ?)", (held,))

        cli = [sys.executable, "-B"]
        tools = Path(__file__).parent
        inputs = ["--wa", wa, f"first={first}", f"second={second}"]
        output = root / "names.db"

        def review(status):
            result = subprocess.run([*cli, tools / "plan.py", *inputs, mapping], capture_output=True, timeout=30)
            assert result.returncode == status, result.stderr
            return hashlib.sha256(result.stdout).hexdigest()

        approval = review(0)

        def attempt(error=None, *, token=approval, dest=output, local=mapping):
            command = [*cli, tools / "stage.py", *inputs, local, "--approve", token, "--output", dest]
            result = subprocess.run(command, capture_output=True, text=True, timeout=30)
            assert not list(root.glob(".wa-stage-*"))
            if error:
                assert result.returncode == 1 and error in result.stderr and not result.stdout, result.stderr
                return
            assert result.returncode == 0, result.stderr
            return json.loads(result.stdout)

        attempt("changed", token="0" * 64)
        attempt("outside", dest=second / "copy.db")
        attempt("blocked", local=mapping.replace("Case", "case"))
        level = first / "world/level.dat"
        level.write_bytes(b"same owners, different world")
        attempt("changed")
        level.write_bytes(b"")
        extra = first / "world/region.mca"
        extra.touch()
        attempt("changed")
        extra.unlink()
        sidecar = Path(str(output) + "-wal")
        sidecar.touch()
        attempt("sidecar")
        sidecar.unlink()
        pending = path.parent / "server-names-review.json"
        pending.write_text("{}")
        attempt("blocked", token=review(2))
        pending.unlink()
        assert not output.exists() and not (second / "copy.db").exists()

        args = Namespace(java="java", wa=wa, output=output, approve=approval, servers=inputs[2:],
                         local=[mapping.removeprefix("--local=")], world=[], galacticraft=False, enderstorage=False)
        build = stage.build

        def change_during_build(*values):
            build(*values)
            level.write_bytes(b"late change")

        with patch.object(stage, "build", change_during_build):
            try:
                stage.stage(args)
            except ValueError as error:
                assert "changed during review" in str(error)
            else:
                raise AssertionError("published a stale database")
        assert not output.exists() and not list(root.glob(".wa-stage-*"))
        level.write_bytes(b"")
        receipt = attempt()
        assert output.stat().st_mode & 0o777 == 0o600 and output.stat().st_nlink == 1
        assert receipt["plan_sha256"] == approval and receipt["names"] == receipt["holds"] == 1
        assert receipt["database_sha256"] == stage.digest(output)
        with closing(sqlite3.connect(output.as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
            assert set(db.execute("SELECT name FROM sqlite_master WHERE type='table'")) == {
                ("server_names",), ("server_name_holds",)}
            assert db.execute("SELECT * FROM server_names").fetchall() == [(str(uid), endpoint, "Jack", "Jack_2")]
            assert db.execute("SELECT * FROM server_name_holds").fetchall() == [("Unclaimed", "station, storage")]
        attempt("already exists")
        assert receipt["database_sha256"] == stage.digest(output) and review(0) == approval
        print("PASS: reviewed inputs, blocked plans, late changes, private publication and exact staged rows")


if __name__ == "__main__":
    run(sys.argv[1])
