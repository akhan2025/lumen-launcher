# Sprint 52 performance evidence (#15)

The comparative workflow defaults to the frozen sprint 52 baseline `dcd3d62adfd73a38451ebfbde61f15a84bad73d5` for pull requests and dispatch. Historic baselines remain selectable. On the Android TV comparative benchmark workflow, choose `forward` then `reverse` against the **same candidate ref** (and baseline); reverse inverts which APK runs first within each adjacent layout pair. Legacy has no matched reverse route and rejects it before device access. Do not combine results from different SHAs or renderer/viewport settings.

The raw result records exact source commits, adjacent pair order, declared emulator renderer, GitHub run ID/attempt and per-run counts. The review file validates identity, workload sequence, focus, compilation and sample completeness, then reports median, minimum, maximum and count for each validated metric, plus an observed-range relation. The relation describes overlap of the observed samples, not a confidence interval, significance test or pass/fail budget. Small samples can vary with emulator/runner load. Jank percentages use total janky frames divided by total frames across runs; differences use percentage points (including a zero baseline). Per-run jank rate ranges have their own median. PSS values are process measurements, not heap attribution. First draw is not physical presentation.

Compare both orders before claiming an isolated change is beneficial. Repeat further where results conflict; set a persistent relative performance budget only after enough matched repetitions. Existing p95/PSS advisory thresholds remain advisory. The sprint benchmark requires complete evidence for review, not a specific latency, jank or memory improvement. Older historic baseline reports may be incomplete when observation features differ, and must not be presented as matched complete results.

Offline host tests (no TV or ADB action):
```sh
python3 -m unittest discover -s scripts/benchmark -p 'test_*.py'
python3 scripts/benchmark/home_compare.py results.json --baseline-sha FULL_BASELINE_SHA --candidate-sha FULL_CANDIDATE_SHA
```

Only synthetic aggregate results and descriptive review JSON are uploaded. No raw private device diagnostics, APKs, credentials, or personal artwork. This addition does not prove release performance on hardware or close #15: collect multiple real forward/reverse runs and review the noise envelope before enforcing thresholds.
