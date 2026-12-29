# Interaction verification

[Verification index](README.md) · [Manual and integration scenarios](manual-integration.md#manual-and-integration-scenarios)

This page inventories how input leads to capture, picking, wheel selection or
cancellation, and how the tests observe each step.

## Capture, wheel and cancellation

The press-to-wheel surface is covered in three layers.

| Layer | Tests | What the tests observe |
| --- | --- | --- |
| State machine and coordinator | `PingInteractionStateMachineTest`, `PingCaptureCoordinatorTest` and `PingSelectorReleaseTest` | Press timestamping, short and long-press boundaries, pending capture release, the boundary between reaching wheel eligibility and actually entering the selector state before wheel release rules apply, release fencing, stale and reentrant completions, target-gone actions and external supersession. |
| Snapshot construction | `TargetSnapshotTest`, `TargetSnapshotBlockClassificationTest`, `MinecraftTargetSnapshotFactoryDetailedTest`, `MinecraftTargetSnapshotFactoryFaceTest` and `MinecraftSyntheticBlockFaceTest` | Snapshot construction and block classification. |
| Compatibility, diagnostics, cancel picking and runtime ports | `LongPressCompatibilityControllerTest`, `LongPressCompatibilityDispatchTest`, `ClientBusinessDiagnosticsTest`, `CancelCandidatePickerTest`, `ClientPingRuntimeInteractionTest` and `ClientPingRuntimeCancellationSamplingTest` | Rapid-click and deferred-press compatibility, diagnostics, cancel picking and runtime input ports. |

The abort-plus-late-completion seam is covered by `PingSelectorReleaseTest` and
`ClientPingRuntimeInteractionTest`.
`ClientPingRuntimeInteractionTest#fallbackStaleOwnUnpingSendsOneRemoveWithoutDismissingTheVisual`
checks that unpinging a fallback-only stale own record sends one REMOVE and keeps
the marker in the local render list.

These are headless state, factory, controller and synthetic-level fixtures. They
do not open a game client or server.

### Gesture shortcut opening

`GestureSkipHoldTest` covers the passive pre-open model at headless level. Its
cases cover the inclusive wait and exclusive deadzone edges, GUI-scaled
displacement, single-use history, ownership handoff, invalid-scale samples and
resource bounds. A 4097th sample discards all history until a new hold.

The gesture cases in `ClientPingRuntimeInteractionTest` add crossing before and
after the wait, frozen settings, an independent long press, release and abort
paths, one-time selector entry, dwell and trail history, and native ownership. A
sensitivity case checks that raw GUI displacement determines whether the
shortcut applies. Replay and later virtual pointer movement use the sensitivity
captured for the hold once per sample. Resetting the starting position adds no
travel. A new hold tests fractional movement with a different multiplier.

A replayed trajectory can reach a Full Mapping inventory list and its Forward
stroke. `ClientPingRuntimeInteractionTest` checks that the first native
baseline capture preserves the turn corner, while a later baseline loss
discards the corner so the next sample does not complete the turn.

In **Left Click Only** with **Use System Cursor** on, the runtime test moves
the mouse left to open the wheel early. The simulated cursor reports the
center. The wheel opens with no focus or trail. Clicking the deadzone cancels
the wheel. Releasing Ping then sends nothing. A later tap sends Attention,
the default ping.

Configuration persistence is under
[configuration verification](configuration-ui.md#inventory-and-spatial-selector-configuration).
These are headless model and runtime fixtures, not a live client.

## Precise live candidate capture

| Area | Tests | What the tests observe |
| --- | --- | --- |
| Candidate acquisition, native scanning and provenance | `FrozenCandidateAcquisitionTest`, `CandidateCaptureLifecycleTest`, `NativeBlockCandidateScanTest`, `NativeBlockCandidateRegressionTest` and `NativeBoundaryFaceProvenanceTest` | Priority and nearest-candidate allocation, incomplete and missing evidence, one-time evidence attachment, superseded and aborted tokens, native segment scanning, boundary faces and origin containment. |
| Raw enumeration and supplemental candidates | `NativeEntityEnumerationTest` and `RaycastSupplementalCandidateTest` | Off-ray visible lookup without walking native entity sections, finite supplemental scan bounds, failure handling, blacklist and spectator filters, and canonical dragon and XP identities. |
| Production traversal and refresh | `PreciseCandidateTraversalTest` and `PreciseCaptureRefreshTest` | Real `Minecraft` view-vector cones, branch-entry and period refreshes, native-first publication, in-flight coalescing, leave and world-change fences, scheduling fallback and reentrancy. |
| Selector and runtime presentation | `SpatialSelectorSessionTest`, `PingSelectorReleaseTest`, `ClientPingRuntimeInteractionTest`, `SpatialOverlayRendererPresentationTest`, `SpatialOverlayRendererFollowerTest` and `SelectorPreciseTargetLabelsTest` | Candidate labels, frozen faces and release rules, painted-publication acknowledgement, painted-only release, painted-only click confirmation and follower handoff. |

The fixtures are headless and include a constructed client level and real
`Minecraft` view vectors, with recording ports for the overlay checks. The
multipart supplement is a factory fixture. The period-key configuration and
persistence coverage is under
[configuration verification](configuration-ui.md#inventory-and-spatial-selector-configuration).
The transformed Sable scanner is under
[integration evidence](integrations.md#sable-integration-coverage).

In **Left Click Only**, `SpatialSelectorSessionTest` varies the availability
of the focused Precise leaf between updates and recorded draws. A click
requires the last version recorded as drawn to be selectable.
`ClientPingRuntimeInteractionTest` releases Ping before or after entering
Precise. Live refresh continues in both cases. The click confirms the drawn
candidate once without another live cast.

With the system cursor, clicking Block does nothing when only the
Precise page (`SpatialSelectorSessionTest`) or a different leaf
(`ClientPingRuntimeInteractionTest`) is recorded as drawn. Both tests then
record Block, refresh its candidate and click before the next draw. The
click confirms the previously drawn candidate.

These checks cover the capture and selection model. Live network refresh timing
and the painted overlay remain outside them.

## Selection-policy and input-state seams

The [selection policy](../../architecture/picking/selection_policy.md) has
focused unit and contract evidence. `ToggleInputStateTest` and
`NativeSelectorMixinContractTest` cover the native press origin, the non-repeat
gate and the toggle hooks at contract level. `ClientConfigTargetSelectionTest`
covers target-selection choices. `EntitySelectionBlacklistTest` and
`EntitySelectionBlacklistDefaultRuleTest` cover registration, idempotent
removal, the exact default IDs and near misses. `PingClipContextTest` and
`NativeLocalShapePolicyTest` cover Cyclic block IDs and local-shape pass-through.
The Cyclic fixtures supply IDs through a resolver seam rather than loaded blocks.

These are headless state, contract and resolver-seam fixtures.

## Exact entity-local picking and Create raycast seams

`EntityLocalGeometryRegistryTest` covers registry reporting and disclosure.
`EntityParentFrameTest`, `NativeLocalShapeTraversalTest`,
`LoadedExactCandidateTest` and `PickingFrameContextTest` cover frame and
projection, traversal failure, loaded-exact discovery and pick-frame context.
`RaycastCandidateFlowTest` covers projected native competition, owned non-hit
rejection and the origin-contact cases. These are headless entity and geometry
fixtures. Create and Aeronautics coverage is under
[Create raycast seams](integrations.md#create-raycast-seams) and
[Aeronautics rotor coverage](integrations.md#aeronautics-rotor-coverage).

## Capture and acceptance range

`ServerConfigBoundsTest`, `RaycastCandidateFlowTest` and
`OptionalDependencySafetyTest` cover server clamps, native seams and absent
optional integration. An isolated class loader proves the disabled Distant
Horizons boundary without the API. The Common runtime carries the pinned 5.1.0
test-scope API.

`DistantHorizonsWorldTraceTest` covers captured-world selection, unique-match
binding, cache reuse, expiry and isolation, reader interleaving and the
client-thread binding fence. Ordinary and Precise captures retain the generation
and level fences described by
[capture](../../architecture/picking/capture.md).

`ClientPingRuntimeNativeRangeTest` covers bounded native and supplemental
endpoints, large-coordinate rounding, exact boundary misses, native face
preservation, the Precise Distant Horizons adapter and a Precise block beyond
native range. `MinecraftAuthoritativeTargetValidatorTest` covers acceptance and
rejection at the represented range boundary. The
[capture range contract](../../architecture/picking/range.md) owns the limits
and integration matrix.

These fixtures are headless range, validator and optional-boundary checks. They
do not exercise a live Distant Horizons installation, a live server connection
or real terrain.

## Back-hover return state

`BackHoverControllerTest` covers the standalone always-on model:

- The frozen resolved dwell exposes the exact deadline and read-only dwell-window progress.
- One return is reported per held focus. Focus change restarts the dwell, and a clamped clock rewind keeps the deadline.
- A gesture hit and a due dwell on the same sample share one return and one lock.
- A blocked gesture that ends outside Back does not clear the lock.
- `end` is idempotent, and an unblocked fresh session starts normally.
- Stroke-gated cases cover withdrawing below the stroke on the deadline without cancelling an independent gesture or releasing the shared lock, a fresh dwell after re-crossing, and a shortcut needing no hover credit.

`SpatialBackFreezeTest` drives real turns through `SpatialController`. It checks
the first Back contact after other choices or a content refresh, and time and
angle boundaries including wraparound, narrow sectors and fractional input.
Protection takes priority over an otherwise valid retrace. The fixture
distinguishes a physical departure from a projection correction, and the exact
timeout from the first later sample. Thaw cases check event identity, fresh
timing without frozen gesture credit, the independent held lock and one freeze
per visit. Re-entry, pruning, release and cancellation cases guard against stale
protection or spurious thaws. `SpatialControllerTest` checks that a dwell-opened
child remains unprotected.

These are headless controller fixtures. They do not run a game loop or draw a
frame.

## Headless spatial radial menu

`SpatialControllerTest` and `SpatialPreferredBearingTest` cover the radial model,
viewport handling, programmatic placement and return, preferred bearing, and
relayout. `SpatialControllerTest` also covers display eligibility at the exact
stroke boundary, an action release outside the deadzone but short of the stroke
distance, and a relayout that changes eligibility. After that relayout, the
fresh-stroke requirement needs further physical movement while accumulated real
input remains available. Its shared-threshold cases keep an exact equality
landing in the deadzone without focus. Actual movement beyond the deadzone can
still admit an eligible dwell or turn.

`SpatialControllerTest` checks when the controller reports the read-only forward
dwell window. An enterable branch with a default action reports it at the exact
frozen stroke gate. A focused branch inside the stroke band and a leaf report
none. The forward dwell window carries the latest effective movement as its start
and the frozen threshold as its duration. Reading it advances no navigation, and
the branch enters once at that threshold. Effective movement starts and restarts
the window. Zero input and projection confinement leave the start unchanged. A
replaced root re-points it to the new focus entry at that entry's start. Cancel
clears it.

`SpatialControllerTest` also covers stroke-gated Back dwell. The shared deadzone
and stroke boundary needs actual focus. Sub-stroke Back focus keeps its release
behavior without a dwell window. The stroke starts the dwell. Movement above it
preserves the window, while shrinking below it clears the dwell. Re-crossing
starts a fresh window. Completion returns once without cascading. A Back retrace
can build before the stroke, while disabled shortcuts do not preempt the
stroke-started dwell.

`SpatialControllerTest` also covers [radial clicks](../../architecture/picking/wheel.md#radial-clicks)
and the hover gate. The inclusive deadzone returns `IGNORED` in **Ping Key +
Left Click** and `SpatialController.PrimaryPress.ABANDON` in **Left Click
Only**. Neither return closes the controller session. A pure branch enters
between the two circles in **Ping Key + Left Click** and **Left Click Only**.
A branch with a default action enters on a **Ping Key + Left Click** click,
while **Left Click Only** confirms the action between the circles and enters
at or beyond the outer circle. When the two circles coincide, their shared
boundary remains in the deadzone and no inner confirmation ring exists. A pure
action confirms at both ranges only in **Left Click Only**. Back returns one
level immediately between circles, and an explicit Back press ticks no due
dwell and does not cascade. Blank, disabled and reserved targets do nothing.
With hover disabled, radial dwell windows and automatic entry or return stay
inactive, while explicit Back still works. The same gate controls the external
inventory Back hover. A click stops at the opened layer without spending hover
time.

`SpatialSelectorSessionTest`, `NativeSelectorInputTest`,
`NativeSelectorContentTest` and `SelectorToggleLabelsTest` cover the production
facade, input normalization, content bridge and labels. A sensitivity case in
`SpatialSelectorSessionTest` clamps a finite sample whose scaled product
overflows and moves inward immediately on reversal. Its click cases cover a
property click: **Ping Key + Left Click** navigates, while **Left Click Only**
confirms the property action between the circles or navigates at or beyond the
outer circle. A deadzone press reports `ABANDON` while the session stays
active. An abort prevents a later press or release from reviving it.

`SpatialControllerTest` holds the system cursor at a fractional GUI position.
Shifting the view brings the pointer to the stroke and changes a click from
confirmation to navigation without adding a trail. While pointing is paused,
the controller ignores clicks and stays active.

In `SpatialSelectorSessionTest`, a pan puts a stationary cursor beyond the
stroke. A click in the last drawn view, still short of the stroke, returns
`CONFIRM`. A draw from another session does not count. Navigation leaves the
new page unpainted. Aborting clears the recorded view.

These are headless model and session fixtures. They do not open a game screen or
draw an overlay.

## Gesture awareness and Back gestures

`SpatialControllerTest` covers the qualified-turn gate at headless level:

- With gesture awareness enabled, a qualified forward turn opens the focused branch at its retained corner without dwell.
- With gesture awareness disabled, the same turn contributes effective trail travel and restarts the dwell window. Ordinary dwell opens the branch at the pointer.
- The qualified-turn and forward-dwell cases run with gesture awareness both disabled and enabled. The Back exception does not change an ordinary forward branch.
- Back retrace and Back turn both require gesture awareness enabled and the Back exception off. An ordinary radial menu retraces toward its parent anchor, and a row-anchored item or fluid menu retraces toward its selected row. A blocked retrace cannot rearm itself inside a new deadzone.
- Stroke-admitted Back hover remains available under every gesture combination.
- A gesture and a due dwell on the same sample return only one level. A gesture return blocks the same physical action from cascading through the parent Back.

`ClientPingRuntimeInteractionTest` covers the pre-open trajectory with gesture
awareness disabled. The early-open shortcut still opens the root, the complete
trajectory reaches the selector, and ordinary dwell opens the focused branch at
the pointer. Its post-press edit case keeps the held wheel's gesture awareness
frozen until the next press. After that press, the edited value admits the
qualified turn without dwell.

`SpatialSelectorSessionTest` checks that the held mode and effective hover
permission stay frozen when settings change mid-hold. **Ping Key + Left
Click** and **Left Click Only** admit no post-open turns. **Ping Key + Left
Click** with hover off admits no dwell entry while a click still navigates.
The stored Gesture Awareness choice remains intact.

These are headless controller and runtime fixtures. They do not exercise the live
screen or native input.

## Native client interaction runtime

`ClientPingRuntimeInteractionTest` drives the production runtime through headless
world, cursor and clock ports. `ClientPingDispatchReceiptTest`,
`WheelMouseCaptureLifecycleTest`, `WheelMouseCaptureTest` and
`NativeSelectorMixinContractTest` add send receipts and transport-failure
rollback, mouse ownership and the mapped mixin contract. The lifecycle fixture
checks that a reentrant handoff prevents a stale cursor acquisition report. The
ownership contract is
[wheel interaction](../../architecture/picking/wheel.md#mouse-ownership).
`ClientPingRuntimeInteractionTest` also covers the high-contrast preference
frozen into the native paint style at press, with an edited preference observed
on the next hold.

`ClientPingRuntimeInteractionTest` also covers wheel clicks at the runtime
boundary. Only an actually open **Ping Key + Left Click** or **Left Click
Only** wheel claims a click for its own window and calls the conflict hook
once per opening. **Ping Key + Left Click** keeps the opening shortcut,
navigates on clicks and confirms on Ping release. **Left Click Only** confirms
with a click without another capture, and a later Ping release adds nothing.
Navigating and ignored clicks do not confirm. A session returning `ABANDON`
from a deadzone click makes the runtime close the wheel without acting. A
fresh Ping press cancels only a **Left Click Only** wheel still open after
releasing Ping, without recapturing. After a click has already confirmed and
closed the wheel, a later Ping press starts a new interaction instead. A held
Danger candidate uses its own capture. Focus, screen, world and player loss
prevent a later click from committing. Reentrant measurement and validation
let only the outer click act, with one validation and create.

`ClientPingRuntimeInteractionTest` calls the runtime directly to check
[Escape cancellation](../../architecture/picking/wheel.md#escape-cancellation).
These cases bypass GLFW and keyboard dispatch:

- **Opening and window.** The runtime declines Escape while idle, during
  capture, before the first opening frame and after confirmation. Escape from
  another window leaves **Danger** focused. Releasing Ping still confirms it.
- **Ping Key Only.** Escape on **Danger** closes the wheel and Preview without
  validation, creation or removal. The held Ping cannot start another capture
  and releasing it does nothing. A fresh tap creates Attention on a new target.
- **Ping Key + Left Click.** Turning cancellation off during capture still
  lets Escape close the wheel with **Unping** focused and the marker intact.
  The next hold starts with cancellation off.
  The runtime declines Escape even after the setting is turned back on.
  Releasing Ping on **Unping** then requests removal without creating a marker.
- **Left Click Only.** The fixture releases Ping, opens the inventory list,
  selects a row and makes the cursor position unavailable. With both valid
  and invalid input frames, Escape closes Preview without `SELECT` or another
  cursor read. The fixture records a restored mouse grab, cleared system
  cursor state and an unclaimed subsequent click.
- **Precise.** A successful Location result arriving after Escape cannot
  restore the wheel. The next frame and release produce no validation or creation.
- **Virtual hold.** When Escape is the first event past the time slice, it
  clears the compatibility state and Preview. Only the original tap produces
  a validation and a creation.

The runtime fixture also checks [virtual holds](../../architecture/input/long-press-compatibility.md#rapid-click-virtual-hold):

- In **Ping Key + Left Click**, a click exactly at the slice boundary can
  navigate without extending the hold. When the click is the first event
  strictly past the deadline, the pending release resolves on the original
  menu. It can confirm a focused leaf once or close on a pure branch without
  entering it.
- In **Left Click Only**, expiry keeps the wheel open. A render frame at the
  exact slice boundary still qualifies for the hold and advances edge
  scrolling. If a click first observes expiry, it can still navigate the same
  wheel without advancing edge scrolling. If a render frame first observes
  expiry, scrolling continues on that frame. A new Ping press after the deadline
  cancels without recapturing, even when no frame has observed expiry yet.
- A confirming click during a virtual hold in **Left Click Only** ends the
  sequence before physical release. The next tap starts a fresh capture.
  Disabling compatibility at the click boundary aborts the interaction.

The input bridge contract also covers **Wheel Left Click**.
`WheelClickInputTest` checks that attack and a mouse-bound Ping release remain
native until a claim exists. A claimed press swallows its repeats and release.
While held, it masks the matching native key poll for its own window and key,
including consumed Shift and F3 keys, until physical release. A rejected
provisional claim rolls back, and reset cannot strand a consumed press. It also
checks distinct scan-code and key-symbol input, macOS Control-click matching a
right-button binding while tracking the physical left button, and conflict
detection that follows rebinding, rejects unbound mappings and requires the
same primary-key type. For a macOS Control-left press, a claimed Control key
masks the Control modifier even after the wheel closes, while a held unclaimed
opposite Control key still makes it a right click. A test-supplied held-key
probe checks that the filter polls the opposite Control only when exactly one
Control key is claimed for a same-window macOS Control-left press.
When the filter clears the Control modifier, the left click does not match a
right-button binding.

`WheelClickInputTest` supplies the F3 state as a boolean. Only a fresh Escape
key symbol invokes the callback. A matching scan code alone does nothing.
With F3 held, the press passes through even if Escape is bound to Wheel Left
Click. Repeats after F3 comes up cannot start cancellation.

The callback sees Escape masked only in its own window. An accepted press
consumes repeats and release even after the wheel closes or F3 changes.
Another window cannot release it. Rejection removes the mask and lets a
matching binding act once. Acceptance skips that binding. An exception also
removes the mask. After a reset, the bridge consumes late repeats and release
but evaluates a new press even if it missed the previous release.

`NativeSelectorMixinContractTest` checks the client hook targets, the
non-cancellable `KeyMapping` click and state notifications and the cancellable
`InputConstants.isKeyDown` mask shared by re-grab, modifier and debug checks.
The keyboard and mouse hooks must call `WheelClickInput.keyboard` and
`WheelClickInput.mouse`, respectively. Both calls use the five-argument
`(JIIIZ)Z` descriptor. The bytecode check does not evaluate the F3 state,
apply a Mixin transformation or observe live vanilla behavior.
The Common, Forge and NeoForge manifests each register `InputConstantsMixin`,
`KeyMappingMixin` and `WindowMixin` once on the client side.

The test inspects compiled annotations and instructions. It finds
non-cancellable hooks at the start of `onEnter` and the end of `onFocus`.
`WindowMixin` calls the corresponding client handlers without replacing
the GLFW callbacks. An optional hook targets the second return in `onMove`
(`ordinal = 1`). The redirect in `grabMouse` targets only the native call
that can reposition the cursor.

The `setIgnoreFirstMove` hook calls `onMouseDisplayResized`. The test finds
no direct call in that hook to report a capture change or reset the selector's
input baseline. Separate hooks report capture changes at the end of `grabMouse`
and `releaseMouse`.

The mouse-press rewrite targets only the modifiers argument. The wheel hook
anchors at the first window lookup before the macOS flag read. Both the wheel
hook and the vanilla press callback read the modifier slot targeted by the
rewrite.

`PassiveWheelClickMixinTest` invokes the Fabric
registration and reset handlers with a test map. The Attack and movement
entries survive a matching wheel binding. Both `WheelClickMappingTest`
fixtures check that the wheel mapping declines ordinary native lookup.
The Forge fixture exercises the inherited matcher only with the patched
Forge classpath. The NeoForge fixture checks that different modifiers do not
hide a primary-key conflict. Live modifier input, debug shortcuts including
Escape and F3 + Escape, and binding restoration on restart remain
[manual checks](manual-integration.md#wheel-controls).

The runtime fixture injects wheel measurement and presentation failures. It
checks release after interruption, replacement of an interaction during a
callback, scroll ownership during a failed frame read, click-path layout and
window failures, virtual holds and recovery on a later press. It checks
independent recovery reports after successive inventory layout and opening
failures and verifies that a world change clears pending reports.
`ClaimedInputStateTest` checks that repeats of an interrupted key cannot rearm
the hold and that a new key can still take ownership after a rebind.

Exit animation failure and a local row display fallback exercise the distinction
between discarding optional work and aborting an active interaction.

### Virtual pointer ownership

`WheelMouseCaptureLifecycleTest` uses a simulated mouse. On a normal close,
it records one grab and only `DISABLED` cursor mode writes. Pending mouse
movement causes no camera rotation in the simulation. If another owner grabs
and releases the mouse during the handoff, the wheel does not grab it again,
even if the cursor returns to `DISABLED`.

If the window loses focus during the grab attempt, the mouse remains free.
The wheel sets the cursor mode to `NORMAL` once and does not retry the grab
when focus returns. If the grab throws, the original exception propagates.
Cleanup restores `NORMAL` only while the wheel still owns the cursor. The
test records no cleanup writes if the window or cursor mode changes or
another mouse capture notification arrives.

### System cursor position and movement

With [Use System Cursor](../../architecture/picking/wheel.md#system-cursor)
active, `NativeSelectorInputTest` distinguishes position from movement:

- **Position.** The adapter maps the polled position to GUI coordinates using
  the HUD's fractional dimensions. Separate checks verify that the callbacks
  send no movement to the virtual pointer.
- **Delayed movement.** A poll can report a new position before the mouse
  movement callback arrives. The first poll after a matching callback counts
  the move once on the affected axis. A duplicate adds nothing.
- **Interrupted movement.** A page change, resize or cursor reset discards
  pending movement. So do leaving and re-entering the window, an invalid
  position read and an invalid move.
- **Missing samples.** The adapter requires a valid, focused window where the
  wheel owns input and vanilla does not hold the mouse grab. A poll yields a
  sample only if the window reports hover and the position is finite and
  inside its bounds.
- **Dragging outside.** An out-of-bounds or non-finite move pauses pointing
  immediately in the owned window. The adapter keeps ownership. In the case
  without a leave callback, an in-bounds move restores sampling on its own.
- **Re-entry.** A reliable position suffices. With simulated Wayland input,
  opening, re-entry and input resets each require a new move inside the
  window. A resize notification clears pending movement but leaves an
  already reliable position usable. It cannot make a stale position valid.

### System cursor ownership

`WheelMouseCaptureLifecycleTest` starts with a simulated mouse that Minecraft
has grabbed. As the wheel takes control, the test records one release, one
centering request and one read of the actual position. Closing normally
restores the grab once without camera movement. In the Wayland case, the
wheel restores the grab on close without requesting a cursor move at either
transition.

When the platform ignores the centering request, the tests check two cases:

- **Grabbed.** Even without a position callback, vanilla's cached coordinates
  match the actual position after release, not the requested center.
- **Free and outside the window.** The wheel keeps ownership without a usable
  position. It neither retries centering nor grabs the mouse.

An incompatible cursor mode prevents takeover until the wheel closes,
whether the mouse starts free or grabbed. The test records no mode writes or
centering requests. The wheel leaves the grab alone, even if Minecraft grabs
the mouse later while the wheel is still open. The next opening with a
compatible mode succeeds.

If the selector loses control while switching to normal cursor mode, it
cancels centering and gives up its right to restore the grab. The test
interrupts the switch in six ways:

- The game loses focus, opens a screen or changes windows.
- The selector hands off control, the cursor switches to hidden mode or
  another owner grabs the mouse.

After acquisition, losing focus or handing control to a screen also prevents
restoration. If another owner interrupts a read, the wheel returns no
coordinates and does not reclaim the grab.

### System cursor events in the runtime

`ClientPingRuntimeInteractionTest` supplies system cursor positions in
**Left Click Only** and records which pages and choices count as drawn.

#### When the runtime reads the pointer

While capture is pending, the mouse stays grabbed. Releasing Ping before
capture completes leads to a default ping without a cursor read. Turning off
**Use System Cursor** after a later capture starts takes effect on the next
hold.

While the wheel is open and owns input, the runtime polls the pointer on
interaction frames and on accepted clicks and scrolls. Drawing alone does
not poll it.

| Event | What the test observes | Conditions |
| --- | --- | --- |
| Opening and later interaction frames | Focus follows the reported position, including after Ping release. | The window has focus, the input frame is valid and the cursor position is reliable. |
| Click before the first draw | The click cannot open Intent. | The pointer is over Intent. |
| Click after the first draw | The read count increases by one and the click sends Danger. | The reported position has moved from Intent to Danger. |
| Scroll in a Free list | The list moves beneath the new cursor position. | The displayed page and HUD coordinates are still valid. |
| Move callback, snapshot or drawing alone | The read count stays the same. | No interaction frame runs between checks. |
| Click or scroll from another window | The wheel declines the event without polling. | The game window still owns the pointer. |

When the wheel owns a click or scroll but has no usable frame or position,
it consumes the event without selecting or scrolling.

**Virtual holds.** Scrolling exactly at the deadline keeps the hold active.
A click or scroll just past the deadline ends the hold. Expiry alone leaves
the wheel open.

#### Leaving the window and losing focus

- **Window callbacks.** Danger stays focused after both the leave and focus
  callbacks from another window. Leaving the game window clears focus from
  Danger but keeps the session open. Losing window focus aborts it.
- **Radial focus.** A move with `NaN` clears Danger focus immediately in the
  owned window only. An in-bounds move lets a click confirm Danger without
  another entry callback.
- **List edge scrolling.** One case sends window exit and re-entry callbacks
  between frames. The other reports finite coordinates below the window and
  then back inside, without a leave callback. The first frame back preserves
  the scroll position in both cases. The next frame advances it.

#### Panning and resizing

- **Submenu pan.** Before the next draw, clicking the last drawn center
  cancels the wheel even if the submenu has moved.
- **Scale and projection.** After GUI scale increases or decreases, the wheel
  consumes clicks without acting until the next draw. A change in HUD
  projection also blocks scrolling until the next draw, even when the
  rounded GUI dimensions stay the same.
- **Simulated Wayland input.** After an in-bounds move, a resize notification
  for the same window does not poll or require another move. The next frame
  updates the coordinates and a click after the draw sends Danger. If the
  window changes, ownership ends, vanilla reports a grab or the cursor leaves
  before the notification, the click still needs new movement.

#### Preview updates during input

- **Direct row click.** Scrolling moves the list under the latest cursor
  position. Preview then replaces the selected row. A move callback leaves
  the old selection intact. The click sends `SELECT` for the replacement
  with the new baseline and revision.
- **Row menu.** A horizontal scroll applies a narrower layout that moves
  Attention under the old menu center. A click there selects nothing until
  the new layout is drawn. In a separate case, clicking Attention triggers
  a wider layout but still sends Attention with the updated row reference.
- **Removed row.** A scroll that applies the removal closes the row menu
  without scrolling the list. Clicks and scrolls have no effect on the list
  until it is drawn.
- **Return to Details.** After both inventory groups fail, movement from the
  list cannot focus Back. A resize notification discards a second move. Only
  after another move does clicking Back return to the root.

These headless tests do not open a window, read a real pointer, draw pixels
or apply Mixin transformations. For recorded paint and trail checks, see
[rendering verification](rendering.md#selector-overlay-layout-and-frame-rendering).
Configuration and persistence coverage is under
[configuration verification](configuration-ui.md#inventory-and-spatial-selector-configuration).
The native arrow, ownership, centering, Escape cancellation, window exit and
focus recovery, click alignment, Wayland and high-DPI input on macOS remain
[manual checks](manual-integration.md#system-cursor-in-left-click-only).

## Inventory list gestures and navigation

`InventoryGestureTest`, `InventoryListModelTest` and
`SpatialSelectorSessionTest` cover the gesture helper, row model and production
session. Shared-threshold cases distinguish an exact equality landing from a
further actual outward crossing. At equality, the inclusive deadzone applies
with no side intent, and an ordinary row releases. The further crossing
establishes side intent and can enter the selected item's menu on the Forward
side. Overshoot is still discarded on reversal.

`InventoryGestureTest` compares split and batched fractional approaches to the
Back stroke in both orientations. It distinguishes a physical landing from an
equal endpoint after alignment, panel movement or discarded overshoot, and checks
withdrawal on reversal. The same fixture covers the list Back retrace corridor at
the logical midpoint of the Back-side panel edge in both orientations. It covers
the list Back turn's own approach, corner and outbound evidence, including split
outbound samples, net direction, and rejection of screen-edge or raw overshoot
that does not produce a real Back stroke.

In Free, the tests place Forward on each side of the panel. One movement and
two unequal movements both reach the entry stroke, even when it ends at the
screen edge. Stopping just short focuses Forward without opening the menu.
The vertical gesture filter keeps a steep diagonal from adding sideways travel.

`SpatialControllerTest` covers the row-anchored radial item or fluid submenu
retrace toward its row and its parent-row anchor. Its retrace-travel cases also
cover `repositionExternal`, rebase and viewport clipping whose follow-up tiny
input cannot supply travel. Alignment and a blocked gesture cannot release the
shared Back lock. Its external Back cases distinguish focus from a completed side
stroke and check that an item push does not arm freeze protection.

`SpatialSelectorSessionTest` checks that clipping a diagonal at the screen
edge cannot create a retrace or turn, whether the stroke arrives in one
sample or several. In a short list, faster scrolling must not turn a straight
diagonal or a slight withdrawal into a Back gesture. A row change after Back focus
is lost cannot reuse the prior approach bearing. True perpendicular turns use a
split or batched approach. Its list Back cases cover release suppression before
dwell, withdrawal and fresh timing, screen-edge stroke completion and the held
lock across relayout. Turning into the list preserves a genuine Details thaw
without freezing the list. Both off-axis dwell and a short in-corridor retrace
remain available.

`NativeSelectorContentTest` feeds mixed item and fluid packets through the
production content bridge. `SpatialInventoryNavigationIntegrationTest` provides
the headless session and recorded production-paint fixture for list navigation
and painted rows.

`SpatialSelectorSessionTest` checks list entry, empty and degraded states,
row-quality changes, text-only display projections and recovery across logging
profiles. Count-only updates, scrolling and stable frames exercise suppression
without disclosing healthy rows or the contents of display payloads.

The sensitivity cases in `SpatialSelectorSessionTest` distinguish raw fractional
wheel rows and signed unlock travel from scaled pointer Y, and clamped pointer
travel from unspent raw outward travel at the screen edge. They cover list
endpoint clamping and held-return rearming. They also cover direct row release
versus Back focus for edge landings, with same-endpoint batched and split
native-input streams on both sides and at 1×/1.2× sensitivity.

The following tests cover the two [inventory interaction modes](../../architecture/picking/wheel.md#interaction-modes).
See [client configuration](../../config/client.md#spatial-selector-interaction)
for the saved choice and default. In **Ping Key + Left Click** and
**Left Click Only**, the list uses **Free** with
[Back and Intent buttons](../../architecture/picking/wheel.md#inventory-buttons).
**Ping Key Only** keeps both list modes and their side gestures.

### Full Mapping

#### Selection and release

`InventoryListModelTest` checks which row is nearest as the pointer moves
between rows. It covers ties, a window centered on the selection and lists
short enough to fit on one page. `InventoryGestureTest` compares the mouse
and wheel at exact midpoints and just to either side, including after the
view moves. When the wheel stops at a midpoint, splitting the movement into
three unequal parts gives the same pointer position, window and selection.
The lower row wins the tie. The tests also cover both screen edges and
direction changes. They check how far the mouse must move vertically to
unlock the pointer after a wheel step. Even when the Free wheel settings
vary, one wheel step in Full Mapping still moves the pointer by one row.

`NativeSelectorInputTest` reaches both ends at different GUI scales. At both
the minimum mouse speed and the faster full-screen rate, it compares one
movement with several that reach the same midpoint. Releasing there selects
the lower row. Stopping just short from above selects the upper row. Cases
include horizontal panning and a direction change while the wheel lock is
active. At 0.3× pointer sensitivity, the tests check which row is selected
when the movement left after unlocking reaches a midpoint.

Other cases combine a third of a wheel step with vertical mouse movement.
The pointer reaches the same midpoint in either order. When new rows make the
full-screen rate faster than the minimum, the tests check the mouse input
that reaches a midpoint and the nearest representable inputs on either
side. Changing row height partway through unlocking preserves the distance
already traveled.

`SpatialSelectorSessionTest` checks the mode, window position and release
target. It varies pointer sensitivity on short lists, then checks when the
minimum speed takes effect as rows arrive, the view resizes or the row
height changes. It also checks immediate reversal at both ends and how much
mouse travel remains after unlocking. Together with `InventoryEdgeScrollTest`,
it checks that leaving the pointer below the rows does not scroll the list.

#### How the rows settle

`FullMappingMotionTest` checks how the selected row settles after 200 ms
without a change in vertical position. It measures the quarter-row threshold
from the displayed row offset. Just under a quarter of a full row height, the
row eases into place without overshooting. At exactly a quarter and just
above it, the row swings past center and back, less each time. A whole wheel
step that leaves the row centered causes no rebound. If a small wheel step
interrupts the animation, the new glide starts where the rows are drawn.
Reset cancels a glide, a short return to center or a pending rebound.

`SpatialSelectorSessionTest` checks that only a change in mapped position
restarts the wait. It moves a quarter of a row with both the mouse and the
wheel. Settling leaves the logical pointer, selection and window
unchanged. The next wheel step starts at the exact scroll position, including
any fraction of a row.
`SpatialInventoryNavigationIntegrationTest` checks that release uses the
logical position even during the animation. See the
[rendering tests](rendering.md#selector-overlay-layout-and-frame-rendering)
for the comparison between one and five visible slots.

#### Opening the selected row's menu

The [Forward gesture examples](../../architecture/picking/wheel.md#moving-toward-back-or-forward)
show how to measure a turn from the path across the panel edge.

- **Dwell.** Between the deadzone and the stroke, Intent has focus but the
  timer stays idle. With Intent on either side of the panel, reaching the
  stroke starts Entry Dwell. The menu opens at that deadline even when
  Back-Hover Dwell is longer. The pointer lands at the center of the menu.
- **Early entry.** With Gesture Awareness on, `SpatialSelectorSessionTest`
  checks how long Intent must stay focused and how far the mouse must move
  from the corner to open the menu early. A diagonal move that first reaches
  the stroke leaves the list open. The turn must come afterward.
- **Direction.** Neither continuing on the same slope nor reversing
  horizontally opens the menu early. With Intent on
  either side, `InventoryGestureTest` accepts the 120° turn and rejects the
  160° turn. The session also rejects a shallow turn of about 39°.
- **Split movement.** Several short movements can complete a turn. A short
  inward move keeps the corner while Intent stays focused. The pointer's offset
  from the menu center matches the full movement since the corner.
- **Screen edge.** Moving the mouse farther when the pointer stops at the
  edge can complete the stroke for dwell. It cannot supply a missing corner
  or the part of a diagonal beyond the edge. `InventoryGestureTest` checks
  that clipping cannot make a straight path or a horizontal move count as a turn.
- **Interruptions.** If the mouse input baseline resets, the selected row
  changes or the panel layout resets, the player must start a new gesture.
  Revoking the row's last allowed Ping Type removes the Intent title and
  release border. Restoring permission requires a new turn or dwell.
- **Scrolling.** While Intent has focus, scrolling to a different
  position cancels the turn. A full dwell restarts only at or beyond the
  stroke. `NativeSelectorInputTest` checks both effects for a fractional step
  within one row, even without a viewport. A quantity change alone leaves the
  timer running.
- **Release.** `ClientPingRuntimeInteractionTest` changes rows during a
  dwell. Releasing Ping before the new deadline selects the new row. Once
  the menu opens, releasing in its deadzone selects nothing.
- **Content intent off.** Forward is disabled. Horizontal movement stops at
  the panel edge and discards overshoot. Vertical selection, wheel unlock and
  immediate reversal still work.

### Scrolling and row order in Free

`InventoryListModelTest` checks that pointing at a row leaves the window in
place. After initial placement or an automatic adjustment to reveal a row,
new entries can still change the order. Once the player scrolls through a
group, its existing rows keep their order. Scrolling from one group into the
other preserves the order in both. Resetting one group lets new entries
reorder that group alone.

Other cases track which rows remain visible after resizing or reordering.
Moving the whole panel preserves the selected key, the fractional position
and the order. When the model replaces the rows, it first looks for the
selected key, even if that key disappeared briefly. Next it tries a surviving
row in the old order, then the old index within the new bounds. The tests
also check an empty list and the first batch of entries.

`InventoryWheelMotionTest` compares a single wheel movement with smaller
movements reported together or milliseconds apart. It checks how sensitivity
scales the distance on the rising and flat parts of the acceleration curve.
A tiny extra movement still counts. In a sequence that totals half a step,
changing one input by the smallest representable amount puts the total on
the corresponding side of the boundary.

Sensitivity applies once. Only travel in the same direction during the last
120 ms contributes to acceleration. Earlier travel still counts toward the
distance scrolled. Cases include pauses, reversals, reaching an endpoint, a
clock moving backwards and elapsed times too large to represent. An extreme
input reaches the limit after scaling without distorting later steps.

`InventoryGestureTest` compares lists with and without hidden rows. The wheel
moves the list under the pointer, which can still move freely in both axes.
Back focus suppresses wheel input but preserves the recent scroll history.
Repositioning the pointer for a new origin or reopening the list clears that
history. The tests reverse at each end after a large step and check that
non-finite inputs leave no movement for a later frame.

`InventoryEdgeScrollTest` compares list positions at known times:

- **Position.** At the top and bottom boundaries the list stays still. Moving
  even a fraction of a pixel beyond either boundary starts scrolling. The
  tests include a panel flush with the screen edge, empty and short lists,
  and a window that shows just one row. At the end of a list, adding a row
  lets scrolling resume without another mouse movement.
- **Speed.** The tests sample the constant speed near the rows and the linear
  increase toward the screen edge. They check the speed at the edge for short
  lists and several rows of movement per frame on long lists. A new item or
  fluid counts toward the combined total on the next frame. Moving the panel
  changes the distance to the edge without changing the distance scrolled.
- **Input.** Changing the edge rate scales the whole curve. At the same
  pointer height, changing pointer sensitivity or splitting mouse events
  gives the same result. Cases combine sideways movement, movement toward the
  list and wheel input. Back focus still permits automatic scrolling. Crossing
  from items into fluids fixes the order of both groups without selecting a row.
- **Timing.** The cases compare fractional rates at different frame rates.
  They cover the first millisecond, the 50 ms cap and the frame after a stall.
  Duplicate, reversed, overflowing or premature timestamps add no movement.
  Returning to row height, changing direction, cancelling or losing the view
  clears elapsed time. Time spent at an endpoint cannot build up into a jump.

### Selecting and releasing in Free

`FreeInventorySessionIntegrationTest` opens the list from Details, moves the
pointer, enters row menus and checks what the session sends on release:

- **Entry.** An empty list offers no target or row menu. When rows arrive,
  the pointer starts at the center of the measured panel or on the nearest
  row. Earlier movement toward either side cannot complete a new gesture.
- **Position.** The row below a boundary wins even when the mouse reports
  several smaller movements or the GUI scale changes. The tests follow the
  pointer's position within the row through growth, panning and resizing.
  Enlarging the panel can bring a row under a stationary pointer. If a resize
  pushes the pointer off screen, moving the mouse takes control back.
- **Restoring the viewport.** The screen edge pushes the pointer off a row.
  When the viewport has room again, the pointer returns to its old height
  if only the quantity changed. It stays put if the entry moved or another
  took its place. When fewer rows fit, the pointer stays a quarter of the
  way down the retained row and scrolling stays idle.
- **Wheel input.** With acceleration on, the tests compare three steps sent
  together with the same input split into uneven amounts at the same instant.
  Both put a row boundary exactly under the pointer and select the lower row
  on release. Other cases use hand-edited sensitivities to stop just short
  of a boundary or reach it exactly. One crosses it with a tiny wheel movement.
- **Outside a row.** Releasing over the header, footer, either side or the
  strip reserved for the scrollbar sends nothing. Entering that strip from
  the header or scrolling while over it cannot select a row. A sideways
  gesture from a row can cross the strip to open its menu. Crossing the strip
  adds no distance to the Forward gesture.
- **Partial rows.** Releasing Ping before the first animation frame lets the
  session submit the partly visible row. With the pointer still, the row
  comes fully into view in 200 ms. A release after the reveal selects the same
  row. Moving off it stops the motion. Turning
  the wheel makes the session check the new position. Opening a menu finishes
  the movement so the menu can use the row's final center. The tests also
  complete Forward at the screen edge, where the pointer cannot move farther.
- **Reduced motion.** Showing the whole row immediately gives the same
  selection whether a wheel step arrives all at once or in pieces. Appending
  a row below the visible window between those pieces gives the same result.
  After a pause, reversal, pointer movement or input reset, the next step
  starts from the displayed position. Other cases resize the panel, shrink
  or reorder the list and replace a row. At the end of the list, new entries
  let scrolling continue from the last visible position.
- **Menus.** The tests vary Back focus, gestures, dwell and content intent
  separately. Shrinking the panel with a menu open keeps its row in view.
  Back returns to the row's center without starting automatic scrolling.
  Other cases change the row order, permissions or reference. Removing a
  menu and restoring the same key cannot revive an old action. An automatic
  return to Details cannot select a parent choice while the intended pointer
  position is off screen. At 3× GUI scale, moving toward Forward in one
  mouse event or two opens the same row's menu. Stopping just short leaves
  the pointer outside the rows, so releasing Ping selects nothing.

The session tests also move the pointer above and below the rows at different
horizontal positions. Scrolling works over the header and footer and beyond
either side, starting from the fractional position left by the wheel.
Another case starts with automatic scrolling for the same length of time at
three frame rates. One wheel step then lands on the same boundary in all
three runs, and releasing Ping selects the same row.

### Free with inventory buttons

`FreeInventorySessionIntegrationTest` covers **Ping Key + Left Click** and
**Left Click Only**, which both use **Free** with **Back** and **Intent**
buttons. Both modes put Back on the left and support click navigation. The
[runtime tests](#preview-updates-and-input-ownership) cover changes to the
panel during a click or release.

- **Rows and confirmation.** Row boundaries keep the Free half-open rule
  through fractional wheel steps. A row click requests confirmation only in
  **Left Click Only** and never confirms in **Ping Key + Left Click**.
  Confirmation remains a session signal, and the release intent carries the
  row's latest authorized reference and annotation. A clicked Ping Type choice
  keeps that click's choice through a refresh and relayout. The later result
  uses the clicked choice when it is still allowed or submits nothing when
  revoked, regardless of a different leaf now under the pointer.
- **Back and Intent.** Back sits outside the left panel edge and returns one
  level, including from an empty list whose parent is on the right. With
  content intent enabled, Intent sits right of the exposed part of a pointed
  or departed row. A direct move or a move across the gutter reaches it without
  hitting the row or gutter. Clicking either button navigates once, and a row
  menu return keeps the same row.
- **Hover and freshness.** In **Ping Key + Left Click** with **Allow Hover to
  Open Submenus** on, Back and Intent use their own dwell windows. Wheel input
  restarts the Back dwell. Automatic edge scrolling over Back clears its dwell
  progress while keeping Back focused, so the old deadline does not complete
  during scrolling. When the pointer leaves the edge-scroll band but stays on
  Back, a fresh dwell returns one level after its full interval. In **Left
  Click Only**, or in **Ping Key + Left Click** with the switch off, dwell
  does not enter or return. Intent needs fresh row contact. Scrolling,
  including automatic edge scrolling under a clipped Intent button, clears
  the Intent candidate and its dwell. Revocation clears it too, hover does
  not transfer to a replacement row, and restoring permission does not revive
  the cleared hover. Without content intent, Intent is absent and row
  confirmation uses only the authorized Attention annotation.
- **Partial rows and side movement.** A clipped row's button opens at its
  exposed anchor without selecting an adjacent row, and the row menu keeps its
  window and parent anchor. Crossing either panel edge starts no side gesture,
  turn or wheel lock. Wheel input remains active over buttons and clears the
  prior Intent candidate.

### Preview updates and input ownership

`NativeSelectorContentTest` inserts an item while the pointer rests on a
fluid and checks the baseline and revision sent on release. If an item
disappears, a fluid with the same opaque key becomes the target only when
the pointer reaches it. The tests also remove a selected item and check
which authorized entry remains. Resetting one group preserves selection,
order and permissions in the other. Browsing a completed Preview keeps its
request and uses the latest authorized reference.

The [configuration tests](configuration-ui.md#inventory-and-spatial-selector-configuration)
check that a settings snapshot keeps the chosen interaction mode after an edit.

`ClientPingRuntimeInteractionTest` checks several event sequences:

- **First rows and widening.** The pointer reaches Back on an empty list.
  The next input applies the first batch of rows. Clicking in **Left Click
  Only** still returns one level. Releasing Ping in **Ping Key + Left Click**
  closes without selecting a row. Other cases widen the panel over the
  scrollbar gutter, the gap beside the panel or the Intent button during that
  input. None submits a row. In **Left Click Only**, a valid Intent click
  opens the original row's menu. If the refresh removes that row, the list
  stays open.
- **Press and release.** In Free, the current hold keeps its pointer
  sensitivity, wheel settings and edge scroll rate after an edit. The next
  hold uses the new scrolling settings. A release can select a replacement
  row under a stationary pointer using its new reference.
  If inventory access ends, release closes the list without a parent action.
  In Full Mapping, a first batch that arrives just before release cannot
  supply a selection before the next update.
- **Free row menus.** Request has focus when the player releases Ping. A
  Preview update widens the panel and moves Attention under the pointer.
  If the row still allows Request, the client sends Request with the new
  reference. Otherwise it sends nothing. If an earlier frame already moved
  focus to Attention, the client sends Attention on release. Releasing at
  the center selects nothing. Another case releases Ping over Back before
  its timer finishes. If Preview removes the row on release, the client
  closes the list without sending `SELECT` for the row under the pointer.
- **Frames.** In Free, the tests check when completed Preview updates take
  effect: on mouse movement, on wheel input and on the next interaction frame.
  Input outside inventory defers the update until the next
  interaction frame. Only that frame advances edge scrolling. Applying an
  update, taking a snapshot or drawing the list adds no movement. When a batch
  arrives during a resize, the tests check that the panel is measured once
  and retains its fractional scroll position.
- **Free with inventory buttons and Preview.** In **Ping Key + Left Click**, a
  list click leaves selection and validation to Ping release. A released
  **Left Click Only** wheel keeps the same Preview, content fence, input
  ownership and preview channel. Scrolling changes the selected row, and a
  click submits its latest refreshed reference before closing once. Clicking a
  row menu whose row disappeared during refresh cannot select the underlying
  list row.
- **Long-press compatibility.** Automatic scrolling continues when a virtual
  hold absorbs a physical press or release. With Inventory focused in
  **Ping Key + Left Click**, a click that first detects expiry cannot enter
  the list and submit its center row on the next frame.

`NativeSelectorInputTest` passes successive window coordinates to the input
adapter. It checks that only the owner receives motion and wheel input, and
that the adapter converts wheel units once. Fractional movements can complete
one return to the parent. Alternating movements restore the original pointer
and selection without adding a trail or starting dwell.

At 3× GUI scale, the tests move the mouse 195 pixels in one jump and then
repeat the move one pixel at a time. Both runs reach the same row boundary
and select the lower row on release. Other cases split the motion into two
unequal steps that cross or stop at the selector's logical `Y = 0`. A separate
test reverses direction at the screen edge and changes the GUI scale. Moving
the pointer to the closest representable position above the boundary selects
the upper row. At 0.3× sensitivity, a single movement and two unequal movements
both put the pointer exactly on a row boundary in Free.

`FreeInventorySessionIntegrationTest` sends half a wheel step through the
native adapter in both modes. It splits the same 60 wheel ticks across 1,
2, 3 or 60 callbacks in the same millisecond, including uneven splits. The
tests compare the window and the reference chosen on release. In Free they
also let the list finish revealing a partial row. Three equal movements
8 ms apart reach the same half step in each mode. Free repeats the check
with acceleration enabled. At 0.75× wheel sensitivity, scrolling back half
a row from the bottom puts the lower row's top edge under the pointer.
Releasing Ping selects that row even when the acceleration history expires
between movements.

The input and runtime tests interrupt mouse ownership during a callback and
between frames. Only an active Free list with mouse input can advance edge
scrolling. When input returns, the first frame resets the clock. The next
frame scrolls at the stationary pointer's height, excluding time away. The
first mouse position sets a new baseline. The next movement uses the current
GUI scale. These cases cover resizing, focus changes, reopening, explicit
reset and the cursor entering the window during a handoff. If the same owner
keeps control, cursor entry preserves the previous position. The first
sample after a resize notification leaves the virtual pointer in place.

These tests inspect session state, outgoing actions and recorded drawing
commands. See [manual checks](manual-integration.md#inventory-page-interaction)
for a running client.

### System cursor in Free lists and row menus

`FreeInventorySessionIntegrationTest` checks session state and selection.
For packets, see [Preview updates during input](#preview-updates-during-input).

- **Item order.** Vertical mouse movement freezes the order. Panning does
  not. The delayed callback test covers `ITEM` only. The poll precedes the
  callback and Preview merges rows before the next poll. A new high-count
  item sorts last if items were present during the move and first otherwise.
- **Intent.** Moving right across the scrollbar keeps Intent tied to the
  original row whether the poll or callback arrives first. A pan cannot
  complete the crossing. On a direct move to Intent, a click before the
  callback does nothing. A click afterward opens the menu unless scrolling,
  row removal or temporary loss of permission interrupted the move.
- **Pause and resize.** Pausing clears row and button focus and stops wheel
  and edge scrolling. Time away adds no movement. Neither the first batch
  while paused nor a later resize selects a row. More rows can arrive under
  the stationary cursor.
- **Row menu and Back.** Opening the menu leaves the pointer at Intent.
  Back returns to the same row without centering the pointer on it. A draw
  from the previous visit does not count for the returned list.
- **Replacement.** On the same list page, a direct click confirms the
  replacement row. An Intent press cannot transfer to it. Removing the row
  while its menu is open blocks input until the returned list is drawn.
- **Before a click.** Moving the menu, reordering choices or removing a choice
  blocks input before the next draw. The first two cases also check that
  drawing the menu restores input. The session still accepts input after a
  focus change or a row update that preserves the menu layout.
- **During a click.** Preview refreshes and the menu moves while the session
  handles a click on Request. If the row still allows Request, the session
  keeps that choice with the updated row reference. Otherwise the click
  yields no action.
- **Automatic return to Details.** A pan leaves the property unfocused.
  After pointing pauses and resumes at the same position, the session ignores
  a click. A vertical move then lets a click confirm the property.

These headless sessions do not draw the native arrow. See the
[system cursor checks](manual-integration.md#system-cursor-in-left-click-only)
for a running client.

## Double-click Danger

`LookInputTrackerTest` covers the signed look-sample model, generation fences,
pixel conversion and 3D angles. `RapidDangerControllerTest` covers the Danger
controller's first-create, pending-tap, adjacent-window, angle-tolerance,
look-generation and live-compatibility cases. `ClientPingRuntimeInteractionTest`
adds the runtime paths, and `NativeSelectorMixinContractTest` covers the
look-input hooks at contract level.

Configuration, catalog, option-codec and locale coverage is under
[configuration verification](configuration-ui.md#double-click-danger-configuration).
These are headless fixtures.
