package nx.pingwheel.common.easteregg;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/** Server-selected script identity. Only the stable ID travels on the wire. */
@NotNullByDefault
public enum EasterEgg {
	NONE(0, 0L),
	NEW_YEAR_EARLY(1,
		cue(0, "greeting", Animation.POP),
		cue(3_000, "early", Animation.TYPING),
		cue(8_000, "bye", Animation.TYPING)),
	NEW_YEAR(2,
		cue(0, "greeting", Animation.POP),
		cue(3_000, "right_time", Animation.TYPING),
		cue(5_000, "celebration", Animation.SHIMMER, true)),
	NEW_YEAR_LATE(3,
		cue(0, "greeting", Animation.POP),
		cue(3_000, "late", Animation.TYPING),
		cue(5_000, "wish", Animation.SHIMMER)),
	UNDEFINED(4,
		cue(0, "undefined", Animation.POP),
		cue(3_000, "out_of_ideas", Animation.TYPING)),
	RICKROLL(5, 8_000L,
		cue(0, "rickroll", Animation.SHIMMER),
		cue(4_000, "doing_my_job", Animation.TYPING));

	private static final @NotNull @Unmodifiable Map<@NotNull Integer, @NotNull EasterEgg> BY_WIRE_ID =
		Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(EasterEgg::wireId, Function.identity()));

	private final int wireId;
	private final long durationMillis;
	private final @NotNull @Unmodifiable List<@NotNull Cue> script;

	EasterEgg(int wireId, @NotNull Cue @NotNull ... script) {
		this(wireId, 10_000L, script);
	}

	EasterEgg(int wireId, long durationMillis, @NotNull Cue @NotNull ... script) {
		this.wireId = wireId;
		this.durationMillis = durationMillis;
		this.script = List.of(script);
	}

	public int wireId() {
		return wireId;
	}

	/** Returns the full playback duration of this script in milliseconds. */
	public long durationMillis() {
		return durationMillis;
	}

	/** Minimum marker lifetime in server ticks, including any partial final tick. */
	public long durationTicks() {
		return Math.ceilDiv(durationMillis, 50L);
	}

	public static @NotNull EasterEgg fromWireId(int wireId) {
		@Nullable EasterEgg egg = BY_WIRE_ID.get(wireId);
		if (egg == null) throw new IllegalArgumentException("Unknown Easter egg wire id: " + wireId);
		return egg;
	}

	/** Returns the active cue snapshot for this instant without advancing or caching playback state. */
	public @Nullable Frame frameAt(long elapsedMillis) {
		if (elapsedMillis < 0 || elapsedMillis >= durationMillis) return null;
		for (int i = script.size() - 1; i >= 0; i--) {
			@NotNull Cue cue = script.get(i);
			if (elapsedMillis < cue.startMillis()) continue;
			long endMillis = i + 1 < script.size() ? script.get(i + 1).startMillis() : durationMillis;
			return cue.frameAt(elapsedMillis, endMillis);
		}
		return null;
	}

	@NotNullByDefault
	public enum Animation {
		STATIC,
		TYPING,
		POP,
		SHIMMER
	}

	@NotNullByDefault
	public record Frame(@NotNull String translationKey, boolean fireworks, boolean replacesInfo,
		@NotNull Animation animation, long elapsedMillis, long durationMillis) {
		public Frame {
			Objects.requireNonNull(translationKey, "translationKey");
			Objects.requireNonNull(animation, "animation");
		}

		/** A fixed label has no animation timeline. */
		public Frame(@NotNull String translationKey, boolean fireworks, boolean replacesInfo) {
			this(translationKey, fireworks, replacesInfo, Animation.STATIC, 0L, 0L);
		}
	}

	@NotNullByDefault
	private record Cue(long startMillis, @NotNull String translationKey, boolean fireworks, boolean replacesInfo,
		@NotNull Animation animation) {
		private Cue {
			Objects.requireNonNull(translationKey, "translationKey");
			Objects.requireNonNull(animation, "animation");
		}

		@NotNull Frame frameAt(long elapsedMillis, long endMillis) {
			return new Frame(translationKey, fireworks, replacesInfo, animation,
				elapsedMillis - startMillis, endMillis - startMillis);
		}
	}

	private static @NotNull Cue cue(long startMillis, @NotNull String suffix, @NotNull Animation animation) {
		return cue(startMillis, suffix, animation, false);
	}

	private static @NotNull Cue cue(long startMillis, @NotNull String suffix, @NotNull Animation animation,
		boolean fireworks) {
		return new Cue(startMillis, "easter_egg.pingforit." + suffix, fireworks, false, animation);
	}
}
