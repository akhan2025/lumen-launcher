# Optional idle gallery

Lumen can display your installed ambient artwork while its own Home screen
is inactive. Settings → **Idle gallery** offers Off (the default), 1 minute,
5 minutes, 10 minutes, or 30 minutes. No system setting is changed.

The countdown begins only when Home has loaded, the activity is resumed and
window-focused, its remote focus has settled, and no dialog, app launch, or
remote key hold is pending. Navigation, preferences, Home intents, or a
foreground transition discard prior inactivity. Once the countdown expires,
Lumen checks the local catalog and verifies a first decodable picture before
opening the gallery. The preflight tries at most twelve photos; if none decode
(or the catalog is empty), it consumes the attempt, even if later entries may
be playable. Lumen stays on Home without retrying until activity starts a new
idle period. The manual gallery remains available for all installed artwork.

The session resolves an enabled [exhibition schedule](wallpapers.md#time-of-day-exhibitions)
at actual idle entry, using device-local wall time. The first available
matching rule wins, otherwise it uses the saved ambient category (falling
back to All if that category has no installed artwork). It retains a snapshot of the chosen
photos, playback order, duration, framing and caption preferences; the Home
wallpaper and category settings do not change. The first frame is transferred
to the gallery, not decoded twice or kept as a second full-size cache.
Automatic playback begins only when artwork and foreground focus are ready.
A single photo remains on screen. Any ordinary navigation key (D-pad,
Select/Enter, Back, menu or number keys) ends the idle exhibit; its matching
release is consumed, restoring the prior valid Home target without launching
an app or moving focus. Manual gallery navigation works as before.

Power, volume, media, TV input and system Home actions keep their normal
system behavior. An idle gallery is not an Android screensaver: Lumen adds
no DreamService, wake locks, keep-awake flag, brightness changes, alarms,
accessibility hooks, or system screen settings. The TV may sleep or show its
own screensaver at any time. If another activity or window takes foreground,
idle playback ends; there is no attempt to hold or regain system focus.

Tests inject a monotonic clock and generate synthetic JPEGs in the isolated
emulator. They never read or modify the user's local picture collection.
