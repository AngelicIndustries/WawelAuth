"""Vanilla health, death and kill criteria on the same two assigned players across restart."""
import json
import re

from collisions import MARKERS, NAME, leave, observe, ping_local, server_score
from forge import CRUCIBLE, read, require, wait

VICTIM = NAME + "_2"
CRITERIA = {"WaHealth": "health", "WaDeaths": "deathCount", "WaKills": "playerKillCount",
            "WaTotal": "totalKillCount", "WaStat": "stat.deaths"}


def command(primary, line):
    primary.console(("minecraft:" if primary.distribution == CRUCIBLE else "") + line)


def setup(primary):
    command(primary, "gamerule naturalRegeneration false")
    command(primary, "gamerule keepInventory true")
    for objective, criterion in CRITERIA.items():
        command(primary, f"scoreboard objectives add {objective} {criterion}")
    for slot, objective in (("belowName", "WaHealth"), ("sidebar", "WaKills"), ("list", "WaDeaths")):
        command(primary, f"scoreboard objectives setdisplay {slot} {objective}")


def rows(kills, health):
    # An untouched counter has no entry. Treating missing as zero hides misdirected updates.
    attacker = {"WaPoints": 37, "WaHealth": health}
    victim = {"WaPoints": 9, "WaHealth": 20}
    if kills:
        attacker.update(WaKills=kills, WaTotal=kills)
        victim.update(WaDeaths=kills, WaStat=kills)
    return {NAME: attacker, VICTIM: victim}


def server_row(log, name):
    header = re.search(rf"Showing (\d+) tracked objective\(s\) for {re.escape(name)}:", log)
    if not header:
        return None
    body = log[header.end():].split(" tracked objective(s) for ", 1)[0]
    scores = re.findall(r"- (Wa\w+): (-?\d+) \(\1\)", body)
    if len(scores) < int(header[1]):
        return None
    values = {key: int(value) for key, value in scores}
    require(len(scores) == len(values) == int(header[1]), "duplicate or unexpected scoreboard entries")
    return values


def verify(primary, viewers, expected):
    for name, row in expected.items():
        pos = len(read(primary.log))
        command(primary, "scoreboard players list " + name)
        found = wait(lambda: server_row(read(primary.log)[pos:], name), "scores for " + name, primary.process, 6)
        require(found == row, f"{name} server scores {found}, expected {row}")
    # Vanilla only sends displayed objectives. Switch two slots to check snapshots and live updates.
    for objectives in (("WaKills", "WaDeaths", "WaHealth"), ("WaTotal", "WaStat"), ("WaKills", "WaDeaths")):
        if len(objectives) == 2:
            for slot, objective in zip(("sidebar", "list"), objectives):
                command(primary, f"scoreboard objectives setdisplay {slot} {objective}")
        for actor in viewers:
            for name, row in expected.items():
                values = " ".join(str(row.get(key, "none")) for key in objectives)
                observe(actor, f"score {name} " + " ".join(objectives), values, ("absent",))
    print("Verified automatic scores on server and", len(viewers), "client(s)", expected)


def exercise(primary, clients, ids, owner, suffix, generation):
    attacker, victim = clients[owner], clients[suffix]
    previous = generation - 1
    verify(primary, clients.values(), rows(previous, 14 if previous else 20))
    # Let vanilla spawn protection expire before instant damage. The world is flat and has no mobs.
    command(primary, f"tp {NAME} 0 4 0")
    command(primary, f"tp {VICTIM} 0 4 2")
    # Keep the respawn inside entity tracking range for both this round and the next login.
    command(primary, f"spawnpoint {VICTIM} 0 4 2")
    attacker.append("wait 70")
    attacker.expect(NAME, MARKERS[owner][0], ids[owner])
    command(primary, f"effect {NAME} 7 1 0")
    health = 20 - 6 * generation
    observe(attacker, f"score {NAME} WaHealth", str(health), (str(health + 6),))
    verify(primary, clients.values(), rows(previous, health))
    command(primary, f"effect {NAME} 5 15 24")
    attacker.append("wait 10")
    attacker.action("duel " + ids[suffix])
    observe(victim, f"score {VICTIM} WaDeaths", str(generation), (str(previous) if previous else "none",))
    victim.append("wait 30")  # The vanilla death screen enables Respawn after 20 ticks.
    victim.action("respawn")
    victim.expect(VICTIM, MARKERS[suffix][0], ids[suffix])
    observe(attacker, f"score {VICTIM} WaHealth", "20", ("0",))
    verify(primary, clients.values(), rows(generation, health))
    observe(attacker, "skin " + ids[suffix], MARKERS[suffix][3])
    attacker.action(f"roster {ids[owner]} {ids[suffix]}")


def legacy_round_trip(primary, clients, ids, owner, suffix):
    # A profile returning under its original name must take all scores with it, including read-only health.
    path = primary.root / "config/wawelauth/server.json"
    config = path.read_text()
    path.write_text(json.dumps({**json.loads(config), "uniquePlayerNames": False}))
    final = rows(2, 8)
    with primary.running(3):
        for issuer, previous_name in ((suffix, VICTIM), (owner, NAME), (suffix, VICTIM)):
            actor = clients[issuer]
            ping_local(actor, primary)
            actor.action("join")
            actor.expect(NAME, MARKERS[issuer][0], ids[issuer])
            server_score(primary, VICTIM, "none")
            verify(primary, [actor], {NAME: final[previous_name]})
            leave(actor, primary, NAME)
    # Save with the original owner's row displaced, then reload it under its assigned name.
    path.write_text(config)
    with primary.running(4):
        for issuer, name in ((owner, NAME), (suffix, VICTIM)):
            actor = clients[issuer]
            ping_local(actor, primary)
            actor.action("join")
            actor.expect(name, MARKERS[issuer][0], ids[issuer])
        verify(primary, clients.values(), final)
        for issuer, name in ((owner, NAME), (suffix, VICTIM)):
            leave(clients[issuer], primary, name)
    print("Verified hidden score restoration across legacy mode and restart")
