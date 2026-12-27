package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import nx.pingwheel.common.client.spatial.InventoryListModel;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialMenu;
import nx.pingwheel.common.render.SpatialInventoryView.Status;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Production radial/inventory planning and frame seam over recording paint for
 * the independent background coverage channel: the fractional 30%/60% bases,
 * the eligible-focus gains, the structural ancestor/disabled dimming, exactly
 * one final rounding (153 * 1.5 -&gt; 230), the inventory surface gains, the
 * retained-row/Forward rules and the foreground/acknowledgement independence.
 */
class SpatialOverlayRendererBackgroundTest {
	private static final long DURATION = 160_000_000L;
	private static final StringSplitter FONT = new StringSplitter((point, style) -> 6.0f);
	private static final SpatialController.Viewport VIEW = new SpatialController.Viewport(400, 300, 0, 0);
	private static final SpatialOverlayRenderer.Style NORMAL =
		new SpatialOverlayRenderer.Style(100, 100, 1, 1, 88, 1, true, false);
	private static final SpatialOverlayRenderer.Style REDUCED =
		new SpatialOverlayRenderer.Style(100, 100, 1, 1, 88, 1, true, true);
	private static final SpatialOverlayRenderer.Style HALF_WHEEL_REDUCED =
		new SpatialOverlayRenderer.Style(50, 75, 1, 1, 88, 1, true, true);

	private record Draw(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
		@Nullable SpatialOverlayRenderer.NodeLayout layout) {
		SpatialOverlayRenderer.NodePaint node() { return (SpatialOverlayRenderer.NodePaint) state.data(); }
	}
	private record Fill(String row, int left, int top, int right, int bottom, int color) {}
	private record Gradient(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
		double radius, double start, double span, int rgb, double coverage, double opacity, int centerAlpha) {}

	private static final class Painter implements SpatialOverlayRenderer.FramePainter {
		final List<Draw> draws = new ArrayList<>();
		final List<Fill> fills = new ArrayList<>();
		final List<Gradient> gradients = new ArrayList<>();
		final List<String> phases = new ArrayList<>();
		int connectors;
		public int lineHeight() { return 9; }
		public int width(FormattedText text) { return (int) Math.ceil(FONT.stringWidth(text)); }
		public StringSplitter splitter() { return FONT; }
		public void flush() { phases.add("flush"); }
		public boolean paint(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
			@Nullable SpatialOverlayRenderer.NodeLayout layout, SpatialOverlayRenderer.Style style) {
			draws.add(new Draw(state, layout));
			phases.add(SpatialOverlayRenderer.isRadialUnderlay(state.data()) ? "underlay" : "foreground");
			// The same primitive draw seam used by native submission routes into
			// the real gradient emitter here, without constructing GuiGraphics.
			SpatialOverlayRenderer.paintRadialUnderlay(state, style, (radius, start, span, rgb, coverage, opacity) -> {
				int[] center = {-1};
				RadialGradient.emit(radius, start, span, rgb, coverage, opacity,
					(x, y, color) -> { if (center[0] < 0) center[0] = color >>> 24; });
				gradients.add(new Gradient(state, radius, start, span, rgb, coverage, opacity, center[0]));
			});
			if (state.data() instanceof SpatialOverlayRenderer.@NotNull InventorySelectionPaint selection) {
				SpatialOverlayRenderer.@NotNull RowPaint row = selection.row();
				// This invokes the same decoration routine used by paintRow, not a
				// test-side interpretation of the transition coverage channel.
				SpatialOverlayRenderer.paintRowFills(row, style,
					SpatialOverlayRenderer.targetAlpha(state.alpha(), style), state.backgroundAlpha(),
					(left, top, right, bottom, color) -> fills.add(new Fill(row.row().key(), left, top, right, bottom, color)));
			}
			return true;
		}
		public void connector(SpatialOverlayRenderer.GuideLine line, double alpha) { connectors++; }
		void clear() { draws.clear(); fills.clear(); gradients.clear(); phases.clear(); connectors = 0; }
		Gradient gradient(String owner, String entry) {
			return gradients.stream().filter(value -> value.state().key().owner().equals(owner)
				&& value.state().key().entry().equals(entry)).findFirst().orElseThrow();
		}
		List<Draw> foreground() {
			return draws.stream().filter(draw -> !SpatialOverlayRenderer.isRadialUnderlay(draw.state().data())).toList();
		}
		List<Fill> overlays(String key) {
			return fills.stream().filter(fill -> fill.row().equals(key) && fill.right() - fill.left() > 1).toList();
		}
		boolean hasStripe(String key) {
			return fills.stream().anyMatch(fill -> fill.row().equals(key) && fill.right() - fill.left() == 1);
		}
		Draw node(String id) {
			return draws.stream().filter(draw -> draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node
				&& node.choice().id().equals(id)).findFirst().orElseThrow();
		}
		Draw presentNode(String id) {
			return draws.stream().filter(draw -> draw.state().present()
				&& draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node
				&& node.choice().id().equals(id)).findFirst().orElseThrow();
		}
		boolean pointerHidden() {
			return ((SpatialOverlayRenderer.ChromePaint) presentData(SpatialOverlayRenderer.ChromePaint.class).state().data())
				.pointerHidden();
		}
		boolean hasNode(String id) {
			return draws.stream().anyMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node
				&& node.choice().id().equals(id));
		}
		boolean hasPresentData(Class<?> type) {
			return draws.stream().anyMatch(draw -> draw.state().present() && type.isInstance(draw.state().data()));
		}
		Draw presentData(Class<?> type) {
			return draws.stream().filter(draw -> draw.state().present() && type.isInstance(draw.state().data()))
				.findFirst().orElseThrow();
		}
		Draw presentRow(String key) {
			return draws.stream().filter(draw -> draw.state().present()
				&& draw.state().data() instanceof SpatialOverlayRenderer.RowPaint row && row.row().key().equals(key))
				.findFirst().orElseThrow();
		}
		boolean hasRow(String key) {
			return draws.stream().anyMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.RowPaint row
				&& row.row().key().equals(key));
		}
		SpatialOverlayRenderer.FooterPaint footer() {
			return (SpatialOverlayRenderer.FooterPaint) presentData(SpatialOverlayRenderer.FooterPaint.class).state().data();
		}
	}

	private static SpatialController.Point p(double x, double y) { return new SpatialController.Point(x, y); }

	private static SpatialController.ChoiceView choice(String id, String action, boolean back, boolean disabled,
		boolean reserved, boolean branch) {
		return new SpatialController.ChoiceView(id, id, action, back, disabled, reserved, branch, false, 0, 180, null);
	}
	private static SpatialController.ChoiceView leaf(String id) { return choice(id, "action:" + id, false, false, false, false); }
	private static SpatialController.ChoiceView branch(String id) { return choice(id, null, false, false, false, true); }
	private static SpatialController.ChoiceView back(String id) { return choice(id, null, true, false, false, false); }
	private static SpatialController.ChoiceView disabled(String id) { return choice(id, "action:" + id, false, true, false, false); }
	private static SpatialController.ChoiceView reserved(String id) { return choice(id, "action:" + id, false, false, true, false); }

	private static SpatialController.MenuView menu(String id, SpatialController.Point origin, String focus,
		List<SpatialController.ChoiceView> choices) {
		return new SpatialController.MenuView(id, origin, p(0, 0), focus, choices);
	}

	private static SpatialController.Snapshot snapshot(List<SpatialController.MenuView> menus, SpatialController.Point pointer) {
		return snapshot(menus, pointer, false);
	}

	private static SpatialController.Snapshot snapshot(List<SpatialController.MenuView> menus, SpatialController.Point pointer,
		boolean strokeReached) {
		return new SpatialController.Snapshot(true, pointer, List.of(p(0, 0), pointer), menus.getLast().focusId(), menus,
			12, strokeReached);
	}

	private static List<SpatialOverlayTransitions.Target<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>>
		planned(SpatialController.Snapshot snapshot) {
		var targets = new ArrayList<SpatialOverlayTransitions.Target<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>>();
		SpatialOverlayRenderer.addRadial(targets, snapshot, choice -> Component.literal(choice.label()), null,
			VIEW.centerX(), VIEW.centerY(), SpatialOverlayRenderer.orbitFor(240.0), 88.0, 1.0);
		return targets;
	}

	private static double nodeCoverage(
		List<SpatialOverlayTransitions.Target<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>> targets,
		String id) {
		return targets.stream().filter(target -> target.data() instanceof SpatialOverlayRenderer.NodePaint node
			&& node.choice().id().equals(id)).findFirst().orElseThrow().backgroundAlpha();
	}

	private static double sectorCoverage(
		List<SpatialOverlayTransitions.Target<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>> targets,
		String id) {
		return targets.stream().filter(target -> target.data() instanceof SpatialOverlayRenderer.SectorPaint sector
			&& sector.choice().id().equals(id)).findFirst().orElseThrow().backgroundAlpha();
	}

	private static void frame(SpatialOverlayRenderer.Session session, SpatialController.@Nullable Snapshot radial,
		Painter painter, SpatialOverlayRenderer.Style style, long time, @Nullable SpatialInventoryView inventory) {
		frame(session, radial, painter, style, time, inventory, VIEW);
	}

	private static void frame(SpatialOverlayRenderer.Session session, SpatialController.@Nullable Snapshot radial,
		Painter painter, SpatialOverlayRenderer.Style style, long time, @Nullable SpatialInventoryView inventory,
		SpatialController.Viewport viewport) {
		painter.clear();
		session.drawFrame(radial, inventory, choice -> Component.literal(choice.back() ? "Back" : choice.label()),
			null, style, time, viewport, viewport.width(), viewport.height(), painter);
	}

	private static SpatialController controller(boolean hover) {
		var child = SpatialMenu.of("child", SpatialMenu.Choice.leaf("child-leaf", "C", "child-action"));
		var root = SpatialMenu.of("root",
			SpatialMenu.Choice.branch("branch", "B", child).withSector(0, 90),
			SpatialMenu.Choice.leaf("leaf", "L", "send").withOutlineColor(0x33AA55).withSector(90, 90),
			SpatialMenu.Choice.disabled("disabled", "D").withSector(180, 90),
			SpatialMenu.Choice.reserved("reserved", "R").withSector(270, 90));
		var controller = new SpatialController(root, new SpatialController.Tuning(24, 50, 1000, hover, 200));
		controller.start(0);
		return controller;
	}

	private static @Unmodifiable List<RecordingWheelGraphics.Vertex> nativeVertices(Draw draw,
		SpatialOverlayRenderer.Style style) throws ReflectiveOperationException {
		var graphics = new RecordingWheelGraphics();
		var painter = SpatialOverlayRenderer.nativePainter(graphics, new RecordingWheelGraphics.MarkerFont());
		painter.paint(draw.state(), draw.layout(), style);
		painter.finish();
		return graphics.batches().stream().flatMap(batch -> batch.vertices().stream()).toList();
	}

	private static void assertRestingNode(Draw resting, Draw actual) {
		assertEquals(resting.state().x(), actual.state().x(), 1.0e-12);
		assertEquals(resting.state().y(), actual.state().y(), 1.0e-12);
		assertEquals(resting.state().scale(), actual.state().scale(), 1.0e-12);
		assertEquals(resting.state().alpha(), actual.state().alpha(), 1.0e-12);
		assertEquals(resting.state().backgroundAlpha(), actual.state().backgroundAlpha(), 1.0e-12);
		assertEquals(resting.layout(), actual.layout());
		assertNull(actual.node().follower());
	}

	private static List<SpatialInventoryView.Row> rows(int count) {
		var rows = new ArrayList<SpatialInventoryView.Row>(count);
		for (int i = 0; i < count; i++) {
			rows.add(new SpatialInventoryView.Row("r" + i, "Row" + i, (long) i, null, Status.READY));
		}
		return rows;
	}

	private static SpatialController.Snapshot listSnapshot(SpatialController.Point pointer) {
		return snapshot(List.of(
			menu("root", p(0, 0), null, List.of(leaf("a"))),
			menu("list", p(90, 0), null, List.of())), pointer);
	}

	private static SpatialController.Snapshot itemSnapshot() {
		return snapshot(List.of(
			menu("root", p(0, 0), null, List.of(leaf("a"))),
			menu("list", p(90, 0), null, List.of()),
			menu("item", p(90, 90), "item:leaf", List.of(leaf("item:leaf")))), p(150, 90), true);
	}

	@Test
	void restingCoverageUsesTheFractionalThirtyAndSixtyPercentBases() {
		var choices = List.of(leaf("leaf"), back("back"), disabled("disabled"), reserved("reserved"));
		var targets = planned(snapshot(List.of(menu("root", p(0, 0), null, choices)), p(0, 0)));

		assertEquals(0.30, sectorCoverage(targets, "leaf"), 1.0e-12);
		assertEquals(0.60, nodeCoverage(targets, "leaf"), 1.0e-12);
		assertEquals(0.30, sectorCoverage(targets, "back"), 1.0e-12, "Back keeps the resting sector coverage");
		assertEquals(0.60, nodeCoverage(targets, "back"), 1.0e-12);
		assertEquals(0.15, sectorCoverage(targets, "disabled"), 1.0e-12);
		assertEquals(0.30, nodeCoverage(targets, "disabled"), 1.0e-12);
		assertEquals(0.15, sectorCoverage(targets, "reserved"), 1.0e-12);
		assertEquals(0.30, nodeCoverage(targets, "reserved"), 1.0e-12);
	}

	@Test
	void eligibleFocusAppliesTheConfirmedSectorAndBoxGainsToTheEntryAndItsSiblings() {
		var choices = List.of(leaf("leaf"), leaf("other"), back("back"), disabled("disabled"));
		var targets = planned(snapshot(List.of(menu("root", p(0, 0), "leaf", choices)), p(90, 0), true));

		assertEquals(0.42, sectorCoverage(targets, "leaf"), 1.0e-12);
		assertEquals(0.90, nodeCoverage(targets, "leaf"), 1.0e-12);
		assertEquals(0.12, sectorCoverage(targets, "other"), 1.0e-12);
		assertEquals(0.24, nodeCoverage(targets, "other"), 1.0e-12);
		assertEquals(0.12, sectorCoverage(targets, "back"), 1.0e-12, "an unfocused Back is dimmed as a sibling");
		assertEquals(0.24, nodeCoverage(targets, "back"), 1.0e-12);
		assertEquals(0.06, sectorCoverage(targets, "disabled"), 1.0e-12, "the disabled factor multiplies the sibling gain");
		assertEquals(0.12, nodeCoverage(targets, "disabled"), 1.0e-12);

		var branchTargets = planned(snapshot(List.of(menu("root", p(0, 0), "branch",
			List.of(branch("branch"), leaf("other")))), p(90, 0), true));
		assertEquals(0.90, nodeCoverage(branchTargets, "branch"), 1.0e-12, "an actionless branch focus is eligible");
		assertEquals(0.24, nodeCoverage(branchTargets, "other"), 1.0e-12);
	}

	@Test
	void disabledAndReservedKeepOwnDirectionalEmphasisWithoutBackgroundGainsOnEitherSideOfStroke() {
		for (String focus : List.of("disabled", "reserved")) {
			var controller = controller(false);
			int dx = focus.equals("reserved") ? -1 : 0;
			int dy = focus.equals("disabled") ? 1 : 0;
			controller.movePhysical(dx * 40, dy * 40, 1);
			for (int step = 0; step < 2; step++) {
				var snapshot = controller.snapshot();
				assertEquals(focus, snapshot.focusId());
				var targets = planned(snapshot);
				assertEquals(0.30, sectorCoverage(targets, "leaf"), 1.0e-12, focus);
				assertEquals(0.60, nodeCoverage(targets, "leaf"), 1.0e-12, focus);
				assertEquals(0.15, sectorCoverage(targets, focus), 1.0e-12, focus);
				assertEquals(0.30, nodeCoverage(targets, focus), 1.0e-12, focus);
				var node = targets.stream().filter(target -> target.data() instanceof SpatialOverlayRenderer.NodePaint
					&& target.key().entry().equals(focus)).findFirst().orElseThrow();
				assertTrue(((SpatialOverlayRenderer.NodePaint) node.data()).selected(), focus);
				assertEquals(SpatialOverlayRenderer.NODE_SELECTED_SCALE, node.scale(), 1.0e-12, focus);
				controller.movePhysical(dx * 10, dy * 10, step + 2L);
			}
		}
	}

	@Test
	void directLeafPreviewChangesOnlySectorPaintAndStillCommitsOnRelease() throws ReflectiveOperationException {
		RecordingWheelGraphics.bootstrap();
		var controller = controller(false);
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var style = HALF_WHEEL_REDUCED;

		controller.movePhysical(24, 0, 1);
		var deadzone = controller.snapshot();
		assertNull(deadzone.focusId(), "the exact deadzone boundary is inclusive");
		frame(session, deadzone, painter, style, 0, null);
		assertEquals(38, painter.gradient("root", "leaf").centerAlpha());
		assertEquals(38, painter.gradient("root", "branch").centerAlpha());
		var guide = painter.presentData(SpatialOverlayRenderer.GuidePaint.class);
		@Unmodifiable List<Draw> resting = List.of(painter.node("leaf"), painter.node("branch"),
			painter.node("disabled"), painter.node("reserved"));
		@Unmodifiable List<RecordingWheelGraphics.Vertex> leafTitle = nativeVertices(resting.getFirst(), style);
		assertEquals(0x73000000, leafTitle.getFirst().argb(), "the resting frame uses target opacity, not wheel opacity");

		controller.movePhysical(8, -24, 2); // (32, -24), r = 40, with no prior stroke crossing.
		var preview = controller.snapshot();
		assertEquals("leaf", preview.focusId());
		var previewTargets = planned(preview);
		assertEquals(0.42, sectorCoverage(previewTargets, "leaf"), 1.0e-12);
		assertEquals(0.12, sectorCoverage(previewTargets, "branch"), 1.0e-12);
		assertEquals(0.06, sectorCoverage(previewTargets, "disabled"), 1.0e-12);
		assertEquals(0.06, sectorCoverage(previewTargets, "reserved"), 1.0e-12);
		frame(session, preview, painter, style, 1, null);
		assertEquals(54, painter.gradient("root", "leaf").centerAlpha(), "42% at half wheel opacity");
		assertEquals(15, painter.gradient("root", "branch").centerAlpha(), "12% at half wheel opacity");
		for (Draw draw : resting) assertRestingNode(draw, painter.presentNode(draw.node().choice().id()));
		assertEquals(leafTitle, nativeVertices(painter.presentNode("leaf"), style), "no selected fill RGB, border or glyph styling");
		assertEquals(guide, painter.presentData(SpatialOverlayRenderer.GuidePaint.class));
		assertFalse(painter.pointerHidden());
		assertEquals(0, painter.connectors);
		assertEquals(preview.trail(), session.trailPoints(), "direct preview leaves history owned by the logical pointer");
		assertEquals(new SpatialController.Release.Committed("leaf", "send"), controller.release(3));
	}

	@Test
	void sameBranchFocusCrossesStrokeAndReturnsThroughExistingMotionAndPointerHandoff() {
		var controller = controller(false);
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		controller.movePhysical(24, -32, 1); // r = 40, in the branch's sector.
		var preview = controller.snapshot();
		assertEquals("branch", preview.focusId());
		frame(session, preview, painter, NORMAL, 0, null);
		frame(session, preview, painter, NORMAL, DURATION, null);
		var restBranch = painter.presentNode("branch");
		var restLeaf = painter.presentNode("leaf");
		assertEquals(0.60, restBranch.state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.60, restLeaf.state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.42, painter.gradient("root", "branch").coverage(), 1.0e-12);
		assertFalse(painter.pointerHidden());

		controller.movePhysical(6, -8, 2); // (30, -40), r = 50 exactly, both components below stroke.
		var full = controller.snapshot();
		assertEquals("branch", full.focusId());
		assertEquals(1, full.menus().size(), "full appearance is not conditional on a turn or dwell opening the child");
		long crossed = DURATION + 1;
		frame(session, full, painter, NORMAL, crossed, null);
		assertEquals(restBranch.state().backgroundAlpha(), painter.presentNode("branch").state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.60, painter.presentNode("leaf").state().backgroundAlpha(), 1.0e-12);
		assertTrue(painter.pointerHidden(), "the already visible branch takes over on its successful crossing paint");
		assertEquals(1, painter.connectors);

		frame(session, full, painter, NORMAL, crossed + DURATION / 2, null);
		assertEquals(0.75, painter.presentNode("branch").state().backgroundAlpha(), 1.0e-12,
			"the retained box grows from resting to focused coverage, not from transparent");
		assertEquals(0.42, painter.presentNode("leaf").state().backgroundAlpha(), 1.0e-12,
			"the sibling box interpolates independently from the already enhanced sector");
		assertEquals(0.12, painter.gradient("root", "leaf").coverage(), 1.0e-12);
		assertTrue(painter.pointerHidden());

		frame(session, full, painter, NORMAL, crossed + DURATION, null);
		var follower = painter.presentNode("branch");
		assertEquals(VIEW.centerX() + 30, follower.state().x(), 1.0e-12);
		assertEquals(VIEW.centerY() - 40, follower.state().y(), 1.0e-12);
		assertEquals(0.90, follower.state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.24, painter.presentNode("leaf").state().backgroundAlpha(), 1.0e-12);
		assertEquals(1, painter.connectors);
		assertEquals(full.pointer(), session.trailPoints().getLast());

		controller.movePhysical(-6, 8, 3);
		var retreated = controller.snapshot();
		assertEquals("branch", retreated.focusId());
		long returned = crossed + DURATION + 1;
		frame(session, retreated, painter, NORMAL, returned, null);
		assertFalse(painter.pointerHidden(), "the returning title cannot keep the crosshair hidden");
		assertEquals(0, painter.connectors);
		assertEquals(full.pointer(), session.trailPoints().getLast(), "the normal-motion trail return starts from the displayed endpoint");
		frame(session, retreated, painter, NORMAL, returned + DURATION / 2, null);
		assertEquals(0.75, painter.presentNode("branch").state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.42, painter.presentNode("leaf").state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.42, painter.gradient("root", "branch").coverage(), 1.0e-12, "the focus keeps its sector gain during the retreat");
		frame(session, retreated, painter, NORMAL, returned + DURATION, null);
		assertRestingNode(restBranch, painter.presentNode("branch"));
		assertRestingNode(restLeaf, painter.presentNode("leaf"));
		assertEquals(retreated.pointer(), session.trailPoints().getLast(), "trail ownership settles back to the pointer");

		controller.movePhysical(6, -8, 4);
		frame(session, controller.snapshot(), painter, REDUCED, returned + DURATION + 1, null);
		assertTrue(painter.pointerHidden(), "reduced motion gives the successful follower ownership on the crossing frame");
		assertEquals(0.24, painter.presentNode("leaf").state().backgroundAlpha(), 1.0e-12);
		assertEquals(1, painter.connectors);
	}

	@Test
	void radialBackKeepsBothBandsSectorGainsButOnlyGrowsFromStrokeWithoutEverFollowing() throws ReflectiveOperationException {
		RecordingWheelGraphics.bootstrap();
		var controller = controller(true);
		controller.movePhysical(0, -90, 1);
		controller.tick(1001);
		var idle = controller.snapshot();
		assertEquals("child", idle.menus().getLast().menuId());
		assertEquals(p(0, -90), idle.menus().getLast().origin());
		var viewport = new SpatialController.Viewport(400, 300, 0, 90);
		controller.constrainPointer(viewport, 1001);
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var style = HALF_WHEEL_REDUCED;
		frame(session, idle, painter, style, 1001_000_000L, null, viewport);
		var restingBack = painter.presentNode("child:back");
		var restingLeaf = painter.presentNode("child-leaf");
		var breadcrumb = painter.presentNode("branch");
		@Unmodifiable List<RecordingWheelGraphics.Vertex> restingTitle = nativeVertices(restingBack, style);
		@Unmodifiable List<RecordingWheelGraphics.Vertex> links =
			nativeVertices(painter.presentData(SpatialOverlayRenderer.LinkPaint.class), style);
		assertFalse(links.isEmpty());
		assertEquals(.40, restingBack.node().progressCoverage());

		controller.movePhysical(0, 40, 1002); // Back toward the parent: r = 40 from child, 50 from root.
		controller.tick(1052);
		var preview = controller.snapshot();
		assertEquals("child:back", preview.focusId());
		frame(session, preview, painter, style, 1052_000_000L, null, viewport);
		assertEquals(54, painter.gradient("child", "child:back").centerAlpha());
		assertEquals(15, painter.gradient("child", "child-leaf").centerAlpha());
		var backPreview = painter.presentNode("child:back");
		assertRestingNode(restingBack, backPreview);
		assertRestingNode(restingLeaf, painter.presentNode("child-leaf"));
		assertRestingNode(breadcrumb, painter.presentNode("branch"));
		assertNull(preview.dwellWindow());
		assertEquals(.40, backPreview.node().progressCoverage());
		assertEquals(restingTitle, nativeVertices(backPreview, style), "the sector hint leaves the complete Back title at rest");
		assertEquals(links, nativeVertices(painter.presentData(SpatialOverlayRenderer.LinkPaint.class), style),
			"the Back sector hint does not replace or dim the existing menu link");
		assertFalse(painter.pointerHidden());
		assertEquals(0, painter.connectors);

		controller.movePhysical(0, 10, 1102); // r = 50 from child, only 40 from root.
		var full = controller.snapshot();
		assertEquals("child:back", full.focusId());
		frame(session, full, painter, style, 1102_000_000L, null, viewport);
		assertEquals(54, painter.gradient("child", "child:back").centerAlpha());
		assertEquals(15, painter.gradient("child", "child-leaf").centerAlpha());
		var selectedBack = painter.presentNode("child:back");
		assertEquals(0.60, selectedBack.state().backgroundAlpha(), 1.0e-12, "Back keeps its own base box coverage");
		assertEquals(SpatialOverlayRenderer.NODE_SELECTED_SCALE, selectedBack.state().scale(), 1.0e-12);
		assertEquals(1.0, selectedBack.state().alpha(), 1.0e-12);
		assertNull(selectedBack.node().follower());
		assertRestingNode(restingLeaf, painter.presentNode("child-leaf"));
		assertRestingNode(breadcrumb, painter.presentNode("branch"));
		assertEquals(new SpatialController.DwellWindow("child:back", 1102, 200), full.dwellWindow());
		assertEquals(.40, selectedBack.node().progressCoverage(), "time below stroke gives no head start");
		@Unmodifiable List<RecordingWheelGraphics.Vertex> selectedTitle = nativeVertices(selectedBack, style);
		assertEquals(0x731A1A1A, selectedTitle.getFirst().argb(), "Back restores its own selected frame color");
		assertFalse(painter.pointerHidden());
		assertEquals(0, painter.connectors);
		assertEquals(full.trail(), session.trailPoints(), "neither Back band lets a title take the trail");

		controller.movePhysical(8, 0, 1152); // Still over stroke and in Back: neither follow nor restart.
		controller.tick(1202);
		frame(session, controller.snapshot(), painter, style, 1202_000_000L, null, viewport);
		var growing = painter.presentNode("child:back");
		assertRestingNode(selectedBack, growing);
		assertEquals(.90, growing.node().progressCoverage(), 1.0e-12);
		@Unmodifiable List<RecordingWheelGraphics.Vertex> grownTitle = nativeVertices(growing, style);
		assertEquals(selectedTitle.size(), grownTitle.size(), "growth adds no rear frame or perimeter ink");
		assertEquals(selectedTitle.subList(0, 4), grownTitle.subList(0, 4));
		assertNotEquals(selectedTitle.subList(4, 12), grownTitle.subList(4, 12), "only the two line ends grow");
		assertEquals(selectedTitle.subList(12, selectedTitle.size()), grownTitle.subList(12, grownTitle.size()));
		assertFalse(painter.pointerHidden());
		assertEquals(0, painter.connectors);

		controller.movePhysical(-8, -10, 1203);
		assertEquals("child:back", controller.snapshot().focusId());
		frame(session, controller.snapshot(), painter, style, 1203_000_000L, null, viewport);
		assertEquals(restingTitle, nativeVertices(painter.presentNode("child:back"), style), "reduced motion withdraws immediately");
		controller.movePhysical(0, 10, 1204);
		frame(session, controller.snapshot(), painter, style, 1204_000_000L, null, viewport);
		assertEquals(selectedTitle, nativeVertices(painter.presentNode("child:back"), style), "re-crossing starts fresh");
	}

	@Test
	void ancestorLevelsApplyStructuralDimmingWithoutTheForegroundUnselectedFactor() {
		var root = menu("root", p(0, 0), null, List.of(branch("content"), leaf("danger")));
		var content = new SpatialController.MenuView("content", p(30, -20), p(0, 0), null,
			List.of(branch("child"), back("content:back")), "content");
		var child = new SpatialController.MenuView("child", p(70, 30), p(30, -20), null,
			List.of(leaf("child:leaf")), "child");
		var targets = planned(snapshot(List.of(root, content, child), p(0, 0)));

		assertEquals(0.21, nodeCoverage(targets, "content"), 1.0e-12, "60% * the ancestor 0.35 factor");
		assertTrue(targets.stream().noneMatch(target -> target.data() instanceof SpatialOverlayRenderer.SectorPaint sector
			&& sector.choice().id().equals("content")), "the ancestor breadcrumb contributes no sector");
		assertEquals(0.21, nodeCoverage(targets, "child"), 1.0e-12, "the second breadcrumb uses the same structural dimming");
		assertTrue(targets.stream().noneMatch(target -> target.key().entry().equals("content:back")),
			"the ancestor Back contributes neither foreground nor background coverage");
		assertFalse(nodeCoverage(targets, "content") == 0.6 * 0.35 * 0.8,
			"the foreground unselected 0.8 factor is not applied a second time");
		assertTrue(targets.stream().noneMatch(target -> target.data() instanceof SpatialOverlayRenderer.NodePaint node
			&& node.choice().id().equals("danger")), "hidden ancestor siblings stay absent from planning");
	}

	@Test
	void finalByteRoundsExactlyOnceAndKeepsTheSixtyPercentFocusedEndpoint() {
		double focusedBox = SpatialOverlayRenderer.backgroundCoverage(60.0, 1.5, 1.0);
		assertEquals(0.9, focusedBox);
		assertEquals((int) Math.round(255.0 * 60 / 100.0 * 1.5), SpatialOverlayRenderer.backgroundChannel(focusedBox, 100.0));
		assertEquals(230, SpatialOverlayRenderer.backgroundChannel(focusedBox, 100.0),
			"153 * 1.5 must reach the correct endpoint byte, not one below the half");
		assertEquals(153, SpatialOverlayRenderer.backgroundChannel(
			SpatialOverlayRenderer.backgroundCoverage(60.0, 1.0, 1.0), 100.0));
		assertEquals(77, SpatialOverlayRenderer.backgroundChannel(
			SpatialOverlayRenderer.backgroundCoverage(30.0, 1.0, 1.0), 100.0), "the fractional 30% base is preserved");
		assertEquals(107, SpatialOverlayRenderer.backgroundChannel(
			SpatialOverlayRenderer.backgroundCoverage(30.0, 1.4, 1.0), 100.0));
		assertEquals(80, SpatialOverlayRenderer.backgroundChannel(
			SpatialOverlayRenderer.backgroundCoverage(30.0, 1.4, 1.0), 75.0));
		assertEquals(38, SpatialOverlayRenderer.backgroundChannel(
			SpatialOverlayRenderer.backgroundCoverage(30.0, 1.0, 0.5), 100.0));
		assertEquals(54, SpatialOverlayRenderer.backgroundChannel(
			SpatialOverlayRenderer.backgroundCoverage(60.0, 1.0, 0.35), 100.0));
		assertEquals(27, SpatialOverlayRenderer.backgroundChannel(
			SpatialOverlayRenderer.backgroundCoverage(60.0, 1.0, 0.175), 100.0));
		assertEquals(0, SpatialOverlayRenderer.backgroundChannel(0.9, 0.0));
		int packed = SpatialOverlayRenderer.withBackgroundAlpha(0xCC1A1A1A, focusedBox, 100.0);
		assertEquals(230, packed >>> 24);
		assertEquals(0x1A1A1A, packed & 0x00FFFFFF, "only the alpha byte is recomputed");
	}

	@Test
	void eachOpacityKnobReachesOnlyItsOwnBackgroundLayer() {
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var radial = snapshot(List.of(menu("root", p(0, 0), null, List.of(leaf("leaf")))), p(0, 0));

		frame(session, radial, painter, new SpatialOverlayRenderer.Style(100, 0, 1, 1, 88, 1, true, true), 0, null);
		assertTrue(painter.hasPresentData(SpatialOverlayRenderer.SectorPaint.class),
			"wheel opacity keeps only the sector underlay");
		assertFalse(painter.hasPresentData(SpatialOverlayRenderer.NodePaint.class),
			"zero target opacity drops the text-bearing box layer and its foreground");
		assertTrue(painter.hasPresentData(SpatialOverlayRenderer.ChromePaint.class));

		frame(session, radial, painter, new SpatialOverlayRenderer.Style(0, 100, 1, 1, 88, 1, true, true), 1, null);
		assertFalse(painter.hasPresentData(SpatialOverlayRenderer.SectorPaint.class),
			"zero wheel opacity drops the sector underlay");
		assertTrue(painter.hasPresentData(SpatialOverlayRenderer.NodePaint.class));

		frame(session, radial, painter, new SpatialOverlayRenderer.Style(0, 0, 1, 1, 88, 1, true, true), 2, null);
		assertFalse(painter.hasPresentData(SpatialOverlayRenderer.NodePaint.class));
		assertFalse(painter.hasPresentData(SpatialOverlayRenderer.SectorPaint.class));
		assertTrue(session.paintedChoiceIds().isEmpty());
	}

	private static void assertUnderlayBatch(Painter painter) {
		assertFalse(painter.gradients.isEmpty());
		assertEquals(2, painter.phases.stream().filter("flush"::equals).count(),
			"one boundary before the entire batch and one before foreground, never one per sector or band");
		assertEquals("flush", painter.phases.getFirst(), "pre-existing GUI work finishes first");
		int end = painter.phases.lastIndexOf("flush");
		assertEquals(painter.gradients.size(), end - 1);
		assertTrue(painter.phases.subList(1, end).stream().allMatch("underlay"::equals));
		assertTrue(painter.phases.subList(end + 1, painter.phases.size()).stream().allMatch("foreground"::equals),
			"guides, trail, panels, titles, text and icons begin only after the underlay batch finishes");
	}

	@Test
	void rootActiveSubmenuBackAndDetachedExitUseTheProductionGradientRoute() {
		var painter = new Painter();
		var session = new SpatialOverlayRenderer.Session();
		var style = new SpatialOverlayRenderer.Style(50, 70, 1, 1, 88, 1, false, true);
		var rootChoice = new SpatialController.ChoiceView("danger", "Danger", "action:danger",
			false, false, false, false, true, 332.5, 55, null);
		var contentChoice = new SpatialController.ChoiceView("content", "Content", null,
			false, false, false, true, true, 27.5, 180, null);
		var rootBack = new SpatialController.ChoiceView("root:back", "Back", null,
			true, false, false, false, true, 207.5, 125, null);
		var root = menu("root", p(0, 0), null, List.of(rootChoice, contentChoice, rootBack));
		frame(session, snapshot(List.of(root), p(0, 0)), painter, style, 0, null);
		var gradient = painter.gradient("root", "danger");
		assertEquals(332.5, gradient.start());
		assertEquals(55, gradient.span());
		assertEquals(((SpatialOverlayRenderer.SectorPaint) gradient.state().data()).radius(), gradient.radius());
		assertEquals(0.30, gradient.coverage(), 1.0e-12, "the original unquantized coverage reaches the draw seam");
		assertEquals(50, gradient.opacity());
		assertEquals(38, gradient.centerAlpha(), "opacity multiplies once; pre-rounded coverage would produce 39");
		assertEquals(SpatialOverlayRenderer.SECTOR_BACKGROUND, gradient.rgb(), "the base color is not repacked first");
		assertUnderlayBatch(painter);
		var foreground = painter.foreground();
		frame(session, snapshot(List.of(root), p(0, 0)), painter,
			new SpatialOverlayRenderer.Style(100, 70, 1, 1, 88, 1, false, true), 1, null);
		assertEquals(foreground, painter.foreground(), "wheel opacity changes no frame, foreground or chrome state");

		var childChoice = new SpatialController.ChoiceView("child:leaf", "Leaf", "action:leaf",
			false, false, false, false, true, 37, 180, null);
		var childBack = new SpatialController.ChoiceView("child:back", "Back", null,
			true, false, false, false, true, 217, 180, null);
		var child = new SpatialController.MenuView("child", p(70, 30), p(0, 0), null,
			List.of(childChoice, childBack), "content");
		var nested = snapshot(List.of(root, child), p(0, 0));
		frame(session, nested, painter, style, 2, null);
		assertEquals(2, painter.gradients.size(), "only the active submenu's two sectors remain");
		assertEquals(37, painter.gradient("child", "child:leaf").start());
		assertEquals(180, painter.gradient("child", "child:leaf").span());
		assertEquals(217, painter.gradient("child", "child:back").start());
		assertEquals(180, painter.gradient("child", "child:back").span());
		assertEquals(0.30, painter.gradient("child", "child:back").coverage(), 1.0e-12,
			"the active Back keeps its resting underlay coverage");
		assertUnderlayBatch(painter);

		var animated = new SpatialOverlayRenderer.Style(50, 70, 1, 1, 88, 1, false, false);
		session = new SpatialOverlayRenderer.Session();
		frame(session, nested, painter, animated, 0, null);
		frame(session, nested, painter, animated, DURATION, null);
		frame(session, null, painter, animated, DURATION + 1, null);
		assertEquals(2, painter.gradients.size());
		assertTrue(painter.gradients.stream().noneMatch(value -> value.state().present()));
		frame(session, null, painter, animated, DURATION + 1 + DURATION / 2, null);
		assertEquals(0.15, painter.gradient("child", "child:leaf").coverage(), 1.0e-12);
		assertEquals(19, painter.gradient("child", "child:leaf").centerAlpha());
		assertUnderlayBatch(painter);
	}

	@Test
	void activeInventoryBackAndActiveItemSectorsUseTheGradientBatchInTheirOwnModes() {
		for (boolean backLeft : new boolean[] {true, false}) {
			var painter = new Painter();
			var session = new SpatialOverlayRenderer.Session();
			var style = new SpatialOverlayRenderer.Style(50, 70, 1, 1, 88, 1, false, true);
			var view = new SpatialInventoryView("list", true, rows(1), 0, 0, 1, backLeft, Status.READY, 0, 0);
			frame(session, listSnapshot(p(90, 0)), painter, style, 0, view);
			assertEquals(1, painter.gradients.size(), "panel, header, row and Back title never take the radial route");
			var gradient = painter.gradients.getFirst();
			assertTrue(gradient.state().data() instanceof SpatialOverlayRenderer.InventoryBackSectorPaint);
			assertEquals(backLeft ? 180 : 0, gradient.start());
			assertEquals(180, gradient.span());
			assertEquals(0.30, gradient.coverage(), 1.0e-12);
			assertEquals(50, gradient.opacity());
			assertEquals(38, gradient.centerAlpha());
			assertUnderlayBatch(painter);
			var foreground = painter.foreground();
			frame(session, listSnapshot(p(90, 0)), painter,
				new SpatialOverlayRenderer.Style(100, 70, 1, 1, 88, 1, false, true), 1, view);
			assertEquals(foreground, painter.foreground(), "Back frame, panel, row/icon and progress keep their own appearance");

			frame(session, itemSnapshot(), painter, style, 2, view.withNavigation("r0", true, true));
			assertEquals(1, painter.gradients.size(), "the inactive list no longer submits its Back semicircle beside the item sector");
			assertEquals(54, painter.gradient("item", "item:leaf").centerAlpha());
			assertFalse(painter.hasPresentData(SpatialOverlayRenderer.InventoryBackPaint.class));
			assertTrue(painter.hasPresentData(SpatialOverlayRenderer.PanelPaint.class), "only the exterior affordance is hidden");
			assertUnderlayBatch(painter);

			frame(session, listSnapshot(p(90, 0)), painter,
				new SpatialOverlayRenderer.Style(50, 0, 1, 1, 88, 1, false, true), 3, view);
			assertEquals(1, painter.gradients.size());
			assertEquals(38, painter.gradients.getFirst().centerAlpha(), "target opacity never scales a radial underlay");
			assertFalse(painter.hasPresentData(SpatialOverlayRenderer.InventoryBackPaint.class));
			assertFalse(painter.hasPresentData(SpatialOverlayRenderer.PanelPaint.class));

			frame(session, listSnapshot(p(90, 0)), painter,
				new SpatialOverlayRenderer.Style(0, 70, 1, 1, 88, 1, false, true), 4, view);
			assertTrue(painter.gradients.isEmpty());
			assertFalse(painter.phases.contains("flush"), "an invisible underlay creates no extra batch or flush");
			assertTrue(painter.hasPresentData(SpatialOverlayRenderer.InventoryBackPaint.class));
			assertTrue(painter.hasPresentData(SpatialOverlayRenderer.PanelPaint.class));

			var animated = new SpatialOverlayRenderer.Style(50, 70, 1, 1, 88, 1, false, false);
			session = new SpatialOverlayRenderer.Session();
			frame(session, listSnapshot(p(90, 0)), painter, animated, 0, view);
			frame(session, listSnapshot(p(90, 0)), painter, animated, DURATION, view);
			frame(session, null, painter, animated, DURATION + 1, null);
			frame(session, null, painter, animated, DURATION + 1 + DURATION / 2, null);
			assertEquals(1, painter.gradients.size(), "the detached Back half keeps the same gradient route");
			assertFalse(painter.gradients.getFirst().state().present());
			assertEquals(backLeft ? 180 : 0, painter.gradients.getFirst().start());
			assertEquals(0.15, painter.gradients.getFirst().coverage(), 1.0e-12);
			assertEquals(19, painter.gradients.getFirst().centerAlpha());
			assertUnderlayBatch(painter);
		}
	}

	@Test
	void underlayAdmissionUsesItsBackgroundPeakNotTheUnrelatedForegroundChannel() {
		var style = new SpatialOverlayRenderer.Style(50, 100, 1, 1, true, true);
		var painter = new Painter();
		for (SpatialOverlayRenderer.Paint data : List.of(new SpatialOverlayRenderer.SectorPaint(leaf("leaf"), 60),
			new SpatialOverlayRenderer.InventoryBackSectorPaint(60, 180, null))) {
			assertTrue(SpatialOverlayRenderer.renders(data, 1, style), "the historical single-channel form remains supported");
			for (double coverage : new double[] {0, 0.001}) {
				assertFalse(SpatialOverlayRenderer.renders(data, 1, coverage, style));
				painter.paint(new SpatialOverlayTransitions.State<>(new SpatialOverlayRenderer.VisualKey("probe", "", ""),
					0, 0, 1, 1, true, data, coverage), null, style);
			}
			assertTrue(painter.gradients.isEmpty(), "even direct draw admission cannot queue quantized-zero geometry");
			assertTrue(SpatialOverlayRenderer.renders(data, 0, 0.30, style));
			painter.paint(new SpatialOverlayTransitions.State<>(new SpatialOverlayRenderer.VisualKey("probe", "", ""),
				0, 0, 1, 0, true, data, 0.30), null, style);
			assertEquals(38, painter.gradients.getFirst().centerAlpha(), "background-only paint retains the original coverage");
			painter.clear();
		}
	}

	@Test
	void backgroundOnlyPaintIsAdmittedButNeverAcknowledges() {
		var node = new SpatialOverlayRenderer.NodePaint(leaf("leaf"), Component.literal("leaf"), false);
		assertEquals(0.0, SpatialOverlayRenderer.layerAlpha(node, 0.0, NORMAL), 1.0e-12);
		assertTrue(SpatialOverlayRenderer.backgroundLayerAlpha(node, 0.6, NORMAL) > 0.0);
		assertTrue(SpatialOverlayRenderer.renders(node, 0.0, 0.6, NORMAL),
			"a bright background alone admits its paint");
		assertFalse(SpatialOverlayRenderer.renders(node, 0.0, 0.0, NORMAL));
		assertFalse(SpatialOverlayRenderer.acknowledgesNodePaint(true, true, 0.0, NORMAL),
			"an invisible foreground can never acknowledge, however bright the background");
		assertEquals(1.0, SpatialOverlayRenderer.nodeAlpha(true, true, false));
		assertEquals(0.8, SpatialOverlayRenderer.nodeAlpha(true, false, false));
		assertEquals(0.35, SpatialOverlayRenderer.nodeAlpha(false, false, false));
		assertEquals(0.4, SpatialOverlayRenderer.nodeAlpha(true, false, true));
	}

	@Test
	void frameBackgroundsFadeWithTheirOwnChannelAndDetachedExitKeepsThem() {
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var radial = snapshot(List.of(menu("root", p(0, 0), null, List.of(leaf("leaf")))), p(0, 0));

		frame(session, radial, painter, NORMAL, 0, null);
		assertFalse(painter.hasNode("leaf"), "a fully transparent appearance paints nothing");
		frame(session, radial, painter, NORMAL, DURATION / 2, null);
		assertEquals(0.4, painter.node("leaf").state().alpha(), 1.0e-12);
		assertEquals(0.3, painter.node("leaf").state().backgroundAlpha(), 1.0e-12);
		frame(session, radial, painter, NORMAL, DURATION, null);
		assertEquals(0.6, painter.node("leaf").state().backgroundAlpha(), 1.0e-12);

		frame(session, null, painter, NORMAL, DURATION + 1, null);
		var detached = painter.node("leaf");
		assertFalse(detached.state().present());
		assertEquals(0.6, detached.state().backgroundAlpha(), 1.0e-12,
			"the detached exit starts at the displayed coverage");
		frame(session, null, painter, NORMAL, DURATION + 1 + DURATION / 2, null);
		assertEquals(0.3, painter.node("leaf").state().backgroundAlpha(), 1.0e-12,
			"the detached coverage fades toward zero on its own interval");
	}

	@Test
	void standaloneInventoryProjectionKeepsItsRestingExteriorBackAndListCoverage() {
		@NotNull InventoryListModel model = new InventoryListModel(3);
		model.open(List.of(new InventoryListModel.Entry("selected", "Selected", 2L, null),
			new InventoryListModel.Entry("other", "Other", 1L, null),
			new InventoryListModel.Entry("last", "Last", 0L, null)), 0, 0, 0);
		var snapshot = model.snapshot();
		// Match drawInventoryList's legacy projection and style, with no radial
		// menu and no retained resource row. Let the ordinary appearance settle.
		var view = SpatialOverlayRenderer.inventoryView("legacy-list", snapshot, snapshot.entries().size(),
			Map.of(), Status.fromName(snapshot.status().name()));
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		frame(session, null, painter, SpatialOverlayRenderer.Style.NATIVE, 0, view);
		frame(session, null, painter, SpatialOverlayRenderer.Style.NATIVE, DURATION, view);

		var panel = painter.presentData(SpatialOverlayRenderer.PanelPaint.class).state();
		// Compatibility oracle (3e821cb2): the standalone list uses resting
		// coverage, not the emphasis granted to a controller's active list menu.
		assertEquals(0.42, panel.backgroundAlpha(), 1.0e-12);
		assertEquals(0.42, painter.presentData(SpatialOverlayRenderer.HeaderPaint.class).state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.42, painter.presentData(SpatialOverlayRenderer.InventorySelectionPaint.class).state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.0, painter.presentRow("selected").state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.0, painter.presentRow("other").state().backgroundAlpha(), 1.0e-12);
		assertFalse(painter.hasRow("last"), "a three-slot strip centered on the first row has only one lower neighbor");
		assertAll("standalone list exterior Back",
			() -> {
				assertTrue(painter.hasPresentData(SpatialOverlayRenderer.InventoryBackPaint.class), "the Back rectangle must paint");
				var title = painter.presentData(SpatialOverlayRenderer.InventoryBackPaint.class).state();
				var back = (SpatialOverlayRenderer.InventoryBackPaint) title.data();
				assertFalse(back.back().focused());
				assertEquals(0.40, back.progressCoverage(), "without a controller dwell the two resting ends cover 40% together");
				assertTrue(title.x() + back.width() / 2 < panel.x() - ((SpatialOverlayRenderer.PanelPaint) panel.data()).width() / 2,
					"the whole Back rectangle is outside the left panel edge");
			},
			() -> {
				assertEquals(1, painter.gradients.size(), "the Back semicircle must reach the underlay emitter");
				var half = painter.gradients.getFirst();
				assertEquals(180.0, half.start(), "the outer underlay faces left");
				assertEquals(180.0, half.span());
				assertEquals(0.30, half.coverage(), 1.0e-12, "the Back underlay is not focus-enhanced");
			});
	}

	@Test
	void activeListSurfaceCoverageTheSelectedRowGainsAndRetainedRowFiltering() {
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var view = new SpatialInventoryView("list", true, rows(6), 2, 0, 3, true, Status.READY, 0, 0)
			.withSelectedRowCenterY(0.0).withNavigation(null, false, true);

		frame(session, listSnapshot(p(90, 0)), painter, REDUCED, 0, view);
		assertEquals(0.84, painter.presentData(SpatialOverlayRenderer.PanelPaint.class).state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.84, painter.presentData(SpatialOverlayRenderer.HeaderPaint.class).state().backgroundAlpha(), 1.0e-12);
		assertEquals(0.84, painter.presentData(SpatialOverlayRenderer.InventorySelectionPaint.class).state().backgroundAlpha(), 1.0e-12,
			"a committable selected row emphasizes although Forward is unavailable");
		assertEquals(0.0, painter.presentRow("r1").state().backgroundAlpha(), 1.0e-12,
			"unselected rows keep their established unfilled paint");
		assertTrue(painter.hasRow("r1") && painter.hasRow("r2") && painter.hasRow("r3"));
		assertFalse(painter.hasRow("r0"), "the mapped strip, not the logical window, determines visible rows");
		assertFalse(painter.footer().forwardAvailable(), "explicit availability reaches the footer unchanged");

		frame(session, listSnapshot(p(90, 0)), painter, REDUCED, 1, view.withNavigation(null, true, false));
		assertEquals(0.42, painter.presentData(SpatialOverlayRenderer.InventorySelectionPaint.class).state().backgroundAlpha(), 1.0e-12,
			"a non-committable selected row uses the resting gain");
		frame(session, listSnapshot(p(90, 0)), painter, REDUCED, 2,
			view.withBackAffordance(true).withNavigation(null, true, true));
		assertEquals(0.42, painter.presentData(SpatialOverlayRenderer.InventorySelectionPaint.class).state().backgroundAlpha(), 1.0e-12,
			"Back focus suppresses the selected-row emphasis");

		frame(session, itemSnapshot(), painter, REDUCED, 3, view.withNavigation("r2", false, true));
		assertTrue(painter.hasRow("r2"));
		assertFalse(painter.hasRow("r1") || painter.hasRow("r3"), "only the entered item row may paint while its submenu is active");
		assertEquals(0.42, painter.presentData(SpatialOverlayRenderer.PanelPaint.class).state().backgroundAlpha(), 1.0e-12,
			"the list drops to the resting coverage under the item submenu");
		assertEquals(0.42, painter.presentData(SpatialOverlayRenderer.InventorySelectionPaint.class).state().backgroundAlpha(), 1.0e-12);
		assertFalse(painter.footer().forwardAvailable(), "the nonexistent Forward hint is hidden");

		var empty = new SpatialInventoryView("list", true, List.of(), -1, 0, 3, true, Status.UNAVAILABLE, 0, 0)
			.withNavigation(null, false, false);
		frame(session, listSnapshot(p(90, 0)), painter, REDUCED, 4, empty);
		assertEquals(0.84, painter.presentData(SpatialOverlayRenderer.PanelPaint.class).state().backgroundAlpha(), 1.0e-12,
			"an empty active list still emphasizes its panel");
		assertEquals(0.84, painter.presentData(SpatialOverlayRenderer.HeaderPaint.class).state().backgroundAlpha(), 1.0e-12);
		assertFalse(painter.hasRow("r2"), "the previous window leaves after the reduced-motion snap");
		assertFalse(painter.hasPresentData(SpatialOverlayRenderer.InventorySelectionPaint.class));
		assertFalse(painter.footer().forwardAvailable());
	}

	@Test
	void itemSubmenuSuppressesDetachedSiblingRowTailsAndTheReturnRestoresTheWindow() {
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		@NotNull SpatialInventoryView view = new SpatialInventoryView("list", true, rows(3), 0, 0, 5, true, Status.READY, 0, 0)
			.withSelectedRowCenterY(0.0).withNavigation(null, true, true);

		frame(session, listSnapshot(p(90, 0)), painter, NORMAL, 0, view);
		frame(session, listSnapshot(p(90, 0)), painter, NORMAL, DURATION, view);
		frame(session, itemSnapshot(), painter, NORMAL, DURATION + 10, view.withNavigation("r0", false, true));
		assertTrue(painter.hasRow("r0"));
		assertFalse(painter.hasRow("r1"), "a detached sibling row never leaks through its exit tail");
		assertFalse(painter.hasRow("r2"));

		frame(session, listSnapshot(p(90, 0)), painter, NORMAL, DURATION * 2 + 10, view);
		frame(session, listSnapshot(p(90, 0)), painter, NORMAL, DURATION * 3 + 10, view);
		assertTrue(painter.hasRow("r1") && painter.hasRow("r2"),
			"the return restores the full window through the existing transitions");
	}

	private static @NotNull SpatialInventoryView selectedView(int selected) {
		return new SpatialInventoryView("list", true, rows(3), selected, 0, 5, true, Status.READY, 0, 0)
			.withNavigation(null, true, true);
	}

	@Test
	void mappedSelectionStaysInOneFrameAndOnlyItsEmphasisFadesWhenReleaseBecomesUnavailable() {
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var radial = listSnapshot(p(90, 0));
		frame(session, radial, painter, NORMAL, 0, selectedView(0));
		frame(session, radial, painter, NORMAL, DURATION, selectedView(0));
		assertEquals(214, painter.overlays("r0").getFirst().color() >>> 24);
		assertTrue(painter.overlays("r1").isEmpty());
		assertTrue(painter.overlays("r2").isEmpty());

		long changed = DURATION + 1;
		frame(session, radial, painter, NORMAL, changed, selectedView(1));
		assertFalse(((SpatialOverlayRenderer.RowPaint) painter.presentRow("r0").state().data()).selected());
		assertTrue(painter.overlays("r0").isEmpty(), "no old highlight can follow a moving row");
		assertEquals(214, painter.overlays("r1").getFirst().color() >>> 24, "changing keys must not restart the fixed frame's fade");
		assertFalse(painter.hasStripe("r0"), "the stripe remains foreground-selection conditional");
		assertTrue(painter.hasStripe("r1"));

		@NotNull SpatialInventoryView back = selectedView(1).withBackAffordance(true).withNavigation(null, true, false);
		frame(session, radial, painter, NORMAL, changed, back);
		assertEquals(214, painter.overlays("r1").getFirst().color() >>> 24);
		frame(session, radial, painter, NORMAL, changed + DURATION / 2, back);
		assertTrue(painter.overlays("r0").isEmpty());
		assertEquals(161, painter.overlays("r1").getFirst().color() >>> 24, "midway between active .84 and resting .42");
		assertEquals(0x303030, painter.overlays("r1").getFirst().color() & 0xFFFFFF, "the RGB stays unchanged");
		assertTrue(painter.overlays("r2").isEmpty(), "zero-channel rows never gain a background");

		frame(session, radial, painter, NORMAL, changed + DURATION, back);
		assertTrue(painter.overlays("r0").isEmpty());
		assertEquals(107, painter.overlays("r1").getFirst().color() >>> 24);
		assertTrue(painter.overlays("r2").isEmpty());
	}

	@Test
	void rowOverlayDrawHonorsReducedMotionOpacityZeroAndQuantizedZero() {
		var session = new SpatialOverlayRenderer.Session();
		var painter = new Painter();
		var radial = listSnapshot(p(90, 0));
		frame(session, radial, painter, REDUCED, 0, selectedView(0));
		frame(session, radial, painter, REDUCED, 1, selectedView(1));
		assertTrue(painter.overlays("r0").isEmpty());
		assertEquals(214, painter.overlays("r1").getFirst().color() >>> 24);
		var invisible = new SpatialOverlayRenderer.Style(100, 0, 1, 1, 88, 1, true, false);
		frame(session, radial, painter, invisible, 2, selectedView(0));
		assertTrue(painter.fills.isEmpty(), "target opacity zero admits no row decoration draw");

		var unselected = new SpatialOverlayRenderer.RowPaint(rows(1).getFirst(), 200, 22, false, false);
		SpatialOverlayRenderer.paintRowFills(unselected, NORMAL, 1.0, 0.0001,
			(left, top, right, bottom, color) -> painter.fills.add(new Fill("probe", left, top, right, bottom, color)));
		assertTrue(painter.fills.isEmpty(), "a nonzero double that quantizes to zero draws no overlay");
		SpatialOverlayRenderer.paintRowFills(unselected, invisible, 1.0, 0.84,
			(left, top, right, bottom, color) -> painter.fills.add(new Fill("probe", left, top, right, bottom, color)));
		assertTrue(painter.fills.isEmpty(), "the draw seam itself also guards opacity-zero backgrounds");
	}
}
