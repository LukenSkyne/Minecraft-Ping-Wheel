package nx.pingwheel.common.client.spatial;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import nx.pingwheel.common.client.spatial.InventoryListModel.Direction;
import nx.pingwheel.common.client.spatial.InventoryListModel.Entry;
import nx.pingwheel.common.client.spatial.InventoryListModel.Snapshot;
import nx.pingwheel.common.client.spatial.InventoryListModel.Status;
import nx.pingwheel.common.config.InventoryInteractionMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static nx.pingwheel.common.client.spatial.InventoryListModel.Side.LEFT;
import static nx.pingwheel.common.client.spatial.InventoryListModel.Side.RIGHT;
import static nx.pingwheel.common.config.InventoryInteractionMode.FREE;
import static nx.pingwheel.common.config.InventoryInteractionMode.FULL_MAPPING;
import static nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID;
import static nx.pingwheel.common.presentation.inventory.InventoryResourceKind.ITEM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Discovery, selection and fractional row coordinates, independent of input timing and rendering. */
@NotNullByDefault
class InventoryListModelTest {
	private static @NotNull Entry item(@NotNull String key, long count) {
		return new Entry(key, key, count, "common");
	}

	private static @NotNull Entry fluid(@NotNull String key, long count) {
		return new Entry(FLUID, key, key, count, null);
	}

	private static @NotNull InventoryListModel open(@NotNull InventoryInteractionMode mode, int capacity,
		@NotNull Entry @NotNull @Unmodifiable ... entries) {
		@NotNull InventoryListModel model = new InventoryListModel(capacity, mode);
		model.open(List.of(entries), 0, 0, 90);
		return model;
	}

	private static @NotNull InventoryListModel numbered(@NotNull InventoryInteractionMode mode, int capacity, int count) {
		@NotNull InventoryListModel model = new InventoryListModel(capacity, mode);
		model.open(IntStream.range(0, count).mapToObj(i -> item("r" + i, count - i)).toList(), 0, 0, 90);
		return model;
	}

	private static @NotNull @Unmodifiable List<@NotNull String> keys(@NotNull InventoryListModel model) {
		return model.snapshot().entries().stream().map(Entry::key).toList();
	}

	private static void assertSelection(@NotNull InventoryListModel model, @Nullable String key, int index, double start) {
		assertEquals(key, model.selectedKey());
		assertEquals(index, model.selectedIndex());
		assertEquals(start, model.windowStart());
		@NotNull Snapshot snapshot = model.snapshot();
		assertEquals(key, snapshot.selectedKey());
		assertEquals(index, snapshot.selectedIndex());
		assertEquals(start, snapshot.windowStart());
	}

	@Test
	void discoverySortsWithinGroupsWithStableTiesAndRetainsTheKeyUntilExplicitRemoval() {
		@NotNull InventoryListModel model = open(FULL_MAPPING, 3,
			fluid("FLUID:x", Long.MAX_VALUE), item("a", 10), item("ITEM:x", 20), item("c", 20));
		assertEquals(List.of("ITEM:x", "c", "a", "FLUID:x"), keys(model));
		assertTrue(model.applyBatch(List.of(item("z", 30))));
		assertEquals(List.of("z", "ITEM:x", "c", "a", "FLUID:x"), keys(model));
		assertSelection(model, "ITEM:x", 1, 0);
		assertEquals(1, model.mappedPosition());
		assertTrue(model.select("FLUID:x"));
		assertFalse(model.select("missing"));
		model.retainKeys(Set.of("FLUID:x"));
		assertSelection(model, "FLUID:x", 0, 0);
	}

	@Test
	void sparseBatchesCoalesceDuplicatesAndUpdateEvenZeroInPlace() {
		@NotNull InventoryListModel model = open(FREE, 3, item("a", 1));
		assertTrue(model.applyBatch(List.of(item("b", 2), item("b", 9), item("c", 5))));
		assertEquals(List.of("b", "c", "a"), keys(model));
		@NotNull Entry changed = new Entry("b", "new label", 0, "rare");
		assertFalse(model.applyBatch(List.of(changed)));
		assertTrue(model.updateCount("c", 100));
		assertFalse(model.updateCount("missing", 9));
		assertEquals(List.of(changed, item("c", 100), item("a", 1)), model.snapshot().entries());
		assertTrue(model.select("b"));
		assertSelection(model, "b", 0, 0);
	}

	@Test
	void fractionalAndClampedScrollFreezeExistingOrderButReopeningSortsAgain() {
		@NotNull InventoryListModel model = open(FULL_MAPPING, 3, item("a", 10), item("b", 5));
		assertFalse(model.scrollBy(-1));
		assertTrue(model.applyBatch(List.of(item("c", 2), item("d", 25), item("b", 100))));
		assertEquals(List.of("a", "b", "d", "c"), keys(model));
		model.scrollBy(1.25);
		model.setStatus(Status.COMPLETE);
		@NotNull Snapshot before = model.snapshot();
		model.close();
		assertFalse(model.isOpen());
		assertSelection(model, null, -1, 0);
		assertFalse(model.applyBatch(List.of(item("stale", 3))));
		model.open(before.entries(), 0, 0, 90);
		assertTrue(model.isOpen());
		assertEquals(Status.UPDATING, model.status());
		assertEquals(List.of("b", "d", "a", "c"), keys(model));
		assertSelection(model, "b", 0, 0);
		assertTrue(model.scrollBy(0.25));
		model.applyBatch(List.of(item("new", 999)));
		assertEquals("new", keys(model).getLast());
	}

	@Test
	void watermarkAndSnapshotsStayIndependentOfDataChanges() {
		@NotNull InventoryListModel model = open(FREE, 2, item("a", 1));
		@NotNull Snapshot before = model.snapshot();
		assertThrows(UnsupportedOperationException.class, () -> before.entries().add(item("b", 2)));
		model.setStatus(Status.COMPLETE);
		assertEquals(before.entries(), model.snapshot().entries());
		model.updateCount("a", 0);
		assertEquals(Status.COMPLETE, model.snapshot().status());
		assertEquals(Status.UPDATING, before.status());
		assertEquals(1, before.entries().getFirst().count());
	}

	@Test
	void freeScrollMovesOnlyTheWindowAndDirectHitsNeverRecenterIt() {
		@NotNull InventoryListModel model = numbered(FREE, 3, 8);
		model.initializeSelection(1);
		assertTrue(model.scrollBy(0.25));
		assertSelection(model, "r1", 1, 0.25);
		model.pointAt(3, true);
		assertSelection(model, "r3", 3, 0.25);
		assertEquals(1, model.glide(1));
		assertEquals(0, model.wheel(0.5f));
		assertSelection(model, "r3", 3, 1.75);
		assertEquals(1, model.windowFirst());
		assertEquals(1, model.snapshot().windowFirst());
		model.pointAt(1, false);
		assertSelection(model, "r1", 1, 1.75);
		assertTrue(model.setWindowStart(1));
		assertFalse(model.setWindowStart(1));
		assertSelection(model, "r1", 1, 1);
	}

	@Test
	void freeOutsideHitSurvivesUpdatesAndResizeWithoutLosingTheWindow() {
		@NotNull InventoryListModel model = numbered(FREE, 2, 6);
		model.scrollBy(2.25);
		model.pointAt(-1, true);
		assertSelection(model, null, -1, 2.25);
		model.applyBatch(List.of(item("r3", 0), item("new", 90)));
		model.retainKeys(Set.of("r0", "r1", "r2", "r3", "r4", "new"));
		model.setVisibleRows(3);
		model.restoreSlot(0.5);
		assertSelection(model, null, -1, 2.25);
		model.setVisibleRows(5);
		assertSelection(model, null, -1, 1);
		model.pointAt(2, true);
		assertSelection(model, "r2", 2, 1);
	}

	@Test
	void freeInitializationRefreshAndAutomaticRevealDoNotFreezeOrdering() {
		@NotNull InventoryListModel model = numbered(FREE, 3, 6);
		model.initializeSelection(-1);
		assertEquals(0, model.selectedIndex());
		model.initializeSelection(99);
		assertSelection(model, "r2", 2, 0);
		model.setWindowStart(0.25);
		model.pointAt(1, false);
		model.applyBatch(List.of(item("z", 100)));
		assertSelection(model, "r1", 2, 1.25);
		model.setVisibleRows(1);
		assertSelection(model, "r1", 2, 1.25);
		model.applyBatch(List.of(item("y", 200)));
		assertEquals(List.of("y", "z", "r0", "r1", "r2", "r3", "r4", "r5"), keys(model));
		assertSelection(model, "r1", 3, 2.25);
		model.restoreSlot(-0.5);
		assertSelection(model, "r1", 3, 3.5);
		model.setVisibleRows(3);
		assertSelection(model, "r1", 3, 3.5);
	}

	@Test
	void slotRestorationKeepsIntersectingRowsAndClampsDisjointOnes() {
		assertEquals(4.5, InventoryListModel.restoredStart(4, -0.5, 10, 2));
		assertEquals(2.5, InventoryListModel.restoredStart(4, 1.5, 10, 2));
		assertTrue(InventoryListModel.restoredStart(4, Math.nextUp(-1.0), 10, 2) < 5);
		assertTrue(InventoryListModel.restoredStart(4, Math.nextDown(1.0), 10, 1) > 3);
		assertEquals(4, InventoryListModel.restoredStart(4, -1, 10, 2));
		assertEquals(3, InventoryListModel.restoredStart(4, 2, 10, 2));
		assertEquals(8, InventoryListModel.restoredStart(9, 0.25, 10, 2));
		assertEquals(0, InventoryListModel.restoredStart(1, 0.5, 3, 5));
		assertEquals(0, InventoryListModel.restoredStart(4, 3, 0, 2));
		assertEquals(0, InventoryListModel.restoredStart(2, 1, 4, 0));
		@NotNull InventoryListModel model = numbered(FREE, 5, 10);
		model.setWindowStart(1.25);
		model.pointAt(5, true);
		model.setVisibleRows(2);
		assertSelection(model, "r5", 5, 4);
		model.setVisibleRows(5);
		model.restoreSlot(3.75);
		assertSelection(model, "r5", 5, 1.25);
	}

	@Test
	void directHitFreezesOnlyItsLaneAndResetKeepsTheOtherLaneFrozen() {
		@NotNull InventoryListModel model = open(FREE, 2, item("i", 2), fluid("f", 1), fluid("g", 0));
		model.setWindowStart(0.5);
		model.pointAt(1, true);
		model.applyBatch(List.of(item("i2", 99), fluid("f2", 99)));
		assertEquals(List.of("i2", "i", "f", "g", "f2"), keys(model));
		assertSelection(model, "f", 2, 1.5);
		model.pointAt(1, true);
		model.pointAt(2, false);
		model.applyProjection(List.of(item("i", 2)), Set.of("i", "f", "g", "f2"), Set.of(ITEM));
		assertSelection(model, "f", 1, 0.5);
		model.applyBatch(List.of(item("i3", 100), fluid("f3", 100)));
		assertEquals(List.of("i3", "i", "f", "g", "f2", "f3"), keys(model));
		assertSelection(model, "f", 2, 1.5);
	}

	@Test
	void crossingGroupsFreezesBothEvenWithoutAFreeHitButDoesNotFreezeAnUnseenGroup() {
		for (@NotNull InventoryInteractionMode mode : InventoryInteractionMode.values()) {
			@NotNull InventoryListModel model = open(mode, 1, item("i", 3), item("j", 2), fluid("f", 1));
			if (mode == FREE) model.pointAt(-1, false);
			model.scrollBy(0.25);
			model.applyBatch(List.of(item("k", 99), fluid("g", 99)));
			assertEquals(List.of("i", "j", "k", "g", "f"), keys(model));
			model.scrollBy(3.5);
			model.applyBatch(List.of(item("l", 100), fluid("h", 100)));
			assertEquals(List.of("i", "j", "k", "l", "g", "f", "h"), keys(model));
			if (mode == FREE) assertSelection(model, null, -1, 3.75);
			else assertSelection(model, "f", 5, 4.75);
		}
	}

	@Test
	void finalProjectionPrefersReintroducedKeyThenOldOrderSurvivorThenNewIndex() {
		for (@NotNull InventoryInteractionMode mode : InventoryInteractionMode.values()) {
			@NotNull InventoryListModel model = open(mode, 2, item("a", 2), fluid("f", 5));
			model.applyProjection(List.of(item("b", 8), item("a", 2)), Set.of("a", "b", "f"), Set.of(ITEM));
			assertEquals("a", model.selectedKey());
			assertEquals(1, model.selectedIndex());
			model.applyProjection(List.of(item("c", 9)), Set.of("b", "c", "f"), Set.of());
			assertEquals(List.of("c", "b", "f"), keys(model));
			assertSelection(model, "f", 2, 1);
			model.applyProjection(List.of(item("x", 2), item("y", 1)), Set.of("x", "y"), Set.of());
			assertSelection(model, "y", 1, 0);
			model.retainKeys(Set.of());
			assertSelection(model, null, -1, 0);
			model.applyProjection(List.of(item("y", 1), item("x", 2)), Set.of("x", "y"), Set.of());
			assertSelection(model, "x", 0, 0);
		}
	}

	@Test
	void fullMappingCentersContinuousPositionAndChoosesTheLowerRowAtTies() {
		@NotNull InventoryListModel model = numbered(FULL_MAPPING, 4, 8);
		model.selectMapped(Math.nextDown(0.5));
		assertSelection(model, "r0", 0, 0);
		model.selectMapped(0.5);
		assertSelection(model, "r1", 1, 0);
		model.selectMapped(3.25);
		assertSelection(model, "r3", 3, 1.75);
		assertEquals(1, model.snapshot().windowFirst());
		assertTrue(model.scrollBy(0.25));
		assertSelection(model, "r4", 4, 2);
		model.setVisibleRows(1);
		assertSelection(model, "r4", 4, 3.5);
		model.setVisibleRows(3);
		assertSelection(model, "r4", 4, 2.5);
		model.restoreSlot(0);
		assertFalse(model.setWindowStart(0));
		assertSelection(model, "r4", 4, 2.5);
		model.selectMapped(Double.MAX_VALUE);
		assertSelection(model, "r7", 7, 5);
		model.select(Integer.MIN_VALUE);
		assertSelection(model, "r0", 0, 0);
	}

	@Test
	void shortFullMappingMovesWithinThePageAndFollowsTheSameKeyAcrossInsertion() {
		@NotNull InventoryListModel model = open(FULL_MAPPING, 6, item("i", 3), fluid("f", 2), fluid("g", 1));
		model.selectMapped(1);
		assertTrue(model.scrollBy(0.25));
		assertSelection(model, "f", 1, 0);
		assertEquals(1.25, model.mappedPosition());
		model.applyBatch(List.of(item("j", 99)));
		assertSelection(model, "f", 2, 0);
		assertEquals(2.25, model.mappedPosition());
		model.setVisibleRows(1);
		assertSelection(model, "f", 2, 2.25);
		model.selectMapped(Math.nextDown(2.5));
		model.applyBatch(List.of(item("k", 100), item("l", 101)));
		assertEquals("f", model.selectedKey(), "moving to a larger index cannot round the key into its neighbor");
		assertTrue(model.mappedPosition() < 4.5);
	}

	@Test
	void singleRowWindowPreservesExactBoundariesInEitherDirection() {
		for (@NotNull InventoryInteractionMode mode : InventoryInteractionMode.values()) {
			@NotNull InventoryListModel model = numbered(mode, 1, 4);
			assertTrue(model.scrollBy(Math.nextDown(1.0)));
			assertEquals(0, model.windowFirst(), "a genuine near miss must not round up");
			model.scrollBy(-1);
			for (int i = 0; i < 10; i++) assertTrue(model.scrollBy(0.1));
			assertEquals(1, model.windowStart());
			model.glide(Integer.MAX_VALUE);
			for (int i = 0; i < 25; i++) assertTrue(model.scrollBy(-0.1));
			assertEquals(0.5, model.windowStart());
			assertEquals(mode == FREE ? 0 : 1, model.selectedIndex());
			assertTrue(model.scrollBy(-0.5));
			assertFalse(model.scrollBy(-0.1));
		}
	}

	@Test
	void extremeScrollClampsWithoutDebtAndFreshInputCanUseNewRowsAtTheEnd() {
		for (@NotNull InventoryInteractionMode mode : InventoryInteractionMode.values()) {
			@NotNull InventoryListModel model = numbered(mode, 1, 300);
			assertTrue(model.scrollBy(Double.MAX_VALUE));
			assertFalse(model.scrollBy(Double.MAX_VALUE));
			assertEquals(299, model.windowStart());
			model.applyBatch(List.of(item("new", 999)));
			assertEquals(299, model.windowStart());
			assertTrue(model.scrollBy(0.25));
			assertEquals(299.25, model.windowStart());
			assertTrue(model.scrollBy(-Double.MAX_VALUE));
			assertEquals(0, model.glide(Integer.MIN_VALUE));
			assertTrue(model.scrollBy(0.25));
			assertEquals(0.25, model.windowStart());
		}
	}

	@Test
	void emptyAndSingleRowsNeverScrollAndTheFirstBatchSelectsNormally() {
		for (@NotNull InventoryInteractionMode mode : InventoryInteractionMode.values()) {
			@NotNull InventoryListModel model = open(mode, 1);
			model.select(10);
			assertFalse(model.scrollBy(1));
			assertSelection(model, null, -1, 0);
			assertTrue(model.applyBatch(List.of(item("first", 5))));
			assertFalse(model.scrollBy(1));
			assertSelection(model, "first", 0, 0);
			assertNull(model.keyAt(-1));
			assertNull(model.keyAt(1));
		}
	}

	@Test
	void invalidInputAndBackHoverNeverContributeToLaterMovement() {
		for (@NotNull InventoryInteractionMode mode : InventoryInteractionMode.values()) {
			@NotNull InventoryListModel model = numbered(mode, 1, 5);
			model.setBackHoverFocused(true);
			assertEquals(0, model.wheel(1.75f));
			model.setBackHoverFocused(false);
			assertFalse(model.scrollBy(Double.NaN));
			assertFalse(model.scrollBy(Double.POSITIVE_INFINITY));
			assertFalse(model.scrollBy(0));
			model.selectMapped(Double.NaN);
			assertFalse(model.setWindowStart(Double.NEGATIVE_INFINITY));
			assertSelection(model, "r0", 0, 0);
			assertEquals(0, model.wheel(0.25f));
			assertEquals(0.25, model.windowStart());
		}
	}

	@Test
	void submenuReturnTranslatesOnlyThePanelWithoutChangingKeyOrFractionalPosition() {
		for (@NotNull InventoryInteractionMode mode : InventoryInteractionMode.values()) {
			@NotNull InventoryListModel model = numbered(mode, 1, 5);
			model.scrollBy(1.25);
			if (mode == FREE) model.pointAt(1, true);
			model.setStatus(Status.COMPLETE);
			@NotNull Snapshot before = model.snapshot();
			model.translate(37.5, -18.25);
			model.translate(Double.NaN, 1);
			model.translate(1, Double.POSITIVE_INFINITY);
			assertEquals(new Snapshot(true, before.entries(), 1, "r1", 1.25, before.direction(), Status.COMPLETE,
				37.5, -18.25), model.snapshot());
			model.applyBatch(List.of(item("new", 999)));
			assertEquals("new", keys(model).getLast());
			assertTrue(model.scrollBy(0.75));
			assertEquals(2, model.windowStart());
		}
	}

	@Test
	void verticalParentsKeepBackLeftAtEitherPole() {
		for (int bearing : List.of(0, 2, 358, 180, 178, 182, 270, 183)) {
			assertEquals(new Direction(LEFT, RIGHT), InventoryListModel.directionFor(bearing));
		}
		for (int bearing : List.of(90, 10, 177)) {
			assertEquals(new Direction(RIGHT, LEFT), InventoryListModel.directionFor(bearing));
		}
	}

	@Test
	void capacityMustRemainPositiveAndModeIsRequired() {
		assertThrows(IllegalArgumentException.class, () -> new InventoryListModel(0));
		assertThrows(IllegalArgumentException.class, () -> new InventoryListModel(-2, FREE));
		assertThrows(NullPointerException.class, () -> new InventoryListModel(2, null));
		@NotNull InventoryListModel model = numbered(FREE, 1, 2);
		assertThrows(IllegalArgumentException.class, () -> model.setVisibleRows(0));
		assertEquals(1, model.visibleRows());
	}
}
