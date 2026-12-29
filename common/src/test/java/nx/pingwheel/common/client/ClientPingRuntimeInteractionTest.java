package nx.pingwheel.common.client;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import net.minecraft.SharedConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import nx.pingwheel.common.client.duration.ClientMarkerDisplayDuration;
import nx.pingwheel.common.client.marker.ClientMarkerStore;
import nx.pingwheel.common.client.marker.ObservedServerClock;
import nx.pingwheel.common.client.rate.ClientRateLimitPolicy;
import nx.pingwheel.common.client.spatial.NativeSelectorInput;
import nx.pingwheel.common.client.spatial.GestureSkipHold;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession;
import nx.pingwheel.common.client.spatial.SelectorIntent;
import nx.pingwheel.common.client.spatial.PreciseCaptureRefresh;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.domain.BlockFace;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.interaction.CapturedRay;
import nx.pingwheel.common.interaction.InteractionToken;
import nx.pingwheel.common.interaction.TargetSnapshot;
import nx.pingwheel.common.interaction.TargetSnapshotFactory;
import nx.pingwheel.common.interaction.cancel.CancelMarkerCandidate;
import nx.pingwheel.common.interaction.cancel.CancellationContext;
import nx.pingwheel.common.interaction.cancel.WorldVector;
import nx.pingwheel.common.interaction.candidate.CandidateEvidence;
import nx.pingwheel.common.interaction.candidate.CandidateHit;
import nx.pingwheel.common.interaction.candidate.CaptureEquivalenceKey;
import nx.pingwheel.common.interaction.candidate.FrozenCandidateAcquisition;
import nx.pingwheel.common.interaction.candidate.PreciseTargetType;
import nx.pingwheel.common.interaction.state.InteractionTimeSource;
import nx.pingwheel.common.interaction.state.PingInteractionLogger;
import nx.pingwheel.common.interaction.state.PingInteractionPhase;
import nx.pingwheel.common.interaction.state.TargetGoneReason;
import nx.pingwheel.common.interaction.state.TargetValidation;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerRejectReason;
import nx.pingwheel.common.marker.MarkerRemovalReason;
import nx.pingwheel.common.marker.MarkerRequestKind;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.marker.TargetKey;
import nx.pingwheel.common.network.*;
import nx.pingwheel.common.presentation.*;
import nx.pingwheel.common.presentation.client.ClientPresentation;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.presentation.inventory.client.ClientInventory;
import nx.pingwheel.common.presentation.preview.ClientPresentationPreview;
import nx.pingwheel.common.presentation.preview.PreviewFieldAccess;
import nx.pingwheel.common.presentation.preview.PreviewObservation;
import nx.pingwheel.common.render.SpatialOverlayRenderer;
import nx.pingwheel.common.render.SpatialInventoryLayout;
import nx.pingwheel.common.render.SpatialInventoryView;
import nx.pingwheel.common.render.RecordingWheelGraphics;
import nx.pingwheel.common.testing.DiagnosticLogCapture;
import nx.pingwheel.common.util.ClaimedInputState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static nx.pingwheel.common.client.marker.ClientMarkerFixtures.localStore;
import static org.junit.jupiter.api.Assertions.*;

/** Production interaction runtime with headless world, native input, clock and network ports. */
class ClientPingRuntimeInteractionTest {
	private static final String DIMENSION = "minecraft:overworld";
	private static final UUID OWNER = new UUID(1, 2);
	private static final MarkerId MARKER_A = new MarkerId(42);
	private static final MarkerId MARKER_B = new MarkerId(43);
	private static final MarkerId MARKER_C = new MarkerId(44);
	/** Explicit dwell budgets keep these gesture timelines independent of the product defaults. */
	private static final int FIXTURE_DWELL_MILLIS = 180;
	private static final int FIXTURE_BACK_DWELL_MILLIS = 175;
	private static final int VIRTUAL_SLICE_MILLIS = 500;
	private static final CapturedRay SIDE_RAY = new CapturedRay(new WorldVector(20, 0, 0), new WorldVector(1, 0, 0));
	private static final TargetSnapshot CHEST = TargetSnapshotFactory.block(DIMENSION, 1, 2, 3, "minecraft:chest", true, BlockFace.WEST);
	private static final TargetSnapshot STONE = TargetSnapshotFactory.block(DIMENSION, 4, 5, 6, "minecraft:stone", false, BlockFace.NORTH);
	private static final TargetSnapshot BEHIND_CHEST = TargetSnapshotFactory.block(DIMENSION, 7, 2, 3, "minecraft:chest", true, BlockFace.EAST);
	private static final TargetSnapshot ITEM = TargetSnapshotFactory.entity(DIMENSION, new UUID(3, 4), "minecraft:item");
	private static final TargetSnapshot BEHIND_ITEM = TargetSnapshotFactory.entity(DIMENSION, new UUID(5, 6), "minecraft:item");
	private int oldHold, oldSlice;
	private boolean oldCompatibility;
	private boolean oldGesture;
	private boolean oldGestureAwareness;
	private int oldGestureMillis, oldDeadzone;
	private int oldStroke, oldRootDistance;
	private int oldDangerWindow;
	private double oldDangerAngle;
	private @NotNull WheelControlMode oldControlMode = WheelControlMode.PING_KEY_ONLY;
	private boolean oldUseSystemCursor;
	private boolean oldEscapeCancelsWheel;
	private boolean oldSubmenuHover;
	private boolean oldContentIntent;
	private @NotNull InventoryInteractionMode oldInventoryMode = InventoryInteractionMode.FREE;
	private @NotNull BigDecimal oldPointerSensitivity = BigDecimal.ONE;
	private @NotNull BigDecimal oldInventoryEdgeRate = BigDecimal.ONE;
	private @NotNull BigDecimal oldWheelSensitivity = BigDecimal.ONE;
	private @NotNull BigDecimal oldWheelAcceleration = BigDecimal.ZERO;
	private boolean oldReduceMotion;
	private int oldDwell, oldBackDwell;

	@BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
	@BeforeEach void settings() {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		oldHold = config.getWheelHoldMillis();
		oldSlice = config.getLongPressCompatibilitySliceMillis(); oldCompatibility = config.isLongPressCompatibilityMode();
		oldGesture = config.getSpatialSelector().isGestureSkipHoldEnabled();
		oldGestureAwareness = config.getSpatialSelector().isGestureAwarenessEnabled();
		oldGestureMillis = config.getSpatialSelector().getGestureSkipHoldMillis();
		oldDeadzone = config.getSpatialSelector().getDeadzone();
		oldStroke = config.getSpatialSelector().getStroke();
		oldRootDistance = config.getSpatialSelector().getRootDistance();
		oldDangerWindow = config.getDoubleClickDangerWindowMs();
		oldDangerAngle = config.getDoubleClickDangerAngleDegrees();
		oldControlMode = config.getSpatialSelector().getWheelControlMode();
		oldUseSystemCursor = config.getSpatialSelector().isUseSystemCursor();
		oldEscapeCancelsWheel = config.getSpatialSelector().isEscapeCancelsWheel();
		oldSubmenuHover = config.getSpatialSelector().isSubmenuHoverEnabled();
		oldContentIntent = config.getSpatialSelector().isContentIntentEnabled();
		oldInventoryMode = config.getSpatialSelector().getInventoryInteractionMode();
		oldPointerSensitivity = config.getSpatialSelector().getVirtualPointerSensitivity();
		oldInventoryEdgeRate = config.getSpatialSelector().getInventoryEdgeScrollRate();
		oldWheelSensitivity = config.getSpatialSelector().getInventoryWheelSensitivity();
		oldWheelAcceleration = config.getSpatialSelector().getInventoryWheelAcceleration();
		oldReduceMotion = config.getSpatialSelector().isReduceMotion();
		oldDwell = config.getSpatialSelector().getDwellMillis();
		oldBackDwell = config.getSpatialSelector().getHoverMillis();
		config.setWheelHoldMillis(250);
		config.setLongPressCompatibilityMode(false); config.setLongPressCompatibilitySliceMillis(125);
		config.setGestureSkipHoldEnabled(false); config.getSpatialSelector().setGestureSkipHoldMillis(75);
		config.getSpatialSelector().setGestureAwarenessEnabled(false);
		config.setDoubleClickDangerWindowMs(100); config.setDoubleClickDangerAngleDegrees(3.5);
		config.getSpatialSelector().setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
		config.getSpatialSelector().setUseSystemCursor(false);
		config.getSpatialSelector().setEscapeCancelsWheel(true);
		config.getSpatialSelector().setInventoryInteractionMode(InventoryInteractionMode.FREE);
		config.getSpatialSelector().setVirtualPointerSensitivity(BigDecimal.ONE);
		config.getSpatialSelector().setInventoryWheelSensitivity(BigDecimal.ONE);
		config.getSpatialSelector().setInventoryWheelAcceleration(BigDecimal.ZERO);
		config.getSpatialSelector().setDwellMillis(FIXTURE_DWELL_MILLIS);
		config.getSpatialSelector().setHoverMillis(FIXTURE_BACK_DWELL_MILLIS);
	}
	@AfterEach void restoreSettings() {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setWheelHoldMillis(oldHold);
		config.setLongPressCompatibilitySliceMillis(oldSlice); config.setLongPressCompatibilityMode(oldCompatibility);
		config.getSpatialSelector().setGestureSkipHoldEnabled(oldGesture);
		config.getSpatialSelector().setGestureAwarenessEnabled(oldGestureAwareness);
		config.getSpatialSelector().setGestureSkipHoldMillis(oldGestureMillis);
		config.getSpatialSelector().setDwellMillis(oldDwell);
		config.getSpatialSelector().setHoverMillis(oldBackDwell);
		// The stroke floor applies to later root edits, so restore the stroke first.
		config.getSpatialSelector().setStroke(oldStroke);
		config.getSpatialSelector().setRootDistance(oldRootDistance);
		config.getSpatialSelector().setDeadzone(oldDeadzone);
		config.setDoubleClickDangerWindowMs(oldDangerWindow);
		config.setDoubleClickDangerAngleDegrees(oldDangerAngle);
		config.getSpatialSelector().setWheelControlMode(oldControlMode);
		config.getSpatialSelector().setUseSystemCursor(oldUseSystemCursor);
		config.getSpatialSelector().setEscapeCancelsWheel(oldEscapeCancelsWheel);
		config.getSpatialSelector().setSubmenuHoverEnabled(oldSubmenuHover);
		config.getSpatialSelector().setContentIntentEnabled(oldContentIntent);
		config.getSpatialSelector().setInventoryInteractionMode(oldInventoryMode);
		config.getSpatialSelector().setVirtualPointerSensitivity(oldPointerSensitivity);
		config.getSpatialSelector().setInventoryEdgeScrollRate(oldInventoryEdgeRate);
		config.getSpatialSelector().setInventoryWheelSensitivity(oldWheelSensitivity);
		config.getSpatialSelector().setInventoryWheelAcceleration(oldWheelAcceleration);
		config.getSpatialSelector().setReduceMotion(oldReduceMotion);
	}

	private static final class Access implements ClientPingRuntime.InteractionAccess {
		Object world = new Object(), screen;
		boolean player = true, focus = true, overlay, grabbed = true, pending, validFrame = true, distantPending, preciseIncomplete, nativeOwned = true;
		boolean attachAcquisition = true;
		String dimension = DIMENSION;
		int captures, cancellationSamples, resets, disposals;
		int conflictChecks;
		boolean systemCursor;
		int cursorReads;
		NativeSelectorInput.@Nullable CursorRead cursor = new NativeSelectorInput.CursorRead(1000, 700, true, false);
		boolean screenDisposal;
		CapturedRay ray = CapturedRay.defaultRay();
		TargetSnapshot snapshot = CHEST;
		List<TargetSnapshot> supplements = List.of();
		@Unmodifiable List<CancelMarkerCandidate> candidates = List.of(forwardMarker(MARKER_A));
		Predicate<MarkerId> candidateAvailable = id -> true;
		WorldVector supplementHit = new WorldVector(5, 5, 5);
		final List<Runnable> completions = new ArrayList<>();
		@Nullable CapturedRay capturedRay;
		InteractionToken capturedToken;
		final List<PreciseCaptureRefresh.Request> liveRequests = new ArrayList<>();
		final List<java.util.function.Consumer<PreciseCaptureRefresh.Outcome>> distantCompletions = new ArrayList<>();
		final List<SelectorIntent.CaptureToggle> toggles = new ArrayList<>();
		final ClaimedInputState<String> rawClaim = new ClaimedInputState<>();
		SpatialOverlayRenderer.Style selectorStyle;
		Runnable measuring = () -> {};
		Runnable readingFrame = () -> {};
		Runnable preparingDisplay = () -> {};
		java.util.function.Supplier<@Nullable Font> font = () -> null;
		java.util.function.Consumer<SpatialInventoryView> measuringView = view -> {};
		NativeSelectorInput.Frame frame = new NativeSelectorInput.Frame(1, 2000, 1400, 1000, 700, true, true);
		double mouseX = 1000, mouseY = 700;
		int visibleRows = 5;
		int panelWidth = 220;
		public Optional<GestureSkipHold.Position> mousePosition() { return Optional.of(new GestureSkipHold.Position(mouseX, mouseY)); }
		public Lifecycle lifecycle() { return new Lifecycle(world, dimension, screen, player, focus, overlay); }
		public Optional<CapturedRay> capturePressRay() { return Optional.of(ray); }
		public void capture(InteractionToken token, CapturedRay pressRay, ClientPingRuntime.CaptureCompletion completion) {
			captures++; capturedRay = pressRay; capturedToken = token;
			TargetSnapshot frozen = surface(snapshot, new WorldVector(1, 2, 3));
			var evidence = supplements.stream().map(value -> surface(value, supplementHit))
				.map(value -> new CandidateEvidence(value, FrozenCandidateAcquisition.distance(pressRay.origin(), value.candidateHit().orElseThrow().worldHit()))).toList();
			var acquisition = new FrozenCandidateAcquisition(token, pressRay, 100, new WorldVector(1, 2, 3), evidence,
				Set.of(PreciseTargetType.values()));
			Optional<FrozenCandidateAcquisition> candidates = attachAcquisition
				? Optional.of(acquisition) : Optional.empty();
			Runnable apply = () -> completion.complete(frozen, candidates);
			completions.add(apply);
			if (!pending) apply.run();
		}
		public PreciseCaptureRefresh.Scan capturePrecise(PreciseCaptureRefresh.Request request) {
			liveRequests.add(request);
			if (preciseIncomplete) return PreciseCaptureRefresh.Scan.incomplete();
			var inputs = request.inputs();
			TargetSnapshot reference = surface(snapshot, new WorldVector(1, 2, 3));
			var evidence = supplements.stream().map(value -> surface(value, supplementHit))
				.map(value -> new CandidateEvidence(value, FrozenCandidateAcquisition.distance(inputs.ray().origin(), value.candidateHit().orElseThrow().worldHit()))).toList();
			var acquisition = new FrozenCandidateAcquisition(inputs.token(), inputs.ray(), inputs.pingDistance(), new WorldVector(1, 2, 3), evidence,
				Set.of(PreciseTargetType.values()));
			var resolver = nx.pingwheel.common.resolve.DefaultTargetResolver.builtIn(nx.pingwheel.common.resolve.TargetResolutionLogger.noop());
			var allocated = acquisition.finish(reference, resolver.resolve(reference.target(), reference.matchContext()), resolver);
			var slots = new java.util.EnumMap<PreciseTargetType, PreciseCaptureRefresh.Outcome>(PreciseTargetType.class);
			for (var type : PreciseTargetType.values()) if (type != PreciseTargetType.LOCATION) slots.put(type,
				allocated.slot(type).candidateId().map(id -> PreciseCaptureRefresh.Outcome.available(allocated.candidate(id).orElseThrow()))
					.orElseGet(PreciseCaptureRefresh.Outcome::missing));
			var location = allocated.candidate(allocated.slot(PreciseTargetType.LOCATION).candidateId().orElseThrow()).orElseThrow();
			return new PreciseCaptureRefresh.Scan(slots, PreciseCaptureRefresh.Outcome.available(location), distantPending);
		}
		public boolean capturePreciseDistant(PreciseCaptureRefresh.Request request, java.util.function.Consumer<PreciseCaptureRefresh.Outcome> completion) {
			distantCompletions.add(completion); return true;
		}
		public CancellationContext cancellation(CapturedRay frozen) {
			cancellationSamples++;
			return new CancellationContext(OWNER, dimension, frozen.origin(), frozen.direction(),
				candidates.stream().filter(candidate -> candidateAvailable.test(candidate.markerId())).toList());
		}
		public void syncMouse(@NotNull PingInteractionPhase phase) { grabbed = phase != PingInteractionPhase.WHEEL_OPEN; }
		@Override public void syncMouse(@NotNull PingInteractionPhase phase, boolean systemCursor) {
			syncMouse(phase);
			this.systemCursor = systemCursor;
		}
		@Override public NativeSelectorInput.@Nullable CursorRead readSystemCursor() {
			cursorReads++;
			assertTrue(systemCursor && nativeOwned && !grabbed && focus);
			return cursor;
		}
		@Override public boolean matchesMouseWindow(long window, boolean requireOwnership) {
			return frame.window() == window && (!requireOwnership || focus && !grabbed && nativeOwned);
		}
		public void disposeMouse(boolean screenTransition) {
			disposals++; screenDisposal = screenTransition; grabbed = !screenTransition; systemCursor = false;
		}
		@Override public void warnWheelClickConflict() { conflictChecks++; }
		public @NotNull Optional<NativeSelectorInput.@NotNull Frame> inputFrame() {
			readingFrame.run();
			return validFrame ? Optional.of(new NativeSelectorInput.Frame(frame.window(), frame.windowWidth(), frame.windowHeight(),
				frame.guiWidth(), frame.guiHeight(), frame.projectionWidth(), frame.projectionHeight(), focus, grabbed, nativeOwned)) : Optional.empty();
		}
		public SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style) {
			measuring.run();
			selectorStyle = style;
			return new SpatialSelectorSession.ListGeometry(visibleRows, panelWidth, 18, 24, 20, 40);
		}
		@Override public @Nullable Font selectorFont() { return font.get(); }
		@Override public SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style,
			NativeSelectorInput.Frame frame, SpatialInventoryView view) {
			measuringView.accept(view);
			return listGeometry(style, frame);
		}
		@Override public SpatialInventoryView.@Nullable RowDisplay inventoryDisplay(SpatialInventoryView.Row row) {
			preparingDisplay.run();
			return null;
		}
		public void resetInput() { resets++; rawClaim.reset(); }
		public void interruptInput() { resets++; rawClaim.interrupt(); }
		public void applyToggle(SelectorIntent.CaptureToggle toggle, long timeMillis) { toggles.add(toggle); }
	}
	private static TargetSnapshot surface(TargetSnapshot value, WorldVector hit) {
		return value.withCandidateHit(new CandidateHit(hit, equivalenceKey(value.target())));
	}
	private static CaptureEquivalenceKey equivalenceKey(nx.pingwheel.common.domain.Target target) {
		if (target instanceof nx.pingwheel.common.domain.Target.ExternalBlockTarget external)
			return new CaptureEquivalenceKey.ExternalKey(external.dimensionId(), external.providerId(),
				external.providerLocator(), external.expectedBlockRegistryId());
		return CaptureEquivalenceKey.nativeTarget(target);
	}
	private static boolean disabled(Fixture f, String choiceId) {
		return f.menu().choices().stream().filter(choice -> choice.id().equals(choiceId)).findFirst().orElseThrow().disabled();
	}
	private static @NotNull @Unmodifiable List<InventoryS2CPacket.@NotNull Entry> stoneRows(int count) {
		return java.util.stream.IntStream.range(0, count).mapToObj(i ->
			new InventoryS2CPacket.Entry("row" + i, "minecraft:stone", "Stone " + i, null, 1000L - i, 1, false, null)).toList();
	}
	private static InventoryS2CPacket.@NotNull Entry row(@NotNull String key, long count) {
		return new InventoryS2CPacket.Entry(key, "minecraft:stone", "Stone " + key, null, count, 1, false, null);
	}

	private static final class ManualClock implements InteractionTimeSource {
		long value;
		boolean advanceOnRead;
		public long nowMillis() {
			return advanceOnRead ? ++value : value;
		}
	}

	private static final class Fixture {
		long now;
		boolean fail, gone;
		Runnable validationHook = () -> {};
		Runnable removeSendHook = () -> {};
		final ManualClock clock = new ManualClock();
		final Access access = new Access();
		final List<IPacket> sent = new ArrayList<>();
		final List<String> errors = new ArrayList<>();
		final List<ResolvedTarget> validations = new ArrayList<>();
		final ClientPresentation presentation = new ClientPresentation(this::send);
		final ClientInventory inventory = new ClientInventory(this::send, clock);
		final ClientPresentationPreview preview;
		final ClientPingRuntime runtime;
		final RecordingLogger pingLogger = new RecordingLogger();
		boolean previewObserve = true;
		double propertyValue = 7;
		Fixture() { this(new ClientRateLimitPolicy(20, 1000), true); }
		Fixture(ClientRateLimitPolicy policy, boolean ready) {
			// The interaction/Unping cases intentionally allow post-server-expiry visuals.
			this(policy, ready, localStore(ClientPingRuntime.FALLBACK_EXPIRY_GRACE_TICKS, 200L));
		}
		Fixture(ClientRateLimitPolicy policy, boolean ready, ClientMarkerStore markerStore) {
			PreviewFieldAccess reader = new PreviewFieldAccess() {
				public String adapterId() { return PresentationBasic.ID; }
				public Map<String, Outcome> observe(nx.pingwheel.common.domain.Target target, Set<String> fields, ReadContext context) {
					Map<String, Outcome> result = new java.util.LinkedHashMap<>();
					if (!previewObserve) return result;
					for (String field : fields) if (field.equals(PresentationBasic.HEALTH) || field.equals(PresentationBasic.MAX_HEALTH))
						result.put(field, new Observed(new PreviewObservation(new PresentationValue.NumberValue(
							field.equals(PresentationBasic.HEALTH) ? propertyValue : 20), PreviewObservation.Origin.CLIENT_SYNCED, context.tick(), false)));
					return result;
				}
			};
			preview = new ClientPresentationPreview(presentation::previewAccess, () -> new PreviewFieldAccess.ReadContext() {
				public Object levelIdentity() { return access.world; }
				public String dimensionId() { return access.dimension; }
				public long tick() { return now / 50; }
			}, List.of(reader), (target, type) -> Optional.empty(), this::send);
			runtime = ClientPingRuntime.createForInteraction((key, color) -> errors.add(key), this::send, policy, clock,
				target -> { validations.add(target); validationHook.run(); return gone ? TargetValidation.gone(TargetGoneReason.BLOCK_REPLACED) : TargetValidation.valid(); },
				access, presentation, inventory, preview, markerStore, pingLogger);
			if (ready) negotiate(Set.of(PresentationBasic.NAME));
		}
		void send(IPacket packet) {
			if (fail && packet instanceof PresentationC2SPacket p && p.kind() == PresentationC2SPacket.Kind.CREATE) throw new IllegalStateException("transport");
			sent.add(packet);
			if (packet instanceof PresentationC2SPacket p && p.kind() == PresentationC2SPacket.Kind.REMOVE) removeSendHook.run();
		}
		void negotiate(Set<String> fields) {
			presentation.tick(true);
			runtime.onPresentationPacket(PresentationS2CPacket.offer(100, Map.of(PresentationBasic.ID, List.of(
				new PresentationField(PresentationBasic.NAME, PresentationField.Kind.TEXT, true, 0, "Name"),
				new PresentationField(PresentationBasic.HEALTH, PresentationField.Kind.NUMBER, true, 0, "Health"),
				new PresentationField(PresentationBasic.MAX_HEALTH, PresentationField.Kind.NUMBER, true, 0, "Maximum health")),
				nx.pingwheel.common.presentation.inventory.InventoryPresentation.ADAPTER_ID, nx.pingwheel.common.presentation.inventory.InventoryPresentation.INSTANCE.fields()),
				Map.of(PresentationBasic.ID, 1, nx.pingwheel.common.presentation.inventory.InventoryPresentation.ADAPTER_ID,
					nx.pingwheel.common.presentation.inventory.InventoryPresentation.INSTANCE.schema())));
			reset(1, fields);
			runtime.onInventoryPacket(InventoryS2CPacket.offer(7, new InventoryS2CPacket.Offer(5, 3, 5, 0)).stamp(100, 1));
			runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 100, 1, Set.of("entity_block", "block", "entity")));
		}
		void reset(long view, Set<String> fields) {
			runtime.onPresentationPacket(PresentationS2CPacket.reset(100, view, Map.of(
				"entity_block", Map.of(PresentationBasic.ID, fields), "block", Map.of(PresentationBasic.ID, fields), "entity", Map.of(PresentationBasic.ID, fields))));
		}
		void press(long time) { now = time; clock.value = time; runtime.onPress(time); }
		void release(long time) { now = time; clock.value = time; runtime.onRelease(); }
		void click(long time) { clock(time); assertTrue(runtime.onWheelClick(access.frame.window())); }
		/** Set the position a poll will return, without delivering a move callback. */
		void pointSystemCursor(SpatialController.@NotNull Viewport viewport, double x, double y) {
			access.cursor = new NativeSelectorInput.CursorRead(
				(viewport.centerX() + viewport.viewX() + x) * access.frame.windowWidth() / access.frame.projectionWidth(),
				(viewport.centerY() + viewport.viewY() + y) * access.frame.windowHeight() / access.frame.projectionHeight(), true, false);
		}
		void pointSystemChoice(@NotNull String id) {
			SpatialSelectorSession.@NotNull Snapshot snapshot = snapshot();
			SpatialController.@NotNull MenuView active = snapshot.radial().menus().getLast();
			SpatialController.@NotNull ChoiceView choice = active.choices().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
			double bearing = Math.toRadians(choice.startDegrees() + choice.spanDegrees() / 2);
			double distance = snapshot.settings().stroke() * 2;
			pointSystemCursor(snapshot.viewport(), active.origin().x() + Math.sin(bearing) * distance,
				active.origin().y() - Math.cos(bearing) * distance);
		}
		void clickChoice(@NotNull String choice, long time) { focus(choice, time); click(time); }
		void clickIntoList(long time) {
			clickChoice("content", time);
			@NotNull String list = menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory"))
				.findFirst().orElseThrow().id();
			clickChoice(list, time + 10);
			assertTrue(snapshot().inventory().open());
		}
		void frame(long time, boolean held) { now = time; clock.value = time; runtime.onRenderFrame(held); }
		void frames(long first, long through, boolean held) {
			for (long time = first; time <= through; time += 50) frame(time, held);
		}
		void tick(long time) { now = time; clock.value = time; runtime.onTick(); }
		void serverTime(ObservedServerClock serverClock, long gameTime) {
			serverClock.observeSample(access.world, gameTime);
			runtime.onObservedServerTime(serverClock);
		}
		/** Recording the paint handoff only, not exercising GuiGraphics/GPU. */
		void paint() {
			var snapshot = snapshot(); runtime.acknowledgeSelectorPaint(snapshot, snapshot.radial().menus().getLast().choices().stream()
				.map(SpatialController.ChoiceView::id).collect(java.util.stream.Collectors.toSet()));
		}
		SpatialSelectorSession.Snapshot snapshot() { return runtime.selectorSnapshot().orElseThrow(); }
		SpatialController.MenuView menu() { return snapshot().radial().menus().getLast(); }
		double rawX = 1000, rawY = 700;
		void prime() { access.mouseX = rawX; access.mouseY = rawY; runtime.onMouseMove(1, rawX, rawY); }
		void move(double dx, double dy, long time) {
			now = time; clock.value = time; rawX += dx * access.frame.windowWidth() / access.frame.guiWidth();
			rawY += dy * access.frame.windowHeight() / access.frame.guiHeight();
			access.mouseX = rawX; access.mouseY = rawY; runtime.onMouseMove(1, rawX, rawY);
		}
		void focus(String choiceId, long time) {
			var menu = menu(); var choice = menu.choices().stream().filter(value -> value.id().equals(choiceId)).findFirst().orElseThrow();
			double radians = Math.toRadians(choice.startDegrees() + choice.spanDegrees() / 2);
			var pointer = snapshot().radial().pointer(); double distance = snapshot().settings().stroke() * 2;
			move(menu.origin().x() + Math.sin(radians) * distance - pointer.x(), menu.origin().y() - Math.cos(radians) * distance - pointer.y(), time);
		}
		void enter(String choiceId, long time) {
			int depth = snapshot().radial().menus().size(); focus(choiceId, time); frame(time + snapshot().settings().dwellMillis(), true);
			assertEquals(depth + 1, snapshot().radial().menus().size());
		}
		void enterBack(String choiceId, long time) {
			int depth = snapshot().radial().menus().size(); focus(choiceId, time);
			frame(time + snapshot().settings().effectiveBackDwellMillis(), true);
			assertEquals(depth - 1, snapshot().radial().menus().size());
		}
		long request() { return sent.stream().filter(p -> p instanceof InventoryC2SPacket i && i.kind() == InventoryC2SPacket.Kind.OPEN)
			.map(p -> ((InventoryC2SPacket) p).requestId()).reduce((a, b) -> b).orElseThrow(); }
		void inventoryRows() {
			inventoryRows(List.of(new InventoryS2CPacket.Entry("opaque", "minecraft:stone", "Stone", null, 7, 1, false, null)));
		}
		void inventoryRows(int count) {
			inventoryRows(stoneRows(count));
		}
		void inventoryRows(@NotNull List<InventoryS2CPacket.@NotNull Entry> entries) {
			long request = request();
			runtime.onInventoryPacket(InventoryS2CPacket.opened(7, 100, 1, request, 3));
			runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, request, null, 9, 1, 1, 0, 1, true,
				InventoryS2CPacket.Status.READY, 0, entries).stamp(100, 1));
		}
		void inventoryUpdate(long time, long baseline, long stateRevision, long watermark,
			@NotNull List<InventoryS2CPacket.@NotNull Entry> entries) {
			now = time; clock.value = time;
			runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, request(), null,
				baseline, stateRevision, watermark, 0, 1, true, InventoryS2CPacket.Status.READY, 0, entries).stamp(100, 1));
		}
		void clock(long time) { now = time; clock.value = time; }
		void openList() {
			openListRows(List.of(new InventoryS2CPacket.Entry("opaque", "minecraft:stone", "Stone", null, 7, 1, false, null)));
			assertEquals("ITEM:opaque", snapshot().inventory().selectedKey());
		}
		void openList(int count) {
			openListRows(stoneRows(count));
			assertEquals("ITEM:row2", snapshot().inventory().selectedKey(), "the center of the five-row panel hits its third row");
		}
		void openListRows(@NotNull List<InventoryS2CPacket.@NotNull Entry> entries) {
			press(0);
			enterListAfterPress(entries);
		}
		void enterListAfterPress(@NotNull List<InventoryS2CPacket.@NotNull Entry> entries) {
			long start = now;
			inventoryRows(entries); frame(start + 250, true); prime(); enter("content", start + 260);
			@NotNull String list = menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
			enter(list, start + 460); assertTrue(snapshot().inventory().open());
		}
		double sensitivity() { return snapshot().settings().virtualPointerSensitivity().doubleValue(); }
		@NotNull SpatialInventoryLayout listPanel() {
			return access.listGeometry(access.selectorStyle).layout(snapshot().inventoryView());
		}
		@NotNull List<@NotNull PresentationC2SPacket> creates() { return sent.stream().filter(p -> p instanceof PresentationC2SPacket c && c.kind() == PresentationC2SPacket.Kind.CREATE).map(p -> (PresentationC2SPacket) p).toList(); }
		@NotNull List<@NotNull InventoryC2SPacket> selects() { return sent.stream().filter(p -> p instanceof InventoryC2SPacket c && c.kind() == InventoryC2SPacket.Kind.SELECT).map(p -> (InventoryC2SPacket) p).toList(); }
		void moveToListY(double y, long time) {
			move(0, (y - snapshot().radial().pointer().y()) / sensitivity(), time);
		}
		void pushToBottom(long time) {
			double center = listPanel().centerY();
			moveToListY(center + access.frame.guiHeight(), time);
			assertEquals(center + access.frame.guiHeight() / 2.0 - 1, snapshot().radial().pointer().y(), 1e-9);
		}
		void moveToPanel(double x, double y, long time) {
			double sensitivity = sensitivity();
			double pointerX = snapshot().radial().pointer().x();
			move((x - pointerX) / sensitivity, 0, time);
			moveToListY(y, time);
		}
		void scroll(double vertical, long time) {
			clock(time);
			assertTrue(runtime.onMouseScroll(1, 0, vertical));
		}
		void assertWindow(double expected) {
			SpatialSelectorSession.@NotNull Snapshot state = snapshot();
			assertEquals(expected, state.inventory().windowStart(), 1e-9, "logical window");
			assertEquals(expected, state.inventoryView().windowStart(), 1e-9, "paint window");
			assertEquals((int) Math.floor(expected), state.inventory().windowFirst());
			assertEquals((int) Math.floor(expected), state.inventoryView().windowFirst());
		}
		void assertInventoryExit(long request, @Nullable String key) {
			@NotNull @Unmodifiable List<@NotNull InventoryC2SPacket> closes = sent.stream()
				.filter((@NotNull IPacket p) -> p instanceof InventoryC2SPacket c && c.kind() == InventoryC2SPacket.Kind.CLOSE && c.requestId() == request)
				.map(InventoryC2SPacket.class::cast).toList();
			assertEquals(1, closes.size());
			assertEquals(key == null ? 0 : 1, selects().size());
			if (key != null) {
				@NotNull InventoryC2SPacket selected = selects().getFirst();
				assertEquals(request, selected.requestId());
				assertEquals(key, selected.entryKey());
				assertTrue(sent.indexOf(selected) < sent.indexOf(closes.getFirst()), "SELECT must precede CLOSE");
			}
			assertTrue(removals(this).isEmpty());
			assertEquals(0, inventory.stats().previewChannels());
			assertTrue(runtime.selectorSnapshot().isEmpty());
			assertEquals(PingInteractionPhase.IDLE, runtime.phase());
			assertTrue(access.grabbed, "normal close restores the mouse ownership it released");
		}
	}

	/** Keep the panel centered. At 2x with 30 rows, full depth moves two rows per 50 ms from the crossing. */
	private static @NotNull Fixture freeEdgeFixture() {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setInventoryEdgeScrollRate(BigDecimal.valueOf(2));
		settings.setReduceMotion(true);
		return new Fixture();
	}

	private static @NotNull Fixture systemCursorFixture() {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		settings.setUseSystemCursor(true);
		settings.setContentIntentEnabled(true);
		settings.setStroke(64);
		settings.setDeadzone(20);
		return freeEdgeFixture();
	}

	private static @NotNull Fixture openSystemCursorList() {
		@NotNull Fixture f = systemCursorFixture();
		f.press(0); f.inventoryRows(itemMenuRowsWithK2()); f.frame(250, true); f.paint(); f.release(255);
		f.pointSystemChoice("content"); f.click(260); f.frame(265, false); f.paint();
		@NotNull String list = f.menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory"))
			.findFirst().orElseThrow().id();
		f.pointSystemChoice(list); f.click(270);
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 700, true, false);
		f.frame(280, false);
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		f.pointSystemCursor(f.snapshot().viewport(), panel.centerX(), panel.centerY());
		f.frame(290, false); f.paint();
		assertEquals("ITEM:k2", f.snapshot().inventory().selectedKey());
		return f;
	}

	private static @NotNull Fixture openSystemCursorItemMenu() {
		@NotNull Fixture f = openSystemCursorList();
		SpatialInventoryLayout.@NotNull Button intent = f.listPanel().intentButton(SpatialInventoryLayout.ButtonSizes.DEFAULT, 2);
		f.pointSystemCursor(f.snapshot().viewport(), intent.centerX(), intent.centerY());
		NativeSelectorInput.@NotNull CursorRead position = java.util.Objects.requireNonNull(f.access.cursor);
		f.runtime.onMouseMove(1, position.x(), position.y());
		f.click(300); f.frame(310, false); f.paint();
		assertEquals("ITEM:k2", f.snapshot().inventoryView().retainedRowKey());
		return f;
	}

	private static @NotNull List<InventoryS2CPacket.@NotNull Entry> itemMenuRowsWithK2() {
		@NotNull List<InventoryS2CPacket.@NotNull Entry> rows = new ArrayList<>(stoneRows(30));
		rows.set(2, row("k2", 998));
		rows.set(3, row("k3", 997));
		return rows;
	}

	private static @NotNull List<InventoryS2CPacket.@NotNull Entry> itemMenuRowsWithoutK2() {
		@NotNull List<InventoryS2CPacket.@NotNull Entry> rows = new ArrayList<>(itemMenuRowsWithK2());
		rows.remove(2);
		return rows;
	}

	private static @NotNull Fixture openFreeK2ItemMenu(long time) {
		return openFreeK2ItemMenu(freeEdgeFixture(), time);
	}

	/** Opens the centered k2 row menu from its Forward side. */
	private static @NotNull Fixture openFreeK2ItemMenu(@NotNull Fixture f, long time) {
		f.openListRows(itemMenuRowsWithK2());
		assertEquals("ITEM:k2", f.snapshot().inventory().selectedKey());
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		double forward = f.snapshot().inventoryView().backLeft() ? 1 : -1;
		f.move(forward * (panel.width() / 2 + 1), 0, time);
		assertFalse(f.snapshot().inventoryView().selectedRowCommittable());
		f.move(forward * f.snapshot().settings().stroke(), 0, time + 10);
		assertTrue(f.snapshot().radial().menus().getLast().menuId().contains(":item:"));
		assertEquals("ITEM:k2", f.snapshot().inventoryView().retainedRowKey());
		return f;
	}

	/** Holds the item menu's Back at its row anchor before the Back dwell can complete. */
	private static void holdFreeItemMenuBack(@NotNull Fixture f, long time) {
		@NotNull SpatialController.MenuView item = f.menu();
		@NotNull String back = item.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow().id();
		SpatialController.@Nullable Point pointer = f.snapshot().radial().pointer();
		assertNotNull(pointer);
		f.move(item.parentOrigin().x() - pointer.x(), item.parentOrigin().y() - pointer.y(), time);
		assertEquals(back, f.menu().focusId(), "the pointer holds the item menu Back before the dwell completes");
		assertEquals("ITEM:k2", f.snapshot().inventoryView().retainedRowKey());
	}

	@Test void systemCursorWaitsForActualOpeningKeepsTheFrozenModeAndPollsAgainAtClick() throws ReflectiveOperationException {
		@NotNull Fixture f = systemCursorFixture();
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		f.access.pending = true;
		f.press(0); f.frame(250, true);
		assertFalse(f.access.systemCursor); assertTrue(f.access.grabbed); assertEquals(0, f.access.cursorReads);
		f.release(260); f.access.completions.getLast().run(); f.frame(300, false);
		assertEquals(1, f.creates().size()); assertEquals("attention", f.creates().getFirst().pingType());
		assertEquals(0, f.access.cursorReads);

		f.access.pending = false;
		f.press(500); settings.setUseSystemCursor(false);
		f.access.cursor = new NativeSelectorInput.CursorRead(800, 700, true, false);
		f.frame(750, true);
		assertTrue(f.access.systemCursor); assertTrue(f.access.selectorStyle.systemCursorActive());
		assertEquals("intent", f.menu().focusId(), "the opening frame reads the post-release cursor");
		assertEquals(1, f.access.cursorReads);
		f.release(760); f.frame(770, false);
		assertTrue(f.access.systemCursor); assertFalse(f.access.grabbed);
		assertEquals(1, f.inventory.stats().previewChannels());
		f.runtime.drawSelector(null); f.click(780);
		assertEquals(1, f.snapshot().radial().menus().size(), "an undrawn frame cannot admit a click");
		int reads = f.access.cursorReads;
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 500, true, false);
		f.runtime.onMouseMove(1, 1000, 500); f.runtime.onMouseCursorEntered();
		f.access.font = RecordingWheelGraphics::markerFont;
		f.runtime.drawSelector(new RecordingWheelGraphics());
		assertEquals("intent", f.menu().focusId());
		assertFalse(f.runtime.onWheelClick(2)); assertFalse(f.runtime.onMouseScroll(2, 0, -1));
		assertEquals(reads, f.access.cursorReads, "movement, snapshots, paint and foreign events must not poll");
		f.click(790);
		assertEquals(reads + 1, f.access.cursorReads);
		assertEquals(2, f.creates().size()); assertEquals("danger", f.creates().getLast().pingType());
		assertEquals(2, f.access.captures); assertTrue(f.access.grabbed); assertFalse(f.access.systemCursor);
		f.press(1100); f.frame(1350, true);
		assertFalse(f.access.systemCursor); assertFalse(f.access.selectorStyle.systemCursorActive());
		f.runtime.onMouseWindowFocusLost(1);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase(), "the system cursor callback is mode-specific");
		f.runtime.abort();
	}

	@Test void systemCursorShortcutOpensWithoutReplayingThePhysicalPath() {
		@NotNull Fixture f = systemCursorFixture();
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		f.press(0); f.move(-60, 0, 20); f.frame(74, true);
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase()); assertTrue(f.access.grabbed);
		f.frame(75, true);
		assertTrue(f.access.systemCursor);
		assertEquals(new SpatialController.Point(0, 0), f.snapshot().radial().pointer());
		assertNull(f.menu().focusId()); assertTrue(f.snapshot().radial().trail().isEmpty());
		f.paint(); f.click(80); f.release(85);
		assertTrue(f.creates().isEmpty()); assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		f.press(500); f.frame(575, true);
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase());
		f.release(580); assertEquals("attention", f.creates().getFirst().pingType());
	}

	@Test void systemCursorLeavePausesImmediatelyButOnlyFocusLossAbortsTheSession() {
		@NotNull Fixture f = systemCursorFixture();
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 500, true, false);
		f.press(0); f.frame(250, true); f.paint(); f.release(255);
		f.runtime.onMouseCursorBoundary(2, false); f.runtime.onMouseWindowFocusLost(2);
		assertEquals("danger", f.menu().focusId());
		f.runtime.onMouseCursorBoundary(1, false);
		assertNull(f.menu().focusId());
		f.click(260); f.scroll(-1, 270);
		assertTrue(f.creates().isEmpty()); assertTrue(f.access.systemCursor);
		f.runtime.onMouseCursorBoundary(1, true);
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 500, true, true);
		f.frame(280, false); f.click(290);
		assertNull(f.menu().focusId(), "a stale position is not a move after re-entry");
		f.runtime.onMouseMove(1, 1000, 500); f.frame(300, false);
		assertEquals("danger", f.menu().focusId());
		f.access.focus = false; f.access.nativeOwned = false; f.access.validFrame = false;
		f.runtime.onMouseWindowFocusLost(1);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase()); assertFalse(f.access.systemCursor);
		assertTrue(f.access.resets > 0); assertEquals(0, f.inventory.stats().previewChannels());
		f.access.focus = true; f.access.nativeOwned = true; f.access.validFrame = true;
		f.frame(310, false); assertFalse(f.runtime.onWheelClick(1));
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
	}

	@ParameterizedTest @CsvSource({"635, false", "636, false", "637, true"})
	void fractionalHudHeightKeepsClicksInsideAndOnTheDeadzoneFromUnpinging(int nativeY, boolean unping) {
		@NotNull Fixture f = systemCursorFixture();
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setDeadzone(24);
		f.access.frame = NativeSelectorInput.Frame.fromDisplay(1, 1920, 1077, 480, 270, 1920, 1077, 4, true, false, true).orElseThrow();
		// The layout center is y=135. The inclusive lower edge at y=159 is framebuffer pixel 636.
		f.access.cursor = new NativeSelectorInput.CursorRead(960, nativeY, true, false);
		f.press(0); f.frame(250, true); f.paint(); f.release(255);
		if (unping) assertEquals("cancel-marker", f.menu().focusId());
		else assertNull(f.menu().focusId());
		f.click(260);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertEquals(unping ? List.of(MARKER_A) : List.of(), removals(f));
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ValueSource(booleans = {true, false})
	void systemClicksWaitForPaintWhenResizeCrossesTheGuiScaleThreshold(boolean increaseScale) {
		@NotNull Fixture f = systemCursorFixture();
		NativeSelectorInput.@NotNull Frame scaleTwo = NativeSelectorInput.Frame.fromDisplay(
			1, 1280, 719, 640, 360, 1280, 719, 2, true, false, true).orElseThrow();
		NativeSelectorInput.@NotNull Frame scaleThree = NativeSelectorInput.Frame.fromDisplay(
			1, 1280, 720, 427, 240, 1280, 720, 3, true, false, true).orElseThrow();
		f.access.frame = increaseScale ? scaleTwo : scaleThree;
		// Mixing the new projection with the old center turns Reserved into Danger, or Intent into Unping.
		f.access.cursor = new NativeSelectorInput.CursorRead(increaseScale ? 960 : 426, 360, true, false);
		f.press(0); f.frame(250, true); f.paint(); f.release(255);
		assertEquals(increaseScale ? "reserved-ne" : "intent", f.menu().focusId());
		f.access.frame = increaseScale ? scaleThree : scaleTwo;
		if (increaseScale) f.runtime.onMouseDisplayResized(); // The inverse crossing precedes the notification.
		f.click(260);
		assertTrue(f.creates().isEmpty()); assertTrue(removals(f).isEmpty());
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		f.frame(270, false); f.runtime.drawSelector(null); f.click(275);
		assertTrue(f.creates().isEmpty()); assertTrue(removals(f).isEmpty());
		assertEquals(1, f.snapshot().radial().menus().size(), "an input frame alone cannot admit navigation");
		f.paint();
		if (increaseScale) {
			f.click(280);
			assertEquals("reserved-ne", f.menu().focusId());
			f.access.cursor = new NativeSelectorInput.CursorRead(426, 360, true, false);
		}
		f.click(290);
		assertEquals("intent", f.menu().entryChoiceId());
		f.runtime.abort();
	}

	@Test void sameWindowDisplayResizeReprojectsAndConfirmsAStationaryWaylandCursor() {
		@NotNull Fixture f = systemCursorFixture();
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 500, true, true);
		f.press(0); f.frame(250, true);
		assertNull(f.menu().focusId());
		f.runtime.onMouseMove(1, 1000, 500); f.frame(260, true); f.paint(); f.release(265);
		assertEquals(new SpatialController.Point(0, -100), f.snapshot().radial().pointer());
		assertEquals("danger", f.menu().focusId());
		int reads = f.access.cursorReads;
		f.access.frame = new NativeSelectorInput.Frame(1, 2000, 1400, 500, 350, true, false);
		f.runtime.onMouseDisplayResized();
		assertEquals(reads, f.access.cursorReads, "resize is neither a poll nor an input frame");
		f.frame(270, false); f.paint();
		assertEquals(new SpatialController.Point(0, -50), f.snapshot().radial().pointer());
		assertEquals("danger", f.menu().focusId());
		f.click(280);
		assertEquals(1, f.creates().size()); assertEquals("danger", f.creates().getFirst().pingType());
	}

	@ParameterizedTest @ValueSource(strings = {"window", "handoff", "capture", "reentry"})
	void displayNotificationCannotCarryWaylandFreshnessAcrossInputLoss(@NotNull String interruption) {
		@NotNull Fixture f = systemCursorFixture();
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 500, true, true);
		f.press(0); f.frame(250, true); f.runtime.onMouseMove(1, 1000, 500); f.frame(260, true); f.paint();
		assertEquals("danger", f.menu().focusId());
		NativeSelectorInput.@NotNull Frame original = f.access.frame;
		switch (interruption) {
			case "window" -> f.access.frame = new NativeSelectorInput.Frame(2, 2000, 1400, 500, 350, true, false);
			case "handoff" -> f.access.nativeOwned = false;
			case "capture" -> f.runtime.onVanillaMouseCaptureChanged(true);
			case "reentry" -> f.runtime.onMouseCursorBoundary(1, false);
			default -> fail(interruption);
		}
		f.runtime.onMouseDisplayResized();
		f.access.frame = original; f.access.nativeOwned = true;
		if (interruption.equals("reentry")) f.runtime.onMouseCursorBoundary(1, true);
		f.frame(270, true); f.paint(); f.click(280);
		assertNull(f.menu().focusId()); assertTrue(f.creates().isEmpty());
		f.runtime.onMouseMove(1, 1000, 500); f.click(290);
		assertEquals("danger", f.creates().getFirst().pingType());
	}

	@Test void invalidSystemMotionPausesTheOwnedSessionButNotAForeignWindow() {
		@NotNull Fixture f = systemCursorFixture();
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 500, true, true);
		f.press(0); f.frame(250, true); f.runtime.onMouseMove(1, 1000, 500); f.frame(260, true); f.paint();
		f.runtime.onMouseMove(2, Double.NaN, 500);
		assertEquals("danger", f.menu().focusId());
		f.runtime.onMouseMove(1, Double.NaN, 500);
		assertNull(f.menu().focusId(), "no frame or poll is needed to clear pointing");
		f.click(270); f.scroll(-1, 275);
		assertTrue(f.creates().isEmpty()); assertTrue(f.access.systemCursor);
		f.runtime.onMouseMove(1, 1000, 500); f.click(280);
		assertEquals("danger", f.creates().getFirst().pingType());
	}

	@Test void systemClickUsesThePaintedOffsetRatherThanAnUnpaintedPan() {
		@NotNull Fixture f = systemCursorFixture();
		f.press(0); f.frame(250, true); f.paint();
		f.pointSystemChoice("intent"); f.click(260); f.paint();
		SpatialController.@NotNull Viewport painted = f.snapshot().viewport();
		SpatialController.@NotNull Point origin = f.menu().origin();
		f.pointSystemCursor(painted, origin.x(), origin.y());
		f.frame(270, true);
		assertNotEquals(painted.viewX(), f.snapshot().viewport().viewX());
		f.click(280);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase(), "the displayed submenu center cancels");
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
	}

	@Test void escapePassesThroughBeforeOpeningAfterConfirmationAndForAnotherWindow() {
		@NotNull Fixture f = new Fixture();
		long window = f.access.frame.window();
		assertFalse(f.runtime.onWheelEscape(window));
		f.access.pending = true;
		f.press(0); f.frame(250, true);
		assertFalse(f.runtime.onWheelEscape(window), "capture is still pending");
		f.access.completions.getFirst().run();
		assertFalse(f.runtime.onWheelEscape(window), "a ready hold still needs an opening frame");

		f.frame(260, true); f.prime(); f.focus("danger", 270);
		assertFalse(f.runtime.onWheelEscape(window + 1));
		assertEquals("danger", f.menu().focusId());
		f.release(280);
		assertEquals(1, f.creates().size());
		assertEquals("danger", f.creates().getFirst().pingType());
		assertFalse(f.runtime.onWheelEscape(window));
	}

	@Test void escapeCancelsFocusedDangerAndOnlyAFreshPingCanActAgain() {
		@NotNull Fixture f = new Fixture();
		@NotNull ClaimedInputState<@NotNull String> claim = f.access.rawClaim;
		assertTrue(claim.tryArm("ping"));
		f.press(0); f.frame(250, true); f.prime(); f.focus("danger", 260);
		assertEquals("danger", f.menu().focusId());
		long request = f.request();
		assertTrue(f.runtime.onWheelEscape(f.access.frame.window()));
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertFalse(claim.tryArm("ping"), "the original Ping is still physically down");
		if (claim.observe("ping", false)) f.release(270);
		f.frame(280, false);
		f.assertInventoryExit(request, null);
		assertEquals(1, f.access.captures, "neither cancellation nor the old release starts a new capture");
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());

		f.access.snapshot = STONE;
		assertTrue(claim.tryArm("ping")); f.press(300);
		assertTrue(claim.observe("ping", false)); f.release(310);
		assertEquals(1, f.creates().size());
		assertEquals(STONE.target(), f.creates().getFirst().target());
		assertEquals("attention", f.creates().getFirst().pingType(), "the fresh tap must not inherit Danger");
	}

	@Test void mixedWheelFreezesEscapeAtCaptureStartAndUsesTheEditOnTheNextHold() {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		@NotNull Fixture f = new Fixture();
		long window = f.access.frame.window();
		f.access.pending = true;
		f.press(0);
		settings.setEscapeCancelsWheel(false);
		f.access.completions.getFirst().run();
		f.frame(250, true); f.prime(); f.focus("cancel-marker", 260);
		assertEquals("cancel-marker", f.menu().focusId());
		long request = f.request();
		assertTrue(f.runtime.onWheelEscape(window));
		f.assertInventoryExit(request, null);
		f.release(270);

		f.access.pending = false;
		f.press(500); f.frame(750, true); f.prime(); f.focus("cancel-marker", 760);
		assertFalse(f.runtime.onWheelEscape(window));
		settings.setEscapeCancelsWheel(true);
		assertFalse(f.runtime.onWheelEscape(window), "re-enabling Escape cannot change this hold");
		assertTrue(removals(f).isEmpty());
		f.release(770);
		assertEquals(List.of(MARKER_A), removals(f));
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ValueSource(booleans = {true, false})
	void escapeClosesTheReleasedClickOnlyWheelWithoutPollingTheSystemCursor(boolean validFrame) {
		@NotNull Fixture f = openSystemCursorList();
		long request = f.request();
		assertTrue(f.snapshot().inventoryView().selectedRowCommittable());
		int reads = f.access.cursorReads;
		f.access.cursor = null;
		f.access.validFrame = validFrame;
		assertTrue(f.runtime.onWheelEscape(f.access.frame.window()));
		assertEquals(reads, f.access.cursorReads);
		f.assertInventoryExit(request, null);
		assertFalse(f.access.systemCursor);
		assertFalse(f.runtime.onWheelClick(f.access.frame.window()));
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
	}

	@Test void latePreciseLocationCannotReviveTheWheelAfterEscape() {
		@NotNull Fixture f = new Fixture();
		f.press(0); f.frame(250, true); f.prime();
		long request = f.request();
		f.access.snapshot = TargetSnapshotFactory.location(DIMENSION, 1, 2, 3);
		f.access.distantPending = true;
		f.enter("precise", 260); f.focus("precise:location", 460);
		assertTrue(disabled(f, "precise:location"));
		// Build a successful reply for the pending ray without adding a scan to the runtime's recording.
		PreciseCaptureRefresh.@NotNull Outcome late = new Access().capturePrecise(f.access.liveRequests.getFirst()).location();
		assertTrue(late.candidate().isPresent());

		assertTrue(f.runtime.onWheelEscape(f.access.frame.window()));
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		f.access.distantCompletions.getFirst().accept(late);
		f.frame(470, true);
		f.assertInventoryExit(request, null);
		f.release(480);
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
	}

	@Test void onlyAnActuallyOpenClickEnabledWheelClaimsItsOwnWindowAndChecksConflictsOnce() {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		@NotNull Fixture f = new Fixture();
		f.press(0);
		settings.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		f.frame(250, true);
		assertFalse(f.runtime.onWheelClick(1), "the Ping-only setting was frozen at capture");
		f.release(260);
		f.access.pending = true;
		f.press(500); f.frame(750, true);
		assertFalse(f.runtime.onWheelClick(1), "the threshold is not an actual opening");
		f.release(760); f.access.completions.getLast().run(); f.frame(800, false);
		assertEquals(0, f.access.conflictChecks);
		assertEquals(1, f.creates().size());
		assertEquals("attention", f.creates().getFirst().pingType());

		f.access.pending = false;
		f.press(1100);
		settings.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
		f.frame(1350, true); f.frame(1360, true);
		assertEquals(1, f.access.conflictChecks);
		assertFalse(f.runtime.onWheelClick(2));
		f.access.nativeOwned = false;
		assertFalse(f.runtime.onWheelClick(1));
		f.access.nativeOwned = true; f.access.grabbed = true;
		assertFalse(f.runtime.onWheelClick(1));
		f.access.grabbed = false; f.access.validFrame = false;
		assertFalse(f.runtime.onWheelClick(1));
		f.access.validFrame = true;
		f.prime(); f.clickChoice("reserved-ne", 1370);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		f.clickChoice("danger", 1380);
		assertEquals(2, f.creates().size(), "the click confirms before Ping comes up");
		assertEquals("danger", f.creates().getLast().pingType());
		assertFalse(f.runtime.onWheelClick(1));
		f.release(1390); f.frame(1400, false);
		assertEquals(2, f.creates().size());
		assertEquals(1, f.access.conflictChecks);
	}

	@Test void mixedModeKeepsTheOpeningShortcutAndClicksNavigateButOnlyPingReleaseConfirms() {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		@NotNull SpatialSelectorSettings settings = config.getSpatialSelector();
		settings.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		settings.setSubmenuHoverEnabled(false);
		settings.setStroke(64); settings.setDeadzone(20);
		config.setGestureSkipHoldEnabled(true);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.move(-30, 0, 50); f.frame(75, true);
		assertEquals(1, f.access.conflictChecks);
		assertEquals("intent", f.menu().focusId());
		f.prime(); f.click(80);
		assertEquals(2, f.snapshot().radial().menus().size());
		f.click(81); // At the child origin: mixed mode consumes but does not abandon.
		f.clickChoice("intent:attention", 90);
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
		f.release(100);
		assertEquals(1, f.creates().size());
		assertEquals(CHEST.target(), f.creates().getFirst().target());
		assertEquals(1, f.access.conflictChecks);
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void freshPhysicalPingDownCancelsTheReleasedClickOnlyWheelWithoutRecapture(boolean compatibility) {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setLongPressCompatibilityMode(compatibility);
		config.getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.frame(250, true); f.prime(); f.focus("cancel-marker", 260);
		long request = f.request();
		f.release(270); f.frame(280, false);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		assertFalse(f.access.grabbed);
		f.press(290);
		f.assertInventoryExit(request, null);
		assertFalse(f.runtime.hasCompatibilityState());
		f.release(300); f.release(310); f.frame(320, false);
		assertTrue(f.creates().isEmpty()); assertTrue(removals(f).isEmpty());
		assertEquals(1, f.access.captures); assertEquals(1, f.access.cancellationSamples);
		f.press(330); f.release(340);
		assertEquals(1, f.creates().size());
		assertEquals("attention", f.creates().getFirst().pingType());
	}

	@Test void deadzoneClickAbandonsEvenWithAnUnpingLockAndAClaimedPhysicalPing() {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = new Fixture();
		assertTrue(f.access.rawClaim.tryArm("ping"));
		f.press(0); f.frame(250, true); f.click(260);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertFalse(f.access.rawClaim.tryArm("ping"), "a repeat of the original Ping cannot start another capture");
		if (f.access.rawClaim.observe("ping", false)) f.release(270);
		assertTrue(f.creates().isEmpty()); assertTrue(removals(f).isEmpty()); assertTrue(f.validations.isEmpty());
		assertTrue(f.access.rawClaim.tryArm("ping"));
		f.press(280); f.frame(530, true); f.prime(); f.release(540);
		f.clickChoice("cancel-marker", 550);
		assertEquals(List.of(MARKER_A), removals(f));
		assertEquals(2, f.access.conflictChecks);
	}

	@Test void clickConfirmsAHeldDangerCandidateOnItsOwnCaptureAndDiscardsRepeatRecognition() {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.release(10); f.access.snapshot = STONE;
		f.press(60); f.frame(310, true); f.prime();
		f.clickChoice("intent", 320); f.clickChoice("intent:attention", 330);
		f.release(340); f.release(350);
		assertEquals(2, f.creates().size());
		assertEquals(CHEST.target(), f.creates().getFirst().target());
		assertEquals(STONE.target(), f.creates().getLast().target());
		assertEquals("attention", f.creates().getLast().pingType());
		f.press(360); f.release(370);
		assertEquals(3, f.access.captures);
		assertEquals("attention", f.creates().getLast().pingType());
	}

	@ParameterizedTest @ValueSource(strings = {"focus", "screen", "world", "player"})
	void clickAfterLifecycleLossCannotCommitAReleasedWheel(@NotNull String boundary) {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.frame(250, true); f.prime(); f.release(260); f.focus("danger", 270);
		switch (boundary) {
			case "focus" -> f.access.focus = false;
			case "screen" -> f.access.screen = new Object();
			case "world" -> f.access.world = new Object();
			case "player" -> f.access.player = false;
			default -> fail(boundary);
		}
		assertFalse(f.runtime.onWheelClick(1));
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertEquals(boundary.equals("screen"), f.access.screenDisposal);
		assertEquals(0, f.inventory.stats().previewChannels());
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
	}

	@Test void onlyTheOuterClickCanNavigateOrCommitAcrossReentrantMeasurementAndValidation() {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.frame(250, true); f.prime(); f.focus("intent", 260);
		f.access.measuring = () -> {
			f.access.measuring = () -> {};
			f.runtime.onRelease(); // A click-only wheel has no Ping-release action, even in a nested callback.
			assertTrue(f.runtime.onWheelClick(1));
		};
		f.click(270);
		assertEquals(2, f.snapshot().radial().menus().size());
		f.validationHook = () -> {
			f.runtime.onRelease(); f.runtime.onPress(); f.runtime.onRenderFrame(false);
			f.runtime.onWheelClick(1);
		};
		f.clickChoice("intent:attention", 280);
		f.release(290);
		assertEquals(1, f.access.captures); assertEquals(1, f.validations.size());
		assertEquals(1, f.creates().size()); assertEquals(0, f.inventory.stats().previewChannels());
	}

	@Test void shortPressKeepsPressTargetAndRayDespiteCameraMoveAndOpensHeldPreviewOnlyOnce() {
		Fixture f = new Fixture(); f.press(0); CapturedRay pressRay = f.access.capturedRay;
		assertEquals(1, f.inventory.stats().previewChannels()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		f.access.ray = new CapturedRay(new WorldVector(30, 30, 30), new WorldVector(1, 0, 0)); f.access.snapshot = STONE;
		f.release(10); f.release(11); f.frame(500, false);
		assertEquals(CHEST.target(), f.creates().getFirst().target()); assertEquals(1, f.creates().size());
		assertEquals(pressRay, f.access.capturedRay); assertEquals(1, f.access.captures); assertTrue(removals(f).isEmpty());
		assertEquals(0, f.inventory.stats().previewChannels()); assertFalse(f.runtime.hasCompatibilityState());
	}

	@Test void gestureWaitsUntilExactMinimumFrameWithoutAnotherMoveAndKeepsPressTarget() {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture();
		var pressed = TargetSnapshotFactory.entity(DIMENSION, new UUID(9, 10), "minecraft:zombie");
		f.access.snapshot = pressed; f.press(0); var ray = f.access.capturedRay;
		f.move(0, -30, 10); f.frame(74, true);
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase()); assertTrue(f.access.grabbed);
		f.access.snapshot = STONE; f.access.ray = new CapturedRay(new WorldVector(10, 20, 30), new WorldVector(1, 0, 0));
		f.frame(75, true);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase()); assertFalse(f.access.grabbed);
		assertEquals(new SpatialController.Point(0, -30), f.snapshot().radial().pointer());
		assertEquals(2, f.snapshot().radial().trail().size());
		f.release(80);
		assertEquals(pressed.target(), f.creates().getFirst().target()); assertEquals(1, f.access.captures);
		assertEquals(ray, f.access.capturedRay);
	}

	@ParameterizedTest @ValueSource(ints = {24, 40})
	void gestureUsesStrictFrozenDeadzoneAndLateCrossingWhileOrdinaryHoldRemainsIndependent(int deadzone) {
		var config = ClientConfig.HANDLER.getConfig(); config.setGestureSkipHoldEnabled(true);
		var spatial = config.getSpatialSelector();
		spatial.setStroke(40); spatial.setDeadzone(deadzone);
		Fixture f = new Fixture(); f.press(0);
		spatial.setDeadzone(12); spatial.setGestureSkipHoldMillis(200);
		f.move(deadzone, 0, 10); f.frame(75, true);
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase(), "deadzone equality is not a gesture");
		f.move(0.5, 0, 90); assertTrue(f.runtime.selectorSnapshot().isEmpty(), "moves cannot fabricate a present frame");
		f.frame(90, true); assertEquals(new SpatialController.Point(deadzone + 0.5, 0), f.snapshot().radial().pointer());
		assertEquals(deadzone, f.snapshot().settings().deadzone());
		assertEquals(40, f.snapshot().settings().stroke());
		assertEquals(75, f.snapshot().settings().gestureSkipHoldMillis());
		f.runtime.abort(); f.press(100); f.frame(349, true); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		f.frame(350, true); assertTrue(f.runtime.selectorSnapshot().isPresent(), "ordinary threshold needs no gesture travel");
	}

	@Test void rawShortcutEligibilityIsIndependentOfTheMultiplierFrozenForReplayAndNativeMotion() {
		var config = ClientConfig.HANDLER.getConfig();
		var spatial = config.getSpatialSelector();
		BigDecimal previousSensitivity = spatial.snapshot().virtualPointerSensitivity();
		try {
			config.setGestureSkipHoldEnabled(true);
			spatial.setDeadzone(24);
			spatial.setVirtualPointerSensitivity(BigDecimal.valueOf(2));
			Fixture f = new Fixture();
			f.access.frame = new NativeSelectorInput.Frame(1, 4000, 2800, 1000, 700, true, true);
			f.press(0);
			f.move(0, -16, 10); // -64 native units: 16 raw GUI pixels, not 32, for opening.
			f.frame(75, true);
			assertTrue(f.runtime.selectorSnapshot().isEmpty(), "2x must not qualify a raw displacement below the deadzone");

			spatial.setVirtualPointerSensitivity(new BigDecimal("1.5"));
			f.move(0, -9, 76);
			f.frame(77, true);
			assertEquals(new SpatialController.Point(0, -50), f.snapshot().radial().pointer());
			@Unmodifiable List<SpatialController.Point> replayed = List.of(new SpatialController.Point(0, 0),
				new SpatialController.Point(0, -32), new SpatialController.Point(0, -50));
			assertEquals(replayed, f.snapshot().radial().trail(), "replay applies the press multiplier once to each GUI sample");
			f.frame(78, true);
			f.move(300, 100, 79);
			assertEquals(replayed, f.snapshot().radial().trail(), "neither another frame nor the native baseline adds travel");
			f.move(3, 2, 80);
			assertEquals(new SpatialController.Point(6, -46), f.snapshot().radial().pointer(), "live movement also uses the press multiplier once");

			spatial.setVirtualPointerSensitivity(new BigDecimal("0.5"));
			// Only the native-to-GUI conversion changes. The new baseline is not a movement sample.
			f.access.frame = new NativeSelectorInput.Frame(1, 2000, 1400, 1000, 700, true, false);
			f.move(100, 100, 81);
			assertEquals(new SpatialController.Point(6, -46), f.snapshot().radial().pointer());
			f.move(-2, 4, 82);
			assertEquals(new SpatialController.Point(2, -38), f.snapshot().radial().pointer());

			f.runtime.abort();
			f.press(400);
			f.move(0, -25, 410);
			f.frame(475, true);
			assertEquals(new SpatialController.Point(0, -12.5), f.snapshot().radial().pointer(),
				"the next hold opens on 25 raw GUI pixels even though the replay stays inside the deadzone at 0.5x");
			f.prime();
			for (int i = 0; i < 8; i++) f.move(0.5, 0.25, 480 + i);
			assertEquals(new SpatialController.Point(2, -11.5), f.snapshot().radial().pointer(),
				"fractional live samples must accumulate without per-sample rounding");
		} finally {
			spatial.setVirtualPointerSensitivity(previousSensitivity);
		}
	}

	@Test void returningToDeadzoneAndFastShortFlickBothKeepTheDefaultTap() {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		Fixture returned = new Fixture(); returned.press(0); returned.move(100, 0, 10); returned.move(-100, 0, 20); returned.frame(75, true);
		assertTrue(returned.runtime.selectorSnapshot().isEmpty()); returned.release(80); assertEquals(1, returned.creates().size());
		Fixture flick = new Fixture(); flick.press(0); flick.move(0, -100, 10); flick.release(20);
		flick.move(100, -100, 25); flick.frame(75, true);
		assertTrue(flick.runtime.selectorSnapshot().isEmpty()); assertEquals(1, flick.creates().size());
		flick.press(100); flick.frame(175, true);
		assertTrue(flick.runtime.selectorSnapshot().isEmpty(), "neither held nor post-release input leaks into the next press");
		flick.move(0, -30, 180); flick.frame(180, true);
		assertEquals(new SpatialController.Point(0, -30), flick.snapshot().radial().pointer());
		assertEquals(1, flick.creates().size());
	}

	@Test void fullPreOpenBufferReplaysExactly4096SamplesOnlyOnce() {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.press(0);
		for (int i = 0; i < 4095; i++) f.move(i % 2 == 0 ? 1 : -1, 0, 10);
		f.move(-1, -30, 10); f.frame(75, true);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		assertEquals(new SpatialController.Point(0, -30), f.snapshot().radial().pointer());
		assertEquals(4097, f.snapshot().radial().trailSequence(), "one seed plus every admitted sample, without compression");
		f.frame(76, true); assertEquals(4097, f.snapshot().radial().trailSequence(), "the next frame cannot replay the handoff");
		assertTrue(f.creates().isEmpty());
	}

	@Test void overflowPreservesTheOriginalCaptureTokenAndHoldTimerButOrdinaryOpeningStartsAtCenter() {
		var config = ClientConfig.HANDLER.getConfig(); config.setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.access.pending = true; f.press(100);
		var token = f.access.capturedToken; var ray = f.access.capturedRay;
		for (int i = 0; i < 4096; i++) f.move(i % 2 == 0 ? 1 : -1, 0, 110);
		f.move(0, -30, 110); f.frame(175, true);
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertTrue(f.creates().isEmpty()); assertTrue(f.errors.isEmpty()); assertEquals(1, f.access.captures);
		f.move(-100, 0, 180); f.access.completions.getFirst().run(); f.frame(349, true);
		assertTrue(f.runtime.selectorSnapshot().isEmpty(), "ready capture and later movement cannot revive the shortcut");
		assertTrue(f.creates().isEmpty()); assertTrue(f.access.grabbed);
		f.frame(350, true);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase(), "ordinary hold is still measured from the original press");
		assertEquals(token.sequence(), f.snapshot().contentFence().selectorSession());
		assertEquals(ray, f.access.capturedRay); assertEquals(1, f.access.captures);
		assertEquals(new SpatialController.Point(0, 0), f.snapshot().radial().pointer());
		assertEquals(List.of(new SpatialController.Point(0, 0)), f.snapshot().radial().trail());
		assertEquals(1, f.snapshot().radial().trailSequence(), "no recorded prefix or tail reaches the ordinary selector");
		assertTrue(config.isGestureSkipHoldEnabled(), "fallback is local to this hold, not a preference edit");
		f.move(1000, 1000, 360); assertEquals(new SpatialController.Point(0, 0), f.snapshot().radial().pointer());
		f.move(2, 3, 370); assertEquals(new SpatialController.Point(2, 3), f.snapshot().radial().pointer());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void overflowReleaseStillCreatesExactlyOneDefaultAndTheNextPressCanUseTheGesture(boolean pending) {
		var config = ClientConfig.HANDLER.getConfig(); config.setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.access.pending = pending; f.press(0);
		for (int i = 0; i < 4096; i++) f.move(i % 2 == 0 ? 1 : -1, 0, 10);
		f.move(0, -30, 10); f.frame(75, true);
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertTrue(f.creates().isEmpty());
		f.release(80); f.move(-100, -100, 90); f.frame(100, true);
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertEquals(pending ? 0 : 1, f.creates().size());
		if (pending) { f.access.completions.getFirst().run(); f.frame(110, false); }
		f.release(120); f.frame(130, false);
		assertEquals(1, f.creates().size()); assertEquals("attention", f.creates().getFirst().pingType());
		assertEquals(CHEST.target(), f.creates().getFirst().target()); assertEquals(1, f.access.captures);
		assertTrue(config.isGestureSkipHoldEnabled());
		f.access.pending = false; f.press(200); f.move(0, -30, 210); f.frame(275, true);
		assertEquals(new SpatialController.Point(0, -30), f.snapshot().radial().pointer());
		assertEquals(2, f.access.captures); assertEquals(1, f.creates().size());
	}

	@Test void disabledAndCompatibilityModesNeverAdmitTheGestureEvenForVirtualHolds() {
		Fixture disabled = new Fixture(); disabled.press(0); disabled.move(100, 0, 10); disabled.frame(100, true);
		assertTrue(disabled.runtime.selectorSnapshot().isEmpty()); disabled.runtime.abort();
		var config = ClientConfig.HANDLER.getConfig(); config.setGestureSkipHoldEnabled(true); config.setLongPressCompatibilityMode(true);
		// Even an unvalidated nested write cannot activate a compatibility baseline.
		config.getSpatialSelector().setGestureSkipHoldEnabled(true);
		Fixture compatible = new Fixture(); compatible.press(0); compatible.move(100, 0, 10); compatible.frame(100, true);
		assertTrue(compatible.runtime.selectorSnapshot().isEmpty()); compatible.release(110);
		compatible.press(120); compatible.release(121); compatible.move(100, 0, 130); compatible.frame(200, false);
		assertTrue(compatible.runtime.selectorSnapshot().isEmpty()); assertEquals(1, compatible.creates().size());
		compatible.runtime.abort();
	}

	@Test void captureAndValidHeldViewportStillGateGestureOpeningAndReleaseAlwaysWins() {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); f.move(0, -30, 10); f.frame(75, true);
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); f.access.completions.getFirst().run();
		f.access.validFrame = false; f.frame(80, true); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		f.access.validFrame = true; f.frame(90, true); assertEquals(new SpatialController.Point(0, -30), f.snapshot().radial().pointer());
		Fixture released = new Fixture(); released.access.pending = true; released.press(0); released.move(0, -30, 10);
		released.frame(75, true); released.release(80); released.access.completions.getFirst().run(); released.frame(90, true);
		assertTrue(released.runtime.selectorSnapshot().isEmpty()); released.frame(100, false);
		assertEquals(1, released.creates().size());
	}

	@Test void preOpenTrajectoryPaysStrokeAndTurnInOrderOnceAndNativeHandoffAddsNoJump() {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setGestureAwarenessEnabled(true);
		Fixture f = new Fixture(); f.press(0); f.move(-100, 0, 10); f.move(0, -20, 60); f.frame(75, true);
		assertEquals(2, f.snapshot().radial().menus().size(), "a pre-open right-angle turn enters Intent, not just its final bearing");
		assertEquals("intent", f.snapshot().radial().menus().getLast().entryChoiceId());
		assertEquals(new SpatialController.Point(-100, 0), f.menu().origin());
		var before = f.snapshot().radial().pointer(); var trail = f.snapshot().radial().trail();
		f.frame(76, true); assertEquals(before, f.snapshot().radial().pointer()); assertEquals(trail, f.snapshot().radial().trail());
		f.move(1000, 1000, 80); assertEquals(before, f.snapshot().radial().pointer(), "first owned callback primes after the native reset");
		f.move(2, 3, 90); assertEquals(new SpatialController.Point(before.x() + 2, before.y() + 3), f.snapshot().radial().pointer());
		f.access.nativeOwned = false; f.move(1000, 1000, 100); before = f.snapshot().radial().pointer();
		f.access.nativeOwned = true; f.move(1000, 1000, 110); assertEquals(before, f.snapshot().radial().pointer());
		f.move(1, 2, 120); assertEquals(new SpatialController.Point(before.x() + 1, before.y() + 2), f.snapshot().radial().pointer());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void replayedInventoryStrokeSurvivesFirstNativeCaptureButNotALaterBaselineLoss(boolean interrupted) {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setGestureSkipHoldEnabled(true);
		@NotNull SpatialSelectorSettings settings = config.getSpatialSelector();
		settings.setGestureAwarenessEnabled(true);
		settings.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		settings.setContentIntentEnabled(true);
		settings.setStroke(64);
		settings.setDeadzone(24);
		@NotNull Fixture f = new Fixture();
		f.press(0);
		f.inventoryRows();
		f.move(60, -60, 10);
		f.move(180, 60, 50); // Turn into Details.
		f.move(0, 10, 90); // Turn into the list at (240, 0).
		f.move(174, 0, 100); // Half of the 220-wide panel plus the complete Forward stroke.
		f.frame(110, true);
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		assertEquals(new SpatialController.DwellWindow("pingforit.spatial.intent", 100, FIXTURE_DWELL_MILLIS),
			f.snapshot().inventoryView().mapping().intentDwell());
		f.prime();
		if (interrupted) {
			f.runtime.rePrimeSelectorInput();
			f.prime();
		}
		f.move(0, 12, 150);
		if (interrupted) {
			assertTrue(f.menu().menuId().endsWith(":inventory"), "a lost native baseline discards the physical corner");
		} else {
			assertEquals("ITEM:opaque", f.snapshot().inventoryView().retainedRowKey());
			SpatialController.@NotNull Point origin = f.menu().origin();
			assertEquals(new SpatialController.Point(origin.x(), origin.y() + 12), f.snapshot().radial().pointer());
		}
	}

	@Test void disabledGestureAwarenessDefersTheSamePreOpenTurnToDwell() {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.press(0); f.move(-100, 0, 10); f.move(0, -20, 60); f.frame(75, true);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase(), "the shortcut still opens the root wheel early");
		assertEquals(1, f.snapshot().radial().menus().size(), "a qualified turn cannot bypass dwell while the mode is disabled");
		assertEquals("intent", f.snapshot().radial().focusId());
		assertEquals(new SpatialController.Point(-100, -20), f.snapshot().radial().pointer(),
			"the whole pre-open trajectory still reaches the selector");
		f.frame(239, true);
		assertEquals(1, f.snapshot().radial().menus().size(), "the last replayed sample still owns the dwell window");
		f.frame(240, true);
		assertEquals(2, f.snapshot().radial().menus().size(), "ordinary dwell still enters the focused branch");
		assertEquals("intent", f.menu().entryChoiceId());
		assertEquals(new SpatialController.Point(-100, -20), f.menu().origin(), "dwell enters at the pointer, not the old turn corner");
	}

	@Test void preOpenStrokeStillPaysDwellAfterOpeningInsteadOfOnlySeedingTheFinalPointer() {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.press(0); f.move(-100, 0, 10); f.frame(75, true);
		assertEquals(1, f.snapshot().radial().menus().size());
		assertEquals(List.of(new SpatialController.Point(0, 0), new SpatialController.Point(-100, 0)), f.snapshot().radial().trail());
		f.frame(189, true); assertEquals(1, f.snapshot().radial().menus().size());
		f.frame(190, true); assertEquals(2, f.snapshot().radial().menus().size());
		assertEquals("intent", f.menu().entryChoiceId());
	}

	@Test void frameObservedReleaseAndMidHoldCompatibilityEnableDiscardThePendingGesture() {
		var config = ClientConfig.HANDLER.getConfig(); config.setGestureSkipHoldEnabled(true);
		Fixture released = new Fixture(); released.access.pending = true; released.press(0); released.move(0, -100, 10);
		released.frame(50, false); released.access.completions.getFirst().run(); released.frame(75, true);
		assertTrue(released.runtime.selectorSnapshot().isEmpty()); released.frame(80, false); assertEquals(1, released.creates().size());
		Fixture compatible = new Fixture(); compatible.press(0); compatible.move(0, -100, 10);
		config.setLongPressCompatibilityMode(true); compatible.frame(75, true);
		assertTrue(compatible.runtime.selectorSnapshot().isEmpty()); compatible.frame(250, true);
		assertEquals(new SpatialController.Point(0, 0), compatible.snapshot().radial().pointer(), "compatibility discarded the pre-open path");
		compatible.runtime.abort();
	}

	@ParameterizedTest @ValueSource(strings = {"reset", "screen", "focus", "level", "dimension"})
	void abortedGestureAndOldCaptureCannotLeakIntoANewHold(String reason) {
		ClientConfig.HANDLER.getConfig().setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); f.move(0, -100, 10);
		var late = f.access.completions.getFirst();
		switch (reason) {
			case "reset" -> f.runtime.abort();
			case "screen" -> { f.access.screen = new Object(); f.frame(20, true); f.access.screen = null; f.frame(21, false); }
			case "focus" -> { f.access.focus = false; f.frame(20, true); f.access.focus = true; }
			case "level" -> { f.access.world = new Object(); f.frame(20, true); }
			case "dimension" -> { f.access.dimension = "minecraft:the_nether"; f.frame(20, true); }
			default -> throw new AssertionError();
		}
		f.access.pending = false; f.press(100); late.run(); f.frame(175, true);
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertTrue(f.creates().isEmpty());
		f.move(0, -30, 180); f.frame(180, true);
		assertEquals(new SpatialController.Point(0, -30), f.snapshot().radial().pointer());
	}

	@Test void clientLevelChangeEntryUpdatesTheObservedWorldBeforeTheNextFrame() {
		Fixture f = new Fixture();
		f.tick(0);
		f.access.world = new Object();
		int beforeObservation = f.access.resets;
		f.runtime.onClientLevelChanged();
		assertTrue(f.access.resets > beforeObservation, "the replacement aborts through the existing lifecycle observation");
		int afterObservation = f.access.resets;
		f.tick(10);
		assertEquals(afterObservation, f.access.resets, "the same replacement is not re-observed");
		f.access.world = new Object();
		f.tick(20);
		assertTrue(f.access.resets > afterObservation, "ordinary tick observation still detects the next replacement");
	}

	@Test void resizeWithoutCallbackRecomputesFocusBeforeImmediateRelease() {
		Fixture f = new Fixture();
		f.access.snapshot = TargetSnapshotFactory.entity(DIMENSION, new UUID(9, 10), "minecraft:zombie");
		f.press(0); f.frame(250, true); f.prime(); f.move(200, -200, 260);
		assertEquals("content", f.snapshot().radial().focusId());
		f.access.frame = new NativeSelectorInput.Frame(1, 2000, 1400, 100, 700, true, false);
		// Do not read a snapshot, deliver a move, or paint after the resize.
		f.release(270);
		assertEquals(1, f.creates().size());
		assertEquals("danger", f.creates().getFirst().pingType(), "the confined x=49,y=-200 focuses Up, not the old diagonal");
		assertEquals(f.access.snapshot.target(), f.creates().getFirst().target());
	}

	@Test void nativeRawBaselineContinuesAcrossSaturationAndReversalIsImmediate() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime();
		f.move(10000, -10000, 260);
		assertEquals(new SpatialController.Point(499, -350), f.snapshot().radial().pointer());
		var trail = f.snapshot().radial().trail();
		f.move(10000, -10000, 270);
		assertEquals(trail, f.snapshot().radial().trail());
		f.move(-1, 2, 280);
		assertEquals(new SpatialController.Point(498, -348), f.snapshot().radial().pointer());
		assertEquals(trail.size() + 1, f.snapshot().radial().trail().size());
	}
	@Test void pendingReleaseCompletionCannotOpenMenuOrStartHeldPreview() {
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); f.release(300); f.frame(400, false);
		assertTrue(f.creates().isEmpty()); assertEquals(0, f.inventory.stats().previewChannels());
		f.access.completions.getFirst().run(); f.frame(500, false); f.frame(600, false);
		assertEquals(1, f.creates().size()); assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertEquals(0, f.inventory.stats().previewChannels());
	}
	@Test void elapsedThresholdWithoutPresentIsStillExactlyOneDefaultCreate() {
		Fixture f = new Fixture(); f.press(0); f.release(800);
		assertEquals(1, f.creates().size()); assertEquals("attention", f.creates().getFirst().pingType());
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertEquals(1, f.access.captures);
	}
	@ParameterizedTest @ValueSource(strings = {"reset", "screen", "focus", "level", "dimension", "disconnect"})
	void abortInvalidatesLateCaptureAndSyntheticRelease(String reason) {
		Fixture f = new Fixture(); f.access.pending = true; f.press(0);
		switch (reason) {
			case "reset" -> f.runtime.abort();
			case "screen" -> { f.runtime.abortForScreenTransition(); f.access.screen = new Object(); }
			case "focus" -> { f.access.focus = false; f.frame(20, true); }
			case "level" -> { f.access.world = new Object(); f.frame(20, true); }
			case "dimension" -> { f.access.dimension = "minecraft:the_nether"; f.frame(20, true); }
			case "disconnect" -> f.runtime.close();
			default -> throw new AssertionError();
		}
		f.release(21); f.access.completions.getFirst().run(); f.frame(400, false);
		assertTrue(f.creates().isEmpty()); assertTrue(f.selects().isEmpty()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase()); assertEquals(0, f.inventory.stats().previewChannels());
		assertTrue(f.access.resets > 0);
	}
	@Test void centerAbandonsEvenWithAnEligibleUnpingCandidate() {
		Fixture f = new Fixture();
		f.press(0); f.frame(250, true); f.release(260);
		assertTrue(f.creates().isEmpty()); assertTrue(removals(f).isEmpty());
		assertEquals(0, f.inventory.stats().previewChannels());
	}

	@ParameterizedTest @ValueSource(strings = {"ready", "pending-capture", "invalid-viewport"})
	void unpingKeepsTheMarkerThatWasInTheConeAtPhysicalPress(String openingGate) {
		Fixture f = new Fixture();
		f.access.pending = openingGate.equals("pending-capture");
		f.access.validFrame = !openingGate.equals("invalid-viewport");
		f.access.candidates = List.of(ownCandidate(MARKER_B, 0, 0, -2), forwardMarker(MARKER_A));
		f.runtime.onPresentationPacket(markerCreated(MARKER_A, OWNER, CHEST, "entity_block"));
		f.runtime.onPresentationPacket(markerCreated(MARKER_B, OWNER, STONE, "block"));
		f.press(0);
		assertTrue(removals(f).isEmpty(), "the down edge only locks the candidate");
		assertTrue(f.runtime.store().marker(MARKER_A).isPresent());

		f.access.candidates = List.of(ownCandidate(MARKER_A, 0, 0, -2), forwardMarker(MARKER_B));
		f.access.ray = SIDE_RAY;
		f.frame(250, true);
		if (!openingGate.equals("ready")) {
			assertTrue(f.runtime.selectorSnapshot().isEmpty(), "the held frame cannot open before " + openingGate + " clears");
			if (f.access.pending) f.access.completions.getFirst().run();
			f.access.validFrame = true;
			f.frame(260, true);
		}
		f.prime(); f.focus("cancel-marker", 270);
		assertTrue(removals(f).isEmpty(), "neither opening nor focusing Unping commits it");
		assertTrue(f.runtime.store().marker(MARKER_A).isPresent());
		f.release(280); f.release(281);
		assertEquals(List.of(MARKER_A), removals(f));
		assertTrue(f.runtime.store().marker(MARKER_A).orElseThrow().isSynchronized(), "a REMOVE is not authoritative removal");
		assertTrue(f.runtime.store().marker(MARKER_B).isPresent());
		assertTrue(f.creates().isEmpty()); assertEquals(0, f.inventory.stats().previewChannels());
	}

	@Test void anEmptyUnpingLockDoesNotAcquireAMarkerThatAppearsBeforeRelease() {
		Fixture f = new Fixture();
		f.access.candidates = List.of();
		f.press(0);
		f.runtime.onPresentationPacket(markerCreated(MARKER_B, OWNER, STONE, "block"));
		f.access.candidates = List.of(forwardMarker(MARKER_B));
		f.frame(250, true); f.prime(); f.focus("cancel-marker", 260); f.release(270);
		assertTrue(removals(f).isEmpty()); assertTrue(f.creates().isEmpty());
		assertTrue(f.runtime.store().marker(MARKER_B).isPresent());
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}

	@Test void anAuthoritativelyRemovedLockDoesNotFallBackToAnotherOwnMarker() {
		Fixture f = new Fixture();
		f.runtime.onPresentationPacket(markerCreated(MARKER_A, OWNER, CHEST, "entity_block"));
		f.runtime.onPresentationPacket(markerCreated(MARKER_B, OWNER, STONE, "block"));
		f.press(0); f.frame(250, true); f.prime(); f.focus("cancel-marker", 260);
		f.runtime.onPresentationPacket(PresentationS2CPacket.removed(100, 1, MARKER_A, MarkerRemovalReason.CANCELLED));
		assertTrue(f.runtime.store().marker(MARKER_A).isEmpty());
		f.access.candidates = List.of(forwardMarker(MARKER_B));
		f.release(270);
		assertTrue(removals(f).isEmpty(), "a tombstoned A cannot be requested again or treated as permission to remove B");
		assertTrue(f.runtime.store().marker(MARKER_B).isPresent());
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void abandonedGestureCannotLendItsUnpingLockToTheNextPress(boolean explicitAbort) {
		Fixture f = new Fixture();
		f.access.pending = true;
		f.press(0);
		Runnable oldCapture = f.access.completions.getFirst();
		if (explicitAbort) f.runtime.abort();
		f.release(10);

		// This fresh press is outside the Danger window and owns an empty lock.
		f.access.candidates = List.of();
		f.access.pending = false;
		f.press(300); f.frame(550, true);
		oldCapture.run();
		f.access.candidates = List.of(forwardMarker(MARKER_B));
		f.prime(); f.focus("cancel-marker", 560); f.release(570);
		assertTrue(removals(f).isEmpty(), "neither the old lock nor a newly eligible candidate can be consumed");
		assertTrue(f.creates().isEmpty());
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}
	@ParameterizedTest @ValueSource(booleans = {false, true})
	void cancellationBeforeResetIsDroppedAndNeverReplayedWhenReady(boolean offered) {
		Fixture f = new Fixture(new ClientRateLimitPolicy(1, 1000), false);
		if (offered) {
			f.presentation.tick(true);
			f.runtime.onPresentationPacket(PresentationS2CPacket.offer(100,
				Map.of(PresentationBasic.ID, PresentationBasic.fields()), Map.of(PresentationBasic.ID, 1)));
		}
		f.press(0); f.frame(250, true); f.prime(); f.focus("cancel-marker", 260); f.release(270);
		assertTrue(removals(f).isEmpty());
		f.negotiate(Set.of(PresentationBasic.NAME));
		assertTrue(f.presentation.ready());
		assertTrue(removals(f).isEmpty(), "RESET must not replay a discarded cancellation");
		f.runtime.onPresentationPacket(markerCreated(MARKER_A, OWNER, CHEST, "entity_block"));
		f.press(300); f.frame(550, true); f.prime(); f.focus("cancel-marker", 560); f.release(570);
		assertEquals(List.of(MARKER_A), removals(f));
		f.press(600); f.release(610);
		assertEquals(1, f.creates().size(), "neither an unready nor a ready cancellation consumes the sole create allowance");
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void expiredOwnUnpingClearsOnlyTheLockedMarkerAndKeepsItsTombstone(boolean expiredAtPress) {
		Fixture f = new Fixture();
		MarkerId own = MARKER_A;
		MarkerId other = MARKER_B;
		TargetKey key = TargetKey.from(CHEST.target());
		TargetKey otherKey = TargetKey.from(STONE.target());
		PresentationS2CPacket ownCreate = markerCreated(own, OWNER, CHEST, "entity_block");
		f.runtime.onPresentationPacket(ownCreate);
		f.runtime.onPresentationPacket(markerCreated(other, OWNER, STONE, "block"));
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(own)));
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, otherKey, Optional.of(other)));
		Runnable expireOwn = () -> {
			f.runtime.onPresentationPacket(expired(own));
			f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.empty()));
		};
		if (expiredAtPress) expireOwn.run();
		f.access.candidates = List.of(forwardMarker(own), ownCandidate(other, 0, 0, -2));
		f.press(0);
		assertTrue(f.runtime.store().marker(own).isPresent(), "press must not dismiss even an already expired visual");
		assertTrue(removals(f).isEmpty());
		f.access.candidates = List.of(ownCandidate(own, 0, 0, -2), forwardMarker(other));
		f.frame(250, true); f.prime(); f.focus("cancel-marker", 260);
		if (!expiredAtPress) expireOwn.run();
		assertTrue(f.runtime.store().marker(own).orElseThrow().isStale());
		assertEquals(own, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id());
		assertTrue(f.runtime.nameStore().find(own).isPresent());

		f.release(270);
		assertTrue(removals(f).isEmpty());
		assertTrue(f.creates().isEmpty());
		assertTrue(f.runtime.store().marker(own).isEmpty());
		assertTrue(f.runtime.store().isAuthoritativelyRemoved(own));
		assertTrue(f.runtime.nameStore().find(own).isEmpty());
		assertTrue(f.presentation.markerGrant(own).isEmpty());
		assertEquals(Set.of(otherKey), f.runtime.store().outlineWinnersInDimension(DIMENSION).keySet());
		assertTrue(f.runtime.store().marker(other).orElseThrow().isSynchronized());
		assertTrue(f.runtime.nameStore().find(other).isPresent());
		f.runtime.onPresentationPacket(ownCreate);
		assertTrue(f.runtime.store().marker(own).isEmpty(), "delayed creation must not undo local dismissal");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void oneActiveUnpingHandlesEitherOrderOfExpiryAndNotFound(boolean rejectionFirst) {
		Fixture f = new Fixture();
		MarkerId id = MARKER_A;
		f.runtime.onPresentationPacket(markerCreated(id, OWNER, CHEST, "entity_block"));
		PresentationS2CPacket notFound = PresentationS2CPacket.rejected(100, 1, id.value(), MarkerRequestKind.REMOVE, MarkerRejectReason.NOT_FOUND);
		// Deliver during transport to verify that correlation is registered before
		// the sender runs, not after it returns.
		f.removeSendHook = () -> {
			if (rejectionFirst) {
				f.runtime.onPresentationPacket(notFound);
				assertTrue(f.runtime.store().marker(id).orElseThrow().isSynchronized(), "NOT_FOUND alone is not an expiry receipt");
				f.runtime.onPresentationPacket(expired(id));
			} else {
				f.runtime.onPresentationPacket(expired(id));
				f.runtime.onPresentationPacket(notFound);
			}
		};
		unping(f);
		assertEquals(List.of(id), removals(f));
		assertTrue(f.runtime.store().marker(id).isEmpty());
		assertTrue(f.presentation.markerGrant(id).isEmpty());
		assertTrue(f.errors.isEmpty());
	}

	@Test
	void fallbackStaleOwnUnpingSendsOneRemoveWithoutDismissingTheVisual() {
		Fixture f = new Fixture(ClientRateLimitPolicy.DEFAULT, true, localStore(0L, 100L));
		MarkerId id = MARKER_A;
		f.runtime.onPresentationPacket(markerCreated(100, 1, 1L, id, OWNER, CHEST, "entity_block", 1L));
		f.tick(0L);
		var stale = f.runtime.store().marker(id).orElseThrow();
		assertTrue(stale.isStale());
		assertFalse(f.runtime.store().isAuthoritativelyRemoved(id));

		unping(f);
		assertEquals(List.of(id), removals(f));
		assertEquals(List.of(stale), f.runtime.store().renderMarkers(), "the local visual waits for authoritative removal");

		f.runtime.onPresentationPacket(PresentationS2CPacket.removed(100, 1, id, MarkerRemovalReason.CANCELLED));
		assertTrue(f.runtime.store().marker(id).isEmpty());
		assertEquals(List.of(id), removals(f));
	}

	@Test
	void removeDenialOrDifferentStoredOwnerDoesNotDismissAnExpiredRecord() {
		MarkerId id = MARKER_A;
		Fixture denied = new Fixture();
		denied.runtime.onPresentationPacket(markerCreated(id, OWNER, CHEST, "entity_block"));
		unping(denied);
		denied.runtime.onPresentationPacket(PresentationS2CPacket.rejected(100, 1, id.value(), MarkerRequestKind.REMOVE, MarkerRejectReason.NOT_OWNER));
		denied.runtime.onPresentationPacket(expired(id));
		assertEquals(List.of(id), removals(denied));
		assertTrue(denied.runtime.store().marker(id).orElseThrow().isStale());

		Fixture mismatch = new Fixture();
		mismatch.runtime.onPresentationPacket(markerCreated(id, new UUID(3, 4), CHEST, "entity_block"));
		mismatch.runtime.onPresentationPacket(expired(id));
		// The fake candidate port names the marker as own; the applied record must
		// independently agree before any destructive local action.
		unping(mismatch);
		assertTrue(removals(mismatch).isEmpty());
		assertTrue(mismatch.runtime.store().marker(id).orElseThrow().isStale());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void acceptedPolicyResetRetiresAssignmentsButKeepsLastWinnerAcrossEitherExpiryOrder(boolean expiryBeforeReset) {
		Fixture f = new Fixture();
		MarkerId id = new MarkerId(42);
		MarkerId replacement = new MarkerId(43);
		TargetKey key = TargetKey.from(CHEST.target());
		f.runtime.onPresentationPacket(markerCreated(id, OWNER, CHEST, "entity_block"));
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(id)));
		if (expiryBeforeReset) {
			f.runtime.onPresentationPacket(expired(id));
			f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.empty()));
		}
		assertEquals(id, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id());

		f.reset(2, Set.of(PresentationBasic.NAME));
		// Old-view assignment and hard removal can neither replace the history nor mutate the record.
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(replacement)));
		f.runtime.onPresentationPacket(PresentationS2CPacket.removed(100, 1, id, MarkerRemovalReason.CANCELLED));
		if (!expiryBeforeReset) {
			assertTrue(f.runtime.store().outlineWinnersInDimension(DIMENSION).isEmpty(),
				"an old current assignment is retired even without an empty winner packet");
			assertTrue(f.runtime.store().marker(id).orElseThrow().isSynchronized());
			f.runtime.onPresentationPacket(PresentationS2CPacket.removed(100, 2, id, MarkerRemovalReason.EXPIRED));
			assertEquals(id, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id());
			f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 2, key, Optional.empty()));
		}
		assertEquals(id, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id());
		assertEquals(id, f.runtime.store().hudRenderMarkers().getFirst().id());
		assertTrue(f.runtime.nameStore().find(id).isPresent());

		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 2, key, Optional.of(replacement)));
		assertTrue(f.runtime.store().outlineWinnersInDimension(DIMENSION).isEmpty(), "a new assignment suppresses the old tail while its snapshot is pending");
		f.runtime.onPresentationPacket(markerCreated(100, 2, replacement, OWNER, CHEST, "entity_block"));
		assertEquals(replacement, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id());
	}

	@Test
	void policyResetDropsAnOldAssignmentWithoutAMatchingLocalRecord() {
		Fixture f = new Fixture();
		MarkerId pending = new MarkerId(42);
		TargetKey key = TargetKey.from(CHEST.target());
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(pending)));
		f.reset(2, Set.of(PresentationBasic.NAME));
		f.runtime.onPresentationPacket(markerCreated(100, 2, pending, OWNER, CHEST, "entity_block"));
		f.runtime.onPresentationPacket(PresentationS2CPacket.removed(100, 2, pending, MarkerRemovalReason.EXPIRED));
		assertTrue(f.runtime.store().marker(pending).orElseThrow().isStale());
		assertTrue(f.runtime.store().outlineWinnersInDimension(DIMENSION).isEmpty());
	}

	@Test
	void sessionCloseAndNewEpochDiscardOutlineHistoryAndRemovalEvidence() {
		Fixture f = new Fixture();
		MarkerId id = new MarkerId(42);
		TargetKey key = TargetKey.from(CHEST.target());
		f.runtime.onPresentationPacket(markerCreated(id, OWNER, CHEST, "entity_block"));
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(id)));
		f.runtime.onPresentationPacket(expired(id));
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.empty()));
		assertEquals(id, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id());

		f.runtime.close();
		assertTrue(f.runtime.store().marker(id).isEmpty());
		assertFalse(f.runtime.store().isAuthoritativelyRemoved(id));
		assertTrue(f.runtime.store().outlineWinnersInDimension(DIMENSION).isEmpty());
		f.presentation.tick(true);
		f.runtime.onPresentationPacket(PresentationS2CPacket.offer(101,
			Map.of(PresentationBasic.ID, PresentationBasic.fields()), Map.of(PresentationBasic.ID, 1)));
		f.runtime.onPresentationPacket(PresentationS2CPacket.reset(101, 1, Map.of()));
		assertTrue(f.presentation.ready());
		f.runtime.onPresentationPacket(markerCreated(101, 1, id, OWNER, CHEST, "entity_block"));
		assertTrue(f.runtime.store().marker(id).orElseThrow().isSynchronized());
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(id)));
		f.runtime.onPresentationPacket(PresentationS2CPacket.removed(101, 1, id, MarkerRemovalReason.EXPIRED));
		assertTrue(f.runtime.store().marker(id).orElseThrow().isStale());
		assertTrue(f.runtime.store().outlineWinnersInDimension(DIMENSION).isEmpty(), "old session evidence cannot attach to a reused ID");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void followServerExpiryDeletesAndCleansRegardlessOfBoundarySampleOrWinnerOrder(boolean sampleFirst) {
		var clock = new ObservedServerClock();
		var f = new Fixture(ClientRateLimitPolicy.DEFAULT, true,
			new ClientMarkerStore(5L, clock, ignored -> ClientMarkerDisplayDuration.fromConfig(0)));
		var id = new MarkerId(42);
		var key = TargetKey.from(CHEST.target());
		f.serverTime(clock, 100L);
		f.runtime.onPresentationPacket(markerCreated(100, 1, 1, id, OWNER, CHEST, "entity_block", 20L));
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(id)));
		f.serverTime(clock, 150L);
		assertEquals(id, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id(),
			"the interval containing receipt is not charged even when longer than the duration");
		assertTrue(f.runtime.nameStore().find(id).isPresent());
		assertTrue(f.presentation.markerGrant(id).isPresent());
		var emptyWinner = PresentationS2CPacket.winner(100, 1, key, Optional.empty());
		if (sampleFirst) {
			f.runtime.onPresentationPacket(emptyWinner);
			f.serverTime(clock, 170L);
			assertTrue(f.runtime.store().marker(id).orElseThrow().isSynchronized());
		}
		f.runtime.onPresentationPacket(expired(id));
		assertTrue(f.runtime.store().marker(id).isEmpty());
		assertTrue(f.runtime.store().isAuthoritativelyRemoved(id));
		assertTrue(f.runtime.store().hudRenderMarkers().isEmpty());
		assertTrue(f.runtime.store().outlineWinnersInDimension(DIMENSION).isEmpty());
		assertTrue(f.runtime.nameStore().find(id).isEmpty());
		assertTrue(f.presentation.markerGrant(id).isEmpty());
		if (!sampleFirst) {
			f.serverTime(clock, 170L);
			f.runtime.onPresentationPacket(emptyWinner);
		}
		f.runtime.onPresentationPacket(markerCreated(100, 1, 2, id, OWNER, CHEST, "entity_block", 20L));
		assertTrue(f.runtime.store().marker(id).isEmpty(), "a delayed same-ID upsert cannot undo the removal");
	}

	@Test
	void followServerUsesObservedProgressAndLatestUpsertForLossRecoveryWhileCustomStaysLocal() {
		var seconds = new AtomicInteger(0);
		var clock = new ObservedServerClock();
		var f = new Fixture(ClientRateLimitPolicy.DEFAULT, true,
			new ClientMarkerStore(3L, clock, ignored -> ClientMarkerDisplayDuration.fromConfig(seconds.get())));
		var follow = new MarkerId(42);
		var custom = new MarkerId(43);
		var key = TargetKey.from(CHEST.target());
		f.serverTime(clock, 10L);
		f.runtime.onPresentationPacket(markerCreated(100, 1, 1, follow, OWNER, CHEST, "entity_block", 20L));
		f.runtime.onPresentationPacket(PresentationS2CPacket.winner(100, 1, key, Optional.of(follow)));
		seconds.set(1);
		f.runtime.onPresentationPacket(markerCreated(100, 1, 1, custom, OWNER, STONE, "block", 20L));
		seconds.set(0);
		f.runtime.onPresentationPacket(markerCreated(100, 1, 2, custom, OWNER, STONE, "block", 20L));
		assertFalse(f.runtime.store().marker(custom).orElseThrow().followsServer());
		f.serverTime(clock, 1000L);
		for (int tick = 0; tick < 200; tick++) f.tick(3_600_000L + tick * 50L);
		assertTrue(f.runtime.store().marker(custom).isEmpty());
		assertEquals(follow, f.runtime.store().hudRenderMarkers().getFirst().id(),
			"an extended local pause and client ticks cannot spend server time");

		f.serverTime(clock, 1001L);
		seconds.set(1);
		f.runtime.onPresentationPacket(markerCreated(100, 1, 2, follow, OWNER, CHEST, "entity_block", 20L));
		assertTrue(f.runtime.store().marker(follow).orElseThrow().followsServer());
		f.serverTime(clock, 1018L);
		f.serverTime(clock, 1019L);
		assertEquals(follow, f.runtime.store().outlineWinnersInDimension(DIMENSION).get(key).id());
		f.serverTime(clock, 1020L);
		assertTrue(f.runtime.store().hudRenderMarkers().isEmpty(), "same-ID upsert did not refresh the visual span");
		assertTrue(f.runtime.store().outlineWinnersInDimension(DIMENSION).isEmpty());

		f.serverTime(clock, 1037L);
		for (int tick = 0; tick < 20; tick++) f.tick(3_610_000L + tick * 50L);
		assertTrue(f.runtime.store().marker(follow).orElseThrow().isSynchronized(),
			"the latest fallback origin still lacks one observed tick");
		assertTrue(f.runtime.nameStore().find(follow).isPresent());

		f.serverTime(clock, 1038L);
		f.tick(3_611_000L);
		f.tick(3_611_050L);
		assertTrue(f.runtime.store().marker(follow).isPresent(), "local grace allows late authority even once visually hidden");
		f.tick(3_611_100L);
		assertTrue(f.runtime.store().marker(follow).isEmpty());
		assertTrue(f.runtime.nameStore().find(follow).isEmpty());
		assertTrue(f.presentation.markerGrant(follow).isEmpty());
		f.runtime.onPresentationPacket(markerCreated(100, 1, 3, follow, OWNER, CHEST, "entity_block", 20L));
		assertTrue(f.runtime.store().marker(follow).isEmpty(), "the existing presentation eviction tombstone rejects old receipts");
	}

	private static void unping(Fixture fixture) {
		fixture.press(0); fixture.frame(250, true); fixture.prime(); fixture.focus("cancel-marker", 260); fixture.release(270);
	}

	private static CancelMarkerCandidate forwardMarker(MarkerId id) {
		return ownCandidate(id, 0, 0, 2);
	}

	private static CancelMarkerCandidate ownCandidate(MarkerId id, double x, double y, double z) {
		return new CancelMarkerCandidate(id, OWNER, DIMENSION, new WorldVector(x, y, z));
	}

	private static @Unmodifiable List<MarkerId> removals(Fixture fixture) {
		return fixture.sent.stream().filter(PresentationC2SPacket.class::isInstance).map(PresentationC2SPacket.class::cast)
			.filter(packet -> packet.kind() == PresentationC2SPacket.Kind.REMOVE).map(PresentationC2SPacket::markerId).toList();
	}

	private static PresentationS2CPacket markerCreated(MarkerId id, UUID owner, TargetSnapshot target, String targetType) {
		return markerCreated(100, 1, id, owner, target, targetType);
	}

	private static PresentationS2CPacket markerCreated(long epoch, long view, MarkerId id, UUID owner, TargetSnapshot target, String targetType) {
		return markerCreated(epoch, view, 1L, id, owner, target, targetType, 99L);
	}

	private static PresentationS2CPacket markerCreated(long epoch, long view, long revision, MarkerId id, UUID owner,
		TargetSnapshot target, String targetType, long duration) {
		MarkerSnapshot snapshot = new MarkerSnapshot(id, owner, target.target(), targetType, "attention", new MarkerAnchor(0, 0, 2),
			1L, 1L + duration);
		PresentationSection basic = new PresentationSection(PresentationBasic.ID, 1,
			Map.of(PresentationBasic.NAME, new PresentationValue.Text("{\"text\":\"Target\"}")), false);
		return PresentationS2CPacket.created(epoch, view, revision, snapshot, "Owner",
			PresentationPropertyRef.root(PresentationBasic.ID, PresentationBasic.NAME),
			TestContentGrants.content(TestContentGrants.basic(basic)), PresentationReceiptContent.whole(), basic);
	}

	private static PresentationS2CPacket expired(MarkerId id) {
		return PresentationS2CPacket.removed(100, 1, id, MarkerRemovalReason.EXPIRED);
	}

	@ParameterizedTest
	@ValueSource(strings = {"open", "frame", "viewport", "cursor", "move", "scroll", "snapshot", "draw", "release",
		"unping", "toggle", "list", "click", "click-window", "precise"})
	void requiredLayoutFailureAbortsTheOwnedWheelAndNeverCommitsOnRelease(@NotNull String path) {
		if (path.startsWith("click")) ClientConfig.HANDLER.getConfig().getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = new Fixture();
		if (path.equals("list")) {
			f.openList();
		} else {
			f.press(0);
			if (!path.equals("open")) {
				f.frame(250, true); f.prime();
				switch (path) {
					case "toggle" -> { f.enter("settings", 260); f.focus("settings:FLUIDS", 460); }
					case "precise" -> { f.enter("precise", 260); f.focus("precise:entity_block", 460); f.paint(); }
					case "unping" -> f.focus("cancel-marker", 260);
					default -> f.focus("danger", 260);
				}
			}
		}
		long request = f.request();
		Runnable failure = () -> { throw new IllegalStateException("private-layout-sentinel"); };
		if (path.equals("viewport") || path.equals("click-window")) f.access.readingFrame = failure;
		else f.access.measuring = failure;
		switch (path) {
			case "open" -> f.frame(250, true);
			case "frame", "viewport" -> f.frame(480, true);
			case "cursor" -> f.runtime.onMouseCursorEntered();
			case "move" -> f.move(1, 0, 480);
			case "scroll" -> assertTrue(f.runtime.onMouseScroll(1, 0, -1));
			case "snapshot" -> assertTrue(f.runtime.selectorSnapshot().isEmpty());
			case "draw" -> f.runtime.drawSelector(null);
			case "click", "click-window" -> f.click(720);
			default -> f.release(720);
		}
		f.access.measuring = f.access.readingFrame = () -> {};
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertEquals(1, f.access.disposals);
		assertEquals(1, f.access.resets);
		assertTrue(f.access.grabbed);
		assertFalse(f.runtime.isSelectorMouseTransition());
		assertFalse(f.runtime.hasCompatibilityState());
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertEquals(0, f.inventory.stats().previewChannels());
		assertEquals(1, f.sent.stream().filter(p -> p instanceof InventoryC2SPacket c
			&& c.kind() == InventoryC2SPacket.Kind.CLOSE && c.requestId() == request).count());
		int preciseReads = f.access.liveRequests.size();
		f.access.completions.getFirst().run(); f.release(730); f.tick(760); f.frame(780, false);
		assertEquals(preciseReads, f.access.liveRequests.size());
		assertTrue(f.creates().isEmpty() && f.selects().isEmpty() && removals(f).isEmpty());
		assertTrue(f.access.toggles.isEmpty() && f.validations.isEmpty());
		f.press(900); f.frame(1150, true); f.prime(); f.focus("danger", 1160);
		if (path.startsWith("click")) f.click(1160);
		f.release(1170);
		assertEquals(1, f.creates().size());
		assertEquals("danger", f.creates().getFirst().pingType());
	}

	@Test void enteringListCanFailDuringTheSecondMeasurementInsideNavigation() {
		Fixture f = new Fixture(); f.press(0); f.inventoryRows(); f.frame(250, true); f.prime(); f.enter("content", 260);
		String list = f.menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		f.focus(list, 460);
		f.access.measuringView = view -> { if (view.open()) throw new LinkageError("new-list-layout"); };
		f.frame(460 + FIXTURE_DWELL_MILLIS, true);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertEquals(0, f.inventory.stats().previewChannels());
		f.release(700);
		assertTrue(f.creates().isEmpty() && f.selects().isEmpty());
	}

	@Test void aRowDisplayFailureRetainsTheQuantityAndOriginalSelectionWithoutAborting() {
		Fixture f = new Fixture();
		f.access.preparingDisplay = () -> { throw new IllegalArgumentException("display-sentinel"); };
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			f.openList();
			var row = f.snapshot().inventoryView().rows().getFirst();
			assertEquals(7L, row.count());
			assertFalse(row.display().hasIcon());
			assertFalse(row.display().name().getString().isEmpty());
			f.release(700);
			assertEquals("opaque", f.selects().getFirst().entryKey());
			assertEquals(0, f.access.disposals);
			assertEquals(1, logs.operation("display-sentinel").size());
			String text = logs.operation("display-sentinel").getFirst().getMessage().getFormattedMessage();
			assertTrue(text.contains("rowId=ITEM:opaque") && text.contains("itemId=minecraft:stone"));
		}
	}

	@Test void oldMeasurementCannotAbortOrReleaseItsReentrantReplacement() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.focus("danger", 260);
		long old = f.request();
		f.access.measuring = () -> {
			f.access.measuring = () -> {};
			f.runtime.abort(); f.press(300); f.frame(550, true);
			throw new IllegalArgumentException("stale-layout-sentinel");
		};
		f.release(270);
		assertNotEquals(old, f.request());
		assertTrue(f.runtime.selectorSnapshot().isPresent());
		assertEquals(1, f.inventory.stats().previewChannels());
		assertEquals(1, f.access.disposals);
		assertTrue(f.creates().isEmpty());
		f.prime(); f.focus("danger", 560); f.release(570);
		assertEquals(1, f.creates().size());
	}

	@Test void aNestedReleaseCannotCommitThePreviousFocusWhileGeometryIsBeingMeasured() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.focus("danger", 260);
		f.access.measuring = () -> {
			f.access.measuring = () -> {};
			f.release(270);
			throw new IllegalStateException("abandoned-measurement");
		};
		f.runtime.drawSelector(null);
		assertEquals(1, f.access.disposals);
		assertTrue(f.validations.isEmpty() && f.creates().isEmpty());
	}

	@Test void selectorValidationExceptionsAreNotHandledAsLayoutFailures() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.focus("danger", 260);
		var failure = new IllegalStateException("validator");
		f.validationHook = () -> { throw failure; };
		assertSame(failure, assertThrows(IllegalStateException.class, () -> f.release(270)));
		assertEquals(0, f.access.disposals);
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void preparingTheActualPainterAbortsOnlyALiveWheelAndDiscardsAnExitOnce(boolean exiting) throws ReflectiveOperationException {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.focus("danger", 260);
		f.access.font = RecordingWheelGraphics::markerFont;
		var graphics = new RecordingWheelGraphics();
		f.runtime.drawSelector(graphics);
		if (exiting) f.release(270);
		var attempts = new AtomicInteger();
		f.access.font = () -> { attempts.incrementAndGet(); throw new IllegalStateException("painter-font"); };
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			f.runtime.drawSelector(graphics);
			f.runtime.drawSelector(graphics);
			assertEquals(1, attempts.get(), "the failed animation is not retried on subsequent frames");
			assertEquals(1, logs.operation("painter-font").size());
			String report = logs.operation("painter-font").getFirst().getMessage().getFormattedMessage();
			assertTrue(report.contains(exiting ? "handling=exit-discarded" : "handling=interaction-aborted"));
			assertEquals(exiting ? 0 : 1, f.access.disposals);
			assertEquals(exiting ? 0 : 1, f.access.resets);
			f.release(280);
			assertEquals(exiting ? 1 : 0, f.creates().size());
		}
	}

	@Test void runtimeDoesNotTreatAnEscapingGuiSubmissionAsAnotherLayoutFailure() throws ReflectiveOperationException {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true);
		f.access.font = RecordingWheelGraphics::markerFont;
		var graphics = new RecordingWheelGraphics();
		f.runtime.drawSelector(graphics);
		f.frame(950, true);
		graphics.failWhenSubmitting(0xFFFFFFFF); // the fully visible white centre pointer
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			assertThrows(IllegalStateException.class, () -> f.runtime.drawSelector(graphics));
			assertEquals(1, logs.operation("site=selector/draw").size());
			assertTrue(logs.operation("interaction-aborted").isEmpty());
			assertEquals(0, f.access.disposals);
			assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		}
		f.runtime.abort();
	}

	@Test void interruptedVirtualWheelCannotSeedOrReplayAnAdjacentPress() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture(); f.press(0); f.release(10); f.press(115); f.release(116); f.press(230); f.release(231);
		f.frame(250, false); f.prime(); f.focus("cancel-marker", 260);
		f.access.measuring = () -> { throw new IllegalStateException("ending-virtual-wheel"); };
		f.press(400); // beyond the slice, ending the virtual wheel inside the compatibility press router
		assertFalse(f.runtime.hasCompatibilityState());
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertEquals(2, f.access.captures);
		f.release(410); assertEquals(1, f.creates().size()); assertTrue(removals(f).isEmpty());
	}

	@Test void keyboardRepeatClicksAfterInterruptionDoNotArmAnotherTapBeforePhysicalRelease() {
		Fixture f = new Fixture();
		var claim = f.access.rawClaim;
		assertTrue(claim.tryArm("ping")); f.press(0); f.frame(250, true);
		f.access.measuring = () -> { throw new IllegalStateException("interrupt-held-key"); };
		f.runtime.drawSelector(null);
		f.access.measuring = () -> {};
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertFalse(claim.isArmed());
		assertFalse(claim.observe("unrelated", false));
		for (int repeat = 0; repeat < 2; repeat++) {
			assertFalse(claim.observe("ping", true));
			if (claim.tryArm("ping")) f.press(300 + repeat);
		}
		assertFalse(claim.observe("ping", false), "the interrupted press has no release action");
		f.frame(340, claim.isArmed());
		assertEquals(1, f.access.captures);
		assertTrue(f.creates().isEmpty());
		assertTrue(claim.tryArm("ping")); f.press(400);
		assertTrue(claim.observe("ping", false)); f.release(410);
		assertEquals(1, f.creates().size());
	}

	@Test void expiredCompatibilityPressDuringMeasurementCannotReleaseOrReplayTheVirtualWheel() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture(); f.press(0); f.release(10); f.press(115); f.release(116); f.press(230); f.release(231);
		f.frame(250, false); f.prime(); f.focus("danger", 260);
		assertEquals("danger", f.menu().focusId());
		f.access.measuring = () -> {
			f.access.measuring = () -> {};
			f.press(400);
			throw new IllegalStateException("virtual-wheel-measurement");
		};
		f.runtime.drawSelector(null);
		f.release(410);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertFalse(f.runtime.hasCompatibilityState());
		assertEquals(2, f.access.captures, "no replayed third capture");
		assertEquals(1, f.creates().size(), "only the original short press was dispatched");
		assertEquals(1, f.validations.size());
	}

	@Test void replacementPaintWaitsOutsideTheOldReleaseMeasurementAndEscapesAtItsOwnBoundary() throws ReflectiveOperationException {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.focus("danger", 260);
		var graphics = new RecordingWheelGraphics();
		var paints = new AtomicInteger();
		f.access.font = () -> { paints.incrementAndGet(); return RecordingWheelGraphics.markerFont(); };
		f.access.measuring = () -> {
			f.access.measuring = () -> {};
			f.runtime.abort(); f.press(300); f.frame(550, true);
			f.runtime.drawSelector(graphics);
			throw new IllegalArgumentException("old-measurement");
		};
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			f.release(270);
			assertEquals(0, paints.get());
			assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
			f.runtime.drawSelector(graphics);
			assertEquals(1, paints.get());
			f.frame(1250, true); graphics.failWhenSubmitting(0xFFFFFFFF);
			assertThrows(IllegalStateException.class, () -> f.runtime.drawSelector(graphics));
			assertEquals(1, logs.operation("site=selector/draw").size());
			assertEquals(1, logs.operation("handling=stale-layout").size());
			assertTrue(f.creates().isEmpty());
		}
		f.runtime.abort();
	}

	@Test void abortInsideFontLookupCannotRepopulateAnExitAnimation() throws ReflectiveOperationException {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true);
		var graphics = new RecordingWheelGraphics();
		var reads = new AtomicInteger();
		f.access.font = () -> {
			if (reads.incrementAndGet() == 1) f.runtime.abort();
			return RecordingWheelGraphics.markerFont();
		};
		f.runtime.drawSelector(graphics);
		f.runtime.drawSelector(graphics);
		assertEquals(1, reads.get(), "an aborted frame has no retained animation to draw");
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		f.release(300); assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ValueSource(strings = {"owned", "foreign", "handoff", "grabbed", "reprimed"})
	void failedScrollFrameConsumesOnlyThePreviouslyOwnedWindow(String state) {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true);
		if (state.equals("handoff")) f.access.nativeOwned = false;
		if (state.equals("grabbed")) f.access.grabbed = true;
		f.runtime.onMouseCursorEntered();
		if (state.equals("reprimed")) f.runtime.rePrimeSelectorInput();
		long window = state.equals("foreign") ? 2 : 1;
		var nested = new ArrayList<Boolean>();
		f.access.readingFrame = () -> {
			f.access.readingFrame = () -> {};
			nested.add(f.runtime.onMouseScroll(window, 0, -1));
			throw new IllegalStateException("scroll-frame");
		};
		assertEquals(state.equals("owned"), f.runtime.onMouseScroll(window, 0, -1));
		assertEquals(List.of(state.equals("owned")), nested);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertFalse(f.runtime.onMouseScroll(1, 0, -1));
		assertTrue(f.creates().isEmpty());
	}

	@Test void layoutAdmissionNeverSuppressesCleanupOrHidesAnIndependentStage() {
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			Fixture f = new Fixture();
			for (int time : List.of(0, 500)) {
				f.press(time);
				f.access.measuring = () -> { throw new IllegalStateException("layout-rate-sentinel"); };
				f.frame(time + 250, true);
			}
			assertEquals(2, f.access.disposals);
			assertEquals(1, logs.operation("layout-rate-sentinel").size());
			f.access.measuring = () -> {};
			f.press(1000); f.frame(1250, true);
			assertEquals(1, logs.operation("site=selector/open").stream()
				.filter(event -> event.getMessage().getFormattedMessage().contains("handling=recovered")).count());
			f.access.readingFrame = () -> { throw new IllegalStateException("viewport-rate-sentinel"); };
			f.frame(1260, true);
			assertEquals(1, logs.operation("viewport-rate-sentinel").size());
			f.access.readingFrame = () -> {};
			f.access.measuring = () -> { throw new IllegalStateException("layout-rate-sentinel"); };
			f.press(1500); f.frame(1750, true);
			assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
			f.access.measuring = () -> {};
			f.press(2000); f.frame(2250, true);
			assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
			assertEquals(2, logs.operation("site=selector/open ").size(), "one warning and one recovery; a suppressed failure adds neither");
			f.runtime.abort();
		}
	}

	@Test void eachInterruptedStageRetainsItsOwnRecoveryAcrossLaterInteractions() {
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			Fixture f = new Fixture();
			f.press(0);
			f.access.measuringView = view -> { throw new IllegalStateException("inventory-stage-sentinel"); };
			f.frame(250, true);
			f.access.measuringView = view -> {};
			assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
			assertEquals(1, logs.operation("site=selector/inventory-layout").stream()
				.filter(event -> event.getMessage().getFormattedMessage().contains("handling=interaction-aborted")).count());
			f.press(500);
			f.access.measuring = () -> { throw new IllegalStateException("open-stage-sentinel"); };
			f.frame(750, true);
			f.access.measuring = () -> {};
			assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
			assertEquals(1, logs.operation("site=selector/open").stream()
				.filter(event -> event.getMessage().getFormattedMessage().contains("handling=interaction-aborted")).count());
			f.press(1000); f.frame(1250, true);
			assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
			assertEquals(2, logs.operation("handling=recovered").size());
			assertEquals(1, logs.operation("site=selector/open").stream()
				.filter(event -> {
					var text = event.getMessage().getFormattedMessage();
					return text.contains("handling=recovered") && text.contains("stage=open");
				}).count());
			assertEquals(1, logs.operation("site=selector/inventory-layout").stream()
				.filter(event -> {
					var text = event.getMessage().getFormattedMessage();
					return text.contains("handling=recovered") && text.contains("stage=inventory-layout");
				}).count());
			f.runtime.abort();
		}
	}

	@Test void worldChangeDropsPendingStageRecoveryWithoutClaimingItLater() {
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			Fixture f = new Fixture();
			f.press(0);
			f.access.measuring = () -> { throw new IllegalStateException("open-lifecycle-sentinel"); };
			f.frame(250, true);
			f.access.measuring = () -> {};
			assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
			assertEquals(1, logs.operation("site=selector/open").stream()
				.filter(event -> event.getMessage().getFormattedMessage().contains("handling=interaction-aborted")).count());
			f.access.world = new Object();
			f.runtime.onClientLevelChanged();
			f.press(1000); f.frame(1250, true);
			assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
			assertTrue(logs.operation("handling=recovered").isEmpty());
			f.runtime.abort();
		}
	}

	@Test void listReleaseSendsSelectBeforeExactCloseAndNeverOrdinaryCreate() {
		@NotNull Fixture f = new Fixture(); f.openList(); long request = f.request(); f.release(700); f.release(701); f.frame(800, false);
		f.assertInventoryExit(request, "opaque");
		assertTrue(f.creates().isEmpty()); assertEquals(1, f.validations.size());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void firstRowsArrivingOverBackCannotTurnTheInputIntoARowSelection(boolean clickOnly) {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setWheelControlMode(clickOnly ? WheelControlMode.LEFT_CLICK_ONLY : WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		settings.setSubmenuHoverEnabled(false);
		@NotNull Fixture f = freeEdgeFixture();
		f.press(0); f.frame(250, true); f.prime(); f.clickIntoList(260);
		if (clickOnly) f.release(280);
		f.frame(300, !clickOnly);
		assertTrue(f.snapshot().inventory().entries().isEmpty());
		SpatialInventoryLayout.@NotNull Button back = f.listPanel().backButton(SpatialInventoryLayout.ButtonSizes.DEFAULT);
		f.moveToPanel(back.centerX(), back.centerY(), 310);
		assertTrue(f.snapshot().inventoryView().backAffordance().focused());
		f.inventoryRows(5);
		if (clickOnly) f.click(330);
		else f.release(330);
		assertTrue(f.selects().isEmpty(), () -> "Back submitted " + f.selects().getFirst().entryKey());
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
		if (clickOnly) {
			assertFalse(f.snapshot().inventory().open());
			assertEquals(2, f.snapshot().radial().menus().size(), "Back returns to Details");
		} else f.assertInventoryExit(f.request(), null);
	}

	@ParameterizedTest @CsvSource({"gutter, true", "gap, true", "intent, true", "revoked, true",
		"gutter, false", "gap, false", "intent, false", "revoked, false"})
	void wideningTheListCannotGrantARowActionToAnExteriorInput(@NotNull String region, boolean clickOnly) {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setWheelControlMode(clickOnly ? WheelControlMode.LEFT_CLICK_ONLY : WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		settings.setSubmenuHoverEnabled(false);
		settings.setContentIntentEnabled(true);
		@NotNull Fixture f = freeEdgeFixture();
		f.press(0); f.inventoryRows(itemMenuRowsWithK2()); f.frame(250, true); f.prime(); f.clickIntoList(260);
		if (clickOnly) f.release(280);
		f.frame(300, !clickOnly);
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		SpatialInventoryLayout.@NotNull Button intent = panel.intentButton(SpatialInventoryLayout.ButtonSizes.DEFAULT, 2);
		double x = switch (region) {
			case "gutter" -> panel.rowRight() + 1;
			case "gap" -> panel.centerX() + panel.width() / 2 + 1;
			default -> intent.centerX();
		};
		f.moveToPanel(x, intent.centerY(), 310);
		assertFalse(f.snapshot().inventoryView().selectedRowCommittable());
		assertEquals(region.equals("intent") || region.equals("revoked"), f.snapshot().inventoryView().buttons().intentFocused());
		f.access.panelWidth = 420; // The former exterior point now lies inside a row.
		if (region.equals("revoked")) f.inventoryUpdate(320, 10, 2, 2, itemMenuRowsWithoutK2());
		if (clickOnly) f.click(330);
		else f.release(330);
		assertTrue(f.selects().isEmpty()); assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
		if (!clickOnly) f.assertInventoryExit(f.request(), null);
		else if (region.equals("intent")) assertEquals("ITEM:k2", f.snapshot().inventoryView().retainedRowKey());
		else {
			assertTrue(f.menu().menuId().endsWith(":inventory"));
			assertTrue(f.snapshot().inventoryView().selectedRowCommittable(), "only a subsequent press can use the new row");
		}
	}

	@Test void mixedListClickDoesNotSelectUntilPingRelease() {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		settings.setSubmenuHoverEnabled(false);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.inventoryRows(); f.frame(250, true); f.prime(); f.clickIntoList(260);
		long request = f.request();
		assertEquals("ITEM:opaque", f.snapshot().inventory().selectedKey());
		f.click(280);
		assertTrue(f.selects().isEmpty()); assertTrue(f.validations.isEmpty());
		f.release(290);
		f.assertInventoryExit(request, "opaque");
		assertTrue(f.creates().isEmpty());
	}

	@Test void systemScrollWaitsForTheNewProjectionEvenWhenTheCeiledLayoutIsUnchanged() {
		@NotNull Fixture f = openSystemCursorList();
		f.access.frame = NativeSelectorInput.Frame.fromDisplay(
			1, 2000, 1400, 1000, 700, 3999, 2799, 4, true, false, true).orElseThrow();
		f.scroll(-1, 295); f.assertWindow(0);
		f.frame(300, false); f.scroll(-1, 310); f.assertWindow(0);
		f.paint(); f.scroll(-1, 320); f.assertWindow(1);
		assertEquals("ITEM:k3", f.snapshot().inventory().selectedKey());
		f.runtime.abort();
	}

	@Test void systemScrollPollsTheCurrentRowAndDirectClickMayUseItsAuthorizedReplacement() {
		@NotNull Fixture f = openSystemCursorList();
		long request = f.request();
		f.access.validFrame = false;
		f.click(295); f.scroll(-1, 296);
		assertFalse(f.runtime.onWheelClick(2)); assertFalse(f.runtime.onMouseScroll(2, 0, -1));
		f.access.nativeOwned = false;
		assertFalse(f.runtime.onWheelClick(1)); assertFalse(f.runtime.onMouseScroll(1, 0, -1));
		f.access.nativeOwned = true; f.access.validFrame = true;
		f.access.cursor = null;
		f.scroll(-1, 300); f.click(301);
		f.assertWindow(0); assertTrue(f.selects().isEmpty());
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		f.pointSystemCursor(f.snapshot().viewport(), panel.centerX(), panel.rowTop(1) + panel.rowHeight() / 2);
		f.scroll(-1, 310);
		f.assertWindow(1);
		assertEquals("ITEM:k2", f.snapshot().inventory().selectedKey(), "the wheel moves rows under the latest cursor position");
		@NotNull List<InventoryS2CPacket.@NotNull Entry> replacement = itemMenuRowsWithK2();
		replacement.set(2, row("replacement", 998));
		f.inventoryUpdate(320, 10, 2, 2, replacement);
		f.runtime.onMouseMove(1, 1001, 700);
		assertEquals("ITEM:k2", f.snapshot().inventory().selectedKey(), "the move callback does not refresh Preview");
		f.click(330);
		f.assertInventoryExit(request, "replacement");
		assertEquals(10, f.selects().getFirst().baselineId()); assertEquals(2, f.selects().getFirst().stateRevision());
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void systemCursorExitAndReentryBetweenFramesDiscardEdgeScrollTime(boolean dragWithoutLeave) {
		@NotNull Fixture f = openSystemCursorList();
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 1398, true, dragWithoutLeave);
		if (dragWithoutLeave) f.runtime.onMouseMove(1, 1000, 1398);
		f.frame(300, false); f.frame(350, false);
		double before = f.snapshot().inventory().windowStart();
		assertTrue(before > 0);
		if (dragWithoutLeave) {
			f.runtime.onMouseMove(1, 1000, 1401);
			f.runtime.onMouseMove(1, 1000, 1398);
		} else {
			f.runtime.onMouseCursorBoundary(1, false);
			f.runtime.onMouseCursorBoundary(1, true);
		}
		f.frame(1000, false);
		f.assertWindow(before);
		f.frame(1050, false);
		assertTrue(f.snapshot().inventory().windowStart() > before);
		f.runtime.abort();
	}

	@Test void systemItemClickRetainsThePressedActionAndUsesTheCurrentReferenceAcrossRelayout() {
		@NotNull Fixture f = openSystemCursorItemMenu();
		@NotNull String leaf = f.menu().choices().stream().filter(choice -> "pingforit.ping_type.attention".equals(choice.label()))
			.findFirst().orElseThrow().id();
		f.pointSystemChoice(leaf);
		f.access.panelWidth = 520;
		f.inventoryUpdate(320, 10, 2, 2, itemMenuRowsWithK2());
		f.click(330);
		assertRefreshedItem(f, "attention");
	}

	@Test void horizontalScrollRelayoutCannotTurnThePaintedItemCenterIntoAnUnseenAction() {
		@NotNull Fixture f = openSystemCursorItemMenu();
		SpatialController.@NotNull Point center = f.menu().origin();
		f.pointSystemCursor(f.snapshot().viewport(), center.x(), center.y());
		f.access.panelWidth = 160;
		f.inventoryUpdate(320, 10, 2, 2, itemMenuRowsWithK2());
		assertTrue(f.runtime.onMouseScroll(1, 1, 0));
		assertNotEquals(center, f.menu().origin(), "the refreshed panel shifted the retained row menu");
		assertItemFocus(f, "attention");
		f.click(330);
		assertTrue(f.selects().isEmpty()); assertTrue(f.validations.isEmpty());
		assertEquals("ITEM:k2", f.snapshot().inventoryView().retainedRowKey());
		f.paint(); f.click(340);
		assertRefreshedItem(f, "attention");
	}

	@Test void unconsumedListMovementCannotRearmDetailsOnTheFrameThatRevokesInventory() {
		@NotNull Fixture f = openSystemCursorList();
		// Lower left is Back after Details becomes centered again. The callback still belongs to the list.
		f.access.cursor = new NativeSelectorInput.CursorRead(800, 900, true, false);
		f.runtime.onMouseMove(1, 800, 900);
		f.clock(300);
		for (@NotNull InventoryResourceKind lane : InventoryResourceKind.values()) {
			f.runtime.onInventoryPacket(InventoryS2CPacket.previewState(lane, 7, 100, 1, f.request(), 2, 0,
				InventoryS2CPacket.PreviewPhase.SCAN, InventoryS2CPacket.PreviewCondition.FAILED,
				nx.pingwheel.common.presentation.inventory.InventoryFailureReason.SOURCE_UNAVAILABLE).stamp(100, 1));
		}
		f.frame(310, false);
		assertTrue(f.menu().menuId().endsWith(":content"));
		SpatialController.@NotNull Point pointer = java.util.Objects.requireNonNull(f.snapshot().radial().pointer());
		assertEquals(-100, pointer.x() - f.menu().origin().x(), 1e-9);
		assertEquals(100, pointer.y() - f.menu().origin().y(), 1e-9);
		assertNull(f.menu().focusId(), "the position is real but the movement predates the return");
		f.paint(); f.click(320);
		assertTrue(f.menu().menuId().endsWith(":content"));
		f.access.cursor = new NativeSelectorInput.CursorRead(795, 905, true, false);
		f.runtime.onMouseMove(1, 795, 905); f.runtime.onMouseDisplayResized(); f.click(325);
		assertTrue(f.menu().menuId().endsWith(":content"), "resize discards prior movement even if GUI dimensions did not change");
		f.access.cursor = new NativeSelectorInput.CursorRead(790, 910, true, false);
		f.runtime.onMouseMove(1, 790, 910); f.click(330);
		assertEquals(1, f.snapshot().radial().menus().size(), "fresh movement lets Back return to the root");
		assertTrue(f.creates().isEmpty()); assertTrue(f.selects().isEmpty());
		f.runtime.abort();
	}

	@Test void systemScrollRevokingAnItemMenuCannotScrollOrClickThroughUntilTheListIsPainted() {
		@NotNull Fixture f = openSystemCursorItemMenu();
		long request = f.request();
		f.inventoryUpdate(320, 10, 2, 2, itemMenuRowsWithoutK2());
		f.scroll(-1, 330);
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		f.assertWindow(0);
		f.access.cursor = new NativeSelectorInput.CursorRead(1000, 700, true, false);
		f.frame(340, false);
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		f.pointSystemCursor(f.snapshot().viewport(), panel.centerX(), panel.centerY());
		f.runtime.drawSelector(null);
		f.click(350); f.scroll(-1, 360);
		assertTrue(f.selects().isEmpty()); assertTrue(f.validations.isEmpty()); f.assertWindow(0);
		f.paint(); f.click(370);
		f.assertInventoryExit(request, "k3");
		assertTrue(f.creates().isEmpty());
	}

	@Test void releasedClickOnlyWheelKeepsTheSamePreviewAndSelectsTheLatestScrolledRowBeforeClose() {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = freeEdgeFixture();
		f.press(0); f.inventoryRows(30); f.frame(250, true); f.prime();
		SpatialSelectorSession.@NotNull ContentFence fence = f.snapshot().contentFence();
		long request = f.request();
		f.release(260); f.clickIntoList(270); f.frame(300, false);
		assertEquals("ITEM:row2", f.snapshot().inventory().selectedKey());
		f.scroll(-1, 320);
		assertEquals("ITEM:row3", f.snapshot().inventory().selectedKey());
		assertEquals(fence, f.snapshot().contentFence());
		assertFalse(f.access.grabbed); assertEquals(1, f.inventory.stats().previewChannels());
		f.inventoryUpdate(330, 10, 2, 2, stoneRows(30));
		f.click(340);
		f.assertInventoryExit(request, "row3");
		assertEquals(10, f.selects().getFirst().baselineId());
		assertEquals(2, f.selects().getFirst().stateRevision());
		assertTrue(f.creates().isEmpty()); assertEquals(1, f.access.captures);
	}

	@Test void clickThatLosesItsItemMenuDuringRefreshCannotSelectTheUnderlyingList() {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		settings.setContentIntentEnabled(true);
		@NotNull Fixture f = freeEdgeFixture();
		f.press(0); f.inventoryRows(itemMenuRowsWithK2()); f.frame(250, true); f.prime(); f.clickIntoList(260);
		f.release(280); f.frame(300, false);
		assertEquals("ITEM:k2", f.snapshot().inventory().selectedKey());
		SpatialInventoryLayout.@NotNull Button intent = f.listPanel().intentButton(SpatialInventoryLayout.ButtonSizes.DEFAULT, 2);
		f.moveToPanel(intent.centerX(), intent.centerY(), 310); f.click(320);
		assertEquals("ITEM:k2", f.snapshot().inventoryView().retainedRowKey());
		@NotNull String leaf = f.menu().choices().stream().filter(choice -> !choice.back() && !choice.disabled())
			.findFirst().orElseThrow().id();
		f.focus(leaf, 330);
		f.inventoryUpdate(340, 10, 2, 2, itemMenuRowsWithoutK2());
		f.click(350);
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		assertTrue(f.selects().isEmpty()); assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty());
		f.press(360); f.release(370);
		f.assertInventoryExit(f.request(), null);
	}

	/** Opens the list with Ping physically up and returns the last press that extended the virtual hold. */
	private static long openVirtualInventoryList(@NotNull Fixture f, @NotNull Runnable supplyRows) {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		int holdMillis = 1000;
		config.setWheelHoldMillis(holdMillis);
		config.setLongPressCompatibilitySliceMillis(VIRTUAL_SLICE_MILLIS);
		config.setLongPressCompatibilityMode(true);
		f.press(0); f.release(10);
		assertEquals(1, f.creates().size());
		f.press(450); f.release(451); supplyRows.run();
		f.press(900); f.release(901); f.frame(holdMillis, false); f.prime();
		long dwell = f.snapshot().settings().dwellMillis();
		f.focus("content", holdMillis + 10); f.frame(f.now + dwell, false);
		@NotNull String list = f.menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		long extension = f.now + 1;
		f.press(extension); f.release(extension + 1);
		f.focus(list, extension + 10); f.frame(f.now + dwell, false);
		assertTrue(f.snapshot().inventory().open());
		return extension;
	}

	@ParameterizedTest @ValueSource(strings = {"press", "release"})
	void swallowedPingEdgesKeepScrollingUntilVirtualReleaseUsesTheFinalHit(@NotNull String edge) {
		@NotNull Fixture f = freeEdgeFixture();
		openVirtualInventoryList(f, () -> f.inventoryRows(30));
		long request = f.request();
		// Isolate each swallowed edge within a running scroll interval.
		boolean heldDuringPush = edge.equals("release");
		long lastPress = heldDuringPush ? 1390 : 1560;
		if (heldDuringPush) f.press(lastPress);
		f.pushToBottom(1400);
		f.frames(1450, 1550, heldDuringPush);
		f.assertWindow(6);

		if (heldDuringPush) f.release(1561);
		else f.press(lastPress);
		f.assertWindow(6);
		f.frame(1600, !heldDuringPush);
		f.assertWindow(8);
		if (!heldDuringPush) f.release(1610);
		f.frame(1650, false);
		f.assertWindow(10);
		f.moveToListY(f.listPanel().rowsBottom() - 2, 1660);

		long deadline = lastPress + VIRTUAL_SLICE_MILLIS;
		f.frame(deadline, false);
		f.assertWindow(10);
		assertEquals("ITEM:row14", f.snapshot().inventory().selectedKey());
		assertTrue(f.selects().isEmpty(), "the virtual hold includes the last millisecond of the slice");
		f.frame(deadline + 1, false);
		f.assertInventoryExit(request, "row14");
		assertEquals(1, f.creates().size(), "only the initial tap creates a plain ping");
	}

	@Test void freeEdgeResumesAtTheEndpointAfterAnAppend() {
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(30);
		long request = f.request();
		f.pushToBottom(700);
		f.frames(750, 1400, true);
		f.assertWindow(25);
		f.inventoryUpdate(1405, 9, 1, 2, List.of(row("appended", 2000)));
		f.frame(1425, true);
		assertEquals(31, f.snapshot().inventory().entries().size());
		f.assertWindow(26);
		assertFalse(f.snapshot().inventoryView().selectedRowCommittable());
		f.moveToListY(f.listPanel().rowsBottom() - 2, 1430);
		f.release(1440);
		f.assertInventoryExit(request, "appended");
		assertTrue(f.creates().isEmpty());
	}

	@Test void policyPurgeKeepsTheFrozenPreviewAndReleaseUsesItsGrant() {
		@NotNull Fixture f = new Fixture(); f.openList();
		long request = f.request();
		f.runtime.onInventoryPacket(InventoryS2CPacket.policy(7, 100, 1, Set.of("block", "entity")).stamp(100, 1));
		f.runtime.onInventoryPacket(InventoryS2CPacket.policy(nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID,
			7, 100, 1, Set.of("block", "entity")).stamp(100, 1));

		assertTrue(f.runtime.selectorSnapshot().isPresent(),
			"POLICY is only a hint and cannot close an accepted Preview grant");
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		f.release(810);
		assertEquals(1, f.selects().size(), "the held release still uses the frozen Preview grant");
		assertEquals("opaque", f.selects().getFirst().entryKey());
		assertEquals(request, f.selects().getFirst().requestId());
		assertTrue(f.creates().isEmpty());
	}
	@Test void allInvalidPreviewLanesKeepRetryStatusWhileOneInvalidLaneKeepsTheOtherNavigable() {
		@NotNull Fixture f = new Fixture(); f.openList();
		var fluid = nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID;
		f.runtime.onInventoryPacket(InventoryS2CPacket.policy(fluid, 7, 100, 1, Set.of("entity_block")));
		f.clock(700);
		f.runtime.onInventoryPacket(InventoryS2CPacket.data(fluid, InventoryS2CPacket.Kind.PREVIEW, 7, f.request(), null, 9, 1, 1, 0, 1,
			false, InventoryS2CPacket.Status.INVALID, 0, List.of()).stamp(100, 1));
		f.frame(700, true);
		assertTrue(f.runtime.selectorSnapshot().isPresent()); assertTrue(f.snapshot().inventory().open());
		assertEquals("ITEM:opaque", f.snapshot().inventory().selectedKey());
		f.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, f.request(), null, 10, 2, 2, 0, 1,
			false, InventoryS2CPacket.Status.INVALID, 0, List.of(), nx.pingwheel.common.presentation.inventory.InventoryFailureReason.SOURCE_CHANGED).stamp(100, 1));
		f.frame(700, true);
		assertTrue(f.runtime.selectorSnapshot().isPresent()); assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		assertTrue(f.snapshot().inventoryView().open()); assertTrue(f.snapshot().inventoryView().rows().isEmpty());
		assertEquals(net.minecraft.network.chat.Component.translatable("pingforit.inventory.retry",
			net.minecraft.network.chat.Component.translatable(nx.pingwheel.common.presentation.inventory.InventoryFailureReason.SOURCE_CHANGED.translationKey()), 1),
			f.snapshot().inventoryView().statusMessage());
		long retired = f.request(); f.clock.value = 5_700; f.inventory.tick(true); f.frame(5_700, true);
		assertNotEquals(retired, f.request()); assertTrue(f.snapshot().inventoryView().open());
		assertTrue(f.snapshot().inventoryView().rows().isEmpty()); assertFalse(f.snapshot().inventoryView().selectedRowCommittable());
		f.release(5_810);
		assertTrue(f.selects().isEmpty()); assertTrue(f.creates().isEmpty());
	}

	@Test void legitimateUpdatingPreviewWithoutRowsAllowsListEntry() {
		@NotNull Fixture f = new Fixture();
		f.press(0); f.frame(250, true); f.prime();
		f.enter("content", 260);
		String list = f.menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		f.enter(list, 460);
		assertTrue(f.snapshot().inventory().open());
		assertTrue(f.snapshot().inventory().entries().isEmpty(), "the preview is still legitimately loading");

		f.release(700);
		assertTrue(f.selects().isEmpty());
		assertTrue(f.creates().isEmpty());
	}

	@Test void captureFreezesIndependentPointerWheelAndEdgeSettingsBeforeListEntry() {
		@NotNull Fixture f = freeEdgeFixture();
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setVirtualPointerSensitivity(new BigDecimal("1.25"));
		settings.setInventoryWheelAcceleration(BigDecimal.valueOf(100));
		f.press(0);
		settings.setVirtualPointerSensitivity(BigDecimal.ONE);
		settings.setInventoryEdgeScrollRate(BigDecimal.ONE);
		settings.setInventoryWheelSensitivity(new BigDecimal("1.5"));
		settings.setInventoryWheelAcceleration(BigDecimal.ZERO);
		f.enterListAfterPress(stoneRows(30));
		SpatialController.@Nullable Point pointer = f.snapshot().radial().pointer();
		assertNotNull(pointer);
		for (int i = 0; i < 5; i++) f.scroll(-1, 650 + 20L * i);
		f.assertWindow(7); // Five fast steps at 1x and 100%.
		f.scroll(1, 740);
		f.assertWindow(6); // The reversal starts at ordinary speed.
		assertEquals(pointer, f.snapshot().radial().pointer());
		f.move(0, 4, 750);
		assertEquals(pointer.y() + 5, f.snapshot().radial().pointer().y(), 1e-9, "no wheel unlock toll in Free");
		f.pushToBottom(760);
		f.frame(810, true);
		f.assertWindow(8); // 50 ms at 2x edge speed, independent of either sensitivity.
		f.runtime.abort();

		f.press(1000);
		f.enterListAfterPress(stoneRows(30));
		for (int i = 0; i < 5; i++) f.scroll(-1, 1650 + 20L * i);
		f.assertWindow(7.5); // Same burst, now five unaccelerated steps at 1.5x.
		f.pushToBottom(1760);
		f.frame(1810, true);
		f.assertWindow(8.5);
		f.runtime.abort();
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void freeFractionalWheelReleasesTheNewlyExposedRowImmediatelyOrAfterReveal(boolean afterReveal) {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setReduceMotion(false);
		@NotNull Fixture f = new Fixture();
		f.openList(30);
		long request = f.request();
		f.frame(1000, true);
		f.moveToListY(f.listPanel().rowsBottom() - 3, 1010);
		assertEquals("ITEM:row4", f.snapshot().inventory().selectedKey());
		SpatialController.@Nullable Point pointer = f.snapshot().radial().pointer();
		assertNotNull(pointer);
		f.scroll(-0.5, 1020);
		f.assertWindow(0.5);
		assertEquals(pointer, f.snapshot().radial().pointer());
		assertEquals("ITEM:row5", f.snapshot().inventory().selectedKey());
		assertTrue(f.snapshot().inventoryView().selectedRowCommittable());
		if (afterReveal) {
			f.frame(1120, true);
			double revealing = f.snapshot().inventory().windowStart();
			assertTrue(revealing > 0.5 && revealing < 1, "the partly visible row is still sliding into view");
			f.frame(1220, true);
			f.assertWindow(1);
			assertEquals(pointer, f.snapshot().radial().pointer());
		}
		f.release(f.now);
		f.assertInventoryExit(request, "row5");
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ValueSource(strings = {"left", "right", "header", "footer"})
	void freeReleaseOffTheRowsClosesWithoutUsingTheLastHit(@NotNull String region) {
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(30);
		long request = f.request();
		f.scroll(-2, 650);
		assertEquals("ITEM:row4", f.snapshot().inventory().selectedKey());
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		switch (region) {
			case "left" -> f.move(-panel.width() / 2 - 1, 0, 700);
			case "right" -> f.move(panel.width() / 2 + 1, 0, 700);
			case "header" -> f.moveToListY(panel.rowsTop() - 1, 700);
			case "footer" -> f.moveToListY(panel.rowsBottom() + 1, 700);
			default -> fail(region);
		}
		assertFalse(f.snapshot().inventoryView().selectedRowCommittable());
		f.release(750);
		f.assertInventoryExit(request, null);
		assertTrue(f.creates().isEmpty());
	}

	@Test void freeReleaseAfterEdgeReentryUsesTheReplacementUnderThePointerWithoutConfirmation() {
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(30);
		long request = f.request();
		f.pushToBottom(700);
		f.frame(750, true);
		f.assertWindow(2);
		f.moveToListY(f.listPanel().centerY(), 770);
		assertEquals("ITEM:row4", f.snapshot().inventory().selectedKey());
		@NotNull List<InventoryS2CPacket.@NotNull Entry> replacement = new ArrayList<>(stoneRows(30));
		replacement.set(4, row("replacement", 996));
		f.inventoryUpdate(800, 10, 2, 2, replacement);
		f.release(800); // Neither a frame nor another input can reselect a replacement before release.
		f.assertInventoryExit(request, "replacement");
		@NotNull InventoryC2SPacket selected = f.selects().getFirst();
		assertEquals(10, selected.baselineId(), "release used the refreshed preview reference");
		assertEquals(2, selected.stateRevision());
		assertTrue(f.creates().isEmpty());
	}

	@Test void freeRemovedItemMenuReleaseClosesWithoutSubmittingTheListRowUnderThePointer() {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setContentIntentEnabled(true);
		@NotNull Fixture f = openFreeK2ItemMenu(690);
		long request = f.request();
		holdFreeItemMenuBack(f, 710);
		f.inventoryUpdate(800, 10, 2, 2, itemMenuRowsWithoutK2());
		f.release(800);
		assertTrue(f.selects().isEmpty(), "the release cannot submit k3 after its k2 row menu disappeared");
		f.assertInventoryExit(request, null);
		assertTrue(f.creates().isEmpty());
	}

	@Test void freeItemMenuBackReleaseStillCancelsAndLeafReleaseStillSubmitsAfterRefresh() {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setContentIntentEnabled(true);
		@NotNull Fixture back = openFreeK2ItemMenu(690);
		long backRequest = back.request();
		holdFreeItemMenuBack(back, 710);
		back.release(800);
		back.assertInventoryExit(backRequest, null);
		assertTrue(back.creates().isEmpty());

		@NotNull Fixture leaf = openFreeK2ItemMenu(690);
		long leafRequest = leaf.request();
		@NotNull String action = leaf.menu().choices().stream()
			.filter(choice -> !choice.back() && !choice.disabled()).findFirst().orElseThrow().id();
		leaf.focus(action, 710);
		assertEquals(action, leaf.menu().focusId());
		@NotNull List<InventoryS2CPacket.@NotNull Entry> refreshed = new ArrayList<>(itemMenuRowsWithK2());
		refreshed.set(2, row("k2", 777));
		leaf.inventoryUpdate(800, 10, 2, 2, refreshed);
		leaf.release(800);
		leaf.assertInventoryExit(leafRequest, "k2");
		assertTrue(leaf.creates().isEmpty());
	}

	private enum BeforeItemRelease { NO_FRAME, INTERACTION_FRAME, REVOKE_REQUEST }

	private static void assertItemFocus(@NotNull Fixture f, @NotNull String type) {
		SpatialController.@NotNull ChoiceView focused = f.menu().choices().stream()
			.filter(SpatialController.ChoiceView::selected).findFirst().orElseThrow();
		assertFalse(focused.disabled());
		assertEquals("pingforit.ping_type." + type, focused.label());
	}

	/** Bootstrap loads no data-pack tags. Bind only the chest holder, not the entire block registry. */
	private static @NotNull Fixture releaseFreeChestMenu(int initialWidth, int refreshedWidth, int dx, int dy,
		@NotNull BeforeItemRelease before)
		throws ReflectiveOperationException {
		Holder.@NotNull Reference<@NotNull Block> chest = BuiltInRegistries.BLOCK.getHolder(ResourceLocation.parse("minecraft:chest")).orElseThrow();
		@NotNull @Unmodifiable List<@NotNull TagKey<@NotNull Block>> original = chest.tags().toList();
		@NotNull List<@NotNull TagKey<@NotNull Block>> tagged = new ArrayList<>(original);
		tagged.add(TagKey.create(Registries.BLOCK, ResourceLocation.parse("c:chests")));
		@NotNull Method bind = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
		bind.setAccessible(true);
		try {
			bind.invoke(chest, tagged);
			@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
			settings.setContentIntentEnabled(true);
			settings.setStroke(64);
			settings.setDeadzone(20);
			@NotNull Fixture f = freeEdgeFixture();
			f.access.panelWidth = initialWidth;
			openFreeK2ItemMenu(f, 690);
			long request = f.request();
			assertEquals(f.menu().origin(), f.snapshot().radial().pointer());
			assertNull(f.menu().focusId());
			if (dx != 0 || dy != 0) {
				f.move(dx, dy, 710);
				assertItemFocus(f, "request");
			}

			// Only measuring the new Preview changes the width. The entered item and viewport stay put.
			@NotNull List<InventoryS2CPacket.@NotNull Entry> refreshed = itemMenuRowsWithK2();
			refreshed.set(0, row("replacement", 1000));
			f.access.measuringView = (@NotNull SpatialInventoryView view) -> {
				if (view.rows().stream().anyMatch((SpatialInventoryView.@NotNull Row row) -> "ITEM:replacement".equals(row.key())))
					f.access.panelWidth = refreshedWidth;
			};
			f.inventoryUpdate(800, 10, 2, 2, refreshed);
			assertTrue(f.inventory.selectable(request).contains(new ClientInventory.PreviewEntryReference(request, 10, 2, "k2")),
				"the same item remains selectable under its new reference");
			if (before == BeforeItemRelease.INTERACTION_FRAME) {
				f.frame(800, true);
				assertItemFocus(f, "attention");
			} else if (before == BeforeItemRelease.REVOKE_REQUEST) {
				bind.invoke(chest, original); // Keep the row and Attention, but remove the chest-only annotations.
			}
			f.release(801);
			assertEquals(request, f.request());
			return f;
		} finally {
			bind.invoke(chest, original);
		}
	}

	private static void assertRefreshedItem(@NotNull Fixture f, @NotNull String annotation) {
		f.assertInventoryExit(f.request(), "k2");
		@NotNull InventoryC2SPacket selected = f.selects().getFirst();
		assertEquals(InventoryResourceKind.ITEM, selected.resourceKind());
		assertEquals(10, selected.baselineId());
		assertEquals(2, selected.stateRevision());
		assertEquals(annotation, selected.pingType(), () -> "Release must honor the original focus: " + selected);
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ResourceLock(Resources.GLOBAL) @ValueSource(ints = {240, 160})
	void freeItemMenuReleaseAtCenterCannotAcquireAnActionOnPreviewRefresh(int refreshedWidth) throws ReflectiveOperationException {
		@NotNull Fixture f = releaseFreeChestMenu(240, refreshedWidth, 0, 0, BeforeItemRelease.NO_FRAME);
		assertTrue(f.selects().isEmpty(), () -> "Releasing at the menu center must abandon, not send " + f.selects());
		f.assertInventoryExit(f.request(), null);
		assertTrue(f.creates().isEmpty());
	}

	@Test @ResourceLock(Resources.GLOBAL)
	void freeItemMenuReleaseOnRequestCannotChangeAnnotationWhenPreviewWidens() throws ReflectiveOperationException {
		assertRefreshedItem(releaseFreeChestMenu(160, 220, 50, -20, BeforeItemRelease.NO_FRAME), "request");
	}

	@Test @ResourceLock(Resources.GLOBAL)
	void freeItemMenuReleaseUsesTheNewFocusAfterAnEarlierFrameWidensPreview() throws ReflectiveOperationException {
		assertRefreshedItem(releaseFreeChestMenu(160, 220, 50, -20, BeforeItemRelease.INTERACTION_FRAME), "attention");
	}

	@Test @ResourceLock(Resources.GLOBAL)
	void freeItemMenuReleaseCannotSubstituteAnotherAnnotationWhenRequestIsRevoked() throws ReflectiveOperationException {
		@NotNull Fixture f = releaseFreeChestMenu(160, 220, 50, -20, BeforeItemRelease.REVOKE_REQUEST);
		f.assertInventoryExit(f.request(), null);
		assertTrue(f.creates().isEmpty());
	}

	@ParameterizedTest @ResourceLock(Resources.GLOBAL)
	@CsvSource({"160, 50, -20", "220, 80, 0"})
	void freeItemMenuUnchangedRequestUsesTheNewPreviewReference(int refreshedWidth, int dx, int dy)
		throws ReflectiveOperationException {
		assertRefreshedItem(releaseFreeChestMenu(160, refreshedWidth, dx, dy, BeforeItemRelease.NO_FRAME), "request");
	}

	@ParameterizedTest @ValueSource(strings = {"frame-handoff", "callback-handoff", "resize-reprime", "frame-resize"})
	void freeEdgeResumesFromStationaryYWithoutChargingTimeAcrossNativeHandoffOrResize(@NotNull String transition) {
		@NotNull Fixture f = freeEdgeFixture();
		f.access.frame = new NativeSelectorInput.Frame(1, 960, 540, 480, 270, true, false);
		f.openList(30);
		long request = f.request();
		f.pushToBottom(700);
		f.frame(750, true);
		f.assertWindow(2);
		SpatialController.@Nullable Point pinned = f.snapshot().radial().pointer();
		assertNotNull(pinned);

		f.clock(760);
		long resumed = 800;
		switch (transition) {
			case "frame-handoff" -> {
				f.access.nativeOwned = false;
				f.frames(800, 950, true);
				assertFalse(f.runtime.onMouseScroll(1, 0, -1));
				f.assertWindow(2);
				f.access.nativeOwned = true;
				resumed = 1000;
			}
			case "callback-handoff" -> {
				f.access.nativeOwned = false;
				f.runtime.onMouseCursorEntered();
				f.access.nativeOwned = true; // Only the callback sees the handoff.
			}
			case "resize-reprime", "frame-resize" -> {
				if (transition.equals("resize-reprime")) f.runtime.rePrimeSelectorInput();
				f.access.frame = new NativeSelectorInput.Frame(1, 1920, 1080, 480, 270, true, false);
			}
			default -> fail(transition);
		}
		// No intervening snapshot or input callback can pre-synchronize the frame-only cases.
		f.frame(resumed, true);
		f.assertWindow(2);
		f.frame(resumed + 25, true);
		f.assertWindow(3); // No new position callback is needed to resume scrolling.
		f.move(0, -100, resumed + 30);
		assertEquals(pinned, f.snapshot().radial().pointer(), "the first callback supplies a baseline, not travel");
		f.move(0, -1, resumed + 35);
		assertEquals(pinned.y() - 1, f.snapshot().radial().pointer().y(), 1e-9, "the next delta uses the current GUI scale");
		f.moveToListY(f.listPanel().centerY(), resumed + 40);
		f.release(resumed + 50);
		f.assertInventoryExit(request, "row5");
		assertTrue(f.creates().isEmpty());
	}

	@Test void losingFocusBeforeReleaseAbortsEvenOverAValidRow() {
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(30);
		f.pushToBottom(700);
		f.frame(750, true);
		f.moveToListY(f.listPanel().centerY(), 760);
		assertTrue(f.snapshot().inventoryView().selectedRowCommittable());
		f.access.focus = false;
		f.release(780);
		f.access.focus = true;
		f.frame(800, false);
		assertTrue(f.access.disposals > 0);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertEquals(0, f.inventory.stats().previewChannels());
		assertTrue(f.selects().isEmpty()); assertTrue(f.creates().isEmpty()); assertTrue(removals(f).isEmpty());
	}

	@Test void freeGeometryResizeAndBatchArrivalShareOneFinalMeasurement() {
		@NotNull Fixture f = new Fixture();
		f.openListRows(List.of());
		assertNull(f.snapshot().inventory().selectedKey());
		f.access.visibleRows = 7;
		f.inventoryUpdate(700, 9, 1, 2, stoneRows(7));
		f.release(700);
		assertEquals(1, f.selects().size());
		assertEquals("row3", f.selects().getFirst().entryKey(), "the final capacity selects the center of seven rows");
		assertTrue(f.creates().isEmpty());
	}

	@Test void freeResizeAndAppendPreserveTheOriginalFractionalWindowSlot() {
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(11);
		f.scroll(-5, 650);
		f.assertWindow(5); // Acceleration is explicitly off.
		f.scroll(0.25, 660);
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		f.moveToListY(panel.rowsTop() + panel.rowHeight() / 2, 670);
		assertEquals(5, f.snapshot().inventory().selectedIndex());
		f.assertWindow(4.75);
		f.access.visibleRows = 7;
		f.inventoryUpdate(700, 9, 1, 2, List.of(row("newA", 5), row("newB", 4)));
		f.frame(700, true);
		assertEquals("ITEM:row5", f.snapshot().inventory().selectedKey());
		assertEquals(5, f.snapshot().inventory().selectedIndex());
		f.assertWindow(4.75); // Applying the resize before the append alone would clamp this to four.
		assertEquals("ITEM:row5", f.snapshot().inventoryView().rows().get(5).key());
	}

	@Test void freeInventoryPaintAndSnapshotOnlyReadLayout() throws ReflectiveOperationException {
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(30);
		f.pushToBottom(700);
		f.frame(750, true);
		f.assertWindow(2);
		f.inventoryUpdate(790, 9, 1, 2, List.of(row("row4", 555)));
		f.assertWindow(2);
		f.access.font = RecordingWheelGraphics::markerFont;
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		f.runtime.drawSelector(graphics);
		f.assertWindow(2);
		assertEquals(996L, f.snapshot().inventoryView().rows().stream()
			.filter(value -> value.key().equals("ITEM:row4")).findFirst().orElseThrow().count(),
			"snapshot and paint must not refresh session content");
		f.frame(800, true);
		f.assertWindow(4);
		assertEquals(555L, f.snapshot().inventoryView().rows().stream()
			.filter(value -> value.key().equals("ITEM:row4")).findFirst().orElseThrow().count());
	}

	@Test void freeRootInputDoesNotRefreshSessionPreviewBeforeTheFrame() {
		@NotNull Fixture f = new Fixture();
		// Keep HEALTH/MAX_HEALTH genuinely server-delivered; the fixture reader otherwise resolves them locally.
		f.previewObserve = false;
		f.reset(2, Set.of(PresentationBasic.HEALTH, PresentationBasic.MAX_HEALTH));
		f.press(0);
		@NotNull PresentationPreviewC2SPacket request = f.sent.stream().filter(p -> p instanceof PresentationPreviewC2SPacket q
			&& q.kind() == PresentationPreviewC2SPacket.Kind.READ).map(p -> (PresentationPreviewC2SPacket) p).findFirst().orElseThrow();
		f.frame(250, true);
		f.prime();
		f.enter("content", 260);
		assertTrue(f.menu().choices().stream().noneMatch(choice -> choice.id().contains(":property:")));
		f.runtime.onPresentationPreview(PresentationPreviewS2CPacket.result(request, new PresentationSection(PresentationBasic.ID, 1,
			Map.of(PresentationBasic.HEALTH, new PresentationValue.NumberValue(14),
				PresentationBasic.MAX_HEALTH, new PresentationValue.NumberValue(20)), false)));
		f.move(1, 0, 450);
		assertTrue(f.menu().choices().stream().noneMatch(choice -> choice.id().contains(":property:")),
			"non-inventory input does not rebuild the session content");
		f.frame(480, true);
		assertTrue(f.menu().choices().stream().anyMatch(choice -> choice.id().contains(":property:")),
			"the normal frame applies the completed preview");
	}

	@Test void freeReleaseRevocationExitEndsTheInteractionWithoutParentCommit() {
		@NotNull Fixture f = new Fixture();
		f.openList();
		long request = f.request();
		f.clock(700);
		f.inventory.accept(InventoryS2CPacket.previewState(nx.pingwheel.common.presentation.inventory.InventoryResourceKind.ITEM,
			7, 100, 1, request, 2, 0, InventoryS2CPacket.PreviewPhase.SCAN,
			InventoryS2CPacket.PreviewCondition.FAILED,
			nx.pingwheel.common.presentation.inventory.InventoryFailureReason.SOURCE_UNAVAILABLE).stamp(100, 1));
		f.release(700);
		assertTrue(f.selects().isEmpty());
		assertTrue(f.creates().isEmpty());
		assertTrue(removals(f).isEmpty());
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertEquals(0, f.inventory.stats().previewChannels());
	}

	@Test void fullMappingListReleaseKeepsItsEstablishedReleasePath() {
		ClientConfig.HANDLER.getConfig().getSpatialSelector().setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		@NotNull Fixture f = new Fixture();
		f.openList();
		f.clock(700);
		f.inventory.accept(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, f.request(), null, 10, 2, 2, 0, 1, true,
			InventoryS2CPacket.Status.READY, 0, List.of(row("opaque", 42))).stamp(100, 1));
		f.release(700);
		assertTrue(f.selects().isEmpty(), "full mapping keeps the existing unrefreshed release behavior");
		assertTrue(f.creates().isEmpty());
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void fullMappingReleaseAtForwardUsesTheNewRowUntilTheRestartedDwellOpensItsMenu(boolean completeDwell) {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		settings.setContentIntentEnabled(true);
		settings.setStroke(64);
		settings.setDeadzone(24);
		settings.setReduceMotion(true);
		@NotNull Fixture f = new Fixture();
		f.openListRows(stoneRows(3));
		long request = f.request();
		assertEquals("ITEM:row0", f.snapshot().inventory().selectedKey());
		double forward = f.snapshot().inventoryView().backLeft() ? 1 : -1;
		f.move(forward * (f.listPanel().width() / 2 + f.snapshot().settings().stroke() + 1), 0, 700);
		assertNotNull(f.snapshot().inventoryView().mapping().intentDwell());
		f.scroll(-0.5, 800);
		assertEquals("ITEM:row1", f.snapshot().inventory().selectedKey(), "the half step immediately selects the lower row");
		long due = 800 + FIXTURE_DWELL_MILLIS;
		f.frame(due - 1, true);
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		assertTrue(f.snapshot().inventoryView().selectedRowCommittable());
		if (completeDwell) {
			f.frame(due, true);
			assertEquals("ITEM:row1", f.snapshot().inventoryView().retainedRowKey());
			assertEquals(f.menu().origin(), f.snapshot().radial().pointer());
			f.release(due); // The newly opened menu's deadzone must not fall through to a list SELECT.
			f.assertInventoryExit(request, null);
		} else {
			f.release(due - 1);
			f.assertInventoryExit(request, "row1");
			assertEquals("attention", f.selects().getFirst().pingType());
		}
		assertTrue(f.creates().isEmpty());
	}

	@Test void freeInputAppliesCompletedPreviewWithoutAdvancingTheEdgeClock() {
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(30);
		f.pushToBottom(700);
		f.frame(750, true);
		f.assertWindow(2);

		f.inventoryUpdate(770, 9, 1, 2, List.of(row("row4", 555)));
		f.scroll(0, 770);
		assertEquals(555L, f.snapshot().inventoryView().rows().stream()
			.filter(value -> value.key().equals("ITEM:row4")).findFirst().orElseThrow().count());
		f.assertWindow(2);

		f.inventoryUpdate(790, 9, 1, 3, List.of(row("row4", 556)));
		f.runtime.onMouseMove(1, f.rawX, f.rawY);
		assertEquals(556L, f.snapshot().inventoryView().rows().stream()
			.filter(value -> value.key().equals("ITEM:row4")).findFirst().orElseThrow().count());
		f.assertWindow(2);

		f.frame(800, true);
		f.assertWindow(4);
	}

	@ParameterizedTest @CsvSource({"-1, 799, false", "1, 800, false", "-1, 801, false", "1, 801, true"})
	void freeEdgeScrollsOnEitherSideThroughTheFormerIdleLimitAndAStall(int side, int idleMillis, boolean frameAtLimit) {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setStroke(40); settings.setDeadzone(24);
		@NotNull Fixture f = freeEdgeFixture();
		f.openList(30);
		@NotNull SpatialInventoryLayout panel = f.listPanel();
		f.moveToListY(panel.rowsBottom() + 10, 700);
		f.move(side * (panel.width() / 2 + 30), 0, 700); // Side intent, short of the navigation stroke.
		f.frame(750, true);
		f.assertWindow(0.3); // The entire 50 ms counts at 3 rows/s times the held 2x rate.
		f.frames(800, 1450, true);
		f.assertWindow(4.5);
		if (frameAtLimit) f.frame(1500, true);
		// Extend the push within the same constant-speed region, without restarting the clock.
		f.moveToPanel(panel.centerX(), panel.rowsBottom() + 20, 700 + idleMillis);
		f.frame(1525, true);
		double afterExtension = frameAtLimit ? 4.95 : 4.8; // 75 ms over two frames or one capped 50 ms frame.
		f.assertWindow(afterExtension);
		f.pushToBottom(1525);
		f.frame(2525, true);
		f.assertWindow(afterExtension + 2);
		f.frame(2575, true);
		f.assertWindow(afterExtension + 4);
	}

	@Test void freeListReleaseRefreshesCurrentPreviewBeforeSelectAndClose() {
		@NotNull Fixture f = new Fixture();
		f.openList();
		long request = f.request();
		f.clock(705);
		f.inventory.accept(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, request, null, 10, 2, 2, 0, 1, true,
			InventoryS2CPacket.Status.READY, 0, List.of(row("opaque", 42))).stamp(100, 1));
		f.release(710);
		f.assertInventoryExit(request, "opaque");
		@NotNull InventoryC2SPacket selected = f.selects().getFirst();
		assertEquals(10, selected.baselineId(), "release validated the live preview before dispatch");
		assertEquals(2, selected.stateRevision());
		assertTrue(f.creates().isEmpty());
	}

	@Test void longHeldSelectorDoesNotAutoCloseAndReleaseStillSelectsRow() {
		Fixture f = new Fixture(); f.openList(); long request = f.request(); f.release(10250);
		assertEquals(1, f.selects().size()); assertEquals("opaque", f.selects().getFirst().entryKey()); assertEquals(request, f.selects().getFirst().requestId());
		assertTrue(f.creates().isEmpty()); assertEquals(1, f.validations.size());
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase()); assertEquals(0, f.inventory.stats().previewChannels());
	}
	@Test void resetImmediatelyBeforeReleaseCannotSelectAndLatePreviewCannotRevive() {
		Fixture f = new Fixture(); f.openList(); long request = f.request(); f.runtime.abort(); f.release(700);
		f.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, request, null, 9, 1, 2, 0, 1, true,
			InventoryS2CPacket.Status.READY, 0, List.of(new InventoryS2CPacket.Entry("late", "minecraft:stone", "Stone", null, 8, 2, false, null))).stamp(100, 1));
		assertTrue(f.selects().isEmpty()); assertTrue(f.creates().isEmpty()); assertEquals(0, f.inventory.stats().previewChannels());
	}
	@Test void policyResetImmediatelyBeforeListReleaseBlocksOldOpaqueReferenceWithoutPlainRetry() {
		@NotNull Fixture f = new Fixture(); f.openList(); f.reset(2, Set.of());
		assertTrue(f.runtime.selectorSnapshot().isPresent(), "a same-epoch reset keeps the frozen Preview request");
		assertFalse(f.access.grabbed);
		f.release(700);
		assertTrue(f.selects().isEmpty()); assertTrue(f.creates().isEmpty()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertTrue(removals(f).isEmpty()); assertTrue(f.access.grabbed);
	}

	@Test void systemCursorRequiresTheActualPreciseLeafPaintAndDoesNotConfirmAnUnpaintedRefresh() {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		int previousPeriod = settings.getPreciseCapturePeriodTicks();
		try {
			settings.setPreciseCapturePeriodTicks(1);
			@NotNull Fixture f = systemCursorFixture();
			f.press(0); f.frame(250, true); f.paint(); f.release(255);
			f.access.snapshot = STONE;
			f.pointSystemChoice("precise"); f.click(260); f.frame(270, false);
			f.runtime.acknowledgeSelectorPaint(f.snapshot(), Set.of("precise:entity_block"));
			f.pointSystemChoice("precise:block"); f.click(280);
			assertTrue(f.creates().isEmpty(), "painting another leaf cannot admit this one");
			f.paint();
			f.access.snapshot = TargetSnapshotFactory.block(DIMENSION, 20, 5, 6, "minecraft:stone", false, BlockFace.SOUTH);
			f.tick(300); f.click(310);
			assertEquals(2, f.access.liveRequests.size()); assertEquals(1, f.creates().size());
			assertEquals(STONE.target(), f.creates().getFirst().target());
		} finally { settings.setPreciseCapturePeriodTicks(previousPeriod); }
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void releasedClickOnlyWheelRefreshesPreciseAndConfirmsOnlyThePaintedCandidate(boolean releaseBeforeEntry) {
		@NotNull SpatialSelectorSettings settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		int previousPeriod = settings.getPreciseCapturePeriodTicks();
		try {
			settings.setPreciseCapturePeriodTicks(1);
			@NotNull Fixture f = new Fixture();
			f.press(0); f.frame(250, true); f.prime();
			if (releaseBeforeEntry) f.release(260);
			f.access.snapshot = STONE;
			f.clickChoice("precise", 270);
			assertEquals(1, f.access.liveRequests.size(), "navigation starts the first live cast immediately");
			if (!releaseBeforeEntry) f.release(275);
			f.clickChoice("precise:block", 280);
			assertTrue(f.creates().isEmpty(), "a capture without paint cannot be confirmed");
			f.paint();
			f.access.snapshot = TargetSnapshotFactory.block(DIMENSION, 20, 5, 6, "minecraft:stone", false, BlockFace.SOUTH);
			f.tick(300);
			assertEquals(2, f.access.liveRequests.size());
			f.click(310); f.tick(350);
			assertEquals(1, f.creates().size()); assertEquals(STONE.target(), f.creates().getFirst().target());
			assertEquals(2, f.access.liveRequests.size(), "neither confirmation nor the next tick re-casts");
			assertEquals(1, f.access.captures);
		} finally { settings.setPreciseCapturePeriodTicks(previousPeriod); }
	}
	@Test void preciseReleaseConsumesPaintedLiveCandidateWithoutOrdinaryRecaptureOrReleaseCast() {
		Fixture f = new Fixture(); f.access.supplements = List.of(STONE); f.press(0); f.frame(250, true); f.prime(); f.enter("precise", 260);
		f.focus("precise:block", 460); f.paint(); f.access.snapshot = CHEST; f.release(470);
		assertEquals(STONE.target(), f.creates().getFirst().target()); assertEquals(1, f.access.captures); assertEquals(1, f.validations.size());
		assertEquals(1, f.access.liveRequests.size());
	}
	@Test void nearerPreciseContactWithoutFacePreservesPressFaceForOrdinaryInventoryContent() {
		Fixture f = new Fixture();
		TargetSnapshot noFaceChest = TargetSnapshotFactory.block(DIMENSION, 1, 2, 3, "minecraft:chest", true);
		f.access.supplements = List.of(noFaceChest);
		f.access.supplementHit = new WorldVector(0.1, 2, 3);
		f.press(0); f.inventoryRows(); f.frame(250, true); f.prime(); f.enter("content", 260);
		assertEquals(BlockFace.WEST, f.sent.stream().filter(packet -> packet instanceof InventoryC2SPacket p
			&& p.kind() == InventoryC2SPacket.Kind.OPEN).map(packet -> ((InventoryC2SPacket) packet).face()).findFirst().orElseThrow());
		SpatialController.ChoiceView inventory = f.menu().choices().stream()
			.filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow();
		assertFalse(inventory.disabled(), "Precise contact provenance must not erase the press-time inventory face");
		f.enter(inventory.id(), 460); f.release(700);
		assertEquals(1, f.selects().size()); assertTrue(f.creates().isEmpty());
	}
	@Test void broadBlockSlotKeepsBehindChestSeparateFromOrdinaryEntityBlock() {
		Fixture front = new Fixture(); front.access.supplements = List.of(BEHIND_CHEST);
		front.press(0); front.frame(250, true); front.prime(); front.enter("precise", 260);
		assertFalse(disabled(front, "precise:entity_block")); assertFalse(disabled(front, "precise:block"));
		front.focus("precise:entity_block", 460); front.paint(); front.release(470);
		assertEquals(CHEST.target(), front.creates().getFirst().target()); assertEquals("attention", front.creates().getFirst().pingType());

		Fixture behind = new Fixture(); behind.access.supplements = List.of(BEHIND_CHEST);
		behind.press(0); behind.frame(250, true); behind.prime(); behind.enter("precise", 260);
		behind.focus("precise:block", 460); behind.paint(); behind.release(470);
		assertEquals(BEHIND_CHEST.target(), behind.creates().getFirst().target());
		assertEquals("attention", behind.creates().getFirst().pingType());
	}
	@Test void externalBlockPressWithProviderLocalFaceOpensSelectorAndReleasesItsOwnTarget() {
		Fixture f = new Fixture();
		TargetSnapshot external = TargetSnapshotFactory.externalBlockCandidate(DIMENSION, "sable", "minecraft:chest",
			"opaque-locator", true, BlockFace.WEST);
		f.access.snapshot = external;
		f.press(0); f.frame(250, true);
		assertTrue(f.runtime.selectorSnapshot().isPresent(), "an external block target actually opens the selector");
		assertEquals(BlockFace.WEST, f.sent.stream().filter(packet -> packet instanceof InventoryC2SPacket p
			&& p.kind() == InventoryC2SPacket.Kind.OPEN).map(packet -> ((InventoryC2SPacket) packet).face())
			.findFirst().orElseThrow(), "the frozen provider-local face is the preview read scope");
		f.prime(); f.enter("intent", 260); f.focus("intent:attention", 460); f.release(470);
		assertEquals(1, f.creates().size());
		assertEquals(external.target(), f.creates().getFirst().target());
		assertEquals("attention", f.creates().getFirst().pingType());
		assertEquals(1, f.validations.size());
	}

	@Test void selectorsOpenAndReleaseTheFrozenTargetWithoutPressTimeCandidateEvidence() {
		Fixture f = new Fixture();
		f.access.attachAcquisition = false;
		f.press(0); f.frame(250, true);
		assertTrue(f.runtime.selectorSnapshot().isPresent(), "an ordinary capture without supplements still opens the selector");
		f.prime(); f.enter("intent", 260); f.focus("intent:attention", 460); f.release(470);
		assertEquals(1, f.creates().size());
		assertEquals(CHEST.target(), f.creates().getFirst().target());
		assertEquals("attention", f.creates().getFirst().pingType());
	}

	@Test void broadEntitySlotKeepsBehindDroppedItemSeparateFromOrdinaryDroppedItem() {
		Fixture front = new Fixture(); front.access.snapshot = ITEM; front.access.supplements = List.of(BEHIND_ITEM);
		front.press(0); front.frame(250, true); front.prime(); front.enter("precise", 260);
		assertFalse(disabled(front, "precise:dropped_item")); assertFalse(disabled(front, "precise:entity"));
		front.focus("precise:dropped_item", 460); front.paint(); front.release(470);
		assertEquals(ITEM.target(), front.creates().getFirst().target()); assertEquals("loot", front.creates().getFirst().pingType());

		Fixture behind = new Fixture(); behind.access.snapshot = ITEM; behind.access.supplements = List.of(BEHIND_ITEM);
		behind.press(0); behind.frame(250, true); behind.prime(); behind.enter("precise", 260);
		behind.focus("precise:entity", 460); behind.paint(); behind.release(470);
		assertEquals(BEHIND_ITEM.target(), behind.creates().getFirst().target());
		assertEquals("loot", behind.creates().getFirst().pingType());
	}
	@Test void targetGoneIsFeedbackOnlyAndClosesPreview() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.enter("intent", 260); f.focus("intent:attention", 460);
		f.gone = true; f.release(470); assertTrue(f.creates().isEmpty()); assertEquals(1, f.errors.size()); assertEquals(0, f.inventory.stats().previewChannels());
	}
	@ParameterizedTest @ValueSource(strings = {"throttle", "unready", "transport", "gone"})
	void declinedDefaultReceiptCannotLaunchDeferredInteractionOrQueueCreate(String decline) {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture(new ClientRateLimitPolicy(1, 1000), !decline.equals("unready"));
		if (decline.equals("throttle")) { f.press(0); f.release(1); f.runtime.abort(); f.sent.clear(); }
		else f.runtime.applyRateLimitPolicy(new ClientRateLimitPolicy(10, 1000));
		int capturesBefore = f.access.captures;
		f.fail = decline.equals("transport"); f.gone = decline.equals("gone"); f.access.pending = true;
		f.press(20); f.release(30); f.press(300); f.release(310); f.access.completions.getLast().run(); f.frame(320, false); f.frame(3000, false);
		assertEquals(capturesBefore + 1, f.access.captures); assertTrue(f.creates().isEmpty()); assertFalse(f.runtime.hasCompatibilityState()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}
	@Test void successfulDefaultReceiptAloneLaunchesDeferredFrozenRay() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); f.release(10);
		CapturedRay secondRay = new CapturedRay(new WorldVector(1, 1, 1), new WorldVector(1, 0, 0)); f.access.ray = secondRay;
		f.press(300); f.release(310); f.access.ray = CapturedRay.defaultRay(); f.access.completions.getFirst().run(); f.frame(320, false);
		assertEquals(2, f.access.captures); assertEquals(secondRay, f.access.capturedRay); assertEquals(1, f.creates().size());
		f.access.completions.getLast().run(); f.frame(330, false); assertEquals(2, f.creates().size());
	}
	@Test void deferredHoldUnpingsTheMarkerFromItsOwnPhysicalEdgeNotTheDispatchFrame() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture();
		f.runtime.onPresentationPacket(markerCreated(MARKER_B, OWNER, STONE, "block"));
		f.access.pending = true;
		f.press(0); f.release(10);

		// This press is outside the compatibility slice; the first create has not dispatched yet.
		f.access.ray = SIDE_RAY;
		f.access.candidates = List.of(forwardMarker(MARKER_A), ownCandidate(MARKER_B, 22, 0, 0));
		f.press(300);
		assertEquals(1, f.access.captures);
		assertTrue(f.creates().isEmpty()); assertTrue(removals(f).isEmpty());

		f.access.candidates = List.of(forwardMarker(MARKER_A), ownCandidate(MARKER_C, 22, 0, 0));
		f.access.ray = CapturedRay.defaultRay();
		f.access.pending = false; f.access.completions.getFirst().run(); f.frame(340, true);
		assertEquals(1, f.creates().size());
		assertEquals(2, f.access.captures); assertEquals(SIDE_RAY, f.access.capturedRay);
		f.frame(550, true); f.prime(); f.focus("cancel-marker", 560);
		assertTrue(removals(f).isEmpty());
		f.release(570);
		assertEquals(List.of(MARKER_B), removals(f));
		assertEquals(1, f.creates().size());
	}
	@Test void resizeCaptureAndInvalidDimensionsReprimeWithoutSyntheticTravelAndScrollIsOwned() {
		Fixture f = new Fixture(); assertFalse(f.runtime.onMouseScroll(1, 0, 1)); f.press(0); f.frame(250, true); f.prime();
		f.move(10, 0, 260); var before = f.snapshot().radial().pointer();
		f.access.validFrame = false; f.move(500, 500, 270); assertFalse(f.runtime.onMouseScroll(1, 0, 1));
		f.access.validFrame = true; f.move(500, 500, 280); assertEquals(before, f.snapshot().radial().pointer());
		f.access.frame = new NativeSelectorInput.Frame(1, 1000, 700, 1000, 700, true, false); f.move(500, 500, 290);
		assertEquals(before, f.snapshot().radial().pointer()); assertTrue(f.runtime.onMouseScroll(1, 0, 1)); assertFalse(f.runtime.onMouseScroll(2, 0, 1));
		f.runtime.abortForScreenTransition(); assertTrue(f.access.screenDisposal); assertFalse(f.runtime.onMouseScroll(1, 0, 1));
	}
	@Test void cursorEntryPreservesTheOwnedRuntimeBaselineAndExplicitResetStillReprimes() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime();
		f.runtime.onMouseCursorEntered(); f.move(10, -5, 260);
		assertEquals(new SpatialController.Point(10, -5), f.snapshot().radial().pointer());
		f.runtime.onMouseCursorEntered(); f.move(3, 2, 270);
		assertEquals(new SpatialController.Point(13, -3), f.snapshot().radial().pointer());
		f.runtime.rePrimeSelectorInput(); f.move(1000, 1000, 280);
		assertEquals(new SpatialController.Point(13, -3), f.snapshot().radial().pointer());
		f.move(3, 2, 290); assertEquals(new SpatialController.Point(16, -1), f.snapshot().radial().pointer());
		f.runtime.onMouseDisplayResized(); f.move(1000, 1000, 300);
		assertEquals(new SpatialController.Point(16, -1), f.snapshot().radial().pointer());
		f.move(2, 1, 310); assertEquals(new SpatialController.Point(18, 0), f.snapshot().radial().pointer());
	}
	@Test void cursorEntryDuringNativeHandoffOrInvalidFrameClearsTheRuntimeBaselineWithoutMovementCallback() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.move(10, 5, 260);
		var before = f.snapshot().radial().pointer();
		f.access.nativeOwned = false; f.runtime.onMouseCursorEntered(); f.access.nativeOwned = true;
		f.move(1000, 1000, 270); assertEquals(before, f.snapshot().radial().pointer());
		f.move(3, 2, 280); assertEquals(new SpatialController.Point(before.x() + 3, before.y() + 2), f.snapshot().radial().pointer());
		before = f.snapshot().radial().pointer();
		f.access.validFrame = false; f.runtime.onMouseCursorEntered(); f.access.validFrame = true;
		f.move(1000, 1000, 290); assertEquals(before, f.snapshot().radial().pointer());
		f.move(3, 2, 300); assertEquals(new SpatialController.Point(before.x() + 3, before.y() + 2), f.snapshot().radial().pointer());
	}
	@Test void nativeCaptureHandoffWithoutVanillaGrabChangeGatesBothRuntimeCallbackPaths() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.move(10, 5, 260);
		var before = f.snapshot().radial().pointer(); f.access.nativeOwned = false;
		f.move(1000, 1000, 270); assertEquals(before, f.snapshot().radial().pointer());
		assertFalse(f.runtime.onMouseScroll(1, 2, 0)); assertFalse(f.runtime.onMouseScroll(1, 0, 1));
		assertFalse(f.access.grabbed, "native ownership is independent of vanilla camera capture");
		f.access.nativeOwned = true; f.prime(); f.move(10, 5, 280);
		assertEquals(new SpatialController.Point(before.x() + 10, before.y() + 5), f.snapshot().radial().pointer());
		assertTrue(f.runtime.onMouseScroll(1, 2, 0));
	}
	@Test void propertyCreatePreservesAddressObservedValueAnnotationAndWholeMarkerType() {
		Fixture f = new Fixture(); f.access.snapshot = TargetSnapshotFactory.entity(DIMENSION, new UUID(5, 6), "minecraft:pig");
		f.reset(2, Set.of(PresentationBasic.HEALTH, PresentationBasic.MAX_HEALTH));
		f.press(0); f.frame(250, true); f.prime(); f.enter("content", 260);
		String property = f.menu().choices().stream().filter(choice -> choice.label().contains(PresentationBasic.HEALTH))
			.findFirst().orElseThrow().id(); f.focus(property, 460);
		f.propertyValue = 9; f.release(470);
		var create = f.creates().getFirst(); var selection = create.properties().getFirst();
		assertEquals(PresentationPropertyRef.root(PresentationBasic.ID, PresentationBasic.HEALTH), selection.ref());
		assertEquals(new PresentationValue.NumberValue(7), selection.observedValue(), "release authorizes but never substitutes a fresh observation");
		assertEquals("attention", selection.pingTypeId()); assertEquals("attention", create.pingType()); assertEquals(1, f.creates().size());
	}
	@Test void deniedPropertyAfterResetCannotFallBackToPlainCreate() {
		Fixture f = new Fixture(); f.access.snapshot = TargetSnapshotFactory.entity(DIMENSION, new UUID(5, 6), "minecraft:pig");
		f.reset(2, Set.of(PresentationBasic.HEALTH, PresentationBasic.MAX_HEALTH));
		f.press(0); f.frame(250, true); f.prime(); f.enter("content", 260);
		String property = f.menu().choices().stream().filter(choice -> choice.label().contains(PresentationBasic.HEALTH))
			.findFirst().orElseThrow().id(); f.focus(property, 460); f.reset(3, Set.of()); f.release(470);
		assertTrue(f.creates().isEmpty()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}
	@Test void localToggleCommitsOnceWithoutValidationPacketOrCancellation() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.enter("settings", 260);
		f.focus("settings:FLUIDS", 460); f.release(470); f.release(480);
		assertEquals(List.of(SelectorIntent.CaptureToggle.FLUIDS), f.access.toggles); assertTrue(f.creates().isEmpty());
		assertTrue(f.validations.isEmpty()); assertTrue(removals(f).isEmpty()); assertEquals(0, f.inventory.stats().previewChannels());
	}
	@Test void actuallyOpenedMenuDoesNotSeedCompatibilityAfterClose() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.enter("intent", 260);
		f.focus("intent:attention", 460); f.release(470); assertFalse(f.runtime.hasCompatibilityState());
		f.press(480); f.release(490); assertEquals(2, f.creates().size()); assertEquals(2, f.access.captures);
	}
	@Test void throttleOnSelectedListIsSingleUseAndNeverQueuedOrRetriedAsCreate() {
		Fixture f = new Fixture(new ClientRateLimitPolicy(1, 1000), true);
		f.openList();
		long other = f.inventory.open((nx.pingwheel.common.domain.Target.BlockTarget) CHEST.target(), BlockFace.NORTH, "entity_block");
		f.runtime.onInventoryPacket(InventoryS2CPacket.opened(7, 100, 1, other, 3));
		f.runtime.onInventoryPacket(InventoryS2CPacket.data(InventoryS2CPacket.Kind.PREVIEW, 7, other, null, 8, 1, 1, 0, 1, true,
			InventoryS2CPacket.Status.READY, 0, List.of(new InventoryS2CPacket.Entry("other", "minecraft:stone", "Stone", null, 4, 1, false, null))).stamp(100, 1));
		assertEquals(ClientInventory.DispatchOutcome.SENT, f.runtime.dispatchInventory(f.inventory.selectable(other).getFirst(), "attention"));
		f.release(700); f.frame(2000, false);
		assertEquals(1, f.selects().size()); assertEquals(other, f.selects().getFirst().requestId()); assertTrue(f.creates().isEmpty());
		assertEquals(1, f.inventory.stats().previewChannels(), "cleanup closes only the selector-owned request");
	}
	@Test void heldPreviewResponseUsesRuntimeForwarderAndLateResponseAfterAbortCannotRevive() {
		Fixture f = new Fixture(); f.press(0);
		var request = f.sent.stream().filter(p -> p instanceof PresentationPreviewC2SPacket q
			&& q.kind() == PresentationPreviewC2SPacket.Kind.READ).map(p -> (PresentationPreviewC2SPacket) p).findFirst().orElseThrow();
		var reply = PresentationPreviewS2CPacket.result(request, new PresentationSection(PresentationBasic.ID, 1,
			Map.of(PresentationBasic.NAME, new PresentationValue.Text("{\"text\":\"Actual chest\"}")), false));
		f.runtime.onPresentationPreview(reply);
		assertEquals(new PresentationValue.Text("{\"text\":\"Actual chest\"}"), f.preview.projection().orElseThrow()
			.property(PresentationPropertyRef.root(PresentationBasic.ID, PresentationBasic.NAME)).orElseThrow().value());
		f.runtime.abort(); f.runtime.onPresentationPreview(reply); f.release(20); f.frame(400, false);
		assertTrue(f.preview.projection().isEmpty()); assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertTrue(f.creates().isEmpty());
	}
	@Test void lateOldCaptureCannotClearNewSelectorOrItsExactRequest() {
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); Runnable old = f.access.completions.getFirst(); f.runtime.abort();
		f.access.pending = false; f.press(100); long current = f.request(); f.frame(350, true);
		old.run(); assertTrue(f.runtime.selectorSnapshot().isPresent()); assertEquals(1, f.inventory.stats().previewChannels());
		f.release(360); assertEquals(0, f.inventory.stats().previewChannels());
		assertEquals(1, f.sent.stream().filter(p -> p instanceof InventoryC2SPacket c && c.kind() == InventoryC2SPacket.Kind.CLOSE && c.requestId() == current).count());
	}
	private static @NotNull Fixture openVirtualWheel(@NotNull WheelControlMode mode) {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setLongPressCompatibilityMode(true);
		config.getSpatialSelector().setWheelControlMode(mode);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.release(10); f.access.snapshot = STONE;
		f.press(115); f.release(116); f.press(230); f.release(231);
		f.frame(250, false); f.prime(); f.focus("danger", 260);
		assertTrue(f.runtime.hasCompatibilityState());
		assertEquals(1, f.creates().size(), "only the initial ordinary Ping may dispatch");
		return f;
	}

	private static @NotNull Fixture virtualWheelOverInventory(@NotNull WheelControlMode mode) {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setLongPressCompatibilityMode(true);
		config.getSpatialSelector().setWheelControlMode(mode);
		config.getSpatialSelector().setSubmenuHoverEnabled(false);
		@NotNull Fixture f = new Fixture();
		f.press(0); f.release(10); f.press(115); f.release(116); f.press(230); f.release(231);
		f.inventoryRows(5); f.frame(250, false); f.prime(); f.clickChoice("content", 260);
		@NotNull String list = f.menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory"))
			.findFirst().orElseThrow().id();
		f.focus(list, 340); f.frame(355, false);
		assertEquals(list, f.menu().focusId());
		return f;
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void ownedSystemClickOrScrollResolvesAnExpiredVirtualHoldWithoutClosingTheWheel(boolean scrollFirst) {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		@NotNull Fixture f = systemCursorFixture();
		f.press(0); f.release(10); f.press(115); f.release(116); f.press(230); f.release(231);
		f.frame(250, false); f.paint(); f.pointSystemChoice("intent");
		f.scroll(-1, 355);
		assertTrue(f.runtime.hasCompatibilityState(), "the exact slice still belongs to the virtual hold");
		if (scrollFirst) {
			f.scroll(-1, 356);
			assertFalse(f.runtime.hasCompatibilityState());
		}
		f.click(357);
		assertFalse(f.runtime.hasCompatibilityState()); assertTrue(f.access.systemCursor);
		assertEquals(2, f.snapshot().radial().menus().size());
		assertEquals(1, f.creates().size()); assertEquals(2, f.access.captures);
		f.press(365); f.release(370);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase()); assertEquals(2, f.access.captures);
	}

	@Test void overdueMixedClickReleasesTheVirtualWheelBeforeNavigatingIntoInventory() {
		@NotNull Fixture f = virtualWheelOverInventory(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		f.click(356);
		@NotNull PingInteractionPhase afterClick = f.runtime.phase();
		f.frame(357, false);
		assertTrue(f.selects().isEmpty(), () -> afterClick + " after click, then submitted " + f.selects().getFirst().entryKey());
		assertEquals(PingInteractionPhase.IDLE, afterClick);
		assertEquals(1, f.creates().size()); assertFalse(f.runtime.hasCompatibilityState());
	}

	@Test void exactSliceMixedClickCanNavigateButDoesNotExtendTheVirtualHold() {
		@NotNull Fixture f = virtualWheelOverInventory(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		f.click(355);
		assertTrue(f.snapshot().inventory().open()); assertTrue(f.selects().isEmpty());
		f.frame(356, false);
		f.assertInventoryExit(f.request(), "row2");
		assertEquals(1, f.creates().size());
	}

	@Test void overdueClickOnlyPressEndsVirtualRecognitionThenNavigatesTheSameWheel() {
		@NotNull Fixture f = virtualWheelOverInventory(WheelControlMode.LEFT_CLICK_ONLY);
		SpatialSelectorSession.@NotNull ContentFence fence = f.snapshot().contentFence();
		f.click(356);
		assertFalse(f.runtime.hasCompatibilityState());
		assertTrue(f.snapshot().inventory().open()); assertEquals(fence, f.snapshot().contentFence());
		f.frame(357, false);
		assertTrue(f.selects().isEmpty());
		f.click(360);
		f.assertInventoryExit(f.request(), "row2");
		assertEquals(1, f.creates().size());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void clickOnlyVirtualExpiryAdvancesEdgeScrollingOnlyOnRenderFrames(boolean clickFirst) {
		@NotNull ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setLongPressCompatibilityMode(true);
		config.getSpatialSelector().setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		@NotNull Fixture f = freeEdgeFixture();
		f.press(0); f.release(10); f.press(115); f.release(116); f.press(230); f.release(231);
		f.inventoryRows(30); f.frame(250, false); f.prime(); f.clickIntoList(260); f.frame(300, false);
		SpatialSelectorSession.@NotNull ContentFence fence = f.snapshot().contentFence();
		long request = f.request();
		assertEquals("ITEM:row2", f.snapshot().inventory().selectedKey());
		f.pushToBottom(305);
		f.frame(355, false);
		assertTrue(f.runtime.hasCompatibilityState(), "the last press is exactly one slice old");
		f.assertWindow(2);
		if (clickFirst) {
			f.click(380); // Empty space below the rows: observe expiry without presenting a frame.
			assertFalse(f.runtime.hasCompatibilityState());
			f.assertWindow(2);
		}
		f.frame(405, false);
		assertFalse(f.runtime.hasCompatibilityState());
		f.assertWindow(4);
		f.frame(455, false);
		f.assertWindow(6);
		assertEquals(fence, f.snapshot().contentFence());
		assertFalse(f.access.grabbed); assertEquals(1, f.inventory.stats().previewChannels());
		f.press(460); f.release(461);
		f.assertInventoryExit(request, null);
		assertEquals(1, f.creates().size()); assertEquals(2, f.access.captures);
	}

	@Test void escapeCancelsAnOverdueVirtualWheelBeforeExpiryCanConfirmDanger() {
		@NotNull Fixture f = openVirtualWheel(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		long request = f.request();
		assertEquals("danger", f.menu().focusId());
		f.clock(356); // First event past the slice, without a frame or click to resolve the hold.
		assertTrue(f.runtime.onWheelEscape(f.access.frame.window()));
		assertFalse(f.runtime.hasCompatibilityState());
		f.assertInventoryExit(request, null);
		f.frame(357, false);
		assertEquals(1, f.creates().size(), "only the original tap may dispatch");
		assertEquals(1, f.validations.size());
	}

	@Test void overdueMixedClickStillConfirmsThePreviouslyFocusedLeafExactlyOnce() {
		@NotNull Fixture f = openVirtualWheel(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		f.click(356);
		assertEquals(2, f.creates().size()); assertEquals("danger", f.creates().getLast().pingType());
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		f.frame(357, false); f.release(360);
		assertEquals(2, f.creates().size()); assertFalse(f.runtime.hasCompatibilityState());
	}

	@Test void mixedVirtualWheelConfirmsItsNavigatedLeafOnlyAfterTheSliceExpires() {
		@NotNull Fixture f = openVirtualWheel(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		f.clickChoice("intent", 270); f.clickChoice("intent:attention", 280);
		f.frame(355, false);
		assertEquals(1, f.creates().size());
		f.frame(356, false); f.release(370);
		assertEquals(2, f.creates().size()); assertEquals(STONE.target(), f.creates().getLast().target());
		assertEquals("attention", f.creates().getLast().pingType());
		assertFalse(f.runtime.hasCompatibilityState());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void virtualClickOnlyHoldIncludesTheExactSliceAndTheFirstLaterPressOnlyCancels(boolean expiryFrameFirst) {
		@NotNull Fixture f = openVirtualWheel(WheelControlMode.LEFT_CLICK_ONLY);
		SpatialSelectorSession.@NotNull ContentFence fence = f.snapshot().contentFence();
		long request = f.request();
		f.press(355); f.release(356); // Exactly one 125 ms slice from 230.
		f.frame(480, false);
		assertEquals(fence, f.snapshot().contentFence());
		assertTrue(f.runtime.hasCompatibilityState());
		if (expiryFrameFirst) {
			f.frame(481, false);
			assertEquals(fence, f.snapshot().contentFence(), "expiry releases the virtual hold, not the wheel");
			assertFalse(f.runtime.hasCompatibilityState());
		}
		f.press(482);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		f.release(490); f.frame(500, false);
		f.assertInventoryExit(request, null);
		assertEquals(1, f.creates().size()); assertEquals(2, f.access.captures); assertEquals(2, f.access.cancellationSamples);
		assertFalse(f.runtime.hasCompatibilityState());
	}

	@Test void clickDuringAVirtualHoldEndsTheSequenceBeforeItsPhysicalReleaseOrDeadline() {
		@NotNull Fixture f = openVirtualWheel(WheelControlMode.LEFT_CLICK_ONLY);
		f.press(300); f.click(310);
		assertFalse(f.runtime.hasCompatibilityState());
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		f.release(320);
		assertEquals(2, f.creates().size()); assertEquals(STONE.target(), f.creates().getLast().target());
		assertEquals("danger", f.creates().getLast().pingType());
		f.press(350); f.release(360); f.frame(500, false);
		assertEquals(3, f.creates().size(), "an adjacent fresh tap cannot extend an already confirmed hold");
		assertEquals("attention", f.creates().getLast().pingType());
		assertEquals(3, f.access.captures);
	}

	@Test void disablingCompatibilityAtTheClickBoundaryAbortsInsteadOfConfirming() {
		@NotNull Fixture f = openVirtualWheel(WheelControlMode.LEFT_CLICK_ONLY);
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(false);
		f.click(300);
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertFalse(f.runtime.hasCompatibilityState());
		assertEquals(1, f.creates().size()); assertEquals(1, f.validations.size());
	}

	@Test void rapidReceiptBackdatesOnlyTimeAndKeepsSecondPhysicalRay() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture(); f.press(0); f.release(10); assertEquals(1, f.creates().size());
		CapturedRay second = new CapturedRay(new WorldVector(5, 5, 5), new WorldVector(1, 0, 0)); f.access.ray = second;
		f.press(120); f.release(121); f.frame(240, false); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		f.press(245); f.release(246); f.frame(250, false); assertTrue(f.runtime.selectorSnapshot().isPresent());
		assertEquals(second, f.access.capturedRay); assertEquals(2, f.access.captures);
		f.prime(); f.focus("intent", 260); f.press(350); f.release(351); f.frame(440, false);
		f.focus("intent:attention", 460);
		f.frame(480, false); assertEquals(2, f.creates().size()); assertFalse(f.runtime.hasCompatibilityState());
	}
	@ParameterizedTest @ValueSource(booleans = {false, true})
	void virtualWheelUnpingsFromSecondPhysicalPressAndLaterClicksOnlyExtendIt(boolean pendingFirstCapture) {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture();
		f.runtime.onPresentationPacket(markerCreated(MARKER_B, OWNER, STONE, "block"));
		f.access.pending = pendingFirstCapture;
		f.press(0); f.release(10);
		f.access.ray = SIDE_RAY;
		f.access.candidates = List.of(forwardMarker(MARKER_A), ownCandidate(MARKER_B, 22, 0, 0));
		f.press(115); f.release(116);
		if (pendingFirstCapture) assertEquals(1, f.access.captures);
		assertTrue(removals(f).isEmpty());

		f.access.candidates = List.of(forwardMarker(MARKER_A), ownCandidate(MARKER_C, 22, 0, 0));
		if (pendingFirstCapture) {
			f.access.pending = false; f.access.completions.getFirst().run(); f.frame(200, false);
		}
		f.press(230); f.release(231); f.frame(250, false);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase(), "only timing is backdated to the first click");
		assertEquals(2, f.access.captures);
		f.prime(); f.focus("cancel-marker", 260);
		f.press(340); f.release(341); f.frame(400, false);
		assertTrue(f.runtime.selectorSnapshot().isPresent(), "the later click extended the virtual hold");
		assertTrue(removals(f).isEmpty(), "physical releases do not commit during the virtual hold");

		f.frame(466, false); f.frame(467, false);
		assertEquals(List.of(MARKER_B), removals(f));
		assertEquals(1, f.creates().size(), "only the first ordinary tap creates a ping");
		assertFalse(f.runtime.hasCompatibilityState());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void pressThatTerminatesAVirtualUnpingLocksBeforeItsLocalDismissal(boolean expiredMarkerStillNearest) {
		var config = ClientConfig.HANDLER.getConfig();
		config.setWheelHoldMillis(300);
		config.setLongPressCompatibilitySliceMillis(150);
		config.setLongPressCompatibilityMode(true);
		Fixture f = new Fixture();
		f.runtime.onPresentationPacket(markerCreated(MARKER_A, OWNER, CHEST, "entity_block"));
		f.runtime.onPresentationPacket(markerCreated(MARKER_B, OWNER, STONE, "block"));
		f.runtime.onPresentationPacket(expired(MARKER_A));
		var expiredA = f.runtime.store().marker(MARKER_A).orElseThrow();
		assertTrue(expiredA.isStale());
		assertTrue(f.runtime.store().renderMarkers().contains(expiredA));
		f.access.candidateAvailable = id -> f.runtime.store().marker(id).isPresent();
		f.access.candidates = List.of(ownCandidate(MARKER_B, 0, 0, 4), forwardMarker(MARKER_A));

		f.press(0); f.release(10);
		assertEquals(1, f.creates().size());
		f.press(100); f.release(101); f.press(225); f.release(226);
		f.frame(300, false); f.prime(); f.focus("cancel-marker", 310);
		assertTrue(f.runtime.store().marker(MARKER_A).isPresent());
		assertTrue(removals(f).isEmpty());
		if (!expiredMarkerStillNearest) {
			// The new press may legitimately pick B when A moved out before the edge.
			f.access.candidates = List.of(ownCandidate(MARKER_B, 0, 0, 4), ownCandidate(MARKER_A, 0, 0, -2));
		}

		// No frame after the final slice. The same edge ends the old wheel and starts a new hold.
		f.press(376);
		assertTrue(f.runtime.store().marker(MARKER_A).isEmpty(), "the previous wheel confirmed its own expired marker");
		assertTrue(f.runtime.store().marker(MARKER_B).orElseThrow().isSynchronized());
		assertTrue(removals(f).isEmpty(), "ending the old wheel is local and starting the new one sends nothing");
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase());

		f.frame(676, true); f.prime(); f.focus("cancel-marker", 685); f.release(690);
		assertEquals(expiredMarkerStillNearest ? List.of() : List.of(MARKER_B), removals(f),
			"the fresh wheel consumes the pre-dismissal choice, not the post-dismissal candidate list");
		assertTrue(f.runtime.store().marker(MARKER_B).orElseThrow().isSynchronized());
		assertEquals(1, f.creates().size());
	}
	@Test void spatialSettingsAreFrozenAtPressAndOpenWheelIgnoresElapsedTime() {
		var settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		settings.setStroke(70); Fixture f = new Fixture(); f.press(0); settings.setStroke(85); f.frame(250, true);
		assertEquals(70, f.snapshot().settings().stroke());
		f.frame(10250, true);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		assertTrue(f.runtime.selectorSnapshot().isPresent());
		assertTrue(f.selects().isEmpty()); assertTrue(f.creates().isEmpty());
	}
	@Test void gestureAwarenessEditAfterPressKeepsTheHeldWheelAndAppliesToTheNextPress() {
		var config = ClientConfig.HANDLER.getConfig();
		config.setGestureSkipHoldEnabled(true);
		Fixture f = new Fixture(); f.press(0);
		config.getSpatialSelector().setGestureAwarenessEnabled(true);
		f.move(-100, 0, 10); f.move(0, -20, 60); f.frame(75, true);
		assertFalse(f.snapshot().settings().gestureAwarenessEnabled(), "the held wheel keeps its press-time mode");
		assertEquals(1, f.snapshot().radial().menus().size(), "the held wheel still waits for dwell");
		assertEquals("intent", f.snapshot().radial().focusId());
		f.runtime.abort();
		f.press(200); f.move(-100, 0, 210); f.move(0, -20, 260); f.frame(275, true);
		assertTrue(f.snapshot().settings().gestureAwarenessEnabled(), "the next press snapshots the edited mode");
		assertEquals(2, f.snapshot().radial().menus().size(), "the next wheel enters the qualified turn without dwell");
		assertEquals("intent", f.menu().entryChoiceId());
	}
	@Test void invalidViewportCannotActuallyOpenAndReleaseStillUsesDefaultPath() {
		Fixture f = new Fixture(); f.access.validFrame = false; f.press(0); f.frame(500, true);
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		f.release(600); assertEquals(1, f.creates().size()); assertEquals("attention", f.creates().getFirst().pingType());
	}
	@Test void frozenTrailPreferencesConfigureActualNativeHistoryAndPaintStyleUntilNextHold() {
		var settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		int oldLength = settings.getTrailLength(), oldOpacity = settings.getTrailOpacity();
		boolean oldShown = settings.isShowTrail();
		try {
			settings.setTrailLength(19); settings.setTrailOpacity(31); settings.setShowTrail(true);
			Fixture f = new Fixture(); f.press(0);
			settings.setTrailLength(512); settings.setTrailOpacity(0); settings.setShowTrail(false);
			f.frame(250, true); f.prime();
			// Small alternating callbacks stay in the deadzone and cannot navigate or hit a viewport edge.
			for (int i = 0; i < 600; i++) f.move(i % 2 == 0 ? 1 : -1, 0, 260);
			assertEquals(19, f.snapshot().radial().trail().size(), "runtime tuning consumes the frozen cap, not live/default config");
			assertEquals(31, f.access.selectorStyle.trailOpacityPercent()); assertTrue(f.access.selectorStyle.showTrail());
			assertEquals(19, f.access.selectorStyle.trailLength(), "native painter and controller share the same bound");
			f.runtime.abort(); f.press(300); f.frame(550, true); f.prime();
			for (int i = 0; i < 600; i++) f.move(i % 2 == 0 ? 1 : -1, 0, 560);
			assertEquals(512, f.snapshot().radial().trail().size(), "new hold adopts edited max cap even with trail disabled");
			assertEquals(0, f.access.selectorStyle.trailOpacityPercent()); assertFalse(f.access.selectorStyle.showTrail());
			f.runtime.abort();
		} finally { settings.setTrailLength(oldLength); settings.setTrailOpacity(oldOpacity); settings.setShowTrail(oldShown); }
	}
	@Test void pressFreezesInventoryProportionsIntoTheActualNativePaintAndGeometryStyleUntilNextHold() {
		var settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		var oldWidth = settings.getInventoryMaxWidthFraction();
		var oldHeight = settings.getInventoryMaxHeightFraction();
		try {
			settings.setInventoryMaxWidthFraction(new BigDecimal("0.65"));
			settings.setInventoryMaxHeightFraction(new BigDecimal("0.85"));
			Fixture f = new Fixture(); f.press(0);
			settings.setInventoryMaxWidthFraction(new BigDecimal("0.20"));
			settings.setInventoryMaxHeightFraction(new BigDecimal("0.30"));
			f.frame(250, true);
			var held = f.access.selectorStyle;
			assertEquals(new BigDecimal("0.65"), f.snapshot().settings().inventoryMaxWidthFraction());
			assertEquals(new BigDecimal("0.85"), f.snapshot().settings().inventoryMaxHeightFraction());
			assertEquals(0.65, held.inventoryMaxWidthFraction(), "the production press path explicitly injects snapshot width into Style");
			assertEquals(0.85, held.inventoryMaxHeightFraction(), "the native geometry port receives the same frozen height as painting");
			f.access.frame = new NativeSelectorInput.Frame(1, 2000, 1400, 500, 350, true, false);
			f.frame(260, true);
			assertSame(held, f.access.selectorStyle, "resize cannot rebuild Style from the live preferences");
			f.runtime.abort(); f.press(300); f.frame(550, true);
			assertEquals(0.20, f.access.selectorStyle.inventoryMaxWidthFraction());
			assertEquals(0.30, f.access.selectorStyle.inventoryMaxHeightFraction());
			assertNotSame(held, f.access.selectorStyle, "the next physical hold adopts both edits");
			f.runtime.abort();
		} finally {
			settings.setInventoryMaxWidthFraction(oldWidth);
			settings.setInventoryMaxHeightFraction(oldHeight);
		}
	}
	@Test void pressFreezesHighContrastIntoTheActualNativePaintStyleUntilNextHold() {
		var settings = ClientConfig.HANDLER.getConfig().getSpatialSelector();
		boolean oldHighContrast = settings.isHighContrastEnabled();
		try {
			settings.setHighContrastEnabled(true);
			Fixture f = new Fixture(); f.press(0);
			settings.setHighContrastEnabled(false);
			f.frame(250, true);
			assertTrue(f.access.selectorStyle.highContrastEnabled(), "the active hold keeps its press-time style");
			f.runtime.abort(); f.press(300); f.frame(550, true);
			assertFalse(f.access.selectorStyle.highContrastEnabled(), "the next hold adopts the edited preference");
			f.runtime.abort();
		} finally { settings.setHighContrastEnabled(oldHighContrast); }
	}
	@ParameterizedTest @ValueSource(booleans = {false, true})
	void reentrantAbortInValidatorBlocksEveryReleasePacket(boolean menu) {
		Fixture f = new Fixture(); f.press(0);
		if (menu) { f.frame(250, true); f.prime(); f.enter("intent", 260); f.focus("intent:attention", 460); }
		f.validationHook = f.runtime::abort; f.release(menu ? 470 : 20);
		assertTrue(f.creates().isEmpty()); assertTrue(f.selects().isEmpty()); assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertEquals(0, f.inventory.stats().previewChannels());
	}

	@Test void ordinaryPressAStaysFrozenWhilePreciseLiveBThenUnpaintedCReleasesB() {
		Fixture f = new Fixture(); f.press(0); var pressRay = f.access.capturedRay; long request = f.request();
		f.access.ray = new CapturedRay(new WorldVector(10, 11, 12), new WorldVector(1, 0, 0)); f.access.snapshot = STONE;
		f.frame(250, true); assertEquals(0, f.access.liveRequests.size());
		f.prime(); f.enter("precise", 260); assertEquals(1, f.access.liveRequests.size());
		assertEquals(f.access.ray, f.access.liveRequests.getFirst().inputs().ray());
		assertEquals(pressRay, f.access.capturedRay); assertEquals(1, f.access.captures);
		f.focus("precise:block", 460); f.paint(); var painted = f.snapshot().preciseFrame();
		f.access.snapshot = TargetSnapshotFactory.block(DIMENSION, 20, 5, 6, "minecraft:stone", false, BlockFace.SOUTH);
		f.access.ray = new CapturedRay(new WorldVector(20, 21, 22), new WorldVector(0, 1, 0)); f.tick(465);
		assertEquals("precise:block", f.menu().focusId());
		assertNotEquals(painted.choices().get("precise:block").candidateId(), f.snapshot().preciseFrame().choices().get("precise:block").candidateId());
		assertEquals(1, f.inventory.stats().previewChannels()); assertEquals(request, f.request());
		f.release(470); assertEquals(STONE.target(), f.creates().getFirst().target());
		assertEquals(2, f.access.liveRequests.size(), "release does not cast"); assertEquals(1, f.access.captures);
		assertTrue(removals(f).isEmpty()); assertEquals(0, f.inventory.stats().previewChannels());

		Fixture ordinary = new Fixture(); ordinary.press(0); ordinary.access.snapshot = STONE; ordinary.frame(250, true);
		ordinary.prime(); ordinary.enter("intent", 260); ordinary.focus("intent:attention", 460); ordinary.release(470);
		assertEquals(CHEST.target(), ordinary.creates().getFirst().target()); assertTrue(ordinary.access.liveRequests.isEmpty());
	}

	@Test void frameIsNotPaintAndUnpaintedLiveCandidateNeverCommits() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.enter("precise", 260);
		f.focus("precise:entity_block", 460); f.frame(465, true); f.release(470);
		assertTrue(f.creates().isEmpty()); assertTrue(f.validations.isEmpty()); assertTrue(removals(f).isEmpty());
	}

	@Test void incompleteNativeAcquisitionDisablesEveryPreciseLeafWithoutUnfreezingOrdinaryCapture() {
		Fixture precise = new Fixture(); precise.press(0); precise.frame(250, true); precise.prime();
		precise.access.preciseIncomplete = true; precise.enter("precise", 260);
		for (String leaf : List.of("precise:dropped_item", "precise:entity", "precise:entity_block", "precise:block", "precise:location")) {
			assertTrue(disabled(precise, leaf), leaf);
		}
		precise.release(470); assertTrue(precise.creates().isEmpty());
		assertEquals(1, precise.access.captures);

		Fixture ordinary = new Fixture(); ordinary.press(0); ordinary.access.preciseIncomplete = true;
		ordinary.access.snapshot = STONE; ordinary.release(20);
		assertEquals(CHEST.target(), ordinary.creates().getFirst().target());
		assertTrue(ordinary.access.liveRequests.isEmpty());
	}

	@Test void partialNativeUpdateKeepsPendingDistantLocationAndItsOriginalRayAtRelease() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.access.distantPending = true;
		CapturedRay rayA = f.access.ray; f.enter("precise", 260);
		assertTrue(disabled(f, "precise:location"));
		var locationSnapshot = TargetSnapshotFactory.location(DIMENSION, 100, 2, 3);
		var resolved = nx.pingwheel.common.resolve.DefaultTargetResolver.builtIn(nx.pingwheel.common.resolve.TargetResolutionLogger.noop())
			.resolve(locationSnapshot.target(), locationSnapshot.matchContext());
		var location = new nx.pingwheel.common.interaction.candidate.Candidate(0, resolved, new WorldVector(100, 2, 3), 100,
			Optional.empty(), Optional.empty(), CaptureEquivalenceKey.nativeTarget(locationSnapshot.target()));
		f.access.distantCompletions.getFirst().accept(PreciseCaptureRefresh.Outcome.available(location));
		f.access.ray = new CapturedRay(new WorldVector(10, 20, 30), new WorldVector(1, 0, 0)); f.access.snapshot = STONE; f.tick(450);
		assertFalse(disabled(f, "precise:location")); assertFalse(disabled(f, "precise:block"));
		var live = f.snapshot().preciseFrame();
		assertEquals(rayA, live.contexts().get(live.choices().get("precise:location").candidateId()).ray());
		assertEquals(f.access.ray, live.contexts().get(live.choices().get("precise:block").candidateId()).ray());
		f.focus("precise:location", 460); f.paint(); f.release(470);
		assertEquals(locationSnapshot.target(), f.creates().getFirst().target()); assertEquals(1, f.validations.size());
		assertEquals(1, f.access.captures); assertTrue(removals(f).isEmpty());
	}

	@Test void liveRefreshLeavesCancelAndContentBoundToOrdinaryPressAndPausesOnBranchExit() {
		Fixture f = new Fixture(); f.press(0); long request = f.request();
		f.frame(250, true); f.prime(); f.access.ray = SIDE_RAY;
		f.access.candidates = List.of(forwardMarker(MARKER_B), ownCandidate(MARKER_C, 22, 0, 0));
		f.access.snapshot = STONE; f.enter("precise", 260); f.tick(450);
		String back = f.menu().choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow().id();
		f.enterBack(back, 460); int scans = f.access.liveRequests.size(); f.tick(700);
		assertEquals(scans, f.access.liveRequests.size()); assertEquals(request, f.request()); assertEquals(1, f.inventory.stats().previewChannels());
		f.focus("cancel-marker", 710); f.release(720);
		assertEquals(List.of(MARKER_A), removals(f));
		assertTrue(f.creates().isEmpty()); assertEquals(1, f.access.captures);
	}

	@Test void precisePeriodAndRangePolicyFreezeAtPressAndChangesApplyNextHoldOnly() {
		var config = ClientConfig.HANDLER.getConfig(); var settings = config.getSpatialSelector();
		int oldPeriod = settings.getPreciseCapturePeriodTicks(), oldPing = config.getPingDistance(), oldRaycast = config.getRaycastDistance();
		boolean oldFluid = config.isMarkFluids();
		try {
			settings.setPreciseCapturePeriodTicks(50); config.setPingDistance(100); config.setRaycastDistance(50); config.setMarkFluids(false);
			Fixture f = new Fixture(); f.press(0);
			settings.setPreciseCapturePeriodTicks(1); config.setPingDistance(200); config.setRaycastDistance(150); config.setMarkFluids(true);
			f.frame(250, true); f.prime(); f.enter("precise", 260);
			for (int tick = 1; tick < 50; tick++) f.tick(440 + tick);
			assertEquals(1, f.access.liveRequests.size()); f.tick(500); assertEquals(2, f.access.liveRequests.size());
			var inputs = f.access.liveRequests.getLast().inputs(); assertEquals(100, inputs.pingDistance()); assertEquals(50, inputs.nativeDistance());
			assertEquals(nx.pingwheel.common.math.RaycastPolicy.FluidMode.NONE, inputs.policy().fluidMode());
			f.runtime.abort(); f.press(600); f.frame(850, true); f.prime(); f.enter("precise", 860); f.tick(1050);
			assertEquals(4, f.access.liveRequests.size()); assertEquals(200, f.access.liveRequests.getLast().inputs().pingDistance());
			assertEquals(nx.pingwheel.common.math.RaycastPolicy.FluidMode.ANY, f.access.liveRequests.getLast().inputs().policy().fluidMode());
		} finally { settings.setPreciseCapturePeriodTicks(oldPeriod); config.setPingDistance(oldPing); config.setRaycastDistance(oldRaycast); config.setMarkFluids(oldFluid); }
	}

	@Test void adjacentSecondShortReleaseCreatesDangerFromFirstFrozenTargetWithNewRequest() {
		Fixture f = new Fixture(); f.press(0); f.release(10);
		assertEquals(1, f.creates().size()); assertEquals("attention", f.creates().getFirst().pingType());
		CapturedRay firstRay = f.access.capturedRay;
		f.access.snapshot = STONE; f.access.ray = new CapturedRay(new WorldVector(9, 9, 9), new WorldVector(1, 0, 0));

		f.press(60); f.release(70);
		assertEquals(2, f.creates().size());
		var first = f.creates().get(0); var second = f.creates().get(1);
		assertEquals("danger", second.pingType()); assertEquals(CHEST.target(), second.target());
		assertNotEquals(first.requestId(), second.requestId(), "every re-tap is a fresh token and request id");
		assertEquals(1, f.access.captures, "a short re-tap needs neither a second ray nor its capture result");
		assertEquals(firstRay, f.access.capturedRay, "the first press ray remains frozen");
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}

	@Test void thirdAndLaterAdjacentTapsAreIndependentDangersWithDistinctRequests() {
		Fixture f = new Fixture(); f.press(0); f.release(10);
		f.press(60); f.release(70); f.press(120); f.release(130);

		assertEquals(3, f.creates().size());
		assertNotEquals(f.creates().get(0).requestId(), f.creates().get(1).requestId());
		assertNotEquals(f.creates().get(1).requestId(), f.creates().get(2).requestId());
		assertEquals("danger", f.creates().get(1).pingType());
		assertEquals("danger", f.creates().get(2).pingType());
		assertEquals(CHEST.target(), f.creates().get(2).target());
		assertEquals(1, f.access.captures);
	}

	@Test void pendingFirstCaptureReleasesEveryEarlierTapOnlyAfterItsLocalCreateSent() {
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); f.release(10);
		f.press(60); f.release(70); f.press(120); f.release(130);
		assertTrue(f.creates().isEmpty());

		f.access.pending = false; f.access.completions.getFirst().run(); f.frame(500, false);
		assertEquals(3, f.creates().size(), "the two admitted taps are not expired by the later completion time");
		assertEquals("attention", f.creates().getFirst().pingType());
		assertEquals("danger", f.creates().get(1).pingType());
		assertEquals("danger", f.creates().get(2).pingType());
		assertNotEquals(f.creates().get(0).requestId(), f.creates().get(1).requestId());
		assertNotEquals(f.creates().get(1).requestId(), f.creates().get(2).requestId());
	}

	@Test void fourCompletedTapsBeforeTheFirstCaptureAllFlushAfterItsLocalCreateSent() {
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); f.release(10);
		for (long down : new long[] { 50, 100, 150, 200 }) {
			f.press(down); f.release(down + 10);
		}
		assertTrue(f.creates().isEmpty());

		f.access.pending = false; f.access.completions.getFirst().run(); f.frame(5000, false);
		assertEquals(5, f.creates().size());
		assertEquals("attention", f.creates().getFirst().pingType());
		for (int i = 1; i < 5; i++) assertEquals("danger", f.creates().get(i).pingType());
		assertEquals(5, f.creates().stream().map(PresentationC2SPacket::requestId).distinct().count());
	}

	@Test void transportFailureOnTheFirstCreateClearsTheRapidSequence() {
		Fixture f = new Fixture(); f.fail = true;
		f.press(0); f.release(10); f.press(60); f.release(70);

		assertTrue(f.creates().isEmpty());
		assertEquals(2, f.access.captures);
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}

	@Test void enablingCompatibilityDuringPendingRapidInputDrainsTheFirstCreateWithoutSeedingOrDanger() {
		Fixture f = new Fixture(); f.access.pending = true; f.press(0); f.release(10);
		f.press(60); f.release(70);
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);

		f.access.pending = false; f.access.completions.getFirst().run(); f.frame(5000, false);
		assertEquals(1, f.creates().size());
		assertEquals("attention", f.creates().getFirst().pingType());
		assertFalse(f.runtime.hasCompatibilityState());

		f.press(5100); f.release(5110);
		assertEquals(2, f.creates().size());
		assertEquals("attention", f.creates().get(1).pingType());
	}

	@Test void advancingClockStillFlushesEveryPendingDangerWithOneConsistentObservation() {
		Fixture f = new Fixture(); f.access.pending = true; f.clock.advanceOnRead = true;
		f.press(100); f.release(110);
		for (long down : new long[] { 150, 200, 250 }) {
			f.press(down); f.release(down + 10);
		}

		f.access.pending = false; f.access.completions.getFirst().run(); f.frame(5000, false);
		assertEquals(4, f.creates().size());
		assertEquals("attention", f.creates().getFirst().pingType());
		for (int i = 1; i < 4; i++) assertEquals("danger", f.creates().get(i).pingType());
	}

	@Test void advancingClockPresentsHeldCandidateAfterPendingDangerFlush() {
		Fixture f = new Fixture(); f.access.pending = true; f.clock.advanceOnRead = true;
		f.press(100); f.release(110);
		f.press(150); f.release(160);
		f.press(200);

		f.access.pending = false; f.access.completions.getFirst().run();
		assertDoesNotThrow(() -> f.frame(5000, true));

		assertEquals(2, f.creates().size(), "the first ordinary create and one flushed pending Danger");
		assertEquals("attention", f.creates().get(0).pingType());
		assertEquals("danger", f.creates().get(1).pingType());
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase(),
			"the held candidate's own baseline actually opened its wheel");
		assertEquals(2, f.access.captures, "the first press and the held candidate captured once each");

		f.release(5100);
		assertEquals(2, f.creates().size(), "no wheel selection was made, so release adds no create");
		assertEquals(1L, f.creates().stream().filter(create -> create.pingType().equals("danger")).count(),
			"the actually opened wheel never also emits the candidate as Danger");
		f.release(5200);
		assertEquals(2, f.creates().size(), "a duplicate release stays actionless");
	}

	@Test void advancingClockPresentsHeldCandidateWithoutPendingDangerFlush() {
		Fixture f = new Fixture(); f.access.pending = true; f.clock.advanceOnRead = true;
		CapturedRay secondRay = new CapturedRay(new WorldVector(5, 5, 5), new WorldVector(1, 0, 0));
		f.press(100); f.release(110);
		f.access.ray = secondRay;
		f.press(200);

		f.access.pending = false; f.access.completions.getFirst().run();
		assertDoesNotThrow(() -> f.frame(400, true));

		assertEquals(1, f.creates().size(), "no pending Danger was admitted");
		assertEquals("attention", f.creates().getFirst().pingType());
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase(),
			"200 ms from the candidate's own down edge, not 300 ms from the first press");
		assertTrue(f.runtime.selectorSnapshot().isEmpty());

		f.frame(460, true);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		assertEquals(secondRay, f.access.capturedRay, "the held candidate uses its own press ray");
		assertEquals(2, f.access.captures, "the first press and the candidate baseline captured once each");
	}

	@Test void reentrantAbortInsideDangerValidationDispatchesNoDangerButKeepsTheFirstOrdinaryCreate() {
		Fixture f = new Fixture(); f.press(0); f.release(10);
		assertEquals(1, f.creates().size());
		f.validationHook = f.runtime::abort;

		f.press(60); f.release(70);

		assertEquals(1, f.creates().size(), "the aborted frozen tap never reaches dispatch");
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertFalse(f.runtime.hasCompatibilityState());
	}

	@Test void reentrantAbortOnTheFirstFlushedDangerStopsAllRemainingPendingDangers() {
		Fixture f = new Fixture(); f.access.pending = true;
		f.press(0); f.release(10); f.press(50); f.release(60); f.press(100); f.release(110);
		final int[] validations = {0};
		f.validationHook = () -> { if (++validations[0] > 1) f.runtime.abort(); };

		f.access.pending = false; f.access.completions.getFirst().run(); f.frame(5000, false);

		assertEquals(1, f.creates().size(), "only the first ordinary create survives the reentrant abort");
		assertEquals("attention", f.creates().getFirst().pingType());
		assertEquals(2, validations[0], "the first danger validation aborted the flush");
	}

	@ParameterizedTest @ValueSource(strings = {"gap", "angle"})
	void nonMatchingFreshPressSupersedesThePendingFirstAndItsAdmittedTaps(String mismatch) {
		Fixture f = new Fixture(); f.access.pending = true;
		f.press(0); f.release(10);
		f.press(50); f.release(60);
		int candidates = f.access.completions.size();
		assertEquals(1, candidates);

		f.access.snapshot = STONE;
		if (mismatch.equals("angle")) f.runtime.onLookInput(30, 0);
		f.press(mismatch.equals("angle") ? 100 : 300); f.release(mismatch.equals("angle") ? 110 : 310);
		assertEquals(2, f.access.completions.size(), "the fresh non-matching press starts its own capture");
		assertEquals(2, f.access.captures);

		Runnable old = f.access.completions.get(0), current = f.access.completions.get(1);
		old.run();
		assertTrue(f.creates().isEmpty(), "the superseded completion cannot create or release a Danger");
		current.run(); f.frame(5000, false);

		assertEquals(1, f.creates().size());
		assertEquals(STONE.target(), f.creates().getFirst().target());
		assertEquals("attention", f.creates().getFirst().pingType());
		assertTrue(f.access.completions.size() > 1);
	}

	@Test void failedFirstCaptureClearsPendingTapsWithoutRetryOrFallback() {
		Fixture f = new Fixture(); f.access.pending = true; f.gone = true;
		f.press(0); f.release(10); f.press(60); f.release(70);
		f.access.pending = false; f.access.completions.getFirst().run(); f.frame(500, false);

		assertTrue(f.creates().isEmpty()); assertEquals(1, f.errors.size());
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertEquals(1, f.access.captures);
	}

	@Test void throttledFirstCreateClearsTheRapidSequenceInsteadOfDispatchingDanger() {
		Fixture f = new Fixture(new ClientRateLimitPolicy(1, 1000), true);
		f.press(0); f.release(1); f.runtime.abort(); f.sent.clear();
		f.access.pending = true;
		f.press(20); f.release(30); f.press(60); f.release(70);
		f.access.pending = false; f.access.completions.getLast().run(); f.frame(500, false);

		assertTrue(f.creates().isEmpty()); assertEquals(2, f.access.captures);
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void dangerCandidateHoldUsesItsOwnPhysicalPressForWheelTimingAndUnping(boolean pendingFirstCapture) {
		Fixture f = new Fixture();
		f.access.pending = pendingFirstCapture;
		f.press(0); f.release(10);
		f.runtime.onPresentationPacket(markerCreated(MARKER_B, OWNER, STONE, "block"));
		f.access.ray = SIDE_RAY; f.access.snapshot = STONE;
		f.access.candidates = List.of(forwardMarker(MARKER_A), ownCandidate(MARKER_B, 22, 0, 0));

		f.press(60);
		assertEquals(1, f.access.captures, "the potential Danger tap has not started ordinary capture yet");
		assertTrue(removals(f).isEmpty());
		f.access.candidates = List.of(forwardMarker(MARKER_A), ownCandidate(MARKER_C, 22, 0, 0));
		f.access.ray = CapturedRay.defaultRay();
		if (pendingFirstCapture) {
			f.frame(150, true);
			assertEquals(1, f.access.captures, "the held candidate cannot start before the first create dispatches");
			assertTrue(f.creates().isEmpty());
			f.access.pending = false; f.access.completions.getFirst().run();
		}
		f.frame(300, true);
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase(),
			"only the first press would have reached the wheel threshold by this frame");
		f.frame(311, true);
		assertEquals(PingInteractionPhase.WHEEL_OPEN, f.runtime.phase());
		assertEquals(SIDE_RAY, f.access.capturedRay);
		f.prime(); f.focus("cancel-marker", 315);
		assertTrue(removals(f).isEmpty());
		f.release(320);
		assertEquals(List.of(MARKER_B), removals(f));
		assertEquals(1, f.creates().size(), "an actually opened wheel owns its release and adds no Danger");
		assertEquals(2, f.access.captures);
	}

	@Test void advancingClockCandidatePresentWithoutActualOpenReleasesExactlyOneFrozenDanger() {
		Fixture f = new Fixture(); f.press(0); f.release(10);
		assertEquals(1, f.creates().size());
		f.press(60);
		f.clock.advanceOnRead = true;
		assertDoesNotThrow(() -> f.frame(200, true));
		assertEquals(PingInteractionPhase.PRESSED, f.runtime.phase(),
			"the candidate baseline started but the wheel did not actually open");

		f.release(210);
		assertEquals(2, f.creates().size(), "the short candidate contributes exactly one frozen Danger");
		assertEquals("danger", f.creates().get(1).pingType());

		f.release(220);
		assertEquals(2, f.creates().size(), "a repeated release cannot replay the frozen tap");
		f.runtime.abort();
		assertEquals(2, f.creates().size(), "abort after the short release cannot double-commit");
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
	}

	@Test void candidateHeldWithoutAFrameStillReleasesAtTapBoundaryRatherThanOpeningRetroactively() {
		Fixture f = new Fixture(); f.press(0); f.release(10);
		f.press(60); f.release(350);

		assertEquals(2, f.creates().size()); assertEquals("danger", f.creates().get(1).pingType());
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertEquals(1, f.access.captures);
	}

	@Test void cameraAngleAndAdjacentWindowMismatchesStartAFreshOrdinaryPress() {
		Fixture angle = new Fixture(); angle.press(0); angle.release(10);
		angle.runtime.onLookInput(30, 0);
		angle.press(60); angle.release(70);
		assertEquals(2, angle.creates().size());
		assertEquals("attention", angle.creates().get(1).pingType());
		assertEquals(2, angle.access.captures);

		Fixture gap = new Fixture(); gap.press(0); gap.release(10);
		gap.press(200); gap.release(210);
		assertEquals(2, gap.creates().size());
		assertEquals("attention", gap.creates().get(1).pingType());
	}

	@Test void liveCompatibilityModeOwnsRapidInputAndNeverProducesDanger() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture(); f.press(0); f.release(10); f.press(60); f.release(70); f.frame(200, false);

		assertEquals(1, f.creates().size()); assertTrue(f.runtime.selectorSnapshot().isEmpty());
		assertFalse(f.runtime.hasCompatibilityState());
	}

	@Test void liveCompatibilityDisableOnPressConsumesThatEdgeBeforeRapidRecognition() {
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(true);
		Fixture f = new Fixture();
		f.press(0); f.release(10);
		int captures = f.access.captures, creates = f.creates().size();
		ClientConfig.HANDLER.getConfig().setLongPressCompatibilityMode(false);

		f.press(100);
		assertEquals(captures, f.access.captures, "the first disabled edge must not start a rapid capture");
		assertEquals(creates, f.creates().size());
		assertEquals(PingInteractionPhase.IDLE, f.runtime.phase());
		f.release(110);
		assertEquals(captures, f.access.captures); assertEquals(creates, f.creates().size());

		f.press(200); f.release(210);
		assertEquals(captures + 1, f.access.captures);
		assertEquals(creates + 1, f.creates().size());
		assertFalse(f.runtime.hasCompatibilityState());
	}

	@Test void authorizedPropertyWithPendingResetPreviewLogsPresentationNotReadyWithoutExtraWork() {
		Fixture f = new Fixture();
		f.access.snapshot = TargetSnapshotFactory.entity(DIMENSION, new UUID(5, 6), "minecraft:pig");
		f.reset(2, Set.of(PresentationBasic.HEALTH, PresentationBasic.MAX_HEALTH));
		f.press(0); f.frame(250, true); f.prime(); f.enter("content", 260);
		String property = f.menu().choices().stream().filter(choice -> choice.label().contains(PresentationBasic.HEALTH))
			.findFirst().orElseThrow().id();
		f.focus(property, 460);
		f.previewObserve = false;
		f.reset(3, Set.of(PresentationBasic.HEALTH, PresentationBasic.MAX_HEALTH));
		assertTrue(f.presentation.propertyAllowed("entity",
			PresentationPropertyRef.root(PresentationBasic.ID, PresentationBasic.HEALTH)),
			"the reset keeps the property authorization even while the new preview is pending");
		f.preview.tick();
		assertEquals(PreviewFieldAccess.Missing.PENDING, f.preview.projection().orElseThrow().fields()
			.get(PresentationPropertyRef.root(PresentationBasic.ID, PresentationBasic.HEALTH)),
			"establish the reset view's one-shot request before checking release adds no polling");

		long previewReadsBefore = f.sent.stream().filter(packet -> packet instanceof PresentationPreviewC2SPacket preview
			&& preview.kind() == PresentationPreviewC2SPacket.Kind.READ).count();
		assertEquals(1, previewReadsBefore, "the fixture has exactly one genuinely pending preview read");
		int validationsBefore = f.validations.size();
		int liveRequestsBefore = f.access.liveRequests.size();
		int removalsBefore = removals(f).size();

		f.release(470);

		assertTrue(f.creates().isEmpty());
		assertTrue(f.errors.isEmpty());
		assertEquals(validationsBefore + 1, f.validations.size(), "the release validator runs once, as before");
		assertEquals(liveRequestsBefore, f.access.liveRequests.size(), "diagnostic classification adds no precise scan");
		assertEquals(removalsBefore, removals(f).size(), "no cancellation was requested");
		assertEquals(previewReadsBefore, f.sent.stream().filter(packet -> packet instanceof PresentationPreviewC2SPacket preview
			&& preview.kind() == PresentationPreviewC2SPacket.Kind.READ).count(),
			"the pending preview is not polled again at release");
		assertTrue(f.pingLogger.messages().stream().anyMatch(message ->
			message.contains("reason=presentation-not-ready") && message.contains("route=selector")));
		assertFalse(f.pingLogger.messages().stream().anyMatch(message -> message.contains("reason=property-denied")));
		assertTrue(f.runtime.selectorSnapshot().isEmpty());
	}

	private static final class RecordingLogger implements PingInteractionLogger {
		private final List<String> messages = new ArrayList<>();

		@Override public void debug(String message, Object... args) {
			String rendered = message;
			for (Object arg : args) {
				int placeholder = rendered.indexOf("{}");
				if (placeholder >= 0) rendered = rendered.substring(0, placeholder) + arg + rendered.substring(placeholder + 2);
			}
			messages.add(rendered);
		}

		@Override public void debug(java.util.function.Supplier<@org.jetbrains.annotations.Nullable String> detail) {
			messages.add(String.valueOf(detail.get()));
		}

		List<String> messages() { return List.copyOf(messages); }
	}

	@Test void worldChangeAndNewHoldFenceLateLiveCompletionWithoutTouchingNewPreview() {
		Fixture f = new Fixture(); f.press(0); f.frame(250, true); f.prime(); f.access.distantPending = true; f.enter("precise", 260);
		var late = f.access.distantCompletions.getFirst(); f.access.world = new Object(); f.tick(450);
		assertTrue(f.runtime.selectorSnapshot().isEmpty()); assertEquals(0, f.inventory.stats().previewChannels());
		f.access.distantPending = false; f.press(500); long request = f.request(); f.frame(750, true);
		late.accept(PreciseCaptureRefresh.Outcome.missing()); assertEquals(request, f.request()); assertEquals(1, f.inventory.stats().previewChannels());
		f.prime(); f.enter("intent", 760); f.focus("intent:attention", 960); f.release(970);
		assertEquals(CHEST.target(), f.creates().getFirst().target()); assertTrue(removals(f).isEmpty());
	}
}
