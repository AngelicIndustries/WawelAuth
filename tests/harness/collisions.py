"""Replay the same visible name on two independent loopback WA issuers."""
from contextlib import closing
import json
import random
import socket
import sqlite3

from forge import HOST, Server, admitted, arguments, client, prepare_server, read, require, run, wait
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


def select(c, primary, entry):
    c.action(f"ping {primary.port}")
    wait(lambda: c.action("status") == "local", "WA ping", c.process, 12)
    c.action("open " + entry)
    return c.action("pick")


def leave(c, primary, name):
    pos = len(read(primary.log))
    c.action("leave")
    wait(lambda: name + " left the game" in read(primary.log)[pos:], "logout", primary.process)
    require(c.action("observe") == "absent", "still connected")


def server_team(primary, name, occupied):
    pos = len(read(primary.log))
    primary.console("scoreboard teams list " + name)
    reply = f"Showing 1 player(s) in team {name}" if occupied else f"Team {name} has no players"
    wait(lambda: reply in read(primary.log)[pos:], reply, primary.process, 8)


def observer_join(c, primary, shared):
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
    observe(observer, "source " + original, endpoint(primary) + "/sessionserver")
    require(c.action("observe") == "absent", "challenger connected")
    wait(lambda: has_local_roster(primary.port, {"WaAlpha": original}), "original roster", primary.process, 12)
    require(challenger not in bindings(primary), "recorded rejected player")
    require(not player_file(primary, challenger).exists(), "saved rejected player")
    leave(observer, primary, "WaAlpha")
    print("Overlap rejected, original player retained")


def player_file(primary, identity):
    return primary.root / "world/playerdata" / (identity + ".dat")


def visit(c, primary, other, issuer, seen, observer=None):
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
    if observer:
        observe(observer, "source " + identity, expected)
        observe(observer, "skin " + identity, color)
        print("Observer confirmed", issuer, color)
    if first and issuer == LOCAL:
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
    other = prepare(root, args, c, dist, "other")
    with client(root / "observer", args) as observer, other.running(1):
        primary = prepare(root, args, c, dist, "primary")
        base = endpoint(other)
        config = {"fallbackServers": [{"name": OTHER, "apiRoot": base, "sessionServerUrl": base + "/sessionserver",
                                        "accountUrl": base + "/authserver", "servicesUrl": base}]}
        (primary.root / "config/wawelauth/fallback-servers.json").write_text(json.dumps(config))
        with primary.running(1):
            check_local_status(primary.port)
            for issuer in before:
                teams.append(visit(c, primary, other, issuer, seen))
            if not args.expect_shared_team:
                primary.console("scoreboard teams add Legacy")
                primary.console("scoreboard teams join Legacy WaAlpha")
                server_team(primary, "Legacy", True)
        with primary.running(2):
            original = observer_join(observer, primary, args.expect_shared_team)
            for issuer in after:
                teams.append(visit(c, primary, other, issuer, seen, observer))
            overlap(c, primary, other, observer, original)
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
    parser.set_defaults(mode="same-name")
    run(parser.parse_args(), replay)
