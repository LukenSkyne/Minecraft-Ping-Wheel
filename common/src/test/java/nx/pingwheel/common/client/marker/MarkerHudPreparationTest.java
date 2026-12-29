package nx.pingwheel.common.client.marker;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import nx.pingwheel.common.CommonClient;
import nx.pingwheel.common.client.duration.ClientMarkerDisplayDuration;
import nx.pingwheel.common.client.marker.ClientMarkerStore.HudGroup;
import nx.pingwheel.common.core.GameContext;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.domain.EntityLocator;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.easteregg.EasterEgg.Animation;
import nx.pingwheel.common.easteregg.EasterEgg.Frame;
import nx.pingwheel.common.interaction.cancel.WorldVector;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerRemovalReason;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.math.ScreenPos;
import nx.pingwheel.common.name.ClientTargetNameStore;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationSection;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.presentation.client.HudProperty;
import nx.pingwheel.common.presentation.client.PresentationView;
import nx.pingwheel.common.testing.DiagnosticLogCapture;
import nx.pingwheel.common.topology.DoubleChestFixture;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@NotNullByDefault
class MarkerHudPreparationTest {
	private static final String WORLD = "minecraft:overworld";
	private static final Vec3 ANCHOR = new Vec3(1, 2, 3);
	private static final Vec3 LIVE = new Vec3(8, 9, 10);

	@BeforeAll static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test void oneBodyKeepsItsOwnRowsWhileCurrentDimensionSourcesRetainOrderColorAndFullCandidates() {
		@NotNull MarkerOverlayState overlay = MarkerOverlayState.INSTANCE;
		@NotNull ClientMarkerStore store = ClientMarkerFixtures.localStore(1, 100);
		@NotNull ClientTargetNameStore names = new ClientTargetNameStore();
		@NotNull MarkerSnapshot primary = snapshot(12, 1, "attention");
		@NotNull MarkerSnapshot newer = new MarkerSnapshot(new MarkerId(11), new UUID(0, 27), primary.target(),
			"entity", "danger", primary.anchor(), 1, 101);
		@NotNull String nether = "minecraft:the_nether";
		@NotNull MarkerSnapshot remote = new MarkerSnapshot(new MarkerId(14), primary.owner(),
			new Target.EntityTarget(nether, new UUID(0, 1)), "entity", "loot", primary.anchor(), 0, 100);
		store.onCreated(newer, 0);
		store.onCreated(primary, 0);
		store.onCreated(snapshot(13, 1, "take"), 0);
		store.onCreated(remote, 0);
		store.onWinnerChanged(primary.targetKey(), Optional.of(primary.id()));
		@NotNull PresentationPropertyRef health = PresentationPropertyRef.root("minecraft:basic", "minecraft:entity.health");
		@NotNull HudProperty ordinary = new HudProperty(health, "18 / 20", false, true);
		@NotNull HudProperty selected = new HudProperty(health, "16 / 20", true, true);
		@NotNull HudProperty text = new HudProperty(null, "custom", false, false);
		@NotNull PingTypeCatalog catalog = PingTypeCatalog.builtIn();
		int newerColor = 0xFF000000 | catalog.findById(newer.pingTypeId()).orElseThrow().outlineColor();
		int primaryColor = 0xFF000000 | catalog.findById(primary.pingTypeId()).orElseThrow().outlineColor();
		overlay.clear();
		try {
			@NotNull @Unmodifiable List<@NotNull HudGroup> groups = overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD,
				(@NotNull MarkerId id, @NotNull MarkerView view) -> {
					if (id.equals(primary.id())) view.replacePresentationLabels(List.of(ordinary));
					if (id.equals(newer.id())) view.replacePresentationLabels(List.of(selected, text));
					view.completeUpdate(ANCHOR, new ScreenPos(10, 30, -1), id.value());
				});
			assertEquals(List.of(primary.id(), remote.id()), groups.stream().map(group -> group.primary().id()).toList());
			assertEquals(3, groups.getFirst().sources().size(), "inventory still needs markers with no properties");
			assertEquals(List.of(primary.id(), remote.id()), overlay.renderViews().stream().map(MarkerView::getId).toList());
			@NotNull MarkerView body = overlay.renderViews().getFirst();
			assertEquals(List.of(ordinary), body.getPresentationLabels());
			@NotNull @Unmodifiable Map<@NotNull MarkerId, @NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> first =
				overlay.propertySources();
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> expected = List.of(
				new HudSource<>(newer.id(), newerColor, List.of(selected, text)),
				new HudSource<>(primary.id(), primaryColor, List.of(ordinary)));
			assertEquals(Map.of(primary.id(), expected), first, "do not deduplicate or drop off-screen candidates here");
			assertThrows(UnsupportedOperationException.class, first::clear);
			assertThrows(UnsupportedOperationException.class, () -> Objects.requireNonNull(first.get(primary.id())).clear());

			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, (@NotNull MarkerId id, @NotNull MarkerView view) -> {
				if (id.equals(primary.id())) view.replacePresentationLabels(List.of(text));
				view.completeUpdate(ANCHOR, new ScreenPos(10, 30, 1), id.value());
			});
			assertSame(body, overlay.renderViews().getFirst());
			assertNotSame(first, overlay.propertySources());
			assertEquals(Map.of(primary.id(), List.of(new HudSource<>(primary.id(), primaryColor, List.of(text)))), overlay.propertySources());
			assertEquals(Map.of(primary.id(), expected), first, "previous candidates are detached from cached views");

			overlay.prepareViews(store, names, RegistryAccess.EMPTY, nether, (@NotNull MarkerId id, @NotNull MarkerView view) -> {
				view.replacePresentationLabels(List.of(text));
				view.completeUpdate(ANCHOR, new ScreenPos(10, 30, 1), id.value());
			});
			assertEquals(Set.of(remote.id()), overlay.propertySources().keySet());
			assertTrue(body.getPresentationLabels().isEmpty());
			assertTrue(overlay.lookupPresentation(primary.id(), primary.target(), WORLD).isEmpty());
			assertTrue(overlay.prepare(null, store, names, null, () -> {}).isEmpty());
			assertTrue(overlay.renderViews().isEmpty());
			assertTrue(overlay.propertySources().isEmpty());
			assertTrue(overlay.lookupPresentationPosition(remote.id(), remote.target(), nether).isEmpty());
		} finally {
			overlay.clear();
		}
	}

	@Test void onlyVisibleSourcesContributeCuesInServerOrderAtOneReceiptRelativeInstant() {
		@NotNull MarkerOverlayState overlay = MarkerOverlayState.INSTANCE;
		@NotNull ClientMarkerStore store = ClientMarkerFixtures.localStore(1, 4);
		@NotNull ClientTargetNameStore names = new ClientTargetNameStore();
		long hitReceivedAt = 2_000L;
		long winnerReceivedAt = 4_000L;
		// Receipt order deliberately disagrees with server order. The most recent server hit is already hidden.
		@NotNull MarkerSnapshot hidden = scripted(50, 3, EasterEgg.NEW_YEAR_LATE);
		@NotNull MarkerSnapshot hit = scripted(30, 2, EasterEgg.NEW_YEAR);
		@NotNull MarkerSnapshot winner = scripted(40, 1, EasterEgg.UNDEFINED);
		@NotNull MarkerSnapshot miss = scripted(31, 2, EasterEgg.NONE);
		store.onCreated(hidden, 0, () -> 1_000);
		store.onCreated(hit, 1, () -> hitReceivedAt);
		store.onCreated(winner, 2, () -> winnerReceivedAt);
		store.onCreated(miss, 4, () -> 4_500);
		store.onWinnerChanged(winner.targetKey(), Optional.of(winner.id()));
		@NotNull BiConsumer<@NotNull MarkerId, @NotNull MarkerView> update = (@NotNull MarkerId id, @NotNull MarkerView view) -> {
			if (id.equals(miss.id())) view.replacePresentationLabels(List.of(new HudProperty(null, "State", false, false)));
			view.completeUpdate(ANCHOR, new ScreenPos(10, 30, 1), id.value());
		};
		overlay.clear();
		try {
			long firstSampledAt = 6_999L;
			@NotNull AtomicLong time = new AtomicLong(firstSampledAt);
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, time::getAndIncrement, update);
			assertEquals(firstSampledAt + 1L, time.get(), "sampling per hit would split two simultaneous cue changes");
			assertEquals(List.of(winner.id()), overlay.renderViews().stream().map(MarkerView::getId).toList());
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources =
				Objects.requireNonNull(overlay.propertySources().get(winner.id()));
			assertEquals(List.of(miss.id(), hit.id(), winner.id()), sources.stream().map(HudSource::sourceId).toList());
			assertNull(sources.getFirst().easterEgg());
			assertTrue(sources.get(1).rows().isEmpty());
			assertEquals(EasterEgg.NEW_YEAR.frameAt(firstSampledAt - hitReceivedAt), sources.get(1).easterEgg());
			assertEquals(EasterEgg.UNDEFINED.frameAt(firstSampledAt - winnerReceivedAt), sources.getLast().easterEgg());

			overlay.prepareViews(store, names, RegistryAccess.EMPTY, "minecraft:the_nether", time::getAndIncrement, update);
			assertTrue(overlay.propertySources().isEmpty());
			assertEquals(firstSampledAt + 1L, time.get(), "no eligible source needs a clock read");
			long resumedAt = 7_000L;
			store.onCreated(hit, 4, () -> resumedAt);
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, () -> resumedAt, update);
			@NotNull HudSource<@NotNull HudProperty> resumed = Objects.requireNonNull(overlay.propertySources().get(winner.id())).get(1);
			assertEquals(EasterEgg.NEW_YEAR.frameAt(resumedAt - hitReceivedAt), resumed.easterEgg(),
				"neither hiding nor a refresh restarts playback");
			long afterHitEnd = 12_000L;
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, () -> afterHitEnd, update);
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> remaining =
				Objects.requireNonNull(overlay.propertySources().get(winner.id()));
			assertEquals(List.of(miss.id(), winner.id()), remaining.stream().map(HudSource::sourceId).toList());
			assertEquals(EasterEgg.UNDEFINED.frameAt(afterHitEnd - winnerReceivedAt), remaining.getLast().easterEgg());
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, () -> 14_000, update);
			assertEquals(List.of(sources.getFirst()), overlay.propertySources().get(winner.id()), "ordinary rows survive expiry");
		} finally {
			overlay.clear();
		}
	}

	@Test void shortScriptReleasesItsCueAtEightSecondsWithoutRestartingOlderProgress() {
		@NotNull MarkerOverlayState overlay = MarkerOverlayState.INSTANCE;
		@NotNull ClientMarkerStore store = ClientMarkerFixtures.localStore(1, 4);
		@NotNull ClientTargetNameStore names = new ClientTargetNameStore();
		long olderReceivedAt = 2_000L;
		long shorterReceivedAt = 3_000L;
		@NotNull MarkerSnapshot older = scripted(30, 1, EasterEgg.UNDEFINED);
		@NotNull MarkerSnapshot shorter = scripted(40, 2, EasterEgg.RICKROLL);
		store.onCreated(older, 0, () -> olderReceivedAt);
		store.onCreated(shorter, 1, () -> shorterReceivedAt);
		@NotNull BiConsumer<@NotNull MarkerId, @NotNull MarkerView> update = (@NotNull MarkerId id, @NotNull MarkerView view) ->
			view.completeUpdate(ANCHOR, new ScreenPos(10, 30, 1), id.value());
		overlay.clear();
		try {
			long beforeShortEnd = shorterReceivedAt + 7_999L;
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, () -> beforeShortEnd, update);
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> before =
				Objects.requireNonNull(overlay.propertySources().get(shorter.id()));
			assertEquals(List.of(shorter.id(), older.id()), before.stream().map(HudSource::sourceId).toList());
			assertEquals(new Frame("easter_egg.pingforit.doing_my_job", false, false, Animation.TYPING,
				3_999L, 4_000L), before.getFirst().easterEgg());
			assertEquals(new Frame("easter_egg.pingforit.out_of_ideas", false, false, Animation.TYPING,
				5_999L, 7_000L), before.getLast().easterEgg());

			long shortEnd = shorterReceivedAt + 8_000L;
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, () -> shortEnd, update);
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> after =
				Objects.requireNonNull(overlay.propertySources().get(shorter.id()));
			assertEquals(List.of(older.id()), after.stream().map(HudSource::sourceId).toList(),
				"the finished short script no longer supplies an Easter egg source");
			assertEquals(new Frame("easter_egg.pingforit.out_of_ideas", false, false, Animation.TYPING,
				6_000L, 7_000L), after.getFirst().easterEgg(),
				"the earlier ten-second script keeps its own playback progress");
		} finally {
			overlay.clear();
		}
	}

	private static @NotNull MarkerSnapshot scripted(long id, long arrival, @NotNull EasterEgg script) {
		@NotNull MarkerSnapshot base = snapshot(id, 1, "attention");
		return new MarkerSnapshot(base.id(), new UUID(0, id), base.target(), base.targetKey(), base.targetTypeId(),
			base.pingTypeId(), base.anchor(), arrival, arrival + 300, script);
	}

	@Test void hudSourceDetachesItsRowsFromMutablePreparationBuffers() {
		@NotNull List<@NotNull String> buffer = new ArrayList<>(List.of("first"));
		@NotNull HudSource<@NotNull String> source = new HudSource<>(new MarkerId(1), 0xFFFFFFFF, buffer);
		buffer.clear();
		assertEquals(List.of("first"), source.rows());
		assertThrows(UnsupportedOperationException.class, source.rows()::clear);
	}

	@Test void earlyRemovalDuringUpdateSkipsRetiredSiblingAndKeepsOtherTargets() {
		@NotNull MarkerOverlayState overlay = MarkerOverlayState.INSTANCE;
		@NotNull ClientMarkerStore store = ClientMarkerFixtures.localStore(1, 100);
		@NotNull MarkerSnapshot first = snapshot(1, 1, "danger");
		@NotNull MarkerSnapshot cancelled = snapshot(2, 1, "loot");
		@NotNull MarkerSnapshot primary = snapshot(3, 1, "attention");
		@NotNull MarkerSnapshot other = snapshot(4, 2, "take");
		for (@NotNull MarkerSnapshot marker : List.of(first, cancelled, primary, other)) store.onCreated(marker, 0);
		@NotNull List<@NotNull MarkerId> updated = new ArrayList<>();
		overlay.clear();
		try {
			@NotNull @Unmodifiable List<@NotNull HudGroup> groups = overlay.prepareViews(store, new ClientTargetNameStore(),
				RegistryAccess.EMPTY, WORLD, (@NotNull MarkerId id, @NotNull MarkerView view) -> {
					updated.add(id);
					if (id.equals(first.id())) {
						store.onRemoved(cancelled.id(), MarkerRemovalReason.CANCELLED, 1);
						overlay.forgetMarker(cancelled.id());
					}
					prepareCandidate(id, view);
				});
			assertEquals(first.id(), updated.getFirst());
			assertFalse(updated.contains(cancelled.id()), "a view retired before its turn must not be updated");
			assertEquals(List.of(other.id(), primary.id()), overlay.renderViews().stream().map(MarkerView::getId).toList());
			assertEquals(List.of(primary.id(), other.id()), groups.stream().map(HudGroup::primary).map(ClientMarker::id).toList());
			assertEquals(List.of(primary.id(), first.id()), groups.getFirst().sources().stream().map(ClientMarker::id).toList());
			assertEquals(List.of(primary.id(), first.id()), Objects.requireNonNull(overlay.propertySources().get(primary.id()))
				.stream().map(HudSource::sourceId).toList());
			assertTrue(overlay.lookupPresentationPosition(cancelled.id(), cancelled.target(), WORLD).isEmpty());
		} finally {
			overlay.clear();
		}
	}

	@Test void lastUpdateDropsPreparedSiblingAndPrimaryWithoutPromotingSurvivor() {
		@NotNull MarkerOverlayState overlay = MarkerOverlayState.INSTANCE;
		@NotNull ClientMarkerStore store = ClientMarkerFixtures.localStore(1, 100);
		@NotNull MarkerSnapshot cancelled = snapshot(1, 1, "loot");
		@NotNull MarkerSnapshot primary = snapshot(2, 1, "attention");
		@NotNull MarkerSnapshot survivor = snapshot(3, 2, "danger");
		@NotNull MarkerSnapshot retiredPrimary = snapshot(4, 2, "attention");
		@NotNull MarkerSnapshot other = snapshot(5, 3, "take");
		for (@NotNull MarkerSnapshot marker : List.of(cancelled, primary, survivor, retiredPrimary, other)) store.onCreated(marker, 0);
		@NotNull List<@NotNull MarkerId> updated = new ArrayList<>();
		overlay.clear();
		try {
			@NotNull @Unmodifiable List<@NotNull HudGroup> groups = overlay.prepareViews(store, new ClientTargetNameStore(),
				RegistryAccess.EMPTY, WORLD, (@NotNull MarkerId id, @NotNull MarkerView view) -> {
					prepareCandidate(id, view);
					updated.add(id);
					if (id.equals(other.id())) {
						store.onRemoved(cancelled.id(), MarkerRemovalReason.CANCELLED, 1);
						store.onRemoved(retiredPrimary.id(), MarkerRemovalReason.CANCELLED, 1);
						overlay.forgetMarkers(List.of(cancelled.id(), retiredPrimary.id()));
					}
				});
			assertEquals(other.id(), updated.getLast());
			assertTrue(updated.containsAll(List.of(cancelled.id(), retiredPrimary.id())), "both removed views were already prepared");
			assertEquals(List.of(other.id(), primary.id()), overlay.renderViews().stream().map(MarkerView::getId).toList());
			assertEquals(Set.of(primary.id(), other.id()), overlay.propertySources().keySet());
			assertEquals(List.of(primary.id()), Objects.requireNonNull(overlay.propertySources().get(primary.id()))
				.stream().map(HudSource::sourceId).toList());
			assertEquals(List.of(primary.id(), other.id()), groups.stream().map(HudGroup::primary).map(ClientMarker::id).toList());
			assertEquals(List.of(primary.id(), other.id()), groups.stream().flatMap((@NotNull HudGroup group) -> group.sources().stream())
				.map(ClientMarker::id).toList(), "inventory must not reintroduce a cancelled source or promote a sibling");
			assertTrue(overlay.lookupPresentationPosition(cancelled.id(), cancelled.target(), WORLD).isEmpty());
			assertTrue(overlay.lookupPresentationPosition(retiredPrimary.id(), retiredPrimary.target(), WORLD).isEmpty());
			assertEquals(new WorldVector(8, 9, 10), overlay.lookupPresentationPosition(survivor.id(), survivor.target(), WORLD)
				.orElseThrow(), "losing a primary does not evict a surviving sibling's trusted point");
		} finally {
			overlay.clear();
		}
	}

	private static void prepareCandidate(@NotNull MarkerId id, @NotNull MarkerView view) {
		view.replacePresentationLabels(List.of(new HudProperty(null, "custom", false, false)));
		view.completeUpdate(view.entityPosition(ANCHOR, LIVE), new ScreenPos(20, 40, 1), id.value());
	}

	@Test void failedWinnerAndFailedRefreshHideOnlyUnusableSamplesAndPreserveEntityContinuity() {
		var overlay = MarkerOverlayState.INSTANCE;
		var store = new ClientMarkerStore(1, new ObservedServerClock(), snapshot -> ClientMarkerDisplayDuration.customTicks(100));
		var names = new ClientTargetNameStore();
		var winner = snapshot(92, 1, "attention");
		store.onCreated(snapshot(91, 1, "attention"), 0);
		store.onCreated(winner, 0);
		store.onCreated(snapshot(93, 2, "danger"), 0);
		@NotNull @Unmodifiable List<@NotNull ClientMarker> original = store.allMarkers();
		@NotNull HudProperty text = new HudProperty(null, "custom", false, false);
		overlay.clear();
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, (@NotNull MarkerId id, @NotNull MarkerView view) -> {
				view.replacePresentationLabels(List.of(text));
				view.completeUpdate(view.entityPosition(ANCHOR, LIVE), new ScreenPos(50, 60, 1), id.value());
			});
			assertEquals(2, overlay.renderViews().size());
			assertEquals(2, Objects.requireNonNull(overlay.propertySources().get(winner.id())).size());
			var other = overlay.renderViews().getFirst();
			var failed = overlay.renderViews().getLast();
			var trusted = new WorldVector(8, 9, 10);
			assertEquals(trusted, overlay.lookupPresentation(winner.id(), winner.target(), WORLD).orElseThrow().position());
			@NotNull BiConsumer<@NotNull MarkerId, @NotNull MarkerView> retry = (@NotNull MarkerId id, @NotNull MarkerView view) -> {
				view.replacePresentationLabels(List.of(text));
				if (id.equals(winner.id())) throw new IllegalStateException("private-projection-failure");
				view.completeUpdate(ANCHOR, new ScreenPos(10, 30, 1), id.value());
			};
			for (int i = 0; i < 2; i++) {
				assertEquals(2, overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, retry).size());
				assertEquals(List.of(other), overlay.renderViews(), "no stale winner or substitute sibling");
				assertEquals(Set.of(other.getId()), overlay.propertySources().keySet());
				assertTrue(failed.getPresentationLabels().isEmpty());
				assertNull(failed.getScreenPos());
				assertTrue(overlay.lookupPresentation(winner.id(), winner.target(), WORLD).isEmpty());
				assertEquals(trusted, overlay.lookupPresentationPosition(winner.id(), winner.target(), WORLD).orElseThrow());
			}
			assertEquals(1, logs.operation("site=marker-hud/prepare").size());
			var event = logs.operation("site=marker-hud/prepare").getFirst();
			assertEquals(Level.WARN, event.getLevel());
			assertTrue(event.getMessage().getFormattedMessage().contains("marker=92"));
			assertTrue(event.getMessage().getFormattedMessage().contains("private-projection-failure"));

			assertTrue(overlay.prepare(null, store, names, null, () -> {
				assertTrue(overlay.renderViews().isEmpty());
				assertTrue(overlay.propertySources().isEmpty());
				throw new NoClassDefFoundError("refresh-sentinel");
			}).isEmpty());
			assertTrue(overlay.renderViews().isEmpty());
			assertTrue(overlay.propertySources().isEmpty());
			assertTrue(overlay.lookupPresentation(new MarkerId(93), original.getLast().target(), WORLD).isEmpty());
			assertEquals(trusted, overlay.lookupPresentationPosition(winner.id(), winner.target(), WORLD).orElseThrow());
			assertEquals(1, logs.operation("refresh-sentinel").size());
			overlay.prepareViews(store, names, RegistryAccess.EMPTY, WORLD, (@NotNull MarkerId id, @NotNull MarkerView view) -> {
				view.replacePresentationLabels(List.of(text));
				if (id.equals(original.getFirst().id())) throw new IllegalStateException("failed-sibling");
				view.completeUpdate(view.entityPosition(ANCHOR, null), new ScreenPos(20, 40, 1), id.value());
			});
			assertEquals(List.of(other, failed), overlay.renderViews());
			assertEquals(List.of(winner.id()), Objects.requireNonNull(overlay.propertySources().get(winner.id())).stream()
				.map(HudSource::sourceId).toList());
			assertEquals(trusted, overlay.lookupPresentation(winner.id(), winner.target(), WORLD).orElseThrow().position());
			assertEquals(original, store.allMarkers());
			failed.replacePayload(ClientMarker.withLocalDuration(snapshot(92, 3, "attention"), 0, 1, 100));
			assertTrue(failed.lastPosition().isEmpty());
			assertEquals(ANCHOR, failed.entityPosition(ANCHOR, null));
		} finally {
			overlay.clear();
		}
	}

	@Test void itemAndColorDegradationsAreDetailedTransitionsOnlyAndNeverOverrideAuthorization() {
		var marker = ClientMarker.withLocalDuration(snapshot(94, 1, "unknown-ping"), 0, 1, 100);
		var view = new MarkerView(marker);
		view.replacePresentation(icon("bad id", true));
		try (var normal = new DiagnosticLogCapture()) {
			assertNull(view.itemIcon(true));
			assertEquals(0xFFFFFFFF, view.getPingColor());
			assertTrue(normal.operation("site=marker-hud/").isEmpty());
		}
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			assertNull(view.itemIcon(false));
			view.replacePresentation(icon("unknown:private", false));
			assertNull(view.itemIcon(true));
			view.replacePresentation(PresentationView.empty());
			assertNull(view.itemIcon(true));
			assertTrue(logs.operation("site=marker-hud/").isEmpty());
			view.replacePresentation(icon("bad id", true));
			for (int i = 0; i < 2; i++) {
				view.replacePayload(marker);
				assertNull(view.itemIcon(true));
				assertEquals(0xFFFFFFFF, view.getPingColor());
			}
			view.replacePresentation(icon("unknown:private", true));
			assertNull(view.itemIcon(true));
			assertNull(view.itemIcon(true));
			view.replacePresentation(icon("minecraft:air", true));
			assertTrue(Objects.requireNonNull(view.itemIcon(true)).isEmpty());
			view.replacePayload(ClientMarker.withLocalDuration(snapshot(94, 1, "danger"), 0, 1, 100));
			view.replacePresentation(icon("minecraft:stick", true));
			for (int i = 0; i < 2; i++) {
				assertSame(Items.STICK, Objects.requireNonNull(view.itemIcon(true)).getItem());
				assertNotEquals(0xFFFFFFFF, view.getPingColor());
			}
			assertEquals(4, logs.operation("site=marker-hud/item").size());
			assertEquals(1, logs.operation("handling=empty-stack").size());
			assertEquals(2, logs.operation("site=marker-hud/color").size());
			assertEquals(1, logs.operation("handling=malformed-id").size());
			assertEquals(1, logs.operation("handling=unknown-id").size());
			assertEquals(1, logs.operation("item=unknown:private").size());
			assertEquals(2, logs.operation("handling=recovered").size());
		}
	}

	@Test void livePointUsesDirectXpLookupAndKeepsRemovalDetectionAndDiagnostics() {
		ExperienceOrb removedOrb = new ExperienceOrb(null, 1.0, 2.0, 3.0, 5);
		removedOrb.setOldPosAndRot();
		int orbId = removedOrb.getId();
		var xpTarget = new Target.EntityTarget(WORLD, EntityLocator.runtimeId(orbId));
		var view = new MarkerView(ClientMarker.withLocalDuration(
			new MarkerSnapshot(new MarkerId(95), new UUID(0, 18), xpTarget,
				"entity", "attention", new MarkerAnchor(1, 2, 3), 0, 100), 0, 1, 100));
		@Nullable Minecraft previousGame = CommonClient.Game;
		Minecraft game = DoubleChestFixture.allocate(Minecraft.class);
		TestLevel level = DoubleChestFixture.allocate(TestLevel.class);
		game.level = level;
		CommonClient.Game = game;

		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			assertNull(view.livePoint(xpTarget, 0.5F));
			assertEquals(1, logs.operation("handling=entity-absent").size());

			removedOrb.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
			level.orb = removedOrb;
			assertNull(view.livePoint(xpTarget, 0.5F));
			assertEquals(1, logs.operation("handling=entity-removed").size());

			ExperienceOrb liveOrb = new ExperienceOrb(null, 2.0, 3.0, 4.0, 5);
			liveOrb.setId(orbId);
			liveOrb.setOldPosAndRot();
			level.orb = liveOrb;
			Vec3 point = Objects.requireNonNull(view.livePoint(xpTarget, 0.5F));
			assertEquals(EntityMarkerPoint.topCenter(liveOrb.getPosition(0.5F),
				liveOrb.getBoundingBox().getYsize()), point);
			assertEquals(1, logs.operation("handling=recovered").size());
		} finally {
			CommonClient.Game = previousGame;
			GameContext.clearRenderEntityLookupCache();
		}
	}

	private static MarkerSnapshot snapshot(long id, long entity, String type) {
		return new MarkerSnapshot(new MarkerId(id), new UUID(0, 18), new Target.EntityTarget(WORLD, new UUID(0, entity)),
			"entity", type, new MarkerAnchor(1, 2, 3), 0, 100);
	}

	private static PresentationView icon(String id, boolean authorized) {
		return new PresentationView(Map.of("minecraft:basic", new PresentationSection("minecraft:basic", 1, Map.of(
			"minecraft:item.icon", new PresentationValue.Flag(authorized), "minecraft:item.id", new PresentationValue.Text(id)), false)));
	}

	@NotNullByDefault
	private static final class TestLevel extends ClientLevel {
		private @Nullable ExperienceOrb orb;

		private TestLevel() {
			super(null, null, null, null, 0, 0, null, null, false, 0);
		}

		@Override
		public @Nullable Entity getEntity(int id) {
			return orb != null && orb.getId() == id ? orb : null;
		}
	}
}
