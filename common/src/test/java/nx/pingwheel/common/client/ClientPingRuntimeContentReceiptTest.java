package nx.pingwheel.common.client;

import com.mojang.blaze3d.platform.Window;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.locale.Language;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import nx.pingwheel.common.CommonClient;
import nx.pingwheel.common.chat.ContentChatComposer;
import nx.pingwheel.common.chat.ContentChatTemplate;
import nx.pingwheel.common.client.marker.ClientMarker;
import nx.pingwheel.common.client.marker.MarkerOverlayState;
import nx.pingwheel.common.client.marker.MarkerView;
import nx.pingwheel.common.client.rate.ClientRateLimitPolicy;
import nx.pingwheel.common.client.spatial.NativeSelectorInput;
import nx.pingwheel.common.client.spatial.SelectorIntent;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.domain.BlockFace;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.interaction.CapturedRay;
import nx.pingwheel.common.interaction.InteractionToken;
import nx.pingwheel.common.interaction.cancel.CancellationContext;
import nx.pingwheel.common.interaction.state.PingInteractionPhase;
import nx.pingwheel.common.interaction.state.PingInteractionLogger;
import nx.pingwheel.common.interaction.state.TargetValidation;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerRemovalReason;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.marker.TargetKey;
import nx.pingwheel.common.network.IPacket;
import nx.pingwheel.common.network.InventoryS2CPacket;
import nx.pingwheel.common.network.PresentationS2CPacket;
import nx.pingwheel.common.presentation.PresentationAdapter;
import nx.pingwheel.common.presentation.MarkerContentGrant;
import nx.pingwheel.common.presentation.PresentationBasic;
import nx.pingwheel.common.presentation.TestContentGrants;
import nx.pingwheel.common.presentation.PresentationField;
import nx.pingwheel.common.presentation.PresentationKineticFormat;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationPropertySelection;
import nx.pingwheel.common.presentation.PresentationReceiptContent;
import nx.pingwheel.common.presentation.PresentationReceiptProjector;
import nx.pingwheel.common.presentation.PresentationSection;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.presentation.client.ClientPresentation;
import nx.pingwheel.common.presentation.inventory.InventoryChecksums;
import nx.pingwheel.common.presentation.inventory.InventoryCreationSnapshot;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.presentation.inventory.client.ClientInventory;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.presentation.inventory.client.InventoryClientStore;
import nx.pingwheel.common.render.InventoryTrackingRenderer;
import nx.pingwheel.common.render.MarkerHudFrame;
import nx.pingwheel.common.render.MarkerHudFrame.PropertyRow;
import nx.pingwheel.common.render.SpatialOverlayRenderer;
import nx.pingwheel.common.render.WorldRenderContext;
import nx.pingwheel.common.testing.DiagnosticLogCapture;
import nx.pingwheel.common.topology.DoubleChestFixture;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.joml.Matrix4f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import static nx.pingwheel.common.client.marker.ClientMarkerFixtures.localStore;
import static org.junit.jupiter.api.Assertions.*;

/** Real packet-dispatched runtime/stores/composer; only game effects and world/input access are ports. */
class ClientPingRuntimeContentReceiptTest {
 private static final String BASIC = PresentationBasic.ID;
 private static final String EXTRA = "test:machine";
 private static final String FIRST = "test:first", SECOND = "test:second";
 private static final MarkerId ID = new MarkerId(42);
 private static final PresentationPropertyRef NAME = PresentationPropertyRef.root(BASIC, PresentationBasic.NAME);
 private static final PresentationPropertyRef HEALTH = PresentationPropertyRef.root(BASIC, PresentationBasic.HEALTH);
 private static final PresentationPropertyRef CUSTOM = PresentationPropertyRef.root(BASIC, PresentationBasic.CUSTOM_NAME);
 private static final PresentationPropertyRef EXTRA_FIRST = PresentationPropertyRef.root(EXTRA, FIRST);
 private static final PresentationPropertyRef EXTRA_SECOND = PresentationPropertyRef.root(EXTRA, SECOND);
 private static final @NotNull PresentationPropertyRef ITEM_REF =
  PresentationPropertyRef.root(BASIC, PresentationBasic.ITEM_ID);
 private static final @NotNull PresentationPropertyRef COUNT_REF =
  PresentationPropertyRef.root(BASIC, PresentationBasic.ITEM_COUNT);
 private static final Target.@NotNull EntityTarget DROPPED_TARGET =
  new Target.EntityTarget("minecraft:overworld", new UUID(7, 9));
 private static final Target.BlockTarget TARGET = new Target.BlockTarget("minecraft:overworld", 1, 2, 3, "minecraft:chest");
 private static final MarkerSnapshot SNAPSHOT = new MarkerSnapshot(ID, new UUID(1, 2), TARGET, "entity_block", "attention",
  new MarkerAnchor(1, 2, 3), 1, 100);
 private static final Set<String> BASIC_FIELDS = Set.of(PresentationBasic.NAME, PresentationBasic.CUSTOM_NAME,
  PresentationBasic.HEALTH, PresentationBasic.MAX_HEALTH);

 @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

 @Test void ordinaryIsImmediateOnceButPropertyBasicReplacesItAndSoundIsNotDelayed() {
  Fixture f = new Fixture(0);
  f.created(PresentationReceiptContent.whole(), basic(true));
  assertEquals(1, f.feedback.ordinary.size()); assertEquals(1, f.feedback.sounds.size());
  f.created(2, SNAPSHOT, "Replay", PresentationReceiptContent.whole(), basic(true));
  assertEquals(1, f.feedback.ordinary.size()); assertEquals(1, f.feedback.sounds.size());
  MarkerSnapshot other = new MarkerSnapshot(new MarkerId(43), SNAPSHOT.owner(), TARGET, "entity_block", "attention",
   SNAPSHOT.anchor(), 1, 100);
  f.created(1, other, "Selected owner", PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  assertEquals(1, f.feedback.ordinary.size(), "selected content must not show the old whole line");
  assertEquals(2, f.feedback.sounds.size()); assertEquals(1, f.feedback.content.size());
  assertTrue(f.feedback.content.getFirst().getString().contains("Selected owner"));
  f.section(2, other.id(), basic(true));
  f.created(3, other, "Replay owner", PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  assertEquals(1, f.feedback.content.size());
  assertTrue(f.runtime.store().renderMarkers().isEmpty(), "zero visual duration does not prevent receipt completion");
  f.assertNoSourceOrNetworkWork();
 }

 @ParameterizedTest
 @ValueSource(strings = {"minecraft:chest", "minecraft:trapped_chest", "create:item_vault"})
	void groupedInventoryWireReceiptChatsFrozenSnapshotImmediatelyAndTrackingOnlyReplacesHud(String registry) {
		Fixture f = new Fixture(0);
		MarkerSnapshot grouped = groupedSnapshot(registry);
		var receipt = inventoryReceipt(5, false, true);
		f.created(1, grouped, "Owner", receipt, basic(false));
		assertEquals(grouped.targetKey(), f.runtime.store().marker(ID).orElseThrow().targetKey());
		assertEquals(1, f.feedback.sounds.size());
		assertTrue(f.feedback.ordinary.isEmpty()); assertEquals(1, f.feedback.content.size());
		assertEquals("5", countArgument(f.feedback.content.getFirst()));
		assertEquals(InventoryS2CPacket.Status.UPDATING, f.inventory.tracking(ID).status());
		assertEquals(5, f.inventory.tracking(ID).entries().getFirst().count());
		assertFalse(f.inventory.tracking(ID).complete());
		long exact = 9_007_199_254_740_993L;
		InventoryS2CPacket partial = wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
			4, 1, 1, 0, 2, false, InventoryS2CPacket.Status.UPDATING, 0, List.of(item(exact, 1))).stamp(81, 1));
		f.runtime.onInventoryPacket(partial);
		assertEquals(5, f.inventory.tracking(ID).entries().getFirst().count(), "an open multipart cut cannot replace the creation seed");
		assertFalse(f.inventory.tracking(ID).complete());
		InventoryS2CPacket fresh = wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
			4, 1, 1, 1, 2, true, InventoryS2CPacket.Status.READY, 0, List.of()).stamp(81, 1));
		f.runtime.onInventoryPacket(fresh);
		assertTrue(f.inventory.tracking(ID).complete());
		assertEquals(Long.toString(exact), Long.toString(f.inventory.tracking(ID).entries().getFirst().count()));
		assertEquals(1, f.feedback.content.size(), "the sent creation quantity is immutable");
		assertEquals("5", countArgument(f.feedback.content.getFirst()));
		f.runtime.onInventoryPacket(fresh);
		f.created(2, grouped, "Replay", receipt, basic(false));
		f.tick();
		assertEquals(1, f.feedback.content.size()); assertEquals(1, f.feedback.sounds.size());
  assertTrue(f.feedback.ordinary.isEmpty()); f.assertNoSourceOrNetworkWork();
	}

	@Test void incompletePreviewQuantityIsUncertainIndependentlyOfFluidApproximation() {
		Fixture f = new Fixture(0);
		var fluid = new InventoryCreationSnapshot(InventoryResourceKind.FLUID, "fluid-token", "minecraft:water",
			"block.minecraft.water", null, 1, true, "attention", false, true);
		f.created(PresentationReceiptContent.inventory(fluid), basic(false));
		assertEquals(1, f.feedback.content.size());
		Component chat = f.feedback.content.getFirst();
		assertEquals(1, translationCount(chat, "pingforit.inventory.quantity.approximate"));
		assertEquals(1, translationCount(chat, "pingforit.spatial.inventory.uncertain"));
		assertTrue(hasArgument(chat, "<1"));
		f.assertNoSourceOrNetworkWork();
	}

	@Test void hiddenRowsStillReceiveTrackingUpdatesAndKeepTheOriginalChatReceipt() {
		var config = ClientConfig.HANDLER.getConfig();
		int previous = config.getMaxTargetInfoLines();
		try {
			config.setMaxTargetInfoLines(0);
			var f = new Fixture(200);
			f.created(inventoryReceipt(5, false, true), basic(false));
			assertEquals("5", countArgument(f.feedback.content.getFirst()));
			f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
				4, 1, 1, 0, 1, true, InventoryS2CPacket.Status.READY, 0, List.of(item(9, 1))).stamp(81, 1)));
			assertTrue(f.inventory.tracking(ID).complete());
			config.setMaxTargetInfoLines(1);
			assertEquals(9L, InventoryTrackingRenderer.lines(f.inventory.tracking(ID)).getFirst().count());
			assertEquals(1, f.feedback.content.size());
			assertEquals("5", countArgument(f.feedback.content.getFirst()));
			f.assertNoSourceOrNetworkWork();
		} finally {
			config.setMaxTargetInfoLines(previous);
		}
	}

	@Test void previewFiveImmediatelyChatsAndPaintsUpdatingThenClosedTrackingNineOnlyChangesHud() {
		Fixture f = new Fixture(200);
		f.created(inventoryReceipt(5, false, true), basic(false));
		assertEquals(1, f.feedback.content.size(), "accepted wire CREATED must chat without any Tracking packet");
		Component sent = f.feedback.content.getFirst();
		String originalText = sent.getString();
		assertEquals("5", countArgument(sent));
		var seed = f.inventory.tracking(ID);
		assertFalse(seed.complete());
		assertEquals(InventoryClientStore.NO_BASELINE, seed.baselineId());
		assertEquals(0, f.inventory.stats().trackedChannels(), "display metadata cannot create a Tracking channel");
		var initialHud = InventoryTrackingRenderer.lines(seed).getFirst();
		assertEquals(Long.valueOf(5), initialHud.count());
		assertEquals("pingforit.spatial.inventory.updating", initialHud.statusKey());
		assertFalse(initialHud.grey(), "an exact provisional quantity is not failed history");
		var nine = item(9, 1);
		f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
			4, 1, 1, 1, 2, true, InventoryS2CPacket.Status.READY, 0, List.of()).stamp(81, 1)));
		assertEquals(Long.valueOf(5), InventoryTrackingRenderer.lines(f.inventory.tracking(ID)).getFirst().count(),
			"a reordered completion fragment cannot replace the seed");
		f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
			4, 1, 1, 0, 2, false, InventoryS2CPacket.Status.UPDATING, 0, List.of(nine)).stamp(81, 1)));
		assertTrue(f.inventory.tracking(ID).complete());
		assertEquals(Long.valueOf(9), InventoryTrackingRenderer.lines(f.inventory.tracking(ID)).getFirst().count());
		f.created(2, SNAPSHOT, "Replay", inventoryReceipt(99, true, false), basic(false));
		assertEquals(Long.valueOf(9), InventoryTrackingRenderer.lines(f.inventory.tracking(ID)).getFirst().count());
		assertEquals(1, f.feedback.content.size());
		assertSame(sent, f.feedback.content.getFirst());
		assertEquals(originalText, sent.getString());
		assertEquals("5", countArgument(sent));
		assertEquals(1, f.feedback.sounds.size());
		f.assertNoSourceOrNetworkWork();
	}

	@ParameterizedTest
	@ValueSource(strings = {"INCOMPLETE", "INVALID"})
	void failedFirstTrackingKeepsOnlyGreyCreationHistoryUntilAFreshClosedCut(String failure) {
		Fixture f = new Fixture(200);
		f.created(inventoryReceipt(5, false, true), basic(false));
		f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
			4, 1, 1, 0, 2, false, InventoryS2CPacket.Status.UPDATING, 0, List.of(item(99, 1))).stamp(81, 1)));
		f.runtime.onInventoryPacket(wire(InventoryS2CPacket.status(7, 0, ID, 4, 2, 1,
			InventoryS2CPacket.Status.valueOf(failure), 0).stamp(81, 1)));
		assertEquals(5, f.inventory.tracking(ID).entries().getFirst().count());
		assertTrue(f.inventory.tracking(ID).grey());
		assertFalse(f.inventory.tracking(ID).complete());
		assertEquals(failure, f.inventory.tracking(ID).status().name());
		f.runtime.onInventoryPacket(wire(InventoryS2CPacket.status(7, 0, ID, 5, 3, 0,
			InventoryS2CPacket.Status.UPDATING, 0).stamp(81, 1)));
		assertEquals(5, f.inventory.tracking(ID).entries().getFirst().count());
		assertTrue(f.inventory.tracking(ID).grey(), "recovery cannot turn failed history back into an eligible seed");
		var nine = item(9, 2);
		f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
			5, 3, 2, 0, 1, true, InventoryS2CPacket.Status.READY, 0, List.of(nine)).stamp(81, 1)));
		assertTrue(f.inventory.tracking(ID).complete());
		assertEquals(9, f.inventory.tracking(ID).entries().getFirst().count());
		assertFalse(f.inventory.tracking(ID).grey());
		assertEquals("5", countArgument(f.feedback.content.getFirst()));
		assertEquals(1, f.feedback.content.size());
		f.assertNoSourceOrNetworkWork();
	}

	@ParameterizedTest
	@CsvSource({"deny,true", "suppressed,true", "schema,false", "reset,true", "remove,false", "expiry,false",
		"disconnect,false", "fallback-delete,false"})
	void frozenSeedSurvivesPolicyOrSameEpochResetAndIsPurgedByActualEndEvents(String event, boolean retained) {
		Fixture f = new Fixture(200);
		var receipt = inventoryReceipt(5, false, true);
		f.created(receipt, basic(false));
		assertNotNull(f.inventory.creationSnapshot(ID));
		switch (event) {
			case "deny" -> {
				f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of()));
				f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of("entity_block")));
			}
			case "suppressed" -> f.created(2, SNAPSHOT, "Revoked", PresentationReceiptContent.suppressed(), basic(false));
			case "schema" -> f.inventory.acceptedSchemas(Set.of(InventoryResourceKind.FLUID));
			case "reset" -> f.reset(2, BASIC_FIELDS);
			case "remove" -> f.runtime.onPresentationPacket(wire(PresentationS2CPacket.removed(81, 1, ID, MarkerRemovalReason.CANCELLED)));
			case "expiry" -> f.runtime.onPresentationPacket(wire(PresentationS2CPacket.removed(81, 1, ID, MarkerRemovalReason.EXPIRED)));
			case "fallback-delete" -> { for (int tick = 0; tick < 200; tick++) f.tick(); }
			case "disconnect" -> { f.runtime.close(); f.inventory.reset(); }
			default -> fail(event);
		}
		if (retained) {
			assertNotNull(f.inventory.creationSnapshot(ID),
				"later policy, same-epoch reset or a suppressed replay cannot revoke the creation seed");
			assertFalse(f.inventory.tracking(ID).entries().isEmpty());
		} else {
			assertNull(f.inventory.creationSnapshot(ID));
			assertTrue(f.inventory.tracking(ID).entries().isEmpty());
		}
		f.created(3, SNAPSHOT, "Replay", receipt, basic(false));
		if (retained) assertNotNull(f.inventory.creationSnapshot(ID), "a known replay cannot replace the retained seed");
		else assertNull(f.inventory.creationSnapshot(ID));
		assertEquals(1, f.feedback.content.size());
		assertEquals("5", countArgument(f.feedback.content.getFirst()));
		f.assertNoSourceOrNetworkWork();
	}

	@ParameterizedTest
	@CsvSource({"true,false,false", "true,true,false", "false,true,false", "true,false,true", "true,true,true", "false,true,true"})
	void previewCompletenessUncertaintyAndAggregateRemainIndependent(boolean complete, boolean uncertain, boolean aggregate) {
		Fixture f = new Fixture(200);
		var snapshot = new InventoryCreationSnapshot(InventoryResourceKind.ITEM, "selected", "minecraft:gunpowder",
			"item.minecraft.gunpowder", null, 5, aggregate, "take", complete, uncertain);
		f.created(PresentationReceiptContent.inventory(snapshot), basic(false));
		assertEquals(1, f.feedback.content.size());
		Component message = f.feedback.content.getFirst();
		assertEquals(uncertain ? 1 : 0, translationCount(message, "pingforit.spatial.inventory.uncertain"));
		assertEquals(aggregate ? 1 : 0, translationCount(message, "pingforit.spatial.inventory.all_variants"));
		assertEquals("5", countArgument(message));
		assertFalse(f.inventory.tracking(ID).complete(), "Preview completion is never Tracking completion");
		f.assertNoSourceOrNetworkWork();
	}

	@Test void unknownLocalResourceUsesRegistryLabelFallbackWithoutHidingUncertaintyOrProbingWorld() {
		Fixture f = new Fixture(200);
		var snapshot = new InventoryCreationSnapshot(InventoryResourceKind.ITEM, "unknown", "uninstalled:resource",
			"item.uninstalled.resource", null, 5, false, "take", false, true);
		f.created(PresentationReceiptContent.inventory(snapshot), basic(false));
		assertEquals(1, f.feedback.content.size());
		assertEquals("5", countArgument(f.feedback.content.getFirst()));
		assertEquals(1, translationCount(f.feedback.content.getFirst(), "item.uninstalled.resource"));
		assertEquals(1, translationCount(f.feedback.content.getFirst(), "pingforit.spatial.inventory.uncertain"));
		assertEquals(5, InventoryTrackingRenderer.lines(f.inventory.tracking(ID)).getFirst().count());
		f.assertNoSourceOrNetworkWork();
	}

	@ParameterizedTest
	@ValueSource(strings = {"en_us", "zh_cn"})
	void localizedInventorySnapshotIncludesVisibleUncertaintyImmediately(String locale) throws IOException {
		Map<String, String> translations = new LinkedHashMap<>();
		try (InputStream stream = getClass().getClassLoader().getResourceAsStream("assets/pingforit/lang/" + locale + ".json")) {
			assertNotNull(stream);
			Language.loadFromJson(stream, translations::put);
		}
		Language previous = Language.getInstance();
		Language.inject(new MapLanguage(translations));
		try {
			Fixture f = new Fixture(200, ClientPingRuntime.contentChatTemplates(translations::containsKey));
			f.created(inventoryReceipt(5, false, true), basic(false));
			String text = f.feedback.content.getFirst().getString();
			assertTrue(text.contains("5"), text);
			assertTrue(text.contains(translations.get("pingforit.spatial.inventory.uncertain")), text);
			assertFalse(text.contains("pingforit."), text);
			f.assertNoSourceOrNetworkWork();
		} finally { Language.inject(previous); }
	}

	@Test void firstAcceptedCreatedStartsPlaybackEvenWhenHiddenAndResetReplayCannotReplaceIt() {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		boolean previous = config.isShowEasterEggs();
		try {
			config.setShowEasterEggs(false);
			@NotNull Fixture f = new Fixture(400);
			@NotNull MarkerSnapshot selected = new MarkerSnapshot(ID, SNAPSHOT.owner(), TARGET, SNAPSHOT.targetKey(),
				SNAPSHOT.targetTypeId(), SNAPSHOT.pingTypeId(), SNAPSHOT.anchor(), 1, 201, EasterEgg.NEW_YEAR);
			@NotNull PresentationReceiptContent receipt = inventoryReceipt(5, true, false);
			f.nowMillis = 100;
			f.created(1, selected, "Owner", receipt, healthOnly()); // Invalid inventory receipt: missing Basic name.
			assertTrue(f.runtime.store().marker(ID).isEmpty());
			f.nowMillis = 1700;
			f.created(1, selected, "Owner", receipt, basic(false));
			@NotNull ClientMarker first = f.runtime.store().marker(ID).orElseThrow();
			assertEquals(EasterEgg.NEW_YEAR, first.easterEgg());
			assertEquals(1700, first.easterEggStartedAtMillis());

			f.nowMillis = 4800;
			config.setShowEasterEggs(true);
			f.created(1, selected, "Duplicate", receipt, basic(true));
			assertSame(first, f.runtime.store().marker(ID).orElseThrow());
			f.runtime.onPresentationPacket(wire(PresentationS2CPacket.reset(81, 2, Map.of())));
			assertEquals(2, f.presentation.sessionView());
			assertSame(first, f.runtime.store().marker(ID).orElseThrow());

			@NotNull MarkerSnapshot conflict = new MarkerSnapshot(ID, selected.owner(), TARGET, selected.targetKey(),
				selected.targetTypeId(), selected.pingTypeId(), selected.anchor(), 1, 201, EasterEgg.NONE);
			@NotNull PresentationSection changed = new PresentationSection(BASIC, 1,
				Map.of(PresentationBasic.NAME, new PresentationValue.Text("{\"text\":\"Changed\"}")), false);
			f.created(2, conflict, "Conflict", inventoryReceipt(99, true, false), changed);
			assertSame(first, f.runtime.store().marker(ID).orElseThrow());
			assertEquals(basic(false).fields().get(PresentationBasic.NAME), f.presentation.view(ID).property(NAME));
			assertNull(f.presentation.view(ID).property(HEALTH));
			assertEquals(receipt.inventorySnapshot(), f.inventory.creationSnapshot(ID));

			f.nowMillis = 12000;
			f.created(2, selected, "Replay", receipt, basic(true));
			assertNotNull(f.presentation.view(ID).property(HEALTH), "the conflict must not consume revision 2");
			@NotNull ClientMarker replayed = f.runtime.store().marker(ID).orElseThrow();
			assertEquals(EasterEgg.NEW_YEAR, replayed.easterEgg());
			assertEquals(1700, replayed.easterEggStartedAtMillis());
			assertNull(replayed.easterEgg().frameAt(f.nowMillis - replayed.easterEggStartedAtMillis()));
			assertEquals(1, f.feedback.sounds.size());
			assertEquals(1, f.feedback.content.size());
			f.assertNoSourceOrNetworkWork();
		} finally {
			config.setShowEasterEggs(previous);
		}
	}

	@Test void contradictoryCreationLaneRejectsBeforeAnyRuntimeOrBasicMutation() {
		Fixture f = new Fixture(200);
		f.created(inventoryReceipt(5, false, true), basic(false));
		var before = f.presentation.view(ID);
		f.created(2, SNAPSHOT, "Wrong lane", inventoryReceipt(InventoryResourceKind.FLUID, 99, true, false), basic(true));
		assertEquals(before, f.presentation.view(ID));
		assertEquals(5, f.inventory.tracking(ID).entries().getFirst().count());
		assertEquals(1, f.feedback.content.size());
		assertEquals(1, f.feedback.sounds.size());
		f.assertNoSourceOrNetworkWork();
	}

	@ParameterizedTest
	@ValueSource(strings = {"epoch", "view", "ref", "stale-name", "missing-name", "denied-name"})
	void rejectedAtomicInventoryCreatedLeavesMarkerNamePresentationSeedAndFeedbackUntouched(String fault) {
		Fixture f = new Fixture(200);
		if (fault.equals("denied-name")) f.reset(2, Set.of(PresentationBasic.HEALTH));
		PresentationSection section = fault.equals("missing-name") ? healthOnly()
			: fault.equals("stale-name") ? new PresentationSection(BASIC, 1, basic(false).fields(), true) : basic(false);
		f.runtime.onPresentationPacket(wire(PresentationS2CPacket.created(fault.equals("epoch") ? 82 : 81,
			f.presentation.sessionView() + (fault.equals("view") ? 1 : 0), 1, SNAPSHOT, "Owner",
			fault.equals("ref") ? HEALTH : NAME, inventoryReceipt(5, false, true), section)));
		assertTrue(f.runtime.store().allMarkers().isEmpty());
		assertTrue(f.runtime.nameStore().find(ID).isEmpty());
		assertTrue(f.presentation.view(ID).sections().isEmpty());
		assertNull(f.inventory.creationSnapshot(ID));
		assertTrue(f.inventory.tracking(ID).entries().isEmpty());
		assertTrue(f.feedback.sounds.isEmpty());
		assertTrue(f.feedback.content.isEmpty());
		assertTrue(f.feedback.ordinary.isEmpty());
		f.assertNoSourceOrNetworkWork();
	}

	@Test void lanePolicyDenialDuringReceiptSoundCannotRevokeTheFrozenCreationSeedOrChat() {
		Fixture f = new Fixture(200);
		f.feedback.onPlay = () -> f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of()));
		f.created(inventoryReceipt(5, false, true), basic(false));
		assertTrue(f.runtime.store().marker(ID).isPresent());
		assertNotNull(f.inventory.creationSnapshot(ID), "POLICY only changes future tracking input");
		assertFalse(f.inventory.tracking(ID).entries().isEmpty(), "the frozen creation seed stays displayable");
		assertEquals(1, f.feedback.content.size());
		f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of("entity_block")));
		f.created(2, SNAPSHOT, "Replay", inventoryReceipt(5, false, true), basic(false));
		assertNotNull(f.inventory.creationSnapshot(ID));
		assertEquals(1, f.feedback.content.size(), "a known replay does not repeat snapshot chat");
		assertEquals(1, f.feedback.sounds.size());
		f.assertNoSourceOrNetworkWork();
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing", "malformed"})
	void unavailableLocalizedTemplateUsesSafeFallbackWithoutDroppingCreationUncertainty(String failure) {
		Fixture f = new Fixture(200, ignored -> failure.equals("missing") ? null : "{unknown}");
		f.created(inventoryReceipt(5, false, true), basic(false));
		assertEquals(1, f.feedback.content.size());
		assertEquals("5", countArgument(f.feedback.content.getFirst()));
		assertEquals(1, translationCount(f.feedback.content.getFirst(), "pingforit.spatial.inventory.uncertain"));
		assertTrue(f.feedback.ordinary.isEmpty());
		f.assertNoSourceOrNetworkWork();
	}

 @ParameterizedTest
 @ValueSource(strings = {"minecraft:chest", "minecraft:trapped_chest", "create:item_vault", "create:fluid_tank"})
 void groupedPropertyWireReceiptRequiresAcceptedFreshAnnotatedSection(String registry) {
  Fixture f = new Fixture(0);
  f.created(1, groupedSnapshot(registry), "Owner", PresentationReceiptContent.properties(List.of(EXTRA_FIRST)), basic(false));
  assertTrue(f.feedback.content.isEmpty()); assertTrue(f.feedback.ordinary.isEmpty());
  PresentationSection selected = extra(Map.of(FIRST, new PresentationValue.NumberValue(12)), Map.of(EXTRA_FIRST, "request"));
  f.runtime.onPresentationPacket(wire(PresentationS2CPacket.section(82, 1, 1, ID, selected)));
  f.section(1, ID, new PresentationSection(EXTRA, 1, selected.fields(), true, selected.annotations()));
  f.section(2, ID, extra(selected.fields(), Map.of()));
  assertTrue(f.feedback.content.isEmpty(), "wrong epoch, stale data and absent annotations cannot complete");
  f.section(3, ID, selected);
  assertEquals(1, f.feedback.content.size()); assertTrue(hasArgument(f.feedback.content.getFirst(), "12"));
  assertEquals(1, translationCount(f.feedback.content.getFirst(), "presentation.pingforit.type.request.display"));
  f.section(3, ID, selected); f.section(4, ID, selected); f.tick();
  assertEquals(1, f.feedback.content.size()); assertEquals(1, f.feedback.sounds.size());
  assertTrue(f.feedback.ordinary.isEmpty()); f.assertNoSourceOrNetworkWork();
 }

	@Test void groupedPropertyReceiptsShareOneHudBodyButKeepTheirOwnValuesColorsAndChat() throws ReflectiveOperationException {
		@NotNull Fixture f = new Fixture(200);
		@NotNull PresentationPropertyRef stress = PresentationPropertyRef.root(EXTRA, PresentationKineticFormat.STRESS_FIELD);
		@NotNull PresentationPropertyRef capacity = PresentationPropertyRef.root(EXTRA, PresentationKineticFormat.CAPACITY_FIELD);
		@NotNull MarkerSnapshot first = groupedSnapshot("minecraft:chest");
		Target.@NotNull BlockTarget otherHalf = new Target.BlockTarget(TARGET.dimensionId(), 2, 2, 3, "minecraft:chest");
		@NotNull MarkerSnapshot second = new MarkerSnapshot(new MarkerId(43), new UUID(3, 4), otherHalf, first.targetKey(),
			"entity_block", "danger", new MarkerAnchor(2, 2, 3), 2, 101);
		@NotNull MarkerSnapshot newer = new MarkerSnapshot(new MarkerId(44), new UUID(5, 6), otherHalf, first.targetKey(),
			"entity_block", "destroy", second.anchor(), 3, 102);
		@NotNull MarkerSnapshot ordinary = new MarkerSnapshot(new MarkerId(45), new UUID(7, 8), TARGET, first.targetKey(),
			"entity_block", "take", first.anchor(), 4, 103);

		try (@NotNull PropertyHud hud = new PropertyHud(f.runtime)) {
			f.propertyCreated(first, "Alice", stress, 12);
			f.winner(first);
			f.propertyCreated(second, "Bob", capacity, 80);
			f.created(1, ordinary, "Carol", PresentationReceiptContent.whole(), basic(false));
			@NotNull @Unmodifiable List<@NotNull PropertyRow> rows = hud.rowsForOnlyBody(first, 2);
			assertProperty(rows, stress, first, 12);
			assertProperty(rows, capacity, second, 80);
			assertNull(MarkerOverlayState.INSTANCE.renderViews().getFirst().getPresentation().property(capacity),
				"a sibling's row must not widen the body's grant");

			// Changing just WINNER switches the body, not the sources of its rows.
			f.winner(ordinary);
			rows = hud.rowsForOnlyBody(ordinary, 2);
			assertProperty(rows, stress, first, 12);
			assertProperty(rows, capacity, second, 80);
			assertEquals(2, f.feedback.content.size());
			assertEquals(List.of(ordinary), f.feedback.ordinary);

			// A delayed third property create predates the ordinary winner. A later
			// SECTION for the older selection updates its value, not its arrival rank.
			f.propertyCreated(newer, "Dan", stress, 47);
			f.section(2, first.id(), selectedNumber(stress, 19));
			f.section(2, second.id(), selectedNumber(capacity, 64));
			f.tick();
			rows = hud.rowsForOnlyBody(ordinary, 2);
			assertProperty(rows, stress, newer, 47);
			assertProperty(rows, capacity, second, 64);

			f.cancel(newer);
			rows = hud.rowsForOnlyBody(ordinary, 2);
			assertProperty(rows, stress, first, 19);
			assertProperty(rows, capacity, second, 64);
			f.cancel(second);
			assertProperty(hud.rowsForOnlyBody(ordinary, 1), stress, first, 19);
			f.cancel(first);
			hud.rowsForOnlyBody(ordinary, 0);

			assertEquals(List.of(ordinary), f.feedback.ordinary);
			assertEquals(3, f.feedback.content.size(), "winner, updates and fallback never re-send receipts");
			assertPropertyReceipt(f.feedback.content.get(0), "Alice", "12");
			assertPropertyReceipt(f.feedback.content.get(1), "Bob", "80");
			assertPropertyReceipt(f.feedback.content.get(2), "Dan", "47");
			f.assertNoSourceOrNetworkWork();
		}
	}

	@Test void droppedItemNeutralCountUpdatesWithoutItemIdAndRestoresAfterExplicitTakeover() throws ReflectiveOperationException {
		@NotNull Fixture f = new Fixture(200);
		@NotNull MarkerSnapshot primary = droppedItemSnapshot(42, "attention", 1);
		try (@NotNull PropertyHud hud = new PropertyHud(f.runtime)) {
			f.created(1, primary, "Alice", ITEM_REF, PresentationReceiptContent.whole(),
				droppedItemBasic(null, 64.0, Map.of()),
				Set.of(PresentationBasic.NAME, PresentationBasic.ITEM_COUNT), Set.of());
			assertItemCount(hud.itemCountFor(primary), primary, " x 64", false);
			assertEquals("Cobblestone", MarkerOverlayState.INSTANCE.renderViews().getFirst().getTargetName().getString(),
				"the suffix must not be written into the cached name");
			assertEquals(1, f.feedback.ordinary.size());
			assertTrue(f.feedback.content.isEmpty());

			f.section(2, primary.id(), droppedItemBasic(null, 65.0, Map.of()));
			assertItemCount(hud.itemCountFor(primary), primary, " x 65", false);

			@NotNull MarkerSnapshot sibling = droppedItemSnapshot(43, "danger", 2);
			f.winner(primary);
			f.created(1, sibling, "Bob", ITEM_REF, PresentationReceiptContent.whole(),
				droppedItemBasic(null, 99.0, Map.of()),
				Set.of(PresentationBasic.NAME, PresentationBasic.ITEM_COUNT), Set.of());
			assertItemCount(hud.itemCountFor(primary), primary, " x 65", false);

			@NotNull MarkerSnapshot explicit = droppedItemSnapshot(44, "danger", 3);
			f.created(1, explicit, "Carol", ITEM_REF, PresentationReceiptContent.properties(List.of(COUNT_REF)),
				droppedItemBasic(null, 17.0, Map.of(COUNT_REF, "attention")),
				Set.of(PresentationBasic.NAME, PresentationBasic.ITEM_COUNT), Set.of());
			assertItemCount(hud.itemCountFor(primary), explicit, " x 17", true);
			assertEquals(1, f.feedback.content.size());
			@NotNull Component countChat = f.feedback.content.getFirst();
			assertTrue(hasArgument(countChat, "17"), countChat::getString);
			assertEquals(1, translationCount(countChat, "presentation.pingforit.type.attention.display"));

			f.section(3, primary.id(), droppedItemBasic(null, 66.0, Map.of()));
			assertItemCount(hud.itemCountFor(primary), explicit, " x 17", true);
			f.cancel(explicit);
			assertItemCount(hud.itemCountFor(primary), primary, " x 66", false);
			f.section(4, primary.id(), new PresentationSection(BASIC, 1,
				Map.of(PresentationBasic.ITEM_COUNT, new PresentationValue.NumberValue(1)), false));
			assertItemCount(hud.itemCountFor(primary), primary, " x 1", false);
			assertEquals(1, translationCount(MarkerOverlayState.INSTANCE.renderViews().getFirst().getTargetName(),
				"pingforit.target.unknown"), "a count-only update cannot borrow a sibling's name");
			assertEquals(1, f.feedback.content.size(),
				"cancelling the suffix source never repeats or revokes its original chat");
			assertTrue(hasArgument(f.feedback.content.getFirst(), "17"));
			f.assertNoSourceOrNetworkWork();
		}
	}

	@ParameterizedTest
	@EnumSource(value = MarkerRemovalReason.class, names = {"CANCELLED", "EXPIRED"})
	void droppedItemSelectionsStayIndependentAcrossCountUpdatesAndRemoval(@NotNull MarkerRemovalReason reason)
		throws ReflectiveOperationException {
		@NotNull Fixture f = new Fixture(200);
		@NotNull MarkerSnapshot idMarker = droppedItemSnapshot(42, "attention", 1);
		@NotNull MarkerSnapshot oldCount = droppedItemSnapshot(43, "take", 2);
		@NotNull MarkerSnapshot newCount = droppedItemSnapshot(44, "danger", 3);
		try (@NotNull PropertyHud hud = new PropertyHud(f.runtime)) {
			f.created(1, idMarker, "Alice", ITEM_REF, PresentationReceiptContent.properties(List.of(ITEM_REF)),
				droppedItemBasic("minecraft:cobblestone", null, Map.of(ITEM_REF, "danger")),
				Set.of(PresentationBasic.NAME, PresentationBasic.ITEM_ID), Set.of());
			assertEquals(1, f.feedback.content.size());
			@NotNull Component idChat = f.feedback.content.getFirst();
			assertTrue(idChat.getString().contains("Alice"), idChat::getString);
			assertTrue(idChat.getString().contains("Cobblestone"), idChat::getString);
			assertTrue(hasArgument(idChat, "minecraft:cobblestone"), idChat::getString);
			assertEquals(1, translationCount(idChat, ContentChatTemplate.FIELD_KEY));
			assertEquals(1, translationCount(idChat, "presentation.pingforit.type.danger.display"));
			assertTrue(f.feedback.ordinary.isEmpty());
			assertNull(hud.itemCountFor(idMarker), "an item-id selection supplies no count");
			f.winner(idMarker);

			f.created(1, oldCount, "Bob", ITEM_REF, PresentationReceiptContent.properties(List.of(COUNT_REF)),
				droppedItemBasic(null, 31.0, Map.of(COUNT_REF, "danger")),
				Set.of(PresentationBasic.NAME, PresentationBasic.ITEM_COUNT), Set.of());
			assertEquals(2, f.feedback.content.size());
			@NotNull Component oldChat = f.feedback.content.get(1);
			assertTrue(oldChat.getString().contains("Bob"), oldChat::getString);
			assertTrue(hasArgument(oldChat, "31"), oldChat::getString);
			assertEquals(1, translationCount(oldChat, "presentation.pingforit.format.number"));
			assertEquals(1, translationCount(oldChat, "presentation.pingforit.type.danger.display"));
			assertItemCount(hud.itemCountFor(idMarker), oldCount, " x 31", true);

			f.created(1, newCount, "Carol", ITEM_REF, PresentationReceiptContent.properties(List.of(COUNT_REF)),
				droppedItemBasic(null, 17.0, Map.of(COUNT_REF, "attention")),
				Set.of(PresentationBasic.NAME, PresentationBasic.ITEM_COUNT), Set.of());
			assertEquals(3, f.feedback.content.size());
			@NotNull Component newChat = f.feedback.content.get(2);
			assertTrue(newChat.getString().contains("Carol"), newChat::getString);
			assertTrue(hasArgument(newChat, "17"), newChat::getString);
			assertEquals(1, translationCount(newChat, "presentation.pingforit.format.number"));
			assertEquals(1, translationCount(newChat, "presentation.pingforit.type.attention.display"));
			assertItemCount(hud.itemCountFor(idMarker), newCount, " x 17", true);

			f.section(2, oldCount.id(), droppedItemBasic(null, 45.0, Map.of(COUNT_REF, "danger")));
			f.section(2, newCount.id(), droppedItemBasic(null, 23.0, Map.of(COUNT_REF, "attention")));
			f.section(2, idMarker.id(), droppedItemBasic("minecraft:diamond", null, Map.of(ITEM_REF, "danger")));
			assertItemCount(hud.itemCountFor(idMarker), newCount, " x 23", true);
			assertEquals(3, f.feedback.content.size(), "updates never resend content chat");
			assertTrue(hasArgument(idChat, "minecraft:cobblestone"), "the sent id receipt keeps its original value");
			assertTrue(hasArgument(oldChat, "31"), "the sent count receipt keeps its original value");
			assertTrue(hasArgument(newChat, "17"), "the sent count receipt keeps its original value");

			f.remove(newCount, reason);
			assertItemCount(hud.itemCountFor(idMarker), oldCount, " x 45", true);
			assertEquals(3, f.feedback.content.size(), "removing the newer source repeats no chat");
			assertSame(newChat, f.feedback.content.get(2));

			f.remove(oldCount, reason);
			assertNull(hud.itemCountFor(idMarker), "without count selection or primary neutral count the suffix is omitted");
			assertEquals(3, f.feedback.content.size());
			assertTrue(f.feedback.ordinary.isEmpty());
			f.assertNoSourceOrNetworkWork();
		}
	}

	private static @NotNull PresentationSection selectedNumber(@NotNull PresentationPropertyRef ref, int value) {
		return extra(Map.of(ref.fieldId(), new PresentationValue.NumberValue(value)), Map.of(ref, "request"));
	}

	private static void assertPropertyReceipt(@NotNull Component message, @NotNull String author, @NotNull String originalValue) {
		assertTrue(message.getString().contains(author), message::getString);
		assertTrue(hasArgument(message, originalValue), message::getString);
	}

	private static void assertProperty(@NotNull @Unmodifiable List<@NotNull PropertyRow> rows,
		@NotNull PresentationPropertyRef ref, @NotNull MarkerSnapshot source, int value) {
		@NotNull PropertyRow row = rows.stream()
			.filter(candidate -> ref.equals(candidate.property().ref())).findFirst()
			.orElseThrow(() -> new AssertionError("Missing " + ref + " in " + rows));
		assertTrue(row.property().explicit());
		assertEquals(source.id(), row.sourceId());
		assertEquals(0xFF000000 | type(source.pingTypeId()).outlineColor(), row.markerArgb(),
			"use the source marker's color, not the winner or its request annotation");
		@NotNull String text = row.property().text();
		assertTrue(text.contains(Integer.toString(value)), text);
		assertFalse(text.contains("%"), "stress cannot borrow capacity from another marker: " + text);
	}

	private static @NotNull MarkerSnapshot droppedItemSnapshot(long id, @NotNull String pingType, long arrivalTick) {
		return new MarkerSnapshot(new MarkerId(id), new UUID(id, 99), DROPPED_TARGET, "dropped_item", pingType,
			new MarkerAnchor(1, 2, 3), arrivalTick, arrivalTick + 1000);
	}

	private static @NotNull PresentationSection droppedItemBasic(@Nullable String itemId, @Nullable Double count,
		@NotNull @Unmodifiable Map<@NotNull PresentationPropertyRef, @NotNull String> annotations) {
		@NotNull Map<@NotNull String, @NotNull PresentationValue> fields = new LinkedHashMap<>();
		fields.put(PresentationBasic.NAME, new PresentationValue.Text("{\"text\":\"Cobblestone\"}"));
		if (itemId != null) fields.put(PresentationBasic.ITEM_ID, new PresentationValue.Text(itemId));
		if (count != null) fields.put(PresentationBasic.ITEM_COUNT, new PresentationValue.NumberValue(count));
		return new PresentationSection(BASIC, 1, fields, false, annotations);
	}

	private static void assertItemCount(@Nullable PropertyRow row, @NotNull MarkerSnapshot source,
		@NotNull String text, boolean explicit) {
		assertNotNull(row);
		assertEquals(source.id(), row.sourceId());
		assertEquals(0xFF000000 | type(source.pingTypeId()).outlineColor(), row.markerArgb(),
			"the suffix uses its own source marker color");
		assertEquals(text, row.property().text());
		assertEquals(explicit, row.property().explicit(),
			"explicit() distinguishes an active count selection from the primary neutral count");
	}

 @ParameterizedTest
 @ValueSource(booleans = {false, true})
  void fluidSnapshotChatsBeforeFluidPolicyButNormalTrackingStillRequiresItsOwnLane(boolean groupedTank) {
  Fixture f = new Fixture(0);
  var kind = nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID;
  MarkerSnapshot snapshot = groupedTank ? groupedSnapshot("create:fluid_tank") : SNAPSHOT;
  var receipt = inventoryReceipt(kind, 80, true, false);
  f.created(1, snapshot, "Owner", receipt, basic(false));
  assertEquals(snapshot.targetKey(), f.runtime.store().marker(ID).orElseThrow().targetKey());
  var seed = new InventoryS2CPacket.Entry("fluid-token", "minecraft:water", "block.minecraft.water",
   "{\"version\":1,\"id\":\"minecraft:water\",\"name\":\"Water\"}", 80, 1, false, null, 0, false, "attention");
  var packet = InventoryS2CPacket.data(kind, InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID, 4, 1, 1, 0, 1, false,
   InventoryS2CPacket.Status.UPDATING, nx.pingwheel.common.presentation.inventory.InventoryChecksums.checksumEntries(kind, List.of(seed)), List.of(seed)).stamp(81, 1);
  f.runtime.onInventoryPacket(wire(packet));
  assertEquals(80, f.inventory.tracking(ID).entries().getFirst().count(), "CREATED seed is independent of lane POLICY");
  assertEquals(1, f.inventory.stats().trackedChannels(), "the frozen FLUID creation grant admits its own tracking domain");
  assertEquals(1, f.feedback.content.size());
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(kind, 7, 81, 1, Set.of("entity_block")));
  f.runtime.onInventoryPacket(wire(packet));
  assertEquals(80, f.inventory.tracking(ID).entries().getFirst().count());
  assertFalse(f.inventory.tracking(ID).complete()); assertEquals(1, f.feedback.content.size());
  var fresh = new InventoryS2CPacket.Entry(seed.key(), seed.itemId(), seed.label(), seed.displayJson(), 82, 2, false, null, 0, false, "attention");
  var complete = wire(InventoryS2CPacket.data(kind, InventoryS2CPacket.Kind.STREAM, 7, 0, ID, 4, 1, 2, 0, 1, true,
   InventoryS2CPacket.Status.READY, nx.pingwheel.common.presentation.inventory.InventoryChecksums.checksumEntries(kind, List.of(fresh)), List.of(fresh)).stamp(81, 1));
  f.runtime.onInventoryPacket(complete);
  assertEquals(1, f.feedback.content.size());
  assertEquals(1, translationCount(f.feedback.content.getFirst(), "presentation.pingforit.format.fluid_amount"));
  assertEquals(1, translationCount(f.feedback.content.getFirst(), "pingforit.inventory.quantity.approximate"));
  f.runtime.onInventoryPacket(complete);
  f.created(2, snapshot, "Replay", receipt, basic(false)); f.tick();
  assertEquals(snapshot.targetKey(), f.runtime.store().marker(ID).orElseThrow().targetKey());
  assertEquals(1, f.feedback.content.size()); assertTrue(f.feedback.ordinary.isEmpty()); f.assertNoSourceOrNetworkWork();
 }

 @Test void laterLaneDenialKeepsFrozenSeedButDoesNotRewriteOrRepeatSentChat() {
  Fixture f = new Fixture(200);
  var fluid = nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID;
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(fluid, 7, 81, 1, Set.of("entity_block")));
  f.created(inventoryReceipt(80, true, false), basic(false));
		assertEquals(Optional.of(InventoryResourceKind.ITEM), f.inventory.trackingKind(ID), "CREATED binds only its scoped lane and seed");
  for (var kind : nx.pingwheel.common.presentation.inventory.InventoryResourceKind.values())
   f.runtime.onInventoryPacket(InventoryS2CPacket.policy(kind, 7, 81, 1, Set.of()));
  assertEquals(Optional.of(true), f.inventory.receiptAuthorization(ID, 81, 1, "entity_block"),
    "POLICY denial is not a marker content grant revocation");
  assertNotNull(f.inventory.creationSnapshot(ID));
  assertEquals(80, f.inventory.tracking(ID).entries().getFirst().count());
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of("entity_block")));
  f.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 1, List.of(item(96, 1)), 1));
  assertTrue(f.inventory.tracking(ID).complete(), "fresh tracking remains independently authorized after re-allow");
  f.created(2, SNAPSHOT, "Replay", inventoryReceipt(80, true, false), basic(false)); f.tick();
		assertEquals(1, f.feedback.content.size(), "already sent snapshot chat survives a later lane denial and replay");
  assertTrue(f.feedback.ordinary.isEmpty()); assertEquals(1, f.feedback.sounds.size()); f.assertNoSourceOrNetworkWork();
 }

 @Test void unrelatedItemDenialDoesNotRevokeFluidCreationAuthority() {
  Fixture f = new Fixture(200);
  var kind = nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID;
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(kind, 7, 81, 1, Set.of("entity_block")));
  f.created(inventoryReceipt(kind, 80, true, false), basic(false));
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of()));
		assertEquals(Optional.of(true), f.inventory.receiptAuthorization(ID, 81, 1, "entity_block"), "the receipt is scoped to its accepted FLUID snapshot");
  var entry = new InventoryS2CPacket.Entry("fluid", "minecraft:water", "block.minecraft.water", null, 81, 1, false, null, 0, false, "attention");
  f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(kind, InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID, 4, 1, 1, 0, 1,
   true, InventoryS2CPacket.Status.READY, nx.pingwheel.common.presentation.inventory.InventoryChecksums.checksumEntries(kind, List.of(entry)), List.of(entry)).stamp(81, 1)));
		assertEquals(1, f.feedback.content.size()); assertTrue(f.feedback.ordinary.isEmpty()); f.assertNoSourceOrNetworkWork();
 }

 @ParameterizedTest
 @CsvSource({"ITEM,true", "ITEM,false", "FLUID,true", "FLUID,false"})
  void oldLaneDenialAllowsOnlyNewSnapshotUntilTrackingPolicyCatchesUp(InventoryResourceKind kind, boolean statusFirst) {
   Fixture f = new Fixture(200);
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(kind, 7, 81, 1, Set.of()));
  var receipt = inventoryReceipt(kind, 5, false, true);
  f.created(receipt, basic(false));
  assertEquals(Optional.of(false), f.inventory.authorization(kind, 81, 1, "entity_block"));
  assertEquals(Optional.of(kind), f.inventory.trackingKind(ID));
  assertEquals(5, f.inventory.tracking(ID).entries().getFirst().count());
  assertEquals(Optional.of(true), f.inventory.receiptAuthorization(ID, 81, 1, "entity_block"));
  assertEquals(1, f.feedback.content.size());
  var entry = kind == InventoryResourceKind.ITEM ? item(9, 1)
   : new InventoryS2CPacket.Entry("fluid", "minecraft:water", "block.minecraft.water", null, 9, 1, false, null, 0, false, "attention");
  var fresh = wire(InventoryS2CPacket.data(kind, InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID, 4, 1, 1, 0, 1,
   true, InventoryS2CPacket.Status.READY, InventoryChecksums.checksumEntries(kind, List.of(entry)), List.of(entry)).stamp(81, 1));
  f.runtime.onInventoryPacket(fresh);
  assertEquals(1, f.inventory.stats().trackedChannels(), "the frozen receipt grant admits its own tracking domain");
  assertEquals(9, f.inventory.tracking(ID).entries().getFirst().count());
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(kind, 7, 81, 1, Set.of("entity_block")));
  f.created(2, SNAPSHOT, "Refresh", receipt, basic(false));
  if (statusFirst) {
   f.runtime.onInventoryPacket(wire(InventoryS2CPacket.status(kind, 7, 0, ID, 4, 1, 0,
    InventoryS2CPacket.Status.UPDATING, 0).stamp(81, 1)));
   assertEquals(kind, f.inventory.trackingKind(ID).orElseThrow());
   assertEquals(Optional.of(true), f.inventory.receiptAuthorization(ID, 81, 1, "entity_block"));
  }
  f.runtime.onInventoryPacket(fresh);
  assertTrue(f.inventory.tracking(ID).complete(), "receipt history does not revoke currently allowed tracking");
  assertEquals(9, f.inventory.tracking(ID).entries().getFirst().count());
		assertEquals(Optional.of(true), f.inventory.receiptAuthorization(ID, 81, 1, "entity_block"));
		assertEquals(1, f.feedback.content.size());
  f.runtime.onInventoryPacket(fresh); f.tick();
  f.created(3, SNAPSHOT, "Replay", receipt, basic(false));
		assertEquals(1, f.feedback.content.size());
  assertEquals(1, f.feedback.sounds.size()); assertTrue(f.feedback.ordinary.isEmpty()); f.assertNoSourceOrNetworkWork();
 }

 @ParameterizedTest
 @ValueSource(booleans = {false, true})
  void sableFluidRebaselineKeepsClosedQuantityUntilEveryFreshPartWithoutChangingChat(boolean completed) {
  Fixture f = new Fixture(200);
  var kind = InventoryResourceKind.FLUID;
  f.runtime.onInventoryPacket(InventoryS2CPacket.policy(kind, 7, 81, 1, Set.of("entity_block")));
  Target sable = Target.ExternalBlockTarget.committed("minecraft:overworld", "sable", "tracking", "minecraft:chest", "opaque", true);
  var marker = new MarkerSnapshot(ID, SNAPSHOT.owner(), sable, "entity_block", "attention", SNAPSHOT.anchor(), 1, 100);
  f.created(1, marker, "Owner", inventoryReceipt(kind, 80, true, false), basic(false));
  var seed = new InventoryS2CPacket.Entry("fluid", "minecraft:water", "block.minecraft.water", null, 80, 1, false, null, 0, false, "attention");
  f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(kind, InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID, 4, 1, 1, 0, 1,
   completed, completed ? InventoryS2CPacket.Status.READY : InventoryS2CPacket.Status.UPDATING,
   InventoryChecksums.checksumEntries(kind, List.of(seed)), List.of(seed)).stamp(81, 1)));
		assertEquals(1, f.feedback.content.size(), "CREATED snapshot chat is immediate");
  f.runtime.onInventoryPacket(wire(InventoryS2CPacket.status(kind, 7, 0, ID, 5, 2, 0, InventoryS2CPacket.Status.UPDATING, 0).stamp(81, 1)));
		if (completed) f.section(2, ID, basic(false));
  assertEquals(80, f.inventory.tracking(ID).entries().getFirst().count());
  assertFalse(f.inventory.tracking(ID).grey()); assertFalse(f.inventory.tracking(ID).complete());
  var fresh = new InventoryS2CPacket.Entry(seed.key(), seed.itemId(), seed.label(), null, 162, 2, false, null, 0, false, "attention");
  long checksum = InventoryChecksums.checksumEntries(kind, List.of(fresh));
  f.runtime.onInventoryPacket(wire(InventoryS2CPacket.status(kind, 7, 0, ID, 5, 2, 1, InventoryS2CPacket.Status.READY, checksum).stamp(81, 1)));
  f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(kind, InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID, 5, 2, 1, 1, 2,
   true, InventoryS2CPacket.Status.READY, checksum, List.of(fresh)).stamp(81, 1)));
  f.tick();
  assertEquals(InventoryS2CPacket.Status.UPDATING, f.inventory.tracking(ID).status());
		assertEquals(80, f.inventory.tracking(ID).entries().getFirst().count()); assertEquals(1, f.feedback.content.size());
  f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(kind, InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID, 5, 2, 1, 0, 2,
   true, InventoryS2CPacket.Status.READY, checksum, List.of()).stamp(81, 1)));
  assertEquals(162, f.inventory.tracking(ID).entries().getFirst().count());
		assertTrue(f.inventory.tracking(ID).complete()); assertEquals(1, f.feedback.content.size());
  assertTrue(f.feedback.ordinary.isEmpty()); f.assertNoSourceOrNetworkWork();
 }

 @Test void inventorySchemaMismatchSuppressesContentWithoutDisablingBasicReceipts() {
  Fixture f = new Fixture(0, null, false);
  f.created(inventoryReceipt(80, true, false), basic(false));
  assertTrue(f.inventory.schemaUnavailable()); assertTrue(f.inventory.ready());
  assertFalse(f.inventory.ready(InventoryResourceKind.ITEM));
  assertEquals(ClientInventory.NO_REQUEST, f.inventory.open(TARGET, BlockFace.NORTH, "entity_block"));
  f.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 1, List.of(item(96, 1)), 1));
  assertTrue(f.feedback.content.isEmpty()); assertTrue(f.inventory.tracking(ID).entries().isEmpty());
  MarkerSnapshot other = new MarkerSnapshot(new MarkerId(43), SNAPSHOT.owner(), TARGET, "entity_block", "attention",
   SNAPSHOT.anchor(), 1, 100);
  f.created(1, other, "Author", PresentationReceiptContent.whole(), basic(false));
  assertTrue(f.presentation.ready()); assertEquals(1, f.feedback.ordinary.size());
		assertEquals(1, f.feedback.sounds.size()); f.assertNoSourceOrNetworkWork();
 }

 @ParameterizedTest
 @ValueSource(strings = {"minecraft:chest", "minecraft:trapped_chest", "create:item_vault"})
  void groupedInventorySeedSurvivesSameEpochResetAndExpiryFencesLateData(String registry) {
  for (boolean reset : new boolean[] {true, false}) {
   Fixture f = new Fixture(200);
   MarkerSnapshot grouped = groupedSnapshot(registry);
   f.created(1, grouped, "Owner", inventoryReceipt(80, true, false), basic(false));
   f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
    4, 1, 1, 0, 1, false, InventoryS2CPacket.Status.UPDATING, 0, List.of(item(96, 1))).stamp(81, 1)));
   if (reset) {
    f.reset(2, BASIC_FIELDS);
    f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 2, Set.of("entity_block")));
    f.created(2, grouped, "Replay", inventoryReceipt(80, true, false), basic(false));
   } else {
    f.runtime.onPresentationPacket(wire(PresentationS2CPacket.removed(81, 1, ID, MarkerRemovalReason.EXPIRED)));
    assertTrue(f.runtime.store().marker(ID).orElseThrow().isStale());
    assertEquals(grouped.targetKey(), f.runtime.store().marker(ID).orElseThrow().targetKey());
   }
   f.runtime.onInventoryPacket(wire(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
    reset ? 9 : 4, 1, 2, 0, 1, true, InventoryS2CPacket.Status.READY, 0, List.of(item(97, 2)))
     .stamp(81, f.presentation.sessionView())));
   f.tick();
   if (reset) assertTrue(f.inventory.tracking(ID).complete(), "new-view accepted data still cannot restart a receipt");
   else assertTrue(f.inventory.tracking(ID).entries().isEmpty(), "expiry fences late tracking data");
   if (reset) assertNotNull(f.inventory.creationSnapshot(ID), "same-epoch reset keeps the frozen creation seed");
   else assertNull(f.inventory.creationSnapshot(ID));
   assertEquals(1, f.feedback.content.size()); assertEquals("80", countArgument(f.feedback.content.getFirst()));
   assertTrue(f.feedback.ordinary.isEmpty());
   assertEquals(1, f.feedback.sounds.size()); f.assertNoSourceOrNetworkWork();
  }
 }

 @ParameterizedTest
 @ValueSource(strings = {"minecraft:chest", "minecraft:trapped_chest", "create:item_vault", "create:fluid_tank"})
 void groupedWholeWireReceiptRemainsImmediateAndExactlyOnce(String registry) {
  Fixture f = new Fixture(0);
  MarkerSnapshot grouped = groupedSnapshot(registry);
  f.created(1, grouped, "Owner", PresentationReceiptContent.whole(), basic(false));
  f.created(2, grouped, "Replay", PresentationReceiptContent.whole(), basic(false));
  assertEquals(List.of(grouped), f.feedback.ordinary); assertEquals(1, f.feedback.sounds.size());
  assertTrue(f.feedback.content.isEmpty()); f.assertNoSourceOrNetworkWork();
 }

 @ParameterizedTest
 @ValueSource(booleans = {false, true})
 void tankWinnerBeforeCreatedConvergesAndIndependentRemovalRevealsOriginalOtherHit(boolean lostRemoval) {
  Fixture f = new Fixture(200);
  MarkerSnapshot first = groupedSnapshot("create:fluid_tank");
  var otherHit = new Target.BlockTarget(first.target().dimensionId(), 2, 3, 3, "create:fluid_tank");
  var second = new MarkerSnapshot(new MarkerId(43), new UUID(3, 4), otherHit, first.targetKey(), "entity_block", "danger",
   new MarkerAnchor(2.5, 3.5, 3.5), 2, 10);
  f.runtime.onPresentationPacket(wire(PresentationS2CPacket.winner(81, 1, first.targetKey(), Optional.of(second.id()))));
  assertTrue(f.runtime.store().allMarkers().isEmpty());
  assertTrue(f.runtime.store().outlineWinnersInDimension(TARGET.dimensionId()).isEmpty());
  f.created(1, first, "First owner", PresentationReceiptContent.whole(), basic(false));
  assertTrue(f.runtime.store().winnerMarker(first.targetKey()).isEmpty(), "an unknown winner does not expose a losing record");
  f.created(1, second, "Second owner", PresentationReceiptContent.whole(), basic(false));
  assertEquals(second.id(), f.runtime.store().winnerMarker(first.targetKey()).orElseThrow().id());
  assertEquals(otherHit, f.runtime.store().winnerMarker(first.targetKey()).orElseThrow().target());
  assertEquals(second.anchor(), f.runtime.store().winnerMarker(first.targetKey()).orElseThrow().anchor());
  f.runtime.onPresentationPacket(wire(PresentationS2CPacket.winner(82, 1, first.targetKey(), Optional.of(first.id()))));
  assertEquals(second.id(), f.runtime.store().winnerMarker(first.targetKey()).orElseThrow().id(), "a stale session cannot change the tank winner");
  long deadline = f.runtime.store().marker(second.id()).orElseThrow().displayExpiresAtLocalTick();
  f.created(2, second, "Replay", PresentationReceiptContent.whole(), basic(false));
  assertEquals(deadline, f.runtime.store().marker(second.id()).orElseThrow().displayExpiresAtLocalTick());
  if (lostRemoval) {
   for (int tick = 0; tick < 48; tick++) f.tick();
  } else {
   f.runtime.onPresentationPacket(wire(PresentationS2CPacket.removed(81, 1, second.id(), MarkerRemovalReason.CANCELLED)));
  }
  assertTrue(f.runtime.store().marker(second.id()).isEmpty());
  var survivor = f.runtime.store().marker(first.id()).orElseThrow();
  assertEquals(first.id(), survivor.id()); assertEquals(first.target(), survivor.target());
  assertEquals(first.anchor(), survivor.anchor()); assertEquals(first.targetKey(), survivor.targetKey());
  if (lostRemoval) assertEquals(first.id(), f.runtime.store().winnerMarker(first.targetKey()).orElseThrow().id());
  else assertTrue(f.runtime.store().winnerMarker(first.targetKey()).isEmpty(), "explicit removal waits for the server's separate winner update");
  f.runtime.onPresentationPacket(wire(PresentationS2CPacket.winner(81, 1, first.targetKey(), Optional.of(first.id()))));
  assertEquals(first.id(), f.runtime.store().winnerMarker(first.targetKey()).orElseThrow().id());
  assertEquals(2, f.feedback.sounds.size()); assertEquals(2, f.feedback.ordinary.size());
  assertTrue(f.feedback.content.isEmpty()); f.assertNoSourceOrNetworkWork();
 }

 private static MarkerSnapshot groupedSnapshot(String registry) {
  Target.BlockTarget hit = new Target.BlockTarget(TARGET.dimensionId(), 1, 2, 3, registry);
  TargetKey key = switch (registry) {
   case "create:item_vault" -> new TargetKey.VaultKey(hit.dimensionId(), -5, 2, 3, registry);
   case "create:fluid_tank" -> new TargetKey.CreateTankKey(hit.dimensionId(), -5, 2, 3, registry);
   default -> new TargetKey.DoubleChestKey(hit.dimensionId(), 1, 2, 3, 2, 2, 3, registry);
  };
  return new MarkerSnapshot(ID, SNAPSHOT.owner(), hit, key, "entity_block", "attention", SNAPSHOT.anchor(), 1, 100);
 }

 private static PresentationS2CPacket wire(PresentationS2CPacket packet) {
  var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
  try {
   packet.write(buffer);
   PresentationS2CPacket decoded = PresentationS2CPacket.readSafe(buffer);
   assertFalse(decoded.isCorrupt()); assertFalse(buffer.isReadable());
   return decoded;
  } finally { buffer.release(); }
 }

 private static InventoryS2CPacket wire(InventoryS2CPacket packet) {
  var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
  try {
   packet.write(buffer);
   InventoryS2CPacket decoded = InventoryS2CPacket.readSafe(buffer);
   assertFalse(decoded.isCorrupt()); assertFalse(buffer.isReadable());
   return decoded;
  } finally { buffer.release(); }
 }

 @Test void nullableSelectionStaysWholeAndMixedSelectionCarriesOnlyTheAnnotatedRef() {
  // Nullable-only: the real projector keeps the ordinary whole receipt, so the
  // server-shaped unannotated value inserts, sounds, and chats exactly once.
  Fixture whole = new Fixture(0);
  var wholeContent = PresentationReceiptProjector.project(
   List.of(PresentationPropertySelection.of(NAME)), false, false, true, ref -> true);
  assertEquals(PresentationReceiptContent.Kind.WHOLE, wholeContent.kind());
  whole.created(wholeContent, basic(false));
  assertEquals(1, whole.feedback.sounds.size());
  assertEquals(1, whole.feedback.ordinary.size());
  assertTrue(whole.feedback.content.isEmpty());
  assertTrue(whole.runtime.store().marker(ID).isPresent(), "the accepted nullable initial inserts the marker");
  assertEquals(new PresentationValue.Text("{\"text\":\"Chest\"}"), whole.presentation.view(ID).property(NAME));

  // Mixed: only the annotated ref is content authority; the initial is accepted
  // with the nullable value present and unannotated, the whole line stays
  // suppressed, and exactly one content line appears when its data arrives.
  Fixture mixed = new Fixture(0);
  var mixedContent = PresentationReceiptProjector.project(
   List.of(PresentationPropertySelection.of(NAME), PresentationPropertySelection.of(CUSTOM, "request")),
   false, false, true, ref -> true);
  assertEquals(PresentationReceiptContent.Kind.PROPERTIES, mixedContent.kind());
  assertEquals(List.of(CUSTOM), mixedContent.selectedRefs());
  mixed.created(mixedContent, basic(false));
  assertEquals(1, mixed.feedback.sounds.size());
  assertTrue(mixed.feedback.ordinary.isEmpty(), "a content receipt never shows the whole line");
  assertTrue(mixed.feedback.content.isEmpty(), "the annotated value has not arrived yet");
  mixed.section(2, ID, new PresentationSection(BASIC, 1, Map.of(PresentationBasic.NAME,
   new PresentationValue.Text("{\"text\":\"Chest\"}"), PresentationBasic.CUSTOM_NAME,
   new PresentationValue.Text("Custom")), false, Map.of(CUSTOM, "request")));
  assertEquals(1, mixed.feedback.content.size());
  assertTrue(hasArgument(mixed.feedback.content.getFirst(), "Custom"));
  mixed.section(3, ID, new PresentationSection(BASIC, 1, Map.of(PresentationBasic.NAME,
   new PresentationValue.Text("{\"text\":\"Chest\"}"), PresentationBasic.CUSTOM_NAME,
   new PresentationValue.Text("Custom")), false, Map.of(CUSTOM, "request")));
  assertEquals(1, mixed.feedback.content.size(), "a repeated section cannot emit a second content line");
  assertEquals(1, mixed.feedback.sounds.size());
  whole.assertNoSourceOrNetworkWork(); mixed.assertNoSourceOrNetworkWork();
 }

 @Test void nonBasicSelectionsArriveSeparatelyAndOnlyTheCompleteCurrentSetEmits() {
  Fixture f = new Fixture(0);
  var content = PresentationReceiptContent.properties(List.of(HEALTH, EXTRA_FIRST, EXTRA_SECOND));
  f.created(content, basic(false));
  assertEquals(1, f.feedback.sounds.size()); assertTrue(f.feedback.ordinary.isEmpty());
  f.section(1, ID, extra(Map.of(FIRST, new PresentationValue.NumberValue(12)), Map.of(EXTRA_FIRST, "danger")));
  f.section(2, ID, basic(true));
  f.tick();
  assertTrue(f.feedback.content.isEmpty(), "one arrived non-Basic ref must not produce a partial list");
  f.section(2, ID, extra(Map.of(FIRST, new PresentationValue.NumberValue(15), SECOND, new PresentationValue.NumberValue(24)),
   Map.of(EXTRA_FIRST, "danger", EXTRA_SECOND, "request")));
  assertEquals(1, f.feedback.content.size());
  assertTrue(hasArgument(f.feedback.content.getFirst(), "15"));
  assertTrue(hasArgument(f.feedback.content.getFirst(), "24"));
  f.section(3, ID, extra(Map.of(FIRST, new PresentationValue.NumberValue(16), SECOND, new PresentationValue.NumberValue(25)),
   Map.of(EXTRA_FIRST, "danger", EXTRA_SECOND, "request")));
  assertEquals(1, f.feedback.content.size()); assertEquals(1, f.feedback.sounds.size());
  f.assertNoSourceOrNetworkWork();
 }

 @Test void multiPropertyReceiptUsesTheLocalizedOuterAndEntryTemplatesThroughTheRuntimeWiring() throws IOException {
  Map<String, String> merged = new LinkedHashMap<>();
  Set<String> selectedLocaleKeys = new HashSet<>();
  try (InputStream stream = ClientPingRuntimeContentReceiptTest.class.getClassLoader()
   .getResourceAsStream("assets/pingforit/lang/zh_cn.json")) {
   assertNotNull(stream);
   Language.loadFromJson(stream, (key, value) -> { merged.put(key, value); selectedLocaleKeys.add(key); });
  }
  PingType attention = type("attention"), danger = type("danger");
  String selectedEntryOverride = ContentChatTemplate.entryOverrideKey(attention);
  merged.put(selectedEntryOverride, "override {type} {content}");
  selectedLocaleKeys.add(selectedEntryOverride);
  // The merged language carries fallback-locale values; the selected-locale-only
  // presence check must never select this en_us-only entry override.
  merged.put(ContentChatTemplate.entryOverrideKey(danger), "en-only {type} {content}");

  Language previous = Language.getInstance();
  Language.inject(new MapLanguage(merged));
  try {
   Fixture f = new Fixture(200, ClientPingRuntime.contentChatTemplates(selectedLocaleKeys::contains));
   f.created(PresentationReceiptContent.properties(List.of(EXTRA_FIRST, EXTRA_SECOND)), basic(false));
   assertEquals(1, f.feedback.sounds.size());
   assertTrue(f.feedback.ordinary.isEmpty(), "a content receipt never shows the whole line");
   assertTrue(f.feedback.content.isEmpty(), "the selected values have not arrived yet");
   assertTrue(f.runtime.store().marker(ID).isPresent(), "the accepted initial inserts the marker");

   f.section(1, ID, extra(Map.of(FIRST, new PresentationValue.NumberValue(12)), Map.of(EXTRA_FIRST, "attention")));
   f.tick();
   assertTrue(f.feedback.content.isEmpty(), "a partial property list never emits");

   f.section(2, ID, extra(Map.of(FIRST, new PresentationValue.NumberValue(12), SECOND, new PresentationValue.NumberValue(15)),
    Map.of(EXTRA_FIRST, "attention", EXTRA_SECOND, "danger")));
   assertEquals(1, f.feedback.content.size(), "the complete set emits exactly one content message");
   Component message = f.feedback.content.getFirst();
   String text = message.getString();
   assertTrue(text.startsWith("Owner: 请求对 Chest 的以下内容执行操作："),
    () -> "the localized outer template owns the list grammar: " + text);
   assertTrue(text.contains("override 注意"), () -> "the selected-locale entry override is used: " + text);
   assertFalse(text.contains("en-only"), () -> "an en_us-only fallback override is never inherited: " + text);
   assertTrue(text.contains("危险 Second：15"), () -> "an absent override falls back to the localized entry: " + text);
   assertEquals(1, occurrences(text, "注意"));
   assertEquals(1, occurrences(text, "危险"));
   assertEquals(1, occurrences(text, "Owner"));
   assertEquals(1, occurrences(text, "Chest"));
   assertOnlyTypesColored(message, null, Map.of("attention", attention, "danger", danger));

   f.section(3, ID, extra(Map.of(FIRST, new PresentationValue.NumberValue(13), SECOND, new PresentationValue.NumberValue(16)),
    Map.of(EXTRA_FIRST, "attention", EXTRA_SECOND, "danger")));
   f.tick();
   assertEquals(1, f.feedback.content.size(), "later updates never repeat the receipt");
   assertEquals(1, f.feedback.sounds.size());
   assertTrue(f.feedback.ordinary.isEmpty());
   f.assertNoSourceOrNetworkWork();
  } finally {
   Language.inject(previous);
  }
 }

 @Test void laterPreviewAndPartialBaselineCannotAlterImmediateSnapshotChat() {
  Fixture f = new Fixture(0);
  f.created(inventoryReceipt(80, true, false), basic(false));
  assertEquals(1, f.feedback.sounds.size()); assertTrue(f.feedback.ordinary.isEmpty());
  long preview = f.inventory.open(TARGET, BlockFace.NORTH, "entity_block");
  f.runtime.onInventoryPacket(InventoryS2CPacket.opened(7, 81, 1, preview, 3));
  f.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, preview, null,
   2, 1, 1, 0, 1, true, InventoryS2CPacket.Status.READY, 0, List.of(item(123, 1))).stamp(81, 1));
  assertEquals(123, f.inventory.preview(preview).entries().getFirst().count());
  f.sent.clear(); // Opening the explicit preview above, not receipt processing, owns that OPEN.
  f.runtime.onInventoryPacket(InventoryS2CPacket.status(7, 0, ID, 4, 1, 1,
   InventoryS2CPacket.Status.READY, 0).stamp(81, 1));
  assertEquals(1, f.feedback.content.size()); assertFalse(f.inventory.tracking(ID).complete());
  f.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 2, 1, List.of(item(96, 1)), 1));
  assertEquals(1, f.feedback.content.size()); assertFalse(f.inventory.tracking(ID).complete());
  f.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 1, 2, 1, List.of(), 1));
  assertEquals(1, f.feedback.content.size());
  assertEquals("80", countArgument(f.feedback.content.getFirst()));
  f.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.STREAM, 0, 1, 2, List.of(item(97, 2)), 1));
  assertEquals(97, f.inventory.tracking(ID).entries().getFirst().count());
  f.created(2, SNAPSHOT, "Replay", inventoryReceipt(80, true, false), basic(false));
  f.tick(); assertEquals(1, f.feedback.content.size()); assertEquals(1, f.feedback.sounds.size());
  f.assertNoSourceOrNetworkWork();
 }

 @Test void sameEpochResetKeepsPendingReceiptAndStillFencesOldViewPackets() {
  Fixture f = new Fixture(200);
  f.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  f.runtime.onPresentationPacket(PresentationS2CPacket.reset(81, 1, Map.of()));
  assertEquals(1, f.presentation.sessionView(), "rejected equal-view reset is inert");
  f.reset(2, BASIC_FIELDS);
  f.section(2, ID, basic(true), 1); // old view
  f.created(2, SNAPSHOT, "New owner", PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  f.section(3, ID, basic(true), 2);
  f.tick(); assertEquals(1, f.feedback.content.size(),
   "a same-epoch reset does not cancel an in-flight marker receipt");
  assertTrue(f.feedback.ordinary.isEmpty());
  assertEquals(1, f.feedback.sounds.size()); f.assertNoSourceOrNetworkWork();
 }

 @Test void expiredVisualRecordRejectsLateInventoryAndCannotRestart() {
  Fixture f = new Fixture(200);
  f.created(inventoryReceipt(80, true, false), basic(false));
  f.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
   4, 1, 1, 0, 1, false, InventoryS2CPacket.Status.UPDATING, 0, List.of(item(96, 1))).stamp(81, 1));
  assertEquals(1, f.inventory.stats().trackedChannels());
  assertEquals(1, f.inventory.tracking(ID).entries().size(), "expiry starts with a visible retained quantity");
		assertEquals(80, f.inventory.tracking(ID).entries().getFirst().count());
  assertEquals(InventoryS2CPacket.Status.UPDATING, f.inventory.tracking(ID).status());
  assertFalse(f.inventory.tracking(ID).grey());
  assertFalse(f.inventory.tracking(ID).complete());
  assertEquals(1, f.feedback.content.size(), "the provisional count has already produced its one snapshot receipt");
  f.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.STREAM, 7, 0, ID,
   5, 2, 2, 0, 1, true, InventoryS2CPacket.Status.READY, 0, List.of(item(97, 2))).stamp(81, 1));
  assertEquals(1, f.inventory.stats().unknownSessions(), "expiry also starts with a buffered future baseline");

  f.runtime.onPresentationPacket(PresentationS2CPacket.removed(81, 1, ID, MarkerRemovalReason.EXPIRED));
  assertTrue(f.runtime.store().marker(ID).orElseThrow().isStale());
  assertTrue(f.runtime.store().isAuthoritativelyRemoved(ID));
  assertTrue(f.runtime.store().renderMarkers().stream().anyMatch(marker -> marker.id().equals(ID)),
   "authoritative expiry preserves the independent stale visual");
  assertEquals(0, f.inventory.stats().trackedChannels());
  assertEquals(0, f.inventory.stats().unknownSessions());
  assertTrue(f.inventory.tracking(ID).entries().isEmpty());
  assertFalse(f.inventory.tracking(ID).complete());

  long fenced = f.inventory.stats().fencedPackets();
  f.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 1, List.of(item(96, 1)), 1));
  f.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.STREAM, 7, 0, ID,
   5, 2, 2, 0, 1, true, InventoryS2CPacket.Status.READY, 0, List.of(item(97, 2))).stamp(81, 1));
  f.runtime.onInventoryPacket(InventoryS2CPacket.status(7, 0, ID, 5, 2, 2,
   InventoryS2CPacket.Status.READY, 0).stamp(81, 1));
  f.runtime.onInventoryPacket(InventoryS2CPacket.heartbeat(7, 0, ID, 5, 2, 2, 0).stamp(81, 1));
  assertEquals(fenced + 4, f.inventory.stats().fencedPackets(), "removed marker admission rejects data and controls");
  f.created(2, SNAPSHOT, "Replay", inventoryReceipt(80, true, false), basic(false));
  f.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 3, List.of(item(99, 3)), 1));
  f.tick();
  assertTrue(f.runtime.store().marker(ID).orElseThrow().isStale(), "a delayed create cannot revive the marker");
  assertTrue(f.runtime.store().renderMarkers().stream().anyMatch(marker -> marker.id().equals(ID)));
  assertEquals(0, f.inventory.stats().trackedChannels(), "a delayed create cannot restore inventory admission");
  assertEquals(0, f.inventory.stats().unknownSessions());
  assertTrue(f.inventory.tracking(ID).entries().isEmpty());
  assertEquals(1, f.feedback.content.size()); assertFalse(f.inventory.tracking(ID).complete());
  assertTrue(f.feedback.ordinary.isEmpty());
  assertEquals(1, f.feedback.sounds.size()); f.assertNoSourceOrNetworkWork();
 }

 @Test void hardRemovalEvictionAndDisconnectFenceLateCompletion() {
  Fixture hard = new Fixture(200);
  hard.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  hard.runtime.applyRemoved(ID, MarkerRemovalReason.CANCELLED);
  hard.section(2, ID, basic(true));
  assertTrue(hard.runtime.store().marker(ID).isEmpty()); assertTrue(hard.feedback.content.isEmpty());

  Fixture evicted = new Fixture(200);
  evicted.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  evicted.runtime.store().clear(); evicted.presentation.evict(ID);
  evicted.tick();
  evicted.created(2, SNAPSHOT, "Replay", PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  assertTrue(evicted.runtime.store().marker(ID).isEmpty()); assertTrue(evicted.feedback.content.isEmpty());

  Fixture disconnected = new Fixture(200);
  disconnected.created(inventoryReceipt(80, true, false), basic(false));
  disconnected.runtime.close();
  disconnected.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 1, List.of(item(96, 1)), 1));
  disconnected.section(2, ID, basic(true));
  assertEquals(1, disconnected.feedback.content.size()); assertFalse(disconnected.presentation.ready());
  hard.assertNoSourceOrNetworkWork(); evicted.assertNoSourceOrNetworkWork(); disconnected.assertNoSourceOrNetworkWork();
 }

 @Test void fallbackStaleAndFinalDeletionCancelButShortVisualDeadlineDoesNot() {
  Fixture f = new Fixture(300);
  f.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  for (int i = 0; i < 139; i++) f.tick();
  assertTrue(f.runtime.store().marker(ID).orElseThrow().isStale());
  f.section(2, ID, basic(true));
  assertTrue(f.feedback.content.isEmpty(), "fallback stale records are not current server-live receipt inputs");
  for (int i = 139; i < 300; i++) f.tick();
  assertTrue(f.runtime.store().marker(ID).isEmpty());
  f.created(3, SNAPSHOT, "Replay", PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  assertTrue(f.runtime.store().marker(ID).isEmpty(), "local final removal preserves the presentation tombstone");
  f.assertNoSourceOrNetworkWork();
 }

 @Test void authorIsRetainedWhileSameIdExternalLocatorAndAuthorRefreshUseCurrentValues() {
  Fixture f = new Fixture(0);
  Target first = Target.ExternalBlockTarget.committed("minecraft:overworld", "sable", "tracking", "minecraft:chest", "a", true);
  Target moved = Target.ExternalBlockTarget.committed("minecraft:overworld", "sable", "tracking", "minecraft:chest", "b", true);
  MarkerSnapshot original = new MarkerSnapshot(ID, SNAPSHOT.owner(), first, "entity_block", "attention", SNAPSHOT.anchor(), 1, 100);
  MarkerSnapshot refreshed = new MarkerSnapshot(ID, SNAPSHOT.owner(), moved, "entity_block", "attention", new MarkerAnchor(4, 5, 6), 1, 100);
  f.created(1, original, "Original author", PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  f.created(2, refreshed, "Refreshed author", PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  assertEquals("b", ((Target.ExternalBlockTarget) f.runtime.store().marker(ID).orElseThrow().target()).providerLocator());
  assertEquals(1, f.feedback.content.size());
  assertTrue(f.feedback.content.getFirst().getString().contains("Original author"));
  assertFalse(f.feedback.content.getFirst().getString().contains("Refreshed author"));
  assertEquals(1, f.feedback.sounds.size()); f.assertNoSourceOrNetworkWork();
 }

 @Test void missingAuthorizedNameWaitsButPolicyRevocationAndUnavailableGameCancel() {
  Fixture f = new Fixture(0);
  f.created(PresentationReceiptContent.properties(List.of(HEALTH)), healthOnly());
  assertTrue(f.feedback.content.isEmpty());
  f.section(2, ID, basic(true)); assertEquals(1, f.feedback.content.size());

  Fixture denied = new Fixture(200);
  denied.created(inventoryReceipt(80, true, false), basic(false));
  assertEquals(Optional.of(true), denied.inventory.authorization(81, 1, "entity_block"));
  denied.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.SNAPSHOT, 7, 0, ID,
   4, 1, 0, 0, 1, false, InventoryS2CPacket.Status.UPDATING, 0, List.of(item(96, 1))).stamp(81, 1));
  denied.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of()));
  assertEquals(Optional.of(false), denied.inventory.authorization(81, 1, "entity_block"));
  denied.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of("entity_block")));
  denied.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 1, List.of(item(96, 1)), 1));
  assertEquals(1, denied.feedback.content.size(), "re-allow neither restarts nor erases snapshot chat");
  assertTrue(denied.inventory.authorization(82, 1, "entity_block").isEmpty());
  assertTrue(denied.inventory.authorization(81, 2, "entity_block").isEmpty());

  Fixture absent = new Fixture(200);
  absent.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  absent.feedback.available = false; absent.tick(); absent.feedback.available = true;
  absent.section(2, ID, basic(true)); assertTrue(absent.feedback.content.isEmpty());
  f.assertNoSourceOrNetworkWork(); denied.assertNoSourceOrNetworkWork(); absent.assertNoSourceOrNetworkWork();
 }

 @Test void suppressedHasSoundButNoChatAndMalformedSelectionCannotPartiallyMutateRuntime() {
  Fixture f = new Fixture(200);
  f.created(PresentationReceiptContent.suppressed(), basic(true));
  assertEquals(1, f.feedback.sounds.size()); assertTrue(f.feedback.ordinary.isEmpty()); assertTrue(f.feedback.content.isEmpty());
  Fixture malformed = new Fixture(200);
  malformed.reset(2, Set.of(PresentationBasic.NAME));
  malformed.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  assertTrue(malformed.runtime.store().allMarkers().isEmpty());
  assertTrue(malformed.runtime.nameStore().find(ID).isEmpty());
  assertTrue(malformed.presentation.view(ID).sections().isEmpty());
  assertTrue(malformed.feedback.sounds.isEmpty()); assertTrue(malformed.feedback.content.isEmpty());
  f.assertNoSourceOrNetworkWork(); malformed.assertNoSourceOrNetworkWork();
 }

 @Test void currentNameAndCustomRawTextAreDecodedAndMissingAnnotationDoesNotComplete() {
  Fixture f = new Fixture(200);
  var custom = PresentationPropertyRef.root(BASIC, PresentationBasic.CUSTOM_NAME);
  f.created(PresentationReceiptContent.properties(List.of(custom)), basic(false));
  f.section(2, ID, new PresentationSection(BASIC, 1, Map.of(PresentationBasic.NAME,
   new PresentationValue.Text("{\"text\":\"Named (Chest)\"}"), PresentationBasic.CUSTOM_NAME,
   new PresentationValue.Text("a{b}%s")), false));
  assertTrue(f.feedback.content.isEmpty(), "arrived values without annotations cannot complete");
  f.section(3, ID, new PresentationSection(BASIC, 1, Map.of(PresentationBasic.NAME,
   new PresentationValue.Text("{\"text\":\"Named (Chest)\"}"), PresentationBasic.CUSTOM_NAME,
   new PresentationValue.Text("a{b}%s")), false, Map.of(custom, "request")));
  assertEquals(1, f.feedback.content.size());
  Component message = f.feedback.content.getFirst();
  assertTrue(message.getString().contains("Named (Chest)"));
  assertFalse(message.getString().contains("{\"text\""));
  assertTrue(hasArgument(message, "a{b}%s"), "untrusted custom text stays raw inside the localized quote component");
  assertEquals(1, translationCount(message, ContentChatTemplate.QUOTE_KEY));
  assertEquals(1, translationCount(message, "presentation.pingforit.type.request.display"));
  assertEquals(0, translationCount(message, "presentation.pingforit.type.attention.display"));
  f.assertNoSourceOrNetworkWork();
 }

 @Test void staleEpochViewAndRevisionCannotCompleteAndLongInventoryCountStaysExact() {
  Fixture f = new Fixture(200);
  f.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  f.runtime.onPresentationPacket(PresentationS2CPacket.section(82, 1, 2, ID, basic(true)));
  f.section(2, ID, basic(true), 0);
  f.section(1, ID, basic(true));
  assertTrue(f.feedback.content.isEmpty(), "unaccepted values cannot complete a receipt");
  assertNull(f.presentation.view(ID).property(HEALTH));
  f.section(2, ID, basic(true)); assertEquals(1, f.feedback.content.size());

  Fixture inventory = new Fixture(200);
  long exact = 9_007_199_254_740_993L;
  inventory.created(inventoryReceipt(exact, true, false), basic(false));
  inventory.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 1, List.of(item(exact, 1)), 0));
  assertEquals(1, inventory.feedback.content.size());
  inventory.runtime.onInventoryPacket(data(InventoryS2CPacket.Kind.SNAPSHOT, 0, 1, 1, List.of(item(exact, 1)), 1));
  assertEquals(Long.toString(exact), countArgument(inventory.feedback.content.getFirst()));
  assertEquals(exact, inventory.inventory.tracking(ID).entries().getFirst().count());
  f.assertNoSourceOrNetworkWork(); inventory.assertNoSourceOrNetworkWork();
 }

 @Test void optionalStressCapacityIsNotRequiredAndFrozenGrantRetainsCapacityExcludedByCurrentMask() {
  Fixture f = new Fixture(200);
  f.runtime.onPresentationPacket(PresentationS2CPacket.reset(81, 2, Map.of("entity_block", Map.of(BASIC, BASIC_FIELDS,
   EXTRA, Set.of(PresentationKineticFormat.STRESS_FIELD)))));
  var stress = PresentationPropertyRef.root(EXTRA, PresentationKineticFormat.STRESS_FIELD);
  f.created(PresentationReceiptContent.properties(List.of(stress)), basic(false));
  f.section(1, ID, extra(Map.of(PresentationKineticFormat.STRESS_FIELD, new PresentationValue.NumberValue(12),
   PresentationKineticFormat.CAPACITY_FIELD, new PresentationValue.NumberValue(10)), Map.of(stress, "request")));
  assertEquals(1, f.feedback.content.size());
  assertEquals(0, translationCount(f.feedback.content.getFirst(), "presentation.pingforit.format.su"));
  assertEquals(1, translationCount(f.feedback.content.getFirst(), "presentation.pingforit.format.su_percent"));
  assertEquals(new PresentationValue.NumberValue(10),
    f.presentation.view(ID).field(EXTRA, PresentationKineticFormat.CAPACITY_FIELD),
    "a later current mask cannot strip a field retained by the marker's frozen grant");
  f.assertNoSourceOrNetworkWork();
 }

 @Test void synchronizedSiblingSupersedesStalePendingWithoutLeakingItsLateValues() {
  Fixture f = new Fixture(300);
  f.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(false));
  // Exercise the onCreated cleanup barrier before the next tick reconciliation.
  f.runtime.store().expireFallback(139);
  assertTrue(f.runtime.store().marker(ID).orElseThrow().isStale());
  var sibling = new MarkerSnapshot(new MarkerId(43), SNAPSHOT.owner(), TARGET, "entity_block", "attention",
   SNAPSHOT.anchor(), 2, 101);
  f.created(1, sibling, "Sibling owner", PresentationReceiptContent.whole(), basic(false));
  assertTrue(f.runtime.store().marker(ID).isEmpty());
  f.section(2, ID, basic(true));
  f.created(3, SNAPSHOT, "Late owner", PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
  assertTrue(f.feedback.content.isEmpty());
  assertEquals(1, f.feedback.ordinary.size()); assertEquals(2, f.feedback.sounds.size());
  f.assertNoSourceOrNetworkWork();
 }

 @Test void formatterFailureWaitsForTickAndDeliveryFailureDoesNotRetractAcceptedMarker() {
  try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
   Fixture f = new Fixture(200);
   f.feedback.nameFailure = new IllegalStateException("runtime-name-sentinel", new RuntimeException("runtime-name-root"));
   f.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(true));
   assertTrue(f.runtime.store().marker(ID).isPresent());
   assertEquals(1, f.feedback.sounds.size());
   assertTrue(f.feedback.ordinary.isEmpty()); assertTrue(f.feedback.content.isEmpty());
   assertEquals(1, logs.operation("chat/content-compose").size());
   assertTrue(logs.operation("chat/content-compose").getFirst().getMessage().getFormattedMessage().contains("runtime-name-root"));
   f.feedback.nameFailure = null;
   f.tick();
   assertEquals(1, f.feedback.content.size());
   assertTrue(f.feedback.ordinary.isEmpty());
   f.assertNoSourceOrNetworkWork();

   Fixture delivery = new Fixture(200);
   delivery.feedback.contentFailure = new IllegalStateException("runtime-delivery-sentinel");
   assertThrows(IllegalStateException.class,
    () -> delivery.created(PresentationReceiptContent.properties(List.of(HEALTH)), basic(true)));
   assertTrue(delivery.runtime.store().marker(ID).isPresent(), "chat sink failure never retracts an accepted marker");
   delivery.feedback.contentFailure = null;
   delivery.tick(); delivery.section(2, ID, basic(true));
   assertTrue(delivery.feedback.content.isEmpty(), "a throwing sink has already consumed its receipt");
   assertTrue(delivery.feedback.ordinary.isEmpty());
   assertEquals(1, delivery.feedback.sounds.size());
   delivery.assertNoSourceOrNetworkWork();
  }
 }

	/** Only the game inputs to world projection are headless; production prepares and captures each frame. */
	@NotNullByDefault
	private static final class PropertyHud implements AutoCloseable {
		private final @NotNull ClientPingRuntime runtime;
		private final @Nullable Minecraft previousGame = CommonClient.Game;
		private final @NotNull Language previousLanguage = Language.getInstance();
		private final @NotNull WorldRenderContext frame;

		private PropertyHud(@NotNull ClientPingRuntime runtime) throws ReflectiveOperationException {
			this.runtime = runtime;
			@NotNull Minecraft game = DoubleChestFixture.allocate(Minecraft.class);
			game.level = DoubleChestFixture.allocate(HudLevel.class);
			@NotNull Window window = DoubleChestFixture.allocate(Window.class);
			@NotNull GameRenderer renderer = DoubleChestFixture.allocate(GameRenderer.class);
			@NotNull Camera camera = new Camera();
			set(window, "guiScaledWidth", 320);
			set(window, "guiScaledHeight", 240);
			set(game, "window", window);
			set(renderer, "mainCamera", camera);
			set(game, "gameRenderer", renderer);
			frame = WorldRenderContext.of(new Matrix4f(), new Matrix4f().scaling(0.2f), 0f, camera);
			MarkerOverlayState.INSTANCE.clear();
			// Make values and an accidentally borrowed percentage observable without relying on locale prose.
			Language.inject(new MapLanguage(Map.of(
				"presentation.pingforit.type.request.phrase", "%s",
				"presentation.pingforit.format.number", "%s: %s",
				"presentation.pingforit.format.su", "%s SU",
				"presentation.pingforit.format.su_percent", "%s SU (%s%%)")));
			CommonClient.Game = game;
		}

		private static void set(@NotNull Object target, @NotNull String name, @NotNull Object value)
			throws ReflectiveOperationException {
			@NotNull Field field = target.getClass().getDeclaredField(name);
			field.setAccessible(true);
			field.set(target, value);
		}

		private @NotNull MarkerView prepareBody(@NotNull MarkerSnapshot expected) {
			@NotNull MarkerOverlayState overlay = MarkerOverlayState.INSTANCE;
			overlay.prepare(frame, runtime.store(), runtime.nameStore(), runtime.presentation(), runtime::refreshPresentationDisplay);
			assertEquals(1, overlay.renderViews().size(), "same-target markers share one HUD body");
			@NotNull MarkerView body = overlay.renderViews().getFirst();
			assertEquals(expected.id(), body.getId());
			assertEquals(0xFF000000 | type(expected.pingTypeId()).outlineColor(), body.getPingColor());
			return body;
		}

		private @Nullable PropertyRow itemCountFor(@NotNull MarkerSnapshot expected) {
			@NotNull MarkerView body = prepareBody(expected);
			@NotNull MarkerHudFrame hud = MarkerHudFrame.capture(runtime.inventoryTracking());
			assertTrue(hud.properties(body).isEmpty(), "the item ID and count share the name line");
			return hud.itemCount(body);
		}

		private @NotNull @Unmodifiable List<@NotNull PropertyRow> rowsForOnlyBody(@NotNull MarkerSnapshot expected, int count) {
			@NotNull MarkerView body = prepareBody(expected);
			@NotNull @Unmodifiable List<@NotNull PropertyRow> rows = MarkerHudFrame.capture(runtime.inventoryTracking()).properties(body);
			assertEquals(count, rows.size(), () -> "property sources for " + expected.id() + ": " + rows);
			return rows;
		}

		@Override public void close() {
			CommonClient.Game = previousGame;
			Language.inject(previousLanguage);
			MarkerOverlayState.INSTANCE.clear();
		}
	}

	@NotNullByDefault
	private static final class HudLevel extends ClientLevel {
		private HudLevel() { super(null, null, null, null, 0, 0, null, null, false, 0); }
		@Override public @NotNull ResourceKey<@NotNull Level> dimension() { return Level.OVERWORLD; }
		@Override public @NotNull RegistryAccess registryAccess() { return RegistryAccess.EMPTY; }
		@Override public @NotNull @Unmodifiable Iterable<@NotNull Entity> entitiesForRendering() { return List.of(); }
	}

 private static final class Fixture {
  final List<IPacket> sent = new ArrayList<>();
  final Feedback feedback = new Feedback();
  final Access access = new Access();
  final ClientPresentation presentation = new ClientPresentation(sent::add, List.of(new ExtraAdapter()));
  final ClientInventory inventory = new ClientInventory(sent::add);
  final ClientPingRuntime runtime;
  long nowMillis;
  Set<String> basicGranted = BASIC_FIELDS;
  Fixture(long visualDuration) { this(visualDuration, null); }
  Fixture(long visualDuration, ContentChatComposer.TemplateSource templates) {
   this(visualDuration, templates, true);
  }
  Fixture(long visualDuration, ContentChatComposer.TemplateSource templates, boolean compatibleInventory) {
   feedback.templates = templates;
   runtime = ClientPingRuntime.createForInteraction((key, color) -> fail("unexpected local error"), sent::add,
    ClientRateLimitPolicy.DEFAULT, () -> nowMillis, target -> TargetValidation.valid(), access, presentation, inventory, null,
    localStore(ClientPingRuntime.FALLBACK_EXPIRY_GRACE_TICKS, visualDuration), feedback, PingInteractionLogger.noop());
   presentation.tick(true);
    runtime.onPresentationPacket(PresentationS2CPacket.offer(81, Map.of(BASIC, PresentationBasic.fields(),
     EXTRA, new ExtraAdapter().fields(), nx.pingwheel.common.presentation.inventory.InventoryPresentation.ADAPTER_ID,
     nx.pingwheel.common.presentation.inventory.InventoryPresentation.INSTANCE.fields()), Map.of(BASIC, 1, EXTRA, 1,
     nx.pingwheel.common.presentation.inventory.InventoryPresentation.ADAPTER_ID,
     nx.pingwheel.common.presentation.inventory.InventoryPresentation.INSTANCE.schema() + (compatibleInventory ? 0 : 1))));
   reset(1, BASIC_FIELDS);
   runtime.onInventoryPacket(InventoryS2CPacket.offer(7, new InventoryS2CPacket.Offer(10, 10, 3, 0)).stamp(81, 1));
   runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 81, 1, Set.of("entity_block")));
    assertTrue(presentation.ready()); assertEquals(!compatibleInventory, inventory.schemaUnavailable()); sent.clear();
  }
   void reset(long view, Set<String> basicFields) {
    basicGranted = Set.copyOf(basicFields);
    runtime.onPresentationPacket(wire(PresentationS2CPacket.reset(81, view,
     Map.of("entity_block", Map.of(BASIC, basicFields, EXTRA, Set.of(FIRST, SECOND,
      PresentationKineticFormat.STRESS_FIELD, PresentationKineticFormat.CAPACITY_FIELD))))));
  }
  void created(PresentationReceiptContent content, PresentationSection basic) { created(1, SNAPSHOT, "Owner", content, basic); }
  void propertyCreated(@NotNull MarkerSnapshot marker, @NotNull String author, @NotNull PresentationPropertyRef ref, int value) {
    created(1, marker, author, PresentationReceiptContent.properties(List.of(ref)), basic(false), Set.of(ref.fieldId()));
    section(1, marker.id(), selectedNumber(ref, value));
  }
  void winner(@NotNull MarkerSnapshot marker) {
    runtime.onPresentationPacket(wire(PresentationS2CPacket.winner(81, presentation.sessionView(), marker.targetKey(), Optional.of(marker.id()))));
  }
  void cancel(@NotNull MarkerSnapshot marker) {
    remove(marker, MarkerRemovalReason.CANCELLED);
  }
  void remove(@NotNull MarkerSnapshot marker, @NotNull MarkerRemovalReason reason) {
    runtime.onPresentationPacket(wire(PresentationS2CPacket.removed(81, presentation.sessionView(), marker.id(), reason)));
  }
  void created(long revision, @NotNull MarkerSnapshot marker, @NotNull String author, @NotNull PresentationReceiptContent content,
      @NotNull PresentationSection basic) {
    created(revision, marker, author, content, basic,
      Set.of(FIRST, SECOND, PresentationKineticFormat.STRESS_FIELD, PresentationKineticFormat.CAPACITY_FIELD));
  }
  void created(long revision, @NotNull MarkerSnapshot marker, @NotNull String author, @NotNull PresentationReceiptContent content,
      @NotNull PresentationSection basic, @NotNull @Unmodifiable Set<@NotNull String> extraGranted) {
    created(revision, marker, author, NAME, content, basic, basicGranted, extraGranted);
  }
  void created(long revision, @NotNull MarkerSnapshot marker, @NotNull String author,
      @NotNull PresentationPropertyRef defaultRef, @NotNull PresentationReceiptContent content,
      @NotNull PresentationSection basic, @NotNull @Unmodifiable Set<@NotNull String> basicFields,
      @NotNull @Unmodifiable Set<@NotNull String> extraGranted) {
    @NotNull Map<@NotNull String, @NotNull @Unmodifiable Set<@NotNull String>> allowed = new LinkedHashMap<>();
    allowed.put(BASIC, basicFields);
    allowed.put(EXTRA, extraGranted);
    @Nullable InventoryCreationSnapshot creation = content.inventorySnapshot();
    if (creation != null) allowed.put(nx.pingwheel.common.presentation.inventory.InventoryPresentation.ADAPTER_ID,
      Set.of(creation.resourceKind().fieldId()));
    @NotNull MarkerContentGrant grant = new MarkerContentGrant(TestContentGrants.fromAllowed(allowed,
      presentation.manifest().stream().collect(java.util.stream.Collectors.toMap(
        PresentationAdapter::adapterId, PresentationAdapter::fields))),
      creation == null ? null : creation.resourceKind());
    runtime.onPresentationPacket(wire(PresentationS2CPacket.created(81, presentation.sessionView(), revision, marker, author,
      defaultRef, grant, content, basic)));
  }
  void section(long revision, MarkerId id, PresentationSection section) { section(revision, id, section, presentation.sessionView()); }
  void section(long revision, MarkerId id, PresentationSection section, long view) {
    runtime.onPresentationPacket(wire(PresentationS2CPacket.section(81, view, revision, id, section)));
  }
  void tick() { runtime.onTick(); }
  void assertNoSourceOrNetworkWork() { assertEquals(0, access.captures); assertTrue(sent.isEmpty(), "receipt callbacks never send commands"); }
 }

 private static final class Feedback implements ClientPingRuntime.PresentationReceiptFeedback {
  boolean available = true;
  @Nullable RuntimeException nameFailure, contentFailure;
  ContentChatComposer.TemplateSource templates;
  final List<MarkerSnapshot> sounds = new ArrayList<>(), ordinary = new ArrayList<>();
  final List<Component> content = new ArrayList<>();
  Runnable onPlay = () -> {};
  public void play(MarkerSnapshot snapshot) { sounds.add(snapshot); onPlay.run(); }
  public void chat(String author, MarkerSnapshot marker, Component name) { ordinary.add(marker); }
  public boolean ready() { return available; }
  public Optional<Component> name(String json) {
   if (nameFailure != null) throw nameFailure;
   return ContentChatComposer.nameJsonDecoder(RegistryAccess.EMPTY).apply(json);
  }
  public Optional<Component> item(String json) { return ContentChatComposer.itemDisplayDecoder(RegistryAccess.EMPTY).apply(json); }
  public String template(PingType type) { return ContentChatTemplate.DEFAULT_TEMPLATE; }
  public ContentChatComposer.TemplateSource templates() {
   return templates == null ? this::template : templates;
  }
  public void content(Component message) {
   if (contentFailure != null) throw contentFailure;
   content.add(message);
  }
 }

 private static final class Access implements ClientPingRuntime.InteractionAccess {
  final Object world = new Object(); int captures;
  public Lifecycle lifecycle() { return new Lifecycle(world, "minecraft:overworld", null, true, true, false); }
  public Optional<CapturedRay> capturePressRay() { return Optional.empty(); }
  public void capture(InteractionToken token, CapturedRay ray, ClientPingRuntime.CaptureCompletion completion) { captures++; fail("receipt recaptured"); }
  public CancellationContext cancellation(CapturedRay ray) { throw new AssertionError("receipt cancellation read"); }
  public void syncMouse(PingInteractionPhase phase) {}
  public void disposeMouse(boolean screenTransition) {}
  public Optional<NativeSelectorInput.Frame> inputFrame() { return Optional.empty(); }
  public SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style) { throw new AssertionError("receipt selector read"); }
  public void resetInput() {}
  public void applyToggle(SelectorIntent.CaptureToggle toggle, long timeMillis) { fail("receipt toggle"); }
 }

 private static final class ExtraAdapter implements PresentationAdapter {
  public String adapterId() { return EXTRA; }
  public String modId() { return "test"; }
  public int schema() { return 1; }
  public int minUpdateIntervalTicks() { return 1; }
  public List<PresentationField> fields() { return List.of(new PresentationField(FIRST, PresentationField.Kind.NUMBER, true, 0, "First"),
   new PresentationField(SECOND, PresentationField.Kind.NUMBER, true, 0, "Second"),
   new PresentationField(PresentationKineticFormat.STRESS_FIELD, PresentationField.Kind.NUMBER, true, 0, "Stress"),
   new PresentationField(PresentationKineticFormat.CAPACITY_FIELD, PresentationField.Kind.NUMBER, true, 0, "Capacity")); }
  public PresentationSection collect(DetachedTarget target, Set<String> demand, CaptureBudget budget) { throw new AssertionError("client collected"); }
 }

 private static PresentationSection basic(boolean health) {
  Map<String, PresentationValue> fields = new LinkedHashMap<>();
  fields.put(PresentationBasic.NAME, new PresentationValue.Text("{\"text\":\"Chest\"}"));
  if (health) fields.putAll(healthOnly().fields());
  return new PresentationSection(BASIC, 1, fields, false, health ? Map.of(HEALTH, "request") : Map.of());
 }
 private static PresentationSection healthOnly() {
  return new PresentationSection(BASIC, 1, Map.of(PresentationBasic.HEALTH, new PresentationValue.NumberValue(7),
   PresentationBasic.MAX_HEALTH, new PresentationValue.NumberValue(20)), false, Map.of(HEALTH, "request"));
 }
 private static PresentationSection extra(Map<String, PresentationValue> fields, Map<PresentationPropertyRef, String> annotations) {
  return new PresentationSection(EXTRA, 1, fields, false, annotations);
 }
	private static InventoryS2CPacket.Entry item(long count, long revision) {
  return new InventoryS2CPacket.Entry("selected", "minecraft:gunpowder", "item.minecraft.gunpowder", null,
   count, revision, false, InventoryS2CPacket.Status.READY, 0, false, "take");
	}
	private static PresentationReceiptContent inventoryReceipt(long amount, boolean complete, boolean uncertain) {
		return inventoryReceipt(InventoryResourceKind.ITEM, amount, complete, uncertain);
	}
	private static PresentationReceiptContent inventoryReceipt(InventoryResourceKind kind, long amount, boolean complete, boolean uncertain) {
		return PresentationReceiptContent.inventory(new InventoryCreationSnapshot(kind, "selected",
			kind == InventoryResourceKind.ITEM ? "minecraft:gunpowder" : "minecraft:water",
			kind == InventoryResourceKind.ITEM ? "item.minecraft.gunpowder" : "block.minecraft.water",
			null, amount, false, "attention", complete, uncertain));
	}
 private static InventoryS2CPacket data(InventoryS2CPacket.Kind kind, int part, int total, long watermark,
  List<InventoryS2CPacket.Entry> entries, long view) {
  return InventoryS2CPacket.data(kind, 7, 0, ID, 4, 1, watermark, part, total, true,
   part == total - 1 ? InventoryS2CPacket.Status.READY : InventoryS2CPacket.Status.UPDATING, 0, entries).stamp(81, view);
 }
 private static String countArgument(Component component) {
  if (component.getContents() instanceof TranslatableContents translated) {
   if (ContentChatTemplate.ITEM_COUNT_KEY.equals(translated.getKey())) return String.valueOf(translated.getArgs()[1]);
   for (Object arg : translated.getArgs()) if (arg instanceof Component child) {
    String found = countArgument(child); if (found != null) return found;
   }
  }
  for (Component sibling : component.getSiblings()) { String found = countArgument(sibling); if (found != null) return found; }
  return null;
 }
 private static boolean hasArgument(Component component, String expected) {
  if (component.getContents() instanceof TranslatableContents translated) {
   for (Object arg : translated.getArgs()) {
    if (arg instanceof Component child ? expected.equals(child.getString()) || hasArgument(child, expected)
     : expected.equals(String.valueOf(arg))) return true;
   }
  }
  return component.getSiblings().stream().anyMatch(child -> hasArgument(child, expected));
 }
 private static int translationCount(Component component, String key) {
  int count = 0;
  if (component.getContents() instanceof TranslatableContents translated) {
   if (key.equals(translated.getKey())) count++;
   for (Object arg : translated.getArgs()) if (arg instanceof Component child) count += translationCount(child, key);
  }
  for (Component sibling : component.getSiblings()) count += translationCount(sibling, key);
  return count;
 }
 private static PingType type(String id) {
  return PingTypeCatalog.builtIn().findById(id).orElseThrow();
 }
 private static int occurrences(String text, String value) {
  int count = 0;
  for (int index = text.indexOf(value); index >= 0; index = text.indexOf(value, index + value.length())) count++;
  return count;
 }
 /** Every component carries no effective color except its own annotation display word. */
 private static void assertOnlyTypesColored(Component component, Integer inherited, Map<String, PingType> annotations) {
  Integer effective = component.getStyle().getColor() == null
   ? inherited : Integer.valueOf(component.getStyle().getColor().getValue());
  PingType annotation = component.getContents() instanceof TranslatableContents contents
   ? annotations.values().stream().filter(candidate -> contents.getKey()
    .equals("presentation.pingforit.type." + candidate.id() + ".display")).findFirst().orElse(null) : null;
  if (annotation != null) assertEquals(annotation.textColor(), effective, "each annotation word has its own color");
  else assertNull(effective, () -> "unexpected effective color on: " + component.getContents());

  if (component.getContents() instanceof TranslatableContents contents)
   for (Object arg : contents.getArgs())
    if (arg instanceof Component child) assertOnlyTypesColored(child, effective, annotations);
  for (Component sibling : component.getSiblings()) assertOnlyTypesColored(sibling, effective, annotations);
 }
 private static final class MapLanguage extends Language {
  private final Map<String, String> translations;
  private MapLanguage(Map<String, String> translations) { this.translations = translations; }
  @Override public String getOrDefault(String key, String fallback) { return translations.getOrDefault(key, fallback); }
  @Override public boolean has(String key) { return translations.containsKey(key); }
  @Override public boolean isDefaultRightToLeft() { return false; }
  @Override public FormattedCharSequence getVisualOrder(FormattedText text) { return FormattedCharSequence.EMPTY; }
 }
}
