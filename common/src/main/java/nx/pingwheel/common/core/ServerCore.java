package nx.pingwheel.common.core;

import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.InventorySettings;
import nx.pingwheel.common.config.ServerConfig;
import nx.pingwheel.common.config.ServerConfigSnapshot;
import nx.pingwheel.common.config.ServerConfigUpdate;
import nx.pingwheel.common.config.ServerConfigUpdateService;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.diagnostics.DiagnosticSide;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEggSelector;
import nx.pingwheel.common.integration.ExternalBlockServerProviders;
import nx.pingwheel.common.integration.externalblock.ExternalBlockServerProvider;
import nx.pingwheel.common.integration.externalblock.ExternalBlockRefreshTriage;
import nx.pingwheel.common.integration.TeamContextHandler;
import nx.pingwheel.common.marker.MarkerCreationLogger;
import nx.pingwheel.common.marker.MarkerCreationService;
import nx.pingwheel.common.marker.MarkerIdSource;
import nx.pingwheel.common.marker.MarkerRejectReason;
import nx.pingwheel.common.marker.MarkerRemoval;
import nx.pingwheel.common.marker.MarkerRemovalReason;
import nx.pingwheel.common.marker.MarkerRequestKind;
import nx.pingwheel.common.marker.MarkerWinnerChange;
import nx.pingwheel.common.marker.MinecraftAuthoritativeTargetValidator;
import nx.pingwheel.common.marker.MinecraftTargetGroupingResolver;
import nx.pingwheel.common.marker.ServerMarker;
import nx.pingwheel.common.marker.ServerMarkerStore;
import nx.pingwheel.common.name.MinecraftTargetNameResolver;
import nx.pingwheel.common.network.InventoryC2SPacket;
import nx.pingwheel.common.network.InventoryMonitorSubscribeC2SPacket;
import nx.pingwheel.common.network.PresentationC2SPacket;
import nx.pingwheel.common.network.PresentationPreviewC2SPacket;
import nx.pingwheel.common.network.ServerPresentationPolicyC2SPacket;
import nx.pingwheel.common.network.ServerPresentationPolicyS2CPacket;
import nx.pingwheel.common.presentation.PresentationPropertyIntent;
import nx.pingwheel.common.presentation.PresentationSettings;
import nx.pingwheel.common.presentation.ServerPresentationPolicyService;
import nx.pingwheel.common.presentation.minecraft.BudgetDelayMonitoring;
import nx.pingwheel.common.presentation.minecraft.PresentationServer;
import nx.pingwheel.common.presentation.inventory.minecraft.InventoryServer;
import nx.pingwheel.common.presentation.inventory.InventoryBackend;
import nx.pingwheel.common.network.RateLimitPolicyS2CPacket;
import nx.pingwheel.common.network.ServerConfigRequestC2SPacket;
import nx.pingwheel.common.network.ServerConfigSnapshotS2CPacket;
import nx.pingwheel.common.network.ServerConfigUpdateC2SPacket;
import nx.pingwheel.common.network.UpdateChannelC2SPacket;
import nx.pingwheel.common.platform.IPlatformNetworkService;
import nx.pingwheel.common.resolve.DefaultTargetResolver;
import nx.pingwheel.common.resolve.TargetResolutionLogger;
import nx.pingwheel.common.util.RateLimiter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static nx.pingwheel.common.Global.MOD_PREFIX;
import static nx.pingwheel.common.Global.MOD_VERSION;

public class ServerCore {
	private ServerCore() {}

	private static final int TICKS_PER_SECOND = 20;
	private static final int EXTERNAL_REFRESH_INTERVAL_TICKS = 5;

	private static final HashMap<UUID, String> PLAYER_CHANNELS = new HashMap<>();
	private static final HashMap<UUID, RateLimiter> PLAYER_RATES = new HashMap<>();

	/**
	 * Monotonic in-memory revision of the presentation policy rule view. It
	 * advances once per applied mutation and resets with the server instance, so
	 * a client can order rule-view snapshots within one connection.
	 */
	private static final AtomicLong PRESENTATION_POLICY_REVISION = new AtomicLong();

	/**
	 * The shared, server-authoritative marker store. It is replaced on common
	 * server initialization ({@link #initMarkers()}) and again whenever the
	 * first server tick observes a different {@link MinecraftServer} instance
	 * (e.g. an integrated world restart), and dropped by {@link #stopped} when
	 * the owning server shuts down, so stale markers, expiries, and winners can
	 * never carry across server instances. {@link #init()} never touches it, so
	 * a live config reload keeps active markers.
	 */
	private static @Nullable ServerMarkerStore MARKER_STORE;

	/**
	 * Identity of the {@link MinecraftServer} instance the current
	 * {@link #MARKER_STORE} belongs to, or {@code null} after a reset.
	 * Written under the synchronized transitions in {@link #ensureMarkerStore},
	 * {@link #initMarkers()} and {@link #stopped(MinecraftServer)}, read via the
	 * volatile fast path in {@link #onServerTick(MinecraftServer)}.
	 */
	private static volatile @Nullable MinecraftServer ACTIVE_SERVER;

	/**
	 * Applies the live rate-limit configuration. Also invoked on every config
	 * update, so it must never touch the marker store: markers survive a
	 * config reload within the same server.
	 */
	public static void init() {
		var config = ServerConfig.HANDLER.getConfig();
		RateLimiter.setRates(config.getMsToRegenerate(), config.getRateLimit());
	}

	/**
	 * Resets the marker lifecycle store and clears the active-server identity,
	 * so the next observed server tick re-initializes the store for that
	 * server. Called from common server initialization only; no winners can
	 * remain to synchronize after a reset, so this is a plain drop.
	 */
	public static synchronized void initMarkers() {
		BudgetDelayMonitoring.reset();
		PresentationServer.reset();
		InventoryServer.reset();
		releaseMarkerState();

		MARKER_STORE = newMarkerStore();
		ACTIVE_SERVER = null;
		PRESENTATION_POLICY_REVISION.set(0L);
	}

	/** Read the live setting at commit, not at store initialization or later delivery. */
	private static @NotNull ServerMarkerStore newMarkerStore() {
		return new ServerMarkerStore(new MarkerIdSource(),
			() -> EasterEggSelector.draw(ServerConfig.HANDLER.getConfig().getEasterEggFrequency()));
	}

	/**
	 * Ends the marker lifecycle of a stopped server instance. Returns every
	 * committed marker's external provider reference and inventory sidecar
	 * through the ordinary removal path, drops the store, closes defensive
	 * provider state, and forgets the channel and rate state of that server's
	 * connections. No recipient synchronization is performed because no
	 * audience remains.
	 *
	 * <p>The transition is identity-guarded and therefore idempotent: a
	 * repeated stop, or a late stop for an instance a newer server already
	 * replaced, neither releases twice nor clears the current server's state.
	 */
	public static synchronized void stopped(@Nullable MinecraftServer server) {
		if (server == null || ACTIVE_SERVER != server) {
			return;
		}

		releaseMarkerState();
		MARKER_STORE = null;
		ACTIVE_SERVER = null;
		PRESENTATION_POLICY_REVISION.set(0L);
		PLAYER_CHANNELS.clear();
		PLAYER_RATES.clear();
	}

	/**
	 * Releases the marker-scoped state owned by the current active-server
	 * identity without clearing that identity, so the caller can decide whether
	 * to clear or replace it. Every committed marker is released exactly once
	 * because the store is cleared afterwards, and provider-owned per-server
	 * state receives its single close opportunity here.
	 */
	private static boolean releaseMarkerState() {
		if (ACTIVE_SERVER == null || MARKER_STORE == null) {
			return false;
		}

		releaseExternalMarkers(ACTIVE_SERVER, MARKER_STORE.allMarkers());
		MARKER_STORE.clear();
		ExternalBlockServerProviders.close(ACTIVE_SERVER);
		return true;
	}

	/**
	 * Replaces the marker store and id source when {@code server} differs from
	 * the server instance the current store belongs to, then records the new
	 * active-server identity. Called from the server thread at the start of
	 * every server tick, before any marker request handler touches the store,
	 * and before disconnect cleanup; the volatile identity check in
	 * {@link #onServerTick(MinecraftServer)} short-circuits the common case,
	 * and the transition itself is synchronized so it can never interleave
	 * with {@link #initMarkers()}, {@link #stopped(MinecraftServer)} or a
	 * concurrent marker handler. Emits exactly one safe debug log per server
	 * instance.
	 */
	private static synchronized void ensureMarkerStore(MinecraftServer server) {
		if (ACTIVE_SERVER == server) {
			return;
		}

		if (releaseMarkerState()) {
			PRESENTATION_POLICY_REVISION.set(0L);
		}

		MARKER_STORE = newMarkerStore();
		ACTIVE_SERVER = server;
		BudgetDelayMonitoring.sink(server);
		PresentationServer.activate(server);
		InventoryServer.activate(server);

		Diagnostics.server().atDetailed().debug(() -> "The server initialized the marker store for server instance 0x%s".formatted(
			Integer.toHexString(System.identityHashCode(server))));
	}

	/**
	 * The shared marker store, created lazily as a defensive fallback so the
	 * marker handlers can never observe a null store even if a loader wired
	 * them before common server initialization.
	 */
	private static synchronized ServerMarkerStore markerStore() {
		if (MARKER_STORE == null) {
			MARKER_STORE = newMarkerStore();
		}

		return MARKER_STORE;
	}

	/**
	 * Builds a {@link MarkerCreationService} for one request, sharing the
	 * static store. The authoritative validator and the authoritative target
	 * name resolver both depend on the current server instance and live
	 * config, so they (and with them the service) are instantiated per
	 * request while the store, id source, and built-in catalogs stay shared.
	 */
	private static MarkerCreationService markerService(MinecraftServer server) {
		final var externalProviders = ExternalBlockServerProviders.registry();
		final var nameResolver = new MinecraftTargetNameResolver(server);

		return new MarkerCreationService(
			markerStore(),
			DefaultTargetResolver.builtIn(TargetResolutionLogger.global(Diagnostics.server())),
			PingTypeCatalog.builtIn(),
			new MinecraftAuthoritativeTargetValidator(
				server,
				ServerConfig.HANDLER.getConfig().getPingDistance(),
				ServerConfig.HANDLER.getConfig().isPlayerTrackingEnabled(),
				nameResolver,
				externalProviders),
			MarkerCreationLogger.global(),
			externalProviders,
			nameResolver,
			new MinecraftTargetGroupingResolver(server),
			(target, targetTypeId, owner, audience) ->
				PresentationServer.freezeForCreate(server, target, targetTypeId, owner, audience));
	}

	/** Read-only canonical lookup used by the dedicated inventory host. */
	public static java.util.Optional<ServerMarker> activeMarker(MarkerId marker) {
		return marker == null ? java.util.Optional.empty() : markerStore().find(marker);
	}

	public static void onChannelUpdate(ServerPlayer player, UpdateChannelC2SPacket packet) {
		if (packet.isCorrupt()) {
			Diagnostics.server().atNormal().event(org.apache.logging.log4j.Level.WARN, "The server rejected the channel update because the packet was invalid.");
			player.displayClientMessage(Component.literal("§8" + MOD_PREFIX + "§cChannel couldn't be updated\n§fMake sure your version matches the server's version: §d" + MOD_VERSION), false);
			return;
		}

		ensureMarkerStore(player.serverLevel().getServer());
		updatePlayerChannel(player, packet.channel());
		IPlatformNetworkService.INSTANCE.sendToClient(
			new RateLimitPolicyS2CPacket(ServerConfig.HANDLER.getConfig().getRateLimit(), ServerConfig.HANDLER.getConfig().getMsToRegenerate()),
			player);
		Diagnostics.server().atDetailed().report(org.apache.logging.log4j.Level.INFO, "rate-policy", "sent",
			"The server attempted to send the current rate-limit policy to the player after updating their channel.", null,
			null);
	}

	/**
	 * Broadcasts the current policy to every online player on the active server.
	 * A config reload that occurs before a server instance is active has no
	 * recipients and is intentionally a no-op.
	 */
	public static void broadcastRateLimitPolicy() {
		MinecraftServer server = ACTIVE_SERVER;

		if (server == null) {
			return;
		}

		var players = server.getPlayerList().getPlayers();
		var config = ServerConfig.HANDLER.getConfig();
		var packet = new RateLimitPolicyS2CPacket(config.getRateLimit(), config.getMsToRegenerate());

		for (ServerPlayer player : players) {
			IPlatformNetworkService.INSTANCE.sendToClient(packet, player);
		}

		Diagnostics.server().atDetailed().report(org.apache.logging.log4j.Level.INFO, "rate-policy", "broadcast",
			"The server attempted to send the current rate-limit policy to each online player.", null, null);
	}

	/**
	 * Sends a fresh snapshot for the authenticated sender. Permission is read
	 * here, on the server thread, for every request rather than being cached from
	 * the client.
	 */
	public static void onServerConfigRequest(
		MinecraftServer server,
		ServerPlayer player,
		ServerConfigRequestC2SPacket packet) {
		if (packet.isCorrupt()) {
			Diagnostics.server().atDetailed().debug("The server ignored the server settings request because the request id was invalid.");
			return;
		}

		sendServerConfigSnapshot(player, player.hasPermissions(3), packet.requestId());
	}

	/**
	 * Applies only the fields selected by a valid dirty mask. The permission
	 * check is deliberately repeated for every update and no client-provided
	 * permission or display data is accepted.
	 */
	public static void onServerConfigUpdate(
		MinecraftServer server,
		ServerPlayer player,
		ServerConfigUpdateC2SPacket packet) {
		final boolean canEdit = player.hasPermissions(3);

		if (packet.isCorrupt()) {
			Diagnostics.server().atDetailed().report(org.apache.logging.log4j.Level.DEBUG,
				"server-config/update", "invalid-packet",
				"The server ignored the configuration update packet because it was invalid.",
				() -> "mask=" + packet.changedFields() + "; trustedPermission=" + canEdit, null);
			return;
		}

		if (!canEdit) {
			Diagnostics.server().atDetailed().report(org.apache.logging.log4j.Level.DEBUG,
				"server-config/update", "permission-denied",
				"The server rejected the configuration update because the player lacks edit permission.",
				() -> updateContext(packet.changedFields(), false,
					packet.changedFields() == ServerConfigUpdate.LOGGING_PROFILE, null), null);
			return;
		}

		final var config = ServerConfig.HANDLER.getConfig();
		final var update = packet.update();
		final var plan = ServerConfigUpdateService.apply(
			true,
			ServerConfigSnapshot.from(config, true),
			update);
		if (!plan.applied()) {
			Diagnostics.server().atDetailed().report(org.apache.logging.log4j.Level.DEBUG,
				"server-config/update", "invalid-update",
				"The server rejected the configuration update because the resulting configuration was invalid.",
				() -> updateContext(update.changedFields(), true,
					update.changedFields() == ServerConfigUpdate.LOGGING_PROFILE, null), null);
			return;
		}
		final var mergedSnapshot = java.util.Objects.requireNonNull(plan.snapshot());
		final boolean loggingSelected = (update.changedFields() & ServerConfigUpdate.LOGGING_PROFILE) != 0;
		final boolean profileOnly = update.changedFields() == ServerConfigUpdate.LOGGING_PROFILE;
		final @Nullable LoggingProfile selectedProfile = loggingSelected ? mergedSnapshot.loggingProfile() : null;
		final @Nullable InventorySettings inventoryCandidate = (update.changedFields() & ServerConfigUpdate.ALL_INVENTORY_FIELDS) != 0
			? plan.snapshot().inventory().toSettings() : null;

		if ((update.changedFields() & ServerConfigUpdate.DEFAULT_CHANNEL_MODE) != 0) {
			config.setDefaultChannelMode(update.defaultChannelMode());
		}
		if ((update.changedFields() & ServerConfigUpdate.PLAYER_TRACKING_ENABLED) != 0) {
			config.setPlayerTrackingEnabled(update.playerTrackingEnabled());
		}
		if ((update.changedFields() & ServerConfigUpdate.MS_TO_REGENERATE) != 0) {
			config.setMsToRegenerate(update.msToRegenerate());
		}
		if ((update.changedFields() & ServerConfigUpdate.RATE_LIMIT) != 0) {
			config.setRateLimit(update.rateLimit());
		}
		if ((update.changedFields() & ServerConfigUpdate.SYNC_DURATION) != 0) {
			config.setSyncDuration(update.syncDuration());
		}
		if ((update.changedFields() & ServerConfigUpdate.EASTER_EGG_FREQUENCY) != 0) {
			config.setEasterEggFrequency(mergedSnapshot.easterEggFrequency());
		}

		if (inventoryCandidate != null) config.setInventory(inventoryCandidate);
		if ((update.changedFields() & ServerConfigUpdate.BUDGET_DELAY_NOTIFICATIONS_ENABLED) != 0) {
			config.setBudgetDelayNotificationsEnabled(update.budgetDelayNotificationsEnabled());
		}
		if ((update.changedFields() & ServerConfigUpdate.LOGGING_PROFILE) != 0) {
			config.setLoggingProfile(mergedSnapshot.loggingProfile());
		}
		// The merge already selected and normalized all three dependent leaves.
		// Assign the final flags after the final profile, not payload defaults.
		config.setPreviewMonitorEnabled(mergedSnapshot.previewMonitorEnabled());
		config.setTrackingMonitorEnabled(mergedSnapshot.trackingMonitorEnabled());
		config.validate();
		if (loggingSelected) {
			Diagnostics.setProfile(DiagnosticSide.SERVER, config.getLoggingProfile());
		}
		Diagnostics.server().atDetailed().report(org.apache.logging.log4j.Level.INFO,
			"server-config/update", "applied-in-memory",
			"The server applied the authorized configuration update in memory.",
			() -> updateContext(update.changedFields(), true, profileOnly, selectedProfile), null);
		if (profileOnly) {
			ServerConfig.HANDLER.saveWithoutUpdate();
		} else {
			ServerConfig.HANDLER.save();
		}
		Diagnostics.server().atDetailed().report(org.apache.logging.log4j.Level.INFO,
			"server-config/update", "persistence-attempted",
			"The server attempted to save the updated configuration after applying it in memory.",
			() -> updateContext(update.changedFields(), true, profileOnly, selectedProfile), null);
	}

	private static String updateContext(long mask, boolean trustedPermission, boolean profileOnly,
		@Nullable LoggingProfile selectedProfile) {
		return "mask=" + mask + "; trustedPermission=" + trustedPermission + "; profileOnly=" + profileOnly
			+ (selectedProfile == null ? "" : "; selectedProfile=" + selectedProfile);
	}

	private static void sendServerConfigSnapshot(ServerPlayer player, boolean canEdit, long requestId) {
		IPlatformNetworkService.INSTANCE.sendToClient(
			new ServerConfigSnapshotS2CPacket(
				requestId,
				ServerConfigSnapshot.from(ServerConfig.HANDLER.getConfig(), canEdit)),
			player);
	}

	/**
	 * Handles one presentation policy rule-view read or mutation. Reads are
	 * allowed for every authenticated player and disclose only the three
	 * presentation selector values. Every mutation rechecks inherent permission
	 * level 3 on the server thread immediately before the atomic service
	 * mutation.
	 *
	 * <p>The mutation is transactional: the service runs against a detached
	 * exact-field copy, the live config object is only replaced after the
	 * candidate was validated and persisted, and a failed persistence rolls the
	 * previous settings object back before answering. An applied change
	 * advances the in-memory revision exactly once and is sent to the requester
	 * and to every other connected route-capable peer; a no-op or rejected
	 * request never rewrites the config, advances the revision, or broadcasts.
	 * Peers without the versioned route receive nothing, because every platform
	 * send service checks route presence before sending.
	 */
	public static void onServerPresentationPolicy(
		MinecraftServer server,
		ServerPlayer player,
		ServerPresentationPolicyC2SPacket packet) {
		if (packet == null || packet.isCorrupt()) {
			Diagnostics.server().atDetailed().debug("The server ignored the presentation policy request because the packet was invalid.");
			return;
		}

		final ServerConfig config = ServerConfig.HANDLER.getConfig();
		final PresentationSettings settings = config == null ? null : config.getPresentation();
		final boolean canEdit = player.hasPermissions(3);

		if (packet.operation() == ServerPresentationPolicyService.Operation.READ) {
			sendPresentationPolicySnapshot(
				player,
				packet.requestId(),
				ServerPresentationPolicyService.Status.OK,
				canEdit,
				ServerPresentationPolicyService.readAll(settings),
				PRESENTATION_POLICY_REVISION.get());
			return;
		}

		if (settings == null) {
			sendPresentationPolicySnapshot(
				player,
				packet.requestId(),
				ServerPresentationPolicyService.Status.INVALID,
				canEdit,
				ServerPresentationPolicyService.readAll(null),
				PRESENTATION_POLICY_REVISION.get());
			return;
		}

		final PresentationSettings candidate = ServerPresentationPolicyService.detachedCopy(settings);
		final var result = ServerPresentationPolicyService.mutateSelectedRules(
			canEdit, candidate, packet.targetTypeId(), packet.operation(), packet.selector(), packet.whitelistOnly());

		if (!result.applied()) {
			// Denied, invalid, duplicate, missing, full, and no-op requests never
			// touch the persisted config, the revision, or other clients.
			sendPresentationPolicySnapshot(
				player,
				packet.requestId(),
				result.status(),
				canEdit,
				ServerPresentationPolicyService.readAll(settings),
				PRESENTATION_POLICY_REVISION.get());
			return;
		}

		// Transactional swap: the original settings object is only replaced after
		// the validated candidate is persisted, so a failed save restores the
		// exact previous rule view instead of leaving a half-applied state.
		config.setPresentation(candidate);
		boolean saved;

		try {
			config.validate();
			saved = ServerConfig.HANDLER.saveSafely();
		} catch (RuntimeException ex) {
			Diagnostics.server().atNormal().report(org.apache.logging.log4j.Level.WARN, "presentation-policy-save",
				"save-failed",
				"The server could not apply the presentation policy change because validation or saving failed, so the previous policy will be restored.",
				() -> "requestId=" + packet.requestId() + " operation=" + packet.operation()
					+ " targetType=" + packet.targetTypeId() + " selector=" + packet.selector(), ex);
			saved = false;
		}

		if (!saved) {
			config.setPresentation(settings);
			sendPresentationPolicySnapshot(
				player,
				packet.requestId(),
				ServerPresentationPolicyService.Status.FAILED,
				canEdit,
				ServerPresentationPolicyService.readAll(settings),
				PRESENTATION_POLICY_REVISION.get());
			return;
		}

		final long revision = PRESENTATION_POLICY_REVISION.incrementAndGet();
		final Map<String, ServerPresentationPolicyService.RulesView> appliedRules =
			ServerPresentationPolicyService.readAll(candidate);

		sendPresentationPolicySnapshot(
			player, packet.requestId(), result.status(), canEdit, appliedRules, revision);

		for (ServerPlayer recipient : server.getPlayerList().getPlayers()) {
			if (recipient == player) {
				continue;
			}

			sendPresentationPolicySnapshot(
				recipient,
				0L,
				ServerPresentationPolicyService.Status.OK,
				recipient.hasPermissions(3),
				appliedRules,
				revision);
		}
	}

	private static void sendPresentationPolicySnapshot(
		ServerPlayer player,
		long requestId,
		ServerPresentationPolicyService.Status status,
		boolean canEdit,
		Map<String, ServerPresentationPolicyService.RulesView> rules,
		long revision) {
		IPlatformNetworkService.INSTANCE.sendToClient(
			new ServerPresentationPolicyS2CPacket(
				requestId,
				revision,
				status,
				canEdit,
				rules),
			player);
	}

	public static void onInventoryPacket(MinecraftServer server, ServerPlayer player, InventoryC2SPacket packet) {
		if (server == null || player == null || !server.isSameThread() || player.serverLevel().getServer() != server) return;
		ensureMarkerStore(server);
		InventoryServer.handle(server, player, packet);
	}

	public static void onInventoryMonitorSubscribe(MinecraftServer server, ServerPlayer player, InventoryMonitorSubscribeC2SPacket packet) {
		if (!server.isSameThread() || packet.isCorrupt() || server.getPlayerList().getPlayer(player.getUUID()) != player) return;
		ensureMarkerStore(server);
		InventoryServer.subscribeMonitor(server, player, packet);
	}

	public static void onPresentationPacket(MinecraftServer server, ServerPlayer player, PresentationC2SPacket packet) {
		PresentationServer.activate(server);
		if (packet == null || packet.isCorrupt()) return;
		if (packet.kind() == PresentationC2SPacket.Kind.HELLO) {
			ensureMarkerStore(server);
			PresentationServer.negotiate(server, player, packet, markerStore());
			return;
		}
		if (!PresentationServer.accepts(player, packet)) return;
		switch (packet.kind()) {
			case CREATE -> onMarkerCreate(server, player, packet.requestId(), packet.target(), packet.pingType(), packet.properties());
			case REMOVE -> onMarkerRemove(server, player, packet.markerId());
			default -> { }
		}
	}

	/** Read-only route: thread/session admission and queueing, never marker creation or source reads. */
	public static void onPresentationPreview(MinecraftServer server, ServerPlayer player, PresentationPreviewC2SPacket packet) {
		PresentationServer.preview(server, player, packet);
	}

	/**
	 * Adjudicates an authoritative create admitted by the presentation session.
	 *
	 * <p>The intent carries no channel: the requester's server-stored channel is
	 * authoritative. Invalid arguments, rate-limited requests, and requests
	 * blocked by DISABLED/TEAM_ONLY channel modes receive the corresponding
	 * rejection. After the channel gate, recipients are snapshotted using the
	 * stored channel and current team context before target and property
	 * validation, so later channel switches cannot change the audience.
	 * The marker lifetime uses the server tick arrival time and the configured
	 * server-authoritative duration.
	 */
	private static void onMarkerCreate(MinecraftServer server, ServerPlayer player, long requestId,
		@Nullable Target requestedTarget, @Nullable String requestedPingType, List<PresentationPropertyIntent> properties) {
		ensureMarkerStore(server);

		if (requestedTarget == null || requestedPingType == null || requestedPingType.isBlank() || requestId < 0L) {
			Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker creation request because the request id was negative or the target or ping type was missing or blank (requestId=%d, reason=%s).".formatted(requestId, MarkerRejectReason.INVALID_REQUEST));
			PresentationServer.rejected(player, requestId, MarkerRequestKind.CREATE, MarkerRejectReason.INVALID_REQUEST);
			return;
		}

		PLAYER_RATES.putIfAbsent(player.getUUID(), new RateLimiter());
		final var rateLimiter = PLAYER_RATES.get(player.getUUID());

		var serverConfig = ServerConfig.HANDLER.getConfig();
		if (serverConfig.getRateLimit() > 0 && rateLimiter.checkExceeded()) {
			Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker creation request because the player is rate-limited (requestId=%d, reason=%s).".formatted(requestId, MarkerRejectReason.RATE_LIMITED));
			PresentationServer.rejected(player, requestId, MarkerRequestKind.CREATE, MarkerRejectReason.RATE_LIMITED);
			return;
		}

		final var channel = PLAYER_CHANNELS.getOrDefault(player.getUUID(), "");
		final var defaultChannelMode = serverConfig.getDefaultChannelMode();

		if (channel.isEmpty() && defaultChannelMode == ChannelMode.DISABLED) {
			Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker creation request because the player has no channel and the default channel is disabled (requestId=%d, reason=%s).".formatted(requestId, MarkerRejectReason.CHANNEL_DISABLED));
			PresentationServer.rejected(player, requestId, MarkerRequestKind.CREATE, MarkerRejectReason.CHANNEL_DISABLED);
			return;
		}

		if (channel.isEmpty() && defaultChannelMode == ChannelMode.TEAM_ONLY && !TeamContextHandler.hasTeam(player)) {
			Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker creation request because the player has no channel and no team for the team-only default channel (requestId=%d, reason=%s).".formatted(requestId, MarkerRejectReason.CHANNEL_DISABLED));
			PresentationServer.rejected(player, requestId, MarkerRequestKind.CREATE, MarkerRejectReason.CHANNEL_DISABLED);
			return;
		}

		final var playerList = server.getPlayerList();
		final var recipients = snapshotRecipients(playerList, player, channel, defaultChannelMode);

		final long arrivalTick = server.getTickCount();
		final long expiresAtTick = arrivalTick + serverConfig.getSyncDuration() * (long) TICKS_PER_SECOND;

		final var outcome = markerService(server).create(
			player.serverLevel(),
			player.getUUID(), requestedTarget, requestedPingType, arrivalTick, expiresAtTick, recipients,
			properties, (committed, finalType, audienceOwner, audience, intents) ->
				PresentationServer.admit(server, player, committed, finalType, audience, intents));

		if (!outcome.isAccepted()) {
			final var reason = outcome.rejectReason().orElseThrow();

			Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker creation request (requestId=%d, reason=%s).".formatted(requestId, reason));
			PresentationServer.rejected(player, requestId, MarkerRequestKind.CREATE, reason);
			return;
		}

		final var creation = outcome.creation().orElseThrow();
		final var marker = creation.marker();

		Diagnostics.server().atDetailed().debug(() -> "The server accepted the marker creation request (requestId=%d, markerId=%d, kind=%s, targetType=%s, pingType=%s, recipients=%d).".formatted(
			requestId,
			marker.id().value(),
			marker.target().kind(),
			marker.targetType().id(),
			marker.pingType().id(),
			marker.recipients().size()));

		// Basic name and details are projected independently for every negotiated recipient.
		PresentationServer.created(server, marker, outcome.targetName().orElseThrow(),
			player.getGameProfile().getName(), outcome.sourceSeeds());
		sendPresentationWinnerChanges(playerList, creation.winnerChanges(), null);
	}

	/** Immediate dedicated create; no queued retry, SECTION intent or client-supplied audience. */
	public static InventoryBackend.Created createInventory(MinecraftServer server, ServerPlayer player,
		InventoryBackend.Opened frozen, InventoryBackend.Admission admission) {
		return createInventory(server, player, frozen, nx.pingwheel.common.presentation.inventory.InventoryResourceKind.ITEM, admission);
	}
	public static InventoryBackend.Created createInventory(MinecraftServer server, ServerPlayer player,
		InventoryBackend.Opened frozen, nx.pingwheel.common.presentation.inventory.InventoryResourceKind kind, InventoryBackend.Admission admission) {
		java.util.Objects.requireNonNull(kind);
		if (player == null || !server.isSameThread()) return new InventoryBackend.Created(null, MarkerRejectReason.INVALID_REQUEST);
		ensureMarkerStore(server);
		PLAYER_RATES.putIfAbsent(player.getUUID(), new RateLimiter());
		var serverConfig = ServerConfig.HANDLER.getConfig();
		if (serverConfig.getRateLimit() > 0 && PLAYER_RATES.get(player.getUUID()).checkExceeded())
			return new InventoryBackend.Created(null, MarkerRejectReason.RATE_LIMITED);
		String channel = PLAYER_CHANNELS.getOrDefault(player.getUUID(), "");
		ChannelMode mode = serverConfig.getDefaultChannelMode();
		if (channel.isEmpty() && (mode == ChannelMode.DISABLED || mode == ChannelMode.TEAM_ONLY && !TeamContextHandler.hasTeam(player)))
			return new InventoryBackend.Created(null, MarkerRejectReason.CHANNEL_DISABLED);
		List<UUID> audience = snapshotRecipients(server.getPlayerList(), player, channel, mode);
		long now = server.getTickCount();
		var inventoryReason = new java.util.concurrent.atomic.AtomicReference<nx.pingwheel.common.presentation.inventory.InventoryFailureReason>();
		var outcome = markerService(server).createDedicated(player.serverLevel(), player.getUUID(), frozen.target(), frozen.defaultPingType(),
			now, now + serverConfig.getSyncDuration() * (long) TICKS_PER_SECOND, audience,
			new MarkerCreationService.DedicatedAdmission() {
				@Override public MarkerCreationService.AdmissionResult admit(Target target, nx.pingwheel.common.marker.TargetKey targetKey,
					String type, UUID owner, List<UUID> recipients) {
					@Nullable MarkerRejectReason rejection = admission.prepare(target, targetKey, type, recipients);
					if (rejection != null) inventoryReason.set(admission.failureReason());
					return rejection == null ? MarkerCreationService.AdmissionResult.accepted(List.of(), Map.of())
						: MarkerCreationService.AdmissionResult.rejected(rejection);
				}

				@Override public @Nullable MarkerRejectReason finishAuthorization(nx.pingwheel.common.marker.PingAuthorization authorization) {
					// The owner is always a creation-audience member. The frozen
					// dedicated field is the actual committed kind, not a re-read of
					// the current lane policy.
					if (!authorization.forRecipient(player.getUUID())
						.allowsField(nx.pingwheel.common.presentation.inventory.InventoryPresentation.ADAPTER_ID, kind.fieldId())) {
						inventoryReason.set(nx.pingwheel.common.presentation.inventory.InventoryFailureReason.FIELD_DENIED);
						return MarkerRejectReason.INVALID_REQUEST;
					}
					@Nullable MarkerRejectReason rejection = admission.finishAuthorization(authorization);
					if (rejection != null) inventoryReason.set(admission.failureReason());
					return rejection;
				}
			});
		if (!outcome.isAccepted()) return new InventoryBackend.Created(null, outcome.rejectReason().orElseThrow(), null, List.of(), inventoryReason.get());
		var creation = outcome.creation().orElseThrow();
		// Committed storage only: the backend installs the tracking sidecar and
		// publishes the CREATED/winner changes after it exists.
		return new InventoryBackend.Created(creation.marker(), null, outcome.targetName().orElseThrow(), creation.winnerChanges());
	}

	/**
	 * Committed dedicated publication. The tracking sidecar already exists, so
	 * the atomic initial projects the inventory receipt kind. Storage is
	 * committed: a publication failure is logged and never becomes a retryable
	 * rejection, and the existing Basic-known-recipient gate still precedes
	 * every inventory data frame.
	 */
	public static void publishInventoryCreated(MinecraftServer server, InventoryBackend.Created created) {
		if (created == null || created.marker() == null) return;
		ServerPlayer owner = server.getPlayerList().getPlayer(created.marker().owner());
		if (owner == null) return;
		try {
			PresentationServer.created(server, created.marker(), created.authoritativeName(), owner.getGameProfile().getName());
			sendPresentationWinnerChanges(server.getPlayerList(), created.winnerChanges(), null);
		} catch (RuntimeException | LinkageError deliveryFailure) {
			Diagnostics.server().atNormal().report(org.apache.logging.log4j.Level.ERROR, "inventory-create-publish",
				"delivery-failed-after-commit",
				"The server committed the inventory marker but failed while publishing its creation to recipients.",
				() -> "markerId=" + created.marker().id().value()
					+ " winnerChanges=" + created.winnerChanges().size(), deliveryFailure);
		}
	}

	/**
	 * Adjudicates a marker removal admitted by the presentation session. The
	 * store checks ownership and removes only an owned, active marker with
	 * reason {@link MarkerRemovalReason#CANCELLED}. Removal is not rate-limited.
	 */
	private static void onMarkerRemove(MinecraftServer server, ServerPlayer player, @Nullable MarkerId requestedMarkerId) {
		ensureMarkerStore(server);
		if (requestedMarkerId == null) {
			final long requestId = 0L;

			Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker removal request because the marker id was invalid (requestId=%d, reason=%s).".formatted(requestId, MarkerRejectReason.INVALID_REQUEST));
			PresentationServer.rejected(player, requestId, MarkerRequestKind.REMOVE, MarkerRejectReason.INVALID_REQUEST);
			return;
		}

		final var markerId = requestedMarkerId;
		final var result = markerStore().removeOwned(player.getUUID(), markerId);

		switch (result.status()) {
			case REMOVED -> {
				final var removal = result.removal().orElseThrow();
				releaseExternal(server, removal.marker());

				Diagnostics.server().atDetailed().debug(() -> "The server accepted the marker removal request and removed the marker (markerId=%d, reason=%s).".formatted(markerId.value(), removal.reason()));
				PresentationServer.forget(removal.marker().id());
				sendPresentationRemoved(server.getPlayerList(), removal, null);
				sendPresentationWinnerChanges(server.getPlayerList(), result.winnerChanges(), null);
			}
			case NOT_FOUND -> {
				Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker removal request because the marker was not found (requestId=%d, reason=%s).".formatted(markerId.value(), MarkerRejectReason.NOT_FOUND));
				PresentationServer.rejected(player, markerId.value(), MarkerRequestKind.REMOVE, MarkerRejectReason.NOT_FOUND);
			}
			case NOT_OWNER -> {
				Diagnostics.server().atDetailed().debug(() -> "The server rejected the marker removal request because the player does not own the marker (requestId=%d, reason=%s).".formatted(markerId.value(), MarkerRejectReason.NOT_OWNER));
				PresentationServer.rejected(player, markerId.value(), MarkerRequestKind.REMOVE, MarkerRejectReason.NOT_OWNER);
			}
		}
	}

	/**
	 * Expires every marker whose lifetime elapsed at the current server tick
	 * and synchronizes the removals and resulting winner changes to the still
	 * online recipients. Replaces the marker store first when a new server
	 * instance is observed, so no state carries across world restarts.
	 */
	public static void onServerTick(MinecraftServer server) {
		if (ACTIVE_SERVER != server) {
			ensureMarkerStore(server);
		}

		final var store = markerStore();
		PresentationServer.tick(server, store);
		final var batch = store.expire(server.getTickCount());

		final var playerList = server.getPlayerList();

		if (!batch.removals().isEmpty()) {
			Diagnostics.server().atDetailed().debug(() -> "The server expired markers whose lifetime elapsed (removed=%d, winnerChanges=%d).".formatted(
				batch.removals().size(), batch.winnerChanges().size()));

			for (final var removal : batch.removals()) {
				releaseExternal(server, removal.marker());
				PresentationServer.forget(removal.marker().id());
				for (UUID recipientId : removal.marker().recipients()) {
					ServerPlayer recipient = playerList.getPlayer(recipientId);
					if (recipient != null) PresentationServer.removed(recipient, removal.marker().id(), removal.reason());
				}
			}
			for (MarkerWinnerChange change : batch.winnerChanges()) {
				ServerPlayer recipient = playerList.getPlayer(change.recipientId());
				if (recipient != null) PresentationServer.winner(recipient, change.targetKey(), change.currentWinner());
			}
		}

		if (server.getTickCount() % EXTERNAL_REFRESH_INTERVAL_TICKS == 0) {
			refreshExternalMarkers(server);
		}
		InventoryServer.tick(server);
		BudgetDelayMonitoring.finishTick(server);
	}

	/**
	 * Cleans up the disconnecting player's markers before the channel
	 * and rate-limit cleanup: owned markers are removed with reason
	 * {@link MarkerRemovalReason#OWNER_DISCONNECTED} and synchronized to the
	 * still online recipients, then the disconnected player is forgotten as a
	 * recipient of other players' markers. Audience-empty drops are debug
	 * logged. No packets are ever sent to the disconnected session.
	 */
	public static void onPlayerDisconnect(ServerPlayer player) {
		final var server = player.serverLevel().getServer();
		ensureMarkerStore(server);

		final var store = markerStore();
		final var removed = store.removeOwnedBy(player.getUUID(), MarkerRemovalReason.OWNER_DISCONNECTED);
		final var playerList = server.getPlayerList();

		for (final var removal : removed.removals()) {
			releaseExternal(server, removal.marker());
			PresentationServer.forget(removal.marker().id());
			for (UUID recipientId : removal.marker().recipients()) {
				if (recipientId.equals(player.getUUID())) continue;
				ServerPlayer recipient = playerList.getPlayer(recipientId);
				if (recipient != null) PresentationServer.removed(recipient, removal.marker().id(), removal.reason());
			}
		}
		for (MarkerWinnerChange change : removed.winnerChanges()) {
			if (change.recipientId().equals(player.getUUID())) continue;
			ServerPlayer recipient = playerList.getPlayer(change.recipientId());
			if (recipient != null) PresentationServer.winner(recipient, change.targetKey(), change.currentWinner());
		}

		final var dropped = store.forgetRecipient(player.getUUID());

		for (final var droppedMarker : dropped) {
			releaseExternal(server, droppedMarker);
		}

		Diagnostics.server().atDetailed().debug(() -> "The server cleaned up markers after a player disconnected (removed=%d, audienceEmptyDrops=%d).".formatted(
			removed.removals().size(), dropped.size()));

		PLAYER_CHANNELS.remove(player.getUUID());
		PLAYER_RATES.remove(player.getUUID());
		PresentationServer.disconnect(player.getUUID());
		InventoryServer.disconnect(player);
	}

	/**
	 * Refreshes committed external markers at a fixed, modest cadence. Provider
	 * temporary-unavailable results retain the marker; an invalid live block is
	 * removed through the ordinary authoritative removal path.
	 */
	private static void refreshExternalMarkers(MinecraftServer server) {
		final var store = markerStore();
		final var registry = ExternalBlockServerProviders.registry();
		final var playerList = server.getPlayerList();

		for (final ServerMarker marker : store.allMarkers()) {
			if (!(marker.target() instanceof Target.ExternalBlockTarget external)) {
				continue;
			}

			ServerLevel level = levelFor(server, external.dimensionId());
			if (level == null) {
				continue;
			}

			ExternalBlockServerProvider.RefreshResult result = registry.refresh(level, external);

			boolean sameTargetKey = false;
			if (result instanceof ExternalBlockServerProvider.RefreshResult.Available available) {
				try {
					sameTargetKey = marker.targetKey().equals(nx.pingwheel.common.marker.TargetKey.from(available.target()));
				} catch (RuntimeException invalidRefresh) {
					Diagnostics.server().atNormal().report(org.apache.logging.log4j.Level.WARN, "external-marker-refresh-key",
						"refresh-target-mismatch",
						"The server could not verify the refreshed external-block target key, so the marker will be treated as an invalid target.",
						() -> "markerId=" + marker.id().value(), invalidRefresh);
					sameTargetKey = false;
				}
			}

			ExternalBlockRefreshTriage.Action action = ExternalBlockRefreshTriage.action(result, sameTargetKey);

			if (action == ExternalBlockRefreshTriage.Action.RETAIN) {
				continue;
			}

			if (action == ExternalBlockRefreshTriage.Action.UPDATE
				&& result instanceof ExternalBlockServerProvider.RefreshResult.Available available) {
				Target.ExternalBlockTarget refreshedTarget = available.target();
				Target.ExternalBlockTarget previousTarget = (Target.ExternalBlockTarget) marker.target();
				boolean changed = !previousTarget.providerLocator().equals(refreshedTarget.providerLocator())
					|| !marker.anchor().equals(available.anchor());

				if (!changed) {
					continue;
				}

				final ServerMarker updated = store.updateExternalTarget(
					marker.id(), refreshedTarget, available.anchor()).orElse(null);

				if (updated == null) {
					continue;
				}

				PresentationServer.updated(server, updated);

				continue;
			}

			final var removalResult = store.removeByServer(marker.id(), MarkerRemovalReason.TARGET_INVALID);
			if (removalResult.status() == nx.pingwheel.common.marker.MarkerRemovalResult.Status.REMOVED) {
				final var removal = removalResult.removal().orElseThrow();
				releaseExternal(server, removal.marker());
				PresentationServer.forget(removal.marker().id());
				sendPresentationRemoved(playerList, removal, null);
				sendPresentationWinnerChanges(playerList, removalResult.winnerChanges(), null);
			}
		}
	}

	private static ServerLevel levelFor(MinecraftServer server, String dimensionId) {
		ResourceLocation location = ResourceLocation.tryParse(dimensionId);
		if (location == null) {
			return null;
		}

		return server.getLevel(ResourceKey.create(Registries.DIMENSION, location));
	}

	private static void releaseExternal(MinecraftServer server, ServerMarker marker) {
		InventoryServer.remove(marker.id());
		if (marker.target() instanceof Target.ExternalBlockTarget external) {
			ExternalBlockServerProviders.registry().release(
				server, external, Long.toString(marker.id().value()));
		}
	}

	private static void releaseExternalMarkers(MinecraftServer server, List<ServerMarker> markers) {
		for (ServerMarker marker : markers) {
			releaseExternal(server, marker);
		}
	}

	/**
	 * Snapshots the recipient list for a marker creation: always the creator,
	 * plus players with the exact same stored channel. An empty, non-GLOBAL
	 * channel also requires the same team context. The returned list is
	 * immutable, so channel switches after creation cannot change the audience.
	 */
	private static List<UUID> snapshotRecipients(
		PlayerList playerList, ServerPlayer creator, String channel, ChannelMode defaultChannelMode
	) {
		final var recipients = new ArrayList<UUID>();
		final var creatorId = creator.getUUID();

		recipients.add(creatorId);

		for (ServerPlayer p : playerList.getPlayers()) {
			if (!channel.equals(PLAYER_CHANNELS.getOrDefault(p.getUUID(), ""))) {
				continue;
			}

			if (channel.isEmpty() && defaultChannelMode != ChannelMode.GLOBAL && !TeamContextHandler.inSameContext(creator, p)) {
				continue;
			}

			recipients.add(p.getUUID());
		}

		return recipients.stream().distinct().toList();
	}

	private static void sendPresentationRemoved(PlayerList playerList, MarkerRemoval removal, UUID excluded) {
		for (UUID recipientId : removal.marker().recipients()) {
			if (excluded != null && excluded.equals(recipientId)) continue;
			ServerPlayer recipient = playerList.getPlayer(recipientId);
			if (recipient != null) PresentationServer.removed(recipient, removal.marker().id(), removal.reason());
		}
	}

	private static void sendPresentationWinnerChanges(PlayerList playerList, List<MarkerWinnerChange> changes, UUID excluded) {
		for (MarkerWinnerChange change : changes) {
			if (excluded != null && excluded.equals(change.recipientId())) continue;
			ServerPlayer recipient = playerList.getPlayer(change.recipientId());
			if (recipient != null) PresentationServer.winner(recipient, change.targetKey(), change.currentWinner());
		}
	}

	private static void updatePlayerChannel(ServerPlayer player, String channel) {
		if (channel.isEmpty()) {
			PLAYER_CHANNELS.remove(player.getUUID());
			Diagnostics.server().atDetailed().info(() -> "The server reset the player's channel to the default (player=" + player.getGameProfile().getName() + ").");
		} else {
			PLAYER_CHANNELS.put(player.getUUID(), channel);
			Diagnostics.server().atDetailed().info(() -> "The server changed the player's channel (player=" + player.getGameProfile().getName() + ", channel=" + channel + ").");
		}
	}
}
