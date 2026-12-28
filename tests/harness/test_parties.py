"""Checks for the narrow Better Questing party view."""
import unittest

from parties import NAME, check_rows


class PartyRowsTest(unittest.TestCase):
    base = f"a:WawelTwin...:a:{NAME}"
    suffix = f"b:WawelTwin...:b:{NAME}_2"

    def test_either_order(self):
        check_rows(f"{self.base} {self.suffix}", "a", "b")
        check_rows(f"{self.suffix} {self.base}", "a", "b")

    def test_wrong_binding_or_tooltip(self):
        for wrong in (self.suffix.replace(":b:", ":a:"), self.suffix.replace(":b:", ":WawelTwin...:"),
                      self.suffix.removesuffix("_2"), self.suffix.replace(NAME + "_2", "-")):
            with self.subTest(row=wrong), self.assertRaises(RuntimeError):
                check_rows(f"{self.base} {wrong}", "a", "b")

    def test_missing_duplicate_or_distinct_labels(self):
        for wrong in ("", self.base, "b:bbb...:b:other", self.suffix.replace("WawelTwin...", NAME + "_2")):
            with self.subTest(row=wrong), self.assertRaises(RuntimeError):
                check_rows(f"{self.base} {wrong}", "a", "b")
