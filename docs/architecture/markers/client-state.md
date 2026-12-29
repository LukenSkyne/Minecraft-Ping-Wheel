# Client marker state and display

The server sends marker snapshots, removals and same-target winner assignments.
The client stores each marker record and shows it only until its local display
deadline, which is an upper bound. An authoritative removal can end display
earlier, and packet loss has a separate synchronization fallback. The server
chooses the same-target winner for each recipient. The client uses that winner
as the HUD primary when it is available, chooses what content to show, and keeps
outline target selection separate from the HUD.

- [Marker lifecycle](../authority/marker_lifecycle.md) explains how long the server keeps a marker.
- [Ping winner](../authority/ping_winner.md) explains how the server chooses a winner for each recipient.
- [Network protocol](../network/protocol.md) describes which messages the client accepts.
- [Presentation snapshot](../presentation/presentation_snapshot.md) explains which values the client may receive and when it keeps or discards them.
- [Names and chat](../rendering/names_chat.md) describes how the client announces a new marker.

## Record states and lifetimes

A server-active marker, a synchronized client record and a locally visible
marker are related, but they are not the same thing. The client record state
enum has only `SYNCHRONIZED` and `STALE`. `EXPIRED` is an authoritative removal
reason, not a third client state. Client bookkeeping is main-thread local and
retains enough state to tolerate packet ordering and packet loss.

The client retains the server-carried logical key separately from the physical
target and anchor. It keeps that key through upserts, copies, stale transitions
and winner fallback. All same-target sibling, HUD, outline and winner
comparisons below use that frozen key. Client structure resolution changes
presentation subjects only. It cannot reconstruct or replace the key from the
current world. [Target model](../identity/target_model.md#frozen-logical-block-groups)
owns the identity boundary.

- The record has an independent visual deadline. It is visually active only
  while its display time base is strictly before that deadline. Reaching the
  deadline does not by itself delete a synchronized record.
- The synchronization fallback deadline is a per-record derived value, not a
  user display setting. It recovers from a missing authoritative removal and
  governs a possible transition to `STALE`. It is not the independently selected
  visual deadline. Its time base follows the record's display mode as described
  below.

During fallback housekeeping, the client considers a `SYNCHRONIZED` record for
transition or deletion only once its own fallback deadline is due. Before then,
an elapsed visual deadline leaves the synchronized record stored.

## Visual deadline fixing

The display-duration policy is sampled for the first successful insertion of an
ID. That sample fixes the record's visual deadline.
[Client configuration](../../config/client.md) catalogues the
`markerDisplayDuration` configuration key, its follow-server sentinel and its
legal values.

Follow-server mode takes the snapshot's frozen server tick span, from the
authoritative arrival and expiry ticks, as the full visual span. This already
includes any [Easter egg lifetime extension](../authority/marker_lifecycle.md#easter-egg-lifetime).
Counting starts at the first game-time sample received after insertion. It advances
only with later received vanilla world `gameTime` increments. The sample
interval containing receipt is not charged, so server-to-client delay does not
shorten the span. The client does not substitute wall-clock time or an assumed
20 TPS. A mid-session server tick-rate change and a genuinely paused world
therefore affect the remaining display.

A custom local duration is measured in local client ticks. Its configured value
is a local-duration preference, not a promise of the same real elapsed time
under a non-20 TPS timeline.

Changing the local setting affects only newly inserted records. When the
client accepts a refresh for the same ID, it updates the stored data and
restarts the synchronization fallback. The original visual deadline stays
fixed, even if the server retransmits the marker or refreshes an external target.

## Synchronization fallback time base

In follow-server mode, the fallback clock starts when the client inserts the
record or accepts a refresh for the same ID. Starting with the next observed
sample, the client counts advances in vanilla world `gameTime` against the
record's frozen server tick span. It skips the interval containing the update.
Once the span elapses, the local grace period applies.

A custom-duration record derives the fallback in local ticks. The follow-server
game-progress rule does not apply to it.

The client applies a valid `EXPIRED` as soon as it arrives, even if time
remains on either clock. The transition table below shows the result for
each display mode.

## Live entity display position

For an entity target, the marker follows a live world point only when the render
lookup and the optional current parent frame both yield a trusted finite point.
An absent or removed entity, an unavailable render frame or a non-finite
projection leaves the existing position tracker at its last live point, or at
the authoritative anchor before any live point has resolved. A later successful
point resumes following. A frame failure is not a permanent invalidation.

The render frame projects only the interpolated base position. The current
native bounding-box height is added along world up and is not rotated or scaled
by the parent. The cancellation candidate helper uses the same current-tick
top-center definition. When that point is unavailable, cancellation falls
through to the existing presentation or anchor fallback owned by
[wheel](../picking/wheel.md#cancel-marker-selection).
[Sable](../../integrations/sable.md#transformed-entity-frames-and-frozen-block-proof)
owns parent-frame resolution and provider failure boundaries.

## Client record and visual-state transitions

**What if the removal message never arrives?** Consider a single marker with
a custom local duration and no other markers for the same target. When the
fallback deadline arrives, the client keeps the record as `STALE` if it has
display time left. Otherwise it deletes the record.

```mermaid
stateDiagram-v2
    accTitle: Local loss recovery for a single marker
    accDescr: When fallback is due, the client deletes a record whose display time has elapsed. Otherwise it keeps the record as STALE. An accepted refresh for the same ID restores synchronization without extending display time.
    direction TB
    SYNCHRONIZED --> STALE: Fallback due, display active
    STALE --> SYNCHRONIZED: Accepted same-ID refresh
    SYNCHRONIZED --> [*]: Fallback due, display ended
    STALE --> [*]: Visual deadline reached
```

Only a record that became `STALE` through local fallback can return to
`SYNCHRONIZED`. The client must accept a newer snapshot for the same ID while
it still holds the record. An authoritative removal blocks that recovery by
leaving a tombstone, even when `EXPIRED` lets the marker stay visible.

| From | Event or condition | Record result | Visual result |
| --- | --- | --- | --- |
| No record | The client accepts a creation snapshot for a marker ID with no removal or eviction tombstone. | Insert `SYNCHRONIZED`. Derive the fallback expiry and fix the visual deadline. If the script ID is not `NONE`, start [Easter egg playback](easter-eggs.md#playback) at acceptance. | The marker is eligible for display until its visual deadline. |
| `SYNCHRONIZED` or `STALE` after local fallback | The client accepts a newer snapshot for the same marker ID. | Update the stored data, restart only the synchronization fallback and set the state to `SYNCHRONIZED`. Keep the Easter egg playback origin. | Keep the original visual deadline. If it has passed, the marker stays hidden. |
| Any stored record | The client rejects a snapshot for the same marker ID, for example because its Basic revision has not increased or its script ID differs from the stored script ID. | Keep the record, its state, its fallback deadline, its script ID and its playback origin unchanged. | Visibility and the visual deadline stay unchanged. |
| `SYNCHRONIZED` | The local visual deadline is reached before its synchronization fallback is due | The synchronized record remains stored for later accepted updates and fallback processing. | It stops appearing in the renderable-record projection and cannot be exposed by the HUD winner slot or the outline target. |
| `SYNCHRONIZED` or `STALE` | Reason-aware authoritative removal `EXPIRED` in follow-server display mode | Tombstone and delete the record immediately. | No stale visual is retained after the client accepts `EXPIRED`. |
| `SYNCHRONIZED` or `STALE` | Reason-aware authoritative removal `EXPIRED` in custom local display mode, while the visual is active and no synchronized same-target sibling exists | Tombstone the ID and retain or change the record as `STALE`. The tombstone blocks same-ID restoration. | Keep the stale visual until its independent visual deadline. Here the server expires first, while a longer local display duration remains. |
| `SYNCHRONIZED` or `STALE` | Authoritative `EXPIRED` when the visual has already elapsed, or when a synchronized same-target sibling supersedes it | Tombstone and delete the record. | No stale visual is retained. |
| `SYNCHRONIZED` or `STALE` | Authoritative `CANCELLED`, `TARGET_INVALID` or `OWNER_DISCONNECTED` removal | Tombstone and hard-delete immediately. | The visual deadline does not defer these reasons. |
| `SYNCHRONIZED` | Its fallback deadline is due. Fallback housekeeping first removes stale same-target siblings, then finds either an elapsed visual deadline or another synchronized same-target record | Delete the synchronized record. | It is not renderable. |
| `SYNCHRONIZED` | Its fallback deadline is due, its visual remains active, and no other synchronized same-target record exists | Remove stale same-target siblings, then change this record to `STALE`. | Keep this record's visual to its fixed visual deadline as loss recovery. |
| `STALE` | Its own fallback-housekeeping branch finds its visual deadline elapsed | Delete the stale record. | It is not renderable. |
| `STALE` | Its own fallback-housekeeping branch finds its visual still active | Retain the stale record. Its already-past fallback deadline is not a second deletion condition. | It remains renderable. |
| `STALE` | A synchronized same-target record reaches its own fallback deadline and is processed | Delete this stale record as a same-target sibling before the synchronized record's transition or deletion decision, even if this stale record's visual remains active. | It is not renderable. |
| `STALE` | A newly synchronized marker for the same target but a different ID arrives | Delete stale same-target records before exposing the new synchronized record. | The fresh marker supersedes stale visuals for that target. |
| `STALE` | An authoritative winner update names an already-known synchronized marker for the same target | Delete stale same-target records before the synchronized winner is exposed. | The synchronized marker supersedes stale visuals for that target. |
| No record | An authoritative removal arrives before its created-marker snapshot | Tombstone the ID and clear any winner slot or retained outline history that named it. | A later delayed create is ignored, so it never becomes visible. |
| Any stored record | Client-store clear | Delete all records, winner slots, retained outline history and removal tombstones. | No records remain visible. The clear is not a permanent cross-clear history. |

When local housekeeping deletes a record after its visual deadline, the client
also evicts that marker's retained presentation values and leaves a
session-scoped eviction tombstone. A delayed same-ID create therefore cannot
resurrect the marker in that session.
[Presentation snapshot](../presentation/presentation_snapshot.md#client-retention-and-display)
owns the eviction-tombstone retention rule. Automated coverage of the complete
production orchestration remains a gap tracked in
[verification](../../testing/verification/identity-authority.md).

The fallback branches above depend on the record's state. A visually expired
`SYNCHRONIZED` record remains stored until its own fallback deadline is due. At
that due pass it is deleted rather than first becoming stale. A `STALE` record's
own branch tests only visual activity, but it can also be removed as a stale
same-target sibling while a due synchronized record is processed. `EXPIRED`
remains an authoritative removal reason and is never a client record state.

## HUD winner slot and presentation selection

The renderable-record projection includes every stored record whose independent
visual deadline is still active. This includes non-winners and `STALE` records.

For each target, the server chooses a winner for each recipient. That choice
sets the outline assignment and normally fills the **HUD winner slot**. The
client exposes the slot only while the referenced record is known, matches the
key and is visually active. Loss-recovery cleanup can locally recompute the slot
among visually active same-target records (see
[Temporary local winner](#temporary-local-winner)).

The HUD groups renderable records by frozen logical target key. For each group,
the client considers sources from all senders, ordered newest first by the
[server's arrival and ID order](../authority/ping_winner.md#deterministic-authoritative-ordering).
Each source contributes its own authorized information for as long as its record
and content remain eligible. Updates and removals apply independently, subject
to the sibling cleanup rules above.

Only one **primary marker** supplies the icon and position for a group, so
repeated pings do not accumulate opacity. The HUD chooses the primary for each
group as follows:

1. Use the record exposed by the HUD winner slot when it is one of the group's
   renderable sources.
2. Otherwise use the newest renderable same-target record in source order.

The [Easter egg line](easter-eggs.md#several-pings-on-one-target) can come
from another source in the group. Grouping records, selecting sources and
choosing a primary leave records, visual deadlines, synchronization state,
the winner slot and outline history unchanged.

Alice and Bob ping the same chest. The server chooses Alice's marker as the
winner. If Alice's marker reaches its local display deadline while Bob's remains
visible and the server assigns no new winner, the HUD uses Bob's icon and
position. This change alone does not give Bob's marker an
[outline](#outline-target-and-retained-last-winner).

## Outline target and retained last winner

For each frozen target key, the client retains the ID most recently assigned as
the visible winner by the server. A later non-empty assignment replaces that ID.
An empty assignment retires the current assignment without erasing the
remembered ID. Deleting the remembered record from the client store clears its
history for that key. Accepting `EXPIRED` while retaining a custom-duration
record keeps that history.

An accepted same-connection presentation `RESET` retires the old view's current
assignment. If the remembered record is still stored, its history carries into
the new view without a current assignment. A non-empty assignment in the new
view replaces the remembered ID. Packets from the old view are rejected. A new
session or store clear discards all history.

While the key's current authoritative assignment yields a known, matching,
visually active record, that record is the outline target. A non-empty
assignment that does not resolve that way leaves the key with no outline target
and does not revert to an earlier remembered ID. When there is no current
assignment, the remembered last winner supplies the outline target only if that
record is known, matches the key, carries an authoritative `EXPIRED` tombstone
and remains visually active. Otherwise the key has no outline target. The
projection never substitutes another visually active same-target record.

Only the selected record is eligible for
[outline rendering](../rendering/outline.md#common-entity-outlines).

## Temporary local winner

When fallback cleanup has to remove an announced winner, the client may locally
recompute the affected HUD winner slot among remaining visually active
same-target records using the authoritative ordering defined in
[ping winner](../authority/ping_winner.md). A later authoritative winner update
replaces the local choice.

## Local retention is not server cancellation authority

Fallback, stale visibility and a locally elapsed visual deadline are client
bookkeeping only. They do not grant cancellation authority or extend the
server-active lifetime. [Wheel interaction](../picking/wheel.md) owns the local
own-marker candidate rule and the local dismissal of an owner's own
authoritatively `EXPIRED` display. That dismissal removes only the client record
and asserts no server cancellation. Any dispatched removal request still passes
the server's active-status and ownership check under
[target validation](../authority/target_validation.md).
