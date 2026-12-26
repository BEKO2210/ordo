# Ordo's translations

Ordo brings its texts in Bengali, French, Hindi, Indonesian, Japanese, Portuguese, Russian and Spanish itself
(`app/src/main/res/values-*/ordo_translations.xml`, plurals in `ordo_plurals.xml`). They are machine-translated
with a fixed glossary per language and checked line by line; no native speaker has read them. English is the source.

A new text has to be translated before the tests pass (`StringTranslationsTest`, `PluralTranslationsTest`):

```sh
export ORDO_TRANSLATIONS_WORK=$(mktemp -d)     # chunks and answers, outside the sources
python3 utils/translations/extract.py           # empties the work folder, then: what is missing, per language
for c in "$ORDO_TRANSLATIONS_WORK"/in/*.json; do python3 utils/translations/translate.py "$(basename "$c" .json)" codex; done
python3 utils/translations/assemble.py          # merges the checked answers into ordo_translations.xml
```

`translate.py <chunk> agy|codex` asks a command-line model and keeps only answers that pass the checks: the same
placeholders and tags as the source, Android escaping, the same number of array items. Run it again to fill gaps.
Texts whose quotes keep spaces (`" and "`) fail the quote check by design and are filled in by hand in the work
folder's `out/<chunk>.json`.

The tools cover strings and string arrays. A new **plural** is written by hand into each language's
`ordo_plurals.xml` with the quantities that language tells apart: `other` for Indonesian and Japanese, `one` and
`other` for Bengali and Hindi, `one`, `many`, `other` for French, Portuguese and Spanish, `one`, `few`, `many`, `other` for Russian.

Texts the command reader executes stay English in these languages, because it reads German and English only: the
example commands (`ai_examples`, `ai_examples_preview`) and the two clean-up commands of the storage analysis.
`assemble.py` writes them so, and `StringTranslationsTest` checks it.
