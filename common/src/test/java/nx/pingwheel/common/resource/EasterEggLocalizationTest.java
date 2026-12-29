package nx.pingwheel.common.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import nx.pingwheel.common.easteregg.EasterEgg;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Follow cue boundaries so even a sub-second message needs a non-blank,
 * argument-free translation in every bundled locale.
 */
@NotNullByDefault
class EasterEggLocalizationTest {
	private static final @NotNull @Unmodifiable List<@NotNull String> LOCALES = List.of(
		"de_de", "en_us", "es_ar", "fr_fr", "pl_pl", "tr_tr", "zh_cn", "zh_tw");
	private static final @NotNull Pattern FORMAT_SPECIFIER = Pattern.compile("%(?:(\\d+)\\$)?([sdf%])");

	@Test
	void everyReachableEasterEggFrameRendersWithoutArgumentsInEveryBundledLocale() throws IOException {
		for (@NotNull String locale : LOCALES) {
			@NotNull JsonObject root = read(locale);
			for (@NotNull EasterEgg script : EasterEgg.values()) {
				if (script == EasterEgg.NONE) continue;
				long elapsed = 0;
				while (elapsed < script.durationMillis()) {
					EasterEgg.@NotNull Frame frame = Objects.requireNonNull(script.frameAt(elapsed));
					assertTrue(frame.durationMillis() > 0, "a cue must advance the timeline");
					elapsed += frame.durationMillis();
					@NotNull String key = frame.translationKey();
					assertTrue(root.has(key), () -> locale + ": missing translation " + key);
					@NotNull JsonElement element = Objects.requireNonNull(root.get(key),
						() -> locale + ": missing translation " + key);
					assertTrue(element.isJsonPrimitive() && element.getAsJsonPrimitive().isString(),
						() -> locale + ": translation is not a string " + key);
					@NotNull String line = element.getAsString();
					assertFalse(line.isBlank(), () -> locale + ": blank translation " + key);
					assertNoArgumentPlaceholders(line, locale + ":" + key);
					@NotNull String rendered = Component.translatableWithFallback(key, line).getString();
					assertFalse(rendered.isBlank(), () -> locale + ":" + key + " renders blank");
					assertEquals(line.replace("%%", "%"), rendered,
						() -> locale + ":" + key + " must render its literal text and percent escapes");
				}
			}
		}
	}

	/** Zero-argument lines may contain Minecraft's literal percent escape but no consuming placeholder. */
	private static void assertNoArgumentPlaceholders(@NotNull String line, @NotNull String description) {
		@NotNull Matcher matcher = FORMAT_SPECIFIER.matcher(line);
		while (matcher.find()) {
			assertEquals("%", matcher.group(2),
				() -> description + " must not require formatting arguments: " + line);
		}
	}

	private static @NotNull JsonObject read(@NotNull String locale) throws IOException {
		@NotNull String resource = "assets/pingforit/lang/" + locale + ".json";
		try (@NotNull InputStream stream = Objects.requireNonNull(
			EasterEggLocalizationTest.class.getClassLoader().getResourceAsStream(resource),
			() -> "missing language resource: " + resource)) {
			return JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}
}
