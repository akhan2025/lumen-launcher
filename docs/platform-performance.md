# Android TV platform performance and customization

This is a research/design note, not authorization to modify a device. Lumen
is an Android TV app; stock vendor firmware is not part of the application.

## Layered approach

1. **Application:** minimize main-thread layout/draw work, bound artwork
   allocation and decoding, keep navigation responsive and stable, test
   optimized builds. This is where the first emulator CI benchmarks indicate
   work is warranted.
2. **Android runtime and graphics:** use ART Baseline Profiles for critical
   paths, and Perfetto FrameTimeline plus scheduling/frequency traces to
   distinguish application misses from SurfaceFlinger/GPU/display misses.
   A software-rendered emulator is useful for comparisons, not a measurement
   of a consumer TV's absolute frame budget.
3. **Supported device integration:** use public Android intents/APIs and
   documented model-specific device capabilities; reversible settings and
   read-only diagnostic collection require explicit device authorization.
   Check whether vendor-supported, authenticated IP control is suitable before
   promising custom HDMI, power or volume controls. Keep vendor media, TV
   input and picture processing intact.
4. **Experimental operating system:** investigate AOSP on a disposable
   emulator or a separate supported/unlockable development device. Do not
   unlock, root, flash, disable protected packages, or alter boot/system/vendor
   partitions on a user's TV as a side effect of launcher work.

## Sony BRAVIA

The repository's tested model is XR-55X90J (Android 12). Sony lists this
model among the devices covered by its [open-source release for firmware
6.7632 / 6.2322](https://oss.sony.net/Products/Linux/TV/XR-83A80CL_USA_Ver67632.html),
including the BRAVIA kernel archive. This supports offline code study, but
does not establish that the currently installed firmware matches, that a
complete vendor OS is available, or that unsigned kernels can boot. No
documented consumer bootloader-unlock path for XR-55X90J was established.

Android [Verified Boot](https://source.android.com/docs/security/features/verifiedboot/verified-boot)
checks the kernel, device tree and Android/vendor partitions. Android's
[bootloader guidance](https://source.android.com/docs/core/architecture/bootloader/locking_unlocking)
describes manufacturer-dependent unlock support and a data reset when
unlocking. Unsupported firmware changes may leave the television unbootable,
break OTA updates, media DRM, HDMI/CEC or proprietary picture/audio processing,
or invalidate recovery plans. These are not appropriate default steps for
Lumen. Device-specific firmware and security state would need to be established
separately and read-only before even considering an experimental track.

## Practical references

- [Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline):
  application versus compositor deadlines and presentation delay.
- [Android Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview):
  compile frequently exercised paths ahead of time without rooting.
- [Android TV memory guidance](https://developer.android.com/training/tv/playback/memory):
  memory pressure, process churn and launcher-transition delays.
- [Sony professional-display REST API](https://pro-bravia.sony.net/remote-display-control/rest-api/):
  investigate consumer model compatibility, not an assertion that X90J supports
  the same API.
