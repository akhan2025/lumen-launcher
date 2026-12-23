# Curated real-image pack (optional)

The source-only starter playlist in [ambient-curation-sources.json](ambient-curation-sources.json)
contains **49 individually checked sources**: 10 landscapes, 11 wildlife photos,
12 cityscapes and 16 fine-art objects. These include Matterhorn at twilight,
Moraine Lake, Namib dunes, Yosemite, elephant and puffin in habitat, Tokyo,
Venice, Istanbul, Prague, Hokusai, Hiroshige, Turner, van Gogh, Cole, Cézanne
and Vermeer. No generated imagery, downloaded pixels, private photos or
device/account information is in this list or committed to the repository.

This is an optional **local acquisition step**, not app runtime networking,
and it does not contact ADB or any TV. The launcher never automatically
downloads these photos. The sources were selected for a living-room display,
with original framing preserved (including tall paintings), varied light,
and a balance of wide scenes and more intimate subjects. The current 49
are only a starting point; additional local packs can follow the catalog
schema and the [provenance guidance](photo-pack-provenance.md).

## Source records

Each playlist row is a five-element array: category, unique local ID, provider,
source key (exact Wikimedia Commons file title or numeric Met object ID),
and a short, accurate display title. The actual author, rights statement
and source URLs are **retrieved from the individual source's API record** at
acquisition, rather than inferred from a search result or a work's age.

- [Wikimedia Commons reuse guidance](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia):
  33 photos with individual explicit CC BY or CC BY-SA grants, with source
  file pages and precise creator/attribution text; ambiguous metadata or
  extra restrictions cause a skip. Preserve attribution, license, source
  and changes when sharing and retain applicable share-alike terms for
  modified photos.
- [The Metropolitan Museum of Art Open Access](https://www.metmuseum.org/hubs/open-access):
  16 works marked public domain in the exact object API record
  ([API documentation](https://metmuseum.github.io/)), released under CC0.
  Record the object URL, artist, title, date and institutional identity.
  A famous artist does **not** mean every specific digital image is openly
  available. Several candidate objects were rejected by the API; no
  unrestricted-use inference was made.
- [Art Institute of Chicago Open Access](https://www.artic.edu/open-access/open-access-images)
  is another useful future source. It was tested for this curation round,
  but the image endpoint returned HTTP 403; it is not part of the starter
  playlist or downloader.

The curated list gives reproducible *source identities*, not frozen content
hashes or a license guarantee: providers can update files/records. Review
the current source pages, special attribution requirements, and relevant
third-party rights before redistribution. Nothing should be downloaded
through an account, token, scraped search thumbnail, or unrestricted mirror.

## Prepare the pack locally

From the repository root, with Python 3.9+ and Pillow:

```sh
python3 -m venv local-wallpapers/curation-venv
local-wallpapers/curation-venv/bin/python -m pip install Pillow
local-wallpapers/curation-venv/bin/python scripts/prepare-curated-ambient-pack.py
```

By default this creates the **new, Git-ignored** directory
`local-wallpapers/ambient-curation/`, leaving any installed or previously
prepared pack alone. This command intentionally downloads approved original
or provider-sized derivative images over HTTPS. It checks item-level rights
metadata and bounds each response; the output limit is under 200 MiB. The
script never replaces an existing pack, never saves original files, never
requests credentials, and restricts image requests/redirects to the two
providers' HTTPS hosts. It writes:

- `catalog.json`: local IDs, descriptions, category, display credit and
  the final JPEG/thumbnail byte counts and SHA-256 hashes.
- `<id>.jpg` and `thumbs/<id>.jpg`: fitted and re-encoded sRGB JPEGs, bounded
  at 2560×1440 and 320×180 respectively without crop or stretching.
  EXIF rotation is applied and embedded source metadata (including GPS)
  is removed in the final derivatives.
- `provenance.json`: full source/rights links, source title, creator,
  retrieval date, downloaded source and final digest, and modification description.
- `skipped.json`: rejected candidates or current fetch/decoder failures.
  A partial pack is valid as long as it contains at least one verified
  image; any skipped candidate results in a nonzero command exit status.
  Do not add an unverified candidate only to reach a target count.

The source retrieval is explicit and takes network access; the following
validation stage is offline, independent of installing the pack:

```sh
python3 scripts/validate-ambient-pack.py --pack local-wallpapers/ambient-curation --require-provenance
git check-ignore local-wallpapers/ambient-curation/catalog.json
git diff --cached --name-only
```

The curator tests are opt-in, use fake locally generated images only and
require no network:

```sh
local-wallpapers/curation-venv/bin/python scripts/tests/test_curated_ambient_pack.py
```

In the initial local review, all 49 output JPEGs and all 49 thumbnails
passed individual decode, dimension, digest and independent offline pack
validation; the final JPEGs plus previews occupied about 46 MiB. A visual
contact-sheet review excluded weaker crops/subjects and duplicate scenes.
Current results vary with source availability. Only the script and the
public source identifiers are publishable; keep the directory itself,
full provenance and visual review derivatives ignored. No physical TV
import is implied by preparing or validating a pack.
