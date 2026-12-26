#!/usr/bin/env python3
# Copyright (c) 2026 Belkis Aslani
# SPDX-License-Identifier: Apache-2.0
"""The buddy without a phone and without a model: what it shows the model, what it touches, and where it stops and asks."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import buddy


def node(text="", box=(0, 0, 10, 10), *marks, id="", desc="", type="View"):
    return {"package": "app", "text": text, "desc": desc, "id": id, "type": type, "box": list(box), "is": ["enabled", *marks]}


def row(name, y):
    return [node("", (0, y, 1000, y + 100), "clickable", "long", id="row"), node(name, (100, y, 300, y + 50), id="name"),
            node("", (900, y, 1000, y + 100), "clickable", id="menu", desc="More")]


PAGE = [node("Files", (0, 0, 500, 50)), *row("a.txt", 100), *row("b.txt", 200),
        node("", (800, 900, 900, 1000), "clickable", id="fab"), node("", (700, 900, 800, 1000), "clickable")]


class FakeHand:
    """Answers like the helper; `pages` are what is on the screen after each touch."""

    def __init__(self, *pages, answer=None):
        self.pages, self.sent, self.answer = list(pages), [], answer or {"ok": True}

    def tree(self, **more):
        return self.pages[0]

    def do(self, command, **more):
        if command != "settle":
            self.sent.append((command, more))
            if len(self.pages) > 1:
                self.pages.pop(0)
        return dict(self.answer)


def run(hand, *steps, says=None):
    asked, steps = [], list(steps)

    def ask(question):
        asked.append(question)
        return says

    end = buddy.run(hand, "errand", lambda *_: steps.pop(0) if steps else {"do": "done", "text": ""}, ask)
    return end, asked


def test_a_row_carries_its_words_and_its_menu_says_whose_it_is():
    names = [t["label"] for t in buddy.things(PAGE)]
    assert names == ["Files", "a.txt", "More (a.txt)", "b.txt", "More (b.txt)", "[fab]", "(no name)"], names


def test_it_touches_the_thing_that_was_meant():
    h = FakeHand(PAGE)
    run(h, {"do": "tap", "n": 5}, {"do": "hold", "n": 4}, {"do": "tap", "n": 6})
    assert h.sent == [("tap", {"target": "More", "id": "menu", "type": "View", "index": 1}),
                      ("longtap", {"target": "b.txt", "id": "name", "type": "View", "index": 0}),
                      ("tap", {"id": "fab", "type": "View", "index": 0})], h.sent


def test_a_page_that_changed_while_the_model_was_thinking_is_not_touched():
    h = FakeHand(PAGE)

    def think(*_):
        h.pages[0] = [PAGE[0], *row("new.txt", 100), *row("a.txt", 200)]
        return steps.pop(0)

    steps = [{"do": "tap", "n": 2}, {"do": "done", "text": ""}]
    buddy.run(h, "errand", think, lambda q: None)
    assert h.sent == [], h.sent


def test_what_counts_is_asked_first():
    for name in ("Delete", "Löschen", "Senden", "Jetzt kaufen", "Zahlungspflichtig bestellen", "Posten", "Allow", "Installieren", "Speichern", "Replace", "Alles auswählen", "Select all", "Hierher verschieben", "Move here", "Einfügen"):
        h = FakeHand([node(name, (0, 0, 9, 9), "clickable")])
        end, asked = run(h, {"do": "tap", "n": 1})
        assert h.sent == [] and len(asked) == 1 and name in asked[0] and end["end"] == "asks", (name, h.sent, asked, end)
    h = FakeHand([node("", (0, 0, 9, 9), "clickable", id="btnSend")])
    assert run(h, {"do": "tap", "n": 1})[1] and h.sent == []


def test_ok_under_a_question_that_counts_is_asked_too():
    h = FakeHand([node("Delete 2 files?", (0, 0, 9, 9)), node("OK", (0, 20, 9, 29), "clickable")])
    end, asked = run(h, {"do": "tap", "n": 2})
    assert h.sent == [] and asked, (h.sent, asked)


def test_the_question_says_where():
    h = FakeHand([node("Pictures", (0, 0, 9, 9)), node("Move here", (0, 20, 9, 29), "clickable")])
    _, asked = run(h, {"do": "tap", "n": 2})
    assert asked and "Pictures" in asked[0], asked


def test_a_thing_without_any_name_is_asked_about():
    h = FakeHand(PAGE)
    assert run(h, {"do": "tap", "n": 7})[1] and h.sent == []


def test_a_yes_lets_it_go_on():
    h = FakeHand([node("Delete", (0, 0, 9, 9), "clickable")])
    end, asked = run(h, {"do": "tap", "n": 1}, says="yes")
    assert len(h.sent) == 1 and len(asked) == 1 and end["end"] == "done", (h.sent, asked, end)


def test_harmless_words_are_not_asked_about():
    for name in ("Umbenennen", "Verschieben", "Ordner", "Search", "Posteingang"):
        h = FakeHand([node(name, (0, 0, 9, 9), "clickable")])
        assert not run(h, {"do": "tap", "n": 1})[1] and len(h.sent) == 1, name


def test_a_persons_touch_ends_it_at_once():
    h = FakeHand(PAGE, answer={"ok": False, "why": "refused", "trouble": "human"})
    end, _ = run(h, {"do": "tap", "n": 2}, {"do": "tap", "n": 2})
    assert end["end"] == "human" and len(h.sent) == 1, (end, h.sent)


def test_a_number_that_is_not_there_touches_nothing():
    h = FakeHand(PAGE)
    run(h, {"do": "tap", "n": 99}, {"do": "tap"}, {"do": "tap", "n": 0})
    assert h.sent == [], h.sent


def test_it_gives_up_when_it_goes_round_in_circles():
    h = FakeHand(PAGE)
    end, _ = run(h, *[{"do": "tap", "n": 2}] * 50)
    assert end["end"] == "stuck" and len(h.sent) <= 4, (end, len(h.sent))


def test_steps_that_lead_nowhere_end_it():
    for trouble in ("other app", "changing"):
        h = FakeHand(PAGE, answer={"ok": False, "trouble": trouble})
        end, _ = run(h, *[{"do": "back", "text": str(i)} for i in range(30)])
        assert end["end"] == "stuck" and len(h.sent) <= 4, (trouble, end["end"], len(h.sent))


if __name__ == "__main__":
    failed = 0
    for name, test in list(globals().items()):
        if name.startswith("test_"):
            try:
                test()
                print("ok  ", name[5:].replace("_", " "))
            except Exception as e:
                failed += 1
                print("FAIL", name[5:].replace("_", " "), "-", type(e).__name__, str(e)[:300])
    sys.exit(1 if failed else 0)
