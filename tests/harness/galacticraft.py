"""Exercise /gcinv with two same-name profiles on one real multiplayer client.

Use CodeChickenCore 1.5.3 and NEI 2.9.32. Galacticraft's inventory tab also
needs TConstruct 1.15.0-GTNH and Mantle 0.6.0 on the test client.
"""
import json
from pathlib import Path
import shutil

from collisions import LOCAL, NAME, OTHER, leave, select
from forge import arguments, read, receipt, require, run, wait
from inventory_saves import galacticraft_mods
from server_names import paired_servers

EMPTY = "empty/empty"
EQUIPPED = "mask/boots"
RESTORED = "Restored GC inventory slots of " + NAME


def action(actor, verb):
    actor.counter += 1
    actor.append(f"wagc {actor.counter} {verb}")
    return wait(lambda: receipt(read(actor.log), actor.counter), verb, actor.process, 10)


def observed(actor, expected):
    def ready():
        actual = action(actor, "read")
        require(actual in (EMPTY, EQUIPPED, "closed", "mask/empty", "empty/boots"), "unexpected gear " + actual)
        return actual == expected
    wait(ready, "synchronized Galacticraft slots " + expected, actor.process, 10)


def join(actor, primary, other, issuer, name):
    uid = select(actor, primary, f"{NAME} OFF local {issuer} {other.port}")
    require(uid == (primary if issuer == LOCAL else other).identity(NAME), "wrong provider")
    require(primary.identity(NAME) != other.identity(NAME), "expected distinct UUIDs")
    actor.action("join")
    actor.expect(name, 0, uid)
    print(issuer, uid, "joined as", name)


def check_assigned_names(actor, primary, other):
    # GC 3.4.41 replaces the client player factory. It must still use the server-assigned name.
    for issuer, name in ((LOCAL, NAME), (OTHER, NAME + "_2")):
        join(actor, primary, other, issuer, name)
        leave(actor, primary, name)


def open_inventory(actor, primary, other, issuer, expected):
    join(actor, primary, other, issuer, NAME)
    require(action(actor, "open") == "ok", "opening GC inventory failed")
    actor.append("wait 10")
    observed(actor, expected)
    print("Joined with", expected)


def disconnect(actor, server):
    require(action(actor, "close") == "ok", "closing GC inventory failed")
    leave(actor, server, NAME)


def command(actor, server, verb, expected):
    offset = len(read(server.log))
    server.console(f"gcinv {verb} {NAME}")
    if verb == "save":
        message = "Saving and clearing GC inventory slots of " + NAME
    elif expected == EMPTY:
        message = "had no saved GC inventory items."
    else:
        message = RESTORED
    wait(lambda: message in read(server.log)[offset:], "gcinv " + verb + " -> " + message, server.process, 10)
    actor.append("wait 5")
    observed(actor, expected)
    print("gcinv", verb, expected)


def equip_and_save(actor, primary):
    mask, boots = action(actor, "items").split()
    primary.console(f"give {NAME} {mask} 1")
    primary.console(f"give {NAME} {boots} 1 3")
    wait(lambda: action(actor, "equip") == "ok", "equip mask and thermal boots", actor.process, 12)
    # Reopen so a local prediction alone cannot pass this check.
    require(action(actor, "close") == "ok", "closing GC inventory failed")
    require(action(actor, "open") == "ok", "reopening GC inventory failed")
    observed(actor, EQUIPPED)
    command(actor, primary, "save", EMPTY)


def check_offline_restore(actor, primary, other):
    open_inventory(actor, primary, other, LOCAL, EMPTY)
    equip_and_save(actor, primary)
    disconnect(actor, primary)

    # A different assignment must leave the pending restore disarmed.
    primary.console(f"gcinv restore {NAME}_2")
    open_inventory(actor, primary, other, LOCAL, EMPTY)
    disconnect(actor, primary)
    offset = len(read(primary.log))
    primary.console(f"gcinv restore {NAME}")
    wait(lambda: "setting to restore GCInv on next login" in read(primary.log)[offset:],
         "offline restore scheduled", primary.process, 10)
    open_inventory(actor, primary, other, LOCAL, EQUIPPED)
    primary.console(f"gcinv clear {NAME}")
    observed(actor, EMPTY)
    disconnect(actor, primary)
    print("Only the assigned owner's offline restore was scheduled")


def replay(root, args, actor, dist):
    primary, other = paired_servers(root, args, actor, dist)
    for jar in args.extra_mods:
        shutil.copyfile(jar, primary.root / "mods" / jar.name)
    with other.running(1):
        if not args.reproduce:
            with primary.running("names"):
                check_assigned_names(actor, primary, other)
                check_offline_restore(actor, primary, other)
        # Same visible name, distinct UUIDs. An alias would mask name-keyed storage.
        settings = primary.root / "config/wawelauth/server.json"
        settings.write_text(json.dumps({**json.loads(settings.read_text()), "uniquePlayerNames": False}))
        with primary.running(1):
            open_inventory(actor, primary, other, LOCAL, EMPTY)
            equip_and_save(actor, primary)
            disconnect(actor, primary)
            open_inventory(actor, primary, other, OTHER, EMPTY)
            command(actor, primary, "restore", EQUIPPED if args.reproduce else EMPTY)
            disconnect(actor, primary)
            open_inventory(actor, primary, other, LOCAL, EMPTY)
            command(actor, primary, "restore", EMPTY if args.reproduce else EQUIPPED)
            if not args.reproduce:
                command(actor, primary, "save", EMPTY)
            disconnect(actor, primary)
        if args.reproduce:
            print("Reproduced name-only GC inventory transfer")
            return
        require((primary.root / "world/data/GCInv_savefile.dat").is_file(), "missing GC save on disk")
        with primary.running(2):
            open_inventory(actor, primary, other, OTHER, EMPTY)
            command(actor, primary, "restore", EMPTY)
            disconnect(actor, primary)
            require(RESTORED not in read(primary.log), "other provider received the pending save")
            open_inventory(actor, primary, other, LOCAL, EQUIPPED)
            require(read(primary.log).count(RESTORED) == 1, "expected one automatic restore")
            disconnect(actor, primary)
            print("Both items returned to the owner after restart")


if __name__ == "__main__":
    parser = arguments(__doc__)
    for mod in ("galacticraft", "core", "nei", "tconstruct", "mantle"):
        parser.add_argument("--" + mod, required=True, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--reproduce", action="store_true", help="pair with a WA build from before the Galacticraft patch to reproduce the transfer")
    parser.set_defaults(mode="galacticraft", scores=None)
    options = parser.parse_args()
    options.extra_mods = (*galacticraft_mods(options.galacticraft), options.core, options.nei,
                          options.tconstruct, options.mantle)
    run(options, replay)
