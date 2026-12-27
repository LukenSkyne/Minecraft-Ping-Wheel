package nx.pingwheel.common.client.spatial;

import nx.pingwheel.common.render.SpatialInventoryLayout;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class FullMappingMotionTest {
	private static final int CAPACITY = 4;
	/** Capacity 4 projects this distance exactly onto a quarter of the full central row height. */
	private static final double QUARTER_HEIGHT_DISTANCE = 0.245895283053914;
	private final @NotNull FullMappingMotion motion = new FullMappingMotion();

	@Test void slowMouseTravelAcrossAHalfRowNeverPullsTowardEitherSelection() {
		long now = 0;
		for (int i = 1; i <= 24; i++) {
			double position = i / 32.0;
			now += 150;
			motion.move(position - 1.0 / 32, position, now, false, false, CAPACITY);
			assertEquals(position, motion.center(position, now, false, CAPACITY));
			assertEquals(position, motion.center(position, now + 149, false, CAPACITY));
		}
		assertEquals(0.75, motion.center(0.75, now + 199, false, CAPACITY));
		assertEquals(0.75, motion.center(0.75, now + 200, false, CAPACITY));
		assertTrue(motion.center(0.75, now + 201, false, CAPACITY) > 0.75);
	}

	@Test void fractionalWheelGlidesOnlyToTheFractionBeforeSnappingToTheLowerRowAtATie() {
		motion.move(0, 0.5, 0, true, false, CAPACITY);
		double previous = 0;
		boolean intermediate = false;
		for (int t = 0; t < 200; t++) {
			double center = motion.center(0.5, t, false, CAPACITY);
			assertTrue(center >= previous && center <= 0.5);
			intermediate |= center > 0 && center < 0.5;
			previous = center;
		}
		assertTrue(intermediate);
		assertEquals(0.5, previous);
		assertRebound(0.5, 1, 1);
	}

	@ParameterizedTest @CsvSource({"80, 0, true", "0, 1, true", "2, 1, true", "0, 1, false"})
	void centeredRowsNeverReboundAfterTheIdleWait(double before, double after, boolean wheel) {
		motion.move(before, after, 0, wheel, false, CAPACITY);
		assertEquals(after, motion.center(after, 199, false, CAPACITY), 1e-12);
		for (int t = 200; t <= 1000; t++)
			assertEquals(after, motion.center(after, t, false, CAPACITY), 1e-12,
				"a whole wheel step or mouse move that leaves the row centered must not rebound");
	}

	@ParameterizedTest @CsvSource({"0.1, 0", "-0.1, 0", "0.9, 1", "1.1, 1"})
	void subQuarterVisualOffsetsEaseMonotonicallyToTheRowCenter(double position, double target) {
		motion.move(0, position, 0, false, false, CAPACITY);
		assertSettlesMonotonicallyWithoutCrossing(motion, position, target);
	}

	@Test void theVisualQuarterHeightBoundaryReboundsAtEqualityAndSettlesJustShorter() {
		// Preconditions: capacity 4 projects this distance exactly onto a quarter of the full central row height.
		assertEquals(-0.25, SpatialInventoryLayout.fullMappingOffset(CAPACITY, -QUARTER_HEIGHT_DISTANCE), 0);
		assertTrue(SpatialInventoryLayout.fullMappingOffset(CAPACITY, -Math.nextUp(QUARTER_HEIGHT_DISTANCE)) < -0.25);
		assertTrue(SpatialInventoryLayout.fullMappingOffset(CAPACITY, -Math.nextDown(QUARTER_HEIGHT_DISTANCE)) > -0.25);
		assertTrue(QUARTER_HEIGHT_DISTANCE < 0.25, "the scaled center pitch puts visual quarter below logical quarter");

		motion.move(0, QUARTER_HEIGHT_DISTANCE, 0, false, false, CAPACITY);
		assertEquals(QUARTER_HEIGHT_DISTANCE, motion.center(QUARTER_HEIGHT_DISTANCE, 200, false, CAPACITY), 1e-12);
		assertRebound(QUARTER_HEIGHT_DISTANCE, 0, -1);

		motion.reset();
		double above = Math.nextUp(QUARTER_HEIGHT_DISTANCE);
		motion.move(0, above, 0, false, false, CAPACITY);
		assertRebound(above, 0, -1);

		motion.reset();
		double below = Math.nextDown(QUARTER_HEIGHT_DISTANCE);
		motion.move(0, below, 0, false, false, CAPACITY);
		assertSettlesMonotonicallyWithoutCrossing(motion, below, 0);
	}

	@ParameterizedTest @CsvSource({"false, 0.14", "true, 0.15"})
	void newInputTakesOverTheShortSettleFromTheDisplayedPosition(boolean wheel, double after) {
		double start = 0.1;
		motion.move(0, start, 0, false, false, CAPACITY);
		double shown = motion.center(start, 250, false, CAPACITY);
		assertTrue(shown > 0 && shown < start);
		motion.move(start, after, 250, wheel, false, CAPACITY);
		double expected = wheel ? shown : shown + (after - start);
		assertEquals(expected, motion.center(after, 250, false, CAPACITY), 1e-12,
			"new input continues from the displayed position");
		assertEquals(after, motion.center(after, 449, false, CAPACITY), 1e-12);
		double previous = after;
		boolean intermediate = false;
		for (int t = 450; t <= 1000; t++) {
			double center = motion.center(after, t, false, CAPACITY);
			assertTrue(center >= -1e-12 && center <= after + 1e-12, "the replaced return must not cross its row");
			assertTrue(center <= previous + 1e-12, "the new short settle is monotonic");
			intermediate |= center > 1e-12 && center < after - 1e-12;
			previous = center;
		}
		assertTrue(intermediate);
		assertEquals(0, previous, 1e-12);
	}

	@Test void nudgingAcrossASelectionBoundaryAfterSettlingDoesNotJumpHalfARow() {
		motion.move(0, 0.49, 0, false, false, CAPACITY);
		assertEquals(0, motion.center(0.49, 1000, false, CAPACITY));
		motion.move(0.49, 0.51, 1000, false, false, CAPACITY);
		double resumed = motion.center(0.51, 1000, false, CAPACITY);
		assertTrue(resumed >= 0 && resumed <= 0.51 - 0.49);
		// More mouse samples must not keep the old offset alive.
		motion.move(0.51, 0.52, 1050, false, false, CAPACITY);
		motion.move(0.52, 0.53, 1100, false, false, CAPACITY);
		assertEquals(0.53, motion.center(0.53, 1199, false, CAPACITY));
		assertEquals(1, motion.center(0.53, 2000, false, CAPACITY));
	}

	@Test void wheelTakesOverAnInFlightSnapAndRestartsTheIdleInterval() {
		motion.move(0, 0.375, 0, false, false, CAPACITY);
		double shown = motion.center(0.375, 250, false, CAPACITY);
		assertTrue(shown > 0 && shown < 0.375);
		motion.move(0.375, 0.625, 250, true, false, CAPACITY);
		assertEquals(shown, motion.center(0.625, 250, false, CAPACITY), 1e-12);
		assertEquals(0.625, motion.center(0.625, 449, false, CAPACITY));
		assertEquals(1, motion.center(0.625, 1250, false, CAPACITY));
	}

	@Test void splitWheelInputAndSkippedFramesFollowTheSameKeyThroughAnInsertion() {
		@NotNull FullMappingMotion split = new FullMappingMotion();
		motion.move(1, 2, 10, true, false, CAPACITY);
		for (int i = 0; i < 4; i++) split.move(1 + i * 0.25, 1.25 + i * 0.25, 10, true, false, CAPACITY);
		// The first frame can arrive after the whole animation. Reading it must not consume the path.
		assertEquals(2, motion.center(2, 10_000, false, CAPACITY));
		for (int t = 10; t < 1010; t += 7) {
			assertEquals(motion.center(2, t, false, CAPACITY) + 3, split.center(5, t, false, CAPACITY), 1e-12);
		}
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void reducedMotionFollowsImmediatelyButStillWaitsForTheLastInput(boolean wheel) {
		motion.move(0, 0.25, 0, wheel, true, CAPACITY);
		motion.move(0.25, 0.5, 199, wheel, true, CAPACITY);
		assertEquals(0.5, motion.center(0.5, 199, true, CAPACITY));
		assertEquals(0.5, motion.center(0.5, 398, true, CAPACITY));
		for (int t = 399; t <= 999; t++) assertEquals(1, motion.center(0.5, t, true, CAPACITY));
	}

	@Test void resetDropsBothGlideAndPendingRebound() {
		assertEquals(2, motion.center(1.5, 0, false, CAPACITY));
		// Without a reset, a half step glides first and then rebounds.
		@NotNull FullMappingMotion unreset = new FullMappingMotion();
		unreset.move(0, 0.5, 0, true, false, CAPACITY);
		double gliding = unreset.center(0.5, 52, false, CAPACITY);
		assertTrue(gliding > 0 && gliding < 0.5);
		assertTrue(unreset.center(0.5, 350, false, CAPACITY) > 1, "the half-row fixture rebounds without reset");

		motion.move(0, 0.5, 0, true, false, CAPACITY);
		motion.reset();
		assertEquals(4, motion.center(4.25, 1, false, CAPACITY));
		assertEquals(4, motion.center(4.25, 52, false, CAPACITY));
		assertEquals(4, motion.center(4.25, 250, false, CAPACITY));
		assertEquals(4, motion.center(4.25, 350, false, CAPACITY));
	}

	@Test void resetDropsAnInFlightShortSettle() {
		motion.move(0, 0.1, 0, false, false, CAPACITY);
		double shown = motion.center(0.1, 250, false, CAPACITY);
		assertTrue(shown > 0 && shown < 0.1);
		motion.reset();
		assertEquals(4, motion.center(4.25, 250, false, CAPACITY));
		assertEquals(4, motion.center(4.25, 500, false, CAPACITY));
	}

	private static void assertSettlesMonotonicallyWithoutCrossing(@NotNull FullMappingMotion motion,
		double position, double target) {
		assertEquals(position, motion.center(position, 199, false, CAPACITY), 1e-12);
		assertEquals(position, motion.center(position, 200, false, CAPACITY), 1e-12);
		double lower = Math.min(position, target), upper = Math.max(position, target);
		double previous = position;
		boolean intermediate = false;
		for (int t = 201; t <= 1000; t++) {
			double center = motion.center(position, t, false, CAPACITY);
			assertTrue(center >= lower - 1e-12 && center <= upper + 1e-12,
				"a short settle must stay between its start and row center");
			if (target >= position) assertTrue(center >= previous - 1e-12, "a short settle must be monotonic");
			else assertTrue(center <= previous + 1e-12, "a short settle must be monotonic");
			intermediate |= center > lower + 1e-12 && center < upper - 1e-12;
			previous = center;
		}
		assertTrue(intermediate, "a short settle must ease instead of jumping");
		assertEquals(target, previous, 1e-12);
	}

	private void assertRebound(double position, int target, int direction) {
		double first = 0, second = 0;
		for (int t = 201; t < 1000; t++) {
			double excursion = direction * (motion.center(position, t, false, CAPACITY) - target);
			if (excursion > 0) {
				assertEquals(0, second, "no third swing");
				first = Math.max(first, excursion);
			} else if (first > 0) second = Math.max(second, -excursion);
		}
		assertTrue(first < 0.5 && first > second && second > 0, "two shrinking swings within the same row");
		assertEquals(target, motion.center(position, 1000, false, CAPACITY));
	}
}
