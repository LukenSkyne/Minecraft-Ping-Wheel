# Inventory verification

[Verification index](README.md) · [Manual and integration scenarios](manual-integration.md#manual-and-integration-scenarios)

These tests follow [inventory](../../architecture/presentation/inventory.md)
from a Preview request through selection, Tracking and delivery. Some inspect
only a value or a ledger. Others pass encoded frames to a headless client or
record what a painter receives.

| Looking for | Evidence |
| --- | --- |
| Fluid lanes, native amounts and provider boundaries | [Fluid inventory](#fluid-inventory-coverage) |
| Core sessions, snapshots, codecs and diagnostics | [Preview and Tracking foundation](#inventory-preview-and-tracking-foundation), [patch-only identity and display](#patch-only-identity-and-display-coverage) |
| Native sweeps, logical quotas and pooled reuse | [Native sweeps](#native-incremental-sweep-coverage), [logical containers](#logical-container-quotas-and-scan-sharing), [certified pools](#certified-tracking-pool-and-publication-coverage) |
| Selection and receipts | [Preview-seeded Tracking](#preview-seeded-tracking-coverage), [creation snapshots](#creation-snapshot-server-coverage), [client capacity](#client-creation-admission-capacity) |
| Access and permissions | [Frozen authorization](#frozen-recipient-authorization-and-fluid-provider-trust-coverage), [idle checks](#idle-source-health-scheduling-coverage), [policy hints](#lane-policy-hint-refresh-verification) |
| Read and delivery costs | [Resident reads](#resident-scope-and-certified-mapping-boundary-verification), [encoding reuse](#immutable-publication-work-reuse-verification), [negative controls](build-checks.md#verification-negative-controls) |
| Refusal and recovery | [Resynchronization and budgets](#resynchronization-and-budget-policy-verification), [Preview retry and feedback](#current-preview-retry-typed-outcome-and-tracking-feedback-coverage), [minimum budgets](#minimum-budget-delivery) |
| Work, allocation, telemetry and HUD | [Vault performance](#vault-tracking-performance-tests), [monitor and HUD](#performance-monitoring-tests) |

For selector input and drawing, see [list gestures](interaction.md#inventory-list-gestures-and-navigation)
and [overlay rendering](rendering.md#selector-overlay-layout-and-frame-rendering).

## Fluid inventory coverage

The tests distinguish [fluid identity and quantity](../../architecture/presentation/inventory.md#fluid-variants-and-quantities)
from the display a client can construct for that fluid.

| Test | Inputs and observations |
| --- | --- |
| `InventoryResourceFoundationTest`, `InventoryFluidCodecTest` | Check registry identity and exact `long` amounts beyond double precision. A valid empty observation differs from an unavailable one. |
| `InventoryFluidFreezerTest`, `InventoryFluidDisplayCodecTest` | Check the display schema and independent failure of identity and display. A failed name lookup cannot change the amount or cause a variant to fold. |
| `InventoryV2LaneTest`, `InventoryResourceLanesTest` | A request can open both [resource lanes](../../architecture/presentation/inventory.md#resource-lanes-and-scope). Grants and baselines stay separate. A token for one lane cannot select content in the other. |
| `InventoryResourcePublisherTest`, `ClientInventoryLanesTest` | Completion, invalidation and repair in one lane leave the other usable. Out-of-order parts cannot complete the wrong lane. |
| `ClientFluidDisplayTest`, `InventoryQuantityFormatTest`, `InventoryListModelTest` | Inspect fallback display data, checked amounts, exact and approximate text and rows for mixed resources. |

See [base-fluid icons](rendering.md#base-fluid-icon-presentation) and
[native fluid presentation](integrations.md#native-fluid-presentation) for
the corresponding client paths.

### Fluid read admission and retry

| Test | What the fixture counts or retains |
| --- | --- |
| `InventoryFluidRuntimeTest`, `FluidPortLifecycleTest` | Failed visits still cost work. The fixtures check the validated prefix and which layer pays for each operation. |
| `InventoryFluidAdmissionTest`, `InventoryValidationAdmissionTest` | Callback counts, work and scratch have separate [limits](../../architecture/presentation/shared_sources.md#cost-accounting). A settled stage cannot reuse refunded capacity. Varying the order of close calls checks for leaked tickets. |
| `InventoryFluidPreparationRetryTest` | Deferral keeps the round for retry. Preparation rechecks the current route and permission before reading. An incomplete cursorless result cannot become an empty completion. |
| Fabric `FluidIdentityAdmissionScalingTest` | Through the indexed adapter, the common source completes a 2,048-address sweep with defaults and makes progress at the legal maximum. Budget exhaustion or root replacement during a callback can prevent the next getter. |
| `InventoryFluidReadOperationTest` | Duplicate, out-of-order, reentrant and post-close calls invalidate a single-use read. A provisional value cannot become a completed result after a failed check. |
| NeoForge `InventoryFluidCoordinatedSourceTest` | Compares validation passes and world bindings for coordinated and legacy reads. The standalone external/Sable path is a control. |

### Fluid source identity and provider changes

`FluidAddressWitnessTest` checks [weak historical evidence](../../architecture/presentation/shared_sources.md#weak-historical-identity-evidence)
with native objects whose equality or formatting callbacks must not run.
`InventoryFluidServerContextTest` clears the server context, including during
a getter. Old proof cannot publish the provisional value. A fresh source can
recover. Loader `PlatformFluidServiceTest` and `InventoryFluidLoaderIntegrationTest`
exercise native callbacks and replacement of a route with an identical detached
layout. See the [native classpath requirements](build-checks.md#native-classpath-verification).

`ExternalBlockMembershipTest` and `SablePhysicalMembershipTest` distinguish
confirmed membership from absence and unknown evidence. `InventoryFluidWorldTest`
and `InventoryFluidScopeFramesTest` compare a [Sable scope change](../../integrations/sable.md#fluid-sub-level-transition)
with a change of identity, route or layout. When only the scope changes, the
old quantity remains available during a fresh scan without an `INVALID` frame.
The same exception does not apply if identity or layout also changes.

For [Create tanks](../../integrations/create.md#fluid-tank-inventory-provider),
`CreateFluidTankArchiveTest` checks the version gate. `CreateFluidTankMetadataTest`
and `CreateFluidTankAccessTest` check the current route, controller, membership
and topology replacement. The latter compares shapes just below, at and above
the configured member limit with headless metadata probes.

`CreateFluidTankValidationPerformanceTest` uses the same headless fixture for
two tank shapes. It runs the production tank algorithm and capability probe
with detached metadata. The member counts come from the dimensions: 3 × 3 × 32
gives 288 and 2 × 2 × 256 gives 1,024. Neither these inputs nor the member-limit
probes establish which tank sizes a live Create world supports.

The performance fixture counts member and authority checks against each
phase's allowance. Discovery and validation read no contents. Consumption
and observation each read one address. Closing releases scratch and retained
memory.

### Native fluid boundary regressions

| Test | Inputs and observations |
| --- | --- |
| `InventoryFluidCodecTest`, `InventoryFluidWorldTest` | Different complete keys can share an encoding. The tests count definitions separately from distinct encodings and check which limit stops capture. |
| `InventoryNativeFluidBoundaryTest` | A refusal within a paid page preserves its committed prefix. Deferring final validation retains the cursor without rereading contents. |
| `FluidDescriptionsTest`, `ClientFluidDisplayTest` | Check bounded, detached names and fallback when native initialization or description lookup fails. |
| `FluidPresentationClassSafetyTest`, `FluidRegistryClassSafetyTest` | Exercise service discovery and selected failures without client classes. |
| `InventoryFluidRegistryLookupTest` | An empty or unregistered fluid cannot borrow a default registry key. |
| Forge `PlatformFluidRegistryServiceTest`, `NativeFluidRegistryFreezerTest` | With the patched jar first, check current registration and freeze a native handler entry through the real wrapper. |

### Production lane policy and native amount regressions

`InventoryProductionPolicyTest` changes permission while Preview or Tracking
is active and delays delivery of the policy hint. `InventoryResourceLanesTest`
checks that the sibling lane keeps its baseline and queued data.
`InventorySyncPublisherTest` checks the authority to send a deferred hint.
Existing lanes retain their grants even when new requests would be denied.

On Forge and NeoForge, `NativeFluidAmountTest` passes real native stacks through
the handler adapters with fixture identity bytes and world bindings. A retained
negative amount fails the read without replacing the last complete quantity
with zero. When the native parser instead returns an empty stack, the fixture
accepts an empty observation. Forge uses the patched jar first.

## Inventory preview and tracking foundation

These are headless tests. Depending on the question, they use bootstrapped
block entities, recording providers or encoded frames and a recording transport.

### Requests, sessions and delivery

| Test | What it checks |
| --- | --- |
| `InventoryC2SPacketTest`, `InventoryS2CPacketTest` | Round-trip the `OPEN` target and face, status and offer data. Check versions and display and frame limits. Failed encoding leaves the destination unchanged. |
| `InventoryStrictDecodeTest`, `InventoryDomainCodecTest` | Check the [wire format](../../architecture/network/protocol.md#inventory-previewtracking-route-inventory-v2) against malformed lengths and overflow. Exercise the display envelope at its bound. |
| `InventoryChecksumsTest`, `InventoryWireWindowTest` | Compare checksums across entry orders and reject unsupported window sizes. |
| `InventoryPresentationTest`, `DedicatedDeliveryBoundaryTest`, `ClientDedicatedDeliveryTest` | Inventory appears in negotiation and policy metadata, but ordinary section delivery does not collect or publish it. |
| `InventoryItemPingTypesTest` | Compares item actions with and without the required target tag. |
| `InventoryBackendLifecycleTest`, `InventoryBackendTest` | Separate requests and epochs. Closing and reopening do not refund work already done. Replaying a selection does not create a second marker. |
| `InventoryRuntimeTest` | Checks when consumers share a round, how evidence changes hands and how work resumes after memory refusal. |

### Snapshot and provider inputs

| Test | What it checks |
| --- | --- |
| `InventorySourceSnapshotTest`, `InventoryObservationSnapshotTest` | A snapshot-capable source captures detached data once for later steps. The tests distinguish explicit atomic evidence from an eventual result and check cleanup on refusal. |
| `InventoryNbtSnapshotTest`, `InventorySnapshotLayoutTest` | Check detached mappings, schema and member bounds. Native fixtures include a single chest and both members of a double chest, each with its own local slot zero. |
| `InventoryMinecraftSourcesTest`, `InventoryMinecraftSnapshotCaptureTest` | Distinguish snapshot and live routes. A revoked source or changed topology cannot keep supplying the old observation. |
| `SableInventorySourceTest`, `SableInventoryHandoffTest` | Check the external binding through discovery and handoff, including changes that invalidate earlier access. |
| `CreateVaultInventoryAccessTest`, `CreateVaultSourceWrapperTest` | Check aliases and member-local slot addresses. Reacquiring the current route must detect a changed layout even if the total slot count stays the same. |
| `PlatformInventoryServiceContractTest`, `PlatformInventoryMemberGateTest`, `PlatformInventoryResidentTest` | Check the platform service, denial before a member read and loss of authority during native callbacks. |

`InventoryExternalFieldsTest` and `InventoryResidentAccessorShapeTest` check
untransformed fields and accessor descriptors. Separate probes load selected
compiled interfaces with real named-host jars. The Forge enchantment probe
requires an active FML loading list. The isolated NeoForge check models the
GAME → SERVICE → MC-BOOTSTRAP module chain.

Atomicity assertions apply to explicit snapshots, not to native sweeps across ticks.

### Publication and client state

| Test | What it checks |
| --- | --- |
| `InventoryAuthorityOrderTest`, `InventoryPublicationIntegrationTest` | Check the order of creation and publication, when each recipient can use a baseline and when an old row becomes ineligible. Failure after commit cannot create a second marker. |
| `InventoryBudgetDelayIntegrationTest`, `InventorySyncPublisherTest` | Follow queued work through memory pressure, refusal by the transport and retry. Retained work can reach delivery without repeating content reads. |
| `InventoryReconfigurationTest` | After a lower display allowance takes effect, the client gets a new baseline with less detail. Stripping display data does not change exact identity. |
| `ClientInventoryV2Test`, `InventoryClientStoreTest`, `ClientInventoryTest` | Check that the request uses the captured face. Reject stale epochs and baselines, wait for distinct parts and clear state on removal. |
| `ClientPingRuntimeContentReceiptTest` | Receives a Tracking update while extra rows are hidden, restores the line limit and compares the updated HUD count with the unchanged creation message. |
| `SpatialInventoryRowDisplayTest`, `SpatialInventoryLayoutTest`, `NativeSelectorContentTest` | Inspect the row data passed from preparation to painting, including the owned count-one icon stack, measured dimensions and selectable reference. |

These CPU checks do not verify the pixels of the selector icon.

### Failure diagnostic seams

| Test | Failure and observation |
| --- | --- |
| `InventoryCaptureDiagnosticsTest`, `InventoryRuntimeSourceDiagnosticsTest` | Distinguish provider limits from an absent source or a thrown failure. Check the stage and reason without disclosing the payload or probing again. |
| `InventorySourceUnavailableExceptionTest`, `InventoryMinecraftDiagnosticsTest` | Check when failure context is evaluated and distinguish expected denials from unexpected capture exceptions. |
| `InventoryContainerReadsTest`, loader `PlatformInventoryDiagnosticsTest` | Pending loot or a denied gate can prevent a read. A throwing lookup reports its cause without an additional query. |
| `InventoryCertifiedFailureDiagnosticsTest` | An attempted prefix still costs work when the page fails. Revoking one owner's access can retire that association while authorized peers keep their paid progress. |
| `InventoryItemFailureDiagnosticsTest`, `InventoryFluidFreezerTest`, `ClientItemDisplayOpaqueComponentsTest` | Separate typed refusals from display fallback. Check which identity and amount survive and which callbacks must not run. |
| `InventoryBackendDiagnosticsTest`, `ClientInventoryDiagnosticsTest` | Distinguish failed preflight for opening and selecting. A server `READY` report can precede client assembly. A failed close notification leaves a successful selection committed. |
| `InventoryFluidRouteDiagnosticsTest`, `InventoryFluidWorldTest` | Check when routes report independently and when repeated reports are suppressed. A failed external close before handoff releases source metadata. |
| `InventorySyncPublisherTest`, `InventoryAuthorityOrderTest` | A failed send can retry the same immutable packet. A reported publication failure after commit leaves the creation outcome accepted without repeating the create. |

### Tracking projection

`InventoryTrackingRendererTest` builds lines from received data. It checks
explicit zero against unknown, status and grey flags, and line bounds in eight
locales. Inputs include quantities beyond double precision and `Long.MAX_VALUE`.

`InventoryTrackingPreparationDiagnosticsTest` checks that a failed marker
does not suppress its neighbors and a failed frame does not reuse previous
annotations. It also checks which details the diagnostic profile discloses.
With only a sibling supplying rows, the fixture fails distance sampling twice.
The first successful retry logs one recovery at `DEEP` for the primary
marker's position, not for the sibling's rows.

`InventoryTrackingRendererDiagnosticsTest` uses recording graphics. A failed
width measurement leaves a blank slot without moving the next row. If every
measurement fails after a layout error, recovery waits until the fixture
records both a label and its background. An empty marker list clears the
pending report. Submission and cleanup failures each produce one report with
the original exception.

These checks inspect CPU text and drawing calls, not pixels. See
[rendering verification](rendering.md).

## Logical container quotas and scan sharing

| Target | Inputs and observations |
| --- | --- |
| Double chest | `CompositeTargetQuotaTest` and `DoubleChestGroupingSafetyTest` compare opposite hits. Sharing a quota does not merge Preview bindings or authorize a locked, loot-backed or unavailable half. |
| Tank | `InventoryFluidRuntimeTest` charges different members to one logical quota but reads each with its original owner and face. |
| Vault, exact binding | In `CreateVaultComposedSharingTest`, two compatible early Tracking consumers share one sweep of 900 getters. Changing owner or face requires two sweeps. A late Preview can share a replacement round, not the earlier one. |

The synthetic Preview cases use different `PreviewSubject` UUIDs with one
input owner. They model separate quota subjects, not two players. See
[Create topology](integrations.md#vault-topology-grouping-and-presentation)
and the certified cases below.

## Certified Tracking pool and publication coverage

See the [pool contract](../../architecture/presentation/inventory.md#certified-tracking-observation-pools)
and [publication authority](../../architecture/presentation/inventory.md#publication-authority-and-progress).

| Test | Inputs and observations |
| --- | --- |
| `InventoryCertifiedReadTest`, `InventoryCertifiedVaultTest` | Compare ordered addresses and current authority for chests, trapped chests and segmented Vaults. Headless native fixtures simulate partner unload, replacement and revocation inside callbacks. |
| `InventoryPooledRuntimeTest` | A retry replays the paid prefix without retaining a failed page. Changing partitions can seal a round while existing consumers continue. Slow peers can adopt successor rounds and release their references. |
| `InventoryPooledChestRuntimeTest`, `InventoryPooledVaultRuntimeTest` | Count physical reads and replay against native chest and segmented Vault sources. See [delay diagnostics](shared-sources.md#certified-pool-delay-diagnostics). |
| `InventoryPublicationAuthorizationTest`, `InventoryPublicationReservationTest` | Each recipient needs its own proof and ticket. An older admitted update cannot borrow proof from a newer offer. Revocation can prevent a handoff even after measurement. |
| `InventoryPublicationReviewTest`, `InventoryPreviewFailurePublicationTest` | Revoke access between handoffs and compare retirement, repair and replay. Separate Preview and Tracking rounds distinguish failure of shared proof from failure of an independent observation. |

`InventoryPooledBackendTest` and `InventoryPooledVaultBackendTest` send encoded
results from native sources to headless clients. Each fixture creates four
Tracking markers: two owners each use the north and south faces. The tests
count physical visits until every client has a complete result.

| What separates the groups | Double chest or trapped double chest | Vault |
| --- | ---: | ---: |
| Both owner and face | 216 | 3,600 |
| Owner only or face only | 108 | 1,800 |
| Neither | 54 | 900 |

These are Tracking visit counts for groups admitted under raised allowances
and altered cadences. The tests exercise finite schedules, not live throughput
or a guarantee of progress under every budget.

### Certified active-prefix and 1620-slot coverage

`InventoryActiveJoinTest` staggers consumer arrivals. A late join can replay
the paid prefix of a compatible active round. A policy change can seal that
round against new arrivals. Completed rounds do not accept new consumers.

`CertifiedVault1620BackendTest` connects the backend, publisher, wire codecs
and client to 81 native handlers with 20 slots each. The supplied scenario
profile and normalized defaults are separate inputs.

- Compatible sequences starting with partial Previews share one initial round
  of 1,620 visits and finish four replacement rounds before expiry.
- After a mutation, an already read slot contributes its old value and an
  unread slot contributes the new one. The Preview seed is not added again.
- If the metadata budget defers the join, the selection still commits
  synchronously and Tracking starts a fresh round.

### Open Preview and recurring Tracking lifetime

`InventoryActiveJoinTest` and `InventoryPooledBackendTest` keep a one-shot
Preview open while Tracking peers complete repeated sweeps. The settled
Preview does not restart. A slow tracker retains access to its successor.
The encoded double-chest cases compare the smallest validated physical
allowance with a stricter three-slot limit injected directly into the runtime.

These checks concern request lifetime. They do not exercise the
[inventory list interaction](interaction.md#inventory-list-gestures-and-navigation).

### Terminal Preview evidence and active demand

`InventoryPooledBackendTest` changes the contents after Preview reaches a
category limit. A terminal Preview can retain an incomplete journal without
making that prefix available to a new consumer. An active Tracking peer can
still support reuse. A peer with a paused audience cannot extend sharing to
another owner. The changed quantities distinguish replay from a fresh read.

`InventoryTerminalPreviewResetTest` exercises the client reset interface.
After a same-epoch reset, retry delivers `INVALID`, not `INCOMPLETE`, without
reading or validating the retired source again. The fixture distinguishes
three causes of deferral:

| What blocks `INVALID` | What the client can select at deferral |
| --- | --- |
| The transport refuses the data frame. | A separate `FAILED` notice with `SOURCE_UNAVAILABLE` has already made the partial rows unselectable. |
| A Preview frame and negotiation traffic leave too few bytes in the global Preview budget. | The old rows remain selectable. |
| The retained-memory ledger refuses registration of the terminal context. | The old rows remain selectable. |

`InventoryPreviewResetLifecycleTest` injects a control queue capacity of 256
and resets 91 sessions within the same epoch. Only the last session owns a
Preview. Byte pressure first defers `INVALID`. At reset, measured traffic
leaves more than one client's full byte allowance unused, but the earlier
sessions fill the queue. The client receives neither the replacement `OPENED`
nor `INVALID` on that tick. On retry, `OPENED` arrives before the retained
`INVALID`.

### Recipientless Tracking and successor continuity

In `InventoryPooledBackendTest`, two owners mark the same chest. Each is the
only recipient of their own marker. The fixture suspends one recipient before
or after a successor is granted. The other tracker can advance, and the
suspended tracker can resume when eligible again. A tracker that is still
authorized but waiting for its next period adopts a completed successor
without another physical sweep.

The fixture varies whether a recipient knows the marker. This differs from
revoking the owner's source access or changing a grant frozen at creation.

## Native incremental sweep coverage

The [native read contract](../../architecture/presentation/inventory.md#native-incremental-reads)
and [D0013](../../decisions/D0013-native-incremental-inventory-sweeps.md) explain
why these mixed-time sweeps differ from explicit detached snapshots.

`InventoryCatalogNativeReadWiringTest` uses the production source, freezer and
journal with three distinct inputs:

| Input | Observation |
| --- | --- |
| 540 or 900 native slots with blanks and large `long` amounts | With default memory, 7 physical visits per tick and 11 logical slots per client period, a slower peer replays the paid prefix. Each consumer still pays for logical progress. Mutations in unread slots affect the result. |
| A display larger than 20 KiB with raised display and frame allowances | A replay grant one byte short of the required scratch space defers without moving the cursor. A separate case with insufficient work also defers. Retry needs no second source read. |
| A 4,096-slot container | A short construction grant stops before resolution. The exact grant admits the mapping without reading contents. The fixture checks ownership and cleanup on failure and close. |

`InventoryPublicationIntegrationTest` and the native wiring test follow
encoded frames through partial Preview, fresh Tracking and repair. They check
retained totals, a genuinely empty view, trailing blanks and incomplete or
invalid observations. Explicit atomic snapshots and generic eventual sweeps
with empty or missing results are separate comparison inputs.

| Test | What it checks |
| --- | --- |
| `InventoryStepTest`, `InventorySlotJournalTest` | Detached pages retain absolute positions, blank slots and exact amounts. Journal growth has a separate cost. |
| `InventoryCatalogAdmissionTest`, `InventorySourceRetentionTest` | Refusal leaves earlier work paid. Retained source mappings have an owner and a charge distinct from scratch. |
| `InventoryValidationAdmissionTest`, `InventoryProbeAttemptTest` | Check costs without callbacks, admission before resolution and release of unused attempts. A new preparation must recheck the source. |
| `CreateVaultInventoryAccessTest`, `InventoryBackendLifecycleTest` | Reusing a descriptor still requires checks for replacement. Closing or restarting a request cannot revive retired work. |
| `InventorySyncPublisherTest` | Checks multipart delivery and corrective replay without letting a later offer rewrite an admitted baseline. |

`InventoryItemDiscoveryAdmissionTest` admits a 1,024-member `ITEM` layout with
128 MiB. This is not evidence for that layout at lower default memory. The
separate 1,024-member `FLUID` shape does not test `ITEM` admission. These
fixtures count visits, grants and deterministic ticks, not elapsed game time.

## Vault tracking performance tests

See the [metadata accounting](../../architecture/presentation/inventory.md#source-metadata-and-validation-accounting)
and [scratch and retained-capacity](../../architecture/presentation/inventory.md#scratch-journals-and-retained-capacity)
contracts. The 900-slot and 1,620-slot fixtures use different source routes,
allowances and handlers. Their timings are not a like-for-like comparison.

### Deterministic construction, authority and scratch coverage

`CreateVaultTrackingPerformanceTest` runs the segmented NeoForge provider and
common runtime over a legal Vault with 45 members and 20 slots each. It uses
headless authority callbacks and a test service for resident items. Pagination
reads each slot once and completes once. Admission and idle probes call no
content getters. Redistributing slots tests whether the old mapping is rejected
and its resources released.

| Test | Inputs and observations |
| --- | --- |
| `InventoryResidentDiscoveryTest`, `PlatformInventoryScopeFactoryTest`, `InventoryResidentScopeFactoryTest` | Check when the resident service is discovered, when a fresh scope is built and which member checks still run if the provider declines the scope. |
| `InventoryInPlaceSourceContractTest`, `VaultInPlaceAccessContractTest` | Change a lock, member, handler or route while retaining the old mapping. Equal size alone cannot authorize a read. |
| `VaultCurrentSourceValidationTest` | Compares an exact validation allowance with insufficient work. Refusal before admission runs no callbacks. A failed admitted attempt still costs work. |
| `InventoryCanonicalWriterTest`, `InventoryDisplayWriterTest` | Compare bounded output with independent byte or display expectations. The tests check growth and refusal at the applicable cap. |
| `InventoryEncodingCostOracleTest`, `InventoryScratchAllocationTest` | Compare cost estimates with independent encoding inputs. A short scratch allowance can stop allocation before callbacks. |

### Prepared 900-slot work comparison

`CreateVaultTrackingPerformanceTest#recordRepresentativeBeforeOrAfterCostsWithoutTimingAssertions`
uses a **noncertified forwarding handler** with 900 slots. It raises memory,
display and frame allowances. For empty, repeated and mixed contents, the
harness measures four windows:

1. Admission in a fresh runtime.
2. The second page of 32 slots, after preparing the first.
3. A prepared sweep, including page and ledger work.
4. An idle check of retained evidence.

One pass counts getters, validations, factory calls and completions. Another
samples bytes allocated on the current thread with `ThreadMXBean` and elapsed
time with `System.nanoTime`. Both exclude setup and close. Elapsed time has
no pass threshold.

### Certified 1620-slot baseline and measurement boundary

`CertifiedVault1620BaselineTest` uses 81 exact native `ItemStackHandler`
instances with 20 slots each. The ledger and contiguous committed addresses
account for each slot exactly once. The test checks one completion and clean
close using recording substitutes for the world, authority and resident service.

| Profile | Input |
| --- | --- |
| `Profile.INCIDENT` | The supplied settings must survive validation unchanged. They include 16 MiB of pending memory and both partition switches off. |
| `Profile.DEFAULTS` | The fixture separately exercises normalized defaults. |

`CertifiedVaultReflectionBaselineTest` uses a different fixture. It executes
methods from the Create archive with isolated ancestor classes and a stand-in
world. It measures metadata only, not a content sweep.

### Fixed metadata and coordinated-validation coverage

`CreateVaultMetadataPortTest` and `InventoryVaultMetadataCostTest` compare cold
and warm acquisition. Reusing fixed metadata does not remove the cost of
validating the current route.

`InventoryCoordinatedVaultReadTest` and `InventoryCoordinatedCostTest` follow
one operation through validation and handoff. They replace a handler, deny
access or reenter a read. The fixtures check which stages run, what failed
pages cost and who retains the operation and its cost profile.

### Certified validation measurements

`CertifiedVaultReflectionBaselineTest#actualArchiveGetterBodiesRetainOwnersAndNativeInventoryThroughProductionMinecraftMemberReflection`
runs 32 metadata validations and counts dynamic load, entity and state lookups.

`CertifiedVault1620BaselineTest#recordCertifiedBeforeAfterRawCountersAndCurrentThreadAllocationWithoutTimingThresholds`
uses both profiles and three content mixes. It measures fresh admission, the
second 32-slot page, a prepared sweep and idle validation. As in the 900-slot
harness, one pass counts work and another samples allocation and elapsed time.
Neither includes setup or close.

The fixture infers common checks and provider matches only on successful paths.
It does not instrument the exact native handler's getters or impose a timing
threshold.

## Preview-seeded tracking coverage

`InventoryCatalogNativeReadWiringTest` changes a slot after Preview reads it
but before selection. Creating the marker uses the [Preview seed](../../architecture/presentation/inventory.md#selected-preview-bootstrap)
without calling the getter again. A fresh observation replaces the provisional
quantity even if the number is unchanged. Other cases supply a different
positive amount or prove absence in a complete scan.

| Test | Inputs and observations |
| --- | --- |
| `InventoryBackendTest`, `InventoryAuthorityOrderTest` | A selected Preview value can seed one committed create. Replaying the outcome does not repeat admission or creation. |
| `InventoryPatchIdentityFlowTest`, `SableInventoryHandoffTest` | A raw patch key cannot replace a request's opaque reference. A changed external binding cannot inherit another request's selection. |
| `InventoryBootstrapPublicationTest` | Controls Basic admission per recipient and checks retry after memory or transport refusal. Lowering the display cap can strip detail without losing the quantity. With out-of-order delivery, a completion notice cannot replace a missing baseline part. |

For seed retirement, `InventoryBootstrapPublicationTest` rebases the publisher
and sets `INVALID` directly. It supplies scan results rather than testing
[source proof validation](#certified-tracking-pool-and-publication-coverage).
After `INVALID`, the publisher rejects an attempt to republish the old seed.
If the seed never arrived, the client has no entry. Otherwise it keeps the
quantity as grey history even after an `UPDATING` notice. When the fixture
supplies a complete fresh scan, the client accepts zero and clears the grey flag.

In the multipart case, the fixture delivers only the part containing a second
key before invalidation. The client retains just the seed as grey history
through the first recovery part. Only after both recovery parts arrive does
the client report `READY` with both keys.

The 540- and 900-slot fixtures start an independent sweep. They do not exercise
[certified replay of an active prefix](#certified-active-prefix-and-1620-slot-coverage).

### Creation snapshot server coverage

| Test | Inputs and observations |
| --- | --- |
| `InventoryBackendTest`, `InventoryAuthorityOrderTest` | Check which exact or folded quantity the committed selection retains and when the server publishes it. |
| `InventoryCreationPublicationTest` | A physical sweep alone cannot prove completion. The test checks handoff of the entire current cumulative Preview result and settlement of the initial reservation. |
| `InventoryInitialPayloadTest` | Compares the planned Basic size with encoded bytes, including nested annotations and UTF text. |
| `InventoryInitialRetryPagingTest`, `InventoryBudgetDelayIntegrationTest` | Check that retry pages advance past blocked work and release obsolete entries. Memory delay differs from source failure. |

`InventoryProductionPolicyTest` compares immediate delivery with a recipient
whose first `HELLO` comes after Tracking has changed the quantity. The first
message for that recipient still carries the creation quantity. Separate cases
change the source or route and refuse admission for `ITEM` and `FLUID`.

For both lanes, the test records a `CREATED` handoff to a denied recipient
with the initial inventory content suppressed. In the removal cases, the
denied recipient comes first. The fixture removes the marker or its sidecar
after the server admits and encodes that packet but before handoff. It sets
the memory cap to zero so later recipients cannot obtain a new envelope.

| Removal | `CREATED` handoffs |
| --- | --- |
| Canonical marker and sidecar | No recipient receives the packet, even through ordinary delivery. |
| Sidecar only | The owner and peer still receive the packet through fallback. The first recipient does not. |

See [client receipt/chat coverage](presentation.md#immediate-inventory-creation-snapshot-coverage).

### Client creation admission capacity

`ClientInventoryCreationCapacityTest` fills the metadata channel with decoded
receipts while Tracking channels stay inactive. At capacity, a replacement
on the other half of the same logical double chest can use the slot it frees.
The fixture checks `long` creation quantities, stale and ineligible duplicates
and the capacity released on expiry.

## Patch-only identity and display coverage

See the [item variant contract](../../architecture/presentation/inventory.md#item-variants-and-component-fallback)
and [D0012](../../decisions/D0012-explicit-patch-identity-and-display.md).

| Test | Inputs and observations |
| --- | --- |
| `InventoryPatchesTest`, `InventoryPatchIdentityTest` | Compare explicit additions, removals and nested patches with the native persistent form. Inherited defaults do not become explicit entries. |
| `InventoryItemCodecTest`, `InventoryComponentFidelityTest` | Compare encoded types, list order and nested data. Different bytes with a colliding digest cannot establish equal identity. |
| `InventoryVanillaComponentCoverageTest`, `VanillaInventorySourceTest` | Exercise native item inputs, including the persistent representation of `PROFILE` properties. |
| `InventoryRegistryContextGuardTest`, `InventoryGenericComponentCompatibilityTest` | Check the registry context before callbacks. An unfamiliar registered codec can still supply an exact persistent identity. |
| `InventoryComponentBoundsTest`, `InventoryCatalogAdmissionTest` | Check tree and collision bounds and which work remains charged when the next copy or catalogue operation is refused. |
| `InventoryItemFrontGuardTest` | The unknown component here is **unregistered**. Its refusal before codec invocation is not evidence that an unfamiliar registered codec fails. |
| `InventoryItemDisplayProjectionTest`, `InventoryItemUnavailableDisplayTest` | Lowering the display cap preserves identity. A size-only fallback to the default icon differs from unavailable display data. |
| `InventoryDisplayWriterTest`, `InventoryS2CPacketTest` | Check sparse patches over defaults, removal markers and representative encoded sizes. |
| `ClientItemDisplayTest`, `ClientItemDisplayOpaqueComponentsTest` | Check ownership of explicit values and inheritance of local defaults. Unsupported additions cannot invoke arbitrary component callbacks. |
| `ClientDisplayTextTest` | Tests parser and text bounds, including repeated translation arguments and stale cached inputs. |

The backend flow starts from frozen keys. The corresponding publisher budget
fixture starts from values already projected for display. The latter does not
measure the work needed to produce that projection.

The isolated `OwoDerivedComponentMapProbe` constructs a prototype manually
using a real map from NeoForge owo-lib `0.12.15.6-beta.1+1.21`. It compares
canonical identity and display for wrapped and bare native patches. Seeded
delegate values model the map after Mixin application, not a loader launch.

## Resynchronization and budget policy verification

| Test | Inputs and observations |
| --- | --- |
| `InventoryS2CPacketTest` | Checks offer bounds and rejects invalid budget and period combinations rather than substituting defaults. |
| `InventoryBackendTest` | Changes the repair cooldown in an existing session. Compares a request just before the deadline with one at the deadline. |
| `ClientInventoryTest` | Buffers multipart data for an unknown baseline. Each deterministic case makes a different term dominate the waiting window and checks when the client requests repair. |
| `InventoryMemoryBudgetIntegrationTest`, `InventorySettingsTest` | Compare configurable caps with hard guards. Lowering a cap leaves earlier charges outstanding. Releasing those charges can let Preview and Tracking resume. |

The large tickets simulate accounting. They do not allocate the reported
amount of memory. See the
[budget contract](../../architecture/presentation/inventory.md#budgets-queues-and-memory)
and [configuration verification](configuration-ui.md#server-performance-contract-verification).

## Frozen recipient authorization and fluid provider trust coverage

| Question | Test and observation |
| --- | --- |
| Which session and recipient does the control affect? | `InventoryFrozenControlTest` checks the live session on `HELLO`. A same-epoch reset for one recipient does not rewrite another's state. |
| Is the grant valid and is there room for it? | `InventoryOpenedPacketTest` checks the lane mask on `OPENED`. `FrozenInitialAdmissionTest` rejects incompatible or over-capacity initials without treating a valid deny-all grant as malformed. |
| Does a changed policy affect an existing lane? | `InventoryProductionPolicyTest` keeps existing Preview and Tracking grants while a new `SELECT` resolves the new marker's authorization independently. |
| Who checks the members inside a fluid source? | `InventoryFluidWorldTest` compares sources with one and 108 members. Common target checks do not grow with internal membership. Unknown external root membership still prevents provider and content work. |

See [presentation authorization](presentation.md#frozen-recipient-content-authorization-coverage)
and the [fluid provider boundary](../../architecture/presentation/inventory.md#fluid-provider-trust-and-validation-exceptions).

## Idle source health scheduling coverage

`InventoryIdleHealthSchedulingTest` counts backend and runtime callbacks.
Completed Preview and waiting Tracking use their own periods. A deferred probe
remains overdue, and a live period change can move the next check. The fixture
also checks that invalid sources still get recovery attempts and that final
handoff validates the source even when no idle probe runs. See the
[scheduling contract](../../architecture/presentation/inventory.md#idle-source-health-scheduling).

## Lane policy hint refresh verification

`InventoryPolicyFrozenDemandRegressionTest` counts permission callbacks. A
change inside the same provider can leave the cached hint stale, but a new
open or create checks current authority. Replacing the provider refreshes the
hint. Retrying after budget refusal does not repeat the permission check.

`InventoryProductionPolicyTest` checks the order of the first offer and hint,
retry after deferred delivery and rejection of late work from a retired
session. See the
[hint contract](../../architecture/presentation/inventory.md#lane-policy-hint-and-refresh).

## Resident scope and certified mapping boundary verification

Common and loader `ResidentScopeReadBoundaryTest` cases check current authority
at lookup and during callbacks. On Forge and NeoForge,
`ResidentScopeReadBoundaryLoaderTest` revokes authority in the last callback
of a real native wrapper and checks that the content read never runs.

`CertifiedChestFrozenMappingTest` changes the input mapping after certification.
The saved order stays fixed, but the read still depends on live chest identity
and authority.

## Immutable publication work reuse verification

`CutWorkReuseTest` reuses a detached fragment across projections and rejects
values tagged for another lane. `InventoryChecksumsTest` compares results with
independent vectors for each lane.

`InventorySyncPublisherTest` records two failed handoffs of the same immutable
packet object. The byte charge totals twice the packet's encoded size. The
test does not compare two encodings byte for byte. A separate multipart case
counts hashing work per cut. After a failed send and a newer offer, every
part still carries the admitted cut's checksum. Evidence of delivery stays
separate from the latest offer.

`InventoryFanoutEncodingReuseTest` counts one encoding for two identical
projections and a separate encoding when the projections differ. Each
recipient still needs independent proof, admission and session state. These
counts apply within one operation. See the
[sync contract](../../architecture/presentation/shared_sources.md#sync-publication).

## Performance monitoring tests

The tests distinguish [what the monitor measures](../../architecture/presentation/inventory.md#performance-monitoring)
from [what the HUD projects](../../architecture/presentation/inventory.md#hud-projection-and-presentation).
See [monitor controls](../../UI/settings-screen.md#performance-monitor-controls),
[remote telemetry authority](../../architecture/authority/server-config.md#remote-performance-telemetry)
and [configuration verification](configuration-ui.md#performance-monitor-coverage)
for settings and access.

### Monitor core

| Test | Inputs and observations |
| --- | --- |
| `MonitorSchemaTest` | Checks selector identity, scope and units. Missing fields stay unknown. Shared work cannot be assigned to an invented lane. |
| `MonitorAccumulatorTest` | Advances a rolling window through invalidation, saturation and expiry. Old peaks leave the window, and a reset clears pending events and retained samples. |
| `MonitorDemandTest` | Compares summary and detail selections. Local-only selections request no remote statistics. Demand is distinct from collection. |

### Monitor integration

These tests drive production paths headlessly with recording transports,
controlled clocks or client models and painters.

| Test | Inputs and observations |
| --- | --- |
| `InventoryMonitorBackendTest`, `InventoryMonitorPublisherTest` | Compare enabled and disabled collection, including nested work. Inventory frames and charges stay the same. Enabling collection does not replay earlier work. |
| `InventoryMonitorSharedTest`, `InventoryMonitorIntegrationTest` | Check which counters own shared work. Varying the number of telemetry subscribers leaves collection and the inventory audience unchanged. |
| `ClientInventoryMonitorTest`, `ClientPingRuntimeMonitorTest` | Apply packets to the production store and time preparation separately from drawing. Local measurements do not require server telemetry. |
| `ClientMonitorCollectorTest`, `ClientMonitorStateTest` | Exercise nested measurements, stale samples and changes to collection, connection or demand. Old callbacks cannot populate a new generation. |
| `MonitorDisplayModelTest` | Separates local and remote values in the projected groups. Unavailable remote states cannot supply numbers. |
| `InventoryMonitorPacketsTest`, loader `InventoryMonitorPayloadRegistrationTest` | Check wire layouts and registered payload directions. Fabric and NeoForge also exercise handler dispatch in `InventoryMonitorDispatchTest`. |
| `ServerMonitorServiceTest` | Respawn keeps the same listener and subscription but uses the current player's permission. A replacement connection cannot inherit the subscription. |

### Timing attribution

`InventoryMonitorAttributionTest` advances an injected clock inside callbacks.
It checks which lane receives elapsed time when intervals overlap or request
handling nests inside selection and publication. Closing a Preview source
contributes to its tick work. If nesting exceeds the bound, the affected
timing is omitted rather than reported as a partial total.

### Allocation and clock checks

| Disabled path | Checked-in tests that assert zero calls to the injected clock |
| --- | --- |
| Accumulator and client collector | `MonitorAccumulatorTest`, `ClientMonitorCollectorTest` |
| Server operations | `InventoryMonitorBackendTest` |
| Client packet handling, preparation and draw entry | `ClientInventoryMonitorTest`, `ClientPingRuntimeMonitorTest` |

`InventoryS2CPacketTest#measurementAllocatesNoDisplaySizedBuffersAndWorkspaceScalesWithActualPacket`
asserts zero bytes allocated on the current thread while repeatedly sizing a
warmed packet. It does not measure the monitor API.

A separate, isolated probe compares current-thread allocation in loops over
the primitive monitor API with collection disabled and enabled. It excludes
setup, reset, configuration, scalar wrappers and sample publication. The
checked-in clock assertions are not allocation measurements.

### Monitor queue/publication/read accounting verification

| Test | Inputs and observations |
| --- | --- |
| `InventoryMonitorPublisherTest` | A recording transport accepts, refuses or leaves handoff unobserved. The fixture checks pending and admitted queue counts even when a send callback cancels work. An unknown byte count is not zero. |
| `InventoryMonitorReadAttemptsTest` | Counts paid native, legacy and selection attempts across failures, nested calls and ledger changes. A failed getter can cost work even when it returns no usable value. |
| `InventoryMonitorSharedTest` | A failed certified page can incur charges even when it commits nothing. Replaying the paid prefix adds no physical charge. Only newly read slots count again. |

### HUD UX coverage

`MonitorNumberFormatTest` compares number and byte formatting at rounding and
unit boundaries, including the limits of signed `long` values.
`MonitorHudLabelsLocalizationTest` checks compact labels and format signatures
across eight bundled resources.

| Test | What it observes |
| --- | --- |
| `InventoryMonitorHudTest` | A computed viewport and a recording painter expose row positions relative to the top-left margin. |
| `InventoryMonitorHudCacheTest`, `InventoryMonitorHudStateTest` | Check when a cached layout becomes invalid and which graphics state is restored after drawing or failure. |
| `InventoryMonitorHudAbiTest` | Inspects the hook and the order of rendering calls. Loader transformer smoke checks also inspect bytecode. See [focused harnesses](build-checks.md#focused-test-harnesses). |
| `InventoryMonitorPreparationDiagnosticsTest` | A failed layout invalidates prepared data. A successful retry can report recovery. |
| `InventoryMonitorHudDiagnosticsTest` | A recording painter fails during text submission, flush or scissor cleanup. The test checks the original stage and the order of additional cleanup failures. |

These checks inspect strings, bytecode, state and drawing calls. They do not
show the monitor on a live HUD.

### Stable semantic HUD wrapping coverage

`MonitorDisplayModelTest` checks the fixed breaks between groups.
`MonitorHudLabelsLocalizationTest` checks the localized label inputs.
At narrow widths, `InventoryMonitorHudTest` follows wrapped CJK and Latin
text through the headless paint loop and records the submitted rows.

### Stable HUD reservoir UX coverage

`MonitorDisplayModelTest` and `MonitorLayoutStateTest` vary missing fields,
controls and session state. They check which fields show `N/A`, when a shorter
group keeps its previous height as blank rows and when a reset releases that
space.

`InventoryMonitorHudPreparationTest` and `InventoryMonitorHudTest` compare
each row's measured width with its background and placement. A reserved blank
occupies space without submitting text or a background.
`InventoryMonitorHudAbiTest` checks that backgrounds precede text.
`InventoryMonitorHudStateTest` checks state restoration, and
`InventoryMonitorHudCacheTest` distinguishes a resource reload from reuse
of the same layout, even within one locale.

## Current preview retry, typed outcome and tracking feedback coverage

| Test | Inputs and observations |
| --- | --- |
| `InventoryPreviewLifecycleTest` | Distinguishes terminal loss from a retryable stall. A stopped attempt can retain partial rows or a working sibling lane without letting late data or a renewed grant restart its watchdog. |
| `NativeSelectorContentTest`, `InventoryDispatchIntegrationTest` | Exercise cancellation and dispatch through the selector. A matching rejection produces feedback once, even if the send also throws. |
| `InventoryFailurePacketsTest`, `InventoryFailureReasonTest` | Check reason IDs, independent control and progress revisions and rejection of missing or invalid fields. |
| `InventoryDecisionTest` | Checks which values, reasons and effects belong to each outcome and rejects incomplete combinations. |
| `InventoryBackendLifecycleTest`, `InventoryBackendTest` | Check typed outcomes under control queue or retained-memory pressure. Retrying delivery does not repeat admission or marker creation. |
| `MinecraftLocalErrorSinkTest`, `InventoryFailureLocalizationTest` | Inspect the composed feedback and the localized reasons in each bundled resource, not the chat overlay. |
| `InventoryDiagnosticsTest`, `DiagnosticPolicyTest` | Check which profiles admit a report and when detail is evaluated. A failed detail supplier leaves the summary intact. |
| `InventoryProviderLimitsTest`, `InventoryWireLimitDiagnosticsTest` | Distinguish typed capacity failures from ordinary corruption, including truncated input. |
| `InventoryRuntimeScaleTest`, `InventoryMemoryBudgetIntegrationTest` | Vary independent limits and check that a single-use grant cannot be spent twice. A lower memory cap can defer both Preview and Tracking before source callbacks. |
| `InventorySyncPublisherTest`, `MultiVaultPipelineTest` | Check charges on replacement and retirement. In a separate workload, a third Vault can open before or after two continuous Tracking scans and all three can finish. |

`InventoryPreviewResetLifecycleTest` sends `CLOSE` in the original `OPEN`
view before the client receives a same-epoch reset. Whether the server has
already rebuilt its view or does so on receipt, only the matching request in
the same session closes. A late replacement `OPENED` cannot reopen it. The
fixture varies the connection, both epochs and the request ID. The server
also rejects a future-view `CLOSE` and old-view `OPEN` and `SELECT`.

For a pending `OPEN_REJECTED`, `InventoryBackendLifecycleTest` matches an
old-view `CLOSE` against the original `OPEN` view, not the reply's new view.
For an `OPEN` in view 1, a `CLOSE` in view 0 leaves the refusal pending for
delivery in view 2. For an `OPEN` in view 2, a `CLOSE` in view 2 cancels the
refusal after the server advances to view 3.
See the [session rules](../../architecture/network/protocol.md#establishing-the-inventory-session)
for how the original input view also applies to a pending `OPENED`.

`InventoryBackendTest` retries a committed `SELECTED` in the same view after
transport failure without creating another marker. The server does not send
a deferred `REJECT` after disconnect or a same-epoch view rebuild. Repeating
`SELECT` in the rebuilt view does not replay that rejection. The
[selection protocol](../../architecture/network/protocol.md#selecting-an-entry-and-receiving-the-outcome)
specifies when a committed `SELECTED` can replay across that rebuild.

See [configuration tests](configuration-ui.md#inventory-and-spatial-selector-configuration)
for ranges and persistence.

### Minimum-budget delivery

`InventoryMinimumBudgetServiceabilityTest` combines minimum finite memory and
bandwidth with maximum display and frame settings. A single native entry with
a 128 KiB display reaches the production catalogue, backend and publisher.
The fixture uses a recording transport and decodes the frames on the client.

1. The completed Preview retains exact identity and the expected display size.
2. Selection creates one marker. The test constructs and round-trips the
   initial from the backend's creation snapshot and checks the client amount.
3. A Tracking stream changes the count. Resynchronization advances the
   baseline, keeps the new count and does not create another marker.

This checks the decoded receipt, not chat delivery or a live connection.
