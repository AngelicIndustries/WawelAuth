"""Synthetic log checks for the manual launcher and browser replays."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest

from forge1201_live import MICROSOFT, ImportRestart, RestartCheck, launch_stamp, seed_owner, stage, verified_providers, verify


class LauncherChatTest(unittest.TestCase):
    owners = [{"name": "Launch", "issuer": MICROSOFT},
              {"name": "WaBeta", "issuer": "http://127.0.0.1:1234/second/sessionserver"}]
    client = "[CHAT] <Launch> wa-before\n[CHAT] <Launch> wa-after\n"
    events = ["<Launch> wa-before", "WaBeta joined the game", "Launch joined the game", "<Launch> wa-after"]

    @staticmethod
    def log(events):
        return "".join("[Server thread/INFO] [minecraft/MinecraftServer]: " + event + "\n" for event in events)

    def test_import_requires_two_launches_and_the_same_bound_microsoft_profile(self):
        owners = [dict(self.owners[0], id="test-profile")]
        before = self.log([self.events[0]])
        after = before + self.log([self.events[-1]])
        saved = b"wawelAccountId test-profile"
        replay = ImportRestart()
        self.assertFalse(replay.check(before, owners, self.client, 1, saved))
        self.assertFalse(replay.check(after, owners, self.client, 1, saved))
        self.assertFalse(replay.check(after, owners, self.client, 2, saved))
        after += self.log([self.events[-1]])
        client = "[CHAT] <Launch> wa-after"
        self.assertFalse(replay.check(after, owners, client, 2, saved + b"wawelLauncher"))
        self.assertFalse(replay.check(after, owners, client, 2, b"wawelAccountId other"))
        self.assertFalse(replay.check(after, [dict(owners[0], issuer="other")], client, 2, saved))
        self.assertTrue(replay.check(after, owners, client, 2, saved))

    def test_same_launcher_must_return(self):
        self.assertTrue(verify(self.log(self.events), self.owners, self.client))
        for index in range(len(self.events)):
            with self.subTest(index=index):
                self.assertFalse(verify(self.log(self.events[:index] + self.events[index + 1:]), self.owners, self.client))
        self.assertFalse(verify(self.log(self.events[:-1] + ["<Other> wa-after"]), self.owners, self.client))

    def test_relaunch_between_signed_messages_cannot_pass(self):
        self.assertFalse(verify(self.log(self.events), self.owners, "[CHAT] <Launch> wa-after"))
        self.assertFalse(verify(self.log(self.events), self.owners, "[CHAT] <Launch> wa-before"))

    def test_unsigned_chat_cannot_pass(self):
        for index in (0, 3):
            events = list(self.events)
            events[index] = "[Not Secure] " + events[index]
            self.assertFalse(verify(self.log(events), self.owners, self.client))

    def test_wrong_issuer_fails(self):
        with self.assertRaises(RuntimeError):
            verify(self.log(self.events), self.owners[1:], self.client)

    def test_browser_verification_needs_an_exact_issuer_and_ordered_disconnect(self):
        servers = [dict(name="One", sessionServerUrl="https://one.example/sessionserver"),
                   dict(name="Two", sessionServerUrl="https://two.example/sessionserver")]
        owners = [dict(name="Test", issuer=servers[0]["sessionServerUrl"]),
                  dict(name="Test_2", issuer=servers[1]["sessionServerUrl"])]
        events = ["Test_2 left the game", "Test joined the game", "Test left the game", "Test_2 joined the game"]
        self.assertEqual(verified_providers(self.log(events), owners, servers), {"One"})
        events.append("Test_2 left the game")
        self.assertEqual(verified_providers(self.log(events), owners, servers), {"One", "Two"})
        owners[0]["issuer"] += "/other"
        self.assertEqual(verified_providers(self.log(events), owners, servers), {"Two"})

    def test_assigned_launcher_needs_both_owners_and_the_suffix_on_both_messages(self):
        original = "LongLauncherName"
        name = original[:14] + "_2"
        log = self.log(self.events).replace("Launch", name)
        client = self.client.replace("Launch", name)
        with TemporaryDirectory() as root:
            path = Path(root) / "world/data/wawelauth-names.json"
            seed_owner(path, original, "http://127.0.0.1:1234/first/sessionserver")
            with self.assertRaises(FileExistsError):
                seed_owner(path, original, MICROSOFT)
            owners = json.loads(path.read_text())
        owners.extend([dict(name=name, original=original, id="launcher", issuer=MICROSOFT), self.owners[1]])
        self.assertTrue(verify(log, owners, client, original))
        self.assertFalse(verify(self.log(self.events), self.owners, self.client, original))
        self.assertFalse(verify(log, owners, self.client, original))
        with self.assertRaises(RuntimeError):
            verify(log, owners[1:], client, original)
        owners[0]["id"] = "launcher"
        with self.assertRaises(RuntimeError):
            verify(log, owners, client, original)

    def test_reused_instance_preserves_existing_settings_and_removes_temporary_trust(self):
        with TemporaryDirectory() as root:
            game = Path(root)
            config = game / "config/wawelauth/local.json"
            config.parent.mkdir(parents=True)
            wa = game / "mods/wawelauth.jar"
            wa.parent.mkdir()
            wa.write_bytes(b"test")
            args = SimpleNamespace(reuse_port=1234, wa=wa)
            fixtures = [{"name": "Example", "apiRoot": "http://127.0.0.1:1234/fixture"}]
            with self.assertRaises(TimeoutError):
                with stage(game, args, 1234, fixtures):
                    self.assertFalse(json.loads(config.read_text())["useOsConfigDir"])
                    self.assertTrue((config.parent / "client").is_dir())
                    raise TimeoutError()
            self.assertFalse(config.exists())
            config.write_text("existing")
            with self.assertRaises(FileExistsError):
                with stage(game, args, 1234, fixtures):
                    self.fail()
            self.assertFalse((config.parent / "client").is_symlink())
            self.assertFalse((config.parent / "default-providers").is_symlink())
            with stage(game, args, 1234, []):
                self.assertEqual(config.read_text(), "existing")
            self.assertEqual(config.read_text(), "existing")


class BrowserRestartTest(unittest.TestCase):
    servers = [dict(name="One", sessionServerUrl="https://one.example/sessionserver"),
               dict(name="Two", sessionServerUrl="https://two.example/sessionserver")]
    owners = [dict(name="Test", issuer=servers[0]["sessionServerUrl"], id="a"),
              dict(name="Test_2", issuer=servers[1]["sessionServerUrl"], id="b")]
    first = LauncherChatTest.log(["Test joined the game", "Test left the game"])
    second = LauncherChatTest.log(["Test_2 joined the game", "Test_2 left the game"])
    before = first + second

    def setUp(self):
        self.check = RestartCheck()
        self.assertFalse(self.check.check("", self.owners, self.servers, "start"))

    def restart(self):
        self.assertFalse(self.check.check(self.before, self.owners, self.servers, "start"))
        self.assertFalse(self.check.check(self.before, self.owners, self.servers, "next"))

    def test_rejoin_must_match_the_last_selection_and_both_identities(self):
        self.restart()
        self.assertFalse(self.check.check(self.before + self.second, self.owners, self.servers, "next"))
        self.assertTrue(self.check.check(self.before + self.second + self.first, self.owners, self.servers, "next"))

    def test_wrong_first_account_after_restart_fails(self):
        self.restart()
        with self.assertRaises(RuntimeError):
            self.check.check(self.before + self.before, self.owners, self.servers, "next")

    def test_replacement_character_does_not_count(self):
        self.restart()
        changed = [dict(self.owners[0], id="other"), self.owners[1]]
        with self.assertRaises(RuntimeError):
            self.check.check(self.before + self.second + self.first, changed, self.servers, "next")

    def test_no_restart_cannot_pass(self):
        self.assertFalse(self.check.check(self.before, self.owners, self.servers, "start"))
        self.assertFalse(self.check.check(self.before * 2, self.owners, self.servers, "start"))

    def test_log_rotation_does_not_combine_partial_runs(self):
        self.restart()
        partial = self.before + self.second
        self.assertFalse(self.check.check(partial, self.owners, self.servers, "next"))
        self.assertFalse(self.check.check(partial, self.owners, self.servers, "third"))
        self.assertFalse(self.check.check(partial + self.second, self.owners, self.servers, "third"))

    def test_stamp_ignores_appends_and_waits_for_a_new_log(self):
        with TemporaryDirectory() as root:
            game = Path(root)
            log = game / "logs/latest.log"
            log.parent.mkdir()
            self.assertIsNone(launch_stamp(game))
            log.write_bytes(b"short")
            self.assertIsNone(launch_stamp(game))
            log.write_bytes(b"A" * 24)
            stamp = launch_stamp(game)
            log.write_bytes(b"A" * 24 + b"more lines")
            self.assertEqual(launch_stamp(game), stamp)
            log.write_bytes(b"B" * 24)
            self.assertNotEqual(launch_stamp(game), stamp)
