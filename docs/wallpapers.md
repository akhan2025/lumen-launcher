# Wallpaper packs

The launcher supports a built-in gradient and an optional local JPEG pack. Images are not shipped with this repository or the APK. Supply your own images that you have permission to use, with appropriate attribution and licensing information retained in your local pack. Use the labels below only when they accurately describe your supplied image.

Place backgrounds in `local-wallpapers/wallpapers/` and matching previews in `local-wallpapers/wallpapers/thumbs/`. Both use the same `<id>.jpg` filename. The directory is intentionally ignored by Git. Suggested dimensions are 1280×720 and 320×180 respectively; the import script requires opaque JPEG files under 3 MiB and matching previews under 256 KiB.

Recognized IDs:

| Category | IDs |
| --- | --- |
| Landscapes | `alpine`, `coast`, `forest`, `aurora`, `desert`, `dolomites`, `waterfall`, `banff`, `napali` |
| Wildlife | `fox`, `wolf`, `elephant`, `owl` |
| Cities | `new-york`, `tokyo`, `kyoto`, `amsterdam`, `paris` |
| Fine art | `turner`, `monet`, `cole`, `hokusai`, `van-gogh`, `bierstadt` |

After staging and smoke-testing Lumen as described in [Installation and recovery](installation.md), keep both explicit target/model variables and an explicitly exported private state directory set and run:

```sh
scripts/install-wallpaper-pack.sh
```

The command validates the enrolled TV and local pack, then copies only matching local images into Lumen's app-specific external files directory. It does not upload images or change the system wallpaper.

Choose the image in Lumen's Wallpaper settings. Rotation can be turned off or set to 15 minutes, hourly, or daily. Missing or unreadable wallpaper files fall back to the built-in gradient.
