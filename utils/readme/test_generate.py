"""Tests for generate.py. Run: python3 -m unittest discover -s utils/readme"""
import pathlib
import shutil
import tempfile
import re
import unittest

import generate

REPO = pathlib.Path(__file__).resolve().parents[2]
BLOCKS = ['badges', 'new', 'status', 'screenshots', 'quality', 'features', 'tests']


def readme(extra=''):
    body = '\n\n'.join(f'hand {n}\n<!-- AUTO:{n} -->\nold\n<!-- /AUTO:{n} -->' for n in BLOCKS)
    return f'# Title\n\n{body}\n{extra}\nhand end\n'


class RepoFixture(unittest.TestCase):
    """A minimal repo with every source the generator reads."""

    def setUp(self):
        self.root = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        self.put('app/build.gradle', "        minSdk 24\n        targetSdk 36\n        versionName '1.2.3'\n"
                 "        versionCode project.findProperty('versionCodeOverride')?.toInteger() ?: 42\n")
        self.put('app/src/main/A.kt', '// SPDX-License-Identifier: GPL-3.0-or-later\n')
        self.put('app/src/test/ATest.kt', '    @Test\n    fun a() {}\n    @Test fun b() {}\n    // @Test off\n')
        self.put('e2e/run.sh', 'tests="smoke"\n[ "$write" = 1 ] && tests="$tests cast"\n')
        self.put('e2e/smoke.sh', '')
        self.put('e2e/cast.sh', '')
        for loc in ('en-US', 'de-DE'):
            base = f'fastlane/metadata/android/{loc}'
            self.put(f'{base}/changelogs/default.txt', f'New:\n• change {loc}\nFeedback: x\n')
            self.put(f'{base}/full_description.txt',
                     f'Intro {loc}.\n\nFind\n• one\n• two\n\nAsk\nSay it.\n• three\n\nPrivacy\nNo data.\n')
            self.put(f'{base}/images/phoneScreenshots/01_home.jpg', '')
        for name in ('README.md', 'README.de.md'):
            self.put(name, readme())
        for lang in ('en', 'de'):
            for name in ('home', 'home-dark'):
                self.put(f'docs/screenshots/{lang}/pairs/{name}.webp', '')

    def put(self, rel, text):
        path = self.root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding='utf-8')

    def text(self, rel):
        return (self.root / rel).read_text(encoding='utf-8')


class GenerateTest(RepoFixture):
    def test_replaces_only_blocks(self):
        out = generate.generate(self.root)[self.root / 'README.md']
        self.assertTrue(out.startswith('# Title\n\nhand badges\n<!-- AUTO:badges -->\n'))
        self.assertTrue(out.endswith('<!-- /AUTO:tests -->\n\nhand end\n'))
        self.assertIn('Unit tests: 2 tests in 1 test classes', out)
        self.assertNotIn('\nold\n', out)
        self.assertIn('Current version 1.2.3 · default `versionCode` 42', out)
        self.assertIn('Android 7.0 and later (minSdk 24, targetSdk 36 = Android 16)', out)
        self.assertIn('> **New in 1.2.3**\n> - change en-US\n>\n> [All versions and what changed in each](', out)
        self.assertNotIn('Feedback', out)
        self.assertIn('**Find**\n\n- one\n- two', out)
        self.assertIn('**Ask**\n\nSay it.\n\n- three', out)
        self.assertNotIn('Privacy', out)
        self.assertIn('docs/screenshots/en/pairs/home.webp', out)
        self.assertNotIn('phoneScreenshots', out)
        self.assertIn('GPL--3.0--or--later', out)
        self.assertIn('2 scripts', out)
        self.assertIn('| **2** | automated tests.', out)
        self.assertIn('badge/tests-2-15803D', out)

    def test_german_readme_uses_german_sources(self):
        out = generate.generate(self.root)[self.root / 'README.de.md']
        self.assertIn('> **Neu in 1.2.3**\n> - change de-DE\n>\n> [Alle Versionen', out)
        self.assertIn('docs/screenshots/de/pairs/home.webp', out)
        self.assertIn('Startseite im Dunkelmodus, neu und klassisch', out)
        self.assertNotIn('docs/screenshots/en/', out)
        self.assertNotIn('en-US', out)

    def test_idempotent(self):
        for path, text in generate.generate(self.root).items():
            path.write_text(text, encoding='utf-8')
        again = generate.generate(self.root)
        for path, text in again.items():
            self.assertEqual(path.read_text(encoding='utf-8'), text)

    def test_language_count_waits_for_last_approval(self):
        for name in ('README.md', 'README.de.md', 'docs/KI-BEFEHLE.md', 'docs/en/KI-BEFEHLE.md',
                     'docs/zh-CN/KI-BEFEHLE.md', 'docs/zh-TW/KI-BEFEHLE.md', 'utils/translations/quantities.txt'):
            self.put(name, (REPO / name).read_text())
        codes = [code for line in self.text('utils/translations/quantities.txt').splitlines()
                 for code in line.split(':')[0].split()]
        self.put('utils/translations/complete.txt', ' '.join(codes[:-1]))
        self.assertEqual(len(generate.generate(self.root)), 2)
        self.put('utils/translations/complete.txt', ' '.join(codes))
        output = generate.generate(self.root)
        self.assertEqual(len(output), 6)
        for path, text in output.items():
            self.assertIn('generated:interface-languages', text)
            self.assertIn(str(len(codes) + 4), text.split('generated:interface-languages')[1].split('\n\n')[0])
            path.write_text(text)
        self.assertEqual(generate.generate(self.root), output)

    def test_missing_source_writes_nothing(self):
        (self.root / 'fastlane/metadata/android/de-DE/changelogs/default.txt').unlink()
        before = self.text('README.md')
        with self.assertRaisesRegex(generate.SourceError, 'de-DE/changelogs/default.txt'):
            generate.generate(self.root)
        self.assertEqual(self.text('README.md'), before)

    def test_main_exits_nonzero_and_keeps_files(self):
        self.put('app/build.gradle', 'nothing here\n')
        before = {n: self.text(n) for n in ('README.md', 'README.de.md')}
        import sys
        argv, sys.argv = sys.argv, ['generate.py', str(self.root)]
        try:
            with self.assertRaises(SystemExit) as e:
                generate.main()
        finally:
            sys.argv = argv
        self.assertIn('versionName', str(e.exception.code))
        self.assertEqual({n: self.text(n) for n in before}, before)

    def test_missing_or_unknown_marker_fails(self):
        self.put('README.md', readme().replace('<!-- AUTO:tests -->', '<!-- AUTO:testz -->'))
        with self.assertRaisesRegex(generate.SourceError, 'README.md: blocks'):
            generate.generate(self.root)

    def test_unknown_api_level_fails(self):
        self.put('app/build.gradle', "minSdk 99\ntargetSdk 36\nversionName '1'\nversionCode 1\n")
        with self.assertRaisesRegex(generate.SourceError, 'API level 99'):
            generate.generate(self.root)

    def test_e2e_script_listed_but_missing_fails(self):
        (self.root / 'e2e/cast.sh').unlink()
        with self.assertRaisesRegex(generate.SourceError, 'e2e/cast.sh'):
            generate.generate(self.root)

    def test_missing_hero_screenshot_fails_even_with_play_images(self):
        (self.root / 'docs/screenshots/en/pairs/home-dark.webp').unlink()
        before = {name: self.text(name) for name in ('README.md', 'README.de.md')}
        with self.assertRaisesRegex(generate.SourceError, 'missing screenshot: docs/screenshots/en/pairs/home-dark.webp'):
            generate.generate(self.root)
        self.assertEqual({name: self.text(name) for name in before}, before)


class RealRepoTest(unittest.TestCase):
    def test_committed_readmes_are_current(self):
        for path, text in generate.generate(REPO).items():
            self.assertEqual(path.read_text(encoding='utf-8'), text, f'{path.name}: run utils/readme/generate.py')

    def test_the_landing_page_names_the_newest_version(self):
        # written by hand on a release: the line above the headline must not stay behind the list it leads to
        for page, log in (('docs/index.html', 'docs/neu.html'), ('docs/en/index.html', 'docs/en/whats-new.html')):
            newest = re.search(r'<h3 class="num">([^<]+)</h3>', (REPO / log).read_text(encoding='utf-8')).group(1)
            line = re.search(r'<a class="fresh".*?</a>', (REPO / page).read_text(encoding='utf-8'), re.S).group(0)
            self.assertRegex(line, rf'[Vv]ersion {re.escape(newest)}(?![\d.])', page)


if __name__ == '__main__':
    unittest.main()
