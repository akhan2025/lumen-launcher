---
name: lumen-performance
description: Diagnose and measure Lumen TV responsiveness, rendering jitter, focus movement, startup time, artwork decoding and memory. Use for animation tuning, scrolling or performance regressions.
---

# Lumen performance investigation

Read [testing](../../../docs/testing.md#physical-acceptance), [architecture](../../../docs/architecture.md) and [lumen-tv-ui](../lumen-tv-ui/SKILL.md).

## Reproduce before tuning

- Separate startup, key-repeat navigation, row reveal, image decode and wallpaper transitions. Record a reproducible input sequence and the specific symptom, such as header flicker or tile motion causing the whole screen to jitter.
- Compare the same TV, firmware, wallpaper, content state, input pattern and build type. Debug builds are not a fair performance comparison against optimized builds. Never infer an FPS improvement from source changes alone.
- Inspect `ui/HomeScreen.kt`, `ui/HomeLayout.kt`, `ui/FocusTile.kt`, `ui/WallpaperBackground.kt` and `data/ArtworkLoader.kt` under `app/src/main/java/app/lumen/tv/` before making changes.

## Optimize the cause

Keep the header and row geometry independent of focused styling. Use the existing minimum-distance reveal logic; horizontal input should not reposition the viewport vertically unless necessary to reveal the target. Avoid animating every rail simultaneously or recalculating expensive image/layout state on focus changes. Keep image decoding bounded and off the main thread, and preserve cancellation and cache limits. Prefer smaller, measurable changes over blanket disabling of animations or restructuring the entire screen.

## Measure and report

Start with relevant unit and Compose regression coverage from [lumen-build-test](../lumen-build-test/SKILL.md). If explicitly authorized to send input and gather diagnostics on an enrolled real TV, follow [lumen-tv-device](../lumen-tv-device/SKILL.md), then run:

```sh
scripts/test-device.sh --build-label 'release-equivalent, COMMIT' --output /path/to/private-new-output-directory
```

Use an optimized build signed with the same signer as the installed build; confirm any install separately. The script sends input and records cold launches, memory and frame data. Keep all raw output private, and compare repeated before/after samples under matching conditions. Report the metric definitions, test device model/Android version (not serial), run count, results and any caveats. If no device or equivalent baseline is available, mark improvements as unmeasured.
