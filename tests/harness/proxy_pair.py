"""Two independent WA issuers and clients on a legacy proxy, with and without WA announcements."""
from contextlib import closing
from http.client import HTTPConnection
import json

from forge import HOST, Server, client, prepare_server, read, require, wait
from plugin_forms import select
from proxy_fixture import port


def publish_issuer(network, profile, issuer):
    root = f"http://{HOST}:{issuer.port}/auth"
    with closing(HTTPConnection(HOST, issuer.port, timeout=15)) as http:
        http.request("GET", "/auth/")
        metadata = json.load(http.getresponse())
    key = "".join(line for line in metadata["signaturePublickey"].splitlines() if not line.startswith("-----"))
    (network.root / (profile.name + ".issuer")).write_text("\n".join((issuer.root.name, root, key)))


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


def replay(root, args, network, first, second, issuer, c):
    from forwarding import issue_profile, visit
    other = Server(root / "other", args.java, port(), "local", issuer.distribution)
    prepare_server(args.runtime, other.root, other.port, c.game / "mods", "local", issuer.distribution)
    with other.running(1), client(root / "viewer", args) as viewer:
        players = []
        for actor, name, service in ((c, "WaAlpha", issuer), (viewer, "WaBeta", other)):
            select(actor, network, name)
            profile = issue_profile(actor, service, name)
            profile.publish(network.root)
            publish_issuer(network, profile, service)
            players.append((actor, profile, service))
            actor.append("guiscale 2")
            actor.append("resize 854 480")

        active = set()

        def arrive(row, target, join=False):
            actor, profile, _ = row
            visit(actor, network, target, profile, False, join, announced=target is first)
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

        for row in players:
            arrive(row, first, join=True)
        observe(players, "joined", True)
        for row in players:
            arrive(row, second)
        observe(players, "silent", False)
        for row in players:
            arrive(row, first)
        observe(players, "returned", True)
        disconnect_all()
        for row in players:
            arrive(row, first, join=True)
        observe(players, "reconnected", True)
        disconnect_all()
        events = read(network.log)
        # Each pair arrives separately and leaves separately. No sends to the silent or empty backend.
        updates = [line.split("WA announcement ", 1)[1].strip() for line in events.splitlines()
                   if "WA announcement " in line]
        require(updates == ["first 1", "first 2", "first 1"] * 3, f"unexpected announcements: {updates}")
        for index, (_, profile, _) in enumerate(players, 1):
            name = profile.name
            expected = [f"reserved {name}", f"saved {name} true", f"joined {name} first {index}",
                        f"joined {name} second {index}", f"joined {name} first {index}", f"left {name}",
                        f"reserved {name}", f"joined {name} first {index}", f"left {name}"]
            actual = [line.split("WA fixture ", 1)[1].strip() for line in events.splitlines()
                      if "WA fixture " in line and name in line]
            require(actual == expected, f"unexpected reservation lifecycle for {name}: {actual}")
        print("Verified one admission per identity, backend rosters, transfers, disconnect and reconnect")


def leave(actor, profile, network):
    offset = len(read(network.log))
    actor.action("leave")
    wait(lambda: "WA fixture left " + profile.name in read(network.log)[offset:],
         "proxy disconnect for " + profile.name, network.process)
