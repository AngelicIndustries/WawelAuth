"""Real vanilla, OpenMods and Dimensional Doors commands with two namesakes."""
import shutil
from pathlib import Path

from collisions import LOCAL, NAME, OTHER, leave, observe
from forge import arguments, client, read, require, run, wait
from server_names import join_twins, paired_servers


def reply(server, command, expected):
    start = len(read(server.log))
    server.console(command)
    wait(lambda: expected in read(server.log)[start:], command + " -> " + expected, server.process, 10)


def moved(server, coordinate, luck):
    # Use a radius selector to read the state at the destination after the client sends /dd-tp.
    selector = f"@p[x={coordinate},y=4,z={coordinate},r=3]"
    start = len(read(server.log))

    def arrived():
        if f"Player {selector} luck: {luck}" in read(server.log)[start:]:
            return True
        server.console("luck " + selector)
        return False

    wait(arrived, "teleport to " + selector, server.process, 10)


def commands(server, first, second, ids):
    owner = f"{NAME}@{LOCAL}"
    guest = f"{NAME}@{OTHER}"
    suffix = NAME + "_2"
    for actor, target, name, amount, identity in (
            (first, owner, NAME, 7, ids[0]), (second, guest, suffix, 19, ids[1])):
        server.console(f"xp {amount}L {target}")
        actor.expect(name, amount, identity)
        server.console(f"luck {target} {amount}")
        reply(server, "luck " + name, f"Player {name} luck: {amount}")
    reply(server, "luck Nobody", "That player cannot be found")
    print("Verified XP and luck against both assigned names")

    missing = NAME + "@Missing.Provider"
    for command in ("xp 1L", "luck", "spreadplayers 12 12 0 1 false", "kick", "ban-ip"):
        reply(server, f"{command} {missing}", f"No online player matches '{missing}'.")

    reply(server, f"op {NAME}", "Opped " + NAME)
    reply(server, f"spreadplayers 12 12 0 1 false {guest}", "Successfully spread 1 players")
    moved(server, 12, 19)
    first.append(f"chat /dd-tp {guest} 24 4 24")
    moved(server, 24, 19)
    first.append(f"chat /dd-tp {NAME} -24 4 -24")
    moved(server, -24, 7)
    start = len(read(first.output))
    first.append(f"chat /dd-tp {missing} 0 4 0")
    wait(lambda: f"[CHAT] No online player matches '{missing}'." in read(first.output)[start:],
         "dd-tp missing provider", first.process, 10)
    moved(server, -24, 7)
    print("Verified spreadplayers and both forms of dd-tp")

    server.console(f"kick {guest} WA command target")
    observe(second, "disconnect", "WA command target")
    for command in ("xp 1L", "luck", "kick"):
        reply(server, f"{command} {guest}", f"No online player matches '{guest}'.")
    reply(server, "luck " + NAME, f"Player {NAME} luck: 7")
    first.expect(NAME, 7, ids[0])
    print("Verified kick and no fallback for unknown or offline targets")


def replay(root, args, first, dist):
    primary, other = paired_servers(root, args, first, dist)
    for jar in args.extra_mods:
        shutil.copyfile(jar, primary.root / "mods" / jar.name)
    with other.running(1), primary.running(1), client(root / "second", args) as second:
        ids = join_twins(first, second, primary, other, NAME)
        commands(primary, first, second, ids)
        leave(first, primary, NAME)


if __name__ == "__main__":
    parser = arguments(__doc__)
    for mod in ("openblocks", "openmods", "dimdoors"):
        parser.add_argument("--" + mod, required=True, type=lambda value: Path(value).resolve(strict=True))
    parser.set_defaults(mode="command-targets", scores=None)
    options = parser.parse_args()
    options.extra_mods = (options.openblocks, options.openmods, options.dimdoors)
    run(options, replay)
