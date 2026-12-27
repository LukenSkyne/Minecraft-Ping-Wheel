package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.client.spatial.SpatialController.Viewport;
import nx.pingwheel.common.config.ConfigDefaults;
import nx.pingwheel.common.render.SpatialInventoryLayout;

/**
 * List-only gesture state. The controller remains the sole pointer owner: this
 * adapter retains exterior-side progress, physical gesture evidence and wheel
 * acceleration. Only Full Mapping locks Y after scrolling. Free edge motion
 * has an independent frame clock. Geometry is unanimated controller space.
 */
@NotNullByDefault
public final class InventoryGesture {

	@NotNullByDefault
	public enum Action { NONE, FORWARD }

	private static final double WHEEL_UNLOCK = 14.0;
	private static final double CONE_TANGENT = Math.tan(Math.toRadians(25.0));
	private static final @NotNull Point ZERO = new Point(0, 0);
	private final @NotNull InventoryListModel list;
	private final @NotNull InventoryEdgeScroll edge;
	private final @NotNull InventoryWheelMotion wheel;
	private final double deadzone;
	private final double stroke;
	private final boolean backGesturesEnabled;
	private boolean forwardEnabled = true;
	private double backSign;
	private double horizontalProgress;
	// Distinguishes an exact landing from a strict crossing without retaining any reversal debt.
	private boolean beyondSharedThreshold;
	private double lastPointerX = Double.NaN;
	private double visibleApproachEdge = Double.NaN;
	private double coordinateRoundoff;
	private double progressRoundoff;
	/** Raw signed credit, kept in its original units across a pan, relayout or paused Forward gesture. */
	private @NotNull BigDecimal wheelUnlockTravel = BigDecimal.ZERO;
	private int unlockUnits = 1;
	private boolean wheelLocked;
	private double physicalBackTravel;
	private double backDirectionY = Double.NaN;
	private long backFocusedAt;
	private @Nullable Point backApproach;
	private @Nullable Point backCorner;
	private double forwardStartX = Double.NaN;
	private double forwardApproachY;
	private long forwardFocusedAt;
	private @Nullable Point forwardCorner;
	private double forwardOutboundY;

	public InventoryGesture(@NotNull InventoryListModel list, double deadzone, double stroke, boolean backGesturesEnabled) {
		this(list, deadzone, stroke, backGesturesEnabled, ConfigDefaults.Client.SpatialSelector.INVENTORY_EDGE_SCROLL_RATE);
	}

	InventoryGesture(@NotNull InventoryListModel list, double deadzone, double stroke, boolean backGesturesEnabled,
		@NotNull BigDecimal edgeScrollRate) {
		this(list, deadzone, stroke, backGesturesEnabled, edgeScrollRate,
			ConfigDefaults.Client.SpatialSelector.INVENTORY_WHEEL_SENSITIVITY,
			ConfigDefaults.Client.SpatialSelector.INVENTORY_WHEEL_ACCELERATION);
	}

	public InventoryGesture(@NotNull InventoryListModel list, double deadzone, double stroke, boolean backGesturesEnabled,
		@NotNull BigDecimal edgeScrollRate, @NotNull BigDecimal wheelSensitivity, @NotNull BigDecimal wheelAcceleration) {
		this.list = Objects.requireNonNull(list, "list");
		edge = new InventoryEdgeScroll(list, Objects.requireNonNull(edgeScrollRate, "edgeScrollRate"));
		Objects.requireNonNull(wheelSensitivity, "wheelSensitivity");
		Objects.requireNonNull(wheelAcceleration, "wheelAcceleration");
		wheel = list.freeMode() ? new InventoryWheelMotion(wheelSensitivity, wheelAcceleration)
			: new InventoryWheelMotion(BigDecimal.ONE, BigDecimal.ZERO);
		if (!Double.isFinite(deadzone) || deadzone < 0 || !Double.isFinite(stroke) || stroke <= 0 || stroke < deadzone)
			throw new IllegalArgumentException("invalid side thresholds");
		this.deadzone = deadzone;
		this.stroke = stroke;
		this.backGesturesEnabled = backGesturesEnabled;
	}

	public void begin(InventoryListModel.@NotNull Direction direction) {
		backSign = Objects.requireNonNull(direction).back() == InventoryListModel.Side.LEFT ? -1 : 1;
		rebase();
	}

	/** The session confines X at the disabled edge. Discard only Forward's side credit. */
	void setForwardEnabled(boolean enabled) {
		forwardEnabled = enabled || list.freeMode();
		if (forwardEnabled) return;
		resetForwardEvidence();
		if (horizontalProgress * -backSign > 0) {
			horizontalProgress = 0;
			beyondSharedThreshold = false;
			progressRoundoff = 0;
			visibleApproachEdge = Double.NaN;
		}
	}

	/** A surface handoff is not physical movement and never releases held Back. */
	public void rebase() {
		resetSideProgress();
		wheel.reset();
		wheelUnlockTravel = BigDecimal.ZERO;
		wheelLocked = false;
		cancelEdge();
	}

	/** Initial panel centering ends an exterior approach without changing wheel ownership. */
	void resetSideProgress() {
		horizontalProgress = 0;
		beyondSharedThreshold = false;
		lastPointerX = Double.NaN;
		visibleApproachEdge = Double.NaN;
		coordinateRoundoff = 0;
		progressRoundoff = 0;
		resetBackEvidence();
		resetForwardEvidence();
	}

	/** A system displacement cannot continue a physical approach or pending turn. */
	void resetBackEvidence() {
		physicalBackTravel = 0;
		backDirectionY = Double.NaN;
		backApproach = null;
		backCorner = null;
	}

	void resetForwardEvidence() {
		forwardStartX = Double.NaN;
		forwardApproachY = 0;
		forwardOutboundY = 0;
		forwardCorner = null;
	}

	/** Ignore only this sample's near-vertical dx, not previously earned side progress. */
	public double horizontalDelta(double dx, double dy) {
		if (!Double.isFinite(dx) || !Double.isFinite(dy)) return 0;
		return dy != 0 && Math.abs(dx) <= Math.abs(dy) * CONE_TANGENT ? 0 : dx;
	}

	/** Applies a one-to-one mapping between raw GUI input and pointer displacement. */
	public @NotNull Action moveHorizontal(double rawDx, double beforeX, double afterX, double panelLeft, double panelRight,
		@Nullable Viewport viewport) {
		return moveHorizontal(rawDx, rawDx, beforeX, afterX, panelLeft, panelRight, viewport, 1.0);
	}

	/**
	 * Admit visible travel outside the panel, plus unspent raw input at its
	 * corresponding screen edge. An unreachable panel edge uses that screen edge
	 * as its boundary. Alignment never calls this method.
	 */
	@NotNull Action moveHorizontal(double rawDx, double requestedDx, double beforeX, double afterX,
		double panelLeft, double panelRight, @Nullable Viewport viewport, double pointerSensitivity) {
		boolean scaled = pointerSensitivity != 1.0;
		boolean sharedThreshold = deadzone == stroke;
		boolean trackRoundoff = scaled || sharedThreshold;
		if (beforeX != lastPointerX) {
			// Observe a system X correction without crediting its displacement or clearing earned progress.
			lastPointerX = beforeX;
			visibleApproachEdge = Double.NaN;
			coordinateRoundoff = 0;
			progressRoundoff = 0;
		}
		if (!Double.isFinite(rawDx) || rawDx == 0) return Action.NONE;
		// Mirror leftward samples so both sides use the same increasing coordinate.
		boolean rightward = rawDx > 0;
		double direction = rightward ? 1 : -1;
		double before = direction * beforeX, after = direction * afterX;
		double near = rightward ? panelLeft : -panelRight;
		double far = rightward ? panelRight : -panelLeft;
		double requestedTravel = Math.abs(requestedDx);
		double screenFar = 0;
		if (viewport != null) {
			double screenLeft = -viewport.centerX() - viewport.viewX();
			double screenRight = viewport.width() - 1.0 - viewport.centerX() - viewport.viewX();
			double screenNear = rightward ? screenLeft : -screenRight;
			screenFar = rightward ? screenRight : -screenLeft;
			near = Math.clamp(near, screenNear, screenFar);
			far = Math.clamp(far, screenNear, screenFar);
		}

		boolean atScreenEdge = trackRoundoff && viewport != null && after == screenFar;
		if (requestedDx == 0 && !atScreenEdge) return Action.NONE;
		if (sharedThreshold && after == before && !atScreenEdge) return Action.NONE;
		lastPointerX = afterX;
		double coordinateBudget = 0;
		if (trackRoundoff) {
			if (after != before) {
				// Bound delta conversion and pointer addition roundoff across accepted X updates, even inside the panel.
				coordinateBudget = coordinateRoundoff + 4 * Math.ulp(requestedTravel);
				if (!atScreenEdge) coordinateBudget += Math.ulp(after);
			}
			if (atScreenEdge) coordinateRoundoff = 0;
			else if (after != before) coordinateRoundoff = coordinateBudget;
		}

		double previous = horizontalProgress;
		double previousApproachEdge = visibleApproachEdge;
		visibleApproachEdge = Double.NaN;
		boolean previouslyBeyond = beyondSharedThreshold;
		beyondSharedThreshold = false;
		double progress = direction * previous;
		if (after < near) {
			// Still on the opposite side: the screen edge ahead cannot have clipped this sample.
			progress = Math.min(0, progress + (sharedThreshold ? after - before : requestedTravel));
		} else if (!forwardEnabled && direction == -backSign) {
			// Withdraw Back first, but never bank the tail of the request at the disabled edge.
			progress = 0;
			if (after >= far) {
				coordinateRoundoff = 0;
				resetBackEvidence();
			}
		} else {
			// Unequal thresholds retain their existing fractional request-based accounting away from edge contact.
			double exterior = sharedThreshold || atScreenEdge ? Math.max(0, after - Math.max(far, before))
				: Math.max(0, requestedTravel - Math.max(0, far - before));
			double carried = Math.max(0, progress);
			double earned = carried + exterior;
			double visibleRoundoff = 0;
			if (sharedThreshold && exterior > 0) {
				// Settle directly from the physical endpoint when the earlier visible span is all
				// admitted. After alignment, clipping or capping, only credit the fresh exterior delta.
				double visibleBefore = Math.max(0, before - far);
				if (carried == visibleBefore) earned = after - far;
				if (Double.isFinite(earned)) visibleRoundoff = coordinateBudget + Math.ulp(earned);
			} else if (!sharedThreshold && scaled && viewport != null && after > before && exterior > 0
				&& screenFar - after <= coordinateBudget) {
				double visibleSpan = Math.max(0, after - far);
				double difference = earned - visibleSpan;
				// Progress summation error is relevant to visible credit only, not edge or raw input detection.
				double budget = coordinateBudget + progressRoundoff + Math.ulp(earned) + Math.ulp(visibleSpan);
				if ((atScreenEdge || difference > 0) && Math.abs(difference) <= budget) {
					earned = visibleSpan;
					progressRoundoff = 0;
				}
			} else if (!sharedThreshold && earned < stroke && after > Math.max(before, far)
				&& (direction != backSign || viewport == null || after < screenFar)
				&& (before <= far || previousApproachEdge == far)) {
				// Split fractional requests can sum just short at the exact physical stroke.
				// Forward can land exactly on the panel stroke in either mode. Only trust a
				// continuous visible approach from this edge, never alignment or a raw tail.
				if (after - far >= stroke) earned = stroke;
				else visibleApproachEdge = far;
			}
			double unspentRaw = 0;
			double rawRoundoff = 0;
			if (atScreenEdge) {
				double available = after - before;
				if (available == 0) unspentRaw = Math.abs(rawDx); // Fresh input while pinned spends nothing on the pointer.
				else if (requestedTravel - available > coordinateBudget + Math.ulp(available)) {
					unspentRaw = Math.max(0, Math.abs(rawDx) - available / pointerSensitivity);
					rawRoundoff = (coordinateBudget + Math.ulp(available)) / pointerSensitivity + Math.ulp(unspentRaw);
				}
			}
			if (exterior > 0 || unspentRaw > 0) {
				double total = earned + unspentRaw;
				if (sharedThreshold) {
					// Only arrival can have a rounding-sized apparent overshoot. The bounds account for
					// native conversion, pointer addition and prior split credits, not extra deadzone pixels.
					double budget = visibleRoundoff + rawRoundoff + progressRoundoff;
					if (unspentRaw > 0 && earned > 0 && Double.isFinite(total)) budget += Math.ulp(total);
					beyondSharedThreshold = carried == stroke || total - stroke > budget;
				}
				progress = Math.min(stroke, total);
			} else progress = 0;
		}
		if (trackRoundoff) progressRoundoff = progress == 0 || Math.abs(progress) == stroke ? 0 : progressRoundoff + Math.ulp(progress);
		horizontalProgress = progress == 0 ? 0 : direction * progress;
		if (horizontalProgress == previous && beyondSharedThreshold == previouslyBeyond) return Action.NONE;
		return forwardStrokeReached() ? Action.FORWARD : Action.NONE;
	}

	/**
	 * Evaluate one timed two-dimensional sample after pointer settlement. Back's
	 * physical net X is separate from side progress, which may include raw
	 * screen-edge extrapolation. The caller supplies admitted Y before any row
	 * speed gain, or requested Y while side intent freezes the pointer.
	 */
	boolean sampleBack(@NotNull Point before, @NotNull Point after, double requestedDx, double requestedDy,
		boolean wasBackFocused, @NotNull Action navigation, double panelLeft, double panelRight, double panelCenterY,
		double parentDistance, @Nullable Viewport viewport, long nowMillis) {
		if (!backGesturesEnabled) return false;
		double outward = backSign * (after.x() - before.x());
		if (navigation == Action.FORWARD || !Double.isFinite(outward)) {
			resetBackEvidence();
			return false;
		}
		boolean focused = isBackSideFocused();
		if (!wasBackFocused) backFocusedAt = nowMillis;

		double edge = backSign < 0 ? panelLeft : panelRight;
		double beforeExterior = Math.max(0, backSign * (before.x() - edge));
		double afterExterior = Math.max(0, backSign * (after.x() - edge));
		double beforeTravel = physicalBackTravel;
		physicalBackTravel = Math.max(0, beforeTravel + (afterExterior - beforeExterior));

		double beforeY = Double.isNaN(backDirectionY) ? before.y() : backDirectionY;
		double afterY = after.y();
		if (viewport != null) {
			beforeY = confinedY(beforeY, viewport);
			double dy = sideIntent() ? projectedDy(after.x() - before.x(), requestedDx, requestedDy) : requestedDy;
			afterY = confinedY(beforeY + dy, viewport);
		}

		@NotNull Point previous = new Point(beforeTravel, beforeY);
		@NotNull Point current = new Point(physicalBackTravel, afterY);
		if (backApproach == null && physicalBackTravel > beforeTravel) {
			// Interpolate the actual approach at the panel crossing. Off-centre
			// strokes have their own inbound bearing; re-entry can start exterior.
			double intoExterior = Math.clamp(1 - (afterExterior - beforeExterior) / outward, 0, 1);
			backApproach = new Point(beforeTravel, Math.fma(intoExterior, afterY - beforeY, beforeY));
		}
		boolean turn = false;
		if (wasBackFocused && beforeTravel >= stroke && nowMillis - backFocusedAt >= SpatialController.ENTRY_MIN_ELAPSED_MILLIS
			&& backApproach != null) {
			if (backCorner == null) backCorner = previous;
			// Unlike retrace, the outbound segment may end inside the panel.
			@NotNull Point tip = new Point(beforeTravel + outward, afterY);
			if (SpatialController.hasTurnSegment(backCorner, tip)) {
				turn = SpatialController.turns(backApproach, backCorner, tip);
				// The qualified-length segment was straight, so none of it belongs
				// to the next outbound segment. Short ones still accumulate net.
				if (!turn) backCorner = tip;
			}
		} else backCorner = null;
		if (!focused) {
			backCorner = null;
			// A later row can begin a new stroke while X is still exterior. Only
			// the continuous physical projection for the fixed retrace axis survives.
			if (wasBackFocused) backApproach = null;
		}
		if (physicalBackTravel == 0) backApproach = null;
		// The approach begins at the panel edge, before focus. Never resume it from an accelerated row position.
		backDirectionY = focused || backApproach != null ? afterY : Double.NaN;

		// Project the real parent/child distance outward from the fixed mid-edge.
		return turn || focused && SpatialController.retraces(new Point(0, panelCenterY),
			new Point(parentDistance, panelCenterY), previous, current);
	}

	/**
	 * Full Mapping only. The caller gates gesture awareness and row eligibility.
	 * A corner retained from an earlier sample proves both side admission and a
	 * real exterior stroke before this movement. Return only the outbound GUI delta.
	 */
	SpatialController.@Nullable Point sampleForward(@NotNull Point before, @NotNull Point after, double requestedDx,
		double requestedDy, boolean wasForwardFocused, double panelLeft, double panelRight, double panelCenterY,
		@Nullable Viewport viewport, long nowMillis) {
		if (!forwardEnabled || list.freeMode()) return null;
		double fromX = before.x();
		if (Double.isNaN(forwardStartX)) {
			// Interpolate the first diagonal at the crossing. A reset already outside
			// the panel can only earn fresh travel from the corrected pointer.
			fromX = backSign < 0 ? Math.max(fromX, panelRight) : Math.min(fromX, panelLeft);
			if (-backSign * (after.x() - fromX) <= 0) return null;
			forwardStartX = fromX;
			forwardFocusedAt = nowMillis;
		}
		if (!wasForwardFocused) forwardFocusedAt = nowMillis;
		double physicalTravel = -backSign * (after.x() - forwardStartX);
		if (physicalTravel <= 0) {
			resetForwardEvidence();
			return null;
		}
		// The approach is a vector, not a second on-screen pointer. Clamping its Y
		// at the mapped row or the center would flatten a steep straight stroke.
		double dy = projectedDy(after.x() - fromX, requestedDx, requestedDy);
		forwardApproachY += dy;
		@Nullable Point corner = forwardCorner;
		if (wasForwardFocused && corner != null && nowMillis - forwardFocusedAt >= SpatialController.ENTRY_MIN_ELAPSED_MILLIS) {
			// Limit the usable departure to the centered lane, but keep its true
			// bearing: running out of vertical space cannot bend a straight line.
			double center = confinedY(panelCenterY, viewport);
			forwardOutboundY += dy;
			double availableY = confinedY(center + forwardOutboundY, viewport) - center;
			@NotNull Point outbound = new Point(after.x() - corner.x(), availableY);
			if (SpatialController.hasTurnSegment(ZERO, outbound)) {
				if (turnsFromForward(corner, outbound, center)) {
					resetForwardEvidence();
					return outbound;
				}
			} else if (isForwardSideFocused()) {
				// A short inward diagonal can finish inside the stroke. Keep the
				// qualified corner while it still belongs to the same focus.
				return null;
			}
		}
		forwardOutboundY = 0;
		forwardCorner = forwardStrokeReached() && physicalTravel >= stroke ? new Point(after.x(), forwardApproachY) : null;
		return null;
	}

	private boolean turnsFromForward(@NotNull Point corner, @NotNull Point outbound, double center) {
		// Neither horizontal travel nor roundoff left by cancelling Y samples is a departure.
		if (Math.abs(outbound.y()) <= Math.ulp(Math.max(Math.abs(center), Math.abs(outbound.x())))) return false;
		// Test the actual approach line in either direction. A reversal with a little
		// lateral noise must clear the same turn angle as an outward continuation.
		double dx = corner.x() - forwardStartX, dy = corner.y();
		double sign = dx * outbound.x() + dy * forwardOutboundY < 0 ? 1 : -1;
		return SpatialController.turns(new Point(sign * dx, sign * dy), ZERO, new Point(outbound.x(), forwardOutboundY));
	}

	/** Frozen Y follows only the visible prefix of mixed motion. A fresh vertical sample uses all Y. */
	private static double projectedDy(double visibleDx, double requestedDx, double requestedDy) {
		double portion = requestedDx == 0 ? 1 : Math.min(1, Math.abs(visibleDx / requestedDx));
		return requestedDy * portion;
	}

	private static double confinedY(double y, @Nullable Viewport viewport) {
		if (viewport == null) return y;
		return Math.clamp(y, -viewport.centerY() - viewport.viewY(), viewport.height() - 1.0 - viewport.centerY() - viewport.viewY());
	}

	/** Signed-net raw GUI travel unlocks Y; only the excess over the lock is admitted. */
	public double verticalDelta(double dy) {
		if (!Double.isFinite(dy)) return 0;
		if (sideIntent()) {
			if (isBackSideFocused()) wheelUnlockTravel = BigDecimal.ZERO;
			return 0;
		}
		if (!wheelLocked || dy == 0) return dy;
		@NotNull BigDecimal net = wheelUnlockTravel(1).add(BigDecimal.valueOf(dy));
		@NotNull BigDecimal spent = consumeWheelUnlock(net, 1);
		return wheelLocked ? 0 : net.subtract(spent).doubleValue();
	}

	boolean wheelLocked() { return wheelLocked; }

	@NotNull BigDecimal wheelUnlockTravel(int units) {
		if (units == unlockUnits || wheelUnlockTravel.signum() == 0) return wheelUnlockTravel;
		return wheelUnlockTravel.multiply(BigDecimal.valueOf(units)).divide(BigDecimal.valueOf(unlockUnits), MathContext.DECIMAL128);
	}

	/** One unit per GUI pixel for replay, window height units per GUI pixel for native spans. */
	@NotNull BigDecimal consumeWheelUnlock(@NotNull BigDecimal net, int units) {
		@NotNull BigDecimal threshold = BigDecimal.valueOf(WHEEL_UNLOCK * units);
		if (net.abs().compareTo(threshold) < 0) {
			wheelUnlockTravel = net;
			unlockUnits = units;
			return BigDecimal.ZERO;
		}
		wheelLocked = false;
		wheelUnlockTravel = BigDecimal.ZERO;
		return net.signum() < 0 ? threshold.negate() : threshold;
	}

	/** Full mapping: physical Y selection never snaps the pointer back to its row representative. */
	public void selectAt(double pointerY, @Nullable Viewport viewport) {
		if (viewport == null || list.size() == 0 || viewport.height() <= 1 || !Double.isFinite(pointerY)) return;
		double last = list.size() - 1.0;
		if (last == 0) {
			list.selectMapped(0);
			return;
		}
		double pixels = viewport.height() - 1.0;
		double screenY = Math.clamp(pointerY + viewport.viewY() + viewport.centerY(), 0, pixels);
		double position = screenY * last / pixels;
		double halfStep = Math.rint(position * 2) * 0.5;
		list.selectMapped(preserveSide(pointerY, pointerAt(halfStep, last, viewport), position, halfStep));
	}

	/** GUI replay has already rounded the input and its corresponding half-step marks to doubles. */
	void selectByTravel(double startRow, double travel, double travelPerRow) {
		double position = startRow + travel / travelPerRow;
		double halfStep = Math.rint(position * 2) * 0.5;
		double mark = (halfStep - startRow) * travelPerRow;
		double next = Math.clamp(preserveSide(travel, mark, position, halfStep), 0, list.size() - 1.0);
		if (next != list.mappedPosition()) list.selectMapped(next);
	}

	/** Full mapping: first/last representatives are the inclusive screen endpoints. */
	public double selectedY(@NotNull Viewport viewport) {
		double top = -viewport.centerY() - viewport.viewY();
		if (list.size() <= 1 || viewport.height() <= 1) return top;
		double last = list.size() - 1.0;
		double position = list.mappedPosition();
		double halfStep = Math.rint(position * 2) * 0.5;
		double y = preserveSide(position, halfStep, pointerAt(position, last, viewport), pointerAt(halfStep, last, viewport));
		return Math.clamp(y, top, viewport.height() - 1.0 - viewport.centerY() - viewport.viewY());
	}

	private static double pointerAt(double position, double last, @NotNull Viewport viewport) {
		// Subtract the screen center before division so a small controller offset isn't lost.
		return Math.fma(position, viewport.height() - 1.0, -viewport.centerY() * last) / last - viewport.viewY();
	}

	/**
	 * Converting between pointer Y and row position can round a value across a
	 * selection boundary. Compare with the mark in the original coordinates and
	 * use the nearest double on the correct side after conversion. Check row
	 * centers too, since a half-step from a center lands exactly on a boundary.
	 */
	private static double preserveSide(double source, double mark, double projected, double projectedMark) {
		if (source == mark) return projectedMark;
		if (source < mark && projected >= projectedMark) return Math.nextDown(projectedMark);
		if (source > mark && projected <= projectedMark) return Math.nextUp(projectedMark);
		return projected;
	}

	/** Records when edge scrolling starts or changes direction. The next frame applies the movement. */
	void observeEdge(@NotNull Point pointer, @NotNull SpatialInventoryLayout layout, @Nullable Viewport viewport, long nowMillis) {
		edge.observe(pointer.y(), layout, viewport, nowMillis);
	}

	/** Only the active free list may advance, after navigation and release have had priority. */
	boolean tickEdge(@NotNull Point pointer, @NotNull SpatialInventoryLayout layout, @Nullable Viewport viewport, long nowMillis) {
		return edge.tick(pointer.y(), layout, viewport, nowMillis);
	}

	/** Invalidates only the edge clock, not the window, wheel history, side or Back state. */
	void cancelEdge() {
		edge.cancel();
	}

	/** Treats an untimed wheel callback as occurring at timestamp 0. Live input supplies the interaction clock. */
	public boolean wheelRows(double rows) {
		return wheelRows(rows, 0);
	}

	/** Returns whether the Free window or the Full Mapping position actually changed. */
	public boolean wheelRows(double rows, long nowMillis) {
		if (isBackSideFocused() || !Double.isFinite(rows) || rows == 0) return false;
		if (!list.continuesWheelSample()) wheel.endSample();
		if (list.freeMode()) return list.scrollBy(wheel.exactDisplacement(rows, nowMillis));
		wheelLocked = true;
		wheelUnlockTravel = BigDecimal.ZERO;
		resetBackEvidence();
		resetForwardEvidence();
		return list.scrollMapped(wheel.signedUnits(rows, nowMillis), InventoryWheelMotion.UNITS_PER_ROW);
	}

	public boolean sideIntent() { return beyondSharedThreshold || Math.abs(horizontalProgress) > deadzone; }
	public boolean isBackSideFocused() { return horizontalProgress * backSign > 0 && sideIntent(); }
	public boolean backStrokeReached() { return isBackSideFocused() && horizontalProgress * backSign >= stroke; }
	public boolean isForwardSideFocused() { return forwardEnabled && horizontalProgress * -backSign > 0 && sideIntent(); }
	public boolean forwardStrokeReached() { return isForwardSideFocused() && horizontalProgress * -backSign >= stroke; }
	public double horizontalTravel() { return horizontalProgress; }
}
