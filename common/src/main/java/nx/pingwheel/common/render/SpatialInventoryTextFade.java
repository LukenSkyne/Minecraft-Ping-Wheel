package nx.pingwheel.common.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;
import nx.pingwheel.common.render.WheelRenderAttempt.Cleanup;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/** One partial row. Vanilla SEE_THROUGH applies ColorModulator after the glyph's alpha test. */
@NotNullByDefault
final class SpatialInventoryTextFade implements AutoCloseable {
	@NotNullByDefault
	record Modulator(float red, float green, float blue, float alpha) {}

	@NotNullByDefault
	record Ink(int argb, float gain) {}

	@NotNullByDefault
	record Snapshot(float red, float green, float blue, float alpha, boolean depthTest, boolean depthMask) {
		@NotNull Modulator modulate(float gain) { return new Modulator(red, green, blue, alpha * gain); }
	}

	@NotNullByDefault
	interface Host {
		@NotNull Snapshot capture();
		default @NotNull Modulator modulate(float gain) { return capture().modulate(gain); }
		void color(float red, float green, float blue, float alpha);
		void depthTest(boolean enabled);
		void depthMask(boolean enabled);
	}

	static final @NotNull Host NATIVE = new Host() {
		@Override public @NotNull Modulator modulate(float gain) {
			// Reading the CPU-side color for a label needs no GL depth queries.
			float @NotNull [] color = RenderSystem.getShaderColor();
			return new Modulator(color[0], color[1], color[2], color[3] * gain);
		}
		@Override public @NotNull Snapshot capture() {
			float @NotNull [] color = RenderSystem.getShaderColor();
			return new Snapshot(color[0], color[1], color[2], color[3], GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
				GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK));
		}
		@Override public void color(float red, float green, float blue, float alpha) {
			RenderSystem.setShaderColor(red, green, blue, alpha);
		}
		@Override public void depthTest(boolean enabled) {
			if (enabled) RenderSystem.enableDepthTest();
			else RenderSystem.disableDepthTest();
		}
		@Override public void depthMask(boolean enabled) { RenderSystem.depthMask(enabled); }
	};

	private final @NotNull Host host;
	private final @NotNull Snapshot saved;

	SpatialInventoryTextFade(@NotNull Host host) {
		this.host = host;
		this.saved = host.capture();
	}

	static @Nullable Ink ink(int color, double alpha, double fullAlpha, boolean partial) {
		// alpha already includes the visible fraction and may be boosted above 1.
		// Quantize the final result independently of the full row's font-safe byte.
		int output = WheelOpacity.alphaChannel((color >>> 24) * alpha);
		if (output == 0) return null;
		// Dividing the composed alpha back by the visible fraction can produce a
		// value slightly below 25.5, which rounds to 25 instead of 26 and flickers
		// across the native 0.1 glyph cutoff. Quantize from the full-row alpha instead.
		int vertex = Math.max(4, partial ? WheelOpacity.alphaChannel((color >>> 24) * fullAlpha) : output);
		return new Ink((vertex << 24) | (color & 0xFFFFFF), partial ? (float) output / vertex : 1f);
	}

	void apply(@NotNull Modulator color) {
		host.depthTest(false);
		host.color(color.red(), color.green(), color.blue(), color.alpha());
	}

	void afterSeeThrough() {
		// COLOR_WRITE clears to true, but NORMAL inherits the incoming depth mask.
		if (!saved.depthMask()) host.depthMask(false);
	}

	void draw(@NotNull WheelQuadBatch batch, @NotNull Font font, @NotNull FormattedCharSequence label,
		double x, double y, double scale, @NotNull Ink ink) {
		@NotNull GuiGraphics graphics = batch.graphics();
		@NotNull PoseStack pose = graphics.pose();
		pose.pushPose();
		try (@NotNull Cleanup pop = pose::popPose) {
			pose.translate(x, y, 0);
			pose.scale((float) scale, (float) scale, 1);
			// A managed clip change can enable depth. Font texture changes can submit
			// early, so establish both prerequisites before asking for the first glyph.
			apply(saved.modulate(ink.gain()));
			font.drawInBatch(label, 0, 0, ink.argb(), false,
				pose.last().pose(), graphics.bufferSource(), Font.DisplayMode.SEE_THROUGH, 0, 15728880);
			batch.hardFlush(); // Only a complete label, still inside its clip and modulation.
		}
	}

	@Override public void close() {
		// SEE_THROUGH's color-only write mask clears to true, and GuiGraphics.flush enables depth.
		try (@NotNull Cleanup test = () -> host.depthTest(saved.depthTest());
			@NotNull Cleanup mask = () -> host.depthMask(saved.depthMask())) {
			host.color(saved.red(), saved.green(), saved.blue(), saved.alpha());
		}
	}
}
