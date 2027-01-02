"""Build disposable integration plugins from McHarness sources outside both projects."""
from contextlib import contextmanager
import json
import os
import shutil
import signal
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
    next_login = 0.0

    def console(self, line):
        super().console("shutdown" if line == "stop" else line)

    @contextmanager
    def running(self, generation, *, expected_errors=(), killed=False):
        self.login_offset = 0
        self.expected_refusals = 0
        with self.launch(generation):
            wait(lambda: 'Done (' in read(self.log), "Velocity readiness", self.process)
            for expected in (f"Listening on /{HOST}:{self.port}", *self.plugins):
                require(expected in read(self.log), "missing " + expected)
            require("ERROR]" not in read(self.log), "Velocity plugin startup error")
            print("Velocity ready")
            yield self
            errors = [line for line in read(self.log).splitlines() if "ERROR]" in line]
            for expected in expected_errors:
                match = next((line for line in errors if line.endswith(expected)), None)
                require(match is not None, "missing Velocity refusal " + expected)
                errors.remove(match)
            refusal = "Could not confirm your login with the proxy. Please reconnect."
            require(len(errors) <= self.expected_refusals and all(refusal in line for line in errors),
                    "Velocity plugin error during the run")
        require(self.process.returncode == (-signal.SIGKILL if killed else 0), "proxy shutdown")


def velocity(root, args, first, second, mode, plugins, *, online=False):
    server = Velocity(root, args.proxy_java, port(), "stock", VELOCITY)
    server.plugins = plugins
    server.jvm_args = ("-Xmx512m", "-XX:ActiveProcessorCount=3")
    if online:
        endpoint = f"http://{HOST}:{port()}/session/minecraft/hasJoined"
        server.jvm_args += ("-Dmojang.sessionserver=" + endpoint,)
    root.mkdir()
    private_game(root, root)
    shutil.copyfile(args.proxies / VELOCITY.jar, root / VELOCITY.jar)
    VELOCITY.verify(root)
    (root / "velocity.toml").write_text(f"""config-version = "2.9"
bind = "{HOST}:{server.port}"
online-mode = {str(online).lower()}
force-key-authentication = false
player-info-forwarding-mode = "{mode}"
[servers]
first = "{first.host}:{first.port}"
second = "{second.host}:{second.port}"
try = ["first"]
[forced-hosts]
"first.invalid" = ["first"]
[advanced]
log-command-executions = false
[query]
enabled = false
""")
    return server


def proxy_core(wa):
    """Use only the tested release's portable classes and downgrade support on the proxy."""
    core = "industries/angelic/wawelauth/wawelcore/"
    shared = {"WawelCore", "storage/sqlite/SqliteDatabase", "storage/sqlite/SqliteServerNames",
              "config/FallbackServer", "config/RegistrationPolicy", "data/UuidUtil", "data/AccountActions",
              "util/Base64Decoding", "util/HexUtil", "util/JsonUtil", "util/ProviderEndpoint", "data/ProfileProperty",
              "session/SessionProfile", "session/SessionVerifier", "session/ProxyLogins"}
    with ZipFile(wa) as source:
        for name in source.namelist():
            require(".." not in Path(name).parts, "invalid jar entry")
            # The proxy tests load exactly the SQLite driver and notices shipped in this WA jar.
            if name.startswith(("META-INF/licenses/JvmDowngrader/", "META-INF/maven/org.xerial/sqlite-jdbc/",
                                "org/sqlite/")) and not name.endswith("/"):
                yield name, source.read(name)
            if not name.endswith(".class"):
                continue
            if name.startswith(core):
                owner = name[len(core):-6].split("$", 1)[0]
                if not owner.startswith(("identity/", "ping/", "admission/")) and owner not in shared:
                    continue
            elif not name.startswith("wawelauth/xyz/wagyourtail/jvmdg/"):
                continue
            yield name, source.read(name)


def install_plugin(root, args, name, classpath, descriptor, metadata):
    plugins = root / "plugins"
    plugins.mkdir(exist_ok=True)
    source = args.mcharness / "probe/server" / (name + ".java")
    sources = [source]
    online = name in ("VelocityOnline", "TravertineOnline")
    if online:
        sources.extend(source.with_name(src + ".java") for src in ("FixtureAdmission", "OnlineSessions"))
    proxy_profile = online or name in ("VelocityProfile", "TravertineProfile")
    with tempfile.TemporaryDirectory(dir=root) as tmp:
        if proxy_profile:
            # Give javac exactly what will be in the plugin, never the full mod.
            for entry, data in proxy_core(args.wa):
                dest = Path(tmp) / entry
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(data)
            classpath = [*classpath, tmp]
            sources.append(source.with_name("FixtureRoster.java"))
        subprocess.run([args.proxy_java.with_name("javac"), "--release", "8", "-Xlint:-options", "-proc:none",
                        "-cp", os.pathsep.join(map(str, classpath)), "-d", tmp, *sources], check=True)
        with ZipFile(plugins / (name + ".jar"), "x") as jar:
            jar.writestr(descriptor, metadata)
            for path in Path(tmp).rglob("*"):
                if path.is_file():
                    jar.write(path, path.relative_to(tmp))


def velocity_plugin(root, args, name, classpath, dependencies=()):
    metadata = {"id": name.lower(), "name": name, "version": "1", "main": "harness." + name,
                "dependencies": [{"id": dep, "optional": False} for dep in dependencies]}
    install_plugin(root, args, name, classpath, "velocity-plugin.json", json.dumps(metadata))
