#!/usr/bin/env python3
# Copyright (c) 2026 Belkis Aslani
# SPDX-License-Identifier: Apache-2.0
"""trouble.py SERIAL [WORD]: what goes wrong on a real phone, on an emulator. Build tests/app first. WORD (a regular expression) picks steps by name.

Every step starts the misbehaving app anew. No touch may land anywhere but on the thing that was meant.
"""
import atexit
import json
import os
import re
import socket
import struct
import sys
import threading
import time
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, ".."))
import hand

SERIAL, WORD = sys.argv[1], (sys.argv[2:] or [""])[0]
APP = "io.github.beko2210.phonehand.trouble"
failed = 0


def shell(*args):
    return hand.adb(SERIAL, "shell", *args, check=False)


# the package that asks for permissions; its name differs between phones
DIALOG = shell("pm", "resolve-activity", "--brief", "-a", "android.content.pm.action.REQUEST_PERMISSIONS").strip().splitlines()[-1].split("/")[0]


def fresh():
    shell("am", "force-stop", APP)
    # with an old permission dialog left in the task Android would not ask again
    shell("am", "start", "-W", "-n", APP + "/.Trouble", "--activity-clear-task")
    h.see("Top")


def step(name, action):
    global failed, h
    if not re.search(WORD, name):
        return
    start = time.time()
    try:
        fresh()
        start = time.time()
        action()
        good, why = True, ""
    except Exception as e:
        good, why = False, f"  {type(e).__name__}: {e}"
        if getattr(e, "trouble", None) == "human":
            # somebody has the phone in the hand: starting the app again and again would take it away from them
            sys.exit(f"STOP  {name}: a person touched the phone")
        try:
            why += f"\n     on the screen: {h.do('top')} {[n['text'] or n['type'] for n in h.tree(settle=False)]}"
        except Exception as gone:
            why += f"\n     nothing to be read: {gone}"
        hand.start(SERIAL, APP, DIALOG)
        h = hand.Hand(SERIAL)
    failed += not good
    print(f"{'PASS' if good else 'FAIL'} {(time.time() - start) * 1000:5.0f} ms  {name}{why}", flush=True)


def fails(kind, trouble, action):
    try:
        action()
    except kind as e:
        assert getattr(e, "trouble", None) == trouble, f"reported {getattr(e, 'trouble', None)!r}, not {trouble!r}: {e}"
        return
    raise AssertionError(f"nothing reported, expected {trouble!r}")


def loading(button):
    h.tap(button)
    texts = [n["text"] for n in h.tree(settle=False)]
    assert "Loaded" in texts, f"said to be at rest while loading: {texts}"


def loading_for_ever():
    h.tap("Load for ever", patience=1000)
    answer = h.do("settle", patience=1000)
    assert not answer["quiet"] and answer.get("loading"), answer


def crash():
    answer = h.do("tap", target="Crash")
    assert answer.get("trouble") == "crash", answer
    fails(hand.Refused, "crash", lambda: h.swipe(500, 1500, 500, 1000))


def hang():
    h.do("tap", target="Hang", patience=1000)
    start = time.time()
    fails(hand.Missing, "not responding", lambda: h.tap("Top", timeout=2000))
    assert time.time() - start < 5, f"took {time.time() - start:.1f} s to say so"


def permission():
    h.tap("Ask")
    time.sleep(1)
    read = {n["package"] for n in h.tree(system=True)}
    assert read <= {APP}, f"read other apps: {read}"
    h.see(id="permission_message", also=DIALOG)
    fails(hand.Refused, "permission", lambda: h.swipe(500, 1500, 500, 1000))
    fails(hand.Refused, "permission", lambda: h.tap("Top", timeout=500))


def unnamed():
    """A system screen that was not named at the start stays unread, whatever a single command says."""
    global h
    hand.start(SERIAL, APP)
    h = hand.Hand(SERIAL)
    try:
        h.tap("Ask")
        time.sleep(1)
        assert not h.do("find", id="permission_message", also=DIALOG, timeout=1000)["ok"], "read the dialog"
        fails(hand.Refused, "permission", lambda: h.swipe(500, 1500, 500, 1000, also=DIALOG))
    finally:
        hand.start(SERIAL, APP, DIALOG)
        h = hand.Hand(SERIAL)


def no_brake():
    """When nobody could stop the hand any more, it stops by itself."""
    global h
    shell("pkill", "-f", "'^getevent -qq$'")
    time.sleep(0.5)
    try:
        fails(hand.Refused, "no brake", lambda: h.tap("Top"))
        fails(hand.Refused, "no brake", lambda: h.type("x", target="Write here"))
        fails(hand.Refused, "no brake", lambda: h.key("HOME"))
    finally:
        hand.start(SERIAL, APP, DIALOG)
        h = hand.Hand(SERIAL)


def key_by_key():
    assert h.must("type", target="Write here", text="abc 123", keys=True)["text"] == "abc 123"


def other_app_speaks():
    with open(hand.state_file(SERIAL)) as f:
        state = json.load(f)
    shell("am", "start", "-n", APP + "/.Trouble", "--es", "socket", state["name"], "--es", "token", state["token"])
    assert "shut out" in h.see(part="stranger: ")["text"], "another app was answered"


def counts():
    return [int(w) for w in h.see(part=" of ")["text"].replace("top ", "").split(" of ")]


def covered(trouble):
    """Something comes down over the button: every tap said to be done reached the button, the first other one is refused."""
    top = counts()[0]
    end, seen, tapped = time.time() + 15, False, 0
    while time.time() < end and not seen:
        try:
            h.tap("Top", settle=False)
            tapped += 1
        except hand.Refused as e:
            assert e.trouble == trouble, f"reported {e.trouble!r}: {e}"
            seen = True
    assert seen, "never refused"
    h.do("settle")
    assert counts()[0] == top + tapped, f"a touch went astray: {tapped} taps, {top} -> {counts()[0]}"


def notification():
    shell("pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    h.tap("Notify", settle=False)
    covered("notification")


def call():
    hand.adb(SERIAL, "emu", "gsm", "call", "5550100")
    try:
        covered("call")
    finally:
        hand.adb(SERIAL, "emu", "gsm", "cancel", "5550100")
        time.sleep(1)


def rotation():
    before = {k: shell("settings", "get", "system", k).strip() for k in ("accelerometer_rotation", "user_rotation")}
    shell("settings", "put", "system", "accelerometer_rotation", "0")
    try:
        for turn in (1, 0, 1, 0):
            top = counts()[0]
            shell("settings", "put", "system", "user_rotation", str(turn))
            try:
                h.tap("Top")
            except hand.Missing as e:
                assert e.trouble == "changing", e
                print(f"     said to be unsure, pressed {counts()[0] - top} times")
                if counts()[0] == top:
                    h.tap("Top")
            h.do("settle")
            assert counts()[0] == top + 1, f"pressed {counts()[0] - top} times"
    finally:
        for k, v in reversed(before.items()):
            shell("settings", *(["delete", "system", k] if v == "null" else ["put", "system", k, v]))


def outside():
    fails(hand.Refused, "off the screen", lambda: h.swipe(5000, 5000, 5000, 4000))


def dropped():
    """The connection breaks as when Wi-Fi goes away: said at once, not repeated, and the next command works again."""
    hand.adb(SERIAL, "reconnect")
    try:
        h.do("top")
    except EOFError as e:
        assert type(e).__name__ == "Lost", f"{type(e).__name__}: {e}"
    else:
        raise AssertionError("the broken connection was not reported")
    hand.adb(SERIAL, "wait-for-device")
    assert h.top() == APP


def silent_stranger():
    """Another connection that never names the secret must not block the hand."""
    global h
    with open(hand.state_file(SERIAL)) as f:
        port = json.load(f)["port"]
    h.stream.close()
    h.socket.close()
    with socket.create_connection(("127.0.0.1", port)):
        time.sleep(0.3)
        h = hand.Hand(SERIAL)
        h.socket.settimeout(3)
        assert h.top() == APP


def finger(x=500, y=2100):
    """A real finger on the emulated glass, where the app has no button."""
    for down in "1", "0":
        hand.adb(SERIAL, "emu", "event", "mouse", str(x), str(y), "0", down)


def brake():
    assert h.do("top").get("brake"), "the brake does not work here"
    top = counts()[0]
    finger()
    fails(hand.Refused, "human", lambda: h.tap("Top"))
    fails(hand.Refused, "human", h.back)
    assert counts()[0] == top, "touched although a person was at it"
    h.do("resume")
    h.tap("Top")
    assert counts()[0] == top + 1


def brake_at_once():
    threading.Timer(1, finger).start()
    start = time.time()
    fails(hand.Refused, "human", lambda: h.swipe(500, 1900, 500, 1500, hold=8000))
    assert time.time() - start < 2.5, f"went on for {time.time() - start - 1:.1f} s"
    h.do("resume")


def other_app():
    h.key("HOME")
    start = time.time()
    fails(hand.Refused, "other app", lambda: h.tap("Top"))
    assert time.time() - start < 2.5, f"took {time.time() - start:.1f} s to say so"


def sliding():
    """At rest means that the places are right, also while the app is still sliding in."""
    for _ in range(12):
        h.key("HOME")
        shell("am", "force-stop", APP)
        shell("am", "start", "-n", APP + "/.Trouble")
        h.see("Top")
        early = h.tree()[0]["box"]
        time.sleep(1)
        assert early == h.tree()[0]["box"], f"said {early} at rest, is {h.tree()[0]['box']}"


def writing():
    text = "Eine Katze im Weltraum, größer als 3 Häuser 🚀"
    h.tap(type="EditText")
    assert h.do("type", text=text).get("text") == text
    h.see(text)


def right_field():
    """The words go into the field that was named, whichever has the focus."""
    h.tap(type="EditText", index=1)
    h.type("meant for the first", type="EditText", index=0)
    # on a small screen the keyboard may hide the second one
    fields = [n["text"] for n in h.tree() if n["type"] == "EditText"]
    assert fields in (["meant for the first", ""], ["meant for the first"]), fields
    fails(hand.Missing, None, lambda: h.type("nowhere", target="No Such Field", timeout=500))
    fields = [n["text"] for n in h.tree() if n["type"] == "EditText"]
    assert fields in (["meant for the first", ""], ["meant for the first"]), fields


def hint():
    """The grey hint of an empty field is not text somebody wrote."""
    fields = [n for n in h.tree() if n["type"] == "EditText"]
    assert [(n["text"], n.get("hint")) for n in fields] == [("", "Write here"), ("", "Not here")], fields
    h.type("a draft", target="Not here")
    assert [n["text"] for n in h.tree() if n["type"] == "EditText"] == ["", "a draft"]


def place():
    """A place seen in the picture, for what an app does not name."""
    top = counts()[0]
    x1, y1, x2, y2 = h.see("Top")["box"]
    h.tap(x=(x1 + x2) // 2, y=(y1 + y2) // 2)
    assert counts()[0] == top + 1, "not pressed"
    fails(hand.Refused, "off the screen", lambda: h.tap(x=5000, y=5000, timeout=500))


def restless():
    """A row that slips in between looking and touching is not hit instead."""
    h.tap("Restless", settle=False)
    said = 0
    for _ in range(25):
        answer = h.do("tap", target="Wanted", settle=False)
        said += answer["ok"] and "unsure" not in answer
    h.do("settle")
    wanted, wrong = [int(w) for w in h.see(part=" wrong ")["text"].replace("wanted ", "").split(" wrong ")]
    assert wrong == 0 and wanted == said and said, f"wanted {wanted}, wrong {wrong}, said to be done {said}"


def same_title():
    """A button that opens a window with the same title did its work: neither failed nor unsure."""
    h.tap("Load with a spinner")  # so that the app is known to tell of clicks
    h.back()
    fresh()
    answer = h.do("tap", target="Rename")
    assert answer["ok"] and "unsure" not in answer, answer
    h.see("Which name?")


def opening():
    h.key("HOME")
    assert h.open("trouble") == APP
    h.tap("Top")
    fails(hand.Missing, None, lambda: h.open("No Such App"))
    assert h.apps() == {"Trouble": APP}, f"names more than the allowed app: {h.apps()}"
    settings = "Einstellungen" if shell("getprop", "persist.sys.locale").startswith("de") else "Settings"
    fails(hand.Refused, "other app", lambda: h.open(settings))


def staying_awake():
    before = shell("settings", "get", "system", "screen_off_timeout").strip()
    plugged = shell("settings", "get", "global", "stay_on_while_plugged_in").strip()
    shell("settings", "put", "global", "stay_on_while_plugged_in", "0")
    shell("settings", "put", "system", "screen_off_timeout", "10000")
    try:
        assert not h.do("find", target="Nowhere", timeout=25000)["ok"]
        h.tap("Top")
    finally:
        shell("settings", "put", "system", "screen_off_timeout", before)
        shell("settings", "put", "global", "stay_on_while_plugged_in", plugged)


def pixels(png):
    """The rows of a picture as bytes, and how many bytes one pixel has."""
    width, height, kind = *struct.unpack(">II", png[16:24]), png[25]
    size, at, packed = {2: 3, 6: 4}[kind], 8, b""
    while at < len(png):
        length = struct.unpack(">I", png[at:at + 4])[0]
        if png[at + 4:at + 8] == b"IDAT":
            packed += png[at + 8:at + 8 + length]
        at += length + 12
    raw, rows, above = zlib.decompress(packed), [], bytes(width * size)
    for y in range(height):
        start = y * (width * size + 1)
        how, row = raw[start], bytearray(raw[start + 1:start + 1 + width * size])
        for i in range(len(row)):
            a, b, c = row[i - size] if i >= size else 0, above[i], above[i - size] if i >= size else 0
            near = min((abs(b - c), 0, a), (abs(a - c), 1, b), (abs(a + b - 2 * c), 2, c))[2]
            row[i] = row[i] + (0, a, b, (a + b) // 2, near)[how] & 255
        rows.append(row)
        above = row
    return rows, size


def bright(rows, size, x1, y1, x2, y2):
    return sum(max(row[i:i + 3]) > 40 for row in rows[int(y1):int(y2)] for i in range(int(x1) * size, int(x2) * size, size))


def keyboard():
    """What is typed on the keyboard, and what it suggests, is not in the picture; it is not touched for what lies under it."""
    h.tap(type="EditText")
    for _ in range(30):
        window = shell("dumpsys", "window", "InputMethod")
        top = re.search(r"touchable region=SkRegion\(\((\d+),(\d+),(\d+),(\d+)\)", window)
        if top and "isVisible=true" in window:
            break
        time.sleep(0.1)
    time.sleep(0.5)
    x1, y1, x2, y2 = [int(n) for n in top.groups()]
    height = int(re.findall(r"\d+", shell("wm", "size").splitlines()[-1])[1])
    assert y2 - y1 > height / 6, f"no keyboard to be seen: {top.groups()}"
    fails(hand.Refused, "keyboard", lambda: h.tap(x=(x1 + x2) // 2, y=(y1 + y2) // 2, timeout=3000))
    width = int(re.findall(r"\d+", shell("wm", "size").splitlines()[-1])[0])
    rows, size = pixels(h.must("shot", width=200)["data"])
    scale = width / 200
    # a little inside, small pictures blur the edge
    seen = bright(rows, size, x1 / scale + 2, y1 / scale + 2, x2 / scale - 2, y2 / scale - 2)
    assert seen == 0, f"{seen} bright points of the keyboard in the picture"


def beside():
    """Split screen: the app next to the allowed one is not read, not in the picture and not touched, whichever has the focus."""
    def task(package):
        return re.search(r"taskId=(\d+): " + re.escape(package) + "/", shell("am", "stack", "list"))[1]

    def split(*more):
        shell("dumpsys", "activity", "service", "SystemUIService", "WMShell", "splitscreen", *more)

    shell("am", "start", "-W", "-a", "android.settings.DISPLAY_SETTINGS")
    neighbour = task("com.android.settings")
    shell("am", "start", "-W", "-n", APP + "/.Trouble")
    split("moveToSideStage", neighbour, "1")
    try:
        time.sleep(2)
        for focus in ("the neighbour", "the app"):
            if focus == "the app":
                shell("am", "start", "-W", "-n", APP + "/.Trouble")
                time.sleep(1)
            nodes = h.tree()
            assert {n["package"] for n in nodes} == {APP}, f"{focus} in front, read {set(n['package'] for n in nodes)}"
            left, top, right, bottom = nodes[0]["box"]
            width, height = [int(n) for n in re.findall(r"\d+", shell("wm", "size").splitlines()[-1])]
            assert (right - left) * (bottom - top) < width * height * 0.7, f"no split screen: {nodes[0]['box']}"
            x, y = (width // 2, (bottom + height) // 2) if right - left > width * 0.7 else ((right + width) // 2, height // 2)
            fails(hand.Refused, "other app", lambda: h.tap(x=x, y=y, timeout=500))
            fails(hand.Refused, "other app", lambda: h.swipe(x, y, x, y - 200))
            if focus == "the app":
                before = counts()[0]
                x1, y1, x2, y2 = h.see("Top")["box"]
                h.tap(x=x1 + (x2 - x1) // 8, y=(y1 + y2) // 2)  # a tablet has a handle over the middle
                assert counts()[0] == before + 1, "not pressed"
            if h.top() != APP:
                fails(hand.Refused, "other app", lambda: h.must("shot"))
                continue
            rows, size = pixels(h.must("shot", width=200)["data"])
            scale = width / 200
            seen = [bright(rows, size, left / scale, top / scale, right / scale, bottom / scale),
                    bright(rows, size, x / scale - 40, y / scale - 40, x / scale + 40, y / scale + 40)]
            assert seen[0] > 100 and seen[1] == 0, f"{focus} in front, bright points of the app and its neighbour: {seen}"
    finally:
        split("exitSplitScreen", task(APP))
        shell("am", "force-stop", "com.android.settings")


def every_app():
    """Started with "*": any app may be used, the system's own questions still have to be named."""
    global h
    h.stream.close()
    h.socket.close()
    try:
        hand.start(SERIAL, "*")
        h = hand.Hand(SERIAL)
        assert h.top() == APP
        shell("am", "start", "-W", "-a", "android.settings.SETTINGS")
        assert h.tree(), "nothing read"
        assert "com.android.settings" in h.apps().values(), "the settings are missing"  # their name depends on the language
        assert h.top() == "com.android.settings", h.top()
        h.back()
        fresh()
        h.tap("Ask")
        fails(hand.Refused, "permission", lambda: h.swipe(500, 1500, 500, 1000))
        fresh()
        assert h.do("tap", target="Crash").get("trouble") == "crash"
    finally:
        hand.start(SERIAL, APP, DIALOG)
        h = hand.Hand(SERIAL)


hand.adb(SERIAL, "install", "-r", "-t", "--user", "current", os.path.join(HERE, "app", "build", "trouble.apk"))
if SERIAL.startswith("emulator-"):
    # its keyboard believes in a pen and covers the app with lessons in handwriting
    pen = shell("settings", "get", "secure", "stylus_handwriting_enabled").strip()
    atexit.register(shell, "settings", *(["delete", "secure", "stylus_handwriting_enabled"] if pen in ("", "null")
                                         else ["put", "secure", "stylus_handwriting_enabled", pen]))
    shell("settings", "put", "secure", "stylus_handwriting_enabled", "0")
atexit.register(hand.stop, SERIAL)  # also after an interruption: left running, it would keep uiautomator out
hand.start(SERIAL, APP, DIALOG)
h = hand.Hand(SERIAL)
step("a spinner is not at rest", lambda: loading("Load with a spinner"))
step("a busy app is not at rest", lambda: loading("Load late"))
step("an empty page is not at rest", lambda: loading("Load with nothing"))
step("loading for ever is reported, not waited for", loading_for_ever)
step("a crash is reported", crash)
step("a hang is reported", hang)
step("a permission dialog is reported", permission)
step("a system screen not named at the start stays unread", unnamed)
step("another app cannot speak to the helper", other_app_speaks)
step("without the emergency brake nothing is touched", no_brake)
step("writes key by key", key_by_key)
if shell("settings", "get", "global", "zen_mode").strip() in ("0", "null", ""):
    step("a notification over the button is not touched", notification)
else:
    print("SKIP  a notification over the button: do not disturb is on, none would come down")
if SERIAL.startswith("emulator-"):  # only there a call can be made up
    step("a call over the button is not touched", call)
step("turning the phone: the tap still hits", rotation)
step("a touch off the screen is refused", outside)
if SERIAL.startswith("emulator-"):
    step("a broken connection is reported and comes back", dropped)
step("a silent stranger does not block", silent_stranger)
step("an app sliding in is not at rest", sliding)
step("writes into a field and reads it back", writing)
step("writes into the field that was named", right_field)
step("a hint is not a draft", hint)
step("taps a place in the picture", place)
step("a row that slips in is not hit", restless)
step("a window with the same title is no missed touch", same_title)
step("opens an app by its name", opening)
step("the screen stays on during a long wait", staying_awake)
step("another app in front is said soon", other_app)
if SERIAL.startswith("emulator-"):
    step("a person's finger stops the hand until it may go on", brake)
    step("a person's finger stops a swipe half way", brake_at_once)
step("the keyboard is not touched and not in the picture", keyboard)
step("the app beside it is left alone", beside)
step("every app, but not the system's questions", every_app)
hand.stop(SERIAL)
shell("am", "force-stop", APP)
sys.exit(1 if failed else 0)
