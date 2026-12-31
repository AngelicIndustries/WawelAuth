"""Protocol 5 fixture checks. No process or network access."""
from io import BytesIO
import unittest
from unittest.mock import MagicMock, call, patch

import server_status


class StatusTest(unittest.TestCase):
    def test_hover_requires_current_name_and_uuid_on_both_pings(self):
        player = {"name": "WaAlpha", "id": "first"}
        good = {"online": 1, "sample": [player]}
        check = server_status.has_local_player_sample
        with patch("server_status.status_packets", side_effect=[[("none", good)], [("local", good)]]):
            self.assertTrue(check(25565, "WaAlpha", "first"))
        for bad in [
            {"online": 1}, {"online": 1, "sample": []}, {"online": 0, "sample": [player]},
            {"online": 1, "sample": [dict(player, name="WaBeta")]},
            {"online": 1, "sample": [dict(player, id="second")]},
        ]:
            for ordinary, marked in [(bad, good), (good, bad)]:
                with patch("server_status.status_packets", side_effect=[[("none", ordinary)], [("local", marked)]]):
                    self.assertFalse(check(25565, "WaAlpha", "first"))

    def test_two_players_require_exact_identity_pairs_in_either_order(self):
        roster = {"WaTwin": "second", "WaAlpha": "observer"}
        first = {"name": "WaTwin", "id": "second"}
        second = {"name": "WaAlpha", "id": "observer"}
        good = {"online": 2, "sample": [first, second]}
        for sample, expected in [([second, first], True), ([first], False), ([first, first], False),
                                 ([second, dict(first, id="old")], False), ([first, second, first], False)]:
            marked = dict(good, sample=sample)
            with patch("server_status.status_packets", side_effect=[[("none", good)], [("local", marked)]]):
                self.assertEqual(expected, server_status.has_local_roster(25565, roster))

    def test_split_fixture_uses_only_its_loopback_addresses(self):
        with patch("socket.create_connection") as connect:
            for bad in ("0.0.0.0", "example.test", "10.0.0.1"):
                with self.assertRaises(ValueError):
                    server_status.status_packets(25565, False, address=bad)
                with self.assertRaises(ValueError):
                    server_status.status_packets(25565, False, source=bad)
            connect.assert_not_called()
            sock = connect.return_value.__enter__.return_value
            sock.makefile.return_value = BytesIO(b"")
            with self.assertRaises(EOFError):
                server_status.status_packets(25565, False, address="127.0.0.2", source="127.0.0.4")
            connect.assert_called_once_with(("127.0.0.2", 25565), timeout=5, source_address=("127.0.0.4", 0))

    def test_reads_multiple_status_packets_before_pong(self):
        local = b'{"angellib":{"wawelauth":{"localAuthSupported":true}}}'
        plain = b'{"angellib":{}}'

        def packet(data):
            return bytes([2 + len(data), 0, len(data)]) + data

        response = packet(local) + packet(plain) + b"\x09\x01" + bytes(8)
        sock = MagicMock()
        sock.makefile.return_value = BytesIO(response)
        with patch("socket.create_connection") as connect:
            connect.return_value.__enter__.return_value = sock
            self.assertEqual(["local", "none"], server_status.replies(25565, True))
            connect.assert_called_once_with(("127.0.0.1", 25565), timeout=5, source_address=("127.0.0.1", 0))
        handshake = sock.sendall.call_args_list[0].args[0]
        self.assertTrue(handshake.endswith(b"127.0.0.1\x00\x00\x01\x01\x00"))

    def test_legacy_status_keeps_the_real_port_and_marks_the_hostname(self):
        with patch("socket.create_connection") as connect:
            sock = connect.return_value.__enter__.return_value
            sock.makefile.return_value = BytesIO(b"\x09\x01" + bytes(8))
            server_status.status_packets(25565, False, legacy=True)
            handshake = sock.sendall.call_args_list[0].args[0]
            self.assertTrue(handshake.endswith(b"127.0.0.1\0angellib\0\x63\xdd\x01\x01\x00"))

    def test_requires_one_reply_and_no_metadata_on_ordinary_connections(self):
        for before, marked, after in [
            (["none"], ["local", "none"], ["none"]),
            (["none"], ["local", "local"], ["none"]),
            (["none"], ["none"], ["none"]),
            (["local"], ["local"], ["none"]),
            (["none"], ["local"], ["local"]),
        ]:
            with patch("server_status.replies", side_effect=[before, marked, after]):
                self.assertRaises(RuntimeError, server_status.check_local_status, 25565)
        with patch("server_status.replies", side_effect=[["none"], ["local"], ["none"]]) as replies:
            with patch("builtins.print"):
                server_status.check_local_status(25565)
            self.assertEqual([call(25565, False), call(25565, True), call(25565, False)], replies.call_args_list)

    def test_status_size_and_types_are_checked(self):
        payload = b'{"angellib":{"wawelauth":{"localAuthSupported":"false"}}}'
        for data in [b"\x03{}", b"\x02{}x", bytes([len(payload)]) + payload]:
            self.assertRaises(ValueError, server_status.read_status, BytesIO(data))
        self.assertRaises(EOFError, server_status.varint, BytesIO(b"\x80"))
        self.assertRaises(ValueError, server_status.varint, BytesIO(b"\x80" * 5))
        self.assertEqual(300, server_status.varint(BytesIO(b"\xac\x02")))
