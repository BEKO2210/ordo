"""Tests for record.py: python3 -m unittest discover -s tools/ai-bench"""
import contextlib
import io
import json
import pathlib
import tempfile
import unittest

import record


class ExtractTest(unittest.TestCase):
    def test_today_reads_the_apps_prompt(self):
        system, grammar = record.today()
        self.assertTrue(system.startswith("You turn one command"))
        self.assertTrue(grammar.startswith("root ::="))
        self.assertNotIn("${", system)
        # the last example is the "none" answer, as valid JSON
        self.assertEqual(json.loads(system.splitlines()[-1])["action"], "none")

    def test_example_expands_like_command_planner(self):
        kt = ('const val GRAMMAR_TODAY = """root ::= x"""\n'
              'val SYSTEM_TODAY = """Say\n${example("delete", "Scans", "", "\\"image\\"", "", "", 0, "days", 4, "gb", "")}"""')
        system, grammar = record.today(kt)
        self.assertEqual(grammar, "root ::= x")
        plan = json.loads(system.splitlines()[-1])
        self.assertEqual(plan["kinds"], ["image"])
        self.assertEqual((plan["action"], plan["source"], plan["larger_than"], plan["size_unit"]), ("delete", "Scans", 4, "gb"))

    def test_guarded_reads_prompt_c(self):
        system, grammar = record.guarded()
        self.assertIn("show", system)
        self.assertTrue(grammar.startswith("root ::="))
        self.assertIn('"Hörbücher"', system)

    def test_missing_prompt_fails_loudly(self):
        with self.assertRaisesRegex(ValueError, "GRAMMAR_TODAY"):
            record.today("nothing here")
        with self.assertRaisesRegex(ValueError, "SYSTEM_C"):
            record.guarded("nothing here")


class DryRunTest(unittest.TestCase):
    def test_dry_run_sends_and_writes_nothing(self):
        with tempfile.TemporaryDirectory() as d:
            bench = pathlib.Path(d)
            (bench / "cases.jsonl").write_text(json.dumps({"id": "c0000", "text": "Lösche die PDFs"}) + "\n", encoding="utf-8")
            old_bench, old_post = record.BENCH, record.post
            record.BENCH = bench
            record.post = lambda *a: self.fail("dry run sent a request")
            try:
                out = io.StringIO()
                with contextlib.redirect_stdout(out):
                    record.main(["--design", "guarded", "--dry-run"])
            finally:
                record.BENCH, record.post = old_bench, old_post
            self.assertIn("1 cases", out.getvalue())
            self.assertEqual(sorted(p.name for p in bench.iterdir()), ["cases.jsonl"])


if __name__ == "__main__":
    unittest.main()
