"""Offline regression tests. No Codex processes, network, Gradle or device needed."""
import json
from pathlib import Path
import tempfile
from types import SimpleNamespace
import threading
import unittest
from unittest.mock import patch

import band
import translate
from assemble import check, stage
from extract import missing
from languages import BATCHES, DIRS, GLOSS, LANG, QUANTITIES, cardinal_table, completed
from resources import ENGLISH, RES, atomic, load, read


class PipelineTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.work = self.root / 'work'
        self.stop = threading.Event()

    def test_six_batches_follow_automatically(self):
        atomic(self.root / 'values/strings.xml', '<resources><string name="hello">Hello</string></resources>')
        args = SimpleNamespace(probe=False, batch=None, verify=False, recheck=None, approve=False)
        with patch.object(band, 'WORK', self.work), patch.object(band, 'RES', self.root), \
                patch.object(band, 'log'), patch.object(translate, 'invoke', return_value={'hello': 'Hi'}) as writer, \
                patch.object(band, 'invoke', return_value={}) as reader:
            band.run(args, self.stop)
            band.run(args, self.stop)
            self.assertEqual(writer.call_count, 24)
            self.assertEqual(reader.call_count, 24)
            for i, group in enumerate(BATCHES, 1):
                path = self.work / f'batch-{i}'
                self.assertEqual((path / 'ready').read_text().split(), list(group))
                self.assertFalse((path / 'approved').exists())
            args.batch, args.verify = 3, True
            band.run(args, self.stop)
            args.verify, args.recheck = False, 'pt-rPT'
            band.run(args, self.stop)
            self.assertEqual(reader.call_count, 25)
            args.recheck, args.approve = None, True
            registry = self.root / 'complete.txt'
            registry.write_text('bn es\n')
            with patch.object(band, 'COMPLETE', registry), patch.object(band, 'completed',
                    side_effect=lambda: registry.read_text().split()):
                band.run(args, self.stop)
                band.run(args, self.stop)
                self.assertEqual(registry.read_text(), 'bn es\npt-rPT cs ro el\n')

    def test_cardinal_table_uses_region_and_ignores_ordinals(self):
        path = self.root / 'plurals.xml'
        path.write_text('<supplementalData><plurals type="cardinal"><pluralRules locales="pt_PT">'
                        '<pluralRule count="one"/><pluralRule count="other"/></pluralRules></plurals>'
                        '<plurals type="ordinal"><pluralRules locales="pt_PT"><pluralRule count="other"/>'
                        '</pluralRules></plurals></supplementalData>')
        self.assertEqual(cardinal_table(path, ['pt-rPT']), 'pt-rPT: one other\n')

    def test_inventory(self):
        self.assertEqual(len(set(sum(BATCHES, ()))), 24)
        self.assertEqual(set(LANG), set(QUANTITIES))
        self.assertEqual(set(LANG), set(GLOSS))
        self.assertEqual(len(completed()), len(set(completed())))
        for lang in LANG:
            self.assertTrue((RES / DIRS[lang]).is_dir())
        self.assertEqual(QUANTITIES['ar'], 'zero one two few many other'.split())
        self.assertEqual(QUANTITIES['iw'], 'one two other'.split())
        self.assertEqual(QUANTITIES['gl'], 'one many other'.split())
        self.assertEqual(QUANTITIES['vi'], 'one other'.split())

    def test_rtl_and_escaping(self):
        for lang in ('ar', 'iw', 'fa'):
            self.assertIsNotNone(translate.problems('%1$s %2$d', '%2$d %1$s', lang))
            self.assertIsNotNone(translate.problems('x → y', 'x → y', lang))
        self.assertIsNotNone(translate.problems('time left', 'اليمين', 'ar'))
        self.assertIsNone(translate.problems('more left', 'اليسار', 'ar', 'video_sound_balance_left_button'))
        self.assertIsNone(translate.problems('" and "', '" و "', 'ar', 'ai_net_and'))
        self.assertIsNotNone(translate.problems('" and "', r'\" و \"', 'ar', 'ai_net_and'))
        self.assertIsNotNone(translate.problems('say “Delete …”', 'قل «حذف»', 'ar', 'ai_refused_delete_text'))
        self.assertIsNotNone(translate.problems('a', 'b & c'))
        self.assertIsNotNone(translate.problems(['abc'], []))
        self.assertIsNotNone(translate.problems({'other': '%d'}, {'other': '%d'}, 'tr'))

    def test_resume_only_missing_and_two_refills(self):
        entries = [{'name': 'a', 'en': 'OK'}, {'name': 'b', 'en': 'Hello %s'}]
        out = self.work / 'out.json'
        with patch.object(translate, 'invoke', side_effect=[{'a': 'Tamam'}, {'b': 'Hata'}, None]) as model:
            with self.assertRaises(ValueError):
                translate.translate(entries, out, 'tr', self.stop)
            self.assertEqual(model.call_count, 3)
            self.assertNotIn('"name":"a"', model.call_args.args[0])
        self.assertEqual(read(out), {'a': 'Tamam'})
        with patch.object(translate, 'invoke', return_value={'b': 'Merhaba %s'}) as model:
            translate.translate(entries, out, 'tr', self.stop)
            self.assertNotIn('"name":"a"', model.call_args.args[0])

    def test_existing_forms_and_labels_survive(self):
        source = {'plurals:files': {'other': '%d files'}, 'share': 'Share'}
        have = {'plurals:files': {'other': '%d tệp'}, 'share': 'Chia sẻ '}
        package = missing('vi', source, have)
        with patch.object(translate, 'invoke', return_value={'plurals:files': {'one': '%d tệp'}}) as model:
            result = translate.translate(package, self.work / 'out.json', 'vi', self.stop)
            self.assertNotIn('"name":"share"', model.call_args.args[0])
        self.assertEqual(result['share'], 'Chia sẻ')
        self.assertEqual(result['plurals:files'], {'one': '%d tệp', 'other': '%d tệp'})

    def test_limit_cancels_batch_without_xml(self):
        self.fixture()
        with patch.object(band, 'log'), patch.object(translate, 'invoke', side_effect=translate.LimitError('quota')):
            with self.assertRaises(translate.LimitError):
                band.batch(self.work, ['tr'], self.root, self.stop)
        self.assertTrue(self.stop.is_set())
        self.assertFalse((self.work / 'ready').exists())
        self.assertFalse((self.root / 'values-tr').exists())

    def fixture(self):
        atomic(self.root / 'values/strings.xml',
               '<resources><string name="hello">Hello</string><string name="onboarding_ai_example">Move</string>'
               '<plurals name="days"><item quantity="other">%d days</item></plurals></resources>')

    def test_review_is_advisory_and_install_resumes(self):
        self.fixture()
        results = {'hello': 'Merhaba', 'plurals:days': {'one': '%d gün', 'other': '%d gün'}}
        suggestion = {'hello': {'fix': 'Wrong', 'why': 'test', 'severity': 'wrong'}}

        def partial(files):
            atomic(*next(iter(files.items())))
            raise OSError('disk full')

        with patch.object(band, 'log'), patch.object(translate, 'invoke', return_value=results), \
                patch.object(band, 'invoke', return_value=suggestion), patch.object(band, 'publish', partial):
            with self.assertRaises(OSError):
                band.batch(self.work, ['tr'], self.root, self.stop)
        self.assertFalse((self.work / 'ready').exists())
        with patch.object(band, 'log'), patch.object(band, 'parallel', side_effect=AssertionError):
            for _ in range(2):
                band.batch(self.work, ['tr'], self.root, self.stop)
        self.assertEqual(load('tr', self.root)[0], dict(results, onboarding_ai_example='Move'))
        self.assertTrue((self.work / 'ready').exists())
        self.assertEqual(read(self.work / 'findings/tr-000.json'), suggestion)

    def test_all_24_real_resource_layouts_without_model(self):
        source = load('values')[0]
        for lang in sum(BATCHES, ()):
            with self.subTest(lang=lang):
                def placeholder(v):
                    if isinstance(v, list):
                        return [placeholder(t) for t in v]
                    if isinstance(v, dict):
                        return {q: placeholder(v['other']) for q in QUANTITIES[lang]}
                    return v.replace('→', 'to')
                have, owners = load(lang)
                edits = {e['name']: placeholder(e['en']) for e in missing(lang, source, have)}
                edits.update({k: source[k] for k in ENGLISH})
                files = stage(lang, edits)
                translated, new_owners = load(lang, RES, files)
                check(lang, source, translated)
                for k, (path, _) in owners.items():
                    self.assertEqual(path, new_owners[k][0])
                    if k not in edits:
                        self.assertEqual(have[k], translated[k])

    def test_random_sample_excludes_risk_and_reports(self):
        source = {f'word{i}': 'text' for i in range(110)}
        source['a'] = 'overwrite this file'
        atomic(self.work / 'findings/tr-000.json', json.dumps({'word0': {}}))
        band.selection(self.work, 'tr', source, source)
        sample = read(self.work / 'tr-sample.json')
        self.assertEqual(len(set(sample)), 100)
        self.assertNotIn('a', sample)
        self.assertNotIn('word0', sample)
        band.selection(self.work, 'tr', source, source)
        self.assertEqual(read(self.work / 'tr-sample.json'), sample)
