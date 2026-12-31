# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Tests of the farm's own checks, against the real scripts (run: python3 -m unittest e2e/test_scripts.py, or
# e2e/selftest.sh): the a11y scanner on dumps with planted defects, and logcheck.py on logcat with planted violations.
import os
import re
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import importlib

a11y = importlib.import_module("a11y-scan")
import logcheck
import ui_dump
from ui_dump import hand_xml, scrollable_bounds

PKG = "com.beko2210.ordo"


def dump(*nodes):
    return '<?xml version="1.0"?><hierarchy>' + "".join(nodes) + "</hierarchy>"


def node(bounds, text="", desc="", clickable="true", enabled="true", pkg=PKG, children=""):
    return (f'<node class="android.view.View" package="{pkg}" text="{text}" content-desc="{desc}" '
            f'clickable="{clickable}" enabled="{enabled}" bounds="{bounds}">{children}</node>')


SCREEN = node("[0,0][1080,2424]", text="screen", clickable="false")


def scan(xml, density=160):
    with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
        f.write(xml)
    try:
        return a11y.findings(f.name, density)
    finally:
        os.unlink(f.name)


class A11yScan(unittest.TestCase):
    def test_unlabelled_button_is_found(self):
        self.assertEqual(1, sum(l.startswith("unlabelled") for l in scan(dump(node("[0,0][100,100]")))))

    def test_small_target_is_found(self):
        self.assertTrue(any(l.startswith("small") for l in scan(dump(SCREEN, node("[100,100][140,140]", text="OK")))))

    def test_short_wide_target_is_found(self):
        self.assertTrue(any(l.startswith("small") for l in scan(dump(SCREEN, node("[100,100][400,140]", text="OK")))))

    def test_small_target_cut_off_at_the_screen_edge_is_not_found(self):
        self.assertEqual([], scan(dump(SCREEN, node("[1067,529][1080,728]", text="OK"), node("[0,2400][500,2424]", text="OK"))))

    def test_a_card_whose_text_is_below_the_screen_is_not_unlabelled(self):
        self.assertEqual([], scan(dump(SCREEN, node("[59,2385][1021,2424]"))))
        self.assertEqual(1, len(scan(dump(SCREEN, node("[59,2300][1021,2424]")))))

    def test_density_scales_the_target(self):
        self.assertEqual([], scan(dump(SCREEN, node("[100,100][196,196]", text="OK")), density=320))
        self.assertTrue(scan(dump(SCREEN, node("[100,100][170,170]", text="OK")), density=320))

    def test_clean_screen_is_quiet(self):
        child = node("[0,0][50,50]", text="Name", clickable="false")
        self.assertEqual([], scan(dump(node("[0,0][200,60]", children=child),
                                       node("[0,0][10,10]", enabled="false"),
                                       node("[0,0][10,10]", pkg="other.app"))))

    def test_script_fails_loudly_on_a_broken_dump(self):
        r = subprocess.run([sys.executable, os.path.join(HERE, "a11y-scan.py"), "/nonexistent", "160"],
                           capture_output=True)
        self.assertNotEqual(0, r.returncode)


STRICT = ("11-23 12:00:00.000  100  100 W StrictMode: StrictMode policy violation; ~duration=150 ms: "
          "android.os.strictmode.DiskReadViolation\n"
          "11-23 12:00:00.000  100  100 W StrictMode: \tat me.zhanghai.android.files.Foo.bar(Foo.kt:1)\n")


class LogCheck(unittest.TestCase):
    def test_violation_in_our_code_is_found(self):
        self.assertEqual(1, len(logcheck.findings(STRICT)))

    def test_violation_in_foreign_code_is_ignored(self):
        self.assertEqual([], logcheck.findings(STRICT.replace("me.zhanghai.android.files", "com.other")))

    def test_two_violations_count_twice(self):
        self.assertEqual(2, len(logcheck.findings(STRICT + STRICT)))

    def test_unfinished_heap_analysis_is_found(self):
        dump = "11-23 12:00:00.000 100 100 D LeakCanary: Dumping the heap because 1 retained object\n"
        self.assertEqual(1, len(logcheck.findings(dump)))
        self.assertTrue(logcheck.pending(dump))
        done = dump + "11-23 12:00:09.000 100 100 D LeakCanary: 0 APPLICATION LEAKS\n"
        self.assertEqual([], logcheck.findings(done))
        self.assertFalse(logcheck.pending(done))

    def test_violation_at_every_priority_is_found(self):
        for prio in "DIWE":
            self.assertEqual(1, len(logcheck.findings(STRICT.replace(" W StrictMode", f" {prio} StrictMode"))), prio)

    def test_filter_passes_debug_strictmode_and_run_fails(self):
        # StrictMode's penaltyLog writes at D; a fake logcat honours only the tag filters it is given.
        lib = os.path.join(HERE, "lib.sh")
        line = STRICT.splitlines()[0].replace(" W StrictMode", " D StrictMode")
        stack = STRICT.splitlines()[1].replace(" W StrictMode", " D StrictMode")
        script = (f'HERE={HERE}; a() {{ case "$*" in *StrictMode:D*) printf "%s\\n%s\\n" "$LINE" "$STACK";; esac; }}; '
                  f'eval "$(sed -n \'/^debug_findings()/,/^}}/p\' {lib})"; debug_findings')
        r = subprocess.run(["bash", "-c", script], capture_output=True, text=True,
                           env={**os.environ, "LINE": line, "STACK": stack})
        self.assertIn("DiskReadViolation", r.stdout)

    def test_unreadable_logcat_fails_the_run(self):
        lib = os.path.join(HERE, "lib.sh")
        script = (f'HERE={HERE}; a() {{ echo "adb: device offline"; return 1; }}; '
                  f'eval "$(sed -n \'/^debug_findings()/,/^}}/p\' {lib})"; debug_findings')
        r = subprocess.run(["bash", "-c", script], capture_output=True, text=True)
        self.assertEqual(1, r.returncode)
        self.assertIn("could not be read", r.stdout)

    def test_leak_is_found_zero_leaks_are_not(self):
        leak = "11-23 12:00:00.000 100 100 D LeakCanary: 1 APPLICATION LEAKS\n"
        self.assertEqual(1, len(logcheck.findings(leak)))
        self.assertEqual([], logcheck.findings(leak.replace("1 APPLICATION", "0 APPLICATION")))

    def test_empty_log_is_quiet(self):
        self.assertEqual([], logcheck.findings(""))

    def test_untagged_socket_is_info_only(self):
        text = "\n".join((
            "12-22 16:41:00.000  1  2 D StrictMode: StrictMode policy violation: " + logcheck.UNTAGGED + ": Untagged",
            "12-22 16:41:00.000  1  2 D StrictMode: \tat me.zhanghai.android.files.provider.ftp.client.Client.x(Client.kt:1)"))
        self.assertEqual([], logcheck.findings(text))
        self.assertEqual(1, len(logcheck.report(text)))

    def test_a_context_the_webview_itself_misuses_is_info_only(self):
        def text(caller):
            return "\n".join("12-22 16:41:00.000  1  2 D StrictMode: " + line for line in (
                "StrictMode policy violation: " + logcheck.CONTEXT + ": The API:ViewConfiguration needs a proper configuration.",
                "\tat android.os.StrictMode.assertConfigurationContext(StrictMode.java:2296)",
                "\tat android.view.ViewConfiguration.get(ViewConfiguration.java:526)", caller,
                "\tat me.zhanghai.android.files.viewer.text.TextEditorPage$Companion.create(TextEditorPage.kt:348)"))
        webview = text("\tat Ky0.<init>(chromium-TrichromeWebViewGoogle6432.apk-stable-541412334:8)")
        self.assertEqual([], logcheck.findings(webview))
        self.assertEqual(1, len(logcheck.report(webview)))
        self.assertEqual(1, len(logcheck.findings(text("\tat com.other.View.<init>(View.kt:3)"))))

    def test_short_disk_read_or_write_is_info_only(self):
        for kind in ("DiskRead", "DiskWrite"):
            short = STRICT.replace("~duration=150 ms", "~duration=99 ms").replace("DiskRead", kind)
            self.assertEqual([], logcheck.findings(short), kind)
            self.assertEqual(1, sum(f.startswith("INFO ") for f in logcheck.report(short)), kind)

    def test_android_7_and_8_name_a_disk_read_differently(self):
        old = STRICT.replace("os.strictmode.DiskReadViolation", "os.StrictMode$StrictModeDiskReadViolation: policy=1 violation=2")
        self.assertEqual(1, len(logcheck.findings(old)))
        self.assertEqual([], logcheck.findings(old.replace("~duration=150 ms", "~duration=99 ms")))

    def test_disk_read_from_100_ms_fails(self):
        self.assertEqual(1, len(logcheck.findings(STRICT.replace("~duration=150 ms", "~duration=100 ms"))))

    def test_only_the_start_on_an_emulator_may_read_for_long(self):
        for frame in logcheck.START:
            start = STRICT + "11-23 12:00:00.000  100  100 W StrictMode: \tat " + frame + "Foo.java:1)\n"
            self.assertEqual([], logcheck.findings(start, emulator=True), frame)
            self.assertEqual(1, len(logcheck.findings(start)), frame)
            other = start.replace("DiskRead", "UnbufferedIo")
            self.assertEqual(1, len(logcheck.findings(other, emulator=True)), frame)
        self.assertEqual(1, len(logcheck.findings(STRICT, emulator=True)))

    def test_other_violation_fails_however_short(self):
        other = STRICT.replace("~duration=150 ms", "~duration=1 ms").replace("DiskRead", "UnbufferedIo")
        self.assertEqual(1, len(logcheck.findings(other)))
        self.assertEqual(1, len(logcheck.findings(other.replace("; ~duration=1 ms:", ":"))))

    def test_finding_names_the_first_ordo_frame(self):
        self.assertIn("Foo.bar(Foo.kt:1)", logcheck.findings(STRICT)[0])


class UiDump(unittest.TestCase):
    def test_scrollable_bounds_uses_nested_container_around_anchor(self):
        xml = ('<hierarchy><node scrollable="true" bounds="[0,0][1000,700]">'
               '<node scrollable="true" bounds="[300,100][900,650]">'
               '<node resource-id="com.beko2210.ordo:id/choice_root" text="One" bounds="[320,120][880,180]"/>'
               '</node></node></hierarchy>')
        self.assertEqual((300, 100, 900, 650), ui_dump.scrollable_bounds(xml, "choice_root"))

    def test_scrollable_bounds_ignores_horizontal_strip(self):
        xml = ('<hierarchy><node scrollable="true" bounds="[0,0][1000,60]"/>'
               '<node scrollable="true" bounds="[0,80][1000,700]"/></hierarchy>')
        self.assertEqual((0, 80, 1000, 700), ui_dump.scrollable_bounds(xml))

    def test_scrollable_bounds_skips_horizontal_scroll_view(self):
        xml = ('<hierarchy><node class="androidx.core.widget.NestedScrollView" scrollable="true" '
               'bounds="[0,0][1000,2000]"><node class="android.widget.HorizontalScrollView" scrollable="true" '
               'bounds="[0,1500][1000,1626]"/></node></hierarchy>')
        self.assertEqual((0, 0, 1000, 2000), ui_dump.scrollable_bounds(xml))

    def test_sideways_scroller_is_the_smallest_one_around_the_point(self):
        xml = ('<hierarchy><node class="android.widget.HorizontalScrollView" scrollable="true" bounds="[0,0][1000,700]">'
               '<node class="android.widget.HorizontalScrollView" scrollable="true" bounds="[100,100][500,160]"/>'
               '</node></hierarchy>')
        self.assertEqual((100, 100, 500, 160), ui_dump.sideways_scroller_around(xml, 300, 130))
        self.assertEqual((0, 0, 1000, 700), ui_dump.sideways_scroller_around(xml, 800, 600))
        self.assertIsNone(ui_dump.sideways_scroller_around(xml, 1200, 600))

    def test_scrollable_bounds_skips_slider(self):
        xml = ('<hierarchy><node class="androidx.core.widget.NestedScrollView" scrollable="true" '
               'bounds="[0,0][1000,2000]"><node class="android.widget.SeekBar" scrollable="true" '
               'bounds="[100,500][226,626]"/></node></hierarchy>')
        self.assertEqual((0, 0, 1000, 2000), ui_dump.scrollable_bounds(xml))

    def test_a_screen_from_phone_hand_reads_like_one_from_uiautomator(self):
        def item(depth, box, text="", desc="", id="", type="View", **more):
            return {"depth": depth, "box": box, "text": text, "desc": desc, "id": id, "type": type, "is": ["enabled"], **more}
        xml = hand_xml([
            item(0, [0, 0, 400, 800]),
            {**item(1, [0, 100, 400, 700], type="RecyclerView"), "is": ["scrollable"]},
            item(2, [0, 100, 400, 200], text='a "b" <c> & d\ne'),
            item(1, [0, 700, 400, 800], id="edit", type="EditText", hint="Name"),
        ])
        root = ET.fromstring(xml)
        self.assertEqual([1, 2], [len(root), len(root[0])])
        self.assertEqual('a "b" <c> & d\ne', root[0][0][0].get("text"))
        self.assertEqual("Name", root[0][1].get("text"))
        self.assertEqual((0, 100, 400, 700), scrollable_bounds(xml, 'a "b" <c> & d\ne'))
        self.assertEqual(4, len(re.findall(r"<node [^>]*>", xml)))

    def test_scrollable_bounds_requires_anchor_in_container(self):
        xml = ('<hierarchy><node scrollable="true" bounds="[0,0][1000,700]">'
               '<node text="Other" bounds="[0,0][20,20]"/></node></hierarchy>')
        self.assertIsNone(ui_dump.scrollable_bounds(xml, "choice_root"))


class UiFind(unittest.TestCase):
    def has(self, target):
        with tempfile.TemporaryDirectory() as home:
            cache = os.path.join(home, ".cache", "ordo-e2e")
            os.makedirs(cache)
            with open(os.path.join(cache, "SER.xml"), "w") as f:
                f.write('<hierarchy><node index="0" text="" resource-id="x:id/row" class="v" package="p" '
                        'content-desc="1.0.4 · 58,21 MB&#10;com.example.app" checkable="false" '
                        'bounds="[0,0][100,100]"/></hierarchy>')
            env = dict(os.environ, HOME=home)
            return subprocess.run([sys.executable, os.path.join(HERE, "ui.py"), "SER", "has", target],
                                  env=env, capture_output=True).returncode == 0

    def test_one_line_of_a_multiline_description_matches(self):
        self.assertTrue(self.has("com.example.app"))

    def test_partial_line_does_not_match(self):
        self.assertFalse(self.has("com.example"))


    def screen(self, xml, *command):
        """ui.py on a device whose screen is [xml]."""
        with tempfile.TemporaryDirectory() as home:
            with open(os.path.join(home, "screen.xml"), "w") as f:
                f.write(xml)
            adb = os.path.join(home, "adb")
            with open(adb, "w") as f:
                f.write('#!/bin/sh\ncat "$(dirname "$0")/screen.xml"\n')
            os.chmod(adb, 0o755)
            return subprocess.run([sys.executable, os.path.join(HERE, "ui.py"), "SER", *command],
                                  env=dict(os.environ, HOME=home, ADB=adb, E2E_HAND=""), capture_output=True, text=True)

    def test_a_text_with_an_angle_bracket_does_not_end_its_node(self):
        # As uiautomator writes a WebView: "<" and quotes escaped, ">" not (Ordo Text, Tab S9 Ultra, 29.12.2026).
        def one(text, desc="", **state):
            flags = {"checkable": "false", "checked": "false", "enabled": "true", **state}
            return (f'<node index="0" text="{text}" resource-id="" class="v" package="p" content-desc="{desc}" ' +
                    " ".join(f'{k}="{v}"' for k, v in flags.items()) + ' bounds="[0,0][100,100]"/>')
        body = (one("&lt;h1>big&lt;/h1>\n&quot;x&quot; > 1") + one("", "Undo", enabled="false") + one("a > b", "Redo") +
                one("Wrap > lines") + one("", checkable="true", checked="true"))
        for name, xml in (("well-formed", f"<hierarchy>{body}</hierarchy>"), ("broken", f"<hierarchy>{body}<b></hierarchy>")):
            with self.subTest(name):
                for command, code in ((("disabled", "Undo"), 0), (("disabled", "Redo"), 1), (("disabled", "a > b"), 1),
                                      (("checked", "Wrap > lines"), 0)):
                    result = self.screen(xml, *command)
                    self.assertEqual((code, ""), (result.returncode, result.stderr), command)


class KeyboardWindow(unittest.TestCase):
    def test_a_surface_left_over_is_no_keyboard(self):
        def hidden(*flags):
            script = ('eval "$(sed -n "/^ime_window_hidden()/,/^}/p" "$1/lib.sh")"; a() { printf "%s\\n" "  Window #1 Window{1 u0 InputMethod}:" "$FLAGS" '
                      '"  Window #2 Window{2 u0 app}:" "isVisible=true mHasSurface=true"; }; ime_window_hidden')
            return subprocess.run(["bash", "-c", script, "bash", HERE], capture_output=True,
                                  env=dict(os.environ, ADB="true", FLAGS="\n".join(flags))).returncode == 0
        self.assertTrue(hidden("mHasSurface=true", "isOnScreen=true", "isVisible=false"))
        self.assertFalse(hidden("mHasSurface=true", "isVisible=true"))
        self.assertTrue(hidden("mHasSurface=false"))
        self.assertFalse(hidden("mHasSurface=true"))
        self.assertFalse(hidden("nothing"))


class CrashFilter(unittest.TestCase):
    def test_only_ordo_crash_is_reported(self):
        lib = os.path.join(HERE, "lib.sh")
        foreign = "E AndroidRuntime: FATAL EXCEPTION: main\nE AndroidRuntime: Process: com.other, PID: 1\nforeign\n"
        ordo = f"E AndroidRuntime: FATAL EXCEPTION: main\nE AndroidRuntime: Process: {PKG}, PID: 2\nordo stack\n"
        script = (f'PKG={PKG}; a() {{ printf "%s" "$LOG"; }}; '
                  f'eval "$(sed -n \'/^crash_report()/,/^}}/p\' {lib})"; crash_report')
        result = subprocess.run(["bash", "-c", script], capture_output=True, text=True,
                                env={**os.environ, "LOG": foreign + ordo})
        self.assertEqual(0, result.returncode)
        self.assertNotIn("foreign", result.stdout)
        self.assertIn("ordo stack", result.stdout)


class BuildAndSurroundChecks(unittest.TestCase):
    def test_debuggable_package_flag_with_pipefail(self):
        from pathlib import Path
        helper = next(line for line in Path(HERE, "lib.sh").read_text().splitlines()
                      if line.startswith("is_debuggable()"))
        for flags, expected in [("SYSTEM DEBUGGABLE HAS_CODE", 0), ("HAS_CODE", 1),
                                ("PROFILEABLE_BY_SHELL HAS_CODE", 1)]:
            # Enough output after the match to catch grep -q closing dumpsys's pipe under pipefail.
            output = "pkgFlags=[ " + flags + " ]\n" + "other package information\n" * 10000
            result = subprocess.run(["bash", "-c", "set -o pipefail; PKG=test; a() { cat; }; " +
                                     helper + "; is_debuggable"], input=output, capture_output=True, text=True)
            self.assertEqual(expected, result.returncode, flags)

    def test_surround_texts_match_resources_and_the_effect_state(self):
        import re
        from pathlib import Path
        import xml.etree.ElementTree as ET
        script = Path(HERE, "video-sound.sh").read_text()
        helper = re.search(r"^surround_note\(\) \{.*?^\}", script, re.M | re.S).group()
        prefix = 'part() { printf "%s\n" "$NOTE" | grep -E -- "$1" >/dev/null; }; '
        for locale in ["values", "values-de"]:
            resources = {}
            for file in ["video_sound_strings.xml", "headphones_strings.xml"]:
                resources.update({item.attrib["name"]: item.text for item in
                                  ET.parse(Path(HERE).parent / "app/src/main/res" / locale / file).getroot()})
            for key in ["video_sound_surround_format", "video_sound_spatial_held_back_format",
                        "video_sound_spatial_format", "headphones_virtual_surround_format"]:
                value = resources[key].replace("%1$s", "5.1").replace("\\'", "'")
                for state in ["saved", "effects"]:
                    expected = 1 if state == "effects" and key == "video_sound_spatial_format" else 0
                    for note, code in [(value + "|surroundNote|", expected),
                                       (value + " extra|surroundNote|", 1),
                                       (value + "|wrongNote|", 1),
                                       (value.replace("5.1", "7.1") + "|surroundNote|", 1)]:
                        result = subprocess.run(["bash", "-c", prefix + helper + "; surround_note " + state],
                                                env={**os.environ, "NOTE": note}, capture_output=True, text=True)
                        self.assertEqual(code, result.returncode, (locale, key, state, note))

    def test_sound_switches_set_instead_of_toggle_saved_state(self):
        import re
        from pathlib import Path
        helper = re.search(r"^switch_set\(\) \{.*?^\}", Path(HERE, "video-sound.sh").read_text(), re.M | re.S).group()
        stubs = ('sheet_to() { return 0; }; sleep() { :; }; '
                 'ui() { case "$1" in checked) [ "$CHECKED" = 1 ];; tap) echo tap >&2;; esac; }; ')
        for checked in ["0", "1"]:
            for wanted in ["0", "1"]:
                result = subprocess.run(["bash", "-c", stubs + helper + '; switch_set label ' + wanted],
                                        env={**os.environ, "CHECKED": checked}, capture_output=True, text=True)
                self.assertEqual(0, result.returncode)
                self.assertEqual("tap\n" if checked != wanted else "", result.stderr)

    def test_isolation_skips_before_creating_files_on_beta(self):
        from pathlib import Path
        script = Path(HERE, "video-dialog-isolate.sh").read_text()
        gate = script.split('lib.sh" "$@"\n', 1)[1].split("\nDIR=", 1)[0]
        result = subprocess.run(["bash", "-c", "is_debuggable() { return 1; }; " + gate +
                                 '\necho "FAIL reached file creation"'], capture_output=True, text=True)
        self.assertEqual(0, result.returncode)
        self.assertEqual("SKIP: needs a debug build\n", result.stdout)


class PdfViewerChecks(unittest.TestCase):
    def helpers(self):
        from pathlib import Path
        script = Path(HERE, "pdf-viewer.sh").read_text()
        return script[script.index("white_share()"):script.index('\na shell am start -W')]

    def paper_check(self, colors, candidate, mode, size=(1200, 1920)):
        from PIL import Image, ImageDraw
        light, dark = colors
        with tempfile.TemporaryDirectory() as directory:
            for name, paper, ink in [("light", light, dark), ("dark", dark, light),
                                     ("blank", dark, dark), ("blank_white", light, light),
                                     ("gray", (95, 99, 104), (95, 99, 104))]:
                screen = Image.new("RGB", size, (95, 99, 104))
                scale = min(size[0] / 595, (size[1] - 200) / 842)
                left = (size[0] - 595 * scale) / 2
                top = 120
                draw = ImageDraw.Draw(screen)
                draw.rectangle((left, top, left + 595 * scale, top + 842 * scale), fill=paper)
                draw.rectangle((left + 60 * scale, top + 60 * scale,
                                left + 535 * scale, top + 200 * scale), fill=ink)
                screen.save(os.path.join(directory, name + ".png"))
            script = ('set -euo pipefail\n'
                      'screenshot() { cp "$SHOT" "$1"; }\n' + self.helpers() +
                      '\nSHOT="$tmp/light.png"; white_share\n'
                      'SHOT="$tmp/$CANDIDATE.png"; paper "$MODE"\n')
            return subprocess.run(["bash", "-c", script], capture_output=True, text=True,
                                  env={**os.environ, "tmp": directory, "CANDIDATE": candidate, "MODE": mode})

    def test_paper_and_print_swap_even_with_the_a8_screenshot_tint(self):
        for colors in [((255, 255, 255), (0, 0, 0)), ((255, 243, 219), (36, 24, 0))]:
            for size in [(1200, 1920), (1920, 1080)]:
                for candidate, mode in [("dark", "dark"), ("light", "white")]:
                    result = self.paper_check(colors, candidate, mode, size)
                    self.assertEqual(0, result.returncode, (size, result.stderr))

    def test_unchanged_paper_or_an_empty_pager_never_passes_for_inversion(self):
        for colors in [((255, 255, 255), (0, 0, 0)), ((255, 243, 219), (36, 24, 0))]:
            for candidate in ["light", "blank", "gray"]:
                result = self.paper_check(colors, candidate, "dark")
                self.assertEqual(1, result.returncode, (candidate, result.stderr))

    def test_turning_dark_off_requires_the_print_as_well_as_the_paper(self):
        for candidate in ["dark", "blank_white"]:
            result = self.paper_check(((255, 243, 219), (36, 24, 0)), candidate, "white")
            self.assertEqual(1, result.returncode, (candidate, result.stderr))

    def test_swipe_waits_for_paper_then_the_target_page_and_its_render(self):
        script = (self.helpers() + '\nW=1200; H=1920\n'
                  'a() { echo "gesture $*"; }\n'
                  'ui() { echo "state $*"; }\n'
                  'drawn() { echo paper; }\n'
                  'eventually() { shift; "$@"; }\n'
                  'sleep() { echo "unexpected sleep"; }\n'
                  'swipe_page 8 2 2\n')
        result = subprocess.run(["bash", "-c", script], capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["paper", "gesture shell input swipe 960 960 240 960 300",
                          "state wait Seite 2 von 3|Page 2 of 3 12", "paper"], result.stdout.splitlines())

    def test_a_missing_target_page_is_a_failure_without_another_swipe(self):
        from pathlib import Path
        source = Path(HERE, "pdf-viewer.sh").read_text()
        start = source.index('\n', source.index('check "it says page 1 of 3"'))
        flow = source[start:source.index('\nui tap "Seite 1 von 3')]
        lib = Path(HERE, "lib.sh").read_text()
        check = re.search(r"^check_or_abort\(\) \{.*?^\}", lib, re.M | re.S).group()
        ordinary_check = re.search(r"^check\(\).*", lib, re.M).group()
        script = (self.helpers() + '\n' + check + '\n' + ordinary_check + '\nW=1200; H=1920\n'
                  'a() { echo gesture; }\n'
                  'ui() { return 1; }\n'
                  'white_share() { return 0; }; drawn() { return 0; }\n'
                  'eventually() { shift; "$@"; }\n'
                  'pass() { :; }; fail() { echo "FAIL $*"; }; finish() { exit 1; }\n'
                  'sleep() { :; }\n'
                  + flow)
        result = subprocess.run(["bash", "-c", script], capture_output=True, text=True)
        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("FAIL a swipe to the left shows page 2", result.stdout)
        self.assertNotIn("and page 3", result.stdout)


# a() runs adb with < /dev/null, so anything piped or redirected into "a ..." never reaches the device (#266).
STDIN_INTO_A = re.compile(r"(?:^\s*|[;&|{]\s*|\$\(\s*)a\s[^|;&]*<(?!\s*/dev/null)|(?<!\|)\|\s*a\s")


def stdin_into_a(script):
    """Lines of a script that feed input into a(); quoted text and comments are not looked at."""
    hits = []
    for number, line in enumerate(script.splitlines(), 1):
        code = re.sub(r"'[^']*'|\"(?:[^\"\\\\]|\\\\.)*\"", "", line)
        if not code.lstrip().startswith("#") and STDIN_INTO_A.search(code):
            hits.append(number)
    return hits


class NoStdinIntoAdb(unittest.TestCase):
    def test_every_script_is_free_of_input_into_a(self):
        from pathlib import Path
        found = [f"{p.name}:{n}" for p in sorted(Path(HERE).glob("*.sh")) for n in stdin_into_a(p.read_text())]
        self.assertEqual([], found)

    def test_the_forms_that_lost_data_are_found(self):
        for line in ['a shell "run-as $PKG sh -c \'cat > $P\'" < "$tmp/p.xml"',
                     'python3 - <<\'PY\' | a shell "cat > $DIR/x.wav"',
                     'cat f | a shell "cat > x"', '    a shell "cat > x" < f', 'a shell cat <<< "x"', '[ -s f ] && a shell "cat > x" < f']:
            self.assertEqual([1], stdin_into_a(line), line)

    def test_harmless_forms_are_not_found(self):
        for line in ['a shell "wc -c < $f" | tr -d "\\r"', 'x=$(a shell cat f) < /dev/null', 'read -r W H < <(screen_size)',
                     'a() { "$ADB" -s "$S" "$@" < /dev/null; }', 'a exec-out screencap -p > "$1"', '# a shell x < y',
                     'a shell dumpsys | grep -q x', 'read -r l t r b <<<"$x"; a shell input tap 1 2']:
            self.assertEqual([], stdin_into_a(line), line)


def run_sh_lists(text):
    """The three lists of run.sh: (default, write, not_in_runner), each a list of names."""
    import re
    text = "\n".join(re.sub(r"(^|\s)#.*", "", line) for line in text.replace("\\\n", " ").split("\n"))
    default = re.findall(r'^tests="([^"]*)"', text, re.M)
    write = re.findall(r'^\[ "\$write" = 1 \] && tests="\$tests ([^"]*)"', text, re.M)
    skipped = re.findall(r'^not_in_runner="([^"]*)"', text, re.M)
    return [" ".join(found).split() for found in (default, write, skipped)]


def suites_of(directory):
    return {
        f[:-3] for f in os.listdir(directory)
        if f.endswith(".sh") and os.path.isfile(os.path.join(directory, f)) and os.access(os.path.join(directory, f), os.X_OK)
    } - {"lib", "preflight", "selftest", "run", "farm"}


class PdfGuardFixtures(unittest.TestCase):
    def test_exact_stream_sizes_without_a_device(self):
        from pathlib import Path
        import zlib
        source = (Path(HERE) / "pdf-guard.sh").read_text()
        # Extract only the generator. Never run the device part of this script.
        generator = source[source.index("def fixture"):source.index("if len(sys.argv)")]
        env = {"zlib": zlib}
        exec(generator, env)
        for stage in (0, 64, 256):
            pdf = env["fixture"](stage)
            start = int(pdf.split(b"startxref\n")[1].splitlines()[0])
            self.assertTrue(pdf[start:].startswith(b"xref"))
            stream = pdf.split(b"\nstream\n")[1].split(b"\nendstream")[0]
            decoder = zlib.decompressobj()
            size = 0
            while stream:
                size += len(decoder.decompress(stream, 65536))
                stream = decoder.unconsumed_tail
                self.assertLessEqual(size, 256 << 20)
            self.assertTrue(decoder.eof)
            if stage:
                self.assertEqual(stage << 20, size)
            else:
                self.assertLess(size, 1024)

    def run_probe(self, stage, success=True, failure="PdfStopped", omit=False, recovery=True,
                  peak=277092, vm_peak=7571300, recovery_peak=310000, base="431", restart=True, app_growth=0,
                  vm=7571300, before=None):
        import contextlib
        import io
        from pathlib import Path
        from unittest.mock import Mock
        from collections import namedtuple
        source = (Path(HERE) / "pdf-guard.sh").read_text()
        # Only the parser and synthetic device responses. No adb subprocess.
        def shell(query):
            if "wc -c" in query:
                return "1"
            if "pidof" in query:
                return "431"
            if "ps -A" in query:
                return "USER PID OTHER\nmain 431 xx"
            if "uptime" in query:
                return "20.00 30.00"
            return ""

        env = dict(shell=shell, fixture=lambda stage: b"x", time=Mock(), pkg="test", run=1, files=[],
                   re=re, sys=sys, os=os, namedtuple=namedtuple)
        env["time"].monotonic.return_value = 0
        exec(source[source.index("def check("):source.index('check("DEBUGGABLE"')], env)

        def row(phase, pid, t=50, rss=152904, vm=7377168, hwm=None, vmax=None):
            return (f"{phase} pid={pid} t={t} VmSize={vm} VmPeak={vmax or vm} "
                    f"VmRSS={rss} VmHWM={hwm or rss}\n")

        log = row(f"appStart-1-{stage}", 431)
        if not omit:
            log += row("start", 432, vmax=before) + row("openBegin", 432, vmax=before) + row("sizeEnd", 432, rss=165436, vmax=before)
            log += row("drawBegin", 432, vmax=before) + row("draw", 432, rss=277092, vm=vm, hwm=peak, vmax=vm_peak)
        if not success:
            log += f"failure={failure}\n"
        log += row("appAfter", 431, t=1200, rss=152904 + app_growth)
        child = 433 if restart else 432
        if restart:
            log += row("start", child)
        log += row("openBegin", child) + row("drawEnd", child, hwm=recovery_peak) + row("appEnd", 431)
        log += f"done-1-{stage} first={str(success).lower()} recovered={str(recovery).lower()} t=9400"
        env["device"] = lambda command, *args, **kwargs: log if command == "logcat" else "device"
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(("431", 0), env["probe"](stage, base, 0))
            env["print_summary"]()
        return output.getvalue().splitlines()[-1].split()

    def test_first_a4_measurements_exclude_recovery(self):
        self.assertEqual(["A4", "152904", "277092", "124188", "1150", "gezeichnet"],
                         self.run_probe(0, restart=False))
        with self.assertRaisesRegex(SystemExit, "first input"):
            self.run_probe(0, omit=True)
        with self.assertRaisesRegex(SystemExit, "normal page failed"):
            self.run_probe(0, success=False)

    def test_both_64_outcomes_but_only_a_confirmed_stop_for_256(self):
        self.assertEqual("gezeichnet", self.run_probe(64, restart=False)[-1])
        for stage in (64, 256):
            self.assertEqual("gestoppt", self.run_probe(stage, success=False)[-1])
            with self.assertRaisesRegex(SystemExit, "confirmed service stop"):
                self.run_probe(stage, success=False, failure="PdfInvalid")
            with self.assertRaisesRegex(SystemExit, "confirmed service stop"):
                self.run_probe(stage, success=False, restart=False)
        with self.assertRaisesRegex(SystemExit, "must stop"):
            self.run_probe(256)

    def test_address_space_from_before_the_baseline_is_no_growth(self):
        # Galaxy A15 and S21, 2026-12-30: VmPeak stood 390 and 683 MiB above VmSize all the time.
        fork = 7377168 + 399116
        self.assertEqual("gezeichnet", self.run_probe(0, before=fork, vm_peak=fork, restart=False)[-1])
        for args in (dict(vm_peak=fork + 1), dict(vm_peak=fork, vm=7377168 + 344 * 1024 + 1)):
            with self.assertRaisesRegex(SystemExit, "address growth"):
                self.run_probe(0, before=fork, restart=False, **args)

    def test_growth_ceilings_pid_and_recovery_are_mandatory(self):
        for success in (True, False):
            for args, reason in [
                (dict(peak=152904 + 280 * 1024 + 1), "RSS growth"),
                (dict(vm_peak=7377168 + 344 * 1024 + 1), "address growth"),
                (dict(recovery_peak=152904 + 280 * 1024 + 1), "RSS growth"),
                (dict(base="430"), "app restarted"),
                (dict(app_growth=16 * 1024 + 1), "app RSS grew"),
                (dict(recovery=False), "good file"),
            ]:
                with self.assertRaisesRegex(SystemExit, reason):
                    self.run_probe(64, success=success, **args)


class RunnerLists(unittest.TestCase):
    def test_every_suite_is_in_one_list_of_run_sh(self):
        lists = run_sh_lists(open(os.path.join(HERE, "run.sh")).read())
        listed = [name for names in lists for name in names]
        suites = suites_of(HERE)
        self.assertEqual([], sorted(suites - set(listed)), "suite in none of the lists of run.sh")
        self.assertEqual([], sorted(set(listed) - suites), "run.sh lists a suite that does not exist")
        self.assertEqual([], sorted({n for n in listed if listed.count(n) > 1}), "suite in more than one list")

    def test_reader_handles_comments_continuations_and_several_statements(self):
        text = (
            '# tests="$tests commented"\n'
            'tests="a b"  # trailing\n'
            '[ "$write" = 1 ] && tests="$tests c \\\n d"\n'
            '[ "$write" = 1 ] && tests="$tests e"\n'
            'not_in_runner="f"\n'
        )
        self.assertEqual([["a", "b"], ["c", "d", "e"], ["f"]], run_sh_lists(text))

    def test_only_executable_regular_sh_files_are_suites(self):
        with tempfile.TemporaryDirectory() as d:
            for name, mode in (("a.sh", 0o755), ("helper.sh", 0o644), ("lib.sh", 0o755)):
                with open(os.path.join(d, name), "w") as out:
                    out.write("#!/bin/bash\n")
                os.chmod(os.path.join(d, name), mode)
            os.mkdir(os.path.join(d, "dir.sh"))
            self.assertEqual({"a"}, suites_of(d))


if __name__ == "__main__":
    unittest.main()
