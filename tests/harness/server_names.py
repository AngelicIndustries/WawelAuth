"""Two accounts with one provider-side name, connected together before and after a restart."""
from contextlib import ExitStack, closing
from pathlib import Path
import json
import sqlite3

import automatic_scores
from collisions import (LOCAL, MARKERS, NAME, OTHER, bindings, endpoint, leave, observe, ping_local, player_file, prepare,
                        select, server_score)
from forge import admitted, arguments, client, read, require, run, wait
from server_status import has_local_roster


def assignments(primary):
    with closing(sqlite3.connect(primary.db.as_uri() + "?mode=ro", uri=True)) as db:
        return dict(db.execute("SELECT name, profile_uuid FROM server_names"))


def expect_refusal(actor, primary, reason):
    pos = len(read(primary.log))
    actor.action("join")

    def disconnected():
        message = actor.action("disconnect")
        log = read(primary.log)[pos:]
        require(not any(admitted(log, name) for name in (NAME, NAME + "_2")), "admission before refusal")
        require("WaTwin_2 left the game" not in log, "refusal triggered a play logout")
        if message == "waiting":
            return False
        require(reason in message, "wrong client disconnect message: " + message)
        return True

    wait(disconnected, "client disconnect for " + reason, actor.process, 20)
    require(actor.action("observe") == "absent", "refused player connected")


def check_owner(primary, owner_id, refused_id):
    require(assignments(primary) == {NAME: owner_id}, "refusal changed the name directory")
    require(bindings(primary) == {owner_id: OTHER}, "refusal changed provider bindings")
    require(not player_file(primary, refused_id).exists(), "refused player has player data")


def approve_review(report, ids, names, *, original=NAME):
    require(report["approved"] is False, "review already approved")
    rows = report["players"]
    expected = {uid: issuer for issuer, uid in ids.items()}
    require(len(rows) == len(expected) and {row["uuid"]: row["provider"] for row in rows} == expected,
            "wrong players or providers in review")
    for row in rows:
        row.update(original=original, name=names[expected[row["uuid"]]])
    report["approved"] = True


def preview_equipment(primary, ids, imported):
    output = primary.db.parent / "server-equipment-review.json"
    before = len(read(primary.log))
    primary.console("wawelauth names preview")
    wait(lambda: "server-equipment-review.json" in read(primary.log)[before:],
         "operator equipment preview", primary.process, 10)
    report = json.loads(output.read_text())
    groups = {tuple(row["files"]): row for row in report["legacy"]}
    require(len(groups) == 2 and not report["unknownUuidFiles"], "unexpected equipment files")
    require(groups[("Orphan.tfback",)]["status"] == "unmatched", "orphan backup claimed")
    row = groups[(NAME + ".baub", NAME + ".baubback")]
    require(row["existingUuidFiles"] == [ids[LOCAL] + ".baubback"], "incorrect UUID backup conflict")
    if imported:
        require(row["status"] == "ambiguous" and set(row["candidates"]) == set(ids.values()),
                "imported twins did not both match the legacy name")
    print("Equipment preview verified", "after import" if imported else "before approval")


def review_legacy(primary, actor, ids, names):
    # Simulate a pre-directory snapshot on this disposable world. Keep both player files and issuer bindings.
    require(all(player_file(primary, uid).is_file() for uid in ids.values()), "missing legacy player data")
    with closing(sqlite3.connect(primary.db.as_uri() + "?mode=rw", uri=True)) as db, db:
        deleted = db.executemany("DELETE FROM server_names WHERE profile_uuid = ? AND name = ?",
                                 [(uid, names[issuer]) for issuer, uid in ids.items()])
        require(deleted.rowcount == 2, "expected two fixture names")
    path = primary.db.parent / "server-names-review.json"
    players = player_file(primary, ids[LOCAL]).parent
    equipment = {}
    for name in (NAME + ".baub", NAME + ".baubback", ids[LOCAL] + ".baubback", "Orphan.tfback"):
        equipment[players / name] = name.encode("ascii")
        (players / name).write_bytes(equipment[players / name])
    # An operator can prepare the file while legacy name handling is still active.
    settings = primary.db.parent.parent / "server.json"
    enabled = settings.read_text()
    settings.write_text(json.dumps({**json.loads(enabled), "uniquePlayerNames": False}))
    with primary.running("preview"):
        require(not path.exists(), "legacy mode started a migration")
        preview_equipment(primary, ids, imported=False)
        require(path.is_file(), "missing operator name preview")
        require(not assignments(primary), "preview changed the directory")
    settings.write_text(enabled)
    with primary.running(2):
        require(not assignments(primary), "legacy names inferred before review")
        # Refresh the client view of the restarted server before testing its refusal.
        ping_local(actor, primary)
        expect_refusal(actor, primary, "Server name migration pending")
        require(not assignments(primary), "pending login claimed a legacy name")
        require(bindings(primary) == {uid: issuer for issuer, uid in ids.items()}, "legacy bindings changed")
    report = json.loads(path.read_text())
    approve_review(report, ids, names)
    path.write_text(json.dumps(report))
    print("Legacy login held for review, both assignments approved by UUID")
    return equipment


def paired_servers(root, args, first, dist):
    other = prepare(root, args, first, dist, "other")
    primary = prepare(root, args, first, dist, "primary")
    config = primary.root / "config/wawelauth"
    path = config / "server.json"
    path.write_text(json.dumps({**json.loads(path.read_text()), "uniquePlayerNames": True}))
    base = endpoint(other)
    fallback = {"name": OTHER, "apiRoot": base, "sessionServerUrl": base + "/sessionserver",
                "accountUrl": base + "/authserver", "servicesUrl": base}
    (config / "fallback-servers.json").write_text(json.dumps({"fallbackServers": [fallback]}))
    return primary, other


def join_twins(first, second, primary, other, base):
    ids = []
    for actor, issuer, server, name in ((first, LOCAL, primary, base), (second, OTHER, other, base + "_2")):
        identity = select(actor, primary, f"{base} OFF local {issuer} {other.port} single")
        require(identity == server.identity(base), "wrong provider")
        actor.action("join")
        actor.expect(name, 0, identity)
        ids.append(identity)
        print("Joined", name, identity)
    require(ids[0] != ids[1], "fixture UUIDs must differ")
    return ids


def replay(root, args, first, dist):
    primary, other = paired_servers(root, args, first, dist)
    settings = primary.root / "server.properties"
    properties = settings.read_text()
    plain = args.observer_injector is not None
    with other.running(1), ExitStack() as peers:
        clients = {OTHER if plain else LOCAL: first}
        issuers = {LOCAL: primary, OTHER: other}
        owner, suffix = (OTHER, LOCAL) if plain or args.fallback_first else (LOCAL, OTHER)
        names = {owner: NAME, suffix: NAME + "_2"}
        ids = {}
        for generation in (1, 3 if args.legacy_review else 2):
            # Crucible's whitelist command changes runtime state without reliably updating server.properties.
            settings.write_text(properties + ("white-list=true\n" if generation == 1 else "white-list=false\n"))
            if generation == 3:
                equipment = review_legacy(primary, clients[suffix], ids, names)
            with primary.running(generation):
                if args.automatic_scores and generation == 1:
                    automatic_scores.setup(primary)
                if generation == 3:
                    expected = {names[k]: ids[k] for k in clients}
                    require(assignments(primary) == expected, "approved names missing before rejoin")
                    preview_equipment(primary, ids, imported=True)
                    require(not (primary.db.parent / "server-names-review.json").exists(), "review reopened")
                if generation == 1:
                    clients[LOCAL if plain else OTHER] = peers.enter_context(
                        client(root / "second", args, primary.port if plain else None))
                order = (owner, suffix) if generation == 1 else (suffix, owner)
                for issuer in order:
                    actor = clients[issuer]
                    name = names[issuer]
                    if generation != 1 and not actor.plain:
                        ping_local(actor, primary)
                    if generation == 1 and actor.plain:
                        actor.action("observer twin")
                        ids[issuer] = primary.identity(NAME)
                    elif generation == 1:
                        picked = select(actor, primary, f"{NAME} OFF local {issuer} {other.port} single")
                        ids[issuer] = issuers[issuer].identity(NAME)
                        require(picked == ids[issuer], "picker UUID mismatch")
                    if actor.plain:
                        reason = f"This server calls you {name}. Install or update Wawel Auth to join with this name."
                        expect_refusal(actor, primary, reason)
                        check_owner(primary, ids[owner], ids[suffix])
                        print("Verified refusal on client without WA", name)
                        continue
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
                    actor.expect(name, 0 if generation == 1 else xp, ids[issuer])
                    if generation == 1:
                        primary.console(f"xp {xp}L {name}")
                        actor.expect(name, xp, ids[issuer])
                    print("Joined", issuer, name, ids[issuer], "XP", xp)
                require(len(set(ids.values())) == 2, "expected distinct UUIDs")
                if plain:
                    clients[owner].expect(NAME, MARKERS[owner][0], ids[owner])
                    wait(lambda: has_local_roster(primary.port, {NAME: ids[owner]}),
                         "original player alone", primary.process, 15)
                    leave(clients[owner], primary, NAME)
                    check_owner(primary, ids[owner], ids[suffix])
                    continue
                roster = {names[k]: ids[k] for k in clients}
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
                    for issuer, identity in ids.items():
                        observe(actor, "source " + identity, endpoint(issuers[issuer]) + "/sessionserver")
                        observe(actor, "skin " + identity, MARKERS[issuer][3])
                    actor.action(f"roster {ids[owner]} {ids[suffix]}")
                    observe(actor, "team " + ids[owner], "TwinRed", ("none",))
                    observe(actor, "team " + ids[suffix], "none")
                if generation == 1:
                    command = "minecraft:xp" if dist.name == "Crucible" else "xp"
                    target = clients[suffix]
                    before = MARKERS[suffix][0]
                    status = f"player {names[suffix]} {ids[suffix]} "
                    primary.console(f"{command} 1L {NAME}@{suffix}")
                    observe(target, "observe", status + str(before + 1), (status + str(before),))
                    clients[owner].expect(NAME, MARKERS[owner][0], ids[owner])
                    primary.console(f"{command} -1L {names[suffix]}")
                    observe(target, "observe", status + str(before), (status + str(before + 1),))
                    print("Confirmed qualified and assigned command targets")
                print("Both clients confirmed names, skins, providers and teams")
                if args.automatic_scores:
                    automatic_scores.exercise(primary, clients, ids, owner, suffix, generation)
                for issuer in order:
                    leave(clients[issuer], primary, names[issuer])
        if args.legacy_review:
            require(all(path.read_bytes() == data for path, data in equipment.items()), "equipment changed")
        if args.automatic_scores:
            automatic_scores.legacy_round_trip(primary, clients, ids, owner, suffix)


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--fallback-first", action="store_true", help="let the remote issuer claim the base name")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--automatic-scores", action="store_true",
                      help="verify health, death and kill criteria through PvP, respawn and restart")
    mode.add_argument("--observer-injector", type=lambda s: Path(s).resolve(strict=True),
                      help="require a client-visible refusal for a renamed player without WA")
    mode.add_argument("--legacy-review", action="store_true",
                      help="simulate an established world, approve its name review and rejoin")
    parser.set_defaults(mode="server-names", scores=None)
    run(parser.parse_args(), replay)
