"""Build disposable integration plugins from McHarness sources outside both projects."""
from contextlib import contextmanager
import json
import os
import shutil
import socket
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile

from forge import HOST, Distribution, Server, private_game, read, require, wait

VELOCITY = Distribution("Velocity", "velocity-4.2.0-30.jar", (),
                        "35a5596a5468a035d8a32c8de5ebb0dc6b8d8f0cc3ff5169d514aca762af8aa8")


def port():
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        return sock.getsockname()[1]


class Velocity(Server):
    def console(self, line):
        super().console("shutdown" if line == "stop" else line)

    @contextmanager
    def running(self, generation):
        with self.launch(generation):
            wait(lambda: 'Done (' in read(self.log), "Velocity readiness", self.process)
            for expected in (f"Listening on /{HOST}:{self.port}", *self.plugins):
                require(expected in read(self.log), "missing " + expected)
            require("ERROR]" not in read(self.log), "Velocity plugin startup error")
            print("Velocity ready")
            yield self
            require("ERROR]" not in read(self.log), "Velocity plugin error during the run")
        require(self.process.returncode == 0, "proxy shutdown")


def velocity(root, args, first, second, mode, plugins):
    server = Velocity(root, args.proxy_java, port(), "stock", VELOCITY)
    server.plugins = plugins
    server.jvm_args = ("-Xmx512m", "-XX:ActiveProcessorCount=3")
    root.mkdir()
    private_game(root, root)
    shutil.copyfile(args.proxies / VELOCITY.jar, root / VELOCITY.jar)
    VELOCITY.verify(root)
    (root / "velocity.toml").write_text(f"""config-version = "2.9"
bind = "{HOST}:{server.port}"
online-mode = false
force-key-authentication = false
player-info-forwarding-mode = "{mode}"
[servers]
first = "{HOST}:{first.port}"
second = "{HOST}:{second.port}"
try = ["first"]
[forced-hosts]
"first.invalid" = ["first"]
[advanced]
log-command-executions = false
[query]
enabled = false
""")
    return server


def install_plugin(root, args, name, classpath, descriptor, metadata):
    plugins = root / "plugins"
    plugins.mkdir(exist_ok=True)
    source = args.mcharness / "probe/server" / (name + ".java")
    sources = [source]
    if name in ("VelocityProfile", "TravertineProfile"):
        sources.append(source.with_name("FixtureRoster.java"))
    with tempfile.TemporaryDirectory(dir=root) as tmp:
        subprocess.run([args.proxy_java.with_name("javac"), "--release", "8", "-Xlint:-options", "-proc:none",
                        "-cp", os.pathsep.join(map(str, classpath)), "-d", tmp, *sources], check=True)
        with ZipFile(plugins / (name + ".jar"), "x") as jar:
            jar.writestr(descriptor, metadata)
            for path in Path(tmp).rglob("*.class"):
                jar.write(path, path.relative_to(tmp))


def velocity_plugin(root, args, name, classpath, dependencies=()):
    metadata = {"id": name.lower(), "name": name, "version": "1", "main": "harness." + name,
                "dependencies": [{"id": dep, "optional": False} for dep in dependencies]}
    install_plugin(root, args, name, classpath, "velocity-plugin.json", json.dumps(metadata))
