# Configuration schema revisioning and recovery

Both configuration files carry a version marker. On load, the configuration
handler compares that marker with the running mod version, migrates older
files, normalizes recognized older shapes, protects newer files and recovers
invalid client files. This page describes marker serialization, version
comparison, migration, normalization and recovery. It describes the behavior of
the configuration handler, not a release-compatibility promise.

## Marker and serialization

Existing configuration files use the shared
[version-marker format](../../config/client.md#version-marker). Marker
validation precedes version comparison. An invalid marker follows
[invalid-file recovery](#invalid-file-recovery-differs-by-config-type). A
missing configuration file is instead initialized with defaults and written
through the normal serialization path.

Whenever that path actually serializes a configuration—new defaults, an
ordinary save, a reset/recovery write, or a migration write—it stamps
`pingforit-version` with the running mod version. An unchanged current file is
loaded and validated. It is not rewritten merely because it was loaded.

When neither save protection nor pending migration writeback applies, an
ordinary save leaves an existing file untouched if the in-memory field values
match the baseline from the most recent successful load or write. The load
baseline is the validated model, not the raw file contents. A same-version
load that only clamps a value or supplies a default therefore leaves the
original bytes in place until changed values are saved. A successful write
sets the next baseline, so restoring earlier loaded values after a later write
counts as another change. If the file is missing, an ordinary save attempts to
recreate it even if the field values match the baseline.

## Version-string grammar and comparison

The shared [version-marker grammar](../../config/client.md#version-marker)
defines valid input for comparison.

The original spelling is retained. For comparison, the `pfi` namespace is
removed and `major.minor.patch-qualifier` is compared with Maven-compatible
version ordering. This is neither lexicographic comparison nor SemVer. For
equal numeric cores, `beta2 < beta10`, `rc1 < final`, `final == release`, and
`01.002.000-pfi-beta1 == 1.2.0-pfi-beta1`.

An invalid grammar follows the invalid-file recovery path, not future-version
protection. Only a successfully parsed valid version that compares newer than
the running version installs future-version protection. The asymmetric client
backup/default-reset and server default-save outcomes are defined in
[invalid-file recovery](#invalid-file-recovery-differs-by-config-type).

## Load-result matrix

The version relationship below is evaluated only after the marker and its
value have been parsed successfully. “Older” and “newer” are comparisons with
the running version.

| Existing source state | Client configuration | Server configuration | Disk consequence |
| --- | --- | --- | --- |
| Same supported version | Deserialize and validate. | Deserialize and validate. | No migration write is scheduled solely for a same-version load. |
| Older supported version | Deserialize the migrated root and validate it. | Deserialize the migrated root and validate it. | Queue the migration, then attempt its guarded writeback immediately. |
| Newer version | Use defaults in memory and install future-version protection. | Use defaults in memory and install the same future-version protection. | Preserve the source. No save or reset path may replace it while protected. |
| Invalid JSON/root/marker/version, deserialization, or validation | Use the client recovery flow below. | Use legacy server recovery below. | The invalid-file behavior is intentionally asymmetric. |

An older configuration still receives a migration result and current version
marker even when no schema-specific transformation applies to that config
type. If a transformed document then fails deserialization or validation, it
follows the invalid row rather than being treated as a usable migration.

## Ordered migration and writeback

Migration operates on a copy of the raw JSON root before the typed config is
deserialized. A step applies when the stored version is older than the step's
target version and the running version includes that target.

The server step at `0.3.0-pfi-beta1`:

- if `syncDuration` is absent and `pingDuration` is present, copy the raw
  `pingDuration` value to `syncDuration`
- if `syncDuration` is already present, retain it
- remove `pingDuration` in either case

The client step at `0.5.0-pfi-beta1` retires the persisted wheel radius and
timeout keys and translates the transparent-block selection toggle:

- remove `wheelInnerRadius` and `wheelOuterRadius`
- remove `wheelTimeoutMillis`
- when `markTransparentBlocks` is absent, invert the decoded legacy
  `passThroughTransparentBlocks` value so the block-shape selection effect is
  preserved. An absent or `null` legacy value retains its old disabled meaning
  and translates to `markTransparentBlocks: true`
- an existing `markTransparentBlocks` entry wins over the legacy entry. Remove
  `passThroughTransparentBlocks` in either case. When translation is needed, an
  invalid legacy representation is left invalid for typed deserialization and
  recovery rather than silently accepted as a boolean
- never derive spatial-selector values from retired radii, derive a replacement
  lifetime from the retired timeout, or inject selector defaults in the raw
  step. The config model initializes missing selector members
- retain unrelated entries, the persisted wheel appearance keys, and unknown
  data

The client step at `0.5.1-pfi-beta2` revises the legacy double-click Danger
window value only for a source document at or before `0.5.1-pfi-beta1`:

- a root `doubleClickDangerWindowMs` JSON number whose exact mathematical value
  is the legacy value `100` (including forms such as `100.0` and `1e2`)
  becomes `160`
- any other value is retained. Missing, `null`, non-number and malformed numeric
  input are not repaired by this step and remain available to the normal typed
  load or invalid-file recovery path
- a source version that compares after `0.5.1-pfi-beta1`, including an
  intermediate qualifier such as `0.5.1-pfi-beta1a` as well as
  `0.5.1-pfi-beta2` or later, keeps its value. An intentional `100` outside the
  legacy boundary is therefore retained.

The client step at `0.5.2-pfi-beta1` revises up to three raw spatial-selector
JSON members: a `spatialSelector.stroke` value of `50` becomes `42`, a
`spatialSelector.dwellMillis` value of `180` becomes `450`, and a
`spatialSelector.hoverMillis` value of `500` becomes `-1`, the follow-Entry-Dwell
sentinel. Each comparison uses the exact mathematical value, so an equivalent
spelling such as `50.0`, `1.8e2` or `5e2` is revised. Any other value is
retained. A `hoverMillis` of `500` in a document already at `0.5.2-pfi-beta1`
or later is therefore an intentional explicit duration and is not revised.
The same step removes `spatialSelector.inventorySelectionStayOpenEnabled`
whenever an upgrade crosses `0.5.2-pfi-beta1`, regardless of the member's
value and independently of whether the three numeric revisions apply. The
removal does not translate the member into a wheel-control preference.

After the ordered steps, the migration stamps the current marker. Before the
handler writes it, it compares the current on-disk bytes with the bytes read for
that migration. A changed or unreadable source discards the pending migration
and reloads the current disk state instead of overwriting an external edit.

The write uses the transformed raw root as its preservation base. Serialized
known configuration fields replace their corresponding entries, and other
retained raw entries survive, including unknown members nested inside the
client `spatialSelector` object. The current marker is stamped again. If that
write fails, the valid loaded configuration remains in memory and the migration
stays pending for a later save attempt. It is not converted into invalid-file
recovery.

Client serialization at or after `0.5.0-pfi-beta1` also removes the retired
wheel radius and timeout keys and `passThroughTransparentBlocks` from the
document it writes, including the preservation base of a guarded writeback.
A later save therefore cannot resurrect them. A same-version load is not
rewritten merely because retired keys are present. The removal takes effect
when that configuration is next serialized.

## Same-version shape normalization

Load-time normalization is separate from ordered version migration. It also
runs for a same-version or older load, composed after the ordered steps and
before typed deserialization. It reconciles the persisted server shapes, the
legacy client shape, and the explicitly conflicting client preference relations
described below:

- A server document whose `presentation.targetTypes` map is present keeps that
  map and drops the obsolete flat `presentation.white`, `presentation.black`,
  and `presentation.whitelistOnly` members. When the map is absent, the flat
  members' values are copied to every one of the five target-type rule sets and
  the flat members are removed.
- A malformed presentation shape fails closed under the
  [presentation policy object's failure outcomes](../../config/server.md#presentation-policy-object).
- Unrelated server settings and every well-formed target-type rule survive
  normalization. An existing new-shape map wins over the obsolete flat members.
- An integer numeric scalar at the server inventory's pending-memory member is
  wrapped as a finite limit object before typed validation. The member's grammar
  is owned by [server configuration](../../config/server.md#inventory-policy-object).
  This compatibility normalization applies only to that member and does not
  reinterpret scalar forms of other limit objects. An existing object keeps its
  mode and value, and missing or null members use normal model defaulting rather
  than triggering a shape write by themselves. Typed validation still applies
  the owning field's bounds.
- A client document drops the obsolete `presentationReceive` and
  `presentationDisplay` keys.
- A client document that still carries the legacy direction-indicator
  visibility switch is normalized to the persisted position shape and the
  legacy switch is removed. Only the presence of that legacy shape triggers
  this normalization and its guarded writeback. Literal values and new-key
  precedence are owned by
  [client configuration](../../config/client.md#direction-indicator-safe-area).
- A client document containing `pingSize` supplies each missing
  [marker scale](../../config/client.md#sound-reach-and-local-presentation)
  from the raw percentage. Conversion to an exact multiplier precedes range
  validation against the new limits. Existing scale keys take precedence and
  the legacy key is removed.
- Explicit conflicts between wheel controls and inventory interaction, or
  between long-press compatibility and gestures, use the same writeback guard.
  See [client configuration](../../config/client.md#spatial-selector-interaction)
  for which preferences take precedence. Missing wheel control and submenu
  hover preferences alone do not trigger a rewrite.

A document with neither a normalizable shape nor those explicit preference
conflicts is not rewritten for normalization alone. Normalization shares the
[guarded migration writeback](#ordered-migration-and-writeback) and
[future-version protection](#future-version-protection).

## Invalid-file recovery differs by config type

The client configuration opts into recovery. For an invalid client source, the
handler backs up the original bytes before it attempts to reset defaults. When
that backup and reset write succeed, the replacement begins with exactly these
three one-line comments followed by the serialized defaults:

```text
// Previous config had an error.
// Error reason: ...
// Backup file: ...
```

The reason is reduced to a safe one-line comment. If the backup cannot be made,
the handler leaves defaults in memory and installs `INVALID_FILE` save
protection without attempting the reset write. If the reset write fails after a
successful backup, it also installs that protection. While it is installed,
ordinary saves and guarded saves decline to write. A reset to defaults is not
skipped wholesale: it replaces the in-memory config with a newly constructed
default, then its forced persistence attempt is declined by the protection,
leaving the protected disk source untouched. A later successful load can clear
the protection. On a later client load, the recognized generated recovery
header is removed before the replacement file is parsed. This client flow
covers parsing and strict persisted block-list validation alike.

The server configuration does not use that backup-and-lock flow for invalid
input. It creates defaults and attempts a normal save, with no broken-file
backup and no `INVALID_FILE` protection. A server save failure is reported by
the normal save path and leaves defaults in memory. It does not acquire the
client's preservation lock.

## Future-version protection

For either config type, a successfully parsed marker newer than the running
version is not a malformed file. The handler keeps the file on disk, uses
defaults in memory, and installs `FUTURE_VERSION` protection. Ordinary saves and
guarded saves decline to write while it is installed. A normal reset to defaults
still constructs fresh defaults in memory before its forced save is declined.
Future-version protection therefore prevents the disk write rather than
early-returning the entire reset operation. If a reset first discovers that a
pending migration's source changed and that reload installs protection, it
returns after restoring defaults and without attempting that forced save.
Neither route supplies a downgrade write.

A later load re-evaluates the file currently on disk. If it remains a future
version, protection remains. If it has been replaced or removed, normal
initialization, version handling, or the appropriate invalid-file path applies.
There is no implicit downgrade path.

The client configuration entry point is
[client configuration](../../config/client.md). The configuration-UI workflow is
[configuration UI](../../UI/settings-screen.md). Server timing values and marker
lifetime behavior are owned separately by
[marker lifecycle](../authority/marker_lifecycle.md).
