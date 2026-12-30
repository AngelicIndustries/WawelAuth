"""Fixed test addresses. Private addresses only exist inside wireguard.sh's isolated network."""
import os
from pathlib import Path
import socket
import shutil


def namespaces():
    ids = [os.environ.get(f"WA_BACKEND_NS_{n}") for n in (2, 3)]
    if not any(ids):
        return {}
    if not all(pid and pid.isdecimal() for pid in ids) or len(set(ids)) != 2:
        raise ValueError("Expected two separate test namespaces")
    mapping = Path("/proc/self/uid_map").read_text().split()
    if (len(mapping) != 3 or mapping[0] != "0" or mapping[1] == "0" or mapping[2] != "1"
            or {name for _, name in socket.if_nameindex()} != {"lo", "wire2", "wire3", "wa-wg"}):
        raise ValueError("Run private address tests only through wireguard.sh")
    if len({os.readlink(f"/proc/{pid}/ns/net") for pid in ["self", *ids]}) != 3:
        raise ValueError("Expected distinct proxy and backend networks")
    return dict(zip(("first", "second"), ids))


NETWORKS = namespaces()
PREFIX = "10.77.0." if NETWORKS else "127.0.0."
PROXY = PREFIX + "1"
OTHER = PREFIX + "4"
BACKENDS = {"first": PREFIX + "2", "second": PREFIX + "3"}

CACHE = Path(os.environ["WA_LINK_CACHE"]) if "WA_LINK_CACHE" in os.environ else None


def stage_libraries(root, args, client, distribution):
    """Only dependencies cross into the offline run. Never reuse a game directory."""
    from forge import Server, prepare_server
    from proxy_fixture import port

    game = client.game
    server = Server(root / "warmup", args.java, port(), "disabled", distribution)
    prepare_server(args.runtime, server.root, server.port, game / "mods", "disabled", distribution)
    with server.running(1):
        shutil.copytree(server.root / "falsepattern", CACHE / "server")
    shutil.copytree(game / "falsepattern", CACHE / "client")
    shutil.copyfile(game / "packwiz.json", CACHE / "packwiz.json")
    for pattern in ("gtnhlib-*.jar", "modularui2-*.jar", "*unimixins-all*.jar"):
        jar, = (game / "mods").glob(pattern)
        shutil.copyfile(jar, CACHE / jar.name)


def seed_client(game):
    if NETWORKS:
        shutil.copytree(CACHE / "client", game / "falsepattern")
        shutil.copyfile(CACHE / "packwiz.json", game / "packwiz.json")
        for jar in CACHE.glob("*.jar"):
            shutil.copyfile(jar, game / "mods" / jar.name)
