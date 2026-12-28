package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import nx.pingwheel.common.client.spatial.NativeSelectorInput.CursorRead;
import nx.pingwheel.common.client.spatial.NativeSelectorInput.CursorSample;
import nx.pingwheel.common.client.spatial.NativeSelectorInput.Frame;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.domain.BlockFace;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.render.SpatialInventoryView.Status;

import static org.junit.jupiter.api.Assertions.*;

@NotNullByDefault
class NativeSelectorInputTest {
	private static final class Sink implements NativeSelectorInput.Sink {
		final List<SpatialController.Point> moves = new ArrayList<>();
		final List<Double> rows = new ArrayList<>();
		int pauses;
		long page;
		public void moveGui(double x, double y, long now) { moves.add(new SpatialController.Point(x, y)); }
		public void scrollRows(double delta, long now) { rows.add(delta); }
		@Override public void pauseSystemCursor() { pauses++; }
		@Override public long pageGeneration() { return page; }
	}
	private static NativeSelectorInput.Frame frame(int width, int guiWidth, boolean focused, boolean grabbed) {
		return new NativeSelectorInput.Frame(7, width, 800, guiWidth, 400, focused, grabbed);
	}
	private static SpatialSelectorSettings navigationPreferences() {
		var preferences = new SpatialSelectorSettings();
		// Only establish the branch-entry geometry and timing used by these scenarios.
		preferences.setDeadzone(18);
		preferences.setStroke(50);
		preferences.setDwellMillis(120);
		return preferences;
	}

	@Test void systemPositionComesFromThePollButOnlyRealCallbacksSupplyOneShotAxisEvidence() {
		@NotNull Sink sink = new Sink();
		@NotNull NativeSelectorInput input = new NativeSelectorInput(sink);
		@NotNull Frame current = new Frame(7, 1200, 800, 400, 400, true, false);
		@NotNull CursorRead center = new CursorRead(600, 400, true, false);
		assertNull(input.sampleSystemCursor(current, center));
		input.open(true);
		input.prime(100, 20, current);
		assertEquals(new CursorSample(200, 200, false, false), input.sampleSystemCursor(current, center));
		input.onMove(7, 100, 20, current, 0); // delayed restore callback, but GLFW is still at center
		assertEquals(new CursorSample(200, 200, false, false), input.sampleSystemCursor(current, center));
		assertFalse(input.onMove(8, 700, 410, current, 1));
		assertTrue(input.onMove(7, 601.5, 400, current, 2));
		assertTrue(input.onMove(7, 601.5, 400, current, 3));
		@NotNull CursorRead polled = new CursorRead(604.5, 401, true, false);
		assertEquals(new CursorSample(201.5, 200.5, true, false), input.sampleSystemCursor(current, polled));
		assertEquals(new CursorSample(201.5, 200.5, false, false), input.sampleSystemCursor(current, polled));
		input.onMove(7, 604.5, 402, current, 4);
		input.onMove(7, 609, 402, current, 5);
		assertEquals(new CursorSample(203, 201, true, true),
			input.sampleSystemCursor(current, new CursorRead(609, 402, true, false)));
		assertTrue(sink.moves.isEmpty(), "the system cursor never also drives virtual deltas");
		input.release();
		assertNull(input.sampleSystemCursor(current, polled));
		input.open(false);
		input.prime(600, 400, current);
		input.onCursorBoundary(7, false);
		assertNull(input.sampleSystemCursor(current, center));
		input.onMove(7, 606, 390, current, 6);
		assertEquals(List.of(new SpatialController.Point(2, -5)), sink.moves);
	}

	@Test void aLivePollCanLeadTheMatchingCallbackOnEachAxisButEachStepCountsOnlyOnce() {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(new Sink());
		@NotNull Frame current = frame(1200, 600, true, false);
		@NotNull CursorRead ahead = new CursorRead(610, 408, true, false);
		@NotNull CursorSample still = new CursorSample(305, 204, false, false);
		input.open(true);
		assertNotNull(input.sampleSystemCursor(current, new CursorRead(600, 400, true, false)));
		assertEquals(still, input.sampleSystemCursor(current, ahead), "use the new hit immediately, without motion");
		assertFalse(input.onMove(8, 610, 408, current, 1));
		assertTrue(input.onMove(7, 605, 400, current, 2));
		assertEquals(still, input.sampleSystemCursor(current, ahead), "neither callback matches the stationary poll");
		input.onMove(7, 610, 400, current, 3);
		assertEquals(new CursorSample(305, 204, true, false), input.sampleSystemCursor(current, ahead));
		input.onMove(7, 610, 400, current, 4);
		assertEquals(still, input.sampleSystemCursor(current, ahead));
		input.onMove(7, 610, 408, current, 5);
		assertEquals(new CursorSample(305, 204, false, true), input.sampleSystemCursor(current, ahead));
		input.onMove(7, 610, 408, current, 6);
		assertEquals(still, input.sampleSystemCursor(current, ahead));
	}

	@Test void delayedEvidenceCanCoalesceWithContinuedTravelButNotWithAReversal() {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(new Sink());
		@NotNull Frame current = frame(1200, 600, true, false);
		input.open(true);
		assertNotNull(input.sampleSystemCursor(current, new CursorRead(600, 400, true, false)));
		assertEquals(new CursorSample(301, 202, false, false),
			input.sampleSystemCursor(current, new CursorRead(602, 404, true, false)));
		input.onMove(7, 602, 404, current, 1);
		@NotNull CursorRead next = new CursorRead(610, 402, true, false);
		assertEquals(new CursorSample(305, 201, true, false), input.sampleSystemCursor(current, next));
		input.onMove(7, 610, 402, current, 2);
		assertEquals(new CursorSample(305, 201, false, true), input.sampleSystemCursor(current, next));
		assertEquals(new CursorSample(305, 201, false, false), input.sampleSystemCursor(current, next));
	}

	@ParameterizedTest @ValueSource(strings = {"warp", "display", "resize", "boundary", "invalid read", "invalid move", "page"})
	void delayedCallbacksCannotConfirmStepsFromBeforeAnInterruption(@NotNull String interruption) {
		@NotNull Sink sink = new Sink();
		@NotNull NativeSelectorInput input = new NativeSelectorInput(sink);
		@NotNull Frame current = frame(1200, 600, true, false);
		@NotNull CursorRead ahead = new CursorRead(610, 408, true, false);
		input.open(true);
		assertNotNull(input.sampleSystemCursor(current, new CursorRead(600, 400, true, false)));
		assertEquals(new CursorSample(305, 204, false, false), input.sampleSystemCursor(current, ahead));
		switch (interruption) {
			case "warp" -> input.prime(610, 408, current);
			case "display" -> input.discardSystemCursorMotion();
			case "resize" -> current = frame(1400, 700, true, false);
			case "boundary" -> {
				input.onCursorBoundary(7, false);
				input.onCursorBoundary(7, true);
			}
			case "invalid read" -> assertNull(input.sampleSystemCursor(current, null));
			case "invalid move" -> input.onMove(7, -1, 408, current, 1);
			case "page" -> sink.page++;
			default -> fail(interruption);
		}
		input.onMove(7, 610, 408, current, 2);
		assertEquals(new CursorSample(305, 204, false, false), input.sampleSystemCursor(current, ahead));
		input.onMove(7, 612, 410, current, 3);
		assertEquals(new CursorSample(306, 205, true, true),
			input.sampleSystemCursor(current, new CursorRead(612, 410, true, false)));
	}

	@Test void onlySystemPositionsUseTheFractionalHudProjectionRatherThanTheCeiledLayout() {
		@NotNull Sink sink = new Sink();
		@NotNull NativeSelectorInput input = new NativeSelectorInput(sink);
		@NotNull Frame current = Frame.fromDisplay(7, 1920, 1077, 480, 270, 1920, 1077, 4, true, false, true).orElseThrow();
		input.open(true);
		assertEquals(new CursorSample(240, 158.75, false, false),
			input.sampleSystemCursor(current, new CursorRead(960, 635, true, false)));
		input.release();
		input.open(false);
		input.prime(0, 0, current);
		input.onMove(7, 1920, 1077, current, 1);
		assertEquals(List.of(new SpatialController.Point(480, 270)), sink.moves);
	}

	@Test void highDpiWindowCenterMapsToTheCenterOfTheFloatHudProjectionOnBothAxes() {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(new Sink());
		@NotNull Frame current = Frame.fromDisplay(7, 1280, 719, 854, 480, 2560, 1438, 3, true, false, true).orElseThrow();
		input.open(true);
		// At 2x pixel density the center is framebuffer pixel (1280, 719), in a 3x HUD projection.
		assertEquals(new CursorSample(426.66666f, 239.66667f, false, false),
			input.sampleSystemCursor(current, new CursorRead(640, 359.5, true, false)));
	}

	@ParameterizedTest @CsvSource({"0, 1077, 4", "1920, 0, 4", "1920, 1077, 0", "1920, 1077, NaN", "1920, 1077, Infinity"})
	void unavailableFramebufferOrScaleCannotProduceAnInputFrame(int width, int height, double scale) {
		assertTrue(Frame.fromDisplay(7, 1920, 1077, 480, 270, width, height, scale, true, false, true).isEmpty());
	}

	@Test void systemSamplesNeverReuseAnInvalidOrUnownedPosition() {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(new Sink());
		@NotNull Frame current = frame(1200, 600, true, false);
		@NotNull CursorRead valid = new CursorRead(0, 0, true, false);
		input.open(true);
		assertEquals(new CursorSample(0, 0, false, false), input.sampleSystemCursor(current, valid));
		for (@NotNull CursorRead bad : List.of(new CursorRead(20, 10, false, false),
			new CursorRead(-0.01, 0, true, false), new CursorRead(0, -0.01, true, false),
			new CursorRead(1200, 10, true, false), new CursorRead(50, 800, true, false),
			new CursorRead(Double.NaN, 10, true, false), new CursorRead(10, Double.POSITIVE_INFINITY, true, false))) {
			input.onMove(7, 10, 15, current, 1);
			assertNull(input.sampleSystemCursor(current, bad));
			assertTrue(input.ownsInput());
			assertEquals(new CursorSample(0, 0, false, false), input.sampleSystemCursor(current, valid));
		}
		assertNull(input.sampleSystemCursor(current, null));
		for (@NotNull Frame invalid : List.of(frame(1200, 600, false, false), frame(1200, 600, true, true),
			new Frame(7, 1200, 800, 600, 400, true, false, false), new Frame(0, 1200, 800, 600, 400, true, false))) {
			assertNull(input.sampleSystemCursor(invalid, valid));
		}
		assertEquals(new CursorSample(599.95, 399.95, false, false),
			input.sampleSystemCursor(current, new CursorRead(1199.9, 799.9, true, false)));
	}

	@Test void exitAndImmediateReturnResizeAndWarpDiscardPendingMovementWithoutWaitingForAnotherPoll() {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(new Sink());
		@NotNull Frame current = frame(1200, 600, true, false);
		@NotNull CursorRead read = new CursorRead(600, 400, true, false);
		input.open(true);
		assertNotNull(input.sampleSystemCursor(current, read));
		input.onMove(7, 601, 403, current, 1);
		input.onCursorBoundary(7, false);
		input.onCursorBoundary(7, true);
		input.onMove(7, 100, 200, current, 2);
		assertEquals(new CursorSample(50, 100, false, false),
			input.sampleSystemCursor(current, new CursorRead(100, 200, true, false)));
		input.onMove(7, 100, 204, current, 3);
		input.onCursorBoundary(8, false);
		assertEquals(new CursorSample(50, 102, false, true),
			input.sampleSystemCursor(current, new CursorRead(100, 204, true, false)));
		input.onMove(7, 110, 204, current, 4);
		@NotNull Frame resized = new Frame(7, 1800, 1600, 600, 400, true, false);
		assertEquals(new CursorSample(200, 100, false, false), input.sampleSystemCursor(resized, read));
		input.onMove(7, 690, 550, resized, 5);
		input.prime(600, 400, resized);
		assertEquals(new CursorSample(200, 100, false, false), input.sampleSystemCursor(resized, read));
		input.onCursorBoundary(7, false);
		assertNull(input.sampleSystemCursor(resized, read), "a stale hovered poll cannot undo the leave callback");
		input.onCursorBoundary(7, true);
		assertEquals(new CursorSample(200, 100, false, false), input.sampleSystemCursor(resized, read));
	}

	@Test void waylandRequiresANewOwnedInBoundsMoveOnOpenAndEveryEntryEvenBetweenPolls() {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(new Sink());
		@NotNull Frame current = frame(1200, 600, true, false);
		@NotNull CursorRead cached = new CursorRead(600, 400, true, true);
		input.open(true);
		input.prime(600, 400, current);
		assertNull(input.sampleSystemCursor(current, cached));
		input.onMove(8, 605, 410, current, 1);
		input.onMove(7, -1, 410, current, 2);
		input.onMove(7, 605, Double.NaN, current, 3);
		assertNull(input.sampleSystemCursor(current, cached));
		input.onMove(7, 600, 400, current, 4);
		assertEquals(new CursorSample(300, 200, false, false), input.sampleSystemCursor(current, cached));
		input.onMove(7, 601, 410, current, 5);
		input.onCursorBoundary(7, false);
		input.onMove(7, 602, 410, current, 6);
		input.onCursorBoundary(7, true);
		assertNull(input.sampleSystemCursor(current, cached));
		input.onMove(7, 100, 20, current, 7);
		@NotNull CursorRead fresh = new CursorRead(100, 20, true, true);
		assertEquals(new CursorSample(50, 10, false, false), input.sampleSystemCursor(current, fresh));
		@NotNull Frame rescaled = frame(1200, 300, true, false);
		assertEquals(new CursorSample(25, 10, false, false), input.sampleSystemCursor(rescaled, fresh));
		assertNull(input.sampleSystemCursor(rescaled, new CursorRead(100, 20, false, true)));
		assertNull(input.sampleSystemCursor(rescaled, fresh));
		input.onMove(7, 100, 20, rescaled, 8);
		assertNotNull(input.sampleSystemCursor(rescaled, fresh));
		input.rePrime();
		assertNull(input.sampleSystemCursor(rescaled, fresh));
	}

	@Test void displayNotificationDiscardsBothAxesWithoutGrantingOrRevokingWaylandFreshness() {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(new Sink());
		@NotNull Frame current = frame(1200, 600, true, false);
		@NotNull CursorRead read = new CursorRead(600, 400, true, true);
		input.open(true);
		input.discardSystemCursorMotion();
		assertNull(input.sampleSystemCursor(current, read));
		input.onMove(7, 600, 400, current, 1);
		assertNotNull(input.sampleSystemCursor(current, read));
		input.onMove(7, 602, 404, current, 2);
		input.discardSystemCursorMotion();
		assertEquals(new CursorSample(301, 202, false, false),
			input.sampleSystemCursor(current, new CursorRead(602, 404, true, true)));
		input.onMove(7, 603, 404, current, 3);
		assertEquals(new CursorSample(301.5, 202, true, false),
			input.sampleSystemCursor(current, new CursorRead(603, 404, true, true)), "horizontal motion cannot revive the discarded Y");
		input.discardSystemCursorMotion();
		input.onMove(7, 600, 400, current, 4);
		assertEquals(new CursorSample(300, 200, true, true), input.sampleSystemCursor(current, read));
	}

	@Test void aPageChangeFencesTheDepartedStepButTheNextPollCanLeadItsCallback() {
		@NotNull Sink sink = new Sink();
		@NotNull NativeSelectorInput input = new NativeSelectorInput(sink);
		@NotNull Frame current = frame(1200, 600, true, false);
		input.open(true);
		assertNotNull(input.sampleSystemCursor(current, new CursorRead(600, 400, true, false)));
		input.onMove(7, 610, 400, current, 1);
		sink.page++;
		assertEquals(new CursorSample(305, 200, false, false),
			input.sampleSystemCursor(current, new CursorRead(610, 400, true, false)));
		@NotNull CursorRead next = new CursorRead(610, 408, true, false);
		assertEquals(new CursorSample(305, 204, false, false), input.sampleSystemCursor(current, next));
		input.onMove(7, 610, 408, current, 2);
		assertEquals(new CursorSample(305, 204, false, true), input.sampleSystemCursor(current, next));
	}

	@ParameterizedTest @CsvSource({"-1,400", "1200,400", "600,-1", "600,800", "NaN,400", "600,Infinity"})
	void onlyOwnedInvalidSystemMotionPausesImmediatelyAndInBoundsMotionCanResume(double x, double y) {
		@NotNull Sink sink = new Sink();
		@NotNull NativeSelectorInput input = new NativeSelectorInput(sink);
		@NotNull Frame current = frame(1200, 600, true, false);
		@NotNull CursorRead read = new CursorRead(600, 400, true, true);
		input.open(true);
		assertFalse(input.onMove(7, x, y, new Frame(7, 1200, 800, 600, 400, true, false, false), 0));
		input.onMove(7, 600, 400, current, 1);
		assertNotNull(input.sampleSystemCursor(current, read));
		assertFalse(input.onMove(8, x, y, current, 2));
		assertEquals(0, sink.pauses);
		assertNotNull(input.sampleSystemCursor(current, read));
		assertTrue(input.onMove(7, x, y, current, 3));
		assertEquals(1, sink.pauses, "pause at the callback, not the next poll");
		assertTrue(input.ownsInput());
		assertNull(input.sampleSystemCursor(current, read));
		input.onMove(7, 600, 400, current, 4);
		assertEquals(new CursorSample(300, 200, false, false), input.sampleSystemCursor(current, read));
		assertTrue(sink.moves.isEmpty());
	}

	@Test void nativeOwnershipGatesMovementAndEveryScrollWithoutChangingVanillaCapture() {
		Sink sink = new Sink(); NativeSelectorInput input = new NativeSelectorInput(sink); input.open();
		var owned = frame(1200, 600, true, false);
		input.prime(600, 400, owned); input.onMove(7, 620, 410, owned, 1);
		var handoff = new NativeSelectorInput.Frame(7, 1200, 800, 600, 400, true, false, false);
		assertFalse(input.onMove(7, -4000, 3000, handoff, 2));
		assertFalse(input.onScroll(7, 4, 0, handoff, 3)); assertFalse(input.onScroll(7, 0, 1, handoff, 4));
		input.prime(-4000, 3000, owned); input.onMove(7, -3980, 3010, owned, 5);
		assertEquals(List.of(new SpatialController.Point(10, 5), new SpatialController.Point(10, 5)), sink.moves);
		assertTrue(sink.rows.isEmpty());
	}

	@Test
	void onlyAcceptedSuccessiveWindowPositionsBecomeGuiTravel() {
		Sink sink = new Sink();
		NativeSelectorInput input = new NativeSelectorInput(sink);
		var frame = frame(1200, 600, true, false);
		assertFalse(input.onMove(7, 400, 300, frame, 0));
		input.open();
		assertFalse(input.onMove(8, 900, 900, frame, 1));
		assertTrue(input.onMove(7, 400, 300, frame, 2));
		assertTrue(sink.moves.isEmpty(), "opening/cursor warp primes without travel");
		input.onMove(8, 10000, 10000, frame, 3);
		input.onMove(7, 420, 310, frame, 4);
		assertEquals(List.of(new SpatialController.Point(10, 5)), sink.moves);
	}

	@Test
	void resizeScaleCaptureFocusAndReopenReprimeWithoutPhantomTravel() {
		Sink sink = new Sink();
		NativeSelectorInput input = new NativeSelectorInput(sink);
		input.open();
		input.onMove(7, 100, 100, frame(1000, 500, true, false), 0);
		input.onMove(7, 900, 900, frame(1000, 250, true, false), 1);
		input.onMove(7, 700, 700, frame(1400, 250, true, false), 2);
		input.synchronize(frame(1400, 250, true, true));
		assertFalse(input.onMove(7, 10000, 10000, frame(1400, 250, true, true), 3));
		input.onMove(7, 500, 500, frame(1400, 250, true, false), 4);
		input.synchronize(frame(1400, 250, false, false));
		input.onMove(7, 800, 800, frame(1400, 250, true, false), 5);
		input.release(); input.open();
		input.onMove(7, 900, 900, frame(1400, 250, true, false), 6);
		input.rePrime();
		input.onMove(7, 100, 100, frame(1400, 250, true, false), 7);
		assertTrue(sink.moves.isEmpty());
		input.onMove(7, 114, 108, frame(1400, 250, true, false), 8);
		assertEquals(new SpatialController.Point(2.5, 4), sink.moves.getFirst());
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> openMappedList(@NotNull SpatialSelectorSettings preferences,
		int rowHeight) {
		SpatialSelectorSession.@NotNull CapturedTarget target = new SpatialSelectorSession.CapturedTarget("ordinary", new ResolvedTarget(
			new Target.BlockTarget("minecraft:overworld", 1, 2, 3, "minecraft:chest"),
			TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow()), Optional.of(BlockFace.NORTH), Optional.empty());
		SpatialSelectorSession.@NotNull ContentFence fence = new SpatialSelectorSession.ContentFence(31, 42, 53, "ordinary");
		@NotNull PingType attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
		SpatialSelectorSession.@NotNull InventoryPreview<@NotNull String> preview = new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY,
			List.of(new SpatialSelectorSession.InventoryRow<>("a", "a", 3L, "minecraft:stone", Status.READY, "opaque:a"),
				new SpatialSelectorSession.InventoryRow<>("b", "b", 2L, "minecraft:stone", Status.READY, "opaque:b"),
				new SpatialSelectorSession.InventoryRow<>("c", "c", 1L, "minecraft:stone", Status.READY, "opaque:c")),
			List.of(attention), attention);
		preferences.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		preferences.setVirtualPointerSensitivity(BigDecimal.ONE);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(target, Map.of(), preferences.snapshot(), fence,
			(ignored, requestedFence) -> new SpatialSelectorSession.ContentProjection<>(fence, 1, false, Status.READY, List.of(), preview),
			new SpatialSelectorSession.ListGeometry(3, 180, 17, rowHeight, 19, 85));
		session.open(0);
		session.moveGui(100, -100, 1);
		session.tick(121);
		session.moveGui(100, 0, 122);
		session.tick(242);
		assertTrue(session.snapshot().inventory().open());
		return session;
	}

	@ParameterizedTest @CsvSource({"0, a", "0.25, a", "1, b"})
	void wheelPositionChangesInvalidateTurnsEvenWithoutAYProjection(double rows, @NotNull String key) {
		@NotNull SpatialSelectorSettings preferences = navigationPreferences();
		preferences.setGestureAwarenessEnabled(true);
		preferences.setContentIntentEnabled(true);
		@NotNull SpatialSelectorSession<@NotNull String> session = openMappedList(preferences, 20);
		assertNull(session.snapshot().viewport());
		NativeSelectorInput.@NotNull Frame frame = frame(1200, 600, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(600, 400, frame);
		input.onMove(7, 880, 400, frame, 250); // 90 to the edge, 50 to the stroke.
		SpatialController.@NotNull Point corner = java.util.Objects.requireNonNull(session.snapshot().radial().pointer());
		if (rows != 0) assertTrue(input.onScroll(7, 0, -rows, frame, 275));
		assertEquals(corner, session.snapshot().radial().pointer(), "no viewport means no pointer alignment");
		assertEquals(key, session.snapshot().inventory().selectedKey());
		input.onMove(7, 880, 424, frame, 300);
		if (rows != 0) {
			assertFalse(session.isItemActive(), "the old stroke cannot fund a turn after a wheel displacement");
			session.tick(394);
			assertFalse(session.isItemActive(), "even a fractional step inside one row restarts Entry Dwell");
			session.tick(395);
		}
		assertEquals(key, session.snapshot().inventoryView().retainedRowKey());
	}

	private static @NotNull Stream<@NotNull Arguments> mappedNativeHalfSteps() {
		// Absolute native positions, starting with the baseline. At 3×, 22 pixels cover a third of the
		// full-size row height (the a/b tie). At 1× they cover the full height (the b/c tie).
		return Stream.of(
			Arguments.of(201, 3, -50, "b", List.of(300.0, 322.0)),
			Arguments.of(201, 3, -50, "b", IntStream.rangeClosed(300, 322).asDoubleStream().boxed().toList()),
			Arguments.of(201, 3, -50, "a", List.of(300.0, Math.nextDown(322.0))),
			Arguments.of(360, 3, -90.25, "b", List.of(0.0, 22.0)),
			Arguments.of(360, 3, -90.25, "b", List.of(0.0, 3.0, 22.0)),
			Arguments.of(360, 3, -90.25, "b", IntStream.rangeClosed(0, 22).asDoubleStream().boxed().toList()),
			Arguments.of(360, 3, -90.25, "a", List.of(0.0, Math.nextDown(22.0))),
			Arguments.of(720, 1, 179.25, "c", List.of(0.0, 22.0)),
			Arguments.of(720, 1, 179.25, "c", List.of(0.0, 9.0, 22.0)));
	}

	@ParameterizedTest @MethodSource("mappedNativeHalfSteps")
	void nativeSplitsPreserveMappedHalfStepsAndTheirUpperNeighborOnRelease(int height, int scale, double tieY,
		@NotNull String key, @NotNull @Unmodifiable List<@NotNull Double> positions) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openMappedList(navigationPreferences(), 22);
		session.constrainPointer(new SpatialController.Viewport(600, height, -200, height % 2 == 0 ? 0 : -0.5), 243);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 600 * scale, height * scale, 600, height, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		long now = 300;
		for (double y : positions) assertTrue(input.onMove(7, 300 * scale, y, frame, now++));
		long releaseAt = now;
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		double center = hit.inventoryView().mapping().center();
		assertAll("logical Y = " + hit.radial().pointer().y(),
			() -> assertEquals(tieY, hit.radial().pointer().y(), 1e-9),
			() -> {
				if (key.equals("a")) assertTrue(center < 0.5, "the native neighbor is genuinely short of the tie");
				else assertEquals(scale == 3 ? 0.5 : 1.5, center);
			},
			() -> assertEquals(key, hit.inventory().selectedKey()),
			() -> assertEquals("opaque:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(releaseAt)).reference()));
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> moveAfterOneWheelStep(int rows, int scale, int splitAt, double endY) {
		@NotNull SpatialSelectorSession<@NotNull String> session = SpatialSelectorSessionTest.projectedMappedList(rows, 360, 24, -240);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 640 * scale, 360 * scale, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(0, 0, frame);
		assertTrue(input.onScroll(7, 0, -1, frame, 1001));
		assertEquals("r1", session.snapshot().inventory().selectedKey());
		if (splitAt != 0) assertTrue(input.onMove(7, 0, splitAt, frame, 1011));
		assertTrue(input.onMove(7, 0, endY, frame, 1031));
		return session;
	}

	@ParameterizedTest @ValueSource(ints = {0, 28, 36})
	void nativeWheelUnlockKeepsTheHalfStepFromTheSecondRowAcrossCallbackSplits(int splitAt) {
		// At 2×, 28 native pixels unlock Y. The remaining 44 are one full row height, taking 1 to 2.5.
		@NotNull SpatialSelectorSession<@NotNull String> session = moveAfterOneWheelStep(4, 2, splitAt, 72);
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		// The tie is at screen Y 299 1/6, not the bottom endpoint (which would also select r3).
		assertAll(() -> assertEquals(299 + 1.0 / 6, hit.radial().pointer().y() + 180 + 96, 1e-9),
			() -> assertEquals("r3", hit.inventory().selectedKey()),
			() -> assertEquals("opaque:r3", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(1032)).reference()));
	}

	@ParameterizedTest @CsvSource({"0, false, r2", "42, false, r2", "0, true, r1", "42, true, r1"})
	void nativeThirdsKeepTheTieAndItsNeighborAcrossWheelUnlock(int splitAt, boolean justShort, @NotNull String key) {
		// At 3×, the first 42 native pixels unlock Y. Another 22 cover a third of a row height, from 1 to 1.5.
		@NotNull SpatialSelectorSession<@NotNull String> session = moveAfterOneWheelStep(3, 3, splitAt,
			justShort ? Math.nextDown(64.0) : 64.0);
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		// The r1/r2 midpoint is at screen Y 269.25, or -6.75 before the viewport translation.
		double y = hit.radial().pointer().y();
		assertAll(() -> assertEquals(-6.75, y, 1e-9),
			() -> assertEquals(justShort ? -1 : 0, Double.compare(y, -6.75)),
			() -> assertEquals(key, hit.inventory().selectedKey()),
			() -> assertEquals("opaque:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(1032)).reference()));
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void horizontalPanBetweenNativeSamplesCannotChangeTheHalfStepOnRelease(boolean pan) {
		@NotNull SpatialSelectorSession<@NotNull String> session = SpatialSelectorSessionTest.projectedMappedList(4, 270, 24, -96);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 2560, 1080, 640, 270, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(0, 0, frame);
		assertTrue(input.onMove(7, 0, 18, frame, 375));
		SpatialController.@NotNull Point beforePan = session.snapshot().radial().pointer();
		session.constrainPointer(new SpatialController.Viewport(640, 270, pan ? -168 : -96, 96), 450);
		session.tickAfterContent(450, true);
		assertEquals(beforePan, session.snapshot().radial().pointer());
		// 18 + 70 native pixels at 4× cover exactly one 22-pixel row height: the r1/r2 tie.
		assertTrue(input.onMove(7, 0, 88, frame, 455));
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		assertAll(() -> assertEquals(1.5, hit.inventoryView().mapping().center()),
			() -> assertEquals("r2", hit.inventory().selectedKey()),
			() -> assertEquals("opaque:r2", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(456)).reference()));
	}

	@Test
	void ownedGuiScaledNativePositionsMoveListPointerAcrossAbsoluteEndpointsWithoutHandoffTravel() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openMappedList(navigationPreferences(), 20);
		double axis = session.snapshot().radial().pointer().x();
		session.constrainPointer(new SpatialController.Viewport(600, 81, -axis, -0.5), 243);
		SpatialController.@NotNull Snapshot start = session.snapshot().radial();
		assertEquals(-40, start.pointer().y());
		NativeSelectorInput.@NotNull Frame owned = new NativeSelectorInput.Frame(7, 1800, 243, 600, 81, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.onMove(7, 100, 100, owned, 244); // prime, not input
		input.onMove(8, 100, 10000, owned, 245); // foreign window, not a new baseline
		// At 3× GUI scale the first tie takes 20 window pixels, not 20 GUI pixels.
		input.onMove(7, 100, 119, owned, 246);
		assertEquals("a", session.snapshot().inventory().selectedKey());
		input.onMove(7, 100, 120, owned, 247);
		assertEquals(-20, session.snapshot().radial().pointer().y());
		assertEquals("b", session.snapshot().inventory().selectedKey());
		NativeSelectorInput.@NotNull Frame rescaled = new NativeSelectorInput.Frame(7, 1200, 162, 600, 81, true, false);
		input.onMove(7, -4000, -4000, rescaled, 248);
		assertEquals("b", session.snapshot().inventory().selectedKey(), "scale handoff cannot synthesize reverse travel");
		assertEquals(-20, session.snapshot().radial().pointer().y());
		input.onMove(7, -4000, -3960, rescaled, 249); // At 2×, 40 window pixels cover a full row height: 1.5 rows.
		assertEquals(40, session.snapshot().radial().pointer().y());
		assertEquals("c", session.snapshot().inventory().selectedKey());
		NativeSelectorInput.@NotNull Frame unowned = new NativeSelectorInput.Frame(7, 1200, 162, 600, 81, true, false, false);
		assertFalse(input.onMove(7, 5000, 5000, unowned, 250));
		input.onMove(7, 2000, 2000, rescaled, 251);
		assertEquals("c", session.snapshot().inventory().selectedKey());
		input.onMove(7, 2000, 1960, rescaled, 252);
		assertEquals("b", session.snapshot().inventory().selectedKey(), "native reversal moves immediately from the endpoint");
		input.synchronize(new NativeSelectorInput.Frame(7, 1200, 162, 600, 81, false, false));
		input.onMove(7, -1000, -1000, rescaled, 253);
		assertEquals("b", session.snapshot().inventory().selectedKey(), "focus handoff primes without travel");
		assertEquals(start.pointer().x(), session.snapshot().radial().pointer().x());
		assertEquals(-20, session.snapshot().radial().pointer().y());
		assertEquals(start.trail(), session.snapshot().radial().trail());
		assertEquals("opaque:b", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(254)).reference());
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> openFreeListAtScaleThree(@NotNull BigDecimal sensitivity,
		int rows, double originY) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FREE,
			sensitivity, rows, originY, new SpatialSelectorSession.ListGeometry(9, 160, 35, 22, 15, 60));
		assertEquals(new SpatialController.Point(240, originY), session.snapshot().radial().pointer());
		return session;
	}

	private static SpatialSelectorSession.@NotNull ContentProjection<@NotNull String> mappedProjection(int rows, long revision) {
		@NotNull PingType attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
		SpatialSelectorSession.@NotNull InventoryPreview<@NotNull String> preview = new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY,
			IntStream.range(0, rows).mapToObj(i -> new SpatialSelectorSession.InventoryRow<>("k" + i, "k" + i, 100L - i,
				"minecraft:stone", Status.READY, "ref:k" + i)).toList(), List.of(attention), attention);
		return new SpatialSelectorSession.ContentProjection<>(new SpatialSelectorSession.ContentFence(31, 42, 53, "ordinary"),
			revision, false, Status.READY, List.of(), preview);
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> openListAtScaleThree(@NotNull InventoryInteractionMode mode,
		@NotNull BigDecimal sensitivity, int rows, double originY, SpatialSelectorSession.@NotNull ListGeometry geometry) {
		SpatialSelectorSession.@NotNull CapturedTarget target = new SpatialSelectorSession.CapturedTarget("ordinary", new ResolvedTarget(
			new Target.BlockTarget("minecraft:overworld", 1, 2, 3, "minecraft:chest"),
			TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow()), Optional.of(BlockFace.NORTH), Optional.empty());
		SpatialSelectorSession.@NotNull ContentProjection<@NotNull String> initial = mappedProjection(rows, 1);
		SpatialSelectorSession.@NotNull ContentFence fence = initial.fence();
		@NotNull SpatialSelectorSettings preferences = navigationPreferences();
		preferences.setInventoryInteractionMode(mode);
		preferences.setVirtualPointerSensitivity(sensitivity);
		preferences.setGestureAwarenessEnabled(false);
		if (mode == InventoryInteractionMode.FULL_MAPPING) preferences.setReduceMotion(true); // No wheel glide over the logical center.
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(target, Map.of(), preferences.snapshot(), fence,
			(ignored, requestedFence) -> initial, geometry);
		session.open(0);
		session.constrainPointer(new SpatialController.Viewport(640, 360, -240, -originY), 1);
		double scale = sensitivity.doubleValue();
		session.moveGui(80 / scale, -80 / scale, 10);
		session.tick(130);
		session.moveGui(160 / scale, (originY + 80) / scale, 150);
		session.tick(270);
		assertTrue(session.snapshot().inventory().open());
		return session;
	}

	private static @NotNull Stream<@NotNull Arguments> fullScreenNativeThirds() {
		return Stream.of(
			Arguments.of(false, List.of(450.0), "k1"),
			Arguments.of(false, List.of(98.0, 450.0), "k1"),
			Arguments.of(false, List.of(98.0, Math.nextDown(450.0)), "k0"),
			// From the bottom, reverse while locked, spend 42 native pixels unlocking and return to the tie.
			Arguments.of(true, List.of(20.0, -140.0, -493.0, -492.0), "k1"));
	}

	@ParameterizedTest @MethodSource("fullScreenNativeThirds")
	void nativeThirdsPreserveTheFullScreenMidpointWithoutTheSpeedFloor(boolean fromWheel,
		@NotNull @Unmodifiable List<@NotNull Double> positions, @NotNull String key) {
		// Tall rows keep the ordinary screen rate: the two entries span 300 GUI pixels, or 900 native pixels.
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FULL_MAPPING,
			BigDecimal.ONE, 2, 0, new SpatialSelectorSession.ListGeometry(1, 160, 26, 480, 15, 60));
		session.constrainPointer(new SpatialController.Viewport(640, 301, -240, -0.5), 271);
		assertEquals(-150.0, session.snapshot().radial().pointer().y());
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 903, 640, 301, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 0, frame);
		if (fromWheel) assertTrue(input.onScroll(7, 0, -1, frame, 275));
		for (int i = 0; i < positions.size(); i++) assertTrue(input.onMove(7, 960, positions.get(i), frame, 280 + i));
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		int expectedSide = key.equals("k0") ? -1 : 0;
		assertAll(() -> assertEquals(expectedSide, Double.compare(hit.radial().pointer().y(), 0.0)),
			() -> assertEquals(expectedSide, Double.compare(hit.inventoryView().mapping().center(), 0.5)),
			() -> assertEquals(key, hit.inventory().selectedKey()),
			() -> assertEquals("ref:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(290)).reference()));
	}

	private static @NotNull Stream<@NotNull Arguments> mappedWheelMidpoints() {
		// At 3× the first 42 pixels unlock Y. Another 239 at 0.3× cover 23.9 GUI pixels:
		// exactly 2.5 of the 25 intervals across the 239-pixel screen span.
		return Stream.of(
			Arguments.of(26, "0.3", 4, List.of(281.0), false, 0),
			Arguments.of(26, "0.3", 4, List.of(42.0, 281.0), false, 0),
			Arguments.of(26, "0.3", 4, List.of(72.0, 281.0), false, 0),
			Arguments.of(26, "0.3", 4, List.of(Math.nextDown(281.0)), false, -1),
			Arguments.of(26, "0.3", 4, List.of(Math.nextUp(281.0)), false, 1),
			Arguments.of(26, "0.3", 9, List.of(12.0, -72.0, -281.0), true, 0),
			Arguments.of(26, "0.276", 4.2, List.of(72.0, 281.0), true, 0),
			// A hand-edited value below 0.3 can round to 0.3 as a double without reaching the midpoint.
			Arguments.of(26, "0.29999999999999999999999999999999999", 4, List.of(281.0), false, -1),
			// With only ten intervals, the speed floor applies: 400 native pixels at 0.253×
			// cover 2.3 rows of height 22. Panning partway must not round the starting fraction.
			Arguments.of(11, "0.253", 4.2, List.of(83.0, 442.0), true, 0),
			Arguments.of(11, "0.253", 4.2, List.of(83.0, Math.nextDown(442.0)), true, -1),
			Arguments.of(11, "0.253", 4.2, List.of(83.0, Math.nextUp(442.0)), true, 1));
	}

	@ParameterizedTest @MethodSource("mappedWheelMidpoints")
	void nativeTravelFromTheWheelKeepsBothSidesOfTheMappedMidpoint(int rows, @NotNull BigDecimal sensitivity,
		double wheel, @NotNull @Unmodifiable List<@NotNull Double> positions, boolean pan, int side) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FULL_MAPPING,
			sensitivity, rows, 0, new SpatialSelectorSession.ListGeometry(5, 160, 35, 22, 15, 60));
		session.constrainPointer(new SpatialController.Viewport(427, 240, -240, 0), 275);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1280, 720, 427, 240, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(640, 0, frame);
		assertTrue(input.onScroll(7, 0, -wheel, frame, 280));
		assertEquals(wheel, session.snapshot().inventoryView().mapping().center());
		for (int i = 0; i < positions.size(); i++) {
			if (pan && i == positions.size() - 1) session.constrainPointer(new SpatialController.Viewport(427, 240, -210, 31.5), 310);
			assertTrue(input.onMove(7, 640, positions.get(i), frame, 300 + 10L * i));
		}
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		double tieY = (rows == 26 ? -57.86 : 35.35) - (pan ? 31.5 : 0);
		@NotNull String key = side < 0 ? "k6" : "k7";
		assertAll(() -> assertEquals(side, Double.compare(hit.inventoryView().mapping().center(), 6.5)),
			() -> assertEquals(side, Double.compare(hit.radial().pointer().y(), tieY)),
			() -> assertEquals(key, hit.inventory().selectedKey()),
			() -> assertEquals("ref:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(330)).reference()));
	}

	private static void assertMappedMidpoint(@NotNull SpatialSelectorSession<@NotNull String> session, int side, long nowMillis) {
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		@NotNull String key = side < 0 ? "k1" : "k2";
		assertAll(() -> assertEquals(side, Double.compare(hit.inventoryView().mapping().center(), 1.5)),
			() -> assertEquals(key, hit.inventory().selectedKey()),
			() -> assertEquals("ref:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(nowMillis)).reference()));
	}

	private static @NotNull Stream<@NotNull Arguments> fullMappingSpeedChangeMidpoints() {
		// 32 rows at 2×: one wheel step adds 1 row; 36 native pixels spend 28 unlocking and
		// cover 4 × 1.5 / 22 = 3/11 rows. After 50 rows, 5 more native pixels cover
		// 2.5 × 49 / 539 = 5/22 rows. 1 + 3/11 + 5/22 = 1.5.
		return Stream.of(
			Arguments.of(581.0, 0),
			Arguments.of(Math.nextDown(581.0), -1),
			Arguments.of(Math.nextUp(581.0), 1));
	}

	@ParameterizedTest @MethodSource("fullMappingSpeedChangeMidpoints")
	void fullMappingSpeedChangeKeepsTheExactMidpointAndItsNeighbors(double endY, int side) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FULL_MAPPING,
			BigDecimal.ONE, 32, 0, new SpatialSelectorSession.ListGeometry(5, 160, 35, 22, 15, 60));
		session.constrainPointer(new SpatialController.Viewport(960, 540, -240, 0), 275);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 960, 540, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		assertTrue(input.onScroll(7, 0, -1, frame, 280));
		assertTrue(input.onMove(7, 960, 576, frame, 300));
		assertEquals(1 + 3.0 / 11, session.snapshot().inventoryView().mapping().center(), 1e-12);
		assertTrue(session.updateContent(mappedProjection(50, 2), 310));
		assertEquals(1 + 3.0 / 11, session.snapshot().inventoryView().mapping().center(), 1e-12);
		assertTrue(input.onMove(7, 960, endY, frame, 320));
		assertMappedMidpoint(session, side, 321);
	}

	private static @NotNull Stream<@NotNull Arguments> fullMappingUnlockAfterFractionalWheelMidpoints() {
		// 3×, 11 rows of height 24: 40/120 row leaves the pointer at 1/3. Of 98 native
		// pixels, 42 unlock; the remaining 56/3 GUI cover (56/3) × 1.5 / 24 = 56/48 = 7/6
		// rows. 1/3 + 7/6 = 1.5.
		return Stream.of(
			Arguments.of(638.0, 0),
			Arguments.of(Math.nextDown(638.0), -1),
			Arguments.of(Math.nextUp(638.0), 1));
	}

	@ParameterizedTest @MethodSource("fullMappingUnlockAfterFractionalWheelMidpoints")
	void fullMappingUnlockAfterFractionalWheelKeepsTheExactMidpointAndItsNeighbors(double endY, int side) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FULL_MAPPING,
			BigDecimal.ONE, 11, 0, new SpatialSelectorSession.ListGeometry(5, 160, 38, 24, 38, 60));
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		assertTrue(input.onScroll(7, 0, -40 / 120.0, frame, 280));
		assertEquals(1.0 / 3, session.snapshot().inventoryView().mapping().center(), 1e-12);
		assertTrue(input.onMove(7, 960, endY, frame, 300));
		assertMappedMidpoint(session, side, 301);
	}

	@Test
	void fullMappingMouseTravelThenFractionalWheelKeepsTheMidpoint() {
		// Reverse handoff at the same geometry: 56 native pixels are 56/3 GUI pixels, or
		// (56/3) × 1.5 / 24 = 7/6 rows. Scrolling 40/120 adds 1/3; 7/6 + 1/3 = 1.5.
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FULL_MAPPING,
			BigDecimal.ONE, 11, 0, new SpatialSelectorSession.ListGeometry(5, 160, 38, 24, 38, 60));
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		assertTrue(input.onMove(7, 960, 596, frame, 280));
		assertEquals(7.0 / 6, session.snapshot().inventoryView().mapping().center(), 1e-12);
		assertTrue(input.onScroll(7, 0, -40 / 120.0, frame, 300));
		assertMappedMidpoint(session, 0, 301);
	}

	@Test void newRowMetricsRebaseMappedTravelButKeepPartialRawWheelUnlock() {
		SpatialSelectorSession.@NotNull ListGeometry shortRows = new SpatialSelectorSession.ListGeometry(7, 160, 35, 12, 15, 60);
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FULL_MAPPING,
			new BigDecimal("0.3"), 26, 0, shortRows);
		session.constrainPointer(new SpatialController.Viewport(427, 240, -240, 0), 275);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1280, 720, 427, 240, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(640, 0, frame);
		assertTrue(input.onScroll(7, 0, -4, frame, 280));
		assertTrue(input.onMove(7, 640, 2, frame, 290)); // Two thirds of a raw GUI pixel paid.
		session.updateListGeometry(new SpatialSelectorSession.ListGeometry(5, 160, 35, 22, 15, 60), 300);
		assertTrue(input.onMove(7, 640, 281, frame, 310));
		assertEquals(6.5, session.snapshot().inventoryView().mapping().center());
		session.updateListGeometry(shortRows, 320);
		assertTrue(input.onMove(7, 640, 361, frame, 330)); // Only the next 80 native pixels use the 8 GUI pixels/row floor.
		assertEquals(7.5, session.snapshot().inventoryView().mapping().center());
		assertEquals("ref:k8", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(340)).reference());
	}

	@ParameterizedTest @CsvSource({"0, false", "17, false", "17, true"})
	void nativeThirdsApplyDecimalSensitivityBeforeRoundingAtTheFreeRowEdge(int split, boolean justShort) {
		// The 26/15 header and footer put k1 exactly 5.5 GUI pixels below the panel center.
		@NotNull SpatialSelectorSession<@NotNull String> session = openListAtScaleThree(InventoryInteractionMode.FREE,
			new BigDecimal("0.3"), 2, 0, new SpatialSelectorSession.ListGeometry(2, 160, 26, 22, 15, 60));
		assertEquals(0.0, session.snapshot().radial().pointer().y());
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 0, frame);
		if (split != 0) assertTrue(input.onMove(7, 960, split, frame, 280));
		assertTrue(input.onMove(7, 960, justShort ? Math.nextDown(55.0) : 55.0, frame, 281));
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		@NotNull String key = justShort ? "k0" : "k1";
		assertAll(() -> assertEquals(justShort ? Math.nextDown(5.5) : 5.5, hit.radial().pointer().y()),
			() -> assertEquals(key, hit.inventory().selectedKey()),
			() -> assertEquals("ref:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(282)).reference()));
	}

	@ParameterizedTest @CsvSource({"1, 195, 735", "1, 1, 735", "0.75, 1, 800", "1.95, 1, 640"})
	void nativeThirdsReachAndReleaseTheSameFreeRowAtItsExactTop(@NotNull BigDecimal sensitivity, int step, int endY) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openFreeListAtScaleThree(sensitivity, 9, -128);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		for (int y = 540 + step; y <= endY; y += step) assertTrue(input.onMove(7, 960, y, frame, y));
		// The nine 22-pixel rows start at -217, so k7 starts at -63, exactly 65 GUI pixels below entry.
		SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
		assertAll(() -> assertEquals(-63.0, hit.radial().pointer().y()),
			() -> assertEquals("k7", hit.inventory().selectedKey()),
			() -> assertEquals("ref:k7", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(endY + 1)).reference()));
	}

	@ParameterizedTest @CsvSource({
		"2, -8, 516, 518, 546, 10, k1",
		"9, -64, 348, 349, 543, 65, k7",
		"3, 0.6666666666666714, 542, 541, 539, -1, k1",
		"3, 1, 543, 542, 540, -1, k1",
		"2, -10, 510, 512, 540, 10, k1",
		"2, -9.999999999999986, 510, 512, 540, 10, k1"})
	void unevenNativeStepsKeepTheExactFreeRowBoundaryAcrossZero(int rows, double originY, int start, int split,
		int end, int travel, @NotNull String key) {
		// With 35/15 header/footer and 22-pixel rows, k1 starts at +10 (two rows) or -1 (three rows).
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		for (boolean divided : List.of(false, true)) {
			@NotNull SpatialSelectorSession<@NotNull String> session = openFreeListAtScaleThree(BigDecimal.ONE, rows, originY);
			@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
			input.open();
			input.prime(960, start, frame);
			if (divided) input.onMove(7, 960, split, frame, 280);
			input.onMove(7, 960, end, frame, 281);
			SpatialSelectorSession.@NotNull Snapshot hit = session.snapshot();
			assertAll(() -> assertEquals(originY + travel, hit.radial().pointer().y()),
				() -> assertEquals(key, hit.inventory().selectedKey()),
				() -> assertEquals("ref:" + key, assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(282)).reference()));
		}
	}

	@Test
	void freeSideIntentDoesNotBankSuppressedNativeHeight() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openFreeListAtScaleThree(BigDecimal.ONE, 9, -128);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		input.onMove(7, 960, 543, frame, 280);
		input.onMove(7, 1260, 543, frame, 281); // 20 GUI pixels outside the right edge, past the deadzone but short of Forward.
		input.onMove(7, 1260, 663, frame, 282);
		assertEquals(-127.0, session.snapshot().radial().pointer().y());
		input.onMove(7, 960, 663, frame, 283);
		input.onMove(7, 960, 666, frame, 284);
		assertEquals(-126.0, session.snapshot().radial().pointer().y());
	}

	@Test
	void freeReversalDiscardsClippedThirdsAndRescalingDoesNotWidenTheRowBoundary() {
		@NotNull SpatialSelectorSession<@NotNull String> session = openFreeListAtScaleThree(BigDecimal.ONE, 9, -128);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		input.onMove(7, 960, 1078, frame, 280); // One native pixel past the bottom.
		assertEquals(51.0, session.snapshot().radial().pointer().y());
		input.onMove(7, 960, 736, frame, 281); // Reverse by 114 GUI pixels from the edge.
		assertEquals(-63.0, session.snapshot().radial().pointer().y());
		assertEquals("k7", session.snapshot().inventory().selectedKey());

		NativeSelectorInput.@NotNull Frame rescaled = new NativeSelectorInput.Frame(7, 1280, 720, 640, 360, true, false);
		input.onMove(7, 640, 100, rescaled, 282);
		assertEquals(-63.0, session.snapshot().radial().pointer().y());
		// The same one-ulp difference is real motion here, not accumulated conversion error.
		input.onMove(7, 640, Math.nextDown(100.0), rescaled, 283);
		assertEquals(Math.nextDown(-63.0), session.snapshot().radial().pointer().y());
		assertEquals("k6", session.snapshot().inventory().selectedKey());
		assertEquals("ref:k6", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(284)).reference());
	}

	@Test
	void fractionalNativeDeltasAccumulateIntoExactlyOneParentReturn() {
		var target = new SpatialSelectorSession.CapturedTarget("ordinary", new ResolvedTarget(
			new Target.BlockTarget("minecraft:overworld", 1, 2, 3, "minecraft:chest"),
			TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow()), Optional.of(BlockFace.NORTH), Optional.empty());
		var fence = new SpatialSelectorSession.ContentFence(31, 42, 53, "ordinary");
		var attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
		var preview = new SpatialSelectorSession.InventoryPreview<String>("inventory", Status.READY,
			List.of(new SpatialSelectorSession.InventoryRow<>("a", "a", 3L, "minecraft:stone", Status.READY, "opaque:a")),
			List.of(attention), attention);
		var preferences = navigationPreferences();
		preferences.setGestureAwarenessEnabled(true);
		preferences.setBackGestureAwarenessDisabled(false);
		var session = new SpatialSelectorSession<String>(target, Map.of(), preferences.snapshot(), fence,
			(ignored, requestedFence) -> new SpatialSelectorSession.ContentProjection<>(fence, 1, false, Status.READY,
				List.of(), preview),
			new SpatialSelectorSession.ListGeometry(3, 180, 17, 20, 19, 85));
		session.open(0);
		long contentMoveAt = 1L;
		session.moveGui(200, -200, contentMoveAt);
		long contentEnteredAt = contentMoveAt + preferences.getDwellMillis();
		session.tick(contentEnteredAt);
		assertEquals(2, session.snapshot().radial().menus().size(), "helper precondition: content entered");

		var owned = new NativeSelectorInput.Frame(7, 1200, 800, 600, 400, true, false);
		var input = new NativeSelectorInput(session);
		input.open();
		input.prime(600, 400, owned); // priming the cursor warp contributes no travel
		long nativeMoveAt = contentEnteredAt + 1L;
		for (int windowPixel = 1; windowPixel <= 96; windowPixel++) {
			input.onMove(7, 600 - windowPixel, 400 + windowPixel, owned, nativeMoveAt + windowPixel); // each axis advances half a GUI pixel
		}
		assertEquals(2, session.snapshot().radial().menus().size(), "96 diagonal samples remain below the net return distance");
		long returnedAt = nativeMoveAt + 97L;
		input.onMove(7, 503, 497, owned, returnedAt);

		var returned = session.snapshot().radial();
		assertEquals(1, returned.menus().size(), "fractional native samples accumulate into one return");
		assertEquals(151.5, returned.pointer().x(), 1e-9, "the first diagonal sample crossing the net return distance returns");
		assertEquals(-151.5, returned.pointer().y(), 1e-9);
		for (int windowPixel = 1; windowPixel <= 40; windowPixel++) {
			input.onMove(7, 503 - windowPixel, 497 + windowPixel, owned, returnedAt + windowPixel);
		}
		assertEquals(1, session.snapshot().radial().menus().size(), "further reverse samples cannot pop another level");
	}

	@Test
	void endlessAlternatingGuiCallbacksMoveAndReturnTheSharedListPointerWithoutTrailOrSelectionDrift() {
		SpatialSelectorSession.@NotNull CapturedTarget target = new SpatialSelectorSession.CapturedTarget("ordinary", new ResolvedTarget(
			new Target.BlockTarget("minecraft:overworld", 1, 2, 3, "minecraft:chest"),
			TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow()), Optional.of(BlockFace.NORTH), Optional.empty());
		SpatialSelectorSession.@NotNull ContentFence fence = new SpatialSelectorSession.ContentFence(31, 42, 53, "ordinary");
		@NotNull PingType attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
		SpatialSelectorSession.@NotNull InventoryPreview<@NotNull String> preview = new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY,
			List.of(new SpatialSelectorSession.InventoryRow<>("a", "a", 3L, "minecraft:stone", Status.READY, "opaque:a"),
				new SpatialSelectorSession.InventoryRow<>("b", "b", 2L, "minecraft:stone", Status.READY, "opaque:b")),
			List.of(attention), attention);
		@NotNull SpatialSelectorSettings preferences = navigationPreferences();
		preferences.setInventoryInteractionMode(InventoryInteractionMode.FREE);
		preferences.setVirtualPointerSensitivity(BigDecimal.ONE);
		preferences.setInventoryWheelAcceleration(BigDecimal.ZERO);
		preferences.setGestureAwarenessEnabled(false);
		preferences.setShowTrail(true);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(target, Map.of(), preferences.snapshot(), fence,
			(ignored, requestedFence) -> new SpatialSelectorSession.ContentProjection<>(fence, 1, false, Status.READY, List.of(), preview),
			new SpatialSelectorSession.ListGeometry(3, 180, 17, 20, 19, 85));
		session.open(0);
		long contentMoveAt = 1L;
		session.moveGui(100, -100, contentMoveAt);
		long contentEnteredAt = contentMoveAt + preferences.getDwellMillis();
		session.tick(contentEnteredAt);
		long inventoryMoveAt = contentEnteredAt + 1L;
		session.moveGui(100, 0, inventoryMoveAt);
		long inventoryEnteredAt = inventoryMoveAt + preferences.getDwellMillis();
		session.tick(inventoryEnteredAt);
		assertTrue(session.snapshot().inventory().open());
		NativeSelectorInput.@NotNull Frame owned = frame(1200, 600, true, false);
		session.constrainPointer(new SpatialController.Viewport(owned.guiWidth(), owned.guiHeight(), -200, 100), inventoryEnteredAt + 1);
		SpatialController.@NotNull Snapshot before = session.snapshot().radial();
		assertEquals(new SpatialController.Point(200, -100), before.pointer());
		// Height 17 + 2*20 + 19 = 76: a spans [-121,-101), b spans [-101,-81).
		assertEquals("b", session.snapshot().inventory().selectedKey());
		assertTrue(session.snapshot().inventoryView().selectedRowCommittable());

		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open(); input.prime(600, 400, owned);
		long now = inventoryEnteredAt + 1;
		for (int sample = 0; sample < 2 * 2000; sample++) {
			boolean outward = sample % 2 == 0;
			assertTrue(input.onMove(7, outward ? 602 : 600, 400, owned, ++now));
			SpatialSelectorSession.@NotNull Snapshot current = session.snapshot();
			assertEquals(new SpatialController.Point(outward ? 201 : 200, -100), current.radial().pointer());
			assertEquals("b", current.inventory().selectedKey());
			assertEquals(before.trailSequence(), current.radial().trailSequence());
		}

		assertEquals(before.pointer(), session.snapshot().radial().pointer(), "balanced callbacks return to the starting pointer");
		assertEquals(before.trail(), session.snapshot().radial().trail(), "list input appends no trail");
		assertEquals("b", session.snapshot().inventory().selectedKey());
		assertNull(session.snapshot().radial().dwellWindow());
		assertEquals("opaque:b", assertInstanceOf(SelectorIntent.SelectInventory.class, session.releaseIntent(now + 1)).reference());
	}

	@Test
	void scrollNormalizationOccursOnceOnlyWhenOwnedAndDoesNotMovePointer() {
		Sink sink = new Sink();
		NativeSelectorInput input = new NativeSelectorInput(sink);
		var frame = frame(1200, 600, true, false);
		assertFalse(input.onScroll(7, 0, 1, frame, 0));
		input.open();
		input.onMove(7, 20, 20, frame, 0);
		assertFalse(input.onScroll(8, 0, 3, frame, 1));
		assertTrue(input.onScroll(7, 4, 0.5, frame, 2));
		assertTrue(input.onScroll(7, 4, -2, frame, 3));
		input.onMove(7, 20, 20, frame, 4);
		assertEquals(List.of(-0.5, 2.0), sink.rows);
		assertTrue(sink.moves.isEmpty());
		input.release();
		assertFalse(input.onScroll(7, 0, 1, frame, 5));
	}
}
