"""Offline mod inventory and comparison for Wawel Auth."""
import argparse
import ast
from collections import Counter, defaultdict
import csv
import json
from pathlib import Path
import re
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
FORMAT = "forge-1.7.10-v1"


def accepted_hashes(path, constant):
    # Read the replay's literal allowlist without importing the game runner.
    for stmt in ast.parse(path.read_text()).body:
        if isinstance(stmt, ast.Assign) and any(isinstance(t, ast.Name) and t.id == constant for t in stmt.targets):
            value = ast.literal_eval(stmt.value)
            hashes = set(value) if isinstance(value, dict) else {value}
            if hashes and all(re.fullmatch(r"[0-9a-f]{64}", h) for h in hashes):
                return hashes
    raise ValueError(f"Missing replay pin {path.name} {constant}")


def routes():
    registry = ROOT / "src/main/java/industries/angelic/wawelauth/core/Mixins.java"
    patches = set(re.findall(r"^\s+([A-Z_]+)\(", registry.read_text(), re.MULTILINE))
    result = {}
    for line in (HERE / "routes.txt").read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        rule, owner, methods, patch, runner, pin = line.split()
        path = ROOT / "tests/harness" / (runner + ".py")
        if (patch == "-" and runner == "-") or (patch != "-" and patch not in patches) or (
                runner != "-" and not path.is_file()):
            raise ValueError(f"Unknown patch or replay in {line}")
        hashes = accepted_hashes(path, pin) if pin != "-" else None
        for method in methods.split(","):
            key = (rule, owner, method)
            choices = result.setdefault(key, [])
            if any(not hashes or not pins or hashes & pins for _, _, pins in choices):
                raise ValueError(f"Overlapping routes for {key}")
            choices.append((patch, runner, hashes))
    return result


def inventory(root, java, offline):
    links = routes()
    jars = sorted(p.relative_to(root).as_posix() for folder in (root, root / "1.7.10")
                  for p in folder.glob("*") if p.is_file() and p.suffix.lower() in {".jar", ".zip"})
    if not jars:
        raise ValueError(f"No active mod archives in {root}")
    cmd = ["./gradlew", "-q", "-p", "tools/compat", "installDist"]
    if offline:
        cmd.append("--offline")
    subprocess.run(cmd, cwd=ROOT, check=True)
    exe = ROOT / "build/compat/install/wa-compat/bin/wa-compat"
    report = json.loads(subprocess.check_output([exe, str(java), root, *jars]))
    report.update(format=FORMAT, java=java)
    for site in report["sites"]:
        choices = links.get((site["rule"], site["owner"], site["method"]))
        if choices:
            digest = report["artifacts"][site["artifact"]]["sha256"]
            if len(choices) > 1:
                choices = [route for route in choices if digest in route[2]]
                if not choices:
                    site.update(pin="outside")
                    continue
            patch, runner, pins = choices[0]
            status = "-" if pins is None else "matches" if digest in pins else "outside"
            site.update(replay=runner, pin=status)
            if patch != "-":
                site["patch"] = patch
    report["sites"].sort(key=lambda s: (s["rule"], s["owner"], s["method"], s["descriptor"], s["artifact"]))
    return report


def index(report):
    # Match callers across renamed jars. Keep every copy of a class and its effective release.
    groups = defaultdict(list)
    for s in report["sites"]:
        key = f'{s["rule"]} {s["owner"]}#{s["method"]}{s["descriptor"]}'
        data = {k: v for k, v in s.items() if k not in ("artifact", "rule", "owner", "method", "descriptor")}
        data["modIds"] = sorted(report["artifacts"][s["artifact"]]["mods"])
        groups[key].append(json.dumps(data, sort_keys=True))
    return {key: sorted(values) for key, values in groups.items()}


def compare(old, new):
    if old.get("format") != FORMAT or old.get("java") != new["java"]:
        raise ValueError("Use the same inventory format and target Java release for both scans")
    if old["errors"]:
        raise ValueError("An incomplete scan cannot serve as a baseline")
    delta = []
    for kind, left, right in (("artifact", old["artifacts"], new["artifacts"]),
                              ("site", index(old), index(new)),
                              ("duplicate", old["duplicates"], new["duplicates"])):
        for key in sorted(left.keys() | right.keys()):
            if left.get(key) != right.get(key):
                change = "added" if key not in left else "removed" if key not in right else "changed"
                delta.append((kind, change, key))
    return delta


def summary(report):
    artifacts = report["artifacts"]
    sites = report["sites"]
    yield f'{len(artifacts)} archives, {sum(a["classes"] for a in artifacts.values())} effective classes'
    yield (f'{len(report["duplicates"])} duplicate class names, '
           f'{sum(len(a["embedded"]) for a in artifacts.values())} nested jars listed only, '
           f'{len(report["errors"])} errors')
    yield f'{len(sites)} method/rule groups, {sum("patch" in s for s in sites)} linked to patch groups'
    for artifact in sorted({s["artifact"] for s in sites if "replay" in s and "patch" not in s}):
        yield f"Replay without a linked patch  {artifact}"
    for artifact in sorted({s["artifact"] for s in sites if s.get("pin") == "outside"}):
        yield f"Outside replay pins  {artifact}"
    for rule, count in sorted(Counter(s["rule"] for s in sites).items()):
        yield f"{count:5}  {rule}"
    for site in sites:
        if site["rule"] == "command.gtnhlib":
            yield f'GTNHLib registration  {site["artifact"]}  {site["owner"]}#{site["method"]}'
    yield from report["errors"]


def write_report(out, report, delta):
    out.mkdir(parents=True, exist_ok=True)
    (out / "snapshot.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n")
    with (out / "review.tsv").open("w", newline="") as stream:
        writer = csv.writer(stream, delimiter="\t")
        writer.writerow(("rule", "artifact", "caller", "descriptor", "related_patch", "replay", "pin", "evidence"))
        for site in report["sites"]:
            evidence = " | ".join(f"{count}x {path}" for path, count in site["evidence"].items())
            writer.writerow((site["rule"], site["artifact"], site["owner"] + "#" + site["method"],
                             site["descriptor"], site.get("patch", "-"), site.get("replay", "-"),
                             site.get("pin", "-"), evidence))
    with (out / "changes.tsv").open("w", newline="") as stream:
        writer = csv.writer(stream, delimiter="\t")
        writer.writerow(("kind", "change", "key"))
        if delta is not None:
            writer.writerows(delta)
    lines = list(summary(report))
    if delta is not None:
        lines.append(f"{len(delta)} differences from baseline")
    text = "\n".join(lines)
    (out / "summary.txt").write_text(text + "\n")
    print(text)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mods", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--java", type=int, default=8, help="target Java feature release (default 8)")
    parser.add_argument("--offline", action="store_true", help="require cached Gradle dependencies")
    parser.add_argument("--baseline", type=Path, help="previous snapshot.json")
    parser.add_argument("--check", action="store_true", help="exit 1 on any differences")
    args = parser.parse_args()
    if args.java < 8 or (args.check and not args.baseline):
        parser.error("Use Java 8 or later and supply --baseline with --check")
    delta = None
    if args.baseline and args.baseline.resolve() == (args.output / "snapshot.json").resolve():
        parser.error("Choose an output directory separate from the baseline")
    try:
        report = inventory(args.mods.resolve(), args.java, args.offline)
        if args.baseline:
            delta = compare(json.loads(args.baseline.read_text()), report)
        write_report(args.output, report, delta)
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as exc:
        parser.error(str(exc))
    if report["errors"]:
        return 2
    return 1 if args.check and delta else 0


if __name__ == "__main__":
    sys.exit(main())
