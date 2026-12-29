# Rendering verification

[Verification index](README.md) · [Manual and integration scenarios](manual-integration.md#manual-and-integration-scenarios)

This page inventories name, geometry, presentation-subject and overlay coverage,
and the renderer seams that connect them. Its checks use several evidence layers:

- Data and layout checks inspect computed values, geometry or recorded draw inputs.
- Headless recording checks capture transforms, vertices, submissions and queue state without a GPU.
- Separately run GPU probes inspect pixels or native draw calls in a hidden window. They do not show a running game.
- Checking live appearance and interaction requires a game client.

## Name and geometry outcomes

- `WheelSectorTest`, `EntityBlockGeometryRunnerTest`, `EntityBlockGeometrySourceRegistryTest` and `VoxelShapeRenderUtilTest` cover wheel sector colors, entity-block source modes and per-attempt `RENDERED`/`EMPTY`/`FAILED` outcomes, and behavioral native-edge rendering.
- `TargetNameComposerTest` and `TargetNamePlainTextTest` cover name composition and the UTF-8 byte bound.
- `ClientTargetNameDecoderTest` and `TargetNameDiagnosticsTest` cover client target-name decoding and the injected entity-name lookup, including fallback and disclosure behavior. The decoder test captures `DEBUG` output for a malformed name and checks for one bounded line with the marker ID and source frame.
- `OutlineDiagnosticsTest` and `BlockPresentationResolverTest` cover outline source, registry and resolver diagnostics.
- `BlockOutlineDiagnosticsTest` checks decisions across native-glow attempts, multipart coverage, discarded successes and the late edge pass. It distinguishes an empty shape, a failed read, a partial write and a failed submission. It checks that diagnostic limits do not limit rendering.
- `EntityOutlineDiagnosticsTest`, `EntityOutlineClientPathDiagnosticsTest` and `EntityOutlineRenderPathDiagnosticsTest` exercise ordinary route selection and optional-source results through headless entity fixtures. The client path distinguishes a failed lookup from an ordinary miss and checks that each target reports its next successful render once.

These are headless data and diagnostic checks. They do not measure visible pixels.

## Direction-indicator placement

`DirectionIndicatorGeometryTest` drives the production placement seam from a
real perspective projection. Its cases cover:

- `OFF` suppression, on-screen and viewport-boundary suppression.
- The distinct `CROSSHAIR` and `SCREEN_EDGE` placements. `CROSSHAIR` cases use the projection center for forward bearings instead of the safe-zone center and check the behind-camera negative-depth perspective-mirror correction. `SCREEN_EDGE` cases check forward and behind safe-zone bearings across symmetric and asymmetric four-side insets, including independent per-side clamps for short and odd viewports. Zero-depth targets keep their unmirrored bearing in both indicator modes.
- Frame-local viewports, so a resize uses the new rectangle rather than a previous one.
- Small crosshair radii. The icon cases check inside placement, exact fits and outside placement for item, custom-texture and default icons. They include opposite and diagonal bearings, near and far distance scales, and symmetric results for cardinal directions at the fit threshold.
- Sufficient `SCREEN_EDGE` baseline spacing and its minimum expansion when a subpixel arrow rim would otherwise cover a small item. Non-finite icon scales are rejected.

`DirectionIndicatorLayoutTest` checks the furthest fitting position for each
bearing against the four-sided GUI clip. Cases include disjoint inside and
outside fit ranges, rotated arrow corners, each icon footprint, and groups that
fit exactly at the float coordinates submitted by `PoseStack`. It also uses
supplied framebuffer scales to check the outlined-form physical-pixel floor and
poses item, diamond and replacement-texture extents against the clip. Item cases
distinguish the scaled backplate from the bare native icon when choosing the
companion's side, spacing and fit. Other cases exercise clips too small for the
group or arrow, an empty clip, and resizing back to a viewport where the
requested radius fits.

The [direction-indicator safe area](../../config/client.md#direction-indicator-safe-area)
owns the behavior. These are CPU geometry and layout fixtures with supplied
projections and viewport sizes. They draw no indicator, and live appearance
remains under the [direction-indicator scenarios](manual-integration.md#direction-indicator).

## Marker sizes and label layout

`CrosshairIndicatorBatchTest` records text transforms, portrait and background
quads, and native item scales. It checks that changing the icon alone moves
labels without resizing them, that portraits follow the correct row in compact
and full views, and that item and fluid tracking rows follow the last allocated
property or the name if there are no properties. Mixed scale extremes exercise
spacing around bare and backed items, replacement textures and the diamond rim.
In both pointer modes, near and far markers distinguish the companion's distance
scaling from the arrow's fixed scale at a given icon setting. These CPU checks
use a recording font, not rasterized text.

The same fixture records both drawing passes. Contrasting primary, source and
annotation colors distinguish which one reaches each row. Cases include grey
inventory states with coloring on and off, neutral and explicit defaults in the
same position, and a hidden selection that prevents name coloring. Equal text on
distinct property paths and repeated plain provider text both keep separate rows.
A late default in a full list, consecutive tracking sources and a failed
measurement that retains its slot exercise the shared line limit.

For dropped items, unequal text widths and fractional scales check that the name
and count share one centered background and align at the bottom. The fixture
swaps the taller part and checks spacing to properties and tracking. Zero,
single and full row limits exercise independent source colors, fallback after
removal and the space available for other properties. When the name or an
available count suffix fails measurement, the row leaves no partial text or
stray background and the other rows keep their recorded positions. With an
available item, the fixture records one item painter call and the optional
backplate, centered horizontally at the planned vertical position. The ordinary
Ping remains at the projection in each failure case.

A real non-empty stack supplied by the primary view exercises the on-screen
dropped-item layout. The cases vary the backplate, near and far distance and
the count suffix. Loot, Attention and Danger each appear with both default and
replacement Ping textures. The projected point keeps one ordinary Ping, and the
fixture records one item painter call beside the name line with an optional
plate. The default Ping is a diamond body in the marker color with complemented
rim quads. A replacement Ping is one textured quad in the marker color. The
recorded Ping quads match the no-item control. A separate ordinary marker at
unit scale supplies the reference size for the Ping body. The fixture checks
its width and height after icon scaling and distance attenuation, excluding
the diamond's rim. The item placement box sits left of the shared name and
count background with its bottom aligned to that background. The gap and item
scale follow the distance factor. With the row limit set to zero, the distance,
name, optional count and author have the same text transforms as the no-item
control at the same scales and distance. The name-line backgrounds also match.
The fixture checks the long name with a count and the unknown name without a
count. It verifies one measurement per text part, horizontal centering and one
host flush.

Other cases vary mixed icon, target and extra-text scales, the backplate and
the count. The inline item keeps the icon scale attenuated with distance.
Against a no-item control at the same scales and distance, the distance, name,
count suffix when present and author keep their text matrices, and the
name-line background is unchanged. When the item placement box is taller than
the text background, property and inventory tracking rows move up together and
keep their original gap and stride.

A separate test draws inventory tracking rows without drawing the ordinary
marker. It checks where the first tracking row starts in three cases:

- For a matching drop, the row moves up when the tracking point is on the
  viewport edge and the primary view projects just outside.
- For the same drop, the row stays at its usual height when the tracking point
  is just outside and the primary view projects onto the edge.
- When the target differs but the marker ID matches, the row stays at its usual
  height even though both points are on screen.

Unavailable inline items from a missing stack, an empty stack or disabled item
icons leave the ordinary Ping at the projection with no item painter call or
plate. Their recorded Ping quads, text matrices and backgrounds match the
missing-stack case, with no reserved width or row lift. In this fixture's
400×240 viewport, the four edge midpoints keep the ordinary Ping and inline
item. A point 0.25 units outside an edge restores the ordinary layout with an
item painter call at the projected point and no ordinary diamond, and returning
to the edge switches back. With an available item outside the viewport, `OFF`
hides the arrow and records only one item painter call at the projected point.
The other two modes add an arrow and a companion item call inside the viewport.
The companion call shares the arrow depth. The `CROSSHAIR` case records the
companion under a child clip, and the fixture checks the parent clip is restored
afterward.

`LabelTextStyleTest` records the visual characters and styles passed to the font.
It checks whole-name preservation, forced color with other styles intact,
localized and legacy formatting, and reuse of the same name with different marker
colors. Direct and batched draws alternate the selected item field to check that
name colors, bold and italic styles stay out of the count.

`MarkerOverlayStatePresentationLookupTest` checks the marker view lookup used to
position inventory tracking rows. Position and item-icon availability come from
the same prepared view. A different target, a dimension mismatch or a replaced
payload cannot reuse that information. An observed label snapshot and an already
prepared sample remain detached from later replacements.

`InventoryTrackingPreparationDiagnosticsTest` exercises hidden tracking, removal
between preparation and draw, and reuse after the limit increases. Opposite chest
halves share a position while equal labels keep distinct quantities and colors.
Cases include a failed source and its recovery, revoking one creation snapshot,
retaining a stale marker after tracking ends, batch removal, cancellation during
distance sampling and session replacement. `InventoryTrackingRendererTest` checks
the candidate bound and that preparing ordered, detached rows leaves the tracking
entries intact. `InventoryTrackingRendererDiagnosticsTest` records the colors and
row order when inventory renders without an ordinary view.

`MarkerHudPreparationTest` and `EntityMarkerPointTest` exercise failed view
preparation, a failed frame refresh, retained entity positions, item and color
fallbacks and recovery. The HUD fixture distinguishes a failed primary from a
failed sibling, checks source order and dimension changes, and removes markers in
both the first and last update callbacks. It verifies that other targets survive
and already prepared rows from a cancelled source disappear. It also resolves an
XP orb by runtime ID and distinguishes an absent orb, a removed orb and a live
replacement. `CrosshairIndicatorBatchTest` distinguishes native drawing, host GUI
flush and shared mesh submission failures. It checks that each propagates the
original exception with one report. In both pointer modes, a failed host flush
carries no marker identity.

The fixture also injects a failure in the inline item painter. It records one
host flush and checks that the renderer submits the earlier marker and the
backplate once each before the painter fails. The renderer restores the parent
clip, depth state and pose without replaying pending geometry. The original
exception propagates.

These dropped-item checks record CPU geometry, text transforms and item painter
calls. They do not verify live pixels, world-outline overlap or visibility,
resource-pack model bounds or translucent blending, or live font rendering and
GUI scaling. See the
[dropped-item on-screen layout](manual-integration.md#dropped-item-on-screen-layout)
and [marker text scenarios](manual-integration.md#marker-names-and-extra-information).
Live multiplayer display remains unverified.

### Easter egg line coverage

**Timing and sources.** `MarkerHudPreparationTest` measures playback from
each marker's first acceptance using a controlled millisecond clock.

- One millisecond before two cues change together, the HUD reads the clock
  once for all sources. After a switch to a dimension with no eligible
  sources, it makes no clock reads.
- The prepared sources follow server order even when markers arrive in a
  different order. They exclude a marker past its display deadline and include
  a marker with a cue but no property rows. A `NONE` marker has no cue.
- Refreshing the same marker ID keeps playback on schedule. When the last
  active cue ends, ordinary rows remain.
- `RICKROLL` starts one second after `UNDEFINED` on the same target. Both
  sources have a cue one millisecond before `RICKROLL` ends. At eight seconds
  of `RICKROLL` playback, only `UNDEFINED` still supplies a cue. Its second
  message is already six seconds into its animation.

`EasterEggTest` checks each built-in cue's translation key, preset, duration
and elapsed time at its start and one millisecond before its end. Only
`celebration` sets the fireworks flag. No built-in cue replaces ordinary rows.
The test finds no frame before playback starts, at the script's own end or
for `NONE`. For `RICKROLL`, it checks that no frame is present at 8000 ms
or 9999 ms.

**Text animation.** `EasterEggAnimationTest` samples cues at controlled
times and records each change to the text prefix. It checks these cases:

- A Chinese character, a letter with a combining accent, a supplementary
  character and a joined emoji each appear in one step and disappear in
  reverse order. The prefix includes or removes a formatting code together
  with its character.
- Single and double ellipsis characters and runs of three or four periods
  each yield three ASCII periods. A separate timing check compares `a...`
  with `v1.2`. The three dots type more slowly than ordinary characters.
  The single period keeps the ordinary pace. Deletion intervals stay uniform.
- A 240-character translation types faster per character than a short one.
  The complete long text stays visible for at least half the cue.
- Sampling earlier times or substituting text of the same length preserves
  the cursor's on and off phases for the tested strings.
- The static preset keeps the full text. Pop and shimmer are transparent at
  both ends and fully opaque in the middle.
- On an uncolored line, the first fully opaque shimmer sample puts the
  strongest gold on the first character. Earlier samples add no color. As
  the peak crosses the middle, the trail fades toward the left and extends
  farther than the leading edge. The test samples until the first character
  turns gold again, then jumps back to the middle of the first sweep and
  checks that the same color intensities return.
- Repeated reads of a shimmering sequence preserve explicit colors and style
  flags, even after an interrupted read. The original sequence stays unchanged.

**Row placement and color.** `CrosshairIndicatorBatchTest` records text
transforms for each script other than `NONE`.

| Case | Observation |
| --- | --- |
| A property row and a tracking row fill the two available slots | The cue sits above both. Turning off **Show Easter Eggs** removes the cue and leaves both rows' text transforms unchanged. |
| Line limit of zero | The cue takes the first slot above the name without a gap. |
| Name coloring enabled | A cue alone allows name coloring. At a line limit of zero, hidden active content still suppresses it. |

In a separate case, the test supplies a replacement frame. The cue takes the
first extra slot and hides only the property and tracking rows. The name,
count, author, item painter calls and backplates stay unchanged. Removing the
replacement reveals the updated property and tracking values.

**Animation in the HUD.** The same recorder uses a font with different
advances for wide and narrow characters. An older celebration competes for
the same line. When the selected text is empty or transparent, the recorder
receives no rocket mesh from that older source.

| Case | Observation |
| --- | --- |
| Typing, holding and deleting text with an ellipsis | Partial strings reach the font in order. The text origin and background stay fixed. During the hold the recorder alternates between four edges around an open center beside the text and no cursor geometry. |
| Both ends of a fade | Sampled text calls never carry alpha values from 0 to 3, which the native font would promote to opaque. The recorder sees intermediate alpha values on entry and exit. |
| A pop compared with a static label | The text changes scale around its center even at full opacity. The background, icon and author transform stay fixed. |
| A shimmering celebration | The recorded glyph colors show more gold on the left, then on the right. The text transform, background and untinted rocket quads stay fixed. |

**Celebration rockets.** The same test suite records two cases: a nearby
marker with item icons off and a distant one with icons on. The cases use
different extra text scales. In both, the font measures the cue once and the
Ping icon stays at the projected point. Only the case with item icons on calls
the item painter.

After the label background, the renderer submits one untinted `POSITION_TEX`
mesh. Its two quads flank the text inside the scaled background at the same
depth as the cue. Separate cases check the following outcomes:

- With **Show Easter Eggs** off, the recorder receives no rocket mesh.
- If measuring the cue fails, the renderer submits no rockets. When measurement
  succeeds on a later frame, both rockets share one mesh and the cue row has
  no gap below it.
- For two overlapping celebrations, each pair keeps its marker's text depth.
  The recorder counts one host flush.
- If the callback throws after recording the first rocket mesh, the original
  exception propagates. The renderer restores graphics state and pose without
  submitting the mesh again.

**Translations.** `EasterEggLocalizationTest` follows the cue boundaries in
each script and checks every cue in all eight bundled locales. Each translation
must be a nonblank string with no placeholders that consume arguments.
The test compares the fallback component's
text with the resource value after replacing `%%` with `%`. It allows extra
keys and does not require fixed wording.

The timing and resource tests neither switch languages in game nor draw text.
The graphics recorder captures measurements, transforms and submissions. It
cannot verify localized text on screen, rocket textures, blending, pixels or
the live HUD. See
[New Year Easter eggs](manual-integration.md#new-year-easter-eggs).

## Marker HUD batching and submission

`CrosshairIndicatorBatchTest` records scissor calls, GUI flushes and submitted
CPU meshes from the production overlay. It compares one and several separated
ordinary diamonds and `SCREEN_EDGE` pointers. More markers add geometry without
adding submissions or GUI flushes. Overlapping replacement icons check tint
order, including repeated colors and a pointer sharing its ordinary icon's depth.
A native item between two diamonds checks that the earlier mesh is submitted
before the item and the later one after it. Empty or fully filtered frames leave
the caller's buffers alone.

The `CROSSHAIR` cases check the two boundary flushes, scissor lifetime, tint
grouping, per-target Z slots and exclusion of ordinary, unprojected and
wrong-dimension markers from the clip. Item cases check plate alignment, disabled
depth writes during plate submission, writable depth for the model, and
restoration after failures. Earlier clipped quads can stay buffered across a
disjoint plate but must precede an overlapping one. A large batch checks that
bare items leave the queue intact and that a visible plate drains it under the
same clip when the overlap tracker is full. The
[marker HUD batching contract](../../architecture/rendering/hud_batching.md)
owns ordering and flush boundaries.

The native-helper origin and cleanup cases cancel the native item depth offset
for flat and GUI-3D reference origins, restore the caller pose after a native
item failure, and restore the parent clip and depth-test state after item or
submission failures. A failed ordinary submission or native item draw must not
replay pending geometry.

The ring and full-ARGB cases check the default diamond's body and complemented
rim, a translucent rim that never paints under its body, arrow body grouping by
full tint, and the direct path's matching rim around the body.

`MarkerHudBatchTest` uses a recording font to check that separated label rows can
share submissions, while a glyph extending under a later translucent background
keeps its place in the draw order. It also checks font pages, portrait layers,
transformed vertices, pending host work and disposal of unsubmitted geometry. A
large run of off-screen glyphs checks that private buffer reuse retains every
quad with a single host flush. Interleaved native items, text and a portrait check
submission order with and without backplates.

`RenderColorPolicyTest` covers RGB-only inversion with alpha retention and checks
that translucent backplates darken the marker tint without swapping color
channels. `DirectionArrowTextureDilateTest` covers non-square alpha dilation, low
and partial alpha, and horizontal reach that must not wrap into the next row.
`DirectionArrowTextureQuadTest` checks that arrow corners and depth match an
ordinary textured quad, including at a 185° rotation. It checks that tiny arrows
encode the opposite corner's coordinates in `UV0` without losing precision and
that ordinary and zero-size arrows retain their original texture coordinates.

`DirectionArrowTextureReloadFailureTest` checks that a missing shader fails the
reload and that the HUD skips drawing the arrow without consuming the caller's
mesh. It runs without a GL context.

The automated fixtures above use supplied viewport and framebuffer scales.
They record CPU geometry and calls without creating or resizing a game window,
dispatching window input or submitting GPU work. They do not measure pixels,
GL submissions, translucent blending or frame time.

The [nested scissor](manual-integration.md#pointer-renderer-and-nested-scissor)
and [native item depth](manual-integration.md#native-item-depth) probes require
separate runs in a hidden OpenGL window. For framebuffer and draw-count
comparisons, see [marker HUD submission and overlap](manual-integration.md#marker-hud-submission-and-overlap).
For backplates, native models and small arrows, see the
[marker outline GPU scenario](manual-integration.md#marker-outline-gpu-scenario).

Live HUD checks still need different window sizes and GUI Scales. See
[icon placement, retraction and clipping](manual-integration.md#icon-placement-retraction-and-clipping)
and [marker bodies, outlines and backplates](manual-integration.md#icon-colors-backgrounds-and-shader-reload).

## Selection toggle notice

`SelectionToggleNoticeRendererDiagnosticsTest` distinguishes a skipped
preparation from failures in blend setup, text drawing and cleanup. It injects a
`ServiceConfigurationError` during drawing and checks color restoration and pose
cleanup. A second failure during cleanup must preserve the original exception and
produce no second report.

These are headless renderer-seam checks. They do not verify on-screen appearance.

## Container presentation subjects

`VanillaChestPresentationTest` exercises the production loaded-state chest
resolver and its ordered snapshot path. Its cases cover malformed, missing, single
and wrong-kind metadata, an unavailable source or replacement, one-half emission
and identical ordered snapshots across paths. `BlockPresentationContextTest`
covers loaded-state source gates for known containers and tanks.

The [presentation contract](../../architecture/rendering/presentation_subjects.md#vanilla-chests)
owns source ordering and coverage. These are headless presentation fixtures with
supplied world and registry state. They do not render chest models.

## External block frame presentation

`ExternalBlockFramePresentationTest` exercises the production external frame path
with a synthetic bound plot and frozen render pose. `BlockModelOutlineStateTest`,
`BlockOutlineStateTest` and `VanillaChestPresentationTest` cover the related state
and prepared-snapshot seams. `NeoForgeExternalBakedModelReadTest` exercises the
NeoForge adapter through a restricted view. Together they cover resolution,
selection, state, native-AO and native-edge seams. `CreateVaultProductionBoundaryTest`
and `CreateFluidTankProductionBoundaryTest` provide ordinary-topology controls at
the same frame entry.

`ExternalBlockFramePresentationTest#clientLevelReplacementDropsPreparedExternalSnapshotsBoundToTheOldWorld`
checks that a client-level change clears prepared external snapshots bound to the
old world.

`EntityBlockGeometryTransformTest` checks large-coordinate placement and the
origin guard through the production pose path. `BlockPresentationResolverTest`
checks both public `resolve` entry points, including the ordinary-versus-external
view split.

These are headless presentation and pose fixtures. Live Sable external blocks
remain under
[Sable manual and integration checks](integrations.md#sable-manual-and-integration-checks).

## Base-fluid icon presentation

`SpatialFluidIconRendererTest` records production draw dispatch through a
recording sink. It checks the native and legacy sprite decisions, text-only
fallback, repeated observations beyond the history bound and recovery.
`SpatialFluidIconQuadTest` injects failures in the host flush, private draw and
state restoration, including a failed cleanup after a failed draw. Resource
replacement and graphics state are simulated. `FluidSpritesTest` covers native,
linkage and service configuration failures without a negative cache.

These are headless dispatch, recording-sink and simulated-state fixtures. The
renderer fixture records choices and sink calls, not pixels on screen.

### Low-opacity quad regressions

`SpatialFluidIconQuadTest` checks the stock entity-translucent-emissive shader
assets and `GameRenderer` binding, then records production mesh, uniform and
submission state through a CPU oracle and fake GL-state seams. Its boosted-fade
case keeps the native texture alpha bound while only the composed fade changes.
This is CPU mesh and uniform evidence, not framebuffer output.

## Selector overlay layout and frame rendering

`SpatialWheelFailureTest` injects failures before painting, during node and
inventory-row drawing and at batch boundaries. It checks that item copy and model
lookup failures can be isolated, drawing errors keep the original exception, and
an interrupted frame cannot acknowledge a choice. The clipped text cases compare
the known unmanaged HUD entry with managed and unknown calls. They check that
cleanup never submits a partial glyph or retries a failed clip close.

`SpatialInventoryBatchTest` counts the nonempty meshes that Minecraft's font
renderer builds for names, quantities and group labels. It checks that one
mesh can carry text from several rows in both modes. The tests read back
vertices to check color, fade, lighting and the order of overlapping glyphs
from different font textures. Wide digits and an ellipsis test whether
clipping a column cuts the correct part of each glyph. The selection stays
behind the text, the pointer or frame-edge ruler stays above it, and an
oversized icon stays inside its slot.

One test switches font textures on every other character and counts how
often the whole GUI flushes. Another checks every glyph in long labels as
the batch fills up, including a label too long to fit in one batch.

`SpatialInventoryBatchFailureTest` interrupts the next row while the first
is waiting to draw. It checks that neither row reaches the host. Other cases
fail during a write, submission or clip change. The tests check that cleanup
restores the pose and shader state, attempts each clip close only once and
never replays the batch. A failed frame cannot confirm a choice drawn in the
previous frame. A glyph lookup failure identifies the row in the log.
Failures while submitting a shared batch identify the stage alone.
In managed or unknown contexts, cleanup leaves incomplete text in the
host's queue.

With depth writes off, the same fixture draws a faded row followed by a
full row. It checks that depth writes are still off when the renderer
submits the full row's text.

`SpatialOverlayRendererTimingTest`, `SpatialOverlayTransitionsTest`,
`WheelOverlayRendererLayoutTest`, `SpatialOverlayRendererStyleTest`,
`SpatialOverlayRendererSectorTest` and `WheelOpacityTest` cover CPU overlay
timing, layout, alpha-only opacity gain, final-byte saturation, above-full-coverage
input and chrome independence. Render inputs accept zero alpha for an internal
underlay or text composition. The persisted wheel and target preference floors,
and the trail's own zero/Off value, are configuration coverage under
[configuration verification](configuration-ui.md#inventory-and-spatial-selector-configuration).

`SpatialOverlayRendererStyleTest` checks that the default style and styles
created without a cursor setting use the virtual pointer. When the test
explicitly enables the system cursor, the renderer skips the trail and gives
it zero alpha even at full trail opacity.

`SpatialOverlayRendererGuideTest`, `SpatialOverlayRendererGuideBatchTest`,
`SpatialOverlayRendererSolidBatchTest` and `WheelQuadBatchTest` cover radial
guides, deadzones and frame composition through recording paint and batch/queue
seams. They inspect CPU-recorded vertices and queue state.
`SpatialOverlayRendererGuideTest` also covers non-default deadzone and
entry-stroke radii, the coincident case that draws one circle, and the nested case
where each inactive ancestor retains its deadzone circle and omits its
entry-stroke circle while the active menu marks that ring. The solid-batch cases
also cover boosted underlay, target and trail contributions through the actual
entry fade and composed-background saturation.

`SpatialOverlayRendererSolidBatchTest` asks the native painter to draw a
crosshair and a trail. The recorder receives drawing commands with the
default style and none with the system cursor enabled.

`SpatialOverlayRendererGuideTest#childTitlesSectorsAndDividersShareTheScaledThenStrokeFlooredOrbit`
drives the production controller and recorded frame path across viewport sizes
and submenu multipliers. It checks that a non-root menu's title, sector and
dividers share the same radial orbit, as specified by the
[wheel's radial option-distance contract](../../architecture/picking/wheel.md#native-selector-presentation).
`SpatialOverlayRendererGuideTest#shortRootDistanceRisesWithTheHeldStrokeWithoutBlockingReleaseInsideThePaintedSector`
also covers release in the painted sector outside the deadzone when the root
menu's sector underlay and divider are visible.

`SpatialOverlayRendererFocusScaleTest` covers the scale emphasis once the stroke
distance is reached, including the active radial Back's sibling scale, together
with the established disabled and reserved resting scales.
`SpatialOverlayRendererBackgroundTest` adds recording-paint coverage for the
below-stroke hint leaving the complete Back title at rest. It covers the
full-stroke selection presentation admitting dwell only from the crossing, with
growth confined to the two line ends and no follower or restart. It also covers
reduced-motion withdrawal and a fresh re-cross, the active radial Back's sector
emphasis, an inactive ancestor Back contributing no frame or sector coverage,
disabled/reserved independence, and the ordinary-entry follower, connector, scale
and crosshair handoff.

For the inventory list, the test checks that one fixed selection frame carries
the mapped selection's identity, border and emphasis. Changing the selected key
leaves no overlay on the old row and does not restart the frame's fade. Back
focus fades the frame's emphasis to its resting coverage without changing RGB.
An empty mapped list removes the selection frame, and an item submenu keeps
only the entered row at resting coverage.
`SpatialOverlayTransitionsBackgroundTest` and
`RadialGradientTest` cover background interpolation and radial fill, including
per-vertex saturation after a boosted falloff.

`SpatialOverlayRendererBranchCueTest` drives the production native painter and
inspects CPU-recorded GUI vertices.

- The four quadrant and four exact-axis cases expect the rear frame to sit away from its owning menu origin. They check the exposed segments on all four edges against the painted title position. They compare the submitted translucent front-frame colour with the undecorated control and confirm that exposed rear geometry stays within the rear frame's bounds and never intrudes into the front frame. Those submissions are composited with a CPU oracle.
- The dwell case checks the two-ended progress line's growth along the easing curve, the return from the drawn length and a rearmed dwell that does not reuse the old deadline. A cue band clipped entirely outside the viewport carries no length into the visible exit or the next dwell. A partially visible front still acknowledges its choice. A detached following title reorients its rear after crossing the menu axis.
- Identical content with zero, one and six branch cues is checked for unchanged flush and non-empty submission counts from the zero-cue baseline in managed and unmanaged modes, while the recorded cue geometry grows. The centred breadcrumb checks both axis ties together.
- A full-stroke radial Back and the list's exterior Back both use that same title line. Their lower-edge progress grows with the ordinary easing and full-width basis, paints no rear frame or perimeter ink, tracks the list's snapshot dwell, and returns to rest after release without seeding a retreat from offscreen ink.

`SpatialOverlayRendererBranchCueTest` compares recorded GUI vertices with and
without ice. It checks the measured Back frame, declining ice coverage, stable
text markers, progress line, batch counts and controller state. Thaw cases check
that shards disperse once from the previous visible title across a projection
change, without taking over the new focus. Reduced motion, offscreen-only paint,
another visit's thaw, reset and cancellation suppress the burst. The recording
does not sample rasterized glyphs or GPU pixels.

`SpatialOverlayRendererBranchCueTest` and
`SpatialInventoryNavigationIntegrationTest` cover the Full Mapping Intent
control. It uses the ordinary overlapping branch rear frame and progress line,
mirrored opposite Back, with the line growing through Entry Dwell. Before the
stroke the line stays at rest, and the Intent clock does not fill the list
Back line. A disabled Forward paints no Intent title or cue. With content
intent off, the navigation test checks that the disabled side has no exterior
ruler segment. Wheel selection restarts the drawn progress, and revoking the
row's last type removes the title and cue. When raw screen-edge travel
completes the stroke, the navigation test checks the focused Intent title, its
outward rear frame, its half-dwell progress and the gold bars at that side's
endpoint while the pointer remains clamped.

`SpatialOverlayRendererBranchCueTest` supplies Free views with **Back** and
**Intent** buttons and varies the snapshot's hover permission. With hover
allowed, each button uses its own dwell interval and returns to resting marks
on exit. Without hover, neither button paints short ends or a filled line.
In a separate snapshot with hover disabled, radial branches and breadcrumbs
keep their rear frames and Back has none. None of these titles shows a
progress line in the active or exit frames.

`SpatialOverlayRendererHighContrastTest` records native GUI submissions for child
and ancestor composition. It checks the light-core/dark-rim guides against the
ordinary single-color guide centerline and a single submission at circle and
divider junctions. Guide tone stays independent of wheel, target and trail
opacity. Non-guide submissions and batch boundaries stay unchanged. Menu links
and the follower connector keep their own fade and the same color in both modes.
An inactive ancestor omits its divider while retaining its deadzone circle and
omitting its entry-stroke circle. An active or freshly re-entered full-stroke Back
title grows without restarting the departed timer. Cache reuse is also checked.

`SpatialInventoryLayoutTest`, `SpatialInventoryRowDisplayTest`,
`SpatialInventoryTextTest` and `SpatialInventoryQuantityPriorityTest` cover CPU
inventory layout, row display and text submission with supplied font metrics.
`SpatialItemIconRendererTest` covers the item and glint path. Opacity changes only
the composed fade, the row tint and RGB stay unchanged, and a boost cannot
brighten the base texture or glint beyond full strength. Its failure cases check
the order of submission, disposal and state restoration. They cover both a
distinct cleanup failure and reuse of the original exception instance.

`SpatialInventoryLayoutTest` compares calculated row positions, scales and
visible fractions with the pointer coordinates that select them. It covers
both modes:

- Linear windows keep the panel center and height fixed while scrolling
  partway through a row. A partial row has the same horizontal boundary as a
  full one, its visible part can still be selected and the seam between two
  half rows belongs to the lower one. The cases include different header and
  footer heights, an empty list, non-finite coordinates and exact decimal
  seams. They distinguish finding the nearest row from checking whether the
  pointer is actually over a row.
- In Free, the right-hand strip is outside every row, even when the scrollbar
  is hidden or Back is on the right. The panel edges stay put. Without that
  strip, the right edge belongs to the row. Full Mapping has no scrollbar
  gutter, and its outer right edge belongs to the row.
- **Exterior buttons.** In the supplied Free layout with buttons, Back sits
  outside the left panel edge and Intent outside the right edge, aligned with
  the exposed part of its global row, including a clipped row. Their hit
  bounds exclude the scrollbar gutter and never select a row. A row outside
  the visible window has no hittable rectangle. Localized frame widths fit
  each label and do not change when the Intent candidate disappears. Narrow
  viewports keep both controls reachable beside a wide panel.
- In Full Mapping the layout includes only rows that reach the visible area.
  The tests compare the outer rows in panels with two through thirteen
  slots, including the change in curve between nine and ten slots. They
  vary the list length and scroll by fractions of a row. Rows sit closer
  together near the edges without overlapping. A row can shrink below 0.7×
  only as it fades past the edge of a tall panel. With an even number of
  slots, the two ends mirror each other at rest. In two slots, both ends
  are clipped and the center row still fits in full.
- The first and last rows can each sit at the center, even in short lists or
  a list of one. The strip keeps its height and leaves the unused side blank.
  If the display swings a little past the first row, that row stays visible
  just off center.
- After a resize, a view without a selection keeps its fractional position and
  ignores an old row anchor. Free keeps the selected row in place where it
  fits. A detached Full Mapping view rests on its selected key, while a moving
  sample keeps the same logical window and center as rows follow the displayed
  position. A mapped strip fades a leaving edge and removes it at zero visible
  fraction.
- The width checks cover the first row that makes a scrollbar necessary, the
  space reserved for that bar in Free and the widest translation of the scanning
  title with or without a selection. Symmetric header and footer bands share
  the height budget even for short lists, and Full Mapping reserves the wheel
  and mouse hint widths instead of the Free Forward label.

`SpatialInventoryMotionTest` records drawing commands and clipping calls:

- **Scrollbar.** The thumb follows the window immediately, even after a jump
  to the end followed by a fractional scroll. The thumb and rows stay still
  during idle frames. The track and thumb fit beside the rows, stop at the
  footer and leave the drawing transform intact. Neither appears in Full
  Mapping, when all rows fit or when a row menu is open.
- **Rows.** Rows stay between the header and footer as the panel opens and
  closes. Their opacity depends on the panel fade and the portion of each
  row in view. Full Mapping also scales the panel. Reordering leaves only the
  current rows. Only the selected row can have an outline. A row menu keeps
  just its own row, without an outline, and hides the footer hints and list
  Back. Closing at this point fades that row alone. Reopening restores the
  current window.
- **Returning to the list in Free.** The tests let a row menu settle, then
  record the first frame back on the list, the middle of the fade and its
  end. The menu's row stays visible while the other rows fade in at their
  final positions. A row that is half in view reaches a quarter of its full
  opacity halfway through the fade. With reduced motion, all visible rows
  appear on the first frame back. The tests also open a second menu during
  the fade. On return, the first menu's row fades in with its neighbors.
  The first batch of rows in an empty list appears immediately. So does a
  replacement row, even if its neighbors are still fading in.
- **Full Mapping strip.** The fixed frame stays centered as rows move through
  it. Short lists keep the full strip and leave the unused side blank. When
  two half rows share a slot, their text clips at the edges. The frame shows
  one border when release is allowed. As the panel opens, the frame scales
  with it and the half rows stay smaller. Rows, glyphs and icons keep
  shrinking while fading beyond the resting edge and retrace the same path on
  return. In two slots, both outer rows fade as the panel closes. Their text
  stays between the moving header and footer.
- **Clipping.** Tests move and scale the panel with half a row at either end.
  They check the limits passed to the renderer for text, fills, borders and
  icons. The original border ends at the clip without adding a line across
  the cut. For an odd row height, the test compares the actual fill and
  border vertices with the edge of the next row and the start of the footer.
- **Icons.** Item and fluid icons fade without changing tint. At several
  fractional positions, the tests compare the submitted vertices with the
  clip around the icon. It must contain the full 16×16 icon on a complete
  row and keep an oversized model inside the same slot. In one- and two-slot
  Full Mapping panels, the clip follows the panel edge as the icon shrinks.
  A single slot can expose half of each of two icons. The tests check that
  even the last pixel of a fading icon fits inside the clip. If rounding leaves
  no space, the renderer skips the icon without changing the scissor.
  Later rectangles draw outside the row clip.
  If an item fails to draw, the queue stays unflushed. The test checks clip
  recovery at a known unmanaged HUD entry.
- **Text.** The tests record the font mode, vertex color and shader color
  for a partial row. In Full Mapping, glyphs shrink and fade with the row.
  The tests check the combined opacity at low and high settings,
  including a value that rounds to zero. They simulate switching fonts and
  failures while drawing or submitting glyphs. They check that the renderer
  restores color and depth settings without retrying incomplete text. The
  next full row, header and footer use the ordinary font mode.
- **Footer.** In Free without buttons, the wheel hint and Forward fit on opposite sides. The
  wheel hint shrinks when space is tight and dims when Back has focus. In Full
  Mapping, the wheel and mouse hints appear together, share one line when wide
  and stay separate without overlap when narrow. In a narrow one-slot strip,
  clipped hints may share an arrow or omit text, so the two operations must
  remain distinguishable, using different icons when the text does not
  distinguish them. Their clips stay clear of the frame-edge rulers. The
  tests check the footer with all rows visible, with no rows and with no row
  selected.
- **Ticks and gold bars.** In Full Mapping the tests compare the ticks with
  the top and bottom edges of the selection frame. Both bars follow subpixel
  movement from the center to either button, clear of its label. With Intent
  disabled, the ticks and bars stop at the panel edge. Scrolling and adding
  rows leave the ticks in place. At rest they clear the neighboring icons,
  text and single-slot footer hints. They fade back in with the side controls.
  Empty lists keep one ruler below the panel. Free has none.
- **Free with inventory buttons.** Sampled views with **Back** and **Intent** paint
  only those two side controls, with no side sectors, Full Mapping rails or
  row outlines. Their recorded frames match the layout hit bounds through
  viewport pan, scale and partial-row changes. The footer keeps the wheel hint
  even with Back focused. The row menu leaves no stale button behind.
- **Header.** During a scan in Free with no status message, the recorded
  label shortens from `123/300+` to `300+` to `+` as the header narrows.
  With a status message, a separate check confirms that `123/300+` keeps
  its `+` when the full label just fits. Other cases cover an empty scan
  (`0+`), completed scans and Full Mapping.

`SpatialInventoryBackTest`, `SpatialInventoryClearanceTest` and
`SpatialInventoryNavigationIntegrationTest` cover Back navigation, clearance
geometry and native-normalized list input. After a resize,
`SpatialInventoryBackTest` checks that the detached list fits the available
space as it closes. The middle row stays centered at the panel's scale.
The two outer rows shrink and fade equally for the new panel size.
`SpatialInventoryClearanceTest`
checks that an active child keeps only the retained row at the panel's scale
without shrinking toward a row end and paints no list Intent title or
frame-edge rulers.
`SpatialOverlayRendererAncestorBreadcrumbTest`
checks that hiding the ancestor's Back, sectors and dividers preserves the logical
menu stack, breadcrumb and deadzone circle. It also checks the active child's
Back and dividers and the parent's restored controls after return, with and
without reduced motion. `SpatialOverlayRendererGuideTest` covers an externally
opened child with no entry id: the radial parent retains its deadzone circle and
omits its entry-stroke circle, while the empty list surface draws no circle.
`SpatialOverlayRendererBackgroundTest` covers the resting exterior Back on a
standalone list projection without a radial snapshot.
`SpatialInventoryNavigationIntegrationTest#inventoryForwardPlacementKeepsTheStrokeFlooredItemClearOnBothResizeDirections`
records the headless session frame path to check the item submenu's clearance
under the
[inventory list's clearance contract](../../architecture/picking/wheel.md#inventory-list)
at both orientations, with long Back labels, a selected Back frame and both resize
directions under the held selector preferences. It also covers the inactive
Details radial Back remaining absent under an open inventory list or item
submenu, and the active list's separate Back title while the list is the active
surface.
`SpatialInventoryNavigationIntegrationTest#itemOrFluidMenuHidesListBackWithoutLosingTheRetainedWindow`
drives item and fluid rows with and without reduced motion. It checks that
below-stroke list Back focus paints no progress and admits no dwell, that full
stroke starts visible list progress before Forward entry, and that the resource
Back likewise starts its own progress only after full stroke. In the resource
submenu it checks the list Back's exit and loss of progress, the resource menu's
own Back, the retained row and panel furniture. On return it checks that the
list Back reappears with the same window and selection.

The navigation tests also send mouse input through the native adapter and
compare the session's selection with the renderer's drawing commands:

- In Free, the pointer stays over the center row during entry. A wheel step
  exposes another row at the bottom. Moving across a boundary between rows
  changes the highlight and release target together. A replacement row under
  a stationary pointer uses its own permissions and reference.
- Releasing Ping can select a partly visible row immediately. With the pointer
  still, the row comes fully into view after 200 ms, or immediately with
  reduced motion. Once the pointer leaves the row on its way to Forward,
  releasing before the menu opens selects nothing. Completing the gesture
  brings the row fully into view and uses its final center as the menu anchor.
- In Free, placing the pointer beside the footer starts scrolling on the first
  frame without selecting a row.
- In Free, opening the bottom row's menu puts the pointer at its center.
  Releasing there selects nothing before or after the first frame, with or
  without reduced motion. Before the first menu frame, the recorded exit
  offset matches the list's. After that frame, it matches the menu's.
  Back works during the pan and restores the list's offset. Reopening the
  menu and moving to Request selects that row.
- In Full Mapping, the test uses a tall viewport where the minimum mouse
  speed applies even with 30 rows. At 0.75× sensitivity, two equal mouse
  movements scroll the list by the same amount even as the row moves off
  center and shrinks.
  A half step of the wheel still moves the selection half a row.
- In Full Mapping, a fractional wheel step moves the logical pointer and the
  mapped selection without painting a crosshair. Small vertical mouse
  movements do not undo that change. Releasing Ping selects the nearest row.
- Full Mapping settles the displayed strip separately. Direct pointer updates,
  and wheel updates under reduced motion, paint immediately. Other wheel
  movement can glide first. The test scrolls the same distance in panels with
  one and five slots, stopping just past the seventh step. The test compares
  the displayed centers of the row and frame. Only the five-slot panel leaves
  a gap large enough to trigger a rebound after 200 ms. In one slot, the row
  eases into place without overshooting.
  The logical pointer, selected row, window and release target stay put.
  Reduced motion snaps at the same deadline without a rebound.
- In Full Mapping, entries arrive above or below the selected row without
  changing the panel width. The tests add them just before the first frame
  of the row menu and again in a separate run after the menu settles. They
  compare the row's recorded center with the return point immediately after
  the update, midway through the transition and at the end.
- Jumping to another page removes the previous rows and their outlines.
  Reversing the wheel restores one outline on the original page. Closing
  fades only the current rows and their selection border.
- Returning from a row menu either soon after entry or after it settles
  restores the original window. The departing menu's Back stays clear of the
  panel. The list's own Back frame and semicircle stay at the midpoint of the
  same side. Closing mid-transition fades the panel without bringing either
  part of Back into view again.

`SpatialOverlayRendererFollowerTest`, `SpatialVisualTrailTest` and
`SpatialOverlayRendererTrailTest` compare the drawing commands with the
positions recorded in the trail history.

**Crosshair and trail in the [inventory list](../../architecture/picking/wheel.md#inventory-list).**
With the virtual pointer, Free shows a crosshair and Full Mapping hides it.
Neither list draws a trail or adds samples as the pointer moves. In a row's
Ping Type menu, the trail appears below the text. A title that follows the
pointer hides the crosshair only if the painter draws that title.
Going Back restores the list's crosshair behavior. The test also checks that
the crosshair returns at the center of the parent menu and stays visible
during its exit animation.

**Trails in radial menus.** The tests compare an open menu with its exit
animation. In both frames, the renderer draws the virtual pointer's trail
and retains its history. With the system cursor, it draws no trail and keeps
no samples. Separate cases set virtual trail opacity to zero or hide the
trail. Both suppress drawing and preserve the existing history. The pointer
stays still afterward, so these cases leave further sampling untested.

**Which page and choices were drawn?** `SpatialOverlayRendererFollowerTest`
checks the active page separately from each choice. With the system cursor,
the virtual crosshair stays hidden at the center, over a choice and on a
Free list. The recording painter can accept or reject individual layers:

- When it draws the title following the cursor, the test records an enlarged
  title and one connector. The session records the choice as drawn. Rejecting
  the title removes both the connector and the choice from the results.
  Other visible parts of the menu still count as drawing the page.
- In Free, drawing the list panel counts as drawing the page without
  recording a radial choice. The test checks both pointer modes.
- Drawing only an ancestor, the previous page or hidden pointer controls
  does not count as drawing the active page. A frame with every layer
  rejected and a frame showing only the exit animation both leave the
  session with no active page or choice recorded as drawn.

**Interrupted drawing.** After a successful frame,
`SpatialOverlayRendererSolidBatchTest` makes the next frame throw an
exception while submitting the pointer. The session clears the list of
drawn choices and does not mark the page as drawn.
`SpatialViewOffsetProjectionTest` resets the renderer during submission.
The session discards the old frame's view offset and does not mark the
active page as drawn.

`SpatialOverlayTransitionsTest` checks that an off-ray title moves straight
toward a stationary pointer. When the pointer moves, the title changes course
from its displayed position without backtracking or extending the transition.
An interrupted transition resumes from the displayed position. If no frame
falls exactly on the transition deadline, the title still eases toward the
pointer's new distance from the menu origin on the next frame. A fractional
shift of the GUI center during the return preserves the title's position
relative to the center and the original deadline for reaching its resting scale.

`SpatialOverlayRendererAncestorBreadcrumbTest` counts all recorded draws for
one branch title. Each sampled frame contains one title as it follows the
pointer, becomes a breadcrumb and returns. The breadcrumb keeps its rear frame
and full progress line but cannot acknowledge a choice. Midway through the
return, the line is at rest and refocusing starts from the displayed position.

`SpatialOverlayRendererFollowerTest` checks that a transparent opening frame
leaves no visible position to inherit. The first visible follower moves along
the pointer ray. The test checks the connector against the scaled title frame
and verifies that a detached title with the same ID cannot hide the crosshair,
acknowledge a choice or authorize a Precise release.

`SpatialOverlayRendererFocusScaleTest`, `SpatialOverlayRendererBackgroundTest`
and `SpatialOverlayRendererTrailTest` check that scale, alpha and background
coverage ease from the visible title's resting values. With the virtual
pointer, they record when the crosshair disappears and how the trail moves
from its last committed sample toward the painted follower. A returning title
contributes no follower sample.

`SpatialOverlayRendererBorderTest`, `SpatialInventoryBorderTest` and
`SpatialSelectorSessionTest` cover border and selection-color projection.
`SpatialInventoryBorderTest` checks that a mapped list paints one selection
frame with the selected row's border and emphasis while Free decorates the
actual row. A mapped row whose annotation color is missing cannot borrow a
closer row's color during a glide, and the renderer invents no annotation
authority.

`SpatialLabelAvoidanceTest` and `SpatialOverlayReadabilityTest` cover label
placement, collision resolution and readability with explicit font metrics. A
real-controller case confirms that the below-stroke sector-only preview keeps
crowded-title avoidance, final coordinates and actual paint order unchanged from
the resting frame.

`SpatialViewOffsetTest` and `SpatialViewOffsetProjectionTest` check how the
overlay moves as a unit. If an item menu in Full Mapping closes immediately,
the exit animation uses the last drawn view offset. Resizing preserves that
offset. With the system cursor, the menu moves toward the center as the
test prepares successive views. Drawing the same view again at a later time
keeps the overlay and submenu guide at the original offset.

`SpatialOverlayRendererNodeLayoutTest` covers controller snapshots through radial
planning, node layout, bounded avoidance and frame recording, including localized
titles and previews.

These tests inspect geometry and recorded drawing commands. They do not
create a GL context or window, draw the system cursor or measure final pixels.
Checking [scrollbars, clipped rows and footer text](manual-integration.md#inventory-page-interaction)
and [cursor visibility, centering, window re-entry, focus loss and high-DPI alignment](manual-integration.md#system-cursor-in-left-click-only)
still requires a running client.

### Offscreen frame checks

The [offscreen selector probe](manual-integration.md#offscreen-selector-frames)
runs separately from the automated recording tests. It rasterizes steady and
transition frames in a hidden GLFW framebuffer. It can compare pixels and
count native draw calls. The branch-title inputs differ from the CPU fixture,
so the recorded batch counts do not stand in for those draw counts.

Neither environment exercises the in-game HUD, loader hooks or live world
projection. See [selector readability](manual-integration.md#selector-readability)
and [Back progress and ice](manual-integration.md#wheel-back-progress-and-ice)
for live client checks.

## Render entity lookup and locator resolver seams

`ClientLevelEntityAccessorContractTest` checks the mapped client getter, the
invoker and client-only registration in the three effective Mixin configurations.
`EntityOutlineRenderPathDiagnosticsTest` counts vanilla glow and team-color calls
and checks for zero UUID reads with an empty outline selection.

`EntityOutlineClientPathDiagnosticsTest` counts UUID queries, ID lookups and
traversals against a native entity index. It covers shared hits and misses, late
arrivals, failed reads, world replacement, unload and the independent paths for
XP and fresh queries. `RenderEntityLookupCacheTest` checks when removal, UUID
changes and ID reuse invalidate a result. On the compatibility path it counts
traversals with a throwing UUID getter and checks that an interrupted traversal
preserves warm hits, discards the partial index and permits a retry on the next
render pass.

`EntityOutlineLocatorResolverTest` checks that an ordinary validated entity needs
no second UUID read. It also covers XP locators, dragon-part resolution and
mismatched identities from custom lookups.

These are headless lookup, cache and contract checks. They count calls and reads
rather than measuring render time or live tracking. For live loader and
tracking-range checks, see
[entity tracking on a multiplayer client](manual-integration.md#entity-tracking-on-a-multiplayer-client).

## Frame-aware marker and outline placement

`EntityMarkerPointTest`, `EntityMarkerPositionTrackerTest` and
`CreateEntityOutlineDispatchTest` cover frame-aware marker points, fallback state
and direct outline dispatch through CPU pose-construction and recording-sink
seams. The
[Aeronautics rotor contract](../../integrations/aeronautics.md#geometry-and-native-shapes)
owns the frame and model formula. The
[Create outline contract](../../integrations/create.md#contraption-and-package-dispatch)
owns the single direct-dispatch requirement.

`BlockOutlineStateTest` and `EntityOutlineStateTest` cover retained and
authoritatively expired winner state through the display deadline.

These are headless pose and state fixtures. They do not exercise a live
transformed frame.

## Focused native block-outline regression coverage

`BlockOutlineRenderTypeTest` and `BlockOutlineFrameStateTest` cover the native
VoxelShape route. The checks combine:

- production render-state assertions for the states owned by [outline rendering](../../architecture/rendering/outline.md#voxelshape-gpu-render-invariant).
- a native `BlockState#getShape` to `VoxelShape#forAllEdges` route check in compiled production code.
- a separate late-submission and frame-ownership snapshot.

These are headless render-state, bytecode and snapshot checks. They do not assert
rendered pixels or exercise a live world pass.
