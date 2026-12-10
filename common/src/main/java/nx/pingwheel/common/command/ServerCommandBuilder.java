package nx.pingwheel.common.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.ServerConfig;
import nx.pingwheel.common.resource.LanguageUtils;
import org.apache.logging.log4j.util.TriConsumer;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class ServerCommandBuilder {
	private ServerCommandBuilder() {}

	private static final ServerConfig Config = ServerConfig.HANDLER.getConfig();

	public static LiteralArgumentBuilder<CommandSourceStack> build(TriConsumer<CommandContext<CommandSourceStack>, Boolean, MutableComponent> responseHandler) {
		var langDefaultChannel = LanguageUtils.command("default_channel");
		var langPlayerTracking = LanguageUtils.command("player_tracking");
		var langOtherEntityTracking = LanguageUtils.command("other_entity_tracking");
		var langAllowSpectatorPing = LanguageUtils.command("allow_spectator_ping");
		var langRegenTime = LanguageUtils.command("regen_time");
		var langRateLimit = LanguageUtils.command("rate_limit");
		var validModes = List.of(ChannelMode.values());
		var validModeNames = validModes.stream().map(ChannelMode::toString).toList();

		var cmdDefaultChannel = LiteralArgumentBuilder.<CommandSourceStack>literal("default_channel")
			.executes((context) -> {
				var currentChannelMode = Config.getDefaultChannelMode();

				responseHandler.accept(context, true, langDefaultChannel.path("get", "response")
					.get(LanguageUtils.of("value", currentChannelMode.toString()).get().withStyle(ChatFormatting.YELLOW)));
				return 1;
			})
			.then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("mode_name", StringArgument.string())
				.suggests(SuggestionProviders.serverOnly((server, context, builder) -> CompletableFuture.supplyAsync(() -> {
					for (var mode : validModeNames) {
						builder.suggest(mode);
					}
					return builder.build();
				})))
				.executes((context) -> {
					var newModeStr = context.getArgument("mode_name", String.class);
					var newMode = validModes.stream().filter(e -> e.name().equalsIgnoreCase(newModeStr)).findFirst().orElse(null);

					if (newMode == null) {
						responseHandler.accept(context, false, langDefaultChannel.path("set", "reject")
							.get(String.join(" | ", validModeNames)));
						return 0;
					}

					Config.setDefaultChannelMode(newMode);
					ServerConfig.HANDLER.save();

					responseHandler.accept(context, true, langDefaultChannel.path("set", "response")
						.get(LanguageUtils.of("value", newMode.toString()).get().withStyle(ChatFormatting.YELLOW)));
					return 1;
				}));

		var cmdRegenTime = LiteralArgumentBuilder.<CommandSourceStack>literal("regen_time")
			.executes((context) -> {
				var regenTime = Config.getMsToRegenerate();

				responseHandler.accept(context, true, langRegenTime.path("get", "response")
					.get(LanguageUtils.from(regenTime).withStyle(ChatFormatting.YELLOW)));
				return 1;
			})
			.then(RequiredArgumentBuilder.<CommandSourceStack, Integer>argument("time", IntegerArgument.integer(0))
				.executes((context) -> {
					var regenTime = context.getArgument("time", Integer.class);

					Config.setMsToRegenerate(regenTime);
					ServerConfig.HANDLER.save();

					responseHandler.accept(context, true, langRegenTime.path("set", "response")
						.get(LanguageUtils.from(regenTime).withStyle(ChatFormatting.YELLOW)));
					return 1;
				}));

		var cmdRateLimit = LiteralArgumentBuilder.<CommandSourceStack>literal("rate_limit")
			.executes((context) -> {
				var rateLimit = Config.getRateLimit();

				responseHandler.accept(context, true, langRateLimit.path("get", "response")
					.get(LanguageUtils.from(rateLimit).withStyle(ChatFormatting.YELLOW)));
				return 1;
			})
			.then(RequiredArgumentBuilder.<CommandSourceStack, Integer>argument("limit", IntegerArgument.integer(0))
				.executes((context) -> {
					var rateLimit = context.getArgument("limit", Integer.class);

					Config.setRateLimit(rateLimit);
					ServerConfig.HANDLER.save();

					responseHandler.accept(context, true, langRateLimit.path("set", "response")
						.get(LanguageUtils.from(rateLimit).withStyle(ChatFormatting.YELLOW)));
					return 1;
				}));

		Command<CommandSourceStack> helpCallback = (context) -> {
			responseHandler.accept(context, true, LanguageUtils.join(
				Component.empty(),
				Component.literal("/pingwheel:server default_channel"),
				langDefaultChannel.path("get", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server default_channel <mode_name>"),
				langDefaultChannel.path("set", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server player_tracking"),
				langPlayerTracking.path("get", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server player_tracking true|false"),
				langPlayerTracking.path("set", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server other_entity_tracking"),
				langOtherEntityTracking.path("get", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server other_entity_tracking true|false"),
				langOtherEntityTracking.path("set", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server allow_spectator_ping"),
				langAllowSpectatorPing.path("get", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server allow_spectator_ping true|false"),
				langAllowSpectatorPing.path("set", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server regen_time"),
				langRegenTime.path("get", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server regen_time <milliseconds>"),
				langRegenTime.path("set", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server rate_limit"),
				langRateLimit.path("get", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel:server rate_limit <limit>"),
				langRateLimit.path("set", "description").wrapped().withStyle(ChatFormatting.GRAY)
			));
			return 1;
		};

		var cmdHelp = LiteralArgumentBuilder.<CommandSourceStack>literal("help")
			.executes(helpCallback);

		return LiteralArgumentBuilder.<CommandSourceStack>literal("pingwheel:server")
			.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
			.executes(helpCallback)
			.then(cmdHelp)
			.then(cmdDefaultChannel)
			.then(booleanCommand("player_tracking", Config::isPlayerTrackingEnabled, Config::setPlayerTrackingEnabled, responseHandler))
			.then(booleanCommand("other_entity_tracking", Config::isOtherEntityTrackingEnabled, Config::setOtherEntityTrackingEnabled, responseHandler))
			.then(booleanCommand("allow_spectator_ping", Config::isAllowSpectatorPing, Config::setAllowSpectatorPing, responseHandler))
			.then(cmdRegenTime)
			.then(cmdRateLimit);
	}

	private static LiteralArgumentBuilder<CommandSourceStack> booleanCommand(
		String name, BooleanSupplier getter, Consumer<Boolean> setter,
		TriConsumer<CommandContext<CommandSourceStack>, Boolean, MutableComponent> responseHandler
	) {
		var lang = LanguageUtils.command(name);
		return LiteralArgumentBuilder.<CommandSourceStack>literal(name)
			.executes((context) -> {
				var enabled = getter.getAsBoolean();

				responseHandler.accept(context, true, lang.path("get", "response")
					.get(LanguageUtils.from(enabled).withStyle(ChatFormatting.YELLOW)));
				return 1;
			})
			.then(RequiredArgumentBuilder.<CommandSourceStack, Boolean>argument("state", BooleanArgument.bool())
				.executes((context) -> {
					var enabled = context.getArgument("state", Boolean.class);

					setter.accept(enabled);
					ServerConfig.HANDLER.save();

					responseHandler.accept(context, true, lang.path("set", "response")
						.get(LanguageUtils.from(enabled).withStyle(ChatFormatting.YELLOW)));
					return 1;
				}));
	}
}
