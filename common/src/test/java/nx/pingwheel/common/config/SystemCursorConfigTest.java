package nx.pingwheel.common.config;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class SystemCursorConfigTest {

	private static final @NotNull String VERSION = "1.0.0-pfi-beta1";

	@Test
	void freshMissingAndNullValuesDefaultSystemCursorOff() {
		assertFalse(ConfigDefaults.Client.SpatialSelector.USE_SYSTEM_CURSOR);
		final @NotNull SpatialSelectorSettings fresh = new SpatialSelectorSettings();
		assertFalse(fresh.isUseSystemCursor());
		assertFalse(fresh.systemCursorActive());
		assertFalse(fresh.snapshot().useSystemCursor());
		assertFalse(fresh.snapshot().systemCursorActive());

		for (@NotNull String json : List.of("{}", "{\"useSystemCursor\":null}")) {
			final @NotNull SpatialSelectorSettings settings = parse(json);
			assertFalse(settings.isUseSystemCursor(), json);
			settings.validate();
			assertFalse(settings.isUseSystemCursor(), json);
			assertFalse(settings.snapshot().useSystemCursor(), json);
			assertFalse(settings.snapshot().systemCursorActive(), json);
			final @NotNull JsonObject serialized = serialize(settings);
			assertFalse(serialized.get("useSystemCursor").getAsBoolean(), json);
		}
	}

	@Test
	void explicitChoiceRoundTripsAndIsRetainedByValidation() {
		final @NotNull SpatialSelectorSettings enabled = parse("{\"useSystemCursor\":true}");
		assertTrue(enabled.isUseSystemCursor());
		enabled.validate();
		assertTrue(enabled.isUseSystemCursor());
		assertTrue(enabled.snapshot().useSystemCursor());
		assertTrue(serialize(enabled).get("useSystemCursor").getAsBoolean());

		final @NotNull SpatialSelectorSettings disabled = parse("{\"useSystemCursor\":false}");
		assertFalse(disabled.isUseSystemCursor());
		assertFalse(disabled.snapshot().useSystemCursor());
	}

	@Test
	void systemCursorActiveRequiresLeftClickOnlyAndEnabledChoice() {
		final @NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		for (@NotNull WheelControlMode mode : WheelControlMode.values()) {
			settings.setWheelControlMode(mode);
			for (boolean enabled : List.of(false, true)) {
				settings.setUseSystemCursor(enabled);
				final boolean expected = mode == WheelControlMode.LEFT_CLICK_ONLY && enabled;
				final @NotNull SpatialSelectorSettings.Snapshot snapshot = settings.snapshot();
				assertEquals(expected, mode.systemCursorActive(enabled), mode + "/" + enabled);
				assertEquals(enabled, snapshot.useSystemCursor(), mode + "/" + enabled);
				assertEquals(expected, snapshot.systemCursorActive(), mode + "/" + enabled);
				assertEquals(expected, settings.systemCursorActive(), mode + "/" + enabled);
				settings.validate();
				assertEquals(enabled, settings.isUseSystemCursor(), mode + "/" + enabled);
				assertEquals(mode, settings.getWheelControlMode(), mode + "/" + enabled);
			}
		}
	}

	@Test
	void snapshotFreezesSystemCursorChoiceAndPreviousConstructorsDefaultItOff() {
		final @NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		settings.setUseSystemCursor(true);
		final @NotNull SpatialSelectorSettings.Snapshot active = settings.snapshot();
		assertTrue(active.useSystemCursor());
		assertTrue(active.systemCursorActive());
		assertTrue(settings.systemCursorActive());

		settings.setUseSystemCursor(false);
		assertTrue(active.useSystemCursor(), "a held snapshot keeps its frozen cursor choice");
		assertTrue(active.systemCursorActive(), "a held snapshot keeps its active system cursor choice");
		assertFalse(settings.systemCursorActive());
		assertFalse(settings.snapshot().useSystemCursor());
		assertFalse(settings.snapshot().systemCursorActive());

		settings.setUseSystemCursor(true);
		settings.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
		final @NotNull SpatialSelectorSettings.Snapshot retained = settings.snapshot();
		assertTrue(retained.useSystemCursor(), "other wheel modes retain the stored cursor choice");
		assertFalse(retained.systemCursorActive());
		assertFalse(settings.systemCursorActive());

		final @NotNull SpatialSelectorSettings.Snapshot previousEight =
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false);
		assertFalse(previousEight.useSystemCursor());
		assertFalse(previousEight.systemCursorActive());

		final @NotNull SpatialSelectorSettings.Snapshot previousSeventeen =
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true,
				false, 25, new BigDecimal("2"), 64, 25, true, true, 100, new BigDecimal("0.475"),
				new BigDecimal("0.825"));
		assertFalse(previousSeventeen.useSystemCursor());
		assertFalse(previousSeventeen.systemCursorActive());

		final @NotNull SpatialSelectorSettings.Snapshot previousTwentySix =
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true,
				false, 25, new BigDecimal("2"), 64, 25, true, true, 100, new BigDecimal("0.475"),
				new BigDecimal("0.825"), new BigDecimal("0.63"), true, true,
				InventoryInteractionMode.FREE, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("100"),
				WheelControlMode.LEFT_CLICK_ONLY, false);
		assertFalse(previousTwentySix.useSystemCursor());
		assertFalse(previousTwentySix.systemCursorActive());

		final @NotNull SpatialSelectorSettings.Snapshot canonicalActive =
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true,
				false, 25, new BigDecimal("2"), 64, 25, true, true, 100, new BigDecimal("0.475"),
				new BigDecimal("0.825"), new BigDecimal("0.63"), true, true,
				InventoryInteractionMode.FREE, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("100"),
				WheelControlMode.LEFT_CLICK_ONLY, false, true);
		assertTrue(canonicalActive.useSystemCursor());
		assertTrue(canonicalActive.systemCursorActive());

		final @NotNull SpatialSelectorSettings.Snapshot canonicalRetained =
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true,
				false, 25, new BigDecimal("2"), 64, 25, true, true, 100, new BigDecimal("0.475"),
				new BigDecimal("0.825"), new BigDecimal("0.63"), true, true,
				InventoryInteractionMode.FREE, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("100"),
				WheelControlMode.PING_KEY_ONLY, false, true);
		assertTrue(canonicalRetained.useSystemCursor());
		assertFalse(canonicalRetained.systemCursorActive());
	}

	@Test
	void explicitChoicePersistsReloadsRetainsOutsideLeftClickOnlyAndResets(
		@TempDir @NotNull Path directory) throws IOException {
		final @NotNull Path path = directory.resolve("pingforit.json");
		final @NotNull String source = "{\"pingforit-version\":\"" + VERSION + "\",\"pingVolume\":37}";
		Files.writeString(path, source, StandardCharsets.UTF_8);
		final @NotNull ConfigHandler<ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		final @NotNull SpatialSelectorSettings selector =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		assertFalse(selector.isUseSystemCursor());
		assertEquals(source, Files.readString(path));
		assertTrue(handler.saveSafely());
		assertEquals(source, Files.readString(path),
			"missing new members do not schedule a same-version rewrite");

		selector.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		selector.setUseSystemCursor(true);
		assertTrue(handler.saveSafely());
		final @NotNull JsonObject saved = spatialSelector(path);
		assertTrue(saved.get("useSystemCursor").getAsBoolean());
		assertEquals(WheelControlMode.LEFT_CLICK_ONLY.name(), saved.get("wheelControlMode").getAsString());

		final @NotNull ConfigHandler<ClientConfig> reloaded =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reloaded.load();
		final @NotNull SpatialSelectorSettings loaded =
			Objects.requireNonNull(reloaded.getConfig().getSpatialSelector());
		assertTrue(loaded.isUseSystemCursor());
		assertTrue(loaded.systemCursorActive());
		assertTrue(loaded.snapshot().systemCursorActive());

		loaded.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		assertTrue(reloaded.saveSafely());
		final @NotNull JsonObject retained = spatialSelector(path);
		assertTrue(retained.get("useSystemCursor").getAsBoolean());
		assertFalse(loaded.snapshot().systemCursorActive());

		final @NotNull ConfigHandler<ClientConfig> retainedReload =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		retainedReload.load();
		final @NotNull SpatialSelectorSettings retainedSelector =
			Objects.requireNonNull(retainedReload.getConfig().getSpatialSelector());
		assertTrue(retainedSelector.isUseSystemCursor());
		assertFalse(retainedSelector.systemCursorActive());
		assertFalse(retainedSelector.snapshot().systemCursorActive());

		retainedReload.resetToDefaults();
		assertFalse(Objects.requireNonNull(retainedReload.getConfig().getSpatialSelector())
			.isUseSystemCursor());
		final @NotNull JsonObject reset = spatialSelector(path);
		assertFalse(reset.get("useSystemCursor").getAsBoolean());

		final @NotNull ConfigHandler<ClientConfig> afterReset =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		afterReset.load();
		assertFalse(Objects.requireNonNull(afterReset.getConfig().getSpatialSelector())
			.isUseSystemCursor());
	}

	private static @NotNull SpatialSelectorSettings parse(@NotNull String json) {
		return Objects.requireNonNull(new Gson().fromJson(json, SpatialSelectorSettings.class), json);
	}

	private static @NotNull JsonObject serialize(@NotNull SpatialSelectorSettings settings) {
		final @NotNull JsonElement tree =
			Objects.requireNonNull(new Gson().toJsonTree(settings), "settings");
		return Objects.requireNonNull(tree.getAsJsonObject(), "settings");
	}

	private static @NotNull JsonObject spatialSelector(@NotNull Path path) throws IOException {
		final @NotNull JsonElement parsed =
			Objects.requireNonNull(JsonParser.parseString(Files.readString(path)), path.toString());
		final @NotNull JsonObject root =
			Objects.requireNonNull(parsed.getAsJsonObject(), path.toString());
		return Objects.requireNonNull(root.getAsJsonObject("spatialSelector"), "spatialSelector");
	}
}
