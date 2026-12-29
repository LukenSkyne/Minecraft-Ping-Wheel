package nx.pingwheel.common.resource;

import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import nx.pingwheel.common.render.DirectionArrowTexture;
import nx.pingwheel.common.render.RocketTexture;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import static nx.pingwheel.common.resource.ResourceConstants.PING_TEXTURE_ID;

public class ResourceReloadListener implements PreparableReloadListener {

	@Override
	public CompletableFuture<Void> reload(PreparationBarrier helper, ResourceManager resourceManager, ProfilerFiller loadProfiler, ProfilerFiller applyProfiler, Executor loadExecutor, Executor applyExecutor) {
		return reloadTextures(helper, resourceManager, loadExecutor, applyExecutor);
	}

	private static int numCustomTextures;

	public static boolean hasCustomTexture() {
		return numCustomTextures > 1;
	}

	public static CompletableFuture<Void> reloadTextures(PreparationBarrier helper, ResourceManager resourceManager, Executor loadExecutor, Executor applyExecutor) {
		RocketTexture.beginReload();
		return CompletableFuture
			.supplyAsync(() -> {
				final var customTextures = resourceManager.getResourceStack(PING_TEXTURE_ID).size();
				final var publishArrow = DirectionArrowTexture.prepareReload(resourceManager);
				final @NotNull Runnable publishRocket = RocketTexture.prepareReload(resourceManager);
				return (Runnable)() -> {
					publishArrow.run();
					publishRocket.run();
					numCustomTextures = customTextures;
				};
			}, loadExecutor)
			.thenCompose(helper::wait)
			.thenAcceptAsync(Runnable::run, applyExecutor);
	}
}
