"""Pass one assembled WA jar to run the offline snapshot comparison with synthetic names."""
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile


def run(wa):
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        subprocess.run(["javac", "-proc:none", "-cp", wa, "-d", root, Path(__file__).with_name("ReviewNames.java")],
                       check=True)
        local = "https://issuer.test/Case/sessionserver"
        sources = []
        snapshots = {}
        for number, rows in enumerate((
                [(1, "local", "Alice"), (2, local, "A.B"), (3, local, "Global")],
                [(1, local, "Alice"), (4, local, "AB"), (5, local, "Carol")])):
            path = root / f"closed copy {number}.db"
            db = sqlite3.connect(path)
            with db:
                db.execute("CREATE TABLE server_names(profile_uuid, issuer, original, name)")
                db.execute("CREATE TABLE server_name_holds(name, source)")
                for uid, issuer, name in rows:
                    db.execute("INSERT INTO server_names VALUES (?, ?, ?, ?)",
                               (f"00000000-0000-0000-0000-{uid:012}", issuer, name, name))
                db.execute("INSERT INTO server_name_holds VALUES ('Free', 'review')")
            db.close()
            sources.append(f"s{number}={path}")
            snapshots[path] = path.read_bytes()

        def check(code, *args):
            command = ["java", "-cp", f"{root}:{wa}", "ReviewNames", *sources, *args]
            proc = subprocess.run(command, capture_output=True, text=True)
            assert proc.returncode == code, (proc.returncode, proc.stdout, proc.stderr)
            return proc.stdout

        mapping = "--local=s0=https://ISSUER.test/Case/sessionserver/"
        assert "Unmapped issuer" in check(2)
        assert "Different issuers" in check(2, mapping.replace("Case", "case"))
        assert "2 servers, 5 UUIDs, 1 held keys, 0 conflicts" in check(0, mapping)
        combined = check(2, mapping, "--galacticraft", "--enderstorage")
        assert "Shared storage name" in combined and "Reserved storage name" in combined
        assert all(path.read_bytes() == snapshot for path, snapshot in snapshots.items())
        assert not list(root.glob("*.db-*"))
        db = sqlite3.connect(next(iter(snapshots)))
        with db:
            db.execute("INSERT INTO server_name_holds VALUES ('carol', 'review')")
            db.execute("UPDATE server_names SET name='Changed' WHERE name='Alice'")
        db.close()
        output = check(2, mapping)
        assert "Assigned name on hold" in output and "Different assigned names" in output
        print("PASS: immutable snapshots, canonical issuers, storage conflicts and holds")


if __name__ == "__main__":
    run(sys.argv[1])
