package nx.pingwheel.common.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import lombok.Getter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec2;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.math.MathUtils;
import nx.pingwheel.common.math.ScreenPos;
import nx.pingwheel.common.render.RenderColorPolicy.LabelColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;

import static nx.pingwheel.common.resource.ResourceConstants.PING_TEXTURE_ID;
import static nx.pingwheel.common.resource.ResourceReloadListener.hasCustomTexture;

@NotNullByDefault
public class DrawContext {

	static final int ARROW_ICON_SIZE = 10;
	static final int MARKER_STROKE_WIDTH = 1;
	static final int LABEL_TOP_PADDING = 2;
	private static final int LABEL_LEFT_PADDING = 2, LABEL_RIGHT_PADDING = 1;
	static final int ARROW_BODY_HALF_SIDE = ARROW_ICON_SIZE / 2;
	static final int ARROW_PAINT_HALF_SIDE = ARROW_BODY_HALF_SIDE + MARKER_STROKE_WIDTH;
	static final double LOCAL_STROKE_ONLY = Double.POSITIVE_INFINITY;
	private static final int SHADOW_BLACK = FastColor.ARGB32.color(64, 0, 0, 0);

	private final GuiGraphics guiGraphics;
	private final MarkerItemPainter markerItemPainter;
	final double framebufferScale;
	private final @Nullable MarkerHudBatch hudBatch;
	@Getter
	private final PoseStack matrices;

	public DrawContext(GuiGraphics guiGraphics) {
		this(guiGraphics, DrawContext::renderGuiItemModel);
	}

	DrawContext(GuiGraphics guiGraphics, MarkerItemPainter markerItemPainter) {
		this(guiGraphics, markerItemPainter, LOCAL_STROKE_ONLY);
	}

	DrawContext(GuiGraphics guiGraphics, MarkerItemPainter markerItemPainter, double framebufferScale) {
		this(guiGraphics, markerItemPainter, framebufferScale, null);
	}

	DrawContext(GuiGraphics guiGraphics, MarkerItemPainter markerItemPainter, double framebufferScale,
		@Nullable MarkerHudBatch hudBatch) {
		this.guiGraphics = guiGraphics;
		this.markerItemPainter = markerItemPainter;
		this.framebufferScale = framebufferScale;
		this.hudBatch = hudBatch;
		this.matrices = guiGraphics.pose();
	}

	static float visibleStrokeWidth(double localScale, double framebufferScale) {
		final var minimum = 1.0 / (Math.abs(localScale) * framebufferScale);
		return minimum > MARKER_STROKE_WIDTH && minimum < Float.MAX_VALUE ? (float)minimum : MARKER_STROKE_WIDTH;
	}

	/** Both marker passes receive forward projections. Use the full GUI, not a pointer's safe area or clip. */
	boolean inViewport(@NotNull ScreenPos point) {
		return point.isInBounds(Vec2.ZERO, new Vec2(guiGraphics.guiWidth(), guiGraphics.guiHeight()));
	}

	void renderLabel(Font font, Component text, float y, float scale, @Nullable PlayerInfo player, int color) {
		renderLabel(font, text, y, scale, player, RenderColorPolicy.originalText(color), null);
	}

	/** Returns whether a label was drawn; a measurement or preparation failure omits only this row. */
	boolean renderLabel(@NotNull Font font, @NotNull Component text, float y, float scale, @Nullable PlayerInfo player,
		@NotNull LabelColor color, @Nullable Consumer<@NotNull Throwable> onMeasureFailure) {
		return !Float.isNaN(renderLabelLeft(font, text, y, scale, player, color, onMeasureFailure));
	}

	/** Returns the backing's left edge in parent coordinates, or NaN if preparation failed. */
	float renderLabelLeft(@NotNull Font font, @NotNull Component text, float y, float scale, @Nullable PlayerInfo player,
		@NotNull LabelColor color, @Nullable Consumer<@NotNull Throwable> onMeasureFailure) {
		final @Nullable LabelPart label = prepareLabel(font, text, y, color, onMeasureFailure);
		if (label == null) return Float.NaN;
		int extraWidth = player != null ? 10 : 0;
		int width = label.width() + extraWidth;
		float x = -0.5f * width * scale;

		matrices.pushPose();
		try {
			matrices.translate(x, y, 0);
			matrices.scale(scale, scale, 1f);
			fill(hudBatch, -LABEL_LEFT_PADDING, -LABEL_TOP_PADDING, width + LABEL_RIGHT_PADDING, font.lineHeight, SHADOW_BLACK);
			drawText(font, label, extraWidth);

			if (player != null) {
				matrices.translate(-0.5, -0.5, 0);
				renderPlayerHead(player);
			}
		} finally {
			matrices.popPose();
		}
		return x - LABEL_LEFT_PADDING * scale;
	}

	/** Returns the shared backing's left edge. If either part fails, draw neither and return NaN. */
	float renderLabelWithSuffix(@NotNull Font font, float bottom,
		@NotNull Component name, float nameScale, @NotNull LabelColor nameColor,
		@NotNull Component suffix, float suffixScale, @NotNull LabelColor suffixColor) {
		float nameY = bottom - font.lineHeight * nameScale;
		float suffixY = bottom - font.lineHeight * suffixScale;
		final @Nullable LabelPart first = prepareLabel(font, name, nameY, nameColor, null);
		if (first == null) return Float.NaN;
		final @Nullable LabelPart second = prepareLabel(font, suffix, suffixY, suffixColor, null);
		if (second == null) return Float.NaN;

		float nameWidth = first.width() * nameScale;
		float halfWidth = (nameWidth + second.width() * suffixScale) * 0.5f;
		float lineScale = Math.max(nameScale, suffixScale);
		float halfBacking = halfWidth + (LABEL_LEFT_PADDING + LABEL_RIGHT_PADDING) * 0.5f * lineScale;
		fill(hudBatch, -halfBacking, Math.min(nameY, suffixY) - LABEL_TOP_PADDING * lineScale, halfBacking, bottom, SHADOW_BLACK);
		drawScaledText(font, first, -halfWidth, nameY, nameScale);
		drawScaledText(font, second, nameWidth - halfWidth, suffixY, suffixScale);
		return -halfBacking;
	}

	@NotNullByDefault
	private record LabelPart(int width, @NotNull FormattedCharSequence text, int color) {}

	private @Nullable LabelPart prepareLabel(@NotNull Font font, @NotNull Component text, float y,
		@NotNull LabelColor color, @Nullable Consumer<@NotNull Throwable> onMeasureFailure) {
		try {
			int width = font.width(text);
			final @NotNull FormattedCharSequence visual = text.getVisualOrderText();
			int textColor = color.mode() == RenderColorPolicy.Mode.PRESERVE_COLORED && hasExplicitColor(visual)
				? RenderColorPolicy.targetTextColor() : color.argb();
			final @NotNull FormattedCharSequence ordered = color.mode() == RenderColorPolicy.Mode.OVERRIDE
				? (@NotNull FormattedCharSink sink) -> visual.accept(new UniformColorSink(sink)) : visual;
			return new LabelPart(width, ordered, textColor);
		} catch (@NotNull RuntimeException | LinkageError | AssertionError failure) {
			if (onMeasureFailure != null) {
				onMeasureFailure.accept(failure);
				return null;
			}
			if (!(markerItemPainter instanceof MarkerHudDraw draw) || draw.view == null) throw failure;
			MarkerHudDraw.Preparation.LABEL.failed(failure, () -> draw.view.diagnosticContext() + " rowY=" + y);
			return null;
		}
	}

	private void drawScaledText(@NotNull Font font, @NotNull LabelPart label, float x, float y, float scale) {
		matrices.pushPose();
		try {
			matrices.translate(x, y, 0);
			matrices.scale(scale, scale, 1f);
			drawText(font, label, 0);
		} finally {
			matrices.popPose();
		}
	}

	private void drawText(@NotNull Font font, @NotNull LabelPart label, int x) {
		if (hudBatch == null) guiGraphics.drawString(font, label.text(), x, 0, label.color(), false);
		else hudBatch.text(matrices.last().pose(), font, label.text(), x, label.color());
	}

	/** Vanilla's default Language and forward sequences disagree on the return value for early exit. */
	private static boolean hasExplicitColor(FormattedCharSequence text) {
		final var probe = new ExplicitColorProbe();
		text.accept(probe);
		return probe.found;
	}

	@NotNullByDefault
	private static final class ExplicitColorProbe implements FormattedCharSink {
		private boolean found;

		@Override
		public boolean accept(int index, Style style, int codePoint) {
			if (style.getColor() != null) found = true;
			return !found;
		}
	}

	/** Let the font use the draw color, removing only explicit RGB from each run of the cached text. */
	@NotNullByDefault
	private static final class UniformColorSink implements FormattedCharSink {
		private final FormattedCharSink sink;
		private Style lastStyle = Style.EMPTY;
		private Style mappedStyle = Style.EMPTY;

		UniformColorSink(FormattedCharSink sink) {
			this.sink = sink;
		}

		@Override
		public boolean accept(int index, Style style, int codePoint) {
			if (style.getColor() == null) return sink.accept(index, style, codePoint);
			if (style != lastStyle) {
				lastStyle = style;
				mappedStyle = style.withColor((@Nullable TextColor) null);
			}
			return sink.accept(index, mappedStyle, codePoint);
		}
	}

	public void renderPlayerHead(PlayerInfo player) {
		final ResourceLocation texture;
		try {
			texture = player.getSkin().texture();
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			if (!(markerItemPainter instanceof MarkerHudDraw draw) || draw.view == null) throw failure;
			MarkerHudDraw.Preparation.PORTRAIT.failed(failure, draw.view::diagnosticContext);
			return;
		}
		if (hudBatch != null) {
			hudBatch.portrait(matrices.last().pose(), texture);
			return;
		}
		RenderSystem.enableBlend();
		guiGraphics.blit(texture, 0, 0, 0, 8, 8, 8, 8, 64, 64);
		guiGraphics.blit(texture, 0, 0, 0, 40, 8, 8, 8, 64, 64); // Overlay (hat)
		RenderSystem.disableBlend();
	}

	static PingIcon selectPingIcon(@Nullable ItemStack itemStack, boolean drawItemIcon, boolean drawItemBackplate) {
		return selectPingIcon(itemStack != null && drawItemIcon, drawItemBackplate);
	}

	static PingIcon selectPingIcon(boolean useItem, boolean drawItemBackplate) {
		if (useItem) {
			return drawItemBackplate ? PingIcon.ITEM_WITH_BACKPLATE : PingIcon.ITEM;
		}
		return hasCustomTexture() ? PingIcon.TEXTURE : PingIcon.DEFAULT;
	}

	public void renderPing(@Nullable ItemStack itemStack, boolean drawItemIcon, int color) {
		final var drawItemBackplate = drawItemIcon && itemStack != null
			&& ClientConfig.HANDLER.getConfig().isItemIconBackplateVisible();
		renderPing(itemStack, drawItemIcon, drawItemBackplate, color);
	}

	public void renderPing(@Nullable ItemStack itemStack, boolean drawItemIcon, boolean drawItemBackplate, int color) {
		renderPing(itemStack, selectPingIcon(itemStack, drawItemIcon, drawItemBackplate), color);
	}

	void renderPing(@Nullable ItemStack itemStack, PingIcon icon, int color) {
		renderPing(itemStack, icon, color, null);
	}

	void renderPing(@Nullable ItemStack itemStack, PingIcon icon, int color, @Nullable MarkerPrimitives batch) {
		final @Nullable MarkerPrimitives sink = batch != null ? batch : hudBatch;
		switch (icon) {
			case ITEM, ITEM_WITH_BACKPLATE -> renderMarkerItem(Objects.requireNonNull(itemStack),
				icon == PingIcon.ITEM_WITH_BACKPLATE ? RenderColorPolicy.itemBackplateColor(color) : 0, sink);
			case TEXTURE -> {
				if (sink == null) renderTexture(PING_TEXTURE_ID, icon.size, color);
				else sink.texture(matrices.last().pose(), icon.size, color);
			}
			case DEFAULT -> renderDefaultPingIcon(color, sink);
		}
	}

	private void renderMarkerItem(ItemStack stack, int backplateArgb, @Nullable MarkerPrimitives sink) {
		if (stack.isEmpty()) return;
		if (sink != null) {
			paintMarkerItem(sink, stack, backplateArgb);
			return;
		}
		// A standalone native item still needs a guarded pass when no backplate is shown.
		try (var pass = new MarkerHudBatch(guiGraphics, CrosshairIndicatorBatch::submitMesh, CrosshairIndicatorBatch.NATIVE_DEPTH)) {
			paintMarkerItem(pass, stack, backplateArgb);
		}
	}

	private void paintMarkerItem(MarkerPrimitives pass, ItemStack stack, int backplateArgb) {
		pass.beforeItem(matrices.last().pose(), backplateArgb);
		markerItemPainter.draw(this, stack);
	}

	public void renderGuiItemModel(ItemStack itemStack) {
		final var offset = -PingIcon.ITEM.size / 2;
		final var callerPose = matrices.last();
		matrices.pushPose();
		try {
			// Vanilla adds 150 for every model, but only applies guiOffset to GUI-3D models.
			matrices.translate(0f, 0f, -150f);
			guiGraphics.renderItem(itemStack, offset, offset, 0, 0);
		} finally {
			// The native path can throw after pushing its own pose.
			while (matrices.last() != callerPose && !matrices.clear()) {
				matrices.popPose();
			}
		}
	}

	public void renderDefaultPingIcon(int color) {
		renderDefaultPingIcon(color, hudBatch);
	}

	private void renderDefaultPingIcon(int color, @Nullable MarkerPrimitives batch) {
		final var icon = PingIcon.DEFAULT;
		final var size = icon.size;
		final var stroke = visibleStrokeWidth(localScale(), framebufferScale);
		final var bodyHalf = icon.bodyHalfSide();
		final var paintedHalf = bodyHalf + stroke;
		final var min = bodyHalf - paintedHalf;
		final var max = bodyHalf + paintedHalf;
		final var inverse = RenderColorPolicy.inverseMarkerColor(color);
		// At small scales cover a whole neighboring pixel with proportional alpha.
		final var rim = stroke == MARKER_STROKE_WIDTH ? inverse : (inverse & 0x00FFFFFF)
			| (Math.round(FastColor.ARGB32.alpha(inverse) * MARKER_STROKE_WIDTH / stroke) << 24);
		matrices.pushPose();
		try {
			MathUtils.rotateZ(matrices, icon.rotation);
			matrices.translate(-bodyHalf, -bodyHalf, 0f);
			// The four rim strips meet but do not cover the body or each other.
			fill(batch, min, min, max, 0, rim);
			fill(batch, min, size, max, max, rim);
			fill(batch, min, 0, 0, size, rim);
			fill(batch, size, 0, max, size, rim);
			if (batch == null) guiGraphics.fill(0, 0, size, size, color);
			else batch.fill(matrices.last().pose(), 0, 0, size, size, color);
		} finally {
			matrices.popPose();
		}
	}

	private void fill(@Nullable MarkerPrimitives batch, float left, float top, float right, float bottom, int color) {
		if (batch != null) {
			batch.fill(matrices.last().pose(), left, top, right, bottom, color);
		} else if (left == (int)left && top == (int)top && right == (int)right && bottom == (int)bottom) {
			guiGraphics.fill((int)left, (int)top, (int)right, (int)bottom, color);
		} else {
			// GuiGraphics.fill uses integer inputs. Use its native GUI buffer and
			// allow fractional local extents through the pose instead.
			matrices.pushPose();
			try {
				matrices.translate(left, top, 0f);
				matrices.scale(right - left, bottom - top, 1f);
				guiGraphics.fill(0, 0, 1, 1, color);
			} finally {
				matrices.popPose();
			}
		}
	}

	public void renderTexture(ResourceLocation texture, int size, int color) {
		final var offset = size / -2;
		final float a = FastColor.ARGB32.alpha(color) / 255f;
		final float r = FastColor.ARGB32.red(color) / 255f;
		final float g = FastColor.ARGB32.green(color) / 255f;
		final float b = FastColor.ARGB32.blue(color) / 255f;

		RenderSystem.setShaderColor(r, g, b, a);
		RenderSystem.enableBlend();

		try {
			guiGraphics.blit(
				texture,
				offset,
				offset,
				0,
				0,
				0,
				size,
				size,
				size,
				size
			);
		} finally {
			RenderSystem.disableBlend();
			RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
		}
	}

	public void renderArrowIcon(int color) {
		renderArrowIcon(color, null);
	}

	void renderArrowIcon(int color, @Nullable MarkerPrimitives batch) {
		renderArrowIcon(color, batch, ARROW_BODY_HALF_SIDE + visibleStrokeWidth(localScale(), framebufferScale));
	}

	void renderArrowIcon(int color, @Nullable MarkerPrimitives batch, float halfSide) {
		final @Nullable MarkerPrimitives sink = batch != null ? batch : hudBatch;
		if (sink == null) DirectionArrowTexture.draw(matrices.last().pose(), color, halfSide);
		else sink.arrow(matrices.last().pose(), color, halfSide);
	}

	private double localScale() {
		final var basis = matrices.last().pose();
		return Math.hypot(basis.m00(), basis.m01());
	}

	@NotNullByDefault
	@FunctionalInterface
	interface MarkerItemPainter {
		void draw(DrawContext context, ItemStack stack);
	}

	@NotNullByDefault
	enum PingIcon {
		ITEM(16, 0f, 0),
		ITEM_WITH_BACKPLATE(18, 0f, 0),
		TEXTURE(12, 0f, 0),
		DEFAULT(5, (float)(Math.PI / 4.0), MARKER_STROKE_WIDTH);

		private final int size;
		private final float rotation;
		private final int stroke;

		PingIcon(int size, float rotation, int stroke) {
			this.size = size;
			this.rotation = rotation;
			this.stroke = stroke;
		}

		float paintedHalfSide() {
			return paintedHalfSide(1f, LOCAL_STROKE_ONLY);
		}

		float paintedHalfSide(float iconScale, double framebufferScale) {
			return bodyHalfSide() + (stroke == 0 ? 0 : visibleStrokeWidth(iconScale, framebufferScale));
		}

		float bodyHalfSide() {
			return size * 0.5f;
		}

		float rotation() {
			return rotation;
		}

		double projectedHalfWidth(float bearing) {
			return projectedHalfWidth(bearing, paintedHalfSide());
		}

		double projectedHalfWidth(float bearing, float halfSide) {
			final var localBearing = (double)bearing - rotation;
			return halfSide * (Math.abs(Math.cos(localBearing)) + Math.abs(Math.sin(localBearing)));
		}
	}
}
