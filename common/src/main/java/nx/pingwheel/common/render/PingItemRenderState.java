package nx.pingwheel.common.render;

import lombok.Getter;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.util.ARGB;

public final class PingItemRenderState extends TrackingItemStackRenderState {
	@Getter
	private final int premultipliedColor;

	public PingItemRenderState(int alpha) {
		this.premultipliedColor = ARGB.color(alpha, alpha, alpha, alpha);
	}
}
