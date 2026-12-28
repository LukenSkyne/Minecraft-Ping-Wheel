package nx.pingwheel.common.render;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import nx.pingwheel.common.client.spatial.InventoryListModel;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.render.SpatialInventoryView.Mapping;
import nx.pingwheel.common.render.SpatialInventoryView.Row;
import nx.pingwheel.common.render.SpatialInventoryView.Status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Arithmetic fixtures are supplied independently of the renderer's font/tuning. */
@NotNullByDefault
class SpatialInventoryLayoutTest {
	private static final @NotNull ToIntFunction<@NotNull FormattedText> ZERO_WIDTH = (@NotNull FormattedText text) -> 0;

	private static @NotNull @Unmodifiable List<@NotNull Row> rows(int count) {
		return IntStream.range(0, count).mapToObj(i -> new Row("r" + i, "row" + i, (long) i, null, Status.READY)).toList();
	}

	@Test
	void hitTestingUsesOnlyTheHalfOpenDataStripAndSaturatesInsideThePublishedWindow() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(30), 9, 7, 5, true, Status.READY, 0, 0)
			.withInteraction(InventoryInteractionMode.FREE);
		@NotNull SpatialInventoryLayout layout = SpatialInventoryLayout.of(view, 0, 0, 140, 26, 22, 15);
		// Independent fixture: a 151-unit panel centered on zero, with asymmetric chrome.
		assertEquals(-49.5, layout.rowsTop());
		assertEquals(60.5, layout.rowsBottom());
		assertFalse(layout.containsRowY(Math.nextDown(-49.5)));
		assertTrue(layout.containsRowY(-49.5));
		assertTrue(layout.containsRowY(Math.nextDown(60.5)));
		assertFalse(layout.containsRowY(60.5));
		assertEquals(7, layout.rowAt(-Double.MAX_VALUE));
		assertEquals(11, layout.rowAt(Double.MAX_VALUE));
		assertEquals(8, layout.rowAt(Math.nextDown(-5.5)), "subtracting T can lose this subpixel difference");
		assertEquals(9, layout.rowAt(-5.5), "the seam belongs to the following row");
		assertEquals(9, layout.rowAt(0));
		for (int i = 7; i <= 11; i++) assertEquals(i, layout.rowAt(layout.rowCenterY(i)));
		assertEquals(-1, layout.rowAt(Double.NaN));
		assertEquals(-1, layout.rowAt(Double.POSITIVE_INFINITY));
		@NotNull SpatialInventoryLayout empty = SpatialInventoryLayout.of(new SpatialInventoryView("list", true, List.of(), -1, 0, 5,
			true, Status.UPDATING, 0, 0), 0, 0, 140, 26, 22, 15);
		assertEquals(empty.rowsTop(), empty.rowsBottom());
		assertFalse(empty.containsRowY(empty.rowsTop()));
		assertEquals(-1, empty.rowAt(0));
		assertEquals(-1, empty.hitRow(0, empty.rowsTop()));
		assertEquals(0, empty.endExclusive());
		assertEquals(0.0, empty.visibleFraction(0));
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void linearWindowMovesOnlyTheRowsAndClipsDirectHitsToTheirVisibleRectangles(boolean free) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(8), -1, 0.25, 3,
			true, Status.READY, 20, -10).withInteraction(InventoryInteractionMode.FREE)
			.withMapping(new Mapping(6.5, 0, 0, false, null));
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(3, 120, 12, 20, 8);
		@NotNull SpatialInventoryLayout panel = free ? metrics.layout(view, 100, 100)
			: new SpatialInventoryLayout(0.25, 3, 120, 90, 120, 80, 12, 20, 8);
		@NotNull SpatialInventoryLayout whole = free ? metrics.layout(view.withWindow(0, 3), 100, 100)
			: new SpatialInventoryLayout(0, 3, 120, 90, 120, 80, 12, 20, 8);
		assertEquals(whole.centerX(), panel.centerX());
		assertEquals(whole.centerY(), panel.centerY());
		assertEquals(whole.height(), panel.height());
		assertEquals(3, whole.endExclusive());
		assertEquals(0.0, whole.visibleFraction(3));
		assertEquals(0.25, panel.windowStart());
		assertEquals(3, panel.count());
		assertEquals(0, panel.first());
		assertEquals(4, panel.endExclusive());
		for (int i = 0; i < 4; i++) assertEquals(1, panel.rowScale(i));
		assertEquals(0.0, panel.visibleFraction(-1));
		assertEquals(0.75, panel.visibleFraction(0));
		assertEquals(1.0, panel.visibleFraction(1));
		assertEquals(1.0, panel.visibleFraction(2));
		assertEquals(0.25, panel.visibleFraction(3));
		assertEquals(0.0, panel.visibleFraction(4));
		// The first row starts five pixels above the vertical strip [62, 122).
		assertEquals(57, panel.rowTop(0));
		assertEquals(67, panel.rowCenterY(0));
		assertEquals(127, panel.rowCenterY(3), "the logical center can lie in the footer");
		assertTrue(Double.isNaN(panel.rowCenterY(4)));
		assertEquals(0, panel.hitRow(60, 62));
		assertEquals(0, panel.hitRow(120, Math.nextDown(77.0)));
		assertEquals(1, panel.hitRow(120, 77));
		assertEquals(2, panel.hitRow(120, Math.nextDown(117.0)));
		assertEquals(3, panel.hitRow(120, 117));
		assertEquals(free ? -1 : 3, panel.hitRow(180, 117),
			"a partial row has the same horizontal boundary as a full one");
		assertEquals(3, panel.hitRow(120, Math.nextDown(122.0)));
		assertEquals(-1, panel.hitRow(120, 122));
		assertEquals(-1, panel.hitRow(120, Math.nextDown(62.0)));
		assertEquals(-1, panel.hitRow(Math.nextDown(60.0), 70));
		assertEquals(-1, panel.hitRow(Math.nextUp(180.0), 70));
		assertEquals(-1, panel.hitRow(Double.NaN, 70));
		assertEquals(-1, panel.hitRow(120, Double.NaN));
		assertEquals(0, panel.rowAt(57));
		assertEquals(3, panel.rowAt(127));
	}

	@ParameterizedTest
	@ValueSource(ints = {3, 8})
	void freeGutterRejectsHitsWhetherAllRowsFitOrTheScrollbarIsNeeded(int total) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(total), 1, 0, 3,
			false, Status.READY, 37.25, 0).withInteraction(InventoryInteractionMode.FREE);
		@NotNull SpatialInventoryLayout panel = SpatialInventoryLayout.of(view, 100, 100, 100, 10, 20, 10);
		// The outer panel spans [87.25, 187.25]. The gutter stays on the right even with Back on that side.
		double seam = 187.25 - SpatialInventoryLayout.SCROLL_GUTTER;
		assertEquals(187.25, panel.centerX() + panel.width() / 2, "the side gesture threshold must not move");
		assertEquals(seam, panel.rowRight());
		assertTrue(panel.gutterWidth() > 0);
		assertEquals(1, panel.hitRow(87.25, 100));
		assertTrue(panel.containsRowX(Math.nextDown(seam)));
		assertEquals(1, panel.hitRow(Math.nextDown(seam), 100));
		assertFalse(panel.containsRowX(seam));
		assertEquals(-1, panel.hitRow(seam, 100));
		assertEquals(-1, panel.hitRow(Math.nextUp(seam), 100));
		assertEquals(-1, panel.hitRow(187.25, 100));
	}

	@Test
	void exteriorButtonsFollowTheVisibleGlobalRowWithoutClaimingTheGutterOrRequiringDirectSelection() {
		SpatialController.@NotNull DwellWindow dwell = new SpatialController.DwellWindow("pingforit.spatial.intent", 200, 300);
		@NotNull SpatialInventoryView original = new SpatialInventoryView("list", true, rows(20), -1, 0, 8,
			false, Status.READY, 30, -10);
		@NotNull SpatialInventoryView view = original.withButtons(7, true, dwell).withInteraction(InventoryInteractionMode.FREE)
			.withMapping(new Mapping(0, 0, 0, false, null)).withWindow(7.75, 3).withSelectedRowCenterY(80)
			.withNavigation(null, true, false).withBackAffordance(false).withStatusMessage(null).withResourceGroups(List.of());
		assertNull(original.buttons());
		assertEquals(new SpatialInventoryView.Buttons(7, true, dwell), view.buttons());
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(3, 120, 12, 20, 8);
		@NotNull SpatialInventoryLayout layout = metrics.layout(view, 100, 100);
		// The panel spans x=[70,190]. The row strip is [62,122), with a five-pixel first fragment.
		SpatialInventoryLayout.@NotNull Button back = layout.backButton(metrics.buttons());
		assertTrue(back.right() <= 70);
		assertEquals(90, back.centerY());
		for (int index : List.of(7, 8, 10)) {
			SpatialInventoryLayout.@NotNull Button intent = layout.intentButton(metrics.buttons(), index);
			assertTrue(intent.left() >= 190);
			assertEquals(index, layout.hitRow(130, intent.centerY()), "even a clipped row's button lines up with a visible hit");
			assertEquals(-1, layout.hitRow(intent.centerX(), intent.centerY()));
			assertFalse(intent.contains(layout.rowRight(), intent.centerY()), "the scrollbar is not the button");
			assertTrue(intent.contains(intent.left(), intent.top()));
			assertFalse(intent.contains(intent.right(), intent.centerY()));
			assertFalse(intent.contains(intent.centerX(), intent.bottom()));
		}
		assertFalse(layout.intentButton(metrics.buttons(), 6).contains(200, 62), "a clipped-away row has no button");
	}

	@Test
	void localizedButtonsStayReachableBesideAWidePanelAndDoNotResizeWhenTheCandidateDisappears() {
		@NotNull SpatialInventoryView list = content("long").withInteraction(InventoryInteractionMode.FREE).withButtons(0, false, null);
		@NotNull ToIntFunction<@NotNull FormattedText> widths = (@NotNull FormattedText text) -> {
			if (Component.translatable("pingforit.spatial.inventory.back").equals(text)) return 27;
			if (Component.translatable("pingforit.spatial.intent").equals(text)) return 55;
			return "long".equals(text.getString()) ? 800 : 10;
		};
		for (double scale : List.of(1.0, 1.25, 4.0)) {
			SpatialInventoryLayout.@NotNull Metrics metrics = SpatialInventoryLayout.measureForInput(list, 320, 240, 9, scale, 0.95, 0.8, widths);
			assertEquals(metrics, SpatialInventoryLayout.measure(list.withButtons(-1, false, null), 320, 240, 9, scale, 0.95, 0.8, widths));
			@NotNull SpatialInventoryLayout layout = metrics.layout(list, 160, 120);
			SpatialInventoryLayout.@NotNull Button back = layout.backButton(metrics.buttons());
			SpatialInventoryLayout.@NotNull Button intent = layout.intentButton(metrics.buttons(), 0);
			assertTrue(back.left() >= 0 && intent.right() <= 320, "confinement must not strand an exterior control");
			assertTrue(intent.width() > back.width(), "each frame must fit its own translated label");
			if (scale < 2) assertTrue(intent.width() >= 55 * scale && back.width() >= 27 * scale);
			assertTrue(intent.width() >= 55 * metrics.buttons().textScale(), "even the largest label fits its measured frame");
		}
	}

	@Test
	void fullMappingAndStandaloneGeometryKeepTheOuterRightEdgeSelectable() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(8), 1, 0, 3,
			true, Status.READY, 0, 0).withInteraction(InventoryInteractionMode.FULL_MAPPING);
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(3, 100, 10, 20, 10);
		@NotNull SpatialInventoryLayout full = metrics.layout(view, 100, 100);
		@NotNull SpatialInventoryLayout standalone = new SpatialInventoryLayout(0, 3, 100, 100, 100, 80, 10, 20, 10);
		assertEquals(1, standalone.hitRow(150, 100));
		assertEquals(-1, standalone.hitRow(Math.nextUp(150.0), 100));
		assertTrue(full.rowScale(0) < standalone.rowScale(0), "only a mapped view projects the curved strip");
		assertEquals(0.0, full.gutterWidth());
		assertEquals(150, full.rowRight());
		assertTrue(full.containsRowX(150));
		assertEquals(1, full.hitRow(150, 100));
		assertEquals(-1, full.hitRow(Math.nextUp(150.0), 100));
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void oneLinearSlotHasTwoHalfRowsAndItsSeamUsesTheExactInputWindow(boolean free) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(6), 5, 4.5, 1,
			true, Status.READY, 0, 0).withInteraction(InventoryInteractionMode.FREE);
		@NotNull SpatialInventoryLayout panel = free ? SpatialInventoryLayout.of(view, 0, 0, 100, 10, 20, 10)
			: new SpatialInventoryLayout(4.5, 1, 0, 0, 100, 40, 10, 20, 10, 0);
		assertEquals(1, panel.count());
		assertEquals(4, panel.first());
		assertEquals(6, panel.endExclusive());
		assertEquals(0.5, panel.visibleFraction(4));
		assertEquals(0.5, panel.visibleFraction(5));
		assertEquals(-10, panel.rowCenterY(4));
		assertEquals(10, panel.rowCenterY(5));
		assertEquals(4, panel.hitRow(0, Math.nextDown(0.0)));
		assertEquals(5, panel.hitRow(0, 0));
		assertEquals(4, panel.hitRow(0, 0, new BigDecimal("4.49999999999999999999")));
		assertEquals(5, panel.hitRow(0, 0, new BigDecimal("4.50000000000000000001")));
		assertEquals(-1, panel.hitRow(0, 10));
		assertEquals(5, panel.rowAt(10));
	}

	@ParameterizedTest
	@EnumSource(InventoryInteractionMode.class)
	void shrinkingAnUnselectedWindowRetainsItsFractionAndIgnoresAStaleAnchor(@NotNull InventoryInteractionMode mode) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(30), -1, 9.75, 7,
			true, Status.READY, 17, -10).withInteraction(mode).withSelectedRowCenterY(42)
			.withBackAffordance(true).withNavigation(null, false, false).withResourceGroups(List.of()).withStatusMessage(null);
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(3, 140, 26, 22, 15);
		@NotNull SpatialInventoryView resized = metrics.window(view);
		assertEquals(9, resized.windowFirst());
		assertEquals(9.75, resized.windowStart());
		assertEquals(-1, resized.selectedIndex());
		assertFalse(resized.selectedRowCommittable());
		@NotNull SpatialInventoryLayout panel = metrics.layout(resized, 160, 120);
		assertEquals(177, panel.centerX());
		assertEquals(110, panel.centerY());
		assertEquals(9.75, panel.windowStart());
		assertEquals(3, panel.count());
	}

	@Test
	void detachedFullMappingShrinkKeepsTheLogicalFractionIndependentOfTheDisplaySample() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(30), 13, 10.25, 7,
			true, Status.READY, 0, 0).withInteraction(InventoryInteractionMode.FULL_MAPPING);
		SpatialInventoryLayout.@NotNull Metrics smaller = new SpatialInventoryLayout.Metrics(4, 100, 10, 20, 10);
		@NotNull SpatialInventoryLayout panel = smaller.layout(view, 100, 100);
		assertEquals(11.75, panel.windowStart());
		assertEquals(100, panel.rowCenterY(13), "a detached view without motion rests on the selected key");
		@NotNull SpatialInventoryLayout moving = smaller.layout(view.withMapping(new Mapping(13.25, 0, 0, false, null)), 100, 100);
		assertEquals(panel.windowStart(), moving.windowStart());
		assertEquals(panel.centerY(), moving.centerY());
		assertTrue(moving.rowCenterY(13) < moving.centerY() && moving.centerY() < moving.rowCenterY(14));
	}

	@Test
	void motionAndIntentSurviveViewProjectionsWithoutDisplacingAnExplicitMenuAnchor() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(30), 13, 10, 7,
			true, Status.READY, 17, -10);
		assertEquals(new Mapping(13, 0, 0, false, null), view.mapping());
		SpatialController.@NotNull DwellWindow dwell = new SpatialController.DwellWindow("intent", 100, 200);
		@NotNull SpatialInventoryView retained = view.withMapping(new Mapping(12.625, -1.2, 1.3, true, dwell))
			.withInteraction(InventoryInteractionMode.FULL_MAPPING).withWindow(11, 5).withSelectedRowCenterY(27)
			.withBackAffordance(false).withNavigation("r13", false, false).withResourceGroups(List.of()).withStatusMessage(null);
		assertEquals(new Mapping(12.625, -1, 1, true, dwell), retained.mapping());
		@NotNull SpatialInventoryLayout panel = SpatialInventoryLayout.of(retained, 160, 120, 140, 26, 22, 15);
		assertEquals(147, panel.rowCenterY(13), 1e-9);
		assertEquals(177, panel.centerX());
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 2, 3, 30})
	void fullMappingKeepsTheWholeStripAtBothEndsWithoutWrappingOrStretchingRows(int total) {
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(9, 120, 20, 18, 20);
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(total), 0, 0, 9,
			true, Status.READY, 20, -10);
		@NotNull SpatialInventoryLayout start = metrics.layout(view, 100, 100);
		@NotNull SpatialInventoryLayout end = metrics.layout(new SpatialInventoryView("list", true, view.rows(), total - 1,
			Math.max(0, total - 9), 9, true, Status.READY, 20, -10), 100, 100);
		assertEquals(202, start.height(), "nine slots fit between the two 20-pixel bands, even for one result");
		assertEquals(start.height(), end.height());
		assertEquals(9, start.rowsTop());
		assertEquals(171, start.rowsBottom());
		assertEquals(90, start.centerY());
		assertEquals(start.centerY(), end.centerY());
		assertEquals(start.centerY(), start.rowCenterY(0));
		assertEquals(end.centerY(), end.rowCenterY(total - 1));
		assertEquals(Math.min(total, 9), start.count());
		assertEquals(start.count(), end.count());
		assertEquals(0, start.first());
		assertEquals(total, end.endExclusive());
		assertEquals(-1, start.hitRow(120, 10), "the vacant upper strip is not another copy of the tail");
		assertEquals(-1, end.hitRow(120, 170));
		if (total > 1) {
			assertTrue(start.rowCenterY(1) > 90);
			assertEquals(90 - end.rowCenterY(total - 2), start.rowCenterY(1) - 90, 1e-9);
			@NotNull SpatialInventoryLayout longer = metrics.layout(new SpatialInventoryView("long", true, rows(60),
				0, 0, 9, true, Status.READY, 20, -10), 100, 100);
			assertEquals(longer.rowScale(1), start.rowScale(1), "more results do not resize the existing neighbor");
			assertEquals(longer.rowCenterY(1), start.rowCenterY(1));
		}
		@NotNull SpatialInventoryLayout rebound = metrics.layout(view.withMapping(new Mapping(-0.08, 0, 0, false, null)), 100, 100);
		assertEquals(start.centerY(), rebound.centerY());
		assertTrue(rebound.rowCenterY(0) > start.centerY(), "a small overshoot past the first row survives");
		assertEquals(0, rebound.first());
	}

	@ParameterizedTest
	@CsvSource({"2, 0.9875", "3, 0.9875", "4, 0.95", "5, 0.95", "6, 0.8875", "7, 0.8875",
		"8, 0.8", "9, 0.8", "10, 0.7", "11, 0.7", "12, 0.7", "13, 0.7"})
	void fullMappingGrowsQuicklyFromBothEdgesThenMoreSlowlyNearTheCenter(int capacity, double edgeScale) {
		int radius = capacity / 2;
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(30), 10, 10 - radius, capacity,
			true, Status.READY, 0, 0);
		@NotNull SpatialInventoryLayout panel = SpatialInventoryLayout.of(view, 0, 0, 140, 26, 22, 26);
		assertEquals(10 - radius, panel.first());
		assertEquals(10 + radius + 1, panel.endExclusive());
		assertEquals(1, panel.rowScale(10));
		assertEquals(1, panel.visibleFraction(10));
		assertEquals(edgeScale, panel.rowScale(10 + radius), 1e-9);
		double previousLoss = 0, previousPitch = Double.POSITIVE_INFINITY;
		for (int distance = 1; distance <= radius; distance++) {
			int upper = 10 - distance, lower = 10 + distance;
			assertEquals(-panel.rowCenterY(upper), panel.rowCenterY(lower), 1e-9);
			assertEquals(panel.rowScale(upper), panel.rowScale(lower), 1e-9);
			assertEquals(panel.visibleFraction(upper), panel.visibleFraction(lower), 1e-9);
			assertTrue(panel.visibleFraction(lower) < panel.visibleFraction(lower - 1));
			double loss = panel.rowScale(lower - 1) - panel.rowScale(lower);
			assertEquals((2 * distance - 1) * (1 - panel.rowScale(11)), loss, 1e-9,
				"successive losses follow the odd numbers on one quadratic curve, including the inner fallback rows");
			double pitch = panel.rowCenterY(lower) - panel.rowCenterY(lower - 1);
			assertTrue(loss > previousLoss, "the same step inward gains more scale near the edge");
			assertTrue(pitch > 0 && pitch < previousPitch, "outer rows pack more closely");
			previousLoss = loss;
			previousPitch = pitch;
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12})
	void fullMappingUsesTheRestingCapacityNotTheResultCountOrFractionalWindow(int capacity) {
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(capacity, 140, 26, 22, 26);
		@NotNull SpatialInventoryView shortList = new SpatialInventoryView("short", true, rows(2), 0, 0, capacity,
			true, Status.READY, 0, 0).withMapping(new Mapping(0.25, 0, 0, false, null));
		@NotNull SpatialInventoryView longList = new SpatialInventoryView("long", true, rows(30), 10, 10.25 - (capacity - 1) / 2.0,
			capacity, true, Status.READY, 0, 0).withMapping(new Mapping(10.25, 0, 0, false, null));
		@NotNull SpatialInventoryLayout sparse = metrics.layout(shortList, 0, 0);
		@NotNull SpatialInventoryLayout full = metrics.layout(longList, 0, 0);
		assertTrue(sparse.visibleFraction(1) > 0 && full.visibleFraction(11) > 0);
		assertEquals(full.rowScale(11), sparse.rowScale(1), 1e-9);
		assertEquals(full.rowCenterY(11), sparse.rowCenterY(1), 1e-9);
		// Use the widest ordinary strip as the reference for every smaller capacity, even a single slot.
		int referenceCapacity = Math.max(9, capacity);
		@NotNull SpatialInventoryView reference = longList.withWindow(10 - referenceCapacity / 2, referenceCapacity);
		@NotNull SpatialInventoryLayout rest = SpatialInventoryLayout.of(reference.withMapping(new Mapping(10, 0, 0, false, null)),
			0, 0, 140, 26, 22, 26);
		assertEquals(9 * (1 - rest.rowScale(11)) / 16, 1 - full.rowScale(11), 1e-9,
			"three quarters of a step loses 9/16 of the resting one-step loss");
	}

	@ParameterizedTest
	@ValueSource(ints = {2, 3, 8, 9, 10, 11, 12, 13})
	void fadingRowsContinueTheSameScaleCurveUntilClippingOrTheHalfStepRemovesThem(int capacity) {
		int radius = capacity / 2, upper = 10 - radius, lower = 10 + radius;
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(30), 10, 10 - radius, capacity,
			true, Status.READY, 0, 0);
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(capacity, 140, 26, 22, 26);
		@NotNull SpatialInventoryLayout rest = metrics.layout(view, 0, 0);
		@NotNull SpatialInventoryLayout previous = metrics.layout(view.withMapping(new Mapping(9.625, 0, 0, false, null)), 0, 0);
		assertTrue(previous.visibleFraction(lower) > 0);
		for (double step : List.of(-0.25, -0.125, 0.0, 0.125, 0.25, 0.375)) {
			@NotNull SpatialInventoryLayout moving = metrics.layout(view.withMapping(new Mapping(10 + step, 0, 0, false, null)), 0, 0);
			assertTrue(moving.visibleFraction(upper) > 0 && moving.visibleFraction(upper) < previous.visibleFraction(upper));
			assertTrue(moving.visibleFraction(lower) > previous.visibleFraction(lower));
			assertTrue(moving.rowCenterY(upper) < previous.rowCenterY(upper));
			assertTrue(moving.rowScale(upper) < previous.rowScale(upper), "a departing row keeps shrinking while fading out");
			assertTrue(moving.rowScale(lower) > previous.rowScale(lower), "an arriving row grows throughout its fade-in");
			// A quadratic has the same second difference at the edge as at the center.
			assertEquals(2 * (1 - moving.rowScale(10)),
				2 * rest.rowScale(upper) - moving.rowScale(upper) - moving.rowScale(lower), 1e-9);
			if (step == 0.25 && capacity % 2 == 1)
				assertTrue(moving.visibleFraction(upper) <= rest.visibleFraction(upper) / 2,
					"halfway through the fade the smaller row is also dimmer");
			previous = moving;
		}
		@NotNull SpatialInventoryLayout near = metrics.layout(view.withMapping(new Mapping(10.499, 0, 0, false, null)), 0, 0);
		assertEquals(capacity % 2 == 1, near.visibleFraction(upper) > 0, "only the even strip clips away the last sliver early");
		@NotNull SpatialInventoryLayout gone = metrics.layout(view.withMapping(new Mapping(10.5, 0, 0, false, null)), 0, 0);
		assertEquals(0, gone.visibleFraction(upper));
		assertTrue(Double.isNaN(gone.rowCenterY(upper)));
		assertEquals(upper + 1, gone.first());
		assertEquals(lower + 1, gone.endExclusive());
	}

	@Test
	void oneMappedSlotShowsBothHalfRowsAtTheTieButNotANeighborBeyondTheClip() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(3), 1, 0.5, 1, true, Status.READY, 0, 0);
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(1, 100, 10, 20, 10);
		@NotNull SpatialInventoryLayout tie = metrics.layout(view.withMapping(new Mapping(0.5, 0, 0, false, null)), 0, 0);
		assertEquals(0, tie.first());
		assertEquals(2, tie.endExclusive());
		assertEquals(tie.rowsTop(), tie.rowCenterY(0), 1e-9);
		assertEquals(tie.rowsBottom(), tie.rowCenterY(1), 1e-9);
		assertEquals(tie.rowScale(0), tie.rowScale(1), 1e-9);
		assertEquals(tie.visibleFraction(0), tie.visibleFraction(1), 1e-9);
		assertEquals(0, tie.hitRow(0, tie.rowsTop()));
		assertEquals(1, tie.hitRow(0, Math.nextDown(tie.rowsBottom())));
		@NotNull SpatialInventoryLayout sliver = metrics.layout(view.withMapping(new Mapping(0.96, 0, 0, false, null)), 0, 0);
		assertTrue(sliver.visibleFraction(0) > 0 && sliver.visibleFraction(0) < tie.visibleFraction(0));
		assertEquals(0, sliver.hitRow(0, sliver.rowsTop()), "the larger half-row still reaches the clip as its center leaves");
		@NotNull SpatialInventoryLayout near = metrics.layout(view.withMapping(new Mapping(0.999, 0, 0, false, null)), 0, 0);
		assertEquals(1, near.first(), "a sliver that already cleared the clip cannot keep a fading row alive");
		assertEquals(2, near.endExclusive());
		assertEquals(0, near.visibleFraction(0));
	}

	@ParameterizedTest
	@ValueSource(ints = {2, 4, 6, 8, 10, 12})
	void evenCapacityKeepsSymmetricVisibleEndsAroundTheFullSizeCenter(int capacity) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(61), 30, 27.25, capacity,
			true, Status.READY, 0, 0);
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(capacity, 100, 20, 21, 20);
		@NotNull SpatialInventoryLayout panel = metrics.layout(view, 100, 100);
		int upper = panel.first(), lower = panel.endExclusive() - 1;
		assertEquals(27.25, panel.windowStart());
		assertEquals(capacity, panel.count());
		assertEquals(capacity * 21, panel.rowsBottom() - panel.rowsTop());
		assertEquals(capacity + 1, lower - upper + 1, "retain the outer pair without enlarging the strip");
		assertEquals(30 - upper, lower - 30);
		assertEquals(panel.centerY(), panel.rowCenterY(30));
		assertEquals(1, panel.rowScale(30));
		assertEquals(panel.rowScale(upper), panel.rowScale(lower), 1e-9);
		assertEquals(panel.rowsTop(), panel.rowCenterY(upper), 1e-9, "the header cuts the upper row in half");
		assertEquals(panel.rowsBottom(), panel.rowCenterY(lower), 1e-9, "the footer cuts the lower row in half");
		assertEquals(panel.visibleFraction(upper), panel.visibleFraction(lower), 1e-9);
		assertEquals(upper, panel.hitRow(100, panel.rowsTop()));
		assertEquals(lower, panel.hitRow(100, Math.nextDown(panel.rowsBottom())));
		assertEquals(-1, panel.hitRow(100, Math.nextDown(panel.rowsTop())));
		assertEquals(-1, panel.hitRow(100, panel.rowsBottom()));

		@NotNull SpatialInventoryLayout leaving = metrics.layout(view.withMapping(new Mapping(30.0625, 0, 0, false, null)), 100, 100);
		assertTrue(leaving.rowScale(upper) < panel.rowScale(upper));
		assertTrue(leaving.rowCenterY(upper) < panel.rowCenterY(upper));
		assertTrue(leaving.visibleFraction(upper) > 0 && leaving.visibleFraction(upper) < panel.visibleFraction(upper));
		@NotNull SpatialInventoryLayout halfway = metrics.layout(view.withMapping(new Mapping(30.5, 0, 0, false, null)), 100, 100);
		assertEquals(0, halfway.visibleFraction(upper));
		assertEquals(upper + 1, halfway.first());
		assertEquals(lower + 1, halfway.endExclusive());
		for (int above = halfway.first(), below = lower; above <= 30; above++, below--) {
			assertEquals(halfway.centerY() - halfway.rowCenterY(above), halfway.rowCenterY(below) - halfway.centerY(), 1e-9);
			assertEquals(halfway.rowScale(above), halfway.rowScale(below), 1e-9);
			assertEquals(halfway.visibleFraction(above), halfway.visibleFraction(below), 1e-9);
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 25})
	void movingStripPublishesOnlyRealIntersectingRowsWithDisjointScaledBounds(int capacity) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(61), 30, 0, capacity,
			true, Status.READY, 0, 0);
		for (int step = -224; step <= 224; step++) {
			@NotNull SpatialInventoryView sample = view.withMapping(new Mapping(30 + step / 128.0, 0, 0, false, null));
			@NotNull SpatialInventoryLayout panel = SpatialInventoryLayout.of(sample, 100, 100, 100, 20, 21, 20);
			assertEquals(0, panel.windowStart(), "the supplied model window need not track the sampled center");
			assertTrue(panel.first() >= 0 && panel.endExclusive() <= view.rows().size());
			assertTrue(panel.first() <= 30 && panel.endExclusive() > 30);
			assertEquals(0, panel.visibleFraction(panel.first() - 1));
			assertEquals(0, panel.visibleFraction(panel.endExclusive()));
			double previousBottom = Double.NEGATIVE_INFINITY;
			for (int i = panel.first(); i < panel.endExclusive(); i++) {
				double center = panel.rowCenterY(i), half = panel.rowScale(i) * panel.rowHeight() / 2;
				assertTrue(Double.isFinite(center));
				assertTrue(panel.rowScale(i) > 0 && panel.rowScale(i) <= 1);
				boolean beyondFallbackEdge = capacity >= 10 && Math.abs(i - sample.mapping().center()) > capacity / 2;
				assertEquals(beyondFallbackEdge, panel.rowScale(i) < 0.7 - 1e-9,
					"only a fading row beyond a large strip's resting edge can shrink below 0.7");
				assertTrue(panel.visibleFraction(i) > 0 && panel.visibleFraction(i) <= 1);
				assertTrue(center - half >= previousBottom, "neighboring rows do not intersect even while fading");
				assertTrue(center + half > panel.rowsTop() && center - half < panel.rowsBottom());
				if (center - half < panel.rowsTop() - 1e-9 || center + half > panel.rowsBottom() + 1e-9) {
					assertTrue(i == panel.first() || i == panel.endExclusive() - 1);
					assertTrue(panel.visibleFraction(i) < 1, "a partially exposed end must fade");
				}
				previousBottom = center + half;
			}
		}
	}

	@Test
	void detachedFreeResizeKeepsTheOriginalSlotAndAnchorInsteadOfRecentering() {
		@NotNull SpatialInventoryView original = new SpatialInventoryView("list", true, rows(30), 13, 10, 7, true, Status.READY, 0, 0);
		SpatialInventoryLayout.@NotNull Metrics metrics = new SpatialInventoryLayout.Metrics(3, 140, 26, 22, 15);
		assertEquals(12, metrics.window(original).windowFirst(), "the compatibility projection still centers");
		@NotNull SpatialInventoryView free = original.withInteraction(InventoryInteractionMode.FREE).withSelectedRowCenterY(42)
			.withBackAffordance(true).withNavigation(null, false, false).withResourceGroups(List.of()).withStatusMessage(null);
		@NotNull SpatialInventoryView resized = metrics.window(free);
		assertEquals(11, resized.windowFirst(), "old slot 3 moves only as far as the final available slot 2");
		assertEquals(InventoryInteractionMode.FREE, resized.interactionMode());
		@NotNull SpatialInventoryLayout layout = metrics.layout(free, 0, 0);
		assertEquals(42, layout.rowCenterY(13));
		assertEquals(13, layout.rowAt(Double.MAX_VALUE));
		@NotNull SpatialInventoryView retained = free.withWindow(10.25, 7).withNavigation("r13", false, false);
		SpatialInventoryLayout.@NotNull Metrics wider = new SpatialInventoryLayout.Metrics(5, 140, 26, 22, 15);
		assertEquals(10.25, wider.window(retained).windowStart(), "the old fractional slot fits and must not move");
		@NotNull SpatialInventoryLayout partial = metrics.layout(retained, 160, 120);
		assertEquals(0.25, partial.visibleFraction(13));
		assertEquals(162, partial.rowCenterY(13), "the entered row's full logical center owns the anchor");
		assertEquals(162, wider.layout(retained, 160, 120).rowCenterY(13));
	}

	@Test
	void revealingTheFirstHiddenRowCannotWidenThePanelOrMoveTheSideEdges() {
		@NotNull SpatialInventoryView shortList = new SpatialInventoryView("list", true, rows(3), 2, 0, 3, true, Status.READY, 0, 0);
		@NotNull SpatialInventoryView longer = new SpatialInventoryView("list", true, rows(4), 2, 0, 3, true, Status.READY, 0, 0);
		@NotNull SpatialInventoryView free = shortList.withInteraction(InventoryInteractionMode.FREE);
		// All labels have the same advance. Only a conditional gutter or hint could move the edge.
		@NotNull ToIntFunction<@NotNull FormattedText> widths = (@NotNull FormattedText text) -> 10;
		SpatialInventoryLayout.@NotNull Metrics measured = SpatialInventoryLayout.measure(free, 800, 400, 9, 1, 0.5, 0.5, widths);
		assertEquals(measured, SpatialInventoryLayout.measure(longer.withInteraction(InventoryInteractionMode.FREE),
			800, 400, 9, 1, 0.5, 0.5, widths));
		assertTrue(measured.width() > SpatialInventoryLayout.measure(shortList, 800, 400, 9, 1, 0.5, 0.5, widths).width(),
			"only free mode protects the existing readable content floor from the gutter");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void freeDiscoveryReservesBothLocalizedHeaderFormsBeforeSelectionChanges(boolean widerWithPosition) {
		@NotNull Component widest = widerWithPosition
			? Component.translatable("pingforit.spatial.inventory.discovered_position", 2, 12)
			: Component.translatable("pingforit.spatial.inventory.discovered", 12);
		@NotNull ToIntFunction<@NotNull FormattedText> widths = (@NotNull FormattedText text) -> widest.equals(text) ? 160 : 10;
		@NotNull SpatialInventoryView unselected = new SpatialInventoryView("list", true, rows(12), -1, 4.75, 3,
			true, Status.UPDATING, 0, 0).withInteraction(InventoryInteractionMode.FREE).withNavigation(null, false, false);
		@NotNull SpatialInventoryView selected = new SpatialInventoryView("list", true, unselected.rows(), 1, 0.25, 3,
			true, Status.UPDATING, 0, 0).withInteraction(InventoryInteractionMode.FREE);
		SpatialInventoryLayout.@NotNull Metrics measured = SpatialInventoryLayout.measure(unselected, 800, 400, 9, 1, 0.5, 0.5, widths);
		assertTrue(measured.width() >= 160, "even a hidden row's position or a missing selection can be the widest title");
		assertEquals(measured, SpatialInventoryLayout.measure(selected, 800, 400, 9, 1, 0.5, 0.5, widths));
	}

	@Test
	void freeMetricsKeepNaturalContentAndLimitOnlyTheAvailableWindow() {
		SpatialInventoryLayout.@NotNull Metrics metrics = SpatialInventoryLayout.measure(640, 360, 9, 1, 0.30, 0.60);
		assertTrue(metrics.width() < 192, "an empty content measure does not fill the available width");
		assertEquals(7, metrics.visibleRows(), "seven complete readable rows fit between the header and footer");
		for (int size : List.of(0, 2, 30)) {
			@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(size), size == 0 ? -1 : 0, 0, 30,
				true, Status.READY, 0, 0).withInteraction(InventoryInteractionMode.FREE);
			@NotNull SpatialInventoryLayout layout = metrics.layout(view, 320, 180);
			assertEquals(Math.min(size, 7), layout.count());
			assertEquals(26 + 15 + Math.min(size, 7) * 22, layout.height());
			assertTrue(layout.height() <= 216, "content height stays within its GUI budget");
		}
		assertEquals(metrics.width(), SpatialInventoryLayout.measure(1600, 1000, 9, 1, 0.30, 0.60).width(),
			"a large screen does not grow an empty natural box");
	}

	@Test
	void compatibilityMeasurementsDelegateToTheInitializedModelFractions() {
		double width = nx.pingwheel.common.config.SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_WIDTH_FRACTION.doubleValue();
		double height = nx.pingwheel.common.config.SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION.doubleValue();
		var view = content("A".repeat(300));
		java.util.function.ToIntFunction<net.minecraft.network.chat.FormattedText> widths = text -> text.getString().length() * 6;
		assertEquals(SpatialInventoryLayout.measure(640, 360, 9, 1, width, height),
			SpatialInventoryLayout.measure(640, 360, 9, 1));
		assertEquals(SpatialInventoryLayout.measure(view, 640, 360, 9, 1, width, height, widths),
			SpatialInventoryLayout.measure(view, 640, 360, 9, 1, widths));
	}

	@ParameterizedTest
	@CsvSource({"0.20, 200", "0.375, 375", "0.80, 800"})
	void widthFractionCapsOnlyWidthAndDoesNotQuantizeIndependentCallerValues(double fraction, int width) {
		var view = content("A".repeat(300));
		java.util.function.ToIntFunction<net.minecraft.network.chat.FormattedText> widths = text -> text.getString().length() * 6;
		var baseline = SpatialInventoryLayout.measure(view, 1000, 700, 9, 1, 0.30, 0.60, widths);
		var metrics = SpatialInventoryLayout.measure(view, 1000, 700, 9, 1, fraction, 0.60, widths);
		assertEquals(width, metrics.width(), "long content reaches only the chosen width maximum");
		assertEquals(baseline.visibleRows(), metrics.visibleRows(), "width does not change row capacity");
		assertEquals(baseline.rowHeight(), metrics.rowHeight(), "text and icon size never shrink");
	}

	@ParameterizedTest
	@CsvSource({"0.30, 210", "0.425, 297.5", "0.70, 490", "0.95, 665"})
	void freeHeightFractionCapsWholeRowCapacityWithoutGrowingShortContentOrChangingWidth(double fraction, @NotNull BigDecimal budget) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(100), 0, 0, 100, true, Status.READY, 0, 0)
			.withInteraction(InventoryInteractionMode.FREE);
		SpatialInventoryLayout.@NotNull Metrics metrics = SpatialInventoryLayout.measure(1000, 700, 9, 1, 0.30, fraction);
		assertEquals(26, metrics.headerHeight());
		assertEquals(15, metrics.footerHeight());
		assertEquals(22, metrics.rowHeight());
		assertEquals(SpatialInventoryLayout.measure(1000, 700, 9, 1, 0.30, 0.60).width(), metrics.width());
		double panelHeight = metrics.layout(view, 500, 350).height();
		assertEquals(41 + metrics.visibleRows() * 22, panelHeight);
		assertTrue(BigDecimal.valueOf(panelHeight).compareTo(budget) <= 0, "every complete row fits the exact budget");
		assertTrue(BigDecimal.valueOf(panelHeight + 22).compareTo(budget) > 0, "one more row must exceed the budget");
		@NotNull SpatialInventoryView shortView = new SpatialInventoryView("short", true, rows(2), 0, 0, 100, true, Status.READY, 0, 0)
			.withInteraction(InventoryInteractionMode.FREE);
		assertEquals(85, metrics.layout(shortView, 500, 350).height(), "a maximum is not a forced panel height");
		assertEquals(41, metrics.layout(new SpatialInventoryView("empty", true, List.of(), -1, 0, 100,
			true, Status.READY, 0, 0).withInteraction(InventoryInteractionMode.FREE), 500, 350).height(),
			"empty content keeps only its natural chrome");
	}

	@ParameterizedTest
	@CsvSource({"680, 1.1, 28, 16, 24, 476, 18", "1410, 1, 26, 15, 22, 987, 43"})
	void exactDecimalHeightBudgetsRetainTheLastWholeRow(int viewportHeight, double textScale,
		int header, int footer, int row, int budget, int capacity) {
		var view = new SpatialInventoryView("list", true, rows(100), 0, 0, 100, true, Status.READY, 0, 0);
		var metrics = SpatialInventoryLayout.measure(1000, viewportHeight, 9, textScale, 0.30, 0.70);
		assertEquals(header, metrics.headerHeight());
		assertEquals(footer, metrics.footerHeight());
		assertEquals(row, metrics.rowHeight());
		assertEquals(budget, header + footer + capacity * row, "independent exact whole-row geometry");
		assertEquals(capacity, metrics.visibleRows());
		assertEquals(budget, metrics.layout(view, 500, viewportHeight / 2.0).height());
		assertTrue(header + footer + (capacity + 1) * row > budget, "an additional whole row cannot fit");
		SpatialInventoryLayout.@NotNull Metrics linear = SpatialInventoryLayout.measure(view.withInteraction(InventoryInteractionMode.FREE),
			1000, viewportHeight, 9, textScale, 0.30, 0.70, ZERO_WIDTH);
		assertEquals(capacity, linear.visibleRows(), "reserving the Free gutter does not consume any vertical budget");

		assertEquals(capacity - 1, SpatialInventoryLayout.measure(1000, viewportHeight, 9, textScale,
			0.30, Math.nextDown(0.70)).visibleRows(), "even the nearest smaller fraction cannot borrow the boundary row");
		assertEquals(capacity - 1, SpatialInventoryLayout.measure(1000, Math.nextDown((double) viewportHeight), 9,
			textScale, 0.30, 0.70).visibleRows(), "even the nearest smaller viewport cannot borrow the boundary row");
		assertEquals(capacity, SpatialInventoryLayout.measure(1000, viewportHeight, 9, textScale,
			0.30, Math.nextUp(0.70)).visibleRows(), "a slightly larger budget still cannot fit another row");
		assertEquals(capacity, SpatialInventoryLayout.measure(1000, Math.nextUp((double) viewportHeight), 9,
			textScale, 0.30, 0.70).visibleRows());
	}

	@Test
	void fullMappingFitsSymmetricBandsAndWholeRowsInsideTheExactBudgetEvenForShortLists() {
		@NotNull SpatialInventoryView shortView = new SpatialInventoryView("list", true, rows(2), 0, 0, Integer.MAX_VALUE,
			true, Status.READY, 0, 0);
		SpatialInventoryLayout.@NotNull Metrics exact = SpatialInventoryLayout.measure(shortView, 800, 200, 9, 1, 0.5, 0.7, ZERO_WIDTH);
		@NotNull SpatialInventoryLayout panel = exact.layout(shortView, 400, 100);
		assertEquals(140, panel.height(), "two 26-pixel bands and four 22-pixel slots fit the exact cap");
		assertEquals(2, panel.count());
		assertEquals(4, exact.visibleRows());
		assertEquals(panel.headerHeight(), panel.footerHeight());
		assertEquals(56, panel.rowsTop());
		assertEquals(144, panel.rowsBottom());
		assertEquals(3, SpatialInventoryLayout.measure(shortView, 800, 200, 9, 1, 0.5, Math.nextDown(0.7), ZERO_WIDTH).visibleRows());
		SpatialInventoryLayout.@NotNull Metrics unbounded = SpatialInventoryLayout.measure(shortView, 0, 0, 9, 1, 0.5, 0.7, ZERO_WIDTH);
		@NotNull SpatialInventoryLayout detached = unbounded.layout(shortView, 0, 0);
		assertEquals(96, detached.height(), "a missing viewport is not a request for billions of empty slots");
		assertEquals(2, detached.count());
		assertEquals(0, detached.rowCenterY(0));
	}

	@Test
	void exactDecimalWidthBudgetKeepsItsWholeBoundaryPixelWithoutExpandingSmallerCaps() {
		var view = content("A".repeat(300));
		java.util.function.ToIntFunction<net.minecraft.network.chat.FormattedText> widths = text -> text.getString().length() * 6;
		assertEquals(245, SpatialInventoryLayout.measure(view, 700, 700, 9, 1, 0.35, 0.70, widths).width(),
			"seven hundred GUI pixels at thirty-five percent allow exactly 245 pixels");
		assertEquals(244, SpatialInventoryLayout.measure(view, 700, 700, 9, 1, Math.nextDown(0.35), 0.70, widths).width());
		assertEquals(244, SpatialInventoryLayout.measure(view, Math.nextDown(700.0), 700, 9, 1, 0.35, 0.70, widths).width());
		assertEquals(245, SpatialInventoryLayout.measure(view, 700, 700, 9, 1, Math.nextUp(0.35), 0.70, widths).width());
		assertEquals(245, SpatialInventoryLayout.measure(view, Math.nextUp(700.0), 700, 9, 1, 0.35, 0.70, widths).width());
	}

	@Test
	void dimensionsAreRemeasuredAgainstTheCurrentGuiViewportUsingTheSameFractions() {
		var view = content("A".repeat(300));
		java.util.function.ToIntFunction<net.minecraft.network.chat.FormattedText> widths = text -> text.getString().length() * 6;
		var original = SpatialInventoryLayout.measure(view, 1000, 700, 9, 1, 0.65, 0.85, widths);
		var resized = SpatialInventoryLayout.measure(view, 500, 350, 9, 1, 0.65, 0.85, widths);
		assertEquals(650, original.width());
		assertEquals(325, resized.width());
		assertEquals(24, original.visibleRows(), "24 whole rows fit after reserving both symmetric bands");
		assertEquals(11, resized.visibleRows());
		assertEquals(original.rowHeight(), resized.rowHeight());
		assertEquals(original.headerHeight(), resized.headerHeight());
		assertEquals(original.footerHeight(), resized.footerHeight());
	}

	@ParameterizedTest
	@ValueSource(doubles = {0.0, -0.1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
	void invalidProportionsAreRejectedByBothMeasurementForms(double invalid) {
		var view = content("Short");
		java.util.function.ToIntFunction<net.minecraft.network.chat.FormattedText> widths = text -> 6;
		assertThrows(IllegalArgumentException.class, () -> SpatialInventoryLayout.measure(640, 360, 9, 1, invalid, 0.70));
		assertThrows(IllegalArgumentException.class, () -> SpatialInventoryLayout.measure(640, 360, 9, 1, 0.30, invalid));
		assertThrows(IllegalArgumentException.class, () -> SpatialInventoryLayout.measure(view, 640, 360, 9, 1, invalid, 0.70, widths));
		assertThrows(IllegalArgumentException.class, () -> SpatialInventoryLayout.measure(view, 640, 360, 9, 1, 0.30, invalid, widths));
	}

	private static @NotNull SpatialInventoryView content(@NotNull String name) {
		@NotNull Row row = new Row("name", "unused-fallback", 1L, null, null, Status.READY, null,
			new SpatialInventoryView.RowDisplay(net.minecraft.network.chat.Component.literal(name)));
		return new SpatialInventoryView("list", true, List.of(row), 0, 0, 5, true, Status.READY, 0, 0)
			.withNavigation(null, false, true);
	}

	/** Keep untranslated hint keys from dominating fixtures that probe a different width source. */
	private static int contentWidth(@NotNull FormattedText text) {
		if (Component.translatable(SpatialInventoryLayout.MOUSE_HINT).equals(text)
			|| Component.translatable(SpatialInventoryLayout.SCROLL_HINT).equals(text)) return 10;
		return text.getString().length() * 6;
	}

	@Test
	void actualDetachedContentDrivesWidthBeforeTheViewportCapAndDoesNotTrackTheSelectedWindow() {
		@NotNull ToIntFunction<@NotNull FormattedText> widths = SpatialInventoryLayoutTest::contentWidth;
		var empty = new SpatialInventoryView("empty", true, List.of(), -1, 0, 5, true, Status.READY, 0, 0)
			.withNavigation(null, false, false);
		var shortView = content("Short item");
		var middleView = content("A moderately long detached item name");
		var longView = content("A long detached display name that can use more than the historical fixed panel width");
		double emptyWidth = SpatialInventoryLayout.measure(empty, 1600, 1000, 9, 1, 0.30, 0.60, widths).width();
		double shortWidth = SpatialInventoryLayout.measure(shortView, 1600, 1000, 9, 1, 0.30, 0.60, widths).width();
		double middleWidth = SpatialInventoryLayout.measure(middleView, 1600, 1000, 9, 1, 0.30, 0.60, widths).width();
		double longWidth = SpatialInventoryLayout.measure(longView, 1600, 1000, 9, 1, 0.30, 0.60, widths).width();
		assertTrue(emptyWidth < shortWidth && shortWidth < middleWidth && middleWidth < longWidth);
		assertTrue(middleWidth > 200 && middleWidth < 480, "room above the old width is used naturally, not filled to a new fixed maximum");
		assertTrue(longWidth > 200 && longWidth <= 480, "long content uses the room beyond the old fixed width");
		assertEquals(480, longWidth, "only the real viewport maximum clips this long name");
		Row longRow = longView.rows().getFirst();
		var distinctLongRow = new Row("long", longRow.label(), longRow.count(), longRow.itemId(), longRow.displayJson(),
			longRow.quality(), longRow.outlineColor(), longRow.display());
		var allRows = new SpatialInventoryView("list", true, List.of(shortView.rows().getFirst(), distinctLongRow),
			0, 0, 1, true, Status.READY, 0, 0).withNavigation(null, false, true);
		var nextWindow = new SpatialInventoryView("list", true, allRows.rows(), 1, 1, 1, true, Status.READY, 0, 0)
			.withNavigation(null, false, true);
		assertEquals(SpatialInventoryLayout.measure(allRows, 1600, 1000, 9, 1, 0.30, 0.60, widths),
			SpatialInventoryLayout.measure(nextWindow, 1600, 1000, 9, 1, 0.30, 0.60, widths), "bounded full-row measurement cannot jitter with scrolling");
		assertEquals(SpatialInventoryLayout.measure(80, 60, 9, 1, 0.30, 0.60).width(),
			SpatialInventoryLayout.measure(longView, 80, 60, 9, 1, 0.30, 0.60, widths).width(), "an impossible tiny cap keeps the readable floor");
	}

	@Test
	void fullMappingReservesMouseAndWheelHintsInsteadOfTheFreeForwardLabel() {
		@NotNull ToIntFunction<@NotNull FormattedText> widths = (@NotNull FormattedText text) -> {
			if (Component.translatable(SpatialInventoryLayout.MOUSE_HINT).equals(text)) return 100;
			if (Component.translatable(SpatialInventoryLayout.SCROLL_HINT).equals(text)) return 80;
			if (Component.translatable(SpatialInventoryLayout.FORWARD).equals(text)) return 300;
			return 10;
		};
		@NotNull SpatialInventoryView view = content("Short item");
		SpatialInventoryLayout.@NotNull Metrics full = SpatialInventoryLayout.measure(view, 1600, 1000, 9, 1, 0.5, 0.6, widths);
		assertTrue(full.width() >= 180 && full.width() < 300);
		assertEquals(full, SpatialInventoryLayout.measure(view.withNavigation(null, true, true), 1600, 1000, 9, 1, 0.5, 0.6, widths));
		assertEquals(full, SpatialInventoryLayout.measure(view.withNavigation("name", false, false), 1600, 1000, 9, 1, 0.5, 0.6, widths));
		assertEquals(120, SpatialInventoryLayout.measure(view, 240, 1000, 9, 1, 0.5, 0.6, widths).width());
		assertTrue(SpatialInventoryLayout.measure(view.withInteraction(InventoryInteractionMode.FREE), 1600, 1000, 9, 1,
			0.5, 0.6, widths).width() >= 380, "Free still reserves the wheel and Forward together");
	}

	@Test
	void countAndHeaderContributeTheirUnscaledNaturalWidths() {
		@NotNull ToIntFunction<@NotNull FormattedText> widths = (@NotNull FormattedText text) ->
			text.getString().equals(Status.UPDATING.translationKey()) ? 110 : contentWidth(text);
		@NotNull SpatialInventoryView shortView = content("Short item");
		double shortWidth = SpatialInventoryLayout.measure(shortView, 1600, 1000, 9, 1, widths).width();
		var status = new SpatialInventoryView("list", true, shortView.rows(), 0, 0, 1, true, Status.UPDATING, 0, 0)
			.withNavigation(null, false, true);
		assertTrue(SpatialInventoryLayout.measure(status, 1600, 1000, 9, 1, widths).width() > shortWidth);
		Row row = shortView.rows().getFirst();
		var quantity = new Row(row.key(), row.label(), Long.MAX_VALUE, row.itemId(), row.displayJson(), row.quality(), null, row.display());
		var quantityView = new SpatialInventoryView("list", true, List.of(quantity), 0, 0, 1, true, Status.READY, 0, 0)
			.withNavigation(null, false, true);
		double quantityWidth = SpatialInventoryLayout.measure(quantityView, 1600, 1000, 9, 1, widths).width();
		assertTrue(quantityWidth > shortWidth);
		assertTrue(quantityWidth >= widths.applyAsInt(SpatialInventoryLayout.quantity(Long.MAX_VALUE)) * 2,
			"natural width can show the whole full-sized quantity in its half-row slot");
	}

	@Test
	void positionHeaderReservesTheWidestActualLabelBeforeAnySelectionScrollsToIt() {
		@NotNull ToIntFunction<@NotNull FormattedText> widths = (@NotNull FormattedText text) -> {
			@NotNull String value = text.getString();
			if (value.contains(" / ")) return value.startsWith("1 / ") ? 120 : 30;
			return contentWidth(text);
		};
		var view = new SpatialInventoryView("header", true, rows(12), 11, 11, 1, true, Status.READY, 0, 0)
			.withNavigation(null, false, true);
		var metrics = SpatialInventoryLayout.measure(view, 1600, 1000, 9, 1, widths);
		assertTrue(metrics.width() - 8 >= widths.applyAsInt(net.minecraft.network.chat.Component.literal("1 / 12")),
			"proportional digit widths cannot make the first position wider than the reserved header");
		assertEquals(metrics, SpatialInventoryLayout.measure(view.withWindow(0, 1), 1600, 1000, 9, 1, widths),
			"header demand does not follow the current viewport window");
	}

	@Test
	void tinyGuiKeepsReadableIconTextAndOneWholeRowInsteadOfShrinkingThePattern() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(30), 15, 0, 30, false, Status.READY, 7, -3);
		SpatialInventoryLayout.@NotNull Metrics normal = SpatialInventoryLayout.measure(view, 640, 360, 9, 1, 0.20, 0.30, ZERO_WIDTH);
		SpatialInventoryLayout.@NotNull Metrics tiny = SpatialInventoryLayout.measure(view, 80, 60, 9, 1, 0.20, 0.30, ZERO_WIDTH);
		@NotNull SpatialInventoryLayout layout = tiny.layout(view, 40, 30);
		assertEquals(1, tiny.visibleRows());
		assertEquals(normal.rowHeight(), layout.rowHeight());
		assertEquals(normal.headerHeight(), layout.headerHeight());
		assertEquals(normal.footerHeight(), layout.footerHeight());
		assertEquals(50, layout.width(), "icon plus existing row insets/gap and two readable line-height glyph cells");
		assertEquals(74, layout.height(), "one complete row and symmetric chrome take precedence over an impossible cap");
		assertEquals(15, layout.first());
		assertEquals(16, layout.endExclusive());
		assertEquals(27, layout.rowCenterY(15));
		assertEquals(1, layout.rowScale(15));
		assertEquals(1, layout.visibleFraction(15));
		assertEquals(47, layout.centerX(), "no panel-only viewport clamp changes the rigid pattern");
	}

	@Test
	void retainedAnchorSurvivesCapacityAndFontRelayout() {
		var view = new SpatialInventoryView("list", true, rows(30), 15, 7, 17, true, Status.READY, 19, -10)
			.withSelectedRowCenterY(27).withNavigation("r15", false, false);
		for (var metrics : List.of(SpatialInventoryLayout.measure(1000, 700, 9, 1),
			SpatialInventoryLayout.measure(320, 240, 9, 1), SpatialInventoryLayout.measure(320, 240, 14, 1.25))) {
			var layout = metrics.layout(view, 160, 120);
			assertEquals(147, layout.rowCenterY(15), "the frozen row anchor, not its old row slot, owns the item origin");
			assertEquals(179, layout.centerX());
			assertTrue(layout.count() <= metrics.visibleRows(), "the anchor never bypasses the measured capacity");
		}
	}

	@Test
	void freeLayoutUsesCallerWindowAndViewportAndReturnsAbsoluteGuiRowY() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(12), 6, 4, 5, true, Status.READY, 30.0, -10.0)
			.withInteraction(InventoryInteractionMode.FREE);
		var layout = SpatialInventoryLayout.of(view, 320.0, 180.0, 200.0, 20.0, 10.0, 10.0);
		assertEquals(4, layout.first());
		assertEquals(5, layout.count());
		assertEquals(350.0, layout.centerX());
		assertEquals(170.0, layout.centerY());
		assertEquals(80.0, layout.height());
		// Panel top 130, header end 150, selected third row occupies [170, 180].
		assertEquals(175.0, layout.rowCenterY(6));
		assertEquals(155.0, layout.rowCenterY(4));
		assertEquals(195.0, layout.rowCenterY(8));
		assertTrue(Double.isNaN(layout.rowCenterY(3)));
		assertTrue(Double.isNaN(layout.rowCenterY(9)));
		var anchor = new SpatialOverlayRenderer.RowLayout(layout.rowCenterY(6), layout.width());
		assertEquals(-5.0, anchor.controllerY(360.0));
		assertEquals(175.0, anchor.centerY(), "conversion never mutates or double-converts absolute geometry");
	}

	@Test
	void oversizedFreeViewportAndEndWindowClampOnlyToPresentedData() {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(3), 2, 2, 30, false, Status.UPDATING, 0.0, 0.0)
			.withInteraction(InventoryInteractionMode.FREE);
		var layout = SpatialInventoryLayout.of(view, 100.0, 100.0, 180.0, 20.0, 16.0, 10.0);
		assertEquals(2, layout.first());
		assertEquals(1, layout.count());
		assertEquals(105.0, layout.rowCenterY(2));
		assertTrue(Double.isNaN(layout.rowCenterY(1)));
	}

	@ParameterizedTest
	@EnumSource(InventoryInteractionMode.class)
	void nativeLogicalRowAnchorIsCentreRelativeAndConvertedToAbsoluteOnce(@NotNull InventoryInteractionMode mode) {
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(12), 6, 4, 5, true, Status.READY, 30.0, -10.0)
			.withInteraction(mode).withSelectedRowCenterY(25.0);
		var layout = SpatialInventoryLayout.of(view, 320.0, 180.0, 200.0, 20.0, 10.0, 10.0);
		assertEquals(205.0, layout.rowCenterY(6));
		assertEquals(185.0, layout.rowCenterY(4));
		assertEquals(225.0, layout.rowCenterY(8));
		var anchor = new SpatialOverlayRenderer.RowLayout(layout.rowCenterY(6), layout.width());
		assertEquals(25.0, anchor.controllerY(360.0));
	}

	@Test
	void emptyViewsKeepPanelAndStatusButInventNoSelectedRow() {
		var view = new SpatialInventoryView("empty", true, List.of(), -1, 0, 4, true, Status.UNAVAILABLE, 0.0, 0.0);
		var layout = SpatialInventoryLayout.of(view, 100.0, 100.0, 180.0, 20.0, 16.0, 10.0);
		assertEquals(0, layout.count());
		assertEquals(30.0, layout.height());
		assertEquals(new Mapping(0, 0, 0, false, null), view.mapping());
		assertTrue(Double.isNaN(layout.rowCenterY(0)));
		assertEquals(Status.UNAVAILABLE, view.status());
	}

	@Test
	void encodedDisplaySurvivesBothCompatibilityProjectionsWithoutChangingTheOldApi() {
		var model = new InventoryListModel(2);
		model.open(List.of(new InventoryListModel.Entry("a", "A", 4L, "READY"),
			new InventoryListModel.Entry("b", "B", 3L, "UNCERTAIN")), 30.0, -10.0, 90.0);
		String encoded = "{\"id\":\"minecraft:stone\"}";

		var legacy = SpatialOverlayRenderer.inventoryView("preview:42", model, Map.of("a", "minecraft:stone"), Status.READY);
		assertNull(legacy.rows().getFirst().displayJson(), "the compatibility form keeps its native-name fallback");

		var carried = SpatialOverlayRenderer.inventoryView("preview:42", model, Map.of("a", "minecraft:stone"),
			Map.of("a", encoded), Status.READY);
		assertEquals("minecraft:stone", carried.rows().getFirst().itemId());
		assertEquals(encoded, carried.rows().getFirst().displayJson());
		assertNull(carried.rows().get(1).displayJson(), "a row without a supplied value keeps the fallback");

		var snapshot = SpatialOverlayRenderer.inventoryView("preview:43", model.snapshot(), 2,
			Map.of("a", "minecraft:stone"), Map.of("a", encoded), Status.READY);
		assertEquals(encoded, snapshot.rows().getFirst().displayJson());
		assertEquals(2, snapshot.visibleRows());
	}

	@Test
	void modelProjectionDoesNotSortRecountOrChooseItsOwnViewport() {
		@NotNull InventoryListModel model = new InventoryListModel(2);
		model.open(List.of(new InventoryListModel.Entry("a", "A", 4L, "READY"),
			new InventoryListModel.Entry("b", "B", 3L, "UNCERTAIN"),
			new InventoryListModel.Entry("c", "C", 0L, "COMPONENT_TOO_LONG")), 30.0, -10.0, 90.0);
		model.select(2);
		model.updateCount("a", 1L);
		@NotNull SpatialInventoryView view = SpatialOverlayRenderer.inventoryView("preview:42", model,
			Map.of("c", "minecraft:stone"), Status.INCOMPLETE);
		assertEquals(List.of("a", "b", "c"), view.rows().stream().map(Row::key).toList());
		assertEquals(2, view.visibleRows());
		assertEquals(1, view.windowFirst());
		assertEquals(2, view.selectedIndex());
		assertFalse(view.backLeft());
		assertEquals(0L, view.rows().get(2).count());
		assertEquals("minecraft:stone", view.rows().get(2).itemId());
		assertEquals(Status.COMPONENT_TOO_LONG, view.rows().get(2).quality());
		assertEquals(Status.INCOMPLETE, view.status());
		assertEquals(3, model.size());

		model.selectMapped(1.25);
		@NotNull SpatialInventoryView between = SpatialOverlayRenderer.inventoryView("preview:42", model, Map.of(), Status.INCOMPLETE);
		assertEquals(0.75, between.windowStart(), "the mapped point stays at the middle of a two-row strip");
		assertEquals(0, between.windowFirst());
		assertEquals(1, between.selectedIndex());
	}

	@Test
	void statusIsSeparateFromRowsAndUnknownCountIsNotZero() {
		var input = new ArrayList<>(List.of(new Row("missing", "Missing", null, null, Status.UNKNOWN),
			new Row("zero", "Observed", 0L, null, Status.UNCERTAIN)));
		var view = new SpatialInventoryView("list", true, input, 0, 0, 5, true, Status.UPDATING, 0.0, 0.0);
		input.clear();
		assertEquals(2, view.rows().size());
		assertNull(view.rows().getFirst().count());
		assertEquals(0L, view.rows().get(1).count());
		assertEquals(Status.UPDATING, view.status());
		assertEquals(Status.UNCERTAIN, view.rows().get(1).quality());
		assertThrows(UnsupportedOperationException.class, () -> view.rows().clear());
	}

	@Test
	void allNonReadyStatusesHaveDistinctLocalizedLabelsAndGreyQualitySurvivesNameMapping() {
		Set<String> keys = List.of(Status.UPDATING, Status.UNKNOWN, Status.UNCERTAIN, Status.INCOMPLETE,
			Status.UNAVAILABLE, Status.INVALID, Status.COMPONENT_TOO_LONG, Status.EXPIRED).stream()
			.map(Status::translationKey).collect(Collectors.toSet());
		assertEquals(Set.of("pingforit.spatial.inventory.updating", "pingforit.spatial.inventory.unknown",
			"pingforit.spatial.inventory.uncertain", "pingforit.spatial.inventory.incomplete",
			"pingforit.spatial.inventory.unavailable", "pingforit.spatial.inventory.invalid",
			"pingforit.spatial.inventory.all_variants", "pingforit.spatial.inventory.expired"), keys);
		assertNull(Status.READY.translationKey());
		assertEquals(Status.UNKNOWN, Status.fromName(null));
		assertEquals(Status.UNKNOWN, Status.fromName("unsupported-quality"));
		assertEquals(Status.READY, Status.fromName("complete"));
		assertEquals(Status.UNCERTAIN, Status.fromName("uncertain"));
		assertTrue(Status.fromName("uncertain").grey());
		assertTrue(Status.fromName("component_too_long").grey());
		assertFalse(Status.READY.grey());
	}
}
