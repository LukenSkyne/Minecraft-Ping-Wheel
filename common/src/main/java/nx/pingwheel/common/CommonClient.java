package nx.pingwheel.common;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Map;

import nx.pingwheel.common.client.ClientPingRuntime;
import nx.pingwheel.common.client.MinecraftLocalErrorSink;
import nx.pingwheel.common.client.SelectionToggleNoticeState;
import nx.pingwheel.common.client.rate.ClientRateLimitPolicy;
import nx.pingwheel.common.client.marker.ClientMarkerStore.HudGroup;
import nx.pingwheel.common.client.marker.MarkerOverlayState;
import nx.pingwheel.common.client.outline.BlockModelOutlineState;
import nx.pingwheel.common.client.outline.BlockOutlineDiagnostics;
import nx.pingwheel.common.client.outline.BlockOutlineFrameState;
import nx.pingwheel.common.client.outline.BlockOutlineLogger;
import nx.pingwheel.common.client.outline.BlockOutlineRenderer;
import nx.pingwheel.common.client.outline.BlockOutlineRenderType;
import nx.pingwheel.common.client.outline.BlockOutlineState;
import nx.pingwheel.common.client.outline.EntityBlockGeometryOutcome;
import nx.pingwheel.common.client.outline.EntityOutlineContext;
import nx.pingwheel.common.client.outline.EntityOutlineDiagnostics;
import nx.pingwheel.common.client.outline.EntityOutlineFrameState;
import nx.pingwheel.common.client.outline.EntityOutlineLocatorResolver;
import nx.pingwheel.common.client.outline.EntityOutlineLogger;
import nx.pingwheel.common.client.outline.EntityOutlineRunner;
import nx.pingwheel.common.client.outline.EntityOutlineSourceRegistry;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.client.outline.EntityOutlineSpec;
import nx.pingwheel.common.client.outline.EntityOutlineState;
import nx.pingwheel.common.client.outline.LevelRendererOutlineRequest;
import nx.pingwheel.common.client.outline.VirtualBlockDisplayRenderer;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.core.GameContext;
import nx.pingwheel.common.domain.EntityLocator;
import nx.pingwheel.common.interaction.MinecraftEntityTargetAdapter;
import nx.pingwheel.common.name.ClientTargetNameDecoder;
import nx.pingwheel.common.network.InventoryS2CPacket;
import nx.pingwheel.common.network.InventoryMonitorStatusS2CPacket;
import nx.pingwheel.common.network.InventoryMonitorSampleS2CPacket;
import nx.pingwheel.common.monitor.MonitorHudLabels;
import nx.pingwheel.common.monitor.client.MonitorDisplayModel;
import nx.pingwheel.common.monitor.client.MonitorLayoutState;
import nx.pingwheel.common.monitor.integration.ClientMonitorService;
import nx.pingwheel.common.render.InventoryMonitorHud;
import nx.pingwheel.common.render.InventoryMonitorHudDiagnostics;
import nx.pingwheel.common.network.PresentationS2CPacket;
import nx.pingwheel.common.network.RateLimitPolicyS2CPacket;
import nx.pingwheel.common.network.ServerConfigSnapshotS2CPacket;
import nx.pingwheel.common.network.ServerPresentationPolicyC2SPacket;
import nx.pingwheel.common.network.ServerPresentationPolicyS2CPacket;
import nx.pingwheel.common.network.UpdateChannelC2SPacket;
import nx.pingwheel.common.presentation.ServerPresentationPolicyService.Operation;
import nx.pingwheel.common.presentation.client.ServerPresentationPolicyState;
import nx.pingwheel.common.presentation.inventory.client.ClientInventory;
import nx.pingwheel.common.presentation.inventory.client.ClientItemDisplay;
import nx.pingwheel.common.platform.IPlatformClientEventService;
import nx.pingwheel.common.platform.IPlatformContextService;
import nx.pingwheel.common.platform.IPlatformNetworkService;
import nx.pingwheel.common.interaction.state.InteractionTimeSource;
import nx.pingwheel.common.interaction.state.PingInteractionPhase;
import nx.pingwheel.common.render.MarkerHudFrame;
import nx.pingwheel.common.render.OverlayRenderer;
import nx.pingwheel.common.render.SelectionToggleNoticeRenderer;
import nx.pingwheel.common.render.SpatialOverlayRenderer;
import nx.pingwheel.common.render.WorldRenderContext;
import nx.pingwheel.common.screen.SettingsScreen;
import nx.pingwheel.common.util.InputUtils;
import nx.pingwheel.common.util.WheelClickInput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static nx.pingwheel.common.util.InputUtils.KEY_BINDING_PING;
import static nx.pingwheel.common.util.InputUtils.KEY_BINDING_SETTINGS;

public class CommonClient {

	public static final CommonClient INSTANCE = new CommonClient();
	public static @Nullable Minecraft Game = null;

	private static @Nullable ClientPingRuntime pingRuntime;
	public final @NotNull WheelClickInput wheelClicks = new WheelClickInput(WheelClickInput.Claims.CLIENT,
		key -> pingRuntime != null && InputUtils.KEY_BINDING_WHEEL_LEFT_CLICK.matchesWheelClick(key),
		window -> pingRuntime != null && pingRuntime.onWheelClick(window));
	private static ClientRateLimitPolicy storedRateLimitPolicy = ClientRateLimitPolicy.DEFAULT;
	private static final InteractionTimeSource INTERACTION_TIME_SOURCE = InteractionTimeSource.system();
	private static final ServerPresentationPolicyState SERVER_PRESENTATION_POLICY_STATE =
		new ServerPresentationPolicyState(
			INTERACTION_TIME_SOURCE::nowMillis,
			ServerPresentationPolicyState.DEFAULT_REQUEST_TIMEOUT_MILLIS);

	/**
	 * Connection-scoped inventory preview/tracking session. Created on join and
	 * dropped on leave so no channel, entry metadata or unknown-baseline buffer
	 * can leak across connections; null while not connected.
	 */
	private static @Nullable ClientInventory inventory;
	private static @Nullable ClientMonitorService monitorService;
	/** Network callbacks capture only this published scalar; mutable state remains client-thread confined. */
	private static volatile long monitorConnectionGeneration = -1;
	private static InventoryMonitorHud.Prepared monitorPrepared = InventoryMonitorHud.Prepared.EMPTY;
	private static final MonitorLayoutState MONITOR_LAYOUT = new MonitorLayoutState();
	private static InventoryMonitorHud.Viewport monitorViewport = new InventoryMonitorHud.Viewport(0, 0);

	/** Runs the registered entity-outline sources over the production registry. */
	private static final EntityOutlineRunner ENTITY_OUTLINE_RUNNER =
		new EntityOutlineRunner(EntityOutlineSourceRegistry.INSTANCE);

	private CommonClient() {}

	public void onInit() {
		ClientConfig.HANDLER.load();

		IPlatformClientEventService.INSTANCE.registerTickStartEvent(this::onTickStart);
		IPlatformClientEventService.INSTANCE.registerJoinServerEvent(this::onJoinServer);
		IPlatformClientEventService.INSTANCE.registerLeaveServerEvent(this::onLeaveServer);

		IPlatformContextService.INSTANCE.registerKeyMapping(KEY_BINDING_PING);
		IPlatformContextService.INSTANCE.registerKeyMapping(InputUtils.KEY_BINDING_WHEEL_LEFT_CLICK);
		IPlatformContextService.INSTANCE.registerKeyMapping(InputUtils.KEY_BINDING_TOGGLE_MARK_TRANSPARENT_BLOCKS);
		IPlatformContextService.INSTANCE.registerKeyMapping(InputUtils.KEY_BINDING_TOGGLE_MARK_BLACKLISTED_TARGETS);
		IPlatformContextService.INSTANCE.registerKeyMapping(InputUtils.KEY_BINDING_TOGGLE_MARK_FLUIDS);
		IPlatformContextService.INSTANCE.registerKeyMapping(KEY_BINDING_SETTINGS);

		// The lazy global loggers only ever emit aggregate transition counts.
		EntityOutlineState.setLogger(EntityOutlineLogger.global());
		BlockOutlineState.setLogger(BlockOutlineLogger.global());
		ClientTargetNameDecoder.setLogger(ClientTargetNameDecoder.Logger.global());
	}

	public void onJoinServer() {
		// Fresh per-connection runtime: interaction and marker state never
		// leak across worlds/servers. Created only when a live level/player
		// already exists; otherwise onTickStart creates it lazily once the
		// world is in.
		storedRateLimitPolicy = ClientRateLimitPolicy.DEFAULT;
		pingRuntime = createPingRuntimeIfInWorld();
		if (monitorService != null) {
			monitorService.resetConnection();
			monitorConnectionGeneration = pingRuntime == null ? -1 : pingRuntime.monitor().connectionGeneration();
		}
		@Nullable net.minecraft.client.multiplayer.ClientPacketListener inventoryOrigin = Game.getConnection();
		inventory = new ClientInventory(packet -> {
			if (inventoryOrigin != null && Game.getConnection() == inventoryOrigin && inventoryOrigin.isAcceptingMessages())
				IPlatformNetworkService.INSTANCE.sendToServer(packet);
		}, nx.pingwheel.common.interaction.state.InteractionTimeSource.system());
		if (pingRuntime != null) pingRuntime.inventory(inventory);

		// A fresh connection-scoped policy view starts unknown and asks the
		// server for an authoritative read. A server without the versioned route
		// silently skips the send, so the view stays unknown instead of empty.
		long policyRequestId = SERVER_PRESENTATION_POLICY_STATE.beginConnection();
		if (policyRequestId != ServerPresentationPolicyState.NO_PENDING_REQUEST) {
			IPlatformNetworkService.INSTANCE.sendToServer(ServerPresentationPolicyC2SPacket.read(policyRequestId));
		}

		IPlatformNetworkService.INSTANCE.sendToServer(new UpdateChannelC2SPacket(ClientConfig.HANDLER.getConfig().getChannel()));
	}

	public void onLeaveServer() {
		wheelClicks.reset();
		monitorConnectionGeneration = -1;
		if (pingRuntime != null) {
			pingRuntime.close();
		}

		pingRuntime = null;
		monitorService = null;
		monitorPrepared = InventoryMonitorHud.Prepared.EMPTY;
		MONITOR_LAYOUT.reset();
		storedRateLimitPolicy = ClientRateLimitPolicy.DEFAULT;
		if (inventory != null) {
			inventory.reset();
			inventory = null;
		}
		// Connection-scoped display decode cache; the next connection decodes
		// against its own registry context instead of reusing old variants.
		ClientItemDisplay.reset();
		SERVER_PRESENTATION_POLICY_STATE.resetForDisconnect();
		MarkerOverlayState.INSTANCE.clear();
		EntityOutlineState.INSTANCE.clear();
		BlockOutlineState.INSTANCE.clear();
		BlockModelOutlineState.INSTANCE.clear();
		BlockOutlineFrameState.INSTANCE.clear();
		EntityOutlineFrameState.INSTANCE.clear();
		GameContext.clearRenderEntityLookupCache();
		VirtualBlockDisplayRenderer.INSTANCE.clear();
		SelectionToggleNoticeState.INSTANCE.clear();

		// A disconnect while the ping key is still held must not leak the
		// armed hold into the next connection.
		InputUtils.resetPingInteraction();

		SettingsScreen.notifyServerDisconnected();
	}

	/**
	 * Releases shared client state bound to the previous client world at the
	 * native replacement or unload boundary. The runtime observes the same
	 * lifecycle immediately so its recorded world identity and interaction
	 * abort semantics never wait for a later world render frame.
	 */
	public void onClientLevelChanged() {
		BlockModelOutlineState.INSTANCE.clear();
		EntityOutlineDiagnostics.INSTANCE.clear();
		GameContext.clearRenderEntityLookupCache();
		VirtualBlockDisplayRenderer.INSTANCE.clear();

		if (pingRuntime != null) {
			pingRuntime.onClientLevelChanged();
		}
	}

	/**
	 * Receives the post-{@code KeyMapping.click} raw press edge. Arbitration is
	 * resolved here while the mapping counters still represent this physical
	 * event; a claimed edge is captured and minted immediately on the client
	 * thread.
	 */
	public void onKeyMappingClick(InputConstants.Key rawKey) {
		// Sample before any mapping arbitration or world lookup.  This is the
		// physical event timestamp, not the later tick/frame time.
		long eventTimeMillis = INTERACTION_TIME_SOURCE.nowMillis();
		Game = Minecraft.getInstance();

		if (!InputUtils.claimPingClick(rawKey)) {
			return;
		}

		if (Game.screen != null) {
			abortInteractionIfActive();
			return;
		}

		if (pingRuntime == null) {
			pingRuntime = createPingRuntimeIfInWorld();
		}

		if (pingRuntime != null) {
			pingRuntime.onPress(eventTimeMillis);
			if (Game.level == null || Game.player == null) {
				// The runtime may have become invalid between arbitration and the
				// client-thread capture. Do not carry the claimed raw key into a
				// later world.
				InputUtils.resetPingInteraction();
			}
		} else {
			// A click in a menu must never arm an interaction that can leak into
			// a later world.
			InputUtils.resetPingInteraction();
		}
	}

	/** Receives a post-{@code KeyMapping.set} raw release edge. */
	public void onKeyMappingState(InputConstants.Key rawKey, boolean isDown) {
		Game = Minecraft.getInstance();

		if (!InputUtils.observeKeyState(rawKey, isDown)) {
			return;
		}

		if (pingRuntime != null) {
			pingRuntime.onRelease();
		}
	}

	/**
	 * Aborts the current interaction when Minecraft clears all key mappings,
	 * such as on focus loss. No default ping is produced.
	 */
	public void onInputReset() {
		wheelClicks.reset();
		abortInteractionIfActive();
	}

	/**
	 * Aborts an interaction at the screen transition boundary.  The identity
	 * check keeps repeated calls for the same screen cheap while still handling
	 * both opening and closing a menu before a swallowed release can arrive.
	 */
	public void onScreenChanged(Screen nextScreen) {
		Game = Minecraft.getInstance();

		if (Game.screen == nextScreen) {
			return;
		}

		if (pingRuntime != null) pingRuntime.abortForScreenTransition();
		InputUtils.resetPingInteraction();
	}

	private void abortInteractionIfActive() {
		InputUtils.resetPingInteraction();
		// Hard lifecycle disposal also ends an idle paint tail and compatibility seed.
		if (pingRuntime != null) pingRuntime.abort();
	}

	public void onTickStart() {
		Game = Minecraft.getInstance();
		if (pingRuntime == null) pingRuntime = createPingRuntimeIfInWorld();
		if (monitorService != null) monitorService.configure(ClientConfig.HANDLER.getConfig());

		// Expire a presentation policy request that outlived the bounded timeout
		// so the settings UI can retry instead of waiting forever.
		SERVER_PRESENTATION_POLICY_STATE.tick();

		// Drive HELLO negotiation and the inventory resync/unknown-baseline
		// timers; the session exists only between join and leave.
		if (inventory != null) {
			if (pingRuntime != null) pingRuntime.inventory(inventory);
			inventory.tick(true);
		}

		if (pingRuntime == null) {
			pingRuntime = createPingRuntimeIfInWorld();
		}

		if (pingRuntime != null) {
			pingRuntime.onTick();
		}
		prepareMonitorView();

		if (Game.level == null || Game.player == null) {
			// onTick() aborts the runtime interaction when the world disappears;
			// this also clears the raw claim so a later join cannot inherit it.
			InputUtils.resetPingInteraction();
		}

		if (KEY_BINDING_SETTINGS.consumeClick()) {
			Game.setScreen(new SettingsScreen());
		}
	}

	public void onRenderWorld(@NotNull WorldRenderContext ctx) {
		GameContext.beginRenderEntityLookupFrame();
		@Nullable ClientPingRuntime runtime = pingRuntime;
		@NotNull @Unmodifiable List<@NotNull HudGroup> groups = MarkerOverlayState.INSTANCE.prepare(
			ctx,
			runtime == null ? null : runtime.store(),
			runtime == null ? null : runtime.nameStore(),
			runtime == null ? null : runtime.presentation(),
			() -> { if (runtime != null) runtime.refreshPresentationDisplay(); });
		if (runtime != null && runtime == pingRuntime) runtime.prepareInventoryTracking(ctx, groups);
		prepareEntityOutlines();
		prepareBlockOutlines();

		// Fresh per-frame bookkeeping must precede the reflection probe. The
		// probe runs after both entity and block snapshots are prepared so a
		// block-only frame can establish the shared outline pipeline too.
		EntityOutlineFrameState.INSTANCE.beginFrame();
		BlockModelOutlineState.INSTANCE.beginFrame();
		prepareBlockPresentations(ctx.tickDelta);
		requestEntityOutlineEffect();
	}

	/**
	 * Synchronizes the entity outline state for this render frame from the
	 * current runtime store and level dimension; clears it when the runtime or
	 * level is absent. Runs on every world render frame, before the entity
	 * pass of {@link net.minecraft.client.renderer.LevelRenderer#renderLevel}.
	 */
	private static void prepareEntityOutlines() {
		Minecraft game = Game;

		if (pingRuntime == null || game == null || game.level == null) {
			EntityOutlineState.INSTANCE.clear();
			return;
		}

		EntityOutlineState.INSTANCE.prepare(
			pingRuntime.store(), game.level.dimension().location().toString());
	}

	/**
	 * Synchronizes the block outline state for this render frame from the
	 * current runtime store and level dimension; clears it when the runtime or
	 * level is absent. Runs on every world render frame, right after
	 * {@link #prepareEntityOutlines()} and before
	 * {@link #renderBlockOutlines(Camera, MultiBufferSource.BufferSource,
	 * BlockOutlineFrameState.FrameTransform)}.
	 */
	private static void prepareBlockOutlines() {
		Minecraft game = Game;

		if (pingRuntime == null || game == null || game.level == null) {
			BlockOutlineState.INSTANCE.clear();
			return;
		}

		BlockOutlineState.INSTANCE.prepare(
			pingRuntime.store(), game.level.dimension().location().toString());
	}

	/**
	 * Resolves ordinary and provider-owned block subjects once for this frame, after the source
	 * outline snapshot and model-frame state have both been reset. The resulting
	 * immutable list is shared by the model and late VoxelShape passes.
	 */
	private static void prepareBlockPresentations(float renderPartialTick) {
		@Nullable Minecraft game = Game;

		if (pingRuntime == null || game == null || game.level == null) {
			return;
		}

		BlockModelOutlineState.INSTANCE.preparePresentations(
			game.level, BlockOutlineState.INSTANCE, renderPartialTick);
	}

	/**
	 * Invokes the cached reflection {@code requestOutlineEffect()} probe on the
	 * current {@link LevelRenderer} once per frame, only while live entity
	 * entity or block outlines exist. A missing method (the normal vanilla 1.21.1 case) records
	 * {@code false}; a successful invocation records {@code true} on the frame
	 * state so the model and entity-outline passes in {@code LevelRendererMixin}
	 * can run even when vanilla's {@code shouldShowEntityOutlines()} gate is off.
	 */
	private static void requestEntityOutlineEffect() {
		Minecraft game = Game;

		if (game == null || game.levelRenderer == null
			|| (!EntityOutlineState.INSTANCE.hasOutlines()
				&& !BlockOutlineState.INSTANCE.hasOutlines())) {
			EntityOutlineFrameState.INSTANCE.markRequestSucceeded(false);
			return;
		}

		EntityOutlineFrameState.INSTANCE.markRequestSucceeded(
			LevelRendererOutlineRequest.request(game.levelRenderer));
	}

	/**
	 * Runs the model-outline pass (actual {@code BlockEntity} geometry and
	 * virtual {@code BlockDisplay} glow) immediately before the vanilla
	 * entity-outline {@code endOutlineBatch()} call inside
	 * {@code renderLevel}.
	 *
	 * <p>Built-in attempts still draw through their own attempt-local transient
	 * buffers. The optional Create/Flywheel source first encodes a complete
	 * immutable attempt-local mask, then commits its texture batches to the
	 * vanilla outline buffer without flushing it; vanilla's existing
	 * {@code endOutlineBatch()} call remains the sole flush point. A failure
	 * before that commit cannot leave a partial shared-buffer mask.
	 *
	 * <p>The {@code LevelRendererMixin} gate ensures this only runs when the
	 * vanilla entity-outline pipeline is available
	 * ({@code shouldShowEntityOutlines()}); otherwise every block keeps its
	 * VoxelShape fallback. Presentation subjects that emit at least one outline
	 * vertex are recorded in {@link BlockModelOutlineState}, which the late
	 * {@link #renderBlockOutlines(Camera, MultiBufferSource.BufferSource,
	 * BlockOutlineFrameState.FrameTransform)}
	 * pass consults to avoid doubling.
	 */
	public void renderModelOutlines(
		Camera camera,
		float builtInPartialTick,
		float flywheelPartialTick
	) {
		@Nullable Minecraft game = Game;
		BlockOutlineDiagnostics trace = BlockModelOutlineState.INSTANCE.diagnostics();

		if (game == null || game.level == null) {
			trace.models(BlockOutlineDiagnostics.Models.NO_LEVEL);
			return;
		}

		trace.models(BlockOutlineDiagnostics.Models.ENTERED);
		try {
			VirtualBlockDisplayRenderer.INSTANCE.render(
				game.level, camera, builtInPartialTick, flywheelPartialTick,
				BlockModelOutlineState.INSTANCE);
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			trace.failed(BlockOutlineDiagnostics.Failure.MODEL, failure);
			throw failure;
		}
	}

	/**
	 * Runs the registered entity-outline sources for every live selected
	 * entity, immediately before the vanilla {@code OutlineBufferSource
	 * endOutlineBatch()} call, writing silhouette geometry into the shared
	 * vanilla outline buffer (flushed by that same vanilla call).
	 *
	 * <p>Each entity locator is resolved to its canonical live entity
	 * ({@link EntityOutlineLocatorResolver}); unresolved or mismatched locators
	 * are skipped. Every resolved entity gets one fresh
	 * {@link EntityOutlineContext} carrying the selected
	 * {@link EntityOutlineSpec}, the camera position, the frame partial tick,
	 * the current frame id, and the shared outline buffer, then the runner
	 * iterates the registry in order. If any source reports
	 * {@link EntityBlockGeometryOutcome#RENDERED}, the frame state is marked
	 * emitted so the combined post-process handoff runs the entity-outline
	 * effect.
	 */
	@SuppressWarnings("removal") // ThreadDeath must bypass reporting just like VM failures.
	public void renderEntityOutlines(Camera camera, float partialTick, @Nullable OutlineBufferSource outlineBuffer) {
		@Nullable Minecraft game = Game;

		if (game == null || game.level == null || outlineBuffer == null
			|| !EntityOutlineState.INSTANCE.hasOutlines()) {
			return;
		}
		if (EntityOutlineSourceRegistry.INSTANCE.snapshot().isEmpty()) {
			return;
		}

		boolean emitted = false;

		for (Map.Entry<EntityLocator, EntityOutlineSpec> entry
			: EntityOutlineState.INSTANCE.snapshot().entrySet()) {
			@Nullable Entity entity;
			try {
				entity = EntityOutlineLocatorResolver.resolveForRender(entry.getKey());
			} catch (RuntimeException | LinkageError | AssertionError failure) {
				// No source has seen this target or written its geometry yet.
				EntityOutlineDiagnostics.lookupFailed(entry.getValue(), failure);
				continue;
			} catch (Error failure) {
				if (failure instanceof VirtualMachineError || failure instanceof ThreadDeath) throw failure;
				EntityOutlineDiagnostics.lookupAborted(entry.getValue(), failure);
				throw failure;
			}

			if (entity == null) {
				EntityOutlineDiagnostics.INSTANCE.optionalUnresolved(entry.getValue());
				continue;
			}

			EntityOutlineContext context = new EntityOutlineContext(
				game.level,
				entity,
				entry.getValue(),
				camera.getPosition(),
				partialTick,
				EntityOutlineFrameState.INSTANCE.frameId(),
				outlineBuffer);

			if (ENTITY_OUTLINE_RUNNER.run(context) == EntityBlockGeometryOutcome.RENDERED) {
				emitted = true;
			}
		}

		if (emitted) {
			EntityOutlineFrameState.INSTANCE.markEmitted();
		}
	}

	/**
	 * Whether the cached reflection {@code requestOutlineEffect()} probe
	 * succeeded this frame. The {@code LevelRendererMixin} entity-source gate
	 * combines this with vanilla's {@code shouldShowEntityOutlines()} so the
	 * entity-outline sources run when either path is live.
	 */
	public boolean entityOutlineRequestSucceededThisFrame() {
		return EntityOutlineFrameState.INSTANCE.requestSucceeded();
	}

	/**
	 * Whether the model-outline pass and/or the entity-outline sources emitted
	 * at least one vertex this frame; the mixin AFTER the
	 * {@code endOutlineBatch()} call uses this to decide whether the vanilla
	 * entity-outline post-process must run even when no vanilla entity glowed.
	 */
	public boolean modelOutlinesEmittedThisFrame() {
		return BlockModelOutlineState.INSTANCE.emitted()
			|| EntityOutlineFrameState.INSTANCE.emitted();
	}

	/**
	 * Drops the per-frame outline success records (model and entity); used
	 * when the outline pipeline turned out to be unavailable after all, so
	 * every block falls back to the VoxelShape outline instead of silently
	 * disappearing. The already-resolved presentation list is retained so the
	 * late fallback can still render it when the post-process is unavailable.
	 */
	public void resetModelOutlinesForFrame() {
		BlockModelOutlineState.INSTANCE.clearSuccesses();
		EntityOutlineFrameState.INSTANCE.beginFrame();
	}

	/**
	 * Draws the prepared block outlines into the custom
	 * {@link BlockOutlineRenderType#BLOCK_OUTLINE} buffer of the captured current
	 * frame and flushes that batch explicitly.
	 *
	 * <p>Called from {@code GameRendererMixin} immediately after
	 * {@code LevelRenderer.renderLevel} returns, including all world-renderer
	 * return hooks and composites. The captured world transform is reapplied only
	 * around this draw, so the vertices remain camera-relative after the normal
	 * world matrices have been popped. The batch is acquired only when
	 * {@link BlockOutlineState#hasOutlines()} is true, so a frame without
	 * block outlines never creates or flushes an empty batch; and the frame
	 * is skipped entirely when every current block outline is already
	 * covered by the model-outline success set (see
	 * {@link BlockModelOutlineState#successKeys()}). The vanilla
	 * {@code lines()} batch is never touched. Blocks whose model-outline pass
	 * succeeded suppress only their VoxelShape geometry.
	 */
	public void renderBlockOutlines(
		Camera camera,
		MultiBufferSource.BufferSource bufferSource,
		@Nullable BlockOutlineFrameState.FrameTransform frame
	) {
		@Nullable Minecraft game = Game;
		BlockOutlineDiagnostics trace = BlockModelOutlineState.INSTANCE.diagnostics();

		if (game == null || game.level == null || frame == null) {
			trace.finish(frame == null ? BlockOutlineDiagnostics.Late.NO_FRAME : BlockOutlineDiagnostics.Late.NO_LEVEL);
			return;
		}

		if (!BlockOutlineState.INSTANCE.hasOutlines()) {
			trace.finish(BlockOutlineDiagnostics.Late.NO_SELECTION);
			return;
		}

		trace.runLate(() -> {
			if (!BlockModelOutlineState.INSTANCE.allCoveredByModels()) {
				BlockOutlineFrameState.renderWithFrame(frame, () -> {
					VertexConsumer lines = bufferSource.getBuffer(BlockOutlineRenderType.BLOCK_OUTLINE);
					BlockOutlineRenderer.render(
						game.level, camera, frame.cameraPosition(), lines,
						BlockModelOutlineState.INSTANCE);
					trace.submit(() -> bufferSource.endBatch(BlockOutlineRenderType.BLOCK_OUTLINE));
				});
			}
		});
	}

	public void onRenderGUI(GuiGraphics guiGraphics, float tickDelta) {
		var hud = MarkerHudFrame.capture(pingRuntime == null ? List.of() : pingRuntime.inventoryTracking());
		OverlayRenderer.draw(guiGraphics, hud);
		if (pingRuntime != null) {
			pingRuntime.drawInventoryTracking(guiGraphics, hud);
			pingRuntime.drawSelector(guiGraphics, SpatialOverlayRenderer.FrameEntry.UNMANAGED_HUD_HEAD);
		}
	}

	public void onMouseMove(long window, double x, double y) {
		Game = Minecraft.getInstance();
		if (pingRuntime != null) pingRuntime.onMouseMove(window, x, y);
	}
	public void onMouseCursorBoundary(long window, boolean entered) {
		if (pingRuntime != null) pingRuntime.onMouseCursorBoundary(window, entered);
	}
	public void onMouseWindowFocusLost(long window) {
		if (pingRuntime != null) pingRuntime.onMouseWindowFocusLost(window);
	}

	/** Raw ordinary mouse-look bridge; the runtime accumulator never reads the camera. */
	public void onLookInput(double yawDegrees, double pitchDegrees) {
		if (pingRuntime != null) pingRuntime.onLookInput(yawDegrees, pitchDegrees);
	}

	/** Starts a fresh look-input baseline after focus, capture, warp or cursor transitions. */
	public void onLookInputReset() {
		if (pingRuntime != null) pingRuntime.onLookInputReset();
	}
	public boolean onMouseScroll(long window, double horizontal, double vertical) {
		Game = Minecraft.getInstance();
		return pingRuntime != null && pingRuntime.onMouseScroll(window, horizontal, vertical);
	}
	public void onMouseCaptureChanged() {
		if (pingRuntime != null) pingRuntime.rePrimeSelectorInput();
	}
	public boolean isSelectorMouseTransition() { return pingRuntime != null && pingRuntime.isSelectorMouseTransition(); }

	/** Draws the latest toggle notice in a late HUD pass, after vanilla HUD layers. */
	public void onRenderToggleNotice(GuiGraphics guiGraphics) {
		SelectionToggleNoticeRenderer.draw(
			guiGraphics,
			SelectionToggleNoticeState.INSTANCE,
			ClientConfig.HANDLER.getConfig().getConfigurationNoticeSize(),
			INTERACTION_TIME_SOURCE.nowMillis());
	}

	/** Bottom-layer paint consumes only prepared text; screen/overlay presence does not hide it. */
	public void onRenderMonitor(GuiGraphics graphics) {
		if (monitorPrepared.model().rows().isEmpty() || Game == null || Game.options.hideGui || Game.level == null || Game.player == null) return;
		InventoryMonitorHud.draw(graphics, Game.font, monitorPrepared, monitorViewport);
	}

	private static void prepareMonitorView() {
		if (pingRuntime == null || Game == null) {
			monitorPrepared = InventoryMonitorHud.Prepared.EMPTY;
			MONITOR_LAYOUT.reset();
			InventoryMonitorHudDiagnostics.reset();
			return;
		}
		@Nullable var font = Game.font;
		if (font == null) {
			monitorPrepared = InventoryMonitorHud.Prepared.EMPTY;
			MONITOR_LAYOUT.invalidatePrepared();
			InventoryMonitorHudDiagnostics.reset();
			return;
		}
		String stage = "monitor";
		long generation = -1;
		try {
			var state = pingRuntime.monitor();
			generation = state.connectionGeneration();
			var view = state.view();
			stage = "viewport";
			var window = Game.getWindow();
			int width = window.getGuiScaledWidth();
			int height = window.getGuiScaledHeight();
			if (monitorViewport.width() != width || monitorViewport.height() != height) {
				monitorViewport = new InventoryMonitorHud.Viewport(width, height);
			}
			stage = "language";
			var language = net.minecraft.locale.Language.getInstance();
			// LanguageManager installs a fresh Language on every resource reload, even
			// when the locale code is unchanged. Font options can change glyph metrics
			// on the same Font instance without changing that Language identity.
			stage = "layout";
			int maximumWidth = InventoryMonitorHud.availableTextWidth(width);
			boolean rebuild = MONITOR_LAYOUT.update(view, generation, maximumWidth, font, language,
				Game.options.forceUnicodeFont().get(), Game.options.japaneseGlyphVariants().get());
			if (!view.enabled()) {
				monitorPrepared = InventoryMonitorHud.Prepared.EMPTY;
				InventoryMonitorHudDiagnostics.reset();
				return;
			}
			if (!rebuild) return;
			stage = "fit";
			var fitted = MonitorDisplayModel.prepare(view, MonitorHudLabels.DEFAULT)
				.fit(maximumWidth, font.getSplitter(), MONITOR_LAYOUT.reservations());
			stage = "prepare";
			var prepared = InventoryMonitorHud.prepare(fitted.model(), font);
			stage = "commit";
			MONITOR_LAYOUT.commit(fitted.nextReservations());
			monitorPrepared = prepared;
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			monitorPrepared = InventoryMonitorHud.Prepared.EMPTY;
			MONITOR_LAYOUT.invalidatePrepared();
			InventoryMonitorHudDiagnostics.prepareFailed(generation, stage, failure);
			return;
		}
		if (monitorPrepared == InventoryMonitorHud.Prepared.EMPTY) InventoryMonitorHudDiagnostics.reset();
		else InventoryMonitorHudDiagnostics.prepared(generation);
	}

	/** Captured before loader enqueue, together with its original transport identity. */
	public long monitorConnectionToken() {
		return monitorConnectionGeneration;
	}
	public void onMonitorStatus(long token, InventoryMonitorStatusS2CPacket packet) {
		if (pingRuntime != null && pingRuntime.monitor().accept(token, packet)) prepareMonitorView();
	}
	public void onMonitorSample(long token, InventoryMonitorSampleS2CPacket packet) {
		if (pingRuntime != null && pingRuntime.monitor().accept(token, packet)) prepareMonitorView();
	}
	/** Advances interaction timing once from the GameRenderer frame boundary. */
	public void onRenderFrame() {
		Game = Minecraft.getInstance();
		prepareMonitorView();

		if (pingRuntime != null) {
			pingRuntime.onRenderFrame(InputUtils.isPingHotkeyDown());
		}

		if (Game.level == null || Game.player == null) {
			InputUtils.resetPingInteraction();
		}
	}

	/**
	 * The nullable current ping runtime: present only while in a live
	 * world/connection. The wheel renderer uses this getter so a missing
	 * runtime can never crash the GUI pass.
	 */
	public ClientPingRuntime getPingRuntime() {
		return pingRuntime;
	}

	public void onPresentationPacket(PresentationS2CPacket packet) {
		if (pingRuntime != null) pingRuntime.onPresentationPacket(packet);
	}

	/**
	 * Inventory S2C delegate: routes one decoded response into the
	 * connection-scoped session. Corrupt or epoch-mismatched packets are
	 * counted and dropped inside the session; no world or UI state is touched.
	 */
	public void onInventoryPacket(InventoryS2CPacket packet) {
		if (pingRuntime != null) pingRuntime.onInventoryPacket(packet);
	}

	/**
	 * The nullable connection-scoped inventory session for UI call sites; null
	 * while disconnected, so callers gate on a non-null session before
	 * {@code open}, {@code select}, {@code preview} or {@code tracking}.
	 */
	public ClientInventory getInventory() {
		return inventory;
	}
	public void onPresentationPreview(nx.pingwheel.common.network.PresentationPreviewS2CPacket packet) {
		if (pingRuntime != null) pingRuntime.onPresentationPreview(packet);
	}

	/**
	 * Applies the server-authoritative client create policy. The loader network
	 * adapters invoke this method on the client thread. The stored value is
	 * updated even while no runtime exists so a lazily-created runtime starts
	 * with the latest policy received for this connection.
	 */
	public void onRateLimitPolicyPacket(RateLimitPolicyS2CPacket packet) {
		if (packet.isCorrupt()) {
			Diagnostics.client().atNormal().event(org.apache.logging.log4j.Level.WARN, "The client rejected the rate-limit policy packet because it was invalid.");
			return;
		}

		ClientRateLimitPolicy nextPolicy = new ClientRateLimitPolicy(
			packet.rateLimit(), packet.msToRegenerate());

		if (storedRateLimitPolicy.equals(nextPolicy)) {
			return;
		}

		storedRateLimitPolicy = nextPolicy;

		if (pingRuntime != null) {
			pingRuntime.applyRateLimitPolicy(nextPolicy);
		}

		Diagnostics.client().atDetailed().report(org.apache.logging.log4j.Level.INFO, "rate-limit-policy", "changed",
			"The client accepted and stored the updated server rate-limit policy.", null, null);
	}

	/**
	 * Routes server settings to the latest live settings session. No snapshot is
	 * retained globally, so a later connection cannot inherit a previous
	 * server's configuration; the session callback also works under a
	 * confirmation screen.
	 */
	public void onServerConfigSnapshotPacket(ServerConfigSnapshotS2CPacket packet) {
		if (packet.isCorrupt()) {
			return;
		}

		Game = Minecraft.getInstance();
		SettingsScreen.notifyServerConfigSnapshot(packet.requestId(), packet.snapshot());
	}

	/**
	 * Applies one server presentation policy snapshot on the client thread. The
	 * connection-scoped state rejects stale request ids, error snapshots, and
	 * unsolicited revisions that do not extend the known view, so a missing
	 * route leaves the view unknown instead of an authoritative empty rule view.
	 */
	public void onServerPresentationPolicyPacket(ServerPresentationPolicyS2CPacket packet) {
		if (packet == null || packet.isCorrupt()) {
			Diagnostics.client().atNormal().event(org.apache.logging.log4j.Level.WARN, "The client rejected the server presentation policy packet because it was invalid.");
			return;
		}

		SERVER_PRESENTATION_POLICY_STATE.applySnapshot(
			packet.requestId(),
			packet.revision(),
			packet.status(),
			packet.canEdit(),
			packet.rules());
	}

	/**
	 * The connection-scoped presentation policy view for UI call sites. The
	 * view is unknown until the server answers, so callers must gate on
	 * {@link ServerPresentationPolicyState#isKnown()} before rendering its
	 * selector lists as authoritative.
	 */
	public ServerPresentationPolicyState getServerPresentationPolicyState() {
		return SERVER_PRESENTATION_POLICY_STATE;
	}

	/**
	 * Requests a fresh authoritative policy read and returns the correlated
	 * request id, or {@link ServerPresentationPolicyState#NO_PENDING_REQUEST}
	 * while disconnected. Used on join and by the settings UI.
	 */
	public long requestPresentationPolicyRead() {
		long requestId = SERVER_PRESENTATION_POLICY_STATE.beginReadRequest();

		if (requestId != ServerPresentationPolicyState.NO_PENDING_REQUEST) {
			IPlatformNetworkService.INSTANCE.sendToServer(ServerPresentationPolicyC2SPacket.read(requestId));
		}

		return requestId;
	}

	/**
	 * Sends one presentation policy mutation only when the last authoritative
	 * snapshot granted edit; the server independently authorizes every
	 * operation, so a false client hint can never bypass the permission check.
	 */
	public boolean requestPresentationPolicyMutation(
		String targetTypeId,
		Operation operation,
		String selector,
		boolean whitelistOnly
	) {
		var packet = SERVER_PRESENTATION_POLICY_STATE.beginMutation(targetTypeId, operation, selector, whitelistOnly);

		if (packet.isEmpty()) {
			return false;
		}

		IPlatformNetworkService.INSTANCE.sendToServer(packet.get());
		return true;
	}

	/**
	 * Creates a fresh runtime only when a live level and player exist. Returns
	 * {@code null} otherwise so a menu state (including the post-leave main
	 * menu) never creates or recreates a runtime.
	 */
	private static @Nullable ClientPingRuntime createPingRuntimeIfInWorld() {
		if (Game == null || Game.level == null || Game.player == null) {
			return null;
		}

		return createPingRuntime();
	}

	private static ClientPingRuntime createPingRuntime() {
		var runtime = ClientPingRuntime.create(
			new MinecraftLocalErrorSink(),
			IPlatformNetworkService.INSTANCE::sendToServer,
			storedRateLimitPolicy,
			INTERACTION_TIME_SOURCE);
		monitorService = new ClientMonitorService(runtime.monitor(), IPlatformNetworkService.INSTANCE);
		monitorService.resetConnection();
		monitorConnectionGeneration = runtime.monitor().connectionGeneration();
		return runtime;
	}
}
