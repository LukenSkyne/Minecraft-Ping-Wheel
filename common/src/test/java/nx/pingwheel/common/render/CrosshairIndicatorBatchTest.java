package nx.pingwheel.common.render;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.scores.PlayerTeam;
import nx.pingwheel.common.client.marker.ClientMarker;
import nx.pingwheel.common.client.marker.HudSource;
import nx.pingwheel.common.client.marker.MarkerView;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.ClientConfigBounds;
import nx.pingwheel.common.config.DirectionIndicatorPosition;
import nx.pingwheel.common.config.PlayerInfoMode;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.easteregg.EasterEgg.Animation;
import nx.pingwheel.common.easteregg.EasterEgg.Frame;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.math.ScreenPos;
import nx.pingwheel.common.name.TargetNameComposer;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.client.HudProperty;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.render.CrosshairIndicatorBatch.TexturedType;
import nx.pingwheel.common.render.InventoryTrackingRenderer.Line;
import nx.pingwheel.common.render.InventoryTrackingRenderer.MarkerLines;
import nx.pingwheel.common.render.MarkerHudFrame.PropertyRow;
import nx.pingwheel.common.resource.ResourceReloadListener;
import nx.pingwheel.common.testing.DiagnosticLogCapture;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.joml.Matrix4f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.lwjgl.opengl.GL11;

import java.math.BigDecimal;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real overlay dispatch, production marker drawing and CPU meshes; only the final GUI/GL operations are recorded. */
@NotNullByDefault
class CrosshairIndicatorBatchTest {

	private static final String DIMENSION = "minecraft:overworld";
	private static final @NotNull Target DROPPED_ITEM = new Target.EntityTarget(DIMENSION, new UUID(0L, 2L));
	private static final @NotNull String LONG_NAME = "A long custom name for a dropped stack of sticks";
	private static final int CALLER_DEPTH_FUNCTION = GL11.GL_GREATER;
	// The batch's own flat material names, used to tell the two recorded textured lanes apart.
	private static final String ICON_MATERIAL = "pingforit_crosshair_icons";
	private static final String ARROW_MATERIAL = "pingforit_crosshair_arrows";

	@BeforeAll
	static void bootstrap() {
		RecordingWheelGraphics.bootstrap();
	}

	@Test
	void offscreenPointersShareClipAndTwoFlatSubmissionsAtTheirOriginalDepths() throws Exception {
		var graphics = new RecordingGraphics();
		var outside = marker(1, DIMENSION, new ScreenPos(450, 120, 1));
		var wrongDimension = marker(2, "minecraft:the_nether", new ScreenPos(450, 120, 1));
		var inside = marker(3, DIMENSION, new ScreenPos(200, 120, 1));
		var unprojected = marker(4, DIMENSION, null);
		var behind = marker(5, DIMENSION, new ScreenPos(200, 50, -1));
		var views = List.of(outside, wrongDimension, inside, unprojected, behind);
		graphics.draw(views, frame(400, 240));

		assertEquals(List.of("read-depth-enable", "read-depth-function", "flush:parent", "push", "solid:child",
			"texture:child", "flush:child", "pop", "restore-depth:parent", "marker:parent", "marker:parent"), graphics.events);
		var solid = graphics.only("solid");
		var arrow = graphics.only("arrow");
		assertEquals(40, solid.vertexCount(), "one five-quad default diamond and rim for each pointer");
		assertEquals(8, arrow.vertexCount(), "one arrow quad for each pointer");
		assertEquals(List.of(-64f, -64f, -64f, -64f, -64f, -32f, -32f, -32f, -32f, -32f), solid.quadDepths());
		assertEquals(List.of(-64f, -32f), arrow.quadDepths());
		assertEquals(List.of(outside, inside), graphics.markers);
		assertEquals(List.of(-64f, -48f), graphics.markerDepths);
		assertEquals("parent", graphics.clips.getFirst());
		graphics.assertDepth(false);
		assertTrue(graphics.pose().clear());
	}

	@Test
	void onscreenTargetsAndAnEmptyClipOpenNoBatch() throws Exception {
		var inside = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		var insideGraphics = new RecordingGraphics();
		insideGraphics.draw(List.of(inside), frame(400, 240));
		assertEquals(List.of("marker:parent"), insideGraphics.events);
		assertTrue(insideGraphics.submissions.isEmpty());
		insideGraphics.assertDepth(false);

		var outside = marker(2, DIMENSION, new ScreenPos(50, 60, 1));
		var behind = marker(3, DIMENSION, new ScreenPos(20, 60, -1));
		var emptyGraphics = new RecordingGraphics();
		emptyGraphics.draw(List.of(outside, behind), frame(40, 120));
		assertEquals(List.of("marker:parent"), emptyGraphics.events);
		assertEquals(List.of(outside), emptyGraphics.markers);
		assertEquals(List.of(-16f), emptyGraphics.markerDepths);
		emptyGraphics.assertDepth(false);
	}

	@Test
	void resourcePackIconsAndArrowsGroupByActualTintWithoutChangingNativeBlitFormat() throws Exception {
		var graphics = new RecordingGraphics(true);
		var left = marker(1, DIMENSION, new ScreenPos(-50, 120, 1));
		var right = marker(2, DIMENSION, new ScreenPos(450, 120, 1), "danger");
		var behind = marker(3, DIMENSION, new ScreenPos(200, 50, -1));
		withCustomTextures(2, () -> graphics.draw(List.of(left, right, behind), frame(400, 240)));
		assertEquals(List.of("read-depth-enable", "read-depth-function", "flush:parent", "push", "texture:child", "texture:child",
			"texture:child", "texture:child", "flush:child", "pop", "restore-depth:parent", "marker:parent", "marker:parent"),
			graphics.events);
		assertEquals(List.of(8, 4, 8, 4), graphics.submissions.stream().map(Submission::vertexCount).toList());
		assertEquals(List.of(left.getPingColor(), right.getPingColor(), left.getPingColor(), right.getPingColor()),
			graphics.submissions.stream().map(Submission::tint).toList());
		assertEquals(2, graphics.submissions.stream().map(Submission::type).distinct().count());
		assertTrue(graphics.submissions.stream().allMatch(submission -> submission.format() == DefaultVertexFormat.POSITION_TEX));
		assertEquals(2, graphics.lanes("icon").size());
		assertEquals(2, graphics.lanes("arrow").size());
		assertTrue(graphics.fills.isEmpty(), "a replacement ping texture does not paint a diamond");
		graphics.assertDepth(true);
	}

	@Test
	void defaultDiamondBodyUsesThePingArgbAndItsRimUsesOnlyTheComplementedRgb() throws Exception {
		var graphics = new RecordingGraphics();
		var far = marker(1, DIMENSION, new ScreenPos(450, 120, 1), "danger");
		var near = marker(2, DIMENSION, new ScreenPos(-50, 120, 1));
		graphics.draw(List.of(far, near), frame(400, 240));

		var solid = graphics.only("solid");
		assertEquals(1, graphics.lanes("solid").size(), "every default diamond shares the one flat lane");
		assertEquals(40, solid.vertexCount());
		for (var view : List.of(far, near)) {
			var body = solid.quadsWithColor(view.getPingColor());
			assertEquals(1, body.size(), "one body quad keeps the original ping ARGB");
			var rim = solid.quadsWithColor(RenderColorPolicy.inverseMarkerColor(view.getPingColor()));
			assertEquals(4, rim.size(), "four rim strips keep the complemented RGB");
			assertTrue(rim.stream().noneMatch(quad -> quad.containsPoint(body.getFirst().centerX(), body.getFirst().centerY())),
				"no rim strip may paint the complemented RGB under its own body");
			assertEquals(body.getFirst().z(), rim.getFirst().z(), "body and rim share the marker's depth slot");
		}
		var farArrow = graphics.onlyLane("arrow", far.getPingColor());
		var nearArrow = graphics.onlyLane("arrow", near.getPingColor());
		assertEquals(solid.quadsWithColor(far.getPingColor()).getFirst().z(), farArrow.quadDepths().getFirst());
		assertEquals(solid.quadsWithColor(near.getPingColor()).getFirst().z(), nearArrow.quadDepths().getFirst());
		assertTrue(farArrow.quadDepths().getFirst() < nearArrow.quadDepths().getFirst(), "each pointer keeps its own Z slot");
		graphics.assertDepth(false);
		assertTrue(graphics.pose().clear());
	}

	@Test
	void translucentDefaultDiamondRimNeverPaintsUnderTheBody() throws Exception {
		for (int color : new int[] {0xFF64B5F6, 0x80FF6B6B}) {
			var graphics = new RecordingGraphics();
			var rim = RenderColorPolicy.inverseMarkerColor(color);
			new DrawContext(graphics).renderDefaultPingIcon(color);

			var body = graphics.fillsWithColor(color);
			assertEquals(1, body.size(), "0x" + Integer.toHexString(color));
			var bodyFill = body.getFirst();
			assertEquals(0, bodyFill.left());
			assertEquals(0, bodyFill.top());
			assertTrue(bodyFill.right() > 0 && bodyFill.right() == bodyFill.bottom(),
				"the body keeps the original ARGB over the whole square icon");
			assertEquals(color, bodyFill.color());
			var rims = graphics.fillsWithColor(rim);
			assertEquals(4, rims.size(), "four rim strips, as a ring rather than a filled background");
			assertEquals(color >>> 24, rim >>> 24, "the rim keeps the marker's alpha");
			assertTrue(rims.stream().noneMatch(fill -> fill.overlaps(body.getFirst())),
				"a translucent body must not reveal the complemented RGB underneath it");

			var routed = new RecordingGraphics();
			new DrawContext(routed).renderPing(null, false, true, color);
			assertEquals(5, routed.fills.size(), "the ping selector routes a plain marker through the diamond");
		}
	}

	@Test
	void itemPointersKeepTheirArrowAndPaintTheOptionalPlateAfterAnOverlappingTexture() throws Exception {
		for (var mode : List.of(DirectionIndicatorPosition.CROSSHAIR, DirectionIndicatorPosition.SCREEN_EDGE)) {
			for (boolean plate : List.of(false, true)) {
				assertItemPointer(mode, plate, false);
				assertItemPointer(mode, plate, true);
			}
		}
	}

	private static void assertItemPointer(DirectionIndicatorPosition mode, boolean plate, boolean overlap) throws Exception {
		boolean clipped = mode == DirectionIndicatorPosition.CROSSHAIR;
		var bearing = new ScreenPos(100, 120, -1);
		var flat = marker(1, DIMENSION, bearing);
		var item = marker(2, DIMENSION, bearing, "danger");
		var stack = new ItemStack(Items.STICK);
		setViewField(item, "itemStack", stack);
		// The plate covers the far texture but stops short of its arrow.
		setViewField(item, "distanceFactor", 1.25f);
		var near = marker(3, DIMENSION, new ScreenPos(218, 120, 1));
		var graphics = new RecordingGraphics();
		graphics.depthWrite = !overlap;
		@Unmodifiable List<MarkerView> views = overlap ? List.of(flat, item, near) : List.of(item, near);
		withCustomTextures(2, () -> graphics.draw(views, frame(mode, true, plate)));

		assertEquals(1, graphics.painterCalls.size());
		var call = graphics.painterCalls.getFirst();
		assertSame(stack, call.stack());
		assertTrue(graphics.events.contains(clipped ? "item:child" : "item:parent"));
		assertEquals(List.of(call.z()), graphics.onlyLane("arrow", item.getPingColor()).quadDepths());
		assertTrue(call.z() < graphics.markerDepths.getLast());
		assertEquals(plate ? 1 : 0, graphics.lanes("solid").size());
		if (plate) {
			graphics.assertPlate(call, item);
			assertTrue(graphics.events.contains(clipped ? "solid:child" : "solid:parent"));
		}
		assertEquals(overlap ? 1 : 0, graphics.lanes("icon").size(), "only the non-item uses the texture");
		if (overlap) {
			var icon = graphics.onlyLane("icon", flat.getPingColor());
			assertTrue(icon.quads().getFirst().containsPoint(call.x(), call.y()));
			assertEquals(icon.quadDepths(), graphics.onlyLane("arrow", flat.getPingColor()).quadDepths());
			if (plate || !clipped) assertTrue(graphics.submissions.indexOf(icon) < call.priorMeshes(),
				"a deferred texture would paint through the translucent plate");
		}
		assertEquals(clipped ? 2 : 1, graphics.flushCount());
		assertTrue(graphics.fills.isEmpty());
		graphics.assertDepth(false, !overlap);
	}

	@Test
	void clippedLanesSpanADisjointPlateButDrainBeforeAnOverlappingOneAndAcceptMoreGeometry() throws Exception {
		var graphics = new RecordingGraphics();
		var right = new ScreenPos(100, 120, -1);
		var far = marker(1, DIMENSION, right);
		var opposite = marker(2, DIMENSION, new ScreenPos(300, 120, -1));
		var overlapping = marker(3, DIMENSION, right, "danger");
		var near = marker(4, DIMENSION, right, "danger");
		for (var item : List.of(opposite, overlapping)) setViewField(item, "itemStack", new ItemStack(Items.STICK));
		graphics.draw(List.of(far, opposite, overlapping, near), frame(DirectionIndicatorPosition.CROSSHAIR, true, true));

		assertEquals(2, graphics.painterCalls.size());
		var first = graphics.painterCalls.getFirst();
		var second = graphics.painterCalls.getLast();
		graphics.assertPlate(first, opposite);
		graphics.assertPlate(second, overlapping);
		@Unmodifiable List<Submission> solids = graphics.lanes("solid");
		assertEquals(4, solids.size(), "two diamonds and two individual plates");
		var farDiamond = solids.stream().filter(s -> !s.quadsWithColor(far.getPingColor()).isEmpty()).findFirst().orElseThrow();
		assertTrue(farDiamond.quadsWithColor(far.getPingColor()).getFirst().containsPoint(second.x(), second.y()));
		assertTrue(graphics.submissions.indexOf(farDiamond) < second.priorMeshes());
		assertEquals(1, solids.getLast().quadsWithColor(near.getPingColor()).size());
		assertEquals(List.of(-48f, first.z()), graphics.onlyLane("arrow", far.getPingColor()).quadDepths());
		assertEquals(List.of(second.z(), 0f), graphics.onlyLane("arrow", near.getPingColor()).quadDepths());
		assertEquals(2, graphics.flushCount(), "only the clip boundaries may flush the host");
	}

	@Test
	void manyFlatQuadsAndBareItemsStayGroupedUntilAVisiblePlateWithOneClip() throws Exception {
		// Far more geometry than bounded overlap tracking retains without pinning its limit.
		final int flatQuads = 512, bareItems = 128, trailingQuads = 5;
		final int flatColor = 0x80112233, markerColor = 0xFF64B5F6;
		final float plateX = 320f, plateY = 180f;
		var graphics = new RecordingGraphics();
		var clip = frame(DirectionIndicatorPosition.CROSSHAIR, true, true).clip();
		var stack = new ItemStack(Items.STICK);
		try (var batch = new CrosshairIndicatorBatch(graphics, clip, graphics::mesh, graphics)) {
			batch.begin();
			var ctx = new DrawContext(graphics, graphics::paintItem);
			// Keep the geometry disjoint from the plate so only tracking exhaustion requires a drain.
			for (int i = 0; i < flatQuads; i++) {
				batch.fill(new Matrix4f().translation(40f + i % 50, 40f + i / 50, 0f), 0f, 0f, 1f, 1f, flatColor);
			}
			graphics.pose().pushPose();
			graphics.pose().translate(120f, 40f, 0f);
			for (int i = 0; i < bareItems; i++) ctx.renderPing(stack, DrawContext.PingIcon.ITEM, markerColor, batch);
			graphics.pose().popPose();
			assertEquals(bareItems, graphics.painterCalls.size());
			assertTrue(graphics.submissions.isEmpty(), "bare items must not drain the flat lane");
			assertEquals(List.of("read-depth-enable", "read-depth-function", "flush:parent", "push"),
				graphics.events.subList(0, 4));
			assertTrue(graphics.events.stream().noneMatch(event -> event.startsWith("solid:") || event.startsWith("texture:")));

			graphics.pose().pushPose();
			graphics.pose().translate(plateX, plateY, 0f);
			ctx.renderPing(stack, DrawContext.PingIcon.ITEM_WITH_BACKPLATE, markerColor, batch);
			graphics.pose().popPose();

			assertEquals(2, graphics.submissions.size(), "a visible plate drains the earlier lane first");
			var earlier = graphics.submissions.getFirst();
			var plate = graphics.submissions.getLast();
			assertEquals(flatQuads, earlier.quads().size());
			assertTrue(earlier.depthWrite());
			assertEquals(0xFFFFFFFF, plate.tint());
			assertFalse(plate.depthWrite());
			assertEquals(4, plate.vertexCount());
			int plateColor = RenderColorPolicy.itemBackplateColor(markerColor);
			for (float dx : List.of(-9f, 9f)) for (float dy : List.of(-9f, 9f)) {
				assertTrue(plate.vertices().contains(new Corner(plateX + dx, plateY + dy, 0f, plateColor)));
			}
			assertEquals(1, graphics.flushCount(), "a plate must not flush the host");

			for (int i = 0; i < trailingQuads; i++) {
				batch.fill(new Matrix4f().translation(100f + i, plateY, 0f), 0f, 0f, 1f, 1f, flatColor);
			}
			graphics.pose().pushPose();
			graphics.pose().translate(120f, 180f, 0f);
			ctx.renderPing(stack, DrawContext.PingIcon.ITEM, markerColor, batch);
			graphics.pose().popPose();
			assertEquals(2, graphics.submissions.size(), "trailing geometry waits for the pass boundary");
			batch.submit();
		}
		assertEquals(3, graphics.submissions.size());
		assertEquals(flatQuads, graphics.submissions.get(0).quads().size());
		assertEquals(1, graphics.submissions.get(1).quads().size());
		assertEquals(trailingQuads, graphics.submissions.get(2).quads().size());
		assertEquals(bareItems + 2, graphics.painterCalls.size());
		assertEquals(List.of("solid:child", "solid:child", "solid:child"), graphics.events.stream()
			.filter(event -> event.startsWith("solid:") || event.startsWith("texture:")).toList());
		assertEquals(1L, graphics.events.stream().filter("push"::equals).count());
		assertEquals(1L, graphics.events.stream().filter("pop"::equals).count());
		assertEquals(2, graphics.flushCount());
		assertEquals("parent", graphics.clips.getFirst());
		graphics.assertDepth(false);
		assertTrue(graphics.pose().clear());
	}

	@Test
	void hiddenOrMissingItemsLeaveOnlyTheFallbackIconsAndArrowEvenWithBackplatesEnabled() throws Exception {
		var view = marker(1, DIMENSION, new ScreenPos(401, 120, 1));
		for (boolean visible : List.of(false, true)) {
			setViewField(view, "itemStack", visible ? null : new ItemStack(Items.STICK));
			for (int textures : List.of(0, 2)) {
				var graphics = new RecordingGraphics();
				var frame = frame(DirectionIndicatorPosition.CROSSHAIR, visible, true);
				withCustomTextures(textures, () -> graphics.drawThroughMarkers(List.of(view), frame));
				assertTrue(graphics.painterCalls.isEmpty());
				assertEquals(1, graphics.only("arrow").quads().size());
				assertEquals(textures == 0 ? 10 : 0, graphics.lanes("solid").stream().mapToInt(s -> s.quads().size()).sum(),
					"one five-quad diamond in each pass or no solids for replacement textures");
				assertEquals(textures == 0 ? 0 : 2, graphics.lanes("icon").size());
			}
		}
		var empty = new RecordingGraphics();
		setViewField(view, "itemStack", ItemStack.EMPTY);
		withCustomTextures(2, () -> empty.drawThroughMarkers(List.of(view), frame(DirectionIndicatorPosition.CROSSHAIR, true, true)));
		assertTrue(empty.painterCalls.isEmpty());
		assertTrue(empty.lanes("solid").isEmpty(), "an empty stack has no body to back");
	}

	@Test
	void everyArrowBodyKeepsThePingArgbAndBatchesByFullTint() throws Exception {
		var graphics = new RecordingGraphics();
		var first = marker(1, DIMENSION, new ScreenPos(450, 120, 1), "danger");
		var second = marker(2, DIMENSION, new ScreenPos(-50, 120, 1), "danger");
		var third = marker(3, DIMENSION, new ScreenPos(450, 60, 1));
		for (var view : List.of(first, second, third)) setViewField(view, "itemStack", new ItemStack(Items.STICK));
		graphics.draw(List.of(first, second, third), frame(400, 240));

		var arrows = graphics.lanes("arrow");
		assertEquals(2, arrows.size(), "equal ARGB markers share one arrow lane; a different color gets its own");
		assertEquals(List.of(first.getPingColor(), third.getPingColor()), arrows.stream().map(Submission::tint).toList());
		assertEquals(List.of(2, 1), arrows.stream().map(submission -> submission.quads().size()).toList(),
			"each sharing marker adds one genuine arrow quad to the lane");
		assertEquals(List.of(-32f, -16f), arrows.getFirst().quadDepths(), "each marker keeps its own Z slot inside the lane");
		assertTrue(graphics.lanes("solid").isEmpty(), "bare items have neither a rim nor a backplate");
		assertTrue(graphics.lanes("icon").isEmpty());
		assertEquals(3, graphics.painterCalls.size());
		assertEquals(List.of(-32f, -16f, 0f), graphics.painterCalls.stream().map(PainterCall::z).toList());
		graphics.assertDepth(false);
	}

	@Test
	void equalScalesKeepTheProjectedSlotAndStackTrackingImmediatelyAfterAllocatedProperties() throws Exception {
		var config = scales(1.5, 1.5, 1.5, 1.5, 1.5);
		var full = paintHud(config, true, 1, List.of("Health", "Max health", "State"));
		var empty = paintHud(config, true, 1, List.of());
		assertEquals(8, full.text.size(), "distance, target, three properties, author and two inventory rows");
		assertEquals(5, empty.text.size());
		@NotNull Quad plate = full.plates.getFirst();
		assertEquals(200f, plate.centerX());
		assertEquals(120f, plate.centerY());
		assertEquals(plate.top(), full.background(0).bottom(), 0.001f);
		float stride = full.text.get(0).m31() - full.text.get(1).m31();
		assertTrue(stride > full.background(0).height());
		for (int row = 1; row <= 4; row++) {
			assertEquals(stride, full.text.get(row - 1).m31() - full.text.get(row).m31(), 0.001f);
		}
		assertEquals(stride, full.text.get(4).m31() - full.text.get(6).m31(), 0.001f);
		assertEquals(stride, full.text.get(6).m31() - full.text.get(7).m31(), 0.001f);
		assertEquals(full.text.get(2), empty.text.get(3), "the item takes the first free property slot");
		assertEquals(full.text.get(3), empty.text.get(4), "the fluid follows it without a gap");
	}

	@Test
	void bothPassesSpendOneBudgetInSourceOrderAndDoNotBackfillOverflow() throws Exception {
		var config = scales(1, 1, 1, 1, 1);
		@Unmodifiable List<String> properties = List.of("First", "Second", "Third");
		@Unmodifiable List<InventoryTrackingRenderer.Line> tracking = List.of("A", "B", "C", "D", "E", "F", "G", "H").stream()
			.map(label -> new InventoryTrackingRenderer.Line(label, null, null, null, null, false)).toList();
		for (int limit : List.of(0, 1, 3, 4, 10)) {
			config.setMaxTargetInfoLines(limit);
			var hud = paintHud(config, false, 1, 120, properties, tracking);
			assertEquals(3 + limit, hud.text.size(), "only distance, name and author are outside the shared budget");
			var rows = new ArrayList<>(hud.labels.subList(2, hud.labels.size()));
			assertTrue(rows.remove("Author"));
			assertEquals(List.of("First", "Second", "Third", "A", "B", "C", "D", "E", "F", "G").subList(0, limit), rows);
		}
		var overflow = paintHud(config, false, 1, 120,
			List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"), tracking);
		assertEquals(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "Author"),
			overflow.labels.subList(2, overflow.labels.size()));
	}

	@ParameterizedTest
	@EnumSource(value = EasterEgg.class, mode = EnumSource.Mode.EXCLUDE, names = "NONE")
	void newestHitAddsOneRowAboveBothPassesEvenAtZeroOrFullBudget(@NotNull EasterEgg script) throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setShowEasterEggs(true);
		config.setMaxTargetInfoLines(2);
		@NotNull MarkerView primary = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		// Midpoints of typing cues: no fade, shimmer tint or rocket on the selected row.
		@NotNull Frame hit = Objects.requireNonNull(script.frameAt(switch (script) {
			case NEW_YEAR_EARLY -> 9_000;
			case UNDEFINED -> 6_500;
			case RICKROLL -> 6_000;
			default -> 4_000;
		}));
		@NotNull String cue = Component.translatable(hit.translationKey()).getString();
		@NotNull HudSource<@NotNull HudProperty> latest = new HudSource<>(new MarkerId(3), 0xFF556677,
			List.of(new HudProperty(null, "State", false, false)));
		@NotNull HudSource<@NotNull HudProperty> selected = new HudSource<>(new MarkerId(2), 0xFF112233, List.of(), hit);
		@NotNull HudSource<@NotNull HudProperty> older = new HudSource<>(primary.getId(), primary.getPingColor(), List.of(),
			EasterEgg.NEW_YEAR.frameAt(7_500));
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> group = List.of(latest, selected, older);
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> tracking = itemTracking(primary);
		@NotNull Hud full = paintSources(config, primary, group, tracking);
		assertEquals(List.of("Target", "State", cue, "Author", "Stone"), full.labels.subList(1, full.labels.size()));
		assertEquals(List.of(0xFFFFFFFF, 0xFFFFFFFF, latest.markerArgb(), 0xFFFFFFFF, 0xFFFFFFFF, primary.getPingColor()), full.colors);
		float stride = full.text.get(2).m31() - full.text.getLast().m31();
		assertTrue(stride > 0);
		assertEquals(stride, full.text.getLast().m31() - full.text.get(3).m31(), 0.001f);
		assertTrue(full.background(3).bottom() <= full.background(5).top());
		assertTrue(full.graphics.rockets().isEmpty());

		config.setShowEasterEggs(false);
		@NotNull Hud hidden = paintSources(config, primary, group, tracking);
		assertEquals(List.of("Target", "State", "Author", "Stone"), hidden.labels.subList(1, hidden.labels.size()));
		assertEquals(full.text.getLast(), hidden.text.getLast());
		assertEquals(full.text.subList(0, 3), hidden.text.subList(0, 3));
		config.setShowEasterEggs(true);
		config.setMaxTargetInfoLines(0);
		@NotNull Hud zero = paintSources(config, primary, group, tracking);
		assertEquals(List.of("Target", cue, "Author"), zero.labels.subList(1, zero.labels.size()));
		assertEquals(new Matrix4f(full.text.get(2)).m30(full.text.get(3).m30()), zero.text.get(2),
			"first property slot, retaining the typing line's horizontal cursor allowance");
		assertEquals(0xFFFFFFFF, zero.colors.get(1), "hidden content still suppresses name coloring");
		@NotNull Hud only = paintSources(config, primary, List.of(selected), List.of());
		assertEquals(zero.labels, only.labels);
		assertEquals(primary.getPingColor(), only.colors.get(1), "an egg alone is not active target content");
	}

	/** A fully visible older celebration would be obvious even if only its decorations leaked through. */
	private static @NotNull Hud drawCue(@NotNull Frame cue) throws ReflectiveOperationException {
		@NotNull ClientConfig config = scales(1, 1, 1, 1.25, 1);
		config.setShowEasterEggs(true);
		config.setDirectionIndicatorPosition(DirectionIndicatorPosition.OFF);
		@NotNull MarkerView view = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		setViewField(view, "targetName", Component.literal("Target"));
		@NotNull LabelFont font = new LabelFont();
		font.proportional = true;
		@NotNull Hud hud = drawSources(config, view, new Target.LocationTarget(DIMENSION, 0, 0, 0), 1, List.of(
			new HudSource<>(new MarkerId(2), 0xFF112233, List.of(), cue),
			new HudSource<>(view.getId(), view.getPingColor(), List.of(), EasterEgg.NEW_YEAR.frameAt(7_500))), List.of(), font);
		hud.graphics.assertOrdinaryState(false);
		if (!cue.fireworks()) assertTrue(hud.graphics.rockets().isEmpty(), "the older source must stay hidden");
		return hud;
	}

	@Test
	void typingKeepsTheNormalizedLineFixedThroughPrefixesDeletionAndRepeatedCursorBlinks() throws Exception {
		// An untranslated key gives us controlled wide/narrow glyphs and a one-glyph ellipsis.
		@NotNull String key = "Wi…WiWiiWWWiiiiWiWiiW";
		@NotNull String line = "Wi...WiWiiWWWiiiiWiWiiW";
		@NotNull Hud full = drawCue(new Frame(line, false, false, Animation.TYPING, 3_000, 6_000));
		assertEquals(line, full.labels.get(2));
		@NotNull String previous = "";
		boolean entering = false, deleting = false, lit = false;
		int flashes = 0;
		for (int t = 0; t < 6_000; t += 100) {
			@NotNull Hud hud = drawCue(new Frame(key, false, false, Animation.TYPING, t, 6_000));
			assertEquals(full.backgrounds, hud.backgrounds, "reserve the normalized width even with no visible glyphs");
			@NotNull String visible = hud.labels.size() == 3 ? "" : hud.labels.get(2);
			assertTrue(line.startsWith(visible), "expected a prefix at " + t);
			assertTrue(t <= 3_000 ? visible.startsWith(previous) : previous.startsWith(visible), "wrong typing direction at " + t);
			previous = visible;
			if (t == 0) assertTrue(visible.isEmpty());
			if (t == 3_000) assertEquals(line, visible);
			if (!visible.isEmpty()) assertEquals(full.text.get(2), hud.text.get(2), "a partial line must not recenter");
			if (!line.equals(visible)) {
				entering |= !visible.isEmpty() && t < 3_000;
				deleting |= !visible.isEmpty() && t > 3_000;
				assertTrue(hud.cursor.isEmpty(), "no cursor while adding or deleting glyphs");
			} else if (!hud.cursor.isEmpty()) {
				if (!lit) flashes++;
				assertHollowCursor(hud, LabelFont.advance(line));
			}
			lit = !hud.cursor.isEmpty();
		}
		assertTrue(entering && deleting, "both transitions must reach the font as partial text");
		assertTrue(flashes >= 2, "the cursor must disappear and light up again");
	}

	private static void assertHollowCursor(@NotNull Hud hud, int width) {
		@NotNull @Unmodifiable List<@NotNull Quad> edges = hud.cursor;
		assertEquals(4, edges.size());
		float left = (float) -edges.stream().mapToDouble((@NotNull Quad q) -> q.extent(-1, 0)).max().orElseThrow();
		float right = (float) edges.stream().mapToDouble((@NotNull Quad q) -> q.extent(1, 0)).max().orElseThrow();
		float top = (float) edges.stream().mapToDouble(Quad::top).min().orElseThrow();
		float bottom = (float) edges.stream().mapToDouble(Quad::bottom).max().orElseThrow();
		float x = (left + right) / 2, y = (top + bottom) / 2;
		@NotNull Matrix4f text = hud.text.get(2);
		float gap = left - (text.m30() + width * text.m00());
		assertTrue(gap >= 0 && gap <= right - left, "the cursor belongs next to the full text");
		assertEquals(hud.anchorX, (text.m30() + right) / 2, 0.001f, "center text and cursor together");
		@NotNull Quad backing = hud.background(2);
		for (@NotNull Quad edge : edges) {
			assertTrue(edge.height() > 0 && edge.extent(1, 0) > -edge.extent(-1, 0));
			assertFalse(edge.containsPoint(x, y), "the center must stay open");
			assertTrue(edge.corners().stream().allMatch((@NotNull Corner c) -> backing.containsPoint(c.x(), c.y())
				&& Objects.requireNonNull(c.argb()) >>> 24 > 0));
		}
		for (float side : List.of(left, right)) assertTrue(edges.stream().anyMatch((@NotNull Quad q) -> q.containsPoint(side, y)));
		for (float side : List.of(top, bottom)) assertTrue(edges.stream().anyMatch((@NotNull Quad q) -> q.containsPoint(x, side)));
	}

	@ParameterizedTest
	@CsvSource({"NEW_YEAR, 3000", "RICKROLL, 4000"})
	void fadingCueNeverFlashesOpaqueOrRevealsAnOlderSource(@NotNull EasterEgg script, int end) throws Exception {
		@NotNull Hud held = drawCue(Objects.requireNonNull(script.frameAt(end / 2)));
		assertEquals(255, held.colors.get(2) >>> 24);
		for (boolean exit : List.of(false, true)) {
			boolean translucent = false;
			int previousAlpha = 0;
			for (int offset : List.of(0, 1, 10, 16, 80)) {
				@NotNull Frame cue = Objects.requireNonNull(script.frameAt(exit ? end - 1 - offset : offset));
				@NotNull Hud hud = drawCue(cue);
				assertEquals(held.backgrounds, hud.backgrounds);
				@NotNull @Unmodifiable List<@NotNull String> rows = hud.labels.subList(1, hud.labels.size());
				if (rows.equals(List.of("Target", "Author"))) continue;
				assertEquals(List.of("Target", Component.translatable(cue.translationKey()).getString(), "Author"), rows);
				int alpha = hud.colors.get(2) >>> 24;
				assertTrue(alpha >= 4, "Minecraft 1.21.1 Font.adjustColor promotes alpha 0..3 to opaque");
				assertTrue(alpha >= previousAlpha, "no bright flash nearer the fade boundary");
				previousAlpha = alpha;
				translucent |= alpha < 255;
			}
			assertTrue(translucent, "expected a visible fade, not a hard cut");
		}
	}

	@Test
	void popBreathesAroundTheTextCenterWithoutScalingTheBackingOrItsNeighbors() throws Exception {
		@NotNull String key = Objects.requireNonNull(EasterEgg.NEW_YEAR.frameAt(1_500)).translationKey();
		@NotNull Hud still = drawCue(new Frame(key, false, false));
		@NotNull Matrix4f base = still.text.get(2);
		float centerY = base.m31() + still.lineHeight * base.m11() / 2;
		float min = Float.POSITIVE_INFINITY, max = 0;
		for (int t : List.of(80, 850, 1_250, 1_500, 2_100, 2_920)) {
			@NotNull Hud hud = drawCue(Objects.requireNonNull(EasterEgg.NEW_YEAR.frameAt(t)));
			assertEquals(still.labels, hud.labels);
			assertEquals(still.backgrounds, hud.backgrounds);
			assertEquals(still.icon, hud.icon);
			assertEquals(still.text.getLast(), hud.text.getLast(), "author drawn after the pop");
			@NotNull Matrix4f text = hud.text.get(2);
			assertEquals(text.m00(), text.m11());
			assertEquals(hud.anchorX, text.m30() + LabelFont.advance(hud.labels.get(2)) * text.m00() / 2, 0.001f);
			assertEquals(centerY, text.m31() + hud.lineHeight * text.m11() / 2, 0.001f);
			if (hud.colors.get(2) >>> 24 == 255) {
				min = Math.min(min, text.m11());
				max = Math.max(max, text.m11());
			}
		}
		assertTrue(min > 0 && min < max, "the fully readable text should still breathe");
	}

	@Test
	void celebrationSweepsGoldAcrossGlyphStylesWithoutMovingOrTintingTheRockets() throws Exception {
		@NotNull Hud full = drawCue(Objects.requireNonNull(EasterEgg.NEW_YEAR.frameAt(7_500)));
		@NotNull Submission fixed = full.graphics.rockets().getFirst();
		boolean left = false, crossed = false;
		for (int t = 5_100; t < 10_000; t += 200) {
			@NotNull Hud hud = drawCue(Objects.requireNonNull(EasterEgg.NEW_YEAR.frameAt(t)));
			assertEquals(full.labels, hud.labels);
			assertEquals(full.text, hud.text);
			assertEquals(full.background(2), hud.background(2));
			assertEquals(1, hud.graphics.rockets().size());
			@NotNull Submission rockets = hud.graphics.rockets().getFirst();
			assertEquals(fixed.quads(), rockets.quads());
			assertEquals(0xFFFFFFFF, rockets.tint());
			// A uniform tint cancels out. Look for more warm gold on the left, then on the right.
			@NotNull @Unmodifiable List<@NotNull Integer> glyphs = hud.glyphColors.get(2);
			int balance = 0;
			for (int i = 0; i < glyphs.size(); i++) {
				int color = glyphs.get(i), red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
				if (red > green && green > blue) balance += Integer.compare(i, glyphs.size() - 1 - i) * (red - blue);
			}
			if (balance < 0) left = true;
			if (balance > 0) {
				assertTrue(left, "the first sweep must start on the left");
				crossed = true;
			}
		}
		assertTrue(crossed, "the font must receive a moving per-glyph highlight");
	}

	@Test
	void replacementHidesOnlyOrdinaryRowsAndRevealsCurrentValuesWithoutMovingTheDrop() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setShowEasterEggs(true);
		config.setMaxTargetInfoLines(2);
		@NotNull MarkerView primary = droppedItem(Component.literal("Target"));
		setViewField(primary, "itemStack", new ItemStack(Items.STICK));
		@NotNull Frame replace = new Frame("item.minecraft.firework_rocket", false, true);
		@NotNull String cue = Component.translatable(replace.translationKey()).getString();
		@NotNull HudProperty count = HudProperty.itemCount("64", false);
		@NotNull HudSource<@NotNull HudProperty> original = new HudSource<>(primary.getId(), primary.getPingColor(),
			List.of(count, new HudProperty(null, "Busy", false, false)), replace);
		@NotNull Hud first = paintItemLine(config, primary, List.of(original), itemTracking(primary), " x 64");
		assertEquals(List.of("Target", " x 64", cue, "Author"), first.labels.subList(1, first.labels.size()));
		assertEquals(0xFFFFFFFF, first.colors.get(1), "replacement does not reveal the marker tint");
		assertEquals(1, first.graphics.flushCount(), "the empty tracking pass has no host work");

		@NotNull HudSource<@NotNull HudProperty> changed = new HudSource<>(primary.getId(), primary.getPingColor(),
			List.of(count, new HudProperty(null, "Ready", false, false)), replace);
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> tracking = List.of(new HudSource<>(primary.getId(),
			primary.getPingColor(), List.of(new Line("Copper", null, null, null, null, false))));
		@NotNull Hud second = paintItemLine(config, primary, List.of(changed), tracking, " x 64");
		assertEquals(first.labels, second.labels);
		@NotNull Hud restored = paintItemLine(config, primary,
			List.of(new HudSource<>(primary.getId(), primary.getPingColor(), changed.rows())), tracking, " x 64");
		assertEquals(List.of("Target", " x 64", "Ready", "Author", "Copper"), restored.labels.subList(1, restored.labels.size()));
		assertEquals(restored.text.subList(0, 5), second.text, "replacement occupies only the first extra slot");
		assertEquals(restored.colors.subList(0, 3), second.colors.subList(0, 3));
		assertEquals(restored.graphics.painterCalls, second.graphics.painterCalls);
		assertEquals(restored.plates, second.plates);
	}

	@ParameterizedTest
	@CsvSource({"1, 1.25, false", "128, 0.75, true"})
	void celebrationQueuesTwoUntintedFlatRocketsInsideTheScaledExtraBacking(int distance, double extra, boolean item)
		throws Exception {
		@NotNull ClientConfig config = scales(1.5, 1, 1, extra, 1);
		config.setShowEasterEggs(true);
		config.setDirectionIndicatorPosition(DirectionIndicatorPosition.OFF);
		config.setItemIconVisible(item);
		config.setMaxTargetInfoLines(0);
		@NotNull MarkerView view = droppedItem(Component.literal("Target"));
		setViewField(view, "itemStack", new ItemStack(Items.STICK));
		@NotNull Frame celebration = Objects.requireNonNull(EasterEgg.NEW_YEAR.frameAt(7_500));
		@NotNull String cue = Component.translatable(celebration.translationKey()).getString();
		@NotNull LabelFont font = new LabelFont();
		@NotNull Hud hud = drawSources(config, view, DROPPED_ITEM, distance,
			List.of(new HudSource<>(view.getId(), view.getPingColor(), List.of(), celebration)), List.of(), font);
		assertEquals(List.of("Target", cue, "Author"), hud.labels.subList(1, hud.labels.size()));
		assertEquals(1, Collections.frequency(font.measured, cue));
		assertEquals(item ? 1 : 0, hud.graphics.painterCalls.size(), "only the actual drop can reach the item painter");
		hud.assertPing(view, false);
		hud.graphics.assertOrdinaryState(false);
		assertEquals(1, hud.graphics.flushCount());
		assertEquals(1, hud.graphics.rockets().size());
		@NotNull Submission rockets = hud.graphics.rockets().getFirst();
		assertEquals(0xFFFFFFFF, rockets.tint());
		assertSame(DefaultVertexFormat.POSITION_TEX, rockets.format());
		assertEquals(8, rockets.vertexCount());
		@NotNull Matrix4f text = hud.text.get(2);
		@NotNull Quad backing = hud.background(2);
		assertTrue(hud.graphics.submissions.subList(0, hud.graphics.submissions.indexOf(rockets)).stream()
			.anyMatch((@NotNull Submission submission) -> submission.quads().contains(backing)), "the backing must paint before both rockets");
		assertEquals(extra * (distance == 1 ? 1 : 0.5), text.m11(), 0.001);
		assertEquals(hud.anchorX, text.m30() + LabelFont.WIDTH * text.m00() * 0.5f, 0.001f);
		@NotNull Quad left = rockets.quads().getFirst();
		@NotNull Quad right = rockets.quads().getLast();
		assertEquals(hud.anchorX, (left.centerX() + right.centerX()) * 0.5f, 0.001f);
		assertTrue(left.extent(1, 0) < text.m30());
		assertTrue(-right.extent(-1, 0) > text.m30() + LabelFont.WIDTH * text.m00());
		for (@NotNull Quad icon : rockets.quads()) {
			assertEquals(text.m32(), icon.z());
			assertEquals(backing.centerY(), icon.centerY(), 0.001f);
			assertEquals(hud.lineHeight * text.m11(), icon.height(), 0.001f);
			assertEquals(icon.height(), icon.extent(1, 0) + icon.extent(-1, 0), 0.001);
			assertTrue(icon.corners().stream().allMatch((@NotNull Corner corner) -> backing.containsPoint(corner.x(), corner.y())));
		}
	}

	@Test
	void disabledOrUnmeasurableCelebrationLeavesNoOrphanTexturesAndRetriesNormally() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		@NotNull MarkerView view = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		@NotNull Frame celebration = Objects.requireNonNull(EasterEgg.NEW_YEAR.frameAt(7_500));
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(new HudSource<>(
			view.getId(), view.getPingColor(), List.of(new HudProperty(null, "State", false, false)), celebration));
		config.setShowEasterEggs(false);
		@NotNull Hud disabled = paintSources(config, view, sources, itemTracking(view));
		assertTrue(disabled.graphics.rockets().isEmpty());
		config.setShowEasterEggs(true);
		@NotNull LabelFont font = new LabelFont();
		font.failWidth = Component.translatable(celebration.translationKey()).getString();
		try (@NotNull DiagnosticLogCapture ignored = new DiagnosticLogCapture()) {
			@NotNull Hud failed = paintSources(config, view, false, 1, sources, itemTracking(view), font);
			assertTrue(failed.graphics.rockets().isEmpty());
			assertEquals(disabled.labels, failed.labels);
			assertEquals(disabled.text, failed.text);
			assertEquals(disabled.backgrounds, failed.backgrounds);
		}
		@NotNull Hud retry = paintSources(config, view, sources, itemTracking(view));
		assertEquals(1, retry.graphics.rockets().size());
		assertEquals(disabled.labels.size() + 1, retry.labels.size());
		float step = retry.text.get(5).m31() - retry.text.get(6).m31();
		assertEquals(step, retry.text.get(6).m31() - retry.text.get(3).m31(), 0.001f, "unused slots leave no gap");
	}

	@Test
	void overlappingCelebrationsKeepMarkerDepthAndAbortWithoutReplayingTheFailedMesh() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setShowEasterEggs(true);
		@NotNull ScreenPos point = new ScreenPos(200, 120, 1);
		@NotNull MarkerView far = marker(1, DIMENSION, point);
		@NotNull MarkerView near = marker(2, DIMENSION, point);
		@NotNull Frame cue = Objects.requireNonNull(EasterEgg.NEW_YEAR.frameAt(7_500));
		@NotNull MarkerHudFrame hud = new MarkerHudFrame(List.of(far, near), List.of(), config, Map.of(
			far.getId(), List.of(new HudSource<>(far.getId(), far.getPingColor(), List.of(), cue)),
			near.getId(), List.of(new HudSource<>(near.getId(), near.getPingColor(), List.of(), cue))));
		for (boolean fail : List.of(false, true)) {
			@NotNull RecordingGraphics graphics = new RecordingGraphics();
			@NotNull LabelFont font = new LabelFont();
			@NotNull MarkerHudLayout layout = new MarkerHudLayout(config, font);
			@NotNull IllegalStateException failure = new IllegalStateException("rocket submission");
			@NotNull Runnable draw = () -> OverlayRenderer.draw(graphics, hud.views, DIMENSION, null,
				(@NotNull DrawContext ctx, @NotNull MarkerView view) -> PingLocationRenderer.draw(ctx, view, config, layout, hud),
				(@NotNull RenderType type, @NotNull MeshData mesh, int tint) -> {
					graphics.mesh(type, mesh, tint);
					if (fail && graphics.submissions.getLast().isRocket()) {
						graphics.write(false);
						throw failure;
					}
				}, graphics, graphics::paintItem);
			if (fail) {
				try (@NotNull DiagnosticLogCapture ignored = new DiagnosticLogCapture()) {
					assertSame(failure, assertThrows(IllegalStateException.class, draw::run));
				}
			} else draw.run();
			@NotNull @Unmodifiable List<@NotNull Submission> rockets = graphics.rockets();
			assertEquals(fail ? 1 : 2, rockets.size());
			float farZ = font.text.getFirst().m32(), nearZ = font.text.getLast().m32();
			assertTrue(farZ < nearZ);
			assertEquals(List.of(farZ, farZ), rockets.getFirst().quadDepths());
			if (!fail) assertEquals(List.of(nearZ, nearZ), rockets.getLast().quadDepths());
			assertEquals(1, graphics.flushCount());
			graphics.assertOrdinaryState(false);
			assertTrue(graphics.pose().clear());
		}
	}

	@Test
	void tintUsesPreLimitContentAndTheWholeMarkerNotAnInventoryPhrase() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		@Unmodifiable List<InventoryTrackingRenderer.Line> tracking = List.of(
			new InventoryTrackingRenderer.Line("Stone", 8L, "danger", null, null, false),
			new InventoryTrackingRenderer.Line(InventoryResourceKind.FLUID, "Water", 81L, "danger", null, null, true));
		int white = 0xFFFFFFFF, grey = 0xFF7A7A7A;
		config.setMaxTargetInfoLines(0);
		var bare = paintHud(config, false, 1, 120, List.of(), List.of());
		int marker = Objects.requireNonNull(bare.icon.getLast().corners().getFirst().argb());
		assertTrue(marker != white && marker != grey);
		assertEquals(List.of(white, marker, white), bare.colors, "only an empty marker tints its name");
		assertEquals(List.of(white, white, white), paintHud(config, false, 1, 120, List.of(), tracking).colors);
		assertEquals(List.of(white, white, white), paintHud(config, false, 1, 120, List.of("Health"), List.of()).colors);
		config.setMaxTargetInfoLines(3);
		assertEquals(List.of(white, white, marker, white, marker, grey),
			paintHud(config, false, 1, 120, List.of("Health"), tracking).colors);
		config.setMarkerContentColorEnabled(false);
		assertEquals(List.of(white, white, white, white, white, grey),
			paintHud(config, false, 1, 120, List.of("Health"), tracking).colors);
		config.setMarkerNameColorEnabled(false);
		assertEquals(List.of(white, white, white), paintHud(config, false, 1, 120, List.of(), List.of()).colors);
	}

	@Test
	void neutralDefaultBelongsOnlyToThePrimaryAndDoesNotSuppressNameTint() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		@NotNull MarkerView primary = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		@NotNull PresentationPropertyRef health = PresentationPropertyRef.root("minecraft:basic", "minecraft:entity.health");
		@NotNull HudSource<@NotNull HudProperty> own = new HudSource<>(primary.getId(), primary.getPingColor(),
			List.of(new HudProperty(health, "Primary health", false, true)));
		int danger = MarkerView.fallbackPingColor("danger");
		@NotNull HudSource<@NotNull HudProperty> other = new HudSource<>(new MarkerId(2), danger,
			List.of(new HudProperty(health, "Other health", false, true)));
		@NotNull HudSource<@NotNull HudProperty> selected = new HudSource<>(new MarkerId(3), danger,
			List.of(new HudProperty(health, "Selected health", true, true)));
		int white = 0xFFFFFFFF;
		config.setMaxTargetInfoLines(0);
		assertEquals(List.of(white, primary.getPingColor(), white), paintSources(config, primary, List.of(other, own), List.of()).colors);
		assertEquals(List.of(white, white, white), paintSources(config, primary, List.of(selected, own), List.of()).colors);
		config.setMaxTargetInfoLines(1);
		@NotNull Hud neutral = paintSources(config, primary, List.of(other, own), List.of());
		assertEquals(List.of("Target", "Primary health", "Author"), neutral.labels.subList(1, neutral.labels.size()));
		assertEquals(List.of(white, primary.getPingColor(), white, white), neutral.colors);
		assertEquals(List.of(white, primary.getPingColor(), white), paintSources(config, primary, List.of(other), List.of()).colors,
			"without a primary default the HUD must not borrow a neutral row");
		config.setMaxTargetInfoLines(ClientConfigBounds.MAX_TARGET_INFO_LINES);
		@NotNull Hud active = paintSources(config, primary, List.of(selected, other, own), List.of());
		assertEquals(List.of("Target", "Selected health", "Author"), active.labels.subList(1, active.labels.size()));
		assertEquals(List.of(white, white, danger, white), active.colors);
		assertEquals(neutral.text.get(2), active.text.get(2), "the selection replaces the original slot");
	}

	@Test
	void defaultSlotThenDistinctPropertiesThenContiguousTrackingUseTheirOwnSourceColors() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		@NotNull MarkerView primary = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		int own = primary.getPingColor(), newer = MarkerView.fallbackPingColor("loot"), latest = MarkerView.fallbackPingColor("danger");
		int white = 0xFFFFFFFF, grey = 0xFF7A7A7A;
		@NotNull PresentationPropertyRef iron = new PresentationPropertyRef("test:storage", "test:items", List.of("iron"));
		@NotNull PresentationPropertyRef copper = new PresentationPropertyRef("test:storage", "test:items", List.of("copper"));
		@NotNull PresentationPropertyRef health = PresentationPropertyRef.root("minecraft:basic", "minecraft:entity.health");
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> properties = List.of(
			new HudSource<>(new MarkerId(3), latest, List.of(new HudProperty(iron, "Latest iron", true, false))),
			new HudSource<>(new MarkerId(2), newer, List.of(new HudProperty(health, "Selected health", true, true))),
			new HudSource<>(primary.getId(), own, List.of(new HudProperty(health, "Older health", true, true),
				new HudProperty(iron, "Older iron", true, false), new HudProperty(copper, "Copper", true, false))));
		@NotNull Line stone = new Line("Stone", null, null, null, null, false);
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> inventory = List.of(
			new HudSource<>(new MarkerId(3), latest, List.of(stone, new Line("Stale", null, null, null, null, true))),
			new HudSource<>(primary.getId(), own, List.of(stone, new Line("Last", null, null, null, null, false))));
		config.setMaxTargetInfoLines(1);
		@NotNull Hud single = paintSources(config, primary, properties, inventory);
		assertEquals(List.of(white, white, newer, white), single.colors);
		assertEquals("Selected health", single.labels.get(2));
		config.setMaxTargetInfoLines(6);
		@NotNull Hud partial = paintSources(config, primary, properties, inventory);
		assertEquals(List.of("Latest iron", "Copper", "Author", "Stone", "Stale", "Stone"), partial.labels.subList(3, partial.labels.size()));
		config.setMaxTargetInfoLines(ClientConfigBounds.MAX_TARGET_INFO_LINES);
		@NotNull Hud full = paintSources(config, primary, properties, inventory);
		assertEquals(List.of("Target", "Selected health", "Latest iron", "Copper", "Author", "Stone", "Stale", "Stone", "Last"),
			full.labels.subList(1, full.labels.size()));
		assertEquals(List.of(white, white, newer, latest, own, white, latest, grey, own, own), full.colors);
		assertEquals(own, Objects.requireNonNull(full.icon.getLast().corners().getFirst().argb()));
		full.assertTrackingContinuation();
		float stride = full.text.get(6).m31() - full.text.get(7).m31();
		assertEquals(stride, full.text.get(7).m31() - full.text.get(8).m31(), 0.0001f, "no gap between inventory sources");
		assertEquals(stride, full.text.get(8).m31() - full.text.get(9).m31(), 0.0001f);
		config.setMarkerContentColorEnabled(false);
		assertEquals(List.of(white, white, white, white, white, white, white, grey, white, white),
			paintSources(config, primary, properties, inventory).colors);
	}

	@Test
	void fullReferencesNotTextSelectOneSourceAndRetirementRevealsTheOlderRow() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setMaxTargetInfoLines(0);
		@NotNull MarkerView primary = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		@NotNull HudProperty latest = new HudProperty(new PresentationPropertyRef("a:list", "a:items", List.of("ore", "iron")),
			"Same", true, false);
		@NotNull HudProperty previous = new HudProperty(new PresentationPropertyRef("a:list", "a:items", List.of("ore", "iron")),
			"Previous", true, false);
		@NotNull HudProperty adapter = new HudProperty(new PresentationPropertyRef("b:list", "a:items", List.of("ore", "iron")),
			"Same", true, false);
		@NotNull HudProperty field = new HudProperty(new PresentationPropertyRef("a:list", "b:items", List.of("ore", "iron")),
			"Same", true, false);
		@NotNull HudProperty path = new HudProperty(new PresentationPropertyRef("a:list", "a:items", List.of("bar", "iron")),
			"Same", true, false);
		@NotNull HudSource<@NotNull HudProperty> newer = new HudSource<>(new MarkerId(2), MarkerView.fallbackPingColor("danger"),
			List.of(latest));
		@NotNull HudSource<@NotNull HudProperty> older = new HudSource<>(primary.getId(), primary.getPingColor(),
			List.of(previous, adapter, field, path));
		@NotNull MarkerHudFrame frame = new MarkerHudFrame(List.of(primary), List.of(), config, Map.of(primary.getId(), List.of(newer, older)));
		@NotNull @Unmodifiable List<@NotNull PropertyRow> rows = frame.properties(primary);
		assertEquals(List.of(latest, adapter, field, path), rows.stream().map(PropertyRow::property).toList());
		assertEquals(newer.sourceId(), rows.getFirst().sourceId());
		assertThrows(UnsupportedOperationException.class, rows::clear);
		@NotNull MarkerHudFrame retired = new MarkerHudFrame(List.of(primary), List.of(), config, Map.of(primary.getId(), List.of(older)));
		assertEquals(new PropertyRow(primary.getId(), primary.getPingColor(), previous), retired.properties(primary).getFirst());
		assertEquals(latest, rows.getFirst().property(), "a new plan never rewrites an earlier snapshot");
	}

	@Test
	void latePrimaryDefaultCountsAgainstTheCandidateBoundBeforeTheViewerLimit() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setMaxTargetInfoLines(1);
		@NotNull MarkerView primary = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		@NotNull HudProperty neutral = new HudProperty(PresentationPropertyRef.root("minecraft:basic", "minecraft:entity.health"),
			"Health", false, true);
		int bound = ClientConfigBounds.MAX_TARGET_INFO_LINES;
		@NotNull @Unmodifiable List<@NotNull HudProperty> explicit = fullPropertyList();
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(
			new HudSource<>(new MarkerId(2), MarkerView.fallbackPingColor("danger"), explicit),
			new HudSource<>(primary.getId(), primary.getPingColor(), List.of(neutral)));
		@NotNull MarkerHudFrame frame = new MarkerHudFrame(List.of(primary), List.of(), config, Map.of(primary.getId(), sources));
		@NotNull @Unmodifiable List<@NotNull PropertyRow> rows = frame.properties(primary);
		assertEquals(bound, rows.size());
		assertEquals(neutral, rows.getFirst().property());
		assertEquals(explicit.subList(0, bound - 1), rows.stream().skip(1).map(PropertyRow::property).toList());
		@NotNull Hud visible = paintSources(config, primary, sources, List.of());
		assertEquals(List.of("Target", "Health", "Author"), visible.labels.subList(1, visible.labels.size()));
		assertEquals(List.of(0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF), visible.colors,
			"the hidden active row suppresses name coloring without tinting the visible neutral row");
	}

	private static @NotNull @Unmodifiable List<@NotNull HudProperty> fullPropertyList() {
		@NotNull List<@NotNull HudProperty> rows = new ArrayList<>();
		for (int i = 0; i < ClientConfigBounds.MAX_TARGET_INFO_LINES; i++) {
			rows.add(new HudProperty(PresentationPropertyRef.root("test:list", "test:field_" + i), "Row " + i, true, false));
		}
		return List.copyOf(rows);
	}

	@Test
	void lateItemSelectionsStillPaintAfterEveryPropertySlotHasBeenFilled() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setMaxTargetInfoLines(ClientConfigBounds.MAX_TARGET_INFO_LINES);
		@NotNull MarkerView primary = droppedItem(Component.literal("Target"));
		@NotNull @Unmodifiable List<@NotNull HudProperty> rows = fullPropertyList();
		int selected = MarkerView.fallbackPingColor("loot");
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(
			new HudSource<>(new MarkerId(3), MarkerView.fallbackPingColor("danger"), rows),
			new HudSource<>(new MarkerId(2), selected, List.of(HudProperty.itemName("minecraft:stick"), HudProperty.itemCount("64", true))));
		@NotNull Hud hud = paintItemLine(config, primary, sources, List.of(), " x 64");
		assertEquals(List.of("Target", " x 64"), hud.labels.subList(1, 3));
		assertEquals(List.of(selected, selected), hud.colors.subList(1, 3));
		assertEquals(rows.stream().map(HudProperty::text).toList(), hud.labels.subList(3, hud.labels.size() - 1));
		assertEquals("Author", hud.labels.getLast());

		config.setMaxTargetInfoLines(1);
		@NotNull Hud single = paintItemLine(config, primary, sources, List.of(), " x 64");
		assertEquals(List.of("Target", " x 64", "Row 0", "Author"), single.labels.subList(1, single.labels.size()));
	}

	@Test
	void zeroSlotsStillResolveAndRetireEachItemSelectionIndependently() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setMaxTargetInfoLines(0);
		@NotNull MarkerView primary = droppedItem(Component.literal("Target").withColor(0x123456));
		int white = 0xFFFFFFFF, own = primary.getPingColor(), old = MarkerView.fallbackPingColor("request");
		int id = MarkerView.fallbackPingColor("loot"), count = MarkerView.fallbackPingColor("danger");
		@NotNull HudSource<@NotNull HudProperty> neutral = new HudSource<>(primary.getId(), own,
			List.of(HudProperty.itemCount("1", false)));
		@NotNull HudSource<@NotNull HudProperty> previous = new HudSource<>(new MarkerId(2), old,
			List.of(HudProperty.itemName("minecraft:stick"), HudProperty.itemCount("12", true)));
		@NotNull HudSource<@NotNull HudProperty> amount = new HudSource<>(new MarkerId(3), count,
			List.of(HudProperty.itemCount("64", true)));
		@NotNull HudSource<@NotNull HudProperty> name = new HudSource<>(new MarkerId(4), id,
			List.of(HudProperty.itemName("minecraft:stick"), HudProperty.itemCount("32", false)));

		assertItemColors(config, primary, List.of(name, amount, previous, neutral), id, " x 64", count);
		assertItemColors(config, primary, List.of(amount, previous, neutral), old, " x 64", count);
		assertItemColors(config, primary, List.of(name, previous, neutral), id, " x 12", old);
		assertItemColors(config, primary, List.of(name, neutral), id, " x 1", white);
		assertItemColors(config, primary, List.of(amount, neutral), 0xFF123456, " x 64", count);
		assertItemColors(config, primary, List.of(neutral), own, " x 1", white);
		@NotNull Hud missing = paintItemLine(config, primary, List.of(name), List.of(), null);
		assertEquals(List.of("Target", "Author"), missing.labels.subList(1, missing.labels.size()), "no borrowed neutral count");
		assertEquals(id, missing.colors.get(1));
		config.setMarkerContentColorEnabled(false);
		assertItemColors(config, primary, List.of(amount, neutral), 0xFF123456, " x 64", white);
	}

	private static void assertItemColors(@NotNull ClientConfig config, @NotNull MarkerView primary,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources, int nameColor, @NotNull String suffix,
		int countColor) throws ReflectiveOperationException {
		@NotNull Hud hud = paintItemLine(config, primary, sources, List.of(), suffix);
		assertEquals(List.of("Target", suffix, "Author"), hud.labels.subList(1, hud.labels.size()));
		assertEquals(List.of(0xFFFFFFFF, nameColor, countColor, 0xFFFFFFFF), hud.colors);
		assertEquals(primary.getPingColor(), Objects.requireNonNull(hud.icon.getLast().corners().getFirst().argb()));
	}

	@Test
	void selectedItemIdUsesContentTintInsteadOfNameColorOrPreservation() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		@NotNull MarkerView primary = droppedItem(Component.literal("Target").withColor(0x123456));
		int tint = MarkerView.fallbackPingColor("loot");
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(
			new HudSource<>(new MarkerId(2), tint, List.of(HudProperty.itemName("minecraft:stick"))),
			new HudSource<>(primary.getId(), primary.getPingColor(), List.of(HudProperty.itemCount("1", false))));
		for (boolean enabled : List.of(false, true)) {
			config.setMarkerNameColorEnabled(enabled);
			for (boolean preserve : List.of(false, true)) {
				config.setPreserveColoredTargetNames(preserve);
				assertItemColors(config, primary, sources, tint, " x 1", 0xFFFFFFFF);
			}
		}
		config.setMarkerNameColorEnabled(true);
		config.setPreserveColoredTargetNames(false);
		config.setMarkerContentColorEnabled(false);
		assertItemColors(config, primary, sources, 0xFF123456, " x 1", 0xFFFFFFFF);
	}

	@Test
	void itemRunsShareOneCenteredLineAndOnlyTheTallerRunSetsTheNextRow() throws Exception {
		double min = ClientConfigBounds.MIN_MARKER_SCALE.doubleValue(), max = ClientConfigBounds.MAX_MARKER_SCALE.doubleValue();
		assertItemLayout(min, max);
		assertItemLayout(max, min);
		assertItemLayout(1.375, 1.375);
		assertItemLayout(0.825, 1.625);
	}

	@ParameterizedTest
	@CsvSource({
		"attention, 0, true,  1,   64", "attention, 2, false, 256, 1",
		"loot,      0, false, 256,",    "loot,      2, true,  1,   64",
		"danger,    0, true,  256, 1",  "danger,    2, false, 1,"
	})
	void droppedModelFlanksOnlyTheTextAndLeavesOneOrdinaryPingAtTheProjection(@NotNull String type, int textures,
		boolean plate, int distance, @Nullable String count) throws Exception {
		@NotNull ClientConfig config = coloredHud();
		config.setMaxTargetInfoLines(0);
		config.setPingIconScale(BigDecimal.valueOf(1.5));
		config.setPingTargetTextScale(BigDecimal.valueOf(0.875));
		config.setPingExtraTextScale(BigDecimal.valueOf(1.625));
		config.setItemIconBackplateVisible(plate);
		@NotNull Component name = count == null ? TargetNameComposer.unknown() : Component.literal(LONG_NAME).withColor(0x123456);
		@NotNull MarkerView view = droppedItem(name, type);
		int idTint = MarkerView.fallbackPingColor("loot"), countTint = MarkerView.fallbackPingColor("danger");
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = count == null ? List.of() : List.of(
			new HudSource<>(new MarkerId(3), idTint, List.of(HudProperty.itemName("minecraft:stick"))),
			new HudSource<>(new MarkerId(2), countTint, List.of(HudProperty.itemCount(count, true))),
			new HudSource<>(view.getId(), view.getPingColor(), List.of(HudProperty.itemCount("19", false))));
		withCustomTextures(textures, () -> {
			@NotNull Hud plain = assertDoesNotThrow(() -> drawSources(config, view, DROPPED_ITEM, distance, sources, List.of(), new LabelFont()));
			@NotNull ItemStack stack = new ItemStack(Items.STICK, 19);
			assertDoesNotThrow(() -> setViewField(view, "itemStack", stack));
			@NotNull LabelFont font = new LabelFont();
			@NotNull Hud hud = assertDoesNotThrow(() -> drawSources(config, view, DROPPED_ITEM, distance, sources, List.of(), font));
			assertEquals(3, hud.backgrounds.size());
			assertEquals(name.getString(), hud.labels.get(1));
			assertEquals(1, Collections.frequency(font.measured, name.getString()));
			float factor = distance == 1 ? 1f : 0.5f;
			@NotNull Matrix4f first = hud.text.get(1);
			assertEquals(0.875f * factor, first.m00(), 0.0001f);
			float right = first.m30() + (count == null ? LabelFont.WIDTH : LabelFont.LONG_WIDTH) * first.m00();
			if (count == null) {
				assertEquals(List.of(0xFFFFFFFF, view.getPingColor(), 0xFFFFFFFF), hud.colors);
			} else {
				assertEquals(List.of(0xFFFFFFFF, idTint, countTint, 0xFFFFFFFF), hud.colors);
				assertEquals(" x " + count, hud.labels.get(2));
				assertEquals(1, Collections.frequency(font.measured, " x " + count));
				@NotNull Matrix4f suffix = hud.text.get(2);
				assertEquals(right, suffix.m30(), 0.001f);
				assertEquals(1.625f * factor, suffix.m00(), 0.0001f);
				assertSame(hud.background(1), hud.background(2));
				right += LabelFont.COUNT_WIDTH * suffix.m00();
			}
			assertEquals(hud.anchorX, (first.m30() + right) / 2f, 0.001f);
			for (@NotNull Matrix4f run : hud.text.subList(1, hud.text.size() - 1)) {
				assertEquals(hud.background(1).bottom(), run.m31() + hud.lineHeight * run.m11(), 0.001f);
			}
			hud.assertPing(view, textures != 0);
			assertEquals(plain.icon, hud.icon, "same Ping geometry and scale as without an item");
			// Measure the ordinary unit-scale body, not the rim with its physical-pixel minimum.
			@NotNull Hud unit = assertDoesNotThrow(() -> paintHud(scales(1, 1, 1, 1, 1), false, 1, 120, List.of(), List.of()));
			float expectedSize = unit.icon.getLast().height() * 1.5f * factor;
			@NotNull Quad body = hud.icon.getLast();
			assertEquals(expectedSize, body.height(), 0.001f);
			assertEquals(expectedSize, body.extent(1, 0) + body.extent(-1, 0), 0.001);
			hud.assertInline(stack, plate, 1.5f, factor);
			assertEquals(plain.text, hud.text, "moving the model cannot displace any text");
			assertEquals(plain.background(1), hud.background(1), "no extra text backing under the item");
			assertEquals(1, hud.graphics.flushCount());
		});
	}

	@ParameterizedTest
	@CsvSource({"1.5, 2, 1, true, true, 1", "20, 0.1, 1.5, false, true, 256",
		"0.1, 1, 20, true, true, 256", "2, 1, 20, false, false, 1"})
	void onlyTheInlineOverhangMovesPropertiesAndTrackingTogether(float icon, float target, float extra,
		boolean plate, boolean count, int distance) throws Exception {
		@NotNull ClientConfig config = scales(icon, target, 1, extra, 0.75);
		config.setItemIconBackplateVisible(plate);
		config.setMaxTargetInfoLines(3);
		@NotNull MarkerView view = droppedItem(Component.literal("Target"));
		@NotNull HudProperty state = new HudProperty(null, "State", false, false);
		@NotNull @Unmodifiable List<@NotNull HudProperty> rows = count ? List.of(HudProperty.itemCount("64", false), state) : List.of(state);
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(new HudSource<>(view.getId(), view.getPingColor(), rows));
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> tracking = itemTracking(view);
		@NotNull Hud plain = drawSources(config, view, DROPPED_ITEM, distance, sources, tracking, new LabelFont());
		@NotNull ItemStack stack = new ItemStack(Items.STICK);
		setViewField(view, "itemStack", stack);
		@NotNull Hud full = drawSources(config, view, DROPPED_ITEM, distance, sources, tracking, new LabelFont());
		int property = count ? 3 : 2;
		assertEquals(List.of("State", "Author", "Stone", "Iron"), full.labels.subList(property, full.labels.size()));
		float itemTop = full.assertInline(stack, plate, icon, distance == 1 ? 1f : 0.5f);
		assertEquals(plain.text.subList(0, property), full.text.subList(0, property));
		assertEquals(plain.text.get(property + 1), full.text.get(property + 1), "author stays below the Ping");
		assertEquals(plain.background(1), full.background(1));
		// The gap above the union of text and item is the original text-to-property gap.
		float gap = plain.background(1).top() - plain.background(property).bottom();
		float top = Math.min(full.background(1).top(), itemTop);
		assertTrue(gap >= -0.001f);
		assertEquals(gap, top - full.background(property).bottom(), 0.001f);
		float step = plain.text.get(property + 2).m31() - plain.text.get(property + 3).m31();
		assertEquals(step, full.text.get(property).m31() - full.text.get(property + 2).m31(), 0.001f);
		assertEquals(step, full.text.get(property + 2).m31() - full.text.get(property + 3).m31(), 0.001f);
		@NotNull Hud direct = drawSources(config, view, DROPPED_ITEM, distance, count ? List.of(new HudSource<>(view.getId(),
			view.getPingColor(), List.of(rows.getFirst()))) : List.of(), tracking, new LabelFont());
		assertEquals(full.text.get(property), direct.text.get(property + 1), "tracking takes the first free slot above the item");
	}

	private static @NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> itemTracking(@NotNull MarkerView view) {
		return List.of(new HudSource<>(view.getId(), view.getPingColor(), List.of(
			new Line("Stone", null, null, null, null, false), new Line("Iron", null, null, null, null, false))));
	}

	@Test
	void trackingWithoutAnOrdinaryPassUsesItsOwnProjectionAndOnlyAMatchedDrop() throws Exception {
		@NotNull ClientConfig config = scales(1.5, 2, 1.5, 1, 1.5);
		@NotNull MarkerView view = droppedItem(Component.literal("Target"));
		setViewField(view, "itemStack", new ItemStack(Items.STICK));
		float ordinary = paintHud(config, true, 1, List.of()).text.get(3).m31();
		@NotNull Target other = new Target.LocationTarget(DIMENSION, 0, 0, 0);
		for (@NotNull MarkerLines lines : List.of(
			new MarkerLines(view.getId(), other, 200, 120, 1, true, itemTracking(view)),
			new MarkerLines(view.getId(), DROPPED_ITEM, 401, 120, 1, true, itemTracking(view)),
			new MarkerLines(view.getId(), DROPPED_ITEM, 400, 120, 1, true, itemTracking(view)))) {
			setViewField(view, "screenPos", new ScreenPos(lines.x() == 400 ? 401 : 400, 120, 1));
			@NotNull MarkerHudFrame hud = new MarkerHudFrame(List.of(view), List.of(lines), config);
			@NotNull LabelFont font = new LabelFont();
			@NotNull RecordingGraphics graphics = new RecordingGraphics();
			InventoryTrackingRenderer.draw(graphics, hud, new MarkerHudLayout(config, font), 1, graphics::mesh, graphics);
			assertEquals(List.of("Stone", "Iron"), font.labels);
			// Equal projected slots. Only the matched on-screen 27-unit plate exceeds the 22-unit text by five.
			assertEquals(lines.x() == 400 ? ordinary - 5 : ordinary, font.text.getFirst().m31(), 0.001f);
		}
	}

	@Test
	void unavailableInlineItemsLeaveNeitherAPlateNorSpaceAboveTheName() throws Exception {
		@NotNull ClientConfig config = scales(3, 1, 1, 1.5, 1);
		@NotNull MarkerView view = droppedItem(Component.literal("Target"));
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(new HudSource<>(view.getId(),
			view.getPingColor(), List.of(HudProperty.itemCount("1", false), new HudProperty(null, "State", false, false))));
		@NotNull Hud missing = paintItemLine(config, view, sources, itemTracking(view), " x 1");
		missing.assertPing(view, false);
		assertTrue(missing.graphics.painterCalls.isEmpty());
		for (boolean enabled : List.of(false, true)) {
			config.setItemIconVisible(enabled);
			setViewField(view, "itemStack", enabled ? ItemStack.EMPTY : new ItemStack(Items.STICK));
			@NotNull Hud hud = paintItemLine(config, view, sources, itemTracking(view), " x 1");
			assertTrue(hud.graphics.painterCalls.isEmpty());
			assertEquals(missing.icon, hud.icon, "even an empty stack must leave the projected Ping");
			assertEquals(missing.text, hud.text, "no reserved width or lift in either pass");
			assertEquals(missing.backgrounds, hud.backgrounds);
		}
	}

	@ParameterizedTest
	@EnumSource(DirectionIndicatorPosition.class)
	void onlyTheFullViewportSwitchesTheDroppedModelBetweenNameAndProjection(@NotNull DirectionIndicatorPosition mode) throws Exception {
		@NotNull ClientConfig config = scales(1, 1, 1, 1, 1);
		config.setDirectionIndicatorPosition(mode);
		@NotNull MarkerView view = droppedItem(Component.literal("Target"));
		@NotNull ItemStack stack = new ItemStack(Items.STICK);
		setViewField(view, "itemStack", stack);
		// Reuse the view across exits and returns. Even a quarter-unit excursion leaves most of the body visible.
		for (@NotNull ScreenPos edge : List.of(new ScreenPos(0, 120, 1), new ScreenPos(400, 120, 1),
			new ScreenPos(200, 0, 1), new ScreenPos(200, 240, 1))) {
			@NotNull ScreenPos outside = new ScreenPos(edge.x + Math.signum(edge.x - 200) * 0.25f,
				edge.y + Math.signum(edge.y - 120) * 0.25f, 1);
			for (@NotNull ScreenPos point : List.of(outside, edge)) {
				setViewField(view, "screenPos", point);
				@NotNull Hud hud = drawSources(config, view, DROPPED_ITEM, 1, List.of(), List.of(), new LabelFont());
				@NotNull RecordingGraphics graphics = hud.graphics;
				boolean pointer = point == outside && mode != DirectionIndicatorPosition.OFF;
				assertEquals(pointer ? 1 : 0, graphics.lanes("arrow").size());
				assertEquals(pointer && mode == DirectionIndicatorPosition.CROSSHAIR, graphics.events.contains("item:child"));
				assertEquals("parent", graphics.clips.getFirst());
				if (point == edge) {
					hud.assertPing(view, false);
					hud.assertInline(stack, true, 1, 1);
				} else {
					assertTrue(hud.icon.isEmpty(), "no ordinary diamond outside the viewport");
					assertEquals(pointer ? 2 : 1, graphics.painterCalls.size());
					assertEquals(point.x, graphics.painterCalls.getLast().x(), 0.001f);
					assertEquals(point.y, graphics.painterCalls.getLast().y(), 0.001f);
					if (pointer) {
						@NotNull PainterCall companion = graphics.painterCalls.getFirst();
						assertTrue(companion.x() > 0 && companion.x() < 400 && companion.y() > 0 && companion.y() < 240);
						assertEquals(List.of(companion.z()), graphics.onlyLane("arrow", view.getPingColor()).quadDepths());
					}
				}
			}
		}
	}

	private static void assertItemLayout(double targetScale, double extraScale) throws ReflectiveOperationException {
		@NotNull ClientConfig config = scales(1, targetScale, 1, extraScale, 1);
		config.setMaxTargetInfoLines(3);
		@NotNull MarkerView primary = droppedItem(Component.literal("Target"));
		@NotNull MarkerId id = primary.getId();
		int color = primary.getPingColor();
		@NotNull HudProperty property = new HudProperty(null, "State", false, false);
		@NotNull HudProperty amount = HudProperty.itemCount("64", false);
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> tracking = itemTracking(primary);
		@NotNull Hud plain = paintItemLine(config, primary, List.of(new HudSource<>(id, color, List.of(property))), tracking, null);
		@NotNull Hud split = paintItemLine(config, primary, List.of(new HudSource<>(id, color, List.of(amount, property))), tracking, " x 64");
		@NotNull Hud direct = paintItemLine(config, primary, List.of(new HudSource<>(id, color, List.of(amount))), tracking, " x 64");
		assertEquals(List.of("Target", "State", "Author", "Stone", "Iron"), plain.labels.subList(1, plain.labels.size()));
		assertEquals(List.of("Target", " x 64", "State", "Author", "Stone", "Iron"), split.labels.subList(1, split.labels.size()));
		assertEquals(List.of("Target", " x 64", "Author", "Stone", "Iron"), direct.labels.subList(1, direct.labels.size()));

		// Measure the two native glyph boxes, not the layout's origin or padding calculations.
		@NotNull Matrix4f name = split.text.get(1), count = split.text.get(2);
		float attenuation = split.text.getFirst().m11(); // distance multiplier is one
		assertEquals(targetScale, name.m11() / attenuation, 0.0001);
		assertEquals(extraScale, count.m11() / attenuation, 0.0001);
		assertEquals(name.m11(), name.m00(), 0.0001f);
		assertEquals(count.m11(), count.m00(), 0.0001f);
		float right = count.m30() + LabelFont.COUNT_WIDTH * count.m00();
		assertEquals(name.m30() + LabelFont.WIDTH * name.m00(), count.m30(), 0.001f, "no gap or overlap before the leading space");
		assertEquals(split.anchorX - name.m30(), right - split.anchorX, 0.001f, "center the complete advance, not the name alone");
		@NotNull Quad backing = split.background(1);
		assertEquals(split.anchorX, backing.centerX(), 0.001f);
		assertTrue(backing.containsPoint(name.m30(), name.m31()) && backing.containsPoint(right, count.m31()));
		assertEquals(plain.background(1).bottom(), backing.bottom(), 0.001f, "the name line stays anchored above distance");
		for (@NotNull Matrix4f run : List.of(name, count)) {
			assertEquals(backing.bottom(), run.m31() + split.lineHeight * run.m11(), 0.001f);
		}

		float stride = split.text.get(5).m31() - split.text.get(6).m31();
		float first = split.text.get(3).m31();
		assertEquals(stride, first - split.text.get(5).m31(), 0.001f, "tracking immediately follows State");
		assertEquals(first, direct.text.get(4).m31(), 0.001f, "without State, tracking takes its slot");
		if (extraScale > targetScale) {
			assertEquals(split.background(3).height(), backing.height(), 0.001f);
			assertEquals(stride, count.m31() - first, 0.001f, "count and subsequent rows have the same scale");
			assertTrue(plain.text.get(2).m31() > first, "no space reserved for a missing count");
		} else {
			assertEquals(plain.background(1).height(), backing.height(), 0.001f);
			assertEquals(plain.text.get(2).m31(), first, 0.001f, "a shorter count cannot push rows away");
		}
		@NotNull Quad below = split.background(0);
		for (int row : List.of(1, 3, 5, 6)) {
			@NotNull Quad above = split.background(row);
			assertTrue(above.bottom() <= below.top() + 0.001f, "overlap at " + split.labels.get(row));
			below = above;
		}
	}

	@Test
	void repeatedPlainProviderTextIsContentWithoutClaimingAnAddress() throws Exception {
		@NotNull ClientConfig config = coloredHud();
		@NotNull MarkerView primary = marker(1, DIMENSION, new ScreenPos(200, 120, 1));
		@NotNull HudProperty custom = new HudProperty(null, "Same text", false, false);
		int other = MarkerView.fallbackPingColor("danger"), white = 0xFFFFFFFF;
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(
			new HudSource<>(new MarkerId(2), other, List.of(custom, custom)),
			new HudSource<>(primary.getId(), primary.getPingColor(), List.of(custom)));
		config.setMaxTargetInfoLines(0);
		assertEquals(List.of(white, white, white), paintSources(config, primary, sources, List.of()).colors);
		config.setMaxTargetInfoLines(3);
		@NotNull Hud visible = paintSources(config, primary, sources, List.of());
		assertEquals(List.of("Same text", "Same text", "Same text"), visible.labels.subList(2, 5));
		assertEquals(List.of(white, white, other, other, primary.getPingColor(), white), visible.colors);
	}

	private static @NotNull ClientConfig coloredHud() {
		@NotNull ClientConfig config = scales(1, 1, 1, 1, 1);
		config.setMarkerNameColorEnabled(true);
		config.setPreserveColoredTargetNames(false);
		config.setMarkerContentColorEnabled(true);
		return config;
	}

	@Test
	void preLimitContentMatchesThePreparedWinnerByIdTargetAndDimensionNotListIndex() throws Exception {
		var config = scales(1, 1, 1, 1, 1);
		config.setMaxTargetInfoLines(0);
		var point = new ScreenPos(200, 120, 1);
		var otherId = marker(1, DIMENSION, point);
		var matched = marker(2, DIMENSION, point);
		var otherTarget = marker(3, DIMENSION, point);
		var otherDimension = marker(4, DIMENSION, point);
		@NotNull MarkerHudFrame hud = new MarkerHudFrame(List.of(otherId, matched, otherTarget, otherDimension), List.of(
			tracking(matched, new Target.LocationTarget(DIMENSION, 0, 0, 0)),
			tracking(otherTarget, new Target.LocationTarget(DIMENSION, 1, 0, 0)),
			tracking(otherDimension, new Target.LocationTarget("minecraft:the_nether", 0, 0, 0))), config);
		assertTrue(hud.hasContent(matched));
		assertFalse(hud.hasContent(otherId));
		assertFalse(hud.hasContent(otherTarget));
		assertFalse(hud.hasContent(otherDimension));
		assertFalse(hud.hasTrackingRows());
		assertFalse(new MarkerHudFrame(hud.views, List.of(), config).hasContent(matched), "no state written back to the view");

		config.setMaxTargetInfoLines(1);
		@NotNull HudProperty neutral = new HudProperty(PresentationPropertyRef.root("minecraft:basic", "minecraft:entity.health"),
			"Health", false, true);
		@NotNull Map<@NotNull MarkerId, @NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> sources = new HashMap<>();
		for (@NotNull MarkerView view : hud.views) {
			sources.put(view.getId(), List.of(new HudSource<>(view.getId(), view.getPingColor(), List.of(neutral))));
		}
		@NotNull MarkerHudFrame limited = new MarkerHudFrame(hud.views, hud.tracking, config, Map.copyOf(sources));
		assertTrue(limited.hasContent(matched), "tracking is active even behind the last allocated neutral row");
		assertFalse(limited.hasContent(otherTarget));
		assertFalse(limited.hasContent(otherDimension));
		assertTrue(limited.hasTrackingRows());
		assertEquals(1, limited.firstTrackingRow(hud.tracking.getFirst()));
		assertTrue(limited.trackingRows(hud.tracking.getFirst()).isEmpty());
		for (@NotNull MarkerLines fallback : hud.tracking.subList(1, hud.tracking.size())) {
			assertEquals(0, limited.firstTrackingRow(fallback));
			assertEquals(fallback.id(), limited.trackingRows(fallback).getFirst().sourceId(),
				"an unrelated ordinary view must not spend the independent fallback's budget");
		}
	}

	private static @NotNull MarkerLines tracking(@NotNull MarkerView view, @NotNull Target target) {
		return new MarkerLines(view.getId(), target, 200, 120, 1, false, List.of(new HudSource<>(view.getId(), view.getPingColor(),
			List.of(new Line("Stone", 1L, null, null, null, false)))));
	}

	@ParameterizedTest
	@CsvSource({"' x 64', false, true, true", "Target, false, true, true", "Target, true, false, true",
		"' x 64', true, true, true", "Target, true, true, false"})
	void failedItemMeasurementLeavesNoPartialNameOrOrphanBackingAndKeepsOtherRowsInPlace(@NotNull String failedPart,
		boolean item, boolean plate, boolean count) throws Exception {
		@NotNull ClientConfig config = scales(item && plate ? 2 : 1, 0.75, 1, 1.5, 1);
		config.setItemIconBackplateVisible(plate);
		@NotNull MarkerView primary = droppedItem(Component.literal("Target"));
		if (item) setViewField(primary, "itemStack", new ItemStack(Items.STICK));
		@NotNull HudProperty state = new HudProperty(null, "State", false, false);
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources = List.of(new HudSource<>(primary.getId(),
			primary.getPingColor(), count ? List.of(HudProperty.itemCount("64", false), state) : List.of(state)));
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> tracking = itemTracking(primary);
		@NotNull Hud control = paintItemLine(config, primary, sources, tracking, count ? " x 64" : null);
		@NotNull LabelFont font = new LabelFont();
		font.failWidth = failedPart;
		try (@NotNull DiagnosticLogCapture ignored = new DiagnosticLogCapture()) {
			@NotNull Hud failed = drawSources(config, primary, DROPPED_ITEM, 4, sources, tracking, font);
			assertEquals(List.of(control.labels.getFirst(), "State", "Author", "Stone", "Iron"), failed.labels);
			assertEquals(5, failed.backgrounds.size(), "only distance, property, author and tracking have backings");
			assertEquals(control.text.getFirst(), failed.text.getFirst());
			assertEquals(control.text.subList(count ? 3 : 2, control.text.size()), failed.text.subList(1, failed.text.size()));
			assertEquals(item ? 1 : 0, failed.graphics.painterCalls.size());
			if (item) {
				@NotNull PainterCall call = failed.graphics.painterCalls.getFirst();
				assertEquals(failed.anchorX, call.x(), 0.001f);
				assertEquals(control.background(1).bottom() - (plate ? 9 : 8) * call.scale(), call.y(), 0.001f);
			}
			failed.assertPing(primary, false);
		}
	}

	@Test
	void propertyMeasurementFailureLeavesItsSlotBlankAndDoesNotAdmitMoreTracking() throws Exception {
		var config = scales(1, 1, 1, 1, 1);
		config.setMaxTargetInfoLines(3);
		config.setMarkerContentColorEnabled(false);
		@Unmodifiable List<String> properties = List.of("First", "Second");
		@Unmodifiable List<InventoryTrackingRenderer.Line> lines = List.of(
			new InventoryTrackingRenderer.Line("Stone", null, null, null, null, false),
			new InventoryTrackingRenderer.Line("Overflow", null, null, null, null, false));
		var control = paintHud(config, false, 1, 120, properties, lines);
		var font = new LabelFont();
		font.failWidth = "First";
		try (var logs = new DiagnosticLogCapture()) {
			var failed = paintHud(config, false, 1, 120, properties, lines, font);
			assertEquals(1, logs.operation("site=marker-hud/layout").size());
			assertEquals(List.of("Second", "Author", "Stone"), failed.labels.subList(2, failed.labels.size()));
			assertEquals(control.text.get(3), failed.text.get(2));
			assertEquals(control.text.getLast(), failed.text.getLast());
		}
	}

	@Test
	void tinyBackplateKeepsTheDistanceBackingAtItsEdgeWithoutADiamondPixelRim() throws Exception {
		var hud = paintHud(scales(0.1, 0.1, 0.1, 0.1, 0.1), true, 128, 120, List.of("Health", "Max health", "State"));
		@NotNull Quad plate = hud.plates.getFirst();
		assertEquals(120f, plate.centerY(), 0.0001f);
		assertEquals(0.05f, hud.itemScale, 0.0001f);
		assertEquals(plate.top(), hud.background(0).bottom(), 0.0001f, "only the painted slot separates the rows");
		hud.assertTrackingContinuation();
	}

	@Test
	void oversizedDiamondKeepsTheSmallerLabelsGapInsteadOfExpandingAnEmptySlot() throws Exception {
		@Unmodifiable List<String> properties = List.of("Health", "Max health", "State");
		// The control's diamond has a full pixel of local stroke, with no physical-pixel expansion.
		var control = paintHud(scales(2, 2, 2, 2, 2), false, 128, 80, properties);
		var large = paintHud(scales(20, 1, 1, 1, 1), false, 128, 80, properties);
		assertEquals(10 * control.iconHeight(), large.iconHeight(), 0.001f);
		assertTrue(large.background(0).top() > 0, "the distance row still fits above the painted diamond");
		assertEquals(0.5 * (control.iconTop() - control.background(0).bottom()),
			large.iconTop() - large.background(0).bottom(), 0.001f, "the upper gap follows the smaller distance row");
		assertEquals(0.5 * (control.background(5).top() - control.iconBottom()),
			large.background(5).top() - large.iconBottom(), 0.001f, "the lower gap follows the smaller author row");
		large.assertTrackingContinuation();
	}

	@Test
	void bareModelAndReplacementTextureFreeOnlyTheirOwnUnusedSlotSpace() throws Exception {
		@Unmodifiable List<String> properties = List.of("Health", "Max health", "State");
		var config = scales(20, 1, 1, 1, 1);
		var plated = paintHud(config, true, 128, properties);
		config.setItemIconBackplateVisible(false);
		var bare = paintHud(config, true, 128, properties);
		assertTrue(bare.plates.isEmpty(), "no backplate mesh");
		assertEquals(plated.itemScale, bare.itemScale);
		assertTrue(plated.background(0).bottom() < bare.background(0).bottom());
		assertTrue(bare.background(0).bottom() <= 120f - 8f * bare.itemScale, "clear the native 16-unit item");
		plated.assertTrackingContinuation();
		bare.assertTrackingContinuation();
		withCustomTextures(2, () -> {
			var texture = assertDoesNotThrow(() -> paintHud(config, false, 128, properties));
			assertEquals(1, texture.icon.size());
			assertTrue(bare.background(0).bottom() < texture.background(0).bottom());
			assertTrue(texture.background(0).bottom() <= texture.iconTop());
			texture.assertTrackingContinuation();
		});
	}

	@Test
	void distinctScalesReachTheNativeIconEachLabelAndThePortraitOfItsOwnRow() throws Exception {
		var config = scales(1.25, 2.5, 3, 0.75, 4);
		var verbose = paintHud(config, true, 1, List.of("Health"));
		var distant = paintHud(config, true, 256, List.of("Health"));
		assertEquals(1.25f, verbose.itemScale);
		assertEquals(0.625f, distant.itemScale);
		assertEquals(List.of(3f, 2.5f, 0.75f, 4f, 0.75f, 0.75f), verbose.scales());
		assertEquals(List.of(1.5f, 1.25f, 0.375f, 2f, 0.375f, 0.375f), distant.scales());
		verbose.assertPortraitInRow(3);
		config.setPlayerInfoMode(PlayerInfoMode.COMPACT);
		var compact = paintHud(config, true, 1, List.of("Health"));
		assertEquals(List.of(3f, 2.5f, 0.75f, 0.75f, 0.75f), compact.scales());
		compact.assertPortraitInRow(0);
		assertEquals(verbose.text.get(1), compact.text.get(1), "changing portrait mode cannot move the target");
	}

	@Test
	void changingOnlyTheIconScaleResizesTheDiamondWithoutRescalingOrDecenteringText() throws Exception {
		var config = scales(2, 1.25, 3, 0.75, 4);
		var small = paintHud(config, false, 4, List.of("Health"));
		config.setPingIconScale(BigDecimal.valueOf(4));
		var large = paintHud(config, false, 4, List.of("Health"));
		assertEquals(small.scales(), large.scales());
		assertTrue(large.scales().getFirst() < 3f && large.scales().getFirst() > 1.5f, "intermediate attenuation");
		assertEquals(2 * small.iconHeight(), large.iconHeight(), 0.001f);
		assertTrue(large.text.getFirst().m31() < small.text.getFirst().m31(), "distance moves up with the larger icon");
		for (var hud : List.of(small, large)) {
			for (int row : List.of(0, 1, 2, 4, 5)) {
				var pose = hud.text.get(row);
				assertEquals(200f, pose.m30() + LabelFont.WIDTH * pose.m00() * 0.5f, 0.001f);
			}
		}
	}

	@Test
	void opposingScaleExtremesKeepBackgroundsAwayFromEachOtherTheBackplateAndThePixelRim() throws Exception {
		for (var config : List.of(scales(20, 20, 0.1, 0.1, 0.1), scales(0.1, 0.1, 20, 20, 20),
			scales(0.1, 20, 0.1, 20, 0.1))) {
			for (boolean item : List.of(false, true)) {
				var hud = paintHud(config, item, 128, List.of("Health", "Max health", "State"));
				@NotNull @Unmodifiable List<@NotNull Quad> footprint = item ? hud.plates : hud.icon;
				assertEquals(item ? 1 : 5, footprint.size(), "a backplate or a diamond with all four rim strips");
				for (@NotNull Quad quad : footprint) {
					assertTrue(hud.background(0).bottom() <= quad.top() + 0.001f, "distance reaches the icon");
					assertTrue(hud.background(5).top() >= quad.bottom() - 0.001f, "author reaches the icon");
				}
				hud.assertPortraitInRow(5);
				int previous = 0;
				for (int row : List.of(1, 2, 3, 4, 6, 7)) {
					assertTrue(hud.background(row).bottom() <= hud.background(previous).top() + 0.001f,
						"overlapping backgrounds at row " + row);
					previous = row;
				}
			}
		}
	}

	@Test
	void bothPointerModesAttenuateOnlyTheCompanionAndKeepItsPlateClearOfTheArrow() throws Exception {
		for (var mode : List.of(DirectionIndicatorPosition.CROSSHAIR, DirectionIndicatorPosition.SCREEN_EDGE)) {
			var near = marker(1, DIMENSION, new ScreenPos(100, 120, -1));
			var far = marker(2, DIMENSION, new ScreenPos(100, 120, -1));
			setViewField(near, "itemStack", new ItemStack(Items.STICK));
			setViewField(far, "itemStack", new ItemStack(Items.STICK));
			setViewField(far, "distanceFactor", MarkerView.distanceFactor(256));
			var frame = frame(mode, true, true);
			float reference = 0f;
			for (float scale : List.of(1f, 2f)) {
				var scaled = new DirectionIndicatorRenderer.Frame(mode, frame.radius(), scale, true, true, frame.viewport(), frame.clip());
				var graphics = new RecordingGraphics();
				graphics.draw(List.of(far, near), scaled);
				assertEquals(List.of(scale * 0.5f, scale), graphics.painterCalls.stream().map(PainterCall::scale).toList());
				for (var call : graphics.painterCalls) {
					graphics.assertPlate(call, call.stack() == near.getItemStack() ? near : far);
					var arrow = graphics.lanes("arrow").stream().flatMap(s -> s.quads().stream())
						.filter(quad -> quad.z() == call.z()).findFirst().orElseThrow();
					if (reference == 0f) reference = arrow.height();
					assertTrue(reference > 0f);
					assertEquals(reference * scale, arrow.height(), 0.001f);
					var plate = graphics.submissions.get(call.priorMeshes() - 1).quads().getFirst();
					assertTrue(plate.extent(1, 0) <= -arrow.extent(-1, 0) || arrow.extent(1, 0) <= -plate.extent(-1, 0));
				}
			}
		}
	}

	@Test
	void separatedOrdinaryDiamondsAddGeometryButNoMeshesOrGuiFlushes() throws Exception {
		@Unmodifiable List<MarkerView> views = List.of(marker(1, DIMENSION, new ScreenPos(60, 80, 1)),
			marker(2, DIMENSION, new ScreenPos(200, 160, 1)), marker(3, DIMENSION, new ScreenPos(340, 80, 1)));
		var graphics = assertFlatGrowth(views, null);
		assertEquals(1, graphics.submissions.size());
		@Unmodifiable List<Quad> bodies = graphics.only("solid").quadsWithColor(views.getFirst().getPingColor());
		for (var view : views) {
			var pos = Objects.requireNonNull(view.getScreenPos());
			assertEquals(1, bodies.stream().filter(quad -> quad.containsPoint(pos.x, pos.y)).count(),
				"submission must retain each marker's projected pose");
		}
	}

	@Test
	void separatedScreenEdgePointersShareMeshesAndFlushesWithEachOtherAndOrdinaryDiamonds() throws Exception {
		// Behind-camera targets have no ordinary icon. The last, on-screen target has no pointer.
		@Unmodifiable List<MarkerView> views = List.of(marker(1, DIMENSION, new ScreenPos(100, 120, -1)),
			marker(2, DIMENSION, new ScreenPos(300, 120, -1)), marker(3, DIMENSION, new ScreenPos(200, 60, -1)),
			marker(4, DIMENSION, new ScreenPos(200, 180, -1)), marker(5, DIMENSION, new ScreenPos(200, 120, 1)));
		var graphics = assertFlatGrowth(views, edgeFrame());
		assertEquals(2, graphics.submissions.size());
		var arrows = graphics.onlyLane("arrow", views.getFirst().getPingColor());
		assertEquals(List.of(-64f, -48f, -32f, -16f), arrows.quadDepths().stream().sorted().toList());
		@Unmodifiable List<Quad> bodies = graphics.only("solid").quadsWithColor(views.getFirst().getPingColor());
		assertEquals(List.of(-64f, -48f, -32f, -16f, 0f), bodies.stream().map(Quad::z).sorted().toList());
	}

	private static RecordingGraphics assertFlatGrowth(@Unmodifiable List<MarkerView> views,
		@Nullable DirectionIndicatorRenderer.Frame frame) throws Exception {
		var one = new RecordingGraphics();
		var many = new RecordingGraphics();
		one.drawThroughMarkers(List.of(views.getFirst()), frame);
		many.drawThroughMarkers(views, frame);
		assertEquals(5, one.only("solid").quads().size());
		assertEquals(5 * views.size(), many.only("solid").quads().size(), "one body and four rim strips per icon");
		assertEquals(one.submissions.size(), many.submissions.size());
		assertEquals(one.flushCount(), many.flushCount());
		one.assertOrdinaryState(false);
		many.assertOrdinaryState(false);
		return many;
	}

	@Test
	void edgeTexturesKeepTheirTintsAndTheOrdinaryIconWinsItsEqualDepthArrowOverlap() throws Exception {
		var graphics = new RecordingGraphics(true);
		var right = marker(1, DIMENSION, new ScreenPos(401, 120, 1), "danger");
		var left = marker(2, DIMENSION, new ScreenPos(300, 120, -1));
		withCustomTextures(2, () -> graphics.drawThroughMarkers(List.of(right, left), edgeFrame()));

		assertEquals(List.of(-16f), graphics.onlyLane("arrow", right.getPingColor()).quadDepths());
		assertEquals(List.of(0f), graphics.onlyLane("arrow", left.getPingColor()).quadDepths());
		assertEquals(List.of(0f), graphics.onlyLane("icon", left.getPingColor()).quadDepths());
		assertEquals(List.of(-16f, -16f), graphics.lanes("icon").stream().filter(s -> s.tint() == right.getPingColor())
			.flatMap(s -> s.quadDepths().stream()).toList(), "both the companion and the ordinary icon keep the marker slot");
		// Just inside the right edge, the ordinary texture overlaps the arrow but not the inset companion.
		assertEquals(List.of("arrow", "icon"), graphics.submissions.stream()
			.filter(s -> s.quads().stream().anyMatch(q -> q.containsPoint(399, 120))).map(Submission::role).toList());
		assertTrue(graphics.submissions.stream().allMatch(s -> s.format() == DefaultVertexFormat.POSITION_TEX));
		graphics.assertOrdinaryState(true);
	}

	@Test
	void overlappingReplacementIconsKeepFullTintAndPainterOrderAcrossRepeatedColors() throws Exception {
		var graphics = new RecordingGraphics();
		var pos = new ScreenPos(160, 100, 1);
		@Unmodifiable List<MarkerView> views = List.of(marker(1, DIMENSION, pos), marker(2, DIMENSION, pos),
			marker(3, DIMENSION, pos), marker(4, DIMENSION, pos));
		// Catalog colors are opaque. Inject translucent ARGB at the ordinary painter boundary.
		@Unmodifiable List<Integer> tints = List.of(0x03112233, 0x80112233, 0x80CC8844, 0x03112233);
		withCustomTextures(2, () -> graphics.drawThroughMarkers(views, null, view -> tints.get(views.indexOf(view))));

		@Unmodifiable List<Submission> icons = graphics.lanes("icon");
		assertEquals(tints, icons.stream().map(Submission::tint).toList(), "regrouping by tint changes overlapping layers");
		assertEquals(List.of(-48f, -32f, -16f, 0f), icons.stream().flatMap(s -> s.quadDepths().stream()).toList());
		assertTrue(icons.stream().allMatch(s -> s.format() == DefaultVertexFormat.POSITION_TEX),
			"keep the native blit format for low-alpha resource-pack texels");
		graphics.assertOrdinaryState(false);
	}

	@Test
	void onscreenDiamondsDrainAroundTheNativeItemWithoutChangingTheirPaintOrDepth() throws Exception {
		var far = marker(1, DIMENSION, new ScreenPos(204, 120, 1));
		var itemMarker = marker(2, DIMENSION, new ScreenPos(210, 120, 1), "danger");
		var near = marker(3, DIMENSION, new ScreenPos(216, 120, 1));
		var stack = new ItemStack(Items.STICK);
		setViewField(itemMarker, "itemStack", stack);
		for (boolean plate : List.of(false, true)) {
			var graphics = new RecordingGraphics();
			graphics.drawThroughMarkers(List.of(far, itemMarker, near), frame(DirectionIndicatorPosition.CROSSHAIR, true, plate));

			assertEquals(plate ? 3 : 2, graphics.submissions.size());
			assertDiamond(graphics.submissions.getFirst(), far, -32f);
			assertEquals(List.of(new PainterCall(stack, 210f, 120f, -16f, 1f, plate ? 2 : 1)), graphics.painterCalls);
			if (plate) graphics.assertPlate(graphics.painterCalls.getFirst(), itemMarker);
			assertDiamond(graphics.submissions.getLast(), near, 0f);
			assertEquals(1, graphics.flushCount());
			graphics.assertOrdinaryState(false);
			assertTrue(graphics.pose().clear());
		}
	}

	private static void assertDiamond(Submission solid, MarkerView view, float depth) {
		var pos = Objects.requireNonNull(view.getScreenPos());
		assertSame(RenderType.gui(), solid.type());
		assertTrue(solid.depthWrite(), "a plate's no-write state must not leak to a diamond");
		assertEquals(5, solid.quads().size());
		assertTrue(solid.vertices().stream().allMatch(vertex -> vertex.z() == depth));
		@Unmodifiable List<Quad> bodies = solid.quadsWithColor(view.getPingColor());
		assertEquals(1, bodies.size());
		var body = bodies.getFirst();
		assertEquals(pos.x, body.centerX(), 0.001f);
		assertEquals(pos.y, body.centerY(), 0.001f);
		@Unmodifiable List<Quad> rims = solid.quadsWithColor(view.getPingColor() ^ 0x00FFFFFF);
		assertEquals(4, rims.size());
		// Project onto each diagonal normal: the nearest edge of a strip must touch, not cover, the body.
		for (int dx : List.of(-1, 1)) {
			for (int dy : List.of(-1, 1)) {
				var edge = body.extent(dx, dy);
				assertEquals(1, rims.stream().filter(rim -> Math.abs(edge + rim.extent(-dx, -dy)) < 0.001).count());
			}
		}
	}

	@Test
	void emptyAndEntirelyFilteredEdgeFramesDoNoGuiWork() throws Exception {
		var graphics = new RecordingGraphics();
		graphics.drawThroughMarkers(List.of(), edgeFrame());
		graphics.drawThroughMarkers(List.of(marker(1, DIMENSION, null),
			marker(2, "minecraft:the_nether", new ScreenPos(450, 120, 1))), edgeFrame());
		assertTrue(graphics.events.isEmpty(), "no meshes, depth changes, clips, or flushes without drawable views");
	}

	@Test
	void pointerLayoutFailureKeepsOrdinaryMarkersAndRetriesWithoutOpeningTheFailedClip() throws Exception {
		var graphics = new RecordingGraphics();
		var broken = marker(17, DIMENSION, new ScreenPos(450, 120, 1) {
			@Override public boolean isInBounds(Vec2 topLeft, Vec2 bottomRight) {
				throw new IllegalArgumentException("pointer-layout-sentinel");
			}
		});
		var inside = marker(18, DIMENSION, new ScreenPos(200, 120, 1));
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			graphics.draw(List.of(broken, inside), frame(400, 240));
			assertEquals(List.of(broken, inside), graphics.markers);
			assertEquals(0, graphics.flushCount());
			assertTrue(graphics.pose().clear());
			setViewField(broken, "screenPos", new ScreenPos(450, 120, 1));
			graphics.draw(List.of(broken, inside), frame(400, 240));
			assertEquals(1, graphics.only("arrow").quads().size());
			assertEquals(1, logs.operation("site=marker-hud/").size());
			var report = logs.operation("pointer-layout-sentinel").getFirst();
			assertEquals(org.apache.logging.log4j.Level.WARN, report.getLevel());
			assertTrue(report.getMessage().getFormattedMessage().contains("marker=17"));
		}
	}

	@Test
	void labelMeasurementIsLocalButNativeFontEmissionAbortsTheBatch() throws Exception {
		var graphics = new RecordingGraphics();
		var view = marker(19, DIMENSION, new ScreenPos(200, 120, 1));
		var measurement = new IllegalStateException("font-width-sentinel");
		var emission = new IllegalStateException("glyph-emission-sentinel");
		var font = new Font(id -> { throw new AssertionError("unexpected glyph lookup"); }, false) {
			private boolean failWidth = true;
			@Override public int width(FormattedText line) {
				if (!failWidth) return 10;
				failWidth = false;
				throw measurement;
			}
			@Override public int drawInBatch(FormattedCharSequence line, float x, float y, int color, boolean shadow,
				Matrix4f pose, MultiBufferSource buffers, DisplayMode mode, int background, int light) {
				throw emission;
			}
		};
		Runnable paint = () -> OverlayRenderer.draw(graphics, List.of(view), DIMENSION, null, (ctx, marker) -> {
			ctx.renderLabel(font, Component.literal("test"), 0, 1, null, 0xFFFFFFFF);
			ctx.renderDefaultPingIcon(marker.getPingColor());
		}, graphics::mesh, graphics);
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEBUG)) {
			paint.run();
			assertEquals(5, graphics.only("solid").quads().size(), "only the icon, no orphan label background");
			assertSame(emission, assertThrows(IllegalStateException.class, paint::run));
			assertEquals(1, graphics.submissions.size(), "failed text emission must not replay the pending background");
			assertTrue(graphics.pose().clear());
			assertEquals(2, logs.operation("site=marker-hud/").size());
			assertEquals(org.apache.logging.log4j.Level.WARN, logs.operation("font-width-sentinel").getFirst().getLevel());
			var event = logs.operation("glyph-emission-sentinel").getFirst();
			assertEquals(org.apache.logging.log4j.Level.ERROR, event.getLevel());
			assertTrue(event.getMessage().getFormattedMessage().contains("handling=marker"));
			assertTrue(event.getMessage().getFormattedMessage().contains("marker=19"));
		}
	}

	@Test
	void labelRunIndexingFailureBeforeMeshSubmissionDoesNotBlameTheMarker() throws Exception {
		var graphics = new RecordingGraphics();
		var view = marker(19, DIMENSION, new ScreenPos(200, 120, 1));
		var font = new LabelFont();
		var failure = new IllegalStateException("tile-viewport-sentinel");
		graphics.viewportFailure = failure;
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			var thrown = assertThrows(IllegalStateException.class, () -> OverlayRenderer.draw(graphics, List.of(view),
				DIMENSION, null, (ctx, marker) -> ctx.renderLabel(font, Component.literal("test"), 0, 1, null, 0xFFFFFFFF),
				graphics::mesh, graphics));
			assertSame(failure, thrown);
			assertEquals(1, font.text.size(), "font emission returned before the queue indexed the label background");
			assertTrue(graphics.submissions.isEmpty());
			assertEquals(0, graphics.flushCount());
			assertTrue(graphics.pose().clear());
			assertEquals(1, logs.operation("site=marker-hud/").size());
			var report = logs.operation("tile-viewport-sentinel").getFirst().getMessage().getFormattedMessage();
			assertTrue(report.contains("handling=batch-submit"));
			assertFalse(report.contains("marker=19"));
		}
	}

	@Test
	void failedClipCleanupIsSuppressedOnTheOriginalMeshFailureWithoutAnotherReport() throws Exception {
		var graphics = new RecordingGraphics();
		graphics.failure = Failure.MANAGED_POP;
		var behind = marker(73, DIMENSION, new ScreenPos(200, 50, -1));
		var failure = new IllegalStateException("mesh-primary-sentinel");
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			var thrown = assertThrows(IllegalStateException.class, () -> OverlayRenderer.draw(graphics, List.of(behind),
				DIMENSION, frame(400, 240), graphics::marker, (type, mesh, tint) -> { throw failure; }, graphics));
			assertSame(failure, thrown);
			assertEquals(1, thrown.getSuppressed().length);
			assertEquals(Failure.MANAGED_POP.name(), thrown.getSuppressed()[0].getMessage());
			graphics.assertDepth(false);
			assertTrue(graphics.pose().clear());
			assertEquals(1, logs.operation("site=marker-hud/").size());
			var report = logs.operation("handling=batch-submit").getFirst().getMessage().getFormattedMessage();
			assertTrue(report.contains("mesh-primary-sentinel"));
			assertTrue(report.contains(Failure.MANAGED_POP.name()));
		}
	}

	@Test
	void anEscapingPainterFailureIsReportedOnceAfterCleanupAndPropagatesUnwrapped() throws Exception {
		var graphics = new RecordingGraphics();
		var view = marker(72, DIMENSION, new ScreenPos(200, 120, 1));
		var failure = new IllegalStateException("private-draw-message");
		try (var logs = new DiagnosticLogCapture()) {
			var thrown = assertThrows(IllegalStateException.class, () -> OverlayRenderer.draw(graphics, List.of(view),
				DIMENSION, null, (ctx, marker) -> {
					ctx.renderDefaultPingIcon(marker.getPingColor());
					ctx.getMatrices().pushPose();
					throw failure;
				}, graphics::mesh, graphics));
			assertSame(failure, thrown);
			assertTrue(graphics.pose().clear());
			assertTrue(graphics.submissions.isEmpty(), "a pending diamond is discarded, not submitted from close");
			assertEquals(1, logs.operation("site=marker-hud/").size());
			var event = logs.operation("site=marker-hud/draw").getFirst();
			assertEquals(org.apache.logging.log4j.Level.ERROR, event.getLevel());
			var report = event.getMessage().getFormattedMessage();
			assertTrue(report.contains("handling=marker"));
			assertFalse(report.contains("private-draw-message"));
			assertFalse(report.contains(DIMENSION));
			assertFalse(report.contains("marker=72"));
		}
	}

	@Test
	void failedEdgeDrainOrNativeItemRestoresTheCallerAndNeverReplaysPendingMeshes() throws Exception {
		var pointer = marker(1, DIMENSION, new ScreenPos(100, 120, -1));
		var item = marker(2, DIMENSION, new ScreenPos(200, 120, 1));
		setViewField(item, "itemStack", new ItemStack(Items.STICK));
		var next = marker(3, DIMENSION, new ScreenPos(90, 60, 1), "danger");
		for (boolean failItem : List.of(false, true)) {
			var graphics = new RecordingGraphics(true);
			graphics.pose().pushPose();
			graphics.pose().translate(5, 10, 11);
			var caller = graphics.pose().last();
			var transform = new Matrix4f(caller.pose());
			graphics.failure = failItem ? Failure.NONE : Failure.MESH;
			graphics.failItemDraw = failItem;
			try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
				var error = assertThrows(IllegalStateException.class,
					() -> graphics.drawThroughMarkers(List.of(pointer, item, next), edgeFrame()));
				assertEquals(failItem ? "native item failure" : Failure.MESH.name(), error.getMessage());
				assertEquals(1, logs.operation("site=marker-hud/").size());
				var event = logs.operation("site=marker-hud/draw").getFirst();
				assertEquals(org.apache.logging.log4j.Level.ERROR, event.getLevel());
				var report = event.getMessage().getFormattedMessage();
				assertTrue(report.contains(failItem ? "handling=native-item" : "handling=batch-submit"));
				assertTrue(report.contains(error.getMessage()));
				assertEquals(failItem, report.contains("marker=2"), "an indirect drain cannot be attributed to the next item");
			}
			assertEquals(failItem ? 1 : 0, graphics.painterCalls.size(), "a failed drain must stop before native painting");
			assertEquals(failItem ? 2 : 1, graphics.events.stream()
				.filter(event -> event.startsWith("solid:") || event.startsWith("texture:")).count(), "no retry on close");
			graphics.assertOrdinaryState(true);
			assertSame(caller, graphics.pose().last());
			assertEquals(transform, caller.pose());
			graphics.pose().popPose();

			graphics.failure = Failure.NONE;
			graphics.failItemDraw = false;
			graphics.submissions.clear();
			graphics.drawThroughMarkers(List.of(next), edgeFrame());
			assertEquals(1, graphics.submissions.size());
			assertDiamond(graphics.only("solid"), next, 0f);
		}
	}

	@Test
	void inlinePainterFailureDrainsTheEarlierMarkerAndEscapesWithoutReplayingThePlate() throws Exception {
		@NotNull ClientConfig config = scales(1, 1, 1, 1, 1);
		@NotNull MarkerView item = droppedItem(Component.literal("Target"));
		setViewField(item, "itemStack", new ItemStack(Items.STICK));
		@NotNull MarkerView far = marker(2, DIMENSION, item.getScreenPos(), "danger");
		@NotNull MarkerHudFrame hud = new MarkerHudFrame(List.of(far, item), List.of(), config);
		@NotNull MarkerHudLayout layout = new MarkerHudLayout(config, new LabelFont());
		@NotNull RecordingGraphics graphics = new RecordingGraphics();
		graphics.failItemDraw = true;
		try (@NotNull DiagnosticLogCapture ignored = new DiagnosticLogCapture()) {
			@NotNull IllegalStateException error = assertThrows(IllegalStateException.class, () -> OverlayRenderer.draw(graphics,
				hud.views, DIMENSION, null, (@NotNull DrawContext ctx, @NotNull MarkerView view) ->
					PingLocationRenderer.draw(ctx, view, config, layout, hud), graphics::mesh, graphics, graphics::paintItem));
			assertEquals("native item failure", error.getMessage());
		}
		assertEquals(1, graphics.painterCalls.size());
		@NotNull PainterCall call = graphics.painterCalls.getFirst();
		graphics.assertPlate(call, item);
		assertEquals(call.priorMeshes(), graphics.submissions.size());
		assertEquals(1, graphics.lanes("solid").stream().mapToInt((@NotNull Submission s) -> s.quadsWithColor(far.getPingColor()).size()).sum());
		assertEquals(1, graphics.flushCount());
		graphics.assertOrdinaryState(false);
		assertTrue(graphics.pose().clear());
		assertTrue(call.x() < Objects.requireNonNull(item.getScreenPos()).x, "the failing painter must be the inline model");
	}

	@Test
	void exceptionalItemPainterRestoresParentClipAndUnwindsItsLeakedPoses() throws Exception {
		var graphics = new RecordingGraphics();
		graphics.failItemDraw = true;
		graphics.pose().pushPose();
		graphics.pose().translate(5, 10, 11);
		var callerPose = graphics.pose().last();
		var transform = new Matrix4f(callerPose.pose());
		var flat = marker(1, DIMENSION, new ScreenPos(450, 120, 1));
		var item = marker(2, DIMENSION, new ScreenPos(450, 120, 1));
		setViewField(item, "itemStack", new ItemStack(Items.STICK));
		var views = List.of(flat, item);

		var error = assertThrows(IllegalStateException.class, () -> graphics.draw(views, frame(400, 240)));
		assertEquals("native item failure", error.getMessage());
		assertEquals(List.of("read-depth-enable", "read-depth-function", "flush:parent", "push", "item:child",
			"flush:child", "pop", "restore-depth:parent"), graphics.events);
		assertEquals("parent", graphics.clips.getFirst());
		graphics.assertDepth(false);
		assertSame(callerPose, graphics.pose().last());
		assertEquals(transform, graphics.pose().last().pose());
		graphics.pose().popPose();
		assertTrue(graphics.pose().clear());
	}

	@Test
	void failedBackplateOrNativeBodyRestoresTheIncomingWriteMaskClipAndPose() throws Exception {
		var item = marker(1, DIMENSION, new ScreenPos(100, 120, -1));
		setViewField(item, "itemStack", new ItemStack(Items.STICK));
		for (var mode : List.of(DirectionIndicatorPosition.CROSSHAIR, DirectionIndicatorPosition.SCREEN_EDGE)) {
			for (boolean failPlate : List.of(false, true)) {
				var graphics = new RecordingGraphics();
				// Enter with the opposite mask to the one required by the failing operation.
				graphics.depthWrite = failPlate;
				graphics.failure = failPlate ? Failure.PLATE : Failure.NONE;
				graphics.failItemDraw = !failPlate;
				var root = graphics.pose().last();
				var error = assertThrows(IllegalStateException.class,
					() -> graphics.draw(List.of(item), frame(mode, true, true)));
				assertEquals(failPlate ? Failure.PLATE.name() : "native item failure", error.getMessage());
				assertEquals(failPlate ? 0 : 1, graphics.painterCalls.size());
				assertEquals(1, graphics.events.stream().filter(event -> event.startsWith("solid:")).count(), "no retry on close");
				assertEquals("parent", graphics.clips.getFirst());
				assertSame(root, graphics.pose().last());
				graphics.assertDepth(false, failPlate);
			}
		}
	}

	@Test
	void guiItemModelCancelsTheNativeDepthOffsetForFlatAndGui3dModels() throws Exception {
		for (boolean gui3d : List.of(false, true)) {
			var nativeItem = new ItemPoseProbe(gui3d);
			var graphics = new RecordingGraphics(nativeItem);
			var stack = new ItemStack(Items.STICK);
			graphics.pose().pushPose();
			graphics.pose().translate(12f, -4f, 0.25f);
			graphics.pose().scale(2f, 3f, 5f);
			var callerPose = graphics.pose().last();
			var transform = new Matrix4f(callerPose.pose());

			new DrawContext(graphics).renderGuiItemModel(stack);

			assertEquals(1, nativeItem.poses.size(), "gui3d=" + gui3d);
			// Vanilla's centered GUI model has a 16-unit basis, flipped Y and its own depth, but no net +150 lift.
			assertEquals(new Matrix4f(transform).scale(16f, -16f, 16f), nativeItem.poses.getFirst(), "gui3d=" + gui3d);
			assertSame(callerPose, graphics.pose().last());
			assertEquals(transform, graphics.pose().last().pose());
			graphics.pose().popPose();
			assertTrue(graphics.pose().clear());
		}
	}

	@Test
	void failedGuiItemModelRestoresItsCallerPoseWithoutOuterOverlayCleanup() throws Exception {
		for (boolean nested : List.of(false, true)) {
			var graphics = new RecordingGraphics();
			if (nested) graphics.pose().pushPose();
			graphics.pose().translate(5f, 10f, 11f);
			var callerPose = graphics.pose().last();
			var transform = new Matrix4f(callerPose.pose());

			var error = assertThrows(IllegalStateException.class,
				() -> new DrawContext(graphics).renderGuiItemModel(new ItemStack(Items.STICK)));

			assertEquals("native item failure", error.getMessage());
			assertSame(callerPose, graphics.pose().last());
			assertEquals(transform, graphics.pose().last().pose());
			if (nested) graphics.pose().popPose();
			assertTrue(graphics.pose().clear());
		}
	}

	@Test
	void failedEntrySubmissionOrManagedPopStillRestoresDepthAfterItemCleanup() throws Exception {
		var behind = marker(1, DIMENSION, new ScreenPos(200, 50, -1));
		for (var failure : List.of(Failure.ENTRY_FLUSH, Failure.MESH, Failure.EXIT_FLUSH, Failure.MANAGED_POP)) {
			var graphics = new RecordingGraphics();
			graphics.failure = failure;
			try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
				var error = assertThrows(IllegalStateException.class, () -> graphics.draw(List.of(behind), frame(400, 240)));
				assertEquals(failure.name(), error.getMessage());
				assertEquals(1, logs.operation("site=marker-hud/").size());
				var event = logs.operation("site=marker-hud/draw").getFirst();
				assertEquals(org.apache.logging.log4j.Level.ERROR, event.getLevel());
				var report = event.getMessage().getFormattedMessage();
				assertTrue(report.contains(switch (failure) {
					case ENTRY_FLUSH, MESH -> "handling=batch-submit";
					case EXIT_FLUSH, MANAGED_POP -> "handling=cleanup";
					default -> throw new AssertionError(failure);
				}), report);
				assertFalse(report.contains("marker=1"),
					"a batch boundary or cleanup failure never exposes the triggering marker: " + report);
				assertEquals(failure == Failure.MESH, report.contains("material="),
					"only an actual mesh submission names its material: " + report);
			}
			assertEquals("restore-depth:parent", graphics.events.getLast());
			if (failure == Failure.ENTRY_FLUSH) {
				assertEquals(List.of("read-depth-enable", "read-depth-function", "flush:parent", "restore-depth:parent"),
					graphics.events);
			} else {
				assertEquals("pop", graphics.events.get(graphics.events.size() - 2));
			}
			assertTrue(graphics.pose().clear());
			graphics.assertDepth(false);
		}
	}

	@Test
	void screenEdgeItemPointerEntryFlushFailureIsAttributedToTheBatchBoundary() throws Exception {
		var graphics = new RecordingGraphics();
		graphics.failure = Failure.ENTRY_FLUSH;
		var item = marker(2, DIMENSION, new ScreenPos(100, 120, -1));
		setViewField(item, "itemStack", new ItemStack(Items.STICK));
		try (var logs = new DiagnosticLogCapture(LoggingProfile.DEEP)) {
			var thrown = assertThrows(IllegalStateException.class, () -> graphics.draw(List.of(item), edgeFrame()));
			assertEquals(Failure.ENTRY_FLUSH.name(), thrown.getMessage());
			assertEquals(1, logs.operation("site=marker-hud/").size());
			var event = logs.operation("site=marker-hud/draw").getFirst();
			assertEquals(org.apache.logging.log4j.Level.ERROR, event.getLevel());
			var report = event.getMessage().getFormattedMessage();
			assertTrue(report.contains("handling=batch-submit"), report);
			assertFalse(report.contains("marker=2"), "the host boundary failure does not expose the item marker: " + report);
			assertFalse(report.contains("material="), "no private mesh was submitted before the host flush: " + report);
		}
		assertTrue(graphics.painterCalls.isEmpty(), "the host flush fails before native item painting");
		assertEquals(List.of("read-depth-enable", "read-depth-function", "flush:parent", "restore-depth:parent"),
			graphics.events);
		graphics.assertDepth(false);
		assertTrue(graphics.pose().clear());
	}

	private static ClientConfig scales(double icon, double target, double distance, double extra, double author) {
		var config = new ClientConfig();
		config.setPingIconScale(BigDecimal.valueOf(icon));
		config.setPingTargetTextScale(BigDecimal.valueOf(target));
		config.setPingDistanceTextScale(BigDecimal.valueOf(distance));
		config.setPingExtraTextScale(BigDecimal.valueOf(extra));
		config.setPingAuthorLabelScale(BigDecimal.valueOf(author));
		config.setMaxTargetInfoLines(5);
		config.setPlayerInfoMode(PlayerInfoMode.ALWAYS);
		config.setItemIconVisible(true);
		config.setItemIconBackplateVisible(true);
		return config;
	}

	private static Hud paintHud(ClientConfig config, boolean item, double distance, @Unmodifiable List<String> properties)
		throws ReflectiveOperationException {
		return paintHud(config, item, distance, 120, properties);
	}

	private static Hud paintHud(ClientConfig config, boolean item, double distance, float y, @Unmodifiable List<String> properties)
		throws ReflectiveOperationException {
		return paintHud(config, item, distance, y, properties, List.of(
			new InventoryTrackingRenderer.Line("Stone", 8L, null, null, null, false),
			new InventoryTrackingRenderer.Line(InventoryResourceKind.FLUID, "Water", 81L, null, null, null, false)));
	}

	private static Hud paintHud(ClientConfig config, boolean item, double distance, float y, @Unmodifiable List<String> properties,
		@Unmodifiable List<InventoryTrackingRenderer.Line> lines) throws ReflectiveOperationException {
		return paintHud(config, item, distance, y, properties, lines, new LabelFont());
	}

	private static @NotNull Hud paintHud(@NotNull ClientConfig config, boolean item, double distance, float y,
		@NotNull @Unmodifiable List<@NotNull String> properties, @NotNull @Unmodifiable List<@NotNull Line> lines,
		@NotNull LabelFont font) throws ReflectiveOperationException {
		@NotNull MarkerView view = marker(1, DIMENSION, new ScreenPos(200, y, 1));
		@NotNull @Unmodifiable List<@NotNull HudProperty> rows = properties.stream()
			.map((@NotNull String text) -> new HudProperty(null, text, false, false)).toList();
		return paintSources(config, view, item, distance,
			rows.isEmpty() ? List.of() : List.of(new HudSource<>(view.getId(), view.getPingColor(), rows)),
			lines.isEmpty() ? List.of() : List.of(new HudSource<>(view.getId(), view.getPingColor(), lines)), font);
	}

	private static @NotNull Hud paintSources(@NotNull ClientConfig config, @NotNull MarkerView view,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> properties,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> tracking) throws ReflectiveOperationException {
		return paintSources(config, view, false, 1, properties, tracking, new LabelFont());
	}

	private static @NotNull Hud paintSources(@NotNull ClientConfig config, @NotNull MarkerView view, boolean item, double distance,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> properties,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> sources, @NotNull LabelFont font) throws ReflectiveOperationException {
		setViewField(view, "targetName", Component.literal("Target"));
		if (item) setViewField(view, "itemStack", new ItemStack(Items.STICK));
		@NotNull Hud hud = drawSources(config, view, new Target.LocationTarget(DIMENSION, 0, 0, 0), distance, properties, sources, font);
		assertEquals(item ? 1 : 0, hud.graphics.painterCalls.size());
		if (item) assertTrue(hud.icon.isEmpty(), "a non-drop still uses the model instead of a Ping");
		assertEquals(font.text.size(), hud.backgrounds.size());
		return hud;
	}

	private static @NotNull Hud paintItemLine(@NotNull ClientConfig config, @NotNull MarkerView view,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> properties,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> tracking, @Nullable String expectedSuffix)
		throws ReflectiveOperationException {
		@NotNull Hud hud = drawSources(config, view, DROPPED_ITEM, 4, properties, tracking, new LabelFont());
		assertEquals(hud.text.size() - (expectedSuffix == null ? 0 : 1), hud.backgrounds.size());
		if (expectedSuffix != null) {
			assertEquals(expectedSuffix, hud.labels.get(2));
			assertSame(hud.background(1), hud.background(2), "the two runs share a single backing");
		}
		return hud;
	}

	private static @NotNull Hud drawSources(@NotNull ClientConfig config, @NotNull MarkerView view, @NotNull Target target,
		double distance, @NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> properties,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> sources, @NotNull LabelFont font) throws ReflectiveOperationException {
		@NotNull RecordingGraphics graphics = new RecordingGraphics();
		@NotNull MarkerHudLayout layout = new MarkerHudLayout(config, font);
		@NotNull ScreenPos point = Objects.requireNonNull(view.getScreenPos());
		float factor = MarkerView.distanceFactor(distance);
		setViewField(view, "distance", distance);
		setViewField(view, "distanceFactor", factor);
		setViewField(view, "playerInfo", new Author());
		@NotNull DirectionIndicatorPosition mode = config.getDirectionIndicatorPosition();
		@NotNull DirectionIndicatorRenderer.Frame frame = frame(mode, config.isItemIconVisible(), config.isItemIconBackplateVisible());
		@Nullable DirectionIndicatorRenderer.Frame indicator = mode == DirectionIndicatorPosition.OFF ? null
			: new DirectionIndicatorRenderer.Frame(mode, frame.radius(), layout.iconScale, frame.drawItemIcon(), frame.drawItemBackplate(),
				DirectionIndicatorGeometry.viewport(graphics.guiWidth(), graphics.guiHeight(), 16, 16, 16, 16), frame.clip(), 1.0);
		@NotNull MarkerLines tracking = new MarkerLines(view.getId(), target,
			point.x, point.y, factor, view.getItemStack() != null, sources);
		@NotNull MarkerHudFrame hud = new MarkerHudFrame(List.of(view), sources.isEmpty() ? List.of() : List.of(tracking),
			config, properties.isEmpty() ? Map.of() : Map.of(view.getId(), properties));
		OverlayRenderer.draw(graphics, hud.views, DIMENSION, indicator,
			(ctx, marker) -> PingLocationRenderer.draw(ctx, marker, config, layout, hud), graphics::mesh, graphics, graphics::paintItem);
		InventoryTrackingRenderer.draw(graphics, hud, layout, 1.0, graphics::mesh, graphics);
		assertTrue(graphics.pose().clear());
		graphics.assertDepth(false);
		var icon = new ArrayList<Quad>();
		@NotNull List<@NotNull Quad> plates = new ArrayList<>();
		var backgrounds = new ArrayList<Quad>();
		@NotNull List<@NotNull Quad> cursor = new ArrayList<>();
		for (var submission : graphics.lanes("solid")) {
			for (var quad : submission.quads()) {
				// In these single-marker fixtures backings straddle the anchor, unlike the four cursor edges.
				var a = quad.corners.get(0);
				var b = quad.corners.get(1);
				if (!submission.depthWrite()) plates.add(quad);
				else if (a.x != b.x && a.y != b.y) icon.add(quad);
				else if (quad.containsPoint(point.x, quad.centerY())) backgrounds.add(quad);
				else cursor.add(quad);
			}
		}
		for (@NotNull Submission submission : graphics.lanes("icon")) {
			assertEquals(view.getPingColor(), submission.tint());
			icon.addAll(submission.quads());
		}
		if (!cursor.isEmpty()) assertEquals(Animation.TYPING, Objects.requireNonNull(hud.easterEgg(view)).frame().animation(),
			"unexpected off-center solid fills outside a typing cue");
		assertEquals(config.isItemIconBackplateVisible() ? graphics.painterCalls.size() : 0, plates.size());
		for (@NotNull PainterCall call : graphics.painterCalls) {
			assertSame(view.getItemStack(), call.stack());
			if (config.isItemIconBackplateVisible()) graphics.assertPlate(call, view);
		}
		return new Hud(List.copyOf(font.text), List.copyOf(font.labels), List.copyOf(font.colors), List.copyOf(font.glyphColors),
			List.copyOf(backgrounds), List.copyOf(cursor), List.copyOf(icon),
			List.copyOf(plates), graphics.only("pingforit_hud_portrait").quads(), graphics,
			graphics.painterCalls.isEmpty() ? 0f : graphics.painterCalls.getFirst().scale(), font.lineHeight, point.x);
	}

	@NotNullByDefault
	private record Hud(@NotNull @Unmodifiable List<@NotNull Matrix4f> text, @NotNull @Unmodifiable List<@NotNull String> labels,
		@NotNull @Unmodifiable List<@NotNull Integer> colors,
		@NotNull @Unmodifiable List<@NotNull @Unmodifiable List<@NotNull Integer>> glyphColors,
		@NotNull @Unmodifiable List<@NotNull Quad> backgrounds, @NotNull @Unmodifiable List<@NotNull Quad> cursor,
		@NotNull @Unmodifiable List<@NotNull Quad> icon, @NotNull @Unmodifiable List<@NotNull Quad> plates,
		@NotNull @Unmodifiable List<@NotNull Quad> portrait, @NotNull RecordingGraphics graphics,
		float itemScale, int lineHeight, float anchorX) {
		@Unmodifiable List<Float> scales() { return text.stream().map(Matrix4f::m11).toList(); }

		void assertPing(@NotNull MarkerView view, boolean texture) {
			assertEquals(texture ? 1 : 5, icon.size(), "one replacement texture or one diamond with four rim strips");
			@NotNull ScreenPos point = Objects.requireNonNull(view.getScreenPos());
			@NotNull Quad body = icon.getLast();
			assertEquals(point.x, body.centerX(), 0.001f);
			assertEquals(point.y, body.centerY(), 0.001f);
			if (texture) {
				assertEquals(view.getPingColor(), graphics.only("icon").tint());
			} else {
				assertEquals(view.getPingColor(), body.corners.getFirst().argb());
				for (@NotNull Quad rim : icon.subList(0, 4)) {
					assertEquals(0xFFFFFF, (Objects.requireNonNull(rim.corners.getFirst().argb()) ^ view.getPingColor()) & 0xFFFFFF);
				}
			}
		}

		/** Return the top of the painted slot, including the plate only when it is visible. */
		float assertInline(@NotNull ItemStack stack, boolean plate, float scale, float factor) {
			assertEquals(1, graphics.painterCalls.size());
			@NotNull PainterCall item = graphics.painterCalls.getFirst();
			assertSame(stack, item.stack());
			assertEquals(scale * factor, item.scale(), 0.0001f);
			@NotNull Quad backing = background(1);
			float half = (plate ? 9f : 8f) * item.scale();
			assertEquals(backing.bottom() - half, item.y(), 0.001f, "item bottom follows the name backing, not the projection");
			assertEquals(3f * factor, -backing.extent(-1, 0) - (item.x() + half), 0.001f, "gap to the painted left edge");
			assertTrue(backing.bottom() <= background(0).top() + 0.001f);
			return item.y() - half;
		}

		double iconTop() { return icon.stream().mapToDouble(Quad::top).min().orElseThrow(); }
		double iconBottom() { return icon.stream().mapToDouble(Quad::bottom).max().orElseThrow(); }
		double iconHeight() { return iconBottom() - iconTop(); }

		void assertTrackingContinuation() {
			float stride = text.get(3).m31() - text.get(4).m31();
			assertEquals(stride, text.get(4).m31() - text.get(6).m31(), 0.0001f, "tracking picks up after the third property");
			assertEquals(stride, text.get(6).m31() - text.get(7).m31(), 0.0001f);
		}

		@NotNull Quad background(int row) {
			float y = text.get(row).m31();
			@NotNull @Unmodifiable List<@NotNull Quad> matches = backgrounds.stream()
				.filter((@NotNull Quad q) -> q.containsPoint(anchorX, y)).toList();
			assertEquals(1, matches.size(), "one backing behind row " + row);
			return matches.getFirst();
		}

		void assertPortraitInRow(int row) {
			var backing = background(row);
			assertEquals(2, portrait.size());
			for (var layer : portrait) {
				assertEquals(8f * text.get(row).m11(), layer.height(), 0.001f, "both skin layers follow their text");
				assertTrue(layer.corners.stream().allMatch(c -> backing.containsPoint(c.x, c.y)));
			}
		}
	}

	@NotNullByDefault
	private static final class Author extends PlayerInfo {
		Author() { super(new GameProfile(new UUID(0L, 1L), "Author"), false); }
		@Override public @Nullable PlayerTeam getTeam() { return null; }
		@Override public PlayerSkin getSkin() { return DefaultPlayerSkin.get(getProfile()); }
	}

	/** Record each native text transform. Backings, portraits and icons still go through the private mesh queues. */
	@NotNullByDefault
	private static final class LabelFont extends Font {
		private static final int WIDTH = 24;
		private static final int LONG_WIDTH = 157;
		private static final int COUNT_WIDTH = 13;
		private final @NotNull List<@NotNull String> measured = new ArrayList<>();
		private final @NotNull List<@NotNull Matrix4f> text = new ArrayList<>();
		private final @NotNull List<@NotNull String> labels = new ArrayList<>();
		private final @NotNull List<@NotNull Integer> colors = new ArrayList<>();
		private final @NotNull List<@NotNull @Unmodifiable List<@NotNull Integer>> glyphColors = new ArrayList<>();
		private boolean proportional;
		private @Nullable String failWidth;
		LabelFont() { super(id -> { throw new AssertionError("unexpected glyph lookup"); }, false); }
		@Override public int width(@NotNull String line) { return measure(line); }
		@Override public int width(@NotNull FormattedText line) { return measure(line.getString()); }
		@Override public int width(@NotNull FormattedCharSequence line) { return measure(label(line)); }
		private static int advance(@NotNull String value) {
			return value.codePoints().map(code -> code == 'i' || code == '.' ? 2 : 7).sum();
		}
		private int measure(@NotNull String value) {
			measured.add(value);
			if (value.equals(failWidth)) throw new IllegalStateException("property-width");
			if (proportional) return advance(value);
			if (value.equals(LONG_NAME)) return LONG_WIDTH;
			return value.startsWith(" x ") ? COUNT_WIDTH : WIDTH;
		}
		private static String label(FormattedCharSequence line) {
			var label = new StringBuilder();
			line.accept((index, style, code) -> { label.appendCodePoint(code); return true; });
			return label.toString();
		}
		@Override public int drawInBatch(@NotNull FormattedCharSequence line, float x, float y, int color, boolean shadow,
			@NotNull Matrix4f pose, @NotNull MultiBufferSource buffers, @NotNull DisplayMode mode, int background, int light) {
			text.add(new Matrix4f(pose).translate(x, y, 0));
			@NotNull StringBuilder label = new StringBuilder();
			@NotNull List<@NotNull Integer> glyphs = new ArrayList<>();
			line.accept((int index, @NotNull Style style, int code) -> {
				@Nullable var rgb = style.getColor();
				glyphs.add(rgb == null ? color : (color & 0xFF000000) | rgb.getValue());
				label.appendCodePoint(code);
				return true;
			});
			if (!glyphs.isEmpty()) colors.add(glyphs.getFirst());
			glyphColors.add(List.copyOf(glyphs));
			labels.add(label.toString());
			return 0;
		}
	}

	private static DirectionIndicatorRenderer.Frame frame(int width, int height) {
		return new DirectionIndicatorRenderer.Frame(DirectionIndicatorPosition.CROSSHAIR, 30, 1, true, false,
			DirectionIndicatorGeometry.viewport(width, height, 0, 0, 0, 0), DirectionIndicatorGeometry.crosshairClip(width, height));
	}

	private static DirectionIndicatorRenderer.Frame edgeFrame() {
		return frame(DirectionIndicatorPosition.SCREEN_EDGE, true, false);
	}

	private static DirectionIndicatorRenderer.Frame frame(DirectionIndicatorPosition position, boolean icons, boolean plate) {
		var clip = position == DirectionIndicatorPosition.CROSSHAIR ? DirectionIndicatorGeometry.crosshairClip(400, 240)
			: new DirectionIndicatorGeometry.CrosshairClip(0, 0, 0, 0);
		return new DirectionIndicatorRenderer.Frame(position, 30, 1, icons, plate,
			DirectionIndicatorGeometry.viewport(400, 240, 0, 0, 0, 0), clip);
	}

	private static MarkerView marker(long id, String dimension, @Nullable ScreenPos screenPos) throws ReflectiveOperationException {
		return marker(id, dimension, screenPos, "attention");
	}

	private static MarkerView marker(long id, String dimension, @Nullable ScreenPos screenPos, String pingType)
		throws ReflectiveOperationException {
		var target = new Target.LocationTarget(dimension, 0, 0, 0);
		var snapshot = new MarkerSnapshot(new MarkerId(id), new UUID(0L, 1L), target, "block", pingType,
			new MarkerAnchor(0, 0, 0), 0, 100);
		return marker(snapshot, screenPos);
	}

	private static @NotNull MarkerView droppedItem(@NotNull Component name) throws ReflectiveOperationException {
		return droppedItem(name, "attention");
	}

	private static @NotNull MarkerView droppedItem(@NotNull Component name, @NotNull String pingType) throws ReflectiveOperationException {
		@NotNull MarkerSnapshot snapshot = new MarkerSnapshot(new MarkerId(1), new UUID(0L, 1L), DROPPED_ITEM, "dropped_item",
			pingType, new MarkerAnchor(0, 0, 0), 0, 100);
		@NotNull MarkerView view = marker(snapshot, new ScreenPos(173.375f, 146.625f, 1));
		setViewField(view, "targetName", name);
		return view;
	}

	private static @NotNull MarkerView marker(@NotNull MarkerSnapshot snapshot, @Nullable ScreenPos screenPos)
		throws ReflectiveOperationException {
		@NotNull var constructor = MarkerView.class.getDeclaredConstructor(ClientMarker.class);
		constructor.setAccessible(true);
		@NotNull MarkerView view = constructor.newInstance(ClientMarker.withLocalDuration(snapshot, 0, 1, 100));
		setViewField(view, "screenPos", screenPos);
		setViewField(view, "distanceFactor", 1f);
		return view;
	}

	private static void setViewField(MarkerView view, String name, @Nullable Object value) throws ReflectiveOperationException {
		var field = MarkerView.class.getDeclaredField(name);
		field.setAccessible(true);
		field.set(view, value);
	}

	private static void withCustomTextures(int count, Runnable action) {
		try {
			var field = ResourceReloadListener.class.getDeclaredField("numCustomTextures");
			field.setAccessible(true);
			var original = field.getInt(null);
			try {
				field.setInt(null, count);
				action.run();
			} finally {
				field.setInt(null, original);
			}
		} catch (ReflectiveOperationException failure) {
			throw new AssertionError("Cannot set the replacement ping texture count", failure);
		}
	}

	@NotNullByDefault
	private enum Failure { NONE, ENTRY_FLUSH, MESH, PLATE, EXIT_FLUSH, MANAGED_POP }

	@NotNullByDefault
	private record Corner(float x, float y, float z, @Nullable Integer argb) {}

	@NotNullByDefault
	private record Fill(int left, int top, int right, int bottom, int color) {
		boolean overlaps(Fill other) {
			return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
		}
	}

	@NotNullByDefault
	private record Quad(@Unmodifiable List<Corner> corners) {
		float top() { return (float)-extent(0, -1); }
		float bottom() { return (float)extent(0, 1); }
		float height() { return bottom() - top(); }

		float z() {
			return corners.getFirst().z();
		}

		float centerX() {
			return (corners.get(0).x() + corners.get(1).x() + corners.get(2).x() + corners.get(3).x()) / 4f;
		}

		float centerY() {
			return (corners.get(0).y() + corners.get(1).y() + corners.get(2).y() + corners.get(3).y()) / 4f;
		}

		double extent(int dx, int dy) {
			return corners.stream().mapToDouble(c -> dx * c.x() + dy * c.y()).max().orElseThrow();
		}

		boolean containsPoint(float x, float y) {
			var sign = 0;
			for (int i = 0; i < 4; i++) {
				var from = corners.get(i);
				var to = corners.get((i + 1) % 4);
				var cross = (to.x() - from.x()) * (y - from.y()) - (to.y() - from.y()) * (x - from.x());
				if (cross == 0) continue;
				var next = cross > 0 ? 1 : -1;
				if (sign == 0) sign = next;
				else if (sign != next) return false;
			}
			return true;
		}
	}

	@NotNullByDefault
	private record Submission(RenderType type, int tint, VertexFormat format, @Unmodifiable List<Corner> vertices, boolean depthWrite) {
		boolean isRocket() {
			return type instanceof TexturedType material && material.texture.toString().equals("minecraft:textures/item/firework_rocket.png");
		}

		String role() {
			if (type == RenderType.gui()) return "solid";
			if (type.toString().equals(ICON_MATERIAL)) return "icon";
			if (type.toString().equals(ARROW_MATERIAL)) return "arrow";
			return type.toString();
		}

		int vertexCount() {
			return vertices.size();
		}

		@Unmodifiable List<Quad> quads() {
			var quads = new ArrayList<Quad>();
			for (int i = 0; i + 4 <= vertices.size(); i += 4) quads.add(new Quad(vertices.subList(i, i + 4)));
			return List.copyOf(quads);
		}

		@Unmodifiable List<Float> quadDepths() {
			return quads().stream().map(Quad::z).toList();
		}

		@Unmodifiable List<Quad> quadsWithColor(int color) {
			return quads().stream().filter(quad -> quad.corners().stream()
				.allMatch(c -> c.argb() != null && c.argb() == color)).toList();
		}
	}

	@NotNullByDefault
	private record PainterCall(ItemStack stack, float x, float y, float z, float scale, int priorMeshes) {}

	@NotNullByDefault
	private static final class RecordingGraphics extends GuiGraphics implements CrosshairIndicatorBatch.DepthAccess {
		private final ArrayDeque<String> clips = new ArrayDeque<>();
		private final List<String> events = new ArrayList<>();
		private final List<Submission> submissions = new ArrayList<>();
		private final List<MarkerView> markers = new ArrayList<>();
		private final List<Float> markerDepths = new ArrayList<>();
		private final List<Fill> fills = new ArrayList<>();
		private final List<PainterCall> painterCalls = new ArrayList<>();
		private final boolean useNativeItem;
		private Failure failure = Failure.NONE;
		private @Nullable IllegalStateException viewportFailure;
		private boolean failItemDraw;
		private boolean depthEnabled;
		private boolean depthWrite = true;
		private int depthFunction = CALLER_DEPTH_FUNCTION;

		RecordingGraphics() throws ReflectiveOperationException {
			this(false, null);
		}

		RecordingGraphics(boolean depthEnabled) throws ReflectiveOperationException {
			this(depthEnabled, null);
		}

		/** Replace the native item model submission with {@link ItemPoseProbe}'s pose observation. */
		RecordingGraphics(ItemPoseProbe nativeItem) throws ReflectiveOperationException {
			this(false, nativeItem);
		}

		private RecordingGraphics(boolean depthEnabled, @Nullable ItemPoseProbe nativeItem) throws ReflectiveOperationException {
			super(headlessMinecraft(nativeItem), null); // All buffer submission and item calls are overridden in this fixture.
			clips.push("parent");
			this.depthEnabled = depthEnabled;
			this.useNativeItem = nativeItem != null;
		}

		void draw(@Unmodifiable List<MarkerView> views, DirectionIndicatorRenderer.Frame frame) {
			OverlayRenderer.draw(this, views, DIMENSION, frame, this::marker, this::mesh, this, this::paintItem);
		}

		@Override public int guiWidth() {
			if (viewportFailure != null) throw viewportFailure;
			return 400;
		}
		@Override public int guiHeight() { return 240; }

		void drawThroughMarkers(@Unmodifiable List<MarkerView> views, @Nullable DirectionIndicatorRenderer.Frame frame) {
			drawThroughMarkers(views, frame, MarkerView::getPingColor);
		}

		/** Apply the same projected pose as PingLocationRenderer, without text or game configuration. */
		void drawThroughMarkers(@Unmodifiable List<MarkerView> views, @Nullable DirectionIndicatorRenderer.Frame frame,
			ToIntFunction<MarkerView> tint) {
			OverlayRenderer.draw(this, views, DIMENSION, frame, (ctx, view) -> {
				var pos = Objects.requireNonNull(view.getScreenPos());
				var matrices = ctx.getMatrices();
				matrices.pushPose();
				matrices.translate(pos.x, pos.y, 0f);
				float scale = view.getDistanceFactor() * (frame == null ? 1f : frame.iconScale());
				matrices.scale(scale, scale, 1f);
				ctx.renderPing(view.getItemStack(), frame == null || frame.drawItemIcon(), frame != null && frame.drawItemBackplate(),
					RenderColorPolicy.markerColor(tint.applyAsInt(view)));
				matrices.popPose();
			}, this::mesh, this, this::paintItem);
		}

		long flushCount() {
			return events.stream().filter(event -> event.startsWith("flush:")).count();
		}

		void assertPlate(PainterCall call, MarkerView item) {
			assertTrue(call.priorMeshes() > 0, "the plate must already be submitted when the native model starts");
			var plate = submissions.get(call.priorMeshes() - 1);
			assertSame(RenderType.gui(), plate.type());
			assertEquals(0xFFFFFFFF, plate.tint(), "the vertex tint must not be modulated a second time");
			assertFalse(plate.depthWrite(), "a depth-writing plate cuts off the rear half of a 3D model");
			assertEquals(4, plate.vertexCount(), "one flat quad, not a rim");
			int color = RenderColorPolicy.itemBackplateColor(item.getPingColor());
			float half = 9f * call.scale(); // The 18-unit inventory slot surrounds the centered 16-unit native icon.
			for (float dx : List.of(-half, half)) {
				for (float dy : List.of(-half, half)) {
					assertTrue(plate.vertices().contains(new Corner(call.x() + dx, call.y() + dy, call.z(), color)),
						() -> "missing centered, tinted slot corner in " + plate);
				}
			}
			assertTrue(plate.quads().getFirst().containsPoint(call.x(), call.y()));
		}

		void assertOrdinaryState(boolean enabled) {
			assertFalse(events.contains("push"), "ordinary and screen-edge painting must use the caller's clip");
			assertEquals("parent", clips.getFirst());
			assertTrue(fills.isEmpty(), "no immediate GUI fills outside the standalone helper");
			assertDepth(enabled);
		}

		@Unmodifiable List<Submission> lanes(String role) {
			return submissions.stream().filter(submission -> submission.role().equals(role)).toList();
		}

		@NotNull @Unmodifiable List<@NotNull Submission> rockets() {
			return submissions.stream().filter(Submission::isRocket).toList();
		}

		Submission only(String role) {
			var lanes = lanes(role);
			assertEquals(1, lanes.size(), () -> "expected one " + role + " submission: " + submissions);
			return lanes.getFirst();
		}

		Submission onlyLane(String role, int tint) {
			var lanes = lanes(role).stream().filter(submission -> submission.tint() == tint).toList();
			assertEquals(1, lanes.size(), () -> "expected one " + role + " lane tinted 0x" + Integer.toHexString(tint));
			return lanes.getFirst();
		}

		@Unmodifiable List<Fill> fillsWithColor(int color) {
			return fills.stream().filter(fill -> fill.color() == color).toList();
		}

		@Override public boolean enabled() { events.add("read-depth-enable"); return depthEnabled; }
		@Override public int function() { events.add("read-depth-function"); return depthFunction; }
		@Override public boolean writeEnabled() { return depthWrite; }
		@Override public void write(boolean enabled) { depthWrite = enabled; }
		@Override public void restore(boolean enabled, int function) {
			events.add("restore-depth:" + clips.getFirst());
			depthEnabled = enabled;
			depthFunction = function;
		}

		void assertDepth(boolean enabled) {
			assertDepth(enabled, true);
		}

		void assertDepth(boolean enabled, boolean writeEnabled) {
			assertEquals(enabled, depthEnabled);
			assertEquals(writeEnabled, depthWrite);
			assertEquals(CALLER_DEPTH_FUNCTION, depthFunction);
		}

		@Override public void enableScissor(int left, int top, int right, int bottom) {
			assertTrue(right > left && bottom > top);
			clips.push("child");
			events.add("push");
		}

		@Override public void disableScissor() {
			assertEquals("child", clips.pop());
			events.add("pop");
			if (failure == Failure.MANAGED_POP) {
				// Managed GuiGraphics pops its logical stack before the implicit flush.
				depthEnabled = true;
				depthFunction = GL11.GL_LEQUAL;
				throw new IllegalStateException(failure.name());
			}
		}

		@Override public void flush() {
			var parent = clips.getFirst().equals("parent");
			events.add("flush:" + clips.getFirst());
			depthEnabled = true; // Even vanilla's empty flush enables depth testing.
			if (failure == (parent ? Failure.ENTRY_FLUSH : Failure.EXIT_FLUSH)) {
				depthFunction = GL11.GL_LEQUAL;
				depthWrite = false;
				throw new IllegalStateException(failure.name());
			}
		}

		@Override public void fill(int left, int top, int right, int bottom, int color) {
			events.add("fill:" + clips.getFirst());
			fills.add(new Fill(left, top, right, bottom, color));
		}

		@Override public void renderItem(ItemStack stack, int x, int y, int seed, int z) {
			if (useNativeItem) {
				super.renderItem(stack, x, y, seed, z);
				return;
			}
			// Vanilla can push its own pose before failing; the caller must unwind it.
			depthFunction = GL11.GL_LEQUAL;
			pose().pushPose();
			pose().translate(9, 8, 7);
			pose().pushPose();
			pose().scale(7, 8, 9);
			throw new IllegalStateException("native item failure");
		}

		private void marker(DrawContext ctx, MarkerView view) {
			events.add("marker:" + clips.getFirst());
			markers.add(view);
			markerDepths.add(ctx.getMatrices().last().pose().m32());
		}

		private void paintItem(DrawContext context, ItemStack stack) {
			events.add("item:" + clips.getFirst());
			assertTrue(depthWrite, "the native body needs writable depth");
			var matrices = context.getMatrices();
			var pose = matrices.last().pose();
			painterCalls.add(new PainterCall(stack, pose.m30(), pose.m31(), pose.m32(), pose.m00(), submissions.size()));
			if (failItemDraw) {
				matrices.pushPose();
				matrices.translate(9, 8, 7);
				throw new IllegalStateException("native item failure");
			}
		}

		private void mesh(RenderType type, MeshData mesh, int tint) {
			events.add((type == RenderType.gui() ? "solid:" : "texture:") + clips.getFirst());
			depthEnabled = false;
			depthFunction = GL11.GL_LEQUAL;
			if (failure == Failure.MESH || failure == Failure.PLATE && !depthWrite) throw new IllegalStateException(failure.name());
			var state = mesh.drawState();
			var format = state.format();
			var stride = format.getVertexSize();
			var position = format.getOffset(VertexFormatElement.POSITION);
			var color = format.contains(VertexFormatElement.COLOR) ? format.getOffset(VertexFormatElement.COLOR) : -1;
			var bytes = mesh.vertexBuffer().order(ByteOrder.nativeOrder());
			var vertices = new ArrayList<Corner>();
			for (int i = 0; i < state.vertexCount(); i++) {
				var base = i * stride;
				vertices.add(new Corner(
					bytes.getFloat(base + position),
					bytes.getFloat(base + position + 4),
					bytes.getFloat(base + position + 8),
					color < 0 ? null : ((bytes.get(base + color + 3) & 0xFF) << 24)
						| ((bytes.get(base + color) & 0xFF) << 16)
						| ((bytes.get(base + color + 1) & 0xFF) << 8)
						| (bytes.get(base + color + 2) & 0xFF)));
			}
			submissions.add(new Submission(type, tint, format, List.copyOf(vertices), depthWrite));
		}

		private static Minecraft headlessMinecraft(@Nullable ItemPoseProbe nativeItem) throws ReflectiveOperationException {
			// GuiGraphics's super-constructor reads only the unused sprite manager.
			var unsafe = Class.forName("sun.misc.Unsafe");
			var field = unsafe.getDeclaredField("theUnsafe");
			field.setAccessible(true);
			var game = Minecraft.class.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), Minecraft.class));
			if (nativeItem != null) {
				var renderer = Minecraft.class.getDeclaredField("itemRenderer");
				renderer.setAccessible(true);
				renderer.set(game, nativeItem);
			}
			return game;
		}
	}

	/** Observe the pose only after the real GuiGraphics has applied its native item transform. */
	@NotNullByDefault
	private static final class ItemPoseProbe extends ItemRenderer {
		private final BakedModel model;
		private final List<Matrix4f> poses = new ArrayList<>();

		ItemPoseProbe(boolean gui3d) {
			super(null, null, null, null, null); // The probe replaces both model lookup and geometry submission.
			// Block lighting is independent of isGui3d; it avoids a lighting call in this headless test.
			model = new SimpleBakedModel(List.of(), Map.of(), false, true, gui3d, null, ItemTransforms.NO_TRANSFORMS, ItemOverrides.EMPTY);
		}

		@Override public BakedModel getModel(ItemStack stack, @Nullable Level level, @Nullable LivingEntity entity, int seed) {
			return model;
		}

		@Override public void render(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack pose,
			@Nullable MultiBufferSource buffers, int light, int overlay, BakedModel model) {
			poses.add(new Matrix4f(pose.last().pose()));
		}
	}
}
