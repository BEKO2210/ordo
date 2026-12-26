# Phone Hand

Part of Ordo's device tests: with `E2E_HAND=1` the tests in `e2e/` read and touch the screen through it (see `e2e/ui.py`). It is a
tool for tests and not part of the app. Until 26 December 2026 it was a project of its own (BEKO2210/phone-hand, taken over at
5246eb2); it goes on here. Unlike Ordo it is under the Apache License 2.0.

Lets a script or an AI agent use an Android phone the way a person does: look, touch, wait until something happens, look again.

**Early prototype.** Version 0.1.0 passed 100 basic runs and 20 rounds of `tests/trouble.py` in a row on an emulator
(Android 16). On real devices it had far less testing: a few rounds each on a tablet (Android 16) and a phone (Android 15), and
short tries in real apps on another phone (Android 17).

## Why

The usual way, `adb shell uiautomator dump` plus `adb shell input tap`, starts new processes for every look and every touch and
needs fixed pauses in between. Phone Hand keeps a small helper app (29 KB) running on the phone and talks to it over one
connection. The helper hears from Android when the screen changes, so nothing sleeps for a guessed time.

Measured on the emulator (Pixel 7 profile, Android 16, software graphics, 25 December 2026):

| | `uiautomator` | Phone Hand |
|---|---|---|
| Read the whole screen (median of 100) | 2.0 s | 10 ms |
| Tap, check that it arrived, and wait until the screen is at rest (median of 100) | – | 0.5 s |

## Use it

Needs Python 3, Java 17 or newer and the Android SDK (platform 36, build tools 36.0.0). Turn on USB or Wi-Fi debugging.
A helper built on another computer is signed differently: remove the one before installing the other.

```bash
app/build.sh                                         # once
./hand.py SERIAL start com.android.settings          # the only app it may touch
./hand.py SERIAL screen                              # what is there to read and to touch
./hand.py SERIAL do '{"do": "tap", "target": "Display"}'
./hand.py SERIAL stop
```

```python
import hand
hand.start(serial, "com.android.settings")
h = hand.Hand(serial)
h.scroll_to(part="Display")
h.tap(part="Display")
h.see(part="Dark theme")     # waits, up to 5 s
h.back()
```

`h.open("Settings")` opens an app by the name under its icon, `h.apps()` names them all, and
`h.install("org.example.app")` gets a free one from the Play Store (not tried out yet).
`h.tap(x=540, y=1200)` touches a place seen in a picture, for what an app does not name. A target is a visible text, a description or a resource id; `"Search|Suchen"` takes either. `python3 tests/smoke.py SERIAL`
tries the basics on Android's Settings app (in English).

## Safety

- It touches only the apps named at the start (or every app, see below). With any other app in front, taps, typing and pictures are refused.
- The helper app has no internet access and one permission: to keep the screen on, up to two minutes after the last command. It listens on a local socket with a new
  random name every time, lets only adb connect and answers only to the secret made at the start.
- Started with `'*'` it may read and use every app, for an assistant that acts for the owner of the phone. The system's own
  questions (permissions, installing, notifications, a ringing phone) still stop it. A system screen that is meant has to be
  named twice: at the start (`hand.py SERIAL start PACKAGE ALSO`) and with `also` in the command itself.
- Otherwise it reads only the named apps. Notifications, the keyboard and other apps are left out, and in pictures they are painted black.
- Emergency brake: as soon as a person touches the glass, the hand lifts its finger and refuses every further touch until
  `resume`.
- Right before the finger goes down, and again before it is lifted, it checks which app lies at that place. If something else
  came under the finger, the touch is cancelled and refused.

## When something gets in the way

An answer then carries `trouble`, and so do the exceptions `Missing` and `Refused`: `crash`, `not responding`, `permission`,
`call`, `notification`, `human`, `keyboard` (it hides the app; `back` closes it), `locked`, `other app`, `off the screen` or `changing`. If the connection breaks, `Lost` is raised; the
command may or may not have been carried out, so it is not repeated. The next command connects again.

If a button moved during the touch, an app may drop the touch without a word. Then `tap` fails with `changing`, or, in an app that
has never reported a click, `h.do("tap", ...)` answers with `unsure`: look before you do it again.

`python3 tests/trouble.py SERIAL` provokes these with a small app that misbehaves on request (build it with
`tests/app/build.sh`).

## Known limits

- The brake notices fingers on the glass, not the buttons at the side. `top` answers `"brake": true` where the glass can be
  watched.
- "At rest" means 120 ms without a change, no turning wheel and not an empty page; it waits up to 5 s for that (`patience`, in
  ms). A page that loads without showing it in one of these ways still looks at rest: wait for something you expect (`see`).
  An app that draws everything itself, such as a game, looks empty: set a small `patience`.
- While it runs, `uiautomator` and tools built on it (Maestro, Appium) cannot, and the other way round.
- The phone has to be unlocked. It does not enter PINs.
- One finger only: no pinch, no drag that holds first.

## License

Apache 2.0
