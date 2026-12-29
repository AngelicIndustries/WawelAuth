"""Small bytecode fixtures for the offline mod scanner. No Minecraft install required."""
from pathlib import Path
import re
import subprocess
import tempfile
import unittest
import zipfile

import scan


class ScannerTest(unittest.TestCase):
    def test_galacticraft_pins_match_the_runtime_selector(self):
        registry = scan.ROOT / "src/main/java/industries/angelic/wawelauth/core/Mixins.java"
        selector = re.search(r'matchesArtifact\(\s*"GalacticraftCore",([^)]+)\)', registry.read_text())
        self.assertIsNotNone(selector)
        hashes = set(re.findall(r'"([0-9a-f]{64})"', selector.group(1)))
        routes = scan.routes()
        group, runner, pins = routes["name.key", "micdoodle8.mods.galacticraft.core.command.CommandGCInv", "doLoad"][0]
        self.assertEqual((group, runner), ("GALACTICRAFT", "inventory_saves"))
        self.assertEqual(hashes, pins)

    def test_file_factory_arguments(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            src = root / "ProfileFiles.java"
            src.write_text("""
                package com.mojang.authlib;
                import java.io.File;

                abstract class GameProfile {
                    abstract String getName();
                    abstract java.util.UUID getId();
                }

                class ProfileFiles {
                    static File path(long size, String key, String label) {
                        return new File(key.toLowerCase() + ".dat");
                    }
                    File path(String label) { return new File("constant"); }
                    File path(File dir, String name) { return new File(dir, name + ".bak"); }
                    File renamed(GameProfile p) { return path(0L, p.getName(), "log"); }
                    File backup(GameProfile p) { return path(new File("."), p.getId().toString()); }
                    File label(GameProfile p) { return path(0L, "constant", p.getName()); }
                    File overload(GameProfile p) { return path(p.getName()); }
                }
            """)
            subprocess.run(["javac", "--release", "8", "-d", root, src], check=True)
            with zipfile.ZipFile(root / "example.jar", "w") as jar:
                for path in root.rglob("*.class"):
                    jar.write(path, path.relative_to(root))
            report = scan.inventory(root, 8, True)
            self.assertEqual(report["errors"], [])
            self.assertCountEqual([(site["method"], site["rule"]) for site in report["sites"]], [
                ("renamed", "name.file"), ("backup", "uuid.file"),
                ("label", "name.access"), ("overload", "name.access"),
            ])


if __name__ == "__main__":
    unittest.main()
