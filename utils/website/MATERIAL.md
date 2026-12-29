# Before and after, made in Ordo 1.4.0 on a phone
The source pictures were generated. Everyone pictured is fictional. Ordo's picture editor produced the edited versions.

| Files | Size | What was done in the app |
| --- | --- | --- |
| face-before.jpg, face-after.jpg | 1086 x 1448 | Tool "Nur ein Teil" ("Only a part"): two circles on the face (exposure +1.6 with a little warmth, +0.75), a brush over neck and shirt (+0.95), a brush over the hair (+0.55). First circle: centre 54.5 % / 30 %, radius 23.5 % of the width, 28.5 % of the height, turned by -4 degrees, soft edge 60 %. No AI involved. |
| object-before.jpg, object-after.jpg, object-mask.png | 1448 x 1086 | AI "Objekt entfernen" ("Remove object"): cone and bin with their shadows painted over with the finger, then "Entfernen". The mask is what was painted. |
| subject-before.jpg, subject-after.webp (transparent) | 1086 x 1448 | AI "Hintergrund entfernen" ("Remove background"): one tap, nothing corrected by hand. On a tablet with enough memory Ordo offers the larger model (183 MB), on smaller phones the 4.6 MB one. |
| detail-small.jpg, detail-x4.jpg | 362 x 272, 1448 x 1088 | AI "Vergrößern ×4" ("Enlarge ×4"). Show the small one enlarged smoothly (as any viewer does), not as coarse blocks. |
| spots-before.jpg, spots-after.jpg | 1086 x 1448 | "Flecken weg" ("Spots away"): six dust spots, one tap each. The spots were put into the source picture on purpose. No AI model. |

## Tap to select and Auto

The tap demo places two controls at the recorded fractions of the original photograph. The light follows the alpha of the transparent Ordo export. The first tap reveals the light on the side nearest that point, with a soft boundary halfway to the second point. This intermediate highlight is a website cue. The second tap reveals the complete cut-out. Choose Original below the photo to start again. The same three choices work with arrow keys and without JavaScript.

Auto blends the two photographs for 1.6 seconds. Holding the photo reveals the original without restarting the transition. Space works on the focused photo, and JavaScript also supports holding Enter. With reduced motion all steps change immediately.

The exports were supplied on 29 December 2026 from a Galaxy S21 Ultra. The 1086 × 1448 dog photograph received taps on the head and tail at (0.642, 0.311) and (0.172, 0.725). The cut-out retains the small patches of leaves in Ordo’s actual alpha channel. Auto starts with a low-contrast, underexposed picture of a kingfisher and ends with the unmodified 1448 × 1086 Ordo export.

### Refresh the exports

Place either complete set, or both, in `utils/website/material/`.

- Tap needs `tap-original.jpg`, a full-frame `tap-cut.png` with an alpha channel and `tap-points.json` with two distinct points in tap order. Each pair is the fraction across from the left and down from the top. The format is `[[x1,y1],[x2,y2]]` with values between zero and one.
- Auto needs `auto-before.jpg` and `auto-after.jpg` exported with the same dimensions and orientation.

From the repository root, run the following commands.

```sh
python3 utils/website/import_edits.py
python3 utils/website/generate_site.py
python3 utils/website/generate_site.py --check
python3 utils/website/check.py
```

The import checks file headers, image end markers, matching dimensions, the PNG alpha format and the point coordinates before copying the files unchanged to `docs/media/edit/`. The generator and its checks read the published directory. Inspect the two marks on the actual subject and compare the resting results against the exports in both languages.

The app's model downloads are approximately 4.6 MB or 183 MB for background removal, 33 MB for tap selection, 14 MB or 104 MB for object removal and 2.5 MB for enlargement. Auto and spot removal work without a model download.

## AI commands

**ai-sheet-de.png, ai-sheet-en.png** (1080 x 2040): the AI command sheet as it looks today (dark ground #17181B, cards #232427, orb with a blue-green rim). The picture used until now, docs/screenshots/*/new/ai.png and everything made from it, is outdated and
must not appear on any page. The live sheet on Home and the AI page follows this look exactly.
