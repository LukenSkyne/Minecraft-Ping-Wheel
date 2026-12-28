package nx.pingwheel.common.client.marker;

import java.util.Objects;
import java.util.Optional;
import java.util.List;

import lombok.Getter;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.core.GameContext;
import nx.pingwheel.common.diagnostics.DiagnosticSide;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.domain.EntityLocator;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.integration.sable.client.SableClientProvider;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.math.MathUtils;
import nx.pingwheel.common.math.ScreenPos;
import nx.pingwheel.common.name.TargetNameComposer;
import nx.pingwheel.common.render.WorldRenderContext;
import nx.pingwheel.common.presentation.client.HudProperty;
import nx.pingwheel.common.presentation.client.PresentationView;
import nx.pingwheel.common.presentation.PresentationValue;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static nx.pingwheel.common.CommonClient.Game;

/**
 * The per-frame, render-facing view of one active {@link ClientMarker}.
 *
 * <p>Modeled on the legacy {@code PingView}, but backed by the immutable
 * authoritative {@link ClientMarker}: the backing payload is replaced in place
 * when the same {@link nx.pingwheel.common.domain.MarkerId} is re-applied with
 * a new snapshot, so the view instance survives across frames while the marker
 * data stays current. There is no client-side expiry logic here — marker
 * removal and fallback expiry are owned by the {@link ClientMarkerStore}, and
 * {@link MarkerOverlayState} drops the view when the marker disappears.
 *
 * <p>Every world render update:
 * <ul>
 *   <li>starts entity targets at the authoritative {@link MarkerAnchor} and
 *       remembers the latest successful live world point;</li>
 *   <li>for an external block target, resolves the provider-owned local
 *       locator with its current smooth presentation pose and uses the
 *       authoritative anchor only while that observation is unavailable;</li>
 *   <li>resolves the owner's {@link PlayerInfo} from the current connection;</li>
 *   <li>for an entity target, resolves the live entity in the current
	 *       dimension via {@link GameContext#getEntityForRender(nx.pingwheel.common.domain.EntityLocator)} and follows its current
	 *       projected world point; the item icon, when enabled and authorized, is built
	 *       from the presentation projection rather than a live entity;</li>
 *   <li>passes only a successful world point to the marker position tracker;
 *       when the entity is absent, unloaded, removed, or its render frame is
 *       unavailable, keeps the latest live point and uses the anchor only
 *       until the entity first resolves live; a later successful point resumes
 *       following;</li>
 *   <li>recomputes the screen position, distance, and scale render fields
 *       with the same world-to-screen, distance, and scale formulas the
 *       legacy ping view used.</li>
 * </ul>
 *
 * <p>The displayed target name is the decoded authoritative name kept in step
 * with the {@link nx.pingwheel.common.name.ClientTargetNameStore} by
 * {@link MarkerOverlayState} (see {@link #replaceTargetName}); until a name
 * has been applied it is the unknown fallback. HUD coloring is a paint decision
 * and does not change the stored component.
 *
 * <p>The dimension identity is the stable string resource id of the marker's
 * target ({@code minecraft:overworld} and friends), not a numeric hash.
 *
 * <p>Colors:
 * <ul>
 *   <li>{@link #getPingColor()} is the opaque (full alpha) outline color of
 *       the {@link nx.pingwheel.common.domain.PingType} resolved from the
 *       built-in catalog, falling back to white for an unknown ping type
 *       id;</li>
 *   <li>{@link #getTeamColor()} remains the owner's team color for player
 *       head/team presentation only.</li>
 * </ul>
 *
 * <p>Class initialization stays free of Minecraft/config statics so pure sync
 * tests never touch game state; the client config is only read when
 * {@link #update} actually runs inside the game.
 */
public final class MarkerView {

	private static final int WHITE = 0xFFFFFFFF;
	private static final PingTypeCatalog BUILT_IN_PING_TYPES = PingTypeCatalog.builtIn();

	private ClientMarker marker;

	@Getter
	private @Nullable PlayerInfo playerInfo;
	@Getter
	private @Nullable ItemStack itemStack;
	@Getter
	private @Nullable ScreenPos screenPos;
	@Getter
	private double distance;
	@Getter
	private float distanceFactor;

	private Vec3 pos;
	private boolean hasPresentationPosition;
	private boolean hasRetainedEntityPosition;
	private final EntityMarkerPositionTracker entityPositionTracker = new EntityMarkerPositionTracker();
	private @Nullable String unknownPingType;
	private @Nullable String unavailableItem;
	private @Nullable String itemReason;
	private @Nullable String pointReason;
	private @Nullable String displayedItem;

	/**
	 * The displayed target name, decoded from the authoritative name store by
	 * {@link MarkerOverlayState}; the unknown fallback until then.
	 */
	private Component targetName = TargetNameComposer.unknown();
	private PresentationView presentation = PresentationView.empty();
	private @NotNull @Unmodifiable List<@NotNull HudProperty> presentationLabels = List.of();

	MarkerView(ClientMarker marker) {
		this.marker = Objects.requireNonNull(marker, "marker");
		this.pos = anchorPosition(marker.anchor());
	}

	/**
	 * Returns the last position presented by a completed render update. An
	 * unrendered view deliberately has no position here: its constructor anchor
	 * is only the cancellation fallback until the view has been presented.
	 */
	Optional<Vec3> presentationPosition() {
		return this.hasPresentationPosition ? Optional.of(this.pos) : Optional.empty();
	}

	/** Cancellation can use the last completed entity point even when this frame has no HUD sample. */
	Optional<Vec3> lastPosition() {
		return hasRetainedEntityPosition ? Optional.of(pos) : presentationPosition();
	}

	/** Only for admitted detail suppliers. Never query the world or the registry for context. */
	public String diagnosticContext() {
		return "marker=" + marker.id().value() + " type=" + marker.pingTypeId() + " targetType=" + marker.targetTypeId() + " target=" + marker.target()
			+ " owner=" + marker.owner() + (displayedItem == null ? "" : " item=" + displayedItem);
	}

	/**
	 * Checks the payload identity and dimension expected by a caller using the
	 * cached presentation position.
	 */
	public boolean matchesTarget(Target expectedTarget, String expectedDimension) {
		Objects.requireNonNull(expectedTarget, "expectedTarget");
		Objects.requireNonNull(expectedDimension, "expectedDimension");

		return this.marker.target().equals(expectedTarget)
			&& this.marker.target().dimensionId().equals(expectedDimension);
	}

	/** Target identity is available even when the presentation projection is empty. */
	public boolean isDroppedItem() {
		return "dropped_item".equals(marker.targetTypeId());
	}

	/**
	 * Replaces the backing payload when the same marker id is re-applied with
	 * a newer snapshot, and drops the stale owner/item presentation state.
	 *
	 * <p>The displayed target name is deliberately preserved: it stays
	 * independently authoritative through the
	 * {@link nx.pingwheel.common.name.ClientTargetNameStore} and the
	 * {@link MarkerOverlayState} name sync, so replacing a payload whose name
	 * JSON is unchanged keeps the decoded name instead of flashing the unknown
	 * fallback for a frame.
	 */
	void replacePayload(ClientMarker marker) {
		Objects.requireNonNull(marker, "marker");

		if (!sameEntityIdentity(this.marker.target(), marker.target())) {
			this.entityPositionTracker.reset();
			this.hasRetainedEntityPosition = false;
			this.pointReason = null;
			this.unavailableItem = this.itemReason = null;
			this.pos = anchorPosition(marker.anchor());
		}

		this.marker = marker;
		discardFrame();
	}

	void discardFrame() {
		this.playerInfo = null;
		this.itemStack = null;
		this.displayedItem = null;
		this.presentationLabels = List.of();
		this.screenPos = null;
		this.hasPresentationPosition = false;
	}

	/**
	 * Replaces the displayed target name without rebuilding the view or its
	 * payload; the same view instance survives across frames.
	 */
	void replaceTargetName(Component targetName) {
		this.targetName = Objects.requireNonNull(targetName, "targetName");
	}

	void replacePresentation(PresentationView presentation) {
		this.presentation = Objects.requireNonNull(presentation, "presentation");
	}

	void replacePresentationLabels(@NotNull List<@NotNull HudProperty> labels) {
		this.presentationLabels = List.copyOf(labels);
	}

	public PresentationView getPresentation() {
		return presentation;
	}

	/** Only this marker's projection, even when it is the primary for several sources. */
	public @NotNull @Unmodifiable List<@NotNull HudProperty> getPresentationLabels() {
		return presentationLabels;
	}

	/**
	 * Recomputes the render state for this frame from the backing marker and
	 * the live world.
	 *
	 * <p>The item stack and player info are reset at the start of every update:
	 * a stale item icon or head from a previous frame (or a replaced payload)
	 * is never carried over unless the current live entity/connection supplies
	 * it again.
	 */
	void update(WorldRenderContext ctx) {
		final var config = ClientConfig.HANDLER.getConfig();

		final var anchor = anchorPosition(this.marker.anchor());
		Vec3 position = anchor;
		this.itemStack = null;

		try {
			@Nullable ClientPacketListener connection = Game.getConnection();
			this.playerInfo = connection != null ? connection.getPlayerInfo(this.marker.owner()) : null;
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			this.playerInfo = null;
			MarkerDisplayFailure.OWNER.report(failure, this::diagnosticContext);
		}

		final var target = this.marker.target();

		if (target instanceof Target.EntityTarget entityTarget) {
			position = entityPosition(anchor, livePoint(entityTarget, ctx.tickDelta));
			this.itemStack = itemIcon(config.isItemIconVisible());
		} else if (target instanceof Target.ExternalBlockTarget external) {
			position = resolveExternalPosition(
				anchor,
				SableClientProvider.resolvePosition(Game.level, external, ctx.tickDelta));
			this.entityPositionTracker.reset();
		} else {
			this.entityPositionTracker.reset();
		}

		completeUpdate(position, MathUtils.worldToScreen(position, ctx.modelViewMatrix, ctx.projectionMatrix),
			ctx.camera.getPosition().distanceTo(position));
	}

	void completeUpdate(Vec3 position, ScreenPos screen, double distance) {
		this.pos = position;
		this.screenPos = screen;
		this.distance = distance;
		this.distanceFactor = distanceFactor(distance);
		this.hasRetainedEntityPosition = marker.target() instanceof Target.EntityTarget;
		this.hasPresentationPosition = true;
	}

	/**
	 * UUID render lookup results are already live and unremoved; only the
	 * direct runtime-id XP lookup keeps its own removal check.
	 */
	@Nullable Vec3 livePoint(Target.EntityTarget target, float partialTick) {
		try {
			EntityLocator locator = target.locator();
			@Nullable Entity entity = GameContext.getEntityForRender(locator);
			if (entity == null) {
				pointStatus("entity-absent");
				return null;
			}
			if (locator instanceof EntityLocator.RuntimeId && entity.isRemoved()) {
				pointStatus("entity-removed");
				return null;
			}
			return EntityMarkerPoint.forMarker(entity, partialTick, this);
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			MarkerDisplayFailure.LOOKUP.report(failure, this::diagnosticContext);
			return null;
		}
	}

	Vec3 entityPosition(Vec3 anchor, @Nullable Vec3 livePosition) {
		return toVec3(entityPositionTracker.resolve(toPosition(anchor), livePosition == null ? null : toPosition(livePosition)));
	}

	void pointStatus(@Nullable String reason) {
		if (Objects.equals(pointReason, reason)) return;
		boolean reported = detailed() && Diagnostics.client().atDetailed().report(Level.DEBUG, "marker-hud/entity",
			reason == null ? "recovered" : reason, reason == null
				? "The marker has a trusted live entity point again."
				: "No trusted live entity point is available. The marker will use its last live point or its anchor.",
			() -> diagnosticContext() + " previous=" + pointReason, null);
		if (reported || reason == null) pointReason = reason;
	}

	/** Never substitute a local item entity for missing or unauthorized presentation fields. */
	@Nullable ItemStack itemIcon(boolean visible) {
		displayedItem = null;
		if (!visible || !(presentation.field("minecraft:basic", "minecraft:item.icon") instanceof PresentationValue.Flag flag)
			|| !flag.value() || !(presentation.field("minecraft:basic", "minecraft:item.id") instanceof PresentationValue.Text itemId)) {
			unavailableItem = itemReason = null;
			return null;
		}
		try {
			@Nullable ResourceLocation id = ResourceLocation.tryParse(itemId.value());
			if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
				itemStatus(itemId.value(), id == null ? "malformed-id" : "unknown-id");
				return null;
			}
			int count = 1;
			if (presentation.field("minecraft:basic", "minecraft:item.count") instanceof PresentationValue.NumberValue amount) {
				count = (int) Math.clamp(amount.value(), 1, 64);
			}
			var stack = new ItemStack(BuiltInRegistries.ITEM.get(id), count);
			// Keep an empty native stack for in-place slot selection, but never paint its model or plate.
			itemStatus(itemId.value(), stack.isEmpty() ? "empty-stack" : null);
			displayedItem = itemId.value();
			return stack;
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			MarkerDisplayFailure.ITEM.report(failure, () -> diagnosticContext() + " item=" + itemId.value());
			return null;
		}
	}

	private void itemStatus(String item, @Nullable String reason) {
		if (Objects.equals(itemReason, reason) && (reason == null || item.equals(unavailableItem))) return;
		boolean reported = detailed() && Diagnostics.client().atDetailed().report(Level.DEBUG, "marker-hud/item",
			reason == null ? "recovered" : reason, switch (reason) {
				case null -> "The authorized item icon is available again.";
				case "empty-stack" -> "The authorized item stack is empty. The HUD will omit its model and backplate.";
				default -> "The authorized item ID could not be resolved. The HUD will use the ordinary marker icon.";
			},
			() -> diagnosticContext() + " item=" + item + " previous=" + itemReason, null);
		if (reported || reason == null) {
			itemReason = reason;
			unavailableItem = reason == null ? null : item;
		}
	}

	private static boolean detailed() {
		return Diagnostics.profile(DiagnosticSide.CLIENT) != LoggingProfile.NORMAL;
	}

	public MarkerId getId() {
		return marker.id();
	}

	/** The stable string resource id of the marker target's dimension. */
	public String getDimension() {
		return this.marker.target().dimensionId();
	}

	/**
	 * The displayed target name: the decoded authoritative name applied by the
	 * overlay state, or the unknown fallback. No HUD tint is applied here.
	 */
	public Component getTargetName() {
		return this.targetName;
	}

	/** Tracking can still project the winning marker when its ordinary view failed. */
	public static int fallbackPingColor(String pingTypeId) {
		return outlineColor(BUILT_IN_PING_TYPES.findById(pingTypeId));
	}

	private static int outlineColor(Optional<PingType> type) {
		return type.isPresent() ? 0xFF000000 | type.get().outlineColor() : WHITE;
	}

	/**
	 * The opaque outline color of the marker's ping type, resolved through the
	 * built-in catalog; white when the ping type id is unknown.
	 */
	public int getPingColor() {
		var type = BUILT_IN_PING_TYPES.findById(marker.pingTypeId());
		if (type.isEmpty()) {
			if (!marker.pingTypeId().equals(unknownPingType) && detailed() && Diagnostics.client().atDetailed().report(Level.DEBUG,
				"marker-hud/color", "unknown-type", "The Ping Type is unknown. The HUD will use white for this marker.",
				this::diagnosticContext, null)) unknownPingType = marker.pingTypeId();
		} else if (unknownPingType != null) {
			Diagnostics.client().atDetailed().report(Level.DEBUG, "marker-hud/color", "recovered",
				"The marker has a known Ping Type again and will use its catalog color.",
				() -> diagnosticContext() + " previous=" + unknownPingType, null);
			unknownPingType = null;
		}
		return outlineColor(type);
	}

	/**
	 * The owner's team color for player head/team presentation; white when the
	 * owner, team, or team color is unavailable.
	 */
	public int getTeamColor() {
		if (this.playerInfo == null || this.playerInfo.getTeam() == null) {
			return WHITE;
		}

		final var teamColor = this.playerInfo.getTeam().getColor().getColor();

		if (teamColor == null) {
			return WHITE;
		}

		return (255 << 24) | teamColor;
	}

	/** Shared by the projected marker and its separately prepared inventory annotations. */
	public static float distanceFactor(double distance) {
		return (float)Math.max(1.0, 2.0 / Math.pow(distance, 0.3)) * 0.5f;
	}

	private static Vec3 anchorPosition(MarkerAnchor anchor) {
		return new Vec3(anchor.x(), anchor.y(), anchor.z());
	}

	/** Provider position wins while resolvable; the anchor is never invalidated. */
	static Vec3 resolveExternalPosition(Vec3 anchor, Optional<Vec3> providerPosition) {
		Objects.requireNonNull(anchor, "anchor");
		Objects.requireNonNull(providerPosition, "providerPosition");
		return providerPosition.orElse(anchor);
	}

	private static boolean sameEntityIdentity(Target first, Target second) {
		return first instanceof Target.EntityTarget firstEntity
			&& second instanceof Target.EntityTarget secondEntity
			&& firstEntity.equals(secondEntity);
	}

	private static EntityMarkerPositionTracker.Position toPosition(Vec3 position) {
		return new EntityMarkerPositionTracker.Position(position.x, position.y, position.z);
	}

	private static Vec3 toVec3(EntityMarkerPositionTracker.Position position) {
		return new Vec3(position.x(), position.y(), position.z());
	}
}
