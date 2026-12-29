package nx.pingwheel.common.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import nx.pingwheel.common.render.CrosshairIndicatorBatch.TexturedType;
import nx.pingwheel.common.render.RocketTexture.Icon;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static java.util.Objects.requireNonNull;

/**
 * Private, painter-ordered submissions for ordinary markers and screen-edge pointers.
 * The vanilla HUD projection maps posed X/Y directly to GUI pixels and sorts on Z.
 */
@NotNullByDefault
final class MarkerHudBatch implements MarkerPrimitives, AutoCloseable {
	private static final int MAX_QUEUED_VERTICES = 16_384;
	private static final @NotNull TexturedType ROCKET = new TexturedType("pingforit_hud_rocket", RocketTexture.ID);
	private final GuiGraphics graphics;
	private final CrosshairIndicatorBatch.MeshSubmitter submit;
	private final MarkerHudPass pass;
	private final Matrix4f fractionalPose = new Matrix4f();
	private final Map<ResourceLocation, RenderType> portraits = new HashMap<>();
	private final List<Map<Material, Lane>> layers = new ArrayList<>();
	private @Nullable ByteBufferBuilder storage;
	private @Nullable Run run;
	private @Nullable Tiles tiles;
	private int queuedVertices;
	private boolean closed;

	MarkerHudBatch(GuiGraphics graphics, CrosshairIndicatorBatch.MeshSubmitter submit, CrosshairIndicatorBatch.DepthAccess depth) {
		this.graphics = graphics;
		this.submit = submit;
		this.pass = new MarkerHudPass(depth);
	}

	void beginSlot() {
		// Keep each run's bounds local to one marker without serializing disjoint pieces of it.
		finishRun();
	}

	@Override
	public void beforeItem(Matrix4f pose, int backplateArgb) {
		if (closed) throw new IllegalStateException("Marker batch is closed");
		submit();
		try {
			pass.begin(graphics); // An item can be the first or only operation of the pass.
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			// An empty queue can open the host boundary here, before the item's marker has drawn.
			MarkerHudDraw.attributeSubmissionFailure(submit);
			throw failure;
		}
		pass.beforeItem(pose, backplateArgb, submit);
	}

	@Override
	public void fill(Matrix4f pose, float left, float top, float right, float bottom, int color) {
		var vertices = vertices(RenderType.gui(), 0);
		if (left != (int)left || top != (int)top || right != (int)right || bottom != (int)bottom) {
			// The immediate fractional rim poses a unit fill. Preserve its float rounding at pixel edges.
			fractionalPose.set(pose).translate(left, top, 0).scale(right - left, bottom - top, 1);
			CrosshairIndicatorBatch.fillQuad(vertices, fractionalPose, 1, 1, 0, 0, color);
			return;
		}
		// GuiGraphics.fill starts at the maximum X and Y, including for reversed bounds.
		CrosshairIndicatorBatch.fillQuad(vertices, pose,
			Math.max(left, right), Math.max(top, bottom), Math.min(left, right), Math.min(top, bottom), color);
	}

	@Override
	public void texture(@NotNull Matrix4f pose, int size, int color) {
		texture(pose, CrosshairIndicatorBatch.ICONS, size, color);
	}

	void texture(@NotNull Matrix4f pose, CrosshairIndicatorBatch.@NotNull TexturedType type, int size, int color) {
		CrosshairIndicatorBatch.iconQuad(vertices(type, color), pose, size);
	}

	void rocket(@NotNull Matrix4f pose, @NotNull Icon icon, int size) {
		icon.addQuad(vertices(ROCKET, 0xFFFFFFFF), pose, size);
	}

	@Override
	public void arrow(Matrix4f pose, int color, float halfSide) {
		DirectionArrowTexture.addQuad(vertices(CrosshairIndicatorBatch.ARROWS, color), pose, halfSide);
	}

	void portrait(Matrix4f pose, ResourceLocation skin) {
		var type = portraits.computeIfAbsent(skin, id -> new CrosshairIndicatorBatch.TexturedType("pingforit_hud_portrait", id));
		var vertices = vertices(type, 0);
		CrosshairIndicatorBatch.texturedQuad(vertices, pose, 0, 8, 8 / 64f, 16 / 64f, 8 / 64f, 16 / 64f);
		CrosshairIndicatorBatch.texturedQuad(vertices, pose, 0, 8, 40 / 64f, 48 / 64f, 8 / 64f, 16 / 64f);
	}

	void text(Matrix4f pose, Font font, FormattedCharSequence text, int x, int color) {
		// Keep vanilla's actual glyph pages, effects, overhangs and packed attributes.
		font.drawInBatch(text, x, 0, color, false, pose, type -> vertices(type, 0), Font.DisplayMode.NORMAL, 0, 15728880);
		finishRun();
	}

	private BufferBuilder vertices(RenderType type, int tint) {
		if (closed) throw new IllegalStateException("Marker batch is closed");
		if (run != null && run.material.type == type && run.material.tint == tint && type.canConsolidateConsecutiveGeometry()) {
			return run.vertices;
		}
		finishRun();
		if (storage == null) storage = new ByteBufferBuilder(4096);
		run = new Run(new Material(type, tint), new BufferBuilder(storage, type.mode(), type.format()));
		return run.vertices;
	}

	private void finishRun() {
		if (run == null) return;
		var current = run;
		run = null;
		try {
			finishRun(current);
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			// Building and indexing a pending run belong to the queue, not the triggering painter.
			MarkerHudDraw.attributeSubmissionFailure(submit);
			throw failure;
		}
	}

	private void finishRun(Run current) {
		@Nullable MeshData mesh = current.vertices.build();
		if (mesh == null) return;
		var state = mesh.drawState();
		if (state.mode() != VertexFormat.Mode.QUADS || state.vertexCount() % 4 != 0
			|| !current.material.type.canConsolidateConsecutiveGeometry()) {
			// An unfamiliar font primitive is a hard boundary, not a quad to concatenate.
			try (mesh) {
				drain();
				draw(current.material, mesh);
			}
			return;
		}
		if (tiles == null) tiles = new Tiles(graphics.guiWidth(), graphics.guiHeight());
		tiles.append(current.material, mesh);
		queuedVertices += state.vertexCount();
		// Bound the private arena between complete runs, never splitting a glyph or effect.
		if (queuedVertices >= MAX_QUEUED_VERTICES) drain();
	}

	void submit() {
		finishRun();
		drain();
	}

	private void drain() {
		if (layers.isEmpty()) return;
		try {
			for (var layer : layers) {
				for (var lane : layer.values()) {
					try (var mesh = lane.combine(requireNonNull(storage))) {
						draw(lane.material, mesh);
					}
				}
			}
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			// Automatic drains can run inside another marker's label or before its item.
			MarkerHudDraw.attributeSubmissionFailure(submit);
			throw failure;
		} finally {
			for (var layer : layers) {
				for (var lane : layer.values()) for (var mesh : lane.parts) mesh.close();
			}
			if (tiles != null) Arrays.fill(tiles.last, null);
			dropQueue();
		}
	}

	private void draw(Material material, MeshData mesh) {
		pass.begin(graphics);
		// The HUD projection uses ORTHOGRAPHIC_Z. Equal-depth glyphs keep their emission order.
		if (material.type.sortOnUpload()) mesh.sortQuads(requireNonNull(storage), VertexSorting.ORTHOGRAPHIC_Z);
		submit.submit(material.type, mesh, material.tint);
	}

	private void dropQueue() {
		layers.clear();
		portraits.clear();
		queuedVertices = 0;
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		@Nullable ByteBufferBuilder arena = storage;
		storage = null;
		try {
			// Releasing the last result can compact an unfinished tail through a failed
			// allocation. Abandon all views and close their arena directly instead.
			run = null;
			tiles = null;
			dropQueue();
		} finally {
			try {
				if (arena != null) arena.close();
			} finally {
				pass.close();
			}
		}
	}

	@NotNullByDefault
	private record Run(Material material, BufferBuilder vertices) {}

	@NotNullByDefault
	private record Material(RenderType type, int tint) {
		int after(@Nullable Lane previous) {
			if (previous == null) return 0;
			// Concatenation preserves order, but a sorted upload could interleave two overlapping runs.
			return previous.layer + (equals(previous.material) && !type.sortOnUpload() ? 0 : 1);
		}
	}

	@NotNullByDefault
	private static final class Lane {
		private final Material material;
		private final int layer;
		private final List<MeshData> parts = new ArrayList<>(1);
		private int vertices;

		Lane(Material material, int layer) {
			this.material = material;
			this.layer = layer;
		}

		MeshData combine(ByteBufferBuilder storage) {
			if (parts.size() == 1) return parts.removeFirst();
			var format = material.type.format();
			var mode = VertexFormat.Mode.QUADS;
			var state = new MeshData.DrawState(format, vertices, mode.indexCount(vertices), mode,
				VertexFormat.IndexType.least(vertices));
			// Reserve before taking any buffer views: a growth can move the entire arena.
			storage.reserve(vertices * format.getVertexSize());
			var combined = new MeshData(requireNonNull(storage.build()), state);
			var bytes = combined.vertexBuffer();
			for (var part : parts) bytes.put(part.vertexBuffer());
			return combined;
		}
	}

	/** Each cell remembers only its last writer: every successor in that cell is ordered after it. */
	@NotNullByDefault
	private final class Tiles {
		private final int width, height, size, columns, rows;
		private final @Nullable Lane[] last;

		Tiles(int width, int height) {
			this.width = width;
			this.height = height;
			size = Math.max(8, Math.ceilDiv(Math.max(width, height), 192));
			columns = Math.max(1, Math.ceilDiv(width, size));
			rows = Math.max(1, Math.ceilDiv(height, size));
			last = new Lane[columns * rows];
		}

		void append(Material material, MeshData mesh) {
			var format = mesh.drawState().format();
			var bytes = mesh.vertexBuffer();
			float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
			float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
			for (int i = format.getOffset(VertexFormatElement.POSITION); i < bytes.limit(); i += format.getVertexSize()) {
				float x = bytes.getFloat(i), y = bytes.getFloat(i + 4);
				if (!Float.isFinite(x) || !Float.isFinite(y)) {
					minX = minY = Float.NEGATIVE_INFINITY;
					maxX = maxY = Float.POSITIVE_INFINITY;
					break;
				}
				minX = Math.min(minX, x);
				minY = Math.min(minY, y);
				maxX = Math.max(maxX, x);
				maxY = Math.max(maxY, y);
			}
			// Offscreen runs still submit, but must not claim a partially visible edge tile.
			if (maxX <= 0 || maxY <= 0 || minX >= width || minY >= height) {
				addToLayer(material, mesh, 0);
				return;
			}
			// Allow for raster rounding. Shared tiles enforce painter order even at equal Z.
			int left = Math.max(0, (int)Math.floor((minX - 1) / size));
			int top = Math.max(0, (int)Math.floor((minY - 1) / size));
			int right = Math.min(columns - 1, (int)Math.floor((maxX + 1) / size));
			int bottom = Math.min(rows - 1, (int)Math.floor((maxY + 1) / size));
			int layer = 0;
			for (int y = top; y <= bottom; y++) {
				for (int x = left; x <= right; x++) layer = Math.max(layer, material.after(last[y * columns + x]));
			}
			var lane = addToLayer(material, mesh, layer);
			for (int y = top; y <= bottom; y++) {
				for (int x = left; x <= right; x++) last[y * columns + x] = lane;
			}
		}

		private Lane addToLayer(Material material, MeshData mesh, int layer) {
			if (layer == layers.size()) layers.add(new LinkedHashMap<>(4));
			var lanes = layers.get(layer);
			@Nullable Lane lane = lanes.get(material);
			if (lane == null) {
				lane = new Lane(material, layer);
				lanes.put(material, lane);
			}
			lane.parts.add(mesh);
			lane.vertices += mesh.drawState().vertexCount();
			return lane;
		}
	}
}
