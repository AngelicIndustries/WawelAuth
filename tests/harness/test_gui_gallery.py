"""Offline coverage for the gallery catalog and report builder."""
from argparse import Namespace
from contextlib import nullcontext
from importlib.util import find_spec
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import gui_gallery as gallery


class GalleryTest(unittest.TestCase):
    @unittest.skipUnless(find_spec("PIL"), "optional frame comparison needs Pillow")
    def test_popup_frames_detect_motion_and_missing_edges(self):
        from PIL import Image, ImageDraw

        with TemporaryDirectory() as tmp:
            out = Path(tmp)
            rows = [("Test", "login", "Login", {"classic": "login", "standalone": "login"})]
            with patch.object(gallery, "scenes", return_value=rows):
                for side, x in (("classic", 12), ("standalone", 13)):
                    image = Image.new("RGB", (360, 240))
                    ImageDraw.Draw(image).rectangle((x, 20, x + 249, 200), outline="#666a6d", width=2)
                    image.save(out / (side + "_login.png"))
                with self.assertRaisesRegex(RuntimeError, "login: ModularUI"):
                    gallery.check_frames(out)
                image.save(out / "classic_login.png")
                gallery.check_frames(out)
                self.assertIsNone(gallery.frame_bounds(Image.new("RGB", image.size)))

    def test_each_view_has_a_unique_id_and_screen_check(self):
        rows = list(gallery.scenes())
        self.assertEqual(len(rows), len({key for _, key, _, _ in rows}))
        for variant, checks in (("classic", gallery.CLASSIC), ("standalone", gallery.STANDALONE),
                                ("shared", gallery.COMMON)):
            expected = sorted(key for _, key, _, versions in rows if versions.get(variant))
            self.assertEqual(expected, sorted(key for keys in checks.values() for key in keys.split()))

    def test_comparison_runs_reference_jar_only_with_modular_ui(self):
        args = Namespace(only=None, out=Path("."), wa="candidate", classic_wa="baseline")
        with patch.object(gallery, "client", return_value=nullcontext()) as launch, patch.object(gallery, "replay"):
            gallery.capture(args)
        clients = [call.args[1] for call in launch.call_args_list]
        self.assertEqual([(c.wa, c.without_modular_ui) for c in clients], [("candidate", True), ("baseline", False)])
        self.assertEqual(args.wa, "candidate")

    def test_dialog_requires_its_own_panel(self):
        gallery.check_state("login", "classic", "AccountManagerScreen/wawelauth_login")
        with self.assertRaises(RuntimeError):
            gallery.check_state("login", "classic", "AccountManagerScreen/wawelauth_account_manager")

    def test_missing_or_wrong_size_capture(self):
        with TemporaryDirectory() as tmp:
            out = Path(tmp)
            (out / "build.txt").write_text("a" * 64)
            rows = [("Test", "login", "Login", {"classic": "login", "standalone": "login"})]
            with patch.object(gallery, "scenes", return_value=rows):
                with self.assertRaises(FileNotFoundError):
                    gallery.render(out)
                self.assertFalse((out / "index.html").exists())
                for side, name in [("classic", "AccountManagerScreen/wawelauth_login"),
                                   ("standalone", "VanillaLoginScreen")]:
                    (out / (side + "_login.txt")).write_text(name)
                    (out / (side + "_login.png")).write_bytes(gallery.SKIN)
                with self.assertRaises(RuntimeError):
                    gallery.render(out)  # a valid image, but the wrong size
