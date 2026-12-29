# Configuration UI

The settings screen lets a player edit client preferences, view server
settings, and use server editing and presentation policy controls when allowed.
It has scope tabs for the client and server sides, with category pages inside
each scope. Client changes are local. Any authenticated player can view the
server settings and presentation policy rule view, while editing requires
inherent server permission level 3 and server-side enforcement. See
[server configuration authority](../architecture/authority/server-config.md) and
[security](../architecture/security.md). This page describes the screen
structure, control behavior, client and server workflows, saving, reset, and
file actions.

[Client configuration](../config/client.md) catalogues the client file and
[server configuration](../config/server.md) the persisted server file.
[Changing server configuration](../architecture/config/changing-server-config.md)
covers the remote change transaction.
[Presentation snapshot](../architecture/presentation/presentation_snapshot.md)
covers the policy rule-view route and selector semantics, and
[configuration revisioning](../architecture/config/revisioning.md) covers
handler persistence policy.

## Screen structure

The settings screen is a root screen with native vanilla-style scope tabs for
the client and server scopes. Each scope tab opens an overview of category
navigation buttons. A category button carries an ellipsis to mark that it opens
a further page instead of performing an action.

A category opens a leaf page:

- the root scope tabs are hidden
- the title identifies the scope and the category
- related options are introduced by plain-text, non-interactive subgroup
  headings rather than interactive boxes or collapsing sections
- options use native option widgets
- only explicitly related controls share a row

A pair stacks vertically, in its original order, when the viewport is too narrow
for native half-width controls or either current translated label does not fit
its half-width control. This also applies to presentation-editor pairs,
including Allow/Block and selector/action rows. A lone half-width control
expands to full width under the same conditions. Dropdowns reserve room for the
arrow when measuring label fit. The native full-width list maximum is retained.
Rows and headings fit inside the GUI-scaled viewport with room for the
scrollbar. Footer controls stay inside the viewport without overlapping the
scrollable content. A clipped subgroup heading exposes its complete localized
text through a native tooltip without becoming interactive.

The footer is fixed. Back and Escape return to the current scope overview. Done
and Escape at the root close the screen. Keyboard traversal uses the platform's
native widget navigation in visual order. Scrollable content stays above the
footer rather than covering it. Each page retains its scroll position and focus
context, so returning to an overview and re-entering a category resumes where
the player left. If a keyboard edit changes the row layout, the list scrolls
only as far as needed to keep a previously visible focused control in view. A
window resize or GUI-scale change does not discard the session or a draft.

When a server page becomes editable or read-only, a press aimed at the previous
view, including its drag and release, cannot activate a newly exposed or enabled
control. The refreshed list accepts new clicks once it is visible.

## Category layout

The lists below give overview order, then subgroup and row order within each
category. Controls occupy a full row unless marked as paired or half-width.
Localized category labels retain their stable navigation
identities.

The client scope has eight categories:

- **Markers & Range**:
  - Reach and display duration: Ping Distance, then Marker Display Duration.
  - Marker target presentation: Target Text Size, then Marker Icon Size, then
    paired Distance Text Size and Extra Text Size, then Author Label Size alone
    in the left half-row, followed by paired Item Icons and Off-Screen Target
    Pointer Position, then Item Icon Background, paired Marker Name Color and
    Marker Content Color, Preserve Target Name Colors and Maximum Target Info
    Lines on separate rows, then the mode-specific rows. For Crosshair, they
    show Off-Screen Target Pointer Radius. For Screen Edge, they show paired Top
    Margin and Bottom Margin, then paired Left Margin and Right Margin. Off
    shows no mode-specific row.
  - Author presentation: paired Player Info and Team Color.
- **Target Selection**: Mark Transparent Blocks, Mark Blacklisted
  Targets, and Mark Fluids under a target-selection heading.
- **Wheel Appearance**:
  - Layout: paired Root Menu Distance and Submenu Size, then paired Inventory
    Max Width and Inventory Max Height.
  - Opacity & text: paired Wheel Opacity and Wheel Target Opacity, then paired
    Wheel Option Font Size and Wheel Target Font Size, then High Contrast Mode.
  - Gesture trail: Show Gesture Trail, then paired Trail Length and Trail
    Opacity.
  - Motion: Reduce Selector Motion.
- **Controls & Gestures** (see [Wheel Controls and hover](#input-interaction-controls)
  for which rows appear):
  - Opening: Wheel Hold Time, then paired Gesture Skips Long Press and Minimum
    Gesture Hold.
  - Compatibility: Long-Press Compatibility Mode, then Compatibility Time Slice.
  - Double-click Danger: Double-Click Danger Window, then Double-Click Danger
    Angle.
  - Marker cancellation: Cancel Cone Half-Angle.
  - Spatial selector gestures: Wheel Controls, Allow Escape to Cancel the
    Wheel, Use System Cursor, Allow Hover to Open Submenus, Virtual Pointer
    Sensitivity, then paired Center Deadzone and Entry Stroke Length, followed
    by Entry Dwell, Gesture Awareness, Return Ignores Gesture Awareness and
    Back-Hover Dwell.
  - Content & inventory selection: Enable Intent Selection for Content,
    Inventory Page Interaction, Inventory Edge Scroll Rate, Wheel Sensitivity
    and Wheel Acceleration.
- **Channel, Sound & Notices**: Ping Channel as a full-width text input under
  Channel, followed by Ping Volume, Configuration Notice Size, and Cooldown
  Feedback under Sound and notices.
- **Rendering & Config**: Entity Block Geometry under entity-block rendering,
  followed by the configuration-file action under its own heading.
- **Performance**: a Wheel options subgroup with Precise Selection Capture
  Period.
- **Debug**:
  - Easter Eggs: Show Easter Eggs.
  - Logging: Logging Detail.
  - Performance monitor: the HUD master switch and metric-selection controls.

The server scope has six categories:

- **Channel & Players**: Default Channel Mode and Player Tracking.
- **Send Rate**: Regeneration Time and Rate Limit.
- **Marker Duration**: Sync Duration.
- **Performance**: a Monitoring subgroup with Budget Delay Notifications. The
  Shared inventory budgets subgroup contains Physical Slots per Tick, Pending
  Memory, Display Byte Size, and Frame Byte Size. The Inventory preview subgroup
  contains Preview Period, Preview Variants per Client Period, Preview Slots per
  Client, Preview Slots Server-wide, Preview Targets per Client, Preview Client
  Byte Multiplier, and Preview Global Byte Multiplier. The Inventory tracking
  subgroup contains Tracking Period, Separate Tracking by Face, Separate Tracking
  by Player, Tracking Variants per Target, Tracking Slots per Target, Tracking
  Slots Server-wide, Tracking Stream Byte Multiplier, Tracking Snapshot Byte
  Multiplier, Tracking Global Byte Multiplier, Resync Cooldown, Heartbeat
  Cadence, and Byte Smoothing Window.
- **Server Presentation**: Server Policy.
- **Debug**:
  - Easter Eggs: Easter Eggs dropdown.
  - Logging: Server Logging Detail.
  - Performance monitor: independent Preview and Tracking collection switches.

All ordinary server controls occupy full-width rows. The independent Server
Policy editor is the exception and retains its native controls and related
Allow/Block pairs.

Each option's value semantics and persisted form remain owned by the
configuration catalogues. This page owns their UI placement, layout and help,
and whether a group edits local or server policy.

Changing the Off-Screen Target Pointer Position mode updates its mode-specific
rows immediately on the same page. Values hidden by the switch are retained. Its
persisted keys and placement behavior are owned by
[client configuration](../config/client.md#direction-indicator-safe-area).

Item Icon Background is present only while Item Icons is on, regardless of the
Off-Screen Target Pointer Position mode. Turning Item Icons off hides the row
and retains its stored choice. Its key and value semantics are owned by
[client configuration](../config/client.md#sound-reach-and-local-presentation).

Preserve Target Name Colors appears only while Marker Name Color is on.
Hiding the row retains its value. Maximum Target Info Lines displays the
localized Hidden label at zero.

The screen exposes no control for the native raycast cap. Its file semantics
remain in the client catalogue. The retired wheel radius and wheel timeout keys
are absent from the screen and have no persisted meaning
([client configuration](../config/client.md#obsolete-keys)). There is no
user-facing reload control.

## Dropdown controls

The following controls use vanilla-style dropdowns:

- **Client:** Off-Screen Target Pointer Position, Player Info, Team Color,
  Entity Block Geometry, Wheel Controls, Inventory Page Interaction, Cooldown
  Feedback and Logging Detail.
- **Server:** Default Channel Mode, Easter Eggs, Server Logging Detail and the
  Server Policy target type.

The button shows the localized current value. The menu lists localized choices
in their declared order and marks the current value separately from the mouse
or keyboard highlight. The closed button's tooltip and narration describe
what the setting controls. This help stays the same when the value changes.
In the open menu, both follow the highlight and explain the effect of that
choice. For example, Player Info's `Hold` choice names the bound player-list
key. Tooltips stay clear of the whole menu when space permits.

The menu stays inside the list viewport. It opens below the button when it
fits, otherwise on the side with more room. In a very short viewport it can
show a single row. The wheel scrolls the page when the menu is closed and only
the choices when it is open. The menu's scrollbar also supports dragging.

- **Open and confirm:** Click anywhere on the button, then click a choice.
  Enter, keypad Enter and Space open the menu or confirm the highlighted choice.
  A held key cannot confirm or reopen the menu through auto-repeat.
- **Browse:** Hover or use Up and Down to move the highlight. Shift has no
  special selection behavior. Only confirming a different value applies a
  change, once, without applying intermediate values.
- **Cancel:** Escape closes just the menu. Tab and Shift+Tab close it and
  continue native focus traversal. Clicking the button again or clicking
  outside consumes the click and closes the menu.

Page rebuilds, resize or GUI scale changes, loss of edit permission and leaving
the page discard the open menu. A click aimed at a menu still visible during
an asynchronous rebuild cannot activate a newly exposed control.

## Contextual help and localization

Every exposed value control provides native hover and keyboard-focus help. Help
first answers what the setting changes for the player: what the player can see,
how the game feels or behaves, or what the player can do. It uses ordinary
language and gives only the information needed to choose a value.
Implementation mechanics, protocol or authority boundaries, shared-budget
accounting, and sampling, frame, stream, or snapshot internals stay out of value
help. A term is not banned merely because it is technical. When a technical
concept is the setting itself, help explains what choosing it changes. Debugging
and performance options still state accurately what the choice shows or changes.

Numeric controls give each direction's benefit. Boolean controls explain Off
and On. Mention a cost only if the opposite direction's benefit does not
already explain it. When the setting is itself a behavior, such as the
Double-Click Danger window, both directions may describe the resulting feel
instead of only a benefit. For example, Physical Slots per Tick help says that
decreasing uses less performance and increasing allows more processing content.
Ping Distance help says the farthest distance at which a target can be marked.

Help includes a meaningful zero or unlimited value, a related-setting
interaction, a genuine restart requirement, or an irreversible consequence only
where the choice depends on it. The option or confirmation that owns it carries
that fact, rather than every control. Save timing and when a mechanic takes
effect remain with their owning contracts.

All fourteen category buttons state the category's purpose in a short phrase
rather than listing its controls. Draft, permission, and save timing stay with
the owning screen contracts. The category title and current scope supply
client/server context, so client and server counterparts may each use a short
purpose phrase. For example, the server Debug button may say
`Options for debugging the mod`, and the client button may use the
same-purpose client-scoped phrase.

Navigation and action controls also provide native hover and keyboard-focus
help. Scope tabs, category buttons, and Back identify where they lead and
distinguish navigation from final close. Done names the save-and-close action.
The persistence attempt and its outcome are owned by
[Client configuration loading, edits, and close](#client-configuration-loading-edits-and-close).
Reset help is one short action sentence naming the action and its client-wide
scope. In the Chinese locale it reads `重置客户端的全部设置项`, where the
localized fragments `重置` and `全部` use native red (`ChatFormatting.RED`,
`#FF5555`) and are passed as component arguments so each locale controls word
order. The confirmation dialog carries the consequences. The configuration-file
action describes its save, close, and open result and retains the
client-restart requirement for external edits. Presentation-editor help
distinguishes a view-only action and a refresh request from an action that
changes policy.

Labels, subgroup headings, tooltips, notices, and assembled visible format
strings, including presentation field descriptions, outcomes, and name/value
text, are localized in every bundled locale. Technical field IDs and selectors
retain their literal identities. Help uses native tooltip behavior.
Configuration catalogues remain the owners of detailed value meanings.

## Client slider display and editing

For a client numeric slider, a hand-written value between stops remains the
displayed and effective value. Only the handle projects to the nearest
selectable stop. The value is not snapped to that stop. A value outside the
track but accepted by the configuration model places the handle at the nearer
endpoint. For an ordinary client stepped integer control such as Wheel Opacity,
mouse or keyboard adjustment that stays within the occupied stop preserves an
off-stop exact value. Crossing into a different stop selects that stop's value.
The same rule applies to sliders with varying increments, including the
off-screen pointer radius, virtual-pointer sensitivity, inventory scrolling
controls and five marker scales. The marker sliders space their stops evenly
along the track.
An exact midpoint projects to the higher stop, and each arrow-key adjustment
moves one stop. Opening, rebuilding, or leaving a slider without input does
not change its in-memory value. Disk persistence follows
[Client configuration loading, edits, and close](#client-configuration-loading-edits-and-close).

[Client configuration](../config/client.md) owns accepted ranges, clamping,
and the stored format.

Wheel Opacity, Wheel Target Opacity, and Trail Opacity use percentage sliders
that accept and display values above full coverage. Wheel Opacity and Wheel
Target Opacity have no Off stop and always display a percentage. Trail Opacity
keeps its Off value at zero. [Wheel's presentation
contract](../architecture/picking/wheel.md#native-selector-presentation) owns
how those values render.

This projection is for client-scope controls only. Server-settings draft
sliders that retain an authoritative off-stop value as an additional exact
stop keep their separate rule under
[Server performance category](#server-performance-category).

## Input interaction controls

Use **Wheel Controls** to choose how to navigate and confirm in an
[open wheel](../architecture/picking/wheel.md#opening-and-selection).
All three modes show
[**Allow Escape to Cancel the Wheel**](../architecture/picking/wheel.md#escape-cancellation).
The page hides controls that do not apply:

| Control | When it appears |
| --- | --- |
| Use System Cursor | Left Click Only. |
| Virtual Pointer Sensitivity | Ping Key Only, Ping Key + Left Click, or Left Click Only with Use System Cursor off. |
| Allow Hover to Open Submenus | Ping Key + Left Click only. |
| Entry Dwell and Back-Hover Dwell | Ping Key Only, or Ping Key + Left Click with hover on. |
| Gesture Awareness and Inventory Page Interaction | Ping Key Only. |
| Return Ignores Gesture Awareness | Ping Key Only with Gesture Awareness on. |

Both click modes show the Free scrolling controls. See
[client configuration](../config/client.md#spatial-selector-interaction)
for which values are retained when switching modes. Gesture Skips Long Press
and Minimum Gesture Hold are independent of Wheel Controls.

Virtual Pointer Sensitivity controls how fast the virtual pointer moves in
menus and lists. Hiding the slider preserves its value. In Ping Key Only,
inventory side gestures also use Center Deadzone and Entry Stroke Length.
There is no separate inventory-only pointer or vertical mouse-sensitivity
control. The sensitivity row uses the shared
[client slider display and editing](#client-slider-display-and-editing) rule.
These shared controls' value semantics and persisted form are owned by
[client configuration](../config/client.md#spatial-selector-interaction).
Center Deadzone and Entry Stroke Length form a linked pair. The deadzone
slider's available maximum follows the current stroke, and moving either slider
refreshes the pair on the same page without a rebuild. A lowered stroke
therefore refreshes the deadzone slider's limit and any displayed value above
that limit. Opening the Wheel Appearance category shows the Root Menu Distance
slider's lower bound and displayed value for the current entry stroke. A
lowered stroke leaves an already-legal root distance and its displayed value
unchanged. The value relationship is owned by
[client configuration](../config/client.md#spatial-selector-interaction).

Entry Dwell displays milliseconds below 1000 ms and seconds from 1000 ms
upward, keeping the exact seconds fraction (for example, 1500 ms displays as
`1.5s`). Neither that display nor the handle's nearest-stop projection changes
the stored integer milliseconds or a hand-written off-stop value. The shared
[client slider display and editing](#client-slider-display-and-editing) rule
covers the handle and edit behavior, and
[client configuration](../config/client.md#spatial-selector-interaction) owns
the accepted range and clamping.

The leftmost Back-Hover Dwell stop is the Follow Entry Dwell choice. Later
stops reuse the Entry Dwell editing stops. A hand-written
duration between stops stays the displayed and effective value with the handle
at the nearest stop and is neither quantized nor re-saved. The keys, defaults,
accepted values and gesture semantics are owned by
[client configuration](../config/client.md#spatial-selector-interaction), and
[wheel](../architecture/picking/wheel.md#headless-spatial-menu-model) owns the
gestures and return behavior.

While compatibility mode is enabled, Gesture Skips Long Press displays OFF.
That toggle and Minimum Gesture Hold are disabled, and changing compatibility
refreshes their displayed value and availability on the same page. Leaving
compatibility mode makes them editable again without turning the shortcut back
on. The persisted preference-clearing relationship is owned by
[client configuration](../config/client.md#spatial-selector-interaction), and
gesture timing is owned by
[long-press timing](../architecture/input/long-press.md#optional-physical-hold-gesture).

Double-Click Danger Window and Double-Click Danger Angle are the two controls of
the [double-click Danger gesture](../architecture/input/double-click-danger.md).
Their keys and meanings are owned by
[client configuration](../config/client.md#press-wheel-and-cancellation-interaction).
The angle control's leftmost stop is its disabled value and presents the
complete localized `<setting name>: <off value>` label rather than a bare zero.
A non-zero value is presented as that setting's degree value. While compatibility
mode is enabled the control is disabled and shows the same disabled label.

When available, choose **Free** or **Full Mapping** under
[Inventory Page Interaction](../architecture/picking/wheel.md#interaction-modes).
Free shows three sliders, each on its own row:

- **Inventory Edge Scroll Rate** adjusts how fast the list scrolls when the
  pointer is above or below the rows.
- **Wheel Sensitivity** sets how far the list scrolls per wheel step before
  acceleration.
- **Wheel Acceleration** shows Off when its value is zero. Otherwise it shows
  the exact percentage, even if the handle sits at the far left. The
  steps get larger in the upper half of the slider.

Wheel Sensitivity, Inventory Edge Scroll Rate and Virtual Pointer Sensitivity
use the same slider stops. You can adjust each one independently.

Switching to Full Mapping hides the three inventory sliders. Switching back
restores their values, including values between stops.
Switching modes does not change **Enable Intent Selection for Content**.

## Logging profile controls

Logging Detail in the client scope and Server Logging Detail in the server scope
are independent [dropdown buttons](#dropdown-controls) for the profile owned by
[diagnostics and logging](../architecture/logging.md). On confirmation the
client row edits the configuration currently held by the handler and publishes
the changed profile immediately. The server row edits only the ordinary
server-settings draft. The
[server-settings transaction](../architecture/config/changing-server-config.md)
owns when an accepted server selection takes effect.

Each opening by mouse or keyboard checks the physical Alt key once (Option on
macOS). The menu offers `NORMAL` and `DEEP`, followed by `DEBUG` only if Alt
was down when the menu opened. Pressing or releasing Alt while the menu is open
changes neither its choices nor the selected profile. The next opening checks
Alt again. If `DEBUG` is already selected, opening without Alt keeps the
`DEBUG` caption but omits that choice from the menu.

A read-only server viewer sees the authoritative value, including `DEBUG`, but
cannot open the menu.

Each profile's help explains whether the log hides or includes sensitive
information. The button and the ordinary choices give no hint that `DEBUG`
exists. Its help appears only when the choice is visible. All help keeps the
activation gesture undisclosed.

## Easter egg controls

Both Debug pages have an [Easter Eggs](../architecture/markers/easter-eggs.md)
subgroup. Changing the logging profile never hides or resets either control.

The **Show Easter Eggs** toggle changes only the
[local display preference](../config/client.md#sound-reach-and-local-presentation).
It takes effect immediately in memory and follows the usual
[client save rules](#client-configuration-loading-edits-and-close).

The server's **Easter Eggs** dropdown edits the
[server settings draft](#server-settings-session). See
[Easter egg frequency](../config/server.md#easter-egg-frequency) for the values
and their chances.

The menu always lists `OFF`, `SELDOM` and `MORE_OFTEN` in that order. When
you open it with the mouse or keyboard, it checks two conditions independently:

- `REALLY` follows `MORE_OFTEN` only if the draft is set to `MORE_OFTEN`.
- `_DEBUG_FORCE_ALWAYS` appears last only if you hold down the physical Alt
  key (Option on macOS).

Both extra choices can appear together. The menu checks the conditions only
once per opening, so pressing or releasing Alt while it is open leaves the
list unchanged.

If a hidden value is already selected, the closed button still displays its
localized caption even when that choice is absent from the menu. A read-only
server viewer sees the authoritative value, including hidden values, but cannot
open the menu.

Help for the button and the ordinary choices never mentions the extra choices.
Each extra choice has help only while it is visible in the open menu. No help
explains how to reveal either choice.

## Performance monitor controls

The client and server Debug categories each contain a plain-text,
non-interactive Performance monitor subgroup. The subgroup adds no category or
navigation level, so the client scope has eight categories and the server scope
has six.

Each side's subgroup is visible only while that side's logging profile is
`DEBUG`. The client subgroup follows the current client runtime
`loggingProfile`. The server subgroup follows the server settings page's draft
when editable, and the known authoritative snapshot for a read-only viewer. The
two profiles control their subgroups independently. One side's `DEBUG` does not
reveal the other side's subgroup.
[Diagnostics and logging](../architecture/logging.md#profiles-and-disclosure)
owns profile meaning, while [client configuration](../config/client.md) and
[server configuration](../config/server.md) own persisted defaults and the
profile-derived clearing relationship.

Leaving `DEBUG` hides that side's subgroup. On the client it also turns the HUD
off and retains the metric-selection preferences. Returning to `DEBUG` does not
turn the HUD back on. On an editable server page it sets both collection
switches off in the ordinary server-settings draft, and actual collection
changes only when that draft is accepted. Returning to `DEBUG` does not restore
either switch. A read-only server viewer changes no collection state.

The server subgroup has two independent collection switches, Preview and
Tracking. Either lane can be enabled alone, and a switch is an ordinary
server-settings draft leaf. A draft edit does not start collection, and an
accepted update decides the applied value. The two lanes collect independently.
Measurement meaning and accounting remain owned by [inventory performance
monitoring](../architecture/presentation/inventory.md#performance-monitoring).
HUD grouping, formatting and state presentation are owned by [HUD projection
and presentation](../architecture/presentation/inventory.md#hud-projection-and-presentation).

The client subgroup has a HUD master switch and the metric-selection
preferences. Turning the HUD on enables the local monitor display. The
selections control what the client displays and requests. They do not enable or
disable server collection. The default summary selection and opt-in detail and
peak behavior remain owned by
[client configuration](../config/client.md#performance-monitor). HUD placement
and its remaining presentation contract are owned by [HUD projection and
presentation](../architecture/presentation/inventory.md#hud-projection-and-presentation).

Server numeric rows and Shared values follow
[server configuration authority](../architecture/authority/server-config.md#remote-performance-telemetry).
Their display states, including local-row continuity on lost authority, are
owned by [HUD projection and
presentation](../architecture/presentation/inventory.md#hud-projection-and-presentation).

Automated coverage is inventoried in
[configuration verification](../testing/verification/configuration-ui.md#performance-monitor-coverage).

## Server performance category

The Performance category begins with a plain-text, non-interactive Monitoring
subgroup and one full-width row: the Budget Delay Notifications server-value
toggle. The notice toggle's help states that enabling it tells administrators
when server work is held up for a sustained period, and disabling it stops those
notices. Value semantics and the persisted key are owned by
[server configuration](../config/server.md#persisted-fields).

The inventory administration controls follow in three plain-text,
non-interactive subgroups: Shared inventory budgets, Inventory preview, and
Inventory tracking. Each control edits one atomic leaf, and all twenty-one
numeric inventory settings use sliders. For integer settings, piecewise step
sizes apply only to UI adjustment, not file or server validation. Each integer
slider uses its field's validated bounds and preserves an in-range integer
between UI stops exactly as an additional stop. The five byte multipliers and
two size scalars retain their exact grids and the size-pair constraint owned by
[server configuration](../config/server.md#inventory-policy-object). Opening the
page, rebuilding it, resizing, or navigating never snaps a value or makes a
clean draft dirty. The authoritative snapshot's extra integer stop remains
available throughout the editing session even after another value is selected.
Selecting it again can therefore revert the leaf to clean.

Separate Tracking by Face and Separate Tracking by Player are native boolean
toggles immediately after Tracking Period, in that order, each in its own
full-width row. Their native hover and keyboard-focus help is localized in all
bundled locales and explains Off and On by their result. Off uses less server
work when player or face views match, and On tracks each player or face
separately. Keys and defaults remain owned by
[server configuration](../config/server.md#inventory-policy-object). Certified
view reuse and transition semantics are owned by
[inventory pools](../architecture/presentation/inventory.md#certified-tracking-observation-pools).

Each setting that supports unlimited mode has one explicit unlimited stop after
its maximum finite stop. Selecting that tail stop changes only the mode and
retains the finite value. Selecting a finite stop exits unlimited mode and uses
that selected value. One step left from the unlimited stop selects the maximum
finite value. Mode and retained value remain one atomic leaf. The persisted
keys, normalization behavior, and unlimited semantics are owned by
[server configuration](../config/server.md#inventory-policy-object) and
[inventory preview and tracking](../architecture/presentation/inventory.md).

The two inventory byte-size controls are sliders shown as physical KiB sizes
while their persisted form remains the finite display and frame size scalars
owned by [server configuration](../config/server.md#inventory-policy-object).
The display slider's maximum follows the current frame value. Lowering the
frame can lower the display value in the same atomic adjustment, which updates
both leaves and recomputes their dirty bits against the authoritative snapshot,
and shows a polite localized notice directly after the Frame Byte Size row. The
screen never raises the frame by itself to fit a display value. These two leaves
have no unlimited mode. The server's merged-pair validation, including its
rejection of a conflicting pair without mutating an unselected member, and the
no-acknowledgement transaction are owned by
[changing server configuration](../architecture/config/changing-server-config.md).

These controls belong to the shared ordinary server settings session and its
correlated snapshot, not to a separate inventory session. The draft, close, and
read-only rules in [Server settings session](#server-settings-session) apply to
them.

## Server presentation category

The client scope has no presentation-policy category. The server scope's
Server Presentation category contains only the Server Policy editor, with one
target-type dropdown over exactly the five fixed target types. The editor has
no property-entry control: property selections are not configured in the GUI.
The field list uses the connection's
[accepted field catalogue](../architecture/presentation/presentation_snapshot.md#field-manifest-and-value-model).
Until that catalogue is known, the page displays an unknown state rather than an
empty list. Entries are grouped by the field ID's namespace, not the owning
adapter's mod ID, and a repeated field ID produces one row.
The policy snapshot and status are independent of the ordinary
server-settings view, so that view does not gate entry to or viewability of this
policy page.

The category shows the selected target type's persisted white list, black list,
and whitelist-only rule. The connection-scoped mirror retains all five
target-type views, but the page renders one selected type at a time. The
target-type dropdown switches only the local view, stays available to a
read-only viewer, preserves selector drafts, and sends no rule-view read or
policy mutation request. The mirror has no authoritative values before the
first successful snapshot. Until then the status line presents the unsupported,
unknown, loading, timed-out, or errored state instead of a selector list, and a
silent or timed-out request is never reported as an unsupported route. Once a
view is known, its field outcome labels and retained selectors remain visible
with their state while a request is pending or the last response failed. Only a
known empty list is rendered as empty. A field's description states the value
it represents, and its displayed outcome states how the selected target type
treats the field. When the viewer may edit, the field rows keep their paired
allow and block toggles, and the advanced lists offer Add and Remove and a
whitelist-only control for the selected target type. Otherwise those controls
are inert. Each list keeps its own draft and feedback. Text typed in one list
survives page rebuilds, navigation, and server events. A successful server add
clears only that list's unchanged draft, while a failed, denied, or timed-out
add keeps its text for correction. Refresh asks the server for a fresh
correlated rule-view read and is available again for retry after a bounded
no-response timeout. Policy mutation actions send their requests when activated
rather than waiting for final root close. Typing a selector draft alone sends no
mutation.

The rule-view route, its disclosure, correlation, revision, and pending
lifecycle are owned by
[presentation snapshot](../architecture/presentation/presentation_snapshot.md),
which also owns the accepted field-catalog metadata, the per-target-type
application, and the outcome evaluation these rows display. The mutation
permission threshold is owned by
[server configuration authority](../architecture/authority/server-config.md).
Selector grammar and persisted shape are owned by
[server configuration](../config/server.md#presentation-policy-object).

## Marker display duration option

The Marker Display Duration option displays the complete localized label
`<setting name>: <value>` for both explicit durations and the follow-server value.
Its value semantics are owned by
[client configuration](../config/client.md). This page owns its displayed label.

## Channel preference option

The Ping Channel field edits the [local channel preference](../config/client.md#channel-preferences).
When empty, it shows **Global** if the current server snapshot specifies `GLOBAL`.
It shows **Synced to Vanilla Team** only if the snapshot specifies `AUTO` and the
player is on a vanilla team. The hint follows team membership while the page is
open. Other modes, an unknown mode, or a disconnect leave the hint blank. An
unsaved server draft does not change it, and a new snapshot does not replace a
channel name the player is typing.

## Client configuration loading, edits, and close

The client configuration loads at client initialization. Client option widgets
read and edit the configuration object the handler currently holds. Opening or
reopening the screen uses that already-loaded object and does not reload an
externally edited file. If the handler reloads and replaces that object during a
save attempt, the screen refreshes the displayed values and subsequent edits use
the replacement. Client modifications are live in memory while the screen is
open. Client persistence happens on the final root leave, apart from the file
action and reset behaviors below.

On final root close, the screen first attempts local `saveSafely`. Only if that
succeeds does it commit any dirty server-settings draft. On a failed local save,
the screen reports the local save failure without claiming that the
configuration file was written. It then offers the player a choice: continue
editing, retaining the server-settings draft so the next explicit root close
retries both steps, or leave without saving, which returns to the parent screen
without sending the ordinary server-settings update and does not guarantee that
already-applied in-memory client changes are rolled back. After a successful
local save, an invalid server-settings draft blocks the close and routes to the
owning category and first invalid field. It checks Send Rate before Marker
Duration before Performance, so a draft with several invalid leaves lands
deterministically. Because local persistence is attempted first, it can succeed
before a later server-draft commit fails. The snapshot-request, correlation,
field-mask, and no-acknowledgement transaction is owned by
[changing server configuration](../architecture/config/changing-server-config.md).
The screen therefore does not promise that the server applied or persisted an
update.

## Server settings session

The screen uses one server settings session for all controls in Channel &
Players, Send Rate, Marker Duration, Performance and Debug.

A connected client requests a snapshot when you enter the server scope or open
**Channel, Sound & Notices** in the client scope. It skips the request if the
session already has a snapshot or a pending request.

Switching scopes or categories preserves the snapshot, draft and any pending
request. Entering an ordinary server category does not request another snapshot.

The [Server Presentation category](#server-presentation-category) manages its
policy snapshot and status separately.

The ordinary server scope overview and its ordinary server leaf pages show the
session status: loading while a request is pending, a permission state when a
snapshot is viewable but not editable, and an unavailable state when no
authoritative snapshot exists. A snapshot the server marks non-editable is
retained as the read-only authoritative view rather than being discarded. For a
locally privileged requester it also records a denial, which is never presented
as an editable snapshot.

An accepted snapshot becomes the authoritative screen state, populates the
visible options, initializes the draft from the snapshot, and starts clean. A
read-only accepted snapshot renders those authoritative values without an
editable draft. `canView` holds while a safe authoritative snapshot is retained.
`canEdit` is a UI availability condition: local client permission, no recorded
denial, a loaded snapshot, and that snapshot's editable hint must all hold. It
is a UI hint rather than the server authorization boundary, which
[server configuration authority](../architecture/authority/server-config.md)
and [security](../architecture/security.md) own.

The draft begins when an editable authoritative snapshot is accepted. Controls
are inert unless `canEdit` holds. Each control recomputes dirty bits against the
authoritative snapshot. The Regeneration Time, Rate Limit, and Sync Duration
fields must parse as non-negative integers. Inventory booleans use their two
toggle states, while each numeric inventory leaf validates under its own kind,
bounds and, for decimal settings, exact grid and size-pair constraints. An
empty, malformed or out-of-range draft, or a decimal draft outside its exact
grid, remains dirty but makes the update plan unavailable. An in-range integer
between UI-only adjustment stops is valid and retained exactly. A draft that
returns every edited value to its authoritative value has no dirty bits and
produces no update plan. Thus no-change and invalid-draft states do not
dispatch a settings update merely because a page is open. The field-masked merge
and the no-update-result consequence are owned by
[changing server configuration](../architecture/config/changing-server-config.md#no-update-result).

Category, scope-tab, and overview navigation neither dispatches an update nor
discards, commits, or resets the server draft. Returning to an overview or
leaving the server scope retains the draft and the loaded snapshot. A late
snapshot continues to obey the request correlation owned by
[changing server configuration](../architecture/config/changing-server-config.md)
even when the player has navigated elsewhere or a confirmation dialog is open.

Disconnecting clears all connection-scoped ordinary-server permission, denial,
snapshot, pending-request, dirty, and draft state. Losing the local permission
state removes edit ability and drops the ordinary-server draft but retains a
safe authoritative view. An open ordinary server leaf page keeps rendering its
retained values read-only instead of returning to the overview. A retained
editable snapshot reopens with the draft reset to its values when permission
returns. A retained read-only snapshot requires a fresh request after promotion
to editor. An observed false-to-true local permission transition is required
before a previously recorded server denial can be retried. The permission
requirement itself is owned by
[server configuration authority](../architecture/authority/server-config.md).

## File action and reset

The configuration-file action saves and closes the screen before opening the
complete client configuration file. Its label and tooltip may name the
block-shape context it is offered from. It first runs the persistence sequence
used on final root close. If that sequence fails, it returns without opening
the file. On success it suppresses a stale close-save, closes the screen, and
asks the platform file opener to open the client configuration file.

Reset is available only on the client scope overview and confirms resetting
all client settings. A confirmed reset suppresses a stale screen save, resets
the in-memory configuration to its defaults, and recreates the screen session.
Recreating the session discards any server-settings draft. When a draft exists,
the reset confirmation explicitly warns that the unsaved server changes are
discarded. The configuration handler determines the reset result.
[Configuration revisioning](../architecture/config/revisioning.md) owns handler
protection and persistence policy.

Headless settings-screen input, close, external-replacement and reset coverage is
under
[assembled settings-screen input and close coverage](../testing/verification/configuration-ui.md#assembled-settings-screen-input-and-close-coverage).
Live external-edit and UI behavior is outside that evidence.

## Evidence boundary

The evidence for the server-settings snapshot and update seams is maintained in
[testing and verification](../testing/verification/configuration-ui.md#server-settings-snapshots-and-updates).
