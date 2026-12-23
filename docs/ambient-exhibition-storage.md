# Personal exhibition persistence (#33)

Personal exhibitions retain only validated local artwork IDs and bounded labels.
They are independent of Home wallpapers, fixed Ambient category, playback order,
duration, caption, and framing. UI availability is resolved against the explicit
installed-artwork snapshot, not against arbitrary filesystem paths or a remote
catalog. Missing but syntactically valid members remain saved.

The private DataStore key `ambient_exhibitions` is a UTF-8 JSON string:

```json
{"version":1,"exhibitions":[{"id":"weekend","name":"Weekend","artworkIds":["alpine","local:example"]}]}
```

The existing key-less preference format reads as an empty, writable list; no
migration or rewrite is required. The schema has a 256 KiB encoded limit, at
most 12 exhibition records, at most 128 members per record, and the domain's
32-character name and stable-ID limits. The strict streaming parser recognizes
only root/array/record/member structure (maximum four levels), rejects duplicate
or unknown object fields and wrong value types, and never descends into unknown
nested content. Structurally valid records are normalized with deterministic
deduplication and validated ID/name rules.

If reading a malformed, unsupported-version, or oversized document, the
application projects an empty list with an explicit `exhibitionStorageStatus`.
The raw value remains unchanged and edits are refused rather than discarding
unknown data. A future recovery UI may offer a deliberate export/reset; no
silent reset exists. Other Home and Ambient edits never write this key.

The launcher action accepts an explicit list of installed Ambient entries,
copies the snapshot before dispatching a coroutine, and applies each edit to
the latest document within a single DataStore transaction. Concurrent membership
and independent settings writes cannot overwrite each other's results. Observed
preferences are copied before presentation in the Home view model.

The native tests use a newly created cache-file DataStore and synthetic IDs only;
they never read or write the actual launcher preferences. Host domain and view
model tests cover independent edit behavior and snapshot lifetime.
