package nx.pingwheel.common.render;

import java.util.Arrays;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import nx.pingwheel.common.easteregg.EasterEgg;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/** Cue-relative text only. The HUD reserves the full line independently of the sampled ink. */
@NotNullByDefault
final class EasterEggAnimation {
	private static final double NO_SWEEP = -1;

	private EasterEggAnimation() {}

	@NotNullByDefault
	record Sample(@NotNull String fullText, @NotNull String visibleText, boolean cursorVisible, float scale,
		int alpha, double sweep) {
		@NotNull FormattedCharSequence decorate(@NotNull FormattedCharSequence visual) {
			if (sweep == NO_SWEEP) return visual;

			// Count actual visual emissions, not UTF-16 offsets. Indices may restart in each styled run.
			int @NotNull [] length = {0};
			visual.accept((int index, @NotNull Style style, int codePoint) -> {
				length[0]++;
				return true;
			});
			double front = Math.clamp(length[0] * 0.12, 1.0, 3.0);
			double tail = Math.max(front * 2, 4.0);
			// Start on the first glyph and let the tail clear the last one before wrapping.
			double center = sweep * (length[0] - 1 + tail);
			return (@NotNull FormattedCharSink sink) -> {
				int @NotNull [] position = {0};
				return visual.accept((int index, @NotNull Style style, int codePoint) -> {
					double offset = position[0]++ - center;
					double span = offset < 0 ? tail : front;
					if (Math.abs(offset) < span && style.getColor() == null) {
						double glow = 1 - Math.abs(offset) / span;
						int green = 255 - (int) Math.round(52 * glow);
						int blue = 255 - (int) Math.round(177 * glow);
						style = style.withColor(0xFF0000 | green << 8 | blue);
					}
					return sink.accept(index, style, codePoint);
				});
			};
		}
	}

	static @NotNull Sample sample(EasterEgg.@NotNull Frame frame, @NotNull String localized) {
		long elapsed = frame.elapsedMillis(), duration = frame.durationMillis();
		return switch (frame.animation()) {
			case STATIC -> new Sample(localized, localized, false, 1, 255, NO_SWEEP);
			case TYPING -> TypingText.plan(localized).sample(elapsed, duration);
			case POP, SHIMMER -> animatedLine(localized, elapsed, duration, frame.animation() == EasterEgg.Animation.POP);
		};
	}

	private static @NotNull Sample animatedLine(@NotNull String text, long elapsed, long duration, boolean pop) {
		long fade = Math.clamp(duration / 5, 1L, 320L);
		long remaining = duration - 1 - elapsed;
		double t = Math.min(1, (double) Math.min(elapsed, remaining) / fade);
		int alpha = (int) Math.round(255 * t * t * (3 - 2 * t));
		double scale = 1, sweep = NO_SWEEP;
		if (pop) {
			if (elapsed < fade) {
				// Bounce inward from the layout boundary rather than overshooting it.
				double rebound = (1 - t) * Math.cos(Math.PI * t);
				scale = 1 - 0.72 * rebound * rebound;
			} else {
				long breathing = Math.min(elapsed, duration - fade) - fade;
				double breath = 0.985 + 0.015 * Math.cos(Math.TAU * breathing / 1_600);
				scale = breath * (1 - 0.65 * (1 - t) * (1 - t));
			}
		} else if (elapsed < fade) {
			// Rounding the fade can otherwise leave several fully opaque frames before the first highlight.
			alpha = Math.min(alpha, 254);
		} else {
			long period = Math.clamp(duration / 2 - fade, 1L, 850L);
			sweep = (double) ((elapsed - fade) % period) / period;
		}
		return new Sample(text, text, false, (float) scale, alpha, sweep);
	}

	/** Cache only string boundaries and natural typing times, never a clock, font or resource handle. */
	@NotNullByDefault
	private static final class TypingText {
		private static final @NotNull Pattern ELLIPSIS = Pattern.compile("……?|\\.{3,}");
		private static final @NotNull Pattern UNIT = Pattern.compile("(§.)|\\X");
		private static final @NotNull LinkedHashMap<@NotNull String, @NotNull TypingText> PLANS =
			new LinkedHashMap<>(16, 0.75f, true);

		private final @NotNull String text;
		private final int count;
		private final int @NotNull @Unmodifiable [] ends;
		private final long @NotNull @Unmodifiable [] millis;

		static synchronized @NotNull TypingText plan(@NotNull String localized) {
			if (localized.length() > 4_096) return new TypingText(localized);
			@NotNull TypingText plan = PLANS.computeIfAbsent(localized, TypingText::new);
			if (PLANS.size() > 16) PLANS.pollFirstEntry();
			return plan;
		}

		private TypingText(@NotNull String localized) {
			@NotNull Matcher ellipses = ELLIPSIS.matcher(localized);
			@NotNull StringBuilder normalized = new StringBuilder();
			@NotNull BitSet dots = new BitSet();
			while (ellipses.find()) {
				ellipses.appendReplacement(normalized, "...");
				dots.set(normalized.length() - 3, normalized.length());
			}
			text = ellipses.appendTail(normalized).toString();
			int @NotNull [] offsets = new int[text.length() + 1];
			long @NotNull [] times = new long[offsets.length];
			@NotNull Matcher unit = UNIT.matcher(text);
			int n = 0;
			while (unit.find()) {
				if (unit.start(1) >= 0) continue; // Reveal legacy formatting with the following grapheme.
				times[n + 1] = times[n] + (dots.get(unit.start()) ? 70 : 40);
				offsets[++n] = unit.end();
			}
			count = n;
			ends = offsets;
			millis = times;
		}

		@NotNull Sample sample(long elapsed, long duration) {
			if (count == 0) return new Sample(text, "", false, 1, 255, NO_SWEEP);
			long enter = Math.min(millis[count], Math.max(1L, (long) (duration * 0.32)));
			long exit = Math.min(23L * count, Math.max(1L, (long) (duration * 0.18)));
			long remaining = duration - 1 - elapsed;
			int shown;
			if (elapsed < enter) {
				long budget = (long) ((double) elapsed * millis[count] / enter);
				int hit = Arrays.binarySearch(millis, 0, count + 1, budget);
				shown = hit >= 0 ? hit : -hit - 2;
			} else if (remaining < exit) {
				shown = (int) ((double) remaining * count / exit);
			} else {
				boolean cursor = (elapsed - enter) / 360 % 2 == 0;
				return new Sample(text, text, cursor, 1, 255, NO_SWEEP);
			}
			return new Sample(text, text.substring(0, ends[shown]), false, 1, 255, NO_SWEEP);
		}
	}
}
