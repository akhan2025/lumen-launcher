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

## Ambient gallery

Open **Quick access → Ambient gallery** in any Home layout or **Settings →
Ambient gallery**. The library shows All, Landscapes, Wildlife, Cities and Fine
Art, with locally installed photo counts (including empty collections). Choose
a collection to browse; Back returns from the exhibit to the library and then
to the original Home focus. Hold OK on a Scene to start directly at that photo
in its category; Back returns directly to the Scene without changing the saved
library category.

The library also offers **Playback** (Ordered or Shuffle) and **Duration**
(15 or 30 seconds, one, two or five minutes). The selected category and these
playback settings are persisted locally, separately from the Home wallpaper and
its rotation preference. Existing installations default to All, Ordered and one
minute. Each exhibit always starts paused; press OK to play or pause. In Ordered
mode Left/Right wrap at the ends. Shuffle selects each available photo before
repeating and avoids an immediate repeat across consecutive cycles; Left revisits
the retained browsing history (up to two cycles), Right follows it or selects the
next shuffled photo. An interval begins only once the requested photo has decoded
and is displayed. Up/Down reveal the artwork caption and controls; they hide
after five seconds without input. A one-photo collection remains manual; an empty
or unreadable collection shows a gradient fallback with an exit hint. Rotation
pauses if the gallery loses focus or the activity backgrounds. This is an
explicit Lumen panel, not a system screensaver; Android's normal sleep/display
policy is left unchanged.

Artwork is fitted to the screen without cropping, retaining its original
aspect ratio. The viewer accepts the same recognized JPEGs below 3 MiB,
rejects sources above 24 megapixels, and serializes decoding off the UI thread
to at most 1920×1080 in sRGB; it holds the last good photo during the next
decode, skips unreadable files, and does not cache a gallery of full-size
images. The Home backdrop remains separately graded.

To display an optional attribution under a photo's title, add a sidecar such
as `local-wallpapers/wallpapers/alpine.credit.txt` beside its JPEG. Supply one
plain UTF-8 line of up to 160 UTF-16 code units (at most 1024 bytes; no control
or format characters). If no credit is supplied, the built-in known artist
credit is used for fine-art IDs. The pack importer copies matching sidecars
to Lumen's app-specific directory; for each imported photo it removes any
previous sidecar if the replacement contains none. Credit strings remain
local, are never interpreted as links or uploaded, and are optional. Keep
the full provenance/license records with your private pack.
