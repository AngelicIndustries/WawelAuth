"""Two accounts with one provider-side name, connected together before and after a restart."""
from contextlib import ExitStack, closing
from pathlib import Path
import json
import sqlite3

from collisions import LOCAL, MARKERS, NAME, OTHER, bindings, endpoint, leave, observe, prepare, select, server_score
from forge import admitted, arguments, client, read, require, run, wait
from server_status import has_local_roster


def assignments(primary):
    with closing(sqlite3.connect(primary.db.as_uri() + "?mode=ro", uri=True)) as db:
        return dict(db.execute("SELECT name, profile_uuid FROM server_names"))


def replay(root, args, first, dist):
    other = prepare(root, args, first, dist, "other")
    primary = prepare(root, args, first, dist, "primary")
    config = primary.root / "config/wawelauth"
    path = config / "server.json"
    path.write_text(json.dumps({**json.loads(path.read_text()), "uniquePlayerNames": True}))
    base = endpoint(other)
    fallback = {"name": OTHER, "apiRoot": base, "sessionServerUrl": base + "/sessionserver",
                "accountUrl": base + "/authserver", "servicesUrl": base}
    (config / "fallback-servers.json").write_text(json.dumps({"fallbackServers": [fallback]}))
    settings = primary.root / "server.properties"
    properties = settings.read_text()
    plain = args.observer_injector is not None
    with other.running(1), ExitStack() as peers:
        clients = {OTHER if plain else LOCAL: first}
        issuers = {LOCAL: primary, OTHER: other}
        owner, suffix = (OTHER, LOCAL) if plain or args.fallback_first else (LOCAL, OTHER)
        names = {owner: NAME, suffix: NAME + "_2"}
        ids = {}
        for generation in (1, 2):
            # Crucible's whitelist command changes runtime state without reliably updating server.properties.
            settings.write_text(properties + ("white-list=true\n" if generation == 1 else "white-list=false\n"))
            with primary.running(generation):
                if generation == 1:
                    clients[LOCAL if plain else OTHER] = peers.enter_context(
                        client(root / "second", args, primary.port if plain else None))
                order = (owner, suffix) if generation == 1 else (suffix, owner)
                for issuer in order:
                    actor = clients[issuer]
                    name = names[issuer]
                    visible = NAME if actor.plain else name
                    if generation == 1 and actor.plain:
                        actor.action("observer twin")
                        ids[issuer] = primary.identity(NAME)
                    elif generation == 1:
                        picked = select(actor, primary, f"{NAME} OFF local {issuer} {other.port} single")
                        ids[issuer] = issuers[issuer].identity(NAME)
                        require(picked == ids[issuer], "picker UUID mismatch")
                    if generation == 1 and issuer == owner:
                        actor.action("join")
                        wait(lambda: "whitelisted" in read(primary.log).lower().replace("-", ""),
                             "whitelist refusal", primary.process, 16)
                        require(not assignments(primary) and not bindings(primary), "refused login claimed a name")
                        primary.console("whitelist off")
                        actor.append("wait 20")
                        print("Refused login left the directory empty")
                    actor.action("join")
                    wait(lambda: admitted(read(primary.log), name), "admission of " + name, primary.process)
                    xp = MARKERS[issuer][0]
                    actor.expect(visible, 0 if generation == 1 else xp, ids[issuer])
                    if generation == 1:
                        primary.console(f"xp {xp}L {name}")
                        actor.expect(visible, xp, ids[issuer])
                    print("Joined", issuer, name, ids[issuer], "XP", xp)
                roster = {names[k]: ids[k] for k in clients}
                require(len(set(ids.values())) == 2, "expected distinct UUIDs")
                require(assignments(primary) == roster, "wrong persisted names")
                require(bindings(primary) == {v: k for k, v in ids.items()}, "wrong issuers")
                wait(lambda: has_local_roster(primary.port, roster), "server list names", primary.process, 15)
                if generation == 1:
                    primary.console("scoreboard objectives add WaPoints dummy")
                    primary.console("scoreboard players set WaTwin WaPoints 37")
                    primary.console("scoreboard players set WaTwin_2 WaPoints 9")
                    primary.console("scoreboard teams add TwinRed")
                    primary.console("scoreboard teams join TwinRed WaTwin")
                server_score(primary, NAME, "37")
                server_score(primary, NAME + "_2", "9")
                for actor in clients.values():
                    if actor.plain:
                        # Forge 1614 ignores the login success profile when constructing its own player.
                        actor.action(f"roster {ids[owner]} {ids[suffix]}")
                        observe(actor, "team " + ids[owner], "TwinRed", ("none",))
                        observe(actor, "team " + ids[suffix], "TwinRed", ("none",))
                        print("Reproduced without WA: duplicate entity names, missing suffix lookup, wrong own team")
                        continue
                    for issuer, identity in ids.items():
                        observe(actor, "source " + identity, endpoint(issuers[issuer]) + "/sessionserver")
                        if not clients[issuer].plain:
                            observe(actor, "skin " + identity, MARKERS[issuer][3])
                    actor.action(f"roster {ids[owner]} {ids[suffix]}")
                    observe(actor, "team " + ids[owner], "TwinRed", ("none",))
                    observe(actor, "team " + ids[suffix], "none")
                if generation == 1:
                    command = "minecraft:xp" if dist.name == "Crucible" else "xp"
                    target = clients[suffix]
                    before = MARKERS[suffix][0]
                    status = f"player {NAME if target.plain else names[suffix]} {ids[suffix]} "
                    primary.console(f"{command} 1L {NAME}@{suffix}")
                    observe(target, "observe", status + str(before + 1), (status + str(before),))
                    clients[owner].expect(NAME, MARKERS[owner][0], ids[owner])
                    primary.console(f"{command} -1L {names[suffix]}")
                    observe(target, "observe", status + str(before), (status + str(before + 1),))
                    print("Confirmed qualified and assigned command targets")
                if not plain:
                    print("Both clients confirmed names, skins, providers and teams")
                for issuer in order:
                    leave(clients[issuer], primary, names[issuer])


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--fallback-first", action="store_true", help="let the remote issuer claim the base name")
    parser.add_argument("--observer-injector", type=lambda s: Path(s).resolve(strict=True),
                        help="reproduce the client-side name mismatch on a renamed local player without WA")
    parser.set_defaults(mode="server-names", scores=None)
    run(parser.parse_args(), replay)
