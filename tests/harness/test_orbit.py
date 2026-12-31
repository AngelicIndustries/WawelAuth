"""Offline checks for saved and live station identity in the modded transfer replay."""
import gzip
import json
from pathlib import Path
import struct
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch
from uuid import UUID

import velocity_worlds
import world_mods


class OrbitTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.server = SimpleNamespace(root=root, log=root / "status.log", process=None)
        self.profile = SimpleNamespace(name="Jack", identity=str(UUID(int=1)))

    def test_only_the_owner_can_be_saved_in_each_station(self):
        for name, expected in (("Jack", [901, 0]), ("Jack_2", [0, 902])):
            self.profile.name = name
            self.assertEqual([world_mods.destination(self.profile, markers)
                              for markers in velocity_worlds.WORLDS], expected)

    def test_saved_dimension_must_survive_cutover(self):
        root = self.server.root
        players = [(None, self.profile, None)]
        folder = root / "world/playerdata"
        folder.mkdir(parents=True)
        (root / "wa-orbit").touch()
        (root / "ops.json").write_text(json.dumps([dict(uuid=self.profile.identity)]))

        def verify(dimension):
            tags = (b"\x0a\0\0\x04\0\x08UUIDMost" + struct.pack(">q", 0)
                    + b"\x04\0\x09UUIDLeast" + struct.pack(">q", 1)
                    + b"\x03\0\x09Dimension" + struct.pack(">i", dimension)
                    + b"\x03\0\x07XpLevel" + struct.pack(">i", 7)
                    + b"\x09\0\x09Inventory\x0a" + struct.pack(">i", 1)
                    + b"\x02\0\x02id" + struct.pack(">h", 264) + b"\x01\0\x05Count\x01\0\0")
            (folder / (self.profile.identity + ".dat")).write_bytes(gzip.compress(tags))
            velocity_worlds.verify_save(self.server, players, velocity_worlds.WORLDS[0])

        verify(901)
        for dimension in (0, 902):
            with self.assertRaisesRegex(RuntimeError, "expected dimension 901"):
                verify(dimension)

    def test_wrong_client_provider_or_lost_station_chunk_fails(self):
        actor = SimpleNamespace(process=None)
        self.server.log.write_text(f"WA_DIM {self.profile.identity} 901\n")

        def once(predicate, description, *args):
            if not predicate():
                raise TimeoutError(description)

        with patch("world_mods.wait", side_effect=once), patch("world_mods.action") as action:
            for value in ("-123/901/57", "901/0/57", "0/901/57", "901/901/0", "901/901/133"):
                action.return_value = value
                with self.assertRaisesRegex(TimeoutError, "last client state " + value):
                    world_mods.check_dimension(actor, self.server, 0, self.profile, 901)
            action.return_value = "901/901/57"
            world_mods.check_dimension(actor, self.server, 0, self.profile, 901)
            with self.assertRaisesRegex(TimeoutError, "WA_DIM"):
                world_mods.check_dimension(actor, self.server, self.server.log.stat().st_size, self.profile, 901)
