# Double-click Danger

Tap Ping again quickly without turning too far to request a `danger` ping on
the first tap's target. Each qualifying tap requests another ordinary ping
rather than changing the first marker. The client recognizes the gesture
locally. See
[client configuration](../../config/client.md#press-wheel-and-cancellation-interaction)
for the two preferences and the
[configuration UI](../../UI/settings-screen.md#input-interaction-controls)
for their controls.

## Ordinary first short press

The first tap never waits for a repeat. If no wheel actually opened, the
[ordinary release rule](../picking/capture.md#baseline-release-and-actual-wheel-opening)
requests the default Ping Type as soon as capture is ready. This applies even
if the press lasted long enough to open the wheel. The gesture never replaces
that first action with `danger`.

## Adjacent-press qualification

Each later physical press must pass both checks:

| Check | Measure from | Qualifies when |
| --- | --- | --- |
| Time between key-down events | Previous qualifying press | The gap is **at most** the configured window. |
| Turn angle | First press in the sequence | The turn is **strictly less than** the configured tolerance. |

For a third tap, compare the time with the second tap but the angle with the
first. The sequence can continue beyond a pair. A zero tolerance disables the
gesture even if the ray never moves. Both settings are bounded. See the
[client configuration](../../config/client.md#press-wheel-and-cancellation-interaction)
catalogue for their keys and meanings.

## Capture, identity and dispatch

Each qualifying tap reuses the first [capture](../picking/capture.md): its
ray, target and resolved Target Type. The client issues one ordinary `danger`
request with a fresh interaction token and request identity. It never casts
another ray to choose the tap's target.

The resolved Target Type must allow `danger` as a whole-marker Ping Type under
the [catalogs](../identity/catalogs.md#target-type-resolution-and-fixed-order).
There is no substitute type, and the gesture grants no extra property or item
permissions.

Each request goes through its own local and server validation and courtesy
rate check. Marker ID assignment, arrival order, expiry, audience, chat and
sound feedback, and same-target winner selection apply independently. The
gesture needs no new packet format, server operation or feedback event.

## Active mouse input

Only gameplay mouse callbacks with the mouse grabbed and the window focused
contribute to the angle. The client converts each sample to degrees using the
vanilla sensitivity, spyglass and invert options in effect when it arrives.
It skips camera smoothing. Signed yaw and pitch combine into one net turn, so
an out-and-back movement cancels. Apply that turn to the first press ray and
measure the three-dimensional angle between the original and resulting rays.

Smoothed camera residuals, camera motion applied directly by another mod, input
while a GUI is open or the selector owns the mouse, an unfocused window, and
vanilla's ignored initial callback contribute nothing. Observing this input
neither consumes nor alters it, and normal camera look continues unchanged.

The gesture therefore depends on the ordinary mouse-handler route. A mod that
fakes cursor positions or bypasses that route is not guaranteed to compose with
it.

## Short release, wheel and pending first capture

If a qualifying press opens a wheel, that wheel alone handles the selection.
It uses the later press's own time, ray and Cancel Marker choice under
[ordinary capture](../picking/capture.md#ordinary-and-asynchronous-capture).
The client never replays that press. If no wheel opens, the release counts
as a tap even if the player held the key past the threshold.

The first tap's default request must reach the sender before any dependent
`danger` request can go out. The client need not wait for server confirmation.

| First tap | What happens to qualifying later taps |
| --- | --- |
| Capture still pending | Keep a bounded count for this sequence only. The bound limits storage, not the number of taps allowed in play. |
| Default request dispatched locally | Submit the taps one at a time. A later server rejection of the first request cannot undo a submission. |
| Aborted, superseded or otherwise ended without dispatch | Discard the dependent taps without retrying. |

A press that fails either check starts an ordinary fresh interaction. If it
replaces the first interaction's token, the first capture and its pending taps
become stale together. Only [long-press compatibility](long-press-compatibility.md)
can defer a fresh press.

## Compatibility and input priority

Long-press compatibility and this gesture are mutually exclusive. See
[mode changes](long-press-compatibility.md#observed-mode-and-slice) for when
the client clears recognition or aborts an interaction. The persisted angle
stays at zero while compatibility is enabled. See
[client configuration](../../config/client.md#press-wheel-and-cancellation-interaction)
and [configuration revisioning](../config/revisioning.md#same-version-shape-normalization).

Interaction lifecycle aborts still take precedence over every sequence state.
The Ping press that cancels an open [Left Click Only wheel](../picking/wheel.md#opening-and-selection)
does not start or extend a tap sequence.

## Verification boundary

See the [Double-click Danger tests](../../testing/verification/interaction.md#double-click-danger)
and [configuration tests](../../testing/verification/configuration-ui.md#double-click-danger-configuration).
