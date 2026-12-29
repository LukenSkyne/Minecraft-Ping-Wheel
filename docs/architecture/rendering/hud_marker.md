# Marker HUD drawing

This page defines how the HUD draws and arranges marker icons, text rows, and
off-screen direction arrows. [Client marker state](../markers/client-state.md#hud-winner-slot-and-presentation-selection)
defines which records are presented.
[Client configuration](../../config/client.md#direction-indicator-safe-area)
defines direction-indicator placement, safe-area insets, retraction, and
clipping. [Marker HUD batching](hud_batching.md) defines geometry collection,
submission, and flush order. World outlines are separate. See
[outline rendering](outline.md).

## Drawing inputs

The primary marker supplies the author, target name, marker color, and, when
available, the item stack drawn as an item icon. The marker color is its Ping
Type outline color from the [fixed catalog](../identity/catalogs.md). The item
stack comes from the authorized
[presentation projection](../presentation/presentation_snapshot.md#basic-target-fields),
so the HUD does not substitute a locally observed item entity. Item-icon
visibility and its optional backplate are separate local
[client preferences](../../config/client.md#sound-reach-and-local-presentation).

## Display failures

An unavailable authorized item icon can fall back to the ordinary marker.
Failure to prepare a portrait, a label, or a direction indicator omits only that
element where possible. A source that fails preparation contributes no old
rows. If the primary view fails, the HUD skips the ordinary marker and its
property rows for that frame without promoting a sibling. Inventory tracking
can still use the primary's fallback position. A failed frame refresh publishes
no previous frame in its place. The next frame can retry. The
[last trusted entity position](../markers/client-state.md#live-entity-display-position)
remains available for the same target.

An unreadable arrow mask falls back to a transparent mask. Shader publication
failures propagate to the resource reload owner. An unavailable shader means the
arrow mesh is skipped. Drawing failures follow the
[rendering isolation boundary](../security.md#isolation-and-resource-lifetime)
and the [batch cleanup rules](hud_batching.md#private-ordered-queue).

## Painted forms

| Form | Body or fill | Outline or backplate |
| --- | --- | --- |
| Authorized item icon | The native item model in its own colors | Optional translucent, slot-shaped backplate in a darker shade of the marker color |
| Default HUD diamond | Marker color | RGB-inverse marker color |
| Direction arrow | Marker color | RGB-inverse marker color |

RGB-inverse means each red, green, and blue channel is complemented
(`255 - channel`) and the marker color's alpha is retained. When enabled, the
backplate is centered behind native item models only.

The icon forms, including the optional backplate on an authorized item icon,
apply to ordinary on-screen markers and to the icon drawn with an off-screen
direction arrow in both `CROSSHAIR` and `SCREEN_EDGE`. Every direction arrow
uses the arrow form, including one drawn next to an item icon.

## Target information rows and colors

All markers for a target share one local line limit. Allocate the
[property rows](../presentation/presentation_snapshot.md#property-ping) above
the name line, starting with the default row when present. Fill remaining
places with inventory tracking rows in source order, starting immediately above
the last property or directly above the name line. Separate tracking selections
keep their own rows even when their labels match. A failed measurement leaves
its allocated slot empty.

The HUD determines active content before applying the row limit, so hiding rows
leaves the color decision intact. Active content is any displayable property
row other than a neutral default, any selected dropped-item part, or any
nonempty inventory tracking contribution for the target, including grey tracking
rows. A neutral default row takes one place, keeps its original color, and
allows name coloring. An unselected dropped-item count also allows name coloring.

- **Target name.** Active content suppresses name coloring, so the name keeps
  its original appearance unless the [item ID itself is
  marked](#dropped-item-hud-line). Without active content, [the composed
  name](names_chat.md#route-independent-target-names) keeps its appearance when
  name coloring is disabled. When enabled, name coloring replaces every
  character's RGB with the marker color while retaining other styles. With
  preservation also enabled, a single explicitly colored character in the
  localized name preserves the entire name.
- **Content rows.** With content coloring enabled, each active property or
  inventory row uses the whole-marker color of the marker that supplied it, not
  its annotation Ping Type's color. With content coloring disabled, rows keep
  their original styling.
- **Grey inventory states.** A grey inventory state overrides content coloring
  for its row and keeps its grey color.

These rules apply only to the target name and its information rows. The
distance and the marker author's own label have independent colors.

## Easter egg line

When **Show Easter Eggs** is enabled, the HUD draws the
[current cue](../markers/easter-eggs.md#playback) selected for the target as
one localized line. By default, the line sits above the visible property and
inventory tracking rows. The line uses the extra text scale and the ordinary
label background and leaves the name and content colors unchanged. It takes no
`maxTargetInfoLines` slot, so it remains visible at a limit of `0`.

An active cue reserves its line even when its text is empty or transparent.
The HUD centers the line using the full text and any side icons. For the
[`TYPING` preset](../markers/easter-eggs.md#visual-presets), it measures the
text after expanding ellipses and reserves space for the cursor. The first
character stays in place as the client types and deletes. Text animation
leaves the background, side icons and neighboring rows in place.

A replacement cue temporarily hides the property and tracking rows and takes
the position directly above the name. The hidden values continue to update.
When the cue ends, the HUD applies the ordinary row rules to the latest values.
The [script catalogue](../markers/easter-eggs.md#script-catalogue) defines each
script's cues, placement and decorations.

## Dropped-item HUD line

For `dropped_item`, append the count to the name as ` x n` (ASCII `x`),
including ` x 1` for a single item, whenever a count is available. The suffix
uses the available target count and never the item icon's stack count. The name
and count use independent scales, align along the bottom, and share one centered
background. The taller text part sets the text background height. The name line
takes no property-row places, so both parts remain visible at a row limit of
`0`.

With content coloring enabled, each selected part takes the color of its own
source marker:

- **Count:** the suffix is white unless the count is selected and content
  coloring is on. Selecting only the count leaves the name in its original
  colors.
- **Item ID:** selecting the ID makes the entire name subject to content
  coloring. When enabled, it replaces every character's RGB, preserving other
  styles regardless of the name coloring and preservation settings. When
  disabled, the name keeps its original styling.

### On-screen dropped-item layout and fallbacks

For an on-screen `dropped_item`, the projected point shows the ordinary Ping
icon: the default diamond or a replacement texture supplied by a resource pack.
The item model and its optional backplate sit beside the name. This layout
applies to all Ping Types whether or not the world outline is visible.

A target is on screen when it is in front of the camera and its projected
point lies within the full GUI viewport, including its edges. Direction
indicator settings and safe-area insets do not change that boundary. As soon
as the point leaves the viewport, any visible part of the ordinary marker uses
the same layout as other targets: the item icon occupies the projected point
when available. A target behind the camera has no ordinary marker. In both
off-screen cases the direction-indicator mode determines whether an arrow and
companion icon appear.

When measurement succeeds, the HUD centers the name and any count suffix
together over the projected point. The optional item icon sits to the left of
the text background and does not shift the text. Before distance attenuation,
the gap between the icon's square placement box and the background is 3 GUI units.
The placement box accommodates the optional backplate when drawn, and its bottom
aligns with the bottom of the text background. When the placement box is taller
than the text background, it extends upward only. The text is not raised and
the text background does not extend under the item. Property and inventory
tracking rows above the name line clear the taller of the text background and
the placement box. Ordinary drawing and inventory tracking compute rows above
the name line independently, each from its own projection and viewport.
Inventory tracking does not depend on ordinary drawing succeeding. The distance
and author labels stay tied to the ordinary Ping footprint, so the item icon
does not move them.

The in-place Ping, item icon, and optional backplate use the icon scale. The
item icon keeps its native colors. The backplate preference affects only the
item icon's own backplate. Distance attenuation applies to the whole group,
including the item icon, its optional backplate, and the gap.

| Name line preparation | Item icon available | Item icon unavailable |
| --- | --- | --- |
| Measurement succeeds for the name and any available count suffix | Text stays centered, with the item icon left of its background | Draw centered text only, reserving no icon gap or height |
| Name or available count suffix fails measurement | Draw only the item icon and its optional backplate, horizontally centered on the line | Omit the row drawing, leaving no partial text or stray background |

An item icon is available only when item icons are enabled locally and the
primary marker supplies a nonempty authorized stack with a resolvable item ID.
The localized unknown-name fallback is a displayable name. A missing count
omits only the suffix. The item icon can still appear beside the name.
If measurement fails, the item keeps its planned vertical position. The row
retains its full height, including the allowance for any count suffix. The Ping
and other rows stay in place.

## Independent scales and layout

For an on-screen marker, the icon stays centered on the projected point. Above
it, the distance, target name, property rows and inventory tracking rows stack
outward in that order, followed by the [Easter egg line](#easter-egg-line)
when shown. The layout skips rows hidden by the line limit or a replacement
cue. The full author label sits below the icon. Spacing accounts for label
backgrounds, portraits and the selected icon's footprint, including its
backplate or outline when drawn. Changing one
[client scale](../../config/client.md#sound-reach-and-local-presentation) can
move neighboring rows without resizing them.

Distance attenuation applies to all rows and to the icon, including the
off-screen companion. The direction arrow uses the icon multiplier without
distance attenuation.
