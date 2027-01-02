"""Picker fixture checks without starting Minecraft or touching a launcher profile."""
from http.client import HTTPConnection
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import Mock

from forge1201 import BETA, HOST, fixture
from forge1201_gui import LoginFixture, Window, client_config, launch_args, local_providers, server_list


class LauncherFixtureTest(unittest.TestCase):
    def test_launcher_startup_and_provider_profile(self):
        with fixture(LoginFixture) as (_, issuer):
            local_providers(issuer)

            def get(path):
                client = HTTPConnection(HOST, issuer.server_port, timeout=3)
                try:
                    client.request("GET", "/second/" + path)
                    response = client.getresponse()
                    self.assertEqual(response.status, 200)
                    return json.load(response)
                finally:
                    client.close()

            attributes = get("minecraftservices/player/attributes")
            self.assertTrue(attributes["privileges"]["multiplayerServer"]["enabled"])
            self.assertEqual(get("minecraftservices/privacy/blocklist"), {"blockedProfiles": []})
            path = f"sessionserver/session/minecraft/profile/{BETA.hex}?unsigned="
            public = get(path + "true")
            signed = get(path + "false")
            self.assertEqual(public["id"], BETA.hex)
            self.assertTrue(signed["properties"][0].pop("signature"))
            self.assertEqual(public, signed)
            self.assertEqual(issuer.signins, 0)


class PickerTest(unittest.TestCase):
    def setUp(self):
        self.ui = Window.__new__(Window)
        self.ui.args = SimpleNamespace(chat=None, ncr_server=None)
        self.ui.popup = Mock()
        self.ui.click = Mock()

    def test_pause_menu_uses_the_loader_specific_disconnect_row(self):
        self.ui.x = Mock()
        for fabric, y in ((True, 364), (False, 400)):
            with self.subTest(fabric=fabric):
                self.ui.args.fabric_client = fabric
                self.ui.leave_game()
                self.ui.click.assert_called_with(480, y)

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


class FabricLaunchTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.args = SimpleNamespace(fabric_client=True, client=self.root / "installer", fjord=self.root / "fjord",
                                    java="java", api_hosts=False)
        for spec in ("net.minecraft/1.20.1", "org.lwjgl3/3.3.1"):
            target = self.args.fjord / "meta" / (spec + ".json")
            target.parent.mkdir(parents=True)
            target.write_text('{"libraries":[]}')
        self.minecraft = self.args.fjord / "libraries/com/mojang/minecraft/1.20.1/minecraft-1.20.1-client.jar"
        self.minecraft.parent.mkdir(parents=True)
        self.minecraft.touch()
        self.libs = self.args.client / "libraries"
        self.loader = self.add("net/fabricmc/fabric-loader/0.20.1/loader.jar")
        self.add("net/fabricmc/intermediary/1.20.1/intermediary.jar")

    def add(self, name):
        path = self.libs / name
        path.parent.mkdir(parents=True)
        path.touch()
        return path

    def test_installer_provides_libraries_but_never_the_server_jar(self):
        self.add("net/minecraft/server/1.20.1/server.jar")
        argv = launch_args(self.args, self.root / "game")
        cp = argv[argv.index("-cp") + 1].split(":")
        self.assertIn(str(self.minecraft), cp)
        self.assertIn(str(self.loader), cp)
        self.assertFalse(any(path.endswith("server.jar") for path in cp))
        self.assertIn("net.fabricmc.loader.impl.launch.knot.KnotClient", argv)

    def test_stock_e4mc_control_loads_fabric_api_without_wa(self):
        self.args.fabric_api = self.root / "api.jar"
        self.args.fabric_api.write_bytes(b"api")
        self.args.e4mc_control = True
        game = self.root / "game"
        client_config(game, self.args, 25565, [])
        self.assertEqual(list((game / "mods").iterdir()), [game / "mods/fabric-api.jar"])

    def test_multiple_loader_versions_are_ambiguous(self):
        self.add("net/fabricmc/fabric-loader/other/loader.jar")
        with self.assertRaisesRegex(RuntimeError, "one version"):
            launch_args(self.args, self.root / "game")
