# Architecture

Lumen is a single Android app (`app.lumen.tv`). There is no remote application service.

- `domain/` contains pure app-ordering, favorites, presentation/navigation and wallpaper rules.
- `data/` wraps platform app discovery, usage stats, TV provider listings, HDMI inputs, preferences and artwork loading.
- `ui/` composes the fixed header, three Home layouts, horizontally browsable content and local scene rails, and modal settings. Logical focus state is maintained while scrolling so remote navigation does not rebuild the overall visual composition.
- `service/` contains the narrowly scoped opt-in Home redirect for a known Google TV component.
- `scripts/` contains host-side, recovery-aware deployment and measurement tools. Its fake ADB test boundary isolates migration logic from real device changes.

The ViewModel exposes a local UI state, reconciles system data on resume, and translates changes to the DataStore-backed preferences. UI launch actions are routed to Android activities and TV input intents; media stays in the provider's app.

## Multi-preset Home

The single Home ViewModel owns real sources and DataStore preferences. A stable
`HomePreset` ID is the only new layout setting; unknown IDs default to Gallery.
Selecting a different layout starts a fresh Home focus/viewport lifetime while
keeping the ViewModel, other preferences and system launcher configuration unchanged.

`homeRows` supplies both visual section order and the D-pad graph. Gallery starts
with Favorites below the wallpaper masthead; Cinema starts with the most recently
engaged real provider program when available; Essential uses a fixed vertical
shortcut lane alongside shared app/media rails. Header and Essential sidebar
are excluded from body scrolling. Missing optional sections have no focus
targets. The logical focus history and minimum-distance reveal policy stay
independent of artwork, focus styling, clipping and lazy composition.

The provider's artwork references and bounded cache are shared by media cards,
Cinema feature and program details. Artwork can change on actual provider data
updates, never just because a tile receives focus. Playback progress and time
remaining use one bounded domain rule and are omitted when unknown. The panel
focus policy retains a valid option key through menu updates.
