# Presentation verification

[Verification index](README.md) · [Manual and integration scenarios](manual-integration.md#manual-and-integration-scenarios)

## Presentation snapshot negotiation, policy and adapters

The [session tests](../../architecture/presentation/presentation_snapshot.md#route-and-negotiated-session)
run headlessly. They distinguish decoding a frame from accepting it into the
client store or dispatching it through a loader.

| Test | Inputs and observations |
| --- | --- |
| `PresentationCoreTest` | Checks selector matching, section bounds and revision order. Clearing one adapter leaves the marker intact. Hard removal and eviction prevent a late update from restoring it. |
| `PresentationPacketsV3Test` | Round-trips negotiation and marker frames. The decoded `CREATED` retains its default reference, grant and Basic section. |
| `ClientPresentationTest` | Records the outgoing `HELLO` and applies `OFFER` and `RESET`. Checks epoch and view restrictions and distinguishes advertised metadata from a marker's own grant. |

`PresentationPacketsV3Test` checks that both directions use version 3 and
that the only client intents are `HELLO`, `CREATE` and `REMOVE`. It tests
invalid inputs at two stages:

- **Construction.** Duplicate property references in a `CREATE` request cause
  an exception. The test also checks for corrupt packets with missing required
  fields, including a `CREATED` without a default reference.
- **Decoding.** Both decoders reject and drain frames with an older version,
  a future version or a noncanonical encoding of version 3. The request decoder
  also rejects a `CREATE` frame with an extra script byte at the end.

The `registeredPresentationHello*` cases invoke registered `HELLO` handlers
and control when queued work runs. These go beyond the separate
[registration and identity checks](identity-authority.md). `ModIdentityTest`
pins the `presentation-v3` route IDs.

| Loader and test | Observation at delivery |
| --- | --- |
| Fabric `InventoryMonitorDispatchTest` | The handler rejects work on the wrong thread or with a closed listener. A replacement connection can send a fresh `HELLO`. |
| NeoForge `InventoryMonitorDispatchTest` | Respawn on the same listener resolves the current player. Queued work after logout does not reach negotiation. |
| Forge `InventoryMonitorPayloadRegistrationTest` | Queued work cannot follow a player to a replacement connection with the same UUID. |

### Server sampling and policy

| Test | Inputs and observations |
| --- | --- |
| `PresentationServerBasicEntityTest` | Production Basic assembly reads only demanded entity and dropped-item fields. A failed name lookup can leave health available. |
| `PresentationServerExternalBlockTest` | A name-only request does not read external block state. Failure to obtain demanded state retains prior values as stale rather than publishing fresh empty Basic. |
| `PresentationServerRefreshTest`, `PresentationServerBaselinePagingTest` | Recording ports show that metadata refresh and paged baseline replay do not sample the source. A deferred turn does not make cached values stale. The fixtures include markers outside the observation cache. |
| `PresentationSettingsPolicyTest`, `ConfigPresentationMigrationTest` | Check reuse and invalidation of compiled rules, edits scoped to one target type and migration of legacy, missing or malformed policy inputs. |
| `ServerPresentationPolicyPacketsTest`, `PresentationSelectorDraftModelTest` | The codec checks complete rule views and rejects unknown target types. The editor model keeps drafts and caret positions separate across target types and retains failed submissions. |
| `InventoryProductionPolicyTest` | Drives the production tick through policy reset and retry of deferred initial messages. A rule change triggers a reset even with an empty marker library. |
| `PresentationDiagnosticsTest`, `PresentationServerDiagnosticsTest` | Test appenders record warnings at the client history bound and on capture or transport failure. The tests also inspect the retained state or fallback after failure. |

See [server projection](../../architecture/presentation/presentation_snapshot.md#server-capture-and-per-recipient-projection),
the [policy rule view](../../architecture/presentation/presentation_snapshot.md#server-policy-rule-view)
and [Create adapter tests](integrations.md#create-presentation-adapters).

### Property selection and row data

`PresentationPropertyCoreTest` checks which references can carry annotations
and how overrides change the allowed Ping Types. In `ClientPingRuntimeInteractionTest`,
releasing the native selector headlessly produces a [property create](../../architecture/presentation/presentation_snapshot.md#property-ping)
with the selected address, observed value, annotation and whole-marker type.
`ServerPropertyAdmissionTest` replaces a stale claim with the server's value.
An unavailable, forbidden or wrongly typed selection rejects the entire create.

| Row input | What the formatter or provider returns |
| --- | --- |
| Default and selected health | `PresentationPropertyFormatterTest` requires the authorized maximum and does not duplicate the default row when health is marked. |
| Separate dropped-item ID and count grants | The same test checks a count without a usable ID and a missing count. Marking both leaves all ordinary property slots available and preserves chat formatting. |
| More candidates than slots | A translation with a blank visible prefix leaves room for the other values. Distinct references keep separate rows even when truncation produces identical text. |
| Blank, formatting-only or long provider text | `ClientPresentationTest` checks which rows survive and where text is truncated. Plain text cannot assert a selection. A failing provider does not leak previous rows. |

These tests inspect data, not rendered labels. See [HUD layout](rendering.md#marker-sizes-and-label-layout)
for allocation between properties and inventory. The override tests supply tag
IDs rather than consulting a live tag manager.

## Logical target wire coverage

`CompositeTargetPacketsTest` passes chest, Vault and tank keys through the
production `CREATED` and `WINNER` codecs. In the headless client store, the
group key identifies the winner while the original physical hit remains
available for the outline. Noncanonical keys, mismatched members, truncated
frames and old versions fail decoding.

In `CREATED`, the same test checks the script ID byte between the expiry tick
and the owner name. For every defined script ID, including `NONE` and
`RICKROLL`, re-encoding produces identical bytes and `encodedCreatedBodyBytes`
includes the script byte. The decoder rejects and drains the frame if the ID is
missing or unknown. `EasterEggTest` checks the mapping of every defined script
ID and rejects unknown IDs.

See the [wire contract](../../architecture/network/protocol.md#presentation-snapshot-route-presentation-v3)
and [grouped receipt runtime coverage](#content-receipt-chat-and-pending-completion).

## Target content preview

See the [content preview contract](../../architecture/presentation/presentation_snapshot.md#target-content-preview).

| Test | Inputs and observations |
| --- | --- |
| `ClientPresentationPreviewTest`, `PreviewFoundationRegressionTest` | Headless readers supply local values, including zero and false. Only missing authorized fields need fallback. Tests check the exact identity of cached data and revoke access before dispatch. |
| `PreviewPropertyEntriesTest` | Nested literal record keys produce entries. A sequence has one root entry, not one per index. |
| `MinecraftPreviewFieldAccessTest`, `MinecraftBlockReadSourcesTest` | Instantiated entities and items distinguish synchronized values from constructor defaults. External bindings keep physical coordinates separate from target identity and require the matching provider locator. |
| `PresentationPreviewServerTest` | Fake readers record no reads at queue ingress. Revocation before send prevents publication. Transport refusal does not repeat a read. |
| `PresentationServerPreviewTest` | The production tick shares its remaining budget with preview. The fixture counts work by cycle and checks fresh access and external candidate identity before capture. |
| `PresentationPreviewPacketsTest`, `PresentationPreviewInnerSectionTest` | Check frame bounds and rejection of overflowing lengths, malformed values and truncated sections. Invalid results cannot consume a pending request. The inner frame uses the existing section codec. |
| `PresentationPreviewDiagnosticsTest` | Fake ports throw during reading, access checks or transport. A test appender records diagnostics while the fixture checks fallback, propagation and cleanup. |

See [Create content preview](integrations.md#create-content-preview) for optional
provider gates and receipts. `PresentationPreviewWiringTest` inspects loader
registration, thread handoff, prediction guards and queue cleanup statically.
It does not exercise a prediction in a running world.

## Content receipt chat and pending completion

See the [receipt lifecycle contract](../../architecture/rendering/names_chat.md#content-receipt-lifecycle).

| Test | Inputs and observations |
| --- | --- |
| `PresentationReceiptContentTest` | Tests the descriptor codec without a server. The decoder rejects and drains a `CREATED` frame if the grant or descriptor is missing or a nested receipt field contains malformed UTF-8. |
| `PresentationReceiptProjectorTest` | Projects receipts without a server. A default reference alone gives an ordinary receipt. One denied selection suppresses the whole property list. |
| `PresentationServerReceiptTest` | Inspects the server's first message to a headless recipient. Checks which references survive and when a missing creation snapshot suppresses inventory content. |
| `ContentChatComposerTest`, `ContentChatLocalizationTest` | Check composed components, phrase colors, quantities and the vocabulary and placeholders in bundled locales. |
| `PendingContentChatControllerTest` | Supplies selected values separately and injects failing or reentrant callbacks. A partial selection cannot produce a message, and reentry cannot duplicate one. |
| `PendingContentChatAcceptedStoresTest` | Uses the actual stores headlessly to check group matching, completion and rejection of late data after removal or disconnect. |
| `ChatDiagnosticsTest`, `ClientBusinessDiagnosticsTest` | Check fallback for malformed templates and failed locale lookup. Recorded logs distinguish a warning for one cached reload from recovery on the next. |

`ClientPingRuntimeContentReceiptTest` dispatches packets through the runtime
and selected-locale composer. It records feedback for single and multiple
properties, checks replay and group matching, and inspects HUD row data:

- **Double chest.** Different players mark opposite halves. A winner change
  leaves each row's source and color intact. Separate stress and capacity
  grants cannot combine into a percentage. After encoded updates, cancelling
  the newer selection reveals the older one's updated value without changing
  any original chat receipt.
- **Dropped item.** ID and count have separate grants. The count can update
  beside the unknown-name fallback. Cancellation or expiry restores an older
  count without adding property rows or rewriting chat.
- **Tank.** A property receipt for a grouped tank waits for a fresh section
  with the selected property's annotation. The fixture uses a test property,
  not the tank's `create:fluid.summary`. For a fluid selected in Inventory
  Preview, see [immediate creation snapshots](#immediate-inventory-creation-snapshot-coverage).

Recorded sound calls and chat components do not establish audible playback
or visible chat.

### Immediate inventory creation snapshot coverage

`InventoryCreationSnapshotIntegrationTest` connects the server, codecs and
client with injected send and chat sinks. It compares chat components with
projected HUD values for both items and fluids.

| Condition | Assertion |
| --- | --- |
| Preview quantity 5, later complete Tracking quantity 9 | The initial packet produces one message for 5. The projected row changes to 9. An incomplete Preview adds the uncertainty notation to the message. |
| `HELLO` traffic delays a lane hint, or policy changes after creation | A stale or later `POLICY` hint cannot revoke the grant frozen for the new marker. |
| Recipient denied the selected inventory field at creation | `CREATED` still delivers Basic and the frozen grant. The initial receipt is `SUPPRESSED`, so the packet carries no selected resource and the client produces no content chat. |
| Refused handoff or removal before deferred delivery | Refusal does not block unrelated ordinary or property receipts. `EXPIRED` and `CANCELLED` prevent late chat for the removed marker. |

`ClientPingRuntimeContentReceiptTest` delivers the update with the line limit
at zero. After setting it to one, the test reads 9 from the first projected
Tracking row and 5 from the single chat message. It does not draw the row.
`ClientInventoryLanesTest` checks acceptance against each marker's own grant.

`InventoryCreationSnapshotPacketsTest` checks version 3 round trips and corrupt
frames for items and fluids. The round trips for both lanes use `NEW_YEAR_LATE`.
The grouped container and tank size checks use `NONE`.

- The measured `CREATED` body size matches the number of bytes written. The
  reported encoding workspace is at least that large.
- The decoder rejects an all-zero input one byte over the body limit.
- With invalid input, the writer throws before changing the destination buffer.

`InventoryInitialPayloadTest` compares the envelope size bound with the encoded
byte count. The packet with the larger grant decodes with script ID `UNDEFINED`.
See [server snapshot and budget coverage](inventory.md#creation-snapshot-server-coverage).

Each loader's `EncodedCreatedTransportTest` pairs a corrupt packet object with
a valid encoded body. For both items and fluids, the loader hands off the
caller's bytes. Decoding those bytes yields a snapshot with `RICKROLL`.
Separate cases check refusal and confirm that the caller retains the buffer
if sending throws. Fabric and NeoForge also exercise registered codecs in
`PresentationPayloadRegistrationTest`.

These headless checks leave live negotiation, mixed-version peers and delivery
over a real connection unverified. The size and workspace checks compare byte
counts. They do not measure runtime memory allocation or load.

### Frozen recipient content authorization coverage

`FrozenGrantReplayTest` checks that a same-epoch `RESET` neither narrows nor
widens an existing marker's grant. In the current view, the client rejects a
`CREATED` replay with a different grant but accepts a newer Basic revision
with the same grant. A replay from a future view (`VIEW + 1`) fails even with
the same grant. Both rejected replays leave the marker unchanged.

`FrozenGrantCompatibilityTest` and `FrozenInitialAdmissionTest` distinguish
a valid grant that denies all content from a schema or kind mismatch. The
client can accept the marker identity with a deny-all grant. A mismatch
rejects the initial packet.
`FrozenGrantMalformedFrameTest` round-trips a canonical grant and rejects
truncation, invalid order and oversized counts. See the
[authorization contract](../../architecture/presentation/presentation_snapshot.md#frozen-recipient-content-authorization),
[server creation and delivery](identity-authority.md#frozen-recipient-authorization-coverage)
and [inventory provider coverage](inventory.md#frozen-recipient-authorization-and-fluid-provider-trust-coverage).

## Names and chat

`PingChatBuilderTest` checks whole-message template expansion and fallback
headlessly. `MinecraftLocalErrorSinkTest` checks the components of the
[local invalid-target message](../../UI/ping-feedback.md#local-pre-commit-target-loss),
not its appearance in chat. See [name composition](rendering.md#name-and-geometry-outcomes)
for the separate name-resolution evidence.

`WheelFailureNoticeTest` checks the exception-type placeholder in each bundled
locale. With an isolated once-per-launch gate, a missing player does not use
the opportunity. Reentry, a second recipient or a failed delivery cannot cause
a second attempt. See the
[live interruption scenario](manual-integration.md#rendering-diagnostics-and-wheel-interruption)
for the chat overlay and game restart.

## Manual and integration checks

The headless fixtures leave these checks to a running game:

- [Loader negotiation, policy broadcasts and failed persistence](manual-integration.md#presentation-negotiation-and-policy)
- [Native selection, live tags and installed Create or Sable providers](manual-integration.md#world-backed-preview-and-property-creation)
- [Multiplayer receipts, sound and locale changes](manual-integration.md#multiplayer-receipts-and-updates)
- [Marker names and extra information](manual-integration.md#marker-names-and-extra-information)
- [Local invalid-target feedback](manual-integration.md#local-target-loss)
