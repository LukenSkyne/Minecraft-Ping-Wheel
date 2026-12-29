package nx.pingwheel.common.network;

import net.minecraft.network.FriendlyByteBuf;
import nx.pingwheel.common.config.EasterEggFrequency;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/** Stable tags shared by both server-configuration payloads, independent of chance and enum order. */
@NotNullByDefault
final class EasterEggFrequencyCodec {
	private EasterEggFrequencyCodec() {}

	static @NotNull EasterEggFrequency read(@NotNull FriendlyByteBuf buf) {
		return switch (ServerConfigVarNumbers.readInt(buf)) {
			case 0 -> EasterEggFrequency.OFF;
			case 1 -> EasterEggFrequency.SELDOM;
			case 2 -> EasterEggFrequency.MORE_OFTEN;
			case 3 -> EasterEggFrequency.REALLY;
			case 4 -> EasterEggFrequency._DEBUG_FORCE_ALWAYS;
			default -> throw new IllegalArgumentException("unknown server configuration Easter egg frequency");
		};
	}

	static void write(@NotNull FriendlyByteBuf buf, @Nullable EasterEggFrequency frequency) {
		if (frequency == null) throw new IllegalArgumentException("missing server configuration Easter egg frequency");
		buf.writeVarInt(switch (frequency) {
			case OFF -> 0;
			case SELDOM -> 1;
			case MORE_OFTEN -> 2;
			case REALLY -> 3;
			case _DEBUG_FORCE_ALWAYS -> 4;
		});
	}
}
