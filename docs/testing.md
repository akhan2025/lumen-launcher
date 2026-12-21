# Testing

## Host/build checks

Run the migration tests without any real ADB connection:

```sh
bash scripts/tests/test-launcher.sh
python3 scripts/tests/verify_manifest.py --source-only app/src/main/AndroidManifest.xml
python3 scripts/tests/verify_manifest_cases.py
```

With the Android SDK configured:

```sh
./gradlew --no-daemon :app:testDebugUnitTest :app:verifyDebugManifest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

The included Compose instrumentation suite can be executed on a compatible Android TV emulator or owned, authorized TV targeting the debug test APK. Building an instrumentation APK does not execute its tests. Record the device and results separately if you run them.

## Gallery design checks

The Home screen's wallpaper masthead, Favorites, Up Next, optional local Scenes,
More apps and Quick access rails share a single logical D-pad graph. Start at the
first favorite; Up reaches Change scene, then the fixed HDMI and Settings
controls. Down reaches the next available content row. Verify that scene labels
track the actual decoded wallpaper, optional rails disappear when empty, and
horizontal navigation never moves the page or the header. Test photo selection
using tiny synthetic JPEG fixtures on a dedicated emulator only.

For local builds, configure a JDK 17, SDK platform 35 and build-tools 34.0.0,
then run the build gate above. It performs no ADB commands and does not need an
emulator or television. Native frame timing and Sony-specific behavior remain
separate acceptance criteria.

## Physical acceptance

Use the [install and recovery process](installation.md) on a supported/known TV. Before claiming support for another device or firmware, confirm:

- Safe margins, focus visibility and fast directional movement in all rows and settings; return from app launches and application menus.
- Favorites, hiding/unhiding, pins and wallpaper persistence through app restarts.
- Available Watch Next demonstrates correct program launch and progress; missing provider data/artwork degrades gracefully.
- HDMI shortcut behavior, TV settings, physical remote Home/Back/Input, voice search, casting and AirPlay (if supported by the hardware).
- Actual Home dispatch from outside Lumen, including after reboot, and successful restoration of the prior Home and accessibility settings.

For repeatable performance measurements on an explicitly enrolled TV (without publishing its hardware identifiers):

```sh
scripts/test-device.sh --build-label 'release-equivalent, COMMIT' --output /path/to/private-new-output-directory
```

Use an optimized build signed with the same key as the installed build. The script sends remote input and records cold launches, memory, and frames. Treat its results as hardware-specific; they are not universal performance guarantees. Never commit its raw device files or logs.
