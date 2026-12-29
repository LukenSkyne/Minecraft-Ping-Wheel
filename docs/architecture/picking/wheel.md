# Wheel interaction and cancellation

Hold Ping to open the wheel. With the default **Ping Key Only** controls,
move toward a branch and pause at or beyond the outer circle to
[enter a submenu](#headless-spatial-menu-model). Release Ping on a choice
to use it or in the center to exit without acting. To remove a marker,
choose **Unping** instead.

- [Opening and selection](#opening-and-selection) · [Root choices](#root-choices) · [Releasing Ping](#radial-release-result) · [Clicking a sector](#radial-clicks) · [Escape cancellation](#escape-cancellation)
- [Entering a submenu](#headless-spatial-menu-model) · [Intent](#intent) · [Precise](#precise) · [Details](#details) · [Target-selection settings](#target-selection-settings)
- [Inventory list](#inventory-list) · [Back and Intent buttons](#inventory-buttons)
- [Unping](#cancel-marker-selection) · [Returning with Back](#back-hover-return-state)
- [Appearance](#native-selector-presentation) · [Menu placement](#submenu-centering-and-view-translation) · [Mouse ownership](#mouse-ownership) · [System cursor](#system-cursor)

For automated coverage, see the
[headless spatial radial menu tests](../../testing/verification/interaction.md#headless-spatial-radial-menu).

## Opening and selection

The wheel needs a [ready capture and a frame that can present it](capture.md).
If you release first, the [pre-open release rules](capture.md#baseline-release-and-actual-wheel-opening)
apply even if the hold was long enough. Once the wheel opens, ordinary
actions use the captured context. Only [Precise](#precise) looks for new
candidates while its branch is active.

Each interaction uses one validated snapshot of the
[spatial-selector settings](../../config/client.md#spatial-selector-interaction).
Set **Wheel Controls** in [Controls & Gestures](../../UI/settings-screen.md#input-interaction-controls).
Here, *click* means pressing [Wheel Left Click](../../../README.md#controls-and-commands),
even if you assigned it to a keyboard key. A press acts once, without
advancing a dwell timer or acting again in the destination menu.

| Wheel Controls | Release Ping | Click | Hover to enter or go Back |
| --- | --- | --- | --- |
| Ping Key Only | Confirm the current choice. | Not a wheel control. | Always available. |
| Ping Key + Left Click | Confirm the current choice. | Navigate only. | Available when **Allow Hover to Open Submenus** is on. |
| Left Click Only | Keep the whole wheel open. | Navigate or confirm, even while holding Ping. | Never. |

In **Left Click Only**, releasing Ping keeps the same capture, menu path,
Preview and input ownership. The next Ping press cancels the wheel instead
of starting another capture. See [virtual holds](../input/long-press-compatibility.md#rapid-click-virtual-hold)
for which presses count as part of the same hold.

An open wheel has no timeout. It ends once, on confirmation, cancellation or
a [lifecycle abort](capture.md#interaction-lifecycle-aborts). A late release
cannot submit another action. The [obsolete wheel keys](../../config/client.md#obsolete-keys)
affect neither lifetime nor geometry.

Turns and retraces work in **Ping Key Only**, not in either click mode.
Without hover, navigating radial menus and inventory buttons requires a click.
The [shortcut to open the wheel](#pre-open-trajectory-and-resource-fallback)
is independent of Wheel Controls.

In **Left Click Only**, turn on **Use System Cursor** to navigate with your
desktop pointer. See [how pointing starts](#system-cursor) and
[what the wheel draws](#native-selector-presentation).

### Pre-open trajectory and resource fallback

The optional [physical-hold gesture](../input/long-press.md#optional-physical-hold-gesture)
tests raw net displacement in GUI units. If the shortcut is still active when
the wheel opens, the two pointers handle the movement differently:

- **Virtual pointer.** The client stores the original movement deltas. The
  selector replays each accepted sample since the press once, in order, at
  its original timestamp. It applies the sensitivity for this hold once per
  sample. The stroke, trail and any enabled dwell or turn gestures continue
  from the press. Input ownership still begins when the wheel opens.
- **System cursor.** The gesture only determines whether the wheel opens
  early. The selector does not replay movement from before opening.

The client discards pending movement on release, on abort or when it observes
compatibility mode turning on. The movement never transfers to another hold.

The client limits how much movement it stores and replays. If the path
exceeds that bound:

1. Discard the entire path and disable the shortcut for this hold. No earlier
   or later samples can be replayed, and further motion cannot revive it.
2. Keep the original press time, token, capture, frozen target and held state.
   Nothing is sent early and no additional notice appears.
3. Continue the [ordinary long press](capture.md#baseline-release-and-actual-wheel-opening).
   If the wheel opens, use only input received since it took control. The
   virtual pointer starts at the center. For the system cursor, see
   [how pointing starts](#system-cursor). If the player releases first,
   request the default ping, waiting for capture if necessary.

The next physical press can use the shortcut again. Its saved preference
does not change.

## Native selector presentation

### Failure before drawing

If an exception prevents the active selector from preparing its required
layout or display before drawing, abort that interaction under the
[lifecycle rules](capture.md#interaction-lifecycle-aborts). No input can then
commit an unseen choice, a previous frame's candidate or a default ping.
Key repeats from the interrupted hold cannot start another interaction before
the physical release. See [wheel interruption feedback](../../UI/ping-feedback.md#wheel-interruption).

A failed exit animation can be discarded on its own. A missing optional icon
leaves the row's text, quantity and selection identity intact. Failures during
rendering follow the
[client rendering isolation boundary](../security.md#isolation-and-resource-lifetime).

### Guides and option placement

The selector uses square corners, rectangular option frames and straight menu
guides. With the virtual pointer, it also uses a straight crosshair and small
squares for the trail. Only the radial backgrounds and center circles are
curved. A menu may draw a semi-transparent sector behind each entry to show
its bearing and angular span and improve label contrast. The sector does not
change the shapes above it, focus or the result of a selection.

Circular sector underlays and the inventory list's Back semicircle fade
smoothly outward from their center coverage to transparency at their outer
edge. Focus, transitions and opacity determine the coverage at the center.
This radial fade affects only those backgrounds.

The center guides show the distances and directions used for interaction:

| Guide | Where it appears |
| --- | --- |
| Deadzone | Every radial menu draws a closed circle around its own origin at the full frozen deadzone radius. |
| Entry stroke | The active radial menu marks the stroke with an outer circle. If the two radii coincide, the deadzone circle marks both. See [radial clicks](#radial-clicks) and [dwell and turns](#headless-spatial-menu-model). |
| Sector dividers | The active menu draws one straight line along each shared sector boundary, from the deadzone circle to the outer edge of the sector background. This includes unequal root sectors and Back, disabled and reserved entries. |

When a child opens, the parent's outer circle disappears immediately. Its
deadzone circle and menu links remain. The outer circle returns when the
parent becomes active again.

The optional local [high-contrast setting](../../config/client.md#spatial-selector-interaction)
gives the visible center guides a light core inside a dark edge. It changes
neither which guides appear nor the other layers, focus, selection or gestures.

Option distance affects placement, not gesture thresholds. The root keeps the
distance frozen for the hold. Its [configured minimum](../../config/client.md#spatial-selector-interaction)
follows the entry stroke. Every radial submenu, including an item or fluid
menu, computes its distance from the current GUI-scaled viewport and the held
submenu multiplier. It then raises the distance to at least the entry stroke
without rewriting the multiplier. The [inventory list](#inventory-list) uses
the resulting child layout to calculate clearance. Its own Back control is
not radial and does not use this distance.

### Root choices

The root presents the fixed eight-sector layout:

| Bearing | Span | Root entry |
| ---: | ---: | --- |
| 0 | 55 | Danger — enabled only when the resolved Target Type allows `danger` |
| 45 | 35 | Details |
| 90 | 55 | Reserved placeholder, disabled |
| 135 | 35 | Reserved placeholder, disabled |
| 180 | 55 | Unping |
| 225 | 35 | Precise |
| 270 | 55 | Intent |
| 315 | 35 | Target-selection settings |

Bearings and spans are in degrees. Zero points up and positive bearings run
clockwise. Each sector includes its start and excludes its end. The center
deadzone has no focus. Confirming an enabled Danger sector requests
`danger` on the ordinary target locked at press.

### Borders and branch cues

Choices that can submit a ping have a complete solid border in the submitted
Ping Type's [outline color](../identity/catalogs.md). This includes branches
with default actions and selectable inventory rows. Property and item borders
use the annotation type, not the whole-marker type. Navigation and Back have
neutral borders. Disabled or reserved choices have dashed borders.

Unping and the three toggles have fixed local-action colors: coral orange for
Unping, cyan for fluids, violet for the entity blacklist and mint green for
transparent blocks. These are not Ping Types. The colors stay the same on
focus and when a setting changes.

Within a radial menu, only enabled branches show a rear frame, even if they
also have a default action. Inventory rows and the Free list's Forward hint
have none.

With [hover navigation](#opening-and-selection), enabled branches and Back
show dwell progress along the lower inside edge of the title frame. Without
hover, the controls and enabled branches' rear frames remain visible, but
all dwell lines disappear. This includes the short ends at rest and the
lines on Back, ancestor breadcrumbs, departing frames and
[inventory buttons](#inventory-buttons).

Offset the rear frame away from the owning menu's origin, using the title's
actual painted position as it moves. For a title directly left or right of
the origin, offset upward as well. For one directly above or below, offset
to the right as well. A breadcrumb at the origin offsets up and right.

Draw every exposed part of all four edges, but nothing underneath the title
frame that could tint a translucent title. The rear face uses the title's
background coverage. Its exposed edges and the line use the title's
foreground alpha.

At rest each end of a visible progress line covers 20% of the title frame's
full width. During a [qualifying dwell](#headless-spatial-menu-model), the ends
grow equally toward the midpoint, quickly at first and more slowly near
completion. Only length indicates progress. A qualifying turn opens the
branch without waiting for the line to fill.

Withdrawing or reselecting focus quickly returns the line from its current
length to rest. Reselecting requires a fresh dwell. While a child is active,
ancestor breadcrumbs show the full line only when hover is available.
The cue alone never acknowledges a choice.

With hover available, Back keeps the two short ends even when unfocused.
The line grows only during an admitted [Back dwell](#back-hover-return-state)
and retracts when that dwell is withdrawn. Back has no branch rear frame.

### Title placement and transitions

Each title frame fits its complete label on one line at the configured text
size. To reduce overlap, unfocused titles in the active menu may shift a
limited distance vertically. Their centers stay in their original sectors.
Frame and text move together without changing hit tests, dwell, turns or
selection. Placement accounts for the title frame, the exposed rear frame and
any [Precise](#precise) name preview below the title.

Small input changes keep the layout stable. Movement follows the finite
transitions and reduced-motion preference. Changes to text measurements or
the viewport cause visual relayout, not gesture input. Ancestor breadcrumbs,
inventory rows and the item menu's Back frame keep their own positioning rules.

Draw the [frame that follows the pointer](#following-the-pointer) above other
titles, inventory content, ancestors and detached exit frames. Its background,
border, text and attached feedback move as a group. A previously focused
frame loses this priority when it stops following or during its exit. Keep
menu links below text and the follower connector clear of painted title
frames. Draw the final pointer feedback only after successfully painting the
node.

When space is tight or content is dense, titles may still overlap. Prefer
stable placement and a readable focused title over wrapping, shrinking or
spreading titles without a bound.

Position, opacity and scale interpolate smoothly for retained entries, on
appearance and disappearance, and when switching between radial and list
modes. The same choice keeps one visible title while resting, following the
pointer, becoming an ancestor breadcrumb or being restored. A choice actually
removed from the menu exits and keeps only detached paint data for one exit
interval. It cannot receive input. Reduced motion skips interpolation without
changing selection. Sector backgrounds and text frame backgrounds interpolate
independently. They follow the same appearance, exit, rewind, retention,
detached-exit and reduced-motion rules as the rest of the transition.

### Focus and emphasis

Measure distance from the logical pointer to the active radial menu's origin.
At or inside the deadzone there is no emphasis. Outside it, the pointer's
direction selects the same sector in both ranges below. Reaching the stroke
changes the emphasis and can change [what a click does](#radial-clicks).

| Focus | Outside the deadzone but short of the stroke | At or beyond the stroke |
| --- | --- | --- |
| Enabled action or branch, including a leaf | Enhance its sector background and dim sibling sectors. Leave titles at rest. | Also enhance its title background and dim sibling title backgrounds. Scale the entries and follow the pointer as described below. |
| Radial Back | Enhance its sector background and dim sibling sectors. Leave frames at rest. | Keep the sector emphasis and show the selected Back frame. Its background stays at base coverage and sibling frames stay at rest. |
| Disabled or reserved choice | Keep the base appearance. | Keep the base appearance. |

Back never follows the pointer or owns the trail. Ancestors keep their base
appearance. The [inventory list](#inventory-list) and its Back control have
their own coverage rules. Crossing either distance uses the background,
scale, follower and, when drawn, trail transitions, or snaps with reduced motion.

On a frozen radial Back, pixel ice covers the frame background beneath the
label, border and progress line. As it melts, cracks spread and icicles
shorten. A thaw releases one burst of shards from the last visible frozen
frame, independent of the new focus or pointer position. Reduced motion keeps
the melting ice but suppresses the flying shards.

### Opacity and drawing order

| Layer | Which opacity preference applies |
| --- | --- |
| Radial backgrounds | Wheel opacity only. |
| Frames with text | Target opacity scales the background and the composed foreground alpha. This includes node alpha, text, borders, icons, acknowledgement and the scale emphasis on focused and sibling entries. |
| Trail, when drawn | Its own trail opacity. Draw it above the sector backgrounds but below every text frame, label and name preview. |
| Virtual crosshair, guides and follower connector | Transition fade only. None of the three opacity percentages applies. |

An entry stays visible while either its foreground or its background is
visible. Percentages above full coverage can raise the layer's composed alpha
only up to full opacity. Excess opacity never changes RGB values or brightens
texture icons further. The trail and root distance affect presentation only.
See [client configuration](../../config/client.md#press-wheel-and-cancellation-interaction)
for the font sizes used to draw text.

### Following the pointer

At or beyond the entry stroke, a focused enabled action or branch follows the
logical pointer. A visible title that starts following moves smoothly from
its current position and may leave the ray from the active menu's origin
through that pointer. If the pointer stays still, the title moves toward it in
a straight line. If the pointer moves, the title heads toward the pointer's
new position. Once the transition ends, the title stays on the current ray.
When following ends without exiting or becoming an ancestor breadcrumb, the
title returns from its currently displayed position to its resting position,
including when the pointer withdraws inside the entry stroke. A title that
first appears already following the pointer stays on that ray throughout the
transition. If there is a gap, a straight connector runs from the deadzone
circle to the near edge of the actually painted, scaled title frame.

The virtual crosshair disappears once the renderer draws part of the
following title's scaled frame inside the viewport. Hiding the crosshair
leaves the trail alone. To count a focused choice as drawn, including a
Precise candidate, the renderer must draw its title this way in the active
menu. The pointer center must stay on screen, but the title frame and label
can extend past the edge.

While the node follows the pointer, the renderer scales it up and its siblings
down. This changes only the painted scale. Back, disabled or reserved focus,
focus short of the stroke and inventory rows keep their resting scales. The
title's position and scale ease into place and back to rest. After the
transition ends, radial distance still eases on the ray. With reduced motion,
these changes happen immediately.

### Trail ownership

With the system cursor, the wheel draws no virtual crosshair or trail, even
during the exit animation. Titles still [follow the pointer](#following-the-pointer),
grow and connect to the deadzone under the conditions above.

The virtual pointer and the option that follows it share one bounded trail.
Overlapping histories cannot amplify opacity. Ownership changes smoothly over
the finite selector transition and respects reduced motion:

- An eligible focused option takes the trail at or beyond the stroke distance,
  even if focus did not change. Switching to another eligible option in that
  range transfers the trail to it.
- The trail samples the center of the animated node as actually painted. Until
  a new owner is painted, the last committed history may remain visible.
- Leaving eligible focus, entering the deadzone, focusing Back or moving
  inside the stroke returns the trail to the logical pointer. Changing menus
  ends the previous option's ownership.

The inventory list records no trail samples and draws no trail, even a prior
tail. Rows never own the trail. A row's Ping Type menu restores the ordinary
pointer, follower-replacement and trail rules. Switching modes starts a
disconnected history. Rebasing the pointer, returning to a parent or
correcting for a projection or viewport change never draws a joining stroke.

On ordinary exit the trail fades with its departing owner rather than
snapping to the root. A hard abort or a new hold discards the prior history.

## Submenu centering and view translation

The active menu's origin maps to the GUI center. This also applies to an
inventory item's radial menu, which is anchored to its selected row. The
selector's overlay moves by the same offset: menus, ancestors, guides and
inventory list.

Every hold starts with the root at its zero origin. After a user return the
root can move with the rest of the pattern. The view still centers whichever
menu is active. The offset changes smoothly, or snaps with reduced motion. It
does not change gesture thresholds or selection rules.

The system cursor stays at its screen position as menus and lists move
beneath it. During a pan, the selector uses the last displayed offset to
find the target under the cursor.

With the system cursor, each visit to a page requires a new draw. Until the
page appears at the current window and GUI dimensions, the selector consumes
clicks and scrolls it owns without acting on them. A change in how window
coordinates map to the HUD also requires a new draw, even if the rounded GUI
dimensions stay the same.

The virtual pointer and its trail move with the overlay. In Free, a row menu
opens with the virtual pointer at its center, even if the view must shift
to bring that point on screen. You can use Back while the view pans. If you
finish the selection before the first frame shows the menu, the exit
animation uses the list's last displayed position.

### Returning one level

When the player goes Back, the parent moves to the pointer rather than the
pointer jumping to the parent:

1. Apply the triggering physical input. For the virtual pointer, confine it to
   the viewport.
2. Remove one level. Move the parent menu's origin to the pointer. Move every
   remaining menu, the inventory panel and their anchors by the same distance
   in the same direction. The pointer stays in place during this move. With
   the virtual pointer, returning to the [inventory list](#inventory-list) can
   then adjust the pointer's height to match the selected row.
3. Clear any pending turn or automatic placement. Reset the parent's travel,
   require a fresh stroke and, for the virtual pointer, start a new trail. On
   returning to a menu surface, clear the list's Back-side focus but preserve
   the shared block against repeated Back returns.

Even zero translation counts as a user return. Relative placement, the
choice that opened each level, and the list's selected key, window, order,
discovery state and side orientation stay intact. On a radial parent, the
pointer is in the deadzone at the returned origin.

If the selector goes back automatically, for example when access is revoked,
the menus, list and row anchors stay in place. This does not count as player
movement. A normal exit keeps the last displayed offset so the animation does
not jump. Changing screens, worlds or connections clears the offset.

### Confinement and relayout

For the virtual pointer, before evaluating gestures, the selector clamps the
logical pointer to the viewport's inclusive GUI pixel centers using the same
offset the frame draws. The rest of the pattern still moves as a unit. Native
virtual positions remain unbounded and the client tracks each change
continuously. It discards movement beyond the edge rather than saving it, so
reversing direction moves the pointer immediately.

For the [system cursor](#system-cursor), the selector uses the position
reported by the window, even as [the view pans](#submenu-centering-and-view-translation).

| Source of virtual pointer movement | Effect |
| --- | --- |
| Physical radial input | The distance actually traveled after confinement counts toward gestures and adds trail points. |
| [Inventory list](#inventory-list) input | The same confined pointer follows list rules. In Ping Key Only, bounded horizontal input at the screen edge can express side intent. The list records no trail. |
| Viewport clipping, projection or resize correction alone | Radial focus may change for a later confirmation. When the view pans, Free keeps the pointer with the panel. Full Mapping keeps the pointer at the corresponding screen height. |

Correcting the pointer does not draw a trail or count as player movement.
It cannot change discovery order, trigger navigation, advance a dwell timer,
unlock vertical movement or rearm held Back.

An active radial menu placed by the caller, including an item menu, may need
a new position after a resize or a change in clearance. Re-evaluate focus and
restart any pending hover dwell at the new geometry. Keep the held-Back block.
The relayout contributes no stroke, trail or timer progress. For the virtual
pointer, only viewport confinement can then correct the pointer.

### Breadcrumbs

When a child opens, the title of the radial entry that opened it moves to the
origin of the parent menu that contains that entry and becomes that menu's
breadcrumb. This also applies to the Details entry that opens the inventory
list. Ancestor dividers disappear when the guide geometry changes. The Back
frame, other hidden titles and all ancestor sector backgrounds use the usual
exit transition, or disappear immediately with reduced motion.
Returning restores the newly active layer's choices and dividers. Hidden entries
retain their logical sector geometry but cannot commit an action. Ancestor and
detached frames cannot acknowledge a choice or own the active follower.

## Radial release result

In either mode that [confirms on Ping release](#opening-and-selection),
resolve the pointer against the held geometry once and end the session.
An action can commit before the pointer reaches the entry stroke.

| Pointer at release | Result |
| --- | --- |
| In the center deadzone, including its boundary | Abandon without an action. This is not Unping. |
| Ordinary enabled leaf or branch with a default action | Commit exactly one action. |
| [Precise](#precise) leaf | Commit only if the last version actually painted for that leaf was selectable. Use that version without casting again. |
| Unping, straight down (180°) | Confirm the [Cancel Marker selection](#cancel-marker-selection) locked at press. |
| Reserved or disabled entry, Back or branch without a release action | Report the reason without committing an action. |
| Outside every sector and outside the deadzone | Silently send neither a create nor a cancellation request. |

## Radial clicks

Use the focused sector to resolve a click, even if its label is still moving.
The deadzone includes its boundary. Outside it, only a branch with a default
action needs the outer circle to distinguish between two click outcomes.
System cursor clicks require a [drawn page](#submenu-centering-and-view-translation).
After an [automatic return to Details](#returning-from-inventory), the wheel
ignores clicks until you move the cursor.

| Pointer at press | Ping Key + Left Click | Left Click Only |
| --- | --- | --- |
| In the deadzone | Do nothing. | Cancel the wheel without acting. |
| Enabled action without a submenu | Do nothing. | Confirm the action at any distance outside the deadzone. |
| Enabled branch without an action | Enter. | Enter. |
| Enabled branch with a default action | Enter. | Between the circles, confirm the action. At or beyond the outer circle, enter. |
| Back | Return one level. | Return one level. |
| Blank space, disabled or reserved entry | Do nothing. | Do nothing. |

An ignored click leaves the wheel open. Confirmation uses the same action
and authorization checks as release, including the [painted version of a
Precise leaf](#precise).

## Escape cancellation

If **Allow Escape to Cancel the Wheel** was on when capture started, press
Escape in the focused game window to cancel the entire open wheel without
pausing. This works in all three modes, even when another component controls
the native cursor or the cursor position is unreliable.

One press exits from any level, including Precise, the inventory list and
its item or fluid menus. In **Left Click Only**, this also works after you
release Ping. Cancellation confirms no choice and removes no marker. Normal
Preview cleanup runs. Releasing Ping afterward does nothing.

The wheel consumes repeats and the matching Escape release. Each new press
is independent. If the option is off or no wheel is open, the usual key
bindings and Minecraft handle Escape. If Minecraft sees F3 as held when you
press Escape, the combination keeps its vanilla behavior. Opening a screen
still aborts the interaction.

## Headless spatial menu model

The model has no clock, renderer, configuration or Minecraft input of its own.
Radial menus and the [inventory list](#inventory-list) share one logical
pointer. The selector uses monotonic timestamps and the settings captured
for this hold. It applies virtual pointer sensitivity once to movement deltas
that move the virtual pointer, subject to confinement. List gestures can also
use raw movement. The system cursor moves at system speed. See
[how the virtual pointer's trail is drawn](#trail-ownership).

The center deadzone includes its boundary. If it coincides with the stroke,
the pointer must move **past** that shared boundary for emphasis or branch
entry. Disabled and reserved entries never open.

The examples below use **Ping Key Only** and show an enabled branch on the
right for ease of comparison. The [root wheel](#root-choices) reserves that
direction. Both gestures meet the timing and travel requirements below.

Here the entry stroke lies outside the deadzone. Between the circles, you
can release on an ordinary enabled leaf to use it, but pausing on a branch
there cannot open its submenu.

![A dwell opens the submenu at a pause beyond the entry stroke. A qualifying turn opens it at the corner beyond the stroke, even when the pointer ends inside the stroke circle.](../../assets/diagrams/wheel-entry.svg)

**Dwell.** With [hover available](#opening-and-selection), focus a branch
and keep the pointer still for the dwell interval.
The pointer must reach the entry stroke measured from the menu origin. The
menu must also have accumulated the minimum effective travel. Meeting one
condition alone is not enough.

**Turn.** In Ping Key Only with [gesture awareness](../../config/client.md#spatial-selector-interaction)
enabled, the child can open at a turn corner without waiting for dwell.
All of these conditions must hold:

- The branch has stayed focused for at least the minimum interval.
- Both the pointer position before the movement and the corner are at least
  the stroke distance from the menu origin.
- The outbound segment reaches the minimum length. Its direction differs
  from the inbound radial direction by at least the turn threshold. The
  endpoint may fall inside the stroke distance.

A rebase or focus change clears the pending corner. The frozen gesture mode
applies equally to live input and [replayed movement](#pre-open-trajectory-and-resource-fallback).
It controls shortcuts only. Turning it off leaves dwell, sustained Back hover,
list Forward and selection available in Ping Key Only.

**Back.** Hover and gesture returns use the [shared hover state](#back-hover-return-state).
With gesture awareness active and its Back exception off, either a qualified turn
or a reverse stroke within the retrace corridor can return one level. An
ordinary radial menu retraces toward its parent anchor. An item or fluid menu
retraces toward its selected row. A side stroke outside the corridor does not
return. The [inventory list](#inventory-list) has its own outward corridor.
The Back exception affects only Back retraces and turns, not forward turns.

After a user return, entering again by dwell or turn requires a fresh stroke.
Cancelling the session is idempotent and commits nothing. When the caller
opens an externally composed submenu, it supplies the origin, rebases the
virtual pointer and starts a fresh trail.

**Sector layout.** The caller fixes the root sectors. Every other radial menu
divides the circle equally among its entries, including Back. Back is centered
on the bearing from child to parent whether supplied explicitly or added
automatically. An automatic Back has a localized label. Siblings keep their
declared order except for [inventory placement in Details](#details).

### Intent

Intent offers the resolved Target Type's Ping Types in their declared order.
Confirm a leaf to ping the original target with that Ping Type.

### Precise

Precise offers the five fixed Target Types in
[catalog priority order](../identity/catalogs.md#target-type-resolution-and-fixed-order).
Focus stays on the chosen type even if its target changes. Back is a separate
navigation entry. [Live capture](capture.md#precise-live-candidate-capture)
uses the current camera ray while this branch is active and determines which
leaves have certified candidates.

**Which target does confirmation use?** Whether you confirm by releasing
Ping or by clicking, the wheel uses the last version it actually drew for
the focused leaf. It submits that canonical candidate with its own Target
Type's default Ping Type. If the leaf has never been painted or was last
painted disabled, it submits nothing.

For example, if the wheel shows stone and a refresh finds dirt, confirming
before the wheel draws dirt still requests a ping on stone. A refresh that
disables a leaf also takes effect for selection when that leaf is drawn.
Updating the candidate set alone cannot replace a choice the player saw.

**Name preview.** Each enabled leaf shows the candidate's actual display name
below the fixed type title, outside its frame. The name and candidate come
from the same immutable snapshot for that paint. A pending refresh keeps the
last certified name. A final missing or incomplete result clears the name
with the candidate, leaving the title alone. If only the name is unavailable,
use the unknown-name fallback. Location uses Here. Both follow
[names and chat](../rendering/names_chat.md), with no separate Precise name
or appearance preference.

The preview has no frame background or border and does not resize the title.
It moves, scales and fades with the node, uses target opacity and keeps its
painted name through the exit animation.

- Count visible code points after vanilla legacy formatting. Formatting
  sequences do not use up the budget.
- Show a name within budget in full, wrapping at the width shared by the
  Precise slots at a readable text size. For a longer name, reserve the final
  visible code point for one ellipsis.
- Preserve whole code points and their explicit or legacy-resolved styles.
  If a glyph still exceeds the shared width, do not truncate it again.

### Details

Details shows authorized observations of the original target. The client
uses a local observation first. Only an allowed field with no local observation
can fall back to the server's bounded preview. See
[presentation snapshot](../presentation/presentation_snapshot.md) for property
selection, policy by Target Type and session values. For inventory data,
status, counts and order, see
[inventory preview and tracking](../presentation/inventory.md).

**Finding inventory.** Enter Details at the upper right, then move right.
The top-level menu places inventory as close to due right as possible without
moving Back away from the parent or changing the equal sector widths. If a
non-Back slot contains 90°, it gets inventory. At a shared boundary the sector
starting there wins, so a due-right stroke focuses inventory. The slot need
not be centered at 90°. Normal branch-entry conditions still apply.

A disabled inventory choice keeps its slot. Other properties and groups keep
their relative order. Without inventory there is no reordering. Nested groups
are unaffected.

**Choosing an annotation.** The hold freezes the client's
[content-intent preference](../../config/client.md#spatial-selector-interaction),
not the preview, references or checks for authorization at confirmation.

| Content intent | Selectable property | Selected inventory row |
| --- | --- | --- |
| Enabled | Confirm its default action or enter its submenu of allowed Ping Types. | Confirm directly or open the row's Ping Type menu. |
| Disabled | Confirm the leaf to annotate the original reference and observed value with Attention. | Confirm directly to annotate with Attention. There is no Intent control or row submenu. |

With content intent off, the property or [inventory entry](../presentation/inventory.md#preview)
must allow Attention. If the allowed set is empty or excludes Attention, the
entry is disabled. The wheel never substitutes another annotation.
In both modes, the annotation applies to the property or item. The marker
itself uses the frozen Target Type's default Ping Type. This preference does
not change Intent or Precise.

**Property groups.** A navigation group commits nothing. Groups
have no property intent, default action or Ping Type menu. Back returns one
level.

- `minecraft:block.state` opens the record's state properties, such as
  `snowy:false`. Each child keeps its own default action and, when
  content intent is enabled, its allowed Ping Type menu.
- The localized Create properties group contains every `create:` field and
  nested reference to one. Generic Minecraft properties and the inventory
  list stay outside it.
- Within Create properties, the localized Stress group contains only
  `create:kinetic.stress`, `create:kinetic.capacity`,
  `create:kinetic.available_capacity` and nested references to those fields.
  `create:kinetic.overstressed` and `create:kinetic.has_network` stay directly
  under Create properties. Kinetic speed remains directly selectable there.

### Inventory list

Open inventory from Details to see items and fluids in one panel. Confirm a
row by releasing Ping in **Ping Key Only** or **Ping Key + Left Click**.
In **Left Click Only**, click the row instead.
The row must still be available in Preview and its resource lane must allow
the annotation chosen under the frozen [content-intent setting](#details).
For a submitted row, send `SELECT` before closing its Preview with `CLOSE`.

One preview request supplies both groups. The localized headings are labels,
not choices. Each row keeps its resource lane through selection, submenu and
dispatch, so equal opaque keys in different groups cannot select each other.
Each lane controls its own authorization, annotations and status. One group
updating or becoming unavailable cannot complete or erase the other.

See [resource lanes](../presentation/inventory.md#resource-lanes-and-scope)
for lifecycle, [inventory preview](../presentation/inventory.md#preview) for
quantities, ordering, folding and selection, and
[preview failures and retries](../presentation/inventory.md#preview-attempts-retry-and-no-progress-watchdog)
for what happens to the Details entry and an open list after terminal failure.

#### Interaction modes

**Ping Key Only** supports both list modes. Use the [side gestures](#moving-toward-back-or-forward)
to go Back or open a row menu. Both click modes use **Free** with
[inventory buttons](#inventory-buttons) instead.

| Mode | Which row is selected? | What does the mouse wheel move? |
| --- | --- | --- |
| Free | The row under the pointer. | The list moves under the pointer. |
| Full Mapping | The row nearest the current scroll position. The selection frame stays in the center. | Each step moves the list by one row. |

#### Inventory buttons

In both click modes, **Back** sits outside the midpoint of the panel's left
edge. Point at a row to show **Intent** just to its right, outside the panel.
It appears only when content intent is on and that row has an available menu.
The buttons move with the panel and row. Input and drawing use the same
bounds, including the size of the localized labels.

Move straight from a row across the scrollbar to its Intent button. The button
keeps that row's identity across the gap. Crossing a panel edge does not lock
the pointer's height or trigger a turn or other side gesture.

The selector can read a new system cursor position before it receives the
mouse movement event. Intent stays inactive until that event shows that the
cursor moved right across the row's edge. Panning the list under the cursor
cannot complete the crossing.

- Click Back to return one level or Intent to enter that row's Ping Type menu.
  If Preview refreshes during the click, Intent opens only the original
  row's menu, and only if the row is still in view and has an allowed choice.
  With [hover enabled](#opening-and-selection), you can also rest on Back for
  Back-Hover Dwell or on Intent for Entry Dwell. Each button shows its own
  [dwell progress](#borders-and-branch-cues).
- A refresh cannot turn input on Back, Intent, the scrollbar or empty space
  into a row selection, even if a row moves under the pointer.
  Releasing Ping there in Ping Key + Left Click closes without a selection.
  In Left Click Only, clicking empty space leaves the list open.
- You can scroll over either button. Scrolling clears the previous Intent
  candidate and hover progress. Point at a row again before using its Intent
  button.

#### Panel and row menu placement

The panel size includes the header and footer. In Free, the panel grows as
rows arrive. In Full Mapping, even a short list uses the full row area.
The [preferences for this hold](../../config/client.md#spatial-selector-interaction)
set the maximum width and height relative to the current GUI-scaled viewport.
Inventory text keeps its configured size rather than shrinking to fit the panel.
The minimum readable panel takes precedence on a small GUI and may exceed those
proportions. Exterior controls are not part of the content-panel size.

A resize within the same hold recomputes the panel against the new viewport
using those same frozen fractions. Input geometry and painting share the
resulting logical panel metrics, so the configured caps also govern row
capacity, panel-edge side intent and item-menu placement. They do not change
the held deadzone or stroke distances.

The selected row anchors the child menu and its return. Place the child center
one measured clearance forward from the panel edge and the same distance below
the row. Back points to that row. Repositioning the virtual pointer starts a
fresh trail.
Opening a menu stops list scrolling. The menu stays attached to the same row
even if its index changes. If the panel shrinks in Free, the list shifts just
enough to keep that row fully visible. With the virtual pointer, Back returns
the pointer to the row's center.
In Full Mapping, measure the vertical clearance from the fixed selection
frame. The same rules for permissions and Back apply in both modes.
The menu updates its choices as permissions change. If a refresh forces an
[automatic return](#returning-from-inventory) as you confirm, the same input
cannot select another row in the list or act on a parent menu.

With the system cursor, a Free row menu needs a new draw if its center,
sector boundaries or choice order change. The selector discards clicks and
scrolls received before that draw. A [pan](#submenu-centering-and-view-translation)
alone leaves the menu layout intact.

When you confirm in a Free row menu, the selector determines the action
**before refreshing Preview**. If the same row still allows the chosen Ping
Type, it sends that choice with the latest row reference. Otherwise it sends
nothing. A refresh cannot turn a press on Back or in the deadzone into a
Ping Type selection. The [radial click rules](#radial-clicks) apply to the
original press.

The horizontal clearance must cover both the child menu's outer sector radius
and the full extent of its localized Back frame toward the panel. Neither the
sector background nor the frame itself may intersect the panel. Measure the
frame, not just the text. On resize, use the new GUI dimensions for the
non-input relayout in
[submenu centering and view translation](#submenu-centering-and-view-translation),
so clearance holds from the first frame through the entire transition.

In Ping Key Only, the list fixes its Back and Forward sides when it opens.
Back faces the parent menu. If the parent is directly or almost directly
above or below the list, Back goes on the left. The rectangular frame with
the localized Back label sits just outside the panel, halfway down that side.
An outward-facing semicircle behind it gains emphasis on focus. The frame and its
[dwell progress](#back-hover-return-state) stay distinct from that background.

#### What the list draws

- **Active list:** Emphasize the panel and header overlay even when empty.
  Emphasize the selected row's overlay and give it a solid annotation-colored
  border only if direct confirmation could commit it. Grey data-quality text can
  still have that border. Remove it when the row loses selection, leaves the
  visible window or loses authorization, or when Back takes focus.
- **Row menu open:** Show the list unfocused, without the direct-selection
  border. Keep the panel, header, footer and only the entered row, identified
  by its frozen key rather than the current index. In Free, the scrollbar and
  footer hints are hidden while the row menu is open. Exterior controls and
  the Back semicircle disappear with the other rows. In Full Mapping, the
  ticks and gold bars disappear as well. Returning restores them
  and the other visible rows through the usual transitions.

Filtering leaves the row model, order, selection, visible window and panel
layout intact. With content intent off there is no row menu, so all ordinary
visible rows draw. Emphasis preserves the stacking of panel, header and row
fills and their non-background alpha. It adds no fill to an unfilled,
unselected row. Borders change neither fills nor selection rules.

The [rendering diagnostics](../logging.md#profiles-and-disclosure) distinguish
list availability and empty results from a failure to present a particular
row. Row diagnostics use the affected resource lane and available row or
resource identity. Opening, scrolling and quantity updates do not produce an
itemized inventory log.

The wheel can batch text across rows when it uses Minecraft's own font
renderer at a known unmanaged HUD entry. Otherwise, it draws one label at a
time. Each label keeps its own clipping and opacity. Solid fills share the
wheel's rectangle batch. The wheel draws item and fluid icons separately
and preserves the order of overlapping elements.

If drawing fails, the wheel discards its own pending batches. If the failure
occurs while drawing clipped text, it tries to restore the previous clip
only at a known unmanaged HUD entry. In a managed or unknown context, closing
the clip could submit incomplete text. The wheel propagates the drawing
failure without triggering that submission.

Both modes can stop partway through a row. The header and footer stay put as
the rows move. At the top and bottom, clip each row to the space between the
header and footer. In Free, a row's opacity follows the fraction still in view.
For example, after scrolling down a quarter of a row, the top row shows three
quarters of its height at 75% opacity. The next row at the bottom shows a
quarter at 25%. Text, icons, backgrounds and borders move and fade together.

Drawing never advances the list. Free selects the visible row under the
pointer. [Full Mapping](#full-mapping-presentation) uses the exact logical
scroll position for selection and release, even while the rows are moving.

#### Free presentation

Free reserves space for a narrow scrollbar and footer hints so the panel
stays the same width as they appear. Text and icons keep their size and clip
to fit narrow panels. When the list can scroll, the scrollbar follows the
visible portion of the list. Players cannot drag it.

The wheel hint shrinks to an icon if space is tight. In **Ping Key Only**,
it appears opposite Forward and dims when Back has focus. With
[inventory buttons](#inventory-buttons), the footer omits Forward and the
wheel hint stays at its usual brightness over Back.

The header shows the selected position and total. During a scan, Free labels
the total as the number of rows found so far. A narrow header drops the
position first and keeps a `+` to show the scan is still running, even if
only the `+` fits. Full Mapping shows the plain position and total.

#### Full Mapping presentation

The selection frame stays fixed at the center of the panel. The rows move
through it without snapping during slow, continuous vertical movement.
Space beyond the first and last rows stays blank so either row can settle
in the frame.

The center row is full size. Each step outward shrinks the whole row a
little more than the last. Normally, the fourth row above or below the
center is 0.8×. If the panel has room for even half of a fifth row on each
side, the curve adjusts across the panel so the outermost slots are 0.7×
at rest. The curve stays the same as you scroll or more items arrive.

Rows sit closer together near the edges without overlapping. The panel
clips each departing row as it fades and shrinks. On tall panels the row
can shrink below 0.7×. It grows along the same curve on the way back in.

After 200 ms without an effective vertical position change, the selected row
eases into the fixed frame. If its center is less than a quarter of a full
row height from the frame's center, it stops without overshooting. An already
centered row does not rebound. At a quarter row or more, the row makes one or
two slight, shrinking swings before stopping. With reduced motion, the rows
follow input immediately and snap into place after the same wait without a
rebound.

Wheel input continues from the exact scroll position. For example, start on
the first row and scroll down 0.75 rows. The second row settles in the
frame, but the scroll position stays at 0.75. Scroll back 0.25 rows and the
position becomes 0.50. Settling leaves the logical pointer, list window and
Preview identity unchanged.

If you scroll again during the animation, the next glide starts where the
rows appear on screen. If that would hide the selected row or leave the
display too far behind the input, the list catches up first.

The footer shows the wheel hint and the mouse up/down hint together. The
active list hides the crosshair. Fixed ticks line the top and bottom edges
of the selection frame. Two short gold bars, one on each edge, move
together as you move the mouse horizontally. Beyond the frame, they follow
the ticks along the top and bottom of the Back or Intent button, clear of
its label. An empty list has no selection frame and shows a single row of
ticks below the panel.

Intent appears only when the selected row has a menu. It sits halfway down
the side opposite Back. The control uses the [standard branch cue](#borders-and-branch-cues)
and highlights its frame on focus.

#### Returning from inventory

Back from a row menu returns to the list. If the row disappears or loses
its last available choice but the list remains accessible, the wheel returns
to the list automatically.

Leaving the inventory path clears the list's rows and selection. When you
choose Back from the list, you return to Details. The logical pointer stays
put and the [radial pattern moves](#returning-one-level) to bring the
Details origin to the pointer.

In Ping Key Only, Back uses the shared [Back-hover timer](#back-hover-return-state).
With gesture awareness on and its Back exception off, two shortcuts can return
early: a retrace through the narrow corridor at the midpoint of the Back-side
panel edge or a [qualified Back turn](#headless-spatial-menu-model). Other
Back-side strokes do not return.

If the inventory path itself becomes unavailable, for example when the
player loses access to the list, the wheel returns automatically to the
nearest valid ancestor. If that ancestor is Details, the menu stays in place.
With the virtual pointer, the selector tries to put the pointer on the edge of
its deadzone, where no choice has focus:

- **Free:** The selector uses the direction to the center of the Inventory
  sector that it recorded when the list opened. It keeps that return point
  until you move the pointer. Confirming before then cannot select a
  choice in Details, even if the point starts off screen or a resize moves
  it off screen again.
- **Full Mapping:** The selector uses the current direction to the center of
  the Inventory sector. It skips placement if Inventory is missing or
  disabled, or if the deadzone radius is zero.

If the point is off screen, placement waits until it comes into view. Moving
the pointer yourself cancels any pending placement. Automatic placement adds
no trail or gesture travel and cannot rearm held Back.

After an automatic return to Details, pointing resumes when you move the
system cursor. Until then, the selector consumes clicks without acting on
them, even in the deadzone. A pan or re-entry at the same position does not
count as movement. The [redraw requirement](#submenu-centering-and-view-translation)
applies independently.

#### Selecting rows with the mouse and scroll wheel

Both inventory modes keep [mouse control](#mouse-ownership) while the list
is active. Free shows a crosshair for the virtual pointer or uses the
[system cursor](#system-cursor). Full Mapping hides the virtual pointer.
Row menus and Details use the [radial pointer rules](#native-selector-presentation).
List input does not count as radial gesture travel.

In both modes, splitting one continuous vertical mouse movement across input
events gives the same selection, even at a boundary between rows. Fractional
wheel steps also add up across events. In Free, the timing of those events
can affect acceleration.

At either end, the selector discards extra movement in that direction.
You can reverse direction immediately.
In Ping Key Only, Back focus suppresses manual wheel input. An empty list has
no selection or row menu. A panel that fits just one row can still scroll
through a longer list.

For [Preview's row ordering](../presentation/inventory.md#rows-ordering-and-completion),
moving vertically to select a row counts as scrolling through that row's
group. If the system cursor's movement event arrives late, the selector uses
the group under the cursor when it moved. For example, a different item can
occupy that spot by the time the event arrives. The movement still counts
for the item group. Automatic placement and scrolling to reveal a partial
row do not count.

Returning from a row menu preserves the row order and the block on repeated
Back gestures. It resets progress toward Back or Forward and clears the
history of Back gestures and wheel input.

**Full Mapping.** The hidden pointer starts at the top of the screen with
the first available row selected. On a screen of height `H`, pixel centers from `0`
through `H - 1` span the whole list. The selection follows the nearest row,
with a tie going to the lower one. The pointer can stay between two row
positions. The window follows that continuous position, keeping it near the
center where possible. A single row remains selectable at any height.

At 1× sensitivity, moving the mouse vertically by one unscaled row height
scrolls at least 1.5 rows. If the full-screen mapping is faster, that rate
applies. The pointer sensitivity set at the start of the hold scales either
rate. The minimum applies only to mouse selection. It leaves the distances
and angles for side gestures unchanged.

One wheel step moves the pointer by the distance between adjacent row
positions on the screen. Half a step moves it half that distance. Turning
the wheel temporarily locks vertical mouse movement to prevent drift.
Horizontal movement remains available. To unlock, move the mouse vertically:

1. Count raw vertical travel in GUI units. Opposite movements cancel.
   Wheel input and automatic alignment add nothing.
2. Back focus clears this distance. Forward focus pauses the count.
3. At the threshold, vertical control returns to the mouse. Only travel
   beyond the threshold moves the selection at the mouse speed above.

Full Mapping keeps the selected row in view while it remains available. This
applies when rows arrive or change order, when the view pans or resizes and
when you return from a row menu. The selector adjusts the pointer's height
as needed to keep that row selected.

**Free.** With the virtual pointer, when the first rows and panel measurements
are available, the pointer starts at the center of the panel. If that point
falls outside the rows, it moves to the center of the nearest one. This
placement clears any side gesture begun while the panel was empty. Reopening
the list starts a new visit.

Only the visible part of a row can be selected. The line between two rows
belongs to the lower one. The header, footer and space outside the panel have
no direct target. The strip reserved for the scrollbar also has no target,
even when the scrollbar is hidden.

In either click mode, direct confirmation requires a selectable row under
the pointer **before** Preview refreshes. Ping Key Only skips this check.
For an eligible confirmation, use the latest reference for the row under
the pointer **after** the refresh, even if a different row has taken that
spot. If there is no row or its permissions exclude the annotation, the
selector sends no Ping.

For example, a click reads the system cursor over selectable row A. If
Preview replaces A with B at the same spot on the same page, the click can
confirm B before the next draw, provided B allows the annotation. The
[Intent button](#inventory-buttons) keeps its original row instead.

Turning the wheel slides the list under the pointer. The pointer stays free
to move in either direction. For example, if you point at the third row and
scroll down one row, confirming selects the fourth entry. If the whole
list fits, turning the wheel leaves the target alone.

Wheel Sensitivity sets the distance per step. Wheel Acceleration measures how
far you turn the wheel in one direction over a short time. The faster you turn
it, the farther each step can move the list. Pause or reverse direction to
make a fine adjustment.

**Revealing a partial row in Free.** As soon as a partly visible row reaches
the pointer, the list scrolls just far enough to show that row in full. This
takes 200 ms, or happens immediately with reduced motion. You can confirm
the row at any point. Moving off it or turning the wheel interrupts the motion
and the selector checks the new position. Opening the row menu finishes the
movement first so the menu can use the row's final center.

A touchpad can report one wheel step in several pieces. The selector adds
up the movement you supplied and leaves out the distance it moved to reveal
the row. Four quarter steps at the same instant therefore give the same result
as one whole step, even with reduced motion. After a pause or a change of
direction, the next step starts from the position you see.

**Changes to the list.** When rows arrive or the panel changes size, Free
keeps the selected entry at the same height in the panel where possible,
even between whole rows. If the panel shrinks, the list moves that entry
only as far as needed to fit.

With the virtual pointer, a pan moves the panel and pointer together. If the
screen edge forces the pointer off a row, Free can restore its old height
when there is room again. The same entry must still occupy that height. If
the row changes size while the pointer stays on it, Free keeps the pointer at
the same fraction of the way down the row.

Automatic placement follows the [viewport limits](#confinement-and-relayout)
and gives way to player input. Moving a side boundary or correcting the pointer
clears the old Back gesture history. A count update alone leaves it intact.

#### Free edge scrolling

While the list is active and owns mouse input, the pointer's height controls
automatic scrolling. Above the rows, the list scrolls up. Below them, it
scrolls down. This includes the header and footer and extends to either side
of the panel. Scrolling starts without a delay and stops when the pointer
returns to the height of the rows. You can leave the pointer still or turn
the wheel while the list scrolls.

Measure the distance from the top or bottom of the row area to the matching
screen edge. At the standard rate:

- Through the first 25% of that distance, the list moves at three rows per
  second.
- Beyond that point, speed increases linearly with distance. At the screen
  edge it reaches 20 rows per second or one fifth of all discovered item and
  fluid rows per second, whichever is greater.

Inventory Edge Scroll Rate scales the entire curve. As Preview discovers
more rows, the speed follows the new total. If the list reaches the end and
more rows arrive, it continues scrolling while the pointer remains beyond
the rows.

Each frame counts at most 50 ms of movement. A longer pause cannot make the
list jump by the full duration of the pause. The next frame continues from
the current pointer position. Returning to a parent, opening a row menu or
closing the selector takes priority over scrolling.

#### Moving toward Back or Forward

These side gestures apply only in **Ping Key Only**. If Back has focus when
you release Ping, the list closes without submitting a row.

Use the logical panel edges, including the header and footer but not the
exterior Back title. Animation does not move those boundaries. Horizontal
movement inside the panel has no side intent. Crossing an edge starts progress
at zero. Count only travel outside that edge and clear progress on returning
inside. Input within the inclusive vertical-intent cone filters out only that
sample's horizontal component. Vertical or filtered movement cannot start
side intent or erase earlier progress. A continuous movement toward Forward
can reach the stroke over several input events, even when the stroke ends
exactly at the screen edge.

Measure the hold's deadzone and stroke **from the same panel edge** in GUI
pixels. Do not add the two distances together.

| Distance from the edge | Back side | Forward side |
| --- | --- | --- |
| At or inside the deadzone | No Back gesture yet. | No Forward gesture yet. |
| Beyond the deadzone but short of the stroke | Hold the pointer at its current height. Show the hint, focus Back and suppress row release. | Hold the pointer at its current height and show the hint. Full Mapping still permits direct release. |
| Stroke reached outside the deadzone | Allow [Back dwell](#back-hover-return-state), not an immediate return. [Back gestures](#headless-spatial-menu-model) can still return early. | If [Details](#details) permits the row menu, Free opens it immediately and Full Mapping starts Entry Dwell. A disabled Forward never acts as Back. |

When the two distances coincide, landing exactly on the boundary does not
start a side gesture. Moving farther out can trigger navigation even though
progress is capped at the stroke distance.

In Free, move sideways from a row toward Forward to open its menu. You can
cross the scrollbar on the way. If you release after leaving the row but
before its menu opens, the selector sends nothing. Starting from the header,
footer or empty space cannot open a menu for a row you pointed at earlier.

**Full Mapping Forward.** If the selected row has a menu, move past the
deadzone on the Forward side to focus Intent. Continue to the entry stroke
and pause. The timer uses the Entry Dwell set for this hold. Back-Hover
Dwell applies only to Back. When the timer finishes, the row menu opens
with the pointer at its center. Dwell works with Gesture Awareness on or off.

With Gesture Awareness on, you can turn to open the menu sooner. The same
minimum focus time applies to Intent as to an [ordinary branch](#headless-spatial-menu-model).

- **Approach:** Reach the stroke **before** you turn. The line from where you
  crossed the panel edge to the corner at or beyond the stroke defines
  straight ahead. Extra input at the screen edge can start a dwell but cannot
  supply missing travel for either part of a turn.
- **Direction:** Move at least partly up or down. The new direction must be
  at least the usual turn angle away from **both** straight ahead and straight
  back along your approach.
- **Distance:** The net distance from the corner must reach the same minimum
  as for a branch turn. Several short movements can add up to that distance.

If you continue straight, you still need to pause. Reversing or nearly
retracing your path counts as withdrawal. For example, a 160° turn from
straight ahead is only 20° from retracing your path. A 120° turn is 60°
away and passes the angle test.

![After a horizontal approach from the left, the 120° turn falls in the shaded range above the corner. The 160° turn is too close to straight back.](../../assets/diagrams/full-mapping-turn.svg)

When a turn opens the row menu, the pointer's offset from the menu's center
equals your full movement since the corner.

Pulling back inside the stroke clears only the dwell timer. A short inward
turn can still finish there while Intent stays focused. Losing Intent focus,
changing the selected row or losing access to its menu clears both the dwell
and any unfinished turn.

At or beyond the stroke, moving the pointer restarts Entry Dwell. Scrolling
also restarts the full dwell if the exact scroll position changes, even on
the same row. Any valid nonzero wheel input clears the turn history, even
when the list is already at its limit.

With content intent off in Full Mapping, horizontal movement stops at the
Forward edge of the panel. The selector discards overshoot so you can reverse
immediately. You can still move vertically in the same frame, subject to the
[usual wheel lock](#selecting-rows-with-the-mouse-and-scroll-wheel).

While a side gesture holds the pointer at one height, vertical mouse movement
can still help identify a Back turn or a Full Mapping Intent turn. For
diagonal moves, only the portion that accompanies actual horizontal travel on
screen counts toward the turn. Going straight across to Forward clears the
Back-turn history. A single mouse movement can navigate at most once.

**At the screen edge.** A real panel-edge crossing takes priority. If the
pointer then reaches the edge of the screen, raw outward GUI input left over
after actual pointer travel can continue the bounded side progress for an
available side. Pointer sensitivity does not consume or rescale this
remainder. If the panel edge is on or beyond the screen edge and cannot be
crossed, outward input at that screen edge can start progress there instead.

Raw outward input beyond a shared deadzone and stroke counts for an available
side even when the pointer cannot move farther. Landing exactly on it still
does not count. Discard overshoot so a reversal acts immediately. This extra
travel never moves the pointer off screen or replaces the physical departure
needed to rearm held Back. Projection, resize and automatic pointer alignment
cannot rearm Back or cause side navigation either.

### Target-selection settings

The settings branch exposes the three target-selection toggles. See
[selection policy](selection_policy.md#selector-settings-branch) for what
each toggle changes on the next capture.

Each entry shows its localized name and state. Only the state word changes
color: green for ON and red for OFF. The name, separator and
[local-action border](#native-selector-presentation) keep their styling.
The wheel reads the live setting on every draw. An edit appears on the next
draw without reopening the wheel, but the hold keeps its captured target and
frozen raycast policy.

## Mouse ownership

**Before opening**, the optional gesture shortcut only observes movement.
Camera look and mouse ownership continue normally. If the virtual pointer
[replays movement](#pre-open-trajectory-and-resource-fallback) at opening,
the switch adds no jump or duplicate samples. The [system cursor](#system-cursor)
needs a reliable position before pointing can begin.

**Vanilla mouse grab.** The selector can release Minecraft's mouse grab only
while the wheel is open and no client screen is open. On a normal close it
restores the grab only if it released it and still controls the mouse in the
focused game window. A mouse that was free stays free. If the game loses
focus, a screen opens or another owner takes control, the selector gives up
the right to restore the grab. It defers mouse synchronization while a screen
is open. Changing the native cursor mode alone never grants that right.

**Virtual pointer.** The selector disables the native cursor only when it
owns input for the current window, the window has focus and vanilla does
not hold the grab. This hides and confines the physical pointer while
providing continuous, unbounded virtual positions. Vanilla's grab stays off,
so moving the pointer cannot turn the camera.

In that mode, the selector draws its own pointer. It reads virtual positions
only to calculate raw GUI deltas between successive positions at the GUI
scale. Vanilla camera sensitivity never applies. The selector applies its own
sensitivity later, to logical pointer movement. The input adapter does not
act as a client screen.

After a mode or virtual-coordinate reset, or a change in grab, focus, window
or scale, establish a fresh baseline so the first sample adds no artificial
travel. There is no reset or recentering on each frame.

**Wheel Left Click.** Only the two [click modes](#opening-and-selection)
claim this binding, and only while the wheel is open and owns input for the
event's window. The press acts immediately. Even a click on blank space
cannot attack or activate another action on that key. A press on this binding
during a system-cursor session is still consumed without action when the
pointer position is unreliable or the pointer is outside the window. Repeats
and releases never trigger a wheel click. Until its matching release, a
claimed keyboard key reads as up in that window for mouse re-grab, modifier
and debug checks, even if the wheel has closed. Unclaimed presses work
normally. See the
[binding conflict warning](../../UI/ping-feedback.md#wheel-binding-conflict).

**Mouse buttons and scrolling.** While the wheel is open it suppresses
vanilla's automatic re-grab on press. The selector consumes every scroll
callback for the window it owns before vanilla can act, even horizontal-only
or zero-vertical input. Only the [inventory list](#inventory-list) uses
vertical scrolling. Radial menus discard the amount without moving the pointer.
Outside selector ownership, scrolling passes through to vanilla unchanged.

**End of ownership.** Closing, changing windows, losing focus, a screen taking
over or an [interaction abort](capture.md#interaction-lifecycle-aborts) releases
only the selector's own cursor mode. It never overrides a newer owner's mode.
For the virtual pointer, taking or releasing native ownership does not move the
drawn pointer or alter gestures.

### System cursor

System cursor mode requires **Left Click Only** with
[Use System Cursor](../../config/client.md#spatial-selector-interaction)
enabled when capture starts.
The selector checks whether it can take control when the
[wheel opens](capture.md#baseline-release-and-actual-wheel-opening).

| Situation at opening | What the selector does |
| --- | --- |
| It takes control and the platform supports centering | Tries once to center the cursor. If the request fails, it uses the cursor's actual position without retrying. |
| It takes control on Wayland | Skips centering. Pointing starts when you move the cursor inside the window. Move it again after re-entry. |
| Another component holds the cursor in an incompatible mode | Leaves the mode and any mouse grab untouched. It will not take control before the wheel closes, even if the mode changes. |

While the selector controls it, the cursor stays visible and moves freely at
system speed. It works across [menus and lists](#submenu-centering-and-view-translation),
including inventory buttons and row menus, even after you release Ping.
Use the same [wheel controls](#opening-and-selection) with either pointer.

While the game window has focus, the wheel stays open if the cursor leaves
the window or its position becomes unreliable. The selector clears focus
from choices and rows and stops scrolling. Time away does not count toward
edge scrolling. A reliable position restores pointing unless
[Details is waiting for new movement](#returning-from-inventory). Losing
window focus ends the interaction.

## Cancel Marker selection

Aim at one of your own markers when you press Ping. Choosing Unping
confirms the choice made at that press, even if you or the marker moved.
The client chooses a candidate. Only the server decides whether an active
marker can be removed.

### Locking the choice at press

Use the physical press that supplies the aiming ray. See
[ordinary capture](capture.md#ordinary-and-asynchronous-capture) and
[long-press compatibility](../input/long-press-compatibility.md) for which
press that is.

1. Collect every **stored** marker owned by the local player whose target is
   in the current dimension. Include both `SYNCHRONIZED` and `STALE` records,
   even if they are not visible or have passed their local display deadline.
   See [client marker state](../markers/client-state.md).
2. Resolve positions at that press. Use a live entity's
   [trusted displayed top-center](../markers/client-state.md#live-entity-display-position)
   if available. Otherwise use the matching presentation position or fall back
   to the authoritative anchor as for other markers. For an external block,
   use the provider's resolved position or its authoritative anchor.
3. Use the press ray's origin and direction for the cone. Keep only candidates
   within the configured half-angle, including its boundary. Candidates at
   zero distance also qualify.
4. Choose the nearest candidate by world-space distance. An exact tie goes to
   the larger Marker ID. Lock that ID or the empty result for the interaction.

### Confirming Unping

Confirmation never casts another ray, gathers candidates again, resolves new
positions or repeats the cone test. Changes in the marker store can affect
the outcome but cannot change the chosen ID.

| State at confirmation | Result |
| --- | --- |
| Empty lock | No action or feedback. A newly arrived marker cannot fill the lock. |
| The player's own stored marker is still locally visible and its authoritative removal reason is `EXPIRED` | Dismiss that local record only. Send no request and change neither server state nor anyone else's display. |
| Any other case where the client has recorded authoritative removal, or the stored owner or dimension no longer matches | Send no request. |
| Otherwise | Attempt at most one removal request for the locked ID. A stale record alone does not justify local dismissal. |

The server checks active status and ownership. It can reject a request for a
stale, missing or unauthorized marker. For example, the server may already
have removed the marker without the client yet seeing that removal.
Another player's marker can never be cancelled. These no-ops and rejections
are silent under [target validation](../authority/target_validation.md).
The client never retries with a farther marker. Removing a valid winner
triggers [server winner recomputation](../authority/ping_winner.md).

## Back-hover return state

When [hover navigation](#opening-and-selection) is available, keep Back
focused for the Back dwell interval to **return one level**. Neither gesture
setting disables dwell. An explicit [Back click](#radial-clicks) does not
wait for the timer.

The standalone headless model shares one timer and one held-Back block across
all radial menus, the inventory list and item or fluid menus in a hold.
It freezes the resolved duration at session start. The follow choice uses
Entry Dwell from the same snapshot.

1. **Start:** In a radial menu, focus Back beyond the deadzone and reach the
   stroke measured from the menu origin. The Ping Key Only list measures from
   the panel edge, including permitted screen-edge travel. For the [inventory
   Back button](#inventory-buttons), focus the button itself without a stroke.
2. **Wait:** Moving within eligible Back focus does not restart the timer.
   Falling short of a required stroke or changing focus or menu clears it.
   Regaining eligible focus starts a full dwell at that sample's time.
   A clock rewind keeps the original baseline and reports minimum progress.
   Drawing [the Back line](#native-selector-presentation) reads the dwell
   window without advancing navigation.
3. **Return once:** At the threshold the model triggers one return and blocks
   further returns from the same held focus. Retraces and turns use the same
   block. A gesture and a due dwell on one sample return only once, even if
   the parent's Back lies in the same direction.
4. **Rearm:** Effective physical movement must take focus out of Back. Losing
   focus through projection or while stationary does not count. Neither does
   outward input that produces zero travel. Leave and re-enter deliberately
   for one more return. Ending the interaction clears both timer and block,
   so the next session starts unblocked.

### Accidental-return protection

Only a qualified forward turn into a radial submenu enables accidental-return
protection, even when Back shortcuts are disabled. The inventory list and its
externally opened item and fluid menus do not qualify. Check the first Back
focus of that visit, including the turn endpoint, even if the pointer passed
other choices first. Back freezes if both conditions hold:

- The first focus occurs within 500 ms of entry, including the deadline.
- From the child origin, the pointer deviates from the parent direction by
  **more than** half of `min(30°, Back sector width)`. A straight first
  approach uses up the opportunity just as an off-axis approach does.

This check precedes Back shortcuts on the same sample and can trigger before
the stroke. While frozen, Back retains its normal focus and release behavior
but accepts neither dwell nor shortcuts. Moving to the centerline or inside
the stroke while still in Back does not thaw it. An effective physical move
out of Back (including into the deadzone) or a freeze lasting **more than
5000 ms** thaws it. If still eligible on timeout, dwell starts from zero on
the thaw sample. Frozen movement earns no shortcut credit. Unprotected
shortcuts keep their own gates and need not wait for the dwell stroke.

Only effective physical input counts as entering or leaving Back for this
protection. Projection, resize, relayout and content updates cannot simulate
either event. A thaw does not reset the separate held-Back block. Ending the
visit or replacing its surface discards active ice without a shatter.

The preference keys, including the follow sentinel, and their local authority
are owned by
[client configuration](../../config/client.md#spatial-selector-interaction).
