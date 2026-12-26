# Roadmap

The goal: say one sentence, such as "open ChatGPT and have it make a picture of a cat in space", and the phone does it, the way a
person would, and shows the result.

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

## Next: one sentence, one errand

- [x] **Open an app by its name**, know which ones there are (`open`, `apps`; tests/trouble.py).
- [ ] **Get a missing app from the Play Store.** Built (`install`), only free ones, only by package. Done when: one was really
  installed that way on a phone with the Play Store; the emulator has none.
- [ ] **Write into any text field**, also in apps built with Compose or a web view. Done when: the text read back is the text sent.
  So far: two long messages in the ChatGPT app on a real phone (the first 680 characters), both the same when read back.
- [x] **Touch a place seen in the picture**, for apps that do not name their text field at all. Done when: `tap` takes x and y, with all the checks a named target gets.
- [ ] (built and tested with our own app, not yet in that messenger) **Tell a hint from a draft.** One messenger reports the grey hint of its empty field as text. Done when: `tree` marks a hint as
  one, or says that it cannot tell, so that nobody's draft is overwritten.
- [ ] **Wait for an answer that takes long**, such as a picture being made. Done when: it notices the end by itself, up to 3 minutes,
  without a fixed pause.
- [ ] **The first errand on a real phone:** open the ChatGPT app, ask for a picture, wait, bring back a screenshot of it.
  Done when: 5 of 5 work, and nothing but that app was touched. So far 1 of 1: the picture was there 73 s after sending, with only
  that app allowed.

## The buddy: say it, and the phone does it

For everybody, and from the start usable without seeing the screen or without hands: speech in, speech out, large text, no step
that needs a fine touch. The hand is the part that touches; the buddy is the part that understands, plans and asks back.

- [ ] **Buddy on the computer.** One sentence in, the errand done, one sentence back. Done when: 10 different everyday errands
  (message somebody, find a video, look something up) work 9 of 10 times without help, and none touches the wrong thing.
  First try, 25 December 2026: "find three videos that show this, with touch controls" in the YouTube app. Three searches with the
  ads and Shorts left out took 38 s each and gave 42 titles with their channels; one video was looked into at five places. Then the
  phone changed its network address, and a person's touch ended the errand. Second try on a tablet, muted:
  three videos looked into at six places each, 40 s per video, touch controls seen in all three. To be fixed, each with a test:
  - [ ] An advert inside a video that offers "skip" only in the picture was not skipped. Done when: it is.
  - [x] Two apps of the same name: `open` names both packages, and takes a package instead of a name.
  - [ ] Quiet: media sound off before an errand, read back that it is off (one of two commands silently did nothing on one phone),
    and put back afterwards. Done when: `start` can do it.
  - [x] A false alarm, three times: "it moved, look again" although the tap had worked, because the new window shows the same word.
    Fixed: a thing in another window is not the one that was touched (tests/trouble.py).
  - [ ] The phone gets a new address: it is found again by itself, and the errand goes on. Done when: Wi-Fi off and on in the middle
    of an errand, and it is still finished.
  - [ ] Lists that name their rows only sometimes (seen after scrolling): notice it and read the picture instead.
  - [ ] Every command needs a script written for it. Done when: search, skip ads, open the second one work from sentences alone.
- [ ] **The buddy finds the steps itself** (`buddy.py`, first version 26 December 2026, local models of 9 to 12 billion parameters, a
  file manager on a tablet, checked on the disk). An experiment, not released:
  - rename one file: 6 of 6 right after the first prompt (0 of 2 before it was told how apps usually work), 38 to 66 s;
  - delete a file: stopped and asked 5 of 5 times;
  - move two pictures into a new folder: 0 of 7 with three models, with and without a plan made first. One run put them into an
    existing folder nobody had named; two others were about to move everything or the whole folder.
  - Done when: that errand works 9 of 10 times, and one the prompt was not written for as well. The hand is not the limit here (the
    written script does it in 16 s), the thinking is.
- [x] **A file errand without a stop**, 25 December 2026, in a file manager on a tablet, checked on the disk: open the app, go to a
  folder, rename a file, select two pictures, make a folder, move them there. 17 touches and texts, 22.7 s, 1 of 1 right.
  - [ ] Faster: two thirds of the time went into waiting after a tap. Now 16.2 s on average (14.9 to 18.8, 5 of 5 right) instead of
    22: no pause for a window that fills the screen, and in the middle of an errand `settle=False`, because the next touch looks for
    itself whether its target stands still. Done when: less than 15 s on average, and every check still passes.
  - [ ] A button under the keyboard: refused, rightly; a person would close the keyboard and go on. Done when: `tap` can do that.
- [ ] **Asks before it counts.** In `buddy.py` the code decides this from the words on the button, not the model; tried on a device for
  deleting only. Sending, posting, paying, deleting, permissions: it says what it is about to do, and to whom, and
  waits for a yes. Done when: a test errand of each kind stops there every time.
- [ ] **Buddy app on the phone:** a text field and a microphone, answers read aloud; the thinking still happens on the computer at
  home. Done when: an errand spoken into the phone is done with the eyes closed.
- [ ] **Without a computer:** the hand as an accessibility service in the app. Google Play forbids apps that plan and act by
  themselves through that interface, except real accessibility tools. Decide before building: such a tool, or only outside the store.
- [ ] **Editing pictures and videos** (such as CapCut): needs drag, hold and two fingers first (stage 3).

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
