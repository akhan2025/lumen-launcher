# First versus subsequent wallpaper selection evidence (#22, #13)

The existing optimized Home benchmark records an observed wallpaper workload
separately from observer-free frame measurements. The four requests in each
fresh fixture process are Coast, Alpine, Coast, Alpine. Pooling all four
draw observations in a single median obscures the first change after launch.
The selection observer measures request to first Compose draw recording, not
input to physical screen presentation. A first selection is not a cold
Activity launch; subsequent selections are not proven cache hits.

Review a downloaded synthetic emulator `results.json` artifact offline:

```sh
python3 scripts/benchmark/wallpaper_cold_warm.py results.json \
  --baseline-sha <full-recorded-baseline-sha> \
  --candidate-sha <full-recorded-candidate-sha> > selection-evidence.json
python3 -m unittest discover -s scripts/benchmark -p 'test_wallpaper_cold_warm.py'
```

Supply multiple reports only if they compare the same exact SHA pair on the
same declared device configuration. The reviewer validates the ordered
serialized four observations in each repetition, counts, summary consistency,
source identity, and observer isolation. The original benchmark parser sorts
draws by revision, so this cannot reconstruct raw callback arrival order.
Missing or malformed data yields explicit incomplete status / exit 2;
partial reports are never pooled. Duplicate report input is rejected.

Use `--allow-aa` with the same full SHA for both arms only when the report was
actually generated with the same source in both benchmark archives. The
verifier does not produce an A/A benchmark itself. For such reports the
paired per-report median-delta range by preset is descriptive noise-floor
evidence, not a confidence interval or hard CI threshold. Keep repeated AB and
BA install orders on disposable emulators; do not infer CPU or GPU bottlenecks
from this report.

## Actual existing evidence

Matched-main #42 run [51257935002](https://github.com/akhan2025/lumen-launcher/actions/runs/51257935002)
(d9dba54 to bc6ecc4) — median milliseconds per selection phase, from 3 first
and 9 subsequent observations for each layout/version:

| Layout | Baseline first / later | Candidate first / later |
| --- | ---: | ---: |
| Gallery | 81.55 / 31.11 | 73.22 / 30.05 |
| Cinema | 91.94 / 25.27 | 89.06 / 26.33 |
| Essential | 70.72 / 30.68 | 72.46 / 29.70 |

The same first-change gap occurs in [51251214588](https://github.com/akhan2025/lumen-launcher/actions/runs/51251214588)
and [51259077505](https://github.com/akhan2025/lumen-launcher/actions/runs/51259077505).
The latter compares an older baseline, not an isolated change. The same
d9dba54 baseline's observer-free Essential wallpaper median run p95
moves from 61 ms to 48 ms across runs, so individual layout p95 changes
cannot alone establish a reproducible regression or improvement.

Next: gather phase-separated source validation, decode-lock wait, native
decode/grade and publication/draw measurements in an opt-in synthetic
workload, preserving the observer-free frame runs and existing appearance.
Establish an A/A noise floor and repeated counterbalanced A/B evidence before
production changes. Require complete draw observations, report first/later
latency and memory, and leave physical display latency unclaimed.
