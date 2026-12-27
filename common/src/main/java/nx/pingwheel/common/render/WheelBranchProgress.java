package nx.pingwheel.common.render;

import java.util.LinkedHashMap;
import java.util.Objects;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import nx.pingwheel.common.client.spatial.SpatialController;

/** One live dwell window and bounded, paint-only returns for the active surface. */
@NotNullByDefault
final class WheelBranchProgress {

	static final double REST = 0.4;
	private static final long RETURN_MILLIS = 80L;
	private final int capacity;
	private final LinkedHashMap<String, Retreat> retreats = new LinkedHashMap<>();
	private @Nullable String menuId;
	private @Nullable String menuEntry;
	private @Nullable String listOwner;
	private int depth;
	private long trailEpoch;
	private SpatialController.@Nullable DwellWindow window;
	private long nowMillis;
	private long paintFrame;
	private double liveCoverage;
	private double lastVisibleLive;
	private double pendingVisibleLive;

	WheelBranchProgress(int capacity) {
		this.capacity = capacity;
	}

	void begin(SpatialController.@Nullable Snapshot snapshot, @Nullable String listOwner, @Nullable String focusId,
		SpatialController.@Nullable DwellWindow next, boolean relayout, long nowNanos, boolean reduceMotion) {
		pendingVisibleLive = REST;
		paintFrame++;
		if (snapshot == null || !snapshot.active() || snapshot.menus().isEmpty()) {
			clear();
			return;
		}
		var menu = snapshot.menus().getLast();
		int nextDepth = snapshot.menus().size();
		long frameMillis = nowNanos / 1_000_000L;
		// A pop and re-entry can occur between paints with the same menu and
		// choice IDs. Navigation and explicit rebases advance the controller's epoch.
		if (nextDepth != depth || snapshot.trailEpoch() != trailEpoch
			|| !menu.menuId().equals(menuId) || !Objects.equals(menu.entryChoiceId(), menuEntry)
			|| !Objects.equals(listOwner, this.listOwner)) {
			clear();
			menuId = menu.menuId();
			menuEntry = menu.entryChoiceId();
			this.listOwner = listOwner;
			depth = nextDepth;
			trailEpoch = snapshot.trailEpoch();
			nowMillis = frameMillis;
		} else {
			nowMillis = Math.max(nowMillis, frameMillis);
		}
		if (reduceMotion) retreats.clear();
		if (relayout) {
			// A controller window may still be valid, but ink from the old geometry
			// cannot seed a retreat on the new one.
			retreats.clear();
			lastVisibleLive = REST;
		}
		if (next != null && !next.choiceId().equals(focusId)) next = null;
		if (!Objects.equals(window, next)) {
			if (!reduceMotion && window != null && lastVisibleLive > REST) {
				// Only new dwell ink can restart a return; reselecting briefly while
				// the old return still wins must not extend that old animation.
				String id = window.choiceId();
				retreats.remove(id);
				if (retreats.size() == capacity) retreats.pollFirstEntry();
				retreats.put(id, new Retreat(nowMillis, lastVisibleLive));
			}
			window = next;
			lastVisibleLive = REST;
		}
		if (window != null) {
			double t = window.linearProgress(nowMillis);
			liveCoverage = REST + (1.0 - REST) * (5.0 * t / (1.0 + 4.0 * t));
		} else {
			liveCoverage = REST;
		}
	}

	double coverage(String choiceId) {
		@Nullable Retreat retreat = retreats.get(choiceId);
		if (retreat != null) retreat.presentFrame = paintFrame;
		return Math.max(live(choiceId), retreat == null ? REST : retreat.coverage(nowMillis));
	}

	void painted(String choiceId, double coverage) {
		if (window != null && window.choiceId().equals(choiceId) && coverage == liveCoverage) {
			pendingVisibleLive = coverage;
		}
	}

	/** Publish the candidate only after the painter finishes the whole frame. */
	void end() {
		if (pendingVisibleLive > REST) lastVisibleLive = pendingVisibleLive;
		retreats.values().removeIf(retreat -> retreat.presentFrame != paintFrame || retreat.coverage(nowMillis) <= REST);
	}

	void clear() {
		retreats.clear();
		menuId = null;
		menuEntry = null;
		listOwner = null;
		depth = 0;
		trailEpoch = 0;
		window = null;
		liveCoverage = lastVisibleLive = pendingVisibleLive = REST;
	}

	private double live(String choiceId) {
		return window != null && window.choiceId().equals(choiceId) ? liveCoverage : REST;
	}

	@NotNullByDefault
	private static final class Retreat {
		private final long began;
		private final double from;
		private long presentFrame;

		Retreat(long began, double from) {
			this.began = began;
			this.from = from;
		}

		double coverage(long now) {
			double remaining = 1.0 - Math.clamp(((double) now - began) / RETURN_MILLIS, 0.0, 1.0);
			return REST + (from - REST) * remaining * remaining;
		}
	}
}
