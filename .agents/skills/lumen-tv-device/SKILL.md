---
name: lumen-tv-device
description: Safely stage, inspect, activate, troubleshoot or restore Lumen on an explicitly authorized Android TV or Google TV using its recovery-aware ADB scripts. Use for actual device installation, migration or Home redirect tasks.
---

# Safe launcher migration

Read [installation and recovery](../../../docs/installation.md) and [privacy](../../../docs/privacy.md) completely before any device changes. The scripts target an enrolled Google TV on Android API 31+ with user 0 active and Leanback. The only physically verified model in the initial release is Sony BRAVIA XR-55X90J / Android 12. Do not infer compatibility from a similar model name.

## Establish scope and baseline

- Obtain explicit permission for the intended TV and operation. Installing an app, enabling accessibility, changing Home and uninstalling apps are separate actions. Don't treat a build or UI request as permission to do any of them.
- Have the owner identify the TV and authorize ADB; verify the exact `ro.product.model` with selected serial. Use `LUMEN_ADB_SERIAL`, `LUMEN_EXPECTED_MODEL` and an explicitly exported `LUMEN_STATE_DIR` outside the repo, unique per TV, as documented. Never reuse a stale hardware snapshot or put ADB identifiers in source, logs shared publicly or issues.
- Confirm APK origin, package and signing continuity. Restore the previous Home before any necessary signer-change uninstall; explain that uninstall clears Lumen's local preferences and seek authorization first.

## Follow the reversible sequence

1. Run `scripts/install.sh --apk <trusted-apk>` and then `scripts/smoke.sh` using the enrolled target. Staging includes permission grants; explain them in advance. Inspect launcher navigation on the TV.
2. Stop here if the request is simply to try Lumen as an app. For an explicitly approved Home change, run `scripts/activate.sh`; verify actual Home dispatch from outside Lumen, not merely the resolved HOME intent.
3. If native Home fails, ensure the original Home is restored and inspect it. On the tested Sony firmware, the separately approved `--redirect` option is documented as a limited accessibility workaround. Stage and smoke again after restoration before attempting it. Keep Google TV enabled. Never disable protected setup/recovery components, improvise permission bypasses or use legacy stock disabling as a default.
4. If activation or smoke fails, stop, verify rollback as applicable, and preserve private recovery data. Use `scripts/restore.sh` with the same enrollment before removing Lumen or switching modes. If restoration fails, report the exact failed step with identifiers redacted; avoid broader package changes.

Before considering migration successful, physically check Home from other apps, Back, HDMI, settings and supported casting/voice features; check after reboot when authorized. Verify the restored state if rolling back. If ADB disconnects, reauthorize/reconnect to the same verified device only. Disable debugging when no longer needed.
