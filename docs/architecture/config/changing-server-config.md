# Changing server configuration

When you submit changes to [server settings](../../config/server.md) through
the [configuration UI](../../UI/settings-screen.md), the client sends a draft
value for every remotely editable field in the snapshot, not the whole file.
A bit mask identifies the fields you changed.

The server first rejects malformed packets. It then uses the sender's
[server-side identity](../security.md) to check
[edit permission](../authority/server-config.md). For an authorized sender,
it validates the update and merges the selected fields into its current
settings. If the merge succeeds, the server applies the result in memory and
tries to save it. It sends no acknowledgement.

Presentation policy edits use a separate route. The client matches each
response to its request by ID.

See [configuration revisioning](revisioning.md) for persistence and recovery,
[rate policy](rate-limit.md) for send limits, and
[marker lifecycle](../authority/marker_lifecycle.md) for how `syncDuration`
affects marker expiry.

## Update surface

The remote update surface contains these top-level fields:

- `defaultChannelMode`
- `playerTrackingEnabled`
- `msToRegenerate`
- `rateLimit`
- `syncDuration`
- `budgetDelayNotificationsEnabled`
- `loggingProfile`
- `previewMonitorEnabled`
- `trackingMonitorEnabled`
- `easterEggFrequency`

plus `inventory` administration settings catalogued by
[server configuration](../../config/server.md#inventory-policy-object). Each
inventory cap or multiplier that has an unlimited mode is one atomic leaf. Its
unlimited flag and its retained finite value are selected and replaced
together. Validated values are handled exactly rather than through binary
floating-point arithmetic. Integer values are not rounded to UI-only adjustment
stops. Decimal values retain the exact grid constraints owned by
[server configuration](../../config/server.md#inventory-policy-object). The two
finite display/frame size scalars have no unlimited flag. Each is a single
finite leaf selected and replaced as one value. Each Tracking partition switch
is a separate boolean leaf, not a numeric slider or an unlimited-mode pair. The
logging profile and Easter egg frequency are independent enum leaves, each
selected by its own mask bit and replaced as one complete value.

`pingDistance` is explicitly outside this transaction. It is a JSON-only
server setting catalogued by [server configuration](../../config/server.md) and
consumed by the [range](../picking/range.md) acceptance contract. The
presentation sampling members are likewise file-only and are not carried here.
The per-target-type field policy has its own route described below.

The transaction carries a changed-field selection together with the complete
remote-surface values. The selection is a bit mask with one stable bit per
surface leaf. It identifies the fields to update, not their values. Bit
positions are numbered from zero, starting at the least significant bit:

| Bit position | Selected leaf |
| --- | --- |
| 0 | `defaultChannelMode` |
| 1 | `playerTrackingEnabled` |
| 2 | `msToRegenerate` |
| 3 | `rateLimit` |
| 4 | `syncDuration` |
| 5–25 | The twenty-one numeric `inventory` leaves, in their fixed [wire order](../network/protocol.md#server-configuration-routes-server-config-request-v6-server-config-update-v6-server-config-snapshot-v6). |
| 26 | `budgetDelayNotificationsEnabled` |
| 27 | `inventory.tracking.distinguishFaces` |
| 28 | `inventory.tracking.distinguishPlayers` |
| 29 | `loggingProfile` |
| 30 | `previewMonitorEnabled` |
| 31 | `trackingMonitorEnabled` |
| 32 | `easterEggFrequency` |

The mask is a nonnegative 64-bit integer. The all-fields mask (`8589934591`)
sets bits 0 through 32. Higher bits are unknown. The inventory-only mask
contains exactly bits 5–25, 27 and 28. Bit 6 selects both the pending-memory
mode and its retained finite value.

The mask identifies which leaves the sender changed. It is not a partial
snapshot. The complete fixed-shape values must remain valid even when their bit
is unselected. A missing, zero, unknown, or malformed selection, or an otherwise
invalid update, performs no mutation. Which fields become dirty and when a plan
is produced are UI planning details owned by
[configuration UI](../../UI/settings-screen.md). Wire encoding and rejection
of non-canonical, negative, overflowing, overlong, or unknown-bit selections
are owned by
[network protocol](../network/protocol.md#server-configuration-routes-server-config-request-v6-server-config-update-v6-server-config-snapshot-v6).

## Separate policy selector route

The per-target-type presentation field policy is read and changed through its
own versioned route, not through this server-configuration transaction. The
selector route never travels on the server-configuration request, snapshot, or
update routes and does not extend or replace the update surface. Exact route
identifiers and wire grammar are owned by
[network protocol](../network/protocol.md). Its rule-view disclosure,
correlation, revision, and mutation semantics are owned by
[presentation snapshot](../presentation/presentation_snapshot.md). Who may read
or mutate is owned by
[server configuration authority](../authority/server-config.md).

## Snapshot request and correlation

A snapshot request carries a positive request identifier and asks for the
server's current authoritative values. It is not an edit, and any connected
player may send one. The snapshot covers the complete remote surface defined in
[Update surface](#update-surface) and is accepted or rejected as one whole.
The response is bound to that identifier. A response is accepted only while the
initiating request is still pending on the same connection, the snapshot is
non-null and safe, and the response's positive identifier exactly matches that
pending identifier. A response that arrives after closing, disconnecting,
permission revocation, or a later opening is stale and is rejected in full.

The response's `canEdit` value is a UI hint on the returned snapshot. The
request identifier correlates that response with its request. A response whose
hint is false is still an authoritative snapshot. It may be displayed
read-only, but it never enables editing. What grants edit authority is owned by
the [editing authority](../authority/server-config.md). Trusted server-side
enforcement is owned by
[server enforcement](../security.md#server-configuration-update-enforcement).

An accepted response supplies the authoritative values used by the client's
server-settings state. Draft initialization and the connection, screen, and
permission lifecycle are owned by
[configuration UI](../../UI/settings-screen.md). The correlation and
stale-response rules above continue to govern when a response is accepted.

In this example, a player with edit permission changes an ordinary server
setting. Switching categories keeps the draft open. When the player
[closes the settings screen](../../UI/settings-screen.md#client-configuration-loading-edits-and-close),
the local save succeeds and the client sends the valid update on the same
connection.

```mermaid
sequenceDiagram
    accTitle: Server settings snapshot and update
    accDescr: The server replies to a snapshot request. After saving locally, the client sends a masked update. The server applies the change and tries to save it without sending confirmation.
    participant Client
    participant Server
    participant File as Server file
    Client->>Server: REQUEST (requestId)
    Server-->>Client: SNAPSHOT (same requestId, canEdit, values)
    Client->>Client: Edit draft locally
    Client->>Client: After local save, mark draft clean
    Client->>Server: UPDATE (field mask, all remote values)
    Server->>Server: Recheck edit permission
    Server->>Server: Merge and apply selected fields
    Server->>File: Attempt write
```

The server [does not acknowledge `UPDATE`](#no-update-result), so closing
the screen cannot confirm that the server saved the change. A failed write
leaves the applied settings in memory. Edits to the
[presentation policy](#separate-policy-selector-route) use a separate route
that returns a response.

## Merge semantics

The server starts with the current authoritative snapshot and replaces only
the fields selected by the update. The logging profile can then affect the two
monitor switches, as described below. `easterEggFrequency` keeps its merged
value under every logging profile.

The final logging profile and both monitor switches are selected from the
update's selected values or the current authoritative snapshot before their
relationship is resolved. A monitor-only update may therefore enable a switch
when the current authoritative profile is already `DEBUG`. An update that
selects `DEBUG` and a true switch in the same packet may also enable it. The
resolved candidate is then normalized. If its final profile is not `DEBUG`, both
monitor switches become `false` even when their bits are unselected, and that
normalized candidate is validated and may be assigned. A later update that
selects `DEBUG` does not restore a switch that this relationship already
cleared. The derived clear is an explicit relationship exception to the
ordinary preservation of unselected fields.

A malformed, missing, unknown, or zero field selection has no effect. If no
current authoritative snapshot exists when a valid update arrives, the merge
produces no result and no mutation.

The masked merge also validates the two display/frame size scalars as a pair.
Each selected scalar is merged with the current authoritative value of the
other, and the merged pair is checked before any assignment. A conflicting
merged pair rejects the whole update atomically: the update is not applied, no
unselected leaf is adjusted, and the authoritative snapshot is left untouched.
This transaction boundary is distinct from file-load normalization, which is
owned by [server configuration](../../config/server.md#inventory-policy-object)
and resolves a persisted conflict by lowering the display value under frame
priority.

## Server apply order and persistence

A client draft, including a profile change that clears either monitor switch in
that draft, is planning state only. It changes no authoritative value and starts
or stops no collection until a valid update reaches this path.

The packet-facing server path processes an update in this order:

1. a corrupt or structurally invalid packet is rejected without reaching any
   later stage
2. the trusted server-side identity and permission check runs before any
   configuration state is touched ([security](../security.md))
3. the update is validated and merged. A rejected update leaves the
   authoritative values unchanged
4. for an applied update, the selected fields and the profile-derived monitor
   state are assigned, the configuration is validated, a selected logging
   profile is published to the server logging runtime, and a persistence write
   is attempted.

Packet acceptance follows the [network protocol](../network/protocol.md). A
structurally invalid frame is rejected before the transaction.

User-visible admission ordering for marker creation is separate and owned by
[target validation](../authority/target_validation.md). Rate-field semantics are
owned by [rate policy](rate-limit.md), and the lifetime meaning of the
synchronization-duration field is owned by
[marker lifecycle](../authority/marker_lifecycle.md). Applied Tracking
partition edits follow the inventory owner's
[next-scan transition](../presentation/inventory.md#certified-tracking-observation-pools),
not an immediate restart or invalidation of running scans.

## No update result

There is no update-result or acknowledgement packet. Before dispatching a valid
plan, the client marks its draft clean and sends the update through a void send.
It does not wait for a success response, reload a snapshot, or retry a send
that could not be delivered. The separate policy selector route has its own
correlated response, owned by
[presentation snapshot](../presentation/presentation_snapshot.md). A clean
client state therefore means only that the client stopped tracking the local
draft as dirty. It is not evidence that the server accepted, applied, or
persisted the update.

Applying a mixed update can also trigger the handler's update notification
(reinitializing server-side state and re-broadcasting rate policy) even when the
subsequent persistence attempt fails. A logging-profile-only update publishes
the selected profile and attempts persistence without that domain update
notification. A persistence failure is not reported back to the client, and the
already-applied assignment, including a published profile and any
profile-derived monitor clear, is not rolled back. Persisted-state recovery,
migration, and future-version protection are owned by
[configuration revisioning](revisioning.md).
