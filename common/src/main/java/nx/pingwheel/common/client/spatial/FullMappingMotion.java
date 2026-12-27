package nx.pingwheel.common.client.spatial;

import nx.pingwheel.common.render.SpatialInventoryLayout;
import org.jetbrains.annotations.NotNullByDefault;

/** Visual center in rows. Keep only relative travel so a Preview insertion moves the whole path with its key. */
@NotNullByDefault
final class FullMappingMotion {
	private static final int IDLE_MILLIS = 200;
	private static final int FOLLOW_MILLIS = 104;
	private static final int HALF_WAVE_MILLIS = 108;
	private static final double REBOUND_MIN_HEIGHTS = 0.25;

	private boolean moved;
	private long inputAt;
	private long followAt;
	private double offset;
	private double amplitude;

	void reset() {
		moved = false;
	}

	void move(double before, double after, long nowMillis, boolean wheel, boolean reducedMotion, int capacity) {
		// A wheel step glides from the current center. Mouse deltas apply immediately, carrying
		// only the offset left by a previous glide or snap, without restarting its decay.
		if (wheel || !moved || elapsed(nowMillis, inputAt) >= IDLE_MILLIS) {
			double shown = center(before, nowMillis, reducedMotion, capacity);
			offset = reducedMotion ? 0 : Math.clamp(shown - (wheel ? after : before), -1.15, 1.15);
			followAt = nowMillis;
		}
		amplitude = Double.NaN;
		inputAt = nowMillis;
		moved = true;
	}

	double center(double position, long nowMillis, boolean reducedMotion, int capacity) {
		double target = Math.round(position);
		if (!moved) return target;
		long age = elapsed(nowMillis, inputAt);
		if (age < IDLE_MILLIS) {
			long follow = elapsed(nowMillis, followAt);
			if (reducedMotion || follow >= FOLLOW_MILLIS) return position;
			double remaining = 1 - (double) follow / FOLLOW_MILLIS;
			return position + offset * remaining * remaining * remaining;
		}
		long phase = age - IDLE_MILLIS;
		double distance = target - position;
		if (reducedMotion || distance == 0 || phase >= FOLLOW_MILLIS + 2 * HALF_WAVE_MILLIS) return target;

		// The glide has finished before idle. Measure the selected row at that
		// position, not partway through the settle or after a later resize.
		if (Double.isNaN(amplitude)) {
			double projected = SpatialInventoryLayout.fullMappingOffset(capacity, distance);
			amplitude = Math.abs(projected) < REBOUND_MIN_HEIGHTS ? 0 : 0.136 * Math.clamp(3 * distance, -1, 1);
		}
		if (phase < FOLLOW_MILLIS) {
			// Match the damped sine's velocity, or finish at rest for a short settle.
			double t = (double) phase / FOLLOW_MILLIS;
			double slope = amplitude * Math.PI * FOLLOW_MILLIS / HALF_WAVE_MILLIS;
			return position + t * t * (distance * (3 - 2 * t) - slope * (1 - t));
		}
		if (amplitude == 0) return target;
		phase -= FOLLOW_MILLIS;
		return target + amplitude * Math.sin(Math.PI * phase / HALF_WAVE_MILLIS) * Math.exp(-phase / 90.0);
	}

	private static long elapsed(long now, long start) {
		if (now <= start) return 0;
		long age = now - start;
		return age < 0 ? Long.MAX_VALUE : age;
	}
}
