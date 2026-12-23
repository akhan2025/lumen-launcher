# Lumen

A native, D-pad-first launcher for Android TV and Google TV. Built in Kotlin with Jetpack Compose for TV, Lumen puts apps and your existing media ahead of recommendations, ads, or cloud accounts.

> **Early public source release (0.1.0).** The original release was developed and physically tested on a Sony BRAVIA XR-55X90J running Google TV / Android 12. Android 12 (API 31) or later and a TV supporting Leanback are required to install. Other models and firmware versions are not yet verified. The optional migration scripts are specifically designed around the tested Sony/Google TV environment. New layouts need separate native runtime and device acceptance; a green build does not establish device performance. This is an independent project, not affiliated with Sony, Google or any media provider.

## What it does

- Favorites, all apps, usage-aware ordering, manual Favorites order, [personal app collections](docs/collections.md) and reversible app hiding.
- Three selectable Home layouts that use the same local data, preferences and remote controls.
- Up Next from the system Watch Next provider, with progress, time remaining and details where published. Press OK to resume; hold OK for details.
- HDMI shortcuts, system settings shortcuts, local device information, and a persistent clock.
- An editorial wallpaper masthead, browsable local Scenes, and optional wallpaper rotation.
- [Ambient Gallery](docs/wallpapers.md#ambient-gallery) with full-screen photography and fine-art exhibitions, personal collections, local-time schedules, and [opt-in idle playback](docs/ambient-idle.md) within Lumen Home.
- Optional narrow Home redirect for the tested Sony firmware where selecting a native replacement Home is not sufficient.

It does **not** provide a streaming service, fetch catalog recommendations, collect analytics, require an account, or operate a backend. It cannot guarantee that every streaming app publishes Watch Next data or supports resuming a title.

## Home layouts

Open **Settings → Home layout** with your TV remote to choose a layout. Gallery
is the default, including for existing preferences saved before layout selection
was introduced.

| Layout | Experience |
| --- | --- |
| Gallery | Photo-led masthead, Favorites, Up Next, and local Scenes |
| Cinema | Latest actual provider program, Resume and Details, then Up Next and Favorites; falls back to a wallpaper masthead if no program exists |
| Essential | Compact app-first Home with fixed shortcut rail, ink-dark styling, and the same media and local photo access |

Layout selection is local and does not reset favorites, hidden apps, wallpaper,
rotation, or online artwork permission. Missing or unpublished media is never
replaced with invented recommendations. The separately imported wallpaper pack
stays optional; screen photos and media history must not be committed.

## Build

Install JDK 17, Python 3.9+, and the [Android SDK command-line tools and platform-tools](https://developer.android.com/studio#command-tools). Verify downloads against the checksums provided by the vendor. Set `JAVA_HOME` and `ANDROID_HOME` for your system, and add the SDK tools to your PATH.

```sh
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
sdkmanager --licenses
sdkmanager 'platform-tools' 'platforms;android-35' 'build-tools;34.0.0'
./gradlew --no-daemon :app:testDebugUnitTest :app:verifyDebugManifest :app:lintDebug :app:assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. CI artifacts may also provide the debug APK and an optimized unsigned release. This initial publication does not provide an official signed release APK; if you install an artifact, understand its origin and sign your own release build.

For a release-equivalent build:

```sh
./gradlew --no-daemon :app:assembleRelease
```

Use Android SDK **apksigner** with your own persistent release signing key to sign `app/build/outputs/apk/release/app-release-unsigned.apk`. See the [Android app signing documentation](https://developer.android.com/studio/publish/app-signing). Keep the key and its password outside your Git checkout. Updates require the same signer; switching signers ordinarily requires uninstalling the older app, which removes its local settings. Do not uninstall while Lumen is your active Home; restore your previous Home first.

## Install and try

You can sideload a trusted debug or self-signed release APK and open Lumen as a normal TV app to assess its layout first. To use the optional migration scripts, read [Installation and recovery](docs/installation.md) **before** modifying Home or accessibility settings.

These scripts require that you explicitly select your own authorized ADB device and expected product model. They retain a local recovery snapshot of your original system configuration and refuse to operate on a different hardware identity. No device autodetection or automatic Home replacement occurs.

## Local wallpapers

No personal photographs, paintings, third-party posters, or downloaded wallpaper pack are distributed in this repository or the APK. The app includes a gradient fallback and supports matching JPEG files you supply. See [Wallpaper packs](docs/wallpapers.md) for the available file IDs and safe import instructions. The [optional curated Ambient pack](docs/ambient-curation.md) provides a source-only starter collection of 49 real photographs and public-domain artworks, with an offline validator and expanded ambient-only catalog.

## Privacy and permissions

App discovery, usage ordering, Watch Next access, preferences and wallpapers are handled on the TV. Optional artwork requests use provider-published references; no title-search API or telemetry service is involved. See [Privacy and permissions](docs/privacy.md), including details of the optional Sony-specific accessibility service.

## Platform exploration

See [Platform exploration](docs/platform-exploration.md) for supported integrations, experimental feature priorities and the boundaries around firmware work.

## Testing and contributions

See [Testing](docs/testing.md) and [Contributing](CONTRIBUTING.md). The automated build includes host-side migration tests using a fake ADB boundary, unit tests, lint and manifest validation. It does not claim physical testing of every device or firmware.

Please report suspected security issues privately as described in [Security](SECURITY.md). Include no real ADB addresses, hardware serials, key material, recovery snapshots or personal viewing data in reports.

## Agent skills

The repository includes reusable [Agent Skills](.agents/skills) for AI-assisted development and troubleshooting. In a compatible coding agent opened at the repository root, select a skill (for example, `$lumen-tv-ui` in Codex), or read its `SKILL.md` directly. They are workflow guides, not executable installers, and do not grant access to a TV or credentials.

| Skill | When to use it |
| --- | --- |
| [`lumen-tv-ui`](.agents/skills/lumen-tv-ui/SKILL.md) | Improve TV layouts, cards, focus and remote navigation. |
| [`lumen-build-test`](.agents/skills/lumen-build-test/SKILL.md) | Build APKs, run tests, verify manifests and debug CI. |
| [`lumen-tv-device`](.agents/skills/lumen-tv-device/SKILL.md) | Stage, activate or restore an authorized TV safely. |
| [`lumen-performance`](.agents/skills/lumen-performance/SKILL.md) | Diagnose jank and measure startup, rendering and memory. |
| [`lumen-artwork-privacy`](.agents/skills/lumen-artwork-privacy/SKILL.md) | Work on wallpapers and media artwork without exposing private assets or viewing data. |
| [`lumen-release-review`](.agents/skills/lumen-release-review/SKILL.md) | Review public changes, permissions, licensing and release readiness. |

## License

Lumen's original source and artwork are available under the [MIT License](LICENSE). The bundled Inter fonts are separately licensed under the [SIL Open Font License](app/src/main/assets/licenses/Inter-OFL.txt). Android, AndroidX, other libraries, installed app artwork, and provider-published content remain subject to their respective licenses and terms. The license does not grant rights to third-party trademarks or media.

See [Third-party notices](THIRD_PARTY_NOTICES.md) for the bundled and external components.
