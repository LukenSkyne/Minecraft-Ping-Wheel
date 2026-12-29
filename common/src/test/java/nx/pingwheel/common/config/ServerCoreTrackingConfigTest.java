package nx.pingwheel.common.config;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import nx.pingwheel.common.config.InventoryConfigValues.Field;
import nx.pingwheel.common.config.InventoryConfigValues.Value;
import nx.pingwheel.common.core.ServerCore;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.diagnostics.DiagnosticSide;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.integration.IntegrationDiagnosticCapture;
import nx.pingwheel.common.network.ServerConfigSnapshotS2CPacket;
import nx.pingwheel.common.network.ServerConfigUpdateC2SPacket;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/** Real packet-facing assignment, including reconstruction when only a numeric leaf is selected. */
@NotNullByDefault
class ServerCoreTrackingConfigTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void packetFacingCoreRetainsUnselectedFlagsAndRejectsDeniedOrMaliciousUpdates() throws Exception {
		var handler = ServerConfig.HANDLER;
		var configField = ConfigHandler.class.getDeclaredField("config");
		var savedModelField = ConfigHandler.class.getDeclaredField("savedModel");
		var activeField = ServerCore.class.getDeclaredField("ACTIVE_SERVER");
		configField.setAccessible(true);
		savedModelField.setAccessible(true);
		activeField.setAccessible(true);
		Object previousConfig = Objects.requireNonNull(configField.get(handler));
		@Nullable Object previousSavedModel = savedModelField.get(handler);
		@Nullable Object previousServer = activeField.get(null);
		var path = handler.getConfigPath();
		LoggingProfile previousProfile = Diagnostics.profile(DiagnosticSide.SERVER);
		byte @Nullable [] previousBytes = Files.exists(path) ? Files.readAllBytes(path) : null;
		var config = new ServerConfig();
		config.getInventory().getTracking().setDistinguishFaces(true);
		config.getInventory().getTracking().setDistinguishPlayers(true);
		config.getInventory().getTracking().setPeriodTicks(3);
		config.setRateLimit(19);
		config.setEasterEggFrequency(EasterEggFrequency.OFF);
		var player = allocate(Player.class);
		var server = allocate(DedicatedServer.class);
		player.permission = 3;
		try {
			activeField.set(null, null);
			configField.set(handler, config);
			savedModelField.set(handler, null);
			var stale = InventoryConfigValues.defaults().with(Field.TRACKING_PERIOD_TICKS, Value.scalar(7));
			var numeric = wire(new ServerConfigUpdateC2SPacket(Field.TRACKING_PERIOD_TICKS.mask(),
				ChannelMode.AUTO, true, 1000, 5, 23, stale));
			assertFalse(numeric.isCorrupt());
			ServerCore.onServerConfigUpdate(server, player, numeric);
			assertEquals(7, config.getInventory().getTracking().getPeriodTicks());
			assertTrue(config.getInventory().getTracking().isDistinguishFaces());
			assertTrue(config.getInventory().getTracking().isDistinguishPlayers());
			assertEquals(19, config.getRateLimit());
			assertTrue(com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject()
				.getAsJsonObject("inventory").getAsJsonObject("tracking").get("distinguishPlayers").getAsBoolean());

			var faceOnly = wire(new ServerConfigUpdateC2SPacket(Field.TRACKING_DISTINGUISH_FACES.mask(),
				ChannelMode.DISABLED, false, 0, 0, 7, InventoryConfigValues.defaults()));
			player.permission = 2;
			ServerCore.onServerConfigUpdate(server, player, faceOnly);
			assertTrue(config.getInventory().getTracking().isDistinguishFaces());
			player.permission = 3;
			ServerCore.onServerConfigUpdate(server, player, faceOnly);
			assertFalse(config.getInventory().getTracking().isDistinguishFaces());
			assertTrue(config.getInventory().getTracking().isDistinguishPlayers());
			assertEquals(7, config.getInventory().getTracking().getPeriodTicks());
			var authoritative = ServerConfigSnapshot.from(config, true);
			var malicious = new ServerConfigUpdateC2SPacket(Field.TRACKING_DISTINGUISH_PLAYERS.mask()
				| ServerConfigUpdate.RATE_LIMIT, ChannelMode.AUTO, true, 0, 99, 7,
				InventoryConfigValues.defaults().with(Field.TRACKING_DISTINGUISH_PLAYERS, Value.scalar(2)));
			ServerCore.onServerConfigUpdate(server, player, malicious);
			ServerCore.onServerConfigUpdate(server, player, new ServerConfigUpdateC2SPacket(1L << 33,
				ChannelMode.AUTO, true, 0, 99, 7, InventoryConfigValues.defaults()));
			assertEquals(authoritative, ServerConfigSnapshot.from(config, true));
			var deniedProfile = new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE,
				ChannelMode.AUTO, true, 0, 0, 7, InventoryConfigValues.defaults(), false, LoggingProfile.DEBUG);
			player.permission = 2;
			ServerCore.onServerConfigUpdate(server, player, deniedProfile);
			assertEquals(LoggingProfile.NORMAL, config.getLoggingProfile());
			assertEquals(previousProfile, Diagnostics.profile(DiagnosticSide.SERVER));
			player.permission = 3;
			var selectedProfile = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE,
				ChannelMode.AUTO, true, 0, 0, 7, InventoryConfigValues.defaults(), false, LoggingProfile.DEEP));
			ServerCore.onServerConfigUpdate(server, player, selectedProfile);
			assertEquals(LoggingProfile.DEEP, config.getLoggingProfile());
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));
			var unselectedProfile = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.RATE_LIMIT,
				ChannelMode.AUTO, true, 0, 5, 7, InventoryConfigValues.defaults(), false, LoggingProfile.DEBUG));
			ServerCore.onServerConfigUpdate(server, player, unselectedProfile);
			assertEquals(LoggingProfile.DEEP, config.getLoggingProfile());
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));
			@NotNull ServerConfigUpdateC2SPacket invalidMixedProfile = new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE | (1L << 33),
				ChannelMode.AUTO, true, 0, 5, 7, InventoryConfigValues.defaults(), false, LoggingProfile.DEBUG);
			ServerCore.onServerConfigUpdate(server, player, invalidMixedProfile);
			assertEquals(LoggingProfile.DEEP, config.getLoggingProfile());
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));
			assertEquals(EasterEggFrequency.OFF, config.getEasterEggFrequency());
			@NotNull ServerConfigUpdateC2SPacket frequency = wire(new ServerConfigUpdateC2SPacket(
				ServerConfigUpdate.EASTER_EGG_FREQUENCY, ChannelMode.AUTO, true, 0, 0, 7,
				InventoryConfigValues.defaults(), true, LoggingProfile.DEBUG, false, false, EasterEggFrequency.REALLY));
			player.permission = 2;
			ServerCore.onServerConfigUpdate(server, player, frequency);
			assertEquals(EasterEggFrequency.OFF, config.getEasterEggFrequency());
			player.permission = 3;
			ServerCore.onServerConfigUpdate(server, player, frequency);
			assertEquals(EasterEggFrequency.REALLY, config.getEasterEggFrequency());
			assertEquals(LoggingProfile.DEEP, config.getLoggingProfile());
			assertEquals("REALLY", com.google.gson.JsonParser.parseString(Files.readString(path))
				.getAsJsonObject().get("easterEggFrequency").getAsString());
			authoritative = ServerConfigSnapshot.from(config, true);
			var buf = new FriendlyByteBuf(Unpooled.buffer());
			try {
				new ServerConfigSnapshotS2CPacket(17, authoritative).write(buf);
				var snapshot = ServerConfigSnapshotS2CPacket.readSafe(buf);
				assertFalse(snapshot.isCorrupt());
				assertEquals(authoritative, snapshot.snapshot());
				assertEquals(EasterEggFrequency.REALLY, snapshot.snapshot().easterEggFrequency());
				assertFalse(snapshot.inventory().value(Field.TRACKING_DISTINGUISH_FACES).booleanValue());
				assertTrue(snapshot.inventory().value(Field.TRACKING_DISTINGUISH_PLAYERS).booleanValue());
			} finally { buf.release(); }

			var enable = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE
				| ServerConfigUpdate.PREVIEW_MONITOR_ENABLED | ServerConfigUpdate.TRACKING_MONITOR_ENABLED,
				ChannelMode.AUTO, true, 1, 2, 7, InventoryConfigValues.defaults(), true, LoggingProfile.DEBUG, true, true));
			player.permission = 2;
			ServerCore.onServerConfigUpdate(server, player, enable);
			assertFalse(config.isPreviewMonitorEnabled());
			assertFalse(config.isTrackingMonitorEnabled());
			player.permission = 3;
			ServerCore.onServerConfigUpdate(server, player, enable);
			assertTrue(config.isPreviewMonitorEnabled());
			assertTrue(config.isTrackingMonitorEnabled());
			assertEquals(LoggingProfile.DEBUG, config.getLoggingProfile());
			// An unselected NORMAL payload profile must not disable DEBUG authority.
			var previewOnly = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.PREVIEW_MONITOR_ENABLED,
				ChannelMode.AUTO, true, 1, 2, 7, InventoryConfigValues.defaults(), true, LoggingProfile.NORMAL, false, false));
			ServerCore.onServerConfigUpdate(server, player, previewOnly);
			assertFalse(config.isPreviewMonitorEnabled());
			assertTrue(config.isTrackingMonitorEnabled());
			assertEquals(LoggingProfile.DEBUG, config.getLoggingProfile());
			var monitorSnapshot = ServerConfigSnapshot.from(config, true);
			assertTrue(new ServerConfigSnapshotS2CPacket(19, monitorSnapshot).snapshot().trackingMonitorEnabled());
			var downgrade = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE,
				ChannelMode.AUTO, true, 1, 2, 7, InventoryConfigValues.defaults(), true, LoggingProfile.NORMAL, true, true));
			ServerCore.onServerConfigUpdate(server, player, downgrade);
			assertFalse(config.isPreviewMonitorEnabled());
			assertFalse(config.isTrackingMonitorEnabled());
			var reenter = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE,
				ChannelMode.AUTO, true, 1, 2, 7, InventoryConfigValues.defaults(), true, LoggingProfile.DEBUG, true, true));
			ServerCore.onServerConfigUpdate(server, player, reenter);
			assertFalse(config.isPreviewMonitorEnabled());
			assertFalse(config.isTrackingMonitorEnabled());
		} finally {
			configField.set(handler, previousConfig);
			savedModelField.set(handler, previousSavedModel);
			activeField.set(null, previousServer);
			Diagnostics.setProfile(DiagnosticSide.SERVER, previousProfile);
			ServerCore.init();
			if (previousBytes == null) Files.deleteIfExists(path);
			else Files.write(path, previousBytes);
		}
	}

	@Test
	void packetFacingUpdateReportsLazyStageFactsOnlyAtDeepDisclosure() throws Exception {
		var handler = ServerConfig.HANDLER;
		var configField = ConfigHandler.class.getDeclaredField("config");
		var savedModelField = ConfigHandler.class.getDeclaredField("savedModel");
		var activeField = ServerCore.class.getDeclaredField("ACTIVE_SERVER");
		configField.setAccessible(true);
		savedModelField.setAccessible(true);
		activeField.setAccessible(true);
		Object previousConfig = Objects.requireNonNull(configField.get(handler));
		@Nullable Object previousSavedModel = savedModelField.get(handler);
		@Nullable Object previousServer = activeField.get(null);
		var path = handler.getConfigPath();
		LoggingProfile previousProfile = Diagnostics.profile(DiagnosticSide.SERVER);
		byte @Nullable [] previousBytes = Files.exists(path) ? Files.readAllBytes(path) : null;
		var config = new ServerConfig();
		config.setLoggingProfile(LoggingProfile.NORMAL);
		var player = allocate(Player.class);
		var server = allocate(DedicatedServer.class);
		try {
			activeField.set(null, null);
			configField.set(handler, config);
			savedModelField.set(handler, null);
			var rateOnly = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.RATE_LIMIT,
				ChannelMode.AUTO, true, 1000, 5, 7, InventoryConfigValues.defaults()));
			var conflicting = InventoryConfigValues.defaults().with(Field.DISPLAY_BYTE_MULTIPLIER,
				new Value(false, new BigDecimal("32")));
			var invalid = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE
				| ServerConfigUpdate.INVENTORY_DISPLAY_BYTE_MULTIPLIER, ChannelMode.AUTO, true,
				0, 0, 7, conflicting, true, LoggingProfile.DEBUG));

			try (var capture = new IntegrationDiagnosticCapture(Level.DEBUG, LoggingProfile.NORMAL)) {
				player.permission = 2;
				ServerCore.onServerConfigUpdate(server, player, rateOnly);
				assertTrue(updateMessages(capture).isEmpty());

				player.permission = 3;
				ServerCore.onServerConfigUpdate(server, player, invalid);
				ServerCore.onServerConfigUpdate(server, player, rateOnly);
				assertTrue(updateMessages(capture).isEmpty());

				Diagnostics.setProfile(DiagnosticSide.SERVER, LoggingProfile.DEEP);
				config.setLoggingProfile(LoggingProfile.DEEP);
				player.permission = 2;
				ServerCore.onServerConfigUpdate(server, player, rateOnly);
				var denied = updateMessages(capture);
				assertEquals(1, denied.size());
				assertTrue(denied.getFirst().contains("handling=permission-denied"));
				assertTrue(denied.getFirst().contains("mask=" + ServerConfigUpdate.RATE_LIMIT));
				assertTrue(denied.getFirst().contains("trustedPermission=false"));
				assertTrue(denied.getFirst().contains("profileOnly=false"));

				var deniedProfilePacket = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE,
					ChannelMode.AUTO, true, 0, 0, 7, InventoryConfigValues.defaults(), true, LoggingProfile.DEBUG));
				ServerCore.onServerConfigUpdate(server, player, deniedProfilePacket);
				var deniedProfile = updateMessages(capture);
				assertEquals(2, deniedProfile.size());
				assertTrue(deniedProfile.getLast().contains("handling=permission-denied"));
				assertTrue(deniedProfile.getLast().contains("mask=" + ServerConfigUpdate.LOGGING_PROFILE));
				assertTrue(deniedProfile.getLast().contains("trustedPermission=false"));
				assertTrue(deniedProfile.getLast().contains("profileOnly=true"));
				assertEquals(LoggingProfile.DEEP, config.getLoggingProfile());
				assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));

				player.permission = 3;
				ServerCore.onServerConfigUpdate(server, player, invalid);
				var rejected = updateMessages(capture);
				assertEquals(3, rejected.size());
				assertTrue(rejected.getLast().contains("handling=invalid-update"));
				assertTrue(rejected.getLast().contains("mask=" + invalid.changedFields()));
				assertTrue(rejected.getLast().contains("trustedPermission=true"));

				ServerCore.onServerConfigUpdate(server, player, rateOnly);
				var applied = updateMessages(capture);
				assertEquals(5, applied.size());
				assertTrue(applied.get(3).contains("handling=applied-in-memory"));
				assertTrue(applied.get(3).contains("mask=" + ServerConfigUpdate.RATE_LIMIT));
				assertTrue(applied.get(3).contains("profileOnly=false"));
				assertTrue(applied.get(4).contains("handling=persistence-attempted"));
				assertFalse(applied.get(4).contains("persisted"));
				assertFalse(applied.get(4).contains("ACK"));

				var selected = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE,
					ChannelMode.AUTO, true, 0, 0, 7, InventoryConfigValues.defaults(), true, LoggingProfile.DEEP));
				ServerCore.onServerConfigUpdate(server, player, selected);
				var profileOnly = updateMessages(capture);
				assertEquals(7, profileOnly.size());
				assertTrue(profileOnly.get(5).contains("handling=applied-in-memory"));
				assertTrue(profileOnly.get(5).contains("profileOnly=true"));
				assertTrue(profileOnly.get(5).contains("selectedProfile=DEEP"));
				assertTrue(profileOnly.get(6).contains("handling=persistence-attempted"));
				assertEquals(LoggingProfile.DEEP, config.getLoggingProfile());
				assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));

				var downgrade = wire(new ServerConfigUpdateC2SPacket(ServerConfigUpdate.LOGGING_PROFILE,
					ChannelMode.AUTO, true, 0, 0, 7, InventoryConfigValues.defaults(), true, LoggingProfile.NORMAL));
				ServerCore.onServerConfigUpdate(server, player, downgrade);
				assertEquals(7, updateMessages(capture).size());
				assertEquals(LoggingProfile.NORMAL, config.getLoggingProfile());
				assertEquals(LoggingProfile.NORMAL, Diagnostics.profile(DiagnosticSide.SERVER));
			}
		} finally {
			configField.set(handler, previousConfig);
			savedModelField.set(handler, previousSavedModel);
			activeField.set(null, previousServer);
			Diagnostics.setProfile(DiagnosticSide.SERVER, previousProfile);
			ServerCore.init();
			if (previousBytes == null) Files.deleteIfExists(path);
			else Files.write(path, previousBytes);
		}
	}

	private static @Unmodifiable List<String> updateMessages(IntegrationDiagnosticCapture capture) {
		return capture.events().stream()
			.map(event -> event.getMessage().getFormattedMessage())
			.filter(message -> message.contains("site=server-config/update"))
			.toList();
	}

	private static ServerConfigUpdateC2SPacket wire(ServerConfigUpdateC2SPacket packet) {
		var buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			packet.write(buf);
			return ServerConfigUpdateC2SPacket.readSafe(buf);
		} finally { buf.release(); }
	}

	private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
		Class<?> unsafe = Class.forName("sun.misc.Unsafe");
		var field = unsafe.getDeclaredField("theUnsafe");
		field.setAccessible(true);
		return Objects.requireNonNull(type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type)));
	}

	@NotNullByDefault
	static final class Player extends ServerPlayer {
		int permission;
		private Player() { super(null, null, null, null); }
		@Override public boolean hasPermissions(int required) { return permission >= required; }
	}
}
