package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import nx.pingwheel.common.easteregg.EasterEgg.Animation;
import nx.pingwheel.common.easteregg.EasterEgg.Frame;
import nx.pingwheel.common.render.EasterEggAnimation.Sample;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Deterministic cue timing and decoration checks without HUD drawing or copied tuning values. */
@NotNullByDefault
class EasterEggAnimationTest {
	private static final long DURATION = 4_000L;
	private static final @NotNull String SHIMMER_TEXT = "ABCDEFGHIJKLMNOPQRST";

	@Test
	void staticCueStaysUnchanged() {
		for (long elapsed : List.of(0L, DURATION / 2, DURATION - 1)) {
			@NotNull Sample sample = sample(Animation.STATIC, elapsed, "static");
			assertEquals("static", sample.fullText());
			assertEquals("static", sample.visibleText());
			assertFalse(sample.cursorVisible());
			assertEquals(1f, sample.scale());
			assertEquals(255, sample.alpha());
		}
	}

	@Test
	void typingKeepsWholeGraphemesAndSteadyOrdinarySpeed() {
		@NotNull String chinese = "\u6C49";
		@NotNull String accented = "e\u0301";
		@NotNull String surrogate = "\uD83D\uDE00";
		@NotNull String zwj = "\uD83D\uDC69\u200D\uD83D\uDCBB";
		@NotNull String full = chinese + accented + surrogate + zwj;
		@NotNull @Unmodifiable List<@NotNull String> expected = List.of("", chinese, chinese + accented,
			chinese + accented + surrogate, full, chinese + accented + surrogate, chinese + accented, chinese, "");
		@NotNull @Unmodifiable List<@NotNull Change> changes = typingChanges(full);
		assertEquals(expected, changes.stream().map(Change::visible).toList());
		assertTrue(sample(Animation.TYPING, DURATION - 1, full).visibleText().isEmpty(), "typing exits empty");
		assertTrue(2L * fullDwell(changes, 4) >= DURATION, "full text stays at least half");
		@NotNull @Unmodifiable List<@NotNull Change> ordinary = typingChanges("abcdefgh");
		assertSteady(ordinary, 0, 8, "entry");
		assertSteady(ordinary, 9, 16, "deletion");
	}

	@Test
	void typingNormalizesEllipsesWithSlowerDotsAndFastDeletion() {
		@NotNull @Unmodifiable List<@NotNull String> forms = List.of(
			"pre\u2026\u2026post", "pre\u2026post", "pre...post", "pre....post");
		for (@NotNull String form : forms) {
			@NotNull @Unmodifiable List<@NotNull Change> changes = typingChanges(form);
			assertEquals("pre...post", sample(Animation.TYPING, 0L, form).fullText());
			assertEquals(expectedPrefixes("pre...post"), changes.stream().map(Change::visible).toList());
		}
		@NotNull @Unmodifiable List<@NotNull Change> single = typingChanges("v1.2");
		assertEquals("v1.2", sample(Animation.TYPING, 0L, "v1.2").fullText());
		assertEquals(expectedPrefixes("v1.2"), single.stream().map(Change::visible).toList());
		assertSteady(single, 0, 4, "ordinary period");
		@NotNull @Unmodifiable List<@NotNull Change> dotted = typingChanges("a...");
		long ordinaryEntry = single.get(2).elapsed() - single.get(1).elapsed();
		for (int i = 2; i <= 4; i++) {
			assertTrue(dotted.get(i).elapsed() - dotted.get(i - 1).elapsed() > ordinaryEntry, "slow dots");
		}
		long ordinaryExit = single.get(6).elapsed() - single.get(5).elapsed();
		assertSteady(dotted, 5, 8, "ellipsis deletion");
		for (int i = 6; i <= 8; i++) {
			assertTrue(Math.abs(dotted.get(i).elapsed() - dotted.get(i - 1).elapsed() - ordinaryExit) <= 1L,
				"deleting a dot takes as long as deleting a letter");
		}
	}

	@Test
	void aFormattingCodeEntersAndLeavesWithItsCharacter() {
		assertEquals(List.of("", "A", "A§cB", "A", ""),
			typingChanges("A§cB").stream().map(Change::visible).toList());
	}

	@Test
	void longTranslationAcceleratesAndKeepsHalfForReading() {
		@NotNull String shortText = "ab";
		@NotNull String longText = "a".repeat(240);
		@NotNull @Unmodifiable List<@NotNull Change> shortChanges = typingChanges(shortText);
		@NotNull @Unmodifiable List<@NotNull Change> longChanges = typingChanges(longText);
		long shortSpan = shortChanges.get(shortText.length()).elapsed() - shortChanges.get(1).elapsed();
		long longSpan = longChanges.get(longText.length()).elapsed() - longChanges.get(1).elapsed();
		assertTrue(longSpan * (shortText.length() - 1L) < shortSpan * (longText.length() - 1L),
			"long text advances faster per grapheme");
		assertTrue(2L * fullDwell(longChanges, longText.length()) >= DURATION,
			"full long text stays at least half");
	}

	@Test
	void cursorPhaseSurvivesTimeJumpsAndTextSwitches() {
		@NotNull @Unmodifiable List<@NotNull Change> changes = typingChanges("hello");
		long firstFull = changes.get(5).elapsed(), lastFull = changes.get(6).elapsed() - 1L;
		long on = -1L, off = -1L;
		for (long elapsed = firstFull; elapsed <= lastFull; elapsed++) {
			boolean visible = sample(Animation.TYPING, elapsed, "hello").cursorVisible();
			if (visible && on < 0) on = elapsed;
			if (!visible && off < 0) off = elapsed;
		}
		assertTrue(on >= 0 && off >= 0, "full dwell exposes both cursor phases");
		assertFalse(sample(Animation.TYPING, firstFull - 1, "hello").cursorVisible());
		assertFalse(sample(Animation.TYPING, DURATION - 1, "hello").cursorVisible());
		assertTrue(sample(Animation.TYPING, on, "hello").cursorVisible(), "time jump keeps phase");
		assertFalse(sample(Animation.TYPING, off, "hello").cursorVisible());
		assertTrue(sample(Animation.TYPING, on, "world").cursorVisible());
		assertFalse(sample(Animation.TYPING, off, "world").cursorVisible());
	}

	@ParameterizedTest
	@EnumSource(value = Animation.class, names = {"POP", "SHIMMER"})
	void animatedPresetsFadeAtEndsAndKeepBoundedPositiveScale(@NotNull Animation animation) {
		assertEquals(0, sample(animation, 0L, "animated").alpha());
		assertEquals(255, sample(animation, DURATION / 2, "animated").alpha());
		assertEquals("animated", sample(animation, DURATION / 2, "animated").visibleText());
		@NotNull Sample end = sample(animation, DURATION - 1, "animated");
		assertEquals(0, end.alpha());
		assertTrue(end.scale() > 0f && end.scale() <= 1f);
		for (long elapsed = 0L; elapsed < DURATION; elapsed += 25L) {
			@NotNull Sample current = sample(animation, elapsed, "animated");
			assertTrue(current.alpha() >= 0 && current.alpha() <= 255, "alpha range at " + elapsed);
			assertTrue(current.scale() > 0f && current.scale() <= 1f, "scale range at " + elapsed);
		}
	}

	@Test
	void shimmerPeaksOnTheFirstCharacterAsSoonAsTheFadeCompletes() {
		long opaqueAt = 0L;
		for (; opaqueAt < DURATION; opaqueAt++) {
			@NotNull Sample sample = sample(Animation.SHIMMER, opaqueAt, SHIMMER_TEXT);
			if (sample.alpha() == 255) break;
			assertTrue(glyphs(sample, SHIMMER_TEXT).stream().allMatch((@NotNull Glyph glyph) -> glyph.style().getColor() == null),
				"no highlight during fade-in at " + opaqueAt);
		}
		assertTrue(opaqueAt < DURATION, "fade-in reaches full opacity");
		@NotNull @Unmodifiable List<@NotNull Integer> glow = glowAt(opaqueAt);
		assertTrue(glow.getFirst() > 0, "first colorable leading character is immediately gold");
		assertEquals(Collections.max(glow), glow.getFirst(), "leading character is the strongest gold");
	}

	@Test
	void shimmerLeavesALongerFadingTrailBehindThePeakAndRepeats() {
		long middleAt = -1L;
		int peak = SHIMMER_TEXT.length() / 2;
		int strongest = 0;
		for (long elapsed = 0L; elapsed < DURATION; elapsed++) {
			@NotNull @Unmodifiable List<@NotNull Integer> glow = glowAt(elapsed);
			if (glow.get(peak) > strongest) {
				strongest = glow.get(peak);
				middleAt = elapsed;
			} else if (strongest > 0 && glow.get(peak) == 0) break;
		}
		assertTrue(middleAt >= 0L, "sweep peak crosses the middle of the text");
		@NotNull @Unmodifiable List<@NotNull Integer> glow = glowAt(middleAt);
		assertEquals(Collections.max(glow), glow.get(peak));
		assertEquals(0, glow.getLast(), "distant leading edge stays untinted");
		boolean longerTail = false;
		for (int distance = 1; peak + distance < glow.size(); distance++) {
			int left = glow.get(peak - distance), right = glow.get(peak + distance);
			if (left == 0 && right == 0) break;
			assertTrue(left < glow.get(peak - distance + 1), "the trail fades away from the peak");
			assertTrue(left > right, "equal distance is heavier on the trailing left at " + distance);
			longerTail |= right == 0;
		}
		assertTrue(longerTail, "the trail reaches farther than the front");
		long repeatAt = middleAt + 1;
		while (repeatAt < DURATION && glowAt(repeatAt).getFirst() == 0) repeatAt++;
		assertTrue(repeatAt < DURATION, "the sweep repeats from the leading character");
		assertEquals(glow, glowAt(middleAt), "jumping back restores the same highlight");
	}

	@Test
	void shimmerDecorationKeepsStylesAndRepeatedAcceptsDoNotAccumulate() {
		@NotNull Style colored = Style.EMPTY.withColor(0x123456).withBold(true).withItalic(true);
		@NotNull Style flags = Style.EMPTY.withItalic(true).withUnderlined(true)
			.withStrikethrough(true).withObfuscated(true);
		@NotNull FormattedCharSequence source = FormattedCharSequence.composite(List.of(
			FormattedCharSequence.forward("A", colored), FormattedCharSequence.forward("B", flags)));
		@NotNull @Unmodifiable List<@NotNull Glyph> original = glyphs(source, Integer.MAX_VALUE);
		@NotNull FormattedCharSequence decorated = sample(Animation.SHIMMER, 0L, "AB").decorate(source);
		@NotNull @Unmodifiable List<@NotNull Glyph> first = glyphs(decorated, Integer.MAX_VALUE);
		for (long elapsed = 1L; first.getLast().style().getColor() == null && elapsed < DURATION; elapsed++) {
			decorated = sample(Animation.SHIMMER, elapsed, "AB").decorate(source);
			first = glyphs(decorated, Integer.MAX_VALUE);
		}
		assertTrue(first.getLast().style().getColor() != null, "shimmer actually reaches the uncolored character");
		assertEquals(2, first.size());
		assertEquals((int) 'A', first.getFirst().codePoint());
		assertEquals(colored.getColor(), first.getFirst().style().getColor(), "explicit color is kept");
		assertTrue(first.getFirst().style().isBold() && first.getFirst().style().isItalic());
		assertEquals((int) 'B', first.getLast().codePoint());
		assertTrue(first.getLast().style().isItalic() && first.getLast().style().isUnderlined()
			&& first.getLast().style().isStrikethrough() && first.getLast().style().isObfuscated());
		assertEquals(first, glyphs(decorated, Integer.MAX_VALUE), "repeated accept is stable");
		assertEquals(first.subList(0, 1), glyphs(decorated, 1), "early stop leaves no state");
		assertEquals(first, glyphs(decorated, Integer.MAX_VALUE), "accept after early stop matches");
		assertEquals(original, glyphs(source, Integer.MAX_VALUE), "source sequence is not polluted");
	}

	private static @NotNull Sample sample(@NotNull Animation animation, long elapsed, @NotNull String localized) {
		return EasterEggAnimation.sample(new Frame("test.easter_egg", false, false, animation, elapsed, DURATION), localized);
	}

	private static @NotNull @Unmodifiable List<@NotNull Change> typingChanges(@NotNull String localized) {
		@NotNull List<@NotNull Change> changes = new ArrayList<>();
		@NotNull String previous = sample(Animation.TYPING, 0L, localized).visibleText();
		changes.add(new Change(0L, previous));
		for (long elapsed = 1L; elapsed < DURATION; elapsed++) {
			@NotNull String visible = sample(Animation.TYPING, elapsed, localized).visibleText();
			if (visible.equals(previous)) continue;
			changes.add(new Change(elapsed, visible));
			previous = visible;
		}
		return List.copyOf(changes);
	}

	private static void assertSteady(@NotNull @Unmodifiable List<@NotNull Change> changes, int from, int to, @NotNull String label) {
		long expected = changes.get(from + 1).elapsed() - changes.get(from).elapsed();
		assertTrue(expected > 0L, label + ": time advances");
		for (int i = from + 2; i <= to; i++) {
			assertTrue(Math.abs(changes.get(i).elapsed() - changes.get(i - 1).elapsed() - expected) <= 1L, label + " steady");
		}
	}

	private static long fullDwell(@NotNull @Unmodifiable List<@NotNull Change> changes, int graphemes) {
		return changes.get(graphemes + 1).elapsed() - changes.get(graphemes).elapsed();
	}

	private static @NotNull @Unmodifiable List<@NotNull String> expectedPrefixes(@NotNull String fullText) {
		@NotNull List<@NotNull String> states = new ArrayList<>();
		for (int end = 0; end <= fullText.length(); end++) states.add(fullText.substring(0, end));
		for (int end = fullText.length() - 1; end >= 0; end--) states.add(fullText.substring(0, end));
		return List.copyOf(states);
	}

	private static @NotNull @Unmodifiable List<@NotNull Glyph> glyphs(@NotNull FormattedCharSequence text, int limit) {
		@NotNull List<@NotNull Glyph> result = new ArrayList<>();
		text.accept((int index, @NotNull Style style, int codePoint) -> {
			result.add(new Glyph(codePoint, style));
			return result.size() < limit;
		});
		return List.copyOf(result);
	}

	private static @NotNull @Unmodifiable List<@NotNull Glyph> glyphs(@NotNull Sample sample, @NotNull String text) {
		return glyphs(sample.decorate(FormattedCharSequence.forward(text, Style.EMPTY)), Integer.MAX_VALUE);
	}

	private static @NotNull @Unmodifiable List<@NotNull Integer> glowAt(long elapsed) {
		@NotNull Sample sample = sample(Animation.SHIMMER, elapsed, SHIMMER_TEXT);
		return glyphs(sample, SHIMMER_TEXT).stream().map((@NotNull Glyph glyph) -> {
			@Nullable TextColor color = glyph.style().getColor();
			return color == null ? 0 : ((color.getValue() >> 16) & 0xFF) - (color.getValue() & 0xFF);
		}).toList();
	}

	@NotNullByDefault
	private record Change(long elapsed, @NotNull String visible) {}

	@NotNullByDefault
	private record Glyph(int codePoint, @NotNull Style style) {}
}
