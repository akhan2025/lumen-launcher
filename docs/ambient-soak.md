# Ambient soak — stage one (#44)

The Android TV ambient soak workflow is a synthetic, fresh API 34 x86 TV emulator exercise. It runs a 60-second smoke in relevant same-repository pull requests. Once the workflow is on main, select 1800 or 3600 seconds in Actions > Android TV ambient soak > Run workflow for real 30- or 60-minute runs. This does not require or touch a physical TV, private wallpaper library, or Home settings.

After warming the gallery, it requests one artwork change every 15 wall-clock seconds, reversing each fifth request. At every fourth change and on return to the library and closing the gallery it captures process-wide PSS, Java/native heap, and cumulative CPU. The report verifies the requested semantic target and focused gallery surface, not pixels presented. The 49-entry synthetic 1440p catalog has six encoded variants and uses generated thumbnails. The run uploads only synthetic JSON with source commit and emulator provenance. Failed or incomplete samples cannot count as successful evidence.

Run the analyzer locally with `python3 -m unittest discover -s scripts/benchmark -p 'test_ambient_soak_report.py'` and `python3 scripts/benchmark/ambient_soak_report.py path/to/raw.json`.

## Next evidence needed

- Run matching long baseline and candidate workloads; repeat before proposing memory or CPU budgets.
- Exercise actual automatic rotation, pause/resume, idle entry/exit and foreground/background recovery.
- Measure a mixed 1080p/1440p catalog, invalid art handling and release-style builds.
- Investigate sustained growth rather than treating one fluctuating PSS reading as a leak.

The smoke is not proof of a 30–60-minute endurance run, real device timing, hardware temperatures, a decode-stage budget, or release-build performance. This stage deliberately leaves #44 open.
