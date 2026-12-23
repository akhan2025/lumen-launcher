# Contextual Home and Ambient experience

This is the next development phase, stacked on draft PR #23. It is not a
request to change a user's system launcher, firmware, or physical television.
All new functionality is local, opt-in where it changes Home, and tested
on disposable fixtures. The default unconfigured Home should look as before.

## Delivery order and acceptance

| Ticket | Scope | Depends on |
| --- | --- | --- |
| [#24](https://github.com/akhan2025/lumen-launcher/issues/24) | Explicitly enabled collection shelves on every preset | #18, PR #23 |
| [#25](https://github.com/akhan2025/lumen-launcher/issues/25) | Shelf visibility, ordering and management access | #24 |
| [#27](https://github.com/akhan2025/lumen-launcher/issues/27) | Local ambient categories, counts and selection | #17, PR #23 |
| [#28](https://github.com/akhan2025/lumen-launcher/issues/28) | Playback interval and shuffle without immediate repeats | #27 |
| [#29](https://github.com/akhan2025/lumen-launcher/issues/29) | Exhibition-style controls, typography and fit | #27, #28 |
| [#30](https://github.com/akhan2025/lumen-launcher/issues/30) | Expand permitted real-image packs with provenance | #27 |
| [#26](https://github.com/akhan2025/lumen-launcher/issues/26) | Explore optional local contextual suggestions | #24, #25 |

## Contextual Home design

Collections are explicit user intent: a film-night collection, sports
collection, family collection, or a collection of favorite music apps. They
are not a new app ranking algorithm. Prefer a short, bounded sequence of
collection shelves after primary content, with their own durable identity
and member order. All Apps remains accessible, and Favorites retains its
existing semantics.

The same app can be in several shelves and Favorites simultaneously; focus
identity must distinguish both the shelf and the app. The common D-pad
navigation graph, keyed requesters, lazy horizontal row state and measured
vertical section boundaries must describe the same visual order. Removing
or disabling a collection must never strand focus or jump between unrelated
rows repeatedly. Preserve the stationary header and the Essential sidebar.
Avoid focus-dependent dimensions, image decoding on keypress, or per-item
full-screen redraws.

An adaptive suggestion experiment is intentionally separate. Evaluate it
only after manual shelves are reliable. Any suggestion surface must remain
optional and use only data already locally available; keep the suggestion
snapshot stable during navigation. No inference of sensitive behavior,
additional permissions or remote tracking.

## Ambient design

Start with the existing recognized, local JPEGs: All, Landscapes, Wildlife,
Cities and Fine Art. Show actual installed counts, not a remote catalog.
Keep Home wallpaper preferences separate. Selecting a category opens a
full-screen exhibit; explicit scene entry should still begin with that
photo even when a different preferred category was chosen. Missing and
damaged local photos must not cause a looping decoder or unusable dialog.

The exhibit is a user-initiated panel rather than an Android screensaver.
Give the user control of playback, duration, ordering and categories, and
preserve original photo framing and attribution. Start paused by default.
Pause on loss of window/activity focus and do not change system sleep
policy. A shuffle cycle should visit all eligible photos before restarting.
Keep decode memory bounded and do not prefetch an entire pack.

## Test and review gates

- Prior P1 collection-create focus regression remains a gate to the base PR.
- Domain behavior: preference migration, stable rows and ordering, photo
  category selection, playback cycle and missing-image behavior.
- Persistence and D-pad behavior: actual Android Compose/instrumentation,
  save confirmation, cross-preset Home navigation, returning from gallery
  to its invoking focus, and independent Home wallpaper selection.
- CI build/lint, permissions/export checks, and native screenshots with
  synthetic data only. Compare fixed-header, horizontal and vertical
  frame behavior before claiming faster performance.
- Keep branches drafts until review and explicit merge; no physical-TV
  installation, ADB commands to its address, or firmware changes in this phase.

## Exhibition design comparison (#29)

The editorial salon is the selected direction: one featured collection, four
smaller image-led category cards, and a separate, stable D-pad control strip.
A single immersive hero that changed on every focus movement would offer a
larger canvas but cause unnecessary decoding and visual instability. A plain
settings-style list would be fast but would hide the collection's character.
Use stable representative previews rather than an animated background.

For the exhibit itself, default to original-aspect black matte and discreet,
temporary title/attribution with a separate remote legend. Offer full-bleed
crop and hidden captions as explicit preferences. Keep the original photo
ungraded; do not stretch it, blur its background continuously, or allocate
a second full-resolution image for framing changes. The smaller 720p viewport
uses compact typography and margins. Native test evidence must be produced
with synthetic artwork at 1080p and 720p, not the user's real collection.

## Real-image curation

See [Photo pack provenance](photo-pack-provenance.md) and [Curated real-image pack](ambient-curation.md). Public repository source
includes no downloaded photographs or privately obtained artwork.


## Next ambient phase

| Follow-up | Scope |
|---|---|
| [#33](https://github.com/akhan2025/lumen-launcher/issues/33) | Personal and themed exhibitions: stable bounded local memberships and a remote-friendly editor |
| [#34](https://github.com/akhan2025/lumen-launcher/issues/34) | Optional local-time exhibition rules, resolved at entry rather than background alarms |
| [#35](https://github.com/akhan2025/lumen-launcher/issues/35) | Off-by-default gallery activation only while Lumen Home is visible and inactive |
| [#36](https://github.com/akhan2025/lumen-launcher/issues/36) | Profile gallery entry/return, avoid redundant scanning and verify measured latency improvements |

Implement and review these independently, after the exhibition runtime gate.
Prefer a stable selection identity shared by fixed categories and user
exhibitions; a manually chosen category must not silently change because a
scheduled or idle session opened. Scheduling must not alter the system
screensaver or wake/sleep policies; idle activation applies only to the
foreground Home activity and must consume the wake-up key without launching an
unintended app. Retain one bounded full-image decoder and small representative
previews. Use fake clocks and synthetic imagery for regression testing.
