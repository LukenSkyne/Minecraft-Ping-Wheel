package nx.pingwheel.common.client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import nx.pingwheel.common.client.marker.ClientMarker;
import nx.pingwheel.common.client.marker.ClientMarkerStore;
import nx.pingwheel.common.client.marker.ClientMarkerStore.HudGroup;
import nx.pingwheel.common.client.marker.HudSource;
import nx.pingwheel.common.client.marker.MarkerOverlayState;
import nx.pingwheel.common.client.marker.MarkerView;
import nx.pingwheel.common.client.marker.ObservedServerClock;
import nx.pingwheel.common.presentation.client.ClientPresentation;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.presentation.PresentationPropertyIntent;
import nx.pingwheel.common.client.duration.ClientMarkerDisplayDuration;
import nx.pingwheel.common.client.rate.ClientCreateRateLimiter;
import nx.pingwheel.common.client.rate.ClientRateLimitPolicy;
import nx.pingwheel.common.chat.PingChatBuilder;
import nx.pingwheel.common.chat.ContentChatComposer;
import nx.pingwheel.common.chat.PendingContentChatController;
import nx.pingwheel.common.presentation.PresentationReceiptContent;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.core.GameContext;
import nx.pingwheel.common.diagnostics.DiagnosticChannel;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.EntityLocator;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetKind;
import nx.pingwheel.common.interaction.ActiveInteraction;
import nx.pingwheel.common.interaction.CapturedPingContext;
import nx.pingwheel.common.interaction.CapturedRay;
import nx.pingwheel.common.interaction.InteractionToken;
import nx.pingwheel.common.interaction.MinecraftTargetSnapshotFactory;
import nx.pingwheel.common.interaction.PingCaptureCoordinator;
import nx.pingwheel.common.interaction.PingCaptureLogger;
import nx.pingwheel.common.interaction.TargetSnapshot;
import nx.pingwheel.common.interaction.TargetSnapshotFactory;
import nx.pingwheel.common.interaction.cancel.CancelCandidatePicker;
import nx.pingwheel.common.interaction.cancel.CancelMarkerCandidate;
import nx.pingwheel.common.interaction.cancel.CancellationContext;
import nx.pingwheel.common.interaction.cancel.MarkerCandidatePosition;
import nx.pingwheel.common.interaction.cancel.WorldVector;
import nx.pingwheel.common.interaction.state.FrozenCancellation;
import nx.pingwheel.common.interaction.state.InteractionTimeSource;
import nx.pingwheel.common.interaction.state.PingInteractionAction;
import nx.pingwheel.common.interaction.state.PingInteractionLogger;
import nx.pingwheel.common.interaction.state.PingInteractionPhase;
import nx.pingwheel.common.interaction.state.PingInteractionStateMachine;
import nx.pingwheel.common.interaction.state.SelectorReleaseProposal;
import nx.pingwheel.common.interaction.state.SelectorReleaseRejection;
import nx.pingwheel.common.client.spatial.NativeSelectorInput;
import nx.pingwheel.common.client.spatial.GestureSkipHold;
import nx.pingwheel.common.client.spatial.SelectorIntent;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession;
import nx.pingwheel.common.client.spatial.PreciseCaptureRefresh;
import nx.pingwheel.common.client.input.LookInputTracker;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.interaction.candidate.FrozenCandidateAcquisition;
import nx.pingwheel.common.interaction.candidate.Candidate;
import nx.pingwheel.common.interaction.candidate.CaptureEquivalenceKey;
import nx.pingwheel.common.interaction.candidate.PreciseSlot;
import nx.pingwheel.common.interaction.candidate.PreciseTargetType;
import nx.pingwheel.common.presentation.inventory.client.ClientInventory;
import nx.pingwheel.common.presentation.preview.ClientPresentationPreview;
import nx.pingwheel.common.presentation.preview.client.MinecraftPreviewReadContext;
import nx.pingwheel.common.presentation.preview.client.PreviewLocalReaders;
import nx.pingwheel.common.presentation.InventoryItemPingTypes;
import nx.pingwheel.common.presentation.PresentationPropertyPingTypes;
import nx.pingwheel.common.network.PresentationPreviewS2CPacket;
import nx.pingwheel.common.monitor.client.ClientMonitorState;
import nx.pingwheel.common.monitor.client.ClientMonitorCollector;
import nx.pingwheel.common.monitor.MonitorSchema.Lane;
import nx.pingwheel.common.monitor.MonitorSchema.Phase;
import nx.pingwheel.common.render.InventoryTrackingDiagnostics;
import nx.pingwheel.common.render.InventoryTrackingDiagnostics.Preparation;
import nx.pingwheel.common.render.InventoryTrackingRenderer;
import nx.pingwheel.common.render.InventoryTrackingRenderer.Line;
import nx.pingwheel.common.render.InventoryTrackingRenderer.MarkerLines;
import nx.pingwheel.common.render.MarkerHudFrame;
import nx.pingwheel.common.render.SpatialOverlayRenderer;
import nx.pingwheel.common.render.SpatialInventoryView;
import nx.pingwheel.common.render.WheelLayoutFailure;
import nx.pingwheel.common.render.WheelLayoutFailure.Stage;
import nx.pingwheel.common.render.WorldRenderContext;
import nx.pingwheel.common.interaction.wheel.WheelSelection;
import nx.pingwheel.common.client.LongPressCompatibilityController;
import nx.pingwheel.common.integration.DistantHorizonsIntegration;
import nx.pingwheel.common.integration.ModContext;
import nx.pingwheel.common.integration.SableIntegration;
import nx.pingwheel.common.integration.sable.client.SableClientProvider;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerRejectReason;
import nx.pingwheel.common.marker.MarkerRemovalReason;
import nx.pingwheel.common.marker.MarkerRequestKind;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.marker.TargetKey;
import nx.pingwheel.common.math.Raycast;
import nx.pingwheel.common.name.ClientTargetNameResolver;
import nx.pingwheel.common.name.ClientTargetNameStore;
import nx.pingwheel.common.name.ClientTargetNameDecoder;
import nx.pingwheel.common.name.TargetNameComposer;
import nx.pingwheel.common.name.TargetNameJson;
import nx.pingwheel.common.network.PresentationS2CPacket;
import nx.pingwheel.common.resolve.DefaultTargetResolver;
import nx.pingwheel.common.resolve.TargetResolutionLogger;
import nx.pingwheel.common.util.DirectionalSoundInstance;
import nx.pingwheel.common.util.InputUtils;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import nx.pingwheel.common.math.RaycastPolicy;

import static nx.pingwheel.common.CommonClient.Game;
import static nx.pingwheel.common.resource.ResourceConstants.PING_SOUND_EVENT;

/**
 * The main-thread-confined client composition root that
 * wires capture, interaction, dispatch, and authoritative marker state
 * together.
 *
 * <p>Ownership:
 * <ul>
 *   <li>the {@link ClientMarkerStore} (with the local fallback-expiry grace)
 *       applies authoritative S2C marker state;</li>
 *   <li>the {@link ClientTargetNameStore} applies the authoritative target
 *       display names carried by negotiated Basic sections and is kept in exact
 *       step with the marker store (created, removed, and fallback-expired);</li>
 *   <li>the shared {@link ActiveInteraction} plus
 *       {@link PingCaptureCoordinator} freeze the key-down capture;</li>
 *   <li>the {@link PingInteractionStateMachine} applies short/long-press,
 *       wheel, and cancellation rules;</li>
 *   <li>the {@link WheelMouseCapture} releases the mouse for the open wheel
 *       and re-grabs it only when this runtime released it;</li>
 *   <li>the {@link ClientPingActionDispatcher} maps the single emitted action
 *       onto the wire or the local error sink.</li>
 * </ul>
 *
	 * <p>Press and release events arrive directly from the client-thread
	 * {@code KeyMapping} hooks. Each rendered frame advances monotonic timing,
	 * selection, pending asynchronous capture completion, and mouse capture once;
	 * the client tick handles marker expiry and the independent Precise refresh. One fresh
	 * runtime is created per world join and dropped on leave (see
	 * {@code CommonClient}), so interaction and marker state can never leak across
	 * connections.
 *
 * <p>Routine interaction decisions use debug logging. Unexpected optional
 * content failures retain bounded exception and capture detail in rate-limited
 * WARN reports without changing the established unavailable/fallback outcomes.
 */
public final class ClientPingRuntime {

	/**
	 * Extra client ticks a marker may outlive its server expiry before the
	 * local fallback drops it (loss recovery when the authoritative removal
	 * packet is lost).
	 */
	public static final long FALLBACK_EXPIRY_GRACE_TICKS = 40L;

	/**
	 * Constant privacy-safe debug reason logged when an asynchronous distant
	 * hit is abandoned because the client level is gone or changed; never any
	 * ids, level references, or coordinates.
	 */
	private static final String DISTANT_HIT_ABANDONED_LEVEL_CHANGE =
		"The asynchronous distant hit was abandoned because the client level changed or is no longer available.";
	private static final DiagnosticChannel CONTENT_DISPLAY_FAILURE =
		DiagnosticChannel.interval("chat-content-display", Duration.ofSeconds(10));
	private static final DiagnosticChannel SELECTOR_CONTENT_UPDATE_FAILURE =
		DiagnosticChannel.interval("selector-content-update", Duration.ofSeconds(10));
	private static final DiagnosticChannel SELECTOR_NAME_DECODE_FAILURE =
		DiagnosticChannel.interval("selector-content-name-decode", Duration.ofSeconds(10));
	private static final DiagnosticChannel SELECTOR_CONTENT_INIT_FAILURE =
		DiagnosticChannel.interval("selector-content-init", Duration.ofSeconds(10));
	private static final DiagnosticChannel SELECTOR_CONTENT_READ_FAILURE =
		DiagnosticChannel.interval("selector-content-read", Duration.ofSeconds(10));
	private static final DiagnosticChannel SELECTOR_CONTENT_CLOSE_FAILURE =
		DiagnosticChannel.interval("selector-content-close", Duration.ofSeconds(10));
	private static final DiagnosticChannel INVENTORY_ROW_DISPLAY_FAILURE =
		DiagnosticChannel.interval("selector-inventory-row-display", Duration.ofSeconds(10));
	private static final DiagnosticChannel CHAT_TEMPLATE_LOOKUP_FAILURE =
		DiagnosticChannel.interval("chat-template-lookup", Duration.ofSeconds(10));
	private static final DiagnosticChannel MARKER_DISPLAY_FAILURE =
		DiagnosticChannel.interval("chat-marker-display", Duration.ofSeconds(10));

	private final ClientMarkerStore markerStore;
	private final ActiveInteraction activeInteraction;
	private final PingCaptureCoordinator captureCoordinator;
	private final PingInteractionStateMachine machine;
	private final ClientPingActionDispatcher dispatcher;
	private final ClientPingActionDispatcher.LocalErrorSink errorSink;
	private final PingInteractionLogger logger;
	private final WheelMouseCapture wheelMouseCapture;
	private final CreateRequestTracker createRequestTracker;
	private final ClientCreateRateLimiter createRateLimiter;
	private final ClientPresentation presentation;
	private final PresentationReceiptFeedback presentationReceiptFeedback;
	private final PendingContentChatController contentChat;
	private final Map<MarkerId, PingInteractionAction.CancelMarker> pendingUnpings = new LinkedHashMap<>();

	/** Receipt effects and detached decoding only; a metadata upsert never repeats sound or ordinary chat. */
	interface PresentationReceiptFeedback {
		void play(MarkerSnapshot snapshot);
		void chat(String ownerName, MarkerSnapshot snapshot, Component targetName);
		default boolean ready() { return Game != null && Game.level != null && Game.player != null; }
		default Optional<Component> name(String json) {
			return Game == null || Game.level == null ? Optional.empty()
				: ContentChatComposer.nameJsonDecoder(Game.level.registryAccess()).apply(json);
		}
		default Optional<Component> item(String json) {
			return Game == null || Game.level == null ? Optional.empty()
				: ContentChatComposer.itemDisplayDecoder(Game.level.registryAccess()).apply(json);
		}
		default @Nullable String template(PingType type) { return null; }
		/**
		 * The full localized content-template source. The default adapts the
		 * legacy single-template port, so existing feedback implementations keep
		 * their established list defaults; production overrides this with the
		 * selected-locale source implementing all three template methods.
		 */
		default ContentChatComposer.TemplateSource templates() { return this::template; }
		default void content(Component message) {
			Minecraft game = Game;
			if (game == null || game.level == null || game.player == null) return;
			try { game.player.displayClientMessage(message, false); }
			catch (RuntimeException unavailable) {
				Diagnostics.client().atNormal().rateLimited(CONTENT_DISPLAY_FAILURE).report(Level.WARN,
					"chat/content-display", "client",
					"The accepted content receipt could not be displayed in the client chat, so the receipt was not shown.",
					() -> "accepted content receipt display failed", unavailable);
			}
		}
	}
	private final InteractionTimeSource timeSource;
	private final LongPressCompatibilityController compatibilityController;
	private final RapidDangerController rapidDangerController;
	private final LookInputTracker lookInputTracker = new LookInputTracker();
	private final SelectedLocaleTranslationKeyCache selectedLocaleTranslationKeys =
		new SelectedLocaleTranslationKeyCache();
	private String observedDimension;

	/**
	 * Authoritative target display names keyed by marker id, main-thread
	 * confined like the marker store. Created exactly once per runtime and
	 * dropped with it on leave, so names can never leak across connections.
	 */
	private final ClientTargetNameStore nameStore = new ClientTargetNameStore();

	private long localTick;
	private WheelSelection wheelSelection = WheelSelection.NONE;
	private InteractionAccess interactionAccess;
	private @Nullable ClientPresentationPreview contentPreview;
	private @Nullable NativeSelectorContent selectorContent;
	private @Nullable SpatialSelectorSession<ClientInventory.PreviewEntryReference> selector;
	private @Nullable NativeSelectorInput selectorInput;
	private NativeSelectorInput.@Nullable Frame lastSelectorFrame;
	private NativeSelectorInput.@Nullable Frame paintedSelectorFrame;
	private @Nullable InteractionToken preparingWheel;
	private boolean drawingSelector;
	private final EnumSet<Stage> interruptedStages = EnumSet.noneOf(Stage.class);
	private final GestureSkipHold gestureSkipHold = new GestureSkipHold();
	private final SpatialOverlayRenderer.Session selectorPaint = new SpatialOverlayRenderer.Session(() -> interactionAccess.selectorFont());
	private final Map<String, CapturedPingContext> selectorContexts = new LinkedHashMap<>();
	private SpatialSelectorSettings.Snapshot selectorSettings;
	private RaycastPolicy selectorPolicy;
	private double selectorNativeDistance, selectorPingDistance;
	private PreciseCaptureRefresh preciseRefresh;
	private SpatialOverlayRenderer.@Nullable Style selectorStyle;
	private final SelectorToggleLabels selectorToggleLabels = new SelectorToggleLabels(
		() -> raycastPolicy(ClientConfig.HANDLER.getConfig()));
	/**
	 * Localized display names for the Precise branch's captured candidates,
	 * sampled from the frozen target only. The resolver itself is stateless.
	 */
	private final ClientTargetNameResolver selectorTargetNames = new ClientTargetNameResolver();
	private @Nullable InteractionToken baselineToken;
	/**
	 * The fresh frozen-tap token is runtime-owned during validation so a
	 * reentrant validator abort can invalidate it before any dispatch.
	 */
	private InteractionToken validatingFrozenTapToken;
	private boolean baselineHeld;
	private boolean baselineMenuOpened;
	private boolean abortingScreenTransition;
	private Object observedWorldIdentity;
	private Object observedScreenIdentity;
	private @NotNull @Unmodifiable List<@NotNull MarkerLines> trackingPaint = List.of();
	/** Also identifies the current preparation across reentrant refreshes and world changes. */
	private @Nullable Set<@NotNull MarkerId> preparingTrackingRemovals;
	private ClientMonitorState monitor = new ClientMonitorState();

	/** P6 owns final client-profile configuration and the separate monitor transport. */
	public ClientMonitorState monitor() { return monitor; }
	public void monitor(ClientMonitorState state) {
		monitor = Objects.requireNonNull(state, "state");
		if (inventory != null) inventory.monitor(monitor.collector());
	}

	/** Production-used Minecraft boundary; recordings exercise the same runtime/coordinator/selector path. */
	interface InteractionAccess {
		record Lifecycle(Object level, String dimension, Object screen, boolean player, boolean focused, boolean overlay) {}
		Lifecycle lifecycle();
		Optional<CapturedRay> capturePressRay();
		void capture(InteractionToken token, CapturedRay ray, CaptureCompletion completion);
		default PreciseCaptureRefresh.Scan capturePrecise(PreciseCaptureRefresh.Request request) {
			return PreciseCaptureRefresh.Scan.incomplete();
		}
		default boolean capturePreciseDistant(PreciseCaptureRefresh.Request request,
			java.util.function.Consumer<PreciseCaptureRefresh.Outcome> completion) { return false; }
		/** Samples candidate positions at the physical edge, not during a capture or release. */
		@Nullable CancellationContext cancellation(CapturedRay ray);
		void syncMouse(@NotNull PingInteractionPhase phase);
		default void syncMouse(@NotNull PingInteractionPhase phase, boolean systemCursor) { syncMouse(phase); }
		default NativeSelectorInput.@Nullable CursorRead readSystemCursor() { return null; }
		/** Window identity survives focus loss. Input ownership can survive an unavailable viewport. */
		default boolean matchesMouseWindow(long window, boolean requireOwnership) {
			return inputFrame().filter(frame -> frame.window() == window && (!requireOwnership || ownsPointer(frame))).isPresent();
		}
		void disposeMouse(boolean screenTransition);
		default void warnWheelClickConflict() {}
		Optional<NativeSelectorInput.Frame> inputFrame();
		default @Nullable Font selectorFont() { return SpatialOverlayRenderer.font(); }
		default Optional<GestureSkipHold.Position> mousePosition() { return Optional.empty(); }
		SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style);
		default SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style, NativeSelectorInput.Frame frame) {
			var geometry = listGeometry(style);
			return new SpatialSelectorSession.ListGeometry(geometry.visibleRows(), geometry.width(), geometry.headerHeight(),
				geometry.rowHeight(), geometry.footerHeight(), itemMenuClearance(style, frame), geometry.buttons());
		}
		default SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style, NativeSelectorInput.Frame frame,
			nx.pingwheel.common.render.SpatialInventoryView view) { return listGeometry(style, frame); }
		default SpatialInventoryView.@Nullable RowDisplay inventoryDisplay(SpatialInventoryView.Row row) { return null; }
		/**
		 * Distance from the inventory panel's forward edge to the item-menu
		 * centre. The headless compatibility fallback uses the port's explicit
		 * list geometry; production overrides it with the renderer's measured
		 * metric so no session-owned formula exists.
		 */
		default double itemMenuClearance(SpatialOverlayRenderer.Style style, NativeSelectorInput.Frame frame) {
			return listGeometry(style).childClearance();
		}
		void resetInput();
		default void interruptInput() { resetInput(); }
		void applyToggle(SelectorIntent.CaptureToggle toggle, long timeMillis);
	}
	@FunctionalInterface
	interface CaptureCompletion {
		void complete(TargetSnapshot snapshot, Optional<FrozenCandidateAcquisition> candidates);
	}

	private ClientPingRuntime(
		ClientMarkerStore markerStore,
		ActiveInteraction activeInteraction,
		PingCaptureCoordinator captureCoordinator,
		PingInteractionStateMachine machine,
		ClientPingActionDispatcher dispatcher,
		ClientPingActionDispatcher.LocalErrorSink errorSink,
		PingInteractionLogger logger,
		WheelMouseCapture wheelMouseCapture,
		CreateRequestTracker createRequestTracker,
		ClientCreateRateLimiter createRateLimiter,
		InteractionTimeSource timeSource,
		ClientPresentation presentation,
		@Nullable PresentationReceiptFeedback presentationReceiptFeedback
	) {
		this.markerStore = Objects.requireNonNull(markerStore, "markerStore");
		this.activeInteraction = Objects.requireNonNull(activeInteraction, "activeInteraction");
		this.captureCoordinator = Objects.requireNonNull(captureCoordinator, "captureCoordinator");
		this.machine = Objects.requireNonNull(machine, "machine");
		this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
		this.errorSink = Objects.requireNonNull(errorSink, "errorSink");
		this.logger = Objects.requireNonNull(logger, "logger");
		this.wheelMouseCapture = Objects.requireNonNull(wheelMouseCapture, "wheelMouseCapture");
		this.createRequestTracker = Objects.requireNonNull(createRequestTracker, "createRequestTracker");
		this.createRateLimiter = Objects.requireNonNull(createRateLimiter, "createRateLimiter");
		this.presentation = Objects.requireNonNull(presentation, "presentation");
		this.presentationReceiptFeedback = presentationReceiptFeedback == null ? new PresentationReceiptFeedback() {
			@Override public void play(MarkerSnapshot snapshot) { playCreatedSoundOnce(snapshot); }
			@Override public void chat(String ownerName, MarkerSnapshot snapshot, Component targetName) {
				sendCreatedChat(ownerName, snapshot, targetName);
			}
			@Override public ContentChatComposer.TemplateSource templates() { return contentChatTemplates(); }
		} : presentationReceiptFeedback;
		this.contentChat = new PendingContentChatController(ClientInventory.MAX_TRACKED_CHANNELS,
			this::currentContentReceipt, this.presentationReceiptFeedback::name, this.presentationReceiptFeedback::item,
			this.presentationReceiptFeedback.templates(), this.presentationReceiptFeedback::content);
		this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
		this.interactionAccess = new MinecraftInteractionAccess();
		this.compatibilityController = new LongPressCompatibilityController(
			new RuntimeInteractionPort(),
			timeSource,
			() -> ClientConfig.HANDLER.getConfig().isLongPressCompatibilityMode(),
			() -> ClientConfig.HANDLER.getConfig().getWheelHoldMillis(),
			() -> ClientConfig.HANDLER.getConfig().getLongPressCompatibilitySliceMillis(),
			logger,
			() -> interactionAccess.resetInput());
		this.rapidDangerController = new RapidDangerController(new RuntimeRapidDangerPort());
	}

	/**
	 * Creates a fresh runtime wired to the built-in resolver/catalog, the
	 * client-side Minecraft target validator, the default cancellation picker,
	 * and the existing global debug loggers.
	 *
	 * @param errorSink   shows local-only errors (for example the target-gone
	 *                    message); the Minecraft adapter is
	 *                    {@link MinecraftLocalErrorSink}
	 * @param packetSender sends C2S packets; wired to
	 *                     {@link nx.pingwheel.common.platform.IPlatformNetworkService}
	 *                     by the caller
	 */
	public static ClientPingRuntime create(
		ClientPingActionDispatcher.LocalErrorSink errorSink,
		ClientPingActionDispatcher.PacketSender packetSender
	) {
		return create(errorSink, packetSender, ClientRateLimitPolicy.DEFAULT);
	}

	/**
	 * Creates a runtime using a supplied server-synchronized policy.
	 */
	public static ClientPingRuntime create(
		ClientPingActionDispatcher.LocalErrorSink errorSink,
		ClientPingActionDispatcher.PacketSender packetSender,
		ClientRateLimitPolicy rateLimitPolicy
	) {
		return create(errorSink, packetSender, rateLimitPolicy, InteractionTimeSource.system());
	}

	/**
	 * Creates a runtime sharing the supplied monotonic clock across the state
	 * machine and client courtesy limiter.
	 */
	public static ClientPingRuntime create(
		ClientPingActionDispatcher.LocalErrorSink errorSink,
		ClientPingActionDispatcher.PacketSender packetSender,
		ClientRateLimitPolicy rateLimitPolicy,
		InteractionTimeSource timeSource
	) {
		return create(
			errorSink,
			packetSender,
			rateLimitPolicy,
			timeSource,
			new ClientMarkerStore(FALLBACK_EXPIRY_GRACE_TICKS, connectionServerClock(),
				ignored -> ClientMarkerDisplayDuration.fromConfig(
					ClientConfig.HANDLER.getConfig().getEffectiveMarkerDisplayDuration())),
			null);
	}

	private static ObservedServerClock connectionServerClock() {
		@Nullable Minecraft game = Game;
		return game != null && game.getConnection() instanceof ObservedServerClock.Source source
			? source.pingforit$observedServerClock() : new ObservedServerClock();
	}

	static ClientPingRuntime create(
		ClientPingActionDispatcher.LocalErrorSink errorSink,
		ClientPingActionDispatcher.PacketSender packetSender,
		ClientRateLimitPolicy rateLimitPolicy,
		InteractionTimeSource timeSource,
		ClientMarkerStore markerStore,
		@Nullable PresentationReceiptFeedback feedback
	) {
		Objects.requireNonNull(errorSink, "errorSink");
		Objects.requireNonNull(packetSender, "packetSender");
		Objects.requireNonNull(timeSource, "timeSource");
		Objects.requireNonNull(rateLimitPolicy, "rateLimitPolicy");

		ActiveInteraction activeInteraction = new ActiveInteraction();
		PingInteractionLogger logger = PingInteractionLogger.global();
		CreateRequestTracker createRequestTracker = new CreateRequestTracker();
		ClientCreateRateLimiter createRateLimiter = new ClientCreateRateLimiter(timeSource, rateLimitPolicy);
		PingCaptureCoordinator coordinator = new PingCaptureCoordinator(
			DefaultTargetResolver.builtIn(TargetResolutionLogger.global(Diagnostics.client())),
			activeInteraction,
			PingCaptureLogger.global());
		PingInteractionStateMachine machine = new PingInteractionStateMachine(
			coordinator,
			activeInteraction,
			timeSource,
			new MinecraftClientTargetValidator(),
			new CancelCandidatePicker(
				() -> ClientConfig.HANDLER.getConfig().getCancelHalfConeAngleDegrees()),
			logger,
			() -> ClientConfig.HANDLER.getConfig().getWheelHoldMillis());
		ClientPresentation presentation = new ClientPresentation(packetSender::sendToServer);

		ClientPingRuntime runtime = new ClientPingRuntime(
			markerStore,
			activeInteraction,
			coordinator,
			machine,
			new ClientPingActionDispatcher(
				packetSender,
				errorSink,
				logger,
				createRequestTracker,
				createRateLimiter,
				presentation),
			errorSink,
			logger,
			new WheelMouseCapture(logger),
			createRequestTracker,
			createRateLimiter,
			timeSource,
			presentation,
			feedback);
		runtime.contentPreview = new ClientPresentationPreview(presentation::previewAccess,
			() -> Game == null || Game.level == null ? null : new MinecraftPreviewReadContext(Game.level, runtime.localTick),
			PreviewLocalReaders.create(), (target, type) -> Optional.empty(), packetSender::sendToServer);
		return runtime;
	}

	/** Headless construction keeps all interaction behavior in this runtime; only world/input ports differ. */
	static ClientPingRuntime createForInteraction(ClientPingActionDispatcher.LocalErrorSink errors,
		ClientPingActionDispatcher.PacketSender sender, ClientRateLimitPolicy policy, InteractionTimeSource clock,
		nx.pingwheel.common.interaction.state.TargetValidator validator, InteractionAccess access,
		ClientPresentation presentation, @Nullable ClientInventory inventory, @Nullable ClientPresentationPreview preview,
		ClientMarkerStore markerStore, PingInteractionLogger logger) {
		return createForInteraction(errors, sender, policy, clock, validator, access, presentation, inventory, preview,
			markerStore, new PresentationReceiptFeedback() {
				public void play(MarkerSnapshot snapshot) {}
				public void chat(String owner, MarkerSnapshot snapshot, Component name) {}
			}, logger);
	}

	static ClientPingRuntime createForInteraction(ClientPingActionDispatcher.LocalErrorSink errors,
		ClientPingActionDispatcher.PacketSender sender, ClientRateLimitPolicy policy, InteractionTimeSource clock,
		nx.pingwheel.common.interaction.state.TargetValidator validator, InteractionAccess access,
		ClientPresentation presentation, @Nullable ClientInventory inventory, @Nullable ClientPresentationPreview preview,
		ClientMarkerStore markerStore, PresentationReceiptFeedback feedback,
		PingInteractionLogger logger) {
		var active = new ActiveInteraction();
		// Headless test seam only. The production create(...) path below
		// explicitly wires TargetResolutionLogger.global(Diagnostics.client()).
		var coordinator = new PingCaptureCoordinator(DefaultTargetResolver.builtIn(TargetResolutionLogger.noop()),
			active, PingCaptureLogger.noop());
		PingInteractionLogger interactionLogger = Objects.requireNonNull(logger, "logger");
		var limiter = new ClientCreateRateLimiter(clock, policy);
		var tracker = new CreateRequestTracker();
		var machine = new PingInteractionStateMachine(coordinator, active, clock, validator, new CancelCandidatePicker(),
			interactionLogger, () -> ClientConfig.HANDLER.getConfig().getWheelHoldMillis());
		var runtime = new ClientPingRuntime(markerStore, active, coordinator, machine,
			new ClientPingActionDispatcher(sender, errors, interactionLogger, tracker, limiter, presentation), errors, interactionLogger,
			new WheelMouseCapture(interactionLogger), tracker, limiter, clock, presentation, feedback);
		runtime.interactionAccess = Objects.requireNonNull(access);
		runtime.contentPreview = preview;
		runtime.inventory(inventory);
		return runtime;
	}

	/** Pairs the active listener's latest progress sample with this runtime's local tick for grace. */
	public void onObservedServerTime(ObservedServerClock source) {
		markerStore.onObservedServerTime(source, localTick);
	}

	/** Marker expiry plus periodic Precise capture; ordinary interaction remains event/frame driven. */
	public void onTick() {
		observeInteractionLifecycle();
		var lifecycle = interactionAccess.lifecycle();
		if (lifecycle.level() == null || !lifecycle.player()) { contentChat.clear(); return; }

		presentation.tick(Game != null && Game.getConnection() != null);
		syncPresentationNames();
		localTick++;
		synchronizePreciseBranch();
		if (preciseRefresh != null) preciseRefresh.tick(localTick);
		expireFallbackMarkers();
		reconcileContentReceipts();
		if (monitor.enabled()) {
			if (inventory != null) inventory.observeMonitorState();
			monitor.tick(localTick);
		}
	}

	/** Handles a claimed physical press immediately on the client thread. */
	public void onPress(long eventTimeMillis) {
		if (!observeInteractionLifecycle()) return;
		// An expired compatibility press can release the old virtual wheel and replay the new edge.
		if (resolvingSelector() || preparingWheel != null && preparingWheel == baselineToken) return;
		LongPressCompatibilityController.@NotNull ModeObservation mode = compatibilityController.observeModeTransition();
		if (clickOnlyWheelOpen()) {
			// Only adjacent presses of a virtual hold belong to the original Ping gesture.
			// A fresh down cancels even when it is the first event after the slice expired.
			if (!compatibilityController.extendVirtualHold(eventTimeMillis)) abandonWheel();
			return;
		}
		switch (mode) {
			case ENABLED -> {
				rapidDangerController.disableForCompatibility();
				compatibilityController.onPress(eventTimeMillis);
				return;
			}
			case JUST_DISABLED -> {
				// This edge already aborted the compatibility baseline and reset
				// the raw claim; it must not become a fresh first press.
				rapidDangerController.reset();
				return;
			}
			case DISABLED -> {
				if (!rapidDangerController.onPress(eventTimeMillis))
					compatibilityController.onPress(eventTimeMillis);
			}
		}
	}

	/**
	 * Compatibility overload for non-event callers.  Production raw input uses
	 * {@link #onPress(long)} so the timestamp is sampled at the mapping callback.
	 */
	public void onPress() {
		onPress(timeSource.nowMillis());
	}

	/**
	 * Handles a claimed physical release immediately. If capture is still
	 * asynchronous, the release is remembered by the machine and the next
	 * render frame commits it once the frozen capture arrives.
	 */
	public void onRelease() {
		if (!observeInteractionLifecycle() || resolvingSelector()) return;
		// A nested release cannot adjudicate a partially measured or not-yet-installed wheel.
		if (preparingWheel != null && preparingWheel == baselineToken && !clickOnlyWheelOpen()) { abort(); return; }
		switch (compatibilityController.observeModeTransition()) {
			case ENABLED -> {
				rapidDangerController.disableForCompatibility();
				compatibilityController.onRelease();
			}
			case JUST_DISABLED -> rapidDangerController.reset();
			case DISABLED -> rapidDangerController.onRelease();
		}
	}

	/**
	 * Advances presentation-only interaction timing for one GUI/render frame.
	 *
	 * <p>The frame path makes a capture-ready held interaction visible as an open
	 * selector and completes a release whose asynchronous capture arrived
	 * after the release event. It is the sole per-frame interaction path.
	 * Mouse capture is synchronized on this single frame path (and immediate
	 * release/press events) so visible transitions preserve the existing
	 * release/re-grab semantics without duplicate transitions.
	 */
	public void onRenderFrame(boolean keyDown) {
		if (!observeInteractionLifecycle() || resolvingSelector()) return;
		if (preparingWheel != null && preparingWheel == baselineToken) return;
		switch (compatibilityController.observeModeTransition()) {
			case ENABLED -> {
				rapidDangerController.disableForCompatibility();
				compatibilityController.onRenderFrame(keyDown);
			}
			case JUST_DISABLED -> rapidDangerController.reset();
			case DISABLED -> rapidDangerController.onRenderFrame(keyDown, timeSource.nowMillis());
		}
		if (!systemCursorWheelOpen() && (selectorInput != null || gestureSkipHold.active())) synchronizeNativeInput();
	}

	/**
	 * Observes the client lifecycle immediately at the shared client-world
	 * replacement/unload boundary. This updates the recorded world identity so
	 * a replaced level is not retained until a later tick or render frame, and
	 * it applies the existing discontinuity abort without closing the session.
	 */
	public void onClientLevelChanged() {
		clearTrackingPaint();
		clearWheelRecovery();
		observeInteractionLifecycle();
	}

	/**
	 * Explicitly abandons the active interaction without creating a default
	 * ping. The token is invalidated first so a late asynchronous capture cannot
	 * resurrect the interaction.
	 */
	public void abort() {
		abort(false);
	}

	private void abort(boolean interruptedWheel) {
		abandonWheel();
		if (interruptedWheel) interactionAccess.interruptInput();
		else interactionAccess.resetInput();
	}

	/** Leave any physical Ping claim intact until its matching release, so repeats cannot rearm it. */
	private void abandonWheel() {
		rapidDangerController.reset();
		compatibilityController.abort();
	}

	/** Raw mouse-look bridge; the runtime owns the accumulator, never a later camera ray. */
	public void onLookInput(double yawDegrees, double pitchDegrees) {
		lookInputTracker.acceptDegrees(yawDegrees, pitchDegrees);
	}

	/** Starts a fresh look baseline after a focus, capture, warp or cursor lifecycle change. */
	public void onLookInputReset() {
		lookInputTracker.reset();
	}

	private boolean isCompatibilityLive() {
		return ClientConfig.HANDLER.getConfig().isLongPressCompatibilityMode();
	}

	public void abortForScreenTransition() {
		abortingScreenTransition = true;
		try { abort(); }
		finally { abortingScreenTransition = false; }
	}

	/**
	 * Releases every client-side resource held by this runtime.
	 *
	 * <p>Called by {@code CommonClient} on disconnect before the runtime
	 * reference is dropped. The wheel mouse capture re-grabs the mouse here
	 * when this runtime released it and no screen is open, so a disconnect
	 * while the wheel is open can never leak a released mouse.
	 */
	public void close() {
		abort();
		contentChat.clear();
		pendingUnpings.clear();
		markerStore.clear();
		presentation.close();
		nameStore.clear();
		MarkerOverlayState.INSTANCE.clear();
		observedWorldIdentity = null;
		observedScreenIdentity = null;
		clearTrackingPaint();
		clearWheelRecovery();
		observedDimension = null;
		monitor.configure(false, monitor.selected());
		monitor.resetConnection();
	}

	/**
	 * True when the compatibility wrapper still owns a seeded or in-flight
	 * sequence even though the baseline phase may already be idle.
	 */
	public boolean hasCompatibilityState() {
		return compatibilityController.hasPendingState();
	}

	private boolean observeInteractionLifecycle() {
		var lifecycle = interactionAccess.lifecycle();
		boolean worldObserved = observedWorldIdentity != null;
		boolean worldChanged = worldObserved && (observedWorldIdentity != lifecycle.level()
			|| !Objects.equals(observedDimension, lifecycle.dimension()));
		if (worldChanged) clearWheelRecovery();
		if (worldObserved && lifecycle.level() == null) markerStore.breakServerTimeBaseline();
		boolean screenChanged = observedScreenIdentity != lifecycle.screen();
		boolean discontinuity = worldChanged || worldObserved && screenChanged;
		if (discontinuity || lifecycle.level() == null || !lifecycle.player() || !lifecycle.focused()
			|| lifecycle.screen() != null || lifecycle.overlay()) {
			if (lifecycle.level() != null && lifecycle.player() && lifecycle.focused() && !lifecycle.overlay()
				&& (screenChanged || lifecycle.screen() != null)) abortForScreenTransition();
			else abort();
		}
		observedWorldIdentity = lifecycle.level();
		observedDimension = lifecycle.dimension();
		observedScreenIdentity = lifecycle.screen();
		return !discontinuity && lifecycle.level() != null && lifecycle.player() && lifecycle.focused()
			&& lifecycle.screen() == null && !lifecycle.overlay();
	}

	/** No target raycast or removal side effect occurs while freezing this edge. */
	private Optional<FrozenPingPress> captureWheelPress() {
		return interactionAccess.capturePressRay().map(ray -> {
			@Nullable CancellationContext context = interactionAccess.cancellation(ray);
			return new FrozenPingPress(ray,
				context == null ? FrozenCancellation.NONE : machine.freezeCancellation(context));
		});
	}

	/** The immediate baseline press path used by the compatibility controller. */
	private Optional<PingInteractionAction> baselinePress(long rawPressTimestamp) {
		return baselinePress(rawPressTimestamp, captureWheelPress().orElse(null));
	}

	/** Starts capture with the same immutable aim and cancellation result, even for a deferred edge. */
	private Optional<PingInteractionAction> baselinePress(
		long rawPressTimestamp,
		@Nullable FrozenPingPress press
	) {
		InteractionToken token = machine.pressAt(rawPressTimestamp,
			press == null ? FrozenCancellation.NONE : press.cancellation());
		finishSelector(false);
		selectorPaint.reset(); // A new hold never inherits the departing hold's visual history or clock.
		if (!activeInteraction.isCurrent(token)) return Optional.empty();
		baselineToken = token;
		baselineHeld = true;
		baselineMenuOpened = false;
		ClientConfig config = ClientConfig.HANDLER.getConfig();
		selectorSettings = config.getSpatialSelector().snapshot();
		if (config.isGestureSkipHoldEnabled()) {
			gestureSkipHold.begin(rawPressTimestamp, selectorSettings.gestureSkipHoldMillis(), selectorSettings.deadzone());
		}
		selectorPolicy = raycastPolicy(config);
		selectorPingDistance = config.getPingDistance();
		selectorNativeDistance = Math.min(config.getRaycastDistance(), selectorPingDistance);
		selectorStyle = SpatialOverlayRenderer.Style.fromLegacyFontSizes(config.getWheelOpacity(), config.getWheelTargetOpacity(), config.getWheelFontSize(),
			config.getWheelTargetFontSize(), selectorSettings.rootDistance(), selectorSettings.submenuRadiusScale().doubleValue(),
			selectorSettings.showTrail(), selectorSettings.reduceMotion(), selectorSettings.trailLength(), selectorSettings.trailOpacity(),
			selectorSettings.inventoryMaxWidthFraction().doubleValue(), selectorSettings.inventoryMaxHeightFraction().doubleValue(),
			selectorSettings.highContrastEnabled(), selectorSettings.systemCursorActive());
		if (press == null) machine.abort();
		else {
			CapturedRay pressRay = press.ray();
			try { interactionAccess.capture(token, pressRay, (snapshot, candidates) -> completeCapture(token, snapshot, pressRay, candidates)); }
			catch (RuntimeException | LinkageError failure) { if (baselineToken == token) baselineAbort(); throw failure; }
		}
		syncMouse();
		// A previous screen/selector may relinquish native ownership during sync;
		// sample the settled press baseline rather than that owner's coordinates.
		if (baselineToken == token && gestureSkipHold.active())
			interactionAccess.inputFrame().ifPresent(frame -> interactionAccess.mousePosition().ifPresent(position ->
				gestureSkipHold.onMove(frame.window(), position.x(), position.y(), frame, rawPressTimestamp)));
		return Optional.empty();
	}

	/**
	 * The one mapping from the persistent target-selection settings to the
	 * immutable raycast policy: sampled at hold start for capture and re-sampled
	 * live by the selector toggle labels.
	 */
	private static RaycastPolicy raycastPolicy(ClientConfig config) {
		return RaycastPolicy.from(config.isMarkTransparentBlocks(), config.isMarkBlacklistedTargets(), config.isMarkFluids());
	}

	private boolean clickOnlyWheelOpen() {
		return selectorInput != null && ownsWheel(baselineToken)
			&& selectorSettings.wheelControlMode() == WheelControlMode.LEFT_CLICK_ONLY;
	}

	private boolean systemCursorWheelOpen() {
		return selectorInput != null && ownsWheel(baselineToken) && selectorSettings.systemCursorActive();
	}

	private void syncMouse() {
		interactionAccess.syncMouse(machine.phase(), systemCursorWheelOpen());
	}

	/** The machine becomes terminal before validation and dispatch, while the wheel still owns its preview. */
	private boolean resolvingSelector() {
		return selector != null && machine.phase() == PingInteractionPhase.IDLE;
	}

	private boolean isFreeInventoryPathActive() {
		return selector != null && selectorSettings.inventoryInteractionMode() == InventoryInteractionMode.FREE
			&& selector.inventoryPathActive();
	}

	private boolean refreshSelectorContent(long now) {
		@Nullable var opened = selector;
		return opened != null && navigateWheel(baselineToken, () -> opened.refreshContent(now));
	}

	private LongPressCompatibilityController.@NotNull BaselineOutcome baselineRelease() {
		// Both a physical release and the end of a virtual hold leave this wheel logically held.
		if (clickOnlyWheelOpen()) return baselineOutcome(Optional.empty(), ClientPingActionDispatcher.DispatchOutcome.OTHER);
		@Nullable InteractionToken releasing = baselineToken;
		if (releasing == null) return noSelection();
		long now = timeSource.nowMillis();
		SpatialSelectorSession.@Nullable InventoryInput inventoryInput = selector == null ? null : selector.previewInventoryInput();
		if (ownsWheel(releasing) && selector != null) {
			boolean freeInventory = isFreeInventoryPathActive();
			NativeSelectorInput.@Nullable Frame frame = wheelInputFrame().orElse(null);
			if (!ownsWheel(releasing) || !prepareSelection(frame, now, freeInventory)) return noSelection();
			if (freeInventory && !selector.inventoryPathActive()) {
				// This release revoked the inventory surface. Never submit a parent choice instead.
				baselineAbort();
				return noSelection();
			}
		}
		return finishBaseline(releasing, now, inventoryInput);
	}

	private boolean prepareSelection(NativeSelectorInput.@Nullable Frame frame, long now, boolean freeInventory) {
		if (frame == null) return !freeInventory || refreshSelectorContent(now);
		if (!prepareInventoryGeometry(frame, now, freeInventory)) return false;
		if (!selectorSettings.systemCursorActive()) return constrainPreparedSelector(frame, now);
		// A refresh can remove the item menu or the whole list. Never act on the page beneath it.
		@Nullable SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened = selector;
		SpatialController.@Nullable Viewport painted = opened == null ? null : opened.paintedViewport();
		return opened != null && painted != null && opened.onPaintedPage() && constrainSelectorViewport(painted, now);
	}

	/** The only terminal selection path for both Ping release and an admitted wheel click. */
	private LongPressCompatibilityController.@NotNull BaselineOutcome finishBaseline(@NotNull InteractionToken releasing,
		long now, SpatialSelectorSession.@Nullable InventoryInput inventoryInput) {
		baselineHeld = false;
		gestureSkipHold.reset();
		if (preciseRefresh != null) preciseRefresh.leave();
		@NotNull Optional<@NotNull PingInteractionAction> action;
		ClientPingActionDispatcher.@NotNull DispatchOutcome sent = ClientPingActionDispatcher.DispatchOutcome.OTHER;
		try {
			if (machine.phase() == PingInteractionPhase.WHEEL_OPEN && selector != null) {
				@NotNull SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened = selector;
				if (!ownsWheel(releasing)) return noSelection();
				var releaseContexts = new LinkedHashMap<>(selectorContexts);
				opened.presentedPrecise().ifPresent(painted -> releaseContexts.putAll(painted.contexts()));
				@Unmodifiable Map<String, CapturedPingContext> candidates = Map.copyOf(releaseContexts);
				@Nullable NativeSelectorContent content = selectorContent;
				@NotNull var result = machine.releaseSelectorAt(releasing, now, () -> proposal(opened.releaseIntent(now, inventoryInput)),
					id -> Optional.ofNullable(candidates.get(id)));
				action = result.action();
				if (baselineToken != releasing || !activeInteraction.isCurrent(releasing)) {
					if (action.isPresent()) rejectSelectorRelease(SelectorReleaseRejection.WRONG_TOKEN, releasing, content);
					action = Optional.empty();
				} else if (result.admittedIntent().isPresent()) {
					SelectorIntent<ClientInventory.PreviewEntryReference> intent = result.admittedIntent().get();
					if (intent instanceof SelectorIntent.ToggleNextCapture<ClientInventory.PreviewEntryReference> toggle)
						interactionAccess.applyToggle(toggle.toggle(), now);
					else if (intent instanceof SelectorIntent.SelectInventory<ClientInventory.PreviewEntryReference> selected) {
						dispatchInventory(selected.reference(), selected.itemType().id());
					} else if (intent instanceof SelectorIntent.CreateProperty<ClientInventory.PreviewEntryReference> property) {
						var authorized = content == null ? Optional.<PresentationPropertyIntent>empty()
							: content.intent(property.property().ref(), property.property().pingTypeId());
						boolean owned = baselineToken == releasing && activeInteraction.isCurrent(releasing);
						boolean admittedType = false;
						if (owned && authorized.isPresent() && action.isPresent()) {
							PingType requestedType = PingTypeCatalog.builtIn()
								.findById(property.property().pingTypeId()).orElseThrow();
							admittedType = propertyTypes(candidates.get(property.candidate().candidateId()))
								.contains(requestedType);
						}
						if (owned && authorized.isPresent() && action.isPresent() && admittedType)
							sent = dispatcher.dispatchOutcome(action.get(), List.of(property.property()));
						else if (!owned)
							rejectSelectorRelease(SelectorReleaseRejection.WRONG_TOKEN, releasing, content);
						else if (authorized.isEmpty())
							// The preview projection can be empty while the property mask is
							// still authorized (for example a RESET with a new pending view).
							// Do not claim a permission denial without an actual deny decision.
							rejectSelectorRelease(SelectorReleaseRejection.PRESENTATION_NOT_READY, releasing, content);
						else if (!admittedType)
							rejectSelectorRelease(SelectorReleaseRejection.RAY_TYPE_LOCATOR_MISMATCH, releasing, content);
					} else if (action.isPresent()) sent = dispatchInteractionRelease(action.get());
				} else if (action.isPresent()) sent = dispatchInteractionRelease(action.get());
			} else {
				action = machine.updateAt(false, WheelSelection.NONE, now);
				if (baselineToken != releasing || !activeInteraction.isCurrent(releasing)) {
					if (action.isPresent()) rejectSelectorRelease(SelectorReleaseRejection.WRONG_TOKEN, releasing, null);
					action = Optional.empty();
				}
				if (action.isPresent()) sent = dispatchInteractionRelease(action.get());
			}
			return baselineOutcome(action, sent);
		} finally {
			if (baselineToken == releasing) {
				if (machine.phase() == PingInteractionPhase.IDLE) finishSelector(false);
				syncMouse();
				synchronizeNativeInput();
			}
		}
	}

	private ClientPingActionDispatcher.DispatchOutcome dispatchInteractionRelease(PingInteractionAction action) {
		if (!(action instanceof PingInteractionAction.CancelMarker cancel)) return dispatcher.dispatchOutcome(action);
		MarkerId id = cancel.markerId();
		@Nullable ClientMarker marker = markerStore.marker(id).orElse(null);
		if (marker != null && (!marker.owner().equals(cancel.owner())
			|| !marker.target().dimensionId().equals(cancel.dimensionId()))) {
			return ClientPingActionDispatcher.DispatchOutcome.OTHER;
		}
		if (dismissExpiredUnping(cancel) || markerStore.isAuthoritativelyRemoved(id)) {
			return ClientPingActionDispatcher.DispatchOutcome.OTHER;
		}
		if (marker == null || !presentation.ready()) return dispatcher.dispatchOutcome(action);

		// Correlate before transport; a synchronous expiry can arrive during send.
		@Nullable PingInteractionAction.CancelMarker previous = pendingUnpings.put(id, cancel);
		try {
			return dispatcher.dispatchOutcome(action);
		} catch (RuntimeException | LinkageError failed) {
			if (pendingUnpings.get(id) == cancel) {
				if (previous == null) pendingUnpings.remove(id);
				else pendingUnpings.put(id, previous);
			}
			throw failed;
		}
	}

	private boolean dismissExpiredUnping(PingInteractionAction.CancelMarker cancel) {
		if (!markerStore.dismissExpiredOwned(cancel.markerId(), cancel.owner(), cancel.dimensionId())) return false;
		forgetMarkerDisplay(cancel.markerId());
		return true;
	}

	private void rejectSelectorRelease(SelectorReleaseRejection rejection, InteractionToken token,
		@Nullable NativeSelectorContent content) {
		long revision = content == null ? ClientInventory.NO_REQUEST : content.requestId();
		logger.debug(() -> "The client rejected the selector release before admitting it: reason=" + rejection.code()
			+ " token=" + token.sequence() + " revision=" + revision
			+ " route=selector action=false admitted=false");
	}

	private LongPressCompatibilityController.BaselineOutcome baselinePresentFrame(boolean keyDown) {
		return baselinePresentFrame(keyDown, timeSource.nowMillis());
	}

	private LongPressCompatibilityController.BaselineOutcome baselinePresentFrame(
		boolean keyDown,
		long frameTimeMillis
	) {
		return baselinePresentFrame(keyDown, frameTimeMillis, frameTimeMillis);
	}

	private LongPressCompatibilityController.BaselineOutcome baselinePresentFrame(
		boolean keyDown,
		long frameTimeMillis,
		long observedTimeMillis
	) {
		@Nullable InteractionToken presented = baselineToken;
		if (!keyDown && machine.phase() != PingInteractionPhase.WHEEL_OPEN) baselineHeld = false;
		@NotNull Optional<NativeSelectorInput.@NotNull Frame> inputFrame = machine.phase() == PingInteractionPhase.IDLE
			|| systemCursorWheelOpen() ? Optional.empty() : wheelInputFrame();
		if (presented != baselineToken) return noSelection();
		if (!baselineHeld || ClientConfig.HANDLER.getConfig().isLongPressCompatibilityMode()) gestureSkipHold.reset();
		inputFrame.ifPresentOrElse(gestureSkipHold::synchronize, gestureSkipHold::rePrime);
		machine.presentFrameAt(keyDown && inputFrame.isPresent(), observedTimeMillis,
			baselineHeld && gestureSkipHold.eligible(frameTimeMillis));
		if (selectorContent != null && machine.phase() != PingInteractionPhase.IDLE) {
			try { selectorContent.tick(); }
			catch (RuntimeException | LinkageError unavailable) {
				Diagnostics.client().atDetailed().rateLimited(SELECTOR_CONTENT_UPDATE_FAILURE).report(Level.WARN,
					"selector-content-update", "client",
					"The selector content preview could not be updated, so this update was skipped and the preview will be retried on a later frame.",
					() -> "selector content update unavailable capture=" + activeInteraction.currentContext().orElse(null)
						+ " phase=" + machine.phase() + " tick=" + localTick, unavailable);
			}
		}
		if (machine.phase() == PingInteractionPhase.WHEEL_OPEN) {
			if (!ownsWheel(presented)) return noSelection();
			baselineMenuOpened = true;
			if (selector == null) openSelector(frameTimeMillis);
			if (!ownsWheel(presented)) return noSelection();
			if (systemCursorWheelOpen()) {
				// The frame that made opening eligible can still describe vanilla's grab.
				syncMouse();
				if (!ownsWheel(presented)) return noSelection();
				inputFrame = wheelInputFrame();
				if (!ownsWheel(presented)) return noSelection();
			}
			if (selector != null && inputFrame.isPresent() && !presentSelectorFrame(inputFrame.get(), frameTimeMillis))
				return noSelection();
			synchronizePreciseBranch();
		}
		// Only an explicit release or click can end the wheel. A stale false key
		// state on a later frame must not commit it. A pressed interaction still uses false here so an
		// asynchronous capture that completes after release can commit its one
		// short action on this frame.
		boolean actionKeyDown = keyDown || machine.phase() == PingInteractionPhase.WHEEL_OPEN;
		Optional<PingInteractionAction> action = machine.updateAt(actionKeyDown, WheelSelection.NONE, observedTimeMillis);
		if (baselineToken != presented || !activeInteraction.isCurrent(presented)) action = Optional.empty();
		var sent = action.isPresent() ? dispatcher.dispatchOutcome(action.get()) : ClientPingActionDispatcher.DispatchOutcome.OTHER;
		var outcome = baselineOutcome(action, sent);
		if (baselineToken == presented && machine.phase() == PingInteractionPhase.IDLE) finishSelector(false);
		if (!systemCursorWheelOpen()) syncMouse();
		return outcome;
	}

	private LongPressCompatibilityController.BaselineOutcome baselineOutcome(Optional<PingInteractionAction> action,
		ClientPingActionDispatcher.DispatchOutcome sent) {
		return new LongPressCompatibilityController.BaselineOutcome(action,
			sent == ClientPingActionDispatcher.DispatchOutcome.CREATE_SENT
				? LongPressCompatibilityController.DispatchOutcome.CREATE_SENT : LongPressCompatibilityController.DispatchOutcome.NOT_SENT,
			baselineMenuOpened);
	}

	private static LongPressCompatibilityController.BaselineOutcome noSelection() {
		return new LongPressCompatibilityController.BaselineOutcome(Optional.empty(),
			LongPressCompatibilityController.DispatchOutcome.NOT_SENT, false);
	}

	private void baselineAbort() {
		CapturedPingContext abortedCapture = activeInteraction.currentContext().orElse(null);
		machine.abort();
		if (validatingFrozenTapToken != null) {
			activeInteraction.invalidate(validatingFrozenTapToken);
			validatingFrozenTapToken = null;
		}
		if (baselineToken != null) activeInteraction.invalidate(baselineToken);
		baselineHeld = false;
		baselineToken = null;
		finishSelector(true, abortedCapture);
		interactionAccess.disposeMouse(abortingScreenTransition);
	}

	private void startHeldPreview(CapturedPingContext capture) {
		if (!baselineHeld || baselineToken != capture.token() || selectorContent != null) return;
		selectorContent = new NativeSelectorContent(capture, contentPreview, () -> inventory, this::propertyTypes, this::inventoryTypes,
			ref -> {
				String key = "settings.pingforit.presentation.field." + ref.fieldId().replace(':', '_').replace('.', '_') + ".name";
				if (Language.getInstance().has(key)) return Component.translatable(key);
				String advertised = presentation.previewAccess(capture.resolvedTarget().targetType().id())
					.map(access -> access.adapters().get(ref.adapterId())).map(adapter -> adapter.fields().get(ref.fieldId()))
					.map(nx.pingwheel.common.presentation.PresentationField::label).orElse(ref.fieldId());
				return Component.literal(advertised.substring(0, Math.min(64, advertised.length())));
			},
			json -> {
				if (Game == null || Game.level == null) return null;
				try { return Component.Serializer.fromJson(json, Game.level.registryAccess()); }
				catch (RuntimeException | LinkageError invalid) {
					Diagnostics.client().atDetailed().rateLimited(SELECTOR_NAME_DECODE_FAILURE).report(Level.WARN,
						"selector-content-name-decode", "client",
						"The selector could not decode a preview target-name value, so the target-name property was omitted from this preview update.",
						() -> "selector target name unavailable capture=" + capture + " nameJson=" + json, invalid);
					return null;
				}
			});
		try { selectorContent.begin(interactionAccess.lifecycle().level()); }
		catch (RuntimeException | LinkageError unavailable) {
			reportSelectorPreviewStartFailure(capture.token(), machine.phase(), localTick, unavailable);
		}
	}

	static void reportSelectorPreviewStartFailure(InteractionToken token, PingInteractionPhase phase,
		long tick, Throwable failure) {
		Diagnostics.client().atNormal().rateLimited(SELECTOR_CONTENT_INIT_FAILURE).report(Level.WARN,
			"selector-content-init", "preview-start-failed",
			"The selector content preview failed while starting, so the error was contained and did not block the selector interaction.",
			() -> "token=" + token.sequence() + " phase=" + phase + " tick=" + tick, failure);
	}

	static void reportSelectorProjectionUpdateSkipped(InteractionToken token,
		SpatialSelectorSession.ContentFence fence, PingInteractionPhase phase, long tick, Throwable failure) {
		Diagnostics.client().atNormal().rateLimited(SELECTOR_CONTENT_READ_FAILURE).report(Level.WARN,
			"selector-content-read", "projection-update-skipped",
			"The selector could not read a content projection update, so this update was skipped and the selector kept its existing content.",
			() -> "token=" + token.sequence() + " phase=" + phase + " tick=" + tick
				+ " selectorSession=" + fence.selectorSession() + " requestId=" + fence.requestId()
				+ " previewSession=" + fence.previewSession() + " candidateId=" + fence.candidateId(), failure);
	}

	static void reportSelectorPreviewCloseFailure(long token, PingInteractionPhase phase, long tick,
		boolean hard, Throwable failure) {
		Diagnostics.client().atNormal().rateLimited(SELECTOR_CONTENT_CLOSE_FAILURE).report(Level.WARN,
			"selector-content-close", "preview-close-failed",
			"Closing the selector content preview failed, so the close error was contained and the selector finished closing.",
			() -> "token=" + token + " phase=" + phase + " hard=" + hard + " tick=" + tick, failure);
	}

	private List<PingType> propertyTypes(CapturedPingContext context) {
		Target target = context.resolvedTarget().target();
		String registry = null;
		Set<String> tags = Set.of();
		if (target instanceof Target.BlockTarget block) registry = block.blockRegistryId();
		else if (target instanceof Target.ExternalBlockTarget external) registry = external.expectedBlockRegistryId();
		else if (target instanceof Target.EntityTarget entity) {
			Entity live = Game == null || Game.level == null ? null : GameContext.getEntity(entity.locator());
			if (live != null && !live.isRemoved() && target.dimensionId().equals(Game.level.dimension().location().toString())) {
				registry = BuiltInRegistries.ENTITY_TYPE.getKey(live.getType()).toString();
				tags = BuiltInRegistries.ENTITY_TYPE.getHolder(BuiltInRegistries.ENTITY_TYPE.getKey(live.getType())).stream()
					.flatMap(holder -> holder.tags()).map(tag -> tag.location().toString()).collect(java.util.stream.Collectors.toSet());
			}
		}
		if (registry != null && !(target instanceof Target.EntityTarget)) {
			var id = ResourceLocation.tryParse(registry);
			if (id != null && BuiltInRegistries.BLOCK.containsKey(id))
				tags = BuiltInRegistries.BLOCK.getHolder(id).stream().flatMap(holder -> holder.tags()).map(tag -> tag.location().toString())
					.collect(java.util.stream.Collectors.toSet());
		}
		return PresentationPropertyPingTypes.builtIn().effective(registry, tags).stream()
			.flatMap(id -> PingTypeCatalog.builtIn().findById(id).stream()).toList();
	}

	/**
	 * The inventory item policy for the held target's accepted block registry:
	 * the property policy plus a deduplicated {@code take} only for an actual
	 * chest tag. Inventory menus open only for ordinary or provider-backed block
	 * containers, so this reads the accepted registry holder's tags without a
	 * new world look; a Sable candidate contributes only its client-expected
	 * registry, the same accepted menu gate the property policy already uses.
	 */
	private List<PingType> inventoryTypes(CapturedPingContext context) {
		Target target = context.resolvedTarget().target();
		String registry = null;
		if (target instanceof Target.BlockTarget block) registry = block.blockRegistryId();
		else if (target instanceof Target.ExternalBlockTarget external) registry = external.expectedBlockRegistryId();
		Set<String> tags = Set.of();
		if (registry != null) {
			var id = ResourceLocation.tryParse(registry);
			if (id != null && BuiltInRegistries.BLOCK.containsKey(id))
				tags = BuiltInRegistries.BLOCK.getHolder(id).stream().flatMap(holder -> holder.tags()).map(tag -> tag.location().toString())
					.collect(java.util.stream.Collectors.toSet());
		}
		return InventoryItemPingTypes.builtIn().effective(registry, tags).stream()
			.flatMap(id -> PingTypeCatalog.builtIn().findById(id).stream()).toList();
	}

	private void openSelector(long now) {
		CapturedPingContext context = activeInteraction.currentContext().filter(value -> value.token() == baselineToken).orElse(null);
		if (context == null) return;
		startHeldPreview(context);
		if (context.token() != baselineToken || !activeInteraction.isCurrent(context.token())
			|| machine.phase() != PingInteractionPhase.WHEEL_OPEN) return;
		selectorContexts.clear();
		SpatialSelectorSession.CapturedTarget ordinary = new SpatialSelectorSession.CapturedTarget("ordinary", context.resolvedTarget(),
			context.blockHitFace(), Optional.empty());
		selectorContexts.put("ordinary", context);
		if (context.selectorCandidates().isPresent()) {
			var set = context.selectorCandidates().get();
			var candidate = set.ordinary();
			selectorContexts.put(Integer.toString(candidate.candidateId()), context);
			ordinary = new SpatialSelectorSession.CapturedTarget(Integer.toString(candidate.candidateId()), candidate.resolvedTarget(),
				context.blockHitFace(), Optional.of(candidate.worldHit()));
		}
		long request = selectorContent == null ? ClientInventory.NO_REQUEST : selectorContent.requestId();
		var fence = new SpatialSelectorSession.ContentFence(context.token().sequence(), request, context.token().sequence(), ordinary.candidateId());
		@Nullable var content = selectorContent;
		var token = context.token();
		var captured = ordinary;
		Object level = interactionAccess.lifecycle().level();
		@Nullable var opened = prepareWheel(token, Stage.OPEN, () -> {
			var session = new SpatialSelectorSession<ClientInventory.PreviewEntryReference>(captured, Map.of(), selectorSettings,
				fence, (target, bound) -> {
					try { return content == null ? null : content.read(target, bound); }
					catch (RuntimeException | LinkageError unavailable) {
						reportSelectorProjectionUpdateSkipped(context.token(), bound, machine.phase(), localTick, unavailable);
						return null;
					}
				}, interactionAccess.listGeometry(selectorStyle));
			session.beginLivePrecise(token, level);
			return session;
		});
		if (opened == null) return;
		selector = opened;
		preciseRefresh = new PreciseCaptureRefresh(token, level, selectorSettings.preciseCapturePeriodTicks(),
			() -> interactionAccess.capturePressRay().map(ray -> new PreciseCaptureRefresh.Inputs(token, level, ray,
				selectorPolicy, selectorNativeDistance, selectorPingDistance)),
			() -> selector == opened && baselineHeld && baselineToken == token && activeInteraction.isCurrent(token)
				&& interactionAccess.lifecycle().level() == level && machine.phase() == PingInteractionPhase.WHEEL_OPEN,
			interactionAccess::capturePrecise, interactionAccess::capturePreciseDistant,
			update -> { if (selector == opened && baselineToken == token && interactionAccess.lifecycle().level() == level)
				opened.updatePrecise(update, timeSource.nowMillis()); });
		// The shortcut still qualifies a system-cursor hold, but its relative path has no absolute meaning.
		boolean systemCursor = selectorSettings.systemCursorActive();
		boolean replay = !systemCursor && gestureSkipHold.active();
		GestureSkipHold.@NotNull Trajectory trajectory = gestureSkipHold.take();
		// Keep sample timing and corners, not merely the final pointer. This only
		// seeds gesture history; machine eligibility still belongs to this frame.
		long start = replay ? trajectory.pressTimeMillis() : now;
		if (prepareWheel(token, Stage.OPEN, () -> opened.open(start)) == null) return;
		// Constructing a session alone does not prove that its initial content can be opened.
		wheelPrepared(Stage.OPEN);
		if (!systemCursor) {
			@NotNull Optional<NativeSelectorInput.@NotNull Frame> frame = wheelInputFrame();
			if (!ownsWheel(token) || frame.isPresent() && !constrainSelector(frame.get(), start)) return;
		}
		if (replay) for (var sample : trajectory.samples()) {
			if (selector != opened || context.token() != baselineToken || !activeInteraction.isCurrent(context.token())) return;
			if (!navigateWheel(token, () -> opened.moveGui(sample.deltaX(), sample.deltaY(), sample.timeMillis()))) return;
		}
		if (selector != opened || context.token() != baselineToken || !activeInteraction.isCurrent(context.token())) return;
		selectorInput = new NativeSelectorInput(opened);
		selectorInput.open(systemCursor);
		if (clickOnlyWheelOpen()) rapidDangerController.reset();
		if (selectorSettings.wheelControlMode().usesWheelClick()) interactionAccess.warnWheelClickConflict();
	}

	private SelectorReleaseProposal<SelectorIntent<ClientInventory.PreviewEntryReference>> proposal(
		SelectorIntent<ClientInventory.PreviewEntryReference> intent) {
		return switch (intent) {
			case SelectorIntent.None<ClientInventory.PreviewEntryReference> ignored -> new SelectorReleaseProposal.None<>();
			case SelectorIntent.CancelOwnMarker<ClientInventory.PreviewEntryReference> cancel -> new SelectorReleaseProposal.Cancel<>(cancel);
			case SelectorIntent.ToggleNextCapture<ClientInventory.PreviewEntryReference> toggle -> new SelectorReleaseProposal.Local<>(toggle);
			case SelectorIntent.CreateTarget<ClientInventory.PreviewEntryReference> create -> new SelectorReleaseProposal.Create<>(
				create.candidate().candidateId(), create.candidate().resolvedTarget(), create.pingType(), create,
				create.admission(), create.presentationRevision());
			case SelectorIntent.CreateProperty<ClientInventory.PreviewEntryReference> property -> new SelectorReleaseProposal.Create<>(
				property.candidate().candidateId(), property.candidate().resolvedTarget(), property.mainType(), property);
			case SelectorIntent.SelectInventory<ClientInventory.PreviewEntryReference> selected -> new SelectorReleaseProposal.Create<>(
				selected.candidate().candidateId(), selected.candidate().resolvedTarget(), selected.mainType(), selected);
		};
	}

	private void finishSelector(boolean hard) {
		finishSelector(hard, activeInteraction.currentContext().orElse(null));
	}

	private void finishSelector(boolean hard, CapturedPingContext closingCapture) {
		long closingToken = closingCapture == null ? 0L : closingCapture.token().sequence();
		PingInteractionPhase closingPhase = machine.phase();
		gestureSkipHold.reset();
		if (preciseRefresh != null) preciseRefresh.end();
		preciseRefresh = null;
		if (baselineToken != null) activeInteraction.invalidate(baselineToken);
		baselineToken = null;
		baselineHeld = false;
		if (selectorInput != null) selectorInput.release();
		lastSelectorFrame = null;
		paintedSelectorFrame = null;
		if (selector != null) selector.abort();
		selector = null; selectorInput = null;
		NativeSelectorContent old = selectorContent;
		selectorContent = null;
		selectorContexts.clear(); wheelSelection = WheelSelection.NONE;
		if (hard) selectorPaint.reset();
		try { if (old != null) old.close(); }
		catch (RuntimeException | LinkageError unavailable) {
			reportSelectorPreviewCloseFailure(closingToken, closingPhase, localTick, hard, unavailable);
		}
	}

	private boolean ownsWheel(@Nullable InteractionToken token) {
		return token != null && baselineToken == token && activeInteraction.isCurrent(token)
			&& machine.phase() == PingInteractionPhase.WHEEL_OPEN;
	}

	private void clearWheelRecovery() {
		interruptedStages.clear();
	}

	private void wheelFailed(@Nullable InteractionToken token, WheelLayoutFailure failure) {
		boolean aborted = ownsWheel(token);
		boolean tail = token == null && baselineToken == null && selector == null;
		if (aborted) {
			// Fence the token and release every input/preview owner before diagnostics or chat can re-enter.
			abort(true);
		} else if (tail) selectorPaint.reset();
		if (failure.report(aborted, tail) && aborted) interruptedStages.add(failure.stage());
		if (aborted) WheelFailureNotice.showOnce(failure.getCause());
	}

	private void wheelPrepared(Stage stage) {
		if (!interruptedStages.remove(stage)) return;
		stage.recovered();
	}

	/** Only CPU-side layout, metrics, viewport and immutable projection work may enter here. */
	private <T> @Nullable T prepareWheel(@Nullable InteractionToken token, Stage stage, Supplier<T> work) {
		if (!ownsWheel(token) || preparingWheel == token) return null;
		@Nullable InteractionToken previous = preparingWheel;
		preparingWheel = token;
		try {
			T result = work.get();
			if (interruptedStages.contains(stage) && stage != Stage.OPEN && ownsWheel(token)
				&& !(result instanceof Optional<?> frame && frame.isEmpty())) wheelPrepared(stage);
			return ownsWheel(token) ? result : null;
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			wheelFailed(token, WheelLayoutFailure.at(stage, failure));
			return null;
		} finally { preparingWheel = previous; }
	}

	/** A stored measurement callback can run again inside navigation. */
	private boolean navigateWheel(@Nullable InteractionToken token, @NotNull Runnable navigation) {
		return navigateWheelResult(token, () -> { navigation.run(); return true; }) != null;
	}

	private <T> @Nullable T navigateWheelResult(@Nullable InteractionToken token, @NotNull Supplier<@NotNull T> navigation) {
		if (!ownsWheel(token) || preparingWheel == token) return null;
		@Nullable InteractionToken previous = preparingWheel;
		preparingWheel = token;
		try {
			@NotNull T result = navigation.get();
			return ownsWheel(token) ? result : null;
		}
		catch (@NotNull WheelLayoutFailure failure) { wheelFailed(token, failure); return null; }
		finally { preparingWheel = previous; }
	}

	private boolean tickSelector(long now) {
		@Nullable var opened = selector;
		return opened != null && navigateWheel(baselineToken, () -> opened.tick(now));
	}

	private boolean tickSelectorAfterContent(long now, boolean pointerOwned) {
		@Nullable SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened = selector;
		return opened != null && navigateWheel(baselineToken, () -> opened.tickAfterContent(now, pointerOwned));
	}

	private @NotNull Optional<NativeSelectorInput.@NotNull Frame> wheelInputFrame() {
		if (machine.phase() != PingInteractionPhase.WHEEL_OPEN) return interactionAccess.inputFrame();
		@Nullable Optional<NativeSelectorInput.@NotNull Frame> frame =
			prepareWheel(baselineToken, Stage.WINDOW, interactionAccess::inputFrame);
		if (frame == null) return Optional.empty(); // abort or replacement: never overwrite a new owner's sample
		lastSelectorFrame = frame.orElse(null);
		// Observe handoffs and scale changes before a due edge step, even without a mouse callback.
		if (selectorInput != null) {
			if (lastSelectorFrame == null) {
				selectorInput.rePrime();
				if (selectorSettings.systemCursorActive() && selector != null) selector.pauseSystemCursor();
			} else selectorInput.synchronize(lastSelectorFrame);
		}
		return frame;
	}

	public Optional<SpatialSelectorSession.Snapshot> selectorSnapshot() {
		@Nullable var opened = selector;
		if (opened == null) return Optional.empty();
		var frame = wheelInputFrame();
		if (selector != opened || frame.isPresent() && !constrainSelector(frame.get(), timeSource.nowMillis())) return Optional.empty();
		return Optional.ofNullable(prepareWheel(baselineToken, Stage.SNAPSHOT, opened::snapshot));
	}

	private boolean constrainSelector(@NotNull NativeSelectorInput.Frame frame, long nowMillis) {
		return prepareInventoryGeometry(frame, nowMillis, false) && constrainPreparedSelector(frame, nowMillis);
	}

	private boolean constrainPreparedSelector(@NotNull NativeSelectorInput.Frame frame, long nowMillis) {
		return prepareWheel(baselineToken, Stage.VIEWPORT, () -> {
			selector.constrainPointer(selectorPaint.lastViewport(frame.guiWidth(), frame.guiHeight()), nowMillis);
			return true;
		}) != null;
	}

	/** The interaction frame samples the pan once. Navigation retargets that projection, paint only consumes it. */
	private boolean presentSelectorFrame(NativeSelectorInput.@NotNull Frame frame, long nowMillis) {
		@Nullable SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened = selector;
		if (opened == null) return false;
		boolean systemCursor = selectorSettings.systemCursorActive();
		long inputPage = systemCursor ? opened.pageGeneration() : 0;
		boolean freeInventory = isFreeInventoryPathActive();
		if (!prepareInventoryGeometry(frame, nowMillis, systemCursor || freeInventory)) return false;
		SpatialController.@Nullable Viewport viewport = selectorViewport(frame, nowMillis, false);
		if (viewport == null) return false;
		if (systemCursor) {
			@Nullable InteractionToken token = baselineToken;
			boolean reliable = applySystemCursor(frame, viewport, nowMillis, inputPage);
			if (!ownsWheel(token) || !tickSelectorAfterContent(nowMillis, reliable)) return false;
		} else {
			if (!constrainSelectorViewport(viewport, nowMillis)) return false;
			if (freeInventory && opened.inventoryPathActive()) {
				// A click-only wheel or virtual hold need not have a physical key down.
				boolean owned = selectorInput != null && selectorInput.ownsInput() && ownsPointer(frame);
				if (!tickSelectorAfterContent(nowMillis, owned)) return false;
			} else if (!freeInventory && !tickSelector(nowMillis)) return false;
		}
		SpatialController.@Nullable Viewport retargeted = selectorViewport(frame, nowMillis, true);
		return retargeted != null && constrainSelectorViewport(retargeted, nowMillis);
	}

	private SpatialController.@Nullable Viewport selectorViewport(NativeSelectorInput.@NotNull Frame frame, long nowMillis,
		boolean retarget) {
		SpatialController.@Nullable Snapshot snapshot = prepareWheel(baselineToken, Stage.SNAPSHOT, selector::radialSnapshot);
		if (snapshot == null) return null;
		long nanos = java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(nowMillis);
		return prepareWheel(baselineToken, Stage.VIEWPORT, () -> retarget ? selectorPaint.retargetViewport(snapshot, selectorStyle, nanos)
			: selectorPaint.prepareViewport(snapshot, frame.guiWidth(), frame.guiHeight(), selectorStyle, nanos));
	}

	private boolean constrainSelectorViewport(SpatialController.@NotNull Viewport viewport, long nowMillis) {
		return prepareWheel(baselineToken, Stage.VIEWPORT, () -> {
			selector.constrainPointer(viewport, nowMillis);
			return true;
		}) != null;
	}

	/** Only a presenting frame or an owned press/scroll may consume absolute movement evidence. */
	private boolean applySystemCursor(NativeSelectorInput.@NotNull Frame frame, SpatialController.@NotNull Viewport viewport,
		long nowMillis, long inputPage) {
		@Nullable InteractionToken token = baselineToken;
		@Nullable NativeSelectorInput input = selectorInput;
		@Nullable SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened = selector;
		if (input == null || opened == null) return false;
		NativeSelectorInput.@Nullable CursorSample polled = prepareWheel(token, Stage.WINDOW, () -> input.sampleSystemCursor(frame,
			input.ownsInput() && ownsPointer(frame) ? interactionAccess.readSystemCursor() : null));
		// Revocation can return to Details before we poll. Keep the position, not movement from the departed page.
		// The adapter fenced deferred evidence before polling. This sample is the new page's baseline.
		NativeSelectorInput.@Nullable CursorSample sample = polled != null && inputPage != opened.pageGeneration()
			? new NativeSelectorInput.CursorSample(polled.guiX(), polled.guiY(), false, false) : polled;
		return prepareWheel(token, Stage.VIEWPORT, () -> {
			opened.applySystemCursor(viewport, sample, nowMillis);
			return true;
		}) != null && sample != null;
	}
	/**
	 * Interaction geometry is measured before viewport confinement and before
	 * move/scroll/release/tick paths. Paint-only frames use the same preparation
	 * without advancing interaction time.
	 */
	private boolean prepareInventoryGeometry(@NotNull NativeSelectorInput.Frame frame, long nowMillis, boolean refreshContent) {
		@Nullable var opened = selector;
		@Nullable var token = baselineToken;
		if (opened == null || selectorStyle == null || token == null) return false;
		ClientMonitorCollector collector = monitor.collector();
		boolean measuring = collector.enabled();
		if (measuring) collector.begin(Lane.PREVIEW, Phase.PREPARE);
		try {
			return prepareWheel(token, Stage.INVENTORY, () -> {
				opened.prepareInventoryGeometry(view -> {
					try {
						var geometry = interactionAccess.listGeometry(selectorStyle, frame, view);
						if (interruptedStages.contains(Stage.ROW) && !view.rows().isEmpty() && ownsWheel(token)) wheelPrepared(Stage.ROW);
						return geometry;
					} catch (RuntimeException | LinkageError | AssertionError failure) {
						throw WheelLayoutFailure.at(Stage.INVENTORY, failure);
					}
				}, this::inventoryDisplay, nowMillis, refreshContent);
				return true;
			}) != null;
		} finally { if (measuring) collector.end(Lane.PREVIEW, Phase.PREPARE); }
	}

	private SpatialInventoryView.@Nullable RowDisplay inventoryDisplay(SpatialInventoryView.Row row) {
		try { return interactionAccess.inventoryDisplay(row); }
		catch (RuntimeException | LinkageError | AssertionError unavailable) {
			Diagnostics.client().atNormal().rateLimited(INVENTORY_ROW_DISPLAY_FAILURE).report(Level.WARN,
				"selector/inventory-row-display", "text-only",
				"The selector could not resolve the display for an inventory row, so it will show a fallback label without an icon.",
				() -> "stage=row-display lane=" + row.resourceKind() + " rowId=" + row.key() + " itemId=" + row.itemId(), unavailable);
			return new SpatialInventoryView.RowDisplay(
				row.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID
					? nx.pingwheel.common.presentation.inventory.client.ClientFluidDisplay.fallbackName(row.label()) : Component.translatable(row.label()));
		}
	}

	public void drawSelector(@Nullable GuiGraphics graphics) {
		drawSelector(graphics, SpatialOverlayRenderer.FrameEntry.UNKNOWN);
	}

	public void drawSelector(@Nullable GuiGraphics graphics, SpatialOverlayRenderer.FrameEntry entry) {
		// Even a replacement token must not enter the shared painter inside a recoverable layout callback.
		if (preparingWheel != null || drawingSelector) return;
		ClientMonitorCollector collector = monitor.collector();
		boolean measuring = collector.enabled();
		if (measuring) collector.begin(Lane.PREVIEW, Phase.DRAW);
		drawingSelector = true;
		try { drawSelectorUnmeasured(graphics, entry); }
		finally {
			drawingSelector = false;
			if (measuring) collector.end(Lane.PREVIEW, Phase.DRAW);
		}
	}
	private void drawSelectorUnmeasured(@Nullable GuiGraphics graphics, SpatialOverlayRenderer.FrameEntry entry) {
		@Nullable var opened = selector;
		@Nullable var token = baselineToken;
		if (selectorStyle == null || (opened == null && !selectorPaint.isAnimating())) return;
		Optional<NativeSelectorInput.Frame> inputFrame;
		try { inputFrame = wheelInputFrame(); }
		catch (RuntimeException | LinkageError | AssertionError failure) {
			if (opened != null) throw failure;
			wheelFailed(token, WheelLayoutFailure.at(Stage.WINDOW, failure));
			return;
		}
		if (inputFrame.isEmpty() || selector != opened || baselineToken != token) return;
		var frame = inputFrame.get();
		if (opened != null && !constrainSelector(frame, timeSource.nowMillis())) return;
		@Nullable var snapshot = opened == null ? null : prepareWheel(token, Stage.SNAPSHOT, opened::snapshot);
		if (opened != null && snapshot == null) return;
		@Nullable Function<SpatialController.ChoiceView, @Nullable Component> details;
		SpatialController.@Nullable Viewport viewport;
		try {
			details = snapshot == null ? null : new SelectorPreciseTargetLabels(snapshot, selectorTargetNames::resolve)::detail;
			viewport = snapshot == null ? selectorPaint.exitViewport(frame.guiWidth(), frame.guiHeight()) : snapshot.viewport();
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			wheelFailed(token, WheelLayoutFailure.at(Stage.FRAME, failure));
			return;
		}
		if (selector != opened || baselineToken != token) return;
		@Nullable InteractionToken previous = preparingWheel;
		preparingWheel = token;
		try {
			selectorPaint.drawFrame(graphics, snapshot == null ? null : snapshot.radial(),
				snapshot == null ? null : snapshot.inventoryView(), this::selectorChoiceLabel, details, selectorStyle,
				java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeSource.nowMillis()), viewport, entry);
		} catch (WheelLayoutFailure failure) {
			// Only a failure proven to precede the first paint/flush can reach this branch.
			wheelFailed(token, failure);
			return;
		} finally { preparingWheel = previous; }
		if (opened == null || snapshot == null || selector != opened || !ownsWheel(token) || !selectorPaint.paintedActiveFrame()) return;
		@NotNull @Unmodifiable Set<@NotNull String> paintedChoiceIds = selectorPaint.paintedChoiceIds();
		acknowledgeSelectorPaint(opened, snapshot, paintedChoiceIds, frame);
		if (!interruptedStages.isEmpty() && !paintedChoiceIds.isEmpty()) {
			wheelPrepared(Stage.FRAME);
			wheelPrepared(Stage.NODE);
		}
	}

	/**
	 * The selector's live label resolver: target-selection toggles gain their
	 * live ON/OFF state; every other choice keeps the held-content or default
	 * translation-key behavior unchanged.
	 */
	private Component selectorChoiceLabel(SpatialController.ChoiceView choice) {
		Component toggleLabel = selectorToggleLabels.label(choice);
		if (toggleLabel != null) return toggleLabel;
		return selectorContent == null
			? choice.label() == null ? Component.empty() : Component.translatable(choice.label())
			: selectorContent.label(choice.label());
	}
	/** Actual renderer handoff; a headless recording may acknowledge only paint it exercised. */
	void acknowledgeSelectorPaint(SpatialSelectorSession.@NotNull Snapshot snapshot,
		@NotNull @Unmodifiable Set<@NotNull String> paintedChoiceIds) {
		acknowledgeSelectorPaint(selector, snapshot, paintedChoiceIds, lastSelectorFrame);
	}
	private void acknowledgeSelectorPaint(@Nullable SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened,
		SpatialSelectorSession.@NotNull Snapshot snapshot, @NotNull @Unmodifiable Set<@NotNull String> paintedChoiceIds,
		NativeSelectorInput.@Nullable Frame inputFrame) {
		if (opened == null || selector != opened || baselineToken == null || !activeInteraction.isCurrent(baselineToken)) return;
		opened.markPresented(snapshot, paintedChoiceIds).ifPresent(frame ->
			machine.markSelectorPresented(baselineToken, frame.revision(), frame.contexts()));
		// Pair the native transform only with a viewport accepted by this session.
		if (opened.paintedViewport() == snapshot.viewport()) paintedSelectorFrame = inputFrame;
	}
	private void synchronizePreciseBranch() {
		if (preciseRefresh == null) return;
		if (selector != null && selector.isPreciseBranchActive() && baselineHeld) preciseRefresh.enter(localTick);
		else preciseRefresh.leave();
	}

	/** Prepare the shared HUD selection using the same clock that timed first receipt. */
	public @NotNull @Unmodifiable List<@NotNull HudGroup> prepareMarkerOverlay(@NotNull WorldRenderContext frame) {
		return MarkerOverlayState.INSTANCE.prepare(frame, markerStore, nameStore, presentation,
			this::refreshPresentationDisplay, timeSource);
	}

	public void prepareInventoryTracking(@Nullable WorldRenderContext frame) {
		prepareInventoryTracking(frame, null);
	}
	/** Production shares the ordinary pass's selection. Only standalone preparation needs to group records. */
	public void prepareInventoryTracking(@Nullable WorldRenderContext frame, @Nullable @Unmodifiable List<@NotNull HudGroup> groups) {
		@NotNull ClientMonitorCollector collector = monitor.collector();
		boolean measuring = collector.enabled();
		if (measuring) collector.begin(Lane.TRACKING, Phase.PREPARE);
		try { prepareInventoryTrackingUnmeasured(frame, groups); }
		finally { if (measuring) collector.end(Lane.TRACKING, Phase.PREPARE); }
	}
	private void retireTrackingFrame() {
		preparingTrackingRemovals = null;
		trackingPaint = List.of();
	}
	private void clearTrackingPaint() {
		retireTrackingFrame();
		InventoryTrackingDiagnostics.unavailable();
	}
	private void prepareInventoryTrackingUnmeasured(@Nullable WorldRenderContext frame, @Nullable @Unmodifiable List<@NotNull HudGroup> groups) {
		// Neither a failed lookup nor a reentrant draw can see the preceding frame.
		retireTrackingFrame();
		@Nullable ClientInventory session = inventory;
		if (frame == null || session == null || Game == null || Game.level == null) {
			InventoryTrackingDiagnostics.unavailable();
			return;
		}
		@NotNull Set<@NotNull MarkerId> removals = new HashSet<>();
		preparingTrackingRemovals = removals;
		@NotNull String stage = "setup";
		boolean markerFailed = false;
		try {
			@NotNull String dimension = Game.level.dimension().location().toString();
			@NotNull List<@NotNull MarkerLines> lines = new ArrayList<>();
			stage = "iterate";
			for (@NotNull HudGroup group : groups == null ? markerStore.hudGroups() : groups) {
				if (preparingTrackingRemovals != removals) return;
				@NotNull ClientMarker marker = group.primary();
				@NotNull MarkerId id = marker.id();
				if (!dimension.equals(marker.target().dimensionId()) || markerStore.marker(id).orElse(null) != marker) continue;
				@NotNull List<@NotNull HudSource<@NotNull Line>> sources = new ArrayList<>();
				boolean sourceFailed = false;
				for (@NotNull ClientMarker source : group.sources()) {
					@NotNull MarkerId sourceId = source.id();
					// Only the current primary can recover a failed projection, even when it supplies no rows.
					if (!sourceId.equals(id)) Preparation.POSITION.unavailable(sourceId.value());
					@NotNull String sourceStage = "lines";
					try {
						@NotNull @Unmodifiable List<@NotNull Line> entries = InventoryTrackingRenderer.lines(session.tracking(sourceId));
						if (entries.isEmpty()) {
							Preparation.SOURCE.unavailable(sourceId.value());
							continue;
						}
						sourceStage = "color";
						sources.add(new HudSource<>(sourceId, MarkerView.fallbackPingColor(source.pingTypeId()), entries));
					} catch (@NotNull RuntimeException | LinkageError | AssertionError failure) {
						markerFailed = true;
						sourceFailed = true;
						Preparation.SOURCE.failed(sourceId.value(), sourceStage, failure);
					}
				}
				if (sources.isEmpty()) {
					if (!sourceFailed) Preparation.POSITION.unavailable(id.value());
					continue;
				}
				@NotNull String markerStage = "presentation";
				try {
					MarkerOverlayState.@Nullable MarkerPresentation sample = MarkerOverlayState.INSTANCE
						.lookupPresentation(id, marker.target(), dimension).orElse(null);
					markerStage = "position";
					@NotNull WorldVector point = sample != null ? sample.position()
						: candidatePosition(marker, dimension, ClientPingRuntime::liveMarkerEntityPosition);
					@NotNull Vec3 position = new Vec3(point.x(), point.y(), point.z());
					markerStage = "projection";
					@Nullable var screen = nx.pingwheel.common.math.MathUtils.worldToScreen(position, frame.modelViewMatrix, frame.projectionMatrix);
					if (screen == null || screen.isBehindCamera()) continue;
					markerStage = "distance";
					double distance = frame.camera.getPosition().distanceTo(position);
					lines.add(new MarkerLines(id, marker.target(), screen.x, screen.y,
						MarkerView.distanceFactor(distance), sample != null && sample.hasItemIcon(), sources));
				} catch (@NotNull RuntimeException | LinkageError | AssertionError failure) {
					markerFailed = true;
					Preparation.POSITION.failed(id.value(), markerStage, failure);
				}
			}
			if (preparingTrackingRemovals != removals) return;
			stage = "publish";
			trackingPaint = withoutTracking(List.copyOf(lines), removals);
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			InventoryTrackingDiagnostics.framePrepareFailed(stage, failure);
			return;
		} finally {
			if (preparingTrackingRemovals == removals) preparingTrackingRemovals = null;
		}
		if (!trackingPaint.isEmpty()) {
			InventoryTrackingDiagnostics.markersPrepared(trackingPaint);
			InventoryTrackingDiagnostics.framePrepared();
		} else if (!markerFailed) {
			InventoryTrackingDiagnostics.unavailable();
		}
	}
	public @NotNull @Unmodifiable List<@NotNull MarkerLines> inventoryTracking() {
		return trackingPaint;
	}

	public void drawInventoryTracking(GuiGraphics graphics, MarkerHudFrame hud) {
		ClientMonitorCollector collector = monitor.collector();
		boolean measuring = collector.enabled();
		if (measuring) collector.begin(Lane.TRACKING, Phase.DRAW);
		try {
			if (hud.usesTracking(trackingPaint)) InventoryTrackingRenderer.draw(graphics, hud);
		} finally { if (measuring) collector.end(Lane.TRACKING, Phase.DRAW); }
	}
	public void onPresentationPreview(PresentationPreviewS2CPacket packet) {
		if (contentPreview != null && selectorContent != null && observeInteractionLifecycle()) contentPreview.accept(packet);
	}
	public void rePrimeSelectorInput() {
		lastSelectorFrame = null;
		if (selectorInput != null) selectorInput.rePrime();
		gestureSkipHold.rePrime();
	}
	/** Vanilla resets relative mouse travel on resize, but a stationary system cursor can still be reliable. */
	public void onMouseDisplayResized() {
		@Nullable NativeSelectorInput input = selectorInput;
		NativeSelectorInput.@Nullable Frame previous = lastSelectorFrame;
		if (input != null && systemCursorWheelOpen() && previous != null && ownsPointer(previous)
			&& interactionAccess.matchesMouseWindow(previous.window(), true)) {
			input.discardSystemCursorMotion();
		} else if (selectorInput == input) rePrimeSelectorInput();
	}
	/** Entry can precede a pending real position callback; validate ownership without replacing its baseline. */
	public void onMouseCursorEntered() { synchronizeNativeInput(); }
	public void onMouseCursorBoundary(long window, boolean entered) {
		if (window == 0 || !systemCursorWheelOpen() || !interactionAccess.matchesMouseWindow(window, false)) return;
		if (selectorInput != null) selectorInput.onCursorBoundary(window, entered);
	}
	public void onMouseWindowFocusLost(long window) {
		if (window != 0 && systemCursorWheelOpen() && interactionAccess.matchesMouseWindow(window, false)) abort();
	}
	public void onVanillaMouseCaptureChanged(boolean grabbing) { wheelMouseCapture.vanillaCaptureChanged(grabbing); rePrimeSelectorInput(); }
	private final WheelMouseCapture.InputTransition mouseInputTransition = new WheelMouseCapture.InputTransition() {
		public void before() { rePrimeSelectorInput(); }
		public void after(double x, double y) {
			@Nullable var input = selectorInput;
			if (input != null) wheelInputFrame().ifPresentOrElse(
				frame -> input.prime(x, y, frame), input::rePrime);
		}
	};
	public boolean isSelectorMouseTransition() { return selectorInput != null || wheelMouseCapture.isTransitioning(); }
	private void synchronizeNativeInput() {
		@Nullable var input = selectorInput;
		if (input == null) {
			if (gestureSkipHold.active()) interactionAccess.inputFrame().ifPresentOrElse(gestureSkipHold::synchronize, gestureSkipHold::rePrime);
			return;
		}
		NativeSelectorInput.@Nullable Frame frame = wheelInputFrame().orElse(null);
		if (selectorInput == input && frame != null) constrainSelector(frame, timeSource.nowMillis());
	}
	public void onMouseMove(long window, double x, double y) {
		if (!observeInteractionLifecycle()) return;
		if (selectorInput == null) {
			if (!baselineHeld || baselineToken == null || !activeInteraction.isCurrent(baselineToken)
				|| machine.phase() != PingInteractionPhase.PRESSED || ClientConfig.HANDLER.getConfig().isLongPressCompatibilityMode()) {
				gestureSkipHold.reset(); return;
			}
			interactionAccess.inputFrame().ifPresentOrElse(frame ->
				gestureSkipHold.onMove(window, x, y, frame, timeSource.nowMillis()), gestureSkipHold::rePrime);
			return;
		}
		if (machine.phase() != PingInteractionPhase.WHEEL_OPEN) return;
		var input = selectorInput;
		var current = wheelInputFrame();
		if (selectorInput != input) return;
		if (current.isEmpty()) input.rePrime();
		else {
			var frame = current.get();
			long now = timeSource.nowMillis();
			if (selectorSettings.systemCursorActive()) {
				input.onMove(window, x, y, frame, now);
				return;
			}
			boolean freeInventory = isFreeInventoryPathActive();
			if (!prepareInventoryGeometry(frame, now, freeInventory)) return;
			if (freeInventory && (selector == null || !selector.inventoryPathActive())) {
				input.rePrime();
			} else {
				if (!constrainPreparedSelector(frame, now)
					|| !navigateWheel(baselineToken, () -> input.onMove(window, x, y, frame, now))) return;
			}
		}
		synchronizePreciseBranch();
	}

	private boolean ownsEventWindow(NativeSelectorInput.@Nullable Frame frame, long window) {
		return frame != null ? ownsWindow(frame, window)
			: systemCursorWheelOpen() && interactionAccess.matchesMouseWindow(window, true);
	}

	/** An owned event observes virtual expiry without advancing a frame or extending the hold. */
	private boolean prepareWheelEvent(@NotNull InteractionToken token,
		@NotNull SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened,
		NativeSelectorInput.@Nullable Frame frame, long now) {
		if (compatibilityController.observeModeTransition() == LongPressCompatibilityController.ModeObservation.JUST_DISABLED) {
			rapidDangerController.reset();
			return false;
		}
		if (!ownsWheel(token) || selector != opened) return false;
		compatibilityController.expireVirtualHoldBeforeClick(now);
		if (!ownsWheel(token) || selector != opened || frame == null) return false;
		if (!selectorSettings.systemCursorActive()) return true;
		SpatialController.@Nullable Viewport painted = opened.paintedViewport();
		// A pan keeps the last displayed offset usable. A resize needs a paint in the new coordinate system.
		return painted != null && painted.width() == frame.guiWidth() && painted.height() == frame.guiHeight()
			&& frame.sameCursorProjection(paintedSelectorFrame) && opened.canStartSystemCursorEvent()
			&& applySystemCursor(frame, painted, now, opened.pageGeneration());
	}

	/** Cancel the installed wheel without sampling the pointer or resolving an expired virtual hold. */
	public boolean onWheelEscape(long window) {
		@Nullable NativeSelectorInput input = selectorInput;
		if (window == 0 || selector == null || input == null || !input.ownsInput() || !ownsWheel(baselineToken)
			|| !selectorSettings.escapeCancelsWheel() || !interactionAccess.matchesMouseWindow(window, false)
			|| !observeInteractionLifecycle() || selectorInput != input) return false;
		abandonWheel();
		return true;
	}

	/** Claims the physical down edge only for an installed wheel that owns this window. */
	public boolean onWheelClick(long window) {
		@Nullable InteractionToken token = baselineToken;
		@Nullable NativeSelectorInput input = selectorInput;
		@Nullable SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened = selector;
		if (token == null || input == null || !input.ownsInput() || opened == null || !ownsWheel(token)
			|| !selectorSettings.wheelControlMode().usesWheelClick() || !observeInteractionLifecycle()) return false;
		NativeSelectorInput.@Nullable Frame previous = lastSelectorFrame;
		// A nested edge or a failed window read must neither navigate nor leak to the game.
		if (preparingWheel == token) return previous != null && ownsWindow(previous, window);
		NativeSelectorInput.@Nullable Frame frame = wheelInputFrame().orElse(null);
		if (selectorInput != input) return previous != null && ownsWindow(previous, window);
		if (!ownsEventWindow(frame, window)) return false;
		long now = timeSource.nowMillis();
		if (!prepareWheelEvent(token, opened, frame, now)) return true;
		boolean freeInventory = isFreeInventoryPathActive();
		SpatialSelectorSession.@Nullable InventoryInput inventoryInput = opened.previewInventoryInput();
		boolean itemMenu = inventoryInput instanceof SpatialSelectorSession.FreeItemRelease;
		// Preserve the pressed region before any relayout. Row references and button
		// permissions are live; a row menu resolves its focus before its own refresh.
		if (!itemMenu && (!prepareSelection(frame, now, freeInventory)
			|| freeInventory && !opened.inventoryPathActive())) return true;
		SpatialController.@Nullable PrimaryPress press = navigateWheelResult(token, () -> opened.pressPrimary(now, inventoryInput));
		if (press == null) return true;
		switch (press) {
			case IGNORED -> {}
			case NAVIGATED -> synchronizePreciseBranch();
			case ABANDON -> abandonWheel();
			case CONFIRM -> {
				if (itemMenu && (!prepareSelection(frame, now, true) || !opened.isItemActive())) return true;
				// This release bypasses the Ping controllers. Neither may replay the old hold.
				compatibilityController.reset();
				rapidDangerController.reset();
				finishBaseline(token, now, inventoryInput);
			}
		}
		return true;
	}

	public boolean onMouseScroll(long window, double horizontal, double vertical) {
		if (!observeInteractionLifecycle()) return false;
		if (selectorInput == null || machine.phase() != PingInteractionPhase.WHEEL_OPEN) return false;
		@NotNull NativeSelectorInput input = selectorInput;
		NativeSelectorInput.@Nullable Frame previous = lastSelectorFrame;
		// A nested callback cannot sample or navigate while its owner is preparing this frame.
		if (preparingWheel != null && preparingWheel == baselineToken) return previous != null && ownsWindow(previous, window);
		NativeSelectorInput.@Nullable Frame current = wheelInputFrame().orElse(null);
		if (selectorInput != input) return previous != null && ownsWindow(previous, window);
		if (selectorSettings.systemCursorActive()) {
			if (!ownsEventWindow(current, window) || !input.ownsInput()) return false;
			long now = timeSource.nowMillis();
			@Nullable InteractionToken token = baselineToken;
			@Nullable SpatialSelectorSession<ClientInventory.@NotNull PreviewEntryReference> opened = selector;
			if (token == null || opened == null || !prepareWheelEvent(token, opened, current, now)
				|| current == null || !prepareSelection(current, now, isFreeInventoryPathActive())) return true;
			return input.onScroll(window, horizontal, vertical, current, now);
		}
		if (current == null) return false;
		long now = timeSource.nowMillis();
		boolean freeInventory = isFreeInventoryPathActive();
		if (!prepareInventoryGeometry(current, now, freeInventory)) {
			// This callback belonged to the old wheel. Do not leak an owned scroll to the hotbar.
			return ownsWindow(current, window);
		}
		if (freeInventory && (selector == null || !selector.inventoryPathActive())) {
			input.rePrime();
			return ownsWindow(current, window);
		}
		if (!constrainPreparedSelector(current, now)) return ownsWindow(current, window);
		return input.onScroll(window, horizontal, vertical, current, now);
	}

	private static boolean ownsWindow(NativeSelectorInput.@NotNull Frame frame, long window) {
		return window == frame.window() && ownsPointer(frame);
	}

	private static boolean ownsPointer(NativeSelectorInput.@NotNull Frame frame) {
		return frame.focused() && !frame.grabbed() && frame.nativeOwned();
	}

	private final class RuntimeInteractionPort implements LongPressCompatibilityController.InteractionPort {

		@Override
		public Optional<PingInteractionAction> pressAt(long rawPressTimestamp) {
			return baselinePress(rawPressTimestamp);
		}

		@Override
		public Optional<PingInteractionAction> pressAt(long rawPressTimestamp, FrozenPingPress press) {
			return baselinePress(rawPressTimestamp, press);
		}

		@Override
		public Optional<FrozenPingPress> captureWheelPress() {
			return ClientPingRuntime.this.captureWheelPress();
		}

		@Override
		public Optional<PingInteractionAction> release() {
			return releaseOutcome().action();
		}
		@Override public LongPressCompatibilityController.BaselineOutcome releaseOutcome() { return baselineRelease(); }

		@Override
		public Optional<PingInteractionAction> presentFrame(boolean keyDown) {
			return presentFrameOutcome(keyDown).action();
		}
		@Override public LongPressCompatibilityController.BaselineOutcome presentFrameOutcome(boolean keyDown) {
			return baselinePresentFrame(keyDown);
		}

		@Override
		public Optional<PingInteractionAction> presentFrame(boolean keyDown, long frameTimeMillis) {
			return presentFrameOutcome(keyDown, frameTimeMillis).action();
		}
		@Override public LongPressCompatibilityController.BaselineOutcome presentFrameOutcome(boolean keyDown, long time) {
			return baselinePresentFrame(keyDown, time);
		}

		@Override
		public void abort() {
			baselineAbort();
		}

		@Override
		public PingInteractionPhase phase() {
			return machine.phase();
		}

		@Override
		public boolean baselineHeld() {
			return ClientPingRuntime.this.baselineHeld;
		}
	}

	private final class RuntimeRapidDangerPort implements RapidDangerController.Port {
		@Override public Optional<PingInteractionAction> press(long rawPressTimestamp, Optional<FrozenPingPress> press) {
			return baselinePress(rawPressTimestamp, press.orElse(null));
		}
		@Override public Optional<FrozenPingPress> captureWheelPress() {
			return ClientPingRuntime.this.captureWheelPress();
		}
		@Override public LongPressCompatibilityController.BaselineOutcome releaseOutcome() {
			return baselineRelease();
		}
		@Override public LongPressCompatibilityController.BaselineOutcome presentFrameOutcome(
			boolean keyDown, long frameTimeMillis) {
			return baselinePresentFrame(keyDown, frameTimeMillis);
		}
		@Override public LongPressCompatibilityController.BaselineOutcome presentFrameOutcome(
			boolean keyDown, long frameTimeMillis, long observedTimeMillis) {
			return baselinePresentFrame(keyDown, frameTimeMillis, observedTimeMillis);
		}
		@Override public void abortInteraction() {
			baselineAbort();
		}
		@Override public Optional<PingInteractionAction> frozenDangerTap(long physicalDownTimeMillis,
			CapturedPingContext firstCapture, PingType dangerType) {
			long observed = timeSource.nowMillis();
			if (observed < physicalDownTimeMillis) observed = physicalDownTimeMillis;
			InteractionToken token = machine.pressFrozenTapAt(physicalDownTimeMillis, observed,
				firstCapture, dangerType);
			if (!activeInteraction.isCurrent(token)) return Optional.empty();
			validatingFrozenTapToken = token;
			try {
				Optional<PingInteractionAction> action = machine.updateAt(false, WheelSelection.NONE, observed);
				// Validation may have reentrantly aborted the runtime. The abort
				// invalidates this exact token through baselineAbort, so a valid
				// validator result can never dispatch after it.
				if (!activeInteraction.isCurrent(token)) action = Optional.empty();
				if (action.isPresent() && activeInteraction.isCurrent(token))
					dispatcher.dispatchOutcome(action.get());
				return action;
			} finally {
				if (validatingFrozenTapToken == token) validatingFrozenTapToken = null;
				activeInteraction.invalidate(token);
				syncMouse();
			}
		}
		@Override public PingInteractionPhase phase() {
			return machine.phase();
		}
		@Override public long nowMillis() {
			return timeSource.nowMillis();
		}
		@Override public @Nullable RapidDangerController.LookSample lookSample() {
			return RapidDangerController.LookSample.of(lookInputTracker.snapshot());
		}
		@Override public boolean compatibilityEnabled() {
			return isCompatibilityLive();
		}
		@Override public int dangerWindowMillis() {
			return ClientConfig.HANDLER.getConfig().getDoubleClickDangerWindowMs();
		}
		@Override public double dangerAngleDegrees() {
			return ClientConfig.HANDLER.getConfig().getDoubleClickDangerAngleDegrees();
		}
	}

	private final class MinecraftInteractionAccess implements InteractionAccess {
		public Lifecycle lifecycle() {
			Minecraft game = Game;
			return new Lifecycle(game == null ? null : game.level,
				game == null || game.level == null ? null : game.level.dimension().location().toString(),
				game == null ? null : game.screen, game != null && game.player != null,
				game != null && game.isWindowActive(), game != null && game.getOverlay() != null);
		}
		public Optional<CapturedRay> capturePressRay() { return ClientPingRuntime.this.capturePressRay(); }
		public void capture(InteractionToken token, CapturedRay ray, CaptureCompletion completion) { captureImmediately(token, ray, completion); }
		public PreciseCaptureRefresh.Scan capturePrecise(PreciseCaptureRefresh.Request request) { return capturePreciseNative(request); }
		public boolean capturePreciseDistant(PreciseCaptureRefresh.Request request,
			java.util.function.Consumer<PreciseCaptureRefresh.Outcome> completion) { return startPreciseDistant(request, completion); }
		public @Nullable CancellationContext cancellation(CapturedRay ray) { return buildCancellationContext(ray); }
		public void syncMouse(@NotNull PingInteractionPhase phase) { syncMouse(phase, false); }
		@Override public void syncMouse(@NotNull PingInteractionPhase phase, boolean systemCursor) {
			if (Game == null) return;
			wheelMouseCapture.sync(phase, Game, mouseInputTransition, systemCursor);
		}
		@Override public NativeSelectorInput.@Nullable CursorRead readSystemCursor() {
			return Game == null ? null : wheelMouseCapture.readSystemCursor(Game);
		}
		@Override public boolean matchesMouseWindow(long window, boolean requireOwnership) {
			return Game != null && Game.getWindow().getWindow() == window && (!requireOwnership || wheelMouseCapture.ownsInput(Game));
		}
		public void disposeMouse(boolean screenTransition) { wheelMouseCapture.close(Game, screenTransition, mouseInputTransition); rePrimeSelectorInput(); }
		@Override public void warnWheelClickConflict() {
			@Nullable LocalPlayer player = Game == null ? null : Game.player;
			if (player != null && InputUtils.wheelClickConflictsWithPing()) {
				player.displayClientMessage(Component.translatable("pingforit.wheel.key_conflict").withStyle(ChatFormatting.RED), false);
			}
		}
		public @NotNull Optional<NativeSelectorInput.@NotNull Frame> inputFrame() {
			if (Game == null) return Optional.empty();
			@NotNull var window = Game.getWindow();
			int width = window.getScreenWidth(), height = window.getScreenHeight();
			int guiWidth = window.getGuiScaledWidth(), guiHeight = window.getGuiScaledHeight();
			if (width <= 0 || height <= 0 || guiWidth <= 0 || guiHeight <= 0) return Optional.empty();
			boolean focused = Game.isWindowActive(), grabbed = Game.mouseHandler.isMouseGrabbed(), owned = wheelMouseCapture.ownsInput(Game);
			if (!systemCursorWheelOpen()) return Optional.of(new NativeSelectorInput.Frame(window.getWindow(), width, height,
				guiWidth, guiHeight, focused, grabbed, owned));
			return NativeSelectorInput.Frame.fromDisplay(window.getWindow(), width, height, guiWidth, guiHeight,
				window.getWidth(), window.getHeight(), window.getGuiScale(), focused, grabbed, owned);
		}
		public Optional<GestureSkipHold.Position> mousePosition() {
			return Game == null ? Optional.empty() : Optional.of(new GestureSkipHold.Position(Game.mouseHandler.xpos(), Game.mouseHandler.ypos()));
		}
		public SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style) {
			return measuredListGeometry(style, Game.getWindow().getGuiScaledWidth(), Game.getWindow().getGuiScaledHeight());
		}
		public SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style, NativeSelectorInput.Frame frame) {
			return measuredListGeometry(style, frame.guiWidth(), frame.guiHeight());
		}
		public SpatialSelectorSession.ListGeometry listGeometry(SpatialOverlayRenderer.Style style, NativeSelectorInput.Frame frame,
			nx.pingwheel.common.render.SpatialInventoryView view) {
			return SpatialSelectorSession.ListGeometry.fromMetrics(nx.pingwheel.common.render.SpatialInventoryLayout.measureForInput(
				view, frame.guiWidth(), frame.guiHeight(), Game.font.lineHeight, style.inventoryTextScale(),
				style.inventoryMaxWidthFraction(), style.inventoryMaxHeightFraction(), Game.font::width),
				measuredItemMenuClearance(style, frame.guiWidth(), frame.guiHeight()));
		}
		public SpatialInventoryView.RowDisplay inventoryDisplay(SpatialInventoryView.Row row) {
			if (row.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID) {
				var fluid = nx.pingwheel.common.presentation.inventory.client.ClientFluidDisplay.resolve(row.itemId(), row.label(), row.displayJson());
				return new SpatialInventoryView.RowDisplay(fluid.name(), fluid.fluid());
			}
			var display = nx.pingwheel.common.presentation.inventory.client.ClientItemDisplay.resolve(row.itemId(), row.label(), row.displayJson());
			return new SpatialInventoryView.RowDisplay(display.name(), display.stack());
		}
		private SpatialSelectorSession.ListGeometry measuredListGeometry(SpatialOverlayRenderer.Style style, int width, int height) {
			return SpatialSelectorSession.ListGeometry.fromMetrics(nx.pingwheel.common.render.SpatialInventoryLayout.measure(
				width, height, Game.font.lineHeight, style.inventoryTextScale(), style.inventoryMaxWidthFraction(),
				style.inventoryMaxHeightFraction()), measuredItemMenuClearance(style, width, height));
		}
		public double itemMenuClearance(SpatialOverlayRenderer.Style style, NativeSelectorInput.Frame frame) {
			return measuredItemMenuClearance(style, frame.guiWidth(), frame.guiHeight());
		}
		private double measuredItemMenuClearance(SpatialOverlayRenderer.Style style, int guiWidth, int guiHeight) {
			double backLabelWidth = Game.font.width(Component.translatable("pingforit.spatial.back"));
			return SpatialOverlayRenderer.itemMenuClearance(guiWidth, guiHeight, Game.font.lineHeight, backLabelWidth,
				style, selectorSettings.stroke());
		}
		public void resetInput() {
			InputUtils.resetPingInteraction();
		}
		public void interruptInput() { InputUtils.interruptPingInteraction(); }
		public void applyToggle(SelectorIntent.CaptureToggle toggle, long timeMillis) { InputUtils.applySelectorToggle(toggle, timeMillis); }
	}

	/**
	 * Captures the target for {@code token} on the game thread using the
	 * current camera. Never re-rays on release or wheel movement: the
	 * interaction freezes whatever this capture produced.
	 *
	 * <p>A miss still captures a pure location target immediately. Without
	 * Distant Horizons there is no other capture path, so the location
	 * snapshot is completed synchronously instead of leaving the interaction
	 * waiting forever. With Distant Horizons the distant trace stays
	 * asynchronous: a distant hit upgrades the miss to a distant block hit, a
	 * no-hit or failed trace falls back to the vanilla miss as a location,
	 * and a scheduling failure completes the vanilla miss synchronously, so
	 * none of those outcomes strand the interaction. If the level is gone or
	 * changed by the time the asynchronous result lands, the interaction is
	 * abandoned for its exact token (see {@link #completeDistantHit}) so the
	 * state machine resets to idle instead of waiting forever.
	 */
	/** Captures only the immutable press ray; no target ray cast is performed. */
	private Optional<CapturedRay> capturePressRay() {
		Minecraft game = Game;

		if (game == null || game.cameraEntity == null || game.level == null) {
			return Optional.empty();
		}

		var cameraEntity = game.cameraEntity;
		var rayOrigin = cameraEntity.getEyePosition(1.0f);
		var cameraDirection = cameraEntity.getViewVector(1.0f);

		try {
			return Optional.of(new CapturedRay(
				new WorldVector(rayOrigin.x, rayOrigin.y, rayOrigin.z),
				new WorldVector(cameraDirection.x, cameraDirection.y, cameraDirection.z)));
		} catch (IllegalArgumentException invalidRay) {
			return Optional.empty();
		}
	}

	/** Live scan neither completes the ordinary coordinator nor samples cancellation candidates. */
	private PreciseCaptureRefresh.Scan capturePreciseNative(PreciseCaptureRefresh.Request request) {
		var inputs = request.inputs();
		Minecraft game = Game;
		if (game == null || game.level != inputs.level() || game.cameraEntity == null
			|| !activeInteraction.isCurrent(inputs.token())) return PreciseCaptureRefresh.Scan.incomplete();
		ClientLevel level = game.level;
		var trace = Raycast.traceDirectionalCandidates(inputs.token(), inputs.ray(), inputs.nativeDistance(),
			inputs.pingDistance(), inputs.policy());
		if (trace.isEmpty()) return PreciseCaptureRefresh.Scan.incomplete();
		if (trace.orElseThrow().candidates().isEmpty()) return PreciseCaptureRefresh.Scan.incomplete();
		var selection = trace.orElseThrow().ordinarySelection();
		HitResult hit = selection.hitResult();
		TargetSnapshot reference;
		Vec3 origin = vector(inputs.ray().origin()), direction = vector(inputs.ray().direction());
		if (hit.getType() == HitResult.Type.BLOCK && ModContext.HasSable) {
			var external = captureSableSelection(level, selection, origin,
				Raycast.boundedEndpoint(origin, direction, inputs.nativeDistance()));
			var projected = external.isPresent() ? Optional.<Vec3>empty() : selection.blockFrame().isPresent()
				? selection.worldPoint() : SableIntegration.projectOutOfSubLevel(level, hit.getLocation());
			reference = external.orElseGet(() -> projected.map(point -> TargetSnapshotFactory.location(
				level.dimension().location().toString(), point.x, point.y, point.z))
				.orElseGet(() -> MinecraftTargetSnapshotFactory.fromCandidateSelection(level, selection)));
		} else reference = MinecraftTargetSnapshotFactory.fromCandidateSelection(level, selection);
		var resolver = DefaultTargetResolver.builtIn(TargetResolutionLogger.global(Diagnostics.client()));
		var resolved = resolver.resolve(reference.target(), reference.matchContext());
		var allocated = trace.orElseThrow().candidates().orElseThrow().finish(reference, resolved, resolver);
		var nativeSlots = new java.util.EnumMap<PreciseTargetType, PreciseCaptureRefresh.Outcome>(PreciseTargetType.class);
		for (var type : PreciseTargetType.values()) if (type != PreciseTargetType.LOCATION) {
			var slot = allocated.slot(type);
			nativeSlots.put(type, slot.candidateId().map(id -> PreciseCaptureRefresh.Outcome.available(allocated.candidate(id).orElseThrow()))
				.orElseGet(() -> slot.availability() == PreciseSlot.Availability.INCOMPLETE
					? PreciseCaptureRefresh.Outcome.incomplete() : PreciseCaptureRefresh.Outcome.missing()));
		}
		var location = allocated.slot(PreciseTargetType.LOCATION).candidateId()
			.map(id -> PreciseCaptureRefresh.Outcome.available(allocated.candidate(id).orElseThrow()))
			.orElseGet(PreciseCaptureRefresh.Outcome::incomplete);
		return new PreciseCaptureRefresh.Scan(nativeSlots, location, hit.getType() == HitResult.Type.MISS && ModContext.HasDistantHorizons);
	}
	private static Vec3 vector(WorldVector value) { return new Vec3(value.x(), value.y(), value.z()); }
	private static Optional<TargetSnapshot> captureSableSelection(ClientLevel level,
		nx.pingwheel.common.math.RaycastSelection selection, Vec3 start, Vec3 end) {
		BlockHitResult hit = (BlockHitResult) selection.hitResult();
		return selection.blockFrame().map(proof -> SableClientProvider.capture(level, hit, start, end, proof))
			.orElseGet(() -> SableClientProvider.capture(level, hit, start, end));
	}
	private boolean startPreciseDistant(PreciseCaptureRefresh.Request request,
		java.util.function.Consumer<PreciseCaptureRefresh.Outcome> completion) {
		Minecraft game = Game;
		var inputs = request.inputs();
		if (game == null || game.level != inputs.level() || !ModContext.HasDistantHorizons) return false;
		ClientLevel level = game.level;
		try {
			return DistantHorizonsIntegration.traceDistantAsync(level, game.hasSingleplayerServer(),
				vector(inputs.ray().origin()), vector(inputs.ray().direction()), game,
				distant -> {
					if (game.level != level || baselineToken != inputs.token() || !activeInteraction.isCurrent(inputs.token())) return;
					// A no-hit/failure uses this request's native miss, not the latest camera.
					Vec3 point = distant.map(HitResult::getLocation).orElseGet(() -> Raycast.boundedEndpoint(
						vector(inputs.ray().origin()), vector(inputs.ray().direction()), inputs.nativeDistance()));
					var snapshot = TargetSnapshotFactory.location(level.dimension().location().toString(), point.x, point.y, point.z);
					var resolved = DefaultTargetResolver.builtIn(TargetResolutionLogger.global(Diagnostics.client())).resolve(snapshot.target(), snapshot.matchContext());
					WorldVector worldPoint = new WorldVector(point.x, point.y, point.z);
					completion.accept(PreciseCaptureRefresh.Outcome.available(new Candidate(0, resolved, worldPoint,
						FrozenCandidateAcquisition.distance(inputs.ray().origin(), worldPoint), Optional.empty(), Optional.empty(),
						CaptureEquivalenceKey.nativeTarget(resolved.target()))));
				});
		} catch (LinkageError failure) {
			ModContext.HasDistantHorizons = false;
			DistantHorizonsIntegration.logUnguardedLinkFailure(failure);
			return false;
		}
	}

	private void captureImmediately(InteractionToken token, CapturedRay pressRay, CaptureCompletion completion) {
		Minecraft game = Game;

		if (game == null || game.cameraEntity == null || game.level == null) {
			activeInteraction.invalidate(token);
			return;
		}

		ClientLevel level = game.level;
		var cameraEntity = game.cameraEntity;
		var rayOrigin = new Vec3(
			pressRay.origin().x(),
			pressRay.origin().y(),
			pressRay.origin().z());
		var cameraDirection = new Vec3(
			pressRay.direction().x(),
			pressRay.direction().y(),
			pressRay.direction().z());

		var distance = selectorNativeDistance;
		// Ordinary capture uses only its frozen native segment; Precise supplements are live-only.
		var raycastSelection = Raycast.traceDirectionalDetailed(rayOrigin, cameraDirection, distance, selectorPolicy);
		Optional<FrozenCandidateAcquisition> acquisition = Optional.empty();
		@Nullable HitResult hitResult = raycastSelection.map(nx.pingwheel.common.math.RaycastSelection::hitResult).orElse(null);

		if (hitResult == null || hitResult.getType() == HitResult.Type.MISS) {
			@Nullable HitResult missHit = hitResult;

			if (missHit == null) {
				var missPoint = Raycast.boundedEndpoint(rayOrigin, cameraDirection, distance);
				missHit = BlockHitResult.miss(missPoint, Direction.UP, BlockPos.containing(missPoint));
			}

			if (ModContext.HasDistantHorizons) {
				// DH returns completion on the captured client thread. If the
				// captured world is unavailable or the trace cannot start, use
				// the native miss synchronously below.
				//
				// An extreme LinkageError thrown while linking the trace call
				// itself must never crash the tick: the integration is switched
				// off for the rest of the session and the vanilla miss is
				// completed synchronously. Exact-one completion is preserved
				// because the coordinator rejects a duplicate completion for
				// the same token.
				final HitResult fallbackMiss = missHit;
				boolean scheduled;

				try {
					scheduled = DistantHorizonsIntegration.traceDistantAsync(
						level, game.hasSingleplayerServer(), rayOrigin, cameraDirection, game,
						distantHit -> completeDistantHit(game, level, token, fallbackMiss, distantHit, acquisition, completion));
				} catch (LinkageError error) {
					ModContext.HasDistantHorizons = false;
					DistantHorizonsIntegration.logUnguardedLinkFailure(error);
					scheduled = false;
				}

				if (!scheduled) {
					completion.complete(MinecraftTargetSnapshotFactory.fromCandidateHitResult(level, missHit), acquisition);
				}
			} else {
				completion.complete(MinecraftTargetSnapshotFactory.fromCandidateHitResult(level, missHit), acquisition);
			}

			return;
		}

		boolean sableCaptureAttempted = ModContext.HasSable && hitResult.getType() == HitResult.Type.BLOCK;

		if (sableCaptureAttempted) {
			Optional<TargetSnapshot> sableCandidate = captureSableSelection(
				level, raycastSelection.orElseThrow(), rayOrigin,
				Raycast.boundedEndpoint(rayOrigin, cameraDirection, distance));

			if (sableCandidate.isPresent()) {
				completion.complete(sableCandidate.get(), acquisition);
				return;
			}

			var projected = raycastSelection.orElseThrow().blockFrame().isPresent()
				? raycastSelection.orElseThrow().worldPoint()
				: SableIntegration.projectOutOfSubLevel(game.level, hitResult.getLocation());

			// If the provider cannot positively resolve the local block, preserve
			// the pre-existing projected-location fallback.
			if (projected.isPresent()) {
				var projectedPos = projected.get();
				SableClientProvider.logCaptureFallback(
					"PROJECTED_LOCATION", "external-capture-failed", "projection",
					"hit_location", hitResult.getLocation(),
					"projected_position", projectedPos);
				completion.complete(TargetSnapshotFactory.location(
					game.level.dimension().location().toString(),
					projectedPos.x, projectedPos.y, projectedPos.z), acquisition);
				return;
			}
		}

		if (sableCaptureAttempted) {
			SableClientProvider.logCaptureFallback(
				"VANILLA_TARGET_FACTORY", "external-and-projected-capture-failed", "vanilla-target-factory",
				"hit_location", hitResult.getLocation(),
				"block_pos", hitResult instanceof BlockHitResult blockHit ? blockHit.getBlockPos() : null);
		}

		TargetSnapshot captured = raycastSelection
			.map(selection -> MinecraftTargetSnapshotFactory.fromCandidateSelection(game.level, selection))
			.orElseGet(() -> MinecraftTargetSnapshotFactory.fromCandidateHitResult(game.level, hitResult));
		if (captured.target() instanceof Target.LocationTarget && raycastSelection.isPresent()
			&& raycastSelection.orElseThrow().worldPoint().isEmpty()) {
			activeInteraction.invalidate(token);
			return;
		}
		completion.complete(captured, acquisition);
	}

	/**
	 * Applies an asynchronous Distant Horizons result on the captured client's
	 * main thread: a distant hit upgrades the miss, otherwise the original
	 * vanilla miss is completed as a pure location target.
	 *
	 * <p>The {@link Minecraft} client and the {@link ClientLevel} captured at
	 * press time are the only live references it carries. A stale (superseded)
	 * token is ignored. When the level is gone or no longer
	 * the level captured at press time, the interaction is abandoned for
	 * exactly that token (the captured level is never snapshotted against) and
	 * only a constant privacy-safe debug reason is logged: the cleared current
	 * ownership drives the state machine's superseded path back to idle on its
	 * next update, so a level change can never strand the interaction.
	 */
	private void completeDistantHit(
		Minecraft game,
		ClientLevel levelAtPress,
		InteractionToken token,
		HitResult vanillaMiss,
		Optional<BlockHitResult> distantHit,
		Optional<FrozenCandidateAcquisition> acquisition,
		CaptureCompletion completion
	) {
		if (!activeInteraction.isCurrent(token)) {
			return;
		}

		if (game.level != levelAtPress) {
			activeInteraction.invalidate(token);
			logger.debug(DISTANT_HIT_ABANDONED_LEVEL_CHANGE);
			return;
		}

		HitResult appliedHit = distantHit.map(hit -> (HitResult) hit).orElse(vanillaMiss);

		completion.complete(MinecraftTargetSnapshotFactory.fromCandidateHitResult(levelAtPress, appliedHit), acquisition);
	}

	/**
	 * Completes a capture with its immutable press-time ray. A stale callback
	 * or duplicate completion cannot replace another capture or its cancellation lock.
	 */
	private void completeCapture(InteractionToken token, TargetSnapshot snapshot, CapturedRay pressRay,
		Optional<FrozenCandidateAcquisition> candidates) {
		if (baselineToken != token || !activeInteraction.isCurrent(token)) return;
		if (!observeInteractionLifecycle() || baselineToken != token || !activeInteraction.isCurrent(token)) return;
		captureCoordinator.complete(token, snapshot, pressRay, candidates).ifPresent(this::startHeldPreview);
	}

	/**
	 * Samples the stored local player's markers in the current dimension for
	 * the same physical edge as the supplied ray.
	 *
	 * <p>A candidate's position is the live entity position when the marker's
	 * entity target is still resolvable in the same dimension. If it is absent,
	 * the last matching rendered overlay position is used; the authoritative
	 * marker anchor is the fallback for an absent or never-rendered view.
	 */
	private @Nullable CancellationContext buildCancellationContext(CapturedRay ray) {
		@Nullable Minecraft game = Game;
		if (game == null) return null;
		@Nullable LocalPlayer player = game.player;
		@Nullable ClientLevel level = game.level;
		if (player == null || level == null) return null;

		UUID ownerId = player.getUUID();
		String dimensionId = level.dimension().location().toString();
		@Unmodifiable List<ClientMarker> markers = markerStore.markersOwnedInDimension(dimensionId, ownerId);

		if (markers.isEmpty()) {
			return new CancellationContext(ownerId, dimensionId, ray.origin(), ray.direction(), List.of());
		}

		// One capture-local pass resolves each distinct UUID target to its first
		// raw rendering-entity match. Only available live points are kept; a
		// missing key falls back per marker and never re-enters GameContext.
		@Unmodifiable Map<UUID, WorldVector> liveUuidSamples =
			LiveMarkerEntitySamples.sampleUuids(level, markers);
		// UUID locators reuse that capture-local map. Runtime-id experience orbs
		// retain their per-candidate direct integer lookup and sampling.
		Function<EntityLocator, Optional<WorldVector>> livePositions = locator ->
			locator instanceof EntityLocator.UUID uuid
				? Optional.ofNullable(liveUuidSamples.get(uuid.value()))
				: liveMarkerEntityPosition(locator);
		@Unmodifiable List<CancelMarkerCandidate> candidates = markers.stream()
			.map(marker -> new CancelMarkerCandidate(
				marker.id(),
				ownerId,
				dimensionId,
				candidatePosition(marker, dimensionId, livePositions)))
			.toList();

		return new CancellationContext(
			ownerId,
			dimensionId,
			ray.origin(),
			ray.direction(),
			candidates);
	}

	private WorldVector candidatePosition(ClientMarker marker, String currentDimension,
		Function<EntityLocator, Optional<WorldVector>> liveEntityPosition) {
		Target target = marker.target();
		var anchor = marker.anchor();
		WorldVector anchorPosition = new WorldVector(anchor.x(), anchor.y(), anchor.z());

		if (target instanceof Target.EntityTarget entityTarget) {
			Optional<WorldVector> live = liveEntityPosition.apply(entityTarget.locator());
			if (live.isPresent()) return live.get();
		} else if (target instanceof Target.ExternalBlockTarget external
			&& Game != null && Game.level != null
			&& currentDimension.equals(Game.level.dimension().location().toString())) {
			Optional<Vec3> livePosition = SableClientProvider.resolvePosition(Game.level, external, 1.0F);

			if (livePosition.isPresent()) {
				Vec3 position = livePosition.get();
				return new WorldVector(position.x, position.y, position.z);
			}

			// A provider miss is temporary presentation unavailability, not a
			// local invalidation. Use the authoritative server fallback directly
			// rather than retaining a stale sub-level render position.
			return anchorPosition;
		}

		return MarkerCandidatePosition.resolve(
			anchorPosition,
			MarkerOverlayState.INSTANCE.lookupPresentationPosition(
				marker.id(), target, currentDimension));
	}

	private static Optional<WorldVector> liveMarkerEntityPosition(EntityLocator locator) {
		// GameContext searches only the current level and preserves the distinct
		// UUID and experience-orb runtime-id lookup rules.
		return LiveMarkerEntitySamples.sample(GameContext.getEntity(locator));
	}

	private void expireFallbackMarkers() {
		@Unmodifiable List<ClientMarker> expired = markerStore.expireFallback(localTick);

		if (expired.isEmpty()) {
			return;
		}

		// A fallback transition may only make a marker stale. Names remain until
		// the independent display deadline causes the client record to be
		// removed, so cleanup follows final record removal rather than sync loss.
		forgetRemovedMarkers(expired);

		logger.debug(() -> "The client ended the local lifetime of expired markers: count=" + expired.size()
			+ " ids=" + expired.stream().map(marker -> Long.toString(marker.id().value())).toList()
			+ " tick=" + localTick);
	}

	/** Sole production S2C path for versioned marker and presentation messages. */
	public void onPresentationPacket(@Nullable PresentationS2CPacket packet) {
		if (packet == null || packet.isCorrupt()) return;
		if (!presentationReceiptFeedback.ready()) contentChat.clear();
		switch (packet.kind()) {
			case OFFER -> {
				if (presentation.offer(packet)) syncInventorySchemas();
			}
			case RESET -> {
				long previousEpoch = presentation.epoch();
				if (presentation.reset(packet)) {
					markerStore.beginOutlineWinnerView();
					// Only a true epoch change clears pending receipt chat. A
					// same-epoch reset re-fences the packet view but not the
					// marker's frozen content or an in-flight receipt.
					if (packet.epoch() != previousEpoch) contentChat.clear();
					if (inventory != null) inventory.presentationReset(packet.epoch(), packet.view());
					syncPresentationNames();
				}
			}
			case CREATED -> {
				if (!presentation.current(packet) || packet.markerId() == null
					|| !packet.markerId().equals(packet.snapshot().id())
					|| !markerStore.acceptsCreation(packet.snapshot())) return;
				// The optional inventory sidecar must be installable before any
				// presentation/name/main-marker or receipt effect. This admission is
				// pure and credits metadata removed by the accepted create's stale
				// sibling cleanup. Ordinary markers admit without a new restriction.
				if (inventory != null && !inventory.admitsCreation(packet.snapshot(), packet.markerGrant(),
					packet.content() == null ? null : packet.content().inventorySnapshot(),
					id -> packet.snapshot() != null && markerStore.isSupersededByCreation(id, packet.snapshot()))) return;
				// presentation.initial validates the complete CREATED frame,
				// frozen grant and receipt (including an inventory snapshot's
				// accepted schema/kind/domain) before mutating any client store.
				// Inventory marker and seed installation therefore follows that
				// acceptance instead of requiring a marker that does not exist yet.
				if (!presentation.initial(packet)) return;
				updatePresentationName(packet.markerId());
				applyPresentationCreated(packet);
			}
			case SECTION -> {
				// A store tombstone is also "known". Do not decode a section for
				// a marker absent from the marker runtime.
				if (!presentation.current(packet) || packet.markerId() == null
					|| markerStore.marker(packet.markerId()).isEmpty()) return;
				if (presentation.section(packet)) {
					updatePresentationName(packet.markerId());
					attemptContentReceipt(packet.markerId());
				}
			}
			case REMOVED -> {
				if (!presentation.current(packet)) return;
				presentation.removed(packet.markerId(), packet.revision(),
					packet.removalReason() == MarkerRemovalReason.EXPIRED);
				applyRemoved(packet.markerId(), packet.removalReason());
			}
			case WINNER -> {
				if (presentation.current(packet)) applyWinnerChanged(packet.targetKey(), packet.winnerId());
			}
			case REJECT -> {
				if (presentation.current(packet))
					handleRejected(packet.requestId(), packet.requestKind(), packet.rejectReason());
			}
		}
	}

	/** Read-only UI entry point; negotiation and raw values remain runtime-private. */
	public ClientPresentation presentation() {
		return presentation;
	}
	private @Nullable ClientInventory inventory;
	public void inventory(@Nullable ClientInventory inventory) {
		if (this.inventory != null && this.inventory != inventory) {
			clearTrackingPaint();
			this.inventory.monitor(null);
			this.inventory.trackingFailureSink(ignored -> {});
		}
		this.inventory = inventory;
		if (inventory != null) {
			inventory.monitor(monitor.collector());
			inventory.trackingFailureSink(errorSink::showTrackingFailure);
		}
		syncInventorySchemas();
		if (inventory != null && presentation.ready()) {
			inventory.presentationReset(presentation.epoch(), presentation.sessionView());
		}
	}
	public nx.pingwheel.common.presentation.inventory.client.ClientInventory.DispatchOutcome dispatchInventory(
		nx.pingwheel.common.presentation.inventory.client.ClientInventory.PreviewEntryReference reference, String itemPingType) {
		if (selectorContent != null) selectorContent.releaseInventory();
		@Nullable ClientInventory owner = inventory;
		return owner == null ? nx.pingwheel.common.presentation.inventory.client.ClientInventory.DispatchOutcome.NOT_READY
			: owner.select(reference, itemPingType, (packet, terminalAccepted) -> dispatcher.dispatchInventory(packet, terminalAccepted));
	}
	private void syncInventorySchemas() {
		if (inventory == null || !presentation.catalogOffered()) return;
		Set<nx.pingwheel.common.presentation.inventory.InventoryResourceKind> accepted = java.util.EnumSet.noneOf(nx.pingwheel.common.presentation.inventory.InventoryResourceKind.class);
		for (var kind : nx.pingwheel.common.presentation.inventory.InventoryResourceKind.values())
			if (presentation.acceptedCatalog().entries().stream().anyMatch(entry -> entry.adapterId().equals(
				nx.pingwheel.common.presentation.inventory.InventoryPresentation.ADAPTER_ID) && entry.field().id().equals(kind.fieldId()))) accepted.add(kind);
		inventory.acceptedSchemas(accepted);
	}
	public void onInventoryPacket(nx.pingwheel.common.network.@Nullable InventoryS2CPacket packet) {
		if (inventory == null) return;
		ClientMonitorCollector collector = monitor.collector();
		@Nullable Lane lane = collector.enabled() ? ClientInventory.monitorLane(packet) : null;
		if (lane != null) collector.begin(lane, Phase.APPLY);
		try { onInventoryPacketUnmeasured(packet); }
		finally { if (lane != null) collector.end(lane, Phase.APPLY); }
	}
	private void onInventoryPacketUnmeasured(nx.pingwheel.common.network.@Nullable InventoryS2CPacket packet) {
		if (inventory == null) return;
		inventory.accept(packet);
		// The packet can have been rejected: only the post-accept stores supply data.
		if (packet != null && packet.markerId() != null) attemptContentReceipt(packet.markerId());
		else reconcileContentReceipts();
	}

	/** Caller supplies already-observed typed values; this method never samples the world. */
	public void dispatchPropertyPing(PingInteractionAction.CreatePing frozenAction,
		List<PresentationPropertyIntent> properties) {
		dispatcher.dispatch(frozenAction, properties);
	}

	/** Begin the world-frame refresh with neither pass exposing its previous projection. */
	public void refreshPresentationDisplay() {
		retireTrackingFrame();
		syncPresentationNames();
	}

	private void applyPresentationCreated(PresentationS2CPacket packet) {
		MarkerSnapshot snapshot = packet.snapshot();
		String ownerName = packet.ownerName();
		if (snapshot == null || ownerName == null || markerStore.isAuthoritativelyRemoved(snapshot.id())) return;
		boolean newlySeen = isNewMarkerReceipt(markerStore, snapshot.id());
		@NotNull @Unmodifiable List<@NotNull ClientMarker> superseded = markerStore.onCreated(snapshot, localTick, timeSource);
		forgetRemovedMarkers(superseded);
		boolean inventoryKnown = inventory != null && inventory.trackingKind(snapshot.id()).isPresent();
		if (inventory != null) inventory.markerCreated(snapshot, packet.markerGrant());
		if (newlySeen) {
			nx.pingwheel.common.presentation.inventory.@Nullable InventoryCreationSnapshot creation = packet.content().inventorySnapshot();
			boolean seeded = inventory != null && creation != null && inventory.creationSnapshot(snapshot.id(), creation);
			// The frame was fully validated before presentation acceptance. Keep
			// the adjacent inventory marker all-or-nothing if its seed cannot be
			// retained for a local capacity/policy reason.
			if (creation != null && !seeded && !inventoryKnown && inventory != null) inventory.markerRemoved(snapshot.id());
			presentationReceiptFeedback.play(snapshot);
			if (packet.content().kind() == PresentationReceiptContent.Kind.WHOLE)
				presentationReceiptFeedback.chat(ownerName, snapshot, presentationTargetName(snapshot.id()));
			else if (packet.content().kind() == PresentationReceiptContent.Kind.INVENTORY && inventory != null && inventory.schemaUnavailable())
				contentChat.cancel(snapshot.id());
			else if (packet.content().kind() == PresentationReceiptContent.Kind.INVENTORY && inventory != null) {
				if (seeded && contentChat.begin(packet, true)) attemptContentReceipt(snapshot.id());
			} else if (contentChat.begin(packet, true)) attemptContentReceipt(snapshot.id());
		}
		else if (packet.content().kind() == PresentationReceiptContent.Kind.SUPPRESSED) {
			contentChat.cancel(snapshot.id());
			if (inventory != null) inventory.revokeCreationSnapshot(snapshot.id());
		}
		else attemptContentReceipt(snapshot.id());
	}

	private PendingContentChatController.Current currentContentReceipt(MarkerId id) {
		@Nullable ClientMarker marker = markerStore.marker(id).orElse(null);
		Map<String, Set<String>> fields = new LinkedHashMap<>();
		if (marker != null) fields.putAll(presentation.markerAllowedFields(id));
		var authorization = inventory == null || marker == null ? Optional.<Boolean>empty()
			: inventory.receiptAuthorization(id, presentation.epoch(), presentation.sessionView(), marker.targetTypeId());
		return new PendingContentChatController.Current(presentation.epoch(),
			presentation.sessionView(), presentation.ready()
				&& presentationReceiptFeedback.ready(), marker != null && marker.isSynchronized()
				&& !markerStore.isAuthoritativelyRemoved(id),
			marker == null ? null : PendingContentChatController.MarkerIdentity.of(marker), fields,
			authorization.map(allowed -> allowed ? PendingContentChatController.Authorization.ALLOWED
				: PendingContentChatController.Authorization.DENIED).orElse(PendingContentChatController.Authorization.UNKNOWN),
			presentation.view(id),
			inventory == null ? null : inventory.tracking(id),
			inventory == null ? null : inventory.creationSnapshot(id));
	}

	private void attemptContentReceipt(MarkerId id) {
		if (!presentationReceiptFeedback.ready() || !presentation.ready()) {
			contentChat.clear();
			return;
		}
		contentChat.attempt(id);
	}

	/** Tick/accepted policy housekeeping uses actual synchronized membership, never HUD visibility. */
	private void reconcileContentReceipts() {
		if (!presentationReceiptFeedback.ready() || !presentation.ready()) {
			contentChat.clear();
			return;
		}
		var live = markerStore.allMarkers().stream().filter(marker -> marker.isSynchronized()
			&& !markerStore.isAuthoritativelyRemoved(marker.id())).map(ClientMarker::id)
			.collect(java.util.stream.Collectors.toSet());
		contentChat.retainLive(live);
		for (MarkerId id : live) contentChat.attempt(id);
	}

	/**
	 * The production content-template construction shared with the headless
	 * runtime receipt verification: the selected-locale presence predicate
	 * chooses each override, while values always come from the merged
	 * language. The returned source implements all three template methods.
	 */
	static ContentChatComposer.TemplateSource contentChatTemplates(Predicate<String> hasSelectedLocaleKey) {
		Objects.requireNonNull(hasSelectedLocaleKey, "hasSelectedLocaleKey");
		return ContentChatComposer.localized(hasSelectedLocaleKey, key -> Language.getInstance().getOrDefault(key));
	}

	private ContentChatComposer.TemplateSource contentChatTemplates() {
		return contentChatTemplates(key -> {
			Minecraft game = Game;
			return game != null && selectedLocaleTranslationKeys.contains(game.getLanguageManager().getSelected(),
				Language.getInstance(), game.getResourceManager(), key);
		});
	}

	private Component presentationTargetName(MarkerId id) {
		var value = presentation.view(id).field(ClientPresentation.BASIC, ClientPresentation.NAME);
		if (!(value instanceof PresentationValue.Text text) || Game == null || Game.level == null) {
			return TargetNameComposer.unknown();
		}
		try {
			return ClientTargetNameDecoder.decode(id, new TargetNameJson(text.value()), Game.level.registryAccess());
		} catch (IllegalArgumentException invalid) {
			return TargetNameComposer.unknown();
		}
	}

	private void updatePresentationName(MarkerId id) {
		var value = presentation.view(id).field(ClientPresentation.BASIC, ClientPresentation.NAME);
		if (value instanceof PresentationValue.Text text) {
			try {
				nameStore.onCreated(id, new TargetNameJson(text.value()));
				return;
			} catch (IllegalArgumentException invalid) {
				// A malformed name is never displayed or kept after a policy change.
			}
		}
		nameStore.onRemoved(id);
	}

	private void syncPresentationNames() {
		for (ClientMarker marker : markerStore.allMarkers()) updatePresentationName(marker.id());
	}

	/**
	 * Plays the existing directional ping sound at the marker anchor with the
	 * configured volume, but only for a marker in the current dimension.
	 */
	private void playCreatedSoundOnce(MarkerSnapshot snapshot) {
		Minecraft game = Game;

		if (game == null || game.level == null || game.player == null) {
			return;
		}

		if (!snapshot.target().dimensionId().equals(game.level.dimension().location().toString())) {
			return;
		}

		MarkerAnchor anchor = snapshot.anchor();

		game.getSoundManager().play(new DirectionalSoundInstance(
			PING_SOUND_EVENT,
			SoundSource.MASTER,
			ClientConfig.HANDLER.getConfig().getPingVolume() / 100f,
			1f,
			new Vec3(anchor.x(), anchor.y(), anchor.z())));
	}

	/**
	 * Displays the accepted marker chat line only for its first local receipt.
	 * The target dimension is intentionally not consulted here: sound playback
	 * keeps its existing current-dimension eligibility, while chat is relevant
	 * to every recipient regardless of where the target is located.
	 */
	private void sendCreatedChat(String ownerName, MarkerSnapshot snapshot, Component resolvedTargetName) {
		Minecraft game = Game;

		if (game == null || game.player == null) {
			return;
		}

		try {
			String pingTypeId = snapshot.pingTypeId();

			if (pingTypeId == null) {
				return;
			}

			var pingType = PingTypeCatalog.builtIn().findById(pingTypeId);

			if (pingType.isEmpty()) {
				return;
			}

			@Nullable String template;

			try {
				Language language = Language.getInstance();
				String templateKey = PingChatBuilder.selectTemplateKey(
					pingType.get(),
					key -> selectedLocaleTranslationKeys.contains(
						game.getLanguageManager().getSelected(),
						language,
						game.getResourceManager(),
						key));
				template = language.getOrDefault(templateKey);
			} catch (RuntimeException unavailable) {
				reportChatTemplateLookupFailure(pingTypeId, unavailable);
				template = null;
			}

			Component message = PingChatBuilder.build(
				template, ownerName, pingType.get(), resolvedTargetName);
			game.player.displayClientMessage(message, false);
		} catch (RuntimeException exception) {
			reportMarkerDisplayFailure(snapshot.id(), exception);
		}
	}

	static void reportChatTemplateLookupFailure(String pingTypeId, Throwable failure) {
		Diagnostics.client().atNormal().rateLimited(CHAT_TEMPLATE_LOOKUP_FAILURE).report(Level.WARN,
			"chat/template-lookup", "legacy-template",
			"Selecting the localized chat template failed, so this receipt will use the legacy chat template.",
			() -> "pingType=" + pingTypeId, failure);
	}

	static void reportMarkerDisplayFailure(MarkerId markerId, Throwable failure) {
		Diagnostics.client().atNormal().rateLimited(MARKER_DISPLAY_FAILURE).report(Level.WARN,
			"chat/marker-display", "receipt-not-displayed",
			"The marker receipt could not be displayed in chat, so the receipt line was skipped.",
			() -> "markerId=" + markerId.value(), failure);
	}

	/**
	 * Applies an authoritative marker removal on the main thread. Hard removals
	 * and final display-lifetime removals clean their target names; an EXPIRED
	 * marker that becomes stale retains its name with the retained record.
	 */
	public void applyRemoved(@NotNull MarkerId markerId, @NotNull MarkerRemovalReason reason) {
		Objects.requireNonNull(markerId, "markerId");
		Objects.requireNonNull(reason, "reason");
		@Nullable PingInteractionAction.CancelMarker unping = pendingUnpings.remove(markerId);
		contentChat.cancel(markerId);
		if (inventory != null) inventory.markerRemoved(markerId);

		boolean knownBeforeRemoval = markerStore.marker(markerId).isPresent();
		@NotNull @Unmodifiable List<@NotNull ClientMarker> removed = markerStore.onRemoved(markerId, reason, localTick);

		if (!knownBeforeRemoval) {
			forgetMarkerDisplay(markerId);
		} else {
			// A custom-duration stale visual keeps its name and properties, never its expired tracking channel.
			if (reason == MarkerRemovalReason.EXPIRED && markerStore.marker(markerId).isPresent()) {
				InventoryTrackingDiagnostics.markerUnavailable(markerId.value());
				forgetTracking(Set.of(markerId));
			}
			// The store returns no removed records for an unknown id, so the
			// unknown-id and removed-record paths are mutually exclusive: one
			// logical removal event publishes at most one HUD snapshot.
			forgetRemovedMarkers(removed);
		}
		if (reason == MarkerRemovalReason.EXPIRED && unping != null) {
			dismissExpiredUnping(unping);
		}

		logger.debug("The client applied the marker removal: markerId={} reason={}", markerId.value(), reason);
	}

	private void forgetMarkerDisplay(@NotNull MarkerId id) {
		notifyMarkerForgotten(id);
		MarkerOverlayState.INSTANCE.forgetMarker(id);
		forgetTracking(Set.of(id));
	}

	/** Routes one removed record through the single path, otherwise publishes one batch snapshot. */
	private void forgetRemovedMarkers(@Unmodifiable List<ClientMarker> markers) {
		if (markers.isEmpty()) return;

		if (markers.size() == 1) {
			forgetMarkerDisplay(markers.get(0).id());
			return;
		}

		forgetMarkerDisplays(markers.stream().map(ClientMarker::id).toList());
	}

	/** Applies the per-id notification cleanup, then removes every id from the overlay snapshot once. */
	private void forgetMarkerDisplays(@NotNull @Unmodifiable List<@NotNull MarkerId> ids) {
		Objects.requireNonNull(ids, "ids");
		if (ids.isEmpty()) return;

		for (MarkerId id : ids) {
			notifyMarkerForgotten(id);
		}

		MarkerOverlayState.INSTANCE.forgetMarkers(ids);
		forgetTracking(Set.copyOf(ids));
	}

	private void forgetTracking(@NotNull @Unmodifiable Set<@NotNull MarkerId> removed) {
		if (preparingTrackingRemovals != null) preparingTrackingRemovals.addAll(removed);
		trackingPaint = withoutTracking(trackingPaint, removed);
	}

	/** A retired primary invalidates the point itself. Other removals only withdraw that source's rows. */
	private static @NotNull @Unmodifiable List<@NotNull MarkerLines> withoutTracking(
		@NotNull @Unmodifiable List<@NotNull MarkerLines> paint, @NotNull Set<@NotNull MarkerId> removed) {
		if (paint.isEmpty() || removed.isEmpty()) return paint;
		@NotNull List<@NotNull MarkerLines> retained = new ArrayList<>(paint.size());
		boolean changed = false;
		for (@NotNull MarkerLines marker : paint) {
			if (removed.contains(marker.id())) {
				changed = true;
				continue;
			}
			if (marker.sources().stream().noneMatch(source -> removed.contains(source.sourceId()))) {
				retained.add(marker);
				continue;
			}
			changed = true;
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> sources = marker.sources().stream()
				.filter(source -> !removed.contains(source.sourceId())).toList();
			if (!sources.isEmpty()) retained.add(new MarkerLines(marker.id(), marker.target(), marker.x(), marker.y(),
				marker.distanceFactor(), marker.hasItemIcon(), sources));
		}
		return changed ? List.copyOf(retained) : paint;
	}

	private void notifyMarkerForgotten(MarkerId id) {
		pendingUnpings.remove(id);
		contentChat.cancel(id);
		nameStore.onRemoved(id);
		presentation.evict(id);
		InventoryTrackingDiagnostics.markerUnavailable(id.value());
		if (inventory != null) inventory.markerRemoved(id);
	}

	/**
	 * Applies an authoritative same-target winner change on the main thread.
	 */
	public void applyWinnerChanged(TargetKey targetKey, Optional<MarkerId> winnerId) {
		Objects.requireNonNull(targetKey, "targetKey");
		Objects.requireNonNull(winnerId, "winnerId");

		@Unmodifiable List<ClientMarker> superseded = markerStore.onWinnerChanged(targetKey, winnerId);
		forgetRemovedMarkers(superseded);

		logger.debug(() -> "The client applied the marker winner change: kind=" + targetKindOf(targetKey)
			+ " winner=" + winnerId.map(id -> Long.toString(id.value())).orElse("none"));
	}

	/**
	 * Handles an authoritative request rejection.
	 *
	 * <p>A {@code TARGET_GONE} create rejection surfaces the exact local
	 * target-gone error only when its request id is the latest dispatched
	 * create request; a rejection for an older (superseded) request is stale
	 * and only debug logged. A remove rejection clears its pending Unping intent
	 * unless the reason is {@code NOT_FOUND}: that alone is not expiry evidence,
	 * so the intent can still be resolved by a later authoritative removal or
	 * local eviction. Other rejection reasons do not show create feedback.
	 */
	public void handleRejected(long requestId, MarkerRequestKind requestKind, MarkerRejectReason reason) {
		Objects.requireNonNull(requestKind, "requestKind");
		Objects.requireNonNull(reason, "reason");
		if (requestKind == MarkerRequestKind.REMOVE && requestId >= 0) {
			// NOT_FOUND alone does not establish expiry. Keep an already-dispatched
			// intent for this id until authoritative removal/record eviction, so
			// either ordering of NOT_FOUND and EXPIRED has the same outcome.
			if (reason != MarkerRejectReason.NOT_FOUND) pendingUnpings.remove(new MarkerId(requestId));
		}

		if (reason == MarkerRejectReason.TARGET_GONE) {
			if (createRequestTracker.isLatest(requestId)) {
				errorSink.showLocalError(
					PingInteractionAction.TargetGone.TARGET_GONE_MESSAGE_KEY,
					PingInteractionAction.TargetGone.TARGET_GONE_COLOR);
				logger.debug("The marker request was rejected because the target is gone and local feedback was shown: requestId={} requestKind={}",
					requestId, requestKind);
			} else {
				logger.debug("A marker request rejection for a gone target was logged as stale without showing local feedback: requestId={} requestKind={}",
					requestId, requestKind);
			}

			return;
		}

		logger.debug("The marker request was rejected: requestId={} requestKind={} reason={}",
			requestId, requestKind, reason);
	}

	/**
	 * The authoritative client marker store.
	 */
	public ClientMarkerStore store() {
		return markerStore;
	}

	/**
	 * The authorized target-name projection keyed by marker id, consumed by
	 * marker HUD rendering.
	 */
	public ClientTargetNameStore nameStore() {
		return nameStore;
	}

	/**
	 * Applies a newly synchronized policy while preserving this runtime's
	 * limiter history.
	 */
	public void applyRateLimitPolicy(ClientRateLimitPolicy policy) {
		createRateLimiter.applyPolicy(policy);
	}

	/**
	 * The current interaction lifecycle phase.
	 */
	public PingInteractionPhase phase() {
		return machine.phase();
	}

	/**
	 * The frozen, ordered ping type list for the open wheel; empty when the
	 * wheel is not open.
	 */
	public List<PingType> wheelPingTypes() {
		return machine.wheelPingTypes();
	}

	/**
	 * Returns the frozen capture and wheel choices only while the wheel is
	 * visibly open.  GUI code must use this read-only snapshot rather than
	 * performing a new target selection; no snapshot is exposed during a press,
	 * release, or idle phase.
	 */
	public Optional<WheelPresentationSnapshot> wheelPresentation() {
		if (machine.phase() != PingInteractionPhase.WHEEL_OPEN) {
			return Optional.empty();
		}

		Optional<CapturedPingContext> context = activeInteraction.currentContext();
		Optional<InteractionToken> currentToken = machine.currentToken();

		if (context.isEmpty()
			|| currentToken.isEmpty()
			|| context.get().token() != currentToken.get()) {
			return Optional.empty();
		}

		return WheelPresentationSnapshot.visible(
			PingInteractionPhase.WHEEL_OPEN,
			context,
			machine.wheelPingTypes());
	}

	/**
	 * The machine's normalized wheel selection (never null).
	 */
	public WheelSelection selection() {
		return machine.selection();
	}

	/** Retired renderer's compatibility slot; it cannot commit native selector actions. */
	public WheelSelection wheelSelection() {
		return wheelSelection;
	}

	/** Retained for source compatibility with the inactive legacy renderer, not native input. */
	public void setWheelSelection(WheelSelection selection) {
		this.wheelSelection = Objects.requireNonNull(selection, "selection");
	}

	/**
	 * The effect gate shared by created-marker handling: a same-id upsert is a
	 * payload refresh, not a new sound/chat receipt.
	 */
	static boolean isNewMarkerReceipt(ClientMarkerStore store, MarkerId markerId) {
		Objects.requireNonNull(store, "store");
		Objects.requireNonNull(markerId, "markerId");
		return store.marker(markerId).isEmpty();
	}

	private static TargetKind targetKindOf(TargetKey targetKey) {
		return switch (targetKey) {
			case TargetKey.EntityKey ignored -> TargetKind.ENTITY;
			case TargetKey.BlockKey ignored -> TargetKind.BLOCK;
			case TargetKey.DoubleChestKey ignored -> TargetKind.BLOCK;
			case TargetKey.VaultKey ignored -> TargetKind.BLOCK;
			case TargetKey.CreateTankKey ignored -> TargetKind.BLOCK;
			case TargetKey.ExternalBlockKey ignored -> TargetKind.BLOCK;
			case TargetKey.LocationKey ignored -> TargetKind.LOCATION;
		};
	}
}
