package nx.pingwheel.common.easteregg;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@NotNullByDefault
class EasterEggTest {
	@ParameterizedTest
	@CsvSource({"0, NONE", "1, NEW_YEAR_EARLY", "2, NEW_YEAR", "3, NEW_YEAR_LATE", "4, UNDEFINED", "5, RICKROLL"})
	void stableWireIdsIdentifyScripts(int wireId, @NotNull EasterEgg script) {
		assertEquals(wireId, script.wireId());
		assertEquals(script, EasterEgg.fromWireId(wireId));
	}

	@ParameterizedTest
	@ValueSource(ints = {-1, 6, 7, 127, 128, 255, 256, Integer.MAX_VALUE})
	void unknownWireIdsAreRejected(int wireId) {
		assertThrows(IllegalArgumentException.class, () -> EasterEgg.fromWireId(wireId));
	}

	@ParameterizedTest
	@CsvSource({
		"NEW_YEAR_EARLY, 0,    3000,  greeting,     false, POP",
		"NEW_YEAR_EARLY, 3000, 8000,  early,        false, TYPING",
		"NEW_YEAR_EARLY, 8000, 10000, bye,          false, TYPING",
		"NEW_YEAR,       0,    3000,  greeting,     false, POP",
		"NEW_YEAR,       3000, 5000,  right_time,   false, TYPING",
		"NEW_YEAR,       5000, 10000, celebration,  true,  SHIMMER",
		"NEW_YEAR_LATE,  0,    3000,  greeting,     false, POP",
		"NEW_YEAR_LATE,  3000, 5000,  late,         false, TYPING",
		"NEW_YEAR_LATE,  5000, 10000, wish,         false, SHIMMER",
		"UNDEFINED,      0,    3000,  undefined,    false, POP",
		"UNDEFINED,      3000, 10000, out_of_ideas, false, TYPING",
		"RICKROLL,       0,    4000,  rickroll,     false, SHIMMER",
		"RICKROLL,       4000, 8000,  doing_my_job, false, TYPING"
	})
	void eachCueIsActiveUntilTheNextBoundaryWithoutReplacingInfo(@NotNull EasterEgg script, long start,
		long end, @NotNull String suffix, boolean fireworks, EasterEgg.@NotNull Animation animation) {
		long durationMillis = end - start;
		@NotNull String translationKey = "easter_egg.pingforit." + suffix;
		EasterEgg.@NotNull Frame expectedAtStart = new EasterEgg.Frame(translationKey, fireworks, false,
			animation, 0L, durationMillis);
		EasterEgg.@NotNull Frame expectedBeforeEnd = new EasterEgg.Frame(translationKey, fireworks, false,
			animation, durationMillis - 1L, durationMillis);
		assertEquals(expectedAtStart, script.frameAt(start));
		assertEquals(expectedBeforeEnd, script.frameAt(end - 1L));
	}

	@Test
	void noFrameBeforeArrivalAtTheScriptEndOrForAMiss() {
		for (@NotNull EasterEgg script : EasterEgg.values()) {
			assertNull(script.frameAt(-1));
			assertNull(script.frameAt(10_000));
			assertNull(script.frameAt(Long.MAX_VALUE));
		}
		assertNull(EasterEgg.RICKROLL.frameAt(8_000));
		assertNull(EasterEgg.RICKROLL.frameAt(9_999));
		assertNull(EasterEgg.NONE.frameAt(0));
		assertNull(EasterEgg.NONE.frameAt(8_000));
		assertNull(EasterEgg.NONE.frameAt(9_999));
	}
}
