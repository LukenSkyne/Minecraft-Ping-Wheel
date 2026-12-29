package nx.pingwheel.common.marker;

import java.util.Objects;
import java.util.UUID;

import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEgg;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;

/**
 * An immutable, server-authoritative snapshot of a {@link ServerMarker} as it
 * is encoded for the wire.
 *
 * <p>The snapshot carries the marker id, the authoritative owner, the frozen
 * target identity, the resolved classification and selected presentation by
 * stable string id, the world-space anchor, the server-side lifetime ticks
 * and the frozen Easter egg. No colors, display names, channels, or other client-supplied
 * presentation data are carried: the receiving client resolves presentation
 * from {@code targetTypeId}/{@code pingTypeId} against its own catalogs.
 */
@NotNullByDefault
public record MarkerSnapshot(
	@NotNull MarkerId id,
	@NotNull UUID owner,
	@NotNull Target target,
	@NotNull TargetKey targetKey,
	@NotNull String targetTypeId,
	@NotNull String pingTypeId,
	@NotNull MarkerAnchor anchor,
	long arrivalTick,
	long expiresAtTick,
	@NotNull EasterEgg easterEgg
) {
	/** Trusted local/fixture compatibility, never used by the wire reader. */
	public MarkerSnapshot(@NotNull MarkerId id, @NotNull UUID owner, @NotNull Target target,
		@NotNull String targetTypeId, @NotNull String pingTypeId, @NotNull MarkerAnchor anchor,
		long arrivalTick, long expiresAtTick) {
		this(id, owner, target, TargetKey.from(target), targetTypeId, pingTypeId, anchor, arrivalTick, expiresAtTick);
	}

	public MarkerSnapshot(@NotNull MarkerId id, @NotNull UUID owner, @NotNull Target target, @NotNull TargetKey targetKey,
		@NotNull String targetTypeId, @NotNull String pingTypeId, @NotNull MarkerAnchor anchor,
		long arrivalTick, long expiresAtTick) {
		this(id, owner, target, targetKey, targetTypeId, pingTypeId, anchor, arrivalTick, expiresAtTick, EasterEgg.NONE);
	}

	public MarkerSnapshot {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(owner, "owner");
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(anchor, "anchor");
		Objects.requireNonNull(easterEgg, "easterEgg");
		requireNonBlankId("targetTypeId", targetTypeId);
		requireNonBlankId("pingTypeId", pingTypeId);
		// A snapshot is committed marker state. This also rejects an external
		// candidate whose stable target id is intentionally still empty.
		TargetKey.requireCompatible(target, targetKey);

		if (arrivalTick < 0L) {
			throw new IllegalArgumentException("arrivalTick must be non-negative: " + arrivalTick);
		}

		if (expiresAtTick <= arrivalTick) {
			throw new IllegalArgumentException(
				"expiresAtTick must be greater than arrivalTick: " + expiresAtTick + " <= " + arrivalTick);
		}
	}

	/**
	 * Derives the wire snapshot for an authoritative {@link ServerMarker}.
	 */
	public static @NotNull MarkerSnapshot from(@NotNull ServerMarker marker) {
		Objects.requireNonNull(marker, "marker");

		return new MarkerSnapshot(
			marker.id(),
			marker.owner(),
			marker.target(),
			marker.targetKey(),
			marker.targetType().id(),
			marker.pingType().id(),
			marker.anchor(),
			marker.arrivalTick(),
			marker.expiresAtTick(),
			marker.easterEgg()
		);
	}

	private static String requireNonBlankId(String name, String value) {
		Objects.requireNonNull(value, name);

		if (value.isBlank()) {
			throw new IllegalArgumentException(name + " must not be blank");
		}

		return value;
	}
}
