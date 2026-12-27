package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import nx.pingwheel.common.client.spatial.InventoryListModel.Entry;
import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.client.spatial.SpatialController.Viewport;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.render.SpatialInventoryLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real confined motion and explicit frame times. Five 20-unit rows occupy [-50, 50). */
@NotNullByDefault
class InventoryEdgeScrollTest {
	private static final @NotNull Viewport SCREEN = new Viewport(201, 201, -0.5, -0.5);
	private static final double EPS = 1e-9;

	@NotNullByDefault
	private static final class Fixture {
		final @NotNull InventoryListModel list;
		final @NotNull InventoryGesture gesture;
		final @NotNull SpatialController controller;
		final @NotNull Viewport viewport;
		final double sensitivity;

		Fixture(int count) { this(5, count, 1, SCREEN, BigDecimal.ONE); }

		Fixture(int capacity, int count, double sensitivity, @NotNull Viewport viewport, @NotNull BigDecimal multiplier) {
			this.viewport = viewport;
			this.sensitivity = sensitivity;
			list = new InventoryListModel(capacity, InventoryInteractionMode.FREE);
			list.open(IntStream.range(0, count).mapToObj(i -> new Entry("k" + i, "Item", count - i, null)).toList(), 0, 0, 180);
			gesture = new InventoryGesture(list, 24, 50, true, multiplier, BigDecimal.ONE, BigDecimal.ZERO);
			gesture.begin(list.direction());
			controller = new SpatialController(SpatialMenu.of("root"), new SpatialController.Tuning(24, 50, 100, false, 250));
			controller.start(0);
			controller.enterExternal(SpatialMenu.of("list"), 0, 0, 0);
			controller.useExternalSurface();
			controller.constrainPointer(viewport, 0);
		}

		@NotNull SpatialInventoryLayout panel() {
			int count = Math.min(list.visibleRows(), list.size());
			return new SpatialInventoryLayout(list.windowStart(), count, 0, 0, 100, 40 + 20 * count, 20, 20, 20);
		}

		@NotNull Point pointer() { return Objects.requireNonNull(controller.snapshot().pointer()); }

		void move(double dx, double dy, long now) {
			@NotNull Point before = pointer();
			double rawX = gesture.horizontalDelta(dx, dy);
			double requestedX = Math.clamp(rawX * sensitivity, -Double.MAX_VALUE, Double.MAX_VALUE);
			controller.moveExternalPointerWithoutTrail(requestedX, 0, now);
			gesture.moveHorizontal(rawX, requestedX, before.x(), pointer().x(), -50, 50, viewport, sensitivity);
			double requestedY = Math.clamp(gesture.verticalDelta(dy) * sensitivity, -Double.MAX_VALUE, Double.MAX_VALUE);
			controller.moveExternalPointerWithoutTrail(0, requestedY, now);
			gesture.observeEdge(pointer(), panel(), viewport, now);
		}

		boolean tick(long now) {
			double first = list.windowStart();
			@Nullable String selected = list.selectedKey();
			@NotNull Point held = pointer();
			boolean moved = gesture.tickEdge(held, panel(), viewport, now);
			assertEquals(held, pointer());
			assertEquals(selected, list.selectedKey(), "the session owns direct hits");
			assertEquals(moved, list.windowStart() != first, "even a sub-row change needs a refresh");
			return moved;
		}

		void frames(long from, long through) {
			for (long now = from + 50; now <= through; now += 50) tick(now);
		}
	}

	@Test void theFirstMillisecondCountsAndAStallPaysOnlyOneCappedFrameWithoutStopping() {
		@NotNull Fixture f = new Fixture(100);
		f.move(0, Double.MAX_VALUE, 0);
		assertEquals(0, f.list.windowStart(), "input never spends frame time");
		assertTrue(f.tick(1));
		assertEquals(0.02, f.list.windowStart(), EPS);
		assertTrue(f.tick(501));
		assertEquals(1.02, f.list.windowStart(), EPS);
		assertTrue(f.tick(502));
		assertEquals(1.04, f.list.windowStart(), EPS);
		assertFalse(f.tick(502));
		assertFalse(f.tick(401));
		assertFalse(f.tick(502), "rewinding cannot make the same interval payable twice");
		assertTrue(f.tick(550));
		assertEquals(2, f.list.windowStart(), EPS);
	}

	@Test void aTickBeforeEntryOrAnOverflowingClockDifferenceBuysNoTravel() {
		@NotNull Fixture f = new Fixture(300);
		f.move(0, 100, 20);
		assertFalse(f.tick(19));
		f.move(1, 0, 28);
		assertFalse(f.tick(27), "a stale frame cannot precede the latest input");
		assertTrue(f.tick(30));
		assertEquals(0.6, f.list.windowStart(), EPS);
		f.gesture.cancelEdge();
		assertFalse(f.tick(Long.MIN_VALUE));
		assertFalse(f.tick(Long.MAX_VALUE));
		assertFalse(f.tick(Long.MIN_VALUE + 49));
	}

	@ParameterizedTest @ValueSource(ints = {-1, 1})
	void bothBoundariesAreIdleButTheSmallestOvershootStartsAtThreeRowsPerSecond(int sign) {
		@NotNull Fixture f = new Fixture(90);
		f.list.scrollBy(40);
		f.move(0, sign * 50, 0);
		f.frames(0, 100);
		assertEquals(40, f.list.windowStart());
		f.move(0, sign * Math.ulp(50.0), 100);
		assertEquals(sign * Math.nextUp(50.0), f.pointer().y());
		assertTrue(f.tick(101));
		assertEquals(40 + sign * 0.003, f.list.windowStart(), EPS);
	}

	@ParameterizedTest
	@CsvSource({"51, 3", "62.5, 3", "70, 6.6", "81.25, 12", "95, 18.6", "100, 21"})
	void theFirstQuarterIsFlatAndTheRestRisesLinearlyToTheScreenEdge(double y, double expected) {
		@NotNull Fixture f = new Fixture(105);
		f.move(0, y, 0);
		f.frames(0, 1000);
		assertEquals(expected, f.list.windowStart(), EPS);
	}

	@ParameterizedTest
	@CsvSource({"70, 21", "-70, -3", "62.5, 12", "-100, -12", "-130, -21"})
	void theSamePanelHasEightyReachableUnitsAboveAndTwentyBelow(double y, double expected) {
		@NotNull Fixture f = new Fixture(5, 105, 1, new Viewport(201, 201, -0.5, 29.5), BigDecimal.ONE);
		f.list.scrollBy(45);
		f.move(0, y, 0);
		f.frames(0, 1000);
		assertEquals(expected, f.list.windowStart() - 45, EPS);
	}

	@ParameterizedTest
	@CsvSource({"10, 51, 0.15", "10, 100, 1", "100, 100, 1", "101, 100, 1.01", "300, 100, 3", "390, 90, 2.9"})
	void fullDepthUsesAtLeastTwentyRowsPerSecondEvenOnShortLists(int total, double y, double expected) {
		@NotNull Fixture f = new Fixture(total);
		f.move(0, y, 0);
		assertTrue(f.tick(50));
		assertEquals(expected, f.list.windowStart(), EPS);
	}

	@Test void aPurePanReevaluatesTheReachableDistanceWithoutRescalingEarnedRows() {
		@NotNull Fixture f = new Fixture(105);
		f.move(0, 81.25, 0);
		assertTrue(f.tick(40));
		assertEquals(0.48, f.list.windowStart(), EPS);
		@NotNull Viewport panned = new Viewport(201, 201, -0.5, 18.25);
		assertFalse(f.controller.constrainPointer(panned, 45));
		f.gesture.observeEdge(f.pointer(), f.panel(), panned, 45);
		assertTrue(f.gesture.tickEdge(f.pointer(), f.panel(), panned, 50));
		assertEquals(0.69, f.list.windowStart(), EPS, "all ten milliseconds use the new full depth");
	}

	@Test void theNextFrameUsesTheCombinedDiscoveredItemAndFluidCount() {
		@NotNull Fixture f = new Fixture(100);
		f.move(0, 100, 0);
		assertTrue(f.tick(10));
		assertEquals(0.2, f.list.windowStart(), EPS);
		f.list.applyBatch(IntStream.range(100, 150).mapToObj(i -> new Entry("k" + i, "Item", 99, null)).toList());
		assertTrue(f.tick(20));
		assertEquals(0.5, f.list.windowStart(), EPS);
		f.list.applyBatch(IntStream.range(0, 150).mapToObj(i -> new Entry(InventoryResourceKind.FLUID, "f" + i,
			"Fluid", 1000, null)).toList());
		assertTrue(f.tick(30));
		assertEquals(1.1, f.list.windowStart(), EPS);
	}

	@ParameterizedTest @ValueSource(ints = {20, 30, 60, 144, 1000})
	void decimalMultiplierScalesBothEndsAndTheRampOnceAtEveryFrameRate(int hz) {
		@NotNull Fixture ramp = new Fixture(5, 105, 1, SCREEN, new BigDecimal("1.375"));
		@NotNull Fixture slow = new Fixture(5, 300, 1, SCREEN, new BigDecimal("0.05"));
		@NotNull Fixture fast = new Fixture(5, 300, 1, SCREEN, BigDecimal.valueOf(20));
		ramp.move(0, 81.25, 0);
		slow.move(0, 100, 0);
		fast.move(0, 51, 0);
		for (int frame = 1; frame <= 2 * hz; frame++) {
			long now = Math.round(frame * 1000.0 / hz);
			ramp.tick(now);
			slow.tick(now);
			fast.tick(now);
		}
		assertEquals(33, ramp.list.windowStart(), EPS);
		assertEquals(6, slow.list.windowStart(), EPS);
		assertEquals(120, fast.list.windowStart(), EPS);
	}

	@Test void anOffGridRateJustBelowAWholeStepDoesNotRoundUp() {
		@NotNull Fixture f = new Fixture(5, 300, 1, SCREEN, new BigDecimal("0.3333333333333"));
		f.move(0, 100, 0);
		f.frames(0, 1000);
		assertEquals(19.999999999998, f.list.windowStart(), 1e-13);
		assertEquals(19, f.list.windowFirst());
		assertTrue(f.tick(1001));
		assertEquals(20, f.list.windowFirst());
	}

	@Test void aLargeListAdvancesFractionalMultiRowDistancesAndDropsEndpointDebt() {
		@NotNull Fixture f = new Fixture(5, 3003, 1, SCREEN, BigDecimal.valueOf(20));
		f.move(0, Double.MAX_VALUE, 0);
		assertTrue(f.tick(50));
		assertEquals(600.6, f.list.windowStart(), EPS);
		f.frames(50, 250);
		assertEquals(2998, f.list.windowStart());
		assertFalse(f.tick(300));
		f.move(0, -Double.MAX_VALUE, 300);
		assertTrue(f.tick(350));
		assertEquals(2397.4, f.list.windowStart(), EPS);
		f.frames(350, 550);
		assertEquals(0, f.list.windowStart());
		assertFalse(f.tick(600));
	}

	@ParameterizedTest @ValueSource(doubles = {0.05, 1, 1.37, 20})
	void sensitivityAndCallbackSplittingOnlyAffectHowThePointerGetsThere(double sensitivity) {
		for (int parts : List.of(1, 200)) {
			@NotNull Fixture f = new Fixture(5, 300, sensitivity, new Viewport(201, 1001, -0.5, -0.5), BigDecimal.ONE);
			f.controller.alignExternalPointer(0, 499, 0);
			for (int i = 0; i < parts; i++) f.move(0, 2 / sensitivity / parts, 0);
			assertEquals(500, f.pointer().y());
			assertTrue(f.tick(50));
			assertEquals(3, f.list.windowStart(), EPS);
		}
	}

	@Test void mixedHorizontalInwardAndWheelSamplesOutsideDoNotRestartTheFrameClock() {
		@NotNull Fixture f = new Fixture(105);
		f.move(40, 80, 0); // Outside the vertical cone.
		f.move(20, 0, 10);
		f.move(0, 15, 20);
		f.move(0, -13.75, 30);
		assertEquals(new Point(60, 81.25), f.pointer());
		assertTrue(f.gesture.wheelRows(0.375, 40));
		assertEquals(0.375, f.list.windowStart());
		assertTrue(f.tick(50));
		assertEquals(0.975, f.list.windowStart(), EPS, "the clock starts with the first crossing, not the last sample");
		f.move(15, 0, 60);
		assertTrue(f.gesture.sideIntent());
		assertTrue(f.gesture.wheelRows(0.25, 70));
		assertTrue(f.tick(75));
		assertEquals(1.525, f.list.windowStart(), EPS);
	}

	@Test void backRejectsManualWheelButTheSameExteriorYStillScrolls() {
		@NotNull Fixture f = new Fixture(100);
		f.move(0, 100, 0);
		f.move(-75, 0, 10);
		assertTrue(f.gesture.isBackSideFocused());
		f.list.setBackHoverFocused(true);
		assertFalse(f.gesture.wheelRows(1, 20));
		assertTrue(f.tick(50));
		assertEquals(1, f.list.windowStart());
	}

	@Test void reentryAndDirectionChangesStartANewIntervalWithoutSpendingTimeOnInput() {
		@NotNull Fixture f = new Fixture(100);
		f.list.scrollBy(40);
		f.move(0, 100, 0);
		f.move(0, -200, 40);
		assertEquals(40, f.list.windowStart());
		assertTrue(f.tick(50));
		assertEquals(39.8, f.list.windowStart(), EPS);
		f.move(0, 50, 60);
		assertFalse(f.tick(100));
		f.move(0, -50, 120);
		assertTrue(f.tick(130));
		assertEquals(39.6, f.list.windowStart(), EPS);
	}

	@Test void cancellationRebaseAndMissingProjectionDiscardTimeButNeitherPositionNorFutureMotion() {
		@NotNull Fixture f = new Fixture(100);
		f.controller.alignExternalPointer(0, 100, 0);
		assertFalse(f.tick(10), "a frame can observe the initial crossing by itself");
		assertTrue(f.tick(20));
		f.gesture.cancelEdge();
		assertFalse(f.tick(50));
		assertTrue(f.tick(60));
		f.gesture.rebase();
		assertFalse(f.tick(70));
		assertTrue(f.tick(80));
		assertFalse(f.gesture.tickEdge(f.pointer(), f.panel(), null, 90));
		assertFalse(f.tick(100));
		assertTrue(f.tick(110));
		assertEquals(0.8, f.list.windowStart(), EPS);
	}

	@Test void oneVisibleRowResumesAfterAnAppendWithoutBankingTimeAtTheEndpoint() {
		@NotNull Fixture f = new Fixture(1, 2, 1, SCREEN, BigDecimal.ONE);
		f.move(0, 100, 0);
		assertTrue(f.tick(50));
		assertEquals(1, f.list.windowStart());
		assertFalse(f.tick(550));
		f.list.applyBatch(List.of(new Entry("k2", "More", 999, null)));
		assertTrue(f.tick(560));
		assertEquals(1.2, f.list.windowStart(), EPS);
		assertTrue(f.tick(600));
		assertEquals(2, f.list.windowStart());
		f.move(0, -200, 600);
		assertTrue(f.tick(625));
		assertEquals(1.5, f.list.windowStart(), EPS);
	}

	@Test void aFractionOfAPixelOfRoomIsEnoughButAnUncrossableEdgeDoesNotScroll() {
		@NotNull Fixture clipped = new Fixture(5, 300, 1, new Viewport(201, 201, -0.5, 49), BigDecimal.ONE);
		clipped.move(0, Double.MAX_VALUE, 0);
		assertEquals(50.5, clipped.pointer().y());
		assertTrue(clipped.tick(50));
		assertEquals(3, clipped.list.windowStart());
		@NotNull Fixture flush = new Fixture(5, 300, 1, new Viewport(201, 201, -0.5, 49.5), BigDecimal.ONE);
		flush.move(0, Double.MAX_VALUE, 0);
		assertEquals(50, flush.pointer().y());
		assertFalse(flush.tick(50));
		assertTrue(flush.gesture.wheelRows(0.125, 50));
	}

	@Test void anEmptyShortOrFullMappingListCannotBeEdgeScrolled() {
		for (int count : List.of(0, 1, 5)) {
			@NotNull Fixture f = new Fixture(count);
			f.move(0, 100, 0);
			assertFalse(f.tick(50));
		}
		@NotNull Fixture f = new Fixture(100);
		@NotNull InventoryListModel full = new InventoryListModel(5, InventoryInteractionMode.FULL_MAPPING);
		full.open(f.list.snapshot().entries(), 0, 0, 180);
		@NotNull InventoryGesture gesture = new InventoryGesture(full, 24, 50, true);
		gesture.begin(full.direction());
		@NotNull Point pointer = new Point(0, 100);
		gesture.observeEdge(pointer, f.panel(), SCREEN, 0);
		assertFalse(gesture.tickEdge(pointer, f.panel(), SCREEN, 50));
		assertEquals(0, full.mappedPosition());
	}

	@Test void crossingResourceGroupsFreezesBothOrdersWithoutInventingAHoveredKey() {
		@NotNull Fixture f = new Fixture(1, 2, 1, SCREEN, BigDecimal.valueOf(20));
		f.list.applyBatch(IntStream.range(0, 9).mapToObj(i -> new Entry(InventoryResourceKind.FLUID, "f" + i,
			"Fluid", 1, null)).toList());
		f.list.pointAt(-1, false);
		f.move(0, 100, 0);
		assertTrue(f.tick(10));
		assertEquals(4, f.list.windowStart());
		assertNull(f.list.selectedKey());
		f.list.applyBatch(List.of(new Entry("more", "More", 99, null),
			new Entry(InventoryResourceKind.FLUID, "moreFluid", "More Fluid", 99, null)));
		assertEquals(List.of("k0", "k1", "more", "f0", "f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "moreFluid"),
			f.list.snapshot().entries().stream().map(Entry::key).toList());
	}
}
