package nx.pingwheel.common.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Determines how the pointer selects an inventory row.
 *
 * <p>The client saves the uppercase enum name. Translation keys use the
 * lowercase name from {@link #toString()}.</p>
 */
@NotNullByDefault
public enum InventoryInteractionMode {
	FULL_MAPPING,
	FREE;

	/** Returns the safe runtime value for a missing or malformed persisted preference. */
	public static @NotNull InventoryInteractionMode effective(@Nullable InventoryInteractionMode mode) {
		return mode == null ? ConfigDefaults.Client.SpatialSelector.INVENTORY_INTERACTION_MODE : mode;
	}

	@Override
	public @NotNull String toString() {
		return super.toString().toLowerCase(Locale.ROOT);
	}
}
