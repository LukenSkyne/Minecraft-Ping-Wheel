package nx.pingwheel.common.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Frame-local, ordered submission for the wheel's GUI rectangles. */
@NotNullByDefault
final class WheelQuadBatch implements SpatialOverlayRenderer.FillPainter {

	@NotNullByDefault
	private enum State {
		UNKNOWN, UNMANAGED_DRAINED, DRAINED, ORDINARY, ABORTED
	}

	private final GuiGraphics graphics;
	private final SpatialOverlayRenderer.FrameEntry entry;
	final WheelRenderAttempt attempt = new WheelRenderAttempt();
	@Nullable SpatialInventoryGlyphBatch inventory;
	private final Matrix4f tailPose = new Matrix4f();
	private final Vector3f position = new Vector3f();
	private State state = State.UNKNOWN;
	private @Nullable VertexConsumer consumer;
	private int tailLeft, tailTop, tailRight, tailBottom, tailArgb;

	WheelQuadBatch(GuiGraphics graphics) {
		this(graphics, SpatialOverlayRenderer.FrameEntry.UNKNOWN);
	}

	WheelQuadBatch(GuiGraphics graphics, SpatialOverlayRenderer.FrameEntry entry) {
		this.graphics = graphics;
		this.entry = entry;
	}

	@NotNull GuiGraphics graphics() {
		return graphics;
	}

	boolean unmanaged() {
		return entry == SpatialOverlayRenderer.FrameEntry.UNMANAGED_HUD_HEAD;
	}

	void drainInventory() {
		if (inventory != null) inventory.drain();
	}

	/** Do not retry a pending tail or host submission if a failed painter is closed late. */
	void abortInventory() {
		if (inventory == null) return;
		inventory.discard();
		consumer = null;
		state = State.ABORTED;
	}

	/** At the HUD head a successful vanilla fill/text already submitted the host queues. */
	void beforeInventoryClip() {
		if (inventory == null || state != State.UNMANAGED_DRAINED) hardFlush();
	}

	@Override
	public void fill(int left, int top, int right, int bottom, int argb) {
		if (state == State.UNKNOWN) {
			// In unmanaged mode the first fill drains any caller-owned fixed queues
			// after this quad, not after the rest of the wheel's quads.
			submitFill(left, top, right, bottom, argb);
			state = State.UNMANAGED_DRAINED;
			return;
		}
		if (state == State.ORDINARY) emitTail();
		tailPose.set(graphics.pose().last().pose());
		tailLeft = left;
		tailTop = top;
		tailRight = right;
		tailBottom = bottom;
		tailArgb = argb;
		state = State.ORDINARY;
	}

	/** Release the borrowed GUI consumer before any other drawing or render-state change. */
	void beforeForeign() {
		finish();
		state = State.UNKNOWN;
	}

	/** Call only after a successful drawString that was preceded by beforeForeign. */
	void afterText() {
		state = State.UNMANAGED_DRAINED;
	}

	void restoreClipAfterTextFailure(Throwable failure) {
		// disableScissor flushes managed buffers. Batch state cannot certify the host mode.
		if (!unmanaged()) return;
		try {
			graphics.disableScissor();
		} catch (RuntimeException | Error cleanup) {
			if (cleanup != failure) failure.addSuppressed(cleanup);
		}
	}

	void hardFlush() {
		// Native fill/text may leave managed work queued; only our hard flush certifies both modes.
		if (state == State.DRAINED || state == State.ABORTED) return;
		if (state == State.ORDINARY) emitTail();
		state = State.UNKNOWN;
		consumer = null;
		try {
			graphics.flush();
		} catch (RuntimeException | Error failure) {
			attempt.submitting();
			throw failure;
		}
		state = State.DRAINED;
	}

	void finish() {
		consumer = null;
		if (state != State.ORDINARY) return;

		// Return a real tail to vanilla so unmanaged submits it and managed can
		// still consolidate it with subsequent caller geometry.
		state = State.UNKNOWN;
		var pose = graphics.pose();
		boolean replace = !pose.last().pose().equals(tailPose);
		if (replace) pose.pushPose();
		try (WheelRenderAttempt.@Nullable Cleanup pop = replace ? pose::popPose : null) {
			if (replace) pose.last().pose().set(tailPose);
			submitFill(tailLeft, tailTop, tailRight, tailBottom, tailArgb);
			state = State.UNMANAGED_DRAINED;
		}
	}

	private void submitFill(int left, int top, int right, int bottom, int argb) {
		try {
			graphics.fill(left, top, right, bottom, argb);
		} catch (RuntimeException | Error failure) {
			attempt.submitting();
			throw failure;
		}
	}

	private void emitTail() {
		state = State.UNKNOWN;
		emitQuad(tailPose, tailLeft, tailTop, tailRight, tailBottom, tailArgb);
	}

	private void emitQuad(Matrix4f matrix, int left, int top, int right, int bottom, int argb) {
		int minX = Math.min(left, right), maxX = Math.max(left, right);
		int minY = Math.min(top, bottom), maxY = Math.max(top, bottom);
		try {
			VertexConsumer vertices = consumer != null ? consumer : graphics.bufferSource().getBuffer(RenderType.gui());
			vertex(vertices, matrix, maxX, maxY, argb);
			vertex(vertices, matrix, maxX, minY, argb);
			vertex(vertices, matrix, minX, minY, argb);
			vertex(vertices, matrix, minX, maxY, argb);
			consumer = vertices;
		} catch (RuntimeException | Error failure) {
			// A partially written quad is not a tail that can be retried.
			attempt.submitting();
			consumer = null;
			state = State.UNKNOWN;
			throw failure;
		}
	}

	private void vertex(VertexConsumer vertices, Matrix4f matrix, int x, int y, int argb) {
		// Match VertexConsumer's matrix overload without allocating a vector per vertex.
		matrix.transformPosition(x, y, 0.0f, position);
		vertices.addVertex(position.x(), position.y(), position.z()).setColor(argb);
	}
}
