# FocusTile clip isolation (#11, #14, sprint #52)

## Source inspection

Lumen currently pins `androidx.tv:tv-material:1.0.0` (released August 21, 2024; [AndroidX release notes](https://developer.android.com/jetpack/androidx/releases/tv#1.0.0)). Inspected the exact [Google Maven source archive](https://dl.google.com/dl/android/maven2/androidx/tv/tv-material/1.0.0/tv-material-1.0.0-sources.jar), SHA-256 `096cc90ee54d25d0f861d18979705f97a396b7081b1754533307f9ba93896334`. No library code copied into Lumen.

* `Surface.kt`, lines 151–206: interactive Surface selects shape according to state and forwards descendants to SurfaceImpl.
* `SurfaceDefaults.kt`, lines 58–98: supplying only `shape` makes focused/pressed/disabled variants use that same shape.
* `Surface.kt`, lines 369–398: SurfaceImpl applies a shaped outer graphics layer with clip enabled and offscreen compositing, and propagates minimum constraints into the content box. The FocusTile inner fillMaxSize clip therefore appears geometrically redundant, but rounding, antialiasing, edge strokes, layer blending and constraints can change pixels. The library's own layers remain unchanged.

## Gate before a production change

CI copies source into a disposable archive. A test-only local switches exactly the existing inner clip, defaulting to the production double-clip behavior. The ordinary checkout, APK, manifest and dependency pin are untouched. At 1080p and 720p the same bright synthetic three-tile scene (three shapes, aspect ratios and accents) is captured with each tile focused, including other idle tiles and surrounding background. A/B/A captures are compared pixel-for-pixel at the same position; the full scene PNGs and structured results are kept. D-pad focus, center click and repeat-key long-click must work in both modes. Divergent focus states must actually change pixels.

A completed experiment can produce positive, negative or inconclusive evidence. Any pixel discrepancy or non-repeatable baseline means the production clip stays. A stable exact match in **both** viewports is only eligibility for a subsequent matched optimized Home benchmark (all presets, p95/jank/PSS, actual focus, return focus and screenshots). Debug scene screenshots do not measure performance or prove physical TV equivalence. If a later full-preset visual check differs, do not remove the clip. No TV access, private media, APK artifacts or production source change are needed here.
