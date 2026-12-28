package nx.pingwheel.common.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Determines which mouse button may confirm or navigate the open wheel.
 *
 * <p>The client saves the uppercase enum name. Translation keys use the
 * lowercase name from {@link #toString()}.</p>
 */
@NotNullByDefault
public enum WheelControlMode {
	PING_KEY_ONLY,
	PING_KEY_AND_LEFT_CLICK,
	LEFT_CLICK_ONLY;

	/** Whether this mode can own the wheel's left-click input while the wheel is open. */
	public boolean usesWheelClick() {
		return this != PING_KEY_ONLY;
	}

	/**
	 * Returns whether hover may enter and leave branches. Ping-only keeps all
	 * original wheel operations regardless of the mixed-mode toggle.
	 */
	public boolean hoverAllowed(boolean submenuHoverEnabled) {
		return switch (this) {
			case PING_KEY_ONLY -> true;
			case PING_KEY_AND_LEFT_CLICK -> submenuHoverEnabled;
			case LEFT_CLICK_ONLY -> false;
		};
	}

	/** Whether the selector uses the system cursor for this mode and stored choice. */
	public boolean systemCursorActive(boolean useSystemCursor) {
		return this == LEFT_CLICK_ONLY && useSystemCursor;
	}

	/** Returns the safe runtime value for a missing or malformed persisted preference. */
	public static @NotNull WheelControlMode effective(@Nullable WheelControlMode mode) {
		return mode == null ? ConfigDefaults.Client.SpatialSelector.WHEEL_CONTROL_MODE : mode;
	}

	@Override
	public @NotNull String toString() {
		return super.toString().toLowerCase(Locale.ROOT);
	}
}
