package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import nx.pingwheel.common.client.spatial.NativeSelectorInput.CursorSample;
import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.client.spatial.SpatialController.PrimaryPress;
import nx.pingwheel.common.client.spatial.SpatialController.Viewport;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.domain.BlockFace;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetKind;
import nx.pingwheel.common.domain.TargetType;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.interaction.cancel.WorldVector;
import nx.pingwheel.common.interaction.candidate.Candidate;
import nx.pingwheel.common.interaction.candidate.CaptureEquivalenceKey;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.render.SpatialInventoryView;
import nx.pingwheel.common.render.SpatialInventoryView.Status;
import nx.pingwheel.common.testing.DiagnosticLogCapture;

import static org.junit.jupiter.api.Assertions.*;

class SpatialSelectorSessionTest {
	private static final SpatialSelectorSession.@NotNull ListGeometry GEOMETRY =
		new SpatialSelectorSession.ListGeometry(4, 180, 17, 23, 19, 85);
	// Input for the short lists using GEOMETRY: at 1×, travelling two 23-pixel row heights covers three rows.
	private static final double SHORT_ROW_TRAVEL = 46.0 / 3;
	private static final NativeSelectorInput.Frame ONE_THIRD_GUI_FRAME =
		new NativeSelectorInput.Frame(1, 1203, 603, 401, 201, true, false);
	private static final NativeSelectorInput.Frame ONE_THIRD_WIDE_GUI_FRAME =
		new NativeSelectorInput.Frame(1, 960, 603, 320, 201, true, false);
	/** Visual identity for 1/3-scale accumulation, far below one GUI pixel. */
	private static final double SUBPIXEL_TOLERANCE = 1e-6;

	@Test void finiteRadialInputThatOverflowsWhenScaledStillClampsWithoutReversalDebt() {
		var target = target("ordinary", "block", true);
		var session = new SpatialSelectorSession<>(target, Map.of(), doubleSensitivity(false), fence(target), new Content(), GEOMETRY);
		session.open(0);
		// The GUI pixel centres in this projection span [-50, 50] on each axis.
		session.constrainPointer(new SpatialController.Viewport(101, 101, -0.5, -0.5), 1);
		session.moveGui(Double.MAX_VALUE, -Double.MAX_VALUE, 2);
		assertPointer(session, 50, -50, "finite input must not be discarded if its 2x product overflows");
		session.moveGui(-0.75, 1.25, 3);
		assertPointer(session, 48.5, -47.5, "all of the first reverse sample moves inward at 2x");
	}

	@Test void fractionalWheelMovesTheMappedPointerButOnlyExcessRawUnlockTravelIsScaled() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(doubleSensitivity(false), InventoryListModel.Side.LEFT);
		// Three rows in a 41-pixel viewport have representatives at -20, 0 and 20.
		session.constrainPointer(new SpatialController.Viewport(1200, 41, -360, -0.5), 410);
		session.scrollRows(0.75, 411);
		assertPointer(session, 360, -5, "three quarters of a row, independent of mouse sensitivity");
		assertEquals("b", session.snapshot().inventory().selectedKey(), "the nearer row wins even when all rows fit");
		session.scrollRows(0.25, 412);
		assertEquals("b", session.snapshot().inventory().selectedKey(), "one total wheel row still advances exactly one row");
		assertPointer(session, 360, 0);

		session.moveGui(0, 9, 413);
		session.moveGui(0, -5, 414);
		session.moveGui(0, 9, 415);
		assertPointer(session, 360, 0, "the signed raw net +13 has not paid the 14-pixel unlock toll");
		assertEquals("b", session.snapshot().inventory().selectedKey());
		session.moveGui(0, 6.75, 416); // Only 5.75 raw pixels remain. At 2× that is half a row height, or 0.75 rows.
		assertPointer(session, 360, 15, "only the excess gets both the mouse speed floor and the held sensitivity");
		assertEquals("c", session.snapshot().inventory().selectedKey(), "Y=15 is beyond the midpoint to the last row");
		session.moveGui(0, -Double.MAX_VALUE, 417);
		assertPointer(session, 360, -20, "the list also clamps huge finite input instead of dropping it");
		assertEquals("a", session.snapshot().inventory().selectedKey());
	}

	@Test void inventorySampleCrossingBothEdgesCountsActualExteriorAndOnlyUnspentRawTravel() {
		var session = openedList(doubleSensitivity(false), InventoryListModel.Side.LEFT);
		String listMenu = current(session).menuId();
		// From the list axis x=360, the Back panel edge is 90px away and the screen edge is 110px away.
		session.constrainPointer(new SpatialController.Viewport(221, 201, -360.5, -0.5), 410);
		session.moveGui(-64, 0, 411);
		// 55 of 64 raw pixels reach the clamp at 2x, earning 20 actual exterior pixels.
		// The other 9 raw pixels extrapolate at 1x, so this sample earns 29, not 38 or 84.
		assertPointer(session, 250, -100);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(-1, 0, 412);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused(), "30 is exactly the deadzone");
		session.moveGui(-1, 0, 413);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused(), "31 is beyond the deadzone");
		session.moveGui(-32, 0, 414);
		assertEquals(listMenu, current(session).menuId(), "63 raw-plus-actual pixels are still below the stroke");
		assertNull(session.snapshot().radial().dwellWindow());
		assertPointer(session, 250, -100);
		session.moveGui(-1, 0, 415);
		assertEquals(new SpatialController.DwellWindow(listMenu + ":back", 415, 250), session.snapshot().radial().dwellWindow());
		session.tick(664);
		assertEquals(listMenu, current(session).menuId());
		session.tick(665);
		assertTrue(current(session).menuId().endsWith(":content"), "the raw supplement can complete the stroke for Back dwell");
	}

	@ParameterizedTest @ValueSource(ints = {30, 64})
	void rawOnlyEdgeTravelAtDoubleSensitivityCannotReleaseHeldItemBack(int stroke) {
		var session = openedList(listGestureSettings(BigDecimal.valueOf(2), 30, stroke, true), InventoryListModel.Side.LEFT);
		String listMenu = current(session).menuId();
		session.moveGui(100, 0, 410);
		finishForwardDwell(session, 410);
		var back = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		focus(session, back.id(), 540);
		session.tick(790);
		assertEquals(listMenu, current(session).menuId(), "the item hover returns to its list and holds the shared Back block");

		double axis = session.snapshot().inventory().axisX();
		session.constrainPointer(new SpatialController.Viewport(1, 201, -axis - 0.5, -0.5), 791);
		var pinned = session.snapshot().radial().pointer();
		session.moveGui(-30, 0, 792);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused(), "raw edge travel does not get doubled");
		session.moveGui(-35, 0, 793); // 65 raw exterior pixels: beyond both tested strokes.
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertEquals(pinned, session.snapshot().radial().pointer(), "neither outward sample moved the crosshair");
		session.tick(1043);
		assertEquals(listMenu, current(session).menuId(), "the first, unfocused edge sample was not an effective Back leave");

		session.constrainPointer(new SpatialController.Viewport(1200, 201, -axis, -0.5), 1050);
		session.moveGui(1, 0, 1051);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(-80, 0, 1052); // From axis+2 to axis-158: 68 actual exterior pixels.
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.tick(1302);
		assertTrue(current(session).menuId().endsWith(":content"), "effective leave and re-entry rearm one Back hover");
	}

	@Test void fractionalNativeSamplesAtOneXReachTheExactForwardStroke() {
		var session = openedList(listGestureSettings(BigDecimal.ONE, 24, false), InventoryListModel.Side.LEFT);
		String listMenu = current(session).menuId();
		session.constrainPointer(new SpatialController.Viewport(401, 201, -360.5, -0.5), 410);
		var input = new NativeSelectorInput(session);
		input.open();
		input.prime(0, 0, ONE_THIRD_GUI_FRAME);
		input.onMove(1, 270, 0, ONE_THIRD_GUI_FRAME, 411); // 90 GUI pixels from the axis to the panel edge.
		assertEquals(450, session.snapshot().radial().pointer().x());
		input.onMove(1, 271, 0, ONE_THIRD_GUI_FRAME, 412);
		input.onMove(1, 457, 0, ONE_THIRD_GUI_FRAME, 413);
		assertEquals(listMenu, current(session).menuId(), "187 native pixels outside the panel are short of the stroke");
		assertNull(session.snapshot().inventoryView().mapping().intentDwell());
		input.onMove(1, 462, 0, ONE_THIRD_GUI_FRAME, 414);
		finishForwardDwell(session, 414); // 192 native pixels outside the panel reach the 64-pixel Forward stroke.
	}

	@ParameterizedTest
	@CsvSource({"24, 64, -446.5, -760, 246, false", "24, 64, -446.5, -760, 246, true",
		"30, 30, -440.5, -800, 240, false", "30, 30, -440.5, -800, 240, true"})
	void exactScreenEdgeLandingAtSubunitSensitivityDoesNotInventBackFocus(
		int deadzone, int stroke, double viewX, int nativeX, int screenEdgeX, boolean moveFurtherOutward) {
		// The Back dwell keeps the list open so release suppression can be observed before return.
		var session = openedList(listGestureSettings(new BigDecimal("0.45"), deadzone, stroke, deadzone == stroke),
			InventoryListModel.Side.LEFT);
		// Left panel edge x=270; the native delta at 0.45x lands exactly at the configured screen edge.
		session.constrainPointer(new SpatialController.Viewport(401, 201, viewX, -0.5), 410);
		var input = new NativeSelectorInput(session);
		input.open();
		input.prime(0, 0, ONE_THIRD_GUI_FRAME);
		input.onMove(1, nativeX, 0, ONE_THIRD_GUI_FRAME, 411);
		assertEquals(screenEdgeX, session.snapshot().radial().pointer().x());
		assertFalse(session.snapshot().inventoryView().backAffordance().focused(), "the exterior travel equals the inclusive deadzone");
		if (moveFurtherOutward) {
			input.onMove(1, nativeX - 1, 0, ONE_THIRD_GUI_FRAME, 412);
			assertEquals(screenEdgeX, session.snapshot().radial().pointer().x());
			assertTrue(session.snapshot().inventoryView().backAffordance().focused(), "fresh outward input crosses the deadzone");
			assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(413));
		} else {
			var selected = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(413));
			assertEquals("opaque:a", selected.reference(), "the exact edge landing still permits direct row release");
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("screenEdgeNativeStreams")
	void nativeStreamsEndingAtTheDeadzoneBoundaryKeepDirectReleaseAndFreshOutwardBackFocus(
		String description, int viewX, double freshOutwardX, int @Unmodifiable [] cumulativeX) {
		var direct = screenEdgeList(viewX);
		submitNativePositions(primedNativeInput(direct), cumulativeX, 411);
		assertEdgeLandingStillReleasesTheRow(direct, description);

		var outward = screenEdgeList(viewX);
		var input = primedNativeInput(outward);
		submitNativePositions(input, cumulativeX, 411);
		input.onMove(1, -401, 0, ONE_THIRD_WIDE_GUI_FRAME, 900);
		assertFreshOutwardSampleSuppressesSelect(outward, description, freshOutwardX);
	}

	@Test void shortListAccumulatesSmallMouseSamplesToTheTieAndReversesImmediatelyAtBothEndpoints() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		assertEquals(InventoryInteractionMode.FULL_MAPPING, session.snapshot().inventoryView().interactionMode());
		assertPointer(session, 360, -100);
		@NotNull @Unmodifiable List<SpatialController.@NotNull Point> trail = session.snapshot().radial().trail();
		double hundredth = SHORT_ROW_TRAVEL / 100;
		for (int i = 0; i < 49; i++) session.moveGui(0, hundredth, 280 + i);
		assertPointer(session, 360, -51); assertEquals("a", session.snapshot().inventory().selectedKey());
		session.moveGui(0, hundredth, 330); assertEquals("b", session.snapshot().inventory().selectedKey());
		assertPointer(session, 360, -50, "mouse selection never snaps to a row representative");
		session.moveGui(0, Double.MAX_VALUE, 340); assertPointer(session, 360, 100);
		assertEquals("c", session.snapshot().inventory().selectedKey());
		session.moveGui(0, -hundredth, 350); assertPointer(session, 360, 99);
		session.moveGui(0, -Double.MAX_VALUE, 360); assertPointer(session, 360, -100);
		session.moveGui(0, hundredth, 370); assertPointer(session, 360, -99);
		assertEquals("a", session.snapshot().inventory().selectedKey()); assertEquals(trail, session.snapshot().radial().trail());
	}

	private static @NotNull Stream<@NotNull Arguments> mappedGuiHalfSteps() {
		return Stream.of(
			Arguments.of(List.of(6.0), "b"),
			Arguments.of(List.of(1.0, 1.0, 1.0, 1.0, 1.0, 1.0), "b"),
			Arguments.of(List.of(Math.nextDown(6.0)), "a"),
			Arguments.of(List.of(-6.0), "c"),
			Arguments.of(List.of(-1.0, -5.0), "c"));
	}

	@ParameterizedTest @MethodSource("mappedGuiHalfSteps")
	void directGuiSamplesKeepBothHalfStepTiesAndDoNotRoundUpShortTravel(
		@NotNull @Unmodifiable List<@NotNull Double> samples, @NotNull String key) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(settings(false), InventoryListModel.Side.LEFT,
			360, new SpatialSelectorSession.ListGeometry(3, 180, 17, 18, 19, 85));
		boolean fromBottom = samples.getFirst() < 0;
		if (fromBottom) session.moveGui(0, 4096, 410);
		assertPointer(session, 360, fromBottom ? 100 : -100);
		// Six GUI pixels are one third of a row height: half a row from either endpoint.
		for (int i = 0; i < samples.size(); i++) session.moveGui(0, samples.get(i), 411 + i);
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		double center = hit.inventoryView().mapping().center();
		assertAll(() -> assertPointer(session, 360, fromBottom ? 50 : -50),
			() -> {
				if (key.equals("a")) assertTrue(center < 0.5, "the sample just short of six pixels cannot reach the tie");
				else assertEquals(fromBottom ? 1.5 : 0.5, center);
			},
			() -> assertEquals(key, hit.inventory().selectedKey()),
			() -> assertEquals("opaque:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(417)).reference()));
	}

	@ParameterizedTest @CsvSource({"0.5, -62.5, a", "1, -25, b", "2, 50, c"})
	void shortListAppliesTheFrozenSensitivityOnceAfterTheSpeedFloor(@NotNull BigDecimal sensitivity,
		double expectedY, @NotNull String key) {
		@NotNull SpatialSelectorSettings live = fullMappingPreferences();
		live.setStroke(64);
		live.setDwellMillis(120);
		live.setVirtualPointerSensitivity(sensitivity);
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(live.snapshot(), InventoryListModel.Side.LEFT,
			360, new SpatialSelectorSession.ListGeometry(4, 180, 17, 22, 19, 85));
		live.setVirtualPointerSensitivity(new BigDecimal("1.75"));
		// One half of a full-size row height at 1× means 0.75 rows. The logical marks stay at -100, 0 and 100.
		session.moveGui(0, 11, 410);
		assertPointer(session, 360, expectedY);
		assertEquals(key, session.snapshot().inventory().selectedKey());
		assertEquals("opaque:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(411)).reference());
	}

	@Test void discoveryAndResizeSwitchBetweenTheMouseFloorAndFullScreenTravelWithoutLosingTheFraction() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		session.moveGui(0, 0.75 * SHORT_ROW_TRAVEL, 280);
		assertPointer(session, 360, -25);
		assertEquals("b", session.snapshot().inventory().selectedKey());

		// The same 0.75 row now lies 7.5 pixels from the top. With 21 entries across 200 pixels the mouse is 1:1.
		assertTrue(session.updateContent(inventory(target("ordinary", "entity_block", true), 2, false,
			IntStream.range(0, 18).mapToObj(i -> row("new" + i, 100L - i)).toList()), 290));
		assertPointer(session, 360, -92.5);
		assertEquals("b", session.snapshot().inventory().selectedKey());
		session.moveGui(0, 7.5, 300);
		assertPointer(session, 360, -85);
		assertEquals("c", session.snapshot().inventory().selectedKey(), "the lower row wins the 1.5 tie");

		// Twice the screen span puts the same tie at 30 pixels and makes the floor active again.
		session.constrainPointer(new SpatialController.Viewport(1200, 401, -360, -0.5), 310);
		assertPointer(session, 360, -170);
		assertEquals("c", session.snapshot().inventory().selectedKey());
		session.moveGui(0, SHORT_ROW_TRAVEL / 2, 320);
		assertPointer(session, 360, -160);
		session.scrollRows(0.5, 330);
		assertPointer(session, 360, -150);
		assertEquals("opaque:new0", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(331)).reference());
	}

	@Test void fullMappingCentersTheWindowAndNeverCoastsWhenScreenYIsBelowTheRowArea() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		SpatialSelectorSession.@NotNull CapturedTarget target = target("ordinary", "entity_block", true);
		assertTrue(session.updateContent(inventory(target, 2, false,
			IntStream.range(0, 8).mapToObj(i -> row("new" + i, 8L - i)).toList()), 272));
		// Eleven rows span 200 GUI units. The representative for index 8 is below the four-row panel.
		session.moveGui(0, 8 * SHORT_ROW_TRAVEL, 280);
		assertPointer(session, 360, 60);
		assertEquals(8, session.snapshot().inventory().selectedIndex());
		// Four visible rows put the middle halfway between the second and third centers.
		assertEquals(6.5, session.snapshot().inventoryView().windowStart(), 1e-9);
		assertEquals(6, session.snapshot().inventoryView().windowFirst());
		for (long now = 305; now <= 780; now += 25) session.tick(now);
		assertEquals("new5", session.snapshot().inventory().selectedKey());
		assertEquals(6.5, session.snapshot().inventory().windowStart(), 1e-9);
		session.scrollRows(-0.5, 781);
		assertPointer(session, 360, 50);
		assertEquals("new5", session.snapshot().inventory().selectedKey(), "a tie selects the lower row");
		assertEquals(6, session.snapshot().inventoryView().windowStart(), 1e-9);
		session.scrollRows(-0.25, 782);
		assertPointer(session, 360, 45);
		assertEquals(5.75, session.snapshot().inventory().windowStart(), 1e-9);
		assertEquals(5.75, session.snapshot().inventoryView().windowStart(), 1e-9);
		assertEquals(5, session.snapshot().inventoryView().windowFirst());
		assertEquals("opaque:new4", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(783)).reference());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void onlyEffectiveMappedInputDelaysTheVisualSnapAndRebound(boolean wheel) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		// Mouse and wheel use different input distances for the same 25-pixel logical quarter step.
		for (int step = 1; step <= 3; step++) {
			long at = 300 + (step - 1) * 175L;
			if (wheel) session.scrollRows(0.25, at);
			else session.moveGui(0, SHORT_ROW_TRAVEL / 4, at);
			assertPointer(session, 360, -100 + 25 * step);
			assertEquals(step == 1 ? "a" : "b", session.snapshot().inventory().selectedKey(), "the half-row tie is immediate");
			if (!wheel) assertEquals(step * 0.25, session.snapshot().inventoryView().mapping().center(), 1e-9);
			session.tick(at + 174);
			double center = session.snapshot().inventoryView().mapping().center();
			if (wheel) assertTrue(center > (step - 1) * 0.25 && center <= step * 0.25, "glide only toward the fraction");
			else assertEquals(step * 0.25, center, 1e-9, "slow browsing must not pull the strip to the nearest row");
		}
		session.moveGui(4, 0, 830);
		if (wheel) session.moveGui(0, 6, 840); // Under the post-wheel unlock threshold.
		session.tick(849); // 199 ms since the last effective change at 650.
		assertEquals(0.75, session.snapshot().inventoryView().mapping().center(), 1e-9);
		boolean movedBeforeSpuriousDeadline = false, rebounded = false;
		for (long at = 850; at <= 1850; at += 10) {
			session.tick(at);
			double center = session.snapshot().inventoryView().mapping().center();
			movedBeforeSpuriousDeadline |= at < 1030 && center > 0.75;
			rebounded |= center > 1;
		}
		assertTrue(movedBeforeSpuriousDeadline, "X and locked Y cannot renew the 200 ms wait");
		assertTrue(rebounded, "the strip passes the selected row before settling");
		assertEquals(1, session.snapshot().inventoryView().mapping().center(), 1e-9);
		assertPointer(session, 364, -25, "settling is visual, not a new pointer position");
		session.scrollRows(-0.25, 1860);
		assertPointer(session, 364, -50, "the wheel continues from the exact fraction, not the displayed row");
		assertEquals("b", session.snapshot().inventory().selectedKey());
		session.scrollRows(-0.01, 1870);
		assertEquals("opaque:a", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(1871)).reference());
	}

	@Test void wholeRowWheelStepSettlesWithoutReboundAndKeepsLogicalSelection() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		double beforeCenter = session.snapshot().inventoryView().mapping().center();
		double beforeWindowStart = session.snapshot().inventory().windowStart();
		session.scrollRows(1, 300);
		assertEquals("b", session.snapshot().inventory().selectedKey());
		assertPointer(session, 360, 0);
		double previous = beforeCenter;
		for (long at = 310; at < 500; at += 10) {
			session.tick(at);
			double center = session.snapshot().inventoryView().mapping().center();
			assertTrue(center >= previous - 1e-12 && center <= 1 + 1e-12, "a whole wheel step glides toward its row");
			previous = center;
		}
		for (long at = 500; at <= 1000; at += 10) {
			session.tick(at);
			assertEquals(1, session.snapshot().inventoryView().mapping().center(), 1e-12,
				"a centered whole wheel step must not rebound");
		}
		var after = session.snapshot();
		assertPointer(session, 360, 0);
		assertEquals("b", after.inventory().selectedKey());
		assertEquals(beforeWindowStart, after.inventory().windowStart(), 0);
		assertEquals("opaque:b", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(1001)).reference());
	}

	@Test void shortMisalignmentSettlesMonotonicallyWithoutChangingLogicalPointerOrSelection() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		session.moveGui(0, 0.02 * SHORT_ROW_TRAVEL, 300); // Far below a quarter of the central row height.
		var before = session.snapshot();
		double start = before.inventoryView().mapping().center();
		assertEquals(0.02, start, 1e-9);
		assertEquals("a", before.inventory().selectedKey());
		assertPointer(session, 360, -98);
		session.tick(499);
		assertEquals(start, session.snapshot().inventoryView().mapping().center(), 1e-12);
		session.tick(500);
		assertEquals(start, session.snapshot().inventoryView().mapping().center(), 1e-12);
		session.tick(501);
		double firstMove = session.snapshot().inventoryView().mapping().center();
		assertTrue(firstMove > 0 && firstMove < start, "the short settle eases instead of jumping");
		double previous = firstMove;
		for (long at = 510; at <= 1000; at += 10) {
			session.tick(at);
			double center = session.snapshot().inventoryView().mapping().center();
			assertTrue(center >= -1e-12 && center <= start + 1e-12 && center <= previous + 1e-12,
				"a short settle must ease monotonically to the row center without crossing it");
			previous = center;
		}
		assertEquals(0, previous, 1e-12);
		var after = session.snapshot();
		assertEquals(before.radial().pointer(), after.radial().pointer(), "settling is visual, not pointer travel");
		assertEquals(before.inventory(), after.inventory(), "settling changes neither selection nor the logical window");
		assertPointer(session, 360, -98);
		assertEquals("a", after.inventory().selectedKey());
		assertEquals("opaque:a", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(1001)).reference());
	}

	@Test void unchangedViewportDoesNotSnapMouseAndDiscoveryAlignsRetainedKeyWithoutFreezingOrdering() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		session.moveGui(0, 0.13 * SHORT_ROW_TRAVEL, 280);
		assertPointer(session, 360, -87);
		var pointer = session.snapshot().radial().pointer();
		long epoch = session.snapshot().radial().trailEpoch();
		session.constrainPointer(session.snapshot().viewport(), 281);
		assertEquals(pointer, session.snapshot().radial().pointer());
		assertEquals(epoch, session.snapshot().radial().trailEpoch());
		// A real Y sample freezes ordering even when it stays in the same option bin.
		var target = target("ordinary", "entity_block", true);
		session.updateContent(inventory(target, 2, false, List.of(row("d", 1000L))), 290);
		assertEquals(List.of("a", "b", "c", "d"), session.snapshot().inventory().entries().stream().map(InventoryListModel.Entry::key).toList());
		assertEquals("a", session.snapshot().inventory().selectedKey());
		// The same 0.13 row now spans 13% of one third of the screen, not one half.
		assertPointer(session, 360, -100 + 26.0 / 3);
		assertTrue(session.snapshot().radial().trailEpoch() > epoch);
		var pristine = openedList(false, new Content());
		pristine.updateContent(inventory(target, 2, false, List.of(row("d", 1000L))), 280);
		assertEquals(List.of("d", "a", "b", "c"), pristine.snapshot().inventory().entries().stream().map(InventoryListModel.Entry::key).toList());
		assertEquals("a", pristine.snapshot().inventory().selectedKey());
		assertEquals(-100 + 200.0 / 3, pristine.snapshot().radial().pointer().y(), 1e-9,
			"system synchronization retained the key and never froze discovery sorting");
		pristine.updateContent(inventory(target, 3, false, List.of(row("e", 2000L))), 290);
		assertEquals("e", pristine.snapshot().inventory().entries().getFirst().key());
		assertEquals("a", pristine.snapshot().inventory().selectedKey());
		assertEquals(0, pristine.snapshot().radial().pointer().y(), 1e-9);
	}

	@Test void horizontalProjectionAnimationPreservesContinuousMouseSelection() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		session.moveGui(0, 0.13 * SHORT_ROW_TRAVEL, 280);
		long epoch = session.snapshot().radial().trailEpoch();
		for (int i = 1; i <= 20; i++) {
			var before = session.snapshot();
			session.constrainPointer(new SpatialController.Viewport(1200, 201, -360 + i, -0.5), 280 + i * 2);
			assertEquals(before.radial().pointer(), session.snapshot().radial().pointer());
			assertEquals(before.inventory(), session.snapshot().inventory());
			assertEquals(epoch, session.snapshot().radial().trailEpoch(), "X projection changes never rebase Y");
			session.moveGui(0, 0.02 * SHORT_ROW_TRAVEL, 281 + i * 2);
			assertPointer(session, 360, -87 + 2 * i);
			assertEquals(i < 19 ? "a" : "b", session.snapshot().inventory().selectedKey());
		}
		var before = session.snapshot();
		session.constrainPointer(new SpatialController.Viewport(1300, 201, -340, -0.5), 330);
		assertEquals(before.radial().pointer(), session.snapshot().radial().pointer(), "width-only changes do not remap Y");
		assertEquals(before.inventory(), session.snapshot().inventory());
	}

	@Test void verticalProjectionPreservesScreenYAndContinuousMouseSelection() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		session.moveGui(0, 0.13 * SHORT_ROW_TRAVEL, 280);
		for (int i = 1; i <= 20; i++) {
			var before = session.snapshot();
			double screenY = before.radial().pointer().y() + before.viewport().centerY() + before.viewport().viewY();
			double viewY = i % 2 == 0 ? 80 : -80;
			session.constrainPointer(new SpatialController.Viewport(1200, 201, -360, viewY), 280 + i * 2);
			var after = session.snapshot();
			assertEquals(screenY, after.radial().pointer().y() + after.viewport().centerY() + viewY, 1e-9);
			assertEquals(before.inventory(), after.inventory(), "projection cannot select or freeze discovery ordering");
			session.moveGui(0, 0.02 * SHORT_ROW_TRAVEL, 281 + i * 2);
			assertEquals(13 + 2 * i, session.snapshot().radial().pointer().y() + 100.5 + viewY, 1e-9);
			assertEquals(i < 19 ? "a" : "b", session.snapshot().inventory().selectedKey());
		}
	}

	@Test void viewportAlignmentPreservesSignedWheelUnlockAndOnlyAdmitsExcess() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		session.scrollRows(1, 280); assertPointer(session, 360, 0);
		session.moveGui(0, 10, 281); session.moveGui(0, -4, 282);
		var before = session.snapshot().inventory();
		session.constrainPointer(new SpatialController.Viewport(100, 101, -510, 0), 290);
		assertEquals(before, session.snapshot().inventory()); assertPointer(session, 460, -0.5);
		session.moveGui(0, 7, 300); assertPointer(session, 460, -0.5);
		// One raw pixel is still owed. Each quarter row now spans 12.5 logical pixels.
		session.moveGui(0, 1 + SHORT_ROW_TRAVEL / 4, 310);
		assertPointer(session, 460, 12);
		assertEquals("b", session.snapshot().inventory().selectedKey());
		session.moveGui(0, SHORT_ROW_TRAVEL / 4, 330);
		assertPointer(session, 460, 24.5);
		assertEquals("c", session.snapshot().inventory().selectedKey());
		assertTrue(current(session).menuId().endsWith(":inventory"));
	}

	@ParameterizedTest @CsvSource({"15, 2", "200, 20"})
	void relayoutPreservesPositionButTheNewRowHeightGovernsFutureMouseTravel(int rowHeight, int travel) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(false, new Content());
		session.moveGui(0, 0.30 * SHORT_ROW_TRAVEL, 280);
		assertPointer(session, 360, -70);
		SpatialSelectorSession.@NotNull Snapshot before = session.snapshot();
		session.updateListGeometry(new SpatialSelectorSession.ListGeometry(1, 180, 40, rowHeight, 60, 85), 281);
		assertEquals(before.radial().pointer(), session.snapshot().radial().pointer());
		assertEquals(before.radial().trail(), session.snapshot().radial().trail());
		assertEquals("a", session.snapshot().inventory().selectedKey());
		// The remaining fifth of a row takes 2 GUI pixels with 15-pixel rows, or 20 at the original screen rate.
		session.moveGui(0, travel, 282);
		assertPointer(session, 360, -50);
		assertEquals("b", session.snapshot().inventory().selectedKey());
		assertEquals(1, session.snapshot().inventoryView().visibleRows());
	}

	@Test void singlePixelViewportRetainsLegalSelectionWithoutDivisionOrRawGlide() {
		var session = openedList(false, new Content());
		session.constrainPointer(new SpatialController.Viewport(40, 1, -360, -0.5), 280);
		session.moveGui(0, Double.MAX_VALUE, 290); assertPointer(session, 360, 0);
		assertEquals("a", session.snapshot().inventory().selectedKey());
		session.scrollRows(1, 300); session.moveGui(0, -Double.MAX_VALUE, 310);
		assertEquals("b", session.snapshot().inventory().selectedKey());
		assertTrue(current(session).menuId().endsWith(":inventory"));
	}

	@Test void mappingWaitsForActualViewportAndThenAlignsTheRetainedKey() {
		var target = target("ordinary", "entity_block", true);
		var port = new Content(); port.next = inventory(target, 1, false, List.of(row("a", 5L), row("b", 3L)));
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		String id = current(session).choices().stream().filter(c -> c.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		enter(session, id, 150);
		var before = session.snapshot().radial().pointer();
		session.moveGui(0, 1000, 280); assertEquals(before, session.snapshot().radial().pointer());
		session.scrollRows(1, 281); assertEquals("b", session.snapshot().inventory().selectedKey());
		session.constrainPointer(new SpatialController.Viewport(1000, 201, -before.x(), 9), 290);
		assertEquals(90.5, session.snapshot().radial().pointer().y(), 1e-9);
		assertTrue(current(session).menuId().endsWith(":inventory"));
	}

	@Test
	void reachableOffAxisPointerSuppressesRawOnlyVerticalTravelWithoutNavigation() {
		for (boolean hover : List.of(false, true)) {
			for (double sign : new double[] {-1, 1}) {
				var session = openedList(hover, new Content());
				String listMenu = current(session).menuId();
				var trail = session.snapshot().radial().trail();
				session.constrainPointer(new SpatialController.Viewport(401, 1, -360, 54.5), 280); // Outside the retrace corridor.
				session.moveGui(sign < 0 ? -180 : 130, 0, 281); // Full Back stroke or a Forward hint only.
				trail = session.snapshot().radial().trail();
				session.moveGui(0, 92, 281); // same timestamp isolates raw selection travel from elapsed dwell
				assertEquals(listMenu, current(session).menuId());
				assertEquals(trail, session.snapshot().radial().trail());
				assertEquals("a", session.snapshot().inventory().selectedKey(), "side-hint and Back-hover suppression remain intact");
				@Nullable SpatialController.DwellWindow window = session.snapshot().radial().dwellWindow();
				if (sign < 0) assertEquals(new SpatialController.DwellWindow(listMenu + ":back", 281,
					session.snapshot().settings().effectiveBackDwellMillis()), window);
				else assertNull(window);
				session.tick(290);
				assertEquals(window, session.snapshot().radial().dwellWindow(), "raw travel and reading the window do not restart dwell");
			}
		}
	}

	@Test
	void frozenSettingsDeadzoneReachesTheRendererReadModel() {
		var session = session(target("ordinary", "block", true), Map.of(), false, new Content());
		session.open(0);
		var snapshot = session.snapshot();

		assertEquals(30.0, snapshot.radial().deadzone(), 1e-12,
			"the renderer reads the frozen nondefault radius the interaction uses");
		assertEquals(snapshot.settings().deadzone(), snapshot.radial().deadzone(), 1e-12);
	}

	@ParameterizedTest
	@CsvSource({"LEFT, false", "RIGHT, false", "LEFT, true", "RIGHT, true"})
	void listExteriorBoundariesUseTheHeldNondefaultSnapshotOnBothNavigationSides(
		InventoryListModel.Side backSide, boolean forward) {
		@NotNull SpatialSelectorSettings live = fullMappingPreferences();
		live.setDeadzone(16); live.setStroke(64); live.setDwellMillis(120);
		live.setGestureAwarenessEnabled(false); live.setHoverMillis(257); live.setContentIntentEnabled(true);
		var held = live.snapshot();
		var session = openedList(held, backSide);
		String listMenu = current(session).menuId();
		double axis = session.snapshot().inventory().axisX();
		double sign = backSide == InventoryListModel.Side.LEFT ? -1 : 1;
		if (forward) sign = -sign;
		// Changes to the live preferences cannot retune this already-open hold.
		live.setDeadzone(32); live.setStroke(85); live.setDwellMillis(89); live.setHoverMillis(89); live.setContentIntentEnabled(false);
		assertEquals(held, session.snapshot().settings());
		assertEquals(16, session.snapshot().radial().deadzone());
		assertEquals(32, live.snapshot().deadzone());
		assertEquals(85, live.snapshot().stroke());

		session.moveGui(sign * 90, 0, 410); // exactly the content-panel edge
		assertEquals(axis + sign * 90, session.snapshot().radial().pointer().x(), 0);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(sign * 16, 0, 411);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused(), "the exact deadzone boundary has no Back focus");
		assertFalse(session.snapshot().inventoryView().mapping().intentFocused());
		session.moveGui(0, SHORT_ROW_TRAVEL / 100, 412);
		assertEquals(-99, session.snapshot().radial().pointer().y(), 0, "Y is admitted at the inclusive deadzone boundary");
		session.moveGui(sign, 0, 413);
		assertEquals(!forward, session.snapshot().inventoryView().backAffordance().focused(), "Back focuses strictly beyond the held deadzone");
		assertEquals(forward, session.snapshot().inventoryView().mapping().intentFocused());
		session.moveGui(0, 10, 414);
		assertEquals(-99, session.snapshot().radial().pointer().y(), 0, "either side suppresses Y beyond the held deadzone");
		session.moveGui(sign * 46, 0, 415); // 63 exterior pixels, one short of stroke
		assertEquals(listMenu, current(session).menuId(), "below the stroke neither side navigates");
		assertNull(session.snapshot().radial().dwellWindow());
		assertNull(session.snapshot().inventoryView().mapping().intentDwell());
		session.moveGui(sign, 0, 416); // exactly 64, with no +1 allowance
		assertEquals(listMenu, current(session).menuId(), "neither side navigates on stroke alone");
		if (forward) {
			assertEquals(sign, session.snapshot().inventoryView().mapping().sideProgress(), 1e-9);
			finishForwardDwell(session, 416);
		} else {
			session.tick(672);
			assertEquals(listMenu, current(session).menuId(), "a live edit cannot shorten the frozen exact dwell");
			session.tick(673); // The held 257 ms starts at stroke completion, not the earlier focus at 413.
		}
		assertTrue(forward ? current(session).menuId().contains(":item:") : current(session).menuId().endsWith(":content"),
			"the exact held Entry or Back dwell wins despite the edited live preferences");
		assertEquals(forward, session.snapshot().inventory().open());
	}

	@ParameterizedTest
	@CsvSource({"1, 240, -1", "1, 240, 1", "1.2, 200, -1", "1.2, 200, 1"})
	void sharedThresholdNativeLandingIsIndependentOfCallbackSplitting(BigDecimal sensitivity, int endpoint, int side) {
		int @Unmodifiable [] batched = {side * endpoint};
		int @Unmodifiable [] splitBeforeEdge = {side, side * 49, side * endpoint};
		int @Unmodifiable [] splitAcrossEdge = {side, side * 149, side * endpoint};
		// List axis 200, panel [152,248]. The 960-to-320 conversion and held sensitivity give 80 GUI pixels.
		double expectedX = 200 + side * 80;
		for (boolean clamped : List.of(false, true)) {
			double viewX = clamped ? (side < 0 ? -280 : -121) : -200;
			for (int @Unmodifiable [] stream : List.of(batched, splitBeforeEdge, splitAcrossEdge)) {
				String description = "viewX=" + viewX + ", native X=" + java.util.Arrays.toString(stream);
				var direct = sharedThresholdNativeList(sensitivity, true, viewX);
				submitNativePositions(primedNativeInput(direct), stream, 411);
				assertEquals(expectedX, direct.snapshot().radial().pointer().x(), SUBPIXEL_TOLERANCE, description);
				assertFalse(direct.snapshot().inventoryView().backAffordance().focused(), description);
				direct.tick(680);
				var row = assertInstanceOf(SelectorIntent.SelectInventory.class, direct.releaseIntent(681), description);
				assertEquals("opaque:a", row.reference());

				var navigation = sharedThresholdNativeList(sensitivity, false, viewX);
				String listMenu = current(navigation).menuId();
				var input = primedNativeInput(navigation);
				submitNativePositions(input, stream, 411);
				assertEquals(listMenu, current(navigation).menuId(), description);
				input.onMove(1, side * (endpoint + 1), 0, ONE_THIRD_WIDE_GUI_FRAME, 416);
				if (side < 0) {
					assertEquals(listMenu, current(navigation).menuId());
					assertTrue(navigation.snapshot().inventoryView().backAffordance().focused(), description);
					navigation.tick(416 + navigation.snapshot().settings().effectiveBackDwellMillis());
					assertTrue(current(navigation).menuId().endsWith(":content"), description);
				} else finishForwardDwell(navigation, 416);
			}
		}
	}

	@ParameterizedTest
	@CsvSource({"1, 120, -1", "1, 120, 1", "1.2, 100, -1", "1.2, 100, 1"})
	void sharedThresholdRawFallbackAlsoKeepsSplitEqualityInactive(BigDecimal sensitivity, int toClamp, int side) {
		// Here the screen edge is 8 pixels inside the panel; none of the new raw stroke moves the pointer.
		double viewX = side < 0 ? -320 : -81;
		int @Unmodifiable [] batched = {side * 96};
		int @Unmodifiable [] split = {side, side * 25, side * 96};
		for (int @Unmodifiable [] stream : List.of(batched, split)) {
			var session = sharedThresholdNativeList(sensitivity, false, viewX);
			String listMenu = current(session).menuId();
			var input = primedNativeInput(session);
			input.onMove(1, side * toClamp, 0, ONE_THIRD_WIDE_GUI_FRAME, 411);
			assertEquals(200 + side * 40, session.snapshot().radial().pointer().x());
			input.prime(0, 0, ONE_THIRD_WIDE_GUI_FRAME);
			submitNativePositions(input, stream, 412);
			assertEquals(listMenu, current(session).menuId(), "96 more native units pay exactly 32 raw exterior pixels");
			assertFalse(session.snapshot().inventoryView().backAffordance().focused());
			assertNull(session.snapshot().inventoryView().mapping().intentDwell());
			assertEquals(200 + side * 40, session.snapshot().radial().pointer().x(), "raw fallback never moves the clamped pointer");
			input.onMove(1, side * 97, 0, ONE_THIRD_WIDE_GUI_FRAME, 416);
			if (side < 0) {
				assertEquals(listMenu, current(session).menuId());
				assertTrue(session.snapshot().inventoryView().backAffordance().focused());
				session.tick(416 + session.snapshot().settings().effectiveBackDwellMillis());
				assertTrue(current(session).menuId().endsWith(":content"));
			} else finishForwardDwell(session, 416);
		}
	}

	private static SpatialSelectorSession<String> sharedThresholdNativeList(BigDecimal sensitivity, boolean hover, double viewX) {
		var geometry = new SpatialSelectorSession.ListGeometry(4, 96, 17, 23, 19, 85);
		var session = openedList(listGestureSettings(sensitivity, 32, 32, hover), InventoryListModel.Side.LEFT, 200, geometry);
		session.constrainPointer(new SpatialController.Viewport(320, 201, viewX, -0.5), 410);
		return session;
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void sharedListThresholdAllowsOrdinaryRowReleaseButTheNextExteriorSampleCanNavigate(boolean forward) {
		var held = listGestureSettings(BigDecimal.ONE, 40, 40, false);
		double sign = forward ? 1 : -1;
		var direct = openedList(held, InventoryListModel.Side.LEFT);
		direct.moveGui(sign * 130, 0, 410); // 90 from the axis to the panel edge, then 40 exterior pixels.
		direct.moveGui(0, SHORT_ROW_TRAVEL, 411);
		assertEquals("b", direct.snapshot().inventory().selectedKey(), "exact equality permits ordinary mouse row selection");
		var selected = assertInstanceOf(SelectorIntent.SelectInventory.class, direct.releaseIntent(412));
		assertEquals("opaque:b", selected.reference());

		var navigation = openedList(held, InventoryListModel.Side.LEFT);
		String listMenu = current(navigation).menuId();
		navigation.moveGui(sign * 125, 0, 410);
		navigation.moveGui(sign * 5, 0, 411);
		navigation.tick(680);
		assertEquals(listMenu, current(navigation).menuId(), "arrival at the shared threshold never navigates");
		assertFalse(navigation.snapshot().inventoryView().backAffordance().focused());
		navigation.moveGui(sign * 0.25, 0, 681);
		if (forward) finishForwardDwell(navigation, 681);
		else {
			assertEquals(listMenu, current(navigation).menuId());
			assertTrue(navigation.snapshot().inventoryView().backAffordance().focused());
			navigation.tick(681 + held.effectiveBackDwellMillis());
		}
		assertTrue(forward ? current(navigation).menuId().contains(":item:") : current(navigation).menuId().endsWith(":content"),
			"strictly beyond equality admits the corresponding dwell");
	}

	@Test
	void panAndResizeAlignListReleaseFocusWithoutInputTravelOrAutomaticSideNavigation() {
		for (boolean hover : List.of(false, true)) {
			var session = openedList(hover, new Content());
			session.scrollRows(1, 280);
			String listMenu = current(session).menuId();
			// C=(100,50), V=(-200,0): x=360 must become x=299 (screen x=199).
			session.constrainPointer(new SpatialController.Viewport(200, 100, -200, 0), 290);
			assertPointer(session, 299, -0.5);
			assertEquals("b", session.snapshot().inventory().selectedKey());
			assertEquals(List.of(session.snapshot().radial().pointer()), session.snapshot().radial().trail());
			assertEquals(listMenu, current(session).menuId());
			assertFalse(session.snapshot().inventoryView().backAffordance().focused(), "unreachable axis follows confinement without inventing Back focus");
			assertNull(session.snapshot().radial().dwellWindow());
			var selected = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(291));
			assertEquals("opaque:b", selected.reference(), "axis correction preserves the selected item without synthetic travel");
		}
	}

	@Test
	void viewportCorrectionNeverFabricatesSideProgressButAFreshRawStrokeStillEntersAnItem() {
		var session = openedList(false, new Content());
		String listMenu = current(session).menuId();
		var trail = session.snapshot().radial().trail();
		// Pan confines the pointer and unreachable gesture axis without navigation.
		session.constrainPointer(new SpatialController.Viewport(200, 100, -541, 0), 280);
		assertPointer(session, 441, -50);
		assertEquals(listMenu, current(session).menuId());
		trail = session.snapshot().radial().trail();
		session.moveGui(-10, 0, 290);
		assertPointer(session, 441, -50, "the pointer is confined at the published screen edge");
		assertEquals(listMenu, current(session).menuId(), "confinement and a small inward sample stay below the hint gate");
		assertEquals(trail, session.snapshot().radial().trail());
		session.moveGui(1, 0, 300);
		assertEquals(listMenu, current(session).menuId(), "the projection's former displacement is never inherited as progress");
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		double axis = session.snapshot().inventory().axisX();
		double rowAnchorY = session.snapshot().inventory().glideBaseY();
		session.moveGui(98, 0, 310); // 8px to the panel edge, then the full 90px exterior stroke
		finishForwardDwell(session, 310);
		var entered = current(session);
		assertEquals(axis + forward * (GEOMETRY.width() / 2.0 + GEOMETRY.childClearance()),
			entered.origin().x(), 1e-9);
		assertEquals(rowAnchorY + GEOMETRY.childClearance(), entered.origin().y(), 1e-9);
		var confined = session.snapshot().viewport().confine(entered.origin());
		assertPointer(session, confined.x(), confined.y());
		assertEquals(1, session.snapshot().radial().trail().size(), "external row rebase seeds exactly one point");
	}

	private static void assertPointer(SpatialSelectorSession<?> session, double x, double y) {
		var pointer = session.snapshot().radial().pointer();
		assertEquals(x, pointer.x(), 1e-9);
		assertEquals(y, pointer.y(), 1e-9);
	}
	private static void assertPointer(SpatialSelectorSession<?> session, double x, double y, String message) {
		var pointer = session.snapshot().radial().pointer();
		assertEquals(x, pointer.x(), 1e-9, message);
		assertEquals(y, pointer.y(), 1e-9, message);
	}

	private static final class Content implements SpatialSelectorSession.ContentPort<String> {
		SpatialSelectorSession.ContentProjection<String> next;
		int reads;
		public SpatialSelectorSession.ContentProjection<String> read(SpatialSelectorSession.CapturedTarget target,
			SpatialSelectorSession.ContentFence fence) { reads++; var value = next; next = null; return value; }
	}
	private static PingType ping(String id) { return PingTypeCatalog.builtIn().findById(id).orElseThrow(); }
	private static SpatialSelectorSession.CapturedTarget target(String id, String type, boolean face) {
		var classification = TargetTypeCatalog.builtIn().findById(type).orElseThrow();
		Target value = switch (classification.kind()) {
			case ENTITY -> new Target.EntityTarget("minecraft:overworld", UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
			case BLOCK -> new Target.BlockTarget("minecraft:overworld", id.hashCode(), 4, 5, "minecraft:chest");
			case LOCATION -> new Target.LocationTarget("minecraft:overworld", 1, 2, 3);
		};
		return new SpatialSelectorSession.CapturedTarget(id, new ResolvedTarget(value, classification),
			face ? Optional.of(BlockFace.NORTH) : Optional.empty(), Optional.of(new WorldVector(1, 2, 3)));
	}
	private static Target.ExternalBlockTarget externalBlock(String locator) {
		return Target.ExternalBlockTarget.candidate("minecraft:overworld", "sable", "minecraft:chest", locator, true);
	}
	private static SpatialSelectorSession.CapturedTarget externalTarget(String id, String locator, Optional<BlockFace> face) {
		var classification = TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow();
		return new SpatialSelectorSession.CapturedTarget(id, new ResolvedTarget(externalBlock(locator), classification),
			face, Optional.of(new WorldVector(1, 2, 3)));
	}
	private static Candidate externalCandidate(int x, Optional<BlockFace> face) {
		var classification = TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow();
		return new Candidate(0, new ResolvedTarget(externalBlock("opaque-locator"), classification), new WorldVector(x, 2, 3), 1,
			Optional.empty(), face, new CaptureEquivalenceKey.ExternalKey("minecraft:overworld", "sable", "opaque-locator", "minecraft:chest"));
	}
	/** These fixtures exercise the screen endpoints, first-row entry and centered window. */
	private static @NotNull SpatialSelectorSettings fullMappingPreferences() {
		@NotNull SpatialSelectorSettings live = new SpatialSelectorSettings();
		live.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		live.setVirtualPointerSensitivity(BigDecimal.ONE);
		live.setInventoryWheelSensitivity(BigDecimal.ONE);
		live.setInventoryWheelAcceleration(BigDecimal.ZERO);
		live.setGestureAwarenessEnabled(false);
		return live;
	}
	private static SpatialSelectorSettings.@NotNull Snapshot settings(boolean hover) {
		return settings(hover, 30, true);
	}
	private static SpatialSelectorSettings.Snapshot doubleSensitivity(boolean hover) {
		return listGestureSettings(BigDecimal.valueOf(2), 30, hover);
	}
	private static SpatialSelectorSettings.Snapshot listGestureSettings(BigDecimal sensitivity, int deadzone, boolean hover) {
		return listGestureSettings(sensitivity, deadzone, 64, hover);
	}
	private static SpatialSelectorSettings.Snapshot listGestureSettings(BigDecimal sensitivity, int deadzone, int stroke, boolean hover) {
		@NotNull SpatialSelectorSettings live = fullMappingPreferences();
		live.setVirtualPointerSensitivity(sensitivity);
		live.setStroke(stroke);
		live.setDeadzone(deadzone);
		live.setDwellMillis(120);
		live.setGestureAwarenessEnabled(false);
		live.setBackGestureAwarenessDisabled(hover);
		live.setHoverMillis(250);
		live.setContentIntentEnabled(true);
		return live.snapshot();
	}

	private static SpatialSelectorSettings.Snapshot backGestureSettings(boolean awareness, boolean exception, int backDwell) {
		return backGestureSettings(awareness, exception, backDwell, BigDecimal.ONE);
	}

	private static SpatialSelectorSettings.Snapshot backGestureSettings(boolean awareness, boolean exception, int backDwell,
		BigDecimal sensitivity) {
		@NotNull SpatialSelectorSettings preferences = fullMappingPreferences();
		preferences.setStroke(64);
		preferences.setDeadzone(24);
		preferences.setDwellMillis(120);
		preferences.setHoverMillis(backDwell);
		preferences.setVirtualPointerSensitivity(sensitivity);
		preferences.setGestureAwarenessEnabled(awareness);
		preferences.setBackGestureAwarenessDisabled(exception);
		preferences.setContentIntentEnabled(true);
		return preferences.snapshot();
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> listAtOffset(SpatialSelectorSettings.@NotNull Snapshot settings,
		InventoryListModel.@NotNull Side side, double y) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(settings, side);
		SpatialController.@NotNull MenuView menu = current(session);
		session.constrainPointer(new SpatialController.Viewport(1201, 201, -menu.origin().x() - 0.5, -menu.origin().y() - 0.5), 401);
		// The panel midpoint is row b, 100 logical pixels below a. Only this setup move is list browsing.
		double rows = 1 + y / 100;
		session.moveGui(0, rows * SHORT_ROW_TRAVEL / settings.virtualPointerSensitivity().doubleValue(), 402);
		assertPointer(session, menu.origin().x(), menu.origin().y() + y);
		return session;
	}

	private static void constrainBackReach(SpatialSelectorSession<?> session, double sign, double reach) {
		var menu = current(session);
		double edge = menu.origin().x() + sign * reach;
		double viewX = (sign < 0 ? -200.5 : 199.5) - edge;
		session.constrainPointer(new SpatialController.Viewport(401, 201, viewX, -menu.origin().y() - 0.5), 403);
	}

	/** Direct and native samples share the same Details (96, -96) and list (240, -96) origins. */
	static @NotNull SpatialSelectorSession<@NotNull String> projectedMappedList(int rows, int height, int deadzone, int viewX) {
		@NotNull SpatialSelectorSettings settings = fullMappingPreferences();
		settings.setStroke(42);
		settings.setDeadzone(deadzone);
		settings.setDwellMillis(120);
		settings.setHoverMillis(250);
		settings.setGestureAwarenessEnabled(true);
		settings.setBackGestureAwarenessDisabled(false);
		settings.setContentIntentEnabled(true);
		SpatialSelectorSession.@NotNull CapturedTarget target = target("ordinary", "entity_block", true);
		@NotNull Content port = new Content();
		port.next = inventory(target, 1, false, IntStream.range(0, rows).mapToObj(i -> row("r" + i, (long) rows - i)).toList());
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(target, Map.of(), settings.snapshot(),
			fence(target), port, new SpatialSelectorSession.ListGeometry(4, 180, 26, 22, 26, 85));
		session.open(0);
		session.constrainPointer(new SpatialController.Viewport(640, height, 0, 0), 0);
		session.moveGui(96, -96, 1);
		session.tick(121);
		session.constrainPointer(new SpatialController.Viewport(640, height, -96, 96), 180);
		session.moveGui(144, 0, 250);
		session.tick(370);
		session.constrainPointer(new SpatialController.Viewport(640, height, viewX, 96), 370);
		assertEquals(new SpatialController.Point(240, -96), current(session).origin());
		assertEquals(InventoryListModel.Side.LEFT, session.snapshot().inventory().direction().back());
		assertEquals("r0", session.snapshot().inventory().selectedKey());
		return session;
	}

	@Test void fasterRowSelectionCannotBendAStraightDiagonalIntoABackTurn() {
		@NotNull SpatialSelectorSession<@NotNull String> session = projectedMappedList(2, 360, 24, -240);
		@NotNull String list = current(session).menuId();
		session.moveGui(-90, 0, 1010); // Left panel edge.
		session.moveGui(-16, 4, 1011); // Inside the deadzone, Y still browses.
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		double browsedY = session.snapshot().radial().pointer().y();
		session.moveGui(-28, 7, 1012); // 44 pixels outside, past the 42-pixel stroke.
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(-8, 2, 1052); // Same 4:1 approach, away from the retrace corridor and before dwell.
		assertEquals(list, current(session).menuId(), "the list's Y speed must not bend the physical stroke");
		assertEquals("r0", session.snapshot().inventory().selectedKey());
		assertPointer(session, 98, browsedY);
		assertEquals(new SpatialController.DwellWindow(list + ":back", 1012, 250), session.snapshot().radial().dwellWindow());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(1053));
	}

	@Test void tinyWithdrawalFromBackRestoresRowReleaseInsteadOfTurning() {
		@NotNull SpatialSelectorSession<@NotNull String> session = projectedMappedList(3, 360, 40, -240);
		@NotNull String list = current(session).menuId();
		session.moveGui(-132, 0, 1010); // 90 to the panel edge and 42 to the Back stroke.
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(2, 1, 1050); // Back at the inclusive deadzone. The physical diagonal is only just over two pixels.
		assertEquals(list, current(session).menuId());
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		assertNull(session.snapshot().radial().dwellWindow());
		assertEquals("opaque:r0", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(1051)).reference());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void aFullRowHeightFromTheTranslatedTopReleasesTheLowerRowAtTheTie(boolean nativeInput) {
		@NotNull SpatialSelectorSession<@NotNull String> session = projectedMappedList(12, 360, 24, -240);
		if (nativeInput) {
			NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1280, 720, 640, 360, true, false);
			@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
			input.open();
			input.prime(0, 0, frame);
			assertTrue(input.onMove(7, 0, 44, frame, 380));
		} else session.moveGui(0, 22, 380);
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		assertAll("one row height lands at 1.5 even with eleven intervals across 359 pixels",
			() -> assertEquals(1.5, hit.inventoryView().mapping().center()),
			() -> assertEquals("r2", hit.inventory().selectedKey()),
			() -> assertEquals("opaque:r2", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(381)).reference()));
	}

	@ParameterizedTest
	@CsvSource({"LEFT, false", "LEFT, true", "RIGHT, false", "RIGHT, true"})
	void clippedMixedNativeStrokeDoesNotEnterTheRetraceCorridorByFinishingItsUnreachableY(
		InventoryListModel.Side side, boolean split) {
		double sign = side == InventoryListModel.Side.LEFT ? -1 : 1;
		var session = listAtOffset(backGestureSettings(true, false, 257), side, -55);
		constrainBackReach(session, sign, 159); // 90px to the panel edge, 69px of reachable exterior travel.
		String listId = current(session).menuId();
		var before = session.snapshot().radial().pointer();
		var nativeFrame = new NativeSelectorInput.Frame(1, 1200, 500, 1200, 500, true, false);
		var input = new NativeSelectorInput(session);
		input.open();
		input.prime(0, 0, nativeFrame);
		if (split) input.onMove(1, sign * 160, 27.5, nativeFrame, 410);
		input.onMove(1, sign * 320, 55, nativeFrame, 410);
		assertEquals(listId, current(session).menuId(), "at the X clamp the mixed segment's Y is still about 28px above the corridor");
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertPointer(session, before.x() + sign * 159, before.y());

		input.onMove(1, sign * 320, 65, nativeFrame, 450);
		assertTrue(current(session).menuId().endsWith(":content"), "a separate reachable vertical segment still completes a true turn");
		assertPointer(session, before.x() + sign * 159, before.y());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void aClippedContinuationOfTheSameMixedStrokeCannotManufactureATurn(boolean mirror) {
		var side = mirror ? InventoryListModel.Side.RIGHT : InventoryListModel.Side.LEFT;
		double sign = mirror ? 1 : -1;
		var session = listAtOffset(backGestureSettings(true, false, 257), side, -90);
		constrainBackReach(session, sign, 155); // 65px outside the panel, sufficient for a real turn.
		String listId = current(session).menuId();
		var before = session.snapshot().radial().pointer();
		session.moveGui(sign * 155, 20, 410);
		session.moveGui(sign * 77.5, 10, 450);
		assertEquals(listId, current(session).menuId(), "the same continuing slope cannot be interpreted as vertical because X hit the clamp");
		assertPointer(session, before.x() + sign * 155, before.y());
		session.moveGui(0, 10, 451);
		assertTrue(current(session).menuId().endsWith(":content"), "zero requested X leaves genuine vertical direction evidence at the clamp");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void leavingBackAndChangingRowsCannotUseThePriorApproachBearing(boolean mirror) {
		var side = mirror ? InventoryListModel.Side.RIGHT : InventoryListModel.Side.LEFT;
		double sign = mirror ? 1 : -1;
		var session = listAtOffset(backGestureSettings(true, false, 257), side, -55);
		String listId = current(session).menuId();
		assertEquals("a", session.snapshot().inventory().selectedKey());
		session.moveGui(sign * 115, 0, 410);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(-sign * 15, 0, 420);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(0, 1.1 * SHORT_ROW_TRAVEL, 430); // From 55 above the midpoint to 55 below, not the clamp.
		assertEquals(current(session).origin().y() + 55, session.snapshot().radial().pointer().y(), 1e-9);
		assertEquals("c", session.snapshot().inventory().selectedKey());
		session.moveGui(sign * 54, 0, 440);
		session.moveGui(sign * 8, 0, 480);
		assertEquals(listId, current(session).menuId(), "the new approach at the later row is horizontal, not a turn from the old row");
		assertEquals("c", session.snapshot().inventory().selectedKey());
		session.moveGui(0, 10, 481);
		assertTrue(current(session).menuId().endsWith(":content"), "the new row can still host a real turn");
	}

	@ParameterizedTest
	@CsvSource({"LEFT, false, 10", "LEFT, true, 10", "RIGHT, false, 10", "RIGHT, true, 10", "LEFT, true, 7", "RIGHT, true, 7"})
	void turnStartsAtTheCurrentPhysicalTipAfterBatchedOrSplitStraightApproach(InventoryListModel.Side side, boolean split, int outbound) {
		double sign = side == InventoryListModel.Side.LEFT ? -1 : 1;
		var session = listAtOffset(backGestureSettings(true, false, 257), side, -55);
		String listId = current(session).menuId();
		session.moveGui(sign * (split ? 154 : 174), 0, 410);
		if (split) session.moveGui(sign * 20, 0, 450);
		assertEquals(listId, current(session).menuId(), "neither straight approach triggers Back");
		session.moveGui(0, outbound, 451);
		if (outbound == 7) assertEquals(listId, current(session).menuId(), "a short perpendicular segment still cannot pay the minimum");
		else assertTrue(current(session).menuId().endsWith(":content"), "the previous 20px straight sample cannot dilute a perpendicular turn");
	}

	@Test void aPartialPhysicalReversalKeepsOnlyTheNetContinuousRetraceProjection() {
		var session = listAtOffset(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT, 0);
		String listId = current(session).menuId();
		session.moveGui(-115, 0, 410); // 25px exterior; just focused.
		session.moveGui(15, 0, 420); // 10px exterior, unfocused, but the panel edge has not been crossed again.
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(-57, 0, 430);
		assertEquals(listId, current(session).menuId(), "67 net exterior pixels are short, even though gross travel exceeds the gate");
		session.moveGui(-2, 0, 431);
		assertTrue(current(session).menuId().endsWith(":content"), "dropping focus did not erase the real residual retrace projection");
	}

	@ParameterizedTest @ValueSource(ints = {0, 40})
	void turningIntoTheListPreservesTheRealDetailsThawEvenOnAnOffAxisLanding(int down) {
		var target = target("ordinary", "entity_block", true);
		var port = new Content();
		port.next = inventory(target, 1, false, List.of(row("a", 50L)));
		@NotNull SpatialSelectorSettings settings = fullMappingPreferences();
		settings.setStroke(40);
		settings.setDeadzone(10);
		settings.setDwellMillis(120);
		settings.setVirtualPointerSensitivity(BigDecimal.ONE);
		settings.setGestureAwarenessEnabled(true);
		settings.setBackGestureAwarenessDisabled(false);
		var session = new SpatialSelectorSession<>(target, Map.of(), settings.snapshot(), fence(target), port, GEOMETRY);
		session.open(0);
		session.moveGui(60, -60, 10);
		session.moveGui(0, 20, 100);
		@Nullable var ice = session.snapshot().radial().backFreeze();
		assertNotNull(ice, "the turn landed on Details Back");
		session.moveGui(90, -20, 200);
		@Nullable var thaw = session.snapshot().radial().backThaw();
		assertNotNull(thaw);
		assertSame(ice, thaw.freeze());

		session.moveGui(-40, down, 240);
		var opened = session.snapshot();
		assertTrue(opened.inventory().open());
		assertNull(opened.radial().backFreeze());
		assertSame(thaw, opened.radial().backThaw(), "the list turn must not swallow a pending Details shatter");
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void turningIntoTheListLeavesBothOffAxisDwellAndShortRetraceUnprotected(boolean inCorridor) {
		var target = target("ordinary", "entity_block", true);
		var port = new Content();
		port.next = inventory(target, 1, false, List.of(row("a", 50L)));
		var session = new SpatialSelectorSession<>(target, Map.of(), backGestureSettings(true, false, 257), fence(target), port, GEOMETRY);
		session.open(0);
		enter(session, "content", 10);
		session.moveGui(90, 0, 150);
		session.moveGui(-40, 40, 190); // Turn into the list with the endpoint 45 degrees off the parent bearing.
		assertTrue(session.snapshot().inventory().open(), "the turn opened the list before the entry dwell");
		var origin = current(session).origin();
		session.constrainPointer(new SpatialController.Viewport(1201, 201, -origin.x() - 0.5, -origin.y() - 0.5), 191);
		if (inCorridor) session.moveGui(0, 100, 192); // From the first row's screen top to the panel midpoint.
		session.moveGui(-145, 0, 200); // 55 exterior pixels can retrace to this nearby parent, short of the 64-pixel stroke.
		if (!inCorridor) {
			assertTrue(session.snapshot().inventoryView().backAffordance().focused());
			assertNull(session.snapshot().radial().backFreeze());
			session.moveGui(-10, 0, 210);
			assertNotNull(session.snapshot().radial().dwellWindow());
			session.tick(467);
		}
		assertTrue(current(session).menuId().endsWith(":content"));
		assertNull(session.snapshot().radial().backThaw(), "switching to the list cannot create an ice departure");
	}

	@ParameterizedTest
	@CsvSource({"false, false, LEFT", "false, true, RIGHT", "true, true, LEFT", "true, false, LEFT", "true, false, RIGHT"})
	void onlyGlobalAwarenessWithoutTheExceptionAdmitsTrueRetraceAndTurn(boolean global, boolean exception,
		InventoryListModel.Side side) {
		var settings = backGestureSettings(global, exception, 257);
		double sign = side == InventoryListModel.Side.LEFT ? -1 : 1;
		boolean returnsEarly = global && !exception;

		var retrace = listAtOffset(settings, side, 0);
		String listId = current(retrace).menuId();
		retrace.moveGui(sign * 145, 0, 410); // panel half-width 90, then 55 outward pixels.
		assertEquals(listId, current(retrace).menuId(), "the retained parent is sufficiently far away to require more than 55 pixels");
		retrace.moveGui(sign * 15, 0, 420);
		assertEquals(returnsEarly, current(retrace).menuId().endsWith(":content"), "the centred outward sample crossed the retrace gate");
		if (returnsEarly) assertEquals(retrace.snapshot().radial().pointer(), current(retrace).origin());

		var turn = listAtOffset(settings, side, -55);
		turn.moveGui(sign * 154, 0, 410); // full real side stroke, well outside the retrace corridor.
		var pointer = turn.snapshot().radial().pointer();
		var trail = turn.snapshot().radial().trail();
		@Nullable String selected = turn.snapshot().inventory().selectedKey();
		turn.moveGui(sign, 0, 446);
		assertEquals(listId, current(turn).menuId(), "a straight off-lane stroke is not a turn or retrace");
		turn.moveGui(0, 4, 450);
		assertEquals(listId, current(turn).menuId(), "an undersized outbound segment does not return");
		turn.moveGui(0, 6, 451);
		assertEquals(returnsEarly, current(turn).menuId().endsWith(":content"), "the split, reachable outward turn crosses its own gate");
		assertPointer(turn, pointer.x() + sign, pointer.y());
		if (returnsEarly) assertEquals(turn.snapshot().radial().pointer(), current(turn).origin());
		else {
			assertEquals(trail, turn.snapshot().radial().trail());
			assertEquals(selected, turn.snapshot().inventory().selectedKey());
		}
	}

	@ParameterizedTest
	@CsvSource({"false, false", "false, true", "true, false", "true, true"})
	void listBackDwellRestartsOnlyAfterWithdrawingBelowTheStroke(boolean global, boolean exception) {
		var settings = backGestureSettings(global, exception, SpatialSelectorSettings.FOLLOW_ENTRY_DWELL_MILLIS);
		var session = listAtOffset(settings, InventoryListModel.Side.LEFT, -55);
		String listId = current(session).menuId();
		session.moveGui(-115, 0, 410); // 25 exterior pixels: focused but short of the 64-pixel stroke.
		session.tick(530);
		assertEquals(listId + ":back", session.snapshot().radial().focusId());
		assertNull(session.snapshot().radial().dwellWindow());
		session.moveGui(-39, 0, 540);
		assertEquals(new SpatialController.DwellWindow(listId + ":back", 540, 120), session.snapshot().radial().dwellWindow());
		session.moveGui(1, 0, 560);
		assertNull(session.snapshot().radial().dwellWindow(), "withdrawing one pixel clears the running timer");
		session.tick(660);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(-1, 0, 670);
		session.moveGui(-4, 1, 710);
		session.moveGui(-3, 1, 760);
		session.tick(789);
		assertEquals(listId, current(session).menuId());
		session.moveGui(-1, 0, 790);
		assertTrue(current(session).menuId().endsWith(":content"), "movement above the stroke does not postpone the new dwell");
	}

	@ParameterizedTest
	@CsvSource({"63, 450, -6, 12", "64, 444, 0, 12", "64, 450, -12, 3"})
	void listBackTurnRejectsShortApproachEarlySampleAndShallowOutbound(int approach, long sampleAt, double dx, double dy) {
		var session = listAtOffset(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT, -55);
		String listId = current(session).menuId();
		session.moveGui(-90 - approach, 0, 410);
		session.moveGui(dx, dy, sampleAt);
		assertEquals(listId, current(session).menuId());
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void effectiveBackEdgeRelayoutInvalidatesThePhysicalCornerButDoesNotResetBackDwell(boolean changed) {
		var session = listAtOffset(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT, -55);
		String listId = current(session).menuId();
		session.moveGui(-154, 0, 410);
		session.moveGui(0, 5, 450);
		session.updateListGeometry(new SpatialSelectorSession.ListGeometry(2, changed ? 200 : 180, 30, 24, 20, 90), 451);
		assertEquals(new SpatialController.DwellWindow(listId + ":back", 410, 257), session.snapshot().radial().dwellWindow());
		session.moveGui(0, 5, 452);
		assertEquals(changed, session.snapshot().inventory().open(), "only an effective Back geometry change clears the candidate");
	}

	@ParameterizedTest
	@CsvSource({"60, true", "97, false"})
	void frozenTurnYUsesScaledReachableTravelWithoutMovingTheCrosshair(double y, boolean canTurn) {
		var session = listAtOffset(backGestureSettings(true, false, 257, BigDecimal.valueOf(2)), InventoryListModel.Side.LEFT, y);
		session.moveGui(-77, 0, 410); // held 2x pays the full 154 GUI pixels, including the 64-pixel approach.
		var pointer = session.snapshot().radial().pointer();
		session.moveGui(0, 5, 450);
		assertEquals(canTurn, current(session).menuId().endsWith(":content"), "five raw pixels become ten or the three reachable pixels");
		assertEquals(pointer, session.snapshot().radial().pointer());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void actualListPointerAlignmentClearsTheCornerButAnUnchangedProjectionDoesNot(boolean changed) {
		var session = listAtOffset(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT, -55);
		var menu = current(session);
		session.moveGui(-154, 0, 410);
		session.moveGui(0, 5, 450);
		session.constrainPointer(new SpatialController.Viewport(1201, 201, -menu.origin().x() - 0.5, changed ? 4.5 : -0.5), 451);
		assertEquals(new SpatialController.DwellWindow(menu.menuId() + ":back", 410, 257), session.snapshot().radial().dwellWindow());
		session.moveGui(0, 5, 452);
		assertEquals(changed, session.snapshot().inventory().open());
	}

	@Test void oneSampleCrossingFromBackIntoForwardStartsAFreshDwellInsteadOfTurningBack() {
		var session = listAtOffset(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT, -55);
		@Nullable String key = session.snapshot().inventory().selectedKey();
		session.moveGui(-154, 0, 410);
		session.moveGui(310, 0, 450);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		finishForwardDwell(session, 450);
		assertEquals(key, session.snapshot().inventoryView().retainedRowKey());
		assertNull(session.snapshot().radial().dwellWindow(), "the old list Back deadline is not attached to the row submenu");
	}

	@ParameterizedTest
	@CsvSource({"LEFT,1,90", "RIGHT,-1,90", "LEFT,1,60", "RIGHT,-1,60"})
	void disabledForwardDiscardsOvershootWithoutFreezingMappedYOrWheelUnlock(
		InventoryListModel.@NotNull Side back, int forward, int reach) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(settings(false, 30, false), back);
		double axis = session.snapshot().inventory().axisX();
		if (reach < 90) session.constrainPointer(new SpatialController.Viewport(121, 201, -axis - 0.5, -0.5), 405);
		double stop = axis + forward * reach;
		session.moveGui(forward * 1000, 0.75 * SHORT_ROW_TRAVEL, 410);
		assertPointer(session, stop, -25, "the same diagonal sample must still select vertically");
		assertEquals("b", session.snapshot().inventory().selectedKey());
		session.tick(530);
		@NotNull SpatialInventoryView view = session.snapshot().inventoryView();
		assertFalse(view.forwardAvailable());
		assertEquals(forward * reach / 90.0, view.mapping().panelPosition(), 1e-9);
		assertEquals(0, view.mapping().sideProgress());
		assertFalse(view.mapping().intentFocused());
		assertNull(view.mapping().intentDwell());
		session.scrollRows(0.25, 540);
		session.moveGui(0, -13, 550);
		assertPointer(session, stop, 0, "the ordinary wheel lock is still enforced");
		session.moveGui(0, -1 - 0.51 * SHORT_ROW_TRAVEL, 560); // Pay the last raw pixel, then cross the tie by 0.01 row.
		assertPointer(session, stop, -51);
		session.moveGui(-forward, 0, 570);
		assertPointer(session, stop - forward, -51, "the first reverse pixel has no overshoot debt");
		assertEquals("opaque:a", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(571)).reference());
	}

	@ParameterizedTest @CsvSource({"LEFT,1", "RIGHT,-1"})
	void gestureAwareForwardCanDwellAtAnUnreachablePanelEdgeAndLandsAtChildCenter(
		InventoryListModel.@NotNull Side back, int forward) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(backGestureSettings(true, false, 257), back);
		SpatialController.@NotNull Point list = current(session).origin();
		session.constrainPointer(new SpatialController.Viewport(121, 201, -list.x() - 0.5, -list.y() - 0.5), 405);
		session.moveGui(forward * 123, 0, 410); // 60 to the screen edge and 63 raw exterior pixels.
		assertNull(session.snapshot().inventoryView().mapping().intentDwell());
		session.moveGui(forward, 0, 411);
		assertPointer(session, list.x() + forward * 60, list.y() - 100);
		finishForwardDwell(session, 411);
		assertEquals(list, current(session).parentOrigin(), "even the first row uses the fixed central frame");
		assertEquals(current(session).origin(), session.snapshot().radial().pointer(), "the old screen edge cannot clip the new landing");
		assertNull(current(session).focusId());
	}

	@ParameterizedTest @CsvSource({"LEFT,1,0", "RIGHT,-1,0", "LEFT,1,9", "RIGHT,-1,9"})
	void realForwardTurnCarriesTheWholeSplitOutboundVectorButNoneOfTheApproach(
		InventoryListModel.@NotNull Side back, int forward, int dx) {
		// The Back-only exception must not disable Forward turns.
		@NotNull SpatialSelectorSession<@NotNull String> session = listAtOffset(backGestureSettings(true, true, 257), back, -55);
		SpatialController.@NotNull Point list = current(session).origin();
		session.moveGui(forward * 154, 0, 410);
		assertFalse(session.isItemActive());
		session.moveGui(forward * dx / 2.0, 4, 445); // 35 ms, but not yet eight pixels.
		assertFalse(session.isItemActive());
		session.moveGui(forward * dx / 2.0, 4, 446); // 8 vertically, or a turn just over 40 degrees.
		assertTrue(session.isItemActive());
		assertEquals("a", session.snapshot().inventoryView().retainedRowKey());
		assertEquals(list, current(session).parentOrigin());
		SpatialController.@NotNull Point child = current(session).origin();
		assertPointer(session, child.x() + forward * dx, child.y() + 8);
	}

	@Test void forwardTurnCanReleaseTheChildAnnotationWithoutASecondMouseCallback() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT);
		session.constrainPointer(new SpatialController.Viewport(1200, 401, -360, -0.5), 405);
		session.moveGui(154, 0, 410);
		session.moveGui(0, 40, 445); // 35 ms exactly. Down is Request between Attention and the upper-left Back.
		assertTrue(session.isItemActive());
		assertEquals(current(session).menuId() + ":request", current(session).focusId());
		SelectorIntent.@NotNull SelectInventory<@NotNull ?> intent = assertInstanceOf(SelectorIntent.SelectInventory.class,
			session.releaseIntent(446));
		assertEquals("opaque:a", intent.reference());
		assertEquals("request", intent.itemType().id());
		assertEquals("attention", intent.mainType().id());
	}

	@ParameterizedTest
	@CsvSource({"true,63,445,0,8", "true,64,444,0,8", "true,64,445,0,7", "true,64,445,10,8", "false,64,445,0,8"})
	void forwardShortcutNeedsPriorStrokeTimeLengthAngleAndAwareness(boolean gestures, int approach, long at, int dx, int dy) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(backGestureSettings(gestures, false, 257), InventoryListModel.Side.LEFT);
		session.moveGui(90 + approach, 0, 410);
		session.moveGui(dx, dy, at); // (10, 8) has sufficient length but turns only about 39 degrees.
		assertTrue(current(session).menuId().endsWith(":inventory"));
		assertEquals("opaque:a", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(at + 1)).reference());
	}

	@Test void horizontalReversalCannotShortcutForwardAndASecondApproachNeedsItsOwnDwell() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT);
		session.moveGui(154, 0, 410);
		session.moveGui(10, 0, 450);
		assertFalse(session.isItemActive(), "continuing past the stroke is not a turn");
		session.moveGui(-164, 0, 490);
		assertTrue(current(session).menuId().endsWith(":inventory"), "a purely horizontal reversal is not a 180 degree shortcut");
		assertFalse(session.snapshot().inventoryView().mapping().intentFocused());
		assertNull(session.snapshot().inventoryView().mapping().intentDwell());
		session.moveGui(154, 0, 510);
		session.tick(570); // Past either possible deadline from the first approach.
		finishForwardDwell(session, 510);
	}

	@ParameterizedTest @CsvSource({"0.25,a", "1,b"})
	void sideWheelRestartsDwellEvenWithinARowButAQuantityUpdateDoesNot(double rows, @NotNull String key) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT);
		session.moveGui(154, 0, 410);
		assertNotNull(session.snapshot().inventoryView().mapping().intentDwell());
		session.scrollRows(rows, 500);
		assertEquals(key, session.snapshot().inventory().selectedKey());
		assertPointer(session, 514, -100 + rows * 100);
		session.tick(530);
		assertFalse(session.isItemActive(), "the previous position cannot pay the new dwell");
		assertTrue(session.updateContent(inventory(target("ordinary", "entity_block", true), 2, false, List.of(row(key, 42L))), 550));
		finishForwardDwell(session, 500);
		assertEquals(key, session.snapshot().inventoryView().retainedRowKey());
	}

	@Test void losingTheSelectedLanesGrantClearsBothForwardDwellAndTurnEvenIfTheKeySurvives() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openedList(backGestureSettings(true, false, 257), InventoryListModel.Side.LEFT);
		SpatialSelectorSession.@NotNull CapturedTarget target = target("ordinary", "entity_block", true);
		session.moveGui(154, 0, 410);
		session.moveGui(0, 4, 450);
		assertNotNull(session.snapshot().inventoryView().mapping().intentDwell());
		// A sibling lane keeps Details > Inventory available, but ITEM temporarily allows no annotation.
		@NotNull @Unmodifiable List<@NotNull PingType> types = List.of(ping("attention"));
		SpatialSelectorSession.@NotNull InventoryPreview<@NotNull String> denied = new SpatialSelectorSession.InventoryPreview<>(
			"inventory", Status.UPDATING, List.of(), types, ping("attention"), List.of(
				new SpatialSelectorSession.InventoryGroup(InventoryResourceKind.ITEM, "item", Status.READY, List.of(), null, false),
				new SpatialSelectorSession.InventoryGroup(InventoryResourceKind.FLUID, "fluid", Status.READY, types, ping("attention"), false)));
		assertTrue(session.updateContent(new SpatialSelectorSession.ContentProjection<>(fence(target), 2, false, Status.READY, List.of(), denied), 460));
		assertEquals("a", session.snapshot().inventory().selectedKey());
		assertFalse(session.snapshot().inventoryView().forwardAvailable());
		assertNull(session.snapshot().inventoryView().mapping().intentDwell());
		assertTrue(session.updateContent(inventory(target, 3, false, List.of(row("a", 50L))), 470));
		assertTrue(session.snapshot().inventoryView().forwardAvailable());
		session.moveGui(0, 4, 510);
		assertFalse(session.isItemActive(), "the first half of the turn belonged to the revoked grant");
		session.tick(530);
		assertTrue(current(session).menuId().endsWith(":inventory"), "the old deadline cannot revive");
		session.moveGui(-154, 0, 540);
		session.moveGui(154, 0, 550);
		finishForwardDwell(session, 550);
	}

	/** Keep the historical release and dwell variants independent of the live defaults. */
	private static SpatialSelectorSettings.@NotNull Snapshot settings(boolean hover, int deadzone, boolean contentIntent) {
		@NotNull SpatialSelectorSettings live = fullMappingPreferences();
		live.setStroke(90);
		live.setDeadzone(deadzone);
		live.setDwellMillis(120);
		live.setBackGestureAwarenessDisabled(hover);
		live.setHoverMillis(hover ? 250 : 120);
		live.setShowTrail(true);
		live.setReduceMotion(false);
		live.setContentIntentEnabled(contentIntent);
		return live.snapshot();
	}
	private static SpatialSelectorSession.ContentFence fence(SpatialSelectorSession.CapturedTarget target) {
		return new SpatialSelectorSession.ContentFence(31, 42, 53, target.candidateId());
	}
	private static SpatialSelectorSession<String> session(SpatialSelectorSession.CapturedTarget target,
		Map<String, SpatialSelectorSession.CapturedTarget> precise, boolean hover, Content port) {
		return new SpatialSelectorSession<>(target, precise, settings(hover), fence(target), port, GEOMETRY);
	}
	private static SpatialSelectorSession<String> session(SpatialSelectorSession.CapturedTarget target,
		Map<String, SpatialSelectorSession.CapturedTarget> precise, boolean hover, Content port, int deadzone) {
		return new SpatialSelectorSession<>(target, precise, settings(hover, deadzone, true), fence(target), port, GEOMETRY);
	}
	/** Explicit content-intent OFF with an enabled Back-hover variant when requested. */
	private static SpatialSelectorSession<String> sessionOff(SpatialSelectorSession.CapturedTarget target, boolean hover, Content port) {
		return new SpatialSelectorSession<>(target, Map.of(), settings(hover, 30, false), fence(target), port, GEOMETRY);
	}
	private static SpatialController.MenuView current(SpatialSelectorSession<?> session) {
		return session.snapshot().radial().menus().getLast();
	}
	private static void moveTo(SpatialSelectorSession<?> session, SpatialController.Point origin, double bearing, double distance, long now) {
		double radians = Math.toRadians(bearing);
		moveToPoint(session, origin.x() + Math.sin(radians) * distance, origin.y() - Math.cos(radians) * distance, now);
	}
	/** Radial fixture navigation targets a point; assertions feed independent raw samples. */
	private static void moveToPoint(SpatialSelectorSession<?> session, double x, double y, long now) {
		var snapshot = session.snapshot();
		var pointer = snapshot.radial().pointer();
		double sensitivity = snapshot.settings().virtualPointerSensitivity().doubleValue();
		session.moveGui((x - pointer.x()) / sensitivity, (y - pointer.y()) / sensitivity, now);
	}
	private static void focus(SpatialSelectorSession<?> session, String choiceId, long now) {
		var menu = current(session);
		var choice = menu.choices().stream().filter(value -> value.id().equals(choiceId)).findFirst().orElseThrow();
		moveTo(session, menu.origin(), choice.startDegrees() + choice.spanDegrees() / 2,
			session.snapshot().settings().stroke() * 2.0, now);
	}
	private static void enter(SpatialSelectorSession<?> session, String choiceId, long now) {
		int before = session.snapshot().radial().menus().size();
		focus(session, choiceId, now);
		session.tick(now + session.snapshot().settings().dwellMillis());
		assertEquals(before + 1, session.snapshot().radial().menus().size());
	}
	/** Full Mapping: the stroke starts Entry Dwell, not the separately configured Back hover. */
	private static void finishForwardDwell(@NotNull SpatialSelectorSession<@NotNull String> session, long reachedAt) {
		assertTrue(current(session).menuId().endsWith(":inventory"), "reaching Forward must not push the row menu");
		SpatialInventoryView.@NotNull Mapping mapping = session.snapshot().inventoryView().mapping();
		assertTrue(mapping.intentFocused());
		SpatialController.@Nullable DwellWindow dwell = mapping.intentDwell();
		assertNotNull(dwell);
		long duration = session.snapshot().settings().dwellMillis();
		assertEquals(reachedAt, dwell.startMillis());
		assertEquals(duration, dwell.durationMillis());
		session.tick(reachedAt + duration - 1);
		assertTrue(current(session).menuId().endsWith(":inventory"));
		session.tick(reachedAt + duration);
		assertTrue(session.isItemActive(), "a stationary pointer enters at the held Entry Dwell deadline");
	}
	private static SpatialSelectorSession.InventoryRow<String> row(String key, Long count) {
		return new SpatialSelectorSession.InventoryRow<>(key, "label " + key, count, "minecraft:stone", Status.READY, "opaque:" + key);
	}
	private static @Unmodifiable List<String> siteMessages(DiagnosticLogCapture logs, String site) {
		return logs.events().stream().map(event -> event.getMessage().getFormattedMessage())
			.filter(message -> message.contains("site=" + site)).toList();
	}
	private static SpatialSelectorSession.InventoryRow<String> diagnosticRow(String key, @Nullable Long count,
		@Nullable String itemId, Status quality, String label, @Nullable String displayJson) {
		return new SpatialSelectorSession.InventoryRow<>(InventoryResourceKind.ITEM, key, label, count, itemId,
			displayJson, quality, "opaque:" + key);
	}
	private static SpatialSelectorSession.ContentProjection<String> inventoryProjection(
		SpatialSelectorSession.CapturedTarget target, long revision, Status status, boolean reset,
		List<SpatialSelectorSession.InventoryRow<String>> rows) {
		@Unmodifiable List<PingType> types = List.of(ping("attention"));
		return new SpatialSelectorSession.ContentProjection<>(fence(target), revision, false, Status.UPDATING, List.of(),
			new SpatialSelectorSession.InventoryPreview<>("inventory", status, rows, types, ping("attention"),
				List.of(new SpatialSelectorSession.InventoryGroup(InventoryResourceKind.ITEM,
					"pingforit.inventory.group.item", status, types, ping("attention"), reset))));
	}
	private static SpatialSelectorSession<String> listSession(SpatialSelectorSession.CapturedTarget target, Content port) {
		var session = session(target, Map.of(), false, port);
		session.open(0);
		enter(session, "content", 10);
		String id = current(session).choices().stream().filter(choice -> choice.id().endsWith(":inventory"))
			.findFirst().orElseThrow().id();
		enter(session, id, 150);
		session.constrainPointer(new SpatialController.Viewport(1200, 201, -360, -0.5), 271);
		return session;
	}
	private static SpatialSelectorSession.ContentProjection<String> inventory(SpatialSelectorSession.CapturedTarget target,
		long revision, boolean reset, List<SpatialSelectorSession.InventoryRow<String>> rows) {
		return new SpatialSelectorSession.ContentProjection<>(fence(target), revision, reset, Status.UPDATING, List.of(),
			new SpatialSelectorSession.InventoryPreview<>("inventory", Status.UPDATING, rows,
				List.of(ping("attention"), ping("request")), ping("attention")));
	}
	private static SpatialSelectorSession.ContentProjection<String> inventory(SpatialSelectorSession.CapturedTarget target,
		long revision, Status status, boolean allowedTypes) {
		List<PingType> types = allowedTypes ? List.of(ping("attention")) : List.of();
		return new SpatialSelectorSession.ContentProjection<>(fence(target), revision, false, Status.READY, List.of(),
			new SpatialSelectorSession.InventoryPreview<>("inventory", status, List.of(row("a", 5L)),
				types, allowedTypes ? ping("attention") : null));
	}
	private static SpatialSelectorSession<String> openedList(boolean hover, Content port) {
		var target = target("ordinary", "entity_block", true);
		port.next = inventory(target, 1, false, List.of(row("a", 50L), row("b", 30L), row("c", 10L)));
		var session = session(target, Map.of(), hover, port);
		session.open(0);
		enter(session, "content", 10);
		String id = current(session).choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		// Keep these list-input fixtures at their explicit (360, 0) axis;
		// entering Content diagonally must not change their viewport preconditions.
		var pointer = session.snapshot().radial().pointer();
		session.moveGui(360 - pointer.x(), -pointer.y(), 150);
		assertEquals(id, session.snapshot().radial().focusId());
		session.tick(150 + session.snapshot().settings().dwellMillis());
		assertTrue(session.snapshot().inventory().open());
		session.constrainPointer(new SpatialController.Viewport(1200, 201, -360, -0.5), 271);
		return session;
	}
	private static SpatialSelectorSession<String> openedList(boolean hover, InventoryListModel.Side backSide) {
		if (backSide == InventoryListModel.Side.LEFT) return openedList(hover, new Content());
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		port.next = inventory(target, 1, false, List.of(row("a", 50L), row("b", 30L), row("c", 10L)));
		var session = session(target, Map.of(), hover, port);
		session.open(0); enter(session, "content", 10);
		String id = current(session).choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		// With only inventory and Back, the right-preferring inventory half-circle
		// still includes 350 degrees: a real reachable left-side entry.
		moveTo(session, current(session).origin(), 350, session.snapshot().settings().stroke() * 2.0, 150);
		assertEquals(id, session.snapshot().radial().focusId());
		session.tick(150 + session.snapshot().settings().dwellMillis());
		assertEquals(backSide, session.snapshot().inventory().direction().back());
		var origin = current(session).origin();
		session.constrainPointer(new SpatialController.Viewport(1200, 201, -origin.x(), -0.5), 271);
		return session;
	}

	private static SpatialSelectorSession<String> openedList(SpatialSelectorSettings.Snapshot held, InventoryListModel.Side backSide) {
		return openedList(held, backSide, 360, GEOMETRY);
	}

	private static SpatialSelectorSession<String> openedList(SpatialSelectorSettings.Snapshot held, InventoryListModel.Side backSide,
		double leftBackAxisX, SpatialSelectorSession.ListGeometry geometry) {
		var target = target("ordinary", "entity_block", true);
		var port = new Content();
		port.next = inventory(target, 1, false, List.of(row("a", 50L), row("b", 30L), row("c", 10L)));
		var session = new SpatialSelectorSession<>(target, Map.of(), held, fence(target), port, geometry);
		session.open(0); enter(session, "content", 10);
		var origin = current(session).origin();
		// Integer X makes exact exterior thresholds independently observable on
		// both mirrored sides, without floating-point error in panel-edge sums.
		double x = backSide == InventoryListModel.Side.LEFT ? leftBackAxisX
			: Math.rint(origin.x() + Math.sin(Math.toRadians(350)) * held.stroke() * 2);
		double y = backSide == InventoryListModel.Side.LEFT ? 0
			: origin.y() - Math.cos(Math.toRadians(350)) * held.stroke() * 2;
		moveToPoint(session, x, y, 150);
		assertTrue(session.snapshot().radial().focusId().endsWith(":inventory"));
		session.tick(150 + held.dwellMillis());
		assertTrue(session.snapshot().inventory().open());
		assertEquals(backSide, session.snapshot().inventory().direction().back());
		session.constrainPointer(new SpatialController.Viewport(1200, 201, -x, -0.5), 400);
		assertEquals(x, session.snapshot().inventory().axisX(), 0);
		return session;
	}

	/**
	 * The centered 256px panel leaves its left edge at x=72, exactly the 32-pixel
	 * deadzone from the x=40 screen edge when viewX=-200. viewX=-199 moves that
	 * screen edge one pixel inward to x=39 while the panel and deadzone stay put.
	 */
	private static SpatialSelectorSession<String> screenEdgeList(int viewX) {
		var geometry = new SpatialSelectorSession.ListGeometry(4, 256, 17, 23, 19, 85);
		var session = openedList(listGestureSettings(new BigDecimal("1.2"), 32, false),
			InventoryListModel.Side.LEFT, 200, geometry);
		session.constrainPointer(new SpatialController.Viewport(320, 201, viewX, -0.5), 410);
		return session;
	}

	private static NativeSelectorInput primedNativeInput(SpatialSelectorSession<?> session) {
		var input = new NativeSelectorInput(session);
		input.open();
		input.prime(0, 0, ONE_THIRD_WIDE_GUI_FRAME);
		return input;
	}

	/**
	 * The batched, split and high-rate deliveries of the same -400 native-unit
	 * stroke, plus one negative control that moves only the screen edge. Native
	 * callbacks carry cumulative coordinates, so each array is a complete stream
	 * from the primed origin.
	 */
	private static Stream<Arguments> screenEdgeNativeStreams() {
		int @Unmodifiable [] successive = IntStream.rangeClosed(1, 400).map(step -> -step).toArray();
		int @Unmodifiable [] pairs = IntStream.rangeClosed(1, 25)
			.flatMap(step -> IntStream.of(-16 * step + 14, -16 * step)).toArray();
		return Stream.of(
			Arguments.of("one batched -400 callback", -200, 40.0, new int @Unmodifiable [] {-400}),
			Arguments.of("split at 194 native units", -200, 40.0, new int @Unmodifiable [] {-194, -400}),
			Arguments.of("split at 388 native units", -200, 40.0, new int @Unmodifiable [] {-388, -400}),
			Arguments.of("split at 167 then 325 native units", -200, 40.0, new int @Unmodifiable [] {-167, -325, -400}),
			Arguments.of("400 successive -1 unit callbacks", -200, 40.0, successive),
			Arguments.of("25 pairs of -2 then -14 unit callbacks", -200, 40.0, pairs),
			// The exact deadzone endpoint is one pixel short of confinement, so the
			// next unit moves the pointer instead of being raw edge travel.
			Arguments.of("one GUI pixel inside the screen edge at the deadzone", -199, 39.6,
				new int @Unmodifiable [] {-166, -322, -400}));
	}

	private static void submitNativePositions(NativeSelectorInput input, int @Unmodifiable [] cumulativeX, long startMillis) {
		for (int index = 0; index < cumulativeX.length; index++)
			input.onMove(1, cumulativeX[index], 0, ONE_THIRD_WIDE_GUI_FRAME, startMillis + index);
	}

	private static void assertEdgeLandingStillReleasesTheRow(
		SpatialSelectorSession<String> session, String description) {
		assertEquals(40, session.snapshot().radial().pointer().x(), SUBPIXEL_TOLERANCE,
			description + ": the stream ends at the visually identical deadzone boundary");
		assertFalse(session.snapshot().inventoryView().backAffordance().focused(),
			description + ": 32 exterior GUI pixels equal the inclusive deadzone");
		var selected = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(900));
		assertEquals("opaque:a", selected.reference(),
			description + ": the deadzone landing still permits direct row release");
	}

	private static void assertFreshOutwardSampleSuppressesSelect(
		SpatialSelectorSession<String> session, String description, double expectedX) {
		assertEquals(expectedX, session.snapshot().radial().pointer().x(), SUBPIXEL_TOLERANCE,
			description + ": the fresh sample moves 0.4 GUI pixels unless the screen edge pins it");
		assertTrue(session.snapshot().inventoryView().backAffordance().focused(),
			description + ": fresh outward input crosses the inclusive deadzone");
		assertEquals("a", session.snapshot().inventory().selectedKey(),
			description + ": the row stays selected, but Back focus suppresses SELECT");
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(901));
	}

	private static @NotNull SpatialSelectorSettings controls(@NotNull WheelControlMode mode, boolean hover) {
		@NotNull SpatialSelectorSettings settings = fullMappingPreferences();
		settings.setWheelControlMode(mode);
		settings.setSubmenuHoverEnabled(hover);
		settings.setStroke(60);
		settings.setDeadzone(20);
		settings.setDwellMillis(120);
		settings.setGestureAwarenessEnabled(true);
		settings.setBackGestureAwarenessDisabled(false);
		settings.setContentIntentEnabled(true);
		return settings;
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> systemSession(long sequence) {
		@NotNull SpatialSelectorSettings settings = controls(WheelControlMode.LEFT_CLICK_ONLY, true);
		settings.setUseSystemCursor(true);
		settings.setVirtualPointerSensitivity(BigDecimal.TWO);
		return new SpatialSelectorSession<>(target("ordinary", "entity", false), Map.of(), settings.snapshot(),
			new SpatialSelectorSession.ContentFence(sequence, 42, 53, "ordinary"), new Content(), GEOMETRY);
	}

	@Test void aStationarySystemCursorReprojectsDuringThePanButCallbacksCanStillUseThePaintedViewport() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemSession(31);
		assertTrue(session.open(0));
		@NotNull Viewport root = new Viewport(400, 300, 0, 0);
		@NotNull CursorSample still = new CursorSample(120, 150, false, false);
		session.applySystemCursor(root, still, 1);
		session.moveGui(80, 100, 1); // Neither pre-open replay nor virtual sensitivity may displace this hit.
		assertEquals("intent", session.radialSnapshot().focusId());
		assertFalse(session.onPaintedPage());
		@NotNull SpatialSelectorSession<@NotNull String> other = systemSession(32);
		assertTrue(other.open(0));
		other.applySystemCursor(root, still, 1);
		session.markPresented(other.snapshot(), Set.of("intent"));
		assertNull(session.paintedViewport());
		session.markPresented(session.snapshot(), Set.of("intent"));
		assertTrue(session.onPaintedPage());
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(2));
		assertFalse(session.onPaintedPage());
		assertEquals(new Point(-80, 0), current(session).origin());
		assertNull(session.radialSnapshot().focusId());
		@NotNull Viewport halfway = new Viewport(400, 300, 40, 0);
		session.applySystemCursor(halfway, still, 82);
		assertEquals(new Point(-120, 0), session.radialSnapshot().pointer());
		assertNotNull(session.radialSnapshot().focusId());
		assertFalse(session.radialSnapshot().radialStrokeReached());
		assertEquals(root, session.paintedViewport());
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.onPaintedPage());
		session.constrainPointer(new Viewport(400, 300, 80, 0), 162);
		assertEquals(new Point(-160, 0), session.radialSnapshot().pointer());
		assertTrue(session.radialSnapshot().radialStrokeReached());
		assertEquals(halfway, session.paintedViewport());
		session.applySystemCursor(halfway, still, 163);
		assertFalse(session.radialSnapshot().radialStrokeReached());
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(163));
		assertTrue(session.radialSnapshot().trail().isEmpty());
		session.abort();
		assertNull(session.paintedViewport());
		assertFalse(session.onPaintedPage());
	}

	@ParameterizedTest @CsvSource({"PING_KEY_ONLY, false, true, true", "PING_KEY_AND_LEFT_CLICK, true, false, true",
		"PING_KEY_AND_LEFT_CLICK, false, false, false", "LEFT_CLICK_ONLY, true, false, false"})
	void holdFreezesTurnAndDwellAdmissionIndependentlyOfTheStoredGesturePreference(
		@NotNull WheelControlMode mode, boolean hover, boolean turns, boolean enters) {
		@NotNull var ordinary = target("ordinary", "entity_block", true);
		@NotNull SpatialSelectorSettings settings = controls(mode, hover);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(ordinary, Map.of(),
			settings.snapshot(), fence(ordinary), new Content(), GEOMETRY);
		assertTrue(session.open(0));
		settings.setWheelControlMode(turns ? WheelControlMode.LEFT_CLICK_ONLY : WheelControlMode.PING_KEY_ONLY);
		settings.setSubmenuHoverEnabled(!hover);
		session.moveGui(-100, 0, 10);
		session.moveGui(0, 25, 100); // Qualifying corner on Intent, still in its sector at the endpoint.
		assertEquals(turns ? 2 : 1, session.radialSnapshot().menus().size());
		session.tick(220);
		assertEquals(enters ? 2 : 1, session.radialSnapshot().menus().size());
		if (turns) {
			assertEquals(new SpatialController.Point(-100, 0), current(session).origin());
			assertEquals(PrimaryPress.IGNORED, session.pressPrimary(221));
		} else if (!enters) {
			assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(221));
			assertEquals(2, session.radialSnapshot().menus().size());
			assertNull(current(session).focusId());
		}
	}

	@ParameterizedTest @CsvSource({"PING_KEY_AND_LEFT_CLICK, 30, true", "PING_KEY_AND_LEFT_CLICK, 100, true",
		"LEFT_CLICK_ONLY, 30, false", "LEFT_CLICK_ONLY, 100, true"})
	void propertyPressNavigatesOnceOrDefersTheExactAnnotationToRelease(
		@NotNull WheelControlMode mode, int distance, boolean navigate) {
		@NotNull var ordinary = target("ordinary", "entity", false);
		@NotNull var ref = PresentationPropertyRef.root("pingforit:basic", "pingforit:health");
		@NotNull var property = new SpatialSelectorSession.Property("health", "health", ref, new PresentationValue.NumberValue(7),
			List.of(ping("attention"), ping("danger")), ping("attention"));
		@NotNull Content port = new Content();
		port.next = new SpatialSelectorSession.ContentProjection<>(fence(ordinary), 1, false, Status.READY, List.of(property), null);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(ordinary, Map.of(),
			controls(mode, true).snapshot(), fence(ordinary), port, GEOMETRY);
		assertTrue(session.open(0));
		session.moveGui(20, -20, 1);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(2));
		moveTo(session, current(session).origin(), 45, distance, 3);
		@NotNull String id = java.util.Objects.requireNonNull(current(session).focusId());
		assertEquals(navigate ? PrimaryPress.NAVIGATED : PrimaryPress.CONFIRM, session.pressPrimary(500));
		assertEquals(navigate ? 3 : 2, session.radialSnapshot().menus().size());
		if (navigate) {
			assertNull(current(session).focusId());
			focus(session, id + ":danger", 501);
			assertEquals(mode == WheelControlMode.LEFT_CLICK_ONLY ? PrimaryPress.CONFIRM : PrimaryPress.IGNORED, session.pressPrimary(502));
		}
		@NotNull var intent = assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(503));
		assertEquals(ref, intent.property().ref());
		assertEquals(navigate ? "danger" : "attention", intent.property().pingTypeId());
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(504));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(505));
	}

	@Test void abandonIsOnlyASignalAndAnAbortCannotReviveARelease() {
		@NotNull var ordinary = target("ordinary", "entity_block", true);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(ordinary, Map.of(),
			controls(WheelControlMode.LEFT_CLICK_ONLY, true).snapshot(), fence(ordinary), new Content(), GEOMETRY);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(0));
		assertTrue(session.open(1));
		session.moveGui(50, 0, 2);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(3)); // Reserved, outside the deadzone.
		session.moveGui(-30, 0, 4);
		assertEquals(PrimaryPress.ABANDON, session.pressPrimary(5));
		assertTrue(session.snapshot().active());
		session.abort();
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(6));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(7));
	}

	@Test
	void rootMapFreezesAllowedIntentAndCenterIsNotCancellation() {
		var target = target("ordinary", "entity_block", true);
		var session = session(target, Map.of(), false, new Content());
		session.open(0);
		var choices = current(session).choices();
		assertEquals(List.of("danger", "content", "reserved-ne", "reserved-se", "cancel-marker", "precise", "intent", "settings"),
			choices.stream().map(SpatialController.ChoiceView::id).toList());
		assertFalse(choices.getFirst().disabled(), "entity-block allows whole-marker danger");
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(1));
		assertFalse(session.open(2), "a facade cannot reopen its old request fence");
		var danger = session(target, Map.of(), false, new Content());
		danger.open(0); focus(danger, "danger", 1);
		var dangerIntent = assertInstanceOf(SelectorIntent.CreateTarget.class, danger.releaseIntent(2));
		assertEquals("danger", dangerIntent.pingType().id());
		assertSame(target, dangerIntent.candidate());
		var cancel = session(target, Map.of(), false, new Content());
		cancel.open(0); focus(cancel, "cancel-marker", 1);
		assertInstanceOf(SelectorIntent.CancelOwnMarker.class, cancel.releaseIntent(2));
		var intent = session(target, Map.of(), false, new Content());
		intent.open(0); enter(intent, "intent", 10);
		assertEquals(target.resolvedTarget().targetType().pingTypes().stream().map(type -> "intent:" + type.id()).toList(),
			current(intent).choices().stream().filter(choice -> !choice.back()).map(SpatialController.ChoiceView::id).toList());
	}

	private static SpatialSelectorSession.ContentProjection<String> layoutProjection(
		SpatialSelectorSession.CapturedTarget target, int topLevelCount, boolean withInventory) {
		var properties = new java.util.ArrayList<SpatialSelectorSession.Property>();
		var groups = new java.util.ArrayList<SpatialSelectorSession.ContentGroup>();
		for (int index = 0; index < topLevelCount; index++) {
			List<String> path = index % 2 == 0 ? List.of() : List.of("group" + index);
			if (!path.isEmpty()) groups.add(new SpatialSelectorSession.ContentGroup(path, "group" + index));
			properties.add(new SpatialSelectorSession.Property("value" + index, "value" + index,
				PresentationPropertyRef.root("pingforit:basic", "pingforit:value" + index), new PresentationValue.NumberValue(index),
				List.of(ping("attention"), ping("danger")), ping("attention"), path));
		}
		return new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY, properties,
			withInventory ? inventory(target, 1, false, List.of(row("a", 5L))).inventory() : null, groups);
	}

	@Test
	void realUpperRightThenRightGestureFindsInventoryAcrossPropertyGroupCountsAndDisabledState() {
		for (int count = 0; count <= 10; count++) {
			for (double entryBearing : new double[] {27.5, 35, 45, 55, 62.4999}) {
				for (boolean disabled : List.of(false, true)) {
					var target = target("ordinary", "entity_block", !disabled);
					Content port = new Content(); port.next = layoutProjection(target, count, true);
					var session = session(target, Map.of(), false, port);
					session.open(0);
					moveTo(session, current(session).origin(), entryBearing, 180, 10);
					assertEquals("content", current(session).focusId(), "the actual root admits upper-right Content input");
					session.tick(130);
					var menu = current(session);
					assertTrue(menu.menuId().endsWith(":content"));
					var inventory = menu.choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow();
					assertEquals(disabled, inventory.disabled());
					var labels = java.util.stream.IntStream.range(0, count).mapToObj(index ->
						(index % 2 == 0 ? "value" : "group") + index).toList();
					assertEquals(labels, menu.choices().stream().filter(choice -> !choice.back() && !choice.id().equals(inventory.id()))
						.map(SpatialController.ChoiceView::label).toList(), "properties and navigation groups keep their relative order");
					var back = menu.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
					assertEquals(entryBearing + 180, (back.startDegrees() + back.spanDegrees() / 2) % 360, 1e-9);
					session.moveGui(180, 0, 150); // the requested second stroke is exactly right, not the slot centre
					assertEquals(inventory.id(), session.snapshot().radial().focusId());
					session.tick(270);
					assertEquals(!disabled, session.snapshot().inventory().open());
					assertEquals(disabled ? 2 : 3, session.snapshot().radial().menus().size());
					if (disabled) assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(271));
					else {
						assertEquals(InventoryListModel.Side.RIGHT, session.snapshot().inventory().direction().forward());
						assertEquals(inventory.id(), current(session).entryChoiceId(), "breadcrumb follows the resolved inventory choice");
					}
				}
			}
		}
	}

	@Test
	void selectorContentLogsOneGreyReasonPerStateChange() {
		record Case(boolean face, Status status, boolean allowedTypes, String reason) {}
		for (var testCase : List.of(
			new Case(false, Status.READY, true, "inventory-ineligible"),
			new Case(true, Status.INVALID, true, "preview-invalid"),
			new Case(true, Status.READY, false, "no-allowed-types"))) {
			var target = target("ordinary", "entity_block", testCase.face());
			var port = new Content();
			port.next = inventory(target, 1, testCase.status(), testCase.allowedTypes());
			try (var logs = new DiagnosticLogCapture(LoggingProfile.DEBUG)) {
				var session = session(target, Map.of(), false, port);
				session.open(0);
				session.updateContent(inventory(target, 2, testCase.status(), testCase.allowedTypes()), 1);
				session.updateContent(inventory(target, 3, testCase.status(), testCase.allowedTypes()), 2);

				var messages = logs.events().stream().map(event -> event.getMessage().getFormattedMessage())
					.filter(message -> message.contains("site=inventory/selector-content")).toList();
				assertEquals(1, messages.size(), "a persistent grey reason is logged once per transition");
				String message = messages.getFirst();
				assertTrue(message.contains("handling=" + testCase.reason()));
				assertTrue(message.contains("request=42"));
				assertTrue(message.contains("status=" + testCase.status()));
			}
		}
	}

	@Test
	void deepInventoryListLogsEntryEmptyStatusChangesAndRecoveryWithoutFrameScrollOrCountSpam() {
		var target = target("ordinary", "entity_block", true);
		for (LoggingProfile profile : List.of(LoggingProfile.NORMAL, LoggingProfile.DEEP, LoggingProfile.DEBUG)) {
			Content port = new Content();
			port.next = inventoryProjection(target, 1, Status.UPDATING, false, List.of(
				diagnosticRow("a", 5L, "minecraft:stone", Status.READY, "label a", null),
				diagnosticRow("b", 3L, "minecraft:stone", Status.READY, "label b", null)));
			try (var logs = new DiagnosticLogCapture(profile)) {
				var session = listSession(target, port);
				assertTrue(session.snapshot().inventory().open());
				if (profile == LoggingProfile.NORMAL) {
					assertTrue(siteMessages(logs, "selector/inventory-list").isEmpty());
					assertTrue(siteMessages(logs, "selector/inventory-row").isEmpty());
				} else {
					var entered = siteMessages(logs, "selector/inventory-list");
					assertEquals(1, entered.size());
					assertEquals(Level.DEBUG, logs.operation("site=selector/inventory-list").getFirst().getLevel());
					String message = entered.getFirst();
					assertTrue(message.contains("handling=entered"));
					assertTrue(message.contains("rows=2"));
					assertTrue(message.contains("empty=false"));
					assertTrue(message.contains("status=UPDATING"));
					assertTrue(message.contains("modelStatus=UPDATING"));
					assertTrue(message.contains("groups=ITEM:UPDATING"));
					assertTrue(message.contains("selectorSession=31"));
					assertTrue(message.contains("request=42"));
					assertTrue(message.contains("previewSession=53"));
					assertFalse(message.contains("label a"), "normal rows are not dumped");
				}

				session.scrollRows(0.25, 280);
				session.tick(300);
				session.moveGui(1, 0, 310);
				session.updateContent(inventoryProjection(target, 2, Status.UPDATING, false, List.of(
					diagnosticRow("a", 500L, "minecraft:stone", Status.READY, "label a changed", null),
					diagnosticRow("b", 3L, "minecraft:stone", Status.READY, "label b", null))), 320);
				session.updateContent(inventoryProjection(target, 3, Status.UPDATING, false, List.of(
					diagnosticRow("a", 500L, "minecraft:stone", Status.READY, "label a changed", null),
					diagnosticRow("b", 3L, "minecraft:stone", Status.READY, "label b", null))), 330);
				int expectedEntered = profile == LoggingProfile.NORMAL ? 0 : 1;
				assertEquals(expectedEntered, siteMessages(logs, "selector/inventory-list").size());
				assertTrue(siteMessages(logs, "selector/inventory-row").isEmpty());

				session.updateContent(inventoryProjection(target, 4, Status.READY, true, List.of()), 340);
				session.updateContent(inventoryProjection(target, 5, Status.UNCERTAIN, true, List.of()), 350);
				session.updateContent(inventoryProjection(target, 6, Status.READY, true, List.of()), 360);
				var listMessages = siteMessages(logs, "selector/inventory-list");
				if (profile == LoggingProfile.NORMAL) {
					assertTrue(listMessages.isEmpty());
				} else {
					assertEquals(4, listMessages.size());
					assertTrue(listMessages.get(1).contains("handling=changed"));
					assertTrue(listMessages.get(1).contains("empty=true"));
					assertTrue(listMessages.get(1).contains("status=READY"));
					assertTrue(listMessages.get(1).contains("previousEmpty=false"));
					assertTrue(listMessages.get(2).contains("handling=changed"));
					assertTrue(listMessages.get(2).contains("status=UNCERTAIN"));
					assertTrue(listMessages.get(2).contains("previousStatus=READY"));
					assertTrue(listMessages.get(3).contains("handling=recovered"));
					assertTrue(listMessages.get(3).contains("status=READY"));
					assertTrue(listMessages.get(3).contains("previousStatus=UNCERTAIN"));
					assertTrue(listMessages.get(3).contains("modelStatus=COMPLETE"));
				}
			}
		}
	}

	@Test
	void deepInventoryRowProjectionReportsDegradedRowsChangesAndRecoveryWithoutNormalContent() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		var normal = diagnosticRow("normal", 11L, "test:normal_item", Status.READY, "normal label", "{\"normal\":true}");
		port.next = inventoryProjection(target, 1, Status.READY, false, List.of(normal));
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			var session = listSession(target, port);
			assertTrue(session.snapshot().inventory().open());
			assertEquals(1, siteMessages(logs, "selector/inventory-list").size());
			assertTrue(siteMessages(logs, "selector/inventory-row").isEmpty(), "normal rows are not logged");

			var broken = diagnosticRow("broken", 7L, "minecraft:diamond", Status.COMPONENT_TOO_LONG,
				"secret label", "secret-display");
			var missing = diagnosticRow("no-item", null, null, Status.UNCERTAIN, "missing label", null);
			session.updateContent(inventoryProjection(target, 2, Status.READY, false,
				List.of(normal, broken, missing)), 300);
			var rows = siteMessages(logs, "selector/inventory-row");
			assertEquals(2, rows.size());
			assertEquals(Level.DEBUG, logs.operation("site=selector/inventory-row").getFirst().getLevel());
			assertTrue(rows.getFirst().contains("handling=degraded"));
			assertTrue(rows.getFirst().contains("resource=ITEM"));
			assertTrue(rows.getFirst().contains("key=broken"));
			assertTrue(rows.getFirst().contains("itemId=minecraft:diamond"));
			assertTrue(rows.getFirst().contains("quality=COMPONENT_TOO_LONG"));
			assertFalse(rows.getFirst().contains("secret"));
			assertFalse(rows.getFirst().contains("normal"), "normal row identifiers and content stay absent");
			assertTrue(rows.get(1).contains("key=no-item"));
			assertTrue(rows.get(1).contains("itemId=absent"));
			assertTrue(rows.get(1).contains("quality=UNCERTAIN"));

			var changedDisplay = diagnosticRow("broken", 999L, "minecraft:diamond", Status.COMPONENT_TOO_LONG,
				"other secret", "{\"changed\":true}");
			session.updateContent(inventoryProjection(target, 3, Status.READY, false,
				List.of(normal, changedDisplay, missing)), 310);
			assertEquals(2, siteMessages(logs, "selector/inventory-row").size(),
				"count, label and display changes do not re-log the same row state");

			var changedQuality = diagnosticRow("broken", 999L, "minecraft:diamond", Status.INCOMPLETE,
				"other secret", null);
			session.updateContent(inventoryProjection(target, 4, Status.READY, false,
				List.of(normal, changedQuality, missing)), 320);
			rows = siteMessages(logs, "selector/inventory-row");
			assertEquals(3, rows.size());
			assertTrue(rows.get(2).contains("handling=changed"));
			assertTrue(rows.get(2).contains("key=broken"));
			assertTrue(rows.get(2).contains("quality=INCOMPLETE"));
			assertTrue(rows.get(2).contains("previousQuality=COMPONENT_TOO_LONG"));

			var recovered = diagnosticRow("broken", 999L, "minecraft:diamond", Status.READY, "other secret", null);
			session.updateContent(inventoryProjection(target, 5, Status.READY, true,
				List.of(normal, recovered)), 330);
			rows = siteMessages(logs, "selector/inventory-row");
			assertEquals(4, rows.size());
			assertTrue(rows.get(3).contains("handling=recovered"));
			assertTrue(rows.get(3).contains("key=broken"));
			assertTrue(rows.get(3).contains("quality=READY"));
			assertTrue(rows.get(3).contains("previousQuality=INCOMPLETE"));
			assertFalse(rows.get(3).contains("no-item"), "removing a problem row is cleanup, not recovery content");

			var readded = diagnosticRow("no-item", 1L, null, Status.UNCERTAIN, "new label", null);
			session.updateContent(inventoryProjection(target, 6, Status.READY, true,
				List.of(normal, recovered, readded)), 340);
			rows = siteMessages(logs, "selector/inventory-row");
			assertEquals(5, rows.size());
			assertTrue(rows.get(4).contains("handling=degraded"));
			assertTrue(rows.get(4).contains("key=no-item"));
			assertTrue(rows.get(4).contains("itemId=absent"));
			assertEquals(1, siteMessages(logs, "selector/inventory-list").size());
		}
	}

	@Test
	void deepInventoryDisplayIconlessRowsReportFirstChangeAndRecoveryOnlyFromProjectedDisplays() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		var a = diagnosticRow("a", 5L, "minecraft:stone", Status.READY, "label a", null);
		var b = diagnosticRow("b", 7L, null, Status.READY, "label b", "{\"b\":1}");
		port.next = inventoryProjection(target, 1, Status.READY, false, List.of(a, b));
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			var session = listSession(target, port);
			assertTrue(siteMessages(logs, "selector/inventory-row").isEmpty(), "unprojected rows are not reported");

			session.prepareInventoryGeometry(view -> GEOMETRY, row -> null, 300);
			assertTrue(siteMessages(logs, "selector/inventory-row").isEmpty(),
				"a null display result is still unknown and is not reported as iconless");
			boolean[] restored = {false};
			java.util.function.Function<SpatialInventoryView.Row, SpatialInventoryView.RowDisplay> projection = row -> {
				if (restored[0] && "b".equals(row.key()))
					return new SpatialInventoryView.RowDisplay(Component.literal("b icon"), new ItemStack(Items.STONE));
				return new SpatialInventoryView.RowDisplay(Component.literal("text only"));
			};
			session.prepareInventoryGeometry(view -> GEOMETRY, projection, 301);
			var aChanged = diagnosticRow("a", 5L, "minecraft:stone", Status.READY, "label a changed", null);
			var bChanged = diagnosticRow("b", 7L, null, Status.READY, "label b", "{\"b\":2}");
			session.updateContent(inventoryProjection(target, 2, Status.READY, false, List.of(aChanged, bChanged)), 310);
			var rows = siteMessages(logs, "selector/inventory-row");
			assertEquals(2, rows.size());
			for (String message : rows) {
				assertTrue(message.contains("handling=degraded"));
				assertTrue(message.contains("resource=ITEM"));
				assertTrue(message.contains("display=no-icon"));
			}
			assertTrue(rows.stream().anyMatch(message -> message.contains("key=a ")
				&& message.contains("itemId=minecraft:stone") && message.contains("displayData=absent")));
			assertTrue(rows.stream().anyMatch(message -> message.contains("key=b ")
				&& message.contains("itemId=absent") && message.contains("displayData=present")));

			session.prepareInventoryGeometry(view -> GEOMETRY, projection, 311);
			session.tick(312);
			session.updateContent(inventoryProjection(target, 3, Status.READY, false, List.of(
				diagnosticRow("a", 50L, "minecraft:stone", Status.READY, "label a changed", null),
				diagnosticRow("b", 70L, null, Status.READY, "label b", "{\"b\":2}"))), 320);
			assertEquals(2, siteMessages(logs, "selector/inventory-row").size(),
				"frames, layout refreshes, quantity updates and unchanged cache refills stay silent");

			restored[0] = true;
			session.updateContent(inventoryProjection(target, 4, Status.READY, false, List.of(
				diagnosticRow("a", 50L, "minecraft:stone", Status.READY, "label a changed", null),
				diagnosticRow("b", 70L, null, Status.READY, "label b changed", "{\"b\":3}"))), 330);
			rows = siteMessages(logs, "selector/inventory-row");
			assertEquals(3, rows.size());
			assertTrue(rows.get(2).contains("handling=recovered"));
			assertTrue(rows.get(2).contains("key=b"));
			assertTrue(rows.get(2).contains("display=icon"));
			assertTrue(rows.get(2).contains("previousDisplay=no-icon"));
			assertFalse(rows.get(2).contains("key=a"), "the still-iconless row is not reported as recovered");

			session.updateContent(inventoryProjection(target, 5, Status.READY, true, List.of(
				diagnosticRow("b", 70L, null, Status.READY, "label b changed", "{\"b\":3}"))), 340);
			assertEquals(3, siteMessages(logs, "selector/inventory-row").size(),
				"dropping an iconless row is cleanup, not recovery");
			session.abort();
			assertEquals(3, siteMessages(logs, "selector/inventory-row").size(),
				"leaving the list clears state without recovery reports");
		}
	}

	@Test
	void disabledInventoryPreviewKeepsExistingSelectorContentDiagnosticWithoutNewListOrRowReports() {
		var target = target("ordinary", "entity_block", true);
		for (LoggingProfile profile : List.of(LoggingProfile.NORMAL, LoggingProfile.DEEP, LoggingProfile.DEBUG)) {
			Content port = new Content();
			port.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY, List.of(),
				new SpatialSelectorSession.InventoryPreview<>("inventory", Status.INVALID,
					List.of(diagnosticRow("blocked", 5L, "minecraft:stone", Status.COMPONENT_TOO_LONG, "secret", null)),
					List.of(ping("attention")), ping("attention")));
			try (var logs = new DiagnosticLogCapture(profile)) {
				var session = session(target, Map.of(), false, port);
				session.open(0);
				session.updateContent(new SpatialSelectorSession.ContentProjection<>(fence(target), 2, false,
					Status.READY, List.of(), new SpatialSelectorSession.InventoryPreview<>("inventory", Status.INVALID,
					List.of(), List.of(ping("attention")), ping("attention"))), 1);
				assertTrue(siteMessages(logs, "selector/inventory-list").isEmpty());
				assertTrue(siteMessages(logs, "selector/inventory-row").isEmpty());
				int expectedExisting = profile == LoggingProfile.DEBUG ? 1 : 0;
				assertEquals(expectedExisting, siteMessages(logs, "inventory/selector-content").size());
			}
		}
	}

	@Test
	void missingInventoryLeavesTheDeclaredContentGeometryAndNestedTypeMenusUnchanged() {
		for (int count = 1; count <= 6; count++) {
			var target = target("ordinary", "entity_block", true);
			Content port = new Content(); port.next = layoutProjection(target, count, false);
			var session = session(target, Map.of(), false, port);
			session.open(0); enter(session, "content", 10);
			var menu = current(session);
			assertEquals(count + 1, menu.choices().size());
			for (int index = 0; index < count; index++) {
				var choice = menu.choices().get(index);
				assertEquals((index % 2 == 0 ? "value" : "group") + index, choice.label());
				assertEquals(360.0 / (count + 1), choice.spanDegrees(), 1e-9);
				double expectedCentre = (225 + (index + 1) * 360.0 / (count + 1)) % 360;
				assertEquals(expectedCentre, (choice.startDegrees() + choice.spanDegrees() / 2) % 360, 1e-9);
			}
		}
		var target = target("ordinary", "entity_block", true);
		Content port = new Content(); port.next = layoutProjection(target, 3, true);
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		var group = current(session).choices().stream().filter(choice -> choice.label().equals("group1")).findFirst().orElseThrow();
		enter(session, group.id(), 150);
		var member = current(session).choices().getFirst();
		assertEquals(List.of("value1", "pingforit.spatial.back"), current(session).choices().stream().map(SpatialController.ChoiceView::label).toList());
		enter(session, member.id(), 300);
		assertEquals(List.of(member.id() + ":attention", member.id() + ":danger", current(session).menuId() + ":back"),
			current(session).choices().stream().map(SpatialController.ChoiceView::id).toList(), "nested Ping Types retain their own order");
	}

	@Test
	void pingTypeChoicesCarryTheirCatalogOutlineColorWhileUntypedChoicesStayNull() {
		var ordinary = target("ordinary", "entity", false);
		var preciseEntity = target("precise-entity", "entity", false);
		var rootSession = session(ordinary, Map.of("entity", preciseEntity), false, new Content());
		rootSession.open(0);
		var root = current(rootSession);
		assertEquals(ping("danger").outlineColor(),
			root.choices().stream().filter(choice -> choice.id().equals("danger")).findFirst().orElseThrow().outlineColor());
		assertNotNull(root.choices().stream().filter(choice -> choice.id().equals("cancel-marker")).findFirst().orElseThrow().outlineColor());
		assertNull(root.choices().stream().filter(choice -> choice.id().equals("reserved-ne")).findFirst().orElseThrow().outlineColor());

		enter(rootSession, "intent", 10);
		for (PingType type : ordinary.resolvedTarget().targetType().pingTypes()) {
			var choice = current(rootSession).choices().stream()
				.filter(value -> value.id().equals("intent:" + type.id())).findFirst().orElseThrow();
			assertEquals(type.outlineColor(), choice.outlineColor());
		}

		var preciseSession = session(ordinary, Map.of("entity", preciseEntity), false, new Content());
		preciseSession.open(0);
		enter(preciseSession, "precise", 10);
		assertEquals(preciseEntity.resolvedTarget().targetType().defaultPingType().outlineColor(),
			current(preciseSession).choices().stream()
				.filter(value -> value.id().equals("precise:entity")).findFirst().orElseThrow().outlineColor());
		assertNull(current(preciseSession).choices().stream()
			.filter(value -> value.id().equals("precise:block")).findFirst().orElseThrow().outlineColor(),
			"an unavailable precise slot carries no Ping Type");

		Content content = new Content();
		content.next = new SpatialSelectorSession.ContentProjection<>(fence(ordinary), 1, false, Status.READY,
			List.of(new SpatialSelectorSession.Property("health", "health",
				PresentationPropertyRef.root("pingforit:basic", "pingforit:health"), new PresentationValue.NumberValue(7),
				List.of(ping("attention"), ping("danger")), ping("attention"))), null);
		var contentSession = session(ordinary, Map.of(), false, content);
		contentSession.open(0);
		enter(contentSession, "content", 10);
		String property = current(contentSession).choices().stream().filter(choice -> !choice.back()).findFirst().orElseThrow().id();
		assertEquals(ping("attention").outlineColor(),
			current(contentSession).choices().stream().filter(choice -> choice.id().equals(property))
				.findFirst().orElseThrow().outlineColor(),
			"a property branch direct release carries its default Ping Type");
		enter(contentSession, property, 150);
		assertEquals(ping("danger").outlineColor(), current(contentSession).choices().stream()
			.filter(value -> value.id().equals(property + ":danger")).findFirst().orElseThrow().outlineColor());

		var list = openedList(false, new Content());
		double forward = list.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		list.moveGui(forward * 200, 0, 290);
		finishForwardDwell(list, 290);
		var itemMenu = current(list);
		for (PingType type : List.of(ping("attention"), ping("request"))) {
			assertEquals(type.outlineColor(), itemMenu.choices().stream()
				.filter(value -> value.id().equals(itemMenu.menuId() + ":" + type.id()))
				.findFirst().orElseThrow().outlineColor());
		}
	}

	@Test
	void suppliedPreciseAllocationIsNotRetargetedOrReusedAndReleaseIsSingleUse() {
		var ordinary = target("ordinary", "entity", false);
		var item = target("item-A", "dropped_item", false);
		var entity = target("entity-B", "entity", false);
		var session = session(ordinary, Map.of("dropped_item", item, "entity", entity), false, new Content());
		session.open(0); enter(session, "precise", 10);
		assertEquals(List.of("precise:dropped_item", "precise:entity", "precise:entity_block", "precise:block", "precise:location"),
			current(session).choices().stream().filter(choice -> !choice.back()).map(SpatialController.ChoiceView::id).toList());
		assertEquals(1, current(session).choices().stream().filter(SpatialController.ChoiceView::back).count());
		assertTrue(current(session).choices().stream().filter(choice -> choice.id().equals("precise:block")).findFirst().orElseThrow().disabled());
		focus(session, "precise:entity", 150);
		var proposal = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(151));
		assertSame(entity, proposal.candidate());
		assertNotEquals(item.resolvedTarget().target(), proposal.candidate().resolvedTarget().target());
		assertEquals(entity.resolvedTarget().targetType().defaultPingType(), proposal.pingType());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(152));
	}

	@Test
	void broadPreciseSlotsKeepCanonicalTypeWhileForeignCanonicalTypeIsRejected() {
		var ordinary = target("ordinary", "entity_block", true);
		var behind = target("behind", "entity_block", true);
		var item = target("item", "dropped_item", false);
		var session = session(ordinary, Map.of("entity_block", ordinary, "block", behind, "entity", item), false, new Content());
		session.open(0); enter(session, "precise", 10);
		assertFalse(current(session).choices().stream().filter(choice -> choice.id().equals("precise:block")).findFirst().orElseThrow().disabled());
		assertFalse(current(session).choices().stream().filter(choice -> choice.id().equals("precise:entity")).findFirst().orElseThrow().disabled());
		focus(session, "precise:block", 150);
		var proposal = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(151));
		assertSame(behind, proposal.candidate());
		assertEquals("entity_block", proposal.candidate().resolvedTarget().targetType().id(), "a broad slot never relabels its canonical candidate");
		assertEquals(ping("attention"), proposal.pingType());
		assertThrows(IllegalArgumentException.class, () -> session(ordinary, Map.of("entity", behind), false, new Content()));
		assertThrows(IllegalArgumentException.class,
			() -> session(ordinary, Map.of("dropped_item", target("plain", "entity", false)), false, new Content()));
	}

	@ParameterizedTest
	@CsvSource({"entity, false", "location, false", "block, true", "entity_block, true"})
	void hitFaceStaysRestrictedToBlockTargets(String type, boolean accepted) {
		if (accepted) assertEquals(Optional.of(BlockFace.NORTH), target("ordinary", type, true).face());
		else assertThrows(IllegalArgumentException.class, () -> target("ordinary", type, true));
	}

	@ParameterizedTest
	@CsvSource({"NORTH", "NONE"})
	void externalBlockOrdinaryTargetOpensSelectorAndKeepsOnlyItsOwnProviderLocalFace(String observedFace) {
		Optional<BlockFace> face = "NONE".equals(observedFace) ? Optional.empty() : Optional.of(BlockFace.valueOf(observedFace));
		var ordinary = externalTarget("ordinary", "opaque-locator", face);
		var session = session(ordinary, Map.of(), false, new Content());
		session.open(0);
		enter(session, "intent", 10);
		focus(session, "intent:" + ordinary.resolvedTarget().targetType().defaultPingType().id(), 150);
		var intent = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(151));
		assertSame(ordinary, intent.candidate());
		assertEquals(ordinary.resolvedTarget().target(), intent.candidate().resolvedTarget().target());
		assertEquals(face, intent.candidate().face());
		assertEquals(Optional.of(new WorldVector(1, 2, 3)), intent.candidate().hit());
	}

	@Test
	void unavailableDangerAndReservedAndBranchReleaseDoNotCreate() {
		var noDangerType = new TargetType(
			"test_without_danger", 250, TargetKind.BLOCK,
			List.of(ping("attention")), ping("attention"));
		var noDangerTarget = new SpatialSelectorSession.CapturedTarget("without-danger",
			new ResolvedTarget(new Target.BlockTarget("minecraft:overworld", 1, 4, 5, "minecraft:chest"), noDangerType),
			Optional.of(BlockFace.NORTH), Optional.of(new WorldVector(1, 2, 3)));
		var unavailableDanger = session(noDangerTarget, Map.of(), false, new Content());
		unavailableDanger.open(0);
		assertTrue(current(unavailableDanger).choices().getFirst().disabled(),
			"a test-only target type without danger keeps the root choice unavailable");
		focus(unavailableDanger, "danger", 1);
		assertInstanceOf(SelectorIntent.None.class, unavailableDanger.releaseIntent(2));

		for (String id : List.of("reserved-ne", "content", "precise")) {
			var session = session(target("ordinary", "entity_block", true), Map.of(), false, new Content());
			session.open(0); focus(session, id, 1);
			assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(2));
		}
	}

	@Test
	void nextCaptureToggleDoesNotMutateFrozenTarget() {
		var target = target("ordinary", "entity", false);
		var session = session(target, Map.of(), false, new Content());
		session.open(0); enter(session, "settings", 10); focus(session, "settings:FLUIDS", 150);
		var intent = assertInstanceOf(SelectorIntent.ToggleNextCapture.class, session.releaseIntent(151));
		assertEquals(SelectorIntent.CaptureToggle.FLUIDS, intent.toggle());
		assertEquals("ordinary", target.candidateId());
	}

	@Test
	void actualContentValueAndIndependentAnnotationTravelWithoutFixtureData() {
		var target = target("ordinary", "entity", false);
		Content content = new Content();
		var ref = PresentationPropertyRef.root("pingforit:basic", "pingforit:health");
		var observed = new PresentationValue.NumberValue(7.5);
		content.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY,
			List.of(new SpatialSelectorSession.Property("health", "health", ref, observed,
				List.of(ping("attention"), ping("danger")), ping("attention"))), null);
		var session = session(target, Map.of(), false, content);
		session.open(0); enter(session, "content", 10);
		String property = current(session).choices().stream().filter(choice -> !choice.back()).findFirst().orElseThrow().id();
		enter(session, property, 150);
		focus(session, property + ":danger", 290);
		var intent = assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(291));
		assertEquals(observed, intent.property().observedValue());
		assertEquals(ref, intent.property().ref());
		assertEquals("danger", intent.property().pingTypeId());
		assertEquals(target.resolvedTarget().targetType().defaultPingType(), intent.mainType());
	}

	@Test
	void inventorySubmenuAnchorsAtTheFixedSelectionFrameAndBackPreservesSelection() {
		var session = openedList(false, new Content());
		session.scrollRows(1, 290);
		var list = session.snapshot().inventory();
		assertEquals("b", list.selectedKey());
		double expectedY = list.glideBaseY();
		double forward = list.direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		double clearance = GEOMETRY.childClearance();
		double panelEdgeX = list.axisX() + forward * GEOMETRY.width() / 2.0;
		session.moveGui(forward * 200, 35, 300);
		finishForwardDwell(session, 300);
		var submenu = current(session);
		assertEquals(submenu.origin(), session.snapshot().radial().pointer(), "dwell never carries the inbound diagonal into the child");
		assertEquals(clearance, forward * (submenu.origin().x() - panelEdgeX), 1e-9,
			"the child centre keeps its clearance from the panel's forward edge");
		assertEquals(clearance, submenu.origin().y() - expectedY, 1e-9,
			"the same clearance offsets the child centre below the selected row");
		assertEquals(list.axisX(), submenu.parentOrigin().x(), 1e-9);
		assertEquals(expectedY, submenu.parentOrigin().y(), 1e-9, "Back faces the fixed selection frame");
		assertEquals(1, session.snapshot().radial().trail().size(), "entry does not paint a warp stroke");
		var back = submenu.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		double expectedBack = (Math.toDegrees(Math.atan2(submenu.parentOrigin().x() - submenu.origin().x(),
			submenu.origin().y() - submenu.parentOrigin().y())) + 360.0) % 360.0;
		assertEquals(expectedBack, (back.startDegrees() + back.spanDegrees() / 2.0 + 360.0) % 360.0, 1e-9,
			"Back stays centred on the bearing from the child origin to its row anchor");
		focus(session, back.id(), 430); session.tick(550);
		assertEquals("b", session.snapshot().inventory().selectedKey());
		assertTrue(current(session).menuId().endsWith(":inventory"));
		assertEquals(1, session.snapshot().radial().trail().size(), "return resets the logical stroke");
		session.tick(1000);
		assertTrue(current(session).menuId().endsWith(":inventory"), "stationary return cannot reenter");
		session.moveGui(forward * 200, 0, 1010);
		finishForwardDwell(session, 1010);
		var item = current(session);
		assertTrue(item.menuId().contains(":item:"), "the list re-enters the item submenu before the input focus");
		session.constrainPointer(new SpatialController.Viewport(1200, 201, -item.origin().x(), -item.origin().y()), 1135);
		focus(session, item.menuId() + ":request", 1140);
		assertEquals(item.menuId() + ":request", session.snapshot().radial().focusId(),
			"the centered item projection keeps the lower request sector reachable");
		SelectorIntent.@NotNull SelectInventory<@NotNull ?> intent = assertInstanceOf(SelectorIntent.SelectInventory.class,
			session.releaseIntent(1141));
		assertEquals("opaque:b", intent.reference());
		assertEquals("attention", intent.mainType().id());
		assertEquals("request", intent.itemType().id(), "item annotation is not main-marker type");
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(1142));
	}

	@Test
	void directListReleaseChoosesOneOpaqueReferenceAndNoCountAuthority() {
		var session = openedList(false, new Content());
		session.scrollRows(1, 290);
		var intent = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(300));
		assertEquals("opaque:b", intent.reference());
		assertEquals("attention", intent.itemType().id());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(301));
	}

	@ParameterizedTest
	@CsvSource({"false, LEFT", "true, LEFT", "false, RIGHT", "true, RIGHT"})
	void backFocusedListReleaseNeverSelectsAnItemRegardlessOfExceptionOrParentSide(boolean hover, InventoryListModel.Side backSide) {
		var session = openedList(hover, backSide);
		assertEquals(backSide, session.snapshot().inventory().direction().back());
		String listMenu = current(session).menuId();
		double backSign = backSide == InventoryListModel.Side.LEFT ? -1 : 1;
		session.moveGui(backSign * 130, 0, 290);
		assertNull(session.snapshot().radial().dwellWindow(), "sub-stroke Back focus already suppresses row release");
		assertEquals(listMenu, current(session).menuId(), "Back focus has not crossed the navigation exit gate");
		assertEquals("a", session.snapshot().inventory().selectedKey());
		assertTrue(session.snapshot().inventoryView().backAffordance().focused(), "paint focus matches release eligibility");
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(300), "Back is not a row release");
		assertFalse(session.snapshot().active());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(301));
	}

	@ParameterizedTest
	@CsvSource({"false, LEFT", "true, LEFT", "false, RIGHT", "true, RIGHT"})
	void backFocusSuppressesWheelWithoutMovingTheCrosshairInEitherExceptionSetting(boolean hover, InventoryListModel.Side backSide) {
		var session = openedList(hover, backSide);
		double backSign = backSide == InventoryListModel.Side.LEFT ? -1 : 1;
		session.moveGui(backSign * 130, 0, 290);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		var before = session.snapshot().radial().pointer();
		session.scrollRows(1, 300);
		assertEquals("a", session.snapshot().inventory().selectedKey());
		assertEquals(before, session.snapshot().radial().pointer());
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(310));
	}

	@ParameterizedTest
	@CsvSource({"false, LEFT, 0", "true, LEFT, 0", "false, RIGHT, 0", "true, RIGHT, 0",
		"false, LEFT, 1", "true, LEFT, 1", "false, RIGHT, 1", "true, RIGHT, 1"})
	void centeredListReleaseSelectsCurrentRowExactlyOnceRegardlessOfHoverOrParentSide(boolean hover,
		InventoryListModel.Side backSide, int scrollRows) {
		var session = openedList(hover, backSide);
		session.scrollRows(scrollRows, 290);
		String expectedKey = scrollRows == 0 ? "a" : "b";
		assertEquals(expectedKey, session.snapshot().inventory().selectedKey());
		var intent = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(300));
		assertEquals("opaque:" + expectedKey, intent.reference());
		assertEquals("attention", intent.mainType().id());
		assertEquals("attention", intent.itemType().id());
		assertFalse(session.snapshot().active());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(301));
	}

	@Test
	void partialOrderingFreezesOnScrollCountOnlyNeverReordersAndZeroStays() {
		var target = target("ordinary", "entity_block", true);
		var session = openedList(false, new Content());
		session.updateContent(inventory(target, 2, false, List.of(row("d", 100L))), 280);
		assertEquals(List.of("d", "a", "b", "c"), session.snapshot().inventory().entries().stream().map(InventoryListModel.Entry::key).toList());
		session.updateContent(inventory(target, 3, false, List.of(row("c", 999L), row("a", 0L))), 290);
		assertEquals(List.of("d", "a", "b", "c"), session.snapshot().inventory().entries().stream().map(InventoryListModel.Entry::key).toList());
		session.scrollRows(1, 300);
		session.updateContent(inventory(target, 4, false, List.of(row("e", 2000L), row("f", 3000L))), 310);
		assertEquals(List.of("d", "a", "b", "c", "f", "e"), session.snapshot().inventory().entries().stream().map(InventoryListModel.Entry::key).toList());
		assertEquals(0L, session.snapshot().inventoryView().rows().get(1).count());
	}

	@Test
	void listBackHoverOwnsRowsAndPopsOnlyOneLevelWithoutCascade() {
		var session = openedList(true, new Content());
		var list = session.snapshot().inventory();
		double back = list.direction().back() == InventoryListModel.Side.LEFT ? -1 : 1;
		session.moveGui(back * 180, 0, 290);
		session.scrollRows(2, 300); session.moveGui(0, 150, 310);
		assertEquals(list.selectedKey(), session.snapshot().inventory().selectedKey());
		session.tick(415);
		assertEquals(new SpatialController.DwellWindow(current(session).menuId() + ":back", 290, 250),
			session.snapshot().radial().dwellWindow());
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.tick(540);
		assertFalse(current(session).menuId().endsWith(":inventory"));
		int depth = session.snapshot().radial().menus().size();
		session.tick(5000);
		assertEquals(depth, session.snapshot().radial().menus().size());
	}

	@Test
	void listBackHoverLeaveAllowsScrollingAgainWithoutHiddenRemainder() {
		var session = openedList(true, new Content());
		double back = session.snapshot().inventory().direction().back() == InventoryListModel.Side.LEFT ? -1 : 1;
		session.moveGui(back * 180, 0, 290);
		session.scrollRows(2, 300);
		session.moveGui(-back * 180, 0, 310);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		assertNull(session.snapshot().radial().dwellWindow());
		session.scrollRows(1, 320);
		assertEquals("b", session.snapshot().inventory().selectedKey());
	}

	@Test
	void unavailableResetAndLifecycleFencesDiscardOldReferencesAndLateData() {
		Content port = new Content();
		var session = openedList(false, port);
		var target = target("ordinary", "entity_block", true);
		var wrong = new SpatialSelectorSession.ContentProjection<String>(
			new SpatialSelectorSession.ContentFence(31, 42, 999, "ordinary"), 10, false, Status.READY, List.of(), null);
		assertFalse(session.updateContent(wrong, 290));
		assertFalse(session.updateContent(inventory(target, 1, false, List.of(row("evil", 999L))), 290));
		assertTrue(session.updateContent(new SpatialSelectorSession.ContentProjection<>(fence(target), 2, true,
			Status.UNAVAILABLE, List.of(), null), 300));
		assertFalse(session.snapshot().inventory().open());
		assertTrue(session.snapshot().inventoryView().rows().isEmpty());
		session.abort();
		int reads = port.reads;
		port.next = inventory(target, 3, false, List.of(row("late", 5L)));
		session.tick(400);
		assertEquals(reads, port.reads, "abort does not poll/restore content");
		assertFalse(session.updateContent(port.next, 401));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(402));
	}

	@Test
	void ordinaryBlockWithoutFrozenFaceCannotEnterInventoryEvenIfPortOffersRows() {
		var target = target("ordinary", "entity_block", false);
		Content port = new Content(); port.next = inventory(target, 1, false, List.of(row("a", 5L)));
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		var choice = current(session).choices().stream().filter(value -> !value.back()).findFirst().orElseThrow();
		assertTrue(choice.disabled());
		focus(session, choice.id(), 150); session.tick(500);
		assertFalse(session.snapshot().inventory().open());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(501));
	}

	@Test
	void missingCountStaysUnknownWhileExplicitZeroRemainsSelectable() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		var session = openedList(false, port);
		session.updateContent(inventory(target, 2, true, List.of(row("unknown", null), row("zero", 0L))), 290);
		var view = session.snapshot().inventoryView();
		assertEquals(List.of("zero", "unknown"), view.rows().stream().map(value -> value.key()).toList());
		assertEquals(0L, view.rows().getFirst().count());
		assertNull(view.rows().getLast().count());
		var intent = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(300));
		assertEquals("opaque:zero", intent.reference());
	}

	@Test
	void newBatchWhileItemOpenUsesSameLogicalRowAnchorAndRevokedItemTypeCannotRelease() {
		var target = target("ordinary", "entity_block", true);
		var session = openedList(false, new Content());
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		session.moveGui(forward * 200, 0, 290);
		finishForwardDwell(session, 290);
		double anchor = current(session).parentOrigin().y();
		session.updateContent(inventory(target, 2, false, List.of(row("new", 1000L))), 420);
		assertEquals("a", session.snapshot().inventoryView().retainedRowKey());
		assertEquals(1, session.snapshot().inventory().selectedIndex());
		assertEquals(anchor, current(session).parentOrigin().y(), 1e-9);
		assertEquals(anchor, GEOMETRY.layout(session.snapshot().inventoryView()).rowCenterY(session.snapshot().inventory().selectedIndex()), 1e-9);
		String menu = current(session).menuId();
		focus(session, menu + ":request", 430);
		var narrowed = new SpatialSelectorSession.InventoryPreview<String>("inventory", Status.UPDATING, List.of(),
			List.of(ping("attention")), ping("attention"));
		session.updateContent(new SpatialSelectorSession.ContentProjection<>(fence(target), 3, false, Status.UPDATING, List.of(), narrowed), 440);
		assertFalse(current(session).choices().stream().anyMatch(choice -> choice.id().equals(menu + ":request")));
		@NotNull SelectorIntent<@NotNull String> result = session.releaseIntent(441);
		if (result instanceof SelectorIntent.SelectInventory<String> item) assertEquals("attention", item.itemType().id());
		else assertInstanceOf(SelectorIntent.None.class, result);
	}

	@Test
	void hoverReturnFromItemToListPreservesSelectionWithoutCascading() {
		var session = openedList(true, new Content());
		session.scrollRows(1, 280);
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		session.moveGui(forward * 200, 0, 290);
		finishForwardDwell(session, 290);
		var back = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		focus(session, back.id(), 420);
		session.tick(545);
		assertEquals(new SpatialController.DwellWindow(back.id(), 420, 250), session.snapshot().radial().dwellWindow());
		session.tick(670);
		assertTrue(current(session).menuId().endsWith(":inventory"));
		assertEquals("b", session.snapshot().inventory().selectedKey());
		session.tick(2000); session.moveGui(0, 0, 2001); session.tick(3000);
		assertTrue(current(session).menuId().endsWith(":inventory"));
		session.moveGui(forward * 200, 0, 3010);
		finishForwardDwell(session, 3010);
		assertFalse(current(session).menuId().endsWith(":inventory"));
		var reenteredBack = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		focus(session, reenteredBack.id(), 3140); session.tick(3390);
		assertTrue(current(session).menuId().endsWith(":inventory"), "deliberate forward stroke and Back reentry rearm one return");
	}

	@Test
	void viewportCorrectionCannotRearmHeldItemBackOnListButPhysicalLeaveCan() {
		var session = openedList(true, new Content());
		session.scrollRows(1, 280);
		session.moveGui(200, 0, 290);
		finishForwardDwell(session, 290);
		var back = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		focus(session, back.id(), 420);
		session.tick(670);
		String listMenu = current(session).menuId();
		assertTrue(listMenu.endsWith(":inventory"));
		assertFalse(session.snapshot().inventoryView().backAffordance().focused(), "item return rebases list to its center");
		session.tick(680);
		double axis = session.snapshot().inventory().axisX();
		session.constrainPointer(new SpatialController.Viewport(1, 201, -axis - 0.5, -0.5), 681);
		session.moveGui(-130, 0, 682); // raw edge travel cannot physically leave the item Back latch
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.tick(950);
		assertEquals(listMenu, current(session).menuId(), "synthetic list focus must not cascade to content");
		assertNull(session.snapshot().radial().dwellWindow());
		session.constrainPointer(new SpatialController.Viewport(1200, 201, -axis, -0.5), 960);
		session.tick(1211);
		assertEquals(listMenu, current(session).menuId(), "projection-only leave must not release the held item-Back latch");
		session.moveGui(1, 0, 1220);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused(), "effective physical leave releases the list block");
		session.moveGui(-181, 0, 1230);
		assertEquals(axis - 180, session.snapshot().radial().pointer().x());
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.tick(1479);
		assertEquals(listMenu, current(session).menuId());
		session.tick(1480);
		assertTrue(current(session).menuId().endsWith(":content"), "physical re-entry and full dwell pop exactly one level");
	}

	@Test
	void inventoryBordersFollowLiveDirectAnnotationAndLoseColorWhenAttentionIsNotAuthorized() {
		var target = target("ordinary", "entity_block", true);
		var request = ping("request");
		for (boolean enabled : List.of(false, true)) {
			var port = new Content();
			port.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.UPDATING, List.of(),
				new SpatialSelectorSession.InventoryPreview<>("inventory", Status.UNKNOWN,
					List.of(new SpatialSelectorSession.InventoryRow<>("a", "Unknown count", null, "minecraft:stone", Status.INCOMPLETE, "opaque:a")),
					List.of(request), request));
			var session = enabled ? session(target, Map.of(), false, port) : sessionOff(target, false, port);
			session.open(0); enter(session, "content", 10);
			String id = current(session).choices().stream().filter(c -> c.id().endsWith(":inventory")).findFirst().orElseThrow().id();
			enter(session, id, 150);
			var row = session.snapshot().inventoryView().rows().getFirst();
			assertTrue(row.quality().grey());
			if (enabled) {
				assertEquals(request.outlineColor(), row.outlineColor());
				var intent = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(300));
				assertEquals("request", intent.itemType().id());
				assertEquals("attention", intent.mainType().id(), "row color is independent of whole-marker default");
			} else {
				assertNull(row.outlineColor(), "OFF cannot invent Attention permission");
				assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(300));
			}
		}
	}

	@Test
	void inventoryBorderUpdatesWithAnnotationAuthorityWithoutChangingSelection() {
		var session = openedList(false, new Content());
		var target = target("ordinary", "entity_block", true);
		var prior = session.snapshot().inventory();
		var request = ping("request");
		session.updateContent(new SpatialSelectorSession.ContentProjection<>(fence(target), 2, false, Status.UPDATING, List.of(),
			new SpatialSelectorSession.InventoryPreview<String>("inventory", Status.UNKNOWN, List.of(), List.of(request), request)), 280);
		assertEquals(prior.selectedKey(), session.snapshot().inventory().selectedKey());
		assertTrue(session.snapshot().inventoryView().rows().stream().allMatch(row -> row.outlineColor().equals(request.outlineColor())));
		session.updateContent(new SpatialSelectorSession.ContentProjection<>(fence(target), 3, false, Status.UPDATING, List.of(),
			new SpatialSelectorSession.InventoryPreview<String>("inventory", Status.UNKNOWN, List.of(), List.of(), null)), 281);
		assertTrue(session.snapshot().inventoryView().rows().stream().allMatch(row -> row.outlineColor() == null));
		assertFalse(session.snapshot().inventoryView().selectedRowCommittable());
	}

	@Test
	void localActionsHaveDistinctNonGreyRoleColorsAndNavigationKeepsNoActionColor() {
		var session = session(target("ordinary", "block", true), Map.of(), false, new Content());
		session.open(0);
		var root = current(session);
		var colors = new java.util.HashSet<Integer>();
		colors.add(root.choices().stream().filter(c -> c.id().equals("cancel-marker")).findFirst().orElseThrow().outlineColor());
		assertNull(root.choices().stream().filter(c -> c.id().equals("settings")).findFirst().orElseThrow().outlineColor());
		enter(session, "settings", 10);
		for (var choice : current(session).choices()) {
			if (choice.back()) { assertNull(choice.outlineColor()); continue; }
			assertNotNull(choice.outlineColor());
			assertTrue(colors.add(choice.outlineColor()), "each local action has its own role color");
			assertNotEquals((choice.outlineColor() >> 16) & 255, choice.outlineColor() & 255, "not grey");
			assertTrue(choice.action().startsWith("settings:"), "no synthetic Ping Type action");
		}
		assertEquals(4, colors.size());
	}

	@Test
	void inventoryEnteredLeftOfParentUsesRightBackAndLeftForward() {
		var session = openedList(false, InventoryListModel.Side.RIGHT);
		assertEquals(InventoryListModel.Side.RIGHT, session.snapshot().inventory().direction().back());
		assertEquals(InventoryListModel.Side.LEFT, session.snapshot().inventory().direction().forward());
		double axis = session.snapshot().inventory().axisX();
		session.moveGui(-200, 0, 290);
		finishForwardDwell(session, 290);
		var item = current(session);
		assertTrue(item.origin().x() < axis, "item submenu opens on frozen forward side");
		var back = item.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		session.constrainPointer(new SpatialController.Viewport(1200, 201, -item.origin().x(), -item.origin().y()), 415);
		focus(session, back.id(), 420);
		assertEquals(back.id(), session.snapshot().radial().focusId(),
			"the centered item projection keeps the Back sector reachable");
		session.tick(540);
		assertTrue(current(session).menuId().endsWith(":inventory"));
		session.moveGui(-1, 0, 545); // physical leave after the held item Back
		session.moveGui(201, 0, 550);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.tick(550 + session.snapshot().settings().effectiveBackDwellMillis());
		assertFalse(current(session).menuId().endsWith(":inventory"), "right-side Back dwell returns to content");
	}

	@Test
	void inputAdapterDrivesFacadeWithoutCreatingOpeningOrScaleWarpTrail() {
		var session = session(target("ordinary", "entity", false), Map.of(), false, new Content());
		session.open(0);
		var input = new NativeSelectorInput(session);
		var frame = new NativeSelectorInput.Frame(7, 1200, 800, 600, 400, true, false);
		input.open(); input.onMove(7, 800, 500, frame, 1);
		assertEquals(1, session.snapshot().radial().trail().size());
		input.onMove(7, 800, 400, frame, 2);
		assertEquals(new SpatialController.Point(0, -50), session.snapshot().radial().pointer());
		var rescaled = new NativeSelectorInput.Frame(7, 1200, 800, 300, 200, true, false);
		input.onMove(7, 200, 200, rescaled, 3);
		assertEquals(new SpatialController.Point(0, -50), session.snapshot().radial().pointer());
		assertEquals(2, session.snapshot().radial().trail().size());
		var intent = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(4));
		assertEquals("danger", intent.pingType().id());
	}

	@Test
	void opaquePropertyKeysCannotAliasAnotherPropertyAnnotationAction() {
		var target = target("ordinary", "entity", false);
		Content port = new Content();
		var health = PresentationPropertyRef.root("pingforit:basic", "pingforit:health");
		var other = PresentationPropertyRef.root("pingforit:basic", "pingforit:other");
		port.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY, List.of(
			new SpatialSelectorSession.Property("health", "first", health, new PresentationValue.NumberValue(7),
				List.of(ping("attention"), ping("danger")), ping("attention")),
			new SpatialSelectorSession.Property("health:danger", "second", other, new PresentationValue.NumberValue(9),
				List.of(ping("attention")), ping("attention"))), null);
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		String first = current(session).choices().stream().filter(choice -> "first".equals(choice.label())).findFirst().orElseThrow().id();
		enter(session, first, 150); focus(session, first + ":danger", 290);
		var intent = assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(291));
		assertEquals(health, intent.property().ref());
		assertEquals("danger", intent.property().pingTypeId());
	}

	private static SpatialSelectorSession.Property blockStateProperty(String id, String key, String state) {
		return new SpatialSelectorSession.Property(id, id,
			new PresentationPropertyRef("pingforit:basic", "minecraft:block.state", List.of(key)),
			new PresentationValue.Text(state), List.of(ping("attention"), ping("danger")), ping("attention"), List.of("block-state"));
	}

	private static SpatialSelectorSession.ContentProjection<String> blockStateProjection(
		SpatialSelectorSession.CapturedTarget target, List<SpatialSelectorSession.Property> properties) {
		return new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY, properties, null,
			List.of(new SpatialSelectorSession.ContentGroup(List.of("block-state"), "state-label")));
	}

	@Test
	void contentGroupIsAPureNavigationParentWhileUnrelatedRowsKeepTheirActions() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		port.next = blockStateProjection(target, List.of(
			blockStateProperty("snowy", "snowy", "false"),
			new SpatialSelectorSession.Property("other", "other",
				PresentationPropertyRef.root("pingforit:basic", "pingforit:other"), new PresentationValue.NumberValue(1),
				List.of(ping("attention")), ping("attention")),
			blockStateProperty("lit", "lit", "true")));
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		var top = current(session).choices();
		assertEquals(List.of("state-label", "other", "pingforit.spatial.back"),
			top.stream().map(SpatialController.ChoiceView::label).toList());
		assertTrue(top.getFirst().branch());
		assertNull(top.getFirst().action(), "the group parent must not ping the whole record");
		assertNotNull(top.get(1).action(), "an unrelated top-level row keeps its established action");
		focus(session, top.getFirst().id(), 150);
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(151),
			"releasing the focused group parent itself commits nothing");
	}

	@Test
	void groupedMemberChildrenKeepTheirOwnRefOldValueAndTypedDefaultRelease() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		port.next = blockStateProjection(target, List.of(
			blockStateProperty("snowy", "snowy", "false"), blockStateProperty("lit", "lit", "true")));
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		String parent = current(session).choices().stream().filter(choice -> !choice.back()).findFirst().orElseThrow().id();
		enter(session, parent, 150);
		var children = current(session).choices().stream().filter(choice -> !choice.back()).toList();
		assertEquals(List.of("snowy", "lit"), children.stream().map(SpatialController.ChoiceView::label).toList());
		assertEquals(ping("attention").outlineColor(), children.getFirst().outlineColor(),
			"a grouped member row keeps its default Ping Type outline color");
		var snowy = children.getFirst();
		focus(session, snowy.id(), 300);
		var intent = assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(301));
		assertEquals(new PresentationPropertyRef("pingforit:basic", "minecraft:block.state", List.of("snowy")), intent.property().ref());
		assertEquals(new PresentationValue.Text("false"), intent.property().observedValue());
		assertEquals("attention", intent.property().pingTypeId());
		assertEquals(target.resolvedTarget().targetType().defaultPingType(), intent.mainType());
	}

	@Test
	void groupBackNavigationReturnsOneLevelAndKeepsTheSiblingChoices() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		port.next = blockStateProjection(target, List.of(
			blockStateProperty("snowy", "snowy", "false"), blockStateProperty("lit", "lit", "true")));
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		String parent = current(session).choices().stream().filter(choice -> !choice.back()).findFirst().orElseThrow().id();
		enter(session, parent, 150);
		String back = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow().id();
		focus(session, back, 200); session.tick(400);
		assertTrue(current(session).menuId().endsWith(":content"), "Back returns one level to the content menu");
		assertEquals(parent, current(session).choices().stream().filter(choice -> !choice.back()).findFirst().orElseThrow().id(),
			"the group parent keeps its identity after the return");
	}

	@Test
	void declaredGroupWithoutAnyMemberChoiceIsOmittedInsteadOfDeadSelectableRoot() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		port.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY,
			List.of(new SpatialSelectorSession.Property("other", "other",
				PresentationPropertyRef.root("pingforit:basic", "pingforit:other"), new PresentationValue.NumberValue(1),
				List.of(ping("attention")), ping("attention"))),
			null, List.of(new SpatialSelectorSession.ContentGroup(List.of("block-state"), "state-label")));
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		assertEquals(List.of("other", "pingforit.spatial.back"),
			current(session).choices().stream().map(SpatialController.ChoiceView::label).toList(),
			"an empty declared group leaves no focusable parent row");
	}

	@Test
	void nestedGroupPathRendersSubgroupsUnderTheirDeclaredParent() {
		var target = target("ordinary", "entity_block", true);
		List<String> create = List.of("create"), stress = List.of("create", "stress");
		Content port = new Content();
		port.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY, List.of(
			new SpatialSelectorSession.Property("speed", "speed",
				PresentationPropertyRef.root("create:presentation", "create:kinetic.speed"), new PresentationValue.NumberValue(64),
				List.of(ping("attention")), ping("attention"), create),
			new SpatialSelectorSession.Property("stress", "stress",
				PresentationPropertyRef.root("create:presentation", "create:kinetic.stress"), new PresentationValue.NumberValue(4),
				List.of(ping("attention")), ping("attention"), stress)),
			null, List.of(new SpatialSelectorSession.ContentGroup(create, "create-label"),
				new SpatialSelectorSession.ContentGroup(stress, "stress-label")));
		var session = session(target, Map.of(), false, port);
		session.open(0); enter(session, "content", 10);
		String createParent = current(session).choices().stream().filter(choice -> !choice.back()).findFirst().orElseThrow().id();
		enter(session, createParent, 150);
		var children = current(session).choices().stream().filter(choice -> !choice.back()).toList();
		assertEquals(List.of("speed", "stress-label"), children.stream().map(SpatialController.ChoiceView::label).toList());
		enter(session, children.getLast().id(), 300);
		var stressChild = current(session).choices().stream().filter(choice -> !choice.back()).findFirst().orElseThrow();
		assertEquals("stress", stressChild.label());
		focus(session, stressChild.id(), 450);
		var intent = assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(451));
		assertEquals("create:kinetic.stress", intent.property().ref().fieldId());
		assertEquals(new PresentationValue.NumberValue(4), intent.property().observedValue());
	}

	@Test
	void propertyGroupPathWithoutItsDeclaredChainIsRejected() {
		var target = target("ordinary", "entity_block", true);
		assertThrows(IllegalArgumentException.class, () -> new SpatialSelectorSession.ContentProjection<>(fence(target), 1,
			false, Status.READY, List.of(blockStateProperty("snowy", "snowy", "false")), null, List.of()));
	}

	private static SpatialSelectorSession<String> liveSession(nx.pingwheel.common.interaction.InteractionToken token, Object level) {
		var ordinary = target("ordinary", "entity", false);
		var session = new SpatialSelectorSession<String>(ordinary, Map.of(), settings(false),
			new SpatialSelectorSession.ContentFence(token.sequence(), 42, 53, "ordinary"), new Content(), GEOMETRY);
		session.beginLivePrecise(token, level); session.open(0); enter(session, "precise", 10);
		return session;
	}
	private static PreciseCaptureRefresh.Published publication(nx.pingwheel.common.interaction.InteractionToken token,
		Object level, long revision, int x, boolean available) {
		return publication(token, level, revision, x, available, PreciseCaptureRefreshTest.candidate(false, x));
	}
	private static PreciseCaptureRefresh.Published publication(nx.pingwheel.common.interaction.InteractionToken token,
		Object level, long revision, int x, boolean available, Candidate blockCandidate) {
		var inputs = new PreciseCaptureRefresh.Inputs(token, level,
			new nx.pingwheel.common.interaction.CapturedRay(new WorldVector(x, 2, 3), new WorldVector(1, 0, 0)),
			nx.pingwheel.common.math.RaycastPolicy.from(false, false, false), 10, 100);
		var slots = new java.util.EnumMap<nx.pingwheel.common.interaction.candidate.PreciseTargetType, PreciseCaptureRefresh.Slot>(
			nx.pingwheel.common.interaction.candidate.PreciseTargetType.class);
		for (var type : nx.pingwheel.common.interaction.candidate.PreciseTargetType.values()) {
			var outcome = type == nx.pingwheel.common.interaction.candidate.PreciseTargetType.BLOCK && available
				? PreciseCaptureRefresh.Outcome.available(blockCandidate) : PreciseCaptureRefresh.Outcome.missing();
			slots.put(type, new PreciseCaptureRefresh.Slot(revision, inputs, outcome));
		}
		return new PreciseCaptureRefresh.Published(revision, revision, inputs, slots);
	}

	@Test void aPaintedSystemCursorPageNeverSubstitutesForAnAcknowledgedPreciseLeaf() {
		@NotNull var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin();
		@NotNull Object level = new Object();
		@NotNull SpatialSelectorSession<@NotNull String> session = systemSession(token.sequence());
		session.beginLivePrecise(token, level);
		assertTrue(session.open(0));
		@NotNull Viewport root = new Viewport(400, 300, 0, 0);
		session.applySystemCursor(root, new CursorSample(160, 190, false, false), 1);
		session.markPresented(session.snapshot(), Set.of("precise"));
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(2));
		assertTrue(session.updatePrecise(publication(token, level, 1, 10, true), 3));
		SpatialController.@NotNull ChoiceView block = current(session).choices().stream()
			.filter(choice -> choice.id().equals("precise:block")).findFirst().orElseThrow();
		double radians = Math.toRadians(block.startDegrees() + block.spanDegrees() / 2);
		@NotNull Viewport centered = new Viewport(400, 300, 40, -40);
		session.applySystemCursor(centered, new CursorSample(200 + 80 * Math.sin(radians), 150 - 80 * Math.cos(radians), true, true), 4);
		assertEquals(block.id(), current(session).focusId());
		assertTrue(session.markPresented(session.snapshot(), Set.of()).isEmpty());
		assertTrue(session.onPaintedPage());
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(5));
		@NotNull var painted = session.markPresented(session.snapshot(), Set.of(block.id())).orElseThrow();
		assertTrue(session.updatePrecise(publication(token, level, 2, 20, true), 6));
		assertTrue(session.onPaintedPage());
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(7));
		@NotNull var intent = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(7));
		assertSame(painted.choices().get(block.id()), intent.candidate());
		assertEquals(1, intent.presentationRevision());
	}

	@Test void livePrecisePressRequiresTheLastPaintedLeafEvenWhenItsInstalledStateIsTheOpposite() {
		@NotNull var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin();
		@NotNull Object level = new Object();
		@NotNull var ordinary = target("ordinary", "entity", false);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(ordinary, Map.of(),
			controls(WheelControlMode.LEFT_CLICK_ONLY, true).snapshot(), new SpatialSelectorSession.ContentFence(token.sequence(), 42, 53,
				"ordinary"), new Content(), GEOMETRY);
		session.beginLivePrecise(token, level);
		assertTrue(session.open(0));
		session.moveGui(-20, 20, 1);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(2));
		assertTrue(session.updatePrecise(publication(token, level, 1, 10, true), 3));
		focus(session, "precise:block", 4);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(5));
		assertTrue(session.updatePrecise(publication(token, level, 2, 20, false), 6));
		session.markPresented(session.snapshot(), java.util.Set.of("precise:block")).orElseThrow();
		assertTrue(session.updatePrecise(publication(token, level, 3, 30, true), 7));
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(8));
		@NotNull var painted = session.markPresented(session.snapshot(), java.util.Set.of("precise:block")).orElseThrow();
		assertTrue(session.updatePrecise(publication(token, level, 4, 40, false), 9));
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(10));
		assertTrue(session.isPreciseBranchActive());
		@NotNull var intent = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(10));
		assertSame(painted.choices().get("precise:block"), intent.candidate());
		assertEquals(3, intent.presentationRevision());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(11));
	}

	@Test void liveReplacementPreservesSlotFocusOriginTypedColorAndPaintedPayloadRatherThanInstalledTarget() {
		var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin(); Object level = new Object();
		var session = liveSession(token, level);
		assertTrue(session.isPreciseBranchActive());
		assertTrue(session.updatePrecise(publication(token, level, 1, 10, true), 140));
		focus(session, "precise:block", 150);
		var before = current(session); var frame = session.snapshot();
		var painted = session.markPresented(frame, java.util.Set.of("precise:block")).orElseThrow();
		var targetA = painted.choices().get("precise:block");
		assertEquals(ping("attention").outlineColor(), before.choices().stream().filter(choice -> choice.id().equals("precise:block"))
			.findFirst().orElseThrow().outlineColor());
		assertTrue(session.updatePrecise(publication(token, level, 2, 20, true), 160));
		assertEquals(before.origin(), current(session).origin()); assertEquals("precise:block", current(session).focusId());
		assertNotEquals(targetA.candidateId(), session.snapshot().preciseFrame().choices().get("precise:block").candidateId());
		var intent = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(170));
		assertSame(targetA, intent.candidate()); assertEquals(1, intent.presentationRevision());
		assertEquals(nx.pingwheel.common.interaction.state.SelectorReleaseProposal.Admission.PRECISE_PRESENTED, intent.admission());
		assertEquals(new WorldVector(10, 2, 3), painted.contexts().get(targetA.candidateId()).ray().origin());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(171));
	}

	@Test void liveInstalledWithoutPaintCannotReleaseAndDisabledPaintClearsOlderSelectableVersion() {
		for (boolean firstPaint : List.of(false, true)) {
			var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin(); Object level = new Object();
			var session = liveSession(token, level);
			session.updatePrecise(publication(token, level, 1, 10, true), 140); focus(session, "precise:block", 150);
			if (firstPaint) {
				session.markPresented(session.snapshot(), java.util.Set.of("precise:block"));
				session.updatePrecise(publication(token, level, 2, 20, false), 160);
				assertTrue(session.markPresented(session.snapshot(), java.util.Set.of("precise:block")).orElseThrow().choices().isEmpty());
			}
			assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(170));
		}
	}

	@ParameterizedTest
	@CsvSource({"EAST", "NONE"})
	void livePreciseExternalBlockCandidateKeepsItsProviderLocalFace(String observedFace) {
		Optional<BlockFace> face = "NONE".equals(observedFace) ? Optional.empty() : Optional.of(BlockFace.valueOf(observedFace));
		var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin(); Object level = new Object();
		var session = liveSession(token, level);
		var candidate = externalCandidate(10, face);
		assertTrue(session.updatePrecise(publication(token, level, 1, 10, true, candidate), 140));
		var installed = session.snapshot().preciseFrame().choices().get("precise:block");
		assertNotNull(installed);
		assertEquals(candidate.resolvedTarget(), installed.resolvedTarget());
		assertEquals(face, installed.face());
		focus(session, "precise:block", 150);
		var painted = session.markPresented(session.snapshot(), java.util.Set.of("precise:block")).orElseThrow();
		var intent = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(160));
		assertSame(painted.choices().get("precise:block"), intent.candidate());
		assertEquals(face, intent.candidate().face());
		assertEquals(new WorldVector(10, 2, 3), painted.contexts().get(intent.candidate().candidateId()).ray().origin(),
			"the painted context keeps the live ray");
	}

	@Test void unpaintedIncompleteReplacementKeepsLastPaintedSelectablePayloadButEmptyAckCannotAuthorize() {
		var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin(); Object level = new Object();
		var session = liveSession(token, level);
		session.updatePrecise(publication(token, level, 1, 10, true), 140); focus(session, "precise:block", 150);
		assertTrue(session.markPresented(session.snapshot(), java.util.Set.of()).isEmpty());
		var painted = session.markPresented(session.snapshot(), java.util.Set.of("precise:block")).orElseThrow();
		session.updatePrecise(publication(token, level, 2, 20, false), 160);
		var intent = assertInstanceOf(SelectorIntent.CreateTarget.class, session.releaseIntent(170));
		assertSame(painted.choices().get("precise:block"), intent.candidate());
	}

	@Test void livePublicationAndPaintFencesRejectDuplicateWrongTokenWrongLevelAndEndedSession() {
		var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin(); Object level = new Object();
		var session = liveSession(token, level);
		assertTrue(session.updatePrecise(publication(token, level, 2, 20, true), 140));
		assertFalse(session.updatePrecise(publication(token, level, 2, 99, true), 141));
		assertFalse(session.updatePrecise(publication(token, level, 1, 99, true), 142));
		assertFalse(session.updatePrecise(publication(new nx.pingwheel.common.interaction.ActiveInteraction().begin(), level, 3, 99, true), 143));
		assertFalse(session.updatePrecise(publication(token, new Object(), 3, 99, true), 144));
		var old = session.snapshot(); session.updatePrecise(publication(token, level, 3, 30, true), 145); session.snapshot();
		assertTrue(session.markPresented(old, java.util.Set.of("precise:block")).isEmpty());
		session.abort(); assertFalse(session.updatePrecise(publication(token, level, 4, 40, true), 146));
		assertTrue(session.markPresented(old, java.util.Set.of("precise:block")).isEmpty());
	}

	@Test void preciseDeadzoneAfterPaintRemainsSilentNoAction() {
		var token = new nx.pingwheel.common.interaction.ActiveInteraction().begin(); Object level = new Object();
		var session = liveSession(token, level);
		session.updatePrecise(publication(token, level, 1, 10, true), 140);
		session.markPresented(session.snapshot(), java.util.Set.of("precise:block"));
		assertNull(current(session).focusId());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(150));
	}

	/** The retained Content frame directly under an active inventory surface. */
	private static SpatialController.MenuView retainedParent(SpatialSelectorSession<?> session) {
		var menus = session.snapshot().radial().menus();
		return menus.get(menus.size() - 2);
	}

	/** The frozen InventoryDisplay slot-centre bearing read from the retained parent frame. */
	private static double inventorySlotBearing(SpatialController.MenuView parent) {
		var inventory = parent.choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow();
		return inventory.startDegrees() + inventory.spanDegrees() / 2.0;
	}

	@ParameterizedTest
	@CsvSource({"false, LEFT", "true, LEFT", "false, RIGHT", "true, RIGHT"})
	void listSideBackUserReturnKeepsThePointerAtTheTriggerAndMovesTheParentCentreThere(boolean hover,
		InventoryListModel.Side backSide) {
		var session = openedList(hover, backSide);
		var before = session.snapshot().radial().pointer();
		double backSign = backSide == InventoryListModel.Side.LEFT ? -1.0 : 1.0;
		double travel = GEOMETRY.width() / 2 + session.snapshot().settings().stroke() + 1;
		var trigger = session.snapshot().viewport().confine(new SpatialController.Point(before.x() + backSign * travel, before.y()));
		session.moveGui(backSign * travel, 0, 290);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused(), "Back hover precedes the return");
		session.tick(290 + session.snapshot().settings().effectiveBackDwellMillis());
		var returned = session.snapshot().radial();
		var parent = current(session);
		assertTrue(parent.menuId().endsWith(":content"), "exactly one level returns to Content");
		assertFalse(session.snapshot().inventory().open());
		assertEquals(trigger, returned.pointer(), "the user return leaves the pointer at the trigger");
		assertEquals(trigger, parent.origin(), "the returned parent is rigidly translated to the pointer");
		assertNull(returned.focusId(), "the shared centre is inside the frozen deadzone");
		assertEquals(List.of(returned.pointer()), returned.trail(), "the return seeds exactly one trail point");
		session.tick(5000); session.tick(6000);
		assertEquals(parent.menuId(), current(session).menuId(), "stationary frames cannot reopen the list or navigate");
		assertFalse(session.snapshot().inventory().open());
		assertNull(session.snapshot().radial().dwellWindow());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(6001),
			"a deadzone release abandons instead of repeating the previous direction");
		assertFalse(session.snapshot().active());
	}

	@Test
	void returnedListCentreRequiresAFullFreshStrokeBeforeTheInventoryReopens() {
		var session = openedList(false, InventoryListModel.Side.LEFT);
		session.moveGui(-200, 0, 290);
		session.tick(410);
		assertTrue(current(session).menuId().endsWith(":content"));
		var parent = current(session);
		// The list pointer was at the screen top. Make the full radial stroke
		// reachable before checking the post-return fresh-stroke requirement.
		session.constrainPointer(new SpatialController.Viewport(1200, 1200, -parent.origin().x(), -parent.origin().y()), 411);
		double bearing = inventorySlotBearing(parent);
		double stroke = session.snapshot().settings().stroke();
		long dwell = session.snapshot().settings().dwellMillis();
		moveTo(session, parent.origin(), bearing, stroke - 1.0, 420);
		session.tick(420 + dwell + 1);
		assertEquals(parent.menuId(), current(session).menuId(), "a partial new stroke cannot pay the pop's fresh-stroke fence");
		assertFalse(session.snapshot().inventory().open());
		moveTo(session, parent.origin(), bearing, stroke + 1e-6, 550);
		session.tick(550 + dwell + 1);
		assertTrue(current(session).menuId().endsWith(":inventory"));
		assertTrue(session.snapshot().inventory().open(), "a full deliberate stroke plus dwell reopens the list");
	}

	@Test
	void listUserReturnNeverUsesTheOldCircumferenceEvenUnderDistantProjection() {
		var session = openedList(false, new Content());
		session.constrainPointer(new SpatialController.Viewport(100, 100, -300, 0), 280);
		var pointer = session.snapshot().radial().pointer();
		var trigger = session.snapshot().viewport().confine(new SpatialController.Point(pointer.x() - 200, pointer.y()));
		session.moveGui(-200, 0, 290);
		session.tick(410);
		assertTrue(current(session).menuId().endsWith(":content"));
		assertFalse(session.snapshot().inventory().open());
		var returned = session.snapshot().radial();
		var parent = current(session);
		assertEquals(trigger, returned.pointer(), "the user return leaves the pointer at the trigger");
		assertEquals(trigger, parent.origin(), "the retained parent is rigidly translated to the pointer");
		assertNull(returned.focusId(), "the shared centre is inside the frozen deadzone");
		assertEquals(List.of(returned.pointer()), returned.trail(), "the pop seeds exactly one point");
		// No pending circumference placement exists: a later projection change
		// re-confines the pointer normally instead of chasing the old slot.
		session.constrainPointer(new SpatialController.Viewport(100, 100, -180, 0), 420);
		assertEquals(229.0, session.snapshot().radial().pointer().x(), 1e-9,
			"the pointer never warps to the old inventory-slot circumference");
	}

	@Test
	void programmaticItemRevocationDoesNotTranslateRetainedOrigins() {
		var target = target("ordinary", "entity_block", true);
		var session = openedList(false, new Content());
		var contentBefore = retainedParent(session);
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		session.moveGui(forward * 200, 0, 290);
		finishForwardDwell(session, 290);

		assertTrue(session.updateContent(inventory(target, 2, true, List.of(row("other", 5L))), 420));

		var contentAfter = retainedParent(session);
		assertEquals(contentBefore.menuId(), contentAfter.menuId());
		assertEquals(contentBefore.origin(), contentAfter.origin(), "a programmatic pop applies no rigid translation");
		assertTrue(current(session).menuId().endsWith(":inventory"));
		assertTrue(session.snapshot().inventory().open());
		assertEquals("other", session.snapshot().inventory().selectedKey());
		assertEquals(current(session).origin().x(), session.snapshot().inventory().axisX(), 1e-9,
			"a reopened list takes the unchanged menu origin instead of a user-return translation");
	}

	@Test
	void freshPhysicalMovementAfterAUserReturnContinuesFromTheReturnedCentre() {
		var session = openedList(false, new Content());
		session.constrainPointer(new SpatialController.Viewport(100, 100, -180, 0), 280);
		var pointer = session.snapshot().radial().pointer();
		var trigger = session.snapshot().viewport().confine(new SpatialController.Point(pointer.x() - 200, pointer.y()));
		session.moveGui(-200, 0, 290);
		session.tick(410);
		assertTrue(current(session).menuId().endsWith(":content"));
		assertEquals(trigger, session.snapshot().radial().pointer());
		session.moveGui(10, 0, 411);
		assertEquals(trigger.x() + 10.0, session.snapshot().radial().pointer().x(), 1e-9,
			"fresh physical movement continues from the returned centre");
		assertNull(session.snapshot().radial().focusId(),
			"the small movement stays inside the deadzone around the returned parent");
	}

	@Test
	void contentIntentOffTurnsAPropertyIntoAnAttentionLeafWithTheWholeMarkerDefault() {
		var target = target("ordinary", "dropped_item", false);
		Content port = new Content();
		var ref = PresentationPropertyRef.root("pingforit:basic", "pingforit:health");
		port.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY,
			List.of(new SpatialSelectorSession.Property("health", "health", ref, new PresentationValue.NumberValue(7.5),
				List.of(ping("attention"), ping("danger")), ping("attention"))), null);
		var session = sessionOff(target, false, port);
		session.open(0); enter(session, "content", 10);
		var choice = current(session).choices().stream().filter(value -> !value.back()).findFirst().orElseThrow();
		assertFalse(choice.branch(), "OFF keeps no property intent branch");
		assertNotNull(choice.action());
		assertEquals(ping("attention").outlineColor(), choice.outlineColor(), "the Attention border is kept");
		focus(session, choice.id(), 150);
		var intent = assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(151));
		assertEquals(ref, intent.property().ref());
		assertEquals(new PresentationValue.NumberValue(7.5), intent.property().observedValue());
		assertEquals("attention", intent.property().pingTypeId());
		assertEquals("loot", intent.mainType().id(), "the whole-marker Target-Type default stays unchanged");
	}

	@Test
	void contentIntentOffDisablesPropertiesWithoutAuthorizedAttentionInsteadOfFallingBack() {
		var target = target("ordinary", "entity", false);
		Content port = new Content();
		port.next = new SpatialSelectorSession.ContentProjection<>(fence(target), 1, false, Status.READY, List.of(
			new SpatialSelectorSession.Property("danger-only", "danger-only",
				PresentationPropertyRef.root("pingforit:basic", "pingforit:danger"), new PresentationValue.NumberValue(1),
				List.of(ping("danger")), ping("danger")),
			new SpatialSelectorSession.Property("empty", "empty",
				PresentationPropertyRef.root("pingforit:basic", "pingforit:empty"), new PresentationValue.NumberValue(2),
				List.of(), null)), null);
		var session = sessionOff(target, false, port);
		session.open(0); enter(session, "content", 10);
		var choices = current(session).choices().stream().filter(value -> !value.back()).toList();
		assertEquals(2, choices.size());
		for (var choice : choices) {
			assertTrue(choice.disabled(), choice.id());
			assertNull(choice.action(), "no fallback annotation is invented");
		}
		focus(session, choices.getFirst().id(), 150);
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(151));
	}

	@Test
	void contentIntentOffDirectListReleaseUsesAttentionAndKeepsTheWholeMarkerDefault() {
		var target = target("ordinary", "dropped_item", false);
		Content port = new Content();
		port.next = inventory(target, 1, false, List.of(row("a", 50L)));
		var session = sessionOff(target, false, port);
		session.open(0); enter(session, "content", 10);
		String id = current(session).choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		enter(session, id, 150);
		assertTrue(session.snapshot().inventory().open());
		var view = session.snapshot().inventoryView();
		assertNull(view.retainedRowKey());
		assertFalse(view.forwardAvailable(), "OFF has no item Forward entry or hint");
		assertTrue(view.selectedRowCommittable(), "direct release is still eligible under OFF");
		assertEquals(ping("attention").outlineColor(), view.rows().getFirst().outlineColor(),
			"row border follows the item annotation, not the whole-marker Loot type");
		var intent = assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(300));
		assertEquals("opaque:a", intent.reference());
		assertEquals("attention", intent.itemType().id());
		assertEquals("loot", intent.mainType().id(), "the whole-marker Loot default is preserved");
	}

	@Test
	void contentIntentOffForwardStrokeNeverOpensAnItemSubmenu() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		port.next = inventory(target, 1, false, List.of(row("a", 50L)));
		var session = sessionOff(target, false, port);
		session.open(0); enter(session, "content", 10);
		String id = current(session).choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		enter(session, id, 150);
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		session.moveGui(forward * 200, 0, 290);
		session.tick(290 + session.snapshot().settings().dwellMillis());
		assertTrue(current(session).menuId().endsWith(":inventory"), "the frozen OFF toggle keeps Forward inert");
		assertFalse(session.snapshot().inventoryView().forwardAvailable());
		assertTrue(session.snapshot().inventory().open());
	}

	@Test
	void contentIntentOnExposesForwardAndTheFrozenRetainedRowKey() {
		var session = openedList(false, new Content());
		var listView = session.snapshot().inventoryView();
		assertNull(listView.retainedRowKey());
		assertTrue(listView.forwardAvailable());
		assertTrue(listView.selectedRowCommittable());
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		session.moveGui(forward * 200, 0, 290);
		finishForwardDwell(session, 290);
		var itemView = session.snapshot().inventoryView();
		assertEquals("a", itemView.retainedRowKey(), "the frozen item key is exposed while its submenu is active");
		assertEquals(3, itemView.rows().size(), "the full window stays in the paint model");
		assertFalse(itemView.forwardAvailable());
		assertFalse(itemView.selectedRowCommittable(), "direct list release is not active behind the item submenu");
	}

	@Test
	void backFocusRemovesOnlyCommittabilityNotTheForwardAffordance() {
		var session = openedList(false, new Content());
		double back = session.snapshot().inventory().direction().back() == InventoryListModel.Side.LEFT ? -1 : 1;
		session.moveGui(back * 130, 0, 290);
		var view = session.snapshot().inventoryView();
		assertTrue(view.backAffordance().focused());
		assertTrue(view.forwardAvailable(), "Back focus alone does not remove the Forward hint");
		assertFalse(view.selectedRowCommittable(), "Back focus makes direct release ineligible");
	}

	@Test
	void emptySelectionIsNeverCommittableInEitherMode() {
		var target = target("ordinary", "entity_block", true);
		Content port = new Content();
		port.next = inventory(target, 1, false, List.of());
		var session = sessionOff(target, false, port);
		session.open(0); enter(session, "content", 10);
		String id = current(session).choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		enter(session, id, 150);
		var view = session.snapshot().inventoryView();
		assertTrue(session.snapshot().inventory().open());
		assertNull(view.retainedRowKey());
		assertFalse(view.forwardAvailable());
		assertFalse(view.selectedRowCommittable(), "an empty list is never committable");
	}

	@Test
	void capacityRelayoutCannotRearmTheSharedHeldBackBlockAfterAnItemReturn() {
		var session = openedList(true, new Content());
		session.moveGui(200, 0, 290);
		finishForwardDwell(session, 290);
		var back = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		focus(session, back.id(), 420); session.tick(670);
		String listMenu = current(session).menuId();
		assertTrue(listMenu.endsWith(":inventory"));
		var before = session.snapshot();
		session.updateListGeometry(new SpatialSelectorSession.ListGeometry(1, 64, 26, 22, 15, 70), 680);
		assertEquals(before.radial(), session.snapshot().radial(), "capacity-only relayout is not physical leave input");
		double backSign = session.snapshot().inventory().direction().back() == InventoryListModel.Side.LEFT ? -1 : 1;
		session.moveGui(backSign * 70, 0, 690); // 38 exterior pixels: below the stroke, but not a physical leave.
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(backSign * 60, 0, 700); session.tick(1000);
		assertEquals(listMenu, current(session).menuId(), "entering Back while the shared block is held cannot cascade");
		session.moveGui(-backSign * 130, 0, 1010);
		session.moveGui(backSign * 130, 0, 1020); session.tick(1270);
		assertTrue(current(session).menuId().endsWith(":content"), "a deliberate physical leave/reentry still permits one return");
	}

	@Test
	void itemClearanceUpdateRepositionsTheActiveItemAndIsInertBeforeEntry() {
		var session = openedList(false, new Content());
		session.updateItemClearance(120, 290); // before entry: caches only
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		double rowAnchorY = session.snapshot().inventory().glideBaseY();
		session.moveGui(forward * 200, 0, 291);
		finishForwardDwell(session, 291);
		var item = current(session);
		assertTrue(item.menuId().contains(":item:"));
		double axis = session.snapshot().inventory().axisX();
		assertEquals(axis + forward * (GEOMETRY.width() / 2 + 120), item.origin().x(), 1e-9,
			"entry uses the prepared clearance metric");
		assertEquals(rowAnchorY + 120, item.origin().y(), 1e-9,
			"entry adds the prepared clearance below the row anchor");
		assertEquals(new SpatialController.Point(axis, rowAnchorY), item.parentOrigin(),
			"the selected row remains the return origin");
		assertEquals(List.of(item.origin()), session.snapshot().radial().trail(),
			"entry reseeds the trail at the item origin without a joining stroke");
		var pointer = session.snapshot().radial().pointer();
		var trail = session.snapshot().radial().trail();

		session.updateItemClearance(160, 420);
		var moved = current(session);
		assertTrue(moved.menuId().contains(":item:"));
		assertEquals(axis + forward * (GEOMETRY.width() / 2 + 160), moved.origin().x(), 1e-9);
		assertEquals(rowAnchorY + 160, moved.origin().y(), 1e-9,
			"the updated clearance moves the origin down by the same amount");
		assertEquals(new SpatialController.Point(axis, rowAnchorY), moved.parentOrigin(),
			"the frozen row anchor is kept");
		assertEquals(pointer, session.snapshot().radial().pointer(), "a pure metric update moves no pointer");
		assertEquals(trail, session.snapshot().radial().trail(), "a pure metric update adds no trail");
		assertNull(session.snapshot().radial().dwellWindow(), "a pure metric update pays no hover travel");

		var stable = session.snapshot().radial();
		session.updateItemClearance(160, 421);
		assertEquals(stable, session.snapshot().radial(), "an unchanged metric is inert");
		assertThrows(IllegalArgumentException.class, () -> session.updateItemClearance(0.0, 422));
		assertThrows(IllegalArgumentException.class, () -> session.updateItemClearance(Double.NaN, 423));
		assertThrows(IllegalArgumentException.class, () -> session.updateItemClearance(Double.POSITIVE_INFINITY, 424));
	}

	@Test
	void itemSubmenuBackReturnStaysOnTheListWithoutAContentReturnPlacement() {
		var session = openedList(false, new Content());
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		session.moveGui(forward * 200, 0, 290);
		finishForwardDwell(session, 290);
		var back = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		focus(session, back.id(), 420);
		var beforeReturn = session.snapshot().radial().pointer();
		session.tick(420 + session.snapshot().settings().dwellMillis() + 1);
		assertTrue(current(session).menuId().endsWith(":inventory"));
		assertEquals(beforeReturn.x(), session.snapshot().radial().pointer().x(),
			"the item Back return keeps X and synchronizes Y to the retained option");
		assertEquals(-100, session.snapshot().radial().pointer().y(), 1e-9);
		assertTrue(session.snapshot().inventory().open());
	}

	@Test
	void inventoryPathActiveCoversTheListAndItemSubmenuAndEndsAtContent() {
		var session = openedList(false, new Content());
		assertTrue(session.inventoryPathActive());
		double forward = session.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		session.moveGui(forward * 200, 0, 290);
		finishForwardDwell(session, 290);
		assertTrue(session.inventoryPathActive(), "an item submenu remains on the inventory path");

		var back = current(session).choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		focus(session, back.id(), 420);
		session.tick(420 + session.snapshot().settings().dwellMillis() + 1);
		assertTrue(current(session).menuId().endsWith(":inventory"));
		assertTrue(session.inventoryPathActive(), "item Back returns to the list");

		double backSign = session.snapshot().inventory().direction().back() == InventoryListModel.Side.LEFT ? -1 : 1;
		session.moveGui(-backSign, 0, 690); // physically leave held item Back before focusing list Back
		session.moveGui(backSign * 201, 0, 700);
		session.tick(700 + session.snapshot().settings().effectiveBackDwellMillis());
		assertFalse(session.inventoryPathActive(), "leaving the list for Content ends the inventory path");
	}
}
