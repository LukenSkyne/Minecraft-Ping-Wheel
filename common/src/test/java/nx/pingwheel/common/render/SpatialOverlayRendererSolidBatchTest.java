package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.client.spatial.SpatialMenu;
import nx.pingwheel.common.render.RecordingWheelGraphics.Batch;
import nx.pingwheel.common.render.RecordingWheelGraphics.ClipChange;
import nx.pingwheel.common.render.RecordingWheelGraphics.Event;
import nx.pingwheel.common.render.RecordingWheelGraphics.MarkerFont;
import nx.pingwheel.common.render.RecordingWheelGraphics.Vertex;
import nx.pingwheel.common.render.SpatialOverlayRenderer.ChromePaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.GuideLine;
import nx.pingwheel.common.render.SpatialOverlayRenderer.GuidePaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.LinkPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.NodeLayout;
import nx.pingwheel.common.render.SpatialOverlayRenderer.NodePaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.Paint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.PanelPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.RowPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.Style;
import nx.pingwheel.common.render.SpatialOverlayRenderer.TrailPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.VisualKey;
import nx.pingwheel.common.render.SpatialOverlayTransitions.State;

import static nx.pingwheel.common.render.RecordingWheelGraphics.assertQuad;
import static nx.pingwheel.common.render.RecordingWheelGraphics.quad;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Actual native painter, with only the outgoing GUI effects recorded. */
@NotNullByDefault
class SpatialOverlayRendererSolidBatchTest {

	private static final Style STYLE = new Style(100, 100, 1, 1, 55, 1, true, true, 24, 100);
	private static final Point ORIGIN = new Point(0, 0);
	private static final VisualKey KEY = new VisualKey("fixture", "root", "");
	private static final int HOST = 0xCC124578;
	private static final int SHARED = 0xA0335699;
	private static final int AFTER = 0xB0456A21;
	private static final int GUIDE = 0x88A0A0A0;

	@BeforeAll static void bootstrap() { RecordingWheelGraphics.bootstrap(); }

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void transparentUnderlayKeepsStockFirstGuideAndHostOrder(boolean managed) throws ReflectiveOperationException {
		var actual = new RecordingWheelGraphics();
		var legacy = new RecordingWheelGraphics();
		var session = new SpatialOverlayRenderer.Session();
		var controller = singleChoiceController();
		var viewport = new SpatialController.Viewport(320, 240, 0, 0);
		var noUnderlay = new Style(0, 100, 1, 1, 55, 1, false, true);
		// The one unfocused sector has no divider or focused/gradient hard barrier.
		// Its north circle sample is at (160, 120 - 8); the next rounds one pixel right.
		withHostMarkers(legacy, managed, () -> {
			legacy.fill(160, 112, 161, 113, GUIDE);
			legacy.fill(161, 112, 162, 113, GUIDE);
		});
		withHostMarkers(actual, managed, () -> session.drawFrame(controller.snapshot(), null,
			choice -> Component.literal(choice.label()), null, noUnderlay, 0, viewport, 320, 240,
			SpatialOverlayRenderer.nativePainter(actual, new MarkerFont())));
		assertEquals(guideAndHostBatches(legacy), guideAndHostBatches(actual),
			"unmanaged drains shared Y and first guide A before fixed X; managed leaves Y/A/B and following H for its host");
	}

	@SuppressWarnings("deprecation") // Exercise the real managed branch and its final drain.
	private static void withHostMarkers(RecordingWheelGraphics graphics, boolean managed, Runnable paint) {
		Runnable draw = () -> {
			graphics.queueMarker(RecordingWheelGraphics.foreignType(), 160, 112, HOST);
			graphics.queueMarker(RenderType.gui(), 160, 112, SHARED);
			paint.run();
			if (managed) assertTrue(graphics.batches().isEmpty(), "no hard boundary before the host ends its managed scope");
			graphics.fill(160, 112, 161, 113, AFTER);
			if (managed) assertTrue(graphics.batches().isEmpty(), "the following host fill still shares the same scope");
		};
		if (managed) graphics.drawManaged(draw);
		else draw.run();
	}

	private static @Unmodifiable List<@Unmodifiable List<Vertex>> guideAndHostBatches(RecordingWheelGraphics graphics) {
		List<@Unmodifiable List<Vertex>> batches = new ArrayList<>();
		int guideVertices = 0;
		for (var batch : graphics.batches()) {
			List<Vertex> selected = new ArrayList<>();
			for (Vertex vertex : batch.vertices()) {
				int color = vertex.argb();
				// Compare the first two guide samples and retain the host markers' actual batch placement.
				if (color == GUIDE && guideVertices++ < 8 || color == HOST || color == SHARED || color == AFTER) {
					selected.add(vertex);
				}
			}
			if (!selected.isEmpty()) batches.add(List.copyOf(selected));
		}
		return List.copyOf(batches);
	}

	@Test
	void consecutiveGuidesThenOrdinaryPaintsBatchAcrossDifferentPayloads() throws ReflectiveOperationException {
		var graphics = new RecordingWheelGraphics();
		graphics.queueMarker(RecordingWheelGraphics.foreignType(), HOST);
		var painter = SpatialOverlayRenderer.nativePainter(graphics, new MarkerFont());
		painter.flush(); // Establish a known clean queue independently of the first guide.
		var guide = new GuidePaint(List.of(new GuideLine(0, 0, 1, 0)), List.of());
		painter.paint(state(guide, 4, 5, 1, 0), null, STYLE);
		painter.paint(state(new GuidePaint(List.of(), List.of()), 4, 5, 1, 0), null, STYLE);
		painter.paint(state(guide, 8, 5, .5, 0), null, STYLE);
		var link = new LinkPaint(List.of(new SpatialController.MenuView("root", ORIGIN, ORIGIN, null, List.of()),
			new SpatialController.MenuView("child", new Point(2, 0), ORIGIN, null, List.of())));
		painter.paint(state(link, 20, 20, 1, 0), null, STYLE);
		painter.paint(state(guide, 8, 5, .001, 0), null, STYLE);
		var trail = new TrailPaint(List.of(ORIGIN, ORIGIN, new Point(1, 0)));
		painter.paint(state(trail, 20, 20, .001, 0), null, STYLE);
		painter.paint(state(trail, 20, 20, 1, 0), null, STYLE);
		painter.paint(state(new PanelPaint(8, 6, 2), 20, 20, 1, .5), null, STYLE);
		painter.finish();

		@Unmodifiable List<Batch> batches = graphics.batches();
		assertEquals(2, batches.size(), "host, then one uninterrupted run across guide and ordinary paints");
		assertEquals(quad(0, -24, 1, 1, 0, HOST), batches.getFirst().vertices());
		@Unmodifiable List<Vertex> run = batches.getLast().vertices();
		assertQuad(run, 0, quad(4, 5, 1, 1, 0, 0xAAA0A0A0));
		assertQuad(run, 3, quad(9, 5, 1, 1, 0, 0x55A0A0A0));
		@Unmodifiable List<Vertex> ordinary = run.subList(16, run.size());
		assertEquals((3 + 12 + 6) * 4, ordinary.size(), "one link, a 4×3 union and six panel rectangles");
		// The menu link shares the centre-guide base color at its own full fade.
		for (int x = 0; x < 3; x++) assertQuad(ordinary, x, quad(20 + x, 20, 1, 1, 0, 0xAAA0A0A0));
		// Two identical 3×3 footprints and one translated by a column. The middle sample
		// wins the first column (73/255); the last sample wins all of the other columns (122/255).
		for (int x = 0; x < 4; x++) for (int y = 0; y < 3; y++) {
			assertQuad(ordinary, 3 + x * 3 + y, quad(19 + x, 19 + y, 1, 1, 0, x == 0 ? 0x49FFFFFF : 0x7AFFFFFF));
		}
		assertQuad(ordinary, 15, quad(16, 17, 8, 6, 0, 0x80101010));
		assertQuad(ordinary, 16, quad(16, 17, 8, 2, 0, 0x80181818));
	}

	@ParameterizedTest
	@ValueSource(ints = {100, 150})
	void opacityBoostsNativeUnderlayTargetAndTrailThroughTheActualEntryFade(int percent) throws ReflectiveOperationException {
		var style = new Style(percent, percent, 1, 1, 55, 1, true, false, 24, percent);
		var controller = singleChoiceController();
		var session = new SpatialOverlayRenderer.Session();
		var viewport = new SpatialController.Viewport(320, 240, 0, 0);
		var initial = new RecordingWheelGraphics();
		frame(session, controller, initial, viewport, 0, style);
		assertTrue(initial.batches().isEmpty(), "the first transition sample has no visible output at either setting");
		assertTrue(session.paintedChoiceIds().isEmpty());

		var half = new RecordingWheelGraphics();
		frame(session, controller, half, viewport, 80_000_000L, style);
		boolean boosted = percent == 150;
		assertOpacityFrame(half, boosted ? 57 : 38, boosted ? 115 : 77, boosted ? 153 : 102, boosted ? 92 : 61, 128);
		assertTrue(session.paintedChoiceIds().contains("ok"), "only a visible, submitted title confirms paint");

		var full = new RecordingWheelGraphics();
		frame(session, controller, full, viewport, 160_000_000L, style);
		assertOpacityFrame(full, boosted ? 115 : 77, boosted ? 230 : 153, boosted ? 255 : 204,
			boosted ? 184 : 122, 255);
	}

	private static void assertOpacityFrame(RecordingWheelGraphics graphics, int sector, int background,
		int foreground, int trail, int pointer) {
		@Unmodifiable List<Batch> batches = graphics.batches();
		assertEquals((sector << 24) | 0xFFFFFF, batches.getFirst().vertices().getFirst().argb(), "unrounded sector center");
		assertTrue(batches.stream().flatMap(batch -> batch.vertices().stream())
			.anyMatch(vertex -> vertex.argb() == (background << 24)), "box coverage remains independent of foreground dimming");
		assertTrue(batches.stream().flatMap(batch -> batch.vertices().stream())
			.anyMatch(vertex -> vertex.argb() == ((foreground << 24) | 0x8A8A8A)), "target border");
		assertTrue(batches.stream().filter(batch -> batch.type() == RecordingWheelGraphics.foreignType())
			.flatMap(batch -> batch.vertices().stream()).anyMatch(vertex -> vertex.argb() == ((foreground << 24) | 0xB0B0B0)),
			"target font receives the composed byte rather than the unbounded multiplier");
		assertTrue(batches.stream().flatMap(batch -> batch.vertices().stream())
			.anyMatch(vertex -> vertex.argb() == ((trail << 24) | 0xFFFFFF)), "trail composes its base alpha and point falloff");
		@Unmodifiable List<Vertex> last = batches.getLast().vertices();
		assertQuad(last, last.size() / 4 - 1, quad(159, 119, 3, 3, 0, (pointer << 24) | 0xFFFFFF));
	}

	@Test
	void boostedInventoryBackgroundSaturatesOnlyWhenComposedCoverageExceedsOne() throws ReflectiveOperationException {
		var style = new Style(0, 150, 1, 1, true, false);
		var graphics = new RecordingWheelGraphics();
		var painter = SpatialOverlayRenderer.nativePainter(graphics, new MarkerFont());
		var panel = new PanelPaint(8, 6, 2);
		painter.paint(state(panel, 20, 20, 0, .45), null, style);
		painter.paint(state(panel, 40, 20, 0, .90), null, style);
		painter.finish();
		@Unmodifiable List<Vertex> vertices = graphics.batches().stream().flatMap(batch -> batch.vertices().stream())
			.filter(vertex -> (vertex.argb() >>> 24) != 0).toList();
		assertEquals(16, vertices.size(), "only the two panel and header fills have visible alpha");
		assertQuad(vertices, 0, quad(16, 17, 8, 6, 0, 0xAC101010));
		assertQuad(vertices, 1, quad(16, 17, 8, 2, 0, 0xAC181818));
		assertQuad(vertices, 2, quad(36, 17, 8, 6, 0, 0xFF101010));
		assertQuad(vertices, 3, quad(36, 17, 8, 2, 0, 0xFF181818));
	}

	@Test
	void nativeTitlesBatchBackProgressWithTheFrameAndKeepConnectorOutOfTheirInterior() throws ReflectiveOperationException {
		var graphics = new RecordingWheelGraphics();
		var painter = SpatialOverlayRenderer.nativePainter(graphics, new MarkerFont());
		painter.flush();
		var disabled = new NodePaint(choice("disabled", false, true), Component.literal("D"), false);
		var back = new NodePaint(choice("back", true, false), Component.literal("B"), true).withTitlePaint(null, 1);
		painter.paint(state(disabled, 20, 20, 1, .5), new NodeLayout(20, 14, 1, null), STYLE);
		painter.paint(state(back, 48, 20, 1, .5), new NodeLayout(10, 8, 1, null), STYLE);
		painter.connector(new GuideLine(5, 20, 60, 20), .5);
		painter.paint(state(new ChromePaint(snapshot()), 70, 40, .6, 0), null, STYLE);
		painter.finish();

		@Unmodifiable List<Batch> batches = graphics.batches();
		assertEquals(5, batches.size(), "each title is after its decoration; Back progress adds no submission");
		@Unmodifiable List<Vertex> dashed = batches.get(0).vertices();
		assertQuad(dashed, 0, quad(10, 13, 20, 14, 0, 0x80000000));
		@Unmodifiable List<Float> topXs = dashed.subList(4, dashed.size()).stream()
			.filter(v -> v.y() == 13).map(Vertex::x).distinct().toList();
		assertTrue(topXs.contains(10f) && topXs.contains(30f) && topXs.size() < 21, "top edge is dashed, not a solid strip");
		assertSame(RecordingWheelGraphics.foreignType(), batches.get(1).type());
		@Unmodifiable List<Vertex> solid = batches.get(2).vertices();
		assertEquals(24, solid.size(), "background, joined progress line and four full border strips");
		assertQuad(solid, 0, quad(43, 16, 10, 8, 0, 0x801A1A1A));
		assertQuad(solid, 1, quad(43, 22, 10, 1, 0, 0xFFFFFFFF));
		assertEquals(2, solid.subList(8, solid.size()).stream().filter(v -> v.x() == 43 && v.y() == 16).count(),
			"overlapping solid strips still paint the top-left corner twice");
		assertSame(RecordingWheelGraphics.foreignType(), batches.get(3).type());
		@Unmodifiable List<Vertex> chrome = batches.get(4).vertices();
		@Unmodifiable List<Vertex> connector = chrome.subList(0, chrome.size() - 12);
		assertEquals(0x55A0A0A0, connector.getFirst().argb(),
			"the follower connector shares the centre-guide base color at its own half fade");
		assertTrue(connector.stream().anyMatch(v -> v.x() == 5) && connector.stream().anyMatch(v -> v.x() == 60));
		assertFalse(connector.stream().anyMatch(v -> v.x() == 20 || v.x() == 48), "connector misses both title interiors");
		assertQuad(chrome, chrome.size() / 4 - 1, quad(69, 39, 3, 3, 0, 0x99FFFFFF));
	}

	@Test
	@SuppressWarnings("deprecation") // Deliberately exercise stock drawManaged.
	void managedFocusGroupDrainsEarlierFixedWorkAndCompletesBeforeReturning() throws ReflectiveOperationException {
		var graphics = new RecordingWheelGraphics();
		graphics.drawManaged(() -> {
			graphics.queueMarker(RecordingWheelGraphics.foreignType(), HOST);
			var painter = SpatialOverlayRenderer.nativePainter(graphics, new MarkerFont());
			var focused = new NodePaint(choice("back", true, false), Component.literal("B"), true);
			painter.paint(state(focused, 20, 20, 1, .5), new NodeLayout(10, 8, 1, null), STYLE);
			@Unmodifiable List<Batch> batches = graphics.batches();
			assertEquals(3, batches.size(), "focus hard-fences both sides even while the host is managed");
			assertEquals(quad(0, -24, 1, 1, 0, HOST), batches.getFirst().vertices());
			assertQuad(batches.get(1).vertices(), 0, quad(15, 16, 10, 8, 0, 0x801A1A1A));
			assertSame(RecordingWheelGraphics.foreignType(), batches.getLast().type());
			assertEquals(1, batches.getLast().vertices().size(), "focused glyph marker is not mixed with the caller's X");
			painter.finish();
		});
		assertEquals(3, graphics.batches().size(), "no focus-owned work left for the outer scope");
	}

	@Test
	void rowClipsDrainEarlierPureWorkAndSuccessfulTextRestartsOneCompatibleRun() throws ReflectiveOperationException {
		var graphics = new RecordingWheelGraphics();
		var painter = SpatialOverlayRenderer.nativePainter(graphics, new MarkerFont());
		painter.flush();
		var panel = new PanelPaint(80, 30, 6);
		var name = Component.literal("Item");
		var row = new SpatialInventoryView.Row("item", "Item", 1L, null, null, SpatialInventoryView.Status.READY,
			0x124578, new SpatialInventoryView.RowDisplay(name));
		painter.paint(state(panel, 60, 40, 1, .5), null, STYLE);
		painter.paint(state(new RowPaint(row, 80, 10, true, false, 0x124578), 60, 40, 1, .5), null, STYLE);
		painter.paint(state(panel, 160, 40, 1, .5), null, STYLE);
		painter.finish();

		@Unmodifiable List<Event> events = graphics.events();
		assertEquals(8, events.size(), "one panel+row run, two clipped text draws, one successor run");
		Batch first = assertInstanceOf(Batch.class, events.getFirst());
		assertNull(first.clip());
		assertEquals((6 + 5) * 4, first.vertices().size());
		assertQuad(first.vertices(), 0, quad(20, 25, 80, 30, 0, 0x80101010));
		assertQuad(first.vertices(), 1, quad(20, 25, 80, 6, 0, 0x80181818));
		assertQuad(first.vertices(), 6, quad(21, 35, 78, 10, 0, 0x80303030));
		assertQuad(first.vertices(), 7, quad(21, 35, 78, 1, 0, 0xFF124578));
		for (int i : List.of(1, 4)) {
			var clip = assertInstanceOf(ClipChange.class, events.get(i)).clip();
			assertNotNull(clip);
			Batch text = assertInstanceOf(Batch.class, events.get(i + 1));
			assertSame(RecordingWheelGraphics.foreignType(), text.type());
			assertEquals(clip, text.clip(), "text is submitted before leaving its own scissor");
			assertEquals(new ClipChange(null), events.get(i + 2));
		}
		Batch successor = assertInstanceOf(Batch.class, events.getLast());
		assertNull(successor.clip());
		assertEquals(24, successor.vertices().size(), "successful stock text leaves one compatible successor run");
		assertQuad(successor.vertices(), 0, quad(120, 25, 80, 30, 0, 0x80101010));
	}

	@Test
	void sessionFinishesTheProjectedPointerBeforeReturningToTheCaller() throws ReflectiveOperationException {
		var graphics = new RecordingWheelGraphics();
		graphics.queueMarker(RecordingWheelGraphics.foreignType(), HOST);
		graphics.pose().translate(10, 20, 7);
		graphics.pose().scale(2, 3, 1);
		var controller = singleChoiceController();
		var session = new SpatialOverlayRenderer.Session();
		var viewport = new SpatialController.Viewport(320, 240, 7, -3);
		frame(session, controller, graphics, viewport, 0);
		@Unmodifiable List<Batch> batches = graphics.batches();
		assertEquals(quad(0, -24, 1, 1, 0, HOST), batches.getFirst().vertices(),
			"the caller's fixed work finishes before the radial underlay");
		@Unmodifiable List<Vertex> underlay = batches.get(1).vertices();
		assertTrue(underlay.stream().anyMatch(v -> (v.argb() >>> 24) == 0)
			&& underlay.stream().allMatch(v -> (v.argb() & 0x00FFFFFF) == 0x00FFFFFF),
			"the fading white underlay submits without the grey guides or title geometry");
		// GUI centre + viewport pan is (167,117), then the host's matrix is applied exactly once.
		@Unmodifiable List<Vertex> pointer = batches.getLast().vertices();
		assertEquals(12, pointer.size(), "the last pure run has both arms and the crosshair centre");
		assertQuad(pointer, 2, quad(342, 368, 6, 9, 7, 0xFFFFFFFF));
		assertTrue(session.paintedChoiceIds().contains("ok"));
	}

	@Test
	void failedTailSubmissionDoesNotPublishOrRetainAcknowledgement() throws ReflectiveOperationException {
		var session = new SpatialOverlayRenderer.Session();
		var controller = singleChoiceController();
		var viewport = new SpatialController.Viewport(320, 240, 7, -3);
		frame(session, controller, new RecordingWheelGraphics(), viewport, 0);
		assertTrue(session.paintedChoiceIds().contains("ok"), "the preceding frame published a choice");
		assertTrue(session.paintedActiveFrame());
		var failing = new RecordingWheelGraphics();
		// Only this fixture's tail pointer is fully opaque white; do not depend on a flush count.
		failing.failWhenSubmitting(0xFFFFFFFF);
		assertThrows(IllegalStateException.class, () -> frame(session, controller, failing, viewport, 1));
		assertTrue(session.paintedChoiceIds().isEmpty(), "no current or stale acknowledgement after failed submission");
		assertFalse(session.paintedActiveFrame(), "a failed finish cannot claim an active painted frame");
	}

	@Test
	void systemCursorSuppressesVirtualPointerAndTrailAtTheNativePaintBoundary() throws ReflectiveOperationException {
		@NotNull var snapshot = new SpatialController.Snapshot(true, new Point(20, -15), List.of(), null, List.of(), 8, false);
		@NotNull var chrome = state(new ChromePaint(snapshot, false), 100, 80, 1, 1);
		@NotNull var trail = state(new TrailPaint(List.of(new Point(20, -15))), 100, 80, 1, 1);

		@NotNull var virtualGraphics = new RecordingWheelGraphics();
		@NotNull var virtualPainter = SpatialOverlayRenderer.nativePainter(virtualGraphics, new MarkerFont());
		virtualPainter.paint(chrome, null, STYLE);
		virtualPainter.paint(trail, null, STYLE);
		virtualPainter.finish();
		assertFalse(virtualGraphics.batches().isEmpty(), "default mode paints the virtual crosshair and trail");

		@NotNull var systemStyle = new Style(100, 100, 1, 1, 55, 1, true, true, 24, 100,
			0.375, 0.825, false, true);
		@NotNull var systemGraphics = new RecordingWheelGraphics();
		@NotNull var systemPainter = SpatialOverlayRenderer.nativePainter(systemGraphics, new MarkerFont());
		systemPainter.paint(chrome, null, systemStyle);
		systemPainter.paint(trail, null, systemStyle);
		systemPainter.finish();
		assertTrue(systemGraphics.batches().isEmpty(), "system cursor mode paints neither the virtual crosshair nor the trail");
	}

	private static SpatialController singleChoiceController() {
		var controller = new SpatialController(SpatialMenu.of("root", SpatialMenu.Choice.leaf("ok", "OK", "ok").withSector(0, 360)),
			new SpatialController.Tuning(8, 20, 1000, false, 500));
		controller.start(0);
		return controller;
	}

	private static void frame(SpatialOverlayRenderer.Session session, SpatialController controller, RecordingWheelGraphics graphics,
		SpatialController.Viewport viewport, long now) {
		frame(session, controller, graphics, viewport, now, STYLE);
	}

	private static void frame(SpatialOverlayRenderer.Session session, SpatialController controller, RecordingWheelGraphics graphics,
		SpatialController.Viewport viewport, long now, Style style) {
		session.drawFrame(controller.snapshot(), null, choice -> Component.literal(choice.label()), null, style, now,
			viewport, 320, 240, SpatialOverlayRenderer.nativePainter(graphics, new MarkerFont()));
	}

	private static State<VisualKey, Paint> state(Paint paint, double x, double y, double alpha, double background) {
		return new State<>(KEY, x, y, 1, alpha, true, paint, background);
	}

	private static SpatialController.ChoiceView choice(String id, boolean back, boolean disabled) {
		return new SpatialController.ChoiceView(id, id, null, back, false, disabled, false, false, 0, 360, null);
	}

	private static SpatialController.Snapshot snapshot() {
		return new SpatialController.Snapshot(true, ORIGIN, List.of(), null, List.of(), 8, false);
	}
}
