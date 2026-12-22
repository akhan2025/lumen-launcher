# Photo pack provenance and curation

Lumen is a local-first launcher, not an image redistribution service.
Use real photography and museum artwork; do not put downloaded image
files, private photo metadata, or credentials into the public repository.
The existing local pack path `local-wallpapers/` is Git-ignored. The APK
and CI use no private images.

## Curation

Choose a varied library with images that read well from across a room.
Prefer natural composition, authentic colors, compelling light and
moderate contrast. The Ambient Gallery preserves aspect ratio; the Home
backdrop may crop to fit the screen, so keep important subjects within
the central region. Do not artificially stretch portrait paintings.

| Collection | Creative direction |
| --- | --- |
| Landscapes | Mountains, coastlines, deserts, northern lights, forests |
| Wildlife | Animals in natural habitats, with deliberate negative space |
| Cities | Architectural subjects, street scenes and city skylines |
| Fine Art | Museum-quality public-domain landscape, impressionist and other original works |

Recommended starting sources:

- [Wikimedia Commons](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia):
  real photos and art; review each file's creator, license, attribution
  and reuse conditions. A category page is not evidence of an individual
  image's license.
- [The Metropolitan Museum of Art Open Access](https://www.metmuseum.org/hubs/open-access):
  select objects whose images are explicitly marked Open Access/CC0.
  Record the object page, title, artist, date and institution.
- Your own photos: retain appropriate credits locally and remove
  unnecessarily identifying metadata from display derivatives.

Do not substitute a search-engine thumbnail for the original source.
Do not treat personal use, or a link found on Pinterest, as a blanket
license to redistribute artwork. Keep a copy of the item-specific license
or rights statement where applicable.

## Local records

For each intentionally chosen file, keep its full source record in
`local-wallpapers/provenance.json` (ignored by Git). The following is a
schema-shaped example only; its placeholder values are not image sources.

```json
{
  "photos": [
    {
      "id": "alpine",
      "title": "Replace with accurate subject and title",
      "category": "landscapes",
      "creator": "Replace with credited creator",
      "source_page": "https://example.invalid/item",
      "license": "Replace with verified rights statement",
      "license_url": "https://example.invalid/license",
      "retrieved_on": "YYYY-MM-DD",
      "modifications": "Resized; no crop for gallery",
      "jpeg_sha256": "Replace with the 64-digit SHA-256 of the final local JPEG"
    }
  ]
}
```

Use the existing recognized wallpaper IDs listed in [Wallpaper packs](wallpapers.md).
Only match an ID when its actual label and subject are accurate. Each photo
needs a corresponding JPEG preview and may include the display-only
`<id>.credit.txt` file with a short, plain-text credit. The full provenance
record stays private and is not copied by the current TV importer. The
current importer checks size, JPEG marker, preview presence and credit
format; it is **not** full image-integrity or licensing validation.
The standalone offline inspector now checks the same recognized set, matching
previews, bounded JPEG structure/dimensions, duplicate bytes, credit format
and optional local provenance records. For a personal original photograph,
set `"rights_basis": "own-photo"` and allow `source_page` and
`license_url` to be null. Retain the rest of the record.

Run locally without ADB, without a device enrollment and without a network:

```sh
python3 scripts/validate-wallpaper-pack.py
python3 scripts/validate-wallpaper-pack.py --pack /path/to/local-wallpapers --require-provenance
```

The exit status is nonzero for structural errors. Missing provenance (including
its JPEG digest) is a warning unless explicitly required; missing display
credit is always optional. Create the digest from the final local JPEG,
not its thumbnail or downloaded source. For example on macOS:
`shasum -a 256 local-wallpapers/wallpapers/alpine.jpg`.
A mismatched digest rejects the record even in non-strict mode. When replacing
any photo at an existing ID, update the provenance and credit together or
remove their old records; digest matching cannot prove the credit is correct.
The JSON output contains counts, recognized IDs and generic diagnostics,
not credit strings, source links or personal filenames. JPEG marker and
dimension checks cannot fully decode pixels; completing a provenance record
does not prove the claimed license. The TV importer still has its existing
enrollment and validation guard. More flexible IDs are tracked by #30.

## Never publish the pack

Before any commit:

```sh
git check-ignore local-wallpapers/provenance.json
git diff --cached --name-only
```

Review filenames and metadata; do not commit the private pack, raw device
diagnostics, downloaded photo binaries or license documents containing
personal data. No download or import is required to test this feature.
