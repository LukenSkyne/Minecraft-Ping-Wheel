package nx.pingwheel.common.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class WheelControlModeConfigTest {
	private static final @NotNull String VERSION = "1.0.0-pfi-beta1";
	private static final @NotNull String CONFLICT_MODE = "{\"pingforit-version\":\"" + VERSION
		+ "\",\"spatialSelector\":{\"wheelControlMode\":\"LEFT_CLICK_ONLY\","
		+ "\"inventoryInteractionMode\":\"FULL_MAPPING\"}}";

	@Test
	void modeCapabilitiesAndEffectiveHoverPermissionMatchTheConfirmedMatrix() {
		assertFalse(WheelControlMode.PING_KEY_ONLY.usesWheelClick());
		assertTrue(WheelControlMode.PING_KEY_AND_LEFT_CLICK.usesWheelClick());
		assertTrue(WheelControlMode.LEFT_CLICK_ONLY.usesWheelClick());

		assertTrue(WheelControlMode.PING_KEY_ONLY.hoverAllowed(false));
		assertTrue(WheelControlMode.PING_KEY_ONLY.hoverAllowed(true));
		assertTrue(WheelControlMode.PING_KEY_AND_LEFT_CLICK.hoverAllowed(true));
		assertFalse(WheelControlMode.PING_KEY_AND_LEFT_CLICK.hoverAllowed(false));
		assertFalse(WheelControlMode.LEFT_CLICK_ONLY.hoverAllowed(true));
		assertFalse(WheelControlMode.LEFT_CLICK_ONLY.hoverAllowed(false));
	}

	@Test
	void freshMissingNullAndUnknownValuesFallBackToPingOnlyWithHoverAllowed() {
		@NotNull SpatialSelectorSettings fresh = new SpatialSelectorSettings();
		assertEquals(WheelControlMode.PING_KEY_ONLY, fresh.getWheelControlMode());
		assertTrue(fresh.isSubmenuHoverEnabled());
		SpatialSelectorSettings.@NotNull Snapshot freshSnapshot = fresh.snapshot();
		assertEquals(WheelControlMode.PING_KEY_ONLY, freshSnapshot.wheelControlMode());
		assertTrue(freshSnapshot.submenuHoverEnabled());
		assertTrue(freshSnapshot.hoverAllowed());

		for (@NotNull String json : List.of(
			"{}",
			"{\"wheelControlMode\":null,\"submenuHoverEnabled\":null}",
			"{\"wheelControlMode\":\"unknown\"}")) {
			@NotNull SpatialSelectorSettings settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			assertEquals(WheelControlMode.PING_KEY_ONLY, settings.getWheelControlMode(), json);
			assertTrue(settings.isSubmenuHoverEnabled(), json);
			SpatialSelectorSettings.@NotNull Snapshot snapshot = settings.snapshot();
			assertEquals(WheelControlMode.PING_KEY_ONLY, snapshot.wheelControlMode(), json);
			assertTrue(snapshot.submenuHoverEnabled(), json);
			assertTrue(snapshot.hoverAllowed(), json);

			settings.validate();
			assertEquals(WheelControlMode.PING_KEY_ONLY, settings.getWheelControlMode(), json);
			assertTrue(settings.isSubmenuHoverEnabled(), json);
			@NotNull JsonObject serialized = new Gson().toJsonTree(settings).getAsJsonObject();
			assertEquals(WheelControlMode.PING_KEY_ONLY.name(),
				serialized.get("wheelControlMode").getAsString(), json);
			assertTrue(serialized.get("submenuHoverEnabled").getAsBoolean(), json);
		}
	}

	@Test
	void explicitModeAndMixedHoverPersistRoundTripAndResetTogether(@TempDir Path directory) throws IOException {
		Path path = directory.resolve("client.json");
		String source = "{\"pingforit-version\":\"" + VERSION + "\",\"pingVolume\":37}";
		Files.writeString(path, source, StandardCharsets.UTF_8);
		@NotNull ConfigHandler<ClientConfig> handler = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		@NotNull SpatialSelectorSettings loaded = Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		assertEquals(WheelControlMode.PING_KEY_ONLY, loaded.getWheelControlMode());
		assertTrue(loaded.isSubmenuHoverEnabled());
		assertEquals(source, Files.readString(path));
		assertTrue(handler.saveSafely());
		assertEquals(source, Files.readString(path),
			"missing new members do not schedule a same-version rewrite");

		loaded.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		loaded.setSubmenuHoverEnabled(false);
		assertTrue(handler.saveSafely());
		@NotNull JsonObject saved = JsonParser.parseString(Files.readString(path)).getAsJsonObject()
			.getAsJsonObject("spatialSelector");
		assertEquals(WheelControlMode.PING_KEY_AND_LEFT_CLICK.name(),
			saved.get("wheelControlMode").getAsString());
		assertFalse(saved.get("submenuHoverEnabled").getAsBoolean());
		assertEquals(InventoryInteractionMode.FREE.name(), saved.get("inventoryInteractionMode").getAsString());
		byte @NotNull [] savedBytes = Files.readAllBytes(path);

		@NotNull ConfigHandler<ClientConfig> reloaded = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reloaded.load();
		SpatialSelectorSettings.@NotNull Snapshot reloadedSnapshot =
			Objects.requireNonNull(reloaded.getConfig().getSpatialSelector()).snapshot();
		assertEquals(WheelControlMode.PING_KEY_AND_LEFT_CLICK, reloadedSnapshot.wheelControlMode());
		assertFalse(reloadedSnapshot.submenuHoverEnabled());
		assertFalse(reloadedSnapshot.hoverAllowed());
		assertEquals(InventoryInteractionMode.FREE, reloadedSnapshot.inventoryInteractionMode());
		assertEquals(new String(savedBytes, StandardCharsets.UTF_8), Files.readString(path));

		@NotNull SpatialSelectorSettings live =
			Objects.requireNonNull(reloaded.getConfig().getSpatialSelector());
		live.setSubmenuHoverEnabled(true);
		assertTrue(reloaded.saveSafely());
		@NotNull ConfigHandler<ClientConfig> reenabled = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reenabled.load();
		SpatialSelectorSettings.@NotNull Snapshot reenabledSnapshot =
			Objects.requireNonNull(reenabled.getConfig().getSpatialSelector()).snapshot();
		assertEquals(WheelControlMode.PING_KEY_AND_LEFT_CLICK, reenabledSnapshot.wheelControlMode());
		assertTrue(reenabledSnapshot.submenuHoverEnabled());
		assertTrue(reenabledSnapshot.hoverAllowed());

		reenabled.resetToDefaults();
		@NotNull SpatialSelectorSettings reset =
			Objects.requireNonNull(reenabled.getConfig().getSpatialSelector());
		assertEquals(WheelControlMode.PING_KEY_ONLY, reset.getWheelControlMode());
		assertTrue(reset.isSubmenuHoverEnabled());
		assertEquals(InventoryInteractionMode.FREE, reset.getInventoryInteractionMode());
		assertTrue(reset.snapshot().hoverAllowed());
		@NotNull JsonObject persistedReset = JsonParser.parseString(Files.readString(path)).getAsJsonObject()
			.getAsJsonObject("spatialSelector");
		assertEquals(WheelControlMode.PING_KEY_ONLY.name(),
			persistedReset.get("wheelControlMode").getAsString());
		assertTrue(persistedReset.get("submenuHoverEnabled").getAsBoolean());
		assertEquals(InventoryInteractionMode.FREE.name(),
			persistedReset.get("inventoryInteractionMode").getAsString());

		@NotNull ConfigHandler<ClientConfig> afterReset = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		afterReset.load();
		SpatialSelectorSettings.@NotNull Snapshot resetSnapshot =
			Objects.requireNonNull(afterReset.getConfig().getSpatialSelector()).snapshot();
		assertEquals(WheelControlMode.PING_KEY_ONLY, resetSnapshot.wheelControlMode());
		assertTrue(resetSnapshot.submenuHoverEnabled());
		assertTrue(resetSnapshot.hoverAllowed());
	}

	@Test
	void leavingPingOnlyPermanentlyForcesInventoryFreeAndUnknownFallsBackSafely() {
		@NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		assertEquals(InventoryInteractionMode.FULL_MAPPING, settings.getInventoryInteractionMode());
		assertEquals(InventoryInteractionMode.FULL_MAPPING,
			settings.snapshot().inventoryInteractionMode());

		settings.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode());
		assertEquals(InventoryInteractionMode.FREE, settings.snapshot().inventoryInteractionMode());
		settings.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
		assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode(),
			"returning to Ping-only does not restore Full Mapping");

		for (@NotNull WheelControlMode leftClickMode : List.of(
			WheelControlMode.PING_KEY_AND_LEFT_CLICK, WheelControlMode.LEFT_CLICK_ONLY)) {
			settings.setWheelControlMode(leftClickMode);
			settings.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
			assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode(),
				leftClickMode.name());
			assertEquals(InventoryInteractionMode.FREE, settings.snapshot().inventoryInteractionMode(),
				leftClickMode.name());
		}

		@NotNull SpatialSelectorSettings unknownMode = new Gson().fromJson(
			"{\"wheelControlMode\":\"unknown\",\"inventoryInteractionMode\":\"FULL_MAPPING\"}",
			SpatialSelectorSettings.class);
		assertEquals(WheelControlMode.PING_KEY_ONLY, unknownMode.getWheelControlMode());
		assertEquals(InventoryInteractionMode.FULL_MAPPING, unknownMode.getInventoryInteractionMode());
		unknownMode.validate();
		assertEquals(WheelControlMode.PING_KEY_ONLY, unknownMode.getWheelControlMode());
		assertEquals(InventoryInteractionMode.FULL_MAPPING, unknownMode.getInventoryInteractionMode());
		assertEquals(InventoryInteractionMode.FULL_MAPPING,
			unknownMode.snapshot().inventoryInteractionMode());

		settings.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
		settings.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		settings.setWheelControlMode(null);
		assertEquals(WheelControlMode.PING_KEY_ONLY, settings.getWheelControlMode());
		assertEquals(InventoryInteractionMode.FULL_MAPPING, settings.getInventoryInteractionMode());
	}

	@Test
	void rawLeftClickConflictValidatesAndSnapshotsAsFreeConsistently() {
		for (@NotNull WheelControlMode mode : List.of(
			WheelControlMode.PING_KEY_AND_LEFT_CLICK, WheelControlMode.LEFT_CLICK_ONLY)) {
			@NotNull String json = "{\"wheelControlMode\":\"" + mode.name()
				+ "\",\"inventoryInteractionMode\":\"FULL_MAPPING\"}";
			@NotNull SpatialSelectorSettings settings = new Gson().fromJson(json,
				SpatialSelectorSettings.class);
			assertEquals(mode, settings.getWheelControlMode());
			assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode());
			SpatialSelectorSettings.@NotNull Snapshot frozen = settings.snapshot();
			assertEquals(mode, frozen.wheelControlMode());
			assertEquals(InventoryInteractionMode.FREE, frozen.inventoryInteractionMode());
			settings.validate();
			assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode());
			assertEquals(frozen, settings.snapshot());
			@NotNull JsonObject serialized = new Gson().toJsonTree(settings).getAsJsonObject();
			assertEquals(InventoryInteractionMode.FREE.name(),
				serialized.get("inventoryInteractionMode").getAsString());
		}
	}

	@Test
	void snapshotFreezesModeHoverToggleAndEffectiveHoverPermission() {
		@NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		settings.setSubmenuHoverEnabled(false);
		SpatialSelectorSettings.@NotNull Snapshot frozen = settings.snapshot();
		assertEquals(WheelControlMode.PING_KEY_AND_LEFT_CLICK, frozen.wheelControlMode());
		assertFalse(frozen.submenuHoverEnabled());
		assertFalse(frozen.hoverAllowed());

		settings.setSubmenuHoverEnabled(true);
		settings.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
		settings.setGestureAwarenessEnabled(true);
		assertEquals(WheelControlMode.PING_KEY_AND_LEFT_CLICK, frozen.wheelControlMode());
		assertFalse(frozen.submenuHoverEnabled());
		assertFalse(frozen.hoverAllowed());
		assertTrue(settings.snapshot().hoverAllowed());
		assertTrue(settings.snapshot().gestureAwarenessEnabled(),
			"gesture awareness remains the stored value across mode changes");

		settings.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		assertFalse(settings.snapshot().hoverAllowed());
		assertTrue(settings.snapshot().gestureAwarenessEnabled());
	}

	@ParameterizedTest
	@CsvSource({
		"LEFT_CLICK_ONLY, FULL_MAPPING, LEFT_CLICK_ONLY",
		"LEFT_CLICK_ONLY, full_mapping, LEFT_CLICK_ONLY",
		"left_click_only, FULL_MAPPING, LEFT_CLICK_ONLY",
		"left_click_only, full_mapping, LEFT_CLICK_ONLY",
		"PING_KEY_AND_LEFT_CLICK, FULL_MAPPING, PING_KEY_AND_LEFT_CLICK",
		"PING_KEY_AND_LEFT_CLICK, full_mapping, PING_KEY_AND_LEFT_CLICK",
		"ping_key_and_left_click, FULL_MAPPING, PING_KEY_AND_LEFT_CLICK",
		"ping_key_and_left_click, full_mapping, PING_KEY_AND_LEFT_CLICK"
	})
	void sameVersionExplicitFullMappingConflictIsCleanedWithGuardedWriteback(
		@NotNull String rawMode, @NotNull String rawInventory, @NotNull WheelControlMode mode,
		@TempDir @NotNull Path directory) throws IOException {
		@NotNull Path path = directory.resolve(rawMode + "-" + rawInventory + ".json");
		@NotNull String source = "{\"pingforit-version\":\"" + VERSION + "\",\"wheelOpacity\":88,"
			+ "\"unknownTop\":{\"nested\":null},\"spatialSelector\":{\"wheelControlMode\":\""
			+ rawMode + "\",\"submenuHoverEnabled\":false,"
			+ "\"inventoryInteractionMode\":\"" + rawInventory + "\",\"unknown\":\"retained\"}}";
		Files.writeString(path, source, StandardCharsets.UTF_8);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();

		@NotNull SpatialSelectorSettings loaded =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		assertEquals(mode, loaded.getWheelControlMode());
		assertEquals(InventoryInteractionMode.FREE, loaded.getInventoryInteractionMode());
		@NotNull JsonObject saved = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
		@NotNull JsonObject selector = saved.getAsJsonObject("spatialSelector");
		assertEquals(mode.name(), selector.get("wheelControlMode").getAsString());
		assertEquals(InventoryInteractionMode.FREE.name(),
			selector.get("inventoryInteractionMode").getAsString());
		assertFalse(selector.get("submenuHoverEnabled").getAsBoolean());
		assertEquals("retained", selector.get("unknown").getAsString());
		assertTrue(saved.getAsJsonObject("unknownTop").get("nested").isJsonNull());
		assertEquals(88, saved.get("wheelOpacity").getAsInt());

		@NotNull String normalized = Files.readString(path);
		assertTrue(handler.saveSafely());
		assertEquals(normalized, Files.readString(path), "a repeated save is a no-op");
	}

	@Test
	void sameVersionFilesWithoutAnExplicitFullMappingConflictAreNotRewritten(@TempDir Path directory)
		throws IOException {
		@NotNull List<@NotNull String> selectors = List.of(
			"{\"wheelControlMode\":\"PING_KEY_ONLY\",\"inventoryInteractionMode\":\"FULL_MAPPING\"}",
			"{\"wheelControlMode\":\"LEFT_CLICK_ONLY\",\"inventoryInteractionMode\":\"FREE\"}",
			"{\"wheelControlMode\":\"LEFT_CLICK_ONLY\"}",
			"{\"wheelControlMode\":\"ping_key_only\",\"inventoryInteractionMode\":\"FULL_MAPPING\"}",
			"{\"wheelControlMode\":\"left_click_only\",\"inventoryInteractionMode\":\"FREE\"}",
			"{\"wheelControlMode\":\"left_click_only\"}",
			"{\"wheelControlMode\":\"Left_Click_Only\",\"inventoryInteractionMode\":\"FULL_MAPPING\"}",
			"{\"wheelControlMode\":\"LEFT_CLICK_ONLY\",\"inventoryInteractionMode\":\"free\"}",
			"{\"wheelControlMode\":\"LEFT_CLICK_ONLY\",\"inventoryInteractionMode\":\"Full_Mapping\"}",
			"{\"wheelControlMode\":\"unknown\",\"inventoryInteractionMode\":\"FULL_MAPPING\"}",
			"{\"inventoryInteractionMode\":\"FULL_MAPPING\"}");
		int index = 0;
		for (@NotNull String selector : selectors) {
			Path path = directory.resolve("unchanged-" + index++ + ".json");
			String source = "{\"pingforit-version\":\"" + VERSION
				+ "\",\"pingVolume\":37,\"spatialSelector\":" + selector + "}";
			Files.writeString(path, source, StandardCharsets.UTF_8);
			@NotNull ConfigHandler<ClientConfig> handler = new ConfigHandler<>(ClientConfig.class, path, VERSION);
			handler.load();
			assertEquals(source, Files.readString(path), selector);
			assertTrue(handler.saveSafely());
			assertEquals(source, Files.readString(path), selector);
		}
	}

	@Test
	void failedConflictCleanupStaysPendingAndKeepsFutureVersionProtection(@TempDir Path directory)
		throws IOException {
		Path path = directory.resolve("client.json");
		Files.writeString(path, CONFLICT_MODE, StandardCharsets.UTF_8);
		@NotNull ConfigHandler<ClientConfig> handler = new ConfigHandler<>(ClientConfig.class, path,
			(source, backup, bytes) -> Files.write(backup, bytes), VERSION,
			(target, serialized) -> {
				throw new IOException("write denied");
			});
		handler.load();
		assertEquals(WheelControlMode.LEFT_CLICK_ONLY,
			Objects.requireNonNull(handler.getConfig().getSpatialSelector()).getWheelControlMode());
		assertEquals(InventoryInteractionMode.FREE,
			handler.getConfig().getSpatialSelector().getInventoryInteractionMode());
		assertEquals(CONFLICT_MODE, Files.readString(path));

		@NotNull String future = CONFLICT_MODE.replace(VERSION, "99.0.0-pfi-beta1");
		Files.writeString(path, future, StandardCharsets.UTF_8);
		assertFalse(handler.saveSafely());
		handler.resetToDefaults();
		assertEquals(future, Files.readString(path));
		assertEquals(WheelControlMode.PING_KEY_ONLY,
			Objects.requireNonNull(handler.getConfig().getSpatialSelector()).getWheelControlMode());
	}
}
