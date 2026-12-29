package nx.pingwheel.common.config;

import nx.pingwheel.common.diagnostics.LoggingProfile;
import org.jetbrains.annotations.Nullable;

/**
 * The small, server-authoritative view of the settings that are editable from
 * the client settings screen.  Ping distance deliberately remains a JSON-only
 * server setting; sync duration is included because it is both editable and a
 * server-authoritative client policy.
 */
public record ServerConfigSnapshot(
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
) {
	public ServerConfigSnapshot(
		boolean canEdit,
		@Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled,
		int msToRegenerate,
		int rateLimit) {
		this(canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			ConfigDefaults.Server.SYNC_DURATION);
	}

	/** Source-compatible constructor; old Java callers get independent inventory defaults. */
	public ServerConfigSnapshot(
		boolean canEdit,
		@Nullable ChannelMode defaultChannelMode,
		boolean playerTrackingEnabled,
		int msToRegenerate,
		int rateLimit,
		int syncDuration) {
		this(canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, InventoryConfigValues.defaults());
	}

	/** Source-compatible constructor; existing Java callers enable administrator notices. */
	public ServerConfigSnapshot(
		boolean canEdit, @Nullable ChannelMode defaultChannelMode, boolean playerTrackingEnabled,
		int msToRegenerate, int rateLimit, int syncDuration, @Nullable InventoryConfigValues inventory) {
		this(canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, ConfigDefaults.Server.BUDGET_DELAY_NOTIFICATIONS_ENABLED);
	}

	public static ServerConfigSnapshot from(ServerConfig config, boolean canEdit) {
		return new ServerConfigSnapshot(
			canEdit,
			config.getDefaultChannelMode(),
			config.isPlayerTrackingEnabled(),
			safeNonNegative(config.getMsToRegenerate()),
			safeNonNegative(config.getRateLimit()),
			ServerConfigBounds.clampSyncDuration(config.getSyncDuration()),
			InventoryConfigValues.from(config.getInventory()),
			config.isBudgetDelayNotificationsEnabled(),
			config.getLoggingProfile(),
			config.getLoggingProfile() == LoggingProfile.DEBUG && config.isPreviewMonitorEnabled(),
			config.getLoggingProfile() == LoggingProfile.DEBUG && config.isTrackingMonitorEnabled(),
			config.getEasterEggFrequency());
	}

	/** Source compatibility only; remote snapshots always include a logging profile. */
	public ServerConfigSnapshot(
		boolean canEdit, @Nullable ChannelMode defaultChannelMode, boolean playerTrackingEnabled,
		int msToRegenerate, int rateLimit, int syncDuration, @Nullable InventoryConfigValues inventory,
		boolean budgetDelayNotificationsEnabled) {
		this(canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, ConfigDefaults.Server.LOGGING_PROFILE);
	}

	public ServerConfigSnapshot withCanEdit(boolean canEdit) {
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

	/** Source compatibility only; wire snapshots always carry both monitor flags. */
	public ServerConfigSnapshot(
		boolean canEdit, @Nullable ChannelMode defaultChannelMode, boolean playerTrackingEnabled,
		int msToRegenerate, int rateLimit, int syncDuration, @Nullable InventoryConfigValues inventory,
		boolean budgetDelayNotificationsEnabled, @Nullable LoggingProfile loggingProfile) {
		this(canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, loggingProfile, false, false);
	}

	/** Source compatibility only; wire snapshots always carry the frequency. */
	public ServerConfigSnapshot(
		boolean canEdit, @Nullable ChannelMode defaultChannelMode, boolean playerTrackingEnabled,
		int msToRegenerate, int rateLimit, int syncDuration, @Nullable InventoryConfigValues inventory,
		boolean budgetDelayNotificationsEnabled, @Nullable LoggingProfile loggingProfile,
		boolean previewMonitorEnabled, boolean trackingMonitorEnabled) {
		this(canEdit, defaultChannelMode, playerTrackingEnabled, msToRegenerate, rateLimit,
			syncDuration, inventory, budgetDelayNotificationsEnabled, loggingProfile,
			previewMonitorEnabled, trackingMonitorEnabled, ConfigDefaults.Server.EASTER_EGG_FREQUENCY);
	}

	public boolean isSafe() {
		return defaultChannelMode != null
			&& easterEggFrequency != null
			&& loggingProfile != null
			&& (loggingProfile == LoggingProfile.DEBUG || (!previewMonitorEnabled && !trackingMonitorEnabled))
			&& msToRegenerate >= 0
			&& rateLimit >= 0
			&& syncDuration >= ServerConfigBounds.MIN_PING_DURATION
			&& syncDuration <= ServerConfigBounds.MAX_PING_DURATION
			&& inventory != null && inventory.isSafe();
	}

	private static int safeNonNegative(int value) {
		return Math.max(0, value);
	}
}
