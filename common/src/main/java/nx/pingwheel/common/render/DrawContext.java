package nx.pingwheel.common.render;

import lombok.Getter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiItemRenderState;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec2;
import nx.pingwheel.common.core.PingView;
import nx.pingwheel.common.math.MathUtils;
import nx.pingwheel.common.mixin.GuiGraphicsAccessor;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;

import static nx.pingwheel.common.CommonClient.Game;
import static nx.pingwheel.common.resource.ResourceConstants.ARROW_TEXTURE_ID;
import static nx.pingwheel.common.resource.ResourceConstants.PING_TEXTURE_ID;
import static nx.pingwheel.common.resource.ResourceReloadListener.hasCustomTexture;

public class DrawContext {

	private static final int SHADOW_BLACK = ARGB.color(64, 0, 0, 0);

	private GuiGraphics guiGraphics;
	@Getter
	private Matrix3x2fStack matrices;

	public DrawContext(GuiGraphics guiGraphics) {
		this.guiGraphics = guiGraphics;
		this.matrices = guiGraphics.pose();
	}

	public void renderLabel(PingView ping, Component text, float yOffset, PlayerInfo player, int color) {
		var extraWidth = (player != null) ? 10 : 0;
		var textMetrics = new Vec2(
			Game.font.width(text) + extraWidth,
			Game.font.lineHeight
		);
		var textOffset = textMetrics.scale(-0.5f).add(new Vec2(0f, textMetrics.y * yOffset));

		matrices.pushMatrix();
		matrices.translate(textOffset.x, textOffset.y);
		guiGraphics.fill(-2, -2, (int)textMetrics.x + 1, (int)textMetrics.y, applyPingOpacity(ping, SHADOW_BLACK));
		guiGraphics.drawString(Game.font, text, extraWidth, 0, applyPingOpacity(ping, color), false);

		if (player != null) {
			matrices.translate(-0.5f, -0.5f);
			renderPlayerHead(player, applyPingOpacity(ping, 0xFFFFFFFF));
		}

		matrices.popMatrix();
	}

	private void renderPlayerHead(PlayerInfo player, int color) {
		var texture = player.getSkin().body().texturePath();
		guiGraphics.blit(RenderPipelines.GUI_TEXTURED, texture, 0, 0, 8, 8, 8, 8, 64, 64, color);
		guiGraphics.blit(RenderPipelines.GUI_TEXTURED, texture, 0, 0, 40, 8, 8, 8, 64, 64, color);
	}

	public void renderPing(PingView ping, boolean drawItemIcon, int color) {
		color = applyPingOpacity(ping, color);

		if (ping.getItemStack() != null && drawItemIcon) {
			renderGuiItemModel(ping.getItemStack(), ARGB.alpha(color));
		} else if (hasCustomTexture()) {
			renderTexture(PING_TEXTURE_ID, 12, color);
		} else {
			renderDefaultPingIcon(color);
		}
	}

	private void renderGuiItemModel(ItemStack itemStack, int alpha) {
		if (alpha == 255 || itemStack.isEmpty()) {
			guiGraphics.renderItem(itemStack, -8, -8);
			return;
		}

		var model = new PingItemRenderState(alpha);
		Game.getItemModelResolver().updateForTopItem(model, itemStack, ItemDisplayContext.GUI, Game.level, Game.player, 0);
		var state = ((GuiGraphicsAccessor)guiGraphics).pingwheel$getGuiRenderState();
		state.submitItem(new GuiItemRenderState(itemStack.getItem().getName().toString(), new Matrix3x2f(matrices), model, -8, -8, null));
	}

	public void renderDefaultPingIcon(int color) {
		matrices.pushMatrix();
		MathUtils.rotateZ(matrices, (float)(Math.PI / 4f));
		matrices.translate(-2.5f, -2.5f);
		guiGraphics.fill(0, 0, 5, 5, color);
		matrices.popMatrix();
	}

	public void renderTexture(ResourceLocation texture, int size, int color) {
		final var offset = size / -2;

		guiGraphics.blit(
			RenderPipelines.GUI_TEXTURED,
			texture,
			offset,
			offset,
			0,
			0,
			size,
			size,
			size,
			size,
			color
		);
	}

	public void renderArrowIcon(PingView ping, int color) {
		renderTexture(ARROW_TEXTURE_ID, 10, applyPingOpacity(ping, color));
	}

	private static int applyPingOpacity(PingView ping, int color) {
		return ARGB.color(Math.round(ARGB.alpha(color) * ping.getOpacity()), color);
	}
}
