"""Opt-in Forge and Crucible controls for stock, disabled and local auth. All profiles, worlds, settings and game logs are disposable."""
import argparse
from contextlib import closing, contextmanager
from dataclasses import dataclass
import hashlib
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import re
import shutil
import signal
import sqlite3
import socket
import subprocess
import tempfile
from threading import Thread
import time
import uuid
from urllib.request import urlopen

from catalog import PLATFORMS
from fixture_network import BACKENDS, CACHE, NETWORKS, seed_client
from server_status import check_local_status, has_local_player_sample, status_packets

FORGE = "forge-1.7.10-10.13.4.1614-1.7.10-universal.jar"
GAME = "minecraft_server.1.7.10.jar"
HOST = "127.0.0.1"
REMINDERS = {"OFF": [], "SIGN_IN": ["sign in"], "REGISTER": ["register"]}


@dataclass(frozen=True)
class Distribution:
    name: str
    jar: str
    flags: tuple[str, ...] = ("nogui",)
    digest: str = ""
    banner: str = ""

    def verify(self, runtime):
        jar = runtime / self.jar
        require(jar.is_file(), f"missing {jar}")
        if self.digest:
            require(hashlib.sha256(jar.read_bytes()).hexdigest() == self.digest,
                    f"wrong {self.name} release, expected {self.jar}")

    def check_start(self, log, port, host=HOST):
        require(host == HOST or host in BACKENDS.values(), "external test listener")
        require(f"Starting Minecraft server on {host}:{port}\n" in log, "missing test bind evidence")
        if self.banner:
            require(self.banner in log, "unexpected " + self.name + " build")


FORGE_1614 = Distribution("Forge", FORGE)
CRUCIBLE = Distribution("Crucible", "Crucible-1.7.10-staging-945aae8-dev-286-server.jar",
                        ("nogui", "--nojline"),
                        PLATFORMS["crucible"][1],
                        "This server is running Cauldron version 1.7.10-staging-945aae80 ")
CRUCIBLE_RELEASE = "https://github.com/CrucibleMC/Crucible/releases/download/staging-945aae8/" + CRUCIBLE.jar
# Sorted SHA-256 sums of all 73 installed jars, including deferred Nashorn.
CRUCIBLE_LIBRARIES = "9c3105d4f13a7cbdf5acdb69e95c88538b1d1dc2ebcc415946f8cc9d228b8d02"
DISTRIBUTIONS = {"forge": FORGE_1614, "crucible": CRUCIBLE}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def read(path):
    return path.read_text(errors="replace") if path.is_file() else ""


def wait(check, description, process, seconds=40):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        value = check()
        if value:
            return value
        require(process.poll() is None, "process exited during " + description)
        time.sleep(0.2)
    raise TimeoutError(description)


def environment(root):
    env = {"PATH": os.environ["PATH"], "LANG": "C.UTF-8", "USER": os.environ.get("USER", "fixture")}
    for key, folder in [("HOME", "home"), ("TMPDIR", "tmp"), ("XDG_CONFIG_HOME", "config"),
                        ("XDG_CACHE_HOME", "cache"), ("XDG_DATA_HOME", "data")]:
        path = root / folder
        path.mkdir(mode=0o700, exist_ok=True)
        env[key] = str(path)
    return env


def private_game(root, game):
    config = game / "config/wawelauth"
    require(config.resolve() == config and config.is_relative_to(root), "linked game config")
    config.mkdir(parents=True, exist_ok=True)
    with (config / "local.json").open("x") as f:
        json.dump({"useOsConfigDir": False}, f)


def preflight(root, game):
    config = game / "config/wawelauth"
    local = config / "local.json"
    for path in [game, local, config / "client/accounts.db", config / "data/wawelauth.db",
                 game / "servers.dat", root / "home", root / "tmp"]:
        require(path.is_relative_to(root) and path.resolve() == path and
                (not path.exists() or path.stat().st_nlink == 1 or path.is_dir()), "unsafe fixture path")
    require(json.loads(local.read_text())["useOsConfigDir"] is False, "shared account store enabled")


def stop_group(process):
    # run.sh starts the display, launcher and game in its own process group.
    for sig in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(process.pid, sig)
        except ProcessLookupError:
            break
        time.sleep(1)
        process.poll()
    process.wait(timeout=10)


def offline_uuid(name):
    digest = hashlib.md5(("OfflinePlayer:" + name).encode(), usedforsecurity=False).digest()
    return str(uuid.UUID(bytes=digest, version=3))


def check_crucible_libraries(runtime):
    sums = hashlib.sha256()
    for jar in sorted((runtime / "libraries").rglob("*.jar"), key=lambda path: path.as_posix()):
        content = jar.read_bytes()
        name = jar.relative_to(runtime).as_posix()
        sums.update(f"{hashlib.sha256(content).hexdigest()}  {name}\n".encode())
        # Crucible reads these sidecars on every start. SHA-256 above pins the actual content.
        checksum = read(jar.with_suffix(".jar.md5")).strip().lower()
        require(checksum == hashlib.md5(content, usedforsecurity=False).hexdigest(), "bad sidecar for " + name)
    require(sums.hexdigest() == CRUCIBLE_LIBRARIES, "unexpected Crucible library set")


def bootstrap_crucible(root, java, source):
    """Acquire the pinned runtime inside the replay. Never launch or modify the source installation."""
    eula = source / "eula.txt"
    require("eula=true" in read(eula).splitlines(), "use an EULA-accepted installation")
    runtime = root / "crucible"
    runtime.mkdir()
    with urlopen(CRUCIBLE_RELEASE, timeout=60) as response, (runtime / CRUCIBLE.jar).open("xb") as target:
        shutil.copyfileobj(response, target)
    CRUCIBLE.verify(runtime)
    env = environment(runtime)
    (runtime / "server.properties").write_text(f"server-ip={HOST}\nserver-port=0\n")
    # The first launch only provisions libraries and requests a restart. No EULA file until it exits.
    command = [java, "-Xmx1024m", "-Duser.home=" + env["HOME"], "-Djava.io.tmpdir=" + env["TMPDIR"],
               "-jar", CRUCIBLE.jar, *CRUCIBLE.flags]
    setup = subprocess.run(command, cwd=runtime, env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                           stderr=subprocess.STDOUT, text=True, timeout=180)
    require(setup.returncode == 0 and "Crucible installed! A restart is required" in setup.stdout,
            "Crucible installation failed: " + setup.stdout[-480:])
    check_crucible_libraries(runtime)
    shutil.copyfile(eula, runtime / "eula.txt")
    print("Verified temporary Crucible dev-286 runtime")
    return runtime


def prepare_server(runtime, server, port, mods, mode, distribution=FORGE_1614, registration="OPEN", *,
                   copy_angel=True):
    local = mode == "local"
    require("eula=true" in read(runtime / "eula.txt").splitlines(), "use an EULA-accepted installation")
    server.mkdir()
    for filename in (distribution.jar, "eula.txt"):
        shutil.copyfile(runtime / filename, server / filename)
    distribution.verify(server)
    if distribution == FORGE_1614:
        shutil.copyfile(runtime / GAME, server / GAME)
    for jar in (runtime / "libraries").rglob("*.jar"):
        dest = server / jar.relative_to(runtime)
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(jar, dest)
        if distribution == CRUCIBLE:
            shutil.copyfile(jar.with_suffix(".jar.md5"), dest.with_suffix(".jar.md5"))
    (server / "server.properties").write_text(
        f"server-ip={HOST}\nserver-port={port}\nonline-mode={str(local).lower()}\nlevel-type=FLAT\nlevel-seed=913\n"
        "snooper-enabled=false\nview-distance=3\nspawn-protection=0\nspawn-monsters=false\n"
        "spawn-animals=false\nspawn-npcs=false\nenable-query=false\nenable-rcon=false\nmotd=WA fixture\n")
    private_game(server, server)
    if mode != "stock":
        libraries = CACHE / "server" if NETWORKS else mods.parent / "falsepattern"
        if libraries.is_dir():
            shutil.copytree(libraries, server / "falsepattern")
        target = server / "mods"
        target.mkdir()
        patterns = ["wawelauth-*.jar", "gtnhlib-*.jar", "*unimixins-all*.jar"]
        if copy_angel and any(mods.glob("angellib-*.jar")):
            patterns.append("angellib-*.jar")
        if any(mods.glob("modularui2-*.jar")):
            patterns.append("modularui2-*.jar")
        for pattern in patterns:
            jar, = mods.glob(pattern)
            shutil.copyfile(jar, target / jar.name)
        cfg = server / "config/wawelauth"
        (cfg / "server.json").write_text(json.dumps({
            "wawelAuthEnabled": local, "enableLocalAuth": local, "enablePublicPage": False,
            "enablePublicInfoApi": False, "publicBaseUrl": f"http://{HOST}:{port}/",
            "registration": {"policy": registration}, "admin": {"enabled": False},
        }))
        (cfg / "fallback-servers.json").write_text('{"fallbackServers":[]}')


class Server:
    def __init__(self, root, java, port, mode, distribution=FORGE_1614):
        self.host = HOST
        self.launch_prefix = ()
        self.distribution = distribution
        self.jvm_args = ("-Xmx1024m",)
        self.start_timeout = 100
        self.profiles = {}
        self.mode = mode
        self.expected_ping = "local" if mode == "local" else "stock"
        self.db = root / "config/wawelauth/data/wawelauth.db"
        self.root, self.java, self.port = root, java, port

    def identity(self, name):
        if self.mode != "local":
            return offline_uuid(name)
        with closing(sqlite3.connect(self.db.as_uri() + "?mode=ro", uri=True)) as db:
            rows = db.execute("select uuid from profiles where name = ?", (name,)).fetchall()
        require(len(rows) == 1, "missing or ambiguous profile " + name)
        identity = str(uuid.UUID(rows[0][0]))
        require(self.profiles.setdefault(name, identity) == identity, "profile changed for " + name)
        require(len(set(self.profiles.values())) == len(self.profiles), "profiles share one UUID")
        return identity

    @contextmanager
    def launch(self, generation):
        dist = self.distribution
        self.log = self.root / f"{dist.name.lower()}-{generation}.log"
        env = environment(self.root)
        preflight(self.root, self.root)
        cmd = [*self.launch_prefix, self.java, *self.jvm_args, "-Duser.home=" + env["HOME"], "-Djava.io.tmpdir=" + env["TMPDIR"],
               "-jar", dist.jar, *dist.flags]
        with self.log.open("w") as out:
            self.process = subprocess.Popen(cmd, cwd=self.root, env=env, start_new_session=True,
                                            stdin=subprocess.PIPE, stdout=out, stderr=subprocess.STDOUT, text=True)
        try:
            yield self
        finally:
            try:
                if self.process.poll() is None:
                    self.console("stop")
                    self.process.wait(timeout=30)
            finally:
                self.process.stdin.close()
                stop_group(self.process)

    @contextmanager
    def running(self, generation):
        dist = self.distribution
        with self.launch(generation):
            wait(lambda: 'Done (' in read(self.log), dist.name + " readiness", self.process, self.start_timeout)
            dist.check_start(read(self.log), self.port, self.host)
            if self.mode == "disabled":
                wait(lambda: "Wawel Auth's server module is off" in read(self.log), "disabled WA", self.process)
                require(not self.db.exists(), "disabled server initialized WA database")
            elif self.mode == "local":
                wait(lambda: "WawelAuth server module started." in read(self.log), "WA readiness", self.process)
                require(f"SQLite database initialized at {self.db}" in read(self.log), "wrong server database")
            self.status_checked = False
            print(f"{dist.name} {self.mode} generation {generation} ready")
            yield self
        require(self.process.returncode == 0 and "Saving worlds" in read(self.log), "unclean server shutdown")

    def console(self, line):
        self.process.stdin.write(line + "\n")
        self.process.stdin.flush()


class Client:
    def __init__(self, instance, proc, plain=False):
        self.plain = plain
        self.game = instance / "run/client-java25"
        self.queue = self.game / "harness/commands"
        self.log = self.game / "harness/log.txt"
        self.process = proc
        self.counter = 0
        wait(lambda: "staying at the main menu" in read(self.log), "client menu", proc, 240)
        self.output, = (instance / "logs").glob("run*.log")
        expected = self.game / "config/wawelauth/client/accounts.db"
        if plain:
            require(not expected.exists() and not list((self.game / "mods").glob("wawelauth-*.jar")),
                    "observer unexpectedly loaded WA")
        else:
            require(f"SQLite database initialized at {expected}" in read(self.output), "wrong client database")

    def append(self, action):
        with self.queue.open("a") as f:
            f.write(action + "\n")

    def action(self, action):
        self.counter += 1
        self.append(f"waforge {self.counter} {action}")

        reply = wait(lambda: receipt(read(self.log), self.counter), "receipt for " + action,
                     self.process, 90 if action.startswith(("open ", "proxyissuer ")) or action == "signin" else 20)
        queries = {"loginreply", "observe", "status", "pick", "saved", "markers", "equipment", "source", "team", "skin", "face", "score", "signinstate", "providerstate", "disconnect"}
        party_query = action in {"party team", "party members", "party invites", "party rows"}
        require(action.split()[0] in queries or party_query or reply == "ok", "unexpected receipt")
        return reply

    def expect(self, name, marker, identity):
        wanted = f"player {name} {identity} {marker}"

        wait(lambda: player_ready(self.action("observe"), wanted), "client " + wanted, self.process)


def receipt(log, seq):
    require(not re.search(r"^\d+ (?:failed|tick failed|unknown)", log, re.M), f"probe error at action {seq}")
    replies = re.findall(rf"^\d+ wa {seq} (.+)\n", log, re.M)
    require(len(replies) <= 1, f"duplicate receipt for action {seq}")
    return replies[0] if replies else None


def player_ready(state, wanted):
    require(state in ("absent", wanted, wanted.rsplit(" ", 1)[0] + " 0"), "wrong identity or XP: " + state)
    return state == wanted


@contextmanager
def client(root, args, observer_port=None):
    plain = observer_port is not None
    tools = root / "tools"
    scripts = tools / "scripts"
    scripts.mkdir(parents=True)
    for file in ("scratch.py", "new-instance.sh", "build-probe.sh", "run.sh"):
        shutil.copy(args.mcharness / "scripts" / file, scripts)
    # Recent McHarness launchers share the options writer with the review tools.
    options = args.mcharness / "review/game_options.py"
    if options.is_file():
        (tools / "review").mkdir()
        shutil.copy(options, tools / "review")
    check_space = args.mcharness / "scripts/check-space.sh"
    if check_space.is_file():
        shutil.copy(check_space, scripts)
    shutil.copytree(args.mcharness / "probe/src", tools / "probe/src")
    gallery = getattr(args, "gallery", False)
    if gallery:
        for source in ("WawelGalleryVerbs.java", "GalleryFixture.java"):
            shutil.copy(Path(__file__).with_name(source), tools / "probe/src/harness")
    require((tools / "probe/src/harness/WawelAuthVerbs.java").is_file(), "missing McHarness WA verbs")
    base = {"HOME": str(Path.home()), "PATH": os.environ["PATH"], "MC_HARNESS_HOME": str(root / "mc"),
            "MODPACKCI_HOME": os.environ.get("MODPACKCI_HOME", str(Path.home() / ".modpackci"))}
    scratch = scripts / "scratch.py"
    require(not plain or args.angel, "observer fixture needs --angel")
    with_angel = bool(args.angel) and getattr(args, "angel_side", "both") != "server"
    jars = [] if plain else [args.wa]
    if with_angel:
        jars.append(args.angel)
    jars.extend(getattr(args, "extra_mods", ()))
    mods = ",".join(map(str, jars))
    no_mui = getattr(args, "without_modular_ui", False)
    dependencies = "unimixins,gtnhlib" if no_mui else "unimixins,gtnhlib,modularui2"
    install = [scratch, "new", "wa-forge", "--bare", mods, "--with", dependencies]
    setup = subprocess.Popen(install, env=base, text=True, stdout=subprocess.PIPE, start_new_session=True)
    try:
        output, _ = setup.communicate(timeout=150)
        name = output.strip()
        require(setup.returncode == 0 and re.fullmatch(r"scratch-wa-forge-[0-9a-f]{16}", name), "setup failed")
    finally:
        stop_group(setup)
    instance = root / "mc/instances" / name
    try:
        game = instance / "run/client-java25"
        env = {**base, **environment(instance)}
        private_game(instance, game)
        seed_client(game)
        for marker in ("menu", "wa-fixture"):
            (game / "harness" / marker).touch()
        cfg = instance / "modpack-local.ini"
        settings = cfg.read_text().splitlines()
        indices = [i for i, line in enumerate(settings) if line.startswith("java25JvmArgs = ")]
        require(len(indices) == 1, "expected one client JVM configuration")
        # Let the probe check the actual loader state against the requested fixture.
        if not no_mui and not gallery:
            (game / "harness/wa-with-modular-ui").touch()
        settings[indices[0]] += f" -Duser.home={instance}/home -Djava.io.tmpdir={instance}/tmp"
        if getattr(args, "fixture_trust", None):
            require(args.fixture_trust == root / "client-cacerts" and args.fixture_trust.is_file(),
                    "expected a disposable UI trust store")
            settings[indices[0]] += f" -Djavax.net.ssl.trustStore={args.fixture_trust}"
        if plain:
            injector = args.observer_injector
            require(injector.is_file() and not re.search(r"[=,@\s]", str(injector)), "invalid injector path")
            require(1024 < observer_port <= 65535, "invalid observer port")
            settings[indices[0]] += (f" -Dharness.waObserverPort={observer_port}"
                                     f" -javaagent:{injector}=http://{HOST}:{observer_port}/auth/")
        cfg.write_text("\n".join(settings) + "\n")
        preflight(instance, game)
        require(not (game / "config/wawelauth/client/accounts.db").exists(), "client store not fresh")
        commands = root / "commands"
        commands.write_text("")
        with (root / "client.log").open("w") as log:
            proc = subprocess.Popen([scripts / "run.sh", name, commands], env=env, start_new_session=True,
                                    stdout=log, stderr=subprocess.STDOUT)
        try:
            actor = Client(instance, proc, plain)
            # McHarness stages local mod jars during launch.
            require(bool(list((game / "mods").glob("angellib-*.jar"))) == with_angel, "unexpected client AngelLib state")
            if no_mui:
                require(not list((game / "mods").glob("modularui2-*.jar")), "unexpected ModularUI in fixture")
            print("Observer without WA ready" if plain else "Private client ready")
            yield actor
        finally:
            try:
                if proc.poll() is None:
                    with (game / "harness/commands").open("a") as f:
                        f.write("quit\n")
                    proc.wait(timeout=80)
            finally:
                stop_group(proc)
        receipt(read(actor.log), actor.counter)
        require(proc.returncode == 0 and re.search(r"^\d+ quit$", read(actor.log), re.M), "missing client quit")
    finally:
        subprocess.run([scratch, "finish", name], env=base, check=True, timeout=45)


def check_reminders(chat, mode):
    reminders = re.findall(r"\[CHAT\] \[Wawel Auth\] Follow this server's instructions to (.+?)\.", chat)
    require(reminders == REMINDERS[mode], f"expected {mode}, observed reminders {reminders}")


def admitted(log, name):
    # Crucible sends the join announcement to players without logging it.
    pattern = rf": {re.escape(name)}\[/{re.escape(HOST)}:\d+\] logged in with entity id -?\d+ at "
    return re.search(pattern, log) is not None


def attempt(c, server, name, mode, before, award=None):
    start = len(read(server.log))
    chat = len(read(c.output))
    c.action(f"ping {server.port}")
    wait(lambda: c.action("status") != "waiting", "server ping", c.process, 12)
    if server.mode == "local" and not server.status_checked:
        check_local_status(server.port)
        server.status_checked = True
    wait(lambda: c.action("status") == server.expected_ping, "client provider discovery", c.process, 12)
    c.action(f"open {name} {mode} {server.expected_ping}")
    identity = server.identity(name)
    require(c.action("pick") == identity, "saved profile UUID differs from server for " + name)
    c.action("join")
    wait(lambda: admitted(read(server.log)[start:], name), "server admission " + name, server.process)
    c.expect(name, before, identity)
    if server.mode == "local":
        wait(lambda: has_local_player_sample(server.port, name, identity),
             "ordinary and AngelLib player samples for " + name, server.process, 12)
        print("Verified hover sample for " + name)
    if f"Unable to find team for player {identity}" in read(server.log)[start:]:
        print(f"Warning: GTNHLib reported no team for {name}")
    if award:
        server.console(f"xp {award}L {name}")
        c.expect(name, award, identity)
    c.action("leave")
    wait(lambda: name + " left the game" in read(server.log)[start:], "server logout " + name, server.process)
    require(c.action("observe") == "absent", "client still connected")
    check_reminders(read(c.output)[chat:], mode)
    print(f"Verified {name} {identity} {mode}, XP {before} -> {award or before}")


def login_screen(c, server):
    c.action(f"ping {server.port}")
    wait(lambda: c.action("status") == "local", "local provider", c.process, 12)
    c.action("signin")
    c.action("pickaction login")  # Login in the vanilla picker
    require(c.action("signinstate") == "editing", "login screen missing")
    c.append("key 1")
    require(c.action("signinstate") == "unbound", "cancel changed the binding")
    c.action("pickaction login")
    c.append("type WaAlpha")
    c.append("key 15")
    finish_login(c, server)


def registration_screen(c, server, policy):
    c.action(f"ping {server.port}")
    wait(lambda: c.action("status") == "local", "local provider", c.process, 12)
    c.action(f"registration {policy}")
    def trusted():
        path = c.game / "config/wawelauth/client/accounts.db"
        with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as db:
            return db.execute("select count(*) from providers where api_root=?",
                              (f"https://{HOST}:{server.port}/auth",)).fetchone()[0]

    if policy == "CLOSED":
        c.action("pickaction register disabled")
        require(c.action("signinstate") == "unbound", "closed registration opened")
    intent = "pickaction login" if policy == "CLOSED" else "pickaction register"
    c.action(intent)
    c.append("key 1")
    require(c.action("signinstate") == "unbound" and not trusted(), "cancelled review changed trust or binding")
    c.action(intent)
    c.append("press 1")  # Trust
    wait(lambda: trusted() == 1, "reviewed local provider", c.process)
    if policy == "CLOSED":
        wait(lambda: c.action("signinstate") == "editing", "login still available", c.process)
        c.append("key 1")
        require(c.action("signinstate") == "unbound", "cancel changed the binding")
        print("Verified closed registration with login available")
        return
    wait(lambda: c.action("signinstate") == "register", "registration screen", c.process)
    c.append("type WaAlpha")
    c.append("key 15")
    c.action("fillpassword password")
    c.append("key 15")
    c.action("fillpassword confirm")
    c.action("clearping")
    c.append("key 28")
    require(c.action("signinstate") == "error.changed", "submitted with stale server settings")
    c.action(f"ping {server.port}")
    wait(lambda: c.action("status") == "local", "refreshed local provider", c.process, 12)
    c.append("key 1")
    require(c.action("signinstate") == "unbound", "cancel changed the binding")
    c.action("pickaction register")
    require(c.action("signinstate") == "register", "could not reopen registration")
    c.append("type WaAlpha")
    c.append("key 15")
    c.action("fillpassword password")
    c.append("key 15")
    c.append("key 28")
    require(c.action("signinstate") == "error.password_mismatch", "accepted missing confirmation")
    c.action("fillpassword confirm")
    if policy == "INVITE_ONLY":
        c.append("key 15")
        c.append("key 28")
        require(c.action("signinstate") == "hint.invite_required", "missing invitation not caught locally")
        c.append("type invalid")
        c.append("key 28")
        wait(lambda: c.action("signinstate") == "rejected", "invitation rejection", c.process)
        server.console("wawelauth invite create 1")
        match = wait(lambda: re.search(r"Created invite: ([A-Za-z0-9-]+)", read(server.log)),
                     "single-use invite", server.process)
        with (c.game / "harness/wa-invite").open("x") as handle:
            handle.write(match.group(1))
        c.action("fillinvite")
    c.append("key 28")
    wait(lambda: c.action("signinstate") == "editing", "login after registration", c.process)
    server.identity("WaAlpha")
    require(not admitted(read(server.log), "WaAlpha"), "registration joined without login")
    print(f"Verified {policy} registration, cancellation, validation and return to login")
    finish_login(c, server)


def finish_login(c, server):
    c.action("fillpassword")
    c.append("key 28")
    wait(lambda: admitted(read(server.log), "WaAlpha"), "automatic join after login", server.process, 20)
    identity = server.identity("WaAlpha")
    require(c.action("saved") == identity, "wrong saved profile")
    c.expect("WaAlpha", 0, identity)
    c.action("leave")
    wait(lambda: "WaAlpha left the game" in read(server.log), "logout", server.process)
    require(sum(admitted(line, "WaAlpha") for line in read(server.log).splitlines()) == 1,
            "expected one admission after login")
    print("Verified login, binding and exactly one join without a second click")
    for expected in (2, 3):
        before = len(read(server.log))
        if expected == 2:
            c.action("promptagain")
            require(c.action("pick") == identity, "wrong profile after clearing the binding")
        else:
            c.action("join")  # Reload the saved entry and use ordinary Join Server.
        wait(lambda: admitted(read(server.log)[before:], "WaAlpha"), "rejoin", server.process, 20)
        c.expect("WaAlpha", 0, identity)
        c.action("leave")
        wait(lambda: "WaAlpha left the game" in read(server.log)[before:], "logout", server.process)
        require(sum(admitted(line, "WaAlpha") for line in read(server.log).splitlines()) == expected,
                "unexpected number of admissions")
    print("Verified row selection resumes immediately and the next join uses the saved identity")

    # Direct join probes bypass ServerListEntryNormal. Render the saved row before testing its hit box.
    start = len(read(c.log))
    c.append("resize 854 480")
    c.append("press 2")  # Multiplayer
    c.append("wait 10")
    c.append("shot saved-list")
    wait(lambda: " shot saved-list\n" in read(c.log)[start:], "render saved server", c.process, 12)
    c.append("click 341 88")  # First castle at GUI scale 2
    c.append("key 1")
    wait(lambda: " key 1 on VanillaAccountPickerScreen\n" in read(c.log)[start:],
         "open and dismiss the saved server picker", c.process, 12)
    print("Verified the Multiplayer list renders and the castle opens the account picker")


def provider_screen(c, server):
    c.action(f"ping {server.port}")
    wait(lambda: c.action("status") == "local", "local provider", c.process, 12)

    def screen(expected):
        wait(lambda: c.action("providerstate") == expected, "provider screen " + expected, c.process, 12)

    def account():
        path = c.game / "config/wawelauth/client/accounts.db"
        with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as db:
            return db.execute("select id, provider_name from accounts where profile_name='WaExample'").fetchall()

    def stored(expected=None):
        path = c.game / "config/wawelauth/client/accounts.db"
        with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as db:
            rows = db.execute("select name, api_root from providers where name like 'WaForm%'").fetchall()
        wanted = [(expected, f"http://{HOST}:{server.port}/auth")] if expected else []
        require(rows == wanted, "wrong saved provider")

    def discover():
        c.action("providerform add")
        screen("discovery")
        c.append("type WaForm")
        c.append("key 15")
        c.append(f"type http://{HOST}:{server.port}/auth")
        c.append("key 28")
        screen("review")
        c.append("key 28")
        screen("review")
        stored()

    c.action("providerform manager")
    screen("manager")
    discover()
    c.append("press 0")  # Reject
    screen("manager")
    stored()
    discover()
    c.append("press 1")  # Trust
    screen("manager WaForm")
    stored("WaForm")
    c.action("providerform account")
    (saved_id, issuer), = account()
    require(issuer == "WaForm", "account on wrong provider")
    c.action("providerform managed")
    screen("managed")
    c.append("key 1")
    screen("manager WaForm")
    c.action("providerform edit")
    screen("edit WaForm")
    c.append("type Draft")
    c.append("wait 2")
    c.append("press 3")  # Reset
    c.append("type New")
    c.append("key 28")
    screen("edit WaFormNew")
    stored("WaFormNew")
    require(account() == [(saved_id, "WaFormNew")], "rename lost the account")
    c.append("press 4")
    screen("manager WaFormNew")
    c.action("providerform edit")
    screen("edit WaFormNew")
    c.append("press 1")
    screen("confirm")
    c.append("key 1")
    screen("edit WaFormNew")
    stored("WaFormNew")
    c.append("press 1")
    c.append("press 1")
    screen("manager")
    stored()
    require(not account(), "provider removal left an orphaned account")
    c.action("providerform managed")
    screen("managed")
    c.append("press 0")
    screen("proxy")
    print("Verified provider review, rejection, trust, managed settings, proxy, reset, rename and confirmed removal")


def check_game_port(server, angel):
    """An unmatched path goes through AngelLib only when it owns this fixture's game port."""
    class Upstream(BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200)
            self.end_headers()
            self.wfile.write(self.path.encode("ascii"))

        def log_message(self, *args):
            pass

    with HTTPServer((HOST, 0), Upstream) as upstream:
        routes = server.root / "config/angellib/http-port-routes.json"
        routes.parent.mkdir(exist_ok=True)
        routes.write_text(json.dumps({"routes": [{"path": "wa-fixture", "targetPort": upstream.server_port,
                                                  "targetPathPrefix": "/mock"}]}))
        worker = Thread(target=upstream.serve_forever, args=(0.05,), daemon=True)
        worker.start()
        try:
            with closing(HTTPConnection(HOST, server.port, timeout=8)) as connection:
                connection.request("GET", "/wa-fixture/hello")
                response = connection.getresponse()
                if angel:
                    require(response.status == 200 and response.read() == b"/mock/hello", "AngelLib route unavailable")
                else:
                    require(response.status == 404, "unexpected reverse proxy on a WA-only server")
        finally:
            upstream.shutdown()
            worker.join()
            routes.write_text('{"routes":[]}')
    print("Verified AngelLib route" if angel else "Verified WA-only route handling")


def control(root, args, c, dist):
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    server = Server(root / "server", args.java, port, args.mode, dist)
    side = args.angel_side
    prepare_server(args.runtime, server.root, port, c.game / "mods", args.mode, dist,
                   args.registration_screen or "OPEN", copy_angel=side != "client")
    if args.registration_screen:
        config = server.root / "config/wawelauth/server.json"
        settings = json.loads(read(config))
        settings["publicBaseUrl"] = f"https://{HOST}:{port}"
        settings.setdefault("http", {})["useExternalCertificate"] = True
        config.write_text(json.dumps(settings))
        args.provision(server)
        (c.game / "harness/wa-https").touch()
    if side == "server":
        shutil.copyfile(args.angel, server.root / "mods" / args.angel.name)
    with server.running(1):
        if args.mode == "local":
            check_game_port(server, bool(args.angel) and side != "client")
            legacy = status_packets(server.port, False, legacy=True)
            require([value for value, _ in legacy] == ["local"], "legacy status marker missing")
            print("Verified legacy AngelLib hostname marker")
        if args.provider_screen:
            return provider_screen(c, server)
        if args.registration_screen:
            return registration_screen(c, server, args.registration_screen)
        if args.login_screen:
            return login_screen(c, server)
        attempt(c, server, "WaAlpha", "SIGN_IN", 0, 7)
        attempt(c, server, "WaBeta", "OFF", 0, 19)
    for name in ("WaAlpha", "WaBeta"):
        require((server.root / "world/playerdata" / (server.identity(name) + ".dat")).is_file(), "missing " + name)
    with server.running(2):
        attempt(c, server, "WaAlpha", "REGISTER", 7)
        attempt(c, server, "WaBeta", "SIGN_IN", 19)


def run(args, scenario=control):
    dist = getattr(args, "distribution", None) or DISTRIBUTIONS[args.server]
    if args.bootstrap_crucible:
        require(dist == CRUCIBLE, "--bootstrap-crucible requires --server crucible")
    else:
        dist.verify(args.runtime)
    sources = [args.wa, *getattr(args, "extra_mods", ())]
    if args.angel:
        sources.append(args.angel)
    for source in sources:
        require(source.is_file() and not re.search(r"[,@\s]", str(source)), "expected a simple mod jar path")
    with tempfile.TemporaryDirectory(prefix="wa-forge-test-") as temp:
        root = Path(temp).resolve()
        require(not re.search(r"[\s,]", str(root)), "use a simple temporary path")
        if args.bootstrap_crucible:
            args = argparse.Namespace(**vars(args))
            args.runtime = bootstrap_crucible(root, args.java, args.runtime)
        if scenario is control and args.registration_screen:
            from https_fixture import loopback_certificate
            args = argparse.Namespace(**vars(args))
            args.fixture_trust, args.provision = loopback_certificate(root)
        with client(root, args) as c:
            scenario(root, args, c, dist)
    require(not root.exists(), "scratch directory retained")
    print(f"PASS: {args.mode} {dist.name} control and cleanup")


def terminate(signum, frame):
    raise SystemExit(128 + signum)


def arguments(description, *, distribution=None, optional_angel=False):
    parser = argparse.ArgumentParser(description=description)
    for option in ("mcharness", "runtime", "wa", "angel", "java"):
        parser.add_argument("--" + option, required=option != "angel" or not optional_angel, type=lambda s: Path(s).resolve(strict=True))
    if distribution is None:
        parser.add_argument("--server", choices=DISTRIBUTIONS, default="forge")
        parser.add_argument("--bootstrap-crucible", action="store_true",
                            help="download dev-286 into scratch space, using only eula.txt from --runtime")
    else:
        parser.set_defaults(distribution=distribution, bootstrap_crucible=False)
    signal.signal(signal.SIGTERM, terminate)
    return parser


if __name__ == "__main__":
    parser = arguments(__doc__, optional_angel=True)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--local-auth", dest="mode", action="store_const", const="local")
    modes.add_argument("--wa-disabled", dest="mode", action="store_const", const="disabled")
    modes.add_argument("--login-screen", action="store_true", help="exercise the vanilla local sign-in screen")
    modes.add_argument("--provider-screen", action="store_true", help="exercise vanilla provider forms")
    modes.add_argument("--registration-screen", choices=("OPEN", "INVITE_ONLY", "CLOSED"),
                       help="exercise vanilla registration under this server policy")
    parser.add_argument("--without-modular-ui", action="store_true", help="omit ModularUI from the fixture")
    parser.add_argument("--angel-side", choices=("both", "client", "server"), default="both",
                        help="install --angel on one or both sides of a WA server test")
    parser.set_defaults(mode="stock")
    args = parser.parse_args()
    if args.login_screen or args.registration_screen or args.provider_screen:
        args.mode = "local"
    if args.angel_side != "both" and (not args.angel or args.mode == "stock"):
        parser.error("--angel-side needs --angel and a WA server mode")
    run(args)
