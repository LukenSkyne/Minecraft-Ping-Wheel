package nx.pingwheel.common.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class VirtualPointerSensitivityConfigTest {

	private static final String VERSION = "1.0.0-pfi-beta1";
	private static final BigDecimal DEFAULT_SENSITIVITY = BigDecimal.ONE;

	@Test
	void missingNullAndFreshValuesUseExactOne() {
		assertEquals(DEFAULT_SENSITIVITY, SpatialSelectorSettings.DEFAULT_VIRTUAL_POINTER_SENSITIVITY);

		var fresh = new SpatialSelectorSettings();
		assertEquals(DEFAULT_SENSITIVITY, fresh.getVirtualPointerSensitivity());
		assertEquals(DEFAULT_SENSITIVITY, fresh.snapshot().virtualPointerSensitivity());

		for (String json : List.of("{}", "{\"virtualPointerSensitivity\":null}")) {
			var settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			assertEquals(DEFAULT_SENSITIVITY, settings.getVirtualPointerSensitivity(), json);
			settings.validate();
			assertEquals(DEFAULT_SENSITIVITY, settings.getVirtualPointerSensitivity(), json);
			assertEquals(DEFAULT_SENSITIVITY, settings.snapshot().virtualPointerSensitivity(), json);
		}

		fresh.setVirtualPointerSensitivity(null);
		assertEquals(DEFAULT_SENSITIVITY, fresh.getVirtualPointerSensitivity());
		assertEquals(DEFAULT_SENSITIVITY, fresh.snapshot().virtualPointerSensitivity());
	}

	@Test
	void resetRestoresExactOne(@TempDir Path directory) {
		Path path = directory.resolve("pingforit.json");
		var handler = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.getConfig().getSpatialSelector()
			.setVirtualPointerSensitivity(new BigDecimal("0.63"));
		assertEquals(new BigDecimal("0.63"),
			handler.getConfig().getSpatialSelector().getVirtualPointerSensitivity());

		handler.resetToDefaults();

		assertEquals(DEFAULT_SENSITIVITY,
			handler.getConfig().getSpatialSelector().getVirtualPointerSensitivity());
	}

	@Test
	void theModelClampsTheSupportedRangeButKeepsInteriorValuesExact() {
		var settings = new SpatialSelectorSettings();

		settings.setVirtualPointerSensitivity(new BigDecimal("0.049999"));
		assertEquals(new BigDecimal("0.05"), settings.getVirtualPointerSensitivity());
		settings.setVirtualPointerSensitivity(BigDecimal.ZERO);
		assertEquals(new BigDecimal("0.05"), settings.getVirtualPointerSensitivity());
		settings.setVirtualPointerSensitivity(new BigDecimal("20.0001"));
		assertEquals(new BigDecimal("20"), settings.getVirtualPointerSensitivity());
		settings.setVirtualPointerSensitivity(new BigDecimal("200"));
		assertEquals(new BigDecimal("20"), settings.getVirtualPointerSensitivity());

		for (String interior : List.of("0.0637", "0.63", "1.2345", "17.5")) {
			var expected = new BigDecimal(interior);
			settings.setVirtualPointerSensitivity(expected);
			assertEquals(expected, settings.getVirtualPointerSensitivity(), interior);
			assertEquals(expected, settings.snapshot().virtualPointerSensitivity(), interior);
		}

		settings.setVirtualPointerSensitivity(new BigDecimal("0.6300"));
		assertEquals(new BigDecimal("0.63"), settings.getVirtualPointerSensitivity());
		settings.setVirtualPointerSensitivity(new BigDecimal("20.00"));
		assertEquals(new BigDecimal("20"), settings.getVirtualPointerSensitivity());
	}

	@Test
	void rawJsonValuesClampDuringValidationWithoutDisturbingOtherPreferences() {
		var settings = new Gson().fromJson(
			"{\"virtualPointerSensitivity\":0.001,\"deadzone\":28}",
			SpatialSelectorSettings.class);
		var frozen = settings.snapshot();
		assertEquals(new BigDecimal("0.05"), frozen.virtualPointerSensitivity());
		assertEquals(28, frozen.deadzone());

		settings.validate();

		assertEquals(new BigDecimal("0.05"), settings.getVirtualPointerSensitivity());
		assertEquals(28, settings.getDeadzone());
		assertEquals(frozen, settings.snapshot());
	}

	@Test
	void theJsonKeyRoundTripsAndHeldSnapshotsKeepTheirFrozenValue() {
		var settings = new Gson().fromJson("{\"virtualPointerSensitivity\":0.63}",
			SpatialSelectorSettings.class);
		assertEquals(new BigDecimal("0.63"), settings.getVirtualPointerSensitivity());
		var frozen = settings.snapshot();
		assertEquals(new BigDecimal("0.63"), frozen.virtualPointerSensitivity());

		settings.setVirtualPointerSensitivity(new BigDecimal("0.65"));

		assertEquals(new BigDecimal("0.63"), frozen.virtualPointerSensitivity());
		assertEquals(new BigDecimal("0.65"), settings.snapshot().virtualPointerSensitivity());

		JsonObject serialized = new Gson().toJsonTree(settings).getAsJsonObject();
		assertTrue(serialized.has("virtualPointerSensitivity"));
		assertEquals(new BigDecimal("0.65"),
			serialized.get("virtualPointerSensitivity").getAsBigDecimal());
	}

	@Test
	void previousSnapshotFormsCarryTheExactOneDefault() {
		for (var previous : List.of(
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false),
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false, 25),
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false, 25,
				new BigDecimal("2"), 64, 25, true, true, 100, new BigDecimal("0.475"),
				new BigDecimal("0.825")))) {
			assertEquals(DEFAULT_SENSITIVITY, previous.virtualPointerSensitivity());
			assertEquals(WheelControlMode.PING_KEY_ONLY, previous.wheelControlMode());
			assertTrue(previous.submenuHoverEnabled());
			assertTrue(previous.hoverAllowed());
		}

		var canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true,
			false, 25, new BigDecimal("2"), 64, 25, true, true, 100, new BigDecimal("0.475"),
			new BigDecimal("0.825"), new BigDecimal("0.63"), true, true,
			InventoryInteractionMode.FREE, BigDecimal.ONE, BigDecimal.ONE,
			new BigDecimal("100"), WheelControlMode.PING_KEY_AND_LEFT_CLICK, false);
		assertEquals(new BigDecimal("0.63"), canonical.virtualPointerSensitivity());
		assertEquals(WheelControlMode.PING_KEY_AND_LEFT_CLICK, canonical.wheelControlMode());
		assertFalse(canonical.submenuHoverEnabled());
		assertFalse(canonical.hoverAllowed());
	}

	@Test
	void missingAndNullMembersLoadExactOneWithoutRewritingTheFile(@TempDir Path directory)
		throws IOException {
		int index = 0;
		for (String selector : List.of("", ",\"spatialSelector\":{}",
			",\"spatialSelector\":{\"virtualPointerSensitivity\":null}")) {
			Path path = directory.resolve("case-" + index++ + ".json");
			byte @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
				+ "\",\"pingVolume\":37" + selector + "}\n").getBytes(StandardCharsets.UTF_8);
			Files.write(path, original);
			var handler = new ConfigHandler<>(ClientConfig.class, path, VERSION);

			handler.load();

			assertEquals(DEFAULT_SENSITIVITY,
				handler.getConfig().getSpatialSelector().getVirtualPointerSensitivity(), selector);
			assertArrayEquals(original, Files.readAllBytes(path),
				"missing or null member is not a load rewrite");
			assertTrue(handler.saveSafely());
			assertArrayEquals(original, Files.readAllBytes(path),
				"an untouched same-version save is a no-op");
		}
	}

	@Test
	void anInteriorOffStopValuePersistsExactlyAndReloadsWithoutRewriting(@TempDir Path directory)
		throws IOException {
		Path path = directory.resolve("pingforit.json");
		byte @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
			+ "\",\"pingVolume\":37}\n").getBytes(StandardCharsets.UTF_8);
		Files.write(path, original);
		var handler = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		var expected = new BigDecimal("0.0637");

		handler.getConfig().getSpatialSelector().setVirtualPointerSensitivity(expected);
		assertTrue(handler.saveSafely());

		JsonObject root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
		assertEquals(VERSION, root.get("pingforit-version").getAsString(),
			"the version marker is unchanged");
		assertEquals(expected, root.getAsJsonObject("spatialSelector")
			.get("virtualPointerSensitivity").getAsBigDecimal());
		byte @Unmodifiable [] savedBytes = Files.readAllBytes(path);

		var reloaded = new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reloaded.load();
		assertEquals(expected,
			reloaded.getConfig().getSpatialSelector().getVirtualPointerSensitivity());
		assertArrayEquals(savedBytes, Files.readAllBytes(path),
			"a same-version reload does not rewrite");
	}
}
