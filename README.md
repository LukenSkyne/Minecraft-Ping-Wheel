# Ping For It

Ping For It is a fork of Ping Wheel with target-aware pings. Point at a block
or entity and press the ping key to show friends what you mean. Hold the key
when you need to choose a ping type.

The [visual guides](docs/README.md#visual-guides) show how a ping goes from
aiming at a target to a marker on another player's screen. See the
[documentation guide](docs/README.md) for detailed rules and design notes, or
[testing and verification](docs/testing/verification/README.md) for test
coverage, known gaps and manual scenarios.

![Pinging blocks](.github/in-game-pinging-blocks.png)

## Release

- Version: `0.5.0-pfi-beta1`
- Minecraft: `1.21.1`
- Java: `21`
- Loaders: Fabric, Forge, and NeoForge
- Mod ID: `pingforit`

## Pinging

When you press Ping, the client
[captures your aiming ray](docs/architecture/picking/capture.md) and uses it
to find the target. Looking away or moving the target does not redirect an
ordinary ping. An entity keeps the same ping identity while it stays in the
same dimension. A block keeps its dimension, position and block type.

The seven predefined [ping types](docs/architecture/identity/catalogs.md) are
**Attention**, **Danger**, **Go To**, **Loot**, **Destroy**, **Take**, and
**Request**.

- **Tap Ping.** Release before the wheel opens to request the target's default
  ping type. If capture is still in progress, the client waits for it to finish.
- **Tap again quickly without turning too far.** If
  [Double-click Danger](docs/architecture/input/double-click-danger.md) is
  enabled and the first tap's target allows it, the second tap requests a
  separate **Danger** ping on that target.
- **Hold Ping** to open the wheel. By default, release Ping over a choice to
  confirm or at the center to exit without pinging. You can also set
  [Wheel Controls](docs/architecture/picking/wheel.md#opening-and-selection)
  to use clicks for navigation or confirmation. Only **Precise** keeps
  looking for targets along your current line of sight.
- **Remove a marker.** Aim at it as you press Ping. The client locks onto the
  nearest eligible marker you own at that moment, even if you or the marker
  move afterward. Choose **Unping** at the bottom of the root wheel (180°).
  The server decides whether to remove an active marker.

Markers belong to the player who created them. The server validates each ping
and chooses a winner for each recipient when several players ping the same
target. It enforces the [send-rate limit](docs/architecture/config/rate-limit.md)
separately for each ping request, including **Danger**. The client also checks
that limit and drops throttled requests instead of queuing them.

## Rendering

Entity markers outline ordinary entities and dropped items in the selected ping
color. Block outlines follow the block's native shape, including non-full-cube
geometry, and stay visible through walls. A client-configurable display
whitelist and shape blacklist control which blocks are outlined. The
[client configuration](docs/config/client.md) and
[VoxelShape geometry](docs/architecture/geometry/voxel_shape.md) pages describe
the selector grammar, list defaults and entity-block geometry modes.

On NeoForge, optional Create support can draw an entity-block silhouette mask.
Missing Create or Flywheel does not disable ordinary pings. See the
[Create integration](docs/integrations/create.md) and
[compatibility](docs/compatibility.md) for supported versions and behavior.

## Languages

Eight bundled locales are supported: `en_us`, `de_de`, `es_ar`,
`fr_fr`, `pl_pl`, `tr_tr`, `zh_cn`, and `zh_tw`. Ping chat, target names,
settings, and wheel text use Minecraft localization.

## Controls and commands

| Action | Default |
| --- | --- |
| Ping | Mouse5 |
| Wheel Left Click | Left mouse button |
| Open settings | Unbound |

Rebind these actions to a key or mouse button in Minecraft's **Controls**.
See [Pinging](#pinging) for gestures and wheel controls.

- `/pingforit` or `/pingforit help` shows command help.
- `/pingforit config` opens the settings screen. On a server, it also shows the
  server's settings. Connected players can view them, and editing them requires
  server permission. See
  [Server configuration authority](docs/architecture/authority/server-config.md)
  for who may edit.
- `/pingforit channel` reads or changes the player's ping channel.

## Configuration

Settings are stored in JSON files under `config/`. The settings screen edits
client options. Client-side lists have no editor in the screen. The button that
opens your client configuration file saves and closes the screen first. On the
server side, the Server Policy editor has its own controls for adding and
removing list entries. The
[client configuration](docs/config/client.md),
[server configuration](docs/config/server.md) and
[configuration UI](docs/UI/settings-screen.md) pages cover exact filenames,
keys, list syntax, save and close behavior, external-edit reload timing and
reset behavior.

## Install, build, and verify

Install the jar for your loader and Minecraft `1.21.1`. Fabric also requires
Fabric API. Optional mods and the content they register are not required.

Build and verify the three loader jars from the repository root with JDK 21.

On Windows, in PowerShell:

```powershell
$env:GRADLE_OPTS = '-Dfile.encoding=UTF-8'
.\gradlew.bat --no-daemon build
.\gradlew.bat --no-daemon verifyModIdentity
```

On macOS or Linux, in a shell:

```sh
export GRADLE_OPTS='-Dfile.encoding=UTF-8'
./gradlew --no-daemon build
./gradlew --no-daemon verifyModIdentity
```

## Beta status and attribution

This is a beta release. Rendering, multiplayer synchronization, optional
integration behavior, and hold/wheel interaction still need more in-game
validation on supported loaders. Build checks do not replace that validation.

The fork retains attribution to LukenSkyne's original Ping Wheel work. It has
its own identity and protocol and does not migrate the original protocol. It
does not mark itself incompatible with the original mod or block it from
loading, and it gives no interoperability guarantee when both mods are
installed.

## Special Thanks

- **LukenSkyne** and other Ping Wheel contributors for creating the original work
- **SHARK_oi** for providing the icon while I was still deciding.
