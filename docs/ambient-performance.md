# Ambient gallery performance

## Measured problem and candidate changes

The baseline debug Android TV emulator report at PR #32 commit `5c8aa76`
used the 49-entry, 2560×1440 synthetic catalog and six deterministic JPEG
variants (75 measured observations over five repetitions, plus separate
warm-up). Library opening and returning were the largest median
interaction latencies: 988 ms and 736 ms respectively. First artwork was
503 ms, next/previous artwork 139/134 ms, and D-pad focus 126 ms.
These wall-clock observations include instrumentation/Compose synchronization,
not physical pixels or hardware timing.

The source revealed two avoidable costs:

- Returning from an exhibit advanced the scan revision and immediately
  restarted representative loading for the *old* pack while a new header
  scan was in flight. It could then cancel and restart that work again.
  The refresh now publishes one revision-tagged catalog snapshot. Preview
  work waits for the matching scan instead of working on superseded metadata.
- The first candidate retained up to five representative bitmaps across
  exhibit returns only after fresh original and preview digest verification.
  Paired debug-emulator results were mixed and process PSS rose. A separate
  candidate trace suggested preview decoding itself was inexpensive, so the
  next candidate drops that retention and reconstructs its bounded set of
  previews for every completed scan. The duplicate-refresh fix remains.
- Legacy discovery previously resolved the external-files root for each
  wallpaper ID, even without a local wallpaper directory. It now resolves
  the root once and skips missing directories before per-photo header probes.
- On return within one open gallery experience, only parsed manifest metadata
  and bounded manifest bytes (at most 256 KiB) may be reused. Each scan opens
  the canonical manifest afresh and compares its bytes exactly. Changed or
  removed manifests never reuse the old metadata. Even with an unchanged
  manifest, each current photo's presence, length and header are checked
  again. Selected images and representative previews still verify their
  original/preview bytes, and invalid thumbnails fall back to the verified
  original. No global or timestamp-keyed metadata/image cache is used.

Metadata/header checks still run on each entry and exhibit return. Missing
files and bounded header failures cannot become installed entries through a
cache. Full-resolution art has no prefetch/bitmap cache, and rendering always
uses the verified bytes, not a second unverified open. For manifest-bound
JPEGs, the read allocates only the expected length, rejects truncation and
unexpected trailing data, and matches SHA-256 hex without formatting strings
per digest byte. Canonical-path, byte, dimension and digest constraints are
unchanged. No modified-time trust or acceptance of stale attributed pixels
was introduced.

At most five representative images, each fitted to 320×180 (or a smaller
portrait fitted inside those bounds), are retained for the current index scan,
not across a refresh. The serialized decoder admits one requested decode at a
time, preserving the last-good exhibit frame and cancellation checks. A
preview is not presented after a refresh until its exact source is revalidated.
The manifest snapshot is discarded when closing the experience. No artwork
metadata, image cache or raw traces are uploaded.

## Profiling and evidence

The existing native benchmark remains a comparable 75-event route. New
reports additionally include five observations of process-wide PSS and
allocated heaps after closing the gallery, and a separate five-repetition
component probe (open and return each) that measures first observed index
semantics, target focus and all representative images independently. Those
milestones have the same input origin, may overlap and are not isolated I/O
durations. See [Testing](testing.md#ambient-exhibition-microbenchmark-disposable-emulator).

Internal Android trace sections can separate work on the IO thread if a
developer explicitly profiles an isolated emulator:

- `lumen.ambient.legacyHeaders`, `lumen.ambient.manifest`, `lumen.ambient.headers`
  for legacy discovery, manifest validation and custom header scan.
- `lumen.ambient.verifyPreviewOriginal`, `lumen.ambient.previewOriginalHeader`,
  `lumen.ambient.verifyThumbnail` for preview source verification.
- `lumen.ambient.decodeThumbnail`, `lumen.ambient.decodePreviewOriginal`
  for preview decoding.
- `lumen.ambient.verifyPhoto`, `lumen.ambient.decodePhoto` for selected artwork.

Trace sections are synchronous, lightweight when disabled, and contain only
fixed operation names—not paths, IDs, photo content or credits. They do not
automatically record or publish traces. Compare identical fixture hashes,
viewports, APK build type, emulator, instrumentation and route. Keep raw
private and use medians, sample counts, nearest-rank p95 and ranges. Compare
process memory and gfxinfo only as aggregate observations; neither measures
an individual photo's presentation or real Bravia performance.

These changes are source-level hypotheses until the paired benchmark and
native 720p/1080p regression runs are complete. Do not claim a speedup or
physical-device improvement from passing unit tests.

## First paired comparison

[Run 51250421792](https://github.com/akhan2025/lumen-launcher/actions/runs/51250421792)
compared baseline `d9dba54` and candidate `178ddae` using ABBA order.
Both had the same 49 generated photographs, 1080p viewport, benchmark test,
debug APK build type, and five measured repetitions per fresh install. This
table reports pooled descriptive medians and nearest-rank p95s (ms).

| Interaction | n/revision | Baseline median / p95 | Candidate median / p95 |
| --- | ---: | ---: | ---: |
| Open library | 10 | 1279 / 1643 | 855 / 1064 |
| D-pad focus | 60 | 138 / 222 | 121 / 214 |
| First artwork | 10 | 511 / 827 | 441 / 546 |
| Next artwork | 30 | 178 / 293 | 150 / 300 |
| Previous artwork | 30 | 154 / 267 | 137 / 226 |
| Return to library | 10 | 823 / 1176 | 762 / 1210 |

The direction is promising but mixed. Baseline open medians for the two
individual installs were 1564 and 924 ms; candidate medians were 880 and
808 ms. Baseline return medians were 1013 and 694 ms; candidate medians were
759 and 764 ms. This order effect makes the pooled 33% open improvement less
conclusive than it looks. The separate component probe also showed slower
return all-preview readiness (673 to 802 ms), and settled median process PSS
rose from 83,380 to 97,006 KiB (about 13 MiB). This is not attributed to the
five preview bitmaps alone: the whole debug instrumentation process and
test observer contribute. Most software-GPU frames were classified as
janky in all runs. No physical TV or optimized-gallery speedup is established.

Repeat in BAAB order and collect a distinct candidate trace to investigate
manifest/header scan, verification and decode durations without adding trace
overhead to the measured comparison. Retain the integrity checks; do not
trade a faster result for unsafely attributed or stale pixels.

## Reverse-order comparison and trace

[Run 51252333001](https://github.com/akhan2025/lumen-launcher/actions/runs/51252333001)
used the same candidate app sources (tooling-only commit `d71f3d1`) with the
opposite BAAB order. Both trials show a faster first-artwork median
(511 → 441 ms and 487 → 434 ms), but other directions do **not** replicate.
The second library-open median was 942 → 1027 ms (+9%), return 676 → 905 ms
(+34%), and next-artwork 145 → 205 ms (+41%); the first candidate install
was substantially slower than the last. Settled median PSS was 95,599 →
97,042 KiB in the second trial. The separate open-preview milestone improved,
but return-preview readiness was slower in both trials (673 → 802 and
694 → 772 ms). We cannot conclude the full candidate is faster overall.

The distinct candidate-only Android trace yielded 490 completed known spans
with no reported lost/overwritten or unmatched events. Median durations (ms):

| Internal scope | n | Median | p95 |
| --- | ---: | ---: | ---: |
| Legacy header discovery | 22 | 75.8 | 168.1 |
| Manifest read and validation | 22 | 99.6 | 184.9 |
| Custom photo header scan | 22 | 35.0 | 92.4 |
| Representative original verification | 110 | 12.4 | 68.1 |
| Representative original header | 55 | 0.08 | 0.15 |
| Thumbnail verification | 110 | 1.32 | 48.1 |
| Thumbnail decode | 55 | 0.81 | 13.4 |
| Selected photo verification | 47 | 11.1 | 40.2 |
| Selected photo decode | 47 | 78.9 | 218.3 |

These spans include I/O and thread scheduling, from a separate traced debug
run; they are not exclusive CPU costs or actual display presentation.
The cached-preview path did avoid 55 repeated header/decode spans, but
thumbnail decoding itself is a small cost. The largest observed opportunity
is the discovery/manifest path, especially repeat entry and return. Invest in
fewer repeated external storage lookups, exact-content metadata reuse without
stale credit risk, and avoiding bitmap retention where the measured benefit
does not justify it. Keep this issue open for the next candidate and remeasure
against the current source under the same fixture.
