# Ordo translations

English in `app/src/main/res/values` is the source. Run from the repository root with Python 3.10+
on Linux. The CLI must be signed in at `~/codex-neu/node_modules/.bin/codex`. No Gradle or device is needed.
`languages.py` lists the six batches. `languages.tsv` fixes the tone and terms for the additional locales
using the existing Material Files labels. `pt` is Brazilian Portuguese, `pt-rPT` is European Portuguese,
`iw` is Hebrew, `nb` is Norwegian Bokmål and `id` maps to `values-in`.

## Batch run

The external `band.sh` wrapper sets the working directory, status log and lock. Its default work folder is
`build/sprachband`. Set `ORDO_TRANSLATIONS_WORK` to an absolute, persistent location before the first run
to keep progress across build cleanups. Use the same location and worktree for all subsequent commands.

```sh
bash /tmp/ordo-funk/sprachen/band.sh --probe
bash /tmp/ordo-funk/sprachen/band.sh
```

The probe uses a separate copy of the Turkish and Arabic resources and 20 keys per locale.
The second command processes all six batches in order. Add `--batch 3` to process only batch 3.
The same Python entry point is available as `python3 utils/translations/band.py`. Use a separate work
directory for a direct Python probe. The wrapper handles this automatically.

Each batch gets a `batch-N` directory. Up to four Codex processes translate missing or invalid entries,
including missing plural categories. Only failures are retried, at most twice. CLI failures stop the run.
A quota error exits with 75. See `stand.md` and rerun the same command after resolving the error.
Input and validated output packages survive a restart. Changed sources require a new working directory.

A second pass reads every translation, including inherited strings. Its suggestions stay in `findings`.
The original location of each existing resource is preserved. New strings and arrays go to
`ordo_translations.xml`, new plurals to `ordo_plurals.xml`. All languages are checked before publication.
Each file is replaced atomically. If interrupted between files, the next run finishes `install.json`
without calling the model again. Only `ready` signals completion of this stage.

## Independent review

The final reviewer uses `audit` for sensitive texts, reported issues and a stable random sample of 100
other keys per language. With more than five faulty sample keys, run another independent read of that
locale and adjudicate its findings. Use these commands for batch 1 and Turkish, for example.

```sh
bash /tmp/ordo-funk/sprachen/band.sh --batch 1 --recheck tr
bash /tmp/ordo-funk/sprachen/band.sh --batch 1 --verify
# Only after final review of all four languages
bash /tmp/ordo-funk/sprachen/band.sh --batch 1 --approve
```

`complete.txt` is the shared list for StringTranslationsTest and PluralTranslationsTest. Approval adds one
line and an `approved` marker. Only after all planned languages are approved, run
`python3 utils/readme/generate.py` for the interface count in the READMEs and command guides.

## Later additions to approved languages

```sh
export ORDO_TRANSLATIONS_WORK=$(mktemp -d)
python3 utils/translations/extract.py
for c in "$ORDO_TRANSLATIONS_WORK"/in/*.json; do
    test -f "$c" || continue
    python3 utils/translations/translate.py "$(basename "$c" .json)" codex || exit 1
done
python3 utils/translations/assemble.py
```

Quantities in `quantities.txt` follow [Unicode CLDR 49 cardinal rules](https://www.unicode.org/cldr/charts/49/supplemental/language_plural_rules.html).
Regenerate them with `python3 utils/translations/languages.py /path/to/common/supplemental/plurals.xml`
from a [CLDR checkout](https://github.com/unicode-org/cldr/blob/release-49/common/supplemental/plurals.xml).
Keep executable commands, onboarding examples and the example fragments in clarification prompts in English.
In RTL locales use words for transformations and preserve logical argument order. Physical audio channels,
crop edges and fixed gestures keep their actual direction. In `ai_net_and` Android's outer quotes preserve
the spaces. Test the tools offline with `python3 -m unittest discover -s utils/translations`.
