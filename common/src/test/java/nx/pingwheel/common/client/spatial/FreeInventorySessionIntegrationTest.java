package nx.pingwheel.common.client.spatial;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import nx.pingwheel.common.client.spatial.NativeSelectorInput.CursorRead;
import nx.pingwheel.common.client.spatial.NativeSelectorInput.CursorSample;
import nx.pingwheel.common.client.spatial.SpatialController.MenuView;
import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.client.spatial.SpatialController.PrimaryPress;
import nx.pingwheel.common.client.spatial.SpatialController.Viewport;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.CapturedTarget;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.ContentFence;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.ContentProjection;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.InventoryGroup;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.InventoryPreview;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.InventoryRow;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.ListGeometry;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession.Property;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.domain.BlockFace;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.presentation.inventory.InventoryFailureReason;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.render.SpatialInventoryLayout;
import nx.pingwheel.common.render.SpatialInventoryLayout.Button;
import nx.pingwheel.common.render.SpatialInventoryView;
import nx.pingwheel.common.render.SpatialInventoryView.Buttons;
import nx.pingwheel.common.render.SpatialInventoryView.Status;

import static org.junit.jupiter.api.Assertions.*;

/** Exercise one real selector pointer through Details, list, row menu and confirmation. */
@NotNullByDefault
class FreeInventorySessionIntegrationTest {
	private static final @NotNull CapturedTarget TARGET = new CapturedTarget("ordinary", new ResolvedTarget(
		new Target.BlockTarget("minecraft:overworld", 1, 2, 3, "minecraft:chest"),
		TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow()), Optional.of(BlockFace.NORTH), Optional.empty());
	private static final @NotNull ContentFence FENCE = new ContentFence(31, 42, 53, "ordinary");
	private static final @NotNull PingType ATTENTION = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
	private static final @NotNull PingType REQUEST = PingTypeCatalog.builtIn().findById("request").orElseThrow();
	private static final @NotNull @Unmodifiable List<@NotNull PingType> TYPES = List.of(REQUEST, ATTENTION);
	private static final @NotNull Property LEVEL = new Property("level", "level",
		PresentationPropertyRef.root("pingforit:basic", "pingforit:level"), new PresentationValue.NumberValue(7), List.of(ATTENTION), ATTENTION);
	private static final @NotNull Viewport VIEW = new Viewport(1200, 600, -240, 0);
	private static final NativeSelectorInput.@NotNull Frame SYSTEM_FRAME = new NativeSelectorInput.Frame(7,
		VIEW.width(), VIEW.height(), VIEW.width(), VIEW.height(), true, false);
	// At (240, 0), five rows cover [-45, 55), with centers -35, -15, 5, 25, 45.
	// The asymmetric chrome deliberately puts the pointer above the selected row's center.
	private static final @NotNull ListGeometry PANEL = new ListGeometry(5, 160, 20, 20, 10, 60);

	private static @NotNull SpatialSelectorSettings preferences() {
		@NotNull SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setStroke(60);
		settings.setDeadzone(20);
		settings.setDwellMillis(120);
		settings.setHoverMillis(250);
		settings.setGestureAwarenessEnabled(false);
		settings.setBackGestureAwarenessDisabled(false);
		settings.setContentIntentEnabled(true);
		settings.setShowTrail(true);
		settings.setReduceMotion(false);
		settings.setVirtualPointerSensitivity(BigDecimal.ONE);
		settings.setInventoryEdgeScrollRate(BigDecimal.ONE);
		settings.setInventoryWheelSensitivity(BigDecimal.ONE);
		settings.setInventoryWheelAcceleration(BigDecimal.ZERO);
		return settings;
	}

	private static @NotNull InventoryRow<@NotNull String> item(@NotNull String key, long count) {
		return new InventoryRow<>(key, key, count, "minecraft:stone", Status.READY, "ref:" + key);
	}

	private static @NotNull @Unmodifiable List<@NotNull InventoryRow<@NotNull String>> items(int count) {
		return IntStream.range(0, count).mapToObj(i -> item("k" + i, 1000L - i)).toList();
	}

	private static @NotNull ContentProjection<@NotNull String> batch(long revision, boolean reset,
		@NotNull @Unmodifiable List<@NotNull InventoryRow<@NotNull String>> rows) {
		return new ContentProjection<>(FENCE, revision, false, Status.READY, List.of(),
			new InventoryPreview<>("inventory", Status.UPDATING, rows, TYPES, REQUEST,
				List.of(new InventoryGroup(InventoryResourceKind.ITEM, "items", Status.UPDATING, TYPES, REQUEST, reset))));
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> open(int count) {
		return open(count, preferences(), PANEL, VIEW);
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> open(int count, @NotNull SpatialSelectorSettings settings,
		@NotNull ListGeometry geometry, @Nullable Viewport viewport) {
		settings.setInventoryInteractionMode(InventoryInteractionMode.FREE);
		return enter(count, settings, geometry, viewport);
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> details(@NotNull ContentProjection<@NotNull String> initial,
		@NotNull SpatialSelectorSettings settings, @NotNull ListGeometry geometry, @Nullable Viewport viewport) {
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(TARGET, Map.of(),
			settings.snapshot(), FENCE, (target, fence) -> null, geometry);
		assertTrue(session.open(0));
		if (viewport != null) session.constrainPointer(viewport, 1);
		assertTrue(session.updateContent(initial, 2));
		double sensitivity = settings.getVirtualPointerSensitivity().doubleValue();
		session.moveGui(80 / sensitivity, -80 / sensitivity, 10);
		session.tick(130);
		assertTrue(menu(session).menuId().endsWith(":content"));
		return session;
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> enter(int count, @NotNull SpatialSelectorSettings settings,
		@NotNull ListGeometry geometry, @Nullable Viewport viewport) {
		@NotNull SpatialSelectorSession<@NotNull String> session = details(batch(1, false, items(count)), settings, geometry, viewport);
		double sensitivity = settings.getVirtualPointerSensitivity().doubleValue();
		session.moveGui(160 / sensitivity, 80 / sensitivity, 150);
		session.tick(270);
		assertTrue(session.snapshot().inventory().open());
		assertEquals(240, menu(session).origin().x(), 1e-9);
		assertEquals(0, menu(session).origin().y(), 1e-9);
		return session;
	}

	private static @NotNull MenuView menu(@NotNull SpatialSelectorSession<@NotNull String> session) {
		return session.snapshot().radial().menus().getLast();
	}

	private static void assertWindow(@NotNull SpatialSelectorSession<@NotNull String> session, double start) {
		SpatialSelectorSession.@NotNull Snapshot snapshot = session.snapshot();
		assertEquals(start, snapshot.inventory().windowStart(), 1e-9);
		assertEquals(start, snapshot.inventoryView().windowStart(), 1e-9);
		assertEquals((int) Math.floor(start), snapshot.inventory().windowFirst());
		assertEquals((int) Math.floor(start), snapshot.inventoryView().windowFirst());
	}

	private static void assertNoHit(@NotNull SpatialSelectorSession<@NotNull String> session) {
		SpatialSelectorSession.@NotNull Snapshot snapshot = session.snapshot();
		assertTrue(snapshot.inventory().open());
		assertNull(snapshot.inventory().selectedKey());
		assertEquals(-1, snapshot.inventory().selectedIndex());
		assertEquals(-1, snapshot.inventoryView().selectedIndex());
		assertFalse(snapshot.inventoryView().selectedRowCommittable());
	}

	private static void assertRow(@NotNull SpatialSelectorSession<@NotNull String> session, int index, double start,
		@NotNull String key) {
		assertWindow(session, start);
		SpatialSelectorSession.@NotNull Snapshot snapshot = session.snapshot();
		assertEquals(key, snapshot.inventory().selectedKey());
		assertEquals(index, snapshot.inventory().selectedIndex());
		assertEquals(index, snapshot.inventoryView().selectedIndex());
		assertEquals(key, snapshot.inventoryView().rows().get(index).key());
	}

	private static void assertRelease(@NotNull SpatialSelectorSession<@NotNull String> session, long now,
		@NotNull String reference, @NotNull PingType type) {
		assertEquals(new SelectorIntent.SelectInventory<>(TARGET, FENCE, reference,
			TARGET.resolvedTarget().targetType().defaultPingType(), type), session.releaseIntent(now));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(now + 1));
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> buttons(int count, @NotNull WheelControlMode mode,
		boolean hover, boolean contentIntent) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		settings.setWheelControlMode(mode);
		settings.setGestureAwarenessEnabled(true);
		settings.setSubmenuHoverEnabled(hover);
		settings.setContentIntentEnabled(contentIntent);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(TARGET, Map.of(),
			settings.snapshot(), FENCE, (target, fence) -> null, PANEL);
		assertTrue(session.open(0));
		session.constrainPointer(VIEW, 1);
		assertTrue(session.updateContent(batch(1, false, items(count)), 2));
		session.moveGui(80, -80, 10);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(11));
		// A parent on the right would normally put Back on the right. Even the empty list has a left button.
		if (count == 0) session.moveGui(-10, -65, 20);
		else session.moveGui(160, 80, 20);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(21));
		assertTrue(session.inventoryPathActive());
		assertEquals(InventoryInteractionMode.FREE, session.snapshot().inventoryView().interactionMode());
		assertTrue(session.snapshot().inventoryView().backLeft());
		return session;
	}

	private static @NotNull Buttons buttons(@NotNull SpatialSelectorSession<@NotNull String> session) {
		return Objects.requireNonNull(session.snapshot().inventoryView().buttons());
	}

	private static @NotNull Button intent(@NotNull SpatialSelectorSession<@NotNull String> session, int row) {
		return PANEL.layout(session.snapshot().inventoryView()).intentButton(PANEL.buttons(), row);
	}

	private static void point(@NotNull SpatialSelectorSession<@NotNull String> session, @NotNull Button button, long now) {
		@NotNull Point pointer = Objects.requireNonNull(session.radialSnapshot().pointer());
		session.moveGui(button.centerX() - pointer.x(), button.centerY() - pointer.y(), now);
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> systemList(int count) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setWheelControlMode(WheelControlMode.LEFT_CLICK_ONLY);
		settings.setUseSystemCursor(true);
		settings.setVirtualPointerSensitivity(BigDecimal.TWO);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(TARGET, Map.of(),
			settings.snapshot(), FENCE, (target, fence) -> null, PANEL);
		assertTrue(session.open(0));
		assertTrue(session.updateContent(new ContentProjection<>(FENCE, 1, false, Status.READY, List.of(LEVEL),
			batch(1, false, items(count)).inventory()), 1));
		session.applySystemCursor(VIEW, new CursorSample(440, 220, false, false), 10);
		session.markPresented(session.snapshot(), Set.of("content"));
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(11));
		session.applySystemCursor(VIEW, new CursorSample(600, 300, true, true), 20);
		session.markPresented(session.snapshot(), Set.of());
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(21));
		assertEquals(new Point(240, 0), menu(session).origin());
		assertFalse(session.onPaintedPage());
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.onPaintedPage());
		return session;
	}

	@Test void onlyRealVerticalInputFreezesDiscoveryOrderAndTheWheelSlidesRowsUnderTheSystemCursor() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		assertRow(session, 2, 0, "k2");
		@NotNull Viewport pan = new Viewport(1200, 600, -240, 20);
		session.constrainPointer(pan, 30);
		assertRow(session, 1, 0, "k1");
		assertTrue(session.updateContent(batch(2, false, List.of(item("hot", 5000))), 31));
		assertEquals("hot", session.snapshot().inventoryView().rows().getFirst().key(), "a pan must not replay the entry movement");
		assertRow(session, 2, 1, "k1");
		session.applySystemCursor(pan, new CursorSample(600, 320, false, true), 32);
		assertRow(session, 3, 1, "k2");
		assertTrue(session.updateContent(batch(3, false, List.of(item("new", 6000))), 33));
		assertEquals("new", session.snapshot().inventoryView().rows().getLast().key());
		session.scrollRows(0.75, 34);
		assertRow(session, 4, 1.75, "k3");
		assertEquals(new Point(240, 0), session.radialSnapshot().pointer());
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(35));
		assertRelease(session, 35, "ref:k3", REQUEST);
	}

	@NotNullByDefault
	private enum GutterCrossing { CALLBACK_FIRST, POLL_FIRST, PAN_ONLY }

	private static @NotNull CursorRead cursorAt(@NotNull Viewport view, double x, double y) {
		// SYSTEM_FRAME uses one window pixel per GUI pixel.
		return new CursorRead(view.centerX() + view.viewX() + x, view.centerY() + view.viewY() + y, true, false);
	}

	private static @NotNull NativeSelectorInput systemInputAtCenter(@NotNull SpatialSelectorSession<@NotNull String> session,
		@NotNull Viewport view) {
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open(true);
		@NotNull CursorRead center = new CursorRead(view.centerX(), view.centerY(), true, false);
		session.applySystemCursor(view, input.sampleSystemCursor(SYSTEM_FRAME, center), 22);
		return input;
	}

	@ParameterizedTest @CsvSource({"0, 0, 2", "3, 1, 3", "5, 0, 2"})
	void aDelayedVerticalMoveFreezesOnlyTheGroupPresentDuringMovement(int initialRows, int rowsBelowCenter,
		int expectedAfterMerge) {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(initialRows);
		@NotNull NativeSelectorInput input = systemInputAtCenter(session, VIEW);
		// Growing from three rows to five puts k3 where k2 was, without changing the item group.
		double y = VIEW.centerY() + (PANEL.headerHeight() - PANEL.footerHeight()) / 2 + rowsBelowCenter * PANEL.rowHeight();
		@NotNull CursorRead moved = new CursorRead(VIEW.centerX(), y, true, false);
		session.applySystemCursor(VIEW, input.sampleSystemCursor(SYSTEM_FRAME, moved), 30);
		if (initialRows > 0) assertRow(session, 2, 0, "k2");
		else assertNoHit(session);
		assertTrue(input.onMove(SYSTEM_FRAME.window(), moved.x(), moved.y(), SYSTEM_FRAME, 31));

		// The next frame merges Preview before sampling the now stationary cursor.
		assertTrue(session.updateContent(batch(2, false, items(5)), 40));
		session.applySystemCursor(VIEW, input.sampleSystemCursor(SYSTEM_FRAME, moved), 40);
		assertRow(session, expectedAfterMerge, 0, "k" + expectedAfterMerge);
		assertTrue(session.updateContent(batch(3, false, List.of(item("hot", 5000))), 50));
		@NotNull @Unmodifiable List<SpatialInventoryView.@NotNull Row> rows = session.snapshot().inventoryView().rows();
		assertEquals("hot", (initialRows > 0 ? rows.getLast() : rows.getFirst()).key());
	}

	private static @NotNull NativeSelectorInput systemInputOnRow(@NotNull SpatialSelectorSession<@NotNull String> session,
		@NotNull Viewport view, @NotNull CursorRead row) {
		@NotNull NativeSelectorInput input = systemInputAtCenter(session, view);
		assertTrue(input.onMove(SYSTEM_FRAME.window(), row.x(), row.y(), SYSTEM_FRAME, 30));
		session.applySystemCursor(view, input.sampleSystemCursor(SYSTEM_FRAME, row), 31);
		assertRow(session, 2, 0, "k2");
		return input;
	}

	@ParameterizedTest @EnumSource(GutterCrossing.class)
	void systemCursorKeepsIntentAcrossTheGutterInEitherCallbackOrderButNotOnPan(@NotNull GutterCrossing crossing) {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
		NativeSelectorInput.@NotNull Frame frame = SYSTEM_FRAME;
		double y = panel.rowCenterY(2);
		@NotNull CursorRead row = cursorAt(VIEW, panel.rowRight() - 1, y);
		@NotNull NativeSelectorInput input = systemInputOnRow(session, VIEW, row);
		assertEquals(new Point(panel.rowRight() - 1, y), session.radialSnapshot().pointer());

		// Move one pixel right, or move the panel one pixel left under the stationary arrow.
		boolean pan = crossing == GutterCrossing.PAN_ONLY;
		@NotNull Viewport view = pan ? new Viewport(VIEW.width(), VIEW.height(), VIEW.viewX() - 1, VIEW.viewY()) : VIEW;
		@NotNull CursorRead gutter = pan ? row : cursorAt(view, panel.rowRight(), y);
		if (crossing == GutterCrossing.CALLBACK_FIRST)
			assertTrue(input.onMove(frame.window(), gutter.x(), gutter.y(), frame, 32));
		session.applySystemCursor(view, input.sampleSystemCursor(frame, gutter), 33);
		assertEquals(new Point(panel.rowRight(), y), session.radialSnapshot().pointer());
		assertNoHit(session);
		session.applySystemCursor(view, input.sampleSystemCursor(frame, gutter), 40);
		session.tickAfterContent(40);
		session.markPresented(session.snapshot(), Set.of());
		if (crossing == GutterCrossing.POLL_FIRST)
			assertTrue(input.onMove(frame.window(), gutter.x(), gutter.y(), frame, 41));
		session.applySystemCursor(view, input.sampleSystemCursor(frame, gutter), 42);
		assertIntentAfterGutter(session, input, view, pan ? PrimaryPress.IGNORED : PrimaryPress.NAVIGATED);
	}

	@ParameterizedTest @CsvSource({"true, 1, NAVIGATED", "false, 1, NAVIGATED", "true, 0.5, IGNORED"})
	void aPanDuringOrAfterThePollCannotEraseOrSupplyTheNativeCrossing(boolean panAtPoll, double nativeStep,
		@NotNull PrimaryPress expected) {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
		@NotNull Viewport start = new Viewport(VIEW.width(), VIEW.height(), VIEW.viewX() + 1, VIEW.viewY());
		@NotNull CursorRead row = cursorAt(start, panel.rowRight() - 1, panel.rowCenterY(2));
		@NotNull NativeSelectorInput input = systemInputOnRow(session, start, row);
		session.markPresented(session.snapshot(), Set.of());

		// One native pixel reaches the displayed row edge. Half a pixel needs the pan to leave the row.
		@NotNull CursorRead gutter = new CursorRead(row.x() + nativeStep, row.y(), true, false);
		session.applySystemCursor(panAtPoll ? VIEW : start, input.sampleSystemCursor(SYSTEM_FRAME, gutter), 33);
		assertNoHit(session);
		if (!panAtPoll) session.constrainPointer(VIEW, 40);
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(input.onMove(SYSTEM_FRAME.window(), gutter.x(), gutter.y(), SYSTEM_FRAME, 41));
		session.applySystemCursor(VIEW, input.sampleSystemCursor(SYSTEM_FRAME, gutter), 42);
		assertIntentAfterGutter(session, input, VIEW, expected);
	}

	private static void assertIntentAfterGutter(@NotNull SpatialSelectorSession<@NotNull String> session,
		@NotNull NativeSelectorInput input, @NotNull Viewport view, @NotNull PrimaryPress expected) {
		NativeSelectorInput.@NotNull Frame frame = SYSTEM_FRAME;
		@NotNull Buttons inGutter = buttons(session);
		assertFalse(inGutter.intentFocused());

		@NotNull Button button = intent(session, 2);
		@NotNull CursorRead target = cursorAt(view, button.centerX(), button.centerY());
		assertTrue(input.onMove(frame.window(), target.x(), target.y(), frame, 43));
		assertTrue(session.canStartSystemCursorEvent());
		session.applySystemCursor(view, input.sampleSystemCursor(frame, target), 44);
		assertNoHit(session);
		@NotNull Buttons atButton = buttons(session);
		@NotNull PrimaryPress press = session.pressPrimary(44);
		if (expected == PrimaryPress.IGNORED) {
			assertEquals(-1, inGutter.intentIndex());
			assertFalse(atButton.intentFocused());
			assertEquals(PrimaryPress.IGNORED, press, "moving from the gutter alone did not depart a row");
			assertFalse(session.isItemActive());
		} else {
			assertAll(() -> assertEquals(2, inGutter.intentIndex()),
				() -> assertTrue(atButton.intentFocused()),
				() -> assertEquals(PrimaryPress.NAVIGATED, press),
				() -> assertEquals("k2", session.snapshot().inventoryView().retainedRowKey()));
		}
	}

	@NotNullByDefault
	private enum BeforeIntentCallback { EARLY_CLICK, SCROLL, REMOVE_ROW, REVOKE_AND_RESTORE }

	@ParameterizedTest @EnumSource(BeforeIntentCallback.class)
	void aDelayedMoveToIntentCanConfirmOnlyAnUninterruptedDeparture(@NotNull BeforeIntentCallback before) {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
		@NotNull CursorRead row = cursorAt(VIEW, panel.rowRight() - 1, panel.rowCenterY(2));
		@NotNull NativeSelectorInput input = systemInputOnRow(session, VIEW, row);
		NativeSelectorInput.@NotNull Frame frame = SYSTEM_FRAME;
		@NotNull Button button = intent(session, 2);
		@NotNull CursorRead target = cursorAt(VIEW, button.centerX(), button.centerY());
		session.applySystemCursor(VIEW, input.sampleSystemCursor(frame, target), 33);
		assertNoHit(session);
		assertFalse(buttons(session).intentFocused(), "the poll alone cannot prove departure from k2");
		switch (before) {
			case EARLY_CLICK -> assertEquals(PrimaryPress.IGNORED, session.pressPrimary(33));
			case SCROLL -> {
				assertTrue(input.onScroll(frame.window(), 0, -0.25, frame, 33));
				assertWindow(session, 0.25);
			}
			case REMOVE_ROW -> assertTrue(session.updateContent(batch(2, true, items(12).stream()
				.filter((@NotNull InventoryRow<@NotNull String> item) -> !item.key().equals("k2")).toList()), 34));
			case REVOKE_AND_RESTORE -> {
				assertTrue(session.updateContent(policy(2, List.of()), 34));
				assertTrue(session.updateContent(policy(3, TYPES), 35));
			}
		}
		// A miss must not be explained by the button moving out from under the arrow.
		assertEquals(before == BeforeIntentCallback.REMOVE_ROW ? "k3" : "k2",
			session.snapshot().inventoryView().rows().get(2).key());
		assertTrue(intent(session, 2).contains(button.centerX(), button.centerY()));
		assertTrue(input.onMove(frame.window(), target.x(), target.y(), frame, 41));
		assertTrue(session.canStartSystemCursorEvent());
		session.applySystemCursor(VIEW, input.sampleSystemCursor(frame, target), 42);
		if (before == BeforeIntentCallback.EARLY_CLICK) {
			assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(42));
			assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
		} else {
			assertEquals(-1, buttons(session).intentIndex());
			assertEquals(PrimaryPress.IGNORED, session.pressPrimary(42));
			assertFalse(session.isItemActive());
		}
	}

	@Test void rowDepartureNeedsRealXMotionAndRowMenuAndBackKeepTheActualCursorAndProjection() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		@NotNull Button intent = intent(session, 2);
		session.constrainPointer(new Viewport(1200, 600, -intent.centerX(), -intent.centerY()), 30);
		assertNoHit(session);
		assertFalse(buttons(session).intentFocused(), "the pan did not move the cursor right from a row");
		@NotNull Viewport narrow = new Viewport(250, 600, -240, 0);
		session.applySystemCursor(narrow, new CursorSample(125, 300, false, false), 31);
		assertRow(session, 2, 0, "k2");
		double gutter = PANEL.layout(session.snapshot().inventoryView()).rowRight();
		session.applySystemCursor(narrow, new CursorSample(gutter - 115, 300, true, false), 32);
		assertNoHit(session);
		assertEquals(2, buttons(session).intentIndex());
		@NotNull CursorSample click = new CursorSample(intent.centerX() - 115, 300 + intent.centerY(), true, true);
		session.applySystemCursor(narrow, click, 33);
		assertTrue(buttons(session).intentFocused());
		SpatialSelectorSession.@NotNull Snapshot listPaint = session.snapshot();
		session.markPresented(listPaint, Set.of());
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(34));
		assertFalse(session.onPaintedPage());
		assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
		assertEquals(new Point(240, 5), menu(session).parentOrigin());
		assertEquals(new Point(380, 65), menu(session).origin());
		assertEquals(narrow, session.snapshot().viewport(), "the offscreen child must not force an initial pan");
		assertEquals(new Point(intent.centerX(), intent.centerY()), session.radialSnapshot().pointer());
		session.pauseSystemCursor();
		assertNull(menu(session).focusId());
		assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
		@NotNull Viewport centered = new Viewport(250, 600, -380, -65);
		session.applySystemCursor(centered, new CursorSample(95, 285, false, false), 35);
		session.markPresented(session.snapshot(), Set.of());
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(36));
		assertEquals(new Point(350, 50), session.radialSnapshot().pointer(), "do not align Y to the row center on Back");
		assertEquals(new Point(350, 50), menu(session).origin());
		assertRow(session, 2, 0, "k2");
		session.markPresented(listPaint, Set.of());
		assertFalse(session.onPaintedPage(), "a prior visit to this list is not a paint of the returned page");
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.onPaintedPage());
	}

	@Test void pausingTheSystemCursorClearsPointingAndKeepsEdgeTimeStoppedUntilAFreshSample() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		session.applySystemCursor(VIEW, null, 22);
		assertNoHit(session);
		assertEquals(-1, buttons(session).intentIndex());
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(23));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(23), "the old row is not a release hit while pointing is paused");
		@NotNull CursorSample below = new CursorSample(600, 360, false, false);
		session.applySystemCursor(VIEW, below, 30);
		session.tickAfterContent(80);
		assertWindow(session, 0.15);
		session.pauseSystemCursor();
		session.constrainPointer(VIEW, 100);
		session.tickAfterContent(150);
		session.scrollRows(1, 151);
		assertTrue(session.updateContent(batch(2, false, List.of(item("k0", 999))), 200));
		session.tickAfterContent(300);
		assertWindow(session, 0.15);
		session.applySystemCursor(VIEW, below, 1000);
		session.tickAfterContent(1000);
		assertWindow(session, 0.15);
		session.tickAfterContent(1050);
		assertWindow(session, 0.30);
		assertTrue(session.onPaintedPage());
	}

	@Test void firstBatchAndRelayoutNeverPlaceTheSystemCursorOverARowOrRestorePausedBackFocus() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(0);
		@NotNull Button back = PANEL.layout(session.snapshot().inventoryView()).backButton(PANEL.buttons());
		session.applySystemCursor(VIEW, new CursorSample(360 + back.centerX(), 300, true, false), 30);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.pauseSystemCursor();
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		assertNull(session.radialSnapshot().focusId());
		assertTrue(session.updateContent(batch(2, false, items(1)), 31));
		assertNoHit(session);
		session.applySystemCursor(VIEW, new CursorSample(600, 270, false, false), 32);
		session.updateListGeometry(new ListGeometry(5, 200, 24, 24, 12, 70), 33);
		assertEquals(new Point(240, -30), session.radialSnapshot().pointer());
		assertNoHit(session);
		assertTrue(session.updateContent(batch(3, false, items(5)), 34));
		assertRow(session, 1, 0, "k1");
		assertEquals(new Point(240, -30), session.radialSnapshot().pointer());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void samePageReplacementUsesTheLatestDirectRowButCannotTransferAnIntentPress(boolean viaIntent) {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		if (viaIntent) {
			@NotNull Button button = intent(session, 2);
			session.applySystemCursor(VIEW, new CursorSample(360 + button.centerX(), 300 + button.centerY(), true, true), 30);
			assertTrue(buttons(session).intentFocused());
		}
		SpatialSelectorSession.@NotNull InventoryInput click = Objects.requireNonNull(session.previewInventoryInput());
		@NotNull @Unmodifiable List<@NotNull InventoryRow<@NotNull String>> replacement = items(12).stream()
			.map(row -> row.key().equals("k2") ? item("other", 998) : row).toList();
		assertTrue(session.updateContent(batch(2, true, replacement), 31));
		assertTrue(session.onPaintedPage());
		assertTrue(session.canStartSystemCursorEvent(), "the same list takes its latest authorized row under the cursor");
		if (viaIntent) {
			assertEquals(PrimaryPress.IGNORED, session.pressPrimary(31, click));
			assertFalse(session.isItemActive());
		} else {
			assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(31, click));
			assertEquals(new SelectorIntent.SelectInventory<>(TARGET, FENCE, "ref:other",
				TARGET.resolvedTarget().targetType().defaultPingType(), REQUEST), session.releaseIntent(31, click));
		}
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> systemRowMenu() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		@NotNull Button button = intent(session, 2);
		session.applySystemCursor(VIEW, new CursorSample(360 + button.centerX(), 300 + button.centerY(), true, true), 30);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(31));
		assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
		assertFalse(session.canStartSystemCursorEvent());
		return session;
	}

	@Test void aStationaryCursorCannotStartANewEventAfterAnUnpaintedRowMenuMoveOrSectorReorder() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemRowMenu();
		session.updateListGeometry(new ListGeometry(5, 220, 20, 20, 10, 60), 32);
		@NotNull Viewport centered = new Viewport(1200, 600, -410, -65);
		session.applySystemCursor(centered, new CursorSample(600, 300, true, true), 33);
		assertEquals(menu(session).origin(), session.radialSnapshot().pointer());
		assertNull(menu(session).focusId());
		session.markPresented(session.snapshot(), Set.of());
		long generation = session.pageGeneration();
		assertTrue(session.canStartSystemCursorEvent());
		// A previous event merged Preview and narrowed the panel, moving the radial origin 30 pixels left.
		assertTrue(session.updateContent(policy(2, TYPES), 34));
		session.updateListGeometry(PANEL, 34);
		assertEquals(new Point(380, 65), menu(session).origin());
		assertEquals(new Point(410, 65), session.radialSnapshot().pointer());
		assertTrue(Objects.requireNonNull(menu(session).focusId()).endsWith(":" + REQUEST.id()));
		assertEquals(generation, session.pageGeneration());
		assertTrue(session.onPaintedPage());
		assertFalse(session.canStartSystemCursorEvent(), "the painted deadzone cannot become an unseen leaf click");
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.canStartSystemCursorEvent());
		assertTrue(session.updateContent(policy(3, List.of(ATTENTION, REQUEST)), 35));
		assertTrue(Objects.requireNonNull(menu(session).focusId()).endsWith(":" + ATTENTION.id()));
		assertFalse(session.canStartSystemCursorEvent(), "equal sector counts do not imply the same actions");
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.canStartSystemCursorEvent());
		assertTrue(session.updateContent(policy(4, List.of(ATTENTION)), 36));
		assertFalse(session.canStartSystemCursorEvent(), "a removed choice also changes the hit layout");
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void focusAndReferenceChangesAdmitANewEventButItsOwnRefreshRevalidatesOnlyThePressedType(boolean revoked) {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemRowMenu();
		@NotNull Viewport centered = new Viewport(1200, 600, -380, -65);
		session.applySystemCursor(centered, new CursorSample(600, 300, true, true), 32);
		session.markPresented(session.snapshot(), Set.of());
		session.applySystemCursor(centered, new CursorSample(630, 300, true, false), 33);
		assertTrue(session.canStartSystemCursorEvent(), "a focus change is not a relayout");
		assertTrue(session.updateContent(policy(2, TYPES), 34));
		assertTrue(session.canStartSystemCursorEvent(), "a new row reference is not a relayout");
		SpatialSelectorSession.@NotNull FreeItemRelease click = Objects.requireNonNull(session.previewFreeItemRelease());
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(35, click));
		assertTrue(session.updateContent(policy(3, revoked ? List.of(ATTENTION) : TYPES), 35));
		session.updateListGeometry(new ListGeometry(5, 360, 20, 20, 10, 60), 35);
		assertTrue(session.onPaintedPage());
		assertFalse(session.canStartSystemCursorEvent());
		@NotNull SelectorIntent<@NotNull String> result = session.releaseIntent(35, click);
		if (revoked) assertInstanceOf(SelectorIntent.None.class, result);
		else assertEquals(new SelectorIntent.SelectInventory<>(TARGET, FENCE, "renewed:3",
			TARGET.resolvedTarget().targetType().defaultPingType(), REQUEST), result);
	}

	@Test void revokingARowMenuReturnsToAnUnpaintedListEvenThoughTheInventoryPathSurvives() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemRowMenu();
		session.applySystemCursor(VIEW, new CursorSample(600, 300, true, true), 32);
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.onPaintedPage());
		long generation = session.pageGeneration();
		assertTrue(session.updateContent(batch(2, true, List.of(item("replacement", 100))), 33));
		assertTrue(session.inventoryPathActive());
		assertFalse(session.isItemActive());
		assertNotEquals(generation, session.pageGeneration());
		assertFalse(session.canStartSystemCursorEvent());
		assertFalse(session.onPaintedPage());
		assertRow(session, 0, 0, "replacement");
		assertEquals(new Point(240, 0), session.radialSnapshot().pointer());
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.onPaintedPage());
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(34));
	}

	@Test void anAutomaticReturnCannotMoveTheSystemCursorOrUnlockTheParentOnAPanOrWindowReentry() {
		@NotNull SpatialSelectorSession<@NotNull String> session = systemList(12);
		session.applySystemCursor(VIEW, new CursorSample(440, 180, true, true), 291);
		revokeLastInventoryGroup(session);
		assertFalse(session.onPaintedPage());
		assertEquals(new Point(80, -120), session.radialSnapshot().pointer());
		@NotNull Viewport panned = new Viewport(1200, 600, -240, 5);
		session.constrainPointer(panned, 293);
		assertEquals(new Point(80, -125), session.radialSnapshot().pointer());
		assertNull(menu(session).focusId());
		session.pauseSystemCursor();
		session.applySystemCursor(panned, new CursorSample(440, 180, false, false), 294);
		session.markPresented(session.snapshot(), Set.of());
		assertTrue(session.onPaintedPage());
		assertNull(menu(session).focusId());
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(295));
		session.applySystemCursor(panned, new CursorSample(440, 179, false, true), 296);
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(297));
		assertEquals(LEVEL.ref(), assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(297)).property().ref());
	}

	@ParameterizedTest @CsvSource({"PING_KEY_AND_LEFT_CLICK, IGNORED", "LEFT_CLICK_ONLY, CONFIRM"})
	void directRowsUseFreeWheelBoundariesAndOnlyClickOnlyRequestsConfirmation(
		@NotNull WheelControlMode mode, @NotNull PrimaryPress expected) {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, mode, false, true);
		session.scrollRows(0.5, 30);
		assertRow(session, 2, 0.5, "k2");
		session.scrollRows(0.25, 31);
		assertRow(session, 3, 0.75, "k3"); // Its inclusive upper edge is now under the pointer.
		assertEquals(3, buttons(session).intentIndex());
		assertEquals(expected, session.pressPrimary(32));
		assertTrue(session.inventoryPathActive());
		assertRelease(session, 33, "ref:k3", REQUEST);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(35));
	}

	@ParameterizedTest @CsvSource({"PING_KEY_AND_LEFT_CLICK, false, true", "LEFT_CLICK_ONLY, true, false"})
	void measuredIntentCanBeReachedDirectlyOrAcrossTheGutterAndBothBackPressesReturnOneLevel(
		@NotNull WheelControlMode mode, boolean hover, boolean split) {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, mode, hover, true);
		@NotNull var sizes = new SpatialInventoryLayout.ButtonSizes(96, 110, 18, 1);
		@NotNull var metrics = new SpatialInventoryLayout.Metrics(5, 160, 20, 20, 10, sizes);
		session.prepareInventoryGeometry(view -> {
			assertNotNull(view.buttons(), "button geometry is needed before measurement, even with a row menu open");
			return ListGeometry.fromMetrics(metrics, 60);
		}, row -> null, 30);
		@NotNull SpatialInventoryLayout panel = metrics.layout(session.snapshot().inventoryView(), 0, 0);
		if (split) {
			session.moveGui(panel.rowRight() - panel.centerX(), 0, 31);
			assertNoHit(session);
			assertEquals(2, buttons(session).intentIndex());
			assertFalse(buttons(session).intentFocused());
			assertEquals(PrimaryPress.IGNORED, session.pressPrimary(32));
		}
		@NotNull Button intent = panel.intentButton(sizes, 2);
		// Well past the old Forward stroke and outside the fallback font's narrower frame.
		session.moveGui(intent.right() - 1 - Objects.requireNonNull(session.radialSnapshot().pointer()).x(), 0, 33);
		assertNoHit(session);
		assertTrue(buttons(session).intentFocused());
		assertNull(buttons(session).intentDwell());
		session.tick(500);
		assertFalse(session.isItemActive());
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(501));
		assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
		assertEquals(-1, buttons(session).intentIndex());
		assertNull(menu(session).focusId());
		session.moveGui(-30, -12, 502); // Back on the row menu inside the stroke.
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(503));
		assertRow(session, 2, 0, "k2");
		@NotNull Button back = metrics.layout(session.snapshot().inventoryView(), 0, 0).backButton(sizes);
		@NotNull Point pointer = Objects.requireNonNull(session.radialSnapshot().pointer());
		session.moveGui(back.left() + 1 - pointer.x(), back.centerY() - pointer.y(), 504);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertNull(session.radialSnapshot().dwellWindow());
		session.tick(1000);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(1001));
		assertTrue(menu(session).menuId().endsWith(":content"));
		assertFalse(session.inventoryPathActive());
		assertEquals(menu(session).origin(), session.radialSnapshot().pointer());
	}

	@Test void emptyListHasOnlyFixedLeftBackEvenWithItsParentOnTheRight() {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(0, WheelControlMode.LEFT_CLICK_ONLY, false, true);
		assertTrue(menu(session).parentOrigin().x() > menu(session).origin().x());
		assertEquals(-1, buttons(session).intentIndex());
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(30));
		point(session, PANEL.layout(session.snapshot().inventoryView()).backButton(PANEL.buttons()), 31);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(32));
		assertTrue(menu(session).menuId().endsWith(":content"));
	}

	@ParameterizedTest @ValueSource(doubles = {-1, 0.5})
	void crossingEitherEdgeDoesNotEngageGesturesAndBackHoverRestartsAfterWheelInput(double delta) {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, WheelControlMode.PING_KEY_AND_LEFT_CLICK, true, true);
		session.moveGui(-170, -30, 30);
		session.moveGui(5, 20, 90); // The side gesture's vertical cone and Y lock must both be absent.
		assertEquals(new Point(75, -10), session.radialSnapshot().pointer());
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		session.tick(500);
		session.moveGui(165, 10, 501);
		session.moveGui(165, 30, 502);
		assertEquals(new Point(405, 30), session.radialSnapshot().pointer());
		assertNoHit(session);
		session.tick(900);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		point(session, PANEL.layout(session.snapshot().inventoryView()).backButton(PANEL.buttons()), 901);
		assertEquals(901, Objects.requireNonNull(session.radialSnapshot().dwellWindow()).startMillis());
		session.scrollRows(delta, 1100);
		assertWindow(session, Math.max(0, delta));
		assertNoHit(session);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertNull(session.radialSnapshot().dwellWindow());
		session.tick(1101);
		assertEquals(1101, Objects.requireNonNull(session.radialSnapshot().dwellWindow()).startMillis());
		session.tick(1350);
		assertTrue(session.inventoryPathActive());
		session.tick(1351);
		assertTrue(menu(session).menuId().endsWith(":content"));
	}

	@Test void edgeScrollingOverBackRestartsItsDwellAndFreshHoverStillReturnsAfterScrollingStops() {
		@NotNull BigDecimal cap = new BigDecimal("0.30");
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setWheelControlMode(WheelControlMode.PING_KEY_AND_LEFT_CLICK);
		settings.setSubmenuHoverEnabled(true);
		settings.setContentIntentEnabled(true);
		settings.setGestureAwarenessEnabled(true);
		settings.setInventoryMaxWidthFraction(cap);
		settings.setInventoryMaxHeightFraction(cap);
		@NotNull SpatialInventoryLayout.Metrics metrics = SpatialInventoryLayout.measure(640, 240, 9, 1.0,
			cap.doubleValue(), cap.doubleValue());
		assertEquals(1, metrics.visibleRows());
		@NotNull ListGeometry geometry = ListGeometry.fromMetrics(metrics, 60);
		@NotNull Viewport viewport = new Viewport(640, 240, -240, 0);
		@NotNull SpatialSelectorSession<@NotNull String> session = new SpatialSelectorSession<>(TARGET, Map.of(),
			settings.snapshot(), FENCE, (target, fence) -> null, geometry);
		assertTrue(session.open(0));
		session.constrainPointer(viewport, 1);
		assertTrue(session.updateContent(batch(1, false, items(30)), 2));
		session.moveGui(80, -80, 10);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(11));
		session.moveGui(160, 80, 20);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(21));
		assertTrue(session.inventoryPathActive());
		assertEquals(InventoryInteractionMode.FREE, session.snapshot().inventoryView().interactionMode());

		session.scrollRows(5, 25);
		assertRow(session, 5, 5, "k5");
		@NotNull SpatialInventoryLayout panel = geometry.layout(session.snapshot().inventoryView());
		@NotNull Button back = panel.backButton(geometry.buttons());
		double targetY = back.centerY() - 9.0;
		assertTrue(back.contains(back.centerX(), targetY));
		assertTrue(targetY < panel.rowsTop(), "the Back button extends into the top edge-scroll band");
		@NotNull Point pointer = Objects.requireNonNull(session.radialSnapshot().pointer());
		session.moveGui(back.centerX() - pointer.x(), targetY - pointer.y(), 30);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertEquals(30, Objects.requireNonNull(session.radialSnapshot().dwellWindow()).startMillis());
		assertEquals(250, Objects.requireNonNull(session.radialSnapshot().dwellWindow()).durationMillis());

		session.tick(80);
		assertWindow(session, 4.85);
		assertTrue(session.snapshot().inventory().open());
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertNull(session.radialSnapshot().dwellWindow());
		for (long now = 130; now <= 280; now += 50) {
			session.tick(now);
			assertTrue(session.inventoryPathActive(), "the old Back dwell must not complete while edge scrolling at " + now);
			assertTrue(session.snapshot().inventoryView().backAffordance().focused());
			assertNull(session.radialSnapshot().dwellWindow());
		}
		assertWindow(session, 4.25);

		session.moveGui(0, 9, 281); // Still over Back, but within the row-height band so scrolling stops.
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertEquals(281, Objects.requireNonNull(session.radialSnapshot().dwellWindow()).startMillis());
		session.tick(530);
		assertTrue(session.inventoryPathActive(), "the fresh Back dwell keeps running until its full interval");
		assertEquals(281, Objects.requireNonNull(session.radialSnapshot().dwellWindow()).startMillis());
		assertWindow(session, 4.25);
		session.tick(531);
		assertFalse(session.inventoryPathActive());
		assertFalse(session.snapshot().inventory().open());
		assertTrue(menu(session).menuId().endsWith(":content"));
	}

	@Test void edgeScrollingUnderAClippedIntentButtonRequiresFreshRowContactBeforeClickOrHover() {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, WheelControlMode.PING_KEY_AND_LEFT_CLICK, true, true);
		session.scrollRows(0.75, 30);
		session.moveGui(0, -43, 31);
		assertRow(session, 0, 0.75, "k0");
		@NotNull Button button = intent(session, 0);
		session.moveGui(button.centerX() - 240, 0, 32);
		session.moveGui(0, -3, 33); // Above the row area, but still inside the button.
		assertEquals(32, Objects.requireNonNull(buttons(session).intentDwell()).startMillis());
		session.tick(52);
		assertTrue(session.snapshot().inventory().windowStart() < 0.75);
		assertTrue(intent(session, 0).contains(button.centerX(), -46), "geometry alone still hits the old button");
		assertEquals(-1, buttons(session).intentIndex());
		assertFalse(buttons(session).intentFocused());
		assertNull(buttons(session).intentDwell());
		for (long now = 72; now <= 152; now += 20) session.tick(now);
		assertFalse(session.isItemActive());
		assertNoHit(session);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(153));
		session.moveGui(0, 3, 154);
		assertEquals(-1, buttons(session).intentIndex(), "returning to row height outside the rows is not a hit");
		session.moveGui(240 - button.centerX(), 0, 155);
		assertEquals(0, buttons(session).intentIndex());
		point(session, intent(session, 0), 156);
		session.tick(275);
		assertFalse(session.isItemActive());
		session.tick(276);
		assertEquals("k0", session.snapshot().inventoryView().retainedRowKey());
	}

	@ParameterizedTest @ValueSource(doubles = {-1, 0.25})
	void wheelOnIntentRequiresFreshRowContactEvenAtAnEndpointAndOnlyFreshHoverCanEnter(double delta) {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, WheelControlMode.PING_KEY_AND_LEFT_CLICK, true, true);
		@NotNull Button button = intent(session, 2);
		point(session, button, 30);
		assertEquals(30, Objects.requireNonNull(buttons(session).intentDwell()).startMillis());
		session.scrollRows(delta, 145);
		assertWindow(session, Math.max(0, delta));
		assertNoHit(session);
		assertEquals(-1, buttons(session).intentIndex());
		assertNull(buttons(session).intentDwell());
		session.tick(500);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(501));
		@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
		session.moveGui(panel.rowRight() - button.centerX(), 0, 502);
		point(session, button, 503);
		assertEquals(-1, buttons(session).intentIndex());
		session.moveGui(panel.centerX() - button.centerX(), 0, 504);
		assertEquals(2, buttons(session).intentIndex());
		point(session, intent(session, 2), 505);
		assertEquals(505, Objects.requireNonNull(buttons(session).intentDwell()).startMillis());
		assertTrue(session.updateContent(policy(2, List.of(ATTENTION)), 600));
		session.tick(624);
		assertFalse(session.isItemActive());
		session.tick(625);
		assertTrue(session.isItemActive());
		session.moveGui(100, 50, 626);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(627));
		assertRelease(session, 628, "renewed:2", ATTENTION);
	}

	@Test void intentIsNeverADirectReleaseAndRestoringPermissionDoesNotRestoreItsHover() {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, WheelControlMode.PING_KEY_AND_LEFT_CLICK, true, true);
		point(session, intent(session, 2), 30);
		assertNotNull(buttons(session).intentDwell());
		assertTrue(session.updateContent(policy(2, List.of()), 100));
		assertEquals(-1, buttons(session).intentIndex());
		assertNull(buttons(session).intentDwell());
		assertTrue(session.updateContent(policy(3, TYPES), 101));
		session.tick(200);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(201));
		session.moveGui(PANEL.layout(session.snapshot().inventoryView()).centerX() - intent(session, 2).centerX(), 0, 202);
		point(session, intent(session, 2), 203);
		assertTrue(buttons(session).intentFocused());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(204));
	}

	@Test void disabledContentIntentHasNoButtonAndClickConfirmsOnlyAuthorizedAttention() {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, WheelControlMode.LEFT_CLICK_ONLY, true, false);
		assertEquals(-1, buttons(session).intentIndex());
		@NotNull Button absent = intent(session, 2);
		point(session, absent, 30);
		assertNoHit(session);
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(31));
		session.moveGui(PANEL.layout(session.snapshot().inventoryView()).centerX() - absent.centerX(), 0, 32);
		assertTrue(session.updateContent(policy(2, List.of(REQUEST)), 33));
		assertEquals(PrimaryPress.IGNORED, session.pressPrimary(34));
		assertTrue(session.updateContent(policy(3, TYPES), 35));
		assertEquals(-1, buttons(session).intentIndex());
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(36));
		assertRelease(session, 36, "renewed:3", ATTENTION);
	}

	@Test void clickingBesideAClippedRowExposesItWithoutSelectingTheAdjacentRow() {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, WheelControlMode.LEFT_CLICK_ONLY, true, true);
		session.scrollRows(0.75, 30);
		session.moveGui(0, -43, 31);
		assertRow(session, 0, 0.75, "k0");
		@NotNull Button button = intent(session, 0);
		// The bottom of the button is below the tiny visible fragment of k0.
		session.moveGui(button.centerX() - 240, button.bottom() - 1 + 43, 32);
		assertNoHit(session);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(33));
		assertEquals("k0", session.snapshot().inventoryView().retainedRowKey());
		assertWindow(session, 0);
		assertEquals(new Point(240, -35), menu(session).parentOrigin());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void clickingATypeRevalidatesThatChoiceRatherThanTheLeafUnderThePointerAfterRefresh(boolean revoke) {
		@NotNull SpatialSelectorSession<@NotNull String> session = buttons(12, WheelControlMode.LEFT_CLICK_ONLY, true, true);
		point(session, intent(session, 2), 30);
		assertEquals(PrimaryPress.NAVIGATED, session.pressPrimary(31));
		SpatialController.@NotNull ChoiceView request = menu(session).choices().stream()
			.filter(choice -> REQUEST.displayKey().equals(choice.label())).findFirst().orElseThrow();
		double angle = Math.toRadians(request.startDegrees() + request.spanDegrees() / 2);
		session.moveGui(30 * Math.sin(angle), -30 * Math.cos(angle), 32);
		SpatialSelectorSession.@NotNull FreeItemRelease clicked = Objects.requireNonNull(session.previewFreeItemRelease());
		assertEquals(PrimaryPress.CONFIRM, session.pressPrimary(33));
		assertTrue(session.updateContent(policy(2, revoke ? List.of(ATTENTION) : TYPES), 33));
		session.updateListGeometry(new ListGeometry(5, 360, 20, 20, 10, 60), 33);
		assertNotEquals(request.id(), menu(session).focusId());
		@NotNull SelectorIntent<@NotNull String> result = session.releaseIntent(33, clicked);
		if (revoke) assertInstanceOf(SelectorIntent.None.class, result);
		else assertEquals(new SelectorIntent.SelectInventory<>(TARGET, FENCE, "renewed:2",
			TARGET.resolvedTarget().targetType().defaultPingType(), REQUEST), result);
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(34, clicked));
	}

	@ParameterizedTest @CsvSource({"1, 0", "4, 1", "5, 2", "6, 2", "300, 2"})
	void defaultHoldReleasesTheActualRowUnderThePanelCenter(int count, int expected) {
		@NotNull SpatialSelectorSettings live = preferences(); // No mode override: this is the first-release policy.
		@NotNull SpatialSelectorSession<@NotNull String> session = enter(count, live, PANEL, VIEW);
		live.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		assertEquals(InventoryInteractionMode.FREE, session.snapshot().inventoryView().interactionMode());
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		assertRow(session, expected, 0, "k" + expected);
		assertTrue(session.snapshot().inventoryView().selectedRowCommittable());
		assertRelease(session, 271, "ref:k" + expected, REQUEST);
	}

	@Test void emptyListCannotSubmitOrEnterARow() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(0);
		session.scrollRows(1, 275);
		assertNoHit(session);
		assertWindow(session, 0);
		assertFalse(session.snapshot().inventoryView().forwardAvailable());
		session.moveGui(150, 0, 280);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(281));
	}

	@Test void firstNonemptyBatchUsesItsFinalMeasurementNotTheEmptyPanelOrAnIntermediateCapacity() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(0);
		session.moveGui(34, 0, 279); // Inside the empty panel. A separate sample avoids the vertical cone.
		session.moveGui(0, 90, 280);
		@NotNull ListGeometry small = new ListGeometry(1, 160, 42, 20, 10, 60);
		session.prepareInventoryGeometry(view -> view.rows().isEmpty() ? small : PANEL,
			row -> new SpatialInventoryView.RowDisplay(Component.literal(row.label())), 281);
		assertEquals(new Point(274, 90), session.snapshot().radial().pointer());
		assertTrue(session.updateContent(batch(2, false, items(20)), 282));
		assertRow(session, 2, 0, "k2");
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		assertRelease(session, 283, "ref:k2", REQUEST);

		@NotNull SpatialSelectorSession<@NotNull String> shortList = open(1, preferences(), small, VIEW);
		assertEquals(16, shortList.snapshot().radial().pointer().y(), 1e-9, "the center is in the header, above [6,26)");
		assertRelease(shortList, 271, "ref:k0", REQUEST);
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> firstBatchAfterSideMove(int dx) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(0);
		session.moveGui(dx, 0, 280);
		assertTrue(session.updateContent(batch(2, false, items(8)), 290));
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		return session;
	}

	@ParameterizedTest @ValueSource(ints = {-125, 125})
	void firstBatchRecenteringClearsSideFocusBeforeTheNextVerticalHit(int dx) {
		@NotNull SpatialSelectorSession<@NotNull String> session = firstBatchAfterSideMove(dx);
		assertFalse(session.snapshot().inventoryView().backAffordance().focused());
		session.moveGui(0, 45, 300);
		assertRow(session, 4, 0, "k4");
		assertRelease(session, 301, "ref:k4", REQUEST);
	}

	@Test void forwardTravelBeforeTheFirstBatchCannotCompleteANewStroke() {
		@NotNull SpatialSelectorSession<@NotNull String> session = firstBatchAfterSideMove(125);
		session.moveGui(95, 0, 300); // Only 15 beyond the panel, inside the 20-unit deadzone.
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		session.moveGui(45, 0, 301); // Now the fresh stroke reaches 60 from the edge.
		assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
	}

	@ParameterizedTest @CsvSource({"false, 537, 4", "true, 537, 4", "false, 536.999999999, 3"})
	void nativeScaleThreeKeepsTheSameHalfOpenRowBoundaryAcrossCallbacks(boolean split, double finalY, int expected) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryInteractionMode(InventoryInteractionMode.FREE);
		@NotNull SpatialSelectorSession<@NotNull String> session = details(batch(1, false, items(9)), settings,
			new ListGeometry(9, 160, 35, 22, 15, 60), new Viewport(640, 360, -240, 128));
		session.moveGui(160, -48, 150);
		session.tick(270);
		assertEquals(new Point(240, -128), session.snapshot().radial().pointer());

		// Rows start at -217. Native Y=537 lands exactly on k4's top (-129), not in k3.
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		if (split) {
			assertTrue(input.onMove(7, 960, 539, frame, 280));
			assertTrue(input.onMove(7, 960, 538, frame, 281));
		}
		assertTrue(input.onMove(7, 960, finalY, frame, 282));
		assertEquals(-129, session.snapshot().radial().pointer().y(), 1e-9);
		assertRow(session, expected, 0, "k" + expected);
		assertRelease(session, 283, "ref:k" + expected, REQUEST);
	}

	@ParameterizedTest @ValueSource(ints = {5, 6, 300})
	void directHitsStayInTheSameWindowAtEveryListLength(int count) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(count);
		SpatialController.@NotNull Snapshot before = session.snapshot().radial();
		session.moveGui(0, -35, 280);
		assertRow(session, 0, 0, "k0");
		for (int i = 1; i <= 4; i++) {
			session.moveGui(0, 9.75, 280 + 3L * i);
			assertRow(session, i - 1, 0, "k" + (i - 1));
			session.moveGui(0, 0.25, 281 + 3L * i);
			assertRow(session, i, 0, "k" + i);
			session.moveGui(0, 10, 282 + 3L * i);
		}
		assertEquals(new Point(240, 45), session.snapshot().radial().pointer());
		session.moveGui(0, 9.75, 300);
		ticks(session, 300, 800);
		assertRow(session, 4, 0, "k4");
		assertEquals(54.75, session.snapshot().radial().pointer().y(), 1e-9);
		assertEquals(before.trail(), session.snapshot().radial().trail());
		session.moveGui(0, -Double.MAX_VALUE, 801);
		assertNoHit(session);
		session.moveGui(0, Double.MAX_VALUE, 802);
		assertNoHit(session);
		assertWindow(session, 0);
		session.moveGui(0, -1, 803);
		assertEquals(298, session.snapshot().radial().pointer().y(), 1e-9, "no overshoot debt at the screen edge");
	}

	@Test void growthUnderAnInRowPointerPreservesTheLastVisibleKeyWithoutScrolling() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(5);
		session.moveGui(0, 48, 280);
		assertTrue(session.updateContent(batch(2, false, List.of(item("hot", 5000))), 281));
		assertEquals("hot", session.snapshot().inventory().entries().getLast().key());
		ticks(session, 281, 1281);
		assertRow(session, 4, 0, "k4");
		assertTrue(session.updateContent(batch(3, true, items(5)), 1282));
		assertRow(session, 4, 0, "k4");
		assertEquals(new Point(240, 48), session.snapshot().radial().pointer());
		assertRelease(session, 1283, "ref:k4", REQUEST);
	}

	@Test void discoveryAndAutomaticAlignmentDoNotFreezeSortingButRealInRowTravelDoes() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(2);
		// k0 starts three quarters down [-15,5). After two insertions its row is [5,25).
		assertTrue(session.updateContent(batch(2, false, List.of(item("a", 2000), item("b", 3000))), 280));
		assertRow(session, 2, 0, "k0");
		assertEquals(20, session.snapshot().radial().pointer().y(), 1e-9);
		assertTrue(session.updateContent(batch(3, false, List.of(item("c", 4000))), 281));
		assertRow(session, 3, 0, "k0");
		assertEquals(20, session.snapshot().radial().pointer().y(), 1e-9, "already inside [15,35)");
		assertTrue(session.updateContent(batch(4, false, List.of(item("d", 5000))), 282));
		assertRow(session, 4, 1, "k0");
		session.moveGui(0, 0.25, 283);
		assertTrue(session.updateContent(batch(5, false, List.of(item("e", 6000))), 284));
		assertEquals("e", session.snapshot().inventory().entries().getLast().key());
		assertTrue(session.updateContent(batch(6, false, List.of(item("k0", 0))), 285));
		assertRow(session, 4, 1, "k0");
		assertEquals(0L, session.snapshot().inventoryView().rows().get(4).count());
		assertEquals(20.25, session.snapshot().radial().pointer().y(), 1e-9);
		assertRelease(session, 286, "ref:k0", REQUEST);
	}

	@Test void resizingClampsTheOldSlotAndRestoresTheInRowFractionButPanningNeedsNoCompensation() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		session.scrollRows(5.5, 280);
		session.moveGui(0, 40, 281); // Three quarters down k9, which spans [25,45).
		assertRow(session, 9, 5.5, "k9");
		session.updateListGeometry(new ListGeometry(2, 160, 20, 24, 10, 60), 283);
		assertRow(session, 9, 8, "k9");
		assertEquals(23, session.snapshot().radial().pointer().y(), 1e-9, "three quarters down [5,29)");
		long epoch = session.snapshot().radial().trailEpoch();
		session.constrainPointer(new Viewport(1200, 600, -185, -105), 284);
		session.constrainPointer(new Viewport(1200, 600, -310, 80), 285);
		assertEquals(new Point(240, 23), session.snapshot().radial().pointer());
		assertEquals(epoch, session.snapshot().radial().trailEpoch());
		session.moveGui(0, -18.25, 286);
		assertRow(session, 8, 8, "k8");
		assertEquals(4.75, session.snapshot().radial().pointer().y(), 1e-9);
	}

	@ParameterizedTest @CsvSource({"66, 9", "-56, 3"})
	void growingTheWindowHitsTheNewlyVisibleRowAtTheFormerlyEmptyPoint(int y, int index) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(10);
		session.scrollRows(4, 280);
		session.moveGui(0, y, 282);
		assertNoHit(session);
		// [k4..k8] grows to [k3..k9]. Only the new neighbors cover Y=-56 and Y=66.
		session.updateListGeometry(new ListGeometry(7, 160, 20, 20, 10, 60), 283);
		assertEquals(new Point(240, y), session.snapshot().radial().pointer());
		session.tick(333);
		assertRow(session, index, 3, "k" + index);
		assertRelease(session, 334, "ref:k" + index, REQUEST);
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> clippedLastVisibleRow() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(10);
		session.moveGui(0, 45, 280);
		assertRow(session, 4, 0, "k4");
		session.constrainPointer(new Viewport(1200, 200, -240, 99), 281);
		assertEquals(0, session.snapshot().radial().pointer().y(), 1e-9);
		assertRow(session, 2, 0, "k2"); // The pending restoration cannot override a current hit.
		return session;
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void aClippedRowRealignsWhenReachableUnlessRealInputHasTakenOver(boolean moveWhileClipped) {
		@NotNull SpatialSelectorSession<@NotNull String> session = clippedLastVisibleRow();
		if (moveWhileClipped) session.moveGui(0, -20, 282);
		session.constrainPointer(VIEW, 283);
		assertRow(session, moveWhileClipped ? 1 : 4, 0, moveWhileClipped ? "k1" : "k4");
		assertEquals(moveWhileClipped ? -20 : 45, session.snapshot().radial().pointer().y(), 1e-9);
	}

	@Test void restoringTheViewportKeepsTheOnlyRemainingRowUnderTheClippedPointer() {
		@NotNull SpatialSelectorSession<@NotNull String> session = clippedLastVisibleRow();
		assertTrue(session.updateContent(batch(2, true, List.of(item("k4", 1))), 282));
		assertRow(session, 0, 0, "k4"); // The only row now spans [-5,15), not [35,55).
		session.constrainPointer(VIEW, 283);
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		assertRelease(session, 284, "ref:k4", REQUEST);
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void aClippedHeightSurvivesAQuantityChangeButCannotSelectAReplacement(boolean replace) {
		@NotNull SpatialSelectorSession<@NotNull String> session = clippedLastVisibleRow();
		assertTrue(session.updateContent(batch(2, false, List.of(item("k4", 1))), 282));
		if (replace) {
			@NotNull @Unmodifiable List<@NotNull InventoryRow<@NotNull String>> rows = items(10).stream()
				.map((@NotNull InventoryRow<@NotNull String> row) -> row.key().equals("k4") ? item("other", 996) : row).toList();
			assertTrue(session.updateContent(batch(3, true, rows), 283));
		}
		session.constrainPointer(VIEW, 284);
		assertEquals(new Point(240, replace ? 0 : 45), session.snapshot().radial().pointer());
		assertRelease(session, 285, replace ? "ref:k2" : "ref:k4", REQUEST);
	}

	@Test void resizingAClippedRowRestoresItsFractionInsteadOfStartingEdgeScroll() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(10);
		session.moveGui(0, 45, 280);
		session.constrainPointer(new Viewport(1200, 200, -240, 59), 281);
		assertEquals(new Point(240, 40), session.snapshot().radial().pointer()); // One quarter down k4.
		session.updateListGeometry(new ListGeometry(2, 160, 20, 24, 10, 60), 282);
		session.constrainPointer(VIEW, 283);
		ticks(session, 283, 483);
		assertRow(session, 4, 3, "k4");
		assertEquals(new Point(240, 11), session.snapshot().radial().pointer()); // One quarter down [5,29).
		assertRelease(session, 484, "ref:k4", REQUEST);
	}

	@ParameterizedTest @CsvSource({"2,false", "0.05,true", "1.37,true", "20,true"})
	void evenTinyWheelDeltasMoveTheWindowAndLeaveBothPointerAxesFree(@NotNull BigDecimal sensitivity, boolean moveAfterScroll) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setVirtualPointerSensitivity(sensitivity);
		settings.setInventoryWheelSensitivity(new BigDecimal("1.25"));
		@NotNull SpatialSelectorSession<@NotNull String> session = open(30, settings, PANEL, VIEW);
		settings.setInventoryWheelSensitivity(BigDecimal.ONE); // Not this hold.
		session.moveGui(10 / sensitivity.doubleValue(), 0, 280);
		session.scrollRows(0.001, 281);
		assertRow(session, 2, 0.00125, "k2");
		session.scrollRows(0.599, 282); // k3's top reaches Y=0 exactly.
		assertRow(session, 3, 0.75, "k3");
		assertEquals(new Point(250, 0), session.snapshot().radial().pointer());
		if (moveAfterScroll) {
			session.moveGui(0, -0.25, 283);
			assertEquals(-0.25 * sensitivity.doubleValue(), session.snapshot().radial().pointer().y(), 1e-9);
			assertRow(session, 2, 0.75, "k2");
		}
		assertRelease(session, 284, moveAfterScroll ? "ref:k2" : "ref:k3", REQUEST);
	}

	@Test void acceleratedTravelDependsOnWheelMotionNotCallbackCountAndResetsOnReversal() {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryWheelAcceleration(BigDecimal.valueOf(100));
		@NotNull SpatialSelectorSession<@NotNull String> single = open(50, settings, PANEL, VIEW);
		@NotNull SpatialSelectorSession<@NotNull String> split = open(50, settings, PANEL, VIEW);
		settings.setInventoryWheelAcceleration(BigDecimal.ZERO);
		single.scrollRows(8, 280);
		for (int i = 0; i < 32; i++) split.scrollRows(0.25, 280);
		double start = single.snapshot().inventory().windowStart();
		assertTrue(start > 8 && start <= 16, "100% permits a speed-up but at most twice the base travel");
		assertWindow(split, start);
		assertEquals(new Point(240, 0), split.snapshot().radial().pointer());
		split.scrollRows(-0.25, 281);
		assertWindow(split, start - 0.25);
	}

	@Test void unevenAcceleratedWheelSamplesReleaseTheSameRowAtItsExactTopEdge() {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryWheelAcceleration(BigDecimal.valueOf(100));
		for (@NotNull @Unmodifiable List<@NotNull Double> samples : List.of(
			List.of(3.0), List.of(0.2, 1.0, 0.4, 1.0, 0.4), List.of(1.00000003, 1.99999997),
			List.of(1.0 / 3, 1.0 / 3, 1.0 / 3, 1.0, 1.0), Collections.nCopies(9, 1.0 / 3))) {
			@NotNull SpatialSelectorSession<@NotNull String> session = open(20, settings, PANEL, VIEW);
			session.moveGui(0, 5, 275);
			for (double sample : samples) session.scrollRows(sample, 280);
			// Three fast steps move 3.5 rows. The top of k6 is exactly at the stationary pointer.
			assertEquals(new Point(240, 5), session.snapshot().radial().pointer());
			assertRow(session, 6, 3.5, "k6");
			assertEquals(3.5, session.snapshot().inventory().windowStart());
			assertRelease(session, 281, "ref:k6", REQUEST);
		}
	}

	@Test void handEditedSensitivityCanStopJustShortOfTheBoundaryBeforeATinyStepCrossesIt() {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryWheelSensitivity(new BigDecimal("0.99999999999999999"));
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20, settings, PANEL, VIEW);
		session.moveGui(0, 5, 275);
		session.scrollRows(3.5, 280);
		assertTrue(session.snapshot().inventory().windowStart() < 3.5);
		assertEquals("k5", session.snapshot().inventory().selectedKey());
		session.scrollRows(1e-16, 280);
		assertTrue(session.snapshot().inventory().windowStart() > 3.5);
		assertRelease(session, 281, "ref:k6", REQUEST);
	}

	@ParameterizedTest @CsvSource({"FULL_MAPPING,false", "FREE,false", "FREE,true"})
	void nativeHalfStepReleasesTheSameRowAcrossCallbackSplits(@NotNull InventoryInteractionMode mode, boolean reduced) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryInteractionMode(mode);
		settings.setReduceMotion(reduced);
		boolean free = mode == InventoryInteractionMode.FREE;
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 2400, 1200, 1200, 600, true, false);
		for (@NotNull @Unmodifiable List<@NotNull Integer> ticks : List.of(List.of(60), List.of(26, 34),
			List.of(10, 20, 30), Collections.nCopies(3, 20), Collections.nCopies(60, 1))) {
			@NotNull SpatialSelectorSession<@NotNull String> session = enter(21, settings, PANEL, VIEW);
			@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
			input.open();
			if (free) {
				input.prime(1200, 600, frame);
				assertTrue(input.onMove(7, 1200, 510, frame, 280)); // Y=-45, the top of the row strip.
				assertTrue(input.onScroll(7, 0, -2, frame, 290));
				assertTrue(input.onScroll(7, 0, -0.5, frame, 300));
			}
			// Each sequence delivers 60 native ticks, even when individual ratios repeat in binary.
			for (int amount : ticks) assertTrue(input.onScroll(7, 0, -amount / 120.0, frame, 300));
			session.tick(500); // Let any partial-row reveal finish.
			double start = session.snapshot().inventory().windowStart();
			assertAll(ticks.toString(), () -> assertEquals(free ? 3 : 0, start),
				() -> assertRelease(session, 501, free ? "ref:k3" : "ref:k1", REQUEST));
		}
	}

	@ParameterizedTest
	@CsvSource({"FULL_MAPPING,60,0,0", "FULL_MAPPING,20,0,0", "FULL_MAPPING,20,8,0",
		"FREE,60,0,0", "FREE,20,0,0", "FREE,20,8,0", "FREE,20,8,100"})
	void nativeHalfStepReachesTheSameBoundaryAcrossMilliseconds(@NotNull InventoryInteractionMode mode,
		int ticks, int interval, int acceleration) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryInteractionMode(mode);
		settings.setInventoryWheelAcceleration(BigDecimal.valueOf(acceleration));
		settings.setReduceMotion(true); // Sample the mapping before settling, without a visual glide.
		@NotNull SpatialSelectorSession<@NotNull String> session = enter(21, settings, PANEL, VIEW);
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 2400, 1200, 1200, 600, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		boolean free = mode == InventoryInteractionMode.FREE;
		if (free) {
			input.prime(1200, 600, frame);
			assertTrue(input.onMove(7, 1200, 610, frame, 280)); // Y=5, the center of k2.
		}
		for (int i = 0; i < 60 / ticks; i++) assertTrue(input.onScroll(7, 0, -ticks / 120.0, frame, 300L + i * interval));
		SpatialSelectorSession.@NotNull Snapshot snapshot = session.snapshot();
		assertAll(() -> assertEquals(0.5, free ? snapshot.inventory().windowStart() : snapshot.inventoryView().mapping().center()),
			() -> assertEquals(free ? "k3" : "k1", snapshot.inventory().selectedKey()),
			() -> assertRelease(session, 317, free ? "ref:k3" : "ref:k1", REQUEST));
	}

	@ParameterizedTest @CsvSource({"80,0", "40,8", "20,120"})
	void nativeTicksScaledToHalfARowReleaseTheLowerRowAfterReversingAtTheBottom(int ticks, int interval) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryWheelSensitivity(new BigDecimal("0.75"));
		settings.setInventoryWheelAcceleration(BigDecimal.valueOf(100));
		settings.setReduceMotion(true);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(11, settings,
			new ListGeometry(5, 160, 35, 22, 15, 60), new Viewport(640, 360, -240, 0));
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 1920, 1080, 640, 360, true, false);
		@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
		input.open();
		input.prime(960, 540, frame);
		assertTrue(input.onMove(7, 960, 570, frame, 280));
		assertTrue(input.onScroll(7, 0, -6, frame, 290));
		assertEquals(6, session.snapshot().inventory().windowStart());
		// Y=10 is 2.5 rows from the top at -45. Scrolling up exactly half a row puts k8's top there.
		for (int i = 0; i < 80 / ticks; i++) assertTrue(input.onScroll(7, 0, ticks / 120.0, frame, 420L + i * interval));
		SpatialSelectorSession.@NotNull Snapshot snapshot = session.snapshot();
		assertAll(() -> assertEquals(10, snapshot.radial().pointer().y()),
			() -> assertEquals(5.5, snapshot.inventory().windowStart()),
			() -> assertEquals("k8", snapshot.inventory().selectedKey()),
			() -> assertRelease(session, 800, "ref:k8", REQUEST));
	}

	@ParameterizedTest @CsvSource({"0.74999999999999999,2", "0.75,3"})
	void aSingleNotchMustReachTheActualBoundaryUnderThePanelCenter(@NotNull BigDecimal sensitivity, int expected) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryWheelSensitivity(sensitivity);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(21, settings, new ListGeometry(5, 160, 26, 22, 15, 60), VIEW);
		// Y=0 lies 2.25 rows below the strip's top. Only the full 0.75 rows reach k3.
		session.scrollRows(1, 300);
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		assertEquals("k" + expected, session.snapshot().inventory().selectedKey());
		assertRelease(session, 301, "ref:k" + expected, REQUEST);
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void forwardTracksACrossingWithinOneProjectedWindow(boolean cross) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryWheelSensitivity(new BigDecimal("0.74999999999999999"));
		@NotNull SpatialSelectorSession<@NotNull String> session = open(21, settings, PANEL, VIEW);
		session.scrollRows(1, 300);
		assertEquals("k2", session.snapshot().inventory().selectedKey());
		if (cross) session.scrollRows(2e-17, 300);
		assertEquals(0.75, session.snapshot().inventory().windowStart());
		assertEquals(cross ? "k3" : "k2", session.snapshot().inventory().selectedKey());
		session.moveGui(150, 0, 301);
		assertEquals(cross ? "k3" : "k2", session.snapshot().inventoryView().retainedRowKey());
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void aNotchJustShortOfTheNextRowStillRevealsTheTopRow(boolean reduced) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryWheelSensitivity(new BigDecimal("0.74999999999999999"));
		settings.setReduceMotion(reduced);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(21, settings, PANEL, VIEW);
		session.moveGui(0, -40, 280);
		session.scrollRows(1, 300);
		session.constrainPointer(VIEW, 300);
		assertRow(session, 0, reduced ? 0 : 0.75, "k0");
		session.tick(500);
		assertRow(session, 0, 0, "k0");
		assertRelease(session, 501, "ref:k0", REQUEST);
	}

	@Test void aFittingListCannotChangeTargetsByWheel() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(4);
		session.scrollRows(10, 280);
		assertRow(session, 1, 0, "k1");
		session.scrollRows(-10, 281);
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		assertRelease(session, 282, "ref:k1", REQUEST);
	}

	@ParameterizedTest @CsvSource({"0,-46", "0,55", "0,-90", "0,90", "-81,0", "81,0", "100,0", "139,0"})
	void onlyTheVisibleDataRectangleCanCommitEvenAfterScrolling(int dx, int y) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		session.scrollRows(1.5, 280);
		assertRow(session, 3, 1.5, "k3");
		session.moveGui(dx, y, 281);
		assertNoHit(session);
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(282));
	}

	@ParameterizedTest @ValueSource(ints = {5, 20})
	void reservedGutterClearsTheHitAtItsLeftEdgeEvenWithoutAScrollbar(int count) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(count);
		@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
		double edge = panel.rowRight() - panel.centerX();
		assertTrue(edge < PANEL.width() / 2, "Free reserves space inside the panel even when every row fits");
		session.moveGui(edge - 0.25, 0, 280);
		assertRow(session, 2, 0, "k2");
		session.moveGui(0.25, 0, 281);
		assertNoHit(session);
		session.moveGui((PANEL.width() / 2 - edge) / 2, 0, 282);
		assertNoHit(session);
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(283));
	}

	@Test void enteringTheGutterFromTheHeaderCannotPickUpARowByMovingVertically() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
		session.moveGui(0, -50, 280);
		session.moveGui(panel.rowRight() - panel.centerX(), 0, 281);
		session.moveGui(0, 50, 282);
		assertNoHit(session);
		session.moveGui(150, 0, 283);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(284));
	}

	@ParameterizedTest @ValueSource(ints = {-46, 55, 100})
	void forwardFromOutsideTheRowsCannotOpenTheLastPointedAtItem(int y) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		session.moveGui(0, y, 280);
		session.moveGui(150, 0, 281);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertFalse(session.snapshot().inventoryView().forwardAvailable());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(282));
	}

	// At start 2.5 the visible halves of k2 and k7 occupy [-45,-35) and [45,55).
	private static @NotNull SpatialSelectorSession<@NotNull String> partialRow(boolean wheelLast, boolean reduced, int y) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setReduceMotion(reduced);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20, settings, PANEL, VIEW);
		if (wheelLast) {
			session.moveGui(0, y, 280);
			session.scrollRows(2.5, 290);
		} else {
			session.scrollRows(2.5, 280);
			session.moveGui(0, y, 290);
		}
		assertEquals(new Point(240, y), session.snapshot().radial().pointer());
		assertTrue(session.snapshot().inventoryView().selectedRowCommittable());
		return session;
	}

	@ParameterizedTest @CsvSource({"true,50,7", "false,-40,2"})
	void aPartialRowIsReleasableBeforeItsFirstAnimationFrame(boolean wheelLast, int y, int index) {
		@NotNull SpatialSelectorSession<@NotNull String> session = partialRow(wheelLast, false, y);
		assertRow(session, index, 2.5, "k" + index);
		assertRelease(session, 290, "ref:k" + index, REQUEST);
	}

	@ParameterizedTest @CsvSource({"true,-40,2,2", "false,50,7,3"})
	void revealOnlyExposesTheRestOfThePointedRowOverTwoHundredMillis(boolean wheelLast, int y, int index, int end) {
		@NotNull SpatialSelectorSession<@NotNull String> session = partialRow(wheelLast, false, y);
		assertRow(session, index, 2.5, "k" + index);
		session.tick(390);
		double remaining = Math.abs(session.snapshot().inventoryView().windowStart() - end);
		assertTrue(remaining > 0 && remaining < 0.5);
		assertTrue(session.snapshot().inventoryView().selectedRowCommittable());
		session.tick(489);
		assertNotEquals(end, session.snapshot().inventory().windowStart());
		session.tick(490);
		assertRow(session, index, end, "k" + index);
		assertEquals(new Point(240, y), session.snapshot().radial().pointer());
		assertRelease(session, 491, "ref:k" + index, REQUEST);
	}

	@Test void reducedMotionExposesThePartialRowImmediately() {
		@NotNull SpatialSelectorSession<@NotNull String> session = partialRow(true, true, 50);
		assertRow(session, 7, 3, "k7");
		assertRelease(session, 290, "ref:k7", REQUEST);
	}

	@ParameterizedTest @CsvSource({"52,5,0", "-35,1,0", "52,5,15", "-35,1,15"})
	void instantaneousRevealDoesNotMultiplyOrConsumeTheNextPieceOfAWheelStep(int y, int index, int interval) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setReduceMotion(true);
		settings.setInventoryWheelAcceleration(BigDecimal.valueOf(100));
		@NotNull SpatialSelectorSession<@NotNull String> single = open(20, settings, PANEL, VIEW);
		@NotNull SpatialSelectorSession<@NotNull String> split = open(20, settings, PANEL, VIEW);
		single.moveGui(0, y, 275);
		split.moveGui(0, y, 275);
		single.scrollRows(1, 280);
		for (int i = 0; i < 4; i++) {
			long time = 280L + i * interval;
			split.scrollRows(0.25, time);
			if (i == 0) assertWindow(split, y > 0 ? 1 : 0); // The first partial row is already fully exposed.
			split.constrainPointer(VIEW, time);
			split.tick(time);
		}
		assertRow(single, index, 1, "k" + index);
		assertRow(split, index, 1, "k" + index);
		assertRelease(single, 350, "ref:k" + index, REQUEST);
		assertRelease(split, 350, "ref:k" + index, REQUEST);
	}

	@ParameterizedTest @CsvSource({"-35,3,3.5,4", "-45,6,9,9", "52,6,9,13"})
	void acceleratedDecimalWheelSamplesKeepTheSameBoundaryRowAfterInstantReveals(int y, int steps, double start, int index) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setReduceMotion(true);
		settings.setInventoryWheelAcceleration(BigDecimal.valueOf(100));
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20, settings, PANEL, VIEW);
		session.moveGui(0, y, 275);
		for (int i = 0; i < 10 * steps; i++) session.scrollRows(0.1, 280);
		// Three fast steps put k4's top exactly at -35. Six put k9 at the top of the strip.
		assertRow(session, index, start, "k" + index);
		assertRelease(session, 281, "ref:k" + index, REQUEST);
	}

	@ParameterizedTest @CsvSource({"52,5,false", "-35,1,false", "52,5,true", "-35,1,true"})
	void framesAndCountRefreshesBetweenTouchpadSamplesDoNotChangeTheDistanceOfOneStep(int y, int index, boolean reduced) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setReduceMotion(reduced);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20, settings, PANEL, VIEW);
		session.moveGui(0, y, 275);
		for (int i = 0; i < 20; i++) {
			long time = 280 + 50L * i;
			double before = session.snapshot().inventory().windowStart();
			session.scrollRows(0.05, time);
			if (y > 0) assertTrue(session.snapshot().inventory().windowStart() >= before, "do not rewind an ongoing reveal");
			assertTrue(session.updateContent(batch(2 + i, false, List.of(item("k1", 900 - i))), time + 10));
			session.tick(time + 50);
		}
		session.tick(1500);
		assertRow(session, index, 1, "k" + index);
		assertRelease(session, 1501, "ref:k" + index, REQUEST);
	}

	@ParameterizedTest @CsvSource({"1,1", "4,1", "4,4"})
	void appendingAnUnseenTailDoesNotSplitAWheelStep(int pieces, int appendAfter) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setReduceMotion(true);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20, settings, PANEL, VIEW);
		session.moveGui(0, 52, 275);
		for (int piece = 1; piece <= pieces; piece++) {
			session.scrollRows(1.0 / pieces, 280);
			if (piece == appendAfter) assertTrue(session.updateContent(batch(2, false, List.of(item("tail", 1))), 280));
		}
		assertEquals("tail", session.snapshot().inventory().entries().getLast().key());
		assertRow(session, 5, 1, "k5");
		assertRelease(session, 281, "ref:k5", REQUEST);
	}

	@ParameterizedTest @ValueSource(strings = {"reverse", "pointer", "pause", "resize", "shrink", "replace", "reorder", "baseline"})
	void anInterruptedWheelStartsAtTheExposedWindow(@NotNull String interruption) {
		@NotNull SpatialSelectorSession<@NotNull String> session = partialRow(true, true, 50);
		assertRow(session, 7, 3, "k7");
		switch (interruption) {
			case "reverse" -> session.scrollRows(-0.5, 300);
			case "pointer" -> {
				session.moveGui(0, -50, 300);
				session.scrollRows(0.5, 310);
			}
			case "pause" -> session.scrollRows(0.5, 1000);
			case "resize" -> {
				session.updateListGeometry(new ListGeometry(5, 180, 20, 20, 10, 60), 300);
				session.scrollRows(0.5, 310);
			}
			case "shrink", "replace", "reorder" -> {
				@NotNull List<@NotNull InventoryRow<@NotNull String>> changed = new ArrayList<>(items(20));
				if (interruption.equals("shrink")) changed.removeLast();
				else changed.set(7, interruption.equals("replace") ? item("other", 993) : item("k7", 991));
				assertTrue(session.updateContent(batch(2, true, List.copyOf(changed)), 300));
				if (interruption.equals("reorder")) assertRow(session, 8, 4, "k7");
				session.scrollRows(0.5, 310);
			}
			case "baseline" -> {
				session.resetPointerInput();
				session.scrollRows(0.5, 310);
			}
			default -> fail(interruption);
		}
		if (interruption.equals("reverse")) assertRow(session, 7, 3, "k7");
		else if (interruption.equals("pointer")) assertRow(session, 5, 3.5, "k5");
		else if (interruption.equals("reorder")) assertRow(session, 9, 5, "k9");
		else assertRow(session, 8, 4, "k8");
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void reachingTheEndByRevealOrOvershootStartsGrowthAtTheDisplayedEndpoint(boolean overshoot) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setReduceMotion(true);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(6, settings, PANEL, VIEW);
		session.moveGui(0, 52, 275);
		session.scrollRows(0.25, 280);
		assertRow(session, 5, 1, "k5");
		if (overshoot) session.scrollRows(20, 281);
		assertTrue(session.updateContent(batch(2, false, List.of(item("more", 2))), 282));
		session.scrollRows(0.25, 283);
		assertRow(session, 6, 2, "more");
		session.scrollRows(-1, 284);
		assertRelease(session, 285, "ref:k5", REQUEST);
	}

	@Test void rawForwardTravelAtTheScreenEdgeFinishesTheWheelRevealBeforeAnchoring() {
		// The last screen pixel is X=300, inside the row and short of the panel edge at 320.
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20, preferences(), PANEL, new Viewport(640, 600, 19, 0));
		session.moveGui(60, 0, 275);
		session.moveGui(0, 54, 276);
		session.scrollRows(2.25, 280);
		session.tick(330);
		assertEquals(new Point(300, 54), session.snapshot().radial().pointer());
		assertEquals("k7", session.snapshot().inventory().selectedKey());
		double start = session.snapshot().inventory().windowStart();
		assertTrue(start > 2.25 && start < 3, "the row is still sliding into view");
		session.moveGui(60, 0, 331); // Only raw travel remains. The pointer cannot move farther right.
		assertEquals("k7", session.snapshot().inventoryView().retainedRowKey());
		assertRow(session, 7, 3, "k7");
		assertEquals(new Point(240, 45), menu(session).parentOrigin());
		assertEquals(45, PANEL.layout(session.snapshot().inventoryView()).rowCenterY(7));
		session.moveGui(-20, -100, 340);
		session.tick(590);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertRow(session, 7, 3, "k7");
		session.tick(640);
		assertRow(session, 7, 3, "k7");
		assertRelease(session, 641, "ref:k7", REQUEST);
	}

	@Test void evenAWheelNudgeWithinTheSameRowRestartsRevealAndMovingOffStopsIt() {
		@NotNull SpatialSelectorSession<@NotNull String> session = partialRow(false, false, 50);
		session.tick(390);
		double before = session.snapshot().inventory().windowStart();
		session.scrollRows(-0.125, 390);
		assertRow(session, 7, before - 0.125, "k7");
		session.tick(490);
		double interrupted = session.snapshot().inventory().windowStart();
		assertTrue(interrupted > before - 0.125 && interrupted < 3, "the old reveal deadline cannot finish the new one");
		session.moveGui(0, -40, 491);
		session.tick(700);
		assertRow(session, 5, interrupted, "k5");
		assertRelease(session, 701, "ref:k5", REQUEST);
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void aWheelTurnInTheGutterCannotRevealOrCarryTheNewRowUntilReentry(boolean reenter) {
		@NotNull SpatialSelectorSession<@NotNull String> session = partialRow(true, false, 50);
		@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
		double edge = panel.rowRight() - panel.centerX();
		session.moveGui(edge, 0, 300);
		assertNoHit(session);
		session.tick(510);
		assertWindow(session, 2.5); // Entering the gutter stopped k7's reveal.
		session.scrollRows(1, 520);
		session.tick(750);
		assertNoHit(session);
		assertWindow(session, 3.5); // k8 is partial at Y=50, but the pointer is not over it.
		if (reenter) {
			session.moveGui(-0.25, 0, 760);
			assertRow(session, 8, 3.5, "k8");
			session.tick(960);
			assertRow(session, 8, 4, "k8");
			assertRelease(session, 961, "ref:k8", REQUEST);
		} else {
			session.moveGui(150, 0, 760);
			assertTrue(menu(session).menuId().endsWith(":inventory"));
			assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(761));
		}
	}

	@ParameterizedTest @CsvSource({"false,false", "true,false", "true,true"})
	void forwardCarriesTheDepartureRowAcrossTheGutterButOnlyCountsExteriorTravel(boolean split, boolean reduced) {
		@NotNull SpatialSelectorSession<@NotNull String> session = partialRow(true, reduced, 50);
		session.tick(340);
		if (split) {
			@NotNull SpatialInventoryLayout panel = PANEL.layout(session.snapshot().inventoryView());
			session.moveGui(panel.rowRight() - panel.centerX(), 0, 341);
			assertNoHit(session);
			session.moveGui(panel.centerX() + panel.width() / 2 - panel.rowRight(), 0, 342);
			assertNoHit(session);
			session.moveGui(59.75, 0, 343); // The stroke starts at the outer edge, not the gutter.
			assertTrue(menu(session).menuId().endsWith(":inventory"));
			assertNoHit(session);
			session.moveGui(0.25, 0, 344);
		} else session.moveGui(140, 0, 344);
		assertEquals("k7", session.snapshot().inventoryView().retainedRowKey());
		assertEquals(new Point(240, 45), menu(session).parentOrigin());
		assertEquals(new Point(380, 105), menu(session).origin());
		session.scrollRows(1, 345);
		session.tick(600);
		assertRow(session, 7, 3, "k7");
	}

	@Test void freeForwardNativeScaleThreeSplitsOpenTheSameRowMenu() {
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 3600, 1800, 1200, 600, true, false);
		// Absolute native x positions: 420, or 38 then 420 (deltas 38 and 382).
		for (@NotNull @Unmodifiable List<@NotNull Double> samples : List.of(
			List.of(420.0), List.of(38.0, 420.0))) {
			@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
			assertEquals("k2", session.snapshot().inventory().selectedKey());
			@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
			input.open();
			input.prime(0, 0, frame);
			long now = 280;
			for (double x : samples) assertTrue(input.onMove(7, x, 0, frame, now++));
			assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
			assertTrue(menu(session).menuId().contains(":item:"), "Forward opens k2's row menu: " + samples);
		}
	}

	@Test void freeForwardNativeNearMissStaysOnTheList() {
		NativeSelectorInput.@NotNull Frame frame = new NativeSelectorInput.Frame(7, 3600, 1800, 1200, 600, true, false);
		// Absolute native x positions: 419.999, or 38 then 419.999 (deltas 38 and 381.999).
		for (@NotNull @Unmodifiable List<@NotNull Double> samples : List.of(
			List.of(419.999), List.of(38.0, 419.999))) {
			@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
			@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
			input.open();
			input.prime(0, 0, frame);
			long now = 280;
			for (double x : samples) assertTrue(input.onMove(7, x, 0, frame, now++));
			assertTrue(menu(session).menuId().endsWith(":inventory"));
			assertNull(session.snapshot().inventoryView().retainedRowKey());
			assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(now));
		}
	}

	@Test void wheelWindowBeforeProjectionSurvivesFirstLayoutAndASinglePixelViewport() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(9, preferences(), PANEL, null);
		session.scrollRows(20, 280);
		session.constrainPointer(VIEW, 281);
		assertRow(session, 6, 4, "k6");
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		session.updateListGeometry(new ListGeometry(1, 160, 20, 20, 10, 60), 282);
		session.constrainPointer(new Viewport(640, 1, -240, -0.5), 283);
		session.scrollRows(-1, 284);
		session.moveGui(0, -Double.MAX_VALUE, 285);
		ticks(session, 285, 985);
		assertEquals(new Point(240, 0), session.snapshot().radial().pointer());
		assertRow(session, 5, 5, "k5");
		session.constrainPointer(VIEW, 986);
		session.moveGui(0, -300, 987);
		session.tick(1037); // 50 ms at the screen edge is one row, even with just one visible slot.
		assertWindow(session, 4);
		assertNoHit(session);
		session.moveGui(0, 300, 1038);
		assertRelease(session, 1039, "ref:k4", REQUEST);
	}

	private static void ticks(@NotNull SpatialSelectorSession<@NotNull String> session, long after, long through) {
		for (long t = after + 25; t <= through; t += 25) session.tick(t);
	}

	private static @NotNull InventoryRow<@NotNull String> fluid(@NotNull String key, long count) {
		return new InventoryRow<>(InventoryResourceKind.FLUID, key, key, count, "minecraft:water", null, Status.READY, "ref:" + key);
	}

	private static @NotNull ContentProjection<@NotNull String> fluids(long revision,
		@NotNull @Unmodifiable List<@NotNull InventoryRow<@NotNull String>> rows) {
		@NotNull @Unmodifiable List<@NotNull InventoryGroup> groups = List.of(
			new InventoryGroup(InventoryResourceKind.ITEM, "items", Status.UPDATING, TYPES, REQUEST, false),
			new InventoryGroup(InventoryResourceKind.FLUID, "fluids", Status.UPDATING, TYPES, REQUEST, false));
		return new ContentProjection<>(FENCE, revision, false, Status.READY, List.of(),
			new InventoryPreview<>("inventory", Status.UPDATING, rows, TYPES, REQUEST, groups));
	}

	@Test void appendAtTheEndpointResumesAtTheCombinedItemAndFluidRateWithoutAnotherPush() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(6);
		session.moveGui(0, 299, 300);
		ticks(session, 300, 500);
		assertWindow(session, 1);
		assertTrue(session.updateContent(fluids(2, IntStream.range(0, 144).mapToObj(i -> fluid("f" + i, 200 - i)).toList()), 510));
		assertWindow(session, 1); // Content refresh is not an interaction frame.
		session.tick(550); // 150 rows in five seconds, hence 1.5 per 50 ms, with no banked overshoot.
		assertWindow(session, 2.5);
		assertNoHit(session);
		session.moveGui(0, -274, 551); // Y=25 is the start of the first fluid row.
		assertRow(session, 6, 2.5, "f0");
		assertRelease(session, 552, "ref:f0", REQUEST);
	}

	@Test void edgeTravelWithinItemsLeavesHiddenFluidDiscoverySortableAndKeepsItsFraction() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(10);
		assertTrue(session.updateContent(fluids(2, List.of(fluid("A", 10), fluid("B", 9))), 280));
		session.moveGui(0, 299, 300);
		session.tick(325);
		assertWindow(session, 0.5);
		assertTrue(session.updateContent(fluids(3, List.of(fluid("B", 11), fluid("C", 8))), 330));
		assertEquals(List.of("B", "A", "C"), session.snapshot().inventory().entries().stream()
			.skip(10).map(InventoryListModel.Entry::key).toList());
		session.tick(350);
		assertWindow(session, 1);
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(400));
	}

	@ParameterizedTest @CsvSource({"0,60", "-81,-50", "81,116", "-110,60", "110,-50"})
	void edgeScrollingDependsOnHeightEvenInTheChromeOrBeyondEitherSide(int dx, int y) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(30);
		session.scrollRows(5, 280);
		session.moveGui(0, y, 300);
		session.moveGui(dx, 0, 310);
		assertNoHit(session);
		// Y=116 is exactly 25% from the row strip's bottom (55) to the screen edge (299).
		int direction = y > 0 ? 1 : -1;
		session.tick(320);
		assertWindow(session, 5 + direction * 0.06);
		session.tick(2320);
		assertWindow(session, 5 + direction * 0.21); // The two-second pause pays only 50 ms.
		session.scrollRows(0.5, 2330);
		double base = dx == -110 ? 5 : 5.5; // Only Back focus suppresses manual wheel input.
		assertWindow(session, base + direction * 0.21);
		session.tick(2370);
		assertWindow(session, base + direction * 0.36);
		assertEquals(new Point(240 + dx, y), session.snapshot().radial().pointer());
		session.moveGui(-dx, 0, 2371);
		session.moveGui(0, -y, 2372);
		session.tick(2420);
		assertWindow(session, base + direction * 0.36);
	}

	@ParameterizedTest @ValueSource(ints = {8, 20, 50})
	void edgeScrollAndOneWheelStepReachTheSameRowAtEveryFrameInterval(int interval) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryEdgeScrollRate(new BigDecimal("1.95"));
		settings.setInventoryWheelSensitivity(new BigDecimal("1.83"));
		@NotNull SpatialSelectorSession<@NotNull String> session = open(21, settings, PANEL, VIEW);
		session.moveGui(0, 60, 280);
		for (int elapsed = interval; elapsed <= 200; elapsed += interval) session.tick(280 + elapsed);
		assertWindow(session, 1.17); // 200 ms on the constant-speed part of the curve.
		session.moveGui(0, -85, 481); // Y=-25, one row below the strip's top.
		session.scrollRows(1, 482);
		double start = session.snapshot().inventory().windowStart();
		assertAll(() -> assertEquals(3, start), () -> assertRelease(session, 483, "ref:k4", REQUEST));
	}

	@Test void halfwayUpTheSpeedRampScalesTheWholeRateNotJustTheExcess() {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryEdgeScrollRate(BigDecimal.valueOf(2));
		@NotNull SpatialSelectorSession<@NotNull String> session = open(30, settings, PANEL, VIEW);
		session.moveGui(0, 207.5, 300); // Halfway from Y=116 to Y=299: 11.5 rows/s before scaling.
		session.tick(350);
		assertWindow(session, 1.15);
		assertNoHit(session);
	}

	@ParameterizedTest @ValueSource(strings = {"0.5", "2"})
	void fastEdgeMovesTheWholeWindowInOneFrameWithoutScalingHitsOrWheelRows(@NotNull BigDecimal sensitivity) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setVirtualPointerSensitivity(sensitivity);
		settings.setInventoryEdgeScrollRate(BigDecimal.TEN);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(300, settings, PANEL, VIEW);
		double gain = sensitivity.doubleValue();
		session.moveGui(0, 25 / gain, 280);
		assertEquals(new Point(240, 25), session.snapshot().radial().pointer());
		assertRow(session, 3, 0, "k3");
		session.scrollRows(0.5, 281);
		assertRow(session, 4, 0.5, "k4");
		session.scrollRows(0.5, 282);
		assertRow(session, 4, 1, "k4");
		assertEquals(new Point(240, 25), session.snapshot().radial().pointer());

		session.moveGui(0, 274 / gain, 300);
		session.tick(350); // At full depth 300 rows take 0.5 s at 10x. One 50 ms frame earns 30 rows.
		assertWindow(session, 31);
		assertNoHit(session);
		assertEquals(new Point(240, 299), session.snapshot().radial().pointer());
		session.moveGui(0, -274 / gain, 400);
		assertRow(session, 34, 31, "k34");
		assertRelease(session, 400, "ref:k34", REQUEST);
	}

	@Test void lostPointerOwnershipCannotSpendTimeAndRegainingItNeedsNoNewPush() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(30);
		session.scrollRows(0.5, 280);
		session.moveGui(0, 299, 300);
		session.tick(325);
		assertWindow(session, 1);
		session.resetPointerInput();
		session.tickAfterContent(375, false);
		session.tickAfterContent(425, false);
		assertWindow(session, 1);
		session.tickAfterContent(975, true);
		assertWindow(session, 1);
		session.tickAfterContent(1000, true);
		assertWindow(session, 1.5);
		assertNoHit(session);
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void sideIntentFreezesTheSameDiagonalSampleButDoesNotRetainADirectHit(boolean back) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		session.scrollRows(1, 280);
		session.moveGui(0, 25, 281);
		int dx = back ? -110 : 110;
		session.moveGui(dx, -80, 282);
		assertEquals(new Point(240 + dx, 25), session.snapshot().radial().pointer());
		assertNoHit(session);
		assertEquals(back, session.snapshot().inventoryView().backAffordance().focused());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(283));
	}

	@ParameterizedTest
	@CsvSource({"false,false,false", "false,false,true", "false,true,false", "false,true,true",
		"true,false,false", "true,false,true", "true,true,false", "true,true,true"})
	void backShortcutsDwellAndContentIntentHaveIndependentGates(boolean awareness, boolean exception, boolean intent) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setGestureAwarenessEnabled(awareness);
		settings.setBackGestureAwarenessDisabled(exception);
		settings.setContentIntentEnabled(intent);
		boolean shortcut = awareness && !exception;
		@NotNull SpatialSelectorSession<@NotNull String> retrace = open(10, settings, PANEL, VIEW);
		retrace.moveGui(-150, 0, 280); // 70 actual exterior pixels on the midline.
		assertEquals(shortcut, menu(retrace).menuId().endsWith(":content"));
		if (!shortcut) {
			retrace.tick(529);
			assertTrue(retrace.inventoryPathActive());
			retrace.tick(530);
			assertTrue(menu(retrace).menuId().endsWith(":content"));
		}

		@NotNull SpatialSelectorSession<@NotNull String> turn = open(10, settings, PANEL, VIEW);
		turn.moveGui(0, 45, 280);
		turn.moveGui(-150, 0, 281); // Outside the retrace corridor.
		assertTrue(turn.snapshot().inventoryView().backAffordance().focused());
		turn.moveGui(0, -20, 321);
		assertEquals(shortcut, menu(turn).menuId().endsWith(":content"));
		assertEquals(new Point(90, 45), turn.snapshot().radial().pointer(), "frozen Y is turn evidence, not pointer travel");
		assertInstanceOf(SelectorIntent.None.class, turn.releaseIntent(322));

		@NotNull SpatialSelectorSession<@NotNull String> cross = open(10, settings, PANEL, VIEW);
		cross.moveGui(0, 45, 280);
		cross.moveGui(-150, 0, 281);
		cross.moveGui(300, -80, 321); // One potential Back turn that already reached Forward.
		assertTrue(menu(cross).menuId().endsWith(":inventory"), "the stroke began outside the rows, not on k4");
		assertFalse(cross.snapshot().inventoryView().backAffordance().focused());
		cross.moveGui(-150, 0, 322); // Re-enter a row before starting an actual departure.
		assertRow(cross, 4, 0, "k4");
		cross.moveGui(150, 0, 323);
		if (intent) {
			assertEquals("k4", cross.snapshot().inventoryView().retainedRowKey());
			assertEquals(new Point(240, 45), menu(cross).parentOrigin());
		} else {
			assertTrue(menu(cross).menuId().endsWith(":inventory"));
			assertFalse(cross.snapshot().inventoryView().forwardAvailable());
			assertNoHit(cross);
			cross.moveGui(-150, 0, 324);
			assertRelease(cross, 325, "ref:k4", ATTENTION);
		}
	}

	@Test void backFromRowTranslatesOnceKeepsTheWindowAndHeldLatchButResetsLocalGestureState() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		session.scrollRows(3.25, 280);
		session.moveGui(0, 40, 281);
		session.moveGui(150, 0, 282);
		assertEquals("k7", session.snapshot().inventoryView().retainedRowKey());
		assertEquals(new Point(240, 40), menu(session).parentOrigin());
		session.moveGui(-100, -100, 290);
		assertEquals(new Point(280, 0), session.snapshot().radial().pointer());
		session.tick(540);
		assertEquals(new Point(280, 0), menu(session).origin());
		assertEquals(new Point(280, 40), session.snapshot().radial().pointer());
		assertRow(session, 7, 3.25, "k7");
		session.scrollRows(0.25, 541);
		session.moveGui(0, -20, 542);
		assertRow(session, 6, 3.5, "k6");
		assertEquals(new Point(280, 20), session.snapshot().radial().pointer());
		session.moveGui(-150, 0, 543);
		session.tick(793);
		assertTrue(session.inventoryPathActive(), "neither rebase, scrolling nor vertical movement rearms held Back");
		session.moveGui(150, 0, 794);
		session.moveGui(-150, 0, 795);
		session.tick(1045);
		assertFalse(session.inventoryPathActive());
		assertTrue(session.snapshot().inventory().entries().isEmpty());
		assertEquals(new Point(130, 20), menu(session).origin());
		assertEquals(menu(session).origin(), session.snapshot().radial().pointer());
	}

	@Test void shrinkingThePanelUnderAnOpenMenuKeepsTheRowFullyVisibleAndBackReturnsToItsCenter() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		session.scrollRows(3.25, 280);
		session.moveGui(0, 40, 281);
		session.moveGui(150, 0, 282);
		assertEquals("k7", session.snapshot().inventoryView().retainedRowKey());
		@NotNull Point anchor = new Point(240, 40);
		assertEquals(anchor, menu(session).parentOrigin());
		@NotNull ListGeometry shorter = new ListGeometry(4, 160, 20, 20, 10, 60);
		session.updateListGeometry(shorter, 283);
		// With only four slots, the nearest window containing all of k7 is [4,8).
		assertRow(session, 7, 4, "k7");
		@NotNull SpatialInventoryLayout retained = shorter.layout(session.snapshot().inventoryView());
		assertEquals(1, retained.visibleFraction(7));
		assertEquals(anchor, menu(session).parentOrigin());
		assertEquals(anchor.y(), retained.rowCenterY(7));
		session.moveGui(-100, -100, 290);
		session.tick(540);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertEquals(new Point(280, 35), session.snapshot().radial().pointer());
		assertRow(session, 7, 4, "k7");
		session.tick(590);
		assertRow(session, 7, 4, "k7"); // The pointer did not land in the footer and start edge scrolling.
		assertRelease(session, 591, "ref:k7", REQUEST);
	}

	@Test void clippingThePointerClearsPhysicalTurnEvidenceButNotEarnedBackDwell() {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setGestureAwarenessEnabled(true);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(12, settings, PANEL, VIEW);
		session.moveGui(0, 45, 280);
		session.moveGui(-150, 0, 281);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		session.constrainPointer(new Viewport(1200, 200, -240, 69), 320); // Clip Y to 30, still off the midline.
		assertEquals(new Point(90, 30), session.snapshot().radial().pointer());
		session.moveGui(0, -20, 321);
		session.tick(530);
		assertTrue(session.inventoryPathActive(), "the old corner cannot qualify after a physical discontinuity");
		assertNoHit(session);
		session.tick(531);
		assertTrue(menu(session).menuId().endsWith(":content"), "the original stroke still owns the deadline");
	}

	private static @NotNull SpatialSelectorSession<@NotNull String> openInventoryBesideLevel(int entryDy) {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setInventoryInteractionMode(InventoryInteractionMode.FREE);
		@NotNull SpatialSelectorSession<@NotNull String> session = details(new ContentProjection<>(FENCE, 1, false,
			Status.READY, List.of(LEVEL), batch(1, false, items(5)).inventory()), settings, PANEL, VIEW);
		assertEquals(new Point(80, -80), menu(session).origin());
		session.constrainPointer(new Viewport(1000, 700, -80, 80), 140); // Center Details before the entry stroke.
		session.moveGui(300, entryDy, 150);
		session.tick(270);
		assertTrue(session.inventoryPathActive());
		assertEquals(new Point(380, -80 + entryDy), menu(session).origin());
		return session;
	}

	private static void revokeLastInventoryGroup(@NotNull SpatialSelectorSession<@NotNull String> session) {
		@NotNull InventoryFailureReason reason = InventoryFailureReason.SOURCE_UNAVAILABLE;
		@NotNull InventoryPreview<@NotNull String> lost = new InventoryPreview<>("inventory", Status.INVALID, List.of(),
			List.of(), null, List.of(new InventoryGroup(InventoryResourceKind.ITEM, "items", Status.INVALID, TYPES, REQUEST, false)),
			Component.translatable(reason.translationKey()), reason);
		assertTrue(session.updateContent(new ContentProjection<>(FENCE, 2, false, Status.READY, List.of(LEVEL), lost), 292));
		assertTrue(menu(session).menuId().endsWith(":content"));
		assertEquals(new Point(80, -80), menu(session).origin());
		// Both stale pointer scenarios land inside the live property's [285°,45°) sector.
		SpatialController.@NotNull ChoiceView property = menu(session).choices().stream()
			.filter(choice -> choice.label().equals(LEVEL.labelKey())).findFirst().orElseThrow();
		assertNotNull(property.action());
		assertEquals(285, property.startDegrees(), 1e-9);
		assertEquals(120, property.spanDegrees(), 1e-9);
	}

	@ParameterizedTest @CsvSource({"0, 0", "1, 0", "0, -1"})
	void unreachableProgrammaticReturnCannotReleaseThePropertyUnderTheOldListPointer(int horizontalWheel, int freshY) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openInventoryBesideLevel(0);
		session.constrainPointer(new Viewport(1200, 600, -380, 80), 280);
		// Relative to Details, reachable X starts at +60. The entire radius-20 return circle is offscreen.
		session.constrainPointer(new Viewport(480, 600, -380, 80), 281);
		session.moveGui(0, -130, 290);
		session.moveGui(-200, 0, 291);
		assertTrue(session.snapshot().inventoryView().backAffordance().focused());
		assertEquals(new Point(180, -210), session.snapshot().radial().pointer());
		revokeLastInventoryGroup(session);
		if (horizontalWheel != 0) {
			@NotNull NativeSelectorInput input = new NativeSelectorInput(session);
			input.open();
			assertTrue(input.onScroll(7, horizontalWheel, 0, new NativeSelectorInput.Frame(7, 960, 1200, 480, 600, true, false), 292));
		} else session.moveGui(0, freshY, 292);
		if (freshY == 0) assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(292));
		else assertEquals(LEVEL.ref(), assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(292)).property().ref());
	}

	@ParameterizedTest @CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void sameFrameClipAfterSuccessfulReturnPlacementCannotSelectAParentProperty(boolean freshInput, boolean restoreViewport) {
		@NotNull SpatialSelectorSession<@NotNull String> session = openInventoryBesideLevel(-260);
		@NotNull Viewport wide = new Viewport(1000, 700, -380, 340);
		session.constrainPointer(wide, 280);
		revokeLastInventoryGroup(session); // Revocation arrives before the resized projection in this frame.
		@Nullable Point placed = session.snapshot().radial().pointer();
		assertNotNull(placed);
		assertEquals(99.3185, placed.x(), 1e-4); // Radius 20 along the 105° inventory sector center.
		assertEquals(-74.8236, placed.y(), 1e-4);
		assertNull(menu(session).focusId());

		session.constrainPointer(new Viewport(480, 300, -380, 340), 292);
		assertEquals(new Point(140, -191), session.snapshot().radial().pointer()); // (+60,-111) from Details.
		if (freshInput) session.moveGui(0, -1, 292);
		if (restoreViewport) {
			session.constrainPointer(wide, 293);
			SpatialController.@NotNull Snapshot restored = session.snapshot().radial();
			assertEquals(freshInput ? new Point(140, -192) : placed, restored.pointer());
			session.constrainPointer(wide, 294);
			assertEquals(restored.pointer(), session.snapshot().radial().pointer());
			assertEquals(restored.trailEpoch(), session.snapshot().radial().trailEpoch(), "do not rebase a settled return twice");
			assertEquals(restored.trailSequence(), session.snapshot().radial().trailSequence(), "projection is not physical travel");
		}
		long releaseAt = restoreViewport ? 294 : 292;
		if (freshInput) {
			assertEquals(LEVEL.ref(), assertInstanceOf(SelectorIntent.CreateProperty.class, session.releaseIntent(releaseAt)).property().ref());
		} else {
			SpatialController.@NotNull Snapshot beforeRelease = session.snapshot().radial();
			assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(releaseAt));
			assertNull(beforeRelease.focusId());
			assertNull(beforeRelease.dwellWindow());
		}
	}

	private static @NotNull ContentProjection<@NotNull String> policy(long revision,
		@NotNull @Unmodifiable List<@NotNull PingType> itemTypes) {
		// A permitted sibling keeps the path available when ITEM loses its last annotation.
		@NotNull InventoryGroup items = new InventoryGroup(InventoryResourceKind.ITEM, "items", Status.READY,
			itemTypes, itemTypes.isEmpty() ? null : itemTypes.getFirst(), false);
		@NotNull InventoryGroup fluids = new InventoryGroup(InventoryResourceKind.FLUID, "fluids", Status.READY,
			List.of(ATTENTION), ATTENTION, false);
		@NotNull InventoryRow<@NotNull String> renewed = new InventoryRow<>("k2", "changed", 0L,
			"minecraft:stone", Status.READY, "renewed:" + revision);
		@NotNull @Unmodifiable List<@NotNull PingType> allowed = itemTypes.contains(REQUEST) ? TYPES : List.of(ATTENTION);
		return new ContentProjection<>(FENCE, revision, false, Status.READY, List.of(),
			new InventoryPreview<>("inventory", Status.READY, List.of(renewed), allowed, allowed.getFirst(), List.of(items, fluids)));
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void rowMenuKeepsItsAnchorThroughReorderAndResizeButRevalidatesItsReferenceAndPermissions(boolean revoke) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(10);
		session.moveGui(150, 0, 280);
		assertEquals(new Point(240, 5), menu(session).parentOrigin());
		assertTrue(session.updateContent(batch(2, false, List.of(item("hot", 5000))), 281));
		assertRow(session, 3, 1, "k2");
		session.updateListGeometry(new ListGeometry(2, 200, 20, 24, 10, 70), 282);
		assertTrue(session.updateContent(policy(3, List.of(ATTENTION)), 283));
		assertRow(session, 3, 2, "k2");
		assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
		assertEquals(new Point(240, 5), menu(session).parentOrigin());
		assertEquals(new Point(410, 75), menu(session).origin());
		assertEquals(List.of(ATTENTION.displayKey()), menu(session).choices().stream().filter(choice -> !choice.back())
			.map(SpatialController.ChoiceView::label).toList());
		session.moveGui(100, 50, 284); // Away from Back into the one remaining annotation.
		if (!revoke) {
			assertRelease(session, 285, "renewed:3", ATTENTION);
			return;
		}
		assertTrue(session.updateContent(policy(4, List.of()), 285));
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertEquals(new Point(240, 0), menu(session).origin(), "programmatic return is not a user translation");
		assertEquals("k2", session.snapshot().inventoryView().rows().get(3).key(), "loss of permission is not loss of identity");
		assertNoHit(session);
		assertFalse(session.snapshot().inventoryView().forwardAvailable());
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(286));
	}

	@Test void disabledContentIntentDoesNotBorrowAttentionFromAnotherLane() {
		@NotNull SpatialSelectorSettings settings = preferences();
		settings.setContentIntentEnabled(false);
		@NotNull SpatialSelectorSession<@NotNull String> session = open(10, settings, PANEL, VIEW);
		assertTrue(session.snapshot().inventoryView().selectedRowCommittable());
		assertTrue(session.updateContent(policy(2, List.of(REQUEST)), 280));
		assertFalse(session.snapshot().inventoryView().selectedRowCommittable());
		session.moveGui(150, 0, 281);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		session.moveGui(-150, 0, 282);
		assertRow(session, 2, 0, "k2"); // Release on the unauthorized item, not outside the panel.
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(283));
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void currentReplacementCanCommitImmediatelyAndReopeningStartsANewVisit(boolean reopen) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(20);
		session.scrollRows(5.25, 280);
		assertRow(session, 7, 5.25, "k7");
		@NotNull @Unmodifiable List<@NotNull InventoryRow<@NotNull String>> replacement = items(20).stream()
			.map(row -> row.key().equals("k7") ? item("replacement", 993) : row).toList();
		assertTrue(session.updateContent(batch(2, true, replacement), 281));
		assertFalse(session.updateContent(batch(1, true, items(20)), 282));
		assertRow(session, 7, 5.25, "replacement");
		assertTrue(session.snapshot().inventoryView().forwardAvailable());
		if (!reopen) {
			assertRelease(session, 283, "ref:replacement", REQUEST);
			return;
		}
		session.moveGui(-150, 0, 284);
		session.tick(534);
		assertFalse(session.inventoryPathActive());
		session.moveGui(160, 0, 535);
		session.tick(655);
		assertRow(session, 2, 0, "k2");
		assertEquals(menu(session).origin(), session.snapshot().radial().pointer());
		assertRelease(session, 656, "ref:k2", REQUEST);
	}

	@Test void replacingTheDepartureRowDuringASplitForwardStrokeCannotEnterEitherMenu() {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(12);
		session.moveGui(110, 0, 280);
		assertNoHit(session);
		assertTrue(session.updateContent(batch(2, true, List.of(item("other", 4))), 281));
		session.moveGui(40, 0, 282);
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(283));
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	void aRevokedMenuCannotSubmitItsOldActionWhenTheSameKeyReappears(boolean freshHit) {
		@NotNull SpatialSelectorSession<@NotNull String> session = open(12);
		session.moveGui(150, 0, 280);
		assertEquals("k2", session.snapshot().inventoryView().retainedRowKey());
		session.moveGui(100, 50, 281);
		assertNotNull(menu(session).focusId());
		assertTrue(session.updateContent(batch(2, true, List.of()), 282));
		assertTrue(menu(session).menuId().endsWith(":inventory"));
		assertNoHit(session);
		assertTrue(session.updateContent(batch(3, false, items(12)), 283));
		assertNull(session.snapshot().inventoryView().retainedRowKey());
		assertNoHit(session);
		if (!freshHit) {
			assertInstanceOf(SelectorIntent.None.class, session.releaseIntent(284));
			return;
		}
		session.moveGui(-240, 0, 284);
		session.moveGui(0, -160, 285); // From the former leaf at Y=115 to the inclusive top edge.
		assertRow(session, 0, 0, "k0");
		assertRelease(session, 286, "ref:k0", REQUEST);
	}
}
