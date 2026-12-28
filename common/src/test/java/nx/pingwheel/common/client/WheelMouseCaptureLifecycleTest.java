package nx.pingwheel.common.client;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import nx.pingwheel.common.client.spatial.NativeSelectorInput;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.interaction.state.PingInteractionPhase;
import org.lwjgl.glfw.GLFW;
import static org.junit.jupiter.api.Assertions.*;

class WheelMouseCaptureLifecycleTest {
	/** Minecraft position-before-mode ordering and GLFW disabled virtual/physical separation; no native window. */
	private static final class Mouse implements WheelMouseCapture.MouseAccess {
		boolean screen, grabbed = true, focused = true;
		long window = 1;
		int mode = WheelMouseCapture.CURSOR_MODE_DISABLED;
		int width = 1200, height = 800, guiWidth = 600, guiHeight = 400;
		double physicalX = 600, physicalY = 400, restoreX = -40, restoreY = -20;
		double virtualX = 4000, virtualY = -3000, xpos = 4000, ypos = -3000;
		double accumulatedDX, accumulatedDY, cameraX, cameraY;
		boolean ignoreFirstMove, cursorTracked = true, pendingEntry, modePositionCallback = true;
		boolean wayland, warpIgnored, warpPositionCallback = true;
		int centerAttempts, reads;
		@NotNull Runnable duringRead = () -> {};
		@NotNull Runnable grabHead = () -> {};
		@Nullable Runnable nextTransition;
		int vanillaScrolls, resets, positionCallbacks;
		final List<Boolean> edges = new ArrayList<>();
		final List<SpatialController.Point> moves = new ArrayList<>();
		final List<Double> rows = new ArrayList<>();
		final List<Integer> modes = new ArrayList<>();
		final List<String> events = new ArrayList<>();
		final List<String> logs = new ArrayList<>();
		final NativeSelectorInput input = new NativeSelectorInput(new NativeSelectorInput.Sink() {
			public void moveGui(double x, double y, long now) { moves.add(new SpatialController.Point(x, y)); }
			public void scrollRows(double amount, long now) { rows.add(amount); }
		});
		final WheelMouseCapture owner = new WheelMouseCapture((message, args) -> logs.add(message));
		Runnable releaseHead = () -> {}, released = () -> {}, modeChanged = () -> {};
		Mouse() { input.open(); }
		public boolean screenOpen() { return screen; }
		public boolean grabbed() { return grabbed; }
		public boolean focused() { return focused; }
		public long window() { return window; }
		public int windowWidth() { return width; }
		public int windowHeight() { return height; }
		public boolean requiresMove() { return wayland; }
		public void setCursorPosition(double x, double y) {
			assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mode);
			assertTrue(focused && !screen && !grabbed && !wayland);
			centerAttempts++;
			if (!warpIgnored) nativePosition(x, y);
		}
		public void syncAbsolutePosition(double x, double y) { xpos = x; ypos = y; }
		public NativeSelectorInput.@NotNull CursorRead readCursor() {
			reads++;
			NativeSelectorInput.@NotNull CursorRead read = new NativeSelectorInput.CursorRead(cursorX(), cursorY(), cursorTracked, wayland);
			duringRead.run();
			return read;
		}
		public int cursorMode() { return mode; }
		NativeSelectorInput.Frame frame() {
			return new NativeSelectorInput.Frame(window, width, height, guiWidth, guiHeight, focused, grabbed, owner.ownsInput(this));
		}
		public void beforeTransition() {
			accumulatedDX = accumulatedDY = 0; input.rePrime();
			@Nullable Runnable reentry = nextTransition;
			nextTransition = null; // A nested vanilla grab also enters this hook.
			if (reentry != null) reentry.run();
		}
		public NativeSelectorInput.@Nullable CursorRead afterTransition(boolean systemAcquisition) {
			accumulatedDX = accumulatedDY = 0;
			if (window == 0L) return null;
			NativeSelectorInput.@NotNull CursorRead settled = systemAcquisition ? readCursor()
				: new NativeSelectorInput.CursorRead(cursorX(), cursorY(), false, false);
			input.prime(settled.x(), settled.y(), frame());
			return settled;
		}
		double cursorX() { return mode == WheelMouseCapture.CURSOR_MODE_DISABLED ? virtualX : physicalX; }
		double cursorY() { return mode == WheelMouseCapture.CURSOR_MODE_DISABLED ? virtualY : physicalY; }
		public void setCursorMode(int next) {
			modes.add(next);
			if (next != mode) {
				int previous = mode; mode = next;
				virtualX = physicalX; virtualY = physicalY;
				if (previous == WheelMouseCapture.CURSOR_MODE_DISABLED) { physicalX = restoreX; physicalY = restoreY; }
				if (next == WheelMouseCapture.CURSOR_MODE_DISABLED && focused) {
					restoreX = physicalX; restoreY = physicalY;
					physicalX = width / 2.0; physicalY = height / 2.0;
					pendingEntry = !cursorTracked;
				}
				if (modePositionCallback) callback(cursorX(), cursorY());
			}
			modeChanged.run();
		}
		private void nativePosition(double x, double y) {
			resets++;
			if (mode == WheelMouseCapture.CURSOR_MODE_DISABLED) { virtualX = x; virtualY = y; }
			else { physicalX = x; physicalY = y; }
			if (warpPositionCallback) callback(x, y);
		}
		public void applyCursorMode(int mode, double x, double y) { nativePosition(x, y); setCursorMode(mode); }
		public void release() {
			assertTrue(owner.isTransitioning()); WheelMouseCapture.beforeVanillaRelease();
			try {
				owner.vanillaCaptureChanged(false); events.add("release"); beforeTransition(); releaseHead.run();
				if (grabbed) {
					grabbed = false; xpos = width / 2.0; ypos = height / 2.0;
					WheelMouseCapture.releaseCursor(window, WheelMouseCapture.CURSOR_MODE_NORMAL, xpos, ypos);
				}
				released.run(); input.rePrime();
			} finally { WheelMouseCapture.afterVanillaRelease(); }
		}
		public void grab() {
			owner.vanillaCaptureChanged(true); beforeTransition();
			if (grabbed) return;
			events.add("grab"); grabHead.run();
			if (focused && !grabbed) {
				grabbed = true; xpos = width / 2.0; ypos = height / 2.0;
				if (!WheelMouseCapture.restoreWithoutWarp(window, WheelMouseCapture.CURSOR_MODE_DISABLED))
					applyCursorMode(WheelMouseCapture.CURSOR_MODE_DISABLED, xpos, ypos);
				grab(); // Minecraft.setScreen(null) invokes grabMouse again, including its HEAD hook.
				ignoreFirstMove = true;
			}
			input.rePrime();
		}
		void externalGrab() { grab(); }
		void cursorEntered() {
			input.synchronize(frame()); // Runtime's cursorEntered HEAD delegate validates, without sampling coordinates.
			ignoreFirstMove = true; cursorTracked = true; pendingEntry = false; // Vanilla body stays intact.
		}
		void deferredEntry() { assertTrue(pendingEntry); cursorEntered(); }
		void callback(double x, double y) {
			positionCallbacks++;
			if (ignoreFirstMove) ignoreFirstMove = false;
			else if (focused) { accumulatedDX += x - xpos; accumulatedDY += y - ypos; }
			xpos = x; ypos = y; // The production hook is TAIL: preserve vanilla bookkeeping.
			input.onMove(window, x, y, frame(), 0);
		}
		void moveBy(double dx, double dy) {
			advancePosition(dx, dy);
			callback(cursorX(), cursorY());
		}
		void advancePosition(double dx, double dy) {
			if (mode == WheelMouseCapture.CURSOR_MODE_DISABLED) { virtualX += dx; virtualY += dy; }
			else { physicalX += dx; physicalY += dy; }
		}
		void handleMovement() {
			if (grabbed) { cameraX += accumulatedDX; cameraY += accumulatedDY; }
			accumulatedDX = accumulatedDY = 0;
		}
		boolean scroll(double horizontal, double vertical) {
			boolean consumed = input.onScroll(window, horizontal, vertical, frame(), 0);
			if (!consumed) vanillaScrolls++;
			return consumed;
		}
		void press(boolean down) {
			if (!screen && !grabbed && down && !WheelMouseCapture.preventVanillaGrab(PingInteractionPhase.WHEEL_OPEN, screen, focused)) externalGrab();
			edges.add(down);
		}
		void open() { owner.sync(PingInteractionPhase.WHEEL_OPEN, this); }
		void openSystem() { input.open(true); syncSystem(); }
		void syncSystem() { owner.sync(PingInteractionPhase.WHEEL_OPEN, this, true); }
		NativeSelectorInput.@Nullable CursorSample sample() { return input.sampleSystemCursor(frame(), owner.readSystemCursor(this)); }
		void idle() { owner.sync(PingInteractionPhase.IDLE, this); }
	}

	@Test void onlyAnActuallyOpenSystemWheelReleasesThenCentersAndReclaimsExactlyOnce() {
		@NotNull Mouse mouse = new Mouse();
		mouse.accumulatedDX = 100; mouse.accumulatedDY = -20;
		mouse.owner.sync(PingInteractionPhase.PRESSED, mouse, true);
		assertTrue(mouse.grabbed);
		assertNull(mouse.owner.readSystemCursor(mouse));
		assertEquals(0, mouse.reads);
		mouse.openSystem();
		assertFalse(mouse.grabbed);
		assertEquals(1, mouse.reads, "one settled read, shared by input priming and the absolute cache");
		assertEquals(List.of(WheelMouseCapture.CURSOR_MODE_NORMAL), mouse.modes);
		assertEquals(0, mouse.accumulatedDX); assertEquals(0, mouse.accumulatedDY);
		assertEquals(new NativeSelectorInput.CursorSample(300, 200, false, false), mouse.sample());
		mouse.moveBy(20, -30); mouse.press(true); mouse.press(false);
		mouse.syncSystem(); mouse.syncSystem();
		assertEquals(1, mouse.centerAttempts);
		assertEquals(1, mouse.resets);
		assertEquals(new NativeSelectorInput.CursorSample(310, 185, true, true), mouse.sample());
		assertTrue(mouse.moves.isEmpty()); assertFalse(mouse.grabbed);
		mouse.handleMovement(); mouse.moveBy(5, 90);
		mouse.idle(); mouse.owner.close(mouse, false); mouse.handleMovement();
		assertTrue(mouse.grabbed);
		assertEquals(List.of("release", "grab"), mouse.events);
		assertEquals(0, mouse.cameraX); assertEquals(0, mouse.cameraY);
		assertNull(mouse.owner.readSystemCursor(mouse));
		assertEquals(3, mouse.reads);
		mouse.open();
		assertTrue(mouse.owner.ownsInput(mouse));
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode);
		assertNull(mouse.owner.readSystemCursor(mouse), "legacy open uses the virtual path");
		assertEquals(3, mouse.reads);
	}

	@Test void silentSystemWarpHandsTheActualPositionToAKeyboardOpenedScreenWithoutMotion() {
		@NotNull Mouse mouse = new Mouse();
		mouse.grabbed = false; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.xpos = mouse.physicalX = 480; mouse.ypos = mouse.physicalY = 500;
		mouse.warpPositionCallback = false;
		mouse.openSystem(); mouse.syncSystem();
		assertEquals(600, mouse.physicalX); assertEquals(400, mouse.physicalY);
		assertEquals(new NativeSelectorInput.CursorSample(300, 200, false, false), mouse.sample());
		mouse.owner.close(mouse, true); // setScreen HEAD, before the screen can consume vanilla's position.
		mouse.screen = true; mouse.idle();
		assertEquals(mouse.physicalX, mouse.xpos); assertEquals(mouse.physicalY, mouse.ypos);
		assertEquals(1, mouse.centerAttempts); assertEquals(0, mouse.positionCallbacks);
		assertEquals(0, mouse.accumulatedDX); assertEquals(0, mouse.accumulatedDY);
		assertTrue(mouse.moves.isEmpty()); assertTrue(mouse.events.isEmpty()); assertFalse(mouse.grabbed);
	}

	@Test void ignoredSystemWarpUsesTheSettledPositionInsteadOfVanillasReleaseCenter() {
		@NotNull Mouse mouse = new Mouse();
		mouse.modePositionCallback = false; mouse.warpIgnored = true;
		mouse.restoreX = 435.25; mouse.restoreY = 789.5;
		mouse.openSystem(); mouse.syncSystem();
		assertEquals(435.25, mouse.xpos); assertEquals(789.5, mouse.ypos);
		assertEquals(1, mouse.centerAttempts); assertEquals(0, mouse.positionCallbacks);
		assertTrue(mouse.owner.ownsInput(mouse)); assertTrue(mouse.moves.isEmpty());
	}

	@ParameterizedTest @ValueSource(strings = {"wayland", "outside", "not-hovered", "nonfinite"})
	void unreliableSettledPositionCannotReplaceVanillasAbsoluteCache(@NotNull String reason) {
		@NotNull Mouse mouse = new Mouse();
		mouse.grabbed = false; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.xpos = 480; mouse.ypos = 500; mouse.warpIgnored = true;
		switch (reason) {
			case "wayland" -> mouse.wayland = true;
			case "outside" -> mouse.physicalX = mouse.width;
			case "not-hovered" -> mouse.cursorTracked = false;
			case "nonfinite" -> mouse.physicalY = Double.NaN;
		}
		mouse.openSystem();
		assertTrue(mouse.owner.ownsInput(mouse)); assertNull(mouse.sample());
		assertEquals(480, mouse.xpos); assertEquals(500, mouse.ypos);
		assertEquals(mouse.wayland ? 0 : 1, mouse.centerAttempts);
	}

	@ParameterizedTest @ValueSource(strings = {"focus", "screen", "window", "handoff", "mode", "capture"})
	void takeoverDuringSettledReadCannotOverwriteTheNewOwnersAbsoluteCache(@NotNull String reason) {
		@NotNull Mouse mouse = new Mouse();
		mouse.grabbed = false; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.warpPositionCallback = false;
		mouse.duringRead = () -> {
			switch (reason) {
				case "focus" -> mouse.focused = false;
				case "screen" -> mouse.screen = true;
				case "window" -> mouse.window++;
				case "handoff" -> mouse.owner.close(mouse, true);
				case "mode" -> mouse.mode = GLFW.GLFW_CURSOR_HIDDEN;
				case "capture" -> mouse.owner.vanillaCaptureChanged(false);
			}
			mouse.xpos = 37; mouse.ypos = 64;
		};
		mouse.openSystem();
		assertEquals(37, mouse.xpos); assertEquals(64, mouse.ypos);
		assertFalse(mouse.owner.ownsInput(mouse)); assertTrue(mouse.logs.isEmpty());
	}

	@Test void initiallyFreeAndIgnoredWarpKeepOwnershipIndependentOfHoverAndNeverAcquireAGrab() {
		@NotNull Mouse mouse = initiallyOutsideFreeMouse();
		mouse.warpIgnored = true;
		mouse.openSystem();
		assertTrue(mouse.owner.ownsInput(mouse));
		assertNull(mouse.sample());
		assertTrue(mouse.scroll(1, 0));
		mouse.cursorTracked = true;
		assertNull(mouse.sample(), "hover does not excuse an out-of-bounds position");
		mouse.advancePosition(50, 30);
		assertEquals(new NativeSelectorInput.CursorSample(5, 5, false, false), mouse.sample());
		mouse.cursorTracked = false;
		assertNull(mouse.sample(), "coordinates alone do not imply hover");
		mouse.syncSystem();
		assertEquals(1, mouse.centerAttempts);
		mouse.idle();
		assertFalse(mouse.grabbed); assertTrue(mouse.events.isEmpty()); assertTrue(mouse.modes.isEmpty());
	}

	@ParameterizedTest @ValueSource(ints = {GLFW.GLFW_CURSOR_HIDDEN, GLFW.GLFW_CURSOR_CAPTURED,
		GLFW.GLFW_CURSOR_DISABLED, WheelMouseCapture.CURSOR_MODE_UNKNOWN})
	void incompatibleFreeCursorCannotBeAcquiredAfterAnotherOwnerGrabsIt(int mode) {
		assertSystemAcquisitionRefused(false, mode);
	}

	@ParameterizedTest @ValueSource(ints = {GLFW.GLFW_CURSOR_HIDDEN, GLFW.GLFW_CURSOR_CAPTURED, WheelMouseCapture.CURSOR_MODE_UNKNOWN})
	void incompatibleGrabbedCursorIsRejectedBeforeVanillaClearsTheGrab(int mode) {
		assertSystemAcquisitionRefused(true, mode);
	}

	private static void assertSystemAcquisitionRefused(boolean grabbed, int mode) {
		@NotNull Mouse mouse = new Mouse();
		mouse.grabbed = grabbed; mouse.mode = mode;
		mouse.openSystem();
		assertEquals(grabbed, mouse.grabbed);
		assertEquals(mode, mouse.mode);
		assertTrue(mouse.events.isEmpty()); assertTrue(mouse.modes.isEmpty());
		assertFalse(mouse.owner.ownsInput(mouse));
		assertEquals(0, mouse.centerAttempts);

		mouse.grabbed = false; // A new owner takes a normal gameplay grab before the next sync.
		mouse.externalGrab(); mouse.syncSystem(); mouse.syncSystem();
		assertTrue(mouse.grabbed); assertFalse(mouse.owner.ownsInput(mouse));
		assertEquals(List.of("grab"), mouse.events);
		assertEquals(List.of(WheelMouseCapture.CURSOR_MODE_DISABLED), mouse.modes);
		assertEquals(0, mouse.centerAttempts);

		mouse.idle(); mouse.openSystem();
		assertTrue(mouse.owner.ownsInput(mouse)); assertFalse(mouse.grabbed);
		assertEquals(1, mouse.centerAttempts);
		mouse.idle();
		assertTrue(mouse.grabbed); assertEquals(List.of("grab", "release", "grab"), mouse.events);
	}

	@Test void waylandSkipsUnsupportedWarpOnBothReleaseAndRestorationButStillRestoresVanillaGrab() {
		@NotNull Mouse mouse = new Mouse();
		mouse.wayland = true; mouse.restoreX = 10; mouse.restoreY = 20;
		mouse.openSystem();
		assertTrue(mouse.owner.ownsInput(mouse));
		assertNull(mouse.sample(), "the transition callback cannot certify a cached Wayland position");
		mouse.moveBy(4, 6);
		assertEquals(new NativeSelectorInput.CursorSample(7, 13, false, false), mouse.sample());
		mouse.idle();
		assertTrue(mouse.grabbed);
		assertEquals(0, mouse.centerAttempts); assertEquals(0, mouse.resets);
		assertEquals(List.of(WheelMouseCapture.CURSOR_MODE_NORMAL, WheelMouseCapture.CURSOR_MODE_DISABLED), mouse.modes);
		assertFalse(WheelMouseCapture.restoreWithoutWarp(mouse.window, WheelMouseCapture.CURSOR_MODE_DISABLED));
	}

	@ParameterizedTest @ValueSource(strings = {"focus", "screen", "window", "handoff", "mode", "grab"})
	void takeoverDuringNormalModeWriteFencesThePendingCenterAndReclaim(@NotNull String reason) {
		@NotNull Mouse mouse = new Mouse();
		mouse.modeChanged = () -> {
			mouse.modeChanged = () -> {};
			switch (reason) {
				case "focus" -> mouse.focused = false;
				case "screen" -> mouse.screen = true;
				case "window" -> mouse.window++;
				case "handoff" -> mouse.owner.close(mouse, true);
				case "mode" -> mouse.mode = GLFW.GLFW_CURSOR_HIDDEN;
				case "grab" -> mouse.externalGrab();
			}
		};
		mouse.openSystem();
		mouse.focused = true; mouse.screen = false;
		mouse.syncSystem();
		assertFalse(mouse.owner.ownsInput(mouse));
		assertNull(mouse.owner.readSystemCursor(mouse));
		assertEquals(0, mouse.centerAttempts); assertTrue(mouse.logs.isEmpty());
		mouse.idle();
		assertEquals(reason.equals("grab") ? List.of("release", "grab") : List.of("release"), mouse.events);
	}

	@Test void focusLossOrScreenHandoffAfterAcquisitionNeverGrabsEvenWhenFocusReturnsBeforeClose() {
		@NotNull Mouse focus = new Mouse();
		focus.openSystem(); focus.focused = false;
		assertFalse(focus.owner.ownsInput(focus));
		focus.focused = true; focus.syncSystem(); focus.idle();
		assertFalse(focus.grabbed); assertEquals(List.of("release"), focus.events);
		@NotNull Mouse screen = new Mouse();
		screen.openSystem(); screen.owner.close(screen, true); screen.idle();
		assertFalse(screen.grabbed); assertEquals(List.of("release"), screen.events);
	}

	@Test void aReadInterruptedByAnotherOwnerCannotPublishItsOldCoordinatesOrReclaimTheGrab() {
		@NotNull Mouse mouse = new Mouse();
		mouse.openSystem();
		mouse.duringRead = () -> mouse.owner.vanillaCaptureChanged(false);
		assertNull(mouse.owner.readSystemCursor(mouse));
		mouse.syncSystem(); mouse.idle();
		assertEquals(List.of("release"), mouse.events);
		assertFalse(mouse.grabbed);
	}
	private static Mouse initiallyOutsideFreeMouse() {
		var mouse = new Mouse(); mouse.grabbed = false; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.physicalX = -40; mouse.physicalY = -20; mouse.cursorTracked = false;
		// The recenter's zero-delta position callback is suppressed with raw input off,
		// and its WM_MOUSEMOVE position path is skipped with raw input on. Entry is separate.
		mouse.modePositionCallback = false;
		return mouse;
	}
	@Test void deferredCursorEntryWithoutPositionCallbackKeepsFirstAndNextRealGuiMovement() {
		var mouse = initiallyOutsideFreeMouse(); mouse.accumulatedDX = 100; mouse.accumulatedDY = -50;
		mouse.open(); assertTrue(mouse.owner.ownsInput(mouse)); assertFalse(mouse.grabbed);
		assertEquals(-40, mouse.virtualX); assertEquals(-20, mouse.virtualY);
		assertEquals(600, mouse.physicalX); assertEquals(400, mouse.physicalY);
		assertEquals(0, mouse.positionCallbacks); assertTrue(mouse.moves.isEmpty());
		mouse.deferredEntry(); assertTrue(mouse.ignoreFirstMove); assertEquals(0, mouse.positionCallbacks);
		mouse.moveBy(20, -10);
		assertEquals(List.of(new SpatialController.Point(10, -5)), mouse.moves, "entry must not discard the acquisition baseline");
		assertFalse(mouse.ignoreFirstMove); mouse.moveBy(6, 4);
		assertEquals(List.of(new SpatialController.Point(10, -5), new SpatialController.Point(3, 2)), mouse.moves);
		assertEquals(2, mouse.positionCallbacks);
		mouse.owner.close(mouse, false); mouse.handleMovement();
		assertFalse(mouse.grabbed); assertTrue(mouse.events.isEmpty());
		assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode);
		assertEquals(0, mouse.accumulatedDX); assertEquals(0, mouse.accumulatedDY);
		assertEquals(0, mouse.cameraX); assertEquals(0, mouse.cameraY);
	}
	@Test void deferredCursorEntryAfterVirtualAdvanceDoesNotResampleAwayThePendingRealMovement() {
		var mouse = initiallyOutsideFreeMouse(); mouse.open();
		// GLFW has advanced its virtual coordinates before delivering entry followed by position.
		mouse.advancePosition(20, -10); mouse.deferredEntry();
		assertEquals(0, mouse.positionCallbacks); assertTrue(mouse.moves.isEmpty());
		mouse.callback(mouse.cursorX(), mouse.cursorY());
		assertEquals(List.of(new SpatialController.Point(10, -5)), mouse.moves, "entry must not sample already-advanced native coordinates");
		mouse.callback(mouse.cursorX(), mouse.cursorY()); mouse.moveBy(6, 4);
		assertEquals(List.of(new SpatialController.Point(10, -5), new SpatialController.Point(3, 2)), mouse.moves);
		mouse.owner.close(mouse, false); mouse.handleMovement();
		assertFalse(mouse.grabbed); assertEquals(0, mouse.cameraX); assertEquals(0, mouse.cameraY);
	}
	@ParameterizedTest @ValueSource(strings = {"window", "focus", "screen", "mode", "grab"})
	void cursorEntryAtInvalidOwnershipStillGatesOrReprimesBeforeMovement(String handoff) {
		var mouse = initiallyOutsideFreeMouse(); mouse.open();
		switch (handoff) {
			case "window" -> mouse.window = 2;
			case "focus" -> mouse.focused = false;
			case "screen" -> mouse.screen = true;
			case "mode" -> mouse.mode = GLFW.GLFW_CURSOR_HIDDEN;
			case "grab" -> mouse.grabbed = true;
		}
		mouse.deferredEntry(); assertTrue(mouse.moves.isEmpty());
		mouse.window = 1; mouse.focused = true; mouse.screen = false;
		mouse.mode = WheelMouseCapture.CURSOR_MODE_DISABLED; mouse.grabbed = false;
		mouse.moveBy(20, -10); assertTrue(mouse.moves.isEmpty(), "an invalid entry cannot retain the old baseline");
		mouse.moveBy(6, 4);
		if (handoff.equals("focus") || handoff.equals("screen")) {
			assertEquals(List.of(new SpatialController.Point(3, 2)), mouse.moves);
		} else {
			assertTrue(mouse.moves.isEmpty()); assertFalse(mouse.scroll(0, 1));
		}
	}

	@Test void gameplayReleaseKeepsDisabledPhysicalCaptureAndFirstActualMovementExactlyOnce() {
		var mouse = new Mouse(); mouse.accumulatedDX = 100; mouse.accumulatedDY = -50;
		mouse.open();
		assertFalse(mouse.grabbed); assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode);
		assertTrue(mouse.owner.ownsInput(mouse)); assertTrue(mouse.moves.isEmpty());
		assertEquals(600, mouse.physicalX); assertEquals(400, mouse.physicalY);
		assertEquals(600, mouse.virtualX); assertEquals(400, mouse.virtualY);
		mouse.moveBy(20, 10); mouse.handleMovement();
		assertEquals(List.of(new SpatialController.Point(10, 5)), mouse.moves);
		assertEquals(0, mouse.cameraX); assertEquals(0, mouse.cameraY);
	}
	@Test void initiallyFreeAcquisitionPrimesNativeOnlyResetWithoutClaimingVanillaRegrab() {
		var mouse = new Mouse(); mouse.grabbed = false; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.physicalX = 74; mouse.physicalY = 91; mouse.xpos = 74; mouse.ypos = 91;
		mouse.open(); assertFalse(mouse.grabbed); assertTrue(mouse.moves.isEmpty());
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode);
		mouse.moveBy(20, -10); assertEquals(List.of(new SpatialController.Point(10, -5)), mouse.moves);
		mouse.owner.close(mouse, false);
		assertFalse(mouse.grabbed); assertTrue(mouse.events.isEmpty());
		assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode);
		assertEquals(List.of(WheelMouseCapture.CURSOR_MODE_DISABLED, WheelMouseCapture.CURSOR_MODE_NORMAL), mouse.modes);
	}
	@Test void successfulReleaseReportsOwnershipOnce() {
		var mouse = new Mouse(); mouse.open();
		assertTrue(mouse.owner.ownsInput(mouse)); assertFalse(mouse.grabbed);
		assertEquals(1, mouse.logs.size());
	}
	@ParameterizedTest @ValueSource(booleans = {false, true})
	void vanillaNestedNoOpGrabPreservesOneRestoreReport(boolean systemCursor) {
		@NotNull Mouse mouse = new Mouse();
		if (systemCursor) mouse.openSystem(); else mouse.open();
		mouse.logs.clear();
		mouse.idle(); mouse.idle();
		assertTrue(mouse.grabbed); assertEquals(List.of("release", "grab"), mouse.events);
		assertEquals(1, mouse.logs.size());
	}
	@Test void freshNestedGrabDuringRestoreFencesTheOldReportEvenWhenTheMouseEndsGrabbed() {
		@NotNull Mouse mouse = new Mouse(); mouse.openSystem(); mouse.logs.clear();
		mouse.modeChanged = () -> {
			mouse.modeChanged = () -> {};
			mouse.grabbed = false; mouse.externalGrab();
		};
		mouse.idle();
		assertTrue(mouse.grabbed); assertEquals(List.of("release", "grab", "grab"), mouse.events);
		assertTrue(mouse.logs.isEmpty());
	}
	@ParameterizedTest @ValueSource(booleans = {false, true})
	void restoreRefusedByVanillaAfterFocusLossDoesNotReportSuccessOrRetry(boolean systemCursor) {
		@NotNull Mouse mouse = new Mouse();
		if (systemCursor) mouse.openSystem(); else mouse.open();
		mouse.logs.clear(); mouse.modes.clear();
		mouse.grabHead = () -> {
			assertEquals(systemCursor ? WheelMouseCapture.CURSOR_MODE_NORMAL : WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode);
			mouse.focused = false;
		};
		mouse.idle();
		assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode);
		mouse.focused = true; mouse.idle();
		assertEquals(systemCursor ? List.of() : List.of(WheelMouseCapture.CURSOR_MODE_NORMAL), mouse.modes);
		assertFalse(mouse.grabbed); assertEquals(List.of("release", "grab"), mouse.events);
		assertTrue(mouse.logs.isEmpty());
	}
	@ParameterizedTest @ValueSource(strings = {"owned", "mode", "window", "capture"})
	void throwingGrabReleasesOnlyTheStillOwnedVirtualCursorAndPropagatesTheFailure(@NotNull String state) {
		@NotNull Mouse mouse = new Mouse(); mouse.open(); mouse.modes.clear(); mouse.logs.clear();
		@NotNull IllegalStateException failure = new IllegalStateException("grab failed");
		mouse.grabHead = () -> {
			switch (state) {
				case "mode" -> mouse.mode = GLFW.GLFW_CURSOR_HIDDEN;
				case "window" -> mouse.window++;
				case "capture" -> mouse.owner.vanillaCaptureChanged(false);
			}
			throw failure;
		};
		assertSame(failure, assertThrows(IllegalStateException.class, mouse::idle));
		assertFalse(mouse.owner.isTransitioning());
		if (state.equals("owned")) assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode);
		mouse.idle();
		assertEquals(state.equals("owned") ? List.of(WheelMouseCapture.CURSOR_MODE_NORMAL) : List.of(), mouse.modes);
		assertFalse(mouse.grabbed); assertEquals(List.of("release", "grab"), mouse.events);
		assertTrue(mouse.logs.isEmpty());
	}
	@Test void successfulAcquisitionReportsOwnershipOnce() {
		var mouse = new Mouse(); mouse.grabbed = false; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.open();
		assertTrue(mouse.owner.ownsInput(mouse)); assertFalse(mouse.grabbed);
		assertEquals(1, mouse.logs.size());
	}
	@Test void vanillaRetakeInsideReleasedCallbackAfterRedirectDoesNotReportSelectorOwnership() {
		var mouse = new Mouse();
		mouse.released = () -> {
			mouse.released = () -> {}; mouse.externalGrab();
		};
		mouse.open();
		assertTrue(mouse.grabbed); assertFalse(mouse.owner.ownsInput(mouse));
		assertTrue(mouse.logs.isEmpty(), () -> "stale ownership report: " + mouse.logs);
	}
	@Test void reentrantVanillaGrabDuringAcquisitionDoesNotReportDisabledCursorOwnership() {
		var mouse = new Mouse(); mouse.grabbed = false; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.modeChanged = () -> {
			mouse.modeChanged = () -> {}; mouse.externalGrab();
		};
		mouse.open();
		assertTrue(mouse.grabbed); assertFalse(mouse.owner.ownsInput(mouse));
		assertTrue(mouse.logs.isEmpty(), () -> "stale ownership report: " + mouse.logs);
	}
	@Test void repeatedSyncNeverResetsModeOrDropsTheNextDelta() {
		var mouse = new Mouse(); mouse.open(); mouse.moveBy(20, 10);
		for (int i = 0; i < 10; i++) { mouse.open(); mouse.moveBy(2, -2); }
		assertEquals(1, mouse.resets); assertEquals(List.of(WheelMouseCapture.CURSOR_MODE_DISABLED), mouse.modes);
		assertEquals(11, mouse.moves.size()); assertEquals(new SpatialController.Point(1, -1), mouse.moves.getLast());
		assertEquals(List.of("release"), mouse.events);
	}
	@Test void unboundedCallbacksCrossAllFourEdgesWithExactGuiTravelAndNoPhysicalEscapeOrCameraLook() {
		var mouse = new Mouse(); mouse.open();
		for (var delta : List.of(new SpatialController.Point(2000, 0), new SpatialController.Point(-4000, 0),
			new SpatialController.Point(0, 2000), new SpatialController.Point(0, -4000))) {
			mouse.moveBy(delta.x(), delta.y());
			assertEquals(new SpatialController.Point(delta.x() / 2, delta.y() / 2), mouse.moves.getLast());
			assertEquals(600, mouse.physicalX); assertEquals(400, mouse.physicalY);
			assertFalse(mouse.grabbed); mouse.handleMovement();
			assertEquals(0, mouse.cameraX); assertEquals(0, mouse.cameraY);
		}
		assertEquals(-1400, mouse.virtualX); assertEquals(-1600, mouse.virtualY);
	}
	@Test void closeClearsUnprocessedLookReclaimsExactlyOnceAndKeepsRawButtonEdges() {
		@NotNull Mouse mouse = new Mouse(); mouse.open(); mouse.press(true); mouse.moveBy(2000, -2000); mouse.press(false);
		assertEquals(List.of(true, false), mouse.edges); assertFalse(mouse.grabbed);
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode);
		mouse.modes.clear();
		mouse.idle(); mouse.handleMovement(); mouse.owner.close(mouse, false); mouse.idle();
		assertEquals(List.of("release", "grab"), mouse.events); assertTrue(mouse.grabbed);
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode);
		for (int mode : mouse.modes) {
			assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mode, "handoff must never free the physical cursor");
		}
		assertEquals(0, mouse.cameraX); assertEquals(0, mouse.cameraY);
		assertFalse(mouse.owner.isTransitioning()); assertFalse(mouse.owner.ownsInput(mouse));
	}
	@Test void incomingScreenHeadHandoffNeverGrabsOverTheOldNullScreen() {
		var mouse = new Mouse(); mouse.open(); assertFalse(mouse.screen);
		mouse.owner.close(mouse, true); mouse.screen = true; mouse.idle(); mouse.screen = false; mouse.idle();
		assertEquals(List.of("release"), mouse.events); assertFalse(mouse.grabbed);
		assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode); assertFalse(mouse.scroll(0, 1));
	}
	@Test void screenCursorIsNeverAcquiredAndFreshVanillaReleaseCanReestablishOwnership() {
		var mouse = new Mouse(); mouse.screen = true; mouse.open();
		assertTrue(mouse.events.isEmpty()); assertTrue(mouse.modes.isEmpty());
		mouse.screen = false; mouse.open(); mouse.screen = true; mouse.open();
		assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode); assertFalse(mouse.grabbed);
		mouse.screen = false; mouse.externalGrab(); int normalWrites = (int) mouse.modes.stream().filter(mode -> mode == WheelMouseCapture.CURSOR_MODE_NORMAL).count();
		mouse.open(); assertTrue(mouse.owner.ownsInput(mouse)); assertFalse(mouse.grabbed);
		assertEquals(normalWrites, mouse.modes.stream().filter(mode -> mode == WheelMouseCapture.CURSOR_MODE_NORMAL).count());
	}
	@Test void focusLossRestoresOwnedModeWithoutRequestingAnInactiveOrLaterGrab() {
		var mouse = new Mouse(); mouse.open(); mouse.focused = false; mouse.open(); mouse.open(); mouse.idle(); mouse.owner.close(mouse, false);
		assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode); assertEquals(List.of("release"), mouse.events);
		assertFalse(mouse.scroll(0, 1)); mouse.focused = true; mouse.idle(); assertFalse(mouse.grabbed);
	}
	@Test void replacedWindowDropsClaimsWithoutChangingNewWindowAndGatesBothInputs() {
		var mouse = new Mouse(); mouse.open(); mouse.window = 2; mouse.mode = WheelMouseCapture.CURSOR_MODE_NORMAL;
		mouse.open(); mouse.moveBy(20, 10); assertFalse(mouse.scroll(0, 1));
		assertTrue(mouse.moves.isEmpty()); assertEquals(List.of(WheelMouseCapture.CURSOR_MODE_DISABLED), mouse.modes);
		mouse.idle(); assertEquals(List.of("release"), mouse.events);
		mouse.externalGrab(); mouse.open(); assertTrue(mouse.owner.ownsInput(mouse));
		mouse.moveBy(20, 10); assertEquals(List.of(new SpatialController.Point(10, 5)), mouse.moves);
	}
	@ParameterizedTest @ValueSource(ints = {GLFW.GLFW_CURSOR_NORMAL, GLFW.GLFW_CURSOR_HIDDEN})
	void differentNativeOwnerPassesMovementAndScrollThroughWithoutRestoreOrReacquisition(int next) {
		var mouse = new Mouse(); mouse.open(); mouse.setCursorMode(next); mouse.open(); mouse.moveBy(20, 10);
		assertFalse(mouse.scroll(0, 1)); mouse.idle(); mouse.owner.close(mouse, false);
		assertEquals(next, mouse.mode); assertEquals(List.of("release"), mouse.events); assertTrue(mouse.moves.isEmpty());
	}
	@Test void vanillaSameDisabledRegrabIsNeverRestoredToNormalOnClose() {
		var mouse = new Mouse(); mouse.open(); mouse.externalGrab(); int writes = mouse.modes.size();
		mouse.moveBy(20, 10); assertFalse(mouse.scroll(0, 1)); mouse.owner.close(mouse, false); mouse.idle();
		assertTrue(mouse.grabbed); assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode); assertEquals(writes, mouse.modes.size());
		assertTrue(mouse.moves.isEmpty()); assertFalse(mouse.owner.ownsInput(mouse));
	}
	@Test void deliberateOpenResyncReleasesNewVanillaGrabWithoutNormalModeCycle() {
		var mouse = new Mouse(); mouse.open(); mouse.moveBy(20, 10); mouse.externalGrab(); mouse.open();
		assertTrue(mouse.owner.ownsInput(mouse)); assertFalse(mouse.grabbed);
		assertTrue(mouse.modes.stream().allMatch(mode -> mode == WheelMouseCapture.CURSOR_MODE_DISABLED));
		mouse.moveBy(20, 10); assertEquals(List.of(new SpatialController.Point(10, 5), new SpatialController.Point(10, 5)), mouse.moves);
	}
	@Test void sameDisabledVanillaGrabDetectedEvenWhenNotificationWasNotObserved() {
		var mouse = new Mouse(); mouse.open(); mouse.grabbed = true; int writes = mouse.modes.size();
		mouse.owner.close(mouse, false); assertEquals(writes, mouse.modes.size()); assertTrue(mouse.grabbed);
	}
	@Test void everyOwnedScrollIsConsumedButTransitionCallbacksAreNotOwned() {
		var mouse = new Mouse(); mouse.modeChanged = () -> assertFalse(mouse.scroll(0, 1)); mouse.open(); mouse.modeChanged = () -> {};
		assertTrue(mouse.scroll(0, 1)); assertTrue(mouse.scroll(2, 0)); assertTrue(mouse.scroll(0, 0));
		assertEquals(List.of(-1.0), mouse.rows); assertTrue(mouse.moves.isEmpty());
	}
	@Test void scaleHandoffPrimesOnlyTheResetAndCountsFollowingMovement() {
		var mouse = new Mouse(); mouse.open(); mouse.moveBy(20, 10); mouse.guiWidth = 300;
		mouse.callback(mouse.virtualX, mouse.virtualY); mouse.open(); mouse.moveBy(20, 10);
		assertEquals(List.of(new SpatialController.Point(10, 5), new SpatialController.Point(5, 5)), mouse.moves);
	}
	@Test void disposalReenteredAfterReleaseCannotReacquireOrGrabTwice() {
		var mouse = new Mouse(); mouse.released = () -> mouse.owner.close(mouse, false); mouse.open(); mouse.idle();
		assertEquals(List.of("release", "grab"), mouse.events); assertTrue(mouse.grabbed);
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode); assertFalse(mouse.owner.ownsInput(mouse));
	}
	@Test void screenHandoffDuringReleaseModeWriteFencesStaleAcquisition() {
		var mouse = new Mouse(); mouse.modeChanged = () -> {
			if (mouse.mode == WheelMouseCapture.CURSOR_MODE_DISABLED) mouse.owner.close(mouse, true);
		};
		mouse.open(); mouse.open(); assertEquals(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.mode);
		assertEquals(List.of("release"), mouse.events); assertTrue(mouse.moves.isEmpty()); assertFalse(mouse.scroll(0, 1));
	}
	@ParameterizedTest @ValueSource(booleans = {false, true})
	void newerOwnerDuringRestorePreventsStaleRegrab(boolean screenHandoff) {
		@NotNull Mouse mouse = new Mouse(); mouse.open();
		int replacementMode = screenHandoff ? GLFW.GLFW_CURSOR_HIDDEN : GLFW.GLFW_CURSOR_NORMAL;
		mouse.nextTransition = () -> {
			if (screenHandoff) mouse.owner.close(mouse, true);
			mouse.setCursorMode(replacementMode);
			mouse.events.add("takeover");
		};
		mouse.owner.close(mouse, false);
		assertEquals(replacementMode, mouse.mode); assertEquals(List.of("release", "takeover"), mouse.events);
	}
	@Test void screenHandoffBeforeRedirectDoesNotRunStaleNativeRelease() {
		var mouse = new Mouse(); mouse.releaseHead = () -> { mouse.owner.close(mouse, true); mouse.screen = true; };
		mouse.open(); assertTrue(mouse.modes.isEmpty()); assertEquals(0, mouse.resets); assertFalse(mouse.owner.ownsInput(mouse));
		assertTrue(mouse.logs.isEmpty(), () -> "stale ownership report: " + mouse.logs);
	}
	@Test void repeatedDisposeDuringRestoreCannotRegrabTwice() {
		@NotNull Mouse mouse = new Mouse(); mouse.open();
		mouse.nextTransition = () -> {
			mouse.owner.close(mouse, false);
			mouse.events.add("dispose");
		};
		mouse.owner.close(mouse, false);
		assertEquals(List.of("release", "dispose", "grab"), mouse.events); assertTrue(mouse.grabbed);
	}
	@Test void callbackObservedNativeHandoffCannotRegainOwnershipByReturningToSameDisabledMode() {
		var mouse = new Mouse(); mouse.open(); mouse.setCursorMode(WheelMouseCapture.CURSOR_MODE_NORMAL);
		mouse.setCursorMode(WheelMouseCapture.CURSOR_MODE_DISABLED); int writes = mouse.modes.size();
		mouse.moveBy(20, 10); assertFalse(mouse.scroll(0, 1)); mouse.owner.close(mouse, false);
		assertEquals(writes, mouse.modes.size()); assertTrue(mouse.moves.isEmpty()); assertEquals(List.of("release"), mouse.events);
	}
	@Test void reentrantVanillaGrabAndReleaseDuringRestoreFencesOldReclaimEvenWithDisabledModeAgain() {
		@NotNull Mouse mouse = new Mouse(); mouse.open();
		mouse.nextTransition = () -> {
			mouse.externalGrab();
			mouse.owner.vanillaCaptureChanged(false); mouse.grabbed = false;
			mouse.applyCursorMode(WheelMouseCapture.CURSOR_MODE_NORMAL, mouse.width / 2.0, mouse.height / 2.0);
			mouse.setCursorMode(WheelMouseCapture.CURSOR_MODE_DISABLED);
			mouse.events.add("takeover");
		};
		mouse.owner.close(mouse, false);
		assertEquals(List.of("release", "grab", "takeover"), mouse.events); assertFalse(mouse.grabbed);
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode); assertFalse(mouse.owner.ownsInput(mouse));
	}
	@Test void vanillaRegrabReenteredDuringAcquisitionKeepsNewOwnerAndFencesOldClose() {
		var mouse = new Mouse(); mouse.modeChanged = () -> {
			mouse.modeChanged = () -> {}; mouse.externalGrab();
		};
		mouse.open(); int writes = mouse.modes.size(); mouse.owner.close(mouse, false);
		assertEquals(writes, mouse.modes.size()); assertTrue(mouse.grabbed);
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode); assertFalse(mouse.owner.ownsInput(mouse));
		assertEquals(List.of("release", "grab"), mouse.events); assertTrue(mouse.moves.isEmpty());
		assertTrue(mouse.logs.isEmpty(), () -> "stale ownership report: " + mouse.logs);
	}
	@Test void focusedCloseStillReclaimsBeforeIdlePhasePublication() {
		var mouse = new Mouse(); mouse.open(); mouse.owner.close(mouse, false);
		assertEquals(List.of("release", "grab"), mouse.events); assertTrue(mouse.grabbed);
		assertEquals(WheelMouseCapture.CURSOR_MODE_DISABLED, mouse.mode);
	}
}
