"""No jars or network required. Run with unittest discovery in tests/harness."""
from argparse import Namespace
from contextlib import closing
import gzip
import hashlib
from io import BytesIO
import json
from pathlib import Path
import sqlite3
import sys
import tempfile
import unittest
import zipfile
from unittest.mock import patch

import backend_admission
import classic_saves
import dedicated
import fixture_network
import forge
import forwarding
import inventory_saves
import pack_migration
import proxy_fixture
import proxy_pair
import velocity_release
import velocity_worlds
import world_mods


class FixtureTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        self.game = self.root / "game"
        forge.private_game(self.root, self.game)
        self.cfg = self.game / "config/wawelauth"

    def test_release_checks_the_saved_uuid_even_when_the_filename_is_correct(self):
        player = "ffffffff-ffff-ffff-8000-000000000001"
        payload = (b"\x0a\0\0\x04\0\x08UUIDMost" + bytes.fromhex("ffffffffffffffff")
                   + b"\x04\0\x09UUIDLeast" + bytes.fromhex("8000000000000001") + b"\0")
        save = self.root / (player + ".dat")
        save.write_bytes(gzip.compress(payload))
        velocity_release.check_save(self.root, player)
        save.write_bytes(gzip.compress(payload[:-2] + b"\x02\0"))
        with self.assertRaisesRegex(RuntimeError, "wrong saved player UUID"):
            velocity_release.check_save(self.root, player)

    def test_release_timeout_reports_only_the_requested_player_and_destination(self):
        proxy = "[server connection] Jack -> second has connected"
        backend = "Forwarded Jack_2 id false 1 digest"
        stage = velocity_release.last_join_stage
        self.assertEqual(stage(proxy, backend, "Jack", "first"), "no connection logged")
        self.assertEqual(stage(proxy, backend, "Jack", "second"), "proxy connection")
        backend += "\nUUID of player Jack is id\n[Backend] Inspected Jack RETURNING"
        self.assertEqual(stage(proxy, backend, "Jack", "second"), "owner inspection")
        self.assertEqual(stage(proxy, backend, "Jack_2", "second"), "Bukkit join")

    def test_release_texture_is_stable_across_transfers_but_fresh_per_login(self):
        network = Namespace(forwarded_textures={})
        profile = forwarding.Profile("id", name="Jack")
        target = Namespace(log=self.root / "backend", process=None, root=self.root)
        actor = Namespace(output=self.root / "chat", process=None, expect=lambda *args: None,
                          action=lambda command: "Jack id" if command == "loginreply" else "absent")
        actor.output.write_text("[CHAT] Jack joined the game.")
        with patch("forwarding.screen"):
            def visit(digest):
                target.log.write_text("Forwarded " + profile.evidence(True, digest))
                forwarding.verify_visit(actor, network, target, profile, True, 0, 0, announced=True)

            visit("a" * 43 + "=")
            with self.assertRaisesRegex(RuntimeError, "wrong Bukkit profile"):
                visit("b" * 43 + "=")
            network.forwarded_textures.clear()
            visit("b" * 43 + "=")
            with self.assertRaisesRegex(RuntimeError, "missing signed texture"):
                visit("none")

    def test_private_network_requires_two_separate_isolated_namespaces(self):
        with patch.dict("os.environ", {}, clear=True):
            self.assertEqual(fixture_network.namespaces(), {})
        for ids in (("21", ""), ("21", "21"), ("pid", "32")):
            with patch.dict("os.environ", dict(zip(("WA_BACKEND_NS_2", "WA_BACKEND_NS_3"), ids))):
                with self.assertRaises(ValueError):
                    fixture_network.namespaces()
        with (patch.dict("os.environ", WA_BACKEND_NS_2="21", WA_BACKEND_NS_3="32"),
              patch.object(Path, "read_text", return_value="0 1000 1"),
              patch("socket.if_nameindex", return_value=list(enumerate(["lo", "wire2", "wire3", "wa-wg"]))),
              patch("os.readlink", return_value="same") as namespace):
            with self.assertRaises(ValueError):
                fixture_network.namespaces()
            namespace.side_effect = ["proxy", "one", "two"]
            self.assertEqual(fixture_network.namespaces(), {"first": "21", "second": "32"})
            with patch.object(Path, "read_text", return_value="0 0 4294967295"):
                with self.assertRaises(ValueError):
                    fixture_network.namespaces()

    def test_admission_stages_only_the_current_host_and_does_not_install_an_adapter(self):
        for name in ("first", "proxy"):
            server = Namespace(root=self.root / name, jvm_args=())
            server.root.mkdir()
            directory = self.root / "tls" / name
            directory.mkdir(parents=True)
            (directory / "port").write_text("24450")
            backend_admission.configure(server)
            self.assertEqual(list(server.root.iterdir()), [server.root / "admission"])
            self.assertIn("-Dwawelauth.proxyAdmission=admission", server.jvm_args)
            self.assertEqual("-Dwawelauth.proxyBackend=true" in server.jvm_args, name != "proxy")
            self.assertFalse(directory.exists())

    def test_rotation_preserves_the_other_destination_and_switches_both_proxy_files(self):
        current, replacement = self.root / "current", self.root / "next"
        first = "first 127.0.0.2 peer-first.der\n"
        second = "second 127.0.0.3 peer-second.der\n"
        new = "second 127.0.0.3 next-second.der\n"
        for folder, peers in ((current, first + second), (replacement, second)):
            folder.mkdir()
            (folder / "peers").write_text(peers)
            for name in ("peer-second.der", "admission.der", "admission-key.der"):
                (folder / name).write_text(folder.name + name)
        velocity_release.overlap(current, replacement)
        self.assertEqual((current / "peers").read_text(), first + second + new)
        self.assertEqual((current / "next-second.der").read_text(), "nextpeer-second.der")
        self.assertEqual((current / "peer-second.der").read_text(), "currentpeer-second.der")
        for name in ("admission.der", "admission-key.der"):
            self.assertEqual((current / name).read_text(), "current" + name)
        velocity_release.retire(current, replacement)
        self.assertEqual((current / "peers").read_text(), first + new)
        self.assertFalse((current / "peer-second.der").exists())
        for name in ("admission.der", "admission-key.der"):
            self.assertEqual((current / name).read_text(), "next" + name)

    def test_proxy_plugin_contains_only_portable_classes_and_notices(self):
        jar = self.root / "wa.jar"
        base = "industries/angelic/wawelauth/"
        core = base + "wawelcore/"
        included = [core + "admission/AdmissionServer$Authority.class", core + "WawelCore.class",
                    core + "storage/sqlite/SqliteDatabase$SqlBinder.class",
                    core + "storage/sqlite/SqliteServerNames.class", "org/sqlite/JDBC.class",
                    "org/sqlite/native/Linux/x86_64/libsqlitejdbc.so", "META-INF/maven/org.xerial/sqlite-jdbc/LICENSE",
                    core + "session/ProxyLogins$Attempt.class", core + "session/SessionVerifier$Verified.class",
                    core + "session/SessionProfile.class", core + "data/ProfileProperty.class",
                    core + "util/ProviderEndpoint.class", core + "util/JsonUtil.class",
                    core + "identity/ProxyRoster$Player.class", core + "ping/PlayerProviderSyncPayload.class",
                    core + "data/AccountActions$Status.class", core + "config/FallbackServer.class",
                    "META-INF/licenses/JvmDowngrader/LICENSE.md", "wawelauth/xyz/wagyourtail/jvmdg/Stub.class"]
        excluded = [core + "config/ServerConfig.class", base + "WawelAuth.class", core + "storage/sqlite/SqliteTokenDAO.class",
                    "META-INF/MANIFEST.MF", "assets/wawelauth/lang/en_US.lang", core + "ping/fixture.txt"]
        with zipfile.ZipFile(jar, "w") as archive:
            for item in included + excluded:
                archive.writestr(item, item.encode())
        self.assertEqual(dict(proxy_fixture.proxy_core(jar)), {item: item.encode() for item in included})

    def test_verified_texture_requires_one_record_for_the_exact_uuid_alias_and_issuer(self):
        profile = Namespace(name="Jack_2", identity="beta")
        digest = "a" * 43 + "="
        row = "WA verified Jack_2 beta other " + digest + "\n"
        peer = "WA verified Jack alpha issuer " + "b" * 43 + "=\n"
        self.assertEqual(proxy_pair.verified_texture(peer + row, profile, "other"), digest)
        for bad in ("", row * 2, row.replace("Jack_2", "Jack"), row.replace("other", "issuer"),
                    row.replace("beta", "alpha"), row.replace(digest, "none")):
            with self.assertRaises(RuntimeError):
                proxy_pair.verified_texture(peer + bad, profile, "other")

    def test_proxy_transfer_checks_stale_mappings_on_both_clients(self):
        moved = {"source a": "absent", "source b": "absent"}
        stayed = {"source a": "absent", "source b": "http://127.0.0.1:2222/auth/sessionserver"}
        players = [
            (Namespace(action=moved.__getitem__, process=None), Namespace(name="Alpha", identity="a"), Namespace(port=1111)),
            (Namespace(action=stayed.__getitem__, process=None), Namespace(name="Beta", identity="b"), Namespace(port=2222)),
        ]

        def immediate(check, description, process, seconds):
            if not check():
                raise TimeoutError(description)

        with patch("proxy_pair.wait", immediate):
            proxy_pair.check_sources(players, {"Beta"})
            for cache, peer in ((moved, "b"), (stayed, "a")):
                cache["source " + peer] = "stale"
                with self.assertRaises(TimeoutError):
                    proxy_pair.check_sources(players, {"Beta"})
                cache["source " + peer] = "absent"
            stayed["source b"] = "absent"
            with self.assertRaises(TimeoutError):
                proxy_pair.check_sources(players, {"Beta"})
            proxy_pair.check_sources(players, set())

    def test_proxy_alias_events_distinguish_exact_names_and_reversed_reconnect(self):
        profiles = [Namespace(name="Jack", identity="blue"), Namespace(name="Jack_2", identity="orange")]
        order = ["Jack_2", "Jack"]
        events = """reserved Jack
attached Jack blue
saved Jack true
joined Jack first 1
reserved Jack_2
attached Jack_2 orange
saved Jack_2 true
joined Jack_2 first 2
joined Jack second 1
joined Jack_2 second 2
joined Jack first 1
joined Jack_2 first 2
left Jack
left Jack_2
reserved Jack_2
attached Jack_2 orange
joined Jack_2 first 1
reserved Jack
attached Jack blue
joined Jack first 2
left Jack
left Jack_2"""
        log = "\n".join("[INFO] WA fixture " + line for line in events.splitlines())
        proxy_pair.verify_lifecycle(log, profiles, order)
        retry = log.replace("[INFO] WA fixture saved Jack true\n", "")
        proxy_pair.verify_lifecycle(retry, profiles, order, first_saved=True)
        with self.assertRaises(RuntimeError):
            proxy_pair.verify_lifecycle(log, profiles, order, first_saved=True)
        for invalid in ("left Jack_2", "attached Jack blue", "joined Jack_2 first 1"):
            with self.assertRaises(RuntimeError):
                proxy_pair.verify_lifecycle(log.replace(invalid, "missing event", 1), profiles, order)
        with self.assertRaises(RuntimeError):
            proxy_pair.verify_lifecycle(log, profiles, order[::-1])

        overlap = """reserved Jack
cancelled Jack
reserved Jack
reserved Jack_2
attached Jack_2 orange
saved Jack_2 true
joined Jack_2 first 1
attached Jack blue
saved Jack true
joined Jack first 2
""" + events[events.index("joined Jack second"):]
        log = "\n".join("[INFO] WA fixture " + line for line in overlap.splitlines())
        proxy_pair.verify_lifecycle(log, profiles, order, overlap_test=True)
        for invalid in ("cancelled Jack", "reserved Jack_2", "saved Jack true"):
            with self.assertRaises(RuntimeError):
                proxy_pair.verify_lifecycle(log.replace(invalid, "missing event", 1), profiles, order, overlap_test=True)

    def test_backend_reads_must_follow_commit_on_every_transfer(self):
        first, second = [Namespace(log=self.root / name) for name in ("first", "second")]
        players = [(None, Namespace(name=name), None) for name in ("Jack", "Jack_2")]
        events = []
        for server, count in ((first, 3), (second, 1)):
            lines = ["[Backend] Ready for proxy admission"]
            if server is first:
                lines.extend(["[Backend] Inspected Jack NEW", "[Backend] Dimension Jack skipped"] * 2)
            for visit in range(count):
                for _, player, _ in players:
                    new = server is first and player.name == "Jack_2" and visit == 0
                    lines.append(f"[Backend] Inspected {player.name} " + ("NEW" if new else "RETURNING"))
                    lines.append(f"[Backend] Dimension {player.name} " + ("skipped" if new else "read"))
                    events.append(f"WA committed {player.name} {server.log.name}")
                    lines.extend([f"[Backend] Admitted {player.name} (assigned names=true)",
                                  f"[Backend] Loading data for {player.name}", f"Forwarded {player.name} uuid"])
            server.log.write_text("\n".join(lines))
        log = "\n".join(events)
        backend_admission.check_order(log, first, second, players)
        with self.assertRaises(RuntimeError):
            backend_admission.check_order(log.replace("WA committed Jack_2 second", ""), first, second, players)
        lines[-2], lines[-3] = lines[-3], lines[-2]
        second.log.write_text("\n".join(lines))
        with self.assertRaises(RuntimeError):
            backend_admission.check_order(log, first, second, players)

    def test_early_dimension_read_for_new_owner_fails_the_replay(self):
        first, second = [Namespace(log=self.root / name) for name in ("first", "second")]
        players = [(None, Namespace(name="Jack"), None)]
        first.log.write_text("[Backend] Ready for proxy admission\n[Backend] Inspected Jack NEW\n"
                             "[Backend] Dimension Jack read\n")
        with self.assertRaisesRegex(RuntimeError, "dimension order"):
            backend_admission.check_order("WA committed Jack first\n" * 3, first, second, players)

    def test_stopped_wal_inspection_allows_rollback_after_a_failed_trial(self):
        network = Namespace(data=self.root)
        proxy = self.root / "names.db"
        staged = self.root / "staged.db"
        for path in (proxy, staged):
            with closing(sqlite3.connect(path)) as db, db:
                db.execute("PRAGMA journal_mode=WAL")
                db.execute("CREATE TABLE server_names(profile_uuid, issuer, original, name)")
                db.execute("CREATE TABLE server_name_holds(name, source)")
                if path == staged:
                    db.execute("INSERT INTO server_name_holds VALUES ('Test', 'trial')")
        with self.assertRaisesRegex(RuntimeError, "simulated failure"):
            with velocity_worlds.trial_names_database(self.root, network, staged):
                previous = (self.root / "previous.db").read_bytes()
                self.assertEqual(velocity_worlds.directory(proxy), (set(), {"Test": "trial"}))
                self.assertFalse(list(self.root.glob("names.db-*")))
                raise RuntimeError("simulated failure")
        self.assertEqual(proxy.read_bytes(), previous)
        self.assertEqual(velocity_worlds.directory(proxy), (set(), {"PriorHold": "before cutover"}))
        self.assertEqual((self.root / "trial.db").read_bytes(), staged.read_bytes())

    def test_proxy_directory_matches_only_admitted_players_and_their_issuers(self):
        network = Namespace(root=self.root)
        profile = Namespace(name="Jack_2", original="Jack", identity="orange")
        players = [(None, profile, Namespace(port=2222))]
        with closing(sqlite3.connect(self.root / "fixture.db")) as db:
            db.execute("CREATE TABLE server_names(profile_uuid, issuer, original, name)")
            proxy_pair.check_directory(network, [])
            with self.assertRaises(RuntimeError):
                proxy_pair.check_directory(network, players)
            db.execute("INSERT INTO server_names VALUES ('orange', 'http://127.0.0.1:2222/auth/sessionserver',"
                       " 'Jack', 'Jack_2')")
            db.commit()
            proxy_pair.check_directory(network, players)
            with self.assertRaises(RuntimeError):
                proxy_pair.check_directory(network, [])
            with self.assertRaises(RuntimeError):
                proxy_pair.check_directory(network, [(None, profile, Namespace(port=1111))])

    def test_repack_control_rejects_linked_jars_and_changes_only_the_copy(self):
        jar = self.root / "example.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("payload", b"original")
        source = jar.read_bytes()
        target = self.game / "mods" / jar.name
        target.parent.mkdir(exist_ok=True)
        target.hardlink_to(jar)
        with self.assertRaises(RuntimeError):
            dedicated.repack_control(Namespace(root=self.game), jar)
        target.unlink()
        target.write_bytes(source)
        dedicated.repack_control(Namespace(root=self.game), jar)
        self.assertEqual(jar.read_bytes(), source)
        self.assertNotEqual(target.read_bytes(), source)
        with zipfile.ZipFile(target) as archive:
            self.assertEqual(archive.read("payload"), b"original")

    def test_split_galacticraft_build_rejects_mixed_companions(self):
        core = self.root / "Core.jar"
        core.write_bytes(b"core")
        planets = self.root / "Galacticraft-Planets-1.7-test.jar"
        planets.write_bytes(b"planets")
        micdoodle = self.root / "MicdoodleCore-1.7-test.jar"
        micdoodle.write_bytes(b"other")
        pins = tuple(hashlib.sha256(value).hexdigest() for value in (b"planets", b"matching"))
        with patch.dict(inventory_saves.GALACTICRAFT, {hashlib.sha256(b"core").hexdigest(): "test"}), \
                patch.dict(inventory_saves.GC_COMPANIONS, {"test": pins}):
            with self.assertRaisesRegex(RuntimeError, "MicdoodleCore"):
                inventory_saves.galacticraft_mods(core)
            micdoodle.write_bytes(b"matching")
            self.assertEqual(inventory_saves.galacticraft_mods(core), [core, planets, micdoodle])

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

        (mods / "modularui2-test.jar").unlink()
        bare = self.root / "bare"
        forge.prepare_server(runtime, bare, 12345, mods, "local")
        self.assertEqual({p.name for p in (bare / "mods").glob("*.jar")},
                         {"wawelauth-test.jar", "angellib-test.jar", "gtnhlib-test.jar", "unimixins-all-test.jar"})

        standalone = self.root / "standalone"
        forge.prepare_server(runtime, standalone, 12345, mods, "local", copy_angel=False)
        self.assertEqual({p.name for p in (standalone / "mods").glob("*.jar")},
                         {"wawelauth-test.jar", "gtnhlib-test.jar", "unimixins-all-test.jar"})
        self.assertTrue((mods / "angellib-test.jar").exists())

    def test_pack_review_distinguishes_owner_guest_and_private_channel(self):
        first, second, crew = pack_migration.FIRST, pack_migration.SECOND, pack_migration.CREW
        rows = [dict(source="spacestation_901.dat/" + kind, name=name, assigned_uuid=uid)
                for kind, name, uid in (("owner", "Jack_2", second), ("invite", "Crew", crew),
                                        ("invite", "Jack_2", second))]
        for name, uid in (("Jack", first), ("Jack_2", second)):
            for kind in ("item", "liquid"):
                rows.append(dict(source=f"EnderStorage/data2.dat#123|{name}|{kind}", name=name, assigned_uuid=uid))
        pack_migration.review(rows)
        for index in (0, 1, -1):
            wrong = rows.copy()
            wrong[index] = dict(rows[index], assigned_uuid=first)
            self.assertRaisesRegex(RuntimeError, "wrong pack ownership", pack_migration.review, wrong)

    def test_permissions_ex_checks_the_current_join_by_uuid(self):
        server = Namespace(root=self.game, log=self.game / "server.log")
        jar = self.game / velocity_worlds.PEX_JAR
        jar.parent.mkdir()
        jar.touch()
        old = "Forwarded Jack a true 1 old\n"
        server.log.write_text(old + "Forwarded Jack b false 1 fresh\n")
        check = velocity_worlds.check_permission
        check(server, len(old), "Jack", "b", True)
        self.assertRaisesRegex(RuntimeError, "PermissionsEx", check, server, len(old), "Jack", "a", False)
        self.assertRaisesRegex(RuntimeError, "PermissionsEx", check, server, len(old), "Jack", "b", False)

    def test_combined_world_requires_the_registered_starter_book(self):
        server = Namespace(root=self.game)
        self.assertEqual(world_mods.starter_items(server), [])
        (self.game / "wa-world-step").write_text("read 1")
        level = self.game / "world/level.dat"
        level.parent.mkdir()
        # The numeric ID varies with the mod list. Ignore a different item with a familiar ID.
        def item(key, number):
            return (b"\x08\0\x01K" + len(key).to_bytes(2, "big") + key + b"\x03\0\x01V"
                    + number.to_bytes(4, "big") + b"\0")

        level.write_bytes(gzip.compress(b"\x0a\0\0\x0a\0\x03FML\x09\0\x08ItemData\x0a\0\0\0\x02"
                                        + item(b"\x02other:manualBook", 4105)
                                        + item(b"\x02TConstruct:manualBook", 5010) + b"\0\0"))
        self.assertEqual(world_mods.starter_items(server), [dict(id=5010, Count=1)])

    def test_combined_world_detects_swapped_station_and_missing_liquid(self):
        players = [(None, forwarding.Profile(uid, name=name), None)
                   for uid, name in (("a", "Jack"), ("b", "Jack_2"))]
        rows = [dict(source="spacestation_901.dat/" + part, name="Jack", assigned_uuid="a")
                for part in ("owner", "invite")]
        for _, p, _ in players:
            for kind in ("item", "liquid"):
                rows.append(dict(source=f"EnderStorage/data1.dat#123|{p.name}|{kind}",
                                 name=p.name, assigned_uuid=p.identity))
        first, second = velocity_worlds.WORLDS
        world_mods.check_plan(rows, first, players)
        self.assertRaisesRegex(RuntimeError, "ownership", world_mods.check_plan, rows, second, players)
        self.assertRaisesRegex(RuntimeError, "ownership", world_mods.check_plan, rows[:-1], first, players)

    def test_pack_replay_checks_space_and_archive_before_extraction(self):
        archive = self.root / "server.zip"
        with zipfile.ZipFile(archive, "w") as pack:
            pack.writestr("mods/example.jar", "example")
        args = Namespace(gtnh=archive)
        with patch("dedicated.shutil.disk_usage", return_value=Namespace(free=17 * 1024**3)):
            with self.assertRaisesRegex(RuntimeError, "12 GiB free"):
                classic_saves.prepare(self.root, args)
        with patch("dedicated.shutil.disk_usage", return_value=Namespace(free=18 * 1024**3)):
            with self.assertRaisesRegex(RuntimeError, "GTNH 2.9.3"):
                classic_saves.prepare(self.root, args)
        self.assertFalse((self.root / "pack").exists())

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

    def test_crucible_bootstrap_requires_existing_acceptance_before_download(self):
        with patch("forge.urlopen") as fetch:
            self.assertRaisesRegex(RuntimeError, "EULA", forge.bootstrap_crucible, self.root, "java", self.game)
            fetch.assert_not_called()
        args = Namespace(server="forge", bootstrap_crucible=True)
        self.assertRaisesRegex(RuntimeError, "requires --server crucible", forge.run, args)

    def test_wrong_bootstrap_download_never_launches_java_or_leaves_scratch(self):
        (self.game / "eula.txt").write_text("eula=true\n")
        jar = self.game / "mod.jar"
        jar.touch()
        args = Namespace(server="crucible", bootstrap_crucible=True, runtime=self.game, java="java", wa=jar, angel=jar)
        with (
            patch("forge.urlopen", return_value=BytesIO(b"wrong build")),
            patch("forge.subprocess.run") as launch,
            patch("forge.tempfile.tempdir", str(self.root)),
        ):
            self.assertRaisesRegex(RuntimeError, "wrong Crucible release", forge.run, args)
            launch.assert_not_called()
        self.assertEqual([self.game], list(self.root.iterdir()))
        self.assertEqual(args.runtime, self.game)

    def test_disposable_runtime_is_shared_with_scenario_and_cleaned_up_on_failure(self):
        jar = self.game / "mod.jar"
        jar.touch()
        args = Namespace(server="crucible", bootstrap_crucible=True, runtime=self.game, java="java", wa=jar, angel=jar)

        def stage(root, java, source):
            self.assertEqual(source, self.game)
            runtime = root / "crucible"
            runtime.mkdir()
            return runtime

        def fail(root, options, actor, dist):
            self.assertEqual(options.runtime, root / "crucible")
            self.assertTrue(options.runtime.is_dir())
            self.assertEqual(dist, forge.CRUCIBLE)
            raise RuntimeError("fixture failure")

        with patch("forge.bootstrap_crucible", side_effect=stage) as bootstrap, patch("forge.client"):
            self.assertRaisesRegex(RuntimeError, "fixture failure", forge.run, args, fail)
            self.assertFalse(bootstrap.call_args.args[0].exists())
        self.assertEqual(args.runtime, self.game)

    def test_crucible_libraries_pin_jar_content_paths_and_sidecars(self):
        jars = self.root / "libraries"
        jars.mkdir()
        jar = jars / "test.jar"
        jar.write_bytes(b"fixture")
        sidecar = jar.with_suffix(".jar.md5")
        manifest = hashlib.sha256(b"fixture").hexdigest() + "  libraries/test.jar\n"
        with patch("forge.CRUCIBLE_LIBRARIES", hashlib.sha256(manifest.encode()).hexdigest()):
            self.assertRaisesRegex(RuntimeError, "sidecar", forge.check_crucible_libraries, self.root)
            sidecar.write_text(hashlib.md5(b"fixture", usedforsecurity=False).hexdigest())
            forge.check_crucible_libraries(self.root)
            jar.write_bytes(b"changed")
            sidecar.write_text(hashlib.md5(b"changed", usedforsecurity=False).hexdigest())
            self.assertRaisesRegex(RuntimeError, "library set", forge.check_crucible_libraries, self.root)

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
