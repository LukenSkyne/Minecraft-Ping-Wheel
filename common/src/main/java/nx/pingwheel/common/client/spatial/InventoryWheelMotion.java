package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayDeque;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/** Integrates the acceleration curve over raw wheel travel, not over callback count. */
@NotNullByDefault
final class InventoryWheelMotion {
	private static final int WINDOW_MILLIS = 120;
	private static final int WHEEL_DELTA = 120; // Windows wheel units per notch, independent of the time window.
	private static final @NotNull BigDecimal TICKS_PER_STEP = BigDecimal.valueOf(WHEEL_DELTA);
	// Keep every integer exact and adjacent tick positions distinguishable after division.
	private static final long MAX_TICKS = 1L << 52;
	private static final @NotNull BigDecimal SATURATION = BigDecimal.valueOf(5L * WHEEL_DELTA);
	private static final @NotNull BigDecimal TAIL_OFFSET = BigDecimal.valueOf(3L * WHEEL_DELTA);
	// Use 8 * WHEEL_DELTA² units per row so even the quadratic integral needs no division.
	private static final @NotNull BigDecimal UNITS_PER_TICK = BigDecimal.valueOf(8L * WHEEL_DELTA);
	static final @NotNull BigDecimal UNITS_PER_ROW = UNITS_PER_TICK.multiply(TICKS_PER_STEP);
	private static final @NotNull BigInteger RECURRING_FACTOR = BigInteger.valueOf(9);
	private static final int MAX_INPUT_SCALE = BigDecimal.valueOf(Double.MIN_VALUE).scale();

	@NotNullByDefault
	private record Sample(long millis, @NotNull BigDecimal ticks) {}

	/**
	 * Non-tick samples in the same millisecond can sum exactly in binary or in decimal.
	 * Keep both representations until the next input determines which sum is exact.
	 */
	@NotNullByDefault
	private record RawSum(@NotNull BigDecimal decimal, @NotNull BigDecimal binary,
		@NotNull BigDecimal delivered) {}

	private final @NotNull BigDecimal sensitivity;
	private final @NotNull BigDecimal acceleration;
	private final @NotNull ArrayDeque<@NotNull Sample> history = new ArrayDeque<>();
	private final int rowScale;
	private @NotNull BigDecimal recent = BigDecimal.ZERO;
	private @NotNull BigDecimal remainder = BigDecimal.ZERO;
	private @Nullable RawSum raw;
	private long lastMillis = Long.MIN_VALUE;
	private boolean positive;

	InventoryWheelMotion(@NotNull BigDecimal sensitivity, @NotNull BigDecimal percentage) {
		this.sensitivity = sensitivity;
		// An arbitrarily small hand-edited percentage can have an extreme decimal scale.
		acceleration = percentage.doubleValue() == 0 ? BigDecimal.ZERO : percentage.movePointLeft(2);
		// 8 * 120² = 2^9 * 5² * 3². Allow for a squared input, every digit of both
		// settings, and the nine decimal places needed to divide out the factors of 2 and 5.
		rowScale = 2 * MAX_INPUT_SCALE + acceleration.scale() + sensitivity.scale() + 9;
	}

	void reset() {
		endSample();
		history.clear();
		recent = BigDecimal.ZERO;
		lastMillis = Long.MIN_VALUE;
	}

	/** End the current group of callbacks while preserving recent travel for acceleration. */
	void endSample() {
		raw = null;
		remainder = BigDecimal.ZERO;
	}

	/** Zero means the native fraction cannot round-trip through whole Windows wheel units. */
	private static long nativeTicks(double magnitude) {
		long ticks = Math.round(magnitude * WHEEL_DELTA);
		return ticks > 0 && ticks <= MAX_TICKS && ticks / (double) WHEEL_DELTA == magnitude ? ticks : 0;
	}

	private @NotNull BigDecimal rawTicks(double magnitude, long nowMillis) {
		long ticks = nativeTicks(magnitude);
		if (ticks != 0) {
			raw = null;
			return BigDecimal.valueOf(ticks);
		}
		@NotNull BigDecimal amount = BigDecimal.valueOf(magnitude);
		// The constructor preserves the exact value received from the native input adapter.
		@NotNull BigDecimal bits = new BigDecimal(magnitude);
		if (raw != null && lastMillis == nowMillis) {
			@NotNull BigDecimal decimal = raw.decimal().add(amount);
			@NotNull BigDecimal binary = raw.binary().add(bits);
			double sum = binary.doubleValue();
			@NotNull BigDecimal total = Double.isFinite(sum) && new BigDecimal(sum).compareTo(binary) == 0
				? BigDecimal.valueOf(sum) : decimal;
			@NotNull BigDecimal delta = total.subtract(raw.delivered());
			// A change of representation must not swallow, reverse or inflate a sub-ulp nudge.
			if (delta.signum() > 0 && (delta.compareTo(amount) == 0 || total.doubleValue() != raw.delivered().doubleValue())) {
				raw = new RawSum(decimal, binary, total);
				return delta.multiply(TICKS_PER_STEP);
			}
		}
		raw = new RawSum(amount, bits, amount);
		return amount.multiply(TICKS_PER_STEP);
	}

	/** Deliver the difference between successive cumulative projections without storing the whole run. */
	private @NotNull BigDecimal project(@NotNull BigDecimal units) {
		// Only a factor of 9 can prevent exact division. A terminating increment leaves the
		// remainder unchanged, so ordinary deltas need no high-scale projection.
		if (units.unscaledValue().mod(RECURRING_FACTOR).signum() == 0) return units.divide(UNITS_PER_ROW);
		@NotNull BigDecimal pending = units.add(remainder);
		@NotNull BigDecimal rows = pending.divide(UNITS_PER_ROW, rowScale, RoundingMode.HALF_EVEN);
		remainder = pending.subtract(rows.multiply(UNITS_PER_ROW));
		return rows;
	}

	/** Return the finite double value of a single sample. */
	double displacement(double rows, long nowMillis) {
		return Math.clamp(exactDisplacement(rows, nowMillis).doubleValue(), -Double.MAX_VALUE, Double.MAX_VALUE);
	}

	/** Scale the exact integral before converting the accumulated motion to rows. */
	@NotNull BigDecimal exactDisplacement(double rows, long nowMillis) {
		return project(signedUnits(rows, nowMillis));
	}

	/** Full Mapping consumes the integral directly, before a recurring tick fraction is rounded. */
	@NotNull BigDecimal signedUnits(double rows, long nowMillis) {
		if (!Double.isFinite(rows) || rows == 0) return BigDecimal.ZERO;
		if (positive != (rows > 0) || nowMillis < lastMillis) reset();
		positive = rows > 0;
		@NotNull BigDecimal ticks = rawTicks(Math.abs(rows), nowMillis);
		lastMillis = nowMillis;
		@NotNull BigDecimal travel = ticks.multiply(UNITS_PER_TICK);
		if (acceleration.signum() != 0) {
			// The rewind check leaves nowMillis at or after every stored timestamp, but
			// a very large elapsed time can still wrap signed subtraction. Comparing
			// the difference as unsigned treats that wrapped age as expired.
			while (!history.isEmpty() && Long.compareUnsigned(nowMillis - history.getFirst().millis(), WINDOW_MILLIS) >= 0)
				recent = recent.subtract(history.removeFirst().ticks());

			@NotNull BigDecimal extra = recent.compareTo(SATURATION) >= 0 ? travel
				: integral(recent.add(ticks)).subtract(integral(recent));
			travel = travel.add(extra.multiply(acceleration));
			remember(nowMillis, ticks);
		}
		@NotNull BigDecimal scaled = travel.multiply(sensitivity);
		return rows < 0 ? scaled.negate() : scaled;
	}

	private void remember(long nowMillis, @NotNull BigDecimal ticks) {
		// At most one bucket per millisecond. Its excess beyond the linear tail can
		// never affect a later slope, and the whole bucket expires together.
		if (!history.isEmpty() && history.getLast().millis() == nowMillis) {
			@NotNull BigDecimal previous = history.removeLast().ticks();
			recent = recent.subtract(previous);
			ticks = ticks.add(previous);
		}
		ticks = ticks.min(SATURATION);
		history.addLast(new Sample(nowMillis, ticks));
		recent = recent.add(ticks);
	}

	private static @NotNull BigDecimal integral(@NotNull BigDecimal ticks) {
		if (ticks.compareTo(TICKS_PER_STEP) <= 0) return BigDecimal.ZERO;
		if (ticks.compareTo(SATURATION) >= 0) return ticks.subtract(TAIL_OFFSET).multiply(UNITS_PER_TICK);
		return ticks.subtract(TICKS_PER_STEP).pow(2);
	}
}
