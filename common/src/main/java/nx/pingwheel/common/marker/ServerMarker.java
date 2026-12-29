package nx.pingwheel.common.marker;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetType;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.presentation.PresentationPropertySelection;
import nx.pingwheel.common.presentation.PresentationCodec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * An immutable, server-authoritative active ping.
 *
 * <p>Ownership ({@link #owner()}), target identity ({@link #target()}), resolved
 * classification ({@link #targetType()}), and selected presentation
 * ({@link #pingType()}) are all carried explicitly. The server freezes the
 * logical {@link TargetKey} separately from the original physical target.
 */
public record ServerMarker(
	@NotNull MarkerId id,
	@NotNull UUID owner,
	@NotNull Target target,
	@NotNull TargetKey targetKey,
	@NotNull TargetType targetType,
	@NotNull PingType pingType,
	@NotNull MarkerAnchor anchor,
	long arrivalTick,
	long expiresAtTick,
	@NotNull @Unmodifiable List<@NotNull UUID> recipients,
	@NotNull @Unmodifiable List<@NotNull PresentationPropertySelection> properties,
	@NotNull PingAuthorization authorization,
	@NotNull EasterEgg easterEgg
) {
	public ServerMarker(@NotNull MarkerId id, @NotNull UUID owner, @NotNull Target target, @NotNull TargetKey targetKey,
		@NotNull TargetType targetType, @NotNull PingType pingType, @NotNull MarkerAnchor anchor,
		long arrivalTick, long expiresAtTick, @NotNull List<@NotNull UUID> recipients,
		@NotNull List<@NotNull PresentationPropertySelection> properties, @NotNull PingAuthorization authorization) {
		this(id, owner, target, targetKey, targetType, pingType, anchor, arrivalTick, expiresAtTick,
			recipients, properties, authorization, EasterEgg.NONE);
	}

	public ServerMarker(MarkerId id, UUID owner, Target target, TargetKey targetKey, TargetType targetType, PingType pingType,
		MarkerAnchor anchor, long arrivalTick, long expiresAtTick, List<UUID> recipients) {
		this(id, owner, target, targetKey, targetType, pingType, anchor, arrivalTick, expiresAtTick, recipients, List.of());
	}
	public ServerMarker(MarkerId id, UUID owner, Target target, TargetKey targetKey, TargetType targetType, PingType pingType,
		MarkerAnchor anchor, long arrivalTick, long expiresAtTick, List<UUID> recipients,
		List<PresentationPropertySelection> properties) {
		this(id, owner, target, targetKey, targetType, pingType, anchor, arrivalTick, expiresAtTick, recipients, properties,
			PingAuthorization.denied(recipients));
	}
	public ServerMarker(MarkerId id, UUID owner, Target target, TargetType targetType, PingType pingType,
		MarkerAnchor anchor, long arrivalTick, long expiresAtTick, List<UUID> recipients) {
		this(id, owner, target, targetType, pingType, anchor, arrivalTick, expiresAtTick, recipients, List.of());
	}
	/** Trusted local/fixture compatibility; production grouping uses the explicit key. */
	public ServerMarker(MarkerId id, UUID owner, Target target, TargetType targetType, PingType pingType,
		MarkerAnchor anchor, long arrivalTick, long expiresAtTick, List<UUID> recipients,
		List<PresentationPropertySelection> properties) {
		this(id, owner, target, TargetKey.from(target), targetType, pingType, anchor, arrivalTick, expiresAtTick, recipients, properties);
	}

	public ServerMarker {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(owner, "owner");
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(targetType, "targetType");
		Objects.requireNonNull(pingType, "pingType");
		Objects.requireNonNull(anchor, "anchor");
		Objects.requireNonNull(easterEgg, "easterEgg");
		// Server markers are committed state; an external C2S candidate has no
		// stable key until its provider has authoritatively resolved it.
		TargetKey.requireCompatible(target, targetKey);

		if (arrivalTick < 0L) {
			throw new IllegalArgumentException("arrivalTick must be non-negative: " + arrivalTick);
		}

		if (expiresAtTick <= arrivalTick) {
			throw new IllegalArgumentException(
				"expiresAtTick must be greater than arrivalTick: " + expiresAtTick + " <= " + arrivalTick);
		}

		if (!targetType.pingTypes().contains(pingType)) {
			throw new IllegalArgumentException(
				"pingType must be a member of targetType.pingTypes(): " + pingType.id());
		}

		// The target's broad category must match the resolved target type's
		// category. The dropped_item target type is an ENTITY target type, so
		// dropped-item markers (also ENTITY) satisfy this naturally; no special
		// case is required.
		if (target.kind() != targetType.kind()) {
			throw new IllegalArgumentException(
				"target kind " + target.kind() + " must match targetType kind " + targetType.kind());
		}

		recipients = normalizeRecipients(Objects.requireNonNull(recipients, "recipients"));
		properties = List.copyOf(Objects.requireNonNull(properties, "properties"));
		if (properties.size() > PresentationCodec.MAX_PROPERTIES
			|| properties.stream().map(PresentationPropertySelection::ref).distinct().count() != properties.size())
			throw new IllegalArgumentException("duplicate or excessive property selections");
		authorization = Objects.requireNonNull(authorization, "authorization");
		if (!authorization.recipients().keySet().equals(java.util.Set.copyOf(recipients)))
			throw new IllegalArgumentException("authorization recipients must match marker audience");
	}

	/** Applied once to a validated create, before the marker enters the store. */
	@NotNull ServerMarker withEasterEgg(@NotNull EasterEgg selected) {
		if (selected == EasterEgg.NONE) return this;
		long durationTicks = selected.durationTicks();
		long scriptEnd = arrivalTick > Long.MAX_VALUE - durationTicks
			? Long.MAX_VALUE : arrivalTick + durationTicks;
		return new ServerMarker(id, owner, target, targetKey, targetType, pingType, anchor, arrivalTick,
			Math.max(expiresAtTick, scriptEnd), recipients, properties, authorization, selected);
	}

	/**
	 * Sorts recipients into natural {@link UUID} order and removes duplicates,
	 * producing an immutable, non-empty list.
	 */
	private static @Unmodifiable List<UUID> normalizeRecipients(List<UUID> recipients) {
		@Unmodifiable List<UUID> normalized = recipients.stream()
			.map(uuid -> Objects.requireNonNull(uuid, "recipient"))
			.sorted()
			.distinct()
			.toList();

		if (normalized.isEmpty()) {
			throw new IllegalArgumentException("recipients must not be empty");
		}

		return normalized;
	}
}
