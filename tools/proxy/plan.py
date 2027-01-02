"""Read-only WA network migration plan for stopped 1.7.10 or Minecraft 1.20.1 server snapshots."""
import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from uuid import UUID
import zlib

# The bounded NBT reader is shared with the Anvil audit and the live replay.
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / "tests/harness"))
from region_owners import LIMIT, Tags


def uuid(text):
    if isinstance(text, str) and len(text) in (32, 36):
        value = UUID(text)
        if text.lower() in (str(value), value.hex):
            return str(value)
    raise ValueError("expected a Minecraft UUID")


def checked(path):
    if path.is_symlink():
        raise ValueError(f"linked snapshot entry {path}")
    return path


def entries(path):
    return sorted(checked(p) for p in path.iterdir()) if checked(path).exists() else []


def nbt(path, *fields, keys_at=None):
    try:
        with checked(path).open("rb") as source:
            if source.peek(2)[:2] == b"\x1f\x8b":
                with gzip.GzipFile(fileobj=source) as compressed:
                    raw = compressed.read(LIMIT + 1)
            else:
                raw = source.read(LIMIT + 1)
        if len(raw) > LIMIT:
            raise ValueError("oversized NBT file")
        return Tags(raw, set(fields), keys_at=keys_at).root()
    except (ValueError, OSError, EOFError, zlib.error) as error:
        raise ValueError(f"{path}: {error}") from error


PROXY = "@proxy"  # Outside the permitted backend label alphabet.
PLAYER_LISTS = ("ops.json", "whitelist.json", "banned-players.json")
SIDECARS = ("-wal", "-shm", "-journal")


def digest(path):
    value = hashlib.sha256()
    if not path.is_file():
        raise ValueError(f"expected a regular file at {path}")
    with path.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            value.update(chunk)
    return value.hexdigest()


def closed(path):
    if any(os.path.lexists(str(path) + suffix) for suffix in SIDECARS):
        raise ValueError(f"SQLite sidecar present for {path}")


class Snapshot:
    def __init__(self, label, root, world, modern=False):
        self.root = checked(Path(root)).resolve(strict=True)
        if not world or Path(world).name != world or world in (".", ".."):
            raise ValueError("expected a world directory name")
        self.world = checked(self.root / world)
        self.data = checked(self.world / "data")
        self.modern = modern
        self.directory = checked(self.data / "wawelauth-names.json")
        self.review = checked(self.data / "wawelauth-names-review.json")
        if modern and not self.directory.is_file():
            raise ValueError(f"{label} needs a reviewed data/wawelauth-names.json")
        if not modern and (self.directory.exists() or self.review.exists()):
            raise ValueError(f"Use --forge1201 or --mc1201 for {label}")
        if checked(self.data / "wawelauth-velocity").exists():
            raise ValueError(f"{label} already uses a proxy directory. Supply pre-migration snapshots.")
        self.players = checked(self.world / "playerdata")
        self.storage = checked(self.world / "EnderStorage")
        plugins = checked(self.root / "plugins")
        self.pex = checked(plugins / "PermissionsEx")
        self.pex_jars = [checked(p) for p in sorted(plugins.glob("PermissionsEx*.jar"))]
        self.stations = [f for f in entries(self.data) if re.fullmatch(r"spacestation_-?\d+\.dat", f.name)]
        config = checked(checked(self.root / "config") / "wawelauth")
        self.db = checked(checked(config / "data") / "wawelauth.db")
        if not checked(self.world / "level.dat").is_file() or not self.players.is_dir() or not self.db.is_file():
            raise ValueError(f"{label} needs level.dat, playerdata/ and a WA database")
        self.world_owners = {}
        self.owners = {}
        self.holds = {}
        self.bindings = {}
        self.files = {}
        self.saves = set()
        self.storage_names = []
        self.blockers = []
        self.warnings = []

    def fingerprint(self):
        """Bind approvals to files, including inventory contents absent from the report."""
        closed(self.db)
        value = hashlib.sha256()

        def record(path):
            checked(path)
            key = path.relative_to(self.root).as_posix()
            if path.is_dir():
                kind = "directory"
            elif path.exists():
                kind = digest(path)
            else:
                kind = "absent"
            value.update(json.dumps([key, kind]).encode("ascii") + b"\n")
            if kind == "directory":
                for child in entries(path):
                    record(child)

        record(self.db)
        record(self.db.parent / "server-names-review.json")
        for name in ("server.json", "fallback-servers.json"):
            record(self.db.parent.parent / name)
        for name in (*PLAYER_LISTS, "server.properties"):
            record(self.root / name)
        record(self.pex)
        for jar in self.pex_jars:
            record(jar)
        record(self.world)
        return value.hexdigest()

    def evidence(self, uid, source, name=None):
        uid = uuid(uid)
        self.files.setdefault(uid, []).append(source)
        if name and uid in self.owners and name != self.owners[uid]["name"]:
            self.warnings.append(f"{source} labels {uid} as {name}, assigned {self.owners[uid]['name']}")

    def player(self, path):
        uid = uuid(path.stem)
        if uid in self.saves:
            self.blockers.append(f"Multiple player files for {uid}")
        self.saves.add(uid)
        if self.modern:
            embedded = embedded_uuid(nbt(path, "UUID"))
            if embedded != uid:
                self.blockers.append(f"{path.name} contains a different UUID {embedded}")
            self.evidence(uid, "playerdata/" + path.name)
            return
        row = nbt(path, "UUIDMost", "UUIDLeast", "bukkit", "lastKnownName")
        if "UUIDMost" in row and "UUIDLeast" in row:
            embedded = UUID(bytes=b"".join(row[key].to_bytes(8, "big", signed=True)
                                           for key in ("UUIDMost", "UUIDLeast")))
            if str(embedded) != uid:
                self.blockers.append(f"{path.name} contains a different UUID {embedded}")
        else:
            self.blockers.append(f"{path.name} lacks an embedded UUID")
        self.evidence(uid, "playerdata/" + path.name, row.get("bukkit", {}).get("lastKnownName"))

    def equipment(self, stem, source):
        try:
            uid = uuid(stem)
        except ValueError:
            self.blockers.append(f"Review name-based equipment in {source}")
        else:
            self.evidence(uid, source)

    def records(self):
        for path in entries(self.players):
            if path.suffix == ".dat":
                self.player(path)
            elif re.fullmatch(r"\.(baub|tf|thaum)(back)?", path.suffix):
                self.equipment(path.stem, "playerdata/" + path.name)
        for path in entries(checked(self.world / "serverutilities") / "players"):
            if path.suffix == ".dat":
                row = nbt(path, "UUID", "Name")
                self.evidence(row.get("UUID", path.stem), "serverutilities/players/" + path.name, row.get("Name"))
        scoreboard = checked(self.data / "scoreboard.dat")
        if not self.modern and scoreboard.exists():
            keys = ("WawelAuthTeamsV1", "WawelAuthScoresV1")
            scores = nbt(scoreboard, "data", *keys, "Owner", "Name")["data"]
            for key in keys:
                for i, row in enumerate(scores.get(key, [])):
                    if "Owner" in row:
                        self.evidence(row["Owner"], f"scoreboard.dat/{key}[{i}]", row.get("Name"))
        equipment = checked(self.data / "GCInv_savefile.dat")
        if equipment.exists():
            for stem in sorted(nbt(equipment, "data", keys_at=1)["data"]):
                self.equipment(stem, equipment.name + "#" + stem)
        for file in PLAYER_LISTS:
            path = checked(self.root / file)
            if not path.exists():
                self.warnings.append(f"{file} absent from snapshot")
                continue
            rows = json.loads(path.read_text(encoding="utf-8"))
            if not isinstance(rows, list):
                raise ValueError(f"expected an array in {file}")
            for index, row in enumerate(rows):
                self.evidence(row["uuid"], f"{file}[{index}]", row.get("name"))

    def storage_record(self, source, name, station=False):
        if not name:
            return
        key = name.replace(".", "") if station else name
        # Only corroborate an existing assignment or hold on this backend. Never infer a new owner.
        owners, held = self.index[station].get(key, ([], []))
        record = dict(source=source, name=name)
        if len(owners) == 1 and not held:
            record["assigned_uuid"] = owners[0]
        elif held and not owners:
            record["held"] = held
        else:
            self.blockers.append(f"Review unaccounted or ambiguous storage name {name} in {source}")
        self.storage_names.append(record)

    def legacy(self):
        self.index = {}
        for station in (False, True):
            index = self.index[station] = {}
            for uid, owner in self.owners.items():
                name = owner["name"]
                key = name.replace(".", "") if station else name
                index.setdefault(key, ([], []))[0].append(uid)
            for name in self.holds:
                key = name.replace(".", "") if station else name
                index.setdefault(key, ([], []))[1].append(name)
        for path in self.stations:
            row = nbt(path, "data", "owner", "allowedPlayers", "allowedPlayer")["data"]
            self.storage_record(path.name + "/owner", row["owner"], station=True)
            for invite in row.get("allowedPlayers", []):
                self.storage_record(path.name + "/invite", invite["allowedPlayer"])
        if self.storage.exists():
            with checked(self.storage / "lock.dat").open("rb") as lock:
                bank = lock.read(1)
            if bank not in (b"\0", b"\1"):
                raise ValueError("invalid EnderStorage lock")
            path = self.storage / f"data{bank[0] + 1}.dat"
            for key in sorted(nbt(path, keys_at=0)):
                match = re.fullmatch(r"[0-9]+\|(.+)\|(item|liquid)", key)
                if match and match[1] != "global":
                    self.storage_record("EnderStorage/" + path.name + "#" + key, match[1])

    def inspect(self):
        if checked(self.db.parent / "server-names-review.json").exists():
            self.blockers.append("Resolve pending server-names-review.json before combining directories")
        self.records()
        self.legacy()
        if self.pex.exists() or self.pex_jars:
            self.warnings.append("PermissionsEx detected. Verify the backend, UUID grants and effective permissions "
                                 "separately. Only local plugins/PermissionsEx and PermissionsEx*.jar are fingerprinted.")
        for uid, bindings in self.bindings.items():
            for kind in bindings:
                self.evidence(uid, kind)
            providers = set(bindings.values())
            if len(providers) > 1:
                self.blockers.append(f"Review conflicting saved providers for {uid}")
            if self.modern and uid in self.world_owners and providers != {self.world_owners[uid]["issuer"]}:
                self.blockers.append(f"Check access list issuer against the world owner of {uid}")
            elif uid in self.owners and ("local" in providers) != (self.owners[uid]["source"] == "local"):
                self.blockers.append(f"Review local versus external ownership for {uid}")
        for uid in sorted(self.owners.keys() - self.saves):
            self.warnings.append(f"No player save for assigned UUID {uid}")
        for uid in sorted(self.files.keys() - self.owners.keys()):
            self.blockers.append(f"Review missing assignment for {uid} from {', '.join(self.files[uid])}")
        return dict(world=self.world.name, evidence=self.files, bindings=self.bindings, storage=self.storage_names,
                    holds=self.holds, warnings=self.warnings, blockers=self.blockers)


def embedded_uuid(row):
    if not isinstance(row.get("UUID"), bytes):
        raise ValueError("Expected a four-integer UUID tag")
    return str(UUID(bytes=row["UUID"]))


def unique_fields(items):
    row = dict(items)
    if len(row) != len(items):
        raise ValueError("Duplicate ownership field")
    return row


def forge_inventory(label, server):
    if server.review.exists():
        server.blockers.append("Resolve pending wawelauth-names-review.json before migration")
    rows = json.loads(server.directory.read_text(encoding="utf-8"), object_pairs_hook=unique_fields)
    if not isinstance(rows, list):
        raise ValueError("Expected an array of 1.20.1 world assignments")
    for row in rows:
        uid = uuid(row["id"])
        if uid in server.world_owners or not all(re.fullmatch(r"[A-Za-z0-9_]{1,16}", row[k]) for k in ("name", "original")):
            raise ValueError(f"Duplicate or invalid world assignment on {label}")
        issuer = row["issuer"]
        if not isinstance(issuer, str) or not issuer.strip() or any(c in issuer for c in "\t\r\n"):
            raise ValueError(f"Invalid issuer on {label}")
        server.world_owners[uid] = row
        yield "\t".join((label, uid, issuer, row["original"], row["name"]))

    for folder, suffix in (("stats", ".json"), ("advancements", ".json"), ("playerdata", ".dat_old")):
        for path in entries(server.world / folder):
            if path.suffix == suffix:
                server.evidence(path.stem, folder + "/" + path.name)
                if suffix == ".dat_old" and embedded_uuid(nbt(path, "UUID")) != uuid(path.stem):
                    server.blockers.append(f"{path.name} contains a different UUID")

    path = checked(server.data / "scoreboard.dat")
    if not path.exists():
        return
    key = "WawelAuthOwnersV1"
    board = nbt(path, "data", key, "UUID", "Issuer", "Name", "PlayerScores", "Teams", "Players")["data"]

    def rows(tag, field):
        values = tag.get(field, [])
        if not isinstance(values, list):
            raise ValueError(f"Invalid scoreboard list {field}")
        return values

    holders = {score["Name"] for score in rows(board, "PlayerScores")}
    for team in rows(board, "Teams"):
        holders.update(rows(team, "Players"))
    claimed = set()
    ids = set()
    for index, row in enumerate(rows(board, key)):
        uid, name = embedded_uuid(row), row["Name"]
        owner = server.world_owners.get(uid)
        server.evidence(uid, f"scoreboard.dat/{key}[{index}]")
        if (uid in ids or name in claimed or name not in holders or not owner
                or owner["issuer"] != row["Issuer"] or owner["name"] != name):
            server.blockers.append(f"Check scoreboard owner {uid} and name {name} before migration")
        claimed.add(name)
        ids.add(uid)
    # A name-only score or team member may be a placeholder. Never award it to a new login.
    for name in sorted(holders - claimed):
        if re.fullmatch(r"[A-Za-z0-9_]{1,16}", name):
            yield label + "\t" + name


class ProxySnapshot:
    """Only the stopped plugin directory's names and configuration enter the review."""
    def __init__(self, root):
        self.root = checked(Path(root)).resolve(strict=True)
        self.db = checked(self.root / "names.db")
        self.config = checked(self.root / "velocity.json")
        self.owners, self.holds = {}, {}
        self.blockers, self.warnings, self.enabled = [], [], []

    def fingerprint(self):
        closed(self.db)
        return dict(database=digest(self.db), config=digest(self.config))

    def settings(self):
        config = json.loads(self.config.read_text(encoding="utf-8"), object_pairs_hook=unique_fields)
        providers = config["fallbackServers"]
        if not isinstance(providers, list):
            raise ValueError("Expected a provider list in velocity.json")
        self.urls = []
        for provider in providers:
            if not isinstance(provider.get("enabled", True), bool):
                raise ValueError("Expected a boolean enabled setting")
            if provider.get("enabled", True):
                url = provider["sessionServerUrl"]
                if not isinstance(url, str) or not url or any(c in url for c in "?#\r\n\t"):
                    raise ValueError("Invalid proxy provider endpoint")
                self.urls.append(url)
        if not self.urls:
            raise ValueError("No enabled proxy provider")
        for field in ("galacticraft", "enderStorage"):
            if not isinstance(config.get(field, False), bool):
                raise ValueError(f"Expected boolean {field} in velocity.json")
        return config

    def inspect(self):
        if len(self.enabled) != len(set(self.enabled)):
            self.blockers.append("Duplicate enabled proxy provider")
        return dict(holds=self.holds, enabled=self.enabled, warnings=self.warnings, blockers=self.blockers)


def compare(args, snapshots, flags):
    command = [args.java, "-Dfile.encoding=UTF-8", "-cp", args.wa, HERE / "ReviewNames.java", "--inventory",
               *flags, *("--local=" + value for value in args.local),
               *(f"{key}={s.db}" for key, s in snapshots.items() if key != PROXY)]
    inventory = ""
    if PROXY in snapshots:
        proxy = snapshots[PROXY]
        command.append(f"--proxy={proxy.db}")
        inventory = "".join(f"{PROXY}\t{url}\n" for url in proxy.urls)
    if "--forge1201" in flags:
        inventory += "".join(line + "\n" for key, server in snapshots.items() if key != PROXY
                             for line in forge_inventory(key, server))
    result = subprocess.run(command, input=inventory, capture_output=True, encoding="utf-8", timeout=120)
    if result.returncode not in (0, 2):
        raise ValueError("Directory comparison failed. Check closed backups, WA schema and JDK.\n" + result.stderr)
    blockers = []
    lines = result.stdout.rstrip("\n").split("\n")
    for line in lines[:-1]:
        kind, label, *values = line.split("\t")
        if kind == "conflict":
            blockers.append(label + "  " + values[0])
            continue
        server = snapshots[label]
        if kind == "provider" and label == PROXY:
            server.enabled.append(values[0])
        elif kind == "owner":
            uid, issuer, original, name, source = values
            if uid in server.owners:
                raise ValueError(f"duplicate UUID on {label}")
            # Compare complete endpoints in Java, omit any private query or fragment from the report.
            display = re.sub(r"[?#].*", "[redacted]", issuer)
            if display != issuer:
                server.blockers.append(f"Cannot stage a redacted issuer for {uid}")
            server.owners[uid] = dict(issuer=display, source=source, original=original, name=name)
        elif kind == "hold":
            name, source = values
            if label == PROXY and name in server.holds:
                raise ValueError("Duplicate proxy hold")
            server.holds[name] = source
        elif kind == "binding":
            uid, category, provider = values
            uid = uuid(uid)
            if category in server.bindings.setdefault(uid, {}):
                raise ValueError(f"Duplicate {category} binding on {label}")
            server.bindings[uid][category] = re.sub(r"[?#].*", "[redacted]", provider)
            if server.bindings[uid][category] != provider:
                server.blockers.append(f"Cannot stage a redacted binding for {uid}")
        else:
            raise ValueError("unknown directory record")
    if lines[-1] != f"summary\t{len(snapshots)}\t{len(blockers)}" or bool(blockers) != (result.returncode == 2):
        raise ValueError("incomplete directory comparison")
    return blockers


def pairs(values):
    result = {}
    for entry in values:
        label, value = entry.split("=", 1)
        if not re.fullmatch("[a-zA-Z0-9_-]+", label) or not value or label in result:
            raise ValueError("expected unique server=value arguments")
        result[label] = value
    return result


def sources(args):
    roots, worlds = pairs(args.servers), pairs(args.world)
    if worlds.keys() - roots.keys() or pairs(args.local).keys() - roots.keys():
        raise ValueError("unknown server in world or issuer mapping")
    modern = getattr(args, "forge1201", False)
    snapshots = {key: Snapshot(key, root, worlds.get(key, "world"), modern) for key, root in sorted(roots.items())}
    if getattr(args, "proxy", None):
        snapshots[PROXY] = ProxySnapshot(args.proxy)
    if len({s.root for s in snapshots.values()}) != len(snapshots):
        raise ValueError("duplicate snapshot")
    return snapshots


def fingerprints(args, snapshots):
    return dict(wa=digest(Path(args.wa)), snapshots={key: s.fingerprint() for key, s in snapshots.items()},
                local={k: hashlib.sha256(v.encode()).hexdigest() for k, v in pairs(args.local).items()})


def verify_inputs(args, report):
    if report["inputs"] != fingerprints(args, sources(args)):
        raise ValueError("snapshot or WA jar changed during review")


def plan(args):
    snapshots = sources(args)
    inputs = fingerprints(args, snapshots)
    flags = ["--forge1201"] if getattr(args, "forge1201", False) else []
    proxy = snapshots.get(PROXY)
    settings = proxy.settings() if proxy else {}
    worlds = [s for label, s in snapshots.items() if label != PROXY]
    if args.galacticraft or settings.get("galacticraft") or any(s.stations for s in worlds):
        flags.append("--galacticraft")
    if args.enderstorage or settings.get("enderStorage") or any(s.storage.exists() for s in worlds):
        flags.append("--enderstorage")
    blockers = compare(args, snapshots, flags)
    servers = {key: s.inspect() for key, s in snapshots.items()}
    assignments = {}
    for label, s in snapshots.items():
        for uid, owner in s.owners.items():
            assignments.setdefault(uid, {})[label] = owner
    for uid, rows in assignments.items():
        if len({row["original"] for row in rows.values()}) > 1:
            blockers.append(f"Verify different provider usernames for {uid}")
    if proxy:
        for uid, rows in assignments.items():
            if any(owner["issuer"] not in proxy.enabled for owner in rows.values()):
                proxy.warnings.append(f"No enabled proxy provider for {uid}. Ownership stays reserved.")
        for field in ("galacticraft", "enderStorage"):
            if "--" + field.lower() in flags and not settings.get(field):
                proxy.warnings.append(f"Enable {field} in the trial proxy configuration before startup")
    count = len(blockers) + sum(len(s.blockers) for s in snapshots.values())
    warnings = sum(len(s.warnings) for s in snapshots.values())
    proposal = None
    if not count:
        # All sources for a UUID must already agree. No ordering or voting resolves a dispute.
        keep = {}
        for uid, rows in assignments.items():
            owner = next(iter(rows.values()))
            keep[uid] = {k: owner[k] for k in ("issuer", "original", "name")}
        reserve = sorted({name for s in snapshots.values() for name in s.holds})
        proposal = dict(keep=keep, reserve=reserve)
        if proxy:
            proposal["additions"] = dict(owners=sorted(keep.keys() - proxy.owners.keys()),
                                         holds=sorted(set(reserve) - proxy.holds.keys()))
    return dict(status="blocked" if count else "review", blockers=count, warnings=warnings, rules=flags,
                conflicts=blockers, proposal=proposal, assignments=assignments, servers=servers,
                version=1, inputs=inputs)


def report_bytes(result):
    return (json.dumps(result, indent=2, sort_keys=True) + "\n").encode("ascii")


def arguments(description):
    cli = argparse.ArgumentParser(description=description, allow_abbrev=False)
    cli.add_argument("--java", default="java", help="JDK 25 java executable")
    cli.add_argument("--wa", required=True, help="assembled WA mod jar")
    cli.add_argument("--proxy", type=Path, help="stopped WA proxy folder containing names.db and velocity.json")
    cli.add_argument("--local", action="append", default=[], metavar="SERVER=SESSION_URL")
    cli.add_argument("--world", action="append", default=[], metavar="SERVER=DIRECTORY")
    cli.add_argument("--mc1201", "--forge1201", dest="forge1201", action="store_true",
                     help="read 1.20.1 world names and access bindings on Forge or Fabric")
    cli.add_argument("--galacticraft", action="store_true")
    cli.add_argument("--enderstorage", action="store_true")
    cli.add_argument("servers", nargs="+", metavar="SERVER=SNAPSHOT")
    return cli


REVIEW_ERRORS = (ValueError, OSError, EOFError, zlib.error, KeyError, TypeError, AttributeError,
                 OverflowError, subprocess.SubprocessError)


def main():
    args = arguments(__doc__).parse_args()
    try:
        result = plan(args)
        verify_inputs(args, result)
    except REVIEW_ERRORS as error:
        print(f"Cannot complete migration review: {error}", file=sys.stderr)
        return 1
    sys.stdout.buffer.write(report_bytes(result))
    return 2 if result["status"] == "blocked" else 0


if __name__ == "__main__":
    sys.exit(main())
