package nx.pingwheel.common.easteregg;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntUnaryOperator;

import nx.pingwheel.common.config.EasterEggFrequency;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/** One frequency roll per accepted ping, followed on a hit by a server-local seasonal choice. */
@NotNullByDefault
public final class EasterEggSelector {
	private static final @NotNull @Unmodifiable List<@NotNull EasterEgg> EARLY = List.of(EasterEgg.NEW_YEAR_EARLY);
	private static final @NotNull @Unmodifiable List<@NotNull EasterEgg> NEW_YEAR = List.of(EasterEgg.NEW_YEAR);
	private static final @NotNull @Unmodifiable List<@NotNull EasterEgg> LATE = List.of(EasterEgg.NEW_YEAR_LATE);
	private static final @NotNull @Unmodifiable List<@NotNull EasterEgg> OTHER =
		List.of(EasterEgg.UNDEFINED, EasterEgg.RICKROLL);

	private EasterEggSelector() {}

	public static @NotNull EasterEgg draw(@NotNull EasterEggFrequency frequency) {
		return draw(frequency, Clock.systemDefaultZone(), ThreadLocalRandom.current()::nextInt);
	}

	static @NotNull EasterEgg draw(@NotNull EasterEggFrequency frequency, @NotNull Clock clock,
		@NotNull IntUnaryOperator nextInt) {
		int chance = frequency.chancePerTenThousand();
		if (chance == 0 || nextInt.applyAsInt(10_000) >= chance) return EasterEgg.NONE;

		@NotNull @Unmodifiable List<@NotNull EasterEgg> variants = groupAt(LocalDateTime.now(clock));
		return variants.size() == 1 ? variants.getFirst() : variants.get(nextInt.applyAsInt(variants.size()));
	}

	private static @NotNull @Unmodifiable List<@NotNull EasterEgg> groupAt(@NotNull LocalDateTime time) {
		int day = time.getDayOfMonth();
		if (time.getMonth() == Month.DECEMBER && day >= 29) {
			return day == 31 && time.getHour() >= 18 ? NEW_YEAR : EARLY;
		}
		if (time.getMonth() == Month.JANUARY && day < 6) {
			return day == 1 || day == 2 && time.getHour() < 4 ? NEW_YEAR : LATE;
		}
		return OTHER;
	}
}
