package nx.pingwheel.common.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import static nx.pingwheel.common.resource.ResourceConstants.PING_TEXTURE_ID;

/** One native clip; flat lanes span pointers until an overlapping backplate needs them. */
@NotNullByDefault
final class CrosshairIndicatorBatch implements MarkerPrimitives, AutoCloseable {

	private static final int MAX_TRACKED_QUADS = 64;
	static final RenderType ARROWS = new ArrowType();
	static final @NotNull TexturedType ICONS = new TexturedType("pingforit_crosshair_icons", PING_TEXTURE_ID);
	static final DepthAccess NATIVE_DEPTH = new DepthAccess() {
		@Override public boolean enabled() { return GL11.glIsEnabled(GL11.GL_DEPTH_TEST); }
		@Override public int function() { return GL11.glGetInteger(GL11.GL_DEPTH_FUNC); }
		@Override public boolean writeEnabled() { return GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK); }
		@Override public void write(boolean enabled) { RenderSystem.depthMask(enabled); }
		@Override public void restore(boolean enabled, int function) {
			try { RenderSystem.depthFunc(function); }
			finally {
				if (enabled) RenderSystem.enableDepthTest();
				else RenderSystem.disableDepthTest();
			}
		}
	};

	private final GuiGraphics graphics;
	private final DirectionIndicatorGeometry.CrosshairClip clip;
	private final MeshSubmitter submit;
	private final MarkerHudPass pass;
	private final FloatArrayList pendingBounds = new FloatArrayList();
	private final Vector3f min = new Vector3f(), max = new Vector3f();
	private boolean boundsIncomplete;
	private @Nullable Lane solid;
	private @Nullable Int2ObjectLinkedOpenHashMap<Lane> icons;
	private @Nullable Int2ObjectLinkedOpenHashMap<Lane> arrows;
	private boolean active;
	private boolean closed;

	CrosshairIndicatorBatch(GuiGraphics graphics, DirectionIndicatorGeometry.CrosshairClip clip,
		MeshSubmitter submit, DepthAccess depth) {
		this.graphics = graphics;
		this.clip = clip;
		this.submit = submit;
		this.pass = new MarkerHudPass(depth);
	}

	void begin() {
		if (closed) throw new IllegalStateException("Crosshair batch is closed");
		if (active) return;
		try {
			// Managed GuiGraphics flushes before a native scissor change, unmanaged does not.
			// Drain once here for both callers rather than changing vanilla's managed flag.
			pass.begin(graphics);
			active = true; // Native enableScissor pushes before it applies the new rectangle.
			graphics.enableScissor(clip.left(), clip.top(), clip.right(), clip.bottom());
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			// Host flush and clip opening belong to the batch boundary, before any pointer geometry exists.
			MarkerHudDraw.attributeSubmissionFailure(submit);
			throw failure;
		}
	}

	@Override
	public void beforeItem(Matrix4f pose, int backplateArgb) {
		begin();
		// The plate writes no depth. Older quads deferred across it would paint over
		// the translucent background wherever the native item leaves a hole.
		if (backplateArgb >>> 24 != 0 && overlapsPlate(pose)) submit();
		pass.beforeItem(pose, backplateArgb, submit);
	}

	private void track(Matrix4f pose, float left, float top, float right, float bottom) {
		// Bound the search without splitting flat lanes: only the next visible plate needs a drain.
		if (boundsIncomplete) return;
		if (pendingBounds.size() >= 4 * MAX_TRACKED_QUADS || !transformBounds(pose, left, top, right, bottom)) {
			boundsIncomplete = true;
			return;
		}
		pendingBounds.add(min.x);
		pendingBounds.add(min.y);
		pendingBounds.add(max.x);
		pendingBounds.add(max.y);
	}

	private boolean transformBounds(Matrix4f pose, float left, float top, float right, float bottom) {
		pose.transformAab(left, top, 0, right, bottom, 0, min, max);
		return min.isFinite() && max.isFinite();
	}

	private boolean overlapsPlate(Matrix4f pose) {
		if (boundsIncomplete) return true;
		if (pendingBounds.isEmpty()) return false;
		float half = DrawContext.PingIcon.ITEM_WITH_BACKPLATE.bodyHalfSide();
		if (!transformBounds(pose, -half, -half, half, half)) return true;
		for (int i = 0; i < pendingBounds.size(); i += 4) {
			if (max.x < pendingBounds.getFloat(i) || max.y < pendingBounds.getFloat(i + 1)
				|| min.x > pendingBounds.getFloat(i + 2) || min.y > pendingBounds.getFloat(i + 3)) continue;
			return true;
		}
		return false;
	}

	@Override
	public void fill(Matrix4f pose, float left, float top, float right, float bottom, int color) {
		if (solid == null) solid = new Lane(RenderType.gui(), 0);
		fillQuad(solid.vertices(), pose, left, top, right, bottom, color);
		track(pose, left, top, right, bottom);
	}

	static void fillQuad(VertexConsumer vertices, Matrix4f pose, float left, float top, float right, float bottom, int color) {
		vertices.addVertex(pose, left, top, 0).setColor(color);
		vertices.addVertex(pose, left, bottom, 0).setColor(color);
		vertices.addVertex(pose, right, bottom, 0).setColor(color);
		vertices.addVertex(pose, right, top, 0).setColor(color);
	}

	@Override
	public void texture(Matrix4f pose, int size, int color) {
		if (icons == null) icons = new Int2ObjectLinkedOpenHashMap<>(4);
		iconQuad(tintedLane(icons, ICONS, color).vertices(), pose, size);
		int start = size / -2;
		track(pose, start, start, start + size, start + size);
	}

	static void iconQuad(VertexConsumer vertices, Matrix4f pose, int size) {
		final int min = size / -2, max = min + size;
		texturedQuad(vertices, pose, min, max, 0f, 1f);
	}

	@Override
	public void arrow(Matrix4f pose, int color, float halfSide) {
		if (arrows == null) arrows = new Int2ObjectLinkedOpenHashMap<>(4);
		DirectionArrowTexture.addQuad(tintedLane(arrows, ARROWS, color).vertices(), pose, halfSide);
		track(pose, -halfSide, -halfSide, halfSide, halfSide);
	}

	private static Lane tintedLane(Int2ObjectLinkedOpenHashMap<Lane> palette, RenderType type, int color) {
		@Nullable Lane lane = palette.get(color);
		if (lane == null) {
			lane = new Lane(type, color);
			palette.put(color, lane);
		}
		return lane;
	}

	static void texturedQuad(VertexConsumer vertices, Matrix4f pose, float min, float max, float uvMin, float uvMax) {
		texturedQuad(vertices, pose, min, max, uvMin, uvMax, uvMin, uvMax);
	}

	static void texturedQuad(VertexConsumer vertices, Matrix4f pose, float min, float max,
		float minU, float maxU, float minV, float maxV) {
		vertices.addVertex(pose, min, min, 0).setUv(minU, minV);
		vertices.addVertex(pose, min, max, 0).setUv(minU, maxV);
		vertices.addVertex(pose, max, max, 0).setUv(maxU, maxV);
		vertices.addVertex(pose, max, min, 0).setUv(maxU, minV);
	}

	void submit() {
		// Separate short-lived CPU lanes keep vanilla item flushes from draining the
		// flat quads mid-frame. LEQUAL and original Z slots preserve opaque overlap;
		// at the same Z the arrow is still drawn after its icon.
		pendingBounds.clear();
		boundsIncomplete = false;
		try {
			if (solid != null) solid.submit(submit);
			if (icons != null) for (var lane : icons.values()) lane.submit(submit);
			if (arrows != null) for (var lane : arrows.values()) lane.submit(submit);
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			// A plate can trigger a shared lane build before the mesh callback runs.
			MarkerHudDraw.attributeSubmissionFailure(submit);
			throw failure;
		}
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		try {
			if (solid != null) solid.storage.close();
			if (icons != null) for (var lane : icons.values()) lane.storage.close();
			if (arrows != null) for (var lane : arrows.values()) lane.storage.close();
		} finally {
			try {
				if (active) {
					// Any native buffered work must finish with the crosshair clip intact.
					try { graphics.flush(); }
					finally { graphics.disableScissor(); }
				}
			} finally {
				// A managed scissor can flush on pop, so restore after the pop even on error.
				pass.close();
			}
		}
	}

	static void submitMesh(RenderType type, MeshData mesh, int tint) {
		if (type == ARROWS) {
			try {
				type.setupRenderState();
				DirectionArrowTexture.submit(mesh, tint);
			} finally {
				type.clearRenderState();
			}
			return;
		}
		// Ordinary fills and portraits inherit the host modulator. Backplates and label icons request white.
		final boolean modulate = type == ICONS || tint != 0 && (type == RenderType.gui() || type instanceof TexturedType);
		final var color = RenderSystem.getShaderColor();
		final float red = color[0], green = color[1], blue = color[2], alpha = color[3];
		try {
			type.setupRenderState();
			if (modulate) RenderSystem.setShaderColor(FastColor.ARGB32.red(tint) / 255f,
				FastColor.ARGB32.green(tint) / 255f, FastColor.ARGB32.blue(tint) / 255f, FastColor.ARGB32.alpha(tint) / 255f);
			BufferUploader.drawWithShader(mesh);
		} finally {
			try {
				type.clearRenderState();
			} finally {
				if (modulate) RenderSystem.setShaderColor(red, green, blue, alpha);
			}
		}
	}

	@NotNullByDefault
	private static final class ArrowType extends RenderType {
		ArrowType() {
			super("pingforit_crosshair_arrows", DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS, 512,
				false, false, LEQUAL_DEPTH_TEST::setupRenderState, LEQUAL_DEPTH_TEST::clearRenderState);
		}
	}

	@NotNullByDefault
	@FunctionalInterface
	interface MeshSubmitter {
		void submit(RenderType type, MeshData mesh, int tint);
	}

	@NotNullByDefault
	interface DepthAccess {
		boolean enabled();
		int function();
		boolean writeEnabled();
		void write(boolean enabled);
		void restore(boolean enabled, int function);
	}

	@NotNullByDefault
	private static final class Lane {
		private final RenderType type;
		private final int tint;
		private final ByteBufferBuilder storage = new ByteBufferBuilder(512);
		private @Nullable BufferBuilder vertices;

		Lane(RenderType type, int tint) {
			this.type = type;
			this.tint = tint;
		}

		BufferBuilder vertices() {
			if (vertices == null) vertices = new BufferBuilder(storage, VertexFormat.Mode.QUADS, type.format());
			return vertices;
		}

		void submit(MeshSubmitter submit) {
			if (vertices == null) return;
			var current = vertices;
			vertices = null;
			try (var mesh = current.buildOrThrow()) {
				submit.submit(type, mesh, tint);
			}
		}
	}

	@NotNullByDefault
	static final class TexturedType extends RenderType {
		final @NotNull ResourceLocation texture;

		TexturedType(@NotNull String name, @NotNull ResourceLocation texture) {
			// Use the blit shader, not position_tex_color: low-alpha resource-pack
			// texels survive the original shader's exact transparent-texel discard.
			super(name, DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS, 512, false, false, () -> {
				RenderSystem.setShaderTexture(0, texture);
				RenderSystem.setShader(GameRenderer::getPositionTexShader);
				// Like the native blit, inherit HUD blend factors (default destination alpha ZERO),
				// not the GUI/text translucent shard's ONE_MINUS_SRC_ALPHA.
				RenderSystem.enableBlend();
				LEQUAL_DEPTH_TEST.setupRenderState();
			}, () -> {
				RenderSystem.disableBlend();
				LEQUAL_DEPTH_TEST.clearRenderState();
			});
			this.texture = texture;
		}
	}
}
