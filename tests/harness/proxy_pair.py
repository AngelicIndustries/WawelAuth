"""Two independent WA issuers and clients on a legacy proxy, with and without WA announcements."""
from contextlib import closing
from http.client import HTTPConnection
import json

from PIL import Image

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


def announce(network, players):
    network.console("wafixture")
    for actor, _, _ in players:
        for _, profile, issuer in players:
            endpoint = f"http://{HOST}:{issuer.port}/auth/sessionserver"
            wait(lambda: actor.action("source " + profile.identity) == endpoint,
                 "provider for " + profile.name, actor.process, 12)


def observe(players, stage, announced):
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


def check_transfer(network, target, players):
    from forwarding import visit
    for actor, profile, _ in players:
        visit(actor, network, target, profile, False, False)
        for _, peer, _ in players:
            require(actor.action("source " + peer.identity) == "absent", "stale provider after transfer")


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
            visit(actor, network, first, profile, False, True)
        observe(players, "bare", False)
        announce(network, players)
        observe(players, "announced", True)
        check_transfer(network, second, players)
        observe(players, "silent", False)
        announce(network, players)
        observe(players, "restored", True)
        check_transfer(network, first, players)
        announce(network, players)
        for actor, profile, _ in players:
            leave(actor, profile, network, players)
        # Reclaim the same persistent names on fresh connections, without a second store write.
        for actor, profile, _ in players:
            visit(actor, network, first, profile, False, True)
        announce(network, players)
        for actor, profile, _ in players:
            leave(actor, profile, network, players)
        events = read(network.log)
        for index, (_, profile, _) in enumerate(players, 1):
            name = profile.name
            expected = [f"reserved {name}", f"saved {name} true", f"joined {name} first {index}",
                        f"joined {name} second {index}", f"joined {name} first {index}", f"left {name}",
                        f"reserved {name}", f"joined {name} first {index}", f"left {name}"]
            actual = [line.split("WA fixture ", 1)[1].strip() for line in events.splitlines()
                      if "WA fixture " in line and name in line]
            require(actual == expected, f"unexpected reservation lifecycle for {name}: {actual}")
        print("Verified one admission per identity, backend rosters, transfers, disconnect and reconnect")


def leave(actor, profile, network, players):
    offset = len(read(network.log))
    actor.action("leave")
    wait(lambda: "WA fixture left " + profile.name in read(network.log)[offset:],
         "proxy disconnect for " + profile.name, network.process)
    for _, peer, _ in players:
        wait(lambda: actor.action("source " + peer.identity) == "absent", "disconnect cleanup", actor.process)
