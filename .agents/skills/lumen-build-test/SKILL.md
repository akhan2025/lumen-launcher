---
name: lumen-build-test
description: Build Lumen Android APKs, run regression tests and lint, investigate CI failures, and verify manifest or APK identity. Use for source changes and build validation without altering an actual TV.
---

# Build and test Lumen

Read the [build instructions](../../../README.md#build), [testing guide](../../../docs/testing.md) and `.github/workflows/android-ci.yml` at the repo root. Use JDK 17, Python 3.9+, the repository Gradle wrapper, Android platform 35 and build-tools 34.0.0. Do not change dependency versions just to work around an unconfigured local SDK.

## Fast host checks (no TV)

```sh
for script in scripts/*.sh scripts/tests/*.sh; do bash -n "$script" || exit 1; done
bash scripts/tests/test-launcher.sh
python3 scripts/tests/verify_manifest.py --source-only app/src/main/AndroidManifest.xml
python3 scripts/tests/verify_manifest_cases.py
```

Migration tests use fake ADB, not the user's device. For a behavioral bug, reproduce it with the smallest suitable unit test first where practical.

## Android build gate

```sh
./gradlew --no-daemon :app:testDebugUnitTest :app:verifyDebugManifest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew --no-daemon :app:assembleRelease
python3 -c "from scripts.apk_identity import apk_package; assert apk_package('app/build/outputs/apk/debug/app-debug.apk') == 'app.lumen.tv'; assert apk_package('app/build/outputs/apk/release/app-release-unsigned.apk') == 'app.lumen.tv'"
"$ANDROID_HOME/build-tools/34.0.0/zipalign" -c 4 app/build/outputs/apk/release/app-release-unsigned.apk
```

The release APK is optimized but unsigned. Never commit a signing key, pass signing secrets to CI, or claim an unsigned artifact can be installed. The debug APK and its instrumentation APK being built is not evidence that instrumentation tests ran.

If the Android SDK or dependencies are unavailable, report which checks succeeded and which are blocked; use the build-only PR workflow when available. Report CI status for the exact commit tested. Don't trigger installation, Home activation or real ADB tests as a side effect of a build request; use [lumen-tv-device](../lumen-tv-device/SKILL.md) for explicitly authorized device work.
