"""Run with the assembled WA jar and JDK 25. All inputs are synthetic stopped snapshots."""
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


def player(uid):
    return gzip.compress(b"\x0a\0\0\x04\0\x08UUIDMost" + uid.bytes[:8] +
                         b"\x04\0\x09UUIDLeast" + uid.bytes[8:] + b"\0")


def run(wa):
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        a, b = str(UUID(int=1)), str(UUID(int=2))
        endpoint = "https://issuer.test/Case/sessionserver"
        folder = root / "world/playerdata"
        folder.mkdir(parents=True)
        (folder.parent / "level.dat").touch()
        save = folder / (a + ".dat")
        save.write_bytes(player(UUID(a)))
        (root / "ops.json").write_text(json.dumps([dict(uuid=a, name="OldJack")]))
        db = root / "config/wawelauth/data/wawelauth.db"
        db.parent.mkdir(parents=True)

        def change(sql, *args):
            with closing(sqlite3.connect(db)) as conn, conn:
                conn.execute(sql, args)

        change("CREATE TABLE server_names(profile_uuid, issuer, original, name)")
        change("CREATE TABLE server_name_holds(name, source)")
        change("CREATE TABLE user_list_provider_bindings(profile_uuid, list_type, provider_key)")
        change("INSERT INTO server_names VALUES (?, 'local', 'Jack', 'Jack_2')", a)
        change("INSERT INTO user_list_provider_bindings VALUES (?, 'JOINED_PLAYERS', 'local')", a)
        change("INSERT INTO server_name_holds VALUES ('Jack_3', 'station invite')")

        def snapshot():
            return {p: hashlib.sha256(p.read_bytes()).digest() for p in root.rglob("*") if p.is_file()}

        def check(code, mapping=True):
            before = snapshot()
            command = [sys.executable, "-B", Path(__file__).with_name("plan.py"), "--wa", wa, f"home={root}"]
            if mapping:
                command.append("--local=home=https://ISSUER.test/Case/sessionserver/")
            proc = subprocess.run(command, capture_output=True, text=True, timeout=40)
            assert before == snapshot(), "input was modified"
            assert proc.returncode == code, (proc.returncode, proc.stderr, proc.stdout)
            if code == 1:
                assert not proc.stdout and "Cannot complete" in proc.stderr, proc.stderr
                return
            report = json.loads(proc.stdout)
            assert report["status"] == ("blocked" if code else "review")
            assert (report["proposal"] is None) == (code == 2)
            return report

        assert "Unmapped issuer" in check(2, False)["conflicts"][0]
        report = check(0)
        assert report["assignments"][a]["home"]["issuer"] == endpoint
        assert report["proposal"]["reserve"] == ["Jack_3"]
        assert report["proposal"]["keep"][a]["name"] == "Jack_2"
        server = report["servers"]["home"]
        assert "Jack_2" in server["warnings"][0] and "ops.json" in server["warnings"][0]
        assert server["holds"] == {"Jack_3": "station invite"}
        pex = root / "plugins/PermissionsEx"
        pex.mkdir(parents=True)
        grants = pex / "permissions.yml"
        grants.write_text("users: {}\n")
        with_pex = check(0)
        assert any("PermissionsEx" in w for w in with_pex["servers"]["home"]["warnings"])
        assert with_pex["proposal"] == report["proposal"]
        grants.write_text("users: {}\n\n")
        assert check(0)["inputs"] != with_pex["inputs"]
        grants.unlink()
        grants.symlink_to(save)
        check(1)
        grants.unlink()
        storage = root / "world/EnderStorage"
        storage.mkdir()
        lock = storage / "lock.dat"
        lock.write_bytes(b"\x01")
        (storage / "data1.dat").write_bytes(b"inactive")
        active = storage / "data2.dat"
        key = b"35|Orphan|liquid"
        active.write_bytes(gzip.compress(b"\x0a\0\0\x0a" + len(key).to_bytes(2, "big") + key + b"\0\0"))
        assert "Orphan" in str(check(2)["servers"]["home"]["blockers"])
        change("INSERT INTO server_name_holds VALUES ('Orphan', 'EnderStorage')")
        assert check(0)["rules"] == ["--enderstorage"]
        lock.write_bytes(b"\x02")
        check(1)
        lock.write_bytes(b"\x01")
        save.write_bytes(player(UUID(b)))
        assert "different UUID" in str(check(2))
        save.write_bytes(b"truncated")
        check(1)
        save.write_bytes(player(UUID(a)))
        change("INSERT INTO user_list_provider_bindings VALUES (?, 'OPS', 'external')", a)
        assert "conflicting saved providers" in str(check(2))
        change("DELETE FROM user_list_provider_bindings WHERE list_type='OPS'")
        (folder / "Jack.baub").touch()
        assert "name-based equipment" in str(check(2))
        (folder / "Jack.baub").unlink()
        su = root / "world/serverutilities/players"
        su.mkdir(parents=True)
        (su / "jack.dat").write_bytes(gzip.compress(b"\x0a\0\0\x08\0\x04UUID\0$" + b.encode() + b"\0"))
        data = root / "world/data"
        data.mkdir()
        key = b"WawelAuthScoresV1"
        owner = b"\x08\0\x05Owner\0$" + b.encode()
        (data / "scoreboard.dat").write_bytes(gzip.compress(
            b"\x0a\0\0\x0a\0\x04data\x09" + len(key).to_bytes(2, "big") + key +
            b"\x0a\0\0\0\x01" + owner + b"\0\0\0"))
        unknown = check(2)["servers"]["home"]
        assert b in str(unknown["blockers"])
        assert unknown["evidence"][b] == ["serverutilities/players/jack.dat", "scoreboard.dat/WawelAuthScoresV1[0]"]
        (root / "whitelist.json").write_text(json.dumps([dict(uuid=b, name="Jack")]))
        assert "whitelist.json[0]" in check(2)["servers"]["home"]["evidence"][b]
        (db.parent / "server-names-review.json").write_text("{}")
        assert "pending server-names-review" in str(check(2))
        db.with_suffix(".db-wal").touch()
        check(1)
        print("PASS: immutable migration plan, stale labels, player ownership, provider bindings and incomplete inputs")


if __name__ == "__main__":
    run(sys.argv[1])
