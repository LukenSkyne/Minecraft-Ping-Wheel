package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/** Only opacity transitions here. The session and layout own every row position and scale. */
@NotNullByDefault
final class SpatialInventoryMotion {
	@NotNullByDefault
	record Thumb(double offset, double length) {}
	@NotNullByDefault
	record Opacity(double foreground, double background) {}
	@NotNullByDefault
	record Frame(@Nullable Thumb thumb, double selectedCoverage, @NotNull @Unmodifiable Map<@NotNull String, @NotNull Opacity> rows) {
		private static final @NotNull Opacity PLAIN = new Opacity(1, 0);

		@NotNull Opacity opacity(@NotNull String key, boolean selected) {
			@Nullable Opacity sampled = rows.get(key);
			return sampled != null ? sampled : selected ? new Opacity(1, selectedCoverage) : PLAIN;
		}
	}

	private final @NotNull SpatialOverlayTransitions<@NotNull String, @NotNull Boolean> overlays;
	private final @NotNull SpatialOverlayTransitions<@NotNull String, @NotNull Boolean> selection;
	private @Nullable String owner;
	private boolean free;
	private double windowStart;
	private @Nullable String menu;
	/** Rows hidden by the menu, then only those still fading back in. */
	private @NotNull @Unmodifiable Map<@NotNull String, @NotNull Opacity> hiddenRows = Map.of();

	SpatialInventoryMotion(long duration, int capacity) {
		overlays = new SpatialOverlayTransitions<>(duration, capacity, 1.0);
		selection = new SpatialOverlayTransitions<>(duration, 1, 1.0);
	}

	void clear() {
		owner = null;
		menu = null;
		hiddenRows = Map.of();
		overlays.clear();
		selection.clear();
	}

	@NotNull Frame sample(@NotNull SpatialInventoryView view, @NotNull SpatialInventoryLayout layout,
		double selectedCoverage, long now, boolean reduceMotion) {
		boolean snap = reduceMotion || !view.listKey().equals(owner) || free != view.free();
		if (snap || view.free() && windowStart != layout.windowStart()) clear();
		owner = view.listKey();
		free = view.free();
		if (free) {
			windowStart = layout.windowStart();
		} else {
			// A single stationary overlay changes emphasis. Changing keys or scrolling must
			// neither move its old fill with a row nor restart the panel's appearance fade.
			SpatialOverlayTransitions.@NotNull Target<@NotNull String, @NotNull Boolean> target =
				new SpatialOverlayTransitions.Target<>(view.listKey(), 0, 0, 1, 1, 0, 0, true, null, selectedCoverage);
			selectedCoverage = selection.update(List.of(target), now, snap).getFirst().backgroundAlpha();
		}
		return new Frame(free ? thumb(view, layout) : null, selectedCoverage,
			sampleRows(view, layout, selectedCoverage, now, reduceMotion));
	}

	private @NotNull @Unmodifiable Map<@NotNull String, @NotNull Opacity> sampleRows(@NotNull SpatialInventoryView view,
		@NotNull SpatialInventoryLayout layout, double selectedCoverage, long now, boolean reduceMotion) {
		@Nullable String retained = view.retainedRowKey();
		if (reduceMotion) return Map.of();
		if (retained != null) {
			if (!retained.equals(menu)) {
				// A second menu may open while the previous menu's siblings are still fading in.
				menu = retained;
				@NotNull Map<@NotNull String, @NotNull Opacity> hidden = new HashMap<>();
				@NotNull List<SpatialOverlayTransitions.@NotNull Target<@NotNull String, @NotNull Boolean>> seed = new ArrayList<>();
				for (int index = layout.first(); index < layout.endExclusive(); index++) {
					@NotNull String key = view.rows().get(index).key();
					if (key.equals(retained)) continue;
					@NotNull Opacity shown = hiddenRows.getOrDefault(key, Frame.PLAIN);
					hidden.put(key, shown);
					seed.add(new SpatialOverlayTransitions.Target<>(key, 0, 0, 1, shown.foreground(), 0, 0, false, null, 0));
				}
				hiddenRows = Map.copyOf(hidden);
				overlays.update(seed, now, true);
				overlays.update(List.of(), now, false);
			}
			return Map.of();
		}
		menu = null;
		if (hiddenRows.isEmpty()) return Map.of();
		@NotNull List<SpatialOverlayTransitions.@NotNull Target<@NotNull String, @NotNull Boolean>> targets = new ArrayList<>();
		for (int index = layout.first(); index < layout.endExclusive(); index++) {
			@NotNull String key = view.rows().get(index).key();
			// A newly mapped selection must not inherit a returning sibling's invisibility.
			if (!free && index == view.selectedIndex()) continue;
			if (hiddenRows.containsKey(key)) targets.add(new SpatialOverlayTransitions.Target<>(key,
				0, 0, 1, 1, 0, 0, index == view.selectedIndex(), null, 0));
		}
		@NotNull Map<@NotNull String, @NotNull Opacity> rows = new HashMap<>();
		for (SpatialOverlayTransitions.@NotNull State<@NotNull String, @NotNull Boolean> state : overlays.update(targets, now, false)) {
			if (!state.present() || state.alpha() >= 1.0) continue;
			rows.put(state.key(), new Opacity(state.alpha(), state.data() ? selectedCoverage : 0.0));
		}
		if (rows.isEmpty()) overlays.clear();
		hiddenRows = Map.copyOf(rows);
		return hiddenRows;
	}

	private static @Nullable Thumb thumb(@NotNull SpatialInventoryView view, @NotNull SpatialInventoryLayout layout) {
		int total = view.rows().size(), count = layout.count();
		if (view.retainedRowKey() != null || count <= 0 || total <= count) return null;
		double track = count * layout.rowHeight();
		double length = Math.min(track, Math.max(10.0, track * count / total));
		return new Thumb((track - length) * layout.windowStart() / (total - count), length);
	}
}
