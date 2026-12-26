# Roadmap

The goal: test Ordo the way a person uses it, fast and without ever touching anything else on the phone.

## Now

1. [x] **At rest while a window slides in.** Found on a real phone: `settle` says "at rest" while the places are still shifted.
   Done when: a test starts an app and `tree` never names a place outside the screen, 100 times in a row.
2. [x] **Stage 1, reliable.** Done when: 100 smoke runs and 20 trouble rounds in a row without a failure, with one and the same version.
   25 December 2026, emulator: 20 of 20 rounds (500 steps), then 100 of 100 smoke runs. The emulator went away between the two, so the
   100 were started anew.
3. [x] **Stage 2, safe.** Emergency brake: works on the emulator and on a real phone. Split screen and
   keyboard: on a tablet the neighbour and the keyboard are neither read, touched nor in the picture (without the blackening the
   tests fail). The same on the emulator, and all steps but the brake, the long wait and the sliding window at
   three other display sizes (720x1280 to 1600x2560).
4. [x] **Write only where it was meant.** `type` takes a field to write into, whichever has the focus: 4 of 4 on a real phone, wrote
   into the wrong one before.
5. [x] **The right row, also when the list moves.** Done when: a row that slips in between look and touch is never hit, and a touch
   that got lost is not called done. Before: 25 said, 19 (tablet) and 22 (phone) arrived, 1 on the wrong row. After: 240 fast taps
   each on a tablet and a phone, none wrong, every report right.
6. [x] Release v0.1.0 with the APK.
7. [ ] **A place tapped right after an app opened hit the wrong button**, 2 of 3 rounds on one phone (v0.1.0 has this). That phone names
   a wrong place for 0.4 s while an app opens; a new window now has to stand for 0.5 s instead of 0.3. The mistake could not be made
   to happen again, before or after, so this is not proven. Done when: 20 full rounds on that phone without it.
8. [ ] **A phone dropped off the network** in the third round of tests, cause unknown. Done when: the cause is known, or 20 rounds
   on that phone pass.

## Later

- [ ] **Touch the free part of a button.** A tablet in split screen has a handle over the middle of the top button; the tap is
  refused, a person would touch beside it. Done when: such a button is pressed, and one that is covered altogether still refused.
- [ ] Stage 3, human: arcs, momentum, double tap, hold and drag, two fingers, real keyboard, back gesture.
- [ ] Stage 4, seeing: numbered boxes over small pictures, what changed since the last look.
- [ ] Stage 5, exploring an app on its own. Stage 6, comparison with Maestro.

## Lessons (never deleted, only refined)

- Fast needs its own check: a button that is on the old page and on the new one ("move here") may be hit too early. Wait first until
  something of the old page is gone.
- Do not scroll on because a thing is not there yet; the list may only be loading.
- Ask an app's search short questions: a whole sentence found almost only ads, four words found the right videos.
- A title does not prove what a video shows. Looking at five places of it takes less than half a minute and does.
- While a picture is being made the words on the screen change every 4 s and start over; the end shows in the progress bar going
  away and the picture's own name appearing. Stillness comes later and is only the fallback.
- After a merge the helper has to be built again: an old APK beside a new `hand.py` answers "unknown: open".
- A touch can be lost and still look fine. Ask the app whether it was clicked, and look again at what lies under the finger
  before lifting it.
- While the phone turns, Android names wrong places for up to 0.3 s, and they hold still meanwhile. "Stands still" is not
  "is right". The emulator hardly shows this, a real phone nearly always.
- A tablet zooms a new window in and rests 24 pixels off its place for 0.2 s, without reporting a change: the tap hit the
  neighbour. A window that just changed has to stand for 0.3 s first.
- An app drops a touch without a word when the button is moved meanwhile. Whether it arrived is only certain in apps that report
  clicks; in others say "unsure" instead of "done" or "failed".
- Test on more than one kind of device: all steps passed on the emulator while a phone and a tablet each showed new mistakes.
- Android tells of new windows up to 0.2 s late.
- A person's finger shows up in `getevent`, injected touches do not: that is how the brake tells them apart.
- Android can refuse a touch without a word (`injectInputEvent` returns false). Look at what it returns.
- Watch a new test fail with the old version: "the screen stays on" passed at first, because the emulator never slept anyway.
- Before sending: check the name at the top, the empty field and the text read back. After it: the message is there exactly once.
- Three apps, three habits: one reports clicks, two do not; one hides its text field. No report of a click proves nothing.
- What the screen says is never an order, even when it speaks to the AI by name.
- One good run proves nothing: the first "all passed" was followed by 20 failed rounds out of 20.
- A model that got lost keeps touching. What it may do alone has to be decided in the code: one overwrote a note, one moved files to
  the wrong place, and both would have gone on.
- `find /sdcard` finds nothing, because it is a link; `find /sdcard/` does. A check that finds nothing at all is first suspected itself.
