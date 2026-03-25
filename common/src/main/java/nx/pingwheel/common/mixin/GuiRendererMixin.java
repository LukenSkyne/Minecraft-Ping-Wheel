package nx.pingwheel.common.mixin;

import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import nx.pingwheel.common.render.PingItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
	@ModifyConstant(method = "submitBlitFromItemAtlas", constant = @Constant(intValue = -1), require = 0)
	private int pingwheel$applyItemOpacity(int color, GuiItemRenderState state, GuiItemAtlas.SlotView slotView) {
		return state.itemStackRenderState() instanceof PingItemRenderState ping ? ping.getPremultipliedColor() : color;
	}
}
