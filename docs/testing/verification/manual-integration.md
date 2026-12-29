# Manual and integration verification

[Verification index](README.md) · [Build checks](build-checks.md)

## Manual and integration scenarios

The client checks need a running game. Use a development client for fault
injection and controlled inputs. Run the GPU probes separately in hidden
windows. They inspect pixels or native draw calls without a game session.

Checked items have been retested. Unchecked items still need verification.
Throughout these scenarios, **Ping** means the **Ping Location** key binding.

| Environment | Scenarios |
| --- | --- |
| Client input | [Selector text](#selector-readability), [inventory page interaction](#inventory-page-interaction), [wheel controls](#wheel-controls), [Back and ice](#wheel-back-progress-and-ice), [rendering diagnostics and interruption](#rendering-diagnostics-and-wheel-interruption) |
| Client settings and display | [Settings](#settings), [marker scales](#marker-target-presentation), [direction indicator](#direction-indicator) |
| Connected clients and server | [Negotiation and policy](#presentation-negotiation-and-policy), [world-backed preview](#world-backed-preview-and-property-creation), [local target loss](#local-target-loss), [receipts](#multiplayer-receipts-and-updates), [entity tracking](#entity-tracking-on-a-multiplayer-client) |
| Multiplayer HUD | [Marker names and extra information](#marker-names-and-extra-information), [dropped items](#dropped-item-name-and-count) |
| Two clients and a server with a controllable clock | [New Year Easter eggs](#new-year-easter-eggs) |
| Installed optional mods | [Sable and Simulated in a live world](#sable-and-simulated-in-a-live-world), [installed external presentations](#installed-external-presentations) |
| Hidden OpenGL window | [Stock GUI](#stock-gui-gpu-probe), [pointer clipping](#pointer-renderer-and-nested-scissor), [native item depth](#native-item-depth), [HUD submission and overlap](#marker-hud-submission-and-overlap), [marker outlines](#marker-outline-gpu-scenario) |
| Hidden GLFW framebuffer | [Offscreen selector frames](#offscreen-selector-frames) |

### Selector readability

- [ ] Repeat for every [bundled locale](../../../README.md#languages) except
  English (US) and Simplified Chinese:
  1. Switch Minecraft to the locale. Hold the ping key and open the root
     wheel and populated submenus.
  2. Move focus between entries. Look for clipped or unreadable titles,
     untranslated keys and unintended fallback text.

### Inventory page interaction

Aim at a container, hold Ping to open the wheel and choose the inventory
list under Details. For the automated checks, see
[interaction](interaction.md#inventory-list-gestures-and-navigation),
[configuration](configuration-ui.md#inventory-and-spatial-selector-configuration)
and [rendering](rendering.md#selector-overlay-layout-and-frame-rendering).
For the inventory checks below, set **Wheel Controls** to **Ping Key Only**
under **Controls & Gestures** → **Spatial selector gestures**. **Inventory Page
Interaction** is under **Controls & Gestures** → **Content & inventory
selection**. **Ping Key + Left Click** and **Left Click Only** use **Free**
with **Back** and **Intent** buttons and are covered under
[wheel controls](#wheel-controls).

**Settings in Ping Key Only**

- [x] Remove `spatialSelector.inventoryInteractionMode` from a client file
  for this version. Launch the game. Under **Controls & Gestures** →
  **Content & inventory selection**, check that **Inventory Page Interaction**
  shows **Free**. Read the help for the setting and both choices. Check that
  the file still omits the key before editing or closing the screen. Closing
  the screen can save the settings.
- [x] Choose **Full Mapping**. Check that **Enable Intent Selection for
  Content** retains its value. Click **Done** and check that the file contains
  `FULL_MAPPING`. Restart and check that the dropdown shows **Full Mapping**.
  Reset the client settings. Check for `FREE` in the file and **Free** in the
  dropdown after another restart.
- [x] Set the three scrolling preferences to distinct values between stops in
  the [client file](../../config/client.md#spatial-selector-interaction) and
  restart. In Free, check that each caption shows the exact value and that
  each handle rests on the nearest stop. Switch to Full Mapping and back.
  All three sliders should disappear and return with their values intact.
- [x] Edit each slider separately. Check Off and the midpoint of Wheel
  Acceleration. Close with Done and compare the saved values with the settings
  on the next launch. Reset the client settings and check the defaults.
- [x] In another bundled language, read the mode descriptions, slider labels,
  values and help. Check that they fit. In a narrow panel, check the wheel
  hint and the number of rows found while the scan is running.

**Scrolling and selection in Ping Key Only**

- [x] In Free, use a touchpad or high-resolution wheel to stop between rows
  in the middle of a long list. Check both ends of the panel. Text, icons,
  borders and fills should fade as they disappear, stay still when scrolling
  stops and never cover the header or footer. Reverse at each end of the list
  and check for an immediate response.
- [x] In Full Mapping, compare the
  [row sizes](../../architecture/picking/wheel.md#full-mapping-presentation)
  in panels that fit nine and ten rows. Scroll slowly, then reverse. Rows
  should shrink faster toward the edges and keep shrinking as they fade out.
  They should grow smoothly on the way back in. Check that rows stay clear
  of one another, the header and the footer. The selection frame should stay
  put. With the same panel and fewer items, check that each slot keeps its
  size and unused space stays blank.
- [x] In Full Mapping, stop moving the wheel and mouse and wait 200 ms. If the
  row's center is less than a quarter of a full row height from the fixed
  frame's center, the row should ease into place without overshooting. If a
  whole wheel step leaves the row already centered, it should stay centered
  without rebounding. If the row's center is a quarter of that height or more
  from the frame center, it should swing past center once or twice, less each
  time, before stopping. In each case, the selected row, release target and
  gold bars in the frame borders should stay unchanged. Move the mouse or
  turn the wheel during the settle and check that the display continues from
  its current position.
  Turn on reduced motion and repeat: the display should follow directly and
  snap after the same wait without a rebound.
- [x] In Full Mapping, start on the first row and move down to the last.
  Check that each can settle in the center frame. Turn the wheel by part of a step.
  The pointer is hidden, so check the actual selected row. A small vertical
  mouse drift should be filtered by the wheel lock and leave that selection
  unchanged. The Free scrollbar should be absent. The footer should show the
  wheel and mouse up/down hints together, on one line when wide and separate
  without overlap when narrow. Check that no crosshair, trail or native mouse
  cursor appears.
- [x] Move horizontally across the frame toward each button. Check that the
  ticks stay fixed on the frame's top and bottom borders. The two gold bars
  should move together and follow the button edges without covering the labels.
  On a small panel, check that the ticks leave the neighboring rows clear
  when scrolling stops.
- [x] In Full Mapping, check the
  [minimum mouse speed](../../architecture/picking/wheel.md#selecting-rows-with-the-mouse-and-scroll-wheel)
  on a list of four items. At 1× sensitivity, move down by two unscaled row
  heights. The selection should advance from the first row to the fourth.
  Halve the sensitivity and repeat with a new hold. It should take twice
  the travel to reach the same position. Return to 1× and repeat on a long
  list where the full-screen mapping is faster. The same movement should
  scroll more than three rows.

**Back and Intent in Full Mapping**

After resetting the settings, open **Controls & Gestures**:

- Under **Spatial selector gestures**, set **Wheel Controls** to **Ping Key
  Only**. Under **Content & inventory selection**, choose **Full Mapping** and
  turn on **Enable Intent Selection for Content**.
- Under **Spatial selector gestures**, turn off **Gesture Awareness** for
  the dwell checks. Keep **Center Deadzone** smaller than **Entry Stroke
  Length** so you can stop between them.

Use a container with several rows that offer Ping Type menus. Reopen the
list for each check.

- [x] Use a chest whose Details menu shows only Inventory and Back. To set
  this up on a test server, open [Server Policy](../../UI/settings-screen.md#server-presentation-category)
  → **Entity block policy**. Turn on **Whitelist only** and allow only
  **Inventory items**. Restore the original policy after checking both layouts.
  1. Move diagonally up and right to enter Details. Move right and pause to
     open Inventory. Back should be on the left and Intent on the right.
  2. Enter Details the same way on a new visit. This time move about 10° left
     of straight up and pause. Back and Intent should swap sides, along with
     their progress lines and the tick rows extending to them. Only Intent
     should have an overlapping rear frame.
- [x] Turn off content intent and reopen the list. Push diagonally against
  the Forward edge. The gold bars should stop at the panel edge while the
  selection moves between rows. Intent should be absent. Reverse horizontally
  and check that the bars respond immediately. After a wheel step, slight
  vertical drift should leave the selection unchanged. Keep moving vertically
  in one direction to regain control. Turn content intent back on and reopen
  the list. Check that Intent returns.
- [x] Move toward Back until you reach the entry stroke. Hold still for
  **Back-Hover Dwell** and check that you return to Details.
- [x] Check when the Forward timer starts:
  1. Move toward Intent. Stop just beyond the deadzone, short of the entry
     stroke. Intent should gain focus. Wait for a full **Entry Dwell**. Both
     progress lines should stay at rest and the row menu should stay closed.
  2. Continue to the entry stroke and hold still. Only the Intent progress
     line should grow. After **Entry Dwell**, the row menu should open with
     the pointer at its center.
- [x] Release Ping directly on the selected row. Check that the row is marked.
- [x] Reach the Forward stroke and use the wheel to select another row with
  a menu during the dwell. Check that the progress line resets and the menu
  opens only after another full **Entry Dwell**.
- [x] Turn on **Gesture Awareness**. Move horizontally to the Forward stroke
  and wait for the minimum focus interval. Before **Entry Dwell** finishes,
  [turn straight down](../../architecture/picking/wheel.md#moving-toward-back-or-forward).
  The menu should open early. The pointer should be as far below the center
  as you moved down from the corner.
  On separate visits, continue straight on the same slope or reverse along
  a horizontal path. Neither movement should open the menu early.
- [x] Open the row menu. Check that the list's Intent title, tick rows and
  gold bars disappear and the radial menu follows the usual pointer and
  follower hiding rules. Go Back and check that the list hides the pointer
  again and restores the same window, selection and frame.

**Free in Ping Key Only**

- [x] Check that the pointer moves with the opening panel and starts in the
  middle. Release immediately and check that the highlighted item or fluid
  was marked. Repeat with a single row. The pointer should land on that row
  even if the center of the panel falls outside it.
- [x] Keep the pointer over a middle row. Turn the wheel and release while
  the pointer is still. The newly highlighted row should be marked. Repeat
  with every row visible. This time the wheel should leave the target alone.
  On another visit, turn the wheel and immediately move the pointer vertically
  before releasing Ping. Check that the highlight follows the pointer.
- [x] With content intent enabled, move sideways from an item to open its
  menu. Repeat with a fluid. On separate visits, release just outside the
  panel before the menu opens, above the rows, below them and over Back.
  Check that none of those releases creates a Ping. Back focus should also
  suppress manual wheel input.
- [x] Release over the scrollbar. Repeat over the same narrow strip when all
  rows fit. Neither release should create a Ping. When Forward is on the
  right, move from a row across the scrollbar and into that row's menu.
- [x] Point to a partly visible row. Repeat by scrolling until part of a row
  reaches the stationary pointer. In both cases the list should move just far
  enough to show the entire row in 200 ms. Release halfway through and check
  that the row was marked. On separate visits, move away or turn the wheel
  again to interrupt the motion. Opening the row menu should finish it.
- [x] Turn on reduced motion. A partly visible row should come fully into view
  immediately. Try scrolling slowly with a touchpad near the first and last
  visible rows. Compare the selection with a mouse wheel over the same distance.
- [x] Turn the wheel the same number of steps slowly and quickly. Compare
  Wheel Acceleration at Off, at the midpoint and at the highest setting.
  Reverse direction to make a small adjustment. Change Wheel Sensitivity and
  check the distance of one slow step.
- [x] Check [edge scrolling](../../architecture/picking/wheel.md#free-edge-scrolling)
  just beyond the rows and at the screen edge. Also try a quarter of the way
  to the edge and halfway there. Repeat above and below the list. Move sideways
  past the panel, hold the pointer still and turn the wheel. Check that the
  list keeps scrolling until you move back level with the rows or reach the
  end.
- [x] Change **Inventory Edge Scroll Rate** and compare the automatic scrolling
  speed at the same distance beyond the rows. It should change. With the
  pointer over the rows, one slow wheel step should move the list the same
  distance before and after the change.
- [x] Scroll to the end while Preview is scanning. Keep the pointer below
  the rows. When more rows arrive, check that scrolling resumes and that the
  scrollbar follows the list. Adding the first hidden row should leave the
  panel width alone if its contents fit.
- [x] Resize the window or change GUI scale with an entry selected. Check
  that it stays under the pointer where space permits. If the window clips
  the pointer, move it before the row comes back into view. Check that your
  movement takes precedence over automatic placement.
- [x] Open the menu for the last visible row. Shrink the window so one fewer
  row fits, then go Back. The pointer should return to the same entry. Leave
  it still and check that the list stays put.

### Wheel controls

Use a development client. None of these scenarios has been exercised yet.
The control rules live under [Wheel Controls](../../architecture/picking/wheel.md#opening-and-selection),
[radial clicks](../../architecture/picking/wheel.md#radial-clicks) and
[inventory buttons](../../architecture/picking/wheel.md#inventory-buttons).

**Settings and binding**

- [x] Under **Controls & Gestures** → **Spatial selector gestures**, check that
  **Wheel Controls** offers **Ping Key Only**, **Ping Key + Left Click** and
  **Left Click Only** in that order. Check its closed help and each choice's
  tooltip. **Ping Key Only** should hide **Allow Hover to Open Submenus** and
  **Use System Cursor**, and show Gesture Awareness. Under **Content & inventory
  selection**, Inventory Page Interaction should be visible.
- [x] **Default and saved values.** Use a test profile so you can reset its
  client settings without losing your own.
  1. Close the client. In the test profile's active `pingforit.json`, remove
     `spatialSelector.useSystemCursor` if present. Set
     `spatialSelector.virtualPointerSensitivity` to `0.63`, a value between
     slider stops.
  2. Start the client. Under **Controls & Gestures**, select **Left Click
     Only**. Check that **Use System Cursor** appears, defaults to off and has
     a tooltip.
  3. Turn it on. The toggle should stay visible and **Virtual Pointer
     Sensitivity** should disappear. Click **Back** to return to the overview,
     then **Done**. Check the file for `useSystemCursor` set to `true` and
     `virtualPointerSensitivity` still set to `0.63`.
  4. Restart and reopen **Controls & Gestures**. The toggle should still be
     on. Try each of the other two modes. The toggle should disappear. Check
     the slider caption for `0.63×` even though the handle sits at the nearest
     stop.
  5. Return to **Left Click Only**. Check that the toggle is on, then turn
     it off. The slider should return with the same value.
  6. Turn the toggle on again. Click **Back**, choose **Reset All** and
     confirm. After restarting, check for **Ping Key Only** and the default
     sensitivity. Select **Left Click Only** and check that the toggle is off.
- [x] Select **Ping Key + Left Click** with **Allow Hover to Open Submenus**
  on. The hover switch, Entry Dwell and Back-Hover Dwell should be visible.
  Gesture Awareness, **Return Ignores Gesture Awareness** and Inventory Page
  Interaction should be hidden. Turn the switch off. Both dwell sliders should
  disappear while Center Deadzone and Entry Stroke Length stay. Switch to
  **Ping Key Only** and back, click **Back** and **Done**, then reopen the
  category. The switch should be off and both dwell sliders hidden.
  Turn it on and check that both sliders return with their previous captions.
  In **Left Click Only**, the hover switch and both dwell sliders should
  also be hidden. With
  **Long-Press Compatibility Mode** off, Gesture Skips Long Press, Minimum
  Gesture Hold and the three Free scrolling sliders should stay visible and
  editable in both **Ping Key + Left Click** and **Left Click Only**.
- [x] Start in **Ping Key Only** with **Full Mapping**, Gesture Awareness on
  and **Return Ignores Gesture Awareness** on. Switch to **Ping Key + Left
  Click**. The Inventory Page Interaction control should disappear. Click
  **Back** and **Done**, then reopen the category. Switch to **Ping Key Only**.
  Inventory Page Interaction should show **Free** and both gesture switches
  should still be on. Repeat from **Full Mapping** with **Left Click Only**.
  Select **Ping Key + Left Click** again and check that **Allow Hover to Open
  Submenus** kept its stored value.
- [x] Open the vanilla **Controls** screen and find **Wheel Left Click**.
  Check that its default is left mouse and that it accepts a keyboard key and
  another mouse button. Reset the controls. **Wheel Left Click** should return
  to left mouse and **Ping Location** should keep its default.
- [x] Bind **Ping Location** (Ping) and **Wheel Left Click** to the same key.
  In **Ping Key + Left Click** and **Left Click Only**, open the wheel several
  times. Each actual opening should add exactly one red local chat line with
  the text in [binding conflict warning](../../UI/ping-feedback.md#wheel-binding-conflict).
  Bindings with the same main key should conflict even if a modifier differs.
  A different key should show no warning. Opening in **Ping Key Only** should
  show no warning. An unbound Ping cannot open the wheel, so test the unbound
  case with **Ping Location** bound and **Wheel Left Click** unbound: opening
  should show no warning. The warning should change neither binding.
- [x] Confirm attack and same-key preservation. With the wheel closed, left
  click and any other vanilla action on the same key should work normally in
  **Ping Key Only**, **Ping Key + Left Click** and **Left Click Only**. While a
  **Ping Key + Left Click** or **Left Click Only** wheel is open and owns
  input, a click on blank space, a disabled entry or a reserved entry should
  not attack or activate another action. After the wheel closes, a fresh
  press should work normally again.
- [x] Bind **Wheel Left Click** to a keyboard key. Hold it through key repeats
  and release it. Only the initial press should act, even if it closes the
  wheel.
- [x] Bind **Wheel Left Click** to Left Shift, then separately to F3. Hold
  each key after using it to cancel a **Left Click Only** wheel. Minecraft
  should ignore the held modifier or debug key until release. Check that
  fresh Shift and F3 combinations work afterward. With the default mouse
  binding, check that unclaimed modifiers still work during wheel input.
- [x] On macOS, bind physical left Control to **Wheel Left Click**. Open a
  **Left Click Only** wheel and cancel it in the center with that key. Keep
  left Control held and left click. The click should perform a normal Attack.
  While holding left Control, hold right Control too and click the left
  mouse button. It should act as a right click. Release both Control keys.
  With the wheel closed, hold only left Control again and click the left
  mouse button. It should also act as a right click.
- [x] Not yet tested on Forge 52.0.2: bind **Wheel Left Click** with a
  modifier, such as Shift with a key, restart the game, and check whether the
  modifier binding restores. Restoration of modifier bindings across a restart
  under native Forge 52.0.2 remains a known risk and is not verified.
- [ ] Use a test profile and reset its client settings. Under **Controls &
  Gestures** → **Spatial selector gestures**, check that **Allow Escape to
  Cancel the Wheel** sits just below **Wheel Controls**, is on by default and
  stays visible in all three modes. In **Left Click Only**, **Use System
  Cursor** should follow it directly. Turn off **Allow Escape to Cancel the
  Wheel**, click **Back** and **Done**, and restart. It should still be off.
  Turn it on, click **Back** and **Done**, and restart to confirm that it
  stays on.

**Three wheel modes, two circles and hover**

- [x] In **Ping Key Only**, tap Ping for the default action. Hold Ping to
  open the wheel, pause beyond the outer circle on a branch, then release
  over an action to confirm. Enable **Gesture Awareness** and turn off
  **Return Ignores Gesture Awareness**. Check [turns and retraces](../../architecture/picking/wheel.md#headless-spatial-menu-model).
  Repeat the [inventory checks](#inventory-page-interaction) in Free and Full Mapping.
- [x] In **Ping Key + Left Click**, hold Ping to open the wheel and release
  Ping over a choice. It should commit once. On a new visit, click actions,
  branches and Back. Clicks should navigate only and never confirm.
- [x] In **Left Click Only**, open the wheel and release Ping. The wheel
  should stay open with the same preview and input ownership, and releasing
  Ping should not commit or cancel. Check that a wheel left open after release
  continues edge scrolling in the inventory list.
- [x] With a new **Left Click Only** wheel, click a confirming choice. It
  should confirm once. Only **Left Click Only** confirms from a click. Both
  **Ping Key + Left Click** and **Left Click Only** navigate by click.
- [x] With a new **Left Click Only** wheel, click the deadzone. It should cancel
  without acting.
- [x] With a new **Left Click Only** wheel after releasing Ping, press Ping
  again. It should cancel instead of opening another wheel or recapturing. A
  release after that press should not commit.
- [x] Enable **Long-Press Compatibility Mode** and check **Ping Key Only**,
  **Ping Key + Left Click** and **Left Click Only**:
  1. Assign Ping to a keyboard key. Hold it through repeats, then release. Repeats
     from that single hold must not count as separate clicks or extend a
     virtual hold.
  2. Make separate press-and-release taps inside the compatibility slice. In
     **Ping Key Only**, a virtual hold keeps the wheel open and follows Ping
     release at expiry. In **Left Click Only**, taps at or inside the slice
     extend the virtual hold. The first Ping press after the slice expires
     cancels the open wheel without starting a capture, and a following fresh
     tap works normally. In **Ping Key + Left Click**, the focused leaf can
      confirm once when the virtual hold ends. For the exact boundary and the
      first input after expiry, use the [runtime fixture](interaction.md#native-client-interaction-runtime)
      with a controlled clock.
  3. In **Left Click Only**, a confirming click ends the virtual sequence
     before a physical release or deadline. Turning **Long-Press Compatibility
     Mode** off at that boundary should abort without confirming.
- [x] With **Long-Press Compatibility Mode** off, enable **Gesture Skips Long
  Press**. Set Minimum Gesture Hold below Wheel Hold Time. Hold Ping and move
  beyond Center Deadzone between those thresholds. The wheel should open early in **Ping Key
  Only**, **Ping Key + Left Click** and **Left Click Only**. See
  [optional physical-hold gesture](../../architecture/input/long-press.md#optional-physical-hold-gesture).
- [x] Check the two circles in **Ping Key + Left Click** and **Left Click
  Only**. On or inside the deadzone boundary, a click should do nothing in
  **Ping Key + Left Click** and cancel in **Left Click Only**. Outside the
  deadzone, clicking a pure branch should enter it even before the outer circle
  in both **Ping Key + Left Click** and **Left Click Only**. For a branch with
  a default action, a **Ping Key + Left Click** click should enter it. In
  **Left Click Only**, a click between the circles should confirm its action,
  while a click at or beyond the outer circle should enter. A pure action
  should confirm at any distance outside the deadzone only in **Left Click
  Only**. Blank, disabled and reserved targets should do nothing and leave the
  wheel open. A click should not advance dwell time or act on the next layer.
  Set **Entry Stroke Length** equal to **Center Deadzone** and check that the
  single circle has no inner confirmation ring.
- [x] Compare hover in each mode. **Ping Key Only** should retain hover.
  **Ping Key + Left Click** with **Allow Hover to Open Submenus** on should
  enter branches at or beyond the outer circle on dwell, return one level on
  Back-Hover Dwell, and show Back and Intent progress in the inventory. With
  that switch off, and always in **Left Click Only**, dwell should neither
  enter nor return. Check that no progress lines appear, including resting ends
  and the lines on Back, breadcrumbs, departing frames or inventory buttons. Enterable
  choices and the Intent button should keep their rear frame. Clicks should
  still navigate in both **Ping Key + Left Click** and **Left Click Only**,
  while only **Left Click Only** confirms from a click.
- [x] In **Ping Key + Left Click** and **Left Click Only**, open **Details**
  and enter the inventory list. Inventory Page Interaction should be **Free**
  and Back should sit outside the midpoint of the left panel edge. Check it on
  an empty list and when Details is on the right. Clicking a row should confirm
  only in **Left Click Only**. In **Ping Key + Left Click**, clicking a row
  should not mark it and releasing Ping should mark it. With **Enable Intent Selection
  for Content** on, point at a row with a menu. Intent should sit outside the
  right edge beside that row. Move straight from the row across the scrollbar
  to Intent and check that the same row remains its target. Click Back and
  Intent and check that each moves one level. A button, the gap beside a row,
  the header and the footer should not submit a row. In **Ping Key + Left
  Click**, releasing Ping over one of those places should close without a
  mark. In **Left Click Only**, clicking empty space should leave the list
  open.
- [x] In **Ping Key + Left Click** with **Allow Hover to Open Submenus** on,
  let Back and Intent complete their dwell on separate visits. Both should
  show progress and trigger. On fresh visits, scroll over each button before
  its dwell completes. In a list with more rows to show, the list should scroll, and
  the Intent candidate and button progress should clear. Point at a row and
  then at its Intent button to restore them. Repeat over a partly visible row,
  including automatic edge scrolling while over its Intent button, and after
  revoking a row's last allowed Ping Type. No stale row or hover should act.
- [x] Now turn **Allow Hover to Open Submenus** off in **Ping Key + Left
  Click**, and also check **Left Click Only**. No progress line or resting
  ends should be present. Resting on Back or Intent should not automatically
  enter or return. Clicks should still navigate, and only **Left Click Only**
  confirms from a click.
- [x] Repeat the binding reset, conflict warning and attack-preservation checks
  on Fabric, Forge and NeoForge. Open one **Ping Key + Left Click** and one
  **Left Click Only** wheel on each loader.

**Cancel with Escape**

- [x] With **Allow Escape to Cancel the Wheel** on, open the wheel in **Ping
  Key Only**, **Ping Key + Left Click** and **Left Click Only**. Press Escape
  alone at the root, in a nested menu such as **Details** and in an inventory
  list. The whole wheel should close at once and return to the game without
  opening the pause screen. On separate openings, focus **Danger** when it is
  available, **Unping** and a target-selection toggle. For **Unping**, aim at
  one of your own active markers before pressing Ping. Press Escape alone
  with each choice focused. Check that no ping, removal or setting change
  is submitted.
- [x] Hold Escape through its key repeats. The wheel should cancel once
  without opening the pause screen or submitting anything. Release Ping after
  a delay while Escape is still held. The delayed release should change
  nothing. Then release Escape and press Escape alone again. The pause screen
  should open normally. Close the pause screen. A new wheel should open only
  after holding Ping again.
- [x] With **Allow Escape to Cancel the Wheel** off, open the wheel and press
  Escape alone. The pause screen should open and the wheel should close
  without submitting anything.
- [x] Turn **Allow Escape to Cancel the Wheel** back on. With the default
  **Wheel Left Click** binding, compare F3 + Escape with the wheel closed and
  open. Both should produce the same vanilla result, even when that result
  hides the pause menu. The open wheel should abort normally as the screen
  changes. Escape should still close or return from the settings screen as
  usual. During a Ping hold before the wheel opens, Escape should open the
  pause screen, and releasing Ping afterward should submit nothing. Repeat
  these Escape cancellation checks on Fabric, Forge and NeoForge.

#### System cursor in Left Click Only

Select **Left Click Only** and turn on **Use System Cursor**. Unless a check
says otherwise, start in a world where moving the mouse turns the camera.
Repeat the settings and wheel checks on Fabric, Forge and NeoForge. Where
available, cover Windows, macOS with high DPI, and Linux on X11 and Wayland.

**Opening and closing**

- [x] Hold Ping. Until the wheel opens, the arrow stays hidden and moving the
  mouse turns the camera. When the [wheel takes control](../../architecture/picking/wheel.md#system-cursor),
  the arrow appears and moving it no longer turns the camera.
- [x] Where centering is supported, check for one attempt at opening. If it
  fails, check which option is under the actual arrow. Moving the mouse
  afterward should never snap the arrow back to the center.
- [x] On Wayland, the wheel skips centering. Before you move the mouse inside
  the window, no option has focus and clicking does nothing. Move the mouse
  to start pointing. Repeat this step after each window re-entry.
- [x] Close the wheel normally. Minecraft should grab the mouse again without
  a camera jump. Repeat with the mouse initially free. It should stay free.
- [ ] With **Allow Escape to Cancel the Wheel** on, open the wheel, release
  Ping and press Escape. The wheel should close and restore the mouse as a
  normal close does, including when the mouse was initially free.
- [x] On any platform, open the wheel while another component holds the
  cursor in an incompatible mode, such as hidden or captured. The wheel
  should leave the mode and grab untouched. Restore a compatible mode while
  the wheel is open. The wheel should still leave the cursor alone.
  Release Ping and press it again to cancel. Open a new wheel to check that
  it can take control.
- [x] Turn **Long-Press Compatibility Mode** off, turn **Gesture Skips Long
  Press** on, and set **Minimum Gesture Hold** below **Wheel Hold Time**. Hold
  Ping and move beyond **Center Deadzone** between the two thresholds. The
  wheel should open early. Check focus against the first usable cursor
  position. The wheel should not replay your earlier path or draw its trail.

**Pointer speed and appearance**

- [x] Make the virtual pointer easy to distinguish from the system cursor:
  1. In **Controls & Gestures**, turn **Use System Cursor** off. Move
     **Virtual Pointer Sensitivity** to one end of the slider.
  2. Click **Back**, then **Wheel Appearance**. Turn on **Show Gesture Trail**
     and set **Trail Opacity** above zero.
  3. Click **Back**, reopen **Controls & Gestures** and turn **Use System
     Cursor** on again. For the row menu checks, also turn on **Enable Intent
     Selection for Content**. Click **Back**, then **Done**.
  4. Open the wheel and release Ping. The arrow should move at desktop speed
     and stay visible in menus and lists. Check for a virtual crosshair or
     trail while navigating and during exit. Neither should appear.
- [x] Set **Center Deadzone** below **Entry Stroke Length**. Point at an
  enabled action or branch at or beyond the outer circle. Its title should
  grow and follow the arrow while sibling titles shrink. A connector should
  span any gap. **Back**, disabled choices and reserved entries should stay
  put. Click a branch to enter it. On separate visits, click an action to
  confirm it in a row menu and in **Precise**.

**Panning and resizing**

- [x] Turn **Reduce Selector Motion** off. Navigate through **Details**, the
  inventory list and **Back**. Move to each control, click it and stop
  moving the mouse. The arrow should stay put as the view moves beneath it.
  During a pan, check that highlighting and clicks match the displayed view.
- [x] In the list, move right from a row to **Intent**, click, then stop
  moving. The row menu should open without moving the arrow. Check the
  same on returning to the list.
- [x] Resize the window or toggle fullscreen with a menu or list open. After
  the redraw, check that the highlight and clicks align with the arrow.
  Repeat at different GUI scales and on a high-DPI display.
- [x] In a development client, change the window size, GUI dimensions or HUD
  projection. Send a click or list scroll before the next draw. The wheel
  should consume it without acting. Try again after the draw. Leave this
  check pending if you cannot control the timing.
- [x] On Wayland, move the arrow inside the window. Resize that window while
  the wheel keeps control. After the redraw, click without moving the arrow.
  The click should act at the displayed position.

**Window boundaries and focus**

- [x] Open a **Free** list with more rows than fit. Move below the rows to
  start edge scrolling, then leave the window without switching focus. The
  wheel should stay open and scrolling should stop. Re-enter below the rows.
  Scrolling should resume as soon as the window reports a reliable position.
- [x] Bind **Wheel Left Click** to a keyboard key. Open the wheel, then move
  the arrow through an enabled **Danger** sector and out of the window. Keep
  the game focused. Press and release the bound key. The wheel should stay
  open without sending a ping or triggering another action. Re-enter through
  the same sector and press again once pointing resumes. Check for a Danger
  ping, then restore the original binding.
- [x] In a development client, drag the arrow below the list and out of the
  window without a leave callback. Pointing and edge scrolling should stop.
  Move back inside below the list. Scrolling should resume without an enter
  event. Check that the first frame back adds no distance for the time away.
- [x] In a multiplayer world, lose window focus or open a Minecraft screen
  while a wheel is open. The wheel aborts without a ping or marker. The
  selector makes no extra grab or release. Minecraft may restore the mouse
  itself. Return to the game and repeat the opening check.
- [x] In a development client, let another mouse owner grab while a wheel is
  open. Pointing should stop. Check that the wheel leaves the new grab
  intact, including when it closes.

**Inventory changes**

- [x] Open a row's Ping Type menu and hold the arrow still. Remove the row or
  revoke its last allowed Ping Type while keeping the list accessible. The
  wheel should return to the list without moving the arrow or marking the
  removed row. Once the list appears, check the target under the arrow.
- [x] In a development client, after an automatic return, click and scroll
  before the redraw. Both are consumed without action and do not pass through
  to the returned page.
- [x] Use a target with a property that stays selectable in **Details** after
  you lose inventory access. Open the list and keep the arrow still while
  revoking access to the entire list. The wheel should return to **Details**
  without moving the arrow. After the redraw, click without moving. Nothing
  should be selected, even if the arrow is over the property. If the arrow
  is in the deadzone, that click should leave the wheel open. Move into the
  property's sector between the two circles and click to confirm it.
- [x] In a development client, keep the arrow on a selectable row A and click
  as Preview replaces it with row B before the redraw. If B is authorized, the
  click should mark B. Repeat with a replacement that does not allow the
  annotation. No ping should be sent.
- [x] On a new visit, move right from A to **Intent** and click as Preview
  refreshes. Only A's menu may open, and only if A remains visible with an
  allowed choice. The click must not open B's menu.

### Wheel Back progress and ice

- [x] Compare radial and inventory-list Back before and after the entry
  stroke. Check that Back stays in place and its two-ended line grows only
  after the stroke, then withdraws smoothly on moving back inside. List Back
  never freezes. See
  [Back-hover return state](../../architecture/picking/wheel.md#back-hover-return-state).
- [x] Turn into a child wheel. Within the protection window, first approach
  Back outside its centerline safe band but inside its sector. Watch the ice
  melt. In separate visits, move directly to another choice or wait for the
  thaw. Shards should fly from the last visible Back frame in both cases.
  Check that the new choice can be selected and released during the burst.
- [x] Repeat with different GUI Scales, a resized window and long localized
  titles. The ice should follow the painted title frame and remain visible
  beneath the label and border. With reduced motion, check for melting ice
  without moving shards.
- [x] Cancel, close the selector, or open a native Minecraft menu while ice
  or shards are visible. On the next hold or screen, check that no ice or
  shards remain and normal menu and pointer behavior returns.

### Rendering diagnostics and wheel interruption

- [x] With client logging set to `DEEP`, ping a multipart block, then switch
  between native-glow attempts and shape-only rendering where applicable.
  Compare the reported
  [outline outcomes](../../architecture/rendering/outline.md#outline-outcome-diagnostics)
  with the actual glow and edges. Keep the camera steady to check that stable
  decisions do not repeat every frame.
- [x] Open a container's inventory list with an unusable item or fluid icon.
  Check the affected row's text, quantity and selection. Restore the resource
  and check that the icon returns. Check for a corresponding change in the log
  and no wheel interruption notice.
- [x] In a development client, inject a recoverable layout exception while
  the wheel is active. Hold the key through a keyboard repeat, then release it.
  Check mouse control and the absence of an unintended ping. Remove the
  fault and open the wheel again. Repeat the fault after reconnecting and
  after restarting the game to check the
  [localized notice and its lifetime](../../UI/ping-feedback.md#wheel-interruption).
  Reconnecting should not repeat the notice. A new launch should allow it again.

### Local target loss

- [x] With another player, hold the wheel open on a block. Have that player
  replace it with a different block type. Wait until your client shows the
  replaced block before you release on a create choice. Releasing before your
  client sees the replacement can send the create and trigger a server
  rejection instead, and the same invalid-target line can appear from either
  path. Check the local chat overlay for the
  [invalid-target message](../../UI/ping-feedback.md#local-pre-commit-target-loss).
  Check that no marker appears.

### Presentation negotiation and policy

- [x] Connect a client and server through the loader's registered channels.
  Follow
  [negotiation](../../architecture/presentation/presentation_snapshot.md#route-and-negotiated-session)
  from `HELLO` through `OFFER` and `RESET`. Check when marker actions become
  available. Repeat with a mixed-version peer. Distinguish a connection that
  never negotiates the route from a compatible session that omits an adapter.
- [x] With two connected clients, read the
  [server policy rule view](../../architecture/presentation/presentation_snapshot.md#server-policy-rule-view).
  Have an authorized editor change a rule. Compare the saved policy, the
  editor's reply and the broadcast to the other client. Inspect focus,
  feedback and layout in the open editor. See
  [Server Policy input](#server-policy-input)
  for drafts and menu input during an incoming change.
- [x] Repeat the edit with a real persistence failure. Check that the editor
  gets failure feedback, the previous policy and revision remain in effect and
  the other client receives no update for the failed edit.

### World-backed preview and property creation

- [x] Open **Details** on a live target with the native selector. Compare the
  [preview](../../architecture/presentation/presentation_snapshot.md#target-content-preview)
  for received block state with a pending client prediction. Check that the
  prediction guard prevents the predicted state from supplying a local value.
- [x] Use the world's tag manager to compare targets with and without a tag
  that changes the allowed
  [property Ping Types](../../architecture/presentation/presentation_snapshot.md#property-ping).
  Release on a property and follow the request through server admission.
  Compare the preview with the value the server recaptures at creation.
- [x] With
  [Create](../../integrations/create.md#create-presentation-summary-adapter)
  or Sable installed, follow the provider from candidate preview to committed
  sampling. Check membership before a provider read and record packet order.
  For Sable, include the
  [live sampling and timing checks](#sable-sampling-and-refresh).

### Sable and Simulated in a live world

Install Sable on the client and server and load a sub-level. The
[headless fixtures](integrations.md#sable-integration-coverage) use synthetic
plots and stand-ins for provider access.

- [x] Check the installed API with actual chunks and poses.

#### Capture, names and tracking references

- [x] Ping a block inside a live plot. Check containment and distinguish the
  resident plot chunk from a parent-level chunk. Inspect the rendered external
  frame as the sub-level moves. Check that the server uses the logical pose
  for the validation anchor and the client uses the render pose for the
  [external presentation](../../integrations/sable.md#client-capture-and-presentation).
- [x] Compare the received name with the authoritative block state and, when
  present, its `Nameable` block entity. Check how an unavailable provider
  affects the external target and unrelated ordinary pings. See
  [Sable names and diagnostics](../../integrations/sable.md#names-permissions-and-diagnostics)
  and [target validation](../../architecture/authority/target_validation.md).
- [x] Observe the tracking-point reference count during validation and
  [materialization](../../integrations/sable.md#server-validation-and-materialization).
  Validation alone should not acquire a reference. Compare successful creates
  sharing a point with a failed create that must roll back its acquisition.
- [x] Follow release on removal, expiry, owner disconnect and server shutdown.
  Include cleanup when the audience becomes empty. Check that the tracking
  point retires only when the last reference is released.

#### Sable sampling and refresh

Use the production registry and provider with a real `ServerLevel`. Follow
[server sampling](../../integrations/sable.md#server-information-sampling)
and [refresh](../../integrations/sable.md#refresh-lifecycle) separately.
For each change, observe the following:

- [x] Relocate the tracking point, then rotate and translate the sub-level.
  Samples should follow the current local position. An available refresh can
  update the locator and anchor without replacing the marker or extending its
  lifetime.
- [x] Unload and reload the plot chunk or sub-level. Check that sampling does
  not force a load. A temporarily unavailable refresh should retain the
  marker. Check recovery while the marker and session are still active.
- [x] Change block state, then replace the block with a different registry ID.
  Compare a sample from the same block type with an invalid refresh. Check
  removal and winner selection when the target becomes invalid.
- [x] Check the marker and session lifetimes during these changes. Measure the
  cost of sampling loaded sub-levels. With a large live set of sub-levels,
  also measure wall-clock performance.

#### Sable content reads and Details

- [x] Exercise the additional content read source with a live multi-member
  capability. Check the reflected Companion containment and unique-ID lookups
  against the live sub-level identity. Vary which members are loaded and
  inspect the content-read diagnostics. Distinguish item member checks from
  the fluid provider's own checks on internal storage.
- [x] Open **Details** on the external target. Compare a received chunk with a
  missing chunk and a pending prediction. Follow an authorized field that
  cannot be observed locally through bounded server fallback. Check the
  request and response on the network and the result in the wheel.

#### Installed external presentations

Compare each installed integration in the live client:

- [x] **Create on a Sable plot:** Check the scoped
  [door](../../integrations/create.md#entityblock-doors) and
  [large water-wheel](../../integrations/create.md#large-water-wheel-master-proxy)
  resolutions against the actual members and owner. Also inspect a native
  Create contraption view.
- [x] **Simulated on NeoForge:** Target a
  [paired docking connector](../../integrations/simulated.md#paired-docking-connector)
  in the plot. Compare a valid owner with a missing or mismatched owner. A
  failed pair should not invent an owner.
- [x] **Sable or Aeronautics:** Check native containment with the installed
  APIs. Compare the logical and render poses for the
  [transformed frame](../../integrations/sable.md#transformed-entity-frames-and-frozen-block-proof).

### Multiplayer receipts and updates

Use a sender and a recipient in the same dimension with sound and chat enabled.

- [x] Compare the rendered marker, HUD, chat overlay and audible feedback with
  the [receipt lifecycle](../../architecture/rendering/names_chat.md#content-receipt-lifecycle).
- [x] Send a property ping whose selected content arrives after the marker.
  Listen for the initial sound. Check that chat waits for the complete
  selection and shows one message rather than a partial or ordinary line.
- [x] Select an item or fluid from Preview. Check for an immediate message with
  the creation quantity. Change the amount and wait for Tracking to update
  the HUD. The original message should neither change nor repeat.
- [x] On both clients, set **Maximum Target Info Lines** (`maxTargetInfoLines`)
  to at least `3`. Combine property and Tracking selections on one target
  using the [container checks](#shared-container-rows). On both clients,
  observe one marker icon and a separate information row for each marker.
  After a resource reload and after switching the locale, send a new ping and
  check its localized text on screen and its sound. Neither a reload nor a
  locale switch replays the earlier message.

### Entity tracking on a multiplayer client

Repeat on Fabric, Forge and NeoForge.

- [x] Have two players ping the same moving entity. Keep both markers active
  as the receiving client leaves and re-enters the entity's tracking range.
  Check that the HUD holds the last known position during the absence. When
  tracking resumes, the HUD should follow the entity and the outline should
  return on the same target.
- [x] Profile the client's
  [render lookup](../../architecture/rendering/outline.md#render-entity-uuid-lookup)
  in both intervals. Check that it never traverses the world's renderable
  entities. Exclude vanilla rendering and fresh lookups when creating or
  cancelling a ping.

### Settings

#### Player Info and Team Color

Open the
[Player Info and Team Color dropdowns](../../UI/settings-screen.md#dropdown-controls).
Repeat these checks in two locales.

- [x] Narrow the window and change GUI Scale. Check the arrows, stacked rows,
  upward opening, one-row menu, mouse wheel and scrollbar.
- [x] With the narrator on, move between choices by mouse and Up/Down. The
  selected value should stay marked while narration follows the highlight.
  Check that tooltips leave choices visible where space permits.
- [x] Rebind the player list key and check that Hold names the new key.
  Switch to Compact. The closed button should still explain what Player Info
  controls.
- [x] Click the caption or arrow to open the menu, then click a choice to
  confirm. Repeat using Enter, keypad Enter and Space. Hold a key across
  opening or confirmation and check for unintended edits.
- [x] Try Escape, Tab, Shift+Tab, clicking the original button and clicking
  Back through an open menu. Check that cancellation preserves the value and
  that focus moves in both directions.

#### Logging and server permission

On Linux and macOS, test both
[logging menus](../../UI/settings-screen.md#logging-profile-controls)
by mouse and keyboard. Start each run at `NORMAL` with permission to edit
server settings.

- [x] Check that the closed help and ordinary choices do not reveal the hidden
  entry. Press Alt/Option after opening. `DEBUG` should stay hidden.
- [x] Reopen with the modifier held. Check that each choice explains whether
  sensitive information is logged. Release the modifier and choose `DEBUG`.
  Check the monitor subgroup. The client change should take effect immediately
  while the server change stays in the draft.
- [x] Reopen without the modifier. The caption should still show `DEBUG`, the
  menu should omit it and help should keep the gesture hidden. Revoke edit
  permission during selection and check that the server row becomes read-only.
- [x] Start a new session with edit permission and `DEBUG` already active on
  the server. Open the server Debug page and revoke edit permission. Once the
  Preview and Tracking switches become read-only, restore permission and
  press a switch while it still appears disabled. Drag and release after it
  becomes editable. Verify that only a fresh click toggles it.

#### Server Policy input

- [x] Type distinct white and black list drafts, switch target types and
  return. Check that the drafts survive and switching views sends no request.
- [x] While a field toggle is editable, open the menu over it and have another
  editor update policy. Check that a click aimed at the disappearing menu
  cannot toggle the field.
- [x] Repeat the view switch as a read-only viewer.

### Marker target presentation

- [x] Open **Markers & Range** in English and one other bundled locale. Check
  the [row layout](../../UI/settings-screen.md#category-layout), hover and
  keyboard help, then narrow the window until the half-width controls need
  full rows.
- [x] Change one scale at a time. Set the target name to 2×, the icon to 1.5×,
  distance to 0.5×, extra text to 1× and the author label to 3×. Compare near
  and far targets with a diamond, an item on a backplate, health labels and
  tracked items or fluids. Switch between compact and full author display.
  Check the
  [scale assignments](../../config/client.md#sound-reach-and-local-presentation)
  and inspect row separation at opposite scale extremes. In both pointer
  modes, check that moving farther away shrinks the companion icon but not
  the arrow.
- [x] With the client closed, set `pingTargetTextScale` to `2.37`. Restart and
  check the caption and rendered size against the saved value. Click within
  the occupied stop, change a different setting and press Done. Confirm the
  file still holds `2.37`. Close the client, set the field to `2.375` and
  restart. Check that the handle projects to the higher stop. Move to another
  stop, return to the overview and press Done. Confirm the selected value
  persists on the next launch.
- [x] Close the client. Set `pingSize` to `137` and `pingIconScale` to `3`, and
  remove the other four marker scale keys. Restart and check that the icon
  control shows 3× and the other four show 1.37× after
  [migration](../../architecture/config/revisioning.md#same-version-shape-normalization).
- [x] With the client closed, set `pingExtraTextScale` to
  `4.1234567890123456789`. Restart at a width where the long caption puts
  **Extra Text Size** below **Distance Text Size**. Focus the extra text
  slider and scroll it to the top of the list. Press Right to select 5×. When
  the sliders share a row again, check that the focused slider remains visible
  and accepts the next arrow key.

### Marker names and extra information

Allow enough time for several pings to overlap. Have both players turn on
**Enable Intent Selection for Content** (`spatialSelector.contentIntentEnabled`)
and both marker color options.

- [x] Compare the results with
  [HUD row allocation and colors](../../architecture/rendering/hud_marker.md#target-information-rows-and-colors).

#### Properties on one target

- [x] In **Details**, ping two different state properties of the same block in
  succession. Check for one icon, name, distance and author, with the newer
  property closest to the name. Have a teammate mark the first property with
  a different allowed annotation. Check that it appears once, then have the
  teammate cancel it while the first selection is still active. Check the
  restored annotation and current value. Each ping should produce one chat
  receipt. Updates and cancellations should leave those messages intact.
- [x] Repeat on opposite halves of a double chest. Follow a property selection
  with a **Danger** ping. Check that the primary changes and the property
  keeps its source marker's color. **Details** uses the target type's default
  marker color even when the annotation has a different color.
- [x] Ping a plain block and a living entity. Check name coloring and the
  neutral health row. Select **Health** in **Details** and check that the same
  row gains emphasis once, the name keeps its original colors and the row
  occupies one slot. Turn each color option off in turn and repeat. Compare
  distance, author and chat colors separately.

#### Dropped-item name and count

- [x] Ping a dropped stack of 64 cobblestone blocks. Look for one centered
  label, `Cobblestone x 64` in English, with a white suffix. Vary **Target
  Text Size** and **Extra Text Size** so each part is taller in turn. Check
  the shared background, bottom alignment and spacing. Set **Maximum Target
  Info Lines** to `0` and repeat with a renamed single item. Check that its
  full name and ` x 1` remain visible. Restore the line limit.
- [x] Select **Item** in **Details** and have a teammate select **Item count**
  on the same drop. Check for two chat receipts and one HUD label without
  annotation prefixes. Have the teammate cancel. Only the count should lose
  its emphasis. For fresh pings, deny the count field on the server and check
  that the suffix disappears. Then allow the count and deny the item ID
  instead. Check that the suffix returns. Restore the original policy.
- [x] Color part of a translated item name with a resource pack. Mark
  **Item** with **Preserve Target Name Colors** enabled. Check that **Marker
  Content Color** switches the entire name between the source marker color
  and its original colors, even with **Marker Name Color** off. The count
  stays white. Repeat with only **Item count** marked: the name keeps its
  colors and the suffix switches between the source color and white. In a
  development client, supply contrasting marker colors for the two selections
  and verify that each part uses its own color.

#### Dropped-item on-screen layout

These checks cover the
[dropped-item HUD line](../../architecture/rendering/hud_marker.md#dropped-item-hud-line)
in a live client. Record the loader, GUI Scale, client configuration and
resource pack with each capture.

- [x] With **Item Icons** on and default resources, ping a nearby stack of
  dropped oak planks. Compare a reference build that draws the item at the
  projected point with the build that draws it beside the name. Keep the
  view, distance, GUI Scale and settings the same. Check whether the outline
  is easier to see with the item beside the name. The Ping may still overlap
  part of the outline. If no outline appears, record that separately and skip
  the comparison. Move behind a wall after pinging the drop and check that
  the HUD keeps the same layout.
- [x] Ping an on-screen dropped item with **Loot**, **Attention** and
  **Danger** in turn. With the default marker, check the marker-colored
  diamond and inverse outline at the projected point. Enable a resource pack
  that replaces `assets/pingforit/textures/ping.png` and check for that
  texture at the projected point instead. Only the name-line item
  should draw the model and optional plate. Compare near and far views and
  check that the item, plate, gap and text shrink together.
- [x] With **Item Icons** on, compare **Item Icon Background** on and off.
  With the plate on, its visible bottom should align with the text
  background bottom. With it off, the item still draws left of the name
  without a plate. Do not use the model's outermost pixels to check the
  placement box. Set **Marker Icon Size** high and both **Target Text
  Size** and **Extra Text Size** low, and show the full author label. Compare
  **Item Icons** on and off at the same scales, view and distance. The taller
  item extends upward while the text, distance and author stay in place.
  Restore the original scales and turn **Item Icons** back on.
- [x] With **Item Icons** on, have an authorized editor allow the viewer to
  receive the target name, item ID, icon and count. Give a stack a long custom
  name, drop it and ping it. Confirm the name, item icon and count are visible.
  The server freezes field access when it creates a marker. After each confirmed
  policy change below, ping a fresh, unmarked drop with the same name.
  1. Deny only the count. The item icon should stay beside the name and the
     suffix should disappear.
  2. Allow the count and deny only the item ID. The suffix should return and
     the item icon should disappear.
  3. Restore the policy that allowed all four fields. Set **Maximum Target
     Info Lines** to **Hidden** (`0`). Check that the name, count, item icon
     and ordinary Ping remain visible. Restore the previous line limit and the
     original server policy.
- [x] Turn **Item Icons** off and ping an on-screen dropped item. Check
  that the ordinary Ping stays at the point with centered name and count
  text only and no item, plate or reserved icon space. Turn them back on.
- [x] With a resource pack, test an oversized item model on an on-screen
  dropped item. Check the name-line placement, the ordinary Ping at the
  point and record any geometry past the icon placement box toward other
  rows. Separately, test a translucent item model over bright and dark
  terrain and check its blending.
- [x] Start with the whole dropped-item line visible and move its projected
  point slowly across each viewport edge and back, observing only the visible
  part. The right edge reveals the item left of the text. On screen, check
  the ordinary Ping with the item left of the name. Just outside, a
  still-visible ordinary marker uses the ordinary layout with the item at
  the projected point. CPU checks cover exact boundaries. Repeat in `Off`,
  `Crosshair` and `Screen Edge`, distinguishing `Off` from the two
  indicator modes. In those modes, separate the arrow and companion from
  the partially visible ordinary marker, and check pointer placement and
  clipping against the rules for the current icon and plate. In `Screen Edge`,
  a point within the viewport's margin keeps the on-screen layout without an
  arrow. Turn until the target is behind the camera. No ordinary marker should
  appear. `Off` shows no pointer. `Crosshair` and `Screen Edge` show the arrow
  and its companion.

#### Shared container rows

- [x] Start with an unmarked container. Mark a property and track an item or
  fluid. Have a teammate track a second resource in the same container. Check
  the property first, followed by separate quantities without gaps.
- [x] Have the teammate use **Unping** and confirm that only their row
  disappears.
- [x] Have the two viewers use different limits. Set yours to `0` and change
  the remaining resource's amount. While the rows are hidden, check that the
  name keeps its original colors. Restore the limit and check that the
  updated count returns without a new chat message.
- [x] In a development client, inject an `UNCERTAIN` tracking status and
  check that the row stays grey with content coloring on and off.

#### Name color and row limits

- [x] Use a resource pack that colors only part of a block's translated name.
  With name coloring on, toggle preservation of existing colors. Compare the
  whole name in both modes, then hide and restore the preservation control by
  toggling name coloring. Check that the previous choice returns.
- [x] In a development client, supply enough authorized annotations to fill
  the maximum number of rows. Reduce the limit one step at a time and check
  which rows remain closest to the name. Inspect spacing at different GUI
  scales, near the top of the screen and where two markers overlap.

### New Year Easter eggs

Use an isolated server with a controllable clock. Choose two players: an
editor who can change server settings and a viewer with read-only access.
Build the server and both clients from the revision under test. Two versions
can recognize the same script ID and still use different cues or timing.
Put the players in the same dimension and on the same nonempty channel so
both can see each other's pings.

Use a test client or proxy to inspect `CREATED`, `RESET` and the marker
baseline. For timing checks, match each marker ID to its server expiry and
each client's local display deadline in the debugger. The delayed delivery
check also needs a proxy that can hold a packet.

On both clients, enable **Show Easter Eggs** and set **Marker Display Duration**
to **Follow server**. Unless a check says otherwise, use a **Sync Duration** of
20 seconds and force an Easter egg on every accepted ping. To reveal the force
choice (`_DEBUG_FORCE_ALWAYS`), hold Alt (Option on macOS) while opening the
server's **Easter Eggs** menu. In English, select **3000% Easter Eggs... Are
you a developer too?**

After each server duration or frequency change, return to the overview, press
**Done** and reopen server settings to confirm the value in a fresh snapshot.

#### Controls

- [x] On both [Debug pages](../../UI/settings-screen.md#easter-egg-controls),
  check that Easter Eggs precedes Logging under every logging profile.
- [x] Enable narration and focus **Show Easter Eggs**. The tooltip and narration
  should explain what the toggle shows or hides on this client. Turn it off,
  return to the overview, press **Done** and restart the client. The toggle
  should stay off. Turn it back on.
- [x] With the server's **Easter Eggs** menu closed, the tooltip and narration
  should explain the setting. Open the menu. Both should follow the highlight.
  Help for the button and ordinary choices should give no hint of hidden choices.
- [x] Select **More Often** (`MORE_OFTEN`). Reopen the menu to find **Are You
  Serious?** (`REALLY`). Close it and reopen it while holding Alt. Both extra
  choices should be present.
  Releasing Alt should leave the list unchanged.
- [x] Apply the force choice. Have the read-only viewer reopen server settings.
  The viewer should see the selected value but be unable to open the menu.

#### Scripts and layout

- [x] With **Off** (`OFF`) applied, ping an unmarked target. A marker should appear
  without an Easter egg line. Restore the force choice and ping a different
  unmarked target. Its marker should have one line.
- [x] Preview a fresh container. No line should appear until you select an
  item or fluid from the list. The accepted selection should add one line.
- [x] Have the server reject a ping. Check that it adds no line.
- [x] Remove an existing marker. Check that removal adds no new line.
- [x] Use the [Sable refresh setup](#sable-sampling-and-refresh) to refresh an
  external marker. The refresh should add no line. Leave this check pending
  if no external provider is available.
- [x] Set the clients to different [languages](../../../README.md#languages).
  Send a fresh ping in each [New Year window](../../architecture/markers/easter-eggs.md#new-year)
  and repeat pings outside those windows until both
  [fallback](../../architecture/markers/easter-eggs.md#fallback) scripts have
  appeared. Check that both `CREATED` frames carry the same script ID. Match
  the cue changes by elapsed time since each client first accepted the marker.
  During each hold, check that both texts convey the same message.
  The two translations may finish typing at different times.
- [x] With Ping sounds enabled, check `RICKROLL`. The same English phrase
  should fade in on both clients. Four seconds into playback, each should
  start typing its `doing_my_job` response in its own language. Listen for
  the usual receipt sound. Neither cue should add any audio.
- [x] Ping different targets just before and after midnight at the start of January 1.
  Five seconds into each script, one static, flat firework rocket texture
  should appear on each side of the final greeting. While the celebration text
  shimmers, both rockets should stay still.
- [x] For each New Year script and both fallback scripts, ping a target showing
  both a property row and a tracking row. One line should appear above them.
  Both rows should stay visible with their text and colors unchanged while the
  cue text animates.
- [x] Compare each cue with its [visual preset](../../architecture/markers/easter-eggs.md#visual-presets).
  Watch the center of the text during `POP`. During `SHIMMER`, check that the
  highlight starts at the first character when the fade-in finishes, sweeps
  left to right quickly, and has a longer fading tail on the left of its peak
  than its leading edge. Check that neither effect moves the background
  or the neighboring rows. Repeat with a resource pack that colors part of a
  `SHIMMER` cue. Those characters should keep their color.
- [x] Compare `early` in Simplified Chinese and English. Both ellipses should
  type as three slower dots. In `out_of_ideas`, compare these dots with the
  ordinary final period in English. Watch the hollow cursor blink at the end of
  the complete sentence. Check that the first character and background stay
  fixed and that all characters delete at the same speed, including the dots.
- [x] Time the complete Spanish `out_of_ideas` sentence between the last
  character appearing and the first deletion. It should remain complete for
  at least half the cue. Repeat with a resource pack that includes a letter
  followed by a combining accent (for example, `e` followed by U+0301) and a
  single `…`. Check that the letter and accent appear and disappear together
  and that the ellipsis types as three dots. Restore the original resources.
- [x] Prepare [enough rows](#name-color-and-row-limits) to fill the highest
  **Maximum Target Info Lines** setting. Set the limit to **Hidden** (`0`) and
  ping the target. Only the Easter egg line should appear above the name.
  While that script is active, raise the limit to its highest value. The line
  should stay visible above the full set of ordinary rows.

#### Lifetime

At each **Sync Duration**, ping separate unmarked targets using the force
choice and **Off**. Subtract the arrival tick from the expiry tick in each
`CREATED` snapshot.

- [x] At 20 seconds, the two spans should match.
- [x] At 1 second, a forced hit with `RICKROLL` should span 160 ticks, and
  a forced hit with any other script should span 200 ticks. The marker
  created with **Off** should span 20 ticks. Outside the seasonal windows,
  repeat until both fallback scripts have appeared.

Restore **Sync Duration** to 20 seconds and apply the force choice.

- [x] Send a new ping. The line should end while the marker remains visible,
  leaving no residual background. It should end at eight seconds for
  `RICKROLL` and at ten seconds for the other scripts. Repeat outside the
  seasonal windows to cover `RICKROLL`. Send another ping and have its owner
  cancel it during the first hold. The line should disappear immediately
  without starting an exit animation.
- [x] With both clients following the server, create a marker and note its
  display deadline. While it is active, set **Marker Display Duration** on one
  client to more than 0 and less than 8 seconds.
  Ping another target. Only that client's new marker and line should disappear
  early. The older marker should keep its deadline. Restore **Follow server**.

#### Playback on two clients

- [x] Enable **Marker Name Color** and ping an unmarked block without selecting
  content. During the first cue, turn **Show Easter Eggs** off on one client.
  Only that client's line should disappear. The marker's name color and
  display deadline should stay unchanged. The other client's line should keep
  advancing. Four seconds after the client with the hidden line first accepts
  the marker, turn **Show Easter Eggs** back on there while the marker is
  still display-eligible. The second cue should be active without replaying
  the first. For `RICKROLL`, the second cue starts at this instant. Its
  background can appear just before the first character. Repeat with
  `RICKROLL`, this time revealing the line partway through typing
  `doing_my_job` and before its script ends at eight seconds. The text should
  already contain part of the sentence.
- [x] Before a fresh ping, set the proxy to delay the first `CREATED` for one
  recipient by 4 seconds. Record when each client first accepts the marker.
  When delayed playback starts, compare the other client's cue with its own
  elapsed time. For `RICKROLL`, check for `rickroll` before 4000 ms,
  `doing_my_job` from 4000 ms until just before 8000 ms, and no line from
  8000 ms onward on an otherwise unmarked target. A shorter server lifetime
  can cut off delayed playback because the server
  counts from the ping's arrival. After the script finishes on both clients
  but while the marker is still visible, reload resources on both clients.
  Neither should replay the script. Disable the delay.
- [x] Have the viewer ping a target. During the second cue, have the editor
  ping the same target. Only the editor's first cue should appear. Have the
  editor cancel their ping before the viewer's script ends. The editor's cue
  should disappear immediately. The viewer's animation should resume at the
  point it would have reached without the interruption.
- [x] Outside the seasonal windows, have one client ping a fresh target.
  Within one second, have the other client ping the same target. Repeat on
  fresh targets until the first ping selects `UNDEFINED` and the second
  selects `RICKROLL`. Eight seconds after `RICKROLL` starts, check that the
  line returns to `UNDEFINED` at its current progress. When that script ends,
  both the line and its background should disappear.
- [x] Check a newer ping without a script on the same target:
  1. With the force choice active, have the editor select **Off** and return
     to the overview without pressing **Done**.
  2. Have the viewer ping an unmarked target and signal when the line appears.
  3. Have the editor press **Done**, confirm **Off** in a fresh snapshot and
     close settings. Before the first script ends, the editor pings the same
     target. The new `CREATED` should carry `NONE`.
  4. Check that the first line keeps advancing without a second line and that
     the first marker keeps its original expiry. Restore the force choice.

For each check below, start a fresh script. When the HUD resumes drawing,
check the cue and animation against the elapsed time since first acceptance.
If playback has ended, the line and background should stay hidden.

- [x] Switch languages during the second cue. If a cue is still active when
  drawing resumes, check its text in the new language.
- [x] Reload resources during the second cue.
- [x] Have the editor open [Server Policy](../../UI/settings-screen.md#server-presentation-category)
  before the viewer pings a target. When the viewer sees the second cue, have
  the editor change a rule. Confirm that the server applies it and sends a
  same-epoch `RESET` followed by the baseline for that marker.

### Direction indicator

Start with the default client configuration. Use **Markers & Range** to change
modes and sizes.

- [x] In a live client, compare targets on screen, just outside the viewport in
  front of the camera and behind the camera.

#### Modes, bearings and help

- [x] Set **Off-Screen Target Pointer Position** to `Off`, `Crosshair`, and
  `Screen Edge` with both mouse and keyboard focus. Check that the controls
  below the position row expose no slider for `Off`, the radius for
  `Crosshair`, and the four margins for `Screen Edge`. Switch back to the
  mode that shows a slider and check its previous value.
- [x] In normal survival with the vanilla single-row hearts and armor bar
  visible, keep `Screen Edge` selected with the default bottom margin and ping
  a target below the viewport edge. Check that the bottom pointer sits above
  the armor row at the current GUI Scale, then change GUI Scale both up and
  down and check it stays there. Reduce Bottom Margin toward its minimum and
  confirm the vanilla HUD can obscure the pointer. The hotbar should stay in
  front.
- [x] Set four distinct margin values. Ping each target while facing it, then
  turn until it is on screen or outside the viewport in front of the camera,
  and finally until it is behind the camera. Ping again if a marker expires.
  No mode should draw a pointer for an on-screen front target. For a front
  target outside the viewport or a target behind the camera:
  - [x] `Off`: No pointer, even behind the camera.
  - [x] `Crosshair`: The arrow lies on the target's bearing at the configured
    GUI radius if the complete pointer fits. Near an edge it retracts along
    that bearing.
  - [x] `Screen Edge`: The pointer sits inside the margins on the matching
    edge. Asymmetric margins preserve both front and behind bearings.
- [x] In English and one other bundled locale, hover and keyboard-focus the
  position, radius and margin controls. Check that keyboard focus is visible.
  The closed position button should describe its purpose across mode changes.
  Highlight each mode and check that its tooltip and narration explain where
  the pointer appears or that it is hidden. Check both directions' effects in
  each slider's help.

#### Margins and saved radius

- [x] Set left and top to maximum and right and bottom to minimum. Close
  settings with Done and note the four saved values in the client
  configuration file. With GUI Scale fixed, shrink only the width until 40%
  of the GUI width falls between the two horizontal settings. The left pointer
  should sit at 40% of the width. The right should keep its configured inset.
  Restore the width, then repeat vertically with the top and bottom pointers.
  While a cap is active, check that the four values in the file have not
  changed. Restoring the window should restore the original positions.
- [x] Change GUI Scale and confirm the crosshair radius keeps its configured
  GUI-pixel distance whenever the viewport has room, and is not clamped by
  the Screen Edge margins. If the viewport is too small, confirm the pointer
  retracts without changing the saved radius or the slider caption. Edit the
  radius in `Crosshair`, switch to `Screen Edge` to hide it, switch back to
  `Crosshair` and confirm the edit is shown again. Switch away and finish
  with Done. Reopen and confirm the hidden edit persisted.

If the window cannot reach a cap on a given axis, only the CPU fixture covers
that axis.

#### Icon placement, retraction and clipping

- [x] At an ordinary GUI Scale, select `Crosshair`, set its radius to 50 GUI
  pixels and Marker Icon Size to 1.5×, then return to the overview and press
  Done. Stand between two targets about one block to your left and right. Turn
  to ping each in turn, then face midway between them so both are off screen.
  Each icon should sit between the crosshair and its own arrow. Repeat with a
  20-pixel radius at 3×, then at 4×, closing settings and renewing the pings
  for each observation. At the 20-pixel radius in an ordinary-sized window,
  the complete groups still have room, so both arrows should stay on that
  radius while the larger icons move beyond their arrow tips.
- [x] Set the radius to 500, return to the overview, press Done, and note the
  saved value in the file. Turn to ping a target to the right and another
  above, then face forward so both are off screen. In a wide, short window the
  upper pointer should retract farther than the right one. Check each bearing
  and the 20-GUI-pixel margin for both arrow and icon. The icon may change
  sides of the arrow if it cannot fit inside at the reduced radius. Enlarge
  the window or reduce GUI Scale until the groups fit at the requested radius.
  Renew the pings and check their positions and the unchanged file value.
- [x] With a nearby marker and Marker Icon Size at its maximum, make the
  viewport small enough that the whole group cannot fit. Check that excess is
  clipped without reducing the drawing scale. At that window size, check an
  ordinary marker near the visible edge and a `Screen Edge` pointer with a
  margin smaller than 20. Neither should acquire the crosshair clip.

If no icon moves outside its arrow, the fallback remains unverified. If the
window cannot reach the impossible-fit condition, clipping remains unexercised.

#### Radius between slider stops

1. [x] Switch back to `Crosshair`, return to the overview and press Done to
   save the mode. Exit the client, set `directionIndicatorRadius` to 31 in
   `pingforit.json`, and restart.
2. [x] In a window with room, check the 31-pixel radius and caption, with the
   handle at 30. Click or drag within that stop, close through Done and confirm
   the file still contains 31.
3. [x] Reopen. One right arrow should select 35, then one left arrow should
   select 30. Check the 20 and 500 endpoints and uneven increments, such as 23
   to 25 and 400 to 450. On reset, 100 should occupy the center stop.

#### Icon colors, backgrounds and shader reload

- [x] Enable **Item Icons** and **Item Icon Background**. With no custom
  marker texture active, ping a block and a dropped diamond sword. Check on
  screen and in both pointer modes, over bright and dark terrain. The sword
  should keep its native colors over a translucent plate tinted by the Ping
  Type. Change the Ping Type and check the plate color. The default diamond
  and every arrow should keep their Ping Type fill and RGB-inverse outline.
- [x] Repeat the diamond, sword and arrow checks at GUI scales 1, 2 and 3.
  Use the
  [impossible-fit setup](#icon-placement-retraction-and-clipping) to exercise
  actual clipping of the pointer's icon and plate. Separately, check that an
  ordinary on-screen near diamond marker overlapping a far item marker stays
  in front.
- [x] With an off-screen pointer visible, reload a test resource pack
  containing invalid JSON in
  `assets/pingforit/shaders/core/pingforit_direction_arrow.json`. Check that
  Minecraft reports the failed reload and recovers without a HUD crash. After
  recovery, ping again and check that the arrow draws. Repeat in both
  `Screen Edge` and `Crosshair` modes.
- [x] Turn **Item Icon Background** off. Check that the sword appears without a
  plate on screen, by the crosshair and at the screen edge.
- [x] Turn **Item Icons** off. The background control should disappear and the
  fallback icon should have no plate. Save with Done, reopen settings and
  re-enable **Item Icons**. Check that the background preference is still
  off. Repeat the fallback check with a replacement marker texture.

Visual checks cover placement, scale, clipping, body and outline colors and
backplates. Saved values need a file or relaunch check. Visual inspection
cannot establish how many batches or flushes the renderer used.

### Stock-GUI GPU probe

Use stock game assets, real GUI shaders and the production path for submitting
quads in a hidden OpenGL context.

- [x] Queue GUI draws around the test quad and call `GuiGraphics.flush`. Check
  opacity, tint and draw order in the framebuffer, including draws that
  follow the quad.
- [x] Compare the caller's graphics state before and after drawing. Inject a
  failure and check recovery. Verify that subsequent stock draws use their
  default uniforms.

This checks stock GUI drawing without launching Minecraft or a loader.

### Pointer renderer and nested scissor

1. [x] In a hidden OpenGL window, set a parent scissor and note whether depth
   testing is enabled and which depth function is active.
2. [x] Draw a pointer quad across the boundary of a nested scissor. Read the two
   pixels on opposite sides of the boundary. The last pixel inside should be
   colored and the first outside should keep its background color.
3. [x] Check that the parent scissor, depth-test enable state and depth function
   are restored on normal exit. Inject a submission failure and repeat the
   restoration checks.

This probe neither draws the in-game HUD nor measures frame time.

### Native item depth

Use Minecraft's `GuiGraphics` and `ItemRenderer` in a hidden OpenGL window.

- [x] Overlap a far marker carrying a vanilla paper item with a near diamond
  marker. Try the ordinary and `CROSSHAIR` paths for the near diamond. It
  should fill the overlap, with the far paper visible outside it.
- [x] Draw a vanilla 3D stone item and compare it with a native reference.
  Every foreground pixel should match in both color and depth.
- [x] As a negative control, apply an extra -150 Z translation. The depth of
  every foreground pixel should change.

This compares native item draws without the in-game HUD, loader hooks or
world projection.

### Marker HUD submission and overlap

- [x] In a hidden OpenGL window, record draw calls and GUI flushes separately.
  Keep GUI Scale fixed. Compare an empty overlay, one marker and increasing
  numbers of separated markers. Count nonempty draws even if the GPU clips all
  of their pixels.
- [x] Include front-facing targets inside and outside the viewport and targets
  behind the camera. Compare the two pointer modes, repeated and alternating
  tints, and a native item between flat icons.
- [x] Compare color and depth against the same forms drawn in painter order.
  Include a near translucent label background crossing a far glyph or diamond,
  two overlapping replacement icons with low-alpha texels and a portrait with
  a translucent hat.
- [x] Check that the crosshair clip ends before ordinary labels and that later
  Tracking annotations and the selector retain their own draw order.

### Marker outline GPU scenario

Use Minecraft's `GuiGraphics` and `ItemRenderer` in a hidden OpenGL window.

- [x] Compare direct and batched drawing at GUI scales 1, 2 and 3. Exercise
  clipping, depth and draw order with the backplate both on and off.
- [x] **Stock sword, enchanted sword and stone:** Compare each item with
  vanilla over the same background. Include the native enchantment glint.
- [x] **Locally authored paper item baked by vanilla:** Use partial alpha, an
  interior hole and a disconnected piece outside the slot. Over nonuniform
  backgrounds, the hole should show the backing color without changing its
  depth.
- [x] **Far diamond and near translucent plate in one pass:** Check that the
  diamond shows through the plate.
- [x] **[Two passes](../../architecture/rendering/hud_batching.md#boundaries):**
  The farther ordinary diamond should paint over the exposed part of the nearer
  crosshair plate.
- [x] **3D item extending behind its center plane:** Check that the plate does
  not cut off the rear of the model.
- [x] With depth testing and depth writes disabled and depth function
  `GL_GREATER`, check the enchanted sword's glint. Both paths should restore
  all three settings with either plate choice.
- [x] Compare warmed item-heavy scenes with each plate setting. Record draw
  submissions and elapsed time separately from framebuffer readback. At
  3840x2160, GUI Scale 4 and `pingIconScale` 1.5, draw the same item at GUI X
  120 and 480 (left side and center). Keep the distance fixed. The plate should
  have the same dimensions and alignment at both positions.
- [x] For arrows, check the body, inverse outline and unchanged layout.
  Substitute a low-alpha arrow through the resource manager, then use the stock
  arrow at 800x600 and GUI Scale 1 for these comparisons:
  - [x] `SCREEN_EDGE`: Aim due right at `pingIconScale` 0.5. Check for one body
    pixel and inverse neighbors in all four cardinal directions.
  - [x] `CROSSHAIR`: Set a radius of 100 GUI pixels. Vary `pingIconScale`
    across 0.4, 0.5, 0.6 and 1.5. Include 0.5 at 185° and 0.85 at 27°,
    measured clockwise from right. Vary the subpixel position phase.

Except for the due-right `SCREEN_EDGE` baseline, a very small arrow may lack
rim pixels only beyond its original drawing bounds.

This developer GPU scenario is not a permanent repository test and does not
launch a loader or the game. It does not cover real client resource-pack
discovery, loader UI or arbitrary custom renderers.

### Offscreen selector frames

Run the production selector painter and renderer in a hidden GLFW framebuffer
with the Minecraft 1.21.1 font and GUI shader.

- [x] Capture steady frames and transitions. Compare pixels separately from
  native draw counts.

#### Branch titles and focus

- [x] Keep labels and layout fixed. Vary the number of expandable entries
  between zero, one and four. At 35% target opacity, compare exposed rear
  edges and the translucent front with an undecorated control. Include
  titles exactly on the axes and an off-center submenu. The rear frame
  should point away from the owning wheel's origin.
- [x] Sample both ends of the progress line during dwell and withdrawal.
  In each host mode, managed and unmanaged, compare the counts of nonempty
  `RenderType.draw` and `glDrawElements` calls across the three inputs.
- [x] Drive the controller with synthetic movement and time. Check the sector
  hint below the entry stroke, the follower, connector and crosshair at the
  stroke, and the return to rest. Run steps 1 and 2 below for Intent. If
  Danger is enabled, repeat them for Danger too.
  1. [x] Start with the title at rest. Move the pointer off the sector
     centerline, cross the stroke and stop. Check that one complete visible
     title follows a straight path with no second readable copy at the
     original slot. Move back inside the stroke and check that the title
     returns smoothly from its current position.
  2. [x] In another run, move the pointer as the title starts following it and
     keep moving after the transition ends. Check that the title changes
     course from its displayed position and then stays on the current
     pointer ray. Repeat with rapid movement across the stroke and back.
  3. [x] Open Intent and return. Check that its title appears only once
     throughout the transition, including as a breadcrumb, and retains its
     rear frame.
  4. [x] Include an entry that first appears already following and check that
     its transition stays on the current ray. Check that an entry removed
     from the menu still exits.
  5. [x] Repeat the key transitions with reduced motion enabled. Check that they
     snap without duplicate titles or selection changes.
- [x] Focus Back below the stroke and again at or beyond it. Check the
  crosshair and both ends of the lower-edge progress line in each range. Back
  should have no rear frame.

#### Guide geometry and contrast

- [x] Use deadzone/entry-stroke radii of 20/64, 40/64 and 40/40 GUI pixels.
  Compare each ring with its radius. Equal radii should produce one ring.
  In nested menus, only the active layer should have an entry ring. Each
  ancestor should retain only its deadzone ring.
- [x] Compare a missing high-contrast preference key, explicit Off and On.
  Check root and nested guides against dark-cave, snow and stone backgrounds.
  Include 20% and 150% wheel opacity, 150% target opacity and a 400% font
  setting.
- [x] Contrast changes should be confined to visible center guides. Check that
  menu links and the follower connector keep their own colors. Guide junctions
  should not brighten twice during opening or closing.

#### Radial and inventory navigation

- [x] Descend two radial levels and return one level. Check when the parent's
  Back and dividers disappear and return. Its breadcrumb, deadzone ring and
  links should stay visible while it is an ancestor.
- [x] Open an item submenu from the list, return, then repeat for a fluid.
  Check the handoff between the list's exterior Back and the resource menu's
  Back. The list panel and selected row should remain visible.
- [x] Set target opacity to 20% for all samples. In each inventory mode,
  capture a full row, then the same row with 40% visible at the top and again
  at the bottom. Compare corresponding glyph pixels in the visible portions.
  Check for stray pixels in the header and footer. Repeat with an odd row
  height and a larger item model. Check the next full row for changes in
  color or clipping.
