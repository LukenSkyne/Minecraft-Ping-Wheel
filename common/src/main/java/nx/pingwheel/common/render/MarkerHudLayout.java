package nx.pingwheel.common.render;

import net.minecraft.client.gui.Font;
import net.minecraft.world.item.ItemStack;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.math.ScreenPos;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static nx.pingwheel.common.render.DrawContext.PingIcon;

/** Per-pass sizes and text origins relative to the icon slot, before distance attenuation. */
@NotNullByDefault
final class MarkerHudLayout {
	private static final float DIAMOND_PROJECTION = (float)PingIcon.DEFAULT.projectedHalfWidth(0f, 1f);
	private static final float INLINE_GAP = 3f;

	/** Snapshot only the primary's item availability. Each pass chooses the slot from its own projection. */
	@NotNullByDefault
	enum ItemSource {
		NONE, IN_PLACE, DROP, EMPTY_DROP;

		static @NotNull ItemSource inPlace(boolean hasItemIcon) {
			return hasItemIcon ? IN_PLACE : NONE;
		}

		static @NotNull ItemSource dropped(@Nullable ItemStack stack) {
			if (stack == null) return NONE;
			return stack.isEmpty() ? EMPTY_DROP : DROP;
		}
	}

	@NotNullByDefault
	record NameLine(@NotNull PingIcon icon, float above, @Nullable PingIcon inlineItem, float inlineHalf, float lift) {
		float itemX(float backingLeft) {
			return Float.isNaN(backingLeft) ? 0f : backingLeft - INLINE_GAP - inlineHalf;
		}
	}

	final Font font;
	final float iconScale, distanceTextScale, targetTextScale, extraTextScale, authorLabelScale;
	final float distanceY, targetBottom, targetY, authorY;
	private final float firstExtraY, extraStep, itemCountLift;
	private final boolean drawItemIcon, drawItemBackplate;

	MarkerHudLayout(ClientConfig config, Font font) {
		this.font = font;
		drawItemIcon = config.isItemIconVisible();
		drawItemBackplate = config.isItemIconBackplateVisible();
		iconScale = config.getPingIconScale().floatValue();
		distanceTextScale = config.getPingDistanceTextScale().floatValue();
		targetTextScale = config.getPingTargetTextScale().floatValue();
		extraTextScale = config.getPingExtraTextScale().floatValue();
		authorLabelScale = config.getPingAuthorLabelScale().floatValue();

		// The portrait fits inside the native line and its top backing. Charge the
		// padding to the row it belongs to, not to its differently scaled neighbour.
		float height = font.lineHeight;
		float padding = Math.max(DrawContext.LABEL_TOP_PADDING, height * 0.25f);
		distanceY = -height * distanceTextScale;
		targetBottom = distanceY - padding * distanceTextScale;
		targetY = targetBottom - height * targetTextScale;
		firstExtraY = targetY - padding * targetTextScale - height * extraTextScale;
		extraStep = (height + padding) * extraTextScale;
		// Only rows above a taller count move; the name line keeps its bottom edge.
		itemCountLift = (height + padding) * Math.max(0f, extraTextScale - targetTextScale);
		authorY = padding * authorLabelScale;
	}

	@NotNull NameLine nameLine(@NotNull DrawContext context, @NotNull ScreenPos point, float factor,
		@NotNull ItemSource source, boolean hasItemCount) {
		boolean onScreenDrop = drawItemIcon && (source == ItemSource.DROP || source == ItemSource.EMPTY_DROP)
			&& context.inViewport(point);
		@NotNull PingIcon icon = icon(source != ItemSource.NONE && !onScreenDrop);
		@Nullable PingIcon inline = onScreenDrop && source == ItemSource.DROP ? icon(true) : null;
		float above = iconHalfHeight(icon, factor, context.framebufferScale, distanceTextScale);
		float half = inline == null ? 0f : inline.bodyHalfSide() * iconScale;
		return new NameLine(icon, above, inline, half, extraLift(hasItemCount, 2f * half));
	}

	private float extraLift(boolean hasItemCount, float itemHeight) {
		float textScale = hasItemCount ? Math.max(targetTextScale, extraTextScale) : targetTextScale;
		float textHeight = (font.lineHeight + DrawContext.LABEL_TOP_PADDING) * textScale;
		// The count already reserves its height. Only the excess above the shared backing lifts later rows.
		return (hasItemCount ? itemCountLift : 0f) + Math.max(0f, itemHeight - textHeight);
	}

	float extraY(int row, @NotNull NameLine name) {
		return firstExtraY - name.lift() - row * extraStep - name.above();
	}

	private @NotNull PingIcon icon(boolean hasItemIcon) {
		return DrawContext.selectPingIcon(hasItemIcon && drawItemIcon, drawItemBackplate);
	}

	float iconHalfHeight(@NotNull PingIcon icon, float distanceFactor, double framebufferScale, float adjacentTextScale) {
		float half = icon.paintedHalfSide(iconScale * distanceFactor, framebufferScale);
		if (icon == PingIcon.DEFAULT) half *= DIAMOND_PROJECTION;
		// Scale the actual footprint with the icon, but keep the spare space in
		// the original slot proportional to the smaller of the two neighbours.
		float spare = Math.max(0f, PingIcon.ITEM_WITH_BACKPLATE.bodyHalfSide() - half);
		return half * iconScale + spare * Math.min(iconScale, adjacentTextScale);
	}
}
