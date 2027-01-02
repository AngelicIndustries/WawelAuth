"""Exercise the packaged Velocity plugin and Forge 47.4.29 backend using disposable protocol 763 clients."""
from argparse import ArgumentParser, Namespace
from contextlib import closing
from pathlib import Path
import secrets
import shutil
import sqlite3
import time

from backend_admission import provision
from forge import HOST, read, require, wait
from forge1201 import ALPHA, BETA, arguments, block, commands, fixture, join, prepare, running, status, varint
from forge1201_gui import COLORS, VERSION, LoginFixture, client, local_providers
from velocity_release import configure, prepare as prepare_proxy


def graphical(root, args, network, providers, process, log, process2, log2):
    from gui_ports import fjord_client

    args.client = fjord_client(root / "distribution", args.fjord, VERSION)
    args.api_hosts = args.accounts = args.settings = args.lan = args.collisions = args.worlds = False
    args.ncr_client = args.ncr_server = args.chat = None
    with client(root, args, network.port, providers, "velocity", process, log) as ui:
        ui.picker(0)
        ui.login("WaAlpha", 1)
        try:
            for index, (target, logfile) in enumerate(((process, log), (process2, log2))):
                if index:
                    network.console("send WaAlpha_2 second")
                ui.log, ui.server = logfile, target
                wait(lambda: ui.server_events("WaAlpha_2 joined the game") == 2, "renamed Forge client", target, 20)
                marker = "wa-arrived-" + str(index)
                commands(target, logfile, "say " + marker)
                wait(lambda: marker in read(ui.client_log), "client play", ui.runner, 15)
                time.sleep(2)
                if not index:
                    ui.x("key", "F5")
                ui.check_color("70x55+445+240", COLORS["second"][0], "renamed skin")
                ui.check_color("70x95+445+295", COLORS["second"][1], "renamed cape")
                ui.shot("renamed-" + str(index))
                ui.tab(index, ["second"])
        except Exception:
            ui.shot("failure")
            raise
        ui.disconnect("WaAlpha_2", 2)
        ui.quit()
        print("Verified packaged Forge client, renamed skin, cape and Tab")


def replay(root, args, issuer):
    issuer.expected_ip = None
    client_providers, providers = local_providers(issuer, collisions=True)
    provision(root, False)
    backend = root / "first"
    backend.mkdir()
    first = Namespace(host=HOST, port=prepare(backend, args, []))
    other = root / "second"
    other.mkdir()
    second = Namespace(host=HOST, port=prepare(other, args, []))
    network = prepare_proxy(root / "proxy", args, first, second, "MODERN")
    configure(network, providers)
    secret = network.root / "forwarding.secret"
    secret.write_text(secrets.token_hex(32))
    for server in (backend, other):
        shutil.copyfile(secret, root / "tls" / server.name / "forwarding.secret")
    toml = network.root / "velocity.toml"
    toml.write_text(read(toml).replace("[advanced]", "[advanced]\ncompression-threshold = -1\nlogin-ratelimit = 0"))
    (backend / "config/wawelauth/fallback-servers.json").unlink()
    (other / "config/wawelauth/fallback-servers.json").unlink()
    props = backend / "server.properties"
    props.write_text(read(props).replace("online-mode=true", "online-mode=false") + "enforce-secure-profile=false\n")
    (other / "server.properties").write_text(read(props).replace(f"server-port={first.port}", f"server-port={second.port}")
                                           .replace("white-list=true", "white-list=false"))

    def start(server):
        options = ("-Dwawelauth.proxyBackend=true", "-Dwawelauth.proxyAdmission=" + str(root / "tls" / server.name))
        return running(server, args.java, 1, wa=False, jvm_args=options)

    def owners():
        with closing(sqlite3.connect((network.data / "names.db").as_uri() + "?mode=ro", uri=True)) as db:
            return db.execute("SELECT profile_uuid, issuer, name FROM server_names ORDER BY name").fetchall()

    with (start(backend) as (process, log), start(other) as (process2, log2),
          network.running(1, expected_errors=("multiplayer.disconnect.not_whitelisted",))):
        require("Wawel Auth Velocity backend active" in read(log), "missing backend guard")
        marked = status(network.port, True)
        require("angellib" not in status(network.port, False), "ordinary ping received providers")
        advertised = marked["angellib"]["wawelauth"]["acceptedProviderDescriptors"]
        require([p["sessionServerUrl"] for p in advertised] == [p["sessionServerUrl"] for p in providers],
                "wrong advertised providers")
        print("Verified modern proxy discovery")

        def login(identity, route, reply=None, *, refusal=None, assigned=None):
            def negotiate(query):
                require(varint(query) == 4, "missing name negotiation")
                start = query.tell()
                varint(query)
                transaction = query.getvalue()[start:query.tell()]
                require(block(query) == b"wawelauth:assigned_names" and query.read() == b"\x01", "wrong capability")
                return b"\x02" + transaction + (b"\x01\x01" if assigned else b"\x00")

            paths = [f"/{slug}/sessionserver/session/minecraft/hasJoined" for slug in
                     (["first"] if route == "first" else ["first", "second"])]
            join(network.port, issuer, "WaAlpha", identity, route + "/sessionserver", refusal,
                 login_query=negotiate, proxy=reply, assigned=assigned, expected_paths=paths)

        def visit(identity, route, refused=False, assigned=None):
            original = "WaAlpha"
            name = assigned or original
            offset = len(read(log))

            def received(profile, stream):
                properties = {}
                for _ in range(varint(profile)):
                    key, value = block(profile), block(profile)
                    signature = block(profile) if profile.read(1) == b"\x01" else None
                    properties[key] = (value, signature)
                require(all(properties.get(b"textures", (None, None))), "lost signed property")
                require(b"wawelauth:transfer" not in properties and b"wawelauth:assigned_names" not in properties,
                        "private property visible")
                if assigned:
                    require(properties[b"wawelauth:original"][0] == original.encode(), "missing original name")
                expected = f"http://{HOST}:{issuer.server_port}/{route}/sessionserver".encode()
                require(properties.get(b"wawelauth:issuer", (None,))[0] == expected, "wrong login issuer")
                require(block(stream), "missing proxy play traffic")
                if refused:
                    wait(lambda: "not white-listed" in read(log)[offset:] or "not whitelisted" in read(log)[offset:],
                         "whitelist refusal", process, 8)
                else:
                    wait(lambda: name + " joined the game" in read(log)[offset:], "world join", process, 8)
                    require("[Backend] Admitted " + name in read(log)[offset:], "missing admission")
                    if assigned:
                        network.console("send " + name + " second")
                        wait(lambda: name + " joined the game" in read(log2), "backend transfer", process2, 10)
                        require("[Backend] Admitted " + name in read(log2), "missing second admission")
                        print("Verified backend transfer")

            login(identity, route, received, assigned=assigned)
            if not refused:
                wait(lambda: name + " left the game" in read(log)[offset:], "world leave", process)

        visit(ALPHA, "first", True)
        require(not owners(), "denied name committed")
        commands(process, log, "whitelist off")
        visit(ALPHA, "first")
        login(BETA, "second", refusal="WaAlpha_2")
        require(len(owners()) == 1, "unsupported rename committed")
        visit(BETA, "second", assigned="WaAlpha_2")
        login(BETA, "second", refusal="WaAlpha_2")
        if args.fjord:
            graphical(root, args, network, client_providers, process, log, process2, log2)
        require(owners() == [(str(ALPHA), providers[0]["sessionServerUrl"], "WaAlpha"),
                             (str(BETA), providers[1]["sessionServerUrl"], "WaAlpha_2")], "wrong proxy owners")
    require((other / "world/playerdata" / f"{BETA}.dat").is_file(), "wrong transfer UUID")
    for identity in (ALPHA, BETA):
        require((backend / "world/playerdata" / f"{identity}.dat").is_file(), "wrong save UUID")
    require(not (backend / "world/data/wawelauth-names.json").exists(), "second name directory")
    with running(backend, args.java, 2, startup_error="This world requires WA proxy admission"):
        print("Verified protected world refuses startup without proxy settings")


def main():
    parser = ArgumentParser(description=__doc__)
    for option in ("proxy-java", "proxies", "velocity-plugin"):
        parser.add_argument("--" + option, required=True, type=lambda value: Path(value).resolve(strict=True))
    for option in ("fjord", "mcharness"):
        parser.add_argument("--" + option, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--shots", type=Path)
    args = arguments(parser)
    if bool(args.fjord) != bool(args.mcharness):
        parser.error("Pass --fjord and --mcharness together for a graphical replay")
    if args.shots:
        args.shots.mkdir()
    with fixture(LoginFixture) as (root, issuer):
        try:
            replay(root, args, issuer)
        except Exception:
            for folder in ("first", "second", "proxy"):
                for log in (root / folder).glob("*.log"):
                    print(read(log)[-2600:])
            raise
    print("PASS: Velocity to Forge 1.20.1 and cleanup")


if __name__ == "__main__":
    main()
