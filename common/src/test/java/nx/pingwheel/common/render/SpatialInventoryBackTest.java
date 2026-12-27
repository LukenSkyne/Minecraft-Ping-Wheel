package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.config.SpatialSelectorSettings;

import static org.junit.jupiter.api.Assertions.*;

/** Recording production paint payloads: no graphics submission or native window is claimed. */
@NotNullByDefault
class SpatialInventoryBackTest {
	private static final SpatialOverlayRenderer.Style STYLE = new SpatialOverlayRenderer.Style(100, 100, 1, 1, false, true);
	private static final long DURATION = 160_000_000L;
	private static final class Painter implements SpatialOverlayRenderer.FramePainter {
		final List<SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>> states = new ArrayList<>();
		public int lineHeight() { return 9; }
		public int width(FormattedText text) { return text.getString().length() * 6; }
		public StringSplitter splitter() { return new StringSplitter((point, style) -> 6f); }
		public boolean paint(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
			SpatialOverlayRenderer.@Nullable NodeLayout layout, SpatialOverlayRenderer.Style style) { states.add(state); return true; }
		public void connector(SpatialOverlayRenderer.GuideLine line, double alpha) {}
		SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state(Class<?> type) {
			return states.stream().filter(value -> value.present() && type.isInstance(value.data())).findFirst().orElseThrow();
		}
	}

	private static SpatialController.Snapshot radial(SpatialController.@Nullable DwellWindow dwell) {
		return radial(dwell, 0);
	}

	private static SpatialController.Snapshot radial(SpatialController.@Nullable DwellWindow dwell, long trailEpoch) {
		var origin = new SpatialController.Point(0, 0);
		return new SpatialController.Snapshot(true, origin, List.of(origin), null,
			List.of(new SpatialController.MenuView("surface", origin, origin, null, List.of())),
			12, 50, false, -1, trailEpoch, 0, 0, dwell);
	}
	private static SpatialInventoryView view(boolean backLeft) {
		@Unmodifiable List<SpatialInventoryView.Row> rows = IntStream.range(0, 30).mapToObj(index -> new SpatialInventoryView.Row("k" + index,
			"item", 1L, null, SpatialInventoryView.Status.READY)).toList();
		return new SpatialInventoryView("list", true, rows, 15, 7, 17, backLeft, SpatialInventoryView.Status.READY, 0, 0);
	}
	private static void frame(SpatialOverlayRenderer.Session session, Painter painter, @Nullable SpatialInventoryView view,
		SpatialOverlayRenderer.Style style, int width, int height, long now) {
		frame(session, painter, view == null ? null : radial(null), view, style, width, height, now);
	}

	private static void frame(SpatialOverlayRenderer.Session session, Painter painter, SpatialController.@Nullable Snapshot radial,
		@Nullable SpatialInventoryView view, SpatialOverlayRenderer.Style style, int width, int height, long now) {
		painter.states.clear();
		session.drawFrame(radial, view, choice -> Component.literal(choice.label()), null,
			style, now, null, width, height, painter);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void backMirrorsItsExteriorTitleAndSemicircle(boolean backLeft) {
		var painter = new Painter();
		var session = new SpatialOverlayRenderer.Session();
		frame(session, painter, view(backLeft).withBackAffordance(true), STYLE, 640, 360, 0);
		var panel = painter.state(SpatialOverlayRenderer.PanelPaint.class);
		var panelPaint = (SpatialOverlayRenderer.PanelPaint) panel.data();
		var back = painter.state(SpatialOverlayRenderer.InventoryBackPaint.class);
		var paint = (SpatialOverlayRenderer.InventoryBackPaint) back.data();
		var sector = painter.state(SpatialOverlayRenderer.InventoryBackSectorPaint.class);
		var underlay = (SpatialOverlayRenderer.InventoryBackSectorPaint) sector.data();
		double sign = backLeft ? -1 : 1;
		assertEquals(panel.y(), back.y()); assertEquals(panel.y(), sector.y());
		assertTrue(sign * (back.x() - panel.x()) - paint.width() / 2 > panelPaint.width() / 2,
			"the complete Back frame is outside the actual parent-facing panel edge");
		assertTrue(sign * (sector.x() - panel.x()) >= panelPaint.width() / 2);
		assertEquals(backLeft ? 180 : 0, underlay.startDegrees());
		assertEquals(180, underlay.spanDegrees());
		assertTrue(sign * (back.x() - sector.x()) > 0, "the title is inside the outward half-disc");
		assertEquals(1, back.scale(), "Back focus has no follower/selected scaling");
		assertTrue(paint.back().focused());
		assertEquals(.40, paint.progressCoverage(), "focus alone does not invent a timer");
		var footer = (SpatialOverlayRenderer.FooterPaint) painter.state(SpatialOverlayRenderer.FooterPaint.class).data();
		assertEquals(backLeft, footer.backLeft(), "Forward remains on the opposite side");
		assertTrue(session.paintedChoiceIds().isEmpty(), "navigation paint cannot acknowledge a fabricated choice");
	}

	@Test
	void backEnhancementUsesOnlyTheUnderlayCoverageAndIndependentOpacityLayer() {
		var painter = new Painter();
		var session = new SpatialOverlayRenderer.Session();
		frame(session, painter, view(true), STYLE, 640, 360, 0);
		var idleBack = painter.state(SpatialOverlayRenderer.InventoryBackPaint.class);
		var idleSector = painter.state(SpatialOverlayRenderer.InventoryBackSectorPaint.class);
		frame(session, painter, view(true).withBackAffordance(true), STYLE, 640, 360, 1);
		var focusBack = painter.state(SpatialOverlayRenderer.InventoryBackPaint.class);
		var focusSector = painter.state(SpatialOverlayRenderer.InventoryBackSectorPaint.class);
		assertEquals(idleBack.alpha(), focusBack.alpha());
		assertEquals(idleBack.backgroundAlpha(), focusBack.backgroundAlpha());
		assertEquals(idleBack.scale(), focusBack.scale());
		var idleGeometry = (SpatialOverlayRenderer.InventoryBackSectorPaint) idleSector.data();
		var focusGeometry = (SpatialOverlayRenderer.InventoryBackSectorPaint) focusSector.data();
		assertEquals(idleGeometry.radius(), focusGeometry.radius());
		assertEquals(idleGeometry.startDegrees(), focusGeometry.startDegrees());
		assertEquals(idleSector.x(), focusSector.x()); assertEquals(idleSector.y(), focusSector.y());
		assertTrue(focusSector.backgroundAlpha() > idleSector.backgroundAlpha());
		assertTrue(SpatialOverlayRenderer.paintRank(focusSector.data()) < SpatialOverlayRenderer.paintRank(focusBack.data()));
		var wheelOff = new SpatialOverlayRenderer.Style(0, 100, 1, 1, false, true);
		assertEquals(0, SpatialOverlayRenderer.backgroundLayerAlpha(focusSector.data(), focusSector.backgroundAlpha(), wheelOff));
		assertEquals(focusBack.backgroundAlpha(), SpatialOverlayRenderer.backgroundLayerAlpha(
			focusBack.data(), focusBack.backgroundAlpha(), wheelOff));
		assertEquals(1, SpatialOverlayRenderer.layerAlpha(focusBack.data(), focusBack.alpha(), wheelOff));
	}

	@Test
	void viewFocusIsImmutableAndKeepsTheSelectedRowAnchor() {
		var view = view(false).withSelectedRowCenterY(25);
		var focused = view.withBackAffordance(true);
		assertFalse(view.backAffordance().focused());
		assertTrue(focused.backAffordance().focused());
		assertFalse(focused.withBackAffordance(false).backAffordance().focused());
		assertEquals(25, focused.selectedRowCenterY());
		assertFalse(focused.backLeft());
	}

	@Test
	void resizedOrReplacedPanelDoesNotInheritOldPaintedDwell() {
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var animated = new SpatialOverlayRenderer.Style(100, 100, 1, 1, false, false);
		var resting = view(true);
		var focused = resting.withBackAffordance(true);
		var dwell = new SpatialController.DwellWindow("surface:back", 200, 400);
		frame(session, painter, resting, animated, 950, 600, 0);
		frame(session, painter, radial(dwell), focused, animated, 950, 600, 400_000_000L);
		assertEquals(.90, back(painter).progressCoverage(), 1.0e-12);
		frame(session, painter, resting, animated, 700, 480, 400_000_000L);
		assertEquals(.40, back(painter).progressCoverage(), "resizing and withdrawing does not seed a retreat from the old paint rectangle");

		frame(session, painter, radial(new SpatialController.DwellWindow("surface:back", 401, 400)), focused,
			animated, 700, 480, 601_000_000L);
		assertEquals(.90, back(painter).progressCoverage(), 1.0e-12);
		var replacement = new SpatialInventoryView("replacement", true, resting.rows(), 15, 7, 17, true,
			resting.status(), 0, 0);
		frame(session, painter, replacement, animated, 700, 480, 602_000_000L);
		frame(session, painter, replacement, animated, 700, 480, 662_000_000L);
		assertEquals(.40, back(painter).progressCoverage(), "another list key cannot inherit visual progress");
		assertTrue(painter.states.stream().anyMatch(state -> !state.present()
			&& state.data() instanceof SpatialOverlayRenderer.InventoryBackPaint));
		assertTrue(painter.states.stream().filter(state -> !state.present())
			.allMatch(state -> !(state.data() instanceof SpatialOverlayRenderer.InventoryBackPaint back)
				|| back.progressCoverage() == .40), "an outgoing list retains only resting marks");
	}

	private static SpatialOverlayRenderer.InventoryBackPaint back(Painter painter) {
		return (SpatialOverlayRenderer.InventoryBackPaint) painter.state(SpatialOverlayRenderer.InventoryBackPaint.class).data();
	}

	@Test
	void listReturnBetweenPaintsDoesNotRetreatThePreviouslyDrawnDwell() {
		var painter = new Painter();
		var session = new SpatialOverlayRenderer.Session();
		var view = view(true);
		var style = new SpatialOverlayRenderer.Style(100, 100, 1, 1, false, false);
		frame(session, painter, radial(null, 3), view, style, 950, 600, 0);
		frame(session, painter, radial(new SpatialController.DwellWindow("surface:back", 200, 400), 3),
			view.withBackAffordance(true), style, 950, 600, 400_000_000L);
		assertEquals(.90, back(painter).progressCoverage(), 1.0e-12);
		// The controller advanced its epoch by entering a row and returning to the
		// same list, but the renderer never received a frame containing that row menu.
		frame(session, painter, radial(null, 5), view, style, 950, 600, 401_000_000L);
		assertEquals(.40, back(painter).progressCoverage(), "the same list ID is now a different visit");
	}

	@Test
	void resizedDetachedContentUsesTheCurrentContentBudgetWithoutScalingOrAnOldCapacityEscape() {
		var painter = new Painter();
		var session = new SpatialOverlayRenderer.Session();
		var animated = new SpatialOverlayRenderer.Style(100, 100, 1, 1, 0, 1, false, false,
			SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, 0.30, 0.60);
		frame(session, painter, view(true), animated, 1000, 700, 0);
		frame(session, painter, view(true), animated, 1000, 700, DURATION);
		frame(session, painter, null, animated, 1000, 700, DURATION + 1);
		for (long elapsed : new long[] {2, DURATION / 2}) {
			frame(session, painter, null, animated, 320, 240, DURATION + elapsed);
			assertFalse(painter.states.isEmpty(), "the detached exit is still painted");
			var panel = painter.states.stream().filter(state -> state.data() instanceof SpatialOverlayRenderer.PanelPaint)
				.findFirst().orElseThrow();
			var paint = (SpatialOverlayRenderer.PanelPaint) panel.data();
			assertFalse(panel.present());
			assertEquals(96, paint.width());
			assertEquals(140, paint.height(), "four whole rows fit between the two 26px bands");
			assertEquals(22, painter.states.stream().filter(state -> state.data() instanceof SpatialOverlayRenderer.RowPaint)
				.map(state -> ((SpatialOverlayRenderer.RowPaint) state.data()).height()).findFirst().orElseThrow());
			@NotNull @Unmodifiable List<SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey,
				SpatialOverlayRenderer.@NotNull Paint>> rows = painter.states.stream().filter(state -> state.data() instanceof SpatialOverlayRenderer.RowPaint).toList();
			assertEquals(List.of("k13", "k14", "k15", "k16", "k17"), rows.stream()
				.map(state -> ((SpatialOverlayRenderer.RowPaint) state.data()).row().key()).toList(),
				"four logical slots leave two scaled neighbors on each side of the centered exit");
			assertEquals(panel.y(), rows.get(2).y(), 1e-8);
			assertEquals(panel.scale(), rows.get(2).scale(), 1e-8);
			// The resized four-slot strip uses the ordinary two-step scale, not the old large panel's curve.
			assertEquals(0.95 * panel.scale(), rows.getFirst().scale(), 1e-8);
			assertEquals(0.95 * panel.scale(), rows.getLast().scale(), 1e-8);
			assertEquals(panel.y() - rows.getFirst().y(), rows.getLast().y() - panel.y(), 1e-8);
			assertEquals(rows.getFirst().alpha(), rows.getLast().alpha(), 1e-8);
			assertTrue(rows.getFirst().alpha() > 0 && rows.getFirst().alpha() < rows.get(2).alpha());
			assertTrue(panel.scale() <= 1, "only the ordinary exit scale remains, not a new whole-pattern shrink");
		}
	}
}
