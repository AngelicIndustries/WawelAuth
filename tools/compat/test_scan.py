"""Small bytecode fixtures for the offline mod scanner. No Minecraft install required."""
from pathlib import Path
import subprocess
import tempfile
import unittest
import zipfile

import scan


class ScannerTest(unittest.TestCase):
    def test_catalog_routes_and_disjoint_builds(self):
        routes = scan.routes()
        gc, = routes["name.key", "micdoodle8.mods.galacticraft.core.command.CommandGCInv", "doLoad"]
        self.assertEqual((gc.name, gc.runner, gc.selector), ("GALACTICRAFT", "inventory_saves", "digest"))
        self.assertEqual(len(gc.pins), 4)
        choices = routes["name.key", "baubles.common.lib.PlayerHandler", "getPlayerBaubles"]
        self.assertEqual(len(choices), 2)
        self.assertFalse(choices[0].pins.keys() & choices[1].pins.keys())

    def test_sibling_selectors_do_not_flag_recognized_builds(self):
        for name in ("TWILIGHT_CLASSIC", "TWILIGHT_KEEPING", "BAUBLES_CLASSIC", "BAUBLES_EXPANDED"):
            spec = scan.GROUPS[name]
            for digest, version in spec.pins.items():
                report = dict(sites=[], artifacts={"build.jar": dict(mods={spec.mod: version}, sha256=digest)})
                self.assertEqual(list(scan.reviews(report)), [], version)

    def test_replaced_caller_is_a_review_lead_only_for_the_same_mod(self):
        digest = next(iter(scan.GROUPS["GALACTICRAFT"].pins))
        def report(digest, mod, rule):
            return dict(errors=[], artifacts={"mod.jar": dict(mods={mod: "3.0.12"}, sha256=digest)},
                        sites=[dict(artifact="mod.jar", owner="micdoodle8.mods.galacticraft.core.command.CommandGCInv",
                                    method="doLoad", rule=rule)])
        base = report(digest, "GalacticraftCore", "name.key")
        scan.link(base, scan.routes())
        changed = report("0"*64, "GalacticraftCore", "uuid.key")
        self.assertEqual({r for r, _, _ in scan.reviews(changed, base)}, {"outside-digest", "check-upstream-uuid"})
        unrelated = report("0"*64, "Other", "uuid.key")
        self.assertFalse(list(scan.reviews(unrelated, base)))
        changed["artifacts"]["second.jar"] = changed["artifacts"]["mod.jar"]
        self.assertEqual({r for r, _, _ in scan.reviews(changed, base)}, {"outside-digest", "duplicate-mod"})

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
