package nx.pingwheel.common.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import nx.pingwheel.common.client.ClientPingActionDispatcher;
import nx.pingwheel.common.client.MinecraftLocalErrorSink;
import nx.pingwheel.common.config.CooldownFeedbackMode;
import nx.pingwheel.common.interaction.state.PingInteractionAction;
import nx.pingwheel.common.resource.LanguageUtils;
import nx.pingwheel.common.screen.SettingsNavigationModel.Category;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class ClientConfigLocalizationTest {

	private static final Pattern ARGUMENT_PLACEHOLDER = Pattern.compile("%(?:\\d+\\$)?[sdf]");

	private static final List<String> BUNDLED_LOCALES = List.of(
		"de_de", "en_us", "es_ar", "fr_fr", "pl_pl", "tr_tr", "zh_cn", "zh_tw");
	private static final List<String> PING_TYPES = List.of(
		"attention", "danger", "go_to", "loot", "destroy", "take", "request");
	private static final List<String> TEMPLATE_PLACEHOLDERS = List.of(
		"{playerName}", "{pingType}", "{targetName}");
	private static final List<String> SERVER_SETTINGS_KEYS = List.of(
		"settings.pingforit.client_settings",
		"settings.pingforit.server_settings",
		"settings.pingforit.server_settings.loading",
		"settings.pingforit.server_settings.locked",
		"settings.pingforit.server_settings.validation",
		"settings.pingforit.server_settings.confirm.title",
		"settings.pingforit.server_settings.confirm.message",
		"settings.pingforit.server_settings.confirm.discard",
		"settings.pingforit.server_settings.confirm.cancel",
		"settings.pingforit.default_channel_mode",
		"settings.pingforit.default_channel_mode.tooltip",
		"settings.pingforit.player_tracking_enabled",
		"settings.pingforit.player_tracking_enabled.tooltip",
		"settings.pingforit.ms_to_regenerate",
		"settings.pingforit.ms_to_regenerate.tooltip",
		"settings.pingforit.rate_limit",
		"settings.pingforit.rate_limit.tooltip",
		"settings.pingforit.sync_duration",
		"settings.pingforit.sync_duration.tooltip");
	private static final List<String> SETTINGS_NAVIGATION_KEYS = List.of(
		"settings.pingforit.title",
		"settings.pingforit.group.marker_display",
		"settings.pingforit.group.input_timing",
		"settings.pingforit.group.channel",
		"settings.pingforit.group.geometry",
		"settings.pingforit.group.client_config_file",
		"settings.pingforit.group.channel_players",
		"settings.pingforit.group.send_rate",
		"settings.pingforit.group.marker_duration",
		"settings.pingforit.group.wheel_options",
		"settings.pingforit.server_status.loading",
		"settings.pingforit.server_status.permission",
		"settings.pingforit.server_status.unavailable",
		"settings.pingforit.server_status.ready",
		"settings.pingforit.server_status.draft",
		"settings.pingforit.reset_all.server_draft_warning",
		"settings.pingforit.open_client_config",
		"settings.pingforit.open_client_config.tooltip");
	/**
	 * Restart stems, not full phrases: the tooltip may be reworded as long as
	 * every locale still states that external edits need a client restart.
	 */
	private static final @Unmodifiable Map<String, String> EXTERNAL_LIST_RESTART_STEMS = Map.of(
		"de_de", "neustart",
		"en_us", "restart",
		"es_ar", "reinici",
		"fr_fr", "redémarr",
		"pl_pl", "uruchom",
		"tr_tr", "yeniden başlat",
		"zh_cn", "重启",
		"zh_tw", "重新啟動");

	@Test
	void englishLocaleContainsInteractionSettingsAndUnits() throws IOException {
		String enUs;
		try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
			"assets/pingforit/lang/en_us.json")) {
		assertNotNull(stream);
			enUs = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}

		assertContainsKey(enUs, "settings.pingforit.wheel_hold_millis");
		assertContainsKey(enUs, "settings.pingforit.cancel_half_cone_angle_degrees");
		assertContainsKey(enUs, "settings.pingforit.double_click_danger_window_millis");
		assertContainsKey(enUs, "settings.pingforit.double_click_danger_window_millis.tooltip");
		assertContainsKey(enUs, "settings.pingforit.double_click_danger_angle_degrees");
		assertContainsKey(enUs, "settings.pingforit.double_click_danger_angle_degrees.tooltip");
		assertContainsKey(enUs, "value.pingforit.off");
		assertContainsKey(enUs, "settings.pingforit.wheel_inner_radius");
		assertContainsKey(enUs, "settings.pingforit.wheel_outer_radius");
		assertContainsKey(enUs, "settings.pingforit.wheel_opacity");
		assertContainsKey(enUs, "settings.pingforit.wheel_target_opacity");
		assertContainsKey(enUs, "settings.pingforit.wheel_font_size");
		assertContainsKey(enUs, "settings.pingforit.wheel_target_font_size");
		assertContainsKey(enUs, "settings.pingforit.marker_display_duration");
		assertContainsKey(enUs, "settings.pingforit.marker_display_duration.tooltip");
		assertContainsKey(enUs, "value.pingforit.follow_server");
		assertTrue(readTranslation("en_us", "settings.pingforit.marker_display_duration").contains("%s"));
		assertContainsKey(enUs, "settings.pingforit.long_press_compatibility_mode");
		assertContainsKey(enUs, "settings.pingforit.long_press_compatibility_mode.tooltip");
		assertContainsKey(enUs, "settings.pingforit.long_press_compatibility_slice_millis");
		assertContainsKey(enUs, "settings.pingforit.long_press_compatibility_slice_millis.tooltip");
		assertContainsKey(enUs, "settings.pingforit.mark_transparent_blocks");
		assertContainsKey(enUs, "settings.pingforit.mark_blacklisted_targets");
		assertContainsKey(enUs, "settings.pingforit.mark_fluids");
		assertContainsKey(enUs, "settings.pingforit.reset_all");
		assertContainsKey(enUs, "settings.pingforit.reset_all.title");
		assertContainsKey(enUs, "settings.pingforit.reset_all.message");
		assertContainsKey(enUs, "settings.pingforit.open_block_shape_blacklist_config");
		assertContainsKey(enUs, "unit.pingforit.milliseconds");
		assertContainsKey(enUs, "unit.pingforit.seconds");
		assertEquals("%ss", readTranslation("en_us", "unit.pingforit.seconds"));
		assertContainsKey(enUs, "unit.pingforit.degrees");
		assertContainsKey(enUs, "unit.pingforit.pixels");
		assertEquals("%st", readTranslation("en_us", "unit.pingforit.ticks"));
	}

	@Test
	void everyBundledLocaleContainsThePhase13SettingsLabels() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			String contents;
			try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
				"assets/pingforit/lang/" + locale + ".json")) {
				assertNotNull(stream);
				contents = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
			}

			var json = JsonParser.parseString(contents).getAsJsonObject();
			for (String key : java.util.List.of(
				"key.pingforit.toggle_mark_transparent_blocks",
				"key.pingforit.toggle_mark_blacklisted_targets",
				"key.pingforit.toggle_mark_fluids")) {
				nonBlankTranslation(json, locale, key);
			}
			for (String key : java.util.List.of(
				"settings.pingforit.mark_transparent_blocks",
				"settings.pingforit.mark_blacklisted_targets",
				"settings.pingforit.mark_fluids",
				"settings.pingforit.wheel_opacity",
				"settings.pingforit.wheel_target_opacity",
				"settings.pingforit.wheel_font_size",
				"settings.pingforit.wheel_target_font_size",
				"settings.pingforit.marker_display_duration",
				"settings.pingforit.marker_display_duration.tooltip",
				"settings.pingforit.long_press_compatibility_mode",
				"settings.pingforit.long_press_compatibility_mode.tooltip",
				"settings.pingforit.long_press_compatibility_slice_millis",
				"settings.pingforit.long_press_compatibility_slice_millis.tooltip",
				"settings.pingforit.reset_all",
				"settings.pingforit.reset_all.title",
				"settings.pingforit.reset_all.message")) {
				nonBlankTranslation(json, locale, key);
			}
			nonBlankTranslation(json, locale, "settings.pingforit.open_block_shape_blacklist_config");
			for (String key : SERVER_SETTINGS_KEYS) {
				nonBlankTranslation(json, locale, key);
			}
			nonBlankTranslation(json, locale, "unit.pingforit.milliseconds");
			nonBlankTranslation(json, locale, "unit.pingforit.seconds");
			nonBlankTranslation(json, locale, "value.pingforit.follow_server");
				assertTrue(
				json.get("settings.pingforit.long_press_compatibility_slice_millis").getAsString().contains("%s"),
					() -> "compatibility slice must be formatted: " + locale);
			assertTrue(
				json.get("settings.pingforit.wheel_target_opacity").getAsString().contains("%s"),
				() -> "wheel target opacity must be formatted: " + locale);
			assertFalse(json.has("settings.pingforit.wheel_timeout_millis"),
				() -> "retired wheel timeout translation must be absent: " + locale);
			assertFalse(json.has("settings.pingforit.wheel_timeout_millis.tooltip"),
				() -> "retired wheel timeout tooltip must be absent: " + locale);
			nonBlankTranslation(json, locale, "pingforit.spatial.back");
		}
	}

	@Test
	void transparentMarkingKeysReplacePassThroughKeysAndKeepTheSpatialIdentityInEveryLocale() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			for (String key : List.of("key.pingforit.toggle_mark_transparent_blocks",
				"settings.pingforit.mark_transparent_blocks", "notice.pingforit.mark_transparent_blocks",
				"pingforit.spatial.toggle.transparent_blocks",
				"settings.pingforit.mark_transparent_blocks.tooltip")) {
				String label = nonBlankTranslation(json, locale, key);
				assertFalse(ARGUMENT_PLACEHOLDER.matcher(label.replace("%%", "")).find(), locale + ":" + key + " is a literal label");
			}
			// The retired pass-through selection used the inverse meaning. Its
			// resources must stay absent while the current mark-transparent
			// label and tooltip remain present; no translation wording is pinned.
			for (String key : List.of("key.pingforit.toggle_pass_through_transparent_blocks",
				"settings.pingforit.pass_through_transparent_blocks",
				"notice.pingforit.pass_through_transparent_blocks")) {
				assertFalse(json.has(key), locale + ":" + key);
			}
		}
	}

	@Test
	void everyBundledLocaleContainsTheCategorizedSettingsNavigation() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			for (String key : SETTINGS_NAVIGATION_KEYS) {
				nonBlankTranslation(json, locale, key);
			}
			for (Category category : Category.values()) {
				nonBlankTranslation(json, locale, "settings.pingforit.category." + category.id());
				String button = nonBlankTranslation(
					json,
					locale,
					"settings.pingforit.category." + category.id() + ".button");
				assertTrue(button.endsWith("..."),
					() -> "category entrance must advertise navigation: " + locale + ":" + category);
			}
		}
	}

	@Test
	void titleSemanticSegmentsAreLocalizedForEveryBundledLocale() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			String base = nonBlankTranslation(json, locale, "settings.pingforit.title");
			String client = nonBlankTranslation(json, locale, "settings.pingforit.client_settings");
			String server = nonBlankTranslation(json, locale, "settings.pingforit.server_settings");

			assertTrue(base.contains("Ping For It"),
				() -> "the base title must keep the mod brand: " + locale);
			assertFalse(base.equals(client),
				() -> "base and client scope must stay distinct: " + locale);
			assertFalse(base.equals(server),
				() -> "base and server scope must stay distinct: " + locale);
			assertFalse(client.equals(server),
				() -> "client and server scopes must stay distinct: " + locale);
			assertFalse(base.contains("%s"),
				() -> "the base title is a literal segment: " + locale);
			assertFalse(client.contains("%s"),
				() -> "the client scope is a literal segment: " + locale);
			assertFalse(server.contains("%s"),
				() -> "the server scope is a literal segment: " + locale);
			assertFalse(json.has("settings.pingforit.category_title"),
				() -> "the unused two-argument category title format must be removed: " + locale);
		}
	}

	@Test
	void everyBundledLocaleContainsAllEntityBlockRenderModeLabelsAndTooltips() throws IOException {
		List<String> keys = List.of(
			"settings.pingforit.entity_block_render_mode",
			"settings.pingforit.entity_block_render_mode.tooltip",
			"settings.pingforit.entity_block_render_mode.all.tooltip",
			"settings.pingforit.entity_block_render_mode.compatible.tooltip",
			"settings.pingforit.entity_block_render_mode.voxel_shape_only.tooltip",
			"value.pingforit.all",
			"value.pingforit.compatible",
			"value.pingforit.voxel_shape_only");

		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			for (String key : keys) {
				nonBlankTranslation(json, locale, key);
			}
		}
	}

	@Test
	void everyBundledLocaleContainsTheSpatialSelectorSettings() throws IOException {
		@NotNull @Unmodifiable List<@NotNull String> formattedLabels = List.of(
			"settings.pingforit.spatial_selector.gesture_skip_hold_millis",
			"settings.pingforit.spatial_selector.virtual_pointer_sensitivity",
			"settings.pingforit.spatial_selector.inventory_edge_scroll_rate",
			"settings.pingforit.spatial_selector.inventory_wheel_sensitivity",
			"settings.pingforit.spatial_selector.inventory_wheel_acceleration",
			"settings.pingforit.spatial_selector.deadzone",
			"settings.pingforit.spatial_selector.stroke",
			"settings.pingforit.spatial_selector.dwell_millis",
			"settings.pingforit.spatial_selector.root_distance",
			"settings.pingforit.spatial_selector.submenu_radius_scale",
			"settings.pingforit.spatial_selector.inventory_max_width_fraction",
			"settings.pingforit.spatial_selector.inventory_max_height_fraction",
			"settings.pingforit.spatial_selector.hover_millis",
			"settings.pingforit.spatial_selector.trail_length",
			"settings.pingforit.spatial_selector.trail_opacity",
			"settings.pingforit.spatial_selector.precise_capture_period_ticks");
		@NotNull @Unmodifiable List<@NotNull String> booleanLabels = List.of(
			"settings.pingforit.spatial_selector.gesture_skip_hold_enabled",
			"settings.pingforit.spatial_selector.use_system_cursor",
			"settings.pingforit.spatial_selector.escape_cancels_wheel",
			"settings.pingforit.spatial_selector.submenu_hover_enabled",
			"settings.pingforit.spatial_selector.gesture_awareness_enabled",
			"settings.pingforit.spatial_selector.back_gesture_awareness_disabled",
			"settings.pingforit.spatial_selector.show_trail",
			"settings.pingforit.spatial_selector.reduce_motion",
			"settings.pingforit.spatial_selector.high_contrast_enabled",
			"settings.pingforit.spatial_selector.content_intent_enabled");
		@NotNull @Unmodifiable Map<@NotNull String, @NotNull @Unmodifiable List<@NotNull String>> enumChoices = Map.of(
			"settings.pingforit.spatial_selector.wheel_control_mode", List.of("ping_key_only", "ping_key_and_left_click", "left_click_only"),
			"settings.pingforit.spatial_selector.inventory_interaction_mode", List.of("full_mapping", "free"));
		@NotNull Set<@NotNull String> expectedKeys = new java.util.HashSet<>();
		for (@NotNull String key : java.util.stream.Stream.concat(formattedLabels.stream(), booleanLabels.stream()).toList()) {
			expectedKeys.add(key);
			expectedKeys.add(key + ".tooltip");
		}
		for (@NotNull var entry : enumChoices.entrySet()) {
			@NotNull String key = entry.getKey();
			expectedKeys.add(key);
			expectedKeys.add(key + ".tooltip");
			for (@NotNull String choice : entry.getValue()) {
				expectedKeys.add(key + "." + choice + ".tooltip");
			}
		}

		for (@NotNull String locale : BUNDLED_LOCALES) {
			@NotNull JsonObject json = readLocaleJson(locale);
			assertEquals(expectedKeys, json.keySet().stream()
				.filter((@NotNull String key) -> key.startsWith("settings.pingforit.spatial_selector."))
				.collect(Collectors.toSet()), locale);
			nonBlankTranslation(json, locale, "settings.pingforit.group.spatial_selector");
			nonBlankTranslation(json, locale, "unit.pingforit.ticks");
			for (@NotNull String key : expectedKeys) {
				nonBlankTranslation(json, locale, key);
			}
			for (@NotNull String key : formattedLabels) {
				@NotNull String label = nonBlankTranslation(json, locale, key);
				assertEquals(1, countOccurrences(label, "%s"),
					() -> "spatial selector numeric label must be formatted: " + locale + ":" + key);
				assertFalse(label.replace("%s", "").replace("%%", "").contains("%"), locale + ":" + key);
			}
			for (@NotNull String key : booleanLabels) {
				assertFalse(ARGUMENT_PLACEHOLDER.matcher(nonBlankTranslation(json, locale, key).replace("%%", "")).find(), locale + ":" + key);
			}
			for (@NotNull var entry : enumChoices.entrySet()) {
				@NotNull String key = entry.getKey();
				assertFalse(ARGUMENT_PLACEHOLDER.matcher(nonBlankTranslation(json, locale, key).replace("%%", "")).find(), locale + ":" + key);
				for (@NotNull String choice : entry.getValue()) {
					assertFalse(ARGUMENT_PLACEHOLDER.matcher(nonBlankTranslation(json, locale,
						key + "." + choice + ".tooltip").replace("%%", "")).find(), locale + ":" + key + "." + choice);
					assertFalse(ARGUMENT_PLACEHOLDER.matcher(nonBlankTranslation(json, locale,
						"value.pingforit." + choice).replace("%%", "")).find(), locale + ":" + choice);
				}
			}
			for (@NotNull String key : List.of("trail_length", "trail_opacity", "show_trail",
				"inventory_max_width_fraction", "inventory_max_height_fraction", "escape_cancels_wheel")) {
				assertFalse(ARGUMENT_PLACEHOLDER.matcher(nonBlankTranslation(json, locale,
					"settings.pingforit.spatial_selector." + key + ".tooltip").replace("%%", "")).find(), locale + ":" + key);
			}
			for (@NotNull String key : List.of(LanguageUtils.UNIT_POINTS.getKey(), LanguageUtils.UNIT_PERCENT.getKey())) {
				@NotNull String unit = nonBlankTranslation(json, locale, key);
				assertEquals(1, countOccurrences(unit, "%s"), locale + ":" + key);
				assertFalse(unit.replace("%s", "").replace("%%", "").contains("%"), locale + ":" + key);
				String.format(java.util.Locale.ROOT, unit, 73);
			}
		}
	}

	@Test
	void everyExternalListTooltipRequiresRestartingTheClient() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			String tooltip = readTranslation(locale,
				"settings.pingforit.open_client_config.tooltip");
			assertTrue(
				tooltip.toLowerCase(java.util.Locale.ROOT)
					.contains(EXTERNAL_LIST_RESTART_STEMS.get(locale)),
				() -> "external list tooltip must require a client restart: " + locale);
		}
	}

	@Test
	void playerAndTeamSettingsAreFullyTranslatedInPreviouslyIncompleteLocales() throws IOException {
		for (String locale : List.of("zh_cn", "zh_tw", "fr_fr", "pl_pl", "tr_tr")) {
			JsonObject json = readLocaleJson(locale);
			for (String key : List.of(
				"settings.pingforit.player_info_mode",
				"settings.pingforit.player_info_mode.hold.tooltip",
				"settings.pingforit.team_color_mode")) {
				nonBlankTranslation(json, locale, key);
			}
			for (String value : List.of("hold", "always", "compact", "full", "ping_only", "labels_only")) {
				nonBlankTranslation(json, locale, "value.pingforit." + value);
			}
		}
	}

	@Test
	void bundledLocaleFileSetIsIntentional() throws Exception {
		var resource = getClass().getClassLoader().getResource("assets/pingforit/lang");
		assertNotNull(resource);

		Set<String> actualLocales;
		try (var files = Files.list(Path.of(resource.toURI()))) {
			actualLocales = files
				.filter(Files::isRegularFile)
				.map(path -> path.getFileName().toString())
				.filter(name -> name.endsWith(".json"))
				.map(name -> name.substring(0, name.length() - ".json".length()))
				.collect(Collectors.toSet());
		}

		assertEquals(Set.copyOf(BUNDLED_LOCALES), actualLocales);
	}

	@Test
	void everyBundledLocaleContainsCompleteChatLocalization() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			String legacy = nonBlankTranslation(json, locale, "pingforit.chat.pingmsg");
			assertEquals(3, countOccurrences(legacy, "%s"),
				() -> "legacy chat translation must contain exactly three %s placeholders: " + locale);
			assertFalse(legacy.replace("%s", "").contains("%"),
				() -> "legacy chat translation contains an invalid format specifier: " + locale);
			String.format(java.util.Locale.ROOT, legacy, "player", "ping", "target");

			String general = nonBlankTranslation(json, locale, "pingforit.chat.pingmsg.template");
			for (String placeholder : TEMPLATE_PLACEHOLDERS) {
				assertTrue(general.contains(placeholder),
					() -> "missing chat template placeholder for " + locale + ": " + placeholder);
			}

			for (String pingType : PING_TYPES) {
				nonBlankTranslation(json, locale, "pingforit.ping_type." + pingType);
				nonBlankTranslation(json, locale, "pingforit.ping_type." + pingType + ".phrase");
			}
			nonBlankTranslation(json, locale, "pingforit.target.here");
			nonBlankTranslation(json, locale, "pingforit.target.unknown");

			for (var entry : json.entrySet()) {
				String key = entry.getKey();
				if (key.startsWith("pingforit.chat.") && key.endsWith(".template.override")) {
					String override = nonBlankTranslation(json, locale, key);
					for (String placeholder : TEMPLATE_PLACEHOLDERS) {
						assertTrue(override.contains(placeholder),
							() -> "missing override placeholder for " + locale + ": " + key);
					}
				}
			}
		}
	}

	@Test
	void chatRenamedTemplatesLeaveNoOldAliases() throws IOException {
		assertTranslationAbsent("en_us", "pingforit.chat." + "request");
		assertTranslationAbsent("en_us", "pingforit.chat." + "request.template");
		assertTranslationAbsent("zh_cn", "pingforit.chat." + "request");
		assertTranslationAbsent("zh_cn", "pingforit.chat." + "request.template");
	}

	@Test
	void everyBundledLocaleContainsTheLocalizedTargetGoneFeedback() throws IOException {
		String prefixKey = MinecraftLocalErrorSink.PREFIX_KEY;
		String messageKey = PingInteractionAction.TargetGone.TARGET_GONE_MESSAGE_KEY;

		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			assertEquals("[ping for it] ", nonBlankTranslation(json, locale, prefixKey),
				() -> "the local feedback prefix must be the exact marker resource: " + locale);
			nonBlankTranslation(json, locale, messageKey);
		}
	}

	@Test
	void everyBundledLocaleContainsCooldownFeedbackSettingValuesAndMessage() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			for (String key : List.of(
				"settings.pingforit.cooldown_feedback",
				"settings.pingforit.cooldown_feedback.tooltip",
				ClientPingActionDispatcher.CREATE_COOLDOWN_MESSAGE_KEY)) {
				String value = nonBlankTranslation(json, locale, key);
				assertFalse(ARGUMENT_PLACEHOLDER.matcher(value.replace("%%", "")).find(), locale + ":" + key);
			}
			for (CooldownFeedbackMode mode : CooldownFeedbackMode.values()) {
				String value = nonBlankTranslation(json, locale, "value.pingforit." + mode);
				assertFalse(ARGUMENT_PLACEHOLDER.matcher(value.replace("%%", "")).find(), locale + ":" + mode);
			}
		}

		assertEquals("Ping is on cooldown...",
			readTranslation("en_us", ClientPingActionDispatcher.CREATE_COOLDOWN_MESSAGE_KEY));
	}

	@Test
	void wheelClickBindingAndStandaloneConflictWarningAreLocalizedWithoutArguments() throws IOException {
		for (@NotNull String locale : BUNDLED_LOCALES) {
			final @NotNull JsonObject json = readLocaleJson(locale);
			final @NotNull String binding = nonBlankTranslation(json, locale, "key.pingforit.wheel_left_click");
			final @NotNull String warning = nonBlankTranslation(json, locale, "pingforit.wheel.key_conflict");
			assertFalse(ARGUMENT_PLACEHOLDER.matcher(binding).find(), locale);
			assertFalse(ARGUMENT_PLACEHOLDER.matcher(warning).find(), locale);
			assertTrue(warning.startsWith("[Ping for It] "), locale);
			if (locale.equals("zh_cn")) {
				assertEquals("轮盘左键", binding);
				assertEquals("[Ping for It] Ping键和轮盘左键被绑定到相同按键。这可能导致意料之外的行为。", warning);
			}
		}
	}

	@Test
	void doubleClickDangerLabelsAreLocalized() throws IOException {
		for (String locale : BUNDLED_LOCALES) {
			JsonObject json = readLocaleJson(locale);
			for (String key : List.of(
				"settings.pingforit.double_click_danger_window_millis",
				"settings.pingforit.double_click_danger_angle_degrees")) {
				String label = nonBlankTranslation(json, locale, key);
				assertEquals(1, countOccurrences(label, "%s"), locale + ":" + key);
				assertFalse(label.replace("%s", "").replace("%%", "").contains("%"), locale + ":" + key);
			}
			for (String key : List.of(
				"settings.pingforit.double_click_danger_window_millis.tooltip",
				"settings.pingforit.double_click_danger_angle_degrees.tooltip")) {
				assertFalse(ARGUMENT_PLACEHOLDER.matcher(nonBlankTranslation(json, locale, key).replace("%%", "")).find(), locale + ":" + key);
			}
			nonBlankTranslation(json, locale, "value.pingforit.off");
		}

		assertEquals("已关闭", readLocaleJson("zh_cn").get("value.pingforit.off").getAsString());
		assertEquals("Off", readLocaleJson("en_us").get("value.pingforit.off").getAsString());
	}

	private JsonObject readLocaleJson(String locale) throws IOException {
		return JsonParser.parseString(readLocale(locale)).getAsJsonObject();
	}

	private String readLocale(String locale) throws IOException {
		try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
			"assets/pingforit/lang/" + locale + ".json")) {
			assertNotNull(stream);
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String nonBlankTranslation(JsonObject json, String locale, String key) {
		assertTrue(json.has(key), () -> "missing translation: " + locale + ":" + key);
		String value = json.get(key).getAsString();
		assertFalse(value.isBlank(), () -> "blank translation: " + locale + ":" + key);
		return value;
	}

	private static int countOccurrences(String value, String token) {
		int count = 0;
		int index = 0;
		while ((index = value.indexOf(token, index)) >= 0) {
			count++;
			index += token.length();
		}
		return count;
	}

	private String readTranslation(String locale, String key) throws IOException {
		String contents;
		try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
			"assets/pingforit/lang/" + locale + ".json")) {
			assertNotNull(stream);
			contents = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}

		var matcher = Pattern.compile(
			"\\\"" + Pattern.quote(key) + "\\\"\\s*:\\s*\\\"([^\\\"]*)\\\"").matcher(contents);
		assertTrue(matcher.find(), () -> "missing translation: " + locale + ":" + key);
		return matcher.group(1);
	}

	private static void assertContainsKey(String contents, String key) {
		var matcher = Pattern.compile(
			"\\\"" + Pattern.quote(key) + "\\\"\\s*:\\s*\\\"([^\\\"]*)\\\"").matcher(contents);
		assertTrue(matcher.find(), () -> "missing en_us translation: " + key);
		assertFalse(matcher.group(1).isBlank(), () -> "blank en_us translation: " + key);
	}

	private void assertTranslationAbsent(String locale, String key) throws IOException {
		String contents;
		try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
			"assets/pingforit/lang/" + locale + ".json")) {
			assertNotNull(stream);
			contents = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}

		assertTrue(!JsonParser.parseString(contents).getAsJsonObject().has(key),
			() -> "unexpected translation alias: " + locale + ":" + key);
	}
}
