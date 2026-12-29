# Server configuration authority

Authenticated players can view the server configuration snapshot and the
presentation policy rules without permission to edit either.
[Remote performance telemetry](#remote-performance-telemetry) has separate
access rules. The field catalogue is
[server configuration](../../config/server.md). The request, correlation and
merge transaction is
[changing server configuration](../config/changing-server-config.md).
[Security](../security.md) owns the server-side identity and enforcement
mechanism.

## Required authority

Changing persisted server configuration requires inherent server permission
level 3. This eligibility governs whether a snapshot or presentation policy rule
view may expose editable controls and whether a mutation is allowed. The
inventory administration values and Easter egg frequency use the same edit
gate, with no field-specific permission.

Reading server configuration is not an edit and does not require that level.
Every authenticated player may request the server configuration snapshot and the
presentation policy rule view. A viewer below the level receives the snapshot as
a read-only view. Requesting either view does not itself grant edit authority.
[Changing server configuration](../config/changing-server-config.md) and
[presentation snapshot](../presentation/presentation_snapshot.md) own which
values a route discloses and how a mutation is transacted.

## Remote performance telemetry

The performance monitor is a separate remote telemetry surface. It does not
change ordinary server-configuration reads, which remain available to every
authenticated player, or ordinary mutation, which still requires level 3.

Numeric server telemetry is administrator-only. A client must hold inherent
server permission level 3 to subscribe to numeric monitor data. The server
rechecks that authority before every numeric `SAMPLE` emission. The check
governs the numeric data surface only.

A limited monitor `STATUS` control summary remains available to every
authenticated client. It reports availability and control state, including an
explicitly disabled lane, and carries no numeric statistics. Numeric `SAMPLE`
data is never included in that summary.

Losing level 3 stops numeric sample delivery and clears that client's numeric
server telemetry view. It does not disable the client HUD, remove client-local
metrics or revoke any inventory preview or tracking authority. Telemetry
authority likewise grants no inventory read, marker, selection or mutation
authority beyond the viewer's existing permissions.
[Network protocol](../network/protocol.md) owns message form, generation handling
and delivery. [Changing server configuration](../config/changing-server-config.md)
owns the accepted update transaction.

## Capability hints are not credentials

Neither a snapshot's nor a rule view's `canEdit` hint, nor a request identifier,
grants edit authority.
[Security](../security.md#server-configuration-update-enforcement) owns how the
server derives and enforces the trusted check for both configuration updates and
presentation policy mutations.
[Changing server configuration](../config/changing-server-config.md) and
[presentation snapshot](../presentation/presentation_snapshot.md) own protocol
meaning.

## Scope of this gate

This authority gate is specific to server-configuration editing.
[Target validation](target_validation.md) owns ordinary marker creation and
removal eligibility.
