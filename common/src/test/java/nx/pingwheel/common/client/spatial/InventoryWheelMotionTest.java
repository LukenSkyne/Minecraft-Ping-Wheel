package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NotNullByDefault
class InventoryWheelMotionTest {
	@ParameterizedTest
	@CsvSource({"0, 5", "100, 7", "300, 11"})
	void aFastBurstAndASingleCallbackAgreeWhileSpacedNotchesStayUnaccelerated(int percentage, int fastRows) {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.valueOf(percentage));
		assertEquals(fastRows, wheel.displacement(5, 0));
		double fast = 0;
		for (int i = 0; i < 5; i++) fast += wheel.displacement(-1, i * 29);
		assertEquals(-fastRows, fast);
		for (int i = 1; i <= 5; i++) assertEquals(-1, wheel.displacement(-1, 116 + i * 120));
	}

	@Test void sameMillisecondFractionsCrossBothBendsAsOneAndExpireTogether() {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.valueOf(100));
		assertEquals(0.5, wheel.displacement(0.5, 0));
		double split = 0;
		for (int i = 0; i < 600; i++) split += wheel.displacement(0.01, 1);
		assertEquals(9.5, split, 1e-12);
		assertEquals(2, wheel.displacement(1, 120), "the first half expired, not the six-row bucket");
		assertEquals(1.125, wheel.displacement(1, 121), "only the last notch remains");
	}

	@Test void aSlidingWindowExpiresOnlyOldRawAmountsEvenWhileTheWheelKeepsTurning() {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.valueOf(100));
		assertEquals(2.125, wheel.displacement(2, 0));
		assertEquals(3, wheel.displacement(2, 1));
		assertEquals(1.875, wheel.displacement(1, 119));
		assertEquals(1.625, wheel.displacement(1, 120));
		assertEquals(1.375, wheel.displacement(1, 121));
	}

	@ParameterizedTest @CsvSource({"20,8", "20,120", "1,8"})
	void nativeFractionsKeepTheirExactSensitivityAcrossAccelerationWindows(int ticks, int interval) {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(new BigDecimal("0.99999999999999999"), BigDecimal.valueOf(100));
		@NotNull BigDecimal total = BigDecimal.ZERO;
		for (int i = 0; i < 60 / ticks; i++) total = total.add(wheel.exactDisplacement(ticks / 120.0, i * interval));
		assertEquals(0, new BigDecimal("0.499999999999999995").compareTo(total), total.toString());
	}

	@Test void nativeTravelSurvivesExpiryButOnlyUnexpiredTicksAccelerateTheNextStep() {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.valueOf(100));
		@NotNull BigDecimal total = BigDecimal.ZERO;
		for (int i = 0; i < 3; i++) total = total.add(wheel.exactDisplacement(20 / 120.0, i * 8));
		// Only 40 ticks remain at 120 ms. Another 80 reach the first notch, so just the
		// following half step earns the extra 1/32 row. The final 40 ticks start cold.
		total = total.add(wheel.exactDisplacement(80 / 120.0, 120));
		total = total.add(wheel.exactDisplacement(0.5, 121));
		total = total.add(wheel.exactDisplacement(40 / 120.0, 241));
		assertEquals(0, new BigDecimal("2.03125").compareTo(total), total.toString());
	}

	@ParameterizedTest @CsvSource({"160,40,9,12.125", "640,80,0.75,5.75"})
	void sensitivityCanCancelRepeatingFractionsOnBothPartsOfTheAccelerationCurve(int ticks, int piece,
		@NotNull BigDecimal sensitivity, @NotNull BigDecimal expected) {
		// At 100%, 4/3 steps earn 1/72 extra on the curve. 16/3 steps earn 7/3 on the linear tail.
		for (int step : List.of(ticks, piece)) {
			@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(sensitivity, BigDecimal.valueOf(100));
			@NotNull BigDecimal actual = BigDecimal.ZERO;
			for (int i = 0; i < ticks / step; i++) actual = actual.add(wheel.exactDisplacement(step / 120.0, i * 8));
			assertEquals(0, expected.compareTo(actual), actual.toString());
		}
	}

	@Test void anOrdinaryNudgeBetweenNativeThirdsPreservesEveryDigitOfTheSensitivity() {
		@NotNull BigDecimal sensitivity = BigDecimal.ONE.add(BigDecimal.ONE.movePointLeft(45));
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(sensitivity, BigDecimal.ZERO);
		@NotNull BigDecimal first = wheel.exactDisplacement(40 / 120.0, 0);
		@NotNull BigDecimal nudge = wheel.exactDisplacement(1e-100, 0);
		assertEquals(0, sensitivity.movePointLeft(100).compareTo(nudge));
		@NotNull BigDecimal rest = wheel.exactDisplacement(80 / 120.0, 8);
		assertEquals(0, sensitivity.compareTo(first.add(rest)));
	}

	@Test void anOrdinaryNudgeAfterAnAcceleratedThirdIsNotRoundedToThePreviousProjection() {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.valueOf(3), BigDecimal.valueOf(100));
		wheel.exactDisplacement(160 / 120.0, 0);
		// At 4/3 steps the scaled slope is 3.25. The quadratic term is 3/8 of the squared nudge.
		@NotNull BigDecimal expected = new BigDecimal("3.25e-100").add(new BigDecimal("0.375e-200"));
		assertEquals(0, expected.compareTo(wheel.exactDisplacement(1e-100, 8)));
	}

	@ParameterizedTest @CsvSource({"0,0", "1,0", "2,0", "0,8", "1,8", "2,8"})
	void aSingleNeighborAmongNativeTicksStaysOnItsOwnSideOfTheTie(int changed, int interval) {
		for (double fraction : List.of(Math.nextDown(20 / 120.0), Math.nextUp(20 / 120.0))) {
			@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.ZERO);
			@NotNull BigDecimal total = BigDecimal.ZERO;
			for (int i = 0; i < 3; i++) total = total.add(wheel.exactDisplacement(i == changed ? fraction : 20 / 120.0, i * interval));
			assertEquals(Double.compare(fraction, 20 / 120.0), total.compareTo(BigDecimal.valueOf(0.5)), total.toString());
		}
	}

	@Test void anEndpointReversalOrRewindDiscardsThePreviousNativeFraction() {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.ZERO);
		@NotNull BigDecimal first = wheel.exactDisplacement(20 / 120.0, 0);
		wheel.endSample();
		assertEquals(0, first.compareTo(wheel.exactDisplacement(20 / 120.0, 8)));
		assertEquals(0, first.negate().compareTo(wheel.exactDisplacement(-20 / 120.0, 16)));
		assertEquals(0, first.negate().compareTo(wheel.exactDisplacement(-20 / 120.0, 0)));
	}

	@Test void reversalRewindAndAnOverflowingAgeEachStartAFreshBurst() {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.valueOf(300));
		assertEquals(11, wheel.displacement(5, 0));
		assertEquals(-1, wheel.displacement(-1, 0));
		assertEquals(-1, wheel.displacement(-1, Long.MIN_VALUE));
		assertEquals(-1, wheel.displacement(-1, Long.MAX_VALUE));
		assertEquals(-1.375, wheel.displacement(-1, Long.MAX_VALUE));
	}

	@Test void offGridSettingsScaleRawTravelOnceAndDoNotSwallowTinyDeltasOnTheLinearTail() {
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(new BigDecimal("1.1375"), new BigDecimal("37.5"));
		assertEquals(3.62578125, wheel.displacement(3, 0));
		wheel.displacement(2, 1);
		assertEquals(0, wheel.displacement(-0.0, 2));
		assertEquals(0, wheel.displacement(Double.NaN, 3));
		assertEquals(0, wheel.displacement(Double.NEGATIVE_INFINITY, 4));
		assertEquals(1.5640625e-30, wheel.displacement(1e-30, 5));
		assertEquals(-0.56875, wheel.displacement(-0.5, 6));
	}

	@Test void extremeAmountsSaturateOnlyAfterScalingAndCannotPoisonLaterSamples() {
		@NotNull InventoryWheelMotion scaled = new InventoryWheelMotion(new BigDecimal("0.05"), BigDecimal.valueOf(300));
		assertEquals(0.2, scaled.displacement(Double.MAX_VALUE, 0) / Double.MAX_VALUE, 1e-15);
		@NotNull InventoryWheelMotion wheel = new InventoryWheelMotion(BigDecimal.valueOf(20), BigDecimal.valueOf(300));
		assertEquals(-Double.MAX_VALUE, wheel.displacement(-Double.MAX_VALUE, 0));
		assertEquals(-80, wheel.displacement(-1, 1));
		assertEquals(20, wheel.displacement(1, 2));
	}
}
