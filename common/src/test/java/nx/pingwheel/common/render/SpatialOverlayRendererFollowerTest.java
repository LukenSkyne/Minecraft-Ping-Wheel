package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.joml.Vector4f;

import nx.pingwheel.common.client.spatial.PreciseCaptureRefresh;
import nx.pingwheel.common.client.spatial.SelectorIntent;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialMenu;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.interaction.ActiveInteraction;
import nx.pingwheel.common.interaction.CapturedRay;
import nx.pingwheel.common.interaction.InteractionToken;
import nx.pingwheel.common.interaction.cancel.WorldVector;
import nx.pingwheel.common.interaction.candidate.Candidate;
import nx.pingwheel.common.interaction.candidate.CaptureEquivalenceKey;
import nx.pingwheel.common.interaction.candidate.PreciseTargetType;
import nx.pingwheel.common.interaction.state.SelectorReleaseProposal.Admission;
import nx.pingwheel.common.math.RaycastPolicy;

import static org.junit.jupiter.api.Assertions.*;

/** Executes the HUD's production frame path over recording paint/metrics ports, not a helper clone or GPU. */
class SpatialOverlayRendererFollowerTest {
	private static final long DURATION = 160_000_000L;
	private static final StringSplitter FONT = new StringSplitter((point, style) -> 6.0f);
	private static final SpatialController.Viewport VIEW = new SpatialController.Viewport(400, 300, 0, 0);
	private static final SpatialOverlayRenderer.Style NORMAL = new SpatialOverlayRenderer.Style(100, 100, 1, 1, 88, 1, true, false);
	private static final SpatialOverlayRenderer.Style REDUCED = new SpatialOverlayRenderer.Style(100, 100, 1, 1, 88, 1, true, true);
	private static final @NotNull SpatialOverlayRenderer.Style SYSTEM = new SpatialOverlayRenderer.Style(100, 100, 1, 1, 88, 1, true, false,
		16, 50, 0.375, 0.825, false, true);
	private static final @NotNull SpatialOverlayRenderer.Style SYSTEM_REDUCED = new SpatialOverlayRenderer.Style(100, 100, 1, 1, 88, 1, true, true,
		16, 50, 0.375, 0.825, false, true);

	private record Draw(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
		SpatialOverlayRenderer.NodeLayout layout) {}
	private record Stroke(SpatialOverlayRenderer.GuideLine line, double alpha) {}
	private static final class Painter implements SpatialOverlayRenderer.FramePainter {
		final List<Draw> draws = new ArrayList<>();
		final List<Stroke> strokes = new ArrayList<>();
		Predicate<SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>> accepts = state -> true;
		public int lineHeight() { return 9; }
		public int width(FormattedText text) { return (int) Math.ceil(FONT.stringWidth(text)); }
		public StringSplitter splitter() { return FONT; }
		public boolean paint(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
			SpatialOverlayRenderer.NodeLayout layout, SpatialOverlayRenderer.Style style) {
			draws.add(new Draw(state, layout));
			return accepts.test(state);
		}
		public void connector(SpatialOverlayRenderer.GuideLine line, double alpha) { strokes.add(new Stroke(line, alpha)); }
		void clear() { draws.clear(); strokes.clear(); }
		SpatialOverlayRenderer.ChromePaint chrome() {
			return (SpatialOverlayRenderer.ChromePaint) draws.stream().filter(draw -> draw.state().data() instanceof SpatialOverlayRenderer.ChromePaint)
				.findFirst().orElseThrow().state().data();
		}
		Draw follower() {
			return draws.stream().filter(draw -> draw.state().present() && draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node
				&& node.follower() != null).findFirst().orElseThrow();
		}
		@NotNull Draw onlyTitle(@NotNull String id) {
			@NotNull @Unmodifiable List<@NotNull Draw> titles = draws.stream()
				.filter((@NotNull Draw draw) -> draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node
					&& id.equals(node.choice().id())).toList();
			assertEquals(1, titles.size(), "one painted title including any detached copies: " + id);
			return titles.getFirst();
		}
	}

	private static SpatialController.Point point(double x, double y) { return new SpatialController.Point(x, y); }
	private static SpatialController.ChoiceView choice(String id, String action, boolean branch, boolean back, boolean disabled, boolean reserved) {
		return new SpatialController.ChoiceView(id, id, action, back, disabled, reserved, branch, true, 0, 180, null);
	}
	private static SpatialController.ChoiceView leaf(String id) { return choice(id, "action:" + id, false, false, false, false); }
	private static SpatialController.MenuView menu(String id, SpatialController.Point origin, String focus, List<SpatialController.ChoiceView> choices) {
		return new SpatialController.MenuView(id, origin, point(0, 0), focus, choices);
	}
	private static SpatialController.Snapshot snapshot(SpatialController.ChoiceView choice, SpatialController.Point pointer) {
		return snapshot(List.of(menu("root", point(0, 0), choice.id(), List.of(choice))), pointer);
	}
	private static SpatialController.Snapshot snapshot(List<SpatialController.MenuView> menus, SpatialController.Point pointer) {
		var menu = menus.getLast();
		boolean strokeReached = !menu.choices().isEmpty()
			&& Math.hypot(pointer.x() - menu.origin().x(), pointer.y() - menu.origin().y()) >= 20;
		return new SpatialController.Snapshot(true, pointer, List.of(point(0, 0), pointer), menu.focusId(), menus,
			12, strokeReached);
	}
	private static void frame(SpatialOverlayRenderer.Session session, SpatialController.Snapshot radial, Painter painter,
		SpatialOverlayRenderer.Style style, long time, SpatialController.Viewport viewport) {
		painter.clear();
		session.drawFrame(radial, null, choice -> Component.literal(choice.label()), choice -> choice.id().startsWith("precise:")
			? Component.literal("\uD83D\uDE00".repeat(33)) : null, style, time, viewport, 1000, 1000, painter);
	}

	@Test void onlyEnabledActiveActionAndBranchCapabilitiesFollowWithoutWaitingForDwell() {
		var choices = List.of(leaf("leaf"), choice("property", "property:health", true, false, false, false),
			choice("pure-group", null, true, false, false, false), choice("back", "action", true, true, false, false),
			choice("disabled", "action", true, false, true, false), choice("reserved", "action", true, false, false, true),
			choice("inert", null, false, false, false, false));
		for (int index = 0; index < choices.size(); index++) {
			var session = new SpatialOverlayRenderer.Session(); var painter = new Painter();
			frame(session, snapshot(choices.get(index), point(90, -70)), painter, REDUCED, 0, VIEW);
			assertEquals(index < 3, painter.chrome().pointerHidden(), choices.get(index).id());
			assertEquals(index < 3 ? 1 : 0, painter.strokes.size());
			assertEquals(List.of(point(0, 0), point(90, -70)), painter.chrome().snapshot().trail(), "hiding never clears trail");
		}
		var controller = new SpatialController(SpatialMenu.of("real", SpatialMenu.Choice.branch("group", "group",
			SpatialMenu.of("child", SpatialMenu.Choice.leaf("child-leaf", "child", "action"))).withSector(90, 180)),
			new SpatialController.Tuning(12, 20, 1000, false, 500));
		controller.start(0); controller.movePhysical(80, 0, 1);
		assertEquals(1, controller.snapshot().menus().size(), "dwell has not entered child");
		var session = new SpatialOverlayRenderer.Session(); var painter = new Painter();
		frame(session, controller.snapshot(), painter, REDUCED, 0, VIEW);
		assertTrue(painter.chrome().pointerHidden(), "capability qualifies before dwell completion");
	}

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void onlyTheActiveMappedListReplacesTheCrosshairWithoutAPaintedFollower(@NotNull InventoryInteractionMode mode) {
		var painter = new Painter(); var session = new SpatialOverlayRenderer.Session();
		@NotNull SpatialInventoryView list = new SpatialInventoryView("list", true, List.of(new SpatialInventoryView.Row("row", "Inventory Item", 1L,
			null, SpatialInventoryView.Status.READY)), 0, 0, 3, true, SpatialInventoryView.Status.READY, 90, 0).withInteraction(mode);
		@NotNull SpatialInventoryView retained = list.withNavigation("row", false, false);
		var noFrames = new SpatialOverlayRenderer.Style(0, 0, 1, 1, 88, 1, true, true);
		var ancestors = List.of(menu("root", point(0, 0), "a", List.of(leaf("a"))),
			menu("list-menu", point(90, 0), null, List.of()));
		var listFrame = snapshot(ancestors, point(90, 40));
		session.drawFrame(listFrame, list, c -> Component.literal(c.label()), null, noFrames, 0, VIEW, 400, 300, painter);
		assertEquals(mode == InventoryInteractionMode.FULL_MAPPING, painter.chrome().pointerHidden(),
			"the active list mode determines crosshair visibility, not frame opacity");
		assertEquals(listFrame.trail(), painter.chrome().snapshot().trail(), "list presentation preserves trail data");

		var itemChoices = List.of(choice("back", null, true, true, false, false), leaf("item-option"));
		var itemBack = snapshot(List.of(ancestors.getFirst(), ancestors.getLast(),
			menu("item-menu", point(90, 0), "back", itemChoices)), point(90, -40));
		painter.clear();
		session.drawFrame(itemBack, retained, c -> Component.literal(c.label()), null, REDUCED, 1, VIEW, 400, 300, painter);
		assertFalse(painter.chrome().pointerHidden(), "the retained list panel does not hide the pointer at item-menu Back");
		assertTrue(painter.draws.stream().anyMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.RowPaint));

		var itemOption = snapshot(List.of(ancestors.getFirst(), ancestors.getLast(),
			menu("item-menu", point(90, 0), "item-option", itemChoices)), point(90, 40));
		painter.clear();
		session.drawFrame(itemOption, retained, c -> Component.literal(c.label()), null, REDUCED, 2, VIEW, 400, 300, painter);
		assertTrue(painter.chrome().pointerHidden(), "an eligible visible item follower keeps the global radial rule");
		assertEquals(1, painter.strokes.size());

		painter.clear();
		painter.accepts = state -> !(state.data() instanceof SpatialOverlayRenderer.NodePaint);
		session.drawFrame(itemOption, retained, c -> Component.literal(c.label()), null, REDUCED, 3, VIEW, 400, 300, painter);
		assertFalse(painter.chrome().pointerHidden(), "an unpainted follower cannot replace the item menu pointer");
		assertTrue(painter.strokes.isEmpty());
		painter.accepts = state -> true;
		painter.clear();
		session.drawFrame(listFrame, list, c -> Component.literal(c.label()), null, REDUCED, 4, VIEW, 400, 300, painter);
		assertEquals(mode == InventoryInteractionMode.FULL_MAPPING, painter.chrome().pointerHidden(), "Back restores the list's pointer rule");

		var parentCenter = snapshot(List.of(menu("root", point(0, 0), null, List.of(leaf("parent-option")))), point(0, 0));
		@NotNull SpatialInventoryView closedList = new SpatialInventoryView("list", false, list.rows(), 0, 0, 3, true,
			SpatialInventoryView.Status.READY, 90, 0).withInteraction(mode);
		painter.clear();
		session.drawFrame(parentCenter, closedList, c -> Component.literal(c.label()), null, REDUCED,
			5, VIEW, 400, 300, painter);
		assertFalse(painter.chrome().pointerHidden(), "leaving the list restores the parent radial deadzone rule immediately");
		assertTrue(painter.strokes.isEmpty()); assertTrue(session.paintedChoiceIds().contains("parent-option"));

		painter.clear();
		// Reduced motion removes exit states immediately; normal motion retains
		// the detached chrome whose list-specific hiding this assertion checks.
		session.drawFrame(null, closedList, c -> Component.literal(c.label()), null, NORMAL,
			6, VIEW, 400, 300, painter);
		assertFalse(painter.chrome().pointerHidden(), "an inactive exit frame does not retain list-specific hiding");
		assertTrue(painter.strokes.isEmpty()); assertTrue(session.paintedChoiceIds().isEmpty());
	}

	@Test void systemCursorHidesCrosshairAndKeepsFollowerScaleConnectorAndPaintedAcknowledgement() {
		@NotNull var controller = new SpatialController(SpatialMenu.of("root",
			SpatialMenu.Choice.leaf("a", "a", "a").withSector(90, 180),
			SpatialMenu.Choice.leaf("b", "b", "b").withSector(270, 180)),
			new SpatialController.Tuning(12, 20, 1000, false, 500, 16));
		controller.start(0);
		@NotNull var painter = new Painter();
		@NotNull var session = new SpatialOverlayRenderer.Session();
		frame(session, controller.snapshot(), painter, SYSTEM_REDUCED, 0, VIEW);
		assertTrue(painter.chrome().pointerHidden(), "system cursor mode hides the virtual pointer even at the center");
		assertTrue(painter.strokes.isEmpty());

		controller.movePhysical(40, -80, 1);
		painter.clear();
		frame(session, controller.snapshot(), painter, SYSTEM_REDUCED, 1, VIEW);
		assertTrue(painter.chrome().pointerHidden());
		@NotNull var follower = painter.follower();
		assertEquals(SpatialOverlayRenderer.NODE_FOCUSED_SCALE, follower.state().scale(), 1e-12,
			"the unfocused follower retains its focus enlargement");
		assertEquals(1, painter.strokes.size(), "the follower connector remains after paint");
		assertTrue(session.paintedChoiceIds().contains("a"));
		assertTrue(session.paintedActiveFrame());

		painter.clear();
		painter.accepts = (SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey,
			SpatialOverlayRenderer.@NotNull Paint> state) -> !(state.data() instanceof SpatialOverlayRenderer.NodePaint);
		frame(session, controller.snapshot(), painter, SYSTEM_REDUCED, 2, VIEW);
		assertTrue(painter.chrome().pointerHidden(), "pointer suppression does not depend on a painted follower");
		assertTrue(painter.strokes.isEmpty(), "an unaccepted follower emits no connector");
		assertTrue(session.paintedChoiceIds().isEmpty(), "an unaccepted follower cannot acknowledge a choice");
		assertTrue(session.paintedActiveFrame(), "other accepted active layers still complete the frame");
	}

	@Test void systemCursorHidesPointerOnActiveFreeListAndCountsListPaintWithoutTitleAcknowledgement() {
		@NotNull var list = new SpatialInventoryView("list", true, List.of(new SpatialInventoryView.Row("row", "Inventory Item", 1L,
			null, SpatialInventoryView.Status.READY)), 0, 0, 3, true, SpatialInventoryView.Status.READY, 90, 0)
			.withInteraction(InventoryInteractionMode.FREE);
		@NotNull var ancestors = List.of(menu("root", point(0, 0), null, List.of(leaf("a"))),
			menu("list-menu", point(90, 0), null, List.of()));
		@NotNull var listFrame = snapshot(ancestors, point(90, 40));

		@NotNull var virtualSession = new SpatialOverlayRenderer.Session();
		@NotNull var virtualPainter = new Painter();
		virtualSession.drawFrame(listFrame, list, (@NotNull SpatialController.ChoiceView c) -> Component.literal(c.label()), null,
			REDUCED, 0, VIEW, 400, 300, virtualPainter);
		assertFalse(virtualPainter.chrome().pointerHidden(), "default Free list still shows its virtual crosshair");
		assertTrue(virtualSession.paintedActiveFrame());
		assertTrue(virtualSession.paintedChoiceIds().isEmpty());

		@NotNull var systemSession = new SpatialOverlayRenderer.Session();
		@NotNull var systemPainter = new Painter();
		systemSession.drawFrame(listFrame, list, (@NotNull SpatialController.ChoiceView c) -> Component.literal(c.label()), null,
			SYSTEM_REDUCED, 0, VIEW, 400, 300, systemPainter);
		assertTrue(systemPainter.chrome().pointerHidden(), "system mode hides the virtual pointer on the inventory list too");
		assertTrue(systemSession.paintedActiveFrame(), "a painted list frame is active even without a title acknowledgement");
		assertTrue(systemSession.paintedChoiceIds().isEmpty());
		assertTrue(systemPainter.draws.stream().anyMatch((@NotNull Draw draw) ->
			draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint));
		assertTrue(systemPainter.draws.stream().noneMatch((@NotNull Draw draw) ->
			draw.state().data() instanceof SpatialOverlayRenderer.TrailPaint));
	}

	@Test void paintedActiveFrameRequiresAcceptedPaintOfPresentedContentNotAnExitTail() {
		@NotNull var session = new SpatialOverlayRenderer.Session();
		@NotNull var painter = new Painter();
		@NotNull var radial = snapshot(leaf("a"), point(90, -70));
		frame(session, radial, painter, SYSTEM, 0, VIEW);
		frame(session, radial, painter, SYSTEM, DURATION, VIEW);
		assertTrue(session.paintedActiveFrame());
		assertTrue(painter.chrome().pointerHidden());

		painter.accepts = (SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey,
			SpatialOverlayRenderer.@NotNull Paint> state) -> false;
		frame(session, radial, painter, SYSTEM, DURATION + 1, VIEW);
		assertFalse(session.paintedActiveFrame(), "finish without an accepted active paint is not success");
		assertTrue(session.paintedChoiceIds().isEmpty(), "rejected layers cannot acknowledge a choice");

		painter.accepts = (SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey,
			SpatialOverlayRenderer.@NotNull Paint> state) -> true;
		frame(session, radial, painter, SYSTEM, DURATION + 2, VIEW);
		assertTrue(session.paintedActiveFrame());
		assertTrue(session.paintedChoiceIds().contains("a"));

		painter.clear();
		session.drawFrame(null, null, (@NotNull SpatialController.ChoiceView c) -> Component.literal(c.label()), null, SYSTEM,
			DURATION + 3, VIEW, 400, 300, painter);
		assertFalse(painter.draws.isEmpty(), "the detached exit still paints");
		assertFalse(session.paintedActiveFrame(), "an exit frame is not an active presented frame");
		assertTrue(session.paintedChoiceIds().isEmpty());
	}

	@Test void paintedActiveFrameRequiresVisibleActiveRadialContentNotAncestorsOrHiddenChrome() {
		@NotNull var parentChoices = List.of(choice("group", null, true, false, false, false), leaf("other"));
		@NotNull var parent = new SpatialController.MenuView("parent", point(0, 0), point(0, 0), "group", parentChoices);
		@NotNull var child = new SpatialController.MenuView("child", point(90, 0), point(0, 0), "leaf",
			List.of(leaf("leaf")), "group");
		@NotNull var active = new SpatialController.Snapshot(true, point(180, 0),
			List.of(point(0, 0), point(180, 0)), "leaf", List.of(parent, child), 12, true);
		@NotNull var session = new SpatialOverlayRenderer.Session();
		@NotNull var painter = new Painter();
		frame(session, active, painter, SYSTEM, 0, VIEW);
		frame(session, active, painter, SYSTEM, DURATION, VIEW);
		assertTrue(session.paintedActiveFrame());

		painter.clear();
		painter.accepts = (SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey,
			SpatialOverlayRenderer.@NotNull Paint> state) -> !(state.present() && "child".equals(state.key().owner()));
		frame(session, active, painter, SYSTEM, DURATION + 1, VIEW);
		assertTrue(painter.draws.stream().anyMatch((@NotNull Draw draw) ->
			draw.state().present() && "parent".equals(draw.state().key().owner())), "the ancestor layer is accepted");
		assertTrue(painter.chrome().pointerHidden());
		assertFalse(session.paintedActiveFrame(), "only the ancestor and hidden chrome were accepted");

		painter.clear();
		painter.accepts = (SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey,
			SpatialOverlayRenderer.@NotNull Paint> state) -> true;
		frame(session, active, painter, SYSTEM, DURATION + 2, VIEW);
		assertTrue(painter.draws.stream().anyMatch((@NotNull Draw draw) ->
			draw.state().present() && "child".equals(draw.state().key().owner())), "the active child now paints");
		assertTrue(session.paintedActiveFrame());
	}

	@Test void paintedActiveFrameWaitsForNewFreeListWhileOnlyOldDetailsAndHiddenChromePaint() {
		@NotNull var list = new SpatialInventoryView("list", true, List.of(new SpatialInventoryView.Row("row", "Inventory Item", 1L,
			null, SpatialInventoryView.Status.READY)), 0, 0, 3, true, SpatialInventoryView.Status.READY, 90, 0)
			.withInteraction(InventoryInteractionMode.FREE);
		@NotNull var details = snapshot(List.of(
			menu("root", point(0, 0), null, List.of(leaf("root-item"))),
			menu("details", point(90, 0), "property", List.of(leaf("property"), leaf("second")))), point(180, 0));
		@NotNull var listAncestors = List.of(
			menu("root", point(0, 0), null, List.of(leaf("root-item"))),
			menu("list-menu", point(90, 0), null, List.of()));
		@NotNull var listFrame = snapshot(listAncestors, point(90, 40));
		@NotNull var session = new SpatialOverlayRenderer.Session();
		@NotNull var painter = new Painter();
		frame(session, details, painter, SYSTEM, 0, VIEW);
		frame(session, details, painter, SYSTEM, DURATION, VIEW);
		assertTrue(session.paintedActiveFrame());

		painter.clear();
		session.drawFrame(listFrame, list, (@NotNull SpatialController.ChoiceView c) -> Component.literal(c.label()), null,
			SYSTEM, DURATION + 1, VIEW, 400, 300, painter);
		assertFalse(painter.draws.isEmpty(), "old Details layers and hidden chrome are still accepted");
		assertTrue(painter.draws.stream().noneMatch((@NotNull Draw draw) ->
			draw.state().present() && "list".equals(draw.state().key().owner())), "the new list is still transparent");
		assertFalse(session.paintedActiveFrame(), "old Details layers cannot certify a transparent new list");

		painter.clear();
		session.drawFrame(listFrame, list, (@NotNull SpatialController.ChoiceView c) -> Component.literal(c.label()), null,
			SYSTEM, DURATION + 1 + DURATION, VIEW, 400, 300, painter);
		assertTrue(painter.draws.stream().anyMatch((@NotNull Draw draw) ->
			draw.state().present() && "list".equals(draw.state().key().owner())
				&& draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint), "the new list panel now paints");
		assertTrue(session.paintedActiveFrame());
		assertTrue(session.paintedChoiceIds().isEmpty(), "list content needs no radial title acknowledgement");

		painter.clear();
		painter.accepts = (SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey,
			SpatialOverlayRenderer.@NotNull Paint> state) -> !(state.present() && "list".equals(state.key().owner()));
		session.drawFrame(listFrame, list, (@NotNull SpatialController.ChoiceView c) -> Component.literal(c.label()), null,
			SYSTEM, DURATION + 1 + DURATION + 1, VIEW, 400, 300, painter);
		assertFalse(session.paintedActiveFrame(), "only hidden chrome remains accepted when the list paints are rejected");
	}

	@Test void transparentOpeningFrameGivesTheFirstVisibleFollowerNoRestingPoseToInherit() {
		@NotNull var session = new SpatialOverlayRenderer.Session();
		@NotNull var painter = new Painter();
		@NotNull var choice = leaf("a"); // Resting bearing is due east.
		@NotNull var resting = snapshot(List.of(menu("root", point(0, 0), null, List.of(choice))), point(0, 0));
		frame(session, resting, painter, NORMAL, 0, VIEW);
		assertTrue(painter.draws.isEmpty()); assertTrue(session.paintedChoiceIds().isEmpty());

		frame(session, snapshot(choice, point(60, -120)), painter, NORMAL, 16_000_000L, VIEW);
		@NotNull Draw first = painter.onlyTitle("a");
		assertSame(first, painter.follower());
		double dx = first.state().x() - VIEW.centerX();
		assertTrue(dx > 0 && dx < 60, "the first visible title is still easing outward");
		assertEquals(-2 * dx, first.state().y() - VIEW.centerY(), 1e-9, "already on the pointer ray");
		assertTrue(painter.chrome().pointerHidden()); assertTrue(session.paintedChoiceIds().contains("a"));
	}

	@Test void firstAppearanceAndSteadyFollowingTrackCurrentRayAndConnectorEndsOnActualScaledTitle() {
		var painter = new Painter(); var session = new SpatialOverlayRenderer.Session();
		var view = new SpatialController.Viewport(401, 301, -37.25, 16.625);
		var origin = point(70.125, -30.5);
		for (int frame = 0; frame <= 160; frame++) {
			double angle = frame * 0.047;
			double radius = 100 + frame * 0.4;
			var pointer = point(origin.x() + Math.cos(angle) * radius, origin.y() + Math.sin(angle) * radius);
			var snapshot = snapshot(List.of(menu("root", point(0, 0), null, List.of(leaf("ancestor"))),
				menu("precise", origin, "precise:block", List.of(leaf("precise:block"), leaf("sibling")))), pointer);
			frame(session, snapshot, painter, NORMAL, frame * 8_000_000L, view);
			if (frame == 0) { assertTrue(session.paintedChoiceIds().isEmpty()); continue; }
			var draw = painter.follower(); var state = draw.state();
			double ox = view.centerX() + view.viewX() + origin.x();
			double oy = view.centerY() + view.viewY() + origin.y();
			double px = view.centerX() + view.viewX() + pointer.x(); double py = view.centerY() + view.viewY() + pointer.y();
			assertEquals(0, (state.x() - ox) * (py - oy) - (state.y() - oy) * (px - ox), 1e-8,
				"angle is never Cartesian-eased");
			assertTrue((state.x() - ox) * (px - ox) + (state.y() - oy) * (py - oy) > 0);
			assertTrue(painter.chrome().pointerHidden());
			if (frame >= 20) {
				assertEquals(1, state.alpha(), "moving radius/direction never restarts the appearance fade");
				assertEquals(SpatialOverlayRenderer.NODE_FOCUSED_SCALE, state.scale(), 1.0e-12);
			}
			var layout = draw.layout();
			if (painter.strokes.isEmpty()) {
				assertFalse(uncoveredConnectorSegment(draw, painter.draws, ox, oy),
					"a missing connector requires the painted frames to cover every remaining segment");
			} else {
				assertConnectorToTitle(painter, draw, ox, oy);
			}
			assertEquals(32, layout.detail().text().getString().codePointCount(0, layout.detail().text().getString().length()));
			assertTrue(layout.detail().top() > layout.bottom(), "outside preview shares node pose and scale");
			var guide = painter.draws.stream().filter(value -> value.state().key().owner().equals("precise")
				&& value.state().data() instanceof SpatialOverlayRenderer.GuidePaint).findFirst().orElseThrow().state();
			assertEquals(ox, guide.x()); assertEquals(oy, guide.y()); assertEquals(1, guide.scale());
			assertTrue(session.retainedSize() < 20, "continuous motion keeps one stable follow identity, no frame history");
		}
	}

	private static void assertConnectorToTitle(@NotNull Painter painter, @NotNull Draw draw, double ox, double oy) {
		assertEquals(1, painter.strokes.size());
		@NotNull var stroke = painter.strokes.getFirst();
		@NotNull var line = stroke.line();
		@NotNull var state = draw.state();
		@NotNull var layout = draw.layout();
		double dx = state.x() - ox, dy = state.y() - oy;
		assertEquals(12, Math.hypot(line.x1() - ox, line.y1() - oy), 1e-9);
		assertEquals(0, (line.x1() - ox) * dy - (line.y1() - oy) * dx, 1e-8);
		assertTrue((line.x1() - ox) * dx + (line.y1() - oy) * dy > 0);
		assertEquals(0, (line.x2() - line.x1()) * dy - (line.y2() - line.y1()) * dx, 1e-8);
		double scale = (float) state.scale();
		double lx = (line.x2() - state.x()) / scale, ly = (line.y2() - state.y()) / scale;
		assertTrue(lx >= layout.left() - 1e-8 && lx <= layout.right() + 1e-8);
		assertTrue(ly >= layout.top() - 1e-8 && ly <= layout.bottom() + 1e-8);
		assertTrue(Math.min(Math.min(Math.abs(lx - layout.left()), Math.abs(lx - layout.right())),
			Math.min(Math.abs(ly - layout.top()), Math.abs(ly - layout.bottom()))) < 1e-8, "actual title boundary, not target pose or preview");
		assertTrue(lx * dx + ly * dy < 0, "near not far edge");
		assertEquals(state.alpha(), stroke.alpha());
	}

	private static void assertSamePose(@NotNull Draw before, @NotNull Draw after) {
		assertEquals(before.state().x(), after.state().x(), 1e-9);
		assertEquals(before.state().y(), after.state().y(), 1e-9);
		assertEquals(before.state().scale(), after.state().scale(), 1e-12);
		assertEquals(before.state().alpha(), after.state().alpha(), 1e-12);
		assertEquals(before.state().backgroundAlpha(), after.state().backgroundAlpha(), 1e-12);
	}

	@Test void focusAndSwitchMoveOneVisibleTitlePerChoiceFromItsPaintedPose() {
		@NotNull var controller = new SpatialController(SpatialMenu.of("root",
			SpatialMenu.Choice.leaf("a", "a", "a").withSector(90, 180),
			SpatialMenu.Choice.leaf("b", "b", "b").withSector(270, 180)),
			new SpatialController.Tuning(12, 20, 1000, false, 500));
		controller.start(0);
		@NotNull var painter = new Painter();
		@NotNull var session = new SpatialOverlayRenderer.Session();
		frame(session, controller.snapshot(), painter, REDUCED, 0, VIEW);
		@NotNull Draw home = painter.onlyTitle("a");
		int retained = session.retainedSize();

		controller.movePhysical(40, -80, 1); // Off the east-facing title's resting bearing.
		frame(session, controller.snapshot(), painter, NORMAL, 1, VIEW);
		assertSame(painter.onlyTitle("a"), painter.follower());
		assertSamePose(home, painter.follower());
		assertTrue(painter.chrome().pointerHidden()); assertTrue(session.paintedChoiceIds().contains("a"));
		assertEquals(retained, session.retainedSize());
		frame(session, controller.snapshot(), painter, NORMAL, 1 + DURATION / 2, VIEW);
		@NotNull Draw half = painter.onlyTitle("a");
		assertEquals((home.state().x() + 240) / 2, half.state().x(), 1e-9);
		assertEquals((home.state().y() + 70) / 2, half.state().y(), 1e-9);
		assertConnectorToTitle(painter, half, VIEW.centerX(), VIEW.centerY());
		frame(session, controller.snapshot(), painter, NORMAL, 1 + DURATION, VIEW);
		@NotNull Draw arrived = painter.onlyTitle("a");
		assertEquals(240, arrived.state().x(), 1e-9); assertEquals(70, arrived.state().y(), 1e-9);
		assertTrue(arrived.state().scale() > home.state().scale());
		assertEquals((home.state().scale() + arrived.state().scale()) / 2, half.state().scale(), 1e-12);
		assertTrue(painter.chrome().pointerHidden()); assertTrue(session.paintedChoiceIds().contains("a"));

		@NotNull Draw sibling = painter.onlyTitle("b");
		controller.movePhysical(-130, 160, 2);
		frame(session, controller.snapshot(), painter, NORMAL, DURATION + 2, VIEW);
		assertSamePose(arrived, painter.onlyTitle("a"));
		assertSame(painter.onlyTitle("b"), painter.follower());
		assertSamePose(sibling, painter.follower());
		assertTrue(painter.chrome().pointerHidden()); assertTrue(session.paintedChoiceIds().contains("b"));
		frame(session, controller.snapshot(), painter, NORMAL, DURATION + 2 + DURATION / 2, VIEW);
		@NotNull Draw returning = painter.onlyTitle("a");
		assertTrue(returning.state().present());
		assertEquals(half.state().x(), returning.state().x(), 1e-9);
		assertEquals(half.state().y(), returning.state().y(), 1e-9);
		assertEquals((arrived.state().scale() + sibling.state().scale()) / 2, returning.state().scale(), 1e-12);
		assertSame(painter.onlyTitle("b"), painter.follower());
		frame(session, controller.snapshot(), painter, NORMAL, DURATION * 2 + 2, VIEW);
		assertTrue(painter.chrome().pointerHidden());
		assertEquals(110, painter.follower().state().x(), 1e-9); assertEquals(230, painter.follower().state().y(), 1e-9);
		controller.movePhysical(90, -80, 3);
		frame(session, controller.snapshot(), painter, NORMAL, DURATION * 2 + 3, VIEW);
		assertFalse(painter.chrome().pointerHidden()); assertTrue(painter.strokes.isEmpty());
		frame(session, controller.snapshot(), painter, NORMAL, DURATION * 3 + 3, VIEW);
		assertSamePose(home, painter.onlyTitle("a"));
		assertTrue(painter.draws.stream().allMatch((@NotNull Draw draw) -> draw.state().present()));
	}

	@Test void reducedMotionSnapsAndQuickReopenResumesOnlyTheVisibleExitUntilReset() {
		@NotNull var painter = new Painter();
		@NotNull var session = new SpatialOverlayRenderer.Session();
		@NotNull var a = snapshot(leaf("a"), point(80, -90));
		frame(session, snapshot(List.of(menu("root", point(0, 0), null, List.of(leaf("a")))), point(0, 0)), painter, REDUCED, 0, VIEW);
		frame(session, a, painter, REDUCED, 0, VIEW);
		assertEquals(280, painter.follower().state().x()); assertEquals(60, painter.follower().state().y());
		int retained = session.retainedSize();
		assertTrue(retained < 12);
		frame(session, null, painter, NORMAL, 1, VIEW);
		frame(session, null, painter, NORMAL, 1 + DURATION / 2, VIEW);
		@NotNull Draw detached = painter.onlyTitle("a");
		assertFalse(detached.state().present()); assertTrue(detached.state().alpha() > 0);
		assertFalse(painter.chrome().pointerHidden()); assertTrue(painter.strokes.isEmpty());
		assertTrue(session.paintedChoiceIds().isEmpty());
		frame(session, snapshot(leaf("a"), point(60, 70)), painter, NORMAL, 1 + DURATION / 2, VIEW);
		assertSamePose(detached, painter.follower());
		assertEquals(retained, session.retainedSize(), "quick reopen reuses bounded keys");
		session.reset(); assertEquals(0, session.retainedSize()); assertTrue(session.paintedChoiceIds().isEmpty());
		frame(session, a, painter, NORMAL, 0, VIEW); assertTrue(painter.draws.isEmpty(), "new clock and no old pose after abort");
		frame(session, null, painter, REDUCED, 1, VIEW); assertFalse(session.isAnimating());
	}

	@Test void movingRadiusMakesProgressForHundredsOfRetargetsAndSettlesExactlyInOneInterval() {
		var session = new SpatialOverlayRenderer.Session(); var painter = new Painter();
		frame(session, snapshot(leaf("a"), point(90, 0)), painter, REDUCED, 0, VIEW);
		for (int frame = 1; frame <= 400; frame++) {
			frame(session, snapshot(leaf("a"), point(100 + frame * 0.25, 0)), painter, NORMAL, frame * 1_000_000L, VIEW);
			assertTrue(session.retainedSize() <= 4);
		}
		double radius = painter.follower().state().x() - VIEW.centerX();
		assertTrue(radius > 170 && radius < 200, "finite transitions retargeting each millisecond cannot freeze near initial radius");
		frame(session, snapshot(leaf("a"), point(200, 0)), painter, NORMAL, 400_000_000L + DURATION, VIEW);
		assertEquals(400, painter.follower().state().x());
		frame(session, null, painter, NORMAL, 600_000_000L, VIEW);
		frame(session, null, painter, NORMAL, 600_000_000L + DURATION, VIEW);
		assertEquals(0, session.retainedSize());
	}

	@Test void failedQuantizedOrTransparentCurrentPaintKeepsPointerAndCannotAcknowledge() {
		var session = new SpatialOverlayRenderer.Session(); var painter = new Painter(); var radial = snapshot(leaf("a"), point(90, -70));
		frame(session, radial, painter, NORMAL, 0, VIEW);
		frame(session, radial, painter, NORMAL, 1, VIEW);
		assertFalse(painter.chrome().pointerHidden()); assertTrue(session.paintedChoiceIds().isEmpty()); assertTrue(painter.strokes.isEmpty());
		painter.accepts = state -> !(state.data() instanceof SpatialOverlayRenderer.NodePaint);
		frame(session, radial, painter, REDUCED, DURATION, VIEW);
		assertFalse(painter.chrome().pointerHidden()); assertTrue(session.paintedChoiceIds().isEmpty());
		painter.accepts = state -> true;
		frame(session, radial, painter, new SpatialOverlayRenderer.Style(0, 0, 1, 1, 88, 1, true, true), DURATION + 1, VIEW);
		assertFalse(painter.chrome().pointerHidden()); assertTrue(session.paintedChoiceIds().isEmpty());
		assertTrue(painter.chrome().snapshot().trail().size() > 1);
		frame(session, radial, painter, new SpatialOverlayRenderer.Style(0, 20, 1, 1, 88, 1, false, true), DURATION + 2, VIEW);
		assertTrue(painter.chrome().pointerHidden()); assertEquals(1, painter.strokes.getFirst().alpha(), "connector ignores both opacity preferences");
	}

	@Test void capacityOmittedFollowerAndRejectedReturningTitleCannotHideOrAcknowledge() {
		@NotNull var session = new SpatialOverlayRenderer.Session();
		@NotNull var painter = new Painter();
		@NotNull @Unmodifiable List<SpatialController.@NotNull ChoiceView> choices = java.util.stream.IntStream.range(0, 270)
			.mapToObj(index -> leaf("choice" + index)).toList();
		frame(session, snapshot(List.of(menu("root", point(0, 0), "choice0", choices)), point(90, 0)), painter, REDUCED, 0, VIEW);
		assertTrue(painter.chrome().pointerHidden());
		@NotNull var omitted = snapshot(List.of(menu("root", point(0, 0), "choice269", choices)), point(90, 0));
		frame(session, omitted, painter, NORMAL, 1, VIEW);
		assertTrue(painter.onlyTitle("choice0").state().present());
		assertTrue(session.paintedChoiceIds().contains("choice0"), "the returning title is still painted but no longer follows");
		assertFalse(painter.chrome().pointerHidden()); assertTrue(painter.strokes.isEmpty());
		assertFalse(session.paintedChoiceIds().contains("choice269"));
		painter.accepts = (@NotNull var state) -> !(state.data() instanceof SpatialOverlayRenderer.NodePaint node
			&& node.choice().id().equals("choice0"));
		frame(session, omitted, painter, NORMAL, 1 + DURATION / 2, VIEW);
		assertFalse(painter.chrome().pointerHidden()); assertFalse(session.paintedChoiceIds().contains("choice269"));
		assertFalse(session.paintedChoiceIds().contains("choice0"), "a failed return paint cannot reuse the prior follower's acknowledgement");
		assertTrue(session.paintedChoiceIds().contains("choice1"), "other admitted titles still paint");
		assertTrue(painter.strokes.isEmpty()); assertEquals(512, session.retainedSize());
	}

	@Test void overlapOmitsCoveredConnectorAndFractionalViewportConfinementReachesEveryEdge() {
		var session = new SpatialOverlayRenderer.Session(); var painter = new Painter();
		var close = new SpatialController(SpatialMenu.of("root",
			SpatialMenu.Choice.leaf("wide-title", "wide-title", "send").withSector(90, 360)),
			new SpatialController.Tuning(12, 13, 1000, false, 500));
		close.start(0);
		close.movePhysical(13, 0, 1);
		frame(session, close.snapshot(), painter, REDUCED, 0, VIEW);
		assertTrue(painter.chrome().pointerHidden()); assertTrue(painter.strokes.isEmpty(), "title overlaps circle, no reversed or covered stroke");
		var view = new SpatialController.Viewport(401, 301, -13.375, 27.625);
		for (var raw : List.of(point(-10000, 0), point(10000, 0), point(0, -10000), point(0, 10000))) {
			var pointer = view.confine(raw);
			frame(session, snapshot(leaf("a"), pointer), painter, REDUCED, 1, view);
			var state = painter.follower().state();
			assertEquals(view.centerX() + view.viewX() + pointer.x(), state.x(), 1e-9);
			assertEquals(view.centerY() + view.viewY() + pointer.y(), state.y(), 1e-9);
			assertTrue(state.x() >= 0 && state.x() <= 400 && state.y() >= 0 && state.y() <= 300);
			assertTrue(state.x() == 0 || state.x() == 400 || state.y() == 0 || state.y() == 300);
			var chromeState = painter.draws.stream().filter(draw -> draw.state().data() instanceof SpatialOverlayRenderer.ChromePaint).findFirst().orElseThrow().state();
			assertEquals(Math.round(state.x()), Math.round(chromeState.x() + pointer.x()));
			assertEquals(Math.round(state.y()), Math.round(chromeState.y() + pointer.y()));
		}
	}

	@ParameterizedTest
	@CsvSource({"true, false", "false, true", "false, false"})
	void preciseReleaseRequiresSuccessfulCurrentPaintNotADetachedTitleWithTheSameId(boolean retained, boolean reduced) {
		@NotNull var token = new ActiveInteraction().begin();
		@NotNull var level = new Object();
		@NotNull var settings = new SpatialSelectorSettings.Snapshot(12, 20, 120, 88, false, 250, true, false);
		@NotNull var selector = new SpatialSelectorSession<@NotNull String>(captured("ordinary", 1), Map.of(), settings,
			new SpatialSelectorSession.ContentFence(token.sequence(), 42, 53, "ordinary"), (@NotNull var target, @NotNull var fence) -> null,
			new SpatialSelectorSession.ListGeometry(3, 180, 17, 23, 19, 85));
		selector.beginLivePrecise(token, level); selector.open(0);
		focus(selector, "precise", 1); selector.tick(121);
		assertTrue(selector.isPreciseBranchActive());
		assertTrue(selector.updatePrecise(publication(token, level, 1, 10), 122));
		@NotNull var renderer = new SpatialOverlayRenderer.Session();
		@NotNull var painter = new Painter();
		if (!reduced) {
			// Do not mark this frame presented. Only the same menu can retain its visible title.
			frame(renderer, retained ? selector.snapshot().radial() : snapshot(leaf("precise:block"), point(90, 0)),
				painter, REDUCED, 0, VIEW);
			assertTrue(renderer.paintedChoiceIds().contains("precise:block"));
		}
		focus(selector, "precise:block", 123);
		@NotNull var initial = selector.snapshot();
		frame(renderer, initial.radial(), painter, reduced ? REDUCED : NORMAL, 1, VIEW);
		@NotNull var painted = selector.markPresented(initial, renderer.paintedChoiceIds());
		if (retained || reduced) {
			assertSame(painter.onlyTitle("precise:block"), painter.follower());
			assertTrue(painter.chrome().pointerHidden());
			assertSame(initial.preciseFrame().choices().get("precise:block"), painted.orElseThrow().choices().get("precise:block"));
		} else {
			@NotNull Draw detached = painter.onlyTitle("precise:block");
			assertFalse(detached.state().present()); assertTrue(detached.state().alpha() > 0);
			assertFalse(painter.chrome().pointerHidden()); assertTrue(painter.strokes.isEmpty());
			assertFalse(renderer.paintedChoiceIds().contains("precise:block")); assertTrue(painted.isEmpty());
		}
		assertTrue(selector.updatePrecise(publication(token, level, 2, 20), 124));
		@NotNull var newer = selector.snapshot();
		painter.accepts = (@NotNull var state) -> !(state.data() instanceof SpatialOverlayRenderer.NodePaint);
		frame(renderer, newer.radial(), painter, REDUCED, 1, VIEW);
		assertFalse(painter.chrome().pointerHidden()); assertTrue(renderer.paintedChoiceIds().isEmpty());
		assertTrue(selector.markPresented(newer, renderer.paintedChoiceIds()).isEmpty());
		@NotNull var intent = selector.releaseIntent(125);
		if (retained || reduced) {
			@NotNull var create = assertInstanceOf(SelectorIntent.CreateTarget.class, intent);
			assertSame(painted.orElseThrow().choices().get("precise:block"), create.candidate());
			assertEquals(Admission.PRECISE_PRESENTED, create.admission());
			assertEquals(1, create.presentationRevision());
			assertEquals(10, ((Target.BlockTarget) create.candidate().resolvedTarget().target()).x());
		} else assertInstanceOf(SelectorIntent.None.class, intent);
	}

	@Test void inwardTurnWithinIntentLeafCannotHidePointerWhileIntermediateTitleIsOffscreen() {
		var child = SpatialMenu.of("intent", SpatialMenu.Choice.leaf("a", "a", "a"),
			SpatialMenu.Choice.leaf("b", "b", "b"), SpatialMenu.Choice.leaf("c", "c", "c"));
		var controller = new SpatialController(SpatialMenu.of("root", SpatialMenu.Choice.branch("intent", "intent", child).withSector(90, 35)),
			new SpatialController.Tuning(12, 20, 1000, false, 500));
		controller.start(0);
		controller.enterExternal(child, 80, 0, 1); // Back faces the parent at 270 degrees; c covers [135,225).
		var view = new SpatialController.Viewport(320, 240, -80, 0);
		controller.constrainPointer(view, 1);
		controller.movePhysical(115, 119, 2); // displayed P=(275,239), inside c's [135,225) sector.
		var initial = controller.snapshot();
		assertEquals("c", initial.focusId());
		var selected = initial.menus().getLast().choices().stream().filter(c -> c.id().equals("c")).findFirst().orElseThrow();
		assertEquals(135, selected.startDegrees()); assertEquals(90, selected.spanDegrees());
		var renderer = new SpatialOverlayRenderer.Session(); var painter = new Painter();
		frame(renderer, initial, painter, NORMAL, 0, view);
		frame(renderer, initial, painter, NORMAL, DURATION, view);
		assertEquals(275, painter.follower().state().x()); assertEquals(239, painter.follower().state().y());
		assertTrue(painter.chrome().pointerHidden()); assertTrue(renderer.paintedChoiceIds().contains("c"));

		double dx = Math.sin(Math.toRadians(175)) * 80, dy = -Math.cos(Math.toRadians(175)) * 80;
		controller.movePhysical(dx - 115, dy - 119, 3);
		var inward = controller.snapshot();
		assertEquals("c", inward.focusId()); assertEquals(inward.pointer(), view.confine(inward.pointer()));
		frame(renderer, inward, painter, NORMAL, DURATION + 16_000_000L, view);
		var draw = painter.follower();
		assertEquals(172.49, draw.state().x(), 0.01); assertEquals(262.79, draw.state().y(), 0.01);
		assertEquals(draw.state().y() + draw.layout().top() * (float) draw.state().scale(),
			nativeTitleBounds(draw)[1], 0.01, "the painted title uses the focused scale");
		assertTrue(nativeTitleBounds(draw)[1] > view.height(), "actual intermediate title is wholly offscreen, not just its target");
		assertFalse(painter.chrome().pointerHidden(), "successful draw submission alone is not visible pointer feedback");
		assertFalse(renderer.paintedChoiceIds().contains("c")); assertTrue(painter.strokes.isEmpty());
		assertEquals(inward.trail(), painter.chrome().snapshot().trail());
		frame(renderer, inward, painter, NORMAL, DURATION + 80_000_000L, view);
		draw = painter.follower();
		assertTrue(draw.state().y() > view.height() && nativeTitleBounds(draw)[1] < view.height(),
			"an offscreen center is still eligible when its actual title partially intersects");
		assertTrue(painter.chrome().pointerHidden()); assertTrue(renderer.paintedChoiceIds().contains("c"));
		frame(renderer, inward, painter, NORMAL, DURATION * 2 + 16_000_000L, view);
		assertTrue(painter.chrome().pointerHidden()); assertTrue(renderer.paintedChoiceIds().contains("c"));
	}

	@Test void offscreenPreciseIntermediateFrameCannotReplacePreviouslyPaintedEntityOnRelease() {
		for (boolean firstPaint : List.of(false, true)) {
			var token = new ActiveInteraction().begin(); var level = new Object();
			var settings = new SpatialSelectorSettings.Snapshot(12, 20, 120, 88, false, 250, true, false);
			var selector = new SpatialSelectorSession<String>(captured("ordinary", 1), Map.of(), settings,
				new SpatialSelectorSession.ContentFence(token.sequence(), 42, 53, "ordinary"), (target, fence) -> null,
				new SpatialSelectorSession.ListGeometry(3, 180, 17, 23, 19, 85));
			selector.beginLivePrecise(token, level); selector.open(0);
			focus(selector, "precise", 1); selector.tick(121);
			assertTrue(selector.updatePrecise(publication(token, level, 1, entity(10), PreciseTargetType.ENTITY), 122));
			var origin = selector.snapshot().radial().menus().getLast().origin();
			var view = new SpatialController.Viewport(320, 240, -origin.x(), -origin.y());
			selector.constrainPointer(view, 122);
			double dx = 119 * Math.tan(Math.toRadians(27)); // bearing 153 degrees, displayed P=(220.63,239).
			selector.moveGui(dx, 119, 123);
			var initial = selector.snapshot();
			assertEquals("precise:entity", initial.radial().focusId());
			var choice = initial.radial().menus().getLast().choices().stream().filter(c -> c.id().equals("precise:entity")).findFirst().orElseThrow();
			assertEquals(135, choice.startDegrees(), 1e-9); assertEquals(60, choice.spanDegrees());
			var renderer = new SpatialOverlayRenderer.Session(); var painter = new Painter();
			frame(renderer, initial.radial(), painter, NORMAL, 0, view);
			frame(renderer, initial.radial(), painter, NORMAL, DURATION, view);
			assertTrue(painter.chrome().pointerHidden());
			var previous = initial.preciseFrame().choices().get("precise:entity");
			if (firstPaint) assertSame(previous, selector.markPresented(initial, renderer.paintedChoiceIds()).orElseThrow().choices().get("precise:entity"));
			assertTrue(selector.updatePrecise(publication(token, level, 2, entity(20), PreciseTargetType.ENTITY), 124));
			selector.moveGui(Math.sin(Math.toRadians(175)) * 80 - dx, -Math.cos(Math.toRadians(175)) * 80 - 119, 125);
			var newer = selector.snapshot();
			assertEquals("precise:entity", newer.radial().focusId());
			assertEquals(newer.radial().pointer(), view.confine(newer.radial().pointer()));
			frame(renderer, newer.radial(), painter, NORMAL, DURATION + 4_000_000L, view);
			var draw = painter.follower();
			assertEquals(draw.state().y() + draw.layout().top() * (float) draw.state().scale(),
				nativeTitleBounds(draw)[1], 0.01, "the painted title uses the focused scale");
			assertTrue(nativeTitleBounds(draw)[1] > view.height());
			assertTrue(draw.layout().detail().top() > draw.layout().bottom(), "the preview is below the already invisible title");
			assertFalse(painter.chrome().pointerHidden()); assertTrue(painter.strokes.isEmpty());
			assertFalse(renderer.paintedChoiceIds().contains("precise:entity"), "an accepting painter cannot admit invisible candidate data");
			selector.markPresented(newer, renderer.paintedChoiceIds());
			var admitted = selector.presentedPrecise().orElseThrow(); // visible disabled siblings may advance the frame revision.
			if (firstPaint) {
				assertSame(previous, admitted.choices().get("precise:entity"));
				assertSame(initial.preciseFrame().contexts().get(previous.candidateId()), admitted.contexts().get(previous.candidateId()));
				assertFalse(admitted.contexts().containsKey(newer.preciseFrame().choices().get("precise:entity").candidateId()));
				var create = assertInstanceOf(SelectorIntent.CreateTarget.class, selector.releaseIntent(126));
				assertSame(previous, create.candidate()); assertEquals(Admission.PRECISE_PRESENTED, create.admission());
				assertEquals(admitted.revision(), create.presentationRevision());
			} else {
				assertFalse(admitted.choices().containsKey("precise:entity"));
				assertInstanceOf(SelectorIntent.None.class, selector.releaseIntent(126), "an unseen candidate never gains release authority");
			}
		}
	}

	@Test void actualRoundedFloatTitleIntersectionHandlesEveryGuiEdgeAndFractionalPanForNonFollowers() {
		// With this font, a one-character unselected title fills local [-7,7) x [-7,8), at float scale 0.95.
		// Native PoseStack transforms independently establish the boundaries; no visibility helper supplies the oracle.
		double scale = (float) SpatialOverlayRenderer.NODE_SCALE;
		double[][] centers = {{-7 * scale, 120}, {-7 * scale + 0.75, 120}, {320 + 7 * scale, 120}, {320 + 7 * scale - 0.75, 120},
			{160, -8 * scale}, {160, -8 * scale + 0.75}, {160, 240 + 7 * scale}, {160, 240 + 7 * scale - 0.75}};
		for (int index = 0; index < centers.length; index++) {
			var view = new SpatialController.Viewport(320, 240, centers[index][0] - 248, centers[index][1] - 120);
			var renderer = new SpatialOverlayRenderer.Session(); var painter = new Painter();
			var radial = snapshot(List.of(menu("root", point(0, 0), null, List.of(leaf("a")))), point(0, 0));
			frame(renderer, radial, painter, NORMAL, 0, view);
			frame(renderer, radial, painter, NORMAL, DURATION, view);
			var draw = painter.draws.stream().filter(value -> value.layout() != null && value.state().present()).findFirst().orElseThrow();
			var bounds = nativeTitleBounds(draw);
			boolean partial = index % 2 == 1;
			assertEquals(partial, bounds[0] < 320 && bounds[2] > 0 && bounds[1] < 240 && bounds[3] > 0, "native bounds for edge " + index);
			assertEquals(partial, renderer.paintedChoiceIds().contains("a"), "positive intersection, not center containment or rounded screen bounds, edge " + index);
			assertFalse(painter.chrome().pointerHidden(), "resting nodes never hide the pointer");
		}
	}

	private static double[] nativeTitleBounds(Draw draw) {
		var pose = new PoseStack();
		pose.translate(draw.state().x(), draw.state().y(), 0);
		pose.scale((float) draw.state().scale(), (float) draw.state().scale(), 1);
		var first = pose.last().pose().transform(new Vector4f(draw.layout().left(), draw.layout().top(), 0, 1));
		var last = pose.last().pose().transform(new Vector4f(draw.layout().right(), draw.layout().bottom(), 0, 1));
		return new double[] {first.x(), first.y(), last.x(), last.y()};
	}

	/**
	 * Independent geometry check for a missing connector: the remaining circle-to-title
	 * segment must be fully covered by the painted frames and previews. Uses the recorded
	 * poses and layouts, not the renderer's own connector helper.
	 */
	private static boolean uncoveredConnectorSegment(Draw draw, List<Draw> draws, double originX, double originY) {
		var state = draw.state();
		var layout = draw.layout();
		double dx = state.x() - originX, dy = state.y() - originY;
		double radius = Math.hypot(dx, dy);
		if (!(radius > 0.0)) return false;
		double ux = dx / radius, uy = dy / radius;
		double scale = (float) state.scale();
		double horizontal = ux == 0.0 ? Double.POSITIVE_INFINITY
			: (ux > 0.0 ? -layout.left() : layout.right()) * scale / Math.abs(ux);
		double vertical = uy == 0.0 ? Double.POSITIVE_INFINITY
			: (uy > 0.0 ? -layout.top() : layout.bottom()) * scale / Math.abs(uy);
		double near = radius - Math.min(horizontal, vertical);
		double deadzone = 12.0;
		if (near <= deadzone) return false;
		double x1 = originX + ux * deadzone, y1 = originY + uy * deadzone;
		double x2 = originX + ux * near, y2 = originY + uy * near;
		List<double[]> intervals = new ArrayList<>();
		intervals.add(new double[] {0.0, 1.0});
		for (Draw other : draws) {
			if (!other.state().present() || !(other.state().data() instanceof SpatialOverlayRenderer.NodePaint node)
				|| other.layout() == null) continue;
			double otherScale = (float) other.state().scale();
			int edge = node.choice().disabled() || node.choice().reserved() ? 1 : 0;
			subtractSegmentInterval(intervals, x1, y1, x2, y2,
				other.state().x() + other.layout().left() * otherScale - 1,
				other.state().y() + other.layout().top() * otherScale - 1,
				other.state().x() + (other.layout().right() + edge) * otherScale + 1,
				other.state().y() + (other.layout().bottom() + edge) * otherScale + 1);
			var detail = other.layout().detail();
			if (detail != null) {
				subtractSegmentInterval(intervals, x1, y1, x2, y2,
					other.state().x() + detail.left() * otherScale - 1,
					other.state().y() + detail.top() * otherScale - 1,
					other.state().x() + detail.right() * otherScale + 1,
					other.state().y() + detail.bottom() * otherScale + 1);
			}
		}
		return intervals.stream().anyMatch(interval -> interval[1] - interval[0] > 1.0e-9);
	}

	private static void subtractSegmentInterval(List<double[]> intervals,
		double ax, double ay, double bx, double by,
		double left, double top, double right, double bottom) {
		double dx = bx - ax, dy = by - ay;
		double t0 = 0.0, t1 = 1.0;
		double[] p = {-dx, dx, -dy, dy};
		double[] q = {ax - left, right - ax, ay - top, bottom - ay};
		for (int i = 0; i < p.length; i++) {
			if (p[i] == 0.0) {
				if (q[i] < 0.0) return;
			} else {
				double t = q[i] / p[i];
				if (p[i] < 0.0) t0 = Math.max(t0, t);
				else t1 = Math.min(t1, t);
				if (t0 > t1) return;
			}
		}
		if (t1 - t0 <= 1.0e-9) return;
		List<double[]> next = new ArrayList<>(intervals.size() + 1);
		for (double[] interval : intervals) {
			double start = interval[0], end = interval[1];
			if (t1 <= start + 1.0e-12 || t0 >= end - 1.0e-12) {
				next.add(interval);
				continue;
			}
			if (t0 > start + 1.0e-12) next.add(new double[] {start, Math.min(t0, end)});
			if (t1 < end - 1.0e-12) next.add(new double[] {Math.max(t1, start), end});
		}
		intervals.clear();
		intervals.addAll(next);
	}

	private static SpatialSelectorSession.CapturedTarget entity(int id) {
		return new SpatialSelectorSession.CapturedTarget("entity" + id,
			new ResolvedTarget(new Target.EntityTarget("minecraft:overworld", new UUID(0, id)), TargetTypeCatalog.builtIn().findById("entity").orElseThrow()),
			Optional.empty(), Optional.of(new WorldVector(id, 2, 3)));
	}

	private static SpatialSelectorSession.CapturedTarget captured(String id, int x) {
		var target = new Target.BlockTarget("minecraft:overworld", x, 2, 3, "minecraft:stone");
		return new SpatialSelectorSession.CapturedTarget(id, new ResolvedTarget(target, TargetTypeCatalog.builtIn().findById("block").orElseThrow()),
			Optional.empty(), Optional.of(new WorldVector(x, 2, 3)));
	}
	private static PreciseCaptureRefresh.Published publication(InteractionToken token, Object level, long revision, int x) {
		return publication(token, level, revision, captured("capture", x), PreciseTargetType.BLOCK);
	}
	private static PreciseCaptureRefresh.Published publication(InteractionToken token, Object level, long revision,
		SpatialSelectorSession.CapturedTarget target, PreciseTargetType available) {
		var inputs = new PreciseCaptureRefresh.Inputs(token, level, CapturedRay.defaultRay(), RaycastPolicy.from(false, false, false), 10, 100);
		var value = target.resolvedTarget();
		var candidate = new Candidate(0, value, target.hit().orElseThrow(), 1, Optional.empty(), Optional.empty(), CaptureEquivalenceKey.nativeTarget(value.target()));
		var slots = new EnumMap<PreciseTargetType, PreciseCaptureRefresh.Slot>(PreciseTargetType.class);
		for (var type : PreciseTargetType.values()) slots.put(type, new PreciseCaptureRefresh.Slot(revision, inputs,
			type == available ? PreciseCaptureRefresh.Outcome.available(candidate) : PreciseCaptureRefresh.Outcome.missing()));
		return new PreciseCaptureRefresh.Published(revision, revision, inputs, slots);
	}
	private static void focus(SpatialSelectorSession<?> selector, String id, long now) {
		var frame = selector.snapshot().radial(); var menu = frame.menus().getLast();
		var choice = menu.choices().stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
		double angle = Math.toRadians(choice.startDegrees() + choice.spanDegrees() / 2);
		selector.moveGui(menu.origin().x() + Math.sin(angle) * 80 - frame.pointer().x(),
			menu.origin().y() - Math.cos(angle) * 80 - frame.pointer().y(), now);
	}
}
