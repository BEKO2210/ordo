# SPDX-License-Identifier: GPL-3.0-or-later
"""Check the real AVIF/WebP outputs as well as future PNG replacements."""

from contextlib import redirect_stdout
import io
from pathlib import Path
import struct
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import pictures as pics, generate_site as site
from website.test_examples import webp_size


class PictureTest(unittest.TestCase):
    def test_sizes_never_stretch_repeat_or_upscale(self):
        for width, height in ((1080, 2340), (1440, 3120), (540, 1200), (432, 955),
                              (288, 640), (192, 427), (170, 321), (900, 2001)):
            for small in (True, False):
                variants = pics.variants(width, height, small)
                sizes = [w for w, _ in variants]
                self.assertEqual(sorted(set(sizes)), sizes)
                self.assertEqual(min(width, 1080), sizes[-1])
                for w, h in variants:
                    self.assertLessEqual(abs(h - w * height / width), .5)

    def test_high_resolution_replacement_updates_preload_and_fallback(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp, "replacement.png")
            source.write_bytes(b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR" + struct.pack(">II", 1080, 2340))
            with patch.object(pics, "source", return_value=source):
                for lang in site.LANGS:
                    p = site.Page("home", lang, [])
                    shot = p.shot("home-dark", eager=True)
                    for suffix in ("webp", "avif"):
                        self.assertIn(f"{lang}-home-dark-1080.{suffix} 1080w", shot)
                    self.assertIn(f"{lang}-home-dark-1080.avif 1080w", p.head())
                    self.assertIn('width="192" height="416"', shot)
            source.write_bytes(b"invalid")
            with self.assertRaises(ValueError):
                pics.dimensions(source)

    def test_wide_screens_share_preload_sizes_and_lazy_images_use_the_actual_slot(self):
        for lang in site.LANGS:
            page = site.Page("home", lang, [])
            sizes = page.image_data("home-dark")[2]
            self.assertIn("(min-width: 1500px) 432px", sizes)
            self.assertIn(f'imagesizes="{sizes}"', page.head())
            self.assertEqual(2, page.shot("home-dark", eager=True).count(f'sizes="{sizes}"'))
            self.assertEqual(2, page.shot("gallery").count('sizes="auto, '))

    def test_manifest_and_encoded_pixels(self):
        with redirect_stdout(io.StringIO()):
            self.assertEqual(pics.export(check=True), 0)
        self.assertNotIn("ai", pics.SHOTS)
        for lang in site.LANGS:
            for name in pics.SHOTS:
                for w, h in pics.outputs(lang, name):
                    self.assert_formats(pics.TARGET / f"{lang}-{name}-{w}.avif", w, h)

    def assert_formats(self, path, w, h):
        data = path.read_bytes()
        self.assertIn(b"ftypavif", data[:24], path)
        # ImageSpatialExtentsProperty of the single still image.
        self.assertEqual((w, h), struct.unpack_from(">II", data, data.index(b"ispe") + 8), path)
        self.assertEqual((w, h), webp_size(path.with_suffix(".webp")), path)

    def test_about_portrait_has_matching_preload_and_uncropped_candidates(self):
        for lang in site.LANGS:
            page = site.Page("about", lang, [])
            _, sources, sizes, _, _ = site.about.image_data(page)
            self.assertIn(f'imagesrcset="{sources["avif"]}" imagesizes="{sizes}"', page.head())
            for candidates in sources.values():
                self.assertIn(f'srcset="{candidates}" sizes="{sizes}"', page.body())
        for w, h in pics.variants(1200, 1500):
            self.assert_formats(pics.TARGET.parent / f"belkis-{w}.avif", w, h)

    def test_changed_png_invalidates_check_even_with_unchanged_dimensions(self):
        with patch.object(pics, "digest", return_value="changed"), redirect_stdout(io.StringIO()):
            self.assertEqual(pics.export(check=True), 1)
