package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import net.minecraft.client.StringSplitter;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialController.BackFreeze;
import nx.pingwheel.common.client.spatial.SpatialController.BackThaw;
import nx.pingwheel.common.client.spatial.SpatialController.ChoiceView;
import nx.pingwheel.common.client.spatial.SpatialController.DwellWindow;
import nx.pingwheel.common.client.spatial.SpatialController.MenuView;
import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.client.spatial.SpatialController.Snapshot;
import nx.pingwheel.common.client.spatial.SpatialController.Viewport;
import nx.pingwheel.common.client.spatial.SpatialMenu;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.render.RecordingWheelGraphics.Batch;
import nx.pingwheel.common.render.RecordingWheelGraphics.MarkerFont;
import nx.pingwheel.common.render.RecordingWheelGraphics.Vertex;
import nx.pingwheel.common.render.SpatialOverlayRenderer.Session;
import nx.pingwheel.common.render.SpatialOverlayRenderer.Style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Production frame and native painter; terminal solid-quad evidence, not GPU readback. */
@NotNullByDefault
class SpatialOverlayRendererBranchCueTest {

	private static final Viewport VIEW = new Viewport(960, 700, 17, -14);
	private static final Point MENU = new Point(90, -67);
	private static final Point ORIGIN = new Point(0, 0);
	private static final String WIDE = "Long title ".repeat(5).stripTrailing();
	private static final int OUTLINE = 0x448873;
	private static final int BACKDROP = 0xBCD5EF;
	private static final double EPS = 1.0e-4;

	@BeforeAll
	static void bootstrap() { RecordingWheelGraphics.bootstrap(); }

	@ParameterizedTest
	@CsvSource({"70,70,1,1", "-70,70,-1,1", "-70,-70,-1,-1", "70,-70,1,-1",
		"70,0,1,-1", "-70,0,-1,-1", "0,-70,1,-1", "0,70,1,1"})
	void rearFrameUsesThePaintedPositionAndOnlyExposesItsUncoveredEdges(int x, int y, int sx, int sy)
		throws ReflectiveOperationException {
		// The single 360-degree slot has a nominal east bearing in every case.
		// The follower's actual position, not that bearing or the GUI centre,
		// carries the rear frame outward from its own menu centre; a zero
		// horizontal component resolves right and a zero vertical component
		// resolves up, including each of the four exact-axis ties.
		var pointer = new Point(MENU.x() + x, MENU.y() + y);
		ChoiceView branch = choice("entry", "Branch", true);
		assertTrue(branch.canEnter(), "enabled branch with a default action is an enterable fixture");
		Scene plain = single(new Session(), choice("entry", "Branch", false), pointer, null, 0, true);
		Scene decorated = single(new Session(), branch, pointer, null, 0, true);
		Rect front = title(plain, pointer);
		double unit = frontPixel(plain, front);
		assertTrue((front.argb() >>> 24) < 255, "the control front must be translucent to detect bleed-through");
		assertRear(decorated, plain, front, unit, sx, sy);
		assertCoverage(marks(decorated, plain, front), front, unit, .40);
	}

	@Test
	void leavesAndUnavailableRadialTitlesHaveNoDwellCue() throws ReflectiveOperationException {
		// A disabled choice can still have children. Checking only the raw branch bit is not sufficient.
		@Unmodifiable List<ChoiceView> choices = List.of(choice("leaf", "Leaf", false),
			new ChoiceView("disabled", "Disabled", "send", false, true, false, true, false, 270, 360, OUTLINE),
			new ChoiceView("reserved", "Reserved", null, false, false, true, false, false, 270, 360, null));
		for (ChoiceView choice : choices) {
			Scene frame = capture(new Session(), snapshot(List.of(menu(MENU, null, List.of(choice))), MENU, false, null),
				0, true, false);
			Rect front = title(frame, new Point(MENU.x() + 150, MENU.y()));
			var surround = front.expand(5);
			// The fixture leaves guide and pointer ink well away from this neighbourhood.
			// All non-body ink belongs to the original (possibly dashed) outline.
			@Unmodifiable List<Rect> ink = frame.quads().stream().filter(r -> !r.equals(front) && r.overlaps(surround)).toList();
			int border = ink.stream().filter(r -> r.top() <= front.top() + EPS).findFirst().orElseThrow().argb();
			for (Rect rect : ink) {
				assertEquals(border, rect.argb(), choice.id() + " has only ordinary border ink");
				assertTrue(rect.within(front.expand(1.1)), choice.id() + " has no offset rear frame or shadow");
				assertFalse(rect.overlaps(front.expand(-1.1)), choice.id() + " has no marks in the title interior");
			}
		}
		var group = new ChoiceView("group", "Navigate", null, false, false, false, true, false, 270, 360, OUTLINE);
		var noChildren = new ChoiceView("group", "Navigate", null, false, false, false, false, false, 270, 360, OUTLINE);
		Scene decorated = capture(new Session(), snapshot(List.of(menu(MENU, null, List.of(group))), MENU, false, null), 0, true, false);
		Scene plain = capture(new Session(), snapshot(List.of(menu(MENU, null, List.of(noChildren))), MENU, false, null), 0, true, false);
		Rect front = title(plain, new Point(MENU.x() + 150, MENU.y()));
		assertCoverage(marks(decorated, plain, front), front, frontPixel(plain, front), .40);
	}

	@Test
	void freeInventoryForwardFooterAddsOnlyTextNotATitleCue() throws ReflectiveOperationException {
		var radial = snapshot(List.of(menu(ORIGIN, null, List.of())), ORIGIN, false, null);
		@NotNull Scene hidden = capture(new Session(), radial, inventory(false).withInteraction(InventoryInteractionMode.FREE), 0, true, false);
		@NotNull Scene visible = capture(new Session(), radial, inventory(true).withInteraction(InventoryInteractionMode.FREE), 0, true, false);
		assertTrue(visible.textMarkers().size() > hidden.textMarkers().size(), "the footer's Forward hint actually painted");
		assertEquals(hidden.quads(), visible.quads(), "enabling the footer hint does not add frame or cue ink");
	}

	@ParameterizedTest @ValueSource(booleans = {true, false})
	void mappedIntentMirrorsItsOwnRearAndProgressWhileBackStaysAtRest(boolean backLeft) throws ReflectiveOperationException {
		@NotNull Snapshot radial = snapshot(List.of(new MenuView("surface", ORIGIN, ORIGIN, null, List.of())), ORIGIN, false, null);
		@NotNull SpatialInventoryView list = inventory(true, backLeft);
		int sign = backLeft ? 1 : -1;
		@NotNull Scene disabled = capture(new Session(), radial, list.withNavigation(null, false, true), 0, true, false);
		@NotNull Rect back = backFace(disabled);
		double centerX = VIEW.centerX() + VIEW.viewX(), centerY = VIEW.centerY() + VIEW.viewY();
		assertTrue(sign * ((back.left() + back.right()) / 2 - centerX) < 0);
		@NotNull DwellWindow dwell = new DwellWindow("pingforit.spatial.intent", 1000, 400);
		@NotNull Session session = new Session();
		for (int elapsed : List.of(0, 100, 200, 400)) {
			@NotNull SpatialInventoryView view = list.withMapping(new SpatialInventoryView.Mapping(0, sign, sign, true, dwell));
			@NotNull Scene painted = capture(session, radial, view, 1000L + elapsed, true, false);
			@NotNull Rect face = painted.quads().stream().filter(q -> q.width() > 22 && q.height() > 7
				&& Math.abs((q.top() + q.bottom()) / 2 - centerY) <= 1 && sign * ((q.left() + q.right()) / 2 - centerX) > 1)
				.findFirst().orElseThrow();
			assertTrue(painted.textMarkers().stream().anyMatch(v -> face.contains(v.x(), v.y())), "a label is actually submitted inside Intent");
			assertTrue(disabled.quads().stream().noneMatch(q -> q.overlaps(face)), "disabled Intent leaves no title or cue");
			assertEquals(.40, backCoverage(around(painted, back)), EPS, "the Intent timer cannot fill Back");
			@NotNull Scene title = around(painted, face);
			double pixel = frontPixel(title, face);
			// Remove everything except the actual face and outer four strips to form a plain-title control.
			@NotNull Scene plain = new Scene(title.quads().stream().filter(q -> q.equals(face)
				|| q.within(face.expand(EPS)) && !q.overlaps(face.expand(-pixel))).toList(), 0, 0, List.of());
			assertEquals(5, plain.quads().size());
			assertRear(title, plain, face, pixel, sign, -1);
			double expected = switch (elapsed) { case 0 -> .40; case 100 -> .775; case 200 -> .90; default -> 1; };
			assertCoverage(marks(title, plain, face), face, pixel, expected);
		}
	}

	private static @NotNull Scene around(@NotNull Scene scene, @NotNull Rect face) {
		return new Scene(scene.quads().stream().filter(q -> q.overlaps(face.expand(3))).toList(), 0, 0, List.of());
	}

	@ParameterizedTest @ValueSource(booleans = {true, false})
	void freeButtonInkUsesTheExternalBackClockOrTheRowIntentClockOnlyWhenHoverIsAllowed(boolean hover)
		throws ReflectiveOperationException {
		@NotNull MenuView surface = new MenuView("surface", ORIGIN, ORIGIN, null, List.of());
		@NotNull DwellWindow backClock = new DwellWindow("surface:back", 1_000, 800);
		@NotNull DwellWindow intentClock = new DwellWindow("pingforit.spatial.intent", 1_000, 400);
		@NotNull Snapshot radial = new Snapshot(true, ORIGIN, List.of(), null, List.of(surface), 0, 0, false,
			-1, 0, 0, 0, backClock, null, null, hover);
		@NotNull SpatialInventoryView list = inventory(true, false).withInteraction(InventoryInteractionMode.FREE);
		@NotNull Session session = new Session();
		@NotNull SpatialInventoryView back = list.withButtons(-1, false, null).withBackAffordance(true);
		capture(session, radial, back, 0, false, false);
		@NotNull Scene returning = capture(session, radial, back, 1_200, false, false);
		@NotNull Rect backFace = backFace(returning);
		assertTrue(backFace.right() < VIEW.centerX() + VIEW.viewX(), "explicit Back stays left regardless of the legacy side");
		assertFrameInk(returning, backFace, false, hover ? .775 : 0);
		@NotNull SpatialInventoryView intent = list.withButtons(0, true, intentClock);
		@NotNull Scene opening = capture(session, radial, intent, 1_200, false, false);
		assertButtonPair(opening, hover ? .40 : 0, hover ? .90 : 0);
		// The exit no longer has the active snapshot. It must not invent resting marks.
		@NotNull Snapshot closed = new Snapshot(false, ORIGIN, List.of(), null, List.of(), 0, false);
		capture(session, closed, 1_201, false, false);
		assertButtonPair(capture(session, closed, 1_251, false, false), hover ? .40 : 0, hover ? .40 : 0);
	}

	private static void assertButtonPair(@NotNull Scene scene, double backProgress, double intentProgress) {
		@NotNull @Unmodifiable List<@NotNull Rect> faces = titleFaces(scene);
		assertEquals(2, faces.size());
		double x = VIEW.centerX() + VIEW.viewX();
		assertFrameInk(scene, faces.stream().filter(q -> q.right() < x).findFirst().orElseThrow(), false, backProgress);
		assertFrameInk(scene, faces.stream().filter(q -> q.left() > x).findFirst().orElseThrow(), true, intentProgress);
	}

	@Test void clickOnlyRadialBranchAndBreadcrumbKeepTheirRearsButNeitherTheyNorBackPaintEvenRestingMarksOnExit()
		throws ReflectiveOperationException {
		@NotNull MenuView parent = new MenuView("root", ORIGIN, ORIGIN, null, List.of(choice("open", "Parent", true)));
		@NotNull Point center = new Point(0, 130);
		@NotNull ChoiceView branch = new ChoiceView("enter", "Explore", null, false, false, false, true, false, 0, 180, null);
		@NotNull ChoiceView back = new ChoiceView("child:back", "Back", null, true, false, false, false, true, 180, 180, null);
		@NotNull MenuView child = new MenuView("child", center, ORIGIN, back.id(), List.of(branch, back), "open");
		@NotNull Snapshot radial = new Snapshot(true, new Point(-120, 130), List.of(), back.id(), List.of(parent, child),
			0, 0, true, -1, 0, 0, 0, null, null, null, false);
		@NotNull Session session = new Session();
		capture(session, radial, 0, false, false);
		@NotNull Scene active = capture(session, radial, 300, false, false);
		@NotNull Snapshot closed = new Snapshot(false, ORIGIN, List.of(), null, List.of(), 0, false);
		capture(session, closed, 301, false, false);
		for (@NotNull Scene scene : List.of(active, capture(session, closed, 351, false, false))) {
			@NotNull @Unmodifiable List<@NotNull Rect> faces = titleFaces(scene);
			assertEquals(3, faces.size(), "the ordinary exit still submits all three title frames");
			double x = VIEW.centerX() + VIEW.viewX();
			assertFrameInk(scene, title(scene, ORIGIN), true, 0);
			assertFrameInk(scene, faces.stream().filter(q -> q.left() > x).findFirst().orElseThrow(), true, 0);
			assertFrameInk(scene, faces.stream().filter(q -> q.right() < x).findFirst().orElseThrow(), false, 0);
		}
	}

	private static @NotNull @Unmodifiable List<@NotNull Rect> titleFaces(@NotNull Scene frame) {
		return frame.quads().stream().filter(q -> q.width() > 12 && q.height() > 7
			&& ((q.argb() & 0xFFFFFF) == (SpatialOverlayRenderer.NODE_BACKGROUND & 0xFFFFFF)
				|| (q.argb() & 0xFFFFFF) == (SpatialOverlayRenderer.NODE_SELECTED_BACKGROUND & 0xFFFFFF))).toList();
	}

	private static void assertFrameInk(@NotNull Scene scene, @NotNull Rect face, boolean rear, double coverage) {
		@NotNull Scene title = around(scene.withoutGuideInk(), face);
		double unit = frontPixel(title, face);
		@NotNull Scene plain = new Scene(title.quads().stream().filter(q -> q.equals(face)
			|| q.within(face.expand(EPS)) && !q.overlaps(face.expand(-unit - EPS))).toList(), 0, 0, List.of());
		assertEquals(5, plain.quads().size());
		if (rear) assertRear(title, plain, face, unit, 1, -1);
		else assertTrue(title.quads().stream().allMatch(q -> q.within(face.expand(EPS))), "Back has no rear frame");
		if (coverage == 0) assertTrue(marks(title, plain, face).isEmpty(), "no short ends or filled line");
		else assertCoverage(marks(title, plain, face), face, unit, coverage);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void backUsesTheOrdinaryTitleLineWithoutRearOrPerimeterInk(boolean list) throws ReflectiveOperationException {
		var session = new Session();
		var back = new ChoiceView("radial:back", "Long return title", null, true, false, false, false, false, 270, 360, null);
		String target = list ? "surface:back" : back.id();
		var window = new DwellWindow(target, 1_000, 400);
		var branch = choice("entry", WIDE, true);
		var leaf = choice("entry", WIDE, false);
		var pointer = new Point(MENU.x(), MENU.y() - 105);
		var forward = new Session();
		var control = new Session();
		backScene(list, session, back, null, false, 0, false);
		single(forward, branch, pointer, null, 0, false);
		single(control, leaf, pointer, null, 0, false);
		for (long now : List.of(1_000L, 1_100L, 1_200L, 1_300L, 1_400L)) {
			Scene actual = backScene(list, session, back, window, true, now, false);
			Scene reference = single(forward, branch, pointer, new DwellWindow(branch.id(), 1_000, 400), now, false);
			Scene plain = single(control, leaf, pointer, null, now, false);
			Rect front = title(plain, pointer);
			assertEquals(ratio(reference, plain, front), backCoverage(actual), .025,
				"both Back surfaces use the ordinary branch line's curve and full width basis");
		}
		double justReleased = backCoverage(backScene(list, session, back, null, false, 1_400, false));
		assertEquals(1, justReleased, EPS, "withdrawal starts at the last drawn length, not a fresh timer sample");
		double receding = backCoverage(backScene(list, session, back, null, false, 1_420, false));
		assertTrue(receding > .40 && receding < justReleased);
		assertEquals(.40, backCoverage(backScene(list, session, back, null, false, 1_420, true)), EPS,
			"reduced motion snaps to rest without changing an admitted dwell");
		var wrong = new DwellWindow(list ? back.id() : "surface:back", 1000, 400);
		assertEquals(.40, backCoverage(backScene(list, session, back, wrong, true, 1_421, true)), EPS,
			"another surface's target cannot move the current title line");
		var restarted = new DwellWindow(target, 1_500, 400);
		assertEquals(.90, backCoverage(backScene(list, session, back, restarted, true, 1_700, false)), EPS);
		var closed = new Snapshot(false, ORIGIN, List.of(), null, List.of(), 0, false);
		assertEquals(.40, backCoverage(capture(session, closed, 1_700, false, false), list), EPS,
			"the departing Back title fades with its resting line, not the old active length");
		assertEquals(.40, backCoverage(capture(session, closed, 1_730, false, false), list), EPS,
			"the resting marks continue to share the fading frame's geometry and foreground alpha");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void offscreenBackInkCannotSeedTheNextVisibleRetreat(boolean list) throws ReflectiveOperationException {
		var back = new ChoiceView("radial:back", "Long return title", null, true, false, false, false, false, 270, 360, null);
		var session = new Session();
		var dwell = new DwellWindow(list ? "surface:back" : back.id(), 1_000, 400);
		var offscreen = new Viewport(VIEW.width(), VIEW.height(), VIEW.viewX(), VIEW.height() / 2.0 + 100);
		backScene(list, session, back, null, false, 0, false, offscreen);
		var clipped = backScene(list, session, back, dwell, true, 1_200, false, offscreen);
		assertTrue(backFace(clipped).top() >= VIEW.height(), "the last frame never showed its growth");
		assertEquals(.90, backCoverage(clipped), EPS, "the offscreen batch was produced, not admitted as visible ink");
		assertEquals(.40, backCoverage(backScene(list, session, back, null, false, 1_200, false)), EPS,
			"withdrawing while revealing the frame cannot display its formerly clipped length");
	}

	private static Scene backScene(boolean list, Session session, ChoiceView back, @Nullable DwellWindow dwell,
		boolean focused, long now, boolean reduced) throws ReflectiveOperationException {
		return backScene(list, session, back, dwell, focused, now, reduced, VIEW);
	}

	private static Scene backScene(boolean list, Session session, ChoiceView back, @Nullable DwellWindow dwell,
		boolean focused, long now, boolean reduced, Viewport viewport) throws ReflectiveOperationException {
		var active = list ? new MenuView("surface", ORIGIN, ORIGIN, null, List.of())
			: menu(MENU, focused ? back.id() : null, List.of(back));
		// The radial timer is admitted at full stroke; a list's side stroke is never a radial stroke.
		var pointer = list ? ORIGIN : focused ? new Point(MENU.x() + 60, MENU.y()) : MENU;
		return capture(session, snapshot(List.of(active), pointer, !list && focused, dwell),
			list ? inventory(false).withBackAffordance(focused) : null, now, reduced, false, viewport);
	}

	private static Rect backFace(Scene frame) {
		return frame.quads().stream().filter(q -> q.width() > 22 && q.height() > 7
			&& ((q.argb() & 0xFFFFFF) == (SpatialOverlayRenderer.NODE_BACKGROUND & 0xFFFFFF)
				|| (q.argb() & 0xFFFFFF) == (SpatialOverlayRenderer.NODE_SELECTED_BACKGROUND & 0xFFFFFF)))
			.findFirst().orElseThrow();
	}

	private static double backCoverage(@NotNull Scene frame) {
		return backCoverage(frame, false);
	}

	private static double backCoverage(@NotNull Scene frame, boolean mappedExit) {
		@Unmodifiable List<Rect> solids = frame.withoutGuideInk().quads();
		Rect face = backFace(frame);
		double unit = frontPixel(frame, face);
		// Check the same four local border widths as the panel shrinks on exit.
		@NotNull Rect surround = face.expand(mappedExit ? 4 * unit : 4);
		@NotNull @Unmodifiable List<@NotNull Rect> ink = solids.stream().filter(q -> !q.equals(face) && q.overlaps(surround)).toList();
		@Unmodifiable List<Rect> marks = ink.stream()
			.filter(q -> near(q.top(), face.bottom() - 2 * unit) && near(q.bottom(), face.bottom() - unit)).toList();
		assertFalse(marks.isEmpty(), "Back always paints the lower inside line, even at rest");
		assertEquals(4 + marks.size(), ink.size(), "only the four normal frame strips and the lower line may paint");
		assertTrue(ink.stream().allMatch(q -> q.within(face.expand(EPS))), "no rear frame or shadow may paint around Back");
		double length = marks.stream().mapToDouble(Rect::width).sum();
		assertCoverage(marks, face, unit, length / face.width());
		int foregroundAlpha = ink.stream().filter(q -> near(q.top(), face.top()) && near(q.width(), face.width()))
			.findFirst().orElseThrow().argb() >>> 24;
		assertTrue(marks.stream().allMatch(mark -> mark.argb() >>> 24 == foregroundAlpha),
			"the line shares the actual frame's foreground alpha");
		return length / face.width();
	}

	/** Turn east then diagonally back into the west half of the child, before or beyond stroke. */
	private static SpatialController frozenBack(boolean fullStroke) {
		var child = SpatialMenu.of("child", SpatialMenu.Choice.leaf("send", "S", "send"));
		var root = SpatialMenu.of("root", SpatialMenu.Choice.branch("open", "O", child).withSector(90, 180));
		var controller = new SpatialController(root, new SpatialController.Tuning(12, 80, 800, true, 400, true));
		controller.start(0);
		controller.movePhysical(220, 0, 900);
		controller.movePhysical(fullStroke ? -96 : -32, 40, 1_000);
		var state = controller.snapshot();
		assertEquals("child:back", state.focusId());
		assertEquals(fullStroke, state.radialStrokeReached());
		assertEquals(new BackFreeze("child", "child:back", 1_000), state.backFreeze());
		assertNull(state.dwellWindow());
		return controller;
	}

	/** Identical input, focus and timers; only the presentation evidence differs. */
	private static Snapshot withoutIce(Snapshot state, @Nullable BackThaw thaw) {
		return new Snapshot(state.active(), state.pointer(), state.trail(), state.focusId(), state.menus(), state.deadzone(),
			state.entryStroke(), state.radialStrokeReached(), state.trailSequence(), state.trailEpoch(), state.trailAlignment(),
			state.trailAlignmentSequence(), state.dwellWindow(), null, thaw);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void frozenBackMeltsInsideItsOrdinaryTitleWithoutPayingAnyProgress(boolean reduced) throws ReflectiveOperationException {
		var controller = frozenBack(true);
		var frozen = controller.snapshot();
		var session = new Session();
		capture(session, frozen, 1_000, reduced, false);
		Scene plain = capture(new Session(), withoutIce(frozen, null), 1_400, true, false);
		assertEquals(.40, backCoverage(plain), EPS, "control: no admitted dwell, just two resting ends");
		Rect face = backFace(plain);
		int afterFace = plain.quads().indexOf(face) + 1;
		double previous = Double.POSITIVE_INFINITY;
		for (long now : List.of(1_400L, 3_500L, 6_000L)) {
			Scene iced = capture(session, frozen, now, reduced, false);
			assertEquals(plain.textMarkers(), iced.textMarkers(), "the title, sibling and breadcrumb retain their glyph poses and alpha");
			assertEquals(plain.flushes(), iced.flushes());
			assertEquals(plain.batches(), iced.batches(), "ice shares the ordinary GUI fill run");
			int end = afterFace + iced.quads().size() - plain.quads().size();
			assertTrue(end > afterFace, "ice is still visible at the inclusive five-second boundary");
			assertEquals(plain.quads().subList(0, afterFace), iced.quads().subList(0, afterFace));
			assertEquals(plain.quads().subList(afterFace, plain.quads().size()), iced.quads().subList(end, iced.quads().size()),
				"ice goes under the unchanged resting line and border; crosshair, guides and other entries do not move");
			@Unmodifiable List<Rect> ice = iced.quads().subList(afterFace, end);
			assertTrue(ice.stream().allMatch(q -> q.within(face.expand(face.height()))), "only the actual Back frame gets ice");
			if (now == 1_400) {
				for (double fraction : List.of(.05, .5, .95)) {
					assertTrue(ice.stream().anyMatch(q -> q.contains(face.left() + fraction * face.width(),
						(face.top() + face.bottom()) / 2)), "the ice spans the measured title, not a fixed-size tile");
				}
				assertTrue(ice.stream().anyMatch(q -> q.bottom() > face.bottom()), "icicles hang below the frame");
			}
			// Alpha-weighted area is independent of the pixel pattern and of how like-coloured runs are batched.
			double coverage = ice.stream().mapToDouble(q -> q.width() * q.height() * (q.argb() >>> 24)).sum();
			assertTrue(coverage < previous, "melting exposes more of the original face over time");
			previous = coverage;
		}
		assertEquals(frozen, controller.snapshot(), "presentation cannot advance a dwell or thaw the controller");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void realThawBurstsOnceAtTheLastVisibleBackNotAtTheNewProjectionOrFollower(boolean reduced)
		throws ReflectiveOperationException {
		var controller = frozenBack(false);
		var frozen = controller.snapshot();
		var session = new Session();
		var control = new Session();
		capture(session, frozen, 1_000, reduced, false);
		capture(control, withoutIce(frozen, null), 1_000, reduced, false);
		Scene iced = capture(session, frozen, 1_400, reduced, false);
		Scene plain = capture(control, withoutIce(frozen, null), 1_400, reduced, false);
		assertTrue(iced.quads().size() > plain.quads().size(), "the below-stroke freeze really painted");
		var oldFace = backFace(plain);
		controller.movePhysical(152, -40, 1_500);
		var departed = controller.snapshot();
		assertEquals("send", departed.focusId());
		assertSame(frozen.backFreeze(), assertInstanceOf(BackThaw.class, departed.backThaw()).freeze());
		var moved = new Viewport(VIEW.width(), VIEW.height(), VIEW.viewX(), VIEW.viewY() + 120);
		for (long now : List.of(1_500L, 1_600L, 5_000L, 5_100L)) {
			Scene expected = capture(control, withoutIce(departed, null), null, now, reduced, false, moved);
			Scene actual = capture(session, departed, null, now, reduced, false, moved);
			assertEquals(expected.textMarkers(), actual.textMarkers());
			assertEquals(control.paintedChoiceIds(), session.paintedChoiceIds(), "shards cannot take over acknowledgement");
			var shards = new ArrayList<>(actual.quads());
			for (Rect q : expected.quads()) assertTrue(shards.remove(q), "the new focus and ordinary chrome still paint");
			if (reduced || now >= 5_000) {
				assertTrue(shards.isEmpty(), "no motion in reduced mode and no replay of a retained thaw");
			} else if (now == 1_500) {
				assertTrue(shards.stream().anyMatch(q -> q.overlaps(oldFace)), "fragments launch from the previous painted title");
				assertTrue(shards.stream().allMatch(q -> q.within(oldFace.expand(oldFace.height()))));
			} else {
				assertTrue(shards.stream().anyMatch(q -> !q.overlaps(oldFace.expand(oldFace.height()))), "fragments move away");
			}
		}
		assertEquals(new SpatialController.Release.Committed("send", "send"), controller.release(5_101));
	}

	private static Session settledSession(Snapshot state, Viewport viewport) throws ReflectiveOperationException {
		var session = new Session();
		capture(session, state, null, 1_000, false, false, viewport);
		capture(session, state, null, 1_400, false, false, viewport);
		return session;
	}

	@Test
	void shatteringRequiresTheSameFreezeToHaveBeenVisibleSinceReset() throws ReflectiveOperationException {
		var controller = frozenBack(true);
		var frozen = controller.snapshot();
		controller.movePhysical(216, -40, 1_500);
		var departed = controller.snapshot();
		var otherVisit = new BackThaw(new BackFreeze("child", "child:back", 1_000), 1_500);
		assertEquals(otherVisit, departed.backThaw(), "equal ids and clock values are not proof of the same freeze");
		var offscreen = new Viewport(VIEW.width(), VIEW.height(), VIEW.viewX(), VIEW.height());
		// Match the new follower's visibility history so only the ice differs.
		assertEquals(capture(settledSession(withoutIce(frozen, null), offscreen), withoutIce(departed, null), 1_500, false, false),
			capture(settledSession(frozen, offscreen), departed, 1_500, false, false),
			"fully offscreen paint cannot seed a burst");
		var plain = capture(settledSession(withoutIce(frozen, null), VIEW), withoutIce(departed, null), 1_500, false, false);
		assertEquals(plain, capture(settledSession(frozen, VIEW), withoutIce(departed, otherVisit), 1_500, false, false),
			"a thaw from another visit cannot release this title's ice");
		var session = settledSession(frozen, VIEW);
		capture(session, departed, 1_500, false, false);
		session.reset();
		assertEquals(capture(new Session(), withoutIce(departed, null), 1_510, false, false),
			capture(session, departed, 1_510, false, false), "reset forgets an in-flight burst");
	}

	@Test
	void cancellingAFrozenBackLeavesOnlyTheOrdinaryTitleExit() throws ReflectiveOperationException {
		var controller = frozenBack(true);
		var frozen = controller.snapshot();
		var session = settledSession(frozen, VIEW);
		var control = settledSession(withoutIce(frozen, null), VIEW);
		controller.cancel();
		var closed = controller.snapshot();
		assertEquals(capture(control, closed, 1_500, false, false), capture(session, closed, 1_500, false, false),
			"cancellation leaves only ordinary exit paint");
	}

	@Test
	void dwellPaintsTheContractCurveAndReturnsAndRearmsWithoutJumping() throws ReflectiveOperationException {
		var branch = choice("entry", WIDE, true);
		var leaf = choice("entry", WIDE, false);
		var pointer = new Point(MENU.x(), MENU.y() - 105);
		var session = new Session();
		var control = new Session();
		single(session, branch, pointer, null, 0, false);
		single(control, leaf, pointer, null, 0, false);
		var window = new DwellWindow("entry", 1_000, 400);
		Scene plain = single(control, leaf, pointer, null, 1_000, false);
		Rect front = title(plain, pointer);
		double unit = frontPixel(plain, front);
		assertCoverage(marks(single(session, branch, pointer, window, 1_000, false), plain, front), front, unit, .40);
		assertCoverage(marks(single(session, branch, pointer, window, 1_100, false), plain, front), front, unit, .775);
		assertCoverage(marks(single(session, branch, pointer, window, 1_200, false), plain, front), front, unit, .90);
		assertCoverage(marks(single(session, branch, pointer, window, 1_300, false), plain, front), front, unit, .9625);
		// Same directional focus, but the dwell is disarmed. Preserve the last
		// visible length at this cut, rather than snapping to the resting cue.
		double released = ratio(single(session, branch, pointer, null, 1_300, false), plain, front);
		assertEquals(.9625, released, coverageTolerance(front, unit));
		double retreat = ratio(single(session, branch, pointer, null, 1_320, false), plain, front);
		assertTrue(retreat > .40 && retreat < released, "disarmed cue is visibly retracting: " + retreat);
		var rearmed = new DwellWindow("entry", 1_320, 400);
		double resumed = ratio(single(session, branch, pointer, rearmed, 1_320, false), plain, front);
		assertEquals(retreat, resumed, coverageTolerance(front, unit), "rearm starts from the drawn length");
		double regrown = ratio(single(session, branch, pointer, rearmed, 1_420, false), plain, front);
		assertTrue(regrown > resumed && regrown < 1, "new dwell grows again without using the old deadline");
		assertCoverage(marks(single(session, branch, pointer, rearmed, 1_720, false), plain, front), front, unit, 1);
		single(session, branch, pointer, null, 1_720, false);
		assertCoverage(marks(single(session, branch, pointer, null, 2_720, false), plain, front), front, unit, .40);
	}

	@Test
	void clippedDwellMarksCannotSeedTheVisibleExitOrNextSelection() throws ReflectiveOperationException {
		var branch = choice("entry", WIDE, true);
		var leaf = choice("entry", WIDE, false);
		var session = new Session();
		var control = new Session();
		var revealed = new Viewport(VIEW.width(), VIEW.height(), VIEW.viewX(), VIEW.viewY() - 48);
		var pointer = new Point(MENU.x(), VIEW.height() - 1 - VIEW.centerY() - VIEW.viewY());
		var window = new DwellWindow("entry", 1_000, 400);
		single(session, branch, pointer, null, 0, false);
		single(control, leaf, pointer, null, 0, false);
		single(session, branch, pointer, window, 1_300, false);
		Rect clipped = title(single(control, leaf, pointer, null, 1_300, false), pointer);
		assertTrue(clipped.top() < VIEW.height() && clipped.bottom() > VIEW.height(), "the follower straddles the bottom edge");
		assertTrue(session.paintedChoiceIds().contains("entry"), "a partially visible front still acknowledges the choice");

		// Remove the choice and pan up to reveal its detached title.
		Scene exiting = capture(session, snapshot(List.of(menu(MENU, null, List.of())), pointer, false, null),
			null, 1_301, false, false, revealed);
		Scene plainExit = capture(control, snapshot(List.of(menu(MENU, null, List.of())), pointer, false, null),
			null, 1_301, false, false, revealed);
		Rect front = title(plainExit, pointer, revealed);
		assertEquals(clipped.bottom() - VIEW.viewY() + revealed.viewY(), front.bottom(), EPS,
			"the control reveals the same follower, not a replacement title");
		@Unmodifiable List<Rect> exitMarks = marks(exiting, plainExit, front);
		assertFalse(exitMarks.isEmpty(), "the outgoing cue is painted after the pan");
		assertTrue(exitMarks.stream().allMatch(mark -> mark.top() - revealed.viewY() + VIEW.viewY() >= VIEW.height()),
			"the entire one-pixel band was outside the viewport before the pan");
		assertCoverage(exitMarks, front, frontPixel(plainExit, front), .40);
		assertTrue(session.paintedChoiceIds().isEmpty(), "detached paint cannot acknowledge the no-longer-focused choice");

		var rearmed = new DwellWindow("entry", 1_302, 400);
		for (long now : List.of(1_302L, 1_402L)) {
			Scene current = capture(session, snapshot(List.of(menu(MENU, branch.id(), List.of(branch))), pointer, true, rearmed),
				null, now, false, false, revealed);
			Scene plain = capture(control, snapshot(List.of(menu(MENU, leaf.id(), List.of(leaf))), pointer, true, null),
				null, now, false, false, revealed);
			Rect currentFront = title(plain, pointer, revealed);
			assertCoverage(marks(current, plain, currentFront), currentFront, frontPixel(plain, currentFront),
				now == 1_302 ? .40 : .775);
		}
	}

	@Test
	void detachedFollowerReorientsItsRearAfterCrossingTheMenuAxis() throws ReflectiveOperationException {
		var branch = choice("entry", "Branch", true);
		var leaf = choice("entry", "Branch", false);
		var session = new Session();
		var control = new Session();
		var pointer = new Point(MENU.x() - 140, MENU.y() - 70);
		single(session, branch, pointer, null, 0, false);
		single(control, leaf, pointer, null, 0, false);
		Scene before = single(control, leaf, pointer, null, 400, false);
		single(session, branch, pointer, null, 400, false);
		var removed = snapshot(List.of(menu(MENU, null, List.of())), MENU, false, null);
		capture(session, removed, 400, false, false);
		capture(control, removed, 400, false, false);
		Scene plain = capture(control, removed, 505, false, false);
		Scene decorated = capture(session, removed, 505, false, false);
		Rect front = plain.quads().stream().filter(q -> q.width() > 22 && q.height() > 7).findFirst().orElseThrow();
		double menuX = VIEW.centerX() + VIEW.viewX() + MENU.x();
		double menuY = VIEW.centerY() + VIEW.viewY() + MENU.y();
		assertTrue(title(before, pointer).right() < menuX && front.left() > menuX
			&& (front.top() + front.bottom()) / 2 < menuY, "the detached title has crossed from NW to NE");
		assertRear(decorated, plain, front, frontPixel(plain, front), 1, -1);
	}

	@Test
	void openedBreadcrumbIsJoinedEvenWithoutADwellWindow() throws ReflectiveOperationException {
		var child = new MenuView("child", MENU, ORIGIN, null, List.of(choice("leaf", "Leaf", false)), "entry");
		var branch = new MenuView("root", ORIGIN, ORIGIN, null, List.of(choice("entry", WIDE, true)));
		var plainTitle = new MenuView("root", ORIGIN, ORIGIN, null, List.of(choice("entry", WIDE, false)));
		Scene shown = capture(new Session(), snapshot(List.of(branch, child), MENU, false, null), 0, true, false);
		Scene plain = capture(new Session(), snapshot(List.of(plainTitle, child), MENU, false, null), 0, true, false);
		Rect front = title(plain, ORIGIN);
		double unit = frontPixel(plain, front);
		assertCoverage(marks(shown, plain, front), front, unit, 1);
		// The breadcrumb frame sits exactly on its own menu centre, so the
		// concentric tie keeps the rear frame up and to the right.
		assertRear(shown, plain, front, unit, 1, -1);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void branchCuesAddNeitherFlushesNorSubmissions(boolean managed) throws ReflectiveOperationException {
		Scene baseline = batchScene(0, managed);
		Scene one = batchScene(1, managed);
		Scene many = batchScene(6, managed);
		assertTrue(baseline.batches() > 0, "ordinary titles submit real work to the recorder");
		assertTrue(one.quads().size() > baseline.quads().size(), "the first cue submitted geometry");
		assertTrue(many.quads().size() > one.quads().size(), "the denser scene really paints more cues");
		for (Scene decorated : List.of(one, many)) {
			assertEquals(baseline.flushes(), decorated.flushes(), "cues must not add even a fixed or empty flush");
			assertEquals(baseline.batches(), decorated.batches(), "cues must not add even one nonempty submission");
		}
	}

	private static ChoiceView choice(String id, String label, boolean branch) {
		return new ChoiceView(id, label, "send", false, false, false, branch, false, 270, 360, OUTLINE);
	}

	private static MenuView menu(Point origin, @Nullable String focus, @Unmodifiable List<ChoiceView> choices) {
		return new MenuView("menu", origin, ORIGIN, focus, choices);
	}

	private static Snapshot snapshot(@Unmodifiable List<MenuView> menus, Point pointer, boolean stroke,
		@Nullable DwellWindow dwell) {
		return new Snapshot(true, pointer, List.of(), menus.getLast().focusId(), menus, 0, 0, stroke,
			-1, 0, 0, 0, dwell);
	}

	private static Scene single(Session session, ChoiceView choice, Point pointer, @Nullable DwellWindow dwell,
		long nowMs, boolean reduced) throws ReflectiveOperationException {
		return capture(session, snapshot(List.of(menu(MENU, choice.id(), List.of(choice))), pointer, true, dwell), nowMs, reduced, false);
	}

	private static Scene batchScene(int branchCount, boolean managed) throws ReflectiveOperationException {
		var choices = new ArrayList<ChoiceView>();
		for (int i = 0; i < 8; i++) {
			choices.add(new ChoiceView("entry-" + i, "Title " + i, "send", false, false, false, i < branchCount, false,
				i * 45, 45, OUTLINE));
		}
		return capture(new Session(), snapshot(List.of(menu(ORIGIN, null, List.copyOf(choices))), ORIGIN, false, null),
			0, true, managed);
	}

	private static Scene capture(Session session, Snapshot snapshot, long nowMs, boolean reduced, boolean managed)
		throws ReflectiveOperationException {
		return capture(session, snapshot, null, nowMs, reduced, managed);
	}

	private static @NotNull SpatialInventoryView inventory(boolean forward) {
		return inventory(forward, true);
	}

	private static @NotNull SpatialInventoryView inventory(boolean forward, boolean backLeft) {
		// A fixed, wider row keeps panel geometry unchanged when the shorter
		// Forward label starts contributing to the natural width measurement.
		var row = new SpatialInventoryView.Row("row", WIDE, null, null, null, SpatialInventoryView.Status.READY, null,
			new SpatialInventoryView.RowDisplay(Component.literal(WIDE)));
		return new SpatialInventoryView("list", true, List.of(row), 0, 0, 3, backLeft, SpatialInventoryView.Status.READY,
			0, 0, Double.NaN, SpatialInventoryView.BackAffordance.NONE, null, forward, false);
	}

	private static Scene capture(Session session, Snapshot snapshot, @Nullable SpatialInventoryView inventory,
		long nowMs, boolean reduced, boolean managed)
		throws ReflectiveOperationException {
		return capture(session, snapshot, inventory, nowMs, reduced, managed, VIEW);
	}

	@SuppressWarnings("deprecation") // Exercise the host's real managed fill/text lifecycle.
	private static Scene capture(Session session, Snapshot snapshot, @Nullable SpatialInventoryView inventory,
		long nowMs, boolean reduced, boolean managed, Viewport viewport)
		throws ReflectiveOperationException {
		var graphics = new RecordingWheelGraphics();
		var style = new Style(0, 100, 1, 1, 150, 1, false, reduced);
		@NotNull Runnable render = () -> session.drawFrame(snapshot, inventory, c -> Component.literal(c.label()), null, style,
			nowMs * 1_000_000L, viewport, viewport.width(), viewport.height(), cueOnlyPainter(graphics));
		if (managed) graphics.drawManaged(render);
		else render.run();
		var quads = new ArrayList<Rect>();
		@Unmodifiable List<Batch> batches = graphics.batches();
		var textMarkers = new ArrayList<Vertex>();
		for (var batch : batches) {
			if (batch.type() == RecordingWheelGraphics.foreignType()) {
				textMarkers.addAll(batch.vertices()); // Font markers are not rasterized glyphs.
				continue;
			}
			assertEquals(RenderType.gui(), batch.type());
			@Unmodifiable List<Vertex> vertices = batch.vertices();
			assertEquals(0, vertices.size() % 4);
			for (int i = 0; i < vertices.size(); i += 4) {
				Rect rect = Rect.from(vertices.subList(i, i + 4));
				if ((rect.argb() >>> 24) != 0 && rect.width() > EPS && rect.height() > EPS) quads.add(rect);
			}
		}
		return new Scene(List.copyOf(quads), graphics.flushCalls(), batches.size(), List.copyOf(textMarkers));
	}

	private static Rect title(Scene plain, Point logicalAnchor) {
		return title(plain, logicalAnchor, VIEW);
	}

	private static Rect title(Scene plain, Point logicalAnchor, Viewport viewport) {
		double x = viewport.centerX() + viewport.viewX() + logicalAnchor.x();
		double y = viewport.centerY() + viewport.viewY() + logicalAnchor.y();
		return plain.quads().stream().filter(q -> q.width() > 22 && q.height() > 7 && q.contains(x, y))
			.findFirst().orElseThrow(() -> new AssertionError("no painted front at " + x + "," + y));
	}

	private static double frontPixel(Scene plain, Rect front) {
		return plain.quads().stream().filter(q -> near(q.left(), front.left()) && near(q.right(), front.right())
			&& near(q.bottom(), front.bottom()) && q.height() < front.height() / 2).mapToDouble(Rect::height).min().orElseThrow();
	}

	private static void assertRear(Scene decorated, Scene plain, Rect front, double unit, int sx, int sy) {
		// The rear footprint may legitimately shorten the separate follower connector.
		// Exclude that chrome lane so only title-cue ink remains in the comparison.
		var decoratedTitle = decorated.withoutGuideInk();
		var plainTitle = plain.withoutGuideInk();
		var extra = new ArrayList<>(decoratedTitle.quads());
		plainTitle.quads().forEach(extra::remove);
		// Find the two long exposed rails, then reconstruct the displaced rear
		// rectangle. The short rails must not disappear just because they intersect
		// the front for most of their length. No cue paint colour is an oracle.
		Rect vertical = extra.stream().filter(q -> q.width() <= unit * 1.25 && q.height() > front.height() / 2
			&& offset(sx * ((sx > 0 ? q.right() - front.right() : q.left() - front.left())), unit)).findFirst()
			.orElseThrow(() -> new AssertionError("no rear vertical rail toward " + sx));
		Rect horizontal = extra.stream().filter(q -> q.height() <= unit * 1.25 && q.width() > front.width() / 2
			&& offset(sy * ((sy > 0 ? q.bottom() - front.bottom() : q.top() - front.top())), unit)).findFirst()
			.orElseThrow(() -> new AssertionError("no rear horizontal rail toward " + sy));
		var rear = front.translate(sx > 0 ? vertical.right() - front.right() : vertical.left() - front.left(),
			sy > 0 ? horizontal.bottom() - front.bottom() : horizontal.top() - front.top());
		for (boolean horizontalEdge : List.of(true, false)) {
			Rect rail = horizontalEdge ? horizontal : vertical;
			double alongStart = horizontalEdge ? rear.left() : rear.top();
			double alongEnd = horizontalEdge ? rear.right() : rear.bottom();
			double acrossStart = horizontalEdge ? rear.top() : rear.left();
			double acrossEnd = horizontalEdge ? rear.bottom() : rear.right();
			double half = (horizontalEdge ? rail.height() : rail.width()) / 2;
			for (double fixed : List.of(acrossStart + half, acrossEnd - half)) {
				var samples = new TreeSet<Double>();
				samples.add(alongStart);
				samples.add(alongEnd);
				addInside(samples, horizontalEdge ? front.left() : front.top(), alongStart, alongEnd);
				addInside(samples, horizontalEdge ? front.right() : front.bottom(), alongStart, alongEnd);
				@Unmodifiable List<Double> boundaries = List.copyOf(samples);
				int exposed = 0;
				for (int i = 1; i < boundaries.size(); i++) {
					double a = boundaries.get(i - 1), b = boundaries.get(i);
					for (double t : List.of(.25, .75)) {
						double along = a + t * (b - a);
						double x = horizontalEdge ? along : fixed;
						double y = horizontalEdge ? fixed : along;
						if (front.contains(x, y)) continue;
						exposed++;
						assertTrue(extra.stream().anyMatch(q -> q.argb() == rail.argb() && q.contains(x, y)),
							"missing exposed " + (horizontalEdge ? "horizontal" : "vertical") + " rear edge at " + x + "," + y);
						assertTrue(decorated.rgbAt(x, y) != plain.rgbAt(x, y), "the submitted rear edge remains visible");
					}
				}
				assertTrue(exposed > 0, "fixture exposes a segment on every rear edge");
			}
		}
		// The cue owns only the rear frame's face and exposed rim plus the line
		// inside the title frame. Any paint beyond both is the removed shadow band.
		var titleArea = front.expand(EPS);
		var rearArea = rear.expand(EPS);
		for (Rect rect : extra) {
			assertTrue(rect.within(titleArea) || rect.within(rearArea),
				"cue ink stays inside the title or rear frame, without a shadow band: " + rect);
		}
		// A shadow would darken the exposed ring around the rear frame; the
		// control's colour must survive there unchanged.
		var surround = rear.expand(3 * unit);
		for (double y = surround.top() + .125; y < surround.bottom(); y += .25) {
			for (double x = surround.left() + .125; x < surround.right(); x += .25) {
				if (rear.contains(x, y) || front.contains(x, y)) continue;
				assertEquals(plainTitle.lightAt(x, y), decoratedTitle.lightAt(x, y),
					"no shadow may darken the exposed area outside both frames at " + x + "," + y);
			}
		}
	}

	private static boolean offset(double value, double unit) {
		return value >= Math.min(1.6, 1.6 * unit) - .1 && value <= Math.max(2, 2 * unit) + .1;
	}

	private static double ratio(Scene decorated, Scene plain, Rect front) {
		return marks(decorated, plain, front).stream().mapToDouble(Rect::width).sum() / front.width();
	}

	private static void assertCoverage(@Unmodifiable List<Rect> marks, Rect front, double unit, double expected) {
		assertEquals(expected == 1 ? 1 : 2, marks.size(), "visible end marks at coverage " + expected);
		double width = marks.stream().mapToDouble(Rect::width).sum();
		assertEquals(expected, width / front.width(), coverageTolerance(front, unit));
		assertTrue(marks.getFirst().left() - front.left() <= 2 * unit && front.right() - marks.getLast().right() <= 2 * unit,
			"the marks start at opposite ends rather than growing out from the centre");
		var first = marks.getFirst();
		assertTrue(Math.abs(first.height() - 1) < .25 || Math.abs(first.height() - unit) < .25, "one GUI pixel of mark ink");
		assertTrue(first.bottom() >= front.bottom() - 2 * unit, "near the lower inside edge");
		if (marks.size() == 2) assertEquals(first.width(), marks.getLast().width(), 2 * unit, "both ends grow equally");
	}

	private static double coverageTolerance(Rect front, double unit) {
		return 2 * unit / front.width() + EPS;
	}

	/** Partition the translucent front into constant-colour cells and compare final source-over RGB. */
	private static @Unmodifiable List<Rect> marks(Scene decorated, Scene plain, Rect front) {
		// The rear footprint may legitimately shorten the separate follower connector.
		// Exclude that chrome lane from title-only compositing on both sides of the comparison.
		decorated = decorated.withoutGuideInk();
		plain = plain.withoutGuideInk();
		var x = new TreeSet<>(List.of(front.left(), front.right()));
		var y = new TreeSet<>(List.of(front.top(), front.bottom()));
		for (Scene scene : List.of(plain, decorated)) for (Rect r : scene.quads()) {
			if (!r.overlaps(front)) continue;
			addInside(x, r.left(), front.left(), front.right());
			addInside(x, r.right(), front.left(), front.right());
			addInside(y, r.top(), front.top(), front.bottom());
			addInside(y, r.bottom(), front.top(), front.bottom());
		}
		@Unmodifiable List<Double> xs = List.copyOf(x);
		@Unmodifiable List<Double> ys = List.copyOf(y);
		var marks = new ArrayList<Rect>();
		for (int i = 1; i < ys.size(); i++) {
			double top = ys.get(i - 1), bottom = ys.get(i);
			if (bottom - top <= EPS) continue;
			for (int j = 1; j < xs.size(); j++) {
				double left = xs.get(j - 1), right = xs.get(j);
				if (right - left <= EPS) continue;
				double cx = (left + right) / 2, cy = (top + bottom) / 2;
				int original = plain.rgbAt(cx, cy), actual = decorated.rgbAt(cx, cy);
				if (original == actual) continue;
				assertTrue(bottom > front.bottom() - 4 && light(actual) > light(original),
					"rear ink must not tint the translucent front at " + cx + "," + cy);
				if (!marks.isEmpty()) {
					var last = marks.getLast();
					if (near(last.top(), top) && near(last.bottom(), bottom) && near(last.right(), left)) {
						marks.set(marks.size() - 1, new Rect(last.left(), top, right, bottom, 0));
						continue;
					}
				}
				marks.add(new Rect(left, top, right, bottom, 0));
			}
		}
		return List.copyOf(marks);
	}

	private static void addInside(TreeSet<Double> cuts, double value, double low, double high) {
		if (value > low + EPS && value < high - EPS) cuts.add(value);
	}

	private static boolean near(double a, double b) { return Math.abs(a - b) <= EPS; }
	private static int light(int rgb) { return (rgb >> 16 & 255) + (rgb >> 8 & 255) + (rgb & 255); }

	/** Isolate the button outline and progress line from the ticks that run along its edges. */
	private static SpatialOverlayRenderer.@NotNull FramePainter cueOnlyPainter(@NotNull RecordingWheelGraphics graphics) {
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter =
			SpatialOverlayRenderer.nativePainter(graphics, new MarkerFont());
		return new SpatialOverlayRenderer.FramePainter() {
			@Override public @NotNull WheelRenderAttempt attempt() { return nativePainter.attempt(); }
			@Override public int lineHeight() { return nativePainter.lineHeight(); }
			@Override public int width(@NotNull FormattedText text) { return nativePainter.width(text); }
			@Override public @NotNull StringSplitter splitter() { return nativePainter.splitter(); }
			@Override public void flush() { nativePainter.flush(); }
			@Override public void finish() { nativePainter.finish(); }
			@Override public boolean paint(
				SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey, SpatialOverlayRenderer.@NotNull Paint> state,
				@Nullable SpatialOverlayRenderer.NodeLayout layout, @NotNull Style style) {
				if (state.data() instanceof SpatialOverlayRenderer.InventoryRailPaint) return true;
				return nativePainter.paint(state, layout, style);
			}
			@Override public void connector(SpatialOverlayRenderer.@NotNull GuideLine line, double alpha) {
				nativePainter.connector(line, alpha);
			}
		};
	}

	@NotNullByDefault
	private record Scene(@Unmodifiable List<Rect> quads, int flushes, int batches, @Unmodifiable List<Vertex> textMarkers) {
		Scene withoutGuideInk() {
			int guideRgb = SpatialOverlayRenderer.GUIDE_COLOR & 0xFFFFFF;
			return new Scene(quads.stream().filter(q -> (q.argb() & 0xFFFFFF) != guideRgb).toList(),
				flushes, batches, textMarkers);
		}

		int rgbAt(double x, double y) {
			int rgb = BACKDROP;
			for (Rect rect : quads) if (rect.contains(x, y)) {
				int src = rect.argb(), alpha = src >>> 24;
				rgb = blend(src >> 16 & 255, rgb >> 16 & 255, alpha) << 16
					| blend(src >> 8 & 255, rgb >> 8 & 255, alpha) << 8 | blend(src & 255, rgb & 255, alpha);
			}
			return rgb;
		}

		int lightAt(double x, double y) { return light(rgbAt(x, y)); }
		private static int blend(int src, int dst, int alpha) { return (src * alpha + dst * (255 - alpha) + 127) / 255; }
	}

	@NotNullByDefault
	private record Rect(double left, double top, double right, double bottom, int argb) {
		static Rect from(@Unmodifiable List<Vertex> vertices) {
			int color = vertices.getFirst().argb();
			double left = Double.POSITIVE_INFINITY, top = Double.POSITIVE_INFINITY;
			double right = Double.NEGATIVE_INFINITY, bottom = Double.NEGATIVE_INFINITY;
			for (Vertex vertex : vertices) {
				assertEquals(color, vertex.argb(), "branch fixture records solid GUI quads");
				left = Math.min(left, vertex.x()); right = Math.max(right, vertex.x());
				top = Math.min(top, vertex.y()); bottom = Math.max(bottom, vertex.y());
			}
			return new Rect(left, top, right, bottom, color);
		}

		double width() { return right - left; }
		double height() { return bottom - top; }
		boolean contains(double x, double y) { return x >= left && x < right && y >= top && y < bottom; }
		boolean overlaps(Rect other) {
			return Math.min(right, other.right) - Math.max(left, other.left) > EPS
				&& Math.min(bottom, other.bottom) - Math.max(top, other.top) > EPS;
		}
		boolean within(Rect other) { return left >= other.left && top >= other.top && right <= other.right && bottom <= other.bottom; }
		Rect expand(double by) { return new Rect(left - by, top - by, right + by, bottom + by, argb); }
		Rect translate(double dx, double dy) { return new Rect(left + dx, top + dy, right + dx, bottom + dy, argb); }
	}
}
