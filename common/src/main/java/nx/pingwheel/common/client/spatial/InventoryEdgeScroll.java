package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import nx.pingwheel.common.client.spatial.SpatialController.Viewport;
import nx.pingwheel.common.render.SpatialInventoryLayout;

/** The pointer's current Y determines speed. Only an interaction frame can move the window. */
@NotNullByDefault
final class InventoryEdgeScroll {
	private static final long FRAME_CAP_MILLIS = 50;

	private final @NotNull InventoryListModel list;
	private final @NotNull BigDecimal multiplier;
	private int direction;
	private long tickedAt;
	private long observedAt = Long.MIN_VALUE;

	InventoryEdgeScroll(@NotNull InventoryListModel list, @NotNull BigDecimal multiplier) {
		this.list = list;
		this.multiplier = multiplier;
	}

	void cancel() {
		direction = 0;
		observedAt = Long.MIN_VALUE;
	}

	void observe(double y, @NotNull SpatialInventoryLayout layout, @Nullable Viewport viewport, long nowMillis) {
		if (!list.freeMode() || !list.isOpen() || viewport == null || layout.count() <= 0 || !Double.isFinite(y)) {
			cancel();
			return;
		}
		// Reject frames older than the current geometry without restarting an ongoing interval.
		observedAt = Math.max(observedAt, nowMillis);
		int next = y < layout.rowsTop() ? -1 : y > layout.rowsBottom() ? 1 : 0;
		if (next != direction) {
			tickedAt = observedAt;
			direction = next;
		}
	}

	boolean tick(double y, @NotNull SpatialInventoryLayout layout, @Nullable Viewport viewport, long nowMillis) {
		observe(y, layout, viewport, nowMillis);
		if (direction == 0 || viewport == null || nowMillis < observedAt || nowMillis <= tickedAt) return false;
		long dt = Math.min(nowMillis - tickedAt, FRAME_CAP_MILLIS);
		tickedAt = nowMillis;
		// Keep ticking at an endpoint without banking time or requiring a new push after an append.
		if (dt <= 0 || (direction < 0 ? list.windowStart() <= 0 : list.windowStart() >= list.size() - layout.count()))
			return false;

		double edge = direction < 0 ? layout.rowsTop() : layout.rowsBottom();
		double limit = (direction < 0 ? 0 : viewport.height() - 1.0) - viewport.centerY() - viewport.viewY();
		double available = direction * (limit - edge);
		if (!Double.isFinite(available) || available <= 0) return false;
		double depth = direction * (y - edge) / available;
		double ramp = Math.clamp((depth - 0.25) / 0.75, 0, 1);
		double maximum = Math.max(20, list.size() / 5.0);
		double speed = Math.fma(maximum - 3, ramp, 3);
		if (!Double.isFinite(speed)) return false;
		// Keep the scaled travel independent of how many frames share the interval.
		@NotNull BigDecimal seconds = BigDecimal.valueOf(direction * dt, 3);
		return list.scrollBy(BigDecimal.valueOf(speed).multiply(multiplier).multiply(seconds));
	}
}
