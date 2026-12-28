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
class InventoryEdgeScrollRateConfigTest {

	private static final @NotNull String VERSION = "1.0.0-pfi-beta1";
	private static final @NotNull BigDecimal DEFAULT_RATE = BigDecimal.ONE;
	private static final @NotNull BigDecimal POINTER_SENSITIVITY = new BigDecimal("0.63");
	private static final @NotNull BigDecimal CUSTOM_RATE = new BigDecimal("1.75");

	@Test
	void defaultsMissingNullAndEditsStayIndependentOfPointerSensitivity() {
		@NotNull var fresh = new SpatialSelectorSettings();
		fresh.setVirtualPointerSensitivity(POINTER_SENSITIVITY);
		assertEquals(DEFAULT_RATE, fresh.snapshot().inventoryEdgeScrollRate());

		@NotNull @Unmodifiable List<@NotNull String> nullForms =
			List.of("{}", "{\"inventoryEdgeScrollRate\":null}");
		for (@NotNull String json : nullForms) {
			@NotNull var settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			settings.validate();
			assertEquals(DEFAULT_RATE, settings.snapshot().inventoryEdgeScrollRate(), json);
		}

		fresh.setInventoryEdgeScrollRate(CUSTOM_RATE);
		fresh.setInventoryEdgeScrollRate(null);
		assertEquals(DEFAULT_RATE, fresh.snapshot().inventoryEdgeScrollRate());
		assertEquals(POINTER_SENSITIVITY, fresh.getVirtualPointerSensitivity());
	}

	@Test
	void clampsToTheSharedRangeAndKeepsOffStopValuesExact() {
		@NotNull var settings = new SpatialSelectorSettings();
		settings.setInventoryEdgeScrollRate(new BigDecimal("0.049999"));
		assertEquals(new BigDecimal("0.05"), settings.getInventoryEdgeScrollRate());
		settings.setInventoryEdgeScrollRate(new BigDecimal("20.0001"));
		assertEquals(new BigDecimal("20"), settings.getInventoryEdgeScrollRate());

		@NotNull @Unmodifiable List<@NotNull String> interiors = List.of("0.0637", "1.2345");
		for (@NotNull String interior : interiors) {
			@NotNull var expected = new BigDecimal(interior);
			settings.setInventoryEdgeScrollRate(expected);
			assertEquals(expected, settings.getInventoryEdgeScrollRate(), interior);
			assertEquals(expected, settings.snapshot().inventoryEdgeScrollRate(), interior);
		}
	}

	@ParameterizedTest(name = "handwritten JSON {0} loads as {1} without setter")
	@CsvSource({
		"0.001, 0.05",
		"20.0001, 20",
		"0.063700, 0.0637",
		"1.234500, 1.2345"
	})
	void handwrittenJsonClampsToTheSharedRangeAndKeepsOffStopValuesExact(
		@NotNull String rawRate, @NotNull String expectedRate, @TempDir @NotNull Path directory
	) throws IOException {
		@NotNull Path path = directory.resolve("rate-" + rawRate + ".json");
		Files.writeString(path, "{\"pingforit-version\":\"" + VERSION
			+ "\",\"spatialSelector\":{\"inventoryEdgeScrollRate\":" + rawRate + "}}\n",
			StandardCharsets.UTF_8);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);

		handler.load();

		@NotNull SpatialSelectorSettings selector =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		@NotNull BigDecimal expected = new BigDecimal(expectedRate);
		assertEquals(expected, selector.getInventoryEdgeScrollRate(), rawRate);
		assertEquals(expected, selector.snapshot().inventoryEdgeScrollRate(), rawRate);
	}

	@Test
	void snapshotsFreezeTheRateAndOldFullConstructorDefaultsToOne() {
		@NotNull var settings = new SpatialSelectorSettings();
		settings.setInventoryEdgeScrollRate(CUSTOM_RATE);
		@NotNull var frozen = settings.snapshot();
		settings.setInventoryEdgeScrollRate(new BigDecimal("0.35"));
		assertEquals(CUSTOM_RATE, frozen.inventoryEdgeScrollRate());
		assertEquals(new BigDecimal("0.35"), settings.snapshot().inventoryEdgeScrollRate());

		@NotNull var previous = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"));
		assertEquals(DEFAULT_RATE, previous.inventoryEdgeScrollRate());
		assertEquals(SpatialSelectorSettings.DEFAULT_VIRTUAL_POINTER_SENSITIVITY,
			previous.virtualPointerSensitivity());
		assertEquals(WheelControlMode.PING_KEY_ONLY, previous.wheelControlMode());
		assertTrue(previous.hoverAllowed());

		@NotNull var canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"), POINTER_SENSITIVITY,
			true, true, InventoryInteractionMode.FULL_MAPPING, CUSTOM_RATE,
			SpatialSelectorSettings.DEFAULT_INVENTORY_WHEEL_SENSITIVITY,
			SpatialSelectorSettings.DEFAULT_INVENTORY_WHEEL_ACCELERATION,
			WheelControlMode.PING_KEY_ONLY, true);
		assertEquals(CUSTOM_RATE, canonical.inventoryEdgeScrollRate());
		assertEquals(POINTER_SENSITIVITY, canonical.virtualPointerSensitivity());
		assertEquals(InventoryInteractionMode.FULL_MAPPING, canonical.inventoryInteractionMode());
	}

	@Test
	void missingOrNullMembersLoadOneWithoutRewritingTheFile(@TempDir @NotNull Path directory)
		throws IOException {
		int index = 0;
		@NotNull @Unmodifiable List<@NotNull String> selectors = List.of("", ",\"spatialSelector\":{}",
			",\"spatialSelector\":{\"inventoryEdgeScrollRate\":null}");
		for (@NotNull String selector : selectors) {
			@NotNull Path path = directory.resolve("case-" + index++ + ".json");
			byte @NotNull @Unmodifiable [] original = ("{\"pingforit-version\":\"" + VERSION
				+ "\",\"pingVolume\":37" + selector + "}\n").getBytes(StandardCharsets.UTF_8);
			Files.write(path, original);
			@NotNull ConfigHandler<@NotNull ClientConfig> handler =
				new ConfigHandler<>(ClientConfig.class, path, VERSION);

			handler.load();

			@NotNull SpatialSelectorSettings loaded =
				Objects.requireNonNull(handler.getConfig().getSpatialSelector());
			assertEquals(DEFAULT_RATE, loaded.getInventoryEdgeScrollRate(), selector);
			assertArrayEquals(original, Files.readAllBytes(path),
				"missing or null member is not a load rewrite");
			assertTrue(handler.saveSafely());
			assertArrayEquals(original, Files.readAllBytes(path),
				"an untouched same-version save is a no-op");
		}
	}

	@Test
	void distinctOffStopValuesPersistIndependentlyAndResetRestoresOne(@TempDir @NotNull Path directory)
		throws IOException {
		@NotNull Path path = directory.resolve("pingforit.json");
		Files.writeString(path, "{\"pingforit-version\":\"" + VERSION + "\",\"pingVolume\":37}\n",
			StandardCharsets.UTF_8);
		@NotNull ConfigHandler<@NotNull ClientConfig> handler =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		handler.load();
		@NotNull SpatialSelectorSettings selector =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		@NotNull var expectedPointer = new BigDecimal("0.0637");
		@NotNull var expectedRate = new BigDecimal("1.2345");

		selector.setVirtualPointerSensitivity(expectedPointer);
		selector.setInventoryEdgeScrollRate(expectedRate);
		assertTrue(handler.saveSafely());

		@NotNull JsonObject persisted = JsonParser.parseString(Files.readString(path))
			.getAsJsonObject().getAsJsonObject("spatialSelector");
		assertEquals(expectedPointer, persisted.get("virtualPointerSensitivity").getAsBigDecimal());
		assertEquals(expectedRate, persisted.get("inventoryEdgeScrollRate").getAsBigDecimal());
		byte @NotNull @Unmodifiable [] savedBytes = Files.readAllBytes(path);

		@NotNull ConfigHandler<@NotNull ClientConfig> reloaded =
			new ConfigHandler<>(ClientConfig.class, path, VERSION);
		reloaded.load();
		@NotNull SpatialSelectorSettings loaded =
			Objects.requireNonNull(reloaded.getConfig().getSpatialSelector());
		assertEquals(expectedPointer, loaded.getVirtualPointerSensitivity());
		assertEquals(expectedRate, loaded.getInventoryEdgeScrollRate());
		assertArrayEquals(savedBytes, Files.readAllBytes(path),
			"a same-version reload does not rewrite");

		handler.resetToDefaults();
		@NotNull SpatialSelectorSettings reset =
			Objects.requireNonNull(handler.getConfig().getSpatialSelector());
		assertEquals(DEFAULT_RATE, reset.getInventoryEdgeScrollRate());
	}
}
