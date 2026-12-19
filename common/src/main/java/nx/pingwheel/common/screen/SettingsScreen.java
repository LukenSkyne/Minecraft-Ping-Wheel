package nx.pingwheel.common.screen;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.OptionsSubScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.PlayerInfoMode;
import nx.pingwheel.common.config.TeamColorMode;
import nx.pingwheel.common.integration.TeamContext;
import nx.pingwheel.common.integration.TeamContextHandler;
import nx.pingwheel.common.resource.LanguageUtils;

import static nx.pingwheel.common.CommonClient.Game;
import static nx.pingwheel.common.config.ClientConfig.*;

public class SettingsScreen extends OptionsSubScreen {

	private static final int WHITE = 0xFFFFFF;

	private final ClientConfig config = ClientConfig.HANDLER.getConfig();

	private CustomOptionsList list;
	private EditBox channelTextField;

	public SettingsScreen() {
		this(null);
	}

	public SettingsScreen(Screen parent) {
		super(parent, Minecraft.getInstance().options, LanguageUtils.settings("title").get());
	}

	@Override
	public void tick() {
		this.channelTextField.tick();
	}

	@Override
	protected void init() {
		final double scroll = this.list == null ? 0 : this.list.getScrollAmount();
		this.list = this.addRenderableWidget(new CustomOptionsList(this.minecraft, this.width, this.height));

		this.list.addHeader(LanguageUtils.settings("section.general").get());
		this.list.addSmall(getPingVolumeOption(), getPingDurationOption());
		this.list.addSmall(getPingDistanceOption());

		this.list.addHeader(LanguageUtils.settings("section.appearance").get());
		this.list.addSmall(getPingSizeOption(), getPlayerInfoModeOption());
		this.list.addSmall(getDirectionIndicatorVisibleOption(), getItemIconsVisibleOption());
		this.list.addSmall(getTeamColorModeOption());

		this.list.addHeader(LanguageUtils.settings("section.correction").get());
		this.list.addSmall(getCorrectionPeriodOption(), getCorrectionPeriodVisibleOption());

		final var channel = LanguageUtils.settings("channel");
		this.list.addHeader(channel.get());
		this.channelTextField = this.list.addTextField(channel.get());
		this.channelTextField.setMaxLength(MAX_CHANNEL_LENGTH);
		this.channelTextField.setValue(config.getChannel());
		this.channelTextField.setHint(getChannelPlaceholder());
		this.channelTextField.setTooltip(Tooltip.create(channel.path("tooltip").get()));
		this.channelTextField.setResponder(config::setChannel);
		this.list.setScrollAmount(scroll);

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, (button) -> onClose())
			.bounds(this.width / 2 - 100, this.height - 27, 200, 20)
			.build());
	}

	@Override
	public void removed() {
		ClientConfig.HANDLER.save();
	}

	@Override
	public void render(GuiGraphics ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		super.render(ctx, mouseX, mouseY, delta);
		ctx.drawCenteredString(this.font, this.title, this.width / 2, 20, WHITE);
	}

	private MutableComponent getChannelPlaceholder() {
		if (Game.player == null) {
			return Component.empty();
		}

		final var teamContext = TeamContextHandler.getSelfContext();
		MutableComponent placeholder;

		if (teamContext == TeamContext.NONE) {
			placeholder = LanguageUtils.of("value", "global").get();
		} else {
			placeholder = LanguageUtils.settings("channel").path("placeholder")
				.get(LanguageUtils.of("value", teamContext.toString()).get());
		}

		return placeholder
			.withStyle(ChatFormatting.ITALIC)
			.withStyle(ChatFormatting.DARK_GRAY);
	}

	private OptionInstance<Integer> getPingVolumeOption() {
		final var text = LanguageUtils.settings("ping_volume");

		return OptionUtils.ofInt(
			text.getKey(),
			0, 100, 1,
			(value) -> {
				if (value == 0) {
					return text.get(CommonComponents.OPTION_OFF);
				}

				return text.get(LanguageUtils.UNIT_PERCENT.get(value));
			},
			config::getPingVolume,
			config::setPingVolume
		);
	}

	private OptionInstance<Integer> getPingDurationOption() {
		final var text = LanguageUtils.settings("ping_duration");

		return OptionUtils.ofInt(
			text.getKey(),
			1, MAX_PING_DURATION, 1,
			(value) -> {
				if (value >= MAX_PING_DURATION) {
					return text.get(LanguageUtils.VALUE_INFINITE);
				}

				return text.get(LanguageUtils.UNIT_SECONDS.get(value));
			},
			config::getPingDuration,
			config::setPingDuration
		);
	}

	private OptionInstance<Integer> getPingDistanceOption() {
		final var text = LanguageUtils.settings("ping_distance");

		return OptionUtils.ofInt(
			text.getKey(),
			0, MAX_PING_DISTANCE, 16,
			(value) -> {
				if (value == 0) {
					return text.get(LanguageUtils.VALUE_HIDDEN);
				} else if (value >= MAX_PING_DISTANCE) {
					return text.get(LanguageUtils.VALUE_INFINITE);
				}

				return text.get(LanguageUtils.UNIT_METERS.get(value));
			},
			config::getPingDistance,
			config::setPingDistance
		);
	}

	private OptionInstance<Float> getCorrectionPeriodOption() {
		final var text = LanguageUtils.settings("correction_period");

		return OptionUtils.ofFloat(
			text.getKey(),
			0.1f, MAX_CORRECTION_PERIOD, 0.1f,
			(value) -> {
				if (value >= MAX_CORRECTION_PERIOD) {
					return text.get(LanguageUtils.VALUE_INFINITE);
				}

				return text.get(LanguageUtils.UNIT_SECONDS.get("%.1f".formatted(value)));
			},
			config::getCorrectionPeriod,
			config::setCorrectionPeriod
		);
	}

	private OptionInstance<Boolean> getCorrectionPeriodVisibleOption() {
		return OptionUtils.ofBool(
			LanguageUtils.settings("correction_period_visible").getKey(),
			config::isCorrectionPeriodVisible,
			config::setCorrectionPeriodVisible
		);
	}

	private OptionInstance<Boolean> getItemIconsVisibleOption() {
		return OptionUtils.ofBool(
			LanguageUtils.settings("item_icon_visible").getKey(),
			config::isItemIconVisible,
			config::setItemIconVisible
		);
	}

	private OptionInstance<Boolean> getDirectionIndicatorVisibleOption() {
		return OptionUtils.ofBool(
			LanguageUtils.settings("direction_indicator_visible").getKey(),
			config::isDirectionIndicatorVisible,
			config::setDirectionIndicatorVisible
		);
	}

	private OptionInstance<PlayerInfoMode> getPlayerInfoModeOption() {
		return OptionUtils.ofEnum(
			LanguageUtils.settings("player_info_mode").getKey(),
			PlayerInfoMode.class,
			(mode) -> LanguageUtils.of("value", mode.toString()).get(),
			(mode) -> {
				if (mode != PlayerInfoMode.HOLD) return null;

				final var key = this.options.keyPlayerList;
				return Tooltip.create(LanguageUtils.settings("player_info_mode")
					.path("hold", "tooltip")
					.get(Component.translatable(key.getName()), key.getTranslatedKeyMessage()));
			},
			config::getPlayerInfoMode,
			config::setPlayerInfoMode
		);
	}

	private OptionInstance<TeamColorMode> getTeamColorModeOption() {
		return OptionUtils.ofEnum(
			LanguageUtils.settings("team_color_mode").getKey(),
			TeamColorMode.class,
			(mode) -> LanguageUtils.of("value", mode.toString()).get(),
			OptionInstance.noTooltip(),
			config::getTeamColorMode,
			config::setTeamColorMode
		);
	}

	private OptionInstance<Integer> getPingSizeOption() {
		final var text = LanguageUtils.settings("ping_size");

		return OptionUtils.ofInt(
			text.getKey(),
			40, 300, 10,
			(value) -> text.get(LanguageUtils.UNIT_PERCENT.get(value)),
			config::getPingSize,
			config::setPingSize
		);
	}
}
