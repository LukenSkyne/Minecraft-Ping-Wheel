# Marker lifecycle

The server stores only active markers and decides when each one ends. An
accepted marker's stable ID, owner, frozen target identity and lifetime are
fixed at creation. Its audience is also determined at creation. Later disconnect
cleanup can remove a recipient, and a marker left with none is dropped.
[Client marker state and display](../markers/client-state.md) owns the
client-side synchronized record and display rules.
[Target validation](target_validation.md) owns creation-time audience
construction and create and remove adjudication. [Ping winner](ping_winner.md)
owns recipient-scoped same-target selection.

## Server-authoritative record lifetime

The server store contains only active markers. A committed marker has a stable
ID, owner, target key, arrival tick, expiry tick and a non-empty recipient
snapshot. An accepted create receives its authoritative arrival and expiry ticks.
These values are immutable marker and snapshot data. The server keeps the active
record through its expiry boundary and sends the frozen lifetime to recipients. A
later configuration change does not reinterpret an existing marker's ticks.
[Server configuration](../../config/server.md) owns the persisted `syncDuration`
setting name and format.

The physical target and frozen logical key travel together in server records,
snapshots and copies. Recipient cleanup and external locator or anchor refresh
preserve the key. Neither reconstructs it from the physical target. Grouped
records have independent lifetimes and cancellation authority. World topology
changes do not merge, rekey or prolong them. See
[logical group identity](../identity/target_model.md#frozen-logical-block-groups).

| From | Trigger | To or result |
| --- | --- | --- |
| No server record | The server accepts a create after authoritative validation and audience snapshotting | One active record with a new monotonic ID. Its arrival and expiry ticks are the authoritative lifetime carried in later snapshots. |
| Active | An external-target refresh with the same committed identity succeeds | Still active. The locator or anchor may change, but ID, owner, target key, arrival, expiry, Ping Type, Target Type and audience stay unchanged. It is not a new create or a new winner arrival. [Target identity](../identity/target_model.md) and [Sable](../../integrations/sable.md) own the preserved identity fields. |
| Active | Owner cancellation | The record is physically removed with reason `CANCELLED`. |
| Active | Server tick reaches the expiry tick (`expiresAtTick <= currentTick`) | The record is physically removed with reason `EXPIRED`. The boundary is server time, not a client display deadline. |
| Active | Authoritative target invalidation | The record is physically removed with reason `TARGET_INVALID`. |
| Active | Owner disconnect | The owner's records are physically removed with reason `OWNER_DISCONNECTED`. |
| Active | A recipient disconnects | The server removes that recipient from the frozen audience. A record left with no recipients is dropped. This is audience cleanup, not channel or team re-evaluation. |
| Active | Server lifecycle reset | The store is cleared without recipient synchronization because no server audience remains. |

[Target validation](target_validation.md#audience-snapshot-at-create) owns
creation-time audience construction from the sender's stored channel and current
server context. Later recipient and owner cleanup follows the lifecycle table
above. Every ordinary removal recomputes affected authoritative winner slots as
specified by [ping winner](ping_winner.md).

## Easter egg lifetime

The server freezes the [Easter egg selection](../markers/easter-eggs.md#selection)
and expiry when it commits the Ping. A marker with script ID `NONE` keeps the
ordinary `syncDuration` expiry. For a hit, the server converts the script's
duration to ticks, rounding up, and adds that span to `arrivalTick`. This
gives `RICKROLL` a minimum of 160 ticks and the other scripts 200 ticks.
The addition saturates at the largest signed 64-bit tick value. The server
keeps the later of this deadline and the ordinary expiry. The removal rules
above and the client's independent
[display deadline](../markers/client-state.md#visual-deadline-fixing) still apply.

Evidence for the server store and lifecycle seams is consolidated in
[testing and verification](../../testing/verification/identity-authority.md).
