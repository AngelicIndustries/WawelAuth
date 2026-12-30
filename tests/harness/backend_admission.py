"""Temporary certificates and observations for guarded proxy replays."""
from pathlib import Path
import shutil
import subprocess
import sys
import time

from fixture_network import BACKENDS, OTHER, PROXY
from forge import HOST, read, require, wait
from proxy_fixture import port


def provision(root, split_hosts, *, rotate=False):
    tool = Path(__file__).resolve().parents[2] / "tools/proxy/admission.py"
    command = [sys.executable, "-B", tool]
    endpoint = ["--days", "1", "--proxy", PROXY, "--port", str(port())]
    peers = {name: f"{name}={ip if split_hosts else HOST}" for name, ip in BACKENDS.items()}
    signing = ["--ephemeral"]
    if rotate:
        ca = root / "ca"
        subprocess.run([*command, "init", ca], check=True)
        signing = ["--ca", ca]
        # Only the second destination and the proxy receive new leaves.
        subprocess.run([*command, "issue", root / "next", *signing, *endpoint, peers["second"]], check=True)
    subprocess.run([*command, "issue", root / "tls", *signing, *endpoint, *peers.values()], check=True)
    if rotate:
        shutil.rmtree(ca)


def configure(server):
    root = server.root
    shutil.move(root.parent / "tls" / root.name, root / "admission")
    server.jvm_args += ("-Dwawelauth.proxyAdmission=admission",)
    if root.name == "proxy":
        server.jvm_args += (f"-Dfixture.admissionBind={PROXY}",)
    else:
        server.jvm_args += ("-Dwawelauth.proxyBackend=true",)


def check_peers(first, second):
    from server_status import status_packets

    for server in (first, second):
        require(len(status_packets(server.port, False, address=server.host, source=PROXY)) == 1, "configured peer refused")
        try:
            status_packets(server.port, False, address=server.host, source=OTHER)
        except (EOFError, ConnectionResetError):
            continue
        raise RuntimeError("unconfigured peer accepted")
    print("Verified proxy-only game sockets on two distinct backend addresses")


def refusals(network, first, second, row, check_directory):
    actor, profile, _ = row
    for control, committed in (("admission-veto", False), ("drop-before-commit", False), ("admission-lost-ack", True)):
        offset = len(read(network.log))
        backend = len(read(first.log))
        flag = network.root / control
        flag.touch()
        hold = network.root / "hold-commit"
        if committed:
            hold.touch()
        actor.action("join")
        if committed:
            wait(lambda: "WA awaiting commit " + profile.name in read(network.log)[offset:],
                 "delayed acknowledgement", network.process, 15)
            first.console("say WA_tick_while_pending")
            wait(lambda: "WA_tick_while_pending" in read(first.log)[backend:],
                 "game tick while commit pending", first.process, 1.4)
            hold.unlink()
            print("Verified server commands still run while confirmation is paused")
        dropped = control == "drop-before-commit"
        wait(lambda: actor.action("disconnect") != "waiting",
             control + " refusal", actor.process, 20)
        wait(lambda: "WA fixture left " + profile.name in read(network.log)[offset:],
             "release on " + control, network.process, 10)
        flag.unlink()
        network.expected_refusals += 1
        events = read(network.log)[offset:]
        require("WA request " + profile.name + " first " in events, "missing backend confirmation request")
        require(events.count("WA fixture saved ") == int(committed), "incorrect durable write count")
        require("WA fixture joined" not in events, "published a refused player")
        if dropped:
            require("WA dropping client before commit " + profile.name in events, "missing early disconnect")
        else:
            require("[Backend] Refused before player data" in read(first.log)[backend:], "missing refusal")
            require("Could not confirm your login with the proxy" in actor.action("disconnect"), "wrong refusal")
        check_directory(network, [row] if committed else [])
        time.sleep(3)
        for server in (first, second):
            log = read(server.log)
            require("[Backend] Dimension " + profile.name + " read" not in log, "early read before ownership")
            require("[Backend] Loading data" not in log and "Forwarded " not in log, "refused login entered world")
            require(not (server.root / "world/playerdata" / (profile.identity + ".dat")).exists(),
                    "refused login saved an empty player")
        print("Verified", control, "before world access, saved owners", int(committed))
    return len(read(network.log))


def failed_switch(network, second, row):
    actor, profile, _ = row
    offset = len(read(network.log))
    backend = len(read(second.log))
    flag = network.root / "admission-veto"
    flag.touch()
    network.console(f"send {profile.name} second")
    wait(lambda: "[Backend] Refused before player data" in read(second.log)[backend:],
         "failed switch", second.process, 12)
    wait(lambda: "WA cancelled switch " + profile.name + " second" in read(network.log)[offset:],
         "failed switch cleanup", network.process, 10)
    flag.unlink()
    network.expected_refusals += 1
    events = read(network.log)[offset:]
    require("WA fixture joined" not in events and "WA fixture left" not in events, "lost original backend")
    require("[Backend] Dimension" not in read(second.log)[backend:], "failed transfer read a save")
    require(not (second.root / "world/playerdata" / (profile.identity + ".dat")).exists(),
            "failed transfer saved a player")
    actor.expect(profile.name, 0, profile.identity)
    print("Verified refusal on switch kept the original roster and world")


def dimension_checks(log, player):
    """The Forge hello asks for a dimension even on a new player. Only existing owners may perform that read."""
    checks = []
    for line in log.splitlines():
        for marker, state in ((f"Inspected {player} NEW", "new"), (f"Inspected {player} RETURNING", "known"),
                              (f"Dimension {player} skipped", "skipped"), (f"Dimension {player} read", "read")):
            if line.endswith("[Backend] " + marker):
                checks.append(state)
        if f"[Backend] Admitted {player} " in line:
            checks.append("admitted")
    return checks


def check_order(events, first, second, players, *, injected_faults=True):
    for name, count in (("first", 3), ("second", 1)):
        log = read((first if name == "first" else second).log)
        require("[Backend] Ready for proxy admission" in log, "missing backend guard")
        for _, profile, _ in players:
            player = profile.name
            commits = f"WA committed {player} {name}"
            if injected_faults:
                require(events.count(commits) == count, "wrong confirmation count for " + player)
            checks = dimension_checks(log, player)
            # The first identity had a dropped client and a lost acknowledgement before the first successful visit.
            prior = injected_faults and name == "first" and profile is players[0][1]
            expected = ["new", "skipped"] * 2 if prior else []
            for visit in range(count):
                new = name == "first" and not prior and visit == 0
                expected.extend(["new", "skipped"] if new else ["known", "read"])
                expected.append("admitted")
            require(checks == expected, f"wrong dimension order for {player} on {name}: {checks}")
            stages = (f"[Backend] Admitted {player} ", f"[Backend] Loading data for {player}", f"Forwarded {player} ")
            actual = [i for line in log.splitlines() for i, text in enumerate(stages)
                      if (line.endswith(text) if i == 1 else text in line)]
            require(actual == [0, 1, 2] * count, f"backend order for {player} on {name}: {actual}")
    print("Confirmed dimension checks, then durable admission before player load and Bukkit join")
