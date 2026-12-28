package nx.pingwheel.forge.platform;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import nx.pingwheel.common.platform.IPlatformClientEventService;
import nx.pingwheel.common.util.WheelClickKeyMapping;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;

public class PlatformClientEventServiceImpl implements IPlatformClientEventService {
	@Override
	public @NotNull WheelClickKeyMapping createWheelClickMapping(@NotNull String name, @NotNull String category) {
		return new PassiveWheelClick(name, category);
	}

	@NotNullByDefault
	private static final class PassiveWheelClick extends WheelClickKeyMapping {
		private PassiveWheelClick(@NotNull String name, @NotNull String category) { super(name, category); }

		// A matching modifier group would otherwise displace ordinary unmodified bindings.
		@Override public boolean isActiveAndMatches(InputConstants.@NotNull Key key) { return false; }
		@Override public boolean matchesWheelClick(InputConstants.@NotNull Key key) { return super.isActiveAndMatches(key); }
	}

	@Override
	public void registerTickStartEvent(Runnable callback) {
		MinecraftForge.EVENT_BUS.register(new ClientTickEventEventHandler(callback));
	}
	private record ClientTickEventEventHandler(Runnable callback) {
		@SubscribeEvent
		public void onClientTick(TickEvent.ClientTickEvent event) {
			if (event.phase.equals(TickEvent.Phase.START)) {
				callback.run();
			}
		}
	}

	@Override
	public void registerJoinServerEvent(Runnable callback) {
		MinecraftForge.EVENT_BUS.register(new JoinServerEventHandler(callback));
	}
	private record JoinServerEventHandler(Runnable callback) {
		@SubscribeEvent
		public void onClientConnectedToServer(ClientPlayerNetworkEvent.LoggingIn event) {
			callback.run();
		}
	}

	@Override
	public void registerLeaveServerEvent(Runnable callback) {
		MinecraftForge.EVENT_BUS.register(new LeaveServerEventHandler(callback));
	}
	private record LeaveServerEventHandler(Runnable callback) {
		@SubscribeEvent
		public void onClientDisconnectedFromServer(ClientPlayerNetworkEvent.LoggingOut event) {
			callback.run();
		}
	}
}
