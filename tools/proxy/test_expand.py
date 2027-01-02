"""Compare and stage additions to a stopped proxy using only synthetic directories."""
from contextlib import closing
import hashlib
import json
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
from uuid import UUID

from stage import build
from test_plan import player


def run(wa):
    with tempfile.TemporaryDirectory() as work:
        root = Path(work)
        proxy, server = root / "prior proxy", root / "incoming"
        proxy.mkdir()
        old, shared, new = [str(UUID(int=i)) for i in range(1, 4)]
        issuer = "https://issuer.test/Case/sessionserver"
        before = [(old, issuer, "First", "First"), (shared, issuer, "Jack", "Jack_2")]
        added = (new, issuer, "New", "New")
        prior = proxy / "names.db"
        config = proxy / "velocity.json"
        cfg = dict(bind="127.0.0.1", galacticraft=True, fallbackServers=[
            dict(name="First", sessionServerUrl="https://ISSUER.test/Case/sessionserver/")])
        config.write_text(json.dumps(cfg))
        build(prior, before, [("OldHold", "network"), ("Shared", "prior source")])
        players = server / "world/playerdata"
        players.mkdir(parents=True)
        (players.parent / "level.dat").touch()
        for uid in (shared, new):
            (players / (uid + ".dat")).write_bytes(player(UUID(uid)))
        incoming = server / "config/wawelauth/data/wawelauth.db"
        incoming.parent.mkdir(parents=True)
        build(incoming, [before[1], added], [("NewHold", "world"), ("Shared", "other source")])

        def change(path, sql, *args):
            with closing(sqlite3.connect(path)) as db, db:
                db.execute(sql, args)

        change(incoming, "CREATE TABLE user_list_provider_bindings(profile_uuid, list_type, provider_key)")
        output = root / "expanded.db"
        inputs = ["--wa", wa, "--proxy", proxy, f"world={server}"]

        def invoke(code=0, *, token=None, dest=output):
            command = [sys.executable, "-B", Path(__file__).with_name("stage.py" if token else "plan.py"), *inputs]
            if token:
                command.extend(["--approve", token, "--output", dest])
            snapshot = {f: f.read_bytes() for f in (prior, config, incoming)}
            result = subprocess.run(command, capture_output=True, timeout=30)
            assert all(f.read_bytes() == data for f, data in snapshot.items())
            assert result.returncode == code, (result.stderr, result.stdout)
            if code == 1:
                assert not result.stdout and not dest.exists()
                return result.stderr.decode()
            report = json.loads(result.stdout)
            if code == 2:
                assert report["proposal"] is None and report["blockers"]
            return report, hashlib.sha256(result.stdout).hexdigest()

        report, token = invoke()
        assert report["rules"] == ["--galacticraft"]
        assert report["servers"]["@proxy"]["warnings"] == []
        assert report["proposal"]["additions"] == {"owners": [new], "holds": ["NewHold"]}
        assert "outside" in invoke(1, token=token, dest=proxy / "other.db")
        config.write_text(json.dumps(dict(cfg, bind="127.0.0.2")))
        assert "changed" in invoke(1, token=token)
        config.write_text(json.dumps(cfg))
        change(prior, "INSERT INTO server_name_holds VALUES ('Later', 'new reservation')")
        assert "changed" in invoke(1, token=token)
        change(prior, "DELETE FROM server_name_holds WHERE name='Later'")
        sidecar = proxy / "names.db-wal"
        sidecar.touch()
        assert "sidecar" in invoke(1)
        sidecar.unlink()
        for column, value, conflict in (
            ("name", "F.irst", "Shared storage name"),
            ("name", "OldHold", "Assigned name on hold"),
            ("issuer", issuer.lower(), "Different issuers"),
            ("original", "Renamed", "different provider usernames"),
        ):
            uid = shared if column != "name" else new
            change(incoming, f"UPDATE server_names SET {column}=? WHERE profile_uuid=?", value, uid)
            blocked, digest = invoke(2)
            assert conflict in str(blocked["conflicts"])
            assert "blocked" in invoke(1, token=digest)
            change(incoming, f"UPDATE server_names SET {column}=? WHERE profile_uuid=?",
                   {"name": "New", "issuer": issuer, "original": "Jack"}[column], uid)
        change(prior, "CREATE TABLE unrelated(value)")
        change(prior, "INSERT INTO unrelated VALUES ('keep')")
        assert "Unexpected data" in invoke(1)
        change(prior, "DROP TABLE unrelated")
        change(prior, "ALTER TABLE server_names ADD COLUMN extra TEXT")
        assert "Unexpected proxy directory columns" in invoke(1)
        change(prior, "ALTER TABLE server_names DROP COLUMN extra")
        config.write_text(json.dumps(dict(cfg, fallbackServers=[dict(sessionServerUrl=issuer.lower())])))
        assert "No enabled proxy provider" in str(invoke()[0]["servers"]["@proxy"]["warnings"])
        config.write_text(json.dumps(cfg))
        report, token = invoke()
        receipt, _ = invoke(token=token)
        assert receipt["names"] == 3 and receipt["holds"] == 3 and receipt["galacticraft"]
        with closing(sqlite3.connect(output)) as db:
            assert db.execute("SELECT * FROM server_names ORDER BY profile_uuid").fetchall() == [*before, added]
            assert dict(db.execute("SELECT * FROM server_name_holds")) == {
                "OldHold": "network", "Shared": "prior source", "NewHold": "world"}
        # Repeating the operation reports no changes and retains hold provenance.
        prior.write_bytes(output.read_bytes())
        repeated, _ = invoke()
        assert repeated["proposal"]["additions"] == {"owners": [], "holds": []}
        print("PASS: populated proxy, storage rules, conflicts, stale approvals and repeat staging")


if __name__ == "__main__":
    run(sys.argv[1])
