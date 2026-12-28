"""Replay the same visible name on two independent loopback WA issuers."""
from contextlib import closing
import json
from pathlib import Path
import random
import socket
import sqlite3
import zipfile

from forge import CRUCIBLE, HOST, Server, admitted, arguments, client, prepare_server, read, require, run, wait
from server_status import check_local_status, has_local_roster

NAME = "WaTwin"
LOCAL = "local"
OTHER = "Zeta"
MARKERS = {LOCAL: (7, "1 0", 264, "d44617"), OTHER: (19, "0 1", 388, "176bd4")}


def visits(seed):
    """Both issuers on both sides of a restart, plus seeded reconnections."""
    first = [LOCAL, OTHER]
    if seed is None:
        return first, first[::-1]
    rng = random.Random(seed)
    rng.shuffle(first)
    second = first[::-1]
    for generation in (first, second):
        generation.extend(rng.choices([LOCAL, OTHER], k=rng.randint(1, 3)))
    return first, second


def permission_result(log):
    for line in log.splitlines():
        _, chat, message = line.partition("[CHAT] ")
        if not chat:
            continue
        if "do not have permission" in message:
            return "denied"
        if message == "[WaTwin] WaPermissionCheck":
            return "allowed"
    return None


def check_team(issuer, observed, local_joined, shared):
    expected = "TwinRed" if issuer == LOCAL or (local_joined and shared) else "none"
    require(observed == expected, f"team mismatch on {issuer}: expected {expected}, observed {observed}")


def prepare(root, args, c, dist, role):
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    server = Server(root / role, args.java, port, "local", dist)
    prepare_server(args.runtime, server.root, port, c.game / "mods", "local", dist)
    if role == "primary" and dist == CRUCIBLE and args.scores == "isolated":
        with (server.root / "server.properties").open("a") as config:
            config.write("enable-command-block=true\n")
    return server


def endpoint(server):
    return f"http://{HOST}:{server.port}/auth"


def bindings(server):
    with closing(sqlite3.connect(server.db.as_uri() + "?mode=ro", uri=True)) as db:
        return dict(db.execute("SELECT profile_uuid, provider_key FROM user_list_provider_bindings "
                               "WHERE list_type = 'JOINED_PLAYERS'"))


def observe(c, action, expected, transient=("absent", "waiting")):
    def ready():
        value = c.action(action)
        require(value == expected or value in transient, f"{action}: expected {expected}, received {value}")
        return value == expected
    wait(ready, f"{action} = {expected}", c.process, 12)


def ping_local(c, primary):
    c.action(f"ping {primary.port}")
    wait(lambda: c.action("status") == "local", "WA ping", c.process, 12)


def select(c, primary, entry):
    ping_local(c, primary)
    c.action("open " + entry)
    return c.action("pick")


def leave(c, primary, name):
    pos = len(read(primary.log))
    c.action("leave")
    wait(lambda: name + " left the game" in read(primary.log)[pos:], "logout", primary.process)
    require(c.action("observe") == "absent", "still connected")


def check_refusal(log):
    require("Unsupported dedicated server for login.verify" in log and "Wawel Auth stops the server" in log,
            "missing unsupported build diagnosis or startup refusal")
    for marker in ("Preparing level", "Done (", "SQLite database initialized", "WawelAuth server module started"):
        require(marker not in log, "rejected server continued to " + marker)


def reject_repacked_crucible(root, args, c):
    server = prepare(root, args, c, CRUCIBLE, "repacked")
    # prepare_server already verified and copied the original. Only touch this throwaway copy.
    with zipfile.ZipFile(server.root / CRUCIBLE.jar, "a") as archive:
        archive.writestr("wa-replay.txt", "different archive with unchanged version metadata")
    with server.launch(1):
        server.process.wait(timeout=90)
    check_refusal(read(server.log))
    require(server.process.returncode == 0, "refusal crashed the server")
    require(not server.db.exists() and not (server.root / "world/level.dat").exists(), "unexpected persistent state")
    with socket.socket() as sock:
        sock.settimeout(1)
        require(sock.connect_ex((HOST, server.port)) != 0, "server port remained open")
    print("Rejected changed Crucible archive before world load")


def check_patches(log, distribution, scores=False):
    """Check the selected build and the actual runtime targets in each primary server process."""
    fork = distribution == "Crucible"
    build = "crucible-dev-286" if fork else "forge-1614"
    worker = "ThreadPlayerLookupUUID" if fork else "NetHandlerLoginServer$1"
    targets = {"login.verify": "server.network." + worker,
               "scores.create": "scoreboard.Scoreboard",
               "teams.membership": "scoreboard.ServerScoreboard",
               "teams.save": "scoreboard.ScoreboardSaveData",
               "teams.sync": "server.management.ServerConfigurationManager"}
    if fork:
        targets["status.reply"] = "server.network.NetHandlerStatusServer"
    expected = []
    for operation, target in targets.items():
        entry = f"{build} {operation} on net.minecraft.{target}"
        expected.append("Verified " + entry)
        if operation in ("login.verify", "status.reply", "teams.sync") or (scores and operation == "scores.create"):
            expected.append("Executed " + entry)
    actual = [line.partition("[Patches] ")[2] for line in log.splitlines() if "[Patches] " in line]
    require(sorted(actual) == sorted(expected), f"unexpected patch receipts for {build}: {actual}")


def server_score(primary, name, expected):
    pos = len(read(primary.log))
    # Bukkit reports zero for every absent score. Native list distinguishes zero from no row.
    command = "minecraft:scoreboard" if primary.distribution == CRUCIBLE else "scoreboard"
    primary.console(f"{command} players list {name}")
    reply = f"Player {name} has no scores recorded" if expected == "none" else f"WaPoints: {expected} (WaPoints)"
    wait(lambda: reply in read(primary.log)[pos:], reply, primary.process, 8)


def crucible_selector(primary, selector, matches):
    # Crucible's PlayerSelector only accepts a command block as the sender.
    # Start at -1 so an unpowered block cannot pass the zero-match case.
    primary.console('minecraft:setblock 5 4 5 minecraft:command_block 0 replace '
                    f'{{Command:"testfor {selector}",SuccessCount:-1}}')
    primary.console("minecraft:setblock 5 5 5 minecraft:redstone_block")
    pos = len(read(primary.log))

    def completed():
        if "Successfully found the block at 5,4,5" in read(primary.log)[pos:]:
            return True
        primary.console(f"minecraft:testforblock 5 4 5 minecraft:command_block -1 {{SuccessCount:{int(matches)}}}")
        return False

    wait(completed, "command block score selector", primary.process, 6)
    primary.console("minecraft:setblock 5 5 5 minecraft:air")
    primary.console("minecraft:setblock 5 4 5 minecraft:air")


def check_score(primary, c, observer, issuer, mode):
    expected = "37" if issuer == LOCAL or mode == "shared" else "none"
    server_score(primary, NAME, expected)
    observe(c, "score", expected, ("absent", "none"))
    if observer:
        observe(observer, "score", expected)
    print("Objective", issuer, expected)
    if mode != "isolated":
        return

    def changed(value, previous):
        server_score(primary, NAME, value)
        for viewer in (c, observer):
            if viewer:
                observe(viewer, "score", value, (previous,))

    if issuer == OTHER:
        # Start at 9 so evaluating the selector cannot create an entry for a missing score.
        primary.console("scoreboard players add WaTwin WaPoints 9")
        changed("9", "none")
    selector = "@a[name=WaTwin,score_WaPoints_min=37]"
    if primary.distribution == CRUCIBLE:
        crucible_selector(primary, selector, issuer == LOCAL)
    else:
        primary.console(f"scoreboard players add {selector} WaPoints 1")
        if issuer == LOCAL:
            changed("38", "37")
            primary.console("scoreboard players set WaTwin WaPoints 37")
            changed("37", "38")
    if issuer == OTHER:
        changed("9", "9")
        primary.console("scoreboard players reset WaTwin")
        changed("none", "9")


def server_team(primary, name, occupied):
    pos = len(read(primary.log))
    primary.console("scoreboard teams list " + name)
    reply = f"Showing 1 player(s) in team {name}" if occupied else f"Team {name} has no players"
    wait(lambda: reply in read(primary.log)[pos:], reply, primary.process, 8)


def observer_join(c, primary, shared):
    if c.plain:
        c.action("observer")
        identity = primary.identity("WaAlpha")
    else:
        identity = select(c, primary, "WaAlpha OFF local")
        require(identity == primary.identity("WaAlpha"), "wrong observer UUID")
    if not shared:
        server_team(primary, "Legacy", True)
    c.action("join")
    c.expect("WaAlpha", 0, identity)
    if not shared:
        observe(c, "team", "none")
        server_team(primary, "Legacy", False)
        primary.console("scoreboard teams join Legacy WaAlpha")
        observe(c, "team", "Legacy", ("none",))
        server_team(primary, "Legacy", True)
        primary.console("scoreboard teams leave WaAlpha")
        observe(c, "team", "none", ("Legacy",))
        server_team(primary, "Legacy", False)
        print("Offline assignment held, online assignment and removal confirmed")
    primary.console("tp WaAlpha 3.5 4 0.5")
    return identity


def overlap(c, primary, other, observer, original):
    challenger = select(c, primary, "WaAlpha OFF local Zeta")
    require(challenger == other.identity("WaAlpha") and challenger != original, "wrong challenger")
    pos = len(read(primary.log))
    c.action("join")
    wait(lambda: "Rejecting login for 'WaAlpha' because that username is already online" in read(primary.log)[pos:],
         "overlap rejection", primary.process, 18)
    require(not admitted(read(primary.log)[pos:], "WaAlpha"), "duplicate admitted")
    observer.expect("WaAlpha", 0, original)
    if not observer.plain:
        observe(observer, "source " + original, endpoint(primary) + "/sessionserver")
    require(c.action("observe") == "absent", "challenger connected")
    wait(lambda: has_local_roster(primary.port, {"WaAlpha": original}), "original roster", primary.process, 12)
    require(challenger not in bindings(primary), "recorded rejected player")
    require(not player_file(primary, challenger).exists(), "saved rejected player")
    leave(observer, primary, "WaAlpha")
    print("Overlap rejected, original player retained")


def player_file(primary, identity):
    return primary.root / "world/playerdata" / (identity + ".dat")


def visit(c, primary, other, issuer, seen, scores, observer=None):
    first = issuer not in seen
    start = len(read(primary.log))
    picked = select(c, primary, f"{NAME} OFF local {issuer} {other.port}")
    ids = {LOCAL: primary.identity(NAME), OTHER: other.identity(NAME)}
    require(len(set(ids.values())) == 2, "expected distinct UUIDs")
    identity = ids[issuer]
    require(picked == identity, "wrong saved twin")
    c.action("join")
    wait(lambda: admitted(read(primary.log)[start:], NAME), "twin admission", primary.process)
    xp, items, item_id, color = MARKERS[issuer]
    c.expect(NAME, 0 if first else xp, identity)
    roster = {NAME: identity}
    if observer:
        roster["WaAlpha"] = primary.identity("WaAlpha")
    wait(lambda: has_local_roster(primary.port, roster), "player sample", primary.process, 12)
    require(bindings(primary).get(identity) == issuer, "wrong remembered provider")
    expected = endpoint(primary if issuer == LOCAL else other) + "/sessionserver"
    observe(c, "source " + identity, expected)
    observe(c, "skin " + identity, color)
    if first:
        require(c.action("markers") == "0 0", "inherited inventory")
        primary.console(f"xp {xp}L {NAME}")
        c.expect(NAME, xp, identity)
        primary.console(f"tp {NAME} 0.5 4 0.5")
        primary.console(f"summon Item 0.5 4 0.5 {{Item:{{id:{item_id}s,Count:1b,Damage:0s}}}}")
    observe(c, "markers", items, ("0 0",))
    if observer and not observer.plain:
        observe(observer, "source " + identity, expected)
        observe(observer, "skin " + identity, color)
        print("Observer confirmed", issuer, color)
    if first and issuer == LOCAL:
        if scores:
            primary.console("scoreboard objectives add WaPoints dummy")
            primary.console("scoreboard objectives setdisplay sidebar WaPoints")
            primary.console("scoreboard players set WaTwin WaPoints 37")
        primary.console("op WaTwin")
        primary.console("scoreboard teams add TwinRed")
        primary.console("scoreboard teams join TwinRed WaTwin")
        observe(c, "team", "TwinRed", ("none",))
    pos = len(read(c.output))
    c.append("chat /say WaPermissionCheck")
    result = wait(lambda: permission_result(read(c.output)[pos:]), "permission result", c.process, 8)
    require(result == ("allowed" if issuer == LOCAL else "denied"), f"unexpected command result on {issuer}: {result}")
    team = c.action("team")
    if observer:
        observe(observer, "team " + identity, team)
    if issuer == LOCAL or LOCAL in seen:
        server_team(primary, "TwinRed", team == "TwinRed")
        if scores:
            check_score(primary, c, observer, issuer, scores)
    leave(c, primary, NAME)
    require(player_file(primary, identity).is_file(), "missing player file for " + issuer)
    print(f"{issuer} {identity} XP={xp} inventory={items} skin={color} command={result} team={team}")
    seen.add(issuer)
    return issuer, team, LOCAL in seen


def replay(root, args, c, dist):
    before, after = visits(args.seed)
    print(f"Visits (seed={args.seed}): {before}, restart, {after}")
    seen = set()
    teams = []
    if args.verify_patches and dist == CRUCIBLE:
        reject_repacked_crucible(root, args, c)
    other = prepare(root, args, c, dist, "other")
    with other.running(1):
        primary = prepare(root, args, c, dist, "primary")
        base = endpoint(other)
        config = {"fallbackServers": [{"name": OTHER, "apiRoot": base, "sessionServerUrl": base + "/sessionserver",
                                        "accountUrl": base + "/authserver", "servicesUrl": base}]}
        (primary.root / "config/wawelauth/fallback-servers.json").write_text(json.dumps(config))
        with primary.running(1):
            check_local_status(primary.port)
            for issuer in before:
                teams.append(visit(c, primary, other, issuer, seen, args.scores))
            if args.scores:
                primary.console("scoreboard players set WA_Label WaPoints 81")
                primary.console("scoreboard players set WaAlpha WaPoints 13")
                server_score(primary, "WaAlpha", "13")
            if not args.expect_shared_team:
                primary.console("scoreboard teams add Legacy")
                primary.console("scoreboard teams join Legacy WaAlpha")
                server_team(primary, "Legacy", True)
        if args.verify_patches:
            check_patches(read(primary.log), dist.name, bool(args.scores))
        port = primary.port if args.observer_injector else None
        with primary.running(2), client(root / "observer", args, port) as observer:
            if args.scores:
                server_score(primary, "WA_Label", "81")
                server_score(primary, "WaAlpha", "13")
            original = observer_join(observer, primary, args.expect_shared_team)
            if args.scores == "isolated":
                server_score(primary, "WaAlpha", "none")
            for issuer in after:
                teams.append(visit(c, primary, other, issuer, seen, args.scores, observer))
            if args.scores:
                server_score(primary, "WA_Label", "81")
            overlap(c, primary, other, observer, original)
        if args.verify_patches:
            check_patches(read(primary.log), dist.name, bool(args.scores))
        for issuer in (LOCAL, OTHER):
            identity = (primary if issuer == LOCAL else other).identity(NAME)
            require(bindings(primary).get(identity) == issuer, "lost binding " + issuer)
    # Collect every observation before reporting the known 1.7.10 name-keyed team defect.
    for row in teams:
        check_team(*row, args.expect_shared_team)
    if args.expect_shared_team:
        print("REPRODUCED: Zeta inherits the local player's scoreboard team")


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--seed", type=int, help="shuffle initial order and add reproducible reconnects")
    parser.add_argument("--expect-shared-team", action="store_true",
                        help="require the known name-keyed team defect instead of isolated teams")
    parser.add_argument("--observer-injector", type=lambda s: Path(s).resolve(strict=True),
                        help="launch the observer without WA using this authlib-injector jar")
    parser.add_argument("--scores", choices=("shared", "isolated"),
                        help="check dummy objective scores against the named expectation")
    parser.add_argument("--verify-patches", action="store_true",
                        help="require the exact mixin targets and runtime receipts on both server starts")
    parser.set_defaults(mode="same-name")
    run(parser.parse_args(), replay)
