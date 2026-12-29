package nx.pingwheel.common.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class EasterEggConfigPersistenceTest {
	private static final @NotNull String VERSION = "1.0.0-pfi-beta1";

	private static @NotNull JsonObject readJson(@NotNull Path path) throws IOException {
		return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
	}

	@ParameterizedTest
	@ValueSource(strings = {"", ",\"easterEggFrequency\":null", ",\"easterEggFrequency\":\"unknown\""})
	void serverMissingNullOrUnknownFrequencyUsesDefaultWithoutSameVersionRewrite(
		@NotNull String member, @TempDir @NotNull Path directory) throws IOException {
		@NotNull Path path = directory.resolve("server.json");
		byte @NotNull @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
			+ "\",\"rateLimit\":17,\"syncDuration\":23,\"unknown\":{\"retained\":true}" + member + "}\n")
			.getBytes(StandardCharsets.UTF_8);
		Files.write(path, original);
		@NotNull ConfigHandler<@NotNull ServerConfig> handler =
			new ConfigHandler<>(ServerConfig.class, path, VERSION);
		handler.load();

		assertEquals(EasterEggFrequency.SELDOM, handler.getConfig().getEasterEggFrequency());
		assertEquals(17, handler.getConfig().getRateLimit());
		assertEquals(23, handler.getConfig().getSyncDuration());
		assertArrayEquals(original, Files.readAllBytes(path));
		assertTrue(handler.saveSafely());
		assertArrayEquals(original, Files.readAllBytes(path));
	}

	@Test
	void serverFrequencyGetterDefaultsMissingNullAndUnknownBeforeValidation() {
		for (@NotNull String json : List.of("{}", "{\"easterEggFrequency\":null}",
			"{\"easterEggFrequency\":\"unknown\"}")) {
			@NotNull ServerConfig config =
				Objects.requireNonNull(new Gson().fromJson(json, ServerConfig.class));
			assertEquals(EasterEggFrequency.SELDOM, config.getEasterEggFrequency());
			config.validate();
			@NotNull JsonObject persisted = new Gson().toJsonTree(config).getAsJsonObject();
			assertEquals("SELDOM", persisted.get("easterEggFrequency").getAsString());
		}
		@NotNull ServerConfig config = new ServerConfig();
		config.setEasterEggFrequency(EasterEggFrequency.REALLY);
		config.setEasterEggFrequency(null);
		assertEquals(EasterEggFrequency.SELDOM, config.getEasterEggFrequency());
	}

	@Test
	void serverFrequencyValuesPersistCanonicallyAndReload(@TempDir @NotNull Path directory) throws IOException {
		for (@NotNull EasterEggFrequency frequency : EasterEggFrequency.values()) {
			@NotNull Path path = directory.resolve(frequency.name() + ".json");
			@NotNull ConfigHandler<@NotNull ServerConfig> handler =
				new ConfigHandler<>(ServerConfig.class, path, VERSION);
			handler.load();
			handler.getConfig().setEasterEggFrequency(frequency);
			assertTrue(handler.saveSafely());

			@NotNull JsonObject persisted = readJson(path);
			assertEquals(frequency.name(), persisted.get("easterEggFrequency").getAsString());
			assertFalse(persisted.has("showEasterEggs"), "client display preference is not a server key");
			@NotNull ConfigHandler<@NotNull ServerConfig> reloaded =
				new ConfigHandler<>(ServerConfig.class, path, VERSION);
			reloaded.load();
			assertEquals(frequency, reloaded.getConfig().getEasterEggFrequency());
		}
	}

	@Test
	void serverFrequencyRemainsIndependentOfLoggingProfileAndSnapshotProjection() {
		@NotNull ServerConfig config = new ServerConfig();
		config.setEasterEggFrequency(EasterEggFrequency.REALLY);
		for (@NotNull LoggingProfile profile : LoggingProfile.values()) {
			config.setLoggingProfile(profile);
			config.setPreviewMonitorEnabled(true);
			config.setTrackingMonitorEnabled(true);
			config.validate();

			assertEquals(EasterEggFrequency.REALLY, config.getEasterEggFrequency());
			@NotNull ServerConfigSnapshot snapshot = ServerConfigSnapshot.from(config, true);
			assertEquals(EasterEggFrequency.REALLY, snapshot.easterEggFrequency());
			assertEquals(profile, snapshot.loggingProfile());
			assertEquals(profile == LoggingProfile.DEBUG, snapshot.previewMonitorEnabled());
			assertEquals(profile == LoggingProfile.DEBUG, snapshot.trackingMonitorEnabled());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"", ",\"showEasterEggs\":null"})
	void clientMissingOrNullShowEasterEggsUsesEnabledDefaultWithoutSameVersionRewrite(
		@NotNull String member, @TempDir @NotNull Path directory) throws IOException {
		@NotNull Path path = directory.resolve("client.json");
		byte @NotNull @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
			+ "\",\"pingVolume\":37,\"unknown\":{\"retained\":true}" + member + "}\n")
			.getBytes(StandardCharsets.UTF_8);
		Files.write(path, original);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();

		assertTrue(handler.getConfig().isShowEasterEggs());
		assertEquals(37, handler.getConfig().getPingVolume());
		assertArrayEquals(original, Files.readAllBytes(path));
		assertTrue(handler.saveSafely());
		assertArrayEquals(original, Files.readAllBytes(path));
	}

	@Test
	void clientShowEasterEggsIsLocalAndRoundTrips(@TempDir @NotNull Path directory) throws IOException {
		@NotNull Path path = directory.resolve("client-show-eggs.json");
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();

		handler.getConfig().setShowEasterEggs(false);
		assertTrue(handler.saveSafely());
		@NotNull JsonObject persisted = readJson(path);
		assertFalse(persisted.get("showEasterEggs").getAsBoolean());
		assertFalse(persisted.has("easterEggFrequency"), "server frequency is not a client-local key");

		@NotNull ConfigHandler<@NotNull ClientConfig> reloaded =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reloaded.load();
		assertFalse(reloaded.getConfig().isShowEasterEggs());
		reloaded.getConfig().setShowEasterEggs(true);
		assertTrue(reloaded.saveSafely());
		assertTrue(readJson(path).get("showEasterEggs").getAsBoolean());
	}

	@Test
	void resetRestoresFrequencyAndShowEasterEggsDefaults(@TempDir @NotNull Path directory) throws IOException {
		@NotNull Path serverPath = directory.resolve("server-reset.json");
		@NotNull ConfigHandler<@NotNull ServerConfig> server =
			new ConfigHandler<>(ServerConfig.class, serverPath, VERSION);
		server.load();
		server.getConfig().setEasterEggFrequency(EasterEggFrequency.REALLY);
		assertTrue(server.saveSafely());
		server.resetToDefaults();
		assertEquals(EasterEggFrequency.SELDOM, server.getConfig().getEasterEggFrequency());
		assertEquals("SELDOM", readJson(serverPath).get("easterEggFrequency").getAsString());

		@NotNull Path clientPath = directory.resolve("client-reset.json");
		@NotNull ConfigHandler<@NotNull ClientConfig> client =
			new ConfigHandler<>(ClientConfig.class, clientPath, VERSION);
		client.load();
		client.getConfig().setShowEasterEggs(false);
		assertTrue(client.saveSafely());
		client.resetToDefaults();
		assertTrue(client.getConfig().isShowEasterEggs());
		assertTrue(readJson(clientPath).get("showEasterEggs").getAsBoolean());
	}
}
