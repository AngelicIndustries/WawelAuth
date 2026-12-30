"""Exercise the assembled Velocity plugin without injecting code into the proxy."""
from argparse import ArgumentParser, Namespace
from contextlib import closing
from http.client import HTTPConnection
import json
from pathlib import Path
import shutil
import tempfile
from zipfile import ZipFile

from backend_admission import provision
from fixture_network import BACKENDS, PROXY
from forge import HOST, read, require, wait
from proxy_fixture import port, velocity


def prepare(root, args, first, second):
    with ZipFile(args.velocity_plugin) as jar:
        require(json.loads(jar.read("velocity-plugin.json"))["id"] == "wawelauth", "wrong plugin descriptor")
        forbidden = ("harness/", "net/minecraft/", "com/velocitypowered/", "cpw/", "org/spongepowered/",
                     "industries/angelic/wawelauth/wawelclient/", "industries/angelic/wawelauth/wawelserver/")
        require(not any(entry.startswith(forbidden) or entry.endswith((".der", ".bin")) for entry in jar.namelist()),
                "unexpected content in the release jar")
    network = velocity(root, args, first, second, "LEGACY", ("Wawel Auth ready with",), online=True)
    network.forwarded_textures = {}
    network.data = root / "plugins/wawelauth"
    network.data.mkdir(parents=True)
    shutil.copyfile(args.velocity_plugin, root / "plugins/wawelauth.jar")
    shutil.move(root.parent / "tls/proxy", network.data / "admission")
    return network


def configure(network, providers):
    config = {"bind": PROXY, "fallbackServers": providers}
    (network.data / "velocity.json").write_text(json.dumps(config))


def provider(issuer):
    with closing(HTTPConnection(HOST, issuer.port, timeout=15)) as http:
        http.request("GET", "/auth/")
        metadata = json.load(http.getresponse())
    key = "".join(line for line in metadata["signaturePublickey"].splitlines() if not line.startswith("-----"))
    return {"name": issuer.root.name, "sessionServerUrl": f"http://{HOST}:{issuer.port}/auth/sessionserver",
            "signaturePublicKeyBase64": key}


def replay(root, args, network, first, second, issuer, c):
    from backend_admission import check_order
    from forge import Server, client, prepare_server
    from forwarding import issue_profile, visit
    from plugin_forms import select
    from proxy_pair import check_directory, observe

    other = Server(root / "other", args.java, port(), "local", issuer.distribution)
    prepare_server(args.runtime, other.root, other.port, c.game / "mods", "local", issuer.distribution)
    with other.running(1), client(root / "viewer", args) as viewer:
        issuers = [provider(issuer), provider(other)]
        configure(network, issuers[1:])
        players = []
        with network.running(0):
            for actor, assigned, host in ((c, "Jack", issuer), (viewer, "Jack_2", other)):
                select(actor, network, "Jack")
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
            visit(actor, network, target, profile, service is issuer and target is first, join, announced=True)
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

        with network.running(1):
            for target, stage in ((first, "joined"), (second, "switched"), (first, "returned")):
                for row in players:
                    move(row, target)
                observe(players, stage, True)
                check_directory(network, players)
            disconnect_all()
        network.forwarded_textures.clear()  # Each new login receives a new timestamped texture.
        with network.running(2):
            for row in reversed(players):
                move(row, first)
            observe(players, "reconnected", True)
            disconnect_all()
        check_directory(network, players)
        check_order("", first, second, players, injected_faults=False)
        for server in (first, second):
            for _, profile, _ in players:
                require((server.root / "world/playerdata" / (profile.identity + ".dat")).is_file(), "missing save")
        print("Verified standalone Velocity login, both rosters, permissions, saves and reverse reconnect")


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
