package nx.pingwheel.common.render;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.function.ToIntFunction;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import nx.pingwheel.common.client.spatial.InventoryListModel;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/**
 * Pure GUI-space geometry. {@code windowStart} and {@code count} describe the
 * model window, not the paint range. Iterate from {@link #first()} up to but
 * excluding {@link #endExclusive()} for both linear and centered strips.
 */
@NotNullByDefault
public record SpatialInventoryLayout(double windowStart, int count, double centerX, double centerY,
	double width, double height, double headerHeight, double rowHeight, double footerHeight, double gutterWidth,
	@Nullable FullMappingRows mappedRows) {

	public static final int ITEM_ICON_SIZE = 16;
	static final int SCROLL_GUTTER = 6;
	static final @NotNull String SCROLL_HINT = "pingforit.spatial.inventory.scroll_hint";
	static final @NotNull String MOUSE_HINT = "pingforit.spatial.inventory.mouse_hint";
	static final @NotNull String FORWARD = "pingforit.spatial.inventory.forward";
	static final @NotNull String BACK = "pingforit.spatial.inventory.back";
	static final @NotNull String INTENT = "pingforit.spatial.intent";
	private static final double BUTTON_GAP = SpatialOverlayRenderer.NODE_TEXT_INSET;

	/** Explicit dimensions describe a linear window, independent of any interaction mode. */
	public SpatialInventoryLayout(double windowStart, int count, double centerX, double centerY,
		double width, double height, double headerHeight, double rowHeight, double footerHeight, double gutterWidth) {
		this(windowStart, count, centerX, centerY, width, height, headerHeight, rowHeight, footerHeight, gutterWidth, null);
	}

	/** Standalone geometry without a reserved scrollbar strip. */
	public SpatialInventoryLayout(double windowStart, int count, double centerX, double centerY,
		double width, double height, double headerHeight, double rowHeight, double footerHeight) {
		this(windowStart, count, centerX, centerY, width, height, headerHeight, rowHeight, footerHeight, 0.0);
	}

	private static int reservedGutter(@Nullable SpatialInventoryView view) {
		return view != null && view.free() ? SCROLL_GUTTER : 0;
	}

	/** Both labels are measured even when there is no Intent candidate, so moving off a row cannot resize the list. */
	@NotNullByDefault
	public record ButtonSizes(double backWidth, double intentWidth, double height, double textScale) {
		/** Standalone input without a font. Native input and paint always use the measured sizes. */
		public static final @NotNull ButtonSizes DEFAULT = new ButtonSizes(32, 44, 18, 1);

		private static @NotNull ButtonSizes measure(double available, double rowHeight, double textScale,
			@NotNull ToIntFunction<@NotNull FormattedText> widths) {
			int back = widths.applyAsInt(Component.translatable(BACK));
			int intent = widths.applyAsInt(Component.translatable(INTENT));
			double padding = 2 * SpatialOverlayRenderer.NODE_TEXT_INSET;
			// Even extents put the half-open hit bounds exactly on the title painter's integer edges.
			// Only a label wider than the space beside the minimum readable panel needs fitting.
			double room = Math.max(SpatialOverlayRenderer.MIN_BOX_WIDTH, 2 * Math.floor(available / 2));
			double scale = Math.min(textScale, (room - padding) / Math.max(1, Math.max(back, intent)));
			return new ButtonSizes(frameWidth(back * scale + padding), frameWidth(intent * scale + padding),
				2 * Math.ceil(rowHeight / 2), scale);
		}

		private static double frameWidth(double width) {
			return Math.max(SpatialOverlayRenderer.MIN_BOX_WIDTH, 2 * Math.ceil(width / 2));
		}
	}

	/** Front frame in the panel's coordinate system. The decorative rear frame never extends the hit area. */
	@NotNullByDefault
	public record Button(double centerX, double centerY, double width, double height) {
		public double left() { return centerX - width / 2; }
		public double right() { return centerX + width / 2; }
		public double top() { return centerY - height / 2; }
		public double bottom() { return centerY + height / 2; }
		public boolean contains(double x, double y) {
			return x >= left() && x < right() && y >= top() && y < bottom();
		}
	}

	public @NotNull Button backButton(@NotNull ButtonSizes sizes) {
		return new Button(centerX - (width + sizes.backWidth()) / 2 - BUTTON_GAP, centerY,
			sizes.backWidth(), sizes.height());
	}

	/** Center on the exposed part of the global row. A missing row has no hittable rectangle. */
	public @NotNull Button intentButton(@NotNull ButtonSizes sizes, int rowIndex) {
		double y = rowCenterY(rowIndex);
		double half = rowHeight * rowScale(rowIndex) / 2;
		double visibleCenter = (Math.max(rowsTop(), y - half) + Math.min(rowsBottom(), y + half)) / 2;
		return new Button(centerX + (width + sizes.intentWidth()) / 2 + BUTTON_GAP, visibleCenter,
			sizes.intentWidth(), sizes.height());
	}

	/** Shared unanimated metrics for input, row capacity and paint, in scaled GUI pixels. */
	@NotNullByDefault
	public record Metrics(int visibleRows, double width, double headerHeight, double rowHeight, double footerHeight,
		@NotNull ButtonSizes buttons) {
		public Metrics(int visibleRows, double width, double headerHeight, double rowHeight, double footerHeight) {
			this(visibleRows, width, headerHeight, rowHeight, footerHeight, ButtonSizes.DEFAULT);
		}

		public @NotNull SpatialInventoryLayout layout(@NotNull SpatialInventoryView view, double guiCenterX, double guiCenterY) {
			return of(window(view), guiCenterX, guiCenterY, width, headerHeight, rowHeight, footerHeight);
		}

		/** Rewindow detached/independent views too: a retained old capacity cannot bypass a resize. */
		public @NotNull SpatialInventoryView window(@NotNull SpatialInventoryView view) {
			int capacity = Math.min(view.visibleRows(), visibleRows);
			if (capacity == view.visibleRows()) return view;
			double start = view.windowStart();
			int selected = view.selectedIndex(), total = view.rows().size();
			if (selected >= 0 && selected < total) {
				if (view.free()) {
					start = InventoryListModel.restoredStart(selected, selected - start, total, capacity);
				} else {
					// If the window start is fractional and its old midpoint is within half
					// a row of the selected row, keep that midpoint and center the new
					// capacity on it. Otherwise center the selected row instead.
					double center = start + (view.visibleRows() - 1) * 0.5;
					start = start != view.windowFirst() && Math.abs(center - selected) <= 0.5
						? center - (capacity - 1) * 0.5 : selected - capacity / 2;
					start = Math.clamp(start, 0, Math.max(0, total - capacity));
				}
			}
			return view.withWindow(start, capacity);
		}
	}

	/**
	 * Caps the content box, not its external navigation. Natural text/icon chrome
	 * is never scaled down: when even one row cannot fit, the readable minimum
	 * takes precedence. Width reserves the icon, existing insets/gap and two
	 * line-height units for clipped name/count glyphs, rather than a new fixed
	 * minimum that would override the cap on ordinary Minecraft GUI viewports.
	 * Zero viewport dimensions retain the dimensionless compatibility measure.
	 */
	public static @NotNull Metrics measure(double guiWidth, double guiHeight, int fontLineHeight, double textScale) {
		return measure(guiWidth, guiHeight, fontLineHeight, textScale,
			SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_WIDTH_FRACTION.doubleValue(),
			SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION.doubleValue());
	}

	/** Explicit held proportions; the current viewport is measured again after a resize. */
	public static @NotNull Metrics measure(double guiWidth, double guiHeight, int fontLineHeight, double textScale,
		double maxWidthFraction, double maxHeightFraction) {
		return measure(guiWidth, guiHeight, fontLineHeight, textScale, maxWidthFraction, maxHeightFraction, 0.0);
	}

	/**
	 * Measure all bounded discovered rows, not the moving window or selection.
	 * Prepared display text/icon metadata is detached once by the presentation
	 * owner; this pass only reads it and font widths, never item/world providers.
	 * Reserving the largest position label and both footer slots keeps scrolling,
	 * Back focus and item retention from changing the panel's width.
	 */
	public static @NotNull Metrics measure(@NotNull SpatialInventoryView view, double guiWidth, double guiHeight,
		int fontLineHeight, double textScale, @NotNull ToIntFunction<@NotNull FormattedText> widths) {
		return measure(view, guiWidth, guiHeight, fontLineHeight, textScale,
			SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_WIDTH_FRACTION.doubleValue(),
			SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION.doubleValue(), widths);
	}

	public static @NotNull Metrics measure(@Nullable SpatialInventoryView view, double guiWidth, double guiHeight,
		int fontLineHeight, double textScale, double maxWidthFraction, double maxHeightFraction,
		@NotNull ToIntFunction<@NotNull FormattedText> widths) {
		return measure(view, guiWidth, guiHeight, fontLineHeight, textScale, maxWidthFraction, maxHeightFraction, widths, null);
	}

	/** The input port can remeasure inside navigation. Identify only the row actually being measured. */
	public static @NotNull Metrics measureForInput(@NotNull SpatialInventoryView view, double guiWidth, double guiHeight,
		int fontLineHeight, double textScale, double maxWidthFraction, double maxHeightFraction,
		@NotNull ToIntFunction<@NotNull FormattedText> widths) {
		@NotNull WheelRenderAttempt measurement = new WheelRenderAttempt();
		try {
			return measure(view, guiWidth, guiHeight, fontLineHeight, textScale, maxWidthFraction, maxHeightFraction, widths, measurement);
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			measurement.failed(failure);
			throw failure;
		}
	}

	static @NotNull Metrics measure(@Nullable SpatialInventoryView view, double guiWidth, double guiHeight,
		int fontLineHeight, double textScale, double maxWidthFraction, double maxHeightFraction,
		@NotNull ToIntFunction<@NotNull FormattedText> widths, @Nullable WheelRenderAttempt attempt) {
		if (attempt != null) attempt.plan(WheelRenderAttempt.Stage.INVENTORY_LAYOUT);
		double naturalWidth = 0.0;
		int gutter = reservedGutter(view);
		boolean buttonMode = view != null && view.buttons() != null;
		if (view != null) {
			if (!view.resourceGroups().isEmpty()) naturalWidth = widths.applyAsInt(view.groupSummary()) * textScale + 80;
			int total = view.rows().size();
			boolean discovering = view.discovering();
			@Nullable String statusKey = view.status().translationKey();
			if (view.free() && view.resourceGroups().isEmpty() && view.statusMessage() != null)
				naturalWidth = Math.max(naturalWidth, 8.0 + widths.applyAsInt(view.statusMessage()) * textScale);
			else if (statusKey != null)
				naturalWidth = Math.max(naturalWidth, 8.0 + widths.applyAsInt(Component.translatable(statusKey)) * textScale);
			// Click navigation has no side-stroke hint, even before the first row arrives.
			int action = buttonMode ? 0 : widths.applyAsInt(Component.translatable(view.free() ? FORWARD : MOUSE_HINT));
			int hint = widths.applyAsInt(Component.translatable(SCROLL_HINT));
			naturalWidth = Math.max(naturalWidth, (buttonMode ? 8.0 : 12.0) + (action + (double) hint) * textScale);
			if (discovering)
				naturalWidth = Math.max(naturalWidth, 8.0 + widths.applyAsInt(position(-1, total, true)) * textScale);
			for (int index = 0; index < total; index++) {
				SpatialInventoryView.@NotNull Row row = view.rows().get(index);
				if (attempt != null) attempt.row = row;
				naturalWidth = Math.max(naturalWidth,
					8.0 + widths.applyAsInt(position(index, total, discovering)) * textScale);
				SpatialInventoryView.@Nullable RowDisplay display = row.display();
				@NotNull Component name = display == null ? Component.translatable(row.label()) : display.name();
				double icon = display != null && display.hasIcon() ? ITEM_ICON_SIZE + 3.0 : 0.0;
				double quantity = widths.applyAsInt(quantity(row)) * textScale;
				double nameWidth = widths.applyAsInt(name) * textScale;
				// The quantity slot uses at most half the row: give both complete
				// strings their natural room before the viewport cap clips either.
				double content = Math.max(nameWidth + 4.0 + quantity, quantity * 2.0);
				if (row.quality().translationKey() != null)
					content = Math.max(content, widths.applyAsInt(Component.translatable(row.quality().translationKey())) * textScale);
				naturalWidth = Math.max(naturalWidth, 9.0 + icon + content + gutter);
			}
			if (attempt != null) attempt.row = null;
		}
		int groupLines = view == null || view.resourceGroups().isEmpty() ? 2 : 1 + view.resourceGroups().size();
		return measure(guiWidth, guiHeight, fontLineHeight, textScale, maxWidthFraction, maxHeightFraction, naturalWidth,
			Math.max(2, groupLines), gutter, view != null && !view.free(), buttonMode ? widths : null);
	}

	static @NotNull Component position(int index, int total, boolean discovering) {
		boolean selected = index >= 0 && index < total;
		if (!discovering) return Component.literal(selected ? (index + 1) + " / " + total : "");
		return selected ? Component.translatable("pingforit.spatial.inventory.discovered_position", index + 1, total)
			: Component.translatable("pingforit.spatial.inventory.discovered", total);
	}

	public static @NotNull Component quantity(@Nullable Long count) {
		return count == null ? Component.empty() : Component.literal("x" + count);
	}
	public static @NotNull Component quantity(SpatialInventoryView.@NotNull Row row) {
		return nx.pingwheel.common.presentation.inventory.client.InventoryQuantityFormat.quantity(row.resourceKind(), row.count());
	}

	private static @NotNull Metrics measure(double guiWidth, double guiHeight, int fontLineHeight, double textScale,
		double maxWidthFraction, double maxHeightFraction, double contentWidth) {
		return measure(guiWidth, guiHeight, fontLineHeight, textScale, maxWidthFraction, maxHeightFraction, contentWidth, 2, 0, false, null);
	}
	private static @NotNull Metrics measure(double guiWidth, double guiHeight, int fontLineHeight, double textScale,
		double maxWidthFraction, double maxHeightFraction, double contentWidth, int headerLines, int gutter, boolean fullMapping,
		@Nullable ToIntFunction<@NotNull FormattedText> buttonWidths) {
		if (!Double.isFinite(guiWidth) || guiWidth < 0 || !Double.isFinite(guiHeight) || guiHeight < 0
			|| fontLineHeight <= 0 || !Double.isFinite(textScale) || textScale <= 0
			|| !Double.isFinite(maxWidthFraction) || maxWidthFraction <= 0
			|| !Double.isFinite(maxHeightFraction) || maxHeightFraction <= 0)
			throw new IllegalArgumentException("invalid inventory metrics");
		double textHeight = fontLineHeight * textScale;
		// Whole-pixel chrome prevents a final rounded border from exceeding a
		// fractional budget even when the font preference itself is fractional.
		double rowHeight = Math.ceil(Math.max(12.0, Math.max(ITEM_ICON_SIZE + 2.0, textHeight * 2.0 + 4.0)));
		double headerHeight = Math.ceil(textHeight * headerLines + 8.0);
		double footerHeight = fullMapping ? headerHeight : Math.ceil(textHeight + 6.0);
		double readableWidth = Math.ceil(5.0 + ITEM_ICON_SIZE + 3.0 + 8.0 + textHeight * 2.0 + gutter);
		double naturalWidth = Math.max(Math.ceil(contentWidth), readableWidth);
		double width = guiWidth == 0 ? naturalWidth
			: Math.max(readableWidth, Math.min(naturalWidth, wholePixelBudget(guiWidth, maxWidthFraction)));
		int capacity = guiHeight == 0 ? Integer.MAX_VALUE : Math.max(1,
			(int) Math.floor((wholePixelBudget(guiHeight, maxHeightFraction) - headerHeight - footerHeight) / rowHeight));
		if (buttonWidths == null) return new Metrics(capacity, width, headerHeight, rowHeight, footerHeight);
		// The panel is centered by the shared pan. Reserve both sides symmetrically, not by shifting just the list.
		double margin = BUTTON_GAP + WheelBranchTitle.REAR_OFFSET;
		double available = guiWidth == 0 ? Double.POSITIVE_INFINITY : (guiWidth - readableWidth) / 2 - margin;
		@NotNull ButtonSizes buttons = ButtonSizes.measure(available, rowHeight, textScale, buttonWidths);
		if (guiWidth > 0) {
			double sides = 2 * (Math.max(buttons.backWidth(), buttons.intentWidth()) + margin);
			width = Math.max(readableWidth, Math.min(width, Math.floor(guiWidth - sides)));
		}
		return new Metrics(capacity, width, headerHeight, rowHeight, footerHeight, buttons);
	}

	private static double wholePixelBudget(double viewport, double fraction) {
		// Restore the decimal inputs before multiplying: binary 680 * 0.7 falls
		// below 476. Chrome and rows use whole pixels, so flooring the exact cap
		// loses no fitting geometry and never borrows pixels from a smaller cap.
		return BigDecimal.valueOf(viewport).multiply(BigDecimal.valueOf(fraction))
			.setScale(0, RoundingMode.FLOOR).doubleValue();
	}

	/** A viewport-less measurement has no upper bound. Never turn that sentinel into pixels. */
	public static int fullMappingCapacity(int visibleRows, int total) {
		return visibleRows == Integer.MAX_VALUE ? total : visibleRows;
	}

	/** Signed distance from the fixed frame in full row heights, before the panel transition. */
	public static double fullMappingOffset(int capacity, double delta) {
		return FullMappingRows.projectedOffset(capacity, delta);
	}

	public static @NotNull SpatialInventoryLayout of(@NotNull SpatialInventoryView view, double guiCenterX, double guiCenterY,
		double width, double headerHeight, double rowHeight, double footerHeight) {
		if (!Double.isFinite(width) || width <= 0.0 || !Double.isFinite(rowHeight) || rowHeight <= 0.0
			|| !Double.isFinite(headerHeight) || headerHeight < 0.0
			|| !Double.isFinite(footerHeight) || footerHeight < 0.0) {
			throw new IllegalArgumentException("invalid panel dimensions");
		}
		int total = view.rows().size();
		if (!view.free() && total > 0) {
			int capacity = fullMappingCapacity(view.visibleRows(), total);
			@NotNull FullMappingRows rows = FullMappingRows.of(view, capacity);
			// Legacy callers can supply asymmetric chrome. Keep their combined budget.
			double band = (headerHeight + footerHeight) / 2.0;
			double centerY = guiCenterY + view.glideBaseY();
			if (Double.isFinite(view.selectedRowCenterY()) && view.selectedIndex() >= 0 && view.selectedIndex() < total)
				centerY = guiCenterY + view.selectedRowCenterY() - rows.offset(view.selectedIndex()) * rowHeight;
			return new SpatialInventoryLayout(view.windowStart(), Math.min(capacity, total), guiCenterX + view.axisX(),
				centerY, width, 2 * band + capacity * rowHeight, band, rowHeight, band, 0, rows);
		}
		int first = Math.max(0, Math.min(view.windowFirst(), Math.max(0, total - 1)));
		int count = Math.min(view.visibleRows(), total - first);
		// A detached caller may request only the tail. Never expose a fraction of a nonexistent row.
		double start = Math.clamp(view.windowStart(), first, total - count);
		double height = headerHeight + count * rowHeight + footerHeight;
		double centerY = guiCenterY + view.glideBaseY();
		if (!Double.isNaN(view.selectedRowCenterY()) && view.selectedIndex() >= first
			&& view.selectedIndex() < endExclusive(start, count)) {
			double selectedOffset = -height / 2.0 + headerHeight + (view.selectedIndex() - start + 0.5) * rowHeight;
			centerY = guiCenterY + view.selectedRowCenterY() - selectedOffset;
		}
		return new SpatialInventoryLayout(start, count, guiCenterX + view.axisX(), centerY,
			width, height, headerHeight, rowHeight, footerHeight, reservedGutter(view));
	}

	/** The intersecting indices are [first, endExclusive), including both partially exposed rows. */
	public int first() { return mappedRows == null ? (int) Math.floor(windowStart) : mappedRows.first(); }
	public int endExclusive() { return mappedRows == null ? endExclusive(windowStart, count) : mappedRows.endExclusive(); }

	private static int endExclusive(double start, int count) {
		// Round before adding count so a small positive fraction cannot disappear in the sum.
		return count == 0 ? (int) Math.floor(start) : (int) Math.ceil(start) + count;
	}

	/** Unanimated data area in the layout's own coordinates, excluding header and footer. */
	public double rowsTop() { return centerY - height / 2.0 + headerHeight; }
	public double rowsBottom() { return rowsTop() + (mappedRows == null ? count : mappedRows.capacity()) * rowHeight; }
	public boolean containsRowY(double y) { return y >= rowsTop() && y < rowsBottom(); }

	/** Free reserves the right-hand strip even when the scrollbar is hidden. Side gestures still use the outer panel. */
	public double rowRight() { return centerX + width / 2.0 - gutterWidth; }

	/**
	 * Returns whether {@code x} is inside a row's horizontal span. The right-hand
	 * gutter owns the boundary at its left edge, so rows end before
	 * {@link #rowRight()}. Without a gutter, both panel edges belong to the row.
	 */
	public boolean containsRowX(double x) {
		return x >= centerX - width / 2.0 && (gutterWidth > 0.0 ? x < rowRight() : x <= rowRight());
	}

	public int hitRow(double x, double y) {
		return hitRow(x, y, null);
	}

	/** Input can retain a more precise window than the double used for painting. */
	public int hitRow(double x, double y, @Nullable BigDecimal exactWindow) {
		if (!containsRowX(x) || !containsRowY(y)) return -1;
		int index = rowAt(y, exactWindow);
		if (mappedRows != null && (y < rowTop(index) || y >= rowTop(index) + rowScale(index) * rowHeight)) return -1;
		return index;
	}

	/**
	 * Returns the row at {@code y}, saturating to the first or last visible row
	 * outside the strip. A point exactly on a row edge belongs to the row that
	 * starts there, and a point just short of the edge stays in the earlier row
	 * instead of rounding across it.
	 */
	public int rowAt(double y) {
		return rowAt(y, null);
	}

	public int rowAt(double y, @Nullable BigDecimal exactWindow) {
		if (count == 0 || !Double.isFinite(y)) return -1;
		int low = first(), high = endExclusive();
		while (low + 1 < high) {
			int middle = low + (high - low) / 2;
			if (aboveRow(y, middle, exactWindow)) high = middle;
			else low = middle;
		}
		return low;
	}

	private boolean aboveRow(double y, int index, @Nullable BigDecimal exactWindow) {
		double edge = rowTop(index);
		if (mappedRows != null || exactWindow == null || !Double.isFinite(edge)) return y < edge;
		// Bound projection, subtraction, multiplication and translation roundoff. This only
		// chooses the comparison path: it never counts a nearby point as a tie.
		double slot = index - windowStart;
		double uncertainty = (Math.ulp(windowStart) + Math.ulp(slot)) * rowHeight + slot * Math.ulp(rowHeight)
			+ Math.ulp(slot * rowHeight) + Math.ulp(rowsTop()) + Math.ulp(edge) + Math.ulp(y);
		if (Math.abs(y - edge) > uncertainty) return y < edge;
		return BigDecimal.valueOf(y).subtract(BigDecimal.valueOf(rowsTop()))
			.compareTo(BigDecimal.valueOf(index).subtract(exactWindow).multiply(BigDecimal.valueOf(rowHeight))) < 0;
	}

	/** Logical row edges, before clipping to the strip. */
	public double rowTop(int index) {
		return mappedRows == null ? rowsTop() + (index - windowStart) * rowHeight
			: rowCenterY(index) - rowScale(index) * rowHeight / 2.0;
	}

	/** Local content scale, independent of any transition applied to the panel. */
	public double rowScale(int index) { return mappedRows == null ? 1.0 : mappedRows.scale(index); }

	/** Absolute GUI Y of the full row, not the midpoint of the visible fragment. */
	public double rowCenterY(int index) {
		if (index < first() || index >= endExclusive()) return Double.NaN;
		return mappedRows == null ? rowsTop() + (index - windowStart + 0.5) * rowHeight
			: centerY + mappedRows.offset(index) * rowHeight;
	}

	/**
	 * Row opacity before panel transitions. Linear windows use the exposed share
	 * of the row. Full Mapping also dims distant rows and fades entering rows.
	 */
	public double visibleFraction(int index) {
		int first = first();
		if (index < first || index >= endExclusive()) return 0.0;
		if (mappedRows != null) return mappedRows.opacity(index);
		double clipped = windowStart - first;
		if (index == first) return 1.0 - clipped;
		return index == first + count ? clipped : 1.0;
	}
}
