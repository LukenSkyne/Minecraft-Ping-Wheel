package nx.pingwheel.common.core;

import dev.ryanhcode.sable.companion.SableCompanion;
import lombok.Getter;
import net.minecraft.client.Camera;
import net.minecraft.core.Position;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.integration.ModContext;
import nx.pingwheel.common.math.Raycast;
import nx.pingwheel.common.network.PingLocationC2SPacket;
import nx.pingwheel.common.platform.IPlatformNetworkService;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

import static nx.pingwheel.common.CommonClient.Game;
import static nx.pingwheel.common.config.ClientConfig.MAX_CORRECTION_PERIOD;
import static nx.pingwheel.common.config.ClientConfig.TPS;

public class PingController {
	private PingController() {}

	private static final ClientConfig CLIENT_CONFIG = ClientConfig.HANDLER.getConfig();

	@Getter
	private static boolean pingQueued = false;
	private static int pingSequence = 0;
	private static int lastPing = 0;

	public static void revokePingAction() {
		pingQueued = false;
	}

	public static void queuePingAction() {
		pingQueued = true;
	}

	public static void pollPingAction(Camera camera) {
		if (!pingQueued || Game.level == null) return;

		pingQueued = false;
		performPingAction(camera);
	}

	public static void sendPing(Vec3 position, @Nullable UUID uuid) {
		if (Game.level == null) return;

		updatePingSequence((int)Game.level.getGameTime());
		IPlatformNetworkService.INSTANCE.sendToServer(new PingLocationC2SPacket(CLIENT_CONFIG.getChannel(), position, uuid, pingSequence, GameContext.getDimension()));
	}

	private static void performPingAction(Camera camera) {
		var cameraEntity = camera.getEntity();
		var origin = camera.getPosition();
		var direction = new Vec3(camera.getLookVector()).normalize();
		var hitResult = Raycast.traceDirectional(
			cameraEntity, origin, direction,
			Math.min(CLIENT_CONFIG.getRaycastDistance(), CLIENT_CONFIG.getPingDistance()),
			cameraEntity.isCrouching()
		);

		if (hitResult == null || hitResult.getType() == HitResult.Type.MISS) {
			if (ModContext.HasDistantHorizons) {
				final var level = Game.level;
				Raycast.traceDistantAsync(origin, direction, (distantHitResult) -> Game.execute(() -> {
					if (Game.level != level) return;

					sendPing(distantHitResult.getLocation(), null);
				}));
			}

			return;
		}

		if (ModContext.HasSable && hitResult.getType() == HitResult.Type.BLOCK) {
			var pos = hitResult.getLocation();
			var subLevelAccess = SableCompanion.INSTANCE.getContainingClient(pos);

			if (subLevelAccess != null) {
				var realPos = SableCompanion.INSTANCE.projectOutOfSubLevel(Game.level, (Position)pos);
				sendPing(realPos, null);

				return;
			}
		}

		UUID uuid = null;

		if (hitResult.getType() == HitResult.Type.ENTITY) {
			uuid = ((EntityHitResult)hitResult).getEntity().getUUID();
		}

		sendPing(hitResult.getLocation(), uuid);
	}

	private static void updatePingSequence(int time) {
		if (CLIENT_CONFIG.getCorrectionPeriod() < MAX_CORRECTION_PERIOD && time - lastPing > CLIENT_CONFIG.getCorrectionPeriod() * TPS) {
			++pingSequence;
		}

		lastPing = time;
	}
}
