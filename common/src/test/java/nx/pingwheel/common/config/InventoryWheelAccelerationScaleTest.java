package nx.pingwheel.common.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class InventoryWheelAccelerationScaleTest {

	private static final int STOP_COUNT = 41;

	@Test
	void confirmedStopsSpanZeroThroughThreeHundredWithOneHundredAtTheTwentyFirstStop() {
		assertEquals(STOP_COUNT - 1, InventoryWheelAccelerationScale.LAST_INDEX);
		assertEquals(0, new BigDecimal("0")
			.compareTo(InventoryWheelAccelerationScale.valueAt(0)));
		assertEquals(0, new BigDecimal("95")
			.compareTo(InventoryWheelAccelerationScale.valueAt(19)));
		assertEquals(20, InventoryWheelAccelerationScale.nearestIndex(new BigDecimal("100")),
			"the 21st stop is 100%");
		assertEquals(0, new BigDecimal("100")
			.compareTo(InventoryWheelAccelerationScale.valueAt(20)));
		assertEquals(0, new BigDecimal("110")
			.compareTo(InventoryWheelAccelerationScale.valueAt(21)));
		assertEquals(0, new BigDecimal("300").compareTo(
			InventoryWheelAccelerationScale.valueAt(InventoryWheelAccelerationScale.LAST_INDEX)));

		@NotNull BigDecimal previousStep = BigDecimal.ZERO;
		for (int index = 0; index <= InventoryWheelAccelerationScale.LAST_INDEX; index++) {
			int expectedIndex = index;
			@NotNull BigDecimal value = InventoryWheelAccelerationScale.valueAt(index);
			assertEquals(expectedIndex, InventoryWheelAccelerationScale.nearestIndex(value),
				() -> "stop " + value + " must round-trip through index " + expectedIndex);
			if (expectedIndex == 0) continue;

			@NotNull BigDecimal previous = InventoryWheelAccelerationScale.valueAt(expectedIndex - 1);
			assertTrue(previous.compareTo(value) < 0,
				() -> "stops must ascend at index " + expectedIndex);
			@NotNull BigDecimal step = value.subtract(previous);
			assertTrue(step.compareTo(previousStep) >= 0, () -> "step size decreased at index " + expectedIndex);
			previousStep = step;
		}
	}

	@Test
	void outOfRangeIndicesAndValuesSaturateAtTheEndpoints() {
		@NotNull BigDecimal minimum = InventoryWheelAccelerationScale.valueAt(0);
		@NotNull BigDecimal maximum = InventoryWheelAccelerationScale.valueAt(
			InventoryWheelAccelerationScale.LAST_INDEX);

		assertEquals(minimum, InventoryWheelAccelerationScale.valueAt(-1));
		assertEquals(minimum, InventoryWheelAccelerationScale.valueAt(Integer.MIN_VALUE));
		assertEquals(maximum, InventoryWheelAccelerationScale.valueAt(
			InventoryWheelAccelerationScale.LAST_INDEX + 1));
		assertEquals(maximum, InventoryWheelAccelerationScale.valueAt(Integer.MAX_VALUE));

		@NotNull @Unmodifiable List<@NotNull BigDecimal> below = List.of(
			new BigDecimal("-0.0001"), new BigDecimal("-100"), BigDecimal.ZERO);
		for (@NotNull BigDecimal value : below) {
			assertEquals(0, InventoryWheelAccelerationScale.nearestIndex(value),
				"value " + value + " selects the first stop");
		}
		@NotNull @Unmodifiable List<@NotNull BigDecimal> above = List.of(
			new BigDecimal("300.0001"), new BigDecimal("1000"));
		for (@NotNull BigDecimal value : above) {
			assertEquals(InventoryWheelAccelerationScale.LAST_INDEX,
				InventoryWheelAccelerationScale.nearestIndex(value),
				"value " + value + " selects the last stop");
		}
		assertEquals(0, InventoryWheelAccelerationScale.nearestIndex(minimum));
		assertEquals(InventoryWheelAccelerationScale.LAST_INDEX,
			InventoryWheelAccelerationScale.nearestIndex(maximum));
	}

	@Test
	void extremelySmallPositivePercentagesProjectToOffWithoutExpandingTheExponent() {
		assertEquals(0, InventoryWheelAccelerationScale.nearestIndex(new BigDecimal("1E-2147483647")));
	}

	@Test
	void everyExactMidpointSelectsTheHigherStopAndItsSidesStayOnTheirOwnStops() {
		@NotNull BigDecimal offset = new BigDecimal("0.000001");
		for (int lowerIndex = 0; lowerIndex < InventoryWheelAccelerationScale.LAST_INDEX; lowerIndex++) {
			@NotNull BigDecimal lower = InventoryWheelAccelerationScale.valueAt(lowerIndex);
			@NotNull BigDecimal upper = InventoryWheelAccelerationScale.valueAt(lowerIndex + 1);
			@NotNull BigDecimal midpoint = lower.add(upper).divide(BigDecimal.valueOf(2));
			assertEquals(lowerIndex + 1, InventoryWheelAccelerationScale.nearestIndex(midpoint),
				() -> lower + ".." + upper + " midpoint must choose " + upper);
			assertEquals(lowerIndex, InventoryWheelAccelerationScale.nearestIndex(midpoint.subtract(offset)));
			assertEquals(lowerIndex + 1,
				InventoryWheelAccelerationScale.nearestIndex(midpoint.add(offset)));
		}
	}
}
