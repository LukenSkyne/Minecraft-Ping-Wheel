package nx.pingwheel.common.config;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class GestureSelectionModeConfigTest {
	private static final String VERSION = "0.5.0-pfi-beta1";

	@Test void freshMissingAndNullValuesDefaultDisabled() {
		assertFalse(new SpatialSelectorSettings().isGestureAwarenessEnabled());

		for (String json : List.of("{}", "{\"gestureSelectionModeEnabled\":null}")) {
			var settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			settings.validate();
			assertFalse(settings.isGestureAwarenessEnabled(), json);
		}
	}

	@Test void previousSnapshotConstructorDefaultsTheModeOffAndNewControls() {
		var previous = new SpatialSelectorSettings.Snapshot(24, 50, 180, 55, false, 500, true, false, 1,
			new BigDecimal("1.5"), 130, 50, true, true, 75,
			new BigDecimal("0.3"), new BigDecimal("0.7"));
		assertFalse(previous.highContrastEnabled());
		assertFalse(previous.gestureAwarenessEnabled());
		assertEquals(WheelControlMode.PING_KEY_ONLY, previous.wheelControlMode());
		assertTrue(previous.submenuHoverEnabled());
		assertTrue(previous.hoverAllowed());

		var canonical = new SpatialSelectorSettings.Snapshot(24, 50, 180, 55, false, 500, true, false, 1,
			new BigDecimal("1.5"), 130, 50, true, true, 75, new BigDecimal("0.3"), new BigDecimal("0.7"),
			BigDecimal.TEN, true, true, InventoryInteractionMode.FREE, BigDecimal.ONE, BigDecimal.ONE,
			BigDecimal.ONE, WheelControlMode.PING_KEY_AND_LEFT_CLICK, false);
		assertTrue(canonical.highContrastEnabled());
		assertTrue(canonical.gestureAwarenessEnabled());
		assertFalse(canonical.hoverAllowed());
	}

	@Test void missingMembersLoadWithoutRewriteAndExplicitChoicesPersistIndependently(@TempDir Path directory)
		throws IOException {
		Path path = directory.resolve("client.json");
		String source = "{\"pingforit-version\":\"" + VERSION
			+ "\",\"pingVolume\":37,\"spatialSelector\":{\"deadzone\":30}}";
		Files.writeString(path, source, StandardCharsets.UTF_8);
		var handler = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		assertFalse(handler.getConfig().getSpatialSelector().isGestureAwarenessEnabled());
		assertFalse(handler.getConfig().getSpatialSelector().isBackGestureAwarenessDisabled());
		assertEquals(source, Files.readString(path));
		assertTrue(handler.saveSafely());
		assertEquals(source, Files.readString(path),
			"missing optional booleans do not schedule a migration rewrite");

		for (boolean awareness : List.of(true, false)) {
			for (boolean backException : List.of(true, false)) {
				var settings = handler.getConfig().getSpatialSelector();
				settings.setGestureAwarenessEnabled(awareness);
				settings.setBackGestureAwarenessDisabled(backException);
				assertTrue(handler.saveSafely());
				var saved = JsonParser.parseString(Files.readString(path)).getAsJsonObject()
					.getAsJsonObject("spatialSelector");
				assertEquals(awareness, saved.get("gestureSelectionModeEnabled").getAsBoolean());
				assertEquals(backException, saved.get("hoverEnabled").getAsBoolean());
				assertFalse(saved.has("gestureAwarenessEnabled"));
				assertFalse(saved.has("backGestureAwarenessDisabled"));

				handler.load();
				var reloaded = handler.getConfig().getSpatialSelector().snapshot();
				assertEquals(awareness, reloaded.gestureAwarenessEnabled());
				assertEquals(backException, reloaded.backGestureAwarenessDisabled());
			}
		}
	}

	@Test void longPressCompatibilityDoesNotTouchTheIndependentMode() {
		var config = new ClientConfig();
		config.getSpatialSelector().setGestureAwarenessEnabled(true);
		config.getSpatialSelector().setGestureSkipHoldEnabled(true);
		config.setLongPressCompatibilityMode(true);
		assertFalse(config.isGestureSkipHoldEnabled());
		assertFalse(config.getSpatialSelector().isGestureSkipHoldEnabled());
		assertTrue(config.getSpatialSelector().isGestureAwarenessEnabled());

		config.setLongPressCompatibilityMode(false);
		assertFalse(config.isGestureSkipHoldEnabled());
		assertTrue(config.getSpatialSelector().isGestureAwarenessEnabled());
	}

	@Test void gestureShortcutNormalizationOnlyClearsTheShortcut(@TempDir Path directory) throws IOException {
		Path path = directory.resolve("client.json");
		String source = "{\"pingforit-version\":\"" + VERSION + "\",\"longPressCompatibilityMode\":true,"
			+ "\"spatialSelector\":{\"gestureSkipHoldEnabled\":true,\"gestureSelectionModeEnabled\":true}}";
		Files.writeString(path, source, StandardCharsets.UTF_8);
		var handler = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		assertFalse(handler.getConfig().isGestureSkipHoldEnabled());
		assertTrue(handler.getConfig().getSpatialSelector().isGestureAwarenessEnabled());

		var saved = JsonParser.parseString(Files.readString(path)).getAsJsonObject()
			.getAsJsonObject("spatialSelector");
		assertFalse(saved.get("gestureSkipHoldEnabled").getAsBoolean());
		assertTrue(saved.get("gestureSelectionModeEnabled").getAsBoolean());
	}
}
