# Quality reports

One file per release, written by `python3 utils/quality-report.py <version>` once the tag exists (#449).

The upper part is generated: the commit, every CI workflow that ran for it with the result of each job, the number of
unit tests that ran (printed by the CI's test job) and the Google Play build with its install check. The lower part,
after the line `HAND`, is kept by hand and survives a regeneration: the devices and Android versions the release was
looked at on, what was done there, the result, and what was **not** checked.

The numbers in the README come from the sources (`utils/readme/generate.py`), not from here: this report says what
ran for one release, the README what the repository holds.
