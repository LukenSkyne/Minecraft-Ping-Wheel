package nx.pingwheel.common.platform;

import java.util.ServiceLoader;
import nx.pingwheel.common.util.WheelClickKeyMapping;
import org.jetbrains.annotations.NotNull;

public interface IPlatformClientEventService {

	IPlatformClientEventService INSTANCE = ServiceLoader.load(IPlatformClientEventService.class)
		.findFirst()
		.orElseThrow(() -> new IllegalStateException("No IPlatformClientEventService implementation found!"));

	void registerTickStartEvent(Runnable callback);
	void registerJoinServerEvent(Runnable callback);
	void registerLeaveServerEvent(Runnable callback);

	/** Loaders with modifier-aware dispatch supply a passive mapping for that lookup. */
	default @NotNull WheelClickKeyMapping createWheelClickMapping(@NotNull String name, @NotNull String category) {
		return new WheelClickKeyMapping(name, category);
	}
}
