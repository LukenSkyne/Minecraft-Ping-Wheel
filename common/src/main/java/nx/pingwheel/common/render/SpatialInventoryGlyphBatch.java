package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import nx.pingwheel.common.render.SpatialInventoryTextFade.Ink;
import nx.pingwheel.common.render.SpatialInventoryTextFade.Modulator;
import nx.pingwheel.common.render.WheelRenderAttempt.Cleanup;
import nx.pingwheel.common.render.WheelRenderAttempt.Stage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** One unmanaged inventory page. Only complete, posed glyph data can cross an icon or a fill. */
@NotNullByDefault
final class SpatialInventoryGlyphBatch implements SpatialOverlayRenderer.FillPainter {
	private static final int MAX_VERTICES = 16_384;
	private static final int MAX_RUNS = 512;
	private final @NotNull WheelQuadBatch batch;
	private final @NotNull Font font;
	private final SpatialInventoryTextFade.@NotNull Host host;
	private final @NotNull Vertices vertices = new Vertices();
	private final @NotNull List<@NotNull Group> groups = new ArrayList<>();
	private int characters, runs, previousGroup;
	private @Nullable RenderType page;

	SpatialInventoryGlyphBatch(@NotNull WheelQuadBatch batch, @NotNull Font font, SpatialInventoryTextFade.@NotNull Host host) {
		this.batch = batch;
		this.font = font;
		this.host = host;
	}

	void draw(@NotNull FormattedCharSequence label, double x, double y, double scale, @NotNull Clip clip,
		@NotNull Ink ink, boolean partial) {
		// Reserve between labels, never inside Font.drawInBatch. At most a bold pair,
		// underline and strike per character, and one final page for all effects.
		characters = 0;
		label.accept((int index, @NotNull Style style, int code) -> ++characters < MAX_RUNS);
		boolean fits = characters < MAX_RUNS;
		if (!fits || runs + characters + 1 > MAX_RUNS || vertices.count + characters * 16 > MAX_VERTICES) drain();
		Font.@NotNull DisplayMode mode = partial ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL;
		@NotNull Modulator color = host.modulate(ink.gain());
		@NotNull PoseStack pose = batch.graphics().pose();
		pose.pushPose();
		try (@NotNull Cleanup pop = pose::popPose) {
			pose.translate(x, y, 0);
			pose.scale((float) scale, (float) scale, 1);
			if (!fits) {
				// A single unusually long label uses the original host route and clip.
				batch.beforeInventoryClip();
				try (@NotNull SpatialInventoryTextFade state = new SpatialInventoryTextFade(host)) {
					SpatialOverlayRenderer.clipped(batch, clip, () -> {
						state.apply(color);
						font.drawInBatch(label, 0, 0, ink.argb(), false, pose.last().pose(), batch.graphics().bufferSource(), mode, 0, 15728880);
						batch.hardFlush();
					});
				}
				return;
			}
			previousGroup = -1;
			font.drawInBatch(label, 0, 0, ink.argb(), false, pose.last().pose(), (@NotNull RenderType type) -> {
				if (page != type) {
					finishRun(clip, mode, color);
					page = type;
				}
				return vertices;
			}, mode, 0, 15728880);
			finishRun(clip, mode, color);
		}
	}

	private void finishRun(@NotNull Clip clip, Font.@NotNull DisplayMode mode, @NotNull Modulator color) {
		if (page == null) return;
		@NotNull RenderType type = page;
		page = null;
		if (vertices.start == vertices.count) return;
		@NotNull Run run = vertices.finish(clip);
		runs++;
		// Never cross a previous page of THIS label (including A -> B -> A and
		// effects). Sorted uploads must not interleave overlapping labels either.
		for (int i = groups.size() - 1; i > previousGroup; i--) {
			@NotNull Group group = groups.get(i);
			if (group.overlaps(run.visible())) break;
			if (group.type == type && group.mode == mode && group.color.equals(color)
				&& type.mode() == VertexFormat.Mode.QUADS && type.canConsolidateConsecutiveGeometry() && group.append(run)) {
				previousGroup = i;
				return;
			}
		}
		previousGroup = groups.size();
		groups.add(new Group(type, mode, color, run));
	}

	void beforeSlot(@NotNull Clip clip) {
		for (@NotNull Group group : groups) {
			if (group.overlaps(clip)) {
				drain();
				return;
			}
		}
	}

	@Override public void fill(int left, int top, int right, int bottom, int argb) {
		if (!groups.isEmpty()) {
			@NotNull Matrix4f pose = batch.graphics().pose().last().pose();
			vertices.include(pose, left, top);
			vertices.include(pose, right, top);
			vertices.include(pose, left, bottom);
			vertices.include(pose, right, bottom);
			beforeSlot(vertices.bounds());
		}
		batch.fill(left, top, right, bottom, argb);
	}

	void drain() {
		if (groups.isEmpty()) return;
		try (@NotNull SpatialInventoryTextFade state = new SpatialInventoryTextFade(host)) {
			batch.beforeInventoryClip();
			int first = 0;
			while (first < groups.size()) first = submit(first, state);
		} catch (RuntimeException | Error failure) {
			// Deferred work does not belong to the icon, row or node that caused the drain.
			batch.abortInventory();
			if (batch.attempt.stage == Stage.CLIP) batch.attempt.plan(Stage.CLIP);
			else batch.attempt.submitting();
			throw failure;
		}
		discard();
	}

	/** Consecutive pages can share state even when overlapping ink forbids merging their meshes. */
	private int submit(int first, @NotNull SpatialInventoryTextFade state) {
		@NotNull Group head = groups.get(first);
		@NotNull Clip visible = head.visible, limits = head.limits;
		int end = first + 1;
		while (end < groups.size()) {
			@NotNull Group next = groups.get(end);
			if (head.mode != next.mode || !head.color.equals(next.color)
				|| !limits.contains(next.visible) || !next.limits.contains(visible)) break;
			visible = visible.union(next.visible);
			limits = limits.intersection(next.limits);
			end++;
		}
		int stop = end;
		SpatialOverlayRenderer.clipped(batch, visible, () -> {
			if (head.mode == Font.DisplayMode.NORMAL && first > 0 && groups.get(first - 1).mode == Font.DisplayMode.SEE_THROUGH) {
				state.afterSeeThrough();
			}
			state.apply(head.color);
			MultiBufferSource.@NotNull BufferSource buffers = batch.graphics().bufferSource();
			for (int i = first; i < stop; i++) {
				@NotNull Group group = groups.get(i);
				@NotNull VertexConsumer target = buffers.getBuffer(group.type);
				for (@NotNull Run run : group.members) vertices.replay(run, target);
				// The host started empty and only this route was borrowed. End even a
				// fixed page in order, without scanning all fixed queues or re-enabling
				// depth between pages. Keep the final GUI barrier inside the last clip.
				if (i + 1 < groups.size()) buffers.endBatch(group.type);
				else batch.hardFlush();
			}
		});
		return end;
	}

	void discard() {
		groups.clear();
		runs = vertices.start = vertices.count = 0;
		page = null;
	}

	@NotNullByDefault
	record Clip(int left, int top, int right, int bottom) {
		boolean overlaps(@NotNull Clip other) {
			return left < other.right && right > other.left && top < other.bottom && bottom > other.top;
		}

		boolean contains(@NotNull Clip other) {
			return left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom;
		}

		@NotNull Clip intersection(@NotNull Clip other) {
			return new Clip(Math.max(left, other.left), Math.max(top, other.top), Math.min(right, other.right), Math.min(bottom, other.bottom));
		}

		@NotNull Clip union(@NotNull Clip other) {
			return new Clip(Math.min(left, other.left), Math.min(top, other.top), Math.max(right, other.right), Math.max(bottom, other.bottom));
		}
	}

	@NotNullByDefault
	private record Run(int start, int end, @NotNull Clip visible, @NotNull Clip limits) {}

	@NotNullByDefault
	private static final class Group {
		final @NotNull RenderType type;
		final Font.@NotNull DisplayMode mode;
		final @NotNull Modulator color;
		final @NotNull List<@NotNull Run> members = new ArrayList<>(1);
		@NotNull Clip visible, limits;

		Group(@NotNull RenderType type, Font.@NotNull DisplayMode mode, @NotNull Modulator color, @NotNull Run run) {
			this.type = type;
			this.mode = mode;
			this.color = color;
			visible = run.visible();
			limits = run.limits();
			members.add(run);
		}

		boolean overlaps(@NotNull Clip area) {
			if (!visible.overlaps(area)) return false;
			for (@NotNull Run run : members) if (run.visible().overlaps(area)) return true;
			return false;
		}

		boolean append(@NotNull Run run) {
			if (!limits.contains(run.visible()) || !run.limits().contains(visible)) return false;
			visible = visible.union(run.visible());
			limits = limits.intersection(run.limits());
			members.add(run);
			return true;
		}
	}

	/** Vanilla BakedGlyph and its effects both write POSITION_COLOR_TEX_LIGHTMAP quads. */
	@NotNullByDefault
	private static final class Vertices implements VertexConsumer {
		private static final int STRIDE = 7;
		private int @NotNull [] data = new int[512 * STRIDE];
		private final @NotNull Vector3f position = new Vector3f();
		private int start, count, offset;
		private float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
		private float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;

		private void include(@NotNull Matrix4f pose, int x, int y) {
			pose.transformPosition(x, y, 0, position);
			include(position.x(), position.y());
		}

		private void include(float x, float y) {
			if (!Float.isFinite(x) || !Float.isFinite(y)) {
				minX = minY = Float.NEGATIVE_INFINITY;
				maxX = maxY = Float.POSITIVE_INFINITY;
				return;
			}
			minX = Math.min(minX, x);
			maxX = Math.max(maxX, x);
			minY = Math.min(minY, y);
			maxY = Math.max(maxY, y);
		}

		private @NotNull Clip bounds() {
			@NotNull Clip result = new Clip((int) Math.floor(minX), (int) Math.floor(minY), (int) Math.ceil(maxX), (int) Math.ceil(maxY));
			minX = minY = Float.POSITIVE_INFINITY;
			maxX = maxY = Float.NEGATIVE_INFINITY;
			return result;
		}

		private @NotNull Run finish(@NotNull Clip clip) {
			if ((count - start) % 4 != 0) throw new IllegalStateException("Incomplete inventory glyph quad");
			int first = start;
			start = count;
			@NotNull Clip ink = bounds();
			if (!ink.overlaps(clip)) return new Run(first, count, clip, clip);
			// P intersect G must equal P intersect C. A cut edge is locked; an
			// uncut edge can expand arbitrarily, but never shrink past visible ink.
			@NotNull Clip limits = new Clip(ink.left < clip.left ? clip.left : Integer.MIN_VALUE,
				ink.top < clip.top ? clip.top : Integer.MIN_VALUE, ink.right > clip.right ? clip.right : Integer.MAX_VALUE,
				ink.bottom > clip.bottom ? clip.bottom : Integer.MAX_VALUE);
			return new Run(first, count, ink.intersection(clip), limits);
		}

		@Override public @NotNull VertexConsumer addVertex(@NotNull Matrix4f pose, float x, float y, float z) {
			pose.transformPosition(x, y, z, position);
			return addVertex(position.x(), position.y(), position.z());
		}

		@Override public @NotNull VertexConsumer addVertex(float x, float y, float z) {
			if (count == MAX_VERTICES) throw new IllegalStateException("Inventory glyph budget exceeded");
			offset = count++ * STRIDE;
			if (offset == data.length) data = Arrays.copyOf(data, data.length * 2);
			include(x, y);
			data[offset] = Float.floatToRawIntBits(x);
			data[offset + 1] = Float.floatToRawIntBits(y);
			data[offset + 2] = Float.floatToRawIntBits(z);
			return this;
		}

		@Override public @NotNull VertexConsumer setColor(int red, int green, int blue, int alpha) {
			data[offset + 3] = alpha << 24 | red << 16 | green << 8 | blue;
			return this;
		}

		@Override public @NotNull VertexConsumer setUv(float u, float v) {
			data[offset + 4] = Float.floatToRawIntBits(u);
			data[offset + 5] = Float.floatToRawIntBits(v);
			return this;
		}

		@Override public @NotNull VertexConsumer setUv2(int u, int v) {
			data[offset + 6] = (u & 0xFFFF) | v << 16;
			return this;
		}

		@Override public @NotNull VertexConsumer setUv1(int u, int v) { throw new UnsupportedOperationException("Glyph overlay"); }
		@Override public @NotNull VertexConsumer setNormal(float x, float y, float z) { throw new UnsupportedOperationException("Glyph normal"); }

		private void replay(@NotNull Run run, @NotNull VertexConsumer target) {
			for (int i = run.start * STRIDE; i < run.end * STRIDE; i += STRIDE) {
				target.addVertex(Float.intBitsToFloat(data[i]), Float.intBitsToFloat(data[i + 1]), Float.intBitsToFloat(data[i + 2]))
					.setColor(data[i + 3]).setUv(Float.intBitsToFloat(data[i + 4]), Float.intBitsToFloat(data[i + 5])).setLight(data[i + 6]);
			}
		}
	}
}
