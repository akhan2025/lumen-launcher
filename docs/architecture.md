# Architecture

Lumen is a single Android app (`app.lumen.tv`). There is no remote application service.

- `domain/` contains pure app-ordering, favorites, presentation/navigation and wallpaper rules.
- `data/` wraps platform app discovery, usage stats, TV provider listings, HDMI inputs, preferences and artwork loading.
- `ui/` composes the fixed header, editorial wallpaper masthead, horizontally browsable content and local scene rails, and modal settings. Logical focus state is maintained while scrolling so remote navigation does not rebuild the overall visual composition.
- `service/` contains the narrowly scoped opt-in Home redirect for a known Google TV component.
- `scripts/` contains host-side, recovery-aware deployment and measurement tools. Its fake ADB test boundary isolates migration logic from real device changes.

The ViewModel exposes a local UI state, reconciles system data on resume, and translates changes to the DataStore-backed preferences. UI launch actions are routed to Android activities and TV input intents; media stays in the provider's app.
