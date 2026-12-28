package nx.pingwheel.common.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class InventoryWheelConfigTest {

	private static final @NotNull String VERSION = "1.0.0-pfi-beta1";
	private static final @NotNull BigDecimal DEFAULT_SENSITIVITY = BigDecimal.ONE;
	private static final @NotNull BigDecimal DEFAULT_ACCELERATION = new BigDecimal("100");
	private static final @NotNull BigDecimal CUSTOM_SENSITIVITY = new BigDecimal("0.0637");
	private static final @NotNull BigDecimal CUSTOM_ACCELERATION = new BigDecimal("105.5");

	@Test
	void nullEditsRestoreTheOriginalWheelPreferences() {
		@NotNull SpatialSelectorSettings fresh = new SpatialSelectorSettings();
		SpatialSelectorSettings.@NotNull Snapshot defaults = fresh.snapshot();
		assertEquals(DEFAULT_SENSITIVITY, defaults.inventoryWheelSensitivity());
		assertEquals(DEFAULT_ACCELERATION, defaults.inventoryWheelAcceleration());

		fresh.setInventoryWheelSensitivity(CUSTOM_SENSITIVITY);
		fresh.setInventoryWheelAcceleration(CUSTOM_ACCELERATION);
		fresh.setInventoryWheelSensitivity(null);
		fresh.setInventoryWheelAcceleration(null);
		assertEquals(defaults, fresh.snapshot());
	}

	@Test
	void clampsBoundsAndKeepsOffStopValuesExactIndependently() {
		@NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setVirtualPointerSensitivity(new BigDecimal("3.5"));
		settings.setInventoryEdgeScrollRate(new BigDecimal("0.75"));

		settings.setInventoryWheelSensitivity(CUSTOM_SENSITIVITY);
		assertEquals(CUSTOM_SENSITIVITY, settings.getInventoryWheelSensitivity());
		assertEquals(DEFAULT_ACCELERATION, settings.getInventoryWheelAcceleration(),
			"editing wheel sensitivity leaves acceleration at its default");
		settings.setInventoryWheelAcceleration(CUSTOM_ACCELERATION);
		assertEquals(CUSTOM_ACCELERATION, settings.getInventoryWheelAcceleration());
		assertEquals(CUSTOM_SENSITIVITY, settings.getInventoryWheelSensitivity(),
			"editing wheel acceleration leaves wheel sensitivity unchanged");

		settings.setInventoryWheelSensitivity(new BigDecimal("0.049999"));
		assertEquals(new BigDecimal("0.05"), settings.getInventoryWheelSensitivity());
		settings.setInventoryWheelSensitivity(new BigDecimal("20.0001"));
		assertEquals(new BigDecimal("20"), settings.getInventoryWheelSensitivity());
		assertEquals(CUSTOM_ACCELERATION, settings.getInventoryWheelAcceleration());

		settings.setInventoryWheelAcceleration(new BigDecimal("-0.01"));
		assertEquals(new BigDecimal("0"), settings.getInventoryWheelAcceleration());
		settings.setInventoryWheelAcceleration(new BigDecimal("300.01"));
		assertEquals(new BigDecimal("300"), settings.getInventoryWheelAcceleration());
		assertEquals(new BigDecimal("20"), settings.getInventoryWheelSensitivity());

		settings.setInventoryWheelSensitivity(new BigDecimal("0.063700"));
		assertEquals(new BigDecimal("0.0637"), settings.getInventoryWheelSensitivity());
		settings.setInventoryWheelAcceleration(new BigDecimal("105.500"));
		assertEquals(new BigDecimal("105.5"), settings.getInventoryWheelAcceleration());
		settings.setInventoryWheelAcceleration(new BigDecimal("100.00"));
		assertEquals(new BigDecimal("100"), settings.getInventoryWheelAcceleration());
		settings.setInventoryWheelSensitivity(new BigDecimal("20.00"));
		assertEquals(new BigDecimal("20"), settings.getInventoryWheelSensitivity());

		assertEquals(new BigDecimal("3.5"), settings.getVirtualPointerSensitivity());
		assertEquals(new BigDecimal("0.75"), settings.getInventoryEdgeScrollRate());
	}

	@Test
	void snapshotClampsHandwrittenValuesEvenBeforeValidation() {
		@NotNull SpatialSelectorSettings settings = new Gson().fromJson(
			"{\"inventoryWheelSensitivity\":0.001,\"inventoryWheelAcceleration\":900}",
			SpatialSelectorSettings.class);
		SpatialSelectorSettings.@NotNull Snapshot frozen = settings.snapshot();
		assertEquals(new BigDecimal("0.05"), frozen.inventoryWheelSensitivity());
		assertEquals(new BigDecimal("300"), frozen.inventoryWheelAcceleration());
		settings.validate();
		assertEquals(frozen, settings.snapshot());
	}

	@Test
	void snapshotFreezesBothWheelValuesIndependentlyOfOtherMultipliers() {
		@NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setVirtualPointerSensitivity(new BigDecimal("0.63"));
		settings.setInventoryEdgeScrollRate(new BigDecimal("0.75"));
		settings.setInventoryWheelSensitivity(CUSTOM_SENSITIVITY);
		settings.setInventoryWheelAcceleration(CUSTOM_ACCELERATION);
		SpatialSelectorSettings.@NotNull Snapshot frozen = settings.snapshot();

		settings.setVirtualPointerSensitivity(new BigDecimal("2"));
		settings.setInventoryEdgeScrollRate(new BigDecimal("0.5"));
		settings.setInventoryWheelSensitivity(new BigDecimal("1.235"));
		settings.setInventoryWheelAcceleration(new BigDecimal("205"));
		assertEquals(CUSTOM_SENSITIVITY, frozen.inventoryWheelSensitivity());
		assertEquals(CUSTOM_ACCELERATION, frozen.inventoryWheelAcceleration());
		assertEquals(new BigDecimal("0.63"), frozen.virtualPointerSensitivity());
		assertEquals(new BigDecimal("0.75"), frozen.inventoryEdgeScrollRate());
		SpatialSelectorSettings.@NotNull Snapshot live = settings.snapshot();
		assertEquals(new BigDecimal("1.235"), live.inventoryWheelSensitivity());
		assertEquals(new BigDecimal("205"), live.inventoryWheelAcceleration());
		assertEquals(new BigDecimal("2"), live.virtualPointerSensitivity());
		assertEquals(new BigDecimal("0.5"), live.inventoryEdgeScrollRate());
	}

	@Test
	void olderSnapshotsUseWheelDefaultsIndependentOfThePointerAndEdgeRates() {
		SpatialSelectorSettings.@NotNull Snapshot previousFull = new SpatialSelectorSettings.Snapshot(
			18, 50, 180, 55, false, 500, true, false, 25, new BigDecimal("2"), 64, 25,
			true, true, 100, new BigDecimal("0.475"), new BigDecimal("0.825"));
		assertEquals(DEFAULT_SENSITIVITY, previousFull.inventoryWheelSensitivity());
		assertEquals(DEFAULT_ACCELERATION, previousFull.inventoryWheelAcceleration());
		assertEquals(SpatialSelectorSettings.DEFAULT_VIRTUAL_POINTER_SENSITIVITY,
			previousFull.virtualPointerSensitivity());
		assertEquals(SpatialSelectorSettings.DEFAULT_INVENTORY_EDGE_SCROLL_RATE,
			previousFull.inventoryEdgeScrollRate());
		assertEquals(InventoryInteractionMode.FREE, previousFull.inventoryInteractionMode());
		assertEquals(WheelControlMode.PING_KEY_ONLY, previousFull.wheelControlMode());
		assertTrue(previousFull.hoverAllowed());

		SpatialSelectorSettings.@NotNull Snapshot custom = new SpatialSelectorSettings.Snapshot(
			18, 50, 180, 55, false, 500, true, false, 25, new BigDecimal("2"), 64, 25,
			true, true, 100, new BigDecimal("0.475"), new BigDecimal("0.825"),
			new BigDecimal("0.63"), true, true, InventoryInteractionMode.FULL_MAPPING,
			new BigDecimal("1.75"), CUSTOM_SENSITIVITY, CUSTOM_ACCELERATION,
			WheelControlMode.PING_KEY_ONLY, true);
		assertEquals(CUSTOM_SENSITIVITY, custom.inventoryWheelSensitivity());
		assertEquals(CUSTOM_ACCELERATION, custom.inventoryWheelAcceleration());
		assertEquals(new BigDecimal("0.63"), custom.virtualPointerSensitivity());
		assertEquals(new BigDecimal("1.75"), custom.inventoryEdgeScrollRate());
		assertEquals(InventoryInteractionMode.FULL_MAPPING, custom.inventoryInteractionMode());
	}

	@Test
	void missingAndNullMembersLoadDefaultsWithoutRewritingTheFile(@TempDir @NotNull Path directory)
		throws IOException {
		@NotNull @Unmodifiable List<@NotNull String> selectors = List.of(
			"", ",\"spatialSelector\":{}",
			",\"spatialSelector\":{\"inventoryWheelSensitivity\":null,\"inventoryWheelAcceleration\":null}");
		int index = 0;
		for (@NotNull String selectorMember : selectors) {
			@NotNull Path path = directory.resolve("case-" + index++ + ".json");
			byte @NotNull @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
				+ "\",\"pingVolume\":37" + selectorMember + "}\n").getBytes(StandardCharsets.UTF_8);
			Files.write(path, original);
			@NotNull ConfigHandler<@NotNull ClientConfig> handler =
				new ConfigHandler<>(ClientConfig.class, path, VERSION);

			handler.load();

			@NotNull SpatialSelectorSettings loaded =
				Objects.requireNonNull(handler.getConfig().getSpatialSelector());
			assertEquals(DEFAULT_SENSITIVITY, loaded.getInventoryWheelSensitivity(), selectorMember);
			assertEquals(DEFAULT_ACCELERATION, loaded.getInventoryWheelAcceleration(), selectorMember);
			assertArrayEquals(original, Files.readAllBytes(path),
				"missing or null member is not a load rewrite");
			assertTrue(handler.saveSafely());
			assertArrayEquals(original, Files.readAllBytes(path),
				"an untouched same-version save is a no-op");
		}
	}

	@ParameterizedTest(name = "handwritten sensitivity {0} loads as {1} without a setter")
	@CsvSource({
		"0.001, 0.05",
		"20.0001, 20",
		"0.063700, 0.0637",
		"1.234500, 1.2345"
	})
	void handwrittenSensitivityClampsAndKeepsOffStopDecimalsExact(
		@NotNull String raw, @NotNull String expected, @TempDir @NotNull Path directory
	) throws IOException {
		@NotNull Path path = directory.resolve("sensitivity-" + raw + ".json");
		byte @NotNull @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
			+ "\",\"spatialSelector\":{\"inventoryWheelSensitivity\":" + raw + "}}\n")
			.getBytes(StandardCharsets.UTF_8);
		Files.write(path, original);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);

		handler.load();

		@NotNull SpatialSelectorSettings selector =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		@NotNull BigDecimal effective = new BigDecimal(expected);
		assertEquals(effective, selector.getInventoryWheelSensitivity(), raw);
		assertEquals(effective, selector.snapshot().inventoryWheelSensitivity(), raw);
		assertEquals(DEFAULT_ACCELERATION, selector.getInventoryWheelAcceleration(), raw);
		assertArrayEquals(original, Files.readAllBytes(path),
			"same-version clamping and canonicalization do not rewrite the source");
	}

	@ParameterizedTest(name = "handwritten acceleration {0} loads as {1} without a setter")
	@CsvSource({
		"-5, 0",
		"300.0001, 300",
		"0.0, 0",
		"105.500, 105.5",
		"102.25, 102.25"
	})
	void handwrittenAccelerationClampsAndKeepsOffStopDecimalsExact(
		@NotNull String raw, @NotNull String expected, @TempDir @NotNull Path directory
	) throws IOException {
		@NotNull Path path = directory.resolve("acceleration-" + raw + ".json");
		byte @NotNull @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
			+ "\",\"spatialSelector\":{\"inventoryWheelAcceleration\":" + raw + "}}\n")
			.getBytes(StandardCharsets.UTF_8);
		Files.write(path, original);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);

		handler.load();

		@NotNull SpatialSelectorSettings selector =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		@NotNull BigDecimal effective = new BigDecimal(expected);
		assertEquals(effective, selector.getInventoryWheelAcceleration(), raw);
		assertEquals(effective, selector.snapshot().inventoryWheelAcceleration(), raw);
		assertEquals(DEFAULT_SENSITIVITY, selector.getInventoryWheelSensitivity(), raw);
		assertArrayEquals(original, Files.readAllBytes(path),
			"same-version clamping and canonicalization do not rewrite the source");
	}

	@Test
	void distinctValuesPersistIndependentlyAndResetRestoresBothDefaults(
		@TempDir @NotNull Path directory
	) throws IOException {
		@NotNull Path path = directory.resolve("pingforit.json");
		Files.writeString(path, "{\"pingforit-version\":\"" + VERSION + "\",\"pingVolume\":37}\n",
			StandardCharsets.UTF_8);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		@NotNull SpatialSelectorSettings selector =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		selector.setVirtualPointerSensitivity(new BigDecimal("0.63"));
		selector.setInventoryEdgeScrollRate(new BigDecimal("0.75"));
		selector.setInventoryWheelSensitivity(CUSTOM_SENSITIVITY);
		selector.setInventoryWheelAcceleration(CUSTOM_ACCELERATION);
		assertTrue(handler.saveSafely());

		@NotNull JsonObject persisted = JsonParser
			.parseString(Files.readString(path, StandardCharsets.UTF_8))
			.getAsJsonObject().getAsJsonObject("spatialSelector");
		assertEquals(CUSTOM_SENSITIVITY, persisted.get("inventoryWheelSensitivity").getAsBigDecimal());
		assertEquals(CUSTOM_ACCELERATION, persisted.get("inventoryWheelAcceleration").getAsBigDecimal());
		assertEquals(new BigDecimal("0.63"),
			persisted.get("virtualPointerSensitivity").getAsBigDecimal());
		assertEquals(new BigDecimal("0.75"),
			persisted.get("inventoryEdgeScrollRate").getAsBigDecimal());
		byte @NotNull @Unmodifiable [] savedBytes = Files.readAllBytes(path);

		@NotNull ConfigHandler<@NotNull ClientConfig> reloaded =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reloaded.load();
		@NotNull SpatialSelectorSettings loaded =
			Objects.requireNonNull(reloaded.getConfig().getSpatialSelector());
		assertEquals(CUSTOM_SENSITIVITY, loaded.getInventoryWheelSensitivity());
		assertEquals(CUSTOM_ACCELERATION, loaded.getInventoryWheelAcceleration());
		assertEquals(new BigDecimal("0.63"), loaded.getVirtualPointerSensitivity());
		assertEquals(new BigDecimal("0.75"), loaded.getInventoryEdgeScrollRate());
		assertArrayEquals(savedBytes, Files.readAllBytes(path),
			"a same-version reload does not rewrite the saved file");

		handler.resetToDefaults();
		@NotNull SpatialSelectorSettings reset =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		assertEquals(DEFAULT_SENSITIVITY, reset.getInventoryWheelSensitivity());
		assertEquals(DEFAULT_ACCELERATION, reset.getInventoryWheelAcceleration());
		@NotNull JsonObject resetSelector = JsonParser
			.parseString(Files.readString(path, StandardCharsets.UTF_8))
			.getAsJsonObject().getAsJsonObject("spatialSelector");
		assertEquals(DEFAULT_SENSITIVITY, resetSelector.get("inventoryWheelSensitivity").getAsBigDecimal());
		assertEquals(DEFAULT_ACCELERATION, resetSelector.get("inventoryWheelAcceleration").getAsBigDecimal());
		byte @NotNull @Unmodifiable [] resetBytes = Files.readAllBytes(path);

		@NotNull ConfigHandler<@NotNull ClientConfig> afterReset =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		afterReset.load();
		@NotNull SpatialSelectorSettings reloadedReset =
			Objects.requireNonNull(afterReset.getConfig().getSpatialSelector());
		assertEquals(DEFAULT_SENSITIVITY, reloadedReset.getInventoryWheelSensitivity());
		assertEquals(DEFAULT_ACCELERATION, reloadedReset.getInventoryWheelAcceleration());
		assertArrayEquals(resetBytes, Files.readAllBytes(path),
			"a same-version reload after reset does not rewrite the file");
	}
}
