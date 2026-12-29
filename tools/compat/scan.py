"""Offline mod inventory and comparison for Wawel Auth."""
import argparse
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


HARNESS = ROOT / "tests/harness"
sys.path.insert(0, str(HARNESS))
from catalog import GROUPS


def routes():
    registry = ROOT / "src/main/java/industries/angelic/wawelauth/core/Mixins.java"
    patches = set(re.findall(r"^    ([A-Z_0-9]+)\(", registry.read_text(), re.MULTILINE))
    declared = {g.name for g in GROUPS.values() if g.selector != "review"}
    if patches != declared:
        raise ValueError(f"Catalog and mixin groups disagree: {sorted(patches ^ declared)}")
    for group in GROUPS.values():
        if group.runner != "-" and not (HARNESS / (group.runner + ".py")).is_file():
            raise ValueError(f"Missing replay for {group.name}")
    result = {}
    for line in (HERE / "routes.txt").read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        rule, owner, methods, name = line.split()
        group = GROUPS[name]
        for method in methods.split(","):
            key = (rule, owner, method)
            choices = result.setdefault(key, [])
            if any(not group.pins or not other.pins or group.pins.keys() & other.pins.keys() for other in choices):
                raise ValueError(f"Overlapping routes for {key}")
            choices.append(group)
    return result


def link(report, links):
    for site in report["sites"]:
        for key in ("family", "group", "patch", "pin", "replay"):
            site.pop(key, None)
        choices = links.get((site["rule"], site["owner"], site["method"]))
        if not choices:
            continue
        digest = report["artifacts"][site["artifact"]]["sha256"]
        if len(choices) > 1:
            choices = [group for group in choices if digest in group.pins]
            if not choices:
                site["pin"] = "outside"
                continue
        group = choices[0]
        status = "-" if not group.pins else "matches" if digest in group.pins else "outside"
        site.update(group=group.name, family=group.family, replay=group.runner, pin=status)
        if group.selector != "review":
            site["patch"] = group.name


def reviews(report, baseline=None):
    """A disappeared caller is a lead for the stock replay, never permission to disable a patch."""
    owners = defaultdict(set)
    current = defaultdict(set)
    for name, artifact in report["artifacts"].items():
        for mod in artifact["mods"]:
            owners[mod].add(name)
    for mod, jars in sorted(owners.items()):
        if len(jars) > 1:
            yield ("duplicate-mod", mod, ", ".join(sorted(jars)))
    for site in report["sites"]:
        name = site["artifact"]
        if site.get("pin") == "outside":
            yield ("unverified-jar", site.get("group", site["owner"]), name)
        current[name].add((site["owner"], site["method"], site["rule"]))
    for group in GROUPS.values():
        for jar in owners[group.mod]:
            artifact = report["artifacts"][jar]
            # A single FML id can have mutually exclusive releases or an extra patch for just one build.
            if any(other.mod == group.mod and artifact["sha256"] in other.pins
                   for other in GROUPS.values() if other is not group):
                continue
            if group.requires_version and artifact["mods"][group.mod] not in group.versions:
                yield ("outside-version", group.name, jar)
            if group.pins and artifact["sha256"] not in group.pins:
                reason = "outside-digest" if group.selector in ("digest", "both") else "unverified-jar"
                yield (reason, group.name, jar)
    if not baseline or report["errors"] or baseline["errors"]:
        return
    for site in baseline["sites"]:
        if not site.get("patch") or site.get("pin") == "outside":
            continue
        old = baseline["artifacts"][site["artifact"]]
        for mod in old["mods"]:
            if len(owners[mod]) != 1:
                continue
            jar, = owners[mod]
            if report["artifacts"][jar]["sha256"] == old["sha256"]:
                continue
            caller = (site["owner"], site["method"])
            if (*caller, site["rule"]) not in current[jar]:
                reason = "check-upstream-uuid" if any((*caller, rule) in current[jar]
                    for rule in ("uuid.key", "uuid.file", "uuid.compare", "uuid.nbt")) else "recheck-missing-site"
                yield (reason, site["patch"], jar + " " + "#".join(caller))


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
    link(report, links)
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


def write_report(out, report, delta, baseline=None):
    out.mkdir(parents=True, exist_ok=True)
    (out / "snapshot.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n")
    with (out / "review.tsv").open("w", newline="") as stream:
        writer = csv.writer(stream, delimiter="\t")
        writer.writerow(("rule", "artifact", "caller", "descriptor", "related_patch", "replay", "pin", "evidence", "family", "group"))
        for site in report["sites"]:
            evidence = " | ".join(f"{count}x {path}" for path, count in site["evidence"].items())
            writer.writerow((site["rule"], site["artifact"], site["owner"] + "#" + site["method"],
                             site["descriptor"], site.get("patch", "-"), site.get("replay", "-"),
                             site.get("pin", "-"), evidence, site.get("family", "-"), site.get("group", "-")))
    with (out / "changes.tsv").open("w", newline="") as stream:
        writer = csv.writer(stream, delimiter="\t")
        writer.writerow(("kind", "change", "key"))
        if delta is not None:
            writer.writerows(delta)
    findings = sorted(set(reviews(report, baseline)))
    with (out / "compatibility.tsv").open("w", newline="") as stream:
        writer = csv.writer(stream, delimiter="\t")
        writer.writerow(("finding", "group_or_mod", "evidence"))
        writer.writerows(findings)
    lines = list(summary(report))
    lines.append(f"{len(findings)} compatibility checks to review")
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
        baseline = None
        if args.baseline:
            baseline = json.loads(args.baseline.read_text())
            link(baseline, routes())
            delta = compare(baseline, report)
        write_report(args.output, report, delta, baseline)
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as exc:
        parser.error(str(exc))
    if report["errors"]:
        return 2
    return 1 if args.check and delta else 0


if __name__ == "__main__":
    sys.exit(main())
