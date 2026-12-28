"""Offline checks for the automatic objective replay."""
import unittest
from unittest.mock import Mock, patch

from automatic_scores import NAME, VICTIM, rows, server_row, verify


class AutomaticScoresTest(unittest.TestCase):
    def test_console_waits_for_complete_reply_for_exact_name(self):
        log = ("Showing 2 tracked objective(s) for WaTwin_2:\n"
               "[Server thread/INFO]: - WaHealth: 20 (WaHealth)\n")
        self.assertIsNone(server_row(log, NAME))
        self.assertIsNone(server_row(log, VICTIM))
        other = "Showing 1 tracked objective(s) for WaTwin:\n- WaDeaths: 3 (WaDeaths)\n"
        self.assertIsNone(server_row(log + other, VICTIM))
        self.assertEqual(server_row(log + other, NAME), {"WaDeaths": 3})
        self.assertEqual(server_row(log + "- WaStat: 0 (WaStat)\n", VICTIM), {"WaHealth": 20, "WaStat": 0})

    def test_duplicate_or_mismatched_names_cannot_fill_a_row(self):
        header = "Showing 2 tracked objective(s) for WaTwin:\n- WaTotal: 2 (WaTotal)\n"
        with self.assertRaises(RuntimeError):
            server_row(header + "- WaTotal: 2 (WaTotal)", NAME)
        self.assertIsNone(server_row(header + "- WaDeaths: 2 (WaKills)", NAME))

    def test_only_the_attacker_has_kills(self):
        initial = rows(0, 20)
        self.assertNotIn("WaDeaths", initial[VICTIM])
        self.assertNotIn("WaKills", initial[NAME])
        final = rows(2, 8)
        self.assertEqual(final[NAME], {"WaHealth": 8, "WaPoints": 37, "WaTotal": 2, "WaKills": 2})
        self.assertEqual(final[VICTIM], {"WaHealth": 20, "WaPoints": 9, "WaDeaths": 2, "WaStat": 2})

    def test_rejects_stale_server_and_client_scores(self):
        server, first, second = Mock(), Mock(), Mock()
        log = "Showing 1 tracked objective(s) for WaTwin:\n- WaHealth: 14 (WaHealth)\n"
        with patch("automatic_scores.read", side_effect=["", log]):
            with self.assertRaisesRegex(RuntimeError, "server scores"):
                verify(server, [first], {NAME: {"WaHealth": 8}})
        first.action.return_value = "none none 14"
        second.action.return_value = "none 0 14"
        with patch("automatic_scores.read", side_effect=["", log]):
            with self.assertRaisesRegex(RuntimeError, "received none 0 14"):
                verify(server, [first, second], {NAME: {"WaHealth": 14}})
