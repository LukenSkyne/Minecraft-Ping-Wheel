package nx.pingwheel.common.client.marker;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import nx.pingwheel.common.client.duration.ClientMarkerDisplayDuration;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerRemovalReason;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.marker.TargetKey;

import static nx.pingwheel.common.client.marker.ClientMarkerFixtures.localSnapshotSpanStore;
import static nx.pingwheel.common.client.marker.ClientMarkerFixtures.localStore;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@NotNullByDefault
class ClientMarkerStoreTest {

	private static final String OVERWORLD = "minecraft:overworld";
	private static final String NETHER = "minecraft:nether";
	private static final UUID OWNER = new UUID(0L, 100L);
	private static final UUID STRANGER = new UUID(0L, 200L);

	private static ClientMarkerStore newStore() {
		return localSnapshotSpanStore(10L);
	}

	private static MarkerSnapshot snapshot(MarkerId id, Target target, long arrival, long expires) {
		return snapshot(id, OWNER, target, arrival, expires);
	}

	private static MarkerSnapshot snapshot(MarkerId id, UUID owner, Target target, long arrival, long expires) {
		return new MarkerSnapshot(id, owner, target, "entity", "attention", new MarkerAnchor(0, 0, 0), arrival, expires);
	}

	private static MarkerSnapshot keyedSnapshot(
		MarkerId id, Target target, TargetKey key, long arrival, long expires
	) {
		return new MarkerSnapshot(id, OWNER, target, key, "block", "attention", new MarkerAnchor(0, 0, 0),
			arrival, expires);
	}

	private static List<MarkerId> hudIds(ClientMarkerStore store) {
		return store.hudRenderMarkers().stream().map(ClientMarker::id).toList();
	}

	private static List<MarkerId> renderIds(ClientMarkerStore store) {
		return store.renderMarkers().stream().map(ClientMarker::id).toList();
	}

	private static @Unmodifiable List<MarkerId> primaryIds(@Unmodifiable List<ClientMarkerStore.HudGroup> groups) {
		return groups.stream().map(group -> group.primary().id()).toList();
	}

	private static @Unmodifiable List<MarkerId> sourceIds(ClientMarkerStore.HudGroup group) {
		return group.sources().stream().map(ClientMarker::id).toList();
	}

	private static Target entityTarget(String dimension, UUID entity) {
		return new Target.EntityTarget(dimension, entity);
	}

	private static Target locationTarget(String dimension, double x) {
		return new Target.LocationTarget(dimension, x, 0, 0);
	}

	// --- created / upsert / idempotency ---

	@Test
	void createdStoresMarkerWithFallbackExpiry() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId id = new MarkerId(5L);

		store.onCreated(snapshot(id, target, 10L, 110L), 50L);

		ClientMarker marker = store.marker(id).orElseThrow();
		assertEquals(id, marker.id());
		assertEquals(target, marker.target());
		assertEquals(50L, marker.receivedAtLocalTick());
		// 50 + (110 - 10) + 10 = 160
		assertEquals(160L, marker.fallbackExpiresAtLocalTick());
		assertEquals(List.of(marker), store.allMarkers());
	}

	@Test
	void createdIsIdempotentForSameIdAndPayload() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(3L);
		MarkerSnapshot first = snapshot(id, locationTarget(OVERWORLD, 1), 10L, 110L);

		store.onCreated(first, 50L);
		ClientMarker original = store.marker(id).orElseThrow();
		store.onCreated(first, 50L);

		assertEquals(1, store.allMarkers().size());
		assertEquals(original, store.marker(id).orElseThrow());
	}

	@Test
	void ordinaryReceiptDoesNotSampleThePlaybackClock() {
		@NotNull ClientMarkerStore store = localStore(3, 9);
		@NotNull MarkerSnapshot ordinary = snapshot(new MarkerId(1), locationTarget(OVERWORLD, 1), 1, 10);
		store.onCreated(ordinary, 5, () -> fail("NONE has no playback clock"));
		@NotNull ClientMarker stored = store.marker(ordinary.id()).orElseThrow();
		assertEquals(EasterEgg.NONE, stored.easterEgg());
		assertEquals(0L, stored.easterEggStartedAtMillis());
		assertEquals(ClientMarker.withLocalDuration(ordinary, 5, 3, 9), stored);
	}

	@Test
	void staleRecoveryAndAuthoritativeExpiryKeepTheOriginalScriptAndOnlyClearAllowsAReplacement() {
		@NotNull ClientMarkerStore store = localStore(0, 400);
		@NotNull MarkerId id = new MarkerId(9);
		@NotNull Target target = locationTarget(OVERWORLD, 1);
		@NotNull MarkerSnapshot first = new MarkerSnapshot(id, OWNER, target, TargetKey.from(target),
			"location", "attention", new MarkerAnchor(1, 0, 0), 0, 200, EasterEgg.NEW_YEAR_LATE);
		@NotNull MarkerSnapshot conflict = new MarkerSnapshot(id, OWNER, target, first.targetKey(),
			"location", "attention", first.anchor(), 0, 200, EasterEgg.NEW_YEAR_EARLY);
		store.onCreated(first, 5, () -> 1234);
		store.expireFallback(205);
		@NotNull ClientMarker stale = store.marker(id).orElseThrow();
		assertTrue(stale.isStale());
		assertEquals(EasterEgg.NEW_YEAR_LATE, stale.easterEgg());
		assertEquals(1234, stale.easterEggStartedAtMillis());

		store.onCreated(conflict, 500, () -> fail("rejected replay sampled the clock"));
		assertSame(stale, store.renderMarkers().getFirst(), "rejection must not advance the store's local tick");
		store.onCreated(first, 210, () -> fail("recovery restarted playback"));
		@NotNull ClientMarker restored = store.marker(id).orElseThrow();
		assertTrue(restored.isSynchronized());
		assertEquals(410, restored.fallbackExpiresAtLocalTick());
		assertEquals(405, restored.displayExpiresAtLocalTick());
		assertEquals(1234, restored.easterEggStartedAtMillis());

		store.onRemoved(id, MarkerRemovalReason.EXPIRED, 211);
		store.onCreated(first, 212, () -> fail("tombstone allowed a new receipt"));
		assertEquals(restored.asStale(), store.marker(id).orElseThrow());
		store.clear();
		store.onCreated(conflict, 213, () -> 19000);
		assertEquals(EasterEgg.NEW_YEAR_EARLY, store.marker(id).orElseThrow().easterEgg());
		assertEquals(19000, store.marker(id).orElseThrow().easterEggStartedAtMillis());
	}

	@Test
	void createdSameIdReplacesPayloadWithLatest() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(3L);
		Target first = locationTarget(OVERWORLD, 1);
		Target second = locationTarget(OVERWORLD, 2);

		store.onCreated(snapshot(id, first, 10L, 110L), 50L);
		store.onCreated(snapshot(id, second, 10L, 110L), 60L);

		assertEquals(1, store.allMarkers().size());
		assertEquals(second, store.marker(id).orElseThrow().target());
	}

	@Test
	void externalSameIdUpsertReplacesLocatorWithoutChangingStableTargetKey() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(3L);
		Target.ExternalBlockTarget first = Target.ExternalBlockTarget.committed(
			OVERWORLD, "sable", "tracking-id", "minecraft:chest", "locator-a", true);
		Target.ExternalBlockTarget second = Target.ExternalBlockTarget.committed(
			OVERWORLD, "sable", "tracking-id", "minecraft:chest", "locator-b", true);

		store.onCreated(snapshot(id, first, 10L, 110L), 50L);
		TargetKey key = TargetKey.from(first);
		store.onCreated(snapshot(id, second, 10L, 110L), 60L);

		assertEquals(second, store.marker(id).orElseThrow().target());
		assertEquals(key, store.marker(id).orElseThrow().targetKey());
		assertEquals(1, store.allMarkers().size());
	}

	@Test
	void createdRejectsNullSnapshotAndNegativeTick() {
		ClientMarkerStore store = newStore();

		assertThrows(NullPointerException.class, () -> store.onCreated(null, 0L));
		assertThrows(IllegalArgumentException.class,
			() -> store.onCreated(snapshot(new MarkerId(1L), locationTarget(OVERWORLD, 1), 1L, 10L), -1L));
	}

	// --- removed / unknown ---

	@Test
	void removedRemovesMarker() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(7L);

		store.onCreated(snapshot(id, locationTarget(OVERWORLD, 1), 1L, 10L), 0L);
		store.onRemoved(id, MarkerRemovalReason.CANCELLED, 1L);

		assertTrue(store.marker(id).isEmpty());
		assertTrue(store.allMarkers().isEmpty());
	}

	@Test
	void removedUnknownIdIsSafe() {
		ClientMarkerStore store = newStore();

		assertDoesNotThrow(() -> store.onRemoved(new MarkerId(99L), MarkerRemovalReason.CANCELLED, 0L));
	}

	@Test
	void removalBeforeCreateBlocksLateCreateAndClearsUnknownWinnerSlot() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(7L);

		store.onWinnerChanged(key, Optional.of(id));
		assertTrue(store.onRemoved(id, MarkerRemovalReason.EXPIRED, 10L).isEmpty());
		assertTrue(store.winnerMarker(key).isEmpty());

		store.onCreated(snapshot(id, target, 1L, 20L), 11L);

		assertTrue(store.marker(id).isEmpty());
		assertTrue(store.renderMarkers().isEmpty());
		assertTrue(store.isAuthoritativelyRemoved(id));
	}

	@Test
	void hardRemovalBeforeCreateClearsUnknownWinnerSlot() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(7L);

		store.onWinnerChanged(key, Optional.of(id));
		assertTrue(store.onRemoved(id, MarkerRemovalReason.TARGET_INVALID, 10L).isEmpty());

		assertTrue(store.winnerMarker(key).isEmpty());
		assertTrue(store.isAuthoritativelyRemoved(id));
	}

	@Test
	void expiredMarkerCannotBeResynchronizedByALateCreatePacket() {
		ClientMarkerStore store = localStore(10L, 100L);
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId id = new MarkerId(8L);

		store.onCreated(snapshot(id, target, 1L, 20L), 0L);
		assertTrue(store.onRemoved(id, MarkerRemovalReason.EXPIRED, 10L).isEmpty());
		assertTrue(store.marker(id).orElseThrow().isStale());

		store.onCreated(snapshot(id, target, 1L, 20L), 11L);

		assertTrue(store.marker(id).orElseThrow().isStale());
		assertTrue(store.isAuthoritativelyRemoved(id));
	}

	@Test
	void removedClearsWinnerSlotsPointingToRemovedMarker() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(7L);

		store.onCreated(snapshot(id, target, 1L, 10L), 0L);
		store.onWinnerChanged(key, Optional.of(id));
		store.onRemoved(id, MarkerRemovalReason.CANCELLED, 1L);

		assertTrue(store.winnerMarker(key).isEmpty());
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());
	}

	@Test
	void removedDoesNotClearWinnerSlotsForOtherIds() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId removed = new MarkerId(7L);
		MarkerId kept = new MarkerId(8L);

		store.onCreated(snapshot(removed, target, 1L, 10L), 0L);
		store.onCreated(snapshot(kept, target, 2L, 20L), 0L);
		store.onWinnerChanged(key, Optional.of(kept));
		store.onRemoved(removed, MarkerRemovalReason.CANCELLED, 1L);

		assertEquals(kept, store.winnerMarker(key).orElseThrow().id());
	}

	@Test
	void removedRejectsNull() {
		ClientMarkerStore store = newStore();

		assertThrows(NullPointerException.class, () -> store.onRemoved(null, MarkerRemovalReason.CANCELLED, 0L));
	}

	// --- winner: order of arrival / out-of-order / empty / wrong key ---

	@Test
	void winnerIsHiddenUntilMarkerArrives() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(2L);

		store.onWinnerChanged(key, Optional.of(id));

		assertTrue(store.winnerMarker(key).isEmpty());
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());

		store.onCreated(snapshot(id, target, 1L, 10L), 0L);

		assertEquals(id, store.winnerMarker(key).orElseThrow().id());
		assertEquals(id, store.outlineWinnersInDimension(OVERWORLD).get(key).id());
	}

	@Test
	void winnerAnnouncedAfterCreationIsVisible() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(2L);

		store.onCreated(snapshot(id, target, 1L, 10L), 0L);

		assertTrue(store.winnerMarker(key).isEmpty());

		store.onWinnerChanged(key, Optional.of(id));

		assertEquals(id, store.winnerMarker(key).orElseThrow().id());
	}

	@Test
	void winnerEmptyClearsSlot() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(2L);

		store.onCreated(snapshot(id, target, 1L, 10L), 0L);
		store.onWinnerChanged(key, Optional.of(id));
		store.onWinnerChanged(key, Optional.empty());

		assertTrue(store.winnerMarker(key).isEmpty());
	}

	@Test
	void winnerEmptyForUnknownKeyIsSafe() {
		ClientMarkerStore store = newStore();

		assertDoesNotThrow(
			() -> store.onWinnerChanged(TargetKey.from(locationTarget(OVERWORLD, 1)), Optional.empty()));
	}

	@Test
	void winnerIdBelongingToMarkerWithDifferentKeyIsNotExposed() {
		ClientMarkerStore store = newStore();
		Target announced = locationTarget(OVERWORLD, 1);
		Target actual = locationTarget(OVERWORLD, 2);
		TargetKey announcedKey = TargetKey.from(announced);
		MarkerId id = new MarkerId(2L);

		store.onWinnerChanged(announcedKey, Optional.of(id));
		store.onCreated(snapshot(id, actual, 1L, 10L), 0L);

		assertTrue(store.winnerMarker(announcedKey).isEmpty());
		assertTrue(store.winnerMarker(TargetKey.from(actual)).isEmpty());
	}

	@Test
	void winnerRejectsNullArguments() {
		ClientMarkerStore store = newStore();
		TargetKey key = TargetKey.from(locationTarget(OVERWORLD, 1));

		assertThrows(NullPointerException.class, () -> store.onWinnerChanged(null, Optional.empty()));
		assertThrows(NullPointerException.class, () -> store.onWinnerChanged(key, null));
	}

	// --- dimension and ownership queries ---

	@Test
	void markersInDimensionFiltersByDimension() {
		ClientMarkerStore store = newStore();
		MarkerId overworldId = new MarkerId(1L);
		MarkerId netherId = new MarkerId(2L);

		store.onCreated(snapshot(overworldId, locationTarget(OVERWORLD, 1), 1L, 10L), 0L);
		store.onCreated(snapshot(netherId, locationTarget(NETHER, 1), 1L, 10L), 0L);

		assertEquals(List.of(overworldId), store.markersInDimension(OVERWORLD).stream().map(ClientMarker::id).toList());
		assertEquals(List.of(netherId), store.markersInDimension(NETHER).stream().map(ClientMarker::id).toList());
		assertTrue(store.markersInDimension("minecraft:the_end").isEmpty());
	}

	@Test
	void markersOwnedInDimensionFiltersByDimensionAndOwner() {
		ClientMarkerStore store = newStore();
		MarkerId ownedOverworld = new MarkerId(1L);
		MarkerId strangerOverworld = new MarkerId(2L);
		MarkerId ownedNether = new MarkerId(3L);

		store.onCreated(snapshot(ownedOverworld, locationTarget(OVERWORLD, 1), 1L, 10L), 0L);
		store.onCreated(
			new MarkerSnapshot(strangerOverworld, STRANGER, locationTarget(OVERWORLD, 2),
				"entity", "attention", new MarkerAnchor(0, 0, 0), 1L, 10L), 0L);
		store.onCreated(snapshot(ownedNether, locationTarget(NETHER, 1), 1L, 10L), 0L);

		assertEquals(
			List.of(ownedOverworld),
			store.markersOwnedInDimension(OVERWORLD, OWNER).stream().map(ClientMarker::id).toList());
		assertEquals(
			List.of(strangerOverworld),
			store.markersOwnedInDimension(OVERWORLD, STRANGER).stream().map(ClientMarker::id).toList());
		assertEquals(
			List.of(ownedNether),
			store.markersOwnedInDimension(NETHER, OWNER).stream().map(ClientMarker::id).toList());
		assertTrue(store.markersOwnedInDimension(OVERWORLD, UUID.randomUUID()).isEmpty());
	}

	@Test
	void dimensionQueriesRejectNull() {
		ClientMarkerStore store = newStore();

		assertThrows(NullPointerException.class, () -> store.markersInDimension(null));
		assertThrows(NullPointerException.class, () -> store.markersOwnedInDimension(null, OWNER));
		assertThrows(NullPointerException.class, () -> store.markersOwnedInDimension(OVERWORLD, null));
	}

	@Test
	void outlineWinnersInDimensionFiltersByDimensionAndKeyMatch() {
		ClientMarkerStore store = newStore();
		Target overworldTarget = locationTarget(OVERWORLD, 1);
		Target netherTarget = locationTarget(NETHER, 1);
		Target mismatchedTarget = locationTarget(OVERWORLD, 2);
		MarkerId overworldId = new MarkerId(1L);
		MarkerId netherId = new MarkerId(2L);
		MarkerId mismatchedId = new MarkerId(3L);

		store.onCreated(snapshot(overworldId, overworldTarget, 1L, 10L), 0L);
		store.onCreated(snapshot(netherId, netherTarget, 1L, 10L), 0L);
		store.onCreated(snapshot(mismatchedId, mismatchedTarget, 1L, 10L), 0L);
		store.onWinnerChanged(TargetKey.from(overworldTarget), Optional.of(overworldId));
		store.onWinnerChanged(TargetKey.from(netherTarget), Optional.of(netherId));
		// Slot announced for a key that mismatches the marker's own key.
		store.onWinnerChanged(TargetKey.from(locationTarget(OVERWORLD, 3)), Optional.of(mismatchedId));

		@Unmodifiable Map<TargetKey, ClientMarker> overworld = store.outlineWinnersInDimension(OVERWORLD);
		assertEquals(1, overworld.size());
		assertEquals(overworldId, overworld.get(TargetKey.from(overworldTarget)).id());

		@Unmodifiable Map<TargetKey, ClientMarker> nether = store.outlineWinnersInDimension(NETHER);
		assertEquals(1, nether.size());
		assertEquals(netherId, nether.get(TargetKey.from(netherTarget)).id());
	}

	@Test
	void outlineWinnersInDimensionRejectsNull() {
		ClientMarkerStore store = newStore();

		assertThrows(NullPointerException.class, () -> store.outlineWinnersInDimension(null));
	}

	// --- independent synchronization and display lifetimes ---

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void onlyAuthoritativeExpiryKeepsTheLastAssignedOutlineAfterTheSlotEmpties(boolean emptyFirst) {
		ClientMarkerStore store = localStore(10L, 30L);
		MarkerId id = new MarkerId(11);
		Target target = entityTarget(OVERWORLD, OWNER);
		TargetKey key = TargetKey.from(target);
		store.onCreated(snapshot(id, target, 0L, 5L), 0L);
		store.onWinnerChanged(key, Optional.of(id));
		assertEquals(id, store.outlineWinnersInDimension(OVERWORLD).get(key).id());

		if (emptyFirst) {
			store.onWinnerChanged(key, Optional.empty());
			store.expireFallback(15L);
			assertTrue(store.marker(id).orElseThrow().isStale());
			assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty(), "local STALE alone is not expiry proof");
			store.onRemoved(id, MarkerRemovalReason.EXPIRED, 15L);
		} else {
			store.onRemoved(id, MarkerRemovalReason.EXPIRED, 5L);
			assertEquals(id, store.outlineWinnersInDimension(OVERWORLD).get(key).id(), "the assigned winner is still visible");
			store.onWinnerChanged(key, Optional.empty());
		}

		assertTrue(store.winnerMarker(key).isEmpty(), "outline fallback does not write into the HUD winner projection");
		assertEquals(List.of(id), hudIds(store));
		assertEquals(id, store.outlineWinnersInDimension(OVERWORLD).get(key).id());
		store.expireFallback(29L);
		assertEquals(id, store.outlineWinnersInDimension(OVERWORLD).get(key).id());
		store.expireFallback(30L);
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());
	}

	@Test
	void newerAssignmentDiscardsExpiredOutlineHistoryEvenBeforeTheSnapshotArrives() {
		ClientMarkerStore store = localStore(10L, 30L);
		MarkerId expired = new MarkerId(11);
		MarkerId replacement = new MarkerId(12);
		Target target = entityTarget(OVERWORLD, OWNER);
		TargetKey key = TargetKey.from(target);
		store.onCreated(snapshot(expired, target, 0L, 5L), 0L);
		store.onWinnerChanged(key, Optional.of(expired));
		store.onWinnerChanged(key, Optional.empty());
		store.onRemoved(expired, MarkerRemovalReason.EXPIRED, 5L);
		assertEquals(expired, store.outlineWinnersInDimension(OVERWORLD).get(key).id());

		store.onWinnerChanged(key, Optional.of(replacement));
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());
		assertEquals(List.of(expired), hudIds(store));
		store.onWinnerChanged(key, Optional.empty());
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty(), "empty after a replacement must not resurrect its predecessor");
		store.onWinnerChanged(key, Optional.of(replacement));
		store.onCreated(snapshot(replacement, target, 5L, 15L), 5L);
		assertEquals(replacement, store.outlineWinnersInDimension(OVERWORLD).get(key).id());
	}

	@Test
	void hiddenAssignedWinnerAndLocalRecomputationDoNotAdmitTheVisibleLoserToOutlines() {
		MarkerId winner = new MarkerId(11);
		MarkerId loser = new MarkerId(12);
		ClientMarkerStore store = new ClientMarkerStore(10L, new ObservedServerClock(),
			snapshot -> ClientMarkerDisplayDuration.customTicks(snapshot.id().equals(winner) ? 4L : 30L));
		Target target = entityTarget(OVERWORLD, OWNER);
		TargetKey key = TargetKey.from(target);
		store.onCreated(snapshot(winner, target, 0L, 5L), 0L);
		store.onCreated(snapshot(loser, target, 2L, 20L), 2L);
		store.onWinnerChanged(key, Optional.of(winner));

		store.expireFallback(4L);
		assertTrue(store.marker(winner).isPresent());
		assertEquals(List.of(loser), hudIds(store));
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());

		store.expireFallback(15L);
		assertEquals(loser, store.winnerMarker(key).orElseThrow().id(), "loss recovery remains available to the HUD");
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());
		store.onWinnerChanged(key, Optional.empty());
		store.onRemoved(loser, MarkerRemovalReason.EXPIRED, 20L);
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty(), "a locally recomputed winner was never server-assigned");
	}

	@Test
	void hardRemovalAndStoreClearDiscardOutlineHistoryWithoutResurrectingAnId() {
		ClientMarkerStore store = localStore(10L, 30L);
		MarkerId id = new MarkerId(11);
		Target target = entityTarget(OVERWORLD, OWNER);
		TargetKey key = TargetKey.from(target);
		MarkerSnapshot snapshot = snapshot(id, target, 0L, 5L);
		store.onCreated(snapshot, 0L);
		store.onWinnerChanged(key, Optional.of(id));
		store.onWinnerChanged(key, Optional.empty());
		store.onRemoved(id, MarkerRemovalReason.EXPIRED, 5L);
		store.onRemoved(id, MarkerRemovalReason.TARGET_INVALID, 6L);
		store.onWinnerChanged(key, Optional.of(id));
		store.onCreated(snapshot, 6L);
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());
		assertTrue(store.marker(id).isEmpty());

		MarkerId next = new MarkerId(12);
		MarkerSnapshot nextSnapshot = snapshot(next, target, 6L, 8L);
		store.onCreated(nextSnapshot, 6L);
		store.onWinnerChanged(key, Optional.of(next));
		store.onWinnerChanged(key, Optional.empty());
		store.onRemoved(next, MarkerRemovalReason.EXPIRED, 8L);
		assertEquals(next, store.outlineWinnersInDimension(OVERWORLD).get(key).id());
		store.clear();
		store.onCreated(nextSnapshot, 8L);
		store.onRemoved(next, MarkerRemovalReason.EXPIRED, 10L);
		assertTrue(store.marker(next).isPresent());
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());
	}

	@Test
	void dismissalRequiresOwnershipDimensionAndAuthoritativeExpiryRatherThanFallbackStaleness() {
		ClientMarkerStore store = localStore(10L, 30L);
		MarkerId id = new MarkerId(11);
		Target target = entityTarget(OVERWORLD, OWNER);
		store.onCreated(snapshot(id, target, 0L, 5L), 0L);
		store.expireFallback(15L);
		assertTrue(store.marker(id).orElseThrow().isStale());
		assertFalse(store.dismissExpiredOwned(id, OWNER, OVERWORLD));
		store.onRemoved(id, MarkerRemovalReason.EXPIRED, 15L);
		assertFalse(store.dismissExpiredOwned(id, STRANGER, OVERWORLD));
		assertFalse(store.dismissExpiredOwned(id, OWNER, NETHER));
		assertTrue(store.dismissExpiredOwned(id, OWNER, OVERWORLD));
		assertTrue(store.marker(id).isEmpty());
		assertTrue(store.isAuthoritativelyRemoved(id));
	}

	@Test
	void expiredMarksMarkerStaleButRetainsAVisualUntilDisplayDeadline() {
		ClientMarkerStore store = localStore(10L, 200L);
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, target, 0L, 10L), 0L);
		store.onWinnerChanged(key, Optional.of(id));

		assertTrue(store.onRemoved(id, MarkerRemovalReason.EXPIRED, 10L).isEmpty());
		assertTrue(store.marker(id).orElseThrow().isStale());
		assertEquals(List.of(id), store.renderMarkers().stream().map(ClientMarker::id).toList());
		assertEquals(id, store.winnerMarker(key).orElseThrow().id());
	}

	@Test
	void expiredHardRemovesWhenTheDisplayDeadlineHasElapsed() {
		ClientMarkerStore store = localStore(10L, 5L);
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, target, 0L, 20L), 0L);

		assertEquals(
			List.of(id),
			store.onRemoved(id, MarkerRemovalReason.EXPIRED, 5L)
				.stream().map(ClientMarker::id).toList());
		assertTrue(store.marker(id).isEmpty());
		assertTrue(store.renderMarkers().isEmpty());
	}

	@Test
	void everyNonExpiredReasonHardRemovesImmediately() {
		long idValue = 1L;

		for (MarkerRemovalReason reason : MarkerRemovalReason.values()) {
			if (reason == MarkerRemovalReason.EXPIRED) {
				continue;
			}

			ClientMarkerStore store = localStore(10L, 200L);
			MarkerId id = new MarkerId(idValue++);
			store.onCreated(snapshot(id, locationTarget(OVERWORLD, idValue), 0L, 100L), 0L);

			assertEquals(
				List.of(id),
				store.onRemoved(id, reason, 1L).stream().map(ClientMarker::id).toList(),
				"reason=" + reason);
			assertTrue(store.marker(id).isEmpty(), "reason=" + reason);
		}
	}

	@Test
	void displayExpiryHidesWithoutDroppingSyncStateOrAllowingResurrection() {
		ClientMarkerStore store = localStore(10L, 5L);
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(1L);
		MarkerSnapshot source = snapshot(id, target, 0L, 20L);

		store.onCreated(source, 0L);
		store.onWinnerChanged(key, Optional.of(id));
		assertTrue(store.expireFallback(5L).isEmpty());

		assertTrue(store.marker(id).orElseThrow().isSynchronized());
		assertTrue(store.renderMarkers().isEmpty());
		assertTrue(store.winnerMarker(key).isEmpty());

		// A late/replayed create refreshes synchronization only. The frozen
		// visual deadline remains elapsed, so the marker cannot resurrect.
		store.onCreated(source, 6L);
		assertTrue(store.marker(id).orElseThrow().isSynchronized());
		assertTrue(store.renderMarkers().isEmpty());
		assertEquals(5L, store.marker(id).orElseThrow().displayExpiresAtLocalTick());
	}

	@Test
	void fallbackLossTransitionsToStaleAndEventuallyRemovesTheRecord() {
		ClientMarkerStore store = localStore(2L, 20L);
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, target, 0L, 4L), 0L);
		assertTrue(store.expireFallback(6L).isEmpty());
		assertTrue(store.marker(id).orElseThrow().isStale());
		assertEquals(List.of(id), store.renderMarkers().stream().map(ClientMarker::id).toList());

		assertEquals(List.of(id), store.expireFallback(20L).stream().map(ClientMarker::id).toList());
		assertTrue(store.marker(id).isEmpty());
		assertTrue(store.renderMarkers().isEmpty());
	}

	@Test
	void synchronizedSameTargetCreateSupersedesStaleRecord() {
		ClientMarkerStore store = localStore(2L, 20L);
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId staleId = new MarkerId(1L);
		MarkerId currentId = new MarkerId(2L);

		store.onCreated(snapshot(staleId, target, 0L, 4L), 0L);
		store.expireFallback(6L);
		assertTrue(store.marker(staleId).orElseThrow().isStale());

		List<ClientMarker> removed = store.onCreated(snapshot(currentId, target, 7L, 20L), 7L);

		assertEquals(List.of(staleId), removed.stream().map(ClientMarker::id).toList());
		assertTrue(store.marker(staleId).isEmpty());
		assertEquals(List.of(currentId), store.renderMarkers().stream().map(ClientMarker::id).toList());
	}

	// --- fallback expiry ---

	@Test
	void expireFallbackRejectsNegativeTick() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, locationTarget(OVERWORLD, 1), 1L, 11L), 0L);

		assertThrows(IllegalArgumentException.class, () -> store.expireFallback(-1L));
		assertTrue(store.marker(id).isPresent());
	}

	@Test
	void expireFallbackRemovesAtExactBoundary() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(1L);

		// fallback expiry = 50 + (110 - 10) + 10 = 160
		store.onCreated(snapshot(id, locationTarget(OVERWORLD, 1), 10L, 110L), 50L);

		assertTrue(store.expireFallback(159L).isEmpty());
		assertTrue(store.marker(id).isPresent());

		assertEquals(List.of(id), store.expireFallback(160L).stream().map(ClientMarker::id).toList());
		assertTrue(store.marker(id).isEmpty());
	}

	@Test
	void expireFallbackDoesNotRemoveEarly() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, locationTarget(OVERWORLD, 1), 10L, 110L), 50L);

		assertTrue(store.expireFallback(100L).isEmpty());
		assertTrue(store.marker(id).isPresent());
	}

	@Test
	void expireFallbackReturnsSortedRemovedList() {
		ClientMarkerStore store = newStore();
		MarkerId high = new MarkerId(7L);
		MarkerId low = new MarkerId(3L);

		// Both fallback-expire at 0 + (11 - 1) + 10 = 20.
		store.onCreated(snapshot(high, locationTarget(OVERWORLD, 1), 1L, 11L), 0L);
		store.onCreated(snapshot(low, locationTarget(OVERWORLD, 2), 1L, 11L), 0L);

		assertEquals(
			List.of(low, high),
			store.expireFallback(20L).stream().map(ClientMarker::id).toList());
	}

	@Test
	void expireFallbackRecomputesWinnerToLatestArrivalAmongRemaining() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId older = new MarkerId(1L);
		MarkerId newer = new MarkerId(2L);

		// older: arrival 10, expires 110, received 50 -> fallback 160
		store.onCreated(snapshot(older, target, 10L, 110L), 50L);
		// newer: arrival 20, expires 25, received 50 -> fallback 50 + 5 + 10 = 65
		store.onCreated(snapshot(newer, target, 20L, 25L), 50L);
		store.onWinnerChanged(key, Optional.of(newer));

		store.expireFallback(65L);

		assertTrue(store.marker(newer).isEmpty());
		assertEquals(older, store.winnerMarker(key).orElseThrow().id());
	}

	@Test
	void expireFallbackRecomputeTieBreakPrefersLargerId() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId smaller = new MarkerId(1L);
		MarkerId larger = new MarkerId(2L);
		MarkerId removedWinner = new MarkerId(3L);

		// All three share arrival 10; the removed winner expires first.
		store.onCreated(snapshot(smaller, target, 10L, 200L), 50L);
		store.onCreated(snapshot(larger, target, 10L, 200L), 50L);
		store.onCreated(snapshot(removedWinner, target, 10L, 20L), 50L);
		store.onWinnerChanged(key, Optional.of(removedWinner));

		// removedWinner fallback-expires at 50 + (20 - 10) + 10 = 70.
		store.expireFallback(70L);

		assertEquals(larger, store.winnerMarker(key).orElseThrow().id());
	}

	@Test
	void expireFallbackClearsWinnerWhenNoMatchingMarkerRemains() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, target, 10L, 20L), 50L);
		store.onWinnerChanged(key, Optional.of(id));

		// id fallback-expires at 50 + (20 - 10) + 10 = 70.
		store.expireFallback(70L);

		assertTrue(store.winnerMarker(key).isEmpty());
	}

	@Test
	void expireFallbackIgnoresRemainingMarkersWithDifferentKey() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		Target other = locationTarget(OVERWORLD, 2);
		MarkerId winner = new MarkerId(1L);
		MarkerId otherMarker = new MarkerId(2L);

		store.onCreated(snapshot(winner, target, 10L, 20L), 50L);
		store.onCreated(snapshot(otherMarker, other, 10L, 200L), 50L);
		store.onWinnerChanged(TargetKey.from(target), Optional.of(winner));

		// winner fallback-expires at 50 + (20 - 10) + 10 = 70.
		store.expireFallback(70L);

		assertTrue(store.winnerMarker(TargetKey.from(target)).isEmpty());
		assertTrue(store.marker(otherMarker).isPresent());
	}

	@Test
	void expireFallbackLeavesSlotWhenRemovedMarkerWasNotTheWinner() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);
		MarkerId loser = new MarkerId(2L);

		store.onCreated(snapshot(winner, target, 10L, 200L), 50L);
		store.onCreated(snapshot(loser, target, 10L, 20L), 50L);
		store.onWinnerChanged(key, Optional.of(winner));

		// loser fallback-expires at 50 + (20 - 10) + 10 = 70.
		store.expireFallback(70L);

		assertTrue(store.marker(loser).isEmpty());
		assertEquals(winner, store.winnerMarker(key).orElseThrow().id());
	}

	@Test
	void expireFallbackClearsMismatchedSlotAndRecomputesOwnKeySlot() {
		ClientMarkerStore store = newStore();
		Target ownTarget = locationTarget(OVERWORLD, 1);
		TargetKey ownKey = TargetKey.from(ownTarget);
		Target otherTarget = locationTarget(OVERWORLD, 2);
		TargetKey otherKey = TargetKey.from(otherTarget);
		MarkerId expiredWinner = new MarkerId(1L);
		MarkerId fallback = new MarkerId(2L);
		MarkerId otherMarker = new MarkerId(3L);

		store.onCreated(snapshot(expiredWinner, ownTarget, 10L, 20L), 50L);
		store.onCreated(snapshot(fallback, ownTarget, 10L, 200L), 50L);
		store.onCreated(snapshot(otherMarker, otherTarget, 10L, 200L), 50L);

		// Own-key slot correctly references the expiring winner.
		store.onWinnerChanged(ownKey, Optional.of(expiredWinner));
		// Mismatched slot for another key also references the expiring id.
		store.onWinnerChanged(otherKey, Optional.of(expiredWinner));

		// expiredWinner fallback-expires at 50 + (20 - 10) + 10 = 70.
		store.expireFallback(70L);

		// The own-key slot is recomputed to the remaining same-target marker.
		assertEquals(fallback, store.winnerMarker(ownKey).orElseThrow().id());
		// The mismatched slot is cleared, not recomputed: otherMarker stays hidden.
		assertTrue(store.winnerMarker(otherKey).isEmpty());
		assertTrue(store.marker(otherMarker).isPresent());
	}

	@Test
	void expireFallbackRecomputeOverwrittenByLaterAuthoritativeUpdate() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId older = new MarkerId(1L);
		MarkerId newer = new MarkerId(2L);

		store.onCreated(snapshot(older, target, 10L, 110L), 50L);
		store.onCreated(snapshot(newer, target, 20L, 25L), 50L);
		store.onWinnerChanged(key, Optional.of(newer));

		store.expireFallback(65L);

		assertEquals(older, store.winnerMarker(key).orElseThrow().id());

		// The authoritative update after the fallback recompute simply wins.
		store.onWinnerChanged(key, Optional.empty());
		assertTrue(store.winnerMarker(key).isEmpty());
	}

	@Test
	void expireFallbackSaturatesWithoutOverflowRemovingEarly() {
		ClientMarkerStore store = newStore();
		MarkerId id = new MarkerId(1L);

		// Server lifetime Long.MAX_VALUE -> fallback expiry saturates at Long.MAX_VALUE.
		store.onCreated(snapshot(id, locationTarget(OVERWORLD, 1), 0L, Long.MAX_VALUE), 5L);

		assertTrue(store.expireFallback(Long.MAX_VALUE - 1L).isEmpty());
		assertEquals(List.of(id), store.expireFallback(Long.MAX_VALUE).stream().map(ClientMarker::id).toList());
	}

	// --- HUD render selection ---

	@Test
	void hudRenderMarkersSelectsTheAnnouncedWinnerOverANewerSameTargetRecord() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);
		MarkerId newer = new MarkerId(2L);

		store.onCreated(snapshot(winner, target, 10L, 110L), 50L);
		store.onCreated(snapshot(newer, target, 20L, 120L), 50L);
		store.onWinnerChanged(key, Optional.of(winner));

		assertEquals(List.of(winner), hudIds(store));
		// The generic renderable-record projection still carries every
		// visually active record, including the non-selected one.
		assertEquals(List.of(winner, newer), renderIds(store));
	}

	@Test
	void hudRenderMarkersPrefersTheWinnerAcrossSenders() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);
		MarkerId later = new MarkerId(2L);

		store.onCreated(snapshot(winner, OWNER, target, 10L, 110L), 50L);
		store.onCreated(snapshot(later, STRANGER, target, 20L, 120L), 50L);
		store.onWinnerChanged(key, Optional.of(winner));

		assertEquals(List.of(winner), hudIds(store));
	}

	@Test
	void hudRenderMarkersFallsBackToLatestArrivalWhileTheWinnerIsNotYetKnown() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId older = new MarkerId(1L);
		MarkerId newer = new MarkerId(2L);

		store.onCreated(snapshot(older, target, 10L, 110L), 50L);
		store.onCreated(snapshot(newer, target, 20L, 120L), 50L);
		store.onWinnerChanged(key, Optional.of(new MarkerId(9L)));

		assertEquals(List.of(newer), hudIds(store));
	}

	@Test
	void hudRenderMarkersFallbackTieBreakPrefersTheLargerMarkerId() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId smaller = new MarkerId(1L);
		MarkerId larger = new MarkerId(2L);

		store.onCreated(snapshot(smaller, target, 10L, 110L), 50L);
		store.onCreated(snapshot(larger, target, 10L, 110L), 50L);

		assertEquals(List.of(larger), hudIds(store));
	}

	@Test
	void hudRenderMarkersFallsBackAfterTheWinnerVisualDeadlineWithoutResettingIt() {
		ClientMarkerStore store = new ClientMarkerStore(100L, new ObservedServerClock(),
			snapshot -> ClientMarkerDisplayDuration.customTicks(snapshot.id().value() == 1L ? 5L : 200L));
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId expiredWinner = new MarkerId(1L);
		MarkerId older = new MarkerId(2L);
		MarkerId newer = new MarkerId(3L);

		store.onCreated(snapshot(expiredWinner, target, 10L, 110L), 0L);
		store.onCreated(snapshot(older, target, 5L, 105L), 0L);
		store.onCreated(snapshot(newer, target, 20L, 120L), 0L);
		store.onWinnerChanged(key, Optional.of(expiredWinner));

		// Observing tick 5 elapses the winner's visual deadline while its
		// fallback deadline stays far in the future, so the record is retained.
		assertTrue(store.expireFallback(5L).isEmpty());

		assertEquals(List.of(newer), hudIds(store));
		assertEquals(List.of(older, newer), renderIds(store));

		// The fallback selection neither resurrects nor extends the visual.
		ClientMarker retained = store.marker(expiredWinner).orElseThrow();
		assertTrue(retained.isSynchronized());
		assertEquals(5L, retained.displayExpiresAtLocalTick());
	}

	@Test
	void hudRenderMarkersUsesTheWinnerAnnouncedBeforeTheRecordArrives() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);
		MarkerId newer = new MarkerId(2L);

		store.onWinnerChanged(key, Optional.of(winner));
		assertTrue(store.hudRenderMarkers().isEmpty());

		store.onCreated(snapshot(winner, target, 10L, 110L), 50L);
		store.onCreated(snapshot(newer, target, 20L, 120L), 50L);

		assertEquals(List.of(winner), hudIds(store));
	}

	@Test
	void hudRenderMarkersSwitchesToTheWinnerAnnouncedAfterTheRecordsArrive() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);
		MarkerId newer = new MarkerId(2L);

		store.onCreated(snapshot(winner, target, 10L, 110L), 50L);
		store.onCreated(snapshot(newer, target, 20L, 120L), 50L);

		// Before the announcement the latest same-target record is selected.
		assertEquals(List.of(newer), hudIds(store));

		store.onWinnerChanged(key, Optional.of(winner));

		assertEquals(List.of(winner), hudIds(store));
	}

	@Test
	void hudRenderMarkersKeepsDistinctTargetsAndDimensionsSeparate() {
		ClientMarkerStore store = newStore();
		MarkerId third = new MarkerId(3L);
		MarkerId first = new MarkerId(1L);
		MarkerId second = new MarkerId(2L);

		store.onCreated(snapshot(third, locationTarget(OVERWORLD, 3), 10L, 110L), 50L);
		store.onCreated(snapshot(first, locationTarget(OVERWORLD, 1), 10L, 110L), 50L);
		store.onCreated(snapshot(second, locationTarget(NETHER, 1), 10L, 110L), 50L);

		assertEquals(List.of(first, second, third), hudIds(store));
	}

	@Test
	void hudRenderMarkersKeepsAStaleWinnerWhileItsVisualIsActive() {
		ClientMarkerStore store = localStore(10L, 200L);
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);

		store.onCreated(snapshot(winner, target, 0L, 20L), 0L);
		store.onWinnerChanged(key, Optional.of(winner));
		assertTrue(store.onRemoved(winner, MarkerRemovalReason.EXPIRED, 1L).isEmpty());
		assertTrue(store.marker(winner).orElseThrow().isStale());

		assertEquals(List.of(winner), hudIds(store));
	}

	@Test
	void hudRenderMarkersFallsBackAfterTheWinnerRecordIsHardRemoved() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);
		MarkerId remaining = new MarkerId(2L);

		store.onCreated(snapshot(winner, target, 10L, 110L), 50L);
		store.onCreated(snapshot(remaining, target, 20L, 120L), 50L);
		store.onWinnerChanged(key, Optional.of(winner));
		store.onRemoved(winner, MarkerRemovalReason.TARGET_INVALID, 51L);

		assertTrue(store.winnerMarker(key).isEmpty());
		assertEquals(List.of(remaining), hudIds(store));
	}

	// --- HUD groups ---

	@Test
	void hudGroupsIncludeAllSameTargetAuthorsAndOrderSourcesByArrivalThenMarkerId() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId oldest = new MarkerId(6L);
		MarkerId sameTickSmallerId = new MarkerId(2L);
		MarkerId sameTickLargerId = new MarkerId(9L);
		MarkerId newest = new MarkerId(4L);

		// Creation order differs from arrival order; every record shares one TargetKey.
		store.onCreated(snapshot(oldest, STRANGER, target, 10L, 110L), 0L);
		store.onCreated(snapshot(sameTickSmallerId, OWNER, target, 20L, 120L), 0L);
		store.onCreated(snapshot(newest, STRANGER, target, 30L, 130L), 0L);
		store.onCreated(snapshot(sameTickLargerId, OWNER, target, 20L, 120L), 0L);

		@Unmodifiable List<ClientMarkerStore.HudGroup> groups = store.hudGroups();

		assertEquals(1, groups.size());
		ClientMarkerStore.HudGroup group = groups.getFirst();
		assertEquals(newest, group.primary().id());
		assertEquals(List.of(newest, sameTickLargerId, sameTickSmallerId, oldest), sourceIds(group));
		assertEquals(
			List.of(STRANGER, OWNER, OWNER, STRANGER),
			group.sources().stream().map(ClientMarker::owner).toList());
		assertEquals(
			1L,
			group.sources().stream().filter(marker -> marker.id().equals(group.primary().id())).count());
		assertEquals(List.of(group.primary()), store.hudRenderMarkers());
	}

	@Test
	void hudGroupsSelectAnnouncedWinnerForPrimaryIndependentlyOfSourceOrder() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId winner = new MarkerId(1L);
		MarkerId newer = new MarkerId(2L);

		store.onCreated(snapshot(winner, OWNER, target, 10L, 110L), 0L);
		store.onCreated(snapshot(newer, STRANGER, target, 20L, 120L), 0L);
		store.onWinnerChanged(key, Optional.of(winner));

		ClientMarkerStore.HudGroup group = store.hudGroups().getFirst();

		assertEquals(winner, group.primary().id());
		assertEquals(List.of(newer, winner), sourceIds(group));
		assertEquals(List.of(group.primary()), store.hudRenderMarkers());
		assertEquals(winner, store.winnerMarker(key).orElseThrow().id());

		store.onWinnerChanged(key, Optional.empty());
		ClientMarkerStore.HudGroup fallback = store.hudGroups().getFirst();

		assertEquals(newer, fallback.primary().id());
		assertEquals(List.of(newer, winner), sourceIds(fallback));
		assertTrue(store.winnerMarker(key).isEmpty());
	}

	@Test
	void hudGroupsUseFrozenTargetKeysAndKeepDistinctKeysSeparate() {
		ClientMarkerStore store = newStore();
		Target leftChest = new Target.BlockTarget(OVERWORLD, 1, 64, 0, "minecraft:chest");
		Target rightChest = new Target.BlockTarget(OVERWORLD, 2, 64, 0, "minecraft:chest");
		TargetKey chestKey = new TargetKey.DoubleChestKey(
			OVERWORLD, 1, 64, 0, 2, 64, 0, "minecraft:chest");
		Target location = locationTarget(OVERWORLD, 1);
		Target netherLocation = locationTarget(NETHER, 1);
		MarkerId left = new MarkerId(9L);
		MarkerId right = new MarkerId(4L);
		MarkerId locationMarker = new MarkerId(2L);
		MarkerId netherMarker = new MarkerId(6L);

		store.onCreated(keyedSnapshot(left, leftChest, chestKey, 10L, 110L), 0L);
		store.onCreated(snapshot(locationMarker, location, 5L, 105L), 0L);
		store.onCreated(keyedSnapshot(right, rightChest, chestKey, 20L, 120L), 0L);
		store.onCreated(snapshot(netherMarker, netherLocation, 7L, 107L), 0L);

		@Unmodifiable List<ClientMarkerStore.HudGroup> groups = store.hudGroups();

		assertEquals(List.of(locationMarker, right, netherMarker), primaryIds(groups));
		assertEquals(List.of(locationMarker), sourceIds(groups.get(0)));
		assertEquals(TargetKey.from(location), groups.get(0).primary().targetKey());
		assertEquals(List.of(right, left), sourceIds(groups.get(1)));
		assertEquals(chestKey, groups.get(1).primary().targetKey());
		assertEquals(List.of(netherMarker), sourceIds(groups.get(2)));
		assertEquals(TargetKey.from(netherLocation), groups.get(2).primary().targetKey());
	}

	@Test
	void hudGroupsKeepAnAllowedStaleRecordUntilItsVisualDeadline() {
		ClientMarkerStore store = localStore(10L, 200L);
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, target, 0L, 20L), 0L);
		store.onWinnerChanged(key, Optional.of(id));
		assertTrue(store.onRemoved(id, MarkerRemovalReason.EXPIRED, 1L).isEmpty());
		assertTrue(store.marker(id).orElseThrow().isStale());

		ClientMarkerStore.HudGroup group = store.hudGroups().getFirst();

		assertEquals(id, group.primary().id());
		assertTrue(group.primary().isStale());
		assertEquals(List.of(id), sourceIds(group));
		assertEquals(List.of(id), hudIds(store));

		store.expireFallback(200L);

		assertTrue(store.marker(id).isEmpty());
		assertTrue(store.hudGroups().isEmpty());
		assertTrue(store.hudRenderMarkers().isEmpty());
	}

	@Test
	void hudGroupsDropInvalidatedAndVisuallyElapsedRecordsWithoutWritingBack() {
		MarkerId winner = new MarkerId(1L);
		MarkerId remaining = new MarkerId(2L);
		MarkerId invalidated = new MarkerId(3L);
		ClientMarkerStore store = new ClientMarkerStore(10L, new ObservedServerClock(),
			snapshot -> ClientMarkerDisplayDuration.customTicks(snapshot.id().equals(winner) ? 5L : 100L));
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);

		store.onCreated(snapshot(winner, target, 10L, 110L), 0L);
		store.onCreated(snapshot(remaining, target, 20L, 120L), 0L);
		store.onCreated(snapshot(invalidated, target, 30L, 130L), 0L);
		store.onWinnerChanged(key, Optional.of(winner));
		store.onRemoved(invalidated, MarkerRemovalReason.TARGET_INVALID, 1L);

		ClientMarkerStore.HudGroup active = store.hudGroups().getFirst();

		assertEquals(winner, active.primary().id());
		assertEquals(List.of(remaining, winner), sourceIds(active));
		assertEquals(winner, store.winnerMarker(key).orElseThrow().id());

		// Tick 5 elapses only the winner's visual deadline; its fallback is not
		// due yet, so the record stays stored but leaves the renderable group.
		assertTrue(store.expireFallback(5L).isEmpty());

		@Unmodifiable List<ClientMarkerStore.HudGroup> groups = store.hudGroups();
		assertEquals(1, groups.size());
		assertEquals(remaining, groups.getFirst().primary().id());
		assertEquals(List.of(remaining), sourceIds(groups.getFirst()));
		assertTrue(store.marker(winner).isPresent());
		assertTrue(store.winnerMarker(key).isEmpty());
		assertEquals(List.of(remaining), hudIds(store));

		store.onRemoved(remaining, MarkerRemovalReason.TARGET_INVALID, 6L);

		assertTrue(store.hudGroups().isEmpty());
		assertTrue(store.hudRenderMarkers().isEmpty());
	}

	@Test
	void hudGroupsAndGroupSourcesAreImmutable() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		MarkerId first = new MarkerId(1L);
		MarkerId second = new MarkerId(2L);

		store.onCreated(snapshot(first, target, 10L, 110L), 0L);
		store.onCreated(snapshot(second, target, 20L, 120L), 0L);

		@Unmodifiable List<ClientMarkerStore.HudGroup> groups = store.hudGroups();
		ClientMarkerStore.HudGroup group = groups.getFirst();

		assertEquals(List.of(second, first), sourceIds(group));
		assertThrows(UnsupportedOperationException.class, () -> groups.add(group));
		assertThrows(UnsupportedOperationException.class, () -> group.sources().add(group.primary()));
		assertThrows(UnsupportedOperationException.class, () -> group.sources().remove(0));

		List<ClientMarker> mutableSources = new ArrayList<>(group.sources());
		ClientMarkerStore.HudGroup copy = new ClientMarkerStore.HudGroup(group.primary(), mutableSources);
		mutableSources.clear();

		assertEquals(List.of(second, first), sourceIds(copy));
	}

	// --- clear / immutability / deterministic ordering ---

	@Test
	void clearDropsMarkersAndWinners() {
		ClientMarkerStore store = newStore();
		Target target = locationTarget(OVERWORLD, 1);
		TargetKey key = TargetKey.from(target);
		MarkerId id = new MarkerId(1L);

		store.onCreated(snapshot(id, target, 1L, 10L), 0L);
		store.onWinnerChanged(key, Optional.of(id));

		store.clear();

		assertTrue(store.allMarkers().isEmpty());
		assertTrue(store.winnerMarker(key).isEmpty());
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());
	}

	@Test
	void allMarkersAreSortedByMarkerId() {
		ClientMarkerStore store = newStore();

		store.onCreated(snapshot(new MarkerId(7L), locationTarget(OVERWORLD, 1), 1L, 10L), 0L);
		store.onCreated(snapshot(new MarkerId(3L), locationTarget(OVERWORLD, 2), 1L, 10L), 0L);
		store.onCreated(snapshot(new MarkerId(5L), locationTarget(OVERWORLD, 3), 1L, 10L), 0L);

		assertEquals(
			List.of(new MarkerId(3L), new MarkerId(5L), new MarkerId(7L)),
			store.allMarkers().stream().map(ClientMarker::id).toList());
	}

	@Test
	void markerQueryRejectsNull() {
		ClientMarkerStore store = newStore();

		assertThrows(NullPointerException.class, () -> store.marker(null));
		assertThrows(NullPointerException.class, () -> store.winnerMarker(null));
	}

	@Test
	void constructorRejectsNegativeGraceTicks() {
		assertThrows(IllegalArgumentException.class, () -> localStore(-1L, 1L));
	}

	@Test
	void listsAreImmutable() {
		ClientMarkerStore store = newStore();
		store.onCreated(snapshot(new MarkerId(1L), locationTarget(OVERWORLD, 1), 1L, 11L), 0L);
		store.onCreated(snapshot(new MarkerId(2L), locationTarget(OVERWORLD, 2), 1L, 11L), 0L);

		assertThrows(UnsupportedOperationException.class, () -> store.allMarkers().add(null));
		assertThrows(UnsupportedOperationException.class, () -> store.markersInDimension(OVERWORLD).clear());
		assertThrows(UnsupportedOperationException.class, () -> store.hudRenderMarkers().add(null));
		assertThrows(
			UnsupportedOperationException.class,
			() -> store.expireFallback(20L).remove(0));
	}

	@Test
	void outlineWinnerMapIsUnmodifiableAndOrderedByMarkerId() {
		ClientMarkerStore store = newStore();
		Target firstTarget = locationTarget(OVERWORLD, 1);
		Target secondTarget = locationTarget(OVERWORLD, 2);
		MarkerId first = new MarkerId(4L);
		MarkerId second = new MarkerId(2L);

		store.onCreated(snapshot(first, firstTarget, 1L, 10L), 0L);
		store.onCreated(snapshot(second, secondTarget, 1L, 10L), 0L);
		store.onWinnerChanged(TargetKey.from(firstTarget), Optional.of(first));
		store.onWinnerChanged(TargetKey.from(secondTarget), Optional.of(second));

		@Unmodifiable Map<TargetKey, ClientMarker> winners = store.outlineWinnersInDimension(OVERWORLD);

		assertEquals(List.of(second, first), winners.values().stream().map(ClientMarker::id).toList());
		assertThrows(UnsupportedOperationException.class,
			() -> winners.put(TargetKey.from(locationTarget(OVERWORLD, 3)), null));
	}

	@Test
	void winnerQueriesIgnoreMismatchedSlotWhenMarkerArrivesLater() {
		ClientMarkerStore store = newStore();
		Target announced = locationTarget(OVERWORLD, 1);
		Target actual = locationTarget(OVERWORLD, 2);
		TargetKey announcedKey = TargetKey.from(announced);
		TargetKey actualKey = TargetKey.from(actual);
		MarkerId id = new MarkerId(2L);

		store.onWinnerChanged(announcedKey, Optional.of(id));

		assertTrue(store.winnerMarker(announcedKey).isEmpty());

		store.onCreated(snapshot(id, actual, 1L, 10L), 0L);

		assertTrue(store.winnerMarker(announcedKey).isEmpty());
		assertTrue(store.outlineWinnersInDimension(OVERWORLD).isEmpty());

		// The actual key was never announced, so it stays hidden as well.
		assertTrue(store.winnerMarker(actualKey).isEmpty());
	}
}
