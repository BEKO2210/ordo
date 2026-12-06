# visual-tour.sh fixes (Tab S9 Ultra, 88/100)

Evidence: farm logs and UI dumps in `~/ordo-farm/q104tourt/{logs,fail}/visual-tour-*-tab*`. Nothing run on a device.

| Failing check | Cause (from dump) | Fix |
|---|---|---|
| rowmenu / sort-sheet / app-detail "picture saved" | `ordo_front` (lib.sh) accepted only `mCurrentFocus=... <pkg>/`. Popup menus and sheets of Ordo hold the focus as `PopupWindow:<hash>`, so `screenshot` said "SKIP shot (not Ordo)". The opens checks passed (dumps show the menu items). | lib.sh: also accept `PopupWindow:` focus while Ordo is the resumed activity and no keyguard shows. |
| properties opens | `ui tap menuButton` hit the first row, tour-clip.mp4 (sorts first), not tour-note.txt; and the label "Zuletzt geändert" is not a node text (dump shows only tabs Allgemein/Berechtigungen/Video/Prüfsummen). | New `row_menu` (as in share-open-with.sh) taps the menu button in the row of tour-note.txt; check is the tabs `Allgemein\|Basic` and `Prüfsummen\|Checksums`. |
| image-viewer opens | Viewer hides toolbar/bars; UI dump was empty (1 byte), so `ui see tour-picture.png` could not match. | Check is the viewer activity in front (`wait_on`) plus 1.5 s; no UI dump. |
| text-editor opens | The EditText node's text is the whole multi-line file, an exact match on line 1 cannot succeed. | `ui see textEdit` (id from text_editor_fragment.xml). |

Ids confirmed: `action_view_sort` (menu/file_list.xml:23), `unlockButton` (vault_fragment.xml:111) and `sd_main_fab` (speed-dial library id, not in app res; both passed on the device).

## Checks
`bash -n e2e/visual-tour.sh e2e/lib.sh` OK; `python3 e2e/test_scripts.py`: Ran 35 tests, OK.

## Not verified / open
- That the popup's focus string is exactly `PopupWindow:` on One UI 6+ (inferred from AOSP window titles, no dumpsys output in the logs). If "picture saved" still fails for those three, send `dumpsys window | grep mCurrentFocus` with the menu open.
- English labels "Basic"/"Checksums" are from values/strings.xml, not run.
- Pre-existing, not changed: lib.sh `check` returns the status of `fail` (always 0), so `if check ...` in `screen()` always takes the picture, even after a failed "opens" (visible in the log: "FAIL properties opens" then "PASS properties picture saved").
