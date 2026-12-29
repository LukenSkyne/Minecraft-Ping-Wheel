package nx.pingwheel.common.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.util.PngInfo;
import nx.pingwheel.common.diagnostics.Diagnostics;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.IOException;
import java.io.InputStream;

/** The celebration uses the first sprite frame, but Minecraft owns the standalone texture. */
@NotNullByDefault
public final class RocketTexture {
	static final @NotNull ResourceLocation ID = ResourceLocation.withDefaultNamespace("textures/item/firework_rocket.png");
	private static final @NotNull Icon FULL = new Icon(0, 0, 1, 1, 1, 1);
	private static volatile @Nullable Icon current = FULL;

	private RocketTexture() {}

	static @Nullable Icon current() {
		return current;
	}

	/** The texture manager can load the new sheet before its matching frame is ready. */
	public static void beginReload() {
		current = null;
	}

	public static @NotNull Runnable prepareReload(@NotNull ResourceProvider resources) {
		final @NotNull Icon icon = load(resources);
		return () -> current = icon;
	}

	private static @NotNull Icon load(@NotNull ResourceProvider resources) {
		try {
			@NotNull Resource resource = resources.getResourceOrThrow(ID);
			@NotNull ResourceMetadata metadata = resource.metadata();
			@Nullable AnimationMetadataSection animation = metadata.getSection(AnimationMetadataSection.SERIALIZER).orElse(null);
			if (animation == null) return FULL;

			final @NotNull PngInfo image;
			try (@NotNull InputStream stream = resource.open()) {
				image = PngInfo.fromStream(stream);
			}
			@NotNull FrameSize frame = animation.calculateFrameSize(image.width(), image.height());
			if (image.width() <= 0 || image.height() <= 0 || frame.width() <= 0 || frame.height() <= 0
				|| image.width() % frame.width() != 0 || image.height() % frame.height() != 0) {
				Diagnostics.client().atNormal().report(Level.WARN, "marker-rocket/reload", "invalid-grid",
					"The rocket image does not divide into whole animation frames. The HUD will use the full texture.",
					() -> "texture=" + ID + " image=" + image + " frame=" + frame, null);
				return FULL;
			}

			int columns = image.width() / frame.width(), rows = image.height() / frame.height();
			int index = firstFrame(animation, (long)columns * rows);
			boolean blur = metadata.getSection(TextureMetadataSection.SERIALIZER).map(TextureMetadataSection::isBlur).orElse(false);
			// With linear filtering, stop at texel centers only where another cell could bleed in.
			int insetX = blur && columns > 1 ? 1 : 0, insetY = blur && rows > 1 ? 1 : 0;
			return new Icon(index % columns * frame.width() + insetX * 0.5f, index / columns * frame.height() + insetY * 0.5f,
				frame.width() - insetX, frame.height() - insetY, image.width(), image.height());
		} catch (@NotNull IOException | RuntimeException | LinkageError | AssertionError failure) {
			Diagnostics.client().atNormal().report(Level.WARN, "marker-rocket/reload", "frame-read-failed",
				"The client could not read the rocket animation frame. The HUD will use the full texture.",
				() -> "texture=" + ID, failure);
			return FULL;
		}
	}

	/** SpriteContents uploads cell zero for implicit order or fewer than two valid explicit entries. */
	private static int firstFrame(@NotNull AnimationMetadataSection animation, long cells) {
		@NotNullByDefault
		class FrameOrder implements AnimationMetadataSection.FrameOutput {
			int first = -1;
			boolean animated;

			@Override
			public void accept(int index, int time) {
				if (time <= 0 || index < 0 || index >= cells) return;
				if (first < 0) first = index;
				else animated = true;
			}
		}
		@NotNull FrameOrder order = new FrameOrder();
		animation.forEachFrame(order);
		return order.animated ? order.first : 0;
	}

	@NotNullByDefault
	record Icon(float x, float y, int width, int height, int imageWidth, int imageHeight) {
		void blit(@NotNull GuiGraphics graphics, int size) {
			int start = size / -2;
			graphics.blit(ID, start, start, size, size, x, y, width, height, imageWidth, imageHeight);
		}

		void addQuad(@NotNull VertexConsumer vertices, @NotNull Matrix4f pose, int size) {
			int start = size / -2;
			CrosshairIndicatorBatch.texturedQuad(vertices, pose, start, start + size,
				x / imageWidth, (x + width) / imageWidth, y / imageHeight, (y + height) / imageHeight);
		}
	}
}
