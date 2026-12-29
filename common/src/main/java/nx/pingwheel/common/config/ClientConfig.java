package nx.pingwheel.common.config;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import nx.pingwheel.common.client.outline.BlockDisplayPolicy;
import nx.pingwheel.common.client.outline.BlockDisplayWhitelist;
import nx.pingwheel.common.core.GameContext;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.diagnostics.SafeDiagnosticValue;
import nx.pingwheel.common.network.UpdateChannelC2SPacket;
import nx.pingwheel.common.platform.IPlatformNetworkService;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static nx.pingwheel.common.CommonClient.Game;

@Getter
@Setter
@ToString
@EqualsAndHashCode
public class ClientConfig implements IConfig {
	@Nullable LoggingProfile loggingProfile = ConfigDefaults.Client.LOGGING_PROFILE;
	boolean monitorHudEnabled = ConfigDefaults.Client.MONITOR_HUD_ENABLED;
	@Nullable MonitorMetricSelections monitorMetrics = new MonitorMetricSelections();
	int pingVolume = ConfigDefaults.Client.PING_VOLUME;
	int pingDistance = ConfigDefaults.Client.PING_DISTANCE;
	boolean showEasterEggs = ConfigDefaults.Client.SHOW_EASTER_EGGS;
	boolean itemIconVisible = ConfigDefaults.Client.ITEM_ICON_VISIBLE;
	boolean itemIconBackplateVisible = ConfigDefaults.Client.ITEM_ICON_BACKPLATE_VISIBLE;
	/** Marker text coloring and retained target-name colors; additive preferences. */
	boolean markerNameColorEnabled = ConfigDefaults.Client.MARKER_NAME_COLOR_ENABLED;
	boolean markerContentColorEnabled = ConfigDefaults.Client.MARKER_CONTENT_COLOR_ENABLED;
	boolean preserveColoredTargetNames = ConfigDefaults.Client.PRESERVE_COLORED_TARGET_NAMES;
	/** Zero hides target info lines; positive values cap the displayed rows. */
	int maxTargetInfoLines = ConfigDefaults.Client.MAX_TARGET_INFO_LINES;
	/** Direction-indicator placement; the model stores the preference only. */
	@Nullable DirectionIndicatorPosition directionIndicatorPosition = ConfigDefaults.Client.DIRECTION_INDICATOR_POSITION;
	/** Direction-indicator radius in GUI-scaled pixels. */
	int directionIndicatorRadius = ConfigDefaults.Client.DIRECTION_INDICATOR_RADIUS;
	boolean markTransparentBlocks = ConfigDefaults.Client.MARK_TRANSPARENT_BLOCKS;
	boolean markBlacklistedTargets = ConfigDefaults.Client.MARK_BLACKLISTED_TARGETS;
	boolean markFluids = ConfigDefaults.Client.MARK_FLUIDS;
	@Nullable PlayerInfoMode playerInfoMode = ConfigDefaults.Client.PLAYER_INFO_MODE;
	@Nullable TeamColorMode teamColorMode = ConfigDefaults.Client.TEAM_COLOR_MODE;
	@Nullable EntityBlockRenderMode entityBlockRenderMode = ConfigDefaults.Client.ENTITY_BLOCK_RENDER_MODE;
	/** Client-local spatial gesture and appearance preferences; additive with defaults. */
	@Nullable SpatialSelectorSettings spatialSelector = new SpatialSelectorSettings();
	/** Independent exact marker presentation multipliers; each persists independently. */
	@Nullable BigDecimal pingIconScale = ConfigDefaults.Client.PING_ICON_SCALE;
	@Nullable BigDecimal pingTargetTextScale = ConfigDefaults.Client.PING_TARGET_TEXT_SCALE;
	@Nullable BigDecimal pingDistanceTextScale = ConfigDefaults.Client.PING_DISTANCE_TEXT_SCALE;
	@Nullable BigDecimal pingExtraTextScale = ConfigDefaults.Client.PING_EXTRA_TEXT_SCALE;
	@Nullable BigDecimal pingAuthorLabelScale = ConfigDefaults.Client.PING_AUTHOR_LABEL_SCALE;
	int configurationNoticeSize = ConfigDefaults.Client.CONFIGURATION_NOTICE_SIZE;
	int wheelHoldMillis = ConfigDefaults.Client.WHEEL_HOLD_MILLIS;
	boolean longPressCompatibilityMode = ConfigDefaults.Client.LONG_PRESS_COMPATIBILITY_MODE;
	int longPressCompatibilitySliceMillis = ConfigDefaults.Client.LONG_PRESS_COMPATIBILITY_SLICE_MILLIS;
	int cancelHalfConeAngleDegrees = ConfigDefaults.Client.CANCEL_HALF_CONE_ANGLE_DEGREES;
	/** Adjacent-press window for deriving the double-click danger angle. */
	int doubleClickDangerWindowMs = ConfigDefaults.Client.DOUBLE_CLICK_DANGER_WINDOW_MS;
	/** Zero disables double-click danger; compatibility mode clears it to zero. */
	double doubleClickDangerAngleDegrees = ConfigDefaults.Client.DOUBLE_CLICK_DANGER_ANGLE_DEGREES;
	int wheelOpacity = ConfigDefaults.Client.WHEEL_OPACITY;
	int wheelTargetOpacity = ConfigDefaults.Client.WHEEL_TARGET_OPACITY;
	/** Kept as wheelFontSize in JSON: this is the radial option-label value. */
	int wheelFontSize = ConfigDefaults.Client.WHEEL_FONT_SIZE;
	int wheelTargetFontSize = ConfigDefaults.Client.WHEEL_TARGET_FONT_SIZE;
	/** Zero follows each marker's frozen server tick span on the observed server clock. */
	@Getter(AccessLevel.NONE)
	@ToString.Exclude
	int markerDisplayDuration = ConfigDefaults.Client.MARKER_DISPLAY_DURATION;
	/** Local placement of the courtesy-cooldown notice; never changes limiter behavior. */
	@Nullable CooldownFeedbackMode cooldownFeedback = ConfigDefaults.Client.COOLDOWN_FEEDBACK;
	@Setter(AccessLevel.NONE)
	@Nullable List<@Nullable String> blockDisplayWhitelist = ConfigDefaults.Client.BLOCK_DISPLAY_WHITELIST;
	@Setter(AccessLevel.NONE)
	@Nullable List<@Nullable String> blockShapeBlacklist = ConfigDefaults.Client.BLOCK_SHAPE_BLACKLIST;

	@ToString.Exclude
	@EqualsAndHashCode.Exclude
	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private transient BlockDisplayPolicy blockDisplayPolicy = BlockDisplayPolicy.defaults();

	@ToString.Exclude
	@Nullable String channel = ConfigDefaults.Client.CHANNEL;
	@ToString.Exclude
	@Nullable Map<String, @Nullable String> serverChannels = new HashMap<>(ConfigDefaults.Client.SERVER_CHANNELS);

	// hidden from the settings screen
	int raycastDistance = ConfigDefaults.Client.RAYCAST_DISTANCE;

	/** Direction-indicator safe-area insets in GUI-scaled pixels; exposed by the direction-indicator settings. */
	int safeZoneLeft = ConfigDefaults.Client.SAFE_ZONE_LEFT;
	int safeZoneRight = ConfigDefaults.Client.SAFE_ZONE_RIGHT;
	int safeZoneTop = ConfigDefaults.Client.SAFE_ZONE_TOP;
	int safeZoneBottom = ConfigDefaults.Client.SAFE_ZONE_BOTTOM;

	public static final int TPS = 20;
	public static final int MAX_PING_DISTANCE = 2048;
	public static final int MAX_CHANNEL_LENGTH = 128;

	public @Nullable String getChannel() {
		final var ip = GameContext.getCurrentServerIp();

		if (ip.isPresent()) return serverChannels.getOrDefault(ip.get(), ConfigDefaults.Client.CHANNEL);

		return channel;
	}

	public void setChannel(@Nullable String newChannel) {
		final var ip = GameContext.getCurrentServerIp();

		if (ip.isPresent()) {
			serverChannels.put(ip.get(), newChannel);
		} else {
			channel = newChannel;
		}
	}

	/** Temporary nonpersisted bridge for the old wheel renderer during native-input integration. */
	@Deprecated
	public int getWheelInnerRadius() {
		return ClientConfigBounds.DEFAULT_WHEEL_INNER_RADIUS;
	}

	/** Temporary nonpersisted bridge; deliberately unrelated to spatial-selector settings. */
	@Deprecated
	public int getWheelOuterRadius() {
		return ClientConfigBounds.DEFAULT_WHEEL_OUTER_RADIUS;
	}

	/** Negative local distances restore this field's default; zero and any non-negative value are retained. */
	public void setPingDistance(int pingDistance) {
		this.pingDistance = ClientConfigBounds.clampPingDistance(pingDistance);
	}

	/** Negative local distances restore this field's default; zero and any non-negative value are retained. */
	public void setRaycastDistance(int raycastDistance) {
		this.raycastDistance = ClientConfigBounds.clampRaycastDistance(raycastDistance);
	}

	public void setWheelHoldMillis(int wheelHoldMillis) {
		this.wheelHoldMillis = ClientConfigBounds.clampWheelHoldMillis(wheelHoldMillis);
		this.longPressCompatibilitySliceMillis = ClientConfigBounds.clampLongPressCompatibilitySliceMillis(
			this.longPressCompatibilitySliceMillis,
			this.wheelHoldMillis);
	}

	public void setLongPressCompatibilitySliceMillis(int longPressCompatibilitySliceMillis) {
		this.longPressCompatibilitySliceMillis = ClientConfigBounds.clampLongPressCompatibilitySliceMillis(
			longPressCompatibilitySliceMillis,
			this.wheelHoldMillis);
	}

	/**
	 * Returns the runtime-safe slice even if a caller mutated a field through a
	 * deserializer or an older reflective config path without invoking a setter.
	 */
	public int getEffectiveLongPressCompatibilitySliceMillis() {
		return ClientConfigBounds.clampLongPressCompatibilitySliceMillis(
			longPressCompatibilitySliceMillis,
			wheelHoldMillis);
	}

	/**
	 * Returns the local marker display setting with its safe fallback even when
	 * a caller supplied a value without invoking the setter or validation.
	 */
	@EqualsAndHashCode.Include(replaces = "markerDisplayDuration")
	@ToString.Include(name = "markerDisplayDuration")
	public int getEffectiveMarkerDisplayDuration() {
		return ClientConfigBounds.clampMarkerDisplayDuration(markerDisplayDuration);
	}

	public void setMarkerDisplayDuration(int markerDisplayDuration) {
		this.markerDisplayDuration = ClientConfigBounds.clampMarkerDisplayDuration(markerDisplayDuration);
	}

	/**
	 * Returns the local cooldown-notice placement with the safe fallback even if
	 * an older deserializer or reflective path supplied {@code null}.
	 */
	public CooldownFeedbackMode getCooldownFeedback() {
		return CooldownFeedbackMode.effective(cooldownFeedback);
	}

	/** Stores the local presentation preference; the courtesy gate is unaffected. */
	public void setCooldownFeedback(@Nullable CooldownFeedbackMode mode) {
		cooldownFeedback = CooldownFeedbackMode.effective(mode);
	}

	/** Gson can supply null for an unknown mode before validation runs. */
	public @NotNull PlayerInfoMode getPlayerInfoMode() {
		return PlayerInfoMode.effective(playerInfoMode);
	}

	public void setPlayerInfoMode(@Nullable PlayerInfoMode mode) {
		playerInfoMode = PlayerInfoMode.effective(mode);
	}

	public @NotNull TeamColorMode getTeamColorMode() {
		return TeamColorMode.effective(teamColorMode);
	}

	public void setTeamColorMode(@Nullable TeamColorMode mode) {
		teamColorMode = TeamColorMode.effective(mode);
	}

	/**
	 * Returns the local direction-indicator placement with the safe fallback
	 * even if a deserializer or an older reflective path supplied {@code null}.
	 */
	public DirectionIndicatorPosition getDirectionIndicatorPosition() {
		return DirectionIndicatorPosition.effective(directionIndicatorPosition);
	}

	/** Stores the local placement preference; the model never derives it from the window size. */
	public void setDirectionIndicatorPosition(@Nullable DirectionIndicatorPosition position) {
		directionIndicatorPosition = DirectionIndicatorPosition.effective(position);
	}

	/**
	 * Returns the local entity-block geometry mode with the safe fallback even
	 * if an older deserializer or reflective path supplied {@code null}.
	 */
	public EntityBlockRenderMode getEntityBlockRenderMode() {
		return EntityBlockRenderMode.effective(entityBlockRenderMode);
	}

	/**
	 * Updates the live local setting immediately. This setter intentionally has
	 * no network or reconnect side effect.
	 */
	public void setEntityBlockRenderMode(@Nullable EntityBlockRenderMode mode) {
		this.entityBlockRenderMode = EntityBlockRenderMode.effective(mode);
	}

	/** Returns a usable local preference even before persisted nulls have been validated. */
	public LoggingProfile getLoggingProfile() {
		return loggingProfile == null ? ConfigDefaults.Client.LOGGING_PROFILE : loggingProfile;
	}

	/** Stores local preferences; runtime publication remains owned by the logging lifecycle. */
	public void setLoggingProfile(@Nullable LoggingProfile loggingProfile) {
		this.loggingProfile = loggingProfile == null ? ConfigDefaults.Client.LOGGING_PROFILE : loggingProfile;
		if (getLoggingProfile() != LoggingProfile.DEBUG) monitorHudEnabled = false;
	}

	/** Local HUD eligibility never changes the retained metric selection preferences. */
	public void setMonitorHudEnabled(boolean enabled) {
		monitorHudEnabled = enabled && getLoggingProfile() == LoggingProfile.DEBUG;
	}

	public MonitorMetricSelections getMonitorMetrics() {
		if (monitorMetrics == null) monitorMetrics = new MonitorMetricSelections();
		return monitorMetrics;
	}

	public void setMonitorMetrics(@Nullable MonitorMetricSelections selections) {
		monitorMetrics = selections == null ? new MonitorMetricSelections() : selections;
	}

	public BigDecimal getPingIconScale() {
		return pingIconScale == null ? ConfigDefaults.Client.PING_ICON_SCALE : pingIconScale;
	}

	public void setPingIconScale(@Nullable BigDecimal pingIconScale) {
		this.pingIconScale = ClientConfigBounds.clampMarkerScale(
			pingIconScale, ConfigDefaults.Client.PING_ICON_SCALE);
	}

	public BigDecimal getPingTargetTextScale() {
		return pingTargetTextScale == null ? ConfigDefaults.Client.PING_TARGET_TEXT_SCALE : pingTargetTextScale;
	}

	public void setPingTargetTextScale(@Nullable BigDecimal pingTargetTextScale) {
		this.pingTargetTextScale = ClientConfigBounds.clampMarkerScale(
			pingTargetTextScale, ConfigDefaults.Client.PING_TARGET_TEXT_SCALE);
	}

	public BigDecimal getPingDistanceTextScale() {
		return pingDistanceTextScale == null ? ConfigDefaults.Client.PING_DISTANCE_TEXT_SCALE : pingDistanceTextScale;
	}

	public void setPingDistanceTextScale(@Nullable BigDecimal pingDistanceTextScale) {
		this.pingDistanceTextScale = ClientConfigBounds.clampMarkerScale(
			pingDistanceTextScale, ConfigDefaults.Client.PING_DISTANCE_TEXT_SCALE);
	}

	public BigDecimal getPingExtraTextScale() {
		return pingExtraTextScale == null ? ConfigDefaults.Client.PING_EXTRA_TEXT_SCALE : pingExtraTextScale;
	}

	public void setPingExtraTextScale(@Nullable BigDecimal pingExtraTextScale) {
		this.pingExtraTextScale = ClientConfigBounds.clampMarkerScale(
			pingExtraTextScale, ConfigDefaults.Client.PING_EXTRA_TEXT_SCALE);
	}

	public BigDecimal getPingAuthorLabelScale() {
		return pingAuthorLabelScale == null ? ConfigDefaults.Client.PING_AUTHOR_LABEL_SCALE : pingAuthorLabelScale;
	}

	public void setPingAuthorLabelScale(@Nullable BigDecimal pingAuthorLabelScale) {
		this.pingAuthorLabelScale = ClientConfigBounds.clampMarkerScale(
			pingAuthorLabelScale, ConfigDefaults.Client.PING_AUTHOR_LABEL_SCALE);
	}

	public void setConfigurationNoticeSize(int configurationNoticeSize) {
		this.configurationNoticeSize = ClientConfigBounds.clampConfigurationNoticeSize(configurationNoticeSize);
	}

	public void setMaxTargetInfoLines(int maxTargetInfoLines) {
		this.maxTargetInfoLines = ClientConfigBounds.clampMaxTargetInfoLines(maxTargetInfoLines);
	}

	public void setDirectionIndicatorRadius(int directionIndicatorRadius) {
		this.directionIndicatorRadius = ClientConfigBounds.clampDirectionIndicatorRadius(directionIndicatorRadius);
	}

	public void setSafeZoneLeft(int safeZoneLeft) {
		this.safeZoneLeft = ClientConfigBounds.clampSafeZone(safeZoneLeft);
	}

	public void setSafeZoneRight(int safeZoneRight) {
		this.safeZoneRight = ClientConfigBounds.clampSafeZone(safeZoneRight);
	}

	public void setSafeZoneTop(int safeZoneTop) {
		this.safeZoneTop = ClientConfigBounds.clampSafeZone(safeZoneTop);
	}

	public void setSafeZoneBottom(int safeZoneBottom) {
		this.safeZoneBottom = ClientConfigBounds.clampSafeZone(safeZoneBottom);
	}

	public void setLongPressCompatibilityMode(boolean enabled) {
		longPressCompatibilityMode = enabled;
		if (enabled) {
			doubleClickDangerAngleDegrees = 0.0;
			if (spatialSelector != null) spatialSelector.setGestureSkipHoldEnabled(false);
		}
	}

	public void setDoubleClickDangerWindowMs(int doubleClickDangerWindowMs) {
		this.doubleClickDangerWindowMs = ClientConfigBounds.clampDoubleClickDangerWindowMs(doubleClickDangerWindowMs);
	}

	/**
	 * Keeps zero as the disabled value. While compatibility mode is active a
	 * non-zero request is rejected instead of being retained for later.
	 */
	public void setDoubleClickDangerAngleDegrees(double doubleClickDangerAngleDegrees) {
		double clamped = ClientConfigBounds.clampDoubleClickDangerAngleDegrees(doubleClickDangerAngleDegrees);
		this.doubleClickDangerAngleDegrees = longPressCompatibilityMode ? 0.0 : clamped;
	}

	public boolean isGestureSkipHoldEnabled() {
		return !longPressCompatibilityMode && spatialSelector != null && spatialSelector.isGestureSkipHoldEnabled();
	}

	public void setGestureSkipHoldEnabled(boolean enabled) {
		if (spatialSelector == null) spatialSelector = new SpatialSelectorSettings();
		spatialSelector.setGestureSkipHoldEnabled(enabled && !longPressCompatibilityMode);
	}

	public void setWheelOpacity(int wheelOpacity) {
		this.wheelOpacity = ClientConfigBounds.clampWheelOpacity(wheelOpacity);
	}

	public void setWheelTargetOpacity(int wheelTargetOpacity) {
		this.wheelTargetOpacity = ClientConfigBounds.clampWheelTargetOpacity(wheelTargetOpacity);
	}

	public void setWheelFontSize(int wheelFontSize) {
		this.wheelFontSize = ClientConfigBounds.clampWheelFontSize(wheelFontSize);
	}

	public void setWheelTargetFontSize(int wheelTargetFontSize) {
		this.wheelTargetFontSize = ClientConfigBounds.clampWheelTargetFontSize(wheelTargetFontSize);
	}

	public void setBlockDisplayWhitelist(@Nullable List<@Nullable String> entries) {
		@Unmodifiable List<String> copy = validatedEntries(entries, "blockDisplayWhitelist");
		BlockDisplayPolicy nextPolicy = BlockDisplayPolicy.compile(copy, blockShapeBlacklist);
		blockDisplayWhitelist = copy;
		blockDisplayPolicy = nextPolicy;
	}

	public void setBlockShapeBlacklist(@Nullable List<@Nullable String> entries) {
		@Unmodifiable List<String> copy = validatedEntries(entries, "blockShapeBlacklist");
		BlockDisplayPolicy nextPolicy = BlockDisplayPolicy.compile(blockDisplayWhitelist, copy);
		blockShapeBlacklist = copy;
		blockDisplayPolicy = nextPolicy;
	}

	public BlockDisplayPolicy getBlockDisplayPolicy() {
		return blockDisplayPolicy;
	}

	private static @Unmodifiable List<String> validatedEntries(@Nullable List<@Nullable String> entries, String fieldName) {
		BlockDisplayWhitelist.validateEntries(entries, fieldName);
		return List.copyOf(entries);
	}

	@Override
	public void validate() {
		validate((key, supplied, effective) -> logClamp(key,
			SafeDiagnosticValue.number(supplied), SafeDiagnosticValue.number(effective)));
	}

	private static void logClamp(String key, SafeDiagnosticValue supplied, SafeDiagnosticValue effective) {
		Diagnostics.client().atNormal().site("config/client-clamp")
			.warn("PingForIt clamped a client configuration value to its allowed range (key={}, supplied={}, effective={}).",
				SafeDiagnosticValue.code(key), supplied, effective);
	}

	static String formatClampWarning(String key, int suppliedValue, int effectiveValue) {
		return "Client config value clamped: key=%s, supplied=%d, effective=%d"
			.formatted(key, suppliedValue, effectiveValue);
	}

	void validate(ClampWarningSink warningSink) {
		loggingProfile = getLoggingProfile();
		if (loggingProfile != LoggingProfile.DEBUG) monitorHudEnabled = false;
		cooldownFeedback = getCooldownFeedback();
		playerInfoMode = getPlayerInfoMode();
		teamColorMode = getTeamColorMode();
		directionIndicatorPosition = getDirectionIndicatorPosition();
		if (monitorMetrics == null) monitorMetrics = new MonitorMetricSelections();
		// Gson maps unknown enum names to null. Recover them locally so malformed
		// client data never selects a new geometry route accidentally.
		entityBlockRenderMode = EntityBlockRenderMode.effective(entityBlockRenderMode);

		if (spatialSelector == null) spatialSelector = new SpatialSelectorSettings();
		spatialSelector.validate();
		if (longPressCompatibilityMode) spatialSelector.setGestureSkipHoldEnabled(false);

		final int suppliedPingDistance = pingDistance;
		final int suppliedRaycastDistance = raycastDistance;
		final int suppliedWheelHoldMillis = wheelHoldMillis;
		final int suppliedLongPressCompatibilitySliceMillis = longPressCompatibilitySliceMillis;
		final int suppliedCancelHalfConeAngleDegrees = cancelHalfConeAngleDegrees;
		final int suppliedDoubleClickDangerWindowMs = doubleClickDangerWindowMs;
		final int suppliedWheelOpacity = wheelOpacity;
		final int suppliedWheelTargetOpacity = wheelTargetOpacity;
		final int suppliedWheelFontSize = wheelFontSize;
		final int suppliedWheelTargetFontSize = wheelTargetFontSize;
		final int suppliedConfigurationNoticeSize = configurationNoticeSize;
		final int suppliedMarkerDisplayDuration = markerDisplayDuration;
		final int suppliedMaxTargetInfoLines = maxTargetInfoLines;
		final int suppliedDirectionIndicatorRadius = directionIndicatorRadius;
		final int suppliedSafeZoneLeft = safeZoneLeft;
		final int suppliedSafeZoneRight = safeZoneRight;
		final int suppliedSafeZoneTop = safeZoneTop;
		final int suppliedSafeZoneBottom = safeZoneBottom;

		pingDistance = ClientConfigBounds.clampPingDistance(pingDistance);
		warnIfChanged(warningSink, "pingDistance", suppliedPingDistance, pingDistance);

		raycastDistance = ClientConfigBounds.clampRaycastDistance(raycastDistance);
		warnIfChanged(warningSink, "raycastDistance", suppliedRaycastDistance, raycastDistance);

		wheelHoldMillis = ClientConfigBounds.clampWheelHoldMillis(wheelHoldMillis);
		warnIfChanged(
			warningSink,
			"wheelHoldMillis",
			suppliedWheelHoldMillis,
			wheelHoldMillis);

		longPressCompatibilitySliceMillis = ClientConfigBounds.clampLongPressCompatibilitySliceMillis(
			longPressCompatibilitySliceMillis,
			wheelHoldMillis);
		warnIfChanged(
			warningSink,
			"longPressCompatibilitySliceMillis",
			suppliedLongPressCompatibilitySliceMillis,
			longPressCompatibilitySliceMillis);

		cancelHalfConeAngleDegrees = ClientConfigBounds.clampCancelHalfConeAngleDegrees(cancelHalfConeAngleDegrees);
		warnIfChanged(
			warningSink,
			"cancelHalfConeAngleDegrees",
			suppliedCancelHalfConeAngleDegrees,
			cancelHalfConeAngleDegrees);

		doubleClickDangerWindowMs = ClientConfigBounds.clampDoubleClickDangerWindowMs(doubleClickDangerWindowMs);
		warnIfChanged(
			warningSink,
			"doubleClickDangerWindowMs",
			suppliedDoubleClickDangerWindowMs,
			doubleClickDangerWindowMs);

		doubleClickDangerAngleDegrees =
			ClientConfigBounds.clampDoubleClickDangerAngleDegrees(doubleClickDangerAngleDegrees);
		if (longPressCompatibilityMode) doubleClickDangerAngleDegrees = 0.0;

		wheelOpacity = ClientConfigBounds.clampWheelOpacity(wheelOpacity);
		warnIfChanged(warningSink, "wheelOpacity", suppliedWheelOpacity, wheelOpacity);

		wheelTargetOpacity = ClientConfigBounds.clampWheelTargetOpacity(wheelTargetOpacity);
		warnIfChanged(warningSink, "wheelTargetOpacity", suppliedWheelTargetOpacity, wheelTargetOpacity);

		wheelFontSize = ClientConfigBounds.clampWheelFontSize(wheelFontSize);
		warnIfChanged(warningSink, "wheelFontSize", suppliedWheelFontSize, wheelFontSize);

		wheelTargetFontSize = ClientConfigBounds.clampWheelTargetFontSize(wheelTargetFontSize);
		warnIfChanged(warningSink, "wheelTargetFontSize", suppliedWheelTargetFontSize, wheelTargetFontSize);

		pingIconScale = validateMarkerScale(
			"pingIconScale", pingIconScale, ConfigDefaults.Client.PING_ICON_SCALE);
		pingTargetTextScale = validateMarkerScale(
			"pingTargetTextScale", pingTargetTextScale, ConfigDefaults.Client.PING_TARGET_TEXT_SCALE);
		pingDistanceTextScale = validateMarkerScale(
			"pingDistanceTextScale", pingDistanceTextScale, ConfigDefaults.Client.PING_DISTANCE_TEXT_SCALE);
		pingExtraTextScale = validateMarkerScale(
			"pingExtraTextScale", pingExtraTextScale, ConfigDefaults.Client.PING_EXTRA_TEXT_SCALE);
		pingAuthorLabelScale = validateMarkerScale(
			"pingAuthorLabelScale", pingAuthorLabelScale, ConfigDefaults.Client.PING_AUTHOR_LABEL_SCALE);

		configurationNoticeSize = ClientConfigBounds.clampConfigurationNoticeSize(configurationNoticeSize);
		warnIfChanged(
			warningSink,
			"configurationNoticeSize",
			suppliedConfigurationNoticeSize,
			configurationNoticeSize);

		markerDisplayDuration = ClientConfigBounds.clampMarkerDisplayDuration(markerDisplayDuration);
		warnIfChanged(
			warningSink,
			"markerDisplayDuration",
			suppliedMarkerDisplayDuration,
			markerDisplayDuration);

		maxTargetInfoLines = ClientConfigBounds.clampMaxTargetInfoLines(maxTargetInfoLines);
		warnIfChanged(
			warningSink,
			"maxTargetInfoLines",
			suppliedMaxTargetInfoLines,
			maxTargetInfoLines);

		directionIndicatorRadius = ClientConfigBounds.clampDirectionIndicatorRadius(directionIndicatorRadius);
		warnIfChanged(
			warningSink,
			"directionIndicatorRadius",
			suppliedDirectionIndicatorRadius,
			directionIndicatorRadius);

		safeZoneLeft = ClientConfigBounds.clampSafeZone(safeZoneLeft);
		warnIfChanged(warningSink, "safeZoneLeft", suppliedSafeZoneLeft, safeZoneLeft);

		safeZoneRight = ClientConfigBounds.clampSafeZone(safeZoneRight);
		warnIfChanged(warningSink, "safeZoneRight", suppliedSafeZoneRight, safeZoneRight);

		safeZoneTop = ClientConfigBounds.clampSafeZone(safeZoneTop);
		warnIfChanged(warningSink, "safeZoneTop", suppliedSafeZoneTop, safeZoneTop);

		safeZoneBottom = ClientConfigBounds.clampSafeZone(safeZoneBottom);
		warnIfChanged(warningSink, "safeZoneBottom", suppliedSafeZoneBottom, safeZoneBottom);

		if (channel.length() > MAX_CHANNEL_LENGTH) {
			channel = channel.substring(0, MAX_CHANNEL_LENGTH);
		}

		for (Map.Entry<String, String> entry : serverChannels.entrySet()) {
			final var channel = entry.getValue();

			if (channel.length() > MAX_CHANNEL_LENGTH) {
				entry.setValue(channel.substring(0, MAX_CHANNEL_LENGTH));
			}
		}

		@Unmodifiable List<String> validatedWhitelist = validatedEntries(blockDisplayWhitelist, "blockDisplayWhitelist");
		@Unmodifiable List<String> validatedBlacklist = validatedEntries(blockShapeBlacklist, "blockShapeBlacklist");
		blockDisplayWhitelist = validatedWhitelist;
		blockShapeBlacklist = validatedBlacklist;
		blockDisplayPolicy = BlockDisplayPolicy.compile(validatedWhitelist, validatedBlacklist);
	}

	private static BigDecimal validateMarkerScale(
		String key,
		@Nullable BigDecimal supplied,
		BigDecimal defaultValue) {
		BigDecimal effective = ClientConfigBounds.clampMarkerScale(supplied, defaultValue);
		// Dropping trailing zeros changes the representation, not the multiplier.
		if (supplied != null && supplied.compareTo(effective) != 0) {
			logClamp(key, SafeDiagnosticValue.number(supplied), SafeDiagnosticValue.number(effective));
		}
		return effective;
	}

	private static void warnIfChanged(
		ClampWarningSink warningSink,
		String key,
		int suppliedValue,
		int effectiveValue) {
		if (suppliedValue != effectiveValue) {
			warningSink.warn(key, suppliedValue, effectiveValue);
		}
	}

	@Override
	public void onUpdate() {
		if (longPressCompatibilityMode) doubleClickDangerAngleDegrees = 0.0;
		if (longPressCompatibilityMode && spatialSelector != null) spatialSelector.setGestureSkipHoldEnabled(false);
		blockDisplayPolicy = BlockDisplayPolicy.compile(blockDisplayWhitelist, blockShapeBlacklist);
		Diagnostics.client().atDebug().site("config/client-update").debug(
			() -> "The client updated its wheel settings (wheelHoldMillis=%d, longPressCompatibilityMode=%s, longPressCompatibilitySliceMillis=%d, cancelHalfConeAngleDegrees=%d, doubleClickDangerWindowMs=%d, doubleClickDangerAngleDegrees=%s, wheelOpacity=%d, wheelTargetOpacity=%d, wheelFontSize=%d, wheelTargetFontSize=%d, configurationNoticeSize=%d, spatialSelector=%s)."
				.formatted(
					wheelHoldMillis,
					longPressCompatibilityMode,
					getEffectiveLongPressCompatibilitySliceMillis(),
					cancelHalfConeAngleDegrees,
					doubleClickDangerWindowMs,
					doubleClickDangerAngleDegrees,
					wheelOpacity,
					wheelTargetOpacity,
					wheelFontSize,
					wheelTargetFontSize,
					configurationNoticeSize,
					spatialSelector));

		if (Game != null) {
			IPlatformNetworkService.INSTANCE.sendToServer(new UpdateChannelC2SPacket(getChannel()));
		}
	}

	@Override
	public boolean recoverInvalidOnLoad() {
		return true;
	}

	public static final ConfigHandler<ClientConfig> HANDLER = ConfigHandler.of(ClientConfig.class, ".json", ConfigRuntime.client());
}

@FunctionalInterface
interface ClampWarningSink {
	void warn(String key, int suppliedValue, int effectiveValue);
}
