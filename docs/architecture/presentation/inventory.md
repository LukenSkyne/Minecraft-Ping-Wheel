# Inventory preview and tracking

Hold the ping key over a supported container to preview its contents. In
Details, you can select one item or fluid to track. Preview and Tracking are
enabled by default and require no separate opt-in.

| Stage | What the player or recipient sees | What the server does |
| --- | --- | --- |
| [Preview](#preview) | The inventory list can show rows while the scan is still in progress. | Checks access and scans the authorized item and fluid views once for the frozen target and face. |
| [Selection](#from-preview-to-tracking) | A successful selection creates one Ping. Authorized recipients can get a [chat receipt](#creation-snapshot-receipt) without waiting for Tracking. | Validates the selected row and freezes its retained value at creation, even if Preview is partial. |
| [Tracking](#tracking) | The marker can show that provisional quantity as updating. Later totals change the marker, not the chat line. | Scans for the selected resource and publishes totals from complete, usable observations while the Ping lives. |

Suppose the server accepts `SELECT` and creates a Ping for iron ingots in a
chest. At creation, the server's retained Preview row shows 12 ingots. The
server has not yet handed off the full set of item rows for this Preview
revision, including unchanged rows from earlier batches. As a result, the
chat receipt for authorized recipients reports 12 with an uncertainty
indicator. If Tracking finds 20 in a complete scan, the marker
can show 20. If a later complete scan finds none, it shows zero. If the Ping
owner loses read access to the chest, the source is invalid, not empty.

Use these sections to trace a particular decision:

- **Who can see or read the contents?** [Recipient grants](#receiver-authorization-freeze-points),
  [session hints](#lane-policy-hint-and-refresh) and [provider checks](#provider-layer-and-safety).
- **What happens if work stops?** [Preview retries](#preview-attempts-retry-and-no-progress-watchdog),
  [selection failures](#selection-outcome-and-tracking-creation-failure),
  [source recovery](#source-identity-invalidation-and-recovery) and [repair](#completed-scans-and-repair).
- **What does a count mean?** [Item variants](#item-variants-and-component-fallback),
  [fluid quantities](#fluid-variants-and-quantities) and [status presentation](#status-presentation).
- **How does the server scan and send data?** [Incremental reads](#native-incremental-reads),
  [detached snapshots](#detached-snapshot-capture-and-schema), [shared rounds](#certified-tracking-observation-pools),
  [publication checks](#publication-authority-and-progress) and [budgets](#budgets-queues-and-memory).
- **How can I interpret a report or HUD row?** [Diagnostics](#limit-and-failure-diagnostics),
  [performance monitoring](#performance-monitoring) and [HUD presentation](#hud-projection-and-presentation).

This page defines the inventory rules for versioned presentation. See
[related contracts and decisions](#related-contracts-and-decisions) for the
shared mechanisms, rationale and verification coverage.

## Resource lanes and scope

There are exactly two resource lanes: `ITEM` and `FLUID`. One Preview request
opens each authorized lane in the same session for the same frozen target and
face. The [network protocol](../network/protocol.md#inventory-previewtracking-route-inventory-v2)
defines the shared request, commit replay and close rules. The
[presentation snapshot](presentation_snapshot.md#dedicated-delivery-adapters)
declares the fields.

Each lane has its own recipient field authorization, source binding, status,
baseline, revisions, checksum, completion barrier and historical publication
proof. Equal registry IDs, opaque entry keys or baseline numbers in different
lanes never identify the same data. Invalidating or repairing one lane cannot
clear or complete the other.

Each selection tracks one resource identity in one lane. Both lanes follow the
same rules for Preview, handoff, bootstrap, publication and recovery. In either
lane, only a complete scan can establish zero by absence. Item component and
display rules do not apply to [fluid identity and display](#fluid-variants-and-quantities).
Only items can use certified observation pools.
Fluids require the exact owner and face and a fresh observation under
[shared sources](shared_sources.md#observation-eligibility-and-sharing).

Fluid access covers static block storage through a supported loader storage
or handler route. It excludes cauldrons, moving structures, entities and private
inventories and introduces no new Target Type. A provider-confirmed
external block remains eligible only in supported target contexts.
The [Sable binding](../../integrations/sable.md#server-information-sampling)
does not enable moving or otherwise unsupported storage by itself.

## Receiver authorization freeze points

The server makes two independent decisions about who can receive content:

| When | What the server freezes |
| --- | --- |
| `OPEN` | The request's grant for each lane it opens, independently of any Ping. The request's [`OPENED` response](../network/protocol.md#inventory-previewtracking-route-inventory-v2) carries these grants before any Preview data. |
| Successful `SELECT` | The new Ping's grants for the creation snapshot receipt and later Tracking content. The server resolves them at creation, independently of the Preview grant. |

The [global authorization contract](presentation_snapshot.md#frozen-recipient-content-authorization)
defines the effective set, its inputs and the effects of later grants and
revocations. A later lane denial or configuration change that affects only
recipient permissions does not clear an existing Preview lane or Ping.

The server still checks the current session and view, known-marker eligibility,
marker expiry and the source owner's right to read. Read conditions include
world state, lock or key, loot table, lease and read scope. Even when the owner
is also a recipient, a read check does not revisit frozen presentation field
permissions. Revoking that permission cannot end the old Ping through a read
check. A budget refusal and a source failure are separate outcomes.
See [D0019](../../decisions/D0019-provider-trust-and-frozen-recipient-authorization.md)
for the trade-off between overhead and timeliness.

## Lane policy hint and refresh

The session's `POLICY` hint advertises which target types may open a new Preview
or submit a new selection in each lane. It cannot grant access. A new `OPEN`
checks current authorization for the actual target type. A new Ping does so
for its actual audience. Refreshing the hint neither clears nor widens
[frozen grants](#receiver-authorization-freeze-points). Source-owner authority,
read scope, source identity, marker expiry and resource budgets stay live checks.

The server re-evaluates the hint when:

- `HELLO` creates or renews the session.
- A new `OPEN` arrives or a new `SELECT` creates a Ping.
- A presentation session or compatible schema changes the session view or
  whether the lane can be decoded.
- An explicit configuration change or permission-provider replacement can
  change which target types the lane allows.

Between triggers the session may keep its last hint. The server does not poll
a replaceable permission provider just to detect internal changes. Until a
trigger occurs, the hint and diagnostics based on it may show the old view.

A new hint replaces any older queued hint for that lane. The server discards
the queued hint unless its inventory session and final epoch/view stamp are
still current. Refresh uses the same `POLICY` kind, route and schema versions.
The [inventory-v2 route](../network/protocol.md#inventory-previewtracking-route-inventory-v2)
defines the wire grammar.

These triggers apply only to inventory hints. The session `SECTION` mask and
Property preview checks are separate. The non-Ping Property preview uses the
intersection of advertised and fresh permissions under
[target content preview](presentation_snapshot.md#target-content-preview).

## Source identity, invalidation and recovery

Each accepted inventory marker has one Tracking consumer, even if several
markers refer to the same chest or Vault. It tracks the live Ping and its
original physical target. It aggregates and publishes independently. Removing
one marker releases only its own references.

### What identifies the source

| Source | Identity | What stays separate |
| --- | --- | --- |
| Ordinary block | Dimension, block position and original block registry ID, or a canonical container alias. | Changing a block state or property under the same registry ID does not create a new source. |
| Double chest | A canonical alias over both half positions and the original registry ID. Either half addresses that source. | The half hit remains the physical target and exact read binding. The marker also keeps its server-frozen [logical group key](../identity/target_model.md#frozen-logical-block-groups). |
| External block | Provider scope, provider-confirmed sub-level, canonical container alias and frozen read context (owner and face). | The provider-confirmed position does not replace the original detached target. |

Neither the Ping ID nor the logical group belongs to the physical source key.
There is no source-instance generation. An observation, even a complete
detached snapshot, supplies evidence about the source. It does not define the
source key or a generation for the source or protocol baseline.

The exact binding and generic read scope include the read owner's UUID and
frozen face, even in a [certified pool](#certified-tracking-observation-pools).
Equal groups or permissions alone do not prove that two views are equivalent.
Under the [observation eligibility rules](shared_sources.md#observation-eligibility-and-sharing),
compatible consumers can share a paid slot journal even when they select
different items.

Each external candidate needs its own provider-confirmed read binding and
validity check. Different opaque locators identify distinct candidate bindings,
but can refer to one physical source if the provider, sub-level, dimension,
owner, frozen face and canonical container alias all match. A locator alone
cannot establish physical identity. After commit, reads use the active lease's
current tracking point. Refreshing the locator does not create a new source,
and a stale locator cannot supply a read position.

### When a source becomes invalid

A destroyed, missing or otherwise unavailable source is invalid. So is a view
whose pairing, slot mapping or other topology changes during a sweep. For a
committed external source, movement of the tracking point or a change in the
members visible to the provider invalidates the old observation. The narrow
[Sable fluid sub-level transition](../../integrations/sable.md#fluid-sub-level-transition)
uses updating instead.

**On invalidity**, Tracking discards any partial sweep, stops valid updates and
withdraws queued valid state, including the initial Preview seed. It sends
`INVALID` as a priority control, independent of item quotas but charged to
[total bytes](shared_sources.md#sync-publication).

The seed is permanently retired. Neither recovery nor repair can republish it.
A received quantity may stay visible in grey as history until a fresh complete
scan replaces it. History contributes nothing to a new baseline's checksum or
completion state.

**Before the hard deadline**, Tracking may probe and poll for recovery while
the Ping is alive. A different block type at the position is invalid for as
long as it occupies that position. The source may recover if the original
registry ID returns in time.

**On recovery**, the server keeps the Ping ID, advances the inventory status
revision and assigns a new inventory snapshot identity. It starts a clean
baseline per Ping and recipient under fresh revision fences. It invalidates
old values and streams rather than merging them into the new observation.
A replacement total requires a fresh complete scan.

External recovery resolves and authorizes the current provider-confirmed
binding again. It rejects a wrong sub-level or tracking point. Ordinary block
replacement rules do not change target identity globally or extend or revive
an external lease. External providers retain their stable target IDs, current
leases and removal rules. Entity and private inventories need separate contracts.

### When Tracking ends

Invalidity never removes a marker or changes its lifetime. The marker's expiry
is the hard Tracking deadline. There is no separate duration setting or earlier
Tracking-only grey interval. Expiry or removal stops all scans and recovery
probes permanently. Other Preview or Tracking consumers cannot reactivate the
expired consumer.

When the client removes the accepted presentation marker, including at expiry,
it clears that marker's inventory state and known-marker eligibility. Inventory
revision fences and presentation and marker tombstones reject late data.

## Certified Tracking observation pools

Two players can share the work of reading a chest without sharing permission
to read it. Under every partition policy, each certified item Preview or
Tracking consumer must have its own authorized association with the physical
observation. This applies even to the consumer that starts the round.

### Which reads can share a round

Sharing across exact bindings requires a provider certificate for an identical
ordered read graph. The supported routes are exact ordinary vanilla chests and
trapped chests, including verified pairs, and the ordinary NeoForge
[Create Vault route](../../integrations/create.md#vault-inventory-provider).
Unknown providers, decorators, generic capabilities, external/Sable bindings,
detached snapshots and cursorless enumeration keep exact owner/face isolation
and their own eligibility rules. A stable cursor or in-place revalidation alone
does not qualify another route.

Certification consumes an admitted metadata budget. It reads no contents and
caches no permission result. It establishes the concrete route, current world
and registry objects, exact member objects in order, segment boundaries and
every visible member-local address in order. Matching aliases, slot totals or
hashes alone are insufficient. Only proof of an identical physical address
sequence permits normalization of hit-relative roles and face labels.

For a supported vanilla chest, the certificate owns a snapshot of the entity
and ordered address and member lists. Later changes to the producer's lists
cannot rewrite it. The server proves the mapping once at certification. Later
checks use neither the producer's lists nor another walk of the frozen mapping.
They still verify the live world and registry, exact member identity and loaded
state, chest pairing, container size, owner read authority and locks.

The pool key combines the graph and the round's frozen partition policy. Player
separation adds the owner to the key. Face separation adds the frozen face.
[Server configuration](../../config/server.md#inventory-policy-object) defines
these independent switches and defaults. Turning either off permits reuse only
for equivalent views. Each participant keeps its exact binding, proof and
owner-authorized read port for scanning and for evidence after completion.

### Joining an active round

| New consumer | Eligible active observation |
| --- | --- |
| Tracking | A round started by either Preview or Tracking. |
| Preview | A Tracking cohort under the same policy, or an active participant with the same exact source key and generic read scope. |

Tracking must actually be associated for scanning. A departed creator, a past
marker or a hold for future handoff cannot enable sharing across players or
faces for Previews alone.

The server selects the oldest eligible active round. All of these conditions
must hold, and the server checks eligibility again after metadata callbacks:

- The full graph and proof match. The round uses the current policy and is unsealed.
- The new consumer's own binding passes an admitted, current `VALID` check.
- The round still owns a physical journal and has actual demand for scanning.
- Neither preparation nor projection has failed or reached a terminal state.
  The round has no last result or has a readable `CONTINUE`.

The association must be installed while eligible. Starting attachment before
completion is not enough. A `COMPLETE` round, even in the same tick, cannot
serve an unrelated newcomer. Neither can an `INCOMPLETE`, failed, unavailable,
released or closed round. New requests and selections have no cache of
completed results.

### Replay, progress and failure

One round owns the committed slot journal and one catalogue, including collision
history and detached display metadata. Each consumer starts its cursor and
accumulator at zero and replays from the beginning, never from a peer's partial
sum. The prefix can predate attachment or marker creation. It combines with
later reads of the remaining slots under [mixed-time sweep rules](#native-incremental-reads).
Associated consumers may finish replay after physical completion. A Tracking
consumer already entitled to a successor can still use its bounded handoff to a
completed or sealed round. That exception does not extend to unrelated newcomers.

With sufficient admission and no failures, a cohort can cover N slots with N
content getters. Each participant still pays [logical replay costs](#budgets-queues-and-memory)
and undergoes its own authority checks. A delay in admission or scan cadence
can cause a consumer to miss the round entirely.

The consumer extending the journal uses its own authorized port. Checks
distinguish valid, authority-denied, structurally invalid, unavailable and
deferred outcomes.

| Event | Effect on progress |
| --- | --- |
| Creator leaves or only one owner loses authority | Release that participant. Authorized peers continue from the committed end. |
| Authority or read failure | Append none of the attempted page. Getters, processing and catalogue growth already attempted stay charged, even on retry. A common structural or unclassified read failure may invalidate the shared observation. |
| Capacity exhausted | Keep the validated prefix as explicitly incomplete under the native read rules. |
| Work deferred | Advance no cursor. Deferral establishes neither completion nor absence-derived zero. |

An ordinary restart excludes that consumer's previous, abandoned and already
consumed generations. The consumer may join a newer compatible round that
started before the restart and is still active. Staggered groups can converge
without a global capture timer or resetting peers' progress. Recovery is
stricter: a surviving peer's round from before invalidity cannot supply it.
These sequence limits govern local eligibility, not source or wire identity.

### Changing the partition policy

Each time the runtime advances, it copies the primitive policy values, even if
the same object changed in the same tick. Each round freezes its copy. A change
seals old rounds against new certified associations (including Preview) and
new successor entitlements. Reversing a switch does not reopen a sealed round.

Existing scans and previously granted Tracking successors finish under the old
policy. New scans use the current one. Overlapping generations must stay bounded
while preserving serviceable peers' progress. Abandoned work must release
replacement capacity and cannot keep an unbounded chain alive. A policy change
alone does not invalidate data, retire a seed, reset a baseline, refund work or
alter marker lifetime.

## Preview

Holding the ping key starts a bounded initial Preview request, not a legacy
subscription. The player can browse rows as the server scans and select a
resource before the scan finishes. Opening Preview does not create a Ping.

### Opening a request

The server derives one bounded target at open time and keeps it for the
request. The request carries neither a player identity nor a client-selected
count. The server checks target and field permissions, range, locks and safe
read access, then [freezes the grants](#receiver-authorization-freeze-points)
for the lanes it opens.

- Accepted ordinary blocks and uncommitted, provider-confirmed external
  candidates support Preview. An external candidate also requires provider
  validation without allocating a reference.
- Entities, private inventories and committed external targets report
  unavailable until their own contracts exist.

Opening creates no marker identity, provider reference or Tracking state and
resolves no marker group key. The session and request IDs are independent of
Ping and inventory snapshot identities. Within the session, the request ID
scopes Preview state and publication. The server assigns bounded opaque entry
keys per request and lane, not registry IDs. See [quota scopes](#budgets-queues-and-memory).

### Rows, ordering and completion

Preview uses one sweep. Each resource group orders its rows as follows:

| Event | Row order |
| --- | --- |
| First batch | Sort by quantity immediately. |
| New batch before vertical scrolling | Newly discovered entries may reorder the list. |
| New batch after vertical scrolling | Keep existing rows in place. Sort the new batch internally and append it. |
| Only a count changes | Keep the row in place, even at zero. |
| List reopens | Sort the data discovered so far. |

While the scan is updating, the list may show missing data with progress.
Successful completion requires at least one visit to every slot and delivery
of all data through the complete-scan watermark. An empty send queue alone
cannot establish completion. The list must show any irreparable incompleteness.

A **cut** is the set of data covered by a publication. The final Preview cut
includes the lane's entire retained projection for the request, even unchanged
aggregates and entries from earlier sparse batches. A sender handoff is not a
recipient acknowledgement. Withdrawing the cut cannot replace its data barrier
with an empty completion.

The server may send partial batches. If a send would exceed the client's
allowance, the server sends fewer entries or delays the send. It drops an
indivisible attempt whole. A global overage delays sends, with the lowest
priority yielding first. The queue merges by request stream (target and client),
then keeps the latest absolute value for each item key, including zero. Dropping
one sparse batch must preserve every other key's latest value without
repackaging duplicates.

After completion, the request retains its original rows, references and
evidence subject to continued validity. Leaving the list open does not restart,
recapture or force-close Preview. It holds no legacy handoff or right to a
future Tracking round, so staying open cannot stall later Tracking sweeps.

### Rebuilding the view within an epoch

The request keeps its logical identity, lanes and any pending terminal status.
The server retires the old fences and establishes publication for the rebuilt
view and baseline. Until it successfully hands off the replacement `OPENED`
grant, it holds back every `PREVIEW` frame for that request, even a terminal
`INVALID`. This wait does not revoke the request or extend its life through
cancellation or a true presentation epoch change. See the
[network protocol](../network/protocol.md#inventory-previewtracking-route-inventory-v2)
for cancellation.

### Preview attempts, retry and no-progress watchdog

A held Preview keeps one logical handle for the frozen target, face and target
type. The selector's fence and status area belong to that handle. Each attempt
uses a new wire request ID with the same frozen input. Before opening a
replacement, the client retires the failed attempt's rows, references and
request ownership so retries do not accumulate request or lane quota.

**When does the client retry?** Each lane has its own terminal state.

| Result | What the client does |
| --- | --- |
| Complete empty view, usable partial row or successful sibling lane | Keeps the result without retrying. A missing, stalled or unsupported optional `FLUID` lane cannot reopen a completed or progressing `ITEM` lane. |
| Stall with usable partial rows | Ends that lane as incomplete and keeps its rows. |
| Typed reason exactly `SOURCE_UNAVAILABLE` | Immediately stops that lane for this handle. Shows it as unavailable with the localized cause and no retry ordinal. No replacement attempt runs for that lane. |
| Other failure without a usable result | Retries within the limit below. |

`SOURCE_UNAVAILABLE` means the source is missing or otherwise unavailable,
not empty. The stop does not close the handle or cancel an available or pending
sibling. Once no such sibling remains, source loss disables the Details
inventory entry and returns an active inventory path to the nearest valid
ancestor. The stopped lane cannot resume on this handle. A new held interaction
can request the same source again. An existing Ping may still
[recover before expiry](#source-identity-invalidation-and-recovery).

**Retry timing.** After the first retryable failure the client makes at most three more
attempts. It waits five seconds from each preceding failure on its monotonic
clock. A late tick starts at most one replacement, never a catch-up burst.
During the wait and replacement attempt, the localized cause precedes the
retry number and maximum, for example `reason: Retrying...(1/3)`. Exhaustion
leaves no pending retry or further request. Unlike terminal source loss, it
keeps the Details entry available. An open list becomes a status-only panel
showing just the localized final cause.

**What counts as progress?** An attempt times out after a finite period of
inactivity while waiting for the session, opening, scanning or delivering. The
first `OPENED` grant initializes the progress clock. A same-epoch regrant
preserves it. Only a newly accepted progress revision or a newly received data
part refreshes it. Revision zero declares a phase only. Repeated `DEFERRED`
notices, duplicates, superseded attempts and older views do not count. With
real progress a large scan can span many watchdog periods, subject to per-tick
work, memory, queue and wire budgets. There is no total-duration cutoff.

After a local watchdog stop, the attempt's terminal fence blocks late
non-`INVALID` data, ordinary same-epoch regrants and stale progress notices from
reopening the lane or returning it to updating. A necessary `INVALID` still
retires the retained prefix. The client can still process a terminal
`UNSUPPORTED` control for that lane.

**When the handle ends.** Cancellation, a target or selection change,
confirmation, a true presentation epoch change or disconnect immediately
stops the handle. The client discards any queued retry and opens no later
attempt. Releasing Ping while the [wheel remains open](../picking/wheel.md#opening-and-selection)
does not end Preview. The
[network protocol](../network/protocol.md#inventory-previewtracking-route-inventory-v2)
defines `CLOSE` and the same-request cancellation exception.

### From Preview to Tracking

A submitted selection asks the server to track one resource at the authorized
source. The server creates a new Ping synchronously on acceptance. It never
stages multiple resources for one Ping. A committed selection follows the
same [Easter egg rules](../markers/easter-eggs.md#selection) as any successful
Ping. The [wheel](../picking/wheel.md#inventory-list)
defines how the player confirms a row or its annotation.

The player selects an identity, not a slot. For example, a hopper can empty
the observed slot before selection without invalidating the source, binding or
selection. Creation needs no presence witness, additional content getter,
fallback search or asynchronous deadline. A complete Tracking observation
determines the subsequent count.

**Which value is selected?** The server resolves the opaque reference only in
the sender's still-open request under its current baseline and state fences.
Both normal and component-fallback references must preserve component identity
in their respective modes. The server rejects a reference if it is forged,
missing, retired, known to be invalid or from another request. It also rejects
a missing retained count rather than treating it as zero.

- An exact reference uses only the current retained count for its exact key.
- An aggregate reference uses only the current folded key's count, never a
  different resource-ID subtotal or a retired exact entry.

The server's value may be partial or newer than the last row the client saw.
The count on the player's screen cannot authorize the starting quantity.

**Which Ping Type applies?** The whole marker uses the frozen Target Type's
default Ping Type. The player's choice annotates the resource separately.
The target's effective [property Ping Type policy](presentation_snapshot.md#property-ping)
applies, with one exception: for an item on a block tagged `#c:chests`, add
one known [`take`](../identity/catalogs.md#ping-type-values) entry. Items on
non-chest targets, fluid annotations and ordinary property selections never
gain `take`.
The client builds the item menu from the accepted registry's actual tags. The
server checks the provider-confirmed physical block and its live tags, not a
client-expected registry or claimed tag.

**How the server commits the handoff:**

1. Apply [marker creation authority](../authority/target_validation.md), including
   current target, range, rate, channel, audience and marker lifetime checks.
   Materialize an external candidate once, then bind the original input to the
   committed target.
   An ordinary block must match its original identity exactly. For an external
   candidate, both current provider-confirmed read bindings must resolve to the
   same provider, sub-level, physical root block and registry. Equal registry
   IDs cannot bridge different hit roots.
2. Revalidate the source, owner/face binding, current owner read conditions and
   original Preview source and layout evidence through metadata checks. Check
   the reference, annotation and selection capacity and admit retained memory.
3. For a certified partial selection, try to secure Tracking's own association
   while Preview still holds the active round, before normal close. This
   metadata-only join starts no round or catalogue and reads no contents.
   If no round matches or the budget defers the join, an otherwise valid
   creation can proceed. If the current check finds the source invalid, reject
   creation. A completed Preview cannot supply the join.
   Any reuse must meet [active admission rules](#joining-an-active-round).
4. Resolve and [freeze the new Ping's grants](#receiver-authorization-freeze-points)
   at creation. Store the marker, install its committed Tracking association,
   then publish the created notification. A failure before storage releases
   the acquired reference and stores nothing.

The Tracking lease keeps the committed input and one detached selected value
as its [display seed](#selected-preview-bootstrap), not the Preview consumer's
state. The recipient's atomic initial derives the inventory kind of the
[receipt content descriptor](presentation_snapshot.md#receipt-content-descriptor)
from the committed association and creation snapshot. It needs neither a
second chat metadata cache nor a later Tracking revision.

### Selection outcome and tracking creation failure

Each `SELECT` admitted for processing has one terminal outcome.
The client matches it to a pending commit by request ID, commit ID and lane
in the current session and view. A newer selection cannot hide a delayed
result for an older pending commit.
Repeating a `SELECT` cannot create another marker or incur another rate charge.
The [network protocol](../network/protocol.md#selecting-an-entry-and-receiving-the-outcome)
defines which requests the server ignores and when it can replay an outcome.

[Ping feedback](../../UI/ping-feedback.md#inventory-tracking-creation-failure)
shows exactly one dedicated localized line for a matching typed server
rejection, a local refusal before dispatch or a transport failure.
The localized inventory failure reason follows the literal `[pingforit]` marker.
Duplicates and replays do not repeat the line. The client never automatically
resends the selection. Shared causes keep their generic marker rejection.
The stable inventory-specific reason travels separately under the
[network protocol](../network/protocol.md#inventory-previewtracking-route-inventory-v2).

After storage, a publication or delivery failure calls for ordinary diagnostics
on committed state. It neither undoes nor repeats creation, the success outcome,
the atomic `CREATED` initial or the receipt. Marker lifetime stays unchanged.

## Creation snapshot receipt

On first receiving the marker, the client can report the creation quantity in
chat without waiting for Tracking. In the iron ingot example, a recipient
authorized at creation receives both the marker and later Tracking updates
without opening Preview.

```mermaid
sequenceDiagram
    accTitle: Why the chat receipt and HUD can show different counts
    accDescr: The server freezes a partial Preview count of 12 iron ingots at creation. The HUD may show 12 while Tracking scans or go straight to the complete total of 20. The chat receipt stays unchanged.
    participant P as Player
    participant S as Server
    participant R as Authorized recipient
    S->>P: Partial Preview
    P->>S: SELECT<br/>by row reference
    Note over S: 12 retained at acceptance
    S->>R: CREATED snapshot: 12
    Note right of R: Chat can show 12 as uncertain
    opt Seed sent before the Tracking scan finishes
        S->>R: Seed (12, updating)
    end
    S->>R: Full Tracking total: 20
    Note over R: HUD can show 20, chat unchanged
```

After the [selection checks](#from-preview-to-tracking), the server freezes
the selected row it retains: resource identity, label, optional bounded display,
authoritative `long` amount, aggregate mode and admitted annotation. Neither a
client upload nor a recipient cache can supply a missing row. Creation would
fail instead.

If the source is still valid at handoff, an authorized recipient gets one
bounded snapshot in the same atomic `CREATED` initial as the marker and Basic
section. If the source becomes invalid after creation but before handoff, the
server can still send `CREATED` with the marker, Basic section and a
`SUPPRESSED` receipt but no snapshot.

The server stops publishing the snapshot permanently if the source becomes
invalid, the owner loses read access or a fresh scan folds the selected exact ID
into an aggregate. If source validation is deferred or the budget blocks
delivery, the server retries delivery of `CREATED` later.

`previewComplete` records whether the server handed off the **current complete
cumulative Preview cut**. Finishing the physical sweep, emptying the publisher
queue or receiving a client acknowledgement does not establish that handoff.

| `previewComplete` | Quantity in the receipt |
| --- | --- |
| `false` | Always uncertain. This does not block creation. |
| `true` | Uncertain only if the quantity state is independently uncertain. Waiting for Tracking alone does not make it uncertain. |

Later Tracking revisions never rewrite this snapshot. Tracking may send a
separate [display seed](#selected-preview-bootstrap) before its first full result.
The receipt supplies no Tracking baseline, checksum input, absence-derived zero
or evidence of source completion.

Marker expiry or removal neither resends the snapshot nor extends its life.
See the [receipt content descriptor](presentation_snapshot.md#receipt-content-descriptor)
for projection authority, [names and chat](../rendering/names_chat.md#content-receipt-lifecycle)
for the message and separate property lifecycle, and
[budgets](#budgets-queues-and-memory) for admission.

## Tracking

Tracking sends a baseline snapshot followed by absolute values for the selected
resource. The server may need to scan every slot but publishes only selected
keys. Only the [identity-fallback aggregate](#identity-refusal-and-aggregate-folding)
combines all variants of one ID. An incomplete scan cannot establish a total
in either mode.

### Selected-preview bootstrap

Tracking can publish the selected Preview quantity as a provisional seed.
If the first usable scan completes before the server hands off the seed,
the server withdraws any queued seed and publishes the complete result
instead. That total can be the first Tracking quantity the recipient sees.

An initial seed is `UPDATING` with `completeScan=false`, even after a complete
Preview. Updating alone does not turn an exact seed grey. An aggregate keeps
its grey All variants qualifier. The seed retains only the selected identity, bounded
display and authoritative `long` quantity. Preview can release its catalogue,
journal and unselected values on close without losing the seed.

**When the seed can arrive.** On success, the server synchronously stores the
marker, installs the Tracking sidecar, initiates Basic notification and records
the outcome for that commit. The earliest it can send the seed is the next
eligible normal publication tick after Basic.
Byte, queue and memory limits may delay it further. The recipient needs no
Preview of their own, but must have the creation-time grant and pass current
session, known-marker and expiry checks. After creation callbacks and before
sending retained data, the server pays for fresh checks of the owner's read
conditions and source metadata.

`SELECT` never drains queued resource data. No selection, whether unknown,
duplicate or valid, can use an earlier approval in the same tick to release an
older seed. These checks require neither a content getter per packet nor a
global authority refresh loop. Bootstrap adds no pending-selection or
cancellation state. The [at-most-once outcome](#selection-outcome-and-tracking-creation-failure)
still covers creation, materialization, rate charging and storage.

**What replaces the seed.** Tracking starts its own cursor and accumulators at
zero. A [certified active round](#certified-tracking-observation-pools) may
include slot observations from before creation. Fluid and other noncertified
routes require fresh observations. Neither route continues Preview's cursor
or adds the seed to the scan. The seed is provisional display history, not a
`CaptureResult`, native sweep evidence or a completed observation. It is
separate from the one-shot [creation receipt](#creation-snapshot-receipt).

| Event | Recipient display and publication rules |
| --- | --- |
| Seed baseline installed, first scan partial | Show the last closed seed, not a partial accumulator. Even delivery of every seed part does not establish source completion. |
| Early `READY` or `UNCERTAIN`, matching heartbeat or checksum | Keep an installed seed updating or preserve an existing incomplete or invalid state. Controls cannot fill missing parts or change the displayed quantity's quality. |
| First complete, usable scan | Publish a newer resource revision even for an equal quantity or equal aggregate. Absence yields zero without removing the marker or changing its lifetime. |
| First readable scan ends `INCOMPLETE` | Keep any received seed as grey history. Withdraw obsolete queued updating cuts before admitting a retry. Repair may replay the retained seed only as incomplete, never as updating or complete. |
| `INVALID` | Permanently withdraw the seed from publication under [source recovery](#source-identity-invalidation-and-recovery). |

The client replaces a seed only when all parts of the complete-scan cut arrive.
Late provisional data cannot downgrade an accepted complete cut. Wait for the
corresponding data before comparing a future completion checksum under the
[waiting and repair rules](#completed-scans-and-repair).

Only an installed, closed projection can become history. If delivery fails
partway through a multipart replacement, neither its entries nor its metadata
can replace the display or become history. Repeated invalidation or recovery
updates preserve that history until a newer cut closes. A closed empty
projection is distinct from having received nothing. History alone contributes
nothing to a new baseline's digest or completion. See [status presentation](#status-presentation)
for the quality of completed native and generic observations.

### Completed scans and repair

**Scan cadence.** The next sweep is due one Tracking period after the current
observation completes, not at a global period boundary. There is no separate
capture-cycle setting. A slow consumer keeps its paid observation and progress
across ticks and periods. Newer sweeps cannot reset or starve it. The last
accepted totals stay visible while a replacement is partial.

**Read authority.** The sampling owner is the Preview requester or, for
Tracking, the bound Ping owner. Every read, use of cached data and recovery
probe checks locks, loot tables, loaded state, block identity and view topology
for that owner. Before publishing cached or queued valid data, the server
checks again. If the owner can no longer read the source, the server withholds
the data even from authorized recipients.

Recipients need not hold a key or reproduce the owner's look or read conditions.
The marker's acceptance range and frozen [audience](../authority/target_validation.md#audience-snapshot-at-create)
apply. [Frozen recipient authorization](presentation_snapshot.md#frozen-recipient-content-authorization)
resolves the [field policy](presentation_snapshot.md#per-target-type-field-policy)
for the target type. A send-time read check does not change those rules.

**When zero is valid.** A complete, successful, authoritative scan reports zero
if the selected resource is absent, even when the container holds other items.
For a face-scoped source, an empty result covers only the slots that face
exposes. A partial, unknown or incomplete observation never implies zero.
Ordinary content changes neither rewrite retained slots nor invalidate the
layout. Unread native slots follow [incremental read semantics](#native-incremental-reads).
A detached snapshot keeps the contents it captured.

Apart from the Preview seed, only a complete scan produces a normal valid
quantity update. One batch can span periods and fragments without rescanning
per fragment. [Sync publication](shared_sources.md#sync-publication) defines
per-key revisions and sparse updates.

**Heartbeats and repair.** A periodic heartbeat carries only a checksum and
watermark. It never resends state. Neither of these zero values means unlimited:

| Setting | Positive value | Zero |
| --- | --- | --- |
| Heartbeat | Selects a cadence in the configured range. | Disables only periodic heartbeats, not other repairs or status messages. |
| Negotiated resynchronization cooldown | Throttles abnormal repair retries in Tracking periods. | Both client and server skip the cooldown, including an old positive deadline. There is no minimum or same-tick limiter. |

Coalescing, publication fences and work, queue, memory and byte budgets still
apply. A new Ping's initial push is exempt from the cooldown, not the byte budget.

**Waiting for data.** The client waits for missing data separately from
throttling repair requests. The common window is
`max(3 * trackingPeriodTicks, 8 ticks, resyncMinPeriods * trackingPeriodTicks)`.
It governs unknown-baseline streams, completed-data gaps and future-heartbeat
gaps, so a zero cooldown does not make these waits expire immediately. If an
unknown baseline is not obtained within the window, its buffered stream is
dropped and repair is scheduled subject to the cooldown. There is no independent
timeout setting. An admitted, stable, serviceable fragmented baseline may
continue beyond the window and complete. Repeated requests must coalesce,
resume or reuse that work. Scheduling must prevent unbounded restarts and
starvation for a stable, serviceable source. Sustained overload or insufficient
bandwidth can still prevent completion.

Baseline assembly is bounded. The checksum covers the selected projection the
recipient's frozen grant allows, including identity mode and explicit zeros.
Never compare partial fragments with a future state. A gap or mismatch schedules
snapshot repair under the waiting and cooldown rules. A mismatch alone does
not establish TCP loss.
Baseline fragmentation, item-by-item application and offered-versus-delivered
watermarks follow [sync publication](shared_sources.md#sync-publication).

### Publication authority and progress

Each offered, admitted or delivered cut retains the exact binding and proof
from its own observation. A newer offer cannot authorize an older admitted cut.
A heartbeat uses evidence from delivery, not the latest offer. This pins source
metadata, not the shared journal or catalogue. Bootstrap uses its own admitted
metadata without another item getter or retaining the Preview round.

Fluid proofs use bounded [weak identity evidence](shared_sources.md#weak-historical-identity-evidence)
without retaining external live access. A weak match cannot authorize a new
scope. Scope changes follow the provider's continuity contract.

| Fluid proof | Required action |
| --- | --- |
| `SAME` | Continue only if current validation passes. |
| `CHANGED` within the same scope | Follow [invalidation and recovery](#source-identity-invalidation-and-recovery). |
| `UNVERIFIABLE` | Rebuild the unusable proof before reporting success. Only an actual budget shortage may defer this work. The result is neither a permanent defer nor an empty view. |

**Final handoff.** Every frame carrying a quantity (including a seed) and every
completion, checksum or heartbeat that signals success follows this order:

1. Encode, measure the actual budget cost and establish wire eligibility.
2. Immediately before irreversible transport handoff, recheck the source
   owner's read conditions for this cut, along with the current session,
   known-marker and expiry checks. Use the request's or Ping's frozen recipient
   grant without re-evaluating it. Earlier approval in the same tick is not
   evidence of current read access.

Failure-only controls need no successful source grant. Deferral advances no
part index, delivered watermark or heartbeat and spends no wire bytes for an
unsent frame. Attempted validation stays charged. The server latches source
failures as they occur. Normal failure handling withdraws affected valid
publications outside the publisher's iteration so revocation during a callback
cannot disrupt it. Owner-only failure leaves authorized peers' progress intact.
Invalidity permanently retires the seed and permits only the grey history
described above.

**Capacity for validation.** Before scans or ingress on each new tick, one
context with a pending valid frame may reserve capacity from the probe,
provider-work, item-work and workspace ledgers. Contexts take turns. Further
ingress in the same tick neither resets those ledgers nor grants another turn.
Other frames use remaining capacity. New work may wait until the next tick.

The reservation grants neither read access nor extra budget. Insufficient
memory or wire capacity or an unserviceable proof can still block progress.
Fewer shared getters do not eliminate each participant's metadata checks or
guarantee lower CPU, memory use or allocation rate.

## Idle source health scheduling

Only completed observations qualify for periodic idle checks. Each consumer
keeps its own last-check time, evidence and validity result. A new, late or
renewed association cannot inherit them from another consumer.

| Consumer state | When to check |
| --- | --- |
| Newly admitted or joining late | Immediately, through its own binding. |
| Preview after its single scan | One Preview period after its last completed check. Do not restart, recapture or repopulate the list. |
| Tracking between sweeps | One Tracking period after its last completed check, independently of the next sweep. Skip Tracking with no recipients. |
| Active or incomplete sweep | Keep advancing under the per-tick budget. Idle scheduling cannot gate, replace or reset that work. |
| `INVALID` | Attempt recovery each eligible tick without waiting for an idle check. |
| Expired, removed or closed | Clear the consumer's idle-health state. |

If a budget prevents a due check or sweep, it stays due for the next eligible
opportunity, not a full period later. A live period change recalculates the
next check from the last completed check using the new period.

Idle checks reuse existing periods and tick budgets without a new setting.
They favor low overhead and timely detection but cannot guarantee a fixed
deadline or strict freshness. Reads, use of cached or queued values, recovery
probes and publication handoffs still check source, owner, scope and read
conditions when they run. An idle check cannot grant permission for later work.

## Item variants and component fallback

Two stacks with the same item ID can appear as separate rows. The variant key
combines that ID with the canonical persistent encoding of the explicit
`DataComponentPatch` on the resident item or supplied by the provider. Each
distinct safely encodable persistent patch consumes its own quota.

- Count persistent additions and explicit removals still present in the patch,
  even an addition equal to a prototype default or a removal with no effect.
  Do not reconstruct entries that native normalization removed.
- Exclude prototype, default and derived components and the root stack count.
  Nested saved items keep their native persistent patch and count semantics.

Exactness refers to this encoding, including native copy or projection
semantics. It does not promise to preserve every raw field or hidden runtime chain.

### Component classification and encoding trust

The native codec defines persistence, not a Ping catalogue or registry namespace.

| Explicit patch entry | Effect on identity |
| --- | --- |
| Registered type with a persistent codec | Include its complete native persistent encoding, even if Ping does not recognize the type or value shape. |
| Registered type with a `null` codec | Treat as transient. Exclude additions and removals. |
| Unregistered type without a reliable component registry ID | Refuse before calling its codec. Neither inventing an ID nor dropping the component yields an exact identity. |

Server capture and client display use the same patch-entry reading contract.
Ping reads only the actual outer explicit patch and follows admitted explicit
values, including nested items' own patches. It does not expand, inspect,
sanitize or copy a prototype/default/derived component graph. There is no
component-layer reader, mod-specific wrapper adapter or reflective wrapper
discovery. Ping refuses an unsupported outer patch rather than reading an
effective map. Minecraft or an installed mod may inherit local defaults when
constructing, naming or rendering stacks. Ping neither owns nor certifies those
defaults.

The audited native fast path has bounded, certified processing and refusal
rules. For other registered persistent types, Ping explicitly trusts the
external native codec without requiring a component-specific integration.
The generic route resolves lookups on demand in the supplied provider's native
registry context, including custom registries the codec needs. It neither
enumerates an arbitrary registry graph nor substitutes built-in registries.

External trust covers generic codec execution, required provider lookups,
getter and `hashCode`/`equals` callbacks on this route, and native `EncoderCache`
internals. The native cache may retain component values, Ops contexts and
reachable references. Ping cannot certify that internal work, allocation or
retained memory, or promise to preempt time or allocation. A small encoding
can still be expensive to produce. Ping's snapshots, queues and catalogues
must not retain resident values or provider objects.

Ping bounds the number of calls before invoking a codec or required lookup.
[Shared accounting](shared_sources.md#cost-accounting) requires advance admission
and finite structure and memory guards for Ping's wrapper work and workspace,
copying, canonicalization, hashing, retention, queues and wire publication.
Only a guarded, bounded copy of a complete successful result can supply an
exact identity. External trust adds no switch or exemption from global guards.

### Display projection

For each variant, Preview and Tracking carry the registry item ID, the
registry-ID label as a translation fallback and a bounded serialized display
patch when available. The client uses that patch for localized ordinary,
custom and variant names and for icons with components. [Names and chat](../rendering/names_chat.md)
defines naming and sanitization precedence, including custom-name forms.

**What the client inherits.** Identity uses the complete persistent explicit
patch. Display uses a sparse persistent patch over local prototype defaults.
Clients with different defaults can render the same authoritative identity
differently. There is no default fingerprint, handshake or version synchronization.
Display never changes the exact key, count, selection reference, identity mode,
aggregate fold or marker lifetime.

| Input | Ordinary display projection |
| --- | --- |
| Explicit addition | Use native persistent JSON. Keep an entry still present even if it equals a default. |
| Explicit removal | Keep the removal (a tombstone) throughout ordinary projection. It prevents local inheritance of that value. |
| Item lore, or the contents of a shulker-box item | Always suppress with fixed tombstones, regardless of size, without reading defaults. Apply the same rule to nested items reached through explicit values. This does not hide a placed shulker box's readable inventory. |
| Non-shulker container or bundle contents | Eligible for bounded display. Explicit nested shulker items still follow the suppression rule. |
| Unrecognized registered persistent component | Turn an explicit addition into a tombstone for display while retaining its complete persistent value for identity. If present only in a default, neither read nor suppress it. |

Ping does not read defaults, including mutable text, custom NBT, PROFILE or
nested items. It does not sanitize inherited nested content, recursively
authenticate it or synthesize overrides for default containers, bundles,
charged projectiles or food conversions. Display cannot guarantee preservation
of every unknown icon field or isolation of inherited defaults.

**If the display is too large.** Before queue admission, try each step in
order until the display fits the per-item ceiling. A shortage of send bytes
in a period cannot change the chosen display.

1. Use the component display after the ordinary suppressions above, even for
   a naturally empty source patch.
2. Suppress both custom name and item name, even when absent from the patch,
   without reading a local default.
3. Convert every remaining carried component value into an explicit removal.
   Preserve existing removals without clearing every local default.
4. Only if the removal patch still exceeds the ceiling, use the item ID with
   an empty patch. This terminal size exception discards even the tombstones,
   so the native default icon may inherit values they suppressed. It keeps
   the registry-ID label and count.

The canonical `displayJson` form `{"id":"namespace:item"}` represents that
last step and fits every legal ceiling. It uses neither aggregate identity nor
a new wire field, quality flag or protocol version.

Structural errors, display-codec failures and processing-budget refusals leave
the display unavailable (`null`): an empty icon and the registry-ID label.
They do not qualify for the size exception. A display-only decoding or explicit
patch isolation failure also uses the empty icon and label without folding the
identity, changing the selection or losing the authoritative count.

**Retained displays.** Ping keeps only its owned serialized patch. Reprojection
does not revisit resident values or providers, invoke a codec or expand omitted
values. The ID-only form stays unchanged without new tombstones. `null` stays
unavailable. Raising a ceiling cannot restore discarded data.

Isolation, value checks and processing budgets cover explicit mutable values,
including outer entries added by native construction or a working-stack hook
before publication. Inherited prototype, default and derived graphs are outside
these checks. Native inheritance guarantees neither deep copies of defaults nor
the safety of the effective graph.

### Identity refusal and aggregate folding

If Ping cannot safely encode the complete persistent patch, it must use the
grey "All variants" aggregate (`COMPONENT_TOO_LONG`). Its bare-item display
represents the group. This requires a trustworthy item ID and authoritative
amount. A failed source read is unavailable, not an empty entry or aggregate.

Refusal covers encoding errors, partial results, missing reliable component
registration and unsafe or oversized identity trees. This includes nested
persistent data reached through the explicit patch: it affects the outer
entry's entire item-ID group. Neither inherited defaults, a modded ID, an
unfamiliar registered type nor display-only limits or reprojection trigger a
fold on their own. Ping cannot drop an unknown persistent component and call
the remaining identity exact.

Within one Snapshot ID, the fold covers every variant of that item ID until a
new snapshot, including earlier exact entries, unselected variants and later
discoveries. Count each source entry once, retire exact selection references
and fence old exact data and queued streams. The all-ID sweep still requires
permission. An incomplete scan cannot establish an aggregate total.

- **Preview.** Closing the request ends its fold. Reopening starts a new
  projection. [Physical reuse](#certified-tracking-observation-pools) shares
  neither folds nor references. A fold changes only that consumer's projection,
  not the retained slot prefix or another consumer's cursor.
- **Selection.** The [handoff](#preview) resolves the retained exact or folded
  key without a live presence witness. It rejects a stale exact reference
  rather than reinterpreting it as an aggregate selection.
- **Tracking.** A valid handoff preserves the selected meaning under the
  [Tracking rules](#tracking). If a fresh scan folds a selected exact ID,
  retire the queued exact seed. Its subtotal cannot represent all variants.
  Received history may stay grey until a complete usable all-ID scan supplies
  the replacement aggregate total.

## Native incremental reads

Ordinary containers, loader storage and handlers with stable indexes, and
supported Vault locals read their visible slots across ticks. An indexed
capability and stable cursor select this route, not certification for atomic
capture. Cursorless providers must finish in one bounded pass.

1. Prepare only bounded, validated source and layout metadata. Preparation
   calls no item getter, saves no full block entity and neither freezes the
   inventory nor looks for an eager snapshot plan.
2. For each admitted step, read the next bounded sequence of visible slots
   through the frozen face and member-local mapping. Empty slots count as visits.
3. Before each getter, acquire the required registry and provider metadata.
   Consume and detach the resident item and its independent authoritative
   `long` amount synchronously before the next provider metadata callback.
4. Accept that provisional result only after authority and topology postchecks
   pass. A revoked read yields neither a valid nor an empty observation.

This is a **mixed-time sweep**, not an atomic snapshot. Each slot contributes
the amount present when read. A slot already read keeps its earlier amount
while a later slot may supply a newer amount. The cursor establishes which
addresses can be visited and topology checks establish mapping continuity.
Neither proves unchanged contents or a stable source version.

For example, moving items from a slot already read to one still to be read
can count them twice. Completion does not rule out that movement. Quantity
consistency assumes stable placement across slots unless an adapter supplies
stronger evidence for movement or reordering.

Preview may show the paid prefix as updating. The selected Preview seed is
display history only. Tracking totals, absence-derived zero and completion
require a complete usable sweep. See [status presentation](#status-presentation)
for completion quality.

## Fluid variants and quantities

### Native identity and exact amount

Fluid identity combines the registry ID and the complete, bounded native
persistent encoding of the variant. It excludes the amount. The authoritative
amount is a non-negative signed `long` quantity `U`, where
`1 U = 1/81,000 bucket`.

| Loader | Persistent identity input | Amount in `U` |
| --- | --- | --- |
| Fabric Transfer | Explicit persistent component patch | Native amount directly |
| NeoForge | Explicit persistent component patch | Checked `mB × 81` |
| Forge 52.0.2 | Native variant NBT | Checked `mB × 81` from integer millibuckets |

The server looks up the native fluid in the loader's current registered fluids.
No registration means unavailable. This lookup uses neither native object
hash/equality nor a synthesized default key. It establishes only the fluid ID,
not trust in other registries or authority over variants, display, amounts or
item identity.

Explicit patches preserve persistent additions and removals instead of reading
an effective or default map. Exact identity respects native normalization, not
hidden runtime state outside the persistent form. Canonicalization and collision
checks use a guarded, owned copy, not a truncated tree or provider digest.

Check every conversion and sum. A failed getter, negative amount or overflow
in conversion or addition makes the quantity unusable, even at the end of a
scan. Never publish it as exact, saturate it, wrap it, substitute zero or
switch to All variants to represent it.

Grey All variants mode requires a trustworthy fluid ID and amount. Only use
it if the complete identity cannot be encoded safely. An unfamiliar registered
persistent type alone does not require a fold. Display refusal does not change
exactness. The [aggregate-fold rules](#identity-refusal-and-aggregate-folding)
apply within each fluid-ID group. Folds, retired references and replacement
totals stay in the fluid lane, even if an item has the same ID. Capacity or
resource refusal cannot establish a completed aggregate.

### Fluid display projection

The server sends a bounded display value separate from native identity:
`{"version":1,"id":"namespace:fluid","name":"literal name"}`.

| Field | Requirement |
| --- | --- |
| `version` | Required integer token exactly `1`. |
| `id` | Must match the containing entry's fluid registry ID. |
| `name` | Optional bounded, nonblank plain text without controls or formatting codes. JSON-like text stays literal and is never parsed as a component. |

Reject unknown or duplicate fields, wrong types, unsupported versions, malformed
Unicode, nested values and trailing input. The projection and optional name
have finite UTF-8 byte bounds and must fit the negotiated per-entry ceiling.
Unsupported native naming data may be omitted without affecting identity.

**Server label.** The server can read a native base description independently
of client-only sprite lookup. It detaches only a bounded plain-text leaf or a
translation leaf with no arguments and an optional bounded plain-text fallback.
It discards styling and events without traversing or flattening composite or
opaque components. Unsupported text or a failure of the optional native service
leaves the base name unavailable. Native callbacks and admission refusals follow
[shared accounting and external trust](shared_sources.md#cost-accounting).

The label carries a native translation key if available. For a literal or
unavailable description it carries the fluid registry ID. The server never
derives a block translation key from that ID. The base name is distinct from
the custom `name`.

**Client name.** Missing, malformed or mismatched display data or an unknown
local fluid permits only safe fallback text, without native naming or an icon.
For a matching valid projection and locally registered fluid, try in order:

1. The local native base description. Use a translation only if available
   locally or accompanied by a bounded literal fallback.
2. A locally available translation of the server label.
3. The literal registry ID.
4. The unknown-fluid name.

Never show an untranslated key as a name. Failure to obtain a native name
does not prevent a validated fluid from displaying an icon.

**Client icon.** Try the native still sprite first, even for an air legacy
block. Next try a usable particle sprite from a non-air legacy block, then
fall back to text alone. Use current resources without keeping sprites or
failed lookups across reloads.

The display cannot carry native component or NBT payloads, rich text, texture
instructions or variant tint. The client never substitutes an ItemStack or
bucket item for the icon. Icons need not distinguish variants. Name and texture
availability leave exact identity, amount, aggregate mode, revisions and
selection reference intact. [Names and chat](../rendering/names_chat.md#content-message-family)
defines how to combine custom and base names.

### Quantity presentation

The inventory list, Tracking HUD and content chat use the same fluid formatter.
Small amounts prefer integer `mB`: `81 U` is `1 mB`, and zero is `0 mB`.
A positive amount below `81 U` is shown as `<1 mB`, not rounded to zero.
For other amounts, units switch automatically between millibuckets and buckets
for readability. A conversion, rounding or abbreviation that loses information
is marked approximate. Display precision never replaces the authoritative
`long U` value or enters a selection, checksum or sum as a `double`.

Larger quantities retain at least six significant digits where available and
use locale-appropriate `K`/`M`/`B` or `万`/`亿`/`万亿` abbreviations. The Latin `B`
means billion and is disambiguated from the bucket unit. Descriptive names and
annotation text yield space before the quantity or its exact/approximate and
sub-millibucket indicators are truncated.

## Detached snapshot capture and schema

Only explicit, bounded inventory adapters may offer a detached snapshot instead
of live traversal. Detaching individual slots does not turn an indexed sweep
into a whole capture. An adapter must not discover inventory by saving a full
block entity and trimming it afterward. Without a usable snapshot route the
source keeps its permitted live capability and its own completion evidence.
See [shared sources](shared_sources.md#capture-results) for atomicity, version
evidence and later consumption, and [budgets](#budgets-queues-and-memory) for
slot charges and the fixed-work capture exception.

**Structure.** A detached block-entity snapshot keeps member positions and
identities, controller or layout relationships, segments and the frozen-face
slot mapping. Never flatten multiple members into a structureless tag or a
single total. Ordinary single blocks and vanilla double chests are supported
by default. Other multipart layouts require explicitly registered member
providers. Client presentation subjects cannot establish or widen the server's
structure or permissions. A layout descriptor supplies mapping evidence, not
proof of atomicity.

**Custom counts.** The NBT snapshot extension and custom `Counter` registration
are lazy and trust the caller. A counter runs when a consumer reads the data,
not at capture. It receives an isolated payload copy and retains member-local
slot mapping and authoritative `long` amounts. Registration or a field-path
descriptor alone neither authorizes full-save discovery nor certifies arbitrary
counter or decoder work or atomic item semantics. A specialized adapter must
supply its own bounded extraction and the evidence required by the shared contract.

**Supplied NBT.** Recognize a root `Items` list or an `Inventory.Items` list
whose wrapper may also carry `Size`. A 1.21.1 item entry contains ID, count
and components. Other fields and custom counts require an adapter port rather
than searching arbitrary nested NBT.

| Evidence | Interpretation |
| --- | --- |
| Ambiguous candidates | Never sum them. Record the ambiguity and fall back to the live route for unsupported snapshots. |
| Missing candidate | Not an empty result. Absence alone cannot establish a known omission. |
| Recognized, explicitly empty list | Valid explicit empty observation. |
| Recognized omission that proves an empty view, such as an explicitly empty frozen-face mapping | Valid known-empty observation, distinct from an empty list. |
| Recognized but malformed candidate | Read failure, never empty. |

**Capture failures.** If supported capture fails or exceeds a bound, report
unavailable or incomplete. Never mix partial data into an atomic snapshot.
Temporary memory pressure defers the offered capture without switching routes
or reporting completion or emptiness. Limit and failure handling uses fixed
work, the structure guard and finite shared memory. Low-frequency diagnostics
include the reason and source context.

## Budgets, queues and memory

### Quota scopes and size ceilings

Preview and Tracking account separately for periods, bytes, slots and quotas.
The server shares one source-scan allowance and charges wire bytes per recipient.
The server's per-client and global send-byte multipliers scale only their
respective wire-byte allowances. They do not affect the physical slot scan
budget or the client's display.

| Scope | What counts against it |
| --- | --- |
| Preview client | Logical consumption and variant discovery per period. |
| Tracking target | Logical slots (`TrackingSubject`) and distinct categories of variants selected by active Pings. Repeated selections share one category claim. Variant capacity does not renew each period. |
| Recipient and Tracking target | The `STREAM` allowance. |
| Client | Snapshot bytes across targets. |
| Marker and recipient | Each baseline. |
| Inventory runtime | Both `ITEM` and `FLUID` share global ledgers for physical addresses, provider work, processing, memory, queues and wire bytes. |

Resource kind distinguishes variant categories without doubling any client,
target or server quota. Slot and variant settings also cover fluid addresses
and variants. Even empty or throwing fluid visits cost work. Logical consumption
is not multiplied by recipients or waived by sharing physical reads.

For Tracking, the target is the marker's frozen logical key. Hits on different
members of one supported group share the target allowances above. This does
not prove equivalent views or relax the original target and physical root
checks at [selection](#preview). Rounds separated by policy or incompatible
source evidence spend the group allowance independently. Within one round,
consumers with the same Tracking subject pay only once for the same prefix.

**Display and frame ceilings.** Two finite server limits bound the serialized
display per item and the entire inventory S2C frame. The pair reserves room for
metadata. Both limits are independent of the five period send-byte multipliers,
queue bounds and pending memory. On load, a conflicting persisted pair is
repaired with frame priority. A conflicting pair after a remote merge is
rejected atomically. For persistence, repair, merge and the UI workflow, see
[server configuration](../../config/server.md#inventory-policy-object),
[changing server configuration](../../architecture/config/changing-server-config.md),
and the [configuration UI](../../UI/settings-screen.md#server-performance-category).
For the wire version and the offer's effective budget fields, see the
[network protocol](../network/protocol.md).

**Changing a ceiling** preserves marker identity, lifetime, audience and source
binding. It also preserves exact identity, selection meaning, counts and the
last completed Tracking totals. Even removing every display detail cannot
start or undo a fold.

1. When lowering a ceiling, fence obsolete publications first. Reproject the
   detached display only toward less detail along the [display ladder](#display-projection).
   Keep paid scan progress without recapturing the container or recomputing
   identity. Raising a ceiling allows more detail on a later fresh capture but
   cannot restore discarded components.
2. Give affected cuts fresh baseline and state fences while preserving compatible
   progress. Hand off the offer with the new effective pair before replacement
   data. If handoff fails, previous data stays fenced.
3. The client rejects a frame above its accepted cap before changing entry
   metadata, counts or revisions. It discards incompatible partial data without
   losing the marker's existing count state.

**Whole-entry delivery.** Project the display before queue admission. Rate,
queue and memory budgets still apply. Raising a ceiling neither guarantees
delivery nor accumulates credit. A refusal due to frame size, period, queue or
memory never permits a smaller display or an oversized send reservation. The
ceilings add no acknowledgement, byte fragmentation or compression scheme.

Preview measures the actual multipart index, part count and current status
width, not a provisional single-part size. If an indivisible entry cannot fit,
drop it whole and report incompleteness instead of leaving it permanently
pending. Other entries still obey their normal delivery budgets.

### Scan, validation and admission

The configurable shared scan allowance counts slots. Each quota subject pays
for its logical consumption even when compatible consumers share physical work.

| Route | What uses the slot allowance |
| --- | --- |
| Native incremental read | Charge live slot visits, including empty and throwing attempts, alongside admitted item processing. An eager full read charged only at later decode does not qualify. |
| Explicit adapter snapshot | Charge slots when parsing or decoding on consumption. Copying and freezing the whole capture instead use separate fixed work, the structure guard and finite shared memory. This exception never covers native live getters. |

**Validation.** Before resolving the source, admit one allowance from the caller.
It covers nested discovery, validity, provider, member, mapping and read checks
without resetting per helper or item. Production `ITEM` discovery admits each
stage before its callbacks, in order:

1. The paid root probe.
2. The actual container or provider lookup route.
3. Work to finish the layout actually returned.

Legacy entry points without stages reserve the complete profile up front.
Release unused admission after denial, deferral or exception, but keep attempted
work charged. A stage refusal or budget defer neither changes authority nor
produces an empty result.

**First sample and recovery.** A synchronous probe can construct the source
once and pass it and its resolution allowance to that consumer's preparation
or step in the same iteration. This shortcut cannot cross consumers, requests,
ticks, inputs or display ceilings. A successful probe cannot authorize later
preparation, reads or publication. Pool admission, alias binding, retirement on
recovery and the timing of terminal Preview refresh, Tracking refresh and
invalidation still follow their own rules.

- If not transferred, close the candidate and its resolution envelope. A failed
  close retires only its own binding and alias, not another owner, face or peer.
- If transferred, the round or binding proof retains the metadata until its
  owner closes, without a second charge for resolution.

**Fluid ports and item processing.** Admit fluid operations in stages under
[shared accounting](shared_sources.md#cost-accounting), not at one worst-case
provider cost per operation. Both the physical address allowance and the source
work left in the caller's grant limit page size. Refusal preserves the paid
cursor. Neither a second runtime nor resetting an inner allowance can bypass it.

The same accounting rules require admission before copying, encoding and
hashing for Ping's item processing and audited calls. For external trust, see
[component codecs](#component-classification-and-encoding-trust) and
[live providers](#provider-layer-and-safety).

Unlimited scan mode removes only the configurable slot cap. Finite internal
work and memory guards and both logical quotas still apply. This explicit mode
uses no sentinel, integer overflow, unbounded array or unbounded loop.

### Retained memory and creation state

Preview and Tracking share one server-wide pending memory limit. It can be
finite or explicitly unlimited, with a finite internal guard in unlimited mode.
Each finite derived queue also enforces its own bound. Count caps have separate
finite guards, including an independent server-wide Tracking slot guard. Even
unlimited byte budgets retain finite structure and memory guards.

Memory charges differ from wire bytes. Dirty state, unsent values, snapshots
and recipient progress count even before encoding. Charge memory once for shared
data but bytes for each send. The source cache, client assembly and unknown
streams each have independent finite bounds.

- **Tracking seed.** Charge the selected value, bounded identity and display
  independently of Preview. Publication, repair, recipient indexes and client
  history obey memory, queue and byte bounds. Copying one value does not pin
  the Preview round or bring its unselected catalogue into Tracking.
- **Creation snapshot.** Charge retention separately and admit bounded
  validation, encoding workspace, recipient fan-out and staging. The snapshot
  enters neither the Preview send queue nor the Tracking baseline. Recipients
  need not receive the initial in the same tick. Insufficient capacity may
  reject creation or leave bounded retries, not an authorization denial.

### Source capacity, catalogue growth and registration

Total address capacity limits the size of the source view, not work per tick
or request. Raising it does not raise the per-tick physical allowance, one-shot
capture bound, either logical quota or any memory limit. A healthy scan can
span as many ticks or periods as progress and the memory, queue and wire
budgets permit, without a total-duration cutoff.

Source, backend and publisher structures pay a finite base plus bounded growth
as needed, not the maximum possible key count up front. To replace storage:

1. Keep the old storage charged. Reserve the entire new storage and the full
   cost of copying from old to new.
2. Release the old charge only at ordinary replacement or retirement.

Retired references, fold markers, journal capacity and consumer progress all
count. Failed or refused growth, attempted copies and retirement keep attempted
work charged and do not refund an existing charge.

A Tracking recipient's publisher registration charges its own bounded base plus
the selected key and the bounded exact-to-aggregate overlap, then grows only for
keys actually admitted. It does not reserve every key a Preview could produce,
another consumer's lifetime keys or a whole-map maximum up front.

If the runtime reserves work for a due Preview or protects input, it uses the
same physical-work, work and memory ledgers as the protected operation. This
adds no free allowance and never puts a `SELECT` behind publication.

These capacities use existing settings, modes and defaults. Finite-only fields
keep their guards. An explicit unlimited mode removes only that setting's
configurable cap, not finite internal work and memory guards or either logical
quota. See [server configuration](../../config/server.md#inventory-policy-object)
for the settings. Implementation values, bounds, defaults and field-specific
guards stay in code.

### Source metadata and validation accounting

Frozen views, member layouts and slot mappings cost memory separately from
fixed round state. During discovery, keep each construction workspace reserved
until the actual finishing workspace becomes the source's retained metadata
charge. The round or owner of the binding proof then pins the source until
close, with no gap in the reservation.

The handle pays for a bounded directory of page costs. These profiles describe
metadata work, not contents or permission results. Queries for retained cost
or a lazy reprojection summary use cached metadata without world or provider
callbacks. Reacquired access wrappers stay in the operation's validation
workspace. A provider that explicitly validates in place keeps its admitted
layout, member references and registry keys within the handle's charge, never
in a global source cache.

Initial discovery reserves conservatively even if the provider declines optional
scope scratch space. A refused operation calls no guarded code and advances no
cursor. The cost depends on the operation:

| Operation | What admission covers |
| --- | --- |
| Native resident read | Current local classification, the actual source checks, resident checks before and after the read, and checks on held members. |
| Explicit whole capture | Includes an audit of capture support across all members. A native resident read does not pay for this unrelated audit. |
| Coordinated Vault read | Per attempted slot, five full common validation allowances (four successful checks and one possible failure reclassification), plus one local resident operation allowance. |
| Coordinated NeoForge fluid read | Full common and provider validation and operation-local resident state, all under the same caller grant. |

Neither coordinated route caches successful validation, probe results or
contents. Before callbacks, also admit the synchronous operation state, root
budget and refusal bookkeeping that overlap validation. Attempted work and
allocation accumulate across slots. Workspace follows peak overlap. The runtime
pays separately for checks at page entry, page exit and association.

See [provider safety](#provider-layer-and-safety) for ordinary fluid ordering,
[Create Vault](../../integrations/create.md#vault-inventory-provider) and
[Create fluid tank](../../integrations/create.md#fluid-tank-inventory-provider)
for Create checks and ordering, and [shared sources](shared_sources.md#source-access)
for generic audited operations. Generic certified chests, legacy reads and
external reads keep their own paths.

### Scratch, journals and retained capacity

**Per item root.** Allocate descriptors for copying effects and scratch space
for planning encoding only as each group is needed. Descriptor ranges keep
append order across identity, display and nested planning. Effects do not
survive across roots. Writers for canonical identity and fresh displays start
small and grow within hard logical caps under the
[shared pre-allocation rule](shared_sources.md#cost-accounting). Resetting the
display ladder keeps storage but clears length, byte and surrogate state.
Reprojecting retained input uses a separate allowance and fixed storage without
running a resident codec again or restoring discarded details.

Adaptive storage still requires complete canonical encoding and comparison on
digest collisions. It neither caches resident stacks nor changes explicit-patch
identity. Near a processing threshold, cumulative growth costs can affect
whether pathological inputs fit. Phase budgets are not relaxed to force success.

**Per native incremental round.** One compact, chunked journal records an
authoritative `long` amount and definition index or an observed empty marker
for each visited slot. It retains no resident item roots. The round's shared
catalogue holds each unique canonical identity and display payload once, even
across repeated slots. Typed inventory steps need no intermediate encoded page.
Charge the unique payloads, definitions, allocated chunk capacity and each
consumer's progress and publication state.

Each definition in this catalogue retains one validated immutable observation.
Journal replay can copy its count without traversing or UTF-8-encoding the
display again. This shortcut applies only to count copies. A tighter display
limit requires separate admission to validate a replacement definition before
replay. New observations still pass normal bounds and identity-mode checks.

**Per backend tick.** Process Tracking consumers before Preview consumers.
Each population rotates its own processing order. Equal physical keys alone do
not grant a new request an observation: certified active admission follows the
[pool rules](#certified-tracking-observation-pools), while other routes retain
[generic attachment eligibility](shared_sources.md#observation-eligibility-and-sharing).

Slot capacity is independent of the finite limits on variants and payloads in
the catalogue.
An inventory filled with repeated items may fit where the same number of
distinct variants would not. Exhaustion means explicit incompleteness, never
a completed total or absence-derived zero.

### Wire, queue and delivery accounting

Global wire accounting smooths excess sends. For base allowance `B` and actual
sends `s_i` in a period, excess is `e_i = max(0, s_i - B)`. Unused base
allowance does not carry over. In a rolling window of `n` periods:

| Measure | Upper bound |
| --- | --- |
| Excess | `sum(e_i) <= n * B` |
| Single-period peak | `(n + 1) * B` |
| Window total | `2 * n * B` |
| Average per period | `2 * B` |

Preview and Tracking have separate finite send queues sized from their global
byte allowances. Both require shared pending memory. A fixed internal reserve
plus a ratio covers status and control traffic. Control bytes have priority
and count against the total.

Snapshots must fit both a per-fragment cap and a per-client total for the
whole period across all targets. A new fragment or target does not reset the
total. The fragment cap adds no free allowance. The byte budget applies even
to a new Ping's initial push, which skips only the resynchronization cooldown.

Monitor budget delays once per respective Preview or Tracking period, not per
request, tick or fragment. Count attempted shared physical or decode slots
once and logical consumption per client or target, not per recipient. Derive
remaining slots from the observation's coverage and consumed cursor, including
empty slots. Without known coverage the remainder is unknown. Publication
reports actual entries, frames or measured bytes, not inferred slots. See
[shared sources](shared_sources.md#budget-delay-monitoring) for events,
warnings, continuous delays and notices.

## Provider layer and safety

Reads and recovery probes must not generate loot, force-load chunks or modify
the world. If the provider cannot meet those conditions, the source is
unavailable. A denied or throwing getter never means empty.

| Resource | Supported routes |
| --- | --- |
| Items | Vanilla container and worldly-container contracts, Fabric Transfer item and inventory storage, Forge and NeoForge item handlers. |
| Create Vault items | A separate NeoForge-only member provider for the tested structure. It preserves member segments, variant identity and a canonical controller alias instead of grouping by registry ID. |
| Fluids | Fabric Transfer `FluidStorage` or the Forge/NeoForge `IFluidHandler` capability through a common read-only boundary. |

[Create integration](../../integrations/create.md#vault-inventory-provider)
defines Vault versions, loaded members, controller aliases and layouts.

### Fluid reads and provider continuity

Every fluid lookup, read through a held handler and publication applies the
[target-level checks](#fluid-provider-trust-and-validation-exceptions).
Discover routes from metadata alone, without a full block-entity save, content
getter, eager snapshot or mutation transaction. Indexed routes traverse native
tank or view addresses incrementally within bounds. Cursorless routes have one
bounded pass with no cross-tick continuation. Movement between addresses has
the same [mixed-time limits](#native-incremental-reads) as movement between slots.

Each visited address requires full validation before and after the read.
Freeze borrowed native data synchronously before another metadata callback.
The result stays provisional until source and provider postchecks pass. A
non-empty indexed pass adds no outer pair of checks. A zero-tank or zero-limit
pass performs one explicit current check. Keep provider checks for route,
capability, count, capacity and held state. Merge only adjacent equivalent world
checks with no intervening callback.

**NeoForge coordination.** Only production-guarded ordinary NeoForge fluid
capability access qualifies for an audited single-use
[coordinated read](shared_sources.md#source-access). The shared contract defines
the common prechecks, postchecks, state binding, synchronous freeze and
provisional result. After the common precheck, the guarded wrapper can still
run a final authority callback that revokes a sibling. Immediately before the
native getter, admit and perform the full current provider check. Omit only
the duplicate post-getter check from standalone consumption.

Standalone `valid` and `consume` keep their own checks on all routes. Unknown,
decorated, raw or custom access, external or Sable bindings and Fabric or Forge
routes do not qualify for coordination. An ordinary capability read in a world
with Sable membership still checks current membership. This check alone does
not disqualify it.

**What a provider can detect.** Historical identity evidence does not retain
an old handler for reading contents. With an opaque provider, Ping can detect
only changes visible through public native identities, route, address count
and capacity metadata. Equal counts or capacities cannot prove unchanged
addressing. Even a matching weak witness cannot reveal a hidden remapping
under the same identity and capacity. Generic
compatibility is available with that limitation, not as certified pooling or
atomic capture. Report the limitation accurately at INFO once per provider
class per server lifetime. [Diagnostics and logging](../logging.md) defines
notice content and failure isolation.

Fabric may reacquire a new public wrapper for the same stable native underlying
storage when bounded validation establishes that continuity. Reads use the
current wrapper, not a retained old view, and this grants no new face, provider
scope or source-read authority. A merge, detachment or changed underlying
mapping invalidates the old observation. [Create](../../integrations/create.md#fluid-tank-inventory-provider)
defines the specialized tank checks and which controller owns the quantity.

### Adapter and resident access

Audited adapters preserve the selected face, ordered member and segment-local
slot layout, and the provider's authoritative long amount independently of an
item exemplar's stack count. Certification follows the concrete read graph and
its helpers and delegates. Compatible inherited or composed implementations may
qualify. An interface or namespace alone neither certifies nor excludes a
provider. A wrapper never widens the underlying member or face scope.

Default resident-access service discovery is lazy and fixed once per defining
class loader. The first request uses ServiceLoader's thread-context class loader
and first-provider order, with the Mixin port only when no provider is present.
Later context-loader changes do not hot-reload it. Discovery failures remain
visible rather than selecting an empty fallback, and failed holder initialization
is not retried. This process-local port retains no mutable world data, and explicit
injected ports remain independent.

Supply optional resident-scope evidence lazily, after checking the source's
members and owner. Frozen membership, audited classification and member-local
addresses describe the admitted layout. They cannot authorize access.

- At mutable callbacks, the caller explicitly rechecks current authority before
  and after the callback. Each check covers the source and every admitted member
  and may itself invoke provider or lock callbacks. Membership and mapping still
  run their nested checks. Lookup alone cannot admit an unknown member, wrapper
  or delegate.
- For compatibility, invoke the supplier once and use the scope overload so
  legacy overrides still apply. Guarded access checks current authority around
  delegation and guards the returned access. `ITEM` still checks all members
  up front and current authority on each read.
- A provider that performs complete resident validation may decline the factory.
  It cannot keep the factory or postpone source authority checks. See
  [Create](../../integrations/create.md#vault-inventory-provider) for its use.

Live access to unverified mod providers explicitly trusts their getter and
lookup internals. [Shared accounting](shared_sources.md#cost-accounting) covers
admitted calls, guarded handling of returned data and uncertified internals.
Known bridge conversions do not qualify for the external callback exemption.
Live compatibility cannot turn eventual evidence into an atomic snapshot.

### Face and member checks

Every ordinary-block Preview, Tracking or recovery read uses one of the six
block directions frozen by [press-time capture](../picking/capture.md#ordinary-and-asynchronous-capture).
A missing face makes the source unavailable. Never substitute an unsided read
or infer a face from the reader's current look. The face supplies read context
only, not target identity, the canonical target key or marker identity.

Prefer the safe vanilla route for items:

| Route or condition | Read rule |
| --- | --- |
| Vanilla container | Slots are face-invariant. |
| Worldly container | Use exactly the frozen face's slot mapping. A missing mapping is unavailable. An explicitly empty mapping proves a complete empty view of that face. |
| Vanilla lock, loot table or other safety denial | Report unavailable. Never fall through to a loader capability. |
| Unsupported vanilla route | Try loader item storage only on the same face. Missing or denied access is unavailable, not empty. Do not retry with a null, unsided or different face. |

A provider-confirmed external candidate also requires its frozen local face,
never an unsided or look-inferred direction. Resolve its binding afresh for
every operation. Never retain it across ticks or authorize a read with a stale
or cross-tick binding. Movement and topology changes follow the
[recovery contract](#source-identity-invalidation-and-recovery).

- For `ITEM`, use the loader capability only on that same frozen local face.
  Recheck current item membership. A revoked member or handler is unavailable.
- For `FLUID`, the provider must affirm that its internal storage unit is in
  scope. Apply the [root and target checks](#fluid-provider-trust-and-validation-exceptions).

**Double chests.** Read the pair, never a half alone. Before reading either
half, require both to be loaded, of the same container type, reciprocally
paired and allowed by the owner's loot-table and lock checks. A missing,
mismatched, non-reciprocal or denied half makes the source unavailable. Read
each half's permitted slots under the same frozen face as one view. A pairing
or mapping change [invalidates the view](#source-identity-invalidation-and-recovery)
instead of completing a mixed layout.

For every registered `ITEM` member source, check **all** members before reading
any member's contents. One failing member makes the source unavailable, not
partially empty. Initial and final certified checks, catalogue creation and
reads must verify that members, including a cross-chunk chest partner, are
loaded before querying state. Never inspect or force-load an unloaded chunk.

Shared reads use reference counts. A departing consumer must not block peers.
Shared values are detached and immutable. Keep world and provider objects on
the server thread inside the local handle. An unknown block entity's "empty"
is not evidence. Only reliable identity plus a fresh local observation can
serve as a temporary hint.

### Fluid provider trust and validation exceptions

Ping treats a `FLUID` source as one access unit under its provider. Trust starts
only after a positive root check:

| Root | Required membership |
| --- | --- |
| Ordinary Minecraft block | `OUTSIDE` any external/Sable provider scope. |
| External block | `INSIDE` the matching provider scope. |
| Either with `UNKNOWN` membership | Reject the source. |

Ping checks that the target context and expected registry match, the source
is loaded and readable on the server thread, and the frozen face applies.
The owner's current read conditions must hold and the provider's current route
must accept the operation. Provider requirements such as a controller or mode
determine whether the source applies, not who may receive content.

The provider owns the internal layout, storage relationships and handler view.
The root need not prove every member address, and Ping does not authorize each
physical member independently. Reads still require source validity, read-only
access, the frozen face, variant identity, checked arithmetic and finite budgets.
`ITEM` still requires all-member validation for certified double chests and
[Vaults](../../integrations/create.md#vault-inventory-provider).

The hardcoded set of targets requiring specialized validation is empty. A
future built-in or external plugin could supply a custom provider, but its API,
matching, registration priority and fallback are undecided.
[D0019](../../decisions/D0019-provider-trust-and-frozen-recipient-authorization.md)
explains the priority given to low overhead and the trade-off between timeliness
and correctness.

## Status presentation

The list and HUD present status separately from the data. Updating, unknown,
uncertain, incomplete, unavailable, invalid, All variants and expired have
distinct meanings. The English names describe semantics. Resource keys supply
the localized labels.

| Evidence | How to present it |
| --- | --- |
| Complete, readable native sweep of stable slots with all known coverage traversed | `READY` under the mixed-time rules. `CaptureResult` remains `EVENTUAL`. The separate `inventorySweepEvidence.STABLE_SLOT_SWEEP` justifies acceptance. |
| Complete `VERIFIED` observation, including an explicit atomic adapter snapshot | `READY`. |
| Generic `EVENTUAL` with no inventory sweep evidence (`NONE`) | Grey `UNCERTAIN`, even for a complete empty view or an observed zero. |
| Unknown consistency | Do not promote to ready. Unknown or missing data without a complete observation is a separate condition and never implies zero. |
| Cursorless enumeration exceeds its admitted hard budget | Explicitly incomplete in Preview and on the HUD. A small container without a cursor can still finish within budget. |

Sweep evidence belongs to the observation. It follows retained replay, repair
and display reprojection, not the source key or a replacement observation.
Partial or short coverage cannot establish readiness. These distinctions use
existing wire statuses without a new protocol field or configuration migration.

**What stays visible.** A ready scan can still show `COMPONENT_TOO_LONG`.
All variants qualifies the identity and must not hide updating, incomplete or
invalid. Bounded HUD text reserves room for these indicators. For items, keep
the full decimal count as one localized field. Shorten names or annotation
text without dropping digits. Fluids use [quantity presentation](#quantity-presentation)
instead. Localization can put the quantity or resource on either side.

The [bootstrap policy](#selected-preview-bootstrap) governs initial display
and grey history after failure. The [one-shot receipt](../rendering/names_chat.md#content-receipt-lifecycle)
and its uncertainty notation use the atomic creation snapshot, not a provisional
Tracking quantity.

**When the list is loading.** An open list needs a present `updating` request
to keep loading. If the request never opened, has closed or was purged, it
is absent, not an empty updating Preview. See [returning from inventory](../picking/wheel.md#returning-from-inventory)
for automatic navigation when the inventory path becomes unavailable.

## Limit and failure diagnostics

Inventory uses one stable set of reason codes for limits, deferrals, truncation,
unsupported lanes and quality loss. A reason has an explicit positive wire ID
and localized text. It is neither provider text nor an exception class. The
operation determines the impact: the same reason can prevent a Ping or cost
only a detail.

| Observed impact | Minimum profile |
| --- | --- |
| Whole Ping unavailable | `NORMAL`, with domain severity `WARN` |
| Performance or quality degrades | `DEEP`, including a client limit that leaves the Ping available with incomplete local data |
| Only detail lost | `DEBUG` |

Backend severity is independent of the minimum profile and reason. One event
produces one report with a short fixed summary, even if detail generation
fails. `DEEP` adds only short details on stage and lane handling. `DEBUG` also
associates the numeric request, commit, requested, used and limit values.

**Which site reports?** Each failure has one fixed owning site and reason.
Do not relabel it as a capacity failure at another call site. Each combination
of site, operation and reason has a separate fixed frequency channel.

- Wire and provider capacity reports require an actual positive size or count
  **above** a known maximum. Use the typed reason for that finite bound at
  its fixed site. Retain the actual required value alongside the limit. When
  only the decoder sees the excess, it reports each occurrence once at `DEBUG`
  instead of waiting for a forwarding layer.
- Provider caps use independent fixed sites and the provider's actual required
  value and limit. Degradation of a quality route uses `DEEP`. Absence, a
  negative value or an invalid schema is not a capacity event.
- Malformed or internally conflicting fragments use their own invalid-input
  site and channel, even if the details mention a bound. Ordinary malformed,
  truncated or unknown-enum packets stay on the corrupt-packet channel without
  promotion to `NORMAL` or a payload dump.
- Success, including reaching a legal maximum exactly, produces no failure,
  limit or rejection report. Lossless cache or replay eviction is not rejection.

**When to report.** `NORMAL` and `DEEP` use interval limits. At effective
`DEBUG`, report every occurrence that actually triggers limit handling. Mark
the interval bypass without consuming an interval admission or incrementing
the suppressed count. Other reports still observe the interval at `DEBUG`.
Never bypass a domain gate. Diagnostics do not change authority, admission,
fallback, retry, publication or backend severity. See
[diagnostics and logging](../logging.md) for profiles, channel admission,
bypass marking, disclosure and output isolation.

## Performance monitoring

The inventory monitor distinguishes work attributed to Preview or Tracking
from work shared across the server. These are **collection lanes**, not the
`ITEM` and `FLUID` resource lanes. The server decides what to collect. Clients
choose which available readings to display.

- For collection switches, see [server configuration](../../config/server.md#persisted-fields).
  For numeric access and wire messages, see [server configuration authority](../authority/server-config.md#remote-performance-telemetry)
  and the [network protocol](../network/protocol.md).
- For HUD preferences and selector keys, see [client configuration](../../config/client.md#performance-monitor),
  [metric selector grammar](../../config/client.md#metric-selector-identifiers)
  and [settings controls](../../UI/settings-screen.md#performance-monitor-controls).
  [HUD presentation](#hud-projection-and-presentation) explains how to read the rows.
- [D0020](../../decisions/D0020-monitor-collection-boundary.md) explains the
  separation between collection and viewing. [Inventory verification](../../testing/verification/inventory.md#performance-monitoring-tests)
  lists monitor tests.

### Collection lanes and sampling lifetime

Either server lane can collect bounded values independently, even without a
viewer or subscriber. Subscription, HUD state and metric selection affect only
transmission and display. They cannot gate or reset collection. With both lanes
off the server produces no new numeric sample. With either enabled it samples
shared values once for the whole server.

Each endpoint owns an accumulator on its own thread. Local and server
accumulators share no clock, sample or aggregate. The server keeps a bounded
rolling window and produces at most one immutable sample per period. Transfers
carry only the latest sample, without per-subscriber sampling, history or
fan-out. Reading that sample neither advances the window nor triggers sampling.

| Event | What resets |
| --- | --- |
| Server lifecycle reset | Advance server and collection generations. Clear pending events, the rolling window and the latest sample. |
| Actual change to the mask of enabled lanes | Advance the collection generation. Clear pending events, the rolling window and the latest sample. |
| Client disconnect, server replacement or permission-generation change | Clear the client's mirrored server readings. |

Control status is separate from numbers. See the [settings screen](../../UI/settings-screen.md#performance-monitor-controls)
for the control summary, [server configuration authority](../authority/server-config.md#remote-performance-telemetry)
for availability and access, and [HUD presentation](#hud-projection-and-presentation)
for source states.

### Elapsed phases and attribution

Timings are monotonic durations on the endpoint doing the work, not absolute
timestamps. Each reading carries total, count and maximum. The mean is derived.

| Scope | Phases and boundaries |
| --- | --- |
| Server, top level | Ingress measures packet handling. Tick work measures the inventory backend tick. Neither measures the entire Minecraft tick or MSPT. |
| Server, detail | Capture, read, detached encode, measure and publish cover capture, source reads, detached encoding, frame measurement and publisher work respectively. These are inclusive details, not extra summary totals. |
| Local | Apply, prepare and draw use the client clock. Never add them to server durations. |

**Nesting.** Repeated synchronous calls in the same lane and phase count once
over the union of their intervals. A parent includes finer phases in the same
lane, so do not add parent and child. Ingress and tick work each keep their own
union. A synchronous callback can nest one inside the other, so they too can
overlap. If nesting exceeds capacity, discard in-flight intervals and mark the
affected readings unavailable. The next top-level interval starts clean. A
saturated total remains a lower bound.

**Attribution.** When work synchronously enters another lane, exclude its
interval from the caller's phase and boundary timings. Charge the executing
lane if enabled. A disabled lane records nothing and does not transfer its time
to an enabled peer. Charge cleanup to the known owner even when a neutral
session refresh triggers it. Work without a known owner belongs to neither
lane. These timings therefore measure attributed inventory work, not all backend
CPU time.

For example, measuring and publishing `SELECTED` or `REJECT` belongs to Tracking.
If the Preview request's wire ledger pays the bytes and budget charge, those
counters stay with Preview even though Tracking gets the timing.

### Work, queue and memory readings

Logical slots count against the lane's client or target quota for the period,
not once per recipient. Charge each shared operation once for physical slots
or decode work, capture reads, probes, provider work, processing and publication.
[Shared sources](shared_sources.md#cost-accounting) and [inventory budgets](#budgets-queues-and-memory)
define these charges. Keep logical, physical, processing, byte and memory units
separate. Never weight, convert or add them into a single utilization figure.

**Read attempts.** The shared counter records the slot or retained-decode units
that the source pipeline charges for native, legacy and certified pooled reads.
It also counts `SELECT` witness reads when charged. This accounting rule does
not require a presence check at [handoff](#from-preview-to-tracking).

- Count failed attempts, typed failures after a validated prefix and conservative
  grants for opaque sources. The counter does not measure returned slots, READ
  intervals, successful journal entries or the exact number of live getters.
- Replay of a paid journal incurs logical consumption only, not another
  physical slot charge or read attempt. Whole captures use `capture_reads`.
  Validation, probes and provider work are not attempts. Deferral cannot
  advance completion.
- Count shared attempts once across the server, regardless of which lane is
  enabled, not once per consumer, recipient or lane. This rolling event total
  differs from the current period's `physical_slots` budget. Re-enabling
  collection does not backfill events, although a gauge can include existing
  backlog when it establishes its baseline.

**Budgets.** Read limit, used, reserved, remaining and admissible remaining
directly from the authoritative ledger before the period resets. Do not sum
them over the rolling window. Another guard can reduce admissible remaining
below remaining, so never derive it as limit minus used. An unobserved budget
stays unavailable.

**Queues.** Each lane reports totals across its regular recipient contexts,
not values per recipient or request.

| Reading | What it counts |
| --- | --- |
| `pending_entries` | Absolute entries still awaiting batch admission after merging by key within each context. This counts entries, not requests, contexts, recipients or bytes. |
| `admitted_frames` | Unsent parts of immutable admitted cuts. For each cut subtract the part position advanced by the publisher from the part count. Exclude the successfully sent prefix. |
| Logical queue cost | Accounted queue ownership. The whole cut can stay charged until the last part completes. This is not unacknowledged bytes or a count of requests or channels. |

These readings are independent. Pending entries and admitted frames can both
be nonzero. Staging the atomic `CREATED` receipt contributes only its logical
queue cost. Neither that staging nor standalone controls enter the two regular
counts. An observed empty queue reads zero. An unobserved queue or channel is
unavailable.

**Shared memory.** Report retained and reserved ownership once, with the cap
and remaining capacity. This is not JVM heap, allocation rate, GC state or
transport bytes. Lowering the cap while ownership persists can make remaining
negative. Admissible remaining is then zero. Keep the local client buffer
estimate in its own scope and unit, outside shared accounting.

### Sync and transport measurement

Counters total events over the rolling window. They are not gauges or estimates
of backlog. Accepting the same control or data again is not a new publication.

**Installation and completion.** `publications_installed` counts each new
publication successfully installed in a regular recipient context. Count it
there once, even for a bootstrap or a new revision with no quantity change.
Do not count publisher scans, received messages, deferrals or acceptance of
duplicates, old revisions or `INVALID`.

`cuts_completed` counts a multipart cut once, when its last admitted part
succeeds. A Tracking completion summary for the same cut adds nothing. For an
empty or quantity-unchanged cut, count one successful completion control if
it advances a newly installed publication. An initial fence, heartbeat,
failure, cancellation, withdrawal or rebase does not complete a cut. A thrown
send and retry count only when the cut actually completes.

**Frames and bytes.** Count only regular inventory-v2 Preview frames and
Tracking snapshot and stream frames and their bytes. The independent atomic
`CREATED` receipt is outside those counters. Its shared work and memory remain
visible in their ledgers without another creation charge.

Local frame counters measure reception separately from application:

- Count each legally decoded frame entering domain handling, even if later
  rejected, held or recognized as a duplicate. Internal buffer replay does
  not count as another reception.
- Count success only when state is actually applied. Count domain rejection
  separately. A held or unchanged result is neither success nor rejection.

**Transport handoff.** Budgeted bytes reflect the wire charge. Handoff bytes
measure the encoded body at the loader's irreversible transport boundary,
not client receipt or compressed physical traffic. Reuse the body measurement
without another encode.

| Observation | Sent bytes |
| --- | --- |
| `HANDED_OFF` | Count known body bytes as a lower bound. |
| `NOT_HANDED_OFF` | Count no sent bytes. |
| `UNOBSERVED` or thrown send | Keep candidate bytes explicit and unclassified. Do not count them as sent. |

For every outcome, the sender advances exactly as it would without monitoring.
Exceptions still propagate to ordinary retry handling. The monitor
neither retries nor falls back, and cannot turn an unobserved outcome into a
successful handoff.

### Availability, summaries and non-interference

An absent metric is unavailable, not zero. A disabled or unrequested lane is
also unavailable. Disablement is a control state. A warm-up sample with zero
elapsed time has no rates. A saturated counter or timing total gives a lower
bound, so the affected rate or mean is unavailable.

Never divide, copy or attribute shared readings to either lane. Omit a local
row without a server-side counterpart rather than inventing a zero, including
for a server budget the client does not own.

The five default summaries select from a closed set of raw readings. They do
not measure anything new.

| Summary | Readings |
| --- | --- |
| Processing | Server ingress and tick work, local apply, prepare and draw. |
| Requests and queue | Request, admission, local acceptance, rejection and repair outcomes, and queue, buffer or state readings. |
| Budget | Independent logical, wire and shared work readings, each in its own unit. |
| Memory | Unique shared accounting and the separate local buffer estimate. |
| Sync rate | Publication, frame, handoff and byte counters over the actual sample interval. |

Timing peaks and detailed raw readings are opt-in. Selecting a summary and an
included detail never duplicates a raw field.

With both server lanes off, the monitor performs an O(1) check without reading
a clock, allocating, traversing inventory or encoding. When enabled it reads
existing scalar ledger and gauge values. It establishes gauge baselines during
existing complete loops without another content traversal, encode or business
budget charge. A gauge without a valid observation stays unavailable. The HUD
only draws cached local and mirrored data. It never samples, accesses a source,
encodes or performs network IO.

No observer clock, callback or allocation is inserted between final business
authorization and transport handoff. Monitoring does not change source getters,
budget decisions and settlements, cursor or watermark advancement, route
selection, retry behavior or permissions, and it adds no second inventory
runtime. See [HUD projection and presentation](#hud-projection-and-presentation)
for display rules.

### HUD projection and presentation

The HUD groups selected local readings and the accepted server mirror into
compact rows. The sections above define what the readings mean and when they
are available. See [client configuration](../../config/client.md#performance-monitor)
for selection and preferences, [server configuration authority](../authority/server-config.md#remote-performance-telemetry)
for access to numbers and [network protocol](../network/protocol.md) for wire
acceptance.

#### Scope groups and compact labels

The HUD uses five logical groups in this fixed order:

1. `Server - Inv Prev`
2. `Server - Inv Track`
3. `Server - Inv Shared`
4. `Client - Inv Prev`
5. `Client - Inv Track`

These are the compact English display labels, using title case and ` - ` as the
only separator between source and lane. All eight bundled locales provide the
equivalent compact label rather than the full selector name. These labels are
HUD presentation vocabulary only: the projection does not rename, abbreviate or
replace configuration selectors, identifiers or defaults.

Only the source/lane prefix is a title. Draw it in exactly `#01F7F7`. Use
ordinary HUD text color for labels and values. Only `OFF` uses the red error
style. State tokens never use the title color.

`LOCAL` readings go only in Client groups. Server Preview and Tracking readings
go in their matching Server group. Server-wide `SHARED` readings go only in
`Server - Inv Shared`, never in a lane or Client group. Do not add, average
or present values from different sources or endpoint clocks as one total.

Each scope has one logical row. Within it, arrange selected summary and detail
fields in this fixed order:

| Category | Visual segments |
| --- | --- |
| Time | One per phase, including its selected maximum and raw detail. |
| Requests/queue | One for all non-sync requests, queues, work counters, state and buffer counts, including gauges and read attempts. |
| Budgets | One per independent budget. |
| Memory | One for all memory readings. |
| Sync | One for all sync readings. |

Metric identity and category order determine each field's segment, not value
width, availability or a previous frame. Missing values keep their positions.
Changing the selection establishes a new [layout identity](#layout-identity-and-reserved-height).

Write the scope label once at the start of the first visual line. Do not indent
continuations, add headings or rows for details, or repeat a summary category
per field. See [layout and render layer](#layout-and-render-layer) for line
breaks, wrapping, alignment and clipping.

Within a group, each field label is reduced to the shortest text that still
distinguishes it from the other displayed fields. Localize labels but keep
English unit abbreviations. HUD punctuation is ASCII half-width:
`-`, `:`, `;`, `/`, `&`, `(`, `)`, `<`, `>=`, `%` and `.` as the decimal mark.
Chinese display text may remain Chinese where localized. A value is attached
directly to its unit and a ratio has no space before `%`. Use `; ` between
fields with one space and `/` within a pair or triplet without spaces.

#### Summary, detail and timing values

A summary uses existing raw selectors without forcing detailed fields to appear.
Selecting a detail does not enable its peak. Hiding a duplicate in the row
changes neither the cached reading nor the client's selection.

| Timing selection | Display within the phase's field |
| --- | --- |
| Main value | `total/count`, the mean of recorded intervals in the actual sample. A zero count leaves the mean unavailable. |
| Peak | Maximum recorded interval, immediately beside the main value. If only the peak is selected, show it alone. |
| Raw detail | May include compact total and count. Never add them to the mean, a parent phase or another source's clock. |

Use `ms` below `1000ms` and `s` at or above `1000ms`. Count intervals, not
ticks. Parent and child timings are inclusive, not additive. The server tick-work
field averages just the measured intervals. The sample's first and last ticks
do not establish full tick coverage. Keep timings phase by phase without a
whole-sample per-tick total, peak or `ms/t` value.

**Requests.** Show server open, received and admitted counts and local applied
and rejected outcomes. Do not invent a Pending request count or infer rejection
by subtracting admitted from received. Queue cost, pending entries, admitted
frames and request counts are distinct fields.

**Budgets.** Keep each budget's unit, accounting period and percentage ratio.
Never combine, convert or total different budgets or periods, even when units
match. Use the byte rules below for byte budgets and full integers for large
dimensionless work counts.

#### Byte quantities

All byte quantities, including memory, wire and handoff bytes, byte budgets,
local buffer estimates and byte rates, use base-1024 quantities with the English
unit abbreviations `B`, `KB`, `MB`, `GB`, `TB`, `PB` and `EB`. A byte rate
appends `/s` and uses the sample's actual elapsed interval, never `/t`.
Memory is not relabelled as JVM heap, and transport budget or handoff
bytes are not relabelled as compressed physical network traffic.

1. **Choose the unit before rounding.** Move up only when the unrounded
   magnitude is strictly greater than `8192` of the current unit. `8192KB`
   stays `8192KB`, while `8193KB` becomes `8MB`. A pair or triplet uses one
   unit chosen by the largest absolute component.
2. **Fit four digits.** Each number, including the numerator of a byte rate,
   has at most four digits and at most two decimal places. Exclude the sign,
   decimal point and comparison operator. More integer digits leave fewer
   decimal places.
3. **Round half up** for ordinary values. Recheck digit capacity after a carry:
   `999.95KB` rounds to `1000KB`, not `999.9KB`. Trim trailing fractional
   zeros and never pad integers with leading zeros. Examples: `1111`, `111.1`,
   `11.11`, `1.11`, `25.2`.

Keep true zero as zero. Show positive values below the unit's precision as
`<0.01<unit>`, for example `<0.01/128/512MB` in a series. Negative nonzero
values retain their sign and meaningful direction, never zero. Do not clamp
negative remaining values or percentages above `100%`.

**Lower bounds**, byte or non-byte, use `>=` and rounding that never overstates
the true bound, not ordinary half-up rounding. Compute sums and ratios exactly
even at extreme values, without overflow or binary floating-point precision loss.

#### Other numeric values and memory

Non-byte values have no four-digit limit. Show integers in full without `K`,
`M` or `G`. Round ordinary decimals (including durations, percentages and
dimensionless rates) half up to at most two places. Trim trailing fractional
zeros without forcing `.00` on integers. `999.95s` stays `999.95s`. A lower
bound keeps its full digits and two decimals where present: `>=999.95/s`, not
`>=999.9/s`.

Durations follow the `ms`/`s` switch above. Show a positive duration below
`0.01ms` as `<0.01ms`. A rate already defined per tick may retain its `t`
denominator. Counts have no unit. Formatting changes neither sampling, stored
values nor protocol precision.

For shared memory, show `percent=(retained+reserved)/cap` **before**
`retained/(retained+reserved)/cap`, using the locale's spacing before the
percentage. Use one common byte unit for all three values. The middle value
includes reservations. The full tooltip gives retained, reserved, cap and
remaining. When cap is zero, keep the quantities and show `N/A` for the
undefined percentage, not zero or infinity. For example:

`服务器 - Inv共享: 槽50% 256/512; 内存25% 96/128/512MB`

The example shows a budget pair and shared memory. The equivalent English
memory field is `Mem 25% 96/128/512MB`.

#### Missing values and source states

An active scope shows values without an `ACTIVE` token. Every selected field
represented in the row keeps its label, segment and position. Put `N/A` only
where a reading is missing, including individual components of a pair or triplet.
Keep known values, including zero, in place. Never drop an unavailable field
or group, share one `N/A` across fields or invent a derived value to fill a gap.

A summary creates positions only for fields it displays. A hidden constituent
does not expand into the row or create an `N/A`. A maximum-only selection
creates no position for a mean.

An inactive remote scope shows its localized state instead of values or `N/A`:

| State | Meaning |
| --- | --- |
| `OFF` | The applied collection switch is off, even if the viewer lacks numeric access. A timeout never establishes this. |
| `WAITING` | The first sample has not yet been accepted. |
| `UNKNOWN` | There is no resolved response. |
| `STALE` | The last sample is past expiry. |
| `UNSUPPORTED` | The connection lacks monitor capability. |
| `UNAUTHORIZED` | The lane is enabled but the viewer lacks permission for numeric server telemetry. |
| `Shared dependency off` | Both applied server lanes are off. |

All eight bundled locales provide captions. Only `OFF` uses error styling.
All other states, including dependency off, are neutral. Local rows remain
visible independently of server state and numeric authority. Losing authority
removes server and shared numbers without disabling the HUD, clearing selections
or removing local rows.

#### Layout identity and reserved height

If a reading disappears or becomes shorter, later groups can stay on the same
lines. While a scope is `ACTIVE` and its layout identity is unchanged, each
selected semantic group reserves the greater of its previous reserved line
count and the number of lines it needs after native wrapping. Track that
maximum per group, not across the whole scope.

This keeps later groups in place while text fits the reservation. Longer text
can grow a group and push later groups down. Tokens within a group can still
move. The HUD does not promise fixed coordinates at arbitrary widths or values.
Unused lines stay blank, without backing, labels or stale values. The reservation
stores only selected identifiers, group boundaries and line counts. Drawing uses
current values, never cached samples, availability or authority from a reservation.

| Change | Effect on reserved height |
| --- | --- |
| Normalized metric selection, effective logical width, Font/Language identity, glyph options, line height or connection/session identity changes | Start a new layout identity with an empty reservation, even if the HUD is hidden. |
| Values, sample, view state, availability or height changes | Keep the reservation. A GUI-scale change also preserves it if effective width, glyph metrics and line height stay the same. |
| HUD hidden or turned off | Keep the reservation. Showing the HUD under the same identity may restore the heights. |
| Disconnect or genuinely new connection | Clear the reservation. A respawn on the same connection does not clear it. |
| Scope enters a [control state](#missing-values-and-source-states) | Compact only that scope to its prefix and localized state. Omit field layout, padding, labels and stale values. Later scopes can move up. Returning to `ACTIVE` may restore the old reservation. |

A control-state change can move rows without resetting layout or authorizing
stale values.

#### Layout and render layer

**Position and backing.** Start at the native GUI-scaled top-left margin.
Draw a black backing behind each painted text line across its drawn glyph width
using ARGB `0x26000000` (alpha `38/255`, about 15%). Keep the font shadow and
inter-field gap. Do not draw a single backing for the HUD or group. Empty
reserved rows paint neither backing nor glyphs.

**Wrapping.** Each fixed segment starts a visual line aligned with the scope
label's left edge. Wrap at native glyph widths, including inside long unspaced
tokens, to avoid right-edge overflow. Horizontal clipping may protect the
framebuffer but must preserve metric identity and `OFF` styling. Inactive
status rows use ordinary native wrapping without semantic breaks.

Paint every line that fits the width after wrapping. Extra lines can push later
segments down. Accept natural framebuffer clipping below the bottom. Even at
wide widths, never merge adjacent segments to save space. There is no height
budget, ellipsis or row dropping. Changes to height, readings or availability
cannot shrink reserved groups or discard wrapped lines. [Layout identity](#layout-identity-and-reserved-height)
governs resets and cache invalidation.

For example, a 2560x1440 framebuffer at GUI scale 6 gives a 427x240 GUI
viewport. Fixed breaks may place lines below that viewport without merging
or dropping them. This is only a reference, not a forced scale or size. Use
the native width at every window size and GUI scale.

**Layer.** The monitor sits below the vanilla HUD, chat, F3, notices, screens
and overlays. They may cover it. The monitor reserves no room for chat, hearts
or notices and does not move, shrink or rise when they appear or move. There
is no anchor, position or scale preference or extra overlay after screens.
Keep F1 and player-level gates. Each visible frame draws only cached data and
must restore render state so the original HUD is unaffected.

#### Presentation examples

These examples show the field order and compact labels. Line breaks mark fixed
segments. Each segment still wraps natively if it exceeds the viewport:

```text
Server - Inv Prev: 12.4ms Peak 98.6ms
Open 2 Recv 12 Admitted 9; QCost 34/64
Slots 7/64
Sync 4 12KB/s

Server - Inv Shared: Slots 50% 256/512
Mem 25% 96/128/512MB

Client - Inv Prev: 0.42ms Peak 1.1ms
Applied 8 Rejected 1
Buf 2.5KB
```

`QCost` means logical queue cost, not a request count. The labels, fields and
values illustrate the layout, not defaults or additional metrics. Actual rows
show only selected metrics and use localized compact labels.

## Related contracts and decisions

[Shared sources](shared_sources.md) defines generic source access, capture
results, cost accounting and sync publication. The
[network protocol](../network/protocol.md) defines wire routes and message
families. Configuration topics own persisted keys and formats. See
[marker lifecycle](../authority/marker_lifecycle.md) for lifetime,
[target model](../identity/target_model.md) for identity and
[Create integration](../../integrations/create.md) for mod-specific providers.

The decisions explain the boundaries behind these rules:

- [D0008](../../decisions/D0008-inventory-source-recovery.md): recovery under
  the live Ping and original target rather than a source-instance generation.
- [D0010](../../decisions/D0010-persistent-component-codec-trust.md),
  [D0011](../../decisions/D0011-display-default-inheritance.md) and
  [D0012](../../decisions/D0012-explicit-patch-identity-and-display.md): native
  codec trust, inherited display defaults, explicit patches and the size-only
  default icon.
- [D0013](../../decisions/D0013-native-incremental-inventory-sweeps.md) and
  [D0015](../../decisions/D0015-inventory-metadata-reuse-and-scratch.md): mixed-time
  accuracy, native read costs, metadata reuse and bounded scratch storage.
- [D0017](../../decisions/D0017-certified-tracking-observation-pools.md): sharing
  an active observation without sharing authority.
- [D0018](../../decisions/D0018-immediate-creation-snapshot.md) and
  [D0019](../../decisions/D0019-provider-trust-and-frozen-recipient-authorization.md):
  immediate receipts, frozen recipient grants, current read authority and fluid
  provider trust.

See [inventory verification](../../testing/verification/inventory.md) for
Preview, selection and Tracking tests, including
[fluid inventory coverage](../../testing/verification/inventory.md#fluid-inventory-coverage).
