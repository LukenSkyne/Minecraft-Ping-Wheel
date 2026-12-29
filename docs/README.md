# Documentation Guide

This guide helps you find the page that defines a behavior, a precise rule or a
design reason. Most changes need only a few documents. The documents describe
the existing Minecraft 1.21.1 product and its confirmed boundaries. They are not
a proposal to reimplement it.

- New to the project? Start with the [repository README](../README.md) for
  orientation and the
  [geometry-pipeline overview](architecture/geometry/geometry-pipeline.md) to
  see how the system fits together.
- To change behavior or find its exact rules, locate your task under
  [Select documents by task](#select-documents-by-task).
- To understand why a boundary or design exists, read a
  [decision record](#decision-records).
- To check tests, coverage or known gaps, see
  [Testing and verification](testing/verification/README.md).

## Visual guides

| Topic | Diagrams and examples |
| --- | --- |
| Aiming and input | [Aiming through a gap](architecture/picking/local_geometry.md) · [Entering a submenu](architecture/picking/wheel.md#headless-spatial-menu-model) · [Turning into a row menu](architecture/picking/wheel.md#moving-toward-back-or-forward) · [Releasing the ping key](architecture/picking/capture.md#baseline-release-and-actual-wheel-opening) |
| Sending a ping | [When the client can send](architecture/presentation/presentation_snapshot.md#route-and-negotiated-session) · [Which rejection comes first](architecture/authority/target_validation.md#create-adjudication-order) |
| Receiving a marker | [Why the chat and HUD counts can differ](architecture/presentation/inventory.md#creation-snapshot-receipt) · [What happens if a removal never arrives](architecture/markers/client-state.md#client-record-and-visual-state-transitions) |
| Drawing a marker | [Dropped-item HUD layout and fallbacks](architecture/rendering/hud_marker.md#on-screen-dropped-item-layout-and-fallbacks) · [Off-screen arrow placement](config/client.md#direction-indicator-safe-area) · [When an outline uses the block's shape](architecture/geometry/geometry-pipeline.md#pipeline-overview) |
| Server settings | [What closing the settings screen tells you about saving](architecture/config/changing-server-config.md#snapshot-request-and-correlation) |

## Document authority

| Document kind | Responsibility |
| --- | --- |
| [Repository README](../README.md) | Tracked public entry point for project orientation, the supported Minecraft version, loaders and build source sets, and install, build and verify commands. |
| Topic documents and focused architecture contracts below | Normative rules for their named subsystem across input, picking, identity, authority, configuration, geometry and rendering. |
| [Geometry-pipeline overview](architecture/geometry/geometry-pipeline.md) and decisions | Explanatory concepts, boundaries and rationale. These pages link to the normative contracts without replacing them. |
| [Testing and verification](testing/verification/README.md) | Test purposes and checks for each subsystem, build verification, and manual or integration scenarios. |

Each fact has one primary owner: the page responsible for updating it when it
changes. Keep detailed rules, counters, constants and failure cases on that
page. Other pages summarize only the interface their readers need and link to
the owner. A change that crosses several subsystems is not duplication, so
update every page that owns part of it. Integration pages own mod-specific
gates and behavior, while generic picking, geometry, lifecycle, security and
diagnostic rules stay with their topic owners. To review ownership, ask whether
changing one fact would require editing the same detail in more than one place.
If it would, move that detail to its primary owner. Short reminders and stable
interface summaries do not need to move.

Start with the repository README, this guide and the task table below. Read a
linked decision when you change the boundary or reasoning it explains. Routine
use of an unchanged contract does not require reading its decision record. Local
maintainer or agent files, when present, are supplementary execution guidance.
They are not prerequisites for the public documentation and do not define
product behavior. If documents conflict, report the conflict instead of
silently choosing one requirement or dropping the other.

## Select documents by task

Find the task closest to your change. The task column describes its scope. Start
with the primary owner, then follow the related references when the change
touches them.

### Overview and markers

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Understand the end-to-end data flow | [Architecture: geometry pipeline](architecture/geometry/geometry-pipeline.md) | Identity, capture, authority, presentation and geometry topics below |
| Change Target/Marker identity or lifecycle | [Target model](architecture/identity/target_model.md) | [Validation](architecture/authority/target_validation.md), [winner selection](architecture/authority/ping_winner.md), Sable |
| Change server marker creation, removal, expiry or audience lifetime | [Marker lifecycle](architecture/authority/marker_lifecycle.md) | [Target model](architecture/identity/target_model.md), validation and winner selection |
| Change client marker synchronization, display deadlines or fallback | [Client marker state](architecture/markers/client-state.md) | [Marker lifecycle](architecture/authority/marker_lifecycle.md), [client configuration](config/client.md), [presentation snapshot](architecture/presentation/presentation_snapshot.md) and [names and chat](architecture/rendering/names_chat.md) |
| Add an Easter egg or change when it plays, its localized cues or its effects | [Easter eggs](architecture/markers/easter-eggs.md) | [Debug controls](UI/settings-screen.md#easter-egg-controls), [marker lifetime](architecture/authority/marker_lifecycle.md#easter-egg-lifetime), [script IDs](architecture/network/protocol.md#what-created-installs), [HUD layout](architecture/rendering/hud_marker.md#easter-egg-line) and [verification](testing/verification/README.md#easter-eggs) |

### Presentation, inventory and shared sources

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Change how presentation snapshots are negotiated, which target fields and properties they include, the policy for each target type, or the adapters | [Presentation snapshot](architecture/presentation/presentation_snapshot.md) | [Network protocol](architecture/network/protocol.md), [security](architecture/security.md), [client marker state](architecture/markers/client-state.md), [client configuration](config/client.md), [server configuration](config/server.md) and the affected integration |
| Change how shared sources are accessed, how capture results are handled, how costs are accounted, or how sync publication works | [Shared source capture and sync](architecture/presentation/shared_sources.md) | [Presentation snapshot](architecture/presentation/presentation_snapshot.md), [network protocol](architecture/network/protocol.md), [server configuration](config/server.md), [testing and verification](testing/verification/shared-sources.md) |
| Change reuse of inventory metadata, coordinated resident validation, current-route revalidation or processing scratch | [Source metadata and validation accounting](architecture/presentation/inventory.md#source-metadata-and-validation-accounting) and [scratch, journals and retained capacity](architecture/presentation/inventory.md#scratch-journals-and-retained-capacity) | [Shared sources](architecture/presentation/shared_sources.md), [Create Vault](integrations/create.md#vault-inventory-provider), [D0015 — Metadata reuse and bounded scratch](decisions/D0015-inventory-metadata-reuse-and-scratch.md), [performance tests](testing/verification/inventory.md#vault-tracking-performance-tests) |
| Change certified active Preview/Tracking joins, pool partitions, transitions between round policies or publication authority | [Inventory pools](architecture/presentation/inventory.md#certified-tracking-observation-pools) | [Publication authority](architecture/presentation/inventory.md#publication-authority-and-progress), [D0017](decisions/D0017-certified-tracking-observation-pools.md), server configuration, configuration transaction, network protocol, settings UI, Create and [pool verification](testing/verification/inventory.md#certified-tracking-pool-and-publication-coverage) |
| Change how inventory Preview lists rows, retries or handles selection | [Preview](architecture/presentation/inventory.md#preview) | [Shared source capture and sync](architecture/presentation/shared_sources.md), [D0018 — Immediate creation snapshot receipt](decisions/D0018-immediate-creation-snapshot.md), [Create integration](integrations/create.md) |
| Change how inventory Tracking updates totals or reads slots over time | [Tracking](architecture/presentation/inventory.md#tracking) and [native incremental reads](architecture/presentation/inventory.md#native-incremental-reads) | [Marker lifecycle](architecture/authority/marker_lifecycle.md), [D0013 — Native incremental inventory sweeps](decisions/D0013-native-incremental-inventory-sweeps.md), [testing and verification](testing/verification/inventory.md) |
| Change how item variants are identified, counted or displayed | [Item variants and component fallback](architecture/presentation/inventory.md#item-variants-and-component-fallback) | [D0010 — Native persistent component codec trust](decisions/D0010-persistent-component-codec-trust.md), [D0011 — Display default inheritance](decisions/D0011-display-default-inheritance.md), [D0012 — Explicit-patch identity and display](decisions/D0012-explicit-patch-identity-and-display.md) |
| Change how fluid variants are identified, shown or counted | [Fluid variants and quantities](architecture/presentation/inventory.md#fluid-variants-and-quantities) | [Shared source capture and sync](architecture/presentation/shared_sources.md), [testing and verification](testing/verification/inventory.md#fluid-inventory-coverage) |
| Change when a scan can report zero | [Completed scans and repair](architecture/presentation/inventory.md#completed-scans-and-repair) | [Status presentation](architecture/presentation/inventory.md#status-presentation) |
| Change when variants are grouped as `All variants` | [Identity refusal and aggregate folding](architecture/presentation/inventory.md#identity-refusal-and-aggregate-folding) | [Item variants](architecture/presentation/inventory.md#item-variants-and-component-fallback) and [fluid variants](architecture/presentation/inventory.md#fluid-variants-and-quantities) |
| Change how inventory work is limited, queued or kept in memory | [Budgets, queues and memory](architecture/presentation/inventory.md#budgets-queues-and-memory) | [Server configuration](config/server.md#inventory-policy-object), [Shared source capture and sync](architecture/presentation/shared_sources.md) |
| Change which inventory source is tracked, when it becomes invalid or how it recovers | [Source identity, invalidation and recovery](architecture/presentation/inventory.md#source-identity-invalidation-and-recovery) | [D0008 — Inventory source recovery](decisions/D0008-inventory-source-recovery.md), [marker lifecycle](architecture/authority/marker_lifecycle.md), [Shared source capture and sync](architecture/presentation/shared_sources.md) |
| Change how recipients and content are authorized at create time, or how fluid targets are validated | [Frozen recipient content authorization](architecture/presentation/presentation_snapshot.md#frozen-recipient-content-authorization) | [Inventory authorization freeze points](architecture/presentation/inventory.md#receiver-authorization-freeze-points), [fluid provider trust](architecture/presentation/inventory.md#fluid-provider-trust-and-validation-exceptions), [D0019 — Provider trust and frozen recipient authorization](decisions/D0019-provider-trust-and-frozen-recipient-authorization.md), [verification](testing/verification/presentation.md#frozen-recipient-content-authorization-coverage) |

### Identity, input and selection

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Change Target Types, Ping Types, their priorities, defaults, keys or colors | [Catalogs](architecture/identity/catalogs.md) | Capture, names/chat and wheel |
| Change how a key press starts capture, how asynchronous capture completes, when the target locks, when the wheel becomes eligible to open, or when it actually opens | [Capture](architecture/picking/capture.md) | [Long-press timing](architecture/input/long-press.md), [Long-press compatibility](architecture/input/long-press-compatibility.md), [Double-click Danger](architecture/input/double-click-danger.md), [Selection policy](architecture/picking/selection_policy.md), [Wheel](architecture/picking/wheel.md) for selection after opening, [D0005 — Press-time capture](decisions/D0005-press-time-capture.md), [D0009 — Precise live candidate capture](decisions/D0009-precise-live-candidate-capture.md), local geometry, rate policy |
| Change Precise live candidate capture, its period, or which Precise leaves are enabled | [Precise live candidate capture](architecture/picking/capture.md#precise-live-candidate-capture) | [Wheel](architecture/picking/wheel.md#precise), [Range](architecture/picking/range.md#selector-candidate-supplements), [Selection policy](architecture/picking/selection_policy.md#raycast-use-and-blacklist-boundary), [Client configuration](config/client.md#spatial-selector-interaction), [D0009 — Precise live candidate capture](decisions/D0009-precise-live-candidate-capture.md), [verification](testing/verification/interaction.md#precise-live-candidate-capture) |
| Change long-press threshold and slice timing | [Long-press timing](architecture/input/long-press.md) | Capture, wheel, client configuration, and compatibility when enabled |
| Change compatibility for rapid clicks or deferred long presses | [Long-press compatibility](architecture/input/long-press-compatibility.md) | Capture, long-press timing, wheel, rate policy, and [verification](testing/verification/interaction.md#capture-wheel-and-cancellation) |
| Change the repeated short-press Danger gesture, its adjacent-press window or its angle tolerance | [Double-click Danger](architecture/input/double-click-danger.md) | [Capture](architecture/picking/capture.md), [catalogs](architecture/identity/catalogs.md), [client configuration](config/client.md), [configuration UI](UI/settings-screen.md), [long-press compatibility](architecture/input/long-press-compatibility.md), [D0005 — Press-time capture](decisions/D0005-press-time-capture.md) |
| Change target-selection toggles, block or fluid modes, or the entity-selection blacklist | [Selection policy](architecture/picking/selection_policy.md) | [Capture](architecture/picking/capture.md), Create raycast |
| Change exact entity picking or geometry ownership | [Local geometry picking](architecture/picking/local_geometry.md) | Create raycast integration and D0006 |
| Change client capture distance, the range of optional traces or server range acceptance | [Range](architecture/picking/range.md) | [Capture](architecture/picking/capture.md), [Target validation](architecture/authority/target_validation.md), server configuration and the affected integration |
| Change how an open wheel handles Ping, clicks, hover or cancellation | [Wheel controls](architecture/picking/wheel.md#opening-and-selection) | [Inventory buttons](architecture/picking/wheel.md#inventory-buttons), [binding conflicts](UI/ping-feedback.md#wheel-binding-conflict), capture, client config and validation |

### Authority, network, feedback and diagnostics

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Change how targets are accepted, checked for admissibility, or adjudicated for removal | [Target validation](architecture/authority/target_validation.md) | [Security](architecture/security.md), rate policy and identity |
| Change registered network ingress or how the client accepts packets | [Network protocol](architecture/network/protocol.md) | [Target validation](architecture/authority/target_validation.md), [presentation snapshot](architecture/presentation/presentation_snapshot.md), client marker state and compatibility |
| Change feedback for a locally invalid target or a server rejection | [Ping feedback](UI/ping-feedback.md) | [Target validation](architecture/authority/target_validation.md), rate policy and client configuration |
| Change which same-target ping is visible | [Ping winner](architecture/authority/ping_winner.md) | Identity, removal/expiry and external-target refresh |
| Change how trusted identity is established, how unauthorized requests are rejected, or how business failures are isolated | [Security](architecture/security.md) | Validation, [rate policy](architecture/config/rate-limit.md), [presentation snapshot](architecture/presentation/presentation_snapshot.md) and the affected provider/source contract |
| Change diagnostic profiles, severity, how reports are admitted, bounded exception detail, disclosure, self-fault output or logging-output isolation | [Diagnostics and logging](architecture/logging.md) | [Security](architecture/security.md), the affected domain's cadence and lifecycle contract, and [diagnostics evidence](testing/verification/integrations.md#shared-exception-diagnostics) |

### Configuration, settings and monitoring

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Change the complete client file and key catalogue, list syntax, locality, or format examples | [Client configuration](config/client.md) | Revisioning, capture, wheel, outline routing, geometry modes, and [presentation snapshot](architecture/presentation/presentation_snapshot.md) policy application |
| Change the persisted server file catalogue, fields, or examples | [Server configuration](config/server.md) | Range, rate policy, marker lifecycle, revisioning, and [presentation snapshot](architecture/presentation/presentation_snapshot.md) policy application |
| Change the client settings screen, its client and server scope and category workflow, the external file action, reset, or when the screen is exposed | [Configuration UI](UI/settings-screen.md) | Client configuration, server configuration, revisioning, and [verification](testing/verification/configuration-ui.md) |
| Change performance-monitor HUD behavior and appearance, grouping, compact labels, number formats, how missing values and status are presented, layout or layer | [HUD projection and presentation](architecture/presentation/inventory.md#hud-projection-and-presentation) | [Performance monitoring](architecture/presentation/inventory.md#performance-monitoring), [client configuration](config/client.md#performance-monitor), [settings screen](UI/settings-screen.md#performance-monitor-controls), [server configuration authority](architecture/authority/server-config.md#remote-performance-telemetry), and [verification](testing/verification/inventory.md#performance-monitoring-tests) |
| Change how the client requests server configuration snapshots and matches replies to pending requests, or how the server uses a field mask to merge and apply remote updates without sending an acknowledgement | [Changing server configuration](architecture/config/changing-server-config.md) | [Server configuration](config/server.md), [Server configuration authority](architecture/authority/server-config.md), [security](architecture/security.md), marker lifecycle, and revisioning |
| Change who may edit server configuration, when editing is allowed, or the required permission | [Server configuration authority](architecture/authority/server-config.md) | [Security](architecture/security.md), [Changing server configuration](architecture/config/changing-server-config.md), and revisioning |
| Change configuration schema versions, preservation locks or migrations | [Configuration revisioning](architecture/config/revisioning.md) | [Client configuration](config/client.md), configuration UI, repository build entry |
| Change how send rates are synchronized and enforced, or how courtesy limiting works | [Rate policy](architecture/config/rate-limit.md) | Validation, security and the server config catalogue |

### Geometry and rendering

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Change source order, adapter outcomes, failure handling or how sources are registered | [Geometry sources](architecture/geometry/geometry_sources.md) | Presentation subjects and the affected integration |
| Change how native block shapes are acquired or how edges are generated | [VoxelShape geometry](architecture/geometry/voxel_shape.md) | Outline render state and D0002 |
| Change GPU outline routing, the shared render-entity lookup, or the production render state | [Outline rendering](architecture/rendering/outline.md) | VoxelShape geometry, source outcomes and model placement |
| Change how multipart owners and masters are resolved, or how chests, beds, doors or container multiblocks are handled | [Presentation subjects](architecture/rendering/presentation_subjects.md) | [Target model](architecture/identity/target_model.md), geometry sources, D0003, D0016 and the affected integration |
| Change model offsets, placement or seeded variants | [Model placement](architecture/rendering/model_placement.md) | Outline routing and [verification limitations](testing/verification/rendering.md) |
| Change how marker HUD icons or direction arrows are drawn, including item backplates, default diamond outlines and on-screen or off-screen appearance | [Marker HUD drawing](architecture/rendering/hud_marker.md) | [Client marker state](architecture/markers/client-state.md#hud-winner-slot-and-presentation-selection), [client configuration](config/client.md#direction-indicator-safe-area), [presentation snapshot](architecture/presentation/presentation_snapshot.md#basic-target-fields) and [rendering verification](testing/verification/rendering.md) |
| Change marker HUD batching, how geometry is collected and grouped for submission, when batches flush or the overlap order | [Marker HUD batching](architecture/rendering/hud_batching.md) | [Marker HUD drawing](architecture/rendering/hud_marker.md), [client marker state](architecture/markers/client-state.md#hud-winner-slot-and-presentation-selection), [client configuration](config/client.md#direction-indicator-safe-area) and [rendering verification](testing/verification/rendering.md) |
| Change target names, marker receipt feedback, chat templates or how phrases are emphasized | [Names and chat](architecture/rendering/names_chat.md) | Catalogs, authoritative validation and [D0018 — Immediate creation snapshot receipt](decisions/D0018-immediate-creation-snapshot.md) |

### Integrations and compatibility

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Change Create or Flywheel support | [Create integration](integrations/create.md) | [Create raycast supplement](integrations/create-contraption-raycast.md), local geometry and geometry sources |
| Change Distant Horizons terrain tracing, how the client world is bound, or how long terrain caches live | [Distant Horizons integration](integrations/distant-horizons.md) | [Range](architecture/picking/range.md), [Capture](architecture/picking/capture.md), [compatibility](compatibility.md) and [verification](testing/verification/interaction.md#capture-and-acceptance-range) |
| Change Aeronautics normal or gyro rotor targeting, how the exact rotor is found, or frame-aware placement | [Aeronautics integration](integrations/aeronautics.md) | [Create contraption ray targeting](integrations/create-contraption-raycast.md), [local geometry](architecture/picking/local_geometry.md), [Sable](integrations/sable.md), [range](architecture/picking/range.md) and [verification](testing/verification/integrations.md#aeronautics-rotor-coverage) |
| Change Sable support for external blocks, sub-level containment or transformed entity frames | [Sable integration](integrations/sable.md) | Target identity, validation, winner selection, presentation, [Aeronautics](integrations/aeronautics.md) and verification |
| Change support for Simulated stand-ins or optional content | [Simulated integration](integrations/simulated.md) | Selection policy, compatibility and [testing/verification](testing/verification/integrations.md#simulated-integration-coverage) |
| Change loader, mod ID or optional-content boundaries | [Compatibility](compatibility.md) | The affected integration and security |

### Build and verification

| Task | Start with | Also consult when relevant |
| --- | --- | --- |
| Change build logic, source-set wiring, loader packaging or how artifact identity is verified | [Testing and verification](testing/verification/build-checks.md#build-source-set-and-artifact-verification) | [Repository build instructions](../README.md#install-build-and-verify), compatibility and the affected loader build file |
| Assess coverage or plan validation | [Testing and verification](testing/verification/README.md) | The changed topic and applicable decision |

The task table and decision index lead to every topic document.

## Decision records

Decision records explain the established boundaries and their consequences,
including why the project chose a design. Topic documents own the exact
constants, algorithms and error cases, so link to them when those details
matter.

| Decision | Boundary explained |
| --- | --- |
| [D0001 — Separate model from renderable](decisions/D0001-separate-model-from-renderable.md) | Why model eligibility or availability does not commit render geometry for the current frame. |
| [D0002 — VoxelShape fallback](decisions/D0002-voxel-shape-fallback.md) | Why eligible normal geometry is tried before the native edge fallback. |
| [D0003 — Multipart presentation types](decisions/D0003-multipart-presentation-types.md) | The difference between a canonical target and presentation subjects, and why multipart subjects keep the rendering type established for their form. |
| [D0004 — Server authority](decisions/D0004-server-authority.md) | Server validation, ownership, rate enforcement, recipient state and winner selection. |
| [D0005 — Press-time capture](decisions/D0005-press-time-capture.md) | Press-ray locking, asynchronous completion, the actual-open boundary and the narrow deferred compatibility case. |
| [D0006 — Exact owned geometry](decisions/D0006-exact-owned-geometry.md) | Why an owned non-hit does not fall back to a coarse AABB, and how exact local shapes participate in picking. |
| [D0007 — No meaningless tests](decisions/D0007-no-meaningless-tests.md) | Why tuning snapshots, inherited fixture defaults, source-shape assertions and fixed prose locks do not justify tests, and which static, protocol or deterministic boundaries still do. |
| [D0008 — Inventory source recovery](decisions/D0008-inventory-source-recovery.md) | Why inventory tracking keeps the live Ping and original target identity instead of a source-instance generation, and how invalidation, per-recipient baselines and a hard tracking deadline fence out stale data without changing marker lifetime or external leases. |
| [D0009 — Precise live candidate capture](decisions/D0009-precise-live-candidate-capture.md) | Why the Precise branch follows the current camera ray on a configured period while ordinary actions stay press-frozen, and how same-type competition, pending refreshes and release fencing work. |
| [D0010 — Native persistent component codec trust](decisions/D0010-persistent-component-codec-trust.md) | Why native persistent semantics support unfamiliar registered components through explicit external trust without making display isolation or owned resource guards optional. |
| [D0011 — Display default inheritance](decisions/D0011-display-default-inheritance.md) | Why item display travels as a sparse patch over local prototype defaults without negotiating or certifying a shared default graph. |
| [D0012 — Explicit-patch identity and display](decisions/D0012-explicit-patch-identity-and-display.md) | Why actual explicit patches define identity and the component-processing boundary at both ends, and why size-only suppression exhaustion permits a terminal default icon before queue admission. |
| [D0013 — Native incremental inventory sweeps](decisions/D0013-native-incremental-inventory-sweeps.md) | Why actual native slot reads span ticks, and why accepted mixed-time inventory completion stays separate from generic atomicity and consistency. |
| [D0015 — Inventory metadata reuse and bounded scratch](decisions/D0015-inventory-metadata-reuse-and-scratch.md) | Why frozen metadata and root-local storage can be reused without caching authority or contents, and why scratch growth still pays its full cost. |
| [D0016 — Logical container targets](decisions/D0016-logical-container-targets.md) | Why server-frozen logical groups retain physical hits and independent read authority, and why the key travels on a versioned route. |
| [D0017 — Certified Tracking observation pools](decisions/D0017-certified-tracking-observation-pools.md) | Why certified physical equivalence and explicitly accepted active-prefix admission allow reuse without sharing authority, and why completed observations do not become a cache for new consumers. |
| [D0018 — Immediate creation snapshot receipt](decisions/D0018-immediate-creation-snapshot.md) | Why an inventory create carries one frozen Preview value immediately, marks provisional quantities, and keeps later Tracking updates from rewriting sent chat. |
| [D0019 — Provider trust and frozen recipient authorization](decisions/D0019-provider-trust-and-frozen-recipient-authorization.md) | Why fluid reads trust the target provider's validation unit, and why recipient and content authorization is frozen at create. It also explains why wire-visible work is part of the protocol update without another version bump. |
| [D0020 — Monitor collection boundary](decisions/D0020-monitor-collection-boundary.md) | Why server monitor collection is independent of client viewing demand, HUD state and metric selection. |
