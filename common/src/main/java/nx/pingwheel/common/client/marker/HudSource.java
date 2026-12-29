package nx.pingwheel.common.client.marker;

import java.util.List;
import java.util.Objects;

import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.easteregg.EasterEgg.Frame;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/** One marker's own candidates. Only the ordinary HUD pass supplies an Easter egg, even without property rows. */
@NotNullByDefault
public record HudSource<T>(@NotNull MarkerId sourceId, int markerArgb, @NotNull @Unmodifiable List<@NotNull T> rows,
	@Nullable Frame easterEgg) {
	public HudSource(@NotNull MarkerId sourceId, int markerArgb, @NotNull List<@NotNull T> rows) {
		this(sourceId, markerArgb, rows, null);
	}

	public HudSource {
		Objects.requireNonNull(sourceId, "sourceId");
		rows = List.copyOf(rows);
	}
}
