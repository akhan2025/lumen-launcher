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
Ambient gallery**. The exhibition index features a large All Collections card
and four smaller photography-led categories: Landscapes, Wildlife, Cities and
Fine Art. The art previews are real, small local thumbnails with installed photo
counts, and empty categories have a plain typographic presentation. Choose a
collection to browse; Back returns focus to that collection and then to the
original Home focus. Move horizontally among the collection cards and Down
toward the separate controls rail. Hold OK on a Scene to start directly at that photo
in its category; Back returns directly to the Scene without changing the saved
library category.

The library also offers **Playback** (Ordered or Shuffle) and **Duration**
(15 or 30 seconds, one, two or five minutes). The selected category and these
playback settings are persisted locally, separately from the Home wallpaper and
its rotation preference. The controls rail also offers **Framing** (Original
aspect or Fill (crop)) and **Caption** (Discreet or Hidden). Existing installations
default to All, Ordered, one minute, Original aspect and Discreet. Each exhibit always starts paused; press OK to play or pause. In Ordered
mode Left/Right wrap at the ends. Shuffle selects each available photo before
repeating and avoids an immediate repeat across consecutive cycles; Left revisits
the retained browsing history (up to two cycles), Right follows it or selects the
next shuffled photo. An interval begins only once the requested photo has decoded
and is displayed. Up/Down toggle the discreet artwork caption and separate remote legend. Both
hide after five seconds without input; when Caption is Hidden, only the temporary
remote legend appears. Automatic photo rotation does not repeatedly reveal the
controls. A one-photo collection remains manual; an empty
or unreadable collection shows a gradient fallback with an exit hint. Rotation
pauses if the gallery loses focus or the activity backgrounds. This is an
explicit Lumen panel, not a system screensaver; Android's normal sleep/display
policy is left unchanged.

Artwork is fitted to the screen without cropping by default, retaining its original
aspect ratio against a black gallery matte. The optional Fill (crop) mode uses
the same decoded image to fill the TV and may crop edges; no stretched art or
additional full-resolution copy is used. The viewer accepts the same recognized JPEGs below 3 MiB,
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

## Personal exhibitions

From the Ambient gallery index, press Up from a collection card to reach
**My exhibitions**. Create a named exhibition, add or remove artwork by
category, and arrange its playback sequence. You can rename, duplicate,
reorder or delete an exhibition without deleting any original photos.
The editor is a bounded, paginated text list designed for a remote rather
than a full-resolution photo grid.

Personal exhibitions store up to 12 named collections and 128 unique artwork
IDs per collection locally. Missing artwork stays saved in its sequence; it
is skipped during playback and reappears when restored under the same ID.
An exhibition with no available artwork cannot be played. Playback uses the
existing gallery preferences, and Back returns to the exhibition detail,
then the library and your original Home focus. It never changes the Home
wallpaper or its rotation. No photos or exhibition preferences are uploaded.

## Time-of-day exhibitions

The **Schedule** control in the Ambient gallery header opens a local-time
exhibition scheduler. This is off initially. Add up to eight time rules, choose
a built-in collection or named personal exhibition, set days and start/end
times, and explicitly turn scheduling on. Times are local 24-hour wall-clock
times, with quarter-hour increments in the editor. Equal start and end times
mean a full calendar day. Overnight windows start on the selected day and
include the following morning, but not the exact end time.

Rules are listed in priority order; the first matching rule with available
artwork wins. Move a rule higher/lower to resolve overlaps. A missing or empty
exhibition does not block later matching rules. If nothing matches (or the
schedule is off), playback uses the manually chosen gallery category, then All
if that category is empty. Missing references are preserved by stable ID
and never silently rebound to a different exhibition name.

Current/Next in the schedule editor are an entry-time snapshot. **Play now**
resolves the actual local time when pressed and freezes the selected artwork
sequence until that session closes. The preview uses real zone transitions:
repeated clock hours can match twice; skipped hours are never fabricated.
Manual collection navigation remains unchanged. Scheduling does not create an
alarm, start the gallery on its own, change the system screensaver, or change
the Home wallpaper. The versioned preferences document is local and
unrecognized or malformed storage remains preserved/read-only.

## Idle gallery

To opt in to automatic exhibition playback while Lumen Home itself remains
inactive, see [Optional idle gallery](ambient-idle.md). It does not replace
Android's screensaver, change display policy, or take over another app.

## Expanded ambient-only catalog

Keep the optional large library separate from the fixed Home wallpaper IDs:

```text
local-wallpapers/ambient/
  catalog.json
  provenance.json       # private source/license records, never transferred
  my-landscape.jpg
  thumbs/
    my-landscape.jpg    # optional
```

The entire `local-wallpapers/` tree is ignored by Git. Expanded entries appear
only in the Ambient library; existing Home wallpapers, scene selection, and
Home rotation remain unchanged. The catalog has up to 512 ordered entries.
Missing, invalid or unsupported entries do not prevent the legacy library
from working. Duplicate manifest IDs are omitted rather than assigning
ambiguous credits. The app accepts only fixed local JPEG filenames derived
from safe, stable IDs, not arbitrary paths or remote URLs.

Create a UTF-8 `catalog.json` (maximum 256 KiB) with version 1:

```json
{
  "version": 1,
  "entries": [
    {
      "id": "my-landscape",
      "title": "Forest at dawn",
      "creator": "Photographer name",
      "category": "landscapes",
      "credit": "Credit and license",
      "bytes": 123456,
      "sha256": "REPLACE_WITH_LOWERCASE_64_CHARACTER_SHA256"
    }
  ]
}
```

Replace placeholder byte count, digest and credit with accurate values for the
actual local JPEG. IDs contain 1–64 lowercase ASCII letters, digits or hyphens
(starting with a letter or digit); keep IDs stable for an artwork. Categories
are `landscapes`, `wildlife`, `cities`, or `fine-art`. Titles are required;
creator and credit are optional plain-text fields. Title/creator are limited
to 120 UTF-16 units and credit to 160. JPEGs must be nonempty, under 3 MiB,
and no more than 24 megapixels. Optional previews are JPEGs under 256 KiB and
at most 320×320; to use one, include both `thumbnailBytes` and
`thumbnailSha256` in its record. They must match the file in `thumbs/`.

The library scans only bounded metadata and photo headers. For a selected
artwork or representative thumbnail, it verifies the original's byte count
and SHA-256 against the manifest before decoding the verified bytes; this
prevents showing stale or incorrectly attributed replacement photos. Missing
or corrupted previews fall back to decoding the original at preview resolution.
The preview is fitted into 320×180; full exhibit photos remain bounded at
1920×1080. No full gallery image cache is retained.

Keep a private `provenance.json` with a `photos` array, each record
including its stable `id`, `sha256` of the final JPEG, `source_page`,
`license`, `license_url` and ISO date `retrieved_on`. Record creator, original
source, and any modifications as appropriate. Ensure the license permits your
use; metadata matching cannot establish legal permission.

For an optional repeatable starter collection of real photographs and museum objects, see [Curated real-image pack](ambient-curation.md).

Validate before transporting:

```sh
python3 scripts/validate-ambient-pack.py --pack local-wallpapers/ambient --require-provenance
```

The validator is offline, read-only, and independent of a TV or emulator.
It verifies hashes, file boundaries, manifests, and JPEG headers; it does not
decode pixels or assert legal rights. For emulator review, stage only the
manifest and its referenced images in a disposable test instance's
`<externalFilesDir>/ambient/`, not a real device directory. Never include
private provenance, images or captures in repository commits.

To deliberately import an already validated catalog to an **enrolled**,
staged, smoke-tested TV following [Installation and recovery](installation.md),
use the separate guarded importer with the existing explicit
`LUMEN_ADB_SERIAL`, `LUMEN_EXPECTED_MODEL` and state directory:

```sh
python3 scripts/install-ambient-pack.py --pack local-wallpapers/ambient --state-dir /path/to/enrolled-state
```

It validates strict provenance on the host, copies only manifest-referenced
catalog files, and publishes the catalog last. It never copies provenance or
changes the system wallpaper. Reimports do not delete old unreferenced files;
an interrupted transfer may leave staging files. Artwork whose digest no
longer matches the installed manifest is skipped safely.
