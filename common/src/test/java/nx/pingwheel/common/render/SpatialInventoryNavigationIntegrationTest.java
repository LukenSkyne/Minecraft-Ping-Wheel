package nx.pingwheel.common.render;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.StringSplitter;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.joml.Vector4f;

import nx.pingwheel.common.client.spatial.InventoryListModel;
import nx.pingwheel.common.client.spatial.NativeSelectorInput;
import nx.pingwheel.common.client.spatial.SelectorIntent;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialSelectorSession;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.domain.BlockFace;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.presentation.InventoryItemPingTypes;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.render.SpatialInventoryView.Status;

import static org.junit.jupiter.api.Assertions.*;

/** Real session, native normalization, frame projection and recorded production paint; no GLFW or GPU. */
class SpatialInventoryNavigationIntegrationTest {

	private record RowFrame(@NotNull String key, @Nullable Integer outlineColor, boolean present, double alpha) {}
	private record Draw(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
		SpatialOverlayRenderer.NodeLayout layout) {}
	private record Bounds(double left, double top, double right, double bottom) {
		boolean disjoint(Bounds other) {
			return right <= other.left || other.right <= left || bottom <= other.top || other.bottom <= top;
		}
	}

	private static final class Painter implements SpatialOverlayRenderer.FramePainter {
		private static final StringSplitter FONT = new StringSplitter((point, style) -> 6.0f);
		final @NotNull List<@NotNull String> selectedRows = new ArrayList<>();
		final @NotNull List<@NotNull RowFrame> rows = new ArrayList<>();
		final List<String> paintedNodes = new ArrayList<>();
		final List<SpatialOverlayRenderer.NodePaint> nodes = new ArrayList<>();
		final List<SpatialOverlayRenderer.SectorPaint> sectors = new ArrayList<>();
		final List<Draw> draws = new ArrayList<>();
		final @NotNull Map<@NotNull String, @NotNull String> translations = new HashMap<>();
		@Nullable Component itemBackLabel;
		boolean localizedInventoryLabels;
		boolean pointerHidden;
		public int lineHeight() { return 9; }
		public int width(@NotNull FormattedText text) {
			if (text instanceof @NotNull Component component && component.getContents() instanceof @NotNull TranslatableContents translation) {
				@Nullable String label = translations.get(translation.getKey());
				if (label != null) text = Component.literal(label);
				else if (localizedInventoryLabels) text = switch (translation.getKey()) {
					case "pingforit.spatial.inventory.forward" -> Component.literal("Forward");
					case "pingforit.spatial.inventory.scroll_hint" -> Component.literal("Wheel");
					case "pingforit.spatial.inventory.mouse_hint" -> Component.literal("Move");
					case "pingforit.spatial.intent" -> Component.literal("Intent");
					default -> text;
				};
			}
			return (int) Math.ceil(FONT.stringWidth(text));
		}
		@NotNull Component label(SpatialController.@NotNull ChoiceView choice) {
			if (itemBackLabel != null && choice.back() && choice.id().contains(":item:")) return itemBackLabel;
			if (!translations.isEmpty()) return Component.translatable(choice.label());
			return Component.literal(localizedInventoryLabels && choice.back() ? "Back" : choice.label());
		}
		public StringSplitter splitter() { return FONT; }
		public boolean paint(SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
			SpatialOverlayRenderer.NodeLayout layout, SpatialOverlayRenderer.Style style) {
			draws.add(new Draw(state, layout));
			if (state.data() instanceof SpatialOverlayRenderer.RowPaint row) {
				rows.add(new RowFrame(row.row().key(), row.outlineColor(), state.present(), state.alpha()));
				if (state.present() && row.selected()) selectedRows.add(row.row().key());
			}
			if (state.present() && state.data() instanceof SpatialOverlayRenderer.NodePaint node) {
				paintedNodes.add(node.choice().id());
				nodes.add(node);
			}
			if (state.present() && state.data() instanceof SpatialOverlayRenderer.SectorPaint sector) sectors.add(sector);
			if (state.present() && state.data() instanceof SpatialOverlayRenderer.ChromePaint chrome)
				pointerHidden = chrome.pointerHidden();
			return true;
		}
		public void connector(SpatialOverlayRenderer.GuideLine line, double alpha) {}
		@NotNull RowFrame row(@NotNull String key) {
			return rows.stream().filter((@NotNull RowFrame row) -> row.key().equals(key)).findFirst()
				.orElseThrow(() -> new AssertionError("missing row " + key + " in " + rows));
		}
		@NotNull @Unmodifiable List<@NotNull String> outlinedRows() {
			return rows.stream().filter((@NotNull RowFrame row) -> row.outlineColor() != null).map(RowFrame::key).toList();
		}
		double pointerY() {
			assertFalse(pointerHidden);
			return logicalScreenY();
		}
		double mappedPointerY() {
			assertTrue(pointerHidden, "the mapped list consumes pointer input but draws no crosshair");
			return logicalScreenY();
		}
		private double logicalScreenY() {
			SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey, SpatialOverlayRenderer.@NotNull Paint> chrome =
				inventoryLayer(this, SpatialOverlayRenderer.ChromePaint.class);
			return chrome.y() + ((SpatialOverlayRenderer.ChromePaint) chrome.data()).snapshot().pointer().y();
		}
		void clear() { selectedRows.clear(); rows.clear(); paintedNodes.clear(); nodes.clear(); sectors.clear(); draws.clear(); pointerHidden = false; }
	}

	private static final class Fixture {
		final SpatialSelectorSession.CapturedTarget target = new SpatialSelectorSession.CapturedTarget("ordinary", new ResolvedTarget(
			new Target.BlockTarget("minecraft:overworld", 1, 2, 3, "minecraft:chest"),
			TargetTypeCatalog.builtIn().findById("entity_block").orElseThrow()), Optional.of(BlockFace.NORTH), Optional.empty());
		final SpatialSelectorSession.ContentFence fence = new SpatialSelectorSession.ContentFence(31, 42, 53, "ordinary");
		final SpatialOverlayRenderer.Session paint = new SpatialOverlayRenderer.Session();
		final Painter painter = new Painter();
		final SpatialSelectorSettings preferences = new SpatialSelectorSettings();
		final SpatialSelectorSettings.Snapshot settings;
		final SpatialOverlayRenderer.Style style;
		SpatialSelectorSession.ListGeometry geometry;
		final SpatialSelectorSession<String> session;
		final NativeSelectorInput input;
		final List<SpatialSelectorSession.Property> properties;
		NativeSelectorInput.Frame nativeFrame;
		SpatialSelectorSession.ContentProjection<String> pending;
		long now, revision = 1;
		int displayProjections;
		double rawX = 1000, rawY = 700;

		Fixture(int width, int height, boolean reduced, int propertyCount) {
			this(width, height, reduced, propertyCount, SpatialSelectorSettings.DEFAULT_DEADZONE, false);
		}

		Fixture(int width, int height, boolean reduced, int propertyCount, int deadzone, boolean hover) {
			this(width, height, reduced, propertyCount, deadzone, hover, true);
		}

		/** {@code contentIntent} selects the frozen property/item intent behavior explicitly. */
		Fixture(int width, int height, boolean reduced, int propertyCount, int deadzone, boolean hover,
			boolean contentIntent) {
			this(width, height, reduced, propertyCount, deadzone, hover, contentIntent,
				SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_WIDTH_FRACTION.doubleValue(),
				SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION.doubleValue());
		}

		Fixture(int width, int height, boolean reduced, int propertyCount, int deadzone, boolean hover,
			boolean contentIntent, double maxWidthFraction, double maxHeightFraction) {
			this(width, height, reduced, propertyCount, deadzone, hover, contentIntent, maxWidthFraction, maxHeightFraction,
				ignored -> {});
		}

		Fixture(int width, int height, boolean reduced, int propertyCount, int deadzone, boolean hover,
			boolean contentIntent, double maxWidthFraction, double maxHeightFraction,
			@NotNull Consumer<@NotNull SpatialSelectorSettings> radialPreferences) {
			preferences.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
			preferences.setInventoryWheelAcceleration(BigDecimal.ZERO);
			preferences.setInventoryWheelSensitivity(BigDecimal.ONE);
			preferences.setVirtualPointerSensitivity(BigDecimal.ONE);
			radialPreferences.accept(preferences); // Supply the stroke before setting the dependent deadzone.
			preferences.setReduceMotion(reduced);
			preferences.setDeadzone(deadzone);
			preferences.setBackGestureAwarenessDisabled(hover);
			preferences.setContentIntentEnabled(contentIntent);
			preferences.setInventoryMaxWidthFraction(BigDecimal.valueOf(maxWidthFraction));
			preferences.setInventoryMaxHeightFraction(BigDecimal.valueOf(maxHeightFraction));
			settings = preferences.snapshot();
			style = new SpatialOverlayRenderer.Style(100, 100, 1, 1, settings.rootDistance(),
				settings.submenuRadiusScale().doubleValue(), settings.showTrail(), settings.reduceMotion(),
				settings.trailLength(), settings.trailOpacity(), settings.inventoryMaxWidthFraction().doubleValue(),
				settings.inventoryMaxHeightFraction().doubleValue());
			nativeFrame = nativeFrame(width, height);
			geometry = measureGeometry(null);
			properties = IntStream.range(0, propertyCount).mapToObj(index -> new SpatialSelectorSession.Property("p" + index, "p" + index,
				PresentationPropertyRef.root("pingforit:basic", "pingforit:p" + index), new PresentationValue.NumberValue(index),
				List.of(PingTypeCatalog.builtIn().findById("attention").orElseThrow()),
				PingTypeCatalog.builtIn().findById("attention").orElseThrow())).toList();
			pending = projection(IntStream.range(0, 30).mapToObj(index -> row("k" + index, 100L - index)).toList());
			session = new SpatialSelectorSession<>(target, Map.of(), settings, fence, (ignored, bound) -> {
				var update = pending; pending = null; return update;
			}, geometry);
			session.open(0);
			frame(0);
			input = new NativeSelectorInput(session);
			input.open(); input.prime(rawX, rawY, nativeFrame);
		}

		private NativeSelectorInput.Frame nativeFrame(int width, int height) {
			return new NativeSelectorInput.Frame(7, width * 2, height * 2, width, height, true, false, true);
		}
		SpatialSelectorSession.InventoryRow<String> row(String key, long count) {
			return new SpatialSelectorSession.InventoryRow<>(key, key, count, "minecraft:stone", Status.READY, "opaque:" + key);
		}
		SpatialSelectorSession.ContentProjection<String> projection(List<SpatialSelectorSession.InventoryRow<String>> rows) {
			var attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
			return new SpatialSelectorSession.ContentProjection<>(fence, revision++, false, Status.READY, properties,
				new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY, rows, List.of(attention), attention));
		}
		SpatialSelectorSession.Snapshot snapshot() {
			session.constrainPointer(paint.lastViewport(nativeFrame.guiWidth(), nativeFrame.guiHeight()), now);
			return session.snapshot();
		}
		SpatialController.MenuView menu() { return snapshot().radial().menus().getLast(); }
		void frame(long time) {
			now = time;
			prepareGeometry();
			long nanos = time * 1_000_000L;
			session.constrainPointer(paint.prepareViewport(session.snapshot().radial(), nativeFrame.guiWidth(), nativeFrame.guiHeight(), style, nanos), now);
			session.tick(now);
			session.constrainPointer(paint.retargetViewport(session.snapshot().radial(), style, nanos), now);
			inputSynchronize();
			painter.clear();
			var state = session.snapshot();
			paint.drawFrame(state.radial(), state.inventoryView(), painter::label, null, style, nanos,
				state.viewport(), nativeFrame.guiWidth(), nativeFrame.guiHeight(), painter);
		}
		void inputSynchronize() { if (input != null) input.synchronize(nativeFrame); }
		void move(double dx, double dy, long time) {
			now = time;
			prepareGeometry();
			session.constrainPointer(paint.lastViewport(nativeFrame.guiWidth(), nativeFrame.guiHeight()), now);
			rawX += dx * nativeFrame.windowWidth() / nativeFrame.guiWidth();
			rawY += dy * nativeFrame.windowHeight() / nativeFrame.guiHeight();
			assertTrue(input.onMove(7, rawX, rawY, nativeFrame, now));
		}
		void moveTo(double x, double y, long time) {
			var pointer = snapshot().radial().pointer();
			move(x - pointer.x(), y - pointer.y(), time);
		}
		SpatialController.MenuView retainedParent() {
			var menus = snapshot().radial().menus();
			return menus.get(menus.size() - 2);
		}
		SpatialController.Point inventoryDeadzoneTarget(SpatialController.MenuView parent) {
			var inventory = parent.choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow();
			double radians = Math.toRadians(inventory.startDegrees() + inventory.spanDegrees() / 2.0);
			return new SpatialController.Point(parent.origin().x() + Math.sin(radians) * settings.deadzone(),
				parent.origin().y() - Math.cos(radians) * settings.deadzone());
		}
		double inventorySlotBearing(SpatialController.MenuView parent) {
			var inventory = parent.choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow();
			return inventory.startDegrees() + inventory.spanDegrees() / 2.0;
		}
		double backSign() {
			return snapshot().inventory().direction().back() == InventoryListModel.Side.LEFT ? -1.0 : 1.0;
		}
		double pointerStep() { return (nativeFrame.guiHeight() - 1.0) / (snapshot().inventory().entries().size() - 1.0); }
		/** Raw GUI travel per row, not the hidden pointer's spacing or a side gesture distance. */
		double mouseStep() {
			return Math.min(pointerStep(), geometry.rowHeight() / 1.5) / settings.virtualPointerSensitivity().doubleValue();
		}
		double pointerScreenY() {
			SpatialSelectorSession.@NotNull Snapshot state = snapshot();
			return state.radial().pointer().y() + state.viewport().centerY() + state.viewport().viewY();
		}
		/** Exercise only real native Y input after callers have explicitly paid any wheel lock. */
		void moveToOption(double index) {
			move(0, (index - pointerScreenY() / pointerStep()) * mouseStep(), now + 1);
		}
		/** Reach the actual logical panel edge, then pay the requested exterior distance. */
		void side(double sign, double exterior) {
			var state = snapshot();
			double boundary = state.inventory().axisX() + sign * geometry.width() / 2;
			double distance = Math.max(0, sign * (boundary - state.radial().pointer().x()));
			move(sign * (distance + exterior), 0, now + 1);
		}
		/** Keep first-child-paint tests independent of the frame cadence during Entry Dwell. */
		void awaitIntentEntry() {
			assertTrue(menu().menuId().endsWith(":inventory"), "a horizontal stroke alone must not open Intent");
			assertNull(snapshot().inventoryView().retainedRowKey());
			now += settings.dwellMillis();
			session.tick(now);
			assertTrue(menu().menuId().contains(":item:"), "the frozen Entry Dwell must open the selected row");
		}
		void leaveListBySideBack() {
			side(backSign(), settings.stroke() + 1);
			assertTrue(snapshot().inventoryView().backAffordance().focused(), "Back hover precedes the return");
			assertNotNull(snapshot().radial().dwellWindow(), "the stroke starts a dwell rather than a shortcut");
			frame(now + settings.effectiveBackDwellMillis());
		}
		void settle() { frame(now + 1); frame(now + 160); }
		void enter(String id, double distance) {
			var menu = menu();
			var choice = menu.choices().stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
			double radians = Math.toRadians(choice.startDegrees() + choice.spanDegrees() / 2);
			enterAt(id, Math.sin(radians) * distance, -Math.cos(radians) * distance);
		}
		void enterAt(String id, double dx, double dy) {
			int depth = snapshot().radial().menus().size();
			var menu = menu();
			var pointer = snapshot().radial().pointer();
			move(menu.origin().x() + dx - pointer.x(), menu.origin().y() + dy - pointer.y(), now + 1);
			assertEquals(id, snapshot().radial().focusId(), "physical trajectory reaches the intended choice");
			frame(now + settings.dwellMillis());
			assertEquals(depth + 1, snapshot().radial().menus().size());
		}
		void enterAtBack(String id, double dx) {
			int depth = snapshot().radial().menus().size();
			var menu = menu();
			var pointer = snapshot().radial().pointer();
			move(menu.origin().x() + dx - pointer.x(), menu.origin().y() - pointer.y(), now + 1);
			assertEquals(id, snapshot().radial().focusId());
			frame(now + settings.effectiveBackDwellMillis());
			assertEquals(depth - 1, snapshot().radial().menus().size());
		}
		void openList(boolean edge) { openList(edge, false); }
		void openList(boolean edge, boolean leftEntry) {
			enterList(edge, leftEntry);
			assertEquals(List.of("k0"), painter.selectedRows);
		}
		void enterList(boolean edge, boolean leftEntry) {
			enter("content", edge ? nativeFrame.guiWidth() : settings.stroke() * 2);
			settle();
			String list = menu().choices().stream().filter(value -> value.id().endsWith(":inventory")).findFirst().orElseThrow().id();
			if (leftEntry) {
				// With no properties the inventory half-circle includes 350 degrees.
				// It is a reachable real-menu left entry even though right is preferred.
				double distance = edge ? nativeFrame.guiWidth() : settings.stroke() * 2;
				enterAt(list, Math.sin(Math.toRadians(350)) * distance, -Math.cos(Math.toRadians(350)) * distance);
			} else enter(list, edge ? nativeFrame.guiWidth() : settings.stroke() * 2);
			settle();
			assertTrue(snapshot().inventory().open());
			assertTrue(menu().choices().isEmpty(), "inventory external surface is active");
			assertEquals(settings.inventoryInteractionMode() == InventoryInteractionMode.FULL_MAPPING, painter.pointerHidden,
				"only Free keeps the moving list crosshair");
		}
		void scroll(double rows) {
			prepareGeometry();
			assertTrue(input.onScroll(7, 0, -rows, nativeFrame, now + 1));
			now++;
		}
		SpatialSelectorSession.ListGeometry measureGeometry(@Nullable SpatialInventoryView view) {
			Component backLabel = painter.itemBackLabel == null ? Component.literal("Back") : painter.itemBackLabel;
			return SpatialSelectorSession.ListGeometry.fromMetrics(SpatialInventoryLayout.measure(
				view, nativeFrame.guiWidth(), nativeFrame.guiHeight(), painter.lineHeight(), style.inventoryTextScale(),
				style.inventoryMaxWidthFraction(), style.inventoryMaxHeightFraction(), painter::width),
				SpatialOverlayRenderer.itemMenuClearance(nativeFrame.guiWidth(), nativeFrame.guiHeight(), painter.lineHeight(),
					painter.width(backLabel), style, settings.stroke()));
		}
		void prepareGeometry() {
			session.prepareInventoryGeometry(view -> geometry = measureGeometry(view),
				row -> { displayProjections++; return new SpatialInventoryView.RowDisplay(Component.literal(row.label())); }, now);
		}
		void resize(int width, int height) {
			nativeFrame = nativeFrame(width, height);
			input.synchronize(nativeFrame);
			input.prime(rawX, rawY, nativeFrame);
			frame(now + 1);
		}
		void assertWindow(double start) {
			SpatialSelectorSession.@NotNull Snapshot state = session.snapshot();
			assertEquals(start, state.inventory().windowStart(), 1e-8);
			assertEquals(start, state.inventoryView().windowStart(), 1e-8);
			assertEquals((int) Math.floor(start), state.inventory().windowFirst());
			assertEquals(state.inventory().windowFirst(), state.inventoryView().windowFirst());
		}
		void assertSnapshotSelection(int expected) {
			SpatialSelectorSession.@NotNull Snapshot state = session.snapshot();
			assertEquals(expected, state.inventory().selectedIndex());
			assertEquals("k" + expected, state.inventory().selectedKey());
			assertEquals(expected, state.inventoryView().selectedIndex());
			assertEquals(state.inventory().windowStart(), state.inventoryView().windowStart());
			assertEquals(state.inventory().windowFirst(), state.inventoryView().windowFirst());
		}
		void assertDirectRow(int expected) {
			assertSnapshotSelection(expected);
			assertTrue(session.snapshot().inventoryView().selectedRowCommittable());
			assertEquals(List.of("k" + expected), painter.selectedRows);
			assertEquals(List.of("k" + expected), painter.outlinedRows(), "only the current release target has a border");
			if (settings.inventoryInteractionMode() == InventoryInteractionMode.FULL_MAPPING) {
				@NotNull var panel = inventoryLayer(painter, SpatialOverlayRenderer.PanelPaint.class);
				@NotNull var frame = inventoryLayer(painter, SpatialOverlayRenderer.InventorySelectionPaint.class);
				@NotNull var selection = (SpatialOverlayRenderer.InventorySelectionPaint) frame.data();
				assertEquals("k" + expected, selection.row().row().key());
				assertEquals(painter.row("k" + expected).outlineColor(), selection.outlineColor());
				assertNotNull(selection.outlineColor());
				assertEquals(panel.x(), frame.x(), 1e-8);
				assertEquals(panel.y(), frame.y(), 1e-8, "the release frame stays fixed even while its row moves");
				assertEquals(panel.scale(), frame.scale(), 1e-8, "only the panel transition scales the fixed frame");
				assertEquals(geometry.width(), selection.width(), 1e-8);
				assertEquals(geometry.rowHeight(), selection.height(), 1e-8);
			}
		}
		void assertSelected(int expected) {
			assertSnapshotSelection(expected);
			frame(now + 1);
			frame(now + 16);
			assertEquals(List.of("k" + expected), painter.selectedRows, "painted selected key agrees with the model");
		}
	}

	private static void publishLongNames(Fixture fixture) {
		fixture.pending = fixture.projection(IntStream.range(0, 30).mapToObj(index ->
			new SpatialSelectorSession.InventoryRow<String>("k" + index, "Long detached item name ".repeat(10), 100L - index,
				"minecraft:stone", Status.READY, "opaque:k" + index)).toList());
		fixture.frame(fixture.now + 1);
	}

	private static void assertSharedInventoryPanel(Fixture fixture) {
		var view = fixture.snapshot().inventoryView();
		var layout = SpatialOverlayRenderer.inventoryLayout(view, fixture.nativeFrame.guiWidth(), fixture.nativeFrame.guiHeight(),
			fixture.painter.lineHeight(), fixture.style, fixture.painter::width);
		var panel = fixture.painter.draws.stream().filter(draw -> draw.state().present()
			&& draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint).findFirst().orElseThrow();
		var paint = (SpatialOverlayRenderer.PanelPaint) panel.state().data();
		assertEquals(fixture.geometry.width(), layout.width(), "native side boundaries and renderer layout share the held width");
		assertEquals(layout.width(), paint.width(), "production panel paint uses the same measured edge");
		assertEquals(layout.height(), paint.height(), "panel chrome and complete row capacity share the held height");
		assertEquals(fixture.geometry.visibleRows(), view.visibleRows(), "the input model receives the measured row capacity");
	}

	private static void assertActiveListBackOutsidePanel(Fixture fixture) {
		var panel = inventoryLayer(fixture.painter, SpatialOverlayRenderer.PanelPaint.class);
		var paint = (SpatialOverlayRenderer.PanelPaint) panel.data();
		var back = inventoryLayer(fixture.painter, SpatialOverlayRenderer.InventoryBackPaint.class);
		var backPaint = (SpatialOverlayRenderer.InventoryBackPaint) back.data();
		double sign = fixture.backSign();
		assertTrue(sign * (back.x() - panel.x()) - backPaint.width() * back.scale() / 2
			>= paint.width() * panel.scale() / 2, "the complete Back frame lies outside the capped content panel");
	}

	@ParameterizedTest
	@CsvSource({"0.20, 0.30, false", "0.80, 0.30, true", "0.20, 0.95, true", "0.80, 0.95, false"})
	void customInventoryMaximaDrivePaintCapacitySideBoundariesAndRowAnchoredItems(
		double maxWidth, double maxHeight, boolean leftEntry) {
		var f = new Fixture(1000, 700, true, 0, 18, false, true, maxWidth, maxHeight);
		f.painter.localizedInventoryLabels = true;
		publishLongNames(f);
		f.openList(false, leftEntry);
		assertEquals(Math.floor(1000 * maxWidth), f.geometry.width(), "long content reaches the independently configured width cap");
		assertEquals(f.geometry.headerHeight(), f.geometry.footerHeight());
		assertEquals((int) Math.floor((700 * maxHeight - 2 * f.geometry.headerHeight()) / f.geometry.rowHeight()), f.geometry.visibleRows());
		assertSharedInventoryPanel(f);
		assertActiveListBackOutsidePanel(f);

		double sign = f.backSign(), axis = f.snapshot().inventory().axisX();
		f.moveTo(axis + sign * (f.geometry.width() / 2 - 1), f.snapshot().radial().pointer().y(), f.now + 1);
		assertFalse(f.snapshot().inventoryView().backAffordance().focused(), "motion inside the chosen panel width is not side intent");
		f.move(sign * (0.5 + f.settings.deadzone()), 0, f.now + 1);
		assertFalse(f.snapshot().inventoryView().backAffordance().focused(), "travel just below the deadzone is measured from the actual content edge");
		f.move(sign, 0, f.now + 1);
		assertTrue(f.snapshot().inventoryView().backAffordance().focused());
		f.moveTo(axis, f.snapshot().radial().pointer().y(), f.now + 1);
		assertFalse(f.snapshot().inventoryView().backAffordance().focused());

		f.scroll(15); f.settle();
		var before = f.snapshot();
		var layout = SpatialOverlayRenderer.inventoryLayout(before.inventoryView(), 1000, 700, f.painter.lineHeight(), f.style, f.painter::width);
		f.side(-sign, f.settings.stroke() - 1);
		assertTrue(f.menu().menuId().endsWith(":inventory"), "the same edge-based stroke is required for Forward");
		f.move(-sign * 2, 0, f.now + 1); f.awaitIntentEntry(); f.settle();
		assertTrue(f.menu().menuId().contains(":item:"));
		assertEquals("k15", f.snapshot().inventoryView().retainedRowKey());
		double rowAnchorY = layout.rowCenterY(15) - 350;
		assertEquals(rowAnchorY + f.geometry.childClearance(), f.menu().origin().y(), 1e-9,
			"item Y is one clearance below the measured selected-row anchor");
		assertEquals(rowAnchorY, f.menu().parentOrigin().y(), 1e-9, "the row anchor remains the return point");
		assertEquals(f.snapshot().inventory().axisX(), f.menu().parentOrigin().x(), 1e-9);
		assertEquals(f.geometry.width() / 2 + f.geometry.childClearance(),
			-sign * (f.menu().origin().x() - before.inventory().axisX()), 1e-9);
		assertSharedInventoryPanel(f);
		assertItemClearOfEveryPaintedPanel(f, f.menu().menuId(), "custom held dimensions");
	}

	@Test
	void livePreferenceEditsDoNotChangeHeldStyleAndResizeUsesItsOriginalFractions() {
		var f = new Fixture(1000, 700, true, 0, 18, false, true, 0.65, 0.85);
		publishLongNames(f); f.openList(false); f.scroll(15); f.settle();
		f.preferences.setInventoryMaxWidthFraction(new BigDecimal("0.20"));
		f.preferences.setInventoryMaxHeightFraction(new BigDecimal("0.30"));
		f.frame(f.now + 1);
		assertEquals(650, f.geometry.width());
		assertEquals(24, f.geometry.visibleRows(), "the held cap fits 24 full rows between equal bands");
		assertSharedInventoryPanel(f);
		assertActiveListBackOutsidePanel(f);
		var before = f.snapshot();
		f.resize(500, 350); f.settle();
		assertEquals(325, f.geometry.width(), "the new GUI viewport is measured with the held 0.65 proportion");
		assertEquals(11, f.geometry.visibleRows(), "the held 0.85 height is retained rather than live config or an old pixel height");
		assertEquals(before.inventory().entries(), f.snapshot().inventory().entries());
		assertEquals(before.inventory().selectedKey(), f.snapshot().inventory().selectedKey());
		assertEquals(before.inventory().direction(), f.snapshot().inventory().direction());
		assertSharedInventoryPanel(f);
		assertActiveListBackOutsidePanel(f);
		assertTrue(f.menu().menuId().endsWith(":inventory"), "resize is not navigation");
		assertNull(f.snapshot().radial().dwellWindow());
	}

	@Test
	void aClosingListRemeasuresItsRealDetachedPanelAndRowsWithTheHeldProportionsAfterResize() {
		var f = new Fixture(1000, 700, false, 0, 18, false, true, 0.65, 0.85);
		publishLongNames(f); f.openList(false); f.scroll(15); f.settle();
		assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now + 1));
		f.frame(f.now + 1); // begin the ordinary bounded exit before changing GUI dimensions
		f.resize(320, 240);
		var detached = f.painter.draws.stream().filter(draw -> !draw.state().present()
			&& draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint).findFirst().orElseThrow();
		var panel = (SpatialOverlayRenderer.PanelPaint) detached.state().data();
		assertEquals(208, panel.width(), "the exit tail uses the held 0.65, not the default width or old pixel width");
		assertEquals(184, panel.height(), "the held 0.85 fits six complete rows between two 26px bands");
		assertEquals(List.of("k12", "k13", "k14", "k15", "k16", "k17", "k18"), paintedWindow(f.painter),
			"six logical slots accommodate three shrinking neighbors on each side of the last selection");
		assertTrue(f.painter.rows.stream().noneMatch(RowFrame::present));
		assertTrue(detached.state().alpha() > 0 && detached.state().alpha() < 1, "the existing finite exit still paints");
	}

	/** Observe rounded paint rectangles through the same float pose used by native submission. */
	private static Bounds transformedBounds(Draw draw, int left, int top, int right, int bottom) {
		var pose = new PoseStack();
		pose.translate(draw.state().x(), draw.state().y(), 0);
		pose.scale((float) draw.state().scale(), (float) draw.state().scale(), 1);
		var near = new Vector4f(left, top, 0, 1).mul(pose.last().pose());
		var far = new Vector4f(right, bottom, 0, 1).mul(pose.last().pose());
		return new Bounds(near.x(), near.y(), far.x(), far.y());
	}

	private static void assertItemClearOfEveryPaintedPanel(Fixture fixture, String itemMenu, String phase) {
		var panels = fixture.painter.draws.stream().filter(draw -> draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint)
			.map(draw -> {
				var panel = (SpatialOverlayRenderer.PanelPaint) draw.state().data();
				return transformedBounds(draw, (int) Math.round(-panel.width() / 2), (int) Math.round(-panel.height() / 2),
					(int) Math.round(panel.width() / 2), (int) Math.round(panel.height() / 2));
			}).toList();
		assertFalse(panels.isEmpty(), phase + ": the panel must actually paint, not be hidden to avoid overlap");
		var back = fixture.painter.draws.stream().filter(draw -> draw.state().present() && draw.state().key().owner().equals(itemMenu)
			&& draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node && node.choice().back()).findFirst().orElseThrow();
		var frame = back.layout();
		Bounds backBounds = transformedBounds(back, frame.left(), frame.top(), frame.right(), frame.bottom());
		for (Bounds panel : panels) assertTrue(panel.disjoint(backBounds),
			phase + ": the complete child Back frame clears every present or detached panel");
		var sectors = fixture.painter.draws.stream().filter(draw -> draw.state().present() && draw.state().key().owner().equals(itemMenu)
			&& draw.state().data() instanceof SpatialOverlayRenderer.SectorPaint).toList();
		assertFalse(sectors.isEmpty(), phase + ": actual child sectors are recorded");
		for (Draw draw : sectors) {
			// A conservative bound on the emitted sector, including rounded edge
			// pixels, reads paint output rather than mirroring clearance tuning.
			int extent = (int) Math.ceil(((SpatialOverlayRenderer.SectorPaint) draw.state().data()).radius()) + 1;
			Bounds sectorBounds = transformedBounds(draw, -extent, -extent, extent, extent);
			for (Bounds panel : panels) assertTrue(panel.disjoint(sectorBounds),
				phase + ": every child sector clears every present or detached panel");
		}
	}

	@Test
	void nativeUpperRightThenExactlyRightUsesTheSameEqualInventorySectorForHitFollowerAndPaint() {
		var f = new Fixture(1000, 700, true, 2, 18, false, true,
			SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_WIDTH_FRACTION.doubleValue(),
			SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION.doubleValue(),
			preferences -> preferences.setGestureAwarenessEnabled(true));
		f.move(140, -140, 10);
		assertEquals("content", f.snapshot().radial().focusId());
		f.move(120, 0, 50); // qualified upper-right -> right turn, without a Content dwell
		var content = f.menu();
		assertTrue(content.menuId().endsWith(":content"), "the physical turn enters Content at its actual corner");
		assertEquals(new SpatialController.Point(140, -140), content.origin());
		var inventory = content.choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow();
		assertEquals(90, inventory.startDegrees(), 1e-9, "the half-open boundary selects the clockwise equal slot");
		assertEquals(90, inventory.spanDegrees(), 1e-9);
		assertEquals(135, inventory.startDegrees() + inventory.spanDegrees() / 2, 1e-9,
			"the preference never rotates a slot centre to the desired bearing");
		var back = content.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		assertEquals(225, back.startDegrees() + back.spanDegrees() / 2, 1e-9, "Back still faces the actual root origin");

		assertEquals(inventory.id(), f.snapshot().radial().focusId(), "the actual native second stroke is exactly right");
		f.frame(f.now + 1);
		var focused = f.menu().choices().stream().filter(choice -> choice.id().equals(inventory.id())).findFirst().orElseThrow();
		var sector = f.painter.sectors.stream().filter(paint -> paint.choice().id().equals(inventory.id())).findFirst().orElseThrow();
		var node = f.painter.nodes.stream().filter(paint -> paint.choice().id().equals(inventory.id())).findFirst().orElseThrow();
		assertEquals(focused, sector.choice(), "sector paint receives the exact controller-resolved hit geometry");
		assertEquals(focused, node.choice(), "node and follower share that resolved choice");
		assertNotNull(node.follower(), "inventory follows before branch dwell completes");
		assertTrue(f.painter.pointerHidden);

		// A turn opens the child at its corner but does not pay that child's
		// own minimum travel; continue the same right stroke before dwelling.
		f.move(20, 0, f.now + 20);
		assertEquals(inventory.id(), f.snapshot().radial().focusId());
		f.frame(f.now + f.settings.dwellMillis() + 1);
		assertTrue(f.snapshot().inventory().open(), "the same focused entry opens the list");
		assertEquals(InventoryListModel.Side.RIGHT, f.snapshot().inventory().direction().forward());
		assertEquals(inventory.id(), f.menu().entryChoiceId());
		var breadcrumb = f.painter.nodes.stream().filter(paint -> paint.choice().id().equals(inventory.id())).findFirst().orElseThrow();
		assertNull(breadcrumb.follower(), "the entered inventory choice becomes the ordinary ancestor breadcrumb");
		assertEquals(inventory.startDegrees(), breadcrumb.choice().startDegrees());
		assertEquals(inventory.spanDegrees(), breadcrumb.choice().spanDegrees());
	}

	private static @NotNull Fixture fiveRowWindow(@NotNull InventoryInteractionMode mode, boolean reduced, boolean leftEntry) {
		double heightFraction = mode == InventoryInteractionMode.FULL_MAPPING ? 0.42 : 0.4;
		@NotNull Fixture f = new Fixture(640, 400, reduced, 0, 20, false, true, 0.5, heightFraction, (@NotNull SpatialSelectorSettings settings) -> {
			settings.setInventoryInteractionMode(mode);
			settings.setInventoryEdgeScrollRate(BigDecimal.ONE);
			settings.setStroke(60);
			settings.setGestureAwarenessEnabled(false);
		});
		f.enterList(false, leftEntry);
		assertEquals(5, f.geometry.visibleRows());
		assertEquals(mode == InventoryInteractionMode.FREE ? List.of("k0", "k1", "k2", "k3", "k4") : List.of("k0", "k1", "k2"),
			paintedWindow(f.painter), "Full Mapping leaves the two slots above the first row empty");
		return f;
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void freeNativeWheelMovesRowsUnderThePointerAndTheNextSmallMoveCanReleaseAcrossAFractionalSeam(
		boolean reduced, boolean leftEntry) {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FREE, reduced, leftEntry);
		f.assertDirectRow(2);
		double middle = paintedRowY(f.painter, "k2"), bottom = paintedRowY(f.painter, "k4");
		double pitch = paintedRowY(f.painter, "k3") - middle;
		double screenY = f.painter.pointerY();
		assertEquals(f.snapshot().viewport().centerY(), screenY, 1e-8, "the entry pan carried the pointer with the panel");
		f.preferences.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		f.move(0, bottom - screenY, f.now + 1);
		f.assertSelected(4);
		f.assertWindow(0);
		assertEquals(bottom, paintedRowY(f.painter, "k4"), 1e-8);

		SpatialController.@NotNull Point before = f.snapshot().radial().pointer();
		f.scroll(1);
		f.frame(f.now);
		f.assertDirectRow(5);
		f.assertWindow(1);
		assertEquals(before, f.snapshot().radial().pointer());
		assertEquals(bottom, f.painter.pointerY(), 1e-8);
		assertEquals(bottom, paintedRowY(f.painter, "k5"), 1e-8, "one native notch exposes one new bottom row");
		f.move(0, middle - bottom, f.now + 1);
		f.frame(f.now);
		f.assertDirectRow(3);
		assertEquals(middle, f.painter.pointerY(), 1e-8);
		assertEquals(middle, paintedRowY(f.painter, "k3"), 1e-8);

		// At a quarter-row offset the seam is a quarter pitch below the old middle, not half a pitch.
		f.scroll(-0.75);
		f.frame(f.now);
		f.assertWindow(0.25);
		f.assertDirectRow(2);
		assertEquals(middle, f.painter.pointerY(), 1e-8);
		assertEquals(middle - pitch / 4, paintedRowY(f.painter, "k2"), 1e-8);
		assertEquals(List.of("k0", "k1", "k2", "k3", "k4", "k5"), paintedWindow(f.painter));
		f.move(0, 0.375 * pitch, f.now + 1);
		f.frame(f.now);
		f.assertDirectRow(3);
		assertEquals(middle + 0.375 * pitch, f.painter.pointerY(), 1e-8, "Free has no wheel unlock distance");
		assertEquals(middle + 0.75 * pitch, paintedRowY(f.painter, "k3"), 1e-8);
		f.frame(f.now + 250);
		f.assertWindow(0.25);
		f.assertDirectRow(3);
		assertEquals(middle + 0.75 * pitch, paintedRowY(f.painter, "k3"), 1e-8, "a full row under the pointer needs no reveal");
		assertEquals("opaque:k3", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now + 1)).reference());
	}

	@Test
	void freeReplacementUnderAStationaryPointerImmediatelyPaintsAndReleasesTheNewAuthorizedRow() {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FREE, false, false);
		f.scroll(1.5);
		f.frame(f.now);
		f.assertDirectRow(3);
		double y = paintedRowY(f.painter, "k3"), pointer = f.painter.pointerY();
		@NotNull PingType request = PingTypeCatalog.builtIn().findById("request").orElseThrow();
		f.pending = new SpatialSelectorSession.ContentProjection<>(f.fence, f.revision++, true, Status.READY, f.properties,
			new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY,
				IntStream.range(0, 30).mapToObj(i -> f.row("new" + i, 100L - i)).toList(), List.of(request), request));
		f.frame(f.now + 1);
		f.assertWindow(1.5);
		assertEquals(pointer, f.painter.pointerY(), 1e-8);
		assertEquals(y, paintedRowY(f.painter, "new3"), 1e-8);
		assertEquals(List.of("new3"), f.painter.selectedRows);
		assertEquals(List.of("new3"), f.painter.outlinedRows());
		assertEquals(request.outlineColor(), f.painter.row("new3").outlineColor());
		SelectorIntent.@NotNull SelectInventory<@NotNull ?> intent = assertInstanceOf(SelectorIntent.SelectInventory.class,
			f.session.releaseIntent(f.now));
		assertEquals("opaque:new3", intent.reference());
		assertEquals(request, intent.itemType());
	}

	@ParameterizedTest
	@CsvSource({"false", "true"})
	void fullMappingNativePointerAndPaintFollowTheContinuousIndexButReleaseUsesTheNearestRow(boolean reduced) {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FULL_MAPPING, reduced, false);
		f.assertDirectRow(0);
		assertEquals(0, f.painter.mappedPointerY(), 1e-8);
		double middle = f.nativeFrame.guiHeight() / 2.0;
		assertEquals(middle, paintedRowY(f.painter, "k0"), 1e-8);
		// Thirty entries in 400px already beat the mouse speed floor. A quarter screen maps to 7.25.
		double quarterScreen = (f.nativeFrame.guiHeight() - 1.0) / 4;
		assertTrue(f.pointerStep() < f.geometry.rowHeight() / 1.5);
		f.move(0, quarterScreen, f.now + 1);
		f.frame(f.now);
		f.assertWindow(5.25);
		f.assertDirectRow(7);
		assertEquals(quarterScreen, f.painter.mappedPointerY(), 1e-8);
		double above = middle - paintedRowY(f.painter, "k7");
		assertTrue(above > 0 && above < paintedRowY(f.painter, "k8") - middle);

		f.scroll(0.5);
		f.frame(f.now);
		f.assertWindow(5.75);
		f.assertDirectRow(8);
		assertEquals(quarterScreen + f.pointerStep() / 2, f.painter.mappedPointerY(), 1e-8, "one half-step moves the logical pointer immediately");
		assertTrue(f.painter.mappedPointerY() < inventoryLayer(f.painter, SpatialOverlayRenderer.HeaderPaint.class).y(),
			"no Free row hit at this screen height");
		f.frame(f.now + 150);
		assertEquals(middle + above, paintedRowY(f.painter, "k8"), 1e-8, "opposite quarter-row offsets mirror before idle snap");
		assertEquals(List.of("k6", "k7", "k8", "k9", "k10"), paintedWindow(f.painter));
		f.move(0, 1, f.now + 1);
		f.frame(f.now);
		f.assertWindow(5.75);
		f.assertDirectRow(8);
		assertEquals(quarterScreen + f.pointerStep() / 2, f.painter.mappedPointerY(), 1e-8, "Full Mapping suppresses mouse drift after scrolling");
		assertEquals("opaque:k8", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now + 1)).reference());
	}

	@Test
	void sparseMappingSpeedsUpOnlyMouseTravelBeforeSensitivityAndKeepsTheWheelOnScreenSteps() {
		@NotNull Fixture f = new Fixture(800, 581, true, 0, 20, false, true, 0.5, 0.3,
			(@NotNull SpatialSelectorSettings settings) -> settings.setVirtualPointerSensitivity(new BigDecimal("0.75")));
		f.openList(false);
		// 29 screen intervals of 20px. At 0.75 sensitivity a full row of raw mouse travel moves 1.125 rows.
		assertEquals(20, f.pointerStep());
		assertTrue(f.geometry.rowHeight() < 1.5 * f.pointerStep());
		double halfRow = f.geometry.rowHeight() / 2;
		f.move(0, halfRow, f.now + 1);
		f.frame(f.now);
		assertEquals(11.25, f.painter.mappedPointerY(), 1e-8);
		f.move(0, halfRow, f.now + 1);
		f.frame(f.now);
		f.assertDirectRow(1);
		assertEquals(22.5, f.painter.mappedPointerY(), 1e-8, "a scaled off-center row must not change the next mouse step");
		f.scroll(0.5);
		f.frame(f.now);
		f.assertDirectRow(2);
		assertEquals(32.5, f.painter.mappedPointerY(), 1e-8, "the wheel adds half a logical interval without either mouse multiplier");
		assertEquals("opaque:k2", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now)).reference());
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void mappedRowsWaitForIdleThenSettleWithoutMovingTheLogicalPointerOrBorder(boolean wheel, boolean reduced) {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FULL_MAPPING, reduced, false);
		double middle = paintedRowY(f.painter, "k0");
		f.moveToOption(7);
		f.frame(f.now + 180);
		if (wheel) f.scroll(0.75);
		else f.move(0, 0.75 * f.mouseStep(), f.now + 1);
		long moved = f.now;
		f.frame(moved);
		f.assertDirectRow(8);
		double first = paintedRowY(f.painter, "k8");
		f.frame(moved + 150);
		double fractional = paintedRowY(f.painter, "k8");
		assertTrue(fractional > middle);
		if (wheel && !reduced) assertTrue(first > fractional, "wheel movement glides while the selection is already current");
		else assertEquals(fractional, first, 1e-8, "direct position updates do not wait for a pause");
		f.frame(moved + 199);
		assertEquals(fractional, paintedRowY(f.painter, "k8"), 1e-8, "the last movement restarts the 200 ms idle period");
		f.frame(moved + 200);
		assertEquals(reduced ? middle : fractional, paintedRowY(f.painter, "k8"), 1e-8);
		double overshoot = 0, rebound = 0;
		for (int elapsed = 210; elapsed <= 800; elapsed += 10) {
			f.frame(moved + elapsed);
			f.assertDirectRow(8);
			f.assertWindow(5.75);
			assertEquals(7.75 * f.pointerStep(), f.painter.mappedPointerY(), 1e-8);
			double delta = paintedRowY(f.painter, "k8") - middle;
			if (reduced) assertEquals(0, delta, 1e-8);
			else if (elapsed == 210) assertTrue(delta > 0 && delta < fractional - middle,
				"the first frame after the idle interval is moving toward the nearest row");
			overshoot = Math.max(overshoot, -delta);
			if (overshoot > 0) rebound = Math.max(rebound, delta);
		}
		if (!reduced) assertTrue(overshoot > rebound && rebound > 0, "the row crosses center and swings back by less");
		assertEquals(middle, paintedRowY(f.painter, "k8"), 1e-8);
		f.scroll(-0.5);
		f.frame(f.now);
		f.assertWindow(5.25);
		f.assertDirectRow(7);
		assertEquals("opaque:k7", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now)).reference(),
			"release at the new wheel event uses the logical fraction, not the old displayed center");
	}

	@ParameterizedTest
	@CsvSource({"0.30,1,false", "0.70,5,true"})
	void mappedReboundUsesThePaintedGapNotTheLogicalRowFraction(double heightCap, int slots, boolean rebounds) {
		@NotNull Fixture f = new Fixture(640, 240, false, 0, 20, false, true, 0.5, heightCap);
		f.openList(false);
		assertEquals(slots, f.geometry.visibleRows());
		// The same sub-quarter wheel fraction straddles the visual threshold on these two strips.
		double position = 7.248;
		f.scroll(position);
		long moved = f.now;
		double window = f.snapshot().inventory().windowStart();
		f.frame(moved + 199);
		f.assertDirectRow(7);
		@NotNull var frame = inventoryLayer(f.painter, SpatialOverlayRenderer.InventorySelectionPaint.class);
		double quarter = ((SpatialOverlayRenderer.InventorySelectionPaint) frame.data()).height() * frame.scale() / 4;
		double gap = frame.y() - paintedRowY(f.painter, "k7");
		assertTrue(gap > 0);
		assertEquals(rebounds, gap >= quarter, "fixture must bracket a quarter of the full-size frame, not the scaled row");
		f.frame(moved + 200);
		assertEquals(gap, frame.y() - paintedRowY(f.painter, "k7"), 1e-8);
		boolean crossed = false;
		for (int elapsed = 210; elapsed <= 800; elapsed += 10) {
			f.frame(moved + elapsed);
			f.assertDirectRow(7);
			f.assertWindow(window);
			assertEquals(position * f.pointerStep(), f.painter.mappedPointerY(), 1e-8);
			assertEquals(frame.y(), inventoryLayer(f.painter, SpatialOverlayRenderer.InventorySelectionPaint.class).y(), 1e-8);
			double next = frame.y() - paintedRowY(f.painter, "k7");
			if (elapsed == 210) assertTrue(next > 0 && next < gap, "ease instead of snapping");
			if (!rebounds) assertTrue(next >= -1e-8 && next <= gap + 1e-8, "small gaps close monotonically");
			crossed |= next < -1e-8;
			gap = next;
		}
		assertEquals(rebounds, crossed);
		assertEquals(0, gap, 1e-8);
		assertEquals("opaque:k7", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now)).reference());
	}

	/** Aim inside the bottom half-slot. Either the pointer or the arriving row can complete the hit. */
	private static void hitBottomFragment(@NotNull Fixture f, boolean wheelLast) {
		double bottom = paintedRowY(f.painter, "k4"), pitch = bottom - paintedRowY(f.painter, "k3");
		double y = bottom + pitch / 4;
		if (!wheelLast) f.scroll(0.5);
		f.move(0, y - f.painter.pointerY(), f.now + 1);
		if (wheelLast) {
			f.assertSnapshotSelection(4);
			f.scroll(0.5);
		}
		f.assertSnapshotSelection(5);
		f.frame(f.now);
		f.assertDirectRow(5);
		assertEquals(y, f.painter.pointerY(), 1e-8);
		f.assertWindow(f.settings.reduceMotion() ? 1 : 0.5);
		assertEquals(f.settings.reduceMotion() ? bottom : bottom + pitch / 2, paintedRowY(f.painter, "k5"), 1e-8);
	}

	@ParameterizedTest
	@CsvSource({"false, false, true", "true, false, true", "false, false, false", "true, false, false",
		"false, true, true", "true, true, true"})
	void freeNativePartialHitCanReleaseOnArrivalOrAfterTheLastPaintedSliverIsRevealed(
		boolean wheelLast, boolean reduced, boolean releaseImmediately) {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FREE, reduced, false);
		double bottom = paintedRowY(f.painter, "k4");
		hitBottomFragment(f, wheelLast);
		if (!releaseImmediately) {
			long hit = f.now;
			double clipped = paintedRowY(f.painter, "k5"), pointer = f.painter.pointerY();
			f.frame(hit + 199);
			double almost = paintedRowY(f.painter, "k5");
			assertTrue(bottom < almost && almost < clipped, "the submitted row has moved but is not yet fully revealed");
			f.assertDirectRow(5);
			f.frame(hit + 200);
			f.assertWindow(1);
			assertEquals(bottom, paintedRowY(f.painter, "k5"), 1e-8);
			assertEquals(pointer, f.painter.pointerY(), 1e-8);
			f.assertDirectRow(5);
		}
		assertEquals("opaque:k5", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now)).reference());
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void freeNativeSideDepartureCarriesThePartialRowOnlyForForwardAndAnchorsAfterReveal(
		boolean leftEntry, boolean completeStroke) {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FREE, false, leftEntry);
		double bottom = paintedRowY(f.painter, "k4");
		double panelY = inventoryLayer(f.painter, SpatialOverlayRenderer.PanelPaint.class).y();
		double anchorY = bottom - f.snapshot().viewport().centerY() - f.snapshot().viewport().viewY();
		hitBottomFragment(f, true);
		double forward = leftEntry ? -1 : 1;
		f.side(forward, f.settings.stroke() - 1);
		f.frame(f.now);
		f.assertWindow(0.5);
		assertTrue(f.snapshot().inventoryView().forwardAvailable());
		assertFalse(f.snapshot().inventoryView().selectedRowCommittable());
		assertNull(f.snapshot().inventory().selectedKey());
		assertTrue(f.painter.selectedRows.isEmpty());
		assertTrue(f.painter.outlinedRows().isEmpty(), "a carried key is not a direct hit outside the panel");
		if (!completeStroke) {
			assertInstanceOf(SelectorIntent.None.class, f.session.releaseIntent(f.now));
			return;
		}
		f.move(2 * forward, 0, f.now + 1);
		f.assertWindow(1);
		assertEquals("k5", f.snapshot().inventoryView().retainedRowKey());
		assertEquals(anchorY, f.menu().parentOrigin().y(), 1e-8, "the child uses the final, not clipped, center");
		assertEquals(anchorY + f.geometry.childClearance(), f.menu().origin().y(), 1e-8);
		f.settle();
		assertEquals(List.of("k5"), paintedWindow(f.painter));
		assertTrue(f.painter.outlinedRows().isEmpty());
		assertEquals(bottom - panelY, paintedRowY(f.painter, "k5") - inventoryLayer(f.painter, SpatialOverlayRenderer.PanelPaint.class).y(), 1e-8);
	}

	@Test
	void freeNativeFooterHeightScrollsBeyondThePanelSideWithoutAdvertisingARelease() {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FREE, false, false);
		double bottom = paintedRowY(f.painter, "k4");
		double footer = inventoryLayer(f.painter, SpatialOverlayRenderer.FooterPaint.class).y();
		f.side(1, 1);
		f.move(0, footer - f.painter.pointerY(), f.now + 1);
		f.frame(f.now + 16);
		assertEquals(footer, f.painter.pointerY(), 1e-8);
		assertTrue(paintedRowY(f.painter, "k4") < bottom, "rows move on the first frame even outside the panel width");
		assertTrue(f.painter.selectedRows.isEmpty());
		assertTrue(f.painter.outlinedRows().isEmpty());
		assertInstanceOf(SelectorIntent.None.class, f.session.releaseIntent(f.now));
	}

	private static double paintedRowY(@NotNull Painter painter, @NotNull String key) {
		return painter.draws.stream().map(Draw::state).filter(state -> state.present()
			&& state.data() instanceof SpatialOverlayRenderer.RowPaint row && key.equals(row.row().key()))
			.findFirst().orElseThrow().y();
	}

	private static @NotNull Fixture bottomFreeRowMenu(boolean reduced) {
		@NotNull Fixture f = new Fixture(640, 240, reduced, 0, 20, false, true, 0.3, 0.95, (@NotNull SpatialSelectorSettings settings) -> {
			settings.setInventoryInteractionMode(InventoryInteractionMode.FREE);
			settings.setStroke(50);
			settings.setSubmenuRadiusScale(new BigDecimal("1.5"));
			settings.setGestureAwarenessEnabled(false);
		});
		f.painter.itemBackLabel = Component.literal("Go back");
		@NotNull PingType request = PingTypeCatalog.builtIn().findById("request").orElseThrow();
		@NotNull PingType attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
		f.pending = new SpatialSelectorSession.ContentProjection<>(f.fence, f.revision++, true, Status.READY, f.properties,
			new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY,
				IntStream.range(0, 8).mapToObj(i -> f.row("k" + i, 100L - i)).toList(), List.of(request, attention), attention));
		f.enterAt("content", 80, -80);
		f.settle();
		@NotNull String inventory = f.menu().choices().stream().filter(choice -> choice.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		f.enterAt(inventory, 160, 80);
		f.settle();
		f.move(0, paintedRowY(f.painter, "k7") - f.painter.pointerY(), f.now + 1);
		f.assertSnapshotSelection(7);
		SpatialController.@NotNull Viewport list = f.snapshot().viewport();
		f.side(1, f.settings.stroke() + 1);
		SpatialSelectorSession.@NotNull Snapshot entered = f.session.snapshot();
		assertEquals("k7", entered.inventoryView().retainedRowKey());
		SpatialController.@NotNull Point origin = entered.radial().menus().getLast().origin();
		assertTrue(origin.y() - list.confine(origin).y() > f.settings.deadzone(), "the old viewport would select the upward leaf");
		return f;
	}

	@ParameterizedTest
	@CsvSource({"false, false", "false, true", "true, false", "true, true"})
	void freeBottomRowMenuReleaseWithoutMovementSelectsNothingBeforeOrAfterFirstPaint(boolean reduced, boolean paint) {
		@NotNull Fixture f = bottomFreeRowMenu(reduced);
		SpatialController.@NotNull Viewport list = f.paint.lastViewport(f.nativeFrame.guiWidth(), f.nativeFrame.guiHeight());
		SpatialController.@NotNull Snapshot entered = f.session.radialSnapshot();
		SpatialController.@NotNull Point origin = entered.menus().getLast().origin();
		if (paint) f.frame(f.now + 1);
		SpatialSelectorSession.@NotNull Snapshot state = f.snapshot(); // Release also reapplies the last sampled pan.
		assertAll(
			() -> assertEquals(origin, entered.pointer()),
			() -> assertEquals(origin, state.viewport().confine(origin)),
			() -> assertEquals(origin, state.radial().pointer()),
			() -> assertNull(state.radial().focusId()),
			() -> assertInstanceOf(SelectorIntent.None.class, f.session.releaseIntent(f.now)));
		if (paint) assertEquals(origin.y() + state.viewport().centerY() + state.viewport().viewY(), f.painter.pointerY(), 1e-8);
		assertEquals(paint ? state.viewport() : list, f.paint.exitViewport(list.width(), list.height()),
			"only a painted row menu replaces the list's exit offset");
	}

	@Test
	void freeBottomRowMenuAllowsBackDuringThePanAndDeliberateSelectionAfterReentry() {
		@NotNull Fixture f = bottomFreeRowMenu(false);
		f.frame(f.now + 1);
		SpatialController.@NotNull Point row = f.menu().parentOrigin();
		f.moveTo(row.x(), row.y(), f.now + 1);
		f.frame(f.now + f.settings.effectiveBackDwellMillis());
		f.settle();
		f.assertDirectRow(7);
		assertEquals(paintedRowY(f.painter, "k7"), f.painter.pointerY(), 1e-8);
		assertEquals(f.snapshot().viewport(), f.paint.exitViewport(f.nativeFrame.guiWidth(), f.nativeFrame.guiHeight()),
			"the restored list must not inherit the row menu's exit offset");
		f.side(1, f.settings.stroke() + 1);
		f.settle();
		assertEquals(f.menu().origin(), f.snapshot().radial().pointer());
		f.move(0, -f.settings.deadzone() - 1, f.now + 1);
		SelectorIntent.@NotNull SelectInventory<@NotNull ?> selected = assertInstanceOf(SelectorIntent.SelectInventory.class,
			f.session.releaseIntent(f.now));
		assertEquals("opaque:k7", selected.reference());
		assertEquals("request", selected.itemType().id());
	}

	private static @NotNull Fixture settledFreeChest(int backDwell) throws IOException {
		@NotNull Fixture f = new Fixture(640, 480, false, 0, 18, true, true, 0.3, 0.7, (@NotNull SpatialSelectorSettings settings) -> {
			settings.setInventoryInteractionMode(InventoryInteractionMode.FREE);
			settings.setStroke(64);
			settings.setSubmenuRadiusScale(new BigDecimal("1.5"));
			settings.setVirtualPointerSensitivity(BigDecimal.ONE);
			settings.setHoverMillis(backDwell);
		});
		try (@Nullable InputStream input = SpatialInventoryNavigationIntegrationTest.class.getResourceAsStream("/assets/pingforit/lang/en_us.json")) {
			assertNotNull(input);
			Language.loadFromJson(input, f.painter.translations::put);
		}
		f.painter.itemBackLabel = Component.translatable("pingforit.spatial.back");
		@NotNull @Unmodifiable List<@NotNull PingType> types = InventoryItemPingTypes.builtIn().effective("minecraft:chest", Set.of("c:chests"))
			.stream().map((@NotNull String id) -> PingTypeCatalog.builtIn().findById(id).orElseThrow()).toList();
		f.pending = new SpatialSelectorSession.ContentProjection<>(f.fence, f.revision++, false, Status.READY, f.properties,
			new SpatialSelectorSession.InventoryPreview<>("pingforit.inventory.group.contents", Status.READY,
				IntStream.range(0, 30).mapToObj(i -> f.row("k" + i, 100L - i)).toList(), types, types.getFirst()));
		f.frame(f.now + 1);
		f.enterList(false, false);
		assertActiveListBackOutsidePanel(f);
		inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryBackSectorPaint.class);
		return f;
	}

	private static void enterFreeRowMenu(@NotNull Fixture f, int openMillis) {
		f.side(1, f.settings.stroke() + 1);
		f.frame(f.now + 1);
		f.frame(f.now + openMillis);
		assertNotNull(f.snapshot().inventoryView().retainedRowKey());
		assertTrue(listBackDraws(f.painter).isEmpty(), "the row menu hides both exterior Back layers");
	}

	@ParameterizedTest
	@CsvSource({"160, 300", "40, 50"}) // Settled item, then a return before the hidden list Back's exit could finish.
	void freeRowBackReturnKeepsDepartingRadialPaintClearAndExteriorBackAtThePanelEdge(int openMillis, int dwell) throws IOException {
		@NotNull Fixture f = settledFreeChest(dwell);
		@NotNull @Unmodifiable List<@NotNull String> window = paintedWindow(f.painter);
		double panelX = inventoryLayer(f.painter, SpatialOverlayRenderer.PanelPaint.class).x();
		double titleOffset = inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryBackPaint.class).x() - panelX;
		double sectorOffset = inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryBackSectorPaint.class).x() - panelX;
		enterFreeRowMenu(f, openMillis);
		@NotNull String item = f.menu().menuId();
		f.move(-50, -90, f.now + 1);
		long returned = f.now + f.settings.effectiveBackDwellMillis();
		f.frame(f.now + 1);
		f.frame(returned - 1);
		assertTrue(f.painter.nodes.stream().anyMatch((SpatialOverlayRenderer.@NotNull NodePaint node) -> node.choice().back() && node.selected()));
		assertItemClearOfEveryPaintedPanel(f, item, "before Back returns");

		for (int elapsed : List.of(0, 16, 80, 120, 200)) {
			f.frame(returned + elapsed);
			assertNull(f.snapshot().inventoryView().retainedRowKey());
			SpatialOverlayTransitions.@NotNull State<SpatialOverlayRenderer.@NotNull VisualKey, SpatialOverlayRenderer.@NotNull Paint> panel =
				inventoryLayer(f.painter, SpatialOverlayRenderer.PanelPaint.class);
			double right = panel.x() + ((SpatialOverlayRenderer.PanelPaint) panel.data()).width() * panel.scale() / 2;
			// A departing menu may retire. Any remaining Back frame and sectors must clear the restored panel.
			for (@NotNull Draw draw : f.painter.draws) {
				if (!item.equals(draw.state().key().owner())) continue;
				if (draw.state().data() instanceof SpatialOverlayRenderer.@NotNull NodePaint node && node.choice().back())
					assertTrue(draw.state().x() + draw.layout().left() * draw.state().scale() >= right,
						"departing radial Back overlaps the restored list at +" + elapsed + " ms");
				if (draw.state().data() instanceof SpatialOverlayRenderer.@NotNull SectorPaint sector)
					assertTrue(draw.state().x() - sector.radius() * draw.state().scale() >= right,
						"departing radial sector overlaps the restored list at +" + elapsed + " ms");
			}
			for (@NotNull Draw back : listBackDraws(f.painter)) {
				double offset = back.state().data() instanceof SpatialOverlayRenderer.InventoryBackPaint ? titleOffset : sectorOffset;
				assertEquals(offset, back.state().x() - panel.x(), 1e-8, "Back must not drift in from the old panel edge");
				assertEquals(panel.y(), back.state().y(), 1e-8, "Back stays at the side midpoint");
			}
		}
		assertEquals(window, paintedWindow(f.painter));
		assertActiveListBackOutsidePanel(f);
		inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryBackSectorPaint.class);
	}

	@Test
	void closingFreeRowMenuMidTransitionDoesNotReviveTheHiddenListBack() throws IOException {
		@NotNull Fixture f = settledFreeChest(300);
		enterFreeRowMenu(f, 40);
		assertInstanceOf(SelectorIntent.None.class, f.session.releaseIntent(f.now + 1));
		f.frame(f.now + 8);
		assertTrue(f.painter.draws.stream().anyMatch((@NotNull Draw draw) -> !draw.state().present()
			&& draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint));
		assertTrue(listBackDraws(f.painter).isEmpty(), "the first detached frame must not resurrect either list Back layer");
		f.frame(f.now + 40);
		assertTrue(f.painter.draws.stream().anyMatch((@NotNull Draw draw) -> draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint
			&& !draw.state().present() && draw.state().alpha() > 0 && draw.state().alpha() < 1), "the ordinary panel still fades");
		assertTrue(listBackDraws(f.painter).isEmpty());
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void nativeVerticalTravelSelectsAndPaintsAbsoluteOptionsAtGuiEdges(boolean reduced, boolean leftEntry) {
		var f = new Fixture(320, 240, reduced, 0);
		f.openList(true, leftEntry);
		assertEquals(leftEntry ? InventoryListModel.Side.LEFT : InventoryListModel.Side.RIGHT, f.snapshot().inventory().direction().forward());
		f.move(0, -1000, f.now + 1);
		f.assertSelected(0); // the first row cannot go up
		f.scroll(15); f.assertSelected(15);
		f.pending = f.projection(List.of(f.row("k0", 0), f.row("new", 1000)));
		f.frame(f.now + 16);
		f.assertSelected(15);
		f.move(0, 14, f.now + 1); // unlock without moving Y
		for (int step = 1; step <= 3; step++) {
			f.moveToOption(15 + step);
			f.assertSelected(15 + step);
		}
		assertTrue(f.snapshot().inventory().windowFirst() > 0, "the row window follows selection");
		for (int step = 1; step <= 3; step++) {
			f.moveToOption(18 - step);
			f.assertSelected(18 - step);
		}
		var intent = assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now + 1));
		assertEquals("opaque:k15", intent.reference());
	}

	@Test
	void nativeSelectionChangeMovesTheAnnotationBorderToTheCurrentKeyWithinTheWindow() {
		var f = new Fixture(320, 240, false, 0);
		f.openList(false);
		var before = f.snapshot().inventory();
		String oldKey = before.selectedKey();
		Integer color = f.painter.row(oldKey).outlineColor();
		assertNotNull(color, "the initial direct release has an annotation border");

		f.moveToOption(1);
		var after = f.snapshot().inventory();
		String selectedKey = after.selectedKey();
		assertNotEquals(oldKey, selectedKey);
		assertEquals(before.windowStart(), after.windowStart(), "both rows stay in the same window");
		f.frame(f.now + 1);
		assertTrue(f.painter.row(oldKey).present(), "the old row still paints");
		assertNull(f.painter.row(oldKey).outlineColor());
		assertEquals(color, f.painter.row(selectedKey).outlineColor());
		assertEquals(List.of(selectedKey), f.painter.rows.stream().filter(row -> row.outlineColor() != null)
			.map(RowFrame::key).toList(), "only the model's selected key advertises direct release");

		f.side(f.backSign(), f.settings.deadzone() + 1);
		assertTrue(f.snapshot().inventoryView().backAffordance().focused());
		f.frame(f.now + 1);
		assertTrue(f.painter.rows.stream().allMatch(row -> row.outlineColor() == null), "Back focus removes direct-send borders");
	}

	@Test
	void nativeWindowJumpDropsOldRowsImmediatelyAndOnlyTheCurrentWindowFadesOnClose() {
		@NotNull Fixture f = new Fixture(320, 240, false, 0);
		f.openList(false);
		@NotNull @Unmodifiable List<@NotNull String> oldWindow = paintedWindow(f.painter);
		@Nullable Integer color = f.painter.row("k0").outlineColor();
		assertNotNull(color);
		f.scroll(15);
		assertTrue(f.snapshot().inventory().windowFirst() > 0);
		f.frame(f.now);
		f.assertDirectRow(15);
		assertTrue(paintedWindow(f.painter).stream().noneMatch(oldWindow::contains), "a window change has no detached outgoing rows");
		f.frame(f.now + 16);
		assertTrue(paintedWindow(f.painter).stream().noneMatch(oldWindow::contains), "following the wheel cannot revive a stale row");
		assertEquals(color, f.painter.row("k15").outlineColor());
		assertEquals(List.of("k15"), f.painter.outlinedRows());
		f.frame(f.now + 160);
		@NotNull @Unmodifiable List<@NotNull String> currentWindow = paintedWindow(f.painter);
		assertTrue(currentWindow.stream().noneMatch(oldWindow::contains));

		assertEquals("opaque:k15", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now + 1)).reference());
		f.frame(f.now + 1);
		f.frame(f.now + 16);
		@NotNull RowFrame closing = f.painter.row("k15");
		assertFalse(closing.present());
		assertTrue(closing.alpha() > 0 && closing.alpha() < 1);
		assertEquals(color, closing.outlineColor(), "ordinary close retains the departing border through its exit fade");
		assertEquals(currentWindow, paintedWindow(f.painter), "closing cannot revive the previous window");
		assertEquals(List.of("k15"), f.painter.outlinedRows());
	}

	@Test
	void nativeWheelReversalRestoresTheOriginalWindowAndItsSingleAnnotationBorder() {
		@NotNull Fixture f = new Fixture(320, 240, false, 0);
		f.openList(false);
		@NotNull @Unmodifiable List<@NotNull String> original = paintedWindow(f.painter);
		@Nullable Integer color = f.painter.row("k0").outlineColor();
		assertNotNull(color);
		f.scroll(15);
		f.frame(f.now + 1); f.frame(f.now + 16);
		assertFalse(paintedWindow(f.painter).contains("k0"));
		f.assertDirectRow(15);
		f.scroll(-15);
		f.frame(f.now);
		f.assertDirectRow(0);
		assertFalse(paintedWindow(f.painter).contains("k15"), "a fast reversal must not retain the previous page");
		f.frame(f.now + 160);
		assertEquals(original, paintedWindow(f.painter));
		assertTrue(f.painter.row("k0").present());
		assertEquals(color, f.painter.row("k0").outlineColor(), "returning restores the current authorization");
	}

	@Test
	void focusedIntentOutsidePanelDeadzoneSuppressesYUntilPhysicalReentry() {
		var f = new Fixture(320, 240, false, 0);
		f.openList(false); f.scroll(15); f.assertSelected(15);
		f.side(-f.backSign(), f.settings.deadzone() + 1); f.frame(f.now + 16);
		assertTrue(f.painter.pointerHidden);
		assertTrue(f.snapshot().inventoryView().mapping().intentFocused());
		f.move(0, 1000, f.now + 1); f.assertSelected(15);
		f.move(0, -1000, f.now + 1); f.assertSelected(15);
		double axis = f.snapshot().inventory().axisX();
		f.move(axis - f.snapshot().radial().pointer().x(), 0, f.now + 1);
		f.move(0, 1000, f.now + 1);
		f.assertSelected(29);
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void mappedIntentUsesFrozenEntryDwellEvenWhenOnlyRawScreenEdgeTravelCompletesTheStroke(boolean leftEntry, boolean clipped) {
		@NotNull Fixture f = new Fixture(clipped ? 320 : 1000, 480, true, 0, 20, true, true, 0.8, 0.7,
			(@NotNull SpatialSelectorSettings settings) -> {
				settings.setStroke(60);
				settings.setDwellMillis(360);
				settings.setHoverMillis(80);
				settings.setGestureAwarenessEnabled(false);
			});
		publishLongNames(f);
		f.openList(false, leftEntry);
		f.moveToOption(12);
		double sign = leftEntry ? -1 : 1;
		f.side(sign, 59);
		f.frame(f.now + 400);
		assertTrue(f.snapshot().inventoryView().mapping().intentFocused());
		assertNull(f.snapshot().inventoryView().mapping().intentDwell(), "focus short of the stroke cannot start a timer");
		@NotNull var focused = (SpatialOverlayRenderer.InventoryIntentPaint) inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryIntentPaint.class).data();
		assertTrue(focused.focused());
		assertEquals(0.40, focused.progressCoverage(), 1e-8, "focus alone leaves both progress ends at rest");
		f.move(sign * 2, 0, f.now + 1);
		long started = f.now;
		f.preferences.setDwellMillis(80);
		f.frame(started + 180);
		f.assertDirectRow(12);
		SpatialSelectorSession.@NotNull Snapshot waiting = f.snapshot();
		assertEquals(new SpatialController.DwellWindow("pingforit.spatial.intent", started, 360), waiting.inventoryView().mapping().intentDwell());
		assertNull(waiting.radial().dwellWindow(), "Intent does not borrow the list Back clock");
		double x = waiting.radial().pointer().x() + waiting.viewport().centerX() + waiting.viewport().viewX();
		assertEquals(clipped, Math.abs(x - (leftEntry ? 0 : f.nativeFrame.guiWidth() - 1)) < 1e-8);
		@NotNull var intent = inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryIntentPaint.class);
		@NotNull var title = (SpatialOverlayRenderer.InventoryIntentPaint) intent.data();
		assertTrue(title.focused());
		assertEquals(Component.translatable("pingforit.spatial.intent"), title.label());
		@NotNull var panel = inventoryLayer(f.painter, SpatialOverlayRenderer.PanelPaint.class);
		double near = intent.x() + intent.scale() * (leftEntry ? title.frame().right() : title.frame().left());
		assertEquals(panel.y(), intent.y(), 1e-8);
		assertTrue(sign * (near - panel.x()) > f.geometry.width() / 2, "the entire Intent frame is outside the edge opposite Back");
		assertTrue(title.branchTitle().rearX() * sign > 0 && title.branchTitle().rearY() < 0,
			"the rear frame faces outward and up in both entry orientations");
		assertEquals(0.90, title.progressCoverage(), 1e-8, "the list feeds half an Entry Dwell to the ordinary branch cue");
		@NotNull var rail = inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryRailPaint.class);
		@NotNull var track = (SpatialOverlayRenderer.InventoryRailPaint) rail.data();
		assertEquals(leftEntry ? track.left() : track.right(), track.markX(), 1e-8);
		assertEquals(inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryBackPaint.class).x(),
			rail.x() + rail.scale() * (leftEntry ? track.right() : track.left()), 1e-8, "the other stop stays aligned with Back");
		assertEquals(intent.x(), rail.x() + rail.scale() * track.markX(), 1e-8,
			"even at the screen edge the mark reflects completed side travel rather than clamped X");
		f.frame(started + 359);
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		f.frame(started + 360);
		assertEquals("k12", f.snapshot().inventoryView().retainedRowKey());
		assertEquals(f.menu().origin(), f.snapshot().radial().pointer(), "the outgoing viewport must not clip the child landing onto Back");
		assertFalse(f.painter.pointerHidden, "the radial center restores the crosshair");
		assertTrue(f.painter.draws.stream().noneMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryIntentPaint));
	}

	@Test
	void wheelSelectionDuringIntentDwellResetsThePaintedProgressAndTheChildDeadlineTogether() {
		@NotNull Fixture f = new Fixture(800, 500, true, 0, 20, true, true, 0.5, 0.7,
			(@NotNull SpatialSelectorSettings settings) -> settings.setDwellMillis(400));
		f.openList(false);
		f.side(1, f.settings.stroke() + 1);
		long started = f.now;
		f.frame(started + 200);
		@NotNull var previous = (SpatialOverlayRenderer.InventoryIntentPaint) inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryIntentPaint.class).data();
		assertEquals(.90, previous.progressCoverage(), 1e-8);
		f.scroll(1);
		long changed = f.now;
		f.frame(changed);
		f.assertDirectRow(1);
		@NotNull var next = (SpatialOverlayRenderer.InventoryIntentPaint) inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryIntentPaint.class).data();
		assertTrue(next.focused());
		assertEquals(.40, next.progressCoverage(), 1e-8, "reduced motion discards the first row's progress immediately");
		f.frame(started + 400);
		f.assertDirectRow(1);
		f.frame(changed + 399);
		assertNull(f.snapshot().inventoryView().retainedRowKey());
		f.frame(changed + 400);
		assertEquals("k1", f.snapshot().inventoryView().retainedRowKey());
		assertEquals(List.of("k1"), paintedWindow(f.painter));
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void onlyAnAdmittedTurnCanBeatEntryDwellAndTheCurrentSurfaceOwnsRelease(boolean gestures, boolean leftEntry) {
		@NotNull Fixture f = new Fixture(1000, 700, true, 0, 20, true, true, 0.5, 0.7,
			(@NotNull SpatialSelectorSettings settings) -> {
				settings.setStroke(60);
				settings.setGestureAwarenessEnabled(gestures);
				settings.setDwellMillis(400);
			});
		f.openList(false, leftEntry);
		f.moveToOption(7.75);
		assertEquals(7.75 * f.pointerStep(), f.pointerScreenY(), 1e-8);
		f.side(leftEntry ? -1 : 1, 61);
		assertNull(f.snapshot().inventoryView().retainedRowKey());
		f.move(0, 90, f.now + 80);
		f.frame(f.now);
		if (gestures) {
			assertEquals("k8", f.snapshot().inventoryView().retainedRowKey());
			assertEquals(f.menu().origin().y() + 90, f.snapshot().radial().pointer().y(), 1e-8);
			assertEquals(f.menu().parentOrigin().y() + f.geometry.childClearance(), f.menu().origin().y(), 1e-8);
			f.settle();
			assertEquals(List.of("k8"), paintedWindow(f.painter));
			assertEquals(inventoryLayer(f.painter, SpatialOverlayRenderer.PanelPaint.class).y(), paintedRowY(f.painter, "k8"), 1e-8,
				"entering mid-scroll pins the retained key at the stationary frame");
			assertTrue(f.painter.nodes.stream().anyMatch(node -> node.follower() != null && node.choice().id().endsWith(":attention")));
			assertTrue(f.painter.pointerHidden, "a visible child follower replaces the restored radial pointer");
		} else {
			assertTrue(f.menu().menuId().endsWith(":inventory"));
			f.assertDirectRow(8);
		}
		assertEquals("opaque:k8", assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now)).reference());
	}

	@Test
	void revokingTheLastTypeDuringIntentDwellRemovesTheEntryAndTheReleaseBorder() {
		@NotNull Fixture f = fiveRowWindow(InventoryInteractionMode.FULL_MAPPING, true, false);
		f.side(1, f.settings.stroke() + 1);
		assertNotNull(f.snapshot().inventoryView().mapping().intentDwell());
		// Keep the inventory branch authorized via fluids. Revoking the entire branch would
		// close the list, masking stale row-level authority in the active surface.
		@NotNull PingType attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
		@NotNull var items = new SpatialSelectorSession.InventoryGroup(InventoryResourceKind.ITEM, "items", Status.READY, List.of(), null, false);
		@NotNull var fluids = new SpatialSelectorSession.InventoryGroup(InventoryResourceKind.FLUID, "fluids", Status.READY, List.of(attention), attention, false);
		f.pending = new SpatialSelectorSession.ContentProjection<>(f.fence, f.revision++, false, Status.READY, f.properties,
			new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY, List.of(f.row("k0", 100)), List.of(attention), attention, List.of(items, fluids)));
		f.frame(f.now + 1);
		assertEquals(List.of("k0"), f.painter.selectedRows);
		assertNull(f.snapshot().inventoryView().mapping().intentDwell());
		assertTrue(f.painter.draws.stream().noneMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryIntentPaint));
		assertTrue(f.painter.outlinedRows().isEmpty());
		assertNull(((SpatialOverlayRenderer.InventorySelectionPaint) inventoryLayer(f.painter, SpatialOverlayRenderer.InventorySelectionPaint.class).data()).outlineColor());
		f.frame(f.now + f.settings.dwellMillis());
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		assertInstanceOf(SelectorIntent.None.class, f.session.releaseIntent(f.now));
	}

	@ParameterizedTest
	@CsvSource({"false, -1", "true, -1", "false, 1", "true, 1"})
	void enteringListAtEitherReachableRightGuiCornerAlignsOptionsThroughoutCenteringPan(boolean reduced, int ySign) {
		var f = new Fixture(320, 240, reduced, 0);
		f.enter("content", 320); f.settle();
		String list = f.menu().choices().stream().filter(value -> value.id().endsWith(":inventory")).findFirst().orElseThrow().id();
		f.enterAt(list, 320, ySign * 119);
		var state = f.snapshot();
		assertTrue(state.inventory().open());
		assertEquals(state.inventory().axisX(), state.radial().pointer().x(), 1e-9, "entry rebase agrees with its frozen list axis");
		f.scroll(15);
		f.move(0, 14, f.now + 1);
		for (int step = 1; step <= 4; step++) {
			f.moveToOption(15 + step);
			f.assertSelected(15 + step);
		}
		f.settle();
		f.moveToOption(15); f.assertSelected(15);
	}

	@ParameterizedTest
	@CsvSource({"false", "true"})
	void ordinaryItemBackReturnPreservesKeyWindowAndAbsoluteSelectionBeforeAnyResize(boolean reduced) {
		@NotNull Fixture f = new Fixture(320, 240, reduced, 0);
		f.openList(false); f.scroll(15.25); f.assertSelected(15);
		double window = f.snapshot().inventory().windowStart();
		double pointerY = f.painter.mappedPointerY();
		f.side(-f.backSign(), f.settings.stroke() + 1); f.awaitIntentEntry(); f.settle();
		SpatialController.@NotNull MenuView item = f.menu();
		SpatialController.@NotNull ChoiceView back = item.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		f.enterAtBack(back.id(), -100);
		f.assertWindow(window);
		f.settle(); f.assertSelected(15);
		assertEquals(pointerY, f.painter.mappedPointerY(), 1e-8, "return does not quantize the continuous mapped position");
		f.moveToOption(18); f.assertSelected(18);
		f.moveToOption(15); f.assertSelected(15);
	}

	@ParameterizedTest
	@CsvSource({"false, ITEM", "true, ITEM", "false, FLUID", "true, FLUID"})
	void itemOrFluidMenuHidesListBackWithoutLosingTheRetainedWindow(boolean reduced, InventoryResourceKind kind)
		throws ReflectiveOperationException {
		RecordingWheelGraphics.bootstrap();
		var f = new Fixture(640, 480, reduced, 0, 18, true, true, 0.3, 0.7, preferences -> {
			preferences.setStroke(64);
			preferences.setGestureAwarenessEnabled(true);
		});
		f.painter.localizedInventoryLabels = true;
		var attention = PingTypeCatalog.builtIn().findById("attention").orElseThrow();
		var group = new SpatialSelectorSession.InventoryGroup(kind, kind.name(), Status.READY, List.of(attention), attention, false);
		@Unmodifiable List<SpatialSelectorSession.InventoryRow<String>> rows = IntStream.range(0, 30).mapToObj(index ->
			new SpatialSelectorSession.InventoryRow<>(kind, "k" + index, "k" + index, 100L - index,
				kind == InventoryResourceKind.ITEM ? "minecraft:stone" : "minecraft:water", null, Status.READY, "opaque:" + index)).toList();
		f.pending = new SpatialSelectorSession.ContentProjection<>(f.fence, f.revision++, false, Status.READY, f.properties,
			new SpatialSelectorSession.InventoryPreview<>("inventory", Status.READY, rows, List.of(attention), attention, List.of(group)));
		f.openList(false);
		f.scroll(15);
		f.settle();
		var before = f.snapshot();
		assertEquals("k15", before.inventory().selectedKey());
		assertTrue(before.inventory().windowFirst() > 0, "exercise a noninitial row window");
		var originalWindow = paintedWindow(f.painter);
		assertTrue(originalWindow.size() > 1, "the selected row has neighbors that must return");
		@Unmodifiable List<Bounds> furniture = inventoryFurniture(f.painter);

		// The side hint is already focused, but cannot grow the title line until full stroke.
		f.side(f.backSign(), f.settings.stroke() - 1);
		f.frame(f.now + f.settings.effectiveBackDwellMillis());
		assertTrue(f.snapshot().inventoryView().backAffordance().focused());
		assertNull(f.snapshot().radial().dwellWindow());
		assertFalse(paintsBackProgress(f.style, listBackDraws(f.painter)));
		// Seed visible progress before crossing to Forward. A detached copy must not draw the old timer.
		f.move(f.backSign() * 2, 0, f.now + 1);
		f.frame(f.now + f.settings.effectiveBackDwellMillis() / 2);
		assertTrue(paintsBackProgress(f.style, listBackDraws(f.painter)), "the active list submitted progress before entry");
		f.side(-f.backSign(), f.settings.stroke() + 1);
		f.awaitIntentEntry();
		var item = f.menu();
		assertTrue(item.menuId().contains(":item:"), "Forward opens the selected resource menu");
		f.frame(f.now + 1);
		long firstItemFrame = f.now;
		var firstItemBack = listBackDraws(f.painter);
		f.frame(firstItemFrame + 80);
		var leavingBack = listBackDraws(f.painter);
		f.frame(firstItemFrame + 160);
		var settledBack = listBackDraws(f.painter);
		assertEquals(furniture, inventoryFurniture(f.painter), "panel, header and footer keep their geometry relative to the panel origin");
		assertItemClearOfEveryPaintedPanel(f, item.menuId(), "settled resource menu");
		assertEquals(List.of("k15"), paintedWindow(f.painter), "only the entered row is painted");
		assertEquals(List.of("k15"), f.painter.selectedRows);
		var retained = f.snapshot();
		assertEquals("k15", retained.inventoryView().retainedRowKey());
		assertEquals(kind, retained.inventoryView().rows().get(retained.inventoryView().selectedIndex()).resourceKind());
		assertEquals(before.inventory().entries(), retained.inventory().entries());
		assertEquals(before.inventory().windowStart(), retained.inventory().windowStart());

		var back = item.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		assertTrue(f.painter.paintedNodes.contains(back.id()), "the active resource's own radial Back title paints");
		assertTrue(f.painter.sectors.stream().anyMatch(sector -> sector.choice().id().equals(back.id())), "its radial Back sector paints");
		double bearing = Math.toRadians(back.startDegrees() + back.spanDegrees() / 2 + 30);
		double distance = f.settings.stroke() - 1;
		f.moveTo(item.origin().x() + Math.sin(bearing) * distance, item.origin().y() - Math.cos(bearing) * distance, f.now + 1);
		assertEquals(back.id(), f.snapshot().radial().focusId());
		assertNull(f.snapshot().radial().backFreeze(), "a row push cannot protect an off-axis Back touch");
		assertNull(f.snapshot().radial().dwellWindow(), "resource Back also requires a full stroke");
		f.move(2 * Math.sin(bearing), -2 * Math.cos(bearing), f.now + 1);
		long backStarted = f.now;
		f.frame(backStarted + f.settings.effectiveBackDwellMillis() / 2);
		@Unmodifiable List<Draw> resourceBack = f.painter.draws.stream().filter(draw -> draw.state().present()
			&& draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node && node.choice().id().equals(back.id())).toList();
		assertTrue(paintsBackProgress(f.style, resourceBack), "the active radial Back still submits its own timer");
		var duringResourceHover = listBackDraws(f.painter);
		f.frame(backStarted + f.settings.effectiveBackDwellMillis());
		f.settle();
		assertTrue(f.menu().menuId().endsWith(":inventory"), "the resource Back returns exactly one level");
		var returned = f.snapshot();
		assertEquals(before.inventory().entries(), returned.inventory().entries());
		assertEquals(before.inventory().selectedKey(), returned.inventory().selectedKey());
		assertEquals(before.inventory().windowStart(), returned.inventory().windowStart());
		assertEquals(before.inventory().direction(), returned.inventory().direction());
		assertNull(returned.inventoryView().retainedRowKey());
		assertEquals(originalWindow, paintedWindow(f.painter), "the original visible rows return in screen order");
		assertEquals(List.of("k15"), f.painter.selectedRows);
		assertEquals(furniture, inventoryFurniture(f.painter));
		var restoredBack = listBackDraws(f.painter);
		assertEquals(2, restoredBack.size());
		assertTrue(restoredBack.stream().allMatch(draw -> draw.state().present()));
		assertTrue(restoredBack.stream().anyMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackPaint),
			"the list Back title returns");
		assertTrue(restoredBack.stream().anyMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackSectorPaint),
			"the list Back semicircle returns");
		assertActiveListBackOutsidePanel(f);
		assertFalse(paintsBackProgress(f.style, restoredBack), "the old timer does not resume on return");
		assertAll("inactive list Back",
			() -> {
				if (reduced) assertTrue(firstItemBack.isEmpty(), "reduced motion immediately hides the exterior Back");
				else assertTrue(firstItemBack.stream().noneMatch(draw -> draw.state().present()), "any Back exit paint is detached");
			},
			() -> assertFalse(paintsBackProgress(f.style, leavingBack), "the formerly focused list Back does not submit stale progress"),
			() -> assertFalse(settledBack.stream().anyMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackPaint),
				"the list Back rectangle does not survive the finite exit"),
			() -> assertFalse(settledBack.stream().anyMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackSectorPaint),
				"the list Back semicircle does not survive the finite exit"),
			() -> assertTrue(duringResourceHover.isEmpty(), "item Back focus does not restore the hidden list Back"));
	}

	private static @NotNull @Unmodifiable List<@NotNull String> paintedWindow(@NotNull Painter painter) {
		// Batch order can legitimately put the retained row ahead of newly restored rows.
		return painter.draws.stream().map(Draw::state).filter(state -> state.data() instanceof SpatialOverlayRenderer.RowPaint)
			.sorted(Comparator.comparingDouble(state -> state.y()))
			.map(state -> ((SpatialOverlayRenderer.RowPaint) state.data()).row().key()).toList();
	}

	private static @Unmodifiable List<Draw> listBackDraws(Painter painter) {
		return painter.draws.stream().filter(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackPaint
			|| draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackSectorPaint).toList();
	}

	private static boolean paintsBackProgress(SpatialOverlayRenderer.Style style, @Unmodifiable List<Draw> draws)
		throws ReflectiveOperationException {
		for (Draw draw : draws) {
			if (draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackSectorPaint) continue;
			var layout = draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackPaint back ? back.frame() : draw.layout();
			var row = transformedBounds(draw, layout.left(), layout.bottom() - 2, layout.right(), layout.bottom() - 1);
			var graphics = new RecordingWheelGraphics();
			var nativePainter = SpatialOverlayRenderer.nativePainter(graphics, new RecordingWheelGraphics.MarkerFont());
			nativePainter.paint(draw.state(), draw.layout(), style);
			nativePainter.finish();
			for (var batch : graphics.batches()) {
				var vertices = batch.vertices();
				for (int start = 0; start + 3 < vertices.size(); start += 4) {
					var quad = vertices.subList(start, start + 4);
					double top = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).min().orElseThrow();
					double bottom = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).max().orElseThrow();
					double left = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::x).min().orElseThrow();
					double right = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::x).max().orElseThrow();
					// Rest paints the same row. Only a mark wider than one fifth of the frame is live growth.
					if (Math.abs(top - row.top()) < 1e-3 && Math.abs(bottom - row.bottom()) < 1e-3
						&& right - left > (row.right() - row.left()) * 0.2 + 1e-3) return true;
				}
			}
		}
		return false;
	}

	private static @Unmodifiable List<Bounds> inventoryFurniture(Painter painter) {
		var panel = inventoryLayer(painter, SpatialOverlayRenderer.PanelPaint.class);
		var panelBox = (SpatialOverlayRenderer.PanelPaint) panel.data();
		var header = inventoryLayer(painter, SpatialOverlayRenderer.HeaderPaint.class);
		var headerBox = (SpatialOverlayRenderer.HeaderPaint) header.data();
		var footer = inventoryLayer(painter, SpatialOverlayRenderer.FooterPaint.class);
		var footerBox = (SpatialOverlayRenderer.FooterPaint) footer.data();
		return List.of(inventoryBounds(panel, panel, panelBox.width(), panelBox.height()),
			inventoryBounds(header, panel, headerBox.width(), headerBox.height()),
			inventoryBounds(footer, panel, footerBox.width(), footerBox.height()));
	}

	private static SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>
		inventoryLayer(Painter painter, Class<? extends SpatialOverlayRenderer.Paint> type) {
		return painter.draws.stream().map(Draw::state).filter(state -> state.present() && type.isInstance(state.data()))
			.findFirst().orElseThrow(() -> new AssertionError("missing retained " + type.getSimpleName()));
	}

	private static Bounds inventoryBounds(
		SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> state,
		SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint> panel,
		double width, double height) {
		double x = state.x() - panel.x(), y = state.y() - panel.y();
		double halfWidth = width * state.scale() / 2, halfHeight = height * state.scale() / 2;
		return new Bounds(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
	}

	@ParameterizedTest
	@CsvSource({"false", "true"})
	void centeredListResizeAndScaleHandoffPreserveKeyWithoutProjectionTravel(boolean reduced) {
		var f = new Fixture(1000, 700, reduced, 0);
		f.openList(false); f.scroll(15); f.assertSelected(15);
		f.resize(320, 240); f.settle();
		assertEquals(List.of(f.snapshot().radial().pointer()), f.snapshot().radial().trail(), "resize alignment begins a fresh epoch");
		f.assertSelected(15);
		f.move(0, 14, f.now + 1);
		f.moveToOption(18); f.assertSelected(18);
		f.moveToOption(12); f.assertSelected(12);
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void itemReturnThenResizePreservesAbsoluteSelectionAcrossBothDirections(boolean reduced, boolean leftEntry) {
		var f = new Fixture(1000, 700, reduced, 0);
		f.openList(false, leftEntry); f.scroll(15); f.assertSelected(15);
		assertEquals(leftEntry ? InventoryListModel.Side.LEFT : InventoryListModel.Side.RIGHT, f.snapshot().inventory().direction().forward());
		double forward = f.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		f.side(forward, f.settings.stroke() + 1);
		f.awaitIntentEntry();
		assertTrue(f.menu().menuId().contains(":item:"));
		f.settle();
		var item = f.menu();
		var back = item.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		var pointer = f.snapshot().radial().pointer();
		f.move(item.origin().x() - forward * 400 - pointer.x(), item.origin().y() - pointer.y(), f.now + 1);
		assertEquals(back.id(), f.snapshot().radial().focusId());
		f.frame(f.now + f.settings.effectiveBackDwellMillis());
		assertTrue(f.menu().menuId().endsWith(":inventory"), "Back returns exactly one level");
		f.settle(); f.assertSelected(15);
		var beforeResize = f.snapshot();
		f.resize(320, 240); f.settle();
		assertEquals(beforeResize.inventory().entries(), f.snapshot().inventory().entries());
		assertEquals(beforeResize.inventory().selectedKey(), f.snapshot().inventory().selectedKey());
		assertEquals(beforeResize.inventory().direction(), f.snapshot().inventory().direction());
		@NotNull SpatialInventoryView resized = f.snapshot().inventoryView();
		assertTrue(f.geometry.layout(resized).visibleFraction(resized.selectedIndex()) > 0, "rewindowing keeps the key visible");
		assertEquals(List.of("k15"), f.painter.selectedRows);
		assertEquals(List.of(f.snapshot().radial().pointer()), f.snapshot().radial().trail(), "correction starts a fresh seed without a joining stroke");
		assertNull(f.snapshot().radial().dwellWindow(), "projection does not advance Back");
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		f.moveToOption(18);
		f.frame(f.now + 1); f.frame(f.now + 16);
		int downIndex = f.snapshot().inventory().selectedIndex();
		List<String> downPaint = List.copyOf(f.painter.selectedRows);
		String downMenu = f.menu().menuId();
		f.moveToOption(12);
		f.frame(f.now + 1); f.frame(f.now + 16);
		int upIndex = f.snapshot().inventory().selectedIndex();
		List<String> upPaint = List.copyOf(f.painter.selectedRows);
		String upMenu = f.menu().menuId();
		assertAll(
			() -> assertTrue(downMenu.endsWith(":inventory"), "vertical-only movement must not enter an item because resize made the axis unreachable"),
			() -> assertTrue(upMenu.endsWith(":inventory"), "vertical-only reversal remains list input"),
			() -> assertEquals(18, downIndex, "absolute screen Y selects the full-list option"),
			() -> assertEquals(List.of("k18"), downPaint, "paint must follow the down selection"),
			() -> assertEquals(12, upIndex, "reverse travel must select above the middle without overshoot debt"),
			() -> assertEquals(List.of("k12"), upPaint));
	}

	@ParameterizedTest
	@CsvSource({
		"false, false, 0, 18, 320, 240",
		"true, false, 0, 18, 320, 240",
		"false, true, 7, 18, 320, 240",
		"true, true, 7, 18, 320, 240",
		"false, false, 0, 30, 200, 160",
		"true, false, 7, 30, 200, 160"})
	void listUserReturnKeepsThePointerAtTheTriggerAndMovesTheParentCentreThere(
		boolean hover, boolean reduced, int properties, int deadzone, int width, int height) {
		var f = new Fixture(width, height, reduced, properties, deadzone, hover);
		f.openList(true);
		f.leaveListBySideBack();
		var trigger = f.snapshot().radial().pointer();
		f.settle();
		var returned = f.snapshot().radial();
		assertTrue(f.menu().menuId().endsWith(":content"), "exactly one level returns to Content");
		assertFalse(f.snapshot().inventory().open());
		assertEquals(trigger, returned.pointer(), "the user return leaves the pointer at the trigger");
		assertEquals(trigger, f.menu().origin(), "the returned parent is rigidly translated to the pointer");
		assertNull(returned.focusId(), "the shared centre is inside the frozen deadzone");
		assertEquals(List.of(returned.pointer()), returned.trail(), "the return seeds exactly one point");
		f.frame(f.now + f.settings.dwellMillis() * 3);
		assertTrue(f.menu().menuId().endsWith(":content"), "stationary frames cannot reopen the list or navigate");
		assertFalse(f.snapshot().inventory().open());
		assertNull(f.snapshot().radial().dwellWindow(), "stationary frames do not rearm Back");
		assertInstanceOf(SelectorIntent.None.class, f.session.releaseIntent(f.now + 1),
			"the deadzone release abandons instead of repeating the previous direction");
		assertFalse(f.session.snapshot().active());
	}

	@ParameterizedTest
	@CsvSource({"false, false", "true, false", "false, true", "true, true"})
	void listUserReturnNeverResolvesThroughTheOldCircumferencePlacement(boolean hover, boolean reduced) {
		var f = new Fixture(1000, 700, reduced, 0, SpatialSelectorSettings.DEFAULT_DEADZONE, hover);
		f.openList(true);
		f.resize(320, 240);
		f.settle();
		f.leaveListBySideBack();
		var trigger = f.snapshot().radial().pointer();
		assertTrue(f.menu().menuId().endsWith(":content"));
		assertFalse(f.snapshot().inventory().open());
		var returned = f.snapshot().radial();
		assertEquals(trigger, returned.pointer(), "the user return leaves the pointer at the trigger");
		assertEquals(trigger, f.menu().origin(), "the parent is already at the pointer, not a pending circumference");
		assertNull(returned.focusId());
		assertEquals(List.of(returned.pointer()), returned.trail(), "no deferred placement stroke is appended");
		f.settle();
		var settled = f.snapshot().radial();
		assertEquals(trigger, settled.pointer(), "no deferred placement target is chased");
		assertNull(f.snapshot().radial().dwellWindow());
		assertInstanceOf(SelectorIntent.None.class, f.session.releaseIntent(f.now + 1));
		assertFalse(f.session.snapshot().active());
	}

	@Test
	void freshPhysicalMovementAfterAListUserReturnContinuesFromTheReturnedCentre() {
		var f = new Fixture(1000, 700, false, 0, SpatialSelectorSettings.DEFAULT_DEADZONE, false);
		f.openList(true);
		f.resize(320, 240);
		f.settle();
		f.leaveListBySideBack();
		var trigger = f.snapshot().radial().pointer();
		assertTrue(f.menu().menuId().endsWith(":content"));
		assertEquals(trigger, f.snapshot().radial().pointer());
		f.move(10, 0, f.now + 1);
		var expected = f.snapshot().viewport().confine(new SpatialController.Point(trigger.x() + 10.0, trigger.y()));
		assertEquals(expected, f.snapshot().radial().pointer(),
			"fresh physical movement continues from the returned centre");
	}

	@ParameterizedTest
	@CsvSource({"false, 0", "true, 7"})
	void returnedCentreReopensTheListOnlyAfterAFullDeliberateStrokeAndDwell(boolean hover, int properties) {
		var f = new Fixture(320, 240, false, properties, 18, hover);
		f.openList(true);
		f.leaveListBySideBack();
		f.settle();
		var parent = f.menu();
		assertNull(f.snapshot().radial().focusId(), "precondition: the return sits inside the deadzone");
		double bearing = f.inventorySlotBearing(parent);
		double radians = Math.toRadians(bearing);
		double stroke = f.settings.stroke();
		f.moveTo(parent.origin().x() + Math.sin(radians) * (stroke - 1.0),
			parent.origin().y() - Math.cos(radians) * (stroke - 1.0), f.now + 1);
		f.frame(f.now + f.settings.dwellMillis() + 1);
		assertTrue(f.menu().menuId().endsWith(":content"), "a partial new stroke cannot pay the pop's fresh-stroke fence");
		assertFalse(f.snapshot().inventory().open());
		f.moveTo(parent.origin().x() + Math.sin(radians) * (stroke + 1.0),
			parent.origin().y() - Math.cos(radians) * (stroke + 1.0), f.now + 1);
		f.frame(f.now + f.settings.dwellMillis() + 1);
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		assertTrue(f.snapshot().inventory().open(), "a full deliberate stroke plus dwell reopens the list");
	}

	@ParameterizedTest
	@CsvSource({"false", "true"})
	void offContentIntentKeepsOrdinaryRowsAndNoForwardOrRetainedKey(boolean leftEntry) {
		@NotNull Fixture f = new Fixture(320, 240, false, 0, SpatialSelectorSettings.DEFAULT_DEADZONE, false, false);
		f.openList(false, leftEntry);
		var view = f.snapshot().inventoryView();
		assertNull(view.retainedRowKey());
		assertFalse(view.forwardAvailable(), "OFF has no item Forward entry or hint");
		assertTrue(view.selectedRowCommittable(), "direct release is still eligible under OFF");
		double forward = f.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		f.side(forward, f.settings.stroke() + 1);
		f.frame(f.now + f.settings.dwellMillis());
		assertTrue(f.menu().menuId().endsWith(":inventory"), "the frozen OFF toggle keeps Forward inert");
		assertFalse(f.snapshot().inventoryView().mapping().intentFocused());
		assertTrue(f.painter.draws.stream().noneMatch(draw -> draw.state().data() instanceof SpatialOverlayRenderer.InventoryIntentPaint));
		@NotNull var rail = (SpatialOverlayRenderer.InventoryRailPaint) inventoryLayer(f.painter, SpatialOverlayRenderer.InventoryRailPaint.class).data();
		assertEquals(forward * f.geometry.width() / 2, leftEntry ? rail.left() : rail.right(), 1e-8,
			"the disabled side has no exterior track segment");
		assertEquals(forward * f.geometry.width() / 2, rail.markX(), 1e-8);
		f.moveToOption(9);
		f.frame(f.now);
		f.assertDirectRow(9);
		@NotNull var intent = assertInstanceOf(SelectorIntent.SelectInventory.class, f.session.releaseIntent(f.now + 1));
		assertEquals("opaque:k9", intent.reference(), "the disabled side cannot freeze mouse Y");
		assertEquals("attention", intent.itemType().id());
	}

	@Test
	void itemClearanceUpdatesRepositionTheActiveItemMenuWithoutPointerOrTrailTravel() {
		var f = new Fixture(320, 240, false, 3, SpatialSelectorSettings.DEFAULT_DEADZONE, false);
		f.openList(false);
		double forward = f.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		f.side(forward, f.settings.stroke() + 1);
		f.awaitIntentEntry();
		var item = f.menu();
		assertTrue(item.menuId().contains(":item:"));
		double axis = f.snapshot().inventory().axisX();
		double rowAnchorY = item.parentOrigin().y();
		assertEquals(f.snapshot().inventoryView().selectedRowCenterY(), rowAnchorY, 1e-9,
			"the selected row is the frozen return anchor");
		assertEquals(List.of(item.origin()), f.snapshot().radial().trail(),
			"entry seeds only the item origin without a joining stroke");
		var before = f.snapshot().radial();

		f.session.updateItemClearance(140, f.now + 1);

		var moved = f.menu();
		assertTrue(moved.menuId().contains(":item:"));
		assertEquals(axis + forward * (f.geometry.width() / 2 + 140), moved.origin().x(), 1e-9);
		assertEquals(rowAnchorY + 140, moved.origin().y(), 1e-9,
			"the updated clearance moves the origin down by the same amount");
		assertEquals(item.parentOrigin(), moved.parentOrigin(), "the frozen row anchor is kept");
		var after = f.snapshot().radial();
		assertEquals(before.pointer(), after.pointer(), "a pure metric update moves no pointer");
		assertEquals(before.trail(), after.trail(), "a pure metric update adds no trail");
		assertNull(after.dwellWindow());
	}

	@Test
	void boundedDetachedDisplayProjectionIsReusedAcrossScrollAndRemeasureButInvalidatedForChangedText() {
		var f = new Fixture(1600, 1000, true, 0, 18, false, false, 0.30, 0.60);
		f.openList(false);
		int projected = f.displayProjections;
		assertEquals(f.snapshot().inventoryView().rows().size(), projected, "one projection per bounded discovered row");
		double beforeWidth = f.geometry.width();
		f.scroll(15); f.prepareGeometry(); f.frame(f.now + 1);
		assertEquals(projected, f.displayProjections, "scrolling and repeated font measurement never call item display providers");
		var before = f.snapshot();
		var changed = new SpatialSelectorSession.InventoryRow<String>("k0",
			"A changed detached display name that has enough characters to fill the available GUI width", 100L,
			"minecraft:stone", Status.READY, "opaque:k0");
		f.pending = f.projection(List.of(changed)); f.frame(f.now + 1);
		assertEquals(projected + 1, f.displayProjections, "only the changed display identity is detached again");
		assertTrue(f.geometry.width() > beforeWidth);
		assertTrue(f.geometry.width() <= 480);
		assertEquals(before.inventory().selectedKey(), f.snapshot().inventory().selectedKey());
		assertEquals(before.radial().pointer(), f.snapshot().radial().pointer());
		assertEquals(before.radial().trail(), f.snapshot().radial().trail());
		assertTrue(f.menu().menuId().endsWith(":inventory"), "content remeasurement is never navigation input");
	}

	@Test
	void guiScaleHandoffAtAnUnchangedNativeWindowPreparesCapacityWithoutSyntheticInput() {
		var f = new Fixture(1000, 700, true, 0, 18, false, true, 0.30, 0.60);
		f.openList(false); f.scroll(15); f.settle();
		var before = f.snapshot();
		var oldNative = f.nativeFrame;
		f.nativeFrame = new NativeSelectorInput.Frame(7, oldNative.windowWidth(), oldNative.windowHeight(),
			500, 350, true, false, true);
		f.input.synchronize(f.nativeFrame); f.input.prime(f.rawX, f.rawY, f.nativeFrame);
		f.frame(f.now + 1);
		var after = f.snapshot();
		assertEquals(before.inventory().entries(), after.inventory().entries());
		assertEquals(before.inventory().selectedKey(), after.inventory().selectedKey());
		assertEquals(List.of(after.radial().pointer()), after.radial().trail(), "scale alignment resets the trail epoch");
		assertTrue(f.menu().menuId().endsWith(":inventory"));
		assertTrue(f.geometry.width() <= 150, "the content width respects the scaled viewport budget");
		assertTrue(after.inventoryView().visibleRows() < before.inventoryView().visibleRows());
		f.move(0, 14, f.now + 1);
		f.moveToOption(16);
		assertEquals("k16", f.snapshot().inventory().selectedKey(), "the first real scaled sample moves exactly one row");
	}

	@Test
	void activeListGeometryRefreshPreservesTheRunningBackTimerAndFractionalWheelInput() {
		@NotNull Fixture f = new Fixture(1000, 700, true, 0, 18, true);
		f.openList(false);
		f.scroll(0.75);
		f.frame(f.now);
		f.assertDirectRow(1);
		assertEquals(0.75 * f.pointerStep(), f.painter.mappedPointerY(), 1e-8);
		f.resize(640, 360);
		assertEquals(0.75 * f.pointerStep(), f.painter.mappedPointerY(), 1e-8, "resize rescales the unsnapped position");
		f.scroll(0.25);
		f.frame(f.now);
		f.assertDirectRow(1);
		assertEquals(f.pointerStep(), f.painter.mappedPointerY(), 1e-8, "the next fraction continues from the pre-resize position");
		f.side(f.backSign(), f.settings.stroke() + 1);
		long started = f.now;
		f.frame(started + f.settings.effectiveBackDwellMillis() / 2);
		var before = f.snapshot();
		assertEquals(new SpatialController.DwellWindow(f.menu().menuId() + ":back", started,
			f.settings.effectiveBackDwellMillis()), before.radial().dwellWindow());
		var next = SpatialSelectorSession.ListGeometry.fromMetrics(SpatialInventoryLayout.measure(640, 360, 12, 1),
			f.geometry.childClearance());
		f.session.updateListGeometry(next, f.now);
		var after = f.session.snapshot();
		assertEquals(before.radial(), after.radial(), "font/capacity changes add neither input nor Back timer progress");
		assertEquals(before.inventory().selectedKey(), after.inventory().selectedKey());
		assertEquals(before.inventory().entries(), after.inventory().entries());
		assertTrue(after.inventoryView().backAffordance().focused());
		assertTrue(after.inventoryView().visibleRows() < before.inventoryView().visibleRows());
		f.session.tick(started + f.settings.effectiveBackDwellMillis());
		assertTrue(f.session.snapshot().radial().menus().getLast().menuId().endsWith(":content"),
			"relayout does not restart or fire the established running list Back timer");
	}

	@ParameterizedTest
	@CsvSource({"90, 0, true", "110, 4, true", "90, 0, false", "110, 4, false"})
	void sameWidthDiscoveryKeepsTheEnteredRowAtTheReturnAnchorThroughoutGrowth(
		int quantity, int expectedIndex, boolean settleMenu) {
		@NotNull Fixture f = new Fixture(1600, 1000, false, 0);
		f.painter.localizedInventoryLabels = true;
		SpatialSelectorSession.@NotNull ContentProjection<@NotNull String> initial = f.projection(List.of(f.row("k0", 100)));
		f.pending = new SpatialSelectorSession.ContentProjection<>(initial.fence(), initial.revision(), true,
			initial.status(), initial.properties(), initial.inventory());
		f.frame(f.now + 1);
		f.openList(false); // The list is settled in both cases.
		f.side(-f.backSign(), f.settings.stroke() + 1);
		f.awaitIntentEntry();
		if (settleMenu) f.settle(); // Otherwise discovery arrives before the first child paint.
		assertEquals(1, f.snapshot().inventory().entries().size());
		assertEquals("k0", f.snapshot().inventoryView().retainedRowKey());
		SpatialController.@NotNull Point anchor = f.menu().parentOrigin();
		double width = f.geometry.width();
		double original = paintedRowY(f.painter, "k0");
		f.pending = f.projection(IntStream.rangeClosed(1, 4).mapToObj(index -> f.row("k" + index, quantity + index)).toList());
		long changed = f.now + 1;
		@NotNull List<@NotNull Double> offsets = new ArrayList<>();
		for (long elapsed : new long @NotNull @Unmodifiable [] {0, 80, 160}) {
			f.frame(changed + elapsed);
			SpatialSelectorSession.@NotNull Snapshot state = f.snapshot();
			assertEquals(5, state.inventory().entries().size());
			assertEquals(expectedIndex, state.inventory().selectedIndex(), "exercise growth both above and below the retained key");
			assertEquals(width, f.geometry.width(), "a width relayout must not mask a stale panel center");
			assertEquals(anchor, f.menu().parentOrigin());
			assertEquals(List.of("k0"), paintedWindow(f.painter));
			assertEquals(state.viewport().centerX() + state.viewport().viewX() + anchor.x(),
				inventoryLayer(f.painter, SpatialOverlayRenderer.RowPaint.class).x(), 1e-8);
			double projected = state.viewport().centerY() + state.viewport().viewY() + anchor.y();
			if (settleMenu) assertEquals(original, projected, 1e-8);
			offsets.add(paintedRowY(f.painter, "k0") - projected);
		}
		assertTrue(offsets.stream().allMatch((@NotNull Double offset) -> Math.abs(offset) <= 1e-8),
			() -> "painted row Y minus projected return anchor at +0/80/160 ms: " + offsets);
	}

	@ParameterizedTest
	@CsvSource({"false", "true"})
	void quantityShrinkAndDiscoveryKeepEveryPaintedPanelClearOfTheActiveItemInBothDirections(boolean leftEntry) {
		var f = new Fixture(1600, 1000, false, 0);
		f.painter.localizedInventoryLabels = true;
		var initial = f.projection(List.of(f.row("k0", Long.MAX_VALUE)));
		f.pending = new SpatialSelectorSession.ContentProjection<>(initial.fence(), initial.revision(), true,
			initial.status(), initial.properties(), initial.inventory());
		f.frame(f.now + 1);
		f.openList(false, leftEntry);
		f.side(leftEntry ? -1 : 1, f.settings.stroke() + 1);
		f.awaitIntentEntry();
		f.settle();
		var before = f.snapshot();
		String item = f.menu().menuId();
		assertTrue(item.contains(":item:"));
		assertEquals("k0", before.inventoryView().retainedRowKey());
		double wide = f.geometry.width();
		assertItemClearOfEveryPaintedPanel(f, item, "old settled");

		// A legal sparse update shrinks the quantity and discovers a second row
		// in the same tick, changing both natural width and panel row count.
		f.pending = f.projection(List.of(f.row("k0", 1), f.row("k1", 1)));
		long changed = f.now + 1;
		for (long elapsed : new long[] {0, 80, 160}) {
			f.frame(changed + elapsed);
			var after = f.snapshot();
			assertEquals(item, f.menu().menuId());
			assertEquals(before.inventory().selectedKey(), after.inventory().selectedKey());
			assertEquals(before.inventoryView().retainedRowKey(), after.inventoryView().retainedRowKey());
			assertEquals(before.inventoryView().selectedRowCenterY(), after.inventoryView().selectedRowCenterY());
			assertEquals(before.radial().pointer(), after.radial().pointer(), "item content relayout moves no pointer");
			assertEquals(before.radial().trail(), after.radial().trail(), "content relayout is not physical input");
			assertEquals(2, after.inventory().entries().size());
			assertTrue(f.geometry.width() < wide, "the shared content width genuinely shrinks instead of retaining old clearance width");
			assertItemClearOfEveryPaintedPanel(f, item, "content shrink at " + elapsed);
		}
		var finalPanel = f.painter.draws.stream().filter(draw -> draw.state().present()
			&& draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint).findFirst().orElseThrow();
		assertEquals(f.geometry.width(), ((SpatialOverlayRenderer.PanelPaint) finalPanel.state().data()).width(),
			"the settled painted surface uses the new shared width, not a permanently cached long quantity");
	}

	@ParameterizedTest
	@CsvSource({"false, false", "false, true", "true, false", "true, true"})
	void resizingAnActiveItemRetainsItsFrozenRowAndUsesTheNewPanelEdgeInBothDirections(boolean leftEntry, boolean reduced) {
		var f = new Fixture(1000, 700, reduced, 0, 18, false, true, 0.65, 0.85);
		f.painter.localizedInventoryLabels = true;
		publishLongNames(f);
		f.openList(false, leftEntry); f.scroll(15); f.settle();
		double forward = leftEntry ? -1 : 1;
		f.side(forward, f.settings.stroke() + 1); f.awaitIntentEntry(); f.settle();
		var before = f.snapshot();
		String item = f.menu().menuId();
		double anchor = before.inventoryView().selectedRowCenterY();
		f.resize(320, 240);
		var after = f.snapshot();
		assertEquals(item, f.menu().menuId(), "resize never navigates or changes the entered item");
		assertEquals(before.inventory().selectedKey(), after.inventory().selectedKey());
		assertEquals(before.inventory().entries(), after.inventory().entries());
		assertEquals("k15", after.inventoryView().retainedRowKey());
		assertEquals(anchor, after.inventoryView().selectedRowCenterY());
		assertEquals(before.radial().trail(), after.radial().trail());
		var layout = SpatialOverlayRenderer.inventoryLayout(after.inventoryView(), 320, 240, f.painter.lineHeight(), f.style, f.painter::width);
		assertEquals(208, layout.width(), "resized paint and item placement use the custom held width");
		assertEquals(6, after.inventoryView().visibleRows(), "the custom held height fits six rows between equal bands");
		assertEquals(anchor, layout.rowCenterY(after.inventory().selectedIndex()) - 120, 1e-9);
		double clearance = f.geometry.childClearance();
		assertEquals(anchor + clearance, f.menu().origin().y(), 1e-9,
			"resize applies the same downward offset to the frozen row anchor");
		assertEquals(anchor, f.menu().parentOrigin().y(), 1e-9, "the frozen row anchor remains the return point");
		assertEquals(after.inventory().axisX(), f.menu().parentOrigin().x(), 1e-9);
		assertEquals(clearance, forward * (f.menu().origin().x() - after.inventory().axisX()) - layout.width() / 2.0,
			1e-9, "the horizontal clearance remains measured from the resized panel edge");
		assertEquals(layout.width() / 2 + clearance,
			forward * (f.menu().origin().x() - after.inventory().axisX()), 1e-9,
			"the child and painter consume the same newly measured content edge");
		assertEquals(List.of("k15"), f.painter.selectedRows, "only the frozen entered row paints");
		f.settle();
		assertEquals(item, f.menu().menuId());
		assertSharedInventoryPanel(f);
		assertItemClearOfEveryPaintedPanel(f, item, "resized custom dimensions");
	}

	@ParameterizedTest
	@CsvSource({"false, 4", "true, 4", "false, 40", "true, 40"})
	void inventoryForwardPlacementKeepsTheStrokeFlooredItemClearOnBothResizeDirections(boolean leftEntry, int backLength) {
		var f = new Fixture(1000, 700, false, 0, 60, false, true, 0.65, 0.85, preferences -> {
			preferences.setStroke(80);
			preferences.setSubmenuRadiusScale(new BigDecimal("1.5"));
			preferences.setDwellMillis(300); // Let the selected Back frame settle before a dwell can return.
		});
		f.painter.localizedInventoryLabels = true;
		f.painter.itemBackLabel = Component.literal("B".repeat(backLength));
		publishLongNames(f);
		f.openList(false, leftEntry);
		f.scroll(15);
		f.settle();
		double forward = leftEntry ? -1 : 1;
		assertEquals(-forward, f.backSign(), "the reached inventory list has the requested orientation");
		f.side(forward, f.settings.stroke() + 1);
		f.awaitIntentEntry();
		f.settle();
		String item = f.menu().menuId();
		assertTrue(item.contains(":item:"), "real Forward stroke opens the row's item submenu");
		assertFlooredItemFrame(f, item, forward, 111, "wide resting");

		// Editing the next hold's settings cannot change the currently painted/item clearance basis.
		f.preferences.setStroke(100);
		f.preferences.setSubmenuRadiusScale(new BigDecimal("2.0"));
		assertFlooredItemResize(f, item, forward, 320, 240, 92);

		var menu = f.menu();
		var back = menu.choices().stream().filter(SpatialController.ChoiceView::back).findFirst().orElseThrow();
		f.moveTo(menu.origin().x() - forward * 100, menu.origin().y(), f.now + 1);
		assertEquals(back.id(), f.snapshot().radial().focusId(), "the physical stroke faces the panel-side Back sector");
		f.settle();
		assertTrue(f.painter.nodes.stream().anyMatch(node -> node.choice().id().equals(back.id()) && node.selected()),
			"check clearance against the enlarged, pushed Back frame, not just its resting text");
		assertFlooredItemFrame(f, item, forward, 92, "shrunk, selected Back");

		// Grow with the pointer stationary on Back. Moving it to the origin would submit a physical Back turn.
		assertFlooredItemResize(f, item, forward, 1000, 700, 111);
	}

	private static void assertFlooredItemResize(Fixture f, String item, double forward, int width, int height, double outer) {
		var rowAnchor = f.menu().parentOrigin();
		f.resize(width, height);
		long resized = f.now;
		String phase = width + "x" + height + " resize";
		assertFlooredItemFrame(f, item, forward, outer, phase + " first");
		double firstViewX = f.snapshot().viewport().viewX();
		double centeredViewX = -f.menu().origin().x();
		f.frame(resized + 80);
		double midViewX = f.snapshot().viewport().viewX();
		assertTrue(midViewX > Math.min(firstViewX, centeredViewX) && midViewX < Math.max(firstViewX, centeredViewX),
			phase + ": the intermediate frame is actually panning");
		assertFlooredItemFrame(f, item, forward, outer, phase + " intermediate");
		f.frame(resized + 160);
		assertEquals(centeredViewX, f.snapshot().viewport().viewX(), 1e-9, phase + ": settled pan centers the item menu");
		assertEquals(rowAnchor, f.menu().parentOrigin(), phase + ": the row anchor stays fixed");
		assertFlooredItemFrame(f, item, forward, outer, phase + " settled");
	}

	private static void assertFlooredItemFrame(Fixture f, String item, double forward, double expectedOuter, String phase) {
		assertEquals(item, f.menu().menuId(), phase + ": resize is not navigation");
		assertEquals("k15", f.snapshot().inventoryView().retainedRowKey(), phase + ": the item stays row-anchored");
		assertItemClearOfEveryPaintedPanel(f, item, phase);
		@Unmodifiable List<Draw> draws = f.painter.draws.stream()
			.filter(draw -> draw.state().present() && draw.state().key().owner().equals(item)).toList();
		var guide = draws.stream().filter(draw -> draw.state().data() instanceof SpatialOverlayRenderer.GuidePaint)
			.findFirst().orElseThrow().state();
		var panel = f.painter.draws.stream().filter(draw -> draw.state().present()
			&& draw.state().data() instanceof SpatialOverlayRenderer.PanelPaint).findFirst().orElseThrow().state();
		double width = ((SpatialOverlayRenderer.PanelPaint) panel.data()).width() * panel.scale();
		double panelEdge = panel.x() + forward * width / 2;
		assertTrue(forward * (guide.x() - panelEdge) >= expectedOuter - 1e-9,
			phase + ": edge-to-centre room must cover the new outer radius in the forward direction");
		var back = draws.stream().filter(draw -> draw.state().data() instanceof SpatialOverlayRenderer.NodePaint node
			&& node.choice().back()).findFirst().orElseThrow();
		assertEquals(f.painter.itemBackLabel, ((SpatialOverlayRenderer.NodePaint) back.state().data()).label(),
			phase + ": placement and painting use the same measured Back label");
		var title = back.layout();
		var bounds = transformedBounds(back, title.left(), title.top(), title.right(), title.bottom());
		double nearBackEdge = forward > 0 ? bounds.left() : bounds.right();
		assertTrue(forward * (nearBackEdge - panelEdge) > 0, phase + ": the actual Back rectangle clears the forward edge");
		@Unmodifiable List<SpatialOverlayTransitions.State<SpatialOverlayRenderer.VisualKey, SpatialOverlayRenderer.Paint>> sectors =
			draws.stream().map(Draw::state).filter(state -> state.data() instanceof SpatialOverlayRenderer.SectorPaint).toList();
		assertEquals(2, sectors.size(), "the item action and its Back both paint sectors");
		for (var state : sectors) {
			assertEquals(expectedOuter, ((SpatialOverlayRenderer.SectorPaint) state.data()).radius(), 1e-9, phase);
			assertEquals(guide.x(), state.x(), 1e-9, phase);
			assertEquals(guide.y(), state.y(), 1e-9, phase);
		}
		@Unmodifiable List<SpatialOverlayRenderer.GuideLine> boundaries = ((SpatialOverlayRenderer.GuidePaint) guide.data()).boundaries();
		assertEquals(2, boundaries.size(), phase + ": the item guide paints both shared edges");
		for (var edge : boundaries) {
			assertEquals(60, Math.hypot(edge.x1(), edge.y1()), 1e-9, phase + ": frozen deadzone");
			assertEquals(expectedOuter, Math.hypot(edge.x2(), edge.y2()), 1e-9, phase + ": the divider reaches the underlay edge");
		}
	}

	@Test
	void contentAndRootAncestorsKeepTheirBreadcrumbsWhileTheItemSubmenuKeepsTheListPanel() {
		var f = new Fixture(320, 240, true, 3, 18, false);
		f.openList(false);
		f.frame(f.now + 1);

		var menus = f.snapshot().radial().menus();
		assertEquals(3, menus.size());
		assertNull(menus.get(0).entryChoiceId(), "the root has no parent entry");
		assertEquals("content", menus.get(1).entryChoiceId());
		String inventoryId = menus.get(2).menuId();
		assertEquals(inventoryId, menus.get(2).entryChoiceId(), "the list surface records the content entry that opened it");
		String contentBack = menus.get(1).choices().stream().filter(SpatialController.ChoiceView::back)
			.findFirst().orElseThrow().id();

		assertTrue(f.painter.paintedNodes.contains("content"), "the root keeps only its content breadcrumb");
		assertTrue(f.painter.paintedNodes.contains(inventoryId), "the content keeps its inventory breadcrumb");
		assertFalse(f.painter.paintedNodes.contains(contentBack), "inactive Details does not show its radial Back title");
		assertTrue(f.painter.sectors.stream().noneMatch(sector -> sector.choice().id().equals(contentBack)),
			"inactive Details does not show its radial Back underlay");
		assertTrue(f.painter.draws.stream().anyMatch(draw -> draw.state().present()
			&& draw.state().data() instanceof SpatialOverlayRenderer.InventoryBackPaint),
			"the active list's separate Back title is unaffected");
		assertTrue(f.painter.paintedNodes.stream().noneMatch(id -> id.contains(":property:")),
			"hidden content options are not planned");
		assertTrue(f.painter.paintedNodes.stream().noneMatch(id -> List.of("danger", "precise", "intent", "settings",
			"cancel-marker", "reserved-ne", "reserved-se").contains(id)), "hidden root options are not planned");
		assertEquals(3, menus.get(1).choices().stream().filter(choice -> choice.id().contains(":property:")).count(),
			"the logical content choices are never removed");

		double forward = f.snapshot().inventory().direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		f.side(forward, f.settings.stroke() + 1);
		f.awaitIntentEntry();
		f.settle();
		assertTrue(f.menu().menuId().contains(":item:"), "Intent opens the item submenu after dwell");
		f.frame(f.now + 1);
		assertEquals(List.of("k0"), f.painter.selectedRows, "the inventory list stays painted under the item submenu");
		assertTrue(f.painter.rows.stream().allMatch(row -> row.outlineColor() == null),
			"the retained item row does not advertise a direct list release");
		assertTrue(f.painter.paintedNodes.contains(inventoryId), "the content ancestor keeps its inventory breadcrumb");
		assertFalse(f.painter.paintedNodes.contains(contentBack), "Details stays inactive beneath the item's radial submenu");
		assertTrue(f.painter.paintedNodes.stream().noneMatch(id -> id.contains(":property:")));
		assertEquals(3, f.snapshot().radial().menus().get(1).choices().stream()
			.filter(choice -> choice.id().contains(":property:")).count(), "navigation remains complete");
	}
}
