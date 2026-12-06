# Report: r105 e2e suites, fixes after the first Tab S9 Ultra run (test faults only, no app code)

Nothing was run on a device. Checked here: `bash -n e2e/*.sh` (all fine) and `python3 e2e/test_scripts.py`
(35 tests, OK). The new `ui.py` parser was run on a dump with `&quot;` and one with raw quotes (both give the title
with its quotes). `type_name` was run against a mocked field ("  spaced. txt  " becomes "  spaced.txt  ").

## Fixes
- A) `e2e/lib.sh` `ime_off` (~l.398): no more Escape (keyevent 111). Back only while `mInputShown=true`, then
  `button1|button2` must still exist, else "ime_off: ... the dialog is gone" on stderr. `mv_ime_hide` now calls `ime_off`
  (move-conflict). `e2e/archive-roundtrip.sh:35` `hide_ime` calls `ime_off`. create-new, rename-file, rename-batch use
  `ime_off` unchanged and get the fix through lib. Other Escape uses (apps-overview was changed; backup-restore.sh:48,
  folder-color.sh:155, music-library.sh:255, share-open-with.sh:147, text-editor-atomic-save.sh:53) are NOT changed:
  they were not in the findings.
- B) `e2e/ui.py:35` regex replaced by `parse_nodes` (ElementTree, same tuple/output format; zero-width spaces still
  removed). If the XML is not well-formed (raw quote in an attribute) a looser regex on the fixed attribute order is used.
- C) `e2e/apps-overview.sh`: real package name typed (`search_apps`, read back from `search_src_text`); show-system
  check by searching `com.android.settings` (row `descriptionText` appears/disappears with the toggle, both directions,
  independent of the start state); `tap_app_row` filters by search then taps the row; `close_search` uses Back, no Escape.
- D) `e2e/archive-roundtrip.sh`: `type_name` always clears the prefilled name (`type_name ""` = empty case), spaces as
  `%s%s%s`, new `fresh_dialog` reopens the dialog before each refusal case (spaces, slash, existing name, cancel).
- E) `e2e/lib.sh` new `type_name TEXT [ID]`: types, reads the field with `edit_text`, deletes a space the keyboard added
  (HOME, RIGHT x n, DEL), fails if the field still differs. `e2e/create-new.sh`: used for every name with a dot.
  The same keyboard may bite rename-file/rename-batch: not changed.
- F) `e2e/lib.sh` new `shows_number N` (separators . , space NBSP NNBSP); `e2e/file-properties.sh:104` uses it.
  `:160` now `grep -qiE`. Extra: `:149` was `check ... ui texts | grep -q`, a pipe that made the check always pass; now `eval`.
- G) `e2e/move-to-picker.sh` (~l.47): tap "Schließen|Close" if present, then Back up to 8 times while `action_open` shows.
- H) `e2e/open-apk-file.sh`: `MSG` removed; `apk_dialog` = `message` view + buttons 1, 2, 3 (Install, View, Cancel) by id.
- I) `e2e/player-delete.sh`: `session_title`/`title_is` read `description=` from `dumpsys media_session`; replaces the three
  `ui has "$t1|t2|t3"` title checks. The menu taps still use UI dumps.
- J) `e2e/sort-view.sh:81` `shape()`: columns = distinct x1 of `itemLayout` nodes in the first row (y1 within 10 px of the
  minimum), height from the same nodes.

Known real app bugs are untouched and stay failing (trash double-tap error dialog, menuButton description, empty archive name).

## Not verified / unsure
- Back on the Samsung keyboard: assumed to close only the keyboard. If `mInputShown` is stale, Back would cancel the dialog.
- The `search_src_text` id and `descriptionText` rows of the apps list (id taken from other suites / existing script).
- That `com.android.settings` is a package name on the device (Samsung: yes) and that the default is system apps hidden.
- `Schließen|Close` in the picker may not exist (then Back is used).
- Whether the media session description contains the file name (WAV without tags: assumed; video: assumed the file name).
- The apps search type-in may still get a space from the Samsung keyboard; `type_name` repairs it, else the check fails loudly.
- `input keyevent` with many keycodes in one call (type_name) needs a device that accepts several; API 24+ does.
