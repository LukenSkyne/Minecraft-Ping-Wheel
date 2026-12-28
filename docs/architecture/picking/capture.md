# Press-time capture and target locking

Aim at a chest, press Ping, then look away. A tap still targets the chest.
Holding the key can open the wheel, but opening it does not change the
ordinary target. Only [Precise](#precise-live-candidate-capture) looks for
new candidates while you use the wheel.

- [What the press locks](#ordinary-and-asynchronous-capture)
- [What happens if you release before or after the wheel opens](#baseline-release-and-actual-wheel-opening)
- [What interrupts a pending action](#interaction-lifecycle-aborts)
- [Compatibility mode](#compatibility-interface) and [repeated taps](#repeated-short-press-derivation)

## Ordinary and asynchronous capture

An ordinary physical press starts capture immediately. The client locks
different parts of the interaction at three points:

1. **Key down:** Save the aiming ray. Apply the
   [Cancel Marker rules](wheel.md#cancel-marker-selection) once to that ray
   and keep the chosen Marker ID or an empty result. This does not remove a
   marker or sample the ordinary targeting settings.
2. **Capture start:** Read the range and copy the target-selection settings
   into an immutable [selection policy](selection_policy.md) for the ray.
   Only [long-press compatibility](../input/long-press-compatibility.md) can
   defer a fresh press. It defines which physical press supplies the aim and
   cancellation choice on each path.
3. **Snapshot ready:** Resolve the Target Type under the
   [catalog matching rules](../identity/catalogs.md). Keep that Target and
   Target Type for the rest of the interaction.

Synchronous capture completes all three steps immediately. An asynchronous
trace such as Distant Horizons starts at the same press but can finish in a
callback after release. While capture is pending, the interaction owns its
token until completion, replacement or abort. Each fresh ordinary press
atomically replaces the token. Only one interaction can own it at a time, so
an older callback cannot publish into a newer interaction.

Moving the camera, moving the target or bringing another entity under the
crosshair cannot redirect a short press, Danger, Intent, Details or Cancel.
Neither releasing Ping nor confirming a choice samples the camera again
or casts a new selection ray.

### Block hit faces

Each concrete block hit keeps its own observed face, even when the same press
produces several candidates. The face is context for
[inventory reads](../presentation/inventory.md#provider-layer-and-safety),
not part of the Target or Marker identity.

| Capture result | Face to retain |
| --- | --- |
| Ordinary block hit | The actual hit direction in world space. |
| Provider-confirmed external block | The native face in the provider's local coordinates. Never transform it to world space or infer one from a synthetic miss, an inside hit or an unobserved containment contact. |
| Miss or fallback Location | None. Ignore the arbitrary direction on a miss. |

Resolution keeps the face only if it preserves the exact binding used to read
the block. For an external block this includes the opaque provider locator.
Two candidates that compare equal as targets cannot share a face on that
basis alone.

## Precise live candidate capture

When you enter Precise, the client immediately casts a ray from the current
camera position and direction. It repeats the cast at the configured
[capture period](../../config/client.md#spatial-selector-interaction) in
client ticks, not render frames. Leaving the branch pauses refreshes.
Each cast uses the [selection policy](selection_policy.md#raycast-use-and-blacklist-boundary)
and [finite range](range.md#selector-candidate-supplements) frozen for the
hold. Edits take effect on the next hold.

Within that segment, Precise uses the native and provider
[picking paths](local_geometry.md). It sets no fixed limit on block reads,
entity visits, provider calls or native shape boxes examined.

### Which candidate a slot can offer

Each fixed Target Type has room for one certified candidate. The nearest
eligible hit wins by actual distance from the live ray's origin. A more
specific type claims its identity first. A broader type skips that identity
and can take the next nearest hit instead.

An entity scan or a scan of blocks and their providers can certify its slots
only if it [finishes](local_geometry.md#traversal-completion-and-incomplete-attempts).
Certification concerns picking, not eligibility for block display or outlines.

| State of the refresh | What the slot offers |
| --- | --- |
| Pending | Keep the last certified candidate selectable. Without one, disable the leaf. |
| Complete with an eligible hit | Offer the winning candidate. |
| Complete with no eligible hit left | Mark the slot missing and disable the leaf. |
| Incomplete category scan | Disable that category's leaves even if the ordinary trace hit a matching target. |

Publishing a candidate and drawing it are separate steps. See
[Precise on the wheel](wheel.md#precise) for which version a player can confirm.

### Location and asynchronous results

The client derives Location rather than scanning for it. For a concrete
target it uses the retained world-space contact. A nearer observed contact
on the same target can refine that point. On a native miss the fallback is
that cast's miss endpoint.

When Distant Horizons can trace a miss, the client publishes the native
categories first. Location completes independently, using the ray that
started that request. A final missing or incomplete result disables the
Location leaf.

The client checks the generation of every live capture before publishing it.
A stale callback cannot update the live candidates, change the ordinary
capture or affect another interaction. A newer native scan alone does not
invalidate a pending Location if it has not yet been replaced.

### Evidence and identity

- Every certified candidate needs a trusted world comparison point. Without
  one, a native block hit supplies no Location and cannot yield a certified
  capture. See [native hit comparison](local_geometry.md#distance-and-native-local-shapes).
- Entities use the same canonical locator as ordinary capture, including the
  [experience-orb runtime ID and multipart rules](../identity/target_model.md#ordinary-identities-and-lifecycle).
- For an external block, the provider must establish equivalence within the
  capture. The client never invents a server materialization ID. See
  [Sable](../../integrations/sable.md#supplemental-transformed-behind-discovery)
  for finding transformed blocks behind obstructions or after a native miss.
- If the [geometry owner](local_geometry.md) reports no exact hit, the scan
  cannot fall back to the candidate's coarse bounds.

## Baseline release and actual wheel opening

When capture starts, the client fixes the effective long-press threshold and
the [spatial selector settings](../../config/client.md#spatial-selector-interaction)
for this hold. It measures the hold from the original key press, even if
[compatibility mode](../input/long-press-compatibility.md#pending-first-capture-deferred-fresh-press)
delayed capture. A [long press or optional gesture](../input/long-press.md)
makes the wheel **eligible** to open. It **opens** only on a render frame
when all of the following are true:

- The interaction still owns the current token and the key is still held.
- Capture is ready.
- The viewport is valid.

Even a long hold can end before the wheel opens. Follow the branches below
for an ordinary release while this interaction still owns its token.

```mermaid
flowchart TD
    accTitle: Baseline release and actual wheel opening
    accDescr: An open wheel handles the release. Otherwise the client requests the default ping once capture is ready. Aborting or replacing the interaction discards a pending release.

    open{"Wheel open at release?"} -->|"Yes"| wheel["Use wheel release rules"]
    open -->|"No"| ready{"Capture ready?"}
    ready -->|"Yes"| ping["Request the default ping"]
    ready -->|"No"| wait["Remember this release"]
    wait -->|"This capture completes"| ping
    wait -->|"Aborted or replaced first"| discard["Discard the release"]
```

Before the wheel opens, an ordinary release requests one ping using the
captured Target Type's default Ping Type. A qualifying
[double-click Danger](../input/double-click-danger.md) tap requests `danger`
instead. A late capture cannot open the wheel after release or abort.

Whether a hold or a gesture opens the wheel, it keeps the ordinary ray,
target and Target Type. The [wheel control mode](wheel.md#opening-and-selection)
determines whether releasing Ping ends the interaction or leaves the wheel
open.

## Interaction lifecycle aborts

An abort is not a release. The client abandons the interaction on input reset,
loss of focus, a detected screen transition, a change of level instance or
dimension, a disconnect, or loss of the world or player. On focus loss,
`KeyMapping.releaseAll` aborts **before** delivering synthetic key releases.
Aborting a baseline also discards its compatibility sequence.

The client invalidates the capture token **before** clearing ownership, the
pending ray and selection, and the Ping hold state. A late callback cannot
revive the action. Aborting neither creates a ping nor cancels a marker. It
leaves unrelated marker stores alone and cannot retract a packet already
handed to the sender. For GUI suppression of target-selection toggles, see
[selection policy](selection_policy.md#toggle-input-and-attempted-persistence).

## Compatibility interface

[Long-press compatibility](../input/long-press-compatibility.md) decides when
rapid or deferred presses can start a new baseline after local dispatch and
when to treat the key as held. Each new baseline gets its own token and
follows the same capture and wheel-opening rules.

Coverage and remaining input-lifecycle scenarios are inventoried in
[verification](../../testing/verification/interaction.md#capture-wheel-and-cancellation).

## Repeated short-press derivation

[Double-click Danger](../input/double-click-danger.md) reuses the first
tap's capture for qualifying repeats, including taps that wait for that
capture. Each `danger` request has its own token and dispatch outcome. Reuse
does not defer a fresh capture or select another target.

## Integration and authority boundaries

Each ray takes one immutable snapshot of [entity geometry owners](local_geometry.md).
An exact Create hit remains an `EntityHitResult`. A native block hit can go
to Sable, and a native miss can go to Distant Horizons. See
[Sable](../../integrations/sable.md#transformed-entity-frames-and-frozen-block-proof)
for external block capture and the proof retained with it.

[Entity-local picking](local_geometry.md#distance-and-native-local-shapes)
keeps the native hit separate from the trusted point used for comparison in
world space. If an ordinary fallback Location lacks a trusted point, the
interaction is invalid. The client never substitutes plot coordinates.

Copied local detail belongs only to the matching entity. It does not identify
a constituent for the server. See [capture range](range.md) for client and
server limits, [target validation](../authority/target_validation.md) for
creation checks and [D0005](../../decisions/D0005-press-time-capture.md) for
the timing rationale.
