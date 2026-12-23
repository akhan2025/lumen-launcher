# Synthetic ambient stage evidence (#36), wallpaper evidence (#13)

## What the wallpaper stage artifact actually says

[Run 51370562561](https://github.com/akhan2025/lumen-launcher/actions/runs/51370562561), artifact `lumen-wallpaper-stage-results` (17679816304), exact source 5f315c29fcfd95de6b9e91d6d9d9e2086b1e882e, API 34 x86 1920×1080@320dpi emulator. Downloaded the small synthetic JSON and reviewed all nine runs/36 request-to-first-draw observations. Every first requested selection was a cache miss, all 27 later selections hit the previous-image cache. Median milliseconds (three misses and nine subsequent hits per preset):

| Preset | Miss request→draw (range) | Previous hit request→draw | Miss native decode | Miss grade | Miss lock wait | Miss source check |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Cinema | 147.5 (90.9–200.8) | 34.6 | 76.5 | 31.6 | .01 | .52 |
| Essential | 73.7 (66.6–84.6) | 29.5 | 26.91 | 23.39 | .01 | .55 |
| Gallery | 87.3 (87.1–90.0) | 27.5 | 46.03 | 13.48 | .01 | .49 |

The native decode stage is largest of the measured miss stages in each layout, with grading also substantial. The mutex and initial source check are not the main measured miss costs. First requested selection is not cold startup. This is only three misses/layout, software renderer, synthetic JPEGs, CPU-side Compose first draw, no A/B or physical presentation. Do not weaken source validation or enlarge the bounded cache on this evidence. Do not presume lowering bitmap quality would maintain the approved appearance. Next isolate a candidate in the decode/grade path with pixel/crop/color validation (especially Essential sRGB and LOW_RAM output differences), matched repeated stage and observer-free comparative benchmarks, and PSS before accepting any production change.

## Stage diagnostic for ambient entry and return

This independent workflow uses an exact Git archive and temporarily instruments existing Kotlin sources **only inside that scratch archive**. The ordinary checkout, APK sources, permissions, thumbnail policy, and runtime behavior are unchanged. It reuses the opt-in `AmbientBenchmarkTest#measureSyntheticCatalogNavigationAndTransitions` journey (49 2560×1440 entries, six encoded variants, five representative previews, one excluded warm-up and five measured cycles). No physical device, user files, credentials, real art, or persistent observer. Exact source patch anchors fail closed if sources change.

Measured stages: legacy file/header discovery, manifest read+parse, catalog file/header checks, original content verification, original decode-bounds verification, preview read/verification, preview native decode (including any fallback). Focus is the first observed correct native dialog focus; overall library readiness additionally requires all five representative preview semantics. The additional focus polling can perturb timing, and events are not actual scanout. Each window reports counts, durations, and overlapping stages. In particular scan and thumbnail effects can overlap on return; stage totals are not additive and cannot be subtracted from elapsed time to infer an unmeasured cost. Calls that span readiness are identified. Repeated calls are retained rather than silently deduplicated. No art bytes, names, IDs, hashes, paths, or raw logcat are in the new summary.

Offline:
```sh
python3 -m unittest discover -s scripts/ambient-stages -p 'test_*.py'
python3 scripts/ambient-stages/ambient_stages.py report /path/to/synthetic-trace.log <commit-sha> output.json
```

Run the dedicated Android TV ambient stage evidence workflow to obtain exact synthetic measurements. The report rejects incomplete windows or missing representative stage calls, multiple processes and malformed events; if behavior changes (e.g. a deliberate preview reuse eliminates duplicate work), explicitly revise the diagnostic expectations rather than fabricating results. Original native assertion suite and benchmark analyzer remain authoritative. No measured ambient stage bottleneck or optimization is claimed until the workflow succeeds. Afterward identify a bounded identity-safe reuse candidate if the stage breakdown supports it; retain full original digest verification before showing changed art and attribution. #13 and #36 remain open.
