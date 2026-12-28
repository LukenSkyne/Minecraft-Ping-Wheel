package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Tracks row order, selection and the visible window as inventory entries arrive.
 *
 * <p>Each group starts with the largest quantities first. Ties follow discovery
 * order. New entries can reorder the group until the player scrolls through it.
 * After that, the model sorts just the new entries and appends them to the group.
 * Reopening the list sorts all groups again.
 *
 * <p>Updating a quantity leaves the row in place, even at zero. A sparse batch
 * keeps omitted entries. A reset or revocation removes only the affected keys.
 *
 * <p>In Free, the caller checks which row is under the pointer after scrolling.
 * Full Mapping follows a continuous position and selects the nearest row.
 */
@NotNullByDefault
public final class InventoryListModel {

	/** One discovered inventory row; {@code quality} is an opaque caller token. */
	@NotNullByDefault
	public record Entry(@NotNull InventoryResourceKind resourceKind, @NotNull String key, @NotNull String label,
		long count, @Nullable String quality) {
		public Entry(@NotNull String key, @NotNull String label, long count, @Nullable String quality) {
			this(InventoryResourceKind.ITEM, key, label, count, quality);
		}

		public Entry {
			Objects.requireNonNull(resourceKind, "resourceKind");
			Objects.requireNonNull(key, "key");
			Objects.requireNonNull(label, "label");
		}
	}

	/** Which list side owns Back and Forward. */
	@NotNullByDefault
	public enum Side {
		LEFT,
		RIGHT
	}

	/** Frozen return/forward side pair for the current list entry. */
	@NotNullByDefault
	public record Direction(@NotNull Side back, @NotNull Side forward) {
		static final @NotNull Direction BACK_LEFT = new Direction(Side.LEFT, Side.RIGHT);

		public Direction {
			Objects.requireNonNull(back, "back");
			Objects.requireNonNull(forward, "forward");
		}
	}

	/** Separate discovery watermark; never derived from row counts. */
	@NotNullByDefault
	public enum Status {
		UPDATING,
		COMPLETE
	}

	/** Immutable read model for the list renderer. */
	@NotNullByDefault
	public record Snapshot(
		boolean open,
		@NotNull @Unmodifiable List<@NotNull Entry> entries,
		int selectedIndex,
		@Nullable String selectedKey,
		double windowStart,
		@NotNull Direction direction,
		@NotNull Status status,
		double axisX,
		double glideBaseY
	) {
		public int windowFirst() {
			return (int) Math.floor(windowStart);
		}
	}

	/** Full Mapping must keep recurring fractions across input handoffs and changes of mouse speed. */
	@NotNullByDefault
	record MappedRow(@NotNull BigInteger numerator, @NotNull BigInteger denominator) {
		static final @NotNull MappedRow ZERO = new MappedRow(BigInteger.ZERO, BigInteger.ONE);

		@NotNull MappedRow plus(@NotNull BigDecimal travel, @NotNull BigDecimal unitsPerRow) {
			// Express both in the same decimal units, then reduce the sum so repeated samples
			// at the same rate do not keep multiplying the denominator.
			int scale = Math.max(travel.scale(), unitsPerRow.scale());
			@NotNull BigInteger units = unitsPerRow.setScale(scale).unscaledValue();
			@NotNull BigInteger n = numerator.multiply(units).add(travel.setScale(scale).unscaledValue().multiply(denominator));
			@NotNull BigInteger d = denominator.multiply(units);
			@NotNull BigInteger gcd = n.gcd(d);
			return new MappedRow(n.divide(gcd), d.divide(gcd));
		}

		@NotNull MappedRow clamp(int last) {
			if (numerator.signum() <= 0 || last == 0) return ZERO;
			@NotNull BigInteger end = BigInteger.valueOf(last);
			return numerator.compareTo(end.multiply(denominator)) >= 0 ? new MappedRow(end, BigInteger.ONE) : this;
		}

		/** Round the clamped, nonnegative row to the nearest index. An exact half rounds up. */
		int nearest() {
			return numerator.add(denominator.shiftRight(1)).divide(denominator).intValueExact();
		}
	}

	@NotNullByDefault
	private static final class Row {
		final @NotNull InventoryResourceKind resourceKind;

		final @NotNull String key;
		final long sequence;
		@NotNull String label;
		long count;
		@Nullable String quality;

		Row(@NotNull Entry entry, long sequence) {
			this.resourceKind = entry.resourceKind();
			this.key = entry.key();
			this.sequence = sequence;
			this.label = entry.label();
			this.count = entry.count();
			this.quality = entry.quality();
		}
	}

	private final @NotNull InventoryInteractionMode mode;
	private int visibleRows;
	private final @NotNull List<@NotNull Row> rows = new ArrayList<>();
	private final @NotNull Map<@NotNull String, @NotNull Row> byKey = new HashMap<>();

	private boolean open;
	private final @NotNull Set<@NotNull InventoryResourceKind> scrolledKinds = EnumSet.noneOf(InventoryResourceKind.class);
	private boolean backHoverFocused;
	private long nextSequence;
	private @Nullable String selectedKey;
	/** Free: window start. Full Mapping: projection for display and movement comparisons only. */
	private double position;
	/** Free window accumulation. Full Mapping keeps its exact row even after a wheel sample ends. */
	private @Nullable BigDecimal scrollPosition;
	private @NotNull MappedRow mappedRow = MappedRow.ZERO;
	private boolean mappedWheelSample;
	private double axisX;
	private double glideBaseY;
	private @NotNull Direction direction = Direction.BACK_LEFT;
	private @NotNull Status status = Status.UPDATING;

	public InventoryListModel(int visibleRows) {
		this(visibleRows, InventoryInteractionMode.FULL_MAPPING);
	}

	public InventoryListModel(int visibleRows, @NotNull InventoryInteractionMode mode) {
		if (visibleRows <= 0) {
			throw new IllegalArgumentException("visibleRows must be positive");
		}

		this.visibleRows = visibleRows;
		this.mode = Objects.requireNonNull(mode, "mode");
	}

	public int visibleRows() {
		return visibleRows;
	}

	/** Rewindow without browsing or changing the mapped position. */
	public void setVisibleRows(int visibleRows) {
		if (visibleRows <= 0) throw new IllegalArgumentException("visibleRows must be positive");
		if (visibleRows == this.visibleRows) return;
		int oldCapacity = this.visibleRows;
		this.visibleRows = visibleRows;
		if (freeMode()) restorePosition(selectedIndex(), oldCapacity);
	}

	public boolean isOpen() {
		return open;
	}

	/**
	 * Starts a fresh discovery order from the initial streamed batch, freezes
	 * the list geometry and return-side bearing, and selects the first row.
	 * A close/reopen always re-sorts the newly discovered entries.
	 */
	public void open(@NotNull List<@NotNull Entry> discovered, double axisX, double glideBaseY, double parentBearingDegrees) {
		open(discovered, axisX, glideBaseY, directionFor(parentBearingDegrees));
	}

	/** Button navigation fixes the sides instead of orienting the panel toward its parent. */
	void open(@NotNull List<@NotNull Entry> discovered, double axisX, double glideBaseY, @NotNull Direction direction) {
		Objects.requireNonNull(discovered, "discovered");

		open = true;
		scrolledKinds.clear();
		backHoverFocused = false;
		nextSequence = 0L;
		resetPosition();
		selectedKey = null;
		rows.clear();
		byKey.clear();
		this.axisX = axisX;
		this.glideBaseY = glideBaseY;
		this.direction = Objects.requireNonNull(direction, "direction");
		this.status = Status.UPDATING;

		for (@NotNull Entry entry : discovered) {
			@NotNull Row row = new Row(Objects.requireNonNull(entry, "entry"), nextSequence++);
			rows.add(row);
			byKey.put(row.key, row);
		}

		sortByQuantity();
		selectedKey = keyAt(0);
	}

	/** Ends the session; a later {@link #open} starts a fresh discovery order. */
	public void close() {
		open = false;
		scrolledKinds.clear();
		backHoverFocused = false;
		rows.clear();
		byKey.clear();
		selectedKey = null;
		resetPosition();
	}

	private void resetPosition() {
		position = 0;
		scrollPosition = null;
		mappedRow = MappedRow.ZERO;
		mappedWheelSample = false;
	}

	/**
	 * Rigid user-return translation: moves only the frozen panel axis and base
	 * row origin. Selection, scroll position and discovery state are preserved.
	 */
	public void translate(double deltaX, double deltaY) {
		if (!Double.isFinite(deltaX) || !Double.isFinite(deltaY)) {
			return;
		}

		axisX += deltaX;
		glideBaseY += deltaY;
	}

	/**
	 * Merges a streamed batch. Quantity-only updates never reorder rows.
	 * New keys re-sort their group while the player has not scrolled
	 * it, and are internally sorted then appended once the player has.
	 *
	 * @return whether the batch introduced at least one new key
	 */
	public boolean applyBatch(@NotNull List<@NotNull Entry> batch) {
		Objects.requireNonNull(batch, "batch");

		if (!open) {
			return false;
		}

		int oldIndex = selectedIndex();
		boolean wasEmpty = rows.isEmpty();
		if (!mergeBatch(batch)) return false;
		if (wasEmpty) selectedKey = keyAt(0);
		restorePosition(oldIndex, visibleRows);
		return true;
	}

	private boolean mergeBatch(@NotNull List<@NotNull Entry> batch) {
		@NotNull List<@NotNull Row> appended = new ArrayList<>();

		for (@NotNull Entry entry : batch) {
			Objects.requireNonNull(entry, "entry");
			@Nullable Row existing = byKey.get(entry.key());

			if (existing != null) {
				// A pure quantity (or label/quality) update keeps its row.
				existing.label = entry.label();
				existing.count = entry.count();
				existing.quality = entry.quality();
			} else {
				@NotNull Row row = new Row(entry, nextSequence++);
				// Index immediately so a duplicate key in this same batch, or a
				// later batch, updates this row instead of creating a twin.
				byKey.put(row.key, row);
				appended.add(row);
			}
		}

		if (appended.isEmpty()) return false;

		for (@NotNull InventoryResourceKind kind : InventoryResourceKind.values()) {
			@NotNull @Unmodifiable List<@NotNull Row> additions = appended.stream()
				.filter((@NotNull Row row) -> row.resourceKind == kind).sorted(byQuantity()).toList();
			if (additions.isEmpty()) continue;
			int end = 0;
			while (end < rows.size() && rows.get(end).resourceKind.ordinal() <= kind.ordinal()) end++;
			rows.addAll(end, additions);
			if (!scrolledKinds.contains(kind)) {
				@NotNull @Unmodifiable List<@NotNull Row> group = rows.stream()
					.filter((@NotNull Row row) -> row.resourceKind == kind).sorted(byQuantity()).toList();
				int index = 0;
				for (int i = 0; i < rows.size(); i++) if (rows.get(i).resourceKind == kind) rows.set(i, group.get(index++));
			}
		}

		return true;
	}

	/** Lane reset/revocation removes only its keys, retaining surviving navigation and discovery order. */
	public void retainKeys(@NotNull Set<@NotNull String> retained) {
		applyProjection(List.of(), retained, Set.of());
	}

	/** Apply a final lane projection before adjudicating selection; intermediate removal is not discovery. */
	public void applyProjection(@NotNull List<@NotNull Entry> batch, @NotNull Set<@NotNull String> retained,
		@NotNull Set<@NotNull InventoryResourceKind> reset) {
		Objects.requireNonNull(batch, "batch");
		Objects.requireNonNull(retained, "retained");
		Objects.requireNonNull(reset, "reset");
		if (!open) return;
		int oldIndex = selectedIndex();
		boolean wasEmpty = rows.isEmpty();
		@Nullable String fallbackKey = survivingFallbackKey(retained, reset, oldIndex);
		rows.removeIf((@NotNull Row row) -> !retained.contains(row.key) || reset.contains(row.resourceKind));
		byKey.values().removeIf((@NotNull Row row) -> !retained.contains(row.key) || reset.contains(row.resourceKind));
		resetKinds(reset);
		mergeBatch(batch);
		// Only a genuinely lost final key uses the established surviving-row fallback.
		// A key reintroduced by the final reset batch never leaves selection.
		if (wasEmpty) selectedKey = keyAt(0);
		else adjudicateFallback(oldIndex, fallbackKey);
		restorePosition(oldIndex, visibleRows);
	}

	private @Nullable String survivingFallbackKey(@NotNull Set<@NotNull String> retained,
		@NotNull Set<@NotNull InventoryResourceKind> reset, int oldIndex) {
		if (oldIndex < 0) return null;
		@Nullable String fallbackKey = null;
		int survivingIndex = 0;
		for (@NotNull Row row : rows) {
			if (retained.contains(row.key) && !reset.contains(row.resourceKind)
				&& survivingIndex++ <= oldIndex) fallbackKey = row.key;
		}
		return fallbackKey;
	}

	private void adjudicateFallback(int oldIndex, @Nullable String fallbackKey) {
		if (selectedKey == null || byKey.containsKey(selectedKey)) return;
		if (fallbackKey != null) selectedKey = fallbackKey;
		else if (!rows.isEmpty()) selectedKey = rows.get(Math.max(0, Math.min(oldIndex, rows.size() - 1))).key;
		else selectedKey = null;
	}

	private void restorePosition(int oldIndex, int oldCapacity) {
		int index = selectedIndex();
		if (!freeMode()) {
			int shift = oldIndex >= 0 && index >= 0 ? index - oldIndex : 0;
			if (shift != 0) setMapped(mappedRow.plus(BigDecimal.valueOf(shift), BigDecimal.ONE), false);
			else if (position >= limit()) setMapped(mappedRow, false);
			return;
		}
		double next = position;
		// A window may scroll past the old selection before the caller refreshes the hit.
		double slot = oldIndex - position;
		if (index >= 0 && slot > -1 && slot < oldCapacity && (index != oldIndex || slot >= visibleRows)) {
			next = restoredStart(index, slot, rows.size(), visibleRows);
		}
		if (next != position || position > limit()) setPosition(next);
	}

	/** Restore the original slot after a combined data and capacity change. */
	public void restoreSlot(double previousSlot) {
		if (!freeMode()) return;
		int index = selectedIndex();
		if (index < 0 || (previousSlot == index - position && previousSlot > -1 && previousSlot < visibleRows)) return;
		setWindowStart(restoredStart(index, previousSlot, rows.size(), visibleRows));
	}

	/** A clipped row keeps its slot as long as some part still intersects the window. */
	public static double restoredStart(int selectedIndex, double previousSlot, int total, int capacity) {
		if (total <= 0 || capacity <= 0) return 0;
		int visible = Math.min(capacity, total);
		int selected = Math.clamp(selectedIndex, 0, total - 1);
		double slot = previousSlot;
		if (slot >= visible) slot = visible - 1;
		else if (slot <= -1 || Double.isNaN(slot)) slot = 0;
		// Reordering to a larger index can round a sliver of overlap to exactly zero.
		double start = Math.clamp(selected - slot, Math.nextUp((double) selected - visible), Math.nextDown(selected + 1.0));
		return Math.clamp(start, 0, total - visible);
	}

	public void resetKinds(@NotNull Set<@NotNull InventoryResourceKind> kinds) {
		scrolledKinds.removeAll(kinds);
	}

	/** Updates one existing row count in place; never reorders. */
	public boolean updateCount(@NotNull String key, long count) {
		@Nullable Row row = byKey.get(key);

		if (row == null) {
			return false;
		}

		row.count = count;
		return true;
	}

	/** Selects by index, clamped to the list bounds. */
	public void select(int index) {
		if (rows.isEmpty()) return;
		if (freeMode()) pointAt(Math.clamp(index, 0, rows.size() - 1), true);
		else selectMapped(index);
	}

	/**
	 * Selects the row under the pointer in Free, or clears the selection for -1.
	 * Set {@code browse} for player input so the selected group keeps its order.
	 * A layout refresh passes {@code false}.
	 */
	public void pointAt(int index, boolean browse) {
		if (!freeMode()) return;
		selectedKey = keyAt(index);
		if (browse) markScrolled();
	}

	/** Physical Full Mapping input in row coordinates, with ties going to the lower row. */
	public void selectMapped(double position) {
		if (freeMode() || rows.isEmpty() || !Double.isFinite(position)) return;
		setPosition(position);
		markScrolled();
	}

	/** Selects an existing key; returns whether it was found. */
	public boolean select(@NotNull String key) {
		Objects.requireNonNull(key, "key");

		if (!byKey.containsKey(key)) {
			return false;
		}

		if (!key.equals(selectedKey)) {
			selectedKey = key;
			int index = selectedIndex();
			if (freeMode()) setWindowStart(restoredStart(index, index - position, rows.size(), visibleRows));
			else setPosition(index);
			markScrolled();
		}

		return true;
	}

	/** Selects the requested row on page zero without browsing. */
	public void initializeSelection(int index) {
		if (!open || rows.isEmpty()) return;
		int firstScreenRows = Math.min(rows.size(), visibleRows);
		int target = Math.clamp(index, 0, firstScreenRows - 1);
		setPosition(freeMode() ? 0 : target);
		if (freeMode()) pointAt(target, false);
	}

	/** Non-input Free positioning, e.g. to expose a partially visible row. */
	public boolean setWindowStart(double start) {
		if (!freeMode() || !Double.isFinite(start)) return false;
		double before = position;
		setPosition(start);
		return position != before;
	}

	/**
	 * Positive deltas move down. Free moves only the window. Full Mapping moves
	 * the pointer's row coordinate even if there are no hidden rows.
	 */
	public boolean scrollBy(double rows) {
		return Double.isFinite(rows) && rows != 0 && scrollBy(BigDecimal.valueOf(rows));
	}

	/** A new absolute placement or a clamped endpoint ends a wheel sample, not the row coordinate. */
	boolean continuesWheelSample() {
		return freeMode() ? scrollPosition != null : mappedWheelSample;
	}

	@Nullable BigDecimal scrollPosition() {
		return scrollPosition;
	}

	@NotNull MappedRow mappedRow() {
		return mappedRow;
	}

	boolean scrollMapped(@NotNull BigDecimal travel, @NotNull BigDecimal unitsPerRow) {
		if (freeMode() || rows.isEmpty() || travel.signum() == 0) return false;
		double before = position;
		markScrolled();
		setMapped(mappedRow.plus(travel, unitsPerRow), true);
		markScrolled();
		return position != before;
	}

	boolean scrollBy(@NotNull BigDecimal delta) {
		if (!freeMode()) return scrollMapped(delta, BigDecimal.ONE);
		if (rows.isEmpty() || delta.signum() == 0) return false;
		double before = position;
		@NotNull BigDecimal start = scrollPosition == null ? BigDecimal.valueOf(before) : scrollPosition;
		// Clamp the sum, not just its projection, so reversal or growth never spends overshoot.
		@NotNull BigDecimal next = start.add(delta).max(BigDecimal.ZERO).min(BigDecimal.valueOf(limit()));
		position = projectScroll(next, BigDecimal.ONE);
		scrollPosition = position == 0 || position == limit() ? null : next;
		if (position != before) {
			// Item and fluid groups are contiguous. The span's ends cover both
			// groups even if the pointer is outside the list during a long scroll.
			int first = (int) Math.floor(Math.min(before, position));
			int last = (int) Math.ceil(Math.max(before, position)) + visibleRows - 1;
			scrolledKinds.add(this.rows.get(first).resourceKind);
			scrolledKinds.add(this.rows.get(last).resourceKind);
		} else {
			markScrolled();
		}
		return position != before;
	}

	private static double projectScroll(@NotNull BigDecimal numerator, @NotNull BigDecimal denominator) {
		double rounded = denominator.equals(BigDecimal.ONE) ? numerator.doubleValue()
			: numerator.divide(denominator, MathContext.DECIMAL128).doubleValue();
		// Only a conversion onto a whole or half row can hide which side of that mark we reached.
		if (rounded * 2 != Math.rint(rounded * 2)) return rounded;
		int side = numerator.compareTo(BigDecimal.valueOf(rounded).multiply(denominator));
		return side < 0 ? Math.nextDown(rounded) : side > 0 ? Math.nextUp(rounded) : rounded;
	}

	private int limit() {
		return Math.max(0, rows.size() - (freeMode() ? visibleRows : 1));
	}

	private void setPosition(double target) {
		if (freeMode()) {
			position = Math.clamp(target, 0, limit());
			scrollPosition = null;
		} else setMapped(MappedRow.ZERO.plus(BigDecimal.valueOf(target), BigDecimal.ONE), false);
	}

	void selectMapped(@NotNull MappedRow target) {
		if (freeMode() || rows.isEmpty()) return;
		double before = position;
		setMapped(target, false);
		if (position != before) markScrolled();
	}

	private void setMapped(@NotNull MappedRow target, boolean wheel) {
		mappedRow = target.clamp(limit());
		selectedKey = keyAt(mappedRow.nearest());
		position = projectScroll(new BigDecimal(mappedRow.numerator()), new BigDecimal(mappedRow.denominator()));
		mappedWheelSample = wheel && position > 0 && position < limit();
	}

	/**
	 * Scrolls by whole steps and returns the change in row index. Free compares
	 * the first visible row before and after scrolling. Full Mapping compares the selection.
	 */
	public int glide(int steps) {
		return scrollRows(steps);
	}

	public int wheel(float rowDelta) {
		// Back suppresses manual wheel input, not a Free edge scroll at the same Y.
		return backHoverFocused ? 0 : scrollRows(rowDelta);
	}

	private int scrollRows(double delta) {
		int before = freeMode() ? windowFirst() : selectedIndex();
		if (!scrollBy(delta)) return 0;
		return (freeMode() ? windowFirst() : selectedIndex()) - before;
	}

	public void setBackHoverFocused(boolean focused) {
		this.backHoverFocused = focused;
	}

	/**
	 * Keeps existing rows in order when new entries arrive in the selected group.
	 */
	public void markScrolled() {
		@Nullable Row selected = selectedKey == null ? null : byKey.get(selectedKey);
		if (selected != null) scrolledKinds.add(selected.resourceKind);
	}

	public boolean isBackHoverFocused() {
		return backHoverFocused;
	}

	public void setStatus(@NotNull Status status) {
		this.status = Objects.requireNonNull(status, "status");
	}

	public @NotNull Status status() {
		return status;
	}

	public int size() {
		return rows.size();
	}

	public int selectedIndex() {
		return selectedKey == null ? -1 : indexOf(selectedKey);
	}

	/** Resolve a navigation candidate without turning it into a direct selection. */
	int indexOf(@NotNull String key) {
		for (int i = 0; i < rows.size(); i++) {
			if (rows.get(i).key.equals(key)) {
				return i;
			}
		}

		return -1;
	}

	/** Returns the row key at a legal index without exposing mutable row state. */
	@Nullable String keyAt(int index) {
		return index >= 0 && index < rows.size() ? rows.get(index).key : null;
	}

	public @Nullable String selectedKey() {
		return selectedKey;
	}

	/** Continuous pointer coordinate for Full Mapping. */
	public double mappedPosition() {
		return freeMode() ? Math.max(0, selectedIndex()) : position;
	}

	public double windowStart() {
		if (freeMode()) return position;
		return Math.clamp(position - (visibleRows - 1) * 0.5, 0, Math.max(0, rows.size() - visibleRows));
	}

	public int windowFirst() {
		return (int) Math.floor(windowStart());
	}

	public @NotNull Direction direction() {
		return direction;
	}

	/** The frozen return-side rule: vertical parents keep Back left. */
	public static @NotNull Direction directionFor(double parentBearingDegrees) {
		double bearing = normalize(parentBearingDegrees);
		boolean vertical = bearing < 3.0 || bearing > 357.0 || Math.abs(bearing - 180.0) < 3.0;

		if (vertical) {
			return Direction.BACK_LEFT;
		}

		if (bearing > 0.0 && bearing < 180.0) {
			return new Direction(Side.RIGHT, Side.LEFT);
		}

		return Direction.BACK_LEFT;
	}

	/** Immutable snapshot of the current rows and selection state. */
	public @NotNull Snapshot snapshot() {
		@NotNull List<@NotNull Entry> entries = new ArrayList<>(rows.size());

		for (@NotNull Row row : rows) {
			entries.add(new Entry(row.resourceKind, row.key, row.label, row.count, row.quality));
		}

		return new Snapshot(
			open,
			List.copyOf(entries),
			selectedIndex(),
			selectedKey,
			windowStart(),
			direction,
			status,
			axisX,
			glideBaseY);
	}

	boolean freeMode() {
		return mode == InventoryInteractionMode.FREE;
	}

	private void sortByQuantity() {
		rows.sort(byQuantity());
	}

	private static @NotNull Comparator<@NotNull Row> byQuantity() {
		return Comparator.comparing((@NotNull Row row) -> row.resourceKind)
			.thenComparing(Comparator.comparingLong((@NotNull Row row) -> row.count).reversed())
			.thenComparingLong((@NotNull Row row) -> row.sequence);
	}

	private static double normalize(double degrees) {
		return ((degrees % 360.0) + 360.0) % 360.0;
	}
}
