# Target-selection policy

Three persistent client settings control which blocks, fluids and entities
the Ping ray can hit. Use a key binding or the wheel's settings branch to
toggle them for the next capture.

## Selection controls and bindings

| Control | Default key binding | Selection effect |
| --- | --- | --- |
| Mark transparent blocks | Unbound | Select block shapes with `ClipContext.Block.OUTLINE` when true and `ClipContext.Block.VISUAL` when false. |
| Mark blacklisted targets | Unbound | Include entities on the selection blacklist when true and exclude them when false. Spectators are always excluded. |
| Mark fluids | Unbound | Select fluids with `ClipContext.Fluid.NONE` when false and `ClipContext.Fluid.ANY` when true. |

All three controls remain registered and rebindable. Their key-binding defaults
are independent of the persisted boolean values and their defaults, owned by
[client configuration](../../config/client.md#target-selection-and-entity-block-presentation).
Vanilla loads saved bindings for the blacklist and fluid controls. The
transparent-block control has a different binding ID. An older custom binding
does not migrate, so the player must bind it again.

`VISUAL` and `OUTLINE` select Minecraft shapes, not opacity levels. `VISUAL`
follows each block's implementation, so the ray does not pass through every
translucent model. `OUTLINE` can select decorations with an empty collision
shape.

Three Cyclic blocks are exceptions: `cyclic:glass_connected`,
`cyclic:glass_dark` and `cyclic:glass_dark_connected`. The ray passes through
them under `VISUAL` and uses their native selectable shapes under `OUTLINE`.
Ordinary traces, Precise scans and scans of native shapes inside entities all
match these registry IDs exactly. See [local geometry](local_geometry.md#distance-and-native-local-shapes)
for how blocks and fluids compete. For the states represented by Create, see the
[Create supplement](../../integrations/create-contraption-raycast.md#existing-target-selection-settings).

## Toggle input and attempted persistence

These are toggles, not held modifiers. Pressing the configured key flips the
in-memory value once. That raw key must be released before it can toggle
again. GLFW repeats while held are ignored.

A press received while any client screen is open is suppressed through its
matching release and does not flip a setting. In particular, a repeat received
after that screen closes cannot become a new press edge. This is separate
from [aborting an active ping on a screen transition](capture.md#interaction-lifecycle-aborts).

After a claimed toggle, the client attempts a guarded save. The in-memory value
has already changed, so this is not a guarantee of durable persistence. Handler
versioning, recovery, and save-protection behavior are owned by
[configuration revisioning](../config/revisioning.md).

## Raycast use and blacklist boundary

At the start of [ordinary capture](capture.md), the client copies the three
values into one immutable policy for the hold. The ordinary trace,
[live Precise casts](capture.md#precise-live-candidate-capture) and provider
supplements all use that policy. A press deferred by
[long-press compatibility](../input/long-press-compatibility.md) reads the
settings when its capture starts, not when the key first goes down.

The global client raycast includes blacklist rules for `simulated:honey_glue`
and `tiab:accelerator` from initialization. Optional integrations can add
predicates to the same blacklist. The client filters each live entity before
ordinary intersection or an owner's exact geometry trace. Setting
`markBlacklistedTargets` to true lets ignored entities compete for the nearest
hit, but never includes spectators.

This entity-selection blacklist is distinct from `blockShapeBlacklist` in the
client configuration. `blockShapeBlacklist`, together with the block display
whitelist, determines whether the client can try native glow or outlines for a
block. Neither list affects target selection. Conversely,
`markBlacklistedTargets` does not edit or evaluate either block-display list.

## Selector settings branch

Confirm one of the [three entries](wheel.md#target-selection-settings) to
toggle the same in-memory setting a key press would change. The next capture
reads it. The current hold keeps its policy.
