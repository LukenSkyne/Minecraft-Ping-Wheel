package nx.pingwheel.common.config;

import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;

/**
 * Client-local spatial selector preferences. Distances are GUI pixels,
 * durations are milliseconds, and the precise capture period is ticks. Missing
 * JSON members receive model defaults; legacy wheel radii are never a source
 * for these values.
 *
 * <p>The stroke bounds the effective deadzone maximum and the effective root
 * distance minimum. Lowering it clamps the current deadzone and lowers the
 * root distance floor; raising it does not restore an earlier deadzone and
 * raises the current root distance to the new floor.
 *
 * <p>{@link #snapshot()} supplies a validated immutable set for one held
 * gesture. Editing the live configuration cannot change an existing snapshot.
 */
@Getter
@Setter
@ToString
@EqualsAndHashCode
public final class SpatialSelectorSettings {

	public static final int MIN_DEADZONE = 10;
	/** Absolute cap; the effective maximum is {@link #maxDeadzone()}. */
	public static final int MAX_DEADZONE = 60;
	public static final int DEFAULT_DEADZONE = ConfigDefaults.Client.SpatialSelector.DEADZONE;
	public static final int DEADZONE_STEP = 1;

	public static final int MIN_STROKE = 30;
	public static final int MAX_STROKE = 100;
	public static final int DEFAULT_STROKE = ConfigDefaults.Client.SpatialSelector.STROKE;
	public static final int STROKE_STEP = 1;

	/** Entry Dwell; stored values are not quantized to the editing stops. */
	public static final int MIN_DWELL_MILLIS = EntryDwellScale.valueAt(0);
	public static final int MAX_DWELL_MILLIS = EntryDwellScale.valueAt(EntryDwellScale.LAST_INDEX);
	public static final int DEFAULT_DWELL_MILLIS = ConfigDefaults.Client.SpatialSelector.DWELL_MILLIS;

	/** Absolute visual root-node distance floor; the effective minimum is {@link #minRootDistance()}. */
	public static final int MIN_ROOT_DISTANCE = 32;
	public static final int MAX_ROOT_DISTANCE = 120;
	public static final int DEFAULT_ROOT_DISTANCE = ConfigDefaults.Client.SpatialSelector.ROOT_DISTANCE;
	public static final int ROOT_DISTANCE_STEP = 1;

	/** Non-root visual radius, relative to the viewport-derived orbit. */
	public static final BigDecimal MIN_SUBMENU_RADIUS_SCALE = new BigDecimal("1.0");
	public static final BigDecimal MAX_SUBMENU_RADIUS_SCALE = new BigDecimal("4.0");
	public static final BigDecimal DEFAULT_SUBMENU_RADIUS_SCALE = ConfigDefaults.Client.SpatialSelector.SUBMENU_RADIUS_SCALE;
	public static final BigDecimal SUBMENU_RADIUS_SCALE_STEP = new BigDecimal("0.1");

	/** Maximum inventory content-panel dimensions relative to the GUI viewport. */
	public static final BigDecimal MIN_INVENTORY_MAX_WIDTH_FRACTION = new BigDecimal("0.2");
	public static final BigDecimal MAX_INVENTORY_MAX_WIDTH_FRACTION = new BigDecimal("0.8");
	public static final BigDecimal DEFAULT_INVENTORY_MAX_WIDTH_FRACTION = ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_WIDTH_FRACTION;
	public static final BigDecimal INVENTORY_MAX_WIDTH_FRACTION_STEP = new BigDecimal("0.05");
	public static final BigDecimal MIN_INVENTORY_MAX_HEIGHT_FRACTION = new BigDecimal("0.3");
	public static final BigDecimal MAX_INVENTORY_MAX_HEIGHT_FRACTION = new BigDecimal("0.95");
	public static final BigDecimal DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION = ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_HEIGHT_FRACTION;
	public static final BigDecimal INVENTORY_MAX_HEIGHT_FRACTION_STEP = new BigDecimal("0.05");

	/** Back Dwell follows the exact Entry Dwell in the same held snapshot. */
	public static final int FOLLOW_ENTRY_DWELL_MILLIS = -1;
	public static final int MIN_HOVER_MILLIS = MIN_DWELL_MILLIS;
	public static final int MAX_HOVER_MILLIS = MAX_DWELL_MILLIS;
	public static final int DEFAULT_HOVER_MILLIS = ConfigDefaults.Client.SpatialSelector.HOVER_MILLIS;
	public static final boolean DEFAULT_BACK_GESTURE_AWARENESS_DISABLED =
		ConfigDefaults.Client.SpatialSelector.BACK_GESTURE_AWARENESS_DISABLED;

	/** Content property/item intent menus are opt-in and disabled by default. */
	public static final boolean DEFAULT_CONTENT_INTENT_ENABLED = ConfigDefaults.Client.SpatialSelector.CONTENT_INTENT_ENABLED;

	/** New configurations and unrecognized modes use Free. */
	public static final @NotNull InventoryInteractionMode DEFAULT_INVENTORY_INTERACTION_MODE =
		ConfigDefaults.Client.SpatialSelector.INVENTORY_INTERACTION_MODE;

	/** Inventory selection remains closed after the first release unless opted in. */
	public static final boolean DEFAULT_INVENTORY_SELECTION_STAY_OPEN_ENABLED = ConfigDefaults.Client.SpatialSelector.INVENTORY_SELECTION_STAY_OPEN_ENABLED;

	public static final int MIN_GESTURE_SKIP_HOLD_MILLIS = 25;
	public static final int MAX_GESTURE_SKIP_HOLD_MILLIS = 200;
	public static final int DEFAULT_GESTURE_SKIP_HOLD_MILLIS = ConfigDefaults.Client.SpatialSelector.GESTURE_SKIP_HOLD_MILLIS;
	public static final int GESTURE_SKIP_HOLD_MILLIS_STEP = 5;

	/** Precise live-capture period in ticks; one tick captures without an interval. */
	public static final int MIN_PRECISE_CAPTURE_PERIOD_TICKS = 1;
	public static final int MAX_PRECISE_CAPTURE_PERIOD_TICKS = 50;
	public static final int DEFAULT_PRECISE_CAPTURE_PERIOD_TICKS = ConfigDefaults.Client.SpatialSelector.PRECISE_CAPTURE_PERIOD_TICKS;
	public static final int PRECISE_CAPTURE_PERIOD_TICKS_STEP = 1;

	/** Shared pointer/option trail retained-point cap; not a duration or GUI arc length. */
	public static final int MIN_TRAIL_LENGTH = 16;
	public static final int MAX_TRAIL_LENGTH = 512;
	public static final int DEFAULT_TRAIL_LENGTH = ConfigDefaults.Client.SpatialSelector.TRAIL_LENGTH;
	public static final int TRAIL_LENGTH_STEP = 1;

	/** Independent trail opacity; zero hides only the trail. */
	public static final int MIN_TRAIL_OPACITY = 0;
	public static final int MAX_TRAIL_OPACITY = 150;
	public static final int DEFAULT_TRAIL_OPACITY = ConfigDefaults.Client.SpatialSelector.TRAIL_OPACITY;
	public static final int TRAIL_OPACITY_STEP = 5;

	/** Local virtual-pointer sensitivity; stored values are not quantized to these stops. */
	public static final BigDecimal MIN_VIRTUAL_POINTER_SENSITIVITY = VirtualPointerSensitivityScale.valueAt(0);
	public static final BigDecimal MAX_VIRTUAL_POINTER_SENSITIVITY =
		VirtualPointerSensitivityScale.valueAt(VirtualPointerSensitivityScale.LAST_INDEX);
	public static final BigDecimal DEFAULT_VIRTUAL_POINTER_SENSITIVITY =
		ConfigDefaults.Client.SpatialSelector.VIRTUAL_POINTER_SENSITIVITY;

	/** Scales automatic scrolling when the pointer moves above or below the list in Free. */
	public static final @NotNull BigDecimal DEFAULT_INVENTORY_EDGE_SCROLL_RATE =
		ConfigDefaults.Client.SpatialSelector.INVENTORY_EDGE_SCROLL_RATE;

	/** Sets how far one wheel step moves the list in Free before acceleration. */
	public static final @NotNull BigDecimal DEFAULT_INVENTORY_WHEEL_SENSITIVITY =
		ConfigDefaults.Client.SpatialSelector.INVENTORY_WHEEL_SENSITIVITY;

	/** Zero disables wheel acceleration. A positive percentage sets the maximum extra distance per step. */
	public static final @NotNull BigDecimal MIN_INVENTORY_WHEEL_ACCELERATION =
		InventoryWheelAccelerationScale.valueAt(0);
	public static final @NotNull BigDecimal MAX_INVENTORY_WHEEL_ACCELERATION =
		InventoryWheelAccelerationScale.valueAt(InventoryWheelAccelerationScale.LAST_INDEX);
	public static final @NotNull BigDecimal DEFAULT_INVENTORY_WHEEL_ACCELERATION =
		ConfigDefaults.Client.SpatialSelector.INVENTORY_WHEEL_ACCELERATION;

	private int deadzone = ConfigDefaults.Client.SpatialSelector.DEADZONE;
	private int stroke = ConfigDefaults.Client.SpatialSelector.STROKE;
	private int dwellMillis = ConfigDefaults.Client.SpatialSelector.DWELL_MILLIS;
	private int rootDistance = ConfigDefaults.Client.SpatialSelector.ROOT_DISTANCE;
	private @Nullable BigDecimal submenuRadiusScale = ConfigDefaults.Client.SpatialSelector.SUBMENU_RADIUS_SCALE;
	private @Nullable BigDecimal inventoryMaxWidthFraction = ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_WIDTH_FRACTION;
	private @Nullable BigDecimal inventoryMaxHeightFraction = ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_HEIGHT_FRACTION;
	@SerializedName("hoverEnabled")
	private boolean backGestureAwarenessDisabled = DEFAULT_BACK_GESTURE_AWARENESS_DISABLED;
	/** -1 follows Entry Dwell; the adapter keeps only an exact -1 as that sentinel. */
	@JsonAdapter(HoverMillisJsonAdapter.class)
	private int hoverMillis = DEFAULT_HOVER_MILLIS;
	private boolean showTrail = ConfigDefaults.Client.SpatialSelector.SHOW_TRAIL;
	private int trailLength = ConfigDefaults.Client.SpatialSelector.TRAIL_LENGTH;
	private int trailOpacity = ConfigDefaults.Client.SpatialSelector.TRAIL_OPACITY;
	private boolean reduceMotion = ConfigDefaults.Client.SpatialSelector.REDUCE_MOTION;
	private boolean highContrastEnabled = ConfigDefaults.Client.SpatialSelector.HIGH_CONTRAST_ENABLED;
	private int preciseCapturePeriodTicks = ConfigDefaults.Client.SpatialSelector.PRECISE_CAPTURE_PERIOD_TICKS;
	private boolean contentIntentEnabled = ConfigDefaults.Client.SpatialSelector.CONTENT_INTENT_ENABLED;
	private @Nullable InventoryInteractionMode inventoryInteractionMode =
		ConfigDefaults.Client.SpatialSelector.INVENTORY_INTERACTION_MODE;
	private boolean inventorySelectionStayOpenEnabled = ConfigDefaults.Client.SpatialSelector.INVENTORY_SELECTION_STAY_OPEN_ENABLED;
	private boolean gestureSkipHoldEnabled = ConfigDefaults.Client.SpatialSelector.GESTURE_SKIP_HOLD_ENABLED;
	private int gestureSkipHoldMillis = ConfigDefaults.Client.SpatialSelector.GESTURE_SKIP_HOLD_MILLIS;
	@SerializedName("gestureSelectionModeEnabled")
	private boolean gestureAwarenessEnabled = ConfigDefaults.Client.SpatialSelector.GESTURE_AWARENESS_ENABLED;
	private @Nullable BigDecimal virtualPointerSensitivity = ConfigDefaults.Client.SpatialSelector.VIRTUAL_POINTER_SENSITIVITY;
	private @Nullable BigDecimal inventoryEdgeScrollRate = DEFAULT_INVENTORY_EDGE_SCROLL_RATE;
	private @Nullable BigDecimal inventoryWheelSensitivity = DEFAULT_INVENTORY_WHEEL_SENSITIVITY;
	private @Nullable BigDecimal inventoryWheelAcceleration = DEFAULT_INVENTORY_WHEEL_ACCELERATION;

	/**
	 * Clamps numeric preferences without changing boolean choices. The stroke is
	 * normalized first because it bounds the effective center deadzone and the
	 * effective root distance minimum.
	 */
	public void validate() {
		stroke = clampStroke(stroke);
		deadzone = clampDeadzone(deadzone, stroke);
		dwellMillis = clampDwellMillis(dwellMillis);
		rootDistance = clampRootDistance(rootDistance, stroke);
		submenuRadiusScale = clampSubmenuRadiusScale(submenuRadiusScale);
		inventoryMaxWidthFraction = clampInventoryMaxWidthFraction(inventoryMaxWidthFraction);
		inventoryMaxHeightFraction = clampInventoryMaxHeightFraction(inventoryMaxHeightFraction);
		hoverMillis = clampHoverMillis(hoverMillis);
		preciseCapturePeriodTicks = clampPreciseCapturePeriodTicks(preciseCapturePeriodTicks);
		trailLength = clampTrailLength(trailLength);
		trailOpacity = clampTrailOpacity(trailOpacity);
		gestureSkipHoldMillis = clampGestureSkipHoldMillis(gestureSkipHoldMillis);
		virtualPointerSensitivity = clampVirtualPointerSensitivity(virtualPointerSensitivity);
		inventoryEdgeScrollRate = clampInventoryEdgeScrollRate(inventoryEdgeScrollRate);
		inventoryWheelSensitivity = clampInventoryWheelSensitivity(inventoryWheelSensitivity);
		inventoryWheelAcceleration = clampInventoryWheelAcceleration(inventoryWheelAcceleration);
		inventoryInteractionMode = getInventoryInteractionMode();
	}

	public void setDeadzone(int value) { deadzone = clampDeadzone(value, stroke); }

	/**
	 * Lowering the stroke also lowers the current deadzone; raising it does not
	 * restore an earlier deadzone. Raising the stroke raises the current root
	 * distance to the new minimum; lowering it leaves the root distance alone.
	 */
	public void setStroke(int value) {
		stroke = clampStroke(value);
		deadzone = clampDeadzone(deadzone, stroke);
		rootDistance = clampRootDistance(rootDistance, stroke);
	}
	public void setDwellMillis(int value) { dwellMillis = clampDwellMillis(value); }
	public void setRootDistance(int value) { rootDistance = clampRootDistance(value, stroke); }
	public void setSubmenuRadiusScale(@Nullable BigDecimal value) { submenuRadiusScale = clampSubmenuRadiusScale(value); }
	public void setInventoryMaxWidthFraction(@Nullable BigDecimal value) { inventoryMaxWidthFraction = clampInventoryMaxWidthFraction(value); }
	public void setInventoryMaxHeightFraction(@Nullable BigDecimal value) { inventoryMaxHeightFraction = clampInventoryMaxHeightFraction(value); }
	public void setHoverMillis(int value) { hoverMillis = clampHoverMillis(value); }
	public void setPreciseCapturePeriodTicks(int value) { preciseCapturePeriodTicks = clampPreciseCapturePeriodTicks(value); }
	public void setTrailLength(int value) { trailLength = clampTrailLength(value); }
	public void setTrailOpacity(int value) { trailOpacity = clampTrailOpacity(value); }
	public void setGestureSkipHoldMillis(int value) { gestureSkipHoldMillis = clampGestureSkipHoldMillis(value); }
	public void setVirtualPointerSensitivity(@Nullable BigDecimal value) {
		virtualPointerSensitivity = clampVirtualPointerSensitivity(value);
	}
	public void setInventoryEdgeScrollRate(@Nullable BigDecimal value) {
		inventoryEdgeScrollRate = clampInventoryEdgeScrollRate(value);
	}
	public void setInventoryWheelSensitivity(@Nullable BigDecimal value) {
		inventoryWheelSensitivity = clampInventoryWheelSensitivity(value);
	}
	public void setInventoryWheelAcceleration(@Nullable BigDecimal value) {
		inventoryWheelAcceleration = clampInventoryWheelAcceleration(value);
	}

	/**
	 * Inclusive upper bound for a deadzone at the current stroke, after clamping
	 * the stroke. Editing surfaces can use it without duplicating the coupling.
	 */
	public int maxDeadzone() {
		return maxDeadzoneForStroke(stroke);
	}

	/** Always non-null, canonical and inside the supported range, even before validation. */
	public @NotNull BigDecimal getVirtualPointerSensitivity() {
		return clampVirtualPointerSensitivity(virtualPointerSensitivity);
	}

	/** Always non-null, canonical and inside the supported range, even before validation. */
	public @NotNull BigDecimal getInventoryEdgeScrollRate() {
		return clampInventoryEdgeScrollRate(inventoryEdgeScrollRate);
	}

	/** Always non-null, canonical and inside the supported range, even before validation. */
	public @NotNull BigDecimal getInventoryWheelSensitivity() {
		return clampInventoryWheelSensitivity(inventoryWheelSensitivity);
	}

	/** Always non-null, canonical and inside the supported range, even before validation. */
	public @NotNull BigDecimal getInventoryWheelAcceleration() {
		return clampInventoryWheelAcceleration(inventoryWheelAcceleration);
	}

	/** Returns {@link InventoryInteractionMode#FREE} for a missing, null or unknown mode. */
	public @NotNull InventoryInteractionMode getInventoryInteractionMode() {
		return InventoryInteractionMode.effective(inventoryInteractionMode);
	}

	public void setInventoryInteractionMode(@Nullable InventoryInteractionMode mode) {
		inventoryInteractionMode = InventoryInteractionMode.effective(mode);
	}

	public static int clampGestureSkipHoldMillis(int value) {
		return Math.clamp(value, MIN_GESTURE_SKIP_HOLD_MILLIS, MAX_GESTURE_SKIP_HOLD_MILLIS);
	}

	/** Maximum center deadzone for a stroke, clamping the stroke first; equality is valid. */
	private static int maxDeadzoneForStroke(int stroke) {
		return Math.min(MAX_DEADZONE, clampStroke(stroke));
	}

	public static int clampDeadzone(int value, int stroke) {
		return Math.clamp(value, MIN_DEADZONE, maxDeadzoneForStroke(stroke));
	}

	public static int clampStroke(int value) {
		return Math.clamp(value, MIN_STROKE, MAX_STROKE);
	}

	public static int clampDwellMillis(int value) {
		return Math.clamp(value, MIN_DWELL_MILLIS, MAX_DWELL_MILLIS);
	}

	/** Inclusive minimum root distance at the current stroke, after clamping the stroke. */
	public int minRootDistance() {
		return minRootDistanceForStroke(stroke);
	}

	/** Minimum root distance for a stroke, clamping the stroke first; equality is valid. */
	private static int minRootDistanceForStroke(int stroke) {
		return Math.max(MIN_ROOT_DISTANCE, clampStroke(stroke));
	}

	/**
	 * Absolute-range clamp for callers that need only the global bounds; model
	 * and editing paths use the stroke-aware form. Delegating at
	 * {@link #MIN_STROKE} keeps the absolute floor as the effective minimum.
	 */
	public static int clampRootDistance(int value) {
		return clampRootDistance(value, MIN_STROKE);
	}

	public static int clampRootDistance(int value, int stroke) {
		return Math.clamp(value, minRootDistanceForStroke(stroke), MAX_ROOT_DISTANCE);
	}

	public static BigDecimal clampSubmenuRadiusScale(@Nullable BigDecimal value) {
		if (value == null) return ConfigDefaults.Client.SpatialSelector.SUBMENU_RADIUS_SCALE;
		if (value.compareTo(MIN_SUBMENU_RADIUS_SCALE) < 0) return MIN_SUBMENU_RADIUS_SCALE;
		if (value.compareTo(MAX_SUBMENU_RADIUS_SCALE) > 0) return MAX_SUBMENU_RADIUS_SCALE;

		BigDecimal stripped = value.stripTrailingZeros();
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

	/** Missing or null values gain the exact default; interior values stay exact. */
	public static @NotNull BigDecimal clampVirtualPointerSensitivity(@Nullable BigDecimal value) {
		return clampMultiplier(value, ConfigDefaults.Client.SpatialSelector.VIRTUAL_POINTER_SENSITIVITY);
	}

	/** Uses the default edge scroll rate when the value is missing. */
	public static @NotNull BigDecimal clampInventoryEdgeScrollRate(@Nullable BigDecimal value) {
		return clampMultiplier(value, DEFAULT_INVENTORY_EDGE_SCROLL_RATE);
	}

	/** Uses the default wheel sensitivity when the value is missing. */
	public static @NotNull BigDecimal clampInventoryWheelSensitivity(@Nullable BigDecimal value) {
		return clampMultiplier(value, DEFAULT_INVENTORY_WHEEL_SENSITIVITY);
	}

	/** Keeps fractional percentages within the allowed range. */
	public static @NotNull BigDecimal clampInventoryWheelAcceleration(@Nullable BigDecimal value) {
		return clampMultiplier(value, DEFAULT_INVENTORY_WHEEL_ACCELERATION,
			MIN_INVENTORY_WHEEL_ACCELERATION, MAX_INVENTORY_WHEEL_ACCELERATION);
	}

	/** Pointer sensitivity, edge scroll rate and wheel sensitivity share this range. */
	private static @NotNull BigDecimal clampMultiplier(
		@Nullable BigDecimal value, @NotNull BigDecimal defaultValue
	) {
		return clampMultiplier(value, defaultValue,
			MIN_VIRTUAL_POINTER_SENSITIVITY, MAX_VIRTUAL_POINTER_SENSITIVITY);
	}

	/** Uses the default for null and clamps out-of-range values without rounding to slider stops. */
	private static @NotNull BigDecimal clampMultiplier(
		@Nullable BigDecimal value, @NotNull BigDecimal defaultValue,
		@NotNull BigDecimal minimum, @NotNull BigDecimal maximum
	) {
		if (value == null) return defaultValue;
		if (value.compareTo(minimum) < 0) return minimum;
		if (value.compareTo(maximum) > 0) return maximum;

		@NotNull BigDecimal stripped = value.stripTrailingZeros();
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

	public static int clampHoverMillis(int value) {
		return value == FOLLOW_ENTRY_DWELL_MILLIS ? value : Math.clamp(value, MIN_HOVER_MILLIS, MAX_HOVER_MILLIS);
	}

	public static BigDecimal clampInventoryMaxWidthFraction(@Nullable BigDecimal value) {
		if (value == null) return ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_WIDTH_FRACTION;
		if (value.compareTo(MIN_INVENTORY_MAX_WIDTH_FRACTION) < 0) return MIN_INVENTORY_MAX_WIDTH_FRACTION;
		if (value.compareTo(MAX_INVENTORY_MAX_WIDTH_FRACTION) > 0) return MAX_INVENTORY_MAX_WIDTH_FRACTION;

		return value.stripTrailingZeros();
	}

	public static BigDecimal clampInventoryMaxHeightFraction(@Nullable BigDecimal value) {
		if (value == null) return ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_HEIGHT_FRACTION;
		if (value.compareTo(MIN_INVENTORY_MAX_HEIGHT_FRACTION) < 0) return MIN_INVENTORY_MAX_HEIGHT_FRACTION;
		if (value.compareTo(MAX_INVENTORY_MAX_HEIGHT_FRACTION) > 0) return MAX_INVENTORY_MAX_HEIGHT_FRACTION;

		return value.stripTrailingZeros();
	}

	public static int clampPreciseCapturePeriodTicks(int value) {
		return Math.clamp(value, MIN_PRECISE_CAPTURE_PERIOD_TICKS, MAX_PRECISE_CAPTURE_PERIOD_TICKS);
	}

	public static int clampTrailLength(int value) {
		return Math.clamp(value, MIN_TRAIL_LENGTH, MAX_TRAIL_LENGTH);
	}

	public static int clampTrailOpacity(int value) {
		return Math.clamp(value, MIN_TRAIL_OPACITY, MAX_TRAIL_OPACITY);
	}

	/** Safe even before validation of a deserialized object; does not mutate it. */
	public SpatialSelectorSettings.@NotNull Snapshot snapshot() {
		int clampedStroke = clampStroke(stroke);
		return new Snapshot(clampDeadzone(deadzone, clampedStroke), clampedStroke,
			clampDwellMillis(dwellMillis), clampRootDistance(rootDistance, clampedStroke),
			backGestureAwarenessDisabled, clampHoverMillis(hoverMillis),
			showTrail, reduceMotion, clampPreciseCapturePeriodTicks(preciseCapturePeriodTicks),
			clampSubmenuRadiusScale(submenuRadiusScale),
			clampTrailLength(trailLength), clampTrailOpacity(trailOpacity),
			contentIntentEnabled, gestureSkipHoldEnabled, clampGestureSkipHoldMillis(gestureSkipHoldMillis),
			clampInventoryMaxWidthFraction(inventoryMaxWidthFraction),
			clampInventoryMaxHeightFraction(inventoryMaxHeightFraction),
			inventorySelectionStayOpenEnabled,
			clampVirtualPointerSensitivity(virtualPointerSensitivity), highContrastEnabled,
			gestureAwarenessEnabled, getInventoryInteractionMode(),
			clampInventoryEdgeScrollRate(inventoryEdgeScrollRate),
			clampInventoryWheelSensitivity(inventoryWheelSensitivity),
			clampInventoryWheelAcceleration(inventoryWheelAcceleration));
	}

	public record Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
		boolean backGestureAwarenessDisabled, int hoverMillis,
		boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
		BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
		boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
		BigDecimal inventoryMaxWidthFraction, BigDecimal inventoryMaxHeightFraction,
		boolean inventorySelectionStayOpenEnabled, BigDecimal virtualPointerSensitivity,
		boolean highContrastEnabled, boolean gestureAwarenessEnabled,
		@NotNull InventoryInteractionMode inventoryInteractionMode,
		@NotNull BigDecimal inventoryEdgeScrollRate,
		@NotNull BigDecimal inventoryWheelSensitivity,
		@NotNull BigDecimal inventoryWheelAcceleration) {

		/**
		 * Supplies the default wheel sensitivity and acceleration.
		 */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			@NotNull BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
			@NotNull BigDecimal inventoryMaxWidthFraction, @NotNull BigDecimal inventoryMaxHeightFraction,
			boolean inventorySelectionStayOpenEnabled, @NotNull BigDecimal virtualPointerSensitivity,
			boolean highContrastEnabled, boolean gestureAwarenessEnabled,
			@NotNull InventoryInteractionMode inventoryInteractionMode,
			@NotNull BigDecimal inventoryEdgeScrollRate) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, inventorySelectionStayOpenEnabled,
				virtualPointerSensitivity, highContrastEnabled, gestureAwarenessEnabled,
				inventoryInteractionMode, inventoryEdgeScrollRate,
				DEFAULT_INVENTORY_WHEEL_SENSITIVITY, DEFAULT_INVENTORY_WHEEL_ACCELERATION);
		}

		/**
		 * Supplies the defaults for all three inventory scrolling settings.
		 */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			@NotNull BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
			@NotNull BigDecimal inventoryMaxWidthFraction, @NotNull BigDecimal inventoryMaxHeightFraction,
			boolean inventorySelectionStayOpenEnabled, @NotNull BigDecimal virtualPointerSensitivity,
			boolean highContrastEnabled, boolean gestureAwarenessEnabled,
			@NotNull InventoryInteractionMode inventoryInteractionMode) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, inventorySelectionStayOpenEnabled,
				virtualPointerSensitivity, highContrastEnabled, gestureAwarenessEnabled,
				inventoryInteractionMode, DEFAULT_INVENTORY_EDGE_SCROLL_RATE);
		}

		/** Resolves the raw Back Dwell preference against the Entry Dwell frozen in this snapshot. */
		public int effectiveBackDwellMillis() {
			return hoverMillis == FOLLOW_ENTRY_DWELL_MILLIS ? dwellMillis : hoverMillis;
		}

		/**
		 * Uses Free with the default inventory scrolling settings.
		 */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			@NotNull BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
			@NotNull BigDecimal inventoryMaxWidthFraction, @NotNull BigDecimal inventoryMaxHeightFraction,
			boolean inventorySelectionStayOpenEnabled, @NotNull BigDecimal virtualPointerSensitivity,
			boolean highContrastEnabled, boolean gestureAwarenessEnabled) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, inventorySelectionStayOpenEnabled,
				virtualPointerSensitivity, highContrastEnabled, gestureAwarenessEnabled,
				ConfigDefaults.Client.SpatialSelector.INVENTORY_INTERACTION_MODE);
		}

		/** Previous snapshot forms default Gesture Awareness off. */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
			BigDecimal inventoryMaxWidthFraction, BigDecimal inventoryMaxHeightFraction,
			boolean inventorySelectionStayOpenEnabled, BigDecimal virtualPointerSensitivity,
			boolean highContrastEnabled) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, inventorySelectionStayOpenEnabled,
				virtualPointerSensitivity, highContrastEnabled,
				ConfigDefaults.Client.SpatialSelector.GESTURE_AWARENESS_ENABLED);
		}

		/** Previous snapshot forms keep the standard center-guide colors. */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
			BigDecimal inventoryMaxWidthFraction, BigDecimal inventoryMaxHeightFraction,
			boolean inventorySelectionStayOpenEnabled, BigDecimal virtualPointerSensitivity) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, inventorySelectionStayOpenEnabled,
				virtualPointerSensitivity, ConfigDefaults.Client.SpatialSelector.HIGH_CONTRAST_ENABLED);
		}

		/** Previous snapshot forms keep the exact default virtual-pointer sensitivity. */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
			BigDecimal inventoryMaxWidthFraction, BigDecimal inventoryMaxHeightFraction,
			boolean inventorySelectionStayOpenEnabled) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, inventorySelectionStayOpenEnabled,
				ConfigDefaults.Client.SpatialSelector.VIRTUAL_POINTER_SENSITIVITY);
		}

		/** Previous snapshot forms keep inventory selection closed after the first release. */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis,
			BigDecimal inventoryMaxWidthFraction, BigDecimal inventoryMaxHeightFraction) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction,
				ConfigDefaults.Client.SpatialSelector.INVENTORY_SELECTION_STAY_OPEN_ENABLED);
		}

		/** Previous snapshot forms retain the initialized inventory panel limits. */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale, int trailLength, int trailOpacity,
			boolean contentIntentEnabled, boolean gestureSkipHoldEnabled, int gestureSkipHoldMillis) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled, gestureSkipHoldEnabled, gestureSkipHoldMillis,
				ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_WIDTH_FRACTION,
				ConfigDefaults.Client.SpatialSelector.INVENTORY_MAX_HEIGHT_FRACTION);
		}

		/** Previous snapshot forms keep the opt-in gesture shortcut disabled. */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale, int trailLength, int trailOpacity, boolean contentIntentEnabled) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks, submenuRadiusScale,
				trailLength, trailOpacity, contentIntentEnabled,
				ConfigDefaults.Client.SpatialSelector.GESTURE_SKIP_HOLD_ENABLED,
				ConfigDefaults.Client.SpatialSelector.GESTURE_SKIP_HOLD_MILLIS);
		}

		/**
		 * Compatibility constructor for callers that predate the content-intent
		 * toggle; the confirmed default keeps the direct Attention annotation.
		 */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale, int trailLength, int trailOpacity) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks,
				submenuRadiusScale, trailLength, trailOpacity, ConfigDefaults.Client.SpatialSelector.CONTENT_INTENT_ENABLED);
		}

		/**
		 * Compatibility constructor for callers that predate the trail length and
		 * opacity; supplies the default retained history and half opacity without
		 * changing the caller's trail visibility choice.
		 */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks,
			BigDecimal submenuRadiusScale) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks,
				submenuRadiusScale, ConfigDefaults.Client.SpatialSelector.TRAIL_LENGTH,
				ConfigDefaults.Client.SpatialSelector.TRAIL_OPACITY);
		}

		/**
		 * Compatibility constructor for callers that predate the submenu radius
		 * scale; the confirmed default is the baseline 1.5 multiplier.
		 */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion, int preciseCapturePeriodTicks) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, preciseCapturePeriodTicks,
				ConfigDefaults.Client.SpatialSelector.SUBMENU_RADIUS_SCALE);
		}

		/**
		 * Compatibility constructor for callers that predate the precise capture
		 * period; the confirmed default captures every tick.
		 */
		public Snapshot(int deadzone, int stroke, int dwellMillis, int rootDistance,
			boolean backGestureAwarenessDisabled, int hoverMillis,
			boolean showTrail, boolean reduceMotion) {
			this(deadzone, stroke, dwellMillis, rootDistance, backGestureAwarenessDisabled,
				hoverMillis, showTrail, reduceMotion, ConfigDefaults.Client.SpatialSelector.PRECISE_CAPTURE_PERIOD_TICKS);
		}
	}
}
