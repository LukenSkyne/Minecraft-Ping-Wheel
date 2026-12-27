package nx.pingwheel.common.render;

import java.util.LinkedHashMap;
import java.util.List;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.vertex.VertexConsumer;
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
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.render.SpatialInventoryTextFade.Snapshot;
import nx.pingwheel.common.render.SpatialInventoryView.Row;
import nx.pingwheel.common.render.SpatialInventoryView.Status;
import nx.pingwheel.common.testing.DiagnosticLogCapture;
import nx.pingwheel.common.topology.DoubleChestFixture;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.joml.Matrix4f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static nx.pingwheel.common.render.SpatialOverlayRenderer.FrameEntry.UNMANAGED_HUD_HEAD;
import static org.junit.jupiter.api.Assertions.*;

/** The selector must abandon an interrupted frame, not submit its private text during cleanup. */
@NotNullByDefault
class SpatialInventoryBatchFailureTest {
	private static final SpatialOverlayRenderer.@NotNull Style STYLE = new SpatialOverlayRenderer.Style(
		100, 100, 1, 1, 60, 1, false, true, 8, 100, 0.8, 0.8);
	private static final @NotNull Snapshot INITIAL = new Snapshot(0.25f, 0.75f, 0.5f, 0.625f, true, false);

	@BeforeAll static void bootstrap() { RecordingWheelGraphics.bootstrap(); }

	@NotNullByDefault
	private enum Fault { NONE, FONT, WRITE, SUBMIT, FADED_SUBMIT, SUBMIT_AND_CLOSE, CLOSE }

	@Test void nextRowFontFailureAbandonsBothTheCompleteRowAndTheInterruptedLabel() {
		@NotNull Host host = interrupt(Fault.FONT, "row-text");
		assertEquals("αβ!", host.lookups.toString(), "the next row failed mid-label, before the remaining row");
		assertEquals(0, host.writes, "neither row reached the host");
		assertEquals(0, host.submissions);
	}

	@ParameterizedTest @ValueSource(booleans = {false, true})
	@SuppressWarnings("deprecation") // The stock managed lifecycle is precisely the unsafe clip-close case.
	void stockFontWithoutAKnownHudEntryLeavesTheInterruptedHostQueueAlone(boolean managed) {
		@NotNull Host host = new Host(Fault.FONT);
		@NotNull Gui gui = new Gui(host);
		@NotNull var session = new SpatialOverlayRenderer.Session(host::font);
		@NotNull Runnable draw = () -> session.drawFrame(gui, menu(List.of()), inventory(Fault.FONT), null, null, STYLE, 0, null);
		try (@NotNull var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			assertSame(host.failure, assertThrows(IllegalStateException.class, () -> {
				if (managed) gui.drawManaged(draw);
				else draw.run();
			}));
			assertTrue(host.clipped, "closing a managed scissor can drain incomplete text");
			assertTrue(host.pendingText(), "the incomplete label stays in the host queue, not a private batch");
			assertEquals(host.flushesAtFailure, host.flushes);
			assertEquals(1, logs.operation("site=selector/draw").size());
		}
	}

	@ParameterizedTest @EnumSource(value = Fault.class, names = {"WRITE", "SUBMIT"})
	void sharedFailureNeverRetriesTheWriteOrDrainAndDoesNotBlameTheLastRow(@NotNull Fault fault) {
		@NotNull Host host = interrupt(fault, "batch-submit");
		assertEquals("αβ", host.lookups.toString(), "both rows were captured before the failed host operation");
		assertEquals(fault == Fault.WRITE ? 6 : 8, host.writes, "the second quad was interrupted or completed, never replayed");
		assertEquals(fault == Fault.WRITE ? 0 : 1, host.submissions);
		assertEquals(1, host.popsAfterWrite);
	}

	@ParameterizedTest @EnumSource(value = Fault.class, names = {"FADED_SUBMIT", "SUBMIT_AND_CLOSE", "CLOSE"})
	void clippedEdgeRestoresTheShaderAndAttemptsOnlyOnePopEvenIfCleanupFails(@NotNull Fault fault) {
		@NotNull Host host = interrupt(fault, fault == Fault.CLOSE ? "text-clip" : "batch-submit");
		assertTrue(host.fadedInsideClip, "submission must exercise the clipped, modulated edge path");
		assertEquals(2, host.submissions, "the first complete group and the failing edge, neither retried");
		assertEquals(2, host.popsAfterWrite, "one pop per clip, including the failing edge");
		assertEquals(fault == Fault.SUBMIT_AND_CLOSE ? 1 : 0, host.failure.getSuppressed().length);
		if (fault == Fault.SUBMIT_AND_CLOSE) assertSame(host.cleanup, host.failure.getSuppressed()[0]);
	}

	@Test void normalRowInheritsTheHostDepthMaskNotThePreviousFadedRowsCleanup() {
		@NotNull Host host = new Host(Fault.NONE);
		@NotNull Gui gui = new Gui(host);
		@NotNull var view = list(List.of(row("edge", "α"), row("whole", "β"), row("blank", " ")), 0.25, 2);
		@NotNull var painter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(gui, UNMANAGED_HUD_HEAD), host.font(), null, host);
		new SpatialOverlayRenderer.Session().drawFrame(menu(List.of()), view, null, null, STYLE, 0, null,
			gui.guiWidth(), gui.guiHeight(), painter);
		assertNotNull(host.normalAfterFade, "expected a clipped SEE_THROUGH row followed by a NORMAL row");
		assertEquals(INITIAL.depthMask(), host.normalAfterFade.depthMask(), "NORMAL inherits the mask at submission, before frame cleanup");
		assertEquals(INITIAL, host.state);
	}

	private static @NotNull Row row(@NotNull String id, @NotNull String name) {
		return new Row(id, id, null, "fixture:" + id, null, Status.READY, null, new SpatialInventoryView.RowDisplay(Component.literal(name)));
	}

	private static @NotNull SpatialInventoryView inventory(@NotNull Fault fault) {
		return switch (fault) {
			case FONT -> list(List.of(row("first", "α"), row("second", "β!"), row("later", "γ")), 0, 3);
			case WRITE, SUBMIT -> list(List.of(row("first", "α"), row("second", "β")), 0, 2);
			// The complete row and the bottom half-row require different modulation.
			default -> list(List.of(row("blank", " "), row("whole", "α"), row("edge", "δ")), 0.5, 2);
		};
	}

	private static @NotNull SpatialInventoryView list(@NotNull @Unmodifiable List<@NotNull Row> rows, double start, int capacity) {
		return new SpatialInventoryView("list", true, rows, -1, start, capacity, true, Status.READY, 0, 0)
			.withInteraction(InventoryInteractionMode.FREE);
	}

	private static SpatialController.@NotNull Snapshot menu(@NotNull @Unmodifiable List<SpatialController.@NotNull ChoiceView> choices) {
		@NotNull var origin = new SpatialController.Point(0, 0);
		return new SpatialController.Snapshot(true, origin, List.of(origin), null,
			List.of(new SpatialController.MenuView("surface", origin, origin, null, choices)), 12, false);
	}

	private static @NotNull Host interrupt(@NotNull Fault fault, @NotNull String stage) {
		@NotNull Host host = new Host(fault);
		@NotNull Gui gui = new Gui(host);
		@NotNull Font font = host.font();
		@NotNull var session = new SpatialOverlayRenderer.Session(() -> font);
		@NotNull var choice = new SpatialController.ChoiceView("prior", "prior", "select", false, false, false, false, false, 0, 360, null);
		session.drawFrame(gui, menu(List.of(choice)), null, ignored -> Component.literal("prior"), null, STYLE, 0, null, UNMANAGED_HUD_HEAD);
		assertTrue(session.paintedChoiceIds().contains("prior"));
		gui.pose().translate(2, 3, 0);
		@NotNull Matrix4f pose = new Matrix4f(gui.pose().last().pose());
		@NotNull var painter = SpatialOverlayRenderer.nativePainter(new WheelQuadBatch(gui, UNMANAGED_HUD_HEAD), font, null, host);
		try (@NotNull var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			assertSame(host.failure, assertThrows(IllegalStateException.class, () -> session.drawFrame(menu(List.of()), inventory(fault),
				null, null, STYLE, 1, null, gui.guiWidth(), gui.guiHeight(), painter)));
			assertTrue(session.paintedChoiceIds().isEmpty(), "an interrupted frame cannot retain the last acknowledgement");
			assertTrue(gui.pose().clear());
			assertEquals(pose, gui.pose().last().pose());
			assertEquals(INITIAL, host.state);
			if (fault != Fault.SUBMIT_AND_CLOSE && fault != Fault.CLOSE) assertFalse(host.clipped);
			// Even a late close or flush must not replay text or drain a damaged host queue.
			painter.finish();
			painter.flush();
			assertEquals(host.flushesAtFailure, host.flushes, "no host drain from unwinding or late cleanup");
			@NotNull @Unmodifiable List<@NotNull LogEvent> reports = logs.operation("site=selector/draw");
			assertEquals(1, reports.size());
			assertEquals(Level.ERROR, reports.getFirst().getLevel());
			@NotNull String text = reports.getFirst().getMessage().getFormattedMessage();
			assertTrue(text.contains("stage=" + stage) && text.contains("inventory-primary"), text);
			assertEquals(1, logs.operation("inventory-primary").size());
			if (fault == Fault.FONT) {
				assertTrue(text.contains("lane=ITEM") && text.contains("rowId=second") && text.contains("itemId=fixture:second"), text);
			} else {
				assertFalse(text.contains("rowId=") || text.contains("itemId=") || text.contains("choice="), text);
			}
		}
		return host;
	}

	/** Stock Font.drawInBatch generates actual quads. Only the row markers have ink. */
	@NotNullByDefault
	private static final class Atlas extends FontSet {
		private final @NotNull Host host;
		private final @NotNull GlyphRenderTypes page = GlyphRenderTypes.createForIntensityTexture(name());
		Atlas(@NotNull Host host) { super(null, ResourceLocation.withDefaultNamespace("faults")); this.host = host; }
		@Override public @NotNull GlyphInfo getGlyphInfo(int code, boolean filter) { return (GlyphInfo.SpaceGlyphInfo) () -> 6; }
		@Override public @NotNull BakedGlyph getGlyph(int code) {
			if ("αβγδ!".indexOf(code) < 0) return EmptyGlyph.INSTANCE;
			host.lookups.appendCodePoint(code);
			if (code == '!') throw host.fail();
			return new BakedGlyph(page, 0, 1, 0, 1, code == 'δ' ? -2 : 1, 5, 0, 8);
		}
	}

	/** Record attempted host operations, including ones that throw before a mesh can be recorded. */
	@NotNullByDefault
	private static final class Host extends MultiBufferSource.BufferSource implements VertexConsumer, SpatialInventoryTextFade.Host {
		private final @NotNull Fault fault;
		private final @NotNull Atlas atlas = new Atlas(this);
		private final @NotNull IllegalStateException failure = new IllegalStateException("inventory-primary");
		private final @NotNull IllegalStateException cleanup = new IllegalStateException("inventory-cleanup");
		private final @NotNull StringBuilder lookups = new StringBuilder();
		private @NotNull Snapshot state = INITIAL;
		private @Nullable Snapshot normalAfterFade;
		private int writes, submissions, popsAfterWrite, flushes, flushesAtFailure = -1;
		private boolean clipped, fadedInsideClip;

		Host(@NotNull Fault fault) { super(null, new LinkedHashMap<>()); this.fault = fault; }
		private @NotNull IllegalStateException fail() {
			if (flushesAtFailure < 0) flushesAtFailure = flushes;
			return failure;
		}
		private @NotNull Font font() { return new Font(id -> atlas, false); }
		private boolean pendingText() { return lastSharedType != null && lastSharedType != RenderType.gui(); }
		@Override public @NotNull VertexConsumer getBuffer(@NotNull RenderType type) {
			if (lastSharedType != type) endLastBatch();
			lastSharedType = type;
			return this;
		}
		@Override public @NotNull VertexConsumer addVertex(float x, float y, float z) {
			if (pendingText()) {
				writes++;
				if (writes == 6 && fault == Fault.WRITE) throw fail();
			}
			return this;
		}
		@Override public @NotNull VertexConsumer setColor(int red, int green, int blue, int alpha) { return this; }
		@Override public @NotNull VertexConsumer setUv(float u, float v) { return this; }
		@Override public @NotNull VertexConsumer setUv1(int u, int v) { return this; }
		@Override public @NotNull VertexConsumer setUv2(int u, int v) { return this; }
		@Override public @NotNull VertexConsumer setNormal(float x, float y, float z) { return this; }
		@Override public void endBatch(@NotNull RenderType type) {
			if (type != RenderType.gui()) {
				submissions++;
				if (fadedInsideClip && type == atlas.page.normal()) normalAfterFade = state;
				fadedInsideClip = type == atlas.page.seeThrough() && clipped && state.alpha() < INITIAL.alpha() && !state.depthTest();
				if (fadedInsideClip) depthMask(true); // Vanilla SEE_THROUGH clears COLOR_WRITE on exit.
				if (fault == Fault.SUBMIT || submissions == 2 && (fault == Fault.FADED_SUBMIT || fault == Fault.SUBMIT_AND_CLOSE))
					throw fail();
			}
			lastSharedType = null;
		}
		@Override public @NotNull Snapshot capture() { return state; }
		@Override public void color(float r, float g, float b, float a) { state = new Snapshot(r, g, b, a, state.depthTest(), state.depthMask()); }
		@Override public void depthTest(boolean enabled) { state = new Snapshot(state.red(), state.green(), state.blue(), state.alpha(), enabled, state.depthMask()); }
		@Override public void depthMask(boolean enabled) { state = new Snapshot(state.red(), state.green(), state.blue(), state.alpha(), state.depthTest(), enabled); }
	}

	@NotNullByDefault
	private static final class Gui extends GuiGraphics {
		private final @NotNull Host host;
		Gui(@NotNull Host host) { super(DoubleChestFixture.allocate(Minecraft.class), host); this.host = host; }
		@Override public int guiWidth() { return 640; }
		@Override public int guiHeight() { return 360; }
		@Override public void flush() { host.flushes++; host.depthTest(false); host.endBatch(); host.depthTest(true); }
		@Override public void enableScissor(int left, int top, int right, int bottom) { assertFalse(host.clipped); host.clipped = true; }
		@Override public void disableScissor() {
			assertTrue(host.clipped);
			if (host.writes > 0) host.popsAfterWrite++;
			if (host.popsAfterWrite == 2) {
				if (host.fault == Fault.SUBMIT_AND_CLOSE) throw host.cleanup;
				if (host.fault == Fault.CLOSE) throw host.fail();
			}
			host.clipped = false;
		}
	}
}
