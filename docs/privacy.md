# Privacy and permissions

Lumen is a local launcher with no account, first-party server, analytics, advertising SDK, or title-search service. It uses Android APIs and the app's own local storage.

| Android permission / capability | Purpose |
| --- | --- |
| TV/Leanback package visibility | Discover installed, launchable TV apps and their artwork. |
| `PACKAGE_USAGE_STATS` | Rank apps using Android's usage statistics; requires special usage access. |
| `READ_TV_LISTINGS` | Read available Watch Next listings and provider playback metadata. |
| `INTERNET` | Load optional provider-published HTTPS artwork. The manifest disallows cleartext traffic. |
| Optional accessibility service | Work around manufacturer-specific Google TV Home dispatch on tested firmware. |

The staging script requests usage and TV listings access explicitly for Android user 0. If a provider or firmware denies access, rows and artwork may be incomplete. App hiding changes Lumen's own UI, not the installed apps.

## Artwork

Lumen first tries accessible local content or Android resource image references from the Watch Next publisher. When **Settings → Online artwork** is enabled (off by default for new installs), it may fetch validated, provider-published HTTPS poster/thumbnail URLs. Network traffic goes to the image host and may expose ordinary connection metadata (for example, IP address and timing) and the requested image URL to that host. Lumen does not send title searches to a lookup API. Requests have time and size bounds and do not follow redirects. Disabling Online artwork prevents subsequent HTTPS artwork loads; local references remain available. Providers control what data and artwork they make accessible.

## Local data

Favorites, pinned/hidden apps, wallpaper selection, wallpaper rotation and the artwork preference are persisted using Android DataStore. Android application backup is disabled for this release. Wallpapers are read from Lumen's app-specific external files directory. Listings and application information are consumed on the device, and artwork loading uses bounded in-memory caches. The optional host scripts save device identity and system recovery state locally; never commit or share that file.

## Home redirect

This is optional, only for a known Google TV Home component, and is unnecessary for normal app launch. The accessibility configuration subscribes to window-state changes from Google's launcher package, with window content retrieval disabled. A package/class allowlist and debounce restrict when it launches Lumen. It does not read arbitrary screen content, capture remote/key events, retain event contents or collect activity from other apps. The underlying Android accessibility framework provides the event delivery, so only enable this service on a trusted build after understanding its scope.


## Device controls and information

Device controls use explicit, system-only activities chosen from a small list
of public Android Settings actions. No settings are changed programmatically.
The information screen reads Android API level, the current display mode and
the app heap class/low-RAM flag only while opened. These fields are not
persisted or sent anywhere; no new permission, device serial, IP address,
notification listener, or network control is required. OEM availability
varies; if a specific page cannot be opened, use the system settings entry.


## Ambient gallery and app collections

Ambient Gallery reads only eligible JPEGs and optional bounded plain-text
credit sidecars in Lumen's app-specific wallpaper directory, plus the optional
app-specific ambient catalog and its manifest-referenced images. It does not
request broad media access, download images, keep the screen awake, or change
system screensaver settings. Opening the gallery does not mutate Home
wallpaper preferences. Personal exhibition names and artwork IDs, schedule
rules (including selected days and hours), app collections and Favorites are
local launcher preferences, not account or cloud data. The scheduler checks
the device's local time only when previewing rules or entering a scheduled
exhibit; it does not use location, alarms, background services, or network
requests. Idle playback is off initially, observes inactivity only in Lumen's
foreground Home, and consumes ordinary remote navigation key events, including the matching release,
only while its own idle exhibit has focus. No new service or permission is needed.
Neither gallery metadata nor the user's photo pack is uploaded.
