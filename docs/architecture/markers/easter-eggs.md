# Easter eggs

An Easter egg is a series of timed messages above a Ping. When the server
selects a script, every recipient gets the same script ID. Each client that
accepts the marker looks up the messages in the player's selected language.

Players with permission to edit server settings can adjust the frequency
under [Debug](../../UI/settings-screen.md#easter-egg-controls). Each player
chooses whether to see the messages. See
[verification](../../testing/verification/README.md#easter-eggs) for automated
coverage and live scenarios.

## Selection

The server checks the [configured frequency](../../config/server.md#easter-egg-frequency)
once when it commits a Ping, including an inventory `SELECT`. `OFF` skips the
roll. Rejected requests, previews, removals, replays, external target refreshes
and inventory repairs never trigger a roll.

- **`OFF` or a miss:** the marker carries `NONE` and has no script to play.
- **Hit:** the server uses its local date and time to find the eligible group
  in the [script catalogue](#script-catalogue). If the group has one script,
  the server uses it directly. Otherwise, a second draw gives each script in
  that group an equal chance.

The server freezes the choice and the [marker lifetime](../authority/marker_lifecycle.md#easter-egg-lifetime)
together. Each `CREATED` snapshot for that marker carries the same
[script ID](../network/protocol.md#what-created-installs). A change of date or
frequency cannot change an existing marker's script.

## Playback

When the client [first accepts a marker](client-state.md#client-record-and-visual-state-transitions)
with a script, it records the start time on a monotonic clock. The elapsed
time in milliseconds determines the current message, or *cue*, independently
of game ticks. Each animated cue fits its [entry, hold and exit](#visual-presets)
between its own start and the next cue or the end of the script.

The client samples the clock once per frame for all eligible sources. It
subtracts each marker's start time to find that marker's progress, even after
skipped frames. A refresh or replay for the same marker ID preserves the start
time. After a language change or resource reload, the first frame the HUD can
draw uses the new text for the cue active at that instant, if any. The number
of visible characters can change with the translation.

Turning off [Show Easter Eggs](../../config/client.md#sound-reach-and-local-presentation)
hides the line on that client. The clock runs even if the setting was off
when the client accepted the marker. Turning it on reveals any active cue
at its current position in the animation.

Playback never extends the marker's [local display deadline](client-state.md#visual-deadline-fixing).
A short display duration or early removal can cut the script short. Playback
stops immediately when the marker loses display eligibility. It can continue
after `EXPIRED` while the marker remains renderable. Only the owner can cancel
the marker or [dismiss a retained marker locally](client-state.md#local-retention-is-not-server-cancellation-authority).
Finishing a script releases the HUD line without removing the marker.

### Several Pings on one target

The HUD checks the target's [renderable markers](client-state.md#hud-winner-slot-and-presentation-selection)
from newest to oldest and shows the first active cue it finds. The cue and
the primary marker's icon can come from different markers. A cue keeps priority
even when its text is empty or transparent. When the script supplying the line
ends, the HUD shows the newest remaining active cue at its current progress.
If none remains, the line and its background disappear. Changing the winner,
primary marker or source of the cue never restarts a script.

For example, Alice pings a chest and gets an Easter egg. Bob pings the same
chest while Alice's second cue is showing. Both players receive both markers,
and both markers remain renderable.

- If Bob gets no script, Alice's message continues even if Bob's marker
  supplies the icon.
- If Bob gets a script, his first cue takes over the line. If he cancels
  while Alice's marker is still renderable and her script is active, the HUD
  returns to the point Alice's animation has reached in the meantime.

## Script catalogue

A cue is active from its start time until the next cue begins or its script
ends. Times in both tables are milliseconds since the client began playback.
The three New Year scripts and `UNDEFINED` end at 10,000 ms. `RICKROLL` ends
at 8,000 ms. The client resolves each cue as `easter_egg.pingforit.<cue>` in
its [selected language](../../../README.md#languages). The
[HUD line](../rendering/hud_marker.md#easter-egg-line) can sit above the
ordinary rows or temporarily replace them. The New Year and fallback scripts
leave the ordinary rows visible.

### New Year

The windows repeat each year in the server's local time zone. Each includes
its start and excludes its end.

| Server local time | Script | Cue starts (ms) |
| --- | --- | --- |
| December 29 00:00 to December 31 18:00 | `NEW_YEAR_EARLY` | 0 `greeting`, 3000 `early`, 8000 `bye` |
| December 31 18:00 to January 2 04:00 | `NEW_YEAR` | 0 `greeting`, 3000 `right_time`, 5000 `celebration` |
| January 2 04:00 to January 6 00:00 | `NEW_YEAR_LATE` | 0 `greeting`, 3000 `late`, 5000 `wish` |

Only `celebration` adds a decoration. One static, flat firework rocket texture
(`minecraft:textures/item/firework_rocket.png`) appears on each side of the
celebration message, even when item icons are hidden.

### Fallback

Outside the seasonal windows the server draws from these two scripts:

| Script | Cue starts (ms) |
| --- | --- |
| `UNDEFINED` | 0 `undefined`, 3000 `out_of_ideas` |
| `RICKROLL` | 0 `rickroll`, 4000 `doing_my_job` |

Every bundled language uses the same English phrase for `rickroll` and a
localized reply for `doing_my_job`. The script adds no sound to the Ping.

## Visual presets

| Preset | Cues | Entry | Hold | Exit |
| --- | --- | --- | --- | --- |
| `POP` | `greeting`, `undefined` | The text expands from the center and settles with a small bounce. | The text gently grows and shrinks. | It shrinks and fades out. |
| `SHIMMER` | `celebration`, `wish`, `rickroll` | The text fades in. The first character lights up as the fade completes. | A warm gold highlight sweeps quickly from left to right, leaving a long fading trail. | The moving highlight fades with the text. |
| `TYPING` | `early`, `bye`, `right_time`, `late`, `out_of_ideas`, `doing_my_job` | Characters appear one at a time. | A hollow rectangular cursor blinks after the full text. | Characters disappear one at a time from the end. |

The `SHIMMER` trail extends farther behind the peak than the leading edge
extends ahead of it. Each sweep clears the last character before repeating.
Characters with an explicit color keep it throughout the sweep.

`TYPING` counts each extended grapheme cluster as one character. For example,
a letter and its combining accent appear together. Characters arrive at a
steady rate with one exception: `…`, `……` and runs of three or more ASCII
periods each become three ASCII periods that appear slightly more slowly.
A single period keeps its ordinary timing. Deletion treats all characters
equally. Long translations type and delete faster so readers have at least
half the cue's duration to see the full text.

The `STATIC` preset shows the original text throughout a cue. None of the
built-in scripts use it.
