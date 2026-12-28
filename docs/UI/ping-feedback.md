# Ping interaction feedback

This page describes local warnings, failures and server rejections that
produce a notice. Other outcomes are silent or debug-only.
Rejection outcomes themselves are owned by
[target validation](../architecture/authority/target_validation.md).
New-marker receipt sound/chat and receipt de-duplication remain owned by
[names and chat](../architecture/rendering/names_chat.md).

## Wheel binding conflict

Each time the wheel [actually opens](../architecture/picking/capture.md#baseline-release-and-actual-wheel-opening)
in either [click mode](../architecture/picking/wheel.md#opening-and-selection),
the client compares **Ping** and **Wheel Left Click**, ignoring modifiers.
If both are bound to the same physical key or mouse button, the player sees
one red warning in local chat. The client leaves both bindings unchanged.

The localized line keeps the prefix `[Ping for It]`. In English it reads:

> [Ping for It] Ping and Wheel Left Click are bound to the same key. This may cause unexpected behavior.

In Simplified Chinese it reads:

> [Ping for It] Ping键和轮盘左键被绑定到相同按键。这可能导致意料之外的行为。

## Local pre-commit target loss

When the captured target is invalid before commit, the interaction creates no
marker and immediately shows the local player the invalid-target chat line.

- For a short press, this is the point at which the press would commit its
  create.
- For the wheel, this is the point at which a chosen sector would commit its
  create.

A missing, dead, or cross-dimension entity, or a block replaced by a different
block type at commit, triggers this local error. Same-type block-state changes
are not an error. Cancellation is not equivalent to target-loss submission:
activating the wheel's downward
[Cancel Marker action](../architecture/picking/wheel.md#cancel-marker-selection)
does not create a marker and does not raise this message.

This local check is a client-side guard. It does not supersede authoritative
server validation.

## Server responses and silent outcomes

A server `TARGET_GONE` rejection shows the invalid-target line only for the
latest **actually dispatched** authoritative create request. Older or unknown
request responses and all other rejection reasons are debug-only. A
courtesy-throttled create is not sent and is not recorded as dispatched, so it
cannot produce that server-response line. Its separate local notice is
[below](#courtesy-cooldown-notice). The courtesy gate and its dispatch boundary
are owned by [rate policy](../architecture/config/rate-limit.md).

Cancel with no eligible own marker, stale removal, invalid removal, and
unauthorized removal are silent no-ops or rejections. A local dismissal of the
owner's own authoritatively expired display is also silent. Their selection and
authorization rules are owned by
[wheel](../architecture/picking/wheel.md) and
[target validation](../architecture/authority/target_validation.md).

## Courtesy cooldown notice

A committed ordinary create that the client courtesy gate rejects shows one
local cooldown notice for that attempt. The gate drops the commit. Its send,
dispatch-tracking, queueing and retry outcomes are owned by
[rate policy](../architecture/config/rate-limit.md#create-only-dispatch-boundary).

The notice uses the existing `[ping for it] ` prefix and the shared `#FF5555`
local failure color. Its English message is `Ping is on cooldown...`. It follows
the configured local placement. The `cooldownFeedback` field, its legal values,
and its `null` or unknown-value fallback are catalogued in
[client configuration](../config/client.md#persisted-field-catalogue).
`HIDDEN` suppresses only this notice.

The inventory tracking-creation failure line remains separate and is not
affected by this preference. That line and its trigger are owned by
[inventory tracking creation failure](#inventory-tracking-creation-failure).

The dropped commit keeps its existing `DEBUG` `reason=courtesy-throttled`
diagnostic with `sent=false`. Reporting admission and disclosure are owned by
[diagnostics and logging](../architecture/logging.md).

## Inventory tracking creation failure

The client shows one chat line if it refuses an inventory selection before
sending it, if the local rate limit blocks it, or if the send fails. A server
rejection triggers the same notice only when it matches a pending selection.
If the server [silently ignores `SELECT`](../architecture/network/protocol.md#selecting-an-entry-and-receiving-the-outcome),
there is no rejection to display.

The line uses the literal `[pingforit] ` prefix from its own language template,
followed by the localized failure message and cause. It uses the same `#FF5555`
color as other local errors. The ordinary prefix is `[ping for it] `.

Duplicate or replayed outcomes do not repeat the line. The client never
automatically resends the selection. See [inventory](../architecture/presentation/inventory.md#selection-outcome-and-tracking-creation-failure)
for the possible outcomes and causes.

A creation that stored its marker but later failed to publish is a committed
creation, not a creation failure, and does not show this line. The presentation
`CREATE` rejection rules above remain separate.

## Wheel interruption

Only a preparation failure that interrupts the
[active wheel](../architecture/picking/wheel.md#native-selector-presentation)
triggers a localized red `[ping for it]` line in the affected player's chat.
It appears at most once per game launch. Recovery, changing worlds and
reconnecting do not renew the notice. It identifies the exception by type,
says that the wheel cannot be displayed and the mod may be unstable, and
points to the log. It includes no exception message, stack trace or claim about
the player's selection.

The notice is independent of diagnostic admission and disclosure.

## Presentation

The invalid-target feedback appears in the local player's **chat**.

The confirmed product color is RGB `#FF5555` (the production raw integer is
`0xFF5555`).

Its visible text begins with the exact marker `[ping for it]`, and that
marker is also supplied as a language resource.
