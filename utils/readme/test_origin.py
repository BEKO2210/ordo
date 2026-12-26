"""Checks what origin.py counts (run by .github/workflows/readme.yml with -k GenerateTest)."""
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import origin


class OriginGenerateTest(unittest.TestCase):
    def test_counts_lines_from_before_the_fork_as_original_and_skips_blank_ones(self):
        blame = '\n'.join(['a 1 1 2', 'author Hai Zhang', 'boundary', '\tval a = 1', 'a 2 2', 'boundary', '\t   ',
                           'b 3 3 1', 'author Belkis Aslani', '\tval b = 2', 'a 4 4', 'boundary', '\t}'])
        self.assertEqual((2, 1), origin.count(blame))

    def test_every_path_has_its_area(self):
        name = lambda path: origin.AREAS[origin.area(path)][0][0]
        self.assertEqual('Music and video', name('viewer/video/VideoInfo.kt'))
        self.assertEqual('Files: list, copy, move', name('filelist/FileListFragment.kt'))
        self.assertEqual('Shared basics', name('util/Files.kt'))
        self.assertEqual('Shared basics', name('viewer/ViewerDelete.kt'))

    def test_draws_valid_svg_in_both_languages(self):
        import xml.etree.ElementTree as ET
        totals = [[10, 90] for _ in origin.AREAS]
        for lang in origin.TEXTS:
            for theme in origin.COLOURS:
                ET.fromstring(origin.draw(totals, lang, theme))
        self.assertIn('90 % of the app code is new in Ordo', origin.draw(totals, 'en', 'light'))


if __name__ == '__main__':
    unittest.main()
