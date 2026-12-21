---
name: lumen-artwork-privacy
description: Improve Lumen's wallpaper library, app artwork, provider posters, progress-card imagery and rotation while respecting privacy, asset rights and bounded image loading.
---

# Lumen artwork and wallpapers

Read [wallpaper packs](../../../docs/wallpapers.md), [privacy](../../../docs/privacy.md#artwork) and [third-party notices](../../../THIRD_PARTY_NOTICES.md). Kotlin paths are relative to `app/src/main/java/app/lumen/tv/`.

## Choose the right source

- App artwork: prefer installed apps' TV banners or icons, with a neutral fallback. Keep image proportions intact; put focus accents around or over them without replacing the artwork.
- Watch Next: use references published by the provider; consult `data/ArtworkRules.kt` and `data/ArtworkLoader.kt`. Local resource/content references take precedence. HTTPS loads are opt-in, bounded, redirect-free, and disabled by default. Do not add title-search endpoints, scraping, telemetry, cleartext HTTP or permission workarounds. Missing art should degrade gracefully.
- Wallpapers: the public app ships a gradient fallback. Use locally imported, appropriately licensed photography or high art. The owner-only pack belongs under ignored `local-wallpapers/wallpapers/` and `thumbs/`, with matching recognized JPEG IDs, dimensions and limits in the docs. Keep provenance and attribution with the local pack. A noncommercial use case does not automatically confer redistribution rights.
- Preserve fixed display geometry and readable titles/progress over bright and dark images. Ensure rotation handles missing files and settings changes without flicker or memory growth. Inspect `data/WallpaperFiles.kt`, `domain/WallpaperRotationPolicy.kt`, `ui/WallpaperPicker.kt` and `ui/WallpaperBackground.kt`.

## Validate

Exercise missing/bad image references, inconsistent provider metadata, oversized or invalid files, online artwork disabled/enabled, switching and rotating wallpapers. Update `ArtworkRulesTest`, `WallpaperChoiceTest` and `WallpaperRotationPolicyTest` when changing their rules. Use synthetic or licensed fixtures with explicit provenance. Check that no downloaded pictures, private viewing data, full provider URLs or personal screenshots enter Git or packaged assets. If importing to a real device, enroll and obtain approval using [lumen-tv-device](../lumen-tv-device/SKILL.md) and run the documented wallpaper script.
