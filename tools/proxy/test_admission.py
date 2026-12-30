"""Check admission using the assembled mod and disposable certificates on a local Linux host."""
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import tempfile


def run(wa, jvms):
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        tool = Path(__file__).with_name("admission.py")
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            port = str(listener.getsockname()[1])

        def setup(*args, refuse=False):
            result = subprocess.run([sys.executable, "-B", tool, *args], cwd=root, capture_output=True, text=True)
            assert (result.returncode != 0) == refuse, result.stderr

        setup("init", "ca")
        setup("init", "ca", refuse=True)
        for label, address, flags in [("old", "127.0.0.1", ["--ca", "ca"]),
                                      ("new", "127.0.0.1", ["--ca", "ca"]),
                                      ("other", "127.0.0.1", ["--ephemeral"]),
                                      ("wrong-san", "127.0.0.4", ["--ca", "ca"])]:
            setup("issue", label, *flags, "--port", port, "--proxy", address, "first=127.0.0.2", "second=127.0.0.3")
            for name in ("proxy", "first", "second"):
                folder = root / label / name
                assert folder.stat().st_mode & 0o077 == 0
                assert (folder / "admission-key.der").stat().st_mode & 0o077 == 0
                assert {p.name for p in folder.glob("*key*")} == {"admission-key.der"}
        for entry in ("../other=127.0.0.2", "proxy=127.0.0.2", "first=0.0.0.0", "first=10.0.0.1"):
            setup("issue", "bad", "--ca", "ca", "--port", port, "--proxy", "127.0.0.1", entry, refuse=True)
            assert not (root / "bad").exists()

        def proxy_copy(name, line):
            folder = root / name
            shutil.copytree(root / "old/proxy", folder)
            with (folder / "peers").open("a") as out:
                out.write(line)
            shutil.copy(root / "new/proxy/peer-first.der", folder / "next.der")

        proxy_copy("overlap", "first 127.0.0.2 next.der\n")
        proxy_copy("ambiguous", "second 127.0.0.3 peer-first.der\n")
        proxy_copy("conflict", "first 127.0.0.3 next.der\n")
        shutil.copytree(root / "old/first", root / "mismatch")
        shutil.copy(root / "old/second/admission-key.der", root / "mismatch")
        subprocess.run(["javac", "-proc:none", "--release", "8", "-Xlint:-options", "-cp", wa, "-d", root,
                        tool.with_name("AdmissionCheck.java")], check=True)
        for java in jvms or ["java"]:
            subprocess.run([java, "-cp", f"{root}:{wa}", "AdmissionCheck"], cwd=root, check=True, timeout=35)


if __name__ == "__main__":
    run(Path(sys.argv[1]).resolve(), sys.argv[2:])
