#!/usr/bin/env python3
# Copyright (c) 2026 Belkis Aslani
# SPDX-License-Identifier: Apache-2.0
"""Drives a test phone through the helper app (app/): one open connection, no fixed sleeps.

    hand.py SERIAL start PACKAGE[,PACKAGE] [ALSO[,ALSO]]   install the helper, let it read and touch these apps only;
                                             ALSO: system screens, such as the file picker, that a command may name with "also"
    hand.py SERIAL start '*'                 every app, for what the owner of the phone asks for
    hand.py SERIAL do '{"do": "tap", "target": "Suchen|Search"}' ...   one or more commands, answers as JSON
    hand.py SERIAL screen                    what is on the screen, one line per thing to read or touch
    hand.py SERIAL shot FILE [WIDTH]
    hand.py SERIAL stop

In a script:  h = Hand(serial); h.tap("Suchen|Search"); h.type("urlaub"); h.see(part="urlaub.jpg")
A step that does not work raises Missing (not on the screen in time) or Refused (another app is in front).
"""
import json
import os
import re
import secrets
import socket
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
APK = os.path.join(HERE, "app", "build", "phone-hand.apk")
ADB = os.environ.get("ADB") or os.path.expanduser("~/Android/Sdk/platform-tools/adb")
NAME = "io.github.beko2210.phonehand"


class Missing(AssertionError):
    trouble = None  # what is in the way, if anything: see "When something gets in the way" in the README


class Refused(RuntimeError):
    trouble = None


class Lost(ConnectionError, EOFError):
    """The connection broke. The last command may or may not have been carried out: look before repeating it."""


def adb(serial, *args, check=True):
    r = subprocess.run([ADB, "-s", serial, *args], capture_output=True, text=True, stdin=subprocess.DEVNULL, timeout=120)
    if check and r.returncode:
        raise RuntimeError(f"adb {args[0]}: {(r.stderr or r.stdout).strip()[:300]}")
    return r.stdout


def state_file(serial):
    return os.path.expanduser("~/.cache/phone-hand/" + re.sub(r"[^A-Za-z0-9]", "_", serial) + ".json")


def start(serial, allow, also=""):
    stop(serial)
    adb(serial, "install", "-r", "-t", "--user", "current", APK)  # other people's profiles are left alone
    token, name = secrets.token_hex(16), "phone-hand-" + secrets.token_hex(16)
    # On the phone itself, so it outlives a Wi-Fi drop. "-w": the eye lives in this `am` process.
    adb(serial, "shell", f"setsid nohup am instrument -w -e token {token} -e name {name} -e allow '{allow}' -e also '{also}' {NAME}/.Hand >/dev/null 2>&1 </dev/null &")
    port = int(adb(serial, "forward", "tcp:0", "localabstract:" + name))
    os.makedirs(os.path.dirname(state_file(serial)), exist_ok=True)
    with os.fdopen(os.open(state_file(serial), os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f:
        json.dump({"token": token, "port": port, "name": name}, f)
    end = time.time() + 15
    while True:
        try:
            Hand(serial).top()
            return
        except (OSError, EOFError):
            if time.time() > end:
                raise
            time.sleep(0.1)


def stop(serial):
    adb(serial, "shell", "am", "force-stop", NAME, check=False)
    adb(serial, "shell", "pkill", "-f", "'^getevent -qq$'", check=False)  # how the helper watched the glass
    try:
        with open(state_file(serial)) as f:
            adb(serial, "forward", "--remove", f"tcp:{json.load(f)['port']}", check=False)
        os.remove(state_file(serial))
    except OSError:
        pass


class Hand:
    def __init__(self, serial):
        self.serial = serial
        self._connect()

    def _connect(self):
        with open(state_file(self.serial)) as f:
            state = json.load(f)
        self.socket = socket.create_connection(("127.0.0.1", state["port"]), timeout=60)
        self.socket.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.stream = self.socket.makefile("rwb")
        self.stream.write((state["token"] + "\n").encode())
        self.stream.flush()

    def _reconnect(self):
        """adb forgets the forwarded port when the phone goes away; the helper itself keeps running."""
        with open(state_file(self.serial)) as f:
            state = json.load(f)
        try:
            adb(self.serial, "forward", f"tcp:{state['port']}", "localabstract:" + state["name"])
            self._connect()
        except (RuntimeError, OSError, subprocess.TimeoutExpired) as e:
            raise Lost(f"no connection to the phone: {e}") from e

    def do(self, command, **more):
        """Sends one command and returns the answer as it is, also when it did not work."""
        if self.stream is None:
            self._reconnect()
        # longer than the command itself may take, so that a phone out of reach is noticed
        wait = more.get("timeout", 5000) + more.get("patience", 5000) + more.get("hold", 0) * more.get("times", 1)
        try:
            self.socket.settimeout(20 + wait / 1000)
            self.stream.write((json.dumps({"do": command, **more}) + "\n").encode())
            self.stream.flush()
            line = self.stream.readline()
            if not line.endswith(b"\n"):
                raise EOFError("no answer")
            answer = json.loads(line)
            if "bytes" in answer:
                answer["data"] = self.stream.read(answer["bytes"])
                if len(answer["data"]) < answer["bytes"]:
                    raise EOFError("half a picture")
            return answer
        except (OSError, EOFError) as e:
            self.socket.close()
            self.stream = None
            raise Lost(f"the connection broke during {command}, which may or may not have been carried out: {e}") from e

    def must(self, command, **more):
        answer = self.do(command, **more)
        if not answer["ok"]:
            kind = Refused if answer.get("why") == "refused" else Missing
            trouble = answer.get("trouble")
            e = kind(f"{command} {more}: {answer.get('error') or answer.get('why')}" + (f" ({trouble})" if trouble else ""))
            e.trouble = trouble
            raise e
        return answer

    @staticmethod
    def _what(target, more):
        return {**({} if target is None else {"target": target}), **more}

    def tap(self, target=None, **more):
        return self.must("tap", **self._what(target, more))["node"]

    def longtap(self, target=None, **more):
        return self.must("longtap", **self._what(target, more))["node"]

    def see(self, target=None, **more):
        return self.must("find", **self._what(target, more))["node"]

    def has(self, target=None, **more):
        """Whether it is there now, after the screen came to rest."""
        self.do("settle")
        return self.do("find", timeout=0, **self._what(target, more))["ok"]

    def gone(self, target=None, **more):
        self.must("gone", **self._what(target, more))

    def type(self, text, **more):
        """Into the field named like a target (type="EditText", id=..., target=...), else into the one with the focus."""
        self.must("type", text=text, **more)

    def key(self, name, **more):
        self.must("key", key=name, **more)

    def back(self):
        self.key("BACK")

    def swipe(self, x1, y1, x2, y2, **more):
        self.must("swipe", x1=x1, y1=y1, x2=x2, y2=y2, **more)

    def open(self, name, **more):
        """Opens an app by the name under its icon. The answer is its package."""
        return self.must("open", name=name, **more)["package"]

    def apps(self):
        """The apps there are, by the name under their icon (only those the hand may use)."""
        return {a["name"]: a["package"] for a in self.must("apps")["apps"]}

    def install(self, package, timeout=300_000):
        """Gets a free app from the Play Store, unless it is there; the hand needs to be started with '*'. True if it was got.

        It takes the package and not a name, because the store shows advertisements and look-alikes under a name. What costs
        money has a price instead of "Install" on the button and is never bought."""
        if package in self.apps().values():
            return False
        if not re.fullmatch(r"[A-Za-z0-9_.]+", package):
            raise ValueError(package)
        adb(self.serial, "shell", "am", "start", "-a", "android.intent.action.VIEW", "-d", f"market://details?id={package}",
            "-p", "com.android.vending")
        self.tap("Install|Installieren", timeout=20_000)
        end = time.time() + timeout / 1000
        while package not in self.apps().values():
            if time.time() > end:
                raise Missing(f"{package} was not installed in time")
            self.do("find", target="Open|Öffnen", timeout=5000)
        return True

    def resume(self):
        """Goes on after a person touched the phone. Ask that person first."""
        self.must("resume")

    def top(self):
        return self.must("top")["package"]

    def tree(self, **more):
        return self.must("tree", **more)["nodes"]

    def shot(self, path, **more):
        with open(path, "wb") as f:
            f.write(self.must("shot", **more)["data"])

    def scroll_to(self, target=None, turns=30, **more):
        """Scrolls the largest list on the screen down, then up, until the thing is there."""
        last = None
        for finger_up in (True, False):
            for _ in range(turns):
                if self.has(target, **more):
                    return self.see(target, **more)
                nodes = self.tree()
                lists = [n for n in nodes if "scrollable" in n["is"] and n["type"] != "HorizontalScrollView"]
                if not lists:
                    break
                x1, y1, x2, y2 = max((n["box"] for n in lists), key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))
                seen = [(n["text"], n["desc"], n["box"]) for n in nodes]
                if seen == last:
                    break  # the end of the list
                last = seen
                x, low, high = (x1 + x2) // 2, y2 - (y2 - y1) // 6, y1 + (y2 - y1) // 6
                self.swipe(x, low if finger_up else high, x, high if finger_up else low, hold=300)
            last = None
        raise Missing(f"not in the list: {target or more}")


def screen(nodes):
    for n in nodes:
        words = " / ".join(dict.fromkeys(w.replace("\n", " ⏎ ") for w in (n["text"], n["desc"], n.get("hint")) if w))
        marks = [m for m in n["is"] if m not in ("enabled", "long")] + ([] if "enabled" in n["is"] else ["DISABLED"])
        if words or "clickable" in marks or "scrollable" in marks:
            yield f"{words or '(no label)'}  [{n['id'] or n['type']}] {','.join(marks)} {n['box']}"


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    serial, command, *args = sys.argv[1:]
    if command == "start":
        start(serial, *args[:2])
    elif command == "stop":
        stop(serial)
    elif command == "screen":
        print("\n".join(screen(Hand(serial).tree())))
    elif command == "shot":
        Hand(serial).shot(args[0], **({"width": int(args[1])} if len(args) > 1 else {}))
    elif command == "do":
        h, worked = Hand(serial), True
        for a in args:
            c = json.loads(a)
            answer = h.do(c.pop("do"), **c)
            worked = worked and answer["ok"]
            print(json.dumps(answer, ensure_ascii=False))
        sys.exit(0 if worked else 1)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
