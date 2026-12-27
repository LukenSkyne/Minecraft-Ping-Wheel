package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Main-thread, bounded keyed visual transitions. Time is supplied by the caller;
 * no frame delta, game object, configuration or inventory operation is owned here.
 * An unchanged target follows one finite smoothstep interval, irrespective of
 * frame count. Retargeting starts at the currently displayed state, including
 * when a key reappears during its exit. Removed keys retain only their detached
 * paint data for one exit interval. At capacity, outgoing keys yield to visible
 * targets; excess targets are omitted in caller order, never retained unboundedly.
 */
public final class SpatialOverlayTransitions<K, V> {

	/** Current follower direction. Only takeover of an existing Cartesian pose can leave this ray. */
	public record Ray(double originX, double originY, double unitX, double unitY) {
		public Ray {
			if (!Double.isFinite(originX) || !Double.isFinite(originY)
				|| !Double.isFinite(unitX) || !Double.isFinite(unitY)
				|| Math.abs(Math.hypot(unitX, unitY) - 1.0) > 1.0e-9) {
				throw new IllegalArgumentException("invalid visual ray");
			}
		}
	}

	public record Target<K, V>(@NotNull K key, double x, double y, double scale, double alpha,
		double entryX, double entryY, @NotNull V data, @Nullable Ray ray, double backgroundAlpha) {

		/** Historical form: the background coverage starts at the foreground alpha. */
		public Target(@NotNull K key, double x, double y, double scale, double alpha,
			double entryX, double entryY, @NotNull V data, @Nullable Ray ray) {
			this(key, x, y, scale, alpha, entryX, entryY, data, ray, alpha);
		}

		/** Historical form without a current ray. */
		public Target(@NotNull K key, double x, double y, double scale, double alpha,
			double entryX, double entryY, @NotNull V data) {
			this(key, x, y, scale, alpha, entryX, entryY, data, null, alpha);
		}

		public Target {
			Objects.requireNonNull(key, "key");
			Objects.requireNonNull(data, "data");
			if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(entryX)
				|| !Double.isFinite(entryY) || !Double.isFinite(scale) || scale <= 0.0
				|| !Double.isFinite(alpha) || alpha < 0.0 || alpha > 1.0
				|| !Double.isFinite(backgroundAlpha) || backgroundAlpha < 0.0 || backgroundAlpha > 1.0) {
				throw new IllegalArgumentException("invalid visual target");
			}
		}
	}

	/**
	 * A detached paint state; exiting states are never interactive. The
	 * independent {@code backgroundAlpha} is a normalized coverage in
	 * {@code [0, 1]}, never a paint multiplier.
	 */
	public record State<K, V>(K key, double x, double y, double scale, double alpha,
		boolean present, V data, double backgroundAlpha) {

		/** Historical form: the background coverage starts at the foreground alpha. */
		public State(K key, double x, double y, double scale, double alpha,
			boolean present, V data) {
			this(key, x, y, scale, alpha, present, data, alpha);
		}
	}

	private record Pose(double x, double y, double scale, double alpha, double backgroundAlpha) {}

	private final class Node {
		@NotNull Pose from;
		@NotNull Pose to;
		long began;
		boolean present = true;
		boolean painted = !requireVisiblePaint;
		boolean returningFromRay;
		double entryX;
		double entryY;
		@NotNull V data;
		@Nullable Ray ray;
		@Nullable Pose takeoverSample;
		double radiusFrom;
		double radiusTo;
		long radiusBegan;
		long radiusSampled;

		Node(@NotNull Target<@NotNull K, @NotNull V> target, long now, boolean reduceMotion) {
			to = pose(target);
			from = reduceMotion ? to : new Pose(target.ray() == null ? target.entryX() : 0.0, target.ray() == null ? target.entryY() : 0.0,
				target.scale() * appearanceScale, 0.0, 0.0);
			began = now;
			updateData(target);
			ray = target.ray();
			if (ray != null) {
				radiusTo = distance(target.x(), target.y(), ray);
				radiusFrom = reduceMotion ? radiusTo : distance(target.entryX(), target.entryY(), ray);
				radiusBegan = radiusSampled = now;
			}
		}

		void updateData(@NotNull Target<@NotNull K, @NotNull V> target) {
			entryX = target.entryX();
			entryY = target.entryY();
			data = target.data();
		}

		@NotNull Pose visualAt(long now) {
			double eased = easedFraction(now, began);
			return new Pose(lerp(from.x(), to.x(), eased), lerp(from.y(), to.y(), eased),
				lerp(from.scale(), to.scale(), eased), lerp(from.alpha(), to.alpha(), eased),
				lerp(from.backgroundAlpha(), to.backgroundAlpha(), eased));
		}

		@NotNull Pose sample(long now) {
			@NotNull Pose visual = visualAt(now);
			if (ray == null) return visual;
			double radius = takeoverSample == null ? radiusAt(now) : radiusTo;
			double x = ray.originX() + ray.unitX() * radius;
			double y = ray.originY() + ray.unitY() * radius;
			if (takeoverSample != null) {
				// Spend only this sample's share of the remaining smoothstep. A turn
				// changes the destination, not the displayed point or the deadline.
				double left = remainingWeight(now);
				if (left > 0.0) {
					double previous = remainingWeight(radiusSampled);
					double step = previous > left ? 1.0 - left / previous : 0.0;
					x = lerp(takeoverSample.x(), x, step);
					y = lerp(takeoverSample.y(), y, step);
				} else {
					takeoverSample = null;
				}
			}
			radiusSampled = now;
			@NotNull Pose result = new Pose(x, y, visual.scale(), visual.alpha(), visual.backgroundAlpha());
			if (takeoverSample != null) takeoverSample = result;
			return result;
		}

		private double remainingWeight(long now) {
			// Evaluate smoothstep backwards to retain precision near the deadline.
			return smoothstep(1.0 - Math.min(1.0, elapsed(now, radiusBegan) / durationNanos));
		}

		double radiusAt(long now) {
			return lerp(radiusFrom, radiusTo, easedFraction(now, radiusBegan));
		}

		void retarget(@NotNull Target<@NotNull K, @NotNull V> target, long now, boolean reduceMotion) {
			@Nullable Ray nextRay = target.ray();
			if (returningFromRay && nextRay == null) {
				// Translating an anchor and recomputing it from the new center can round
				// differently. Adopt the recomputed coordinates before both target checks.
				double drift = Math.max(Math.abs(target.x() - to.x()), Math.abs(target.y() - to.y()));
				if (drift > 0.0 && drift <= 1.0e-9) {
					to = new Pose(target.x(), target.y(), to.scale(), to.alpha(), to.backgroundAlpha());
				}
			}
			// A center rebase has already translated both ends. Only a changed
			// layout anchor should interrupt an in-flight return or breadcrumb.
			returningFromRay = !reduceMotion && nextRay == null && (ray != null
				|| returningFromRay && elapsed(now, began) < durationNanos && target.x() == to.x() && target.y() == to.y());
			if (nextRay != null) {
				double next = distance(target.x(), target.y(), nextRay);
				if (takeoverSample != null && elapsed(now, radiusBegan) > durationNanos) {
					// No frame sampled the landing. Ease any later change as if we had
					// sampled the last takeover radius at the original deadline.
					takeoverSample = null;
					radiusSampled = radiusBegan + durationNanos;
				}
				if (ray == null || reduceMotion) {
					// An unpainted cached title has no Cartesian position to inherit.
					takeoverSample = painted && !reduceMotion ? visualAt(now) : null;
					radiusFrom = painted || reduceMotion ? next : distance(target.entryX(), target.entryY(), nextRay);
					radiusTo = next;
					radiusBegan = radiusSampled = now;
				} else if (takeoverSample != null) {
					// Leave radial easing settled at the latest distance after takeover.
					radiusFrom = radiusTo = next;
				} else if (next != radiusTo) {
					// Continuous moving targets must make time-based progress even when
					// every frame retargets a finite smoothstep near its zero slope.
					double fraction = 1.0 - Math.exp(-3.0 * Math.min(1.0, elapsed(now, radiusSampled) / durationNanos));
					radiusFrom = lerp(radiusAt(now), next, fraction);
					radiusTo = next;
					radiusBegan = now;
				}
				ray = nextRay;
			} else {
				detachRay(now);
			}
			retarget(pose(target), now, reduceMotion);
			updateData(target);
		}

		void detachRay(long now) {
			if (ray == null) return;
			// Return, breadcrumb and exit all start at the actual pose, even mid-handoff.
			from = to = sample(now);
			began = now;
			ray = null;
			takeoverSample = null;
		}

		void exit(long now, boolean reduceMotion) {
			detachRay(now);
			returningFromRay = false;
			retarget(new Pose(entryX, entryY, to.scale() * appearanceScale, 0.0, 0.0), now, reduceMotion);
			present = false;
		}

		void retarget(@NotNull Pose next, long now, boolean reduceMotion) {
			if (reduceMotion) {
				from = next;
				to = next;
				began = now;
			} else if (!next.equals(to)) {
				from = visualAt(now);
				to = next;
				began = now;
			}
		}

		void synchronizePosition() {
			// A non-input relayout must not combine old Cartesian anchors with
			// new paint geometry. A follower already has its rebased start and live
			// endpoint. Neither position rule snaps scale or coverage.
			if (ray == null && !returningFromRay) from = new Pose(to.x(), to.y(), from.scale(), from.alpha(), from.backgroundAlpha());
		}

		void translateGeometry(double x, double y) {
			entryX += x;
			entryY += y;
			if (ray == null) {
				from = translated(from, x, y);
				to = translated(to, x, y);
			} else {
				ray = new Ray(ray.originX() + x, ray.originY() + y, ray.unitX(), ray.unitY());
				if (takeoverSample != null) takeoverSample = translated(takeoverSample, x, y);
			}
		}
	}

	private final long durationNanos;
	private final int capacity;
	private final double appearanceScale;
	private final boolean requireVisiblePaint;
	private final Map<K, Node> nodes = new LinkedHashMap<>();
	private boolean hasTime;
	private long lastTime;

	public SpatialOverlayTransitions(long durationNanos, int capacity, double appearanceScale) {
		this(durationNanos, capacity, appearanceScale, false);
	}

	/** Standalone models expose samples directly. The renderer confirms which poses actually painted. */
	SpatialOverlayTransitions(long durationNanos, int capacity, double appearanceScale, boolean requireVisiblePaint) {
		if (durationNanos <= 0 || capacity <= 0 || !Double.isFinite(appearanceScale)
			|| appearanceScale <= 0.0 || appearanceScale > 1.0) {
			throw new IllegalArgumentException("invalid transition bounds");
		}
		this.durationNanos = durationNanos;
		this.capacity = capacity;
		this.appearanceScale = appearanceScale;
		this.requireVisiblePaint = requireVisiblePaint;
	}

	/** Empty targets fade an inactive overlay; keep calling until {@link #isEmpty()}. */
	public List<State<K, V>> update(List<Target<K, V>> targets, long nowNanos, boolean reduceMotion) {
		return update(targets, nowNanos, reduceMotion, false);
	}

	/** Renderer relayout: commit all presented Cartesian anchors together, without snapping the visual channels. */
	List<State<K, V>> update(List<Target<K, V>> targets, long nowNanos, boolean reduceMotion,
		boolean synchronizeGeometry) {
		Objects.requireNonNull(targets, "targets");
		long now = hasTime ? Math.max(lastTime, nowNanos) : nowNanos;
		hasTime = true;
		lastTime = now;
		nodes.entrySet().removeIf(entry -> !entry.getValue().present
			&& elapsed(now, entry.getValue().began) >= durationNanos);

		Set<K> visible = new LinkedHashSet<>();
		List<Target<K, V>> admitted = new ArrayList<>();
		for (Target<K, V> target : targets) {
			Objects.requireNonNull(target, "target");
			if (visible.size() >= capacity) {
				break;
			}
			if (visible.add(target.key())) {
				admitted.add(target);
			}
		}

		for (Map.Entry<K, Node> entry : nodes.entrySet()) {
			Node node = entry.getValue();
			if (!visible.contains(entry.getKey()) && node.present) {
				node.exit(now, reduceMotion);
			}
		}
		if (reduceMotion) {
			nodes.entrySet().removeIf(entry -> !entry.getValue().present);
		}

		for (@NotNull Target<@NotNull K, @NotNull V> target : admitted) {
			@Nullable Node node = nodes.get(target.key());
			if (node == null) {
				if (nodes.size() >= capacity) {
					var iterator = nodes.entrySet().iterator();
					while (iterator.hasNext()) {
						if (!visible.contains(iterator.next().getKey())) {
							iterator.remove();
							break;
						}
					}
				}
				node = new Node(target, now, reduceMotion);
				nodes.put(target.key(), node);
			} else {
				node.retarget(target, now, reduceMotion);
				node.present = true;
			}
			if (synchronizeGeometry) node.synchronizePosition();
		}

		List<State<K, V>> states = new ArrayList<>(nodes.size());
		// Outgoing content is painted underneath currently presented content.
		for (boolean present : new boolean[] { false, true }) {
			for (Map.Entry<K, Node> entry : nodes.entrySet()) {
				Node node = entry.getValue();
				if (node.present == present) {
					@NotNull Pose pose = node.sample(now);
					states.add(new State<>(entry.getKey(), pose.x(), pose.y(), pose.scale(), pose.alpha(),
						node.present, node.data, pose.backgroundAlpha()));
				}
			}
		}
		return List.copyOf(states);
	}

	public int retainedSize() {
		return nodes.size();
	}

	public boolean isEmpty() {
		return nodes.isEmpty();
	}

	/** Paint evidence belongs to the retained node, including its detached exit, never a later reuse of its key. */
	void markPainted(@NotNull K key) {
		@Nullable Node node = nodes.get(key);
		if (node != null) node.painted = true;
	}

	/** Replace retained paint data without changing a node's pose, timing or lifetime. */
	void updatePaintData(K key, V data) {
		Objects.requireNonNull(data, "data");
		Node node = nodes.get(key);
		if (node != null) node.data = data;
	}

	/** An intentionally hidden exit has no displayed pose to resume on re-entry. */
	void discardExit(@NotNull K key) {
		@Nullable Node node = nodes.get(key);
		if (node != null && !node.present) nodes.remove(key);
	}

	/** A shared GUI-center rebase, including detached paint, with no animation/input time or channel change. */
	void translateGeometry(double deltaX, double deltaY) {
		translateGeometry(deltaX, deltaY, (@NotNull K key) -> true);
	}

	/** Rebase only the poses and exit anchors that share the moving coordinate system. */
	void translateGeometry(double deltaX, double deltaY, @NotNull Predicate<@NotNull K> matches) {
		if (!Double.isFinite(deltaX) || !Double.isFinite(deltaY)) throw new IllegalArgumentException("invalid geometry translation");
		for (Map.@NotNull Entry<@NotNull K, @NotNull Node> entry : nodes.entrySet()) {
			if (matches.test(entry.getKey())) entry.getValue().translateGeometry(deltaX, deltaY);
		}
	}

	/** Hard disposal (disconnect/screen/world change), not the normal visual exit. */
	public void clear() {
		nodes.clear();
		hasTime = false;
		lastTime = 0L;
	}

	private static <K, V> @NotNull Pose pose(@NotNull Target<@NotNull K, @NotNull V> target) {
		return new Pose(target.ray() == null ? target.x() : 0.0, target.ray() == null ? target.y() : 0.0,
			target.scale(), target.alpha(), target.backgroundAlpha());
	}

	private static @NotNull Pose translated(@NotNull Pose pose, double x, double y) {
		return new Pose(pose.x() + x, pose.y() + y, pose.scale(), pose.alpha(), pose.backgroundAlpha());
	}

	private static double distance(double x, double y, @NotNull Ray ray) {
		return Math.hypot(x - ray.originX(), y - ray.originY());
	}

	private double easedFraction(long now, long began) {
		return smoothstep(Math.min(1.0, elapsed(now, began) / durationNanos));
	}

	private static double smoothstep(double fraction) {
		return fraction * fraction * (3.0 - 2.0 * fraction);
	}

	private static double elapsed(long now, long began) {
		if (now <= began) {
			return 0.0;
		}
		long difference = now - began;
		return difference < 0L ? Double.MAX_VALUE : difference;
	}

	private static double lerp(double from, double to, double fraction) {
		return from + (to - from) * fraction;
	}
}
