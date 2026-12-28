package nx.pingwheel.common.screen;

import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.narration.NarrationThunk;
import net.minecraft.network.chat.Component;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.CooldownFeedbackMode;
import nx.pingwheel.common.config.DirectionIndicatorPosition;
import nx.pingwheel.common.config.EntityBlockRenderMode;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.PlayerInfoMode;
import nx.pingwheel.common.config.TeamColorMode;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.screen.SettingsNavigationModel.Category;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import static nx.pingwheel.common.screen.SettingsDropdownMenuTest.buttonHint;
import static nx.pingwheel.common.screen.SettingsScreenInputLayoutTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;

/** Mounted client choices: the closed button reports setting help, browsing narrates each candidate, and confirmation changes the button. */
@NotNullByDefault
@ResourceLock("minecraft.client")
@ResourceLock("minecraft.language")
class SettingsEnumOptionTest {
	@Test
	void eachEnumHasOneCaptionAndNarratesTheHighlightedModeBeforeSavingOnlyConfirmedChanges() throws Exception {
		withDropdownScreen((screen, config, saves) -> {
			config.setPlayerInfoMode(PlayerInfoMode.ALWAYS);
			config.setTeamColorMode(TeamColorMode.FULL);
			config.setEntityBlockRenderMode(EntityBlockRenderMode.ALL);
			config.setCooldownFeedback(CooldownFeedbackMode.CHAT);
			config.setDirectionIndicatorPosition(DirectionIndicatorPosition.SCREEN_EDGE);
			final @NotNull var selector = Objects.requireNonNull(config.getSpatialSelector());
			selector.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
			selector.setInventoryInteractionMode(InventoryInteractionMode.FREE);

			keyboardOpenCategory(screen, Category.MARKER_DISPLAY);
			assertChoices(screen, "player_info_mode", config::getPlayerInfoMode, List.of(PlayerInfoMode.values()), saves);
			assertChoices(screen, "team_color_mode", config::getTeamColorMode, List.of(TeamColorMode.values()), saves);
			assertChoices(screen, "direction_indicator_position", config::getDirectionIndicatorPosition,
				List.of(DirectionIndicatorPosition.values()), saves);
			pressKey(screen, GLFW_KEY_ESCAPE);
			keyboardOpenCategory(screen, Category.GEOMETRY_CONFIG);
			assertChoices(screen, "entity_block_render_mode", config::getEntityBlockRenderMode,
				List.of(EntityBlockRenderMode.values()), saves);
			pressKey(screen, GLFW_KEY_ESCAPE);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			assertChoices(screen, "spatial_selector.inventory_interaction_mode", selector::getInventoryInteractionMode,
				List.of(InventoryInteractionMode.values()), saves);
			assertChoices(screen, "spatial_selector.wheel_control_mode", selector::getWheelControlMode,
				List.of(WheelControlMode.PING_KEY_ONLY, WheelControlMode.PING_KEY_AND_LEFT_CLICK, WheelControlMode.LEFT_CLICK_ONLY), saves);
			pressKey(screen, GLFW_KEY_ESCAPE);
			keyboardOpenCategory(screen, Category.CHANNEL_NOTICES);
			assertChoices(screen, "cooldown_feedback", config::getCooldownFeedback, List.of(CooldownFeedbackMode.values()), saves);
		});
	}

	@Test
	void nullEnumSelectionsMountAsDefaultsWithoutExtraSaves() throws Exception {
		withDropdownScreen((screen, config, saves) -> {
			final @NotNull ClientConfig defaults = new ClientConfig();
			config.setPlayerInfoMode(null);
			config.setTeamColorMode(null);
			int initialSaves = saves.getAsInt();
			keyboardOpenCategory(screen, Category.MARKER_DISPLAY);
			assertEquals(caption("settings.pingforit.player_info_mode", defaults.getPlayerInfoMode()),
				dropdown(screen, defaults.getPlayerInfoMode()).getMessage().getString());
			assertEquals(caption("settings.pingforit.team_color_mode", defaults.getTeamColorMode()),
				dropdown(screen, defaults.getTeamColorMode()).getMessage().getString());
			assertEquals(initialSaves, saves.getAsInt());
		});
	}

	private static <E extends Enum<E>> void assertChoices(@NotNull SettingsScreen screen, @NotNull String id,
		@NotNull Supplier<@NotNull E> current, @NotNull @Unmodifiable List<@NotNull E> values, @NotNull IntSupplier saves) {
		final @NotNull String key = "settings.pingforit." + id;
		final @NotNull SettingsDropdownButton<@NotNull E> initialButton = dropdown(screen, current.get());
		keyboardFocus(screen, initialButton);
		assertEquals(settingHelp(key), buttonHint(initialButton));
		for (E value : values) {
			E before = current.get();
			int previousSaves = saves.getAsInt();
			var button = dropdown(screen, before);
			pressKey(screen, GLFW_KEY_ENTER);
			var menu = openMenu(screen, button);
			assertEquals(values, menu.values(), id);
			highlight(screen, menu, value);
			// In Turkish the two Off translations coincide; the pointer still needs its own value key.
			assertEquals(valueText(value), button.choice().valueText().apply(value));
			var spoken = new Narration();
			screen.updateNarratedWidget(spoken);
			assertEquals(caption(key, value), spoken.title.getString());
			assertEquals(help(key, value), spoken.hint);
			assertEquals(before, current.get());
			assertEquals(caption(key, before), button.getMessage().getString());
			assertEquals(previousSaves, saves.getAsInt());

			pressKey(screen, GLFW_KEY_ENTER);
			assertNull(screen.dropdownMenu());
			assertEquals(value, current.get());
			assertEquals(previousSaves + (before == value ? 0 : 1), saves.getAsInt(), id);
			var selected = dropdown(screen, value); // Pointer mode changes rebuild the page.
			String expected = caption(key, value);
			assertEquals(expected, selected.getMessage().getString());
			var closed = new Narration();
			selected.updateNarration(closed);
			assertEquals(Component.translatable("gui.narrate.button", expected).getString(), closed.title.getString());
			assertEquals(settingHelp(key), closed.hint);
		}
	}

	private static Component valueText(Enum<?> value) {
		String prefix = value instanceof DirectionIndicatorPosition
			? "value.pingforit.direction_indicator_position." : "value.pingforit.";
		return Component.translatable(prefix + value.name().toLowerCase(Locale.ROOT));
	}

	private static String caption(String key, Enum<?> value) {
		return Component.translatable(key).getString() + ": " + valueText(value).getString();
	}

	private static @NotNull Component settingHelp(@NotNull String key) {
		return Component.translatable(key + ".tooltip");
	}

	private static @NotNull Component help(@NotNull String key, @NotNull Enum<?> value) {
		final @NotNull String candidateKey = key + "." + value.name().toLowerCase(Locale.ROOT) + ".tooltip";
		if (value == PlayerInfoMode.HOLD) {
			return Component.translatable(candidateKey,
				Component.translatable("key.playerlist"), Component.translatable("key.keyboard.tab"));
		}
		return Component.translatable(candidateKey);
	}

	@NotNullByDefault
	private static final class Narration implements NarrationElementOutput {
		private Component title = Component.empty();
		private Component hint = Component.empty();

		@Override
		public void add(NarratedElementType type, NarrationThunk<?> contents) {
			throw new AssertionError("expected a native narration component for " + type);
		}

		@Override
		public void add(NarratedElementType type, Component contents) {
			if (type == NarratedElementType.TITLE) this.title = contents;
			if (type == NarratedElementType.HINT) this.hint = contents;
		}

		@Override
		public NarrationElementOutput nest() {
			return this;
		}
	}
}
