package nx.pingwheel.common.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

/**
 * The wheel acceleration slider runs from Off to 300%, with 100% in the middle.
 * The handle follows the nearest stop while the setting keeps the exact percentage.
 */
@NotNullByDefault
public final class InventoryWheelAccelerationScale {

	private static final @NotNull @Unmodifiable List<@NotNull BigDecimal> STOPS = List.of(
		new BigDecimal("0"), new BigDecimal("5"), new BigDecimal("10"), new BigDecimal("15"),
		new BigDecimal("20"), new BigDecimal("25"), new BigDecimal("30"), new BigDecimal("35"),
		new BigDecimal("40"), new BigDecimal("45"), new BigDecimal("50"), new BigDecimal("55"),
		new BigDecimal("60"), new BigDecimal("65"), new BigDecimal("70"), new BigDecimal("75"),
		new BigDecimal("80"), new BigDecimal("85"), new BigDecimal("90"), new BigDecimal("95"),
		new BigDecimal("100"), new BigDecimal("110"), new BigDecimal("120"), new BigDecimal("130"),
		new BigDecimal("140"), new BigDecimal("150"), new BigDecimal("160"), new BigDecimal("170"),
		new BigDecimal("180"), new BigDecimal("190"), new BigDecimal("200"), new BigDecimal("210"),
		new BigDecimal("220"), new BigDecimal("230"), new BigDecimal("240"), new BigDecimal("250"),
		new BigDecimal("260"), new BigDecimal("270"), new BigDecimal("280"), new BigDecimal("290"),
		new BigDecimal("300"));

	public static final int LAST_INDEX = STOPS.size() - 1;

	private InventoryWheelAccelerationScale() {}

	/** Returns the percentage at this index or the nearest endpoint if the index is out of range. */
	public static @NotNull BigDecimal valueAt(int index) {
		return STOPS.get(Math.clamp(index, 0, LAST_INDEX));
	}

	/**
	 * Returns the index of the nearest stop. Out-of-range values saturate at
	 * the endpoint indices, and an exact midpoint selects the higher stop.
	 */
	public static int nearestIndex(@NotNull BigDecimal value) {
		int index = Collections.binarySearch(STOPS, value);
		if (index >= 0) return index;
		int upper = -index - 1;
		if (upper == 0) return 0;
		if (upper > LAST_INDEX) return LAST_INDEX;
		int lower = upper - 1;
		// Compare against the midpoint. Subtracting a value such as 1E-2147483647
		// from a whole percentage would require billions of digits.
		@NotNull BigDecimal midpoint = STOPS.get(lower).add(STOPS.get(upper)).divide(BigDecimal.TWO);
		return value.compareTo(midpoint) < 0 ? lower : upper;
	}
}
