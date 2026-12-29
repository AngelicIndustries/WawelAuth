"""Offline catalog, replay planning, model and region fixtures."""
import gzip
import json
from pathlib import Path
import struct
import tempfile
import unittest
import zlib

import catalog
import matrix
import ownership
import region_owners


class CatalogTest(unittest.TestCase):
    def test_invalid_selections(self):
        header = "@ forge forge-1614 -"
        group = "TEST equipment digest Mod test forge"
        for rows in ([group, group], [group, "+ 1.0 -"], [group, "+ 1.0 bad"],
                     [group.replace("forge", "other")], [header], ["+ 1.0 -"]):
            with self.subTest(rows=rows), self.assertRaises(ValueError):
                catalog.parse([header, *rows])

    def test_runners_exist(self):
        for group in catalog.GROUPS.values():
            if group.runner != "-":
                self.assertTrue((matrix.HERE / (group.runner + ".py")).is_file(), group.name)

    def test_plan_requires_a_unique_build(self):
        digest = next(iter(catalog.GROUPS["BAUBLES_EXPANDED"].pins))
        archive = dict(mods={"Baubles": "2.3.2-GTNH"}, sha256=digest)
        snapshot = dict(artifacts={"one.jar": archive}, sites=[], errors=[])
        def plan():
            return list(matrix.plan(snapshot, ["forge", "crucible"], ["BAUBLES_EXPANDED"]))
        self.assertEqual([(c.server, c.options) for c in plan()],
                         [(s, flags) for s in ("forge", "crucible") for flags in ((), ("--wa-disabled",))])
        snapshot["artifacts"]["second.jar"] = dict(archive, sha256="0"*64)
        self.assertTrue(all("duplicate mod" in c.blocked for c in plan()))
        del snapshot["artifacts"]["one.jar"]
        self.assertTrue(all("0 matching" in c.blocked for c in plan()))
        snapshot["errors"].append("failed scan")
        with self.assertRaises(RuntimeError):
            plan()

    def test_reduced_trace_added_on_each_platform(self):
        snapshot = dict(artifacts={}, sites=[], errors=[])
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "trace.json"
            path.write_text(json.dumps(dict(actions=["reserve 6 Twin", "reserve 3 Twin"])))
            jobs = list(matrix.plan(snapshot, catalog.PLATFORMS, traces=[path]))
            self.assertEqual([job.server for job in jobs if job.options == ("--live", "--trace", str(path))],
                             ["forge", "crucible"])

    def test_no_inferred_fork_or_missing_companion(self):
        digest = catalog.pin("BAUBLES_CLASSIC")
        snapshot = dict(artifacts={"classic.jar": dict(mods={}, sha256=digest)}, sites=[], errors=[])
        case, = matrix.plan(snapshot, ["forge", "crucible"], ["BAUBLES_CLASSIC"])
        self.assertIn("thaumcraft", case.blocked)
        other, = matrix.plan(snapshot, ["crucible"], ["BAUBLES_CLASSIC"])
        self.assertIn("platform", other.blocked)


class OwnershipTest(unittest.TestCase):
    def test_only_admitted_names_persist(self):
        actions = ["reserve 1 Twin", "lookup Twin", "join 1 X", "join 2 twin", "cancel 1", "reserve 3 Twin",
                   "restart", "admit 3", "join 1 Twin", "join 2 New", "get 2", "lookup TWIN_2"]
        self.assertEqual(list(ownership.oracle(actions)), [
            "Twin", "-", "busy", "twin_2", "released", "Twin", "restarted", "-", "Twin", "twin_2", "New/twin_2", "2/twin_2"])

    def test_live_seeds_cover_both_owners(self):
        for seed, expected in ((67, "Changed/Twin"), (68, "Changed/Twin_2")):
            self.assertEqual(list(ownership.oracle(ownership.fixture(seed) + ["get 1"]))[-1], expected)

    def test_reduce_preserves_the_observed_failure(self):
        trace = ["restart", "join 4 X", "reserve 1 Twin", "get 1", "join 2 Twin", "lookup Twin"]
        def fails(actions):
            actual = [v.replace("_2", "") for v in ownership.oracle(actions)]
            diff = ownership.difference(actions, actual)
            return diff and diff[1] == ("join 2 Twin", "Twin_2", "Twin")
        reduced = ownership.minimize(trace, fails)
        self.assertEqual(reduced, ["reserve 1 Twin", "join 2 Twin"])
        self.assertTrue(fails(reduced))
        for action in reduced:
            self.assertFalse(fails([action]))

    def test_exception_receipt_ends_only_its_trace(self):
        trace = ["reserve 1 Twin", "admit 1", "get 1"]
        symptom = "ERROR java.lang.IllegalStateException test.run(Test.java:1)"
        self.assertEqual(ownership.difference(trace, ["Twin", symptom]), (1, ("admit 1", "Twin", symptom)))
        with self.assertRaises(RuntimeError):
            ownership.difference(trace, ["Twin"])

    def test_trace_is_data_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "trace.json"
            for actions in ([], ["drop"], ["get 0"], ["join 1 A;restart"], ["get 2\nget 3"], [None]):
                path.write_text(json.dumps(dict(actions=actions)))
                with self.assertRaises(RuntimeError):
                    ownership.checked_trace(path)


class RegionTest(unittest.TestCase):
    def test_only_direct_owner_fields_are_reported(self):
        raw = (b'\x0a\0\0\x0a\0\x05Level\x09\0\x08Entities\x0a\0\0\0\x01'
               b'\x08\0\x02id\0\x04Item\x08\0\x05Owner\0\x04Twin'
               b'\x0a\0\x03tag\x08\0\x05Owner\0\x05Other\0\0\0\0')
        with tempfile.TemporaryDirectory() as tmp:
            region = Path(tmp) / "r.0.0.mca"
            for codec, compress in ((1, gzip.compress), (2, zlib.compress)):
                data = compress(raw)
                blob = struct.pack(">I", 513).ljust(8192, b'\0') + struct.pack(">IB", len(data)+1, codec) + data
                region.write_bytes(blob.ljust(12288, b'\0'))
                before = region.read_bytes()
                hint, = region_owners.hints(region)
                self.assertEqual((hint["id"], hint["fields"]), ("Item", {"Owner": "Twin"}))
                self.assertEqual(region.read_bytes(), before)
                for invalid in (blob[:200], blob[:-1], blob[:8192] + struct.pack(">IB", 4096, codec) + data):
                    region.write_bytes(invalid)
                    with self.assertRaises(ValueError):
                        list(region_owners.hints(region))
