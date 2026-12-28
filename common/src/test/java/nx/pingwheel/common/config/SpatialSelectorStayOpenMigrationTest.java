package nx.pingwheel.common.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/** Covers the 0.5.2-pfi-beta1 removal of nested inventorySelectionStayOpenEnabled. */
@NotNullByDefault
class SpatialSelectorStayOpenMigrationTest {
	private static final @NotNull String SELECTOR_KEY = "spatialSelector";
	private static final @NotNull String STAY_OPEN_KEY = "inventorySelectionStayOpenEnabled";
	private static final @NotNull String PREVIOUS = "0.5.1-pfi-beta2";
	private static final @NotNull String TARGET = "0.5.2-pfi-beta1";
	private static final @NotNull String AFTER_TARGET = "0.5.2-pfi-beta2";

	@Test
	void rawRemovalCoversValuesSkippedUpgradeNumericCoexistenceAndBoundaries() {
		for (@NotNull String value : List.of("true", "null", "\"false\"", "[1]", "{\"stale\":true}")) {
			@NotNull JsonObject migrated = migrate(
				root("0.5.0-pfi-beta1", "{\"inventorySelectionStayOpenEnabled\":" + value + "}"),
				ClientConfig.class, "0.5.0-pfi-beta1", TARGET);
			assertFalse(selector(migrated).has(STAY_OPEN_KEY), value);
		}
		@NotNull JsonObject source = root("0.5.0-pfi-beta1",
			"{\"deadzone\":18,\"stroke\":50,\"inventorySelectionStayOpenEnabled\":true,"
				+ "\"unknownPreference\":true}");
		source.addProperty(STAY_OPEN_KEY, false);
		source.add("unknownRoot", json("{\"list\":[1,null,\"x\"]}"));
		assertEquals(json("{\"pingforit-version\":\"0.5.2-pfi-beta1\",\"pingVolume\":37,"
			+ "\"inventorySelectionStayOpenEnabled\":false,\"unknownRoot\":{\"list\":[1,null,\"x\"]},"
			+ "\"spatialSelector\":{\"deadzone\":18,\"stroke\":42,\"unknownPreference\":true}}"),
			migrate(source, ClientConfig.class, "0.5.0-pfi-beta1", TARGET),
			"skipped upgrade keeps numeric coexistence, siblings and root namesake");
		assertTrue(selector(source).has(STAY_OPEN_KEY), "source is not mutated");

		for (@NotNull String running : List.of("0.5.1-pfi-beta1", PREVIOUS)) {
			assertTrue(selector(migrate(root("0.4.2-pfi-beta1", "{\"inventorySelectionStayOpenEnabled\":true}"),
				ClientConfig.class, "0.4.2-pfi-beta1", running)).has(STAY_OPEN_KEY), running);
		}
		for (@NotNull String version : List.of(TARGET, "0.5.2-pfi-beta1a", AFTER_TARGET)) {
			assertTrue(selector(migrate(root(version, "{\"inventorySelectionStayOpenEnabled\":true}"),
				ClientConfig.class, version, AFTER_TARGET)).has(STAY_OPEN_KEY), version);
		}
		assertTrue(selector(migrate(root("0.4.2-pfi-beta1", "{\"inventorySelectionStayOpenEnabled\":true}"),
			ServerConfig.class, "0.4.2-pfi-beta1", TARGET)).has(STAY_OPEN_KEY),
			"server type is not a client migration input");
	}

	@Test
	void missingOrNonObjectSelectorsAreNotCreatedOrRepaired() {
		for (@NotNull String form : List.of("null", "[]", "\"selector\"", "7", "{}")) {
			@NotNull JsonObject source = json("{\"pingforit-version\":\"" + PREVIOUS + "\","
				+ "\"spatialSelector\":" + form + "}");
			@NotNull JsonObject migrated = migrate(source, ClientConfig.class, PREVIOUS, TARGET);
			assertEquals(source.get(SELECTOR_KEY), migrated.get(SELECTOR_KEY), "must not replace " + form);
		}
		@NotNull JsonObject absent = json("{\"pingforit-version\":\"" + PREVIOUS + "\"}");
		assertFalse(migrate(absent, ClientConfig.class, PREVIOUS, TARGET).has(SELECTOR_KEY),
			"must not create a selector");
	}

	@Test
	void handlerWritebackRemovesMemberAndPreservesExplicitWheelModeUnknownSiblingAndRootNamesake(
		@TempDir @NotNull Path directory) throws IOException {
		@NotNull Path path = directory.resolve("client.json");
		Files.writeString(path, """
			{"pingforit-version":"0.5.1-pfi-beta2",
			 "inventorySelectionStayOpenEnabled":"keep-root",
			 "spatialSelector":{"wheelControlMode":"LEFT_CLICK_ONLY","inventorySelectionStayOpenEnabled":true,
			  "unknownPreference":{"enabled":true}}}
			""", StandardCharsets.UTF_8);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, TARGET);
		handler.load();

		@NotNull JsonObject persisted = json(Files.readString(path, StandardCharsets.UTF_8));
		assertEquals(TARGET, persisted.get(ConfigVersionUpdater.VERSION_KEY).getAsString());
		assertEquals("keep-root", persisted.get(STAY_OPEN_KEY).getAsString());
		@NotNull JsonObject selector = selector(persisted);
		assertFalse(selector.has(STAY_OPEN_KEY));
		assertEquals("LEFT_CLICK_ONLY", selector.get("wheelControlMode").getAsString());
		assertEquals(json("{\"enabled\":true}"), selector.get("unknownPreference"));
		byte @NotNull @Unmodifiable [] migratedBytes = Files.readAllBytes(path);

		@NotNull ConfigHandler<@NotNull ClientConfig> reloaded =
			new ConfigHandler<>(ClientConfig.class, path, TARGET);
		reloaded.load();
		assertEquals(WheelControlMode.LEFT_CLICK_ONLY,
			reloaded.getConfig().getSpatialSelector().getWheelControlMode());
		assertArrayEquals(migratedBytes, Files.readAllBytes(path), "unchanged on reload");
	}

	private static @NotNull JsonObject migrate(
		@NotNull JsonObject source, @NotNull Class<? extends IConfig> type,
		@NotNull String oldVersion, @NotNull String runningVersion) {
		return ConfigVersionUpdater.update(source, type,
			PingForItVersion.parse(oldVersion), PingForItVersion.parse(runningVersion)).root();
	}

	private static @NotNull JsonObject root(@NotNull String version, @NotNull String selectorJson) {
		return json("{\"pingforit-version\":\"" + version + "\",\"pingVolume\":37,\"spatialSelector\":"
			+ selectorJson + "}");
	}

	private static @NotNull JsonObject selector(@NotNull JsonObject root) {
		return Objects.requireNonNull(root.getAsJsonObject(SELECTOR_KEY));
	}

	private static @NotNull JsonObject json(@NotNull String value) {
		return JsonParser.parseString(value).getAsJsonObject();
	}
}
