package nx.pingwheel.common.render;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Immutable, domain-neutral inventory paint input. Rows retain caller order,
 * selection and window; status never infers completion from counts or emptiness.
 * The native facade maps its DTO into this view without coupling rendering to
 * packets. List keys must distinguish preview sessions/targets; row keys are
 * opaque within one list. Positions are centre-relative GUI pixels.
 */
@NotNullByDefault
public record SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull @Unmodifiable List<@NotNull Row> rows,
	int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
	double axisX, double glideBaseY, double selectedRowCenterY, @NotNull BackAffordance backAffordance,
	@Nullable String retainedRowKey, boolean forwardAvailable, boolean selectedRowCommittable,
	@NotNull @Unmodifiable List<@NotNull ResourceGroup> resourceGroups, @Nullable Component statusMessage,
	@NotNull InventoryInteractionMode interactionMode, @NotNull Mapping mapping, @Nullable Buttons buttons) {
	/** Free click navigation. Intent can still own a row across the gutter after direct selection ends. */
	@NotNullByDefault
	public record Buttons(int intentIndex, boolean intentFocused, SpatialController.@Nullable DwellWindow intentDwell) {}

	/** Session sample: a continuous row center and two signed, normalized horizontal positions. */
	@NotNullByDefault
	public record Mapping(double center, double panelPosition, double sideProgress, boolean intentFocused,
		SpatialController.@Nullable DwellWindow intentDwell) {
		public Mapping {
			if (!Double.isFinite(center) || !Double.isFinite(panelPosition) || !Double.isFinite(sideProgress))
				throw new IllegalArgumentException("invalid inventory mapping");
			panelPosition = Math.clamp(panelPosition, -1.0, 1.0);
			sideProgress = Math.clamp(sideProgress, -1.0, 1.0);
		}
	}

	public record ResourceGroup(InventoryResourceKind resourceKind, String labelKey, Status status, @Nullable Component statusMessage) {
		public ResourceGroup(InventoryResourceKind resourceKind, String labelKey, Status status) { this(resourceKind, labelKey, status, null); }
		public Component headerText() {
			var label = Component.translatable(labelKey);
			@Nullable String key = status.translationKey();
			@Nullable Component message = statusMessage != null ? statusMessage : key == null ? null : Component.translatable(key);
			return message == null ? label : label.append(": ").append(message);
		}
	}
	/** A projection without explicit buttons keeps the original side gestures. */
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY, double selectedRowCenterY, @NotNull BackAffordance backAffordance,
		@Nullable String retainedRowKey, boolean forwardAvailable, boolean selectedRowCommittable,
		@NotNull List<@NotNull ResourceGroup> resourceGroups, @Nullable Component statusMessage,
		@NotNull InventoryInteractionMode interactionMode, @NotNull Mapping mapping) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status, axisX, glideBaseY,
			selectedRowCenterY, backAffordance, retainedRowKey, forwardAvailable, selectedRowCommittable,
			resourceGroups, statusMessage, interactionMode, mapping, null);
	}

	/** A projection without a motion sample shows its selected row at rest. */
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY, double selectedRowCenterY, @NotNull BackAffordance backAffordance,
		@Nullable String retainedRowKey, boolean forwardAvailable, boolean selectedRowCommittable,
		@NotNull List<@NotNull ResourceGroup> resourceGroups, @Nullable Component statusMessage,
		@NotNull InventoryInteractionMode interactionMode) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status, axisX, glideBaseY,
			selectedRowCenterY, backAffordance, retainedRowKey, forwardAvailable, selectedRowCommittable,
			resourceGroups, statusMessage, interactionMode,
			new Mapping(validSelectedIndex(selectedIndex, rows) ? selectedIndex : 0, 0, 0, false, null));
	}
	/** Standalone projections default to whole-screen mapping. */
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY, double selectedRowCenterY, @NotNull BackAffordance backAffordance,
		@Nullable String retainedRowKey, boolean forwardAvailable, boolean selectedRowCommittable,
		@NotNull List<@NotNull ResourceGroup> resourceGroups, @Nullable Component statusMessage) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status, axisX, glideBaseY,
			selectedRowCenterY, backAffordance, retainedRowKey, forwardAvailable, selectedRowCommittable,
			resourceGroups, statusMessage, InventoryInteractionMode.FULL_MAPPING);
	}
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY, double selectedRowCenterY, @NotNull BackAffordance backAffordance,
		@Nullable String retainedRowKey, boolean forwardAvailable, boolean selectedRowCommittable,
		@NotNull List<@NotNull ResourceGroup> resourceGroups) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status, axisX, glideBaseY,
			selectedRowCenterY, backAffordance, retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, null);
	}
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY, double selectedRowCenterY, @NotNull BackAffordance backAffordance,
		@Nullable String retainedRowKey, boolean forwardAvailable, boolean selectedRowCommittable) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status, axisX, glideBaseY,
			selectedRowCenterY, backAffordance, retainedRowKey, forwardAvailable, selectedRowCommittable, List.of());
	}

	/**
	 * Compatibility constructor for independent paint callers that predate the
	 * navigation availability fields; a valid selected row is assumed
	 * committable until the owner supplies explicit values.
	 */
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY, double selectedRowCenterY, @NotNull BackAffordance backAffordance) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status,
			axisX, glideBaseY, selectedRowCenterY, backAffordance, null, true,
			validSelectedIndex(selectedIndex, rows) && !backAffordance.focused());
	}

	/** Compatibility constructor without list-Back focus. */
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY, double selectedRowCenterY) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status,
			axisX, glideBaseY, selectedRowCenterY, BackAffordance.NONE);
	}

	/** No explicit row anchor: centre the panel on glideBaseY. */
	public SpatialInventoryView(@NotNull String listKey, boolean open, @NotNull List<@NotNull Row> rows,
		int selectedIndex, double windowStart, int visibleRows, boolean backLeft, @NotNull Status status,
		double axisX, double glideBaseY) {
		this(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status,
			axisX, glideBaseY, Double.NaN);
	}

	public SpatialInventoryView {
		Objects.requireNonNull(listKey, "listKey");
		rows = List.copyOf(rows);
		resourceGroups = List.copyOf(resourceGroups);
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(backAffordance, "backAffordance");
		Objects.requireNonNull(interactionMode, "interactionMode");
		Objects.requireNonNull(mapping, "mapping");
		if (visibleRows <= 0 || !Double.isFinite(windowStart) || !Double.isFinite(axisX) || !Double.isFinite(glideBaseY)
			|| (!Double.isNaN(selectedRowCenterY) && !Double.isFinite(selectedRowCenterY))) {
			throw new IllegalArgumentException("invalid list geometry");
		}
	}

	public int windowFirst() { return (int) Math.floor(windowStart); }

	/** A negative index leaves only Back. The session owns availability, focus and the dwell clock. */
	public @NotNull SpatialInventoryView withButtons(int intentIndex, boolean intentFocused,
		SpatialController.@Nullable DwellWindow intentDwell) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows,
			backLeft, status, axisX, glideBaseY, selectedRowCenterY, backAffordance,
			retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, statusMessage, interactionMode, mapping,
			new Buttons(intentIndex, intentFocused, intentDwell));
	}

	public @NotNull SpatialInventoryView withInteraction(@NotNull InventoryInteractionMode mode) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows,
			backLeft, status, axisX, glideBaseY, selectedRowCenterY, backAffordance,
			retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, statusMessage, mode, mapping, buttons);
	}

	public @NotNull SpatialInventoryView withMapping(@NotNull Mapping mapping) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows,
			backLeft, status, axisX, glideBaseY, selectedRowCenterY, backAffordance,
			retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, statusMessage, interactionMode, mapping, buttons);
	}

	boolean free() { return interactionMode == InventoryInteractionMode.FREE; }

	/** A partial lane means the total is still a discovery count even when the other lane is ready. */
	boolean discovering() {
		return free() && (status == Status.UPDATING || resourceGroups.stream().anyMatch(group -> group.status() == Status.UPDATING));
	}

	/**
	 * Optional caller-owned logical selected-row anchor in CENTRE-RELATIVE GUI Y.
	 * This lets the native selector and painting share one logical row origin.
	 * Animated RowLayout remains absolute; no implicit controller conversion occurs.
	 */
	public @NotNull SpatialInventoryView withSelectedRowCenterY(double centerRelativeY) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows,
			backLeft, status, axisX, glideBaseY, centerRelativeY, backAffordance,
			retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, statusMessage, interactionMode, mapping, buttons);
	}

	/** A non-input capacity/window relayout; every identity, permission and row anchor is retained. */
	public @NotNull SpatialInventoryView withWindow(double start, int capacity) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, start, capacity,
			backLeft, status, axisX, glideBaseY, selectedRowCenterY, backAffordance,
			retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, statusMessage, interactionMode, mapping, buttons);
	}

	/** Caller supplies list-Back focus; dwell timing is read from the selector snapshot. */
	public @NotNull SpatialInventoryView withBackAffordance(boolean focused) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows,
			backLeft, status, axisX, glideBaseY, selectedRowCenterY, new BackAffordance(focused),
			retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, statusMessage, interactionMode, mapping, buttons);
	}

	/**
	 * Explicit session-owned navigation availability. {@code retainedRowKey} is
	 * the frozen item key while that item's submenu is active, otherwise null;
	 * {@code forwardAvailable} and {@code selectedRowCommittable} are the
	 * session's own gates and are never reconstructed from paint rows.
	 */
	public @NotNull SpatialInventoryView withNavigation(@Nullable String retainedRowKey, boolean forwardAvailable,
		boolean selectedRowCommittable) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows,
			backLeft, status, axisX, glideBaseY, selectedRowCenterY, backAffordance,
			retainedRowKey, forwardAvailable, selectedRowCommittable, resourceGroups, statusMessage, interactionMode, mapping, buttons);
	}
	public @NotNull SpatialInventoryView withResourceGroups(@NotNull List<@NotNull ResourceGroup> groups) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status,
			axisX, glideBaseY, selectedRowCenterY, backAffordance, retainedRowKey, forwardAvailable, selectedRowCommittable,
			groups, statusMessage, interactionMode, mapping, buttons);
	}
	public @NotNull SpatialInventoryView withStatusMessage(@Nullable Component message) {
		return new SpatialInventoryView(listKey, open, rows, selectedIndex, windowStart, visibleRows, backLeft, status,
			axisX, glideBaseY, selectedRowCenterY, backAffordance, retainedRowKey, forwardAvailable, selectedRowCommittable,
			resourceGroups, message, interactionMode, mapping, buttons);
	}
	public Component groupSummary() {
		Component result = Component.empty();
		if (statusMessage != null) result = result.copy().append(statusMessage);
		for (ResourceGroup group : resourceGroups) {
			if (!result.getString().isEmpty()) result = result.copy().append(" | ");
			result = result.copy().append(group.headerText());
		}
		return result;
	}
	/** A row inherits only its own lane lifecycle; an unrelated failing lane cannot grey healthy rows. */
	public boolean rowGrey(Row row) {
		Status lifecycle = resourceGroups.isEmpty() ? status : resourceGroups.stream()
			.filter(group -> group.resourceKind() == row.resourceKind()).findFirst().map(ResourceGroup::status).orElse(Status.UNKNOWN);
		return lifecycle.grey() || row.quality().grey();
	}

	private static boolean validSelectedIndex(int selectedIndex, @NotNull List<@NotNull Row> rows) {
		return selectedIndex >= 0 && selectedIndex < rows.size();
	}

	public record BackAffordance(boolean focused) {
		public static final BackAffordance NONE = new BackAffordance(false);
	}

	/**
	 * Null count is missing, not zero. No display count is created by the
	 * renderer. {@code displayJson} is the immutable server-bounded encoded
	 * display value; null keeps the native registry-name fallback.
	 */
	public record Row(InventoryResourceKind resourceKind, String key, String label, @Nullable Long count, @Nullable String itemId, @Nullable String displayJson, Status quality,
		@Nullable Integer outlineColor, @Nullable RowDisplay display) {
		public Row(String key, String label, @Nullable Long count, @Nullable String itemId, @Nullable String displayJson, Status quality,
			@Nullable Integer outlineColor, @Nullable RowDisplay display) {
			this(InventoryResourceKind.ITEM, key, label, count, itemId, displayJson, quality, outlineColor, display);
		}

		public Row(String key, String label, @Nullable Long count, @Nullable String itemId, @Nullable String displayJson, Status quality,
			@Nullable Integer outlineColor) {
			this(key, label, count, itemId, displayJson, quality, outlineColor, null);
		}

		public Row {
			Objects.requireNonNull(key, "key");
			Objects.requireNonNull(label, "label");
			Objects.requireNonNull(quality, "quality");
			if (outlineColor != null && (outlineColor & 0xFF000000) != 0)
				throw new IllegalArgumentException("outlineColor must be a 24-bit RGB value");
		}

		/** A null outline carries no direct-send capability; quality is independent of that capability. */
		public Row(String key, String label, @Nullable Long count, @Nullable String itemId, @Nullable String displayJson, Status quality) {
			this(key, label, count, itemId, displayJson, quality, null);
		}

		/** Compatibility form without encoded display data. */
		public Row(String key, String label, @Nullable Long count, @Nullable String itemId, Status quality) {
			this(key, label, count, itemId, null, quality);
		}
	}

	/**
	 * One detached name/icon projection shared by measurement and paint. Native
	 * icon rendering receives a copy, so mutation of a painted player-head stack
	 * cannot change the retained transmission or its measured display name.
	 */
	public static final class RowDisplay {
		private final Component name;
		private final @Nullable ItemStack icon;
		private final @Nullable Fluid fluid;

		public RowDisplay(Component name, ItemStack icon) {
			this.name = Objects.requireNonNull(name).copy();
			this.icon = Objects.requireNonNull(icon).copy();
			this.fluid = null;
		}
		/** Text-only detached observation; no item construction is needed to measure it. */
		public RowDisplay(Component name) { this.name = Objects.requireNonNull(name).copy(); this.icon = null; this.fluid = null; }
		public RowDisplay(Component name, @Nullable Fluid fluid) { this.name = Objects.requireNonNull(name).copy(); this.icon = null; this.fluid = fluid; }
		public Component name() { return name.copy(); }
		public boolean hasIcon() { return fluid != null || icon != null && !icon.isEmpty(); }
		public ItemStack icon() { return icon == null ? ItemStack.EMPTY : icon.copy(); }
		public @Nullable Fluid fluid() { return fluid; }
	}

	/** Separate view status and row quality use the same presentation vocabulary. */
	public enum Status {
		READY(null, false),
		UPDATING("updating", false),
		UNKNOWN("unknown", true),
		UNCERTAIN("uncertain", true),
		INCOMPLETE("incomplete", true),
		UNAVAILABLE("unavailable", true),
		INVALID("invalid", true),
		COMPONENT_TOO_LONG("all_variants", true),
		EXPIRED("expired", true);

		private final @Nullable String suffix;
		private final boolean grey;

		Status(@Nullable String suffix, boolean grey) {
			this.suffix = suffix;
			this.grey = grey;
		}

		/** READY has no separate status label. */
		public @Nullable String translationKey() {
			return suffix == null ? null : "pingforit.spatial.inventory." + suffix;
		}

		public boolean grey() {
			return grey;
		}

		/** Name-only adapter for DTOs; an unrecognized/missing state is never READY. */
		public static Status fromName(@Nullable String name) {
			if (name == null) {
				return UNKNOWN;
			}
			String normalized = name.toUpperCase(Locale.ROOT);
			if (normalized.equals("COMPLETE") || normalized.equals("VALID")) {
				return READY;
			}
			try {
				return valueOf(normalized);
			} catch (IllegalArgumentException ignored) {
				return UNKNOWN;
			}
		}
	}
}
