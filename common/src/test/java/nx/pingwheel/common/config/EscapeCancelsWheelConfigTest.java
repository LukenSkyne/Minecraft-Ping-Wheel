package nx.pingwheel.common.config;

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
class EscapeCancelsWheelConfigTest {

	private static final @NotNull String VERSION = "1.0.0-pfi-beta1";

	@Test
	void freshDefaultsOnAndCapturedSnapshotFreezesTheChoice() {
		final @NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		assertTrue(settings.isEscapeCancelsWheel());
		assertTrue(settings.snapshot().escapeCancelsWheel());

		settings.setEscapeCancelsWheel(false);
		final SpatialSelectorSettings.@NotNull Snapshot held = settings.snapshot();
		assertFalse(held.escapeCancelsWheel());

		settings.setEscapeCancelsWheel(true);
		assertFalse(held.escapeCancelsWheel(), "a held snapshot keeps its frozen Escape cancellation choice");
		assertTrue(settings.snapshot().escapeCancelsWheel());
	}

	@Test
	void previousSnapshotConstructorSignatureDefaultsEscapeCancellationOn() {
		final SpatialSelectorSettings.@NotNull Snapshot previous =
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true,
				false, 25, new BigDecimal("2"), 64, 25, true, true, 100, new BigDecimal("0.475"),
				new BigDecimal("0.825"), new BigDecimal("0.63"), true, true,
				InventoryInteractionMode.FREE, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("100"),
				WheelControlMode.LEFT_CLICK_ONLY, false, true);
		assertTrue(previous.escapeCancelsWheel());
	}

	@Test
	void sameVersionOldFilesWithoutTheMemberDefaultOnAndAreNotRewritten(
		@TempDir @NotNull Path directory) throws IOException {
		int index = 0;
		for (final @NotNull String selector : List.of("", ",\"spatialSelector\":null",
			",\"spatialSelector\":{\"useSystemCursor\":true}", ",\"spatialSelector\":{\"escapeCancelsWheel\":null}")) {
			final @NotNull Path path = directory.resolve("old-" + index++ + ".json");
			final @NotNull String source = "{\"pingforit-version\":\"" + VERSION
				+ "\",\"pingVolume\":37" + selector + "}";
			Files.writeString(path, source, StandardCharsets.UTF_8);
			final @NotNull ConfigHandler<ClientConfig> handler =
				new ConfigHandler<>(ClientConfig.class, path, VERSION);
			handler.load();
			final @NotNull SpatialSelectorSettings loaded =
				Objects.requireNonNull(handler.getConfig().getSpatialSelector());
			assertTrue(loaded.isEscapeCancelsWheel(), selector);
			assertTrue(loaded.snapshot().escapeCancelsWheel(), selector);
			assertEquals(source, Files.readString(path), selector);
			assertTrue(handler.saveSafely());
			assertEquals(source, Files.readString(path), selector);
		}
	}

	@Test
	void explicitDisabledChoicePersistsReloadsAndResetsToEnabledDefault(
		@TempDir @NotNull Path directory) throws IOException {
		final @NotNull Path path = directory.resolve("pingforit.json");
		final @NotNull ConfigHandler<ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		final @NotNull SpatialSelectorSettings loaded =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		assertTrue(loaded.isEscapeCancelsWheel());

		loaded.setEscapeCancelsWheel(false);
		assertTrue(handler.saveSafely());
		assertFalse(spatialSelector(path).get("escapeCancelsWheel").getAsBoolean());

		final @NotNull ConfigHandler<ClientConfig> reloaded =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reloaded.load();
		final @NotNull SpatialSelectorSettings reloadedSelector =
			Objects.requireNonNull(reloaded.getConfig().getSpatialSelector());
		assertFalse(reloadedSelector.isEscapeCancelsWheel());
		assertFalse(reloadedSelector.snapshot().escapeCancelsWheel());

		reloaded.resetToDefaults();
		final @NotNull SpatialSelectorSettings reset =
			Objects.requireNonNull(reloaded.getConfig().getSpatialSelector());
		assertTrue(reset.isEscapeCancelsWheel());
		assertTrue(reset.snapshot().escapeCancelsWheel());
		assertTrue(spatialSelector(path).get("escapeCancelsWheel").getAsBoolean());

		final @NotNull ConfigHandler<ClientConfig> afterReset =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		afterReset.load();
		assertTrue(Objects.requireNonNull(afterReset.getConfig().getSpatialSelector()).isEscapeCancelsWheel());
	}

	private static @NotNull JsonObject spatialSelector(@NotNull Path path) throws IOException {
		final @NotNull JsonElement parsed =
			Objects.requireNonNull(JsonParser.parseString(Files.readString(path)), path.toString());
		final @NotNull JsonObject root =
			Objects.requireNonNull(parsed.getAsJsonObject(), path.toString());
		return Objects.requireNonNull(root.getAsJsonObject("spatialSelector"), "spatialSelector");
	}
}
