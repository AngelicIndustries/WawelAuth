"""Picker fixture checks without starting Minecraft or touching a launcher profile."""
from types import SimpleNamespace
import unittest
from unittest.mock import Mock

from forge1201_gui import HOST, Window, server_list


class PickerTest(unittest.TestCase):
    def setUp(self):
        self.ui = Window.__new__(Window)
        self.ui.args = SimpleNamespace(chat=None, ncr_server=None)
        self.ui.popup = Mock()
        self.ui.click = Mock()

    def test_empty_join_reserves_space_but_has_no_selectable_row(self):
        self.ui.picker_ready(0, pending=True)
        with self.assertRaisesRegex(RuntimeError, "row does not exist"):
            self.ui.pick_row(0)
        self.ui.pick_action(0)
        self.ui.click.assert_called_once_with(440, 252)

    def test_saved_and_lan_servers_start_at_the_first_stored_account(self):
        for options, y in (({}, 232), (dict(lan=True, pending=True), 252)):
            with self.subTest(options=options):
                self.ui.picker_ready(1, **options)
                self.ui.pick_row(0)
                self.ui.click.assert_called_with(440, y)
                with self.assertRaisesRegex(RuntimeError, "row does not exist"):
                    self.ui.pick_row(1)

    def test_world_keeps_fallback_before_saved_account(self):
        self.ui.picker_ready(1, world=True)
        self.ui.pick_row(0)
        self.ui.click.assert_called_with(440, 248)
        self.ui.pick_row(1)
        self.ui.click.assert_called_with(440, 280)

    def test_only_the_upgrade_fixture_has_a_second_prebound_server(self):
        ordinary = server_list(25565)
        upgrade = server_list(25565, old_launcher=True)
        self.assertNotIn(b"wawelLauncher", ordinary)
        prefix = b"servers\x0a\0\0\0"
        self.assertTrue(upgrade.startswith(ordinary[:-1].replace(prefix + b"\1", prefix + b"\2")))
        self.assertEqual(upgrade.count(b"wawelLauncher\1"), 1)
        self.assertEqual(upgrade.count(f"{HOST}:25565".encode()), 3)
        self.assertNotIn(b"wawelAccountId", upgrade)
