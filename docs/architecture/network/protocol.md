# Network protocol: authoritative markers

The client asks to create or remove a marker. The server decides whether to
accept the request and what each recipient may see. A preview lets the player
inspect a target before making that request. Reading a preview does not create
a marker.

Start with the [message flow](#registered-ingress-and-current-effects) to see
which packets cross the connection. The route sections explain when each
side accepts a message and specify selected wire layouts. They are not a
complete wire-format catalogue. See
[compatibility](../../compatibility.md) for loader support and why the protocol
does not promise interoperability with the original mod.

## Registered ingress and current effects

Fabric, Forge and NeoForge register the same routes and dispatch them through
common handlers. C2S means client to server. S2C means server to client.

1. **Negotiate.** The client sends presentation `HELLO`. The server replies
   with `OFFER` and `RESET`. The epoch identifies the session and the view
   identifies the field policy advertised within that session. Inventory also
   requires a [separate session](#establishing-the-inventory-session) with its
   own `HELLO`, `OFFER` and epoch.
2. **Submit a choice.** Only presentation `CREATE` and inventory `SELECT` can
   create a marker. `CREATE` includes pure location pings and may carry
   property selections. For `SELECT`, the client must first open an inventory
   Preview and receive an entry in a lane the server granted through `OPENED`.
   Only presentation `REMOVE` requests removal.
3. **Check the request.** The server can drop a corrupt or stale message
   before deciding [whether to create or remove the marker](../authority/target_validation.md).
   If it rejects the intent, only the requester receives the rejection.
   The client decides [whether to show a message](#authority-and-feedback-boundaries).
4. **Update recipients.** For accepted changes the server tells each recipient
   which markers were created or removed and which marker wins for a target.
   The client checks the session and view before updating its
   [marker records and display deadlines](../markers/client-state.md).

| Route | C2S packet | S2C packet |
| --- | --- | --- |
| [Presentation](#presentation-snapshot-route-presentation-v3) | `PresentationC2SPacket` | `PresentationS2CPacket` |
| [Presentation policy](#presentation-policy-requests) | `ServerPresentationPolicyC2SPacket` | `ServerPresentationPolicyS2CPacket` |
| [Inventory Preview and Tracking](#inventory-previewtracking-route-inventory-v2) | `InventoryC2SPacket` | `InventoryS2CPacket` |
| [Inventory monitor](#inventory-monitor-routes-inventory-monitor-v1) | `InventoryMonitorSubscribeC2SPacket` | `InventoryMonitorStatusS2CPacket`, `InventoryMonitorSampleS2CPacket` |
| [One-shot presentation preview](#presentation-preview-route-presentation-preview-v1) | `PresentationPreviewC2SPacket` | `PresentationPreviewS2CPacket` |
| [Server configuration](#reading-settings-and-requesting-changes) | `ServerConfigRequestC2SPacket`, `ServerConfigUpdateC2SPacket` | `ServerConfigSnapshotS2CPacket` |
| [Channel update and rate policy](#route-effects-and-channel-establishment) | `UpdateChannelC2SPacket` | `RateLimitPolicyS2CPacket` |

Routes are versioned independently of one another, adapter schemas, persisted
configuration formats and the mod version. Each versioned route accepts only
its own wire version. Neither endpoint tries another route or reinterprets
bytes from another version as a fallback.

### Presentation policy requests

On the separate versioned policy route, `READ` asks for the rules for all five
target types. The server correlates its reply with the request and includes
each type's persisted child deny list.

An edit addresses one target type. `ADD_WHITE`, `REMOVE_WHITE`, `ADD_BLACK`
and `REMOVE_BLACK` change bounded selector lists. `SET_WHITELIST_ONLY` changes
the whitelist-only setting. None of these operations changes the child deny
list. The server [checks editing authority](../security.md#server-configuration-update-enforcement)
before applying an edit.

The client checks request correlation and revision before updating the copy of
the rules for this connection. The reply does not change markers, overlays,
outlines or presentation field values. See [presentation snapshot](../presentation/presentation_snapshot.md)
for which rules the server discloses, how it applies edits and when it
broadcasts revisions.

## Presentation snapshot route (`presentation-v3`)

Every frame on `pingforit-c2s:presentation-v3` and
`pingforit-s2c:presentation-v3` declares protocol version three.

### Session and marker messages

The server answers `HELLO` with an `OFFER` of compatible adapters and schemas,
then sends `RESET` with its current field choices. It ignores `CREATE` and
`REMOVE` unless the session is ready and the intent carries the negotiated
epoch. See [presentation snapshot](../presentation/presentation_snapshot.md)
for negotiation and the field manifest.

Every presentation response starts with the same header. Its fields in wire
order are `kind`, `protocol`, `epoch`, `view` and `revision`. The epoch must
be nonzero. The view and revision must be nonnegative.

After negotiation the client accepts the following messages only for the
current epoch and view. It drops corrupt presentation packets and any that
arrive when the client runtime is absent.

| Message | Effect for this recipient |
| --- | --- |
| `CREATED` | Install the marker and its initial Basic section together. |
| `SECTION` | Update content under the marker's retained grant. |
| `REMOVED` | Report removal of the identified marker. |
| `WINNER` | Identify the winner, if any, for a logical target key. |
| `REJECT` | Tell the requester why the server refused the intent. |

### What `RESET` changes

`RESET` requires a positive view. Its body carries the field mask (`mask`)
followed by the complete child deny map (`childBlack`). The
[presentation session](../presentation/presentation_snapshot.md#route-and-negotiated-session)
checks the epoch and view before applying the policy. Once the session is
ready, only a newer view in that session can replace the policy. The revision
does not determine which policy is newer.

A child deny list names nested properties by adapter, field and literal path
through a record. The decoder checks the whole map:

- Each known target type must occur exactly once. A missing type is not an
  empty list, and an unknown type is invalid.
- Each list must fit the per-type capacity. References must be unique within
  the list, point below the root and use valid, canonical fields.
- The frame must end after the map.

If any check fails, the client rejects the frame and keeps both previous
values. Otherwise the new mask and child deny map become visible together.
They limit the [target content preview](../presentation/presentation_snapshot.md#target-content-preview)
and the hints the client shows for the current interaction.

That advertised view does **not** determine a marker's content. At creation
the server uses its own policy, permission checks and child rules to decide
what each recipient may see. It does not wait for a `RESET` or for recipients
to be ready. Two pings of the same target type can therefore have different
grants. A later `RESET` does not reauthorize either marker.

### What `CREATED` installs

The client accepts `CREATED` as one unit. Its body fields follow this order:

1. Canonical marker snapshot, including the physical `target` immediately
   followed by the mandatory logical `targetKey`.
2. Owner name.
3. Default property reference for display.
4. Marker content grant.
5. Receipt content descriptor.
6. Framed Basic section.

Only `CREATED` carries a grant and descriptor. Omitting either corrupts the
frame. The client never reconstructs a missing grant from the current mask, a
previous `CREATED`, earlier `SECTION` values or the Basic fields.

The canonical marker snapshot ends with one unsigned byte after its expiry
tick. That byte identifies the marker's frozen Easter egg script:

| Byte | Frozen script |
| ---: | --- |
| 0 | `NONE` |
| 1 | `NEW_YEAR_EARLY` |
| 2 | `NEW_YEAR` |
| 3 | `NEW_YEAR_LATE` |
| 4 | `UNDEFINED` |
| 5 | `RICKROLL` |

Any other byte invalidates the frame. Every recipient of a marker receives the
same script ID. The script byte remains part of `presentation-v3`. A client
that does not recognize script ID 5 rejects the corresponding `CREATED` frame
as an unknown ID, so that marker is not installed on that client. For an
existing marker ID, the client rejects a snapshot with a different script ID.
See [Easter eggs](../markers/easter-eggs.md) for how the server selects a
script and how the client plays it.

### Physical targets and logical keys

The server establishes group membership when it creates the marker. The
decoder checks the supplied [target and key](../identity/target_model.md#frozen-logical-block-groups)
without looking up live membership. `WINNER` uses the same key shape as
`CREATED`.

| BLOCK key tag | Identity |
| --- | --- |
| `0` | Exact ordinary block |
| `1` | Stable external key |
| `2` | Double-chest pair |
| `3` | Vault controller |
| `4` | Create fluid-tank controller |

Tags `3` and `4` carry controller X, Y and Z as three fixed-width 32-bit
integers followed by the block registry ID. Tag `4` requires exactly
`create:fluid_tank`. These are **key** tags. A client sending a BLOCK
**target** can use only ordinary `0` or external `1` and cannot claim a group.

The decoder rejects the whole frame if the target and key disagree on kind,
dimension or expected registry identity. Unknown tags, noncanonical encodings,
malformed pairs, missing keys, truncation and trailing bytes also invalidate
the frame. The decoder never normalizes a pair or derives a missing key from
the target.

### Marker content grant and replay

The server retains the complete [frozen recipient content authorization](../presentation/presentation_snapshot.md#frozen-recipient-content-authorization)
for the marker. To encode a grant, it intersects that set with the recipient's
negotiated adapter catalogue, accepted schemas and field kinds. This may omit
a field the recipient cannot decode. It cannot add a permission or replace
the server's canonical grant.

The client decodes a field only if it still accepts the field's schema and
kind. It uses the retained grant for later `SECTION` updates, not the server's
current policy. A replay or a fresh delivery of the baseline for a known
marker must carry the same grant. If the grant differs, the client rejects
the replay and keeps both the retained grant and the existing values.

The grant has no length prefix of its own. The receipt descriptor begins
immediately after this structure:

```text
grant     = adapterCount, adapter*, childDenyCount, childDeny*,
            trackingPresent, [trackingKind]
adapter   = adapterId, schema, fieldCount, field*
field     = fieldId, kind
childDeny = adapterId, fieldId, pathDepth, pathKey*
```

| Field | Wire constraint |
| --- | --- |
| `adapterCount` | At most 32 adapters, once each in strictly ascending order by adapter ID. |
| `adapterId` | Valid namespaced ID of at most 193 characters. |
| `schema` | Canonical varint from 1 through 255. |
| `fieldCount` | At most 48 per adapter and 256 fields across the grant. |
| `fieldId` | Valid ID of at most 193 characters. IDs must be strictly ascending within each adapter. |
| `kind` | Canonical varint ordinal in this order: `TEXT`, `NUMBER`, `FLAG`, `SEQUENCE`, `RECORD`. |
| `childDenyCount` | At most 256 unique nested references in strictly ascending canonical order. |
| `trackingPresent` | One strict boolean byte. If true, exactly one `trackingKind` follows. If false, none follows. |
| `trackingKind` | Canonical varint: `0` for `ITEM` or `1` for `FLUID`. |

Compare child references by adapter ID, field ID, record-path key sequence,
then path length. Each path has one to four nonblank keys of at most 128 UTF-8
bytes each. A root reference is invalid. Zero adapters and zero child denials
encode an explicit deny-all grant, not a missing grant.

The tracking kind identifies the marker's immutable inventory domain. It does
not grant access. An inventory marker keeps the kind even if its receipt is
suppressed. Ordinary and Property markers omit it even if their grant includes
an inventory field.

Each string must fit its character limit and have a canonical nonnegative
length prefix. UTF-8 must contain no malformed or unmappable bytes.

The decoder checks the grant **before reading or applying the receipt or
Basic section**. It rejects the whole frame for excess counts, duplicate or
out-of-order entries, noncanonical numbers, malformed or overlong strings,
invalid references, unknown field kinds or tracking IDs, or truncation.

### Receipt content descriptor

The descriptor starts with a kind tag, a reference count and that many
property references in the same bounded format as a create selection. Only
`INVENTORY` adds a length-prefixed creation snapshot after the list.

| Kind | Property references | Creation snapshots |
| --- | --- | --- |
| `WHOLE` | Empty | None |
| `PROPERTIES` | Nonempty, bounded | None |
| `INVENTORY` | Empty | Exactly one |
| `SUPPRESSED` | Empty | None |

The list must be unique and in deterministic sorted order. The decoder rejects
duplicates, out-of-order references, malformed or over-capacity references,
noncanonical numbers, unknown kinds, missing or extra snapshots and trailing
bytes. It does not normalize the list. Property descriptors contain references
only. Values, annotations, item counts, content types and client-uploaded
content stay in the authorized stores.

### Inventory creation snapshot

The decoder checks the payload against the 133120-byte inventory entry ceiling
before allocating it. The canonical length prefix counts as part of the
receipt encoding. The entire `CREATED` body must fit in 1048576 bytes.
The payload fields follow this order:

1. One resource-lane byte: `0` for `ITEM`, `1` for `FLUID`.
2. Opaque key, resource ID and label as bounded UTF strings.
3. A strict display-present boolean followed by display JSON only when true.
4. A nonnegative amount in a fixed-width signed 64-bit long. `ITEM` uses a
   count and `FLUID` uses exact `U`.
5. A strict aggregate boolean.
6. The required annotation Ping Type ID as bounded UTF.
7. Strict `previewComplete` and `quantityUncertain` booleans.

If the Preview is incomplete, `quantityUncertain=false` is invalid. The reader
checks display JSON against the resource ID and the closed item or fluid
projection grammar without a native component codec, rich-text decoding or a
registry lookup. It accepts known Ping Type IDs structurally. The server
decides whether an annotation is eligible for that target.

Any violation rejects both snapshot and frame. This includes unknown lanes or
annotations, negative amounts, non-boolean flags, mismatched JSON and IDs,
malformed, overlong or noncanonical UTF lengths, truncation and trailing
payload bytes. The snapshot has no separate version field and is decoded under
presentation version three.

## Inventory preview/tracking route (`inventory-v2`)

The client uses `pingforit-c2s:inventory-v2` to inspect inventory and select
an entry. The server uses `pingforit-s2c:inventory-v2` to send Preview data for
a request and Tracking updates for a marker. Both endpoints require protocol
version two in every frame. `inventory-v1` is not registered.

| Scope | Client sends | Server sends |
| --- | --- | --- |
| Player's session | `HELLO` | `OFFER`, `POLICY` |
| Preview request | `OPEN`, `CLOSE` | `OPENED` or `OPEN_REJECTED` for the request, `PREVIEW_STATE` and `PREVIEW` for individual lanes |
| Selection within a request | `SELECT` | `SELECTED` or `REJECT` for an admitted selection |
| Tracked marker | `RESYNC` for repair | `SNAPSHOT`, `STREAM`, `STATUS`, `HEARTBEAT` |

### Establishing the inventory session

1. The client sends inventory `HELLO` with epoch zero and an empty body to
   start or renew its Preview session. The server accepts this handshake only
   if the player's presentation session is ready.
2. The server sends `OFFER(epoch, previewPeriodTicks, trackingPeriodTicks,
   resyncMinPeriods, heartbeatPeriods, effectiveDisplayBytes, effectiveFrameBytes)`.
   Accepting the offer establishes the nonzero inventory epoch, periods and
   effective byte budgets for this connection. The client requires an offer
   before accepting data.
3. The server sends `POLICY` with the target types allowed for each resource
   lane. A lane is either items (`ITEM`) or fluids (`FLUID`). Each policy
   message covers one lane.

The server chooses the periods within each field's bounds. Preview and
Tracking periods must be positive. A zero heartbeat period disables periodic
heartbeats. A zero resynchronization period disables the cooldown check for
repair. The display and frame budgets must form an exact pair on the legal
size grid with room for the metadata reserve. See
[server configuration](../../config/server.md#inventory-policy-object) and
[inventory](../presentation/inventory.md) for those relationships.

After `HELLO`, each request needs a nonnegative request ID and the negotiated
inventory epoch. The server also checks the presentation epoch and view.
`OPEN`, `SELECT` and `RESYNC` must match the current view. After `OFFER`, the
client checks both epochs and the current presentation view before accepting
other responses.

**Only `CLOSE` can use an older view.** The authenticated connection, inventory
epoch and presentation epoch must still match. For the given request ID:

- The current view passes the view check.
- An older view passes only if it exactly matches the original `OPEN` input
  view retained for the existing Preview request or its pending `OPENED` or
  `OPEN_REJECTED` outcome.
- A newer view never passes.

Rebuilding the view within the same epoch preserves the original input view
even if the server updates the pending response to carry the new view. This
lets an in-flight `CLOSE` cancel the same request without changing its target.

### Frame headers and lane bytes

The request signatures below list logical arguments, not byte order. On the
wire, `SELECT` and `RESYNC` put the `resourceKind` byte immediately after
`view` and before `requestId`.

| Direction | Header fields in order | Resource-lane byte immediately after the header |
| --- | --- | --- |
| C2S | Kind, version, epoch, presentation epoch, view | Only `SELECT` and `RESYNC`. `HELLO`, `OPEN` and `CLOSE` omit it. |
| S2C | Kind, version, epoch, request ID, presentation epoch, view | Every kind except `OFFER`, `OPENED` and `OPEN_REJECTED`, even for empty data or control messages. |

The lane byte must be `0` for `ITEM` or `1` for `FLUID`. Any other value
invalidates the whole frame. The lane selects the registry, amount unit and
display decoder for every entry in that frame. Entries cannot override it.

The S2C kinds are defined in this order: `OFFER`, `POLICY`, `SELECTED`,
`REJECT`, `PREVIEW`, `SNAPSHOT`, `STREAM`, `STATUS`, `HEARTBEAT`, `OPENED`,
`OPEN_REJECTED`, `PREVIEW_STATE`. Delivery follows the request flow below.

### Opening and closing a Preview

`OPEN(epoch, presentationEpoch, view, requestId, target, face)` asks to inspect
one target through its real local face. One request covers both lanes, which
the server authorizes independently.

Each `OPEN` must use a request ID greater than the last one admitted in this
session. The server consumes the ID on admission, even if the outcome is
`OPEN_REJECTED`. If the ID does not increase or the window for active Preview
requests and pending `OPEN` outcomes is full, the server silently ignores the
request without consuming a new ID.

The server validates one of two bounded targets: an ordinary block or an
uncommitted external provider candidate. The candidate carries its provider
locator, expected registry identity and block-entity classification. The
decoder rejects committed external targets, entities, locations, missing faces,
overlong or noncanonical fields, a wrong protocol version and trailing bytes.

For each `OPEN` admitted for processing, the server records **one** outcome
for the positive request ID. The response body consists only of the following
field after the common header:

| Response | Body | Effect |
| --- | --- | --- |
| `OPENED` | One `laneBits` byte from `0` through `3` | Bit 0 grants `ITEM`, bit 1 grants `FLUID`. `0` is valid and grants neither. |
| `OPEN_REJECTED` | One canonical positive failure-reason wire ID | Reject the entire request and grant no lane. |

Neither response carries a resource-lane byte, marker, status, entries or
completion field. Out-of-range bits or a zero, unknown or noncanonical reason
ID invalidate the frame. The server retains the outcome until the transport
accepts it or the request closes. If the transport defers it, the server
retries that same response without repeating admission or deciding again.

The server sends `OPENED` before any `PREVIEW` fragment for that request.
The client requires both the session's `OFFER` and the request's `OPENED`
grant before accepting Preview data for an authorized lane. Repeating `OPENED`
with the same inventory epoch, presentation epoch, view, request ID and lane
bits has no effect. The client rejects conflicting repeats instead of merging them.
Neither data nor a later `POLICY` can change the grant. `POLICY` updates only
the lane's policy view.

`CLOSE(epoch, requestId)` releases the whole request, not just one lane.

### Preview progress

`PREVIEW_STATE` reports the condition of one lane. After the common header
and lane byte, the fields are:

1. Positive `controlRevision` and nonnegative `progressRevision`, both
   fixed-width signed 64-bit longs.
2. Phase: `ADMISSION`, `SCAN` or `DELIVERY`.
3. Condition: `PROGRESS`, `DEFERRED`, `UNSUPPORTED` or `FAILED`.
4. A strict reason-presence byte and, when present, one positive failure-reason
   ID. Only `PROGRESS` may omit the reason.

The client rejects a repeated or older `controlRevision` for the same request
and lane. Only `PROGRESS` with a strictly newer `progressRevision` advances
progress. A duplicate, stale attempt or repeated `DEFERRED` does not.

`DEFERRED` means the scheduler postponed work. `UNSUPPORTED` means the lane is
unavailable. `FAILED` reports a terminal failure for that lane.
These notices cannot grant a lane, widen an accepted grant or data set, or
install rows. Only the data frames' `completeScan` and status indicate whether
the source scan is complete.

### Selecting an entry and receiving the outcome

1. The client sends `SELECT(resourceKind, epoch, requestId, commitId, baselineId,
   stateRevision, entryKey, pingType)`. The opaque key refers to one entry the
   server retained. Inventory requests carry no player identity, item count or
   authoritative target supplied by the client.
2. A new commit ID must exceed the last one recorded in the session. If the
   Preview request exists but the specified lane is not open, the server
   silently ignores `SELECT` without consuming the new ID. For example,
   selecting `FLUID` in an `ITEM`-only Preview leaves that ID available for `ITEM`.
3. On admission, the server consumes the commit ID even if it rejects an
   unknown request ID or an invalid key in an open lane. It checks the
   baseline and state revision and resolves the target and count only from
   its own entry in the specified lane.
4. A successful selection creates a Ping. The server resolves that marker's
   own [frozen recipient content authorization](../presentation/presentation_snapshot.md#frozen-recipient-content-authorization)
   rather than inheriting the Preview's authorization or an older marker's
   grant. See [when inventory authorization freezes](../presentation/inventory.md#receiver-authorization-freeze-points).
5. For each `SELECT` admitted for processing, the server records `SELECTED`
   or `REJECT`. The client accepts the outcome only if both epochs and the
   presentation view are current and the request ID, commit ID and lane match
   a pending commit. A view rebuild clears the client's pending commits.

The server keeps a bounded history of commit IDs and outcomes for the entire
inventory session, shared across requests and lanes. A repeated `SELECT` must
still match both current epochs and the current presentation view. The server
looks up the commit ID and replays a retained outcome only if the request ID
and lane also match:

- `SELECTED` records a committed selection. After a view rebuild within the
  same epoch, the server can send that outcome again with the new view.
- `REJECT` can be replayed only in its original presentation epoch and view.
  A pending rejection does not carry over to the rebuilt view.

If no outcome remains for a commit ID at or below the last one recorded, the
server ignores the attempt. Eviction can therefore prevent a reply, but it
does not make the ID reusable. Changing the request or lane cannot turn a
used ID into another selection. Replay never repeats materialization,
authorization, grant evaluation, marker storage or rate charging.

### Repairing a tracked marker

`RESYNC(resourceKind, epoch, requestId, markerId)` schedules repair only for
that marker's lane. An unknown marker does not redirect repair to a Preview
request, and a lane mismatch never falls back to items.

After the C2S header and lane byte, the body contains a nonnegative `requestId`
as a fixed-width long, a strict one-byte presence flag of `1` and the marker
ID as a long. A missing, false or non-boolean flag, missing or truncated marker
ID, negative request ID or trailing bytes invalidates the frame.

### Data fragments and completion

The client groups fragments by `(resourceKind, epoch, requestId, markerId, baselineId)`.
Each `PREVIEW`, `SNAPSHOT` or `STREAM` frame carries one fragment. `PREVIEW`
belongs to the request and omits `markerId`. `SNAPSHOT` starts a Tracking
baseline and `STREAM` continues it. Both require `markerId`.

After the identity fields, a data fragment carries `statusRevision`,
`watermark`, `partIndex`, `partCount`, `completeScan`, status, an optional
failure reason, checksum and a bounded entry list. Two marker controls send
state without entries:

- `STATUS` carries the baseline ID, status revision, watermark, status,
  optional failure reason and checksum.
- `HEARTBEAT` carries the baseline ID, status revision, watermark and checksum.
  It never resends values.

`partCount` says how many fragments make up a delivery. It does not raise the
entry limit for any one frame. `completeScan` says whether the **source scan**
finished, not whether the client received all the parts. For example, when
Tracking starts from a selected Preview, the usual data frames carry quantities
with `completeScan=false`. The client can install that entire baseline while
the source scan is still incomplete. This uses no extra field, status or wire
version. See [inventory tracking](../presentation/inventory.md#tracking) for
when this start is allowed and how the first completed scan affects history
and quality.

### Entries, status and failure reasons

An entry carries these fields in order:

1. `key`, `itemId`, `label` and optional `displayJson`.
2. `count`, `itemRevision`, `fallback` and optional `quality`.
3. `groupRevision`, `replaceGroup` and optional `itemPingType`.
4. An optional `qualityReason`, allowed only if `quality` is present.

The item-named fields describe the resource ID, authoritative amount, resource
revision and annotation for the frame's lane. `count` is an item count in
`ITEM` and exact `U` in `FLUID`. For fluids, use the [fluid unit and closed
display grammar](../presentation/inventory.md#fluid-variants-and-quantities),
not an ItemStack decoder.

Data status, control status and entry quality all use UTF names, not ordinals.
The only values are `UPDATING`, `READY`, `UNCERTAIN`, `INCOMPLETE`, `INVALID`
and `COMPONENT_TOO_LONG`. All three positions reject `UNAVAILABLE` and
`EXPIRED`.

After the common S2C header and lane byte, both selection outcomes carry a
positive `commitId` as a fixed-width long, then a strict marker-presence byte:

- `SELECTED` requires `true`, followed by the marker ID as a fixed-width long.
- `REJECT` requires `false` and omits the marker ID. The next field is the
  generic `MarkerRejectReason` encoded by UTF name. The optional
  inventory-specific reason follows.

Shared causes keep their generic marker rejection. Inventory reasons do not
extend that vocabulary. `PREVIEW`, `SNAPSHOT`, `STREAM` and `STATUS` put their
optional reason after status.

Each optional reason requires a strict presence byte. If present, it has one
explicit positive wire ID. A zero, unknown, noncanonical or out-of-scope ID
invalidates the frame. Failure and quality metadata explain the outcome without
changing keys, counts, revisions or evidence of completion. Checksums include
the lane even for an empty delivery and exclude failure and quality reasons.

### Size and version checks

The byte count covers the whole encoded inventory frame: header, kind, entry
framing and payload. It excludes compression and the underlying Minecraft
transport. The server writes within the effective display and frame budgets
in `OFFER`. The decoder also has independent absolute limits for the frame
and each entry's display value.

The encoder enforces bounds on the whole frame, the entry payload and each
entry. The decoder checks those bounds before any large allocation. It rejects
oversized frames, duplicate keys, negative counts, unknown kinds or statuses,
invalid part ranges and trailing bytes.

Version two defines one body format for each kind, with no separate version or
schema inside the body. A missing presence field or reason slot corrupts the
frame. The decoder neither infers missing fields from remaining bytes nor uses
default reasons or an earlier unreleased body. This format uses inventory
adapter schema two.

See [dedicated delivery adapters](../presentation/presentation_snapshot.md#dedicated-delivery-adapters)
for how inventory delivery fits into presentation, and [inventory](../presentation/inventory.md)
for status, zero values, fallbacks, baselines and budgets.

## Inventory monitor routes (`inventory-monitor-v1`)

The optional monitor lets a client ask which measurements the server can send
and request the latest readings. A subscription changes only what the server
sends. It cannot configure, enable, disable or reset [server collection](../presentation/inventory.md#performance-monitoring),
which runs independently of viewers.

| Message | Version-one route | Whole-body decode ceiling |
| --- | --- | ---: |
| `SUBSCRIBE` | `pingforit-c2s:inventory-monitor-subscribe-v1` | 4096 bytes |
| `STATUS` | `pingforit-s2c:inventory-monitor-status-v1` | 128 bytes |
| `SAMPLE` | `pingforit-s2c:inventory-monitor-sample-v1` | 16384 bytes |

### Starting, changing and stopping a watch

`SUBSCRIBE` carries the client's latest demand: a positive `revision`, a
`watching` flag and the selected remote raw metric IDs. On each connection
the server accepts only a strictly higher revision. Gaps are valid.

| Watch flag | Metric count | What the client requests |
| --- | --- | --- |
| `watching=true` | Positive `metricCount` | Control `STATUS` and, if authorized, numeric `SAMPLE` data |
| `watching=true` | `metricCount=0` | `STATUS` only |
| `watching=false` | `metricCount=0` | Stop the watch. Send neither `STATUS` nor `SAMPLE` for this demand. |

The server rejects a stop carrying metric IDs or a watch with an invalid list.
After a valid stop the server unregisters the watch but retains the revision
as a tombstone. A repeated or older demand cannot revive the watch. A higher
revision can start another one. Disconnect, connection replacement and server
lifecycle reset clear the tombstone and all monitor state for that connection.
Queued callbacks remain bound to the connection that received them.

### Accepting control status

Any authenticated watcher can receive a `STATUS`. It echoes the demand
revision and carries no numeric telemetry. `authorized` reports whether the
watcher may receive numbers, and `permissionGeneration` changes when that
permission changes. `previewEnabled` and `trackingEnabled` describe the
server's collection lanes, not the client's selection.

An absent monitor family is unsupported. If the family is present but the
client has not accepted a status, its state is unknown. Within a status,
`sampleCapability` describes the separate `SAMPLE` route:

| Tag | Capability | Meaning |
| --- | --- | --- |
| `0` | `UNKNOWN` | Support is unresolved. No numbers are permitted. |
| `1` | `AVAILABLE` | The route can carry numbers if the other checks pass. |
| `2` | `UNAVAILABLE` | The route was observed to be absent. No numbers are permitted. |

The client checks each `STATUS` before using it:

1. The connection and demand revision must be current. All generations must
   be positive and the server generation cannot go backward.
2. A higher server generation starts new collection and permission epochs.
   Within the same server generation neither of those generations may decrease.
3. If all generations are unchanged, conflicting `authorized`, `previewEnabled`
   or `trackingEnabled` values invalidate the frame.

The client keeps a valid control status but clears numeric values if
`authorized=false`, the sample capability is not `AVAILABLE`, or both lanes
are disabled. See the [settings screen](../../UI/settings-screen.md#performance-monitor-controls)
and [inventory HUD](../presentation/inventory.md#hud-projection-and-presentation)
for how the client displays these states.

### Accepting numeric samples

Only administrators may receive numeric telemetry. The server rechecks
[permission](../authority/server-config.md#remote-performance-telemetry)
before handing off each `SAMPLE`. It sends only readings implied by the
current raw selection and enabled lanes. It omits unobserved fields,
unavailable budgets and lanes with no selected reading.

The client drops the sample unless **all** of these checks pass:

- It has accepted a `STATUS` for the same connection and current demand
  revision. A sample cannot establish authorization or revive a watch after
  a stop, reset or connection replacement.
- The status authorizes numbers, reports `AVAILABLE` sample capability and
  has at least one collection lane enabled. The client has selected at least
  one server or shared metric.
- The server, collection and permission generations match the accepted status.
  The positive `sequence` exceeds the last accepted sequence for those
  generations.
- Each Preview or Tracking region comes from the server and its lane is both
  requested and enabled. A shared region requires a subscription that includes
  shared metrics.

The client checks the subscription **by region**, not by individual metric.
It rejects a sample containing an unrequested region, but not one merely
because an allowed region contains an extra valid reading. The server uses
the metric selection to choose readings to send. The client uses it to choose
which readings to display.

Samples are latest-only and carry no string labels or units. The server may
coalesce transmissions. The protocol promises no fixed delivery interval,
retained history, retry or acknowledgement.

### Monitor body layout

The decoder checks the whole-body ceilings above before allocating lists.
The sample encoder also enforces its ceiling. Each body has this fixed order:

```text
SUBSCRIBE = version, revision, watching, metricCount, metricWireId*
STATUS    = version, revision, serverGeneration, collectionGeneration,
            permissionGeneration, authorized, sampleCapability,
            previewEnabled, trackingEnabled
SAMPLE    = version, revision, serverGeneration, collectionGeneration,
            permissionGeneration, sequence, firstTick, lastTick, elapsedNs,
            regionCount, region*
REGION    = scopeId, timingCount, (phaseId, totalNs, count, maxNs)*,
            counterCount, (counterId, value, saturated)*,
            gaugeCount, (gaugeId, value)*,
            budgetCount, (budgetId, available, periodId, limit, used,
                          reserved, remaining, admissibleRemaining)*,
            memoryPresent, [retained, reserved, cap, remaining]
```

- `version` is `1` in every body. `revision`, `serverGeneration`,
  `collectionGeneration`, `permissionGeneration` and `sequence` are positive
  canonical varlongs.
- Both `remaining` fields are fixed-width signed 64-bit big-endian values.
  They may be negative, including the minimum value. All other numbers,
  including counts and IDs, are canonical nonnegative varints or varlongs.
- Every boolean is exactly one byte, `0` or `1`. The four memory fields are
  present if and only if `memoryPresent` is true.
- `firstTick` and `lastTick` may be zero, but `lastTick` cannot precede
  `firstTick`. Zero `elapsedNs` is valid during warm-up. Timing totals, counts
  and peaks, counters and gauges can also be zero.

### Monitor IDs and allowed scopes

The following catalogues use explicit wire IDs, not enum ordinals. Each
region groups readings for one scope. It can contain only the readings listed
for that scope.

| Scope ID | Scope | Wire use |
| ---: | --- | --- |
| 1 | `local.preview` | Client only (rejected on the wire) |
| 2 | `local.tracking` | Client only (rejected on the wire) |
| 3 | `server.preview` | Accepted in a region |
| 4 | `server.tracking` | Accepted in a region |
| 5 | `shared` | Accepted in a region |

| Phase ID | Phase | Allowed remote scopes |
| ---: | --- | --- |
| 1 | ingress | 3, 4 |
| 2 | tick_work | 3, 4 |
| 3 | capture | 3, 4 |
| 4 | read | 3, 4 |
| 5 | detached_encode | 3, 4 |
| 6 | measure | 3, 4 |
| 7 | publish | 3, 4 |
| 8 | apply | None (client only) |
| 9 | prepare | None (client only) |
| 10 | draw | None (client only) |

| Counter ID | Counter | Allowed remote scopes |
| ---: | --- | --- |
| 1 | requests.received | 3, 4 |
| 2 | requests.admitted | 3, 4 |
| 3 | work.consumers | 3, 4 |
| 4 | work.defer_attempts | 3, 4, 5 |
| 5 | work.logical_slots | 3, 4 |
| 6 | sync.publications_installed | 3, 4 |
| 7 | sync.cuts_completed | 3, 4 |
| 8 | sync.frames_preview | 3 |
| 9 | sync.frames_snapshot | 4 |
| 10 | sync.frames_stream | 4 |
| 11 | sync.budget_charged_bytes | 3, 4 |
| 12 | sync.handoff_bytes | 3, 4 |
| 13 | sync.handoff_frames | 3, 4 |
| 14 | sync.not_handed_off_frames | 3, 4 |
| 15 | sync.unobserved_handoff_frames | 3, 4 |
| 16 | sync.unobserved_handoff_candidate_bytes | 3, 4 |
| 17 | apply.accepted | None (client only) |
| 18 | apply.rejected | None (client only) |
| 19 | sync.repair_requests | None (client only) |
| 20 | work.read_attempts | 5 |
| 21 | work.read_failures | 5 |

| Gauge ID | Gauge | Allowed remote scopes |
| ---: | --- | --- |
| 1 | requests.open | 3, 4 |
| 2 | queue.logical_cost | 3, 4 |
| 3 | queue.cap | 3, 4 |
| 4 | queue.pending_entries | 3, 4 |
| 5 | queue.admitted_frames | 3, 4 |
| 6 | state.channels | None (client only) |
| 7 | state.sessions | 5 |
| 8 | buffer.frames | None (client only) |
| 9 | buffer.entries | None (client only) |
| 10 | buffer.estimated_bytes | None (client only) |
| 11 | state.consumers | 5 |
| 12 | state.active_observations | 5 |
| 13 | memory.outstanding_leases | 5 |

| Budget ID | Budget | Allowed remote scopes |
| ---: | --- | --- |
| 1 | logical_slots | 3, 4 |
| 2 | wire_bytes | 3, 4 |
| 3 | physical_slots | 5 |
| 4 | capture_reads | 5 |
| 5 | probes | 5 |
| 6 | provider_work | 5 |
| 7 | processing_charge | 5 |
| 8 | publication_work | 5 |

A raw metric's wire ID is derived from its scope and leaf ID:

```text
timing        = 1000 + 100*scopeId + 2*phaseId
timing.max    = 1001 + 100*scopeId + 2*phaseId
counter       = 2000 + 100*scopeId + counterId
gauge         = 3000 + 100*scopeId + gaugeId
budget        = 4000 + 100*scopeId + budgetId
shared.memory = 5001
```

Before sending a watch, the client expands [summary selectors](../../config/client.md#performance-monitor),
removes `LOCAL` entries, collapses duplicates and sorts the remaining remote
raw IDs in ascending order. Summaries never travel on the wire. The remote
catalogue has 85 raw metrics, so `metricCount` cannot exceed 85. The IDs must
be strictly ascending. The server rejects an unordered list or one containing
summary, local, unknown or duplicate IDs instead of normalizing it.

### Validating sample regions

Each sample contains one to three regions, one per included scope, in strictly
ascending scope order. Counts cannot exceed the catalogue sizes: 10 phases,
21 counters, 13 gauges and 8 budgets. `SHARED` has zero timings and may carry
memory. Both lane regions require `memoryPresent=false`.

- **Timing.** `totalNs`, `count` and `maxNs` are nonnegative. If `count=0`,
  both other values must be zero. Otherwise `ceil(totalNs/count)` cannot
  exceed `maxNs`. The peak can never exceed `totalNs`.
- **Counters.** A saturated counter must equal `Long.MAX_VALUE`. A false
  saturation flag does not require that value.
- **Budgets.** `periodId`, `limit`, `used`, `reserved` and `admissibleRemaining`
  are nonnegative. `admissibleRemaining` cannot exceed `max(0, remaining)`.
  An unavailable budget must encode zero in all six numeric fields.
- **Memory.** `retained`, `reserved` and `cap` are nonnegative. `remaining`
  must equal `cap - retained - reserved` exactly, without overflow.

On all three routes the safe decoder drains and drops the whole frame on a
violation. This includes unknown IDs or capability tags, readings outside
their scope, invalid booleans, noncanonical or overflowing numbers, missing
or truncated fields and trailing bytes.

## Presentation preview route (`presentation-preview-v1`)

The [wheel](../picking/wheel.md) can ask once for presentation fields the
client cannot observe locally. This hint grants no authority or subscription
and creates no marker, lease, winner slot or lifetime. Inventory uses its own
route and cannot use this adapter request.

Every frame on `pingforit-c2s:presentation-preview-v1` and
`pingforit-s2c:presentation-preview-v1` declares protocol version one. It must
match the accepted presentation epoch and view and carry a positive request ID.

1. **Request.** The client sends `READ` with one target, its target type, one
   adapter ID and a nonempty list of requested field IDs. `CANCEL` withdraws
   the pending request.
2. **Authorize.** The server checks authorization afresh for that epoch, view
   and target type. It answers only if the adapter and schema are accepted
   and every requested field is allowed. See [target content preview](../presentation/presentation_snapshot.md#target-content-preview)
   for how the server intersects field masks, denies a child if either the
   advertised or fresh rules deny it, and promotes fields after a new `RESET`.
3. **Respond.** `RESULT` carries one framed presentation section.
   `UNAVAILABLE`, `DEFERRED` and `REJECTED` carry no section.
4. **Accept on the client.** The client accepts responses only for the current
   request. It leaves section bytes undecoded until it has the accepted schema
   and field permissions for that request. It rejects a mismatched adapter or
   schema, an unaccepted field, a stale section, any annotation or trailing
   bytes rather than widening the mask.

Both decoders drop corrupt frames. Oversized requests or responses, empty or
duplicate requested fields, unknown kinds, unknown target types and trailing
bytes are invalid. See [presentation snapshot](../presentation/presentation_snapshot.md)
for where preview values come from and what replaces unavailable values, and
[capture](../picking/capture.md) for when the interaction ends early.

## Server-configuration routes (`server-config-request-v6`, `server-config-update-v6`, `server-config-snapshot-v6`)

### Reading settings and requesting changes

Reading and editing use separate routes. The client and server must both
support version six for the remote settings screen. The messages carry a fixed
set of [server settings](../../config/server.md), not the entire
`ServerConfig` as JSON.

| Message | Version-six route | Purpose |
| --- | --- | --- |
| `REQUEST` | `pingforit-c2s:server-config-request-v6` | Ask for the server's current values. |
| `SNAPSHOT` | `pingforit-s2c:server-config-snapshot-v6` | Return the complete remote settings and echo the request ID. |
| `UPDATE` | `pingforit-c2s:server-config-update-v6` | Ask the server to apply the fields selected by a mask. |

Any connected player may request a snapshot. The client accepts it only if
the positive ID matches a request still pending on the same connection. It
accepts or rejects the snapshot as a whole.

An update is one-way. The server [checks editing permission](../authority/server-config.md)
and [enforces it before mutation](../security.md#server-configuration-update-enforcement).
It sends neither an acknowledgement nor an update result. A snapshot answers
a read, not an edit. See [changing server configuration](../config/changing-server-config.md)
for how the server merges and applies selected values.

### Configuration body layout

The complete packet bodies have this fixed order:

```text
REQUEST  = requestId
UPDATE   = changedFields, defaultChannelMode, playerTrackingEnabled,
           msToRegenerate, rateLimit, syncDuration, inventory,
           budgetDelayNotificationsEnabled, loggingProfile,
           previewMonitorEnabled, trackingMonitorEnabled, easterEggFrequency
SNAPSHOT = requestId, canEdit, defaultChannelMode, playerTrackingEnabled,
           msToRegenerate, rateLimit, syncDuration, inventory,
           budgetDelayNotificationsEnabled, loggingProfile,
           previewMonitorEnabled, trackingMonitorEnabled, easterEggFrequency
```

- `requestId` is a positive canonical varlong. It is the entire `REQUEST` body.
- `changedFields` is a canonical nonnegative varlong. The [field mask](../config/changing-server-config.md#update-surface)
  selects what to change, not what to transmit.
- The channel-mode ordinal, `msToRegenerate`, `rateLimit`, `syncDuration` and
  `loggingProfile` are canonical nonnegative varints. Channel modes are ordered
  `AUTO`, `DISABLED`, `GLOBAL`, `TEAM_ONLY`. The only logging profile tags are
  `0` for `NORMAL`, `1` for `DEEP` and `2` for `DEBUG`.
- `easterEggFrequency` is a canonical nonnegative varint with these stable tags:
  `0` for `OFF`, `1` for `SELDOM`, `2` for `MORE_OFTEN`, `3` for `REALLY`
  and `4` for `_DEBUG_FORCE_ALWAYS`.
- Booleans occupy exactly one byte, `0` or `1`.

Both `UPDATE` and `SNAPSHOT` include every `inventory` leaf in this order,
regardless of the update mask:

```text
physicalSlotsPerTick, pendingMemoryMiB,
preview.periodTicks, preview.maxVariantsPerClientPeriod,
preview.maxSlotsPerClient, preview.maxSlotsServer, preview.maxTargetsPerClient,
preview.clientByteMultiplier, preview.globalByteMultiplier,
tracking.periodTicks, tracking.maxVariantsPerTarget,
tracking.maxSlotsPerTarget, tracking.maxSlotsServer,
tracking.streamByteMultiplier, tracking.snapshotByteMultiplier,
tracking.globalByteMultiplier, tracking.resyncMinPeriods,
tracking.heartbeatPeriods, tracking.gracePeriods,
displayByteMultiplier, frameByteMultiplier,
tracking.distinguishFaces, tracking.distinguishPlayers
```

| Inventory leaf | Encoding |
| --- | --- |
| Numeric, supports unlimited mode | Strict boolean flag, then a varint retaining the finite value even in unlimited mode |
| Numeric, finite only | One varint |
| Final two Tracking partition settings | One strict boolean byte each, with no numeric value or unlimited flag |

Integer settings encode the integer itself. UI step sizes do not restrict wire
values. Send-byte multipliers encode exact grid quanta and the two size scalars
encode positive quarter-multiplier quanta. See [inventory policy](../../config/server.md#inventory-policy-object)
for legal values and relationships.

### Validating the whole configuration frame

After `inventory`, both `UPDATE` and `SNAPSHOT` require the strict
`budgetDelayNotificationsEnabled` byte, the `loggingProfile` tag, the Preview
and Tracking monitor booleans and the `easterEggFrequency` tag, in that order.
The body ends immediately after the frequency tag.

A `SNAPSHOT` reports the server's normalized state. With a profile other than
`DEBUG`, both monitor booleans must be `false`. The client rejects such a
snapshot if either is `true`. With `DEBUG`, either boolean may be true or
false independently. This restriction does not apply to `UPDATE`, which
carries candidate values for the server to check.

The decoder drains and rejects the whole frame before applying any value in
these cases:

- A number overflows, is overlong or is not canonical. This includes a negative
  or overflowing mask. Unknown mask bits also invalidate the frame.
- An enum, inventory value, profile tag, frequency tag or boolean byte is
  invalid.
- A field is missing or bytes remain after the body. In particular, the memory
  mode byte, both Tracking partition bytes, the notification byte, the profile
  tag, both monitor booleans and the frequency tag are mandatory even when
  their update bits are unselected.

All three routes, including `REQUEST`, accept only the exact version-six
format. The decoder never fills missing fields from leftover bytes, default
monitor values or default frequency values.

## Route effects and channel establishment

The client sends `UpdateChannelC2SPacket` separately from marker requests.
The server stores the authenticated sender's channel for use when creating a
marker. Channel operations bypass the create-only courtesy check.

The server sends `RateLimitPolicyS2CPacket` to synchronize the client's
courtesy check. See [rate policy](../config/rate-limit.md) for when the server
sends it and how the client applies it.

## Authority and feedback boundaries

Neither presentation `CREATE` nor inventory `SELECT` can specify a channel or
audience. The server determines the recipients from its own state in the
[creation checks](../authority/target_validation.md).

Receiving a rejection does not by itself trigger a player message. The client
uses the [ping feedback rules](../../UI/ping-feedback.md) to decide which
responses qualify. A [diagnostic report](../logging.md) is independent of that
decision.

## Encoded identity constraints

The [target model](../identity/target_model.md#external-block-identity)
requires only that `dimensionId` be nonblank. When encoding `Target` or
`TargetKey`, `writeUtf` imposes a separate limit of 256 **characters** on
`dimensionId`. This is neither a byte limit nor a limit on external identifiers
in the target model.

The marker codec preserves `targetTypeId`, including `entity_block`, across
round trips.

## Evidence

The [grant acceptance and replay checks](../../testing/verification/presentation.md#frozen-recipient-content-authorization-coverage)
exercise the client and codec headlessly. Validation in a live game remains
pending. See [inventory verification](../../testing/verification/inventory.md)
for client session checks and [testing and verification](../../testing/verification/README.md)
for other subsystem tests and manual scenarios.
