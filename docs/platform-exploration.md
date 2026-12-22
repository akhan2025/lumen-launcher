# Lumen platform exploration

Lumen should feel like a complete, intentional TV home experience, without
replacing the OEM playback stack or asking for broad permissions. Keep
experiments off production TVs until reviewed in the isolated emulator.

## Now: device controls and local capability information

In Settings → Device controls, open the manufacturer's system settings,
network, Bluetooth, display, sound, storage or screensaver activity. On
firmware where a specific intent isn't exposed, the launcher reports the
failure; the main System settings entry remains available where supported.
The Device information screen reads the Android API level, display mode,
app heap class and low-RAM flag. These are app-visible capabilities, not
physical SoC/GPU benchmarks or the actual Compose render resolution.

No new permission, background service, settings mutation or telemetry is
introduced. Only system activities that match a public settings action are
eligible. A user must select a shortcut to open it.

## P1 implementation and next experiments

| Priority | Experiment | Functional acceptance gate |
| --- | --- | --- |
| P1 | [Ambient gallery](wallpapers.md#ambient-gallery) | Implemented: manual full-screen view of local photo packs, optional minute rotation, optional credits and safe missing-photo fallback. Native review required. |
| P1 | [App organization](collections.md) | Implemented: local named collections and manual Favorites order, a shared D-pad browser and naming keyboard across all three presets. Native review required. |
| P1 | Rendering and wallpaper preview | Implemented: serialized/revalidated thumbnail loads, retained focus-edge draw resources, revised paired benchmark. Performance conclusions require measurements. |
| P2 | Adaptive rendering | User-controlled reduced motion plus conservative opt-in device-specific quality policy; measure launch, navigation, memory and wallpaper latency on matching fixtures. No blanket frame-rate or GPU promises. |
| P2 | Media integration | Investigate existing Watch Next provider actions, safe app-published deep links and app-owned resume shortcuts. No notification-listener access, scraped streaming catalog, or account linkage without separate consent. |
| P3 | OS sandbox | Study AOSP launcher/window-management behavior in a disposable emulator; document relevant framework/kernel paths and an independent development-device strategy. No physical TV firmware changes. |

P1 features are developed on separate worktrees and reviewed together on a draft PR before merge. Keep the production launcher ready
to launch on all three presets. Include remote navigation, Back/return,
smaller viewport, missing data and narrow security checks; avoid committing
artwork packs or recovery reports. Performance claims must name the test
environment and baseline.

## Platform references

- [Android common intents](https://developer.android.com/guide/components/intents-common#Settings)
- [Android Settings actions](https://developer.android.com/reference/android/provider/Settings)
- [ActivityManager](https://developer.android.com/reference/android/app/ActivityManager)
- [MediaSessionManager](https://developer.android.com/reference/android/media/session/MediaSessionManager):
  accessing other apps' sessions is privileged or requires user-enabled
  notification-listener access. It is not part of the initial experiment.
- [Platform performance and firmware boundaries](platform-performance.md)
