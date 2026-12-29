package nx.pingwheel.common.screen;

import com.mojang.blaze3d.pipeline.RenderCall;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.SharedConstants;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.FormattedCharSequence;
import nx.pingwheel.common.CommonClient;
import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.ConfigHandler;
import nx.pingwheel.common.config.EasterEggFrequency;
import nx.pingwheel.common.config.InventoryConfigValues;
import nx.pingwheel.common.config.ServerConfigSnapshot;
import nx.pingwheel.common.config.ServerConfigUpdate;
import nx.pingwheel.common.diagnostics.DiagnosticSide;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.monitor.MonitorLabels;
import nx.pingwheel.common.monitor.MonitorSchema.Metric;
import nx.pingwheel.common.screen.SettingsNavigationModel.Category;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static nx.pingwheel.common.screen.SettingsDropdownMenuTest.buttonHint;
import static nx.pingwheel.common.screen.SettingsDropdownMenuTest.menuHint;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_ALT;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_UP;
import static org.lwjgl.glfw.GLFW.GLFW_MOD_ALT;

/** Headless mounted-widget seams with a physical modifier-key read; this is not a live-window or macOS claim. */
@NotNullByDefault
@ResourceLock("minecraft.client")
@ResourceLock("minecraft.language")
class LoggingProfileScreenTest {
	private static final @Unmodifiable List<LoggingProfile> ORDINARY = List.of(LoggingProfile.NORMAL, LoggingProfile.DEEP);
	private static final @Unmodifiable List<LoggingProfile> WITH_ALT = List.of(
		LoggingProfile.NORMAL, LoggingProfile.DEEP, LoggingProfile.DEBUG);
	private static final @NotNull String CLIENT_LOGGING_KEY = "settings.pingforit.logging_profile";
	private static final @NotNull String SERVER_LOGGING_KEY = "settings.pingforit.server_logging_profile";
	private static final @NotNull String EASTER_EGG_SETTING_KEY = "settings.pingforit.easter_egg_frequency";

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void onlyOpeningSamplesPhysicalAltAndOnlyConfirmationEditsTheClient() throws Exception {
		var config = new CountingConfig(LoggingProfile.NORMAL);
		withScreen(config, (screen, client) -> {
			Diagnostics.setProfile(DiagnosticSide.CLIENT, LoggingProfile.NORMAL);
			openCategory(screen, Category.CLIENT_DEBUG);
			focus(screen, loggingProfileButton(screen));
			PhysicalAltKeys.assertReads(0);

			// Stale event flags and a physical Shift are not a physical Alt/Option press.
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_SHIFT);
			assertTrue(screen.keyPressed(GLFW_KEY_SPACE, 0, GLFW_MOD_ALT));
			assertMenu(screen, ORDINARY);
			assertTrue(screen.keyPressed(GLFW_KEY_SPACE, 0, GLFW_MOD_ALT));
			screen.keyReleased(GLFW_KEY_SPACE, 0, GLFW_MOD_ALT);
			assertMenu(screen, ORDINARY);
			PhysicalAltKeys.assertReads(1);

			PhysicalAltKeys.hold(GLFW_KEY_RIGHT_ALT);
			screen.keyPressed(GLFW_KEY_RIGHT_ALT, 0, GLFW_MOD_ALT);
			screen.tick();
			press(screen, GLFW_KEY_DOWN);
			assertEquals(LoggingProfile.DEEP, assertMenu(screen, ORDINARY).highlighted());
			assertEquals(LoggingProfile.NORMAL, config.getLoggingProfile());
			assertEquals(LoggingProfile.NORMAL, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertEquals(0, config.edits);
			assertTrue(screen.keyPressed(GLFW_KEY_ESCAPE, 0, 0));
			assertNull(screen.dropdownMenu());
			assertTrue(screen.keyPressed(GLFW_KEY_ESCAPE, 0, 0), "held Escape must not also leave the category");
			screen.keyReleased(GLFW_KEY_ESCAPE, 0, 0);
			assertLoggingFocused(screen);
			assertEquals(0, config.edits);
			PhysicalAltKeys.assertReads(1);

			press(screen, GLFW_KEY_ENTER);
			assertMenu(screen, WITH_ALT);
			PhysicalAltKeys.assertReads(2);
			PhysicalAltKeys.release();
			screen.keyReleased(GLFW_KEY_RIGHT_ALT, 0, 0);
			screen.tick();
			press(screen, GLFW_KEY_DOWN);
			press(screen, GLFW_KEY_DOWN);
			assertEquals(LoggingProfile.DEBUG, assertMenu(screen, WITH_ALT).highlighted());
			assertEquals(0, config.edits, "highlighting DEBUG after Alt release is not a selection");
			assertEquals(LoggingProfile.NORMAL, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertFalse(monitorHeading(screen));
			assertTrue(screen.keyPressed(GLFW_KEY_ENTER, 0, 0));
			assertNull(screen.dropdownMenu());
			assertEquals(LoggingProfile.DEBUG, config.getLoggingProfile());
			assertEquals(LoggingProfile.DEBUG, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertTrue(monitorHeading(screen));
			assertLoggingFocused(screen);
			assertTrue(screen.keyPressed(GLFW_KEY_ENTER, 0, 0));
			screen.keyReleased(GLFW_KEY_ENTER, 0, 0);
			assertNull(screen.dropdownMenu(), "key repeat cannot reopen the menu on the rebuilt row");
			assertEquals(1, config.edits);
			PhysicalAltKeys.assertReads(2);
			press(screen, GLFW_KEY_ENTER);
			assertMenu(screen, ORDINARY);
			PhysicalAltKeys.assertReads(3);
			press(screen, GLFW_KEY_ESCAPE);
			assertEquals(1, config.edits);
		});
	}

	@Test
	void mouseCanSelectDebugAfterAltReleaseButNavigationAndResizeDoNotCarryTheCandidate() throws Exception {
		var config = new CountingConfig(LoggingProfile.DEEP);
		withScreen(config, (screen, client) -> {
			Diagnostics.setProfile(DiagnosticSide.CLIENT, LoggingProfile.DEEP);
			openCategory(screen, Category.CLIENT_DEBUG);
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			var button = loggingProfileButton(screen);
			click(screen, button.getX() + 3, button.getY() + button.getHeight() / 2.0);
			assertMenu(screen, WITH_ALT);
			PhysicalAltKeys.release();
			assertEquals(0, config.edits);
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertFalse(monitorHeading(screen));
			clickChoice(screen, LoggingProfile.DEBUG);
			assertEquals(1, config.edits);
			assertEquals(LoggingProfile.DEBUG, config.getLoggingProfile());
			assertEquals(LoggingProfile.DEBUG, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertLoggingFocused(screen);
			PhysicalAltKeys.assertReads(1);

			press(screen, GLFW_KEY_ESCAPE);
			openServerDebug(screen, snapshot(true, LoggingProfile.NORMAL));
			click(screen, loggingProfileButton(screen));
			assertMenu(screen, ORDINARY);
			assertFalse(monitorHeading(screen));
			press(screen, GLFW_KEY_ESCAPE);
			press(screen, GLFW_KEY_ESCAPE);
			selectScope(screen, 0);
			openCategory(screen, Category.CLIENT_DEBUG);
			screen.resizeTo(640, 360);
			var reopened = loggingProfileButton(screen);
			click(screen, reopened.getRight() - 3, reopened.getY() + reopened.getHeight() / 2.0);
			assertMenu(screen, ORDINARY);
			assertClientCaption(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen));
			assertEquals(1, config.edits);
			PhysicalAltKeys.assertReads(3);
			press(screen, GLFW_KEY_ESCAPE);
			assertLoggingFocused(screen);
			assertEquals(LoggingProfile.DEBUG, config.getLoggingProfile());
		});
	}

	@Test
	void wheelOverTheClosedLoggingButtonScrollsTheListWithoutReadingAltOrEditing() throws Exception {
		var config = new CountingConfig(LoggingProfile.DEBUG);
		config.setMonitorHudEnabled(true);
		withScreen(config, (screen, client) -> {
			openCategory(screen, Category.CLIENT_DEBUG);
			var button = loggingProfileButton(screen);
			var list = optionsList(screen);
			double before = list.getScrollAmount();
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			client.setLastInputType(InputType.MOUSE);
			assertTrue(screen.mouseScrolled(button.getX() + 5, button.getY() + 5, 0, -1));
			assertTrue(list.getScrollAmount() > before);
			assertNull(screen.dropdownMenu());
			assertEquals(0, config.edits);
			assertTrue(config.isMonitorHudEnabled());
			PhysicalAltKeys.assertReads(0);
		});
	}

	@Test
	void loggingRowsExposeNativeHelpWithoutUnlockOrDebugHints() throws Exception {
		var config = new ClientConfig();
		config.setLoggingProfile(LoggingProfile.NORMAL);
		withScreen(config, (screen, client) -> {
			openCategory(screen, Category.CLIENT_DEBUG);
			assertClientCaption(screen, LoggingProfile.NORMAL);
			assertAltMenuHelp(screen, CLIENT_LOGGING_KEY, WITH_ALT, GLFW_KEY_DOWN);
			assertClientCaption(screen, LoggingProfile.NORMAL);
			// Reopen on the same row without any intervening commit or page rebuild.
			click(screen, loggingProfileButton(screen));
			final @NotNull SettingsDropdownMenu<?> ordinaryMenu = assertMenu(screen, ORDINARY);
			assertEquals(LoggingProfile.NORMAL, ordinaryMenu.highlighted());
			final @NotNull Component ordinaryHelp = menuHint(screen);
			assertEquals(candidateHelp(CLIENT_LOGGING_KEY, LoggingProfile.NORMAL), ordinaryHelp);
			assertNoUnlockHint(ordinaryHelp.getString());
			PhysicalAltKeys.assertReads(2);
			press(screen, GLFW_KEY_ESCAPE);
			press(screen, GLFW_KEY_ESCAPE);
			openServerDebug(screen, snapshot(true, LoggingProfile.DEBUG));
			assertServerCaption(screen, LoggingProfile.DEBUG);
			assertAltMenuHelp(screen, SERVER_LOGGING_KEY, WITH_ALT.reversed(), GLFW_KEY_UP);
		});
	}

	private static void assertAltMenuHelp(@NotNull SettingsScreen screen, @NotNull String settingKey,
		@NotNull @Unmodifiable List<@NotNull LoggingProfile> traversal, int moveKey) {
		final @NotNull Component closedHelp = buttonHint(loggingProfileButton(screen));
		assertEquals(settingHelp(settingKey), closedHelp);
		assertNoUnlockHint(closedHelp.getString());
		PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
		click(screen, loggingProfileButton(screen));
		final @NotNull SettingsDropdownMenu<?> menu = assertMenu(screen, WITH_ALT);
		for (int index = 0; index < traversal.size(); index++) {
			if (index > 0) press(screen, moveKey);
			final @NotNull LoggingProfile profile = traversal.get(index);
			assertEquals(profile, menu.highlighted());
			final @NotNull Component choiceHelp = menuHint(screen);
			assertEquals(candidateHelp(settingKey, profile), choiceHelp);
			assertNoUnlockHint(choiceHelp.getString());
		}
		PhysicalAltKeys.release();
		press(screen, GLFW_KEY_ESCAPE);
	}

	@Test
	void clientRowShowsARealDebugValueAndAppliesClickChangesToConfigAndRuntime() throws Exception {
		var config = new CountingConfig(LoggingProfile.DEBUG);
		config.setMonitorHudEnabled(true);
		config.getMonitorMetrics().setSelected("summary.processing", false);
		withScreen(config, (screen, client) -> {
			Diagnostics.setProfile(DiagnosticSide.CLIENT, LoggingProfile.DEBUG);
			Diagnostics.setProfile(DiagnosticSide.SERVER, LoggingProfile.DEEP);
			openCategory(screen, Category.CLIENT_DEBUG);
			assertClientCaption(screen, LoggingProfile.DEBUG);
			click(screen, loggingProfileButton(screen));
			assertMenu(screen, ORDINARY);
			assertClientCaption(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen));
			assertTrue(config.isMonitorHudEnabled());
			assertEquals(0, config.edits, "an absent current value is not a request to select the first option");
			assertEquals(LoggingProfile.DEBUG, Diagnostics.profile(DiagnosticSide.CLIENT));

			clickChoice(screen, LoggingProfile.NORMAL);
			assertLoggingFocused(screen);
			assertEquals(LoggingProfile.NORMAL, config.getLoggingProfile());
			assertEquals(LoggingProfile.NORMAL, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));
			assertFalse(monitorHeading(screen));
			assertFalse(config.isMonitorHudEnabled());
			assertFalse(config.getMonitorMetrics().isSelected("summary.processing"));

			click(screen, loggingProfileButton(screen));
			clickChoice(screen, LoggingProfile.DEEP);
			assertClientCaption(screen, LoggingProfile.DEEP);
			assertEquals(LoggingProfile.DEEP, config.getLoggingProfile());
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertFalse(monitorHeading(screen));
			assertFalse(config.isMonitorHudEnabled());

			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			click(screen, loggingProfileButton(screen));
			clickChoice(screen, LoggingProfile.DEBUG);
			PhysicalAltKeys.release();
			assertClientCaption(screen, LoggingProfile.DEBUG);
			assertEquals(LoggingProfile.DEBUG, config.getLoggingProfile());
			assertEquals(LoggingProfile.DEBUG, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));
			assertEquals(3, config.edits);
			assertTrue(monitorHeading(screen));
			assertFalse(config.isMonitorHudEnabled(), "re-entering DEBUG never restores the HUD");
			assertFalse(config.getMonitorMetrics().isSelected("summary.processing"));
		});
	}

	@Test
	void loggingRowFollowsTheHandlersReplacementConfigAfterAStaleMigrationSave(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		Files.writeString(path, "{\"pingforit-version\":\"0.4.0-pfi-beta1\",\"loggingProfile\":\"NORMAL\"}\n");
		ConfigHandler<ClientConfig> handler = newClientHandler(path, new AtomicBoolean(true));
		handler.load();
		ClientConfig constructionTimeConfig = handler.getConfig();
		assertEquals(LoggingProfile.NORMAL, constructionTimeConfig.getLoggingProfile());
		withScreen(handler::getConfig, (screen, client) -> {
			openCategory(screen, Category.CLIENT_DEBUG);
			var button = loggingProfileButton(screen);
			assertClientCaption(screen, LoggingProfile.NORMAL);
			focus(screen, button);
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			press(screen, GLFW_KEY_SPACE);
			PhysicalAltKeys.release();
			press(screen, GLFW_KEY_DOWN);
			press(screen, GLFW_KEY_DOWN);
			assertEquals(LoggingProfile.DEBUG, assertMenu(screen, WITH_ALT).highlighted());

			Files.writeString(path, "{\"pingforit-version\":\"0.5.0-pfi-beta1\",\"loggingProfile\":\"DEEP\"}\n");
			assertFalse(handler.saveSafely(), "the stale migration must fail its guarded save");
			ClientConfig replacement = handler.getConfig();
			assertNotSame(constructionTimeConfig, replacement);
			assertSame(screen, client.screen, "the screen remains open after the guarded save failure");
			// The first post-reload input targets the stale popup, not the new row.
			press(screen, GLFW_KEY_ENTER);
			assertNull(screen.dropdownMenu(), "the pending DEBUG choice belonged to the discarded config");
			PhysicalAltKeys.assertReads(1);
			assertEquals(LoggingProfile.DEEP, replacement.getLoggingProfile());
			assertEquals(LoggingProfile.NORMAL, constructionTimeConfig.getLoggingProfile());
			assertNotSame(button, loggingProfileButton(screen));
			assertClientCaption(screen, LoggingProfile.DEEP);
			assertLoggingFocused(screen);

			press(screen, GLFW_KEY_SPACE);
			assertEquals(LoggingProfile.DEEP, assertMenu(screen, ORDINARY).highlighted());
			press(screen, GLFW_KEY_UP);
			press(screen, GLFW_KEY_ENTER);
			assertEquals(LoggingProfile.NORMAL, replacement.getLoggingProfile());
			assertEquals(LoggingProfile.NORMAL, Diagnostics.profile(DiagnosticSide.CLIENT));
			press(screen, GLFW_KEY_SPACE);
			press(screen, GLFW_KEY_DOWN);
			press(screen, GLFW_KEY_ENTER);
			assertEquals(LoggingProfile.DEEP, replacement.getLoggingProfile());
			assertClientCaption(screen, LoggingProfile.DEEP);
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertEquals(LoggingProfile.NORMAL, constructionTimeConfig.getLoggingProfile());

			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			press(screen, GLFW_KEY_SPACE);
			press(screen, GLFW_KEY_DOWN);
			press(screen, GLFW_KEY_ENTER);
			assertEquals(LoggingProfile.DEBUG, replacement.getLoggingProfile());
			assertEquals(LoggingProfile.NORMAL, constructionTimeConfig.getLoggingProfile());
			assertClientCaption(screen, LoggingProfile.DEBUG);
			assertEquals(LoggingProfile.DEBUG, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertLoggingFocused(screen);
		});
	}

	@Test
	void serverRowEditsOnlyTheDraftAndNeverPublishesTheRuntimeProfile() throws Exception {
		var config = new CountingConfig(LoggingProfile.DEEP);
		withScreen(config, (screen, client) -> {
			Diagnostics.setProfile(DiagnosticSide.CLIENT, LoggingProfile.DEEP);
			Diagnostics.setProfile(DiagnosticSide.SERVER, LoggingProfile.DEEP);
			var authoritative = snapshot(true, LoggingProfile.DEEP);
			ServerSettingsModel model = openServerDebug(screen, authoritative);
			assertServerCaption(screen, LoggingProfile.DEEP);
			PhysicalAltKeys.assertReads(0);
			var button = loggingProfileButton(screen);
			click(screen, button.getX() + 3, button.getY() + button.getHeight() / 2.0);
			assertMenu(screen, ORDINARY);
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			press(screen, GLFW_KEY_UP);
			assertEquals(LoggingProfile.NORMAL, assertMenu(screen, ORDINARY).highlighted());
			assertEquals(LoggingProfile.DEEP, model.loggingProfile());
			assertFalse(model.dirty());
			assertTrue(model.updatePlan().isEmpty());
			press(screen, GLFW_KEY_ENTER);
			assertNull(screen.dropdownMenu());
			PhysicalAltKeys.assertReads(1);
			assertEquals(LoggingProfile.NORMAL, model.loggingProfile());
			assertEquals(LoggingProfile.NORMAL, model.updatePlan().orElseThrow().loggingProfile());
			assertEquals(ServerConfigUpdate.LOGGING_PROFILE, model.dirtyFields());
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.CLIENT));

			PhysicalAltKeys.release();
			button = loggingProfileButton(screen);
			click(screen, button.getRight() - 3, button.getY() + button.getHeight() / 2.0);
			assertMenu(screen, ORDINARY);
			clickChoice(screen, LoggingProfile.DEEP);
			assertEquals(LoggingProfile.DEEP, model.loggingProfile());
			assertFalse(model.dirty(), "returning to the snapshot clears the dirty bit");
			assertTrue(model.updatePlan().isEmpty());
			assertLoggingFocused(screen);

			PhysicalAltKeys.hold(GLFW_KEY_RIGHT_ALT);
			press(screen, GLFW_KEY_SPACE);
			assertMenu(screen, WITH_ALT);
			PhysicalAltKeys.assertReads(3);
			PhysicalAltKeys.release();
			screen.keyReleased(GLFW_KEY_RIGHT_ALT, 0, 0);
			press(screen, GLFW_KEY_DOWN);
			assertEquals(LoggingProfile.DEBUG, assertMenu(screen, WITH_ALT).highlighted());
			assertFalse(monitorHeading(screen));
			assertFalse(model.dirty());
			assertServerCaption(screen, LoggingProfile.DEEP);
			press(screen, GLFW_KEY_ENTER);
			assertLoggingFocused(screen);
			assertServerCaption(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen));
			assertEquals(LoggingProfile.DEBUG, model.loggingProfile());
			assertEquals(LoggingProfile.DEBUG, model.updatePlan().orElseThrow().loggingProfile());
			assertEquals(ServerConfigUpdate.LOGGING_PROFILE, model.dirtyFields());
			assertEquals(authoritative, model.authoritative());
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.SERVER));
			assertEquals(LoggingProfile.DEEP, Diagnostics.profile(DiagnosticSide.CLIENT));
			assertEquals(0, config.edits);
			PhysicalAltKeys.assertReads(3);

			press(screen, GLFW_KEY_SPACE);
			assertMenu(screen, ORDINARY);
			assertServerCaption(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen));
			press(screen, GLFW_KEY_ESCAPE);
			assertEquals(LoggingProfile.DEBUG, model.updatePlan().orElseThrow().loggingProfile());
			PhysicalAltKeys.assertReads(4);
		});
	}

	@Test
	void readOnlyServerRowShowsDebugWithoutEditing() throws Exception {
		withScreen(new ClientConfig(), (screen, client) -> {
			ServerSettingsModel model = openServerDebug(screen, snapshot(false, LoggingProfile.DEBUG, true, true));
			var button = loggingProfileButton(screen);
			assertServerCaption(screen, LoggingProfile.DEBUG);
			assertFalse(button.active, "a read-only viewer cannot activate the row");

			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			client.setLastInputType(InputType.MOUSE);
			double x = button.getX() + button.getWidth() / 2.0;
			double y = button.getY() + button.getHeight() / 2.0;
			screen.mouseClicked(x, y, 0);
			screen.mouseReleased(x, y, 0);
			assertNull(screen.dropdownMenu());
			// Simulate retained focus; native dispatch must still reject the disabled row.
			focus(screen, button);
			client.setLastInputType(InputType.KEYBOARD_ARROW);
			screen.keyPressed(GLFW_KEY_SPACE, 0, GLFW_MOD_ALT);
			screen.keyReleased(GLFW_KEY_SPACE, 0, GLFW_MOD_ALT);
			assertNull(screen.dropdownMenu());
			PhysicalAltKeys.assertReads(0);

			assertEquals(LoggingProfile.DEBUG, model.loggingProfile());
			assertTrue(model.previewMonitorEnabled());
			assertTrue(model.trackingMonitorEnabled());
			assertFalse(model.dirty());
			assertTrue(model.updatePlan().isEmpty());
		});
	}

	@Test
	void easterEggFrequencyChoicesFollowOpeningAltAndMoreOftenDraftIndependently() throws Exception {
		withScreen(new ClientConfig(), (@NotNull TestSettingsScreen screen, @NotNull HeadlessMinecraft client) -> {
			final @NotNull ServerSettingsModel model = openServerDebug(screen,
				snapshot(true, LoggingProfile.NORMAL, false, false, EasterEggFrequency.SELDOM));
			@NotNull SettingsDropdownButton<?> button = easterEggButton(screen);
			assertEquals(easterEggCaption(EasterEggFrequency.SELDOM), button.getMessage().getString());
			assertEquals(Component.translatable(EASTER_EGG_SETTING_KEY + ".tooltip"), buttonHint(button));
			focus(screen, button);
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			press(screen, GLFW_KEY_ENTER);
			final @NotNull SettingsDropdownMenu<?> menu = assertEasterMenu(screen, List.of(
				EasterEggFrequency.OFF, EasterEggFrequency.SELDOM, EasterEggFrequency.MORE_OFTEN,
				EasterEggFrequency._DEBUG_FORCE_ALWAYS));
			PhysicalAltKeys.release();
			screen.keyReleased(GLFW_KEY_LEFT_ALT, 0, 0);
			assertEasterMenu(screen, List.of(EasterEggFrequency.OFF, EasterEggFrequency.SELDOM,
				EasterEggFrequency.MORE_OFTEN, EasterEggFrequency._DEBUG_FORCE_ALWAYS));
			highlightEasterChoice(screen, menu, EasterEggFrequency._DEBUG_FORCE_ALWAYS);
			press(screen, GLFW_KEY_ENTER);
			assertEquals(EasterEggFrequency._DEBUG_FORCE_ALWAYS, model.easterEggFrequency());
			assertEquals(easterEggCaption(EasterEggFrequency._DEBUG_FORCE_ALWAYS),
				easterEggButton(screen).getMessage().getString());

			button = easterEggButton(screen);
			click(screen, button);
			assertEasterMenu(screen, List.of(EasterEggFrequency.OFF, EasterEggFrequency.SELDOM,
				EasterEggFrequency.MORE_OFTEN));
			assertEquals(easterEggCaption(EasterEggFrequency._DEBUG_FORCE_ALWAYS), button.getMessage().getString());
			clickEasterChoice(screen, EasterEggFrequency.MORE_OFTEN);
			assertEquals(EasterEggFrequency.MORE_OFTEN, model.easterEggFrequency());

			button = easterEggButton(screen);
			click(screen, button);
			assertEasterMenu(screen, List.of(EasterEggFrequency.OFF, EasterEggFrequency.SELDOM,
				EasterEggFrequency.MORE_OFTEN, EasterEggFrequency.REALLY));
			press(screen, GLFW_KEY_ESCAPE);
			assertNull(screen.dropdownMenu());

			button = easterEggButton(screen);
			focus(screen, button);
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			press(screen, GLFW_KEY_ENTER);
			assertEasterMenu(screen, List.of(EasterEggFrequency.OFF, EasterEggFrequency.SELDOM,
				EasterEggFrequency.MORE_OFTEN, EasterEggFrequency.REALLY, EasterEggFrequency._DEBUG_FORCE_ALWAYS));
			PhysicalAltKeys.release();
			clickEasterChoice(screen, EasterEggFrequency.REALLY);
			assertEquals(EasterEggFrequency.REALLY, model.easterEggFrequency());
			assertEquals(easterEggCaption(EasterEggFrequency.REALLY), easterEggButton(screen).getMessage().getString());
			PhysicalAltKeys.assertReads(4);
		});
	}

	@Test
	void easterEggHelpFollowsHighlightedChoiceAndKeepsUnlockUndisclosed() throws Exception {
		withScreen(new ClientConfig(), (@NotNull TestSettingsScreen screen, @NotNull HeadlessMinecraft client) -> {
			openServerDebug(screen, snapshot(true, LoggingProfile.NORMAL, false, false, EasterEggFrequency.MORE_OFTEN));
			final @NotNull SettingsDropdownButton<?> button = easterEggButton(screen);
			final @NotNull Component settingHelp = Component.translatable(EASTER_EGG_SETTING_KEY + ".tooltip");
			assertEquals(settingHelp, buttonHint(button));
			assertNoUnlockHint(settingHelp.getString());
			focus(screen, button);
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			press(screen, GLFW_KEY_ENTER);
			final @NotNull SettingsDropdownMenu<?> menu = assertEasterMenu(screen, List.of(
				EasterEggFrequency.OFF, EasterEggFrequency.SELDOM, EasterEggFrequency.MORE_OFTEN,
				EasterEggFrequency.REALLY, EasterEggFrequency._DEBUG_FORCE_ALWAYS));
			PhysicalAltKeys.release();
			PhysicalAltKeys.assertReads(1);
			for (final @NotNull EasterEggFrequency value : List.of(EasterEggFrequency.OFF, EasterEggFrequency.SELDOM,
				EasterEggFrequency.MORE_OFTEN, EasterEggFrequency.REALLY, EasterEggFrequency._DEBUG_FORCE_ALWAYS)) {
				highlightEasterChoice(screen, menu, value);
				final @NotNull Component expected = Component.translatable(easterEggValueKey(value) + ".tooltip");
				assertEquals(expected, menuHint(screen), "highlighted help for " + value);
				assertNoUnlockHint(expected.getString());
			}
			press(screen, GLFW_KEY_ESCAPE);
			assertEquals(settingHelp, buttonHint(button));
		});
	}

	@Test
	void readOnlyEasterEggRowShowsHiddenValueWithoutEditingOrUnlocking() throws Exception {
		withScreen(new ClientConfig(), (@NotNull TestSettingsScreen screen, @NotNull HeadlessMinecraft client) -> {
			final @NotNull ServerSettingsModel model = openServerDebug(screen,
				snapshot(false, LoggingProfile.NORMAL, false, false, EasterEggFrequency.REALLY));
			final @NotNull SettingsDropdownButton<?> button = easterEggButton(screen);
			assertFalse(button.active, "a read-only viewer cannot activate the row");
			assertEquals(easterEggCaption(EasterEggFrequency.REALLY), button.getMessage().getString());
			assertEquals(Component.translatable(EASTER_EGG_SETTING_KEY + ".tooltip"), buttonHint(button));

			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			final double x = button.getX() + button.getWidth() / 2.0;
			final double y = button.getY() + button.getHeight() / 2.0;
			screen.mouseClicked(x, y, 0);
			screen.mouseReleased(x, y, 0);
			assertNull(screen.dropdownMenu());
			focus(screen, button);
			client.setLastInputType(InputType.KEYBOARD_ARROW);
			screen.keyPressed(GLFW_KEY_SPACE, 0, GLFW_MOD_ALT);
			screen.keyReleased(GLFW_KEY_SPACE, 0, GLFW_MOD_ALT);
			assertNull(screen.dropdownMenu());
			PhysicalAltKeys.release();
			PhysicalAltKeys.assertReads(0);

			assertEquals(EasterEggFrequency.REALLY, model.easterEggFrequency());
			assertFalse(model.dirty());
			assertTrue(model.updatePlan().isEmpty());
		});
	}

	@Test
	void clientShowEasterEggsToggleStaysLocal() throws Exception {
		final @NotNull ClientConfig config = new ClientConfig();
		config.setShowEasterEggs(false);
		withNativeOptionsScreen(config, (@NotNull TestSettingsScreen screen, @NotNull HeadlessMinecraft client) -> {
			final @NotNull ServerSettingsModel model = serverSettings(screen);
			model.setClientPermission(true);
			final @NotNull ServerConfigSnapshot authoritative = snapshot(true, LoggingProfile.NORMAL, false, false,
				EasterEggFrequency.SELDOM);
			screen.onServerConfigSnapshot(model.beginSessionIfNeeded(), authoritative);
			assertEquals(authoritative, model.authoritative());
			openCategory(screen, Category.CLIENT_DEBUG);
			final @NotNull CycleButton<?> toggle = showEasterEggsToggle(screen);
			assertTrue(toggle.active);
			assertEquals(Boolean.FALSE, toggle.getValue());
			assertEquals(Component.translatable("settings.pingforit.show_easter_eggs.tooltip"), buttonHint(toggle));
			click(screen, toggle);
			assertTrue(config.isShowEasterEggs());
			assertEquals(Boolean.TRUE, toggle.getValue());
			assertEquals(authoritative, model.authoritative());
			assertEquals(EasterEggFrequency.SELDOM, model.easterEggFrequency());
			assertFalse(model.dirty());
			assertTrue(model.updatePlan().isEmpty());
		});
	}

	@Test
	void permissionLossDismissesTheOpenMenuAndRestoresTheReadOnlySnapshot() throws Exception {
		withScreen(new ClientConfig(), (screen, client) -> {
			var model = openServerDebug(screen, snapshot(true, LoggingProfile.DEBUG, true, false));
			click(screen, loggingProfileButton(screen));
			clickChoice(screen, LoggingProfile.NORMAL);
			assertTrue(model.dirty());
			assertFalse(monitorHeading(screen));
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			click(screen, loggingProfileButton(screen));
			final @NotNull ScreenRectangle menu = assertMenu(screen, WITH_ALT).bounds();
			press(screen, GLFW_KEY_DOWN);
			// The mounted headless client has no privileged local player on the next permission check.
			screen.tick();
			assertNull(screen.dropdownMenu());
			assertTrue(model.canView());
			assertFalse(model.canEdit());
			assertFalse(loggingProfileButton(screen).active);
			assertServerCaption(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen));
			int x = menu.left() + menu.width() / 2;
			int y = menu.top() + menu.height() / 2;
			assertTrue(screen.mouseClicked(x, y, 0), "the dismissed menu still owns the press over a disabled row");
			assertTrue(screen.mouseReleased(x, y, 0));
			assertTrue(model.previewMonitorEnabled());
			assertFalse(model.trackingMonitorEnabled());
			assertFalse(model.dirty());
			assertTrue(model.updatePlan().isEmpty());
			PhysicalAltKeys.assertReads(2);
		});
	}

	@Test
	void clientMonitorRowsFollowTheCurrentHandlerDebugValueAndRetainSelections() throws Exception {
		var initial = new ClientConfig();
		initial.setLoggingProfile(LoggingProfile.DEBUG);
		initial.setMonitorHudEnabled(false);
		initial.getMonitorMetrics().setSelected("summary.processing", true);
		var handlerConfig = new AtomicReference<>(initial);
		withScreen(handlerConfig::get, (screen, client) -> {
			openCategory(screen, Category.CLIENT_DEBUG);
			assertTrue(monitorHeading(screen), "the client DEBUG subgroup is visible");
			assertAllClientMetricRows(screen);

			CycleButton<?> hud = monitorToggle(screen, "Monitor HUD");
			assertEquals("Monitor HUD: Disabled", hud.getMessage().getString());
			assertTrue(hud.active, "the HUD switch remains an ordinary editable checkbox");
			CycleButton<?> processing = metricToggle(screen, "summary.processing");
			assertEquals("Processing time: Enabled", processing.getMessage().getString());
			revealListWidget(screen, processing);
			click(screen, processing);
			assertFalse(initial.getMonitorMetrics().isSelected("summary.processing"));
			assertEquals("Processing time: Disabled", processing.getMessage().getString());
			revealListWidget(screen, hud);
			click(screen, hud);
			assertTrue(initial.isMonitorHudEnabled());
			assertEquals("Monitor HUD: Enabled", hud.getMessage().getString());
			revealListWidget(screen, hud);
			click(screen, hud);
			assertFalse(initial.isMonitorHudEnabled());
			assertFalse(initial.getMonitorMetrics().isSelected("summary.processing"),
				"turning the HUD off does not clear metric preferences");
			assertTrue(metricToggle(screen, "summary.processing").active,
				"metric selection is not locked while the HUD is off");

			var replacement = new ClientConfig();
			replacement.setLoggingProfile(LoggingProfile.DEBUG);
			replacement.setMonitorHudEnabled(true);
			replacement.getMonitorMetrics().setSelected("summary.processing", false);
			handlerConfig.set(replacement);
			press(screen, GLFW_KEY_SPACE);
			assertFalse(replacement.isMonitorHudEnabled(),
				"the HUD checkbox toggles the current handler value, not the old page's false value");
			press(screen, GLFW_KEY_SPACE);
			assertTrue(replacement.isMonitorHudEnabled());
			processing = metricToggle(screen, "summary.processing");
			revealListWidget(screen, processing);
			click(screen, processing);
			assertTrue(replacement.getMonitorMetrics().isSelected("summary.processing"));
			assertFalse(initial.getMonitorMetrics().isSelected("summary.processing"),
				"a mounted metric checkbox never writes the replaced construction-time config");
			revealListWidget(screen, processing);
			click(screen, processing);
			press(screen, GLFW_KEY_ESCAPE);
			openCategory(screen, Category.CLIENT_DEBUG);
			assertTrue(monitorHeading(screen));
			assertEquals("Monitor HUD: Enabled", monitorToggle(screen, "Monitor HUD").getMessage().getString(),
				"the monitor row reads the handler's current config object");

			click(screen, loggingProfileButton(screen));
			clickChoice(screen, LoggingProfile.DEEP);
			assertFalse(monitorHeading(screen), "DEEP does not reveal the subgroup");
			assertFalse(replacement.isMonitorHudEnabled(), "leaving DEBUG closes the HUD");
			assertFalse(replacement.getMonitorMetrics().isSelected("summary.processing"));
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			click(screen, loggingProfileButton(screen));
			PhysicalAltKeys.release();
			clickChoice(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen), "returning to DEBUG reveals the subgroup again");
			assertFalse(replacement.isMonitorHudEnabled(), "returning to DEBUG never restores the HUD");
			assertEquals("Processing time: Disabled", metricToggle(screen, "summary.processing").getMessage().getString());

			screen.resizeTo(640, 360);
			assertTrue(monitorHeading(screen));
			assertAllClientMetricRows(screen);
			press(screen, GLFW_KEY_ESCAPE);
			openCategory(screen, Category.CLIENT_DEBUG);
			assertTrue(monitorHeading(screen));
		});
	}

	@Test
	void serverMonitorRowsShowTheDraftAndClearOnDebugExitWithoutApplying() throws Exception {
		withScreen(new ClientConfig(), (screen, client) -> {
			ServerSettingsModel model = openServerDebug(screen, snapshot(true, LoggingProfile.DEEP));
			assertEquals(LoggingProfile.DEEP, model.loggingProfile());
			assertFalse(monitorHeading(screen), "a non-DEBUG draft hides the subgroup");

			model.collapseAndDiscard();
			var authoritative = snapshot(true, LoggingProfile.DEBUG, true, false);
			screen.onServerConfigSnapshot(model.beginExpansion(), authoritative);
			assertTrue(monitorHeading(screen), "an accepted DEBUG snapshot reveals the subgroup");
			assertEquals("Preview monitoring: Enabled", monitorToggle(screen, "Preview monitoring").getMessage().getString());
			assertEquals("Tracking monitoring: Disabled", monitorToggle(screen, "Tracking monitoring").getMessage().getString());

			CycleButton<?> tracking = monitorToggle(screen, "Tracking monitoring");
			assertTrue(tracking.active);
			revealListWidget(screen, tracking);
			click(screen, tracking);
			assertTrue(model.trackingMonitorEnabled());
			assertEquals(authoritative, model.authoritative(), "the draft switch never changes the applied value");
			assertEquals(ServerConfigUpdate.TRACKING_MONITOR_ENABLED, model.dirtyFields());
			click(screen, tracking);
			assertFalse(model.trackingMonitorEnabled());
			assertFalse(model.dirty());

			click(screen, tracking);
			click(screen, loggingProfileButton(screen));
			assertMenu(screen, ORDINARY);
			assertServerCaption(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen));
			assertTrue(model.previewMonitorEnabled());
			assertTrue(model.trackingMonitorEnabled());
			assertEquals(ServerConfigUpdate.TRACKING_MONITOR_ENABLED, model.dirtyFields());
			clickChoice(screen, LoggingProfile.DEEP);
			assertLoggingFocused(screen);
			assertFalse(monitorHeading(screen));
			assertFalse(model.previewMonitorEnabled());
			assertFalse(model.trackingMonitorEnabled());
			assertEquals(ServerConfigUpdate.LOGGING_PROFILE | ServerConfigUpdate.PREVIEW_MONITOR_ENABLED,
				model.dirtyFields(), "leaving DEBUG clears both draft switches against the original snapshot");
			assertEquals(authoritative, model.authoritative());

			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			click(screen, loggingProfileButton(screen));
			PhysicalAltKeys.release();
			clickChoice(screen, LoggingProfile.DEBUG);
			assertTrue(monitorHeading(screen));
			assertFalse(model.previewMonitorEnabled(), "re-entering DEBUG never restores the switches");
			assertFalse(model.trackingMonitorEnabled());
			assertEquals(ServerConfigUpdate.PREVIEW_MONITOR_ENABLED, model.updatePlan().orElseThrow().changedFields());
			assertEquals(authoritative, model.authoritative());
		});
	}

	@Test
	void readOnlyServerMonitorRowsAreVisibleButInertAndUnknownHidesThem() throws Exception {
		withScreen(new ClientConfig(), (screen, client) -> {
			ServerSettingsModel model = openServerDebug(screen, snapshot(false, LoggingProfile.DEBUG, true, false));
			assertTrue(monitorHeading(screen), "a read-only known DEBUG snapshot reveals the values");

			CycleButton<?> preview = monitorToggle(screen, "Preview monitoring");
			CycleButton<?> tracking = monitorToggle(screen, "Tracking monitoring");
			assertEquals("Preview monitoring: Enabled", preview.getMessage().getString());
			assertEquals("Tracking monitoring: Disabled", tracking.getMessage().getString());
			assertFalse(preview.active);
			assertFalse(tracking.active);
			assertFalse(preview.mouseClicked(preview.getX() + 1, preview.getY() + 1, 0));
			assertFalse(tracking.mouseClicked(tracking.getX() + 1, tracking.getY() + 1, 0));
			assertTrue(model.previewMonitorEnabled());
			assertFalse(model.trackingMonitorEnabled());
			assertFalse(model.dirty());

			screen.onServerDisconnected();
			assertFalse(monitorHeading(screen), "an unknown server snapshot renders no monitor rows");
		});
	}

	@Test
	void firstEditableSnapshotCannotRetargetAPressOnTheLoadingPage() throws Exception {
		withScreen(new ClientConfig(), (@NotNull TestSettingsScreen screen, @NotNull HeadlessMinecraft client) -> {
			selectScope(screen, 1);
			connectEditor(client);
			final @NotNull ServerSettingsModel model = serverSettings(screen);
			model.setClientPermission(true);
			long request = model.beginSessionIfNeeded();
			openCategory(screen, Category.SERVER_DEBUG);
			assertTrue(model.loading());
			assertFalse(monitorHeading(screen));
			screen.finishSettingsFrame(RenderCall::execute);

			screen.onServerConfigSnapshot(request, snapshot(true, LoggingProfile.DEBUG, false, true));
			final @NotNull CycleButton<?> preview = monitorToggle(screen, "Preview monitoring");
			assertMonitorPressWaitsForSwap(screen, model, preview.getX() + preview.getWidth() / 2,
				preview.getY() + preview.getHeight() / 2, true);
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void restoringPermissionCannotRetargetAReadOnlyMonitorPress(boolean pressBeforeSwap) throws Exception {
		withScreen(new ClientConfig(), (@NotNull TestSettingsScreen screen, @NotNull HeadlessMinecraft client) -> {
			final @NotNull LocalPlayer player = connectEditor(client);
			final @NotNull ServerSettingsModel model = openServerDebug(screen,
				snapshot(true, LoggingProfile.DEBUG, false, true));
			screen.tick();
			player.setPermissionLevel(2);
			screen.tick();
			assertFalse(model.canEdit());
			screen.finishSettingsFrame(RenderCall::execute);
			final @NotNull CycleButton<?> readOnly = monitorToggle(screen, "Preview monitoring");
			assertFalse(readOnly.active);
			final int x = readOnly.getX() + readOnly.getWidth() / 2;
			final int y = readOnly.getY() + readOnly.getHeight() / 2;
			assertTrue(optionsList(screen).isMouseOver(x, y));

			player.setPermissionLevel(3);
			screen.tick();
			assertMonitorPressWaitsForSwap(screen, model, x, y, pressBeforeSwap);
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void permissionRoundTripCannotRedirectALoggingMenuPressToPreview(boolean dismissedBeforeLoss) throws Exception {
		withScreen(new ClientConfig(), (@NotNull TestSettingsScreen screen, @NotNull HeadlessMinecraft client) -> {
			final @NotNull LocalPlayer player = connectEditor(client);
			final @NotNull ServerSettingsModel model = openServerDebug(screen,
				snapshot(true, LoggingProfile.DEBUG, false, true));
			// The added Easter eggs rows leave no room below the logging row at 426x240,
			// so its menu would open above Preview. A taller viewport keeps that menu over
			// the Preview point used by this permission-swap case.
			screen.resizeTo(640, 360);
			screen.tick();
			PhysicalAltKeys.hold(GLFW_KEY_LEFT_ALT);
			click(screen, loggingProfileButton(screen));
			PhysicalAltKeys.release();
			final @NotNull CycleButton<?> preview = monitorToggle(screen, "Preview monitoring");
			final int x = preview.getX() + preview.getWidth() / 2;
			final int y = preview.getY() + preview.getHeight() / 2;
			assertTrue(assertMenu(screen, WITH_ALT).bounds().containsPoint(x, y), "the menu covers Preview");
			screen.finishSettingsFrame(RenderCall::execute);

			if (dismissedBeforeLoss) press(screen, GLFW_KEY_ESCAPE);
			player.setPermissionLevel(2);
			screen.tick();
			assertNull(screen.dropdownMenu());
			assertFalse(model.canEdit());
			// A queued callback for the read-only page cannot release the newer editable page.
			final @NotNull List<@NotNull RenderCall> previousFrame = new ArrayList<>();
			if (dismissedBeforeLoss) screen.finishSettingsFrame(previousFrame::add);
			player.setPermissionLevel(3);
			screen.tick();
			previousFrame.forEach(RenderCall::execute);
			assertMonitorPressWaitsForSwap(screen, model, x, y, true);
		});
	}

	private static @NotNull LocalPlayer connectEditor(@NotNull Minecraft client) throws ReflectiveOperationException {
		final @NotNull LocalPlayer player = allocate(LocalPlayer.class);
		player.setPermissionLevel(3);
		client.player = player;
		return player;
	}

	private static void assertMonitorPressWaitsForSwap(@NotNull SettingsScreen screen, @NotNull ServerSettingsModel model,
		int x, int y, boolean pressBeforeSwap) {
		assertTrue(model.canEdit());
		assertTrue(monitorToggle(screen, "Preview monitoring").isMouseOver(x, y), "the same point is now editable");
		if (pressBeforeSwap) {
			click(screen, x, y);
			assertMonitorDraftUnchanged(screen, model);
		}

		// RenderSystem.flipFrame polls input before replaying the queue and swapping buffers.
		final @NotNull List<@NotNull RenderCall> queue = new ArrayList<>();
		screen.finishSettingsFrame(queue::add);
		if (pressBeforeSwap) {
			click(screen, x, y);
			assertMonitorDraftUnchanged(screen, model);
			assertTrue(screen.mouseClicked(x, y, 0));
			assertMonitorDraftUnchanged(screen, model);
		}
		queue.forEach(RenderCall::execute);
		if (pressBeforeSwap) {
			assertTrue(screen.mouseDragged(x + 1, y, 0, 1, 0));
			assertTrue(screen.mouseReleased(x + 1, y, 0));
		}
		assertMonitorDraftUnchanged(screen, model);

		click(screen, x, y);
		assertEquals(Boolean.TRUE, monitorToggle(screen, "Preview monitoring").getValue());
		assertTrue(model.previewMonitorEnabled(), "a fresh click at the same point must enable Preview");
		final @NotNull ServerConfigUpdate plan = model.updatePlan().orElseThrow();
		assertEquals(ServerConfigUpdate.PREVIEW_MONITOR_ENABLED, plan.changedFields());
		assertTrue(plan.previewMonitorEnabled());
	}

	private static void assertMonitorDraftUnchanged(@NotNull SettingsScreen screen, @NotNull ServerSettingsModel model) {
		assertFalse(model.previewMonitorEnabled(), "the stale press must not enable Preview");
		assertEquals(Boolean.FALSE, monitorToggle(screen, "Preview monitoring").getValue());
		assertTrue(model.trackingMonitorEnabled());
		assertFalse(model.dirty());
		assertTrue(model.updatePlan().isEmpty());
	}

	@Test
	void clientAndServerMonitorVisibilityDoNotRevealEachOther() throws Exception {
		var config = new ClientConfig();
		config.setLoggingProfile(LoggingProfile.NORMAL);
		withScreen(config, (screen, client) -> {
			ServerSettingsModel model = openServerDebug(screen, snapshot(true, LoggingProfile.DEBUG, false, false));
			assertTrue(monitorHeading(screen), "server DEBUG reveals only the server subgroup");

			click(screen, backButton(screen));
			selectScope(screen, 0);
			openCategory(screen, Category.CLIENT_DEBUG);
			assertFalse(monitorHeading(screen), "a client NORMAL profile hides the client subgroup despite server DEBUG");

			config.setLoggingProfile(LoggingProfile.DEBUG);
			click(screen, backButton(screen));
			openCategory(screen, Category.CLIENT_DEBUG);
			assertTrue(monitorHeading(screen), "client DEBUG reveals the client subgroup independently");
			assertFalse(model.dirty());
		});
	}

	@Test
	void appliedServerOffDoesNotChangeLocalHudOrMetricCheckboxes() throws Exception {
		var config = new ClientConfig();
		config.setLoggingProfile(LoggingProfile.DEBUG);
		config.setMonitorHudEnabled(true);
		config.getMonitorMetrics().setSelected("summary.processing", false);
		withScreen(config, (screen, client) -> {
			ServerSettingsModel model = openServerDebug(screen, snapshot(true, LoggingProfile.DEBUG, true, true));
			model.collapseAndDiscard();
			screen.onServerConfigSnapshot(model.beginExpansion(), snapshot(true, LoggingProfile.DEBUG, false, false));
			assertEquals("Preview monitoring: Disabled", monitorToggle(screen, "Preview monitoring").getMessage().getString());
			assertEquals("Tracking monitoring: Disabled", monitorToggle(screen, "Tracking monitoring").getMessage().getString());
			screen.resizeTo(640, 360);
			assertFalse(model.dirty());
			click(screen, backButton(screen));
			selectScope(screen, 0);
			openCategory(screen, Category.CLIENT_DEBUG);
			assertTrue(config.isMonitorHudEnabled());
			assertEquals("Monitor HUD: Enabled", monitorToggle(screen, "Monitor HUD").getMessage().getString());
			assertEquals("Processing time: Disabled", metricToggle(screen, "summary.processing").getMessage().getString());
			assertTrue(metricToggle(screen, "summary.processing").active);
		});
	}

	@Test
	void replacingTheCurrentHandlerConfigRefreshesDebugMembershipWithoutNavigation() throws Exception {
		var initial = new ClientConfig();
		initial.setLoggingProfile(LoggingProfile.DEBUG);
		var current = new AtomicReference<>(initial);
		withScreen(current::get, (screen, client) -> {
			openCategory(screen, Category.CLIENT_DEBUG);
			assertTrue(monitorHeading(screen));
			var replacement = new ClientConfig();
			replacement.setLoggingProfile(LoggingProfile.DEBUG);
			replacement.setMonitorHudEnabled(true);
			replacement.getMonitorMetrics().setSelected("summary.processing", false);
			current.set(replacement);
			screen.tick();
			assertEquals("Monitor HUD: Enabled", monitorToggle(screen, "Monitor HUD").getMessage().getString());
			assertEquals("Processing time: Disabled", metricToggle(screen, "summary.processing").getMessage().getString(),
				"an equally DEBUG replacement refreshes values without navigating");
			replacement.setLoggingProfile(LoggingProfile.NORMAL);
			screen.tick();
			assertFalse(monitorHeading(screen), "a current non-DEBUG config hides previously mounted monitor rows");
			replacement.setLoggingProfile(LoggingProfile.DEBUG);
			screen.tick();
			assertTrue(monitorHeading(screen));
			assertEquals("Monitor HUD: Disabled", monitorToggle(screen, "Monitor HUD").getMessage().getString());
			assertEquals(LoggingProfile.DEBUG, initial.getLoggingProfile(), "refresh never edits the replaced object");
		});
	}

	private static void press(SettingsScreen screen, int key) {
		Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_ARROW);
		assertTrue(screen.keyPressed(key, 0, 0), "unhandled key: " + key);
		screen.keyReleased(key, 0, 0);
	}

	private static void click(SettingsScreen screen, AbstractWidget widget) {
		click(screen, widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0);
	}

	private static void click(SettingsScreen screen, double x, double y) {
		Minecraft.getInstance().setLastInputType(InputType.MOUSE);
		assertTrue(screen.mouseClicked(x, y, 0), "unhandled click at " + x + ", " + y);
		screen.mouseReleased(x, y, 0);
	}

	/** Keeps a target row fully inside the list viewport when earlier rows push it out. */
	private static void revealListWidget(@NotNull SettingsScreen screen, @NotNull AbstractWidget widget) {
		final @NotNull SettingsScreen.SettingsOptionsList list = optionsList(screen);
		if (widget.getY() < list.getY()) {
			list.setClampedScrollAmount(list.getScrollAmount() - (list.getY() - widget.getY()));
		} else if (widget.getBottom() > list.getBottom()) {
			list.setClampedScrollAmount(list.getScrollAmount() + widget.getBottom() - list.getBottom());
		}
		assertTrue(widget.getY() >= list.getY() && widget.getBottom() <= list.getBottom(),
			"the input target must be completely inside the list viewport");
	}

	private static @NotNull SettingsDropdownMenu<?> assertMenu(@NotNull SettingsScreen screen,
		@NotNull @Unmodifiable List<@NotNull LoggingProfile> expected) {
		return assertMenu(screen, loggingProfileButton(screen), expected,
			"the mounted logging control must open the screen's menu");
	}

	private static @NotNull SettingsDropdownMenu<?> assertMenu(@NotNull SettingsScreen screen,
		@NotNull SettingsDropdownButton<?> owner, @NotNull @Unmodifiable List<@NotNull ?> expected,
		@NotNull String missingMenuMessage) {
		final @Nullable SettingsDropdownMenu<?> menu = screen.dropdownMenu();
		assertNotNull(menu, missingMenuMessage);
		assertSame(owner, menu.owner());
		assertEquals(expected, menu.values());
		return menu;
	}

	private static void clickChoice(@NotNull SettingsScreen screen, @NotNull LoggingProfile profile) {
		clickChoice(screen, loggingProfileButton(screen), profile);
	}

	private static void clickChoice(@NotNull SettingsScreen screen, @NotNull SettingsDropdownButton<?> owner,
		@NotNull Object value) {
		final @Nullable SettingsDropdownMenu<?> menu = screen.dropdownMenu();
		assertNotNull(menu);
		assertSame(owner, menu.owner());
		int index = menu.values().indexOf(value);
		assertTrue(index >= 0, "missing candidate: " + value);
		// The fixture viewport fits the full menu. Aim at the center of the desired visible row.
		final @NotNull ScreenRectangle bounds = menu.bounds();
		click(screen, bounds.left() + bounds.width() / 2.0,
			bounds.top() + (index + 0.5) * bounds.height() / menu.values().size());
		assertNull(screen.dropdownMenu(), "choosing a value dismisses the popup");
	}

	private static void focus(SettingsScreen screen, AbstractWidget widget) {
		List<?> entries = optionsList(screen).children();
		ContainerEventHandler entry = entries.stream().map(ContainerEventHandler.class::cast)
			.filter(candidate -> candidate.children().contains(widget)).findFirst().orElseThrow();
		entry.setFocused(widget);
		optionsList(screen).setFocused(entry);
		screen.setFocused(optionsList(screen));
	}

	private static void assertLoggingFocused(SettingsScreen screen) {
		var current = loggingProfileButton(screen);
		assertSame(optionsList(screen), screen.getFocused());
		ContainerEventHandler entry = assertInstanceOf(ContainerEventHandler.class, optionsList(screen).getFocused());
		assertTrue(optionsList(screen).children().contains(entry));
		assertSame(current, entry.getFocused());
		assertTrue(current.isFocused());
	}

	private static boolean monitorHeading(SettingsScreen screen) {
		return widgets(screen).stream().anyMatch(widget -> hasKey(widget, "settings.pingforit.group.monitor"));
	}

	private static CycleButton<?> monitorToggle(SettingsScreen screen, String label) {
		final String prefix = label + ":";
		return widgets(screen).stream().filter(CycleButton.class::isInstance).map(widget -> (CycleButton<?>) widget)
			.filter(button -> button.getMessage().getString().startsWith(prefix))
			.findFirst().orElseThrow();
	}

	private static CycleButton<?> metricToggle(SettingsScreen screen, String metricId) {
		Metric metric = Objects.requireNonNull(Metric.byId(metricId));
		return metricToggle(screen, metric);
	}

	private static CycleButton<?> metricToggle(SettingsScreen screen, Metric metric) {
		final String prefix = MonitorLabels.metric(metric).getString() + ":";
		return widgets(screen).stream().filter(CycleButton.class::isInstance).map(widget -> (CycleButton<?>) widget)
			.filter(button -> button.getMessage().getString().startsWith(prefix))
			.findFirst().orElseThrow();
	}

	private static void assertAllClientMetricRows(SettingsScreen screen) {
		final @Unmodifiable Set<String> prefixes = Metric.displayMetrics().stream()
			.map(metric -> MonitorLabels.metric(metric).getString() + ":")
			.collect(Collectors.toUnmodifiableSet());
		final long rows = widgets(screen).stream().filter(CycleButton.class::isInstance).map(widget -> (CycleButton<?>) widget)
			.filter(button -> prefixes.stream().anyMatch(prefix -> button.getMessage().getString().startsWith(prefix)))
			.count();
		assertEquals(Metric.displayMetrics().size(), rows,
			"every closed display metric has exactly one native selector row");
	}

	private static void assertNoUnlockHint(String help) {
		assertFalse(help.isBlank(), "native help is still available");
		String normalized = help.toLowerCase(Locale.ROOT);
		assertFalse(normalized.contains("unlock"));
		assertFalse(normalized.contains("shift"));
		assertFalse(normalized.contains("alt"));
		assertFalse(normalized.contains("option"));
		assertFalse(normalized.contains("⌥"));
		assertFalse(normalized.contains("debug"));
	}

	private static ServerConfigSnapshot snapshot(boolean canEdit, LoggingProfile profile) {
		return snapshot(canEdit, profile, false, false);
	}

	private static @NotNull ServerConfigSnapshot snapshot(
		boolean canEdit,
		@NotNull LoggingProfile profile,
		boolean previewMonitorEnabled,
		boolean trackingMonitorEnabled
	) {
		return snapshot(canEdit, profile, previewMonitorEnabled, trackingMonitorEnabled, EasterEggFrequency.SELDOM);
	}

	private static @NotNull ServerConfigSnapshot snapshot(
		boolean canEdit,
		@NotNull LoggingProfile profile,
		boolean previewMonitorEnabled,
		boolean trackingMonitorEnabled,
		@NotNull EasterEggFrequency frequency
	) {
		return new ServerConfigSnapshot(
			canEdit,
			ChannelMode.AUTO,
			true,
			1000,
			5,
			7,
			InventoryConfigValues.defaults(),
			true,
			profile,
			previewMonitorEnabled,
			trackingMonitorEnabled,
			frequency);
	}

	private static ServerSettingsModel openServerDebug(
		SettingsScreen screen,
		ServerConfigSnapshot snapshot
	) {
		selectScope(screen, 1);
		var model = serverSettings(screen);
		model.setClientPermission(true);
		screen.onServerConfigSnapshot(model.beginSessionIfNeeded(), snapshot);
		assertEquals(snapshot, model.authoritative(), "fixture requires a correlated, accepted snapshot");
		openCategory(screen, Category.SERVER_DEBUG);
		return model;
	}

	private static ServerSettingsModel serverSettings(SettingsScreen screen) {
		try {
			var field = SettingsScreen.class.getDeclaredField("serverSettings");
			field.setAccessible(true);
			return Objects.requireNonNull((ServerSettingsModel) field.get(screen));
		} catch (ReflectiveOperationException error) {
			throw new AssertionError(error);
		}
	}

	@SuppressWarnings("unchecked")
	static ConfigHandler<ClientConfig> newClientHandler(Path path, AtomicBoolean failWrites) throws Exception {
		Class<?> backupWriterType = Class.forName("nx.pingwheel.common.config.BackupWriter");
		Class<?> atomicWriterType = Class.forName("nx.pingwheel.common.config.AtomicConfigWriter");
		Object backupWriter = java.lang.reflect.Proxy.newProxyInstance(
			ConfigHandler.class.getClassLoader(), new Class<?>[] {backupWriterType},
			(proxy, method, arguments) -> null);
		Object writer = java.lang.reflect.Proxy.newProxyInstance(
			ConfigHandler.class.getClassLoader(), new Class<?>[] {atomicWriterType},
			(proxy, method, arguments) -> {
				if (failWrites.get()) throw new IOException("injected config write failure");
				Objects.requireNonNull(arguments);
				Files.writeString((Path) arguments[0], (String) arguments[1]);
				return null;
			});
		var constructor = ConfigHandler.class.getDeclaredConstructor(
			Class.class, Path.class, backupWriterType, String.class, atomicWriterType);
		constructor.setAccessible(true);
		return (ConfigHandler<ClientConfig>) constructor.newInstance(
			ClientConfig.class, path, backupWriter, "0.5.0-pfi-beta1", writer);
	}

	private static @NotNull SettingsDropdownButton<?> loggingProfileButton(@NotNull SettingsScreen screen) {
		return dropdownButton(screen, LoggingProfile.class, "exactly one logging header must be mounted");
	}

	private static @NotNull SettingsDropdownButton<?> easterEggButton(@NotNull SettingsScreen screen) {
		return dropdownButton(screen, EasterEggFrequency.class, "exactly one Easter Eggs dropdown must be mounted");
	}

	private static @NotNull SettingsDropdownButton<?> dropdownButton(@NotNull SettingsScreen screen,
		@NotNull Class<?> currentType, @NotNull String mountedMessage) {
		final @NotNull @Unmodifiable List<@NotNull SettingsDropdownButton<?>> buttons = widgets(screen).stream()
			.filter(SettingsDropdownButton.class::isInstance)
			.<SettingsDropdownButton<?>>map(widget -> (SettingsDropdownButton<?>) widget)
			.filter(button -> currentType.isInstance(button.choice().current().get()))
			.toList();
		assertEquals(1, buttons.size(), mountedMessage);
		return buttons.getFirst();
	}

	private static @NotNull CycleButton<?> showEasterEggsToggle(@NotNull SettingsScreen screen) {
		final @NotNull String prefix = Component.translatable("settings.pingforit.show_easter_eggs").getString() + ":";
		final @NotNull @Unmodifiable List<@NotNull CycleButton<?>> toggles = widgets(screen).stream()
			.filter(CycleButton.class::isInstance)
			.<CycleButton<?>>map(widget -> (CycleButton<?>) widget)
			.filter(button -> button.getMessage().getString().startsWith(prefix))
			.toList();
		assertEquals(1, toggles.size(), "exactly one Show Easter Eggs toggle must be mounted");
		return toggles.getFirst();
	}

	private static @NotNull SettingsDropdownMenu<?> assertEasterMenu(@NotNull SettingsScreen screen,
		@NotNull @Unmodifiable List<@NotNull EasterEggFrequency> expected) {
		return assertMenu(screen, easterEggButton(screen), expected,
			"the mounted Easter Eggs control must open the screen's menu");
	}

	private static void highlightEasterChoice(@NotNull SettingsScreen screen, @NotNull SettingsDropdownMenu<?> menu,
		@NotNull EasterEggFrequency target) {
		int index = menu.values().indexOf(target);
		assertTrue(index >= 0, "missing candidate: " + target);
		int delta = index - menu.values().indexOf(menu.highlighted());
		for (int step = 0; step < Math.abs(delta); step++) {
			press(screen, delta > 0 ? GLFW_KEY_DOWN : GLFW_KEY_UP);
		}
		assertEquals(target, menu.highlighted());
	}

	private static void clickEasterChoice(@NotNull SettingsScreen screen, @NotNull EasterEggFrequency frequency) {
		clickChoice(screen, easterEggButton(screen), frequency);
	}

	private static @NotNull String easterEggValueKey(@NotNull EasterEggFrequency frequency) {
		return EASTER_EGG_SETTING_KEY + "." + frequency.name().replaceFirst("^_", "").toLowerCase(Locale.ROOT);
	}

	private static @NotNull String easterEggCaption(@NotNull EasterEggFrequency frequency) {
		return Component.translatable("settings.pingforit.format.name_value",
			Component.translatable(EASTER_EGG_SETTING_KEY),
			Component.translatable(easterEggValueKey(frequency))).getString();
	}

	private static void assertClientCaption(@NotNull SettingsScreen screen, @NotNull LoggingProfile profile) {
		assertCaption(screen, CLIENT_LOGGING_KEY, profile);
	}

	private static void assertServerCaption(@NotNull SettingsScreen screen, @NotNull LoggingProfile profile) {
		assertCaption(screen, SERVER_LOGGING_KEY, profile);
	}

	private static void assertCaption(SettingsScreen screen, String settingKey, LoggingProfile profile) {
		var button = loggingProfileButton(screen);
		assertEquals(profile, button.choice().current().get());
		String setting = Component.translatable(settingKey).getString();
		String value = Component.translatable("value.pingforit." + profile.name().toLowerCase(Locale.ROOT)).getString();
		assertEquals(setting + ": " + value, button.getMessage().getString());
	}

	private static @NotNull Component settingHelp(@NotNull String settingKey) {
		return Component.translatable(settingKey + ".tooltip");
	}

	private static @NotNull Component candidateHelp(@NotNull String settingKey, @NotNull LoggingProfile profile) {
		return Component.translatable(settingKey + "." + profile.name().toLowerCase(Locale.ROOT) + ".tooltip");
	}

	private static void selectScope(SettingsScreen screen, int index) {
		screen.children().stream().filter(TabNavigationBar.class::isInstance).map(TabNavigationBar.class::cast)
			.findFirst().orElseThrow().selectTab(index, false);
	}

	private static void openCategory(SettingsScreen screen, Category category) {
		var target = widgets(screen).stream().filter(Button.class::isInstance).map(Button.class::cast)
			.filter(button -> hasKey(button, "settings.pingforit.category." + category.id() + ".button"))
			.findFirst().orElseThrow();
		focus(screen, target);
		press(screen, GLFW_KEY_SPACE);
	}

	private static Button backButton(SettingsScreen screen) {
		return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
			.filter(button -> button.getMessage().equals(net.minecraft.network.chat.CommonComponents.GUI_BACK))
			.findFirst().orElseThrow();
	}

	private static boolean hasKey(AbstractWidget widget, String key) {
		return widget.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents contents
			&& contents.getKey().equals(key);
	}

	private static SettingsScreen.SettingsOptionsList optionsList(SettingsScreen screen) {
		return screen.children().stream().filter(SettingsScreen.SettingsOptionsList.class::isInstance)
			.map(SettingsScreen.SettingsOptionsList.class::cast).findFirst().orElseThrow();
	}

	private static @Unmodifiable List<AbstractWidget> widgets(SettingsScreen screen) {
		List<?> entries = optionsList(screen).children();
		return entries.stream().map(ContainerEventHandler.class::cast)
			.flatMap(entry -> entry.children().stream()).map(AbstractWidget.class::cast).toList();
	}

	private static void withScreen(@NotNull ClientConfig config, @NotNull ScreenCheck check) throws Exception {
		withScreen(() -> config, check);
	}

	private static void withScreen(
		@NotNull Supplier<ClientConfig> clientConfig,
		@NotNull ScreenCheck check
	) throws Exception {
		withScreen(clientConfig, false, check);
	}

	private static void withNativeOptionsScreen(@NotNull ClientConfig config, @NotNull ScreenCheck check)
		throws Exception {
		withScreen(() -> config, true, check);
	}

	private static void withScreen(
		@NotNull Supplier<ClientConfig> clientConfig,
		boolean nativeOptions,
		@NotNull ScreenCheck check
	) throws Exception {
		var client = allocate(HeadlessMinecraft.class);
		client.setLastInputType(InputType.KEYBOARD_ARROW);
		if (nativeOptions) {
			setField(Minecraft.class, client, "running", true);
			setField(Minecraft.class, client, "options", allocate(HeadlessOptions.class));
		}
		setField(Minecraft.class, client, "soundManager", allocate(SilentSoundManager.class));
		var window = allocate(Window.class);
		setField(Window.class, window, "window", 1L);
		setField(Minecraft.class, client, "window", window);
		var instanceField = Minecraft.class.getDeclaredField("instance");
		instanceField.setAccessible(true);
		@Nullable Object previousClient = instanceField.get(null);
		@Nullable Minecraft previousGame = CommonClient.Game;
		Language previousLanguage = Language.getInstance();
		var currentScreenField = SettingsScreen.class.getDeclaredField("currentSettingsScreen");
		currentScreenField.setAccessible(true);
		@Nullable Object previousScreen = currentScreenField.get(null);
		LoggingProfile previousClientProfile = Diagnostics.profile(DiagnosticSide.CLIENT);
		LoggingProfile previousServerProfile = Diagnostics.profile(DiagnosticSide.SERVER);
		var screen = new TestSettingsScreen(clientConfig);
		try (var ignored = new PhysicalAltKeys()) {
			instanceField.set(null, client);
			CommonClient.Game = client;
			Language.inject(new EnglishLanguage(previousLanguage));
			screen.initialize(client);
			check.run(screen, client);
		} finally {
			screen.removed();
			currentScreenField.set(null, previousScreen);
			Language.inject(previousLanguage);
			CommonClient.Game = previousGame;
			instanceField.set(null, previousClient);
			Diagnostics.setProfile(DiagnosticSide.CLIENT, previousClientProfile);
			Diagnostics.setProfile(DiagnosticSide.SERVER, previousServerProfile);
		}
	}

	private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
		Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
		var unsafeField = unsafeClass.getDeclaredField("theUnsafe");
		unsafeField.setAccessible(true);
		return type.cast(unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafeField.get(null), type));
	}

	private static void setField(Class<?> owner, Object instance, String name, Object value)
		throws ReflectiveOperationException {
		var field = owner.getDeclaredField(name);
		field.setAccessible(true);
		field.set(instance, value);
	}

	@NotNullByDefault
	@FunctionalInterface
	private interface ScreenCheck {
		void run(TestSettingsScreen screen, HeadlessMinecraft client) throws Exception;
	}

	@NotNullByDefault
	private static final class CountingConfig extends ClientConfig {
		private int edits;

		private CountingConfig(LoggingProfile initial) {
			super.setLoggingProfile(initial);
		}

		@Override
		public void setLoggingProfile(@Nullable LoggingProfile profile) {
			this.edits++;
			super.setLoggingProfile(profile);
		}
	}

	@NotNullByDefault
	private static final class TestSettingsScreen extends SettingsScreen {
		private TestSettingsScreen(Supplier<ClientConfig> clientConfig) {
			super(clientConfig, null);
		}

		private void initialize(Minecraft client) {
			this.minecraft = client;
			client.screen = this;
			this.font = new MeasuredFont();
			this.width = 426;
			this.height = 240;
			this.added();
			super.init();
		}

		private void resizeTo(int width, int height) {
			this.resize(this.minecraft, width, height);
		}

		@Override
		boolean hasLiveServerConnection() {
			return this.minecraft.player != null;
		}
	}

	@NotNullByDefault
	private static final class HeadlessMinecraft extends Minecraft {
		private HeadlessMinecraft() {
			super(null);
			throw new AssertionError("allocate without starting Minecraft");
		}
	}

	@NotNullByDefault
	private static final class SilentSoundManager extends SoundManager {
		private SilentSoundManager() {
			super(null);
			throw new AssertionError("allocate without starting the sound engine");
		}

		@Override
		public void play(SoundInstance sound) {
			// Native buttons play a UI click. No audio device is present in this fixture.
		}
	}

	@NotNullByDefault
	private static final class HeadlessOptions extends Options {
		private HeadlessOptions() {
			super(null, new File("."));
			throw new AssertionError("allocate without the native Options lifecycle");
		}

		@Override
		public void save() {
		}
	}

	@NotNullByDefault
	private static final class MeasuredFont extends Font {
		private MeasuredFont() {
			super(ignored -> {
				throw new AssertionError("the fixture must not load or render native glyphs");
			}, false);
		}

		@Override
		public int width(String text) {
			return text.codePointCount(0, text.length()) * 6;
		}

		@Override
		public int width(FormattedText text) {
			return this.width(text.getString());
		}
	}

	@NotNullByDefault
	private static final class EnglishLanguage extends Language {
		private final Language fallback;
		private final @Unmodifiable Map<String, String> translations;

		private EnglishLanguage(Language fallback) throws IOException {
			this.fallback = fallback;
			var loaded = new HashMap<String, String>();
			try (@Nullable InputStream stream = LoggingProfileScreenTest.class
				.getResourceAsStream("/assets/pingforit/lang/en_us.json")) {
				assertNotNull(stream);
				Language.loadFromJson(stream, loaded::put);
			}
			this.translations = Map.copyOf(loaded);
		}

		@Override
		public String getOrDefault(String key, String defaultValue) {
			return this.translations.getOrDefault(key, this.fallback.getOrDefault(key, defaultValue));
		}

		@Override
		public boolean has(String key) {
			return this.translations.containsKey(key) || this.fallback.has(key);
		}

		@Override
		public boolean isDefaultRightToLeft() {
			return false;
		}

		@Override
		public FormattedCharSequence getVisualOrder(FormattedText text) {
			return this.fallback.getVisualOrder(text);
		}
	}
}
