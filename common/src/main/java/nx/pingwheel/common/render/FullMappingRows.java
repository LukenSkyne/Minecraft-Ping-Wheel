package nx.pingwheel.common.render;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;

/** Immutable Full Mapping projection. Distances and offsets are in unscaled row heights. */
@NotNullByDefault
record FullMappingRows(int capacity, double center, double radius, double curvature, int first, int endExclusive) {
	private static final double FADE_DISTANCE = 0.5;

	private static double radius(int capacity) {
		// Even strips center the two outer rows on the clip edges instead of
		// squeezing an extra row into the strip. One slot keeps its half-row tie.
		return Math.max(0.5, capacity / 2);
	}

	private static double curvature(double radius) {
		// Limit the loss at the settled edge, not the scale of a row fading past it.
		return Math.min(1.0 / 80.0, 0.3 / (radius * radius));
	}

	static @NotNull FullMappingRows of(@NotNull SpatialInventoryView view, int capacity) {
		int total = view.rows().size(), selected = view.selectedIndex();
		double radius = radius(capacity), curvature = curvature(radius);
		// A glide may cross either list end. Limit its lag only to keep the selected key visible.
		double sample = view.mapping().center();
		double center = selected >= 0 && selected < total ? Math.clamp(sample, selected - radius, selected + radius)
			: Math.clamp(sample, 0, total - 1);
		// Only one candidate per side can be past the radius. Check its actual
		// distance even if adding the fade reach rounded onto an integer.
		double reach = radius + FADE_DISTANCE;
		int first = Math.max(0, (int) Math.ceil(center - reach));
		int end = (int) Math.min(total, Math.floor(center + reach) + 1);
		if (!visible(Math.abs(first - center), capacity, radius, curvature)) first++;
		if (!visible(Math.abs(end - 1 - center), capacity, radius, curvature)) end--;
		return new FullMappingRows(capacity, center, radius, curvature, first, end);
	}

	private static boolean visible(double distance, int capacity, double radius, double curvature) {
		return distance <= radius || distance < radius + FADE_DISTANCE
			&& project(distance, radius, curvature) < capacity / 2.0 + scale(distance, curvature) / 2.0;
	}

	double scale(int index) {
		return scale(index - center, curvature);
	}

	private static double scale(double delta, double curvature) {
		return Math.max(0.0, 1.0 - curvature * delta * delta);
	}

	double offset(int index) {
		return project(index - center, radius, curvature);
	}

	static double projectedOffset(int capacity, double delta) {
		double radius = radius(capacity);
		return project(delta, radius, curvature(radius));
	}

	private static double project(double delta, double radius, double curvature) {
		// Normalize the integral of the scale curve so the edge lands at the
		// radius. Continue at its final pitch without a change in velocity.
		double edgeLoss = curvature * radius * radius;
		double meanScale = 1.0 - edgeLoss / 3.0;
		double distance = Math.abs(delta);
		if (distance >= radius) return Math.copySign(radius + (distance - radius) * (1.0 - edgeLoss) / meanScale, delta);
		return delta * (1.0 - curvature * delta * delta / 3.0) / meanScale;
	}

	double opacity(int index) {
		double scale = scale(index);
		double fade = 1.0 - (Math.abs(index - center) - radius) / FADE_DISTANCE;
		double exposed = 0.5 + (capacity / 2.0 - Math.abs(offset(index))) / scale;
		return (0.54 + 0.46 * scale) * Math.clamp(Math.min(fade, exposed), 0.0, 1.0);
	}
}
