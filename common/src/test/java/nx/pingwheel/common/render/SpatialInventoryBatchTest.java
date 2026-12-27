package nx.pingwheel.common.render;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.render.RecordingWheelGraphics.Clip;
import nx.pingwheel.common.render.SpatialInventoryTextFade.Snapshot;
import nx.pingwheel.common.render.SpatialInventoryView.Row;
import nx.pingwheel.common.render.SpatialInventoryView.RowDisplay;
import nx.pingwheel.common.render.SpatialInventoryView.Status;
import nx.pingwheel.common.render.SpatialOverlayRenderer.RowPaint;
import nx.pingwheel.common.render.SpatialOverlayRenderer.Style;
import nx.pingwheel.common.topology.DoubleChestFixture;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static nx.pingwheel.common.config.InventoryInteractionMode.FREE;
import static nx.pingwheel.common.config.InventoryInteractionMode.FULL_MAPPING;
import static nx.pingwheel.common.render.SpatialOverlayRenderer.FrameEntry.UNMANAGED_HUD_HEAD;
import static org.junit.jupiter.api.Assertions.*;

/** Count completed host meshes, not flushes, buffer requests or calls to Font.drawInBatch. */
@NotNullByDefault
class SpatialInventoryBatchTest {
	private static final int WIDTH = 640, HEIGHT = 360, OUTLINE = 0x2196F3;
	private static final @NotNull Style STYLE = new Style(100, 100, 1, 1, 60, 1, false, true, 8, 100, 0.8, 0.8);
	private static final @NotNull Point ORIGIN = new Point(0, 0);
	private static final @NotNull String GROUP = "pingforit.inventory.group.item";
	private static final @NotNull Snapshot INITIAL = new Snapshot(1, 1, 1, 1, true, true);

	@BeforeAll static void bootstrap() { RecordingWheelGraphics.bootstrap(); }

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void compatibleVisibleRowsShareRealTextMeshes(@NotNull InventoryInteractionMode mode) {
		// At the half-step the two central mapped rows have equal scale and modulation.
		// The other pairs need not batch, nor must every label be safe to combine.
		@NotNull SpatialInventoryView view = list(mode, 4, 0, 9, 3.5, "");
		try (@NotNull Frame frame = new Frame(false)) {
			@NotNull SpatialInventoryLayout layout = frame.draw(view, ORIGIN);
			@NotNull var rowsByMesh = new LinkedHashMap<@NotNull Integer, @NotNull Set<@NotNull Integer>>();
			@NotNull String group = Component.translatable(GROUP).getString().replace(" ", "");
			assertFalse(group.isEmpty());
			for (int i = 0; i < view.rows().size(); i++) {
				@NotNull @Unmodifiable List<@NotNull Quad> glyphs = frame.row(layout, i);
				@NotNull Row row = view.rows().get(i);
				assertEquals(row.label() + "x" + row.count() + group, letters(glyphs), "visible ink of row " + i);
				int color = i == view.selectedIndex() ? SpatialOverlayRenderer.TEXT_COLOR : SpatialOverlayRenderer.TEXT_DIMMED_COLOR;
				assertEquals(color & 0xFFFFFF, only(glyphs, row.label().charAt(0)).rgb(), "row color must survive batching");
				for (@NotNull Quad q : glyphs) {
					assertEquals(Math.round(255 * layout.visibleFraction(i)), q.alpha(), 1e-4, "fade at mesh submission");
					rowsByMesh.computeIfAbsent(q.mesh(), ignored -> new HashSet<>()).add(i);
				}
			}
			// The old single-page path submitted each nonempty name, quantity and group separately.
			int separateLabels = 3 * view.rows().size();
			assertAll(() -> assertTrue(rowsByMesh.size() < separateLabels,
				() -> rowsByMesh.size() + " nonempty row meshes for " + separateLabels + " labels"),
				() -> assertTrue(rowsByMesh.values().stream().anyMatch(rows -> rows.size() > 1),
					"at least one mesh must carry visible glyphs from different rows"));
		}
	}

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void nameAndQuantityClipBothBearingsWithoutStretchingTheAtlas(@NotNull InventoryInteractionMode mode) {
		try (@NotNull Frame frame = new Frame(true)) {
			frame.gui.pose().translate(0.25, 0, 0);
			@NotNull SpatialInventoryLayout layout = frame.draw(list(mode, 3, 0, 9, 3, "A".repeat(100)), ORIGIN);
			@NotNull @Unmodifiable List<@NotNull Quad> row = frame.row(layout, 3);
			// x13: the interior '1' is unaffected by either boundary. The prefix has a
			// negative bearing. The last digit extends two pixels beyond its advance.
			@NotNull Quad prefix = only(row, 'x'), middle = only(row, '1'), last = only(row, '3');
			assertEquals(0.25, middle.left() - Math.floor(middle.left()), 1e-5);
			assertEquals(8, middle.right() - middle.left(), 1e-5);
			assertEquals(Math.ceil(middle.left() - 6), prefix.left(), 1e-5, "round quantity start inward");
			assertEquals(Math.floor(middle.left() + 12), last.right(), 1e-5, "never borrow the right padding");
			assertEquals(middle.left(), prefix.right(), 1e-5);
			assertEquals(middle.left() + 6, last.left(), 1e-5);
			assertEquals(1 - (prefix.right() - prefix.left()) / 8, prefix.u0() - 'x', 1e-5);
			assertEquals((last.right() - last.left()) / 8, last.u1() - '3', 1e-5);
			// The ellipsis also overhangs its advance. A common scissor spanning
			// both labels must not let it into the four-pixel inter-label gap.
			@NotNull Quad ellipsis = only(row, '…');
			assertEquals(Math.floor(middle.left() - 6 - 4), ellipsis.right());
			assertTrue(ellipsis.right() - ellipsis.left() < 8);
		}
	}

	@Test void overlappingAtlasSwitchesKeepOrderAndDistinctEdgeFades() {
		try (@NotNull Frame frame = new Frame(true)) {
			@NotNull SpatialInventoryLayout layout = frame.draw(list(FREE, 2, 0.25, 4, 2, "~Z"), ORIGIN);
			for (int i = 0; i <= 4; i++) {
				@NotNull @Unmodifiable List<@NotNull Quad> row = frame.row(layout, i);
				@NotNull Quad a = only(row, (char) ('A' + i)), b = only(row, '~'), c = only(row, 'Z');
				assertTrue(a.overlaps(b) && b.overlaps(c), "overlapping ink forbids sorting by page");
				assertTrue(a.mesh() < b.mesh() && b.mesh() < c.mesh());
				boolean edge = i == 0 || i == 4;
				for (@NotNull Quad q : List.of(a, b, c)) {
					@NotNull GlyphRenderTypes page = q.letter() == '~' ? frame.atlas.second : frame.atlas.first;
					assertSame(edge ? page.seeThrough() : page.normal(), q.type());
					assertEquals(Math.round(255 * (i == 0 ? 0.75 : i == 4 ? 0.25 : 1)), q.alpha(), 1e-4);
					if (i == 0) assertEquals(Math.ceil(layout.rowsTop()), q.top());
					if (i == 4) assertEquals(Math.floor(layout.rowsBottom()), q.bottom());
				}
			}
		}
	}

	@Test void internalAtlasSwitchesDoNotFlushTheWholeGuiPerGlyph() {
		@NotNull String alternating = "~A".repeat(16);
		@NotNull SpatialInventoryView control = list(FULL_MAPPING, 4, 0, 9, 3.5, "A".repeat(alternating.length()));
		@NotNull SpatialInventoryView mixed = list(FULL_MAPPING, 4, 0, 9, 3.5, alternating);
		try (@NotNull Frame plain = new Frame(true); @NotNull Frame switched = new Frame(true)) {
			@NotNull SpatialInventoryLayout base = plain.draw(control, ORIGIN), layout = switched.draw(mixed, ORIGIN);
			for (int i = 0; i < mixed.rows().size(); i++) {
				@NotNull @Unmodifiable List<@NotNull Quad> row = switched.row(layout, i);
				assertEquals(letters(plain.row(base, i)), letters(row).replace('~', 'A'));
				assertEquals(alternating.length() / 2, row.stream().filter(q -> q.letter() == '~'
					&& (q.type() == switched.atlas.second.normal() || q.type() == switched.atlas.second.seeThrough())).count());
			}
			// Even isolating every mixed name needs only entry and exit barriers. The intervening
			// material changes may submit more text meshes, not drain unrelated GUI work.
			assertTrue(switched.flushes <= plain.flushes + 2 * mixed.rows().size(),
				() -> "GUI flushes: single page=" + plain.flushes + ", alternating pages=" + switched.flushes);
		}
	}

	@Test void longAlternatingPagesPreserveEachOverlappingGlyphAcrossDrainsAndDirectDraws() {
		// A wide GUI keeps the names intact. Adjacent medium labels put pressure on the run queue,
		// and the longest label occurs both on a whole row and at the clipped bottom edge.
		@NotNull String longest = "E~".repeat(300);
		@NotNull @Unmodifiable List<@NotNull String> names = List.of("A~B", "C~".repeat(160), "D~".repeat(160),
			longest, "F~G", "H~".repeat(300));
		@NotNull @Unmodifiable List<@NotNull Row> rows = names.stream().map(name -> new Row(name.substring(0, 1), name,
			null, null, null, Status.READY, null, new RowDisplay(Component.literal(name)))).toList();
		int last = rows.size() - 1;
		@NotNull SpatialInventoryView view = new SpatialInventoryView("preview", true, rows, 2, 0.25, last, true,
			Status.READY, 0, 0).withInteraction(FREE);
		try (@NotNull Frame frame = new Frame(true, 5120)) {
			@NotNull SpatialInventoryLayout layout = frame.draw(view, ORIGIN);
			for (int i = 0; i <= last; i++) {
				@NotNull String name = names.get(i);
				@NotNull @Unmodifiable List<@NotNull Quad> glyphs = frame.row(layout, i);
				assertEquals(name.length(), glyphs.size(), "exactly one visible quad per character of row " + i);
				for (int j = 0; j < name.length(); j++) {
					@NotNull Quad q = glyphs.get(j); // Submission order, not sorted by screen position.
					assertEquals(name.charAt(j), q.letter());
					@NotNull GlyphRenderTypes page = q.letter() == '~' ? frame.atlas.second : frame.atlas.first;
					assertSame(i == 0 || i == last ? page.seeThrough() : page.normal(), q.type());
					assertEquals(glyphs.getFirst().left() + 6 * j, q.left(), "overlapping glyphs must retain paint order");
					assertEquals(j == name.length() - 1 && name.length() == longest.length() ? 6 : 8, q.right() - q.left());
					assertEquals(Math.round(255 * (i == 0 ? 0.75 : i == last ? 0.25 : 1)), q.alpha(), 1e-4);
					if (i == 0) assertEquals(Math.ceil(layout.rowsTop()), q.top());
					if (i == last) assertEquals(Math.floor(layout.rowsBottom()), q.bottom());
				}
			}
		}
	}

	@ParameterizedTest @EnumSource(InventoryInteractionMode.class)
	void selectionStaysBehindInkAndPointerOrRailStaysAboveIt(@NotNull InventoryInteractionMode mode) {
		try (@NotNull Frame frame = new Frame(true)) {
			@NotNull SpatialInventoryView view = list(mode, 3, 0, 9, 3.25, "");
			@NotNull SpatialInventoryLayout plan = frame.layout(view);
			// Aim the Free crosshair inside the numeric slot. In Full Mapping the
			// horizontal pointer puts the mirrored markers over that same slot while
			// both adjacent rows move their text through the top and bottom rails.
			@NotNull Point pointer = new Point(plan.rowRight() - 12 - WIDTH / 2, plan.rowCenterY(3) - 5 - HEIGHT / 2);
			if (mode == FULL_MAPPING) {
				view = view.withMapping(new SpatialInventoryView.Mapping(3.25,
					pointer.x() / (plan.width() / 2.0), 0, false, null));
			}
			frame.draw(view, pointer);
			@NotNull Quad selected = only(frame.row(plan, 3), 'D');
			@NotNull Quad fill = frame.quads.stream().filter(q -> q.solid(SpatialOverlayRenderer.ROW_SELECTED_BACKGROUND)
				&& q.overlaps(selected)).findFirst().orElseThrow();
			assertTrue(frame.quads.stream().anyMatch(q -> q.solid(SpatialOverlayRenderer.PANEL_BACKGROUND)
				&& q.overlaps(fill) && frame.quads.indexOf(q) < frame.quads.indexOf(fill)));
			assertTrue(fill.mesh() < selected.mesh());
			assertTrue(frame.quads.stream().anyMatch(q -> q.solid(OUTLINE) && q.overlaps(fill)
				&& frame.quads.indexOf(q) > frame.quads.indexOf(fill)
				&& (mode == FREE || q.overlaps(selected) && q.mesh() < selected.mesh())));
			@NotNull Quad digit = only(frame.row(plan, 3), '1');
			if (mode == FREE) {
				assertTrue(frame.quads.stream().anyMatch(q -> q.overlaps(digit) && q.mesh() > digit.mesh()
					&& q.solid(SpatialOverlayRenderer.POINTER_COLOR)),
					"a deferred row must not cover the overlapping pointer");
				return;
			}
			@NotNull Quad nextDigit = only(frame.row(plan, 4), '1');
			double top = plan.centerY() - plan.rowHeight() / 2.0, bottom = plan.centerY() + plan.rowHeight() / 2.0;
			assertTrue(frame.quads.stream().anyMatch(q -> q.overlaps(digit) && q.mesh() > digit.mesh()
				&& q.type() == RenderType.gui() && q.top() >= top - 1e-4 && q.bottom() <= top + 1 + 1e-4),
				"the deferred row must not cover the upper rail over its text");
			assertTrue(frame.quads.stream().anyMatch(q -> q.overlaps(nextDigit) && q.mesh() > nextDigit.mesh()
				&& q.type() == RenderType.gui() && q.top() >= bottom - 1 - 1e-4 && q.bottom() <= bottom + 1e-4),
				"the deferred row must not cover the lower rail over its text");
		}
	}

	@ParameterizedTest @EnumSource(InventoryResourceKind.class)
	void iconSlotFencesTheOverlappingSelectionButNeverClipsNeighboringText(@NotNull InventoryResourceKind kind) {
		try (@NotNull Frame frame = new Frame(false)) {
			@NotNull WheelQuadBatch batch = new WheelQuadBatch(frame.gui, UNMANAGED_HUD_HEAD);
			@NotNull var painter = SpatialOverlayRenderer.nativePainter(batch, frame.font, null, frame);
			painter.paint(new SpatialOverlayTransitions.State<>(new SpatialOverlayRenderer.VisualKey("header", "preview", ""),
				100, 50, 1, 1, true, new SpatialOverlayRenderer.HeaderPaint(150, 24, "H", Status.READY)), null, STYLE);
			@NotNull Component name = Component.literal("J");
			boolean item = kind == InventoryResourceKind.ITEM;
			@NotNull RowDisplay display = item ? new RowDisplay(name, new ItemStack(Items.STONE)) : new RowDisplay(name, Fluids.WATER);
			@NotNull Row row = new Row(kind, "icon", "J", null, null, null, Status.READY, OUTLINE, display);
			// Replace only the private icon pass. Like a resource pack's oversized item,
			// this draw would cover the label without its own live 16x16 slot clip.
			int marker = 0xFF113355;
			frame.gui.pose().pushPose();
			frame.gui.pose().translate(100, 80, 0);
			SpatialOverlayRenderer.paintRow(batch, frame.font, new RowPaint(row, 150, 22, true, false, OUTLINE), STYLE,
				1, 0.5, frame, (@NotNull GuiGraphics gui, @NotNull ItemStack stack, int x, int y, float tint, float alpha,
					@NotNull Row data, @NotNull WheelRenderAttempt attempt) -> {
					assertTrue(item && stack.is(Items.STONE));
					gui.fill(x - 16, y - 16, x + 32, y + 32, marker);
				}, (@NotNull GuiGraphics gui, @NotNull Fluid fluid, @Nullable String id, int x, int y, float tint, float alpha) -> {
					assertFalse(item);
					assertSame(Fluids.WATER, fluid);
					gui.fill(x - 16, y - 16, x + 32, y + 32, marker);
				});
			frame.gui.pose().popPose();
			painter.finish();
			@NotNull @Unmodifiable List<@NotNull Quad> icons = frame.quads.stream().filter(q -> q.solid(marker)).toList();
			assertEquals(1, icons.size());
			@NotNull Quad icon = icons.getFirst();
			assertEquals(16, icon.right() - icon.left());
			assertEquals(16, icon.bottom() - icon.top());
			assertTrue(frame.quads.stream().anyMatch(q -> q.solid(SpatialOverlayRenderer.ROW_SELECTED_BACKGROUND)
				&& q.overlaps(icon) && q.mesh() < icon.mesh()), "the selection must be behind the independent icon pass");
			assertTrue(only(frame.quads, 'H').bottom() < icon.top());
			assertTrue(only(frame.quads, 'J').left() > icon.right());
			assertNull(frame.clip);
		}
	}

	private static @NotNull SpatialInventoryView list(@NotNull InventoryInteractionMode mode, int selected, double start,
		int capacity, double center, @NotNull String suffix) {
		@NotNull @Unmodifiable List<@NotNull Row> rows = IntStream.range(0, 8).mapToObj(i -> {
			@NotNull String name = (char) ('A' + i) + suffix;
			return new Row("r" + i, name, 10L + i, null, null, Status.READY, OUTLINE, new RowDisplay(Component.literal(name)));
		}).toList();
		return new SpatialInventoryView("preview", true, rows, selected, start, capacity, true, Status.READY, 0, 0)
			.withInteraction(mode).withMapping(new SpatialInventoryView.Mapping(center, 0, 0, false, null))
			.withResourceGroups(List.of(new SpatialInventoryView.ResourceGroup(InventoryResourceKind.ITEM, GROUP, Status.READY)));
	}

	private static @NotNull String letters(@NotNull List<@NotNull Quad> row) {
		@NotNull StringBuilder result = new StringBuilder();
		row.stream().sorted(Comparator.comparingDouble(Quad::top).thenComparingDouble(Quad::left))
			.forEach(q -> result.append(q.letter()));
		return result.toString();
	}

	private static @NotNull Quad only(@NotNull List<@NotNull Quad> row, char letter) {
		@NotNull @Unmodifiable List<@NotNull Quad> matches = row.stream().filter(q -> q.letter() == letter).toList();
		assertEquals(1, matches.size(), () -> "expected one '" + letter + "' in " + letters(row));
		return matches.getFirst();
	}

	/** Real Font and BakedGlyph. One normalized U cell per BMP character identifies submitted ink after clipping. */
	@NotNullByDefault
	private static final class Atlas extends FontSet {
		private static final int CELLS = 65536;
		private final @NotNull GlyphRenderTypes first = GlyphRenderTypes.createForIntensityTexture(name());
		private final @NotNull GlyphRenderTypes second = GlyphRenderTypes.createForIntensityTexture(ResourceLocation.withDefaultNamespace("other"));
		private final boolean wide;
		Atlas(boolean wide) { super(null, ResourceLocation.withDefaultNamespace("inventory_test")); this.wide = wide; }
		@Override public @NotNull GlyphInfo getGlyphInfo(int code, boolean filter) { return (GlyphInfo.SpaceGlyphInfo) () -> 6; }
		@Override public @NotNull BakedGlyph getGlyph(int code) {
			if (code == ' ') return EmptyGlyph.INSTANCE;
			int left = !wide ? 1 : code == 'x' ? -2 : 0;
			return new BakedGlyph(code == '~' ? second : first, (float) code / CELLS, (float) (code + 1) / CELLS,
				0, 1, left, left + (wide ? 8 : 4), 0, 8);
		}
	}

	/** Visible rectangle with U in atlas cells, after either geometry or host clipping. */
	@NotNullByDefault
	private record Quad(int mesh, @NotNull RenderType type, int rgb, float alpha, float left, float top, float right,
		float bottom, float u0, float u1) {
		char letter() { return (char) ((u0 + u1) / 2); }
		boolean solid(int color) { return type == RenderType.gui() && rgb == (color & 0xFFFFFF); }
		boolean overlaps(@NotNull Quad q) { return left < q.right && right > q.left && top < q.bottom && bottom > q.top; }
	}

	/** Keep vanilla shared-buffer switches, vertex validation and mesh construction. Replace only the GL drain. */
	@NotNullByDefault
	private static final class Frame extends MultiBufferSource.BufferSource implements SpatialInventoryTextFade.Host, AutoCloseable {
		private final int width;
		private final @NotNull Atlas atlas;
		private final @NotNull Font font;
		private final @NotNull GuiGraphics gui;
		private final @NotNull List<@NotNull Quad> quads = new ArrayList<>();
		private @NotNull Snapshot state = INITIAL;
		private @Nullable Clip clip;
		private int meshes, flushes;

		Frame(boolean wide) { this(wide, WIDTH); }

		Frame(boolean wide, int width) {
			super(new ByteBufferBuilder(65536), new LinkedHashMap<>());
			this.width = width;
			atlas = new Atlas(wide);
			font = new Font(id -> atlas, false);
			gui = new Gui(this);
		}

		private @NotNull SpatialInventoryLayout layout(@NotNull SpatialInventoryView view) {
			return SpatialInventoryLayout.measure(view, width, HEIGHT, font.lineHeight, STYLE.inventoryTextScale(),
				STYLE.inventoryMaxWidthFraction(), STYLE.inventoryMaxHeightFraction(), font::width).layout(view, width / 2, HEIGHT / 2);
		}

		private @NotNull SpatialInventoryLayout draw(@NotNull SpatialInventoryView view, @NotNull Point pointer) {
			@NotNull var surface = new SpatialController.Snapshot(true, pointer, List.of(ORIGIN), null,
				List.of(new SpatialController.MenuView("surface", ORIGIN, ORIGIN, null, List.of())), 12, false);
			@NotNull var viewport = new SpatialController.Viewport(width, HEIGHT, 0, 0);
			@NotNull var painter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(gui, UNMANAGED_HUD_HEAD), font, null, this);
			assertTrue(new SpatialOverlayRenderer.Session(() -> font)
				.drawFrame(surface, view, null, null, STYLE, 0, viewport, width, HEIGHT, painter).isPresent());
			assertTrue(startedBuilders.isEmpty(), "no queued mesh after the frame");
			assertNull(clip);
			assertEquals(INITIAL, state);
			assertTrue(gui.pose().clear());
			return layout(view);
		}

		private @NotNull @Unmodifiable List<@NotNull Quad> row(@NotNull SpatialInventoryLayout layout, int i) {
			double top = layout.rowTop(i), bottom = top + layout.rowHeight() * layout.rowScale(i);
			// A partial row's nominal box can include header or footer labels. Keep any row ink
			// crossing a band edge so its actual submitted extent can still be checked.
			return quads.stream().filter(q -> q.type() != RenderType.gui() && q.left() > layout.centerX() - layout.width() / 2
				&& q.right() < layout.rowRight() && q.top() >= top && q.bottom() <= bottom
				&& q.top() < layout.rowsBottom() && q.bottom() > layout.rowsTop()).toList();
		}

		@Override public void endBatch(@NotNull RenderType type) {
			@Nullable BufferBuilder builder = startedBuilders.remove(type);
			if (lastSharedType == type) lastSharedType = null;
			if (builder == null) return;
			try (@Nullable MeshData data = builder.build()) {
				if (data == null) return;
				@NotNull var draw = data.drawState();
				assertEquals(VertexFormat.Mode.QUADS, draw.mode());
				assertEquals(0, draw.vertexCount() % 4);
				assertTrue(draw.indexCount() > 0);
				meshes++;
				for (int i = 0; i < draw.vertexCount(); i += 4) read(type, data.vertexBuffer(), i * draw.format().getVertexSize());
			}
		}

		private void read(@NotNull RenderType type, @NotNull ByteBuffer data, int offset) {
			@NotNull VertexFormat format = type.format();
			int p = offset + format.getOffset(VertexFormatElement.POSITION), opposite = p + 2 * format.getVertexSize();
			float x = data.getFloat(p), y = data.getFloat(p + 4), x2 = data.getFloat(opposite), y2 = data.getFloat(opposite + 4);
			float left = Math.min(x, x2), right = Math.max(x, x2), top = Math.min(y, y2), bottom = Math.max(y, y2);
			if (clip != null) {
				left = Math.max(left, clip.left()); right = Math.min(right, clip.right());
				top = Math.max(top, clip.top()); bottom = Math.min(bottom, clip.bottom());
			}
			if (left >= right || top >= bottom) return;
			float u0 = 0, u1 = 0;
			if (type != RenderType.gui()) {
				assertEquals(15728880, data.getInt(offset + format.getOffset(VertexFormatElement.UV2)), "full-bright text");
				int uv = offset + format.getOffset(VertexFormatElement.UV0);
				float u = data.getFloat(uv) * Atlas.CELLS;
				float slope = (data.getFloat(uv + 2 * format.getVertexSize()) * Atlas.CELLS - u) / (x2 - x);
				u0 = u + (left - x) * slope;
				u1 = u + (right - x) * slope;
			}
			int c = offset + format.getOffset(VertexFormatElement.COLOR);
			int rgb = (data.get(c) & 255) << 16 | (data.get(c + 1) & 255) << 8 | (data.get(c + 2) & 255);
			quads.add(new Quad(meshes, type, rgb, (data.get(c + 3) & 255) * state.alpha(), left, top, right, bottom, u0, u1));
		}

		@Override public @NotNull Snapshot capture() { return state; }
		@Override public void color(float r, float g, float b, float a) { state = new Snapshot(r, g, b, a, state.depthTest(), state.depthMask()); }
		@Override public void depthTest(boolean enabled) { state = new Snapshot(state.red(), state.green(), state.blue(), state.alpha(), enabled, state.depthMask()); }
		@Override public void depthMask(boolean enabled) { state = new Snapshot(state.red(), state.green(), state.blue(), state.alpha(), state.depthTest(), enabled); }
		@Override public void close() { sharedBuffer.close(); }
	}

	@NotNullByDefault
	private static final class Gui extends GuiGraphics {
		private final @NotNull Frame frame;
		Gui(@NotNull Frame frame) { super(DoubleChestFixture.allocate(Minecraft.class), frame); this.frame = frame; }
		@Override public int guiWidth() { return frame.width; }
		@Override public int guiHeight() { return HEIGHT; }
		@Override public void flush() { frame.flushes++; frame.depthTest(false); frame.endBatch(); frame.depthTest(true); }
		@Override public void enableScissor(int left, int top, int right, int bottom) {
			assertNull(frame.clip);
			frame.clip = new Clip(left, top, right, bottom);
		}
		@Override public void disableScissor() { assertNotNull(frame.clip); frame.clip = null; }
	}
}
