package nx.pingwheel.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.ConfigDefaults;
import nx.pingwheel.common.config.EasterEggFrequency;
import nx.pingwheel.common.config.ServerConfigSnapshot;
import nx.pingwheel.common.config.InventoryConfigValues;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.diagnostics.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import static nx.pingwheel.common.Global.S2C_NAMESPACE;

/** Carries a request-correlated server-authoritative settings response. */
public record ServerConfigSnapshotS2CPacket(
	/** The positive request id echoed by the server. */
	long requestId,
	boolean canEdit,
	@Nullable ChannelMode defaultChannelMode,
	boolean playerTrackingEnabled,
	int msToRegenerate,
	int rateLimit,
	int syncDuration,
	@Nullable InventoryConfigValues inventory,
	boolean budgetDelayNotificationsEnabled,
	@Nullable LoggingProfile loggingProfile,
	boolean previewMonitorEnabled,
	boolean trackingMonitorEnabled,
	@Nullable EasterEggFrequency easterEggFrequency
) implements IPacket {
	public static final ResourceLocation PACKET_ID = ResourceLocation.fromNamespaceAndPath(
		S2C_NAMESPACE,
		"server-config-snapshot-v6");
	public static final Type<ServerConfigSnapshotS2CPacket> PACKET_TYPE = new Type<>(PACKET_ID);

	/** Compatibility constructor for snapshots from the pre-duration settings model. */
	public ServerConfigSnapshotS2CPacket(
		long requestId,
		boolean canEdit,
		@Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled,
		int msToRegenerate,
		int rateLimit) {
		this(requestId, canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			ConfigDefaults.Server.SYNC_DURATION);
	}

	/** Source compatibility only; wire snapshots always contain the complete inventory block. */
	public ServerConfigSnapshotS2CPacket(long requestId, boolean canEdit, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration) {
		this(requestId, canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, InventoryConfigValues.defaults());
	}

	/** Source compatibility only; the complete wire shape includes the notice flag. */
	public ServerConfigSnapshotS2CPacket(long requestId, boolean canEdit, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory) {
		this(requestId, canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, ConfigDefaults.Server.BUDGET_DELAY_NOTIFICATIONS_ENABLED);
	}

	/** Invalid values are used only by safe-decoding fallback. */
	public ServerConfigSnapshotS2CPacket() {
		this(-1L, false, null, false, -1, -1, -1, null);
	}

	/** Builds an expansion response with the request id echoed by the server. */
	public ServerConfigSnapshotS2CPacket(long requestId, @NotNull ServerConfigSnapshot snapshot) {
		this(
			requestId,
			snapshot.canEdit(),
			snapshot.defaultChannelMode(),
			snapshot.playerTrackingEnabled(),
			snapshot.msToRegenerate(),
			snapshot.rateLimit(),
			snapshot.syncDuration(),
			snapshot.inventory(),
			snapshot.budgetDelayNotificationsEnabled(),
			snapshot.loggingProfile(),
			snapshot.previewMonitorEnabled(),
			snapshot.trackingMonitorEnabled(),
			snapshot.easterEggFrequency());
	}

	/** Source compatibility only; the complete wire shape always includes a profile. */
	public ServerConfigSnapshotS2CPacket(long requestId, boolean canEdit, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory, boolean budgetDelayNotificationsEnabled) {
		this(requestId, canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, ConfigDefaults.Server.LOGGING_PROFILE);
	}

	public ServerConfigSnapshotS2CPacket(@NotNull FriendlyByteBuf buf) {
		this(
			ServerConfigVarNumbers.readLong(buf),
			ServerInventoryConfigCodec.readBoolean(buf),
			readChannelMode(buf),
			ServerInventoryConfigCodec.readBoolean(buf),
			ServerConfigVarNumbers.readInt(buf),
			ServerConfigVarNumbers.readInt(buf),
			ServerConfigVarNumbers.readInt(buf),
			ServerInventoryConfigCodec.read(buf),
			ServerInventoryConfigCodec.readBoolean(buf),
			LogProfileCodec.read(buf),
			ServerInventoryConfigCodec.readBoolean(buf),
			ServerInventoryConfigCodec.readBoolean(buf),
			EasterEggFrequencyCodec.read(buf));
		ServerInventoryConfigCodec.requireEnd(buf);
	}

	/** Source compatibility only; wire snapshots require both monitor flags. */
	public ServerConfigSnapshotS2CPacket(long requestId, boolean canEdit, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory, boolean budgetDelayNotificationsEnabled,
		@Nullable LoggingProfile loggingProfile) {
		this(requestId, canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, loggingProfile, false, false);
	}

	/** Source compatibility only; wire snapshots require a frequency tag. */
	public ServerConfigSnapshotS2CPacket(long requestId, boolean canEdit, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory, boolean budgetDelayNotificationsEnabled,
		@Nullable LoggingProfile loggingProfile, boolean previewMonitorEnabled, boolean trackingMonitorEnabled) {
		this(requestId, canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, loggingProfile,
			previewMonitorEnabled, trackingMonitorEnabled, ConfigDefaults.Server.EASTER_EGG_FREQUENCY);
	}

	@Override
	public void write(@NotNull FriendlyByteBuf buf) {
		buf.writeVarLong(requestId);
		buf.writeBoolean(canEdit);
		writeChannelMode(buf, defaultChannelMode);
		buf.writeBoolean(playerTrackingEnabled);
		buf.writeVarInt(msToRegenerate);
		buf.writeVarInt(rateLimit);
		buf.writeVarInt(syncDuration);
		ServerInventoryConfigCodec.write(buf, inventory);
		buf.writeBoolean(budgetDelayNotificationsEnabled);
		LogProfileCodec.write(buf, loggingProfile);
		buf.writeBoolean(previewMonitorEnabled);
		buf.writeBoolean(trackingMonitorEnabled);
		EasterEggFrequencyCodec.write(buf, easterEggFrequency);
	}

	@Override
	public boolean isCorrupt() {
		return requestId <= 0L || !snapshot().isSafe();
	}

	public @NotNull ServerConfigSnapshot snapshot() {
		return new ServerConfigSnapshot(
			canEdit,
			defaultChannelMode,
			playerTrackingEnabled,
			msToRegenerate,
			rateLimit,
			syncDuration,
			inventory,
			budgetDelayNotificationsEnabled,
			loggingProfile,
			previewMonitorEnabled,
			trackingMonitorEnabled,
			easterEggFrequency);
	}

	public ResourceLocation getId() {
		return PACKET_ID;
	}

	public static ServerConfigSnapshotS2CPacket readSafe(FriendlyByteBuf buf) {
		return PacketHandler.readSafe(buf, ServerConfigSnapshotS2CPacket.class, Diagnostics.client());
	}

	@Override
	public @NotNull Type<ServerConfigSnapshotS2CPacket> type() {
		return PACKET_TYPE;
	}

	static ChannelMode readChannelMode(FriendlyByteBuf buf) {
		int ordinal = ServerConfigVarNumbers.readInt(buf);
		ChannelMode[] values = ChannelMode.values();
		if (ordinal < 0 || ordinal >= values.length) {
			throw new IllegalArgumentException("invalid server config enum ordinal");
		}
		return values[ordinal];
	}

	static void writeChannelMode(FriendlyByteBuf buf, @Nullable ChannelMode mode) {
		buf.writeVarInt(mode == null ? -1 : mode.ordinal());
	}
}
