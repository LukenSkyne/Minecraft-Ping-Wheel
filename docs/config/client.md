# Client configuration

Client settings control how you select and capture targets and how markers
appear on your screen. The server decides which targets are in range and how
long each marker stays active. Changing the local display duration does not
change the marker's lifetime on the server.

## File, metadata, and locality

The client configuration file is `pingforit.json`. Its persisted fields are
catalogued below. `pingforit-version` is an additional handler-owned metadata
key rather than a catalogued field. Its format is owned by
[Version marker](#version-marker). Comparison, migrations, and recovery belong to
[configuration revisioning](../architecture/config/revisioning.md).

Every setting below is client-local. A chosen channel is notified to the server
when applicable, but the server remains authoritative for its own channel
acceptance and marker state. See
[target validation](../architecture/authority/target_validation.md).

## Version marker

This format applies to both the client and server configuration files.

An existing configuration file must parse to a JSON object containing
`"pingforit-version"` as a string. A missing marker, `null`, a non-string
primitive, an object/array marker, or a blank string is invalid before version
parsing begins. The string must then match the Ping For It version grammar.

The full-string grammar is:

```text
\A([0-9]+)\.([0-9]+)\.([0-9]+)-pfi-([A-Za-z0-9]+)\z
```

It has three nonnegative decimal digit sequences (each permits leading zeros and
arbitrary width), the lowercase literal `-pfi-`, and a nonempty ASCII
alphanumeric qualifier. There is no trimming: whitespace or any other extra
character makes the string invalid. For example:

| Valid | Invalid |
| --- | --- |
| `0.3.0-pfi-beta1` | `0.3.0` |
|  | `0.3.0-beta1` |
|  | `0.3.0-PFI-beta1` |
|  | `0.3.0-pfi-beta.1` |

Version comparison, migration, serialization, protection, and recovery are owned
by [configuration revisioning](../architecture/config/revisioning.md).

## Persisted field catalogue

Numbers use JSON numeric form. Units are stated where meaningful.

### Sound, reach, and local presentation

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `pingVolume` | number | Local ping-sound volume. |
| `pingDistance` | number | Local capture-distance preference. See [Range](../architecture/picking/range.md) for how it combines with native and server limits. |
| `showEasterEggs` | boolean, default `true` | Show [Easter eggs](../architecture/markers/easter-eggs.md#playback) on this client. Hiding them does not affect playback timing or other players' displays. |
| `itemIconVisible` | boolean | Whether item-icon presentation is visible. |
| `itemIconBackplateVisible` | boolean | Whether the translucent Ping Type-colored HUD backplate behind an authorized item icon is drawn. It is enabled by default as a visibility aid. See [Marker HUD drawing](../architecture/rendering/hud_marker.md) for its painted form. |
| `directionIndicatorPosition` | `OFF`, `CROSSHAIR`, or `SCREEN_EDGE` | Local off-screen direction-indicator mode. See [Direction-indicator safe area](#direction-indicator-safe-area) for its behavior. |
| `directionIndicatorRadius` | integer, GUI pixels | Requested crosshair-mode pointer distance. Values within the supported interval are used exactly, even between slider stops. Only out-of-range values are clamped. |
| `pingIconScale` | number, multiplier | Marker icons and optional item backplates, both on screen and beside a pointer, plus the direction arrows themselves. |
| `pingTargetTextScale` | number, multiplier | Target name. |
| `pingDistanceTextScale` | number, multiplier | Distance text and the author's portrait in compact mode. |
| `pingExtraTextScale` | number, multiplier | Dropped-item count beside the name, property labels such as health, item and fluid tracking rows, and the [Easter egg line](../architecture/rendering/hud_marker.md#easter-egg-line). |
| `pingAuthorLabelScale` | number, multiplier | Standalone author name and portrait. |
| `markerNameColorEnabled` | boolean | Use the marker color for the target name when there is no active displayable content. Default health and unmarked item counts allow name coloring. |
| `preserveColoredTargetNames` | boolean | When name coloring applies, preserve the whole name if any part has an explicit color. |
| `markerContentColorEnabled` | boolean | Use the source marker's color for selected properties and inventory tracking, including either selected part of the [dropped-item name line](../architecture/rendering/hud_marker.md#dropped-item-hud-line). |
| `maxTargetInfoLines` | integer, rows | Shared limit for health, property and inventory tracking rows across all visible markers for one logical target. `0` hides these rows while updates continue. The name, dropped-item count and Easter egg line use no slots. See [HUD row allocation and color precedence](../architecture/rendering/hud_marker.md#target-information-rows-and-colors). |
| `configurationNoticeSize` | number | Local visual size for target-selection toggle notices. |
| `cooldownFeedback` | `ACTIONBAR`, `CHAT`, or `HIDDEN` | Local placement of the courtesy-cooldown notice: the action bar, the chat, or no visible notice. This is a display preference and does not change the courtesy gate. See [Ping feedback](../UI/ping-feedback.md#courtesy-cooldown-notice) for the notice's trigger, text, and color. Its persisted spelling uses the uppercase enum value. When decoding persisted input, an explicit `null` or unknown value normalizes to the default placement. A missing field is initialized by the config model. |
| `markerDisplayDuration` | integer, seconds | Local marker-display-duration preference. A nonzero value is the local display duration in seconds. Serialized `0` means each marker follows its frozen server-side duration, rather than a literal zero-duration display. See [Client marker state](../architecture/markers/client-state.md) for the resulting state behavior. |
| `raycastDistance` | number | Native local raycast cap. See [Range](../architecture/picking/range.md) for capture-range composition and the [configuration UI](../UI/settings-screen.md) for its current screen exposure. |

A missing or `null` value for `showEasterEggs` falls back to `true`. That
fallback alone does not rewrite a file of the same version.

`pingDistance` and `raycastDistance` accept zero. A negative value restores
only that field's default.

Each marker scale is an independent positive decimal multiplier. Fields still
missing or `null` after [migration](#obsolete-keys) use their defaults. Only
values outside the supported interval are clamped. Values between editing stops
are retained exactly. During loading, each clamped scale produces a client
`WARN` at [the `NORMAL` profile](../architecture/logging.md#profiles-and-disclosure)
or higher. The warning identifies the field, supplied value and effective limit.
The [configuration UI](../UI/settings-screen.md#client-slider-display-and-editing)
owns handle projection and stop-crossing edit behavior.

### Press, wheel, and cancellation interaction

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `wheelHoldMillis` | number, milliseconds | Long-press threshold. See [Timing relationships](../architecture/input/long-press.md) and [capture-time consumption](../architecture/picking/capture.md#baseline-release-and-actual-wheel-opening) for its behavior. |
| `longPressCompatibilityMode` | boolean | Enables the narrow rapid/deferred compatibility sequence. See [Long-press compatibility](../architecture/input/long-press-compatibility.md) for its behavior. |
| `longPressCompatibilitySliceMillis` | number, milliseconds | Compatibility adjacency slice. See [Long-press timing](../architecture/input/long-press.md) for its relation to the effective hold threshold. |
| `cancelHalfConeAngleDegrees` | number, degrees | Half-angle for local own-marker cancellation. See [Wheel](../architecture/picking/wheel.md#cancel-marker-selection) for candidate selection. |
| `doubleClickDangerWindowMs` | number, milliseconds | Adjacent-press window for deriving repeated short-press `danger` creates. See [Double-click Danger](../architecture/input/double-click-danger.md) for qualification and the adjacent-edge comparison. |
| `doubleClickDangerAngleDegrees` | number, degrees | Angular tolerance for that gesture. See [Double-click Danger](../architecture/input/double-click-danger.md) for the comparison, its zero-disabled meaning, and the angle derivation. It is independent of `cancelHalfConeAngleDegrees` and never configures own-marker cancellation. |
| `wheelOpacity` | number, percent | Local opacity input for the selector's visual underlay. |
| `wheelTargetOpacity` | number, percent | Local opacity input for text-bearing selector frames, covering their labels and both their background and foreground composition. |
| `wheelFontSize` | number | Local wheel-label text size. |
| `wheelTargetFontSize` | number | Local target-label text size. |

Both wheel opacity preferences are percentages. Neither has an Off or fully
transparent setting. Each supported interval begins above zero, so a loaded or
edited value below its positive minimum, including zero, clamps to that
minimum. Values above full coverage are accepted.
[Wheel](../architecture/picking/wheel.md#native-selector-presentation) owns
coverage, layering and the rendered result.

### Target selection and entity-block presentation

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `markTransparentBlocks` | boolean | Persistent block-shape selection policy, initialized enabled. See [selection policy](../architecture/picking/selection_policy.md). See [configuration revisioning](../architecture/config/revisioning.md#ordered-migration-and-writeback) for version-boundary preservation of the previous toggle's actual selection effect. |
| `markBlacklistedTargets` | boolean | Persistent entity-selection-blacklist policy, initialized disabled. See [selection policy](../architecture/picking/selection_policy.md). |
| `markFluids` | boolean | Persistent fluid-selection policy, initialized disabled. See [selection policy](../architecture/picking/selection_policy.md). |
| `playerInfoMode` | `HOLD`, `DISABLED`, `ALWAYS`, or `COMPACT` | Player-author presentation. `HOLD` shows verbose information while the player-list key is held. `ALWAYS` keeps it verbose. `COMPACT` puts the author in the distance label. `DISABLED` omits it. |
| `teamColorMode` | `FULL`, `DISABLED`, `PING_ONLY`, or `LABELS_ONLY` | Whether team coloring applies to both ping and labels, neither, only the ping, or only labels. |
| `entityBlockRenderMode` | `ALL`, `COMPATIBLE`, or `VOXEL_SHAPE_ONLY` | Local entity-block geometry route. See [Geometry sources](../architecture/geometry/geometry_sources.md) for route and outcome semantics. When decoding persisted input, an explicit `null` or unknown value normalizes to `COMPATIBLE`. A missing field is initialized by the config model. |

`playerInfoMode` and `teamColorMode` each use their own default when the
field is missing, explicitly `null` or an unknown enum name.

### Spatial selector interaction

`spatialSelector` holds client-local wheel controls, gestures and appearance
preferences. An absent or `null` object is initialized by the config model, and
a missing member keeps its model-initialized value. Explicit members follow
validation and the preference relationships below.

When the client starts capture for a hold, it takes an immutable snapshot of
the validated `spatialSelector` settings, including
`spatialSelector.wheelControlMode`, `spatialSelector.escapeCancelsWheel` and
`spatialSelector.useSystemCursor`. Later edits apply to the next capture.

If [long-press compatibility defers a press](../architecture/input/long-press-compatibility.md#pending-first-capture-deferred-fresh-press),
the client saves the aiming ray and Cancel Marker choice at key down. Edits
made during the delay still apply to that hold. Enabling compatibility can still
[cancel a pending gesture shortcut](../architecture/picking/wheel.md#pre-open-trajectory-and-resource-fallback).

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `spatialSelector` | object | Container for the preferences below. It is never sent to the server. |
| `spatialSelector.wheelControlMode` | `PING_KEY_ONLY`, `PING_KEY_AND_LEFT_CLICK` or `LEFT_CLICK_ONLY` | How to navigate and confirm in an [open wheel](../architecture/picking/wheel.md#opening-and-selection). A missing, `null` or unknown mode uses the default, `PING_KEY_ONLY`. |
| `spatialSelector.escapeCancelsWheel` | boolean | Allow Escape to [cancel an open wheel](../architecture/picking/wheel.md#escape-cancellation). Defaults to `true` even if missing or `null`. This fallback alone does not rewrite a same-version file. |
| `spatialSelector.useSystemCursor` | boolean | Use the [system cursor](../architecture/picking/wheel.md#system-cursor) at system speed in `LEFT_CLICK_ONLY`. Defaults to `false`. Other modes use the virtual pointer even when this value is `true`. See [when the control appears](../UI/settings-screen.md#input-interaction-controls). |
| `spatialSelector.submenuHoverEnabled` | boolean | Allow hover to enter and return in `PING_KEY_AND_LEFT_CLICK`, including both [inventory buttons](../architecture/picking/wheel.md#inventory-buttons). Defaults to `true`. |
| `spatialSelector.gestureSkipHoldEnabled` | boolean | Opt-in gesture shortcut, disabled by default, allowing a physical Ping-key hold and displacement to qualify for early selector opening. [Long-press timing](../architecture/input/long-press.md#optional-physical-hold-gesture) owns eligibility. Compatibility mode takes priority under the preference relationship below. |
| `spatialSelector.gestureSkipHoldMillis` | number, milliseconds | Minimum continuous physical hold before the optional gesture shortcut may qualify, independent of the ordinary long-press threshold. |
| `spatialSelector.virtualPointerSensitivity` | number, multiplier | Scales virtual pointer movement in radial menus and inventory lists. Values outside the supported range are clamped to its endpoints. The client keeps legal decimal values exactly, even between slider stops. See [how the wheel uses sensitivity and raw movement](../architecture/picking/wheel.md#headless-spatial-menu-model). |
| `spatialSelector.deadzone` | number, GUI pixels | Radial center deadzone. Its effective maximum is the lower of the preference's absolute maximum and the current `spatialSelector.stroke`, so the two distances may coincide. A deadzone value above that maximum, whether loaded or edited, is lowered to it. Raising the stroke later does not restore the earlier deadzone. |
| `spatialSelector.stroke` | number, GUI pixels | Radius of the outer circle for radial dwell, turns and [clicks on branches with actions](../architecture/picking/wheel.md#radial-clicks). In `PING_KEY_ONLY`, [inventory side gestures](../architecture/picking/wheel.md#moving-toward-back-or-forward) measure both deadzone and stroke from the panel edge. |
| `spatialSelector.dwellMillis` | integer, milliseconds | Entry Dwell for opening a submenu by hover. A value outside the supported interval clamps to its endpoints. Any legal value inside it is retained exactly rather than rounded, including one that does not coincide with an editing stop. [Configuration UI](../UI/settings-screen.md#input-interaction-controls) owns the displayed unit and slider projection of this stored value. |
| `spatialSelector.gestureSelectionModeEnabled` | boolean | Gesture awareness, disabled by default. Enables [turn and retrace shortcuts](../architecture/picking/wheel.md#headless-spatial-menu-model) in `PING_KEY_ONLY`. It is independent of `spatialSelector.gestureSkipHoldEnabled`, which only opens the root selector early. |
| `spatialSelector.rootDistance` | number, GUI pixels | Visual root-menu distance from the center. Its effective minimum is the higher of its absolute minimum and the current `spatialSelector.stroke`. A loaded or edited value below that minimum is raised to it. Raising the stroke later raises a shorter distance to the new minimum, and lowering the stroke does not shorten an already legal distance. It does not change the deadzone or entry stroke. |
| `spatialSelector.submenuRadiusScale` | number, multiplier | The client calculates each radial submenu's radius from the viewport size, then multiplies it by this value. This includes inventory item and fluid submenus. It does not change the root menu's distance or any gesture threshold. See [wheel](../architecture/picking/wheel.md#native-selector-presentation) for the resulting option layout and inventory-list clearance. |
| `spatialSelector.inventoryMaxWidthFraction` | number, viewport-width fraction | Maximum inventory content-panel width as a fraction of the current GUI-scaled viewport width, not a fixed panel width. |
| `spatialSelector.inventoryMaxHeightFraction` | number, viewport-height fraction | Maximum inventory content-panel height as a fraction of the current GUI-scaled viewport height, not a fixed panel height. |
| `spatialSelector.hoverEnabled` | boolean | Persisted key for the Back gesture exception, disabled by default. When `true`, it disables [Back retrace and turn shortcuts](../architecture/picking/wheel.md#headless-spatial-menu-model). It controls neither sustained Back dwell nor protection after turn entry. While gesture awareness is disabled, the stored choice is retained unchanged but has no effect. |
| `spatialSelector.hoverMillis` | integer, milliseconds | Sustained Back-hover dwell. `-1` (the default) follows the Entry Dwell value from the same held snapshot. Otherwise it uses the same supported interval as `spatialSelector.dwellMillis`, and every legal integer is preserved exactly without quantization. |
| `spatialSelector.showTrail` | boolean | Show the [trail](../architecture/picking/wheel.md#trail-ownership) shared by the virtual pointer and the option that follows it. Hiding the trail does not change gesture selection. The system cursor has no trail. |
| `spatialSelector.trailLength` | integer, retained points | Maximum retained points in the shared trail history. A larger retained history can draw a longer trail when sufficient movement exists. |
| `spatialSelector.trailOpacity` | integer, percent | Independent opacity multiplier applied only to the trail. Zero makes the trail fully invisible without changing its history or gesture selection. Percentages above full coverage are accepted. [Wheel](../architecture/picking/wheel.md#native-selector-presentation) owns the rendered result. |
| `spatialSelector.reduceMotion` | boolean | Reduces selector animation without changing gesture timing or selection. |
| `spatialSelector.highContrastEnabled` | boolean | Local toggle for [high-contrast center guides](../architecture/picking/wheel.md#native-selector-presentation), disabled by default. |
| `spatialSelector.preciseCapturePeriodTicks` | positive integer, ticks | Live candidate capture period for the Precise branch while it is active. |
| `spatialSelector.contentIntentEnabled` | boolean | Whether Details offers Ping Type menus for properties and inventory rows. When disabled, confirming a selectable property or row requests the Attention annotation without changing the whole-marker Ping Type. |
| `spatialSelector.inventoryInteractionMode` | `FREE` or `FULL_MAPPING` | [How the pointer selects a row](../architecture/picking/wheel.md#interaction-modes). `FREE` selects the row under the pointer. In `FULL_MAPPING`, the screen spans the list from the first row at the top to the last at the bottom. New and reset configurations use `FREE`. A missing, `null` or unknown value also selects `FREE`. |
| `spatialSelector.inventoryEdgeScrollRate` | number, multiplier | Scales [automatic scrolling in Free](../architecture/picking/wheel.md#free-edge-scrolling). At 1× the list scrolls at the base speed. |
| `spatialSelector.inventoryWheelSensitivity` | number, multiplier | Sets how far the mouse wheel moves the list in Free. At 1×, one slow wheel step moves one row. |
| `spatialSelector.inventoryWheelAcceleration` | number, percent | Sets how much farther a fast wheel step can scroll in Free. `0` turns acceleration off. At `100`, a fast step can scroll up to twice as far as a slow one. The client keeps fractional percentages between slider stops. |

Both click modes force `spatialSelector.inventoryInteractionMode` to `FREE`
on load or edit, including when either or both names are lowercase.
Switching back to `PING_KEY_ONLY` does not restore `FULL_MAPPING`. Changing
wheel controls preserves the independent gesture, hover, timing, scrolling
and content-intent preferences, even when their
[controls are hidden](../UI/settings-screen.md#input-interaction-controls).
It also preserves the stored `spatialSelector.useSystemCursor` choice and the
`spatialSelector.virtualPointerSensitivity` value. See
[configuration revisioning](../architecture/config/revisioning.md#same-version-shape-normalization)
for writeback of conflicting preferences.

The three multipliers `spatialSelector.virtualPointerSensitivity`,
`spatialSelector.inventoryEdgeScrollRate` and `spatialSelector.inventoryWheelSensitivity`
share the same range. Each keeps its own decimal value, even between slider stops.

The [inventory list](../architecture/picking/wheel.md#panel-and-row-menu-placement)
uses the width and height fractions to limit the panel size while keeping its
contents readable. Validation uses exact decimal values. Missing or
`null` members use their model-initialized values, and out-of-range values clamp
to the supported interval.

Missing inventory-fraction members alone do not schedule a same-version load
rewrite. Unknown nested-member preservation, guarded writeback, and
future-version protection remain owned by
[configuration revisioning](../architecture/config/revisioning.md).

Enabling long-press compatibility takes priority. It forces the gesture shortcut
off, clears any previously enabled preference for persistence, and prevents it
from being enabled while compatibility is active. Disabling compatibility does
not restore that choice. The player must explicitly enable it again.

The same priority applies to the double-click danger angle. Enabling
compatibility forces its effective stored value to zero. A non-zero value is
rejected while compatibility remains active, and disabling compatibility leaves
it at zero rather than restoring or retaining a previous angle.
[Double-click Danger](../architecture/input/double-click-danger.md) owns the
gesture itself.

A loaded client document with both `longPressCompatibilityMode` and
`spatialSelector.gestureSkipHoldEnabled` explicitly `true` is normalized by
clearing the latter and scheduling the existing guarded writeback even at the
same version. Missing shortcut members alone do not trigger a load rewrite. A
loaded client document whose double-click danger angle is non-zero while
compatibility is enabled, or whose angle member is missing or `null` in that
mode, resolves to the disabled zero value and schedules that same guarded
writeback even at the same version. With compatibility disabled, a missing angle
member keeps the model-initialized value and does not force a rewrite. A
malformed non-numeric angle member is left to typed deserialization and
invalid-file recovery. The shared normalization, changed-source guard,
future-version protection and invalid-file recovery remain owned by
[configuration revisioning](../architecture/config/revisioning.md#same-version-shape-normalization).
The controls' disabled presentation is owned by the
[configuration UI](../UI/settings-screen.md#input-interaction-controls).

Explicit trail visibility, length, and opacity values are retained, and missing
or `null` members use the model's initialized values without a migration that
rewrites or rescales them. Gesture behavior is owned by
[wheel](../architecture/picking/wheel.md#headless-spatial-menu-model), which
also owns the
[Back-hover return state](../architecture/picking/wheel.md#back-hover-return-state)
and the model's native-integration boundary.

### Block display lists

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `blockDisplayWhitelist` | array of strings | Enables matching blocks for client-local native-glow/outline attempts. |
| `blockShapeBlacklist` | array of strings | Excludes matching blocks from those attempts. A blacklist match takes precedence over a whitelist match. |

These display lists are separate from the entity-selection blacklist controlled
by `markBlacklistedTargets`. See
[the blacklist boundary](../architecture/picking/selection_policy.md#raycast-use-and-blacklist-boundary).

### Diagnostic logging

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `loggingProfile` | `NORMAL`, `DEEP`, or `DEBUG` | Local disclosure profile for client-side diagnostic reports. The persisted spelling is the uppercase value. |

The client default is `NORMAL`. A missing, explicit `null`, or unknown value
resolves to `NORMAL`. The field is additive. A same-version document without it
loads the default without a shape migration or rewrite. The model setter stores
the preference only. Runtime publication and disclosure effects are owned by
[diagnostics and logging](../architecture/logging.md).

### Performance monitor

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `monitorHudEnabled` | boolean, default `false` | Local performance-monitor HUD master switch. It is effective only while the final validated client `loggingProfile` is `DEBUG`. A final validated profile other than `DEBUG` clears it, and returning to `DEBUG` does not restore it. |
| `monitorMetrics` | object with an `overrides` object | Client-local metric-selection preferences. Each metric is selected independently. The default selects only the summary metrics described under the sparse override grammar below. |

`monitorMetrics` persists selection state only through its `overrides` member.
`overrides` is a JSON object mapping a metric identifier to a JSON boolean. It
is sparse because an entry is stored only when the choice differs from that
metric's default. A serialized `monitorMetrics` always contains `overrides`,
empty when no choice differs from its default. The five default-selected summary
identifiers are `summary.processing`, `summary.requests_queue`,
`summary.budget`, `summary.memory`, and `summary.sync_rate`. Every detailed
metric and per-item peak defaults to unselected. An explicit entry equal to its
default is accepted on load but is not retained as typed override state, so a
later actual save omits it. The five summary identifiers above plus the closed
patterns under [Metric selector identifiers](#metric-selector-identifiers) are
the complete legal identifier set. Any other identifier is invalid.

Missing or `null` `monitorMetrics` or `overrides`, and a `null` override value,
use the corresponding defaults. A non-object `monitorMetrics` or `overrides`, or
a value other than a JSON boolean or `null` for a known identifier, makes the
client file invalid and follows
[invalid-file recovery](../architecture/config/revisioning.md#invalid-file-recovery-differs-by-config-type).
Unknown members of `monitorMetrics` and unknown identifiers in `overrides` are
ignored regardless of their raw values. They never enter the selection model,
have no display or demand meaning, and cannot be selected. They are not an
extension mechanism.

For example, this document fragment disables one default-selected summary and
enables one detailed metric while leaving the other summary selections in
effect:

```json
{
  "pingforit-version": "0.5.0-pfi-beta1",
  "loggingProfile": "DEBUG",
  "monitorHudEnabled": true,
  "monitorMetrics": {
    "overrides": {
      "summary.processing": false,
      "local.preview.timing.apply.max": true
    }
  }
}
```

Both fields are additive. Missing or explicit `null` values use the
model-initialized defaults without a same-version shape migration or rewrite.
The HUD clear uses the final resolved client profile, so a temporary load-time
`NORMAL` publication does not clear a legitimately loaded `DEBUG` document.
Turning the HUD off, leaving `DEBUG`, or changing a metric selection does not
reset the other preference.

The selections affect local display and outgoing demand only. They never
enable, disable, or gate server Preview or Tracking collection. That server
authority is owned by [server configuration](server.md), and its remote
transaction by
[changing server configuration](../architecture/config/changing-server-config.md).

A guarded writeback, whether ordered version migration or a same-version
normalization conflict, preserves unknown top-level members, unknown
`monitorMetrics` members, and unknown `overrides` identifiers and values from
its source. Known override identifiers are replaced by the sparse serialized
state, so a known override reverted to its default is removed rather than
restored from the preservation base. When an ordinary save writes, it serializes
only modeled state and does not preserve unknown members or unknown identifiers.
The guard, changed-source check, and future-version protection remain owned by
[configuration revisioning](../architecture/config/revisioning.md#ordered-migration-and-writeback).

#### Metric selector identifiers

Each `overrides` key is a metric identifier. Identifiers are case-sensitive
lowercase dotted strings. The five summary identifiers listed above and the
following forms are the complete legal set. A combination absent from the table
is invalid.

- `<scope>.timing.<phase>` and the separate peak form
  `<scope>.timing.<phase>.max`
- `<scope>.<counter>`
- `<scope>.<gauge>`
- `<scope>.budget.<budget>`
- `shared.memory`

`<scope>` is exactly `local.preview`, `local.tracking`, `server.preview`,
`server.tracking`, or `shared`. Only timing identifiers have a `.max` form. The
table gives the legal scope combinations and leaf names for every form. A leaf
listed for a scope is concatenated using that form. The memory row is already
the complete identifier.

| Form | Allowed scopes | Allowed leaf names |
| --- | --- | --- |
| timing | `server.preview`, `server.tracking` | `ingress`, `tick_work`, `capture`, `read`, `detached_encode`, `measure`, `publish` |
| timing | `local.preview`, `local.tracking` | `apply`, `prepare`, `draw` |
| counter | `server.preview`, `server.tracking` | `requests.received`, `requests.admitted`, `work.consumers`, `work.defer_attempts`, `work.logical_slots`, `sync.publications_installed`, `sync.cuts_completed`, `sync.budget_charged_bytes`, `sync.handoff_bytes`, `sync.handoff_frames`, `sync.not_handed_off_frames`, `sync.unobserved_handoff_frames`, `sync.unobserved_handoff_candidate_bytes` |
| counter | `local.preview`, `local.tracking` | `apply.accepted`, `apply.rejected`, `sync.repair_requests` |
| counter | `local.preview`, `server.preview` | `sync.frames_preview` |
| counter | `local.tracking`, `server.tracking` | `sync.frames_snapshot`, `sync.frames_stream` |
| counter | `shared` | `work.defer_attempts`, `work.read_attempts`, `work.read_failures` |
| gauge | `server.preview`, `server.tracking` | `requests.open`, `queue.logical_cost`, `queue.cap`, `queue.pending_entries`, `queue.admitted_frames` |
| gauge | `local.preview`, `local.tracking` | `state.channels`, `state.sessions`, `buffer.frames`, `buffer.entries`, `buffer.estimated_bytes` |
| gauge | `shared` | `state.sessions`, `state.consumers`, `state.active_observations`, `memory.outstanding_leases` |
| budget | `server.preview`, `server.tracking` | `logical_slots`, `wire_bytes` |
| budget | `shared` | `physical_slots`, `capture_reads`, `probes`, `provider_work`, `processing_charge`, `publication_work` |
| memory | `shared` | exact identifier `shared.memory` |

No timing identifier uses a `shared` scope, and no budget identifier uses a
`local` scope. Timing selects a phase timing and its optional peak. Counter,
gauge, and budget select their raw ledger entries. `shared.memory` selects the
shared retained-memory entry, and the five summary identifiers are aggregate
selectors. This page owns only selector syntax and values. Measurement meaning
and summary composition are outside it.

### Obsolete keys

`spatialSelector.targetGlide` is not a modeled preference and has no input,
gesture, or settings-screen effect. It has no dedicated version boundary or
migration. Existing unknown-key preservation may leave it in a raw document
under [configuration revisioning](../architecture/config/revisioning.md), but a
retained value is never read or applied.

`presentationReceive` and `presentationDisplay` are obsolete keys with no
persisted meaning. The handler removes them from a loaded or serialized
document rather than retaining them, so no client-local receive or display
policy exists. The removal and recovery behavior is owned by
[configuration revisioning](../architecture/config/revisioning.md). The
versioned presentation field policy is server-owned. Its persisted shape is
catalogued in [server configuration](server.md#presentation-policy-object).

`wheelInnerRadius`, `wheelOuterRadius`, and `wheelTimeoutMillis` are retired
keys with no persisted meaning. Their removal, migration, and serialization
behavior are owned by
[configuration revisioning](../architecture/config/revisioning.md#ordered-migration-and-writeback).
They configure neither the live wheel's radial boundaries nor its interaction
lifetime. Those behaviors are owned by [wheel](../architecture/picking/wheel.md).

The legacy `pingSize` percentage is
[migrated to individual scales](../architecture/config/revisioning.md#same-version-shape-normalization).

### Channel preferences

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `channel` | string | Current local preference and fallback while disconnected. It is not server configuration. |
| `serverChannels` | object mapping raw server-address strings to strings | Remembered preference keyed by the current server's raw address string. It is a managed client record, not server configuration. |

`/pingforit channel <channel_name>` reports whether the client saved the
preference. A protected client file makes the command fail before it changes
the preference or notifies the server. If a disk write fails instead, the
command reports the save failure, but a channel update may already have been
sent. A successful local save is not a server acknowledgement. See
[audience at marker creation](../architecture/authority/target_validation.md#audience-snapshot-at-create).

### Direction-indicator safe area

`directionIndicatorPosition` selects the off-screen pointer mode. `OFF` draws
none. `CROSSHAIR` places each arrow on its target's bearing at the requested
radius, without drawing a ring. If the arrow's outline-inclusive bounds or the
icon's painted bounds would enter a fixed margin from any viewport edge,
measured in logical GUI pixels, that pointer retracts along its own bearing just
enough to fit. This margin is independent of the `SCREEN_EDGE` settings. Window
resizing and GUI Scale changes do not edit the configured radius.

At the resolved radius, the icon stays between the crosshair and arrow if their
painted bounds fit. Otherwise it sits beyond the tip on the same bearing. Both
pointer modes reserve the scaled backplate when it is visible and the nominal
item box alone when it is hidden. Resource-pack geometry can exceed that
boundary and still overlap the arrow or be clipped. If even retraction cannot
fit the group, the arrow and icon keep their scale and any excess is clipped.
Crosshair pointers are clipped as a group. Ordinary on-screen markers are drawn
outside that clip. Their geometry submission, flush boundaries, overlap order
and depth behavior are owned by
[marker HUD batching](../architecture/rendering/hud_batching.md).

`SCREEN_EDGE`, the default mode, anchors the arrow at its own safe-area boundary
on the original bearing. Its companion icon uses the usual inward offset when
that leaves enough space. Otherwise it moves farther inward just enough to keep
the painted boundaries separate, so the arrow outline does not cover the icon.

In `CROSSHAIR` and `SCREEN_EDGE`, a target in front of the camera is indicated
only while its projected position lies outside the complete viewport. A target
behind the camera is indicated as well.

In `SCREEN_EDGE` mode, unequal insets can shift the safe area center away
from the camera's projection center. For a target in front, the bearing runs
from the safe area center toward the off-screen projection. For a target
behind, the bearing starts at the camera's projection center instead. In
both cases, the HUD places the arrow tip where a ray from the safe area
center along that bearing meets the boundary.

![For a target in front, one ray from the safe area center gives both bearing and placement. For a target behind the camera, the placement ray from the safe area center runs parallel to the bearing ray from the camera's projection center.](../assets/diagrams/screen-edge-bearings.svg)

The four independent insets apply only in `SCREEN_EDGE` mode. Each is
measured inward from its named screen edge. At render time, each side is
clamped to a limit for its corresponding GUI width or height.
Shrinking the window does not rewrite the persisted inset.

| Key | JSON form | Local meaning |
| --- | --- | --- |
| `safeZoneLeft` | number, GUI pixels | Left inset from the screen's left edge. |
| `safeZoneRight` | number, GUI pixels | Right inset from the screen's right edge. |
| `safeZoneTop` | number, GUI pixels | Top inset from the screen's top edge. |
| `safeZoneBottom` | number, GUI pixels | Bottom inset from the screen's bottom edge. |

The default bottom inset keeps the pointer above the armor row in the ordinary
vanilla single-row health HUD. Vanilla HUD elements such as the hotbar keep
their draw priority, so a smaller custom bottom inset can leave the pointer
covered. Insets use logical GUI coordinates that follow GUI Scale. The
render-time per-axis limit still applies.

When `directionIndicatorPosition` is absent, the legacy
`directionIndicatorVisible` value selects `OFF` for `false` and `SCREEN_EDGE`
for `true`. A present `directionIndicatorPosition` takes precedence: `null` or
an unknown enum name uses the default, while a value that cannot be decoded as
an enum follows normal invalid-file recovery. Existing side insets within the
allowed range are retained. Ordinary client validation clamps out-of-range
values.

The [configuration UI](../UI/settings-screen.md) owns which file fields have
interactive controls. `blockDisplayPolicy` is derived transient state, not a
persisted key.

## Block-list grammar and file decoding

Each block-display list accepts exactly these entry forms:

- exact block ID: `namespace:block`
- namespace wildcard: `namespace:*`
- global wildcard: `*:*`
- block tag: `#namespace:tag`

For example, `minecraft:stone`, `minecraft:*`, `*:*`, and
`#minecraft:planks` are valid. Entries within one list have union semantics. A
grammatically valid entry whose block, tag, or optional-mod content is absent
does not match.

A list match is only client-local display eligibility. Target-type and
live-state conditions remain owned by
[outline attempt eligibility](../architecture/rendering/outline.md).

Direct matcher input ignores blank or malformed entries. Persisted-file decoding
is stricter: each persisted entry must decode to a non-null, nonblank,
grammatically valid block selector. A null list or a null, blank, or malformed
decoded entry makes the file invalid. Only
[configuration revisioning](../architecture/config/revisioning.md#invalid-file-recovery-differs-by-config-type)
owns the resulting handler behavior. The lists are neither a datapack system nor
a server-synchronized policy.

Canonical enum spellings are the uppercase values shown in the catalogue.
For accepted alternatives, see [spatial selector interaction](#spatial-selector-interaction).
