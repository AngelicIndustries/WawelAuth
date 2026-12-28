"""Offline checks for the live same-name replay's expectations."""
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

from collisions import (LOCAL, OTHER, check_patches, check_refusal, check_score, check_team, observe,
                        permission_result, server_score, visits)
from forge import CRUCIBLE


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

    def test_logged_rejection_does_not_excuse_starting_the_world(self):
        log = "Unsupported dedicated server for login.verify\nWawel Auth stops the server"
        check_refusal(log)
        for line in ["Preparing level", "Done (1s)", "SQLite database initialized", "WawelAuth server module started"]:
            self.assertRaises(RuntimeError, check_refusal, log + "\n" + line)
        self.assertRaises(RuntimeError, check_refusal, "unexpected shutdown")

    def test_verified_classes_alone_do_not_prove_execution(self):
        log = """[Patches] Verified forge-1614 login.verify on net.minecraft.server.network.NetHandlerLoginServer$1
[Patches] Verified forge-1614 scores.create on net.minecraft.scoreboard.Scoreboard
[Patches] Verified forge-1614 teams.membership on net.minecraft.scoreboard.ServerScoreboard
[Patches] Verified forge-1614 teams.sync on net.minecraft.server.management.ServerConfigurationManager
[Patches] Verified forge-1614 teams.save on net.minecraft.scoreboard.ScoreboardSaveData
"""
        self.assertRaises(RuntimeError, check_patches, log, "Forge")
        log += """[Patches] Executed forge-1614 login.verify on net.minecraft.server.network.NetHandlerLoginServer$1
[Patches] Executed forge-1614 teams.sync on net.minecraft.server.management.ServerConfigurationManager
"""
        check_patches(log, "Forge")
        self.assertRaises(RuntimeError, check_patches, log, "Forge", True)
        score = "[Patches] Executed forge-1614 scores.create on net.minecraft.scoreboard.Scoreboard\n"
        check_patches(log + score, "Forge", True)
        self.assertRaises(RuntimeError, check_patches, log + score + score, "Forge", True)
        self.assertRaises(RuntimeError, check_patches, log, "Crucible")
        self.assertRaises(RuntimeError, check_patches, log + log, "Forge")
        self.assertRaises(RuntimeError, check_patches, log.replace("NetHandlerLoginServer$1", "ThreadPlayerLookupUUID"),
                          "Forge")

    def test_crucible_missing_score_requires_a_fresh_native_reply(self):
        server = Mock(distribution=CRUCIBLE)
        server.process.poll.return_value = None
        empty = "Player WaTwin has no scores recorded"
        zero = "WaPoints: 0 (WaPoints)"
        # An older empty result and a current zero both fail the missing-row check.
        with patch("collisions.read", side_effect=[empty, empty + zero, empty + zero + empty]), \
                patch("forge.time.sleep") as retry:
            server_score(server, "WaTwin", "none")
        retry.assert_called_once()
        server.console.assert_called_once_with("minecraft:scoreboard players list WaTwin")

    def test_score_checks_do_not_accept_a_stale_observer(self):
        server = Mock()
        player = Mock()
        player.action.return_value = "none"
        observer = Mock()
        observer.action.return_value = "37"
        with patch("collisions.read", side_effect=["", "Player WaTwin has no scores recorded"]):
            self.assertRaisesRegex(RuntimeError, "received 37", check_score, server, player, observer, OTHER, "isolated")
        server.console.assert_called_once_with("scoreboard players list WaTwin")
        player.action.assert_called_once_with("score")
        observer.action.assert_called_once_with("score")
