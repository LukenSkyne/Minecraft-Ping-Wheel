package nx.pingwheel.common.client;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import nx.pingwheel.common.config.ClientConfigBounds;
import nx.pingwheel.common.interaction.state.InteractionTimeSource;
import nx.pingwheel.common.interaction.state.PingInteractionAction;
import nx.pingwheel.common.interaction.state.PingInteractionLogger;
import nx.pingwheel.common.interaction.state.PingInteractionPhase;

/**
 * Compatibility sequencing around the high-precision interaction port.
 *
 * <p>The normal port remains the only owner of capture, wheel presentation,
 * validation, selection, and dispatch.  This class only recognizes a bounded
 * sequence of claimed press edges and, after a normal short click has actually
 * dispatched its default {@link PingInteractionAction.CreatePing}, starts one
 * backdated virtual interaction. Consequently compatibility mode cannot
 * duplicate the wheel implementation or bypass the existing action boundary.</p>
 *
 * <p>All state is one-slot state: a first interaction, one possible rapid
 * sequence, and one deferred fresh press while an asynchronous first capture
 * is resolving.  No timer, thread, or event history is retained.</p>
 */
public final class LongPressCompatibilityController {

	/**
	 * The high-precision baseline interaction port. Bare actions are not dispatch
	 * proof. Implementations must override
	 * the outcome methods to report a create handed to the sender after courtesy
	 * admission and dispatch recording. The controller never performs dispatch.
	 */
	public interface InteractionPort {

		Optional<PingInteractionAction> pressAt(long rawPressTimestamp);

		/**
		 * Starts a baseline with the aim and cancellation selection frozen at the
		 * owning physical edge. Its timer may be backdated to a different edge.
		 */
		Optional<PingInteractionAction> pressAt(long rawPressTimestamp, FrozenPingPress press);

		/**
		 * Freezes a physical edge without beginning its baseline capture. An
		 * empty result means the edge cannot safely seed a wheel and must not be
		 * re-sampled later.
		 */
		Optional<FrozenPingPress> captureWheelPress();

		Optional<PingInteractionAction> release();

		Optional<PingInteractionAction> presentFrame(boolean keyDown);

		default Optional<PingInteractionAction> presentFrame(boolean keyDown, long frameTimeMillis) {
			return presentFrame(keyDown);
		}

		/** Conservative bridge: an emitted action is not a successful dispatch receipt. */
		default BaselineOutcome releaseOutcome() {
			boolean menuOpened = phase() == PingInteractionPhase.WHEEL_OPEN;
			return new BaselineOutcome(release(), DispatchOutcome.NOT_SENT,
				menuOpened || phase() == PingInteractionPhase.WHEEL_OPEN);
		}

		default BaselineOutcome presentFrameOutcome(boolean keyDown) {
			boolean menuOpened = phase() == PingInteractionPhase.WHEEL_OPEN;
			return new BaselineOutcome(presentFrame(keyDown), DispatchOutcome.NOT_SENT,
				menuOpened || phase() == PingInteractionPhase.WHEEL_OPEN);
		}

		default BaselineOutcome presentFrameOutcome(boolean keyDown, long frameTimeMillis) {
			boolean menuOpened = phase() == PingInteractionPhase.WHEEL_OPEN;
			return new BaselineOutcome(presentFrame(keyDown, frameTimeMillis), DispatchOutcome.NOT_SENT,
				menuOpened || phase() == PingInteractionPhase.WHEEL_OPEN);
		}

		void abort();

		PingInteractionPhase phase();

		/**
		 * The ordinary baseline's logical held state. This is not the new
		 * physical key state observed while a pre-enable baseline drains.
		 */
		default boolean baselineHeld() {
			return phase() != PingInteractionPhase.IDLE;
		}
	}

	/** CREATE_SENT means admitted, recorded and handed to the sender, not server acceptance. */
	public enum DispatchOutcome { NOT_SENT, CREATE_SENT }

	/** Explicit baseline receipt; menuOpened includes any actual opening during this baseline. */
	public record BaselineOutcome(Optional<PingInteractionAction> action, DispatchOutcome dispatch,
		boolean menuOpened) {
		public BaselineOutcome {
			Objects.requireNonNull(action, "action");
			Objects.requireNonNull(dispatch, "dispatch");
			if (dispatch == DispatchOutcome.CREATE_SENT
				&& !(action.orElse(null) instanceof PingInteractionAction.CreatePing)) {
				throw new IllegalArgumentException("a create receipt requires a CreatePing action");
			}
		}

		public boolean qualifyingDefaultCreate() {
			return dispatch == DispatchOutcome.CREATE_SENT && !menuOpened
				&& action.orElse(null) instanceof PingInteractionAction.CreatePing create
				&& create.pingType().equals(create.context().resolvedTarget().targetType().defaultPingType());
		}
	}

	private final InteractionPort port;
	private final InteractionTimeSource timeSource;
	private final BooleanSupplier modeSupplier;
	private final LongSupplier wheelHoldMillisSupplier;
	private final LongSupplier sliceMillisSupplier;
	private final PingInteractionLogger logger;
	private final Runnable rawInputReset;

	private boolean modeObserved;
	private boolean compatibilityEnabled;
	private boolean modeDisabledTransitionObserved;
	/**
	 * Narrow false-to-true guard: an already-owned ordinary baseline is not
	 * adopted, aborted, seeded or replayed. It simply finishes through its own
	 * release/frame path, and compatibility owns only presses after it returns
	 * to idle.
	 */
	private boolean drainingPreEnableBaseline;
	/** Logical held state of the draining baseline, not a new physical press. */
	private boolean drainingPreEnableBaselineHeld;
	private boolean hasLastRawPressTimestamp;
	private long lastRawPressTimestamp;
	private boolean hasLastFrameTimestamp;
	private long lastFrameTimestamp;

	private @Nullable NormalInteraction normalInteraction;
	private @Nullable Seed seed;
	private @Nullable Candidate candidate;
	private @Nullable DeferredPress deferredPress;

	public LongPressCompatibilityController(
		InteractionPort port,
		InteractionTimeSource timeSource,
		BooleanSupplier modeSupplier,
		LongSupplier wheelHoldMillisSupplier,
		LongSupplier sliceMillisSupplier,
		PingInteractionLogger logger
	) {
		this(
			port,
			timeSource,
			modeSupplier,
			wheelHoldMillisSupplier,
			sliceMillisSupplier,
			logger,
			() -> {});
	}

	/**
	 * Creates a controller with a lifecycle hook for the raw key arbiter.
	 * Production supplies the input-state reset; pure ports can use the
	 * no-op-compatible constructor above.
	 */
	public LongPressCompatibilityController(
		InteractionPort port,
		InteractionTimeSource timeSource,
		BooleanSupplier modeSupplier,
		LongSupplier wheelHoldMillisSupplier,
		LongSupplier sliceMillisSupplier,
		PingInteractionLogger logger,
		Runnable rawInputReset
	) {
		this.port = Objects.requireNonNull(port, "port");
		this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
		this.modeSupplier = Objects.requireNonNull(modeSupplier, "modeSupplier");
		this.wheelHoldMillisSupplier = Objects.requireNonNull(wheelHoldMillisSupplier, "wheelHoldMillisSupplier");
		this.sliceMillisSupplier = Objects.requireNonNull(sliceMillisSupplier, "sliceMillisSupplier");
		this.logger = Objects.requireNonNull(logger, "logger");
		this.rawInputReset = Objects.requireNonNull(rawInputReset, "rawInputReset");
	}

	/** Explicit result for the raw/frame mode router. */
	public enum ModeObservation { DISABLED, ENABLED, JUST_DISABLED }

	/**
	 * Observes the live mode at a raw/frame boundary without handling input.
	 * This keeps the enabling transition and its narrow pre-enable drain guard
	 * visible even while another controller owns the disabled-mode sequence.
	 */
	public boolean observeMode() {
		return observeModeTransition() == ModeObservation.ENABLED;
	}

	/**
	 * Distinguishes an ordinary disabled edge from the one raw edge that first
	 * observed enabled-to-disabled. The latter already aborted the old baseline
	 * and reset the raw claim, so it must be consumed rather than handed to the
	 * rapid-controller as a fresh first press.
	 */
	public ModeObservation observeModeTransition() {
		boolean enabled = syncMode();
		if (enabled) return ModeObservation.ENABLED;
		return modeDisabledTransitionObserved ? ModeObservation.JUST_DISABLED : ModeObservation.DISABLED;
	}

	/**
	 * Handles one claimed raw press.  The timestamp is the physical monotonic
	 * press timestamp, not a later tick or frame timestamp.
	 */
	public Optional<PingInteractionAction> onPress(long rawPressTimestamp) {
		if (!syncMode()) {
			if (modeDisabledTransitionObserved) {
				// The raw edge that first observes a disable belongs to the aborted
				// old interaction. Dropping it prevents its release from being
				//interpreted as a new baseline click after the raw claim reset.
				return Optional.empty();
			}

			return port.pressAt(rawPressTimestamp);
		}

		observeRawPressTime(rawPressTimestamp);

		if (drainingPreEnableBaseline) {
			// Do not supersede the pre-enable baseline with a fresh press; its
			// own release/frame path finishes it without compatibility seeding.
			if (port.phase() == PingInteractionPhase.IDLE) {
				drainingPreEnableBaseline = false;
				drainingPreEnableBaselineHeld = false;
			} else return Optional.empty();
		}

		@Nullable Candidate activeCandidate = candidate;
		if (activeCandidate != null) {
			long threshold = effectiveSliceMillis();
			if (activeCandidate.extend(rawPressTimestamp, threshold)) return Optional.empty();

			// Freeze the fresh edge before the old release can change the marker store.
			@NotNull Optional<@NotNull FrozenPingPress> freshPress = port.captureWheelPress();
			if (candidate != activeCandidate) return Optional.empty();
			return terminateCandidate(activeCandidate, rawPressTimestamp, threshold, () -> {
				if (freshPress.isEmpty()) return Optional.empty();
				return startFreshPress(rawPressTimestamp, freshPress.get());
			});
		}

		if (normalInteraction != null) {
			NormalInteraction normal = normalInteraction;

			// A repeated click while the first key interaction is still held is not
			// a completed short click.  Do not supersede its frozen capture.
			if (!normal.releaseObserved) {
				return Optional.empty();
			}

			long threshold = effectiveSliceMillis();
			if (withinGap(rawPressTimestamp, normal.lastPressTimestamp, threshold)) {
				recordRapidPress(normal, rawPressTimestamp, threshold);
				return Optional.empty();
			}

			// A first capture that is still pending must not be aborted merely to
			// make room for a later click.  Defer the later fresh interaction until
			// the original CreatePing has crossed the baseline dispatch boundary.
			normal.sequenceExpired = true;
			logAbandoned(normal, threshold);
			deferredPress = new DeferredPress(
				rawPressTimestamp,
				port.captureWheelPress(),
				false);
			return Optional.empty();
		}

		if (seed != null) {
			long threshold = effectiveSliceMillis();

			if (withinGap(rawPressTimestamp, seed.lastPressTimestamp, threshold)) {
				@Nullable FrozenPingPress secondPress = port.captureWheelPress().orElse(null);
				logCandidateEntry(rawPressTimestamp - seed.lastPressTimestamp, threshold);
				Optional<PingInteractionAction> started = startCandidate(
					seed.firstPressTimestamp,
					rawPressTimestamp,
					2,
					secondPress,
					threshold);
				seed = null;
				return started;
			}

			// Strictly greater than T expires the old seed.  A delta exactly equal
			// to T is handled above and remains eligible.
			seed = null;
		}

		return startFreshPress(rawPressTimestamp, null);
	}

	/** After mode observation, a click-only wheel accepts extensions but never a fresh capture. */
	boolean extendVirtualHold(long rawPressTimestamp) {
		@Nullable Candidate active = candidate;
		if (active == null) return false;
		observeRawPressTime(rawPressTimestamp);
		return active.extend(rawPressTimestamp, effectiveSliceMillis());
	}

	/** A wheel click observes expiry without extending the sequence or advancing a presentation frame. */
	void expireVirtualHoldBeforeClick(long now) {
		@Nullable Candidate active = candidate;
		if (active == null) return;
		long threshold = effectiveSliceMillis();
		if (strictlyBeyondGap(now, active.lastPressTimestamp, threshold))
			terminateCandidate(active, now, threshold, Optional::empty);
	}

	/**
	 * Handles one claimed raw release.  Compatibility releases are swallowed
	 * only after a candidate press has claimed the sequence; the first normal
	 * release always reaches the baseline immediately.
	 */
	public Optional<PingInteractionAction> onRelease() {
		if (!syncMode()) {
			return port.releaseOutcome().action();
		}

		if (drainingPreEnableBaseline) {
			drainingPreEnableBaselineHeld = false;
			BaselineOutcome outcome = port.releaseOutcome();
			if (port.phase() == PingInteractionPhase.IDLE) drainingPreEnableBaseline = false;
			return outcome.action();
		}

		if (candidate != null) {
			return Optional.empty();
		}

		if (deferredPress != null) {
			deferredPress.released = true;
			return Optional.empty();
		}

		if (normalInteraction == null) {
			// A release without a controller-owned first press is not expected from
			// the input arbiter, but passing it through is the least surprising
			// baseline behavior and keeps this wrapper non-invasive.
			return port.releaseOutcome().action();
		}

		if (normalInteraction.hasRapidPress) {
			return Optional.empty();
		}

		normalInteraction.releaseObserved = true;
		BaselineOutcome outcome = port.releaseOutcome();
		return handleNormalOutcome(outcome, currentTimeForAction());
	}

	/**
	 * Advances the baseline once for one rendered frame.  A compatibility
	 * candidate is always virtual-held, even when its physical release edges
	 * have already been swallowed.
	 */
	public Optional<PingInteractionAction> onRenderFrame(boolean physicalKeyDown) {
		if (!syncMode()) {
			return port.presentFrameOutcome(physicalKeyDown).action();
		}

		long now = observeFrameTime();

		if (drainingPreEnableBaseline) {
			// A new physical press that arrived during the drain is ignored; only
			// the old baseline's own logical held/released state may advance it.
			BaselineOutcome outcome = port.presentFrameOutcome(drainingPreEnableBaselineHeld, now);
			if (port.phase() == PingInteractionPhase.IDLE) {
				drainingPreEnableBaseline = false;
				drainingPreEnableBaselineHeld = false;
			}
			return outcome.action();
		}

		@Nullable Candidate activeCandidate = candidate;
		if (activeCandidate != null) {
			long threshold = effectiveSliceMillis();

			if (strictlyBeyondGap(now, activeCandidate.lastPressTimestamp, threshold)) {
				// Only a wheel that survives release still needs this frame. The continuation
				// runs after the candidate identity check, never on a reentrant replacement.
				return terminateCandidate(activeCandidate, now, threshold, () ->
					activeCandidate.wheelOpened && port.phase() == PingInteractionPhase.WHEEL_OPEN
						? port.presentFrameOutcome(physicalKeyDown, now).action() : Optional.empty());
			}

			BaselineOutcome outcome = port.presentFrameOutcome(true, now);
			if (candidate != activeCandidate) return outcome.action();
			if (port.phase() == PingInteractionPhase.WHEEL_OPEN) {
				activeCandidate.wheelOpened = true;
			} else if (port.phase() == PingInteractionPhase.IDLE) {
				// The baseline can end a virtual interaction itself, for example
				// when it is aborted or superseded.  Never retain a compatibility
				// seed after that lifecycle has ended.
				candidate = null;
			}

			return outcome.action();
		}

		if (normalInteraction != null) {
			NormalInteraction normal = normalInteraction;
			if (normal.hasRapidPress
				&& strictlyBeyondGap(now, normal.lastPressTimestamp, effectiveSliceMillis())
				&& !normal.sequenceExpired) {
				normal.sequenceExpired = true;
				logAbandoned(normal, effectiveSliceMillis());
			}

			boolean baselineKeyDown = normal.releaseObserved ? false : physicalKeyDown;
			BaselineOutcome outcome = port.presentFrameOutcome(baselineKeyDown, now);
			return handleNormalOutcome(outcome, now);
		}

		if (seed != null && strictlyBeyondGap(now, seed.lastPressTimestamp, effectiveSliceMillis())) {
			seed = null;
		}

		// With no compatibility-owned interaction there is no baseline action to
		// advance.  This keeps a seeded short click from being interpreted as a
		// second ordinary hold on a later frame.
		return port.phase() == PingInteractionPhase.IDLE
			? Optional.empty()
			: port.presentFrameOutcome(physicalKeyDown, now).action();
	}

	/**
	 * Clears every compatibility sequence and aborts the baseline interaction
	 * without an action.  Used for focus, screen, world, dimension, disconnect,
	 * and explicit configuration lifecycle resets.
	 */
	public void abort() {
		port.abort();
		reset();
	}

	/** Forget recognition without aborting the baseline, e.g. when a click confirms its wheel. */
	void reset() {
		normalInteraction = null;
		seed = null;
		candidate = null;
		deferredPress = null;
		drainingPreEnableBaseline = false;
		drainingPreEnableBaselineHeld = false;
	}

	/**
	 * Whether an idle baseline still has compatibility state that must be
	 * cleared on a lifecycle boundary (notably a seeded first click).
	 */
	public boolean hasPendingState() {
		return normalInteraction != null || seed != null || candidate != null || deferredPress != null
			|| drainingPreEnableBaseline;
	}

	private Optional<PingInteractionAction> startFreshPress(long rawPressTimestamp, @Nullable FrozenPingPress frozenPress) {
		NormalInteraction fresh = new NormalInteraction(rawPressTimestamp);
		normalInteraction = fresh;
		Optional<PingInteractionAction> action = frozenPress == null
			? port.pressAt(rawPressTimestamp)
			: port.pressAt(rawPressTimestamp, frozenPress);

		// A failed/inapplicable press cannot produce a short-click seed.  A
		// successful press remains owned by normalInteraction until release or
		// capture completion is observed.
		if (port.phase() == PingInteractionPhase.IDLE && action.isEmpty()) {
			normalInteraction = null;
		}

		return action;
	}

	private Optional<PingInteractionAction> startCandidate(
		long firstPressTimestamp,
		long secondPressTimestamp,
		int count,
		@Nullable FrozenPingPress secondPress,
		long threshold
	) {
		if (secondPress == null || port.phase() != PingInteractionPhase.IDLE) {
			// The second click is intentionally dropped.  In particular it is not
			// replayed as a normal CreatePing when a ray or an idle baseline is not
			// safely available.
			return Optional.empty();
		}

		Candidate started = new Candidate(
			firstPressTimestamp,
			secondPressTimestamp,
			count);
		candidate = started;
		seed = null;
		normalInteraction = null;

		Optional<PingInteractionAction> action;
		try {
			// The timestamp is deliberately the first click's timestamp.  The
			// supplied aim and cancellation lock both belong to the second click.
			action = port.pressAt(firstPressTimestamp, secondPress);
		} catch (RuntimeException failure) {
			candidate = null;
			port.abort();
			throw failure;
		}

		if (port.phase() == PingInteractionPhase.WHEEL_OPEN) {
			// A conforming port opens only from presentFrame; retain this guard for
			// a test port or a future adapter without asking it to open twice.
			started.wheelOpened = true;
		}

		if (port.phase() == PingInteractionPhase.IDLE) {
			candidate = null;
		}

		return action;
	}

	private void recordRapidPress(
		NormalInteraction normal,
		long rawPressTimestamp,
		long threshold
	) {
		if (!normal.hasRapidPress) {
			logCandidateEntry(rawPressTimestamp - normal.lastPressTimestamp, threshold);
			normal.secondPress = port.captureWheelPress();
			normal.hasRapidPress = true;
		}

		normal.lastPressTimestamp = rawPressTimestamp;
		normal.count = incrementCount(normal.count);
	}

	private Optional<PingInteractionAction> handleNormalOutcome(
		BaselineOutcome outcome,
		long now
	) {
		Optional<PingInteractionAction> action = outcome.action();
		if (normalInteraction == null) return action; // An independent wheel confirmation or abort can re-enter.
		if (outcome.menuOpened()) normalInteraction.hasNormalWheel = true;
		if (action.isEmpty()) {
			if (port.phase() == PingInteractionPhase.WHEEL_OPEN) {
				// A normal long press has become a wheel interaction and can never
				// seed compatibility, even if its eventual action is empty.
				normalInteraction.hasNormalWheel = true;
			} else if (port.phase() == PingInteractionPhase.IDLE) {
				normalInteraction = null;
				// The baseline ended without a dispatch-boundary action (for
				// example a stale/invalid capture). A deferred raw click must not
				// survive that lifecycle and be replayed by a later interaction.
				deferredPress = null;
			}

			return action;
		}

		@NotNull NormalInteraction completed = normalInteraction;

		// Synchronous release and late asynchronous completion require the same
		// explicit default-create receipt, never just the shape of an action.
		boolean canSeed = outcome.qualifyingDefaultCreate()
			&& port.phase() == PingInteractionPhase.IDLE
			&& !completed.hasNormalWheel;

		long firstPressTimestamp = completed.firstPressTimestamp;
		long lastPressTimestamp = completed.lastPressTimestamp;
		int count = completed.count;
		@Nullable FrozenPingPress secondPress = completed.secondPress.orElse(null);
		boolean pendingCandidate = completed.hasRapidPress
			&& !completed.sequenceExpired
			&& secondPress != null
			&& !strictlyBeyondGap(now, lastPressTimestamp, effectiveSliceMillis());

		normalInteraction = null;

		if (canSeed && pendingCandidate) {
			startCandidate(firstPressTimestamp, lastPressTimestamp, count, secondPress, effectiveSliceMillis());
			return action;
		}

		// A rapid click recorded while an async capture was pending is allowed to
		// disappear here. The first action is never replayed, including when its
		// dispatch was declined; no invalid second interaction is synthesized.
		if (canSeed && !completed.hasRapidPress && deferredPress == null) {
			seed = new Seed(firstPressTimestamp, firstPressTimestamp);
		}

		@Nullable DeferredPress deferred = deferredPress;
		deferredPress = null;
		if (deferred != null && canSeed) {
			// If the edge could not be frozen, do not fall back to the immediate
			// overload, which would sample aim and candidates again now.
			if (deferred.press.isEmpty()) {
				return action;
			}

			Optional<PingInteractionAction> deferredAction = startFreshPress(
				deferred.rawPressTimestamp,
				deferred.press.get());
			if (deferred.released) {
				if (normalInteraction != null) {
					normalInteraction.releaseObserved = true;
				}
				BaselineOutcome releaseOutcome = port.releaseOutcome();
				Optional<PingInteractionAction> releaseAction = releaseOutcome.action();
				handleNormalOutcome(releaseOutcome, now);
				return releaseAction.isPresent() ? releaseAction : deferredAction;
			}

			return deferredAction;
		}

		return action;
	}

	private Optional<PingInteractionAction> terminateCandidate(Candidate ending, long endTimestamp, long threshold,
		Supplier<Optional<PingInteractionAction>> afterTermination) {
		Optional<PingInteractionAction> action = Optional.empty();
		if (ending.wheelOpened && port.phase() == PingInteractionPhase.WHEEL_OPEN) {
			// This is the exact baseline release path, including the latest wheel
			// selection and its frozen cancellation context.
			action = port.releaseOutcome().action();
			logger.debug(
				"Long-press compatibility formed a wheel interaction: durationMillis={} thresholdMillis={} count={}",
				elapsedMillis(ending.firstPressTimestamp, endTimestamp),
				threshold,
				ending.count);
		} else {
			if (port.phase() == PingInteractionPhase.PRESSED) {
				port.abort();
			}
			logger.debug(
				"Long-press compatibility abandoned the pending candidate: durationMillis={} thresholdMillis={} count={}",
				elapsedMillis(ending.firstPressTimestamp, endTimestamp),
				threshold,
				ending.count);
		}

		// Release can re-enter a lifecycle abort or replace the sequence. Do not
		// replay the saved edge (or clear a newer candidate) after either event.
		if (candidate != ending) return action;
		candidate = null;
		return appendAction(action, afterTermination.get());
	}

	private void logCandidateEntry(long delta, long threshold) {
		logger.debug(
			"Long-press compatibility recorded a candidate press: deltaMillis={} thresholdMillis={}",
			delta,
			threshold);
	}

	private void logAbandoned(NormalInteraction abandoned, long threshold) {
		logger.debug(
			"Long-press compatibility abandoned the rapid-press sequence. durationMillis={} thresholdMillis={} count={}",
			elapsedMillis(abandoned.firstPressTimestamp, abandoned.lastPressTimestamp),
			threshold,
			abandoned.count);
	}

	private boolean syncMode() {
		boolean enabled = modeSupplier.getAsBoolean();
		modeDisabledTransitionObserved = false;

		if (modeObserved && compatibilityEnabled && !enabled) {
			// A configuration replacement/reset is observed at the next raw event
			// or frame.  The virtual interaction is always aborted without action.
			abort();
			rawInputReset.run();
			modeDisabledTransitionObserved = true;
		}

		if (modeObserved && !compatibilityEnabled && enabled
			&& port.phase() != PingInteractionPhase.IDLE) {
			// Enabling never aborts an existing ordinary baseline and never
			// adopts it as a compatibility seed. Keep it draining until its own
			// release/frame path reaches idle, and preserve its logical held
			// state separately from any new physical press.
			drainingPreEnableBaseline = true;
			drainingPreEnableBaselineHeld = port.baselineHeld();
		}

		modeObserved = true;
		compatibilityEnabled = enabled;

		if (!enabled) reset();

		return enabled;
	}

	private void observeRawPressTime(long timestamp) {
		if (hasLastRawPressTimestamp && timestamp < lastRawPressTimestamp) {
			throw new IllegalStateException(
				"compatibility press time moved backwards: " + timestamp + " < " + lastRawPressTimestamp);
		}

		hasLastRawPressTimestamp = true;
		lastRawPressTimestamp = timestamp;
	}

	private long observeFrameTime() {
		long now = timeSource.nowMillis();
		if (hasLastFrameTimestamp && now < lastFrameTimestamp) {
			throw new IllegalStateException(
				"compatibility frame time moved backwards: " + now + " < " + lastFrameTimestamp);
		}

		hasLastFrameTimestamp = true;
		lastFrameTimestamp = now;
		return now;
	}

	private long currentTimeForAction() {
		long now = timeSource.nowMillis();
		if (hasLastFrameTimestamp && now < lastFrameTimestamp) {
			throw new IllegalStateException(
				"compatibility action time moved backwards: " + now + " < " + lastFrameTimestamp);
		}

		lastFrameTimestamp = now;
		hasLastFrameTimestamp = true;
		return now;
	}

	private long effectiveSliceMillis() {
		long suppliedHold = wheelHoldMillisSupplier.getAsLong();
		int holdMillis;
		if (suppliedHold < ClientConfigBounds.MIN_WHEEL_HOLD_MILLIS) {
			holdMillis = ClientConfigBounds.MIN_WHEEL_HOLD_MILLIS;
		} else if (suppliedHold > ClientConfigBounds.MAX_WHEEL_HOLD_MILLIS) {
			holdMillis = ClientConfigBounds.MAX_WHEEL_HOLD_MILLIS;
		} else {
			holdMillis = (int) suppliedHold;
		}

		long suppliedSlice = sliceMillisSupplier.getAsLong();
		int sliceMillis;
		if (suppliedSlice < Integer.MIN_VALUE) {
			sliceMillis = Integer.MIN_VALUE;
		} else if (suppliedSlice > Integer.MAX_VALUE) {
			sliceMillis = Integer.MAX_VALUE;
		} else {
			sliceMillis = (int) suppliedSlice;
		}

		return ClientConfigBounds.clampLongPressCompatibilitySliceMillis(sliceMillis, holdMillis);
	}

	private static boolean withinGap(long later, long earlier, long threshold) {
		return later >= earlier && later - earlier <= threshold;
	}

	private static boolean strictlyBeyondGap(long later, long earlier, long threshold) {
		return later >= earlier && later - earlier > threshold;
	}

	private static long elapsedMillis(long first, long last) {
		return last >= first ? last - first : 0L;
	}

	private static int incrementCount(int count) {
		return count == Integer.MAX_VALUE ? count : count + 1;
	}

	private static Optional<PingInteractionAction> appendAction(
		Optional<PingInteractionAction> first,
		Optional<PingInteractionAction> second
	) {
		return second.isPresent() ? second : first;
	}

	private static final class NormalInteraction {
		private final long firstPressTimestamp;
		private long lastPressTimestamp;
		private int count = 1;
		private boolean releaseObserved;
		private boolean hasRapidPress;
		private boolean sequenceExpired;
		private boolean hasNormalWheel;
		private Optional<FrozenPingPress> secondPress = Optional.empty();

		private NormalInteraction(long firstPressTimestamp) {
			this.firstPressTimestamp = firstPressTimestamp;
			this.lastPressTimestamp = firstPressTimestamp;
		}
	}

	private static final class Seed {
		private final long firstPressTimestamp;
		private long lastPressTimestamp;

		private Seed(long firstPressTimestamp, long lastPressTimestamp) {
			this.firstPressTimestamp = firstPressTimestamp;
			this.lastPressTimestamp = lastPressTimestamp;
		}
	}

	private static final class Candidate {
		private final long firstPressTimestamp;
		private long lastPressTimestamp;
		private int count;
		private boolean wheelOpened;

		private Candidate(
			long firstPressTimestamp,
			long lastPressTimestamp,
			int count
		) {
			this.firstPressTimestamp = firstPressTimestamp;
			this.lastPressTimestamp = lastPressTimestamp;
			this.count = count;
		}

		private boolean extend(long rawPressTimestamp, long threshold) {
			if (!withinGap(rawPressTimestamp, lastPressTimestamp, threshold)) return false;
			lastPressTimestamp = rawPressTimestamp;
			count = incrementCount(count);
			return true;
		}
	}

	private static final class DeferredPress {
		private final long rawPressTimestamp;
		private final Optional<FrozenPingPress> press;
		private boolean released;

		private DeferredPress(long rawPressTimestamp, Optional<FrozenPingPress> press, boolean released) {
			this.rawPressTimestamp = rawPressTimestamp;
			this.press = press;
			this.released = released;
		}
	}
}
