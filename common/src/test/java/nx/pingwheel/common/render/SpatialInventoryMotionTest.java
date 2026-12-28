package nx.pingwheel.common.render;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.StringSplitter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.render.SpatialInventoryTextFade.Snapshot;
import nx.pingwheel.common.render.SpatialInventoryView.Row;
import nx.pingwheel.common.render.SpatialInventoryView.Status;
import nx.pingwheel.common.render.SpatialOverlayRenderer.FooterIcon;
import nx.pingwheel.common.render.SpatialOverlayRenderer.FooterPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.HeaderPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.InventoryRailPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.InventorySelectionPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.InventorySidePaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.Paint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.PanelPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.RowPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.Style;
import nx.pingwheel.common.render.SpatialOverlayRenderer.VisualKey;
import nx.pingwheel.common.render.SpatialOverlayTransitions.State;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.joml.Matrix4f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** Records the production frame plan and native clipping calls, not framebuffer pixels. */
@NotNullByDefault
class SpatialInventoryMotionTest {
	private static final @NotNull Style ANIMATED = new Style(100, 100, 1, 1, 60, 1, false, false, 8, 100, 0.8, 0.8);
	private static final @NotNull Style REDUCED = new Style(100, 100, 1, 1, 60, 1, false, true, 8, 100, 0.8, 0.8);
	private static final @NotNull Style TALL_ANIMATED = new Style(100, 100, 1, 1, 60, 1, false, false, 8, 100, 0.8, 0.95);
	private static final @NotNull Style TALL_REDUCED = new Style(100, 100, 1, 1, 60, 1, false, true, 8, 100, 0.8, 0.95);
	private static final SpatialController.@NotNull Viewport VIEWPORT = new SpatialController.Viewport(1000, 360, 3, -4);
	private static final SpatialController.@NotNull Viewport SMALL = new SpatialController.Viewport(320, 240, 0, 0);

	@BeforeAll static void bootstrap() { RecordingWheelGraphics.bootstrap(); }

	private static @NotNull SpatialInventoryView view(int total, int selected, double first, int count) {
		@NotNull @Unmodifiable List<@NotNull Row> rows = IntStream.range(0, total).mapToObj(i -> new Row("r" + i, "item", 1L,
			null, null, Status.UNCERTAIN, 0x100000 + i, new SpatialInventoryView.RowDisplay(Component.literal("item " + i)))).toList();
		return new SpatialInventoryView("preview", true, rows, selected, first, count, true, Status.READY, 20, -16)
			.withInteraction(InventoryInteractionMode.FREE).withNavigation(null, selected >= 0, selected >= 0);
	}

	private static @NotNull SpatialInventoryView mapped(@NotNull SpatialInventoryView view, double center) {
		return view.withInteraction(InventoryInteractionMode.FULL_MAPPING)
			.withMapping(new SpatialInventoryView.Mapping(center, 0, 0, false, null));
	}

	@NotNullByDefault
	private record Label(@NotNull FormattedText text, double x, double y, double width, int color) {}

	@NotNullByDefault
	private static final class TextHost implements SpatialInventoryTextFade.Host {
		private final @NotNull Snapshot initial = new Snapshot(0.25f, 0.75f, 0.5f, 0.625f, true, false);
		private @NotNull Snapshot state = initial;
		private @Nullable RecordingWheelGraphics checkDrained;
		private int captures;
		private float lastFade;
		@Override public @NotNull Snapshot capture() { captures++; return state; }
		@Override public void color(float red, float green, float blue, float alpha) {
			if (checkDrained != null) assertEquals(0, checkDrained.pendingGlyphs(), "no queued glyph may cross a modulation change");
			state = new Snapshot(red, green, blue, alpha, state.depthTest(), state.depthMask());
			if (alpha != initial.alpha()) lastFade = alpha;
		}
		@Override public void depthTest(boolean enabled) {
			state = new Snapshot(state.red(), state.green(), state.blue(), state.alpha(), enabled, state.depthMask());
		}
		@Override public void depthMask(boolean enabled) {
			state = new Snapshot(state.red(), state.green(), state.blue(), state.alpha(), state.depthTest(), enabled);
		}
	}

	@NotNullByDefault
	private record Glyph(Font.@NotNull DisplayMode mode, int color, @NotNull Snapshot host) {}

	@NotNullByDefault
	private static final class TextFont extends Font {
		private final @NotNull StringSplitter metrics = new StringSplitter((point, style) -> 6);
		private final @NotNull RecordingWheelGraphics graphics;
		private final @NotNull TextHost host;
		private final @NotNull List<@NotNull Glyph> glyphs = new ArrayList<>();
		private final @NotNull List<@NotNull Float> glyphScales = new ArrayList<>();
		private final @NotNull List<@NotNull String> labels = new ArrayList<>();
		private @Nullable RuntimeException failure;
		private boolean failLastRoute;

		TextFont(@NotNull RecordingWheelGraphics graphics, @NotNull TextHost host) {
			super(id -> { throw new AssertionError("no glyph rasterization"); }, false);
			this.graphics = graphics;
			this.host = host;
		}

		@Override public @NotNull StringSplitter getSplitter() { return metrics; }
		@Override public int width(@NotNull FormattedText text) { return (int) Math.ceil(metrics.stringWidth(text)); }
		@Override public int drawInBatch(@NotNull FormattedCharSequence label, float x, float y, int color, boolean shadow,
			@NotNull Matrix4f matrix, @NotNull MultiBufferSource buffers, @NotNull DisplayMode mode, int background, int light) {
			assertSame(graphics.bufferSource(), buffers);
			assertFalse(shadow);
			assertEquals(0, background);
			assertEquals(15728880, light);
			assertEquals(matrix.m00(), matrix.m11(), 1e-6, "text scales uniformly");
			@NotNull StringBuilder value = new StringBuilder();
			label.accept((index, style, codePoint) -> { value.appendCodePoint(codePoint); return true; });
			labels.add(value.toString());
			glyphScales.add(matrix.m00());
			glyphs.add(new Glyph(mode, color, host.state));
			buffers.getBuffer(RecordingWheelGraphics.foreignType()).addVertex(matrix, x, y, 0).setColor(color);
			if (failure != null) throw failure;
			if (mode == DisplayMode.SEE_THROUGH) {
				// A font atlas switch can submit earlier glyphs inside drawInBatch.
				graphics.bufferSource().endBatch(RecordingWheelGraphics.foreignType());
				host.depthMask(true); // Simulate the native COLOR_WRITE shard's cleanup.
				if (failLastRoute) graphics.failWhenSubmitting(color);
				glyphs.add(new Glyph(mode, color, host.state));
				buffers.getBuffer(RecordingWheelGraphics.foreignType()).addVertex(matrix, x + 1, y, 0).setColor(color);
			}
			return 0;
		}
	}

	@NotNullByDefault
	private static final class Painter implements SpatialOverlayRenderer.FramePainter {
		private final SpatialOverlayRenderer.@NotNull Session session = new SpatialOverlayRenderer.Session();
		private final @NotNull List<@NotNull State<@NotNull VisualKey, @NotNull Paint>> states = new ArrayList<>();
		private final @NotNull StringSplitter metrics = new StringSplitter((point, style) -> 6);
		@Override public int lineHeight() { return 9; }
		@Override public int width(@NotNull FormattedText text) { return (int) metrics.stringWidth(text); }
		@Override public @NotNull StringSplitter splitter() { return metrics; }
		@Override public boolean paint(@NotNull State<@NotNull VisualKey, @NotNull Paint> state,
			SpatialOverlayRenderer.@Nullable NodeLayout layout, @NotNull Style style) {
			states.add(state);
			return true;
		}
		@Override public void connector(SpatialOverlayRenderer.@NotNull GuideLine line, double alpha) {}

		SpatialOverlayRenderer.@NotNull RowLayout draw(@NotNull SpatialInventoryView view, @NotNull Style style, long time) {
			return draw(view, style, time, VIEWPORT);
		}
		SpatialOverlayRenderer.@NotNull RowLayout draw(@NotNull SpatialInventoryView view, @NotNull Style style, long time,
			SpatialController.@NotNull Viewport viewport) {
			states.clear();
			var origin = new SpatialController.Point(0, 0);
			var choices = view.retainedRowKey() == null ? List.<SpatialController.ChoiceView>of()
				: List.of(new SpatialController.ChoiceView("back", "Back", null, true, false, false, false, true, 0, 360, null));
			var radial = new SpatialController.Snapshot(true, origin, List.of(origin), null,
				List.of(new SpatialController.MenuView("surface", origin, origin, null, choices)), 12, false);
			return session.drawFrame(radial, view, null, null, style, time, viewport, viewport.width(), viewport.height(), this);
		}
		void close(long time) {
			states.clear();
			session.drawFrame(null, null, null, null, ANIMATED, time, VIEWPORT, VIEWPORT.width(), VIEWPORT.height(), this);
		}

		@NotNull State<@NotNull VisualKey, @NotNull Paint> state(@NotNull Class<? extends Paint> type) {
			return states.stream().filter(s -> type.isInstance(s.data())).findFirst().orElseThrow();
		}
		@NotNull @Unmodifiable List<@NotNull State<@NotNull VisualKey, @NotNull Paint>> rows() {
			return states.stream().filter(s -> s.data() instanceof RowPaint).toList();
		}
		SpatialInventoryMotion.@NotNull Frame motion() {
			return ((PanelPaint) state(PanelPaint.class).data()).geometry().motion();
		}
		@NotNull FormattedText header(double panelWidth) {
			@NotNull HeaderPaint header = (HeaderPaint) state(HeaderPaint.class).data();
			return SpatialOverlayRenderer.inventoryHeader(new HeaderPaint(panelWidth, header.height(), header.position(),
				header.status(), header.geometry()), 1, this::width, metrics).text();
		}
		@NotNull @Unmodifiable List<@NotNull Label> footer(double width) {
			var footer = (FooterPaint) state(FooterPaint.class).data();
			var labels = new ArrayList<Label>();
			SpatialOverlayRenderer.paintFooter(new FooterPaint(width, footer.height(), footer.backLeft(), footer.forwardAvailable(), footer.geometry()),
				1, this::width, metrics, (text, x, y, color) -> labels.add(new Label(text.text(), x, y, text.width(), color)));
			return List.copyOf(labels);
		}
	}

	@Test void indicatorDescribesTheWindowNotTheSelectionAndNeverDisplacesTheRows() {
		var painter = new Painter();
		painter.draw(view(4, 3, 0, 4), REDUCED, 0);
		assertNull(painter.motion().thumb());
		var before = (RowPaint) painter.state(RowPaint.class).data();
		painter.draw(view(8, 3, 0, 4), REDUCED, 1);
		var row = (RowPaint) painter.state(RowPaint.class).data();
		var panel = (PanelPaint) painter.state(PanelPaint.class).data();
		SpatialInventoryMotion.@Nullable Thumb first = painter.motion().thumb();
		assertNotNull(first);
		assertEquals(0, first.offset());
		assertEquals(2 * row.height(), first.length(), "half the list occupies half the four-row track");
		assertEquals(before.width(), row.width());
		assertTrue(row.width() < panel.width(), "the scrollbar is inside the original panel");
		painter.draw(view(8, 1, 0, 4), REDUCED, 2);
		assertEquals(first, painter.motion().thumb());
		painter.draw(view(8, 7, 4, 4), REDUCED, 3);
		SpatialInventoryMotion.@Nullable Thumb last = painter.motion().thumb();
		assertNotNull(last);
		assertEquals(4 * row.height(), last.offset() + last.length());
		painter.draw(view(300, 299, 299, 1), REDUCED, 4);
		SpatialInventoryMotion.@Nullable Thumb single = painter.motion().thumb();
		assertNotNull(single);
		assertTrue(single.length() > 0 && single.offset() > 0);
		assertEquals(row.height(), single.offset() + single.length(), 1e-9);
		painter.draw(view(300, 299, 299, 1).withInteraction(InventoryInteractionMode.FULL_MAPPING), REDUCED, 5);
		assertNull(painter.motion().thumb());
		assertEquals(((PanelPaint) painter.state(PanelPaint.class).data()).width(), ((RowPaint) painter.state(RowPaint.class).data()).width());
	}

	@Test void nativeIndicatorFitsBetweenTheRowsAndPanelEdgeAndEndsAtTheFooter() throws ReflectiveOperationException {
		var painter = new Painter();
		var last = view(8, 7, 4, 4);
		painter.draw(last, REDUCED, 0);
		var panel = painter.state(PanelPaint.class);
		var row = painter.state(RowPaint.class);
		double contentEdge = row.x() + ((RowPaint) row.data()).width() / 2;
		double panelEdge = panel.x() + ((PanelPaint) panel.data()).width() / 2;
		var header = painter.state(HeaderPaint.class);
		var footer = painter.state(FooterPaint.class);
		double top = header.y() + ((HeaderPaint) header.data()).height() / 2;
		double bottom = footer.y() - ((FooterPaint) footer.data()).height() / 2;
		var graphics = new RecordingWheelGraphics();
		var nativePainter = SpatialOverlayRenderer.nativePainter(graphics, RecordingWheelGraphics.markerFont());
		nativePainter.paint(panel, null, REDUCED);
		nativePainter.finish();
		var starts = new ArrayList<Double>();
		for (var batch : graphics.batches()) {
			for (int i = 0; i < batch.vertices().size(); i += 4) {
				var quad = batch.vertices().subList(i, i + 4);
				if (!quad.stream().allMatch(v -> v.x() >= contentEdge && v.x() < panelEdge)) continue;
				starts.add(quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).min().orElseThrow());
				assertEquals(bottom, quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).max().orElseThrow(), 1e-4);
			}
		}
		assertEquals(2, starts.size(), "the gutter must contain both the track and the thumb, not another panel edge");
		assertEquals(top, Collections.min(starts), 1e-4);
		assertEquals((top + bottom) / 2, Collections.max(starts), 1e-4, "the last half of the list is visible");
		assertTrue(graphics.pose().clear());
	}

	@Test
	void mappedFooterGivesBothInputHintsEvenOnShortListsAndSeparatesThemWhenNarrow() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView shortList = mapped(view(2, 0, 0, 7), 0);
		for (boolean available : List.of(false, true)) {
			painter.draw(shortList.withNavigation(null, available, true), REDUCED, 0);
			@NotNull @Unmodifiable List<@NotNull Label> wide = painter.footer(600);
			assertEquals(List.of(Component.translatable("pingforit.spatial.inventory.scroll_hint"),
				Component.translatable("pingforit.spatial.inventory.mouse_hint")), wide.stream().map(Label::text).toList());
			assertEquals(wide.getFirst().y(), wide.getLast().y());
			assertTrue(wide.getFirst().x() + wide.getFirst().width() < wide.getLast().x());
			@NotNull @Unmodifiable List<@NotNull Label> narrow = painter.footer(100);
			assertEquals(2, narrow.size());
			assertTrue(narrow.getFirst().x() + narrow.getFirst().width() <= narrow.getLast().x()
				|| narrow.getFirst().y() + painter.lineHeight() <= narrow.getLast().y(), "compact or stacked hints must not overlap");
			assertTrue(narrow.stream().allMatch(label -> label.width() > 0 && label.x() >= -50 && label.x() + label.width() <= 50));
		}
	}

	@NotNullByDefault
	private static final class English extends Language {
		private final @NotNull @Unmodifiable Map<@NotNull String, @NotNull String> translations;
		private final @NotNull Language previous = Language.getInstance();

		English() throws IOException {
			@NotNull Map<@NotNull String, @NotNull String> labels = new HashMap<>();
			try (@Nullable InputStream stream = SpatialInventoryMotionTest.class.getResourceAsStream("/assets/pingforit/lang/en_us.json")) {
				assertNotNull(stream);
				Language.loadFromJson(stream, labels::put);
			}
			translations = Map.copyOf(labels);
		}
		@Override public @NotNull String getOrDefault(@NotNull String key, @NotNull String fallback) {
			return translations.getOrDefault(key, fallback);
		}
		@Override public boolean has(@NotNull String key) { return translations.containsKey(key); }
		@Override public boolean isDefaultRightToLeft() { return false; }
		@Override public @NotNull FormattedCharSequence getVisualOrder(@NotNull FormattedText text) { return previous.getVisualOrder(text); }
	}

	@ParameterizedTest @CsvSource({"100, 200, 0.20", "400, 100, 0.30"})
	@ResourceLock("minecraft.language")
	void oneSlotMappedFooterKeepsDistinctEnglishHintsClearOfTheSubmittedRuler(int optionPercent, int targetPercent, double widthCap)
		throws IOException, ReflectiveOperationException {
		@NotNull English english = new English();
		assertTrue(english.has("pingforit.spatial.inventory.scroll_hint") && english.has("pingforit.spatial.inventory.mouse_hint"));
		Language.inject(english);
		try {
			@NotNull Style style = Style.fromLegacyFontSizes(100, 100, optionPercent, targetPercent, 60, 1, false, true, 8, 100, widthCap, 0.30);
			@NotNull Painter painter = new Painter();
			@NotNull SpatialInventoryView list = new SpatialInventoryView("small", true, view(3, 1, 1, 1).rows(), 1, 1, 1, true, Status.READY, 0, 0);
			painter.draw(list, style, 0, SMALL);
			assertEquals(List.of("r1"), paintedKeys(painter));
			@NotNull @Unmodifiable List<@NotNull Ink> rail = submittedInk(painter, InventoryRailPaint.class, style);
			assertEquals(SMALL.centerX(), recordedMarkX(painter, rail), 1e-4);
			@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
			@NotNull TextHost host = new TextHost();
			@NotNull TextFont font = new TextFont(graphics, host);
			SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(graphics), font, null, host);
			nativePainter.paint(painter.state(FooterPaint.class), null, style);
			nativePainter.finish();
			@NotNull @Unmodifiable List<@NotNull Ink> icons = solidInk(graphics);
			// Compact hints may use the same arrow or no text. In that case the icons alone must distinguish them.
			if (font.labels.stream().map(label -> label.replace("…", "").strip()).filter(s -> !s.isEmpty()).distinct().count() < 2) {
				assertFalse(icons.isEmpty(), () -> "identical clipped hints without icons: " + font.labels);
				@NotNull List<@NotNull FooterIcon> operations = new ArrayList<>();
				SpatialOverlayRenderer.paintFooter((FooterPaint) painter.state(FooterPaint.class).data(), style.inventoryTextScale(),
					font::width, font.getSplitter(), new SpatialOverlayRenderer.InventoryTextPainter() {
						@Override public void draw(SpatialOverlayRenderer.@NotNull InventoryText text, double x, double y, int color) {}
						@Override public void hintIcon(@NotNull FooterIcon icon, double x, double y, double scale, int color) { operations.add(icon); }
					});
				assertEquals(2, operations.size());
				assertEquals(Set.of(FooterIcon.WHEEL, FooterIcon.MOUSE), Set.copyOf(operations));
				assertTrue(distinctIcons(icons, true) || distinctIcons(icons, false),
					"two identical arrows require two distinct icon silhouettes, not just different colors");
			}
			for (@NotNull Ink icon : icons) {
				assertTrue(icon.left() >= 0 && icon.right() <= SMALL.width() && icon.top() >= 0 && icon.bottom() <= SMALL.height());
				assertTrue(rail.stream().noneMatch(q -> q.overlaps(icon)), () -> "ruler overlaps hint icon " + icon);
			}
			@NotNull @Unmodifiable List<RecordingWheelGraphics.@NotNull Clip> hints = graphics.batches().stream()
				.filter(batch -> batch.type() == RecordingWheelGraphics.foreignType())
				.map(batch -> assertInstanceOf(RecordingWheelGraphics.Clip.class, batch.clip())).toList();
			assertEquals(font.labels.size(), hints.size());
			if (hints.size() == 2) {
				@NotNull var first = hints.getFirst();
				@NotNull var second = hints.getLast();
				assertTrue(first.right() <= second.left() || second.right() <= first.left()
					|| first.bottom() <= second.top() || second.bottom() <= first.top(), "the two hint clips must be disjoint");
			}
			for (RecordingWheelGraphics.@NotNull Clip hint : hints) {
				assertTrue(hint.left() >= 0 && hint.left() < hint.right() && hint.right() <= SMALL.width());
				assertTrue(hint.top() >= 0 && hint.top() < hint.bottom() && hint.bottom() <= SMALL.height());
				for (@NotNull Ink q : rail) assertTrue(q.right() <= hint.left() || q.left() >= hint.right()
					|| q.bottom() <= hint.top() || q.top() >= hint.bottom(), () -> q + " overlaps the hint clip " + hint);
			}
		} finally {
			Language.inject(english.previous);
		}
	}

	@ParameterizedTest @CsvSource({"70,18", "100,22", "105,23"})
	void bothRulersStayOnTheOriginalFrameEdgesAsTheStripGrowsAndScrolls(int fontPercent, int rowHeight)
		throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		@NotNull Style style = Style.fromLegacyFontSizes(100, 100, 100, fontPercent, 60, 1, false, true, 8, 100, 0.8, 0.95);
		double previousFooter = Double.NEGATIVE_INFINITY, frameY = Double.NaN;
		long time = 0;
		for (int capacity : List.of(1, 2, 4, 5, 9)) {
			double start = 15 - (capacity - 1) / 2.0;
			@NotNull SpatialInventoryView view = mapped(view(31, 15, start, capacity), 15);
			painter.draw(view, style, time++);
			assertEquals(capacity % 2 == 0 ? capacity + 1 : capacity, painter.rows().size());
			@NotNull var frame = painter.state(InventorySelectionPaint.class);
			assertEquals(rowHeight, ((InventorySelectionPaint) frame.data()).height(), "exercise the requested frame height");
			if (Double.isNaN(frameY)) frameY = frame.y();
			assertEquals(frameY, frame.y(), 1e-4, "adding slots cannot move the rulers toward the footer");
			assertTrue(painter.state(FooterPaint.class).y() > previousFooter, "the taller strip actually moved the footer");
			previousFooter = painter.state(FooterPaint.class).y();
			@NotNull @Unmodifiable List<@NotNull Ink> rail = submittedInk(painter, InventoryRailPaint.class, style);
			assertEquals(frame.x(), recordedMarkX(painter, rail), 1e-4);
			int annotation = assertInstanceOf(Integer.class, view.rows().get(15).outlineColor());
			@NotNull @Unmodifiable List<@NotNull Ink> border = submittedInk(painter, InventorySelectionPaint.class, style).stream()
				.filter(q -> q.rgb() == annotation && q.left() < frame.x() && q.right() > frame.x()).toList();
			assertEquals(2, border.size(), "direct release still has both horizontal annotation edges");
			for (@NotNull Ink edge : border) assertTrue(rail.stream().anyMatch(q -> q.gold() && q.top() == edge.top() && q.bottom() == edge.bottom()),
				() -> "the gold bar belongs on the actual submitted edge " + edge);

			painter.draw(mapped(view.withWindow(start + 0.375, capacity), 15.375), style, time++);
			assertTrue(rowState(painter, "r15").y() < frame.y() && rowState(painter, "r15").scale() < frame.scale());
			assertEquals(Set.copyOf(rail), Set.copyOf(submittedInk(painter, InventoryRailPaint.class, style)),
				"vertical scrolling must not translate or shrink either ruler with the moving row");
		}
	}

	@ParameterizedTest @CsvSource({"2,70,0.35", "3,70,0.40", "3,100,0.50"})
	void restingNeighborIconAndTextStayClearOfTheRuler(int slots, int fontPercent, double heightCap)
		throws ReflectiveOperationException {
		@NotNull Style style = Style.fromLegacyFontSizes(100, 100, 100, fontPercent, 60, 1, false, true, 8, 100, 0.30, heightCap);
		@NotNull Painter painter = new Painter();
		// At 18 high the old baseline crossed the icon; at 22 it still reached the text clip.
		@NotNull SpatialInventoryView list = new SpatialInventoryView("icons", true, iconRows(InventoryResourceKind.ITEM, 2),
			1, slots == 2 ? 0.5 : 0, slots, true, Status.READY, 0, 0);
		painter.draw(mapped(list, 1), style, 0, SMALL);
		@NotNull @Unmodifiable List<@NotNull Ink> rail = submittedInk(painter, InventoryRailPaint.class, style);
		@NotNull RecordingWheelGraphics graphics = drawIconBatches(rowState(painter, "icon"), 0, 0, 0, style);
		@NotNull IconQuad icon = submittedIcon(graphics);
		assertFalse(rail.isEmpty());
		assertTrue(graphics.batches().stream().anyMatch(b -> b.type() == RecordingWheelGraphics.foreignType()), "the name line must draw");
		assertTrue(icon.clip().bottom() > icon.top(), "the neighbor's icon is visible");
		for (@NotNull var batch : graphics.batches()) {
			@NotNull var clip = assertInstanceOf(RecordingWheelGraphics.Clip.class, batch.clip());
			@NotNull Ink slot = new Ink(clip.left(), clip.top(), clip.right(), clip.bottom(), 0);
			assertTrue(rail.stream().noneMatch(q -> q.overlaps(slot)), () -> "ruler intrudes on the next icon or text: " + clip);
		}
	}

	private static boolean distinctIcons(@NotNull @Unmodifiable List<@NotNull Ink> icons, boolean stacked) {
		double start = icons.stream().mapToDouble(q -> stacked ? q.top() : q.left()).min().orElseThrow();
		double end = icons.stream().mapToDouble(q -> stacked ? q.bottom() : q.right()).max().orElseThrow();
		double middle = (start + end) / 2;
		@NotNull @Unmodifiable List<@NotNull Ink> first = icons.stream().filter(q -> (stacked ? q.bottom() : q.right()) <= middle).toList();
		@NotNull @Unmodifiable List<@NotNull Ink> second = icons.stream().filter(q -> (stacked ? q.top() : q.left()) >= middle).toList();
		return !first.isEmpty() && !second.isEmpty() && first.size() + second.size() == icons.size()
			&& !silhouette(first).equals(silhouette(second));
	}

	/** Sample local pixel centers, ignoring placement, color and how adjacent quads were batched. */
	private static @NotNull @Unmodifiable Set<@NotNull Integer> silhouette(@NotNull @Unmodifiable List<@NotNull Ink> ink) {
		double left = ink.stream().mapToDouble(Ink::left).min().orElseThrow();
		double top = ink.stream().mapToDouble(Ink::top).min().orElseThrow();
		@NotNull Set<@NotNull Integer> pixels = new HashSet<>();
		for (@NotNull Ink q : ink) {
			for (int y = (int) Math.ceil(q.top() - top - 0.5); y + 0.5 < q.bottom() - top; y++)
				for (int x = (int) Math.ceil(q.left() - left - 0.5); x + 0.5 < q.right() - left; x++) pixels.add((y << 16) | x);
		}
		return Set.copyOf(pixels);
	}

	@ParameterizedTest @CsvSource({"true,1", "false,1", "true,7", "false,7"})
	void recordedMarksTraverseThePanelAndBothMirroredSideSegments(boolean backLeft, int capacity) throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		@NotNull Style style = Style.fromLegacyFontSizes(100, 100, 400, 70, 60, 1, false, true, 8, 100, 0.30, 0.80);
		@NotNull SpatialInventoryView list = new SpatialInventoryView("sides", true, view(2, 0, 0, capacity).rows(),
			0, 0, capacity, backLeft, Status.READY, 0, 0).withNavigation(null, true, true);
		long time = 0;
		painter.draw(list, style, time++);
		@NotNull var panel = painter.state(PanelPaint.class);
		double half = ((PanelPaint) panel.data()).width() / 2;
		int forward = backLeft ? 1 : -1;
		assertEquals(panel.x(), recordedMarkX(painter, submittedInk(painter, InventoryRailPaint.class, style)), 1e-4);
		for (int sign : List.of(-1, 1)) {
			boolean intent = sign == forward;
			@NotNull var side = painter.state(intent ? SpatialOverlayRenderer.InventoryIntentPaint.class : SpatialOverlayRenderer.InventoryBackPaint.class);
			assertEquals(panel.y(), side.y(), 1e-8);
			assertTrue(sign * (side.x() - panel.x()) > half);
			painter.draw(list.withMapping(new SpatialInventoryView.Mapping(0, sign * 0.375 / half, 0, false, null)), style, time++);
			assertEquals(panel.x() + sign * 0.375, recordedMarkX(painter, submittedInk(painter, InventoryRailPaint.class, style)),
				1e-4, "even subpixel movement reaches both marks");
			for (double progress : List.of(0.0, 0.5, 1.0)) {
				painter.draw(list.withMapping(new SpatialInventoryView.Mapping(0, sign, sign * progress, intent && progress > 0, null))
					.withBackAffordance(!intent && progress > 0), style, time++);
				@NotNull @Unmodifiable List<@NotNull Ink> rail = submittedInk(painter, InventoryRailPaint.class, style);
				double edge = panel.x() + sign * half;
				assertEquals(edge + progress * (side.x() - edge), recordedMarkX(painter, rail), 1e-4,
					"horizontal travel runs from the panel edge to the title center");
				if (progress > 0) assertSideRails(painter, style, side.data().getClass(), rail);
			}
		}
		@NotNull SpatialInventoryView locked = list.withNavigation(null, false, false);
		painter.draw(locked, style, time++);
		for (@NotNull Ink q : submittedInk(painter, InventoryRailPaint.class, style))
			assertTrue(forward > 0 ? q.right() <= panel.x() + half : q.left() >= panel.x() - half, "no track extends toward a missing Intent");
		painter.draw(locked.withMapping(new SpatialInventoryView.Mapping(0, forward, 0, false, null)), style, time++);
		@NotNull @Unmodifiable List<@NotNull Ink> disabled = submittedInk(painter, InventoryRailPaint.class, style);
		assertEquals(panel.x() + forward * half, recordedMarkX(painter, disabled), 1e-4);
		assertTrue(painter.states.stream().noneMatch(s -> s.data() instanceof SpatialOverlayRenderer.InventoryIntentPaint));
		assertNull(((InventorySelectionPaint) painter.state(InventorySelectionPaint.class).data()).outlineColor());
		int annotation = assertInstanceOf(Integer.class, list.rows().getFirst().outlineColor());
		assertTrue(disabled.stream().noneMatch(q -> q.rgb() == annotation || q.left() < panel.x() - half / 2 && q.right() > panel.x() + half / 2),
			"without permission the ticks must not close into a solid selection border");
		assertTrue(submittedInk(painter, InventorySelectionPaint.class, style).stream().noneMatch(q -> q.rgb() == annotation),
			"navigation ticks cannot advertise an unavailable direct release");
		painter.draw(list.withInteraction(InventoryInteractionMode.FREE), style, time);
		assertTrue(painter.states.stream().noneMatch(s -> s.data() instanceof InventoryRailPaint));
	}

	@Test
	void emptyMappedListKeepsOneRulerClearOfThePanelWithoutASelectionFrame() throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		painter.draw(mapped(view(0, -1, 0, 3), 0), REDUCED, 0);
		assertTrue(painter.states.stream().noneMatch(s -> s.data() instanceof InventorySelectionPaint));
		@NotNull var panel = painter.state(PanelPaint.class);
		double bottom = panel.y() + ((PanelPaint) panel.data()).height() / 2;
		@NotNull @Unmodifiable List<@NotNull Ink> rail = submittedInk(painter, InventoryRailPaint.class, REDUCED);
		@NotNull @Unmodifiable List<@NotNull Ink> marks = rail.stream().filter(Ink::gold).toList();
		assertEquals(1, marks.size());
		assertEquals(panel.x(), marks.getFirst().centerX(), 1e-4);
		double middle = (marks.getFirst().top() + marks.getFirst().bottom()) / 2;
		assertTrue(rail.stream().allMatch(q -> q.top() >= bottom && q.top() < middle && middle < q.bottom()),
			"without a row band all ticks share a single baseline below the footer");
	}

	private static void assertSideRails(@NotNull Painter painter, @NotNull Style style, @NotNull Class<? extends Paint> type,
		@NotNull @Unmodifiable List<@NotNull Ink> rail) throws ReflectiveOperationException {
		@NotNull var side = painter.state(type);
		@NotNull InventorySidePaint title = (InventorySidePaint) side.data();
		assertTrue(title.height() > ((InventorySelectionPaint) painter.state(InventorySelectionPaint.class).data()).height(),
			"large side buttons force a height change outside the panel");
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull TextHost host = new TextHost();
		@NotNull TextFont font = new TextFont(graphics, host);
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(graphics), font, null, host);
		nativePainter.paint(side, null, style);
		nativePainter.finish();
		@NotNull @Unmodifiable List<@NotNull Ink> button = solidInk(graphics);
		double top = button.stream().mapToDouble(Ink::top).min().orElseThrow();
		double bottom = button.stream().mapToDouble(Ink::bottom).max().orElseThrow();
		@NotNull var origin = graphics.batches().stream().filter(b -> b.type() == RecordingWheelGraphics.foreignType())
			.findFirst().orElseThrow().vertices().getFirst();
		double scale = font.glyphScales.getFirst();
		@NotNull Ink label = new Ink(origin.x(), origin.y(), origin.x() + scale * font.width(title.label()), origin.y() + scale * font.lineHeight, 0);
		assertTrue(rail.stream().noneMatch(q -> q.overlaps(label)), () -> "external track crosses the painted title " + label);
		// Intent's rear frame can make one side taller. The symmetric pair must still meet the painted silhouette.
		assertTrue(rail.stream().anyMatch(q -> q.gold() && (q.top() <= top && q.bottom() >= top || q.top() <= bottom && q.bottom() >= bottom)),
			"the exterior bars must reach the button edges, not float above or below them");
		for (@NotNull Ink bar : rail) if (bar.gold()) {
			assertTrue(rail.stream().anyMatch(q -> !q.gold() && q.top() == bar.top() && q.bottom() == bar.bottom()
				&& q.left() <= side.x() + 0.5 && q.right() >= side.x() - 0.5), "both exterior tracks reach the title center");
		}
	}

	@NotNullByDefault
	private record Ink(double left, double top, double right, double bottom, int rgb) {
		double centerX() { return (left + right) / 2; }
		boolean gold() {
			// Saturated gold body, not its pale highlight, dark surround or a neutral tick.
			int r = rgb >> 16, g = (rgb >> 8) & 255, b = rgb & 255;
			return r > g && g > 127 && b < g * 0.75;
		}
		boolean overlaps(@NotNull Ink other) {
			return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
		}
	}

	private static @NotNull @Unmodifiable List<@NotNull Ink> solidInk(@NotNull RecordingWheelGraphics graphics) {
		@NotNull List<@NotNull Ink> result = new ArrayList<>();
		for (RecordingWheelGraphics.@NotNull Batch batch : graphics.batches()) {
			if (batch.type() != RenderType.gui()) continue;
			for (int i = 0; i < batch.vertices().size(); i += 4) {
				@NotNull @Unmodifiable List<RecordingWheelGraphics.@NotNull Vertex> quad = batch.vertices().subList(i, i + 4);
				int color = quad.getFirst().argb();
				if ((color >>> 24) == 0) continue;
				double left = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::x).min().orElseThrow();
				double right = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::x).max().orElseThrow();
				double top = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).min().orElseThrow();
				double bottom = quad.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).max().orElseThrow();
				if (left < right && top < bottom) result.add(new Ink(left, top, right, bottom, color & 0xFFFFFF));
			}
		}
		return List.copyOf(result);
	}

	private static @NotNull @Unmodifiable List<@NotNull Ink> submittedInk(@NotNull Painter painter,
		@NotNull Class<? extends Paint> type, @NotNull Style style) throws ReflectiveOperationException {
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(graphics, RecordingWheelGraphics.markerFont());
		for (@NotNull var state : painter.states) if (type.isInstance(state.data())) nativePainter.paint(state, null, style);
		nativePainter.finish();
		assertTrue(graphics.pose().clear());
		return solidInk(graphics);
	}

	/** Measure the two gold bodies and the ticks independently of the planned marker and row transforms. */
	private static double recordedMarkX(@NotNull Painter painter, @NotNull @Unmodifiable List<@NotNull Ink> rail) {
		@NotNull var selection = painter.state(InventorySelectionPaint.class);
		@NotNull InventorySelectionPaint frame = (InventorySelectionPaint) selection.data();
		assertTrue(painter.states.indexOf(selection) < painter.states.indexOf(painter.state(InventoryRailPaint.class)),
			"the annotation border must not cover the rulers");
		double unit = selection.scale(), half = (frame.width() / 2 - 1) * unit;
		double top = selection.y() - frame.height() * unit / 2, bottom = selection.y() + frame.height() * unit / 2;
		@NotNull Set<@NotNull Double> above = new HashSet<>(), below = new HashSet<>();
		for (@NotNull Ink q : rail) {
			if (q.right() <= selection.x() - half || q.left() >= selection.x() + half) continue;
			boolean upper = q.top() >= top - 1e-4 && q.bottom() <= top + unit + 1e-4;
			boolean lower = q.top() >= bottom - unit - 1e-4 && q.bottom() <= bottom + 1e-4;
			assertTrue(upper || lower, () -> "ruler must stay on the original frame edges at " + top + " and " + bottom + ": " + q);
			if (q.right() - q.left() < half && Math.abs(q.centerX() - selection.x()) < half && !q.gold())
				(upper ? above : below).add(q.centerX());
		}
		assertTrue(above.size() > 3, "intermediate ticks must actually paint");
		assertEquals(above, below, "corresponding ticks share their horizontal position");
		@NotNull @Unmodifiable List<@NotNull Ink> gold = rail.stream().filter(Ink::gold).toList();
		assertEquals(2, gold.size(), "both gold marks must draw");
		@NotNull Ink upper = gold.stream().filter(q -> q.bottom() < selection.y()).findFirst().orElseThrow();
		@NotNull Ink lower = gold.stream().filter(q -> q.top() > selection.y()).findFirst().orElseThrow();
		assertEquals(upper.left(), lower.left(), 1e-4);
		assertEquals(upper.right(), lower.right(), 1e-4);
		assertEquals(2 * selection.y(), upper.top() + lower.bottom(), 1e-4);
		assertEquals(2 * selection.y(), upper.bottom() + lower.top(), 1e-4);
		for (@NotNull Ink bar : gold) {
			assertTrue(rail.stream().skip(rail.indexOf(bar) + 1L).anyMatch(q -> q.top() == bar.top() && q.bottom() == bar.bottom()
				&& q.left() > bar.left() && q.right() < bar.right() && Math.abs(q.centerX() - bar.centerX()) < 1e-4
				&& (q.rgb() & 255) > (bar.rgb() & 255)), "a lighter core must paint over the center of each gold bar");
		}
		return upper.centerX();
	}

	@Test void aFractionalWindowAndThumbReverseTogetherAndRemainStillWithoutAnotherInput() {
		@NotNull Painter painter = new Painter();
		painter.draw(view(7, 0, 0, 3), REDUCED, 0);
		painter.draw(view(7, 6, 4, 3), ANIMATED, 1);
		SpatialInventoryMotion.@Nullable Thumb end = painter.motion().thumb();
		assertNotNull(end);
		@NotNull SpatialInventoryView stopped = view(7, 1, 0.5, 3);
		painter.draw(stopped, ANIMATED, 2);
		SpatialInventoryMotion.@Nullable Thumb reversed = painter.motion().thumb();
		assertNotNull(reversed);
		assertEquals(end.offset() / 8, reversed.offset(), 1e-9, "half a row into a four-row scroll range");
		@NotNull @Unmodifiable List<@NotNull Double> positions = painter.rows().stream().map(State::y).toList();
		painter.draw(stopped, ANIMATED, 5_000_000_000L);
		assertEquals(reversed, painter.motion().thumb());
		assertEquals(positions, painter.rows().stream().map(State::y).toList());
	}

	@Test
	void mappedRulerReturnsWithTheSideControlsRatherThanTheAlreadyOpaquePanel() throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = mapped(view(9, 4, 2, 5), 4);
		@NotNull SpatialInventoryView child = list.withNavigation("r4", false, false);
		painter.draw(list, ANIMATED, 0);
		painter.draw(list, ANIMATED, 60_000_000L);
		assertTrue(painter.state(PanelPaint.class).scale() < 1, "probe the projected frame before the panel settles");
		assertEquals(painter.state(PanelPaint.class).x(), recordedMarkX(painter, submittedInk(painter, InventoryRailPaint.class, ANIMATED)), 1e-4);
		painter.draw(list, ANIMATED, 400_000_000L);
		int settled = submittedAlpha(painter, InventoryRailPaint.class);
		assertTrue(settled > 0);
		painter.draw(child, ANIMATED, 401_000_000L);
		painter.draw(child, ANIMATED, 800_000_000L);
		assertEquals(0, submittedAlpha(painter, InventoryRailPaint.class));
		long returned = 801_000_000L;
		painter.draw(list, ANIMATED, returned);
		assertEquals(1.0, painter.state(PanelPaint.class).alpha(), "the retained panel itself never exited");
		assertEquals(0, submittedAlpha(painter, InventoryRailPaint.class), "no bright flash on the first frame back");
		painter.draw(list, ANIMATED, returned + 60_000_000L);
		int during = submittedAlpha(painter, InventoryRailPaint.class);
		assertTrue(during > 0 && during < settled);
		assertEquals(painter.state(PanelPaint.class).x(), recordedMarkX(painter, submittedInk(painter, InventoryRailPaint.class, ANIMATED)), 1e-4);
		assertEquals(submittedAlpha(painter, SpatialOverlayRenderer.InventoryBackPaint.class), during, 1);
		assertEquals(submittedAlpha(painter, SpatialOverlayRenderer.InventoryIntentPaint.class), during, 1);
		painter.draw(list, ANIMATED, returned + 400_000_000L);
		assertEquals(settled, submittedAlpha(painter, InventoryRailPaint.class));
	}

	/** Compare the brightest submitted ink, including any detached copy that could flash on return. */
	private static int submittedAlpha(@NotNull Painter painter, @NotNull Class<? extends Paint> type) throws ReflectiveOperationException {
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(graphics, RecordingWheelGraphics.markerFont());
		for (@NotNull var state : painter.states) if (type.isInstance(state.data())) nativePainter.paint(state, null, ANIMATED);
		nativePainter.finish();
		return graphics.batches().stream().flatMap(batch -> batch.vertices().stream()).mapToInt(v -> v.argb() >>> 24).max().orElse(0);
	}

	private static @NotNull @Unmodifiable List<@NotNull String> paintedKeys(@NotNull Painter painter) {
		return painter.rows().stream().map(state -> ((RowPaint) state.data()).row().key()).toList();
	}

	private static @NotNull @Unmodifiable List<@NotNull Double> paintedYs(@NotNull Painter painter) {
		return painter.rows().stream().map(State::y).toList();
	}

	private static @NotNull SpatialInventoryView freeView(@NotNull List<@NotNull Row> rows, int selected) {
		return new SpatialInventoryView("preview", true, rows, selected, 0, 3, true, Status.READY, 20, -16)
			.withInteraction(InventoryInteractionMode.FREE).withNavigation(null, selected >= 0, selected >= 0);
	}

	private static @NotNull State<@NotNull VisualKey, @NotNull Paint> rowState(@NotNull Painter painter,
		@NotNull String key) {
		return painter.rows().stream().filter(state -> ((RowPaint) state.data()).row().key().equals(key))
			.findFirst().orElseThrow();
	}

	@Test
	void freeStableMenuReturnFadesHiddenRows() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(20, 6, 3, 13);
		painter.draw(list, TALL_ANIMATED, 0);
		painter.draw(list, TALL_ANIMATED, 400_000_000L);
		@NotNull @Unmodifiable List<@NotNull String> window = paintedKeys(painter);
		@NotNull @Unmodifiable List<@NotNull Double> ys = paintedYs(painter);
		assertEquals(13, window.size());
		@NotNull State<@NotNull VisualKey, @NotNull Paint> focus = rowState(painter, "r6");
		double focusY = focus.y(), focusBackground = focus.backgroundAlpha();
		SpatialInventoryMotion.@Nullable Thumb thumb = painter.motion().thumb();
		assertNotNull(thumb);
		@NotNull SpatialInventoryView open = list.withNavigation("r6", false, false);
		painter.draw(open, TALL_ANIMATED, 401_000_000L);
		painter.draw(open, TALL_ANIMATED, 700_000_000L);
		assertEquals(List.of("r6"), paintedKeys(painter));

		long returned = 701_000_000L;
		painter.draw(list, TALL_ANIMATED, returned);
		assertEquals(List.of("r6"), paintedKeys(painter));
		for (@NotNull String key : window) if (!key.equals("r6")) {
			assertEquals(0.0, painter.motion().opacity(key, false).foreground(), key);
			assertEquals(0.0, painter.motion().opacity(key, false).background(), key);
		}
		@NotNull State<@NotNull VisualKey, @NotNull Paint> firstFocus = painter.state(RowPaint.class);
		assertEquals(1.0, firstFocus.alpha());
		assertEquals(focusBackground, firstFocus.backgroundAlpha(), 1e-12);
		assertEquals(list.rows().get(6).outlineColor(), ((RowPaint) firstFocus.data()).outlineColor());
		assertEquals(focusY, firstFocus.y(), 1e-12);
		assertEquals(thumb, painter.motion().thumb());

		painter.draw(list, TALL_ANIMATED, returned + 80_000_000L);
		assertEquals(window, paintedKeys(painter));
		assertEquals(ys, paintedYs(painter));
		assertEquals(window.stream().map(key -> key.equals("r6") ? 1.0 : 0.5).toList(),
			painter.rows().stream().map(State::alpha).toList());
		assertEquals(thumb, painter.motion().thumb());

		painter.draw(list, TALL_ANIMATED, returned + 160_000_000L);
		assertEquals(window, paintedKeys(painter));
		assertEquals(ys, paintedYs(painter));
		assertTrue(painter.rows().stream().allMatch(state -> state.alpha() == 1.0));
		assertEquals(thumb, painter.motion().thumb());
	}

	@Test
	void freeReducedMenuReturnIsImmediate() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(20, 6, 3, 13);
		painter.draw(list, TALL_REDUCED, 0);
		painter.draw(list, TALL_REDUCED, 400_000_000L);
		@NotNull @Unmodifiable List<@NotNull String> window = paintedKeys(painter);
		assertEquals(13, window.size());
		@NotNull @Unmodifiable List<@NotNull Double> ys = paintedYs(painter);
		SpatialInventoryMotion.@Nullable Thumb thumb = painter.motion().thumb();
		assertNotNull(thumb);
		painter.draw(list.withNavigation("r6", false, false), TALL_REDUCED, 401_000_000L);
		assertEquals(List.of("r6"), paintedKeys(painter));
		painter.draw(list, TALL_REDUCED, 402_000_000L);
		assertEquals(window, paintedKeys(painter));
		assertEquals(ys, paintedYs(painter));
		assertTrue(painter.rows().stream().allMatch(state -> state.alpha() == 1.0));
		assertEquals(thumb, painter.motion().thumb());
		assertEquals(list.rows().get(6).outlineColor(), ((RowPaint) rowState(painter, "r6").data()).outlineColor());
	}

	@Test
	void freeMenuReturnKeepsPartialRowFractions() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(9, 4, 2.5, 4);
		painter.draw(list, ANIMATED, 0);
		painter.draw(list, ANIMATED, 400_000_000L);
		assertEquals(List.of("r2", "r3", "r4", "r5", "r6"), paintedKeys(painter));
		assertEquals(List.of(0.5, 1.0, 1.0, 1.0, 0.5), painter.rows().stream().map(State::alpha).toList());
		@NotNull @Unmodifiable List<@NotNull Double> ys = paintedYs(painter);
		SpatialInventoryMotion.@Nullable Thumb thumb = painter.motion().thumb();
		assertNotNull(thumb);
		@NotNull SpatialInventoryView open = list.withNavigation("r4", false, false);
		painter.draw(open, ANIMATED, 401_000_000L);
		painter.draw(open, ANIMATED, 700_000_000L);
		assertEquals(List.of("r4"), paintedKeys(painter));

		long returned = 701_000_000L;
		painter.draw(list, ANIMATED, returned);
		assertEquals(1.0, painter.motion().opacity("r4", true).foreground());
		for (@NotNull String key : List.of("r2", "r3", "r5", "r6"))
			assertEquals(0.0, painter.motion().opacity(key, false).foreground(), key);
		assertEquals(List.of("r4"), paintedKeys(painter));

		painter.draw(list, ANIMATED, returned + 80_000_000L);
		assertEquals(List.of("r2", "r3", "r4", "r5", "r6"), paintedKeys(painter));
		assertEquals(List.of(0.25, 0.5, 1.0, 0.5, 0.25), painter.rows().stream().map(State::alpha).toList());
		assertEquals(ys, paintedYs(painter));
		assertEquals(thumb, painter.motion().thumb());

		painter.draw(list, ANIMATED, returned + 160_000_000L);
		assertEquals(List.of(0.5, 1.0, 1.0, 1.0, 0.5), painter.rows().stream().map(State::alpha).toList());
		assertEquals(ys, paintedYs(painter));
		assertEquals(thumb, painter.motion().thumb());
	}

	@Test
	void freeFirstOpenUsesOnlyPanelFade() {
		@NotNull Painter painter = new Painter();
		painter.draw(view(9, 1, 0.5, 3), ANIMATED, 0);
		painter.draw(view(9, 1, 0.5, 3), ANIMATED, 60_000_000L);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> panel = painter.state(PanelPaint.class);
		assertTrue(panel.alpha() > 0.0 && panel.alpha() < 1.0);
		assertEquals(List.of("r0", "r1", "r2", "r3"), paintedKeys(painter));
		@NotNull @Unmodifiable List<@NotNull Double> fractions = List.of(0.5, 1.0, 1.0, 0.5);
		for (int index = 0; index < fractions.size(); index++)
			assertEquals(fractions.get(index) * panel.alpha(), painter.rows().get(index).alpha(), 1e-9);
	}

	@Test
	void freeOrdinaryListUpdatesStayImmediate() {
		@NotNull Painter painter = new Painter();
		painter.draw(view(0, -1, 0, 3), ANIMATED, 0);
		painter.draw(view(0, -1, 0, 3), ANIMATED, 400_000_000L);
		painter.draw(view(4, 1, 0, 3), ANIMATED, 401_000_000L);
		assertEquals(List.of("r0", "r1", "r2"), paintedKeys(painter));
		assertTrue(painter.rows().stream().allMatch(state -> state.alpha() == 1.0));
		assertTrue(rowState(painter, "r1").backgroundAlpha() > 0.0);
		assertEquals(view(4, 1, 0, 3).rows().get(1).outlineColor(), ((RowPaint) rowState(painter, "r1").data()).outlineColor());

		@NotNull List<@NotNull Row> rows = new ArrayList<>(view(4, 1, 0, 3).rows());
		@NotNull Row replacement = new Row("new", "item", 1L, null, null, Status.UNCERTAIN, 0x200001,
			new SpatialInventoryView.RowDisplay(Component.literal("new")));
		rows.set(2, replacement);
		@NotNull SpatialInventoryView replaced = freeView(rows, 2);
		painter.draw(replaced, ANIMATED, 402_000_000L);
		assertEquals(List.of("r0", "r1", "new"), paintedKeys(painter));
		assertEquals(1.0, rowState(painter, "new").alpha());
		assertEquals(replacement.outlineColor(), ((RowPaint) rowState(painter, "new").data()).outlineColor());
		assertTrue(rowState(painter, "new").backgroundAlpha() > 0.0);

		@NotNull SpatialInventoryView reselected = freeView(rows, 0);
		painter.draw(reselected, ANIMATED, 403_000_000L);
		assertEquals(List.of("r0", "r1", "new"), paintedKeys(painter));
		assertEquals(1.0, rowState(painter, "r0").alpha());
		assertTrue(rowState(painter, "r0").backgroundAlpha() > 0.0);
		assertEquals(rows.get(0).outlineColor(), ((RowPaint) rowState(painter, "r0").data()).outlineColor());
		assertEquals(0.0, rowState(painter, "new").backgroundAlpha());
		assertEquals(1.0, rowState(painter, "new").alpha());
	}

	@Test
	void freeBriefMenuReturnKeepsFadeProgress() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(4, 1, 0, 3);
		painter.draw(list, ANIMATED, 0);
		painter.draw(list, ANIMATED, 400_000_000L);
		painter.draw(list.withNavigation("r1", false, false), ANIMATED, 401_000_000L);
		long returned = 481_000_000L;
		painter.draw(list, ANIMATED, returned);
		assertEquals(0.5, painter.motion().opacity("r0", false).foreground(), 1e-9);
		assertEquals(1.0, painter.motion().opacity("r1", true).foreground());
		assertEquals(0.5, rowState(painter, "r0").alpha(), 1e-9);
		painter.draw(list, ANIMATED, returned + 80_000_000L);
		assertEquals(0.75, painter.motion().opacity("r0", false).foreground(), 1e-9);
		painter.draw(list, ANIMATED, returned + 160_000_000L);
		assertEquals(1.0, painter.motion().opacity("r0", false).foreground());
		assertTrue(painter.rows().stream().allMatch(state -> state.alpha() == 1.0));
	}

	@Test
	void freeMenuReturnKeepsNewKeysImmediate() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(4, 1, 0, 3);
		painter.draw(list, ANIMATED, 0);
		painter.draw(list, ANIMATED, 400_000_000L);
		painter.draw(list.withNavigation("r1", false, false), ANIMATED, 401_000_000L);
		painter.draw(list.withNavigation("r1", false, false), ANIMATED, 700_000_000L);
		@NotNull List<@NotNull Row> rows = new ArrayList<>(list.rows());
		@NotNull Row replacement = new Row("new", "item", 1L, null, null, Status.UNCERTAIN, 0x200001,
			new SpatialInventoryView.RowDisplay(Component.literal("new")));
		rows.set(2, replacement);
		@NotNull SpatialInventoryView next = freeView(rows, 2);
		painter.draw(next, ANIMATED, 701_000_000L);
		assertEquals(0.0, painter.motion().opacity("r0", false).foreground());
		assertEquals(1.0, rowState(painter, "new").alpha());
		assertEquals(replacement.outlineColor(), ((RowPaint) rowState(painter, "new").data()).outlineColor());
		assertEquals(1.0, rowState(painter, "r1").alpha());
		painter.draw(next, ANIMATED, 781_000_000L);
		assertEquals(0.5, painter.motion().opacity("r0", false).foreground(), 1e-9);
		assertEquals(1.0, rowState(painter, "new").alpha());
	}

	@Test
	void freeSecondMenuReturnFadesOldFocusRow() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(4, 1, 0, 3);
		painter.draw(list, ANIMATED, 0);
		painter.draw(list, ANIMATED, 400_000_000L);
		@NotNull SpatialInventoryView firstMenu = list.withNavigation("r1", false, false);
		painter.draw(firstMenu, ANIMATED, 401_000_000L);
		painter.draw(firstMenu, ANIMATED, 700_000_000L);
		painter.draw(list, ANIMATED, 701_000_000L);
		painter.draw(list, ANIMATED, 781_000_000L);
		@NotNull SpatialInventoryView secondList = view(4, 0, 0, 3);
		@NotNull SpatialInventoryView secondMenu = secondList.withNavigation("r0", false, false);
		painter.draw(secondMenu, ANIMATED, 782_000_000L);
		painter.draw(secondMenu, ANIMATED, 1_000_000_000L);
		assertEquals(List.of("r0"), paintedKeys(painter));
		long returned = 1_001_000_000L;
		painter.draw(secondList, ANIMATED, returned);
		assertEquals(0.0, painter.motion().opacity("r1", false).foreground());
		assertEquals(0.0, painter.motion().opacity("r2", false).foreground());
		assertEquals(List.of("r0"), paintedKeys(painter));
		painter.draw(secondList, ANIMATED, returned + 80_000_000L);
		assertEquals(List.of("r0", "r1", "r2"), paintedKeys(painter));
		assertEquals(1.0, rowState(painter, "r0").alpha());
		assertEquals(0.5, rowState(painter, "r1").alpha(), 1e-9);
	}

	// At one eighth of the four-step distance the quadratic loss is one sixty-fourth of 20%.
	private static final double HALF_STEP_SCALE = 0.996875;

	/** Isolate clipping and fading by placing the same distance well inside a wider, non-fallback strip. */
	private static @NotNull State<@NotNull VisualKey, @NotNull Paint> uncutMappedRow(double distance) {
		assertTrue(distance > 0 && distance < 4);
		@NotNull Painter reference = new Painter();
		reference.draw(mapped(view(9, (int) Math.round(distance), 0, 9), distance), REDUCED, 0);
		@NotNull var row = rowState(reference, "r0");
		@NotNull var header = reference.state(HeaderPaint.class);
		assertTrue(row.y() - ((RowPaint) row.data()).height() * row.scale() / 2 >= header.y() + ((HeaderPaint) header.data()).height() / 2);
		assertTrue(row.alpha() > 0 && row.alpha() < 1);
		return row;
	}

	@ParameterizedTest
	@CsvSource({"FREE,0,0.6,20,51,0.4", "FREE,3,0.4,150,255,0.4", "FREE,3,0.34,10,26,0.34", "FREE,3,0.4,1,4,0.4",
		"FULL_MAPPING,1,0.5,20,51,0.5", "FULL_MAPPING,1,0.5,10,26,0.5", "FULL_MAPPING,0,0.5,150,255,0.5",
		"FULL_MAPPING,1,0.5,100,255,0.5"})
	@SuppressWarnings("deprecation") // Exercise managed submission and a font switch before drawInBatch returns.
	void edgeTextAppliesVisibleFractionAfterTheGlyphTestAndRestoresTheNextLabel(@NotNull InventoryInteractionMode mode,
		int index, double start, int percent, int vertex, double exposed) throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		@NotNull Style style = new Style(100, percent, 1, 1, false, true);
		boolean full = mode == InventoryInteractionMode.FULL_MAPPING;
		painter.draw(full ? mapped(view(9, 1, start, 1), start) : view(9, 1, start, 3), style, 0);
		double coverage = exposed * (full ? uncutMappedRow(0.5).alpha() : 1);
		assertEquals(coverage, painter.rows().get(index).alpha(), 1e-9);
		long output = Math.round(255 * coverage * percent / 100);
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull TextHost host = new TextHost();
		host.checkDrained = graphics;
		@NotNull TextFont font = new TextFont(graphics, host);
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(graphics), font, null, host);
		graphics.drawManaged(() -> {
			graphics.queueMarker(RecordingWheelGraphics.foreignType(), 0xFFAABBCC);
			nativePainter.paint(painter.rows().get(index), null, style);
			assertEquals(0, graphics.pendingGlyphs(), "the last font route drained while the clip was active");
		});
		assertEquals(host.initial, host.state);
		assertEquals(1, host.captures, "state capture belongs to the row, not individual glyphs or font changes");
		assertTrue(graphics.pose().clear());
		assertNull(graphics.batches().getFirst().clip(), "queued caller content must drain before the row");
		assertEquals(0xFFAABBCC, graphics.batches().getFirst().vertices().getFirst().argb());
		assertTrue(graphics.batches().stream().skip(1).allMatch(batch -> batch.clip() != null));
		assertTrue(font.glyphs.size() >= 2);
		if (full) {
			assertFalse(font.glyphScales.isEmpty());
			for (@NotNull Float scale : font.glyphScales) assertEquals(HALF_STEP_SCALE, scale, 1e-6, "text shares the half-step icon scale");
		}
		for (@NotNull Glyph glyph : font.glyphs) {
			assertEquals(Font.DisplayMode.SEE_THROUGH, glyph.mode());
			assertEquals(vertex, glyph.color() >>> 24);
			assertFalse(glyph.host().depthTest(), "depth must already be disabled before the font can switch routes");
			assertEquals(host.initial.red(), glyph.host().red());
			assertEquals(host.initial.green(), glyph.host().green());
			assertEquals(host.initial.blue(), glyph.host().blue());
			assertEquals(host.initial.alpha() * output, glyph.host().alpha() * vertex, 1e-5);
		}
		font.glyphs.clear();
		if (full) painter.draw(mapped(view(9, 1, 0, 3), 1), style, 1);
		nativePainter.paint(painter.rows().get(1), null, style);
		nativePainter.paint(painter.state(HeaderPaint.class), null, style);
		nativePainter.paint(painter.state(FooterPaint.class), null, style);
		nativePainter.finish();
		assertFalse(font.glyphs.isEmpty());
		assertTrue(font.glyphs.stream().allMatch(g -> g.mode() == Font.DisplayMode.NORMAL && g.host().equals(host.initial)));
		assertEquals(1, host.captures, "a full row and both chrome labels stay on the ordinary path");
	}

	@Test
	void mappedGlyphsKeepShrinkingBeyondTheSettledMinimumAndGrowBackOnEntry() throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(11, 5, 0, 11);
		@NotNull List<@NotNull Float> scales = new ArrayList<>();
		// The last row is five steps away at rest. Sample twice beyond that edge, then reverse.
		for (double center : List.of(5.0, 4.875, 4.75, 4.875, 5.0)) {
			painter.draw(mapped(list, center), TALL_REDUCED, scales.size());
			@NotNull var row = rowState(painter, "r10");
			@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
			@NotNull TextHost host = new TextHost();
			@NotNull TextFont font = new TextFont(graphics, host);
			SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(graphics), font, null, host);
			nativePainter.paint(row, null, TALL_REDUCED);
			nativePainter.finish();
			assertFalse(font.glyphScales.isEmpty());
			for (float scale : font.glyphScales) assertEquals(row.scale(), scale, 1e-6, "all visible labels follow the row");
			scales.add(font.glyphScales.getFirst());
		}
		assertEquals(0.7, scales.getFirst(), 1e-6, "only the settled edge has the fallback minimum");
		assertTrue(scales.get(2) < scales.get(1) && scales.get(1) < scales.getFirst(), "no scale plateau during the fade");
		assertEquals(scales, scales.reversed(), "retracing the same distances restores the same glyph transforms");
	}

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void quantizedZeroEdgeTextSkipsTheFontEvenWhenTheUnclippedLabelWouldBeVisible(@NotNull InventoryInteractionMode mode)
		throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		@NotNull Style style = new Style(100, 1, 1, 1, false, true);
		boolean full = mode == InventoryInteractionMode.FULL_MAPPING;
		double distance = 1.40625;
		painter.draw(full ? mapped(view(3, 1, distance - 0.5, 2), distance) : view(9, -1, 0.18, 3), style, 0);
		@NotNull var edge = full ? rowState(painter, "r0") : painter.rows().getLast();
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull TextHost host = new TextHost();
		@NotNull TextFont font = new TextFont(graphics, host);
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(graphics), font, null, host);
		nativePainter.paint(edge, null, style);
		assertTrue(font.glyphs.isEmpty());
		assertEquals(0, host.captures);
		nativePainter.paint(edge, null, REDUCED);
		assertFalse(font.glyphs.isEmpty(), "the fragment intersects the text line");
		if (full) {
			assertEquals(uncutMappedRow(distance).scale(), edge.scale(), 1e-9);
			assertTrue(edge.alpha() > 0 && edge.alpha() < 0.1, "below the native glyph cutoff");
			for (@NotNull Glyph glyph : font.glyphs) {
				assertEquals(Font.DisplayMode.SEE_THROUGH, glyph.mode());
				assertEquals(255, glyph.color() >>> 24);
				assertEquals(host.initial.alpha() * Math.round(255 * edge.alpha()), glyph.host().alpha() * 255, 1e-5);
			}
			// The row's padding is still exposed, but the last text line has left the strip.
			painter.draw(mapped(view(3, 1, 0.96875, 2), 1.46875), REDUCED, 1);
			@NotNull var sliver = rowState(painter, "r0");
			assertTrue(sliver.alpha() > 1.0 / 255 && sliver.alpha() < edge.alpha());
			font.glyphs.clear();
			int clips = graphics.scissorRestores();
			nativePainter.paint(sliver, null, REDUCED);
			assertTrue(font.glyphs.isEmpty());
			assertEquals(clips, graphics.scissorRestores(), "an empty text clip must not touch the host scissor");
		}
	}

	@ParameterizedTest @ValueSource(booleans = {true, false})
	void failedEdgeTextRestoresTheModulatorWithoutSubmittingThePartialGlyph(boolean hud) throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		painter.draw(view(9, -1, 0.4, 3), REDUCED, 0);
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull TextHost host = new TextHost();
		@NotNull TextFont font = new TextFont(graphics, host);
		@NotNull IllegalStateException failure = new IllegalStateException("glyph interrupted");
		font.failure = failure;
		@NotNull WheelQuadBatch batch = new WheelQuadBatch(graphics, hud ? SpatialOverlayRenderer.FrameEntry.UNMANAGED_HUD_HEAD
			: SpatialOverlayRenderer.FrameEntry.UNKNOWN);
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(batch, font, null, host);
		assertSame(failure, assertThrows(IllegalStateException.class, () -> nativePainter.paint(painter.rows().getLast(), null, REDUCED)));
		assertEquals(1, graphics.pendingGlyphs());
		assertTrue(graphics.batches().isEmpty());
		assertTrue(graphics.pose().clear());
		assertNotEquals(host.initial.alpha(), font.glyphs.getFirst().host().alpha());
		assertEquals(host.initial, host.state);
		assertEquals(hud, assertInstanceOf(RecordingWheelGraphics.ClipChange.class, graphics.events().getLast()).clip() == null);
	}

	@Test void failedLastFontSubmissionRestoresDepthAndColorWithoutRetryingTheQueue() throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		painter.draw(view(9, -1, 0.4, 3), REDUCED, 0);
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull TextHost host = new TextHost();
		@NotNull TextFont font = new TextFont(graphics, host);
		font.failLastRoute = true;
		@NotNull WheelQuadBatch batch = new WheelQuadBatch(graphics, SpatialOverlayRenderer.FrameEntry.UNMANAGED_HUD_HEAD);
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(batch, font, null, host);
		assertThrows(IllegalStateException.class, () -> nativePainter.paint(painter.rows().getLast(), null, REDUCED));
		assertEquals(WheelRenderAttempt.Stage.BATCH, batch.attempt.stage);
		assertEquals(1, graphics.batches().size(), "only the earlier complete font route submitted");
		assertNotNull(graphics.batches().getFirst().clip());
		assertEquals(1, graphics.pendingGlyphs());
		assertEquals(1, graphics.scissorRestores());
		assertTrue(graphics.pose().clear());
		assertEquals(host.initial, host.state);
	}

	@Test
	void freeEdgesMoveAsOneStripWithoutGrowingThePanelOrPaintingOldRows() {
		@NotNull Painter painter = new Painter();
		painter.draw(view(12, 8, 8, 3), REDUCED, 0);
		double before = ((PanelPaint) painter.state(PanelPaint.class).data()).height();
		@NotNull SpatialInventoryView next = view(12, 3, 0.25, 3);
		for (@NotNull Style style : List.of(ANIMATED, REDUCED)) {
			SpatialOverlayRenderer.@NotNull RowLayout selected = painter.draw(next, style, 1);
			@NotNull @Unmodifiable List<@NotNull State<@NotNull VisualKey, @NotNull Paint>> rows = painter.rows();
			assertEquals(List.of("r0", "r1", "r2", "r3"), rows.stream().map(s -> ((RowPaint) s.data()).row().key()).toList());
			assertEquals(List.of(0.75, 1.0, 1.0, 0.25), rows.stream().map(State::alpha).toList());
			assertEquals(before, ((PanelPaint) painter.state(PanelPaint.class).data()).height());
			@NotNull State<@NotNull VisualKey, @NotNull Paint> header = painter.state(HeaderPaint.class);
			double top = header.y() + ((HeaderPaint) header.data()).height() / 2;
			double height = ((RowPaint) rows.getFirst().data()).height();
			for (int i = 0; i < rows.size(); i++) assertEquals(top + (i + 0.25) * height, rows.get(i).y(), 1e-8);
			assertEquals(rows.getLast().y(), selected.centerY());
			assertSame(next.rows().get(3), ((RowPaint) rows.getLast().data()).row());
			assertEquals(next.rows().get(3).outlineColor(), ((RowPaint) rows.getLast().data()).outlineColor());
			assertEquals(1, rows.stream().filter(s -> ((RowPaint) s.data()).outlineColor() != null).count());
		}
	}

	@Test
	void mappedEndsAndShortListsKeepTheWholeStripAndNeverFillTheMissingHalfWithOtherRows() {
		@NotNull Painter painter = new Painter();
		painter.draw(mapped(view(31, 15, 11, 9), 15), REDUCED, 0);
		@NotNull var panel = painter.state(PanelPaint.class);
		double height = ((PanelPaint) panel.data()).height();
		double headerY = painter.state(HeaderPaint.class).y(), footerY = painter.state(FooterPaint.class).y();
		assertEquals(9, painter.rows().size());
		for (int total : List.of(1, 3, 31)) for (int end : List.of(0, total - 1)) {
			@NotNull SpatialInventoryView list = mapped(view(total, end, end == 0 ? 0 : Math.max(0, total - 9), 9), end);
			painter.draw(list, REDUCED, 1);
			assertEquals(height, ((PanelPaint) painter.state(PanelPaint.class).data()).height());
			assertEquals(headerY, painter.state(HeaderPaint.class).y());
			assertEquals(footerY, painter.state(FooterPaint.class).y());
			assertEquals(panel.y(), painter.state(InventorySelectionPaint.class).y());
			assertEquals(panel.y(), rowState(painter, "r" + end).y());
			assertEquals(Math.min(total, 5), painter.rows().size());
			assertTrue(painter.rows().stream().allMatch(row -> end == 0 ? row.y() >= panel.y() : row.y() <= panel.y()));
			assertEquals(1, painter.rows().stream().filter(row -> ((RowPaint) row.data()).outlineColor() != null).count());
		}
	}

	@Test
	void mappedStripScalesAndTightensBothWaysAndFadesAnEnteringEdgeWithoutShiftingTheFrame() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = mapped(view(31, 15, 11, 9), 15);
		painter.draw(list, REDUCED, 0);
		@NotNull var frame = painter.state(InventorySelectionPaint.class);
		@NotNull var center = rowState(painter, "r15");
		assertEquals(frame.y(), center.y());
		assertEquals(1.0, center.scale(), 1e-9);
		for (int sign : List.of(-1, 1)) {
			double previousPitch = Double.POSITIVE_INFINITY, previousLoss = 0;
			@NotNull var previous = center;
			for (int step = 1; step <= 4; step++) {
				@NotNull var row = rowState(painter, "r" + (15 + sign * step));
				double pitch = sign * (row.y() - previous.y());
				assertTrue(pitch > 0 && pitch < previousPitch, "outer rows pack more closely");
				double loss = previous.scale() - row.scale();
				assertTrue(loss > previousLoss, "moving inward grows fast at first and slowly near the center");
				assertTrue(row.alpha() < previous.alpha());
				assertEquals(center.x(), row.x());
				previousPitch = pitch;
				previousLoss = loss;
				previous = row;
			}
			assertEquals(0.8, previous.scale(), 1e-9, "four steps from the fixed frame");
		}
		double edgeAlpha = rowState(painter, "r11").alpha();
		long time = 0;
		for (@NotNull Style style : List.of(ANIMATED, REDUCED)) {
			SpatialOverlayRenderer.@NotNull RowLayout selected = painter.draw(mapped(list.withWindow(11.25, 9), 15.25), style, ++time);
			@NotNull var leaving = rowState(painter, "r11");
			assertTrue(leaving.scale() < 0.8 && leaving.alpha() > 0 && leaving.alpha() < edgeAlpha / 2,
				"the half fade compounds the additional distance dimming beyond four steps");
			assertEquals(frame.y(), painter.state(InventorySelectionPaint.class).y());
			assertTrue(selected.centerY() < frame.y());
			assertEquals(rowState(painter, "r15").y(), selected.centerY());
			assertEquals(rowState(painter, "r15").scale(), selected.scale());
			assertFalse(paintedKeys(painter).contains("r20"), "the next row has not yet entered the strip");

			// At 3.25 steps, narrowing the strip from nine to seven slots adds exactly a half fade.
			@NotNull var uncut = rowState(painter, "r12");
			painter.draw(mapped(list.withWindow(12.25, 7), 15.25), style, ++time);
			assertEquals(uncut.scale(), rowState(painter, "r12").scale(), 1e-9);
			assertEquals(uncut.alpha() / 2, rowState(painter, "r12").alpha(), 1e-9);
		}
	}

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void animatedEntryAndCloseKeepTheStripBetweenHeaderAndFooter(@NotNull InventoryInteractionMode mode) {
		@NotNull Painter painter = new Painter();
		boolean full = mode == InventoryInteractionMode.FULL_MAPPING;
		@NotNull SpatialInventoryView list = full ? mapped(view(9, 1, 0.5, 1), 0.5) : view(9, 1, 0.5, 3);
		painter.draw(list, ANIMATED, 0);
		SpatialOverlayRenderer.@NotNull RowLayout selected = painter.draw(list, ANIMATED, 60_000_000L);
		assertHalfRowsMeetChrome(painter, mode);
		if (full) {
			@NotNull var panel = painter.state(PanelPaint.class);
			@NotNull var frame = painter.state(InventorySelectionPaint.class);
			@NotNull var row = rowState(painter, "r1");
			assertEquals(panel.scale(), frame.scale(), 1e-9, "the fixed frame only inherits the panel transition");
			assertEquals(panel.y(), frame.y(), 1e-8);
			assertEquals(panel.scale() * HALF_STEP_SCALE, row.scale(), 1e-9, "the half-clipped row also inherits the panel scale");
			assertEquals(row.y(), selected.centerY(), 1e-8, "the returned pose follows the moving row, not the fixed frame");
			assertEquals(row.scale(), selected.scale(), 1e-9);
			assertEquals(((PanelPaint) panel.data()).width() * panel.scale() * HALF_STEP_SCALE, selected.width(), 1e-8,
				"the returned width includes each scale exactly once");
		}
		painter.draw(full ? mapped(view(9, 3, 2.5, 1), 2.5) : list.withWindow(2.5, 3), ANIMATED, 70_000_000L);
		painter.close(80_000_000L);
		painter.close(120_000_000L);
		assertHalfRowsMeetChrome(painter, mode);
		assertEquals(full ? List.of("r2", "r3") : List.of("r2", "r3", "r4", "r5"), paintedKeys(painter));
	}

	private static void assertHalfRowsMeetChrome(@NotNull Painter painter, @NotNull InventoryInteractionMode mode) {
		@NotNull State<@NotNull VisualKey, @NotNull Paint> panel = painter.state(PanelPaint.class);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> header = painter.state(HeaderPaint.class);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> footer = painter.state(FooterPaint.class);
		assertTrue(panel.alpha() > 0 && panel.alpha() < 1);
		if (mode == InventoryInteractionMode.FULL_MAPPING) assertTrue(panel.scale() < 1, "the panel still animates");
		assertEquals(header.y() + ((HeaderPaint) header.data()).height() * header.scale() / 2, painter.rows().getFirst().y(), 1e-8);
		assertEquals(footer.y() - ((FooterPaint) footer.data()).height() * footer.scale() / 2, painter.rows().getLast().y(), 1e-8);
		double opacity = mode == InventoryInteractionMode.FULL_MAPPING ? uncutMappedRow(0.5).alpha() / 2 : 0.5;
		assertEquals(panel.alpha() * opacity, painter.rows().getFirst().alpha(), 1e-9);
		assertEquals(panel.alpha() * opacity, painter.rows().getLast().alpha(), 1e-9);
	}

	@Test
	void twoSlotExitClipsAndFadesBothOuterRowsAgainstTheAnimatedBands() throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		painter.draw(mapped(view(3, 1, 0.5, 2), 1), REDUCED, 0);
		painter.close(1);
		painter.close(60_000_001L);
		assertEquals(List.of("r0", "r1", "r2"), paintedKeys(painter));
		@NotNull var header = painter.state(HeaderPaint.class);
		@NotNull var footer = painter.state(FooterPaint.class);
		@NotNull var center = rowState(painter, "r1");
		assertFalse(center.present());
		assertTrue(center.scale() < 1 && center.alpha() > 0 && center.alpha() < 1);
		double top = header.y() + ((HeaderPaint) header.data()).height() * header.scale() / 2;
		double bottom = footer.y() - ((FooterPaint) footer.data()).height() * footer.scale() / 2;
		@NotNull var neighbor = uncutMappedRow(1);
		assertEquals(0.9875, neighbor.scale(), 1e-9, "a single step loses one sixteenth as much scale as four");
		double uncut = center.alpha() * neighbor.alpha();
		for (@NotNull var edge : List.of(rowState(painter, "r0"), rowState(painter, "r2"))) {
			double limit = edge.y() < center.y() ? top : bottom;
			assertTrue(Math.abs(edge.y() - limit) < ((RowPaint) edge.data()).height() * edge.scale() / 2);
			assertEquals(neighbor.scale() * center.scale(), edge.scale(), 1e-9);
			assertEquals(uncut / 2, edge.alpha(), 1e-9, "both half rows fade with the panel");
			@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
			SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(
				new WheelQuadBatch(graphics), RecordingWheelGraphics.markerFont(), null, new TextHost());
			nativePainter.paint(edge, null, ANIMATED);
			nativePainter.finish();
			assertFalse(graphics.batches().isEmpty(), "both ends still expose text");
			for (RecordingWheelGraphics.@NotNull Batch batch : graphics.batches()) {
				assertSame(RecordingWheelGraphics.foreignType(), batch.type());
				RecordingWheelGraphics.@Nullable Clip clip = batch.clip();
				assertNotNull(clip);
				assertTrue(top <= clip.top() && clip.top() < clip.bottom() && clip.bottom() <= bottom);
			}
		}
	}

	@ParameterizedTest @ValueSource(ints = {0, 3})
	void freeHalfRowClipsAndFadesTheOriginalBorderBackgroundAndEachTextLine(int selected) throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		painter.draw(view(9, selected, selected, 3), REDUCED, 0);
		double fullCoverage = painter.rows().getFirst().backgroundAlpha();
		assertTrue(fullCoverage > 0);
		painter.draw(view(9, selected, 0.5, 3), REDUCED, 0);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> row = painter.rows().get(selected);
		@NotNull RowPaint paint = (RowPaint) row.data();
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull TextHost host = new TextHost();
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(graphics),
			RecordingWheelGraphics.markerFont(), null, host);
		@NotNull PoseStack pose = graphics.pose();
		pose.pushPose();
		pose.translate(4.75, 1.25, 0);
		pose.scale(2, 2, 1);
		nativePainter.paint(row, null, REDUCED);
		nativePainter.finish();
		pose.popPose();
		assertTrue(pose.clear());
		assertNull(assertInstanceOf(RecordingWheelGraphics.ClipChange.class, graphics.events().getLast()).clip());
		double edge = row.y() * 2 + 1.25;
		int glyphs = 0, borders = 0, fills = 0, outsideEdges = 0;
		for (RecordingWheelGraphics.@NotNull Batch batch : graphics.batches()) {
			RecordingWheelGraphics.@Nullable Clip clip = batch.clip();
			assertNotNull(clip, "even the deferred border tail must submit before the scissor closes");
			if (selected == 0) assertTrue(clip.top() >= edge, "no header overpaint");
			else assertTrue(clip.bottom() <= edge, "no footer overpaint");
			assertTrue(clip.top() < clip.bottom());
			if (batch.type() == RecordingWheelGraphics.foreignType()) {
				glyphs += batch.vertices().size();
				for (RecordingWheelGraphics.@NotNull Vertex vertex : batch.vertices())
					assertEquals(128 * host.initial.alpha(), (vertex.argb() >>> 24) * host.lastFade, 1e-5);
				continue;
			}
			assertSame(RenderType.gui(), batch.type());
			for (int i = 0; i < batch.vertices().size(); i += 4) {
				int color = batch.vertices().get(i).argb();
				if ((color & 0xFFFFFF) == paint.outlineColor()) {
					borders++;
					assertEquals(128, color >>> 24);
					if (batch.vertices().subList(i, i + 4).stream().allMatch(v -> selected == 0 ? v.y() < edge : v.y() > edge))
						outsideEdges++;
				} else {
					fills++;
					assertEquals(Math.round(255 * fullCoverage / 2), color >>> 24, "half of the active selected-row overlay");
				}
			}
		}
		assertEquals(1, fills);
		assertEquals(4, borders);
		assertEquals(1, outsideEdges, "clip the original border instead of closing a new one at the cut");
		assertEquals(selected == 0 ? 1 : 2, glyphs, "upper edge exposes quality, lower edge exposes name and quantity");
	}

	@Test
	void mappedHalfRowsClipOnlyTextAndLeaveOneFullSizedAuthorizedFrameInTheMiddle() throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		painter.draw(mapped(view(9, 1, 0.5, 1), 0.5), REDUCED, 0);
		@NotNull var selection = painter.state(InventorySelectionPaint.class);
		@NotNull var frame = (InventorySelectionPaint) selection.data();
		assertEquals(painter.state(PanelPaint.class).y(), selection.y());
		assertEquals(1, selection.scale());
		assertEquals(0x100001, frame.outlineColor());
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull TextHost host = new TextHost();
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(graphics),
			RecordingWheelGraphics.markerFont(), null, host);
		graphics.pose().pushPose();
		graphics.pose().translate(4.75, 1.25, 0);
		graphics.pose().scale(2, 2, 1);
		nativePainter.paint(selection, null, REDUCED);
		for (@NotNull var row : painter.rows()) nativePainter.paint(row, null, REDUCED);
		nativePainter.finish();
		graphics.pose().popPose();
		assertTrue(graphics.pose().clear());
		double middle = selection.y() * 2 + 1.25;
		long halfEdge = Math.round(255 * uncutMappedRow(0.5).alpha() / 2);
		int fills = 0, borders = 0, above = 0, below = 0;
		for (RecordingWheelGraphics.@NotNull Batch batch : graphics.batches()) {
			if (batch.type() == RecordingWheelGraphics.foreignType()) {
				RecordingWheelGraphics.@Nullable Clip clip = batch.clip();
				assertNotNull(clip);
				assertTrue(clip.top() >= middle - frame.height() && clip.top() < clip.bottom() && clip.bottom() <= middle + frame.height());
				if (clip.bottom() < middle) above += batch.vertices().size();
				else if (clip.top() > middle) below += batch.vertices().size();
				for (@NotNull var v : batch.vertices()) {
					assertEquals(SpatialOverlayRenderer.TEXT_DISABLED_COLOR & 0xFFFFFF, v.argb() & 0xFFFFFF);
					assertEquals(halfEdge * host.initial.alpha(), (v.argb() >>> 24) * host.lastFade, 1e-5);
				}
				continue;
			}
			assertNull(batch.clip(), "moving content must not repaint or clip the stationary frame");
			for (int i = 0; i < batch.vertices().size(); i += 4) {
				int color = batch.vertices().get(i).argb();
				if (color == 0xFF100001) borders++;
				else {
					assertEquals(214, color >>> 24, "active release emphasis is independent of row fade");
					fills++;
				}
			}
		}
		assertEquals(1, fills);
		assertEquals(4, borders);
		assertEquals(1, above, "only the upper row's quality line remains");
		assertEquals(2, below, "only the lower row's name and quantity remain");
		assertEquals(host.initial, host.state);
	}

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void oddHeightFullRowDecorationStopsAtItsActualBoundaryBeforeTheFooter(@NotNull InventoryInteractionMode mode)
		throws ReflectiveOperationException {
		@NotNull Style style = new Style(100, 100, 1, 1.5, 60, 1, false, true, 8, 100, 0.8, 0.8);
		@NotNull Painter painter = new Painter();
		boolean full = mode == InventoryInteractionMode.FULL_MAPPING;
		painter.draw(full ? mapped(view(5, 2, 2.5, 1), 2.5) : view(5, 2, 0.005, 3), style, 0);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> row = full ? painter.state(InventorySelectionPaint.class) : painter.rows().get(2);
		@NotNull RowPaint paint = full ? ((InventorySelectionPaint) row.data()).row() : (RowPaint) row.data();
		@NotNull State<@NotNull VisualKey, @NotNull Paint> footer = painter.state(FooterPaint.class);
		double footerTop = footer.y() - ((FooterPaint) footer.data()).height() / 2;
		double nextTop = full ? footerTop : painter.rows().getLast().y() - paint.height() / 2;
		assertEquals(1.0, paint.height() % 2, "exercise a half-pixel local edge");
		if (full) assertEquals(footerTop, painter.rows().getLast().y(), 1e-8, "the lower row is half visible");
		else assertTrue(nextTop < footerTop && nextTop > footerTop - 0.5, "the next row barely enters the data strip");
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		SpatialOverlayRenderer.@NotNull FramePainter nativePainter = SpatialOverlayRenderer.nativePainter(graphics, RecordingWheelGraphics.markerFont());
		nativePainter.paint(row, null, style);
		nativePainter.finish();
		assertTrue(graphics.pose().clear());
		for (boolean border : new boolean @NotNull @Unmodifiable [] {false, true}) {
			@NotNull @Unmodifiable List<RecordingWheelGraphics.@NotNull Vertex> vertices = graphics.batches().stream()
				.filter(batch -> batch.type() == RenderType.gui()).flatMap(batch -> batch.vertices().stream())
				.filter(vertex -> ((vertex.argb() & 0xFFFFFF) == paint.outlineColor()) == border).toList();
			assertFalse(vertices.isEmpty());
			double top = vertices.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).min().orElseThrow();
			double bottom = vertices.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).max().orElseThrow();
			assertTrue(bottom <= footerTop, "even the last deferred quad must not reach the footer");
			assertEquals(nextTop, bottom, 1e-4);
			assertEquals(row.y(), (top + bottom) / 2, 1e-4, "foreground and background share the logical center");
		}
	}

	private static @NotNull @Unmodifiable List<@NotNull Row> iconRows(@NotNull InventoryResourceKind kind, int index) {
		@NotNull List<@NotNull Row> rows = new ArrayList<>(view(4, index, 0, 3).rows());
		@NotNull Component name = Component.literal("icon");
		SpatialInventoryView.@NotNull RowDisplay display = kind == InventoryResourceKind.ITEM
			? new SpatialInventoryView.RowDisplay(name, new ItemStack(Items.STONE)) : new SpatialInventoryView.RowDisplay(name, Fluids.WATER);
		rows.set(index, new Row(kind, "icon", "icon", 3L, null, null, Status.READY, 0x123456, display));
		return List.copyOf(rows);
	}

	private static @NotNull Painter iconPanel(@NotNull InventoryInteractionMode mode,
		@NotNull InventoryResourceKind kind, int index, double start) {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = new SpatialInventoryView("icons", true, iconRows(kind, index), index,
			start, 3, true, Status.READY, 0, 0).withInteraction(mode);
		if (mode == InventoryInteractionMode.FULL_MAPPING && start == 0.5) {
			double tie = index == 0 ? 0.5 : 2.5;
			list = mapped(list.withWindow(tie, 1), tie);
		} else if (mode == InventoryInteractionMode.FULL_MAPPING && start != 0) {
			// A neighboring sliver reaches the strip while the selected icon is still wholly inside.
			double center = index == 2 ? 1.51 : 1.49;
			list = mapped(list.withWindow(center - 1, 3), center);
		}
		painter.draw(list, REDUCED, 0);
		return painter;
	}

	private static final int ICON_COLOR = 0xFF876543;

	@NotNullByDefault
	private record IconQuad(double left, double top, double right, double bottom, RecordingWheelGraphics.@NotNull Clip clip) {}

	private static @NotNull IconQuad submittedIcon(@NotNull RecordingWheelGraphics graphics) {
		RecordingWheelGraphics.@NotNull Batch icon = graphics.batches().stream()
			.filter((RecordingWheelGraphics.@NotNull Batch batch) -> batch.vertices().getFirst().argb() == ICON_COLOR)
			.findFirst().orElseThrow();
		RecordingWheelGraphics.@Nullable Clip clip = icon.clip();
		assertNotNull(clip, "even a fully visible icon needs a slot clip");
		@NotNull @Unmodifiable List<RecordingWheelGraphics.@NotNull Vertex> vertices = icon.vertices();
		assertEquals(4, vertices.size());
		return new IconQuad(vertices.stream().mapToDouble(RecordingWheelGraphics.Vertex::x).min().orElseThrow(),
			vertices.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).min().orElseThrow(),
			vertices.stream().mapToDouble(RecordingWheelGraphics.Vertex::x).max().orElseThrow(),
			vertices.stream().mapToDouble(RecordingWheelGraphics.Vertex::y).max().orElseThrow(), clip);
	}

	/** The integer clip contains the entire transformed interval. Removing either edge pixel would cut it. */
	private static void assertTightCover(int start, int end, double near, double far) {
		assertTrue(start <= near && far <= end, () -> "clip [" + start + ", " + end + ") cuts icon [" + near + ", " + far + ")");
		assertTrue(start + 1 > near && end - 1 < far, "the clip must not grant an oversized model an extra pixel");
	}

	private static @NotNull IconQuad drawFullRowIcon(@NotNull State<@NotNull VisualKey, @NotNull Paint> row,
		double dx, double dy, int overhang) throws ReflectiveOperationException {
		return drawIcon(row, dx, dy, overhang, REDUCED);
	}

	private static @NotNull IconQuad drawIcon(@NotNull State<@NotNull VisualKey, @NotNull Paint> row,
		double dx, double dy, int overhang, @NotNull Style style) throws ReflectiveOperationException {
		return submittedIcon(drawIconBatches(row, dx, dy, overhang, style));
	}

	private static @NotNull RecordingWheelGraphics drawIconBatches(@NotNull State<@NotNull VisualKey, @NotNull Paint> row,
		double dx, double dy, int overhang, @NotNull Style style) throws ReflectiveOperationException {
		@NotNull RowPaint paint = (RowPaint) row.data();
		assertTrue(row.alpha() > 0);
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull WheelQuadBatch batch = new WheelQuadBatch(graphics);
		graphics.pose().pushPose();
		graphics.pose().translate(row.x() + dx, row.y() + dy, 0);
		graphics.pose().scale((float) row.scale(), (float) row.scale(), 1);
		SpatialOverlayRenderer.paintRow(batch, RecordingWheelGraphics.markerFont(), paint, style, row.alpha(), row.backgroundAlpha(), new TextHost(),
			(@NotNull GuiGraphics gui, @NotNull ItemStack stack, int x, int y, float tint, float alpha,
				@NotNull Row item, @NotNull WheelRenderAttempt attempt) -> {
				assertEquals(InventoryResourceKind.ITEM, paint.row().resourceKind());
				assertTrue(stack.is(Items.STONE));
				fillIcon(gui, x, y, tint, alpha, row.alpha(), overhang);
			}, (@NotNull GuiGraphics gui, @NotNull Fluid fluid, @Nullable String id, int x, int y, float tint, float alpha) -> {
				assertEquals(InventoryResourceKind.FLUID, paint.row().resourceKind());
				assertSame(Fluids.WATER, fluid);
				fillIcon(gui, x, y, tint, alpha, row.alpha(), overhang);
			});
		graphics.pose().popPose();
		batch.finish();
		assertTrue(graphics.pose().clear());
		return graphics;
	}

	@ParameterizedTest @EnumSource(InventoryResourceKind.class)
	void mappedIconsKeepTheSameDistanceScaleWhileFadingOutAndBackIn(@NotNull InventoryResourceKind kind)
		throws ReflectiveOperationException {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = new SpatialInventoryView("icons", true, iconRows(kind, 3), 2, 1, 3, true, Status.READY, 0, 0);
		@NotNull var near = uncutMappedRow(1.125);
		@NotNull var far = uncutMappedRow(1.25);
		assertTrue(far.scale() < near.scale(), "the two interior control rows have different scales");
		long time = 0;
		for (double distance : List.of(1.125, 1.25, 1.125)) {
			double center = 3 - distance;
			painter.draw(mapped(list.withWindow(center - 1, 3), center), REDUCED, time++);
			@NotNull var row = rowState(painter, "icon");
			@NotNull var control = distance == 1.25 ? far : near;
			@NotNull IconQuad icon = drawIcon(row, 0, 0, 0, REDUCED);
			assertEquals(16 * control.scale(), icon.right() - icon.left(), 1e-4);
			assertEquals(16 * control.scale(), icon.bottom() - icon.top(), 1e-4);
			assertEquals(control.alpha() * (distance == 1.25 ? 0.5 : 0.75), row.alpha(), 1e-9);
		}
	}

	@ParameterizedTest @EnumSource(InventoryResourceKind.class)
	void smallOneSlotStripPreservesTheExposedEndOfBothHalfIcons(@NotNull InventoryResourceKind kind)
		throws ReflectiveOperationException {
		@NotNull Style style = Style.fromLegacyFontSizes(100, 100, 100, 70, 60, 1, false, true, 8, 100, 0.30, 0.30);
		@NotNull Painter painter = new Painter();
		@NotNull Component name = Component.literal("icon");
		SpatialInventoryView.@NotNull RowDisplay display = kind == InventoryResourceKind.ITEM
			? new SpatialInventoryView.RowDisplay(name, new ItemStack(Items.STONE)) : new SpatialInventoryView.RowDisplay(name, Fluids.WATER);
		@NotNull @Unmodifiable List<@NotNull Row> rows = List.of(
			new Row(kind, "top", "icon", 3L, null, null, Status.READY, null, display),
			new Row(kind, "bottom", "icon", 2L, null, null, Status.READY, null, display));
		painter.draw(mapped(new SpatialInventoryView("small", true, rows, 1, 0.5, 1, true, Status.READY, 0, 0), 0.5), style, 0, SMALL);
		@NotNull var header = painter.state(HeaderPaint.class);
		@NotNull var footer = painter.state(FooterPaint.class);
		double top = header.y() + ((HeaderPaint) header.data()).height() / 2;
		double bottom = footer.y() - ((FooterPaint) footer.data()).height() / 2;
		assertEquals(18, bottom - top, 1e-8, "exercise the minimal icon-height strip");
		assertEquals(List.of("top", "bottom"), paintedKeys(painter));
		for (@NotNull var row : painter.rows()) {
			assertEquals(HALF_STEP_SCALE, row.scale(), 1e-8);
			@NotNull IconQuad icon = drawIcon(row, 0, 0, 0, style);
			assertEquals(16 * HALF_STEP_SCALE, icon.bottom() - icon.top(), 1e-4);
			double visibleTop = Math.max(top, icon.top()), visibleBottom = Math.min(bottom, icon.bottom());
			assertEquals((icon.bottom() - icon.top()) / 2, visibleBottom - visibleTop, 1e-4);
			assertTightCover(icon.clip().top(), icon.clip().bottom(), visibleTop, visibleBottom);
			assertTrue(icon.clip().top() >= top && icon.clip().bottom() <= bottom, "no icon ink crosses into either band");
			assertEquals(icon.clip(), drawIcon(row, 0, 0, 16, style).clip(), "an oversized model cannot escape the visible slot");
		}
	}

	@ParameterizedTest @EnumSource(InventoryResourceKind.class)
	void faintMappedIconKeepsItsLastPixelButSkipsAnEmptyScreenClip(@NotNull InventoryResourceKind kind)
		throws ReflectiveOperationException {
		boolean top = kind == InventoryResourceKind.ITEM;
		@NotNull Style style = new Style(100, 100, 1, 0.7, false, true);
		@NotNull Painter painter = new Painter();
		double distance = 0.90625;
		double center = top ? distance : 3 - distance;
		@NotNull SpatialInventoryView list = new SpatialInventoryView("icons", true, iconRows(kind, top ? 0 : 3), top ? 1 : 2,
			center, 1, true, Status.READY, 0, 0);
		painter.draw(mapped(list, center), style, 1);
		@NotNull var edge = rowState(painter, "icon");
		assertEquals(uncutMappedRow(distance).scale(), edge.scale(), 1e-9);
		assertTrue(edge.alpha() > 0 && edge.alpha() < 0.1);
		@NotNull IconQuad icon = drawIcon(edge, 0, 0, 0, style);
		assertEquals(1, icon.clip().bottom() - icon.clip().top());
		double exposed = top ? icon.bottom() - icon.clip().top() : icon.clip().bottom() - icon.top();
		assertTrue(exposed > 0 && exposed < 1);
		// Translate the entire strip just enough that inward rounding leaves no drawable pixel.
		double shift = (top ? 1 : -1) * (1 - exposed) / 2;
		@NotNull RecordingWheelGraphics empty = drawIconBatches(edge, 0, shift, 16, style);
		assertTrue(empty.batches().isEmpty(), "an oversized model cannot escape an empty icon clip");
		assertEquals(0, empty.scissorRestores());
	}

	private static void fillIcon(@NotNull GuiGraphics graphics, int x, int y, float tint, float alpha, double expectedAlpha, int overhang) {
		assertEquals(1f, tint);
		assertEquals(expectedAlpha, alpha, 1e-6);
		graphics.fill(x - overhang, y - overhang, x + 16 + overhang, y + 16 + overhang, ICON_COLOR);
	}

	@ParameterizedTest
	@CsvSource({"FREE,ITEM,0.5,0.5", "FREE,FLUID,0.5,0.5", "FULL_MAPPING,ITEM,0.5,0.5", "FULL_MAPPING,FLUID,0.5,0.5",
		"FREE,ITEM,0.25,0.75", "FREE,FLUID,0.25,0.75", "FULL_MAPPING,ITEM,0.25,0.75", "FULL_MAPPING,FLUID,0.25,0.75"})
	void aFullIconKeepsAllSixteenPixelsAndItsSubpixelPose(@NotNull InventoryInteractionMode mode,
		@NotNull InventoryResourceKind kind, double fractionX, double fractionY) throws ReflectiveOperationException {
		@NotNull State<@NotNull VisualKey, @NotNull Paint> row = rowState(iconPanel(mode, kind, 1, 0), "icon");
		assertEquals(1, row.alpha());
		double x = Math.floor(row.x()) + fractionX, y = Math.floor(row.y()) + fractionY;
		@NotNull IconQuad icon = drawFullRowIcon(row, x - row.x(), y - row.y(), 0);
		assertEquals(16, icon.right() - icon.left(), 1e-5);
		assertEquals(16, icon.bottom() - icon.top(), 1e-5);
		assertEquals(fractionX, icon.left() - Math.floor(icon.left()), 1e-5, "the icon follows the row, not the scissor grid");
		assertEquals(y, (icon.top() + icon.bottom()) / 2, 1e-5);
		assertAll(() -> assertTightCover(icon.clip().left(), icon.clip().right(), icon.left(), icon.right()),
			() -> assertTightCover(icon.clip().top(), icon.clip().bottom(), icon.top(), icon.bottom()));
	}

	@ParameterizedTest @CsvSource({"FREE,ITEM", "FREE,FLUID", "FULL_MAPPING,ITEM", "FULL_MAPPING,FLUID"})
	void oversizedModelsOnFullRowsBesideASliverCannotEscapeTheirIconSlot(@NotNull InventoryInteractionMode mode,
		@NotNull InventoryResourceKind kind) throws ReflectiveOperationException {
		boolean atBottom = kind == InventoryResourceKind.ITEM;
		int index = atBottom ? 2 : 1;
		@NotNull Painter painter = iconPanel(mode, kind, index, atBottom ? 0.005 : 0.995);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> row = rowState(painter, "icon");
		@NotNull RowPaint paint = (RowPaint) row.data();
		@NotNull State<@NotNull VisualKey, @NotNull Paint> header = painter.state(HeaderPaint.class);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> footer = painter.state(FooterPaint.class);
		// Compare a resource pack's 3x model with a normal icon drawn in exactly the same fractional pose.
		@NotNull var sliver = atBottom ? painter.rows().getLast() : painter.rows().getFirst();
		assertTrue(sliver.alpha() > 0 && sliver.alpha() < 0.1);
		@NotNull IconQuad normal = drawFullRowIcon(row, 0.5, 0, 0);
		@NotNull IconQuad model = drawFullRowIcon(row, 0.5, 0, 16);
		RecordingWheelGraphics.@NotNull Clip clip = model.clip();
		assertEquals(normal.clip(), clip);
		assertTightCover(clip.left(), clip.right(), normal.left(), normal.right());
		assertTightCover(clip.top(), clip.bottom(), normal.top(), normal.bottom());
		double rowTop = row.y() - paint.height() * row.scale() / 2, rowBottom = row.y() + paint.height() * row.scale() / 2;
		assertTrue(model.top() < rowTop && model.bottom() > rowBottom);
		assertTrue(clip.top() >= rowTop && clip.bottom() <= rowBottom);
		assertTrue(clip.left() >= row.x() + 0.5 - paint.width() * row.scale() / 2 && clip.right() <= row.x() + 0.5 + paint.width() * row.scale() / 2);
		assertTrue(clip.top() >= header.y() + ((HeaderPaint) header.data()).height() / 2);
		assertTrue(clip.bottom() <= footer.y() - ((FooterPaint) footer.data()).height() / 2);
	}

	@ParameterizedTest @CsvSource({"ITEM,1", "FLUID,1", "ITEM,2", "FLUID,2"})
	void movingMappedIconClipsAtTheUnscaledPanelBoundaryNotAtAScaledCopy(@NotNull InventoryResourceKind kind, int slots)
		throws ReflectiveOperationException {
		boolean top = kind == InventoryResourceKind.ITEM;
		@NotNull Painter painter = new Painter();
		double offset = slots == 1 ? 0.375 : 0.875;
		double center = top ? 1 + offset : 1 - offset;
		@NotNull SpatialInventoryView list = new SpatialInventoryView("icons", true, iconRows(kind, 1), 1,
			Math.max(0, center - (slots - 1) / 2.0), slots, true, Status.READY, 0, 0);
		painter.draw(mapped(list, center), REDUCED, 1);
		@NotNull var row = rowState(painter, "icon");
		@NotNull var header = painter.state(HeaderPaint.class);
		@NotNull var footer = painter.state(FooterPaint.class);
		double limit = top ? header.y() + ((HeaderPaint) header.data()).height() / 2 : footer.y() - ((FooterPaint) footer.data()).height() / 2;
		assertTrue(Math.abs(row.y() - limit) > 1.0 && row.scale() < 1, "a nonzero clip offset exposes a double-applied scale");
		@NotNull IconQuad icon = drawFullRowIcon(row, 0, 0, 0);
		assertTrue(icon.top() < limit && limit < icon.bottom());
		if (top) assertEquals(Math.ceil(limit), icon.clip().top());
		else assertEquals(Math.floor(limit), icon.clip().bottom());
	}

	@ParameterizedTest @CsvSource({"FREE,ITEM", "FREE,FLUID", "FULL_MAPPING,ITEM", "FULL_MAPPING,FLUID"})
	@SuppressWarnings("deprecation") // Exercise the host managed buffer lifecycle, not a mock queue.
	void partialIconsShareTheRowFadeAndClipWithoutTintingOrClippingAdjacentBatches(@NotNull InventoryInteractionMode mode,
		@NotNull InventoryResourceKind kind) throws ReflectiveOperationException {
		boolean atTop = kind == InventoryResourceKind.ITEM;
		int index = atTop ? 0 : 3;
		@NotNull Painter painter = iconPanel(mode, kind, index, 0.5);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> row = rowState(painter, "icon");
		double endScale = mode == InventoryInteractionMode.FULL_MAPPING ? HALF_STEP_SCALE : 1;
		float endAlpha = mode == InventoryInteractionMode.FULL_MAPPING ? (float) (uncutMappedRow(0.5).alpha() / 2) : 0.5f;
		assertEquals(endScale, row.scale(), 1e-9);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> header = painter.state(HeaderPaint.class);
		@NotNull State<@NotNull VisualKey, @NotNull Paint> footer = painter.state(FooterPaint.class);
		double edge = atTop ? header.y() + ((HeaderPaint) header.data()).height() / 2
			: footer.y() - ((FooterPaint) footer.data()).height() / 2;
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull WheelQuadBatch batch = new WheelQuadBatch(graphics);
		@NotNull List<@NotNull InventoryResourceKind> routes = new ArrayList<>();
		graphics.drawManaged(() -> {
			batch.fill(0, 0, 1, 1, 0xFF123123);
			batch.fill(1, 0, 2, 1, 0xFF123123);
			graphics.pose().pushPose();
			graphics.pose().translate(row.x(), row.y(), 0);
			graphics.pose().scale((float) row.scale(), (float) row.scale(), 1);
			SpatialOverlayRenderer.paintRow(batch, RecordingWheelGraphics.markerFont(), (RowPaint) row.data(), REDUCED,
				row.alpha(), row.backgroundAlpha(), new TextHost(), (@NotNull GuiGraphics gui, @NotNull ItemStack stack, int x, int y, float tint,
					float alpha, @NotNull Row item, @NotNull WheelRenderAttempt attempt) -> {
					assertTrue(stack.is(Items.STONE));
					paintHalfIcon(gui, x, y, tint, alpha, endAlpha);
					routes.add(InventoryResourceKind.ITEM);
				}, (@NotNull GuiGraphics gui, @NotNull Fluid fluid, @Nullable String id, int x, int y, float tint, float alpha) -> {
					assertSame(Fluids.WATER, fluid);
					paintHalfIcon(gui, x, y, tint, alpha, endAlpha);
					routes.add(InventoryResourceKind.FLUID);
				});
			graphics.pose().popPose();
			batch.fill(0, 2, 1, 3, 0xFF123123);
			batch.finish();
		});
		assertEquals(List.of(kind), routes);
		assertTrue(graphics.pose().clear());
		assertNull(graphics.batches().getFirst().clip());
		assertNull(graphics.batches().getLast().clip());
		assertEquals(12, graphics.batches().stream().filter(b -> b.clip() == null).flatMap(b -> b.vertices().stream())
			.filter(v -> v.argb() == 0xFF123123).count(), "all three unrelated quads submit outside the row clip");
		@NotNull IconQuad icon = submittedIcon(graphics);
		RecordingWheelGraphics.@NotNull Clip clip = icon.clip();
		assertEquals(16 * endScale, icon.bottom() - icon.top(), 1e-4);
		assertEquals(16 * endScale, icon.right() - icon.left(), 1e-4);
		assertTightCover(clip.left(), clip.right(), icon.left(), icon.right());
		assertEquals(edge, (icon.top() + icon.bottom()) / 2, 1e-5, "the data edge cuts through the original icon center");
		assertTrue(clip.top() < clip.bottom());
		if (atTop) {
			assertTrue(edge <= clip.top() && clip.top() < edge + 1, "stop at the first whole pixel below the header");
			assertTrue(icon.bottom() <= clip.bottom() && clip.bottom() < icon.bottom() + 1, "preserve the icon's lower edge");
		} else {
			assertTrue(edge - 1 < clip.bottom() && clip.bottom() <= edge, "stop at the last whole pixel above the footer");
			assertTrue(icon.top() - 1 < clip.top() && clip.top() <= icon.top(), "preserve the icon's upper edge");
		}
	}

	private static void paintHalfIcon(@NotNull GuiGraphics graphics, int x, int y, float tint, float alpha, float expectedAlpha) {
		assertEquals(1.0f, tint);
		assertEquals(expectedAlpha, alpha, 1e-6f);
		graphics.fill(x, y, x + 16, y + 16, ICON_COLOR);
		graphics.flush(); // Submit the terminal icon while its clip is live, even in a managed GUI batch.
	}

	@ParameterizedTest @ValueSource(booleans = {true, false})
	void failingClippedItemNeverFlushesPartialWorkAndRestoresOnlyAtKnownHudEntry(boolean hud) throws ReflectiveOperationException {
		@NotNull State<@NotNull VisualKey, @NotNull Paint> row = iconPanel(InventoryInteractionMode.FULL_MAPPING,
			InventoryResourceKind.ITEM, 0, 0.5).rows().getFirst();
		double expectedAlpha = uncutMappedRow(0.5).alpha() / 2;
		@NotNull RecordingWheelGraphics graphics = new RecordingWheelGraphics();
		@NotNull WheelQuadBatch batch = new WheelQuadBatch(graphics, hud ? SpatialOverlayRenderer.FrameEntry.UNMANAGED_HUD_HEAD
			: SpatialOverlayRenderer.FrameEntry.UNKNOWN);
		@NotNull IllegalStateException failure = new IllegalStateException("item submission");
		graphics.pose().translate(row.x(), row.y(), 0);
		graphics.pose().scale((float) row.scale(), (float) row.scale(), 1);
		assertSame(failure, assertThrows(IllegalStateException.class, () -> SpatialOverlayRenderer.paintRow(batch,
			RecordingWheelGraphics.markerFont(), (RowPaint) row.data(), REDUCED, row.alpha(), row.backgroundAlpha(), new TextHost(),
			(@NotNull GuiGraphics gui, @NotNull ItemStack stack, int x, int y, float tint, float alpha,
				@NotNull Row item, @NotNull WheelRenderAttempt attempt) -> {
				assertEquals(1f, tint);
				assertEquals(expectedAlpha, alpha, 1e-6);
				RecordingWheelGraphics.@Nullable Clip clip = assertInstanceOf(RecordingWheelGraphics.ClipChange.class,
					graphics.events().getLast()).clip();
				assertNotNull(clip);
				assertTrue(clip.top() >= row.y() && clip.bottom() > clip.top());
				graphics.queueMarker(RecordingWheelGraphics.foreignType(), 0xFF010203);
				throw failure;
			}, SpatialFluidIconRenderer::draw)));
		assertEquals(hud, assertInstanceOf(RecordingWheelGraphics.ClipChange.class, graphics.events().getLast()).clip() == null);
		assertEquals(4, graphics.pendingGlyphs(), "exception cleanup must not submit the partially written host queue");
	}

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void reorderSubmenuAndDetachedExitOnlyProjectTheLastWindow(@NotNull InventoryInteractionMode mode) {
		@NotNull Painter painter = new Painter();
		boolean full = mode == InventoryInteractionMode.FULL_MAPPING;
		@NotNull SpatialInventoryView original = view(9, 4, 1.5, full ? 7 : 3).withInteraction(mode);
		painter.draw(original, REDUCED, 0);
		@NotNull List<@NotNull Row> reordered = new ArrayList<>(original.rows());
		Collections.swap(reordered, 1, 2);
		@NotNull SpatialInventoryView next = new SpatialInventoryView("preview", true, reordered, 4, 1.5, original.visibleRows(), true, Status.READY, 20, -16)
			.withInteraction(mode);
		painter.draw(next, ANIMATED, 1);
		@NotNull @Unmodifiable List<@NotNull String> expected = full ? List.of("r2", "r1", "r3", "r4", "r5", "r6", "r7")
			: List.of("r2", "r1", "r3", "r4");
		assertEquals(expected, painter.rows().stream().map(s -> ((RowPaint) s.data()).row().key()).toList());
		painter.draw(next.withNavigation("r4", false, false), ANIMATED, 2);
		assertEquals(1, painter.rows().size());
		assertEquals("r4", ((RowPaint) painter.rows().getFirst().data()).row().key());
		assertNull(((RowPaint) painter.rows().getFirst().data()).outlineColor());
		assertNull(painter.motion().thumb());
		assertTrue(painter.footer(600).isEmpty());
		if (mode == InventoryInteractionMode.FREE) {
			assertTrue(painter.states.stream().noneMatch(s -> s.data() instanceof SpatialOverlayRenderer.InventoryBackPaint
				|| s.data() instanceof SpatialOverlayRenderer.InventoryBackSectorPaint));
		}
		painter.close(3);
		painter.close(40_000_003L);
		assertEquals(List.of("r4"), painter.rows().stream().map(s -> ((RowPaint) s.data()).row().key()).toList());
		@NotNull State<@NotNull VisualKey, @NotNull Paint> fading = painter.rows().getFirst();
		assertFalse(fading.present());
		assertTrue(fading.alpha() > 0 && fading.alpha() < (full ? 1 : 0.5));
		assertEquals(painter.state(PanelPaint.class).alpha() * (full ? 1 : 0.5), fading.alpha(), 1e-9);
		painter.draw(next, ANIMATED, 41_000_000L);
		painter.draw(next, ANIMATED, 1_000_000_000L);
		assertEquals(expected, painter.rows().stream().map(s -> ((RowPaint) s.data()).row().key()).toList());
	}

	@Test void clickableFramesShareInputBoundsAcrossPanScaleAndPartialRowChangesWithoutOldSideHints() {
		@NotNull Painter painter = new Painter();
		@NotNull Style style = new Style(100, 100, 0.7, 1.25, 60, 1, false, false, 8, 100, 0.8, 0.8);
		@NotNull SpatialInventoryView list = view(20, -1, 7.75, 3).withNavigation(null, true, false).withButtons(7, false, null);
		painter.draw(list, style, 0);
		int step = 0;
		for (int index : List.of(7, 10, 8)) {
			SpatialController.@NotNull Viewport viewport = new SpatialController.Viewport(720, 360, 13.5 - step, 3.75 + step);
			@NotNull SpatialInventoryView sample = list.withButtons(index, true, null);
			painter.draw(sample, style, 70_000_000L + step++, viewport);
			SpatialInventoryLayout.@NotNull Metrics input = SpatialInventoryLayout.measureForInput(sample, viewport.width(), viewport.height(),
				painter.lineHeight(), style.inventoryTextScale(), style.inventoryMaxWidthFraction(), style.inventoryMaxHeightFraction(), painter::width);
			@NotNull SpatialInventoryLayout layout = input.layout(sample, 0, 0);
			assertEquals(2, painter.states.stream().filter(state -> state.data() instanceof InventorySidePaint).count());
			assertTrue(painter.states.stream().noneMatch(state -> state.data() instanceof SpatialOverlayRenderer.InventoryBackSectorPaint
				|| state.data() instanceof InventoryRailPaint), "only the buttons offer navigation");
			assertTrue(painter.rows().stream().noneMatch(row -> ((RowPaint) row.data()).outlineColor() != null));
			for (@NotNull State<@NotNull VisualKey, @NotNull Paint> state : painter.states) {
				if (!(state.data() instanceof InventorySidePaint side)) continue;
				boolean back = side instanceof SpatialOverlayRenderer.InventoryBackPaint;
				SpatialInventoryLayout.@NotNull Button hit = back ? layout.backButton(input.buttons()) : layout.intentButton(input.buttons(), index);
				assertEquals(!back, side.focused());
				double x = state.x() - viewport.centerX() - viewport.viewX();
				double y = state.y() - viewport.centerY() - viewport.viewY();
				assertEquals(hit.left(), x + state.scale() * side.frame().left(), 1e-9);
				assertEquals(hit.right(), x + state.scale() * side.frame().right(), 1e-9);
				assertEquals(hit.top(), y + state.scale() * side.frame().top(), 1e-9);
				assertEquals(hit.bottom(), y + state.scale() * side.frame().bottom(), 1e-9);
			}
		}
		@NotNull @Unmodifiable List<@NotNull Label> hints = painter.footer(600);
		assertEquals(1, hints.size());
		assertEquals(Component.translatable(SpatialInventoryLayout.SCROLL_HINT), hints.getFirst().text());
		painter.draw(list.withButtons(-1, false, null).withBackAffordance(true), style, 71_000_000L);
		assertEquals(hints, painter.footer(600), "the wheel remains available even over Back");
		assertTrue(painter.states.stream().noneMatch(state -> state.data() instanceof SpatialOverlayRenderer.InventoryIntentPaint));
		painter.draw(list.withNavigation("r8", false, false), style, 72_000_000L);
		assertTrue(painter.states.stream().noneMatch(state -> state.data() instanceof InventorySidePaint), "no stale controls under the row menu");
	}

	@Test void footerShowsTheWheelOnlyForHiddenRowsAndKeepsForwardOnTheOppositeSide() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView list = view(3, 0, 0, 2);
		painter.draw(list, REDUCED, 0);
		@NotNull @Unmodifiable List<@NotNull Label> wide = painter.footer(600);
		assertEquals(2, wide.size());
		assertEquals(Component.translatable("pingforit.spatial.inventory.scroll_hint"), wide.getFirst().text());
		assertTrue(wide.getFirst().x() + wide.getFirst().width() <= wide.getLast().x());
		@NotNull @Unmodifiable List<@NotNull Label> narrow = painter.footer(80);
		assertTrue(narrow.getFirst().width() < wide.getFirst().width());
		assertTrue(narrow.getFirst().x() + narrow.getFirst().width() <= narrow.getLast().x());
		painter.draw(list.withBackAffordance(true), REDUCED, 1);
		assertNotEquals(wide.getFirst().color(), painter.footer(600).getFirst().color());
		painter.draw(view(2, 0, 0, 2), REDUCED, 2);
		assertEquals(List.of(wide.getLast()), painter.footer(600), "all rows fit: only Forward remains");
		painter.draw(view(0, -1, 0, 2), REDUCED, 3);
		assertTrue(painter.footer(600).isEmpty());
		painter.draw(list, REDUCED, 4);
		assertTrue(painter.rows().getFirst().backgroundAlpha() > 0);
		painter.draw(view(3, -1, 0, 2), ANIMATED, 5);
		assertEquals(List.of(wide.getFirst()), painter.footer(600), "unselected but scrollable: only the wheel hint remains");
		assertTrue(painter.rows().stream().allMatch(s -> s.backgroundAlpha() == 0), "Free does not fade a prior highlight over a miss");
	}

	@Test void narrowScanningTitleRetainsTheProvisionalMarkThroughFinalTextClipping() {
		@NotNull Painter painter = new Painter();
		@NotNull SpatialInventoryView ready = view(300, 122, 120, 4);
		SpatialInventoryView.@NotNull ResourceGroup lane = new SpatialInventoryView.ResourceGroup(InventoryResourceKind.ITEM,
			"items", Status.UPDATING);
		@NotNull SpatialInventoryView scanning = ready.withResourceGroups(List.of(lane));
		painter.draw(scanning, REDUCED, 0);
		// A 20% panel on a 320-unit viewport leaves 56 units for the title. Both the
		// ordinary numeric title and the compact partial title fit, but only one is truthful.
		assertEquals("123/300+", painter.header(64).getString());
		assertEquals(Component.translatable("pingforit.spatial.inventory.discovered_position", 123, 300),
			painter.header(600));
		assertEquals("300+", painter.header(48).getString(), "when even the position cannot fit, retain the discovered count");
		assertEquals("+", painter.header(20).getString(), "never truncate the count into a smaller, apparently final number");
		painter.draw(scanning.withStatusMessage(Component.literal("additional status")), REDUCED, 1);
		assertEquals("123/300+", painter.header(56).getString(), "a trailing ellipsis must not displace the qualifier");
		painter.draw(view(0, -1, 0, 4).withResourceGroups(List.of(lane)), REDUCED, 2);
		assertEquals("0+", painter.header(20).getString(), "an empty scan has no selected position");
		painter.draw(view(300, -1, 120.5, 4).withResourceGroups(List.of(lane)), REDUCED, 2);
		assertEquals(Component.translatable("pingforit.spatial.inventory.discovered", 300), painter.header(600));
		painter.draw(ready, REDUCED, 3);
		assertEquals("123 / 300", painter.header(64).getString());
		painter.draw(scanning.withInteraction(InventoryInteractionMode.FULL_MAPPING), REDUCED, 4);
		assertEquals("123 / 300", painter.header(64).getString());
	}

	@Test void anUpdatingLaneQualifiesTheTotalWithoutChangingTheSelectionOrTheFullMappingTitle() {
		var painter = new Painter();
		var ready = view(8, 4, 1, 4);
		var scanning = ready.withResourceGroups(List.of(new SpatialInventoryView.ResourceGroup(InventoryResourceKind.ITEM,
			"items", Status.READY), new SpatialInventoryView.ResourceGroup(InventoryResourceKind.FLUID, "fluids", Status.UPDATING)));
		painter.draw(scanning, REDUCED, 0);
		assertEquals(Component.translatable("pingforit.spatial.inventory.discovered_position", 5, 8), painter.header(600));
		painter.draw(scanning.withInteraction(InventoryInteractionMode.FULL_MAPPING), REDUCED, 1);
		assertEquals("5 / 8", painter.header(600).getString());
		assertEquals(List.of(Component.translatable("pingforit.spatial.inventory.scroll_hint"),
			Component.translatable("pingforit.spatial.inventory.mouse_hint")), painter.footer(600).stream().map(Label::text).toList());
	}
}
