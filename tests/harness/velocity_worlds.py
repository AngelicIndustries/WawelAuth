"""Rehearse a cutover on scratch worlds only. No operator input paths or production importer."""
from contextlib import closing, contextmanager
import gzip
import hashlib
import json
from pathlib import Path
import shutil
import sqlite3
import struct
import subprocess
import sys

from backend_admission import check_peers, dimension_checks, provision
from collisions import endpoint, leave, observe, ping_local
from fixture_network import PROXY
from forge import Server, admitted, client, prepare_server, read, require
from plugin_forms import select
from proxy_fixture import port
from proxy_pair import check_directory
from region_owners import Tags
from server_names import approve_review
from velocity_release import check_discovery, check_save, prepare, provider
import world_mods


# Experience, item ID, marker counts, operator. Swap privileges and items between worlds.
WORLDS = (
    {"Jack": (7, 264, "1 0", True), "Jack_2": (19, 388, "0 1", False)},
    {"Jack": (11, 388, "0 1", False), "Jack_2": (23, 264, "1 0", True)},
)
HOLDS = ({"TankOwner": "EnderStorage"}, {"Jack_3": "Galacticraft station invite"})
STATION = "Galacticraft station owner (dots removed)"
PEX = Path("plugins/PermissionsEx")
PEX_JAR = PEX.with_suffix(".jar")


def expected_holds(args):
    # The live mods create only assigned channels and station records.
    return ({}, {}) if args.world_mods else HOLDS


def permissions(server, args, players, markers):
    from forwarding import install_observer

    jar = args.permissions_ex
    require(hashlib.sha256(jar.read_bytes()).hexdigest() ==
            "e913db37f317e1f0dadfa38bbd2a194a192e3a2bee42730ad407fbfb506bd464", "expected PermissionsEx 1.22.10")
    install_observer(server, args)
    shutil.copyfile(jar, server.root / PEX_JAR)
    folder = server.root / PEX
    folder.mkdir()
    (folder / "config.yml").write_text("updater: false\n")
    # Give the non-op a positive grant and deny the op. Bukkit's default would fail both checks.
    users = []
    for _, profile, _ in players:
        node = "-wa.fixture" if markers[profile.name][3] else "wa.fixture"
        users.append(f"  {profile.identity}:\n    permissions:\n    - '{node}'\n")
    (folder / "permissions.yml").write_text("groups:\n  default:\n    default: true\nusers:\n" + "".join(users))


def check_permission(server, offset, name, uid, operator):
    if (server.root / PEX_JAR).exists():
        expected = f"Forwarded {name} {uid} {str(not operator).lower()} "
        require(expected in read(server.log)[offset:], "expected PermissionsEx result " + expected)


def legacy_files(world, legacy):
    """Minimal compressed save records for WA's station and private channel readers."""
    def string(value):
        return struct.pack(">H", len(value)) + value.encode("ascii")

    def compound(name, contents):
        return b"\x0a" + string(name) + contents + b"\0"

    def save(path, contents):
        path.write_bytes(gzip.compress(compound("", contents)))

    if legacy:
        owner = b"\x08" + string("owner") + string("J.ack")
        invites = b"\x09" + string("allowedPlayers") + struct.pack(">Bi", 10, 1)
        invite = b"\x08" + string("allowedPlayer") + string("Jack_3") + b"\0"
        save(world / "data/spacestation_9.dat", compound("data", owner + invites + invite))
        return
    storage = world / "EnderStorage"
    storage.mkdir()
    (storage / "lock.dat").write_bytes(b"\0")
    save(storage / "data1.dat", b"".join(compound(key, b"") for key in
                                       ("17|Jack_2|item", "18|TankOwner|liquid", "22|global|item")))
    save(storage / "data2.dat", compound("18|Stale|liquid", b""))


def approve_fixture(report, pending):
    # Only an operator with independent evidence can attribute the ambiguous station.
    holds = HOLDS[1] | {"Jack": STATION} if pending else HOLDS[0]
    rows = report["legacyNames"]
    require(len(rows) == len(holds) and {r["name"]: r["source"] for r in rows} == holds,
            "wrong legacy holds")
    require(all(not r[key] for r in rows for key in ("uuid", "provider", "original")), "preassigned legacy owner")
    ids = {host.root.name: p.identity for _, p, host in pending}
    names = {host.root.name: p.name for _, p, host in pending}
    approve_review(report, ids, names, original="Jack")
    if pending:
        owner, = (row for row in rows if row["source"] == STATION)
        owner["uuid"] = ids["issuer"]


def enable_names(server):
    settings = server.root / "config/wawelauth/server.json"
    settings.write_text(json.dumps({**json.loads(settings.read_text()), "uniquePlayerNames": True}))


def review_world(server, pending):
    path = server.db.parent / "server-names-review.json"
    legacy_files(server.root / "world", bool(pending))
    if pending:
        require(directory(server.db) == (set(), {}), "legacy world unexpectedly assigned names")
        enable_names(server)
    with server.running("review"):
        report = json.loads(path.read_text())
        approve_fixture(report, pending)
    path.write_text(json.dumps(report))
    with server.running("approved"):
        require(not path.exists(), "name review still pending")
    require(directory(server.db)[1] == HOLDS[bool(pending)], "wrong holds after review")


def populate(server, players, markers, legacy):
    with server.running(1):
        for actor, profile, _ in players:
            name = profile.original if legacy else profile.name
            xp, item, counts, operator = markers[profile.name]
            ping_local(actor, server)
            offset = len(read(server.log))
            actor.action("join")
            actor.expect(name, 0, profile.identity)
            require(admitted(read(server.log)[offset:], name), "wrong standalone login for " + name)
            check_permission(server, offset, name, profile.identity, operator)
            world_mods.check_join(actor, server, offset, profile, markers)
            if operator:
                server.console("op " + name)
            server.console(f"xp {xp}L {name}")
            actor.expect(name, xp, profile.identity)
            server.console(f"tp {name} 0.5 4 0.5")
            server.console(f"summon Item 0.5 4 0.5 {{Item:{{id:{item}s,Count:1b,Damage:0s}}}}")
            observe(actor, "markers", counts, ("0 0",))
            world_mods.launch(actor, server, profile, markers)
            leave(actor, server, name)
            print("Saved", server.root.name, name, xp, counts, operator)


def verify_save(server, players, markers):
    ops = json.loads((server.root / "ops.json").read_text())
    require({row["uuid"] for row in ops} == {p.identity for _, p, _ in players if markers[p.name][3]},
            "wrong saved operators on " + server.root.name)
    folder = server.root / "world/playerdata"
    starter = world_mods.starter_items(server)
    require({p.stem for p in folder.glob("*.dat")} == {p.identity for _, p, _ in players}, "unexpected player files")
    for _, profile, _ in players:
        check_save(folder, profile.identity)
        xp, item, _, _ = markers[profile.name]
        data = gzip.decompress((folder / (profile.identity + ".dat")).read_bytes())
        tags = Tags(data, {"XpLevel", "Inventory", "id", "Count", "Dimension"}).root()
        if (server.root / "wa-orbit").is_file():
            dimension = world_mods.destination(profile, markers)
            require(tags.get("Dimension") == dimension,
                    f"expected dimension {dimension} for {profile.name} on {server.root.name}, got {tags.get('Dimension')}")
        require(tags["XpLevel"] == xp and tags["Inventory"] == starter + [{"id": item, "Count": 1}],
                f"wrong saved XP or inventory for {profile.name} on {server.root.name}")


def replay(root, args, c, dist):
    from forwarding import backend, issue_profile

    def standalone(key, address):
        server = Server(root / key, args.java, address, "local", dist)
        prepare_server(args.runtime, server.root, server.port, c.game / "mods", "local", dist)
        return server

    provision(root, args.split_hosts)
    targets = [backend(root, args, key, None, c.game / "mods") for key in ("first", "second")]
    network = prepare(root / "proxy", args, *targets)
    issuer, other = (standalone(key, port()) for key in ("issuer", "other"))
    with issuer.running(1), other.running(1), client(root / "viewer", args) as viewer:
        providers = [provider(issuer), provider(other)]
        config = dict(bind=PROXY, fallbackServers=providers, galacticraft=True, enderStorage=True)
        (network.data / "velocity.json").write_text(json.dumps(config))
        players = []
        # The client probe pins the destination. Reuse this listener address in succession.
        with network.running(0):
            for actor, assigned, host in ((c, "Jack", issuer), (viewer, "Jack_2", other)):
                select(actor, network, "Jack")
                check_discovery(actor, providers)
                players.append((actor, issue_profile(actor, host, "Jack", assigned=assigned), host))
        sources = []
        for index, markers in enumerate(WORLDS):
            server = standalone(f"legacy{index}", network.port)
            legacy = index == 1 and not args.world_mods
            if args.world_mods:
                world_mods.install(server, args, index, True)
                world_mods.install(targets[index], args, index, False)
            if not legacy:
                enable_names(server)
            fallback = server.root / "config/wawelauth/fallback-servers.json"
            fallback.write_text(json.dumps(dict(fallbackServers=providers)))
            if args.permissions_ex:
                permissions(server, args, players, markers)
            populate(server, players, markers, legacy)
            verify_save(server, players, markers)
            if legacy:
                check_plan(args, [*sources, server], players, pending=True)
            if args.world_mods:
                # A restored source must only read the old channels, never recreate them.
                (server.root / "wa-world-step").write_text("read " + str(index))
            else:
                review_world(server, players if legacy else [])
            sources.append(server)
        cutover(root, args, network, sources, targets, players, providers)


def manifest(server):
    files = [server.db, server.root / "ops.json", *(server.root / "world").rglob("*")]
    files.extend([server.root / PEX_JAR, *(server.root / PEX).rglob("*")])
    return {f.relative_to(server.root): hashlib.sha256(f.read_bytes()).digest() for f in files if f.is_file()}


def review(args, first, second, *conflicts):
    tool = Path(__file__).resolve().parents[2] / "tools/proxy/ReviewNames.java"
    result = subprocess.run([args.proxy_java, "-cp", args.wa, tool, "--galacticraft", "--enderstorage",
                             f"first={first}", f"second={second}"], capture_output=True, text=True, timeout=40)
    require(result.returncode == (2 if conflicts else 0) and all(c in result.stdout for c in conflicts),
            "unexpected name review: " + result.stdout + result.stderr)
    print(result.stdout.strip())


def check_plan(args, sources, players, *, pending=False):
    tool = Path(__file__).resolve().parents[2] / "tools/proxy/plan.py"
    before = [manifest(source) for source in sources]
    command = [sys.executable, "-B", tool, "--java", args.proxy_java, "--wa", args.wa,
               *(f"{source.root.name}={source.root}" for source in sources)]
    result = subprocess.run(command, capture_output=True, text=True, timeout=60)
    require(before == [manifest(source) for source in sources], "planner modified a source snapshot")
    require(result.returncode == (2 if pending else 0), "unexpected plan: " + result.stderr + result.stdout)
    plan = json.loads(result.stdout)
    first, second = (plan["servers"][source.root.name] for source in sources)
    if pending:
        require(plan["status"] == "blocked" and plan["proposal"] is None
                and not plan["conflicts"] and not first["blockers"],
                "expected only an incomplete second world")
        for _, profile, _ in players:
            require(any(profile.identity in issue and "playerdata/" in issue for issue in second["blockers"]),
                    "existing assignment on another server masked a missing player")
        print("Planner blocked both unreviewed saves despite compatible directories")
        return
    holds = expected_holds(args)
    require(plan["status"] == "review" and (first["holds"], second["holds"]) == holds, "wrong planned holds")
    require(set(plan["rules"]) == {"--galacticraft", "--enderstorage"}, "missing storage restrictions")
    require(plan["proposal"]["reserve"] == sorted(holds[0] | holds[1]), "wrong proposed reservations")
    for _, profile, host in players:
        require(plan["proposal"]["keep"][profile.identity] ==
                dict(name=profile.name, original=profile.original, issuer=endpoint(host) + "/sessionserver"),
                "wrong proposed assignment")
        rows = plan["assignments"][profile.identity]
        require(len(rows) == 2 and all(r["name"] == profile.name for r in rows.values()), "wrong proposed owner")
    if args.world_mods:
        for row, markers in zip((first, second), WORLDS):
            world_mods.check_plan(row["storage"], markers, players)
        print("Planner verified both station owners, invites and all eight private channels")
    else:
        require(any("ops.json" in warning and players[1][1].identity in warning for warning in second["warnings"]),
                "missed stale operator label")
        print("Planner verified both worlds and flagged the old operator label")
    return hashlib.sha256(result.stdout.encode("ascii")).hexdigest()


def directory(path):
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        names = set(db.execute("SELECT profile_uuid, issuer, original, name FROM server_names"))
        holds = dict(db.execute("SELECT name, source FROM server_name_holds"))
        return names, holds


def stage(root, args, sources, targets, players):
    first, second = (source.db for source in sources)
    # Alter separate disposable copies, never the approved pair.
    controls = [
        ("UPDATE server_names SET name='Ja.ck' WHERE name='Jack_2'",
         "Different assigned names for UUID", "Shared storage name"),
        ("UPDATE server_names SET issuer='local' WHERE name='Jack'",
         "Unmapped issuer", "Different issuers for UUID"),
        ("INSERT INTO server_name_holds VALUES ('J.ack','fixture')", "Assigned name on hold"),
        ("UPDATE server_names SET name='g.lobal' WHERE name='Jack_2'", "Reserved storage name"),
    ]
    for index, (sql, *diagnostics) in enumerate(controls):
        path = root / f"conflict{index}.db"
        shutil.copyfile(second, path)
        with closing(sqlite3.connect(path)) as db, db:
            db.execute(sql)
        review(args, first, path, *diagnostics)
    approval = check_plan(args, sources, players)
    # The harness approves synthetic records only after checking all expected assignments.
    expected = {(p.identity, endpoint(host) + "/sessionserver", p.original, p.name) for _, p, host in players}
    names, first_holds = directory(first)
    other, second_holds = directory(second)
    require(names == other == expected and (first_holds, second_holds) == expected_holds(args),
            "unexpected standalone directory")
    staged = root / "staged.db"
    tool = Path(__file__).resolve().parents[2] / "tools/proxy/stage.py"
    command = [sys.executable, "-B", tool, "--java", args.proxy_java, "--wa", args.wa,
               "--approve", approval, "--output", staged]
    # A whitespace change leaves the parsed privileges unchanged. Still require fresh review.
    changed = root / "changed"
    shutil.copytree(sources[1].root, changed)
    control = PEX / "permissions.yml" if args.permissions_ex else "ops.json"
    with (changed / control).open("a") as out:
        out.write("\n")
    inputs = [f"{source.root.name}={source.root}" for source in sources]
    failed = subprocess.run([*command, inputs[0], f"{sources[1].root.name}={changed}"],
                            capture_output=True, text=True, timeout=60)
    require(failed.returncode == 1 and "inputs or report changed" in failed.stderr and not staged.exists(),
            "stale migration approval was not rejected")
    result = subprocess.run([*command, *inputs], capture_output=True, text=True, timeout=60)
    require(result.returncode == 0, result.stderr)
    receipt = json.loads(result.stdout)
    require(receipt["database_sha256"] == hashlib.sha256(staged.read_bytes()).hexdigest()
            and receipt["plan_sha256"] == approval and receipt["galacticraft"] and receipt["enderStorage"],
            "incorrect staging receipt")
    require(directory(staged) == (expected, first_holds | second_holds), "wrong staged names or holds")
    print("Refused changed inputs and verified the approved staging database")
    for source, target, markers in zip(sources, targets, WORLDS):
        shutil.copytree(source.root / "world", target.root / "world")
        shutil.copy2(source.root / "ops.json", target.root / "ops.json")
        if args.permissions_ex:
            shutil.copy2(source.root / PEX_JAR, target.root / PEX_JAR)
            shutil.copytree(source.root / PEX, target.root / PEX)
        verify_save(target, players, markers)
    return staged


@contextmanager
def trial_names_database(root, network, staged):
    # Only swap a stopped scratch proxy. Preserve a distinct record to prove rollback.
    proxy = network.data / "names.db"
    require(directory(proxy) == (set(), {}), "proxy already populated")
    with closing(sqlite3.connect(proxy.as_uri() + "?mode=rw", uri=True)) as db, db:
        db.execute("INSERT INTO server_name_holds VALUES ('PriorHold', 'before cutover')")
    before = hashlib.sha256(proxy.read_bytes()).digest()
    previous = root / "previous.db"
    require(not list(proxy.parent.glob("names.db-*")), "old directory still open")
    proxy.rename(previous)
    try:
        shutil.copyfile(staged, proxy)
        yield
    finally:
        require(not list(proxy.parent.glob("names.db-*")), "trial directory still open")
        if proxy.exists():
            proxy.rename(root / "trial.db")
        previous.rename(proxy)
        require(hashlib.sha256(proxy.read_bytes()).digest() == before, "inexact rollback")
    with network.running(2):
        check_directory(network, [])
    require(directory(proxy) == (set(), {"PriorHold": "before cutover"}), "wrong directory after restart")
    print("Restored previous proxy directory byte for byte and restarted Velocity")


def rejoin_copy(root, source, players, markers, phase):
    prefix = "control-" if phase == "control" else "restored-"
    restored = Server(root / (prefix + source.root.name), source.java, source.port, "local", source.distribution)
    shutil.copytree(source.root, restored.root)
    require(manifest(restored) == manifest(source), "inexact standalone backup")
    with restored.running(phase):
        for actor, profile, _ in reversed(players):
            ping_local(actor, restored)
            offset = len(read(restored.log))
            actor.action("join")
            xp, _, counts, operator = markers[profile.name]
            actor.expect(profile.name, xp, profile.identity)
            check_permission(restored, offset, profile.name, profile.identity, operator)
            world_mods.check_join(actor, restored, offset, profile, markers)
            observe(actor, "markers", counts, ("0 0",))
            leave(actor, restored, profile.name)
    verify_save(restored, players, markers)
    print("Rejoined both players on", restored.root.name)


def cutover(root, args, network, sources, targets, players, providers):
    before = [manifest(server) for server in sources]
    if args.orbit:
        for source, markers in zip(sources, WORLDS):
            rejoin_copy(root, source, players, markers, "control")
    staged = stage(root, args, sources, targets, players)
    with trial_names_database(root, network, staged):
        exercise(args, network, sources, targets, players, providers)
    for source, markers in zip(sources, WORLDS):
        rejoin_copy(root, source, players, markers, "rollback")
    require(before == [manifest(server) for server in sources], "standalone saves changed")
    print("Verified both world copies, permissions, held names and unchanged originals")


def exercise(args, network, sources, targets, players, providers):
    from forwarding import visit

    first, second = targets
    with first.running(1), second.running(1):
        if args.split_hosts:
            check_peers(first, second)
        with network.running(1):
            for actor, _, _ in players:
                actor.action(f"ping {network.port}")
                check_discovery(actor, providers)
            # The suffix owner joins first. An empty directory would reverse the two names.
            for step, index in enumerate((0, 1, 0)):
                for actor, profile, host in reversed(players):
                    xp, _, counts, operator = WORLDS[index][profile.name]
                    allowed = not operator if args.permissions_ex else operator
                    offset = len(read(targets[index].log))
                    visit(actor, network, targets[index], profile, allowed, step == 0, announced=True, xp=xp)
                    world_mods.check_join(actor, targets[index], offset, profile, WORLDS[index])
                    observe(actor, "markers", counts, ("0 0",))
                    observe(actor, "source " + profile.identity, endpoint(host) + "/sessionserver")
                check_directory(network, players)
            for actor, profile, _ in players:
                leave(actor, first, profile.name)
    for target, markers, visits in zip(targets, WORLDS, (2, 1)):
        verify_save(target, players, markers)
        for name in markers:
            require(dimension_checks(read(target.log), name) == ["known", "read", "admitted"] * visits,
                    f"wrong ownership check on {target.root.name} for {name}")
    # A regular read-only SQLite connection can create WAL sidecars after shutdown.
    expected = {(p.identity, endpoint(host) + "/sessionserver", p.original, p.name) for _, p, host in players}
    holds = expected_holds(args)
    require(directory(network.data / "names.db") == (expected, holds[0] | holds[1]), "proxy directory changed")
    if args.world_mods:
        # EnderStorage rotates its active bank on save. Check semantic ownership after shutdown.
        for target, markers in zip(targets, WORLDS):
            world_mods.check_saved(target, markers, players)
        return
    for source, target in zip(sources, targets):
        for pattern in ("world/data/spacestation_*.dat", "world/EnderStorage/*.dat"):
            for original in source.root.glob(pattern):
                copy = target.root / original.relative_to(source.root)
                require(original.read_bytes() == copy.read_bytes(), "changed legacy save " + original.name)
