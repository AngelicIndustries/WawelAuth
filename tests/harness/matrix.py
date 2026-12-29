"""Turn scanner snapshots into dedicated ownership replays. Print the plan unless --execute is requested."""
import argparse
from dataclasses import asdict, dataclass
import hashlib
import json
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import tempfile

from catalog import GROUPS, PLATFORMS
from forge import require, terminate
from ftb_inventory import FTBLIB
from graves import OPENMODS
from inventory_saves import CORE, GC_COMPANIONS, LIB
from mariculture import ENCHIRIDION
from ownership import checked_trace
from region_replay import JARS as REGION_JARS, LOADER_JARS
from starting_inventory import CORE as STARTER_CORE

HERE = Path(__file__).resolve().parent
# Companion jars are never inferred from filenames. Each runner also validates its own inputs.
INPUTS = {
    "SERVER_NAMES": {},
    "REGION_OWNERS": REGION_JARS,
    "OPENBLOCKS": {"openblocks": "OPENBLOCKS", "openmods": {OPENMODS}},
    "NEI_SAVES": {"nei": "NEI_SAVES", "core": CORE},
    "GALACTICRAFT": {"galacticraft": "GALACTICRAFT", "nei": "NEI_SAVES", "core": CORE},
    "BAUBLES_CLASSIC": {"baubles": "BAUBLES_CLASSIC", "thaumcraft": "THAUMCRAFT_SAVES"},
    "BAUBLES_EXPANDED": {"baubles": "BAUBLES_EXPANDED"},
    "TWILIGHT_CLASSIC": {"twilight": "TWILIGHT_CLASSIC"},
    "TWILIGHT_KEEPING": {"twilight": "TWILIGHT_KEEPING"},
    "FTB_INVENTORIES": {"ftbu": "FTB_INVENTORIES", "ftblib": {FTBLIB}},
    "MARICULTURE_MIRROR": {"mariculture": "MARICULTURE_MIRROR", "enchiridion": {ENCHIRIDION}},
    "INFINITE_INVO": {"infinite-invo": "INFINITE_INVO"},
    "STARTING_INVENTORY": {"starting-inventory": "STARTING_INVENTORY", "core": STARTER_CORE},
    "HQM_NAMES": {"hqm": "HQM_NAMES"},
    "ENDER_STORAGE": {"ender": "ENDER_STORAGE", "core": CORE},
    "SPECTRE": {"random-things": "SPECTRE"},
}
ALIASES = {"THAUMCRAFT_SAVES": "BAUBLES_CLASSIC", "TWILIGHT_KEEPING_2747": "TWILIGHT_KEEPING",
           "OPENBLOCKS_DEATH": "OPENBLOCKS"}


@dataclass
class Case:
    group: str
    family: str
    server: str
    runner: str
    options: tuple
    artifacts: dict
    blocked: str = ""


def variants(group):
    if group == "REGION_OWNERS":
        return [()]
    if group == "SERVER_NAMES":
        return [("--live", "--seed", str(seed)) for seed in (67, 68)]
    if group in ("HQM_NAMES", "ENDER_STORAGE"):
        return [("--assigned",), ("--unassigned",)]
    if group == "SPECTRE":
        return [("--unassigned",)]
    disabled = ("--wa-disabled",)
    if group not in ("OPENBLOCKS", "TWILIGHT_CLASSIC", "TWILIGHT_KEEPING", "BAUBLES_EXPANDED"):
        disabled += ("--reproduce",)
    return [(), disabled]


def plan(snapshot, platforms, selected=None, traces=()):
    require(not snapshot["errors"], "incomplete inventory")
    require(not traces or not selected or "SERVER_NAMES" in selected, "traces require SERVER_NAMES")
    for trace in traces:
        require(checked_trace(trace).count("restart") <= 16, "too many server restarts for a live trace")
    archives = snapshot["artifacts"]
    matches = {name for name, group in GROUPS.items()
               if any(jar["sha256"] in group.pins for jar in archives.values())}
    detected = {s["group"] for s in snapshot["sites"] if s.get("group") in INPUTS or s.get("group") in ALIASES}
    names = selected or (matches | detected | {"SERVER_NAMES"})
    if ("THAUMCRAFT_SAVES" in names and "BAUBLES_EXPANDED" in matches and "BAUBLES_CLASSIC" not in matches):
        # The classic joint probe specifically needs original Baubles. Never substitute Expanded.
        names = set(names) - {"THAUMCRAFT_SAVES"}
        if "forge" in platforms:
            spec = GROUPS["THAUMCRAFT_SAVES"]
            yield Case(spec.name, spec.family, "forge", spec.runner, (), {}, "requires full GTNH replay with --gtnh")
    for name in sorted({ALIASES.get(n, n) for n in names}):
        group = GROUPS[name]
        if name not in INPUTS:
            yield Case(name, group.family, "-", group.runner, (), {}, "requires a separate client replay")
            continue
        files, problems = {}, []

        def select(flag, target):
            pins = GROUPS[target].pins if isinstance(target, str) else target
            candidates = [path for path, info in archives.items() if info["sha256"] in pins]
            if len(candidates) != 1:
                problems.append(f"{flag} has {len(candidates)} matching jars")
                return None
            for mod in archives[candidates[0]]["mods"]:
                if any(mod in info["mods"] for path, info in archives.items() if path != candidates[0]):
                    problems.append("duplicate mod " + mod)
            files[flag] = candidates[0]
            return archives[candidates[0]]["sha256"]

        inputs = INPUTS[name]
        if name == "REGION_OWNERS" and any("ChickenChunks" in jar["mods"] for jar in archives.values()):
            inputs = inputs | LOADER_JARS
        for flag, targets in inputs.items():
            key = select(flag, targets)
            if flag == "core" and "lib" not in inputs and key in CORE and CORE[key] not in ("1.4.24", "1.5.3"):
                select("lib", LIB)
                if name == "ENDER_STORAGE" and CORE[key] == "1.1.13":
                    select("nei", {k for k, v in GROUPS["NEI_SAVES"].pins.items() if v == "2.4.13"})
        if name == "TWILIGHT_KEEPING" and "BAUBLES_EXPANDED" in matches:
            select("baubles", "BAUBLES_EXPANDED")
        if name == "GALACTICRAFT" and "galacticraft" in files:
            version = group.pins[archives[files["galacticraft"]]["sha256"]]
            for mod, digest in zip(("Galacticraft-Planets", "MicdoodleCore"), GC_COMPANIONS.get(version, ())):
                companion = Path(files["galacticraft"]).with_name(f"{mod}-1.7-{version}.jar")
                if archives.get(str(companion), {}).get("sha256") != digest:
                    problems.append("missing matched " + mod)
        for server in platforms:
            if server not in group.servers:
                if selected and len(platforms) == 1:
                    yield Case(name, group.family, server, group.runner, (), {}, "no replay on this platform")
                continue
            options = variants(name)
            if name == "SERVER_NAMES":
                options.extend(("--live", "--trace", str(trace)) for trace in traces)
            for flags in options if not problems else [()]:
                yield Case(name, group.family, server, group.runner, flags, files, ", ".join(problems))


def command(args, case, snapshot):
    require(not case.blocked, case.blocked)
    runtime = args.runtime if case.server == "forge" else args.crucible_runtime
    require(runtime is not None, f"missing {case.server} runtime")
    cmd = [sys.executable, "-Bu", HERE / (case.runner + ".py"), "--runtime", runtime,
           "--java", args.java, "--mcharness", args.mcharness, "--angel", args.angel, "--wa", args.wa,
           "--cache-only" if case.runner == "baubles" else "--dependencies", args.dependencies]
    if len(GROUPS[case.group].servers) > 1:
        cmd.extend(("--server", case.server))
    for flag, name in case.artifacts.items():
        jar = (args.mods / name).resolve(strict=True)
        require(jar.is_relative_to(args.mods) and jar.is_file(), "jar outside supplied archive directory")
        require(hashlib.sha256(jar.read_bytes()).hexdigest() == snapshot["artifacts"][name]["sha256"],
                "archive changed since scan " + name)
        cmd.extend(("--" + flag, jar))
    return [*cmd, *case.options]


def execute(args, cases, snapshot):
    require(cases and all(not case.blocked for case in cases), "resolve blocked cases or select groups explicitly")
    commands = [command(args, case, snapshot) for case in cases]
    for cmd in commands:
        scratch = Path(tempfile.gettempdir())
        require(shutil.disk_usage(scratch).free >= 14 * 1024**3, "reserve 12 GiB plus 2 GiB for the game")
        memory = next(line for line in Path("/proc/meminfo").read_text().splitlines() if line.startswith("MemAvailable:"))
        require(int(memory.split()[1]) >= 4 * 1024**2, "less than 4 GiB RAM available")
        guard = args.mcharness / "scripts/check-space.sh"
        if guard.is_file():
            subprocess.run([guard, scratch, "--bare"], check=True)
        proc = subprocess.Popen(cmd)
        try:
            if proc.wait(timeout=900):
                raise RuntimeError(f"failed replay {cmd[2]} {cmd[-1]}")
        finally:
            if proc.poll() is None:
                proc.terminate()
                proc.wait(timeout=60)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("--server", choices=[*PLATFORMS, "all"], default="all")
    parser.add_argument("--group", choices=sorted(GROUPS), action="append")
    parser.add_argument("--trace", action="append", type=lambda p: Path(p).resolve(strict=True), default=[],
                        help="also replay a reduced SERVER_NAMES example on each selected distribution")
    parser.add_argument("--execute", action="store_true")
    for option in ("mods", "runtime", "crucible-runtime", "java", "mcharness", "wa", "angel", "dependencies"):
        parser.add_argument("--" + option, type=lambda p: Path(p).resolve(strict=True))
    args = parser.parse_args()
    if args.execute and not all((args.mods, args.java, args.mcharness, args.wa, args.angel, args.dependencies)):
        parser.error("--execute requires --mods --java --mcharness --wa --angel --dependencies and server runtimes")
    snapshot = json.loads(args.snapshot.read_text())
    cases = list(plan(snapshot, PLATFORMS if args.server == "all" else [args.server], args.group, args.trace))
    for case in cases:
        print(json.dumps(asdict(case)), flush=True)
    if args.execute:
        execute(args, cases, snapshot)
