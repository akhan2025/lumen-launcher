---
name: lumen-tv-ui
description: Design, implement or debug Lumen's TV home screen, rails, D-pad focus, settings and app grid. Use when changing Compose UI, remote navigation, layout, focus styling or media-card presentation.
---

# Lumen TV interface

Read [architecture](../../../docs/architecture.md) and [testing](../../../docs/testing.md). Paths below are relative to the repository root; Kotlin paths start at `app/src/main/java/app/lumen/tv/`.

## Approach

1. Identify the affected section and focus targets in `domain/HomeNavigation.kt` and `domain/HomePresentation.kt`. The navigation graph must work independently of visibility and lazy composition.
2. Inspect `ui/HomeScreen.kt`, `ui/HomeLayout.kt`, `ui/HomeChrome.kt` and the relevant rail, `FocusTile.kt`, `TopShelf.kt` or `AllAppsPanel.kt`. Preserve the existing sources of focus and scroll state rather than adding competing focus handlers.
3. For a layout change, define safe margins, card aspect ratios and which rows should fit in the first viewport. Keep HDMI, Settings and clock in a stable header; avoid reflow or whole-page movement on horizontal browsing.
4. Scroll the minimum distance needed to expose the focused item. Restore the last valid focus per row; skip empty rows. Handle removed items, long app lists, modal entry/exit, Back and return from app launch.
5. Use app banners and provider imagery when available. Keep focused styling in bounded accents, outlines or drawing layers that do not change tile measurements. Maintain readable contrast over varied wallpapers, legible media titles, and correctly sized progress bars. Don't replace artwork with generic gray squares or stretch images.

## Verify

- Extend `HomeNavigationTest`, `HomeLayoutTest` and/or `HomePresentationTest` for changed rules; add Compose coverage to `HomeScreenTest` for changed interaction behavior.
- Exercise both axes including first/last items, empty and populated Watch Next, missing artwork, settings, rapid reversals and a smaller viewport. Focus must never become stranded off-screen.
- Use [lumen-build-test](../lumen-build-test/SKILL.md); when authorized, check real remote navigation on TV. Separate simulated results from device observations.
- For suspected animation or scrolling jank use [lumen-performance](../lumen-performance/SKILL.md). Do not claim smoothness solely from a static screenshot or successful build.
