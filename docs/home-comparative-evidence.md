# Review Home comparative benchmark evidence

For #22 and #15, the offline reviewer checks a downloaded
`lumen-benchmark-results/results.json` against two explicit full commit IDs:

```sh
python3 scripts/benchmark/home_compare.py results.json \
  --baseline-sha FULL_BASELINE_SHA --candidate-sha FULL_CANDIDATE_SHA
```

It verifies the identity, matched synthetic workload, the three presets on
each revision, adjacent layout run order, distinct initial/Right focus
labels and expected two-Down label, startup samples, complete p95/PSS
samples and their summaries, and twelve revision-matched wallpaper draw
observations per layout and revision. Invalid or absent measurements are
reported as incomplete and excluded from their comparison; a wrong SHA
or unreadable JSON is an error.

The JSON output includes relative deltas and advisory flags above 10% p95
or 5% median PSS regression, not a CI or merge gate. A complete report
does not imply improved performance; an incomplete report cannot
support a complete comparison. App request-to-first-draw is distinct
from actual screen presentation. Emulator measurements are descriptive,
not a hardware guarantee. No ADB or workflow changes are performed.
