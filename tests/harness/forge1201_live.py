"""Loopback Microsoft > test provider > Microsoft replay. Launch the game normally with a real account."""
import argparse
from contextlib import contextmanager
import json
from pathlib import Path
import re
import time

from forge import HOST, read, require
from forge1201 import arguments, fixture, prepare, running, status
from forge1201_gui import LoginFixture, client_config, local_providers

MICROSOFT = "https://sessionserver.mojang.com"


@contextmanager
def stage(game, args, port, providers):
    # This fixture only creates a new game. Never inspect launcher profiles or replace an existing setup.
    game.mkdir()
    client_config(game, args, port, providers)
    config = game / "config/wawelauth/client-providers.json"
    original = config.read_bytes()
    try:
        yield
    finally:
        # Ephemeral HTTP provider ports must not remain trusted after the issuer exits.
        if config.is_file() and config.read_bytes() == original:
            config.unlink()


def verify(log, owners, client):
    # With stock Forge, PlayerList marks broadcasts without a valid, current signature as [Not Secure].
    before = re.search(r"\]: <([A-Za-z0-9_]{1,16})> wa-before$", log, re.MULTILINE)
    if not before:
        return False
    name = before[1]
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
    require(any(row["name"] == joined[1] and row["issuer"].startswith(f"http://{HOST}:") for row in owners),
            "missing fixture player")
    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game", type=Path, required=True, help="new, nonexistent .minecraft directory")
    parser.add_argument("--minutes", type=int, default=30)
    args = arguments(parser)
    require(not args.game.exists() and args.game.parent.is_dir(), "supply a fresh game directory")
    require(1 <= args.minutes <= 90, "invalid time limit")
    with fixture(LoginFixture) as (root, issuer):
        providers, servers = local_providers(issuer)
        servers.append({"name": "Microsoft", "sessionServerUrl": MICROSOFT})
        # The client reaches the test server on loopback and Microsoft via its public address.
        # Use vanilla's default for this fresh local world. The protocol replay tests IP forwarding.
        issuer.expected_ip = None
        port = prepare(root, args, servers, gui=True, check_ip=False)
        with (root / "server.properties").open("a") as properties:
            properties.write("enforce-secure-profile=true\n")
        with running(root, args.java, 1) as (server, log), stage(args.game, args, port, providers):
            require(status(port, False).get("enforcesSecureChat") is True, "secure chat unavailable")
            print(f"Ready at {HOST}:{port} for {args.minutes} minutes", flush=True)
            deadline = time.monotonic() + 60 * args.minutes
            owners = root / "world/data/wawelauth-names.json"
            while time.monotonic() < deadline:
                require(server.poll() is None, "server stopped early")
                text = read(log)
                if "wa-after" in text and verify(text, json.loads(owners.read_text()),
                                                  read(args.game / "logs/latest.log")):
                    print("PASS: signed launcher chat before and after provider switching", flush=True)
                    return
                time.sleep(1)
            raise TimeoutError("no complete signed chat sequence")


if __name__ == "__main__":
    main()
