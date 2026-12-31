"""Focused mod set for real players crossing between two Crucible worlds."""
import gzip
import hashlib
import shutil

from dedicated import install_probe
from forge import read, require, wait
from galacticraft import EMPTY, EQUIPPED, action, observed
from region_owners import Tags

MODS = {
    "Galacticraft-3.4.41-GTNH.jar": "32489c155276596798011f15f27b5ba52fa32272b7065d9707209a10f19a4888",
    "EnderStorage-1.8.9.jar": "723343fb0893c940c5962212faf03d876667a98848898d275c578d15ff73508c",
    "CodeChickenCore-1.5.3.jar": "95f40043e641c6a68b0055b11df956c3e10770f50a79d7a80fd83a065ec80594",
    "Mantle-0.6.0.jar": "006635114d51dbdb1c1c1fd8742fba0ba209b975f6b3a1dc6ef1365d286f6e01",
    "NotEnoughItems-2.9.32-GTNH.jar": "3399e9db02cb0e655c35ff4e8fe305449fa73a8a8a8afc0a41aaf717ef9ecec0",
    "TConstruct-1.15.0-GTNH.jar": "a646aa3e73f6467e69fd20f9371254f6a1af8e67cf9693871c899c8bbacf53e2",
}


def jars(folder):
    for name, digest in MODS.items():
        path = folder / name
        require(hashlib.sha256(path.read_bytes()).hexdigest() == digest, "wrong mod build " + name)
        yield path


def install(server, args, index, seed):
    for path in jars(args.world_mods):
        shutil.copyfile(path, server.root / "mods" / path.name)
    install_probe(server.root, args, server, "WorldTransferProbe")
    (server.root / "wa-world-step").write_text(("seed" if seed else "read") + " " + str(index))
    if args.orbit:
        (server.root / "wa-orbit").touch()


def station_key(markers):
    owner, = (name for name, row in markers.items() if row[3])
    return owner, 901 if owner == "Jack" else 902


def destination(profile, markers):
    owner, station_id = station_key(markers)
    return station_id if profile.name == owner else 0


def check_dimension(actor, server, offset, profile, dimension):
    marker = {0: 0, 901: 57, 902: 133}[dimension]
    expected = f"{dimension}/{dimension}/{marker}"
    line = f"WA_DIM {profile.identity} {dimension}\n"
    wait(lambda: line in read(server.log)[offset:], line.strip(), server.process, 25)
    last = None

    def arrived():
        nonlocal last
        last = action(actor, "dimension")
        return last == expected

    try:
        wait(arrived, "entity/world/marker " + expected, actor.process, 20)
    except TimeoutError as error:
        raise TimeoutError(f"{error}, last client state {last}") from error
    print("Verified dimension", server.root.name, profile.name, expected)


def launch(actor, server, profile, markers):
    dimension = destination(profile, markers)
    if not dimension or not (server.root / "wa-orbit").is_file():
        return
    # Leave the owner in creative to prevent suffocation while the second client transfers.
    offset = len(read(server.log))
    server.console("gamemode 1 " + profile.name)
    (server.root / "wa-launch").touch()
    check_dimension(actor, server, offset, profile, dimension)


def check_join(actor, server, offset, profile, markers):
    if not (server.root / "wa-world-step").is_file():
        return
    # The server probe reads the actual logged-in profile. Use the expected profile and
    # world here, independently of the server's choice of channel.
    xp, item, _, owner = markers[profile.name]
    station, station_id = station_key(markers)
    expected = f"WA_WORLD {profile.identity} {profile.name} {station} {str(owner).lower()} {item} {xp}"
    wait(lambda: expected + "\n" in read(server.log)[offset:], expected, server.process, 12)
    print("Verified station and channel", server.root.name, profile.name, station, item, xp)
    seed = (server.root / "wa-world-step").read_text().startswith("seed")
    orbit = (server.root / "wa-orbit").is_file()
    if orbit:
        check_dimension(actor, server, offset, profile, 0 if seed else destination(profile, markers))
    if not seed or orbit:
        wait(lambda: action(actor, "stations") == str([station_id]),
             f"only station {station_id} on {profile.name}'s client", actor.process, 10)
        print("Verified client station", profile.name, station_id)
    require(action(actor, "open") == "ok", "opening Galacticraft inventory failed")
    actor.append("wait 10")
    observed(actor, EQUIPPED if owner and not seed else EMPTY)
    if seed and owner:
        mask, boots = action(actor, "items").split()
        server.console(f"give {profile.name} {mask} 1")
        server.console(f"give {profile.name} {boots} 1 3")
        wait(lambda: action(actor, "equip") == "ok", "equip mask and boots", actor.process, 12)
        require(action(actor, "close") == "ok" and action(actor, "open") == "ok", "reopening inventory failed")
        observed(actor, EQUIPPED)
    require(action(actor, "close") == "ok", "closing Galacticraft inventory failed")
    print("Verified Galacticraft gear", profile.name, EQUIPPED if owner else EMPTY)


def check_plan(rows, markers, players):
    ids = {p.name: p.identity for _, p, _ in players}
    owner, station_id = station_key(markers)
    expected = [(f"spacestation_{station_id}.dat/{part}", owner, ids[owner]) for part in ("owner", "invite")]
    for name, uid in ids.items():
        expected.extend((f"123|{name}|{kind}", name, uid) for kind in ("item", "liquid"))
    actual = [(r["source"].split("#")[-1], r["name"], r.get("assigned_uuid")) for r in rows]
    require(sorted(actual) == sorted(expected), "wrong mod ownership in plan: " + str(actual))


def starter_items(server):
    if not (server.root / "wa-world-step").is_file():
        return []
    level = gzip.decompress((server.root / "world/level.dat").read_bytes())
    registry = Tags(level, {"FML", "ItemData", "K", "V"}).root()["FML"]["ItemData"]
    book, = (row["V"] for row in registry if row["K"] == "\x02TConstruct:manualBook")
    return [dict(id=book, Count=1)]


def check_saved(server, markers, players):
    world = server.root / "world"
    owner, station_id = station_key(markers)
    station = world / f"data/spacestation_{station_id}.dat"
    fields = {"data", "owner", "allowedPlayers", "allowedPlayer"}
    data = Tags(gzip.decompress(station.read_bytes()), fields).root()["data"]
    require(data["owner"] == owner and data["allowedPlayers"] == [{"allowedPlayer": owner}],
            "changed station owner or guest list")
    storage = world / "EnderStorage"
    bank = (storage / "lock.dat").read_bytes()[0]
    require(bank in (0, 1), "invalid EnderStorage bank")
    active = gzip.decompress((storage / f"data{bank + 1}.dat").read_bytes())
    keys = {f"123|{p.name}|{kind}" for _, p, _ in players for kind in ("item", "liquid")}
    channels = Tags(active, keys | {"Items", "id", "Count", "tank", "Amount", "FluidName"}).root()
    for name, (xp, item, _, _) in markers.items():
        require(channels[f"123|{name}|item"]["Items"] == [dict(id=item, Count=1)],
                "changed private item for " + name)
        require(channels[f"123|{name}|liquid"]["tank"] == dict(Amount=xp, FluidName="water"),
                "changed private tank for " + name)
