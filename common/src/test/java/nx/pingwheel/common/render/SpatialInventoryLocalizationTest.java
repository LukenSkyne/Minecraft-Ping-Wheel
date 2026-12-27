package nx.pingwheel.common.render;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.IllegalFormatException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins the inventory localization contract of the native spatial overlay: the
 * keys {@link SpatialOverlayRenderer} resolves directly, the runtime scroll and
 * pointer hints, and discovery counts, and the inventory status vocabulary stay
 * present, literal and aligned across every bundled locale. Exact wording is
 * not asserted outside the confirmed Chinese mouse hint.
 */
@NotNullByDefault
class SpatialInventoryLocalizationTest {
	private static final @NotNull @Unmodifiable List<@NotNull String> LOCALES = List.of(
		"de_de", "en_us", "es_ar", "fr_fr", "pl_pl", "tr_tr", "zh_cn", "zh_tw");
	/** Keys passed to {@code Component.translatable} by the inventory list panel and its bridge. */
	private static final @NotNull @Unmodifiable List<@NotNull String> RENDERED_KEYS = List.of(
		"pingforit.inventory.group.contents",
		"pingforit.spatial.inventory.updating",
		"pingforit.spatial.inventory.back",
		"pingforit.spatial.inventory.forward");
	/** Distinct inventory states the native projection presents. */
	private static final @NotNull @Unmodifiable List<@NotNull String> STATUS_KEYS = List.of(
		"pingforit.spatial.inventory.updating",
		"pingforit.spatial.inventory.unknown",
		"pingforit.spatial.inventory.uncertain",
		"pingforit.spatial.inventory.incomplete",
		"pingforit.spatial.inventory.unavailable",
		"pingforit.spatial.inventory.invalid",
		"pingforit.spatial.inventory.component_too_long",
		"pingforit.spatial.inventory.expired");
	/** Literal runtime hints for scrolling and moving vertically in the inventory list. */
	private static final @NotNull String SCROLL_HINT_KEY = "pingforit.spatial.inventory.scroll_hint";
	private static final @NotNull String MOUSE_HINT_KEY = "pingforit.spatial.inventory.mouse_hint";
	private static final @NotNull @Unmodifiable List<@NotNull String> RUNTIME_LITERAL_KEYS = List.of(
		SCROLL_HINT_KEY, MOUSE_HINT_KEY);
	private static final @NotNull String DISCOVERED_KEY = "pingforit.spatial.inventory.discovered";
	private static final @NotNull String DISCOVERED_POSITION_KEY =
		"pingforit.spatial.inventory.discovered_position";
	private static final @NotNull Pattern ARGUMENT_PLACEHOLDER = Pattern.compile("%(?:\\d+\\$)?[sdf]");
	private static final @NotNull String FIRST_SENTINEL = "unique_a";
	private static final @NotNull String SECOND_SENTINEL = "unique_b";

	@Test void everyLocaleOwnsTheRendererReferencedInventoryKeys() throws IOException {
		for (@NotNull String locale : LOCALES) {
			@NotNull JsonObject json = read(locale);
			for (@NotNull String key : RENDERED_KEYS) {
				requireLiteral(json, locale, key);
			}
		}
	}

	@Test void everyLocaleOwnsEveryInventoryStatusLabel() throws IOException {
		for (@NotNull String locale : LOCALES) {
			@NotNull JsonObject json = read(locale);
			for (@NotNull String key : STATUS_KEYS) {
				requireLiteral(json, locale, key);
			}
		}
	}

	@Test void everyLocaleOwnsTheInventoryHintsAndDiscoveryCounts() throws IOException {
		for (@NotNull String locale : LOCALES) {
			@NotNull JsonObject json = read(locale);
			for (@NotNull String key : RUNTIME_LITERAL_KEYS) {
				requireLiteral(json, locale, key);
			}
			@NotNull String discovered = requirePresent(json, locale, DISCOVERED_KEY);
			assertStringArguments(discovered, locale + ":" + DISCOVERED_KEY, 1, 0);
			@NotNull String discoveredPosition = requirePresent(json, locale, DISCOVERED_POSITION_KEY);
			assertStringArguments(discoveredPosition, locale + ":" + DISCOVERED_POSITION_KEY, 1, 1);
		}
	}

	@Test void everyLocaleDistinguishesTheMovementHintsAndKeepsTheVerticalArrow() throws IOException {
		for (@NotNull String locale : LOCALES) {
			@NotNull JsonObject json = read(locale);
			@NotNull String scroll = requireLiteral(json, locale, SCROLL_HINT_KEY);
			@NotNull String mouse = requireLiteral(json, locale, MOUSE_HINT_KEY);
			assertNotEquals(scroll, mouse, () -> "wheel and mouse hints must differ: " + locale);
			assertTrue(scroll.contains("↕"), () -> "wheel hint must show the vertical arrow: " + locale);
			assertTrue(mouse.contains("↕"), () -> "mouse hint must show the vertical arrow: " + locale);
		}
		assertEquals("鼠标 ↕ 上下移动", requireLiteral(read("zh_cn"), "zh_cn", MOUSE_HINT_KEY),
			"the confirmed Chinese mouse hint is exact");
	}

	@Test void spatialInventoryKeySetsStayAlignedAcrossLocales() throws IOException {
		@NotNull Set<@NotNull String> parity = spatialKeys(read("en_us"));
		for (@NotNull String locale : LOCALES) {
			assertEquals(parity, spatialKeys(read(locale)), () -> "spatial inventory key mismatch in " + locale);
		}
	}

	private static @NotNull String requireLiteral(@NotNull JsonObject json, @NotNull String locale,
		@NotNull String key) {
		@NotNull String value = requirePresent(json, locale, key);
		assertFalse(ARGUMENT_PLACEHOLDER.matcher(value).find(),
			() -> "literal inventory label must not be formatted: " + locale + ":" + key);
		return value;
	}

	private static @NotNull String requirePresent(@NotNull JsonObject json, @NotNull String locale,
		@NotNull String key) {
		@Nullable JsonElement element = json.get(key);
		assertNotNull(element, () -> "missing translation: " + locale + ":" + key);
		assertTrue(element.isJsonPrimitive() && element.getAsJsonPrimitive().isString(),
			() -> "translation is not a string: " + locale + ":" + key);
		@NotNull String value = element.getAsString();
		assertFalse(value.isBlank(), () -> "blank translation: " + locale + ":" + key);
		return value;
	}

	/**
	 * Formats with two distinct sentinels so wrong conversions fail, missing or
	 * extra placeholders leave a sentinel absent, and repeated slots repeat it.
	 */
	private static void assertStringArguments(@NotNull String format, @NotNull String description,
		int expectedFirst, int expectedSecond) {
		@NotNull String formatted;
		try {
			formatted = String.format(Locale.ROOT, format, FIRST_SENTINEL, SECOND_SENTINEL);
		} catch (IllegalFormatException error) {
			fail(description + " has an invalid string format: " + error.getMessage());
			return;
		}
		assertEquals(expectedFirst, occurrences(formatted, FIRST_SENTINEL),
			() -> description + " first string slot count: " + formatted);
		assertEquals(expectedSecond, occurrences(formatted, SECOND_SENTINEL),
			() -> description + " second string slot count: " + formatted);
	}

	private static int occurrences(@NotNull String value, @NotNull String token) {
		int count = 0;
		int cursor = 0;
		while ((cursor = value.indexOf(token, cursor)) >= 0) {
			count++;
			cursor += token.length();
		}
		return count;
	}

	private static @NotNull Set<@NotNull String> spatialKeys(@NotNull JsonObject json) {
		@NotNull Set<@NotNull String> keys = new TreeSet<>();
		for (@NotNull String key : json.keySet())
			if (key.startsWith("pingforit.spatial.inventory.")) keys.add(key);
		return keys;
	}

	private static @NotNull JsonObject read(@NotNull String locale) throws IOException {
		try (@Nullable InputStream stream = SpatialInventoryLocalizationTest.class.getClassLoader().getResourceAsStream(
			"assets/pingforit/lang/" + locale + ".json")) {
			assertNotNull(stream);
			return JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}
}
