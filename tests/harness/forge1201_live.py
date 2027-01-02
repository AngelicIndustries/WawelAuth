"""Loopback signed launcher replay or browser provider joins. Launch the game normally."""
import argparse
from contextlib import ExitStack, contextmanager
import json
from pathlib import Path
import re
from tempfile import TemporaryDirectory
import time
from uuid import uuid4

from forge import HOST, read, require
from forge1201 import arguments, check_status, fixture, prepare, running, status
from forge1201_gui import LoginFixture, browser_providers, client_config, local_providers, seed_providers

MICROSOFT = "https://sessionserver.mojang.com"


@contextmanager
def stage(game, args, port, providers):
    if args.reuse_port:
        require((game / "mods/wawelauth.jar").read_bytes() == args.wa.read_bytes(), "different client jar")
    else:
        game.mkdir()
        client_config(game, args, port, [])
    if not providers:
        # Real providers come from the player's WA registry. Never stage or inspect their account database.
        yield
        return

    # The signed launcher replay uses short-lived loopback providers and a private, instance-only store.
    config = game / "config/wawelauth"
    config.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(prefix="wa-fixture-") as temporary, ExitStack() as cleanup:
        root = Path(temporary)
        defaults = root / "default-providers"
        defaults.mkdir()
        seed_providers(defaults, providers)
        (root / "client").mkdir()
        (root / "local.json").write_text(json.dumps({"useOsConfigDir": False}))

        def unstage(link, target):
            if link.is_symlink() and link.readlink() == target:
                link.unlink()

        # Creation is exclusive. Never replace an existing local.json, registry or client directory.
        for name in ("client", "default-providers", "local.json"):
            link = config / name
            link.symlink_to(root / name, target_is_directory=name != "local.json")
            cleanup.callback(unstage, link, root / name)
        yield


def seed_owner(path, name, issuer):
    require(re.fullmatch(r"[A-Za-z0-9_]{1,16}", name) and name.lower() not in ("waalpha", "wabeta"),
            "supply a Minecraft name distinct from the test players")
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("x") as f:
        json.dump([dict(name=name, original=name, id=str(uuid4()), issuer=issuer)], f)


def verify(log, owners, client, assigned=None):
    # With stock Forge, PlayerList marks broadcasts without a valid, current signature as [Not Secure].
    before = re.search(r"\]: <([A-Za-z0-9_]{1,16})> wa-before$", log, re.MULTILINE)
    if not before:
        return False
    name = before[1]
    if assigned and name != assigned[:14] + "_2":
        return False
    after = log[before.end():]
    joined = re.search(r"\]: (WaAlpha|WaBeta) joined the game$", after, re.MULTILINE)
    if not joined:
        return False
    _, returned, messages = after[joined.end():].partition(f"]: {name} joined the game")
    if not returned or not re.search(rf"\]: <{name}> wa-after$", messages, re.MULTILINE):
        return False
    # A relaunch creates a fresh latest.log. An earlier signed login in another JVM cannot prove restoration.
    first = f"[CHAT] <{name}> wa-before"
    last = f"[CHAT] <{name}> wa-after"
    if first not in client or last not in client.split(first, 1)[1]:
        return False
    require(any(row["name"] == name and row["issuer"] == MICROSOFT for row in owners),
            "the launcher player was not verified by Microsoft")
    if assigned:
        owner = next(row for row in owners if row["name"] == name)
        require(owner["original"] == assigned and any(
            row["name"] == assigned and row["id"] != owner["id"] and row["issuer"].startswith(f"http://{HOST}:")
            for row in owners), "missing separate owners for the collision")
    require(any(row["name"] == joined[1] and row["issuer"].startswith(f"http://{HOST}:") for row in owners),
            "missing fixture player")
    return True


def visits(log, owners, servers):
    issuers = {s["sessionServerUrl"]: s["name"] for s in servers}
    players = {o["name"]: (issuers[o["issuer"]], o.get("id")) for o in owners if o["issuer"] in issuers}
    active = set()
    for event in re.finditer(r"\]: ([A-Za-z0-9_]{1,16}) (joined|left) the game$", log, re.MULTILINE):
        name, action = event.groups()
        if name not in players:
            continue
        if action == "joined":
            active.add(name)
        elif name in active:
            active.remove(name)
            yield players[name]


def verified_providers(log, owners, servers):
    return {provider for provider, _ in visits(log, owners, servers)}


def launch_stamp(game):
    # The small timestamp prefix distinguishes log rotations even when an inode is recycled.
    try:
        with (game / "logs/latest.log").open("rb") as f:
            stamp = f.read(24)
            return stamp if len(stamp) == 24 else None
    except FileNotFoundError:
        return None


class ImportRestart:
    """Check a saved Microsoft row in a fresh test instance, before and after a game restart."""
    def __init__(self):
        self.first = None
        self.start = 0

    def check(self, log, owners, client, stamp, saved):
        if not stamp or b"wawelAccountId" not in saved or b"wawelLauncher" in saved:
            return False
        if self.first and stamp == self.first[0]:
            self.start = len(log)
            return False
        message = "wa-after" if self.first else "wa-before"
        match = re.search(r"\]: <([A-Za-z0-9_]{1,16})> " + message + "$", log[self.start:], re.MULTILINE)
        if not match or f"[CHAT] <{match[1]}> {message}" not in client:
            return False
        identity = next((p["id"] for p in owners if p["name"] == match[1] and p["issuer"] == MICROSOFT), None)
        if not identity or identity.encode() not in saved:
            return False
        if not self.first:
            self.first = (stamp, identity)
            self.start = len(log)
            print("Verified signed Microsoft chat and saved account. Restart and join directly.", flush=True)
            return False
        return identity == self.first[1] and "wa-before" not in client


class RestartCheck:
    def __init__(self):
        self.launch = None
        self.start = 0
        self.original = None
        self.expected = None
        self.seen = set()
        self.before = None

    def check(self, log, owners, servers, stamp):
        if not stamp:
            return False
        if self.launch != stamp:
            self.seen.clear()
            self.launch = stamp
            self.start = len(log)
            return False
        current = list(visits(log[self.start:], owners, servers))
        if not current:
            return False
        if self.before == stamp:
            self.expected = current[-1]
            self.original = dict(current)
            return False
        if self.original is not None:
            require(current[0] == self.expected, "first rejoin did not match the last saved selection")
        for provider, identity in current:
            require(identity and (self.original is None or self.original[provider] == identity),
                    "profile changed between launches")
            if provider not in self.seen:
                print("Verified", provider, "join and disconnect", flush=True)
                self.seen.add(provider)
        if len(self.seen) < len(servers):
            return False
        if self.original is not None:
            return True
        self.before = stamp
        self.original = dict(current)
        self.expected = current[-1]
        print("Both providers verified. Restart the game and join directly with", self.expected[0], flush=True)
        return False


def browser_joins(args):
    providers, servers = browser_providers()
    with TemporaryDirectory(prefix="wa-1201-") as tmp:
        root = Path(tmp)
        port = prepare(root, args, servers, gui=True, check_ip=False, port=args.reuse_port or 0)
        with (root / "server.properties").open("a") as properties:
            properties.write("enforce-secure-profile=false\n")
        owners = root / "world/data/wawelauth-names.json"
        with running(root, args.java, 1) as (server, log), stage(args.game, args, port, []):
            check_status(port, servers)
            print(f"Ready at {HOST}:{port} for {args.minutes} minutes", flush=True)
            deadline = time.monotonic() + 60 * args.minutes
            seen = set()
            restart = RestartCheck() if args.restart else None
            while time.monotonic() < deadline:
                require(server.poll() is None, "server stopped early")
                if restart is not None:
                    records = json.loads(owners.read_text()) if owners.is_file() else []
                    if restart.check(read(log), records, servers, launch_stamp(args.game)):
                        print("PASS: both profiles verified across a game restart", flush=True)
                        return
                elif owners.is_file():
                    verified = verified_providers(read(log), json.loads(owners.read_text()), servers)
                    for provider in sorted(verified - seen):
                        print("Verified", provider, "join and disconnect", flush=True)
                    seen.update(verified)
                    if len(seen) == len(servers):
                        print("PASS: both browser providers verified", flush=True)
                        return
                time.sleep(1)
            raise TimeoutError("missing browser provider joins")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game", type=Path, required=True, help="fresh .minecraft directory unless reusing a test instance")
    parser.add_argument("--reuse-port", type=int, help="reuse the existing test instance and saved loopback port")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--import-restart", action="store_true", help="verify a saved Microsoft account and signed chat across restart")
    mode.add_argument("--assigned", help="reserve this launcher name in the disposable world before login")
    mode.add_argument("--restart", action="store_true", help="verify both browser profiles before and after a restart")
    mode.add_argument("--oauth", action="store_true", help="test Ely.by and LittleSkin with manual browser approval")
    parser.add_argument("--minutes", type=int, default=30)
    args = arguments(parser)
    if args.reuse_port is not None:
        require(1 <= args.reuse_port <= 65535 and args.game.is_dir(), "invalid test instance or saved port")
    else:
        require(not args.game.exists() and args.game.parent.is_dir(), "supply a fresh game directory")
    require(1 <= args.minutes <= 90, "invalid time limit")
    if args.oauth or args.restart:
        return browser_joins(args)
    with fixture(LoginFixture) as (root, issuer):
        providers, servers = local_providers(issuer)
        imported = ImportRestart() if args.import_restart else None
        if imported:
            servers.clear()
        servers.append({"name": "Microsoft", "sessionServerUrl": MICROSOFT})
        # The client reaches the test server on loopback and Microsoft via its public address.
        # Use vanilla's default for this fresh local world. The protocol replay tests IP forwarding.
        issuer.expected_ip = None
        port = prepare(root, args, servers, gui=True, check_ip=False, port=args.reuse_port or 0)
        owners = root / "world/data/wawelauth-names.json"
        if args.assigned:
            seed_owner(owners, args.assigned, servers[0]["sessionServerUrl"])
        with (root / "server.properties").open("a") as properties:
            properties.write("enforce-secure-profile=true\n")
        with running(root, args.java, 1) as (server, log), stage(args.game, args, port, providers):
            require(status(port, False).get("enforcesSecureChat") is True, "secure chat unavailable")
            print(f"Ready at {HOST}:{port} for {args.minutes} minutes", flush=True)
            deadline = time.monotonic() + 60 * args.minutes
            while time.monotonic() < deadline:
                require(server.poll() is None, "server stopped early")
                text = read(log)
                if imported:
                    saved = args.game / "servers.dat"
                    if owners.is_file() and saved.is_file() and imported.check(
                            text, json.loads(owners.read_text()), read(args.game / "logs/latest.log"),
                            launch_stamp(args.game), saved.read_bytes()):
                        print("PASS: saved Microsoft profile and signed chat across restart", flush=True)
                        return
                    time.sleep(1)
                    continue
                if "wa-after" in text and verify(text, json.loads(owners.read_text()),
                                                  read(args.game / "logs/latest.log"), args.assigned):
                    print("PASS: signed launcher chat before and after provider switching", flush=True)
                    return
                time.sleep(1)
            raise TimeoutError("no complete signed chat sequence")


if __name__ == "__main__":
    main()
