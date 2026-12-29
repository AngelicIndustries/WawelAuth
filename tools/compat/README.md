# Wawel Auth mod inventory

Read Forge 1.7.10 mod archives without loading them. The scanner has its own
Gradle project and ASM dependency. Run from the repository root with JDK 17+
and Python 3.10+. Add `--offline` once Gradle has cached the dependencies.

```sh
python3 tools/compat/scan.py /path/to/mods build/reports/before --java 25
python3 tools/compat/scan.py /path/to/updated/mods build/reports/after --java 25 \
    --baseline build/reports/before/snapshot.json --check
```

The target release defaults to Java 8. Use the same target for both snapshots.
Only direct jar and zip files in the supplied directory and its `1.7.10`
subdirectory are inputs. Multi-release jars contribute the effective class for
the target release. Nested jars are listed only. Duplicate class names retain
all origins. Loader selection, runtime transformations and side filtering
require a separate game run.

- `summary.txt` counts groups by rule and lists GTNHLib registrations.
- `review.tsv` groups evidence by artifact, rule, class, method and descriptor.
  `command.gtnhlib` requires a dispatcher from GTNHLib as the receiver of
  Brigadier's `register`. `dispatcher.root` records `getRoot`. An `.access`
  has no recognized use of that value. A name passed as a map value alone
  never counts as a key.
- `snapshot.json` includes SHA-256, Forge annotation IDs and versions when
  present, effective class paths, caller fingerprints, duplicates and errors.
- `changes.tsv` separates archive, duplicate and caller changes. A repack can
  change a digest without changing any callers. A changed descriptor removes
  one caller and adds another. Keep reviewed baselines outside `build/` before
  running Gradle clean.

With `--check`, differences exit 1. Input or analysis errors exit 2. Check
the exit status before using a report. A scan with errors cannot be a baseline.

## Reviewing a finding

`Forge1710.java` lists MCP and SRG signatures. `Origins.java` and `Flows.java`
follow possible values through locals, branches, casts and selected conversions
within one method. Map and set evidence names the backing field when visible.
For same-class helpers returning `File`, the scanner follows one call into
the matching overload and reports parameters reaching a `File` constructor.
Other helpers, field round trips and reflection can hide flows. A comparison
alone does not establish ownership. Run the offline fixture with
`python3 -B tools/compat/test_scan.py` after caching the dependencies.

## From a caller to a replay

`routes.txt` maps a rule, caller class and method to a group in the
[shared catalog](../../src/main/resources/wawelauth-compat.txt). The scanner
checks the catalog against the mixin enum and the available runners. In
`review.tsv`, `matches` and `outside` compare the jar with the replay pins.
A dash means no comparison. Forks sharing a caller need disjoint pins.
Unknown builds stay unassigned when multiple routes compete.

`compatibility.tsv` flags duplicate mod IDs, versions outside a selector,
digest mismatches and unverified builds. With a baseline it also flags
previously patched methods where a caller disappeared or started using UUIDs
in a replacement jar. Check the upstream source and repeat the original
control before retiring a patch. A report never changes mixin selection.

Run `python3 -B tests/harness/matrix.py build/reports/after/snapshot.json` to
print the [dedicated replay plan](../../tests/harness/README.md#ownership-matrix-and-fuzzer).
The runtime enforces hashes for `digest` and `both` selectors. Other groups
may use an annotation, a container version or native target checks even when
the replay requires an exact jar. A `review` group installs no mixins.
