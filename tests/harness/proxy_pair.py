"""Two independent WA issuers and clients on a legacy proxy, with and without WA announcements."""
from contextlib import closing
from http.client import HTTPConnection
import json
import re
import sqlite3
import time

from forge import HOST, Server, client, prepare_server, read, require, wait
from plugin_forms import select
from proxy_fixture import Velocity, port


def publish_issuer(network, label, issuer):
    root = f"http://{HOST}:{issuer.port}/auth"
    with closing(HTTPConnection(HOST, issuer.port, timeout=15)) as http:
        http.request("GET", "/auth/")
        metadata = json.load(http.getresponse())
    key = "".join(line for line in metadata["signaturePublickey"].splitlines() if not line.startswith("-----"))
    (network.root / (label + ".issuer")).write_text("\n".join((issuer.root.name, root, key)))


def verified_texture(events, profile, issuer):
    # Each hasJoined signs a freshly timestamped texture. Compare the exact property seen by the proxy
    # with the backend, not a separate, earlier public profile lookup.
    matches = re.findall(r"WA verified (\S+) (\S+) (\S+) (\S+)", events)
    found = [(name, source, digest) for name, identity, source, digest in matches if identity == profile.identity]
    require(len(found) == 1 and found[0][:2] == (profile.name, issuer), "missing or wrong verified identity")
    require(re.fullmatch(r"[A-Za-z0-9+/]{43}=", found[0][2]), "invalid signed texture fingerprint")
    return found[0][2]


def check_sources(players, first):
    """Check both sides of a move, including the viewer who stayed on the old backend."""
    for actor, own, _ in players:
        for _, peer, issuer in players:
            expected = (f"http://{HOST}:{issuer.port}/auth/sessionserver"
                        if own.name in first and peer.name in first else "absent")
            wait(lambda: actor.action("source " + peer.identity) == expected,
                 f"{own.name}'s provider for {peer.name} to be {expected}", actor.process, 12)


def observe(players, stage, announced):
    from PIL import Image

    # The actual tab overlay and the lookup behind it must agree, in both directions.
    for actor, own, _ in players:
        _, peer, _ = next(row for row in players if row[0] is not actor)
        wait(lambda: actor.action("skin " + peer.identity) != "absent", "peer entity", actor.process)
        if announced:
            for query in ("skin", "face"):
                wait(lambda: actor.action(query + " " + peer.identity) == peer.color,
                     query + " on " + own.name, actor.process, 15)
        if own.original == peer.original:
            actor.action(f"roster {players[0][1].identity} {players[1][1].identity} {own.original}")
        actor.append("keybind tab on")
        actor.append("wait 45")
        actor.append("shot pair_" + stage + "_" + own.name)
        actor.append("keybind tab off")
        skin = actor.action("skin " + peer.identity)
        face = actor.action("face " + peer.identity)
        shot = actor.game / f"screenshots/harness_pair_{stage}_{own.name}.png"
        with Image.open(shot) as image:
            header = image.crop((0, 0, image.width, 90)).convert("RGB")
            colors = {bytes(rgb).hex(): count for count, rgb in header.getcolors(header.width * header.height)}
        print(stage, own.name, "sees", peer.name, "entity", skin, "TabFaces", face,
              "tab pixels", colors.get(peer.color, 0))
        require(colors.get(own.color, 0) >= 64, "own tab face absent")
        if announced:
            require(skin == face == peer.color and colors.get(peer.color, 0) >= 64, "missing remote skin")
        else:
            require(skin == face == "waiting" and peer.color not in colors, "unexpected remote skin")


def publish(network, profile, service):
    # Only the profile callback reads these files. The runner waits for it before staging another Jack.
    profile.publish(network.root)
    publish_issuer(network, profile.original, service)


def check_directory(network, admitted):
    path = network.data / "names.db" if hasattr(network, "data") else network.root / "fixture.db"
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as db:
        rows = db.execute("SELECT profile_uuid, issuer, original, name FROM server_names").fetchall()
    expected = [(p.identity, f"http://{HOST}:{issuer.port}/auth/sessionserver", p.original, p.name)
                for _, p, issuer in admitted]
    require(sorted(rows) == sorted(expected), "wrong saved proxy name assignments")


def overlap(network, first, second, players, arrive, active):
    from forwarding import verify_visit
    actor, profile, issuer = players[0]
    hold = network.root / ("hold-" + profile.identity)
    hold.touch()

    def observed(offset, event):
        return any(line.rstrip().endswith("WA fixture " + event) for line in read(network.log)[offset:].splitlines())

    def pause():
        if isinstance(network, Velocity):
            time.sleep(max(0, network.next_login - time.monotonic()))
        publish(network, profile, issuer)
        offset = len(read(network.log))
        actor.action("join")
        wait(lambda: observed(offset, "reserved Jack"),
             "pending Jack", network.process, 12)
        if isinstance(network, Velocity):
            network.next_login = time.monotonic() + 3
        return offset

    cancelled = pause()
    actor.action("canceljoin")
    wait(lambda: observed(cancelled, "cancelled Jack"),
         "proxy released the cancelled reservation", network.process, 12)
    require("WA fixture attached" not in read(network.log)[cancelled:], "cancelled login created a player")
    require(all("Forwarded " not in read(s.log) for s in (first, second)), "cancelled login reached Bukkit")
    check_directory(network, [])
    print("Verified cancellation before player creation and empty name directory")

    # Keep the first login pending while the second gets its suffix and reaches Bukkit.
    start = len(read(actor.output))
    offset = pause()
    arrive(players[1], first, join=True)
    check_directory(network, players[1:])
    require("WA fixture attached Jack " not in read(network.log)[offset:], "first reservation resumed too soon")
    before = len(read(first.log))
    hold.unlink()
    verify_visit(actor, network, first, profile, False, start, before, announced=True)
    active.add(profile.name)
    check_sources(players, active)
    check_directory(network, players)
    print("Verified overlapping logins, Jack_2 admitted before Jack")


def online_controls(network, first, second, row):
    actor, profile, issuer = row

    def empty():
        require(actor.action("observe") == "absent", "unexpected client world")
        require(all("Forwarded " not in read(server.log) for server in (first, second)), "unexpected backend admission")
        check_directory(network, [])

    # A real login with an issuer outside the configured set must stop before name reservation.
    restricted = network.root / "other-only"
    restricted.touch()
    actor.action("join")
    wait(lambda: actor.action("disconnect") != "waiting", "unconfigured issuer refusal", actor.process, 20)
    events = read(network.log)
    require("WA no matching issuer" in events and "WA fixture " not in events, "unexpected issuer result")
    restricted.unlink()
    empty()
    time.sleep(3)  # Respect Velocity's connection interval.

    # Hold the online profile event after successful verification, then cancel in the actual client.
    hold = network.root / "hold-online"
    hold.touch()
    actor.action("join")
    wait(lambda: "WA online profile paused" in read(network.log), "verified profile pause", network.process, 12)
    verified_texture(read(network.log), profile, issuer.root.name)
    actor.action("canceljoin")
    hold.unlink()
    wait(lambda: "WA expired 1" in read(network.log), "abandoned reservation expiry", network.process, 20)
    events = read(network.log)
    require("WA fixture attached" not in events, "cancelled profile was attached")
    empty()
    print("Verified unconfigured issuer refusal and cancelled online login before admission")
    return len(events)


def replay(root, args, network, first, second, issuer, c):
    from forwarding import issue_profile, visit
    other = Server(root / "other", args.java, port(), "local", issuer.distribution)
    prepare_server(args.runtime, other.root, other.port, c.game / "mods", "local", issuer.distribution)
    with other.running(1), client(root / "viewer", args) as viewer:
        players = []
        active = set()

        def arrive(row, target, join=False):
            actor, profile, service = row
            if join and not args.online:
                publish(network, profile, service)
            allowed = args.online and service is issuer and target is first
            visit(actor, network, target, profile, allowed, join, announced=target is first,
                  issuer=service.root.name if args.online else None)
            if target is first:
                active.add(profile.name)
            else:
                active.discard(profile.name)
            check_sources(players, active)

        def disconnect_all():
            for actor, profile, _ in players:
                leave(actor, profile, network)
                active.remove(profile.name)
                check_sources(players, active)

        if args.online:
            for service in (issuer, other):
                publish_issuer(network, service.root.name, service)
        overlap_test = args.same_name and not args.online
        with network.running(1):
            names = ("Jack", "Jack_2") if args.same_name else ("WaAlpha", "WaBeta")
            for actor, expected, service in ((c, names[0], issuer), (viewer, names[1], other)):
                name = "Jack" if args.same_name else expected
                select(actor, network, name)
                profile = issue_profile(actor, service, name, assigned=expected)
                players.append((actor, profile, service))
                actor.append("guiscale 2")
                actor.append("resize 854 480")

            require(players[0][1].identity != players[1][1].identity, "issuers returned the same UUID")

            if args.online:
                (first.root / "fixture-grant").write_text(players[0][1].identity)
                network.login_offset = online_controls(network, first, second, players[0])
                if args.admission:
                    from backend_admission import refusals
                    network.login_offset = refusals(network, first, second, players[0], check_directory)
            if overlap_test:
                overlap(network, first, second, players, arrive, active)
            else:
                for row in players:
                    arrive(row, first, join=True)
            observe(players, "joined", True)
            if args.admission:
                from backend_admission import failed_switch
                failed_switch(network, second, players[1])
                check_sources(players, active)
            for row in players:
                arrive(row, second)
            observe(players, "silent", False)
            for row in players:
                arrive(row, first)
            observe(players, "returned", True)
            disconnect_all()
            events = read(network.log)[network.login_offset:] if args.online else read(network.log)

        check_directory(network, players)
        with network.running(2):
            check_directory(network, players)
            reconnect = players[::-1] if args.same_name else players
            for row in reconnect:
                arrive(row, first, join=True)
            observe(players, "reconnected", True)
            disconnect_all()
            events += "\n" + read(network.log)
        check_directory(network, players)
        print("Verified assignments across proxy process restart")
        # Each pair arrives separately and leaves separately. No sends to the silent or empty backend.
        updates = [line.split("WA announcement ", 1)[1].strip() for line in events.splitlines()
                   if "WA announcement " in line]
        require(updates == ["first 1", "first 2", "first 1"] * 3, f"unexpected announcements: {updates}")
        verify_lifecycle(events, [p for _, p, _ in players], [p.name for _, p, _ in reconnect],
                         overlap_test=overlap_test, first_saved=args.admission)
        if args.admission:
            from backend_admission import check_order
            check_order(events, first, second, players)
        if args.online:
            require(not list(network.root.glob("*.profile")), "staged profile in online fixture")
            require(events.count("WA verified ") == 4, "expected four online verifications")
            for _, profile, _ in players:
                for backend in (first, second):
                    save = backend.root / "world/playerdata" / (profile.identity + ".dat")
                    wait(save.is_file, "online UUID player save", backend.process)
            print("Verified four online logins, per-UUID permission and separate saves on each backend")
        print("Verified one admission per identity, backend rosters, transfers, disconnect and reconnect")


def verify_lifecycle(events, profiles, reconnect, *, overlap_test=False, first_saved=False):
    names = [p.name for p in profiles]
    identities = {p.name: p.identity for p in profiles}
    expected = []
    if overlap_test:
        # The first reservation stays pending until the second player has joined.
        expected.extend([f"reserved {names[0]}", f"cancelled {names[0]}", f"reserved {names[0]}"])
    for count, name in enumerate(reversed(names) if overlap_test else names, 1):
        if not overlap_test or name != names[0]:
            expected.append(f"reserved {name}")
        expected.append(f"attached {name} {identities[name]}")
        if not first_saved or name != names[0]:
            expected.append(f"saved {name} true")
        expected.append(f"joined {name} first {count}")
    for target in ("second", "first"):
        expected.extend(f"joined {name} {target} {count}" for count, name in enumerate(names, 1))
    expected.extend(f"left {name}" for name in names)
    for count, name in enumerate(reconnect, 1):
        expected.extend([f"reserved {name}", f"attached {name} {identities[name]}", f"joined {name} first {count}"])
    expected.extend(f"left {name}" for name in names)
    actual = [line.split("WA fixture ", 1)[1].strip() for line in events.splitlines() if "WA fixture " in line]
    require(actual == expected, f"unexpected reservation lifecycle: {actual}")


def leave(actor, profile, network):
    offset = len(read(network.log))
    actor.action("leave")
    wait(lambda: any(line.rstrip().endswith("WA fixture left " + profile.name)
                     for line in read(network.log)[offset:].splitlines()),
         "proxy disconnect for " + profile.name, network.process)
