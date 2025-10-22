package nx.pingwheel.common.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.coordinates.LocalCoordinates;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.core.PingController;
import nx.pingwheel.common.core.PingManager;
import nx.pingwheel.common.resource.LanguageUtils;
import nx.pingwheel.common.screen.SettingsScreen;
import org.apache.logging.log4j.util.TriConsumer;

import static nx.pingwheel.common.CommonClient.Game;
import static nx.pingwheel.common.config.ClientConfig.MAX_CHANNEL_LENGTH;

public class ClientCommandBuilder {
	private ClientCommandBuilder() {}

	public static <S> LiteralArgumentBuilder<S> build(TriConsumer<CommandContext<S>, Boolean, MutableComponent> responseHandler) {
		var langChannel = LanguageUtils.command("channel");
		var langConfig = LanguageUtils.command("config");
		var langClear = LanguageUtils.command("clear");
		var langPing = LanguageUtils.command("ping");

		var cmdPing = LiteralArgumentBuilder.<S>literal("ping")
			.then(RequiredArgumentBuilder.<S, Coordinates>argument("position", Vec3Argument.vec3()).executes((context) -> {
				if (Game.player == null || Game.level == null) {
					return 0;
				}

				var coordinates = context.getArgument("position", Coordinates.class);
				PingController.sendSequentialPing(resolvePosition(coordinates, Game.player));
				return 1;
			}));

		var cmdClear = LiteralArgumentBuilder.<S>literal("clear")
			.executes((context) -> {
				PingManager.clearPings();
				return 1;
			});

		var cmdChannel = LiteralArgumentBuilder.<S>literal("channel")
			.executes((context) -> {
				var currentChannel = ClientConfig.HANDLER.getConfig().getChannel();

				if (currentChannel.isEmpty()) {
					responseHandler.accept(context, true, langChannel.path("get", "response", "default").get());
				} else {
					responseHandler.accept(context, true, langChannel.path("get", "response")
						.get(Component.literal(currentChannel).withStyle(ChatFormatting.YELLOW))
					);
				}

				return 1;
			})
			.then(RequiredArgumentBuilder.<S, String>argument("channel_name", StringArgumentType.string()).executes((context) -> {
				var newChannel = context.getArgument("channel_name", String.class);

				if (newChannel.length() > MAX_CHANNEL_LENGTH) {
					responseHandler.accept(context, false, langChannel.path("set", "reject").get(MAX_CHANNEL_LENGTH));
					return 0;
				}

				ClientConfig.HANDLER.getConfig().setChannel(newChannel);
				ClientConfig.HANDLER.save();

				if (newChannel.isEmpty()) {
					responseHandler.accept(context, true, langChannel.path("set", "response", "default").get());
				} else {
					responseHandler.accept(context, true, langChannel.path("set", "response")
						.get(Component.literal(newChannel).withStyle(ChatFormatting.YELLOW))
					);
				}

				return 1;
			}));

		var cmdConfig = LiteralArgumentBuilder.<S>literal("config")
			.executes((context) -> {
				Game.schedule(() -> Game.setScreen(new SettingsScreen()));
				return 1;
			});

		Command<S> helpCallback = (context) -> {
			responseHandler.accept(context, true, LanguageUtils.join(
				Component.empty(),
				Component.literal("/pingwheel ping <x> <y> <z>"),
				langPing.path("description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel clear"),
				langClear.path("description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel config"),
				langConfig.path("description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel channel"),
				langChannel.path("get", "description").wrapped().withStyle(ChatFormatting.GRAY),
				Component.literal("/pingwheel channel <channel_name>"),
				langChannel.path("set", "description").wrapped().withStyle(ChatFormatting.GRAY)
			));
			return 1;
		};

		var cmdHelp = LiteralArgumentBuilder.<S>literal("help")
			.executes(helpCallback);

		return LiteralArgumentBuilder.<S>literal("pingwheel")
			.executes(helpCallback)
			.then(cmdHelp)
			.then(cmdPing)
			.then(cmdClear)
			.then(cmdConfig)
			.then(cmdChannel);
	}

	private static Vec3 resolvePosition(Coordinates coordinates, Player player) {
		var origin = player.position();

		if (coordinates instanceof LocalCoordinates local) {
			var forward = player.getLookAngle();
			var up = player.getUpVector(1f);
			var left = up.cross(forward);

			return origin.add(forward.scale(local.forwards())).add(up.scale(local.up())).add(left.scale(local.left()));
		}

		var world = (WorldCoordinates)coordinates;

		return new Vec3(world.x().get(origin.x), world.y().get(origin.y), world.z().get(origin.z));
	}
}
