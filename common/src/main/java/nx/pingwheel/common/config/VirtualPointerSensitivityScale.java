package nx.pingwheel.common.config;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.util.List;

/**
 * Virtual pointer sensitivity, inventory edge scrolling and wheel sensitivity
 * use the same slider stops. Each setting keeps its own value between stops.
 */
@NotNullByDefault
public final class VirtualPointerSensitivityScale {

	private static final @Unmodifiable List<BigDecimal> STOPS = List.of(
		new BigDecimal("0.05"), new BigDecimal("0.06"), new BigDecimal("0.07"),
		new BigDecimal("0.08"), new BigDecimal("0.09"), new BigDecimal("0.1"),
		new BigDecimal("0.12"), new BigDecimal("0.15"), new BigDecimal("0.18"),
		new BigDecimal("0.2"), new BigDecimal("0.25"), new BigDecimal("0.3"),
		new BigDecimal("0.35"), new BigDecimal("0.4"), new BigDecimal("0.45"),
		new BigDecimal("0.5"), new BigDecimal("0.55"), new BigDecimal("0.6"),
		new BigDecimal("0.65"), new BigDecimal("0.7"), new BigDecimal("0.75"),
		new BigDecimal("0.8"), new BigDecimal("0.85"), new BigDecimal("0.9"),
		new BigDecimal("0.95"), BigDecimal.ONE, new BigDecimal("1.05"),
		new BigDecimal("1.1"), new BigDecimal("1.2"), new BigDecimal("1.25"),
		new BigDecimal("1.4"), new BigDecimal("1.5"), new BigDecimal("1.75"),
		new BigDecimal("2"), new BigDecimal("2.5"), new BigDecimal("3"),
		new BigDecimal("3.5"), new BigDecimal("4"), new BigDecimal("4.5"),
		new BigDecimal("5"), new BigDecimal("6"), new BigDecimal("7"),
		new BigDecimal("8"), new BigDecimal("9"), new BigDecimal("10"),
		new BigDecimal("12"), new BigDecimal("14"), new BigDecimal("15"),
		new BigDecimal("16"), new BigDecimal("18"), new BigDecimal("20"));

	public static final int LAST_INDEX = STOPS.size() - 1;

	private VirtualPointerSensitivityScale() {}

	/** The stop at an ordered position; out-of-range positions saturate at the endpoints. */
	public static BigDecimal valueAt(int index) {
		return STOPS.get(Math.clamp(index, 0, LAST_INDEX));
	}

	/**
	 * The index of the exact nearest stop. Out-of-range values saturate at the
	 * endpoint indices, and an exact midpoint selects the higher stop.
	 */
	public static int nearestIndex(BigDecimal value) {
		BigDecimal minimum = STOPS.get(0);
		if (value.compareTo(minimum) <= 0) return 0;
		BigDecimal maximum = STOPS.get(LAST_INDEX);
		if (value.compareTo(maximum) >= 0) return LAST_INDEX;

		int low = 0;
		int high = LAST_INDEX;
		while (low <= high) {
			int middle = (low + high) >>> 1;
			int comparison = STOPS.get(middle).compareTo(value);
			if (comparison < 0) {
				low = middle + 1;
			} else if (comparison > 0) {
				high = middle - 1;
			} else {
				return middle;
			}
		}

		// low is the insertion point, so STOPS[high] < value < STOPS[low].
		BigDecimal lowerDistance = value.subtract(STOPS.get(high));
		BigDecimal upperDistance = STOPS.get(low).subtract(value);
		return lowerDistance.compareTo(upperDistance) < 0 ? high : low;
	}
}
