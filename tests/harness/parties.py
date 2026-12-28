"""Live Better Questing party controls and GTNHLib team commands with two colliding profiles."""
import hashlib
from pathlib import Path
import shutil

from collisions import OTHER, leave, permission_result
from forge import CRUCIBLE, arguments, client, read, require, run, wait
from server_names import join_twins, paired_servers

NAME = "WawelTwinWWWWW"
BQ_SHA256 = "55cd922dd82b58870aee886135316ad76c485fa28555a65e00b6bda9f7d140b2"


def expect(c, action, wanted):
    def ready():
        state = c.action("party " + action)
        return state == wanted
    wait(ready, action + " " + wanted, c.process, 12)


def check_rows(rows, base_id, suffix_id):
    # A portrait identifies the row independently of the action bound to its button.
    entries = [row.split(":") for row in rows.split()]
    require(len(entries) == 2 and all(len(row) == 4 for row in entries), "missing party rows")
    expected = {base_id: NAME, suffix_id: NAME + "_2"}
    require({row[0] for row in entries} == set(expected), "wrong party portraits")
    require(entries[0][1].endswith("...") and entries[0][1] == entries[1][1], "labels did not collide")
    for portrait, _, stored, tooltip in entries:
        require(stored == portrait, "kick target does not match portrait")
        require(tooltip == expected[portrait], "missing full server name on kick button")


def parties(owner, member, base_id, suffix_id):
    owner.action("party create")
    expect(owner, "members", base_id)
    both = " ".join(sorted([base_id, suffix_id]))
    for target, actor, removal in [(f"{NAME}@{OTHER}", owner, "kick " + suffix_id),
                                   (NAME + "_2", member, "leave")]:
        owner.action("party invite " + target)
        expect(member, "invites", "1")
        member.action("party accept")
        for client in (owner, member):
            expect(client, "members", both)
            rows = client.action("party rows")
            print("Party rows", rows)
            check_rows(rows, base_id, suffix_id)
        actor.action("party " + removal)
        expect(owner, "members", base_id)
        expect(member, "members", "none")
    owner.action("party leave")
    expect(owner, "members", "none")
    for actor in (owner, member):
        actor.action("party close")
    print("Verified Better Questing invite, acceptance, clipped rows, kick and leave")


def teams(owner, member):
    before = owner.action("party team")
    other = member.action("party team")
    print("Initial GTNHLib teams", before, other)
    require(before.endswith(" OWNER") and other.endswith(" OWNER") and before != other, "missing solo teams")
    team = before.split()[0]
    sent, received = len(read(owner.output)), len(read(member.output))

    def invited():
        require(permission_result(read(owner.output)[sent:]) != "denied", "server denied /gtnhteam invite")
        return "has invited you to join" in read(member.output)[received:]

    owner.append(f"chat /gtnhteam invite {NAME}_2")
    wait(invited, "team invitation", member.process, 10)
    member.append("chat /gtnhteam accept")
    expect(member, "team", team + " MEMBER")
    for action, target, role in [("promote", f"{NAME}@{OTHER}", "OFFICER"), ("demote", NAME + "_2", "MEMBER")]:
        owner.append(f"chat /gtnhteam {action} {target}")
        expect(member, "team", team + " " + role)
        expect(owner, "team", before)
    owner.append(f"chat /gtnhteam kick {NAME}_2")
    wait(lambda: member.action("party team").endswith(" OWNER"), "new solo team", member.process, 10)
    require(member.action("party team") != before, "kicked player still in original team")
    expect(owner, "team", before)
    print("Verified GTNHLib invite, acceptance, promotion, demotion and kick")


def replay(root, args, first, dist):
    primary, other = paired_servers(root, args, first, dist)
    shutil.copyfile(args.better_questing, primary.root / "mods/BetterQuesting-3.10.1-GTNH.jar")
    if dist == CRUCIBLE:
        # Only in this disposable loopback world. Crucible gates all GTNHLib Brigadier commands
        # (including gtnhteam_admin) on the same class name before dispatching to the mod.
        with (primary.root / "permissions.yml").open("x") as permissions:
            permissions.write("com.gtnewhorizon.gtnhlib.brigadier.BrigadierCommandWrapper:\n  default: true\n")
        print("Enabled the shared GTNHLib command permission for the Crucible fixture")
    with other.running(1), primary.running(1), client(root / "second", args) as second:
        ids = join_twins(first, second, primary, other, NAME)
        teams(first, second)
        parties(first, second, *ids)
        leave(second, primary, NAME + "_2")
        leave(first, primary, NAME)


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--better-questing", required=True, type=lambda value: Path(value).resolve(strict=True))
    parser.set_defaults(mode="parties", scores=None)
    options = parser.parse_args()
    require(hashlib.sha256(options.better_questing.read_bytes()).hexdigest() == BQ_SHA256,
            "expected Better Questing 3.10.1-GTNH")
    options.extra_mods = (options.better_questing,)
    run(options, replay)
