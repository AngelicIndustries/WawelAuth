"""Exercise the assembled Velocity plugin without injecting code into the proxy."""
from argparse import ArgumentParser, Namespace
from contextlib import ExitStack, closing
import gzip
from http.client import HTTPConnection
import json
from pathlib import Path
import shutil
import struct
import tempfile
from uuid import UUID
from zipfile import ZipFile

from backend_admission import provision
from fixture_network import BACKENDS, PROXY
from forge import HOST, read, require, wait
from proxy_fixture import port, velocity
from region_owners import Tags
from server_status import replies


def prepare(root, args, first, second, mode="LEGACY"):
    with ZipFile(args.velocity_plugin) as jar:
        require(json.loads(jar.read("velocity-plugin.json"))["id"] == "wawelauth", "wrong plugin descriptor")
        forbidden = ("harness/", "net/minecraft/", "com/velocitypowered/", "cpw/", "org/spongepowered/",
                     "industries/angelic/wawelauth/wawelclient/", "industries/angelic/wawelauth/wawelserver/")
        require(not any(entry.startswith(forbidden) or entry.endswith((".der", ".bin")) for entry in jar.namelist()),
                "unexpected content in the release jar")
    network = velocity(root, args, first, second, mode, ("Wawel Auth ready with",), online=True)
    network.forwarded_textures = {}
    network.data = root / "plugins/wawelauth"
    network.data.mkdir(parents=True)
    shutil.copyfile(args.velocity_plugin, root / "plugins/wawelauth.jar")
    shutil.move(root.parent / "tls/proxy", network.data / "admission")
    return network


def configure(network, providers):
    config = {"bind": PROXY, "fallbackServers": providers}
    (network.data / "velocity.json").write_text(json.dumps(config))


def check_discovery(actor, providers):
    expected = "issuers " + ",".join(entry["sessionServerUrl"] for entry in providers)
    wait(lambda: actor.action("status issuers") == expected, "advertised proxy providers", actor.process, 12)
    print("Client discovered", len(providers), "ordered providers before login")


def last_join_stage(proxy, backend, name, destination):
    """Report only milestones from this visit. The disposable logs disappear on teardown."""
    for marker, stage in ((f"Forwarded {name} ", "Bukkit join"),
                          (f"[Backend] Admitted {name} ", "admission"),
                          (f"[Backend] Inspected {name} ", "owner inspection"),
                          (f"UUID of player {name} is ", "backend login")):
        if marker in backend:
            return stage
    if f"[server connection] {name} -> {destination} has connected" in proxy:
        return "proxy connection"
    return "no connection logged"


def provider(issuer):
    with closing(HTTPConnection(HOST, issuer.port, timeout=15)) as http:
        http.request("GET", "/auth/")
        metadata = json.load(http.getresponse())
    key = "".join(line for line in metadata["signaturePublickey"].splitlines() if not line.startswith("-----"))
    return {"name": issuer.root.name, "sessionServerUrl": f"http://{HOST}:{issuer.port}/auth/sessionserver",
            "signaturePublicKeyBase64": key}


def overlap(proxy, replacement):
    shutil.copyfile(replacement / "peer-second.der", proxy / "next-second.der")
    with (proxy / "peers").open("a") as peers:
        peers.write((replacement / "peers").read_text().replace("peer-second.der", "next-second.der"))


def retire(proxy, replacement):
    peers = proxy / "peers"
    rows = peers.read_text().splitlines(keepends=True)
    peers.write_text("".join(row for row in rows if row.split()[-1] != "peer-second.der"))
    (proxy / "peer-second.der").unlink()
    for name in ("admission.der", "admission-key.der"):
        (replacement / name).replace(proxy / name)


def check_save(playerdata, identity):
    path = playerdata / (identity + ".dat")
    tags = Tags(gzip.decompress(path.read_bytes()), {"UUIDMost", "UUIDLeast"}).root()
    owner = UUID(bytes=struct.pack(">qq", tags["UUIDMost"], tags["UUIDLeast"]))
    require(owner == UUID(identity), f"wrong saved player UUID in {path}")


def replay(root, args, network, first, second, issuer, c):
    from backend_admission import check_order, check_peers, dimension_checks
    from forge import Server, client, prepare_server
    from forwarding import issue_profile, visit
    from plugin_forms import select
    from proxy_pair import check_directory, observe

    other = Server(root / "other", args.java, port(), "local", issuer.distribution)
    prepare_server(args.runtime, other.root, other.port, c.game / "mods", "local", issuer.distribution)
    with ExitStack() as destination, other.running(1), client(root / "viewer", args) as viewer:
        destination.enter_context(second.running(1))
        if args.split_hosts:
            check_peers(first, second)
        issuers = [provider(issuer), provider(other)]
        configure(network, issuers[1:])
        players = []
        with network.running(0):
            for actor, assigned, host in ((c, "Jack", issuer), (viewer, "Jack_2", other)):
                select(actor, network, "Jack")
                check_discovery(actor, issuers[1:])
                profile = issue_profile(actor, host, "Jack", assigned=assigned)
                players.append((actor, profile, host))
                actor.append("guiscale 2")
                actor.append("resize 854 480")
            c.action("join")
            wait(lambda: c.action("disconnect") != "waiting", "issuer refusal", c.process, 20)
            require(c.action("observe") == "absent", "unconfigured issuer joined")
            require("Forwarded " not in read(first.log), "unconfigured issuer reached Bukkit")
            check_directory(network, [])
            print("Unconfigured issuer refused by the release plugin")

        (first.root / "fixture-grant").write_text(players[0][1].identity)
        configure(network, issuers)
        locations = {}

        def check_views():
            for actor, own, _ in players:
                for _, peer, service in players:
                    shared = own.name in locations and locations[own.name] is locations.get(peer.name)
                    expected = f"http://{HOST}:{service.port}/auth/sessionserver" if shared else "absent"
                    wait(lambda: actor.action("source " + peer.identity) == expected,
                         f"{own.name} provider for {peer.name} on current backend", actor.process, 12)

        def move(row, target):
            actor, profile, service = row
            join = profile.name not in locations
            start = len(read(network.log))
            offset = len(read(target.log))
            try:
                visit(actor, network, target, profile, service is issuer and target is first, join, announced=True)
            except TimeoutError as error:
                stage = last_join_stage(read(network.log)[start:], read(target.log)[offset:],
                                        profile.name, target.root.name)
                raise TimeoutError(f"{error} ({profile.name} -> {target.root.name}, last stage: {stage})") from error
            locations[profile.name] = target
            check_views()

        def disconnect_all():
            for actor, profile, _ in players:
                offset = len(read(first.log))
                actor.action("leave")
                wait(lambda: profile.name + " left the game" in read(first.log)[offset:],
                     "server logout", first.process)
                del locations[profile.name]
                check_views()

        proxy = network.data / "admission"
        replacement = root / "next/proxy"
        overlap(proxy, replacement)
        with network.running(1):
            for actor, _, _ in players:
                actor.action(f"ping {network.port}")
                check_discovery(actor, issuers)
            for target, stage in ((first, "joined"), (second, "switched"), (first, "returned")):
                for row in players:
                    move(row, target)
                observe(players, stage, True)
                check_directory(network, players)
            disconnect_all()

        def reconnect():
            network.forwarded_textures.clear()  # Each login receives a new timestamped texture.
            for row in reversed(players):
                move(row, first)

        def round_trip(stage):
            for row in players:
                move(row, second)
            observe(players, stage, True)
            for row in players:
                move(row, first)
            disconnect_all()
            check_directory(network, players)

        with network.running(2):
            reconnect()
            observe(players, "reconnected", True)
            check_order("", first, second, players, injected_faults=False)
            # Keep both players on the first backend while replacing the second.
            destination.close()
            (second.root / "admission").rename(root / "retired-second")
            (root / "next/second").rename(second.root / "admission")
            destination.enter_context(second.running(2))
            round_trip("rotated")

        retire(proxy, replacement)
        with network.running(3):
            reconnect()
            round_trip("retired")
        for _, profile, _ in players:
            require(dimension_checks(read(second.log), profile.name) == ["known", "read", "admitted"] * 2,
                    "returning owner missing after certificate rotation")
        for server in (first, second):
            for _, profile, _ in players:
                check_save(server.root / "world/playerdata", profile.identity)
        print("Verified standalone Velocity login, rosters, permissions, saves, reverse reconnect and rotation")


def smoke(args):
    with tempfile.TemporaryDirectory() as work:
        root = Path(work)
        provision(root, True)
        first, second = (Namespace(host=ip, port=port()) for ip in BACKENDS.values())
        network = prepare(root / "proxy", args, first, second)
        entry = {"name": "local", "sessionServerUrl": f"http://{HOST}:{port()}/auth/sessionserver"}
        configure(network, [entry])
        with network.running(1):
            require((network.data / "names.db").is_file(), "missing database")
            for marked in (False, True, False):
                expected = "disabled" if marked else "none"
                require(replies(network.port, marked) == [expected], "wrong Velocity status advertisement")
            print("Verified exactly one status reply and WA only for AngelLib")
        print("Verified plugin startup and shutdown")
        toml = network.root / "velocity.toml"
        template = toml.read_text()
        launch = network.jvm_args
        cases = [
            ("no providers", [], template, launch),
            ("duplicate issuer", [entry, entry], template, launch),
            ("unmapped address", [entry], template.replace(first.host, "127.0.0.4"), launch),
            ("offline proxy", [entry], template.replace("online-mode = true", "online-mode = false"), launch),
            ("no session listener", [entry], template, launch[:-1]),
        ]
        for generation, (case, providers, config, jvm) in enumerate(cases, 2):
            configure(network, providers)
            toml.write_text(config)
            network.jvm_args = jvm
            with network.launch(generation):
                wait(lambda: "Wawel Auth cannot start" in read(network.log), case, network.process, 10)
                network.process.wait(timeout=12)
            require("Wawel Auth ready" not in read(network.log), "active with invalid settings")
            print("Verified startup refusal for", case)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    for name in ("velocity-plugin", "proxies", "proxy-java"):
        parser.add_argument("--" + name, type=lambda path: Path(path).resolve(strict=True), required=True)
    smoke(parser.parse_args())
