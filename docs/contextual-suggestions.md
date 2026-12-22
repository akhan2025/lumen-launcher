# Contextual suggestions exploration (#26)

The first implementation deliberately gives the viewer manual collection
shelves. This exploration concerns what *contextual* should mean after that
foundation, without a new tracking system.

## Current signals

Lumen's existing optional Android Usage Access query aggregates foreground
time over approximately the last 30 days. It produces a duration per app,
not a launch timestamp, daily session history, mood, household identity,
or time-of-day model. The visible app list is ordered by pins, existing
usage totals and deterministic labels/IDs. Favorites already use this list
for automatic suggestions when there is no explicit favorite selection.
Watch Next is provider-published content, not Lumen's viewing history.

We should not relabel alphabetical apps as recently used, or claim to know
a viewing routine from aggregate durations. Permissions can be absent or
revoked. Do not add a new usage-event collector for this exploration.

## Compare concepts

| Concept | Viewer experience | Data | Advantages | Drawbacks |
| --- | --- | --- | --- | --- |
| Manual collection shelves | Film night, Sports, Music, Family — explicit groups | Saved collection preferences | Predictable; no new permission; reliable offline | One-time setup |
| Scheduled collection spotlight | A single selected group becomes a shortcut during a user-defined time window | Local clock and explicit schedule | Meaningful context without observation; respects explicit intent | Needs schedule editor, overlapping/day-wrap rules |
| On-device familiar apps | Optional small "Frequently used" shelf | Existing ranked app list, only with usage access | Low setup; no additional permission | Overlap with automatic Favorites, cannot infer recency or schedules |
| Provider shortcuts | Continue a real program or jump to an already published provider/action | Existing Watch Next and installed apps | Direct path to intent | Provider availability varies; already partially covered by Watch Next |

## Recommended follow-on prototype: scheduled collection spotlight

A single optional, fixed-position shortcut titled with the actual collection
name (for example, Film night) could be most distinct from a static list.
The user chooses the collection, start/end time, days, and can switch the
shortcut off. Consider no schedule by default and no automatic suggestions
without explicit opt-in. A local time schedule is not a model of the user.

Evaluate these rules before implementation:

- No extra permissions, network, alarm, wake lock, personal telemetry or
  background monitoring. Compute eligibility from the local clock at a
  safe Home entry; do not update row identity or reorder during navigation.
- A schedule crosses midnight correctly; resolve overlaps through explicit
  priority rather than changing choices unpredictably. Explain DST and
  time-zone behavior (device local wall clock).
- Empty/missing/hidden collection references are omitted. If the currently
  focused row must disappear on return to Home, choose a documented nearby
  stable target.
- A scheduled shortcut opens the full collection via a normal D-pad action;
  it need not duplicate the complete app shelf. Keep the static collection
  order and manual Favorites intact.
- Provide a visible settings route to edit or remove schedules; never infer
  or name sensitive interests, family roles, or viewing behavior.

## Decision gate

Compare screenshots and navigation of the three layouts with the manual
shelf baseline before approving an additional permanent row. Separately
measure repeated vertical navigation using stable synthetic data. If the
spotlight duplicates a user's existing shelf without making a common action
easier, omit it instead of adding visual noise. No implementation or
additional data collection is authorized by this design note.
