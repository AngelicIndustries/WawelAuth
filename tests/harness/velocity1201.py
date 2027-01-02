"""Exercise packaged Velocity and 1.20.1 backends with protocol clients or a pair of modded games."""
from argparse import ArgumentParser, Namespace
from contextlib import ExitStack, closing
from pathlib import Path
import hashlib
import json
import secrets
import shutil
import sqlite3
import subprocess
import sys
import time
from uuid import UUID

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

    args.client = args.runtime if args.fabric else fjord_client(root / "distribution", args.fjord, VERSION)
    args.fabric_client = args.fabric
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
                wait(lambda: ui.server_events("WaAlpha_2 joined the game") == count, "renamed client", target, 30)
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
        print("Verified packaged", "Fabric" if args.fabric else "Forge", "client, renamed skin, cape and Tab")


def check_world(process, log, index):
    # Both backends have the same UUID, with independent inventories, scores and teams.
    amount = 3 + index
    inventory = f'{{Inventory:[{{id:"minecraft:emerald",Count:{amount}b}}]}}'
    output = commands(process, log, "execute as @a[name=WaAlpha,team=home] "
                      f"if score @s kept matches {amount} if entity @s[nbt={inventory}] run say wa-retained")
    require("wa-retained" in output, "missing inventory, scoreboard or team on backend " + str(index))


def direct_world(source, args, issuer, index, port, *, seed):
    with running(source, args.java, 1 if seed else 2) as (server, log):
        if seed:
            commands(server, log, "whitelist off")

        def admitted(profile, stream):
            require(block(stream), "missing direct play traffic")
            wait(lambda: "WaAlpha joined the game" in read(log), "direct login", server)
            if seed:
                commands(server, log, "team add home", "team join home WaAlpha",
                         "scoreboard objectives add kept dummy", f"scoreboard players set WaAlpha kept {3 + index}",
                         "scoreboard players set WaTaken kept 10", f"give WaAlpha minecraft:emerald {3 + index}",
                         "op WaAlpha" if index else "whitelist add WaAlpha")
            check_world(server, log, index)

        join(port, issuer, "WaAlpha", ALPHA, "first/sessionserver", proxy=admitted,
             expected_paths=["/first/sessionserver/session/minecraft/hasJoined"])
        wait(lambda: "WaAlpha left the game" in read(log), "direct logout", server)
        if args.expand and seed and index == 1:
            # This issuer's player previously used a different original name on the incoming world.
            issuer.players["second"] = ("WaAlpha_2", BETA)
            try:
                join(port, issuer, "WaAlpha_2", BETA, "second/sessionserver",
                     proxy=lambda profile, stream: require(block(stream), "missing second player"),
                     expected_paths=[f"/{key}/sessionserver/session/minecraft/hasJoined" for key in ("first", "second")])
                wait(lambda: "WaAlpha_2 left the game" in read(log), "incoming player logout", server)
                commands(server, log, "scoreboard players set NewHold kept 42")
            finally:
                issuer.players["second"] = ("WaAlpha", BETA)


def migrate(root, args, issuer, providers, targets, network):
    tools = Path(__file__).resolve().parents[2] / "tools/proxy"
    inputs = ["--mc1201", "--wa", args.wa, "--java", args.proxy_java]
    snapshots = []
    originals = []
    for index, target in enumerate(targets):
        source = root / ("snapshot-" + target.root.name)
        source.mkdir()
        port = prepare(source, args, providers, check_ip=False)
        snapshots.append(target.root.name + "=" + str(source))
        originals.append((source, port))
        direct_world(source, args, issuer, index, port, seed=True)
        # Operate exclusively on the trial copy. Leave the source directory and access database intact.
        shutil.copytree(source / "world", target.root / "world")
        (target.root / "world/data/wawelauth-names.json").unlink()
        for name in ("whitelist.json", "ops.json", "banned-players.json"):
            shutil.copyfile(source / name, target.root / name)

    def stage(snapshots, expected):
        def run(tool, *options):
            result = subprocess.run([sys.executable, "-B", tools / tool, *inputs, *snapshots, *options],
                                    capture_output=True, timeout=90)
            require(result.returncode == 0, (result.stderr or result.stdout).decode()[:2400])
            return result.stdout

        raw = run("plan.py")
        require(json.loads(raw)["proposal"] == expected, "wrong existing world proposal")
        receipt = json.loads(run("stage.py", "--approve", hashlib.sha256(raw).hexdigest(), "--output", path))
        require(receipt["database_sha256"] == hashlib.sha256(path.read_bytes()).hexdigest(), "wrong staged directory")

    path = network.data / "names.db"
    keep = {str(ALPHA): dict(issuer=providers[0]["sessionServerUrl"], original="WaAlpha", name="WaAlpha")}
    expected = dict(keep=keep, reserve=["WaTaken"])
    if args.expand:
        stage(snapshots[:1], expected)
        with network.running(0):
            print("Started Velocity with the first world's reviewed directory")
        previous = root / "prior-proxy"
        previous.mkdir()
        require(not list(network.data.glob("names.db-*")), "proxy has outstanding database sidecars")
        path.rename(previous / "names.db")
        shutil.copyfile(network.data / "velocity.json", previous / "velocity.json")
        before = hashlib.sha256((previous / "names.db").read_bytes()).digest()
        keep[str(BETA)] = dict(issuer=providers[1]["sessionServerUrl"], original="WaAlpha_2", name="WaAlpha_2")
        expected.update(reserve=["NewHold", "WaTaken"], additions=dict(owners=[str(BETA)], holds=["NewHold"]))
        stage(["--proxy", previous, snapshots[1]], expected)
        require(hashlib.sha256((previous / "names.db").read_bytes()).digest() == before, "proxy snapshot changed")
        print("Verified expansion preserves the original proxy, adds one owner and one hold")
    else:
        stage(snapshots, expected)
    print("Staged two stopped 1.20.1 worlds with a shared player and a scoreboard hold")
    return originals


def rollback(args, issuer, originals):
    # The trial must leave both direct-login snapshots independently usable.
    for index, (source, port) in enumerate(originals):
        direct_world(source, args, issuer, index, port, seed=False)
    print("Verified rollback to both direct-login worlds")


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
        if name == "second" and not args.migrate:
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

    if args.migrate:
        originals = migrate(root, args, issuer, providers, (first, second), network)

    def start(server):
        options = ("-Dwawelauth.proxyBackend=true", "-Dwawelauth.proxyAdmission=" + str(root / "tls" / server.root.name),
                   "-Dwawelauth.proxyAddress=" + PROXY)
        return running(server.root, args.java, 1, wa=False, jvm_args=options, launch_prefix=server.prefix)

    def owners():
        with closing(sqlite3.connect((network.data / "names.db").as_uri() + "?mode=ro", uri=True)) as db:
            return db.execute("SELECT profile_uuid, issuer, name FROM server_names ORDER BY name").fetchall()

    def check_owners():
        require(owners() == [(str(ALPHA), providers[0]["sessionServerUrl"], "WaAlpha"),
                             (str(BETA), providers[1]["sessionServerUrl"], "WaAlpha_2")], "wrong proxy owners")

    refusals = () if args.pack_jars else ("multiplayer.disconnect.not_whitelisted",)
    switch_denied = "disconnected while connecting to second: multiplayer.disconnect.not_whitelisted"
    if args.recovery:
        refusals += (switch_denied,)
    with (start(first) as (process, log), start(second) as (process2, log2),
          ExitStack() as proxies):
        proxies.enter_context(network.running(1, expected_errors=refusals, killed=args.recovery))
        require("Wawel Auth Velocity backend active" in read(log), "missing backend guard")
        if args.split_hosts:
            check_peers(first, second)
        marked = status(network.port, True)
        require("angellib" not in status(network.port, False), "ordinary ping received providers")
        advertised = marked["angellib"]["wawelauth"]["acceptedProviderDescriptors"]
        require([p["sessionServerUrl"] for p in advertised] == [p["sessionServerUrl"] for p in providers],
                "wrong advertised providers")
        print("Verified modern proxy discovery")

        def login(identity, route, reply=None, *, refusal=None, assigned=None, username="WaAlpha",
                  expect_drop=False):
            def negotiate(query):
                require(varint(query) == 4, "missing name negotiation")
                start = query.tell()
                varint(query)
                transaction = query.getvalue()[start:query.tell()]
                require(block(query) == b"wawelauth:assigned_names" and query.read() == b"\x01", "wrong capability")
                return b"\x02" + transaction + (b"\x01\x01" if assigned else b"\x00")

            paths = [f"/{slug}/sessionserver/session/minecraft/hasJoined" for slug in
                     (["first"] if route == "first" else ["first", "second"])]
            join(network.port, issuer, username, identity, route + "/sessionserver", refusal,
                 login_query=negotiate, proxy=reply, assigned=assigned, expected_paths=paths,
                 expect_drop=expect_drop)

        def visit(identity, route, refused=False, assigned=None, *, crash=False):
            original = "WaAlpha"
            name = assigned or original
            offset = len(read(log))
            other_offset = len(read(log2))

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
                    if args.migrate and not assigned:
                        check_world(process, log, 0)
                    if assigned or args.migrate:
                        if crash:
                            commands(process2, log2, "whitelist on")
                            before = len(read(network.log))
                            network.console("send " + name + " second")
                            wait(lambda: switch_denied in read(network.log)[before:], "refused transfer",
                                 network.process, 10)
                            require(name + " joined the game" not in read(log2)[other_offset:],
                                    "second backend accepted a refused transfer")
                            require(name in commands(process, log, "list"), "refused transfer lost original player")
                            commands(process2, log2, "whitelist off")
                            print("Verified refused transfer kept the original player connected")
                        network.console("send " + name + " second")
                        wait(lambda: name + " joined the game" in read(log2)[other_offset:], "backend transfer", process2, 10)
                        require("[Backend] Admitted " + name in read(log2)[other_offset:], "missing second admission")
                        if args.migrate and not assigned:
                            check_world(process2, log2, 1)
                        print("Verified backend transfer")
                        if crash:
                            network.process.kill()
                            network.process.wait(timeout=10)
                            wait(lambda: name + " left the game" in read(log2)[other_offset:],
                                 "disconnect on proxy outage", process2, 10)

            login(identity, route, received, assigned=assigned, expect_drop=crash)
            if not refused:
                wait(lambda: name + " left the game" in read(log)[offset:], "world leave", process)

        if not args.pack_jars:
            prior_count = 2 if args.expand else 1
            if args.migrate:
                require(len(owners()) == prior_count, "missing staged owner")
                # First admits by whitelist, second by operator status. Neither grant belongs to the other UUID.
                visit(ALPHA, "first")
                # Use a new UUID. Returning owners keep their assignment even after a provider rename.
                for held in (("WaTaken", "NewHold") if args.expand else ("WaTaken",)):
                    guest = UUID(int=3)
                    issuer.players["second"] = (held, guest)
                    login(guest, "second", refusal=held + "_2", username=held)
                issuer.players["second"] = ("WaAlpha", BETA)
                visit(BETA, "second", True, "WaAlpha_2")
                require(len(owners()) == prior_count, "refused join changed the staged directory")
                commands(process2, log2, "whitelist off")
            else:
                visit(ALPHA, "first", True)
                require(not owners(), "denied name committed")
            commands(process, log, "whitelist off")
            if not args.migrate:
                visit(ALPHA, "first")
            login(BETA, "second", refusal="WaAlpha_2")
            require(len(owners()) == prior_count, "unsupported rename committed")
            visit(BETA, "second", assigned="WaAlpha_2", crash=args.recovery)
            if args.recovery:
                proxies.close()
                proxies.enter_context(network.running(2))
                check_owners()
            login(BETA, "second", refusal="WaAlpha_2")
            if args.recovery:
                # Reverse join order. The returning player must still have the suffix.
                visit(BETA, "second", assigned="WaAlpha_2")
                visit(ALPHA, "first")
                print("Verified proxy restart with live backends and reversed join order")
        if args.fjord:
            graphical(root, args, network, client_providers, process, log, process2, log2)
        check_owners()
    if args.migrate:
        for index, folder in enumerate((backend, other)):
            for filename, active in (("ops.json", index == 1), ("whitelist.json", index == 0)):
                ids = [row["uuid"] for row in json.loads(read(folder / filename))]
                require(ids == ([str(ALPHA)] if active else []), "access list changed during migration")
        # Even a read-only connection can recreate sidecars on a stopped WAL database.
        require(not list(network.data.glob("names.db-*")), "proxy shutdown left SQLite sidecars")
        with closing(sqlite3.connect((network.data / "names.db").as_uri() + "?immutable=1", uri=True)) as db:
            holds = [("NewHold",), ("WaTaken",)] if args.expand else [("WaTaken",)]
            require(db.execute("SELECT name FROM server_name_holds ORDER BY name").fetchall() == holds, "lost score hold")
        print("Verified migrated inventories, teams, scores, per-backend privileges and held name")
    require((other / "world/playerdata" / f"{BETA}.dat").is_file(), "wrong transfer UUID")
    for identity in (ALPHA, BETA):
        require((backend / "world/playerdata" / f"{identity}.dat").is_file(), "wrong save UUID")
    require(not (backend / "world/data/wawelauth-names.json").exists(), "second name directory")
    with running(backend, args.java, 2, launch_prefix=first.prefix, startup_error="This world requires WA proxy admission"):
        print("Verified protected world refuses startup without proxy settings")
    if args.expand:
        path = network.data / "names.db"
        require(not list(network.data.glob("names.db-*")), "trial directory still open")
        path.rename(root / "trial.db")
        shutil.copyfile(root / "prior-proxy/names.db", path)
        with network.running(2):
            require(owners() == [(str(ALPHA), providers[0]["sessionServerUrl"], "WaAlpha")], "proxy rollback failed")
        print("Verified restart with the pre-expansion proxy database")
    if args.migrate:
        rollback(args, issuer, originals)


def main():
    parser = ArgumentParser(description=__doc__)
    for option in ("proxy-java", "proxies", "velocity-plugin"):
        parser.add_argument("--" + option, required=True, type=lambda value: Path(value).resolve(strict=True))
    for option in ("fjord", "mcharness", "forge-mods", "ambassador", "pcf"):
        parser.add_argument("--" + option, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--recovery", action="store_true", help="kill the test proxy during play and restart it")
    parser.add_argument("--expand", action="store_true", help="rehearse adding the second world to a stopped proxy")
    parser.add_argument("--migrate", action="store_true", help="rehearse stopped-world migration and rollback")
    parser.add_argument("--split-hosts", action="store_true", help="use separate backend addresses")
    parser.add_argument("--shots", type=Path)
    args = arguments(parser, allow_fabric=True)
    args.migrate |= args.expand
    if bool(args.fjord) != bool(args.mcharness):
        parser.error("Pass --fjord and --mcharness together for a graphical replay")
    args.pack_jars = pack_jars(parser, args)
    if args.fabric and args.pack_jars:
        parser.error("--forge-mods and Ambassador require Forge")
    if args.recovery and (args.migrate or args.fjord):
        parser.error("Run the proxy outage separately from migration and graphical replays")
    if args.migrate and args.fjord:
        parser.error("Run the migration rehearsal separately from graphical replays")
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
    print("PASS: Velocity to Minecraft 1.20.1 and cleanup")


if __name__ == "__main__":
    main()
