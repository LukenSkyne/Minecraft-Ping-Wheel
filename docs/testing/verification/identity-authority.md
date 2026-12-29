# Domain, identity and authority

[Verification index](README.md) ·
[Manual and integration scenarios](manual-integration.md#manual-and-integration-scenarios)

Unless a section notes otherwise, the fixtures on this page run headlessly. They
do not start a game client or server.

| Verification surface | Tests and what they check |
| --- | --- |
| [Target Type catalog and resolution](../../architecture/identity/catalogs.md#target-type-resolution-and-fixed-order) | `TargetTypeCatalogTest` checks the built-in declaration order, priorities, kinds and default Ping Types. It also checks resolution rules, duplicate rejection and Location resolving last. |
| [Ping Type values](../../architecture/identity/catalogs.md#ping-type-values) | `PingTypeCatalogTest` checks the seven built-in Ping Types, their order, colors, localization keys and identifier validation. |
| [Target identity](../../architecture/identity/target_model.md) | `TargetKeyTest` checks key identity and validation. `MarkerIdTest` checks ordering and value equality. |
| [Press-time capture](../../architecture/picking/capture.md#ordinary-and-asynchronous-capture) | `CapturedPingContextRayFlowTest` checks that the coordinator freezes the press ray into the accepted context and active interaction. |
| [Entity-block geometry source registry](../../architecture/geometry/geometry_sources.md#internal-optional-source-registry) | `EntityBlockGeometrySourceRegistryTest` checks registration order, immutable snapshots and handle-scoped removal. Duplicate registration is rejected with a warning while the first source stays registered. |
| [Winner selection](../../architecture/authority/ping_winner.md) and recipient state | `ServerMarkerStoreTest` drives the store through creation, per-recipient winner changes, inclusive expiry, removal, recipient cleanup, immutable sorted queries and bounded canonical pages. It checks arrival-then-larger-ID ordering, audience isolation and winner recovery after removal or expiry. |
| [Create adjudication](../../architecture/authority/target_validation.md) | `MarkerCreationServiceTest` exercises admission order, validator and resolver contracts, target reclassification and reference cleanup after external materialization. It uses headless callbacks and a reflective validator seam. A Log4j appender distinguishes quiet admission rejection from exceptional failures. |
| [Network ingress](../../architecture/network/protocol.md) | `PacketHandlerTest` checks corrupt decode, fallback failure, buffer draining and bounded side-specific diagnostics. `ModIdentityTest` pins registered IDs and resources. `ForgeClientPacketDirectionTest` exercises the shared Forge receiver's direction and queued delivery. See also [preview wiring](presentation.md#target-content-preview). |
| [Server lifecycle](../../architecture/authority/marker_lifecycle.md) | `ServerCoreLifecycleTest` exercises the production stop and first-tick activation entry points with allocated server fixtures. It checks exactly-once release, a late stop for a replaced server and fresh state on a replacement server. |

## Easter egg selection and expiry

`EasterEggSelectorTest` uses a fixed clock in the UTC+08:00 time zone. It
checks the script just before and at each [New Year window](../../architecture/markers/easter-eggs.md#new-year)
boundary. Hits just before and at midnight on January 1 both select `NEW_YEAR`.

The test records the bounds passed to the random number generator:

- In the late window, the frequency cutoff cases expect no draw for `OFF`
  and one draw with an upper bound of 10,000 for every other frequency.
- A hit in each seasonal window selects its only script without another draw.
- Outside those windows, a miss stops after the frequency roll. For a hit,
  the test supplies both possible results of the second draw and checks that
  `0` selects `UNDEFINED` and `1` selects `RICKROLL`.

`MarkerCreationEasterEggTest` counts one call to the script selector for each
ordinary, property or dedicated request the server commits. Rejected requests
make no calls and leave the existing marker unchanged. The dedicated case
exercises the shared commit path without a native item or fluid provider.

`ServerMarkerEasterEggTest` compares two recipients' winner snapshots. Both
carry the same script, arrival tick and expiry tick. An external refresh, a
baseline read and recipient cleanup preserve the script without another draw.

The [lifetime cases](../../architecture/authority/marker_lifecycle.md#easter-egg-lifetime)
use a short base lifetime with each script. They check that the marker is
still present one tick before the script's minimum deadline and expires on
that tick boundary. A longer base lifetime and a miss both keep the original
expiry. The test also checks that expiry saturates at `Long.MAX_VALUE` on
overflow and that the owner can cancel a marker with an active script.

## Logical container identity and authority

`CompositeTargetIdentityTest` covers the distinction between physical hits and
[frozen grouped keys](../../architecture/identity/target_model.md#frozen-logical-block-groups)
across server selection, external refresh and client state. `DoubleChestCreationTest`
drives the production factory with headless world and chunk fixtures for both
chest kinds. It covers topology change, missing metadata and optional-dispatch
gates. `ClientPingRuntimeContentReceiptTest` exercises out-of-order tank winner
delivery and lost-removal recovery in the client runtime. See
[content receipt coverage](presentation.md#content-receipt-chat-and-pending-completion)
for its grouped property HUD and receipt cases.

See the separate checks for [logical wire keys](presentation.md#logical-target-wire-coverage),
[grouped quotas and read authority](inventory.md#logical-container-quotas-and-scan-sharing),
and NeoForge [Vault](integrations.md#vault-topology-grouping-and-presentation)
and [tank](integrations.md#fluid-tank-topology-grouping-and-presentation) topology.

## Client marker runtime coverage

For [client marker state](../../architecture/markers/client-state.md),
`ClientMarkerStoreTest` covers record creation and replacement, authoritative
and fallback expiry, removal, winner announcements and retained outline winners
under reordered updates. Its HUD cases compare the announced primary with the
newest source, including different authors, equal arrival ticks, opposite halves
of a double chest and distinct dimensions. They check that immutable groups
follow visual deadlines, stale retention and removal without changing the winner
slot. `MarkerOverlayStateForgetTest` checks single and atomic batch removal of
views and rows. Forgetting a sibling marker that supplied the last property row
invalidates the previous inventory row allocation even when the primary view and
inventory data stay unchanged. A fresh allocation gives the inventory row the
freed slot.

`ClientMarkerStoreTest` also checks playback timing:

- For `NONE`, the store records a start time of zero without reading the clock.
- For a stale marker, the store rejects a conflicting script for the same
  marker ID without reading the clock or advancing the local tick. A refresh
  with the original script restores synchronization and resets the fallback
  deadline. The display deadline and playback start time stay fixed.
- After authoritative expiry, a tombstone blocks another snapshot for that ID.
  After the test clears the store, it can reuse the ID with a different
  script and a new start time.

`ClientPingRuntimeTest` drives the real runtime and presentation session through
readiness, create dispatch and same-ID external-locator updates with headless
ports. `ClientBusinessDiagnosticsTest` uses recording logs and throwing transport
callbacks for create and inventory `SELECT`, including the receipt and rate-limit
behavior on failure.

`ClientPingRuntimeContentReceiptTest` follows one marker through this sequence:

1. The client rejects an inventory `CREATED` without a Basic name and stores
   no marker. On the first valid `CREATED`, it records the playback start time
   even though **Show Easter Eggs** is off.
2. A duplicate of the accepted message and a same-epoch `RESET` leave the
   marker in place.
3. The client rejects a newer revision with a conflicting script. The
   presentation view and inventory creation snapshot stay unchanged.
4. The client accepts that same revision with the original script, showing
   that the conflict did not consume the revision. Playback keeps its original
   start time.

Across the full sequence, the fixture records one sound callback and one
content callback. It records no capture or network send.

Store fixtures cover equal-arrival tie adjudication by the larger Marker ID. Live
multiplayer winner changes and equal-arrival tie cases remain unverified.

The playback tests use controlled clocks and dispatch packets directly.
Audible sound, on-screen chat and HUD output, delayed delivery and delivery to
multiple clients over a live connection remain unverified. See
[New Year Easter eggs](manual-integration.md#new-year-easter-eggs).

## Follow-server display and recovery time base

`ObservedServerClockTest` covers synthetic clock samples across irregular
progress, receipt timing, rebaselining, reset and disconnect.
`ClientMarkerFollowServerTest` and `ClientMarkerDisplayDurationTest` exercise
recovery versus a receipt-fixed display deadline. `ClientMarkerFollowServerTest`
also checks that a refresh for the same marker ID and the fallback grace period
preserve the script and playback start time. `ClientPingRuntimeTest` exercises
follow-server expiry dispatch. See the
[time-base contract](../../architecture/markers/client-state.md#synchronization-fallback-time-base)
and [interaction runtime coverage](interaction.md#native-client-interaction-runtime).

## Entity logical-frame validation

`MinecraftAuthoritativeTargetValidatorTest` drives the production validator with
deterministic frame resolution and allocated server, player and level fixtures.
It distinguishes ordinary anchors from logical frames and checks the exact range
boundary and the next representable distance. See the
[validation outcomes](../../architecture/authority/target_validation.md#creation-time-validation-and-outcomes).

## Rate-policy courtesy behavior

`ClientRateLimitPolicyTest` covers fallback and policy replacement.
`ClientPingActionDispatcherTest` and `InventoryDispatchIntegrationTest` cover the
[create-only gate](../../architecture/config/rate-limit.md#create-only-dispatch-boundary)
and shared inventory allowance headlessly, including both dispatch orders.
`ClientPingRuntimeTest` carries the notice through the runtime, and
`MinecraftLocalErrorSinkTest` checks
[cooldown feedback](../../UI/ping-feedback.md#courtesy-cooldown-notice) and
configured placement at the sink boundary. Isolated server-default initialization
is scoped under
[configuration verification](configuration-ui.md#configuration-recovery-and-selection-grammar).

## Frozen recipient authorization coverage

`FrozenGrantIsolationTest` covers detached per-recipient grants.
`FrozenPingCreationCutTest` exercises the production creation cut, including
opposite grants for same-type creates and a recipient not ready at create. Its
permission-call check reaches wire projection, not the send loop.
`FrozenGrantDeliveryTest` drives the production initial, baseline, refreshed and
cached send entry points headlessly. See the
[authorization contract](../../architecture/presentation/presentation_snapshot.md#frozen-recipient-content-authorization),
[client and wire checks](presentation.md#frozen-recipient-content-authorization-coverage)
and [fluid provider checks](inventory.md#frozen-recipient-authorization-and-fluid-provider-trust-coverage).
