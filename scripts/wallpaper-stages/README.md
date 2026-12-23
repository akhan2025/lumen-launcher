# Wallpaper stage evidence (#13)

The comparative #42 evidence found a slower first requested wallpaper draw than subsequent alternating selections. It cannot by itself distinguish source identity checks, bitmap decoding, grading, cache routing, dispatch, or Compose drawing. This separate diagnostic is meant to establish those costs before changing bitmap quality, memory retention, or rotation behavior.

The dedicated workflow starts a disposable emulator and builds a single release-mode APK in a Git archive. The ordinary fixture seeds synthetic JPEGs; `wallpaper_stages.py` adds stage probes only to that prepared archive. There are no production source edits or persistent benchmark instrumentation. The fixture receives Coast → Alpine → Coast → Alpine, three fresh processes per layout. This is a first **requested selection** within an already displayed Alpine scene, not a cold app/wallpaper startup.

The artifact contains validated per-revision cache paths, durations for source identity check, mutex wait, native image decode, grade and source recheck (only applicable stages), publication to first Compose draw, and unattributed pre-publication time. The residual includes dispatch, unmeasured code and diagnostic overhead; it is not a measurement of any one cause. First draw is CPU-side, not GPU presentation. Android's filesystem cache may be warm. No raw logs, image files, APKs or signing keys are retained.

Run host tests with `python3 -m unittest discover -s scripts/wallpaper-stages -p 'test_*.py'`. Run device measurements via the dedicated GitHub Actions workflow; never use a physical device or personalized photos.

Interpret each layout's first miss and later hits independently. Prioritize the largest measured stage, then repeat with the unchanged comparative frame harness to validate any proposed production optimization. This is diagnostic evidence, not a claimed performance improvement or a change to the existing primary comparative benchmark.
