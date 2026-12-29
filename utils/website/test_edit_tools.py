# SPDX-License-Identifier: GPL-3.0-or-later
"""Check the editor's static fallback, optional exports and app terminology."""

import re
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import edit_tools as editor
from website.import_edits import import_edits

APP = Path(__file__).resolve().parents[2] / "app/src/main"


def frame(width, height):
    """Just a JPEG header. No real photos, phone or image library needed."""
    return b"\xff\xd8\xff\xe0\x00\x04ab\xff\xc2\x00\x0b\x08" + height.to_bytes(2, "big") + width.to_bytes(2, "big")


def rgba(width, height):
    return b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR" + width.to_bytes(4, "big") + height.to_bytes(4, "big") + b"\x08\x06"


class EditorTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.media = Path(directory.name) / "edit"
        self.media.mkdir()
        self.site = self.media.parent / "site"
        self.site.mkdir()
        mock = patch.object(editor, "MEDIA", self.media)
        mock.start()
        self.addCleanup(mock.stop)

    def test_only_icons_and_app_instructions_without_exports(self):
        for en in (False, True):
            folder = "values" if en else "values-de"
            resources = ET.parse(APP / "res" / folder / "image_editor_strings.xml")
            for preview in (False, True):
                names = ("ai_subject", "ai_tap", "ai_erase", "ai_upscale", "auto", "heal") if preview else (
                    "ai_card_cutout", "ai_card_tap", "ai_erase", "ai_upscale", "ai_card_auto", "tool_spots")
                html = editor.edit_tools(en, preview)
                labels = [resources.find(f"string[@name='image_editor_{key}']").text for key in names]
                controls = re.findall(r'name="edit-tool" value="(\w+)"[^>]*><span><svg class="icon (\w+)".*?</svg>(.*?)</span>', html)
                self.assertEqual([(key, key, label) for key, label in zip(editor.FILES, labels)], controls)
                self.assertNotRegex(html, "edit-sketch|edit-bird|<img")
                self.assertEqual(1, html.count(" checked"))
                self.assertNotIn("media/edit/", html)
                self.assertNotIn("<canvas", html)

    def test_downloads_correspond_to_model_parts(self):
        source = (APP / "java/me/zhanghai/android/files/editor/image/ai/ImageAiModel.kt").read_text()
        parts = re.findall(r'part\("([^"]+)", "[^"]+", ([0-9_]+)L', source)
        sizes = {}
        for file, count in parts:
            name = "mobilesam" if file.startswith("mobilesam-") else file
            sizes[name] = sizes.get(name, 0) + int(count)
        self.assertEqual(6, len(sizes))
        for en in (False, True):
            html = editor.edit_tools(en)
            for size in sizes.values():
                mb = size / 1_000_000
                amount = f"{mb:.1f}" if mb < 10 else f"{mb:.0f}"
                self.assertIn((amount if en else amount.replace(".", ",")) + " MB", html)
            self.assertEqual(2, html.count("No download" if en else "Ohne Download"))

    def test_each_scene_requires_all_its_files(self):
        fixture = {"tap-cut.png": rgba(20, 15), "tap-points.json": b"[[0.25,0.3],[0.65,0.7]]",
                   "detail-x4.jpg": frame(80, 60)}
        for key, names in editor.FILES.items():
            for name in names:
                path = self.media / name
                path.touch()
                self.assertNotIn(f'data-edit="{key}"', editor.edit_tools(False))
                path.write_bytes(fixture.get(name, frame(20, 15)))
            for en in (False, True):
                html = editor.edit_tools(en)
                self.assertIn(f'data-edit="{key}"', html)
                for name in names:
                    if not name.endswith(".json"):
                        self.assertIn(("../" if en else "") + "media/edit/" + name, html)
        self.assertIn('style="mask-image:url(../media/edit/object-mask.png)"', html)
        self.assertNotIn("edit-sketch", html)
        self.assertEqual(2, html.count("<canvas"))
        self.assertEqual(1, html.count('class="loupe"'))
        self.assertIn('width="80" height="60" src="../media/edit/detail-x4.jpg"', html)

    def test_taps_use_fractional_positions_native_controls_and_the_same_alpha_for_light(self):
        source, cut, points = (self.media / f for f in editor.FILES["cutout"])
        source.write_bytes(frame(20, 15))
        cut.write_bytes(rgba(20, 15))
        points.write_text('[[0.15, 0.6], [0.55, 0.6]]')
        for en in (False, True):
            html = editor.edit_tools(en)
            self.assertNotIn("tap-points.json", html)
            self.assertEqual(2, html.count("tap-cut.png"))
            self.assertIn('id="tap-0" checked', html)
            self.assertIn('for="tap-1" aria-hidden="true" style="left:15.0000%;top:60.0000%"', html)
            self.assertIn('for="tap-2" aria-hidden="true" style="left:55.0000%;top:60.0000%"', html)
            self.assertIn("linear-gradient(90.000deg, black 30.00%, transparent 40.00%)", html)
            self.assertEqual(3, html.count('name="tap-step"'))
            self.assertIn("Second tap" if en else "2. Tipp", html)
            self.assertNotIn("<canvas", html)

    def test_invalid_taps_or_an_opaque_or_misaligned_export_cannot_light_a_false_outline(self):
        source, cut, points = (self.media / f for f in editor.FILES["cutout"])
        source.write_bytes(frame(20, 15))
        cut.write_bytes(rgba(20, 15))
        for text in ("bad", "null", "[]", "[[0,0],[0,0]]", "[[0,0],[1,2]]", '[[0,0],["x",0]]'):
            points.write_text(text)
            self.assertNotIn("tap-cut", editor.edit_tools(False))
        points.write_text("[[0.2,0.3],[0.7,0.8]]")
        for data in (b"partial", rgba(15, 20), rgba(20, 15)[:-1] + b"\x02"):
            cut.write_bytes(data)
            self.assertNotIn("tap-cut", editor.edit_tools(False))

    def test_auto_compares_two_native_photos_and_has_a_hold_control(self):
        for name in editor.FILES["auto"]:
            (self.media / name).write_bytes(frame(20, 15))
        for en in (False, True):
            html = editor.edit_tools(en)
            self.assertIn('class="edit-hold"', html)
            self.assertIn('type="checkbox"><span>Auto</span>', html)
            self.assertIn("Hold the photo" if en else "Foto gedrückt halten", html)
            self.assertIn("auto-before.jpg", html)
            self.assertIn("auto-after.jpg", html)
            self.assertNotIn("<canvas", html)

    def test_import_preflights_every_pair_and_keeps_exports_byte_for_byte(self):
        source = self.media.parent / "material"
        source.mkdir()
        self.assertEqual([], import_edits(source, self.media))
        (self.media / "tap-cut.png").write_bytes(b"previous")
        (source / "tap-cut.png").write_bytes(rgba(20, 15) + b"IEND\xaeB\x60\x82")
        jpeg = frame(20, 15) + b"\xff\xd9"
        (source / "tap-original.jpg").write_bytes(jpeg)
        with self.assertRaises(ValueError):
            import_edits(source, self.media)
        (source / "tap-points.json").write_text('{"points":[{"x":0.2,"y":0.3},{"x":0.6,"y":0.7}]}')
        (source / "auto-before.jpg").write_bytes(jpeg)
        for invalid in (frame(20, 15), frame(19, 15) + b"\xff\xd9"):
            (source / "auto-after.jpg").write_bytes(invalid)
            with self.assertRaises(ValueError):
                import_edits(source, self.media)
            self.assertEqual(b"previous", (self.media / "tap-cut.png").read_bytes())
        (source / "auto-after.jpg").write_bytes(jpeg)
        expected = editor.FILES["cutout"] + editor.FILES["auto"]
        self.assertCountEqual(expected, import_edits(source, self.media))
        for file in expected:
            self.assertEqual((self.media / file).read_bytes(), (source / file).read_bytes())

    def test_partial_or_mismatched_comparison_is_omitted(self):
        (self.media / "detail-small.jpg").write_bytes(frame(20, 15))
        result = self.media / "detail-x4.jpg"
        for data in (b"partial", frame(80, 59), frame(19, 15), frame(80, 60)[:-1]):
            result.write_bytes(data)
            self.assertNotIn("detail-x4.jpg", editor.edit_tools(True))

    def test_only_the_complete_dog_export_gets_native_background_controls(self):
        source, cutout = editor.FILES["subject"]
        (self.media / source).write_bytes(frame(1086, 1448))
        self.assertNotIn('name="ground"', editor.edit_tools(False))
        (self.media / cutout).write_bytes(b"export")
        for en in (False, True):
            html = editor.edit_tools(en)
            self.assertIn("Preview background" if en else "Hintergrund der Vorschau", html)
            controls = re.findall(r'<input type="radio" name="ground" value="(\w+)"( checked)?><span>(.*?)</span>', html)
            self.assertEqual(controls, [("sand", " checked", "Sand"), ("sea", "", "Teal" if en else "Petrol"),
                                        ("clear", "", "Transparent")])
            self.assertRegex(html, r'name="edit-tool" value="subject"[^>]+ checked>')
            self.assertEqual(1, html.count('type="checkbox"'))
            self.assertIn('<label class="edit-photos" for="subject-switch"', html)
            self.assertIn('<input type="checkbox" id="subject-switch">', html)
            self.assertNotIn("<canvas", html)

    def test_paint_and_glass_keep_separate_keyboard_and_static_controls(self):
        for key in ("object", "detail"):
            for name in editor.FILES[key]:
                (self.media / name).write_bytes(frame(80, 60) if name == "detail-x4.jpg" else frame(20, 15))
        for en in (False, True):
            html = editor.edit_tools(en)
            self.assertEqual(2, html.count('<button hidden type="button" aria-label="'))
            self.assertEqual(2, html.count('type="checkbox"'))
            self.assertIn("Space to apply" if en else "Leertaste zum Anwenden", html)
            self.assertIn("Space to centre" if en else "Leertaste zum Zentrieren", html)
            self.assertIn('<span class="loupe" aria-hidden="true"></span>', html)
            self.assertEqual(1, html.count("mask-image:"))
            self.assertNotIn('name="ground"', html)

    def test_responsive_images_are_optional_and_keep_canvas_dimensions(self):
        for key, w, h, widths in (("subject", 1086, 1448, (360, 720, 1086)),
                                 ("object", 1448, 1086, (480, 960, 1448)),
                                 ("spots", 1086, 1448, (360, 720, 1086))):
            names = editor.FILES[key]
            for name in names:
                (self.media / name).write_bytes(frame(w, h))
            for name in names:
                if name.endswith(".jpg"):
                    for width in widths:
                        self.assertIn(f'src="media/edit/{name}"', editor.edit_tools(False))
                        (self.site / f"{Path(name).stem}-{width}.webp").write_bytes(b"variant")
            for en in (False, True):
                root = "../media/" if en else "media/"
                html = editor.edit_tools(en)
                for name in names:
                    if not name.endswith(".jpg"):
                        self.assertIn(root + "edit/" + name, html)
                        continue
                    base = root + "site/" + Path(name).stem
                    self.assertIn(f'width="{widths[0]}" height="{round(h * widths[0] / w)}" src="{base}-{widths[0]}.webp"', html)
                    self.assertIn(f'data-width="{w}"', html)
                    self.assertIn('sizes="auto, ', html)
                    for width in widths:
                        self.assertIn(f"{base}-{width}.webp {width}w", html)
            (self.media / names[0]).unlink()
            self.assertNotIn(f'data-edit="{key}"', editor.edit_tools(False))

    def test_loupe_uses_native_pixel_counts_even_with_smaller_variants(self):
        for name, w, h in (("detail-small", 362, 272), ("detail-x4", 1448, 1088)):
            (self.media / f"{name}.jpg").write_bytes(frame(w, h))
            for width in (480, 960, w):
                (self.site / f"{name}-{width}.webp").write_bytes(b"variant")
        html = editor.edit_tools(False)
        self.assertIn('width="362" height="272" src="media/site/detail-small-362.webp"', html)
        self.assertIn('width="1448" height="1088" src="media/site/detail-x4-1448.webp"', html)
        self.assertNotIn("srcset=", html)


class PublishedToolsTest(unittest.TestCase):
    def test_no_photo_stand_ins_in_any_published_scene(self):
        from website import generate_site as site
        for lang in site.LANGS:
            for key in site.ROUTES:
                html = site.Page(key, lang, []).render()
                self.assertNotRegex(html, "edit-sketch|edit-bird")
                if key == "gallery":
                    self.assertEqual(6, html.count('class="edit-photos"'))
                    self.assertEqual(6, html.count('name="edit-tool"'))
                    self.assertEqual(3, html.count('name="tap-step"'))
                    self.assertEqual(1, html.count('class="edit-hold"'))
                    for name in ('tap-original.jpg', 'tap-cut.png', 'auto-before.jpg', 'auto-after.jpg'):
                        self.assertIn('media/edit/' + name, html)
                    for x, y in ((64.2, 31.1), (17.2, 72.5)):
                        self.assertIn(f'left:{x:.4f}%;top:{y:.4f}%', html)

    def test_auto_reveals_the_export_for_1600_ms_only_if_motion_is_enabled(self):
        css = (editor.MEDIA.parents[1] / "site.css").read_text()
        self.assertRegex(css, r"--tempo-auto:\s*1600ms")
        transition = css.index("transition: opacity var(--tempo-auto) var(--ease-film)")
        scope = css[:transition].rsplit("@media", 1)[1]
        self.assertTrue(scope.strip().startswith("(prefers-reduced-motion: no-preference)"))
        self.assertIn('[data-edit="auto"]:has(:checked)', scope)


if __name__ == "__main__":
    unittest.main()
