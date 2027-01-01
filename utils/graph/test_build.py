#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build

OWN = build.OWN


class BuildTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        package = "me.zhanghai.android.files"
        self.write("viewer/pdf/Page.kt", f"package {package}.viewer.pdf\n\nclass Page {{\n    val size = 1\n}}\n")
        self.write("viewer/pdf/Reader.kt", f"package {package}.viewer.pdf\n\nfun read(page: Page) = page.size\n")
        self.write("vault/Vault.kt", f"package {package}.vault\n\nimport {package}.viewer.pdf.Page\n\ninternal object Vault\n")
        self.write("ai/Chat.kt", f"package {package}.ai\n\nclass Chat {{ val Page = 2 }}\n")
        self.write("viewer/pdf/Note.kt", f"package {package}.viewer.pdf\n\n// then the Page follows\nprivate fun hidden() = \"http://x\"\n")
        self.write("viewer/pdf/Other.kt", f"package {package}.viewer.pdf\n\nval other = hidden\n")
        paths = [OWN + p for p in ("viewer/pdf/Page.kt", "viewer/pdf/Reader.kt", "vault/Vault.kt", "ai/Chat.kt",
                                  "viewer/pdf/Note.kt", "viewer/pdf/Other.kt")]
        nodes = [{"id": str(i), "source_file": p} for i, p in enumerate(paths)] + [{"id": "x", "source_file": ""}]
        links = [{"source": a, "target": b} for a, b in ("10", "20", "30", "32", "x0", "00", "01", "40", "54")]
        self.graph = {"nodes": nodes, "links": links}

    def write(self, name, text):
        path = self.root / OWN / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def test_only_connections_the_source_confirms(self):
        data = build.build(self.graph, self.root, today=build.date(2027, 1, 1))
        names = [f[0].rsplit("/", 1)[1] for f in data["files"]]
        pairs = {tuple(sorted((names[a], names[b]))) for a, b in data["edges"]}
        # Dropped: a member that happens to be called Page, a name in a comment, and another file's private function.
        self.assertEqual({("Page.kt", "Reader.kt"), ("Page.kt", "Vault.kt")}, pairs)
        self.assertEqual(6, data["total"])
        self.assertEqual("2027-01-01", data["changed"])
        self.assertTrue(all(abs(v) <= 1000 for f in data["files"] for v in f[2:]))

    def test_unchanged_code_changes_nothing(self):
        data = build.build(self.graph, self.root)
        self.assertIsNone(build.build(self.graph, self.root, data))

    def test_areas(self):
        for path, name in ((OWN + "viewer/pdf/A.kt", "documents"), (OWN + "viewer/video/A.kt", "video"),
                           (OWN + "filelist/A.kt", "files"), (OWN + "util/A.kt", "base"),
                           (build.JAVA + "com/google/A.java", "base")):
            self.assertEqual(name, build.area(path))


if __name__ == "__main__":
    unittest.main()
