# Configuration and settings UI verification

[Verification index](README.md) ·
[Manual and integration scenarios](manual-integration.md#manual-and-integration-scenarios)

Unless a section notes otherwise, the fixtures on this page run headlessly. They
do not open a game client or draw the settings screen.

## Configuration recovery and selection grammar

`BlockDisplayWhitelistTest` covers block-whitelist grammar and evaluation.
`ConfigHandlerResetTest` and `ConfigDefaultsIsolationTest` cover reset and
isolated-default state, including resetting all five marker scales.
`ConfigHandlerDiagnosticsTest`, `ConfigHandlerPersistenceTest`,
`ConfigHandlerVersionTest` and `ConfigPresentationMigrationTest` cover handler
persistence, diagnostics and migration. `ClientConfigValidationTest` and
`ClientConfigRangePersistenceTest` cover client distances, marker scales and
direction-indicator radius, including range limits, exact off-stop values and
preservation of the same-version file on an untouched load and save.
`TransparentBlockSelectionMigrationTest` covers transparent-selection migration
and guarded writeback. `ClientChannelCommandTest` covers the `pingforit channel`
command with temporary files and bundled locales.

`MarkerScaleTest` checks ordered scale stops, nearest-stop projection and exact
midpoints. `MarkerScaleMigrationTest` exercises percentage conversion before
clamping, mixed legacy and new fields, preservation of unknown data, and the
guard against overwriting a changed source after a failed migration write.

`ConfigHandlerPersistenceTest` covers loading a client file without the item
backplate key, saving it untouched without a rewrite and persisting the choice
independently of item icon visibility. `ConfigHandlerResetTest` covers resetting
the choice.

For marker text, `ConfigHandlerPersistenceTest` covers missing keys, independent
edits and out-of-range line counts in a same-version file.
`ClientConfigValidationTest` checks direct edits and clamp warnings.
`ConfigHandlerResetTest` includes the hidden name-color preference in a full
reset.

`ClientConfigValidationTest` checks Player Info and Team Color with explicit
nulls and unknown names before validation, and checks the serialized values after
validation or a null setter call. Each case retains the other mode.

`ClientConfigDirectionIndicatorTest` covers the canonical position enum
roundtrip, missing, null and unknown recovery, the 100 GUI-pixel radius default,
an off-stop 31-pixel value, and the four margin clamps.
`DirectionIndicatorRadiusScaleTest` covers the 41 ordered radius stops, the center
default, nearest-stop projection and clamped endpoint indices.
`DirectionIndicatorPositionMigrationTest` covers the real handler migration of
the legacy visibility boolean under
[same-version shape normalization](../../architecture/config/revisioning.md#same-version-shape-normalization),
including present-position precedence and guarded writeback.

The transformation and recovery contracts remain owned by
[configuration revisioning](../../architecture/config/revisioning.md#ordered-migration-and-writeback).
The selection grammar is owned by [client configuration](../../config/client.md).
These are headless model, handler, filesystem, command and resource fixtures.

## Inventory and spatial-selector configuration

`InventorySettingsTest`, `InventoryConfigRangeTest`, `InventoryConfigValuesTest`,
`InventorySettingsPersistenceTest` and `InventorySizeScaleTest` cover the
inventory budget, size-scale and persistence model. `ByteMultiplierDefaultsTest`
covers owning-field fallback, explicit values, unlimited mode and compatibility
APIs.

`SpatialSelectorSettingsTest` checks that new settings and older snapshot
constructors use `FREE`. Missing, `null` and unknown modes also give `FREE`.
The test checks that a snapshot retains the chosen mode and that the JSON
uses its uppercase name.
`ConfigHandlerPersistenceTest` checks that loading a file without the mode
leaves its bytes intact and that reloading a saved `FULL_MAPPING` choice
preserves it. `ConfigHandlerResetTest` checks that a reset restores `FREE` in
memory, on disk and after reloading.

`WheelControlModeConfigTest` covers **Wheel Controls** and **Allow Hover to
Open Submenus**. It checks each mode's click use and effective hover
permission, missing, `null` and unknown fallback, explicit persistence and
reset, and frozen snapshots. Returning to `PING_KEY_ONLY` does not restore
`FULL_MAPPING`.

For each click mode paired with `FULL_MAPPING`, the file tests vary the case
of each value independently. All eight uppercase and lowercase combinations
give `FREE` in memory and on disk after a same-version load. The tests check
that unknown members survive the writeback and a second save leaves the file
unchanged. Non-conflicting lowercase values, unknown mixed-case names and
missing mode settings do not trigger a rewrite. A file with only a version
and a volume setting also keeps its original bytes. After a writeback fails,
the test checks that retrying the save leaves a replacement file marked for
a newer mod version untouched.

`SystemCursorConfigTest` checks that **Use System Cursor** defaults to off in
new settings and when the key is missing or `null`. It tests both values in
all three wheel modes. The settings and their snapshots report the option as
active only when it is on in **Left Click Only**. After validation, the test
checks that the stored value and mode are unchanged. Snapshot constructors
that omit the option default it to off.

The file test loads a same-version file without the key and saves it without
edits. It compares the file text with the original after each operation.
The test then enables the option in **Left Click Only**, saves and reloads.
It switches to **Ping Key + Left Click**, saves and reloads again. The stored
value is still `true`, but the option is inactive. Resetting changes the
value to `false` both on disk and in the reloaded settings.

`EscapeCancelsWheelConfigTest` checks that **Allow Escape to Cancel the Wheel**
starts on in fresh settings and snapshots, including snapshots made with the
previous constructor. A snapshot keeps its value across later edits. If the
selector or its Escape field is missing or `null`, loading enables the option
and saving without edits preserves the original file. An explicit off choice
survives a reload. Reset restores the enabled default in memory, on disk and
after another load.

`SpatialSelectorSettingsTest`,
`GestureSelectionModeConfigTest` and `VirtualPointerSensitivityConfigTest`
check that previous snapshot constructors supply `PING_KEY_ONLY`, enabled
**Allow Hover to Open Submenus** and their other existing defaults.

`InventoryEdgeScrollRateConfigTest` and `InventoryWheelConfigTest` check the
three scrolling preferences together with pointer sensitivity:

- Editing one value leaves the others alone. Existing snapshots keep their
  values. Older constructors supply defaults for the settings they omit.
- Edits and handwritten JSON both respect the limits and keep the exact
  values between stops. Extra trailing zeros disappear. For wheel settings
  outside the allowed range, the snapshot contains the nearest valid value
  even before the client validates the file.
- A same-version file with missing or `null` settings loads the defaults.
  Loading or saving without edits leaves the file unchanged. After an edit,
  the tests compare the saved and reloaded values and check the file bytes.
  They also check the defaults after reset, including both wheel settings
  on disk and after reload.

`InventoryWheelAccelerationScaleTest` checks that the gaps between stops
never shrink and that the middle stop is 100%. Each stop maps back to itself.
The tests cover the limits, each midpoint and values just to either side.
They also check that the nearest stop for a tiny positive percentage with
a large negative exponent is the first one.

`SpatialSelectorSettingsTest`, `SpatialSelectorMigrationTest`,
`SpatialSelectorStrokeMigrationTest`, `SpatialSelectorDwellMigrationTest`,
`SpatialSelectorHoverMillisBoundaryTest` and `GestureSkipHoldConfigTest` cover
selector settings, migrations, gesture-skip configuration and the inventory-panel
fraction fixtures, including the obsolete keys catalogued by
[client configuration](../../config/client.md#obsolete-keys). The settings cases
include the stroke-bounded deadzone maximum, equality, frozen snapshots,
non-restoring stroke edits and extended trail-opacity clamping.

Entry Dwell cases cover saturation only outside the supported interval, exact
manual and loaded off-stop retention, the confirmed default stop, and the ordered
scale's ascending stops, endpoint saturation, nearest-stop round trips and upward
midpoint projection. Back-dwell cases cover the follow default and sentinel,
every legal explicit duration, resolution against the same held snapshot's Entry
Dwell, and freezing. The Back-dwell boundary case keeps the exact sentinel ahead
of integer narrowing, clamps out-of-range and fractional values, leaves a
same-version source unrewritten, and persists clamped older-source values through
guarded writeback.

`SpatialSelectorSettingsTest` covers root-distance normalization against the
stroke. `SettingsScreenInputLayoutTest` covers the Wheel Appearance lower bound
and displayed value after switching pages. The spatial-selector 0.5.2 migration
fixtures cover the boundary, old-source-only rewrite, independent member
revision, exact numeric matching, target and later retention, malformed-shape
preservation and guarded handler writeback, including the Back-dwell follow
revision.

`SpatialSelectorStayOpenMigrationTest` checks removal of the nested stay-open
member for boolean, `null`, string, array and object values. An upgrade that
skips intermediate versions removes the member and revises `stroke` in the
same step. Unknown siblings and the same key at the root survive. The raw step
leaves missing or non-object selectors unchanged. The member remains in server
documents. In client documents, it remains when the running version is below
the target or the stored version has already reached it. The handler case
checks that writeback keeps the explicit wheel mode and an unknown sibling.
Reloading leaves the file bytes unchanged.

The positive wheel and target opacity preference floors and clamping of an
explicit zero are covered by `ClientConfigBoundsTest`. `ClientConfigValidationTest`
covers JSON validation and round trip across those floors alongside a
trail-opacity value. `SpatialSelectorSettingsTest` covers trail-opacity clamping
including its zero Off value, and `ConfigHandlerPersistenceTest` covers the
combined load and save round trip.

`ClientConfigBoundsTest` also covers the 400% wheel and target font-size ceilings
and a 1000% input clamping to them. `SettingsScreenInputLayoutTest` covers both
mounted font-size sliders displaying and reaching the 400% ceiling.
`SpatialSelectorSettingsTest` covers the high-contrast default Off for fresh,
missing and null input, explicit choices and held-snapshot freezing.
`ConfigHandlerPersistenceTest` covers its load and save round trip.
`SettingsScreenInputLayoutTest` covers the mounted toggle updating the preference.

`GestureSelectionModeConfigTest` covers Gesture Awareness's off default for fresh,
missing and null input, the previous snapshot constructor defaulting off and
supplying the default **Ping Key Only** controls, filesystem-backed loads
without a rewrite, explicit awareness and Back exception choices saved under
their retained keys and reloaded independently, and independence from
long-press compatibility and opening-shortcut normalization.
`SettingsCategoryCatalogTest` checks the Spatial selector gestures group's row
order, including the exception's own row. `SettingsScreenInputLayoutTest` covers
the mounted Gesture Awareness switch and its press-time snapshot independence.
It checks the exception appearing only while awareness is enabled and retaining
and restoring its stored choice across hiding and re-enabling. Gesture Awareness
remains editable while compatibility mode is enabled. The mounted Back-Hover Dwell slider cases cover its follow stop and every Entry
Dwell position while awareness is off. Its
Back-Hover Dwell cases keep an off-stop duration exact through resize, category
re-entry and same-stop pointer or keyboard input, leave the source untouched when
a close saves no edit, and reload a crossed stop. They also cover the
seconds-boundary captions. `ClientConfigLocalizationTest`,
`SpatialSelectorSettingsLocalizationTest` and `SettingsLocalizationCoverageTest`
cover the renamed labels, help and follow-value resources across the bundled
locales, including the simplified Chinese Gesture Awareness terminology.

Runtime gating, Back gestures and the pre-open trajectory are inventoried under
[interaction verification](interaction.md#gesture-awareness-and-back-gestures).

`VirtualPointerSensitivityScaleTest` covers stop ordering, spacing and index
round trips, including out-of-range, nearest-stop and midpoint inputs.
`VirtualPointerSensitivityConfigTest` covers defaults and reset, clamping, frozen
snapshots and filesystem-backed persistence, including loads without a rewrite
and exact off-stop save and reload. Runtime eligibility and pointer motion are
covered under
[interaction verification](interaction.md#gesture-shortcut-opening). The
preference contract remains owned by
[client configuration](../../config/client.md#spatial-selector-interaction).
Performance controls are covered under
[server performance contract verification](#server-performance-contract-verification).

These are headless model, persistence and mounted-screen cases. The render seam's
separate zero-alpha inputs are inventoried under
[selector overlay layout and frame rendering](rendering.md#selector-overlay-layout-and-frame-rendering).

## Double-click Danger configuration

`DoubleClickDangerConfigTest`, `ClientConfigBoundsTest`,
`DoubleClickDangerWindowMigrationTest`, `ClientConfigLocalizationTest`,
`SettingsCategoryCatalogTest` and `OptionUtilsDecimalTest` cover the window and
angle preferences, beta2 migration, localization and catalog placement.

These are headless model, handler, codec and resource fixtures. The transformation
and exact values remain owned by
[configuration revisioning](../../architecture/config/revisioning.md#ordered-migration-and-writeback).
Screen presentation is owned by
[configuration UI](../../UI/settings-screen.md#input-interaction-controls).

## Server-settings snapshots and updates

`ServerSettingsModelTest`, `ServerConfigUpdateTest`,
`ServerConfigUpdateServiceTest`, the server-config packet fixtures,
`ChannelPlaceholderTest` and `ChannelPlaceholderScreenTest` cover the
server-settings request and session model, partial-merge and packet seams, and the
channel hint and page behavior.

`InventoryConfigValuesTest`, `ServerInventoryConfigPacketsTest`,
`ServerConfigVarNumbersTest`, `ServerInventoryDraftTest`,
`BudgetDelayConfigPersistenceTest`, `InventorySettingsPersistenceTest`,
`ServerSettingsModelTest`, `ModIdentityTest` and `ServerCoreTrackingConfigTest`
cover inventory administration, Tracking partition additions, draft and
persistence seams and the packet-facing server core.

Each loader's `ServerConfigTransportDiagnosticsTest` exercises the production
config send seam with headless diagnostics.

These are headless model, packet and widget seams. The
[transaction](../../architecture/config/changing-server-config.md) and
[wire](../../architecture/network/protocol.md#server-configuration-routes-server-config-request-v6-server-config-update-v6-server-config-snapshot-v6)
owners retain exact field selection and grammar.

## Logging-profile configuration and controls

`LoggingProfileConfigTest`, `ServerConfigLoggingProfileTest`,
`ServerSettingsLoggingProfileTest`, `LoggingProfileScreenTest`,
`SettingsCategoryCatalogTest`, `SettingsLocalizationCoverageTest` and
`ServerConfigVarNumbersTest` cover the client and server profile configuration,
remote leaf, drafts, mounted dropdown rows, catalog placement and bundled locales.

`LoggingProfileScreenTest` substitutes the GLFW key read and counts Alt checks
when opening the
[logging menus](../../UI/settings-screen.md#logging-profile-controls) by mouse and
keyboard. It varies physical keys independently of event flags, changes Alt
mid-menu, and checks the offered values, retained `DEBUG` caption, separate
button and profile hints, concealment of the activation gesture and the effects
of confirmation on the client runtime and server draft. It also exercises
read-only rows, permission loss and configuration replacement while a menu is
open.

The permission tests cover the first editable snapshot on a loading server Debug
page and permission restoration with the menu open, just dismissed or absent.
They simulate the frame swap and check the Preview switch and server draft across
repeated presses, a drag and release, and the first fresh click.

These are headless configuration, mounted-screen and resource fixtures.

## Easter egg configuration and controls

**Files.** `EasterEggConfigPersistenceTest` loads a missing, `null` or unknown
server frequency as `SELDOM`. A missing or `null` client `showEasterEggs` value
reads as `true`. In each case, loading and saving without edits leave the file
bytes unchanged. The test also saves and reloads both preferences and checks
that resetting them restores their defaults.

**Server edits.** `ServerCoreTrackingConfigTest` sends the same frequency
update at two permission levels. At level 2 the frequency stays `OFF`. At
level 3 the server saves `REALLY` and keeps the existing logging profile.
`ServerConfigUpdateTest` checks the reverse case: changing only the logging
profile preserves the frequency. An update with a `null` frequency fails
validation even when the mask selects another field.

`ServerSettingsEasterEggTest` checks how edits affect the draft:

- Changing the frequency selects it for the update. Restoring its original
  value clears that selection.
- An invalid rate limit blocks the update plan. Correcting it puts both edits
  in the plan.
- Discarding the draft or losing edit permission restores the server's value.
  Disconnecting resets the frequency to `SELDOM` and clears the plan.

**Packets.** `ServerConfigPacketsTest` and `ServerConfigVarNumbersTest`
round-trip all five frequency tags in both `UPDATE` and `SNAPSHOT`. In the
[update mask](../../architecture/config/changing-server-config.md#update-surface),
bit 32 selects the frequency. The decoder rejects unknown bits, including bit 33.

The decoder rejects missing, unknown, noncanonical or truncated frequency tags
and trailing bytes, even in updates that leave the frequency unselected.
Older Java constructors supply `SELDOM` when the caller omits the frequency.
A wire frame that ends after the monitor flags fails decoding.

**Controls.** `SettingsCategoryCatalogTest` checks that Easter Eggs precedes
Logging on both Debug pages. `LoggingProfileScreenTest` mounts the
[Easter egg controls](../../UI/settings-screen.md#easter-egg-controls) in English.
Clicking **Show Easter Eggs** changes the local preference and leaves the
server snapshot, draft and update plan unchanged.

The test varies the server draft and simulates Alt presses. It checks the
order of `OFF`, `SELDOM` and `MORE_OFTEN` and the two extra choices:

- Opening with `MORE_OFTEN` selected adds `REALLY`. Holding Alt at opening
  adds `_DEBUG_FORCE_ALWAYS` last. The test also opens the menu with both.
- The menu reads Alt once per opening. Releasing Alt leaves the list unchanged.
- The button retains the selected hidden value after the menu closes. Help
  follows the highlight without explaining how to reveal the hidden choices.
- A read-only button shows the hidden value but cannot open the menu. The
  test records no Alt reads.

`SettingsLocalizationCoverageTest` checks labels and help for both controls and
all five choices in eight locales. On-screen tooltips, narration, physical
Alt/Option input and persistence across a client restart remain unverified. See
[New Year Easter eggs](manual-integration.md#new-year-easter-eggs).

## Performance monitor coverage

The [performance monitor controls](../../UI/settings-screen.md#performance-monitor-controls)
have headless catalog, navigation, model, mounted-screen and localization coverage
in `SettingsCategoryCatalogTest`, `SettingsNavigationModelTest`,
`LoggingProfileScreenTest`, `ServerSettingsMonitorTest` and
`SettingsLocalizationCoverageTest`. `MonitorLabelsLocalizationTest` loads the
eight bundled `assets/pingforit/lang/<locale>.json` resources. It asserts:

- every required monitor key is a non-blank string.
- every display metric's label, short label and tooltip and every scope label resolve to bundled keys.
- format and unit keys carry compatible signatures accepted by the Java formatter, while the other required keys contain no argument placeholders.
- compact labels omit source and lane keys, and summary short labels equal the full label.
- prepared HUD rows, raw-metric output and every status resolve per locale, with exactly three localized `hud.status.off` segments for an OFF status and none otherwise.

### HUD UX coverage

The HUD compact-label vocabulary, formatter, display model, layout, cache, paint
and ABI coverage is owned by
[HUD formatting and layout checks](inventory.md#hud-ux-coverage).
Related HUD reservoir and wrapping coverage is owned by
[stable HUD reservoir UX coverage](inventory.md#stable-hud-reservoir-ux-coverage)
and [stable semantic HUD wrapping coverage](inventory.md#stable-semantic-hud-wrapping-coverage).
Disabled-path allocation and clock coverage is under
[allocation and clock checks](inventory.md#allocation-and-clock-checks).
The projection contract is
[HUD projection and presentation](../../architecture/presentation/inventory.md#hud-projection-and-presentation).

These are headless catalog, mounted-screen, resource and HUD data checks. They do
not verify on-screen HUD appearance.

## Server performance contract verification

The [UI](../../UI/settings-screen.md#server-performance-category),
[configuration](../../config/server.md#inventory-policy-object),
[revisioning](../../architecture/config/revisioning.md#same-version-shape-normalization)
and
[wire](../../architecture/network/protocol.md#server-configuration-routes-server-config-request-v6-server-config-update-v6-server-config-snapshot-v6)
contracts are exercised by the headless fixtures below.

`InventoryPerformanceOptionTest`, `InventoryPerformanceScaleTest` and
`InventoryConfigRangeTest` cover the performance controls, slider scales and
range parsing headlessly. The five slot sliders add native track coverage at
compact and standard widths. Slot-scale cases keep the four ordinary slot counts'
fine low stops shared with the variants field and expect one constant stop
spacing and stop count per full doubling region from 256. The server tracking
count keeps its own grid with doubling regions from 2048, and the variants field
keeps its 8-step high grid. Raw snapshot and rate-only update frames carrying one
value above each slot-field maximum, in both limit modes, are marked corrupt with
all bytes consumed. The persistence fixture loads values above the current
ceilings in both limit modes and expects clamping to those ceilings. It writes
nothing until a real edit, and then persists and reloads the clamped values
without a broken backup. Common coverage spans the range, values, persistence,
settings, packet, draft, slider-option, scale, runtime-scale and pooled-backend
classes. The runtime-scale fixture uses a 16,384-address source, 64 physical slots
and a 512-tick window.

`PendingMemoryMigrationTest` covers pending-memory migration and guarded
writeback for unknown data. `ServerInventoryConfigPacketsTest`,
`ServerConfigVarNumbersTest` and `ModIdentityTest` cover version-six packet IDs
and strict raw fixtures. Inventory `OFFER` value-bound coverage is owned by
[inventory verification](inventory.md#resynchronization-and-budget-policy-verification).
The server Performance localization fixtures cover all eight bundled locales.

These are headless model, packet, persistence, slider-option and runtime-scale
fixtures.

## Settings-screen navigation, catalog, layout and localization

The [configuration UI](../../UI/settings-screen.md) fixtures cover model, catalog,
geometry, headless native-widget/list and resource behavior.
`SettingsNavigationModelTest`, `SettingsCategoryCatalogTest` and
`PresentationFieldOutcomeTest` cover navigation, catalog and the server
presentation policy role. The
[UI contract](../../UI/settings-screen.md#category-layout) owns category and
grouping rules.

`SettingsScreenLayoutTest`, `SettingsRowWidgetsTest`, `SettingsOptionsListTest`,
`SettingsEnumOptionTest`, `SettingsTitleWidgetTest`,
`DeferredActionCoordinatorTest`, `SettingsScreenFocusKeyTest`,
`SettingsListFocusTest`, `InventorySizeOptionTest`, `OptionUtilsDecimalTest` and
`ClientConfigValidationTest` cover layout, native widget/list, focus, codec,
formatting and cooldown-feedback coverage. `SettingsDropdownMenuTest` checks
placement above and below the button, tooltip clearance, compact viewports,
selection after scrolling and narration when the current value is absent from the
menu.

`SettingsCategoryCatalogTest` covers the marker scale rows and the off-screen
pointer position entry with its mode-filtered rows. `OFF` adds neither radius nor
margins. `CROSSHAIR` adds the radius. `SCREEN_EDGE` adds the two paired margin
rows. The test also checks the order of the controls in **Content & inventory
selection**. In the spatial-selector section it checks that **Wheel Controls**,
**Allow Escape to Cancel the Wheel**, **Use System Cursor** and **Allow Hover
to Open Submenus** precede **Virtual Pointer Sensitivity**, with Escape
cancellation on its own row between Wheel Controls and Use System Cursor.

`SettingsEnumOptionTest` exercises client dropdowns, including Inventory Page
Interaction and **Wheel Controls** under Controls & Gestures. It checks the
order of the choices, their captions and the help shown after confirmation. For
Wheel Controls the choice order is Ping Key Only, Ping Key + Left Click and
Left Click Only. It inspects the text prepared for narration, including the
player-list key binding. It counts
native save calls while browsing, choosing the current value again and
confirming a change. After clearing Player Info and Team Color, the test
opens the marker page and checks both default captions and the save count.
`SettingsLocalizationCoverageTest` checks the resources for buttons, choices
and narration in all eight languages. It also checks position labels, the wheel
control mode choices and the arguments used to format the radius and margin
settings and their help.

`SteppedSliderTest` covers headless integer and float slider projection, off-stop
value and caption retention, and value codecs. The integer edit cases distinguish
no-op and stop-crossing input from direct option edits by counting setter, save
and change callbacks, not file writes. The
[settings-screen contract](../../UI/settings-screen.md#client-slider-display-and-editing)
owns the display and editing rules.

`InventorySettingsLocalizationTest`, `BudgetDelayLocalizationTest`,
`SpatialInventoryLocalizationTest`, `SpatialSelectorLocalizationTest`,
`SpatialSelectorSettingsLocalizationTest` and
`PresentationSettingsLocalizationTest` cover localization resources and format
expectations across all eight bundled locales.

`ClientConfigLocalizationTest` and `SettingsLocalizationCoverageTest` check
labels and help in all eight locales for:

- **Inventory Page Interaction** and **Wheel Controls**, including the label
  and tooltip for each choice.
- **Allow Hover to Open Submenus**, **Allow Escape to Cancel the Wheel** and
  **Use System Cursor**. The Escape cancellation tooltip must contain no
  argument placeholders.
- **Inventory Edge Scroll Rate**, **Wheel Sensitivity** and **Wheel
  Acceleration**, including the arguments their format strings accept.

`ConfigEnumLocalizationTest` checks enum value labels and choice tooltip keys
for Wheel Controls and the other enums in `en_us` and `tr_tr` under the root,
US and `tr_TR` JVM default locales.
`ClientConfigLocalizationTest` also checks the **Wheel Left Click** binding and
the standalone conflict warning in every bundled locale. Both are nonblank and
free of argument placeholders, the warning keeps the `[Ping for It] ` prefix,
and the simplified Chinese binding and warning match the confirmed literals
character for character.
`SpatialInventoryLocalizationTest` checks that the scroll hint takes no
arguments. It formats the number of rows found both alone and alongside the
selected row number in each language.

These are headless model, catalog, layout, widget and resource fixtures. They do
not show rendered controls or narration.

## Assembled settings-screen input and close coverage

`SettingsScreenInputLayoutTest` assembles the production screen and dispatches
native mouse, keyboard, wheel and slider-drag input headlessly, with caption
reflow, dialog recovery and binding and close-path cases. Its mounted sensitivity
slider cases check off-stop caption and value retention with handle projection
through resize and re-entry. They distinguish same-stop input from drag and
keyboard edits. They compare an unchanged source file on untouched close with the
persisted final value after editing.

In Free, the test finds three full-width sliders under Inventory Page
Interaction, each with its own tooltip. Browsing or confirming the current
mode leaves the controls in place without a save call. Choosing Full Mapping
triggers one native save call before the page hides the sliders. The dropdown
keeps focus and the list keeps its scroll position within the new bounds.
Switching back restores all three values without changing pointer sensitivity.

`SettingsScreenInputLayoutTest` also mounts the new mode controls. With
**Ping Key + Left Click** selected, toggling **Allow Hover to Open Submenus**
off hides Entry Dwell and Back-Hover Dwell while leaving the Center Deadzone
and Entry Stroke Length sliders visible. The toggle keeps focus and makes one
native save call. Switching to **Ping Key Only** hides the hover row and shows
both dwell sliders. Returning to **Ping Key + Left Click** keeps the stored
off choice and leaves both sliders hidden until hover is enabled, when they
return with their exact off-stop captions and no extra native save calls.

`SettingsScreenInputLayoutTest` checks the help key for **Allow Escape to
Cancel the Wheel** and verifies that the toggle starts on. In all three
modes, the toggle is active and visible on its own full-width row directly
after **Wheel Controls**. The next row shows **Use System Cursor** in **Left
Click Only**. The other modes hide that row.

Pressing Space and clicking the toggle each change the in-memory preference
and trigger one native save call. The list, row and control stay mounted.
The toggle retains focus after Space, and both edits preserve row order and
scroll position. After Space, a new snapshot reflects the edit and the
earlier snapshot keeps its original value.

`SettingsScreenInputLayoutTest` checks which controls the screen builds at
each step. It starts with **Use System Cursor** off.

| Action | Use System Cursor | Virtual Pointer Sensitivity |
| --- | --- | --- |
| Start in **Ping Key Only** | Hidden | Present |
| Select **Left Click Only** | Off, with the expected tooltip key | Present |
| Turn the toggle on | On | Hidden |
| Switch to **Ping Key Only** | Hidden, still set to on | Present |
| Return to **Left Click Only** | On | Hidden |
| Turn the toggle off | Off | Present |

The stored sensitivity stays the same throughout. The test counts one call
to the simulated save handler per mode change or toggle click. The snapshot
taken before the first toggle click still reports the option as inactive
afterward. On switching to **Ping Key Only**, a new snapshot reports the
option as inactive. The one taken in **Left Click Only** with the toggle on
still reports it as active.

A separate test starts in **Ping Key Only** with **Full Mapping** selected.
**Allow Hover to Open Submenus** is on. **Long-Press Compatibility Mode** and
**Use System Cursor** are off. The test runs once for each click mode:

- Highlighting the mode leaves the settings and rows in place without a save
  call. Confirming sets **Inventory Page Interaction** to **Free** and hides
  it along with **Gesture Awareness** and **Return Ignores Gesture Awareness**.
  The hover and dwell rows appear in **Ping Key + Left Click** only.
- Both click modes keep **Gesture Skips Long Press**, **Minimum Gesture Hold**,
  **Virtual Pointer Sensitivity** and all three inventory scrolling sliders active.
- Returning to **Ping Key Only** brings back the inventory control set to
  **Free**. The hover and gesture preferences retain their original values.

For values between stops, the tests compare the exact caption with the
position of the handle at the nearest stop. Staying on that stop keeps the
value without a save call. Crossing to another stop changes only the chosen
slider and triggers one native save call. The cases include both wheel sliders'
endpoints and the localized Off and 100% captions for Wheel Acceleration.
For a small positive value such as `1E-500`, the caption shows the number
even when the handle sits at Off.

The [dropdown cases](../../UI/settings-screen.md#dropdown-controls) count setter
and native save calls when skipping intermediate choices. They cover caption and
arrow clicks, held keys, Tab traversal, cancellation without activating Back,
wheel routing, scrollbar dragging, focus after row reflow and stale input after
resize, configuration replacement or a policy broadcast. The server cases check
the button and candidate hints for Default Channel Mode and the Server Policy
target type. They inspect the channel draft and its dirty fields before and after
permission loss. For Server Policy they check the selected rule view and pending
requests for both a read-only viewer and an editor. During a permission broadcast,
initial load or refresh, the tests check that stale clicks neither focus a newly
enabled selector field nor submit a whitelist-only change. A fresh click after the
frame swap lets the user type in the field.

The mounted marker controls check independent edits, exact off-stop captions and
handle projection through resize and category re-entry, and persistence after
selecting the last stop. The layout cases check a full row for each of the first
two controls, a pair, and a left half-row with no focusable neighbor. They exercise
narrow windows and a caption too long for a half-width slider. Keyboard edits that
join or split a pair check focus and scroll position at both edges of the list
viewport. For live rendering and interaction, see
[marker target presentation](manual-integration.md#marker-target-presentation).

The same headless fixture covers the linked Center Deadzone and Entry Stroke
Length sliders under mouse drag and keyboard edit, including immediate deadzone
clamping, the refreshed slider cap and no restoration on a later increase. It
also covers the mounted Wheel and Wheel Target Opacity sliders at their positive
minimum, the Trail Opacity slider at zero, and legal off-stop retention. Entry
Dwell mounted cases write every pointer stop's exact duration. They keep a
hand-loaded off-stop duration, its projected handle and its caption unchanged
through resize, category re-entry and same-stop pointer or keyboard input until a
different stop commits. Caption cases show exact milliseconds below one second
and exact seconds from one second upward, including fractional and whole-second
forms. The fixture injects snapshot, permission, parent-screen, file-writer and
failure state while bypassing GPU, mouse, window and title work.

The same headless fixture covers the off-screen pointer controls through native
dispatch. Switching the position rebuilds the mode-specific rows while retaining
focus, list scroll and values hidden by the previous mode. It exposes the radius
or paired margin sliders for the active mode. The radius slider has 41 editing
stops at equal track spacing, covering 20 to 500 GUI pixels with 100 at the
center. The mouse selects the nearest stop, endpoint clicks reach 20 and 500, and
either arrow advances one stop, at compact and standard widths. A hand-written 31
GUI pixels remains the effective and displayed value while the handle projects to
the nearest stop (30). Clicks or drags within that stop do not rewrite 31, and
selecting another stop uses that stop's value. The margin sliders retain
one-GUI-pixel arrow steps and endpoint clicks. The four margin controls also check
narrow-viewport pair stacking, while the radius stays a single row. Both slider
groups check formatted captions and attached help. Editing a control, switching
to a mode that hides it, and then finishing with Done saves the hidden edit.
Returning to the overview with Back alone does not write.

The Item Icon Background case checks that toggling Item Icons hides and restores
the row after input dispatch, retaining focus, scroll and the draft across all
pointer modes. The marker text case checks independent color controls, a keyboard
edit to Preserve Target Name Colors that survives hiding the row, and clicks at
both ends of the line slider, including the Hidden caption. Both cases check that
Back alone leaves the file untouched and Done saves a hidden edit for the next
session.

Live mode switching, tooltip presentation and keyboard-focus visibility for the
off-screen pointer controls remain unverified. See the
[direction-indicator scenario](manual-integration.md#direction-indicator). Live
dropdown rendering, tooltips, spoken narration, GUI scale changes and physical
Alt or Option input also remain unverified. See the
[settings scenario](manual-integration.md#settings). The mounted
**Use System Cursor** and **Allow Escape to Cancel the Wheel** cases do not
render the rows or their help. Live row visibility, help, Escape cancellation
and persistence across a restart remain unverified. See the
[wheel controls scenario](manual-integration.md#wheel-controls).

## Assembled settings-screen resize

`SettingsScreenResizeTest` assembles production widgets and runs four headless
resize cases. A client overview reset recovers after a native resize without
rebuilding the page. Reset is never offered on the server overview or on either
scope's leaf pages. A retained subgroup heading keeps full-text help when a
native resize makes it clip. The server presentation heading retains its
dedicated help instead of generic full-text help.

These are headless mounted-widget layout checks. They do not render the screen.
