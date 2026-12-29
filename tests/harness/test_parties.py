"""Checks for the narrow Better Questing party view."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

from parties import NAME, SHARED_PERMISSION, check_permissions, check_rows, configure_crucible, teams


class CommandRegistrationTest(unittest.TestCase):
    def test_distinguishes_all_three_roots_and_checks_complete_receipts(self):
        roots = ("brigadier", "gtnhteam", "gtnhteam_admin")
        prefix = "Registered command gtnhlib:{} with permission node "
        shared = "\n".join(prefix.format(root) + SHARED_PERMISSION for root in roots)
        lines = [prefix.format(root) + "gtnhlib.brigadier." + root for root in roots]
        separate = "\n".join(lines)
        check_permissions(shared, False)
        check_permissions(separate, True)
        self.assertRaises(RuntimeError, check_permissions, separate, False)
        for invalid in (shared, "\n".join(lines[:2]), separate + "\n" + lines[2],
                        separate.replace("brigadier.gtnhteam_admin", "brigadier.gtnhteam")):
            self.assertRaises(RuntimeError, check_permissions, invalid, True)

    def test_candidate_receives_only_the_player_command_grant(self):
        with tempfile.TemporaryDirectory() as temp, patch("builtins.print"):
            root = Path(temp)
            primary = Mock(root=root / "server")
            mods = primary.root / "mods"
            mods.mkdir(parents=True)
            library = mods / "gtnhlib-release.jar"
            library.write_bytes(b"release")
            candidate = root / "candidate.jar"
            candidate.write_bytes(b"candidate")
            configure_crucible(primary, candidate)
            self.assertEqual(library.read_bytes(), candidate.read_bytes())
            self.assertEqual((primary.root / "permissions.yml").read_text(),
                             "gtnhlib.brigadier.gtnhteam:\n  default: true\n")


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
