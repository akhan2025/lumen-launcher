# Testing

## Host/build checks

Run the migration tests without any real ADB connection:

```sh
bash scripts/tests/test-launcher.sh
python3 scripts/tests/verify_manifest.py --source-only app/src/main/AndroidManifest.xml
python3 scripts/tests/verify_manifest_cases.py
python3 -m unittest discover -s scripts/tests -p test_wallpaper_pack.py
```

With the Android SDK configured:

```sh
./gradlew --no-daemon :app:testDebugUnitTest :app:verifyDebugManifest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

The included Compose instrumentation suite can be executed on a compatible Android TV emulator or owned, authorized TV targeting the debug test APK. Building an instrumentation APK does not execute its tests. Record the device and results separately if you run them.

### Fast offline domain smoke test

With JDK 17 and a verified Gradle distribution already unpacked, run:

```sh
scripts/tests/test-pure-kotlin.sh /path/to/gradle-8.9/lib
```

This uses the embedded Kotlin compiler and JUnit to discover domain tests and
exercise selected pure app, preference, navigation, playback and layout rules.
It does not start Gradle, install dependencies, use ADB or need an Android SDK.
It deliberately excludes Android-dependent and coroutine/ViewModel tests;
the real Gradle build, lint and isolated emulator suite remain authoritative.

## Multi-preset design checks

The same logical D-pad graph defines visual row order and focus targets. Use
`Settings → Home layout` to switch between presets; the selected layout must
persist while all other preferences stay intact.

- **Gallery:** initial focus on the first Favorite or All apps. Up reaches
  Change scene, then fixed HDMI/Settings; Down reaches the next available row.
- **Cinema:** when Watch Next has a real program, initial focus is Resume on the
  feature. Details and resume use the published program. Verify that losing
  provider data falls back safely to the photo masthead and Favorites.
- **Essential:** initial focus on Favorites, with Left at the first item moving
  to the fixed sidebar. Right returns to the associated row, including row
  history. Home returns to the top, All apps opens the app grid, Watch next
  jumps to real programs (or an explicit empty panel), and Personalize opens
  Settings. Up/Down inside the sidebar never scrolls the body.
- **All modes:** verify rapid D-pad reversals, empty/long lists, fixed header
  and sidebar geometry, correct focus on Back, and no page movement for a
  wholly visible horizontal target. Provider art retains its aspect and
  progress is shown only for valid metadata. Test photo selection using tiny
  synthetic JPEG fixtures on a dedicated emulator only.

Pure unit tests exercise row reachability across missing-content combinations,
valid preset IDs, playback rules, panel focus and dimensions at compact and
large viewports. Instrumentation tests cover actual Compose focus/selection,
layout switching and dialogs. Compilation of these tests is not execution.
For runtime validation, inspect screenshots and run the instrumentation suite
on an explicitly authorized Android TV AVD; use the physical acceptance process
for hardware-specific behavior and performance. Do not install or send input
on a physical TV during development without separate authorization.

For local builds, configure a JDK 17, SDK platform 35 and build-tools 34.0.0,
then run the build gate above. It performs no ADB commands and does not need an
emulator or television.

## Physical acceptance

Use the [install and recovery process](installation.md) on a supported/known TV. Before claiming support for another device or firmware, confirm:

- Safe margins, focus visibility and fast directional movement in all rows and settings; return from app launches and application menus.
- Layout selection, favorites, hiding/unhiding, pins and wallpaper persistence through app restarts.
- Available Watch Next demonstrates correct program launch and progress; missing provider data/artwork degrades gracefully.
- HDMI shortcut behavior, TV settings, physical remote Home/Back/Input, voice search, casting and AirPlay (if supported by the hardware).
- Actual Home dispatch from outside Lumen, including after reboot, and successful restoration of the prior Home and accessibility settings.

For repeatable performance measurements on an explicitly enrolled TV (without publishing its hardware identifiers):

```sh
scripts/test-device.sh --build-label 'release-equivalent, COMMIT' --output /path/to/private-new-output-directory
```

Use an optimized build signed with the same key as the installed build. The script sends remote input and records cold launches, memory, and frames. Treat its results as hardware-specific; they are not universal performance guarantees. Never commit its raw device files or logs.

### Comparative layout benchmark

The [Android TV comparative benchmark](../.github/workflows/android-tv-benchmark.yml)
runs on one disposable 1080p/API 34 Android TV emulator with software GPU rendering.
It compares the pinned merged optimized revision (or a selected historical
baseline) against the current Gallery, Cinema and Essential layouts, using
minified release builds and ART speed
compilation. The normal launcher activity is unchanged; a synthetic fixture
activity is injected only into disposable source archives. The signed fixture APKs
are deliberately not distributed. **Never use this harness on a real television.**

- Five process-cold launches after warm-up (Android's `am start -W TotalTime`,
  not device boot time or a fully populated UI readiness metric).
- Three runs each of 32 horizontal keys, 20 vertical keys and four wallpaper
  selections using identical 16-app, 12-program and 2-JPEG fixture data.
- Android HWUI frame counts, jank percentage, median per-run frame-time
  percentiles, per-run p95 ranges and settled process PSS. A UI accessibility
  preflight checks that fixture tiles appear and reports whether two distinct,
  uniquely identified focused app tiles can be observed. A checked patch to
  each disposable archive's FocusTile callback reports actual gain/loss events
  only for the explicitly enabled synthetic preflight. Filtered, current-
  process events establish the current focus rather than assuming the newest
  log line is still active. This probe is not in production source, and no
  callback is enabled for the measured workloads. UIAutomator evidence is
  retained as a fallback: a unique descendant label or an exactly matching
  labeled node bounding box may identify an otherwise unlabeled focus node;
  an ambiguous row or window does not.
- Download `lumen-benchmark-results/results.json` from the workflow artifacts for
  individual samples and commit identifiers. MainActivity's startup is measured
  for default settings; fixture cold start includes synthetic image preparation.

The virtual GPU, CI scheduling, simple synthetic images and lack of the Bravia's
hardware/real providers limit absolute conclusions. Compare relative results on
the same run; do not treat these numbers as Sony TV performance or a merge gate
without a subsequent real-device validation. Jank percentage uses total counted
HWUI frames, not input events; percentiles are not pooled across runs.

### Comparing an optimization against an approved layout

The comparative workflow defaults to the merged optimized-layout source commit
`61f4dba6665ee6f83652134cce009fd83d838c18`, running Gallery, Cinema and
Essential **on both revisions**. Manual workflow dispatch can select the validated personal-exhibition base
(`ambient-base`, `d9dba54`) for testing Home overhead with idle and schedule
features left at their default Off settings. It can still select
`approved` (`1dda2536cd16fcd4477514e07f95255b3a9421fd`) or the original
`legacy` main comparison. Matched layout groups run adjacent, alternating
which APK goes first per layout. Each group is reinstalled, cleared and ART
speed-compiled; the default MainActivity cold-start samples are collected
once per revision. This reduces run-order and cross-layout state confounding,
but it is not full randomization or hardware measurement. The result includes
the actual layout order, per-run samples, min/max p95 and partially completed
groups.

When a revision exposes the optional first-draw hook, a **separate**
`wallpaper_timing` workload explicitly enables it and records request-to-first-
Compose-draw latency for four explicit wallpaper revisions per run. This uses
a monotonic clock, matches the requested wallpaper/revision, and counts missing
observations instead of substituting zero. The primary horizontal, vertical
and wallpaper frame-time workloads never enable the benchmark observer. The
timing workload also reports HWUI data, useful as an indicative check on
instrumentation overhead, but the two workloads run at different times and
are not a randomized observer-effect experiment.

The hook is present in the optimized baseline, allowing a matched timing
comparison by default. The older approved and legacy baselines remain
comparable for HWUI and memory only. Request-to-first-Compose-draw measures
the first recorded draw of the new image, **not** physical display
presentation, nor the user-to-intent dispatch delay.
For physical presentation and process/system bottleneck diagnosis, use
[Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline)
on an explicitly authorized device. The fixture is injected only into temporary
source archives; no app analytics, private wallpapers, or raw device logs are
uploaded.

### P1 source hypotheses

Scene previews and the wallpaper picker share a bounded 2 MiB thumbnail cache.
Their decoder is now coroutine-gated: simultaneous requests reuse a successful
decode, file identity is checked inside the gate and after decode, and canceled
requests cannot publish stale pixels. Serializing small decodes trades some
parallel thumbnail throughput for bounded in-flight allocation and a lower
risk of overlapping work during launcher wallpaper loading. Full-size home
wallpapers use their existing independent bounded decoder so a preview queue
cannot block a requested backdrop. Tile edges keep their static cached draw
modifier across unrelated parent composition changes, retaining identical
focus behavior and visual treatment.

These are source-level changes, not demonstrated frame-time improvements.
The earlier sequential software-rendered comparison (run 50966374605,
approved to optimized) had mixed results and a candidate-only timing hook.
Keep performance issues open until the comparative workflow and native
focus tests have been reviewed; use physical acceptance before making
hardware claims.

### Ambient exhibition microbenchmark (disposable emulator)

The opt-in `AmbientBenchmarkTest` evaluates the production Ambient Experience
composable with a generated, app-private 49-entry catalog (six encoded
2560×1440 synthetic variants, each with a 320×180 thumbnail). It runs one
unreported warm-up and five repetitions. Each repetition measures direct
library opening (excluding Home navigation), six actual D-pad focus moves,
first artwork from All, three next and three previous artworks, and returning
to a focused library with all five previews. It records 75 measured timings
plus 15 warm-up timings; no arbitrary pass/fail performance limit is imposed.

The normal regression suite skips this benchmark unless explicitly enabled.
On the disposable, independently verified CI emulator only, invoke the
instrumentation class with `-e lumenAmbientBenchmark true`; retrieve
`lumen-ambient-benchmark/summary.json` from the app's external files directory.
Validate the raw report offline with:

```sh
python3 scripts/benchmark/ambient_report.py path/to/summary.json
python3 -m unittest discover -s scripts/benchmark -p 'test_ambient_report.py'
```

The validator fails missing, duplicate, wrong-target or incomplete samples.
It reports the median, nearest-rank p95 and range of each metric. For
small per-repetition groups, p95 is often the maximum; treat this as
descriptive evidence, not a tail-latency estimate. Durations are actual
elapsed wall-clock time through key dispatch and observed expected Compose
semantics (including test synchronization/polling overhead); decoded artwork
has been published to the UI, but physical frame presentation is not measured.
Optional Android gfxinfo counters are process-wide over the measured cycles,
including activity and dialog frames; they cannot be attributed to an
individual photo. The fixture's encoded content is synthetic, not
representative of every real JPEG. Debug emulator results are not proof of a
performance improvement or Bravia hardware latency.

The test refuses non-emulator hardware and pre-existing catalog/wallpaper
assets, stages only known synthetic fixture filenames, then removes only
its own files. The one JSON report remains, and the benchmark refuses to
overwrite an earlier summary. Do not run it against a personal gallery or
physical TV. Use a fresh disposable instance or explicitly archive/remove
the generated benchmark summary before repeating. No gallery photographs,
screenshots or viewing data are written to benchmark evidence.

For fast persistence debugging, manually dispatch the native review workflow
with `review_scope=ambient-store`. It still builds the native APKs and uses a
disposable TV emulator, but runs only the ambient preference/codec tests. The
default `full` scope, required for full runtime acceptance, covers all tests,
paired viewport routes, synthetic screenshots and the ambient benchmark.

### Optional remote focus-to-outline diagnostic (#22)

The **Android TV focused outline timing** workflow is independent of the usual
HWUI frame-time benchmark. It builds two optimized, disposable source archives
with the same checked synthetic patch to `FocusTile` and the fixture Activity.
No focus-timing code enters the normal launcher build or the main comparative
benchmark. The two separate runner jobs alternate layout install order; each
layout group has a warmup and three fresh fixture runs.

The fixture intercepts a settled D-pad key's Activity dispatch, identifies the
actual Compose tile-focus gain, and records the first subsequent draw of that
focused tile's outline. It does not claim remote hardware input latency, full
screen presentation, or display-panel timing. The expected route repeats
Right/Left between the first two favorites and Down/Down/Up/Up through the
known lower rails, with 800 ms between keys; this is distinct from rapid
key-repeat behavior. The Cinema setup navigation is excluded before arming.

Each run requires 18 exact source/target transitions, positive monotonic
timestamps, a unique start and draw per sequence, and final focus restoration.
Missing or mismatched samples are preserved as incomplete evidence, not
invented timings. The output reports dispatch-to-gain, gain-to-outline, and
dispatch-to-outline medians, nearest-rank p95 and ranges by direction with all
individual samples. Compare across the jobs before proposing a production
change. A small p95 delta on a software-rendered emulator is not enough to
claim a speedup, and these diagnostics cannot be pooled with the unobserved
primary HWUI metrics.

The dedicated workflow uses GitHub's PR base SHA or the fixed validated main
revision on manual dispatch, isolated synthetic fixtures and emulator guard.
Only aggregate fixture labels/timings are uploaded, not raw logs, APKs,
private artwork or physical-TV identifiers. PRs touching the home reveal or
navigation implementation also trigger this paired comparison.

The distance-bounded vertical reveal candidate preserves eased motion but
shortens the wait before focus can settle on a fully visible target: 90–140 ms
for a nonzero reveal instead of a fixed 180 ms. The allowed scroll distance,
initial HOME snap, horizontal reveal, fixed header, focus restoration and repeat
handling remain unchanged. Unit tests verify the viewport-relative time budget;
the native HomeScreen suite covers rapid reversals, latest activation and
viewport/header stability. The shorter tween deliberately trades some animation
duration for responsiveness; no performance improvement is established until
paired timing results and native visual/focus checks are reviewed.
