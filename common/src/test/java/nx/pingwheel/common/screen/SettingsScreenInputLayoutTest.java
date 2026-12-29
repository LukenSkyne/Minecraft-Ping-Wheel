package nx.pingwheel.common.screen;

import com.mojang.blaze3d.pipeline.RenderCall;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.SharedConstants;
import net.minecraft.client.GameNarrator;
import net.minecraft.client.InputType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.FormattedCharSequence;
import nx.pingwheel.common.CommonClient;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.ClientConfigBounds;
import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.ConfigHandler;
import nx.pingwheel.common.config.DirectionIndicatorPosition;
import nx.pingwheel.common.config.EntityBlockRenderMode;
import nx.pingwheel.common.config.EntryDwellScale;
import nx.pingwheel.common.config.InventoryConfigValues;
import nx.pingwheel.common.config.InventoryConfigValues.Field;
import nx.pingwheel.common.config.InventoryConfigValues.Value;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.InventoryWheelAccelerationScale;
import nx.pingwheel.common.config.MarkerScale;
import nx.pingwheel.common.config.PlayerInfoMode;
import nx.pingwheel.common.config.ServerConfigSnapshot;
import nx.pingwheel.common.config.ServerConfigUpdate;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.config.TeamColorMode;
import nx.pingwheel.common.config.VirtualPointerSensitivityScale;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.network.ServerConfigUpdateC2SPacket;
import nx.pingwheel.common.presentation.PresentationSettings;
import nx.pingwheel.common.presentation.ServerPresentationPolicyService.RulesView;
import nx.pingwheel.common.presentation.ServerPresentationPolicyService.Status;
import nx.pingwheel.common.presentation.client.ServerPresentationPolicyState;
import nx.pingwheel.common.resource.LanguageUtils;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.Reference;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;

import static nx.pingwheel.common.screen.SettingsDropdownMenuTest.buttonHint;
import static nx.pingwheel.common.screen.SettingsDropdownMenuTest.menuHint;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_TAB;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_UP;

/** Production screen/native input with bundled Turkish text and supplied metrics, not live fonts or a window. */
@NotNullByDefault
@ResourceLock("minecraft.client")
@ResourceLock("minecraft.language")
class SettingsScreenInputLayoutTest {
	private static final String SETTINGS_KEY_PREFIX = "settings.pingforit.";
	private static final String RADIUS_ID = "direction_indicator_radius";
	private static final String ITEM_ICON_VISIBLE_ID = "item_icon_visible";
	private static final String ITEM_ICON_BACKPLATE_VISIBLE_ID = "item_icon_backplate_visible";
	private static final String MARKER_NAME_COLOR_ENABLED_ID = "marker_name_color_enabled";
	private static final String MARKER_CONTENT_COLOR_ENABLED_ID = "marker_content_color_enabled";
	private static final String PRESERVE_COLORED_TARGET_NAMES_ID = "preserve_colored_target_names";
	private static final String MAX_TARGET_INFO_LINES_ID = "max_target_info_lines";
	private static final String OFF_STOP_RADIUS_CONFIG = """
		{"pingforit-version":"0.5.0-pfi-beta1","directionIndicatorPosition":"CROSSHAIR","directionIndicatorRadius":31}
		""";
	private static final @Unmodifiable List<String> INSET_IDS = List.of(
		"safe_zone_top", "safe_zone_bottom", "safe_zone_left", "safe_zone_right");
	private static final String DEADZONE_ID = "spatial_selector.deadzone";
	private static final String STROKE_ID = "spatial_selector.stroke";
	private static final String ROOT_DISTANCE_ID = "spatial_selector.root_distance";
	private static final String PING_DISTANCE_ID = "ping_distance";
	private static final String TARGET_TEXT_SCALE_ID = "ping_target_text_scale";
	private static final String ICON_SCALE_ID = "ping_icon_scale";
	private static final String DISTANCE_TEXT_SCALE_ID = "ping_distance_text_scale";
	private static final String EXTRA_TEXT_SCALE_ID = "ping_extra_text_scale";
	private static final String AUTHOR_LABEL_SCALE_ID = "ping_author_label_scale";
	private static final @Unmodifiable List<String> MARKER_SCALE_IDS = List.of(
		TARGET_TEXT_SCALE_ID, ICON_SCALE_ID, DISTANCE_TEXT_SCALE_ID, EXTRA_TEXT_SCALE_ID, AUTHOR_LABEL_SCALE_ID);
	private static final String HIGH_CONTRAST_ID = "spatial_selector.high_contrast_enabled";
	private static final @NotNull String SUBMENU_HOVER_ID = "spatial_selector.submenu_hover_enabled";
	private static final @NotNull String ESCAPE_CANCELS_WHEEL_ID = "spatial_selector.escape_cancels_wheel";
	private static final @NotNull String USE_SYSTEM_CURSOR_ID = "spatial_selector.use_system_cursor";
	private static final String GESTURE_AWARENESS_ID = "spatial_selector.gesture_awareness_enabled";
	private static final String BACK_GESTURE_EXCEPTION_ID = "spatial_selector.back_gesture_awareness_disabled";
	private static final String SENSITIVITY_ID = "spatial_selector.virtual_pointer_sensitivity";
	private static final BigDecimal OFF_STOP_SENSITIVITY = new BigDecimal("0.63");
	private static final BigDecimal PROJECTED_SENSITIVITY_STOP = new BigDecimal("0.65");
	private static final BigDecimal DRAGGED_SENSITIVITY_STOP = new BigDecimal("1.2");
	private static final String OFF_STOP_SENSITIVITY_CONFIG = """
		{"pingforit-version":"0.5.0-pfi-beta1","spatialSelector":{"virtualPointerSensitivity":0.63}}
		""";
	private static final @NotNull String INVENTORY_EDGE_SCROLL_RATE_ID = "spatial_selector.inventory_edge_scroll_rate";
	private static final @NotNull BigDecimal OFF_STOP_EDGE_SCROLL_RATE = new BigDecimal("1.12");
	private static final @NotNull BigDecimal PROJECTED_EDGE_SCROLL_RATE_STOP = new BigDecimal("1.1");
	private static final @NotNull String INVENTORY_WHEEL_SENSITIVITY_ID = "spatial_selector.inventory_wheel_sensitivity";
	private static final @NotNull String INVENTORY_WHEEL_ACCELERATION_ID = "spatial_selector.inventory_wheel_acceleration";
	private static final @NotNull BigDecimal OFF_STOP_WHEEL_SENSITIVITY = new BigDecimal("0.72");
	private static final @NotNull BigDecimal PROJECTED_WHEEL_SENSITIVITY_STOP = new BigDecimal("0.7");
	private static final @NotNull BigDecimal OFF_STOP_WHEEL_ACCELERATION = new BigDecimal("215");
	private static final @NotNull BigDecimal PROJECTED_WHEEL_ACCELERATION_STOP = new BigDecimal("220");
	private static final String ENTRY_DWELL_ID = "spatial_selector.dwell_millis";
	private static final int ENTRY_DWELL_STOP_COUNT = 31;
	private static final String BACK_DWELL_ID = "spatial_selector.hover_millis";
	private static final int BACK_DWELL_STOP_COUNT = ENTRY_DWELL_STOP_COUNT + 1;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void directMouseSelectionStacksAndPairsTheSameTurkishControlsWithoutIntermediateEdits() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			var list = optionsList(screen);
			var player = dropdown(screen, PlayerInfoMode.HOLD);
			var team = dropdown(screen, TeamColorMode.FULL);
			@Unmodifiable List<AbstractWidget> original = widgets(screen);
			assertEquals("Oyuncu Bilgisi: Basılı Tut", player.getMessage().getString());
			assertEquals("Takım Rengi: Tam", team.getMessage().getString());
			assertPaired(screen, player, team);
			double initialScroll = scrollToVisibleListWidget(list, team, 25);
			assertTrue(initialScroll >= 25.0, "the gesture must start from a scrolled viewport");

			// The caption itself, not just an arrow at the right edge, opens the menu.
			click(screen, team);
			var menu = openMenu(screen, team);
			assertGestureCancelled(screen);
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(0, fixture.config().teamEdits);
			assertEquals(0, fixture.options().saves);
			assertPaired(screen, player, team);
			fixture.options().onSave = () -> {
				assertEquals(TeamColorMode.LABELS_ONLY, fixture.config().getTeamColorMode());
				assertPaired(screen, player, team, "native callbacks must finish before the row moves");
			};

			clickOption(screen, menu, TeamColorMode.LABELS_ONLY);

			assertEquals(TeamColorMode.LABELS_ONLY, fixture.config().getTeamColorMode());
			assertEquals("Takım Rengi: Yalnızca Etiketler", team.getMessage().getString());
			assertGestureCancelled(screen);
			assertStacked(screen, player, team);
			assertSame(list, optionsList(screen));
			assertEquals(original, widgets(screen), "reflow must retain every widget in its original order");
			assertFocused(screen, team);
			assertEquals(initialScroll, list.getScrollAmount(), "a new physical row must not reset the retained viewport");
			assertEquals(1, fixture.config().teamEdits, "jumping over two items invokes only the destination setter");
			assertEquals(1, fixture.options().saves);

			fixture.options().onSave = null;
			double stackedScroll = scrollToVisibleListWidget(list, team, 50);
			click(screen, team);
			clickOption(screen, openMenu(screen, team), TeamColorMode.LABELS_ONLY);
			assertEquals(1, fixture.config().teamEdits, "choosing the current item is not an edit");
			assertEquals(1, fixture.options().saves);
			click(screen, team);
			clickOption(screen, openMenu(screen, team), TeamColorMode.FULL);

			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(PlayerInfoMode.HOLD, fixture.config().getPlayerInfoMode());
			assertPaired(screen, player, team);
			assertFocused(screen, team);
			assertEquals(original, widgets(screen));
			assertTrue(list.getScrollAmount() > 0, "re-pairing may clamp scroll to the shorter list, not reset it");
			assertEquals(Math.min(stackedScroll, list.getMaxScroll()), list.getScrollAmount());
			assertEquals(2, fixture.config().teamEdits, "geometry must not invoke another option setter");
			assertEquals(2, fixture.options().saves, "geometry must not invoke another native save callback");
		});
	}

	@ParameterizedTest
	@ValueSource(ints = {GLFW_KEY_ENTER, GLFW_KEY_SPACE, GLFW_KEY_KP_ENTER})
	void activationHeldBeforeMouseOpenCannotConfirmTheNewHighlight(int key) throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			var team = dropdown(screen, TeamColorMode.FULL);
			scrollToVisibleListWidget(optionsList(screen), team, 25);
			screen.clearFocus();
			screen.keyPressed(key, 0, 0);
			assertNull(screen.dropdownMenu());
			click(screen, team);
			var menu = openMenu(screen, team);
			highlight(screen, menu, TeamColorMode.PING_ONLY);

			assertTrue(screen.keyPressed(key, 0, 0), "the original press is still held");
			assertSame(menu, screen.dropdownMenu());
			screen.keyReleased(key, 0, 0);
			assertSame(menu, screen.dropdownMenu());
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(0, fixture.config().teamEdits);
			assertEquals(0, fixture.options().saves);
			pressKey(screen, key);
			assertNull(screen.dropdownMenu());
			assertEquals(TeamColorMode.PING_ONLY, fixture.config().getTeamColorMode());
			assertEquals(1, fixture.config().teamEdits);
			assertEquals(1, fixture.options().saves);
		});
	}

	@ParameterizedTest
	@ValueSource(ints = {GLFW_KEY_ENTER, GLFW_KEY_SPACE, GLFW_KEY_KP_ENTER})
	void heldActivationCannotConfirmOrReopenUntilReleasedAndReflowWaitsForOutermostDispatch(int key) throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			var list = optionsList(screen);
			var player = dropdown(screen, PlayerInfoMode.HOLD);
			var team = dropdown(screen, TeamColorMode.FULL);
			Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_ARROW);
			focus(screen, team);
			double initialScroll = scrollToVisibleListWidget(list, team, 25);
			fixture.options().onSave = () -> {
				assertEquals(TeamColorMode.LABELS_ONLY, fixture.config().getTeamColorMode());
				assertPaired(screen, player, team);
				assertFalse(screen.keyPressed(0, 0, 0), "a nested native dispatch is not a completed outer gesture");
				assertPaired(screen, player, team, "the nested dispatch must not reflow its caller's row");
			};

			assertTrue(screen.keyPressed(key, 0, 0));
			var menu = openMenu(screen, team);
			assertTrue(screen.keyPressed(key, 0, 0));
			assertSame(menu, screen.dropdownMenu(), "a repeat cannot confirm the current item");
			highlight(screen, menu, TeamColorMode.LABELS_ONLY);
			assertTrue(screen.keyPressed(key, 0, 0));
			assertSame(menu, screen.dropdownMenu(), "releasing arrows does not release the activation key");
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(0, fixture.config().teamEdits);
			assertEquals(0, fixture.options().saves);
			assertEquals(initialScroll, list.getScrollAmount());
			screen.keyReleased(key, 0, 0);

			assertTrue(screen.keyPressed(key, 0, 0));
			assertNull(screen.dropdownMenu());
			assertStacked(screen, player, team);
			assertFocused(screen, team);
			assertTrue(screen.keyPressed(key, 0, 0));
			assertNull(screen.dropdownMenu(), "a held confirmation must not reopen the owner");
			screen.keyReleased(key, 0, 0);
			assertEquals(1, fixture.config().teamEdits);
			assertEquals(1, fixture.options().saves);
			fixture.options().onSave = null;
			double stackedScroll = list.getScrollAmount();
			selectByKey(screen, TeamColorMode.FULL);
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertPaired(screen, player, team);
			assertFocused(screen, team);
			assertEquals(Math.min(stackedScroll, list.getMaxScroll()), list.getScrollAmount());
			assertEquals(2, fixture.config().teamEdits);
			assertEquals(2, fixture.options().saves);
		});
	}

	@Test
	void completedWheelDispatchRechecksProgrammaticCaptionsWithoutTurningListScrollIntoAnEnumEdit() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			var list = optionsList(screen);
			var player = dropdown(screen, PlayerInfoMode.HOLD);
			var team = dropdown(screen, TeamColorMode.FULL);
			focus(screen, team);
			double initialScroll = scrollToVisibleListWidget(list, team, 25);
			assertTrue(initialScroll < list.getMaxScroll(), "the wheel gesture must have room to scroll down");

			team.setMessage(team.choice().caption().apply(TeamColorMode.LABELS_ONLY));
			assertPaired(screen, player, team, "a programmatic message change alone must not reflow during input");
			assertTrue(screen.mouseScrolled(team.getX() + 5, team.getY() + 5, 0, -1));

			assertStacked(screen, player, team);
			assertFocused(screen, team);
			double stackedScroll = list.getScrollAmount();
			assertTrue(stackedScroll > initialScroll, "the native list still owns wheel scrolling");
			team.setMessage(team.choice().caption().apply(TeamColorMode.FULL));
			assertTrue(screen.mouseScrolled(player.getX() + 5, player.getY() + 5, 0, 1));
			assertPaired(screen, player, team);
			assertFocused(screen, team);
			assertTrue(list.getScrollAmount() < stackedScroll, "the reverse wheel gesture must also scroll the list");
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(0, fixture.config().teamEdits);
			assertEquals(0, fixture.options().saves);
		});
	}

	@Test
	void tabContinuesTraversalButOutsideClicksAndHeldEscapeCancelWithoutActingOnThePage() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			var player = dropdown(screen, PlayerInfoMode.HOLD);
			var team = dropdown(screen, TeamColorMode.FULL);
			keyboardFocus(screen, player);
			pressEnter(screen);
			highlight(screen, openMenu(screen, player), PlayerInfoMode.COMPACT);
			Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_TAB);
			screen.keyPressed(GLFW_KEY_TAB, 0, 0);
			screen.keyReleased(GLFW_KEY_TAB, 0, 0);
			assertNull(screen.dropdownMenu());
			assertFocused(screen, team);
			assertEquals(PlayerInfoMode.HOLD, fixture.config().getPlayerInfoMode());

			pressEnter(screen);
			highlight(screen, openMenu(screen, team), TeamColorMode.PING_ONLY);
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertNull(screen.dropdownMenu());
			assertSame(team, dropdown(screen, TeamColorMode.FULL), "the outside click must not also activate Back");
			int x = team.getRight() - 5;
			int y = team.getY() + team.getHeight() / 2;
			assertTrue(screen.mouseClicked(x, y, 0), "the arrow edge opens the same menu as the caption");
			screen.mouseReleased(x, y, 0);
			var menu = openMenu(screen, team);
			screen.mouseMoved(menu.bounds().left() + 5, menu.bounds().bottom() - team.getHeight() / 2.0);
			assertEquals(TeamColorMode.LABELS_ONLY, menu.highlighted());
			assertEquals(Component.translatable("settings.pingforit.team_color_mode.labels_only.tooltip"), menuHint(screen));
			pressEscape(screen);
			assertNull(screen.dropdownMenu());
			assertEquals(Component.translatable("settings.pingforit.team_color_mode.tooltip"), buttonHint(team));
			pressEscape(screen);
			assertFocused(screen, team);
			releaseEscape(screen);
			pressKey(screen, GLFW_KEY_ESCAPE);
			assertNotNull(primaryButton(screen, CommonComponents.GUI_DONE), "a fresh Escape now returns to the overview");
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(0, fixture.config().teamEdits);
			assertEquals(0, fixture.options().saves);
			assertEquals(0, screen.saveAttempts);
		});
	}

	@Test
	void rebuildBeforeMouseDownCannotRedirectAPopupClickToTheNewBackplateToggle(@TempDir Path directory) throws Exception {
		var handler = loadedClientHandler(directory.resolve("client.json"), new AtomicBoolean(false), """
			{"pingforit-version":"0.5.0-pfi-beta1","directionIndicatorPosition":"SCREEN_EDGE",
			 "itemIconVisible":true,"itemIconBackplateVisible":true}
			""");
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			@NotNull var list = optionsList(screen);
			@NotNull var indicator = dropdown(screen, DirectionIndicatorPosition.SCREEN_EDGE);
			// Align the row with the viewport top so the full menu opens downward over the next row.
			scrollToVisibleListWidget(list, indicator,
				(int) (list.getScrollAmount() + indicator.getY() - list.getY()));
			var original = keyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID, CycleButton.class);
			click(screen, indicator);
			@NotNull var menu = openMenu(screen, indicator);
			int x = menu.bounds().left() + menu.bounds().width() / 2;
			int y = original.getY() + original.getHeight() / 2;
			assertTrue(menu.bounds().containsPoint(x, y), "the old menu must cover the toggle row");
			screen.mouseMoved(x, y);
			assertNotEquals(DirectionIndicatorPosition.SCREEN_EDGE, menu.highlighted(),
				"the pointer is over an alternative in the old menu");

			// Replace the tree before dispatch, with no intervening frame to show the exposed toggle.
			handler.load();
			screen.tick();
			assertNull(screen.dropdownMenu());
			var replacement = keyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID, CycleButton.class);
			assertNotSame(original, replacement);
			assertTrue(replacement.isMouseOver(x, y), "the old candidate now covers an active, clickable toggle");
			assertTrue(screen.mouseClicked(x, y, 0));
			assertTrue(screen.mouseReleased(x, y, 0));
			assertGestureCancelled(screen);
			assertTrue(handler.getConfig().isItemIconBackplateVisible());
			assertEquals(DirectionIndicatorPosition.SCREEN_EDGE, handler.getConfig().getDirectionIndicatorPosition());
			assertEquals(0, fixture.options().saves);
			assertTrue(screen.mouseClicked(x, y, 0));
			screen.mouseReleased(x, y, 0);
			assertFalse(handler.getConfig().isItemIconBackplateVisible(), "a fresh click at the same point edits the toggle");
			assertEquals(1, fixture.options().saves);
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void resizeInvalidatesTheOldMenuAndWheelOrThumbScrollOnlyTheReopenedMenuUntilAClick(boolean dragThumb) throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			var team = dropdown(screen, TeamColorMode.FULL);
			keyboardFocus(screen, team);
			pressEnter(screen);
			var old = openMenu(screen, team);
			highlight(screen, old, TeamColorMode.DISABLED);
			screen.resize(Minecraft.getInstance(), 426, 140);
			assertNull(screen.dropdownMenu());
			old.confirm();
			assertEquals(0, fixture.config().teamEdits, "a stale popup must not write through a retained button");

			var list = optionsList(screen);
			double scroll = scrollToVisibleListWidget(list, team, 25);
			assertTrue(scroll < list.getMaxScroll(), "the page has room to scroll independently of the popup");
			click(screen, team);
			var menu = openMenu(screen, team);
			var bounds = menu.bounds();
			assertTrue(bounds.height() < old.bounds().height(), "only part of the menu fits after resize");
			double x = bounds.left() + bounds.width() / 2.0;
			double y = bounds.bottom() - team.getHeight() / 2.0;
			if (dragThumb) {
				// The first item is selected: grab just inside the upper right frame, regardless of thumb size.
				int trackX = bounds.right() - 2;
				int from = bounds.top() + 2;
				int to = bounds.bottom() - 2;
				assertTrue(screen.mouseClicked(trackX, from, 0));
				assertSame(menu, screen.dropdownMenu());
				assertTrue(screen.mouseDragged(trackX, to, 0, 0, to - from));
				assertTrue(screen.mouseReleased(trackX, to, 0));
				assertGestureCancelled(screen);
				screen.mouseMoved(x, y);
				assertEquals(TeamColorMode.LABELS_ONLY, menu.highlighted(), "release lets the pointer preview rows again");
			} else {
				for (int i = 0; i < menu.values().size(); i++) assertTrue(screen.mouseScrolled(x, y, 0, -1));
			}
			assertSame(menu, screen.dropdownMenu());
			assertFocused(screen, team);
			assertEquals(scroll, list.getScrollAmount());
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(0, fixture.config().teamEdits);
			assertEquals(0, fixture.options().saves);
			assertTrue(screen.mouseClicked(x, y, 0));
			screen.mouseReleased(x, y, 0);
			assertNull(screen.dropdownMenu());
			assertEquals(TeamColorMode.LABELS_ONLY, fixture.config().getTeamColorMode(),
				"the bottom visible row must now hit the last item, not the old unscrolled item");
			assertEquals(1, fixture.config().teamEdits);
			assertEquals(1, fixture.options().saves);
		});
	}

	@Test
	void indicatorModeRebuildsAfterNativeDispatchAndRetainsHiddenValuesThroughDone(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		String source = """
			{"pingforit-version":"0.5.0-pfi-beta1","directionIndicatorPosition":"OFF","directionIndicatorRadius":31,
			 "safeZoneTop":11,"safeZoneBottom":62,"safeZoneLeft":17,"safeZoneRight":45}
			""";
		var handler = loadedClientHandler(path, new AtomicBoolean(false), source);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var config = handler.getConfig();
			openMarkers(screen);
			var list = optionsList(screen);
			var off = dropdown(screen, DirectionIndicatorPosition.OFF);
			assertIndicatorSliders(screen, List.of());
			double scroll = scrollToVisibleListWidget(list, off, 25);
			assertTrue(scroll >= 25.0, "the mode row starts from a scrolled viewport");
			fixture.options().onSave = () -> {
				assertEquals(DirectionIndicatorPosition.CROSSHAIR, config.getDirectionIndicatorPosition());
				assertSame(off, dropdown(screen, DirectionIndicatorPosition.CROSSHAIR),
					"the native callback must finish before replacing the focused tree");
				assertIndicatorSliders(screen, List.of());
			};

			click(screen, off);
			assertIndicatorSliders(screen, List.of());
			clickOption(screen, openMenu(screen, off), DirectionIndicatorPosition.CROSSHAIR);
			fixture.options().onSave = null;
			assertNotSame(off, dropdown(screen, DirectionIndicatorPosition.CROSSHAIR));
			assertFocused(screen, dropdown(screen, DirectionIndicatorPosition.CROSSHAIR));
			assertSame(list, optionsList(screen));
			assertEquals(scroll, list.getScrollAmount(), "the rebuilt page retains the scrolled viewport");
			assertGestureCancelled(screen);
			assertIndicatorSliders(screen, List.of(RADIUS_ID));
			var radius = assertPixelCaption(screen, RADIUS_ID, 31);
			scrollToVisibleListWidget(list, radius, 25);
			clickSliderEndpoint(screen, radius, false);
			assertEquals(20, config.getDirectionIndicatorRadius());
			clickSliderEndpoint(screen, radius, true);
			assertEquals(500, config.getDirectionIndicatorRadius());

			var crosshair = dropdown(screen, DirectionIndicatorPosition.CROSSHAIR);
			keyboardFocus(screen, crosshair);
			double beforeEdge = scrollToVisibleListWidget(list, crosshair, 25);
			selectByKey(screen, DirectionIndicatorPosition.SCREEN_EDGE);
			assertEquals(DirectionIndicatorPosition.SCREEN_EDGE, config.getDirectionIndicatorPosition());
			assertIndicatorSliders(screen, INSET_IDS);
			assertFocused(screen, dropdown(screen, DirectionIndicatorPosition.SCREEN_EDGE));
			assertEquals(beforeEdge, list.getScrollAmount());
			var top = assertPixelCaption(screen, "safe_zone_top", 11);
			assertPixelCaption(screen, "safe_zone_bottom", 62);
			assertPixelCaption(screen, "safe_zone_left", 17);
			assertPixelCaption(screen, "safe_zone_right", 45);
			scrollToVisibleListWidget(list, top, 25);
			clickSliderEndpoint(screen, top, false);
			assertEquals(5, config.getSafeZoneTop());

			keyboardFocus(screen, dropdown(screen, DirectionIndicatorPosition.SCREEN_EDGE));
			selectByKey(screen, DirectionIndicatorPosition.OFF);
			assertEquals(DirectionIndicatorPosition.OFF, config.getDirectionIndicatorPosition());
			assertIndicatorSliders(screen, List.of());
			assertFocused(screen, dropdown(screen, DirectionIndicatorPosition.OFF));
			selectByKey(screen, DirectionIndicatorPosition.CROSSHAIR);
			assertIndicatorSliders(screen, List.of(RADIUS_ID));
			assertPixelCaption(screen, RADIUS_ID, 500);
			selectByKey(screen, DirectionIndicatorPosition.SCREEN_EDGE);
			assertIndicatorSliders(screen, INSET_IDS);
			assertPixelCaption(screen, "safe_zone_top", 5);
			assertEquals(source, Files.readString(path), "live edits do not persist on the leaf");

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertEquals(0, screen.saveAttempts);
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertEquals(1, screen.saveAttempts);
			assertNull(Minecraft.getInstance().screen);
			handler.load();
			var saved = handler.getConfig();
			assertEquals(DirectionIndicatorPosition.SCREEN_EDGE, saved.getDirectionIndicatorPosition());
			assertEquals(500, saved.getDirectionIndicatorRadius(), "Done saves the edited radius even while it is hidden");
			assertEquals(List.of(5, 62, 17, 45), List.of(saved.getSafeZoneTop(), saved.getSafeZoneBottom(),
				saved.getSafeZoneLeft(), saved.getSafeZoneRight()));
		});
	}

	@Test
	void itemIconBackplateFollowsItemIconMasterAndSavesHiddenDraftThroughBackAndDone(@TempDir Path directory)
		throws Exception {
		Path path = directory.resolve("client.json");
		String source = """
			{"pingforit-version":"0.5.0-pfi-beta1","directionIndicatorPosition":"OFF","itemIconVisible":true}
			""";
		var handler = loadedClientHandler(path, new AtomicBoolean(false), source);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			var config = handler.getConfig();
			openMarkers(screen);
			var list = optionsList(screen);
			assertTrue(config.isItemIconBackplateVisible(),
				"a legacy document without the additive key uses the enabled default");
			var master = keyedWidget(screen, ITEM_ICON_VISIBLE_ID, CycleButton.class);
			var backplate = keyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID, CycleButton.class);
			assertEquals(Boolean.TRUE, master.getValue());
			assertEquals(Boolean.TRUE, backplate.getValue());
			assertEquals(List.of(backplate), entryFor(screen, backplate).children(),
				"Item Icon Background is a full-width singleton row");

			keyboardFocus(screen, backplate);
			pressEnter(screen);
			assertFalse(config.isItemIconBackplateVisible());
			assertEquals(Boolean.FALSE,
				keyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID, CycleButton.class).getValue());
			assertEquals(1, fixture.options().saves, "the native toggle saves once");

			double scroll = scrollToVisibleListWidget(list, master, 25);
			fixture.options().onSave = () -> {
				assertTrue(widgets(screen).stream().anyMatch(widget -> widget == master),
					"the native callback must finish before replacing the focused tree");
				assertTrue(widgets(screen).stream().anyMatch(widget -> widget == backplate),
					"the dependent row must not disappear before dispatch unwinds");
			};
			click(screen, master);
			fixture.options().onSave = null;
			var disabledMaster = keyedWidget(screen, ITEM_ICON_VISIBLE_ID, CycleButton.class);
			assertNotSame(master, disabledMaster, "toggling Item Icons rebuilds the page after dispatch");
			assertEquals(Boolean.FALSE, disabledMaster.getValue());
			assertFocused(screen, disabledMaster);
			assertSame(list, optionsList(screen));
			assertEquals(scroll, list.getScrollAmount(), "the rebuilt page retains the scrolled viewport");
			assertFalse(config.isItemIconVisible());
			assertFalse(config.isItemIconBackplateVisible(), "hiding the row retains the disabled draft");
			assertFalse(hasKeyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID),
				"Item Icon Background is absent rather than inert while Item Icons is off");
			assertEquals(2, fixture.options().saves);

			click(screen, disabledMaster);
			assertEquals(Boolean.TRUE,
				keyedWidget(screen, ITEM_ICON_VISIBLE_ID, CycleButton.class).getValue());
			assertEquals(Boolean.FALSE,
				keyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID, CycleButton.class).getValue(),
				"the re-shown row displays the retained draft");
			assertEquals(3, fixture.options().saves);

			DirectionIndicatorPosition position = DirectionIndicatorPosition.OFF;
			for (DirectionIndicatorPosition next : List.of(
				DirectionIndicatorPosition.CROSSHAIR,
				DirectionIndicatorPosition.SCREEN_EDGE,
				DirectionIndicatorPosition.OFF)) {
				var positionButton = dropdown(screen, position);
				scrollToVisibleListWidget(list, positionButton, 25);
				click(screen, positionButton);
				clickOption(screen, openMenu(screen, positionButton), next);
				position = next;
				assertEquals(position, config.getDirectionIndicatorPosition());
				assertEquals(Boolean.FALSE,
					keyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID, CycleButton.class).getValue(),
					"backplate visibility must not depend on " + position + " pointer mode");
			}
			assertEquals(6, fixture.options().saves, "pointer-mode rebuilds must not replay the backplate edit");

			var itemIcons = keyedWidget(screen, ITEM_ICON_VISIBLE_ID, CycleButton.class);
			scrollToVisibleListWidget(list, itemIcons, 25);
			click(screen, itemIcons);
			assertFalse(config.isItemIconVisible());
			assertFalse(hasKeyedWidget(screen, ITEM_ICON_BACKPLATE_VISIBLE_ID));
			assertEquals(7, fixture.options().saves);

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertEquals(0, screen.saveAttempts, "returning to the overview is not final close persistence");
			assertEquals(source, Files.readString(path), "Back alone must not rewrite the configuration");
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertEquals(1, screen.saveAttempts);
			assertNull(client.screen);
			handler.load();
			var reloaded = handler.getConfig();
			assertFalse(reloaded.isItemIconVisible());
			assertFalse(reloaded.isItemIconBackplateVisible(),
				"Done saves the hidden-row draft and reload restores it");
			assertEquals(DirectionIndicatorPosition.OFF, reloaded.getDirectionIndicatorPosition());
		});
	}

	@Test
	void markerTextControlsHidePreserveWithNameColorAndPersistIndependentEdits(@TempDir Path directory)
		throws Exception {
		Path path = directory.resolve("client.json");
		String source = """
			{"pingforit-version":"0.5.0-pfi-beta1","directionIndicatorPosition":"OFF",
			 "markerNameColorEnabled":true,"markerContentColorEnabled":true,
			 "preserveColoredTargetNames":true,"maxTargetInfoLines":4}
			""";
		var handler = loadedClientHandler(path, new AtomicBoolean(false), source);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var config = handler.getConfig();
			var client = Minecraft.getInstance();
			openMarkers(screen);
			var list = optionsList(screen);
			var nameColor = keyedWidget(screen, MARKER_NAME_COLOR_ENABLED_ID, CycleButton.class);
			var contentColor = keyedWidget(screen, MARKER_CONTENT_COLOR_ENABLED_ID, CycleButton.class);
			var preserve = keyedWidget(screen, PRESERVE_COLORED_TARGET_NAMES_ID, CycleButton.class);
			var maxLines = pageWidget(screen, MAX_TARGET_INFO_LINES_ID, AbstractSliderButton.class);
			assertEquals(List.of(preserve), entryFor(screen, preserve).children(),
				"Preserve Colored Target Names is a full-width singleton row");
			assertEquals(List.of(maxLines), entryFor(screen, maxLines).children(),
				"Max Target Info Lines is a full-width singleton row");
			assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + MAX_TARGET_INFO_LINES_ID,
				Component.literal("4")).getString(), maxLines.getMessage().getString());

			scrollToVisibleListWidget(list, contentColor, 25);
			click(screen, contentColor);
			assertFalse(config.isMarkerContentColorEnabled());
			assertTrue(config.isMarkerNameColorEnabled());
			assertTrue(config.isPreserveColoredTargetNames());
			assertSame(contentColor, keyedWidget(screen, MARKER_CONTENT_COLOR_ENABLED_ID, CycleButton.class));
			assertTrue(hasKeyedWidget(screen, PRESERVE_COLORED_TARGET_NAMES_ID),
				"content color must not hide the preserve row");

			scrollToVisibleListWidget(list, preserve, 25);
			keyboardFocus(screen, preserve);
			pressEnter(screen);
			assertFalse(config.isPreserveColoredTargetNames());

			scrollToVisibleListWidget(list, maxLines, 25);
			clickSliderAt(screen, maxLines, 0.0);
			assertEquals(0, config.getMaxTargetInfoLines());
			assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + MAX_TARGET_INFO_LINES_ID,
				LanguageUtils.VALUE_HIDDEN).getString(), maxLines.getMessage().getString());
			clickSliderAt(screen, maxLines, 1.0);
			assertEquals(ClientConfigBounds.MAX_TARGET_INFO_LINES, config.getMaxTargetInfoLines());
			assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + MAX_TARGET_INFO_LINES_ID,
				Component.literal(Integer.toString(ClientConfigBounds.MAX_TARGET_INFO_LINES))).getString(),
				maxLines.getMessage().getString());
			assertTrue(config.isMarkerNameColorEnabled());
			assertFalse(config.isMarkerContentColorEnabled());
			assertFalse(config.isPreserveColoredTargetNames());

			double scroll = scrollToVisibleListWidget(list, nameColor, 25);
			click(screen, nameColor);
			var disabledNameColor = keyedWidget(screen, MARKER_NAME_COLOR_ENABLED_ID, CycleButton.class);
			assertNotSame(nameColor, disabledNameColor, "toggling name color rebuilds the page after dispatch");
			assertEquals(Boolean.FALSE, disabledNameColor.getValue());
			assertFocused(screen, disabledNameColor);
			assertSame(list, optionsList(screen));
			assertEquals(scroll, list.getScrollAmount(), "the rebuilt page retains the scrolled viewport");
			assertFalse(hasKeyedWidget(screen, PRESERVE_COLORED_TARGET_NAMES_ID),
				"Preserve Colored Target Names is absent rather than inert while name coloring is off");
			assertFalse(config.isPreserveColoredTargetNames(), "hiding the row retains its stored choice");

			click(screen, disabledNameColor);
			var restoredPreserve = keyedWidget(screen, PRESERVE_COLORED_TARGET_NAMES_ID, CycleButton.class);
			assertEquals(Boolean.FALSE, restoredPreserve.getValue(),
				"the re-shown row displays the retained draft");
			click(screen, keyedWidget(screen, MARKER_NAME_COLOR_ENABLED_ID, CycleButton.class));
			assertFalse(hasKeyedWidget(screen, PRESERVE_COLORED_TARGET_NAMES_ID));

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertEquals(0, screen.saveAttempts);
			assertEquals(source, Files.readString(path), "Back alone must not rewrite the configuration");
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertEquals(1, screen.saveAttempts);
			assertNull(client.screen);
			handler.load();
			var reloaded = handler.getConfig();
			assertFalse(reloaded.isMarkerNameColorEnabled());
			assertFalse(reloaded.isMarkerContentColorEnabled());
			assertFalse(reloaded.isPreserveColoredTargetNames(),
				"Done saves the hidden-row draft and reload restores it");
			assertEquals(ClientConfigBounds.MAX_TARGET_INFO_LINES, reloaded.getMaxTargetInfoLines());
		});
	}

	@Test
	void offStopRadiusKeepsItsPixelsAndSnappedHandleOnNoOpGesturesAndDone(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), OFF_STOP_RADIUS_CONFIG);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var config = handler.getConfig();
			var client = Minecraft.getInstance();
			openMarkers(screen);
			assertRadiusSlider(screen, config, 31, 6);

			screen.resize(client, 300, 360);
			var slider = assertRadiusSlider(screen, config, 31, 6);
			scrollToVisibleListWidget(optionsList(screen), slider, 0);
			client.setLastInputType(InputType.MOUSE);
			double clickX = radiusTrackX(slider, 6.25);
			double dragX = radiusTrackX(slider, 5.75);
			double y = slider.getY() + slider.getHeight() / 2.0;
			assertTrue(screen.mouseClicked(clickX, y, 0));
			assertRadiusSlider(screen, config, 31, 6);
			assertTrue(screen.mouseDragged(dragX, y, 0, dragX - clickX, 0));
			assertRadiusSlider(screen, config, 31, 6);
			screen.mouseReleased(dragX, y, 0);

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			openMarkers(screen);
			assertRadiusSlider(screen, config, 31, 6);
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertEquals(0, screen.saveAttempts);
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertEquals(1, screen.saveAttempts);
			assertNull(client.screen);
			assertEquals(OFF_STOP_RADIUS_CONFIG, Files.readString(path), "same-stop edits must not rewrite the file");
		});
	}

	@ParameterizedTest
	@ValueSource(ints = {60, 426})
	void mountedRadiusSliderUsesNearestMouseStopsAndOneIndexPerArrowAtCompactAndStandardWidths(int width, @TempDir Path directory)
		throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), OFF_STOP_RADIUS_CONFIG);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			var config = handler.getConfig();
			openMarkers(screen);
			screen.resize(client, width, 360);
			var slider = assertRadiusSlider(screen, config, 31, 6);
			assertEquals(List.of(slider), entryFor(screen, slider).children(), "radius remains a singleton");
			keyboardFocus(screen, slider);
			pressRadiusArrow(screen, GLFW_KEY_RIGHT);
			assertRadiusSlider(screen, config, 35, 7);
			pressRadiusArrow(screen, GLFW_KEY_LEFT);
			assertRadiusSlider(screen, config, 30, 6);

			scrollToVisibleListWidget(optionsList(screen), slider, 0);
			client.setLastInputType(InputType.MOUSE);
			double clickX = radiusTrackX(slider, 12.3);
			double dragX = radiusTrackX(slider, 14.75);
			double y = slider.getY() + slider.getHeight() / 2.0;
			assertTrue(screen.mouseClicked(clickX, y, 0));
			assertRadiusSlider(screen, config, 60, 12);
			assertTrue(screen.mouseDragged(dragX, y, 0, dragX - clickX, 0));
			assertRadiusSlider(screen, config, 75, 15);
			screen.mouseReleased(dragX, y, 0);

			clickSliderEndpoint(screen, slider, false);
			assertRadiusSlider(screen, config, 20, 0);
			pressRadiusArrow(screen, GLFW_KEY_LEFT);
			assertRadiusSlider(screen, config, 20, 0);
			clickSliderEndpoint(screen, slider, true);
			assertRadiusSlider(screen, config, 500, 40);
			pressRadiusArrow(screen, GLFW_KEY_RIGHT);
			assertRadiusSlider(screen, config, 500, 40);
			pressRadiusArrow(screen, GLFW_KEY_LEFT);
			assertRadiusSlider(screen, config, 450, 39);
			pressRadiusArrow(screen, GLFW_KEY_RIGHT);
			assertRadiusSlider(screen, config, 500, 40);

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertEquals(0, screen.saveAttempts);
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertEquals(1, screen.saveAttempts);
			assertNull(client.screen);
			handler.load();
			assertEquals(500, handler.getConfig().getDirectionIndicatorRadius());
		});
	}

	@Test
	void mountedEdgeSlidersStayIndependentAndArrowsMoveOneGuiPixelEvenOnShortTracks() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			var client = Minecraft.getInstance();
			config.setDirectionIndicatorPosition(DirectionIndicatorPosition.SCREEN_EDGE);
			config.setSafeZoneTop(19);
			config.setSafeZoneBottom(28);
			config.setSafeZoneLeft(37);
			config.setSafeZoneRight(46);
			openMarkers(screen);
			screen.resize(client, 70, 360);
			assertIndicatorSliders(screen, INSET_IDS);

			for (int index = 0; index < INSET_IDS.size(); index++) {
				String id = INSET_IDS.get(index);
				int initial = 19 + index * 9;
				var slider = assertPixelCaption(screen, id, initial);
				assertEquals(List.of(slider), entryFor(screen, slider).children(), "a narrow viewport stacks the paired insets");
				assertTrue(slider.getWidth() * 2 < 95, "moving one track pixel would skip at least one inset value");
				keyboardFocus(screen, slider);
				client.setLastInputType(InputType.KEYBOARD_ARROW);
				assertTrue(screen.keyPressed(GLFW_KEY_RIGHT, 0, 0));
				screen.keyReleased(GLFW_KEY_RIGHT, 0, 0);
				assertSame(slider, assertPixelCaption(screen, id, initial + 1));
			}
			assertEquals(List.of(20, 29, 38, 47), List.of(config.getSafeZoneTop(), config.getSafeZoneBottom(),
				config.getSafeZoneLeft(), config.getSafeZoneRight()));
			assertTrue(screen.keyPressed(GLFW_KEY_LEFT, 0, 0));
			screen.keyReleased(GLFW_KEY_LEFT, 0, 0);
			var right = assertPixelCaption(screen, "safe_zone_right", 46);
			clickSliderEndpoint(screen, right, true);
			assertPixelCaption(screen, "safe_zone_right", 100);
			var left = pageWidget(screen, "safe_zone_left", AbstractSliderButton.class);
			keyboardFocus(screen, left);
			clickSliderEndpoint(screen, left, false);
			assertPixelCaption(screen, "safe_zone_left", 5);
			assertEquals(List.of(20, 29, 5, 100), List.of(config.getSafeZoneTop(), config.getSafeZoneBottom(),
				config.getSafeZoneLeft(), config.getSafeZoneRight()));
		});
	}

	@Test
	void captionReflowWaitsForSliderReleaseAndDoesNotReplayTheDragEdit() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			openMarkers(screen);
			var player = dropdown(screen, PlayerInfoMode.HOLD);
			var team = dropdown(screen, TeamColorMode.FULL);
			var slider = pageWidget(screen, PING_DISTANCE_ID, AbstractSliderButton.class);
			ContainerEventHandler sliderEntry = entryFor(screen, slider);
			team.setMessage(team.choice().caption().apply(TeamColorMode.LABELS_ONLY));
			assertPaired(screen, player, team);
			fixture.options().onSave = () -> assertPaired(screen, player, team);
			double x = slider.getX() + 5;
			double y = slider.getY() + slider.getHeight() / 2.0;
			Minecraft.getInstance().setLastInputType(InputType.MOUSE);

			assertTrue(screen.mouseClicked(x, y, 0));
			assertTrue(screen.isDragging());
			assertPaired(screen, player, team);
			assertFalse(screen.keyPressed(0, 0, 0));
			assertPaired(screen, player, team, "keyboard dispatch during a mouse drag must not move its geometry");
			int clickValue = fixture.config().getPingDistance();
			double draggedX = slider.getX() + slider.getWidth() * 0.75;
			assertTrue(screen.mouseDragged(draggedX, y, 0, draggedX - x, 0));
			assertTrue(fixture.config().getPingDistance() > clickValue,
				"the native slider must still receive its drag");
			assertPaired(screen, player, team);
			int draggedValue = fixture.config().getPingDistance();
			int savesBeforeRelease = fixture.options().saves;

			screen.mouseReleased(draggedX, y, 0);

			assertStacked(screen, player, team);
			assertSame(sliderEntry, entryFor(screen, slider), "unchanged entries retain the native slider's input state");
			assertFocused(screen, slider);
			assertEquals(draggedValue, fixture.config().getPingDistance());
			assertEquals(savesBeforeRelease, fixture.options().saves, "release-time layout must not repeat an edit");
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(0, fixture.config().teamEdits, "programmatic displayed values remain display-only");
		});
	}

	@Test
	void markerTargetPresentationUsesResponsiveRowsAndAuthorLabelHasNoPhantomControl() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			config.setPingTargetTextScale(BigDecimal.ONE);
			config.setPingIconScale(BigDecimal.ONE);
			config.setPingDistanceTextScale(BigDecimal.ONE);
			config.setPingExtraTextScale(BigDecimal.ONE);
			config.setPingAuthorLabelScale(BigDecimal.ONE);
			openMarkers(screen);

			var target = pageWidget(screen, TARGET_TEXT_SCALE_ID, AbstractSliderButton.class);
			var icon = pageWidget(screen, ICON_SCALE_ID, AbstractSliderButton.class);
			var distance = pageWidget(screen, DISTANCE_TEXT_SCALE_ID, AbstractSliderButton.class);
			var extra = pageWidget(screen, EXTRA_TEXT_SCALE_ID, AbstractSliderButton.class);
			var author = pageWidget(screen, AUTHOR_LABEL_SCALE_ID, AbstractSliderButton.class);
			var nextControl = keyedWidget(screen, ITEM_ICON_VISIBLE_ID, CycleButton.class);
			assertFalse(hasKeyedWidget(screen, "ping_size"), "the old Ping Size control is gone");

			var wide = SettingsScreenLayout.contentFor(426);
			assertEquals(List.of(target), entryFor(screen, target).children());
			assertEquals(List.of(icon), entryFor(screen, icon).children());
			assertEquals(List.of(distance, extra), entryFor(screen, distance).children());
			assertEquals(List.of(author), entryFor(screen, author).children(),
				"the author half row has no placeholder or extra focusable widget");
			assertTrue(entries(screen).indexOf(entryFor(screen, distance))
				< entries(screen).indexOf(entryFor(screen, author)));
			assertTrue(entries(screen).indexOf(entryFor(screen, author))
				< entries(screen).indexOf(entryFor(screen, nextControl)));
			assertEquals(wide.width(), target.getWidth());
			assertEquals(wide.width(), icon.getWidth());
			assertEquals(wide.halfWidth(), distance.getWidth());
			assertEquals(wide.halfWidth(), extra.getWidth());
			assertEquals(distance.getY(), extra.getY());
			assertEquals(wide.left(), author.getX());
			assertEquals(wide.halfWidth(), author.getWidth());
			assertTrue(author.getRight() < wide.left() + wide.width(), "the right half stays empty");

			screen.resize(Minecraft.getInstance(), 320, 360);
			var narrow = SettingsScreenLayout.contentFor(320);
			assertSame(distance, pageWidget(screen, DISTANCE_TEXT_SCALE_ID, AbstractSliderButton.class));
			assertSame(author, pageWidget(screen, AUTHOR_LABEL_SCALE_ID, AbstractSliderButton.class));
			assertEquals(List.of(distance), entryFor(screen, distance).children());
			assertEquals(List.of(extra), entryFor(screen, extra).children());
			assertEquals(narrow.width(), distance.getWidth());
			assertEquals(narrow.width(), extra.getWidth());
			assertEquals(List.of(author), entryFor(screen, author).children());
			assertEquals(narrow.width(), author.getWidth());

			screen.resize(Minecraft.getInstance(), 426, 240);
			assertEquals(List.of(distance, extra), entryFor(screen, distance).children());
			assertEquals(wide.halfWidth(), author.getWidth());
		});
	}

	@Test
	void longAuthorLabelExpandsTheHalfRowToTheSingleColumnAtStandardWidth() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			config.setPingTargetTextScale(BigDecimal.ONE);
			config.setPingIconScale(BigDecimal.ONE);
			config.setPingDistanceTextScale(BigDecimal.ONE);
			config.setPingExtraTextScale(BigDecimal.ONE);
			config.setPingAuthorLabelScale(new BigDecimal("4.1234567890123456789"));
			openMarkers(screen);

			var wide = SettingsScreenLayout.contentFor(426);
			var author = pageWidget(screen, AUTHOR_LABEL_SCALE_ID, AbstractSliderButton.class);
			var font = assertInstanceOf(Font.class, getField(Minecraft.class, Minecraft.getInstance(), "font"));
			assertTrue(wide.halfWidth() - SettingsScreenLayout.WIDGET_TEXT_PADDING
					< font.width(author.getMessage()),
				"the fixture's current localized caption must exceed a half-width control");
			assertEquals(List.of(author), entryFor(screen, author).children());
			assertEquals(wide.left(), author.getX());
			assertEquals(wide.width(), author.getWidth());
		});
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -10})
	void keyboardScaleReflowKeepsOriginallyVisibleFocusedSliderInsideViewport(int originalTopOffset) throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			config.setDirectionIndicatorPosition(DirectionIndicatorPosition.CROSSHAIR);
			config.setPingTargetTextScale(BigDecimal.ONE);
			config.setPingIconScale(BigDecimal.ONE);
			config.setPingDistanceTextScale(BigDecimal.ONE);
			config.setPingExtraTextScale(new BigDecimal("4.1234567890123456789"));
			config.setPingAuthorLabelScale(BigDecimal.ONE);
			openMarkers(screen);
			var list = optionsList(screen);
			var distance = pageWidget(screen, DISTANCE_TEXT_SCALE_ID, AbstractSliderButton.class);
			var extra = pageWidget(screen, EXTRA_TEXT_SCALE_ID, AbstractSliderButton.class);
			assertStacked(screen, distance, extra);
			keyboardFocus(screen, extra);
			list.setClampedScrollAmount(
				list.getScrollAmount() + extra.getY() - list.getY() - originalTopOffset);
			assertEquals(list.getY() + originalTopOffset, extra.getY(),
				"the regression starts with the focused extra scale slider intersecting the viewport top");
			assertTrue(extra.getBottom() > list.getY() && extra.getY() < list.getBottom());
			double initialScroll = list.getScrollAmount();
			// Reveal authorization comes from this keyboard dispatch, not a possibly stale global input type.
			Minecraft.getInstance().setLastInputType(InputType.MOUSE);

			pressKey(screen, GLFW_KEY_RIGHT);

			BigDecimal expectedScale = new BigDecimal("5");
			assertEquals(0, expectedScale.compareTo(config.getPingExtraTextScale()));
			assertMarkerScaleCaption(extra, EXTRA_TEXT_SCALE_ID, expectedScale);
			assertPaired(screen, distance, extra);
			assertFocused(screen, extra);
			assertTrue(list.getScrollAmount() < initialScroll,
				"reflow must recover the clipped part of the viewport without resetting the page");
			assertTrue(list.getScrollAmount() > 0, "the scrolled page must stay scrolled");
			assertEquals(list.getY(), extra.getY(),
				"the focused slider is revealed with only the necessary scroll correction");
			assertTrue(extra.getBottom() <= list.getBottom());
		});
	}

	@Test
	void keyboardStackingReflowKeepsBottomAlignedFocusInsideViewport() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			openMarkers(screen);
			var list = optionsList(screen);
			var player = dropdown(screen, PlayerInfoMode.HOLD);
			var team = dropdown(screen, TeamColorMode.FULL);
			assertPaired(screen, player, team);
			keyboardFocus(screen, team);
			list.setClampedScrollAmount(list.getScrollAmount() + team.getBottom() - list.getBottom());
			assertEquals(list.getBottom(), team.getBottom(),
				"the regression starts with the focused team control at the bottom of the list viewport");
			double bottomAlignedScroll = list.getScrollAmount();
			Minecraft.getInstance().setLastInputType(InputType.MOUSE);

			selectByKey(screen, TeamColorMode.LABELS_ONLY);

			assertEquals(TeamColorMode.LABELS_ONLY, config.getTeamColorMode());
			assertStacked(screen, player, team);
			assertFocused(screen, team);
			assertTrue(list.getScrollAmount() > bottomAlignedScroll,
				"stacking must reveal a previously visible focus that would move below the viewport");
			assertEquals(list.getBottom(), team.getBottom(),
				"the focused control remains visible at its original bottom-aligned position");
			assertTrue(team.getY() >= list.getY());
		});
	}

	@Test
	void mountedMarkerScaleSliderUsesEvenStartFortyPercentAndEndPositions() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			openMarkers(screen);
			var slider = pageWidget(screen, TARGET_TEXT_SCALE_ID, AbstractSliderButton.class);

			clickSliderAt(screen, slider, 0.0);
			assertMarkerScaleProjection(screen, TARGET_TEXT_SCALE_ID, MarkerScale.valueAt(0), 0);

			clickSliderAt(screen, slider, 0.40);
			assertEquals(0, MarkerScale.valueAt(10).compareTo(config.getPingTargetTextScale()));
			assertMarkerScaleProjection(screen, TARGET_TEXT_SCALE_ID, MarkerScale.valueAt(10), 10);
			assertEquals(0.40, sliderPosition(slider), 1e-12, "the eleventh stop must sit at 40%");

			clickSliderAt(screen, slider, markerStopPosition(11));
			assertMarkerScaleProjection(screen, TARGET_TEXT_SCALE_ID, MarkerScale.valueAt(11), 11);
			assertEquals(0.44, sliderPosition(slider), 1e-12);

			keyboardFocus(screen, slider);
			Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_ARROW);
			pressKey(screen, GLFW_KEY_RIGHT);
			assertMarkerScaleProjection(screen, TARGET_TEXT_SCALE_ID, MarkerScale.valueAt(12), 12);
			pressKey(screen, GLFW_KEY_LEFT);
			assertMarkerScaleProjection(screen, TARGET_TEXT_SCALE_ID, MarkerScale.valueAt(11), 11);

			clickSliderAt(screen, slider, 1.0);
			assertMarkerScaleProjection(screen, TARGET_TEXT_SCALE_ID,
				MarkerScale.valueAt(MarkerScale.LAST_INDEX), MarkerScale.LAST_INDEX);
			assertEquals(1.0, sliderPosition(slider), 1e-12);
		});
	}

	@Test
	void mountedMarkerScaleSlidersKeepExactOffStopValuesAndEditOnlyTheirOwnPreference() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			@Unmodifiable List<BigDecimal> values = List.of(
				new BigDecimal("1.1"), new BigDecimal("1.6"), new BigDecimal("1.375"),
				new BigDecimal("3.2"), new BigDecimal("4.2"));
			@Unmodifiable List<BigDecimal> projectedStops = List.of(
				new BigDecimal("1"), new BigDecimal("1.5"), new BigDecimal("1.5"),
				new BigDecimal("3"), new BigDecimal("4"));
			config.setPingTargetTextScale(values.get(0));
			config.setPingIconScale(values.get(1));
			config.setPingDistanceTextScale(values.get(2));
			config.setPingExtraTextScale(values.get(3));
			config.setPingAuthorLabelScale(values.get(4));
			openMarkers(screen);

			@Unmodifiable List<AbstractSliderButton> sliders = MARKER_SCALE_IDS.stream()
				.map(id -> pageWidget(screen, id, AbstractSliderButton.class)).toList();
			for (int index = 0; index < sliders.size(); index++) {
				assertMarkerScaleProjection(screen, MARKER_SCALE_IDS.get(index), values.get(index),
					markerScaleStopIndex(projectedStops.get(index)));
			}
			assertMountedMarkerScales(config, values, "opening");

			var list = optionsList(screen);
			for (int index = 0; index < sliders.size(); index++) {
				var slider = sliders.get(index);
				int stopIndex = markerScaleStopIndex(projectedStops.get(index));
				scrollToVisibleListWidget(list, slider, 0);
				clickSliderAt(screen, slider, markerStopPosition(stopIndex) + 0.25 / MarkerScale.LAST_INDEX);
				assertMarkerScaleProjection(screen, MARKER_SCALE_IDS.get(index), values.get(index), stopIndex);
				assertMountedMarkerScales(config, values, "same-stop input on " + MARKER_SCALE_IDS.get(index));
			}

			screen.resize(Minecraft.getInstance(), 300, 360);
			for (int index = 0; index < sliders.size(); index++) {
				assertMarkerScaleProjection(screen, MARKER_SCALE_IDS.get(index), values.get(index),
					markerScaleStopIndex(projectedStops.get(index)));
			}
			assertMountedMarkerScales(config, values, "resize");
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			openMarkers(screen);
			for (int index = 0; index < sliders.size(); index++) {
				assertMarkerScaleProjection(screen, MARKER_SCALE_IDS.get(index), values.get(index),
					markerScaleStopIndex(projectedStops.get(index)));
			}
			assertMountedMarkerScales(config, values, "category re-entry");

			@Unmodifiable List<Integer> nextIndices = List.of(7, 9, 9, 14, 16);
			var expected = new ArrayList<>(values);
			for (int index = 0; index < sliders.size(); index++) {
				var slider = pageWidget(screen, MARKER_SCALE_IDS.get(index), AbstractSliderButton.class);
				scrollToVisibleListWidget(optionsList(screen), slider, 0);
				int nextIndex = nextIndices.get(index);
				BigDecimal nextValue = MarkerScale.valueAt(nextIndex);
				clickSliderAt(screen, slider, markerStopPosition(nextIndex));
				expected.set(index, nextValue);
				assertMountedMarkerScales(config, List.copyOf(expected), "editing " + MARKER_SCALE_IDS.get(index));
				assertMarkerScaleProjection(screen, MARKER_SCALE_IDS.get(index), nextValue, nextIndex);
			}
		});
	}

	@Test
	void markerScaleRightmostStopPersistsThroughDoneAndReload(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), """
			{"pingforit-version":"0.5.0-pfi-beta1","pingTargetTextScale":1.1}
			""");
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var config = handler.getConfig();
			@Unmodifiable List<BigDecimal> otherScales = List.of(
				config.getPingIconScale(), config.getPingDistanceTextScale(),
				config.getPingExtraTextScale(), config.getPingAuthorLabelScale());
			openMarkers(screen);
			var slider = pageWidget(screen, TARGET_TEXT_SCALE_ID, AbstractSliderButton.class);
			assertMarkerScaleProjection(screen, TARGET_TEXT_SCALE_ID, new BigDecimal("1.1"),
				markerScaleStopIndex(new BigDecimal("1")));
			BigDecimal maximum = MarkerScale.valueAt(MarkerScale.LAST_INDEX);
			clickSliderEndpoint(screen, slider, true);

			assertEquals(0, maximum.compareTo(config.getPingTargetTextScale()),
				"the rightmost stop must select the maximum marker scale");
			assertMarkerScaleCaption(slider, TARGET_TEXT_SCALE_ID, maximum);
			assertEquals(List.of(0, 0, 0, 0), List.of(
				otherScales.get(0).compareTo(config.getPingIconScale()),
				otherScales.get(1).compareTo(config.getPingDistanceTextScale()),
				otherScales.get(2).compareTo(config.getPingExtraTextScale()),
				otherScales.get(3).compareTo(config.getPingAuthorLabelScale())),
				"editing Target Text Size must not change another scale");
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertEquals(0, screen.saveAttempts);
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertEquals(1, screen.saveAttempts);
			assertNull(Minecraft.getInstance().screen);

			handler.load();
			assertEquals(0, maximum.compareTo(handler.getConfig().getPingTargetTextScale()),
				"closing the screen persists the selected maximum");
		});
	}

	@Test
	void cancellingResetAfterReleasingOnTheConfirmationDoesNotBlockLaterKeyboardCaptionReflow() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			cancelResetAfterReleaseOnConfirmation(screen);
			keyboardOpenCategory(screen, Category.MARKER_DISPLAY);
			var player = dropdown(screen, PlayerInfoMode.HOLD);
			var team = dropdown(screen, TeamColorMode.FULL);
			keyboardFocus(screen, team);
			var list = optionsList(screen);
			double scroll = scrollToVisibleListWidget(list, team, 25);
			selectByKey(screen, TeamColorMode.LABELS_ONLY);

			assertEquals(TeamColorMode.LABELS_ONLY, fixture.config().getTeamColorMode());
			assertStacked(screen, player, team);
			assertFocused(screen, team);
			assertTrue(list.getScrollAmount() >= scroll);
			assertTrue(team.getBottom() <= list.getBottom());
			assertGestureCancelled(screen);
			selectByKey(screen, TeamColorMode.FULL);
			assertPaired(screen, player, team);
			assertFocused(screen, team);
			assertEquals(TeamColorMode.FULL, fixture.config().getTeamColorMode());
			assertEquals(2, fixture.config().teamEdits);
			assertEquals(2, fixture.options().saves, "cancelling Reset and recovering geometry must not save or edit values");
		});
	}

	@Test
	void directServerChannelSelectionEditsOnlyTheDraftAndPermissionLossClosesAndDisablesIt() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var model = editableServerOverview(screen, InventoryConfigValues.defaults());
			screen.liveConnection = true;
			keyboardOpenCategory(screen, Category.CHANNEL_PLAYERS);
			var channel = dropdown(screen, ChannelMode.AUTO);
			assertEquals(Component.translatable("settings.pingforit.default_channel_mode.tooltip"), buttonHint(channel));
			click(screen, channel);
			var menu = openMenu(screen, channel);
			assertEquals(List.of(ChannelMode.AUTO, ChannelMode.DISABLED, ChannelMode.GLOBAL, ChannelMode.TEAM_ONLY),
				menu.values());
			highlight(screen, menu, ChannelMode.TEAM_ONLY);
			assertEquals(Component.translatable("settings.pingforit.default_channel_mode.team_only.tooltip"),
				menuHint(screen));
			assertFalse(model.dirty());
			clickOption(screen, menu, ChannelMode.TEAM_ONLY);
			assertEquals(ChannelMode.AUTO, model.authoritativeDefaultChannelMode());
			assertEquals(ChannelMode.TEAM_ONLY, model.defaultChannelMode());
			assertEquals(ServerConfigUpdate.DEFAULT_CHANNEL_MODE, model.dirtyFields());
			assertTrue(screen.serverUpdates.isEmpty(), "selection is not a server commit");
			assertEquals(Component.translatable("settings.pingforit.default_channel_mode.tooltip"),
				buttonHint(dropdown(screen, ChannelMode.TEAM_ONLY)));

			click(screen, dropdown(screen, ChannelMode.TEAM_ONLY));
			var stale = Objects.requireNonNull(screen.dropdownMenu());
			highlight(screen, stale, ChannelMode.GLOBAL);
			// The fixture has no privileged local player. The next permission check
			// revokes editing and rebuilds the leaf with the retained snapshot.
			screen.liveConnection = false;
			screen.tick();
			assertNull(screen.dropdownMenu());
			assertFalse(model.canEdit());
			var readOnly = dropdown(screen, ChannelMode.AUTO);
			assertFalse(readOnly.active);
			assertTrue(readOnly.getMessage().getString().contains(Component.translatable("value.pingforit.auto").getString()));
			stale.confirm();
			int x = readOnly.getX() + readOnly.getWidth() / 2;
			int y = readOnly.getY() + readOnly.getHeight() / 2;
			screen.mouseClicked(x, y, 0);
			screen.mouseReleased(x, y, 0);
			assertNull(screen.dropdownMenu());
			assertEquals(ChannelMode.AUTO, model.defaultChannelMode());
			assertFalse(model.dirty());
			assertTrue(screen.serverUpdates.isEmpty());
			assertEquals(0, fixture.options().saves);
		});
	}

	@Test
	void presentationTargetTypesUseCatalogOrderAndSwitchViewsWithoutRequestsEvenWhenReadOnly() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var state = CommonClient.INSTANCE.getServerPresentationPolicyState();
			assertFalse(state.isConnected(), "the fixture must not replace an existing connection");
			// Fixed target catalog order, independent of the order of the server's rule map.
			@Unmodifiable List<String> types = List.of("dropped_item", "entity", "entity_block", "block", "location");
			var rules = new HashMap<String, RulesView>();
			for (String type : types) rules.put(type, RulesView.denyAll());
			rules.put("block", new RulesView(List.of("test:block_name"), List.of(), false));
			try {
				assertTrue(state.applySnapshot(state.beginConnection(), 1, Status.OK, false, rules));
				assertFalse(state.canEdit());
				selectServerTab(screen);
				keyboardOpenCategory(screen, Category.SERVER_PRESENTATION);
				var owner = dropdown(screen, "dropped_item");
				assertEquals(Component.translatable("settings.pingforit.presentation.target_type.tooltip"),
					buttonHint(owner));
				keyboardFocus(screen, owner);
				pressEnter(screen);
				var menu = openMenu(screen, owner);
				assertEquals(types, menu.values());
				for (String type : types) {
					assertEquals(Component.translatable("settings.pingforit.presentation.target_type." + type),
						owner.choice().valueText().apply(type));
				}
				highlight(screen, menu, "block");
				assertEquals(Component.translatable("settings.pingforit.presentation.target_type.block.tooltip"),
					menuHint(screen));
				pressEnter(screen);
				assertNull(screen.dropdownMenu());
				var block = dropdown(screen, "block");
				assertEquals(Component.translatable("settings.pingforit.presentation.target_type.block"), block.getMessage());
				assertEquals(Component.translatable("settings.pingforit.presentation.target_type.tooltip"),
					buttonHint(block));
				assertFocused(screen, block);
				keyboardFocus(screen, pageWidget(screen, "presentation.advanced.with_counts", Button.class));
				pressEnter(screen);
				assertTrue(widgets(screen).stream().anyMatch(w -> w.getMessage().getString().equals("test:block_name")),
					"the rule view, not just the caption, must switch to the selected type");
				assertFalse(pageWidget(screen, "presentation.remove", Button.class).active);
				assertEquals(ServerPresentationPolicyState.NO_PENDING_REQUEST, state.pendingRequestId());

				keyboardFocus(screen, dropdown(screen, "block"));
				pressEnter(screen);
				var stale = Objects.requireNonNull(screen.dropdownMenu());
				highlight(screen, stale, "location");
				assertTrue(state.applySnapshot(0, 2, Status.OK, true, rules));
				assertNull(screen.dropdownMenu(), "a policy broadcast rebuilds the page and invalidates its popup");
				stale.confirm();
				assertFocused(screen, dropdown(screen, "block"));

				// With edit authorization a mistaken write would allocate a real request.
				assertTrue(state.canMutate());
				selectByKey(screen, "entity");
				assertEquals(Component.translatable("settings.pingforit.presentation.target_type.entity"),
					dropdown(screen, "entity").getMessage());
				assertEquals(ServerPresentationPolicyState.NO_PENDING_REQUEST, state.pendingRequestId());
				assertEquals(rules, state.rules());
				assertTrue(screen.serverUpdates.isEmpty());
				assertEquals(0, fixture.options().saves);
			} finally {
				state.resetForDisconnect();
			}
		});
	}

	@NotNullByDefault
	private enum PolicySnapshotEntry {
		READ_ONLY_BROADCAST,
		FIRST_EDITABLE_SNAPSHOT,
		REFRESH_RESTORES_EDITABLE
	}

	@ParameterizedTest
	@EnumSource(PolicySnapshotEntry.class)
	void stalePolicyRulePressWaitsForTheFrame(@NotNull PolicySnapshotEntry entry) throws Exception {
		withScreen((@NotNull Fixture fixture) -> {
			final @NotNull SettingsScreen screen = fixture.screen();
			final @NotNull ServerPresentationPolicyState state = CommonClient.INSTANCE.getServerPresentationPolicyState();
			assertFalse(state.isConnected(), "the fixture must not replace an existing connection");
			final @NotNull Map<@NotNull String, @NotNull RulesView> rules = new HashMap<>();
			for (@NotNull String type : PresentationSettings.TARGET_TYPE_IDS) rules.put(type, RulesView.denyAll());
			try {
				long snapshotId = state.beginConnection();
				if (entry != PolicySnapshotEntry.FIRST_EDITABLE_SNAPSHOT) {
					boolean refreshing = entry == PolicySnapshotEntry.REFRESH_RESTORES_EDITABLE;
					assertTrue(state.applySnapshot(snapshotId, 1, Status.OK, refreshing, rules));
					snapshotId = refreshing ? state.beginReadRequest() : 0L;
				}
				selectServerTab(screen);
				keyboardOpenCategory(screen, Category.SERVER_PRESENTATION);
				keyboardFocus(screen, keyedWidget(screen, "server_dropped_item_advanced", Button.class));
				pressEnter(screen);
				assertFalse(pageWidget(screen, "presentation.selector", EditBox.class).active);
				assertFalse(keyedWidget(screen, "server_dropped_item_whitelist_only", Button.class).active);
				scrollToVisibleListWidget(optionsList(screen), dropdown(screen, "dropped_item"), 0);
				screen.finishSettingsFrame(RenderCall::execute);

				assertTrue(state.applySnapshot(snapshotId, 2, Status.OK, true, rules));
				if (entry == PolicySnapshotEntry.READ_ONLY_BROADCAST) {
					final @NotNull SettingsDropdownButton<@NotNull String> view = dropdown(screen, "dropped_item");
					click(screen, view);
					openMenu(screen, view);
					pressKey(screen, GLFW_KEY_ESCAPE);
					assertNull(screen.dropdownMenu(), "an unrelated view action stays available during the refresh");
				}
				final @NotNull EditBox field = pageWidget(screen, "presentation.selector", EditBox.class);
				final @NotNull Button whitelistOnly = keyedWidget(screen, "server_dropped_item_whitelist_only", Button.class);
				assertTrue(field.active && whitelistOnly.active, "the editable snapshot must enable the rule controls");
				scrollToVisibleListWidget(optionsList(screen), field, 0);
				click(screen, field);
				assertFalse(field.isFocused(), "a stale press must not focus the newly enabled selector field");
				scrollToVisibleListWidget(optionsList(screen), whitelistOnly, 0);
				click(screen, whitelistOnly);
				assertEquals(ServerPresentationPolicyState.NO_PENDING_REQUEST, state.pendingRequestId(),
					"a stale press must not send a whitelist-only mutation");
				scrollToVisibleListWidget(optionsList(screen), field, 0);
				screen.finishSettingsFrame(RenderCall::execute);
				click(screen, field);
				assertFocused(screen, field);
				assertTrue(screen.charTyped('x', 0));
				assertEquals("x", field.getValue());
			} finally {
				state.resetForDisconnect();
			}
		});
	}

	@Test
	void cancellingResetDoesNotSuppressPendingKeyboardSizeSliderRefresh() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			cancelResetAfterReleaseOnConfirmation(screen);
			ServerSettingsModel model = openEditablePerformance(screen);
			var frame = sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER);
			var display = sizeSlider(screen, Field.DISPLAY_BYTE_MULTIPLIER);
			keyboardFocus(screen, frame);
			BigDecimal initial = frame.currentValue();
			for (int press = 0; press < 20 && frame.currentValue().equals(initial); press++) {
				assertTrue(screen.keyPressed(263, 0, 0));
			}

			assertTrue(frame.currentValue().compareTo(initial) < 0, "native keyboard input must change the size draft");
			var refreshed = sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER);
			assertNotSame(frame, refreshed, "the completed key edit must refresh dependent controls without a mouse release");
			assertNotSame(display, sizeSlider(screen, Field.DISPLAY_BYTE_MULTIPLIER));
			assertNotNull(model.sizeAdjustment(), "lowering the frame reconciles the initially full display");
			assertTrue(widgets(screen).stream().anyMatch(widget -> hasKey(widget, "settings.pingforit.inventory.size_adjusted")));
			assertEquals(Field.FRAME_BYTE_MULTIPLIER.mask() | Field.DISPLAY_BYTE_MULTIPLIER.mask(), model.dirtyFields());
			assertFocused(screen, refreshed);
			assertGestureCancelled(screen);
			BigDecimal lowered = refreshed.currentValue();
			for (int press = 0; press < 20 && sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER).currentValue().equals(lowered); press++) {
				assertTrue(screen.keyPressed(262, 0, 0), "the replacement must carry keyboard adjustment mode");
			}
			assertEquals(initial, sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER).currentValue());
			assertEquals(0, fixture.options().saves, "ordinary server drafts are not sent or saved by layout refresh");
		});
	}

	@Test
	void suspendingAPendingSizeSliderDragCancelsAllGestureOwnersAndRefreshesAfterReturnWithoutAnotherEdit() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			ServerSettingsModel model = openEditablePerformance(screen);
			var frame = sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER);
			var list = optionsList(screen);
			keyboardFocus(screen, frame);
			Minecraft.getInstance().setLastInputType(InputType.MOUSE);
			double x = frame.getX() + 5;
			double y = frame.getY() + frame.getHeight() / 2.0;
			assertTrue(screen.mouseClicked(x, y, 0));
			assertTrue(screen.isDragging());
			assertTrue(list.isDragging());
			assertTrue(entryFor(screen, frame).isDragging());
			assertSame(frame, sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER), "the pending edit must not rebuild mid-drag");
			assertFalse(screen.keyPressed(0, 0, 0));
			assertSame(frame, sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER), "an intervening key must not finish a live size-slider drag");
			assertNotNull(model.sizeAdjustment());
			String frameDraft = model.inventoryText(Field.FRAME_BYTE_MULTIPLIER);
			String displayDraft = model.inventoryText(Field.DISPLAY_BYTE_MULTIPLIER);
			long dirty = model.dirtyFields();
			var client = Minecraft.getInstance();
			client.setScreen(new ConfirmScreen(ignored -> client.setScreen(screen), Component.literal("Pause"), Component.literal("Return")));
			assertGestureCancelled(screen);
			assertFocused(screen, frame);
			var confirmation = assertInstanceOf(ConfirmScreen.class, client.screen);
			confirmation.mouseReleased(x, y, 0);
			assertTrue(confirmation.keyPressed(256, 0, 0));
			assertSame(screen, client.screen);
			assertSame(list, optionsList(screen));
			assertSame(frame, sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER), "suspension itself must not rebuild the retained page");

			assertFalse(screen.keyPressed(0, 0, 0));

			assertNotSame(frame, sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER), "a suspended pending gesture must not wait for a lost release");
			assertGestureCancelled(screen);
			assertFocused(screen, sizeSlider(screen, Field.FRAME_BYTE_MULTIPLIER));
			assertFalse(screen.mouseDragged(x + 30, y, 0, 30, 0), "a stale list/entry drag must not resume after return");
			assertEquals(frameDraft, model.inventoryText(Field.FRAME_BYTE_MULTIPLIER));
			assertEquals(displayDraft, model.inventoryText(Field.DISPLAY_BYTE_MULTIPLIER));
			assertEquals(dirty, model.dirtyFields());
			assertEquals(0, fixture.options().saves);
		});
	}

	@Test
	void guardedOpenFileFailureRefreshesMountedValueWithoutOpeningOrLeaving(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var failWrites = new AtomicBoolean(true);
		var handler = loadedClientHandler(path, failWrites, """
			{"pingforit-version":"0.4.0-pfi-beta1","entityBlockRenderMode":"ALL"}
			""");
		ClientConfig original = handler.getConfig();
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			keyboardOpenCategory(screen, Category.GEOMETRY_CONFIG);
			var originalOption = dropdown(screen, EntityBlockRenderMode.ALL);
			String replacement = """
				{"pingforit-version":"0.5.0-pfi-beta1","entityBlockRenderMode":"COMPATIBLE"}
				""";
			Files.writeString(path, replacement);
			click(screen, pageWidget(screen, "open_client_config", Button.class));

			assertSame(screen, Minecraft.getInstance().screen, "the file action must not use the root exit dialog");
			assertEquals(1, screen.saveAttempts);
			assertEquals(0, screen.fileOpens);
			assertEquals(replacement, Files.readString(path));
			var newOption = dropdown(screen, EntityBlockRenderMode.COMPATIBLE);
			assertNotSame(originalOption, newOption, "even the already-mounted page must display the reloaded value");
			assertTrue(newOption.getMessage().getString().contains(Component.translatable("value.pingforit.compatible").getString()));
			keyboardFocus(screen, newOption);
			selectByKey(screen, EntityBlockRenderMode.VOXEL_SHAPE_ONLY);
			assertEquals(EntityBlockRenderMode.VOXEL_SHAPE_ONLY, handler.getConfig().getEntityBlockRenderMode());
			assertEquals(EntityBlockRenderMode.ALL, original.getEntityBlockRenderMode());

			failWrites.set(false);
			click(screen, pageWidget(screen, "open_client_config", Button.class));
			assertNull(Minecraft.getInstance().screen);
			assertEquals(2, screen.saveAttempts);
			assertEquals(1, screen.fileOpens);
			handler.load();
			assertEquals(EntityBlockRenderMode.VOXEL_SHAPE_ONLY, handler.getConfig().getEntityBlockRenderMode());
		});
	}

	@Test
	void mountedDragAndChannelInputRebindBeforeEditingAReplacement(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(true), """
			{"pingforit-version":"0.4.0-pfi-beta1","channel":"old","spatialSelector":{"stroke":80,"deadzone":18}}
			""");
		ClientConfig original = handler.getConfig();
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var oldSlider = pageWidget(screen, DEADZONE_ID, AbstractSliderButton.class);
			keyboardFocus(screen, oldSlider);
			Minecraft.getInstance().setLastInputType(InputType.MOUSE);
			int x = oldSlider.getX() + 5;
			int y = oldSlider.getY() + oldSlider.getHeight() / 2;
			assertTrue(screen.mouseClicked(x, y, 0));
			assertTrue(screen.isDragging());
			int oldValue = original.getSpatialSelector().getDeadzone();

			Files.writeString(path, """
				{"pingforit-version":"0.5.0-pfi-beta1","channel":"new","longPressCompatibilityMode":true,
				 "doubleClickDangerAngleDegrees":0,"spatialSelector":{"stroke":80,"deadzone":24}}
				""");
			assertFalse(handler.saveSafely(), "guarded writeback must decline the replaced file");
			ClientConfig replacement = handler.getConfig();
			assertNotSame(original, replacement);
			int savesBeforeRefresh = fixture.options().saves;
			assertFalse(screen.mouseDragged(x + 25, y, 0, 25, 0), "a drag started on the old config may not resume");
			assertGestureCancelled(screen);
			var newSlider = pageWidget(screen, DEADZONE_ID, AbstractSliderButton.class);
			assertNotSame(oldSlider, newSlider);
			assertTrue(newSlider.getMessage().getString().contains("24"));
			assertFocused(screen, newSlider);
			assertFalse(pageWidget(screen, "spatial_selector.gesture_skip_hold_millis", AbstractSliderButton.class).active);
			assertFalse(pageWidget(screen, "double_click_danger_angle_degrees", AbstractSliderButton.class).active);
			assertTrue(keyedWidget(screen, GESTURE_AWARENESS_ID, CycleButton.class).active,
				"Gesture Awareness stays editable while compatibility mode is enabled");
			assertEquals(24, replacement.getSpatialSelector().getDeadzone());
			assertEquals(savesBeforeRefresh, fixture.options().saves, "invalidating the old tree must not replay slider edits");

			int right = newSlider.getRight() - 4;
			assertTrue(screen.mouseClicked(right, newSlider.getY() + 10, 0));
			screen.mouseReleased(right, newSlider.getY() + 10, 0);
			assertEquals(replacement.getSpatialSelector().maxDeadzone(), replacement.getSpatialSelector().getDeadzone());
			assertEquals(oldValue, original.getSpatialSelector().getDeadzone());

			assertTrue(screen.keyPressed(256, 0, 0));
			releaseEscape(screen);
			assertSame(screen, Minecraft.getInstance().screen);
			assertEquals(0, screen.saveAttempts, "leaf Escape is Back, not local persistence");
			keyboardOpenCategory(screen, Category.CHANNEL_NOTICES);
			var oldChannel = pageWidget(screen, "channel", EditBox.class);
			assertEquals("new", oldChannel.getValue());
			keyboardFocus(screen, oldChannel);
			Files.writeString(path, """
				{"pingforit-version":"0.5.0-pfi-beta1","channel":"external"}
				""");
			handler.load();
			assertTrue(screen.charTyped('x', 0));
			var newChannel = pageWidget(screen, "channel", EditBox.class);
			assertNotSame(oldChannel, newChannel);
			assertEquals("externalx", newChannel.getValue());
			assertEquals("externalx", handler.getConfig().getChannel());
			assertEquals("new", replacement.getChannel());
		});
	}

	@Test
	void narrowPageProjectsEachStrokeDragEditBeforeReleaseWithoutMovingTheFocusedSlider() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setStroke(SpatialSelectorSettings.MAX_STROKE);
			selector.setDeadzone(selector.maxDeadzone());
			int highCap = selector.getDeadzone();
			screen.resize(Minecraft.getInstance(), 300, 240);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var list = optionsList(screen);
			var stroke = pageWidget(screen, STROKE_ID, AbstractSliderButton.class);
			var deadzone = pageWidget(screen, DEADZONE_ID, AbstractSliderButton.class);
			keyboardFocus(screen, stroke);
			var strokeEntry = entryFor(screen, stroke);
			var deadzoneEntry = entryFor(screen, deadzone);
			assertNotSame(deadzoneEntry, strokeEntry, "the threshold pair stacks on the narrow page");
			assertEquals(list.getRowWidth(), stroke.getWidth());
			assertEquals(stroke.getWidth(), deadzone.getWidth());
			assertTrue(deadzone.getBottom() <= stroke.getY());
			double scroll = list.getScrollAmount();
			assertTrue(scroll > 0, "the drag must exercise a scrolled viewport");
			double left = sliderX(stroke, 0.0);
			double right = sliderX(stroke, 1.0);
			double y = sliderY(stroke);
			Minecraft.getInstance().setLastInputType(InputType.MOUSE);
			assertDeadzoneProjection(deadzone, highCap, highCap);

			assertTrue(screen.mouseClicked(right, y, 0));
			assertEquals(0, fixture.options().saves, "clicking the occupied stroke stop is not an edit");
			assertTrue(screen.mouseDragged(left, y, 0, left - right, 0));
			assertEquals(SpatialSelectorSettings.MIN_STROKE, selector.getStroke());
			int lowCap = selector.maxDeadzone();
			assertTrue(lowCap < highCap, "the fixture must cross a deadzone cap");
			assertEquals(lowCap, selector.getDeadzone());
			assertDeadzoneProjection(deadzone, lowCap, lowCap);
			assertEquals(1, fixture.options().saves, "the dependency refresh is not a second edit");
			assertTrue(screen.isDragging());
			assertTrue(list.isDragging());
			assertTrue(strokeEntry.isDragging());
			assertFocused(screen, stroke);

			assertTrue(screen.mouseDragged(right, y, 0, right - left, 0), "mouse release is not needed for another adjustment");
			assertEquals(SpatialSelectorSettings.MAX_STROKE, selector.getStroke());
			assertEquals(lowCap, selector.getDeadzone(), "growing the range must not restore the previous value");
			assertDeadzoneProjection(deadzone, lowCap, highCap);
			assertEquals(2, fixture.options().saves);
			assertTrue(screen.isDragging());
			assertSame(strokeEntry, entryFor(screen, stroke));
			assertSame(deadzoneEntry, entryFor(screen, deadzone));
			assertEquals(scroll, list.getScrollAmount());
			assertEquals(y, sliderY(stroke));

			screen.mouseReleased(right, y, 0);
			assertFocused(screen, stroke);
			assertEquals(2, fixture.options().saves, "release must not replay a dependent edit");
			clickSliderAt(screen, deadzone, 1.0);
			assertEquals(highCap, selector.getDeadzone(), "the mounted deadzone slider must edit within the expanded range");
			assertEquals(3, fixture.options().saves);
		});
	}

	@Test
	void keyboardStrokeEditsClampImmediatelyAndDoNotRestoreDeadzoneWhenIncreasingAgain() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setStroke(SpatialSelectorSettings.MAX_STROKE);
			selector.setDeadzone(selector.maxDeadzone());
			int highCap = selector.getDeadzone();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var stroke = pageWidget(screen, STROKE_ID, AbstractSliderButton.class);
			var deadzone = pageWidget(screen, DEADZONE_ID, AbstractSliderButton.class);
			keyboardFocus(screen, stroke);
			Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_ARROW);
			var list = optionsList(screen);
			double scroll = list.getScrollAmount();

			// Vanilla moves a track pixel per key event; not every event crosses a stop.
			for (int press = 0; press < stroke.getWidth() && selector.getDeadzone() == highCap; press++) {
				pressStrokeArrow(screen, fixture.options(), selector, GLFW_KEY_LEFT);
				assertDeadzoneProjection(deadzone, selector.getDeadzone(), selector.maxDeadzone());
				assertFocused(screen, stroke);
			}
			int loweredCap = selector.maxDeadzone();
			assertTrue(loweredCap < highCap, "Left must reach a stroke stop with a smaller deadzone cap");
			assertEquals(loweredCap, selector.getDeadzone());
			for (int press = 0; press < stroke.getWidth() && selector.maxDeadzone() == loweredCap; press++) {
				pressStrokeArrow(screen, fixture.options(), selector, GLFW_KEY_RIGHT);
				assertEquals(loweredCap, selector.getDeadzone());
				assertDeadzoneProjection(deadzone, loweredCap, selector.maxDeadzone());
				assertFocused(screen, stroke);
			}
			assertTrue(selector.maxDeadzone() > loweredCap, "Right must still adjust the existing focused slider");
			assertEquals(scroll, list.getScrollAmount());
			int saves = fixture.options().saves;
			pressEscape(screen);
			releaseEscape(screen);
			assertEquals(loweredCap, selector.getDeadzone(), "leaving the page must not flush a stale deadzone value");
			assertEquals(saves, fixture.options().saves);
		});
	}

	@Test
	void raisingTheStrokeRaisesTheRootDistanceAndTheWheelPagesLowerStop() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var stroke = pageWidget(screen, STROKE_ID, AbstractSliderButton.class);
			keyboardFocus(screen, stroke);
			clickSliderAt(screen, stroke, 1.0);

			assertEquals(SpatialSelectorSettings.MAX_STROKE, selector.getStroke());
			assertEquals(SpatialSelectorSettings.MAX_STROKE, selector.getRootDistance(),
				"raising the entry stroke raises the root menu distance to at least the stroke");

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			keyboardOpenCategory(screen, Category.WHEEL_APPEARANCE);
			var root = pageWidget(screen, ROOT_DISTANCE_ID, AbstractSliderButton.class);
			assertEquals(LanguageUtils.settings(ROOT_DISTANCE_ID)
					.get(LanguageUtils.UNIT_PIXELS.get(SpatialSelectorSettings.MAX_STROKE)).getString(),
				root.getMessage().getString());
			int saves = fixture.options().saves;
			clickSliderAt(screen, root, 0.0);

			assertEquals(SpatialSelectorSettings.MAX_STROKE, selector.getRootDistance(),
				"the Wheel page must not expose a root-distance stop below the current stroke");
			assertEquals(saves, fixture.options().saves,
				"the current stroke is the root slider's minimum, so its left stop is not an edit");
		});
	}

	@Test
	void wheelPageKeepsALegalRootDistanceAboveTheStrokeThroughNavigation() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setStroke(80);
			selector.setRootDistance(100);

			keyboardOpenCategory(screen, Category.WHEEL_APPEARANCE);
			var root = pageWidget(screen, ROOT_DISTANCE_ID, AbstractSliderButton.class);
			assertEquals(LanguageUtils.settings(ROOT_DISTANCE_ID)
					.get(LanguageUtils.UNIT_PIXELS.get(100)).getString(),
				root.getMessage().getString());

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			keyboardOpenCategory(screen, Category.WHEEL_APPEARANCE);
			var reopened = pageWidget(screen, ROOT_DISTANCE_ID, AbstractSliderButton.class);

			assertEquals(100, selector.getRootDistance(),
				"a legal root distance above the stroke survives rebuilding and navigation");
			assertEquals(100, selector.snapshot().rootDistance());
			assertEquals(root.getMessage().getString(), reopened.getMessage().getString());
			assertEquals(0, fixture.options().saves,
				"opening or rebuilding the page must not rewrite a legal root distance");
		});
	}

	@ParameterizedTest
	@ValueSource(ints = {32, 60, 80})
	void oldSavedRootDistancesShowAtLeastTheLoadedStrokeInTheWheelPage(int savedRootDistance, @TempDir Path directory)
		throws Exception {
		Path path = directory.resolve("client-root-distance.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), """
			{"pingforit-version":"0.5.0-pfi-beta1",
			 "spatialSelector":{"deadzone":60,"stroke":80,"rootDistance":%d}}
			""".formatted(savedRootDistance));

		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			keyboardOpenCategory(screen, Category.WHEEL_APPEARANCE);
			var root = pageWidget(screen, ROOT_DISTANCE_ID, AbstractSliderButton.class);

			assertEquals(LanguageUtils.settings(ROOT_DISTANCE_ID)
					.get(LanguageUtils.UNIT_PIXELS.get(80)).getString(),
				root.getMessage().getString());
			assertEquals(80, handler.getConfig().getSpatialSelector().getRootDistance(),
				"saved rootDistance=" + savedRootDistance + " must be raised to the loaded stroke");
		});
	}

	@Test
	void mountedOpacitySlidersUseTheirExpandedRangesAndRetainLegalOffStopValues() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			var selector = config.getSpatialSelector();
			config.setWheelOpacity(147);
			config.setWheelTargetOpacity(147);
			selector.setTrailOpacity(147);
			keyboardOpenCategory(screen, Category.WHEEL_APPEARANCE);

			assertMountedOpacitySlider(fixture, "wheel_opacity", config::getWheelOpacity, 20);
			assertMountedOpacitySlider(fixture, "wheel_target_opacity", config::getWheelTargetOpacity, 20);
			assertMountedOpacitySlider(fixture, "spatial_selector.trail_opacity", selector::getTrailOpacity, 0);
		});
	}

	@Test
	void mountedHighContrastToggleUpdatesTheSelectorPreferenceAndSnapshot() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			keyboardOpenCategory(screen, Category.WHEEL_APPEARANCE);
			var frozen = selector.snapshot();
			var toggle = keyedWidget(screen, HIGH_CONTRAST_ID, CycleButton.class);

			assertFalse(selector.isHighContrastEnabled());
			keyboardFocus(screen, toggle);
			click(screen, toggle);

			assertTrue(selector.isHighContrastEnabled());
			assertTrue(selector.snapshot().highContrastEnabled());
			assertFalse(frozen.highContrastEnabled(), "a held snapshot keeps its press-time choice");
			assertEquals(1, fixture.options().saves, "the native cycle action saves once");
		});
	}

	@Test
	void mixedModeHoverEditsOnlyHideDwellSlidersAndSurviveChangingModes() throws Exception {
		withScreen((@NotNull Fixture fixture) -> {
			final @NotNull var screen = fixture.screen();
			final @NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			selector.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
			selector.setSubmenuHoverEnabled(true);
			selector.setDwellMillis(950);
			selector.setHoverMillis(650);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			final @NotNull var hover = keyedWidget(screen, SUBMENU_HOVER_ID, CycleButton.class);
			assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + SUBMENU_HOVER_ID + ".tooltip"), buttonHint(hover));
			keyboardFocus(screen, hover);
			pressKey(screen, GLFW_KEY_SPACE);
			assertFalse(selector.isSubmenuHoverEnabled());
			assertFocused(screen, keyedWidget(screen, SUBMENU_HOVER_ID, CycleButton.class));
			assertFalse(hasKeyedWidget(screen, ENTRY_DWELL_ID));
			assertFalse(hasKeyedWidget(screen, BACK_DWELL_ID));
			assertTrue(hasKeyedWidget(screen, STROKE_ID));
			assertTrue(hasKeyedWidget(screen, DEADZONE_ID));
			assertEquals(1, fixture.options().saves);

			keyboardFocus(screen, dropdown(screen, WheelControlMode.PING_KEY_AND_LEFT_CLICK));
			selectByKey(screen, WheelControlMode.PING_KEY_ONLY);
			assertFalse(hasKeyedWidget(screen, SUBMENU_HOVER_ID));
			assertTrue(hasKeyedWidget(screen, ENTRY_DWELL_ID), "Ping alone always allows hover");
			assertTrue(hasKeyedWidget(screen, BACK_DWELL_ID));
			selectByKey(screen, WheelControlMode.PING_KEY_AND_LEFT_CLICK);
			final @NotNull var restored = keyedWidget(screen, SUBMENU_HOVER_ID, CycleButton.class);
			assertEquals(Boolean.FALSE, restored.getValue());
			assertFalse(hasKeyedWidget(screen, ENTRY_DWELL_ID));
			assertFalse(hasKeyedWidget(screen, BACK_DWELL_ID));
			keyboardFocus(screen, restored);
			click(screen, restored);
			assertTrue(selector.isSubmenuHoverEnabled());
			assertDwellCaption(pageWidget(screen, ENTRY_DWELL_ID, AbstractSliderButton.class), "950ms");
			assertDwellCaption(pageWidget(screen, BACK_DWELL_ID, AbstractSliderButton.class), BACK_DWELL_ID, "650ms");
			assertEquals(4, fixture.options().saves, "remounting the sliders must not rewrite off-stop values");
		});
	}

	@Test
	void mountedEscapeCancelsWheelStaysAnIndependentRowInEveryWheelControlMode() throws Exception {
		withScreen((@NotNull Fixture fixture) -> {
			final @NotNull var screen = fixture.screen();
			final @NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			assertTrue(selector.isEscapeCancelsWheel(), "Escape cancels the open wheel by default");
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			final @NotNull var list = optionsList(screen);

			for (@NotNull WheelControlMode mode : WheelControlMode.values()) {
				if (selector.getWheelControlMode() != mode) {
					keyboardFocus(screen, dropdown(screen, selector.getWheelControlMode()));
					selectByKey(screen, mode);
				}
				final @NotNull var wheelMode = dropdown(screen, mode);
				final @NotNull var escape = keyedWidget(screen, ESCAPE_CANCELS_WHEEL_ID, CycleButton.class);
				assertTrue(escape.visible && escape.active, mode + " keeps Escape cancellation editable");
				assertEquals(Boolean.TRUE, escape.getValue(), mode.toString());
				assertEquals(List.of(escape), entryFor(screen, escape).children(),
					"Escape cancellation occupies its own full-width row");
				assertEquals(list.getRowWidth(), escape.getWidth(), mode.toString());

				final @NotNull @Unmodifiable List<@NotNull ContainerEventHandler> rows = entries(screen);
				final int wheelModeRow = rows.indexOf(entryFor(screen, wheelMode));
				final int escapeRow = rows.indexOf(entryFor(screen, escape));
				assertEquals(wheelModeRow + 1, escapeRow, "Escape cancellation follows Wheel Controls in " + mode);
				if (mode == WheelControlMode.LEFT_CLICK_ONLY) {
					final @NotNull var systemCursor = keyedWidget(screen, USE_SYSTEM_CURSOR_ID, CycleButton.class);
					assertEquals(escapeRow + 1, rows.indexOf(entryFor(screen, systemCursor)),
						"Use System Cursor follows Escape cancellation in Left Click Only");
				} else {
					assertFalse(hasKeyedWidget(screen, USE_SYSTEM_CURSOR_ID),
						"Use System Cursor remains hidden in " + mode);
				}
			}
		});
	}

	@Test
	void mountedEscapeCancelsWheelToggleEditsPreferenceWithoutRebuildingThePage() throws Exception {
		withScreen((@NotNull Fixture fixture) -> {
			final @NotNull var screen = fixture.screen();
			final @NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			final @NotNull var list = optionsList(screen);
			final @NotNull var toggle = keyedWidget(screen, ESCAPE_CANCELS_WHEEL_ID, CycleButton.class);
			assertEquals(Boolean.TRUE, toggle.getValue(), "Escape cancellation starts on");
			assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + ESCAPE_CANCELS_WHEEL_ID + ".tooltip"),
				buttonHint(toggle));
			assertTrue(toggle.visible && toggle.active);
			final @NotNull var frozen = selector.snapshot();
			assertTrue(frozen.escapeCancelsWheel());

			keyboardFocus(screen, toggle);
			final @NotNull var entry = entryFor(screen, toggle);
			final double scroll = list.getScrollAmount();
			final @NotNull @Unmodifiable List<@NotNull ContainerEventHandler> rows = entries(screen);

			pressKey(screen, GLFW_KEY_SPACE);
			assertFalse(selector.isEscapeCancelsWheel());
			assertEquals(Boolean.FALSE, toggle.getValue());
			assertFocused(screen, toggle);
			assertSame(toggle, keyedWidget(screen, ESCAPE_CANCELS_WHEEL_ID, CycleButton.class),
				"toggling must reuse the mounted switch instead of rebuilding the page");
			assertSame(entry, entryFor(screen, toggle));
			assertSame(list, optionsList(screen));
			assertEquals(rows, entries(screen));
			assertEquals(scroll, list.getScrollAmount(), "toggling must not move the retained viewport");
			assertEquals(1, fixture.options().saves, "the native cycle action saves once");
			assertTrue(frozen.escapeCancelsWheel(), "a held snapshot keeps its press-time cancellation choice");
			assertFalse(selector.snapshot().escapeCancelsWheel());

			click(screen, toggle);
			assertTrue(selector.isEscapeCancelsWheel());
			assertEquals(Boolean.TRUE, toggle.getValue());
			assertSame(toggle, keyedWidget(screen, ESCAPE_CANCELS_WHEEL_ID, CycleButton.class));
			assertEquals(rows, entries(screen));
			assertEquals(scroll, list.getScrollAmount());
			assertEquals(2, fixture.options().saves, "the mouse click saves once more without a rebuild");
		});
	}

	@Test
	void systemCursorChoiceIsShownOnlyInLeftClickOnlyAndHidesSensitivityWhileActive() throws Exception {
		withScreen((@NotNull Fixture fixture) -> {
			final @NotNull var screen = fixture.screen();
			final @NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			selector.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
			selector.setUseSystemCursor(false);
			selector.setVirtualPointerSensitivity(new BigDecimal("0.63"));
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);

			assertFalse(hasKeyedWidget(screen, USE_SYSTEM_CURSOR_ID));
			assertTrue(hasKeyedWidget(screen, SENSITIVITY_ID));

			keyboardFocus(screen, dropdown(screen, WheelControlMode.PING_KEY_ONLY));
			selectByKey(screen, WheelControlMode.LEFT_CLICK_ONLY);
			assertTrue(hasKeyedWidget(screen, USE_SYSTEM_CURSOR_ID));
			final @NotNull var toggle = keyedWidget(screen, USE_SYSTEM_CURSOR_ID, CycleButton.class);
			assertEquals(Boolean.FALSE, toggle.getValue());
			assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + USE_SYSTEM_CURSOR_ID + ".tooltip"),
				buttonHint(toggle));
			assertTrue(hasKeyedWidget(screen, SENSITIVITY_ID));
			assertEquals(1, fixture.options().saves);
			final @NotNull var inactiveBefore = selector.snapshot();
			assertFalse(inactiveBefore.systemCursorActive());

			keyboardFocus(screen, toggle);
			click(screen, toggle);
			assertTrue(selector.isUseSystemCursor());
			assertTrue(selector.snapshot().systemCursorActive());
			assertTrue(hasKeyedWidget(screen, USE_SYSTEM_CURSOR_ID));
			assertFalse(hasKeyedWidget(screen, SENSITIVITY_ID),
				"the virtual pointer sensitivity row is hidden while the system cursor is active");
			assertEquals(new BigDecimal("0.63"), selector.getVirtualPointerSensitivity());
			assertFalse(inactiveBefore.systemCursorActive(), "a held snapshot keeps its press-time cursor choice");
			assertEquals(2, fixture.options().saves);

			final @NotNull var active = selector.snapshot();
			assertTrue(active.systemCursorActive());
			keyboardFocus(screen, dropdown(screen, WheelControlMode.LEFT_CLICK_ONLY));
			selectByKey(screen, WheelControlMode.PING_KEY_ONLY);
			assertFalse(hasKeyedWidget(screen, USE_SYSTEM_CURSOR_ID));
			assertTrue(hasKeyedWidget(screen, SENSITIVITY_ID));
			assertTrue(selector.isUseSystemCursor(), "other modes retain the stored system cursor choice");
			assertFalse(selector.snapshot().systemCursorActive());
			assertTrue(active.systemCursorActive(), "the held snapshot keeps its active system cursor choice");
			assertEquals(new BigDecimal("0.63"), selector.getVirtualPointerSensitivity());
			assertEquals(3, fixture.options().saves);

			keyboardFocus(screen, dropdown(screen, WheelControlMode.PING_KEY_ONLY));
			selectByKey(screen, WheelControlMode.LEFT_CLICK_ONLY);
			assertEquals(Boolean.TRUE, keyedWidget(screen, USE_SYSTEM_CURSOR_ID, CycleButton.class).getValue());
			assertFalse(hasKeyedWidget(screen, SENSITIVITY_ID));
			assertEquals(new BigDecimal("0.63"), selector.getVirtualPointerSensitivity());
			assertEquals(4, fixture.options().saves);

			final @NotNull var restored = keyedWidget(screen, USE_SYSTEM_CURSOR_ID, CycleButton.class);
			keyboardFocus(screen, restored);
			click(screen, restored);
			assertFalse(selector.isUseSystemCursor());
			assertTrue(hasKeyedWidget(screen, SENSITIVITY_ID));
			assertFalse(selector.snapshot().systemCursorActive());
			assertEquals(new BigDecimal("0.63"), selector.getVirtualPointerSensitivity());
			assertEquals(5, fixture.options().saves);
		});
	}

	@ParameterizedTest
	@EnumSource(value = WheelControlMode.class, names = {"PING_KEY_AND_LEFT_CLICK", "LEFT_CLICK_ONLY"})
	void switchingToClickControlsKeepsOpeningAndScrollingButDropsFullMapping(@NotNull WheelControlMode mode) throws Exception {
		withScreen((@NotNull Fixture fixture) -> {
			final @NotNull var screen = fixture.screen();
			final @NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			fixture.config().setLongPressCompatibilityMode(false);
			fixture.config().setGestureSkipHoldEnabled(true);
			selector.setWheelControlMode(WheelControlMode.PING_KEY_ONLY);
			selector.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
			selector.setGestureAwarenessEnabled(true);
			selector.setBackGestureAwarenessDisabled(true);
			selector.setSubmenuHoverEnabled(true);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			final @NotNull var button = dropdown(screen, WheelControlMode.PING_KEY_ONLY);
			keyboardFocus(screen, button);
			final @NotNull var list = optionsList(screen);
			double scroll = scrollToVisibleListWidget(list, button, 25);
			pressKey(screen, GLFW_KEY_ENTER);
			highlight(screen, openMenu(screen, button), mode);
			assertEquals(InventoryInteractionMode.FULL_MAPPING, selector.getInventoryInteractionMode());
			assertFalse(hasKeyedWidget(screen, SUBMENU_HOVER_ID));
			assertTrue(hasKeyedWidget(screen, BACK_GESTURE_EXCEPTION_ID));
			assertEquals(0, fixture.options().saves);
			pressKey(screen, GLFW_KEY_ENTER);

			assertFocused(screen, dropdown(screen, mode));
			assertEquals(Math.min(scroll, list.getMaxScroll()), list.getScrollAmount());
			assertEquals(InventoryInteractionMode.FREE, selector.getInventoryInteractionMode());
			assertFalse(hasKeyedWidget(screen, "spatial_selector.inventory_interaction_mode"));
			assertFalse(hasKeyedWidget(screen, GESTURE_AWARENESS_ID));
			assertFalse(hasKeyedWidget(screen, BACK_GESTURE_EXCEPTION_ID));
			boolean mixed = mode == WheelControlMode.PING_KEY_AND_LEFT_CLICK;
			assertEquals(mixed, hasKeyedWidget(screen, SUBMENU_HOVER_ID));
			assertEquals(mixed, hasKeyedWidget(screen, ENTRY_DWELL_ID));
			assertEquals(mixed, hasKeyedWidget(screen, BACK_DWELL_ID));
			final @NotNull var shortcut = keyedWidget(screen, "spatial_selector.gesture_skip_hold_enabled", CycleButton.class);
			assertTrue(shortcut.active);
			assertEquals(Boolean.TRUE, shortcut.getValue());
			for (@NotNull String id : List.of("spatial_selector.gesture_skip_hold_millis", SENSITIVITY_ID,
				INVENTORY_EDGE_SCROLL_RATE_ID, INVENTORY_WHEEL_SENSITIVITY_ID, INVENTORY_WHEEL_ACCELERATION_ID)) {
				assertTrue(keyedWidget(screen, id, AbstractSliderButton.class).active, id);
			}
			assertEquals(1, fixture.options().saves);

			selectByKey(screen, WheelControlMode.PING_KEY_ONLY);
			assertTrue(dropdown(screen, InventoryInteractionMode.FREE).active, "Full Mapping is not restored");
			assertEquals(Boolean.TRUE, keyedWidget(screen, GESTURE_AWARENESS_ID, CycleButton.class).getValue());
			assertEquals(Boolean.TRUE, keyedWidget(screen, BACK_GESTURE_EXCEPTION_ID, CycleButton.class).getValue());
			assertTrue(selector.isSubmenuHoverEnabled());
			assertEquals(2, fixture.options().saves);
		});
	}

	@Test
	void mountedGestureAwarenessShowsTheEditableBackExceptionAndHidesItWithoutClearingIt() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setGestureAwarenessEnabled(false);
			selector.setBackGestureAwarenessDisabled(false);
			selector.setHoverMillis(650);
			var before = selector.snapshot();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var gesture = keyedWidget(screen, GESTURE_AWARENESS_ID, CycleButton.class);
			var dwell = pageWidget(screen, BACK_DWELL_ID, AbstractSliderButton.class);
			assertGestureRows(screen, List.of(gesture, dwell));
			assertTrue(dwell.active, "Back-Hover Dwell is editable even with Gesture Awareness off");

			keyboardFocus(screen, gesture);
			click(screen, gesture);
			assertTrue(selector.isGestureAwarenessEnabled());
			assertFalse(selector.isBackGestureAwarenessDisabled(), "opening the exception must not enable it");
			gesture = keyedWidget(screen, GESTURE_AWARENESS_ID, CycleButton.class);
			var exception = keyedWidget(screen, BACK_GESTURE_EXCEPTION_ID, CycleButton.class);
			assertGestureRows(screen, List.of(gesture, exception, pageWidget(screen, BACK_DWELL_ID, AbstractSliderButton.class)));
			assertTrue(exception.visible && exception.active);
			assertEquals(Boolean.FALSE, exception.getValue());
			assertEquals(1, fixture.options().saves);

			keyboardFocus(screen, exception);
			click(screen, exception);
			var enabled = selector.snapshot();
			assertTrue(enabled.gestureAwarenessEnabled(), "editing the exception must not toggle the global preference");
			assertTrue(enabled.backGestureAwarenessDisabled());
			assertFalse(before.gestureAwarenessEnabled(), "the held snapshot retains its press-time global choice");
			assertFalse(before.backGestureAwarenessDisabled(), "the held snapshot retains its press-time exception");

			keyboardFocus(screen, gesture);
			assertTrue(screen.keyPressed(32, 0, 0));
			screen.keyReleased(32, 0, 0);
			assertFalse(selector.isGestureAwarenessEnabled());
			assertTrue(selector.isBackGestureAwarenessDisabled(), "hiding the exception must preserve its stored value");
			assertTrue(enabled.gestureAwarenessEnabled());
			gesture = keyedWidget(screen, GESTURE_AWARENESS_ID, CycleButton.class);
			dwell = pageWidget(screen, BACK_DWELL_ID, AbstractSliderButton.class);
			assertGestureRows(screen, List.of(gesture, dwell));
			assertTrue(dwell.active);
			assertEquals(650, selector.getHoverMillis(), "changing the switches must not change Back-Hover Dwell");
			assertEquals(3, fixture.options().saves, "row removal must not replay any of the three edits");

			keyboardFocus(screen, gesture);
			click(screen, gesture);
			var restored = keyedWidget(screen, BACK_GESTURE_EXCEPTION_ID, CycleButton.class);
			assertTrue(restored.visible && restored.active);
			assertEquals(Boolean.TRUE, restored.getValue(), "the re-mounted exception displays the retained choice");
			assertEquals(4, fixture.options().saves, "re-mounting itself is not another edit");
		});
	}

	@Test
	void mountedFontSizeSlidersCapDisplayedValuesAtFourHundredPercent() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var config = fixture.config();
			config.setWheelFontSize(1000);
			config.setWheelTargetFontSize(1000);
			assertEquals(400, config.getWheelFontSize());
			assertEquals(400, config.getWheelTargetFontSize());
			keyboardOpenCategory(screen, Category.WHEEL_APPEARANCE);

			assertMountedFontSizeSlider(fixture, "wheel_font_size", config::getWheelFontSize);
			assertMountedFontSizeSlider(fixture, "wheel_target_font_size", config::getWheelTargetFontSize);
		});
	}

	@Test
	void offStopSensitivityKeepsItsExactCaptionAndValueThroughResizeNavigationAndDone(@TempDir Path directory)
		throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), OFF_STOP_SENSITIVITY_CONFIG);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			assertOffStopSensitivityProjection(screen, handler, "first entry");

			screen.resize(client, 300, 360);
			assertOffStopSensitivityProjection(screen, handler, "after resize");

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			assertSensitivity(handler, OFF_STOP_SENSITIVITY, "Back must not snap the value");
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			assertOffStopSensitivityProjection(screen, handler, "after re-entry");

			pressEscape(screen);
			releaseEscape(screen);
			assertEquals(0, screen.saveAttempts, "leaf navigation is not final close");
			assertSensitivity(handler, OFF_STOP_SENSITIVITY, "leaf Escape must not snap the value");
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertNull(client.screen);
			assertEquals(1, screen.saveAttempts);
			assertSensitivity(handler, OFF_STOP_SENSITIVITY, "Done must preserve the exact value");
			assertEquals(OFF_STOP_SENSITIVITY_CONFIG, Files.readString(path), "untouched close must not rewrite the source");
		});
	}

	@Test
	void mountedSensitivitySliderEditsOnlyWhenDraggedOrKeyedToAnotherStop(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), OFF_STOP_SENSITIVITY_CONFIG);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var slider = pageWidget(screen, SENSITIVITY_ID, AbstractSliderButton.class);
			keyboardFocus(screen, slider);
			client.setLastInputType(InputType.MOUSE);
			// Vanilla uses an eight-pixel handle, with the mouse position at its center.
			double trackStart = slider.getX() + 4;
			int trackWidth = slider.getWidth() - 8;
			double y = slider.getY() + slider.getHeight() / 2.0;
			int projectedStop = sensitivityStopIndex(PROJECTED_SENSITIVITY_STOP);
			int draggedStop = sensitivityStopIndex(DRAGGED_SENSITIVITY_STOP);
			assertTrue(draggedStop < VirtualPointerSensitivityScale.LAST_INDEX, "the dragged stop needs a higher neighbour");
			double quarterStopWidth = 0.25 * trackWidth / (VirtualPointerSensitivityScale.LAST_INDEX + 1);
			double sameStopX = trackStart + trackWidth * sensitivityStopPosition(projectedStop) + quarterStopWidth;
			double draggedX = trackStart + trackWidth * sensitivityStopPosition(draggedStop);
			var draggedValue = VirtualPointerSensitivityScale.valueAt(draggedStop);
			var keyedValue = VirtualPointerSensitivityScale.valueAt(draggedStop + 1);

			assertTrue(screen.mouseClicked(sameStopX, y, 0));
			screen.mouseReleased(sameStopX, y, 0);
			assertSensitivity(handler, OFF_STOP_SENSITIVITY, "moving within the occupied stop is not an edit");
			assertTrue(screen.mouseClicked(sameStopX, y, 0));
			assertTrue(screen.mouseDragged(draggedX, y, 0, draggedX - sameStopX, 0));
			screen.mouseReleased(draggedX, y, 0);
			assertSensitivity(handler, draggedValue,
				"dragging to the " + draggedValue.toPlainString() + " stop must select its table value");

			keyboardFocus(screen, pageWidget(screen, SENSITIVITY_ID, AbstractSliderButton.class));
			client.setLastInputType(InputType.KEYBOARD_ARROW);
			// A vanilla arrow press moves one track pixel, so the track width bounds crossing a stop.
			for (int press = 0; press < trackWidth && draggedValue.compareTo(sensitivity(handler)) == 0; press++) {
				assertTrue(screen.keyPressed(GLFW_KEY_RIGHT, 0, 0));
				screen.keyReleased(GLFW_KEY_RIGHT, 0, 0);
			}
			assertSensitivity(handler, keyedValue, "Right must select the next table value, not skip it");
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertNull(client.screen);
			handler.load();
			assertSensitivity(handler, keyedValue, "final close must persist the selected table value");
		});
	}

	@Test
	void inventoryInteractionModeRebuildsAfterDispatchAndRetainsHiddenInventorySliders() throws Exception {
		withScreen(fixture -> {
			@NotNull var screen = fixture.screen();
			@NotNull var list = optionsList(screen);
			@NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			selector.setInventoryInteractionMode(InventoryInteractionMode.FREE);
			selector.setVirtualPointerSensitivity(OFF_STOP_SENSITIVITY);
			selector.setInventoryEdgeScrollRate(OFF_STOP_EDGE_SCROLL_RATE);
			selector.setInventoryWheelSensitivity(OFF_STOP_WHEEL_SENSITIVITY);
			selector.setInventoryWheelAcceleration(OFF_STOP_WHEEL_ACCELERATION);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);

			@NotNull var mode = dropdown(screen, InventoryInteractionMode.FREE);
			@NotNull var rate = keyedWidget(screen, INVENTORY_EDGE_SCROLL_RATE_ID, AbstractSliderButton.class);
			@NotNull var wheelSensitivity =
				keyedWidget(screen, INVENTORY_WHEEL_SENSITIVITY_ID, AbstractSliderButton.class);
			@NotNull var wheelAcceleration =
				keyedWidget(screen, INVENTORY_WHEEL_ACCELERATION_ID, AbstractSliderButton.class);
			@NotNull @Unmodifiable List<@NotNull ContainerEventHandler> rows = entries(screen);
			int modeRow = rows.indexOf(entryFor(screen, mode));
			assertEquals(List.of(rate), entryFor(screen, rate).children(),
				"Inventory Edge Scroll Rate occupies its own full-width row");
			assertEquals(List.of(wheelSensitivity), entryFor(screen, wheelSensitivity).children(),
				"Inventory Wheel Sensitivity occupies its own full-width row");
			assertEquals(List.of(wheelAcceleration), entryFor(screen, wheelAcceleration).children(),
				"Inventory Wheel Acceleration occupies its own full-width row");
			assertEquals(modeRow + 1, rows.indexOf(entryFor(screen, rate)),
				"Inventory Edge Scroll Rate follows the interaction mode dropdown");
			assertEquals(modeRow + 2, rows.indexOf(entryFor(screen, wheelSensitivity)),
				"Inventory Wheel Sensitivity follows Inventory Edge Scroll Rate");
			assertEquals(modeRow + 3, rows.indexOf(entryFor(screen, wheelAcceleration)),
				"Inventory Wheel Acceleration follows Inventory Wheel Sensitivity");
			assertMultiplierSliderProjection(rate, INVENTORY_EDGE_SCROLL_RATE_ID,
				OFF_STOP_EDGE_SCROLL_RATE, PROJECTED_EDGE_SCROLL_RATE_STOP);
			assertMultiplierSliderProjection(wheelSensitivity, INVENTORY_WHEEL_SENSITIVITY_ID,
				OFF_STOP_WHEEL_SENSITIVITY, PROJECTED_WHEEL_SENSITIVITY_STOP);
			assertWheelPercentSliderProjection(wheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID,
				OFF_STOP_WHEEL_ACCELERATION, PROJECTED_WHEEL_ACCELERATION_STOP);

			int saves = fixture.options().saves;
			// Browsing and confirming the current mode must leave the mounted tree and saves untouched.
			scrollToVisibleListWidget(list, mode, 25);
			keyboardFocus(screen, mode);
			double scroll = scrollToVisibleListWidget(list, mode, 25);
			pressKey(screen, GLFW_KEY_ENTER);
			@NotNull var menu = openMenu(screen, mode);
			highlight(screen, menu, InventoryInteractionMode.FULL_MAPPING);
			assertEquals(InventoryInteractionMode.FREE, selector.getInventoryInteractionMode());
			assertTrue(hasKeyedWidget(screen, INVENTORY_EDGE_SCROLL_RATE_ID),
				"browsing the dropdown must not hide the rate row");
			assertTrue(hasKeyedWidget(screen, INVENTORY_WHEEL_SENSITIVITY_ID),
				"browsing the dropdown must not hide the wheel sensitivity row");
			assertTrue(hasKeyedWidget(screen, INVENTORY_WHEEL_ACCELERATION_ID),
				"browsing the dropdown must not hide the wheel acceleration row");
			assertSame(mode, dropdown(screen, InventoryInteractionMode.FREE));
			assertEquals(saves, fixture.options().saves);
			pressKey(screen, GLFW_KEY_ESCAPE);
			assertNull(screen.dropdownMenu());
			keyboardFocus(screen, mode);
			selectByKey(screen, InventoryInteractionMode.FREE);
			assertSame(mode, dropdown(screen, InventoryInteractionMode.FREE),
				"confirming the current mode must not rebuild the page");
			assertSame(rate, keyedWidget(screen, INVENTORY_EDGE_SCROLL_RATE_ID, AbstractSliderButton.class));
			assertSame(wheelSensitivity,
				keyedWidget(screen, INVENTORY_WHEEL_SENSITIVITY_ID, AbstractSliderButton.class));
			assertSame(wheelAcceleration,
				keyedWidget(screen, INVENTORY_WHEEL_ACCELERATION_ID, AbstractSliderButton.class));
			assertEquals(saves, fixture.options().saves);

			keyboardFocus(screen, mode);
			fixture.options().onSave = () -> {
				assertEquals(InventoryInteractionMode.FULL_MAPPING, selector.getInventoryInteractionMode());
				assertSame(mode, dropdown(screen, InventoryInteractionMode.FULL_MAPPING),
					"the native save callback must finish before the page is rebuilt");
				assertTrue(widgets(screen).contains(rate),
					"the native save callback must finish before the rate row is hidden");
				assertTrue(widgets(screen).contains(wheelSensitivity),
					"the native save callback must finish before the wheel sensitivity row is hidden");
				assertTrue(widgets(screen).contains(wheelAcceleration),
					"the native save callback must finish before the wheel acceleration row is hidden");
			};
			selectByKey(screen, InventoryInteractionMode.FULL_MAPPING);
			fixture.options().onSave = null;

			@NotNull var fullMapping = dropdown(screen, InventoryInteractionMode.FULL_MAPPING);
			assertNotSame(mode, fullMapping, "confirming Full Mapping rebuilds the page after dispatch");
			assertFocused(screen, fullMapping);
			assertSame(list, optionsList(screen));
			assertEquals(Math.min(scroll, list.getMaxScroll()), list.getScrollAmount(),
				"the rebuilt page retains the scrolled viewport");
			assertFalse(hasKeyedWidget(screen, INVENTORY_EDGE_SCROLL_RATE_ID),
				"Inventory Edge Scroll Rate is absent in Full Mapping");
			assertFalse(hasKeyedWidget(screen, INVENTORY_WHEEL_SENSITIVITY_ID),
				"Inventory Wheel Sensitivity is absent in Full Mapping");
			assertFalse(hasKeyedWidget(screen, INVENTORY_WHEEL_ACCELERATION_ID),
				"Inventory Wheel Acceleration is absent in Full Mapping");
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				OFF_STOP_WHEEL_SENSITIVITY, OFF_STOP_WHEEL_ACCELERATION,
				"hiding the free-mode inventory sliders retains their exact stored values without changing other multipliers");
			assertEquals(saves + 1, fixture.options().saves);

			int beforeReturnSaves = fixture.options().saves;
			selectByKey(screen, InventoryInteractionMode.FREE);
			@NotNull var restoredMode = dropdown(screen, InventoryInteractionMode.FREE);
			assertNotSame(fullMapping, restoredMode);
			assertFocused(screen, restoredMode);
			assertSame(list, optionsList(screen));
			@NotNull var restoredRate = keyedWidget(screen, INVENTORY_EDGE_SCROLL_RATE_ID, AbstractSliderButton.class);
			@NotNull var restoredWheelSensitivity =
				keyedWidget(screen, INVENTORY_WHEEL_SENSITIVITY_ID, AbstractSliderButton.class);
			@NotNull var restoredWheelAcceleration =
				keyedWidget(screen, INVENTORY_WHEEL_ACCELERATION_ID, AbstractSliderButton.class);
			assertNotSame(rate, restoredRate, "returning to Free re-mounts the rate slider");
			assertNotSame(wheelSensitivity, restoredWheelSensitivity,
				"returning to Free re-mounts the wheel sensitivity slider");
			assertNotSame(wheelAcceleration, restoredWheelAcceleration,
				"returning to Free re-mounts the wheel acceleration slider");
			assertMultiplierSliderProjection(restoredRate, INVENTORY_EDGE_SCROLL_RATE_ID,
				OFF_STOP_EDGE_SCROLL_RATE, PROJECTED_EDGE_SCROLL_RATE_STOP);
			assertMultiplierSliderProjection(restoredWheelSensitivity, INVENTORY_WHEEL_SENSITIVITY_ID,
				OFF_STOP_WHEEL_SENSITIVITY, PROJECTED_WHEEL_SENSITIVITY_STOP);
			assertWheelPercentSliderProjection(restoredWheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID,
				OFF_STOP_WHEEL_ACCELERATION, PROJECTED_WHEEL_ACCELERATION_STOP);
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				OFF_STOP_WHEEL_SENSITIVITY, OFF_STOP_WHEEL_ACCELERATION,
				"returning to Free must not change any stored multiplier or percentage");
			assertEquals(beforeReturnSaves + 1, fixture.options().saves);
		});
	}

	@Test
	void mountedEdgeScrollRateAndSensitivitySlidersKeepOffStopValuesAndEditIndependently() throws Exception {
		withScreen(fixture -> {
			@NotNull var screen = fixture.screen();
			@NotNull var list = optionsList(screen);
			@NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			selector.setInventoryInteractionMode(InventoryInteractionMode.FREE);
			selector.setVirtualPointerSensitivity(OFF_STOP_SENSITIVITY);
			selector.setInventoryEdgeScrollRate(OFF_STOP_EDGE_SCROLL_RATE);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);

			@NotNull var sensitivity = pageWidget(screen, SENSITIVITY_ID, AbstractSliderButton.class);
			@NotNull var edge = pageWidget(screen, INVENTORY_EDGE_SCROLL_RATE_ID, AbstractSliderButton.class);
			assertMultiplierSliderProjection(sensitivity, SENSITIVITY_ID,
				OFF_STOP_SENSITIVITY, PROJECTED_SENSITIVITY_STOP);
			assertMultiplierSliderProjection(edge, INVENTORY_EDGE_SCROLL_RATE_ID,
				OFF_STOP_EDGE_SCROLL_RATE, PROJECTED_EDGE_SCROLL_RATE_STOP);

			int projectedEdgeStop = sensitivityStopIndex(PROJECTED_EDGE_SCROLL_RATE_STOP);
			int saves = fixture.options().saves;
			scrollToVisibleListWidget(list, edge, 25);
			keyboardFocus(screen, edge);
			scrollToVisibleListWidget(list, edge, 25);
			clickSliderAt(screen, edge, sensitivityStopPosition(projectedEdgeStop));
			assertScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				"staying in the projected edge stop must keep the exact off-stop value");
			assertEquals(saves, fixture.options().saves);

			int nextStop = projectedEdgeStop + 1;
			@NotNull var nextRate = VirtualPointerSensitivityScale.valueAt(nextStop);
			clickSliderAt(screen, edge, sensitivityStopPosition(nextStop));
			assertScaleValues(selector, OFF_STOP_SENSITIVITY, nextRate,
				"crossing an edge stop edits only the edge scroll rate");
			assertMultiplierSliderProjection(edge, INVENTORY_EDGE_SCROLL_RATE_ID, nextRate, nextRate);
			assertEquals(saves + 1, fixture.options().saves);

			int projectedSensitivityStop = sensitivityStopIndex(PROJECTED_SENSITIVITY_STOP);
			saves = fixture.options().saves;
			scrollToVisibleListWidget(list, sensitivity, 25);
			keyboardFocus(screen, sensitivity);
			scrollToVisibleListWidget(list, sensitivity, 25);
			clickSliderAt(screen, sensitivity, sensitivityStopPosition(projectedSensitivityStop));
			assertScaleValues(selector, OFF_STOP_SENSITIVITY, nextRate,
				"staying in the projected sensitivity stop must keep the exact off-stop value");
			assertEquals(saves, fixture.options().saves);

			int nextSensitivityStop = projectedSensitivityStop + 1;
			@NotNull var nextSensitivity = VirtualPointerSensitivityScale.valueAt(nextSensitivityStop);
			clickSliderAt(screen, sensitivity, sensitivityStopPosition(nextSensitivityStop));
			assertScaleValues(selector, nextSensitivity, nextRate,
				"crossing a sensitivity stop edits only pointer sensitivity");
			assertMultiplierSliderProjection(sensitivity, SENSITIVITY_ID, nextSensitivity, nextSensitivity);
			assertEquals(saves + 1, fixture.options().saves);
		});
	}

	@Test
	void mountedInventoryWheelSlidersKeepOffStopValuesAndEditIndependently() throws Exception {
		withScreen(fixture -> {
			@NotNull var screen = fixture.screen();
			@NotNull var list = optionsList(screen);
			@NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			selector.setInventoryInteractionMode(InventoryInteractionMode.FREE);
			selector.setVirtualPointerSensitivity(OFF_STOP_SENSITIVITY);
			selector.setInventoryEdgeScrollRate(OFF_STOP_EDGE_SCROLL_RATE);
			selector.setInventoryWheelSensitivity(OFF_STOP_WHEEL_SENSITIVITY);
			selector.setInventoryWheelAcceleration(OFF_STOP_WHEEL_ACCELERATION);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);

			@NotNull var wheelSensitivity = pageWidget(screen, INVENTORY_WHEEL_SENSITIVITY_ID, AbstractSliderButton.class);
			@NotNull var wheelAcceleration = pageWidget(screen, INVENTORY_WHEEL_ACCELERATION_ID, AbstractSliderButton.class);
			assertMultiplierSliderProjection(wheelSensitivity, INVENTORY_WHEEL_SENSITIVITY_ID,
				OFF_STOP_WHEEL_SENSITIVITY, PROJECTED_WHEEL_SENSITIVITY_STOP);
			assertWheelPercentSliderProjection(wheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID,
				OFF_STOP_WHEEL_ACCELERATION, PROJECTED_WHEEL_ACCELERATION_STOP);

			int projectedSensitivityStop = sensitivityStopIndex(PROJECTED_WHEEL_SENSITIVITY_STOP);
			int saves = fixture.options().saves;
			revealSlider(screen, list, wheelSensitivity);
			clickSliderAt(screen, wheelSensitivity, sensitivityStopPosition(projectedSensitivityStop));
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				OFF_STOP_WHEEL_SENSITIVITY, OFF_STOP_WHEEL_ACCELERATION,
				"staying in the projected wheel sensitivity stop must keep the exact off-stop value");
			assertMultiplierSliderProjection(wheelSensitivity, INVENTORY_WHEEL_SENSITIVITY_ID,
				OFF_STOP_WHEEL_SENSITIVITY, PROJECTED_WHEEL_SENSITIVITY_STOP);
			assertEquals(saves, fixture.options().saves);

			int nextSensitivityStop = projectedSensitivityStop + 1;
			@NotNull var nextSensitivity = VirtualPointerSensitivityScale.valueAt(nextSensitivityStop);
			clickSliderAt(screen, wheelSensitivity, sensitivityStopPosition(nextSensitivityStop));
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				nextSensitivity, OFF_STOP_WHEEL_ACCELERATION,
				"crossing a wheel sensitivity stop edits only wheel sensitivity");
			assertMultiplierSliderProjection(wheelSensitivity, INVENTORY_WHEEL_SENSITIVITY_ID,
				nextSensitivity, nextSensitivity);
			assertEquals(saves + 1, fixture.options().saves);

			int projectedAccelerationStop = wheelScaleStopIndex(PROJECTED_WHEEL_ACCELERATION_STOP);
			saves = fixture.options().saves;
			revealSlider(screen, list, wheelAcceleration);
			clickSliderAt(screen, wheelAcceleration,
				wheelScaleStopPosition(projectedAccelerationStop)
					+ 0.25 / (InventoryWheelAccelerationScale.LAST_INDEX + 1));
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				nextSensitivity, OFF_STOP_WHEEL_ACCELERATION,
				"staying in the projected wheel acceleration stop must keep the exact off-stop value");
			assertWheelPercentCaption(wheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID, OFF_STOP_WHEEL_ACCELERATION);
			assertEquals(saves, fixture.options().saves);

			int nextAccelerationStop = projectedAccelerationStop + 1;
			@NotNull var nextAcceleration = InventoryWheelAccelerationScale.valueAt(nextAccelerationStop);
			clickSliderAt(screen, wheelAcceleration, wheelScaleStopPosition(nextAccelerationStop));
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				nextSensitivity, nextAcceleration,
				"crossing a wheel acceleration stop edits only wheel acceleration");
			assertWheelPercentSliderProjection(wheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID,
				nextAcceleration, nextAcceleration);
			assertEquals(saves + 1, fixture.options().saves);

			revealSlider(screen, list, wheelSensitivity);
			saves = fixture.options().saves;
			@NotNull var minimumSensitivity = VirtualPointerSensitivityScale.valueAt(0);
			clickSliderAt(screen, wheelSensitivity, 0.0);
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				minimumSensitivity, nextAcceleration,
				"the wheel sensitivity left endpoint writes only its minimum multiplier");
			assertMultiplierSliderProjection(wheelSensitivity, INVENTORY_WHEEL_SENSITIVITY_ID,
				minimumSensitivity, minimumSensitivity);
			assertEquals(saves + 1, fixture.options().saves);

			clickSliderAt(screen, wheelSensitivity,
				0.25 / (VirtualPointerSensitivityScale.LAST_INDEX + 1));
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				minimumSensitivity, nextAcceleration,
				"staying in the minimum wheel sensitivity stop must not write another value");
			assertEquals(saves + 1, fixture.options().saves);

			@NotNull var maximumSensitivity =
				VirtualPointerSensitivityScale.valueAt(VirtualPointerSensitivityScale.LAST_INDEX);
			clickSliderAt(screen, wheelSensitivity, 1.0);
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				maximumSensitivity, nextAcceleration,
				"the wheel sensitivity right endpoint writes only its maximum multiplier");
			assertMultiplierSliderProjection(wheelSensitivity, INVENTORY_WHEEL_SENSITIVITY_ID,
				maximumSensitivity, maximumSensitivity);
			assertEquals(saves + 2, fixture.options().saves);

			revealSlider(screen, list, wheelAcceleration);
			saves = fixture.options().saves;
			clickSliderAt(screen, wheelAcceleration, 0.0);
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				maximumSensitivity, BigDecimal.ZERO,
				"selecting the wheel acceleration Off stop writes only zero for wheel acceleration");
			assertWheelPercentCaption(wheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID, BigDecimal.ZERO);
			assertEquals(saves + 1, fixture.options().saves);

			clickSliderAt(screen, wheelAcceleration,
				0.25 / (InventoryWheelAccelerationScale.LAST_INDEX + 1));
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				maximumSensitivity, BigDecimal.ZERO,
				"staying in the Off stop must keep zero without another write");
			assertEquals(saves + 1, fixture.options().saves);

			clickSliderAt(screen, wheelAcceleration, 1.0);
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				maximumSensitivity, new BigDecimal("300"),
				"the wheel acceleration right endpoint writes only its 300 percent boundary");
			assertWheelPercentCaption(wheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID, new BigDecimal("300"));
			assertEquals(saves + 2, fixture.options().saves);

			clickSliderAt(screen, wheelAcceleration, wheelScaleStopPosition(20));
			assertInventoryScaleValues(selector, OFF_STOP_SENSITIVITY, OFF_STOP_EDGE_SCROLL_RATE,
				maximumSensitivity, new BigDecimal("100"),
				"the 100 percent stop remains an interior boundary between both stop regions");
			assertWheelPercentCaption(wheelAcceleration, INVENTORY_WHEEL_ACCELERATION_ID, new BigDecimal("100"));
			assertEquals(saves + 3, fixture.options().saves);
		});
	}

	@Test
	void tinyHandwrittenWheelAccelerationKeepsItsValueWithTheHandleAtOff() throws Exception {
		withScreen(fixture -> {
			@NotNull var selector = Objects.requireNonNull(fixture.config().getSpatialSelector());
			selector.setInventoryInteractionMode(InventoryInteractionMode.FREE);
			@NotNull BigDecimal tiny = new BigDecimal("1E-500");
			selector.setInventoryWheelAcceleration(tiny);
			keyboardOpenCategory(fixture.screen(), Category.INPUT_INTERACTION);
			@NotNull var slider = pageWidget(fixture.screen(), INVENTORY_WHEEL_ACCELERATION_ID, AbstractSliderButton.class);
			assertEquals(0.0, sliderPosition(slider));
			assertEquals(tiny, selector.getInventoryWheelAcceleration());
			assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + INVENTORY_WHEEL_ACCELERATION_ID,
				LanguageUtils.UNIT_PERCENT.get("1E-500")).getString(), slider.getMessage().getString());
		});
	}

	@Test
	void mountedEntryDwellSliderWritesAllThirtyOneStopsOnPointerInput() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setDwellMillis(1250);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var slider = pageWidget(screen, ENTRY_DWELL_ID, AbstractSliderButton.class);
			keyboardFocus(screen, slider);

			// Use the separately tested table for stop values, not for the mounted track's geometry.
			for (int index = 0; index < ENTRY_DWELL_STOP_COUNT; index++) {
				clickSliderAt(screen, slider, dwellStopPosition(index));
				assertEquals(EntryDwellScale.valueAt(index), selector.getDwellMillis(),
					"the mounted track must write the exact duration at stop index " + index);
			}
		});
	}

	@Test
	void offStopEntryDwellSurvivesRebuildAndSameStopInputUntilTheNextStop(@TempDir Path directory) throws Exception {
		var handler = loadedClientHandler(directory.resolve("client.json"), new AtomicBoolean(false), """
			{"pingforit-version":"0.5.0-pfi-beta1","spatialSelector":{"dwellMillis":950}}
			""");
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			var selector = handler.getConfig().getSpatialSelector();
			int upperTieIndex = 16; // 950 ms is halfway between 900 and 1000; the handle belongs at 1000.
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			assertDwellProjection(screen, selector, 950, upperTieIndex, "950ms");

			screen.resize(client, 300, 360);
			assertDwellProjection(screen, selector, 950, upperTieIndex, "950ms");
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var slider = assertDwellProjection(screen, selector, 950, upperTieIndex, "950ms");
			keyboardFocus(screen, slider);

			clickSliderAt(screen, slider, dwellStopPosition(upperTieIndex) - 0.25 / ENTRY_DWELL_STOP_COUNT);
			assertEquals(950, selector.getDwellMillis(), "a click within the occupied stop must not snap the manual value");
			assertDwellCaption(slider, "950ms");

			keyboardFocus(screen, slider);
			client.setLastInputType(InputType.KEYBOARD_ARROW);
			assertTrue(screen.keyPressed(GLFW_KEY_RIGHT, 0, 0));
			screen.keyReleased(GLFW_KEY_RIGHT, 0, 0);
			assertEquals(950, selector.getDwellMillis(), "an arrow movement within the same stop must not snap either");
			// Vanilla moves one track pixel per key press; a full track width bounds the search for the next stop.
			for (int press = 0; press < slider.getWidth() - 8 && selector.getDwellMillis() == 950; press++) {
				assertTrue(screen.keyPressed(GLFW_KEY_RIGHT, 0, 0));
				screen.keyReleased(GLFW_KEY_RIGHT, 0, 0);
			}
			assertEquals(1100, selector.getDwellMillis(), "crossing into the next stop must write exactly 1100 ms");
			assertDwellCaption(slider, "1.1s");
		});
	}

	@ParameterizedTest
	@CsvSource({"999, 16, 999ms", "1000, 16, 1s", "1250, 18, 1.25s", "1001, 16, 1.001s"})
	void mountedEntryDwellCaptionShowsExactMillisecondsOrSeconds(int millis, int stopIndex, String duration) throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setDwellMillis(millis);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			assertDwellProjection(screen, selector, millis, stopIndex, duration);
		});
	}

	@Test
	void mountedBackDwellUsesFollowThenEveryEntryDwellStopEvenWithGestureAwarenessOff() throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setGestureAwarenessEnabled(false);
			selector.setDwellMillis(650);
			selector.setHoverMillis(SpatialSelectorSettings.FOLLOW_ENTRY_DWELL_MILLIS);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			String followCaption = Component.translatable("value.pingforit.follow_entry_dwell").getString();
			var slider = assertBackDwellProjection(screen, selector, -1, 0, followCaption);
			assertEquals(0, fixture.options().saves, "mounting the follow choice is not an edit");
			keyboardFocus(screen, slider);
			clickSliderAt(screen, slider, 1.0);
			int savesBeforeSweep = fixture.options().saves;

			for (int index = 0; index < BACK_DWELL_STOP_COUNT; index++) {
				int expectedMillis = index == 0 ? -1 : EntryDwellScale.valueAt(index - 1);
				clickSliderAt(screen, slider, dwellStopPosition(index, BACK_DWELL_STOP_COUNT));
				assertEquals(expectedMillis, selector.getHoverMillis(), "Back-Hover Dwell stop " + index);
				if (index == 0) {
					assertDwellCaption(slider, BACK_DWELL_ID, followCaption);
				}
				// Probe both sides of each bin as well as its center, so an extra stop cannot hide between center samples.
				clickSliderAt(screen, slider, (index + 0.25) / BACK_DWELL_STOP_COUNT);
				clickSliderAt(screen, slider, (index + 0.75) / BACK_DWELL_STOP_COUNT);
				assertEquals(expectedMillis, selector.getHoverMillis(), "input inside Back-Hover Dwell stop " + index);
				assertEquals(savesBeforeSweep + index + 1, fixture.options().saves, "only crossing to each new stop edits the value");
			}
			assertEquals(650, selector.getDwellMillis(), "editing Back-Hover Dwell does not edit Entry Dwell");
		});
	}

	// The Back scale reuses Entry Dwell's positive stops: these midpoints project upward to 700 and 1000 ms.
	@ParameterizedTest
	@CsvSource({"650, 14, 800, 800ms", "950, 17, 1100, 1.1s"})
	void offStopBackDwellSurvivesSameStopInputRebuildAndSaveReloadUntilCrossingAStop(
		int manualMillis, int projectedIndex, int nextMillis, String nextCaption, @TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		String source = """
			{"pingforit-version":"0.5.0-pfi-beta1","spatialSelector":{"dwellMillis":1400,"hoverMillis":%d}}
			""".formatted(manualMillis);
		var handler = loadedClientHandler(path, new AtomicBoolean(false), source);
		String caption = manualMillis + "ms";

		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			var selector = handler.getConfig().getSpatialSelector();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			assertBackDwellProjection(screen, selector, manualMillis, projectedIndex, caption);
			screen.resize(client, 300, 360);
			assertBackDwellProjection(screen, selector, manualMillis, projectedIndex, caption);
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var slider = assertBackDwellProjection(screen, selector, manualMillis, projectedIndex, caption);
			keyboardFocus(screen, slider);

			double sameStopPosition = dwellStopPosition(projectedIndex, BACK_DWELL_STOP_COUNT) - 0.25 / BACK_DWELL_STOP_COUNT;
			clickSliderAt(screen, slider, sameStopPosition);
			assertEquals(manualMillis, selector.getHoverMillis(), "a click within the occupied stop must not quantize the file value");
			keyboardFocus(screen, slider);
			client.setLastInputType(InputType.KEYBOARD_ARROW);
			pressKey(screen, GLFW_KEY_RIGHT);
			assertEquals(manualMillis, selector.getHoverMillis(), "an arrow movement within the occupied stop must not quantize it");
			assertDwellCaption(slider, BACK_DWELL_ID, caption);
			assertEquals(0, fixture.options().saves, "projection, rebuild and same-stop input must not edit");

			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertNull(client.screen);
			assertEquals(1, screen.saveAttempts);
			assertEquals(source, Files.readString(path), "closing without crossing a stop must leave the source file untouched");
		});

		handler.load();
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			var selector = handler.getConfig().getSpatialSelector();
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			var slider = assertBackDwellProjection(screen, selector, manualMillis, projectedIndex, caption);
			keyboardFocus(screen, slider);
			client.setLastInputType(InputType.KEYBOARD_ARROW);
			// Vanilla moves one track pixel per key press. A track width bounds reaching the adjacent bin.
			for (int press = 0; press < slider.getWidth() - 8 && selector.getHoverMillis() == manualMillis; press++) {
				pressKey(screen, GLFW_KEY_RIGHT);
			}
			assertEquals(nextMillis, selector.getHoverMillis(), "crossing the next stop writes its exact duration");
			assertDwellCaption(slider, BACK_DWELL_ID, nextCaption);
			assertEquals(1, fixture.options().saves, "only the crossed stop saves");
			click(screen, primaryButton(screen, CommonComponents.GUI_BACK));
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertNull(client.screen);
		});
		handler.load();
		assertEquals(nextMillis, handler.getConfig().getSpatialSelector().getHoverMillis(), "the crossed stop survives reload");
	}

	@ParameterizedTest
	@CsvSource({"999, 999ms", "1000, 1s", "1001, 1.001s", "1250, 1.25s"})
	void mountedBackDwellCaptionUsesTheRawDurationAcrossTheSecondsBoundary(int millis, String caption) throws Exception {
		withScreen(fixture -> {
			var screen = fixture.screen();
			var selector = fixture.config().getSpatialSelector();
			selector.setHoverMillis(millis);
			keyboardOpenCategory(screen, Category.INPUT_INTERACTION);
			assertDwellCaption(pageWidget(screen, BACK_DWELL_ID, AbstractSliderButton.class), BACK_DWELL_ID, caption);
			assertEquals(millis, selector.getHoverMillis());
		});
	}

	@Test
	void ordinaryRootSaveFailureCanContinueAndRetryWithoutLosingDraftOrListener(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		String source = """
			{"pingforit-version":"0.5.0-pfi-beta1","configurationNoticeSize":50}
			""";
		var failWrites = new AtomicBoolean(true);
		var handler = loadedClientHandler(path, failWrites, source);
		var parent = new ConfirmScreen(ignored -> {}, Component.literal("Parent"), Component.empty());
		handler.getConfig().setConfigurationNoticeSize(100);
		withScreen(handler, parent, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			ServerSettingsModel model = editableServerOverview(screen, InventoryConfigValues.defaults());
			model.setRateLimitText("9");
			screen.liveConnection = true;
			var list = optionsList(screen);
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			var first = assertInstanceOf(ConfirmScreen.class, client.screen);
			assertEquals(1, screen.saveAttempts);
			assertEquals(source, Files.readString(path));
			assertTrue(screen.serverUpdates.isEmpty(), "local failure must stop before the server commit");
			client.setLastInputType(InputType.KEYBOARD_ARROW);
			pressEscape(first);
			assertSame(screen, client.screen, "a fresh Escape can cancel a confirmation opened by mouse Done");
			pressEscape(screen);
			assertEquals(1, screen.saveAttempts, "repeats of that Escape cannot try to close the restored screen");
			releaseEscape(screen);
			assertSame(list, optionsList(screen));
			assertEquals("9", model.rateLimitText());
			assertTrue(model.dirty());
			assertTrue(listensToPresentationState(screen));

			client.setLastInputType(InputType.KEYBOARD_ARROW);
			pressEscape(screen);
			var second = assertInstanceOf(ConfirmScreen.class, client.screen);
			assertSame(screenButton(second, "settings.pingforit.save_failed.continue"), second.getFocused());
			click(second, screenButton(second, "settings.pingforit.save_failed.continue"));
			assertSame(screen, client.screen, "mouse Continue Editing can return while the opening Escape is still held");
			pressEscape(screen);
			assertSame(screen, client.screen, "mouse Continue Editing must not drop the held-key fence");
			releaseEscape(screen);
			assertEquals(2, screen.saveAttempts);
			assertTrue(model.dirty());
			assertTrue(listensToPresentationState(screen));

			failWrites.set(false);
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			assertSame(parent, client.screen);
			assertEquals(3, screen.saveAttempts);
			assertEquals(9, screen.serverUpdates.getFirst().update().rateLimit());
			assertEquals(1, screen.serverUpdates.size(), "successful close sends exactly once and immediately returns");
			assertFalse(listensToPresentationState(screen));
			handler.load();
			assertEquals(100, handler.getConfig().getConfigurationNoticeSize());
		});
	}

	@Test
	void heldEscapeCannotContinueOrRetryAfterGuardedReloadUntilReleased(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var failWrites = new AtomicBoolean(true);
		var handler = loadedClientHandler(path, failWrites, """
			{"pingforit-version":"0.4.0-pfi-beta1","configurationNoticeSize":50}
			""");
		ClientConfig original = handler.getConfig();
		String replacement = """
			{"pingforit-version":"0.5.0-pfi-beta1","configurationNoticeSize":70}
			""";
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = Minecraft.getInstance();
			var model = editableServerOverview(screen, InventoryConfigValues.defaults());
			model.setRateLimitText("9");
			screen.liveConnection = true;
			Files.writeString(path, replacement);
			failWrites.set(false);

			pressEscape(screen);
			var dialog = assertInstanceOf(ConfirmScreen.class, client.screen);
			assertNotSame(original, handler.getConfig(), "the guard must reload, not fail the actual writer");
			assertEquals(70, handler.getConfig().getConfigurationNoticeSize());
			for (int i = 0; i < 3; i++) {
				pressEscape(dialog);
				assertSame(dialog, client.screen, "repeat from the opening press cannot cancel the dialog");
			}
			assertEquals(1, screen.saveAttempts);
			assertTrue(screen.serverUpdates.isEmpty());

			releaseEscape(dialog);
			pressEscape(dialog);
			assertSame(screen, client.screen, "a separate press can return to editing");
			for (int i = 0; i < 3; i++) {
				pressEscape(screen);
				assertSame(screen, client.screen, "repeat from the cancelling press cannot retry the close");
			}
			assertEquals(1, screen.saveAttempts);
			assertTrue(model.dirty());
			assertTrue(screen.serverUpdates.isEmpty());
			assertEquals(replacement, Files.readString(path));

			releaseEscape(screen);
			pressEscape(screen);
			assertNull(client.screen, "only a new press can close once the local config is usable");
			assertEquals(2, screen.saveAttempts);
			assertEquals(1, screen.serverUpdates.size());
			assertEquals(9, screen.serverUpdates.getFirst().rateLimit());
		});
	}

	@Test
	void confirmationDecisionIsSpentBeforeReentryAndCannotBeAppliedToAnotherDialog(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(true), """
			{"pingforit-version":"0.5.0-pfi-beta1","configurationNoticeSize":50}
			""");
		handler.getConfig().setConfigurationNoticeSize(100);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = (HeadlessMinecraft) Minecraft.getInstance();
			var model = editableServerOverview(screen, InventoryConfigValues.defaults());
			model.setRateLimitText("9");
			screen.liveConnection = true;
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			var first = assertInstanceOf(ConfirmScreen.class, client.screen);
			var firstContinue = screenButton(first, "settings.pingforit.save_failed.continue");
			var firstExit = screenButton(first, "settings.pingforit.save_failed.exit");
			client.beforeScreenChange = () -> {
				assertSame(first, client.screen);
				firstExit.onPress();
				assertSame(first, client.screen, "the decision is already spent before a screen-change hook can reenter");
			};
			click(first, firstContinue);
			assertSame(screen, client.screen);
			assertEquals("9", model.rateLimitText());

			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			var second = assertInstanceOf(ConfirmScreen.class, client.screen);
			assertNotSame(first, second);
			firstExit.onPress();
			firstContinue.onPress();
			assertSame(second, client.screen, "late buttons from the first dialog have no decision on the second");
			assertEquals("9", model.rateLimitText());
			assertTrue(model.dirty());
			assertEquals(2, screen.saveAttempts);
			assertTrue(screen.serverUpdates.isEmpty());

			click(second, screenButton(second, "settings.pingforit.save_failed.exit"));
			assertNull(client.screen, "the second dialog still owns its own valid decision");
			assertFalse(model.dirty());
			assertEquals(2, screen.saveAttempts);
			assertTrue(screen.serverUpdates.isEmpty());
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void saveFailureConfirmationCanRetryVetoedNavigationWithoutAnotherSaveOrUpdate(boolean exit, @TempDir Path directory)
		throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(true), """
			{"pingforit-version":"0.5.0-pfi-beta1","configurationNoticeSize":50}
			""");
		handler.getConfig().setConfigurationNoticeSize(100);
		var parent = new ConfirmScreen(ignored -> {}, Component.literal("Parent"), Component.empty());
		withScreen(handler, parent, fixture -> {
			var screen = fixture.screen();
			var client = (HeadlessMinecraft) Minecraft.getInstance();
			var model = editableServerOverview(screen, InventoryConfigValues.defaults());
			model.setRateLimitText("9");
			screen.liveConnection = true;
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));
			var dialog = assertInstanceOf(ConfirmScreen.class, client.screen);
			var exitButton = screenButton(dialog, "settings.pingforit.save_failed.exit");
			var continueButton = screenButton(dialog, "settings.pingforit.save_failed.continue");

			client.vetoNextScreenChange = true;
			client.beforeScreenChange = () -> {
				(exit ? continueButton : exitButton).onPress();
				assertSame(dialog, client.screen, "a different choice cannot reenter the attempt that is being vetoed");
			};
			if (exit) click(dialog, exitButton);
			else pressEscape(dialog);
			assertSame(dialog, client.screen, "the veto keeps the same active dialog without calling removed");
			assertTrue(model.dirty());
			assertTrue(listensToPresentationState(screen));
			assertEquals(1, screen.saveAttempts);
			assertTrue(screen.serverUpdates.isEmpty());

			if (exit) {
				click(dialog, exitButton);
				assertSame(parent, client.screen);
				assertFalse(model.dirty(), "abandon the draft only after the successful exit");
			} else {
				pressEscape(dialog);
				assertSame(dialog, client.screen, "an Escape repeat is not a fresh decision after a veto");
				releaseEscape(dialog);
				pressEscape(dialog);
				assertSame(screen, client.screen);
				pressEscape(screen);
				assertSame(screen, client.screen, "the successful retry still transfers the Escape fence");
				releaseEscape(screen);
				assertEquals("9", model.rateLimitText());
				assertTrue(model.dirty());
			}
			assertEquals(1, screen.saveAttempts);
			assertTrue(screen.serverUpdates.isEmpty());
		});
	}

	@Test
	void resetConfirmationRetriesOnlyNavigationWhenResetAlreadyApplied(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), """
			{"pingforit-version":"0.5.0-pfi-beta1","configurationNoticeSize":50,"itemIconBackplateVisible":false}
			""");
		ClientConfig original = handler.getConfig();
		assertFalse(original.isItemIconBackplateVisible());
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var client = (HeadlessMinecraft) Minecraft.getInstance();
			click(screen, screenButton(screen, "settings.pingforit.reset_all"));
			var dialog = assertInstanceOf(ConfirmScreen.class, client.screen);
			var yes = screenButton(dialog, "gui.yes");
			client.vetoNextScreenChange = true;
			click(dialog, yes);
			assertSame(dialog, client.screen);
			assertEquals(1, screen.resetAttempts);
			ClientConfig resetConfig = handler.getConfig();
			assertNotSame(original, resetConfig);
			assertEquals(new ClientConfig().getConfigurationNoticeSize(), resetConfig.getConfigurationNoticeSize());
			assertTrue(resetConfig.isItemIconBackplateVisible(),
				"reset restores the enabled item-icon backplate default");
			String resetFile = Files.readString(path);
			resetConfig.setConfigurationNoticeSize(70);

			click(dialog, yes);
			assertNotSame(screen, assertInstanceOf(SettingsScreen.class, client.screen), "retry must still recreate the session");
			assertEquals(1, screen.resetAttempts, "retry must not apply or save the reset again");
			assertSame(resetConfig, handler.getConfig());
			assertEquals(70, resetConfig.getConfigurationNoticeSize());
			assertEquals(resetFile, Files.readString(path));
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"pingforit-version\":\"10.0.0-pfi-beta1\"}", "broken client config"})
	void protectedRootEscapeCanExitToNullWithoutAnotherSaveOrServerUpdate(String protectedSource, @TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), protectedSource);
		handler.getConfig().setConfigurationNoticeSize(100);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var model = editableServerOverview(screen, InventoryConfigValues.defaults());
			model.setRateLimitText("9");
			screen.liveConnection = true;
			pressEscape(screen);
			var dialog = assertInstanceOf(ConfirmScreen.class, Minecraft.getInstance().screen);
			releaseEscape(dialog);
			assertEquals(1, screen.saveAttempts);
			assertTrue(model.dirty());
			assertTrue(listensToPresentationState(screen));

			click(dialog, screenButton(dialog, "settings.pingforit.save_failed.exit"));
			assertNull(Minecraft.getInstance().screen);
			assertEquals(1, screen.saveAttempts, "abandoning the failed close may not attempt another save");
			assertEquals(0, fixture.options().saves);
			assertTrue(screen.serverUpdates.isEmpty());
			assertFalse(model.dirty());
			assertFalse(listensToPresentationState(screen));
			var session = assertInstanceOf(Reference.class, getField(SettingsScreen.class, null, "currentSettingsScreen"));
			assertNotSame(screen, session.get());
			assertEquals(protectedSource, Files.readString(path));
			assertEquals(100, handler.getConfig().getConfigurationNoticeSize(), "leaving does not undo changes already in memory");
		});
	}

	@Test
	void successfulLocalSaveStillRoutesAnInvalidServerDraftToItsFirstField(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("client.json");
		var handler = loadedClientHandler(path, new AtomicBoolean(false), """
			{"pingforit-version":"0.5.0-pfi-beta1","configurationNoticeSize":50}
			""");
		handler.getConfig().setConfigurationNoticeSize(100);
		withScreen(handler, null, fixture -> {
			var screen = fixture.screen();
			var model = editableServerOverview(screen, InventoryConfigValues.defaults());
			model.setRateLimitText("");
			model.setSyncDurationText("");
			screen.liveConnection = true;
			click(screen, primaryButton(screen, CommonComponents.GUI_DONE));

			assertSame(screen, Minecraft.getInstance().screen, "invalid server input must not show the local failure dialog");
			assertEquals(1, screen.saveAttempts);
			assertTrue(screen.serverUpdates.isEmpty());
			assertTrue(model.dirty());
			assertFocused(screen, pageWidget(screen, "rate_limit", EditBox.class));
			assertNotNull(primaryButton(screen, CommonComponents.GUI_BACK));
			handler.load();
			assertEquals(100, handler.getConfig().getConfigurationNoticeSize(), "local persistence precedes server validation");
		});
	}

	private static void cancelResetAfterReleaseOnConfirmation(SettingsScreen screen) {
		var list = optionsList(screen);
		@Unmodifiable List<AbstractWidget> original = widgets(screen);
		var reset = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
			.filter(widget -> hasKey(widget, "settings.pingforit.reset_all")).findFirst().orElseThrow();
		double x = reset.getX() + reset.getWidth() / 2.0;
		double y = reset.getY() + reset.getHeight() / 2.0;
		assertTrue(screen.mouseClicked(x, y, 0));
		var confirmation = assertInstanceOf(ConfirmScreen.class, Minecraft.getInstance().screen);
		confirmation.mouseReleased(x, y, 0);
		Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_ARROW);
		pressEscape(confirmation);
		assertSame(screen, Minecraft.getInstance().screen, "Escape cancels through the real Reset callback");
		releaseEscape(screen);
		assertSame(list, optionsList(screen), "native Screen.init must reposition the initialized screen, not recreate it");
		assertEquals(original, widgets(screen));
		assertSame(reset, screen.getFocused(), "gesture cancellation must not discard the retained native focus");
	}

	private static void assertGestureCancelled(SettingsScreen screen) {
		assertFalse(screen.isDragging());
		assertFalse(optionsList(screen).isDragging());
		assertTrue(entries(screen).stream().noneMatch(ContainerEventHandler::isDragging));
	}

	private static ServerSettingsModel openEditablePerformance(SettingsScreen screen) throws ReflectiveOperationException {
		var inventory = InventoryConfigValues.defaults()
			.with(Field.DISPLAY_BYTE_MULTIPLIER, new Value(false, new BigDecimal("7.5")))
			.with(Field.FRAME_BYTE_MULTIPLIER, new Value(false, BigDecimal.ONE));
		var model = editableServerOverview(screen, inventory);
		keyboardOpenCategory(screen, Category.PERFORMANCE);
		return model;
	}

	private static void pressEscape(Screen screen) {
		assertTrue(screen.keyPressed(GLFW_KEY_ESCAPE, 0, 0));
	}

	private static void releaseEscape(Screen screen) {
		screen.keyReleased(GLFW_KEY_ESCAPE, 0, 0);
	}

	private static void pressEnter(Screen screen) {
		Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_ARROW);
		pressKey(screen, GLFW_KEY_ENTER);
	}

	private static void clickSliderEndpoint(Screen screen, AbstractSliderButton slider, boolean maximum) {
		Minecraft.getInstance().setLastInputType(InputType.MOUSE);
		int x = maximum ? slider.getRight() - 4 : slider.getX() + 4;
		int y = slider.getY() + slider.getHeight() / 2;
		assertTrue(screen.mouseClicked(x, y, 0));
		screen.mouseReleased(x, y, 0);
	}

	private static void assertIndicatorSliders(SettingsScreen screen, @Unmodifiable List<String> expected) {
		assertEquals(1, widgets(screen).stream()
			.filter(widget -> widget instanceof SettingsDropdownButton<?> button
				&& button.choice().current().get() instanceof DirectionIndicatorPosition)
			.count(), "exactly one indicator position button belongs to the mounted tree");
		assertEquals(expected, widgets(screen).stream()
			.filter(AbstractSliderButton.class::isInstance)
			.map(widget -> widget.getMessage().getContents())
			.filter(TranslatableContents.class::isInstance)
			.map(TranslatableContents.class::cast)
			.map(TranslatableContents::getKey)
			.filter(key -> key.startsWith(SETTINGS_KEY_PREFIX))
			.map(key -> key.substring(SETTINGS_KEY_PREFIX.length()))
			.filter(key -> key.equals(RADIUS_ID) || INSET_IDS.contains(key)).toList());
	}

	private static AbstractSliderButton assertPixelCaption(SettingsScreen screen, String id, int value) {
		var slider = pageWidget(screen, id, AbstractSliderButton.class);
		assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + id, Component.translatable("unit.pingforit.pixels", value)),
			slider.getMessage());
		assertNotNull(slider.getTooltip());
		return slider;
	}

	private static AbstractSliderButton assertMarkerScaleProjection(SettingsScreen screen, String id,
		BigDecimal value, int stopIndex) throws ReflectiveOperationException {
		var slider = pageWidget(screen, id, AbstractSliderButton.class);
		assertMarkerScaleCaption(slider, id, value);
		assertEquals(markerStopPosition(stopIndex), sliderPosition(slider), 1e-12,
			id + " handle must project to the nearest stop for " + value.toPlainString());
		return slider;
	}

	private static void assertMarkerScaleCaption(AbstractSliderButton slider, String id, BigDecimal value) {
		assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + id,
				Component.translatable("unit.pingforit.multiplier", OptionUtils.formatDecimal(value))),
			slider.getMessage());
		assertNotNull(slider.getTooltip());
	}

	private static void assertMountedMarkerScales(ClientConfig config, @Unmodifiable List<BigDecimal> expected,
		String phase) {
		@Unmodifiable List<BigDecimal> actual = List.of(
			config.getPingTargetTextScale(), config.getPingIconScale(), config.getPingDistanceTextScale(),
			config.getPingExtraTextScale(), config.getPingAuthorLabelScale());
		assertEquals(expected.size(), actual.size());
		for (int index = 0; index < expected.size(); index++) {
			assertEquals(0, expected.get(index).compareTo(actual.get(index)),
				MARKER_SCALE_IDS.get(index) + " must retain its exact value during " + phase);
		}
	}

	/** Locates a confirmed stop by its value so a table insertion or reordering does not move the oracle. */
	private static int markerScaleStopIndex(BigDecimal stop) {
		for (int index = 0; index <= MarkerScale.LAST_INDEX; index++) {
			if (MarkerScale.valueAt(index).compareTo(stop) == 0) return index;
		}
		throw new AssertionError("the confirmed marker scale does not contain the " + stop.toPlainString() + " stop");
	}

	private static double markerStopPosition(int index) {
		return index / (double) MarkerScale.LAST_INDEX;
	}

	private static void pressRadiusArrow(SettingsScreen screen, int key) {
		Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_ARROW);
		assertTrue(screen.keyPressed(key, 0, 0));
		screen.keyReleased(key, 0, 0);
	}

	private static double radiusTrackX(AbstractSliderButton slider, double index) {
		// Vanilla treats the center of its eight-pixel handle as the mouse position.
		return slider.getX() + 4 + (slider.getWidth() - 8) * index / 40.0;
	}

	private static AbstractSliderButton assertRadiusSlider(SettingsScreen screen, ClientConfig config, int pixels,
		int handleIndex) throws ReflectiveOperationException {
		var slider = assertPixelCaption(screen, RADIUS_ID, pixels);
		assertEquals(pixels, config.getDirectionIndicatorRadius());
		// Vanilla renders the handle directly from this normalized position.
		assertEquals(handleIndex / 40.0,
			assertInstanceOf(Double.class, getField(AbstractSliderButton.class, slider, "value")), 1e-12);
		return slider;
	}

	private static void selectServerTab(SettingsScreen screen) {
		screen.children().stream().filter(TabNavigationBar.class::isInstance).map(TabNavigationBar.class::cast)
			.findFirst().orElseThrow().selectTab(1, false);
	}

	private static ServerSettingsModel editableServerOverview(SettingsScreen screen, InventoryConfigValues inventory)
		throws ReflectiveOperationException {
		selectServerTab(screen);
		var model = assertInstanceOf(ServerSettingsModel.class, getField(SettingsScreen.class, screen, "serverSettings"));
		// Inject the accepted permission/snapshot seam, not a connection or server transport.
		model.setClientPermission(true);
		screen.onServerConfigSnapshot(model.beginSessionIfNeeded(),
			new ServerConfigSnapshot(true, ChannelMode.AUTO, true, 1000, 5, 30, inventory));
		assertTrue(model.canEdit());
		return model;
	}

	private static ConfigHandler<ClientConfig> loadedClientHandler(Path path, AtomicBoolean failWrites, String source)
		throws Exception {
		Files.writeString(path, source);
		var handler = LoggingProfileScreenTest.newClientHandler(path, failWrites);
		handler.load();
		return handler;
	}

	private static void pressStrokeArrow(SettingsScreen screen, HeadlessOptions options, SpatialSelectorSettings selector, int key) {
		int before = selector.getStroke();
		int saves = options.saves;
		assertTrue(screen.keyPressed(key, 0, 0));
		assertEquals(before == selector.getStroke() ? saves : saves + 1, options.saves,
			"only a crossed stroke stop may edit, and its deadzone projection must not edit again");
	}

	private static void assertDeadzoneProjection(AbstractSliderButton slider, int value, int cap) throws ReflectiveOperationException {
		assertEquals(LanguageUtils.settings(DEADZONE_ID).get(LanguageUtils.UNIT_PIXELS.get(value)).getString(),
			slider.getMessage().getString());
		// The supported integer values occupy vanilla IntRange bins on the track.
		int min = SpatialSelectorSettings.MIN_DEADZONE;
		double position = value == min ? 0.0 : value == cap ? 1.0 : (value - min + 0.5) / (cap - min + 1);
		assertEquals(position, sliderPosition(slider), 1e-12, "the handle must project over the current deadzone range");
	}

	private static void assertMountedOpacitySlider(Fixture fixture, String id, IntSupplier getValue, int minimum)
		throws ReflectiveOperationException {
		var screen = fixture.screen();
		var slider = pageWidget(screen, id, AbstractSliderButton.class);
		keyboardFocus(screen, slider);
		int saves = fixture.options().saves;
		// Among the five-percent stops from the slider minimum to 150, 147 projects to the 145 stop.
		int minimumIndex = minimum / 5;
		int maximumIndex = 150 / 5;
		double projectedStop = (145 / 5 - minimumIndex + 0.5) / (maximumIndex - minimumIndex + 1);
		assertEquals(projectedStop, sliderPosition(slider), 1e-12);
		assertEquals(LanguageUtils.settings(id).get(LanguageUtils.UNIT_PERCENT.get(147)).getString(),
			slider.getMessage().getString());
		clickSliderAt(screen, slider, projectedStop + 0.25 / (maximumIndex - minimumIndex + 1));
		assertEquals(147, getValue.getAsInt(), id + " must keep the off-stop value when staying in the same bin");
		assertEquals(saves, fixture.options().saves);
		clickSliderAt(screen, slider, 1.0);
		assertEquals(150, getValue.getAsInt(), id + " must reach the expanded maximum");
		clickSliderAt(screen, slider, projectedStop);
		assertEquals(145, getValue.getAsInt(), id + " must step down from 150 by five percent");
		clickSliderAt(screen, slider, 0.0);
		assertEquals(minimum, getValue.getAsInt(), id + " must reach its configured minimum");
		assertEquals(saves + 3, fixture.options().saves);
	}

	private static void assertMountedFontSizeSlider(Fixture fixture, String id, IntSupplier getValue)
		throws ReflectiveOperationException {
		var screen = fixture.screen();
		var slider = pageWidget(screen, id, AbstractSliderButton.class);
		assertEquals(400, getValue.getAsInt(), id + " must clamp the direct 1000% value");
		assertEquals(LanguageUtils.settings(id).get(LanguageUtils.UNIT_PERCENT.get(400)).getString(),
			slider.getMessage().getString(), id + " must display the 400% ceiling");
		keyboardFocus(screen, slider);
		clickSliderAt(screen, slider, 0.0);
		assertEquals(10, getValue.getAsInt(), id + " must keep its 10% minimum");
		clickSliderAt(screen, slider, 1.0);
		assertEquals(400, getValue.getAsInt(), id + " must reach the 400% ceiling");
	}

	private static double sliderPosition(AbstractSliderButton slider) throws ReflectiveOperationException {
		// Vanilla renders the handle from this normalized field; observe it without rendering.
		return assertInstanceOf(Double.class, getField(AbstractSliderButton.class, slider, "value"));
	}

	private static double sliderX(AbstractSliderButton slider, double position) {
		return slider.getX() + 4 + position * (slider.getWidth() - 8);
	}

	private static double sliderY(AbstractSliderButton slider) {
		return slider.getY() + slider.getHeight() / 2.0;
	}

	private static void clickSliderAt(SettingsScreen screen, AbstractSliderButton slider, double position) {
		Minecraft.getInstance().setLastInputType(InputType.MOUSE);
		double x = sliderX(slider, position);
		double y = sliderY(slider);
		assertTrue(screen.mouseClicked(x, y, 0));
		screen.mouseReleased(x, y, 0);
	}

	private static double dwellStopPosition(int index) {
		return dwellStopPosition(index, ENTRY_DWELL_STOP_COUNT);
	}

	private static double dwellStopPosition(int index, int stopCount) {
		// Vanilla IntRange puts the endpoints at the track edges and centers each interior bin.
		return index == 0 ? 0.0 : index == stopCount - 1 ? 1.0 : (index + 0.5) / stopCount;
	}

	private static AbstractSliderButton assertDwellProjection(SettingsScreen screen, SpatialSelectorSettings selector,
		int millis, int stopIndex, String duration) throws ReflectiveOperationException {
		var slider = pageWidget(screen, ENTRY_DWELL_ID, AbstractSliderButton.class);
		assertEquals(millis, selector.getDwellMillis(), "projecting the handle must not change the stored duration");
		assertEquals(dwellStopPosition(stopIndex), sliderPosition(slider), 1e-12, "nearest stop for " + millis + " ms");
		assertDwellCaption(slider, duration);
		return slider;
	}

	private static void assertDwellCaption(AbstractSliderButton slider, String duration) {
		assertDwellCaption(slider, ENTRY_DWELL_ID, duration);
	}

	private static void assertDwellCaption(AbstractSliderButton slider, String settingId, String duration) {
		assertEquals(LanguageUtils.settings(settingId).get(duration).getString(), slider.getMessage().getString());
	}

	private static AbstractSliderButton assertBackDwellProjection(SettingsScreen screen, SpatialSelectorSettings selector,
		int millis, int stopIndex, String caption) throws ReflectiveOperationException {
		var slider = pageWidget(screen, BACK_DWELL_ID, AbstractSliderButton.class);
		assertEquals(millis, selector.getHoverMillis(), "projecting the handle must not change the stored raw duration");
		assertEquals(dwellStopPosition(stopIndex, BACK_DWELL_STOP_COUNT), sliderPosition(slider), 1e-12,
			"nearest Back-Hover Dwell stop for " + millis + " ms");
		assertDwellCaption(slider, BACK_DWELL_ID, caption);
		return slider;
	}

	private static void assertGestureRows(SettingsScreen screen, @Unmodifiable List<AbstractWidget> expected) {
		@Unmodifiable List<ContainerEventHandler> rows = entries(screen);
		var entryDwell = pageWidget(screen, ENTRY_DWELL_ID, AbstractSliderButton.class);
		var backDwell = pageWidget(screen, BACK_DWELL_ID, AbstractSliderButton.class);
		int from = rows.indexOf(entryFor(screen, entryDwell)) + 1;
		int to = rows.indexOf(entryFor(screen, backDwell)) + 1;
		assertTrue(to > from, "Back-Hover Dwell must follow Entry Dwell");
		assertEquals(expected.stream().map(widget -> List.of(widget)).toList(),
			rows.subList(from, to).stream().map(ContainerEventHandler::children).toList(),
			"only the currently applicable gesture controls mount between Entry Dwell and Back-Hover Dwell, in separate rows");
	}

	static void pressKey(Screen screen, int key) {
		assertTrue(screen.keyPressed(key, 0, 0));
		screen.keyReleased(key, 0, 0);
	}

	private static void assertOffStopSensitivityProjection(SettingsScreen screen, ConfigHandler<ClientConfig> handler, String phase)
		throws ReflectiveOperationException {
		var slider = pageWidget(screen, SENSITIVITY_ID, AbstractSliderButton.class);
		assertEquals(Component.translatable("settings.pingforit." + SENSITIVITY_ID, "0.63×").getString(),
			slider.getMessage().getString(), phase);
		// Vanilla renders its handle from this normalized field; observe it without rendering.
		assertEquals(sensitivityStopPosition(sensitivityStopIndex(PROJECTED_SENSITIVITY_STOP)),
			assertInstanceOf(Double.class, getField(AbstractSliderButton.class, slider, "value")), 1e-12, phase);
		assertSensitivity(handler, OFF_STOP_SENSITIVITY, phase);
	}

	/** Locates a confirmed stop by its value so a table insertion or reordering does not move the oracle. */
	private static int sensitivityStopIndex(BigDecimal stop) {
		for (int index = 0; index <= VirtualPointerSensitivityScale.LAST_INDEX; index++) {
			if (VirtualPointerSensitivityScale.valueAt(index).compareTo(stop) == 0) return index;
		}
		throw new AssertionError("the confirmed scale does not contain the " + stop.toPlainString() + " stop");
	}

	private static void assertMultiplierSliderProjection(@NotNull AbstractSliderButton slider, @NotNull String settingId,
		@NotNull BigDecimal storedValue, @NotNull BigDecimal projectedStop) throws ReflectiveOperationException {
		assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + settingId,
				storedValue.stripTrailingZeros().toPlainString() + "×").getString(),
			slider.getMessage().getString());
		assertEquals(sensitivityStopPosition(sensitivityStopIndex(projectedStop)), sliderPosition(slider), 1e-12,
			settingId + " handle must project to the nearest stop for " + storedValue.toPlainString());
		assertNotNull(slider.getTooltip());
	}

	private static void assertWheelPercentSliderProjection(@NotNull AbstractSliderButton slider, @NotNull String settingId,
		@NotNull BigDecimal storedValue, @NotNull BigDecimal projectedStop) throws ReflectiveOperationException {
		assertWheelPercentCaption(slider, settingId, storedValue);
		assertEquals(wheelScaleStopPosition(wheelScaleStopIndex(projectedStop)), sliderPosition(slider), 1e-12,
			settingId + " handle must project to the nearest stop for " + storedValue.toPlainString());
		assertNotNull(slider.getTooltip());
	}

	private static void assertWheelPercentCaption(@NotNull AbstractSliderButton slider, @NotNull String settingId,
		@NotNull BigDecimal storedValue) {
		final @NotNull Component renderedValue = storedValue.signum() == 0
			? LanguageUtils.VALUE_OFF
			: Component.translatable(LanguageUtils.UNIT_PERCENT.getKey(),
				Component.literal(OptionUtils.formatDecimal(storedValue)));
		assertEquals(Component.translatable(SETTINGS_KEY_PREFIX + settingId, renderedValue).getString(),
			slider.getMessage().getString(),
			settingId + " must display the exact percentage or localized Off value");
	}

	private static int wheelScaleStopIndex(@NotNull BigDecimal stop) {
		for (int index = 0; index <= InventoryWheelAccelerationScale.LAST_INDEX; index++) {
			if (InventoryWheelAccelerationScale.valueAt(index).compareTo(stop) == 0) return index;
		}
		throw new AssertionError("the confirmed wheel scale does not contain the " + stop.toPlainString() + " stop");
	}

	private static double wheelScaleStopPosition(int index) {
		if (index == 0) return 0.0;
		if (index == InventoryWheelAccelerationScale.LAST_INDEX) return 1.0;
		return (index + 0.5) / (InventoryWheelAccelerationScale.LAST_INDEX + 1);
	}

	private static void assertInventoryScaleValues(@NotNull SpatialSelectorSettings selector,
		@NotNull BigDecimal sensitivity, @NotNull BigDecimal edgeScrollRate,
		@NotNull BigDecimal wheelSensitivity, @NotNull BigDecimal wheelAcceleration, @NotNull String message) {
		assertScaleValues(selector, sensitivity, edgeScrollRate, message);
		assertEquals(0, wheelSensitivity.compareTo(selector.getInventoryWheelSensitivity()), message);
		assertEquals(0, wheelAcceleration.compareTo(selector.getInventoryWheelAcceleration()), message);
	}

	private static void revealSlider(@NotNull SettingsScreen screen,
		SettingsScreen.@NotNull SettingsOptionsList list, @NotNull AbstractSliderButton slider) {
		scrollToVisibleListWidget(list, slider, 25);
		keyboardFocus(screen, slider);
		scrollToVisibleListWidget(list, slider, 25);
	}

	private static void assertScaleValues(@NotNull SpatialSelectorSettings selector, @NotNull BigDecimal sensitivity,
		@NotNull BigDecimal edgeScrollRate, @NotNull String message) {
		assertEquals(0, sensitivity.compareTo(selector.getVirtualPointerSensitivity()), message);
		assertEquals(0, edgeScrollRate.compareTo(selector.getInventoryEdgeScrollRate()), message);
	}

	private static double sensitivityStopPosition(int index) {
		if (index == 0) return 0.0;
		if (index == VirtualPointerSensitivityScale.LAST_INDEX) return 1.0;
		// The host's IntRange centers an interior position in its bin.
		return (index + 0.5) / (VirtualPointerSensitivityScale.LAST_INDEX + 1);
	}

	private static BigDecimal sensitivity(ConfigHandler<ClientConfig> handler) {
		return handler.getConfig().getSpatialSelector().getVirtualPointerSensitivity();
	}

	private static void assertSensitivity(ConfigHandler<ClientConfig> handler, BigDecimal expected, String message) {
		assertEquals(expected.stripTrailingZeros(), sensitivity(handler).stripTrailingZeros(), message);
	}

	private static boolean listensToPresentationState(SettingsScreen screen) throws ReflectiveOperationException {
		var state = CommonClient.INSTANCE.getServerPresentationPolicyState();
		var listener = Objects.requireNonNull(getField(SettingsScreen.class, screen, "presentationPolicyListener"));
		return assertInstanceOf(List.class, getField(ServerPresentationPolicyState.class, state, "listeners")).contains(listener);
	}

	private static Button primaryButton(SettingsScreen screen, Component caption) {
		return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
			.filter(button -> button.getMessage().equals(caption)).findFirst().orElseThrow();
	}

	private static Button screenButton(Screen screen, String translationKey) {
		return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
			.filter(button -> hasKey(button, translationKey)).findFirst().orElseThrow();
	}

	private static <T extends AbstractWidget> T pageWidget(SettingsScreen screen, String id, Class<T> widgetType) {
		return widgets(screen).stream().filter(widgetType::isInstance).map(widgetType::cast)
			.filter(widget -> hasKey(widget, SETTINGS_KEY_PREFIX + id)).findFirst().orElseThrow();
	}

	/** Exact id lookup from the screen's keyed page layout; boolean cycle captions hide the setting key. */
	private static <T extends AbstractWidget> T keyedWidget(SettingsScreen screen, String id, Class<T> widgetType)
		throws ReflectiveOperationException {
		return widgetType.cast(Objects.requireNonNull(keyedWidgets(screen).get(id), id));
	}

	private static boolean hasKeyedWidget(SettingsScreen screen, String id) throws ReflectiveOperationException {
		return keyedWidgets(screen).containsKey(id);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, AbstractWidget> keyedWidgets(SettingsScreen screen) throws ReflectiveOperationException {
		return (Map<String, AbstractWidget>)
			assertInstanceOf(Map.class, getField(SettingsScreen.class, screen, "keyedWidgets"));
	}

	private static InventorySizeOption.InventorySizeSlider sizeSlider(SettingsScreen screen, Field field) {
		String key = "settings.pingforit." + SettingsCategoryCatalog.settings(Category.PERFORMANCE).stream()
			.filter(setting -> setting.inventoryField() == field).findFirst().orElseThrow().id();
		return widgets(screen).stream().filter(InventorySizeOption.InventorySizeSlider.class::isInstance)
			.map(InventorySizeOption.InventorySizeSlider.class::cast).filter(widget -> hasKey(widget, key)).findFirst().orElseThrow();
	}

	static void keyboardOpenCategory(SettingsScreen screen, Category category) {
		var button = widgets(screen).stream().filter(Button.class::isInstance).map(Button.class::cast)
			.filter(widget -> hasKey(widget, "settings.pingforit.category." + category.id() + ".button")).findFirst().orElseThrow();
		keyboardFocus(screen, button);
		assertTrue(screen.keyPressed(32, 0, 0));
		screen.keyReleased(32, 0, 0);
	}

	static void keyboardFocus(SettingsScreen screen, AbstractWidget widget) {
		Minecraft.getInstance().setLastInputType(InputType.KEYBOARD_TAB);
		for (int press = 0; press < 100 && !widget.isFocused(); press++) {
			screen.keyPressed(258, 0, 0);
			screen.keyReleased(258, 0, 0);
		}
		assertTrue(widget.isFocused(), "native Tab traversal must reach the intended control");
	}

	private static void openMarkers(SettingsScreen screen) {
		var button = widgets(screen).stream().filter(Button.class::isInstance).map(Button.class::cast)
			.filter(widget -> hasKey(widget, "settings.pingforit.category.display.button")).findFirst().orElseThrow();
		click(screen, button);
	}

	/** An unrelated translated pair can add rows above the intended input target. */
	private static double scrollToVisibleListWidget(SettingsScreen.SettingsOptionsList list, AbstractWidget widget, int requestedScroll) {
		list.setClampedScrollAmount(requestedScroll);
		int clippedBelow = Math.max(0, widget.getBottom() - list.getBottom());
		if (clippedBelow > 0) list.setClampedScrollAmount(list.getScrollAmount() + clippedBelow);
		assertTrue(widget.getY() >= list.getY() && widget.getBottom() <= list.getBottom(),
			"the input target must be completely inside the list viewport");
		return list.getScrollAmount();
	}

	private static void click(Screen screen, AbstractWidget widget) {
		Minecraft.getInstance().setLastInputType(InputType.MOUSE);
		double x = widget.getX() + widget.getWidth() / 2.0;
		double y = widget.getY() + widget.getHeight() / 2.0;
		assertTrue(screen.mouseClicked(x, y, 0));
		@Nullable Screen releaseTarget = Minecraft.getInstance().screen;
		if (releaseTarget != null) releaseTarget.mouseReleased(x, y, 0);
	}

	private static boolean hasKey(AbstractWidget widget, String key) {
		return widget.getMessage().getContents() instanceof TranslatableContents contents && contents.getKey().equals(key);
	}

	@SuppressWarnings("unchecked")
	static <T> SettingsDropdownButton<T> dropdown(SettingsScreen screen, T current) {
		for (var widget : widgets(screen)) {
			if (widget instanceof SettingsDropdownButton<?> button && current.equals(button.choice().current().get())) {
				return (SettingsDropdownButton<T>) button;
			}
		}
		throw new AssertionError("No mounted dropdown for " + current);
	}

	static SettingsDropdownMenu<?> openMenu(SettingsScreen screen, SettingsDropdownButton<?> owner) {
		var menu = Objects.requireNonNull(screen.dropdownMenu(), "the dropdown must open");
		assertSame(owner, menu.owner());
		assertEquals(owner.choice().current().get(), menu.highlighted());
		assertTrue(menu.bounds().top() >= optionsList(screen).getY());
		assertTrue(menu.bounds().bottom() <= optionsList(screen).getBottom());
		return menu;
	}

	static void highlight(SettingsScreen screen, SettingsDropdownMenu<?> menu, Object target) {
		int index = menu.values().indexOf(target);
		assertTrue(index >= 0, "missing dropdown item: " + target);
		int delta = index - menu.values().indexOf(menu.highlighted());
		for (int i = 0; i < Math.abs(delta); i++) pressKey(screen, delta > 0 ? GLFW_KEY_DOWN : GLFW_KEY_UP);
		assertEquals(target, menu.highlighted());
	}

	private static void selectByKey(SettingsScreen screen, Object target) {
		pressKey(screen, GLFW_KEY_ENTER);
		highlight(screen, Objects.requireNonNull(screen.dropdownMenu()), target);
		pressKey(screen, GLFW_KEY_ENTER);
		assertNull(screen.dropdownMenu());
	}

	/** The full menu fits in these cases. Hit the center of the requested row, not a menu callback. */
	private static void clickOption(SettingsScreen screen, SettingsDropdownMenu<?> menu, Object target) {
		int row = menu.values().indexOf(target);
		assertTrue(row >= 0, "missing dropdown item: " + target);
		var bounds = menu.bounds();
		double x = bounds.left() + bounds.width() / 2.0;
		double y = bounds.top() + (row + 0.5) * bounds.height() / menu.values().size();
		assertTrue(screen.mouseClicked(x, y, 0));
		screen.mouseReleased(x, y, 0);
		assertNull(screen.dropdownMenu());
	}

	private static void assertPaired(SettingsScreen screen, AbstractWidget left, AbstractWidget right) {
		assertPaired(screen, left, right, "both current captions fit native half-width controls");
	}

	private static void assertPaired(SettingsScreen screen, AbstractWidget left, AbstractWidget right, String reason) {
		assertEquals(List.of(left, right), entryFor(screen, left).children(), reason);
		assertEquals(150, left.getWidth());
		assertEquals(150, right.getWidth());
		assertEquals(left.getY(), right.getY());
		assertTrue(left.getRight() < right.getX());
	}

	private static void assertStacked(SettingsScreen screen, AbstractWidget left, AbstractWidget right) {
		@Unmodifiable List<ContainerEventHandler> entries = entries(screen);
		int index = entries.indexOf(entryFor(screen, left));
		assertEquals(List.of(left), entries.get(index).children());
		assertEquals(List.of(right), entries.get(index + 1).children(), "stacking preserves the declared pair's order");
		assertEquals(310, left.getWidth());
		assertEquals(310, right.getWidth());
		assertEquals(left.getX(), right.getX());
		assertTrue(left.getBottom() <= right.getY());
	}

	private static void focus(SettingsScreen screen, AbstractWidget widget) {
		ContainerEventHandler entry = entryFor(screen, widget);
		entry.setFocused(widget);
		optionsList(screen).setFocused(entry);
		screen.setFocused(optionsList(screen));
	}

	private static void assertFocused(SettingsScreen screen, AbstractWidget widget) {
		assertSame(optionsList(screen), screen.getFocused());
		assertSame(entryFor(screen, widget), optionsList(screen).getFocused());
		assertSame(widget, entryFor(screen, widget).getFocused());
		assertTrue(widget.isFocused());
	}

	private static ContainerEventHandler entryFor(SettingsScreen screen, AbstractWidget widget) {
		return entries(screen).stream().filter(entry -> entry.children().contains(widget)).findFirst().orElseThrow();
	}

	private static SettingsScreen.SettingsOptionsList optionsList(SettingsScreen screen) {
		return screen.children().stream().filter(SettingsScreen.SettingsOptionsList.class::isInstance)
			.map(SettingsScreen.SettingsOptionsList.class::cast).findFirst().orElseThrow();
	}

	private static @Unmodifiable List<ContainerEventHandler> entries(SettingsScreen screen) {
		List<?> entries = optionsList(screen).children();
		return entries.stream().map(ContainerEventHandler.class::cast).toList();
	}

	private static @Unmodifiable List<AbstractWidget> widgets(SettingsScreen screen) {
		return entries(screen).stream().flatMap(entry -> entry.children().stream()).map(AbstractWidget.class::cast).toList();
	}

	@NotNullByDefault
	@FunctionalInterface
	interface DropdownCheck {
		void run(SettingsScreen screen, ClientConfig config, IntSupplier nativeSaves);
	}

	static void withDropdownScreen(DropdownCheck check) throws Exception {
		bootstrap();
		withScreen(fixture -> check.run(fixture.screen(), fixture.config(), () -> fixture.options().saves));
	}

	private static void withScreen(ScreenCheck check) throws Exception {
		withScreen(null, null, check);
	}

	private static void withScreen(@Nullable ConfigHandler<ClientConfig> handler, @Nullable Screen parent, ScreenCheck check)
		throws Exception {
		var client = allocate(HeadlessMinecraft.class);
		client.setLastInputType(InputType.MOUSE);
		setField(Minecraft.class, client, "running", true);
		var options = allocate(HeadlessOptions.class);
		setField(Options.class, options, "keyPlayerList", allocate(HeadlessPlayerListKey.class));
		setField(Minecraft.class, client, "options", options);
		setField(Minecraft.class, client, "font", new MeasuredFont());
		setField(Minecraft.class, client, "narrator", allocate(HeadlessNarrator.class));
		var sounds = allocate(SoundManager.class);
		setField(SoundManager.class, sounds, "soundEngine", allocate(SoundEngine.class));
		setField(Minecraft.class, client, "soundManager", sounds);
		var window = allocate(Window.class);
		// A non-null token satisfies LWJGL's pointer check; GetKey below is a fixture callback, never GLFW.
		setField(Window.class, window, "window", 1L);
		setField(Minecraft.class, client, "window", window);
		var config = new CountingConfig();
		config.setDirectionIndicatorPosition(DirectionIndicatorPosition.OFF);
		config.setPlayerInfoMode(PlayerInfoMode.HOLD);
		config.setTeamColorMode(TeamColorMode.FULL);
		config.teamEdits = 0;
		var screen = new HeadlessSettingsScreen(config, handler, parent);
		var instanceField = Minecraft.class.getDeclaredField("instance");
		instanceField.setAccessible(true);
		@Nullable Object previousClient = instanceField.get(null);
		@Nullable Minecraft previousGame = CommonClient.Game;
		Language previousLanguage = Language.getInstance();
		var currentScreenField = SettingsScreen.class.getDeclaredField("currentSettingsScreen");
		currentScreenField.setAccessible(true);
		@Nullable Object previousScreen = currentScreenField.get(null);
		try (var ignored = new PhysicalAltKeys()) {
			instanceField.set(null, client);
			CommonClient.Game = client;
			Language.inject(new TurkishLanguage(previousLanguage));
			screen.initialize(client);
			check.run(new Fixture(screen, config, options));
		} finally {
			client.beforeScreenChange = null;
			client.vetoNextScreenChange = false;
			client.setScreen(null);
			currentScreenField.set(null, previousScreen);
			Language.inject(previousLanguage);
			CommonClient.Game = previousGame;
			instanceField.set(null, previousClient);
		}
	}

	private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
		Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
		var unsafeField = unsafeClass.getDeclaredField("theUnsafe");
		unsafeField.setAccessible(true);
		return type.cast(unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafeField.get(null), type));
	}

	private static void setField(Class<?> owner, Object instance, String name, Object value) throws ReflectiveOperationException {
		var field = owner.getDeclaredField(name);
		field.setAccessible(true);
		field.set(instance, value);
	}

	private static @Nullable Object getField(Class<?> owner, @Nullable Object instance, String name) throws ReflectiveOperationException {
		var field = owner.getDeclaredField(name);
		field.setAccessible(true);
		return field.get(instance);
	}

	@NotNullByDefault
	@FunctionalInterface
	private interface ScreenCheck {
		void run(Fixture fixture) throws Exception;
	}

	@NotNullByDefault
	private record Fixture(HeadlessSettingsScreen screen, CountingConfig config, HeadlessOptions options) {
	}

	@NotNullByDefault
	private static final class HeadlessSettingsScreen extends SettingsScreen {
		private final @Nullable ConfigHandler<ClientConfig> handler;
		private final List<ServerConfigUpdateC2SPacket> serverUpdates = new ArrayList<>();
		private boolean liveConnection;
		private int saveAttempts;
		private int resetAttempts;
		private int fileOpens;

		private HeadlessSettingsScreen(ClientConfig config, @Nullable ConfigHandler<ClientConfig> handler, @Nullable Screen parent) {
			super(handler == null ? () -> config : handler::getConfig, parent);
			this.handler = handler;
		}

		private void initialize(Minecraft client) {
			client.setScreen(this);
		}

		@Override
		boolean saveClientConfig() {
			this.saveAttempts++;
			// Exercise the real handler without publishing a channel packet to a live game.
			@Nullable Minecraft previous = CommonClient.Game;
			try {
				CommonClient.Game = null;
				return Objects.requireNonNull(this.handler).saveSafely();
			} finally {
				CommonClient.Game = previous;
			}
		}

		@Override
		void resetClientConfig() {
			this.resetAttempts++;
			@Nullable Minecraft previous = CommonClient.Game;
			try {
				CommonClient.Game = null;
				Objects.requireNonNull(this.handler).resetToDefaults();
			} finally {
				CommonClient.Game = previous;
			}
		}

		@Override
		boolean hasLiveServerConnection() {
			return this.liveConnection;
		}

		@Override
		void sendServerConfigUpdate(ServerConfigUpdateC2SPacket packet) {
			this.serverUpdates.add(packet);
		}

		@Override
		void openClientConfigFile() {
			assertNull(Minecraft.getInstance().screen, "the file opens only after leaving Settings");
			this.fileOpens++;
		}
	}

	@NotNullByDefault
	private static final class HeadlessMinecraft extends Minecraft {
		private @Nullable Runnable beforeScreenChange;
		private boolean vetoNextScreenChange;

		private HeadlessMinecraft() {
			super(null);
			throw new AssertionError("allocate without starting Minecraft");
		}

		@Override
		public void setScreen(@Nullable Screen screen) {
			final @Nullable Runnable hook = this.beforeScreenChange;
			final boolean veto = this.vetoNextScreenChange;
			this.beforeScreenChange = null;
			this.vetoNextScreenChange = false;
			if (hook != null) hook.run();
			// Forge/NeoForge's opening event can cancel without calling removed().
			if (veto) return;
			// Preserve Minecraft.setScreen's screen lifecycle, including native
			// Screen.init's retained-instance path; omit GPU, mouse/window and title work.
			final @Nullable Screen previous = this.screen;
			if (previous != null) previous.removed();
			this.screen = screen;
			if (screen != null) {
				screen.added();
				screen.init(this, 426, 240);
			}
		}
	}

	@NotNullByDefault
	private static final class HeadlessNarrator extends GameNarrator {
		private HeadlessNarrator() {
			super(null);
			throw new AssertionError("allocate without loading text-to-speech");
		}

		@Override
		public boolean isActive() {
			return false;
		}
	}

	@NotNullByDefault
	private static final class CountingConfig extends ClientConfig {
		private int teamEdits;

		@Override
		public void setTeamColorMode(@Nullable TeamColorMode mode) {
			super.setTeamColorMode(mode);
			this.teamEdits++;
		}
	}

	@NotNullByDefault
	private static final class HeadlessOptions extends Options {
		private int saves;
		private @Nullable Runnable onSave;

		private HeadlessOptions() {
			super(null, new File("."));
			throw new AssertionError("allocate without the native Options lifecycle");
		}

		@Override
		public void save() {
			this.saves++;
			if (this.onSave != null) this.onSave.run();
		}
	}

	@NotNullByDefault
	private static final class HeadlessPlayerListKey extends KeyMapping {
		private HeadlessPlayerListKey() {
			super("key.playerlist", 258, "key.categories.multiplayer");
			throw new AssertionError("allocate without registering a fixture key binding globally");
		}

		@Override
		public String getName() {
			return "key.playerlist";
		}

		@Override
		public Component getTranslatedKeyMessage() {
			return Component.translatable("key.keyboard.tab");
		}
	}

	@NotNullByDefault
	private static final class MeasuredFont extends Font {
		private MeasuredFont() {
			super(ignored -> { throw new AssertionError("the fixture must not load or render native glyphs"); }, false);
		}

		@Override
		public int width(String text) {
			// Supplied threshold measurements are the regression input, not a claim of loading the bitmap font.
			return switch (text) {
				case "Oyuncu Bilgisi: Basılı Tut" -> 118;
				case "Takım Rengi: Tam" -> 79;
				case "Takım Rengi: Yalnızca Etiketler" -> 148;
				default -> text.codePointCount(0, text.length()) * 5;
			};
		}

		@Override
		public String plainSubstrByWidth(String text, int maxWidth) {
			return this.plainSubstrByWidth(text, maxWidth, false);
		}

		@Override
		public String plainSubstrByWidth(String text, int maxWidth, boolean reverse) {
			// EditBox scrolls in both directions. Find the longest fitting prefix or
			// suffix using the same measurements without splitting a surrogate pair.
			if (maxWidth <= 0) return "";
			int start = 0;
			int end = text.length();
			while (start < end) {
				String candidate = text.substring(start, end);
				if (this.width(candidate) <= maxWidth) return candidate;
				if (reverse) start = text.offsetByCodePoints(start, 1);
				else end = text.offsetByCodePoints(end, -1);
			}
			return "";
		}

		@Override
		public int width(FormattedText text) {
			return this.width(text.getString());
		}

		@Override
		public int width(FormattedCharSequence text) {
			var plain = new StringBuilder();
			text.accept((index, style, codePoint) -> {
				plain.appendCodePoint(codePoint);
				return true;
			});
			return this.width(plain.toString());
		}

		@Override
		public @Unmodifiable List<FormattedCharSequence> split(FormattedText text, int width) {
			// Confirmation layout needs measurements, but line wrapping/rendering is not under test.
			return List.of(Language.getInstance().getVisualOrder(text));
		}
	}

	@NotNullByDefault
	private static final class TurkishLanguage extends Language {
		private final Language fallback;
		private final @Unmodifiable Map<String, String> translations;

		private TurkishLanguage(Language fallback) throws IOException {
			this.fallback = fallback;
			var translations = new HashMap<String, String>();
			try (@Nullable InputStream stream = SettingsScreenInputLayoutTest.class.getResourceAsStream("/assets/pingforit/lang/tr_tr.json")) {
				assertNotNull(stream);
				Language.loadFromJson(stream, translations::put);
			}
			this.translations = Map.copyOf(translations);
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
