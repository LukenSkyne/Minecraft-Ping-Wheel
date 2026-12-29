package nx.pingwheel.common.screen;

import com.mojang.blaze3d.pipeline.RenderCall;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractOptionSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.components.TabButton;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import nx.pingwheel.common.CommonClient;
import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.CooldownFeedbackMode;
import nx.pingwheel.common.config.DirectionIndicatorPosition;
import nx.pingwheel.common.config.EasterEggFrequency;
import nx.pingwheel.common.config.EntityBlockRenderMode;
import nx.pingwheel.common.config.EntryDwellScale;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.InventoryWheelAccelerationScale;
import nx.pingwheel.common.config.PlayerInfoMode;
import nx.pingwheel.common.config.ServerConfigSnapshot;
import nx.pingwheel.common.config.InventoryConfigValues.Field;
import nx.pingwheel.common.config.InventorySizeScale;
import nx.pingwheel.common.config.ServerConfigUpdate;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.config.TeamColorMode;
import nx.pingwheel.common.config.VirtualPointerSensitivityScale;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.diagnostics.DiagnosticSide;
import nx.pingwheel.common.diagnostics.Diagnostics;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.integration.TeamContext;
import nx.pingwheel.common.integration.TeamContextHandler;
import nx.pingwheel.common.monitor.MonitorLabels;
import nx.pingwheel.common.monitor.MonitorSchema;
import nx.pingwheel.common.monitor.MonitorSchema.Metric;
import nx.pingwheel.common.network.ServerConfigRequestC2SPacket;
import nx.pingwheel.common.network.ServerConfigUpdateC2SPacket;
import nx.pingwheel.common.platform.IPlatformNetworkService;
import nx.pingwheel.common.presentation.PresentationPolicy;
import nx.pingwheel.common.presentation.PresentationSettings;
import nx.pingwheel.common.presentation.ServerPresentationPolicyService.Operation;
import nx.pingwheel.common.presentation.ServerPresentationPolicyService.Status;
import nx.pingwheel.common.presentation.client.PresentationFieldCatalog;
import nx.pingwheel.common.presentation.client.ServerPresentationPolicyState;
import nx.pingwheel.common.resource.LanguageUtils;
import nx.pingwheel.common.screen.SettingsCategoryCatalog.Setting;
import nx.pingwheel.common.screen.SettingsCategoryCatalog.Row;
import nx.pingwheel.common.screen.SettingsNavigationModel.Category;
import nx.pingwheel.common.screen.SettingsNavigationModel.Page;
import nx.pingwheel.common.screen.SettingsNavigationModel.Scope;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.ref.WeakReference;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import static nx.pingwheel.common.CommonClient.Game;
import static nx.pingwheel.common.config.ClientConfig.*;
import static nx.pingwheel.common.config.ClientConfigBounds.*;
import static nx.pingwheel.common.config.SpatialSelectorSettings.*;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_TAB;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_UP;
import static org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT;

public class SettingsScreen extends OptionsSubScreen {
	private static final long NO_REQUEST = -1L;
	private static WeakReference<@Nullable SettingsScreen> currentSettingsScreen = new WeakReference<>(null);

	private final Supplier<ClientConfig> clientConfigSupplier;
	// The mounted option tree and its callbacks are bound to this identity.
	private ClientConfig config;
	private final ServerSettingsModel serverSettings = new ServerSettingsModel(false);
	private final SettingsNavigationModel navigation = new SettingsNavigationModel();
	private final Map<String, AbstractWidget> keyedWidgets = new HashMap<>();
	private final Map<Scope, ScopeTab> scopeTabs = new EnumMap<>(Scope.class);
	private final TabManager tabManager;
	private final DeferredActionCoordinator inputActions = new DeferredActionCoordinator();

	private final @Nullable Screen parent;
	private @Nullable SettingsOptionsList settingsList;
	private @Nullable SettingsDropdownMenu<?> dropdownMenu;
	private ScreenRectangle dropdownAnchor = ScreenRectangle.empty();
	private @Nullable ScreenRectangle invalidatedDropdownBounds;
	private @Nullable ServerLeafAccess mountedAccess;
	private @Nullable PermissionRefresh permissionRefresh;
	private boolean suppressStaleHover;
	private final Set<Integer> selectionKeysDown = new HashSet<>();
	private final Set<Integer> dropdownKeysAwaitingRelease = new HashSet<>();
	private final @NotNull Set<@NotNull Integer> clicksAwaitingRelease = new HashSet<>();
	private @Nullable TabNavigationBar scopeTabBar;
	private @Nullable Button primaryButton;
	private @Nullable Button resetAllButton;
	private @Nullable EditBox channelTextField;
	private @Nullable ChannelPlaceholder.Kind lastChannelPlaceholderKind;
	private @Nullable EditBox serverMsToRegenerateField;
	private @Nullable EditBox serverRateLimitField;
	private @Nullable EditBox serverSyncDurationField;
	private @Nullable SettingsTitleWidget pageTitle;
	private @Nullable StringWidget serverStatusWidget;
	private @Nullable SettingsConfirmation confirmation;
	private boolean serverRequestDeferred;
	private boolean tabBarRegistered;
	private boolean syncingScopeTab;
	private boolean escapeAwaitingRelease;
	private boolean dispatchingInput;
	private boolean sizeSliderEditPending;
	private final InventorySizeOption.AdjustmentState sizeSliderAdjustment = new InventorySizeOption.AdjustmentState();
	private @Nullable MutableComponent serverValidationMessage;

	private final ServerPresentationPolicyState.ChangeListener presentationPolicyListener =
		this::onPresentationPolicyChanged;
	private final PresentationSelectorDraftModel presentationDrafts = new PresentationSelectorDraftModel();
	private final Map<PresentationSelectorDraftModel.Slot, StringWidget> presentationSlotFeedbackWidgets =
		new HashMap<>();
	private final Map<PresentationSelectorDraftModel.Slot, PresentationSelectorEditBox> presentationSelectorFields =
		new HashMap<>();
	private String selectedPresentationTargetType = PresentationSettings.TARGET_TYPE_IDS.get(0);
	private @Nullable ServerPresentationPolicyState presentationPolicyState;
	private @Nullable Operation presentationPendingOperation;
	private @Nullable String presentationPendingTargetType;
	private @Nullable MutableComponent presentationGeneralFeedback;
	private final Map<String, MutableComponent> presentationWhitelistFeedback = new HashMap<>();
	private @Nullable StringWidget presentationGeneralFeedbackWidget;
	private final Set<String> presentationAdvancedExpanded = new HashSet<>();
	private final Map<String, MutableComponent> presentationQuickFeedback = new HashMap<>();
	private @Nullable PresentationQuickAction presentationPendingQuickAction;
	private long presentationCatalogStamp = -1L;

	@NotNullByDefault
	private record ServerLeafAccess(@NotNull Page page, boolean editable) {
	}

	@NotNullByDefault
	private record PermissionRefresh(
		@NotNull @Unmodifiable Map<@NotNull String, @NotNull ScreenRectangle> activeBounds,
		@Nullable ScreenRectangle menuBounds
	) {
	}

	/** One quick field-id rule toggle waiting for its correlated server response. */
	@NotNullByDefault
	private record PresentationQuickAction(String panelKey) {
	}

	@NotNullByDefault
	private record MonitorGroup(String id, @Nullable MonitorSchema.Scope scope) {
		private boolean contains(Metric metric) {
			return this.scope == null
				? metric.kind() == Metric.Kind.SUMMARY
				: metric.kind() != Metric.Kind.SUMMARY && this.scope.equals(metric.scope());
		}
	}

	private static final @Unmodifiable List<MonitorGroup> MONITOR_GROUPS = List.of(
		new MonitorGroup("summary", null),
		new MonitorGroup("server_preview", MonitorSchema.Scope.SERVER_PREVIEW),
		new MonitorGroup("server_tracking", MonitorSchema.Scope.SERVER_TRACKING),
		new MonitorGroup("shared", MonitorSchema.Scope.SHARED),
		new MonitorGroup("local_preview", MonitorSchema.Scope.LOCAL_PREVIEW),
		new MonitorGroup("local_tracking", MonitorSchema.Scope.LOCAL_TRACKING));

	private static void registerCurrent(SettingsScreen screen) {
		currentSettingsScreen = new WeakReference<>(screen);
	}

	private static void clearCurrent(SettingsScreen screen) {
		if (currentSettingsScreen.get() == screen) {
			currentSettingsScreen.clear();
		}
	}

	/** Notifies the live settings session even when a confirmation screen is on top. */
	public static void notifyServerDisconnected() {
		final @Nullable SettingsScreen screen = currentSettingsScreen.get();
		if (screen != null) {
			screen.onServerDisconnected();
		}
	}

	/** Routes a delayed response to the latest live settings session. */
	public static void notifyServerConfigSnapshot(long requestId, ServerConfigSnapshot snapshot) {
		final @Nullable SettingsScreen screen = currentSettingsScreen.get();
		if (screen != null) {
			screen.onServerConfigSnapshot(requestId, snapshot);
		}
	}

	public SettingsScreen() {
		this(null);
	}

	SettingsScreen(Supplier<ClientConfig> clientConfigSupplier, @Nullable Screen parent) {
		super(null, null, LanguageUtils.settings("title").get());
		this.clientConfigSupplier = clientConfigSupplier;
		this.config = clientConfigSupplier.get();
		this.parent = parent;
		this.tabManager = new NavigationTabManager(this::addRenderableWidget, this::removeWidget);
	}

	public SettingsScreen(@Nullable Screen parent) {
		this(ClientConfig.HANDLER::getConfig, parent);
	}

	@Override
	public void added() {
		registerCurrent(this);
		this.presentationPolicyState = CommonClient.INSTANCE.getServerPresentationPolicyState();
		this.presentationPolicyState.addListener(this.presentationPolicyListener);
	}

	@Override
	protected void init() {
		this.presentationCatalogStamp = this.presentationCatalogStamp();
		this.updatePermissionState(false);
		this.createScopeTabs();
		this.addRenderableWidget(this.scopeTabBar);
		this.tabBarRegistered = true;

		this.pageTitle = new SettingsTitleWidget(this.font);
		this.pageTitle.setMessage(this.currentPageTitle());
		this.addRenderableOnly(this.pageTitle);

		this.settingsList = new SettingsOptionsList(this.minecraft, this.width, this,
			this.font::width, this::truncatedLabel);
		this.list = this.settingsList;
		this.addRenderableWidget(this.settingsList);

		this.resetAllButton = Button.builder(
			LanguageUtils.settings("reset_all").get(),
			ignored -> this.openResetConfirmation())
			.bounds(0, 0, SettingsScreenLayout.RESET_BUTTON_WIDTH, SettingsScreenLayout.RESET_BUTTON_HEIGHT)
			.build();
		this.resetAllButton.setTooltip(Tooltip.create(resetAllTooltip()));
		this.addRenderableWidget(this.resetAllButton);

		this.primaryButton = Button.builder(this.primaryButtonText(), ignored -> this.onPrimaryButton())
			.bounds(0, 0, SettingsScreenLayout.PRIMARY_BUTTON_WIDTH, SettingsScreenLayout.PRIMARY_BUTTON_HEIGHT)
			.build();
		this.addRenderableWidget(this.primaryButton);

		this.rebuildPage(false);
	}

	/**
	 * Builds the Reset All tooltip from a template whose action and scope words
	 * are separate arguments, so every locale owns its word order and both words
	 * keep the confirmed light-red emphasis instead of resource color codes.
	 */
	private static Component resetAllTooltip() {
		return LanguageUtils.settings("reset_all").path("tooltip").get(
			LanguageUtils.settings("reset_all").path("tooltip", "reset").get().withStyle(ChatFormatting.RED),
			LanguageUtils.settings("reset_all").path("tooltip", "all").get().withStyle(ChatFormatting.RED));
	}

	@Override
	protected void addOptions() {
		// Pages are built by rebuildPage so navigation can retain viewport state.
	}

	@Override
	public void tick() {
		this.refreshClientConfig();
		this.updatePermissionState(true);
		this.closeInvalidDropdown();
		// Team membership can change while the channel page is open; resolve the
		// hint kind every tick but rebuild its text only when the kind changes.
		this.refreshChannelPlaceholder();
		this.refreshMonitorSection();
		// An offer may arrive while a presentation page is open; rebuild only
		// when the accepted-catalog metadata actually changed.
		this.updatePresentationCatalogStamp();
		if (this.serverRequestDeferred) {
			this.serverRequestDeferred = false;
			this.requestServerSettingsIfNeeded();
			if (navigation.scope() == Scope.SERVER) {
				this.rebuildPage(false);
			}
		}
		if (this.serverStatusWidget != null) {
			this.serverStatusWidget.setMessage(
				this.serverStatusText().withStyle(this.serverSettings.canEdit() ? ChatFormatting.GRAY : ChatFormatting.YELLOW));
		}
	}

	@Nullable SettingsDropdownMenu<?> dropdownMenu() {
		return this.dropdownMenu;
	}

	private boolean canUseDropdown(SettingsDropdownButton<?> button) {
		return this.minecraft != null && this.minecraft.screen == this
			&& this.config == this.clientConfigSupplier.get()
			&& this.settingsList != null && this.canRestoreFocus(button)
			&& this.keyedWidgets.containsValue(button)
			&& this.settingsList.getRectangle().overlaps(button.getRectangle())
			&& (this.navigation.scope() == Scope.CLIENT || this.navigation.current() == Page.SERVER_PRESENTATION
				|| this.serverSettings.canEdit());
	}

	private void openDropdown(SettingsDropdownButton<?> button) {
		if (this.dropdownMenu != null) {
			this.cancelDropdown();
			return;
		}
		if (this.settingsList == null || !this.canUseDropdown(button)) return;
		this.dropdownMenu = button.open(this.settingsList.getY(), this.settingsList.getBottom());
		if (this.dropdownMenu != null) {
			this.dropdownAnchor = button.getRectangle();
			this.invalidatedDropdownBounds = null;
			// A mouse opening can inherit activation keys held before the menu existed.
			this.dropdownKeysAwaitingRelease.addAll(this.selectionKeysDown);
		}
	}

	private void closeInvalidDropdown() {
		if (this.dropdownMenu == null) return;
		final var owner = this.dropdownMenu.owner();
		if (!this.canUseDropdown(owner) || !this.dropdownAnchor.equals(owner.getRectangle())) {
			this.invalidateDropdown();
		}
	}

	/** A replacement tree may already receive input while the previous menu is still on screen. */
	private void invalidateDropdown() {
		if (this.dropdownMenu == null) return;
		final var bounds = this.dropdownMenu.bounds();
		this.cancelDropdown();
		this.invalidatedDropdownBounds = bounds;
	}

	private void cancelDropdown() {
		this.invalidatedDropdownBounds = null;
		final @Nullable var menu = this.dropdownMenu;
		this.dropdownMenu = null;
		if (menu != null) menu.close();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		this.closeInvalidDropdown();
		// Native list narration prefers the hovered row over the focused one. A
		// stationary cursor over a keyboard-confirmed item is not a new hover.
		final boolean hideHover = this.dropdownMenu != null || this.suppressStaleHover;
		super.render(graphics, hideHover ? -1 : mouseX, hideHover ? -1 : mouseY, partialTick);
		if (this.dropdownMenu != null) {
			// Keyboard focus can still queue an underlying tooltip for renderWithTooltip.
			this.clearTooltipForNextRenderPass();
			this.dropdownMenu.render(graphics, mouseX, mouseY, partialTick);
		}
		this.finishSettingsFrame(RenderSystem::recordRenderCall);
	}

	void finishSettingsFrame(@NotNull Consumer<@NotNull RenderCall> enqueue) {
		final @Nullable PermissionRefresh refresh = this.permissionRefresh;
		final @Nullable ScreenRectangle bounds = this.invalidatedDropdownBounds;
		if (refresh == null && bounds == null) return;
		// flipFrame polls input before replaying the queue and swapping buffers.
		// That poll can itself have installed a newer guard for the next frame.
		enqueue.accept(() -> {
			if (this.permissionRefresh == refresh) this.permissionRefresh = null;
			if (this.invalidatedDropdownBounds == bounds) this.invalidatedDropdownBounds = null;
		});
	}

	@Override
	protected void updateNarratedWidget(NarrationElementOutput output) {
		this.closeInvalidDropdown();
		if (this.dropdownMenu != null) this.dropdownMenu.updateNarration(output.nest());
		else super.updateNarratedWidget(output);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (keyCode == GLFW_KEY_ESCAPE) {
			if (this.escapeAwaitingRelease) return true;
			this.escapeAwaitingRelease = true;
		}
		// Capture before dispatch: confirming can rebuild the page, and a stale
		// menu can disappear during the initial config refresh instead.
		final boolean repeat = this.dropdownKeysAwaitingRelease.contains(keyCode);
		if (CommonInputs.selected(keyCode)) {
			this.selectionKeysDown.add(keyCode);
			if (this.dropdownMenu != null) this.dropdownKeysAwaitingRelease.add(keyCode);
		}
		return this.dispatchInput(true, () -> repeat || this.dispatchKeyPressed(keyCode, scanCode, modifiers));
	}

	@Override
	public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
		if (keyCode == GLFW_KEY_ESCAPE) this.escapeAwaitingRelease = false;
		this.selectionKeysDown.remove(keyCode);
		final boolean captured = this.dropdownKeysAwaitingRelease.remove(keyCode);
		return this.dispatchInput(true, () -> captured || this.dropdownMenu != null
			|| super.keyReleased(keyCode, scanCode, modifiers));
	}

	@Override
	public boolean charTyped(char character, int modifiers) {
		return this.dispatchInput(true, () -> this.dropdownMenu != null || super.charTyped(character, modifiers));
	}

	private boolean dispatchKeyPressed(int keyCode, int scanCode, int modifiers) {
		final @Nullable var menu = this.dropdownMenu;
		if (menu != null) {
			if (CommonInputs.selected(keyCode)) {
				this.dropdownMenu = null;
				this.suppressStaleHover = true;
				menu.confirm();
			} else if (keyCode == GLFW_KEY_UP || keyCode == GLFW_KEY_DOWN) {
				menu.move(keyCode == GLFW_KEY_UP ? -1 : 1);
			} else if (keyCode == GLFW_KEY_ESCAPE || keyCode == GLFW_KEY_TAB) {
				this.cancelDropdown();
				if (keyCode == GLFW_KEY_TAB) super.keyPressed(keyCode, scanCode, modifiers);
			}
			return true;
		}
		if (keyCode == GLFW_KEY_ESCAPE && navigation.isLeaf()) {
			this.navigateBack();
			return true;
		}
		if (navigation.isOverview() && this.scopeTabBar != null && this.scopeTabBar.keyPressed(keyCode)) {
			return true;
		}
		final boolean handled = super.keyPressed(keyCode, scanCode, modifiers);
		if (this.dropdownMenu != null) this.cancelMouseGesture();
		return handled;
	}

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		this.suppressStaleHover = false;
		final @Nullable var menu = this.dropdownMenu;
		if (menu == null) {
			super.mouseMoved(mouseX, mouseY);
			return;
		}
		this.dispatchInput(false, () -> {
			menu.mouseMoved(mouseX, mouseY);
			return true;
		});
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		this.suppressStaleHover = false;
		final @Nullable var menu = this.dropdownMenu;
		if (menu != null || this.overDismissedMenu((int) mouseX, (int) mouseY)) {
			this.clicksAwaitingRelease.add(button);
			this.dispatchInput(false, () -> {
				if (menu != null && !menu.beginScroll(mouseX, mouseY, button)) {
					this.dropdownMenu = null;
					menu.click(mouseX, mouseY, button);
				}
				return true;
			});
			// The press also counts if the config refresh inside dispatch swallowed it.
			this.invalidatedDropdownBounds = null;
			return true;
		}
		this.clicksAwaitingRelease.remove(button);
		return this.dispatchInput(false, () -> {
			if (button == GLFW_MOUSE_BUTTON_LEFT && this.newlyExposedControl(mouseX, mouseY)) {
				this.clicksAwaitingRelease.add(button);
				return true;
			}
			final boolean handled = super.mouseClicked(mouseX, mouseY, button);
			if (this.dropdownMenu != null) {
				// Native containers install their drag flags *after* the button opens.
				this.cancelMouseGesture();
				this.clicksAwaitingRelease.add(button);
			}
			return handled;
		});
	}

	private boolean overDismissedMenu(int x, int y) {
		if (this.invalidatedDropdownBounds != null && this.invalidatedDropdownBounds.containsPoint(x, y)) return true;
		final @Nullable ScreenRectangle menu = this.permissionRefresh == null ? null : this.permissionRefresh.menuBounds();
		return menu != null && menu.containsPoint(x, y);
	}

	private boolean newlyExposedControl(double mouseX, double mouseY) {
		final @Nullable PermissionRefresh refresh = this.permissionRefresh;
		if (refresh == null || this.settingsList == null || !this.settingsList.isMouseOver(mouseX, mouseY)) return false;
		for (final Map.@NotNull Entry<@NotNull String, @NotNull AbstractWidget> entry : this.keyedWidgets.entrySet()) {
			final @NotNull AbstractWidget widget = entry.getValue();
			if (!widget.active || !widget.visible || !widget.isMouseOver(mouseX, mouseY)) continue;
			final @Nullable ScreenRectangle previous = refresh.activeBounds().get(entry.getKey());
			return previous == null || !previous.containsPoint((int) mouseX, (int) mouseY);
		}
		return false;
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		final boolean captured = this.clicksAwaitingRelease.remove(button);
		return this.dispatchInput(false, () -> {
			if (this.dropdownMenu == null) return captured || super.mouseReleased(mouseX, mouseY, button);
			this.dropdownMenu.endScroll(button);
			return true;
		});
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
		this.suppressStaleHover = false;
		return this.dispatchInput(false, () -> {
			if (this.dropdownMenu != null) {
				this.dropdownMenu.dragScroll(mouseY, button);
				return true;
			}
			return this.clicksAwaitingRelease.contains(button)
				|| super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
		});
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		this.suppressStaleHover = false;
		return this.dispatchInput(false, () -> {
			if (this.dropdownMenu == null) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
			this.dropdownMenu.scroll(scrollY);
			return true;
		});
	}

	/** Complete native focus/callback dispatch before changing row membership, and never move a live drag. */
	private boolean dispatchInput(boolean keyboardInput, Supplier<Boolean> callback) {
		final boolean outermost = !this.dispatchingInput;
		final @Nullable var menu = this.dropdownMenu;
		if (outermost) {
			this.refreshClientConfig();
		} else if (this.config != this.clientConfigSupplier.get()) {
			// Let the outer input finish unwinding before replacing its widgets.
			this.invalidateDropdown();
			return menu != null;
		}
		// An event targeting an invalidated menu never belongs to the replacement tree.
		this.closeInvalidDropdown();
		if (menu != null && menu != this.dropdownMenu) return true;
		this.dispatchingInput = true;
		try {
			final boolean handled = this.inputActions.dispatch(callback);
			// Keep the coordinator's queued navigation/rebuild separate from this
			// geometry-only completion; neither may replace the other's action.
			if (outermost && this.minecraft != null && this.minecraft.screen == this) {
				this.refreshClientConfig();
				if (!this.isDragging() && this.dropdownMenu == null) {
					this.rebuildAfterSizeSliderEdit();
					if (this.settingsList != null) this.settingsList.reflowRowsIfNeeded(keyboardInput);
				}
			}
			return handled;
		} finally {
			this.dispatchingInput = !outermost;
		}
	}

	@Override
	public List<? extends GuiEventListener> children() {
		final List<? extends GuiEventListener> children = super.children();
		if (!this.tabBarRegistered || this.scopeTabBar == null) {
			return children;
		}

		final var visualOrder = new ArrayList<GuiEventListener>(children.size());
		visualOrder.add(this.scopeTabBar);
		for (GuiEventListener child : children) {
			if (child != this.scopeTabBar) {
				visualOrder.add(child);
			}
		}
		return visualOrder;
	}

	@Override
	public void onClose() {
		this.cancelDropdown();
		this.saveCurrentViewState();
		this.inputActions.runAfterDispatch(this::performClose);
	}

	private void performClose() {
		if (navigation.isLeaf()) {
			this.performNavigateBack();
			return;
		}

		if (!this.saveClientSettings()) {
			this.openSaveFailureConfirmation();
		} else if (this.commitServerSettings()) {
			this.leaveSettingsScreen();
		}
	}

	@Override
	public void removed() {
		// A dialog receives the release that ends its opener's click. Cancel
		// every retained gesture owner, but keep focus and draft/widget state.
		this.cancelDropdown();
		this.mountedAccess = null;
		this.permissionRefresh = null;
		this.cancelMouseGesture();
		this.suppressStaleHover = false;
		this.selectionKeysDown.clear();
		this.clicksAwaitingRelease.clear();
		this.dropdownKeysAwaitingRelease.clear();
		this.escapeAwaitingRelease = false;
		// Our confirmations keep the session live while covering the page.
		if (this.confirmation == null) this.stopListening();
		// ClientConfig owns persistence, not the vanilla OptionsSubScreen.
	}

	private void cancelMouseGesture() {
		this.setDragging(false);
		if (this.settingsList != null) this.settingsList.cancelMouseGesture();
	}

	private void stopListening() {
		clearCurrent(this);
		if (this.presentationPolicyState != null) {
			this.presentationPolicyState.removeListener(this.presentationPolicyListener);
		}
	}

	@Override
	public void repositionElements() {
		this.invalidateDropdown();
		if (this.settingsList == null || this.pageTitle == null) {
			return;
		}

		if (this.scopeTabBar != null) {
			this.scopeTabBar.setWidth(this.width);
			this.scopeTabBar.arrangeElements();
			this.clampScopeTabs();
		}

		final int titleY = navigation.isOverview()
			? (this.scopeTabBar == null ? 4 : this.scopeTabBar.getRectangle().bottom() + 3)
			: 6;
		final int titleHeight = this.pageTitle.layout(
			this.width,
			titleY,
			this.font.lineHeight,
			this.font::width);
		this.layout.setHeaderHeight(SettingsScreenLayout.headerHeightFor(
			navigation.isLeaf(),
			titleY,
			titleHeight));
		this.layout.setFooterHeight(SettingsScreenLayout.footerHeightFor(
			this.height,
			this.layout.getHeaderHeight(),
			navigation.isLeaf()));

		final var screenLayout = this.getScreenLayout();
		this.settingsList.updateSizeAndPosition(
			this.width,
			screenLayout.listBottom() - screenLayout.listTop(),
			screenLayout.listTop());
		if (!this.settingsList.hasUsableViewport() && this.getFocused() == this.settingsList) {
			this.setFocused((GuiEventListener) null);
			this.setDragging(false);
		}
		this.tabManager.setTabArea(new ScreenRectangle(
			0,
			screenLayout.listTop(),
			this.width,
			screenLayout.listBottom() - screenLayout.listTop()));

		this.primaryButton.setWidth(SettingsScreenLayout.buttonWidthFor(this.width, SettingsScreenLayout.PRIMARY_BUTTON_WIDTH));
		this.resetAllButton.setWidth(SettingsScreenLayout.buttonWidthFor(this.width, SettingsScreenLayout.RESET_BUTTON_WIDTH));
		this.primaryButton.visible = this.primaryButton.getWidth() > 0
			&& screenLayout.footerBottom() - screenLayout.footerTop() >= this.primaryButton.getHeight();
		this.resetAllButton.visible = navigation.isOverview() && navigation.scope() == Scope.CLIENT
			&& this.resetAllButton.getWidth() > 0
			&& screenLayout.footerBottom() - screenLayout.footerTop() >= this.resetAllButton.getHeight();
		this.resetAllButton.active = this.resetAllButton.visible;
		this.primaryButton.setPosition(screenLayout.doneX(), screenLayout.doneY());
		this.resetAllButton.setPosition(screenLayout.resetX(), screenLayout.resetY());
	}

	@Override
	public void resize(net.minecraft.client.Minecraft minecraft, int width, int height) {
		this.saveCurrentViewState();
		super.resize(minecraft, width, height);
		if (this.getFocused() == null || this.getFocused() == this.settingsList) {
			this.restoreCurrentViewState();
		}
	}

	private void createScopeTabs() {
		this.scopeTabs.clear();
		this.scopeTabs.put(Scope.CLIENT, new ScopeTab(Scope.CLIENT));
		this.scopeTabs.put(Scope.SERVER, new ScopeTab(Scope.SERVER));
		this.scopeTabBar = TabNavigationBar.builder(this.tabManager, this.width)
			.addTabs(this.scopeTabs.get(Scope.CLIENT), this.scopeTabs.get(Scope.SERVER))
			.build();
		this.scopeTabBar.setWidth(this.width);
		this.scopeTabBar.arrangeElements();
		this.clampScopeTabs();
		for (GuiEventListener child : this.scopeTabBar.children()) {
			if (child instanceof TabButton button && button.tab() instanceof ScopeTab tab) {
				button.setTooltip(Tooltip.create(LanguageUtils.settings("scope")
					.path(tab.scope == Scope.CLIENT ? "client" : "server", "tooltip").get()));
			}
		}

		this.syncingScopeTab = true;
		this.tabManager.setCurrentTab(this.scopeTabs.get(navigation.scope()), false);
		this.syncingScopeTab = false;
	}

	/** Vanilla's tab layout can calculate negative widths below its side margins. */
	private void clampScopeTabs() {
		if (this.scopeTabBar == null) return;
		int safeWidth = Math.max(0, this.width);
		int count = this.scopeTabBar.children().size();
		int index = 0;
		for (GuiEventListener child : this.scopeTabBar.children()) {
			if (child instanceof TabButton button) {
				if (safeWidth < 32) {
					int left = safeWidth * index / count;
					int right = safeWidth * (index + 1) / count;
					button.setWidth(right - left);
					button.setX(left);
				}
				button.visible = button.getWidth() > 0;
			}
			index++;
		}
	}

	private void selectScopeFromTab(Scope scope) {
		if (this.syncingScopeTab || navigation.isLeaf() || scope == navigation.scope()) {
			return;
		}

		this.saveCurrentViewState();
		this.inputActions.runAfterDispatch(() -> {
			if (navigation.isLeaf() || scope == navigation.scope()) {
				return;
			}
			this.flushOptionWidgets();
			navigation.selectScope(scope);
			this.serverRequestDeferred = scope == Scope.SERVER;
			this.rebuildPage(false);
		});
	}

	private void syncSelectedScopeTab() {
		if (this.scopeTabBar == null || this.tabManager.getCurrentTab() == this.scopeTabs.get(navigation.scope())) {
			return;
		}
		this.syncingScopeTab = true;
		this.tabManager.setCurrentTab(this.scopeTabs.get(navigation.scope()), false);
		this.syncingScopeTab = false;
	}

	private void openCategory(Category category) {
		if (category.scope() != navigation.scope() || !navigation.isOverview()) {
			return;
		}
		this.saveCurrentViewState(category.id());
		this.inputActions.runAfterDispatch(() -> {
			if (category.scope() != navigation.scope() || !navigation.isOverview()) {
				return;
			}
			this.flushOptionWidgets();
			if (navigation.openCategory(category)) {
				this.rebuildPage(false);
			}
		});
	}

	private void navigateBack() {
		this.saveCurrentViewState();
		this.inputActions.runAfterDispatch(this::performNavigateBack);
	}

	private void performNavigateBack() {
		this.cancelDropdown();
		this.flushOptionWidgets();
		if (navigation.back()) {
			this.rebuildPage(false);
		}
	}

	private @Nullable ServerLeafAccess serverLeafAccess() {
		final @NotNull Page page = this.navigation.current();
		if (page.scope() != Scope.SERVER || !page.isLeaf()) return null;
		// Match the widgets: a loading page or pending policy request also disables editing.
		return new ServerLeafAccess(page, page == Page.SERVER_PRESENTATION
			? this.canMutateServerPresentation() : this.serverSettings.canEdit());
	}

	/** The models already hold the new permissions when their callbacks rebuild the mounted tree. */
	private void updateMountedAccess() {
		final @Nullable ServerLeafAccess previous = this.mountedAccess;
		final @Nullable ServerLeafAccess next = this.serverLeafAccess();
		this.mountedAccess = next;
		if (previous == null || next == null || previous.page() != next.page()) {
			this.permissionRefresh = null;
			return;
		}
		if (previous.editable() == next.editable()) return;

		final @NotNull Map<@NotNull String, @NotNull ScreenRectangle> active = new HashMap<>();
		this.keyedWidgets.forEach((@NotNull String key, @NotNull AbstractWidget widget) -> {
			if (widget.active && widget.visible) active.put(key, widget.getRectangle());
		});
		// Unlike ordinary one-click invalidation, the old menu can cover a still-active
		// view action through repeated presses or another permission change before swap.
		@Nullable ScreenRectangle menuBounds = this.invalidatedDropdownBounds;
		if (menuBounds == null && this.permissionRefresh != null) menuBounds = this.permissionRefresh.menuBounds();
		this.permissionRefresh = new PermissionRefresh(Map.copyOf(active), menuBounds);
		this.invalidatedDropdownBounds = null;
		if (this.isDragging()) {
			this.clicksAwaitingRelease.add(GLFW_MOUSE_BUTTON_LEFT);
			this.setDragging(false);
		}
	}

	private void rebuildPage(boolean saveCurrentState) {
		this.invalidateDropdown();
		if (this.settingsList == null) {
			return;
		}
		this.updateMountedAccess();
		if (saveCurrentState) {
			this.saveCurrentViewState();
		}
		if (!this.sizeSliderAdjustment.isCarrying()) {
			this.sizeSliderAdjustment.clear();
		}
		this.flushOptionWidgets();
		final ClientConfig currentConfig = this.clientConfigSupplier.get();
		if (this.config != currentConfig) {
			this.setDragging(false);
			this.config = currentConfig;
		}
		// Capture the live caret/selection before the widgets are cleared; the
		// pure draft model owns the values until the fields are recreated.
		this.savePresentationSelectorSelections();

		this.clearFocus();
		this.settingsList.setFocused((GuiEventListener) null);
		this.settingsList.resetEntries();
		this.keyedWidgets.clear();
		this.channelTextField = null;
		this.lastChannelPlaceholderKind = null;
		this.serverMsToRegenerateField = null;
		this.serverRateLimitField = null;
		this.serverSyncDurationField = null;
		this.serverStatusWidget = null;
		this.presentationGeneralFeedbackWidget = null;
		this.presentationSlotFeedbackWidgets.clear();
		this.presentationSelectorFields.clear();
		if (navigation.scope() == Scope.SERVER
			&& navigation.current() != Page.SERVER_PRESENTATION
			&& !this.serverRequestDeferred) {
			this.requestServerSettingsIfNeeded();
		}

		if (navigation.isOverview()) {
			this.addOverview(navigation.scope());
		} else {
			this.addCategoryPage(navigation.current().category().orElseThrow());
		}

		this.updateChrome();
		this.repositionElements();
		this.restoreCurrentViewState();
	}

	private void refreshClientConfig() {
		final ClientConfig currentConfig = this.clientConfigSupplier.get();
		if (this.config == currentConfig) return;
		this.invalidateDropdown();
		if (this.settingsList != null && navigation.scope() == Scope.CLIENT && navigation.isLeaf()) {
			this.rebuildPage(true);
		} else {
			// There are no mounted client options to replace on an overview or server page.
			this.config = currentConfig;
		}
	}

	/**
	 * A frame size edit changes the display slider's maximum and can change the
	 * inline adjustment notice. The native slider must not be replaced
	 * mid-drag, so the rebuild happens after the gesture's final input dispatch
	 * instead of inside the value callback. Its keyboard adjustment mode is
	 * carried through the replacement, so held arrow keys keep adjusting.
	 */
	private void rebuildAfterSizeSliderEdit() {
		if (!this.sizeSliderEditPending) {
			return;
		}
		this.sizeSliderEditPending = false;
		this.sizeSliderAdjustment.carry(() -> this.rebuildPage(true));
	}

	private void updateChrome() {
		final boolean overview = navigation.isOverview();
		if (overview && !this.tabBarRegistered) {
			this.addRenderableWidget(this.scopeTabBar);
			this.tabBarRegistered = true;
		} else if (!overview && this.tabBarRegistered) {
			this.removeWidget(this.scopeTabBar);
			this.tabBarRegistered = false;
		}

		if (overview) {
			this.syncSelectedScopeTab();
		}
		this.pageTitle.setMessage(this.currentPageTitle());
		this.primaryButton.setMessage(this.primaryButtonText());
		this.primaryButton.setTooltip(Tooltip.create(LanguageUtils.settings("navigation")
			.path(overview ? "done" : "back", "tooltip").get()));
	}

	private void addOverview(Scope scope) {
		if (scope == Scope.SERVER) {
			this.addServerStatus();
		}

		final @Unmodifiable List<Category> categories = SettingsNavigationModel.categories(scope);
		for (int index = 0; index < categories.size(); index += 2) {
			Category category = categories.get(index);
			Button button = this.createCategoryButton(category);
			if (index + 1 < categories.size()) {
				Category right = categories.get(index + 1);
				this.addPair(category.id(), button, right.id(), this.createCategoryButton(right));
			} else {
				this.addFullWidth(category.id(), button);
			}
		}
	}

	private Button createCategoryButton(Category category) {
		final var button = Button.builder(
				LanguageUtils.settings("category").path(category.id(), "button").get(),
				ignored -> this.openCategory(category))
				.bounds(0, 0, SettingsScreenLayout.SMALL_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
				.build();
		button.setTooltip(Tooltip.create(Component.translatable(SettingsCategoryCatalog.categoryTooltipKey(category))));
		return button;
	}

	private void addCategoryPage(Category category) {
		if (category.scope() == Scope.SERVER && category != Category.SERVER_PRESENTATION) {
			this.addServerStatus();
			if (!serverSettings.canView()) {
				return;
			}
		}

		final DirectionIndicatorPosition indicatorPosition = this.config.getDirectionIndicatorPosition();
		for (var section : SettingsCategoryCatalog.sections(category)) {
			if (!this.sectionVisible(category, section)) continue;
			var heading = this.addHeading(Component.translatable(section.headingKey()));
			if (category == Category.SERVER_PRESENTATION) {
				heading.setTooltip(Tooltip.create(LanguageUtils.settings("presentation.server.tooltip").get()));
			}
			for (Row row : section.rows()) {
				// A row hidden by the current indicator position or by a switched-off
				// prerequisite is absent rather than inert; skipping the whole row never
				// leaves a half-filled native pair.
				if (!row.visibleFor(indicatorPosition)) continue;
				if (row.settings().stream().anyMatch(setting -> !this.settingVisible(setting))) continue;
				this.addSettingRow(row);
			}
			if (section.content() == SettingsCategoryCatalog.Content.CLIENT_METRICS) {
				this.addClientMonitorMetricRows();
			}
		}
		if (category.scope() == Scope.SERVER && category != Category.SERVER_PRESENTATION && this.serverValidationMessage != null) {
			this.addFullWidth("server_validation", this.createServerValidationLabel());
		}
	}

	private boolean sectionVisible(Category category, SettingsCategoryCatalog.Section section) {
		if (section.visibility() == SettingsCategoryCatalog.Visibility.ALWAYS) {
			return true;
		}
		return category.scope() == Scope.CLIENT
			? this.config.getLoggingProfile() == LoggingProfile.DEBUG
			: this.serverSettings.loggingProfile() == LoggingProfile.DEBUG;
	}

	private @NotNull SpatialSelectorSettings spatialSelector() {
		return Objects.requireNonNull(this.config.getSpatialSelector());
	}

	/** Omit inapplicable controls without writing to their stored preferences. */
	private boolean settingVisible(@NotNull Setting setting) {
		return switch (setting) {
			case ITEM_ICON_BACKPLATE_VISIBLE -> this.config.isItemIconVisible();
			case PRESERVE_COLORED_TARGET_NAMES -> this.config.isMarkerNameColorEnabled();
			case SPATIAL_USE_SYSTEM_CURSOR ->
				this.spatialSelector().getWheelControlMode() == WheelControlMode.LEFT_CLICK_ONLY;
			case SPATIAL_VIRTUAL_POINTER_SENSITIVITY -> !this.spatialSelector().systemCursorActive();
			case SPATIAL_SUBMENU_HOVER_ENABLED ->
				this.spatialSelector().getWheelControlMode() == WheelControlMode.PING_KEY_AND_LEFT_CLICK;
			case SPATIAL_GESTURE_AWARENESS_ENABLED, SPATIAL_INVENTORY_INTERACTION_MODE ->
				!this.spatialSelector().getWheelControlMode().usesWheelClick();
			case SPATIAL_BACK_GESTURE_AWARENESS_DISABLED -> {
				final @NotNull SpatialSelectorSettings selector = this.spatialSelector();
				yield !selector.getWheelControlMode().usesWheelClick() && selector.isGestureAwarenessEnabled();
			}
			case SPATIAL_DWELL_MILLIS, SPATIAL_HOVER_MILLIS -> {
				final @NotNull SpatialSelectorSettings selector = this.spatialSelector();
				yield selector.getWheelControlMode().hoverAllowed(selector.isSubmenuHoverEnabled());
			}
			case SPATIAL_INVENTORY_EDGE_SCROLL_RATE, SPATIAL_INVENTORY_WHEEL_SENSITIVITY, SPATIAL_INVENTORY_WHEEL_ACCELERATION ->
				this.spatialSelector().getInventoryInteractionMode() == InventoryInteractionMode.FREE;
			default -> true;
		};
	}

	private void refreshMonitorSection() {
		if (!this.navigation.isLeaf()) return;
		final Category category = this.navigation.current().category().orElseThrow();
		final Setting toggle;
		final boolean visible;
		if (category == Category.CLIENT_DEBUG) {
			toggle = Setting.MONITOR_HUD_ENABLED;
			visible = this.config.getLoggingProfile() == LoggingProfile.DEBUG;
		} else if (category == Category.SERVER_DEBUG) {
			toggle = Setting.PREVIEW_MONITOR_ENABLED;
			visible = this.serverSettings.canView() && this.serverSettings.loggingProfile() == LoggingProfile.DEBUG;
		} else {
			return;
		}
		if (this.keyedWidgets.containsKey(toggle.id()) != visible) this.rebuildPage(true);
	}

	private void addClientMonitorMetricRows() {
		final @Unmodifiable List<Metric> displayMetrics = Metric.displayMetrics();
		for (MonitorGroup group : MONITOR_GROUPS) {
			final @Unmodifiable List<Metric> metrics = displayMetrics.stream().filter(group::contains).toList();
			if (metrics.isEmpty()) continue;
			this.addHeading(LanguageUtils.settings("monitor").path("group", group.id()).get());
			for (Metric metric : metrics) {
				this.addFullWidth(metricWidgetKey(metric), this.createMonitorMetricWidget(metric));
			}
		}
	}

	private static String metricWidgetKey(Metric metric) {
		return "monitor.metric." + metric.id();
	}

	private AbstractWidget createMonitorMetricWidget(Metric metric) {
		final ClientConfig pageConfig = this.config;
		final MutableComponent label = MonitorLabels.metric(metric);
		final MutableComponent tooltip = MonitorLabels.tooltip(metric).append("\n")
			.append(LanguageUtils.settings("monitor").path("metric", "tooltip").get());
		final AbstractWidget widget = this.monitorBooleanWidget(label, tooltip,
			() -> pageConfig.getMonitorMetrics().isSelected(metric.id()),
			selected -> pageConfig.getMonitorMetrics().setSelected(metric.id(), selected));
		// Metric choice remains editable while the HUD is off; it never gates
		// server collection and is retained independently of HUD state.
		widget.active = true;
		return widget;
	}

	private void addSettingRow(Row row) {
		if (row.settings().size() == 2) {
			Setting left = row.settings().getFirst();
			Setting right = row.settings().getLast();
			if (left == Setting.SPATIAL_DEADZONE && right == Setting.SPATIAL_STROKE) {
				this.addSpatialThresholdPair(left, right);
			} else {
				this.addPair(left.id(), this.createSettingWidget(left), right.id(), this.createSettingWidget(right));
			}
			return;
		}
		Setting setting = row.settings().getFirst();
		if (row.leftHalfOnly()) {
			this.addLeftHalf(setting.id(), this.createSettingWidget(setting));
			return;
		}
		switch (setting) {
			case CHANNEL -> this.addChannelRow();
			case MS_TO_REGENERATE, RATE_LIMIT, SYNC_DURATION -> this.addServerIntegerRow(setting);
			case PRESENTATION_SERVER_POLICY -> this.addPresentationServerPanel();
			default -> {
				this.addFullWidth(setting.id(), this.createSettingWidget(setting));
				if (setting == Setting.INVENTORY_FRAME_BYTE_MULTIPLIER) this.addSizeAdjustmentNotice();
			}
		}
	}

	private AbstractWidget createSettingWidget(Setting setting) {
		if (setting == Setting.EASTER_EGG_FREQUENCY) {
			return this.createEasterEggFrequencyButton();
		}
		if (setting == Setting.SERVER_LOGGING_PROFILE) {
			return this.createLoggingProfileButton(true);
		}
		if (setting == Setting.LOGGING_PROFILE) {
			return this.createLoggingProfileButton(false);
		}
		if (setting.inventoryField() != null) {
			return this.createServerInventoryWidget(setting);
		}
		if (setting == Setting.OPEN_CLIENT_CONFIG) return this.createOpenClientConfigButton();
		if (setting == Setting.DEFAULT_CHANNEL_MODE) return this.createServerChannelModeButton();
		if (setting == Setting.PLAYER_TRACKING_ENABLED) return this.createServerPlayerTrackingButton();
		if (setting == Setting.BUDGET_DELAY_NOTIFICATIONS_ENABLED) return this.createServerBudgetDelayNotificationsButton();
		if (setting == Setting.MONITOR_HUD_ENABLED) return this.createClientMonitorHudButton();
		if (setting == Setting.PREVIEW_MONITOR_ENABLED) {
			return this.createServerMonitorButton(setting, this.serverSettings::previewMonitorEnabled,
				this.serverSettings::setPreviewMonitorEnabled);
		}
		if (setting == Setting.TRACKING_MONITOR_ENABLED) {
			return this.createServerMonitorButton(setting, this.serverSettings::trackingMonitorEnabled,
				this.serverSettings::setTrackingMonitorEnabled);
		}
		return switch (setting) {
			case DIRECTION_INDICATOR_POSITION -> this.dropdown(this.getDirectionIndicatorPositionOption());
			case PLAYER_INFO_MODE -> this.dropdown(this.getPlayerInfoModeOption());
			case TEAM_COLOR_MODE -> this.dropdown(this.getTeamColorModeOption());
			case COOLDOWN_FEEDBACK -> this.dropdown(this.getCooldownFeedbackOption());
			case ENTITY_BLOCK_RENDER_MODE -> this.dropdown(this.getEntityBlockRenderModeOption());
			case SPATIAL_WHEEL_CONTROL_MODE -> this.dropdown(this.getWheelControlModeOption());
			case SPATIAL_INVENTORY_INTERACTION_MODE -> this.dropdown(this.getInventoryInteractionModeOption());
			case DIRECTION_INDICATOR_RADIUS -> SettingsStepSlider.crosshairRadius(LanguageUtils.settings(setting.id()),
				config::getDirectionIndicatorRadius, config::setDirectionIndicatorRadius);
			case SAFE_ZONE_TOP -> this.createSafeZoneSlider(setting, config::getSafeZoneTop, config::setSafeZoneTop);
			case SAFE_ZONE_BOTTOM -> this.createSafeZoneSlider(setting, config::getSafeZoneBottom, config::setSafeZoneBottom);
			case SAFE_ZONE_LEFT -> this.createSafeZoneSlider(setting, config::getSafeZoneLeft, config::setSafeZoneLeft);
			case SAFE_ZONE_RIGHT -> this.createSafeZoneSlider(setting, config::getSafeZoneRight, config::setSafeZoneRight);
			case PING_TARGET_TEXT_SCALE -> SettingsStepSlider.markerScale(LanguageUtils.settings(setting.id()),
				config::getPingTargetTextScale, config::setPingTargetTextScale);
			case PING_ICON_SCALE -> SettingsStepSlider.markerScale(LanguageUtils.settings(setting.id()),
				config::getPingIconScale, config::setPingIconScale);
			case PING_DISTANCE_TEXT_SCALE -> SettingsStepSlider.markerScale(LanguageUtils.settings(setting.id()),
				config::getPingDistanceTextScale, config::setPingDistanceTextScale);
			case PING_EXTRA_TEXT_SCALE -> SettingsStepSlider.markerScale(LanguageUtils.settings(setting.id()),
				config::getPingExtraTextScale, config::setPingExtraTextScale);
			case PING_AUTHOR_LABEL_SCALE -> SettingsStepSlider.markerScale(LanguageUtils.settings(setting.id()),
				config::getPingAuthorLabelScale, config::setPingAuthorLabelScale);
			default -> this.createClientOptionWidget(setting);
		};
	}

	private AbstractWidget createSafeZoneSlider(Setting setting, IntSupplier getter, IntConsumer setter) {
		return new SettingsStepSlider(LanguageUtils.settings(setting.id()), MIN_SAFE_ZONE, MAX_SAFE_ZONE, getter, setter);
	}

	private AbstractWidget createClientOptionWidget(Setting setting) {
		final OptionInstance<?> option = switch (setting) {
			case PING_DISTANCE -> this.getPingDistanceOption();
			case MARKER_DISPLAY_DURATION -> this.getMarkerDisplayDurationOption();
			case SHOW_EASTER_EGGS -> this.getShowEasterEggsOption();
			case ITEM_ICON_VISIBLE -> this.getItemIconsVisibleOption();
			case ITEM_ICON_BACKPLATE_VISIBLE -> this.getItemIconBackplateVisibleOption();
			case MARKER_NAME_COLOR_ENABLED -> this.getMarkerNameColorEnabledOption();
			case MARKER_CONTENT_COLOR_ENABLED -> this.getMarkerContentColorEnabledOption();
			case PRESERVE_COLORED_TARGET_NAMES -> this.getPreserveColoredTargetNamesOption();
			case MAX_TARGET_INFO_LINES -> this.getMaxTargetInfoLinesOption();
			case MARK_TRANSPARENT_BLOCKS -> this.getMarkTransparentBlocksOption();
			case MARK_BLACKLISTED_TARGETS -> this.getMarkBlacklistedTargetsOption();
			case MARK_FLUIDS -> this.getMarkFluidsOption();
			case SPATIAL_ROOT_DISTANCE -> this.getSpatialRootDistanceOption();
			case SPATIAL_SUBMENU_RADIUS_SCALE -> this.getSpatialSubmenuRadiusScaleOption();
			case SPATIAL_INVENTORY_MAX_WIDTH_FRACTION -> this.getSpatialInventoryMaxWidthFractionOption();
			case SPATIAL_INVENTORY_MAX_HEIGHT_FRACTION -> this.getSpatialInventoryMaxHeightFractionOption();
			case WHEEL_OPACITY -> this.getWheelOpacityOption();
			case WHEEL_TARGET_OPACITY -> this.getWheelTargetOpacityOption();
			case WHEEL_TARGET_FONT_SIZE -> this.getWheelTargetFontSizeOption();
			case WHEEL_OPTION_FONT_SIZE -> this.getWheelOptionFontSizeOption();
			case SPATIAL_SHOW_TRAIL -> this.getSpatialShowTrailOption();
			case SPATIAL_TRAIL_LENGTH -> this.getSpatialTrailLengthOption();
			case SPATIAL_TRAIL_OPACITY -> this.getSpatialTrailOpacityOption();
			case SPATIAL_REDUCE_MOTION -> this.getSpatialReduceMotionOption();
			case SPATIAL_HIGH_CONTRAST_ENABLED -> this.getSpatialHighContrastEnabledOption();
			case WHEEL_HOLD_MILLIS -> this.getWheelHoldMillisOption();
			case SPATIAL_GESTURE_SKIP_HOLD_ENABLED -> this.getGestureSkipHoldEnabledOption();
			case SPATIAL_GESTURE_SKIP_HOLD_MILLIS -> this.getGestureSkipHoldMillisOption();
			case LONG_PRESS_COMPATIBILITY_MODE -> this.getLongPressCompatibilityModeOption();
			case LONG_PRESS_COMPATIBILITY_SLICE_MILLIS -> this.getLongPressCompatibilitySliceMillisOption();
			case CANCEL_HALF_CONE_ANGLE_DEGREES -> this.getCancelHalfConeAngleDegreesOption();
			case DOUBLE_CLICK_DANGER_WINDOW -> this.getDoubleClickDangerWindowMsOption();
			case DOUBLE_CLICK_DANGER_ANGLE -> this.getDoubleClickDangerAngleDegreesOption();
			case SPATIAL_ESCAPE_CANCELS_WHEEL -> this.getSpatialEscapeCancelsWheelOption();
			case SPATIAL_USE_SYSTEM_CURSOR -> this.getUseSystemCursorOption();
			case SPATIAL_SUBMENU_HOVER_ENABLED -> this.getSubmenuHoverEnabledOption();
			case SPATIAL_VIRTUAL_POINTER_SENSITIVITY -> this.getSpatialVirtualPointerSensitivityOption();
			case SPATIAL_DWELL_MILLIS -> this.getSpatialDwellOption();
			case SPATIAL_GESTURE_AWARENESS_ENABLED -> this.getSpatialGestureAwarenessEnabledOption();
			case SPATIAL_BACK_GESTURE_AWARENESS_DISABLED -> this.getSpatialBackGestureAwarenessDisabledOption();
			case SPATIAL_HOVER_MILLIS -> this.getSpatialHoverMillisOption();
			case SPATIAL_CONTENT_INTENT_ENABLED -> this.getSpatialContentIntentEnabledOption();
			case SPATIAL_INVENTORY_EDGE_SCROLL_RATE -> this.getSpatialInventoryEdgeScrollRateOption();
			case SPATIAL_INVENTORY_WHEEL_SENSITIVITY -> this.getSpatialInventoryWheelSensitivityOption();
			case SPATIAL_INVENTORY_WHEEL_ACCELERATION -> this.getSpatialInventoryWheelAccelerationOption();
			case PRECISE_CAPTURE_PERIOD_TICKS -> this.getPreciseCapturePeriodTicksOption();
			case PING_VOLUME -> this.getPingVolumeOption();
			case CONFIGURATION_NOTICE_SIZE -> this.getConfigurationNoticeSizeOption();
			default -> throw new IllegalArgumentException("setting needs a dedicated row adapter: " + setting);
		};
		final AbstractWidget widget = option.createButton(Game.options, 0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH);
		if (setting == Setting.SPATIAL_GESTURE_SKIP_HOLD_ENABLED || setting == Setting.SPATIAL_GESTURE_SKIP_HOLD_MILLIS)
			widget.active = !config.isLongPressCompatibilityMode();
		if (setting == Setting.DOUBLE_CLICK_DANGER_ANGLE && config.isLongPressCompatibilityMode())
			widget.active = false;
		return widget;
	}

	private void addPair(String leftKey, AbstractWidget left, String rightKey, AbstractWidget right) {
		this.keyedWidgets.put(leftKey, left);
		this.keyedWidgets.put(rightKey, right);
		this.settingsList.addSmall(left, right);
	}

	private void addFullWidth(String key, AbstractWidget widget) {
		this.keyedWidgets.put(key, widget);
		this.settingsList.addSmall(widget, null);
	}

	private void addLeftHalf(String key, AbstractWidget widget) {
		this.keyedWidgets.put(key, widget);
		this.settingsList.addLeftHalf(widget);
	}

	private StringWidget addHeading(MutableComponent text) {
		final var heading = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			text.withStyle(ChatFormatting.BOLD),
			this.font).alignLeft();
		heading.active = false;
		heading.setTooltip(Tooltip.create(text));
		this.settingsList.addSmall(heading, null);
		return heading;
	}

	/**
	 * Renders only fields advertised by the accepted server offer.
	 */
	private void addPresentationFieldCatalog(String panelKey, @Nullable PresentationPolicy policy) {
		final PresentationFieldCatalog catalog = this.acceptedCatalog();

		if (catalog.isEmpty()) {
			// An accepted offer with no compatible field is a known empty list;
			// before any offer the same emptiness is unknown, not authoritative.
			final boolean unknown = !this.serverCatalogOffered();
			this.addFullWidth(panelKey + "_catalog_state", this.createPresentationReadOnlyRow(
				LanguageUtils.settings("presentation").path("fields", unknown ? "unknown" : "empty").get()));
			this.addPresentationQuickFeedbackRow(panelKey);
			return;
		}

		if (!this.isPresentationPolicyKnown()) {
			this.addFullWidth(panelKey + "_catalog_unknown", this.createPresentationReadOnlyRow(
				LanguageUtils.settings("presentation").path("fields", "unknown").get()));
		}

		for (PresentationFieldCatalog.Namespace namespace : catalog.namespaces()) {
			this.addPresentationNamespaceHeading(namespace);
			for (PresentationFieldCatalog.Entry entry : namespace.entries()) {
				this.addPresentationFieldRow(panelKey, policy, entry);
			}
		}
		this.addPresentationQuickFeedbackRow(panelKey);
	}

	private void addPresentationFieldRow(
		String panelKey,
		@Nullable PresentationPolicy policy,
		PresentationFieldCatalog.Entry entry
	) {
		final String fieldId = entry.field().id();
		final String key = panelKey + "_field_" + entry.translationSuffix();
		final PresentationFieldOutcome.Outcome outcome = PresentationFieldOutcome.evaluate(
			PresentationFieldOutcome.Role.SERVER_POLICY, policy, fieldId, entry.field().enabledByDefault());

		// The tooltip owns the complete name, outcome, and rule detail; the row
		// itself truncates like every other long settings label.
		final MutableComponent fullText = LanguageUtils.settings("format.name_value").get(
			this.friendlyFieldName(entry), this.outcomeText(outcome.effective()));
		final var label = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			fullText,
			this.font).alignLeft();
		label.active = false;
		label.setTooltip(Tooltip.create(this.fieldTooltip(entry, outcome)));
		this.addFullWidth(key + "_label", label);
		this.settingsList.truncateLabel(label, fullText);

		final boolean editable = PresentationFieldOutcome.canEditServerPolicy(this.presentationPolicyState);
		final String fieldTargetType = selectedPresentationTargetType;

		final Button allow = Button.builder(
			this.fieldRuleButtonText(true, outcome.allowOn()),
			ignored -> this.toggleServerFieldRule(
				fieldTargetType, panelKey, fieldId, true, outcome.allowOn()))
			.bounds(0, 0, SettingsScreenLayout.SMALL_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		allow.active = editable;
		allow.setTooltip(Tooltip.create(this.fieldRuleTooltip(true, outcome)));

		final Button block = Button.builder(
			this.fieldRuleButtonText(false, outcome.blockOn()),
			ignored -> this.toggleServerFieldRule(
				fieldTargetType, panelKey, fieldId, false, outcome.blockOn()))
			.bounds(0, 0, SettingsScreenLayout.SMALL_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		block.active = editable;
		block.setTooltip(Tooltip.create(this.fieldRuleTooltip(false, outcome)));
		this.addPair(key + "_allow", allow, key + "_block", block);
	}

	private void toggleServerFieldRule(String type, String panelKey, String fieldId, boolean white, boolean on) {
		final var state = this.presentationPolicyState;
		if (!PresentationFieldOutcome.canEditServerPolicy(state)) {
			this.setPresentationQuickFeedback(panelKey, this.unavailableServerFeedback(state));
			this.rebuildPage(true);
			return;
		}

		final Operation operation = white
			? PresentationFieldOutcome.toggleAllow(on)
			: PresentationFieldOutcome.toggleBlock(on);
		// Begin the pending correlation before the send: a synchronous state
		// notification may rebuild the page during the call.
		this.presentationPendingOperation = operation;
		this.presentationPendingTargetType = type;
		this.presentationPendingQuickAction = new PresentationQuickAction(panelKey);
		if (!CommonClient.INSTANCE.requestPresentationPolicyMutation(type, operation, fieldId, false)) {
			if (this.presentationPendingOperation != null) {
				this.presentationPendingOperation = null;
				this.presentationPendingQuickAction = null;
				this.setPresentationQuickFeedback(panelKey, PresentationSelectorDraftModel.Feedback.ERROR);
			}
			this.rebuildPage(true);
			return;
		}
		if (this.presentationPendingOperation != null) this.setPresentationQuickFeedback(panelKey, null);
		this.rebuildPage(true);
	}

	private MutableComponent fieldRuleButtonText(boolean white, boolean on) {
		return LanguageUtils.settings("presentation").path("field", white ? "allow" : "block").get(
			LanguageUtils.settings("presentation").path("field", on ? "on" : "off").get());
	}

	private MutableComponent friendlyFieldName(PresentationFieldCatalog.Entry entry) {
		final var localized = LanguageUtils.settings("presentation").path("field", entry.translationSuffix(), "name");
		return I18n.exists(localized.getKey()) ? localized.get() : Component.literal(entry.field().label());
	}

	private MutableComponent outcomeText(PresentationFieldOutcome.Effective effective) {
		final var text = LanguageUtils.settings("presentation").path("outcome");
		return switch (effective) {
			case ALLOWED_BY_RULE -> text.path("allowed_rule").get();
			case ALLOWED_BY_DEFAULT -> text.path("allowed_default").get();
			case ALLOW_RULE_PRIORITY -> text.path("allow_priority").get();
			case BLOCKED_BY_RULE -> text.path("blocked_rule").get();
			case BLOCKED_BY_WHITELIST_ONLY -> text.path("blocked_whitelist").get();
			case DISABLED_BY_DEFAULT -> text.path("disabled_default").get();
			case UNKNOWN -> text.path("waiting").get();
		};
	}

	private Component fieldTooltip(
		PresentationFieldCatalog.Entry entry,
		PresentationFieldOutcome.Outcome outcome
	) {
		final var text = LanguageUtils.settings("presentation");
		final var description = text.path("field", entry.translationSuffix(), "description");
		final MutableComponent tooltip = Component.empty()
			.append(I18n.exists(description.getKey()) ? description.get() : this.friendlyFieldName(entry))
			.append("\n")
			.append(text.path("field", "id").get(Component.literal(entry.field().id())))
			.append("\n")
			.append(text.path("field", "default").get(this.fieldDefaultText(entry)))
			.append("\n")
			.append(text.path("field", "now").get(this.outcomeText(outcome.effective())));
		if (!outcome.matchingWhite().isEmpty()) {
			tooltip.append("\n").append(text.path("field", "matching_white")
				.get(this.selectorListText(outcome.matchingWhite())));
		}
		if (!outcome.matchingBlack().isEmpty()) {
			tooltip.append("\n").append(text.path("field", "matching_black")
				.get(this.selectorListText(outcome.matchingBlack())));
		}
		return tooltip;
	}

	private MutableComponent selectorListText(@Unmodifiable List<String> selectors) {
		MutableComponent text = Component.empty();
		for (int index = 0; index < selectors.size(); index++) {
			if (index > 0) text.append(LanguageUtils.settings("presentation.selector_separator").get());
			text.append(Component.literal(selectors.get(index)));
		}
		return text;
	}

	/** Reserves the localized truncation wrapper before trimming the visible argument. */
	private Component truncatedLabel(Component text, int availableWidth) {
		int width = Math.max(0, availableWidth);
		if (this.font.width(text) <= width) return text;
		int suffixWidth = this.font.width(LanguageUtils.settings("format.truncated").get(Component.empty()));
		if (suffixWidth > width) return Component.empty();
		var visible = this.font.substrByWidth(text, width - suffixWidth);
		MutableComponent argument = Component.empty();
		visible.visit((style, part) -> {
			argument.append(Component.literal(part).withStyle(style));
			return java.util.Optional.empty();
		}, net.minecraft.network.chat.Style.EMPTY);
		return LanguageUtils.settings("format.truncated").get(argument);
	}

	private Component fieldDefaultText(PresentationFieldCatalog.Entry entry) {
		return LanguageUtils.settings("presentation").path("field", entry.field().enabledByDefault() ? "on" : "off").get();
	}

	private Component fieldRuleTooltip(
		boolean white,
		PresentationFieldOutcome.Outcome outcome
	) {
		return Component.empty()
			.append(LanguageUtils.settings("presentation").path("rule", white ? "allow" : "block", "tooltip").get())
			.append("\n")
			.append(LanguageUtils.settings("presentation").path("field", "now")
				.get(this.outcomeText(outcome.effective())));
	}

	private void addPresentationNamespaceHeading(PresentationFieldCatalog.Namespace namespace) {
		// Any bundled namespace name is used; an unknown namespace keeps its raw
		// id instead of an invented mod brand.
		final String key = namespace.translationKey();
		final MutableComponent heading = I18n.exists(key)
			? Component.translatable(key)
			: Component.literal(namespace.id());
		this.addHeading(heading);
	}

	private void addPresentationQuickFeedbackRow(String panelKey) {
		final @Nullable MutableComponent error = this.presentationQuickFeedback.get(panelKey);
		final MutableComponent message = error == null ? Component.empty()
			: error.copy().withStyle(ChatFormatting.RED);
		final var row = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			message,
			this.font).alignLeft();
		row.active = false;
		this.addFullWidth(panelKey + "_quick_feedback", row);
	}

	private void setPresentationQuickFeedback(String panelKey, PresentationSelectorDraftModel.@Nullable Feedback feedback) {
		if (feedback == null) {
			this.presentationQuickFeedback.remove(panelKey);
		} else {
			this.presentationQuickFeedback.put(panelKey, this.presentationFeedbackText(feedback));
		}
	}

	private void addPresentationAdvancedToggle(String panelKey, @Nullable PresentationPolicy policy) {
		final boolean expanded = this.presentationAdvancedExpanded.contains(panelKey);
		final MutableComponent actionLabel = LanguageUtils.settings("presentation")
			.path("advanced", expanded ? "hide" : "show").get().copy();
		final MutableComponent label = policy == null ? actionLabel
			: LanguageUtils.settings("presentation.advanced.with_counts").get(actionLabel,
				LanguageUtils.settings("presentation").path("advanced", "counts").get(
				Component.literal(Integer.toString(policy.white().size())),
				Component.literal(Integer.toString(policy.black().size()))));
		final var button = Button.builder(label, ignored -> {
			if (!this.presentationAdvancedExpanded.remove(panelKey)) {
				this.presentationAdvancedExpanded.add(panelKey);
			}
			this.rebuildPage(true);
		})
			.bounds(0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		button.setTooltip(Tooltip.create(LanguageUtils.settings("presentation.advanced.tooltip").get()));
		this.addFullWidth(panelKey + "_advanced", button);
	}

	private PresentationFieldCatalog acceptedCatalog() {
		final @Nullable var runtime = CommonClient.INSTANCE.getPingRuntime();
		final @Nullable var presentation = runtime == null ? null : runtime.presentation();
		return presentation == null ? PresentationFieldCatalog.empty() : presentation.acceptedCatalog();
	}

	private boolean serverCatalogOffered() {
		final @Nullable var runtime = CommonClient.INSTANCE.getPingRuntime();
		final @Nullable var presentation = runtime == null ? null : runtime.presentation();
		return presentation != null && presentation.catalogOffered();
	}

	/**
	 * Detects an offer accepted while a presentation page is open. The stamp is
	 * read every tick but only a metadata change rebuilds the page, so an open
	 * page is not reconstructed per frame and no caret or viewport is lost.
	 */
	private void updatePresentationCatalogStamp() {
		final long stamp = this.presentationCatalogStamp();
		if (stamp == this.presentationCatalogStamp) {
			return;
		}
		this.presentationCatalogStamp = stamp;
		if (this.navigation.current() == Page.SERVER_PRESENTATION) {
			this.rebuildPage(true);
		}
	}

	private long presentationCatalogStamp() {
		final @Nullable var runtime = CommonClient.INSTANCE.getPingRuntime();
		final @Nullable var presentation = runtime == null ? null : runtime.presentation();
		return presentation == null ? 0L : 1L + presentation.catalogRevision();
	}

	/**
	 * Builds one selector input restored from its stable draft slot. The initial
	 * value is applied before the responder is attached, so restoring a draft
	 * never records it as a fresh edit or clears the slot's feedback. The
	 * caret/selection is applied by the caller once the field's final
	 * editable state is known.
	 */
	private PresentationSelectorEditBox createPresentationSelectorField(PresentationSelectorDraftModel.Slot slot) {
		final var narration = LanguageUtils.settings("presentation").path("selector").get();
		final PresentationSelectorEditBox field = new PresentationSelectorEditBox(
			this.font,
			-1,
			-1,
			SettingsScreenLayout.SMALL_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			narration);
		field.setMaxLength(PresentationSelectorListModel.MAX_SELECTOR_LENGTH);
		field.setHint(narration);
		field.setTooltip(Tooltip.create(LanguageUtils.settings("presentation.selector.tooltip").get()));
		field.setValue(this.presentationDrafts.draft(slot));
		this.presentationSelectorFields.put(slot, field);
		field.setResponder(text -> {
			this.presentationDrafts.setDraft(slot, text);
			this.setPresentationSlotFeedback(slot, null);
		});
		return field;
	}

	private StringWidget createPresentationSelectorLabel(String selector) {
		final var label = new StringWidget(
			0,
			0,
			SettingsScreenLayout.SMALL_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			Component.literal(selector),
			this.font).alignLeft();
		label.active = false;
		label.setTooltip(Tooltip.create(Component.literal(selector)));
		return label;
	}

	private void addPresentationEmptyRow(String key) {
		this.addFullWidth(key + "_empty", this.createPresentationReadOnlyRow(
			LanguageUtils.settings("presentation").path("empty").get()));
	}

	private StringWidget createPresentationReadOnlyRow(MutableComponent text) {
		final var row = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			text.copy().withStyle(ChatFormatting.GRAY),
			this.font).alignLeft();
		row.active = false;
		return row;
	}

	private boolean isPresentationPolicyKnown() {
		final var state = this.presentationPolicyState;
		return state != null && state.isKnown();
	}

	/**
	 * The shared placeholder for a list whose authoritative state is not known
	 * yet. A known empty list is rendered as "(none)" by the caller; a missing
	 * route, a pending read, a timeout, and an error each keep their own wording
	 * instead of masquerading as an empty authoritative list.
	 */
	private void addPresentationServerUnavailableRow(String key) {
		this.addFullWidth(key + "_unavailable", this.createPresentationReadOnlyRow(
			this.presentationServerListStateText()));
	}

	private MutableComponent presentationServerListStateText() {
		final var state = this.presentationPolicyState;
		final var serverText = LanguageUtils.settings("presentation").path("server");
		if (state == null) {
			return serverText.path("unsupported").get();
		}
		return switch (state.viewStatus()) {
			case DISCONNECTED -> serverText.path("unsupported").get();
			case UNAVAILABLE -> serverText.path("unknown").get();
			case PENDING -> serverText.path(state.isKnown() ? "pending" : "loading").get();
			case TIMED_OUT -> serverText.path("timeout").get();
			case FAILED -> serverText.path("error").get();
			case READY -> serverText.path("ready").get();
		};
	}

	private void addPresentationServerPanel() {
		this.addPresentationServerStatusRows();
		final @Nullable var state = this.presentationPolicyState;
		final var targetType = LanguageUtils.settings("presentation").path("target_type");
		final Function<String, Component> title = id -> targetType.path(id).get();
		final @NotNull Function<@NotNull String, @NotNull Tooltip> valueTooltip =
			id -> Tooltip.create(targetType.path(id, "tooltip").get());
		// Changing the view is local, even for read-only viewers and pending requests.
		this.addFullWidth("presentation_target_type", this.dropdown(new SettingsChoice<>(
			() -> this.selectedPresentationTargetType, () -> PresentationSettings.TARGET_TYPE_IDS,
			title, title, Tooltip.create(targetType.path("tooltip").get()), valueTooltip,
			id -> {
				this.selectedPresentationTargetType = id;
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			})));
		this.addHeading(LanguageUtils.settings("presentation").path("fields", "title").get());
		this.addPresentationFieldCatalog(
			"server_" + selectedPresentationTargetType,
			state == null ? null : state.policyFor(selectedPresentationTargetType));
		this.addFullWidth("presentation_server_catalog_note", this.createPresentationReadOnlyRow(
			LanguageUtils.settings("presentation").path("fields", "note").get()));

		final var refresh = Button.builder(
			LanguageUtils.settings("presentation").path("refresh").get(),
			ignored -> this.refreshPresentationPolicy())
			.bounds(0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		refresh.active = state != null
			&& state.isConnected()
			&& state.pendingRequestId() == ServerPresentationPolicyState.NO_PENDING_REQUEST;
		refresh.setTooltip(Tooltip.create(LanguageUtils.settings("presentation.refresh.tooltip").get()));
		this.addFullWidth("presentation_server_refresh", refresh);

		String panelKey = "server_" + selectedPresentationTargetType;
		this.addPresentationAdvancedToggle(panelKey,
			state == null ? null : state.policyFor(selectedPresentationTargetType));
		if (!this.presentationAdvancedExpanded.contains(panelKey)) {
			return;
		}

		if (state != null && state.isKnown() && !state.canEdit()) {
			this.addFullWidth("presentation_server_panel_read_only", this.createPresentationReadOnlyRow(
				LanguageUtils.settings("presentation").path("server", "read_only").get()));
		}

		this.addPresentationServerEditableList(true);
		this.addPresentationServerEditableList(false);

		final String whitelistTargetType = selectedPresentationTargetType;
		final var whitelistOnlyButton = Button.builder(
			this.presentationServerWhitelistOnlyText(),
			ignored -> this.setServerWhitelistOnly(whitelistTargetType,
				state != null && !state.rulesFor(whitelistTargetType).whitelistOnly()))
			.bounds(0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		whitelistOnlyButton.active = this.canMutateServerPresentation();
		whitelistOnlyButton.setTooltip(Tooltip.create(LanguageUtils.settings("presentation.whitelist_only.tooltip").get()));
		this.addFullWidth(panelKey + "_whitelist_only", whitelistOnlyButton);
	}

	private void addPresentationServerEditableList(boolean white) {
		final String listKey = "server_" + selectedPresentationTargetType + "_" + (white ? "white" : "black");
		final PresentationSelectorDraftModel.Slot slot = PresentationSelectorDraftModel.Slot.server(selectedPresentationTargetType, white);
		this.addHeading(LanguageUtils.settings("presentation").path(white ? "white" : "black").get());

		final @Nullable var state = this.presentationPolicyState;
		if (!this.isPresentationPolicyKnown()) {
			// An unknown route is not an empty authoritative list; a known list
			// stays visible through pending and error states, labelled above.
			this.addPresentationServerUnavailableRow(listKey);
		} else {
			final var rules = state.rulesFor(selectedPresentationTargetType);
			final @Unmodifiable List<String> selectors = PresentationSelectorListModel.copyOf(
				white ? rules.white() : rules.black());
			if (selectors.isEmpty()) {
				this.addPresentationEmptyRow(listKey);
			}

			final boolean editable = this.canMutateServerPresentation();
			for (String selector : selectors) {
				final var label = this.createPresentationSelectorLabel(selector);
				final String mutationTargetType = selectedPresentationTargetType;
				final var remove = Button.builder(
					LanguageUtils.settings("presentation").path("remove").get(),
					ignored -> this.removeServerPresentationSelector(mutationTargetType, white, selector))
					.bounds(0, 0, SettingsScreenLayout.SMALL_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
					.build();
				remove.active = editable;
				remove.setTooltip(Tooltip.create(LanguageUtils.settings("presentation.remove.tooltip").get()));
				this.addPair(listKey + "_label_" + selector, label, listKey + "_remove_" + selector, remove);
				this.settingsList.truncateLabel(label, Component.literal(selector));
			}
		}

		final boolean editable = this.canMutateServerPresentation();
		final PresentationSelectorEditBox field = this.createPresentationSelectorField(slot);
		// A below-permission or pending viewer must never get an editable field,
		// matching the disabled Add/Remove buttons; the handler still re-checks
		// the policy state before sending a mutation.
		field.setEditable(editable);
		field.active = editable;
		this.restorePresentationSelectorSelection(slot, field);
		final var add = Button.builder(
			LanguageUtils.settings("presentation").path("add").get(),
			ignored -> this.addServerPresentationSelector(slot.targetTypeId(), white, field))
			.bounds(0, 0, SettingsScreenLayout.SMALL_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		add.active = editable;
		add.setTooltip(Tooltip.create(LanguageUtils.settings("presentation.add.tooltip").get()));
		this.addPair(listKey + "_field", field, listKey + "_add", add);
		this.addPresentationSlotFeedbackRow(listKey, slot);
	}

	private void addPresentationServerStatusRows() {
		final var status = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			this.presentationServerStatusText().copy().withStyle(ChatFormatting.GRAY),
			this.font).alignCenter();
		status.active = false;
		this.settingsList.addSmall(status, null);

		final @Nullable MutableComponent permission = this.presentationServerPermissionText();
		if (permission != null) {
			final var permissionRow = new StringWidget(
				0,
				0,
				SettingsScreenLayout.LARGE_WIDGET_WIDTH,
				SettingsScreenLayout.ROW_HEIGHT,
				permission.copy().withStyle(ChatFormatting.YELLOW),
				this.font).alignCenter();
			permissionRow.active = false;
			this.settingsList.addSmall(permissionRow, null);
		}

		// Group-level feedback for the whitelist toggle and the refresh request;
		// per-list feedback lives directly next to each list's input.
		this.presentationGeneralFeedbackWidget = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			this.presentationGeneralFeedbackText(),
			this.font).alignCenter();
		this.presentationGeneralFeedbackWidget.active = false;
		this.settingsList.addSmall(this.presentationGeneralFeedbackWidget, null);
	}

	private void addPresentationSlotFeedbackRow(String key, PresentationSelectorDraftModel.Slot slot) {
		final var row = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			this.presentationSlotFeedbackText(slot),
			this.font).alignLeft();
		row.active = false;
		this.presentationSlotFeedbackWidgets.put(slot, row);
		this.settingsList.addSmall(row, null);
	}

	private MutableComponent presentationGeneralFeedbackText() {
		final @Nullable MutableComponent message = this.presentationGeneralFeedback == null
			? this.presentationWhitelistFeedback.get(selectedPresentationTargetType)
			: this.presentationGeneralFeedback;
		return message == null
			? Component.empty()
			: message.copy().withStyle(ChatFormatting.RED);
	}

	private void setPresentationGeneralFeedback(@Nullable MutableComponent message) {
		this.presentationGeneralFeedback = message;
		if (this.presentationGeneralFeedbackWidget != null) {
			this.presentationGeneralFeedbackWidget.setMessage(this.presentationGeneralFeedbackText());
		}
	}

	private void setPresentationWhitelistFeedback(String type, @Nullable MutableComponent message) {
		if (message == null) this.presentationWhitelistFeedback.remove(type);
		else this.presentationWhitelistFeedback.put(type, message);
		if (this.presentationGeneralFeedbackWidget != null) {
			this.presentationGeneralFeedbackWidget.setMessage(this.presentationGeneralFeedbackText());
		}
	}

	private MutableComponent presentationSlotFeedbackText(PresentationSelectorDraftModel.Slot slot) {
		final var feedback = this.presentationDrafts.feedback(slot);
		if (feedback == null) {
			return Component.empty();
		}
		final var text = this.presentationFeedbackText(feedback);
		return text.copy().withStyle(feedback == PresentationSelectorDraftModel.Feedback.PENDING
			? ChatFormatting.GRAY
			: ChatFormatting.RED);
	}

	private void setPresentationSlotFeedback(
		PresentationSelectorDraftModel.Slot slot,
		PresentationSelectorDraftModel.@Nullable Feedback feedback
	) {
		this.presentationDrafts.setFeedback(slot, feedback);
		final @Nullable StringWidget widget = this.presentationSlotFeedbackWidgets.get(slot);
		if (widget != null) {
			widget.setMessage(this.presentationSlotFeedbackText(slot));
		}
	}

	/**
	 * Captures the live cursor and selection of every mounted selector field
	 * before a rebuild clears the widgets. The pure draft model owns the values,
	 * so they survive the reconstruction and are clamped when applied again.
	 */
	private void savePresentationSelectorSelections() {
		for (var entry : this.presentationSelectorFields.entrySet()) {
			final PresentationSelectorEditBox field = entry.getValue();
			if (field != null) {
				this.presentationDrafts.setCaret(
					entry.getKey(), field.trackedCursor(), field.trackedHighlight());
			}
		}
	}

	/**
	 * Restores a recorded caret/selection only while the recreated field is
	 * still active and editable; a disabled field keeps its text but never
	 * receives a caret. The model clamps both ends to the restored text.
	 */
	private void restorePresentationSelectorSelection(
		PresentationSelectorDraftModel.Slot slot,
		PresentationSelectorEditBox field
	) {
		if (!field.active) {
			return;
		}
		final var caret = this.presentationDrafts.caretFor(slot, field.getValue().length());
		if (caret != null) {
			field.restoreSelection(caret.cursor(), caret.highlight());
		}
	}

	/**
	 * The existing generic focus restore must never focus a selector field that
	 * a pending request, a server revocation, or a read-only view disabled;
	 * every other widget keeps the existing focus behavior.
	 */
	private boolean canRestoreFocus(AbstractWidget target) {
		if (this.settingsList == null || !this.settingsList.hasUsableViewport()
			|| !target.visible || !target.active || target.getWidth() <= 0 || target.getHeight() <= 0) {
			return false;
		}
		for (PresentationSelectorEditBox field : this.presentationSelectorFields.values()) {
			if (field == target) {
				return field.active;
			}
		}
		return true;
	}

	private MutableComponent presentationFeedbackText(PresentationSelectorDraftModel.Feedback feedback) {
		return switch (feedback) {
			case EMPTY -> this.presentationFeedback("empty");
			case INVALID -> this.presentationFeedback("invalid");
			case DUPLICATE -> this.presentationFeedback("duplicate");
			case LIST_FULL -> this.presentationFeedback("list_full");
			case NOT_FOUND -> this.presentationFeedback("not_found");
			case DENIED -> this.presentationFeedback("denied");
			case ERROR -> this.presentationFeedback("error");
			case PENDING -> LanguageUtils.settings("presentation").path("server", "pending").get();
			case TIMEOUT -> this.presentationFeedback("timeout");
		};
	}

	private MutableComponent presentationServerStatusText() {
		final var state = this.presentationPolicyState;
		final var serverText = LanguageUtils.settings("presentation").path("server");
		if (state == null) {
			return serverText.path("unsupported").get();
		}
		return switch (state.viewStatus()) {
			case DISCONNECTED -> serverText.path("unsupported").get();
			case UNAVAILABLE -> serverText.path("unknown").get();
			case PENDING -> serverText.path(state.isKnown() ? "pending" : "loading").get();
			case TIMED_OUT -> serverText.path("timeout").get();
			case FAILED -> serverText.path("error").get();
			case READY -> serverText.path("ready").get();
		};
	}

	private @Nullable MutableComponent presentationServerPermissionText() {
		final var state = this.presentationPolicyState;
		if (state == null || !state.isReady()) {
			return null;
		}
		return LanguageUtils.settings("presentation").path("server", state.canEdit() ? "can_edit" : "cannot_edit").get();
	}

	private MutableComponent presentationServerWhitelistOnlyText() {
		final var state = this.presentationPolicyState;
		final MutableComponent label = LanguageUtils.settings("presentation").path("whitelist_only").get();
		if (state == null || !state.isReady()) {
			// Never present a value the server has not confirmed yet.
			return label;
		}
		return LanguageUtils.settings("format.name_value").get(label,
			LanguageUtils.settings("presentation").path("field",
				state.rulesFor(selectedPresentationTargetType).whitelistOnly() ? "on" : "off").get());
	}

	private MutableComponent presentationFeedback(String key) {
		return LanguageUtils.settings("presentation").path("feedback", key).get();
	}

	/** Maps a correlated wire status to the compact feedback the UI shows. */
	private PresentationSelectorDraftModel.@Nullable Feedback feedbackForStatus(@Nullable Status status) {
		if (status == null) {
			return PresentationSelectorDraftModel.Feedback.ERROR;
		}
		return switch (status) {
			case OK -> null;
			case INVALID -> PresentationSelectorDraftModel.Feedback.INVALID;
			case DUPLICATE -> PresentationSelectorDraftModel.Feedback.DUPLICATE;
			case LIST_FULL -> PresentationSelectorDraftModel.Feedback.LIST_FULL;
			case NOT_FOUND -> PresentationSelectorDraftModel.Feedback.NOT_FOUND;
			case DENIED -> PresentationSelectorDraftModel.Feedback.DENIED;
			case FAILED -> PresentationSelectorDraftModel.Feedback.ERROR;
		};
	}

	/**
	 * The feedback for an edit control that cannot currently submit: denied when
	 * the server revoked edit, a timeout hint when an earlier mutation is
	 * ambiguous, and pending while another request is still in flight.
	 */
	private PresentationSelectorDraftModel.Feedback unavailableServerFeedback(ServerPresentationPolicyState state) {
		if (state == null || !state.canEdit()) {
			return PresentationSelectorDraftModel.Feedback.DENIED;
		}
		return state.lastRequestTimedOut()
			? PresentationSelectorDraftModel.Feedback.TIMEOUT
			: PresentationSelectorDraftModel.Feedback.PENDING;
	}

	private boolean canMutateServerPresentation() {
		final var state = this.presentationPolicyState;
		return state != null && state.canMutate();
	}

	private void addServerPresentationSelector(String type, boolean toWhite, EditBox field) {
		final PresentationSelectorDraftModel.Slot slot = PresentationSelectorDraftModel.Slot.server(type, toWhite);
		final var state = this.presentationPolicyState;
		if (state == null || !state.isKnown()) {
			this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.ERROR);
			return;
		}

		final var rules = state.rulesFor(type);
		final var outcome = PresentationSelectorListModel.add(
			toWhite ? rules.white() : rules.black(),
			field.getValue());
		switch (outcome.result()) {
			case EMPTY -> this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.EMPTY);
			case INVALID -> this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.INVALID);
			case DUPLICATE -> this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.DUPLICATE);
			case LIST_FULL -> this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.LIST_FULL);
			case ADDED -> {
				if (!this.canMutateServerPresentation()) {
					this.setPresentationSlotFeedback(slot, this.unavailableServerFeedback(state));
					return;
				}

				// Capture the exact submitted text before the request: a
				// synchronous state notification may rebuild the page, and the
				// draft must only be cleared by a matching accepted response.
				final String rawValue = field.getValue();
				final String selector = PresentationSelectorListModel.normalize(rawValue);
				final Operation operation = toWhite ? Operation.ADD_WHITE : Operation.ADD_BLACK;
				if (!this.presentationDrafts.beginSubmission(slot, rawValue)) {
					this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.PENDING);
					return;
				}
				this.presentationPendingOperation = operation;
				this.presentationPendingTargetType = type;
				if (!CommonClient.INSTANCE.requestPresentationPolicyMutation(type, operation, selector, false)) {
					if (this.presentationPendingOperation != null) {
						this.presentationPendingOperation = null;
						this.presentationDrafts.abandonSubmission(slot);
						this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.ERROR);
					}
					return;
				}
				if (this.presentationPendingOperation != null) this.presentationDrafts.clearFeedback(slot);
				this.rebuildPage(true);
			}
		}
	}

	private void removeServerPresentationSelector(String type, boolean fromWhite, String selector) {
		final PresentationSelectorDraftModel.Slot slot = PresentationSelectorDraftModel.Slot.server(type, fromWhite);
		if (!this.canMutateServerPresentation()) {
			this.setPresentationSlotFeedback(slot, this.unavailableServerFeedback(this.presentationPolicyState));
			return;
		}
		final Operation operation = fromWhite ? Operation.REMOVE_WHITE : Operation.REMOVE_BLACK;
		this.presentationPendingOperation = operation;
		this.presentationPendingTargetType = type;
		if (!CommonClient.INSTANCE.requestPresentationPolicyMutation(type, operation, selector, false)) {
			if (this.presentationPendingOperation != null) {
				this.presentationPendingOperation = null;
				this.setPresentationSlotFeedback(slot, PresentationSelectorDraftModel.Feedback.ERROR);
			}
			return;
		}
		if (this.presentationPendingOperation != null) this.presentationDrafts.clearFeedback(slot);
		this.rebuildPage(true);
	}

	private void setServerWhitelistOnly(String type, boolean value) {
		if (!this.canMutateServerPresentation()) {
			this.setPresentationWhitelistFeedback(type, this.presentationFeedbackText(
				this.unavailableServerFeedback(this.presentationPolicyState)));
			return;
		}
		this.presentationPendingOperation = Operation.SET_WHITELIST_ONLY;
		this.presentationPendingTargetType = type;
		if (!CommonClient.INSTANCE.requestPresentationPolicyMutation(type, Operation.SET_WHITELIST_ONLY, "", value)) {
			if (this.presentationPendingOperation != null) {
				this.presentationPendingOperation = null;
				this.setPresentationWhitelistFeedback(type, this.presentationFeedbackText(
					PresentationSelectorDraftModel.Feedback.ERROR));
			}
			return;
		}
		if (this.presentationPendingOperation != null) this.setPresentationWhitelistFeedback(type, null);
		this.rebuildPage(true);
	}

	private void refreshPresentationPolicy() {
		final var state = this.presentationPolicyState;
		if (state == null || !state.isConnected()) {
			this.setPresentationGeneralFeedback(LanguageUtils.settings("presentation").path("server", "unsupported").get());
			return;
		}
		if (state.pendingRequestId() != ServerPresentationPolicyState.NO_PENDING_REQUEST) {
			this.setPresentationGeneralFeedback(LanguageUtils.settings("presentation").path("server", "pending").get());
			return;
		}
		if (CommonClient.INSTANCE.requestPresentationPolicyRead() == ServerPresentationPolicyState.NO_PENDING_REQUEST) {
			this.setPresentationGeneralFeedback(this.presentationFeedbackText(
				PresentationSelectorDraftModel.Feedback.ERROR));
			return;
		}
		this.presentationPendingOperation = null;
		this.presentationPendingTargetType = null;
		this.setPresentationGeneralFeedback(null);
		this.rebuildPage(true);
	}

	private void onPresentationPolicyChanged(ServerPresentationPolicyState state) {
		if (this.settingsList == null) {
			return;
		}

		if (this.presentationPendingOperation != null
			&& state.pendingRequestId() == ServerPresentationPolicyState.NO_PENDING_REQUEST) {
			this.completePendingPresentationOperation(state);
		}

		if (this.navigation.current() == Page.SERVER_PRESENTATION) {
			this.rebuildPage(true);
		}
	}

	/**
	 * Resolves the one outstanding server command against the state transition
	 * that completed it. A matching accepted response clears only the submitted
	 * draft; a denial, failure, or timeout keeps the text for correction and
	 * records the reason next to its list (or in the group feedback for the
	 * whitelist toggle).
	 */
	private void completePendingPresentationOperation(ServerPresentationPolicyState state) {
		final Operation operation = this.presentationPendingOperation;
		final String pendingTargetType = this.presentationPendingTargetType;
		final PresentationQuickAction quickAction = this.presentationPendingQuickAction;
		this.presentationPendingOperation = null;
		this.presentationPendingTargetType = null;
		this.presentationPendingQuickAction = null;

		if (!state.isConnected()) {
			this.presentationDrafts.resetSubmission();
			this.presentationDrafts.clearAllFeedback();
			this.presentationGeneralFeedback = null;
			this.presentationWhitelistFeedback.clear();
			if (quickAction != null) {
				this.presentationQuickFeedback.remove(quickAction.panelKey());
			}
			return;
		}

		if (quickAction != null) {
			// A quick field toggle never owns a draft slot; report its outcome in
			// the panel's own feedback row instead of clearing advanced drafts.
			if (state.lastStatus() == Status.OK && !state.lastRequestTimedOut()) {
				this.presentationQuickFeedback.remove(quickAction.panelKey());
			} else {
				this.setPresentationQuickFeedback(quickAction.panelKey(), state.lastRequestTimedOut()
					? PresentationSelectorDraftModel.Feedback.TIMEOUT
					: this.feedbackForStatus(state.lastStatus()));
			}
			return;
		}

		if (operation == Operation.SET_WHITELIST_ONLY) {
			if (state.lastStatus() == Status.OK && !state.lastRequestTimedOut()) {
				this.setPresentationWhitelistFeedback(pendingTargetType, null);
			} else {
				this.setPresentationWhitelistFeedback(pendingTargetType, this.presentationFeedbackText(
					state.lastRequestTimedOut()
						? PresentationSelectorDraftModel.Feedback.TIMEOUT
						: this.feedbackForStatus(state.lastStatus())));
			}
			return;
		}

		final PresentationSelectorDraftModel.Slot slot = PresentationSelectorDraftModel.Slot.server(pendingTargetType,
			operation == Operation.ADD_WHITE || operation == Operation.REMOVE_WHITE);
		if (state.lastStatus() == Status.OK && !state.lastRequestTimedOut()) {
			this.presentationDrafts.completeSubmission(slot, true);
			this.presentationDrafts.clearFeedback(slot);
		} else {
			this.presentationDrafts.abandonSubmission(slot);
			this.presentationDrafts.setFeedback(slot, state.lastRequestTimedOut()
				? PresentationSelectorDraftModel.Feedback.TIMEOUT
				: this.feedbackForStatus(state.lastStatus()));
		}
	}

	private void addChannelRow() {
		// Only this leaf consumes the authoritative default mode for its empty
		// hint, so the shared server settings session starts here rather than
		// for every player who opens the root screen.
		this.requestServerSettingsIfNeeded();
		final var label = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			LanguageUtils.settings("channel").get(),
			this.font).alignLeft();
		label.active = false;
		label.setTooltip(Tooltip.create(LanguageUtils.settings("channel.tooltip").get()));
		this.settingsList.addSmall(label, null);

		this.channelTextField = new EditBox(
			this.font,
			-1,
			-1,
			SettingsScreenLayout.SMALL_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			LanguageUtils.settings("channel").get());
		this.channelTextField.setMaxLength(MAX_CHANNEL_LENGTH);
		this.channelTextField.setValue(Objects.requireNonNullElse(config.getChannel(), ""));
		this.refreshChannelPlaceholder();
		this.channelTextField.setTooltip(Tooltip.create(LanguageUtils.settings("channel.tooltip").get()));
		this.channelTextField.setResponder(config::setChannel);
		this.addFullWidth(Setting.CHANNEL.id(), this.channelTextField);
	}

	private Button createOpenClientConfigButton() {
		final Button button = Button.builder(
			LanguageUtils.settings("open_client_config").get(),
			ignored -> this.openClientConfig())
			.bounds(0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		button.setTooltip(Tooltip.create(LanguageUtils.settings("open_client_config").path("tooltip").get()));
		return button;
	}

	private <T> @NotNull SettingsDropdownButton<@NotNull T> dropdown(@NotNull SettingsChoice<@NotNull T> choice) {
		return new SettingsDropdownButton<>(choice, this::openDropdown);
	}

	private @NotNull SettingsDropdownButton<@NotNull EasterEggFrequency> createEasterEggFrequencyButton() {
		final @NotNull Setting setting = Setting.EASTER_EGG_FREQUENCY;
		final @NotNull LanguageUtils text = LanguageUtils.settings(setting.id());
		final @NotNull Function<@NotNull EasterEggFrequency, @NotNull Component> valueText =
			(@NotNull EasterEggFrequency frequency) -> text.path(easterEggFrequencySuffix(frequency)).get();
		final @NotNull Function<@NotNull EasterEggFrequency, @NotNull Tooltip> valueTooltip =
			(@NotNull EasterEggFrequency frequency) ->
				Tooltip.create(text.path(easterEggFrequencySuffix(frequency), "tooltip").get());
		final @NotNull SettingsDropdownButton<@NotNull EasterEggFrequency> button = this.dropdown(
			new SettingsChoice<@NotNull EasterEggFrequency>(
				this.serverSettings::easterEggFrequency,
				() -> this.easterEggFrequencyChoicesOnOpen(),
				valueText,
				(@NotNull EasterEggFrequency frequency) -> LanguageUtils.settings("format.name_value")
					.get(text.get(), valueText.apply(frequency)),
				Tooltip.create(text.path("tooltip").get()), valueTooltip,
				this.serverSettings::setEasterEggFrequency));
		button.active = this.serverSettings.canEdit();
		return button;
	}

	/**
	 * The hidden choices extend the ordinary list only for the state observed
	 * at opening: REALLY follows the current MORE_OFTEN draft, while the debug
	 * frequency follows a physical Alt/Option press independently.
	 */
	private @NotNull @Unmodifiable List<@NotNull EasterEggFrequency> easterEggFrequencyChoicesOnOpen() {
		final @NotNull List<@NotNull EasterEggFrequency> choices = new ArrayList<>(5);
		choices.add(EasterEggFrequency.OFF);
		choices.add(EasterEggFrequency.SELDOM);
		choices.add(EasterEggFrequency.MORE_OFTEN);
		if (this.serverSettings.easterEggFrequency() == EasterEggFrequency.MORE_OFTEN) {
			choices.add(EasterEggFrequency.REALLY);
		}
		if (Screen.hasAltDown()) {
			choices.add(EasterEggFrequency._DEBUG_FORCE_ALWAYS);
		}
		return List.copyOf(choices);
	}

	private static @NotNull String easterEggFrequencySuffix(@NotNull EasterEggFrequency frequency) {
		return switch (frequency) {
			case OFF -> "off";
			case SELDOM -> "seldom";
			case MORE_OFTEN -> "more_often";
			case REALLY -> "really";
			case _DEBUG_FORCE_ALWAYS -> "debug_force_always";
		};
	}

	private @NotNull SettingsDropdownButton<@NotNull LoggingProfile> createLoggingProfileButton(boolean server) {
		final Setting setting = server ? Setting.SERVER_LOGGING_PROFILE : Setting.LOGGING_PROFILE;
		final var text = LanguageUtils.settings(setting.id());
		final Function<LoggingProfile, Component> valueText = profile ->
			LanguageUtils.of("value", profile.name().toLowerCase(java.util.Locale.ROOT)).get();
		final @NotNull Function<@NotNull LoggingProfile, @NotNull Tooltip> valueTooltip = profile ->
			Tooltip.create(text.path(profile.name().toLowerCase(java.util.Locale.ROOT), "tooltip").get());
		final ClientConfig pageConfig = this.config;
		final Supplier<LoggingProfile> current = server ? this.serverSettings::loggingProfile : pageConfig::getLoggingProfile;
		final Consumer<LoggingProfile> select = profile -> {
			if (server) {
				this.serverSettings.setLoggingProfile(profile);
			} else {
				pageConfig.setLoggingProfile(profile);
				Diagnostics.setProfile(DiagnosticSide.CLIENT, profile);
			}
			// Entering or leaving DEBUG adds or removes the monitor subgroup. Keep
			// the structural change outside the native button callback so the
			// native focus update finishes before its widget tree is replaced.
			this.inputActions.runAfterDispatch(this::refreshMonitorSection);
		};
		final @NotNull SettingsDropdownButton<@NotNull LoggingProfile> button = this.dropdown(new SettingsChoice<>(
			current,
			() -> Screen.hasAltDown()
				? List.of(LoggingProfile.NORMAL, LoggingProfile.DEEP, LoggingProfile.DEBUG)
				: List.of(LoggingProfile.NORMAL, LoggingProfile.DEEP),
			valueText,
			profile -> LanguageUtils.settings("format.name_value").get(text.get(), valueText.apply(profile)),
			Tooltip.create(text.path("tooltip").get()), valueTooltip, select));
		button.active = !server || this.serverSettings.canEdit();
		return button;
	}

	private @NotNull SettingsDropdownButton<@NotNull ChannelMode> createServerChannelModeButton() {
		final var text = LanguageUtils.settings(Setting.DEFAULT_CHANNEL_MODE.id());
		final Function<ChannelMode, Component> valueText = mode -> LanguageUtils.of("value", mode.toString()).get();
		final @NotNull Function<@NotNull ChannelMode, @NotNull Tooltip> valueTooltip =
			mode -> Tooltip.create(text.path(mode.toString(), "tooltip").get());
		final @NotNull SettingsDropdownButton<@NotNull ChannelMode> button = this.dropdown(new SettingsChoice<>(
			() -> Objects.requireNonNull(this.serverSettings.defaultChannelMode()), () -> List.of(ChannelMode.values()),
			valueText, mode -> this.serverRowText(text.get(), valueText.apply(mode)),
			Tooltip.create(text.path("tooltip").get()), valueTooltip, this.serverSettings::setDefaultChannelMode));
		button.active = this.serverSettings.canEdit();
		return button;
	}

	private Button createServerPlayerTrackingButton() {
		final var button = this.createServerValueButton(
			"player_tracking_enabled",
			() -> LanguageUtils.of(
				"value",
				this.serverSettings.playerTrackingEnabled() ? "enabled" : "disabled").get(),
			this.serverSettings::togglePlayerTracking);
		button.active = this.serverSettings.canEdit();
		return button;
	}

	private Button createServerBudgetDelayNotificationsButton() {
		final var button = this.createServerValueButton(
			Setting.BUDGET_DELAY_NOTIFICATIONS_ENABLED.id(),
			() -> LanguageUtils.of("value",
				this.serverSettings.budgetDelayNotificationsEnabled() ? "enabled" : "disabled").get(),
			this.serverSettings::toggleBudgetDelayNotifications);
		button.active = this.serverSettings.canEdit();
		return button;
	}

	private AbstractWidget createClientMonitorHudButton() {
		final Setting setting = Setting.MONITOR_HUD_ENABLED;
		final AbstractWidget widget = this.monitorBooleanOption(setting,
			config::isMonitorHudEnabled, config::setMonitorHudEnabled);
		// The metric preferences stay editable with the HUD off; no extra lock
		// is introduced beyond the ordinary checkbox behavior.
		widget.active = true;
		return widget;
	}

	private AbstractWidget createServerMonitorButton(
		Setting setting,
		Supplier<Boolean> getter,
		Consumer<Boolean> setter
	) {
		final AbstractWidget widget = this.monitorBooleanOption(setting, getter, setter);
		widget.active = this.serverSettings.canEdit();
		return widget;
	}

	private AbstractWidget monitorBooleanOption(
		Setting setting,
		Supplier<Boolean> getter,
		Consumer<Boolean> setter
	) {
		final MutableComponent label = LanguageUtils.settings(setting.id()).get();
		final MutableComponent tooltip = LanguageUtils.settings(setting.id()).path("tooltip").get();
		return this.monitorBooleanWidget(label, tooltip, getter, setter);
	}

	private AbstractWidget monitorBooleanWidget(
		Component label,
		Component tooltip,
		Supplier<Boolean> getter,
		Consumer<Boolean> setter
	) {
		return CycleButton.<Boolean>builder(enabled -> LanguageUtils.settings("format.name_value").get(label,
				LanguageUtils.of("value", enabled ? "enabled" : "disabled").get()))
			.withValues(false, true)
			.withInitialValue(getter.get())
			.withTooltip(value -> Tooltip.create(tooltip))
			.displayOnlyValue()
			.create(0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT, label,
				(button, ignored) -> {
					// Toggle the model's value rather than the widget's cached caption.
					setter.accept(!getter.get());
					button.setValue(getter.get());
				});
	}

	private void addServerIntegerRow(Setting setting) {
		final String key = setting.id();
		final String tooltipKey = key + ".tooltip";
		final String value;
		final Consumer<String> responder;
		switch (setting) {
			case MS_TO_REGENERATE -> {
				value = this.serverSettings.msToRegenerateText();
				responder = this.serverSettings::setMsToRegenerateText;
			}
			case RATE_LIMIT -> {
				value = this.serverSettings.rateLimitText();
				responder = this.serverSettings::setRateLimitText;
			}
			case SYNC_DURATION -> {
				value = this.serverSettings.syncDurationText();
				responder = this.serverSettings::setSyncDurationText;
			}
			default -> throw new IllegalArgumentException("not a server numeric field: " + setting);
		}

		final var label = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			LanguageUtils.settings(key).get(),
			this.font).alignLeft();
		label.active = false;
		label.setTooltip(Tooltip.create(LanguageUtils.settings(tooltipKey).get()));
		this.settingsList.addSmall(label, null);

		final var field = this.createServerIntegerField(value, responder, tooltipKey, key);
		field.setEditable(this.serverSettings.canEdit());
		field.active = this.serverSettings.canEdit();
		this.addFullWidth(key, field);
		switch (setting) {
			case MS_TO_REGENERATE -> this.serverMsToRegenerateField = field;
			case RATE_LIMIT -> this.serverRateLimitField = field;
			case SYNC_DURATION -> this.serverSyncDurationField = field;
			default -> {
			}
		}
	}

	private AbstractWidget createServerInventoryWidget(Setting setting) {
		final Field inventoryField = java.util.Objects.requireNonNull(setting.inventoryField());
		if (inventoryField.isBoolean()) {
			return createServerInventoryBooleanButton(setting, this.serverSettings);
		}
		if (inventoryField.isSizeScale()) {
			return this.createServerSizeScaleSlider(setting);
		}
		final var slider = InventoryPerformanceOption.slider(LanguageUtils.settings(setting.id()),
			inventoryField, this.serverSettings, () -> this.serverValidationMessage = null);
		return slider;
	}

	/** The production full-width boolean factory, also exercised headlessly without a screen session. */
	static Button createServerInventoryBooleanButton(Setting setting, ServerSettingsModel model) {
		final Field field = java.util.Objects.requireNonNull(setting.inventoryField());
		if (!field.isBoolean()) throw new IllegalArgumentException("not a boolean: " + setting);
		final Supplier<Component> caption = () -> LanguageUtils.settings("inventory.value").get(
			LanguageUtils.settings(setting.id()).get(),
			LanguageUtils.of("value", model.inventoryBoolean(field) ? "enabled" : "disabled").get());
		final var button = Button.builder(caption.get(), clicked -> {
			model.toggleInventoryBoolean(field);
			clicked.setMessage(caption.get());
		}).bounds(0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT).build();
		button.setTooltip(Tooltip.create(LanguageUtils.settings(setting.id()).path("tooltip").get()));
		button.active = model.canEdit();
		return button;
	}

	/**
	 * The two size leaves are ordered-position sliders shown as physical KiB
	 * sizes. The display maximum follows the current frame draft; the model
	 * reconciles a lowering frame edit atomically and records the inline notice.
	 */
	private AbstractWidget createServerSizeScaleSlider(Setting setting) {
		final Field field = java.util.Objects.requireNonNull(setting.inventoryField());
		final InventorySizeScale scale = field.sizeScale();
		final IntSupplier maximumPosition = field == Field.DISPLAY_BYTE_MULTIPLIER
			? this.serverSettings::maximumDisplayPosition
			: () -> scale.legalValues().size() - 1;
		final var slider = InventorySizeOption.slider(
			LanguageUtils.settings(setting.id()),
			scale,
			maximumPosition,
			() -> LanguageUtils.settings(setting.id()).path("tooltip").get(),
			() -> scale.valueAt(this.serverSettings.sizeScalePosition(field)),
			value -> this.onSizeScaleSliderChanged(field, value),
			this.sizeSliderAdjustment);
		slider.active = this.serverSettings.canEdit();
		return slider;
	}

	private void onSizeScaleSliderChanged(Field field, BigDecimal value) {
		this.serverValidationMessage = null;
		this.serverSettings.setSizeScalePosition(field, field.sizeScale().indexOf(value));
		// The label, the display maximum, and the adjustment notice are rebuilt
		// once the native gesture has finished.
		this.sizeSliderEditPending = true;
	}

	/** The polite inline notice that explains a frame-priority display reduction. */
	private void addSizeAdjustmentNotice() {
		final @Nullable var adjustment = this.serverSettings.sizeAdjustment();
		if (adjustment == null) {
			return;
		}
		final var notice = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			LanguageUtils.settings("inventory").path("size_adjusted").get(
				InventorySizeOption.kibLabel(InventorySizeScale.DISPLAY, adjustment.displayMultiplier()),
				InventorySizeOption.kibLabel(InventorySizeScale.FRAME, adjustment.frameMultiplier())).withStyle(ChatFormatting.YELLOW),
			this.font).alignLeft();
		notice.active = false;
		this.settingsList.addSmall(notice, null);
	}

	private void addServerStatus() {
		this.serverStatusWidget = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			this.serverStatusText().withStyle(this.serverSettings.canEdit() ? ChatFormatting.GRAY : ChatFormatting.YELLOW),
			this.font).alignCenter();
		this.serverStatusWidget.active = false;
		this.settingsList.addSmall(this.serverStatusWidget, null);
	}

	private MutableComponent serverStatusText() {
		if (!this.hasLiveServerConnection()) {
			return LanguageUtils.settings("server_status").path("unavailable").get();
		}
		if (this.serverSettings.loading()) {
			return LanguageUtils.settings("server_status").path("loading").get();
		}
		if (!this.serverSettings.canView()) {
			return LanguageUtils.settings("server_status").path("unavailable").get();
		}
		if (!this.serverSettings.canEdit()) {
			// A viewer below the edit permission sees the authoritative values
			// read-only; a locally privileged requester that the server denied
			// gets the permission wording instead.
			return this.serverSettings.accessDenied()
				? LanguageUtils.settings("server_status").path("permission").get()
				: LanguageUtils.settings("server_status").path("read_only").get();
		}
		return this.serverSettings.dirty()
			? LanguageUtils.settings("server_status").path("draft").get()
			: LanguageUtils.settings("server_status").path("ready").get();
	}

	private MutableComponent currentPageTitle() {
		final MutableComponent base = LanguageUtils.settings("title").get();
		if (navigation.isOverview()) {
			return SettingsTitleWidget.composeTitle(base, null, null);
		}
		return SettingsTitleWidget.composeTitle(
			base,
			scopeTitle(navigation.scope()),
			LanguageUtils.settings("category").path(navigation.current().category().orElseThrow().id()).get());
	}

	private static MutableComponent scopeTitle(Scope scope) {
		return LanguageUtils.settings(scope == Scope.CLIENT ? "client_settings" : "server_settings").get();
	}

	private Component primaryButtonText() {
		return navigation.isLeaf() ? CommonComponents.GUI_BACK : CommonComponents.GUI_DONE;
	}

	private void onPrimaryButton() {
		if (navigation.isLeaf()) {
			this.navigateBack();
		} else {
			this.onClose();
		}
	}

	private void saveCurrentViewState() {
		@Nullable String key = this.currentFocusKey();
		if (key == null && this.settingsList != null && !this.settingsList.hasUsableViewport()
			&& (this.getFocused() == null || this.getFocused() == this.settingsList)) {
			key = navigation.focusKey();
		}
		this.saveCurrentViewState(key);
	}

	private void saveCurrentViewState(@Nullable String focusKey) {
		if (this.settingsList == null) {
			return;
		}
		navigation.saveViewStateBeforeNavigation(
			(int) Math.round(this.settingsList.getScrollAmount()),
			focusKey);
	}

	private @Nullable String currentFocusKey() {
		final @Nullable SettingsOptionsList list = this.settingsList;
		final @Nullable Supplier<@Nullable AbstractWidget> listFocusedWidget = list == null ? null : list::focusedWidget;
		return resolveFocusKey(this.getFocused(), list, listFocusedWidget, this.keyedWidgets);
	}

	/**
	 * Resolves the saved focus key while the options list may not exist yet, as
	 * during the permission update in init; the list child is only requested from
	 * a present list.
	 */
	static @Nullable String resolveFocusKey(
		@Nullable GuiEventListener focused,
		@Nullable GuiEventListener list,
		@Nullable Supplier<@Nullable AbstractWidget> listFocusedWidget,
		Map<String, AbstractWidget> keyedWidgets
	) {
		@Nullable GuiEventListener resolved = focused;
		if (list != null && resolved == list) {
			resolved = java.util.Objects.requireNonNull(listFocusedWidget).get();
		}
		for (var entry : keyedWidgets.entrySet()) {
			if (entry.getValue() == resolved || entry.getValue().isFocused()) {
				return entry.getKey();
			}
		}
		return null;
	}

	private void restoreCurrentViewState() {
		this.settingsList.setClampedScrollAmount(navigation.scrollAmount());
		final @Nullable AbstractWidget target = this.keyedWidgets.get(navigation.focusKey());
		if (target == null || !this.canRestoreFocus(target)) {
			return;
		}
		if (this.getFocused() == this.settingsList && this.settingsList.focusedWidget() == target) {
			return;
		}
		this.clearFocus();
		this.settingsList.focusWidget(target);
		this.setFocused(this.settingsList);
		// ContainerObjectSelectionList may scroll while it restores a child focus;
		// the saved viewport is authoritative for a page revisit.
		this.settingsList.setClampedScrollAmount(navigation.scrollAmount());
	}

	@Override
	protected void setInitialFocus() {
		if (navigation.focusKey() != null) {
			this.restoreCurrentViewState();
			return;
		}
		if (navigation.isOverview() && this.scopeTabBar != null) {
			this.setInitialFocus(this.scopeTabBar);
		} else if (this.settingsList != null && this.settingsList.hasUsableViewport()) {
			this.setInitialFocus(this.settingsList);
		}
	}

	private void focusFirstInvalidServerField(int invalidMask) {
		final @Nullable AbstractWidget target;
		if ((invalidMask & ServerConfigUpdate.MS_TO_REGENERATE) != 0) {
			target = this.serverMsToRegenerateField;
		} else if ((invalidMask & ServerConfigUpdate.RATE_LIMIT) != 0) {
			target = this.serverRateLimitField;
		} else if ((invalidMask & ServerConfigUpdate.SYNC_DURATION) != 0) {
			target = this.serverSyncDurationField;
		} else {
			final @Nullable Setting invalid = SettingsCategoryCatalog.firstInvalidInventorySetting(invalidMask);
			target = invalid == null ? null : this.keyedWidgets.get(invalid.id());
		}
		if (target != null) {
			this.clearFocus();
			this.settingsList.focusWidget(target, true);
			this.setFocused(this.settingsList);
		}
	}

	private void routeToInvalidServerDraftAfterInput(int invalidMask) {
		this.inputActions.runAfterDispatch(() -> {
			navigation.routeToInvalidServerDraft(invalidMask);
			this.rebuildPage(false);
			this.focusFirstInvalidServerField(invalidMask);
		});
	}

	private void flushOptionWidgets() {
		// Vanilla sliders can still have a delayed value to apply. Do not flush
		// a tree that belongs to the config the handler has already replaced.
		if (this.settingsList != null && this.config == this.clientConfigSupplier.get()) {
			this.settingsList.applyUnsavedChanges();
		}
	}

	private boolean saveClientSettings() {
		this.flushOptionWidgets();
		final boolean saved = this.saveClientConfig();
		// A guarded save can reload changed disk state yet still fail this attempt.
		this.refreshClientConfig();
		return saved;
	}

	boolean saveClientConfig() {
		return ClientConfig.HANDLER.saveSafely();
	}

	private void leaveSettingsScreen() {
		// OptionsSubScreen.onClose would flush the list again even after a
		// failed save. Switching directly also handles a null parent.
		if (this.minecraft != null) this.minecraft.setScreen(this.parent);
	}

	private void openSaveFailureConfirmation() {
		final var text = LanguageUtils.settings("save_failed");
		this.showConfirmation(new ConfirmationDecision(() -> this.parent, this.serverSettings::resetForDisconnect),
			text.path("title").get(), text.path("message").get(),
			text.path("exit").get(), text.path("continue").get(), true);
	}

	private void openClientConfig() {
		if (this.minecraft == null) {
			return;
		}
		this.saveCurrentViewState();
		this.inputActions.runAfterDispatch(this::performOpenClientConfig);
	}

	private void performOpenClientConfig() {
		if (this.minecraft == null || !this.saveClientSettings() || !this.commitServerSettings()) {
			return;
		}

		this.leaveSettingsScreen();
		this.openClientConfigFile();
	}

	void openClientConfigFile() {
		try {
			Util.getPlatform().openFile(ClientConfig.HANDLER.getConfigPath().toFile());
		} catch (Exception | LinkageError failure) {
			Diagnostics.client().atNormal().report(Level.WARN, "settings/open-client-config",
				"open-file-unavailable",
				"The client could not open the client configuration file with the system file browser.",
				() -> "path=" + ClientConfig.HANDLER.getConfigPath(), failure);
		}
	}

	private void requestServerSettingsIfNeeded() {
		if (this.navigation.current() == Page.SERVER_PRESENTATION
			|| !this.hasLiveServerConnection()
			|| this.serverSettings.accessDenied()
			|| this.serverSettings.loaded()
			|| this.serverSettings.loading()) {
			return;
		}

		final long requestId = this.serverSettings.beginSessionIfNeeded();
		if (requestId != NO_REQUEST) {
			this.serverValidationMessage = null;
			this.sendServerConfigRequest(new ServerConfigRequestC2SPacket(requestId));
		}
	}

	void sendServerConfigRequest(ServerConfigRequestC2SPacket packet) {
		IPlatformNetworkService.INSTANCE.sendToServer(packet);
	}

	private void updatePermissionState(boolean rebuild) {
		final boolean permission = this.hasLiveServerConnection()
			&& this.minecraft.player.hasPermissions(3);
		if (permission == this.serverSettings.clientPermission()) {
			return;
		}

		this.invalidateDropdown();
		final boolean wasDenied = this.serverSettings.accessDenied();
		this.serverSettings.setClientPermission(permission);
		this.serverValidationMessage = null;
		this.refreshChannelPlaceholder();
		// A retained safe snapshot keeps the current server leaf open as a
		// read-only page with disabled values; only a lost view forces the
		// server scope overview.
		this.saveCurrentViewState();
		final boolean forcedToOverview = this.navigation.onServerViewAccessLost(
			this.serverSettings.canView(),
			this.isPresentationPolicyKnown());
		if (permission && navigation.scope() == Scope.SERVER
			&& navigation.current() != Page.SERVER_PRESENTATION) {
			if (wasDenied) {
				this.serverRequestDeferred = true;
			} else {
				this.requestServerSettingsIfNeeded();
			}
		}
		if (rebuild && navigation.scope() == Scope.SERVER) {
			this.rebuildPage(!forcedToOverview);
		}
	}

	public void onServerConfigSnapshot(long requestId, ServerConfigSnapshot snapshot) {
		if (!this.serverSettings.applySnapshot(requestId, snapshot)) {
			return;
		}
		this.serverValidationMessage = null;
		this.refreshChannelPlaceholder();
		// A read-only or denied snapshot keeps the leaf page open and renders
		// its retained values without editable widgets.
		if (navigation.scope() == Scope.SERVER && navigation.current() != Page.SERVER_PRESENTATION) {
			this.rebuildPage(true);
		}
	}

	public void onServerDisconnected() {
		this.invalidateDropdown();
		this.serverSettings.resetForDisconnect();
		this.serverValidationMessage = null;
		this.refreshChannelPlaceholder();
		this.presentationPendingQuickAction = null;
		this.presentationPendingOperation = null;
		this.presentationQuickFeedback.clear();
		this.presentationWhitelistFeedback.clear();
		this.presentationPendingTargetType = null;
		this.presentationDrafts.resetSubmission();
		this.presentationDrafts.clearAllFeedback();
		this.saveCurrentViewState();
		final boolean forcedToOverview = this.navigation.onServerViewAccessLost(false, false);
		if (navigation.scope() == Scope.SERVER) {
			this.rebuildPage(!forcedToOverview);
		}
	}

	private boolean commitServerSettings() {
		if (!this.hasLiveServerConnection()) {
			this.serverSettings.resetForDisconnect();
			this.serverValidationMessage = null;
			return true;
		}
		if (!this.serverSettings.dirty()) {
			return true;
		}

		final int invalidMask = this.serverSettings.invalidFieldMask();
		if (invalidMask != 0) {
			this.serverValidationMessage = LanguageUtils.settings("server_settings.validation").get();
			this.routeToInvalidServerDraftAfterInput(invalidMask);
			return false;
		}

		final var update = this.serverSettings.updatePlan();
		if (update.isEmpty()) {
			return true;
		}
		if (!this.hasLiveServerConnection()) {
			this.serverSettings.resetForDisconnect();
			this.serverValidationMessage = null;
			return true;
		}

		final var values = update.orElseThrow();
		this.serverSettings.markClean();
		this.sendServerConfigUpdate(new ServerConfigUpdateC2SPacket(values));
		return true;
	}

	void sendServerConfigUpdate(ServerConfigUpdateC2SPacket packet) {
		IPlatformNetworkService.INSTANCE.sendToServer(packet);
	}

	boolean hasLiveServerConnection() {
		return this.minecraft != null
			&& this.minecraft.level != null
			&& this.minecraft.player != null
			&& this.minecraft.getConnection() != null;
	}

	private void openResetConfirmation() {
		if (this.minecraft == null) {
			return;
		}
		this.saveCurrentViewState();
		this.inputActions.runAfterDispatch(this::performOpenResetConfirmation);
	}

	private void performOpenResetConfirmation() {
		if (this.minecraft == null) {
			return;
		}

		final MutableComponent message = LanguageUtils.settings("reset_all").path("message").get();
		if (this.serverSettings.dirty()) {
			message.append(" ").append(
				LanguageUtils.settings("reset_all").path("server_draft_warning").get().withStyle(ChatFormatting.YELLOW));
		}
		this.showConfirmation(
			new ConfirmationDecision(this::prepareResetScreen, null),
			LanguageUtils.settings("reset_all").path("title").get(),
			message, CommonComponents.GUI_YES, CommonComponents.GUI_NO, false);
	}

	private void showConfirmation(ConfirmationDecision decision, Component title, Component message,
		Component confirm, Component cancel, boolean preferCancel) {
		if (this.minecraft == null || this.minecraft.screen != this) return;
		final var dialog = new SettingsConfirmation(decision,
			title, message, confirm, cancel, preferCancel, this.escapeAwaitingRelease);
		this.confirmation = dialog;
		this.minecraft.setScreen(dialog);
		if (this.confirmation == dialog && this.minecraft.screen != dialog) {
			// Loaders can veto or substitute the screen before invoking removed().
			dialog.decision.dialog = null;
			this.confirmation = null;
			if (this.minecraft.screen != this) this.stopListening();
		}
	}

	private void resumeAfterConfirmation(boolean escapeStillHeld) {
		// A mouse selection can return while the opening Escape is still held,
		// just as a new Escape in the dialog can return before its own release.
		this.escapeAwaitingRelease = escapeStillHeld;
		this.minecraft.setScreen(this);
		if (this.minecraft.screen != this) this.escapeAwaitingRelease = false;
	}

	@NotNullByDefault
	private final class ConfirmationDecision implements BooleanConsumer {
		private final Supplier<@Nullable Screen> prepareDestination;
		private final @Nullable Runnable afterConfirmedLeave;
		private @Nullable SettingsConfirmation dialog;
		private @Nullable Screen destination;
		private boolean destinationPrepared;

		private ConfirmationDecision(Supplier<@Nullable Screen> prepareDestination, @Nullable Runnable afterConfirmedLeave) {
			this.prepareDestination = prepareDestination;
			this.afterConfirmedLeave = afterConfirmedLeave;
		}

		@Override
		public void accept(boolean confirmed) {
			final @Nullable SettingsConfirmation owner = this.dialog;
			if (owner == null || !this.isCurrent(owner)) return;
			// Consume the exact dialog's decision before any screen-change hook can reenter.
			this.dialog = null;
			try {
				if (confirmed) this.navigateConfirmed(owner);
				else SettingsScreen.this.resumeAfterConfirmation(owner.escapeAwaitingRelease);
			} finally {
				// A loader may veto navigation without removing the active dialog. Only
				// that same dialog can take another decision, after this attempt unwinds.
				if (this.isCurrent(owner)) this.dialog = owner;
			}
		}

		private void navigateConfirmed(SettingsConfirmation owner) {
			if (!this.destinationPrepared) {
				// Reset can change the config while preparing a new screen. A vetoed
				// transition may retry navigation, never that side effect.
				this.destination = this.prepareDestination.get();
				this.destinationPrepared = true;
			}
			if (!this.isCurrent(owner)) return;
			SettingsScreen.this.minecraft.setScreen(this.destination);
			final @Nullable Screen active = SettingsScreen.this.minecraft.screen;
			if (this.afterConfirmedLeave != null && SettingsScreen.this.confirmation == null
				&& active != owner && active != SettingsScreen.this) {
				this.afterConfirmedLeave.run();
			}
		}

		private boolean isCurrent(SettingsConfirmation owner) {
			return SettingsScreen.this.confirmation == owner && SettingsScreen.this.minecraft.screen == owner;
		}
	}

	@NotNullByDefault
	private final class SettingsConfirmation extends ConfirmScreen {
		private final ConfirmationDecision decision;
		private final boolean preferCancel;
		private boolean escapeAwaitingRelease;

		private SettingsConfirmation(ConfirmationDecision decision, Component title, Component message,
			Component confirm, Component cancel, boolean preferCancel, boolean escapeStillHeld) {
			super(decision, title, message, confirm, cancel);
			this.decision = decision;
			this.decision.dialog = this;
			this.preferCancel = preferCancel;
			this.escapeAwaitingRelease = escapeStillHeld;
		}

		@Override
		public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
			if (keyCode == GLFW_KEY_ESCAPE) {
				// Native keyPressed is also delivered for GLFW repeat events.
				if (this.escapeAwaitingRelease) return true;
				this.escapeAwaitingRelease = true;
			}
			return super.keyPressed(keyCode, scanCode, modifiers);
		}

		@Override
		public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
			if (keyCode == GLFW_KEY_ESCAPE) this.escapeAwaitingRelease = false;
			return super.keyReleased(keyCode, scanCode, modifiers);
		}

		@Override
		protected void setInitialFocus() {
			if (!this.preferCancel || !this.minecraft.getLastInputType().isKeyboard()) {
				super.setInitialFocus();
				return;
			}
			// Do not let a repeated activation key immediately select Exit Without Saving.
			for (GuiEventListener child : this.children()) {
				if (child instanceof Button button && button.getMessage() == this.noButton) {
					this.setInitialFocus(button);
					return;
				}
			}
		}

		@Override
		public void removed() {
			this.decision.dialog = null;
			this.escapeAwaitingRelease = false;
			if (SettingsScreen.this.confirmation == this) {
				// End the session on external replacement too; added() reattaches on return.
				SettingsScreen.this.confirmation = null;
				SettingsScreen.this.stopListening();
			}
		}
	}

	/** Confirmed reset recreates the screen session and discards the old server draft. */
	private SettingsScreen prepareResetScreen() {
		this.resetClientConfig();
		return new SettingsScreen(this.parent);
	}

	void resetClientConfig() {
		ClientConfig.HANDLER.resetToDefaults();
	}

	private SettingsScreenLayout getScreenLayout() {
		return SettingsScreenLayout.calculate(
			this.width,
			this.height,
			this.layout.getHeaderHeight(),
			this.layout.getFooterHeight());
	}

	private ChannelPlaceholder.Kind resolveChannelPlaceholderKind() {
		final boolean hasTeam = Game != null && TeamContextHandler.getSelfContext() != TeamContext.NONE;
		return ChannelPlaceholder.resolve(
			this.serverSettings.authoritativeDefaultChannelMode(),
			this.hasLiveServerConnection(),
			hasTeam);
	}

	private static MutableComponent channelPlaceholderText(ChannelPlaceholder.Kind kind) {
		final MutableComponent placeholder = switch (kind) {
			case GLOBAL -> LanguageUtils.of("value", "global").get();
			case TEAM_SYNCED -> LanguageUtils.settings("channel").path("placeholder")
				.get(LanguageUtils.of("value", TeamContext.VANILLA_TEAM.toString()).get());
			case NONE -> Component.empty();
		};
		return placeholder.withStyle(ChatFormatting.ITALIC).withStyle(ChatFormatting.DARK_GRAY);
	}

	/**
	 * Refreshes the existing hint only when the resolved audience kind changes.
	 * The field identity, draft text and caret are never replaced here.
	 */
	private void refreshChannelPlaceholder() {
		if (this.channelTextField == null) {
			return;
		}
		final ChannelPlaceholder.Kind kind = this.resolveChannelPlaceholderKind();
		if (kind == this.lastChannelPlaceholderKind) {
			return;
		}
		this.lastChannelPlaceholderKind = kind;
		this.channelTextField.setHint(channelPlaceholderText(kind));
	}

	private OptionInstance<Integer> getPingVolumeOption() {
		final var text = LanguageUtils.settings("ping_volume");
		return OptionUtils.ofInt(text.getKey(), 0, 100, 1,
			value -> value == 0
				? text.get(CommonComponents.OPTION_OFF)
				: text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			() -> text.path("tooltip").get(),
			config::getPingVolume,
			config::setPingVolume);
	}

	private OptionInstance<Integer> getPingDistanceOption() {
		final var text = LanguageUtils.settings("ping_distance");
		return OptionUtils.ofInt(text.getKey(), 0, MAX_PING_DISTANCE, 16,
			value -> text.get(LanguageUtils.UNIT_METERS.get(value)),
			() -> text.path("tooltip").get(),
			config::getPingDistance,
			config::setPingDistance);
	}

	private OptionInstance<Integer> getMarkerDisplayDurationOption() {
		final var text = LanguageUtils.settings("marker_display_duration");
		return OptionUtils.ofInt(text.getKey(),
			FOLLOW_SERVER_MARKER_DISPLAY_DURATION,
			MAX_MARKER_DISPLAY_DURATION,
			MARKER_DISPLAY_DURATION_STEP,
			value -> value == FOLLOW_SERVER_MARKER_DISPLAY_DURATION
				? text.get(LanguageUtils.of("value", "follow_server").get())
				: text.get(LanguageUtils.UNIT_SECONDS.get(value)),
			() -> text.path("tooltip").get(),
			config::getEffectiveMarkerDisplayDuration,
			config::setMarkerDisplayDuration);
	}

	private @NotNull OptionInstance<@NotNull Boolean> getShowEasterEggsOption() {
		final @NotNull LanguageUtils text = LanguageUtils.settings(Setting.SHOW_EASTER_EGGS.id());
		final @NotNull ClientConfig pageConfig = this.config;
		return OptionUtils.ofBool(text.getKey(),
			pageConfig::isShowEasterEggs,
			pageConfig::setShowEasterEggs,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Boolean> getItemIconsVisibleOption() {
		final var text = LanguageUtils.settings("item_icon_visible");
		final ClientConfig pageConfig = this.config;
		return OptionUtils.ofBool(text.getKey(),
			pageConfig::isItemIconVisible,
			enabled -> {
				pageConfig.setItemIconVisible(enabled);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			},
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Boolean> getItemIconBackplateVisibleOption() {
		final var text = LanguageUtils.settings("item_icon_backplate_visible");
		return OptionUtils.ofBool(text.getKey(),
			config::isItemIconBackplateVisible, config::setItemIconBackplateVisible,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Boolean> getMarkerNameColorEnabledOption() {
		final var text = LanguageUtils.settings("marker_name_color_enabled");
		final ClientConfig pageConfig = this.config;
		return OptionUtils.ofBool(text.getKey(),
			pageConfig::isMarkerNameColorEnabled,
			enabled -> {
				pageConfig.setMarkerNameColorEnabled(enabled);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			},
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Boolean> getMarkerContentColorEnabledOption() {
		final var text = LanguageUtils.settings("marker_content_color_enabled");
		return OptionUtils.ofBool(text.getKey(),
			config::isMarkerContentColorEnabled, config::setMarkerContentColorEnabled,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Boolean> getPreserveColoredTargetNamesOption() {
		final var text = LanguageUtils.settings("preserve_colored_target_names");
		return OptionUtils.ofBool(text.getKey(),
			config::isPreserveColoredTargetNames, config::setPreserveColoredTargetNames,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Integer> getMaxTargetInfoLinesOption() {
		final var text = LanguageUtils.settings("max_target_info_lines");
		return OptionUtils.ofInt(text.getKey(),
			MIN_TARGET_INFO_LINES,
			MAX_TARGET_INFO_LINES,
			TARGET_INFO_LINES_STEP,
			value -> text.get(value == 0
				? LanguageUtils.VALUE_HIDDEN
				: Component.literal(Integer.toString(value))),
			() -> text.path("tooltip").get(),
			config::getMaxTargetInfoLines,
			config::setMaxTargetInfoLines);
	}

	private OptionInstance<Boolean> getMarkTransparentBlocksOption() {
		return OptionUtils.ofBool(LanguageUtils.settings("mark_transparent_blocks").getKey(),
			config::isMarkTransparentBlocks, config::setMarkTransparentBlocks,
			() -> LanguageUtils.settings("mark_transparent_blocks.tooltip").get());
	}

	private OptionInstance<Boolean> getMarkBlacklistedTargetsOption() {
		return OptionUtils.ofBool(LanguageUtils.settings("mark_blacklisted_targets").getKey(),
			config::isMarkBlacklistedTargets, config::setMarkBlacklistedTargets,
			() -> LanguageUtils.settings("mark_blacklisted_targets.tooltip").get());
	}

	private OptionInstance<Boolean> getMarkFluidsOption() {
		return OptionUtils.ofBool(LanguageUtils.settings("mark_fluids").getKey(),
			config::isMarkFluids, config::setMarkFluids,
			() -> LanguageUtils.settings("mark_fluids.tooltip").get());
	}

	@NotNull SettingsChoice<@NotNull DirectionIndicatorPosition> getDirectionIndicatorPositionOption() {
		final var text = LanguageUtils.settings(Setting.DIRECTION_INDICATOR_POSITION.id());
		final ClientConfig pageConfig = this.config;
		return OptionUtils.ofEnum(text.getKey(), DirectionIndicatorPosition.class,
			position -> LanguageUtils.of("value", Setting.DIRECTION_INDICATOR_POSITION.id(), position.toString()).get(),
			position -> text.path(position.toString(), "tooltip").get(),
			pageConfig::getDirectionIndicatorPosition,
			position -> {
				pageConfig.setDirectionIndicatorPosition(position);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			});
	}

	@NotNull SettingsChoice<@NotNull PlayerInfoMode> getPlayerInfoModeOption() {
		final var text = LanguageUtils.settings("player_info_mode");
		return OptionUtils.ofEnum(
			text.getKey(),
			PlayerInfoMode.class,
			mode -> LanguageUtils.of("value", mode.toString()).get(),
			mode -> {
				if (mode != PlayerInfoMode.HOLD) {
					return text.path(mode.toString(), "tooltip").get();
				}
				final var keyPlayerListTitle = Component.translatable(Game.options.keyPlayerList.getName());
				final var keyPlayerListName = Game.options.keyPlayerList.getTranslatedKeyMessage();
				return LanguageUtils.settings("player_info_mode").path("hold", "tooltip")
					.get(keyPlayerListTitle, keyPlayerListName);
			},
			config::getPlayerInfoMode,
			config::setPlayerInfoMode);
	}

	@NotNull SettingsChoice<@NotNull TeamColorMode> getTeamColorModeOption() {
		final var text = LanguageUtils.settings("team_color_mode");
		return OptionUtils.ofEnum(
			text.getKey(),
			TeamColorMode.class,
			mode -> LanguageUtils.of("value", mode.toString()).get(),
			mode -> text.path(mode.toString(), "tooltip").get(),
			config::getTeamColorMode,
			config::setTeamColorMode);
	}

	private OptionInstance<Integer> getConfigurationNoticeSizeOption() {
		final var text = LanguageUtils.settings("configuration_notice_size");
		return OptionUtils.ofInt(text.getKey(),
			MIN_CONFIGURATION_NOTICE_SIZE,
			MAX_CONFIGURATION_NOTICE_SIZE,
			CONFIGURATION_NOTICE_SIZE_STEP,
			value -> text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			() -> text.path("tooltip").get(),
			config::getConfigurationNoticeSize,
			config::setConfigurationNoticeSize);
	}

	private OptionInstance<Integer> getWheelHoldMillisOption() {
		final var text = LanguageUtils.settings("wheel_hold_millis");
		return OptionUtils.ofInt(text.getKey(),
			MIN_WHEEL_HOLD_MILLIS,
			MAX_WHEEL_HOLD_MILLIS,
			WHEEL_HOLD_MILLIS_STEP,
			value -> text.get(LanguageUtils.UNIT_MILLISECONDS.get(value)),
			() -> text.path("tooltip").get(),
			config::getWheelHoldMillis,
			config::setWheelHoldMillis);
	}

	private OptionInstance<Boolean> getLongPressCompatibilityModeOption() {
		final var text = LanguageUtils.settings("long_press_compatibility_mode");
		final ClientConfig pageConfig = this.config;
		return OptionUtils.ofBool(text.getKey(),
			pageConfig::isLongPressCompatibilityMode,
			enabled -> {
				pageConfig.setLongPressCompatibilityMode(enabled);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			},
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Integer> getLongPressCompatibilitySliceMillisOption() {
		final var text = LanguageUtils.settings("long_press_compatibility_slice_millis");
		return OptionUtils.ofInt(text.getKey(),
			MIN_LONG_PRESS_COMPATIBILITY_SLICE_MILLIS,
			effectiveLongPressCompatibilitySliceMaxMillis(config.getWheelHoldMillis()),
			LONG_PRESS_COMPATIBILITY_SLICE_MILLIS_STEP,
			value -> text.get(LanguageUtils.UNIT_MILLISECONDS.get(value)),
			() -> text.path("tooltip").get(),
			config::getLongPressCompatibilitySliceMillis,
			config::setLongPressCompatibilitySliceMillis);
	}

	private OptionInstance<Integer> getSpatialRootDistanceOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		return this.spatialDistanceOption("root_distance", selector.minRootDistance(), MAX_ROOT_DISTANCE, ROOT_DISTANCE_STEP,
			selector::getRootDistance, selector::setRootDistance);
	}

	private OptionInstance<java.math.BigDecimal> getSpatialSubmenuRadiusScaleOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("submenu_radius_scale");
		return OptionUtils.ofDecimal(text.getKey(), MIN_SUBMENU_RADIUS_SCALE, MAX_SUBMENU_RADIUS_SCALE, SUBMENU_RADIUS_SCALE_STEP,
			value -> text.get(LanguageUtils.UNIT_MULTIPLIER.get(OptionUtils.formatDecimal(value))),
			() -> text.path("tooltip").get(), selector::getSubmenuRadiusScale, selector::setSubmenuRadiusScale);
	}

	private OptionInstance<BigDecimal> getSpatialInventoryMaxWidthFractionOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("inventory_max_width_fraction");
		return OptionUtils.ofDecimal(text.getKey(), MIN_INVENTORY_MAX_WIDTH_FRACTION, MAX_INVENTORY_MAX_WIDTH_FRACTION,
			INVENTORY_MAX_WIDTH_FRACTION_STEP,
			value -> text.get(LanguageUtils.UNIT_MULTIPLIER.get(OptionUtils.formatDecimal(value))),
			() -> text.path("tooltip").get(), selector::getInventoryMaxWidthFraction, selector::setInventoryMaxWidthFraction);
	}

	private OptionInstance<BigDecimal> getSpatialInventoryMaxHeightFractionOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("inventory_max_height_fraction");
		return OptionUtils.ofDecimal(text.getKey(), MIN_INVENTORY_MAX_HEIGHT_FRACTION, MAX_INVENTORY_MAX_HEIGHT_FRACTION,
			INVENTORY_MAX_HEIGHT_FRACTION_STEP,
			value -> text.get(LanguageUtils.UNIT_MULTIPLIER.get(OptionUtils.formatDecimal(value))),
			() -> text.path("tooltip").get(), selector::getInventoryMaxHeightFraction, selector::setInventoryMaxHeightFraction);
	}

	private OptionInstance<Boolean> getGestureSkipHoldEnabledOption() {
		final var text = LanguageUtils.settings("spatial_selector").path("gesture_skip_hold_enabled");
		return OptionUtils.ofBool(text.getKey(), config::isGestureSkipHoldEnabled, config::setGestureSkipHoldEnabled,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Integer> getGestureSkipHoldMillisOption() {
		var selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("gesture_skip_hold_millis");
		return OptionUtils.ofInt(text.getKey(), MIN_GESTURE_SKIP_HOLD_MILLIS, MAX_GESTURE_SKIP_HOLD_MILLIS,
			GESTURE_SKIP_HOLD_MILLIS_STEP, value -> text.get(LanguageUtils.UNIT_MILLISECONDS.get(value)),
			() -> text.path("tooltip").get(), selector::getGestureSkipHoldMillis, selector::setGestureSkipHoldMillis);
	}

	private OptionInstance<Integer> spatialDistanceOption(String key, int min, int max, int step,
		Supplier<Integer> getter, Consumer<Integer> setter) {
		final var text = LanguageUtils.settings("spatial_selector").path(key);
		return OptionUtils.ofInt(text.getKey(), min, max, step,
			value -> text.get(LanguageUtils.UNIT_PIXELS.get(value)),
			() -> text.path("tooltip").get(), getter, setter);
	}

	/** The handle rests on the nearest stop. The label shows the exact value until the player changes stops. */
	private @NotNull OptionInstance<@NotNull Integer> spatialScaleOption(
		@NotNull LanguageUtils text,
		int lastIndex,
		@NotNull IntFunction<@NotNull BigDecimal> valueAt,
		@NotNull ToIntFunction<@NotNull BigDecimal> nearestIndex,
		@NotNull Function<@NotNull BigDecimal, @NotNull MutableComponent> formatter,
		@NotNull Supplier<@NotNull BigDecimal> getter,
		@NotNull Consumer<@NotNull BigDecimal> setter
	) {
		return OptionUtils.ofInt(text.getKey(), 0, lastIndex, 1,
			ignored -> formatter.apply(getter.get()),
			() -> text.path("tooltip").get(),
			() -> nearestIndex.applyAsInt(getter.get()),
			index -> {
				if (nearestIndex.applyAsInt(getter.get()) != index) {
					setter.accept(valueAt.apply(index));
				}
			});
	}

	private @NotNull OptionInstance<@NotNull Integer> spatialMultiplierScaleOption(
		@NotNull String key,
		@NotNull Supplier<@NotNull BigDecimal> getter,
		@NotNull Consumer<@NotNull BigDecimal> setter
	) {
		final @NotNull LanguageUtils text = LanguageUtils.settings("spatial_selector").path(key);
		return this.spatialScaleOption(text, VirtualPointerSensitivityScale.LAST_INDEX,
			VirtualPointerSensitivityScale::valueAt, VirtualPointerSensitivityScale::nearestIndex,
			value -> text.get(LanguageUtils.UNIT_MULTIPLIER.get(OptionUtils.formatDecimal(value))), getter, setter);
	}

	private @NotNull OptionInstance<@NotNull Integer> getSpatialVirtualPointerSensitivityOption() {
		final @NotNull SpatialSelectorSettings selector = Objects.requireNonNull(config.getSpatialSelector());
		return this.spatialMultiplierScaleOption("virtual_pointer_sensitivity",
			selector::getVirtualPointerSensitivity, selector::setVirtualPointerSensitivity);
	}

	private @NotNull OptionInstance<@NotNull Integer> getSpatialInventoryEdgeScrollRateOption() {
		final @NotNull SpatialSelectorSettings selector = Objects.requireNonNull(config.getSpatialSelector());
		return this.spatialMultiplierScaleOption("inventory_edge_scroll_rate",
			selector::getInventoryEdgeScrollRate, selector::setInventoryEdgeScrollRate);
	}

	private @NotNull OptionInstance<@NotNull Integer> getSpatialInventoryWheelSensitivityOption() {
		final @NotNull SpatialSelectorSettings selector = Objects.requireNonNull(config.getSpatialSelector());
		return this.spatialMultiplierScaleOption("inventory_wheel_sensitivity",
			selector::getInventoryWheelSensitivity, selector::setInventoryWheelSensitivity);
	}

	private @NotNull OptionInstance<@NotNull Integer> getSpatialInventoryWheelAccelerationOption() {
		final @NotNull SpatialSelectorSettings selector = Objects.requireNonNull(config.getSpatialSelector());
		final @NotNull LanguageUtils text = LanguageUtils.settings("spatial_selector").path("inventory_wheel_acceleration");
		return this.spatialScaleOption(text, InventoryWheelAccelerationScale.LAST_INDEX,
			InventoryWheelAccelerationScale::valueAt, InventoryWheelAccelerationScale::nearestIndex,
			value -> OptionUtils.decimalSettingLabel(text.getKey(), value, LanguageUtils.VALUE_OFF,
				LanguageUtils.UNIT_PERCENT.getKey()),
			selector::getInventoryWheelAcceleration, selector::setInventoryWheelAcceleration);
	}

	private void addSpatialThresholdPair(Setting deadzoneSetting, Setting strokeSetting) {
		final SpatialSelectorSettings selector = this.config.getSpatialSelector();
		final var deadzone = new SpatialDeadzoneSlider(Game.options, selector);
		final var stroke = this.spatialDistanceOption("stroke", MIN_STROKE, MAX_STROKE, STROKE_STEP,
			selector::getStroke, value -> {
				selector.setStroke(value);
				deadzone.refreshFromModel();
			}).createButton(Game.options, 0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH);
		this.addPair(deadzoneSetting.id(), deadzone, strokeSetting.id(), stroke);
	}

	@NotNullByDefault
	private static final class SpatialDeadzoneSlider extends AbstractOptionSliderButton {
		private static final LanguageUtils TEXT = LanguageUtils.settings("spatial_selector").path("deadzone");
		private final SpatialSelectorSettings settings;

		private SpatialDeadzoneSlider(Options options, SpatialSelectorSettings settings) {
			super(options, 0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT, 0.0);
			this.settings = settings;
			this.setTooltip(Tooltip.create(TEXT.path("tooltip").get()));
			this.refreshFromModel();
		}

		private OptionInstance.IntRange range() {
			return new OptionInstance.IntRange(MIN_DEADZONE, this.settings.maxDeadzone());
		}

		private void refreshFromModel() {
			// The dependency edit has already clamped the model. Project it without dispatching another edit.
			this.value = this.range().toSliderValue(this.settings.getDeadzone());
			this.updateMessage();
		}

		@Override
		protected void updateMessage() {
			this.setMessage(TEXT.get(LanguageUtils.UNIT_PIXELS.get(this.settings.getDeadzone())));
		}

		@Override
		protected void applyValue() {
			final int selected = this.range().fromSliderValue(this.value);
			if (selected != this.settings.getDeadzone()) {
				this.settings.setDeadzone(selected);
				this.options.save();
			}
		}
	}

	/** The handle uses the nearest stop; the label keeps the exact duration until the player changes stops. */
	private OptionInstance<Integer> getSpatialDwellOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("dwell_millis");
		return OptionUtils.ofInt(text.getKey(), 0, EntryDwellScale.LAST_INDEX, 1,
			ignored -> spatialDwellValue(text, selector.getDwellMillis()),
			() -> text.path("tooltip").get(),
			() -> EntryDwellScale.nearestIndex(selector.getDwellMillis()),
			index -> {
				if (EntryDwellScale.nearestIndex(selector.getDwellMillis()) != index) {
					selector.setDwellMillis(EntryDwellScale.valueAt(index));
				}
			});
	}

	private static MutableComponent spatialDwellValue(LanguageUtils text, int millis) {
		if (millis < 1000) {
			return text.get(LanguageUtils.UNIT_MILLISECONDS.get(millis));
		}
		return text.get(LanguageUtils.UNIT_SECONDS.get(
			OptionUtils.formatDecimal(BigDecimal.valueOf(millis, 3))));
	}

	private OptionInstance<Boolean> getSpatialGestureAwarenessEnabledOption() {
		final SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("gesture_awareness_enabled");
		return OptionUtils.ofBool(text.getKey(),
			selector::isGestureAwarenessEnabled,
			enabled -> {
				selector.setGestureAwarenessEnabled(enabled);
				// The return switch exists only while gesture awareness is on; refresh the
				// page without touching the stored return preference.
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			},
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Boolean> getSpatialBackGestureAwarenessDisabledOption() {
		final SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("back_gesture_awareness_disabled");
		return OptionUtils.ofBool(text.getKey(),
			selector::isBackGestureAwarenessDisabled,
			selector::setBackGestureAwarenessDisabled,
			() -> text.path("tooltip").get());
	}

	/**
	 * The handle uses the nearest stop; the label keeps the exact stored duration
	 * and the follow choice stays its own leftmost stop. Opening, rebuilding or
	 * saving without another stop selected never rewrites the stored value.
	 */
	private OptionInstance<Integer> getSpatialHoverMillisOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("hover_millis");
		return OptionUtils.ofInt(text.getKey(), 0, HoverDwellScale.LAST_INDEX, 1,
			ignored -> spatialHoverMillisValue(text, selector.getHoverMillis()),
			() -> text.path("tooltip").get(),
			() -> HoverDwellScale.nearestIndex(selector.getHoverMillis()),
			index -> {
				if (HoverDwellScale.nearestIndex(selector.getHoverMillis()) != index) {
					selector.setHoverMillis(HoverDwellScale.valueAt(index));
				}
			});
	}

	private static MutableComponent spatialHoverMillisValue(LanguageUtils text, int millis) {
		if (millis == SpatialSelectorSettings.FOLLOW_ENTRY_DWELL_MILLIS) {
			return text.get(LanguageUtils.of("value", "follow_entry_dwell").get());
		}
		return spatialDwellValue(text, millis);
	}

	private OptionInstance<Boolean> getSpatialContentIntentEnabledOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("content_intent_enabled");
		return OptionUtils.ofBool(text.getKey(), selector::isContentIntentEnabled, selector::setContentIntentEnabled,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Integer> getPreciseCapturePeriodTicksOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("precise_capture_period_ticks");
		return OptionUtils.ofInt(text.getKey(),
			MIN_PRECISE_CAPTURE_PERIOD_TICKS,
			MAX_PRECISE_CAPTURE_PERIOD_TICKS,
			PRECISE_CAPTURE_PERIOD_TICKS_STEP,
			value -> text.get(LanguageUtils.UNIT_TICKS.get(value)),
			() -> text.path("tooltip").get(),
			selector::getPreciseCapturePeriodTicks,
			selector::setPreciseCapturePeriodTicks);
	}

	private OptionInstance<Boolean> getSpatialShowTrailOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("show_trail");
		return OptionUtils.ofBool(text.getKey(), selector::isShowTrail, selector::setShowTrail,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Integer> getSpatialTrailLengthOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("trail_length");
		return OptionUtils.ofInt(text.getKey(), MIN_TRAIL_LENGTH, MAX_TRAIL_LENGTH, TRAIL_LENGTH_STEP,
			value -> text.get(LanguageUtils.UNIT_POINTS.get(value)),
			() -> text.path("tooltip").get(),
			selector::getTrailLength,
			selector::setTrailLength);
	}

	private OptionInstance<Integer> getSpatialTrailOpacityOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("trail_opacity");
		return OptionUtils.ofInt(text.getKey(), MIN_TRAIL_OPACITY, MAX_TRAIL_OPACITY, TRAIL_OPACITY_STEP,
			value -> value == 0
				? text.get(CommonComponents.OPTION_OFF)
				: text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			() -> text.path("tooltip").get(),
			selector::getTrailOpacity,
			selector::setTrailOpacity);
	}

	private OptionInstance<Boolean> getSpatialReduceMotionOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("reduce_motion");
		return OptionUtils.ofBool(text.getKey(), selector::isReduceMotion, selector::setReduceMotion,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Boolean> getSpatialHighContrastEnabledOption() {
		SpatialSelectorSettings selector = config.getSpatialSelector();
		final var text = LanguageUtils.settings("spatial_selector").path("high_contrast_enabled");
		return OptionUtils.ofBool(text.getKey(), selector::isHighContrastEnabled, selector::setHighContrastEnabled,
			() -> text.path("tooltip").get());
	}

	private OptionInstance<Integer> getWheelOpacityOption() {
		final var text = LanguageUtils.settings("wheel_opacity");
		return OptionUtils.ofInt(text.getKey(), MIN_WHEEL_OPACITY, MAX_WHEEL_OPACITY, WHEEL_OPACITY_STEP,
			value -> text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			() -> text.path("tooltip").get(),
			config::getWheelOpacity,
			config::setWheelOpacity);
	}

	private OptionInstance<Integer> getWheelTargetOpacityOption() {
		final var text = LanguageUtils.settings("wheel_target_opacity");
		return OptionUtils.ofInt(text.getKey(), MIN_WHEEL_TARGET_OPACITY, MAX_WHEEL_TARGET_OPACITY,
			WHEEL_TARGET_OPACITY_STEP,
			value -> text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			() -> text.path("tooltip").get(),
			config::getWheelTargetOpacity,
			config::setWheelTargetOpacity);
	}

	private OptionInstance<Integer> getWheelOptionFontSizeOption() {
		final var text = LanguageUtils.settings("wheel_font_size");
		return OptionUtils.ofInt(text.getKey(), MIN_WHEEL_FONT_SIZE, MAX_WHEEL_FONT_SIZE, WHEEL_FONT_SIZE_STEP,
			value -> text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			() -> text.path("tooltip").get(),
			config::getWheelFontSize,
			config::setWheelFontSize);
	}

	private OptionInstance<Integer> getWheelTargetFontSizeOption() {
		final var text = LanguageUtils.settings("wheel_target_font_size");
		return OptionUtils.ofInt(text.getKey(),
			MIN_WHEEL_TARGET_FONT_SIZE,
			MAX_WHEEL_TARGET_FONT_SIZE,
			WHEEL_TARGET_FONT_SIZE_STEP,
			value -> text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			() -> text.path("tooltip").get(),
			config::getWheelTargetFontSize,
			config::setWheelTargetFontSize);
	}

	private OptionInstance<Integer> getCancelHalfConeAngleDegreesOption() {
		final var text = LanguageUtils.settings("cancel_half_cone_angle_degrees");
		return OptionUtils.ofInt(text.getKey(),
			MIN_CANCEL_HALF_CONE_ANGLE_DEGREES,
			MAX_CANCEL_HALF_CONE_ANGLE_DEGREES,
			CANCEL_HALF_CONE_ANGLE_DEGREES_STEP,
			value -> text.get(LanguageUtils.UNIT_DEGREES.get(value)),
			() -> text.path("tooltip").get(),
			config::getCancelHalfConeAngleDegrees,
			config::setCancelHalfConeAngleDegrees);
	}

	private OptionInstance<Integer> getDoubleClickDangerWindowMsOption() {
		final var text = LanguageUtils.settings("double_click_danger_window_millis");
		return OptionUtils.ofInt(text.getKey(),
			MIN_DOUBLE_CLICK_DANGER_WINDOW_MS,
			MAX_DOUBLE_CLICK_DANGER_WINDOW_MS,
			DOUBLE_CLICK_DANGER_WINDOW_MS_STEP,
			value -> text.get(LanguageUtils.UNIT_MILLISECONDS.get(value)),
			() -> text.path("tooltip").get(),
			config::getDoubleClickDangerWindowMs,
			config::setDoubleClickDangerWindowMs);
	}

	private OptionInstance<BigDecimal> getDoubleClickDangerAngleDegreesOption() {
		final var text = LanguageUtils.settings("double_click_danger_angle_degrees");
		final ClientConfig pageConfig = this.config;
		return OptionUtils.ofDecimal(text.getKey(),
			BigDecimal.valueOf(MIN_DOUBLE_CLICK_DANGER_ANGLE_DEGREES),
			BigDecimal.valueOf(MAX_DOUBLE_CLICK_DANGER_ANGLE_DEGREES),
			BigDecimal.valueOf(DOUBLE_CLICK_DANGER_ANGLE_DEGREES_STEP),
			value -> OptionUtils.decimalSettingLabel(text.getKey(), value,
				LanguageUtils.VALUE_OFF, LanguageUtils.UNIT_DEGREES.getKey()),
			() -> text.path("tooltip").get(),
			() -> BigDecimal.valueOf(pageConfig.isLongPressCompatibilityMode()
				? 0.0
				: pageConfig.getDoubleClickDangerAngleDegrees()),
			value -> pageConfig.setDoubleClickDangerAngleDegrees(value.doubleValue()));
	}

	SettingsChoice<EntityBlockRenderMode> getEntityBlockRenderModeOption() {
		final var text = LanguageUtils.settings("entity_block_render_mode");
		return OptionUtils.ofEnum(text.getKey(),
			EntityBlockRenderMode.class,
			mode -> LanguageUtils.of("value", mode.toString()).get(),
			mode -> text.path(mode.toString(), "tooltip").get(),
			config::getEntityBlockRenderMode,
			config::setEntityBlockRenderMode);
	}

	private @NotNull SettingsChoice<@NotNull WheelControlMode> getWheelControlModeOption() {
		final @NotNull LanguageUtils text = LanguageUtils.settings(Setting.SPATIAL_WHEEL_CONTROL_MODE.id());
		final @NotNull SpatialSelectorSettings selector = this.spatialSelector();
		return OptionUtils.ofEnum(text.getKey(), WheelControlMode.class,
			(@NotNull WheelControlMode mode) -> LanguageUtils.of("value", mode.toString()).get(),
			(@NotNull WheelControlMode mode) -> text.path(mode.toString(), "tooltip").get(),
			selector::getWheelControlMode,
			(@NotNull WheelControlMode mode) -> {
				selector.setWheelControlMode(mode);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			});
	}

	private @NotNull OptionInstance<@NotNull Boolean> getSpatialEscapeCancelsWheelOption() {
		final @NotNull LanguageUtils text = LanguageUtils.settings(Setting.SPATIAL_ESCAPE_CANCELS_WHEEL.id());
		final @NotNull SpatialSelectorSettings selector = this.spatialSelector();
		return OptionUtils.ofBool(text.getKey(), selector::isEscapeCancelsWheel,
			selector::setEscapeCancelsWheel, () -> text.path("tooltip").get());
	}

	private @NotNull OptionInstance<@NotNull Boolean> getUseSystemCursorOption() {
		final @NotNull LanguageUtils text = LanguageUtils.settings(Setting.SPATIAL_USE_SYSTEM_CURSOR.id());
		final @NotNull SpatialSelectorSettings selector = this.spatialSelector();
		return OptionUtils.ofBool(text.getKey(), selector::isUseSystemCursor,
			(@NotNull Boolean enabled) -> {
				selector.setUseSystemCursor(enabled);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			},
			() -> text.path("tooltip").get());
	}

	private @NotNull OptionInstance<@NotNull Boolean> getSubmenuHoverEnabledOption() {
		final @NotNull LanguageUtils text = LanguageUtils.settings(Setting.SPATIAL_SUBMENU_HOVER_ENABLED.id());
		final @NotNull SpatialSelectorSettings selector = this.spatialSelector();
		return OptionUtils.ofBool(text.getKey(), selector::isSubmenuHoverEnabled,
			(@NotNull Boolean enabled) -> {
				selector.setSubmenuHoverEnabled(enabled);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			},
			() -> text.path("tooltip").get());
	}

	@NotNull SettingsChoice<@NotNull InventoryInteractionMode> getInventoryInteractionModeOption() {
		final var text = LanguageUtils.settings("spatial_selector").path("inventory_interaction_mode");
		final @NotNull SpatialSelectorSettings selector = this.spatialSelector();
		return OptionUtils.ofEnum(text.getKey(),
			InventoryInteractionMode.class,
			mode -> LanguageUtils.of("value", mode.toString()).get(),
			mode -> text.path(mode.toString(), "tooltip").get(),
			selector::getInventoryInteractionMode,
			mode -> {
				if (selector.getInventoryInteractionMode() == mode) {
					return;
				}
				selector.setInventoryInteractionMode(mode);
				this.inputActions.runAfterDispatch(() -> this.rebuildPage(true));
			});
	}

	@NotNull SettingsChoice<@NotNull CooldownFeedbackMode> getCooldownFeedbackOption() {
		final var text = LanguageUtils.settings("cooldown_feedback");
		return OptionUtils.ofEnum(text.getKey(),
			CooldownFeedbackMode.class,
			mode -> LanguageUtils.of("value", mode.toString()).get(),
			mode -> text.path(mode.toString(), "tooltip").get(),
			config::getCooldownFeedback,
			config::setCooldownFeedback);
	}

	private Button createServerValueButton(String key, Supplier<Component> value, Runnable action) {
		final var label = LanguageUtils.settings(key).get();
		final var button = Button.builder(
			this.serverRowText(label, value.get()),
			clicked -> {
				action.run();
				clicked.setMessage(this.serverRowText(label, value.get()));
			})
			.bounds(0, 0, SettingsScreenLayout.LARGE_WIDGET_WIDTH, SettingsScreenLayout.ROW_HEIGHT)
			.build();
		button.setTooltip(Tooltip.create(LanguageUtils.settings(key).path("tooltip").get()));
		return button;
	}

	private StringWidget createServerValidationLabel() {
		final var label = new StringWidget(
			0,
			0,
			SettingsScreenLayout.LARGE_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			this.serverValidationMessage.copy().withStyle(ChatFormatting.RED),
			this.font).alignCenter();
		label.active = false;
		return label;
	}

	private EditBox createServerIntegerField(
		String value,
		Consumer<String> responder,
		String tooltipKey,
		String narrationKey
	) {
		return this.createServerNumericField(value, responder, tooltipKey, narrationKey, false);
	}

	private EditBox createServerNumericField(String value, Consumer<String> responder,
		String tooltipKey, String narrationKey, boolean decimal) {
		final var field = new EditBox(
			this.font,
			-1,
			-1,
			SettingsScreenLayout.SMALL_WIDGET_WIDTH,
			SettingsScreenLayout.ROW_HEIGHT,
			LanguageUtils.settings(narrationKey).get());
		field.setMaxLength(decimal ? 32 : Integer.toString(Integer.MAX_VALUE).length());
		field.setFilter(text -> text.isEmpty()
			|| text.chars().allMatch(character -> character >= '0' && character <= '9' || decimal && character == '.'));
		field.setValue(value);
		field.setTooltip(Tooltip.create(LanguageUtils.settings(tooltipKey).get()));
		field.setResponder(text -> {
			this.serverValidationMessage = null;
			responder.accept(text);
		});
		return field;
	}

	private MutableComponent serverRowText(Component label, Component value) {
		return LanguageUtils.settings("format.name_value").get(label, value);
	}

	@NotNullByDefault
	private final class NavigationTabManager extends TabManager {
		private NavigationTabManager(Consumer<AbstractWidget> addWidget, Consumer<AbstractWidget> removeWidget) {
			super(addWidget, removeWidget);
		}

		@Override
		public void setCurrentTab(Tab tab, boolean playClickSound) {
			final boolean changed = tab != this.getCurrentTab();
			super.setCurrentTab(tab, playClickSound);
			if (changed && tab instanceof ScopeTab scopeTab) {
				SettingsScreen.this.selectScopeFromTab(scopeTab.scope);
			}
		}
	}

	@NotNullByDefault
	static final class ScopeTab implements Tab {
		private final Scope scope;

		ScopeTab(Scope scope) {
			this.scope = scope;
		}

		@Override
		public Component getTabTitle() {
			return scopeTitle(this.scope);
		}

		@Override
		public void visitChildren(Consumer<AbstractWidget> consumer) {
			// The root tabs select navigation state; their content remains in the
			// screen's single retained OptionsList.
		}

		@Override
		public void doLayout(ScreenRectangle area) {
			// The shared page list is laid out by the screen, not by either tab.
		}
	}

	@NotNullByDefault
	static final class SettingsOptionsList extends OptionsList {
		private final List<SettingsRowWidgets.Row> declaredRows = new ArrayList<>();
		private final List<SettingsRowWidgets.Row> physicalRows = new ArrayList<>();
		private final Map<AbstractWidget, Component> fullLabels = new HashMap<>();
		private final ToIntFunction<Component> measure;
		private final BiFunction<Component, Integer, Component> truncate;
		private final OptionsSubScreen screen;

		SettingsOptionsList(net.minecraft.client.Minecraft minecraft, int width, OptionsSubScreen screen,
			ToIntFunction<Component> measure, BiFunction<Component, Integer, Component> truncate) {
			super(minecraft, width, screen);
			this.measure = measure;
			this.truncate = truncate;
			this.screen = screen;
		}

		void truncateLabel(AbstractWidget widget, Component fullText) {
			this.fullLabels.put(widget, fullText);
			widget.setMessage(this.truncate.apply(fullText, Math.max(0, widget.getWidth() - 8)));
		}

		private int textWidth(AbstractWidget widget) {
			int width = this.measure.applyAsInt(this.fullLabels.getOrDefault(widget, widget.getMessage()));
			return widget instanceof SettingsDropdownButton<?> ? width + SettingsDropdownButton.ICON_WIDTH : width;
		}

		@Override
		public int getRowWidth() {
			return SettingsScreenLayout.contentFor(this.getWidth()).width();
		}

		@Override
		public int getRowLeft() {
			return this.getX() + SettingsScreenLayout.contentFor(this.getWidth()).left();
		}

		@Override
		protected int getScrollbarPosition() {
			return this.getX() + SettingsScreenLayout.contentFor(this.getWidth()).scrollbarX();
		}

		@Override
		protected boolean scrollbarVisible() {
			return this.hasUsableViewport() && super.scrollbarVisible();
		}

		@Override
		public void addSmall(AbstractWidget left, @Nullable AbstractWidget right) {
			this.addDeclared(right == null
				? SettingsRowWidgets.Row.full(left)
				: SettingsRowWidgets.Row.pair(left, right));
		}

		void addLeftHalf(AbstractWidget widget) {
			this.addDeclared(SettingsRowWidgets.Row.half(widget));
		}

		private void addDeclared(SettingsRowWidgets.Row row) {
			this.declaredRows.add(row);
			for (var physical : SettingsRowWidgets.layoutRows(
				SettingsScreenLayout.contentFor(this.getWidth()), List.of(row), this::textWidth)) {
				super.addSmall(physical.widgets().getFirst(),
					physical.widgets().size() == 2 ? physical.widgets().getLast() : null);
				this.physicalRows.add(physical);
				this.positionEntry(this.children().size() - 1);
			}
		}

		@Override
		public void updateSizeAndPosition(int width, int height, int top) {
			final @Nullable AbstractWidget focused = this.focusedWidget();
			final @Nullable OptionsList.Entry focusedEntry = this.getFocused();
			double scroll = this.getScrollAmount();
			boolean dragging = this.isDragging();
			boolean childDragging = focusedEntry != null && focusedEntry.isDragging();
			var existing = new HashMap<List<? extends GuiEventListener>, OptionsList.Entry>();
			for (var entry : this.children()) existing.put(entry.children(), entry);
			super.updateSizeAndPosition(width, height, top);
			var nextRows = SettingsRowWidgets.layoutRows(SettingsScreenLayout.contentFor(width), this.declaredRows, this::textWidth);
			// The old entry containers are disposable, but never blur or recreate a
			// usable child: text/caret, slider adjustment, and callbacks stay intact.
			super.setFocused((GuiEventListener) null);
			this.clearEntries();
			this.physicalRows.clear();
			for (var row : nextRows) {
				var widgets = row.widgets();
				@Nullable OptionsList.Entry retained = existing.get(widgets);
				this.addEntry(retained != null ? retained : OptionsList.Entry.small(
					widgets.getFirst(), widgets.size() == 2 ? widgets.getLast() : null, this.screen));
				this.physicalRows.add(row);
			}
			this.positionEntries();
			if (this.hasUsableViewport()) {
				if (focused != null && focused.visible && focused.active) this.focusWidget(focused);
				this.setDragging(dragging);
				final @Nullable OptionsList.Entry restored = this.getFocused();
				if (restored != null) restored.setDragging(childDragging);
			} else {
				this.suspendInput();
			}
			this.setClampedScrollAmount(scroll);
		}

		/** Current native captions can cross a pair's threshold without a viewport change. */
		private void reflowRowsIfNeeded(boolean keyboardInput) {
			final var nextRows = SettingsRowWidgets.layoutRows(
				SettingsScreenLayout.contentFor(this.getWidth()), this.declaredRows, this::textWidth);
			if (nextRows.equals(this.physicalRows)) {
				return;
			}
			final @Nullable AbstractWidget focused = keyboardInput ? this.focusedWidgetInViewport() : null;
			this.updateSizeAndPosition(this.getWidth(), this.getHeight(), this.getY());
			if (focused == null) {
				return;
			}
			// Restore only the clipped part of a previously intersecting keyboard focus.
			if (focused.getY() < this.getY()) {
				this.setClampedScrollAmount(this.getScrollAmount() + focused.getY() - this.getY());
			} else if (focused.getBottom() > this.getBottom()) {
				this.setClampedScrollAmount(this.getScrollAmount() + focused.getBottom() - this.getBottom());
			}
		}

		private @Nullable AbstractWidget focusedWidgetInViewport() {
			final @Nullable AbstractWidget focused = this.focusedWidget();
			return focused != null && focused.visible && focused.active
				&& focused.getBottom() > this.getY() && focused.getY() < this.getBottom()
				? focused : null;
		}

		boolean hasUsableViewport() {
			return this.getRowWidth() > 8 && this.getHeight() >= SettingsScreenLayout.ROW_HEIGHT;
		}

		/** Hidden native sliders still accept keys; the container must fence dispatch. */
		private void suspendInput() {
			for (var entry : this.children()) {
				entry.setFocused((GuiEventListener) null);
				for (var child : entry.children()) child.setFocused(false);
			}
			super.setFocused((GuiEventListener) null);
			this.cancelMouseGesture();
		}

		private void cancelMouseGesture() {
			this.setDragging(false);
			for (var entry : this.children()) entry.setDragging(false);
			this.updateScrollingState(0, 0, -1);
		}

		private boolean acceptsInput() {
			if (this.hasUsableViewport()) return true;
			this.suspendInput();
			return false;
		}

		private boolean acceptsFocusedInput() {
			if (!this.acceptsInput()) return false;
			@Nullable AbstractWidget focused = this.focusedWidget();
			return focused != null && focused.visible && focused.active && focused.getWidth() > 0;
		}

		@Override
		public void setFocused(@Nullable GuiEventListener focused) {
			if (focused != null && !this.hasUsableViewport()) {
				this.suspendInput();
				return;
			}
			super.setFocused(focused);
		}

		@Override
		public @Nullable ComponentPath getCurrentFocusPath() {
			return this.acceptsInput() ? super.getCurrentFocusPath() : null;
		}

		@Override
		public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
			return this.acceptsFocusedInput() && super.keyPressed(keyCode, scanCode, modifiers);
		}

		@Override
		public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
			return this.acceptsFocusedInput() && super.keyReleased(keyCode, scanCode, modifiers);
		}

		@Override
		public boolean charTyped(char character, int modifiers) {
			return this.acceptsFocusedInput() && super.charTyped(character, modifiers);
		}

		@Override
		public boolean mouseClicked(double mouseX, double mouseY, int button) {
			return this.acceptsInput() && super.mouseClicked(mouseX, mouseY, button);
		}

		@Override
		public boolean mouseReleased(double mouseX, double mouseY, int button) {
			return this.acceptsInput() && super.mouseReleased(mouseX, mouseY, button);
		}

		@Override
		public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
			return this.acceptsInput() && super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
		}

		@Override
		public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
			return this.acceptsInput() && super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
		}

		@Override
		public @Nullable ComponentPath nextFocusPath(FocusNavigationEvent event) {
			return this.acceptsInput() ? super.nextFocusPath(event) : null;
		}

		@Override
		public void setClampedScrollAmount(double amount) {
			super.setClampedScrollAmount(amount);
			this.positionEntries();
		}

		private void positionEntries() {
			for (int index = 0; index < this.children().size(); index++) this.positionEntry(index);
		}

		private void positionEntry(int index) {
			var content = SettingsScreenLayout.contentFor(this.getWidth());
			var absolute = new SettingsScreenLayout.Content(this.getX() + content.left(), content.width(),
				this.getX() + content.scrollbarX());
			var row = this.physicalRows.get(index);
			SettingsRowWidgets.position(absolute, this.getRowTop(index), row);
			if (!this.hasUsableViewport()) {
				for (var widget : row.widgets()) widget.visible = false;
			}
			for (var widget : row.widgets()) {
				@Nullable Component fullText = this.fullLabels.get(widget);
				if (fullText != null) widget.setMessage(this.truncate.apply(fullText, Math.max(0, widget.getWidth() - 8)));
			}
		}

		/**
		 * Native OptionsList.Entry.render hardcodes 310-wide, 160-offset positions.
		 * Keep its native entry children, input, focus, scrolling and narration, but
		 * render their native widgets at the same responsive bounds used for hits.
		 */
		@Override
		protected void renderItem(GuiGraphics graphics, int mouseX, int mouseY, float partialTick,
			int index, int rowLeft, int top, int rowWidth, int rowHeight) {
			if (this.getRowWidth() == 0) return;
			this.positionEntry(index);
			var entry = this.getEntry(index);
			entry.renderBack(graphics, index, top, rowLeft, rowWidth, rowHeight, mouseX, mouseY,
				entry == this.getHovered(), partialTick);
			// ContainerObjectSelectionList does not paint selected-row backgrounds.
			for (GuiEventListener child : entry.children()) {
				((AbstractWidget) child).render(graphics, mouseX, mouseY, partialTick);
			}
		}

		@Override
		public boolean isMouseOver(double mouseX, double mouseY) {
			return this.hasUsableViewport() && super.isMouseOver(mouseX, mouseY);
		}

		private void resetEntries() {
			this.suspendInput();
			this.declaredRows.clear();
			this.physicalRows.clear();
			this.fullLabels.clear();
			this.clearEntries();
		}

		private @Nullable AbstractWidget focusedWidget() {
			final @Nullable GuiEventListener focusedEntry = this.getFocused();
			if (focusedEntry instanceof OptionsList.Entry entry && entry.getFocused() instanceof AbstractWidget widget) {
				return widget;
			}
			return null;
		}

		private void focusWidget(AbstractWidget widget) {
			this.focusWidget(widget, false);
		}

		private void focusWidget(AbstractWidget widget, boolean reveal) {
			if (!this.hasUsableViewport() || !widget.visible || !widget.active || widget.getWidth() <= 0) return;
			SettingsListFocus.focus(this.children(), entry -> entry.children().contains(widget),
				entry -> {
					if (entry.getFocused() != widget) entry.setFocused(widget);
					this.setFocused(entry);
				}, this::ensureVisible, reveal);
		}
	}
}
