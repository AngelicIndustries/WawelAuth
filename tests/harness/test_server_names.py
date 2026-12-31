"""Offline checks for refusal and legacy name review in server_names.py."""
from argparse import Namespace
from contextlib import closing
from pathlib import Path
import sqlite3
import tempfile
import unittest
from unittest.mock import Mock, patch

from collisions import LOCAL, OTHER, player_file
from forge import Server
from velocity_worlds import STATION, approve_fixture
from server_names import approve_review, check_owner, expect_refusal


class ServerNamesTest(unittest.TestCase):
    def test_review_maps_by_uuid_in_either_order(self):
        ids = {LOCAL: "a", OTHER: "b"}
        rows = [{"uuid": "b", "provider": OTHER}, {"uuid": "a", "provider": LOCAL}]
        for owner, suffix in [(LOCAL, OTHER), (OTHER, LOCAL)]:
            review = {"approved": False, "players": rows}
            approve_review(review, ids, {owner: "WaTwin", suffix: "WaTwin_2"})
            self.assertIs(review["approved"], True)
            self.assertEqual({row["uuid"]: row["name"] for row in rows},
                             {ids[owner]: "WaTwin", ids[suffix]: "WaTwin_2"})
            self.assertTrue(all(row["original"] == "WaTwin" for row in rows))

    def test_review_does_not_approve_incomplete_or_wrong_evidence(self):
        first = {"uuid": "a", "provider": LOCAL}
        second = {"uuid": "b", "provider": OTHER}
        for players in ([first], [first, first, second], [first, dict(second, provider=LOCAL)]):
            review = {"approved": False, "players": players}
            with self.assertRaises(RuntimeError):
                approve_review(review, {LOCAL: "a", OTHER: "b"}, {LOCAL: "WaTwin", OTHER: "WaTwin_2"})
            self.assertIs(review["approved"], False)

    def test_station_owner_requires_known_uuids_and_a_complete_review(self):
        def player(uid, name, issuer):
            return None, Namespace(identity=uid, name=name), Namespace(root=Path(issuer))

        pending = [player("b", "Jack_2", "other"), player("a", "Jack", "issuer")]
        players = [{"uuid": "a", "provider": "issuer"}, {"uuid": "b", "provider": "other"}]
        station = dict(name="Jack", source=STATION, uuid="", original="", provider="")
        invite = dict(station, name="Jack_3", source="Galacticraft station invite")
        for rows in ([station], [station, invite, invite], [dict(station, uuid="b"), invite]):
            review = dict(approved=False, players=players, legacyNames=rows)
            with self.assertRaises(RuntimeError):
                approve_fixture(review, pending)
            self.assertFalse(review["approved"])
        review = dict(approved=False, players=players, legacyNames=[invite, station])
        approve_fixture(review, pending)
        self.assertEqual(station["uuid"], "a")
        self.assertEqual(invite["uuid"], "")
        self.assertEqual([(p["original"], p["name"]) for p in players], [("Jack", "Jack"), ("Jack", "Jack_2")])

    def test_disconnect_requires_the_expected_message_and_no_new_admission(self):
        login = "[Server thread/INFO]: WaTwin[/127.0.0.1:55000] logged in with entity id 1 at (1, 2, 3)"
        actor = Mock()
        actor.action.side_effect = ["ok", "Install WA", "absent"]
        with patch("server_names.read", return_value=login):
            expect_refusal(actor, Mock(), "Install WA")
        for message, log in [("Invalid session", ""), ("Install WA", login),
                             ("Install WA", login.replace("WaTwin", "WaTwin_2")),
                             ("Install WA", "WaTwin_2 left the game")]:
            actor.action.side_effect = ["ok", message, "absent"]
            with patch("server_names.read", side_effect=["", log]):
                self.assertRaises(RuntimeError, expect_refusal, actor, Mock(), "Install WA")

    def test_refusal_must_not_leave_any_player_state(self):
        with tempfile.TemporaryDirectory() as tmp:
            server = Server(Path(tmp), "", 25565, "local")
            server.db.parent.mkdir(parents=True)
            with closing(sqlite3.connect(server.db, isolation_level=None)) as db:
                db.execute("CREATE TABLE server_names (name, profile_uuid)")
                db.execute("CREATE TABLE user_list_provider_bindings (list_type, profile_uuid, provider_key)")
                db.execute("INSERT INTO server_names VALUES ('WaTwin', 'a')")
                db.execute("INSERT INTO user_list_provider_bindings VALUES ('JOINED_PLAYERS', 'a', 'Zeta')")
                check_owner(server, "a", "b")
                db.execute("INSERT INTO server_names VALUES ('WaTwin_2', 'b')")
                self.assertRaisesRegex(RuntimeError, "directory", check_owner, server, "a", "b")
                db.execute("DELETE FROM server_names WHERE profile_uuid = 'b'")
                db.execute("INSERT INTO user_list_provider_bindings VALUES ('JOINED_PLAYERS', 'b', 'local')")
                self.assertRaisesRegex(RuntimeError, "bindings", check_owner, server, "a", "b")
                db.execute("DELETE FROM user_list_provider_bindings WHERE profile_uuid = 'b'")
                player = player_file(server, "b")
                player.parent.mkdir(parents=True)
                player.touch()
                self.assertRaisesRegex(RuntimeError, "player data", check_owner, server, "a", "b")
