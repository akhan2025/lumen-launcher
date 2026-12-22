# Personal app collections

From any Home layout, open **All apps** and press Up from the first app row to reach **Collections**. You can also find **App collections** in Settings.

- Choose **New collection**, then name it using the on-screen D-pad keyboard. Aa changes letter case; digits, spaces, hyphen, apostrophe and Backspace are provided. Choose Save to create it. Once saved locally, the new collection opens with Manage focused. Names are limited to 32 characters and duplicate names (ignoring case) are rejected.
- Open a collection → **Manage** → **Choose apps**. Press OK to add or remove an installed, visible app. Then Back returns to management; Back again shows the launchable collection grid.
- Hold OK on a collection app to **Move earlier**, **Move later**, or remove it from that collection. These changes do not alter the installed apps or your Favorites.
- Manage also allows renaming and deleting a collection. Deletion asks for confirmation. The collection library supports up to 24 groups of up to 256 app references.
- **Favorites order** in the Collections library allows manually ordering Favorites across all three Home layouts. The first actual move saves the automatic suggestions as an explicit ordered list. Reset favorites in Settings returns to usage-based suggestions.

All app groups and orders are saved locally alongside existing launcher preferences. They are independent of the selected Home layout and require no new permissions or network access. Hidden and uninstalled apps are never shown in a collection's launch grid, but their references are retained so they reappear if the app becomes visible again. Manage → Remove unavailable apps permanently clears those references after confirmation. Missing, corrupt or legacy collection data does not prevent Home from loading.

### Optional Home shelves

Open a collection → **Manage** → **Show on Home** to add its shelf below Favorites and any Watch Next row in every layout. Existing and new collections start library-only. Up to four collections can be enabled at once; each shelf previews the first twelve visible apps in membership order and has an **Open collection** tile for the complete grid. Collections with no currently visible apps do not occupy a row. Hide a shelf via **Hide from Home**; the collection remains in the library.

For enabled collections, **Home shelf order** → **Move earlier** or **Move later** changes the shelf's position across all layouts without changing app membership or order. The position and available moves are shown. Move controls stay in the same place at the first or last shelf, with boundary feedback; OK at a boundary is a no-op. Holding OK on a Home shelf app offers contextual membership controls. Each shelf remembers its own D-pad position independently, even if an app also appears in Favorites or another shelf. **Open collection** returns to its invoking tile on Back; the collection's Manage page offers **All collections**.

## Validation

Pure Kotlin tests cover limits, names, ordering, malformed data, deletion, missing app references and favorites. On Android, the codec tests exercise the platform JSON implementation; ViewModel tests cover persisted state across recreation and preset changes. Compose instrumental tests cover D-pad naming, collection membership, moving apps, favorites ordering and returning focus to the invoking Home tile. Native coverage also verifies contextual shelf identities, remote visibility and shelf ordering; the review captures synthetic collection-library, app-grid and Home shelf frames. Run these on an authorized disposable Android TV emulator only.
