package nx.pingwheel.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.ConfigDefaults;
import nx.pingwheel.common.config.EasterEggFrequency;
import nx.pingwheel.common.config.ServerConfigUpdate;
import nx.pingwheel.common.config.InventoryConfigValues;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.diagnostics.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import static nx.pingwheel.common.Global.C2S_NAMESPACE;

/** Sends one dirty-field-only server settings update. */
public record ServerConfigUpdateC2SPacket(
	long changedFields,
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
		C2S_NAMESPACE,
		"server-config-update-v6");
	public static final Type<ServerConfigUpdateC2SPacket> PACKET_TYPE = new Type<>(PACKET_ID);

	/** Compatibility constructor for callers that do not edit sync duration. */
	public ServerConfigUpdateC2SPacket(
		long changedFields,
		@Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled,
		int msToRegenerate,
		int rateLimit) {
		this(changedFields, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			ConfigDefaults.Server.SYNC_DURATION);
	}

	/** Source compatibility only; wire updates always contain the complete inventory block. */
	public ServerConfigUpdateC2SPacket(long changedFields, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration) {
		this(changedFields, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, InventoryConfigValues.defaults());
	}

	/** Source compatibility only; the complete wire shape includes the notice flag. */
	public ServerConfigUpdateC2SPacket(long changedFields, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory) {
		this(changedFields, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, ConfigDefaults.Server.BUDGET_DELAY_NOTIFICATIONS_ENABLED);
	}

	public ServerConfigUpdateC2SPacket(@NotNull ServerConfigUpdate update) {
		this(update.changedFields(), update.defaultChannelMode(), update.playerTrackingEnabled(),
			update.msToRegenerate(), update.rateLimit(), update.syncDuration(), update.inventory(),
			update.budgetDelayNotificationsEnabled(), update.loggingProfile(),
			update.previewMonitorEnabled(), update.trackingMonitorEnabled(), update.easterEggFrequency());
	}

	/** Source compatibility only; the complete wire shape always includes a profile. */
	public ServerConfigUpdateC2SPacket(long changedFields, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory, boolean budgetDelayNotificationsEnabled) {
		this(changedFields, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, ConfigDefaults.Server.LOGGING_PROFILE);
	}

	public static final int DEFAULT_CHANNEL_MODE = ServerConfigUpdate.DEFAULT_CHANNEL_MODE;
	public static final int PLAYER_TRACKING_ENABLED = ServerConfigUpdate.PLAYER_TRACKING_ENABLED;
	public static final int MS_TO_REGENERATE = ServerConfigUpdate.MS_TO_REGENERATE;
	public static final int RATE_LIMIT = ServerConfigUpdate.RATE_LIMIT;
	public static final int SYNC_DURATION = ServerConfigUpdate.SYNC_DURATION;
	public static final int BUDGET_DELAY_NOTIFICATIONS_ENABLED = ServerConfigUpdate.BUDGET_DELAY_NOTIFICATIONS_ENABLED;
	public static final int LOGGING_PROFILE = ServerConfigUpdate.LOGGING_PROFILE;
	public static final long PREVIEW_MONITOR_ENABLED = ServerConfigUpdate.PREVIEW_MONITOR_ENABLED;
	public static final long TRACKING_MONITOR_ENABLED = ServerConfigUpdate.TRACKING_MONITOR_ENABLED;
	public static final long EASTER_EGG_FREQUENCY = ServerConfigUpdate.EASTER_EGG_FREQUENCY;
	public static final long ALL_FIELDS = ServerConfigUpdate.ALL_FIELDS;

	/** Source compatibility only; wire updates require both monitor flags. */
	public ServerConfigUpdateC2SPacket(long changedFields, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory, boolean budgetDelayNotificationsEnabled,
		@Nullable LoggingProfile loggingProfile) {
		this(changedFields, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, loggingProfile, false, false);
	}

	/** Source compatibility only; wire updates require a frequency tag. */
	public ServerConfigUpdateC2SPacket(long changedFields, @Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled, int msToRegenerate, int rateLimit, int syncDuration,
		@Nullable InventoryConfigValues inventory, boolean budgetDelayNotificationsEnabled,
		@Nullable LoggingProfile loggingProfile, boolean previewMonitorEnabled, boolean trackingMonitorEnabled) {
		this(changedFields, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, loggingProfile,
			previewMonitorEnabled, trackingMonitorEnabled, ConfigDefaults.Server.EASTER_EGG_FREQUENCY);
	}

	/** Invalid values are used only by safe-decoding fallback. */
	public ServerConfigUpdateC2SPacket() {
		this(0, null, false, -1, -1, -1, null);
	}

	public ServerConfigUpdateC2SPacket(@NotNull FriendlyByteBuf buf) {
		this(
			ServerConfigVarNumbers.readLong(buf),
			ServerConfigSnapshotS2CPacket.readChannelMode(buf),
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

	@Override
	public void write(@NotNull FriendlyByteBuf buf) {
		buf.writeVarLong(changedFields);
		ServerConfigSnapshotS2CPacket.writeChannelMode(buf, defaultChannelMode);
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
		return !update().isValid();
	}

	public @NotNull ServerConfigUpdate update() {
		return new ServerConfigUpdate(
			changedFields,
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

	public long changedMask() {
		return changedFields;
	}

	public ResourceLocation getId() {
		return PACKET_ID;
	}

	public static ServerConfigUpdateC2SPacket readSafe(FriendlyByteBuf buf) {
		return PacketHandler.readSafe(buf, ServerConfigUpdateC2SPacket.class, Diagnostics.server());
	}

	@Override
	public @NotNull Type<ServerConfigUpdateC2SPacket> type() {
		return PACKET_TYPE;
	}
}
