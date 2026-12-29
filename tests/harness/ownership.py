"""Differential test of persistent player names. The same actions run on the WA jar and live servers."""
import argparse
import json
import os
from pathlib import Path
import random
import re
import signal
import subprocess
import tempfile

from catalog import GROUPS
from dedicated import prepare_probe
from forge import DISTRIBUTIONS, read, require, terminate, wait
from region_owners import hints

ACTION = re.compile(r"(?:restart|(?:get|admit|cancel) [1-9]|(?:(?:join|reserve) [1-9]|lookup) [A-Za-z0-9_.]{1,16})")
NAMES = ("Twin", "twin", "Twin_2", "Twin_3", "Other", "abcdefghijklmnop", "ABCDEFGHIJKLMNOP", "A.B", "AB")


def generate(rng, length):
    for _ in range(length):
        op = rng.choice(("join", "join", "reserve", "reserve", "admit", "cancel", "restart", "lookup", "get"))
        row = [op]
        if op not in ("lookup", "restart"):
            row.append(str(rng.randint(1, 6)))
        if op in ("lookup", "join", "reserve"):
            row.append(rng.choice(NAMES))
        yield " ".join(row)


def oracle(trace):
    """Separate readable model. Simultaneous reservations occupy names but cannot resolve a lookup."""
    pending, saved = {}, {}
    for action in trace:
        op, *args = action.split()
        if op == "restart":
            pending.clear()
            yield "restarted"
        elif op == "lookup":
            yield next((key + "/" + name for key, (_, name) in saved.items()
                        if args[0].lower() == name.lower()), "-")
        elif op in ("admit", "cancel", "get"):
            key, = args
            if op == "get":
                yield "/".join(saved[key]) if key in saved else "-"
            elif key not in pending:
                yield "-"
            elif op == "cancel":
                del pending[key]
                yield "released"
            else:
                saved[key] = pending.pop(key)
                yield saved[key][1]
        else:
            key, raw = args
            if key in pending:
                yield "busy"
                continue
            if key in saved:
                name = saved[key][1]
            else:
                taken = {n.lower() for _, n in [*saved.values(), *pending.values()]}
                name = raw
                number = 1
                while name.lower() in taken:
                    number += 1
                    suffix = "_" + str(number)
                    name = raw[:16-len(suffix)] + suffix
            (pending if op == "reserve" else saved)[key] = (raw, name)
            yield name


def difference(trace, actual):
    require(len(actual) == len(trace) or
            (0 < len(actual) < len(trace) and actual[-1].startswith("ERROR ")), "missing action receipts")
    for i, (wanted, found) in enumerate(zip(oracle(trace), actual)):
        if wanted != found:
            return i, (trace[i], wanted, found)
    return None


def minimize(trace, reproduces):
    """Delete chunks, ending at single operations. Keep only the same observable mismatch."""
    size = len(trace) // 2
    while size:
        start = 0
        while start < len(trace):
            shorter = trace[:start] + trace[start+size:]
            if shorter and reproduces(shorter):
                trace = shorter
                start = 0
            else:
                start += size
        size //= 2
    return trace


def checked_trace(path):
    trace = json.loads(path.read_text())["actions"]
    require(isinstance(trace, list) and 0 < len(trace) <= 4096 and
            all(isinstance(a, str) and ACTION.fullmatch(a) for a in trace), "invalid ownership trace")
    return trace


def fuzz(args):
    with tempfile.TemporaryDirectory(prefix="wa-ownership-model-") as tmp:
        cp = os.pathsep.join(map(str, (tmp, args.wa, args.runtime / DISTRIBUTIONS[args.server].jar)))
        source = args.mcharness / "probe/server/OwnershipProbe.java"
        subprocess.run(["javac", "--release", "8", "-proc:none", "-cp", cp, "-d", tmp, source], check=True)

        def execute(cases):
            rows = "".join(";".join(case) + "\n" for case in cases)
            run = subprocess.run([args.java, "-Xmx128m", "-cp", cp, "harness.OwnershipProbe"], cwd=tmp,
                                 text=True, input=rows, stdout=subprocess.PIPE, timeout=60, check=True)
            output = run.stdout.splitlines()
            require(len(output) == len(cases), "unexpected trace count")
            return [row.split(";") for row in output]

        rng = random.Random(args.seed)
        count = 0
        total = 1 if args.trace else args.cases
        for start in range(0, total, 256):
            batch = ([checked_trace(args.trace)] if args.trace else
                     [list(generate(rng, args.steps)) for _ in range(min(256, total-start))])
            for index, (trace, actual) in enumerate(zip(batch, execute(batch)), start):
                count += len(trace)
                diff = difference(trace, actual)
                if diff:
                    end, symptom = diff

                    def same(shorter):
                        hit = difference(shorter, execute([shorter])[0])
                        return hit and hit[1] == symptom

                    minimal = minimize(trace[:end+1], same)
                    require(same(minimal), "failure could not be reproduced")
                    args.output.mkdir(parents=True, exist_ok=True)
                    prefix = f"seed-{args.seed}-case-{index}-"
                    with tempfile.NamedTemporaryFile(mode="w", prefix=prefix, suffix=".json", dir=args.output,
                                                     delete=False) as output:
                        result = output.name
                        json.dump(dict(seed=args.seed, case=index, symptom=symptom, original=trace, actions=minimal),
                                  output, indent=2)
                        output.write("\n")
                    raise AssertionError(f"{symptom}, reduced {len(trace)} to {len(minimal)} actions in {result}")
        print(f"PASS seed {args.seed}, {total} traces, {count} action comparisons")


def fixture(seed):
    rng = random.Random(seed)
    first, second = rng.sample(("1", "2"), 2)
    return [f"reserve {first} Twin", f"join {second} Twin", f"admit {first}",
            "reserve 3 Twin_2", "cancel 3", "lookup Twin", "restart",
            "join 3 Twin", "join 1 Changed", "get 1", "get 2", "lookup Twin_2", "lookup Changed"]


def live(args):
    trace = checked_trace(args.trace) if args.trace else fixture(args.seed)
    require(trace.count("restart") <= 16, "too many server restarts for a live trace")
    chunks = [[]]
    for action in trace:
        if action == "restart":
            chunks.append([])
        else:
            chunks[-1].append(action)
    answers = []
    with tempfile.TemporaryDirectory(prefix="wa-ownership-live-") as tmp:
        server = prepare_probe(Path(tmp), args, "OwnershipProbe", [])
        config = server.root / "config/wawelauth/server.json"
        config.write_text(json.dumps({**json.loads(config.read_text()), "uniquePlayerNames": True}))
        for number, chunk in enumerate(chunks):
            # A read makes even an empty generation produce a receipt.
            entity = [] if args.trace else ["read" if number else "drop"]
            commands = chunk + entity + ["get 9"]
            (server.root / "wa-ownership").write_text("\n".join(commands))
            result = server.root / "wa-ownership-result"
            result.write_text("")
            with server.running(number+1):
                rows = wait(lambda: read(result).strip(), "ownership probe", server.process, 15).splitlines()
                if len(rows) != len(commands) or any(row.startswith("ERROR") for row in rows):
                    print(read(server.log)[-7200:])
                    raise AssertionError(rows)
                if number:
                    answers.append("restarted")
                answers.extend(rows[:len(chunk)])
                if entity:
                    owner = list(oracle([*trace, "get 1"]))[-1].split("/")[1]
                    require(rows[-2] == "item=" + owner + "/1", "entity owner changed " + rows[-2])
                    print(rows[-2])
            if entity:
                entries = [row["fields"].get("Owner") for row in hints(server.root / "world/region/r.0.0.mca")
                           if row["kind"] == "Entities" and row["fields"].get("Thrower") == "WaMarker"]
                require(entries == [owner], f"wrong entity on disk {entries}")
                print("Region item owner", owner)
    diff = difference(trace, answers)
    require(not diff, f"live ownership mismatch {diff}")
    print(f"PASS {args.server} {len(trace)} operations, {len(chunks)} starts")


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("runtime", "java", "wa", "mcharness", "angel", "dependencies", "trace"):
        parser.add_argument("--" + name, type=lambda v: Path(v).resolve(strict=True),
                            required=name not in ("angel", "dependencies", "trace"))
    parser.add_argument("--server", choices=GROUPS["SERVER_NAMES"].servers, default="forge")
    parser.add_argument("--live", action="store_true")
    parser.add_argument("--output", type=Path, default=Path("build/reports/ownership"))
    parser.add_argument("--seed", type=int, default=67)
    parser.add_argument("--cases", type=int, default=1024)
    parser.add_argument("--steps", type=int, default=64)
    parser.set_defaults(wa_disabled=False)
    args = parser.parse_args()
    if args.live and not (args.angel and args.dependencies):
        parser.error("live replays need --angel and --dependencies")
    if not 0 < args.steps <= 4096 or args.cases < 1:
        parser.error("expected 1–4096 steps and a positive case count")
    DISTRIBUTIONS[args.server].verify(args.runtime)
    (live if args.live else fuzz)(args)
