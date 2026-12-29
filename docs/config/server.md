# Server configuration

The server sets the maximum distance at which it accepts a ping and how long
it keeps each marker active. It also controls send rates, presentation policy,
inventory work, and Easter egg frequency. [Client settings](client.md) control
target selection, local capture, and display.

See the [configuration UI](../UI/settings-screen.md) for editing settings in
game and [configuration revisioning](../architecture/config/revisioning.md)
for file versioning, migration, and recovery.

## File, locality, and authority

The server file is `config/pingforit.server.json`, named from the mod ID
`pingforit` and the server-config suffix. The server and client files are
independent even when keys have the same name. For example, changing the
client's `pingDistance` does not change the range the server accepts.

Any authenticated player may read the server configuration snapshot and the
presentation policy rule view. [Remote editing](../architecture/authority/server-config.md)
requires inherent server permission level 3. Below that level, both views are
read-only. See [security](../architecture/security.md) for how the server
checks permission.

An [ordinary remote update](../architecture/config/changing-server-config.md)
can change all twenty-three `inventory` administration settings and ten
top-level scalar fields. Among the top-level scalars, only `pingDistance`
requires a file edit.

Within `presentation`, the per-target-type `white`, `black`, and
`whitelistOnly` rules use a
[separate policy route](../architecture/presentation/presentation_snapshot.md).
You can change `minUpdateIntervalTicks`, `scanBudget`, `permissionLevels`,
`updateIntervals`, and the per-target-type `childBlack` lists only in the file.
The [configuration UI](../UI/settings-screen.md#server-performance-category)
exposes the remote settings and the presentation policy controls.

## Persisted fields

| JSON key | JSON form | Meaning | Editing and behavior |
| --- | --- | --- | --- |
| `defaultChannelMode` | string, canonical values `AUTO`, `DISABLED`, `GLOBAL`, `TEAM_ONLY` | Selects the default channel mode applied when a sender has no stored channel. | Remote edit. Empty-channel admission and audience behavior: [target validation](../architecture/authority/target_validation.md). The canonical spelling is the uppercase value. |
| `playerTrackingEnabled` | boolean | Selects whether a player entity request is tracked as that entity or normalized to the player's authoritative location. | Remote edit. Player normalization behavior: [target validation](../architecture/authority/target_validation.md). |
| `msToRegenerate` | number, milliseconds | Regeneration interval used by the send-rate policy that the server publishes to clients. | Remote edit. Rate semantics: [rate policy](../architecture/config/rate-limit.md). |
| `rateLimit` | number | Send-rate allowance used by the server's per-player create limiter and published to clients as a courtesy policy. | Remote edit. Rate semantics: [rate policy](../architecture/config/rate-limit.md). |
| `syncDuration` | number, seconds | Base lifetime used to set a marker's expiry at creation. | Remote edit. The duration must be positive. For a marker with an Easter egg, the server uses the later of the base expiry and the [minimum expiry for an Easter egg](../architecture/authority/marker_lifecycle.md#easter-egg-lifetime). |
| `budgetDelayNotificationsEnabled` | boolean | Enables administrator system messages when work is continuously delayed by resources. Disabling it does not disable WARN diagnostics. | Remote edit. Message eligibility, timing, and lifetime: [shared source monitoring](../architecture/presentation/shared_sources.md#budget-delay-monitoring). |
| `loggingProfile` | string, canonical values `NORMAL`, `DEEP`, `DEBUG` | Server-side disclosure profile for diagnostic reports. | Remote edit. Server default is `NORMAL`. A missing, explicit `null`, or unknown persisted value resolves to `NORMAL` without a same-version rewrite. Disclosure and runtime publication: [diagnostics and logging](../architecture/logging.md). |
| `previewMonitorEnabled` | boolean, default `false` | Enables bounded server-side Preview performance-monitor collection for its lane. | Remote edit. Mask, merge, and apply: [changing server configuration](../architecture/config/changing-server-config.md). Numeric telemetry authority: [server configuration authority](../architecture/authority/server-config.md). |
| `trackingMonitorEnabled` | boolean, default `false` | Enables bounded server-side Tracking performance-monitor collection for its lane. | Remote edit. Mask, merge, and apply: [changing server configuration](../architecture/config/changing-server-config.md). Numeric telemetry authority: [server configuration authority](../architecture/authority/server-config.md). |
| `easterEggFrequency` | string, see [values and chances](#easter-egg-frequency) | Chance that a committed Ping carries an [Easter egg](../architecture/markers/easter-eggs.md#selection). | Remote edit. |
| `pingDistance` | number, blocks | Server acceptance range measured from the requester's eye to the authoritative target anchor. | Edited only in the file. This is the server acceptance range, not a client advertised capture cap. Capture composition and acceptance: [range](../architecture/picking/range.md). |
| `presentation` | object | Per-target-type presentation field policy, sampling limits, and permission/interval overrides for the versioned presentation snapshot. | Per-target-type `white`, `black`, and `whitelistOnly` rules use the presentation policy route, and other members are edited only in the file. Projection, authorization, and demand-driven capture: [presentation snapshot](../architecture/presentation/presentation_snapshot.md). Nested shape below. |
| `inventory` | object | Inventory preview and tracking policy. It covers budgets, caps, independent send-byte multipliers, finite display and frame size scalars, and Tracking pool partition switches. | Remote edit. Budget, unlimited-mode, multiplier, size-scalar, pooling, and tracking-deadline semantics: [inventory preview and tracking](../architecture/presentation/inventory.md). Nested shape below. |

The two monitor switches default to `false`. A missing or explicit `null`
persisted value uses that default without a same-version rewrite. The switches
are independent, so either lane can be enabled alone. They are resolved from
the final validated `loggingProfile`, so a load-time publication of a temporary
`NORMAL` profile does not clear a legitimately loaded `DEBUG` document. A final
validated profile other than `DEBUG` clears both effective switches, and
returning to `DEBUG` does not restore either. A client HUD state, metric
selection, or monitor subscription never enables, disables, or gates server
collection. Enabling a lane collects its bounded values even with no viewer,
while subscription controls transfer only. The remote selection and merge
transaction is owned by
[changing server configuration](../architecture/config/changing-server-config.md).

### Easter egg frequency

| `easterEggFrequency` value | Chance per committed Ping |
| --- | --- |
| `OFF` | 0% |
| `SELDOM` | 0.01% (default) |
| `MORE_OFTEN` | 0.25% |
| `REALLY` | 15% |
| `_DEBUG_FORCE_ALWAYS` | 100% |

A missing, explicit `null`, or unknown persisted value falls back to `SELDOM`.
That fallback alone does not rewrite a file of the same version.

The selected frequency stays in effect under every `loggingProfile`, including
when `easterEggFrequency` is `_DEBUG_FORCE_ALWAYS`. See the
[update mask](../architecture/config/changing-server-config.md#update-surface)
and [wire encoding](../architecture/network/protocol.md#server-configuration-routes-server-config-request-v6-server-config-update-v6-server-config-snapshot-v6)
for how remote updates select and carry it.

## Presentation policy object

The `presentation` object persists one rule set per target type. The client
file has no presentation policy shape.

| Member | JSON form | Meaning |
| --- | --- | --- |
| `targetTypes` | object mapping each of the five target-type IDs (`dropped_item`, `entity`, `entity_block`, `block`, `location`) to a rule object | Per-target-type field authorization resolved at a new creation. A missing or malformed target-type entry denies every field of that type instead of widening access. |
| `targetTypes.<type>.white` | array of selector strings | Allow selectors for that target type. An empty list grants nothing by itself. An advertised field's manifest default still applies unless whitelist-only mode denies it. |
| `targetTypes.<type>.black` | array of selector strings | Deny selectors for that target type. A matching field is denied unless an allow selector also matches, because an allow match wins. |
| `targetTypes.<type>.childBlack` | array of child-reference objects | Exact record-child deny references for that target type. Each object carries `adapterId`, `fieldId`, and a nonempty `recordPath` array of literal record keys. |
| `targetTypes.<type>.whitelistOnly` | boolean | When true, a field that matches neither the allow list nor the deny list for that target type is denied even when its manifest default is enabled. |
| `minUpdateIntervalTicks` | number, ticks | Global minimum sampling interval. An adapter is never polled faster than this value or its declared minimum. |
| `scanBudget` | number | Per-capture source-scan allowance. `0` disables capture. |
| `permissionLevels` | object mapping field ID to a vanilla level `0`–`4` | Per-field replacement of the manifest's required permission level when a new creation resolves its authorization. |
| `updateIntervals` | object mapping adapter ID to ticks | Per-adapter override that can only raise an adapter's declared sampling interval, not lower it. |

A field selector is a field-ID pattern written as `namespace:path`. It matches
field IDs only, so naming an adapter ID such as `create:presentation` does not
select that adapter's fields. Adapter-wide interval overrides use the separate
`updateIntervals` adapter-ID key instead. Each selector part accepts lowercase
letters, digits, `_`, `-`, `.`, and `*`. The path part may also contain `/`. A
`*` matches zero or more characters within its part and never crosses the `:`
separator. For example, `create:kinetic.*`, `*:target.name`, and `*:*` are valid
selectors.

The dedicated inventory fields use these same selectors and permission
overrides independently. For example, a block rule's
`"black": ["pingforit:inventory.fluids"]` denies fluid while leaving item
authorization to its own rule. `"permissionLevels": {"pingforit:inventory.fluids": 2}`
replaces only the fluid field's required permission. `pingforit:inventory.*`
matches both resource fields, while naming the adapter `pingforit:inventory`
does not. For field defaults and schema negotiation, see
[presentation snapshot](../architecture/presentation/presentation_snapshot.md#dedicated-delivery-adapters).
These entries use the existing file grammar, not a fluid-specific toggle or
configuration version.

A child reference is one `childBlack` entry. It is an object with `adapterId`,
`fieldId`, and a nonempty `recordPath` array of literal record keys. It
identifies one record child by the exact complete tuple. There is no prefix,
wildcard, case-folded, dotted-path, or sequence-index form. Child denial
prevents independent property selection and annotation without redacting the
parent record value. For detailed policy application, see
[presentation snapshot](../architecture/presentation/presentation_snapshot.md#per-target-type-field-policy).

By default each target type's rule set denies two child references. A present
rule set whose `childBlack` member is absent receives them: the
`create:presentation` adapter's `create:kinetic.speed` field with record path
`["effective_rpm"]`, and the same field with record path `["theoretical_rpm"]`.
An explicit empty array is a deliberate opt-out and stays empty. An explicit
nonempty list is retained rather than overwritten. A target-type entry missing
from the map keeps its deny-all outcome instead of receiving defaults.

Each rule set applies to a new creation's exact target type. See
[presentation snapshot](../architecture/presentation/presentation_snapshot.md#per-target-type-field-policy)
for evaluation precedence, creation-time recipient authorization, child-deny
application, and client consequences.
The selector, whitelist-only, permission override and child deny values are
authorization inputs when a Ping is successfully created. A later edit affects
later creations and does not re-evaluate an existing Ping's
[frozen recipient content authorization](../architecture/presentation/presentation_snapshot.md#frozen-recipient-content-authorization).
Sampling intervals and `scanBudget` remain current runtime settings. Their
fingerprint changes do not re-judge an existing marker's content
authorization. Property Ping override selectors are a different grammar that
matches a target's registry ID or tags rather than field IDs. See
[presentation snapshot](../architecture/presentation/presentation_snapshot.md#property-ping)
for that grammar.

Allow selectors that fail validation are skipped. A malformed `targetTypes`
map or a malformed `presentation` object denies every field of every target
type, while a malformed individual rule object denies only its own target type.
An invalid deny selector or child reference, or an over-capacity allow, deny,
or child-reference collection, denies every field of that target type and
persists that deny-all state durably. An invalid permission override or an
over-capacity permission-override collection denies every field instead of
widening access, and the resulting deny-all state is persisted durably. Invalid
`updateIntervals` entries are skipped. An invalid `updateIntervals` collection
removes all per-adapter overrides, so each adapter uses its declared interval
subject to the global minimum rather than denying fields. Out-of-range numeric
members are clamped. The obsolete flat `white`, `black`, and `whitelistOnly`
members are not part of this shape. Their migration to the per-target-type map
is owned by
[configuration revisioning](../architecture/config/revisioning.md#same-version-shape-normalization).

## Inventory policy object

The `inventory` object applies to item and fluid work together. It persists the
shared scan-work allowance, the single pending-memory bound, the separate
preview and tracking budgets, the two finite display and frame size scalars, and
the Tracking pool partition switches. The `physicalSlotsPerTick` key bounds
actual live slot/address reads and their resource processing on native
incremental routes. It does not only bound a decode after whole-inventory
capture. Explicit adapter snapshots retain the separate fixed-work capture/copy
exception and charge their consuming decode/parse slots. The source-specific
accounting contract is owned by
[inventory preview and tracking](../architecture/presentation/inventory.md) and
[shared source capture and sync](../architecture/presentation/shared_sources.md).
Every cap is either a positive finite value or an explicit unlimited mode.
Periods, resynchronization cooldown and heartbeat have no unlimited mode, and
the two display/frame size scalars are finite-only. The partition switches are
plain booleans, not cap or multiplier objects. There is no tracking-duration
member. The tracking deadline follows the Ping's own marker lifetime, owned by
[inventory preview and tracking](../architecture/presentation/inventory.md).

A finite cap is always positive. Zero is not a cap-disable sentinel. The
resynchronization cooldown and heartbeat members each have their own zero
meaning as catalogued below.

An unlimited cap or multiplier is persisted explicitly as
`{"unlimited": true, "value": <finite number>}`. The finite value is retained
when changing modes. The consuming runtime substitutes its own finite guard
instead of treating unlimited as a numeric sentinel, an overflow, an unbounded
array or an unbounded work loop.

| Member | JSON form | Meaning |
| --- | --- | --- |
| `physicalSlotsPerTick` | limit object | Shared slot/address-scan allowance per tick for live resource reads/processing and detached decode/parsing, with the explicit-adapter capture exception defined by the [inventory budget contract](../architecture/presentation/inventory.md#budgets-queues-and-memory). Unlimited removes only the configurable cap. Finite work and memory guards and both logical quotas remain in force. |
| `pendingMemoryMiB` | limit object, MiB | Single server-wide pending-memory bound covering preview and tracking together. It is a retained/reserved-memory cost bound, not an allocation-rate limit per second or a per-queue bound. Accounting is owned by [shared sources](../architecture/presentation/shared_sources.md#cost-accounting). |
| `displayByteMultiplier` | number, multiplier | Finite scalar scaling one resource entry's serialized display payload from its existing display base. It has no unlimited mode and is not one of the five send-byte multipliers. |
| `frameByteMultiplier` | number, multiplier | Finite scalar scaling the whole encoded inventory S2C frame from its existing frame base. It has no unlimited mode and is not one of the five send-byte multipliers. |
| `preview` | object | Preview accounting. The members are below. |
| `preview.periodTicks` | number, ticks | Preview accounting period. |
| `preview.maxVariantsPerClientPeriod` | limit object | Per-client variant-category quota. |
| `preview.maxSlotsPerClient` | limit object | Per-client slot quota. |
| `preview.maxSlotsServer` | limit object | Server-wide preview slot quota. |
| `preview.maxTargetsPerClient` | limit object | Simultaneous preview targets per client. |
| `preview.clientByteMultiplier` | multiplier object | Preview per-client period byte allowance. |
| `preview.globalByteMultiplier` | multiplier object | Preview global period byte allowance. |
| `tracking` | object | Tracking accounting. The members are below. |
| `tracking.periodTicks` | number, ticks | Tracking accounting period. |
| `tracking.distinguishFaces` | boolean, default `false` | When true, additionally partitions certified Tracking observations by frozen face. When false, permits cross-face reuse only for provider-certified equivalent visible views. It never widens visible slots. |
| `tracking.distinguishPlayers` | boolean, default `false` | When true, additionally partitions certified Tracking observations by read owner. When false, permits cross-player reuse only for provider-certified equivalent views, with each owner's current read authority checked independently. |
| `tracking.maxVariantsPerTarget` | limit object | Per-target active selected variant-category quota. Selection-set semantics are owned by [inventory](../architecture/presentation/inventory.md#budgets-queues-and-memory). |
| `tracking.maxSlotsPerTarget` | limit object | Per-target tracking slot quota. |
| `tracking.maxSlotsServer` | limit object | Server-wide tracking slot quota. |
| `tracking.streamByteMultiplier` | multiplier object | Tracking stream byte allowance per client+target period. |
| `tracking.snapshotByteMultiplier` | multiplier object | Tracking snapshot byte allowance. It bounds both one fragment and the client period total across all targets. |
| `tracking.globalByteMultiplier` | multiplier object | Tracking global period byte allowance. |
| `tracking.resyncMinPeriods` | number, periods | Bounded abnormal-resynchronization cooldown. `0` disables its cooldown check, and there is no unlimited mode. Client waiting-window and repair semantics are owned by [inventory preview and tracking](../architecture/presentation/inventory.md#tracking). |
| `tracking.heartbeatPeriods` | number, periods | Periodic checksum heartbeat cadence. `0` disables only the periodic heartbeat and is not an unlimited value. Other repair and status paths remain active. |
| `tracking.gracePeriods` | number, periods | Rolling smoothing window for global wire accounting, measured in accounting periods. It is independent of the resynchronization cooldown and the unknown-baseline stream buffer window. Accounting behavior is owned by [inventory preview and tracking](../architecture/presentation/inventory.md#budgets-queues-and-memory). |

A limit object has the stable JSON form
`{"unlimited": boolean, "value": number}`. A multiplier object has the form
`{"unlimited": boolean, "value": decimal number}`. The five send-byte
multipliers are independent. The preview client and global multipliers and the
tracking stream, snapshot and global multipliers each control only their own
scope. A multiplier is a server-authoritative accounting scale rather than a
client display preference. Each multiplier scales a compiled, code-owned base
for its scope. That base is not a persisted or remotely editable value. The
compiled base is separate from the multiplier default and legal range, the
size-scalar grids, the pending-memory minimum and every unlimited-mode guard.
Changing the base changes only the per-scope byte amount. The snapshot
multiplier is the single multiplier behind both the per-fragment cap and the
per-client period total. The two display/frame size scalars are not multiplier
objects. Each is a finite plain number with no unlimited mode, normalized on its
own code-defined grid.

The two switches partition certified observations used by Tracking, including
eligible Preview borrowing and selected-item active joins. They do not enable a
general Preview-only cross-binding pool. Supported certification routes,
exact-isolation fallback, active admission and next-scan policy transitions are
owned by
[inventory pools](../architecture/presentation/inventory.md#certified-tracking-observation-pools).
Missing or explicit-null switch members use `false`. Explicit boolean choices
remain independent. These members use model defaulting rather than a versioned
migration. Defaulting alone does not rewrite an untouched same-version file on
load or a no-op save. External file edits are not watched or reloaded
automatically.

Missing nested objects and missing members receive model defaults. Finite values
are clamped into their field-specific validated ranges. An in-range integer
retains its exact value even between slider adjustment stops. These integer step
sizes constrain only UI adjustment. The five send-byte multipliers retain their
exact piecewise grids and normalize onto them with exact arithmetic.
Out-of-range persisted values clamp without resetting unrelated fields. A legacy
integer `pendingMemoryMiB` scalar is accepted as a finite limit through the
narrowly scoped
[shape normalization](../architecture/config/revisioning.md#same-version-shape-normalization).

The two display/frame size scalars form a validated pair. On load both are
normalized onto their code-defined grids with the frame taking priority. An
incompatible display value is lowered to the greatest compatible display-grid
value whose payload plus the reserved metadata space fits the frame, and the
frame is never raised to resolve a conflict. A missing or null scalar uses its
model default, unrelated members are preserved, and an already legal
grid-aligned pair is retained exactly. An oversized display payload keeps its
bounded degradation fallback as an anti-abuse behavior owned by
[inventory preview and tracking](../architecture/presentation/inventory.md#item-variants-and-component-fallback).
Raising either size ceiling does not raise period throughput or the memory
budgets. A remote update that selects either scalar is validated against the
merged authoritative pair. A conflicting pair is rejected rather than repaired
by mutating an unselected member, so the load-time normalization above is the
explicit repair path for a persisted conflict. The remote transaction is owned
by
[changing server configuration](../architecture/config/changing-server-config.md).

## Version marker

The file also carries the `pingforit-version` metadata marker. Its format is
owned by [client configuration](client.md#version-marker) and applies to both
configuration files. Comparison, migration, serialization, protection, and
recovery are owned by
[configuration revisioning](../architecture/config/revisioning.md).

## Example

Illustrative partial document. The values are examples, not defaults.

```json
{
  "pingforit-version": "1.2.3-pfi-example",
  "defaultChannelMode": "TEAM_ONLY",
  "playerTrackingEnabled": false,
  "msToRegenerate": 250,
  "rateLimit": 10,
  "syncDuration": 15,
  "budgetDelayNotificationsEnabled": true,
  "loggingProfile": "NORMAL",
  "previewMonitorEnabled": false,
  "trackingMonitorEnabled": false,
  "easterEggFrequency": "SELDOM",
  "pingDistance": 128,
  "presentation": {
    "targetTypes": {
      "block": {
        "white": ["create:kinetic.*"],
        "black": ["create:inventory.summary"],
        "childBlack": [
          {"adapterId": "create:presentation",
           "fieldId": "create:kinetic.speed", "recordPath": ["effective_rpm"]},
          {"adapterId": "create:presentation",
           "fieldId": "create:kinetic.speed", "recordPath": ["theoretical_rpm"]}
        ],
        "whitelistOnly": false
      },
      "entity": {
        "white": ["minecraft:entity.health"],
        "black": [],
        "whitelistOnly": false
      }
    },
    "scanBudget": 64,
    "permissionLevels": {"create:fluid.summary": 2}
  },
  "inventory": {
    "physicalSlotsPerTick": {"unlimited": false, "value": 512},
    "pendingMemoryMiB": {"unlimited": false, "value": 96},
    "displayByteMultiplier": 0.75,
    "frameByteMultiplier": 1.25,
    "preview": {
      "clientByteMultiplier": {"unlimited": false, "value": 0.5},
      "globalByteMultiplier": {"unlimited": true, "value": 1}
    },
    "tracking": {
      "distinguishFaces": false,
      "distinguishPlayers": false,
      "streamByteMultiplier": {"unlimited": false, "value": 0.25},
      "heartbeatPeriods": 0
    }
  }
}
```

JSON keys other than the catalogue above are outside this contract. Retained
unknown entries, migration, and recovery behavior are owned by
[configuration revisioning](../architecture/config/revisioning.md).
