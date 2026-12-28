"""Checks for the narrow Better Questing party view."""
import unittest
from unittest.mock import Mock, patch

from parties import NAME, check_rows, teams


class PartyRowsTest(unittest.TestCase):
    base = f"a:WawelTwin...:a:{NAME}"
    suffix = f"b:WawelTwin...:b:{NAME}_2"

    def test_invite_permission_denial_is_reported_immediately(self):
        owner = Mock()
        member = Mock()
        owner.action.return_value = "a OWNER"
        member.action.return_value = "b OWNER"
        denied = "[CHAT] I'm sorry, but you do not have permission to perform this command."
        with patch("parties.read", side_effect=["", "", denied]), patch("builtins.print"):
            self.assertRaisesRegex(RuntimeError, "server denied /gtnhteam invite", teams, owner, member)
        member.append.assert_not_called()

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
