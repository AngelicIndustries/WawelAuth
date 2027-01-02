"""Offline checks for the packaged cross-version comparison."""
from importlib.util import find_spec
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
import zipfile


import gui_ports as ports


class PortGalleryTest(unittest.TestCase):
    def test_catalog_covers_every_expected_screen_once(self):
        rows = list(ports.scenes())
        keys = {key for _, key, *_ in rows}
        self.assertEqual(len(rows), len(keys))
        self.assertEqual(sorted(keys),
                         sorted(key for names in ports.MODERN.values() for key in names.split()))
        for _, key, _, variant, commands in rows:
            self.assertTrue(commands)
            self.assertIsNotNone(variant)
        for key in ("trust", "conflict"):
            ports.gallery.check_state(key, "standalone", "LegacyLocalAuthScreen")
            ports.check_modern(key, "LocalAuthScreen")
        with self.assertRaisesRegex(RuntimeError, "unexpected modern"):
            ports.check_modern("register", "ManagerScreen")

    def test_fjord_profile_stays_in_scratch(self):
        release = "1.20.1-47.4.29"
        version = "1.20.1-forge-47.4.29"
        with TemporaryDirectory() as tmp:
            fjord = Path(tmp) / "fjord"
            installer = fjord / "libraries/net/minecraftforge/forge" / release / f"forge-{release}-installer.jar"
            installer.parent.mkdir(parents=True)
            with zipfile.ZipFile(installer, "w") as archive:
                archive.writestr("version.json", "{}")
            client = ports.fjord_client(Path(tmp) / "client", fjord, version)
            self.assertEqual((client / "versions" / version / (version + ".json")).read_text(), "{}")
            self.assertEqual((client / "libraries").resolve(), fjord / "libraries")
            self.assertFalse((fjord / "versions").exists())

    @unittest.skipUnless(find_spec("PIL"), "settings comparison needs Pillow")
    def test_settings_pair_native_pages_and_reuse_modern_categories(self):
        from PIL import Image

        rows = [row for row in ports.scenes() if row[1] in {
            "config", "local_settings", "client_settings", "skin_settings", "skin_options", *ports.gallery.RULE_VIEWS
        }]
        self.assertEqual(len(rows), 9)
        with TemporaryDirectory() as tmp:
            out = Path(tmp)
            for _, key, _, side, _ in rows:
                self.assertEqual(side, "shared")
                legacy = "GuiEditArray" if key in ports.gallery.RULE_VIEWS else next(
                    state for state, names in ports.gallery.COMMON.items() if key in names.split())
                states = {"shared": legacy}
                if key not in ports.MODERN_REUSE:
                    states["modern"] = next(state for state, names in ports.MODERN.items() if key in names.split())
                for variant, state in states.items():
                    (out / f"{variant}_{key}.txt").write_text(state)
                    Image.new("RGB", (960, 540)).save(out / f"{variant}_{key}.png")
            with patch.object(ports, "scenes", return_value=rows):
                ports.render(out, {name: "a"*64 for name in ("legacy", "modern", "angel")}, True)
            page = (out / "index.html").read_text()
            self.assertEqual(page.count("data:image/png;base64,"), 15)
            self.assertEqual(page.count('"modernFrom": "config"'), 2)
            self.assertEqual(page.count('"modernFrom": "skin_options"'), 1)
        with self.assertRaisesRegex(RuntimeError, "rule editor"):
            ports.gallery.check_state("rule_skin", "shared", "GuiConfig")

    @unittest.skipUnless(find_spec("PIL"), "frame comparison needs Pillow")
    def test_compare_checks_button_layout_and_backdrop(self):
        from PIL import Image, ImageDraw

        with TemporaryDirectory() as tmp:
            a, b = (Path(tmp) / file for file in ("legacy.png", "modern.png"))

            def draw(file, *, x=260, color="#2b4a43", parent=True):
                image = Image.new("RGB", (960, 540))
                pen = ImageDraw.Draw(image)
                if parent:
                    pen.rectangle((128, 42, 227, 55), fill=(112, 137, 129))
                pen.rectangle((200, 160, 759, 379), outline="#666a6d", fill="#222426", width=2)
                pen.rectangle((x, 300, x+220, 335), fill=color)
                image.save(file)

            draw(a)
            draw(b, color="#365c53")  # Hovering preserves the primary action.
            self.assertEqual(ports.compare("managed", a, b)[0], "match")
            draw(b, x=262)
            self.assertEqual(ports.compare("managed", a, b)[0], "difference")
            draw(b, color="#34383b")
            self.assertEqual(ports.compare("managed", a, b)[0], "difference")
            draw(b, parent=False)
            self.assertIn("manager", ports.compare("managed", a, b)[1])

    @unittest.skipUnless(find_spec("PIL"), "frame comparison needs Pillow")
    def test_lan_allows_only_the_extra_cheats_heading(self):
        from PIL import Image, ImageDraw

        def draw(extra, shift=0):
            image = Image.new("RGB", (960, 540))
            pen = ImageDraw.Draw(image)
            pen.rectangle((220, 112-extra, 739, 427+extra), outline="#666a6d", width=2)
            for y in [224-extra, 272-extra, 320+extra+shift]:
                pen.rectangle((240, y, 719, y+35), fill="#34383b")
            pen.rectangle((240, 372+extra, 473, 407+extra), fill="#34383b")
            pen.rectangle((486, 372+extra, 719, 407+extra), fill="#2b4a43")
            return image

        with TemporaryDirectory() as tmp:
            a, b = (Path(tmp) / file for file in ("legacy.png", "modern.png"))
            draw(0).save(a)
            for extra, shift, status in [(14, 0, "match"), (0, 0, "difference"), (14, 2, "difference")]:
                draw(extra, shift).save(b)
                self.assertEqual(ports.compare("manage_lan", a, b)[0], status)

    @unittest.skipUnless(find_spec("PIL"), "frame comparison needs Pillow")
    def test_strict_report_keeps_evidence_of_missing_popup(self):
        from PIL import Image

        with TemporaryDirectory() as tmp:
            out = Path(tmp)
            for side, state in [("standalone", "VanillaLoginScreen"), ("modern", "SignInScreen")]:
                (out / f"{side}_login.txt").write_text(state)
                Image.new("RGB", (960, 540)).save(out / f"{side}_login.png")
            builds = {name: "a"*64 for name in ("legacy", "modern", "angel")}
            rows = [("Accounts", "login", "Login", "standalone", "custom login")]
            with patch.object(ports, "scenes", return_value=rows):
                with self.assertRaisesRegex(RuntimeError, "Mismatched"):
                    ports.render(out, builds, True)
            self.assertIn("Outer frame differs", (out / "index.html").read_text())


if __name__ == "__main__":
    unittest.main()
