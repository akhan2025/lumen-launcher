# Isolated legacy wallpaper discovery experiment (#36)

Earlier paired trials of preview retention and manifest metadata caching
(#38 and #41) did not establish a reproducible gallery speedup and should
not be merged as performance improvements. Separate candidate traces
observed legacy wallpaper discovery at 75.8 ms and 0.176 ms median,
respectively, when no legacy pack existed. These are **not** matched
end-to-end estimates: elapsed trace spans include I/O and scheduling.

This experiment isolates the existing optional legacy wallpaper directory
check. If the app-scoped root or its wallpapers directory is missing, not
a directory, or inaccessible, discovery returns only the gradient. For
installed packs it resolves the canonical root once, keeping the existing
canonical containment, non-empty regular-file, and JPEG-header checks.
It does not change the custom catalog or any decode, integrity, image
retention, UI, or Home settings.

## Evidence gate

Compare against main's exact merge of personal exhibitions
`ee3fe7e7b8cb3c0ce707b4f39789a09042c2ec3f`. The paired workflow
uses the same synthetic 49-photo debug instrumentation observer in both
revisions, 1080p, fresh app installs and both ABBA and BAAB trial orders
on distinct disposable emulator runners. Both runners first execute the
same discarded baseline fixture run to reduce emulator cold-start bias.
No personal photo or physical TV is used. The changed helper is also
covered by native tests that exercise absent/null roots, a non-directory,
invalid and valid images, and removal during the lifetime of the same root.

The gate is a review criterion, not a claim implied by a successful workflow:
- Native correctness and build/lint gates pass.
- Both orders show a reproducible median improvement of at least 5% in
  library opening or return; every interaction median and p95 is within
  10% of baseline (or better) in both orders.
- Settled process PSS median rises by no more than 5% in either order.
- Review individual install medians, index/focus/previews readiness, and
  frame counters separately. An order effect or unexplained regression
  blocks a performance claim; repeat when evidence is inconclusive.

These thresholds are provisional engineering gates on a software-rendered
debug emulator, not hardware benchmarks or a statistical confidence
interval. Keep #36 open until measured. No speedup is claimed here.
