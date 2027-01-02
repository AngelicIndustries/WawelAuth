"""Exercise packaged Velocity and Forge 47.4.29 with protocol clients or a pair of modded games."""
from argparse import ArgumentParser, Namespace
from contextlib import ExitStack, closing
from pathlib import Path
import secrets
import shutil
import sqlite3
import time

from backend_admission import check_peers, provision
from fixture_network import BACKENDS, NETWORKS, PROXY
from forge import Distribution, HOST, read, require, wait
from forge1201 import ALPHA, BETA, arguments, block, commands, fixture, join, prepare, running, status, varint
from forge1201_gui import COLORS, VERSION, LoginFixture, check_chat, check_collision_views, client, local_providers
from velocity_release import configure, prepare as prepare_proxy


def pack_jars(parser, args):
    if bool(args.forge_mods) != bool(args.ambassador) or (args.pcf and not args.ambassador):
        parser.error("Use --forge-mods with --ambassador. Add --pcf for modded command arguments.")
    if not args.forge_mods:
        return []
    jars = sorted(args.forge_mods.glob("*.jar"))
    if not args.fjord or not jars:
        parser.error("Use a nonempty directory of extra Forge jars with --fjord and --mcharness")
    for jar in jars:
        if (not jar.is_file() or jar.resolve() in (args.wa, args.ambassador, args.pcf)
                or any(mod in jar.name.lower() for mod in ("wawelauth", "proxy-compatible-forge", "ambassador"))):
            parser.error(f"Keep WA, Ambassador and PCF separate from extra pack jars. Check {jar.name}")
    Distribution("Ambassador 1.4.5", args.ambassador.name,
                 digest="7c57a649c3948672cbef35a3baa8f73b046ac509ea8ffa6ee3008890d36f2c17").verify(args.ambassador.parent)
    if args.pcf:
        Distribution("Proxy Compatible Forge 1.3.1", args.pcf.name,
                     digest="ea541aff6276970d98506965c8e71bd4ad7329452f631b2f45eb08edea425271").verify(args.pcf.parent)
    return jars


def switch_backend(network, ui):
    network.console("send WaAlpha_2 second")
    if not ui.args.ambassador:
        return
    # Without Client Reset Packet, Ambassador remembers the destination for a normal rejoin.
    wait(lambda: "Please reconnect" in read(network.log), "Ambassador reconnect", ui.runner, 10)
    time.sleep(1)
    ui.shot("reconnect")
    ui.click(480, 330)
    time.sleep(2)
    ui.click(480, 100)
    ui.join_selected()


def graphical(root, args, network, providers, process, log, process2, log2):
    from gui_ports import fjord_client

    args.client = fjord_client(root / "distribution", args.fjord, VERSION)
    args.api_hosts = args.accounts = args.settings = args.lan = args.worlds = False
    args.collisions = bool(args.pack_jars)
    args.ncr_client = args.ncr_server = args.chat = None
    count = 1 if args.pack_jars else 2
    with ExitStack() as clients:
        if args.pack_jars:
            first = clients.enter_context(client(root, args, network.port, providers, "first", process, log))
            first.picker(0)
            first.login("WaAlpha", 0)
            first.joined(0, "WaAlpha", 1, "first")
        ui = clients.enter_context(client(root, args, network.port, providers, "second", process, log))
        ui.picker(0)
        ui.login("WaAlpha", 1)
        try:
            for index, (target, logfile) in enumerate(((process, log), (process2, log2))):
                if index:
                    switch_backend(network, ui)
                ui.log, ui.server = logfile, target
                wait(lambda: ui.server_events("WaAlpha_2 joined the game") == count, "renamed Forge client", target, 30)
                marker = "wa-arrived-" + str(index)
                commands(target, logfile, "say " + marker)
                wait(lambda: marker in read(ui.client_log), "client play", ui.runner, 15)
                if args.pack_jars:
                    ui.joined(index, "WaAlpha_2", count, "second")
                    if not index:
                        check_collision_views([(first, "WaAlpha", "first"), (ui, "WaAlpha_2", "second")], process)
                    else:
                        first.tab(index, ["first"])
                        ui.tab(index, ["second"])
                        check_chat([(ui, "WaAlpha_2", "transfer")])
                    for viewer in (first, ui):
                        require("Unsupported command argument" not in read(viewer.client_log),
                                "Ambassador rejected command arguments")
                    continue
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
        ui.disconnect("WaAlpha_2", count)
        ui.quit()
        if args.pack_jars:
            first.disconnect("WaAlpha", 1)
            first.quit()
        print("Verified packaged Forge client, renamed skin, cape and Tab")


def replay(root, args, issuer):
    issuer.expected_ip = None
    client_providers, providers = local_providers(issuer, collisions=True)
    provision(root, args.split_hosts)

    def destination(name):
        folder = root / name
        folder.mkdir()
        host = BACKENDS[name] if args.split_hosts else HOST
        port = prepare(folder, args, [], gui=bool(args.pack_jars))
        for jar in args.pack_jars:
            shutil.copyfile(jar, folder / "mods" / jar.name)
        if args.pcf:
            shutil.copyfile(args.pcf, folder / "mods" / args.pcf.name)
            (folder / "config/proxy-compatible-forge.toml").write_text(
                "[forwarding]\nenabled = false\n[crossStitch]\nenabled = true\n")
        (folder / "config/wawelauth/fallback-servers.json").unlink()
        props = folder / "server.properties"
        text = read(props).replace(f"server-ip={HOST}", f"server-ip={host}").replace("online-mode=true", "online-mode=false")
        if name == "second":
            text = text.replace("white-list=true", "white-list=false")
        props.write_text(text + "enforce-secure-profile=false\n")
        prefix = ("nsenter", "--net", "--target", NETWORKS[name]) if NETWORKS else ()
        return Namespace(root=folder, host=host, port=port, prefix=prefix)

    first, second = destination("first"), destination("second")
    backend, other = first.root, second.root
    network = prepare_proxy(root / "proxy", args, first, second, "MODERN")
    if args.ambassador:
        shutil.copyfile(args.ambassador, network.root / "plugins/ambassador.jar")
        network.plugins += ("Loaded plugin ambassador",)
    configure(network, providers)
    secret = network.root / "forwarding.secret"
    secret.write_text(secrets.token_hex(32))
    for server in (backend, other):
        shutil.copyfile(secret, root / "tls" / server.name / "forwarding.secret")
    toml = network.root / "velocity.toml"
    toml.write_text(read(toml).replace("[advanced]", "[advanced]\ncompression-threshold = -1\nlogin-ratelimit = 0"))

    def start(server):
        options = ("-Dwawelauth.proxyBackend=true", "-Dwawelauth.proxyAdmission=" + str(root / "tls" / server.root.name),
                   "-Dwawelauth.proxyAddress=" + PROXY)
        return running(server.root, args.java, 1, wa=False, jvm_args=options, launch_prefix=server.prefix)

    def owners():
        with closing(sqlite3.connect((network.data / "names.db").as_uri() + "?mode=ro", uri=True)) as db:
            return db.execute("SELECT profile_uuid, issuer, name FROM server_names ORDER BY name").fetchall()

    refusals = () if args.pack_jars else ("multiplayer.disconnect.not_whitelisted",)
    with (start(first) as (process, log), start(second) as (process2, log2),
          network.running(1, expected_errors=refusals)):
        require("Wawel Auth Velocity backend active" in read(log), "missing backend guard")
        if args.split_hosts:
            check_peers(first, second)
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

        if not args.pack_jars:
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
    with running(backend, args.java, 2, launch_prefix=first.prefix, startup_error="This world requires WA proxy admission"):
        print("Verified protected world refuses startup without proxy settings")


def main():
    parser = ArgumentParser(description=__doc__)
    for option in ("proxy-java", "proxies", "velocity-plugin"):
        parser.add_argument("--" + option, required=True, type=lambda value: Path(value).resolve(strict=True))
    for option in ("fjord", "mcharness", "forge-mods", "ambassador", "pcf"):
        parser.add_argument("--" + option, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--split-hosts", action="store_true", help="use separate backend addresses")
    parser.add_argument("--shots", type=Path)
    args = arguments(parser)
    if bool(args.fjord) != bool(args.mcharness):
        parser.error("Pass --fjord and --mcharness together for a graphical replay")
    args.pack_jars = pack_jars(parser, args)
    if args.shots:
        args.shots.mkdir(mode=0o700)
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
