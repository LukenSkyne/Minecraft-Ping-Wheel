package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.StringSplitter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.HolderLookup;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import nx.pingwheel.common.client.spatial.InventoryListModel;
import nx.pingwheel.common.client.spatial.SpatialController;
import nx.pingwheel.common.client.wheel.WheelLabelLayout;
import nx.pingwheel.common.config.ClientConfigBounds;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.presentation.inventory.client.ClientItemDisplay;
import nx.pingwheel.common.render.SpatialInventoryGlyphBatch.Clip;
import nx.pingwheel.common.render.SpatialInventoryTextFade.Ink;
import nx.pingwheel.common.render.WheelRenderAttempt.Cleanup;
import nx.pingwheel.common.render.WheelRenderAttempt.Stage;

/**
 * Native Minecraft overlay for the spatial selector read models.
 *
 * <p>Every option is square and straight: options are framed by thin
 * rectangular borders, the pointer is a straight-line crosshair, the trail is a
 * series of small squares, and dwell progress grows from both ends of the
 * title's lower inside edge. Two guides sample straight strokes: a
 * semi-transparent circular-sector backdrop painted beneath the radial nodes,
 * using each entry's own bearing span, and the centre guides at each menu's
 * origin — one divider per true shared sector boundary, from the frozen
 * deadzone circle to that menu's backdrop outer radius, plus a closed circle at
 * the frozen deadzone radius and, for the active menu when the two differ, a
 * concentric closed circle at the frozen entry stroke. A bearing still only
 * positions a node along a straight guide line.
 *
 * <p>Wheel opacity governs only the sector underlay; target opacity governs
 * every text-bearing frame together with its label and external name preview.
 * Neither preference reaches the pointer, guides or trail. The trail alone has
 * an independent opacity; centre guides follow their menu's transition fade and dim for an
 * ancestor menu exactly like that menu's nodes.
 *
 * <p>Every fill additionally carries an independent normalized background
 * coverage through the transition model: the sector underlay contributes 30%
 * and every text-bearing box or panel contributes 60% of its base paint,
 * multiplied by the background emphasis, the structural ancestor/disabled
 * dimming, the state's own coverage transition and only that layer's opacity
 * preference, and rounded once at the end. The foreground alpha, its
 * 0.8/0.35 dimming, the disabled/reserved factor, borders, icons, text,
 * acknowledgement and scale rules are unaffected by that channel.
 *
 * <p>The controller's geometry is virtual: menu origins and the pointer are
 * relative to the gesture origin. Every point is offset by the GUI center, and
 * while a menu is active the whole overlay additionally receives one rigid
 * translation that projects that menu's origin onto the GUI center, so opening
 * a submenu recenters the pattern, returning restores the parent level, and the
 * root restores the plain GUI center. Because it is a single translation per
 * frame, parent/child menu vectors, the pointer, the trail and inventory row
 * anchors keep their controller-space relationships. GUI scaling of physical
 * input is owned by the future actor; this class only paints in GUI space.
 *
 * <p>Eligible radial focus highlights the sector before it emphasizes the
 * nodes. On reaching the stroke radius, an eligible action or branch scales to
 * the selection scale and its current-menu siblings shrink. Back's sector hint
 * continues without following the pointer. Each ancestor of the active
 * path keeps only the breadcrumb entry that opened the next child, so every
 * other sibling frame, its Back frame and every sector underlay leave planning
 * and fade through the ordinary exit; the controller's logical choices and
 * selection geometry are never changed by this presentation filter.
 *
 * <p>{@link #drawFrame} is the complete-frame entry point: it transitions radial
 * nodes, list content and outgoing content together with caller-owned time and
 * style. An empty/inactive frame fades out; keep drawing while {@link #isAnimating}
 * is true. {@link #reset()} is hard disposal, not a normal close. A native session
 * may own its own {@link Session} rather than use the shared convenience methods.
 *
 * <p>Labels are never classified by their content. Radial choices use the
 * default localization-key contract ({@link #TRANSLATION_KEY_LABELS}), a caller
 * can supply its own {@code ChoiceView} to {@link Component} resolver, and
 * inventory rows are always rendered as literal display names.
 *
 * <p>The inventory list projection gets its own square panel entry point; the
 * returned {@link RowLayout} is the actual rendered centre and width of the
 * selected row, which the item submenu can anchor to without recomputing row
 * geometry.
 */
public final class SpatialOverlayRenderer {

	private SpatialOverlayRenderer() {}

	static final int TEXT_COLOR = 0xFFFFFFFF;
	static final int TEXT_DIMMED_COLOR = 0xFFB0B0B0;
	static final int TEXT_DISABLED_COLOR = 0xFF7A7A7A;
	static final int BORDER_COLOR = 0xFF8A8A8A;
	static final int BORDER_SELECTED_FALLBACK = 0xFFFFFFFF;
	static final int NODE_BACKGROUND = 0x99000000;
	static final int NODE_SELECTED_BACKGROUND = 0xCC1A1A1A;
	private static final int BRANCH_FACE_COLOR = 0x263445;
	private static final int BRANCH_EDGE_COLOR = 0xFF687B90;
	static final int PANEL_BACKGROUND = 0xB0101010;
	static final int PANEL_HEADER_BACKGROUND = 0xD0181818;
	static final int ROW_SELECTED_BACKGROUND = 0xD0303030;
	private static final @NotNull String INVENTORY_INTENT = SpatialInventoryLayout.INTENT;
	/** Base color for ordinary center guides, and for menu links and the pointer connector in both modes. */
	static final int GUIDE_COLOR = 0xAAA0A0A0;
	private static final int HIGH_CONTRAST_GUIDE_CORE = 0xFFFFFFFF;
	private static final int HIGH_CONTRAST_GUIDE_EDGE = 0xFF101010;
	static final int POINTER_COLOR = 0xFFFFFFFF;
	static final int TRAIL_COLOR = 0x99FFFFFF;
	static final int SECTOR_BACKGROUND = 0x26FFFFFF;

	/** Fixed angular samples of the closed centre-guide circles (chord below ~6.6 px at the largest supported stroke radius). */
	static final int GUIDE_CIRCLE_SAMPLES = 96;
	/** Degrees of float slack accepted as one shared boundary between two neighbours. */
	static final double SHARED_BOUNDARY_TOLERANCE_DEGREES = 1.0e-6;

	static final int BORDER_THICKNESS = 1;
	static final int ITEM_ICON_SIZE = SpatialInventoryLayout.ITEM_ICON_SIZE;
	static final double BOX_HEIGHT = 14.0;
	static final double MIN_BOX_WIDTH = 14.0;
	static final double ORBIT_MIN = 32.0;
	static final double ORBIT_MAX = 66.0;
	static final double ORBIT_RATIO = 0.11;
	static final double ORBIT_SELECTED_PUSH = 5.0;
	static final double SECTOR_PADDING = ORBIT_SELECTED_PUSH + BOX_HEIGHT / 2.0;
	/** Transition scales of the active menu's focused and unfocused nodes. */
	static final double NODE_SELECTED_SCALE = 1.12;
	static final double NODE_SCALE = 0.95;
	/**
	 * Selection scaling while the active menu's focused entry is an eligible
	 * action or branch: that node and every current-menu sibling. Back, disabled
	 * and reserved focus keeps the established {@link #NODE_SELECTED_SCALE} and
	 * {@link #NODE_SCALE} resting appearance.
	 */
	static final double NODE_FOCUSED_SCALE = 1.2;
	static final double NODE_FOCUSED_SIBLING_SCALE = 0.85;
	/** Ancestor menus keep the established dimmed resting scale. */
	static final double NODE_ANCESTOR_SCALE = 0.85;
	/** Horizontal and vertical inset of node text inside its frame. */
	static final double NODE_TEXT_INSET = 4.0;
	/** Total vertical padding of the title frame: three pixels above and below. */
	static final double NODE_VERTICAL_PADDING = 6.0;
	/** Visible space between the title frame and its unframed candidate-name preview. */
	static final double NODE_DETAIL_GAP = 3.0;
	/** The Precise branch's fixed slots: the five target types plus Back. */
	static final int PRECISE_SLOT_COUNT = 6;
	/**
	 * Safe fraction of the adjacent-node chord used as every Precise node's
	 * external preview cell. Title frames keep the ordinary natural single-line
	 * bounds and are not constrained by this value; the cell also reserves local
	 * pixels for its own rounding.
	 */
	static final double PRECISE_NODE_EXTENT_FRACTION = 0.68;
	static final double ANIMATION_RATE_PER_MILLI = 0.02;
	static final double MAX_FRAME_MILLIS = 100.0;
	static final double ANCESTOR_ALPHA = 0.35;
	static final double DISABLED_ALPHA_FACTOR = 0.5;
	/**
	 * Normalized background coverage of one entry: 30% for a sector underlay and
	 * 60% for a text-bearing title box, panel, header or selected-row overlay.
	 * The percentage is applied before the focus emphasis so the endpoint byte
	 * keeps its fractional half.
	 */
	static final int SECTOR_BACKGROUND_PERCENT = 30;
	static final int BOX_BACKGROUND_PERCENT = 60;
	/** Background emphasis for the eligible radial sector and fully focused action frame. */
	static final double SECTOR_FOCUSED_GAIN = 1.4;
	static final double BOX_FOCUSED_GAIN = 1.5;
	static final double BACKGROUND_SIBLING_GAIN = 0.4;
	/** Inventory panel/header/selected-row coverage gains of an active or inactive list. */
	static final double INVENTORY_ACTIVE_GAIN = 1.4;
	static final double INVENTORY_IDLE_GAIN = 0.7;
	/** Clearance metric: the outer-coverage factor and a conservative rounding margin. */
	static final double CLEARANCE_OUTER_FACTOR = 1.1;
	static final double CLEARANCE_ROUNDING_MARGIN = 2.0;

	private static final long TRANSITION_NANOS = 160_000_000L;
	private static final int TRANSITION_CAPACITY = 512;
	private static final double APPEARANCE_SCALE = 0.92;
	private static final double TWO_PI = Math.PI * 2.0;
	private static final Session SHARED = new Session();

	/**
	 * Caller-resolved visual preferences; no configuration access occurs here.
	 * Scales are actual text scales, not persisted percentage values. The facade
	 * can pass normalized old font percentages to fromLegacyFontSizes, preserving
	 * the old radial option base scale and independent target/list text scale.
	 * The two opacity percentages are independent: wheel opacity reaches only the
	 * sector underlay, while target opacity reaches every text-bearing frame
	 * (radial nodes, inventory panel, rows, header and footer) and its label.
	 * {@code submenuRadiusScale} multiplies the viewport-derived non-root orbit
	 * before the frozen stroke floors the result. The root menu keeps its caller
	 * distance and the inventory list keeps its own content-driven size, capped
	 * by the held inventory proportions of the current GUI viewport without
	 * shrinking its readable text/icon minimum. {@code systemCursorActive} hides
	 * the virtual crosshair and trail while preserving radial followers, their
	 * connectors and paint acknowledgement.
	 */
	public record Style(int opacityPercent, int targetOpacityPercent, double optionTextScale, double inventoryTextScale,
		double rootDistance, double submenuRadiusScale, boolean showTrail, boolean reduceMotion,
		int trailLength, int trailOpacityPercent, double inventoryMaxWidthFraction, double inventoryMaxHeightFraction,
		boolean highContrastEnabled, boolean systemCursorActive) {

		/** Compatibility form keeps the virtual pointer and supplies the high-contrast guide choice explicitly. */
		public Style(int opacityPercent, int targetOpacityPercent, double optionTextScale, double inventoryTextScale,
			double rootDistance, double submenuRadiusScale, boolean showTrail, boolean reduceMotion,
			int trailLength, int trailOpacityPercent, double inventoryMaxWidthFraction, double inventoryMaxHeightFraction,
			boolean highContrastEnabled) {
			this(opacityPercent, targetOpacityPercent, optionTextScale, inventoryTextScale, rootDistance, submenuRadiusScale,
				showTrail, reduceMotion, trailLength, trailOpacityPercent, inventoryMaxWidthFraction, inventoryMaxHeightFraction,
				highContrastEnabled, false);
		}

		/** Compatibility form keeps the non-high-contrast guide treatment. */
		public Style(int opacityPercent, int targetOpacityPercent, double optionTextScale, double inventoryTextScale,
			double rootDistance, double submenuRadiusScale, boolean showTrail, boolean reduceMotion,
			int trailLength, int trailOpacityPercent, double inventoryMaxWidthFraction, double inventoryMaxHeightFraction) {
			this(opacityPercent, targetOpacityPercent, optionTextScale, inventoryTextScale, rootDistance, submenuRadiusScale,
				showTrail, reduceMotion, trailLength, trailOpacityPercent, inventoryMaxWidthFraction, inventoryMaxHeightFraction,
				false);
		}

		/** Compatibility form; native holds supply their frozen inventory proportions explicitly. */
		public Style(int opacityPercent, int targetOpacityPercent, double optionTextScale, double inventoryTextScale,
			double rootDistance, double submenuRadiusScale, boolean showTrail, boolean reduceMotion,
			int trailLength, int trailOpacityPercent) {
			this(opacityPercent, targetOpacityPercent, optionTextScale, inventoryTextScale, rootDistance, submenuRadiusScale,
				showTrail, reduceMotion, trailLength, trailOpacityPercent,
				SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_WIDTH_FRACTION.doubleValue(),
				SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION.doubleValue());
		}

		/** Compatibility form; native holds supply their frozen trail preferences explicitly. */
		public Style(int opacityPercent, int targetOpacityPercent, double optionTextScale, double inventoryTextScale,
			double rootDistance, double submenuRadiusScale, boolean showTrail, boolean reduceMotion) {
			this(opacityPercent, targetOpacityPercent, optionTextScale, inventoryTextScale, rootDistance, submenuRadiusScale,
				showTrail, reduceMotion, SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY);
		}

		public static final Style NATIVE = new Style(100, 100, 1.0, 1.0, 0.0, 1.0, true, false);

		/**
		 * Compatibility form with one opacity value feeding both the sector
		 * underlay and the text-bearing frames.
		 */
		public Style(int opacityPercent, double optionTextScale, double inventoryTextScale,
			double rootDistance, boolean showTrail, boolean reduceMotion) {
			this(opacityPercent, opacityPercent, optionTextScale, inventoryTextScale, rootDistance, 1.0, showTrail, reduceMotion);
		}

		/** Zero rootDistance retains viewport-derived spacing for old overloads only. */
		public Style(int opacityPercent, double optionTextScale, double inventoryTextScale,
			boolean showTrail, boolean reduceMotion) {
			this(opacityPercent, opacityPercent, optionTextScale, inventoryTextScale, 0.0, 1.0, showTrail, reduceMotion);
		}

		/** Zero rootDistance retains viewport-derived spacing for this form. */
		public Style(int opacityPercent, int targetOpacityPercent, double optionTextScale, double inventoryTextScale,
			boolean showTrail, boolean reduceMotion) {
			this(opacityPercent, targetOpacityPercent, optionTextScale, inventoryTextScale, 0.0, 1.0, showTrail, reduceMotion);
		}

		/** Compatibility form predating the submenu radius scale; keeps the baseline 1.0. */
		public Style(int opacityPercent, int targetOpacityPercent, double optionTextScale, double inventoryTextScale,
			double rootDistance, boolean showTrail, boolean reduceMotion) {
			this(opacityPercent, targetOpacityPercent, optionTextScale, inventoryTextScale, rootDistance, 1.0, showTrail, reduceMotion);
		}

		public Style {
			opacityPercent = WheelOpacity.clampPercent(opacityPercent);
			// The persisted preference floor is not an alpha floor for composing paints.
			targetOpacityPercent = Math.clamp(targetOpacityPercent, 0, ClientConfigBounds.MAX_WHEEL_TARGET_OPACITY);
			trailOpacityPercent = SpatialSelectorSettings.clampTrailOpacity(trailOpacityPercent);
			if (trailLength <= 0 || trailLength > 512) throw new IllegalArgumentException("invalid trail bound");
			if (!Double.isFinite(optionTextScale) || optionTextScale <= 0.0
				|| !Double.isFinite(inventoryTextScale) || inventoryTextScale <= 0.0
				|| !Double.isFinite(rootDistance) || rootDistance < 0.0
				|| !Double.isFinite(submenuRadiusScale) || submenuRadiusScale <= 0.0
				|| !Double.isFinite(inventoryMaxWidthFraction) || inventoryMaxWidthFraction <= 0.0
				|| !Double.isFinite(inventoryMaxHeightFraction) || inventoryMaxHeightFraction <= 0.0) {
				throw new IllegalArgumentException(
					"visual scales must be finite and positive, and root distance finite and non-negative");
			}
		}

		/** Values are caller-normalized; neither old nor new config is read here. */
		public static Style fromLegacyFontSizes(int opacityPercent, int optionFontPercent, int targetFontPercent,
			boolean showTrail, boolean reduceMotion) {
			return fromLegacyFontSizes(opacityPercent, optionFontPercent, targetFontPercent, 0.0, showTrail, reduceMotion);
		}

		/** rootDistance is visual spacing only; no gesture thresholds or old radii are consumed. */
		public static Style fromLegacyFontSizes(int opacityPercent, int optionFontPercent, int targetFontPercent,
			double rootDistance, boolean showTrail, boolean reduceMotion) {
			return fromLegacyFontSizes(opacityPercent, opacityPercent, optionFontPercent, targetFontPercent,
				rootDistance, 1.0, showTrail, reduceMotion);
		}

		/**
		 * Full form with independent backdrop and target-frame opacities. Font
		 * percentages stay in their persisted units: the option percentage keeps
		 * the radial base scale, and the target percentage is an actual text
		 * scale. This compatibility form keeps the baseline submenu radius scale.
		 */
		public static Style fromLegacyFontSizes(int opacityPercent, int targetOpacityPercent, int optionFontPercent,
			int targetFontPercent, double rootDistance, boolean showTrail, boolean reduceMotion) {
			return fromLegacyFontSizes(opacityPercent, targetOpacityPercent, optionFontPercent, targetFontPercent,
				rootDistance, 1.0, showTrail, reduceMotion);
		}

		/** Full form including the frozen non-root submenu radius scale. */
		public static Style fromLegacyFontSizes(int opacityPercent, int targetOpacityPercent, int optionFontPercent,
			int targetFontPercent, double rootDistance, double submenuRadiusScale,
			boolean showTrail, boolean reduceMotion) {
			return new Style(opacityPercent, targetOpacityPercent,
				WheelLabelLayout.BASE_TEXT_SCALE * optionFontPercent / 100.0,
				targetFontPercent / 100.0, rootDistance, submenuRadiusScale, showTrail, reduceMotion);
		}

		public static Style fromLegacyFontSizes(int opacityPercent, int targetOpacityPercent, int optionFontPercent,
			int targetFontPercent, double rootDistance, double submenuRadiusScale,
			boolean showTrail, boolean reduceMotion, int trailLength, int trailOpacityPercent) {
			return new Style(opacityPercent, targetOpacityPercent,
				WheelLabelLayout.BASE_TEXT_SCALE * optionFontPercent / 100.0,
				targetFontPercent / 100.0, rootDistance, submenuRadiusScale, showTrail, reduceMotion, trailLength, trailOpacityPercent);
		}

		/** Compatibility form keeps the non-high-contrast guide treatment. */
		public static Style fromLegacyFontSizes(int opacityPercent, int targetOpacityPercent, int optionFontPercent,
			int targetFontPercent, double rootDistance, double submenuRadiusScale,
			boolean showTrail, boolean reduceMotion, int trailLength, int trailOpacityPercent,
			double inventoryMaxWidthFraction, double inventoryMaxHeightFraction) {
			return fromLegacyFontSizes(opacityPercent, targetOpacityPercent, optionFontPercent, targetFontPercent,
				rootDistance, submenuRadiusScale, showTrail, reduceMotion, trailLength, trailOpacityPercent,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, false);
		}

		/** Native full form: every value is resolved once by the press-time caller. */
		public static @NotNull Style fromLegacyFontSizes(int opacityPercent, int targetOpacityPercent, int optionFontPercent,
			int targetFontPercent, double rootDistance, double submenuRadiusScale,
			boolean showTrail, boolean reduceMotion, int trailLength, int trailOpacityPercent,
			double inventoryMaxWidthFraction, double inventoryMaxHeightFraction, boolean highContrastEnabled) {
			return fromLegacyFontSizes(opacityPercent, targetOpacityPercent, optionFontPercent, targetFontPercent,
				rootDistance, submenuRadiusScale, showTrail, reduceMotion, trailLength, trailOpacityPercent,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, highContrastEnabled, false);
		}

		/** Native full form including the frozen system-cursor choice. */
		public static @NotNull Style fromLegacyFontSizes(int opacityPercent, int targetOpacityPercent, int optionFontPercent,
			int targetFontPercent, double rootDistance, double submenuRadiusScale,
			boolean showTrail, boolean reduceMotion, int trailLength, int trailOpacityPercent,
			double inventoryMaxWidthFraction, double inventoryMaxHeightFraction, boolean highContrastEnabled,
			boolean systemCursorActive) {
			return new Style(opacityPercent, targetOpacityPercent,
				WheelLabelLayout.BASE_TEXT_SCALE * optionFontPercent / 100.0,
				targetFontPercent / 100.0, rootDistance, submenuRadiusScale, showTrail, reduceMotion, trailLength, trailOpacityPercent,
				inventoryMaxWidthFraction, inventoryMaxHeightFraction, highContrastEnabled, systemCursorActive);
		}
	}

	record VisualKey(String kind, String owner, String entry) {}
	sealed interface Paint permits NodePaint, PanelPaint, RowPaint, HeaderPaint, FooterPaint, ChromePaint,
		SectorPaint, InventorySidePaint, InventoryBackSectorPaint, InventorySelectionPaint, InventoryRailPaint,
		GuidePaint, TrailPaint, LinkPaint, IceShards {}
	/** Frame-only decorations: neither the cover nor its burst is a transition target. */
	record IceCover(SpatialController.BackFreeze freeze, double melt) {}
	record IceShards(NodeLayout frame, long ageMillis) implements Paint {}
	/** Immutable prior-frame visual history, painted once below every text-bearing surface. */
	record TrailPaint(List<SpatialController.Point> points) implements Paint {
		TrailPaint { points = List.copyOf(points); }
	}
	/** Current menu origin and frozen circle boundary for the active follower's connector. */
	record Follower(double originX, double originY, double deadzone) {}
	/**
	 * One node's paint payload. {@code targetDetail} is the caller-resolved
	 * external name preview, or {@code null} for a title-only node. The Precise
	 * menu's shared {@code maxExtent} is the preview wrapping cell, retained even
	 * for disabled slots, Back and exit paint; an infinite extent means the node
	 * has no external preview budget, as on ordinary menus. Back's progress
	 * follows its active dwell, independently of the node's selected appearance.
	 * Branch paint uses the owning menu's center before canvas rebases or pan.
	 * Detached data keeps that center and its last painted coverage, not its direction.
	 */
	record NodePaint(SpatialController.ChoiceView choice, @Nullable Component label, @Nullable Component targetDetail,
		boolean selected, double maxExtent, @Nullable Follower follower,
		double ownerX, double ownerY, double progressCoverage, @Nullable WheelBranchTitle branchTitle,
		@Nullable IceCover ice) implements Paint {

		NodePaint(SpatialController.ChoiceView choice, @Nullable Component label, @Nullable Component targetDetail,
			boolean selected, double maxExtent, @Nullable Follower follower,
			double ownerX, double ownerY, double progressCoverage, @Nullable WheelBranchTitle branchTitle) {
			this(choice, label, targetDetail, selected, maxExtent, follower, ownerX, ownerY, progressCoverage, branchTitle, null);
		}

		NodePaint(SpatialController.ChoiceView choice, @Nullable Component label, @Nullable Component targetDetail,
			boolean selected, double maxExtent, @Nullable Follower follower) {
			this(choice, label, targetDetail, selected, maxExtent, follower,
				follower == null ? 0.0 : follower.originX(), follower == null ? 0.0 : follower.originY(),
				WheelBranchProgress.REST, null);
		}

		NodePaint(SpatialController.ChoiceView choice, @Nullable Component label, @Nullable Component targetDetail,
			boolean selected, double maxExtent) {
			this(choice, label, targetDetail, selected, maxExtent, null);
		}

		NodePaint(SpatialController.ChoiceView choice, @Nullable Component label, @Nullable Component targetDetail,
			boolean selected) {
			this(choice, label, targetDetail, selected, Double.POSITIVE_INFINITY);
		}

		/** Compatibility form for callers that predate the target detail. */
		NodePaint(SpatialController.ChoiceView choice, @Nullable Component label, boolean selected) {
			this(choice, label, null, selected);
		}

		boolean hasDetail() {
			return targetDetail != null && !SpatialTargetDetailText.limit(targetDetail).getString().isBlank();
		}

		boolean drawsBackProgress() {
			return progressCoverage > 0 && choice.back() && !choice.disabled() && !choice.reserved();
		}

		NodePaint withTitlePaint(@Nullable WheelBranchTitle direction, double coverage) {
			return withTitlePaint(direction, coverage, null);
		}

		NodePaint withTitlePaint(@Nullable WheelBranchTitle direction, double coverage, @Nullable IceCover cover) {
			if (direction == branchTitle && coverage == progressCoverage && cover == ice) return this;
			return new NodePaint(choice, label, targetDetail, selected, maxExtent, follower,
				ownerX, ownerY, coverage, direction, cover);
		}
	}
	/** Logical source retained with exit paint so a resize can remeasure, not scale, its content box. */
	record InventoryGeometry(@NotNull SpatialInventoryView view, @NotNull SpatialInventoryLayout layout,
		boolean listActive, SpatialInventoryMotion.@NotNull Frame motion, SpatialInventoryLayout.@NotNull ButtonSizes sizes,
		double restingProgress) {}
	record PanelPaint(double width, double height, double headerHeight, @Nullable InventoryGeometry geometry) implements Paint {
		PanelPaint(double width, double height, double headerHeight) { this(width, height, headerHeight, null); }
	}
	record RowPaint(SpatialInventoryView.@NotNull Row row, double width, double height, boolean selected,
		boolean grey, @Nullable Integer outlineColor, @Nullable InventoryGeometry geometry, int index, double fullAlpha) implements Paint {
		RowPaint(SpatialInventoryView.@NotNull Row row, double width, double height, boolean selected, boolean grey,
			@Nullable Integer outlineColor) {
			this(row, width, height, selected, grey, outlineColor, null, -1, 1.0);
		}
		RowPaint(SpatialInventoryView.@NotNull Row row, double width, double height, boolean selected, boolean grey) {
			this(row, width, height, selected, grey, null);
		}
		boolean partial() { return geometry != null && geometry.layout().visibleFraction(index) < 1.0; }
		boolean mapped() { return geometry != null && !geometry.view().free(); }
	}
	/** The moving row supplies the selection's identity and color, never its display pose. */
	@NotNullByDefault
	record InventorySelectionPaint(@NotNull RowPaint row) implements Paint {
		double width() { return row.width(); }
		double height() { return row.height(); }
		@Nullable Integer outlineColor() { return row.outlineColor(); }
	}
	/** Local stops and distances to the centers of the mirrored one-pixel strips. An empty panel has one strip below it. */
	@NotNullByDefault
	record InventoryRailPaint(double left, double right, double markX, double halfWidth,
		double frameY, double leftY, double rightY) implements Paint {}
	record HeaderPaint(double width, double height, @NotNull Component position, SpatialInventoryView.@NotNull Status status,
		@Nullable InventoryGeometry geometry) implements Paint {
		HeaderPaint(double width, double height, String position, SpatialInventoryView.Status status) {
			this(width, height, Component.literal(position), status, null);
		}
	}
	record FooterPaint(double width, double height, boolean backLeft, boolean forwardAvailable,
		@Nullable InventoryGeometry geometry) implements Paint {}
	/** Navigation paint, never a fabricated radial choice, follower, or release candidate. */
	@NotNullByDefault
	sealed interface InventorySidePaint extends Paint permits InventoryBackPaint, InventoryIntentPaint {
		@NotNull Component label();
		@NotNull NodeLayout frame();
		boolean focused();
		double progressCoverage();
		@NotNull InventoryGeometry geometry();
		@NotNull InventorySidePaint withProgressCoverage(double coverage);
		default double width() { return frame().width(); }
		default double height() { return frame().height(); }
	}
	@NotNullByDefault
	record InventoryBackPaint(@NotNull Component label, @NotNull NodeLayout frame, SpatialInventoryView.@NotNull BackAffordance back,
		double progressCoverage, @NotNull InventoryGeometry geometry) implements InventorySidePaint {
		@Override public boolean focused() { return back.focused(); }
		@Override public @NotNull InventoryBackPaint withProgressCoverage(double coverage) {
			return coverage == progressCoverage ? this : new InventoryBackPaint(label, frame, back, coverage, geometry);
		}
	}
	@NotNullByDefault
	record InventoryIntentPaint(@NotNull Component label, @NotNull NodeLayout frame, boolean focused,
		double progressCoverage, @NotNull WheelBranchTitle branchTitle, @NotNull InventoryGeometry geometry) implements InventorySidePaint {
		@Override public @NotNull InventoryIntentPaint withProgressCoverage(double coverage) {
			return coverage == progressCoverage ? this : new InventoryIntentPaint(label, frame, focused, coverage, branchTitle, geometry);
		}
	}
	/** Outward-facing 180-degree underlay with its own wheel-opacity/background transition. */
	record InventoryBackSectorPaint(double radius, double startDegrees, InventoryGeometry geometry) implements Paint {
		double spanDegrees() { return 180.0; }
	}
	record ChromePaint(SpatialController.Snapshot snapshot, boolean pointerHidden) implements Paint {
		ChromePaint(SpatialController.Snapshot snapshot) { this(snapshot, false); }
	}
	record LinkPaint(List<SpatialController.MenuView> menus) implements Paint {}
	record SectorPaint(SpatialController.ChoiceView choice, double radius) implements Paint {}
	/** One straight guide stroke relative to its menu origin. */
	record GuideLine(double x1, double y1, double x2, double y2) {}
	/**
	 * Centre guides of one radial menu: one shared-boundary divider per adjacent
	 * pair whose end and start meet, the closed circle at the frozen deadzone
	 * radius and, for the active menu, a concentric closed circle at the frozen
	 * entry stroke when that radius differs, the distance threshold for a
	 * qualified turn into a branch; an inactive ancestor supplies only the
	 * deadzone radius. Painted at the menu origin and following only the menu's
	 * transition fade, never the wheel or target opacity preference.
	 */
	record GuidePaint(@Unmodifiable List<GuideLine> boundaries, double deadzoneRadius, double strokeRadius,
		@Nullable @Unmodifiable List<GuideLine> explicitCircle) implements Paint {
		GuidePaint {
			boundaries = List.copyOf(boundaries);
			if (explicitCircle != null) explicitCircle = List.copyOf(explicitCircle);
		}

		GuidePaint(List<GuideLine> boundaries, List<GuideLine> circle) {
			this(boundaries, 0.0, 0.0, circle);
		}

		GuidePaint(List<GuideLine> boundaries, double deadzoneRadius) {
			this(boundaries, deadzoneRadius, 0.0, null);
		}

		GuidePaint(List<GuideLine> boundaries, double deadzoneRadius, double strokeRadius) {
			this(boundaries, deadzoneRadius, strokeRadius, null);
		}

		/**
		 * Closed circle at the frozen deadzone radius. Runtime keys store just the
		 * radius; tessellate only when paint needs the chords.
		 */
		@Unmodifiable List<GuideLine> circle() {
			return explicitCircle != null ? explicitCircle : circleSegments(deadzoneRadius);
		}

		/**
		 * Closed circle at the frozen entry stroke. Only the active menu supplies a
		 * distinct stroke radius; a missing stroke, or one that coincides with the
		 * deadzone radius, adds no second ring because the one circle already marks
		 * that shared boundary.
		 */
		@Unmodifiable List<GuideLine> strokeCircle() {
			return strokeRadius > 0.0 && strokeRadius != deadzoneRadius
				? circleSegments(strokeRadius) : List.of();
		}
	}

	/**
	 * Default radial label contract: {@link SpatialController.ChoiceView#label()}
	 * is a localization key. Callers whose labels are literal text pass their own
	 * resolver to the overloaded {@code draw}; this renderer never infers a
	 * label's kind from spaces, dots, or any other content heuristic.
	 */
	public static final Function<SpatialController.ChoiceView, Component> TRANSLATION_KEY_LABELS =
		choice -> choice.label() == null || choice.label().isBlank()
			? Component.empty()
			: Component.translatable(choice.label());

	/**
	 * Actual displayed selected-row geometry in ABSOLUTE GUI coordinates,
	 * including the current rigid view translation, not controller coordinates.
	 * Subtracting guiHeight / 2 yields the displayed row position relative to
	 * the current view center (the active menu origin), not the gesture origin.
	 * Scale combines the panel transition and local row scale. Width already
	 * includes both, not the stationary selection frame. Outgoing rows return NONE.
	 */
	@NotNullByDefault
	public record RowLayout(double centerY, double width, double scale) {

		public static final @NotNull RowLayout NONE = new RowLayout(Double.NaN, 0.0, 0.0);

		public RowLayout(double centerY, double width) { this(centerY, width, 1.0); }

		public boolean isPresent() {
			return !Double.isNaN(centerY);
		}

		public double controllerY(double guiHeight) {
			return centerY - guiHeight / 2.0;
		}
	}

	/** Title-only frame bounds; the optional name preview has its own paint geometry. */
	record NodeLayout(double width, double height, double titleScale, @Nullable DetailLayout detail) {
		int left() { return (int) Math.round(-width / 2.0); }
		int top() { return (int) Math.round(-height / 2.0); }
		int right() { return (int) Math.round(width / 2.0); }
		int bottom() { return (int) Math.round(height / 2.0); }
		double titleTop(int lineHeight) { return -lineHeight * titleScale / 2.0; }
		double detailScale() { return detail == null ? 0.0 : detail.scale(); }
	}

	/** Each wrapped line is centered independently, with no background, border or frame clipping. */
	record DetailLine(FormattedText text, double width) {
		double left(double scale) { return -width * scale / 2.0; }
	}

	record DetailLayout(Component text, List<DetailLine> lines, double scale, double top, double height) {
		double width() { return lines.stream().mapToDouble(line -> line.width() * scale).max().orElse(0.0); }
		double left() { return -width() / 2.0; }
		double right() { return width() / 2.0; }
		double bottom() { return top + height; }
	}

	/**
	 * Historical single-line node bounds: the title at its own scale with the
	 * existing minimum floors. Ordinary nodes without a detail line keep this
	 * form, so their established appearance is unchanged.
	 */
	static NodeLayout nodeLayout(double titleWidth, int lineHeight, double optionScale) {
		double width = Math.max(MIN_BOX_WIDTH, titleWidth * optionScale + NODE_TEXT_INSET * 2.0);
		double height = Math.max(BOX_HEIGHT, lineHeight * optionScale + NODE_VERTICAL_PADDING);
		return new NodeLayout(width, height, optionScale, null);
	}

	/**
	 * Production planning seam: every title uses the ordinary natural single-line
	 * bounds. Only the external name preview consumes the menu's finite cell, so
	 * a candidate name can never resize, shrink or clip the title frame above it.
	 */
	static NodeLayout nodeLayout(NodePaint node, ToIntFunction<FormattedText> widths, int lineHeight, Style style,
		StringSplitter splitter) {
		Component label = nodeLabel(node.choice(), node.label());
		NodeLayout layout = nodeLayout(widths.applyAsInt(label), lineHeight, style.optionTextScale());
		if (node.targetDetail() == null) return layout;
		Component text = SpatialTargetDetailText.limit(node.targetDetail());
		if (text.getString().isBlank()) return layout;
		double scale = style.inventoryTextScale();
		List<FormattedText> lines = detailLines(text, node.maxExtent(), scale, splitter);
		if (Double.isFinite(node.maxExtent()) && !lines.isEmpty()) {
			// Width uses the full cell, not the title inset. Its vertical budget
			// includes the rounded title frame and the gap: budgeting only the
			// preview height lets its lower lines paint over a sibling frame.
			// Fit before rewrapping, retaining every capped glyph and the floor.
			double floor = Math.min(scale, WheelLabelLayout.BASE_TEXT_SCALE);
			double availableHeight = Math.max(0.0, node.maxExtent() - (layout.bottom() - layout.top()) - NODE_DETAIL_GAP);
			scale = Math.min(scale, Math.max(floor, availableHeight / (lineHeight * lines.size())));
			lines = detailLines(text, node.maxExtent(), scale, splitter);
		}
		List<DetailLine> measured = lines.stream().map(line -> new DetailLine(line, widths.applyAsInt(line))).toList();
		return new NodeLayout(layout.width(), layout.height(), layout.titleScale(),
			new DetailLayout(text, measured, scale, layout.bottom() + NODE_DETAIL_GAP, lineHeight * scale * lines.size()));
	}

	private static List<FormattedText> detailLines(Component text, double width, double scale, StringSplitter splitter) {
		int limit = Double.isFinite(width) ? Math.max(1, (int) Math.floor(width / scale)) : Integer.MAX_VALUE;
		return splitter.splitLines(text, limit, net.minecraft.network.chat.Style.EMPTY);
	}

	/**
	 * Shared external preview wrapping cell for every node of the Precise branch.
	 * The adjacent chord of the six equal slots including Back bounds that cell;
	 * title frames keep the ordinary natural single-line bounds and are not
	 * measured against it.
	 */
	private static double preciseNodeExtentBudget(double baseRadius) {
		double chord = 2.0 * baseRadius * Math.sin(Math.PI / PRECISE_SLOT_COUNT);
		return Math.max(MIN_BOX_WIDTH, PRECISE_NODE_EXTENT_FRACTION * chord);
	}

	/**
	 * Hard disposal for a screen/world/connection discontinuity. For a smooth
	 * normal exit pass an inactive frame instead and continue drawing its tail.
	 */
	public static void reset() {
		SHARED.reset();
	}

	public static boolean isAnimating() {
		return SHARED.isAnimating();
	}

	/**
	 * Paints the active radial snapshot using the default localization-key label
	 * contract ({@link #TRANSLATION_KEY_LABELS}). An inactive snapshot fades out.
	 *
	 * @param partialTick reserved for the caller's own frame interpolation; node
	 *                    smoothing uses monotonic elapsed time instead
	 */
	public static void draw(GuiGraphics guiGraphics, SpatialController.Snapshot snapshot, float partialTick) {
		draw(guiGraphics, snapshot, partialTick, TRANSLATION_KEY_LABELS);
	}

	/**
	 * Paints the active radial snapshot with a caller-supplied label resolver.
	 * Inventory display names must be resolved as literal text by their caller;
	 * this renderer applies no name heuristic.
	 *
	 * @param labelResolver maps each choice to its display component; a null
	 *                      resolver falls back to {@link #TRANSLATION_KEY_LABELS}
	 */
	public static void draw(
		GuiGraphics guiGraphics,
		SpatialController.Snapshot snapshot,
		float partialTick,
		Function<SpatialController.ChoiceView, Component> labelResolver
	) {
		draw(guiGraphics, snapshot, partialTick, labelResolver, System.nanoTime());
	}

	/**
	 * Radial-only compatibility entry point. Native integration should use
	 * drawFrame once per HUD frame so radial/list mode switches share one cache.
	 */
	public static void draw(
		GuiGraphics guiGraphics,
		SpatialController.Snapshot snapshot,
		float partialTick,
		Function<SpatialController.ChoiceView, Component> labelResolver,
		long nowNanos
	) {
		drawFrame(guiGraphics, snapshot, null, labelResolver, Style.NATIVE, nowNanos);
	}

	/**
	 * Compatibility projection without a viewport in its snapshot. It shows the
	 * caller's entire remaining window rather than inventing a nine-row viewport.
	 * Native callers should pass their model to inventoryView or construct a view
	 * explicitly, then use drawFrame with the configured style and one clock.
	 *
	 * @param itemIds optional row key to item id map for real item textures;
	 *                missing or unresolvable ids render no icon
	 */
	public static RowLayout drawInventoryList(
		GuiGraphics guiGraphics,
		InventoryListModel.Snapshot snapshot,
		Map<String, String> itemIds,
		float partialTick
	) {
		SpatialInventoryView view = snapshot == null ? null : inventoryView("legacy-list", snapshot,
			Math.max(1, snapshot.entries().size()), itemIds,
			SpatialInventoryView.Status.fromName(snapshot.status().name()));
		return drawFrame(guiGraphics, null, view, null, Style.NATIVE, System.nanoTime());
	}

	/** Projection preserving the list owner's viewport, ordering and selection. */
	public static SpatialInventoryView inventoryView(String listKey, InventoryListModel model,
		Map<String, String> itemIds, SpatialInventoryView.Status status) {
		return inventoryView(listKey, model, itemIds, null, status);
	}

	/**
	 * Projection preserving the list owner's viewport, ordering and selection
	 * with each row's server-bounded encoded display value. Both maps are keyed
	 * by row key; a missing entry keeps the native registry-name fallback.
	 */
	public static SpatialInventoryView inventoryView(String listKey, InventoryListModel model,
		Map<String, String> itemIds, Map<String, String> displayJson, SpatialInventoryView.Status status) {
		return inventoryView(listKey, model.snapshot(), model.visibleRows(), itemIds, displayJson, status);
	}

	public static SpatialInventoryView inventoryView(String listKey, InventoryListModel.Snapshot snapshot,
		int visibleRows, Map<String, String> itemIds, SpatialInventoryView.Status status) {
		return inventoryView(listKey, snapshot, visibleRows, itemIds, null, status);
	}

	public static @NotNull SpatialInventoryView inventoryView(@NotNull String listKey, InventoryListModel.@NotNull Snapshot snapshot,
		int visibleRows, @Nullable Map<@NotNull String, @Nullable String> itemIds,
		@Nullable Map<@NotNull String, @Nullable String> displayJson, SpatialInventoryView.@NotNull Status status) {
		@NotNull @Unmodifiable List<SpatialInventoryView.@NotNull Row> rows = snapshot.entries().stream().map((InventoryListModel.@NotNull Entry entry) ->
			new SpatialInventoryView.Row(entry.key(), entry.label(), entry.count(),
				itemIds == null ? null : itemIds.get(entry.key()),
				displayJson == null ? null : displayJson.get(entry.key()),
				SpatialInventoryView.Status.fromName(entry.quality())))
			.toList();
		return new SpatialInventoryView(listKey, snapshot.open(), rows, snapshot.selectedIndex(), snapshot.windowStart(),
			visibleRows, snapshot.direction().back() == InventoryListModel.Side.LEFT, status, snapshot.axisX(), snapshot.glideBaseY());
	}

	/**
	 * Paint once per frame. Pass only the radial menus/list that are presented in
	 * this mode (both may be supplied for a row-anchored submenu). Null/inactive
	 * inputs are an exit, not disposal. The active menu's origin is projected
	 * onto the GUI center by one rigid view translation; an inactive frame keeps
	 * the last displayed translation for the exit tail. No target acquisition or
	 * sends occur.
	 */
	public static RowLayout drawFrame(GuiGraphics graphics, SpatialController.Snapshot radial,
		SpatialInventoryView inventory, Function<SpatialController.ChoiceView, Component> labels,
		Style style, long nowNanos) {
		return drawFrame(graphics, radial, inventory, labels, null, style, nowNanos);
	}

	/**
	 * Paint once per frame with an independent external-name resolver. The detail
	 * resolver is applied to every presented choice exactly once per frame and
	 * its component is retained in the node's paint payload, so an exit tail
	 * keeps the detail it was painted with and no live lookup happens while the
	 * overlay is only animating out. A null resolver omits the preview.
	 */
	public static RowLayout drawFrame(GuiGraphics graphics, SpatialController.Snapshot radial,
		SpatialInventoryView inventory, Function<SpatialController.ChoiceView, Component> labels,
		Function<SpatialController.ChoiceView, Component> details, Style style, long nowNanos) {
		return SHARED.drawFrame(graphics, radial, inventory, labels, details, style, nowNanos);
	}

	/**
	 * Controller-space origin of the currently active (last) menu, or null when
	 * no menu is presented. The rigid view translation is its negation.
	 */
	static SpatialController.Point activeOrigin(SpatialController.Snapshot radial) {
		if (radial == null || !radial.active() || radial.menus().isEmpty()) {
			return null;
		}
		return radial.menus().getLast().origin();
	}

	/** An empty list menu is distinct from the radial menu of its retained row. */
	private static boolean activeInventoryList(SpatialController.@Nullable Snapshot radial, @Nullable SpatialInventoryView inventory) {
		return inventory != null && inventory.open() && radial != null && radial.active() && !radial.menus().isEmpty()
			&& radial.menus().getLast().choices().isEmpty();
	}

	/** System-cursor mode owns the pointer and never records or paints the virtual trail. */
	private static boolean trailsEnabled(@NotNull Style style) {
		return style.showTrail() && !style.systemCursorActive();
	}

	/**
	 * Samples the single rigid view translation for one frame. An active origin
	 * re-aims the offset at its negation and samples it; a null origin (inactive
	 * radial, or no presented menu) leaves the last sample in place, so the exit
	 * tail keeps its translation instead of snapping back to the GUI center.
	 */
	static void sampleViewOffset(SpatialViewOffset offset, SpatialController.Point activeOrigin,
		long nowNanos, boolean reduceMotion) {
		if (activeOrigin == null) {
			return;
		}
		offset.centerOn(activeOrigin.x(), activeOrigin.y(), nowNanos, reduceMotion);
		offset.sample(nowNanos);
	}

	/** Only the vanilla Gui.render HEAD hook is known to run outside drawManaged. */
	@org.jetbrains.annotations.NotNullByDefault
	public enum FrameEntry { UNKNOWN, UNMANAGED_HUD_HEAD }

	/** Per-native-session render state, main-thread confined and finitely retained. */
	public static final class Session {
		private final Supplier<@Nullable Font> fontSource;
		/** A host font or metric callback can synchronously dispose this session. */
		private long generation;
		private final SpatialItemIconRenderer.Observations itemIcons = new SpatialItemIconRenderer.Observations();

		public Session() { this(SpatialOverlayRenderer::font); }
		public Session(Supplier<@Nullable Font> fontSource) { this.fontSource = fontSource; }

		private Set<String> paintedChoiceIds = Set.of();
		/** Current active nodes whose visible paint completed successfully, never detached exit nodes. */
		public Set<String> paintedChoiceIds() { return paintedChoiceIds; }
		private boolean paintedActiveFrame;
		/** Whether the latest drawFrame completed visible paint for the presented active page itself, not ancestors, exits, or chrome. */
		public boolean paintedActiveFrame() { return paintedActiveFrame; }
		private final @NotNull SpatialOverlayTransitions<@NotNull VisualKey, @NotNull Paint> transitions =
			new SpatialOverlayTransitions<>(TRANSITION_NANOS, TRANSITION_CAPACITY, APPEARANCE_SCALE, true);
		private final SpatialViewOffset viewOffset = new SpatialViewOffset(TRANSITION_NANOS);
		private final @NotNull SpatialInventoryMotion inventoryMotion = new SpatialInventoryMotion(TRANSITION_NANOS, TRANSITION_CAPACITY);
		private @Nullable String lastInventoryKey;
		private final SpatialVisualTrail<VisualKey> trail = new SpatialVisualTrail<>(TRANSITION_NANOS);
		private final SpatialLabelAvoidance labelAvoidance = new SpatialLabelAvoidance();
		private final WheelBranchProgress branchProgress = new WheelBranchProgress(TRANSITION_CAPACITY);
		/** Last successfully submitted visible frozen title, in projected GUI space. */
		private record FrozenTitle(SpatialController.BackFreeze freeze, NodeLayout frame,
			double x, double y, double scale, double alpha) {}
		private @Nullable FrozenTitle frozenTitle;
		private long iceMillis;
		/** Only admitted, non-resting last paint values; detached values travel in transition payloads. */
		private final Map<VisualKey, Double> branchLengths = new LinkedHashMap<>();
		/** Branch owner centers share the same GUI-center rebases as the transition poses. */
		private double geometryShiftX, geometryShiftY;
		private GuideStrokeRaster.@Nullable Cache centerGuideStrokes;
		private SpatialController.Viewport publishedViewport;
		/** A row menu can temporarily constrain the pan used for paint, not its input sample. */
		private SpatialController.@Nullable Viewport paintedItemViewport;
		/** One prior geometry sample, not a second animation/history or an input baseline. */
		private @Nullable FrameGeometry frameGeometry;

		private record FreeListAnchor(@NotNull String owner, double forwardX, double baseY) {}

		private record FrameGeometry(double width, double height, @Nullable String itemMenu, SpatialController.@Nullable Point itemOrigin,
			SpatialInventoryLayout.@NotNull Metrics inventoryMetrics, @Nullable FreeListAnchor freeList, double retainedPanelY) {
			boolean relayoutFrom(@Nullable FrameGeometry previous) {
				return previous != null && (width != previous.width || height != previous.height
					|| !inventoryMetrics.equals(previous.inventoryMetrics)
					|| itemMenu != null && (itemMenu.equals(previous.itemMenu) && !itemOrigin.equals(previous.itemOrigin)
						|| Math.abs(retainedPanelY - previous.retainedPanelY) > 1.0e-9));
			}
		}

		/** Interaction-frame preparation only: sample the pan once, then paint this immutable projection. */
		public SpatialController.Viewport prepareViewport(SpatialController.Snapshot radial, int width, int height,
			Style style, long nowNanos) {
			sampleViewOffset(viewOffset, activeOrigin(radial), nowNanos, style.reduceMotion());
			publishedViewport = new SpatialController.Viewport(width, height, viewOffset.x(), viewOffset.y());
			return publishedViewport;
		}

		/** Navigation in that frame re-aims from the sample, without sampling the pan twice. */
		public SpatialController.Viewport retargetViewport(SpatialController.Snapshot radial, Style style, long nowNanos) {
			var origin = activeOrigin(radial);
			if (origin != null) viewOffset.centerOn(origin.x(), origin.y(), nowNanos, style.reduceMotion());
			publishedViewport = new SpatialController.Viewport(publishedViewport.width(), publishedViewport.height(), viewOffset.x(), viewOffset.y());
			return publishedViewport;
		}

		/** Resize/move/release do not advance the animation clock. */
		public SpatialController.Viewport lastViewport(int width, int height) {
			return new SpatialController.Viewport(width, height,
				publishedViewport == null ? viewOffset.x() : publishedViewport.viewX(),
				publishedViewport == null ? viewOffset.y() : publishedViewport.viewY());
		}

		/** Freeze the displayed offset for the detached exit while taking dimensions from the current window. */
		public SpatialController.@NotNull Viewport exitViewport(int width, int height) {
			SpatialController.@Nullable Viewport painted = paintedItemViewport;
			return painted == null ? lastViewport(width, height)
				: new SpatialController.Viewport(width, height, painted.viewX(), painted.viewY());
		}

		public void reset() {
			generation++;
			itemIcons.clear();
			transitions.clear();
			inventoryMotion.clear();
			lastInventoryKey = null;
			trail.clear();
			labelAvoidance.clear();
			branchProgress.clear();
			branchLengths.clear();
			frozenTitle = null;
			geometryShiftX = geometryShiftY = 0.0;
			viewOffset.clear();
			centerGuideStrokes = null;
			publishedViewport = null;
			paintedItemViewport = null;
			frameGeometry = null;
			paintedChoiceIds = Set.of();
			paintedActiveFrame = false;
		}

		/** Whether inactive frames still need painting/cleanup, not an input-active predicate. */
		public boolean isAnimating() {
			return !transitions.isEmpty();
		}

		public RowLayout drawFrame(GuiGraphics graphics, SpatialController.Snapshot radial,
			SpatialInventoryView inventory, Function<SpatialController.ChoiceView, Component> labels,
			Style style, long nowNanos) {
			return drawFrame(graphics, radial, inventory, labels, null, style, nowNanos);
		}

		public RowLayout drawFrame(GuiGraphics graphics, SpatialController.Snapshot radial,
			SpatialInventoryView inventory, Function<SpatialController.ChoiceView, Component> labels,
			Function<SpatialController.ChoiceView, Component> details, Style style, long nowNanos) {
			return drawFrame(graphics, radial, inventory, labels, details, style, nowNanos, null);
		}

		/** Paint the already-published projection without resampling pan or mutating interaction. */
		public RowLayout drawFrame(@Nullable GuiGraphics graphics, SpatialController.@Nullable Snapshot radial,
			@Nullable SpatialInventoryView inventory, @Nullable Function<SpatialController.ChoiceView, Component> labels,
			@Nullable Function<SpatialController.ChoiceView, Component> details, @Nullable Style style, long nowNanos,
			SpatialController.@Nullable Viewport viewport) {
			return drawFrame(graphics, radial, inventory, labels, details, style, nowNanos, viewport, FrameEntry.UNKNOWN);
		}

		public RowLayout drawFrame(@Nullable GuiGraphics graphics, SpatialController.@Nullable Snapshot radial,
			@Nullable SpatialInventoryView inventory, @Nullable Function<SpatialController.ChoiceView, Component> labels,
			@Nullable Function<SpatialController.ChoiceView, Component> details, @Nullable Style style, long nowNanos,
			SpatialController.@Nullable Viewport viewport, FrameEntry entry) {
			paintedChoiceIds = Set.of();
			paintedActiveFrame = false;
			if (radial == null || !radial.active()) frozenTitle = null;
			if (graphics == null || style == null) return RowLayout.NONE;
			long owner = generation;
			FramePainter painter;
			int width, height;
			try {
				@Nullable Font font = fontSource.get();
				if (font == null || owner != generation) return RowLayout.NONE;
				if (style.highContrastEnabled() && centerGuideStrokes == null) centerGuideStrokes = new GuideStrokeRaster.Cache();
				width = graphics.guiWidth();
				height = graphics.guiHeight();
				painter = nativePainter(new WheelQuadBatch(graphics, entry), font, centerGuideStrokes);
			} catch (RuntimeException | LinkageError | AssertionError failure) {
				throw WheelLayoutFailure.at(WheelLayoutFailure.Stage.FRAME, failure);
			}
			if (owner != generation) return RowLayout.NONE;
			return drawFrame(radial, inventory, labels, details, style, nowNanos, viewport, width, height, painter);
		}

		/** Headless production frame seam; successful paint and actual title visibility gate acknowledgement. */
		RowLayout drawFrame(SpatialController.@Nullable Snapshot radial, @Nullable SpatialInventoryView inventory,
			@Nullable Function<SpatialController.ChoiceView, @Nullable Component> labels,
			@Nullable Function<SpatialController.ChoiceView, @Nullable Component> details, Style style, long nowNanos,
			SpatialController.@Nullable Viewport viewport, double width, double height, FramePainter painter) {
			paintedChoiceIds = Set.of();
			paintedActiveFrame = false;
			var attempt = painter.attempt();
			attempt.begin();
			attempt.itemIcons = itemIcons;
			try {
				return paintFrame(radial, inventory, labels, details, style, nowNanos, viewport, width, height, painter, attempt);
			} catch (RuntimeException | LinkageError | AssertionError | java.util.ServiceConfigurationError failure) {
				attempt.failed(failure);
				throw failure;
			}
		}

		private RowLayout paintFrame(SpatialController.@Nullable Snapshot radial, @Nullable SpatialInventoryView inventory,
			@Nullable Function<SpatialController.ChoiceView, @Nullable Component> labels,
			@Nullable Function<SpatialController.ChoiceView, @Nullable Component> details, Style style, long nowNanos,
			SpatialController.@Nullable Viewport viewport, double width, double height, FramePainter painter, WheelRenderAttempt attempt) {
			long owner = generation;
			boolean activeFrame = radial != null && radial.active() || inventory != null && inventory.open();
			// Neither list shows a trail. Only Full Mapping replaces the pointer with a rail.
			boolean listActive = activeInventoryList(radial, inventory);
			boolean mappedList = listActive && !inventory.free() && inventory.retainedRowKey() == null;
			List<SpatialOverlayTransitions.Target<VisualKey, Paint>> targets = new ArrayList<>();
			boolean recordTrail = !style.systemCursorActive();
			if (recordTrail) trail.prepare(radial, style.trailLength(), nowNanos, style.reduceMotion());
			else trail.clear();
			@NotNull TrailPaint historicalTrail = new TrailPaint(recordTrail ? trail.points() : List.<SpatialController.Point>of());
			double guiWidth = viewport == null ? width : viewport.width();
			double guiHeight = viewport == null ? height : viewport.height();
			double centerX = guiWidth / 2.0;
			double centerY = guiHeight / 2.0;
			SpatialController.@Nullable Point origin = activeOrigin(radial);
			@Nullable String activeMenu = origin == null ? null : radial.menus().getLast().menuId();
			boolean inventoryPage = inventory != null && inventory.open() && (listActive || origin == null);
			@Nullable String inventoryListKey = inventoryPage ? inventory.listKey() : null;
			SpatialInventoryLayout.@NotNull Metrics metrics = SpatialInventoryLayout.measure(inventory, guiWidth, guiHeight,
				painter.lineHeight(), style.inventoryTextScale(), style.inventoryMaxWidthFraction(), style.inventoryMaxHeightFraction(),
				inventoryWidths(inventory, painter::width), attempt);
			@Nullable FreeListAnchor freeList = inventory != null && inventory.open() && inventory.free()
				? new FreeListAnchor(inventory.listKey(), inventory.axisX() + (inventory.backLeft() ? 0.5 : -0.5) * metrics.width(),
					inventory.glideBaseY()) : null;
			// Same-width discovery can change the occupied height or move the retained
			// key to another index without changing capacity or the menu's origin.
			boolean retaining = inventory != null && inventory.open() && inventory.retainedRowKey() != null;
			@NotNull FrameGeometry geometry = new FrameGeometry(guiWidth, guiHeight, retaining ? activeMenu : null, origin, metrics,
				freeList, inventory == null || !inventory.open() || inventory.free() ? Double.NaN
					: retaining ? metrics.layout(inventory, 0, 0).centerY() : inventory.glideBaseY());
			if (owner != generation) return RowLayout.NONE;
			attempt.plan(Stage.FRAME);
			boolean relayout = geometry.relayoutFrom(frameGeometry);
			if (frameGeometry != null && (guiWidth != frameGeometry.width() || guiHeight != frameGeometry.height())
				&& (origin != null || inventory != null && inventory.open())) {
				// Every cached pose is absolute GUI space. Rebase that entire pattern,
				// including detached stream/mode tails, before retargeting to the new
				// GUI center; otherwise an old panel/sector can use a different center.
				double dx = (guiWidth - frameGeometry.width()) / 2.0;
				double dy = (guiHeight - frameGeometry.height()) / 2.0;
				transitions.translateGeometry(dx, dy);
				geometryShiftX += dx;
				geometryShiftY += dy;
			}
			if (listActive && freeList != null && frameGeometry != null && frameGeometry.itemMenu() != null
				&& !frameGeometry.itemMenu().equals(activeMenu)) {
				// Free restores the panel immediately. Carry only its departing row menu
				// with the forward edge, leaving the shared pan and exit fade untouched.
				@Nullable FreeListAnchor previous = frameGeometry.freeList();
				@NotNull String departing = frameGeometry.itemMenu();
				if (previous != null && previous.owner().equals(freeList.owner()) && !previous.equals(freeList)) {
					transitions.translateGeometry(freeList.forwardX() - previous.forwardX(), freeList.baseY() - previous.baseY(),
						(@NotNull VisualKey key) -> departing.equals(key.owner()));
				}
			}
			frameGeometry = origin == null && (inventory == null || !inventory.open()) ? null : geometry;
			if (viewport == null) sampleViewOffset(viewOffset, origin, nowNanos, style.reduceMotion());
			double viewX = viewport == null ? viewOffset.x() : viewport.viewX();
			double viewY = viewport == null ? viewOffset.y() : viewport.viewY();
			double ownerOffsetX = geometryShiftX + viewX;
			double ownerOffsetY = geometryShiftY + viewY;
			@Nullable String listOwner = listActive && inventory.retainedRowKey() == null ? inventory.listKey() : null;
			@Nullable String listBackId = listOwner == null ? null : activeMenu + ":back";
			SpatialInventoryView.@Nullable Buttons buttons = listOwner == null ? null : inventory.buttons();
			boolean intentFocused = listOwner != null && !inventory.backAffordance().focused()
				&& (buttons != null ? buttons.intentIndex() >= 0 && buttons.intentFocused()
					: mappedList && inventory.forwardAvailable() && inventory.mapping().intentFocused());
			@Nullable String dwellFocus = intentFocused ? INVENTORY_INTENT
				: listActive ? (inventory.backAffordance().focused() ? listBackId : null)
				: activeMenu == null ? null : radial.menus().getLast().focusId();
			SpatialController.@Nullable DwellWindow dwell = intentFocused ? (buttons == null ? inventory.mapping().intentDwell() : buttons.intentDwell())
				: radial == null ? null : radial.dwellWindow();
			boolean hoverAllowed = radial == null || radial.hoverAllowed();
			// A button can change rows between paints. Never transfer a withdrawn dwell to the new candidate.
			branchProgress.begin(hoverAllowed ? radial : null, listOwner, dwellFocus, dwell, relayout, nowNanos,
				style.reduceMotion() || buttons != null);
			if (radial != null && radial.active()) {
				attempt.plan(Stage.NODE_LAYOUT);
				addRadial(targets, radial, labels == null ? TRANSLATION_KEY_LABELS : labels, details,
					centerX, centerY, orbitFor(Math.min(guiWidth, guiHeight)), style.rootDistance(), style.submenuRadiusScale(),
					geometryShiftX, geometryShiftY, branchLengths, mappedList);
			}
			if (inventory != null && inventory.open()) {
				attempt.plan(Stage.INVENTORY_LAYOUT);
				addInventory(targets, inventory, geometry.inventoryMetrics(), painter, style, centerX, centerY,
					listActive, intentFocused, hoverAllowed, inventoryMotion, nowNanos);
			} else {
				inventoryMotion.clear();
			}
			attempt.plan(Stage.NODE_LAYOUT);
			avoidLabels(targets, radial, inventory, centerX, centerY, style, painter);
			if (owner != generation) return RowLayout.NONE; // do not repopulate cleared animation history
			attempt.plan(Stage.FRAME);
			@Nullable VisualKey desiredOwner = targets.stream().filter(target -> target.data() instanceof NodePaint node && node.follower() != null)
				.map(SpatialOverlayTransitions.Target::key).findFirst().orElse(null);
			List<SpatialOverlayTransitions.State<VisualKey, Paint>> states = new ArrayList<>(
				// Radius/font payloads and logical guides/rays already use this frame's
				// geometry. Commit every presented layout anchor on a resize or item
				// clearance relayout in the same update; easing old anchors separately
				// would let a new sector or Back frame cover the still-old panel.
				// The shared pan and all non-position channels keep their transitions.
				transitions.update(targets, nowNanos, style.reduceMotion(), relayout));
			if (inventory != null && inventory.open()) {
				lastInventoryKey = inventory.listKey();
				states.removeIf((SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state) -> {
					if (state.present() || !(state.data() instanceof InventorySidePaint || state.data() instanceof InventoryBackSectorPaint))
						return false;
					boolean withdrawn = state.key().owner().equals(inventory.listKey())
						&& (retaining || state.data() instanceof InventoryIntentPaint);
					if (!inventory.free() && !withdrawn) return false;
					// Neither a hidden control nor a revoked intent can survive into an item menu or its detached close.
					transitions.discardExit(state.key());
					return true;
				});
			}
			expandInventoryPanels(states, lastInventoryKey, guiWidth, guiHeight, painter, style, attempt);
			// Links share chrome's detached geometry/fade but live below all text.
			var linkSource = states.stream().filter(state -> state.data() instanceof ChromePaint).findFirst().orElse(null);
			if (linkSource != null && ((ChromePaint) linkSource.data()).snapshot().menus().size() > 1)
				states.add(new SpatialOverlayTransitions.State<>(new VisualKey("links", "radial", ""),
					linkSource.x(), linkSource.y(), linkSource.scale(), linkSource.alpha(), linkSource.present(),
					new LinkPaint(((ChromePaint) linkSource.data()).snapshot().menus()), 0.0));
			// Share chrome's finite fade/projection, not its payload or topmost paint rank.
			// No second history or transition-cache entry is needed, even at capacity.
			if (trailsEnabled(style) && style.trailOpacityPercent() > 0 && !historicalTrail.points().isEmpty()
				&& !listActive) {
				var chrome = states.stream().filter(state -> state.data() instanceof ChromePaint).findFirst().orElse(null);
				if (chrome != null) states.add(new SpatialOverlayTransitions.State<>(new VisualKey("trail", "radial", ""),
					chrome.x(), chrome.y(), chrome.scale(), chrome.alpha(), chrome.present(), historicalTrail,
					chrome.backgroundAlpha()));
			}
			@Nullable IceCover ice = sampleIce(states, radial, activeMenu, nowNanos, style.reduceMotion());
			@Nullable FrozenTitle paintedIce = null;
			SpatialController.Point trailOrigin = trailOrigin(states, viewport, centerX, centerY, viewX, viewY);
			if (origin == null && transitions.isEmpty()) {
				// The exit tail is gone: hard-reset so a later session starts centered.
				viewOffset.clear();
				lastInventoryKey = null;
				publishedViewport = null;
				paintedItemViewport = null;
				trail.clear();
				labelAvoidance.clear();
				geometryShiftX = geometryShiftY = 0.0;
			}
			RowLayout selected = RowLayout.NONE;
			Set<String> painted = new HashSet<>();
			@NotNull List<@NotNull VisualKey> visibleTitles = new ArrayList<>();
			boolean hidePointer = style.systemCursorActive();
			SpatialController.@Nullable Point followerPoint = null;
			@Nullable Map<VisualKey, NodePaint> branchCommits = null;
			boolean underlayBatch = false;
			boolean started = false;
			boolean paintedFrame = false;
			boolean activePagePainted = false;
			for (SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state :
				states.stream().sorted(Comparator.comparingInt(value -> paintRank(value, activeMenu))).toList()) {
				attempt.plan(Stage.FRAME);
				@NotNull Paint data = state.data();
				boolean activeTitle = state.present() && state.key().owner().equals(activeMenu);
				@Nullable String progressId = null;
				double displayX = state.x() + viewX, displayY = state.y() + viewY;
				if (data instanceof NodePaint node && node.choice().canEnter()) {
					// An ancestor presents only the entry proved open by the next layer.
					// Zero is frozen in the transition payload, including breadcrumbs and detached exits.
					double coverage = !state.present() || node.progressCoverage() == 0 ? node.progressCoverage()
						: activeTitle ? branchProgress.coverage(node.choice().id()) : 1.0;
					if (activeTitle && coverage > 0) progressId = node.choice().id();
					// Even an exit can cross an axis as it heads back to its entry pose.
					// Use its frozen menu center, projected exactly like this frame's title.
					WheelBranchTitle direction = WheelBranchTitle.awayFrom((float) displayX, (float) displayY,
						(float) (node.ownerX() + ownerOffsetX), (float) (node.ownerY() + ownerOffsetY));
					NodePaint drawn = node.withTitlePaint(direction, coverage);
					data = drawn;
					if (state.present() && node.progressCoverage() > WheelBranchProgress.REST) {
						if (branchCommits == null) branchCommits = new LinkedHashMap<>();
						// Rest invalidates the previous length even if the mark has left the viewport.
						branchCommits.put(state.key(), coverage <= WheelBranchProgress.REST ? drawn : node);
					}
				} else if (data instanceof NodePaint node && node.drawsBackProgress() && activeTitle) {
					progressId = node.choice().id();
					// Protection can start short of the stroke, before the selected appearance.
					data = node.withTitlePaint(null, branchProgress.coverage(progressId),
						ice != null && ice.freeze().choiceId().equals(progressId) ? ice : null);
				} else if (data instanceof InventorySidePaint side && side.progressCoverage() > 0 && state.present()
					&& listBackId != null && state.key().owner().equals(listOwner)) {
					progressId = side instanceof InventoryIntentPaint ? INVENTORY_INTENT : listBackId;
					data = side.withProgressCoverage(branchProgress.coverage(progressId));
				}
				// Debris is already in screen space: a new menu's pan must not carry it away.
				var displayed = data instanceof IceShards ? state
					: new SpatialOverlayTransitions.State<>(state.key(), displayX, displayY,
						state.scale(), state.alpha(), state.present(), data, state.backgroundAlpha());
				if (state.present() && state.data() instanceof GuidePaint) {
					// A guide is the actual frozen interaction boundary, not a moving
					// node. Fade it at its current menu origin without scaling its radius.
					String guideOwner = state.key().owner();
					var menu = radial.menus().stream().filter(value -> value.menuId().equals(guideOwner)).findFirst().orElseThrow();
					displayed = new SpatialOverlayTransitions.State<>(state.key(), centerX + menu.origin().x() + viewX,
						centerY + menu.origin().y() + viewY, 1.0, state.alpha(), true, state.data(), state.backgroundAlpha());
				}
				if (state.data() instanceof TrailPaint || state.data() instanceof LinkPaint) {
					displayed = alignChrome(displayed, viewport);
					if (viewport == null && state.present()) displayed = new SpatialOverlayTransitions.State<>(state.key(),
						centerX + viewX, centerY + viewY, state.scale(), state.alpha(), true, state.data(),
						state.backgroundAlpha());
				}
				if (state.data() instanceof ChromePaint chrome) {
					displayed = alignChrome(displayed, viewport);
					displayed = new SpatialOverlayTransitions.State<>(state.key(),
						viewport == null && state.present() ? centerX + viewX : displayed.x(),
						viewport == null && state.present() ? centerY + viewY : displayed.y(),
						state.scale(), state.alpha(), state.present(),
						new ChromePaint(chrome.snapshot(), chrome.pointerHidden() || hidePointer),
						state.backgroundAlpha());
				}
				if (state.present() && state.data() instanceof RowPaint row && row.selected())
					selected = new RowLayout(displayed.y(), row.width() * displayed.scale(), displayed.scale());
				if (!renders(state.data(), state.alpha(), state.backgroundAlpha(), style)) continue;
				boolean underlay = isRadialUnderlay(state.data());
				if (underlay != underlayBatch) {
					// Earlier GUI queues finish before direct-buffer underlays; the whole
					// underlay batch finishes before any vanilla fill, text or icon can flush.
					if (!started && owner != generation) return RowLayout.NONE;
					started = true;
					attempt.submitting();
					painter.flush();
					underlayBatch = underlay;
				}
				if (state.data() instanceof NodePaint) attempt.plan(Stage.NODE_LAYOUT);
				@Nullable NodeLayout layout = state.data() instanceof NodePaint node
					? nodeLayout(node, painter::width, painter.lineHeight(), style, painter.splitter()) : null;
				if (!started && owner != generation) return RowLayout.NONE;
				started = true;
				attempt.paint(displayed.data());
				if (!painter.paint(displayed, layout, style)) continue;
				paintedFrame = true;
				if (displayed.present() && activePagePaint(inventoryPage, activeMenu, inventoryListKey,
					displayed.key(), displayed.data())) {
					activePagePainted = true;
				}
				// The stacked footprint protects the connector, but never certifies
				// a title on its own for the pointer, trail or release acknowledgement.
				boolean frontVisible = layout != null && titleFrameIntersectsViewport(displayed, layout, guiWidth, guiHeight);
				boolean foregroundVisible = (withAlpha(BORDER_COLOR, targetAlpha(state.alpha(), style)) >>> 24) != 0;
				// An ancestor or exit can supply a visible pose for re-entry without
				// authorizing a choice, the trail or pointer feedback.
				if (frontVisible && (foregroundVisible || backgroundChannel(state.backgroundAlpha(), style.targetOpacityPercent()) != 0)) {
					visibleTitles.add(state.key());
				}
				if (state.present() && foregroundVisible) {
					if (frontVisible && layout != null && displayed.data() instanceof NodePaint node && node.ice() != null) {
						paintedIce = new FrozenTitle(node.ice().freeze(), layout, displayed.x(), displayed.y(),
							displayed.scale(), displayed.alpha());
					}
					if (layout != null && displayed.data() instanceof NodePaint node && (node.branchTitle() != null || progressId != null)
						&& growthVisible(displayed, layout, node.progressCoverage(), guiWidth, guiHeight)) {
						if (node.branchTitle() != null) {
							if (branchCommits == null) branchCommits = new LinkedHashMap<>();
							branchCommits.put(state.key(), node);
						}
						if (progressId != null) branchProgress.painted(progressId, node.progressCoverage());
					} else if (progressId != null && displayed.data() instanceof InventorySidePaint side
						&& growthVisible(displayed, side.frame(), side.progressCoverage(), guiWidth, guiHeight)) {
						branchProgress.painted(progressId, side.progressCoverage());
					}
				}
				if (frontVisible && foregroundVisible && state.data() instanceof NodePaint node && node.follower() != null
					&& (origin == null ? !state.present() && state.key().equals(trail.owner())
						: state.present() && state.key().equals(desiredOwner))) {
					// The displayed pose is already rigidly projected: undo exactly the projection
					// origin the frame's trail paint used, which stays detached during an exit.
					followerPoint = new SpatialController.Point(displayed.x() - trailOrigin.x(), displayed.y() - trailOrigin.y());
				}
				if (state.data() instanceof NodePaint node && acknowledgesNodePaint(state.present(),
					state.key().owner().equals(activeMenu), state.alpha(), style)
					&& frontVisible) {
					painted.add(node.choice().id());
					if (node.follower() != null && layout != null) {
						hidePointer = true;
						@Nullable GuideLine stroke = followerConnector(displayed, layout, viewX, viewY);
						if (stroke != null) painter.connector(stroke, state.alpha());
					}
				}
			}
			if (!started && owner != generation) return RowLayout.NONE;
			attempt.submitting();
			if (underlayBatch) painter.flush();
			painter.finish();
			if (owner != generation) return RowLayout.NONE;
			attempt.plan(Stage.COMMIT);
			// Commit only completed frames. Missing keys already carry their frozen
			// payload through the ordinary detached transitions.
			visibleTitles.forEach(transitions::markPainted);
			if (paintedIce != null) frozenTitle = paintedIce;
			branchLengths.clear();
			if (branchCommits != null) {
				for (var entry : branchCommits.entrySet()) {
					NodePaint node = entry.getValue();
					if (node.progressCoverage() > WheelBranchProgress.REST) branchLengths.put(entry.getKey(), node.progressCoverage());
					transitions.updatePaintData(entry.getKey(), node);
				}
			}
			branchProgress.end();
			paintedChoiceIds = Set.copyOf(painted);
			if (recordTrail && !listActive) trail.commit(radial, desiredOwner, followerPoint, nowNanos, style.reduceMotion());
			if (origin != null && paintedFrame) paintedItemViewport = retaining ? viewport : null;
			paintedActiveFrame = activeFrame && activePagePainted;
			return selected;
		}

		/** Only the presented page's own accepted visible paints certify a completed active frame. */
		private static boolean activePagePaint(boolean inventoryPage, @Nullable String activeMenu,
			@Nullable String inventoryListKey, @NotNull VisualKey key, @NotNull Paint paint) {
			if (inventoryPage) {
				return inventoryListKey != null && key.owner().equals(inventoryListKey) && isInventoryPagePaint(paint);
			}
			return activeMenu != null && key.owner().equals(activeMenu) && isRadialPagePaint(paint);
		}

		private static boolean isRadialPagePaint(@NotNull Paint paint) {
			return paint instanceof NodePaint || paint instanceof SectorPaint || paint instanceof GuidePaint;
		}

		private static boolean isInventoryPagePaint(@NotNull Paint paint) {
			return paint instanceof PanelPaint || paint instanceof RowPaint || paint instanceof HeaderPaint
				|| paint instanceof FooterPaint || paint instanceof InventorySidePaint
				|| paint instanceof InventorySelectionPaint || paint instanceof InventoryRailPaint
				|| paint instanceof InventoryBackSectorPaint;
		}

		/** Only the controller's matching thaw releases debris; a lost or replaced freeze is not a thaw. */
		private @Nullable IceCover sampleIce(List<SpatialOverlayTransitions.State<VisualKey, Paint>> states,
			SpatialController.@Nullable Snapshot radial, @Nullable String activeMenu, long nowNanos, boolean reduceMotion) {
			if (radial == null || activeMenu == null) {
				frozenTitle = null;
				return null;
			}
			SpatialController.@Nullable BackFreeze freeze = radial.backFreeze();
			if (freeze == null && frozenTitle == null) return null;
			// The same menu and choice can be re-entered even within one millisecond.
			if (freeze != null && frozenTitle != null && frozenTitle.freeze() != freeze) frozenTitle = null;
			long nowMillis = nowNanos / 1_000_000L;
			iceMillis = frozenTitle == null ? nowMillis : Math.max(iceMillis, nowMillis);
			if (freeze != null && freeze.menuId().equals(activeMenu)) {
				return new IceCover(freeze, freeze.linearProgress(iceMillis));
			}
			SpatialController.@Nullable BackThaw thaw = radial.backThaw();
			if (frozenTitle != null && !reduceMotion && freeze == null && thaw != null && thaw.freeze() == frozenTitle.freeze()) {
				// A thaw may remain published. Sample its absolute age, never a fresh interval per frame.
				if (iceMillis < thaw.atMillis()) return null;
				long age = iceMillis - thaw.atMillis();
				if (age >= 0 && age < WheelBackIce.BURST_MILLIS) {
					var key = new VisualKey("ice-shards", thaw.freeze().menuId(), thaw.freeze().choiceId());
					states.add(new SpatialOverlayTransitions.State<>(key, frozenTitle.x(), frozenTitle.y(),
						frozenTitle.scale(), frozenTitle.alpha(), false, new IceShards(frozenTitle.frame(), age), 0.0));
					return null;
				}
			}
			frozenTitle = null;
			return null;
		}

		private static boolean growthVisible(SpatialOverlayTransitions.State<VisualKey, Paint> state, NodeLayout frame,
			double coverage, double width, double height) {
			return WheelBranchTitle.growthIntersects(frame.left(), frame.right(), frame.bottom(), coverage,
				(float) state.x(), (float) state.y(), (float) state.scale(), width, height);
		}

		private void avoidLabels(List<SpatialOverlayTransitions.Target<VisualKey, Paint>> targets,
			SpatialController.Snapshot radial, SpatialInventoryView inventory, double centerX, double centerY,
			Style style, FramePainter painter) {
			if (radial == null || !radial.active() || radial.menus().isEmpty()) {
				labelAvoidance.clear();
				return;
			}
			var menu = radial.menus().getLast();
			boolean itemMenu = inventory != null && inventory.open() && inventory.retainedRowKey() != null;
			double ox = centerX + menu.origin().x(), oy = centerY + menu.origin().y();
			List<SpatialLabelAvoidance.Label> labels = new ArrayList<>();
			for (var target : targets) {
				if (!target.key().owner().equals(menu.menuId()) || !(target.data() instanceof NodePaint node)) continue;
				NodeLayout box = nodeLayout(node, painter::width, painter.lineHeight(), style, painter.splitter());
				double scale = (float) target.scale();
				int edge = node.choice().disabled() || node.choice().reserved() ? BORDER_THICKNESS : 0;
				// A title node owns the same visual space the frame path paints: its
				// rounded title box, exposed stack and any external preview below it.
				double left = box.left() * scale;
				double top = box.top() * scale;
				double right = (box.right() + edge) * scale;
				double bottom = (box.bottom() + edge) * scale;
				@Nullable WheelBranchTitle stack = node.branchTitle();
				if (stack != null) {
					left += Math.min(0, stack.rearX()) * scale;
					right += Math.max(0, stack.rearX()) * scale;
					// Avoidance moves only Y. An unfocused title can cross the menu's
					// horizontal axis, so reserve both possible vertical rear sides.
					top += (node.selected() ? Math.min(0, stack.rearY()) : -WheelBranchTitle.REAR_OFFSET) * scale;
					bottom += (node.selected() ? Math.max(0, stack.rearY()) : WheelBranchTitle.REAR_OFFSET) * scale;
				}
				if (box.detail() != null) {
					DetailLayout detail = box.detail();
					left = Math.min(left, detail.left() * scale);
					top = Math.min(top, detail.top() * scale);
					right = Math.max(right, detail.right() * scale);
					bottom = Math.max(bottom, detail.bottom() * scale);
				}
				labels.add(new SpatialLabelAvoidance.Label(target.key().entry(), target.x() - ox, target.y() - oy,
					left, top, right, bottom,
					node.choice().startDegrees(), node.choice().spanDegrees(),
					!node.selected() && !(itemMenu && node.choice().back()), node.selected()));
			}
			Map<String, Double> offsets = labelAvoidance.place(menu.menuId(), labels);
			for (int i = 0; i < targets.size(); i++) {
				var target = targets.get(i);
				if (!target.key().owner().equals(menu.menuId()) || !(target.data() instanceof NodePaint node)
					|| node.selected()) continue;
				double dy = offsets.getOrDefault(target.key().entry(), 0.0);
				if (dy == 0.0) continue;
				// One ordinary finite transition owns the resulting pose. Appearance
				// and detached exits keep the resulting bearing, without a second animation.
				double radius = Math.hypot(target.x() - ox, target.y() - oy);
				double entryRatio = radius == 0.0 ? 0.0 : Math.hypot(target.entryX() - ox, target.entryY() - oy) / radius;
				targets.set(i, new SpatialOverlayTransitions.Target<>(target.key(), target.x(), target.y() + dy,
					target.scale(), target.alpha(), target.entryX(), target.entryY() + dy * entryRatio, target.data(), target.ray(),
					target.backgroundAlpha()));
			}
		}

		int retainedSize() { return transitions.retainedSize(); }
		List<SpatialController.Point> trailPoints() { return trail.points(); }
	}

	/** Production frame port: the same planned layout is painted and used by its connector. */
	interface FramePainter {
		default WheelRenderAttempt attempt() { return new WheelRenderAttempt(); }
		int lineHeight();
		int width(FormattedText text);
		StringSplitter splitter();
		/** Phase boundary only: never one flush per sector, band or quad. */
		default void flush() {}
		/** Close the frame's last paint segment before publishing paint acknowledgement. */
		default void finish() {}
		boolean paint(SpatialOverlayTransitions.State<VisualKey, Paint> state, @Nullable NodeLayout layout, Style style);
		void connector(GuideLine line, double alpha);
	}

	/** One native painter and rectangle batch per frame, shared across all of its paint states. */
	static FramePainter nativePainter(GuiGraphics graphics, Font font) {
		return nativePainter(graphics, font, null);
	}

	static FramePainter nativePainter(GuiGraphics graphics, Font font, GuideStrokeRaster.@Nullable Cache centerGuideStrokes) {
		return nativePainter(new WheelQuadBatch(graphics), font, centerGuideStrokes);
	}

	private static @NotNull FramePainter nativePainter(@NotNull WheelQuadBatch batch, @NotNull Font font,
		GuideStrokeRaster.@Nullable Cache centerGuideStrokes) {
		return nativePainter(batch, font, centerGuideStrokes, SpatialInventoryTextFade.NATIVE);
	}

	static @NotNull FramePainter nativePainter(@NotNull WheelQuadBatch batch, @NotNull Font font,
		GuideStrokeRaster.@Nullable Cache centerGuideStrokes, SpatialInventoryTextFade.@NotNull Host textHost) {
		return new FramePainter() {
			private final List<TitleBounds> titles = new ArrayList<>();
			@Override public WheelRenderAttempt attempt() { return batch.attempt; }
			@Override public int lineHeight() { return font.lineHeight; }
			@Override public int width(FormattedText text) { return font.width(text); }
			@Override public StringSplitter splitter() { return font.getSplitter(); }
			@Override public void flush() {
				batch.drainInventory();
				batch.hardFlush();
			}
			@Override public void finish() {
				batch.drainInventory();
				batch.finish();
			}

			@Override
			public boolean paint(SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state,
				@Nullable NodeLayout layout, @NotNull Style preference) {
				// Only the stock font is known to emit private, self-contained glyphs. An
				// override may require the host buffer source or draw directly inside its clip.
				if (!(state.data() instanceof RowPaint || state.data() instanceof InventorySelectionPaint
					|| state.data() instanceof FooterPaint)) batch.drainInventory();
				if (batch.inventory == null && batch.unmanaged() && font.getClass() == Font.class
					&& (state.data() instanceof HeaderPaint || state.data() instanceof RowPaint || state.data() instanceof FooterPaint)) {
					batch.inventory = new SpatialInventoryGlyphBatch(batch, font, textHost);
				}
				boolean focused = state.present() && state.data() instanceof NodePaint node && node.selected();
				// A managed GuiGraphics may batch text separately from rectangles.
				// Keep the focused node after all earlier batches, not just later in CPU order.
				if (focused) flush();
				try {
					SpatialOverlayRenderer.paint(batch, font, state, preference, layout, centerGuideStrokes, textHost);
				} catch (RuntimeException | Error failure) {
					batch.abortInventory();
					throw failure;
				}
				if (focused) flush();
				if (layout != null) {
					titles.add(titleBounds(state, layout));
					@Nullable DetailLayout detail = layout.detail();
					if (detail != null) {
						double scale = (float) state.scale();
						titles.add(new TitleBounds(state.x() + detail.left() * scale - 1,
							state.y() + detail.top() * scale - 1, state.x() + detail.right() * scale + 1,
							state.y() + detail.bottom() * scale + 1));
					}
				}
				return true;
			}

			@Override
			public void connector(@NotNull GuideLine stroke, double alpha) {
				batch.drainInventory();
				// The connector is admitted only after successful paint. Exclude
				// painted frames so even translucent titles cannot be crossed by it.
				for (GuideLine visible : uncoveredLine(stroke, titles))
					line(batch, visible.x1(), visible.y1(), visible.x2(), visible.y2(), withAlpha(GUIDE_COLOR, alpha), BORDER_THICKNESS);
			}
		};
	}

	static SpatialOverlayTransitions.State<VisualKey, Paint> alignChrome(
		SpatialOverlayTransitions.State<VisualKey, Paint> state, SpatialController.Viewport viewport) {
		return viewport != null && state.present()
			&& (state.data() instanceof ChromePaint || state.data() instanceof TrailPaint || state.data() instanceof LinkPaint)
			? new SpatialOverlayTransitions.State<>(state.key(), viewport.centerX() + viewport.viewX(), viewport.centerY() + viewport.viewY(),
				state.scale(), state.alpha(), true, state.data(), state.backgroundAlpha())
			: state;
	}

	/**
	 * The exact displayed origin of this frame's detached trail paint. A presented
	 * menu uses the current GUI center plus the sampled pan; an exit keeps the
	 * frozen pose. Follower sampling must invert this same origin rather than the
	 * frame's current GUI center, or a resize during the exit tail displaces the
	 * committed endpoint by the center delta.
	 */
	static SpatialController.Point trailOrigin(List<SpatialOverlayTransitions.State<VisualKey, Paint>> states,
		SpatialController.Viewport viewport, double centerX, double centerY, double viewX, double viewY) {
		for (var state : states) {
			if (state.data() instanceof ChromePaint || state.data() instanceof TrailPaint) {
				if (!state.present()) return new SpatialController.Point(state.x() + viewX, state.y() + viewY);
				return viewport == null ? new SpatialController.Point(centerX + viewX, centerY + viewY)
					: new SpatialController.Point(viewport.centerX() + viewport.viewX(), viewport.centerY() + viewport.viewY());
			}
		}
		return new SpatialController.Point(centerX + viewX, centerY + viewY);
	}

	/** Called only after successful node paint; actual title visibility is checked separately in the frame path. */
	static boolean acknowledgesNodePaint(boolean present, boolean activeMenu, double alpha, Style style) {
		return present && activeMenu && (withAlpha(BORDER_COLOR, targetAlpha(alpha, style)) >>> 24) != 0;
	}

	/** Clip the actual title frame, not its pointer target, preview or connector. Tangency contributes no area. */
	static boolean titleFrameIntersectsViewport(SpatialOverlayTransitions.State<VisualKey, Paint> state,
		NodeLayout layout, double width, double height) {
		// PoseStack narrows translation and scale to floats before transforming
		// the rounded local fill bounds. A dashed border can add one endpoint pixel.
		float x = (float) state.x(), y = (float) state.y(), scale = (float) state.scale();
		NodePaint node = (NodePaint) state.data();
		int endpoint = node.choice().disabled() || node.choice().reserved() ? BORDER_THICKNESS : 0;
		return x + layout.left() * scale < width && x + (layout.right() + endpoint) * scale > 0.0
			&& y + layout.top() * scale < height && y + (layout.bottom() + endpoint) * scale > 0.0;
	}

	static void addRadial(List<SpatialOverlayTransitions.Target<VisualKey, Paint>> targets,
		SpatialController.Snapshot snapshot, Function<SpatialController.ChoiceView, @Nullable Component> labels,
		@Nullable Function<SpatialController.ChoiceView, @Nullable Component> details,
		double centerX, double centerY, double orbit, double rootDistance, double submenuRadiusScale) {
		addRadial(targets, snapshot, labels, details, centerX, centerY, orbit, rootDistance, submenuRadiusScale,
			0.0, 0.0, Map.of(), false);
	}

	private static void addRadial(@NotNull List<SpatialOverlayTransitions.@NotNull Target<@NotNull VisualKey, @NotNull Paint>> targets,
		SpatialController.@NotNull Snapshot snapshot, @NotNull Function<SpatialController.@NotNull ChoiceView, @Nullable Component> labels,
		@Nullable Function<SpatialController.@NotNull ChoiceView, @Nullable Component> details,
		double centerX, double centerY, double orbit, double rootDistance, double submenuRadiusScale,
		double geometryShiftX, double geometryShiftY, @NotNull Map<@NotNull VisualKey, @NotNull Double> branchLengths,
		boolean mappedList) {
		add(targets, new VisualKey("chrome", "radial", ""), centerX, centerY, 1.0, 1.0, 0.0,
			centerX, centerY, new ChromePaint(snapshot, mappedList));
		@Unmodifiable List<SpatialController.MenuView> menus = snapshot.menus();
		SpatialController.@Nullable Point pointer = snapshot.pointer();
		double deadzone = snapshot.deadzone();
		double entryStroke = snapshot.entryStroke();
		boolean strokeReached = snapshot.radialStrokeReached();
		for (int i = 0; i < menus.size(); i++) {
			SpatialController.MenuView menu = menus.get(i);
			boolean active = i == menus.size() - 1;
			@Nullable String childEntry = active ? null : menus.get(i + 1).entryChoiceId();
			// An ancestor keeps only the choice that opened the next child; hidden
			// sibling, Back and sector entries leave planning and fade through the
			// ordinary exit without ever becoming interactive.
			List<SpatialController.ChoiceView> visible = active ? menu.choices() : breadcrumbChoices(menu, childEntry);
			SpatialController.@Nullable ChoiceView focus = active ? focusedChoice(menu) : null;
			boolean actionableFocus = focus != null && actionable(focus);
			boolean sectorEmphasis = actionableFocus || (focus != null && focus.back() && !focus.disabled() && !focus.reserved());
			boolean fullActionFocus = actionableFocus && strokeReached;
			double menuX = centerX + menu.origin().x();
			double menuY = centerY + menu.origin().y();
			double baseRadius = nodeRadius(i, orbit, rootDistance, submenuRadiusScale, entryStroke, false);
			double outerRadius = sectorRadius(baseRadius);
			if (deadzone > 0.0 && !menu.choices().isEmpty()) {
				// Centre guides belong to a real radial menu, even when an external
				// child leaves its ancestor with no visible breadcrumb. Dividers use
				// only visible choices; only the menu's transition fade dims guides.
				@Unmodifiable List<GuideLine> boundaries = menuBoundaries(visible, deadzone, outerRadius);
				// Only the active menu marks its entry stroke. An inactive ancestor
				// keeps just its deadzone circle, so a parent cannot duplicate the
				// stroke boundary that belongs to the menu being entered.
				add(targets, new VisualKey("guide", menu.menuId(), ""), menuX, menuY, 1.0,
					nodeAlpha(active, false, false), 0.0, menuX, menuY,
					active ? new GuidePaint(boundaries, deadzone, entryStroke)
						: new GuidePaint(boundaries, deadzone));
			}
			double maxExtent = visible.stream().anyMatch(choice -> choice.id().startsWith("precise:"))
				? preciseNodeExtentBudget(baseRadius) : Double.POSITIVE_INFINITY;
			for (SpatialController.ChoiceView choice : visible) {
				double bearing = Math.toRadians(choice.startDegrees() + choice.spanDegrees() / 2.0);
				boolean pointed = choice == focus;
				boolean selected = pointed && (!sectorEmphasis || strokeReached);
				double radius = baseRadius + (selected ? ORBIT_SELECTED_PUSH : 0.0);
				boolean disabledOrReserved = choice.disabled() || choice.reserved();
				double alpha = nodeAlpha(active, selected, disabledOrReserved);
				double structural = backgroundStructural(active, disabledOrReserved);
				double sectorCoverage = backgroundCoverage(SECTOR_BACKGROUND_PERCENT,
					backgroundGain(sectorEmphasis, pointed, SECTOR_FOCUSED_GAIN), structural);
				double boxCoverage = backgroundCoverage(BOX_BACKGROUND_PERCENT,
					backgroundGain(fullActionFocus, selected, BOX_FOCUSED_GAIN), structural);
				// The ancestor entry that opened the next child keeps its frame but
				// never its sector underlay; an ancestor paints no sector at all.
				if (active) {
					// Keep the underlay's transition target the same on both sides of the stroke threshold.
					add(targets, new VisualKey("sector", menu.menuId(), choice.id()),
						menuX, menuY, 1.0, nodeAlpha(active, pointed, disabledOrReserved), sectorCoverage, menuX, menuY,
						new SectorPaint(choice, outerRadius));
				}
				boolean follows = fullActionFocus && pointed && pointer != null
					&& Math.hypot(pointer.x() - menu.origin().x(), pointer.y() - menu.origin().y()) > deadzone;
				boolean breadcrumb = !active && !choice.back() && choice.id().equals(childEntry);
				double homeX = breadcrumb ? menuX : menuX + Math.sin(bearing) * radius;
				double homeY = breadcrumb ? menuY : menuY - Math.cos(bearing) * radius;
				// Resting, following and breadcrumb are poses of one title, not separate exit layers.
				@NotNull VisualKey key = new VisualKey("node", menu.menuId(), choice.id());
				@Nullable WheelBranchTitle stack = choice.canEnter()
					? WheelBranchTitle.awayFrom(follows ? centerX + pointer.x() : homeX, follows ? centerY + pointer.y() : homeY,
						menuX, menuY) : null;
				double progress = !snapshot.hoverAllowed() ? 0.0 : stack == null ? WheelBranchProgress.REST
					: branchLengths.getOrDefault(key, WheelBranchProgress.REST);
				@NotNull NodePaint paint = new NodePaint(choice, labels.apply(choice),
					details == null ? null : details.apply(choice), selected, maxExtent,
					follows ? new Follower(menuX, menuY, deadzone) : null, menuX - geometryShiftX, menuY - geometryShiftY,
					progress, stack);
				if (follows) {
					double dx = pointer.x() - menu.origin().x();
					double dy = pointer.y() - menu.origin().y();
					double distance = Math.hypot(dx, dy);
					targets.add(new SpatialOverlayTransitions.Target<>(key,
						centerX + pointer.x(), centerY + pointer.y(), NODE_FOCUSED_SCALE, alpha,
						homeX, homeY, paint, new SpatialOverlayTransitions.Ray(menuX, menuY, dx / distance, dy / distance),
						boxCoverage));
				} else {
					add(targets, key, homeX, homeY,
						nodeScale(active, selected, fullActionFocus), alpha, boxCoverage,
						breadcrumb ? menuX : menuX + Math.sin(bearing) * (radius - 12.0),
						breadcrumb ? menuY : menuY - Math.cos(bearing) * (radius - 12.0), paint);
				}
			}
		}
	}

	/**
	 * An ancestor presents the entry that opened its child. An externally opened
	 * child without a radial entry has no breadcrumb frame on that level.
	 */
	static @Unmodifiable List<SpatialController.ChoiceView> breadcrumbChoices(SpatialController.MenuView menu,
		@Nullable String childEntryChoiceId) {
		for (SpatialController.ChoiceView choice : menu.choices()) {
			if (!choice.back() && choice.id().equals(childEntryChoiceId)) return List.of(choice);
		}
		return List.of();
	}

	/** The logical focus, which need not use the selected node presentation. */
	private static SpatialController.@Nullable ChoiceView focusedChoice(SpatialController.MenuView menu) {
		@Nullable String focusId = menu.focusId();
		if (focusId == null) return null;
		for (SpatialController.ChoiceView choice : menu.choices()) {
			if (focusId.equals(choice.id())) return choice;
		}
		return null;
	}

	/**
	 * Active-menu node scale: an eligible focused entry selects the 1.2/0.85
	 * presentation, while Back, disabled, reserved and deadzone focus keep the
	 * established selected/unselected resting scales. Ancestors never scale up.
	 */
	static double nodeScale(boolean active, boolean selected, boolean focusedActionable) {
		if (!active) return NODE_ANCESTOR_SCALE;
		if (focusedActionable) return selected ? NODE_FOCUSED_SCALE : NODE_FOCUSED_SIBLING_SCALE;
		return selected ? NODE_SELECTED_SCALE : NODE_SCALE;
	}

	private static boolean actionable(SpatialController.ChoiceView choice) {
		return !choice.back() && !choice.disabled() && !choice.reserved() && (choice.action() != null || choice.branch());
	}

	/** Uses the actual frame pose and its rounded local title bounds, including float GPU scale. */
	static @Nullable GuideLine followerConnector(SpatialOverlayTransitions.State<VisualKey, Paint> state,
		NodeLayout layout, double viewX, double viewY) {
		NodePaint node = (NodePaint) state.data();
		@Nullable Follower follower = node.follower();
		if (follower == null) return null;
		double originX = follower.originX() + viewX;
		double originY = follower.originY() + viewY;
		double dx = state.x() - originX;
		double dy = state.y() - originY;
		double radius = Math.hypot(dx, dy);
		if (!(radius > 0.0)) return null;
		double ux = dx / radius;
		double uy = dy / radius;
		double scale = (float) state.scale();
		// Looking back from the node centre, whichever axis reaches a frame
		// boundary first is the near intersection with the current ray.
		double horizontal = ux == 0.0 ? Double.POSITIVE_INFINITY
			: (ux > 0.0 ? -layout.left() : layout.right()) * scale / Math.abs(ux);
		double vertical = uy == 0.0 ? Double.POSITIVE_INFINITY
			: (uy > 0.0 ? -layout.top() : layout.bottom()) * scale / Math.abs(uy);
		double near = radius - Math.min(horizontal, vertical);
		if (near <= follower.deadzone()) return null; // the title covers this segment
		return new GuideLine(originX + ux * follower.deadzone(), originY + uy * follower.deadzone(),
			originX + ux * near, originY + uy * near);
	}

	record TitleBounds(double left, double top, double right, double bottom) {}

	static TitleBounds titleBounds(SpatialOverlayTransitions.State<VisualKey, Paint> state, NodeLayout layout) {
		double scale = (float) state.scale();
		NodePaint node = (NodePaint) state.data();
		int edge = node.choice().disabled() || node.choice().reserved() ? BORDER_THICKNESS : 0;
		@Nullable WheelBranchTitle stack = node.branchTitle();
		int rx = stack == null ? 0 : stack.rearX(), ry = stack == null ? 0 : stack.rearY();
		return new TitleBounds((float) state.x() + (layout.left() + Math.min(0, rx)) * scale - 1,
			(float) state.y() + (layout.top() + Math.min(0, ry)) * scale - 1,
			(float) state.x() + (layout.right() + edge + Math.max(0, rx)) * scale + 1,
			(float) state.y() + (layout.bottom() + edge + Math.max(0, ry)) * scale + 1);
	}

	/** Segment subtraction against actual painted boxes; the final connector never paints over a title. */
	static List<GuideLine> uncoveredLine(GuideLine line, List<TitleBounds> boxes) {
		List<double[]> intervals = new ArrayList<>();
		intervals.add(new double[] {0, 1});
		double dx = line.x2() - line.x1(), dy = line.y2() - line.y1();
		for (TitleBounds box : boxes) {
			double lo = 0, hi = 1;
			if (dx == 0) {
				if (line.x1() < box.left() || line.x1() > box.right()) continue;
			} else {
				double a = (box.left() - line.x1()) / dx, b = (box.right() - line.x1()) / dx;
				lo = Math.max(lo, Math.min(a, b)); hi = Math.min(hi, Math.max(a, b));
			}
			if (dy == 0) {
				if (line.y1() < box.top() || line.y1() > box.bottom()) continue;
			} else {
				double a = (box.top() - line.y1()) / dy, b = (box.bottom() - line.y1()) / dy;
				lo = Math.max(lo, Math.min(a, b)); hi = Math.min(hi, Math.max(a, b));
			}
			if (hi <= lo) continue;
			List<double[]> remaining = new ArrayList<>();
			for (double[] interval : intervals) {
				if (hi <= interval[0] || lo >= interval[1]) remaining.add(interval);
				else {
					if (lo > interval[0]) remaining.add(new double[] {interval[0], lo});
					if (hi < interval[1]) remaining.add(new double[] {hi, interval[1]});
				}
			}
			intervals = remaining;
		}
		return intervals.stream().map(interval -> new GuideLine(line.x1() + dx * interval[0], line.y1() + dy * interval[0],
			line.x1() + dx * interval[1], line.y1() + dy * interval[1])).toList();
	}

	/**
	 * Shared node/backdrop opacity: selection and ancestor dimming plus the
	 * disabled/reserved factor, so both layers fade together.
	 */
	static double nodeAlpha(boolean active, boolean selected, boolean disabledOrReserved) {
		double alpha = active ? (selected ? 1.0 : 0.8) : ANCESTOR_ALPHA;
		return disabledOrReserved ? alpha * DISABLED_ALPHA_FACTOR : alpha;
	}

	/** A layer with emphasis uses its focused/sibling gains instead of its resting gain. */
	private static double backgroundGain(boolean emphasized, boolean focused, double focusedGain) {
		if (!emphasized) return 1.0;
		return focused ? focusedGain : BACKGROUND_SIBLING_GAIN;
	}

	/**
	 * Structural background dimming: an ancestor keeps {@link #ANCESTOR_ALPHA}
	 * and a disabled or reserved entry multiplies {@link #DISABLED_ALPHA_FACTOR}.
	 * The foreground's unselected 0.8 factor is deliberately not applied again.
	 */
	static double backgroundStructural(boolean active, boolean disabledOrReserved) {
		double structural = active ? 1.0 : ANCESTOR_ALPHA;
		return disabledOrReserved ? structural * DISABLED_ALPHA_FACTOR : structural;
	}

	/**
	 * Normalized background coverage of one fill. The percentage stays
	 * fractional until the final byte packing, so the 60% focused endpoint keeps
	 * its exact half and rounds to 230 rather than 229.
	 */
	static double backgroundCoverage(double basePercent, double gain, double structural) {
		return basePercent * gain * structural / 100.0;
	}

	/**
	 * Final background alpha byte after scaling the normalized coverage. The
	 * coverage replaces the base paint's alpha byte, rather than multiplying it.
	 */
	static int backgroundChannel(double coverage, double opacityPercent) {
		return WheelOpacity.alphaChannel(WheelOpacity.coverageAlpha(coverage, opacityPercent));
	}

	/** Background fill of one base colour; its RGB is kept and its alpha byte is recomputed. */
	static int withBackgroundAlpha(int baseColor, double coverage, double opacityPercent) {
		return (backgroundChannel(coverage, opacityPercent) << 24) | (baseColor & 0x00FFFFFF);
	}

	/**
	 * Background coverage of one transition state after its layer's own opacity
	 * knob: wheel opacity reaches only the sector underlay, target opacity only
	 * the text-bearing panel, header, row and box fills. Chrome, guides and the
	 * trail have no background layer.
	 */
	static double backgroundLayerAlpha(Object data, double stateBackgroundAlpha, Style style) {
		if (data instanceof SectorPaint || data instanceof InventoryBackSectorPaint)
			return stateBackgroundAlpha * style.opacityPercent() / 100.0;
		if (data instanceof NodePaint || data instanceof PanelPaint
			|| data instanceof HeaderPaint || data instanceof RowPaint || data instanceof InventorySelectionPaint
			|| data instanceof InventorySidePaint) {
			return stateBackgroundAlpha * style.targetOpacityPercent() / 100.0;
		}
		return 0.0;
	}

	/** Wheel opacity reaches only the sector underlay. */
	static double backdropAlpha(double stateAlpha, Style style) {
		return stateAlpha * style.opacityPercent() / 100.0;
	}

	/** Target opacity reaches every text-bearing frame together with its label. */
	static double targetAlpha(double stateAlpha, Style style) {
		return stateAlpha * style.targetOpacityPercent() / 100.0;
	}

	/**
	 * Layer alpha for one transition state: the sector underlay follows wheel
	 * opacity, text-bearing frames follow target opacity, and the interaction
		 * chrome — the pointer, links and centre guides — follows only the transition
		 * fade. Trail opacity is a separate multiplier applied exactly once.
	 */
	static double layerAlpha(Object data, double stateAlpha, Style style) {
		if (data instanceof SectorPaint || data instanceof InventoryBackSectorPaint) return backdropAlpha(stateAlpha, style);
		if (data instanceof TrailPaint) return trailsEnabled(style) ? stateAlpha * style.trailOpacityPercent() / 100.0 : 0.0;
		if (data instanceof GuidePaint || data instanceof ChromePaint || data instanceof LinkPaint) return stateAlpha;
		return targetAlpha(stateAlpha, style);
	}

	/**
	 * Whether one transition layer still contributes visible paint. The sector
	 * underlay needs wheel opacity, every text-bearing frame needs target
	 * opacity, and the interaction chrome follows only the transition fade, so a
	 * zero opacity pair hides the underlay and frames without hiding the
	 * pointer, guides, or trail. {@link #paint} applies the same alpha again as
	 * its own guard, including the font-color transparency protection.
	 */
	static boolean renders(Object data, double stateAlpha, Style style) {
		return renders(data, stateAlpha, isRadialUnderlay(data) ? stateAlpha : 0.0, style);
	}

	/**
	 * Paint admission of one state: either channel may keep the layer visible.
	 * A bright background still paints while the foreground alpha is zero, and a
	 * visible foreground still paints while the background coverage is zero; a
	 * layer whose data has no background contributes no second gate.
	 */
	static boolean renders(Object data, double stateAlpha, double stateBackgroundAlpha, Style style) {
		if (isRadialUnderlay(data)) return backgroundChannel(stateBackgroundAlpha, style.opacityPercent()) != 0;
		return layerAlpha(data, stateAlpha, style) > 0.0
			|| backgroundLayerAlpha(data, stateBackgroundAlpha, style) > 0.0;
	}

	/** Compatibility geometry for callers without a stroke distance. */
	static double nodeRadius(int menuIndex, double viewportOrbit, double rootDistance,
		double submenuRadiusScale, boolean selected) {
		return nodeRadius(menuIndex, viewportOrbit, rootDistance, submenuRadiusScale, 0.0, selected);
	}

	/** The root keeps its caller distance; submenus scale first, then apply the stroke floor. */
	static double nodeRadius(int menuIndex, double viewportOrbit, double rootDistance,
		double submenuRadiusScale, double entryStroke, boolean selected) {
		double base = menuIndex == 0
			? (rootDistance > 0.0 ? rootDistance : viewportOrbit)
			: Math.max(viewportOrbit * submenuRadiusScale, entryStroke);
		return base + (selected ? ORBIT_SELECTED_PUSH : 0.0);
	}

	/** Backdrop outer radius: the base node orbit plus one focus margin. */
	static double sectorRadius(double nodeRadius) {
		return nodeRadius + SECTOR_PADDING;
	}

	/**
	 * One boundary divider per adjacent choice pair whose end and start meet at
	 * the same bearing, drawn from {@code innerRadius} to {@code outerRadius}
	 * relative to the menu origin. A menu with fewer than two choices has no
	 * adjacent pair, so a single full disc never gains a phantom divider, and a
	 * gap between neighbours never gains a line either. Each shared bearing is
	 * emitted exactly once, including the pair that wraps past bearing 0.
	 */
	static @Unmodifiable List<GuideLine> menuBoundaries(List<SpatialController.ChoiceView> choices,
		double innerRadius, double outerRadius) {
		if (choices.size() < 2 || !(innerRadius > 0.0) || !(outerRadius > innerRadius)) {
			return List.of();
		}
		List<GuideLine> boundaries = new ArrayList<>(choices.size());
		for (int i = 0; i < choices.size(); i++) {
			SpatialController.ChoiceView choice = choices.get(i);
			SpatialController.ChoiceView previous = choices.get((i + choices.size() - 1) % choices.size());
			double start = normalizeDegrees(choice.startDegrees());
			double previousEnd = normalizeDegrees(previous.startDegrees() + previous.spanDegrees());
			if (angularDistance(start, previousEnd) > SHARED_BOUNDARY_TOLERANCE_DEGREES) {
				continue;
			}
			double radians = Math.toRadians(start);
			double sine = Math.sin(radians);
			double cosine = -Math.cos(radians);
			boundaries.add(new GuideLine(sine * innerRadius, cosine * innerRadius,
				sine * outerRadius, cosine * outerRadius));
		}
		return List.copyOf(boundaries);
	}

	/**
	 * Closed polyline of one centre-guide circle around the menu origin, starting
	 * straight up (bearing 0) and walking clockwise. The last segment returns
	 * exactly to the first vertex; a non-positive or non-finite radius yields no
	 * segments.
	 */
	static @Unmodifiable List<GuideLine> circleSegments(double radius) {
		if (!(radius > 0.0) || !Double.isFinite(radius)) {
			return List.of();
		}
		List<GuideLine> segments = new ArrayList<>(GUIDE_CIRCLE_SAMPLES);
		for (int i = 0; i < GUIDE_CIRCLE_SAMPLES; i++) {
			double startRadians = TWO_PI * i / GUIDE_CIRCLE_SAMPLES;
			double endRadians = i + 1 == GUIDE_CIRCLE_SAMPLES ? 0.0 : TWO_PI * (i + 1) / GUIDE_CIRCLE_SAMPLES;
			segments.add(new GuideLine(Math.sin(startRadians) * radius, -Math.cos(startRadians) * radius,
				Math.sin(endRadians) * radius, -Math.cos(endRadians) * radius));
		}
		return List.copyOf(segments);
	}

	private static double normalizeDegrees(double degrees) {
		return ((degrees % 360.0) + 360.0) % 360.0;
	}

	private static double angularDistance(double first, double second) {
		double difference = Math.abs(first - second) % 360.0;
		return Math.min(difference, 360.0 - difference);
	}

	/** Historical trail lies above underlays/guides but below ALL text-bearing paints. */
	static int paintRank(Object data) {
		if (data instanceof SectorPaint || data instanceof InventoryBackSectorPaint) return 0;
		if (data instanceof GuidePaint || data instanceof LinkPaint) return 1;
		if (data instanceof TrailPaint || data instanceof IceShards) return 2;
		if (data instanceof PanelPaint) return 3;
		if (data instanceof ChromePaint) return 6; // current-frame successful nodes decide pointer visibility
		return 4;
	}

	/** Only the current menu's current focus is promoted; detached former focus never covers it. */
	static int paintRank(SpatialOverlayTransitions.State<VisualKey, Paint> state, String activeMenu) {
		return state.present() && state.key().owner().equals(activeMenu)
			&& state.data() instanceof NodePaint node && node.selected() ? 5 : paintRank(state.data());
	}

	private static void addInventory(@NotNull List<SpatialOverlayTransitions.@NotNull Target<@NotNull VisualKey, @NotNull Paint>> targets,
		@NotNull SpatialInventoryView view, SpatialInventoryLayout.@NotNull Metrics metrics, @NotNull FramePainter painter,
		@NotNull Style style, double centerX, double centerY, boolean listActive, boolean intentFocused, boolean hoverAllowed,
		@NotNull SpatialInventoryMotion motion, long now) {
		view = metrics.window(view);
		@NotNull SpatialInventoryLayout layout = metrics.layout(view, centerX, centerY);
		@NotNull SpatialInventoryLayout relative = metrics.layout(view, 0, 0);
		double coverage = backgroundCoverage(BOX_BACKGROUND_PERCENT, selectedRowGain(view, listActive), 1.0);
		@NotNull InventoryGeometry source = new InventoryGeometry(view, relative, listActive,
			motion.sample(view, relative, coverage, now, style.reduceMotion()), metrics.buttons(), hoverAllowed ? WheelBranchProgress.REST : 0);
		double y = layout.centerY();
		@NotNull String owner = view.listKey();
		// An empty active list still emphasizes its panel and header; under an item
		// submenu the list drops to the resting inventory coverage.
		double surfaceCoverage = backgroundCoverage(BOX_BACKGROUND_PERCENT,
			listActive ? INVENTORY_ACTIVE_GAIN : INVENTORY_IDLE_GAIN, 1.0);
		// Row/window changes resize the same surface, not a second fading panel
		// whose stale content width could overlap an already-relayouted item child.
		@NotNull PanelPaint panel = new PanelPaint(layout.width(), layout.height(), layout.headerHeight(), source);
		if (view.free()) {
			// One fade at the GUI origin. The rigid view pan already moves the whole list.
			add(targets, new VisualKey("panel", owner, ""), centerX, centerY, 1.0, 1.0, surfaceCoverage, centerX, centerY, panel);
		} else {
			add(targets, new VisualKey("panel", owner, ""), layout.centerX(), y, 1.0, 1.0, surfaceCoverage,
				layout.centerX(), y + 8.0, panel);
		}
		// A retained resource keeps the panel but hands navigation back to the radial menu.
		if (view.retainedRowKey() == null && view.buttons() == null) {
			@NotNull InventoryBackLayout back = inventoryBackLayout(layout, painter, style, view.backLeft());
			boolean focused = listActive && view.backAffordance().focused();
			add(targets, new VisualKey("inventory-back-sector", owner, ""), back.originX(), y, 1.0, 1.0,
				backgroundCoverage(SECTOR_BACKGROUND_PERCENT, focused ? SECTOR_FOCUSED_GAIN : 1.0, 1.0),
				back.originX(), y, new InventoryBackSectorPaint(back.radius(), view.backLeft() ? 180.0 : 0.0, source));
			add(targets, new VisualKey("inventory-back", owner, ""), back.frameX(), y, 1.0, 1.0,
				backgroundCoverage(BOX_BACKGROUND_PERCENT, 1.0, 1.0), back.frameX(), y,
				new InventoryBackPaint(Component.translatable(SpatialInventoryLayout.BACK), back.frame(),
					focused ? view.backAffordance() : SpatialInventoryView.BackAffordance.NONE, source.restingProgress(), source));
			if (!view.free() && view.forwardAvailable()) {
				@NotNull Component label = Component.translatable(INVENTORY_INTENT);
				@NotNull NodeLayout frame = nodeLayout(painter.width(label), painter.lineHeight(), style.optionTextScale());
				double x = layout.centerX() + sideOffset(layout, frame, !view.backLeft());
				add(targets, new VisualKey("inventory-intent", owner, INVENTORY_INTENT), x, y, 1.0, 1.0,
					backgroundCoverage(BOX_BACKGROUND_PERCENT, intentFocused ? BOX_FOCUSED_GAIN : 1.0, 1.0), x, y,
					new InventoryIntentPaint(label, frame, intentFocused, source.restingProgress(),
						WheelBranchTitle.awayFrom(x, y, layout.centerX(), y), source));
			}
		}
	}

	/**
	 * A panel owns exactly one window, even through entry, return and detached exit.
	 * Project its contents after sampling the panel pose: no row can inherit a previous
	 * slot, interpolate across another key or outlive the window that contained it.
	 */
	private static void expandInventoryPanels(@NotNull List<SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint>> states,
		@Nullable String lastInventoryKey, double width, double height, @NotNull FramePainter painter,
		@NotNull Style style, @NotNull WheelRenderAttempt attempt) {
		@NotNull Map<@NotNull InventoryGeometry, @NotNull InventoryGeometry> layouts = new java.util.IdentityHashMap<>();
		states.replaceAll((SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state) ->
			remeasureInventory(state, width, height, painter, style, layouts, attempt));
		for (int i = states.size() - 1; i >= 0; i--) {
			SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state = states.get(i);
			if (!(state.data() instanceof PanelPaint panel) || panel.geometry() == null) continue;
			@NotNull InventoryGeometry source = panel.geometry();
			@NotNull SpatialInventoryLayout layout = source.layout();
			if (!source.view().listKey().equals(lastInventoryKey)) {
				// A prior Full Mapping panel keeps its bounded background exit, not its rows.
				if (source.view().free()) states.remove(i);
				continue;
			}
			if (source.view().free()) {
				state = new SpatialOverlayTransitions.State<>(state.key(), state.x() + layout.centerX(), state.y() + layout.centerY(),
					1.0, state.alpha(), state.present(), panel, state.backgroundAlpha());
				states.set(i, state);
			} else if (state.present() && source.view().retainedRowKey() != null && Double.isFinite(source.view().selectedRowCenterY())) {
				// Forward and discovery can share the first menu frame, even at full scale.
				double anchor = source.view().selectedRowCenterY();
				double y = height / 2 + anchor + (layout.centerY() - anchor) * state.scale();
				state = new SpatialOverlayTransitions.State<>(state.key(), state.x(), y, state.scale(), state.alpha(), true, panel,
					state.backgroundAlpha());
				states.set(i, state);
			}
			addInventoryContents(states, source, state);
		}
	}

	private static void addInventoryContents(@NotNull List<SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint>> states,
		@NotNull InventoryGeometry source, SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> panel) {
		@NotNull SpatialInventoryView view = source.view();
		@NotNull SpatialInventoryLayout layout = source.layout();
		@NotNull String owner = view.listKey();
		double scale = panel.scale();
		double headerY = panel.y() - (layout.height() - layout.headerHeight()) * scale / 2.0;
		@NotNull Component position = SpatialInventoryLayout.position(view.selectedIndex(), view.rows().size(), view.discovering());
		states.add(new SpatialOverlayTransitions.State<>(new VisualKey("header", owner, ""), panel.x(), headerY, scale,
			panel.alpha(), panel.present(), new HeaderPaint(layout.width(), layout.headerHeight(), position, view.status(), source),
			panel.backgroundAlpha()));
		@Nullable String retained = view.retainedRowKey();
		int behindRows = states.size();
		int gutter = view.free() ? SpatialInventoryLayout.SCROLL_GUTTER : 0;
		double rowX = panel.x() - gutter * scale / 2.0;
		for (int i = layout.first(); i < layout.endExclusive(); i++) {
			SpatialInventoryView.@NotNull Row row = view.rows().get(i);
			if (retained != null && !retained.equals(row.key())) continue;
			boolean selected = i == view.selectedIndex();
			boolean committable = source.listActive() && selected && view.selectedRowCommittable()
				&& !view.backAffordance().focused() && retained == null;
			SpatialInventoryMotion.@NotNull Opacity opacity = source.motion().opacity(row.key(), view.free() && selected);
			double fullAlpha = panel.alpha() * opacity.foreground();
			@NotNull RowPaint paint = new RowPaint(row, layout.width() - gutter, layout.rowHeight(), selected,
				view.rowGrey(row), committable ? row.outlineColor() : null, source, i, fullAlpha);
			if (!view.free() && selected) {
				// One fixed frame behind all moving content, even halfway between two entries.
				states.add(behindRows, new SpatialOverlayTransitions.State<>(new VisualKey("inventory-selection", owner, ""),
					panel.x(), panel.y(), scale, panel.alpha(), panel.present(), new InventorySelectionPaint(paint),
					panel.alpha() * source.motion().selectedCoverage()));
			}
			double rowY = panel.y() + (layout.rowCenterY(i) - layout.centerY()) * scale;
			double visible = layout.visibleFraction(i);
			states.add(new SpatialOverlayTransitions.State<>(new VisualKey("row", owner, row.key()), rowX, rowY,
				scale * layout.rowScale(i), visible * fullAlpha, panel.present(), paint,
				view.free() ? visible * panel.alpha() * opacity.background() : 0.0));
		}
		SpatialInventoryView.@Nullable Buttons buttons = view.buttons();
		if (buttons != null && retained == null) {
			addInventoryButton(states, panel, source, layout.backButton(source.sizes()), true, view.backAffordance().focused());
			if (layout.visibleFraction(buttons.intentIndex()) > 0) {
				addInventoryButton(states, panel, source, layout.intentButton(source.sizes(), buttons.intentIndex()), false,
					buttons.intentFocused() && !view.backAffordance().focused());
			}
		} else if (!view.free() && retained == null) addMappingRail(states, source, panel);
		double footerY = panel.y() + (layout.height() - layout.footerHeight()) * scale / 2.0;
		boolean forward = buttons == null && view.free() && retained == null && view.forwardAvailable();
		states.add(new SpatialOverlayTransitions.State<>(new VisualKey("footer", owner, ""), panel.x(), footerY, scale,
			panel.alpha(), panel.present(), new FooterPaint(layout.width(), layout.footerHeight(), view.backLeft(), forward, source), 0.0));
	}

	/** Like a Free row, a button takes its entire pose from the current panel, never a previous candidate's transition. */
	private static void addInventoryButton(@NotNull List<SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint>> states,
		SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> panel, @NotNull InventoryGeometry source,
		SpatialInventoryLayout.@NotNull Button button, boolean back, boolean focused) {
		@NotNull SpatialInventoryView view = source.view();
		@NotNull SpatialInventoryLayout layout = source.layout();
		@NotNull NodeLayout frame = new NodeLayout(button.width(), button.height(), source.sizes().textScale(), null);
		@NotNull VisualKey key = new VisualKey(back ? "inventory-back" : "inventory-intent", view.listKey(), back ? "" : INVENTORY_INTENT);
		focused &= source.listActive();
		@NotNull InventorySidePaint paint = back
			? new InventoryBackPaint(Component.translatable(SpatialInventoryLayout.BACK), frame,
				focused ? view.backAffordance() : SpatialInventoryView.BackAffordance.NONE, source.restingProgress(), source)
			: new InventoryIntentPaint(Component.translatable(INVENTORY_INTENT), frame, focused, source.restingProgress(),
				WheelBranchTitle.UP_RIGHT, source);
		double x = panel.x() + (button.centerX() - layout.centerX()) * panel.scale();
		double y = panel.y() + (button.centerY() - layout.centerY()) * panel.scale();
		states.add(new SpatialOverlayTransitions.State<>(key, x, y, panel.scale(), panel.alpha(), panel.present(), paint,
			backgroundCoverage(BOX_BACKGROUND_PERCENT, focused ? BOX_FOCUSED_GAIN : 1.0, panel.alpha())));
	}

	/** Anchor both side controls and the ruler to the same sampled panel, including its entry and exit scale. */
	private static void addMappingRail(@NotNull List<SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint>> states,
		@NotNull InventoryGeometry source, SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> panel) {
		@NotNull SpatialInventoryLayout layout = source.layout();
		@NotNull SpatialInventoryView view = source.view();
		double half = layout.width() / 2.0;
		double left = -half, right = half;
		double leftY = 0, rightY = 0;
		double railAlpha = panel.alpha();
		for (int i = 0; i < states.size(); i++) {
			SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state = states.get(i);
			if (state.present() != panel.present() || !state.key().owner().equals(view.listKey())) continue;
			double offset;
			if (state.data() instanceof InventorySidePaint side) {
				boolean onLeft = side instanceof InventoryBackPaint ? view.backLeft() : !view.backLeft();
				offset = sideOffset(layout, side.frame(), onLeft);
				// Use the farther painted edge on both sides of the center, including
				// Intent's upward rear frame and the rounding of odd title heights.
				int rearY = side instanceof InventoryIntentPaint intent ? intent.branchTitle().rearY() : 0;
				double extent = Math.max(side.frame().bottom(), -side.frame().top() - rearY) * state.scale() / panel.scale();
				if (onLeft) {
					left = offset;
					leftY = extent + 0.5;
				} else {
					right = offset;
					rightY = extent + 0.5;
				}
				// Back always returns with the list. Reuse its fade, not the retained
				// panel's full alpha or a timer that restarts when Intent becomes available.
				if (side instanceof InventoryBackPaint) railAlpha = state.alpha();
			} else if (state.data() instanceof InventoryBackSectorPaint) {
				offset = (view.backLeft() ? -1 : 1) * (half + NODE_TEXT_INSET);
			} else continue;
			states.set(i, new SpatialOverlayTransitions.State<>(state.key(), panel.x() + offset * panel.scale(), panel.y(),
				state.scale(), state.alpha(), state.present(), state.data(), state.backgroundAlpha()));
		}
		// An unavailable side has no exterior segment. The marker still traverses the entire panel.
		SpatialInventoryView.@NotNull Mapping mapping = view.mapping();
		double progress = mapping.sideProgress();
		double mark = progress < 0 ? -half + (-progress) * (left + half)
			: progress > 0 ? half + progress * (right - half) : mapping.panelPosition() * half;
		// Empty lists have no row band between the header and footer. Keep their
		// single ruler below both the panel and the exterior controls.
		double frameY = view.rows().isEmpty() ? 0 : (layout.rowHeight() - 1) / 2;
		double baseline = view.rows().isEmpty() ? Math.max(layout.height() / 2 + 2, Math.max(leftY, rightY) + 0.5) : 0;
		states.add(new SpatialOverlayTransitions.State<>(new VisualKey("inventory-rail", view.listKey(), ""),
			panel.x(), panel.y() + baseline * panel.scale(), panel.scale(), railAlpha, panel.present(),
			new InventoryRailPaint(left, right, mark, half, frameY, leftY, rightY), 0.0));
	}

	private static double sideOffset(@NotNull SpatialInventoryLayout panel, @NotNull NodeLayout frame, boolean left) {
		return (left ? -1 : 1) * ((panel.width() + frame.width()) / 2.0 + 2 * NODE_TEXT_INSET);
	}

	/** Back's half-disc starts just outside the panel; its measured frame stays within that outward half. */
	record InventoryBackLayout(double originX, double frameX, double radius, NodeLayout frame) {}
	static @NotNull InventoryBackLayout inventoryBackLayout(@NotNull SpatialInventoryLayout panel, @NotNull FramePainter painter,
		@NotNull Style style, boolean backLeft) {
		@NotNull NodeLayout frame = nodeLayout(painter.width(Component.translatable(SpatialInventoryLayout.BACK)),
			painter.lineHeight(), style.optionTextScale());
		double sign = backLeft ? -1.0 : 1.0;
		double origin = panel.centerX() + sign * (panel.width() / 2.0 + NODE_TEXT_INSET);
		double distance = frame.width() / 2.0 + NODE_TEXT_INSET;
		double radius = Math.max(ORBIT_MIN, Math.hypot(distance + frame.width() / 2.0, frame.height() / 2.0) + NODE_TEXT_INSET);
		return new InventoryBackLayout(origin, origin + sign * distance, radius, frame);
	}

	/** Re-measure detached content under the same viewport, retaining its finite fade and rigid projection. */
	private static SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> remeasureInventory(
		SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state, double width, double height,
		@NotNull FramePainter painter, @NotNull Style style,
		@NotNull Map<@NotNull InventoryGeometry, @NotNull InventoryGeometry> layouts, @NotNull WheelRenderAttempt attempt) {
		if (state.present()) return state; // current targets already share the freshly measured metrics
		@Nullable InventoryGeometry source = switch (state.data()) {
			case PanelPaint value -> value.geometry();
			case InventorySidePaint value -> value.geometry();
			case InventoryBackSectorPaint value -> value.geometry();
			default -> null;
		};
		if (source == null) return state;
		@NotNull InventoryGeometry resized = layouts.computeIfAbsent(source, (@NotNull InventoryGeometry value) -> {
			SpatialInventoryLayout.@NotNull Metrics metrics = SpatialInventoryLayout.measure(
				value.view(), width, height, painter.lineHeight(), style.inventoryTextScale(),
				style.inventoryMaxWidthFraction(), style.inventoryMaxHeightFraction(), inventoryWidths(value.view(), painter::width),
				attempt);
			return new InventoryGeometry(value.view(), metrics.layout(value.view(), 0, 0), value.listActive(), value.motion(),
				metrics.buttons(), value.restingProgress());
		});
		@NotNull SpatialInventoryLayout next = resized.layout();
		@NotNull SpatialInventoryLayout previous = source.layout();
		if (next.equals(previous) && resized.sizes().equals(source.sizes()) && !(state.data() instanceof InventorySidePaint)
			&& !(state.data() instanceof InventoryBackSectorPaint)) return state;
		double dx = next.centerX() - previous.centerX();
		double dy = next.centerY() - previous.centerY();
		@NotNull Paint paint = state.data();
		if (paint instanceof PanelPaint) {
			// A Free panel stores its transition position at the GUI origin (screen
			// center). Its layout center is a relative offset that expansion adds once,
			// so remeasurement must leave dx and dy at zero.
			if (source.view().free()) dx = dy = 0;
			paint = new PanelPaint(next.width(), next.height(), next.headerHeight(), resized);
		} else if (paint instanceof InventoryIntentPaint intent) {
			@NotNull NodeLayout frame = nodeLayout(painter.width(intent.label()), painter.lineHeight(), style.optionTextScale());
			boolean left = !source.view().backLeft();
			dx += sideOffset(next, frame, left) - sideOffset(previous, intent.frame(), left);
			paint = new InventoryIntentPaint(intent.label(), frame, intent.focused(), source.restingProgress(), intent.branchTitle(), source);
		} else {
			@NotNull InventoryBackLayout oldBack = inventoryBackLayout(previous, painter, style, source.view().backLeft());
			@NotNull InventoryBackLayout nextBack = inventoryBackLayout(next, painter, style, source.view().backLeft());
			if (paint instanceof InventoryBackPaint value) {
				dx = nextBack.frameX() - oldBack.frameX();
				paint = new InventoryBackPaint(value.label(), nextBack.frame(), value.back(), source.restingProgress(), source);
			} else if (paint instanceof InventoryBackSectorPaint value) {
				dx = nextBack.originX() - oldBack.originX();
				paint = new InventoryBackSectorPaint(nextBack.radius(), value.startDegrees(), source);
			}
		}
		return new SpatialOverlayTransitions.State<>(state.key(), state.x() + dx, state.y() + dy,
			state.scale(), state.alpha(), state.present(), paint, state.backgroundAlpha());
	}

	/**
	 * Selected-row background gain: only an active list whose selected row is
	 * committable and whose Back affordance is unfocused emphasizes. The
	 * session-owned committability is never reconstructed from Forward
	 * availability or the grey status.
	 */
	static double selectedRowGain(@NotNull SpatialInventoryView view, boolean listActive) {
		return listActive && view.selectedRowCommittable() && !view.backAffordance().focused()
			&& view.retainedRowKey() == null
			? INVENTORY_ACTIVE_GAIN : INVENTORY_IDLE_GAIN;
	}

	/**
	 * Logical target geometry using the same font metrics as painting. All layout
	 * coordinates are absolute GUI pixels and are not polluted by the view
	 * translation. For a logical submenu origin the facade converts
	 * rowCenterY(selectedIndex) minus guiHeight / 2 exactly once; drawFrame's
	 * RowLayout instead reports the animated displayed row position after the
	 * rigid view translation.
	 */
	public static SpatialInventoryLayout inventoryLayout(SpatialInventoryView view, double guiWidth, double guiHeight,
		int fontLineHeight, Style style) {
		Font font = font();
		ToIntFunction<FormattedText> widths = font == null ? text -> 0 : font::width;
		return inventoryLayout(view, guiWidth, guiHeight, fontLineHeight, style, widths);
	}

	/** Explicit font-width port for independent/headless callers; native measurement uses the same function. */
	public static SpatialInventoryLayout inventoryLayout(SpatialInventoryView view, double guiWidth, double guiHeight,
		int fontLineHeight, Style style, ToIntFunction<FormattedText> widths) {
		return SpatialInventoryLayout.measure(view, guiWidth, guiHeight, fontLineHeight, style.inventoryTextScale(),
			style.inventoryMaxWidthFraction(), style.inventoryMaxHeightFraction(), inventoryWidths(view, widths))
			.layout(view, guiWidth / 2.0, guiHeight / 2.0);
	}
	private static ToIntFunction<FormattedText> inventoryWidths(@org.jetbrains.annotations.Nullable SpatialInventoryView view,
		ToIntFunction<FormattedText> widths) {
		if (view == null || view.free() || view.statusMessage() == null || !view.resourceGroups().isEmpty()) return widths;
		@org.jetbrains.annotations.Nullable String key = view.status().translationKey();
		if (key == null) return widths;
		Component fallback = Component.translatable(key);
		Component message = view.statusMessage();
		return text -> widths.applyAsInt(fallback.equals(text) ? message : text);
	}

	/** Compatibility measurement for callers without a frozen stroke distance. */
	public static double itemMenuClearance(int guiWidth, int guiHeight, int fontLineHeight,
		double backLabelWidth, Style style) {
		return itemMenuClearance(guiWidth, guiHeight, fontLineHeight, backLabelWidth, style, 0.0);
	}

	/**
	 * Sole renderer-owned clearance metric: the distance from the inventory
	 * panel's forward edge to the item menu's centre at which the item menu's
	 * geometry and its toward-panel Back frame stay clear of the panel.
	 *
	 * <p>One bound is the outer sector radius conservatively extended by the
	 * selected push and multiplied by {@link #CLEARANCE_OUTER_FACTOR}. The other
	 * is the pushed Back-node centre distance plus the rounded title frame's
	 * larger half extent at the maximum existing Back scale
	 * ({@link #NODE_SELECTED_SCALE}; Back is never an eligible 1.2 follower)
	 * plus a conservative rounding margin. The caller measures the actual
	 * localized Back label; its frame uses the option text scale, never the
	 * inventory scale, the deadzone or a fixture width. Session and runtime may
	 * only consume the resulting distance.
	 */
	public static double itemMenuClearance(int guiWidth, int guiHeight, int fontLineHeight,
		double backLabelWidth, Style style, double entryStroke) {
		if (guiWidth <= 0 || guiHeight <= 0) {
			throw new IllegalArgumentException("gui dimensions must be positive");
		}
		if (fontLineHeight <= 0) {
			throw new IllegalArgumentException("fontLineHeight must be positive");
		}
		if (!Double.isFinite(backLabelWidth) || backLabelWidth < 0.0) {
			throw new IllegalArgumentException("back label width must be finite and non-negative");
		}
		if (!Double.isFinite(entryStroke) || entryStroke < 0.0) {
			throw new IllegalArgumentException("entry stroke must be finite and non-negative");
		}
		double orbit = orbitFor(Math.min(guiWidth, guiHeight));
		double backCenter = nodeRadius(1, orbit, 0.0, style.submenuRadiusScale(), entryStroke, true);
		double outerBound = CLEARANCE_OUTER_FACTOR * sectorRadius(backCenter);
		NodeLayout back = nodeLayout(backLabelWidth, fontLineHeight, style.optionTextScale());
		double halfExtent = Math.max(Math.max(Math.abs(back.left()), back.right()),
			Math.max(Math.abs(back.top()), back.bottom()));
		double backBound = backCenter + halfExtent * NODE_SELECTED_SCALE + CLEARANCE_ROUNDING_MARGIN;
		return Math.max(outerBound, backBound);
	}

	private static void add(List<SpatialOverlayTransitions.Target<VisualKey, Paint>> targets,
		VisualKey key, double x, double y, double scale, double alpha, double backgroundAlpha,
		double entryX, double entryY, Paint paint) {
		targets.add(new SpatialOverlayTransitions.Target<>(key, x, y, scale, alpha, entryX, entryY, paint, null, backgroundAlpha));
	}

	private static void paint(@NotNull WheelQuadBatch batch, @NotNull Font font,
		SpatialOverlayTransitions.@NotNull State<@NotNull VisualKey, @NotNull Paint> state, @NotNull Style style, @Nullable NodeLayout layout,
		GuideStrokeRaster.@Nullable Cache centerGuideStrokes, SpatialInventoryTextFade.@NotNull Host textHost) {
		double alpha = layerAlpha(state.data(), state.alpha(), style);
		double background = backgroundLayerAlpha(state.data(), state.backgroundAlpha(), style);
		if (alpha <= 0.0 && background <= 0.0) {
			return;
		}
		if (state.data() instanceof NodePaint node) {
			drawNode(batch, font, node, state, alpha, layout, style);
			return;
		}
		if (isRadialUnderlay(state.data())) {
			drawRadialUnderlay(batch, state, style);
			return;
		}
		if (state.data() instanceof GuidePaint guide) {
			drawGuides(batch, guide, state, alpha, style.highContrastEnabled(), centerGuideStrokes);
			return;
		}
		if (state.data() instanceof ChromePaint chrome) {
			if (!style.systemCursorActive() && !chrome.pointerHidden())
				drawPointer(batch, chrome.snapshot().pointer(), state.x(), state.y(), alpha);
			return;
		}
		if (state.data() instanceof LinkPaint links) {
			drawMenuLinks(batch, links.menus(), state.x(), state.y(), alpha);
			return;
		}
		if (state.data() instanceof TrailPaint trail) {
			for (TrailPixel pixel : trailPixels(trail.points(), state.x(), state.y(), alpha))
				batch.fill(pixel.x(), pixel.y(), pixel.x() + 1, pixel.y() + 1, pixel.color());
			return;
		}
		var pose = batch.graphics().pose();
		pose.pushPose();
		try (Cleanup pop = pose::popPose) {
			pose.translate(state.x(), state.y(), 0.0);
			pose.scale((float) state.scale(), (float) state.scale(), 1.0f);
			if (state.data() instanceof IceShards shards) {
				WheelBackIce.burst(batch, shards.frame(), shards.ageMillis(), alpha);
			} else if (state.data() instanceof PanelPaint panel) {
				int left = (int) Math.round(-panel.width() / 2.0);
				int top = (int) Math.round(-panel.height() / 2.0);
				int right = (int) Math.round(panel.width() / 2.0);
				int bottom = (int) Math.round(panel.height() / 2.0);
				int fill = withBackgroundAlpha(PANEL_BACKGROUND, state.backgroundAlpha(), style.targetOpacityPercent());
				batch.fill(left, top, right, bottom, fill);
				batch.fill(left, top, right, top + (int) Math.round(panel.headerHeight()),
					withBackgroundAlpha(PANEL_HEADER_BACKGROUND, state.backgroundAlpha(), style.targetOpacityPercent()));
				strokeRect(batch, left, top, right, bottom, withAlpha(BORDER_COLOR, alpha));
				if (state.present() && panel.geometry() != null) paintScrollIndicator(batch, panel.geometry(), right, alpha);
			} else if (state.data() instanceof InventorySelectionPaint selection) {
				drawRowFills(batch, selection.row(), style, alpha, state.backgroundAlpha());
			} else if (state.data() instanceof InventoryRailPaint rail) {
				paintMappingRail(batch, rail, alpha);
			} else if (state.data() instanceof RowPaint row) {
				paintRow(batch, font, row, style, alpha, state.backgroundAlpha(), textHost,
					SpatialItemIconRenderer::draw, SpatialFluidIconRenderer::draw);
			} else if (state.data() instanceof HeaderPaint header) {
				double left = -header.width() / 2.0 + 4.0;
				double top = -header.height() / 2.0 + 3.0;
				@org.jetbrains.annotations.Nullable SpatialInventoryView view = header.geometry() == null ? null : header.geometry().view();
				@org.jetbrains.annotations.Nullable Component message = view == null ? null : view.statusMessage();
				boolean grouped = view != null && !view.resourceGroups().isEmpty();
				@NotNull InventoryText title = inventoryHeader(header, style.inventoryTextScale(), font::width, font.getSplitter());
				drawInventoryText(batch, font, title, left, top, TEXT_DIMMED_COLOR, alpha);
				@org.jetbrains.annotations.Nullable String key = header.status().translationKey();
				if (view != null && grouped) {
					int groupIndex = 1;
					for (var group : view.resourceGroups()) {
						drawInventoryText(batch, font, group.headerText(), left, top + groupIndex++ * font.lineHeight * style.inventoryTextScale() + 2,
							header.width() - 8, style.inventoryTextScale(), group.status().grey() ? TEXT_DISABLED_COLOR : TEXT_DIMMED_COLOR, alpha);
					}
				} else if (message != null || key != null) {
					drawInventoryText(batch, font, message != null ? message : Component.translatable(key), left,
						top + font.lineHeight * style.inventoryTextScale() + 2.0, header.width() - 8.0,
						style.inventoryTextScale(), TEXT_DIMMED_COLOR, alpha);
				}
			} else if (state.data() instanceof FooterPaint footer) {
				paintFooter(footer, style.inventoryTextScale(), font::width, font.getSplitter(), new InventoryTextPainter() {
					@Override public void draw(@NotNull InventoryText text, double x, double y, int color) {
						drawInventoryText(batch, font, text, x, y, color, alpha);
					}
					@Override public void hintIcon(@NotNull FooterIcon icon, double x, double y, double scale, int color) {
						paintFooterIcon(batch, icon, x, y, scale, color, alpha);
					}
				});
			} else if (state.data() instanceof InventorySidePaint side) {
				@NotNull NodeLayout frame = side.frame();
				int left = frame.left(), right = frame.right(), top = frame.top(), bottom = frame.bottom();
				int textColor = side.focused() ? TEXT_COLOR : TEXT_DIMMED_COLOR;
				@Nullable WheelBranchTitle stack = side instanceof InventoryIntentPaint intent ? intent.branchTitle() : null;
				boolean highlighted = side.focused() && (stack != null || side.geometry().view().buttons() != null);
				batch.fill(left, top, right, bottom,
					withBackgroundAlpha(highlighted ? NODE_SELECTED_BACKGROUND : NODE_BACKGROUND,
						state.backgroundAlpha(), style.targetOpacityPercent()));
				paintTitleCue(batch, frame, stack, side.progressCoverage(), textColor, alpha, state.backgroundAlpha(), style);
				strokeRect(batch, left, top, right, bottom, withAlpha(highlighted ? BORDER_SELECTED_FALLBACK : BORDER_COLOR, alpha));
				drawText(batch, font, side.label(), left + NODE_TEXT_INSET, frame.titleTop(font.lineHeight),
					frame.titleScale(), textColor, alpha);
			}
		}
	}

	private static void paintTitleCue(@NotNull WheelQuadBatch batch, @NotNull NodeLayout frame, @Nullable WheelBranchTitle stack,
		double coverage, int textColor, double alpha, double background, @NotNull Style style) {
		if (stack != null) {
			stack.paintRear(batch, frame.left(), frame.top(), frame.right(), frame.bottom(),
				withBackgroundAlpha(BRANCH_FACE_COLOR, background, style.targetOpacityPercent()), withAlpha(BRANCH_EDGE_COLOR, alpha));
		}
		WheelBranchTitle.paintProgress(batch, frame.left(), frame.right(), frame.bottom(), coverage, withAlpha(textColor, alpha));
	}

	/**
	 * If the localized progress label is too wide, mark the running total with {@code +}.
	 * A narrower header drops the row number first, then the count, leaving just the sign.
	 */
	static @NotNull InventoryText inventoryHeader(@NotNull HeaderPaint header, double scale,
		@NotNull ToIntFunction<@NotNull FormattedText> widths, @NotNull StringSplitter splitter) {
		@Nullable SpatialInventoryView view = header.geometry() == null ? null : header.geometry().view();
		double width = header.width() - 8.0;
		@NotNull Component position = header.position();
		boolean discovering = view != null && view.discovering();
		if (discovering && widths.applyAsInt(position) * scale > width) {
			int index = view.selectedIndex(), total = view.rows().size();
			@NotNull String found = total + "+";
			position = Component.literal(index >= 0 && index < total ? (index + 1) + "/" + found : found);
			if (widths.applyAsInt(position) * scale > width) position = Component.literal(found);
			if (widths.applyAsInt(position) * scale > width) position = Component.literal("+");
		}
		// An ellipsis for an optional grouped message must not replace the final '+'.
		if (view != null && !view.resourceGroups().isEmpty() && view.statusMessage() != null
			&& (!discovering || widths.applyAsInt(position.copy().append("…")) * scale <= width)) {
			position = position.copy().append(" | ").append(view.statusMessage());
		}
		return inventoryText(position, width, scale, widths, splitter);
	}

	private static void paintScrollIndicator(@NotNull WheelQuadBatch batch, @NotNull InventoryGeometry source, int right, double alpha) {
		SpatialInventoryMotion.@Nullable Thumb thumb = source.motion().thumb();
		if (thumb == null) return;
		@NotNull SpatialInventoryLayout layout = source.layout();
		int edge = right - BORDER_THICKNESS;
		// Keep fractional track origins and subpixel thumb motion until vertex submission.
		var pose = batch.graphics().pose();
		pose.pushPose();
		try (Cleanup pop = pose::popPose) {
			pose.translate(0, layout.rowsTop() - layout.centerY(), 0);
			batch.fill(edge - 4, 0, edge, (int) Math.round(layout.rowsBottom() - layout.rowsTop()), withAlpha(BORDER_COLOR, alpha * 0.45));
			pose.translate(0, thumb.offset(), 0);
			pose.scale(1, (float) thumb.length(), 1);
			batch.fill(edge - 5, 0, edge, 1, withAlpha(TEXT_COLOR, alpha));
		}
	}

	private static void paintMappingRail(@NotNull WheelQuadBatch batch, @NotNull InventoryRailPaint rail, double alpha) {
		if (rail.frameY() == 0) {
			paintEmptyMappingRail(batch, rail, alpha);
			return;
		}
		int half = (int) Math.round(rail.halfWidth());
		int bend = half + (int) NODE_TEXT_INSET;
		// Cross the one-pixel elbow only while the entire six-pixel mark fits
		// in the panel-to-title gap. Never sweep a neighboring row or a label.
		double crossing = Math.clamp(Math.abs(rail.markX()) - bend + 1, 0.0, 1.0);
		double sideY = rail.markX() < 0 ? rail.leftY() : rail.rightY();
		@NotNull PoseStack pose = batch.graphics().pose();
		for (int sign = -1; sign <= 1; sign += 2) {
			pose.pushPose();
			try (@NotNull Cleanup pop = pose::popPose) {
				pose.translate(0, sign * rail.frameY() - 0.5, 0);
				// The original selection border (if authorized) remains the baseline.
				batch.fill(-1, 0, 1, 1, withAlpha(TEXT_COLOR, alpha));
				paintMappingHalf(batch, -half, -bend, -(int) Math.round(-rail.left()), sign * (rail.leftY() - rail.frameY()), alpha);
				paintMappingHalf(batch, half, bend, (int) Math.round(rail.right()), sign * (rail.rightY() - rail.frameY()), alpha);
				pose.translate(rail.markX(), sign * crossing * (sideY - rail.frameY()), 0);
				paintMappingMark(batch, 3, 0, 1, alpha);
			}
		}
	}

	/** From the middle of one frame edge to a panel stop or the corresponding navigation title. */
	private static void paintMappingHalf(@NotNull WheelQuadBatch batch, int edge, int bend, int stop, double dy, double alpha) {
		int sign = Integer.signum(edge);
		int light = withAlpha(TEXT_COLOR, alpha), dark = withAlpha(0xFF271C11, alpha);
		paintMappingTicks(batch, 0, edge, dark, light);
		if (Math.abs(stop) <= Math.abs(edge)) return;
		int line = withAlpha(TEXT_DIMMED_COLOR, alpha * 0.45);
		batch.fill(edge, 0, bend - sign, 1, line);
		@NotNull PoseStack pose = batch.graphics().pose();
		pose.pushPose();
		try (@NotNull Cleanup pop = pose::popPose) {
			pose.translate(0, Math.min(0, dy), 0);
			pose.scale(1, (float) (1 + Math.abs(dy)), 1);
			batch.fill(bend - sign, 0, bend, 1, line);
		}
		pose.pushPose();
		try (@NotNull Cleanup pop = pose::popPose) {
			pose.translate(0, dy, 0);
			batch.fill(bend, 0, stop, 1, line);
			paintMappingTicks(batch, bend, stop, dark, light);
			batch.fill(stop - sign, 0, stop, 1, light);
		}
	}

	private static void paintMappingTicks(@NotNull WheelQuadBatch batch, int from, int to, int dark, int light) {
		int sign = Integer.signum(to - from);
		int length = Math.abs(to - from);
		int divisions = Math.clamp(length / 8, 2, 10);
		for (int i = 1; i < divisions; i++) {
			int x = from + sign * (int) Math.round(length * (double) i / divisions);
			batch.fill(x - sign, 0, x, 1, dark);
			batch.fill(x, 0, x + sign, 1, light);
		}
	}

	private static void paintMappingMark(@NotNull WheelQuadBatch batch, int halfWidth, int top, int bottom, double alpha) {
		batch.fill(-halfWidth, top, halfWidth, bottom, withAlpha(0xFF271C11, alpha));
		batch.fill(1 - halfWidth, top, halfWidth - 1, bottom, withAlpha(0xFFFFC247, alpha));
		batch.fill(-1, top, 1, bottom, withAlpha(0xFFFFF4C7, alpha));
	}

	private static void paintEmptyMappingRail(@NotNull WheelQuadBatch batch, @NotNull InventoryRailPaint rail, double alpha) {
		int left = (int) Math.round(rail.left()), right = (int) Math.round(rail.right());
		batch.fill(left, 0, right, 1, withAlpha(TEXT_DIMMED_COLOR, alpha * 0.45));
		int divisions = Math.clamp((right - left) / 8, 4, 20);
		for (int i = 1; i < divisions; i++) {
			int x = left + (int) Math.round((right - left) * (double) i / divisions);
			if (Math.abs(x) > 2) batch.fill(x, -1, x + 1, 2, withAlpha(TEXT_DIMMED_COLOR, alpha * 0.5));
		}
		int end = withAlpha(TEXT_DIMMED_COLOR, alpha);
		batch.fill(left, -1, left + 1, 2, end);
		batch.fill(right - 1, -1, right, 2, end);
		batch.fill(-1, -1, 1, 2, withAlpha(TEXT_COLOR, alpha));
		@NotNull PoseStack pose = batch.graphics().pose();
		pose.pushPose();
		try (@NotNull Cleanup pop = pose::popPose) {
			pose.translate(rail.markX(), 0, 0);
			paintMappingMark(batch, 4, -1, 2, alpha);
		}
	}

	@NotNullByDefault
	enum FooterIcon { WHEEL, MOUSE }

	/** A seven-by-nine pixel mouse. Highlight the wheel or the moving body, distinct even without color. */
	private static void paintFooterIcon(@NotNull WheelQuadBatch batch, @NotNull FooterIcon icon, double x, double y,
		double scale, int color, double alpha) {
		batch.drainInventory();
		@NotNull PoseStack pose = batch.graphics().pose();
		pose.pushPose();
		try (@NotNull Cleanup pop = pose::popPose) {
			pose.translate(x, y, 0);
			pose.scale((float) scale, (float) scale, 1);
			int edge = withAlpha(color, alpha);
			int highlight = withAlpha(color == TEXT_DISABLED_COLOR ? TEXT_DIMMED_COLOR : TEXT_COLOR, alpha);
			batch.fill(1, 0, 6, 1, edge);
			batch.fill(0, 1, 1, 8, edge);
			batch.fill(6, 1, 7, 8, edge);
			batch.fill(1, 8, 6, 9, edge);
			if (icon == FooterIcon.WHEEL) {
				batch.fill(2, 2, 5, 5, highlight);
			} else {
				batch.fill(3, 1, 4, 4, edge);
				batch.fill(1, 4, 6, 8, highlight);
			}
		}
	}

	static void paintFooter(@NotNull FooterPaint footer, double scale,
		@NotNull ToIntFunction<@NotNull FormattedText> widths, @NotNull StringSplitter splitter, @NotNull InventoryTextPainter painter) {
		@Nullable InventoryGeometry source = footer.geometry();
		boolean free = source != null && source.view().free();
		if (source != null && source.view().retainedRowKey() != null) return;
		double left = -footer.width() / 2.0 + 4.0, right = -left, top = -footer.height() / 2.0 + 2.0;
		if (source != null && !free) {
			@NotNull Component wheel = Component.translatable(SpatialInventoryLayout.SCROLL_HINT);
			@NotNull Component mouse = Component.translatable(SpatialInventoryLayout.MOUSE_HINT);
			double room = right - left;
			double wheelWidth = widths.applyAsInt(wheel) * scale, mouseWidth = widths.applyAsInt(mouse) * scale;
			boolean stacked = wheelWidth + 4.0 + mouseWidth > room;
			double firstY = stacked ? top : 2.0 - footer.height() / 4.0;
			double secondY = stacked ? 2.5 : firstY;
			int color = source.view().backAffordance().focused() ? TEXT_DISABLED_COLOR : TEXT_DIMMED_COLOR;
			if (wheelWidth > room && mouseWidth > room) {
				// Clipping both translations can leave identical prefixes (e.g. Mouse and Mouse wheel).
				@NotNull Component arrow = Component.literal("↕");
				double arrowWidth = widths.applyAsInt(arrow) * scale;
				boolean fitsArrow = 10 * scale + arrowWidth <= room;
				double x = -(fitsArrow ? 10 * scale + arrowWidth : 7 * scale) / 2;
				painter.hintIcon(FooterIcon.WHEEL, x, firstY, scale, color);
				painter.hintIcon(FooterIcon.MOUSE, x, secondY, scale, color);
				if (fitsArrow) {
					@NotNull InventoryText hint = new InventoryText(arrow, scale, arrowWidth);
					painter.draw(hint, x + 10 * scale, firstY, color);
					painter.draw(hint, x + 10 * scale, secondY, color);
				}
				return;
			}
			wheelWidth = Math.min(room, wheelWidth);
			mouseWidth = Math.min(room, mouseWidth);
			painter.draw(inventoryText(wheel, wheelWidth, scale, widths, splitter),
				stacked ? -wheelWidth / 2.0 : left, firstY, color);
			painter.draw(inventoryText(mouse, mouseWidth, scale, widths, splitter),
				stacked ? -mouseWidth / 2.0 : right - mouseWidth, secondY, color);
			return;
		}
		double available = free ? right - left : footer.width() / 2.0 - 8.0;
		@Nullable Component action = footer.forwardAvailable() ? Component.translatable(SpatialInventoryLayout.FORWARD) : null;
		double actionWidth = action == null ? 0 : widths.applyAsInt(action) * scale;
		if (free && source.view().rows().size() > source.layout().count()) {
			@NotNull Component hint = Component.translatable(SpatialInventoryLayout.SCROLL_HINT);
			double gap = action == null ? 0.0 : 4.0;
			if (widths.applyAsInt(hint) * scale + gap + actionWidth > available) hint = Component.literal("↕");
			double hintWidth = Math.min(available, widths.applyAsInt(hint) * scale);
			boolean blocked = source.view().buttons() == null && source.view().backAffordance().focused();
			painter.draw(inventoryText(hint, hintWidth, scale, widths, splitter), footer.backLeft() ? left : right - hintWidth,
				top, blocked ? TEXT_DISABLED_COLOR : TEXT_DIMMED_COLOR);
			available -= hintWidth + gap;
		}
		if (action != null && available > 0.0) {
			double textWidth = Math.min(available, actionWidth);
			painter.draw(inventoryText(action, free ? textWidth : available, scale, widths, splitter),
				footer.backLeft() ? right - textWidth : left, top, TEXT_DIMMED_COLOR);
		}
	}

	@FunctionalInterface
	interface ItemIconPainter {
		void draw(@NotNull GuiGraphics graphics, @NotNull ItemStack stack, int x, int y, float tint, float alpha,
			SpatialInventoryView.@NotNull Row row, @NotNull WheelRenderAttempt attempt);
	}

	@FunctionalInterface
	interface FluidIconPainter {
		void draw(@NotNull GuiGraphics graphics, @NotNull Fluid fluid, @Nullable String fluidId, int x, int y, float tint, float alpha);
	}

	/** Native row submission with replaceable terminal icon draws, in the panel's projected row pose. */
	static void paintRow(@NotNull WheelQuadBatch batch, @NotNull Font font, @NotNull RowPaint paint, @NotNull Style style,
		double alpha, double backgroundAlpha, SpatialInventoryTextFade.@NotNull Host textHost,
		@NotNull ItemIconPainter items, @NotNull FluidIconPainter fluids) {
		SpatialInventoryView.@NotNull Row row = paint.row();
		int left = (int) Math.round(-paint.width() / 2.0);
		if (!paint.mapped() && paint.partial() && (paint.selected() || backgroundAlpha > 0)) {
			// Clip the original edges, not a new rectangle around the fragment. Neither
			// earlier GUI work nor the last buffered border may cross this scissor.
			batch.beforeInventoryClip();
			@Nullable Clip clip = inventoryClip(batch, -paint.width() / 2, -paint.height() / 2, paint.width() / 2, paint.height() / 2, paint, false);
			if (clip != null && batch.inventory != null) batch.inventory.beforeSlot(clip);
			if (clip != null) clipped(batch, clip, () -> {
				drawRowFills(batch, paint, style, alpha, backgroundAlpha);
				batch.hardFlush();
			});
		} else if (!paint.mapped()) {
			drawRowFills(batch, paint, style, alpha, backgroundAlpha);
		}
		int iconX = left + 5;
		double textLeft = iconX;
		// Both native icon routes cap the composed fade when writing their shader state.
		float iconAlpha = (float) alpha;
		@NotNull Component name;
		batch.attempt.stage = Stage.ICON;
		if (row.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID) {
			nx.pingwheel.common.presentation.inventory.client.ClientFluidDisplay.@org.jetbrains.annotations.Nullable Display display = row.display() == null
				? nx.pingwheel.common.presentation.inventory.client.ClientFluidDisplay.resolve(row.itemId(), row.label(), row.displayJson()) : null;
			name = display == null ? row.display().name() : display.name();
			@Nullable Fluid fluid = display != null ? display.fluid()
				: row.display().fluid();
			if (fluid != null) {
				if (iconAlpha > 0.0f) {
					clipIcon(batch, paint, iconX, () -> {
						// An escaping shared drain or restoration failure cannot be attributed to this row.
						batch.attempt.plan(Stage.FLUID_PASS);
						fluids.draw(batch.graphics(), fluid, row.itemId(), iconX, -ITEM_ICON_SIZE / 2,
							paint.grey() ? 0.65f : 1f, iconAlpha);
						batch.attempt.row = row;
					});
				}
				textLeft += ITEM_ICON_SIZE + 3.0;
			}
		} else {
			if (batch.attempt.itemIcons == null) batch.attempt.itemIcons = new SpatialItemIconRenderer.Observations();
			ClientItemDisplay.@NotNull Display display = rowDisplay(row, batch.attempt.itemIcons);
			name = display.name();
			@NotNull ItemStack stack = display.stack();
			boolean reservesIcon = !stack.isEmpty() || row.display() != null && row.display().hasIcon();
			if (reservesIcon) {
				if (!stack.isEmpty() && iconAlpha > 0.0f) {
					float tint = paint.grey() ? 0.65f : 1.0f;
					clipIcon(batch, paint, iconX, () -> items.draw(batch.graphics(), stack,
						iconX, -ITEM_ICON_SIZE / 2, tint, iconAlpha, row, batch.attempt));
				}
				textLeft += ITEM_ICON_SIZE + 3.0;
			}
		}
		batch.attempt.stage = Stage.ROW_TEXT;
		if (paint.partial() && WheelOpacity.alphaChannel(255 * alpha) == 0) return;
		double fullAlpha = targetAlpha(paint.fullAlpha(), style);
		try (@Nullable SpatialInventoryTextFade fade = paint.partial() && batch.inventory == null
			? new SpatialInventoryTextFade(textHost) : null) {
			if (fade != null) batch.hardFlush();
			paintRowText(paint, name, textLeft, style, font.lineHeight, font::width, font.getSplitter(),
				(@NotNull InventoryText text, double x, double y, int color) ->
					drawInventoryText(batch, font, text, x, y, color, alpha, paint, fullAlpha, fade));
		}
	}

	private static void drawRowFills(@NotNull WheelQuadBatch batch, @NotNull RowPaint paint, @NotNull Style style,
		double alpha, double backgroundAlpha) {
		if (!paint.selected() && backgroundAlpha <= 0) return;
		// A partial Free row already fenced the entire scissor before entering it.
		@NotNull FillPainter fills = batch.inventory != null && (paint.mapped() || !paint.partial()) ? batch.inventory : batch;
		double top = -paint.height() / 2;
		double offset = top - Math.round(top);
		if (offset == 0) {
			paintRowFills(paint, style, alpha, backgroundAlpha, fills);
			return;
		}
		// Rounding an odd row height shifts the fill by half a pixel. Correct only
		// the quads because the text, icons and clip already follow the row.
		@NotNull PoseStack pose = batch.graphics().pose();
		pose.pushPose();
		try (@NotNull Cleanup pop = pose::popPose) {
			pose.translate(0, offset, 0);
			paintRowFills(paint, style, alpha, backgroundAlpha, fills);
		}
	}

	private static void clipIcon(@NotNull WheelQuadBatch batch, @NotNull RowPaint row, int x, @NotNull Runnable draw) {
		// A resource pack's model can extend well beyond its GUI slot even on a full row.
		if (row.partial()) batch.beforeInventoryClip();
		@Nullable Clip clip = inventoryClip(batch, x, -ITEM_ICON_SIZE / 2, x + ITEM_ICON_SIZE, ITEM_ICON_SIZE / 2, row, true);
		if (clip == null) return;
		if (batch.inventory != null) batch.inventory.beforeSlot(clip);
		clipped(batch, clip, draw);
	}

	/** Production row text submission, after the unchanged native icon slot has been reserved. */
	@org.jetbrains.annotations.NotNullByDefault
	@FunctionalInterface
	interface InventoryTextPainter {
		void draw(@NotNull InventoryText text, double x, double y, int color);
		default void hintIcon(@NotNull FooterIcon icon, double x, double y, double scale, int color) {}
	}

	static void paintRowText(RowPaint paint, Component name, double textLeft, Style style, int lineHeight,
		ToIntFunction<FormattedText> widths, StringSplitter splitter, InventoryTextPainter painter) {
		SpatialInventoryView.Row row = paint.row();
		double textScale = style.inventoryTextScale();
		int right = (int) Math.round(paint.width() / 2.0);
		int top = (int) Math.round(-paint.height() / 2.0);
		Component quantity = SpatialInventoryLayout.quantity(row);
		double available = Math.max(0.0, right - 4.0 - textLeft);
		// Resource quantities retain units and approximation qualifiers before
		// descriptive text. Items keep their established half-row allocation.
		double quantityBudget = row.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID
			? available : available / 2.0;
		double quantityWidth = Math.min(widths.applyAsInt(quantity) * textScale,
			quantityBudget);
		double textTop = top + 2.0;
		int textColor = paint.grey() ? TEXT_DISABLED_COLOR : paint.selected() ? TEXT_COLOR : TEXT_DIMMED_COLOR;
		painter.draw(inventoryText(name, Math.max(0.0, right - 8.0 - quantityWidth - textLeft), textScale, widths, splitter),
			textLeft, textTop, textColor);
		painter.draw(inventoryText(quantity, quantityWidth, textScale, widths, splitter),
			right - 4.0 - quantityWidth, textTop, textColor);
		@org.jetbrains.annotations.Nullable String qualityKey = row.quality().translationKey();
		if (paint.geometry() != null && !paint.geometry().view().resourceGroups().isEmpty()) {
			Component group = Component.translatable("pingforit.inventory.group." + row.resourceKind().name().toLowerCase(java.util.Locale.ROOT));
			if (qualityKey != null) group = group.copy().append(" — ").append(Component.translatable(qualityKey));
			painter.draw(inventoryText(group, right - 4 - textLeft, textScale, widths, splitter),
				textLeft, textTop + lineHeight * textScale + 1, TEXT_DISABLED_COLOR);
			qualityKey = null;
		}
		if (qualityKey != null) {
			painter.draw(inventoryText(Component.translatable(qualityKey), right - 4.0 - textLeft, textScale, widths, splitter),
				textLeft, textTop + lineHeight * textScale + 1.0, TEXT_DISABLED_COLOR);
		}
	}

	/** The production row decoration draw seam, in the row's already-transformed local coordinates. */
	@FunctionalInterface
	interface FillPainter {
		void fill(int left, int top, int right, int bottom, int color);
	}

	static void paintRowFills(RowPaint paint, Style style, double alpha, double backgroundAlpha, FillPainter painter) {
		int left = (int) Math.round(-paint.width() / 2.0);
		int right = (int) Math.round(paint.width() / 2.0);
		int top = (int) Math.round(-paint.height() / 2.0);
		int bottom = (int) Math.round(paint.height() / 2.0);
		int background = withBackgroundAlpha(ROW_SELECTED_BACKGROUND, backgroundAlpha, style.targetOpacityPercent());
		// Selection changes the foreground immediately, but the old overlay keeps
		// drawing until its independent displayed coverage quantizes to zero.
		if ((background >>> 24) != 0) painter.fill(left + 1, top, right - 1, bottom, background);
		if (paint.outlineColor() != null) {
			int color = withAlpha(0xFF000000 | paint.outlineColor(), alpha);
			if ((color >>> 24) != 0) {
				painter.fill(left + 1, top, right - 1, top + 1, color);
				painter.fill(left + 1, bottom - 1, right - 1, bottom, color);
				painter.fill(left + 1, top + 1, left + 2, bottom - 1, color);
				painter.fill(right - 2, top + 1, right - 1, bottom - 1, color);
			}
		} else if (paint.selected()) {
			painter.fill(left + 1, top, left + 2, bottom, withAlpha(BORDER_SELECTED_FALLBACK, alpha));
		}
	}

	/** Fixed configured text scale; clipping is a content operation, never a font-size adjustment. */
	record InventoryText(FormattedText text, double scale, double width) {}
	static InventoryText inventoryText(Component label, double width, double scale,
		ToIntFunction<FormattedText> widths, StringSplitter splitter) {
		FormattedText text = label;
		// Compare in the layout's scaled units: dividing an exact-fit allocation
		// back by its scale can round down below the original font width.
		if (widths.applyAsInt(label) * scale > Math.max(0.0, width)) {
			int budget = Math.max(0, (int) Math.floor(width / scale));
			Component ellipsis = Component.literal("…");
			int suffix = widths.applyAsInt(ellipsis);
			text = suffix > budget ? FormattedText.EMPTY : FormattedText.composite(
				splitter.headByWidth(label, budget - suffix, net.minecraft.network.chat.Style.EMPTY), ellipsis);
		}
		return new InventoryText(text, scale, Math.max(0.0, width));
	}

	private static void drawInventoryText(WheelQuadBatch batch, Font font, Component label, double x, double y,
		double width, double scale, int color, double alpha) {
		if (width <= 0.0) return;
		InventoryText text = inventoryText(label, width, scale, font::width, font.getSplitter());
		drawInventoryText(batch, font, text, x, y, color, alpha);
	}

	private static void drawInventoryText(@NotNull WheelQuadBatch batch, @NotNull Font font, @NotNull InventoryText text, double x, double y,
		int color, double alpha) {
		drawInventoryText(batch, font, text, x, y, color, alpha, null, alpha, null);
	}

	private static void drawInventoryText(@NotNull WheelQuadBatch batch, @NotNull Font font, @NotNull InventoryText text,
		double x, double y, int color, double alpha, @Nullable RowPaint row, double fullAlpha, @Nullable SpatialInventoryTextFade fade) {
		double width = text.width(), scale = text.scale();
		if (width <= 0.0) return;
		// Pure text ordering cannot touch the host scissor; order before any clip is applied.
		@NotNull FormattedCharSequence ordered = Language.getInstance().getVisualOrder(text.text());
		@Nullable Clip clip = inventoryClip(batch, x, y, x + width, y + font.lineHeight * scale, row, false);
		if (clip == null) return;
		if (batch.inventory != null) {
			boolean partial = row != null && row.partial();
			@Nullable Ink ink = SpatialInventoryTextFade.ink(color, alpha, fullAlpha, partial);
			if (ink != null) batch.inventory.draw(ordered, x, y, scale, clip, ink, partial);
			return;
		}
		clipped(batch, clip, () -> {
			if (fade == null) drawText(batch, font, ordered, x, y, scale, color, alpha);
			else {
				@Nullable Ink ink = SpatialInventoryTextFade.ink(color, alpha, fullAlpha, true);
				if (ink != null) fade.draw(batch, font, ordered, x, y, scale, ink);
			}
		});
	}

	/** GuiGraphics 1.21.1 takes screen coordinates, not pose-local coordinates. */
	private static @Nullable Clip inventoryClip(@NotNull WheelQuadBatch batch, double x, double y, double right, double bottom,
		@Nullable RowPaint row, boolean icon) {
		@NotNull GuiGraphics graphics = batch.graphics();
		@NotNull Matrix4f transform = graphics.pose().last().pose();
		@NotNull Vector3f near = transform.transformPosition((float) x, (float) y, 0.0f, new Vector3f());
		@NotNull Vector3f far = transform.transformPosition((float) right, (float) bottom, 0.0f, new Vector3f());
		int leftEdge = (int) Math.ceil(near.x()), rightEdge = (int) Math.floor(far.x());
		int topEdge = (int) Math.floor(near.y()), bottomEdge = (int) Math.ceil(far.y());
		if (icon && row != null) {
			// Enclose the icon itself. A scaled row can have less than one pixel of
			// padding: rounding that box inward would cut the opposite, unoccluded end.
			leftEdge = (int) Math.floor(near.x());
			rightEdge = (int) Math.ceil(far.x());
			if (!row.mapped()) {
				transform.transformPosition((float) (-row.width() / 2), (float) (-row.height() / 2), 0, near);
				transform.transformPosition((float) (row.width() / 2), (float) (row.height() / 2), 0, far);
				leftEdge = Math.max(leftEdge, (int) Math.ceil(near.x()));
				rightEdge = Math.min(rightEdge, (int) Math.floor(far.x()));
				topEdge = Math.max(topEdge, (int) Math.ceil(near.y()));
				bottomEdge = Math.min(bottomEdge, (int) Math.floor(far.y()));
			}
			if (leftEdge >= rightEdge || topEdge >= bottomEdge) return null;
		}
		if (row != null && row.geometry() != null && (row.mapped() || row.partial())) {
			@NotNull SpatialInventoryLayout layout = row.geometry().layout();
			double center = layout.rowCenterY(row.index());
			// The clip belongs to the panel, not the scaled row. Undo only the local row
			// scale, keeping the panel's own animation and the host's outer transform.
			double scale = layout.rowScale(row.index());
			float halfWidth = icon && row.mapped() ? (float) (layout.width() / (2 * scale)) : 0;
			@NotNull Vector3f edge = transform.transformPosition(-halfWidth, (float) ((layout.rowsTop() - center) / scale), 0, new Vector3f());
			if (halfWidth > 0) leftEdge = Math.max(leftEdge, (int) Math.ceil(edge.x()));
			topEdge = Math.max(topEdge, (int) Math.ceil(edge.y()));
			transform.transformPosition(halfWidth, (float) ((layout.rowsBottom() - center) / scale), 0, edge);
			if (halfWidth > 0) rightEdge = Math.min(rightEdge, (int) Math.floor(edge.x()));
			bottomEdge = Math.min(bottomEdge, (int) Math.floor(edge.y()));
			if (topEdge >= bottomEdge || halfWidth > 0 && leftEdge >= rightEdge) return null;
		}
		return new Clip(leftEdge, topEdge, Math.max(leftEdge, rightEdge), bottomEdge);
	}

	static void clipped(@NotNull WheelQuadBatch batch, @NotNull Clip clip, @NotNull Runnable draw) {
		@NotNull GuiGraphics graphics = batch.graphics();
		batch.beforeForeign();
		@NotNull Stage stage = batch.attempt.stage;
		batch.attempt.stage = Stage.CLIP;
		graphics.enableScissor(clip.left(), clip.top(), clip.right(), clip.bottom());
		batch.attempt.stage = stage;
		try {
			draw.run();
		} catch (RuntimeException | Error failure) {
			batch.restoreClipAfterTextFailure(failure);
			throw failure;
		}
		// Normal close may flush managed text. A failure here must not retry the pop.
		batch.attempt.stage = Stage.CLIP;
		graphics.disableScissor();
		batch.attempt.stage = stage;
	}

	private static void drawText(WheelQuadBatch batch, Font font, Component label, double x, double y,
		double scale, int color, double alpha) {
		drawText(batch, font, label.getVisualOrderText(), x, y, scale, color, alpha);
	}

	private static void drawText(WheelQuadBatch batch, Font font, FormattedCharSequence label, double x, double y,
		double scale, int color, double alpha) {
		int faded = withAlpha(color, alpha);
		int channel = faded >>> 24;
		if (channel == 0) {
			return; // Minecraft would promote a transparent font colour to opaque.
		}
		if (channel < 4) {
			faded = (faded & 0x00FFFFFF) | 0x04000000;
		}
		batch.beforeForeign();
		GuiGraphics graphics = batch.graphics();
		var pose = graphics.pose();
		pose.pushPose();
		try (Cleanup pop = pose::popPose) {
			pose.translate(x, y, 0.0);
			pose.scale((float) scale, (float) scale, 1.0f);
			graphics.drawString(font, label, 0, 0, faded, false);
			batch.afterText();
		}
	}

	private static void drawNode(
		WheelQuadBatch batch,
		Font font,
		NodePaint node,
		SpatialOverlayTransitions.State<VisualKey, Paint> state,
		double alpha,
		NodeLayout layout,
		Style style
	) {
		SpatialController.ChoiceView choice = node.choice();
		boolean selected = node.selected();
		Component label = nodeLabel(choice, node.label());
		int left = layout.left();
		int top = layout.top();
		int right = layout.right();
		int bottom = layout.bottom();
		int textColor = choice.disabled() ? TEXT_DISABLED_COLOR : selected ? TEXT_COLOR : TEXT_DIMMED_COLOR;

		var pose = batch.graphics().pose();
		pose.pushPose();

		try (Cleanup pop = pose::popPose) {
			pose.translate(state.x(), state.y(), 0.0);
			pose.scale((float) state.scale(), (float) state.scale(), 1.0f);
			// Independent background coverage: the box's 60% layer by itself,
			// never multiplied into the foreground border/text alpha below.
			batch.fill(left, top, right, bottom,
				withBackgroundAlpha(selected ? NODE_SELECTED_BACKGROUND : NODE_BACKGROUND,
					state.backgroundAlpha(), style.targetOpacityPercent()));
			if (node.ice() != null) WheelBackIce.cover(batch, layout, node.ice().melt(), alpha);
			@Nullable WheelBranchTitle stack = node.branchTitle();
			if (stack != null || node.drawsBackProgress()) {
				paintTitleCue(batch, layout, stack, node.progressCoverage(), textColor, alpha, state.backgroundAlpha(), style);
			}

			int borderColor = nodeBorderColor(choice, selected);

			if (choice.disabled() || choice.reserved()) {
				dashedRect(batch, left, top, right, bottom, withAlpha(borderColor, alpha * DISABLED_ALPHA_FACTOR));
			} else {
				strokeRect(batch, left, top, right, bottom, withAlpha(borderColor, alpha));
			}

			drawText(batch, font, label, left + 4.0,
				layout.titleTop(font.lineHeight), layout.titleScale(), textColor, alpha);
			@Nullable DetailLayout detail = layout.detail();
			if (detail != null) {
				for (int i = 0; i < detail.lines().size(); i++) {
					DetailLine line = detail.lines().get(i);
					drawText(batch, font, Language.getInstance().getVisualOrder(line.text()),
						line.left(detail.scale()), detail.top() + i * font.lineHeight * detail.scale(),
						detail.scale(), textColor, alpha);
				}
			}
		}
	}

	/** Keeps the renderer defensive when an older projection still supplies no Back label. */
	private static Component nodeLabel(SpatialController.ChoiceView choice, @Nullable Component resolved) {
		if (resolved != null && !resolved.getString().isBlank()) return resolved;
		return choice.back() ? Component.translatable("pingforit.spatial.back") : Component.empty();
	}

	static boolean isRadialUnderlay(Object data) {
		return data instanceof SectorPaint || data instanceof InventoryBackSectorPaint;
	}

	/** Primitive draw port shared by native submission and recording production-frame tests. */
	@FunctionalInterface
	interface RadialUnderlayPainter {
		void draw(double radius, double startDegrees, double spanDegrees, int rgb, double coverage, double opacityPercent);
	}

	/** Only circular underlays take this route; rectangular backgrounds and foreground never do. */
	static void paintRadialUnderlay(SpatialOverlayTransitions.State<VisualKey, Paint> state, Style style,
		RadialUnderlayPainter painter) {
		if (!isRadialUnderlay(state.data()) || backgroundChannel(state.backgroundAlpha(), style.opacityPercent()) == 0) return;
		if (state.data() instanceof SectorPaint sector) {
			painter.draw(sector.radius(), sector.choice().startDegrees(), sector.choice().spanDegrees(),
				SECTOR_BACKGROUND, state.backgroundAlpha(), style.opacityPercent());
		} else if (state.data() instanceof InventoryBackSectorPaint sector) {
			painter.draw(sector.radius(), sector.startDegrees(), sector.spanDegrees(),
				SECTOR_BACKGROUND, state.backgroundAlpha(), style.opacityPercent());
		}
	}

	private static void drawRadialUnderlay(WheelQuadBatch batch,
		SpatialOverlayTransitions.State<VisualKey, Paint> state, Style style) {
		GuiGraphics graphics = batch.graphics();
		var pose = graphics.pose();
		pose.pushPose();
		try (Cleanup pop = pose::popPose) {
			pose.translate(state.x(), state.y(), 0.0);
			pose.scale((float) state.scale(), (float) state.scale(), 1.0f);
			paintRadialUnderlay(state, style, (radius, start, span, rgb, coverage, opacity) -> {
				// The frame brackets the mesh as a group; tell the batch about the external queue.
				batch.beforeForeign();
				RadialGradient.draw(graphics, radius, start, span, rgb, coverage, opacity);
			});
		}
	}

	/**
	 * Paints one menu's centre guides as straight one-pixel strokes at the
	 * menu's own origin, under the same rigid view translation as its backdrop.
	 * Both styles use the guide's transition-fade alpha, never layer opacity.
	 * Guides are ordinary fills: under a transparent underlay they may be the
	 * frame's first fill and borrow the host GUI's stock queue, while only real
	 * radial-underlay switches and focused draws hard-drain it.
	 */
	static void drawGuides(WheelQuadBatch batch, GuidePaint guide,
		SpatialOverlayTransitions.State<VisualKey, Paint> state, double alpha) {
		drawGuides(batch, guide, state, alpha, false, null);
	}

	private static void drawGuides(WheelQuadBatch batch, GuidePaint guide,
		SpatialOverlayTransitions.State<VisualKey, Paint> state, double alpha, boolean highContrastEnabled,
		GuideStrokeRaster.@Nullable Cache centerGuideStrokes) {
		int color = withAlpha(highContrastEnabled ? HIGH_CONTRAST_GUIDE_CORE : GUIDE_COLOR, alpha);
		if ((color >>> 24) == 0) {
			return;
		}
		var pose = batch.graphics().pose();
		pose.pushPose();
		try (Cleanup pop = pose::popPose) {
			pose.translate(state.x(), state.y(), 0.0);
			pose.scale((float) state.scale(), (float) state.scale(), 1.0f);
			if (highContrastEnabled) {
				int edgeColor = withAlpha(HIGH_CONTRAST_GUIDE_EDGE, alpha);
				@Unmodifiable List<GuideStrokeRaster.Run> runs = centerGuideStrokes == null
					? GuideStrokeRaster.rasterize(guide) : centerGuideStrokes.runs(guide);
				for (GuideStrokeRaster.Run run : runs) {
					batch.fill(run.start(), run.y(), run.end(), run.y() + 1, run.core() ? color : edgeColor);
				}
				return;
			}
			for (GuideLine boundary : guide.boundaries()) {
				line(batch, boundary.x1(), boundary.y1(), boundary.x2(), boundary.y2(), color, BORDER_THICKNESS);
			}
			for (GuideLine segment : guide.circle()) {
				line(batch, segment.x1(), segment.y1(), segment.x2(), segment.y2(), color, BORDER_THICKNESS);
			}
			for (GuideLine segment : guide.strokeCircle()) {
				line(batch, segment.x1(), segment.y1(), segment.x2(), segment.y2(), color, BORDER_THICKNESS);
			}
		}
	}

	/**
	 * Pure scanline probe for one backdrop row, in coordinates relative to the
	 * sector origin: {@code bounds[0]} is the leftmost and {@code bounds[1]} the
	 * rightmost covered x, and {@code bounds[0] > bounds[1]} means the row is
	 * empty. Exact for the supported spans the controller emits: a convex sector
	 * of at most a half turn, or a full disc. Retained for CPU geometry callers;
	 * native underlay painting uses the radial vertex mesh instead.
	 */
	static double[] sectorRowBounds(double dy, double radius, double startDegrees, double spanDegrees) {
		double[] bounds = new double[2];
		sectorRow(dy, radius, startDegrees, spanDegrees, bounds);
		return bounds;
	}

	private static void sectorRow(double dy, double radius, double startDegrees, double spanDegrees, double[] bounds) {
		bounds[0] = Double.POSITIVE_INFINITY;
		bounds[1] = Double.NEGATIVE_INFINITY;
		if (!(radius > 0.0) || !(spanDegrees > 0.0)) {
			return;
		}
		double halfWidthSquared = radius * radius - dy * dy;
		if (halfWidthSquared < 0.0) {
			return;
		}
		double halfWidth = Math.sqrt(halfWidthSquared);
		// The row through the origin meets the shared sector vertex; the covered
		// side is decided by the row's own horizontal bearings.
		if (dy == 0.0) {
			boolean right = bearingWithin(90.0, startDegrees, spanDegrees);
			boolean left = bearingWithin(-90.0, startDegrees, spanDegrees);
			if (right || left) {
				bounds[0] = left ? -halfWidth : 0.0;
				bounds[1] = right ? halfWidth : 0.0;
			}
			return;
		}
		// A convex sector's row interval ends on the circle or on one of its two
		// radial edges, so the inside candidates bound the interval exactly.
		considerRowPoint(bounds, -halfWidth, dy, radius, startDegrees, spanDegrees);
		considerRowPoint(bounds, halfWidth, dy, radius, startDegrees, spanDegrees);
		for (int edge = 0; edge < 2; edge++) {
			double radians = Math.toRadians(startDegrees + edge * spanDegrees);
			double cosine = Math.cos(radians);
			if (Math.abs(cosine) < 1.0e-9) {
				continue; // a horizontal edge only meets the origin row
			}
			double distance = -dy / cosine;
			if (distance < 0.0) {
				continue; // the edge points away from this row
			}
			considerRowPoint(bounds, distance * Math.sin(radians), dy, radius, startDegrees, spanDegrees);
		}
	}

	private static void considerRowPoint(double[] bounds, double x, double dy, double radius,
		double startDegrees, double spanDegrees) {
		if (x * x + dy * dy > radius * radius + 1.0e-9) {
			return;
		}
		if (!bearingWithin(Math.toDegrees(Math.atan2(x, -dy)), startDegrees, spanDegrees)) {
			return;
		}
		if (x < bounds[0]) bounds[0] = x;
		if (x > bounds[1]) bounds[1] = x;
	}

	private static boolean bearingWithin(double bearingDegrees, double startDegrees, double spanDegrees) {
		if (spanDegrees >= 360.0) {
			return true;
		}
		double offset = (bearingDegrees - startDegrees) % 360.0;
		if (offset < 0.0) offset += 360.0;
		if (offset >= 360.0 - 1.0e-9) offset = 0.0;
		return offset <= spanDegrees + 1.0e-9;
	}

	private static void drawMenuLinks(
		WheelQuadBatch batch,
		@Unmodifiable List<SpatialController.MenuView> menus,
		double centerX,
		double centerY,
		double alpha
	) {
		for (int i = 1; i < menus.size(); i++) {
			SpatialController.MenuView menu = menus.get(i);
			SpatialController.Point parent = menu.parentOrigin();
			SpatialController.Point child = menu.origin();

			line(
				batch,
				centerX + parent.x(),
				centerY + parent.y(),
				centerX + child.x(),
				centerY + child.y(),
				withAlpha(GUIDE_COLOR, alpha),
				BORDER_THICKNESS);
		}
	}

	record TrailPixel(int x, int y, int color) {}
	/** At most nine pixels per retained point; overlapping rounded squares use max alpha, never additive paint. */
	static List<TrailPixel> trailPixels(List<SpatialController.Point> trail, double centerX, double centerY, double alpha) {
		Map<Long, TrailPixel> pixels = new LinkedHashMap<>();
		int size = trail.size();

		for (int i = 0; i < size; i++) {
			SpatialController.Point point = trail.get(i);
			int x = (int) Math.round(centerX + point.x());
			int y = (int) Math.round(centerY + point.y());
			double progress = size <= 1 ? 1.0 : (double) i / (size - 1);
			int color = withAlpha(TRAIL_COLOR, alpha * (0.15 + 0.65 * progress));
			if ((color >>> 24) == 0) continue;
			for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
				int px = x + dx, py = y + dy;
				long key = ((long) px << 32) | (py & 0xFFFFFFFFL);
				TrailPixel old = pixels.get(key);
				if (old == null || (old.color() >>> 24) < (color >>> 24)) pixels.put(key, new TrailPixel(px, py, color));
			}
		}
		return List.copyOf(pixels.values());
	}

	private static void drawPointer(
		WheelQuadBatch batch,
		SpatialController.@Nullable Point pointer,
		double centerX,
		double centerY,
		double alpha
	) {
		if (pointer == null) {
			return;
		}

		int x = (int) Math.round(centerX + pointer.x());
		int y = (int) Math.round(centerY + pointer.y());
		int arm = 5;

		int color = withAlpha(POINTER_COLOR, alpha);
		batch.fill(x - arm, y, x + arm + 1, y + 1, color);
		batch.fill(x, y - arm, x + 1, y + arm + 1, color);
		batch.fill(x - 1, y - 1, x + 2, y + 2, color);
	}

	/**
	 * Emits one integer rectangle per interpolated step of a straight stroke. The
	 * step never exceeds one pixel along the dominant axis. Fractional endpoints
	 * decide the step count and rounding; repeated pixels and order are preserved.
	 */
	private static void line(FillPainter painter, double x1, double y1, double x2, double y2, int color, int thickness) {
		double dx = x2 - x1;
		double dy = y2 - y1;
		int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)));
		int half = thickness / 2;

		for (int i = 0; i <= steps; i++) {
			double t = steps == 0 ? 0.0 : (double) i / steps;
			int x = (int) Math.round(x1 + dx * t) - half;
			int y = (int) Math.round(y1 + dy * t) - half;
			painter.fill(x, y, x + thickness, y + thickness, color);
		}
	}

	private static void strokeRect(WheelQuadBatch batch, int left, int top, int right, int bottom, int color) {
		batch.fill(left, top, right, top + BORDER_THICKNESS, color);
		batch.fill(left, bottom - BORDER_THICKNESS, right, bottom, color);
		batch.fill(left, top, left + BORDER_THICKNESS, bottom, color);
		batch.fill(right - BORDER_THICKNESS, top, right, bottom, color);
	}

	private static void dashedRect(WheelQuadBatch batch, int left, int top, int right, int bottom, int color) {
		dashedLine(batch, left, top, right, top, color);
		dashedLine(batch, right, top, right, bottom, color);
		dashedLine(batch, right, bottom, left, bottom, color);
		dashedLine(batch, left, bottom, left, top, color);
	}

	private static void dashedLine(WheelQuadBatch batch, int x1, int y1, int x2, int y2, int color) {
		int dash = 3;
		int gap = 3;
		double dx = x2 - x1;
		double dy = y2 - y1;
		int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)));

		for (int i = 0; i <= steps; i++) {
			if (i % (dash + gap) >= dash) {
				continue;
			}

			double t = steps == 0 ? 0.0 : (double) i / steps;
			int x = (int) Math.round(x1 + dx * t);
			int y = (int) Math.round(y1 + dy * t);
			batch.fill(x, y, x + 1, y + 1, color);
		}
	}

	/**
	 * Border colour for one radial choice. A choice carrying a detached Ping Type
	 * outline uses that colour in both focus states; a choice without one keeps
	 * the legacy selected fallback (including its {@code ping:} action form) and
	 * the ordinary border colour when unfocused. The opaque action is never
	 * decoded for a typed choice.
	 */
	static int nodeBorderColor(SpatialController.ChoiceView choice, boolean selected) {
		if (choice.outlineColor() != null) {
			return 0xFF000000 | choice.outlineColor();
		}

		return selected ? accentColor(choice.action()) : BORDER_COLOR;
	}

	private static int accentColor(String action) {
		if (action != null && action.startsWith("ping:")) {
			return PingTypeCatalog.builtIn()
				.findById(action.substring("ping:".length()))
				.map(pingType -> 0xFF000000 | pingType.outlineColor())
				.orElse(BORDER_SELECTED_FALLBACK);
		}

		return BORDER_SELECTED_FALLBACK;
	}

	/**
	 * Production row display seam: the same resolution the row paint path uses.
	 * The encoded display value is decoded with the current client registry
	 * context, and a missing or failed value keeps the native bare stack and
	 * registry translation key.
	 */
	static ClientItemDisplay.Display rowDisplay(SpatialInventoryView.Row row) {
		return rowDisplay(row, new SpatialItemIconRenderer.Observations());
	}

	static ClientItemDisplay.Display rowDisplay(SpatialInventoryView.Row row,
		SpatialItemIconRenderer.Observations observations) {
		SpatialInventoryView.@org.jetbrains.annotations.Nullable RowDisplay display = row.display();
		if (display != null) return new ClientItemDisplay.Display(observations.icon(row, display::icon), display.name());
		if (row.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID)
			return new ClientItemDisplay.Display(ItemStack.EMPTY,
				nx.pingwheel.common.presentation.inventory.client.ClientFluidDisplay.resolve(row.itemId(), row.label(), row.displayJson()).name());
		return ClientItemDisplay.resolve(row.itemId(), row.label(), row.displayJson());
	}

	/** Explicit-registry form of the row display seam, used by headless tests. */
	static ClientItemDisplay.Display rowDisplay(SpatialInventoryView.Row row, HolderLookup.Provider registryAccess) {
		if (row.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID) return rowDisplay(row);
		return ClientItemDisplay.resolve(registryAccess, row.itemId(), row.label(), row.displayJson());
	}

	public static @Nullable Font font() {
		@Nullable Minecraft game = Minecraft.getInstance();
		return game == null ? null : game.font;
	}

	/** Viewport-derived child orbit, clamped to the half-scale window. */
	static double orbitFor(double smallestGuiDimension) {
		return clamp(smallestGuiDimension * ORBIT_RATIO, ORBIT_MIN, ORBIT_MAX);
	}

	static int withAlpha(int color, double alpha) {
		int channel = WheelOpacity.alphaChannel((color >>> 24) * alpha);
		return (channel << 24) | (color & 0x00FFFFFF);
	}

	/**
	 * Exponential smoothing fraction for one bounded elapsed interval. A
	 * negative clock delta clamps to zero and an exceptionally long gap clamps to
	 * {@link #MAX_FRAME_MILLIS}, so a paused or rewound clock can never snap a
	 * node to its target. Because the fraction is purely time based,
	 * {@code (1 - f(dt1)) * (1 - f(dt2))} equals {@code 1 - f(dt1 + dt2)} for any
	 * partition of the same interval.
	 */
	static double smoothingFactor(double elapsedMillis, double ratePerMilli) {
		double bounded = clamp(elapsedMillis, 0.0, MAX_FRAME_MILLIS);
		return 1.0 - Math.exp(-ratePerMilli * bounded);
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}

}
