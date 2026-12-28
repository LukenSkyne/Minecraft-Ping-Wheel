# Ping For It Changelog

**Next release: `0.5.2-pfi-beta1`**

Changes since `0.5.1-pfi-beta2` (`128ff2ae`)

## Marker text and target info

- The HUD now shows details from several pings on the same target under one
  marker. If you track apples in a chest and a teammate tracks iron ingots in
  the same chest, you can see both counts together.
- **Maximum Target Info Lines** sets a shared limit of 0–10 extra lines per
  target (default: 3). Health and other properties come first, followed by
  tracked items and fluids.
    - Set it to **Hidden** to hide the lines.
- Three new color options in **Markers & Range** (on by default):
  - **Marker Name Color** tints the target name with the ping color when no
    specific details are marked.
  - **Preserve Target Name Colors** prevents **Marker Name Color** from tinting
    a name if any part already has a color.
  - **Marker Content Color** tints highlighted properties and tracking lines
    with the color of the ping that marked them. If several pings highlight
    the same property, the latest one wins. (Grey tracking lines stay grey)
- Dropped items now show the count beside the name, as in `Cobblestone x 64`,
  without using an extra line. In **Details**, you can highlight **Item** and
  **Item count** separately.

## Off-screen target pointers

- **Off-Screen Target Pointer Position** replaces the old on/off switch.
  - **Crosshair** lets you set the arrow radius to 20–500 GUI pixels
    (default: 100). Arrows move inward near the screen edge as needed.
  - **Screen Edge** (default) keeps the arrows along the edges of the screen.
    You can now adjust all four margins separately.
  - **Off** hides the arrows.
- If you had arrows enabled, they stay on with **Screen Edge**. If you had them
  disabled, they stay off.
- Fixed arrows pointing the wrong way for targets exactly to the side of the
  camera.

## Marker icons and label sizes

- Default marker diamonds and direction arrows now have outlines in the inverse
  of their ping color.
- When a dropped item is on screen, its icon now appears to the left of its
  name. The usual ping icon marks the item's location to reduce overlap with
  its outline.
- **Item Icon Background** gives item icons a translucent, slot-shaped
  background tinted with the ping color. It's on by default.
- Fixed flat item icons appearing in front of nearer markers where they overlap.

You can now enlarge icons and arrows without enlarging the text. **Ping Size**
has been split into five sliders, each ranging from 0.1× to 20×.

| Setting | What it resizes | Default |
| --- | --- | --- |
| Marker Icon Size | On-screen and off-screen icons, item backgrounds and direction arrows | 1.5× |
| Target Text Size | Target names | 2× |
| Distance Text Size | Distance text, plus the author's portrait in Compact mode | 1× |
| Extra Text Size | Dropped item counts, target properties and inventory tracking lines | 1× |
| Author Label Size | Separate author names and portraits | 1× |

On upgrade, each slider you haven't set separately inherits the old
**Ping Size** value. For example, 125% becomes 1.25×.

## Navigating the ping wheel

Hold Ping to open the wheel. Under **Controls & Gestures**, the new
**Wheel Controls** setting lets you choose how to navigate and confirm.

| Mode | Open a submenu or go back | Confirm a choice |
| --- | --- | --- |
| **Ping Key Only** (default) | Hover or use optional gestures | Release Ping |
| **Ping Key + Left Click** | Click, or hover if enabled | Release Ping |
| **Left Click Only** | Click | Click, even while holding Ping |

- In **Ping Key + Left Click**, **Allow Hover to Open Submenus** is on by
  default. Turn it off to require a click to enter a submenu or go **Back**.
- In **Left Click Only**, releasing Ping keeps the wheel open on the current
  menu or list. To cancel, click the center of a radial menu or press Ping
  again after the hold ends.
- Some wheel options offer both an action and a submenu. In **Left Click Only**,
  click between the rings to use the action. Click at or beyond the outer ring
  to open the submenu. If the rings coincide, there's no space between them
  for the action. Click past the shared ring to open the submenu. Clicking
  the ring itself cancels the wheel.

**Wheel Left Click** defaults to the left mouse button. You can rebind it to
a key or another mouse button in Minecraft's **Controls**. In either click
mode, a wheel click won't also trigger an attack. If **Ping** and
**Wheel Left Click** share a key or button, a red chat warning appears each
time you open the wheel in a click mode.

### Using the system cursor

**Left Click Only** has a new option: **Use System Cursor** (off by default).
Turn it on to replace the virtual crosshair and trail with your usual mouse
pointer. It moves at system speed and stays put as menus and lists move
beneath it. The **Virtual Pointer Sensitivity** slider is hidden, but the
game remembers your setting.

When the wheel takes control of the pointer:

- On systems that allow centering, the wheel tries once as it opens. If that
  fails, the wheel uses the pointer's actual position.
- On Wayland, the wheel skips centering. Move the pointer inside the game
  window to start pointing at options.

If the cursor is in an incompatible mode when the wheel opens, the wheel
won't take control of it, even if the mode changes before you close the wheel.

### Hover and gestures

- When hover is available, pause at or beyond the outer ring to open a submenu
  or go **Back**. If **Center Deadzone** and **Entry Stroke Length** are equal,
  move just past the shared ring.
- **Entry Dwell** now defaults to 450 ms. In **Ping Key Only**, turn on
  **Gesture Awareness** to skip the wait with a sharp turn. This setting is
  off by default.
- Turns and retraces work only in **Ping Key Only**. With
  **Long-Press Compatibility Mode** off, **Gesture Skips Long Press** can
  open the wheel early in all three modes.
- **Virtual Pointer Sensitivity** lets you adjust how fast the pointer moves
  on the wheel and in inventory lists without changing camera sensitivity.

### Going back

- When hover is available, **Back-Hover Dwell** sets the delay for returning
  with **Back**. It follows **Entry Dwell** by default, but you can set a
  separate delay with gestures on or off.
- With **Gesture Awareness** on, you can also retrace your path or make a
  sharp turn on **Back**. In an item or fluid submenu, retrace toward the
  selected row to return to the list.
- Turn on **Return Ignores Gesture Awareness** to use gestures for entering
  submenus while keeping **Back** hover-only. This option appears when
  **Gesture Awareness** is on and keeps your previous choice from
  **Require Sustained Hover to Return**.
- A single hover or gesture takes you back one level. Move off **Back** before
  using it again.
- In **Ping Key Only**, **Back** can freeze if you graze the side of its
  sector within half a second of turning from one wheel into another.
  While covered in ice, it ignores hovers and gestures. Move off **Back** to
  thaw it immediately, or wait just over five seconds and start a fresh hover
  or gesture.

## Selecting items and fluids

Open **Details → Inventory** to select an item or fluid. In **Ping Key Only**
or **Ping Key + Left Click**, release Ping to confirm the selected row. In
**Left Click Only**, click the row to confirm.

In **Ping Key Only**, choose how to browse the list under
**Controls & Gestures → Inventory Page Interaction**:

- **Free** is the new default, including when you upgrade. The pointer starts
  at the center of the visible panel, or on the nearest row if that point is
  outside the rows. Point at an item or fluid to select it. The mouse wheel
  scrolls the list under the pointer. Releasing Ping outside the rows while
  browsing the list sends nothing.
- **Full Mapping** starts with the first row in a fixed selection frame. Move
  the mouse up or down or use the scroll wheel to change rows. When you stop,
  the selected row settles into the center. Gold bars show how far you've
  moved toward **Back** or **Intent**.

Both list modes let you scroll by fractions of a row with a trackpad or
high-resolution mouse wheel.

### Inventory buttons in click modes

Both click modes switch the list to **Free** and replace sideways gestures
with buttons. Switching back to **Ping Key Only** does not restore
**Full Mapping**.

- Click **Back** on the left of the list to return to **Details**.
- With **Enable Intent Selection for Content** on, point at a row that offers
  a Ping Type menu. Move across the scrollbar and click **Intent** to the
  right of the row to open its menu.
- In **Ping Key + Left Click**, **Allow Hover to Open Submenus** also applies
  to these buttons. **Back** uses **Back-Hover Dwell** and **Intent** uses
  **Entry Dwell**.
- If the list refreshes as you click **Intent**, the button can only open
  the original row's menu. A refresh cannot turn a click or release on a
  button, the scrollbar or empty space into a row selection.

### Scrolling in Free mode

- **Inventory Edge Scroll Rate** controls how fast the list scrolls when you
  move above or below the rows. Scrolling speeds up as the pointer approaches
  the top or bottom of the screen.
- **Wheel Sensitivity** sets the distance per notch. At 1×, turning the wheel
  slowly moves one row per notch.
- **Wheel Acceleration** lets you scroll farther by turning the wheel quickly
  in one direction. At 100%, each notch can move up to twice the usual
  distance. Choose **Off** for a fixed distance per notch.

### Side gestures in Ping Key Only

Move one **Entry Stroke Length** past the **Back** edge of the panel to start
the return timer. If **Center Deadzone** equals **Entry Stroke Length**, move
a little farther on either side of the panel.

With **Enable Intent Selection for Content** on, move sideways from a row that
offers a Ping Type menu. Go the same distance past the edge opposite **Back**.

- In **Free**, the menu opens immediately. If the row or Ping Type you chose
  becomes unavailable as you release Ping in the menu, nothing is sent.
- In **Full Mapping**, hold still until the line under **Intent** fills.
  With **Gesture Awareness** on, you can skip the wait by turning sharply
  up or down after reaching the entry distance.

## Wheel animations

- Fixed ping wheel labels briefly appearing twice or jumping when you switch
  options, enter a submenu or go back. The same label now moves smoothly
  to the pointer and back unless **Reduce Selector Motion** is on.

## Wheel appearance

- A new outer ring shows your **Entry Stroke Length**.
  - **Between the center deadzone and the ring**, the wheel highlights a
    sector while the labels stay put. You can confirm a direct action here.
  - **At or beyond the ring, outside the deadzone**, the selected option
    grows, replaces the crosshair and follows your pointer with the gesture
    trail. Other options shrink and fade. **Back** highlights without
    following the pointer.
- A stacked frame marks options that open submenus. With hover available, a
  line along the bottom fills from both ends as you hover. On wheels and
  inventory lists, **Back** uses this line in place of the animation around
  its border. Without hover, the frames stay but the progress lines are hidden.
- Parent wheels keep the path you chose and hide the extra **Back** buttons
  and sector dividers. Item and fluid lists also hide **Back** while a submenu
  is open.
- Even small submenus now leave room for a full entry stroke between the
  center and each option, including beside inventory lists.
- Wheel guides and connecting lines are brighter.
- **High Contrast Mode** adds dark outlines to the rings and sector dividers.
- **Wheel Opacity** and **Wheel Target Opacity** now range from 20% to 150%.
  Saved values below 20% are raised to 20%. **Trail Opacity** ranges from 0%
  to 150%, so you can still hide the trail. Above 100%, translucent elements
  become more opaque without getting brighter.
- Both **Wheel Option Font Size** and **Wheel Target Font Size** now top out
  at 400%, down from 1000%.

## Wheel Control

- Fixed incompatibility issues with [Ixeris](https://github.com/decce6/Ixeris), 
  which used to leave `GLFW` to `GLFW_CURSOR_NORMAL` instead of setting it to
  `GLFW_CURSOR_DISABLED` and give the mouse back to Minecraft.


## Settings dropdowns

- Settings such as **Team Color**, **Player Info** and **Wheel Controls** now
  use dropdowns. Each choice has its own tooltip. Long menus scroll
  independently of the page.
- Press `Enter` or `Space` to open a dropdown. Use `↑` and `↓` to browse
  without changing the setting. Press `Enter` or `Space` again to confirm,
  or `Esc` to cancel.
- You can browse **Server Policy** by target type even with read-only access.
- Fixed a bug where clicking a menu as your permissions changed could activate
  a setting underneath it.
- Keyboard focus now stays in view when settings appear or disappear.
- Missing or invalid **Player Info** and **Team Color** values now fall back
  to **Hold** and **Full**, respectively.

## Client settings sliders

- **Entry Stroke Length** now ranges from 30 to 100 GUI pixels. **Center
  Deadzone** (10–60 px) can't exceed the stroke length, and **Root Menu
  Distance** (32–120 px) can't fall below it. Both adjust as needed when you
  change the stroke length or load a config.
- **Entry Dwell** and **Back-Hover Dwell** now range from 50 ms to 4 seconds.
  At its leftmost position, **Back-Hover Dwell** follows **Entry Dwell**.
- Integer sliders preserve saved values that fall between steps until you move
  the handle to a different step. For example, with **Entry Dwell** set to
  950 ms, the handle sits at 1 second, but the slider reads `950ms` and the
  wheel waits 950 ms.

## Client defaults and upgrades

New client configs and **Reset All** use these wheel defaults:

| Setting | Previous default | New default |
| --- | --- | --- |
| Entry Stroke Length | 50 GUI pixels | 42 GUI pixels |
| Entry Dwell | 180 ms | 450 ms |
| Back-Hover Dwell | 500 ms | Follow Entry Dwell setting |

When you upgrade a config from before `0.5.2-pfi-beta1` to that version or later:

- Each setting in the table changes only if it still matches its previous
  default. For example, if you set **Entry Dwell** to 300 ms and left
  **Back-Hover Dwell** at 500 ms, **Entry Dwell** stays at 300 ms and
  **Back-Hover Dwell** starts following it.
- The client removes **Keep Inventory Selection Open** without enabling a
  click mode. To keep the whole wheel open after you release Ping, set
  **Wheel Controls** to **Left Click Only**.

## Rendering performance

- The ping wheel now draws guides, pointer trails and borders in batches to
  reduce draw calls. Based on local measurements, we estimate about 60%
  drop in frame time with the wheel open.
- The HUD groups compatible marker icons, labels, player portraits and arrows
  into fewer draw calls.
- Markers and outlines now use Minecraft's entity index when available and
  share lookup results. The renderer skips outline lookups when no entity
  outlines are active.

## Error handling and logs

- If the ping wheel fails to prepare its display, it cancels the interaction
  without sending a ping or confirming a choice you could not see. If you're
  still holding Ping, release it before trying again. A red chat message
  points you to the log at most once per game launch.
- If an inventory icon fails to load, you can still see the name and quantity
  and select the row. Recoverable errors preparing a marker label or outline
  now affect only that element.
- Diagnostic messages now explain what failed, which fallback was used and
  when rendering recovered. Log messages below `WARN` stay on one line.

## Documentation

- Added `CONTRIBUTING.md` with guidelines for Java style and so on.
- Expanded the writing and review guidelines in `docs/AGENTS.md`, including
  how to keep upgrade notes focused on the settings that change.
- Shortened the verification guides and updated
  `docs/testing/verification/README.md` to explain where to document coverage,
  known gaps and manual checks.
- Added manual checks for all three wheel control modes, inventory selection,
  **Back** gestures, off-screen pointers, overlapping HUD markers and rendering
  failures.
- Updated `disciplines/logging.md` with guidance on stating the outcome of an
  operation before listing diagnostic details.
- Reorganized the documentation index by topic and added diagrams showing how
  to aim through gaps, open submenus and read off-screen arrows.
- Updated documentations related to changes above.
