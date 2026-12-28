"""No jars or network required. Run with unittest discovery in tests/harness."""
from contextlib import closing
import json
from pathlib import Path
import sqlite3
import sys
import tempfile
import unittest

import forge


class FixtureTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        self.game = self.root / "game"
        forge.private_game(self.root, self.game)
        self.cfg = self.game / "config/wawelauth"

    def test_only_explicit_local_bootstrap_passes(self):
        forge.preflight(self.root, self.game)
        for value in ["{}", '{"useOsConfigDir":true}', '{"useOsConfigDir":0}', "bad"]:
            (self.cfg / "local.json").write_text(value)
            with self.assertRaises((KeyError, ValueError, RuntimeError)):
                forge.preflight(self.root, self.game)

    def test_linked_database_directory_is_rejected(self):
        (self.cfg / "client").symlink_to(self.root, target_is_directory=True)
        with self.assertRaises(RuntimeError):
            forge.preflight(self.root, self.game)

    def test_existing_files_cannot_be_shared_by_hardlink(self):
        (self.game / "servers.dat").hardlink_to(self.cfg / "local.json")
        with self.assertRaises(RuntimeError):
            forge.preflight(self.root, self.game)

    def test_wrong_server_state_cannot_pass_as_a_local_account(self):
        server = forge.Server(self.root, "", 25565, "local")
        self.assertRaises(sqlite3.OperationalError, server.identity, "WaAlpha")
        self.assertFalse(server.db.exists())
        server.db.parent.mkdir(parents=True)
        with closing(sqlite3.connect(server.db)) as db, db:
            db.execute("create table profiles(name text, uuid text)")
            db.execute("insert into profiles values ('WaAlpha','123456781234123412341234567890ab')")
        self.assertEqual("12345678-1234-1234-1234-1234567890ab", server.identity("WaAlpha"))
        self.assertEqual("7161bc77-5db0-3555-a186-90d6755a59d7", forge.offline_uuid("WaAlpha"))

        with closing(sqlite3.connect(server.db)) as db, db:
            db.execute("insert into profiles select 'WaBeta',uuid from profiles")
            db.execute("update profiles set uuid = 'aabbccdd1234123412341234567890ab' where name='WaAlpha'")
        self.assertRaises(RuntimeError, server.identity, "WaAlpha")
        self.assertRaises(RuntimeError, server.identity, "WaBeta")

    def test_setup_refuses_to_write_through_a_link(self):
        second = self.root / "second"
        second.mkdir()
        (second / "config").symlink_to(self.root, target_is_directory=True)
        self.assertRaises(RuntimeError, forge.private_game, self.root, second)
        self.assertFalse((self.root / "wawelauth").exists())

    def test_server_controls_copy_no_live_state(self):
        runtime = self.root / "runtime"
        runtime.mkdir()
        for filename in (forge.FORGE, forge.GAME, "servers.dat", "ops.json"):
            (runtime / filename).touch()
        (runtime / "eula.txt").write_text("eula=true\n")
        mods = self.game / "mods"
        mods.mkdir()
        for lib in ("wawelauth", "angellib", "gtnhlib", "modularui2", "unimixins-all", "harness-probe"):
            (mods / (lib + "-test.jar")).touch()
        for mode, policy in [("stock", "OPEN"), ("disabled", "OPEN"), ("local", "OPEN"),
                             ("local", "INVITE_ONLY"), ("local", "CLOSED")]:
            dest = self.root / (mode + policy)
            forge.prepare_server(runtime, dest, 12345, mods, mode, registration=policy)
            self.assertFalse((dest / "servers.dat").exists())
            self.assertFalse((dest / "ops.json").exists())
            props = (dest / "server.properties").read_text().splitlines()
            self.assertIn("server-ip=127.0.0.1", props)
            self.assertIn("online-mode=" + str(mode == "local").lower(), props)
            if mode == "stock":
                self.assertFalse((dest / "mods").exists())
                continue
            self.assertEqual(5, len(list((dest / "mods").glob("*.jar"))))
            self.assertFalse((dest / "mods/harness-probe-test.jar").exists())
            config = json.loads((dest / "config/wawelauth/server.json").read_text())
            self.assertIs(config["wawelAuthEnabled"], mode == "local")
            self.assertIs(config["enableLocalAuth"], mode == "local")
            self.assertEqual(config["registration"]["policy"], policy)

    def test_admission_uses_the_server_event(self):
        record = "WaAlpha[/127.0.0.1:51004] logged in with entity id 23 at ([world] 90, 4, 85)"
        for source in ("[Server thread/INFO]", "[Server thread/INFO] [net.minecraft.server.management.ServerConfigurationManager]"):
            log = source + ": " + record
            self.assertTrue(forge.admitted(log, "WaAlpha"))
            self.assertFalse(forge.admitted(log, "WaBeta"))
            self.assertFalse(forge.admitted(log, "Alpha"))
            self.assertFalse(forge.admitted(log.replace("127.0.0.1", "192.0.2.1"), "WaAlpha"))
        for line in ("[CHAT] WaAlpha joined the game.", "UUID of player WaAlpha is 123", "WaAlpha left the game."):
            self.assertFalse(forge.admitted(line, "WaAlpha"))

    def test_crucible_requires_the_pinned_release_and_loopback_port(self):
        release = forge.CRUCIBLE
        (self.root / release.jar).write_bytes(b"some other build")
        self.assertRaisesRegex(RuntimeError, "wrong Crucible release", release.verify, self.root)
        bind = "[Server thread/INFO]: Starting Minecraft server on 127.0.0.1:12345\n"
        log = "[Minecraft]: " + release.banner + "(MC: 1.7.10)\n" + bind
        release.check_start(log, 12345)
        self.assertRaises(RuntimeError, release.check_start, bind, 12345)
        self.assertRaises(RuntimeError, release.check_start, log, 1234)

    def test_failed_start_reaps_the_server(self):
        server = forge.Server(self.game, sys.executable, 25565, "stock")
        with self.assertRaisesRegex(RuntimeError, "process exited during Forge readiness"):
            with server.running(1):
                self.fail("Python should reject JVM arguments")
        self.assertIsNotNone(server.process.poll())
        self.assertTrue(server.process.stdin.closed)

    def test_chat_is_scoped_to_one_attempt(self):
        line = "[CHAT] [Wawel Auth] Follow this server's instructions to sign in.\n"
        forge.check_reminders(line, "SIGN_IN")
        forge.check_reminders("", "OFF")
        for chat, mode in [(line, "OFF"), (line, "REGISTER"), ("", "SIGN_IN"), (line * 2, "SIGN_IN")]:
            self.assertRaises(RuntimeError, forge.check_reminders, chat, mode)

    def test_wrong_uuid_or_marker_fails_without_retry(self):
        player = "player WaAlpha 7161bc77-5db0-3555-a186-90d6755a59d7 "
        self.assertTrue(forge.player_ready(player + "1", player + "1"))
        self.assertFalse(forge.player_ready(player + "0", player + "1"))
        for state in (player + "2", player + "3", "player WaAlpha wrong 1", "ok"):
            self.assertRaises(RuntimeError, forge.player_ready, state, player + "1")

    def test_an_old_receipt_does_not_confirm_the_next_action(self):
        self.assertIsNone(forge.receipt("100 wa 1 ok\n", 2))
        self.assertEqual("ok", forge.receipt("100 wa 1 ok\n101 wa 2 ok\n", 2))
        self.assertRaises(RuntimeError, forge.receipt, "100 wa 1 ok\n100 wa 1 ok\n", 1)
        self.assertRaises(RuntimeError, forge.receipt, "100 failed waforge 1 open\n", 1)
