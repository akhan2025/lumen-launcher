# Lumen's app-owned ART Baseline Profile (issue #40)

**Isolated generator and a verified app-owned source candidate; packaging and performance acceptance are separate gates.**
The release build already contains dependency profiles from AndroidX. Merely
finding `assets/dexopt/baseline.prof` in an APK does not prove Lumen's critical
paths are covered. Our existing comparative benchmark force-compiles both APKs
with ART `speed` mode; it intentionally removes profile effects and cannot
measure this change.

## Compatibility and isolation

- Existing AGP 8.7.3, Gradle 8.9, Java 17, Kotlin 2.0.21, compileSdk 35 are
  sufficient for AGP's Baseline Profile consumption and R8 rule rewriting.
  Start with the SDK-35-era stable AndroidX Benchmark and Baseline Profile
  Gradle Plugin **1.3.4**, then verify dependency resolution/plugin tasks in
  CI. Do not upgrade AGP or the app's other dependencies to test this.
- Use a disposable runner's Android TV API 34 x86 AVD, already used by TV CI.
  Macrobenchmark can generate profiles without root on API 33+; this is
  separate from any physical-TV root or firmware work.
- Keep the generator in an archived scratch tree, not the normal app module or
  release build. Existing `scripts/benchmark/prepare.py` adds a synthetic
  BenchmarkActivity and deterministic app tiles in that tree only. The
  archive-preparation script wires a `com.android.test` producer
  module and the `androidx.baselineprofile` plugin into the scratch Gradle
  build, pin both producer and library to 1.3.4, and set
  `targetProjectPath = ":app"`. Consumer plugin settings:
  `mergeIntoMain = true`, `saveInSrc = true`,
  `automaticGenerationDuringBuild = false`, a package filter
  `include("app.lumen.tv.**")` on the scratch consumer, connected devices explicitly
  enabled in producer. Use the separate generation workflow and verify the
  profile-generation variants built by the plugin are nondebuggable,
  unminified, and signed only with a disposable test key.
- The named emulator/serial, independent ADB server and qemu guard must pass
  before installation, profile collection or input. The only connected
  device may be the newly booted AVD. Never modify the physical TV's default
  launcher or settings, enable privileged services, read its files, or
  use its signing key.
- Approve generated human-readable rules from the matching source SHA in
  a separate PR. Strip BenchmarkActivity and injected probe rules; don't
  commit synthetic fixture code or APKs, and never turn runtime generation
  on during an ordinary app assembly. Place the reviewed profile at
  `app/src/main/baseline-prof.txt` (supported by AGP).
- R8 may inline or rename methods; generate against the unminified producer,
  compile with normal optimized release and inspect using the release's
  own mapping. Normal unsigned release build/signing/manifest remain intact.
  Confirm the existing ProfileInstaller dependency version in the resolved
  tree before explicitly adding one; only pin a direct dependency if needed
  and validate merged manifest/normal minified build.

## Critical user journeys (synthetic only)

Implement a JUnit producer with `BaselineProfileRule.collect`. For the startup
block explicitly call `startActivityAndWait` with the MainActivity component;
never press the system Home key or change its handler. For shared Home UI,
explicitly launch the synthetic BenchmarkActivity with Gallery layout and a
consistent local fixture. Use UiAutomator to press D-pad Right/Left along
Favorites, Down/Up across rails, verify a newly focused label each time, reach
All apps, enter and back out with focus restored. Open Quick Access -> Ambient
gallery, select a category, enter artwork, wait for defined semantics ready
state, go next/back, return to library and then Home. Use only generated local
wallpaper images or the shipped gradient fallback and synthetic metadata. Do
not click-launch unrelated apps. For each segment, assert the expected
accessible label/focus; a failed/unreachable segment must fail generation
rather than silently emit a partial profile. Test Cinema/Essential separately
if their distinct paths are not covered in Gallery.

Collect only app-owned rules in the reviewed source (keep existing AndroidX
profiles from dependencies in both arms). The generation run may produce
startup rules as well; initially do not add a separate Startup Profile so
DEX layout isn't a second change. Source/generator SHA, exact dependency
versions, emulator API/ABI, fixture hash, rule counts and build hashes are
recorded alongside generated text. Keep the rest of the runner logs private.

## First generator increment

The dedicated [Android TV profile generation workflow](../.github/workflows/android-tv-profile-generate.yml)
prepares an exact Git archive with `scripts/profile/prepare_profile.py`,
reusing the established synthetic Home fixture and focus probe. It patches
only that scratch project to add the producer, scratch debug signer, plugin
and explicit LAUNCHER category for Macrobenchmark. It does not change the
normal app build or HOME handler. The workflow supports manual dispatch and
same-repository PR changes explicitly scoped to the producer files (not
ordinary app changes); its permission is read-only. The emulator is bound
to a separate local ADB server port (5039, using the local socket spec
`tcp:5039` rather than a numeric loopback hostname). The workflow verifies
the endpoint before server startup and a successful empty device
enumeration before AVD boot, then checks exclusive serial, AVD name,
boot, TV feature, ABI and API before generation, with an independent
instrumentation guard. No device logs, APKs, private media or keys are
uploaded. Only the filtered, coverage-checked human-readable source
candidate and its revision/fixture/profile hashes are retained.

The first journey explicitly opens MainActivity, then the synthetic Gallery
Home, verifies left/right and up/down travel, catalogue entry and return,
and ambient collection entry, two photo transitions and focus restoration.
It does not launch an actual app or change system preferences. The generator
uses shell-identity, single allowed D-pad/back key events (the CI preflight
route) and verifies that Lumen is foreground before dispatch. A profile-only active-window/disposal probe lives in the disposable fixture,
with distinct identities for duplicate tile labels and a monotonic
post-input freshness gate. This handles obscured Home focus retained by
Compose while a platform Dialog owns the window, including BACK restoration,
without accepting a stale gain. Every required focus label and displayed
artwork is checked; failures stop profile collection. Cinema and Essential,
actual compiled-profile acceptance and paired timing remain subsequent work.

Host checks exercise the archive anchors against the actual source,
verify the original checkout remains unchanged, simulate rejecting unexpected
ADB targets, and test app-only profile filtering plus strict journey
coverage. They do not establish a working Gradle producer or prove ART
generated any methods: the dedicated emulator job is the first integration
test. If the actual producer task, focus/semantics route or strict stability
gate fails, inspect that scoped experiment before accepting a profile.
`scripts/profile/export_profile.py` deliberately rejects stale, missing,
empty or non-regular output and reports the raw byte count. It separately
bounds raw human-readable input to 16 MiB, filters dependency, BenchmarkActivity
and probe rules, validates all three journey families, and retains the
1,500,000-byte limit on the filtered app-owned candidate. This avoids applying
the candidate limit to a dependency-heavy intermediate; the compiled-profile
acceptance gate is unchanged. Evidence includes raw and filtered byte counts,
rule counts and the SHA-256 of the exact exported bytes, with the explicit
status *not packaged, installed or performance-validated*. Never commit the
candidate artifact automatically.

## Actual packaged-profile acceptance

The first generated candidate comes from [run 51458749277](https://github.com/akhan2025/lumen-launcher/actions/runs/51458749277)
at source revision `187e1f64042f16a52c42e07abd03029900b5eb4c`. The
downloaded artifact's SHA-256, its source SHA, exact rule bytes and journey
coverage were independently checked before placing its source at
`app/src/main/baseline-prof.txt`. See
[`profile_provenance.json`](../scripts/profile/profile_provenance.json) for
the immutable generation evidence: 1,973 rules (239,890 bytes), including
107 startup, 245 Home and 258 ambient methods. These are generation counts,
not compiled-profile or measured-performance results.

The [packaging workflow](../.github/workflows/android-profile-package.yml)
builds two fresh archived copies of the **same source**, toolchain,
dependencies and minifier, both normal unsigned releases without any
synthetic fixture or profileable/debug flags. Both have existing dependency
profiles; the control removes only the app profile, while the candidate
ships it at the AGP-supported source path. The acceptance run also checks
that all production app sources, resources and build configuration still
match the generation revision. A future regenerated candidate should
update provenance and re-run acceptance; do not edit the profile by hand.

Each build's R8 mapping is used only with that build's own APK. The
packaging check verifies matching binary manifests, package identity,
normal release manifest policy, absence of fixture symbols, APK alignment
and unsigned status. It records dependency resolution for ProfileInstaller
without adding a runtime dependency. Only small verification evidence
(JSON counts, sizes, hashes and source identifiers) is uploaded, never
APKs, mappings, decoded profiles or signing material.

The packaging workflow pins Android SDK command-line tools 16.0 (archive
12266719) and verifies the official `profgen` executable and tool revision;
it fails rather than substituting a parser or relaxing strict mode. In this
pinned CLI, `--strict` is a standalone boolean flag (strict is also the
default), not a flag followed by a value. For
each APK, extract its `assets/dexopt/baseline.prof` locally and decode using that
APK and its own release mapping:

```sh
profgen dumpProfile --profile candidate.prof --apk candidate.apk \
  --map candidate-mapping.txt --strict --output candidate-decoded.txt
profgen dumpProfile --profile control.prof --apk control.apk \
  --map control-mapping.txt --strict --output control-decoded.txt
python3 scripts/profile/verify_profile.py \
  --source app/src/main/baseline-prof.txt \
  --control-decoded control-decoded.txt --candidate-decoded candidate-decoded.txt \
  --control-apk control.apk --candidate-apk candidate.apk
python3 -m unittest discover -s scripts/profile -p 'test_*.py'
```

The initial host gate requires startup, Home and ambient method coverage
in both the source and strictly deobfuscated candidate profile, verifies
that each APK has exactly one profile and metadata entry with the expected
binary headers and bounded size, and requires at least one newly added
app-owned method versus control to match a source rule. It is deliberately
fail-closed for unknown HRF syntax/fixture classes. If R8 rewriting or
inlining removes all source-identical newly added methods, the gate fails:
review the actual per-APK mapping and strict decoded rules manually before
continuing. Neither a host-side success nor binary asset presence proves
profile installation or use by ART. If the
installed SDK lacks profgen, obtain an approved official SDK tool version in
CI instead of making a weaker claim. Validate normal APK identity,
manifest/signing, fixture absence and native runtime/viewport regression
checks as usual.

## Paired performance acceptance (separate workflow)

Use Macrobenchmark on release-equivalent, profileable copies with the
same app ID and disposable signer in CI (no profileable flag in production
needed). Compare both controls with `CompilationMode.Partial` and
`BaselineProfileMode.Require`, zero warmup iterations; fail when installation
or profile compilation cannot be established. Both arms contain dependency
profiles. Use a separate `None` diagnostic only if helpful, never mix
compilation modes within a matched app-profile comparison. Do not reuse
`scripts/benchmark/run.py`'s `speed` compilation. Verify the profile-install
result and record ART compiler-filter status, with equivalent fresh package
state/reset for every arm. Alternate ABBA and BAAB on separate clean emulator
epochs; discard the same initial filesystem warmup in both. Record sample
counts, individual install medians, median and p95/range for cold start
and remote navigation; keep ambient open/return as a separate workload.
Use Macrobenchmark startup and frame timing metrics, then existing aggregate
PSS parser in a separate matching run (not inside timed frame workloads).
Keep observer overhead, layout, input pacing, image fixture, viewport,
emulator build, source SHA and signing/toolchain identical.

Predeclare gate: require a reproducible improvement in startup or a chosen
critical-path metric in both trial orders, while equivalent workloads show
no more than 10% median or p95 regression, no more than 5% settled-PSS
increase, and native focus/gallery regression gates stay green. Treat emulator
timings as directional, not physical measured Bravia performance. Do not
merge a claimed optimization if the independent comparisons conflict.

## Primary Android documentation

- [Baseline Profile overview and AGP compatibility](https://developer.android.com/topic/performance/baselineprofiles/overview)
- [Create Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile)
- [Configure Baseline Profile generation](https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles)
- [Macrobenchmark and compilation modes](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)
- [Manually create and measure profiles / profgen](https://developer.android.com/topic/performance/baselineprofiles/manually-create-measure)
- [Benchmark version releases](https://developer.android.com/jetpack/androidx/releases/benchmark)
