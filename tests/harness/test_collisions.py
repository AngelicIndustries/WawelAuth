"""Offline checks for the live same-name replay's expectations."""
from types import SimpleNamespace
import unittest
from unittest.mock import Mock

from collisions import LOCAL, OTHER, check_team, observe, permission_result, visits


class CollisionTest(unittest.TestCase):
    def test_fixed_replay_switches_both_ways(self):
        self.assertEqual(([LOCAL, OTHER], [OTHER, LOCAL]), visits(None))

    def test_generated_replays_always_cover_both_issuers_and_restart(self):
        orders = set()
        for seed in range(100):
            before, after = visits(seed)
            self.assertEqual((before, after), visits(seed))
            self.assertEqual(set(before[:2]), {LOCAL, OTHER})
            self.assertEqual(after[:2], before[:2][::-1])
            orders.add(before[0])
            for series in (before, after):
                self.assertLessEqual(3, len(series))
                self.assertLessEqual(len(series), 5)
                self.assertEqual(set(series), {LOCAL, OTHER})
        self.assertEqual(orders, {LOCAL, OTHER})

    def test_team_regression_is_explicit_and_bidirectional(self):
        check_team(LOCAL, "TwinRed", True, False)
        check_team(OTHER, "none", True, False)
        check_team(OTHER, "none", False, True)
        check_team(OTHER, "TwinRed", True, True)
        for issuer, team, joined, baseline in [
            (OTHER, "TwinRed", True, False), (OTHER, "none", True, True),
            (OTHER, "TwinRed", False, True), (LOCAL, "none", True, False)
        ]:
            self.assertRaises(RuntimeError, check_team, issuer, team, joined, baseline)

    def test_permission_result_uses_the_client_message(self):
        self.assertIsNone(permission_result("ran chat /say WaPermissionCheck"))
        self.assertIsNone(permission_result("[CHAT] [Other] WaPermissionCheck"))
        self.assertEqual("allowed", permission_result("game [CHAT] [WaTwin] WaPermissionCheck\n"))
        for message in ["You do not have permission to use this command",
                        "I'm sorry, but you do not have permission to perform this command."]:
            self.assertEqual("denied", permission_result("[CHAT] " + message))

    def test_wrong_skin_is_a_failure_even_if_it_later_changes(self):
        client = SimpleNamespace(action=Mock(side_effect=["176bd4", "d44617"]), process=Mock())
        self.assertRaisesRegex(RuntimeError, "received 176bd4", observe, client, "skin", "d44617")
        client.action.assert_called_once_with("skin")
