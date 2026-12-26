"""Checks what origin.py counts (run by .github/workflows/readme.yml with -k GenerateTest)."""
import pathlib
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import origin


class OriginGenerateTest(unittest.TestCase):
    def test_counts_lines_from_before_the_fork_as_original_and_skips_blank_ones(self):
        blame = '\n'.join(['a 1 1 2', 'author Hai Zhang', 'boundary', '\tval a = 1', 'a 2 2', 'boundary', '\t   ',
                           'b 3 3 1', 'author Belkis Aslani', '\tval b = 2', 'a 4 4', 'boundary', '\t}'])
        self.assertEqual((2, 1), origin.count(blame))

    def test_code_copied_from_an_untouched_file_stays_original(self):
        inherited = ''.join(f'fun inherited{i}() = "a line of the foundation, number {i}"\n' for i in range(4))
        with tempfile.TemporaryDirectory() as folder:
            root = pathlib.Path(folder)
            git = lambda *args: subprocess.run(['git', '-c', 'user.name=t', '-c', 'user.email=t@example.com', *args], cwd=root,
                                               check=True, capture_output=True, text=True).stdout
            git('init', '-q')
            (root / 'Old.kt').write_text(inherited)
            (root / 'Existing.kt').write_text('val existing = 1\n')
            git('add', '.')
            git('commit', '-qm', 'foundation')
            fork = git('rev-parse', 'HEAD').strip()
            (root / 'New.kt').write_text(inherited + 'val brandNew = "written after the fork"\n')
            (root / 'Existing.kt').write_text('val existing = 1\n' + inherited)
            git('add', '.')
            git('commit', '-qm', 'copy')
            count = lambda name: origin.count(git(*origin.BLAME, f'{fork}..HEAD', '--', name))
            self.assertEqual((4, 1), tuple(count('New.kt')))
            self.assertEqual((5, 0), tuple(count('Existing.kt')))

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
