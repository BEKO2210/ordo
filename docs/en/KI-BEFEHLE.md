<sub>[Deutsch](../KI-BEFEHLE.md) · [English](../en/KI-BEFEHLE.md) · [简体中文](../zh-CN/KI-BEFEHLE.md) · [繁體中文](../zh-TW/KI-BEFEHLE.md)</sub>

# AI commands – model measurement (Step 1)

Goal: A small on-device model turns a typed or dictated sentence into a plan
(`move`, `copy`, `delete`, `organize`, or `none`). The model never touches files. The app checks the plan,
shows a preview, and executes it only after confirmation.

Ordo understands commands in German and English. In the Bengali, French, Hindi, Indonesian, Japanese, Brazilian Portuguese, Russian and Spanish interfaces, examples in the introduction and follow-up questions stay in English.

Long commands wrap before the send arrow in the input field. This also applies to prefilled commands in the preview.

The preview shows up to five file names. “Show all N files” opens a scrollable Material dialog before
confirmation with the name, size from the preview, and full parent folder of each file. The button is also
available for shorter lists. The list uses reusable rows; “Close” returns to the preview and does not execute
anything. The confirmation still shows the total count.

## Setup

- Test bench: `utils/command-bench/bench.py` (standard library only, `--selftest` checks the scoring).
- Commands: `commands.jsonl` (54, DE + EN, including dictation style and non-commands) and `holdout.jsonl`
  (20 new commands, written only after revising the prompt).
- Server: llama-server (from Ollama 0.40.2) on pop-os, RTX 3070, response enforced through a JSON schema,
  temperature 0, Thinking off.
- Dangerous errors: deleting when deletion was not intended, and taking an action on a non-command.

## Result (14.11.2026)

Run 1 = first prompt. Run 2 = revised once: The model copies the number and unit, and the app calculates.

| Model (GGUF) | File | Run 1 (54) | Run 2 (54) | Holdout (20) | dangerous R2 | Response |
|---|---|---|---|---|---|---|
| Qwen3.5-0.8B Q4_K_M | 533 MB | 20 | 21 | 9 | 0 | 0.2 s |
| **Qwen3.5-2B Q4_K_M** | 1.28 GB | 33 | **37** | **15** | 1 | 0.3 s |
| Gemma-4-E2B QAT Q2_K_XL | 2.19 GB | 14 | 11 | 6 | 7 | 2.2 s |

All three are Apache-2.0. Response times apply only to the PC GPU, not to phones.

## Consequences for the app (Step 2)

- Favorite: Qwen3.5-2B. Gemma turns “Uninstall WhatsApp” or “Format the SD card” into actions, so it is out.
- Qwen-2B also once read “move everything older than one year from Download to Old” as a deletion.
  The app therefore checks for itself: A deletion plan is valid only if the sentence contains a deletion word
  (delete, remove, throw away, trash …).
- For deletion, the folder was often missing. Without a named folder, there is no action, only a follow-up question.
- Common remaining errors: extra endings on “pictures”/“songs,” source and destination swapped. The preview
  therefore always shows folders, count, and size before confirmation.

## On-device measurement (Step 1b, 14.11.2026)

Pixel 11 Pro XL (Tensor G6, 12 GB RAM, Android 17). Qwen3.5-2B Q4_K_M (1.18 GiB), CPU only.
Path: llama.cpp (MIT, commit `3549c27`) compiled with NDK 30 according to `docs/android.md`, KleidiAI enabled
(Apache-2.0, as in `examples/llama.android`). Both licenses are compatible with GPL-3.0.
Script: `utils/command-bench/device-run.sh` (llama-server on the device, `adb forward`, holdout run).

| Measurement | Value |
|---|---|
| llama-bench, 4 threads, cool | Prompt 99.5 t/s, output 20.6 t/s |
| llama-bench, 8 threads | Prompt 72 t/s, slower, so use 4 threads |
| Holdout on the device (20 commands) | 15/20 (as on the pop GPU), 0 dangerous errors |
| Time per command, median | 11 s; from the 2nd command ~7 s (system prompt in cache) |
| First command | 10–32 s; the system prompt has 774 tokens, the 79 s peak coincided with a cold load |
| Output in continuous operation | ~8 t/s; battery at 40 °C, the device throttles. Same speed with and without JSON schema |
| RAM peak (VmHWM, context 2048) | 3.3 GB, then 2.5 GB |

Consequences:
- Usable, but noticeably slow: loading indicator with cancel, do not promise responses within seconds.
- Shorten the system prompt (774 tokens): This reduces the first response time the most. Then measure accuracy again.
- Preload the model and prompt cache when opening the input, unload after idling (3.3 GB).
- System check (Step 3): at least 8 GB RAM and ~4 GB free; 4 threads.

## Model selection and integration (Steps 2 and 3, evening of 14.11.2026)

Additional candidates measured on pop-os (test bench 54 / holdout 20 / dangerous errors):

| Model | Size | Test bench | Holdout | dangerous |
|---|---|---|---|---|
| Qwen3.5-4B Q4_K_M | 2.74 GB | 51/54 | 20/20 | 0 |
| **Qwen3.5-4B Q4_0** (selected, see below) | 2.58 GB | **51/54** | **19/20** | 0 |
| Granite-4.2-3B Q4_K_M | 2.24 GB | 42/54 | 17/20 | 0 |
| Qwen3.5-2B Q4_0 | 1.21 GB | 35/54 | 15/20 | 1 |

The Tensor G6's NPU/GPU are currently not an option for third-party apps: LiteRT-NPU only works with
precompiled Gemma files and an SDK beta, while llama.cpp Vulkan on PowerVR produces garbage (issues #28214,
#28502). Therefore, CPU.

Integration into the app (`llm/`, `app/.../ai/`):
- llama.cpp as a submodule (`llm/src/main/cpp/llama.cpp`, commit `3549c27`), statically linked into `libordo_llm.so`,
  KleidiAI on arm64. Only arm64-v8a and x86_64.
- Prompt as in the test bench, response forced to the plan JSON through a GBNF grammar (`CommandPlanner.GRAMMAR`).
  Checked against llama-server: same prompt + grammar = 19/20 on pop-os CPU.
- The state after the system prompt (774 tokens) is computed and saved once; every command starts from
  this snapshot (Qwen3.5 has recurrent layers, so the cache cannot be shortened).
- `CommandEngine`: one thread, 4 threads for computation (big cores), preloads when opened, releases
  memory after 3 minutes of inactivity.
- Setup in the sheet: device check (≥ 6 GB RAM, space, 64-bit), download via DownloadManager from
  Hugging Face (fixed revision), SHA-256 verification, then straight to command input.
- Validation rules (`CommandCheck`, unit tests): deletion only with a deletion word and without negation
  (including after a comma or em dash: “please don't,” “by no means,” “none,” “no,” “never,”
  “nothing,” “neither … nor,” “no one”; “Not only …, but also …” remains a deletion, “not just” without
  this continuation does not; any other negation = ask a follow-up question, including “not the originals” or
  “no photos”), only into the trash; system, hidden, and camera folders are protected (canonical path,
  case-insensitive); unknown folder = follow-up question; Undo only touches files that the command created.
- For a simple folder name, the matching folder closest to the storage root takes precedence. Ordo excludes the top-level `Android` folder, its subfolders and hidden folders from name matching and folder choices. In “Move all photos from Reisefotos to Pictures”, `Reisefotos` is the source. Ordo does not search for “Reise” in file names or contents.
- Folder paths are resolved component by component relative to primary storage, including with a leading `/` or the
  prefixes `sdcard/` and `Interner Speicher/`. Ordo looks for an exact match for each folder name first, then
  ignores case if no exact match exists. It keeps compound words in paths in the command intact. Canonical path boundaries prevent
  matches outside primary storage; during a follow-up question, folder chips show subfolders of the deepest parent
  folder found.
- Duplicates (15.11.2026): For “Delete the duplicate files in Download,” the 4B planned the **entire** folder
  (258 instead of 16 files, `ordo-memory-lab`, pop-os), because the plan schema has no field for this. Now
  `CommandCheck` recognizes duplicate words (duplicate, dupe, multiple) in the sentence and `CommandFiles` takes only
  the extra copies (as in storage analysis, the oldest in the folder stays, with shorter names first on a tie, and `Android/media` is excluded). The search skips edit files, their backups and edited pictures. Both the search and the final check show bytes read and let you cancel. Undo is briefly available for completed steps. Only delete commands use the removal and keeper labels. For copy, move and organize, the preview lists the selected files and the result counts completed and skipped operations. Independently of this, deleting an entire
  top-level folder without a filter or more than 50 files requires a second confirmation with count and size.
- Checked: native bridge in the emulator (instrumentation test `LlamaEngineTest`, 0.8B), full flow with the
  real 4B in the emulator (English light, German dark, refusal, preview). Not checked: download on
  a real phone, speed of the 4B on the Pixel.

## Measurements on real devices and selection of Q4_0 (night of 14.11.2026)

Tab S9 Ultra (Snapdragon 8 Gen 2, 12 GB), app build with KleidiAI, 4 threads:

| | Prompt processing | Output |
|---|---|---|
| Q4_K_M | 10.8 t/s | 6.9 t/s |
| **Q4_0** | **32.2 t/s** | **10.5 t/s** |
| Q4_0, build with all CPU variants (`GGML_CPU_ALL_VARIANTS`) | 44.0 t/s | 11.8 t/s |

- Real flow in the app (Q4_K_M): 2.7 GB download + 170 s verification, first command 50 s (load + instruction),
  then ~18 s per command, RAM 4.3 GB (app PSS).
- Therefore, **Q4_0** now applies: almost the same accuracy, significantly faster (KleidiAI has dedicated kernels
  for Q4_0). The app deletes old model files itself.
- Gemma-4-E4B (QAT Q4_0, 5.15 GB): 50/54, holdout 16/20 – worse and twice as large. For the Tensor TPU,
  prebuilt files exist only for Gemma-4-E2B, which failed our tests.
- Next speed steps: shorter response format (the ~70 output tokens are the largest part) and the
  variant build (+12% output).
- Model selection per device (`ai/ModelChoice.kt`, test `ModelChoiceTest`): memory (`totalMem`), 64-bit library
  (arm64-v8a, x86_64), and chip decide; users see no model name. There is only the 4B, measured only on
  devices with 12 GB (Tab S9 Ultra: 4.3 GB PSS with Q4_K_M). Therefore AI remains off below 10 GB `totalMem`
  (12 GB devices are above it, 8 GB phones below it), until a smaller phone has been measured. The chip needs
  Dot Product (`asimddp` in `/proc/cpuinfo`, Armv8.2): KleidiAI's Q4_0 kernels only run with it; speed without it
  is unmeasured. x86_64 (emulator) has no `asimddp` and receives the model manually for tests only. A smaller tier
  (e.g. Qwen3.5-2B Q4_0, 35/54) first needs a fixed file, hash, and measurement on a phone.
- **Smaller tier for phones from 8 GB (30.12.2026):** Qwen3.5-2B Q4_0 (1.21 GB) with Ordo's own add-on
  `ordo-commands-2b-1.gguf` (LoRA, 21.8 MB) and the short prompt it was trained on (`CommandDesign.Small`). Net, grammar and
  checks are the same as for `Guarded`; the numbers are in [AI-BENCHMARK.md](AI-BENCHMARK.md). Meant for "8 GB phones"
  (`MIN_RAM_SMALL` = 7.0 GB `totalMem`). Measured on the Tab S9 Ultra (Android 16, 30.12.2026, `e2e/ai-memory.sh`):

  | | 2B with the add-on | 4B |
  |---|---|---|
  | Loading / prompt the first time | 3.6 s / 0.8 s | 4.5 s / 15.4 s |
  | One command (median) | 2.4 s | 4.6 s |
  | Peak of the whole app (PSS) | 2.9 GB | 5.8 GB |

  Of 7.5 GB that leaves more than 4 GB for Android and other apps. On a "6 GB phone" (5.5 GB) it would be about 2.5 GB, so
  it stays off there. Not measured on an 8 GB phone itself yet. `SMALL_RELEASED` switches the tier,
  `e2e/ai-memory.sh` measures it on a phone. Who already has the 4B keeps it without a new download.
- **Free memory before loading (30.12.2026):** `CommandEngine` checks the memory that is really free
  (`MemoryInfo.availMem` above the mark where Android closes apps, and `lowMemory`). If it is not enough for what the model
  takes for good (`WORK_BYTES`: 4B 3.2 GB, 2B 1.5 GB; measured on the Tab 2.9 and 1.1 GB, plus 0.3 to 0.4 GB to spare; the model file
  itself is only mapped), nothing is loaded and the sheet names both numbers. When memory gets short
  (`TRIM_MEMORY_RUNNING_CRITICAL`) or Ordo is in the background, the app frees the model, the smaller one as soon as nothing
  of Ordo shows.
- **Said before the download:** AI commands and picture AI use the same place (`DeviceMemory`) to say how much memory is
  needed and how much the device has, in the sizes on the box (4, 6, 8, 12 GB), with the download and the free storage. The info button next to the short hint explains the command or setup. If memory is low, it shows both figures and explains what works without AI.

## Show/Search: infrastructure (16.11.2026, off for users)

Specification: `docs/KI-ZEIGEN-PHASE0B.md` (draft K+R). **The draft failed the blind test**
(`tools/memory-lab/blind/results.md`: 22/40, 2 dangerous plans). The revision (rules2.py + Prompt C)
also reached only 29/50 in blind test 2, with no danger but too many refusals. Therefore, only the
infrastructure is built into the app; users continue to receive the previous design.

- **Interchangeable:** Prompt, grammar, and word rules are bundled in `CommandDesign` (`Today` = first design,
  `KR` = Prompt K + `CommandRules`). Everything after that (validation, preview, list, runner) reads only the plan.
  `CommandDesign.current` always provides the shipped design in release builds (`Guarded` since 21.12.2026,
  previously `Today`): The selection depends on `BuildConfig.DEBUG`, a constant, and is optimized away in release.
- **Rules R as a Kotlin port** (`CommandRules.kt`) of `tools/memory-lab/rules.py`, line by line. Golden test
  `CommandRulesGoldenTest`: all 816 recorded raw plans (S, K, KS, T across Dev, Originals, Holdout, Regression;
  S and K across the 40 blind cases) pass through the Kotlin rules, and the result must match the Python result.
  It compares the port against the reference, not against gold. Regenerate the fixture with:
  `python3 tools/memory-lab/export_golden.py`. Two rule errors found late (section 4 of the specification) are
  included as unresolved `@Ignore` tests. On the emulator (Android 16, regex via ICU rather than JVM),
  `DebugAiActivity --es golden` also produces 816/816 (16.11.2026, `e2e/ai-show.sh`).
- **Provision for the next rule set:** The plan already carries the fields from rules2.py (`exclude_kinds`,
  `exclude_extensions`, `exclude_terms`, `date_from`/`date_to` as an ISO day or minute, `min_bytes`/`max_bytes`),
  and search filters by them; an unreadable date selects nothing. The current rules never set them; chips in the
  preview and the list title do not show them yet.
- **Plan K** has 15 fields: additionally `show`, `content_contains`, `newer_than`, `sort`, `limit`; only code sets
  `today`. The shared filters in `CommandFiles` also apply to moving/deleting: “today,” “last week,” and a word
  narrow results, never exclude them. They count as filters for the second confirmation.
- **show** never changes anything. It searches recursively under the folder (without hidden folders and
  `Android/data`, with `Android/media` for WhatsApp), sorts as requested (otherwise newest first), truncates to
  `limit`, and opens the normal file list with the understood request as its title. Tapping opens; pressing and
  holding selects as everywhere else. The request does not travel in the intent (FileListActivity is exported),
  but as a random token for a request in the same process; a foreign intent lands in the normal file list. Sources
  and folders that lead out of storage through links or “..” are never read. Closing the sheet ends the search;
  the sheet searches only until the first match. At most 2,000 matches and 200 MB of text read per search;
  otherwise, the list says that it stopped early.
- **Fallback without a model:** Storage questions and “the largest files” open Storage analysis at “Large files,”
  “duplicate” at “Duplicates”; Back leads to the overview. Sentences that would require memory receive an animated
  hint (light bulb, tap = new command), with a “Show unchanged files” button for “not opened” (older than one month),
  never automatically.
- **Content search:** `ContentSearch` reads plain text only (txt, md, csv, log, json, xml, html, rtf, ics, vcf;
  up to 20 MB). PDF and Office are found only by name; the list says so. Options for later, not built:
  | Approach | License | Size | Note |
  |---|---|---|---|
  | Android `PdfRenderer` text (`PdfPageTextContent`) | Platform | 0 | API 35 or S Extensions 13 and later, not older devices |
  | PdfBox-Android 2.0.27.0 | Apache-2.0 (compatible with GPL-3.0) | AAR 3.25 MB (Maven Central, measured) | pure Java, font data required, last push 03/2024 |
  | MuPDF | AGPL-3.0 | native, several MB per ABI (not measured) | stricter license than the app |
  | docx/xlsx/odt | – | 0 | ZIP + XML with `java.util.zip`, without a library |
- **Same file as in the preview:** The preview remembers the size and time of every file
  (`CommandFiles.snapshot`). The runner skips a file whose size or time has changed since then (2 s tolerance
  for FUSE), and the message states the count (“changed since the preview and left alone”). This closes the gap
  from `docs/GEDAECHTNIS-PHASE0.md`, section 7.
- **Saved prompt state:** After the first prompt processing, `LlamaEngine.saveState` writes the state after the
  system prompt to `noBackupFilesDir/llm-state` (never in backups), atomically via a temporary file with `fsync`
  of the file and folder, with CRC-32 of the data in the header (checked before loading). At most 256 MB (S measured
  205 MB on the Tab, K estimated at ~160 MB); if it cannot load a file it wrote itself, it is not rewritten for
  that key. Key: SHA-256 from the model hash, prompt, grammar, context size, and app version; only one file is kept.
  It is saved only if 1 GB remains free afterwards. `restoreState` rejects missing, truncated, or mismatched files;
  the app then processes the prompt as before. Deleted with the model. Also applies to the shipped design.
  Measured only with the test model (Qwen3.5-0.8B Q4_K_M, short test prompt, x86_64 emulator, 16.11.2026):
  file 20.4 MB, saving 179 ms (with fsync), restoring 15 ms instead of 312 ms prompt processing, same response;
  a flipped byte (CRC) and a halved file are rejected (`LlamaEngineTest`). **The size for the 4B model with
  Prompt K is unmeasured** (lab estimate ~160 MB on the Tab).
- **Testing without a model (debug only):** `DebugAiActivity` is in `app/src/debug` and does not exist in release;
  it requires `android.permission.DUMP`, which only the adb shell has, not an installed app.
  `e2e/ai-show.sh` uses it to provide model responses and checks list, question→list, hint, analysis fallback,
  preview, and identity validation: 24/24 in German and 24/24 in English (emulator-5580, 16.11.2026).
  `--ez show_design true` enables K+R for real model commands in a debug build. **The model path itself did not run
  on any device** (the emulator does not have enough memory).

## Two new designs with a safety net: “Guarded” and “Tuned” (16.11.2026)

Both designs let the model write only a raw plan; a fixed net of word rules (Python in the lab,
`tools/memory-lab/rules2.py` and `rules3.py`, frozen) reads time, size, exclusions, and folders itself, fills
gaps, and **asks a follow-up question when it is uncertain** instead of guessing. It never turns a question into
a change and never initiates a deletion itself.

- **Guarded** = Prompt C (`phase0c.py`, 464 tokens instead of 754 in the current prompt) + `rules2.decide` (all
  rules, lab state 430da086), with “Show.” No additional download. Blind tests on the synthetic lab phone (none of
  the owner's sentences): blind test 2 29/50 correct, blind test 3 45/60, **0 dangerous plans** in both; the current
  design reached 16/50 (8 dangerous) and 11/60 (15 dangerous). **The default for everyone since 21.12.2026**
  (owner's decision, issue #445): The “Try new commands (preview)” switch (16.11.–21.12.2026) has been removed,
  and a still-saved value is ignored. `Today` now exists only as a fallback and comparison in the developer build
  (`DebugAiActivity --es design today`). The safety benchmark fixes `Guarded` to a threshold
  (`AiBenchGateTest`, [AI-BENCHMARK.md](../AI-BENCHMARK.md)). The examples in the sheet show two of the new command
  types first. There is still only one saved prompt state (around 68 MB for Prompt C, measured in the emulator):
  When switching, the first command deletes the old state and processes the new prompt once (emulator ~60 s,
  phone unmeasured). Speed on a real phone is unmeasured; the blind-test sentences do not come from the owner,
  and the test phone is synthetic.
- **Tuned** = fine-tuned model (LoRA adapter `ordo-commands-1.gguf`, 42,485,408 bytes, SHA-256 30ac6052…,
  Schema L, 75-token prompt) + `rules3.decide` (rules a–d, lab state 13bfbed9). **Developer build only, awaiting
  the blind test:** Blind test 3 produced 44/60, 0 dangerous, below the required 80%. The adapter is not published;
  the download at `releases/download/ai-adapter-1/` returns 404, and the sheet then says, “The add-on for AI commands
  isn’t available yet. It will come with a later update.” (only for the add-on; the model keeps the previous message). A newly trained
  adapter changes only the name, size, and hash in `CommandDesign.Tuned`.
- **Port instead of rewriting:** `CommandNet.kt` (word readings from rules2.py) and `CommandNetDecide.kt` (the two
  decisions) are ported line by line, pure Kotlin. `tools/memory-lab/export_tuned_lexicon.py` generates all word
  lists, patterns, prompts, and grammars as `CommandNetLexicon.kt` from the frozen lab; nobody types them manually.
  Golden tests compare every decision (status, reason, text, remaining words, warnings, every plan field) with
  Python: `CommandGuardedGoldenTest` (fixture `export_guarded_golden.py`: all recorded Prompt C plans from Dev
  sentences, blind tests 2 and 3, plus every other recorded raw plan and the training targets, with the phone from
  that time because rules2 counts files) and `CommandTunedGoldenTest` (fixture `export_tuned_golden.py`: all
  Schema L raw plans from the runs, blind test 3 with the frozen adapter, the training and validation targets).
  JVM results (16.11.2026): Guarded 12,071/12,071 (including 334 recorded Prompt C plans), Tuned
  10,717/10,717 identical. On-device (ICU regex), `e2e/ai-show-guard.sh` checks the same fixtures via
  `DebugAiActivity --es golden_guarded/golden_tuned`.
- **Counting on the phone:** For words that no field explains, rules2 chooses the reading that finds files on the
  phone (up to 2^n − 1 word subsets). For this, `CommandNetCount` reads every source once per decision, filters in
  memory, reads the text of each file no more than once (same limits as search), counts identical plans once, and
  stops when the sheet closes. Above 10 words it no longer searches subsets (a change then asks a follow-up
  question); 10 is the largest needed by the lab cases. How the app counts: a change only in the folder itself
  (the lab does not count recursively there either, `phase0.execute`: `tree.by_folder`), “Show” below it, without
  hidden folders and `Android/` except `media`, text only in plain-text files, duplicates only for changes. Measured
  with this app counting method on the lab phone, 5 of the 334 Prompt C cases differ (Dev 3/224, blind test 2 1/50,
  blind test 3 1/60), all “Show” with a content word that, in the lab, occurred only in the text of a PDF or Office
  document (the app reads only the name there); no change differs.
  If the net drops words, the preview states this (“I found nothing with “telekom” and “invoice” together …”), as
  does the list; likewise for a mismatched count (“You said 3, but I found 5”). The words are shown as the user typed
  them (the net calculates with folded word stems); if the user removes a filter chip, the hint disappears. Known
  limit: The 200 MB of text applies to all counts for one decision together; the subsequent preview gets a new 200 MB.
- **Follow-up question:** friendly question in the sheet (“Where should the files go? …”), the typed command
  remains and can be extended. **Refusal:** hint card as for the memory sentences (ZIP, convert, rename, share,
  open, restore, edit, previous commands). Plans that make changes go through the same validation, preview, and
  confirmation as before (deletion word, protected folders, second confirmation); folders arrive as paths from
  the net (`CommandCheck.check(paths = true)`).
- **Calendar** (lab clock Sunday 15.11.2026): “last week” = 02.–08.11. (Mon–Sun of the previous week), “this week”
  from Monday, “this month” from the 1st, “last month” = October: as specified. Deviations of the frozen rules,
  unchanged: “in the last 7 days” begins at midnight on 08.11. (7 days plus today); the code does not read
  “last 7 days” without “the” at all.
- **Oddities in the Python reference, not “improved”:** An unreadable date (“on 31.2.”) causes rules2/3 to fail
  with an error; the app then asks a follow-up question. An unreadable model size (“over a lot”) asks using the text
  for time information (reason `vague_time`).
- **Developer build:** `DebugAiActivity --es design today|kr|guarded|tuned` selects the design for real commands;
  supplied model responses (`--es answer`) pass through Guarded/Tuned when one of them is selected.

## Open

- Older device (S21/Exynos 2100) not measured: the device is currently unavailable.
- Measure the shortened system prompt (accuracy + time).
- Resolve folder names against real folders (Download/Downloads, Musik/Music).
