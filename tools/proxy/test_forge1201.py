"""Stopped Forge worlds, with synthetic player, privilege and scoreboard state."""
from contextlib import closing
import gzip
import hashlib
import json
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
from uuid import UUID

TOOLS = Path(__file__).parent
FIRST = UUID("bbccee00-0123-4567-890a-bcdef1234567")
SECOND = UUID(int=2)
ISSUER = "https://issuer.test/Case/sessionserver"


def text(value):
    return len(value).to_bytes(2, "big") + value.encode("ascii")


def identity(uid):
    return b"\x0b" + text("UUID") + b"\0\0\0\x04" + uid.bytes


def scoreboard(issuer=ISSUER, held="Unclaimed"):
    def string(key, value):
        return b"\x08" + text(key) + text(value)

    def rows(key, *values):
        return b"\x09" + text(key) + b"\x0a" + len(values).to_bytes(4, "big") + b"".join(v + b"\0" for v in values)

    scores = rows("PlayerScores", string("Name", "Jack_2"), string("Name", "#fake"))
    teams = rows("Teams", b"\x09" + text("Players") + b"\x08\0\0\0\x01" + text(held))
    owners = rows("WawelAuthOwnersV1", identity(FIRST) + string("Name", "Jack_2") + string("Issuer", issuer))
    return b"\x0a\0\0\x0a" + text("data") + scores + teams + owners + b"\0\0"


def run(wa):
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        servers = [root / "first", root / "second"]
        inputs = ["--wa", wa, *(f"{s.name}={s}" for s in servers)]
        output = root / "names.db"
        owner = dict(id=str(FIRST), issuer=ISSUER, name="Jack_2", original="Jack")
        for server in servers:
            data = server / "world/data"
            data.mkdir(parents=True)
            (data.parent / "level.dat").touch()
            players = data.parent / "playerdata"
            players.mkdir()
            player = players / f"{FIRST}.dat"
            player.write_bytes(gzip.compress(b"\x0a\0\0" + identity(FIRST) + b"\0"))
            names = data / "wawelauth-names.json"
            names.write_text(json.dumps([owner]))
            board = data / "scoreboard.dat"
            board.write_bytes(scoreboard())
            (server / "ops.json").write_text(json.dumps([dict(uuid=str(FIRST), name="OldJack")]))
            path = server / "config/wawelauth/data/wawelauth.db"
            path.parent.mkdir(parents=True)
            with closing(sqlite3.connect(path)) as db, db:
                db.execute("CREATE TABLE server_names(profile_uuid, issuer, original, name)")
                db.execute("CREATE TABLE server_name_holds(name, source)")
                db.execute("CREATE TABLE user_list_provider_bindings(profile_uuid, list_type, provider_key)")
                db.execute("INSERT INTO user_list_provider_bindings VALUES (?, 'OPS', ?)", (str(FIRST), ISSUER))

        def invoke(status, *, approve=None, modern=True):
            tool = "stage.py" if approve else "plan.py"
            cmd = [sys.executable, "-B", TOOLS / tool, *inputs]
            if modern:
                cmd.append("--forge1201")
            if approve:
                cmd.extend(["--output", output, "--approve", approve])
            proc = subprocess.run(cmd, capture_output=True, timeout=30)
            assert proc.returncode == status, (proc.stderr, proc.stdout)
            if status == 1:
                assert not proc.stdout and not output.exists()
                return
            result = json.loads(proc.stdout)
            if status == 2:
                assert result["proposal"] is None and result["blockers"]
            return result, hashlib.sha256(proc.stdout).hexdigest()

        invoke(1, modern=False)
        report, approved = invoke(0)
        assert report["proposal"]["reserve"] == ["Unclaimed"]
        assert report["proposal"]["keep"][str(FIRST)]["name"] == "Jack_2"
        assert "OldJack" in str(report["servers"]["first"]["warnings"])
        names.write_text(json.dumps([owner, owner]))
        invoke(1)
        names.write_text(json.dumps([dict(owner, name="Jack")]))
        assert "Different assigned names" in str(invoke(2))
        names.write_text(json.dumps([dict(owner, issuer=ISSUER.lower())]))
        assert "Different issuers" in str(invoke(2))
        names.write_text(json.dumps([owner]))
        with closing(sqlite3.connect(path)) as db, db:
            db.execute("UPDATE user_list_provider_bindings SET provider_key=?", (ISSUER.lower(),))
        assert "access list issuer" in str(invoke(2))
        with closing(sqlite3.connect(path)) as db, db:
            db.execute("UPDATE user_list_provider_bindings SET provider_key=?", (ISSUER + "?private-value",))
        blocked, _ = invoke(2)
        assert "[redacted]" in str(blocked) and "private-value" not in str(blocked)
        with closing(sqlite3.connect(path)) as db, db:
            db.execute("UPDATE user_list_provider_bindings SET provider_key=?", (ISSUER,))
            db.execute("INSERT INTO user_list_provider_bindings VALUES (?, 'WHITELIST', ?)", (str(SECOND), ISSUER))
        assert "missing assignment" in str(invoke(2))
        with closing(sqlite3.connect(path)) as db, db:
            db.execute("DELETE FROM user_list_provider_bindings WHERE profile_uuid=?", (str(SECOND),))
            db.execute("INSERT INTO server_names VALUES (?, ?, 'Jack', 'Jack_2')", (str(FIRST), ISSUER))
        invoke(1)
        with closing(sqlite3.connect(path)) as db, db:
            db.execute("DELETE FROM server_names")
        board.write_bytes(gzip.compress(scoreboard(issuer=ISSUER.lower())))
        assert "scoreboard owner" in str(invoke(2))
        board.write_bytes(scoreboard(held="jack_2"))
        assert "Assigned name on hold" in str(invoke(2))
        board.write_bytes(scoreboard())
        marker = data / "wawelauth-velocity"
        marker.touch()
        invoke(1)
        marker.unlink()
        pending = data / "wawelauth-names-review.json"
        pending.touch()
        assert "pending" in str(invoke(2))
        pending.unlink()
        stats = data.parent / "stats"
        stats.mkdir()
        unknown = stats / f"{SECOND}.json"
        unknown.write_text("{}")
        assert "missing assignment" in str(invoke(2))
        unknown.unlink()
        previous = player.with_suffix(".dat_old")
        previous.write_bytes(gzip.compress(b"\x0a\0\0" + identity(SECOND) + b"\0"))
        assert "different UUID" in str(invoke(2))
        previous.unlink()
        invoke(1, approve=approved)  # A changed snapshot needs a fresh review, even with identical owners.
        report, approved = invoke(0)
        receipt, _ = invoke(0, approve=approved)
        assert receipt["names"] == receipt["holds"] == 1
        with closing(sqlite3.connect(output)) as db:
            assert db.execute("SELECT * FROM server_names").fetchall() == [(str(FIRST), ISSUER, "Jack", "Jack_2")]
            assert db.execute("SELECT * FROM server_name_holds").fetchall() == [("Unclaimed", "scoreboard.dat")]
        print("PASS: Forge snapshots, provider pins, saved UUIDs, scoreboard claims and staging")


if __name__ == "__main__":
    run(sys.argv[1])
