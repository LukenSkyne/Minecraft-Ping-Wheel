package nx.pingwheel.common.client.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Pure radial spatial-menu session controller.
 *
 * <p>The controller owns a stack of {@link MenuState}s over an immutable
 * {@link SpatialMenu} tree. A session starts at the root centre and is advanced
 * with explicit monotonic timestamps and either physical mouse deltas or an
 * absolute GUI position. Both use one logical pointer, so tests can drive
 * exact trajectories without a game client. Bearings are degrees, {@code 0} is
 * up and positive is clockwise. Selection uses half-open sectors, the centre
 * deadzone means abandon, and release is the only operation that commits an
 * action.
 *
 * <p>A focused branch admits a stationary dwell or, with gesture awareness,
 * a qualified direction turn.
 * User returns align the retained pattern with the pointer and always arm
 * {@code freshStrokeRequired}; programmatic returns preserve the old placement.
 * Back dwell and gestures share one {@link BackHoverController} across menus
 * and external surfaces, so alignment cannot release a held Back block.
 *
 * <p>Nothing here touches Minecraft, a renderer, configuration, or an input
 * callback; {@link Snapshot} is the read model a rectangular renderer consumes.
 */
public final class SpatialController {

	/** Prototype runtime policy constants, not player-facing settings. */
	private static final double DWELL_MIN_TRAVEL = 8.0;
	private static final int TRAIL_LIMIT = 65;
	static final long ENTRY_MIN_ELAPSED_MILLIS = 35L;
	private static final double ENTRY_MIN_TURN_SEGMENT = 8.0;
	private static final double TURN_MIN_DEGREES = 40.0;
	private static final double RETRACE_MIN_DISTANCE = 68.0;
	private static final double RETRACE_RATIO = 0.56;
	private static final double RETRACE_LATERAL_LIMIT = 16.0;
	private static final long BACK_PROTECTION_MILLIS = 500L;
	private static final double DIRECT_BACK_SPAN_DEGREES = 30.0;
	private static final long BACK_FREEZE_MILLIS = 5000L;

	/** A point in controller space (GUI pixels for the renderer). */
	public record Point(double x, double y) {}

	/** Bounded cumulative placement notification; a zero-distance user return still advances the sequence. */
	public record UserReturnPlacement(long sequence, Point totalTranslation) {}

	/** Immutable projection shared by interaction and paint; bounds include the last GUI pixel. */
	public record Viewport(int width, int height, double viewX, double viewY) {
		public Viewport {
			if (width <= 0 || height <= 0 || !Double.isFinite(viewX) || !Double.isFinite(viewY))
				throw new IllegalArgumentException("viewport must be positive and translation finite");
		}

		public double centerX() { return width / 2.0; }
		public double centerY() { return height / 2.0; }
		public Point confine(Point point) {
			return new Point(clamp(point.x(), -centerX() - viewX, width - 1.0 - centerX() - viewX),
				clamp(point.y(), -centerY() - viewY, height - 1.0 - centerY() - viewY));
		}
		private Point move(Point point, double dx, double dy) {
			return new Point(addConfined(point.x(), dx, -centerX() - viewX, width - 1.0 - centerX() - viewX),
				addConfined(point.y(), dy, -centerY() - viewY, height - 1.0 - centerY() - viewY));
		}
		private static double clamp(double value, double min, double max) {
			return Math.max(min, Math.min(max, value));
		}
		private static double addConfined(double value, double delta, double min, double max) {
			// Compare the remaining distance before adding: finite raw input cannot overflow.
			if (delta >= max - value) return max;
			if (delta <= min - value) return min;
			return value + delta;
		}
	}

	/** Frozen session parameters supplied by the configuration owner. */
	public record Tuning(double deadzone, double stroke, long dwellMillis, boolean backGestureAwarenessDisabled,
		long backDwellMillis, int trailLength, boolean gestureAwarenessEnabled, boolean hoverAllowed) {

		public Tuning(double deadzone, double stroke, long dwellMillis, boolean backGestureAwarenessDisabled,
			long backDwellMillis) {
			this(deadzone, stroke, dwellMillis, backGestureAwarenessDisabled, backDwellMillis, TRAIL_LIMIT);
		}

		public Tuning(double deadzone, double stroke, long dwellMillis, boolean backGestureAwarenessDisabled, long backDwellMillis,
			int trailLength) {
			this(deadzone, stroke, dwellMillis, backGestureAwarenessDisabled, backDwellMillis, trailLength, false);
		}

		public Tuning(double deadzone, double stroke, long dwellMillis, boolean backGestureAwarenessDisabled, long backDwellMillis,
			boolean gestureAwarenessEnabled) {
			this(deadzone, stroke, dwellMillis, backGestureAwarenessDisabled, backDwellMillis, TRAIL_LIMIT, gestureAwarenessEnabled);
		}

		/** Compatibility preserving the former canonical form; hover remains enabled. */
		public Tuning(double deadzone, double stroke, long dwellMillis, boolean backGestureAwarenessDisabled,
			long backDwellMillis, int trailLength, boolean gestureAwarenessEnabled) {
			this(deadzone, stroke, dwellMillis, backGestureAwarenessDisabled, backDwellMillis, trailLength,
				gestureAwarenessEnabled, true);
		}

		public Tuning {
			if (trailLength <= 0 || trailLength > 512) throw new IllegalArgumentException("invalid trail bound");
			if (deadzone < 0.0) {
				throw new IllegalArgumentException("deadzone must be non-negative");
			}

			if (stroke <= 0.0) {
				throw new IllegalArgumentException("stroke must be positive");
			}

			if (dwellMillis < 0L) {
				throw new IllegalArgumentException("dwellMillis must be non-negative");
			}

			if (backDwellMillis < 0L) {
				throw new IllegalArgumentException("backDwellMillis must be non-negative");
			}
		}

		public boolean backGesturesEnabled() {
			return gestureAwarenessEnabled && !backGestureAwarenessDisabled;
		}
	}

	/**
	 * Outcome of an explicit primary-button press on a radial menu. The controller
	 * performs navigation itself; confirmation and abandonment are signals for the
	 * outer session to terminate once through its ordinary release path.
	 */
	public enum PrimaryPress { IGNORED, NAVIGATED, CONFIRM, ABANDON }

	/** The result of ending a session through {@link #release(long)}. */
	public sealed interface Release permits Release.Committed, Release.NoAction, Release.Abandoned, Release.Idle {

		/** A committing entry was focused; exactly one action is handed out. */
		record Committed(String choiceId, String action) implements Release {}

		/** The focused entry must not commit. */
		record NoAction(@Nullable String choiceId, Reason reason) implements Release {

			/** Why a focused (or out-of-deadzone) release committed nothing. */
			public enum Reason {
				OUTSIDE,
				RESERVED,
				DISABLED,
				NAVIGATION,
				BRANCH_WITHOUT_ACTION
			}
		}

		/** Release inside the root deadzone: the centre abandons the session. */
		record Abandoned() implements Release {}

		/** No active session (idle, already released, or cancelled). */
		record Idle() implements Release {}
	}

	/**
	 * One entry as resolved for rendering or hit-testing. {@code outlineColor} is
	 * the nullable detached 24-bit Ping Type or local-action colour, never decoded from
	 * the opaque action.
	 */
	public record ChoiceView(
		String id,
		String label,
		@Nullable String action,
		boolean back,
		boolean disabled,
		boolean reserved,
		boolean branch,
		boolean selected,
		double startDegrees,
		double spanDegrees,
		@Nullable Integer outlineColor
	) {
		/**
		 * Whether a qualified dwell or turn may open this entry's submenu. A
		 * default release action never withholds entry; Back, leaves, disabled
		 * and reserved entries do.
		 */
		public boolean canEnter() {
			return branch && !back && !disabled && !reserved;
		}
	}

	/**
	 * One menu of the current ancestor path. {@code entryChoiceId} is the
	 * parent menu's choice that opened this menu, or {@code null} for the root
	 * and for a caller-pushed external menu; it is read-only ancestry metadata
	 * for presentation, never selection or release state.
	 */
	public record MenuView(
		String menuId,
		Point origin,
		Point parentOrigin,
		@Nullable String focusId,
		@Unmodifiable List<ChoiceView> choices,
		@Nullable String entryChoiceId
	) {
		/** Compatibility form predating the ancestry edge; a caller-built view has no radial entry. */
		public MenuView(String menuId, Point origin, Point parentOrigin, @Nullable String focusId,
			@Unmodifiable List<ChoiceView> choices) {
			this(menuId, origin, parentOrigin, focusId, choices, null);
		}
	}

	/**
	 * The active choice's read-only dwell interval, shared by radial branch
	 * entry and Back presentation. Sampling it never advances navigation.
	 */
	public record DwellWindow(String choiceId, long startMillis, long durationMillis) {
		public DwellWindow {
			Objects.requireNonNull(choiceId, "choiceId");
			if (durationMillis < 0L) throw new IllegalArgumentException("durationMillis must be non-negative");
		}

		/** Linear progress in {@code [0, 1]}; a zero duration reports completion from its start. */
		public double linearProgress(long nowMillis) {
			if (nowMillis < startMillis) return 0.0;
			return durationMillis == 0L ? 1.0 : Math.min(1.0, (double) elapsedSince(startMillis, nowMillis) / durationMillis);
		}

		boolean completeAt(long nowMillis) {
			return nowMillis >= startMillis && elapsedSince(startMillis, nowMillis) >= durationMillis;
		}
	}

	/** One continuous freeze; progress reaching one does not itself thaw Back. */
	public record BackFreeze(String menuId, String choiceId, long startMillis) {
		public double linearProgress(long nowMillis) {
			return Math.min(1.0, (double) elapsedSince(startMillis, nowMillis) / BACK_FREEZE_MILLIS);
		}
	}

	/** A physical departure or timeout, retaining the exact instance visible before it thawed. */
	public record BackThaw(BackFreeze freeze, long atMillis) {}

	private static long elapsedSince(long startMillis, long nowMillis) {
		if (nowMillis < startMillis) return 0L;
		long elapsed = nowMillis - startMillis;
		return elapsed >= 0L ? elapsed : Long.MAX_VALUE;
	}

	/**
	 * Immutable read model for the renderer. {@code deadzone} is the frozen
	 * session's centre radius in GUI pixels, exposed so the renderer can draw
	 * the matching deadzone circle and its shared sector boundaries; {@code 0}
	 * means the caller supplied no radius and no centre guides are drawn.
	 * {@code entryStroke} is the frozen stroke in GUI pixels, exposed as the
	 * minimum resting submenu radius and as the concentric centre-guide circle at
	 * that distance; {@code 0} means no stroke was supplied and no such circle is
	 * drawn.
	 * {@code radialStrokeReached} reports whether the logical pointer is at
	 * least the frozen stroke distance from the active radial menu's origin;
	 * it is false on external surfaces and says nothing about gesture admission.
	 * {@code dwellWindow} is the active choice's admitted dwell interval for
	 * presentation, or {@code null} when no active choice is waiting on dwell.
	 * {@code backThaw} retains the latest actual thaw across frames; losing a
	 * {@code backFreeze} to navigation or cancellation is not a thaw.
	 * {@code hoverAllowed} reports whether the frozen session admits dwell
	 * windows and automatic branch or Back navigation.
	 */
	public record Snapshot(
		boolean active,
		@Nullable Point pointer,
		@Unmodifiable List<Point> trail,
		@Nullable String focusId,
		@Unmodifiable List<MenuView> menus,
		double deadzone,
		double entryStroke,
		boolean radialStrokeReached,
		long trailSequence,
		long trailEpoch,
		long trailAlignment,
		long trailAlignmentSequence,
		@Nullable DwellWindow dwellWindow,
		@Nullable BackFreeze backFreeze,
		@Nullable BackThaw backThaw,
		boolean hoverAllowed
	) {
		/** Compatibility preserving the former canonical form; hover remains enabled. */
		public Snapshot(boolean active, @Nullable Point pointer, @Unmodifiable List<Point> trail, @Nullable String focusId,
			@Unmodifiable List<MenuView> menus, double deadzone, double entryStroke,
			boolean radialStrokeReached, long trailSequence, long trailEpoch, long trailAlignment,
			long trailAlignmentSequence, @Nullable DwellWindow dwellWindow,
			@Nullable BackFreeze backFreeze, @Nullable BackThaw backThaw) {
			this(active, pointer, trail, focusId, menus, deadzone, entryStroke, radialStrokeReached,
				trailSequence, trailEpoch, trailAlignment, trailAlignmentSequence, dwellWindow, backFreeze, backThaw, true);
		}

		/** Compatibility form for projections without Back protection. */
		public Snapshot(boolean active, @Nullable Point pointer, @Unmodifiable List<Point> trail, @Nullable String focusId,
			@Unmodifiable List<MenuView> menus, double deadzone, double entryStroke,
			boolean radialStrokeReached, long trailSequence, long trailEpoch, long trailAlignment,
			long trailAlignmentSequence, @Nullable DwellWindow dwellWindow) {
			this(active, pointer, trail, focusId, menus, deadzone, entryStroke, radialStrokeReached,
				trailSequence, trailEpoch, trailAlignment, trailAlignmentSequence, dwellWindow, null, null);
		}

		/** Compatibility form for projections without a dwell window. */
		public Snapshot(boolean active, @Nullable Point pointer, @Unmodifiable List<Point> trail, @Nullable String focusId,
			@Unmodifiable List<MenuView> menus, double deadzone, double entryStroke,
			boolean radialStrokeReached, long trailSequence, long trailEpoch, long trailAlignment,
			long trailAlignmentSequence) {
			this(active, pointer, trail, focusId, menus, deadzone, entryStroke, radialStrokeReached,
				trailSequence, trailEpoch, trailAlignment, trailAlignmentSequence, null);
		}

		/** Compatibility form for projections that do not supply a stroke distance. */
		public Snapshot(boolean active, @Nullable Point pointer, @Unmodifiable List<Point> trail, @Nullable String focusId,
			@Unmodifiable List<MenuView> menus, double deadzone, boolean radialStrokeReached,
			long trailSequence, long trailEpoch, long trailAlignment, long trailAlignmentSequence) {
			this(active, pointer, trail, focusId, menus, deadzone, 0.0, radialStrokeReached,
				trailSequence, trailEpoch, trailAlignment, trailAlignmentSequence, null);
		}

		/** Caller-built projections without native sample identity may be sampled once per frame. */
		public Snapshot(boolean active, @Nullable Point pointer, @Unmodifiable List<Point> trail, @Nullable String focusId,
			@Unmodifiable List<MenuView> menus, double deadzone, boolean radialStrokeReached) {
			this(active, pointer, trail, focusId, menus, deadzone, radialStrokeReached, -1L, 0L, 0L, 0L);
		}
	}

	private SpatialMenu root;
	private final Tuning tuning;
	private final @Nullable String externalSurfaceId;
	private final boolean systemCursor;
	private boolean pointerPaused;
	private boolean waitForCursorMovement;
	private long pageGeneration;
	private final BackHoverController backHover = new BackHoverController();
	/** Present only until this turn-opened visit's first effective Back touch. */
	private @Nullable Long backProtectionTurn;
	private @Nullable BackFreeze backFreeze;
	private @Nullable BackThaw backThaw;

	private boolean active;
	private Point pointer = new Point(0.0, 0.0);
	/** Baseline of the active geometry's physical retrace, not the origin of its corridor. */
	private Point retraceStart = pointer;
	private final List<Point> trail = new ArrayList<>();
	private final List<MenuState> stack = new ArrayList<>();
	private @Nullable Viewport viewport;
	@NotNullByDefault
	private record PendingReturn(@NotNull Point target, boolean idleUntilInput) {}
	private @Nullable PendingReturn pendingReturn;
	private long trailSequence;
	private long trailEpoch;
	private long trailAlignment;
	private long trailAlignmentSequence;
	private UserReturnPlacement userReturnPlacement = new UserReturnPlacement(0L, new Point(0.0, 0.0));

	public SpatialController(SpatialMenu root, Tuning tuning) {
		this(root, tuning, null);
	}

	/** The caller may designate a branch whose child is a placeholder for an external surface. */
	SpatialController(@NotNull SpatialMenu root, @NotNull Tuning tuning, @Nullable String externalSurfaceId) {
		this(root, tuning, externalSurfaceId, false);
	}

	SpatialController(@NotNull SpatialMenu root, @NotNull Tuning tuning, @Nullable String externalSurfaceId, boolean systemCursor) {
		this.root = Objects.requireNonNull(root, "root");
		this.tuning = Objects.requireNonNull(tuning, "tuning");
		this.externalSurfaceId = externalSurfaceId;
		this.systemCursor = systemCursor;

		for (SpatialMenu.Choice choice : root.choices()) {
			if (!choice.hasSector()) {
				throw new IllegalArgumentException("root entry needs caller-fixed bearing and span: " + choice.id());
			}
		}
	}

	/** Starts a fresh session at the root centre with the frozen tuning. */
	public void start(long nowMillis) {
		active = true;
		pointerPaused = systemCursor;
		waitForCursorMovement = false;
		pointer = confined(new Point(0.0, 0.0));
		retraceStart = pointer;
		pendingReturn = null;
		userReturnPlacement = new UserReturnPlacement(0L, new Point(0.0, 0.0));
		freshTrail();
		stack.clear();

		Point origin = new Point(0.0, 0.0);
		MenuState rootState = new MenuState(root, origin, origin);
		rootState.enteredAt = nowMillis;
		rootState.lastMovement = nowMillis;
		stack.add(rootState);

		backHover.start(tuning.backDwellMillis());
		beginPage();
		backThaw = null;

		setFocus(nowMillis);
	}

	public boolean isActive() {
		return active;
	}

	/** Even returning to the same menu starts a different visit. In-place content replacements do not. */
	private void beginPage() {
		pageGeneration++;
		resetBackVisit();
	}

	long pageGeneration() { return pageGeneration; }

	/** An absolute screen point follows neither the overlay's pan nor the virtual input path. */
	@NotNull Point projectSystemCursor(@NotNull Viewport projection, @NotNull Point gui, boolean moved, long nowMillis) {
		viewport = projection;
		pointer = new Point(gui.x() - projection.centerX() - projection.viewX(),
			gui.y() - projection.centerY() - projection.viewY());
		pointerPaused = false;
		if (moved) waitForCursorMovement = false;
		setFocus(nowMillis);
		return pointer;
	}

	void pauseSystemCursor() {
		pointerPaused = true;
		activeMenu().focus = null;
		alignExternalBack(false, false);
	}

	/** Free's automatic return guard without a virtual landing or a cursor warp. */
	void waitForSystemCursorMovement() {
		waitForCursorMovement = true;
		activeMenu().focus = null;
	}

	/** Placement changes since this hold began, independent of stack-depth and pointer-sample changes. */
	public UserReturnPlacement userReturnPlacement() {
		return userReturnPlacement;
	}

	/** Reprojects without input travel, trail, navigation or timer advancement. */
	public boolean constrainPointer(@NotNull Viewport viewport, long nowMillis) {
		return constrainPointer(viewport, nowMillis, false);
	}

	/** Free-list Back is qualified by earned side progress, not by the corrected pointer coordinates. */
	boolean constrainPointer(@NotNull Viewport viewport, long nowMillis, boolean retainListDwell) {
		this.viewport = Objects.requireNonNull(viewport);
		if (pendingReturn != null && confined(pendingReturn.target()).equals(pendingReturn.target())) {
			@NotNull Point target = pendingReturn.target();
			if (!pendingReturn.idleUntilInput()) pendingReturn = null;
			else if (target.equals(pointer)) return false;
			applyReturn(target, nowMillis);
			return true;
		}
		Point next = confined(pointer);
		if (next.equals(pointer)) return false;
		pointer = next;
		retraceStart = pointer;
		trailAlignment++;
		trailAlignmentSequence = trailSequence;
		if (active) {
			MenuState menu = activeMenu();
			menu.candidate = null;
			menu.candidateId = null;
			menu.traveled = 0.0;
			menu.enteredAt = nowMillis;
			menu.lastMovement = nowMillis;
			if (!menu.surface || !retainListDwell) backHover.resetDwell();
			setFocus(nowMillis);
		}
		return true;
	}

	private Point confined(Point point) { return viewport == null ? point : viewport.confine(point); }

	/** The only input accumulation path, shared by radial and external surfaces. */
	private Point movePointer(double deltaX, double deltaY) {
		Point previous = pointer;
		pointer = viewport == null ? new Point(pointer.x() + deltaX, pointer.y() + deltaY)
			: viewport.move(pointer, deltaX, deltaY);
		return new Point(pointer.x() - previous.x(), pointer.y() - previous.y());
	}

	/** Adds a physical delta to the virtual pointer and refreshes the focus. */
	public void movePhysical(double deltaX, double deltaY, long nowMillis) {
		if (!active || !Double.isFinite(deltaX) || !Double.isFinite(deltaY) || (deltaX == 0.0 && deltaY == 0.0)) {
			return;
		}

		MenuState menu = activeMenu();
		Point previous = pointer;
		Point effective = movePointer(deltaX, deltaY);
		if (effective.x() == 0.0 && effective.y() == 0.0) return;
		pendingReturn = null; // a fresh effective physical stroke abandons a pending return
		menu.traveled += Math.hypot(effective.x(), effective.y());
		appendTrail();

		menu.lastMovement = nowMillis;

		// Protection sees the real landing before retrace. Do not install that
		// focus yet: a forward turn still belongs to the previous choice/corner.
		@Nullable Resolved next = focusAt(menu);
		boolean wasFrozen = backFreeze != null;
		if (wasFrozen) thawBackIfNeeded(menu, nowMillis, next == null || !next.canReturn());
		@Nullable BackFreeze landingFreeze = firstBackTouch(menu, next, nowMillis);
		// Even the departure or timeout sample cannot spend a frozen gesture.
		boolean backGestures = !wasFrozen && landingFreeze == null && tuning.backGesturesEnabled();

		// Retrace can return before a turn and uses the actual Back anchor,
		// including the selected row of an item or fluid menu.
		boolean retraceHit = !menu.surface && backGestures && stack.size() > 1
			&& retraces(menu.origin, menu.parentOrigin, previous, pointer, retraceStart);
		if (retraceHit && updateBack(nowMillis, true, true)) return;

		@Nullable Resolved before = menu.focus;
		double radiusBefore = distance(menu.origin, previous);
		boolean backTurn = false;

		if (before != null && !before.disabled() && !before.reserved()
			&& (before.back() ? backGestures : tuning.gestureAwarenessEnabled() && before.branch())
			&& radiusBefore >= tuning.stroke()
			&& (!menu.freshStrokeRequired || menu.traveled >= tuning.stroke())
			&& nowMillis - menu.enteredAt >= ENTRY_MIN_ELAPSED_MILLIS) {
			if (menu.candidate == null || !before.id().equals(menu.candidateId)) {
				menu.candidate = previous;
				menu.candidateId = before.id();
			}

			Point corner = menu.candidate;

			if (hasTurnSegment(corner, pointer)) {
				if (turns(menu.origin, corner, pointer) && distance(menu.origin, corner) >= tuning.stroke()) {
					if (!before.back()) {
						enterByTurn(before, corner, nowMillis, !retraceHit);
						return;
					}

					backTurn = true;
				}

				// Progress the possible corner along a straight stroke without
				// rebasing the menu origin on a purely radial crossing.
				menu.candidate = previous;
				menu.candidateId = before.id();
			}
		} else {
			menu.candidate = null;
			menu.candidateId = null;
		}

		applyFocus(menu, next, nowMillis);
		applyBackFreeze(landingFreeze);
		if (!retraceHit) updateBack(nowMillis, true, backTurn);
	}

	/**
	 * Advances stationary timers. Back dwell completion pops one level; otherwise a
	 * stationary focused branch is entered after the dwell threshold.
	 */
	public void tick(long nowMillis) {
		if (!active) {
			return;
		}

		thawBackIfNeeded(activeMenu(), nowMillis, false);
		if (updateBack(nowMillis, false, false)) {
			return;
		}

		maybeDwell(nowMillis);
	}

	/**
	 * Ends the session with the outcome of the currently focused entry. The
	 * session can only be released once; a later call is {@link Release.Idle}.
	 */
	public @NotNull Release release(long nowMillis) {
		@NotNull Release result = previewRelease();
		if (active) endSession();
		return result;
	}

	/** Resolve the pointer against the current geometry without ending the session or advancing navigation. */
	@NotNull Release previewRelease() {
		if (!active) {
			return new Release.Idle();
		}

		@NotNull MenuState menu = activeMenu();
		@Nullable Resolved choice = focusAt(menu);
		@NotNull Release result;

		if (choice == null) {
			result = distance(menu.origin, pointer) <= tuning.deadzone()
				? new Release.Abandoned()
				: new Release.NoAction(null, Release.NoAction.Reason.OUTSIDE);
		} else if (choice.reserved()) {
			result = new Release.NoAction(choice.id(), Release.NoAction.Reason.RESERVED);
		} else if (choice.disabled()) {
			result = new Release.NoAction(choice.id(), Release.NoAction.Reason.DISABLED);
		} else if (choice.back()) {
			result = new Release.NoAction(choice.id(), Release.NoAction.Reason.NAVIGATION);
		} else if (choice.action() == null) {
			result = new Release.NoAction(choice.id(), Release.NoAction.Reason.BRANCH_WITHOUT_ACTION);
		} else {
			result = new Release.Committed(choice.id(), choice.action());
		}

		return result;
	}

	/**
	 * Explicit primary click on the active radial menu. {@code allowSelection}
	 * enables action confirmation and deadzone cancellation for left-click-only
	 * mode; false is the mixed mode that only navigates. Navigation happens here,
	 * while terminal signals leave the session active for the caller to finish.
	 * The existing focus is resolved without advancing a tick or timer.
	 */
	public @NotNull PrimaryPress pressPrimary(boolean allowSelection, long nowMillis) {
		if (!active || pointerPaused || waitForCursorMovement) return PrimaryPress.IGNORED;
		@NotNull MenuState menu = activeMenu();
		if (menu.surface) return PrimaryPress.IGNORED;

		double radius = distance(menu.origin, pointer);
		@Nullable Resolved choice = focusAt(menu);
		if (choice == null) {
			return allowSelection && radius <= tuning.deadzone() ? PrimaryPress.ABANDON : PrimaryPress.IGNORED;
		}
		if (choice.disabled() || choice.reserved()) return PrimaryPress.IGNORED;
		if (choice.back()) {
			return stack.size() > 1 && pop(nowMillis) ? PrimaryPress.NAVIGATED : PrimaryPress.IGNORED;
		}
		if (choice.canEnter()) {
			if (!allowSelection || choice.action() == null || radius >= tuning.stroke()) {
				enterAt(choice, pointer, nowMillis);
				return PrimaryPress.NAVIGATED;
			}
			return PrimaryPress.CONFIRM;
		}
		return allowSelection && choice.action() != null ? PrimaryPress.CONFIRM : PrimaryPress.IGNORED;
	}

	/** Cancels the session without an action; returns whether one was active. */
	public boolean cancel() {
		if (!active) {
			return false;
		}

		endSession();
		return true;
	}

	/**
	 * Pushes a caller-owned submenu (for example a future inventory item menu)
	 * at an externally computed origin and rebases the virtual pointer there.
	 */
	public void enterExternal(SpatialMenu menu, double originX, double originY, long nowMillis) {
		if (!active) {
			return;
		}
		enterExternal(menu, new Point(originX, originY), activeMenu().origin, nowMillis);
	}

	/** Row-anchored children return toward the selected row, not the list centre. */
	public void enterExternal(@NotNull SpatialMenu menu, @NotNull Point origin, @NotNull Point parentOrigin, long nowMillis) {
		enterExternal(menu, origin, parentOrigin, origin, viewport, nowMillis);
	}

	/** Seed the new surface once at its landing. A carried turn is not a second radial input sample. */
	void enterExternal(@NotNull SpatialMenu menu, @NotNull Point origin, @NotNull Point parentOrigin,
		@NotNull Point landing, @Nullable Viewport projection, long nowMillis) {
		if (!active) {
			return;
		}

		@NotNull MenuState state = new MenuState(menu, origin, parentOrigin);
		state.external = true;
		state.enteredAt = nowMillis;
		state.lastMovement = nowMillis;
		stack.add(state);
		beginPage();
		viewport = projection;
		if (systemCursor) setFocus(nowMillis);
		else rebaseInternal(landing, nowMillis);
	}

	/**
	 * Relayouts only the active caller-pushed menu, without pointer input,
	 * navigation or timer advancement. An effective placement change restarts
	 * the pending dwell at the new geometry even when the focused choice is
	 * unchanged; repeating an unchanged relayout cannot postpone that dwell.
	 * Accumulated travel, the fresh-stroke fence and the held Back block stay
	 * untouched.
	 */
	public void repositionExternal(Point origin, Point parentOrigin, long nowMillis) {
		if (!active || !activeMenu().external) return;
		Objects.requireNonNull(origin, "origin");
		Objects.requireNonNull(parentOrigin, "parentOrigin");
		MenuState menu = activeMenu();
		boolean placementChanged = !origin.equals(menu.origin) || !parentOrigin.equals(menu.parentOrigin);
		menu.origin = origin;
		menu.parentOrigin = parentOrigin;
		menu.candidate = null;
		menu.candidateId = null;
		if (placementChanged) {
			retraceStart = pointer;
			// setFocus alone only restarts the clock when the choice identity
			// changes, so the same focused choice could otherwise pop on the
			// stale deadline after its geometry moved.
			menu.enteredAt = nowMillis;
			menu.lastMovement = nowMillis;
			backHover.resetDwell();
		}
		setFocus(nowMillis);
	}

	/** Moves the virtual pointer without physical travel (external rebase). */
	public void rebase(double x, double y, long nowMillis) {
		if (!active) {
			return;
		}

		rebaseInternal(new Point(x, y), nowMillis);
	}

	/**
	 * Requests an exact return placement at {@code desired}, which the caller
	 * computes on the active menu's inclusive deadzone circumference. The point
	 * is corrected inward by at most a few representable steps when floating
	 * error would place it outside that inclusive deadzone, so focus stays
	 * empty. When the published projection can already show the exact point it
	 * is applied immediately; otherwise it is retained as one bounded pending
	 * target and resolved by later projection updates. Applying or resolving
	 * the placement rebases the trail and focus without physical travel, timer
	 * progress or a fresh stroke, and a fresh effective physical movement
	 * cancels a pending target instead of chasing it.
	 */
	public void placeReturn(@NotNull Point desired, long nowMillis) {
		placeReturn(desired, nowMillis, false);
	}

	/** A Free return can land before a resize clips it again. Keep its idle target until effective input. */
	void placeReturn(@NotNull Point desired, long nowMillis, boolean idleUntilInput) {
		if (!active) {
			return;
		}
		@NotNull Point point = inclusiveDeadzonePoint(activeMenu().origin, desired);
		boolean reachable = viewport == null || confined(point).equals(point);
		pendingReturn = idleUntilInput || !reachable ? new PendingReturn(point, idleUntilInput) : null;
		if (reachable) applyReturn(point, nowMillis);
		else if (idleUntilInput) setFocus(nowMillis);
	}

	/** Keeps this controller as the sole pointer and Back owner for a list surface. */
	public void useExternalSurface() {
		if (!active) return;
		MenuState state = activeMenu();
		if (state.surface) return;
		state.surface = true;
		state.focus = null;
		state.candidate = null;
		state.candidateId = null;
		// A turn may have opened the list's radial placeholder. The surface
		// inherits neither its protection nor a synthetic departure from Back.
		resetBackVisit();
	}

	/** GUI deltas on an external surface do not run radial dwell, turn or retrace. */
	public Point moveExternalPointer(double deltaX, double deltaY, long nowMillis) {
		return moveExternalPointer(deltaX, deltaY, nowMillis, true);
	}

	/** Active lists move the shared pointer but retain no invisible physical trail samples. */
	public Point moveExternalPointerWithoutTrail(double deltaX, double deltaY, long nowMillis) {
		return moveExternalPointer(deltaX, deltaY, nowMillis, false);
	}

	/** Physical list input at a resolved height. A delta round trip can lose the endpoint across zero. */
	@NotNull Point moveExternalPointerToYWithoutTrail(double y, long nowMillis) {
		if (!active || !activeMenu().surface || !Double.isFinite(y)) return pointer;
		@NotNull Point next = confined(new Point(pointer.x(), y));
		if (next.y() != pointer.y()) {
			pointer = next;
			activeMenu().lastMovement = nowMillis;
		}
		return pointer;
	}

	private Point moveExternalPointer(double deltaX, double deltaY, long nowMillis, boolean recordTrail) {
		if (!active || !activeMenu().surface || !Double.isFinite(deltaX) || !Double.isFinite(deltaY)) return new Point(0.0, 0.0);
		Point effective = movePointer(deltaX, deltaY);
		if (effective.x() == 0.0 && effective.y() == 0.0) return effective;
		if (recordTrail) appendTrail();
		activeMenu().lastMovement = nowMillis;
		return effective;
	}

	/** Non-input list placement starts a new epoch without hover, travel or held-Back release. */
	public void alignExternalPointer(double x, double y, long nowMillis) {
		if (!active || !activeMenu().surface || !Double.isFinite(x) || !Double.isFinite(y)) return;
		rebaseInternal(new Point(x, y), nowMillis);
	}

	/** Alignment-only list focus refresh; ordinary ticks and movement advance Back dwell. */
	public void alignExternalBack(boolean focused, boolean strokeReached) {
		if (!active || !activeMenu().surface) return;
		MenuState menu = activeMenu();
		menu.externalBackFocus = focused;
		menu.externalBackStrokeReached = strokeReached;
		backHover.retainFocus(backChoiceId(menu), backDwellEligible(menu));
	}

	/** Shares radial Back arbitration; a legal gesture can use raw side travel but cannot release the lock. */
	public boolean updateExternalBack(boolean focused, boolean strokeReached, long nowMillis, boolean physicalMovement,
		boolean gestureHit) {
		if (!active || !activeMenu().surface) return false;
		alignExternalBack(focused, strokeReached);
		return updateBack(nowMillis, physicalMovement, gestureHit);
	}

	/** User navigation aligns the returned parent with the unchanged pointer and arms a fresh stroke. */
	public boolean back(long nowMillis) {
		return active && pop(nowMillis);
	}

	/** Data revocation and other programmatic navigation keep the old placement and focus semantics. */
	public boolean backProgrammatically(long nowMillis) {
		return active && pop(nowMillis, false);
	}

	/** Refreshes an active row's allowed annotations without moving its origin. */
	public void replaceExternalMenu(SpatialMenu replacement, long nowMillis) {
		if (!active || !activeMenu().external || !activeMenu().menu.id().equals(replacement.id())) return;
		activeMenu().menu = replacement;
		setFocus(nowMillis);
	}

	/**
	 * Replaces a caller-owned projection without restarting the session. Removed
	 * branches prune their descendants; row-anchored external children remain only
	 * while their owning branch remains. Geometry and the pointer are unchanged.
	 */
	public void replaceRoot(SpatialMenu replacement, long nowMillis) {
		Objects.requireNonNull(replacement, "replacement");
		if (!root.id().equals(replacement.id())) throw new IllegalArgumentException("root identity must remain frozen");
		for (SpatialMenu.Choice choice : replacement.choices()) {
			if (!choice.hasSector()) throw new IllegalArgumentException("root entry needs a sector");
		}
		root = replacement;
		if (!active) return;
		for (int index = 0; index < stack.size(); index++) {
			MenuState state = stack.get(index);
			@Nullable SpatialMenu next = findMenu(replacement, state.menu.id());
			if (next == null && !state.external) {
				stack.subList(index, stack.size()).clear();
				pendingReturn = null;
				retraceStart = pointer;
				freshTrail();
				beginPage();
				break;
			}
			if (next != null) state.menu = next;
		}
		// Reflow can move the same Back away from the pointer. Only removal
		// of the affordance itself discards its ice, without a physical thaw.
		if (backFreeze != null && !backFreeze.choiceId().equals(availableBackId(activeMenu()))) {
			resetBackVisit();
			retraceStart = pointer;
		}
		setFocus(nowMillis);
	}

	private static @Nullable SpatialMenu findMenu(SpatialMenu menu, String id) {
		if (menu.id().equals(id)) return menu;
		for (SpatialMenu.Choice choice : menu.choices()) {
			if (choice.children() == null || choice.disabled()) continue;
			@Nullable SpatialMenu found = findMenu(choice.children(), id);
			if (found != null) return found;
		}
		return null;
	}

	/** The renderer read model for the current frame. */
	public Snapshot snapshot() {
		if (!active) {
			return new Snapshot(false, pointer, List.of(), null, List.of(), tuning.deadzone(), tuning.stroke(), false,
				trailSequence, trailEpoch, trailAlignment, trailAlignmentSequence, null, null, null, tuning.hoverAllowed());
		}

		List<MenuView> menus = new ArrayList<>();
		MenuState currentMenu = activeMenu();
		double radius = distance(currentMenu.origin, pointer);

		for (MenuState state : stack) {
			@Nullable String focusId = state.surface && state.externalBackFocus ? defaultBackId(state)
				: state.focus == null ? null : state.focus.id();
			List<ChoiceView> choices = new ArrayList<>();

			for (Resolved choice : displayedChoices(state)) {
				ChoiceView view = new ChoiceView(
					choice.id(),
					choice.label(),
					choice.action(),
					choice.back(),
					choice.disabled(),
					choice.reserved(),
					choice.branch(),
					choice.id().equals(focusId),
					choice.startDegrees(),
					choice.spanDegrees(),
					choice.outlineColor());
				choices.add(view);
			}

			menus.add(new MenuView(state.menu.id(), state.origin, state.parentOrigin, focusId, List.copyOf(choices),
				state.entryChoiceId));
		}

		@Nullable String focusId = menus.get(menus.size() - 1).focusId();
		boolean radialStrokeReached = !pointerPaused && !waitForCursorMovement && !currentMenu.surface && radius >= tuning.stroke();
		return new Snapshot(true, pointer, List.copyOf(trail), focusId, List.copyOf(menus), tuning.deadzone(), tuning.stroke(),
			radialStrokeReached, trailSequence, trailEpoch, trailAlignment, trailAlignmentSequence,
			dwellWindow(currentMenu, radius), backFreeze, backThaw, tuning.hoverAllowed());
	}

	private void rebaseInternal(Point point, long nowMillis) {
		pointer = confined(point);
		retraceStart = pointer;
		pendingReturn = null;
		freshTrail();
		MenuState menu = activeMenu();
		menu.candidate = null;
		menu.candidateId = null;
		menu.lastMovement = nowMillis;
		setFocus(nowMillis);
		if (!menu.surface) backHover.observeFocus(backChoiceId(menu), backDwellEligible(menu), nowMillis);
	}

	/** Explicit discontinuity plus one seed; never inferred from coincident coordinates. */
	private void freshTrail() {
		if (systemCursor) return;
		trailEpoch++;
		trail.clear();
		appendTrail();
	}

	private void appendTrail() {
		trailSequence++;
		trail.add(pointer);
		if (trail.size() > tuning.trailLength()) trail.remove(0);
	}

	/**
	 * The requested circumference point, corrected inward only by the minimal
	 * representable steps needed to satisfy the inclusive deadzone under
	 * floating error. The caller's intended radius is otherwise preserved; a
	 * zero deadzone admits only the origin.
	 */
	private Point inclusiveDeadzonePoint(Point origin, Point desired) {
		double deadzone = tuning.deadzone();
		if (!(deadzone > 0.0)) {
			return new Point(origin.x(), origin.y());
		}
		double radius = deadzone;
		double dx = desired.x() - origin.x();
		double dy = desired.y() - origin.y();
		double distance = Math.hypot(dx, dy);
		for (int step = 0; step < 8 && distance > radius; step++) {
			radius = Math.nextDown(radius);
			double scale = radius / distance;
			dx *= scale;
			dy *= scale;
			distance = Math.hypot(dx, dy);
		}
		double x = origin.x() + dx;
		double y = origin.y() + dy;
		// focusAt and release test the reconstructed absolute point, so walk its
		// representable coordinates inward until that same predicate admits it.
		while (Math.hypot(x - origin.x(), y - origin.y()) > deadzone) {
			x = Math.nextAfter(x, origin.x());
			y = Math.nextAfter(y, origin.y());
		}
		return new Point(x, y);
	}

	/** Projection-only return placement: rebases trail and focus without travel or timers. */
	private void applyReturn(Point point, long nowMillis) {
		pointer = point;
		retraceStart = pointer;
		freshTrail();
		MenuState menu = activeMenu();
		menu.candidate = null;
		menu.candidateId = null;
		menu.traveled = 0.0;
		menu.enteredAt = nowMillis;
		menu.lastMovement = nowMillis;
		setFocus(nowMillis);
	}

	private void endSession() {
		active = false;
		stack.clear();
		trail.clear();
		pendingReturn = null;
		pointer = confined(new Point(0.0, 0.0));
		backHover.end();
		resetBackVisit();
		backThaw = null;
	}

	private MenuState activeMenu() {
		return stack.get(stack.size() - 1);
	}

	private void setFocus(long nowMillis) {
		MenuState menu = activeMenu();
		applyFocus(menu, focusAt(menu), nowMillis);
		backHover.retainFocus(backChoiceId(menu), backDwellEligible(menu));
	}

	private void applyFocus(MenuState menu, @Nullable Resolved next, long nowMillis) {
		@Nullable String currentId = menu.focus == null ? null : menu.focus.id();
		@Nullable String nextId = next == null ? null : next.id();

		if (!Objects.equals(currentId, nextId)) {
			menu.enteredAt = nowMillis;
			menu.candidate = null;
			menu.candidateId = null;
		}
		menu.focus = next;
	}

	private @Nullable Resolved focusAt(@NotNull MenuState menu) {
		if (pointerPaused || waitForCursorMovement || menu.surface || pendingReturn != null && pendingReturn.idleUntilInput()) return null;
		double dx = pointer.x() - menu.origin.x();
		double dy = pointer.y() - menu.origin.y();

		if (Math.hypot(dx, dy) <= tuning.deadzone()) {
			return null;
		}

		double bearing = roundedDegrees(normalize(Math.toDegrees(Math.atan2(dx, -dy))));

		for (Resolved choice : displayedChoices(menu)) {
			if (containsBearing(bearing, choice.startDegrees(), choice.spanDegrees())) {
				return choice;
			}
		}

		return null;
	}

	private String defaultBackId(MenuState menu) {
		return menu.menu.id() + ":back";
	}

	private @Nullable String availableBackId(MenuState menu) {
		int index = explicitBackIndex(menu.menu.choices());
		if (index < 0) return defaultBackId(menu);
		SpatialMenu.Choice choice = menu.menu.choices().get(index);
		return choice.disabled() || choice.reserved() ? null : choice.id();
	}

	private @Nullable String backChoiceId(MenuState menu) {
		if (stack.size() < 2) return null;
		if (menu.surface) return menu.externalBackFocus ? defaultBackId(menu) : null;
		@Nullable Resolved focus = menu.focus;
		return focus != null && focus.canReturn() ? focus.id() : null;
	}

	/** Navigation ends a visit without thawing ice or unlocking held Back. */
	private void resetBackVisit() {
		backHover.resetDwell();
		backProtectionTurn = null;
		backFreeze = null;
	}

	/** Only effective movement and the endpoint of a turn entering a child can spend this chance. */
	private @Nullable BackFreeze firstBackTouch(MenuState menu, @Nullable Resolved next, long nowMillis) {
		if (backProtectionTurn == null || next == null || !next.canReturn()) return null;
		long turnMillis = backProtectionTurn;
		backProtectionTurn = null; // A deliberate first touch spends the same one chance.
		if (nowMillis < turnMillis || elapsedSince(turnMillis, nowMillis) > BACK_PROTECTION_MILLIS) return null;

		// A narrower Back sector is entirely deliberate. Sector hit-test rounding
		// must not widen the direct cone once Back has actually been hit.
		if (next.spanDegrees() <= DIRECT_BACK_SPAN_DEGREES) return null;
		double offset = turnDegrees(bearing(menu.origin, pointer), bearing(menu.origin, menu.parentOrigin));
		if (offset <= DIRECT_BACK_SPAN_DEGREES / 2.0) return null;
		return new BackFreeze(menu.menu.id(), next.id(), nowMillis);
	}

	private void applyBackFreeze(@Nullable BackFreeze freeze) {
		if (freeze == null) return;
		backFreeze = freeze;
		backThaw = null;
		backHover.resetDwell();
	}

	private void thawBackIfNeeded(MenuState menu, long nowMillis, boolean physicalLeave) {
		if (backFreeze == null) return;
		if (!physicalLeave && elapsedSince(backFreeze.startMillis(), nowMillis) <= BACK_FREEZE_MILLIS) return;
		backThaw = new BackThaw(backFreeze, nowMillis);
		backFreeze = null;
		retraceStart = pointer;
		// A projection can have moved focus elsewhere. Do not disturb that
		// choice's forward dwell or turn when discarding frozen Back evidence.
		if (menu.focus != null && menu.focus.back()) {
			menu.enteredAt = nowMillis;
			menu.candidate = null;
			menu.candidateId = null;
		}
	}

	private boolean backDwellEligible(MenuState menu) {
		if (!tuning.hoverAllowed()) return false;
		if (menu.surface) return menu.externalBackStrokeReached;
		return backFreeze == null && menu.focus != null && menu.focus.canReturn() && distance(menu.origin, pointer) >= tuning.stroke();
	}

	private boolean updateBack(long nowMillis, boolean physicalMovement, boolean gestureHit) {
		MenuState menu = activeMenu();
		boolean admittedGesture = gestureHit && stack.size() > 1 && tuning.backGesturesEnabled();
		return backHover.update(backChoiceId(menu), backDwellEligible(menu), nowMillis, physicalMovement, admittedGesture)
			&& pop(nowMillis);
	}

	private void maybeDwell(long nowMillis) {
		MenuState menu = activeMenu();
		@Nullable Resolved choice = menu.focus;
		if (choice != null && choice.canEnter() && dwellAdmitted(menu, distance(menu.origin, pointer))
			&& nowMillis - dwellStart(menu) >= tuning.dwellMillis()) {
			enterAt(choice, pointer, nowMillis);
		}
	}

	/**
	 * The shared, side-effect-free movement gates for a focused radial dwell:
	 * a paid fresh stroke, the frozen stroke radius and the minimum effective
	 * travel. {@code radius} is the caller's distance from the menu origin, so
	 * the actual entry and the read-only window never derive it twice.
	 */
	private boolean dwellAdmitted(MenuState menu, double radius) {
		return tuning.hoverAllowed()
			&& (!menu.freshStrokeRequired || menu.traveled >= tuning.stroke())
			&& radius >= tuning.stroke()
			&& menu.traveled >= DWELL_MIN_TRAVEL;
	}

	/** Latest of the last effective movement and the current focus's entry; the dwell deadline base. */
	private long dwellStart(MenuState menu) {
		return Math.max(menu.lastMovement, menu.enteredAt);
	}

	/** Both windows expose exactly the start and duration used by their navigation path. */
	private @Nullable DwellWindow dwellWindow(MenuState menu, double radius) {
		if (!tuning.hoverAllowed()) return null;
		if (backChoiceId(menu) != null) return backHover.dwellWindow();
		@Nullable Resolved choice = menu.focus;
		return choice != null && choice.canEnter() && dwellAdmitted(menu, radius)
			? new DwellWindow(choice.id(), dwellStart(menu), tuning.dwellMillis()) : null;
	}

	private void enterByTurn(Resolved choice, Point corner, long nowMillis, boolean mayReleaseBack) {
		enterAt(choice, corner, nowMillis);
		MenuState child = activeMenu();
		// A temporary radial placeholder must not replace the last genuine thaw.
		if (!child.menu.id().equals(externalSurfaceId)) {
			backProtectionTurn = nowMillis;
			applyBackFreeze(firstBackTouch(child, child.focus, nowMillis));
		}
		// A movement that opened a branch may leave Back, but does not spend a
		// second navigation sample on the newly opened child.
		@Nullable String backChoice = backChoiceId(child);
		if (mayReleaseBack && backChoice == null) backHover.update(null, nowMillis, true, false);
		else backHover.observeFocus(backChoice, backDwellEligible(child), nowMillis);
	}

	private void enterAt(Resolved choice, Point origin, long nowMillis) {
		MenuState parent = activeMenu();
		pendingReturn = null;
		MenuState child = new MenuState(Objects.requireNonNull(choice.children()), origin, parent.origin);
		child.entryChoiceId = choice.id();
		child.enteredAt = nowMillis;
		child.lastMovement = nowMillis;
		stack.add(child);
		// A physical turn's segment from the corner to the pointer still belongs
		// to this stroke. For dwell entry the two points already coincide.
		retraceStart = origin;
		beginPage();
		freshTrail();
		setFocus(nowMillis);
	}

	private boolean pop(long nowMillis) {
		return pop(nowMillis, true);
	}

	private boolean pop(long nowMillis, boolean userReturn) {
		if (stack.size() < 2) {
			return false;
		}

		stack.remove(stack.size() - 1);
		pendingReturn = null;
		beginPage();
		MenuState parent = activeMenu();
		if (userReturn) {
			Point returnedOrigin = parent.origin;
			Point delta = new Point(pointer.x() - returnedOrigin.x(), pointer.y() - returnedOrigin.y());
			for (MenuState retained : stack) {
				retained.origin = translateForReturn(retained.origin, returnedOrigin, delta);
				retained.parentOrigin = translateForReturn(retained.parentOrigin, returnedOrigin, delta);
				retained.candidate = null;
				retained.candidateId = null;
			}
			Point total = userReturnPlacement.totalTranslation();
			userReturnPlacement = new UserReturnPlacement(userReturnPlacement.sequence() + 1L,
				new Point(total.x() + delta.x(), total.y() + delta.y()));
			parent.externalBackFocus = false;
			parent.externalBackStrokeReached = false;
		}
		retraceStart = pointer;
		freshTrail();
		parent.focus = focusAt(parent);
		parent.enteredAt = nowMillis;
		parent.lastMovement = nowMillis;
		parent.traveled = 0.0;
		parent.freshStrokeRequired = true;
		parent.candidate = null;
		parent.candidateId = null;
		return true;
	}

	private Point translateForReturn(Point point, Point returnedOrigin, Point delta) {
		// Keep coincident anchors exactly coincident even when subtraction/addition rounds differently.
		if (point.equals(returnedOrigin)) return pointer;
		return new Point(point.x() + delta.x(), point.y() + delta.y());
	}

	private static int explicitBackIndex(@Unmodifiable List<SpatialMenu.Choice> choices) {
		for (int index = 0; index < choices.size(); index++) {
			if (choices.get(index).back()) return index;
		}
		return -1;
	}

	private List<Resolved> displayedChoices(MenuState menu) {
		List<Resolved> resolved = new ArrayList<>();
		if (menu.surface) return resolved;

		if (menu == stack.get(0)) {
			for (SpatialMenu.Choice choice : menu.menu.choices()) {
				resolved.add(resolve(choice, normalize(choice.bearing() - choice.span() / 2.0), choice.span()));
			}

			return resolved;
		}

		int backIndex = explicitBackIndex(menu.menu.choices());
		List<SpatialMenu.Choice> choices = new ArrayList<>(menu.menu.choices());

		if (backIndex < 0) {
			backIndex = choices.size();
			choices.add(SpatialMenu.Choice.back(defaultBackId(menu)));
		}
		int count = choices.size();
		double span = 360.0 / count;
		double parentBearing = bearing(menu.origin, menu.parentOrigin);
		// The Back sector (explicit, wherever the caller placed it, or appended
		// last) stays centred on the parent bearing. A preference can reorder
		// non-Back choices, but never moves these equal geometry slots.
		double start = normalize(parentBearing - (backIndex + 0.5) * span);
		preferBearing(choices, menu.menu.preferredBearing(), start, span);
		int index = 0;

		for (SpatialMenu.Choice choice : choices) {
			resolved.add(resolve(choice, normalize(start + index * span), span));
			index++;
		}

		return resolved;
	}

	private static void preferBearing(List<SpatialMenu.Choice> choices, @Nullable SpatialMenu.PreferredBearing preference,
		double start, double span) {
		if (preference == null) return;
		int source = -1, target = -1;
		double closest = Double.POSITIVE_INFINITY;
		for (int index = 0; index < choices.size(); index++) {
			SpatialMenu.Choice choice = choices.get(index);
			if (choice.back()) continue;
			if (choice.id().equals(preference.choiceId())) source = index;
			double slotStart = normalize(start + index * span);
			// Use the hit-test convention at an equal-distance boundary: the
			// start-inclusive slot owns the exact preferred direction.
			double distance = containsBearing(preference.degrees(), slotStart, span) ? -1.0
				: turnDegrees(normalize(preference.degrees()), normalize(slotStart + span / 2.0));
			if (distance < closest) {
				closest = distance;
				target = index;
			}
		}
		if (source < 0 || source == target) return;
		SpatialMenu.Choice preferred = choices.get(source);
		int step = Integer.compare(target, source);
		for (int index = source; index != target;) {
			int next = index + step;
			while (choices.get(next).back()) next += step;
			choices.set(index, choices.get(next));
			index = next;
		}
		choices.set(target, preferred);
	}

	private static boolean containsBearing(double bearing, double start, double span) {
		return normalize(bearing - start) < span;
	}

	private static Resolved resolve(SpatialMenu.Choice choice, double startDegrees, double spanDegrees) {
		return new Resolved(
			choice.id(),
			choice.label(),
			choice.action(),
			choice.children(),
			choice.back(),
			choice.disabled(),
			choice.reserved(),
			startDegrees,
			spanDegrees,
			choice.outlineColor());
	}

	private static double bearing(Point from, Point to) {
		return normalize(Math.toDegrees(Math.atan2(to.x() - from.x(), from.y() - to.y())));
	}

	static boolean retraces(Point origin, Point target, Point before, Point after) {
		return retraces(origin, target, before, after, origin);
	}

	private static boolean retraces(Point origin, Point target, Point before, Point after, Point physicalStart) {
		double length = distance(origin, target);

		if (length <= 0.0) {
			return false;
		}

		double directionX = target.x() - origin.x();
		double directionY = target.y() - origin.y();
		double offsetX = after.x() - origin.x();
		double offsetY = after.y() - origin.y();
		double previousX = before.x() - origin.x();
		double previousY = before.y() - origin.y();
		double toward = (offsetX * directionX + offsetY * directionY) / length;
		double previousToward = (previousX * directionX + previousY * directionY) / length;
		double sideways = Math.abs(offsetX * directionY - offsetY * directionX) / length;
		double requiredDistance = Math.min(RETRACE_MIN_DISTANCE, length * RETRACE_RATIO);

		// Any strictly parent-directed progress qualifies, so incremental samples
		// match a single stroke. Geometry and physical evidence must independently
		// reach the distance: a non-input relocation can move one but not both.
		return toward >= requiredDistance
			&& toward > previousToward
			&& sideways <= RETRACE_LATERAL_LIMIT
			&& ((after.x() - physicalStart.x()) * directionX + (after.y() - physicalStart.y()) * directionY) / length
				>= requiredDistance;
	}

	static boolean hasTurnSegment(Point corner, Point tip) {
		return distance(corner, tip) >= ENTRY_MIN_TURN_SEGMENT;
	}

	static boolean turns(Point origin, Point corner, Point tip) {
		return turnDegrees(bearing(corner, tip), bearing(origin, corner)) >= TURN_MIN_DEGREES;
	}

	private static double turnDegrees(double outbound, double inbound) {
		return Math.abs(((outbound - inbound + 540.0) % 360.0) - 180.0);
	}

	private static double normalize(double degrees) {
		return ((degrees % 360.0) + 360.0) % 360.0;
	}

	private static double roundedDegrees(double degrees) {
		return Math.round(degrees * 1.0e8) / 1.0e8;
	}

	private static double distance(Point a, Point b) {
		return Math.hypot(a.x() - b.x(), a.y() - b.y());
	}

	/** Mutable per-menu session state; never exposed outside the controller. */
	private static final class MenuState {

		SpatialMenu menu;
		Point origin;
		Point parentOrigin;
		@Nullable Resolved focus;
		long enteredAt;
		long lastMovement;
		double traveled;
		boolean freshStrokeRequired;
		@Nullable Point candidate;
		@Nullable String candidateId;
		boolean external;
		boolean surface;
		boolean externalBackFocus;
		boolean externalBackStrokeReached;
		/** Parent-menu choice that opened this menu; null for the root and external pushes. */
		@Nullable String entryChoiceId;

		MenuState(SpatialMenu menu, Point origin, Point parentOrigin) {
			this.menu = menu;
			this.origin = origin;
			this.parentOrigin = parentOrigin;
		}
	}

	/** One entry with resolved sector geometry. */
	private record Resolved(
		String id,
		String label,
		@Nullable String action,
		@Nullable SpatialMenu children,
		boolean back,
		boolean disabled,
		boolean reserved,
		double startDegrees,
		double spanDegrees,
		@Nullable Integer outlineColor
	) {
		boolean branch() {
			return children != null && !children.choices().isEmpty();
		}

		boolean canEnter() {
			return branch() && !back && !disabled && !reserved;
		}

		boolean canReturn() {
			return back && !disabled && !reserved;
		}
	}
}
