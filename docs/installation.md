# Installation and recovery

## Scope and precautions

The scripts target Android user 0 on Google TV, particularly the Sony BRAVIA XR-55X90J / Android 12 environment in which Lumen was developed. In addition to explicit device/model selection, the scripts require the TV Leanback feature, Android API 31 or later, an active user 0 session and Google TV’s stock launcher package. A device that reports a generic BRAVIA product model may require extra care verifying the physical model. Other hardware or firmware may enforce different Home roles and permissions; do not assume the migration is supported. Do not force a failed step or disable a protected setup, recovery, or system package.

You need macOS or Linux, Python 3.9+, Android platform-tools, an authorized ADB connection, and a trusted Lumen APK. Only operate on a TV you own or administer with explicit permission. ADB debugging grants extensive device access; use a trusted host and isolated or trusted local network, never expose the debugging interface to the Internet, and disable debugging once it is no longer needed.

## Select the TV and a private recovery location

Use `adb devices -l` to list devices you have already authorized. Check your intended device's hardware and Android version on its screen. In the following commands replace the placeholders with that device's ADB serial and exact `ro.product.model` value; use the same values for all later steps.

```sh
adb devices -l
export LUMEN_ADB_SERIAL='<your authorized ADB serial>'
adb -s "$LUMEN_ADB_SERIAL" shell getprop ro.product.model
export LUMEN_EXPECTED_MODEL='<verified ro.product.model value>'
export LUMEN_STATE_DIR="$HOME/.lumen-tv"
```

Do not place the state directory in your repository or share it. Its recovery snapshot contains hardware identity, previous Home component, Google TV's enabled state and accessibility settings. Keep a private backup; use a separate state directory for each TV. A later script run verifies that the device matches the saved enrollment, not just an IP address.

## Stage and inspect

Build a debug APK locally or sign an optimized release build with your own key. Stage it without changing the default Home:

```sh
scripts/install.sh --apk /path/to/lumen.apk
scripts/smoke.sh
```

The install script verifies the APK's package identity (`app.lumen.tv`), captures the recovery baseline, installs or updates the APK, and grants usage access and TV listings access on supported firmware. Read [Privacy and permissions](privacy.md) before granting these. If install or either grant fails, stop and investigate; do not attempt to activate a failed staging.

Smoke starts Lumen explicitly and checks that it is the resumed activity. Inspect it on the TV. Use the D-pad, open Settings and an app, verify that Back behaves correctly, then run smoke again. If you only want to launch Lumen as an app, you can stop here.

## Optional Home activation

The model's ordinary Android Home selection can be attempted after a successful stage/smoke and manual inspection:

```sh
scripts/activate.sh
```

Activation checks that the previous Home remains a candidate and that the saved system state has not changed, attempts to select Lumen, removes only the known conflicting Projectivy accessibility entry if present, and checks actual Home dispatch. It does not disable Google TV by default. If it fails, the script attempts to restore the saved configuration; verify that restoration succeeds on the screen.

**Sony limitation:** On tested Sony firmware, Google TV may reclaim the system Home role, and a protected setup/recovery activity can take precedence. Selecting native Home is not guaranteed to work. Do not disable setup or recovery packages. Although a legacy `--disable-stock` option exists for controlled recovery-aware testing, it is not recommended for normal use and can disrupt the manufacturer's functionality.

### Optional Google TV Home redirect

For the tested firmware, if native selection fails, you may explicitly choose the limited accessibility workaround **after restoring the original baseline (then stage and smoke again)**:

```sh
scripts/activate.sh --redirect
```

This keeps Google TV selected and enabled and enables a narrow Lumen accessibility service that reacts only to Google TV's exact Home activity window-state change. It does not retrieve screen content or intercept key events. It removes only the known competing Projectivy service entry (if present), keeps other entries, and verifies Home from outside Lumen. It does not uninstall Projectivy. Google TV may briefly appear. This is a redirect, not a true replacement of the system Home role. If it is disabled or fails to bind, the original launcher remains available.

Check physical Home from several apps and again after reboot; no script can guarantee Home behavior on all firmware versions.

## Restore

Restore before removing Lumen, switching modes, changing signing keys, or retrying failed activation. Use the original host-side recovery directory and explicit target/model values.

```sh
scripts/restore.sh
```

Restore returns Google TV's saved enabled state, the original Home component, and accessibility settings, then checks Home dispatch. It does not uninstall Lumen or revoke its granted permissions. Confirm the original launcher is active on the TV before optionally uninstalling Lumen. If a saved app was subsequently uninstalled or settings changed externally, recovery may fail; preserve the original snapshot and inspect the TV rather than improvising system changes.

Do not delete the recovery data until the original system state has been physically verified. If ADB disconnects, reauthorize and reconnect only to the same saved device. If restoration fails, retain the error output and report the issue with sensitive identifiers removed.
