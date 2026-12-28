package nx.pingwheel.common.client.spatial;

import net.minecraft.network.chat.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import nx.pingwheel.common.presentation.inventory.InventoryFailureReason;
import nx.pingwheel.common.presentation.inventory.InventoryResourceKind;
import nx.pingwheel.common.presentation.inventory.client.ClientInventoryDiagnostics;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import nx.pingwheel.common.client.spatial.SpatialController.Point;
import nx.pingwheel.common.client.spatial.SpatialController.PrimaryPress;
import nx.pingwheel.common.client.spatial.SpatialController.Viewport;
import nx.pingwheel.common.config.InventoryInteractionMode;
import nx.pingwheel.common.config.SpatialSelectorSettings;
import nx.pingwheel.common.config.WheelControlMode;
import nx.pingwheel.common.domain.BlockFace;
import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.interaction.cancel.WorldVector;
import nx.pingwheel.common.interaction.CapturedPingContext;
import nx.pingwheel.common.interaction.InteractionToken;
import nx.pingwheel.common.interaction.state.SelectorReleaseProposal.Admission;
import nx.pingwheel.common.interaction.candidate.PreciseTargetType;
import nx.pingwheel.common.presentation.PresentationLimits;
import nx.pingwheel.common.presentation.PresentationPropertyIntent;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.render.SpatialInventoryLayout;
import nx.pingwheel.common.render.SpatialInventoryView;
import nx.pingwheel.common.render.SpatialInventoryView.Status;

/**
 * Headless native selector facade over the radial controller and streamed list.
 * Capture allocation, observations, authorization, networking and actual-open
 * lifecycle guards are external. This instance can open and release only once.
 * Layout and logical pointer positions are GUI-centre-relative. An opaque level
 * identity fences live updates but grants no world access to this model.
 *
 * @param <R> detached opaque inventory-selection reference owned by the backend
 */
public final class SpatialSelectorSession<R> implements NativeSelectorInput.Sink {

	/** Narrow capture port, not another identity model or candidate allocator. */
	public record CapturedTarget(String candidateId, ResolvedTarget resolvedTarget,
		Optional<BlockFace> face, Optional<WorldVector> hit) {
		public CapturedTarget {
			requireId(candidateId);
			Objects.requireNonNull(resolvedTarget); Objects.requireNonNull(face); Objects.requireNonNull(hit);
			if (face.isPresent() && !(resolvedTarget.target() instanceof Target.BlockTarget)
				&& !(resolvedTarget.target() instanceof Target.ExternalBlockTarget))
				throw new IllegalArgumentException("a hit face belongs only to an ordinary or external block");
			hit.ifPresent(point -> {
				if (!Double.isFinite(point.x()) || !Double.isFinite(point.y()) || !Double.isFinite(point.z()))
					throw new IllegalArgumentException("hit must be finite");
			});
		}
	}

	/** A target/request/session fence supplied by the observation owner. */
	public record ContentFence(long selectorSession, long requestId, long previewSession, String candidateId) {
		public ContentFence { requireId(candidateId); }
	}

	/**
	 * Only already-authorized detached values and effective property Ping Types
	 * enter here. {@code groupPath} is the declared navigation-group chain this
	 * entry renders under; an empty path keeps the established top-level row.
	 */
	public record Property(String id, String labelKey, PresentationPropertyRef ref,
		PresentationValue observedValue, List<PingType> allowedTypes, PingType defaultType, List<String> groupPath) {
		public Property {
			requireId(id); Objects.requireNonNull(labelKey); Objects.requireNonNull(ref); Objects.requireNonNull(observedValue);
			PresentationLimits.validate(observedValue);
			allowedTypes = checkedTypes(allowedTypes, defaultType);
			groupPath = List.copyOf(Objects.requireNonNull(groupPath));
		}

		/** Convenience for a top-level property that renders without a navigation group. */
		public Property(String id, String labelKey, PresentationPropertyRef ref,
			PresentationValue observedValue, List<PingType> allowedTypes, PingType defaultType) {
			this(id, labelKey, ref, observedValue, allowedTypes, defaultType, List.of());
		}
	}

	/**
	 * One declared pure-navigation content group. Its own entry never commits an
	 * action. {@code path} is the stable group-step chain from the content root,
	 * one element per nesting level; every property whose {@code groupPath}
	 * starts with it renders below it. A group with no visible member choice is
	 * omitted instead of becoming a dead selectable root.
	 */
	public record ContentGroup(List<String> path, String labelKey) {
		public ContentGroup {
			path = List.copyOf(Objects.requireNonNull(path));
			Objects.requireNonNull(labelKey);
			if (path.isEmpty()) throw new IllegalArgumentException("empty content group path");
			for (String step : path) requireId(step);
		}
	}

	/**
	 * Count is display-only; null is unknown, never synthesized to zero or sent.
	 * {@code displayJson} is the immutable server-bounded encoded display value;
	 * null keeps the native registry-name fallback.
	 */
	public record InventoryRow<R>(InventoryResourceKind resourceKind, String key, String label, @Nullable Long count, @Nullable String itemId,
		@Nullable String displayJson, Status quality, R reference) {
		public InventoryRow {
			requireId(key); Objects.requireNonNull(label); Objects.requireNonNull(quality); Objects.requireNonNull(reference);
			if (count != null && count < 0) throw new IllegalArgumentException("negative display count");
		}

		/** Compatibility form without encoded display data. */
		public InventoryRow(String key, String label, @Nullable Long count, @Nullable String itemId, Status quality, R reference) {
			this(InventoryResourceKind.ITEM, key, label, count, itemId, null, quality, reference);
		}
		public InventoryRow(String key, String label, @Nullable Long count, @Nullable String itemId, @Nullable String displayJson, Status quality, R reference) {
			this(InventoryResourceKind.ITEM, key, label, count, itemId, displayJson, quality, reference);
		}
	}
	public record InventoryGroup(InventoryResourceKind resourceKind, String labelKey, Status status,
		@Unmodifiable List<PingType> allowedTypes, @Nullable PingType defaultType, boolean reset, @Nullable Component statusMessage) {
		public InventoryGroup(InventoryResourceKind resourceKind, String labelKey, Status status,
			List<PingType> allowedTypes, @Nullable PingType defaultType, boolean reset) {
			this(resourceKind, labelKey, status, List.copyOf(allowedTypes), defaultType, reset, null);
		}
		public InventoryGroup { allowedTypes = checkedTypes(allowedTypes, defaultType); }
	}

	/** Rows may be a sparse discovery/update batch; status owns completeness independently. */
	public record InventoryPreview<R>(String labelKey, Status status, @Unmodifiable List<InventoryRow<R>> rows,
		@Unmodifiable List<PingType> allowedItemTypes, @Nullable PingType defaultItemType,
		@Unmodifiable List<InventoryGroup> resourceGroups, @Nullable Component statusMessage,
		@Nullable InventoryFailureReason terminalReason) {
		public InventoryPreview(String labelKey, Status status, List<InventoryRow<R>> rows, List<PingType> allowedItemTypes,
			@Nullable PingType defaultItemType, List<InventoryGroup> resourceGroups) {
			this(labelKey, status, List.copyOf(rows), List.copyOf(allowedItemTypes), defaultItemType, List.copyOf(resourceGroups), null, null);
		}
		public InventoryPreview(String labelKey, Status status, List<InventoryRow<R>> rows, List<PingType> allowedItemTypes,
			@Nullable PingType defaultItemType, List<InventoryGroup> resourceGroups, @Nullable Component statusMessage) {
			this(labelKey, status, List.copyOf(rows), List.copyOf(allowedItemTypes), defaultItemType, List.copyOf(resourceGroups),
				statusMessage, null);
		}
		public InventoryPreview(String labelKey, Status status, List<InventoryRow<R>> rows, List<PingType> allowedItemTypes, @Nullable PingType defaultItemType) {
			this(labelKey, status, rows, allowedItemTypes, defaultItemType, List.of());
		}
		public InventoryPreview {
			resourceGroups = List.copyOf(resourceGroups);
			Objects.requireNonNull(labelKey); Objects.requireNonNull(status); rows = List.copyOf(rows);
			allowedItemTypes = checkedTypes(allowedItemTypes, defaultItemType);
			Set<String> seen = new HashSet<>();
			for (InventoryRow<R> row : rows)
				if (!seen.add(row.key())) throw new IllegalArgumentException("duplicate inventory row");
		}
		public @Unmodifiable List<PingType> allowed(InventoryResourceKind kind) {
			return resourceGroups.isEmpty() ? allowedItemTypes : resourceGroups.stream().filter(group -> group.resourceKind() == kind
				&& !unavailable(group.status())).findFirst().map(InventoryGroup::allowedTypes).orElse(List.of());
		}
		public @Nullable PingType defaultType(InventoryResourceKind kind) {
			return resourceGroups.isEmpty() ? defaultItemType : resourceGroups.stream().filter(group -> group.resourceKind() == kind
				&& !unavailable(group.status())).map(InventoryGroup::defaultType).filter(Objects::nonNull).findFirst().orElse(null);
		}
	}

	/**
	 * A complete authorized property projection, its declared pure-navigation
	 * groups, and an optional sparse inventory batch. An
	 * unavailable/invalid/expired update, or reset, clears old rows and
	 * references before applying data. Revision is monotonic within this fence.
	 * Every property group path must be declared together with its full ancestor
	 * chain, and a group path that no property references is inert.
	 */
	public record ContentProjection<R>(ContentFence fence, long revision, boolean reset, Status status,
		List<Property> properties, @Nullable InventoryPreview<R> inventory, List<ContentGroup> groups) {
		public ContentProjection {
			Objects.requireNonNull(fence); Objects.requireNonNull(status); properties = List.copyOf(properties);
			groups = List.copyOf(Objects.requireNonNull(groups));
			Set<String> seen = new HashSet<>();
			for (Property property : properties)
				if (!seen.add(property.id())) throw new IllegalArgumentException("duplicate property");
			Set<List<String>> declared = new HashSet<>();
			for (ContentGroup group : groups)
				if (!declared.add(group.path())) throw new IllegalArgumentException("duplicate content group");
			for (ContentGroup group : groups)
				for (int depth = 1; depth < group.path().size(); depth++)
					if (!declared.contains(group.path().subList(0, depth)))
						throw new IllegalArgumentException("content group parent is not declared");
			for (Property property : properties)
				for (int depth = 1; depth <= property.groupPath().size(); depth++)
					if (!declared.contains(property.groupPath().subList(0, depth)))
						throw new IllegalArgumentException("property group is not declared");
		}

		/** Convenience for a projection without navigation groups. */
		public ContentProjection(ContentFence fence, long revision, boolean reset, Status status,
			List<Property> properties, @Nullable InventoryPreview<R> inventory) {
			this(fence, revision, reset, status, properties, inventory, List.of());
		}
	}

	/**
	 * Must prefer actual authorized local observations and use server fallback only
	 * when local observation is unavailable. Null means no new update, not a clear;
	 * resets/unavailability must be returned explicitly. No raw sender/store port.
	 */
	@FunctionalInterface
	public interface ContentPort<R> {
		@Nullable ContentProjection<@NotNull R> read(@NotNull CapturedTarget target, @NotNull ContentFence fence);
	}

	/** Immutable layout supplied by the native layout owner, not prototype row literals. */
	public record ListGeometry(int visibleRows, double width, double headerHeight, double rowHeight,
		double footerHeight, double childClearance, SpatialInventoryLayout.@NotNull ButtonSizes buttons) {
		public ListGeometry(int visibleRows, double width, double headerHeight, double rowHeight,
			double footerHeight, double childClearance) {
			this(visibleRows, width, headerHeight, rowHeight, footerHeight, childClearance, SpatialInventoryLayout.ButtonSizes.DEFAULT);
		}
		public ListGeometry {
			Objects.requireNonNull(buttons, "buttons");
			if (visibleRows <= 0 || !positive(width) || !positive(rowHeight)
				|| !nonNegative(headerHeight) || !nonNegative(footerHeight) || !positive(childClearance))
				throw new IllegalArgumentException("invalid list geometry");
		}
		public SpatialInventoryLayout layout(SpatialInventoryView view) {
			return SpatialInventoryLayout.of(view, 0.0, 0.0, width, headerHeight, rowHeight, footerHeight);
		}
		/** Copy dimensions from the native renderer's logical layout, never animated paint geometry. */
		public static ListGeometry fromLayout(int visibleRows, SpatialInventoryLayout layout, double childClearance) {
			return new ListGeometry(visibleRows, layout.width(), layout.headerHeight(), layout.rowHeight(),
				layout.footerHeight(), childClearance);
		}
		public static @NotNull ListGeometry fromMetrics(SpatialInventoryLayout.@NotNull Metrics metrics, double childClearance) {
			return new ListGeometry(metrics.visibleRows(), metrics.width(), metrics.headerHeight(), metrics.rowHeight(),
				metrics.footerHeight(), childClearance, metrics.buttons());
		}
	}

	/** Frozen radial/list frame; session/list keys fence transition identities across opens. */
	public record Snapshot(boolean active, String sessionKey, SpatialSelectorSettings.Snapshot settings,
		ContentFence contentFence, Status contentStatus, SpatialController.Snapshot radial,
		InventoryListModel.Snapshot inventory, SpatialInventoryView inventoryView, @Nullable PreciseFrame preciseFrame,
		@Nullable Viewport viewport, long pageGeneration) {
		public Snapshot(boolean active, @NotNull String sessionKey, SpatialSelectorSettings.@NotNull Snapshot settings,
			@NotNull ContentFence contentFence, @NotNull Status contentStatus, SpatialController.@NotNull Snapshot radial,
			InventoryListModel.@NotNull Snapshot inventory, @NotNull SpatialInventoryView inventoryView, @Nullable PreciseFrame preciseFrame,
			@Nullable Viewport viewport) {
			this(active, sessionKey, settings, contentFence, contentStatus, radial, inventory, inventoryView, preciseFrame, viewport, 0);
		}
		public Snapshot(boolean active, String sessionKey, SpatialSelectorSettings.Snapshot settings,
			ContentFence contentFence, Status contentStatus, SpatialController.Snapshot radial,
			InventoryListModel.Snapshot inventory, SpatialInventoryView inventoryView, PreciseFrame preciseFrame) {
			this(active, sessionKey, settings, contentFence, contentStatus, radial, inventory, inventoryView, preciseFrame, null, 0);
		}
	}

	/** Detached atomic paint payload, including each candidate's own capture ray and generation-scoped ID. */
	public record PreciseFrame(long revision, Map<String, CapturedTarget> choices, Map<String, CapturedPingContext> contexts) {
		public PreciseFrame { choices = Map.copyOf(choices); contexts = Map.copyOf(contexts); }
	}

	private final CapturedTarget ordinary;
	private Map<String, CapturedTarget> precise;
	private InteractionToken liveToken;
	private Object liveLevel;
	private PreciseFrame preciseFrame, issuedPreciseFrame, presentedPreciseFrame;
	private final SpatialSelectorSettings.@NotNull Snapshot settings;
	private final double pointerSensitivity;
	private final ContentFence fence;
	private final @NotNull ContentPort<@NotNull R> contentPort;
	private @NotNull ListGeometry geometry;
	private final @NotNull InventoryListModel list;
	private final boolean freeList;
	private final boolean wheelClick;
	private final boolean systemCursor;
	private final @NotNull InventoryGesture gesture;
	private final @NotNull SpatialController radial;
	private final String sessionKey;
	private final String contentMenu;
	private final String inventoryMenu;
	private final Map<String, SelectorIntent<R>> actions = new HashMap<>();
	private final @NotNull Map<@NotNull String, @NotNull InventoryRow<@NotNull R>> rows = new LinkedHashMap<>();
	private final @NotNull Map<@NotNull String, @NotNull PreparedDisplay> displays = new HashMap<>();
	/** Detached row data and the list origin are stable across input, measurement and scrolling. */
	@NotNullByDefault
	private record ProjectedRows(@NotNull @Unmodifiable List<SpatialInventoryView.@NotNull Row> rows,
		double axisX, double glideBaseY) {}
	private @Nullable ProjectedRows projectedRows;
	private @Nullable Function<SpatialInventoryView.@NotNull Row, SpatialInventoryView.@Nullable RowDisplay> displayProjection;
	private @Nullable Function<@NotNull SpatialInventoryView, @NotNull ListGeometry> geometryMeasurement;
	private record PreparedDisplay(@Nullable String itemId, @NotNull String label, @Nullable String json,
		SpatialInventoryView.@Nullable RowDisplay display) {}
	private @Nullable ContentProjection<@NotNull R> projection;
	private @Nullable InventoryPreview<@NotNull R> preview;
	private boolean opened;
	private boolean active;
	private boolean revisionSeen;
	private long revision;
	private boolean listWasActive;
	private @Nullable String itemKey;
	private double itemAnchorY = Double.NaN;
	private double itemClearance;
	private long returnSequence;
	private double returnTranslationX;
	private double returnTranslationY;
	private @Nullable Viewport viewport;
	private @Nullable Viewport paintedViewport;
	private long paintedPageGeneration;
	private SpatialController.@Nullable MenuView paintedItemMenu;
	/** Only the GUI position survives a sample. Movement flags are never replayed by a later pan. */
	private @Nullable Point cursorGui;
	/** Temporary pan constraint, not input: keep the child landing visible until the sampled view catches up. */
	private @Nullable Point pendingItemLanding;
	private boolean listAlignmentPending;
	private boolean freeSelectionInitialized;
	private @Nullable SpatialInventoryLayout listPanel;
	/** A physical departure toward Forward can open a menu, never authorize a direct release. */
	private @Nullable String forwardKey;
	/** A poll ahead of its callback keeps the source row, but cannot show or activate Intent. */
	private @Nullable String pendingForwardKey;
	/** Discovery order belongs to the group, even if a new batch moves another of its rows under the cursor. */
	private @Nullable InventoryResourceKind pendingBrowseKind;
	/** Last native sample's layout. A pan changes the projection, not these row and button metrics. */
	private @Nullable ListGeometry cursorGeometry;
	private boolean intentButtonFocused;
	private final @NotNull FullMappingMotion mappingMotion = new FullMappingMotion();
	private long mappingMillis;
	private SpatialController.@Nullable DwellWindow intentDwell;
	private @Nullable RowReveal reveal;
	private @Nullable WheelReveal wheelReveal;
	private static final long ROW_REVEAL_MILLIS = 200;

	/** Measure the window offset from the position that fully reveals the row. Insertions shift both positions together. */
	@NotNullByDefault
	private record RowReveal(@NotNull String key, long began, double offset) {}

	/**
	 * Project the reveal over the model's exact wheel position. Writing it back between
	 * touchpad samples would include automatic travel and round away fractional input.
	 */
	@NotNullByDefault
	private record WheelReveal(double windowStart, boolean down, long sampledAt) {
		boolean continues(double rows, long nowMillis) {
			// After the normal reveal interval the displayed page is a fresh starting point.
			return down == (rows > 0) && nowMillis >= sampledAt
				&& Long.compareUnsigned(nowMillis - sampledAt, ROW_REVEAL_MILLIS) < 0;
		}

		@NotNull WheelReveal at(double start) {
			return new WheelReveal(start, down, sampledAt);
		}

		/** If the reveal already moved farther in this direction, don't jump backwards. */
		double resumeAt(double wheelStart, double target) {
			return down ? Math.max(wheelStart, Math.min(windowStart, target))
				: Math.min(wheelStart, Math.max(windowStart, target));
		}
	}

	/** Logical Y or replay position, plus the exact starting row for native Full Mapping spans. */
	@NotNullByDefault
	private record ListYOrigin(double nativeY, double position, boolean nativeInput,
		InventoryListModel.@NotNull MappedRow startRow) {}
	private static final double MIN_ROWS_PER_HEIGHT = 1.5;
	private @Nullable ListYOrigin listYOrigin;
	/** Wheel credit less the signed unlock distance, in the same units as the native travel numerator. */
	private @NotNull BigDecimal nativeAdjustment = BigDecimal.ZERO;
	private double replayTravel;
	private double listYRoundoff;
	private boolean pendingInitialX;
	/** A placement goal, not another pointer. Never chase an unreachable row along the screen edge. */
	private double pendingListY = Double.NaN;
	private double inventoryEntryBearing = Double.NaN;
	/** Diagnostic-only transition key; never participates in content or navigation decisions. */
	private @Nullable String loggedInventoryDisableKey;

	/** Bounded DEEP/DEBUG list and row-projection diagnostics; never drives behavior. */
	private final SpatialInventoryDiagnostics inventoryDiagnostics = new SpatialInventoryDiagnostics();
	private boolean inventoryProjectionDirty;

	/** Precise allocations are copied as-is in catalog order; acquisition/nonreuse is external. */
	public SpatialSelectorSession(CapturedTarget ordinary, Map<String, CapturedTarget> precise,
		SpatialSelectorSettings.Snapshot settings, ContentFence fence, ContentPort<R> contentPort,
		ListGeometry geometry) {
		this.ordinary = Objects.requireNonNull(ordinary);
		this.precise = Map.copyOf(precise);
		this.settings = Objects.requireNonNull(settings);
		pointerSensitivity = settings.virtualPointerSensitivity().doubleValue();
		this.fence = Objects.requireNonNull(fence);
		this.contentPort = Objects.requireNonNull(contentPort);
		this.geometry = Objects.requireNonNull(geometry);
		if (!fence.candidateId().equals(ordinary.candidateId())) throw new IllegalArgumentException("wrong content target");
		for (Map.Entry<String, CapturedTarget> allocation : this.precise.entrySet()) {
			if (!preciseSlot(allocation.getKey()).matches(allocation.getValue().resolvedTarget()))
				throw new IllegalArgumentException("precise allocation has wrong type");
		}
		sessionKey = "selector:" + fence.selectorSession();
		contentMenu = sessionKey + ":content";
		inventoryMenu = contentMenu + ":inventory";
		wheelClick = settings.wheelControlMode().usesWheelClick();
		systemCursor = settings.systemCursorActive();
		freeList = settings.inventoryInteractionMode() == InventoryInteractionMode.FREE;
		list = new InventoryListModel(geometry.visibleRows(), settings.inventoryInteractionMode());
		itemClearance = geometry.childClearance();
		SpatialController.@NotNull Tuning tuning = new SpatialController.Tuning(settings.deadzone(), settings.stroke(),
			settings.dwellMillis(), settings.backGestureAwarenessDisabled(), settings.effectiveBackDwellMillis(),
			settings.trailLength(), !wheelClick && settings.gestureAwarenessEnabled(), settings.hoverAllowed());
		gesture = new InventoryGesture(list, tuning.deadzone(), tuning.stroke(), tuning.backGesturesEnabled(),
			settings.inventoryEdgeScrollRate(), settings.inventoryWheelSensitivity(), settings.inventoryWheelAcceleration());
		gesture.setForwardEnabled(freeList || settings.contentIntentEnabled());
		radial = new SpatialController(buildRoot(), tuning, inventoryMenu, systemCursor);
	}

	public boolean open(long nowMillis) {
		if (opened) return false;
		opened = true; active = true;
		loggedInventoryDisableKey = null;
		inventoryDiagnostics.clear();
		inventoryProjectionDirty = false;
		radial.start(nowMillis);
		refreshContent(nowMillis);
		return true;
	}

	/** Publish the sampled projection and consume physical movement exactly once, even if the view is then retargeted. */
	public void applySystemCursor(@NotNull Viewport viewport, NativeSelectorInput.@Nullable CursorSample sample, long nowMillis) {
		if (!active || !systemCursor) return;
		if (sample == null || !Double.isFinite(sample.guiX()) || !Double.isFinite(sample.guiY())) {
			this.viewport = viewport;
			pauseSystemCursor();
			return;
		}
		projectSystemCursor(viewport, new Point(sample.guiX(), sample.guiY()), sample.movedX(), sample.movedY(), nowMillis);
		cursorGeometry = geometry;
	}

	private void projectSystemCursor(@NotNull Viewport viewport, @NotNull Point gui, boolean movedX, boolean movedY, long nowMillis) {
		boolean moved = movedX || movedY;
		@Nullable Viewport previous = this.viewport;
		this.viewport = viewport;
		boolean resized = previous == null || previous.width() != viewport.width() || previous.height() != viewport.height();
		boolean rightward = cursorGui != null && gui.x() > cursorGui.x();
		boolean changedY = cursorGui != null && gui.y() != cursorGui.y();
		if (resized) discardSystemCursorMotion();
		else if (cursorGui == null || gui.x() < cursorGui.x()) pendingForwardKey = null;
		cursorGui = gui;
		@NotNull Point pointer = radial.projectSystemCursor(viewport, gui, moved, nowMillis);
		if (!isListActive()) return;
		if (moved) settleWheelReveal();
		// Test the physical departure against the pre-pan edge. The current layout still owns the corridor.
		if (rightward && !resized && itemAvailable(list.selectedKey())) {
			double edge = listLayout().rowRight();
			if (gui.x() - previous.centerX() - previous.viewX() >= edge && pointer.x() >= edge) {
				if (movedX) forwardKey = list.selectedKey();
				else if (geometry.equals(cursorGeometry)) pendingForwardKey = list.selectedKey();
			}
		}
		syncFreeHit(pointer, movedY && changedY, nowMillis, null, movedX);
		if (movedY) {
			if (!changedY && pendingBrowseKind != null) list.markScrolled();
			pendingBrowseKind = null;
		} else if (changedY && cursorGeometry != null) {
			pendingBrowseKind = selectedResourceKind();
		}
		radial.alignExternalBack(list.isBackHoverFocused(), false);
	}

	@Override public void discardSystemCursorMotion() {
		cursorGeometry = null;
		pendingForwardKey = null;
		pendingBrowseKind = null;
	}

	/** Loss of the window sample suspends pointing, not the visit or its retained item-menu anchor. */
	public void pauseSystemCursor() {
		if (!active || !systemCursor || cursorGui == null) return;
		cursorGui = null;
		discardSystemCursorMotion();
		radial.pauseSystemCursor();
		gesture.cancelEdge();
		if (!isListActive()) return;
		settleWheelReveal();
		reveal = null;
		forwardKey = null;
		resetForward();
		list.setBackHoverFocused(false);
		list.pointAt(-1, false);
	}

	/** Publish the same projection for confinement and paint, including any item-entry pan constraint. */
	public void constrainPointer(@NotNull Viewport viewport, long nowMillis) {
		if (systemCursor) {
			if (active && cursorGui != null) projectSystemCursor(viewport, cursorGui, false, false, nowMillis);
			else this.viewport = viewport;
			return;
		}
		@Nullable Viewport previous = this.viewport;
		@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
		boolean resized = previous == null || previous.width() != viewport.width() || previous.height() != viewport.height();
		if (resized) pendingItemLanding = null;
		viewport = keepItemLandingVisible(viewport);
		this.viewport = viewport;
		boolean corrected = radial.constrainPointer(viewport, nowMillis, freeList);
		if (!isListActive()) return;
		if (corrected) resetSideEvidence();
		if (freeList) {
			if (corrected || resized) {
				resetListYInput();
				settleWheelReveal();
			}
			// Pure panning moves the list and the pointer together. Only a real clip
			// can displace a point that was inside the selected row.
			double confinedY = corrected ? viewport.confine(pointer).y() : pointer.y();
			if (confinedY != pointer.y() && freeSelectionInitialized && !Double.isFinite(pendingListY)
				&& listLayout().hitRow(pointer.x(), pointer.y(), exactWindowStart()) >= 0) pendingListY = pointer.y();
		} else if (previous == null || previous.height() != viewport.height()) listAlignmentPending = true;
		else if (!listAlignmentPending && previous.viewY() != viewport.viewY()) {
			// A pan only reprojects the same row. Keep the original native span, even across a tie.
			if (list.size() > 1) alignListY(gesture.selectedY(viewport), viewport, nowMillis);
			else {
				resetListYInput();
				alignListY(pointer.y() + previous.viewY() - viewport.viewY(), viewport, nowMillis);
			}
		}
		alignListPointer(nowMillis);
	}

	private void alignListPointer(long nowMillis) {
		if (!isListActive()) return;
		if (freeList) {
			if (systemCursor && cursorGui == null) {
				// A first batch may have supplied a provisional selection while outside the window.
				list.pointAt(-1, false);
				return;
			}
			if (!systemCursor) alignFreePointer(nowMillis);
			syncFreeHit(Objects.requireNonNull(radial.snapshot().pointer()), false, nowMillis);
		} else if (listAlignmentPending && viewport != null) {
			resetListYInput();
			alignListY(gesture.selectedY(viewport), viewport, nowMillis);
			listAlignmentPending = false;
		}
		if (!freeList && !settings.contentIntentEnabled()) {
			// A narrower panel can put the old X beyond the new edge. Screen confinement still wins.
			@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
			@NotNull SpatialInventoryLayout panel = listLayout();
			double x = list.direction().forward() == InventoryListModel.Side.RIGHT
				? Math.min(pointer.x(), panel.centerX() + panel.width() / 2)
				: Math.max(pointer.x(), panel.centerX() - panel.width() / 2);
			if (x != pointer.x()) {
				@NotNull Point bounded = new Point(x, pointer.y());
				alignListPoint(pointer, viewport == null ? bounded : viewport.confine(bounded), nowMillis);
			}
		}
		if (!wheelClick) list.setBackHoverFocused(gesture.isBackSideFocused());
		boolean backFocused = list.isBackHoverFocused();
		radial.alignExternalBack(backFocused, wheelClick ? backFocused : gesture.backStrokeReached());
	}

	private void alignFreePointer(long nowMillis) {
		if (list.size() == 0) {
			pendingInitialX = false;
			pendingListY = Double.NaN;
			listAlignmentPending = false;
			return;
		}
		if (viewport == null) return;
		if (listAlignmentPending || !freeSelectionInitialized) {
			@NotNull SpatialInventoryLayout panel = listLayout();
			boolean initial = !freeSelectionInitialized;
			pendingInitialX = initial;
			if (initial) {
				int hit = panel.rowAt(panel.centerY(), exactWindowStart());
				pendingListY = panel.containsRowY(panel.centerY()) ? panel.centerY() : panel.rowCenterY(hit);
			} else pendingListY = panel.rowCenterY(list.selectedIndex());
			freeSelectionInitialized = true;
			listAlignmentPending = false;
		}
		if (!pendingInitialX && !Double.isFinite(pendingListY)) return;
		// Only the first nonempty page takes X. Each unreachable axis waits
		// without chasing the pan. A wheel input never moves either axis.
		@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
		double x = pendingInitialX ? listLayout().centerX() : pointer.x();
		double y = Double.isFinite(pendingListY) ? pendingListY : pointer.y();
		@NotNull Point confined = viewport.confine(new Point(x, y));
		if (pendingInitialX && confined.x() == x) {
			pendingInitialX = false;
			gesture.resetSideProgress();
		}
		if (confined.y() == y) pendingListY = Double.NaN;
		alignListPoint(pointer, new Point(pendingInitialX ? pointer.x() : x, Double.isFinite(pendingListY) ? pointer.y() : y), nowMillis);
	}

	private void alignListY(double y, @NotNull Viewport currentViewport, long nowMillis) {
		@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
		alignListPoint(pointer, currentViewport.confine(new Point(pointer.x(), y)), nowMillis);
	}

	private void alignListPoint(@NotNull Point pointer, @NotNull Point aligned, long nowMillis) {
		if (freeList) resetListYInput();
		if (aligned.equals(pointer)) return;
		settleWheelReveal();
		radial.alignExternalPointer(aligned.x(), aligned.y(), nowMillis);
		resetSideEvidence();
	}

	private void resetSideEvidence() {
		gesture.resetBackEvidence();
		gesture.resetForwardEvidence();
	}

	private void resetListYInput() {
		listYOrigin = null;
		nativeAdjustment = BigDecimal.ZERO;
		replayTravel = 0;
		listYRoundoff = 0;
	}

	/** Initial native capture follows trajectory replay. Its cursor warp cannot cancel a replayed corner. */
	@Override
	public void beginPointerInput() {
		discardSystemCursorMotion();
		resetListYInput();
		settleWheelReveal();
		gesture.cancelEdge();
	}

	@Override
	public void resetPointerInput() {
		beginPointerInput();
		gesture.resetForwardEvidence();
	}

	/** Settles raw GUI movement from either the pre-open trajectory or owned live input. */
	@Override
	public void moveGui(double deltaX, double deltaY, long nowMillis) {
		moveGui(deltaX, deltaY, null, nowMillis);
	}

	@Override
	public void moveGui(double deltaX, double deltaY, NativeSelectorInput.@Nullable VerticalMotion vertical, long nowMillis) {
		if (systemCursor) return;
		if (!active || !Double.isFinite(deltaX) || !Double.isFinite(deltaY)) {
			listYOrigin = null;
			return;
		}
		if (isListActive()) {
			alignListPointer(nowMillis);
			@NotNull Point before = Objects.requireNonNull(radial.snapshot().pointer());
			boolean wasBackFocused = gesture.isBackSideFocused();
			boolean wasForwardFocused = gesture.isForwardSideFocused();
			@Nullable String previousKey = list.selectedKey();
			@NotNull SpatialInventoryLayout panel = listLayout();
			double left = panel.centerX() - panel.width() / 2, right = panel.centerX() + panel.width() / 2;
			// A button is a two-dimensional target. Never filter X through the side
			// gesture cone or accrue exterior travel that would lock Y or suppress scrolling.
			double rawDx = wheelClick ? deltaX : gesture.horizontalDelta(deltaX, deltaY);
			double requestedDx = scalePointerDelta(rawDx);
			double pointerDx = requestedDx;
			if (!freeList && !settings.contentIntentEnabled()) {
				pointerDx = list.direction().forward() == InventoryListModel.Side.RIGHT
					? Math.min(requestedDx, Math.max(0, right - before.x()))
					: Math.max(requestedDx, Math.min(0, left - before.x()));
			}
			@NotNull Point effective = radial.moveExternalPointerWithoutTrail(pointerDx, 0, nowMillis);
			SpatialController.@NotNull Snapshot state = radial.snapshot();
			@NotNull Point after = Objects.requireNonNull(state.pointer());
			@Nullable Viewport currentViewport = viewport;
			InventoryGesture.@NotNull Action navigation = wheelClick ? InventoryGesture.Action.NONE
				: gesture.moveHorizontal(rawDx, pointerDx, before.x(), after.x(), left, right, currentViewport, pointerSensitivity);
			double requestedDy = scalePointerDelta(deltaY);
			double backDy = requestedDy;
			if (currentViewport != null) {
				boolean mapped = !freeList && list.size() > 1 && currentViewport.height() > 1;
				double maxTravelPerRow = geometry.rowHeight() / MIN_ROWS_PER_HEIGHT;
				boolean useSpeedFloor = mapped && (currentViewport.height() - 1.0) / (list.size() - 1.0) > maxTravelPerRow;
				double admitted = vertical != null && gesture.wheelLocked() && !gesture.sideIntent()
					? unlockNativeY(vertical, mapped ? list.mappedPosition() : after.y()) : gesture.verticalDelta(deltaY);
				after = moveListY(after, currentViewport, deltaY, admitted, vertical, mapped, useSpeedFloor, nowMillis);
				// Selection gain is not physical travel, including before Back gains focus and as it loses focus.
				if (!gesture.sideIntent()) backDy = useSpeedFloor ? scalePointerDelta(admitted) : after.y() - before.y();
			}
			boolean moved = effective.x() != 0 || before.y() != after.y();
			if (freeList) {
				if (moved) {
					settleWheelReveal();
					pendingInitialX = false;
					pendingListY = Double.NaN;
				}
				// The scrollbar gutter ends a direct hit before the outer panel edge
				// starts earning side travel. Keep only the actual departure row.
				boolean forward = list.direction().forward() == InventoryListModel.Side.RIGHT ? rawDx > 0 : rawDx < 0;
				if (forward && !panel.containsRowX(after.x()) && panel.hitRow(before.x(), before.y(), exactWindowStart()) >= 0
					&& itemAvailable(list.selectedKey()))
					forwardKey = list.selectedKey();
				syncFreeHit(after, before.y() != after.y(), nowMillis);
				if (wheelClick) {
					if (updateButtonHover(moved, nowMillis)) synchronizeNavigation(nowMillis);
					return;
				}
			}
			SpatialController.@NotNull MenuView menu = state.menus().getLast();
			double parentDistance = Math.hypot(menu.parentOrigin().x() - menu.origin().x(), menu.parentOrigin().y() - menu.origin().y());
			boolean backHit = gesture.sampleBack(before, after, requestedDx, backDy, wasBackFocused, navigation,
				left, right, panel.centerY(), parentDistance, currentViewport, nowMillis);
			boolean backFocused = gesture.isBackSideFocused();
			list.setBackHoverFocused(backFocused);
			// Raw screen-edge extrapolation is navigation progress, not a physical
			// leave of Back. Only actual filtered X movement can release its latch.
			if (!radial.updateExternalBack(backFocused, gesture.backStrokeReached(), nowMillis, effective.x() != 0, backHit)) {
				if (freeList) {
					if (navigation == InventoryGesture.Action.FORWARD) enterItem(null, nowMillis);
					if (itemKey == null) return; // No surface or measurement changed.
				} else {
					mappingMillis = nowMillis;
					if (!Objects.equals(previousKey, list.selectedKey())) resetForward();
					boolean available = itemAvailable(list.selectedKey());
					@Nullable Point turn = available && settings.gestureAwarenessEnabled()
						? gesture.sampleForward(before, after, requestedDx, requestedDy, wasForwardFocused,
							left, right, panel.centerY(), currentViewport, nowMillis) : null;
					if (turn != null && !backFocused) enterItem(turn, nowMillis);
					else updateIntentDwell(available, navigation == InventoryGesture.Action.FORWARD || moved, nowMillis);
				}
			}
		} else radial.movePhysical(scalePointerDelta(deltaX), scalePointerDelta(deltaY), nowMillis);
		synchronizeNavigation(nowMillis);
	}

	/** Only motion and an interaction frame may spend hover time, never a press or content refresh. */
	private boolean updateButtonHover(boolean moved, long nowMillis) {
		boolean back = list.isBackHoverFocused();
		if (radial.updateExternalBack(back, back, nowMillis, moved, false)) return true;
		if (!intentButtonFocused || !settings.hoverAllowed()) return false;
		if (intentDwell == null) intentDwell = startIntentDwell(nowMillis);
		if (!intentDwell.completeAt(nowMillis)) return false;
		enterItem(null, nowMillis);
		return isItemActive();
	}

	private SpatialController.@NotNull DwellWindow startIntentDwell(long nowMillis) {
		return new SpatialController.DwellWindow("pingforit.spatial.intent", nowMillis, settings.dwellMillis());
	}

	/** Full Mapping: only a real stroke arrival, effective movement or a changed wheel position can start this clock. */
	private void updateIntentDwell(boolean available, boolean restart, long nowMillis) {
		if (!available || !gesture.forwardStrokeReached()) intentDwell = null;
		else if (restart) intentDwell = startIntentDwell(nowMillis);
	}

	private void resetForward() {
		pendingForwardKey = null;
		intentButtonFocused = false;
		intentDwell = null;
		gesture.resetForwardEvidence();
	}

	private void resetMapping() {
		resetForward();
		pendingBrowseKind = null;
		mappingMotion.reset();
	}

	private int mappingCapacity() {
		return SpatialInventoryLayout.fullMappingCapacity(geometry.visibleRows(), list.size());
	}

	private @NotNull ListYOrigin travelOrigin(NativeSelectorInput.@Nullable VerticalMotion vertical, double start) {
		if (listYOrigin == null || listYOrigin.nativeInput() != (vertical != null)) {
			resetListYInput();
			listYOrigin = new ListYOrigin(vertical == null ? 0 : vertical.previous(), start, vertical != null, list.mappedRow());
			if (vertical != null) nativeAdjustment = gesture.wheelUnlockTravel(vertical.frame().windowHeight());
		}
		return listYOrigin;
	}

	/** Keep the same native endpoints on both sides of the unlock threshold. */
	private double unlockNativeY(NativeSelectorInput.@NotNull VerticalMotion vertical, double start) {
		double nativeY = travelOrigin(vertical, start).nativeY();
		@NotNull BigDecimal spent = gesture.consumeWheelUnlock(vertical.guiNumerator(nativeY, nativeAdjustment),
			vertical.frame().windowHeight());
		if (gesture.wheelLocked()) return 0;
		nativeAdjustment = nativeAdjustment.subtract(spent);
		return vertical.scaledGuiFrom(nativeY, nativeAdjustment, BigDecimal.ONE);
	}

	private @NotNull Point moveListY(@NotNull Point pointer, @NotNull Viewport viewport, double rawDy, double admitted,
		NativeSelectorInput.@Nullable VerticalMotion vertical, boolean mapped, boolean useSpeedFloor, long nowMillis) {
		if (!freeList && gesture.sideIntent()) resetListYInput();
		// Only a continuous native Full Mapping span accounts for withheld input in its own baseline.
		if (admitted != rawDy && (freeList || vertical == null)) listYOrigin = null;
		if (admitted == 0) return pointer;
		double position = freeList ? 0 : list.mappedPosition();
		@NotNull Point after;
		boolean byRow = mapped && (vertical != null || useSpeedFloor);
		if (byRow) {
			@NotNull ListYOrigin origin = travelOrigin(vertical, position);
			if (vertical == null) {
				// Replay has no native endpoints. Sum raw GUI travel before converting to rows.
				double corrected = admitted + listYRoundoff;
				double travel = replayTravel + corrected;
				listYRoundoff = corrected - (travel - replayTravel);
				replayTravel = travel;
				gesture.selectByTravel(origin.position(), travel, geometry.rowHeight() / MIN_ROWS_PER_HEIGHT / pointerSensitivity);
			} else {
				// Keep the native span and the chosen rows/pixels ratio intact until the final row projection.
				double rows = useSpeedFloor ? MIN_ROWS_PER_HEIGHT : list.size() - 1.0;
				double pixels = useSpeedFloor ? geometry.rowHeight() : viewport.height() - 1.0;
				@NotNull BigDecimal travel = vertical.guiNumerator(origin.nativeY(), nativeAdjustment)
					.multiply(settings.virtualPointerSensitivity()).multiply(BigDecimal.valueOf(rows));
				@NotNull BigDecimal unitsPerRow = BigDecimal.valueOf(vertical.frame().windowHeight()).multiply(BigDecimal.valueOf(pixels));
				list.selectMapped(origin.startRow().plus(travel, unitsPerRow));
			}
			after = radial.moveExternalPointerToYWithoutTrail(gesture.selectedY(viewport), nowMillis);
		} else if (vertical != null) {
			@NotNull ListYOrigin origin = travelOrigin(vertical, pointer.y());
			double y = origin.position() + vertical.scaledGuiFrom(origin.nativeY(), nativeAdjustment, settings.virtualPointerSensitivity());
			after = radial.moveExternalPointerToYWithoutTrail(y, nowMillis);
		} else {
			listYOrigin = null;
			double dy = scalePointerDelta(admitted);
			if (dy == 0) return pointer;
			double correction = freeList ? listYRoundoff + Math.fma(admitted, pointerSensitivity, -dy) : 0;
			double requested = Math.clamp(dy + correction, -Double.MAX_VALUE, Double.MAX_VALUE);
			double moved = radial.moveExternalPointerWithoutTrail(0, requested, nowMillis).y();
			after = moved == 0 ? pointer : Objects.requireNonNull(radial.snapshot().pointer());
			if (freeList) listYRoundoff = (dy - moved) + correction;
		}
		if (!freeList && !byRow && after.y() != pointer.y()) gesture.selectAt(after.y(), viewport);
		if (!freeList && position != list.mappedPosition())
			mappingMotion.move(position, list.mappedPosition(), nowMillis, false, settings.reduceMotion(), mappingCapacity());
		if (after.y() <= -viewport.centerY() - viewport.viewY()
			|| after.y() >= viewport.height() - 1.0 - viewport.centerY() - viewport.viewY()) resetListYInput();
		return after;
	}

	private double scalePointerDelta(double rawDelta) {
		// Do not turn a valid huge sample into non-finite input the controller rejects.
		return Math.clamp(rawDelta * pointerSensitivity, -Double.MAX_VALUE, Double.MAX_VALUE);
	}

	@Override
	public void scrollRows(double rowDelta, long nowMillis) {
		if (systemCursor && cursorGui == null) return;
		if (!isListActive() || !Double.isFinite(rowDelta) || rowDelta == 0 || gesture.isBackSideFocused()) return;
		if (!freeList) resetListYInput();
		double displayed = visibleWindowStart();
		if (wheelReveal != null && wheelReveal.continues(rowDelta, nowMillis)) wheelReveal = null;
		else settleWheelReveal();
		double position = freeList ? 0 : list.mappedPosition();
		boolean changed = gesture.wheelRows(rowDelta, nowMillis);
		if (freeList) {
			reveal = null;
			pendingForwardKey = forwardKey = null;
			pendingInitialX = false;
			pendingListY = Double.NaN;
			syncFreeHit(Objects.requireNonNull(radial.snapshot().pointer()), changed, nowMillis,
				new WheelReveal(displayed, rowDelta > 0, nowMillis), false);
			if (wheelClick) radial.alignExternalBack(list.isBackHoverFocused(), false);
		} else {
			mappingMillis = nowMillis;
			if (!changed) return;
			mappingMotion.move(position, list.mappedPosition(), nowMillis, true, settings.reduceMotion(), mappingCapacity());
			updateIntentDwell(itemAvailable(list.selectedKey()), true, nowMillis);
			listAlignmentPending = true;
			alignListPointer(nowMillis);
		}
	}

	private double visibleWindowStart() {
		return wheelReveal == null ? list.windowStart() : wheelReveal.windowStart();
	}

	/** Before a reveal moves, the precise wheel position still owns the hit. Once it moves, use the displayed page. */
	private @Nullable BigDecimal exactWindowStart() {
		return wheelReveal == null || wheelReveal.windowStart() == list.windowStart() ? list.scrollPosition() : null;
	}

	/** Save the displayed window position in the model so the next input starts there. */
	private void settleWheelReveal() {
		if (wheelReveal == null) return;
		if (wheelReveal.windowStart() != list.windowStart()) list.setWindowStart(wheelReveal.windowStart());
		wheelReveal = null;
	}

	private @Nullable InventoryResourceKind selectedResourceKind() {
		@Nullable InventoryRow<@NotNull R> row = rows.get(list.selectedKey());
		return row == null ? null : row.resourceKind();
	}

	/** One hit test for motion, page changes and non-input layout corrections. Never advances time. */
	private void syncFreeHit(@NotNull Point pointer, boolean browse, long nowMillis) {
		syncFreeHit(pointer, browse, nowMillis, null, false);
	}

	private void syncFreeHit(@NotNull Point pointer, boolean browse, long nowMillis, @Nullable WheelReveal wheel, boolean confirmX) {
		@NotNull SpatialInventoryLayout panel = listLayout();
		int hit = panel.hitRow(pointer.x(), pointer.y(), exactWindowStart());
		list.pointAt(hit, browse);
		if (pendingBrowseKind != null && pendingBrowseKind != selectedResourceKind()) pendingBrowseKind = null;
		gesture.observeEdge(pointer, panel, viewport, nowMillis);
		syncFreeNavigation(panel, pointer, hit, confirmX);
		if (hit < 0) {
			settleWheelReveal();
			reveal = null;
			return;
		}
		double target = exposedWindow(panel, hit);
		double offset = panel.windowStart() - target;
		if (wheel != null && offset != 0) {
			double start = settings.reduceMotion() ? target : wheel.resumeAt(panel.windowStart(), target);
			wheelReveal = wheel.at(start);
			offset = start - target;
		}
		if (offset == 0 || settings.reduceMotion()) {
			reveal = null;
			if (offset != 0) list.setWindowStart(target);
			return;
		}
		@NotNull String key = Objects.requireNonNull(list.selectedKey());
		if (reveal == null || !reveal.key().equals(key) || Math.signum(reveal.offset()) != Math.signum(offset))
			reveal = new RowReveal(key, nowMillis, offset);
	}

	/** A departure can cross the gutter only at the height of its original, still-authorized row. */
	private void syncFreeNavigation(@NotNull SpatialInventoryLayout panel, @NotNull Point pointer, int hit, boolean confirmX) {
		if (wheelClick) {
			list.setBackHoverFocused(panel.backButton(geometry.buttons()).contains(pointer.x(), pointer.y()));
			// A partly clipped row's button can extend beyond its visible fragment.
			@Nullable String key = pendingForwardKey != null ? pendingForwardKey : forwardKey;
			int index = key == null ? -1 : list.indexOf(key);
			SpatialInventoryLayout.@Nullable Button button = index >= panel.first() && index < panel.endExclusive()
				&& !allowedFor(key).isEmpty() ? panel.intentButton(geometry.buttons(), index) : null;
			boolean onButton = button != null && button.contains(pointer.x(), pointer.y());
			if (pendingForwardKey != null) {
				// Recheck even on non-input refreshes. Restoring a row or permission cannot revive a lost crossing.
				if (button == null || !geometry.equals(cursorGeometry) || pointer.x() < panel.rowRight() || pointer.x() >= button.right()
					|| !onButton && panel.hitRow(panel.centerX(), pointer.y(), exactWindowStart()) != index) {
					pendingForwardKey = null;
				} else if (confirmX) {
					forwardKey = pendingForwardKey;
					pendingForwardKey = null;
				}
			}
			intentButtonFocused = onButton && forwardKey != null;
			if (intentButtonFocused) return;
			intentDwell = null;
		}
		if (forwardKey == null) return;
		boolean forwardSide = list.direction().forward() == InventoryListModel.Side.RIGHT
			? pointer.x() > panel.centerX() : pointer.x() < panel.centerX();
		if (hit >= 0 || !forwardSide || !forwardKey.equals(list.keyAt(panel.hitRow(panel.centerX(), pointer.y(), exactWindowStart())))
			|| allowedFor(forwardKey).isEmpty()) forwardKey = null;
	}

	/** Nearest window that contains the entire row, without centering it. */
	private static double exposedWindow(@NotNull SpatialInventoryLayout panel, int index) {
		return Math.clamp(panel.windowStart(), index + 1.0 - panel.count(), (double) index);
	}

	private void tickFreeList(long nowMillis) {
		@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
		@NotNull SpatialInventoryLayout panel = listLayout();
		if (gesture.tickEdge(pointer, panel, viewport, nowMillis)) {
			reveal = null;
			// A clipped Intent button can still contain the pointer after the row moves.
			// Discard its departure before hit testing so it cannot carry dwell across a scroll.
			if (wheelClick) pendingForwardKey = forwardKey = null;
			pendingListY = Double.NaN;
			syncFreeHit(pointer, true, nowMillis);
			// Automatic edge scrolling clears Back dwell progress like wheel scrolling without losing button focus.
			if (wheelClick) radial.alignExternalBack(list.isBackHoverFocused(), false);
			return;
		}
		@Nullable RowReveal current = reveal;
		if (current == null || !current.key().equals(list.selectedKey())) return;
		long elapsed = nowMillis - current.began();
		if (elapsed <= 0) return;
		int hit = panel.hitRow(pointer.x(), pointer.y(), exactWindowStart());
		if (!current.key().equals(list.keyAt(hit))) return;
		double target = exposedWindow(panel, hit);
		double remaining = Math.max(0, 1.0 - (double) elapsed / ROW_REVEAL_MILLIS);
		double next = Math.fma(current.offset(), remaining, target);
		// Repeated or older frame timestamps must not move an exposed row backwards.
		next = current.offset() > 0 ? Math.min(panel.windowStart(), next) : Math.max(panel.windowStart(), next);
		if (next == panel.windowStart()) return;
		if (wheelReveal != null) wheelReveal = wheelReveal.at(next);
		else list.setWindowStart(next);
		syncFreeHit(pointer, false, nowMillis);
	}

	/** A packet or release refresh may prune revoked content, never pay a navigation or scrolling timer. */
	public void refreshContent(long nowMillis) {
		pollContent(nowMillis);
	}

	private boolean pollContent(long nowMillis) {
		return active && updateContent(contentPort.read(ordinary, fence), nowMillis);
	}

	/** Only the interaction frame advances Back and then any remaining list dwell or motion. */
	public void tick(long nowMillis) {
		if (!active) return;
		@Nullable String previous = freeList ? activeMenuId() : null;
		refreshContent(nowMillis);
		if (freeList && !Objects.equals(previous, activeMenuId())) return;
		tickAfterContent(nowMillis);
	}

	/** Advance a frame whose content was already merged with its current measurement ports. */
	public void tickAfterContent(long nowMillis) {
		tickAfterContent(nowMillis, true);
	}

	/** Native input can be unavailable while a still-open selector continues to receive frames. */
	public void tickAfterContent(long nowMillis, boolean pointerOwned) {
		if (!active) return;
		if (systemCursor && (!pointerOwned || cursorGui == null)) {
			pauseSystemCursor();
			return;
		}
		if (isListActive()) {
			boolean navigated = wheelClick ? updateButtonHover(false, nowMillis)
				: radial.updateExternalBack(gesture.isBackSideFocused(), gesture.backStrokeReached(), nowMillis, false, false);
			if (!navigated && freeList) {
				if (pointerOwned) tickFreeList(nowMillis);
				else gesture.cancelEdge();
				return;
			}
			if (!navigated) {
				mappingMillis = nowMillis;
				if (intentDwell != null && intentDwell.completeAt(nowMillis) && gesture.forwardStrokeReached()
					&& itemAvailable(list.selectedKey())) enterItem(null, nowMillis);
			}
		} else radial.tick(nowMillis);
		synchronizeNavigation(nowMillis);
	}

	/** Push an immutable port update; late/wrong-fence/non-advancing updates are inert. */
	public boolean updateContent(@Nullable ContentProjection<@NotNull R> update, long nowMillis) {
		if (!active || update == null || !fence.equals(update.fence())
			|| (revisionSeen && update.revision() <= revision)) return false;
		@Nullable FreePosition previous = freePosition();
		@Nullable String previousKey = list.selectedKey();
		int previousSize = list.size(), previousIndex = list.selectedIndex();
		revisionSeen = true; revision = update.revision();
		projectedRows = null;
		inventoryProjectionDirty = true;
		boolean unavailable = unavailable(update.status());
		boolean sourceUnavailable = update.inventory() != null
			&& update.inventory().terminalReason() == InventoryFailureReason.SOURCE_UNAVAILABLE;
		boolean statusOnly = update.inventory() != null && unavailable(update.inventory().status())
			&& update.inventory().statusMessage() != null;
		boolean invalid = unavailable || update.inventory() == null || unavailable(update.inventory().status()) || sourceUnavailable;
		if (update.reset() || invalid) {
			pendingBrowseKind = null;
			rows.clear();
			displays.clear();
			if (statusOnly && !unavailable && !sourceUnavailable) list.applyProjection(List.of(), Set.of(), Set.of());
			else if (!freeList || invalid) { list.close(); inventoryDiagnostics.clear(); }
			if ((!freeList || invalid) && isItemActive()) radial.backProgrammatically(nowMillis);
		}
		projection = unavailable ? new ContentProjection<>(fence, revision, true, update.status(), List.of(), null) : update;
		preview = projection.inventory();
		if (!invalid && preview != null && inventoryEligible()) mergeInventory(preview, update.reset());
		radial.replaceRoot(buildRoot(), nowMillis);
		if (sourceUnavailable) {
			// A terminally invalid inventory path leaves its external ancestry for
			// the nearest valid ancestor while its failure reason remains published.
			for (int guard = 0; inventoryPathActive() && guard < 8; guard++) radial.backProgrammatically(nowMillis);
			list.close(); listWasActive = false; itemKey = null; itemAnchorY = Double.NaN;
			inventoryDiagnostics.clear();
		}
		if (itemKey != null && isItemActive()) {
			if (!itemAvailable(itemKey)) radial.backProgrammatically(nowMillis);
			else radial.replaceExternalMenu(buildItemMenu(itemKey), nowMillis);
		}
		if (wheelReveal != null) {
			boolean grewAtEnd = previousSize < list.size() && previous != null
				&& previous.panel().windowStart() >= previousSize - previous.panel().count();
			if (update.reset() || previousSize > list.size() || grewAtEnd || previousIndex != list.selectedIndex()
				|| previous == null || !Objects.equals(previous.key(), list.selectedKey())) settleWheelReveal();
		}
		if (!freeList) {
			// A surviving lane-qualified key carries its motion through insertions and count updates.
			// A fallback key must not inherit either the old turn or its pending deadline.
			if (update.reset() || !Objects.equals(previousKey, list.selectedKey())) resetMapping();
			else if (!itemAvailable(previousKey)) resetForward();
			if (previousSize != list.size() || previousIndex != list.selectedIndex()) listAlignmentPending = true;
		}
		synchronizeNavigation(nowMillis, previous);
		return true;
	}

	/** Replace references first, then adjudicate the selected, lane-qualified key against the final batch only. */
	private void mergeInventory(@NotNull InventoryPreview<@NotNull R> next, boolean resetAll) {
		@NotNull @Unmodifiable Set<@NotNull InventoryResourceKind> reset = resetAll ? Set.of(InventoryResourceKind.values())
			: next.resourceGroups().stream().filter(InventoryGroup::reset)
				.map(InventoryGroup::resourceKind).collect(Collectors.toUnmodifiableSet());
		@NotNull @Unmodifiable List<@NotNull InventoryRow<@NotNull R>> batch = next.rows();
		if (!next.resourceGroups().isEmpty()) {
			@NotNull @Unmodifiable Set<@NotNull InventoryResourceKind> present = next.resourceGroups().stream()
				.filter(group -> !unavailable(group.status())).map(InventoryGroup::resourceKind).collect(Collectors.toUnmodifiableSet());
			if (pendingBrowseKind != null && (!present.contains(pendingBrowseKind) || reset.contains(pendingBrowseKind)))
				pendingBrowseKind = null;
			rows.values().removeIf(row -> !present.contains(row.resourceKind()) || reset.contains(row.resourceKind()));
			batch = batch.stream().filter(row -> present.contains(row.resourceKind())).toList();
		}
		for (@NotNull InventoryRow<@NotNull R> row : batch) rows.put(row.key(), row);
		displays.keySet().retainAll(rows.keySet());
		list.applyProjection(listEntries(batch), rows.keySet(), reset);
		list.setStatus(next.status() == Status.READY ? InventoryListModel.Status.COMPLETE : InventoryListModel.Status.UPDATING);
	}

	/** Viewport projection only needs the radial stack, not rows or a paint acknowledgement. */
	public SpatialController.@NotNull Snapshot radialSnapshot() {
		return radial.snapshot();
	}

	public @NotNull Snapshot snapshot() {
		issuedPreciseFrame = preciseFrame;
		InventoryListModel.@NotNull Snapshot inventory = list.snapshot();
		if (wheelReveal != null) inventory = new InventoryListModel.Snapshot(inventory.open(), inventory.entries(),
			inventory.selectedIndex(), inventory.selectedKey(), wheelReveal.windowStart(), inventory.direction(),
			inventory.status(), inventory.axisX(), inventory.glideBaseY());
		return new Snapshot(active, sessionKey, settings, fence,
			projection == null ? Status.UNKNOWN : projection.status(), radial.snapshot(), inventory, inventoryView(inventory), preciseFrame,
			viewport, radial.pageGeneration());
	}

	/** Production live mode starts empty; press-time precise attachments are not installed. */
	public void beginLivePrecise(InteractionToken token, Object level) {
		if (opened || liveToken != null || token.sequence() != fence.selectorSession()) throw new IllegalStateException("wrong live session");
		liveToken = Objects.requireNonNull(token); liveLevel = Objects.requireNonNull(level); precise = Map.of();
		radial.replaceRoot(buildRoot(), 0);
	}
	public boolean isPreciseBranchActive() { return active && (sessionKey + ":precise").equals(activeMenuId()); }

	/** Replaces the fixed type slots without moving focus, origin or ordinary/content identity. */
	public boolean updatePrecise(PreciseCaptureRefresh.Published update, long nowMillis) {
		if (!active || liveToken == null || update.inputs().token() != liveToken || update.inputs().level() != liveLevel
			|| preciseFrame != null && update.revision() <= preciseFrame.revision()) return false;
		Map<String, CapturedTarget> next = new LinkedHashMap<>(), choices = new LinkedHashMap<>();
		Map<String, CapturedPingContext> contexts = new LinkedHashMap<>();
		for (var type : PreciseTargetType.values()) {
			var slot = update.slots().get(type);
			if (slot.outcome().candidate().isEmpty()) continue;
			var candidate = slot.outcome().candidate().orElseThrow();
			String id = "live:" + liveToken.sequence() + ":" + slot.generation() + ":" + type.targetTypeId() + ":" + candidate.candidateId();
			var target = new CapturedTarget(id, candidate.resolvedTarget(), candidate.blockHitFace(), Optional.of(candidate.worldHit()));
			next.put(type.targetTypeId(), target); choices.put("precise:" + type.targetTypeId(), target);
			contexts.put(id, slot.context().orElseThrow());
		}
		precise = Map.copyOf(next); preciseFrame = new PreciseFrame(update.revision(), choices, contexts);
		radial.replaceRoot(buildRoot(), nowMillis);
		return true;
	}

	public @Nullable Viewport paintedViewport() { return paintedViewport; }
	@Override public long pageGeneration() { return radial.pageGeneration(); }

	public boolean onPaintedPage() {
		return active && paintedViewport != null && paintedPageGeneration == radial.pageGeneration();
	}

	/** Check only before a new event. An already pressed row action survives its own refresh for revalidation. */
	public boolean canStartSystemCursorEvent() {
		if (!onPaintedPage()) return false;
		if (itemKey == null) return true;
		SpatialController.@Nullable MenuView drawn = paintedItemMenu;
		SpatialController.@Nullable MenuView current = activeMenu();
		if (drawn == null || current == null || !drawn.origin().equals(current.origin())
			|| drawn.choices().size() != current.choices().size()) return false;
		// Row menus contain only allowed type IDs and Back. Focus and display data do not affect their hit regions.
		for (int i = 0; i < drawn.choices().size(); i++) {
			SpatialController.@NotNull ChoiceView before = drawn.choices().get(i);
			SpatialController.@NotNull ChoiceView now = current.choices().get(i);
			if (!before.id().equals(now.id()) || before.startDegrees() != now.startDegrees()
				|| before.spanDegrees() != now.spanDegrees()) return false;
		}
		return true;
	}

	/** A list can paint without radial IDs. Precise still acknowledges only the individual leaves actually drawn. */
	public @NotNull Optional<@NotNull PreciseFrame> markPresented(@Nullable Snapshot painted,
		@NotNull @Unmodifiable Set<@NotNull String> paintedChoiceIds) {
		if (!active || painted == null || !painted.active() || !sessionKey.equals(painted.sessionKey())) return Optional.empty();
		paintedViewport = painted.viewport();
		paintedPageGeneration = painted.pageGeneration();
		paintedItemMenu = systemCursor && painted.inventoryView().retainedRowKey() != null ? painted.radial().menus().getLast() : null;
		if (liveToken == null || painted.preciseFrame() == null || painted.preciseFrame() != issuedPreciseFrame
			|| paintedChoiceIds.stream().noneMatch(id -> id.startsWith("precise:")) || !isPreciseSnapshot(painted.radial())
			|| presentedPreciseFrame != null && painted.preciseFrame().revision() < presentedPreciseFrame.revision()) return Optional.empty();
		Map<String, CapturedTarget> choices = new LinkedHashMap<>(presentedPreciseFrame == null ? Map.of() : presentedPreciseFrame.choices());
		for (String id : paintedChoiceIds) if (id.startsWith("precise:")) {
			choices.remove(id);
			var target = painted.preciseFrame().choices().get(id);
			if (target != null) choices.put(id, target);
		}
		Map<String, CapturedPingContext> contexts = new LinkedHashMap<>();
		for (var target : choices.values()) {
			var context = painted.preciseFrame().contexts().get(target.candidateId());
			if (context == null && presentedPreciseFrame != null) context = presentedPreciseFrame.contexts().get(target.candidateId());
			contexts.put(target.candidateId(), Objects.requireNonNull(context));
		}
		presentedPreciseFrame = new PreciseFrame(painted.preciseFrame().revision(), choices, contexts);
		return Optional.of(presentedPreciseFrame);
	}
	public Optional<PreciseFrame> presentedPrecise() { return Optional.ofNullable(presentedPreciseFrame); }
	private boolean isPreciseSnapshot(SpatialController.Snapshot snapshot) {
		return snapshot.active() && !snapshot.menus().isEmpty() && (sessionKey + ":precise").equals(snapshot.menus().getLast().menuId());
	}
	private @Nullable CapturedTarget paintedPrecise(@Nullable String focus) {
		return presentedPreciseFrame == null || focus == null ? null : presentedPreciseFrame.choices().get(focus);
	}

	/** Preserve the kind of input across a synchronous preview/geometry refresh, never a stale row reference. */
	@NotNullByDefault
	public sealed interface InventoryInput permits FreeItemRelease, ListHit, IntentPress {}

	@NotNullByDefault
	private enum ListHit implements InventoryInput { BACK, ROW, EMPTY }

	@NotNullByDefault
	private record IntentPress(@NotNull String key) implements InventoryInput {}

	public @Nullable InventoryInput previewInventoryInput() {
		if (!wheelClick || !isListActive()) return previewFreeItemRelease();
		if (list.isBackHoverFocused()) return ListHit.BACK;
		if (intentButtonFocused && forwardKey != null) return new IntentPress(forwardKey);
		return selectedRowCommittable() ? ListHit.ROW : ListHit.EMPTY;
	}

	public @NotNull PrimaryPress pressPrimary(long nowMillis) {
		return pressPrimary(nowMillis, previewInventoryInput());
	}

	/** Resolve exactly one press on the original surface. Only the runtime may end the hold. */
	public @NotNull PrimaryPress pressPrimary(long nowMillis, @Nullable InventoryInput input) {
		if (!active || !wheelClick || systemCursor && cursorGui == null) return PrimaryPress.IGNORED;
		boolean allowSelection = settings.wheelControlMode() == WheelControlMode.LEFT_CLICK_ONLY;
		@NotNull PrimaryPress result;
		if (input instanceof ListHit || input instanceof IntentPress) {
			if (!isListActive()) return PrimaryPress.IGNORED;
			if (input == ListHit.BACK) {
				result = radial.back(nowMillis) ? PrimaryPress.NAVIGATED : PrimaryPress.IGNORED;
			} else if (input instanceof IntentPress intent) {
				enterItem(null, nowMillis, intent.key());
				result = isItemActive() ? PrimaryPress.NAVIGATED : PrimaryPress.IGNORED;
			} else return allowSelection && input == ListHit.ROW && selectedRowCommittable() ? PrimaryPress.CONFIRM : PrimaryPress.IGNORED;
		} else {
			// An installed Precise leaf can disagree with the last painted version in either direction.
			if (allowSelection && liveToken != null && isPreciseBranchActive()) {
				@Nullable String focus = radial.snapshot().focusId();
				if (focus != null && focus.startsWith("precise:"))
					return paintedPrecise(focus) == null ? PrimaryPress.IGNORED : PrimaryPress.CONFIRM;
			}
			result = radial.pressPrimary(allowSelection, nowMillis);
		}
		if (result == PrimaryPress.NAVIGATED) synchronizeNavigation(nowMillis);
		return result;
	}

	/** Identity only. A null action is a release on this menu, not a release on the list beneath it. */
	@NotNullByDefault
	public record FreeItemRelease(@NotNull String key, @Nullable String action) implements InventoryInput {}

	public @Nullable FreeItemRelease previewFreeItemRelease() {
		if (!freeList || itemKey == null || !isItemActive()) return null;
		return new FreeItemRelease(itemKey, radial.previewRelease() instanceof SpatialController.Release.Committed committed
			? committed.action() : null);
	}

	public @NotNull SelectorIntent<@NotNull R> releaseIntent(long nowMillis) {
		return releaseIntent(nowMillis, null);
	}

	public @NotNull SelectorIntent<@NotNull R> releaseIntent(long nowMillis, @Nullable InventoryInput input) {
		if (!active || systemCursor && cursorGui == null) return new SelectorIntent.None<>();
		gesture.cancelEdge();
		@NotNull SelectorIntent<@NotNull R> result = new SelectorIntent.None<>();
		boolean livePrecise = liveToken != null && isPreciseBranchActive();
		@Nullable String preciseFocus = livePrecise ? radial.snapshot().focusId() : null;
		if (input instanceof FreeItemRelease itemRelease) {
			// The release refresh can move the origin or prune the menu. Never hit-test a second choice.
			if (itemRelease.key().equals(itemKey) && isItemActive()) result = itemMenuIntent(itemRelease.action());
			radial.cancel();
		} else if (isListActive()) {
			if (freeList) {
				@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
				list.pointAt(listLayout().hitRow(pointer.x(), pointer.y(), exactWindowStart()), false);
			}
			// A first batch can center the pointer on a row. Only an original row hit in
			// button modes can submit; Ping-only still uses the latest hit as before.
			if ((input == null || input == ListHit.ROW) && selectedRowCommittable())
				result = inventoryIntent(list.selectedKey(), directItemType());
			radial.cancel();
		} else if (radial.release(nowMillis) instanceof SpatialController.Release.Committed committed) {
			result = itemKey == null ? actions.getOrDefault(committed.action(), new SelectorIntent.None<>())
				: itemMenuIntent(committed.action());
		}
		if (livePrecise) {
			@Nullable CapturedTarget painted = paintedPrecise(preciseFocus);
			result = painted == null ? new SelectorIntent.None<>() : new SelectorIntent.CreateTarget<>(painted,
				painted.resolvedTarget().targetType().defaultPingType(), Admission.PRECISE_PRESENTED, presentedPreciseFrame.revision());
		}
		finish();
		return result;
	}

	/** Lifecycle abort is never ordinary release and cannot be revived by late observations. */
	public void abort() { opened = true; radial.cancel(); finish(); }

	private void finish() {
		cursorGui = null;
		paintedViewport = null;
		paintedItemMenu = null;
		gesture.rebase();
		resetMapping();
		pendingItemLanding = null;
		forwardKey = null;
		reveal = null;
		wheelReveal = null;
		resetListYInput();
		listPanel = null;
		projectedRows = null;
		pendingInitialX = false;
		pendingListY = Double.NaN;
		active = false; list.close(); rows.clear(); actions.clear(); projection = null; preview = null;
		displays.clear(); geometryMeasurement = null; displayProjection = null;
		itemKey = null; itemAnchorY = Double.NaN; listWasActive = false;
		inventoryDiagnostics.clear(); inventoryProjectionDirty = false;
		precise = Map.of(); preciseFrame = null; issuedPreciseFrame = null; presentedPreciseFrame = null; liveToken = null; liveLevel = null;
	}

	private SpatialMenu buildRoot() {
		actions.clear();
		PingType danger = ordinary.resolvedTarget().targetType().pingTypes().stream()
			.filter(type -> type.id().equals("danger")).findFirst().orElse(null);
		SpatialMenu.Choice dangerChoice = danger == null ? SpatialMenu.Choice.disabled("danger", "pingforit.ping_type.danger")
			: targetChoice("danger", "pingforit.ping_type.danger", ordinary, danger);
		List<SpatialMenu.Choice> intents = new ArrayList<>();
		for (PingType type : ordinary.resolvedTarget().targetType().pingTypes())
			intents.add(targetChoice("intent:" + type.id(), type.displayKey(), ordinary, type));
		List<SpatialMenu.Choice> candidates = new ArrayList<>();
		for (var type : TargetTypeCatalog.builtIn().resolutionOrder()) {
			CapturedTarget candidate = precise.get(type.id());
			String id = "precise:" + type.id();
			String label = "pingforit.spatial.target_type." + type.id();
			candidates.add(candidate == null ? SpatialMenu.Choice.disabled(id, label)
				: targetChoice(id, label, candidate, candidate.resolvedTarget().targetType().defaultPingType()));
		}
		List<SpatialMenu.Choice> content = buildContent();
		List<SpatialMenu.Choice> toggles = new ArrayList<>();
		for (SelectorIntent.CaptureToggle toggle : SelectorIntent.CaptureToggle.values()) {
			String id = "settings:" + toggle.name();
			actions.put(id, new SelectorIntent.ToggleNextCapture<>(toggle));
			int color = switch (toggle) {
				case FLUIDS -> 0x4DD0E1;
				case ENTITY_BLACKLIST -> 0xB388FF;
				case TRANSPARENT_BLOCKS -> 0x80CBC4;
			};
			toggles.add(SpatialMenu.Choice.leaf(id, "pingforit.spatial.toggle." + toggle.name().toLowerCase(java.util.Locale.ROOT), id)
				.withOutlineColor(color));
		}
		actions.put("cancel-marker", new SelectorIntent.CancelOwnMarker<>());
		return SpatialMenu.of(sessionKey + ":root",
			dangerChoice.withSector(0, 55),
			(content.isEmpty() ? SpatialMenu.Choice.disabled("content", "pingforit.spatial.content")
				: SpatialMenu.Choice.branch("content", "pingforit.spatial.content",
					new SpatialMenu(contentMenu, content).withPreferredBearing(inventoryMenu, 90))).withSector(45, 35),
			SpatialMenu.Choice.reserved("reserved-ne", "pingforit.spatial.reserved").withSector(90, 55),
			SpatialMenu.Choice.reserved("reserved-se", "pingforit.spatial.reserved").withSector(135, 35),
			SpatialMenu.Choice.leaf("cancel-marker", "pingforit.spatial.cancel", "cancel-marker")
				.withOutlineColor(0xFF8A65).withSector(180, 55),
			SpatialMenu.Choice.branch("precise", "pingforit.spatial.precise", new SpatialMenu(sessionKey + ":precise", candidates)).withSector(225, 35),
			SpatialMenu.Choice.branch("intent", "pingforit.spatial.intent", new SpatialMenu(sessionKey + ":intent", intents)).withSector(270, 55),
			SpatialMenu.Choice.branch("settings", "pingforit.spatial.settings", new SpatialMenu(sessionKey + ":settings", toggles)).withSector(315, 35));
	}

	private List<SpatialMenu.Choice> buildContent() {
		List<SpatialMenu.Choice> result = new ArrayList<>();
		if (projection == null) return result;
		result.addAll(buildContentLevel(List.of()));
		if (preview != null) {
			InventoryPreview<R> currentPreview = preview;
			boolean eligible = inventoryEligible();
			@Nullable String disabledReason = inventoryDisabledReason(currentPreview, eligible);
			logInventoryDisableTransition(disabledReason, currentPreview, eligible);
			if (disabledReason != null)
				result.add(SpatialMenu.Choice.disabled(inventoryMenu, currentPreview.labelKey()));
			else {
				result.add(SpatialMenu.Choice.branch(inventoryMenu, currentPreview.labelKey(),
					SpatialMenu.of(inventoryMenu, SpatialMenu.Choice.reserved(inventoryMenu + ":surface", currentPreview.labelKey()))));
			}
		} else loggedInventoryDisableKey = null;
		return result;
	}

	private @Nullable String inventoryDisabledReason(InventoryPreview<R> currentPreview, boolean eligible) {
		if (!eligible) return "inventory-ineligible";
		if (currentPreview.terminalReason() == InventoryFailureReason.SOURCE_UNAVAILABLE)
			return "preview-source-unavailable";
		if (currentPreview.statusMessage() != null) return null;
		Status status = currentPreview.status();
		if (status == Status.INVALID) return "preview-invalid";
		if (status == Status.UNAVAILABLE) return "preview-unavailable";
		if (status == Status.EXPIRED) return "preview-expired";
		if (currentPreview.allowedItemTypes().isEmpty()) return "no-allowed-types";
		return null;
	}

	private void logInventoryDisableTransition(@Nullable String reason, InventoryPreview<R> currentPreview,
		boolean eligible) {
		@Nullable String key = reason == null ? null : reason + ":" + fence.requestId() + ":"
			+ currentPreview.status() + ":" + eligible + ":" + currentPreview.allowedItemTypes().size();
		if (Objects.equals(loggedInventoryDisableKey, key)) return;
		loggedInventoryDisableKey = key;
		if (reason == null) return;
		ClientInventoryDiagnostics.selectorContentDisabled(reason, fence.requestId(), fence.previewSession(),
			currentPreview.status(), eligible, currentPreview.allowedItemTypes().size());
	}

	/**
	 * One level of the content tree. Direct member properties keep their
	 * established selectable or disabled row in source order; a declared group is
	 * emitted once, at the position of its first visible descendant, as a pure
	 * navigation branch with no release action. A group with no visible member
	 * choice is omitted instead of becoming a dead selectable root.
	 */
	private List<SpatialMenu.Choice> buildContentLevel(List<String> levelPath) {
		List<SpatialMenu.Choice> result = new ArrayList<>();
		Set<List<String>> emitted = new HashSet<>();
		for (Property property : projection.properties()) {
			if (!startsWith(property.groupPath(), levelPath)) continue;
			if (property.groupPath().size() == levelPath.size()) {
				result.add(propertyChoice(property));
				continue;
			}
			List<String> childPath = property.groupPath().subList(0, levelPath.size() + 1);
			if (!emitted.add(childPath)) continue;
			ContentGroup group = declaredGroup(childPath);
			if (group == null) continue;
			List<SpatialMenu.Choice> children = buildContentLevel(childPath);
			if (children.isEmpty()) continue;
			String id = groupChoiceId(childPath);
			result.add(SpatialMenu.Choice.branch(id, group.labelKey(), new SpatialMenu(id + ":menu", children)));
		}
		return result;
	}

	private SpatialMenu.Choice propertyChoice(Property property) {
		String id = contentMenu + ":property:" + menuToken(property.id());
		if (property.allowedTypes().isEmpty()) return SpatialMenu.Choice.disabled(id, property.labelKey());
		if (!settings.contentIntentEnabled()) {
			// Frozen OFF: one Attention-annotated leaf keeps the original
			// ref/value and the whole-marker Target-Type default. A disallowed
			// or missing Attention never falls back to another annotation.
			PingType attention = attentionType(property.allowedTypes());
			if (attention == null) return SpatialMenu.Choice.disabled(id, property.labelKey());
			actions.put(id, propertyIntent(property, attention));
			return SpatialMenu.Choice.leaf(id, property.labelKey(), id).withOutlineColor(attention.outlineColor());
		}
		List<SpatialMenu.Choice> types = new ArrayList<>();
		for (PingType type : property.allowedTypes()) {
			String action = id + ":" + type.id();
			actions.put(action, propertyIntent(property, type));
			types.add(SpatialMenu.Choice.leaf(action, type.displayKey(), action).withOutlineColor(type.outlineColor()));
		}
		actions.put(id, propertyIntent(property, property.defaultType()));
		return SpatialMenu.Choice.branch(id, property.labelKey(), id, new SpatialMenu(id + ":types", types))
			.withOutlineColor(property.defaultType().outlineColor());
	}

	private ContentGroup declaredGroup(List<String> path) {
		for (ContentGroup group : projection.groups()) if (group.path().equals(path)) return group;
		return null;
	}

	/** Pure-navigation parent identity: stable group steps, distinct from property keys. */
	private String groupChoiceId(List<String> path) {
		StringBuilder id = new StringBuilder(contentMenu).append(":group");
		for (String step : path) id.append(':').append(menuToken(step));
		return id.toString();
	}

	private SpatialMenu.Choice targetChoice(String id, String label, CapturedTarget candidate, PingType type) {
		actions.put(id, new SelectorIntent.CreateTarget<>(candidate, type));
		return SpatialMenu.Choice.leaf(id, label, id).withOutlineColor(type.outlineColor());
	}

	private SelectorIntent<R> propertyIntent(Property property, PingType type) {
		return new SelectorIntent.CreateProperty<>(ordinary, ordinary.resolvedTarget().targetType().defaultPingType(),
			PresentationPropertyIntent.of(property.ref(), property.observedValue(), type.id()));
	}

	private @NotNull SelectorIntent<@NotNull R> inventoryIntent(@Nullable String key, @Nullable PingType type) {
		@Nullable InventoryRow<@NotNull R> row = rows.get(key);
		if (row == null || !list.isOpen() || !row.key().equals(list.selectedKey())
			|| type == null || !allowedFor(key).contains(type)) return new SelectorIntent.None<>();
		return new SelectorIntent.SelectInventory<>(ordinary, fence, row.reference(),
			ordinary.resolvedTarget().targetType().defaultPingType(), type);
	}

	/** Resolve the same action against the latest lane permissions and row reference, never the default. */
	private @NotNull SelectorIntent<@NotNull R> itemMenuIntent(@Nullable String action) {
		if (action != null && itemKey != null && itemAvailable(itemKey)) {
			@NotNull String menu = itemMenu(itemKey);
			for (@NotNull PingType type : allowedFor(itemKey)) {
				if (action.equals(menu + ":" + type.id())) return inventoryIntent(itemKey, type);
			}
		}
		return new SelectorIntent.None<>();
	}

	private @NotNull SpatialMenu buildItemMenu(@NotNull String key) {
		@NotNull List<SpatialMenu.@NotNull Choice> choices = new ArrayList<>();
		@NotNull String menu = itemMenu(key);
		for (@NotNull PingType type : allowedFor(key)) {
			@NotNull String action = menu + ":" + type.id();
			choices.add(SpatialMenu.Choice.leaf(action, type.displayKey(), action).withOutlineColor(type.outlineColor()));
		}
		return new SpatialMenu(menu, choices);
	}

	private void enterItem(@Nullable Point turn, long nowMillis) {
		enterItem(turn, nowMillis, intentButtonFocused ? forwardKey : null);
	}

	private void enterItem(@Nullable Point turn, long nowMillis, @Nullable String intentKey) {
		@NotNull SpatialInventoryLayout layout = listLayout();
		@Nullable String departure = intentKey != null ? intentKey : forwardKey;
		if (freeList && departure != null) {
			// Outside the rows there is no direct selection. Restore the departure
			// key only on completing Forward, and only if it still owns that row.
			@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
			int index = intentKey != null ? list.indexOf(intentKey) : layout.hitRow(layout.centerX(), pointer.y(), exactWindowStart());
			if (index < layout.first() || index >= layout.endExclusive()
				|| !departure.equals(list.keyAt(index)) || allowedFor(departure).isEmpty()) return;
			list.pointAt(index, false);
		}
		@Nullable String key = list.selectedKey();
		if (key == null || !itemAvailable(key)) return;
		// Forward can complete at a screen edge without moving the pointer.
		resetPointerInput();
		if (freeList && list.setWindowStart(exposedWindow(layout, list.selectedIndex()))) layout = listLayout();
		double y = freeList ? layout.rowCenterY(list.selectedIndex()) : layout.centerY();
		if (!Double.isFinite(y)) return;
		double sign = list.direction().forward() == InventoryListModel.Side.RIGHT ? 1 : -1;
		@NotNull Point anchor = new Point(layout.centerX(), y);
		@NotNull Point origin = itemOrigin(anchor.x(), y, sign);
		forwardKey = null;
		intentButtonFocused = false;
		intentDwell = null;
		reveal = null;
		pendingInitialX = false;
		pendingListY = Double.NaN;
		itemKey = key;
		itemAnchorY = y;
		if (!freeList) resetMapping();
		@NotNull Point landing = turn == null ? origin : new Point(origin.x() + turn.x(), origin.y() + turn.y());
		if (!systemCursor && viewport != null && !viewport.confine(landing).equals(landing)) {
			// The outgoing list viewport must not turn a centered entry into a selection.
			// A Full Mapping turn can demand only the pan reachable with the child centered.
			pendingItemLanding = new Viewport(viewport.width(), viewport.height(), -origin.x(), -origin.y()).confine(landing);
			viewport = keepItemLandingVisible(viewport);
		}
		radial.enterExternal(buildItemMenu(key), origin, anchor, landing, viewport, nowMillis);
	}

	/** Move the shared projection only as far as necessary, without replaying any pointer travel. */
	private @NotNull Viewport keepItemLandingVisible(@NotNull Viewport sample) {
		@Nullable Point landing = pendingItemLanding;
		if (landing == null) return sample;
		@NotNull Point clipped = sample.confine(landing);
		if (clipped.equals(landing)) {
			pendingItemLanding = null;
			return sample;
		}
		return new Viewport(sample.width(), sample.height(), sample.viewX() + (clipped.x() - landing.x()),
			sample.viewY() + (clipped.y() - landing.y()));
	}

	/**
	 * The item menu is anchored below and forward of its selected row: its
	 * horizontal clearance is measured from the panel's forward edge, and the
	 * same clearance is added below the row anchor. The row anchor itself stays
	 * the return origin.
	 */
	private SpatialController.Point itemOrigin(double axisX, double rowAnchorY, double forwardSign) {
		double clearance = itemClearance;
		return new SpatialController.Point(axisX + forwardSign * (geometry.width() / 2.0 + clearance),
			rowAnchorY + clearance);
	}

	/**
	 * Prepares the frozen item-menu clearance before the first possible entry
	 * and on every effective change. A positive finite horizontal distance from
	 * the panel's forward edge to the item-menu centre is required, and the same
	 * distance offsets the centre below the row anchor; the renderer owns the
	 * formula. While an item submenu is active, the frozen key and row anchor
	 * stay and only the external placement is repositioned.
	 */
	public void updateItemClearance(double clearance, long nowMillis) {
		if (!Double.isFinite(clearance) || !(clearance > 0.0))
			throw new IllegalArgumentException("item clearance must be positive and finite");
		if (clearance == itemClearance) return;
		itemClearance = clearance;
		repositionItem(nowMillis);
	}

	/**
	 * Installs this frame's bounded presentation ports before input. Display
	 * projection is reused until an item's transmitted identity changes; geometry
	 * is refreshed again after discovery/navigation so the first input on a new
	 * surface and the ensuing paint cannot consume different content widths.
	 */
	public void prepareInventoryGeometry(@NotNull Function<@NotNull SpatialInventoryView, @NotNull ListGeometry> measurement,
		@NotNull Function<SpatialInventoryView.@NotNull Row, SpatialInventoryView.@Nullable RowDisplay> displayProjection, long nowMillis) {
		prepareInventoryGeometry(measurement, displayProjection, nowMillis, false);
	}

	/** A simultaneous resize and batch must see the old slot once and the new content and capacity together. */
	public void prepareInventoryGeometry(@NotNull Function<@NotNull SpatialInventoryView, @NotNull ListGeometry> measurement,
		@NotNull Function<SpatialInventoryView.@NotNull Row, SpatialInventoryView.@Nullable RowDisplay> displayProjection,
		long nowMillis, boolean refreshContent) {
		this.geometryMeasurement = Objects.requireNonNull(measurement);
		if (this.displayProjection == null) projectedRows = null;
		this.displayProjection = Objects.requireNonNull(displayProjection);
		// An accepted projection already measures the retained list during navigation sync.
		if (refreshContent && pollContent(nowMillis) && list.isOpen()) return;
		refreshInventoryGeometry(null, nowMillis);
	}

	/** Pre-merge state in controller space. The old window may clamp twice before the final capacity is known. */
	@NotNullByDefault
	private record FreePosition(@Nullable String key, int index, @NotNull SpatialInventoryLayout panel, double y,
		@Nullable String pendingKey) {
		double slot() { return index - panel.windowStart(); }

		double targetY(@NotNull SpatialInventoryLayout next, int selected) {
			double fraction = Math.clamp((y - panel.rowTop(index)) / panel.rowHeight(), 0, 1);
			double top = next.rowTop(selected);
			double bottom = Math.min(next.rowsBottom(), next.rowTop(selected + 1));
			// An almost-bottom sample must stay on this side of a half-open boundary after scaling.
			return Math.max(next.rowsTop(), Math.min(Math.fma(fraction, next.rowHeight(), top), Math.nextDown(bottom)));
		}
	}

	private @Nullable FreePosition freePosition() {
		if (!freeList || !list.isOpen()) return null;
		double y = itemKey == null ? Objects.requireNonNull(radial.snapshot().pointer()).y() : Double.NaN;
		return new FreePosition(list.selectedKey(), list.selectedIndex(), listLayout(), y, pendingRowKey());
	}

	private @Nullable String pendingRowKey() {
		if (!Double.isFinite(pendingListY)) return null;
		@NotNull SpatialInventoryLayout panel = listLayout();
		return panel.containsRowY(pendingListY) ? list.keyAt(panel.rowAt(pendingListY, exactWindowStart())) : null;
	}

	private void restoreFreePosition(@NotNull FreePosition previous) {
		if (wheelReveal != null) return; // Unchanged geometry and order, e.g. a count-only update.
		boolean retained = freeSelectionInitialized && previous.key() != null && previous.key().equals(list.selectedKey());
		if (retained) list.restoreSlot(previous.slot());
		else if (previous.panel().windowStart() != list.windowStart()) {
			// Without a surviving hit, preserve the page and let the current pointer choose any replacement.
			list.setWindowStart(previous.panel().windowStart());
		}

		// Clipping can put the pointer on a different row. Restore the old height only if
		// it still belongs to the same entry in the final window, not the footer or a replacement.
		if (Double.isFinite(pendingListY) && (previous.pendingKey() == null || !previous.pendingKey().equals(pendingRowKey())))
			pendingListY = Double.NaN;
		if (!retained) return;
		if (itemKey != null || listAlignmentPending) {
			// A slot that still intersects a smaller panel can leave the retained
			// row's center in the footer. Expose it before anchoring or returning.
			list.setWindowStart(exposedWindow(listLayout(), list.selectedIndex()));
			return;
		}
		if (systemCursor || !isListActive() || Double.isFinite(pendingListY)
			|| !Double.isFinite(previous.y())) return;
		int index = list.selectedIndex();
		@NotNull SpatialInventoryLayout panel = listLayout();
		if (!panel.containsRowY(previous.y()) || panel.rowAt(previous.y(), exactWindowStart()) != index)
			pendingListY = previous.targetY(panel, index);
	}

	private void refreshInventoryGeometry(@Nullable FreePosition previous, long nowMillis) {
		@Nullable ListGeometry measured = geometryMeasurement == null ? null : Objects.requireNonNull(geometryMeasurement.apply(inventoryView(null)));
		settleInventoryGeometry(measured, previous, nowMillis);
	}

	/** Refresh shared metrics without reopening the list or altering its focus or wheel state. */
	public void updateListGeometry(@NotNull ListGeometry next, long nowMillis) {
		settleInventoryGeometry(Objects.requireNonNull(next, "geometry"), null, nowMillis);
	}

	/** Install the final measurement and window before doing at most one non-input Y placement. */
	private void settleInventoryGeometry(@Nullable ListGeometry next, @Nullable FreePosition previous, long nowMillis) {
		if (next != null && (!next.equals(geometry) || next.childClearance() != itemClearance)) {
			if (previous == null) previous = freePosition();
			settleWheelReveal();
			// Row count and capacity do not move the logical Back edge. Only an
			// actual pointer correction or a changed side boundary invalidates it.
			if (next.width() != geometry.width() && isListActive()) resetSideEvidence();
			if (!freeList && next.rowHeight() != geometry.rowHeight()) resetListYInput();
			geometry = next;
			listPanel = null;
			list.setVisibleRows(next.visibleRows());
			itemClearance = next.childClearance();
			repositionItem(nowMillis);
		}
		if (list.isOpen()) {
			if (previous != null) restoreFreePosition(previous);
			alignListPointer(nowMillis);
		}
	}

	private void repositionItem(long nowMillis) {
		if (!isItemActive()) return;
		InventoryListModel.@NotNull Snapshot state = list.snapshot();
		double sign = state.direction().forward() == InventoryListModel.Side.RIGHT ? 1.0 : -1.0;
		double axisX = state.axisX();
		@NotNull Point origin = itemOrigin(axisX, itemAnchorY, sign);
		@NotNull Point anchor = new Point(axisX, itemAnchorY);
		SpatialController.@NotNull MenuView menu = Objects.requireNonNull(activeMenu());
		if (origin.equals(menu.origin()) && anchor.equals(menu.parentOrigin())) return;
		pendingItemLanding = null;
		radial.repositionExternal(origin, anchor, nowMillis);
	}

	/**
	 * Consumes the controller's cumulative user-return notification after any
	 * potentially navigating operation. A return to the still-retained list
	 * rigidly translates the frozen panel geometry and cached row anchor by the
	 * applied vector before the item-to-list mode sync rebases the gesture.
	 *
	 * @return whether a new user return was observed (even for a zero vector)
	 */
	private boolean consumeUserReturn() {
		SpatialController.@NotNull UserReturnPlacement placement = radial.userReturnPlacement();
		if (placement.sequence() == returnSequence) return false;
		double deltaX = placement.totalTranslation().x() - returnTranslationX;
		double deltaY = placement.totalTranslation().y() - returnTranslationY;
		returnSequence = placement.sequence();
		returnTranslationX = placement.totalTranslation().x();
		returnTranslationY = placement.totalTranslation().y();
		if (isListActive() && list.isOpen()) {
			list.translate(deltaX, deltaY);
			listPanel = null;
			projectedRows = null;
			if (Double.isFinite(itemAnchorY)) itemAnchorY += deltaY;
		}
		return true;
	}

	private void synchronizeNavigation(long nowMillis) {
		synchronizeNavigation(nowMillis, null);
	}

	private void synchronizeNavigation(long nowMillis, @Nullable FreePosition previous) {
		boolean userReturn = consumeUserReturn();
		@NotNull @Unmodifiable List<SpatialController.@NotNull MenuView> menus = radial.snapshot().menus();
		boolean hasList = menus.stream().anyMatch(menu -> menu.menuId().equals(inventoryMenu));
		if (!hasList) {
			boolean listExited = listWasActive || Double.isFinite(inventoryEntryBearing);
			if (listExited) gesture.rebase();
			if (listExited || itemKey != null) resetMapping();
			pendingItemLanding = null;
			listPanel = null;
			projectedRows = null;
			forwardKey = null;
			reveal = null;
			wheelReveal = null;
			resetListYInput();
			freeSelectionInitialized = false;
			pendingInitialX = false;
			pendingListY = Double.NaN;
			listAlignmentPending = false;
			list.close(); listWasActive = false; itemKey = null; itemAnchorY = Double.NaN;
			inventoryDiagnostics.clear(); inventoryProjectionDirty = false;
			// Back moves Details to the pointer. Only an automatic return moves the pointer instead.
			if (listExited && !userReturn) returnToContent(nowMillis);
			inventoryEntryBearing = Double.NaN;
			return;
		}
		if (isListActive()) {
			pendingItemLanding = null;
			if (!list.isOpen()) {
				SpatialController.@NotNull MenuView menu = menus.getLast();
				if (freeList) inventoryEntryBearing = inventoryBearing(menus.get(menus.size() - 2));
				listPanel = null;
				projectedRows = null;
				list.open(listEntries(new ArrayList<>(rows.values())), menu.origin().x(), menu.origin().y(),
					wheelClick ? InventoryListModel.Direction.BACK_LEFT
						: InventoryListModel.directionFor(bearing(menu.origin(), menu.parentOrigin())));
				list.setStatus(previewStatus() == Status.READY ? InventoryListModel.Status.COMPLETE : InventoryListModel.Status.UPDATING);
				gesture.begin(list.direction());
				resetMapping();
				radial.useExternalSurface();
				if (!systemCursor) radial.rebase(menu.origin().x(), menu.origin().y(), nowMillis);
				listAlignmentPending = !freeList;
				freeSelectionInitialized = systemCursor;
				pendingListY = Double.NaN;
				inventoryProjectionDirty = true;
			} else if (userReturn || !listWasActive) {
				// Only the user-return path already translated the entire pattern.
				// Neither path reopens the model or rearms the shared held-Back latch.
				resetListYInput(); // A row menu took its own input, even if returning requires no pointer alignment.
				gesture.rebase();
				resetMapping();
				list.setBackHoverFocused(false);
				radial.alignExternalBack(false, false);
				if (!userReturn && !freeList) {
					@NotNull Point pointer = Objects.requireNonNull(radial.snapshot().pointer());
					radial.rebase(pointer.x(), pointer.y(), nowMillis);
				}
				listAlignmentPending = !freeList || userReturn && !systemCursor;
			}
			itemKey = null;
			itemAnchorY = Double.NaN;
			listWasActive = true;
		} else listWasActive = false;
		refreshInventoryGeometry(previous, nowMillis);
		if (list.isOpen()) {
			if (inventoryProjectionDirty) {
				inventoryProjectionDirty = false;
				inventoryDiagnostics.observe(fence, list.status(), list.size(), preview, rows, key -> {
					@Nullable PreparedDisplay cached = displays.get(key);
					return cached == null ? null : cached.display();
				});
			}
		} else {
			inventoryDiagnostics.clear(); inventoryProjectionDirty = false;
		}
	}

	/**
	 * An automatic return to Details targets the edge of its deadzone. Free uses
	 * the direction recorded on entry. Full Mapping uses the current center of
	 * the InventoryDisplay sector. Even after reaching the target, Free keeps it
	 * until the player moves the pointer. A resize can then clip the pointer
	 * without selecting a parent choice. Back from a row menu returns only to the list.
	 */
	private void returnToContent(long nowMillis) {
		SpatialController.@Nullable MenuView parent = activeMenu();
		if (parent == null || !contentMenu.equals(parent.menuId())) return;
		if (systemCursor) {
			radial.waitForSystemCursorMovement();
			return;
		}
		double degrees = freeList ? inventoryEntryBearing : inventoryBearing(parent);
		if (!Double.isFinite(degrees)) return;
		double radius = radial.snapshot().deadzone();
		if (!freeList && !(radius > 0.0)) return;
		double radians = Math.toRadians(degrees);
		radial.placeReturn(new Point(parent.origin().x() + Math.sin(radians) * radius,
			parent.origin().y() - Math.cos(radians) * radius), nowMillis, freeList);
	}

	private double inventoryBearing(SpatialController.@NotNull MenuView parent) {
		for (SpatialController.@NotNull ChoiceView choice : parent.choices()) {
			if (inventoryMenu.equals(choice.id()) && !choice.disabled() && choice.spanDegrees() > 0.0)
				return choice.startDegrees() + choice.spanDegrees() / 2.0;
		}
		return Double.NaN;
	}

	private @NotNull SpatialInventoryView baseInventoryView(InventoryListModel.@Nullable Snapshot state) {
		if (projectedRows == null) {
			if (state == null) state = list.snapshot();
			projectedRows = new ProjectedRows(paintRows(state), state.axisX(), state.glideBaseY());
		}
		@NotNull SpatialInventoryView view = new SpatialInventoryView(listKey(), active && list.isOpen(), projectedRows.rows(),
			state == null ? list.selectedIndex() : state.selectedIndex(), visibleWindowStart(), geometry.visibleRows(),
			list.direction().back() == InventoryListModel.Side.LEFT, previewStatus(), projectedRows.axisX(), projectedRows.glideBaseY())
			.withInteraction(settings.inventoryInteractionMode());
		if (!wheelClick || !view.open()) return view;
		// Measurement also needs the button layout, even before the first row arrives.
		int index = -1;
		if (itemKey == null) {
			if (forwardKey != null && !allowedFor(forwardKey).isEmpty()) index = list.indexOf(forwardKey);
			else if (itemAvailable(list.selectedKey())) index = view.selectedIndex();
		}
		boolean focused = index >= 0 && intentButtonFocused;
		return view.withButtons(index, focused, focused ? intentDwell : null);
	}

	private @NotNull SpatialInventoryView inventoryView(InventoryListModel.@Nullable Snapshot state) {
		@NotNull SpatialInventoryView view = baseInventoryView(state);
		if (preview != null) view = view.withResourceGroups(preview.resourceGroups().stream()
			.map(group -> new SpatialInventoryView.ResourceGroup(group.resourceKind(), group.labelKey(), group.status(), group.statusMessage())).toList())
			.withStatusMessage(preview.statusMessage());
		boolean listActive = isListActive();
		view = view.withBackAffordance(listActive && list.isBackHoverFocused());
		if (itemKey != null) view = view.withSelectedRowCenterY(itemAnchorY);
		boolean forward = listActive && forwardAvailable(view);
		view = view.withNavigation(isItemActive() ? itemKey : null, forward, selectedRowCommittable());
		if (freeList) return view;
		double center = mappingMotion.center(list.mappedPosition(), mappingMillis, settings.reduceMotion(), mappingCapacity());
		double panelPosition = 0, sideProgress = 0;
		if (listActive) {
			double x = Objects.requireNonNull(radial.snapshot().pointer()).x();
			panelPosition = Math.clamp((x - view.axisX()) / (geometry.width() / 2), -1, 1);
			double travel = gesture.horizontalTravel();
			boolean towardBack = view.backLeft() ? travel < 0 : travel > 0;
			if (towardBack || forward) sideProgress = Math.clamp(travel / settings.stroke(), -1, 1);
		}
		boolean focused = forward && gesture.isForwardSideFocused();
		return view.withMapping(new SpatialInventoryView.Mapping(center, panelPosition, sideProgress, focused,
			focused ? intentDwell : null));
	}

	private @NotNull @Unmodifiable List<SpatialInventoryView.@NotNull Row> paintRows(InventoryListModel.@NotNull Snapshot state) {
		@NotNull List<SpatialInventoryView.@NotNull Row> paintRows = new ArrayList<>(state.entries().size());
		for (InventoryListModel.@NotNull Entry entry : state.entries()) {
			@Nullable InventoryRow<@NotNull R> row = rows.get(entry.key());
			if (row == null) continue;
			@Nullable PingType type = directItemType(row.key());
			@Nullable Integer outline = type != null && allowedFor(row.key()).contains(type) ? type.outlineColor() : null;
			@Nullable PreparedDisplay prepared = displays.get(row.key());
			if (displayProjection != null && (prepared == null || !Objects.equals(prepared.itemId(), row.itemId())
				|| !prepared.label().equals(row.label()) || !Objects.equals(prepared.json(), row.displayJson()))) {
				SpatialInventoryView.@NotNull Row paint = new SpatialInventoryView.Row(row.resourceKind(), row.key(), row.label(),
					row.count(), row.itemId(), row.displayJson(), row.quality(), outline, null);
				prepared = new PreparedDisplay(row.itemId(), row.label(), row.displayJson(), displayProjection.apply(paint));
				displays.put(row.key(), prepared);
				SpatialInventoryView.@Nullable RowDisplay display = prepared.display();
				if (display != null && active && list.isOpen()) inventoryDiagnostics.observeDisplay(row, display);
			}
			paintRows.add(new SpatialInventoryView.Row(row.resourceKind(), row.key(), row.label(), row.count(), row.itemId(), row.displayJson(),
				row.quality(), outline, prepared == null ? null : prepared.display()));
		}
		return List.copyOf(paintRows);
	}

	/** Complete logical panel layout; navigation flags are never layout inputs. */
	private @NotNull SpatialInventoryLayout listLayout() {
		// Relayout and translation invalidate the panel. Fractional scrolling
		// changes just its window, never the measured content or display rows.
		if (listPanel == null || listPanel.windowStart() != visibleWindowStart() || listPanel.count() != Math.min(list.size(), geometry.visibleRows()))
			listPanel = geometry.layout(baseInventoryView(null));
		return listPanel;
	}

	private String listKey() {
		return inventoryMenu + ":" + fence.requestId() + ":" + fence.previewSession();
	}

	private Status previewStatus() {
		return preview == null ? Status.UNKNOWN : preview.status();
	}

	/**
	 * Direct-release annotation under the frozen content-intent preference:
	 * the live preview's default item type when ON, otherwise authorized Attention.
	 * Missing authorization stays null instead of inventing one.
	 */
	private @Nullable PingType directItemType() {
		return directItemType(list.selectedKey());
	}
	private @Nullable PingType directItemType(@Nullable String key) {
		if (preview == null || unavailable(preview.status())) return null;
		@Nullable InventoryRow<R> row = rows.get(key);
		if (row == null) return null;
		if (settings.contentIntentEnabled()) return preview.defaultType(row.resourceKind());
		return attentionType(allowedFor(key));
	}
	private @NotNull @Unmodifiable List<@NotNull PingType> allowedFor(@Nullable String key) {
		@Nullable InventoryRow<@NotNull R> row = rows.get(key);
		return preview == null || unavailable(preview.status()) || row == null ? List.of() : preview.allowed(row.resourceKind());
	}

	private static PingType attentionType(List<PingType> allowedTypes) {
		for (PingType type : allowedTypes) if ("attention".equals(type.id())) return type;
		return null;
	}

	/**
	 * A Free departure can retain the Forward affordance while the direct
	 * selection is empty. It cannot be used to draw a selected-row border.
	 */
	private boolean forwardAvailable(@NotNull SpatialInventoryView view) {
		if (forwardKey != null) return true;
		if (!itemAvailable(list.selectedKey())) return false;
		@NotNull SpatialInventoryLayout layout = geometry.layout(view);
		return Double.isFinite(freeList ? layout.rowCenterY(view.selectedIndex()) : layout.centerY());
	}

	private boolean itemAvailable(@Nullable String key) {
		return settings.contentIntentEnabled() && list.isOpen()
			&& key != null && key.equals(list.selectedKey()) && !allowedFor(key).isEmpty();
	}

	/**
	 * Direct release of the selected row would yield an inventory intent under
	 * the current preview/reference/annotation gates and no Back focus. It can
	 * remain true while the toggle is OFF and Forward is unavailable.
	 */
	private boolean selectedRowCommittable() {
		if (!isListActive() || !list.isOpen() || list.isBackHoverFocused()) return false;
		@Nullable String key = list.selectedKey();
		if (key == null || !rows.containsKey(key)) return false;
		@Nullable PingType type = directItemType();
		return type != null && preview != null && allowedFor(key).contains(type);
	}

	/** True while the Ping Type menu for an inventory row is active. */
	public boolean isItemActive() {
		return active && itemKey != null && itemMenu(itemKey).equals(activeMenuId());
	}

	private @NotNull @Unmodifiable List<InventoryListModel.@NotNull Entry> listEntries(@NotNull List<@NotNull InventoryRow<@NotNull R>> batch) {
		return batch.stream().map(row -> new InventoryListModel.Entry(row.resourceKind(), row.key(), row.label(),
			row.count() == null ? -1 : row.count(), row.quality().name())).toList();
	}

	private boolean inventoryEligible() {
		return !(ordinary.resolvedTarget().target() instanceof Target.BlockTarget) || ordinary.face().isPresent();
	}
	/**
	 * True while the inventory list or one of its item submenus is the active
	 * navigation path. Leaving the list back to Content, or a programmatic exit
	 * through unavailable content, ends this path.
	 */
	public boolean inventoryPathActive() {
		if (!active) return false;
		@Nullable String activeMenu = activeMenuId();
		return activeMenu != null && (activeMenu.equals(inventoryMenu)
			|| activeMenu.startsWith(inventoryMenu + ":item:"));
	}
	private boolean isListActive() { return active && inventoryMenu.equals(activeMenuId()); }
	private @NotNull String itemMenu(@NotNull String key) { return inventoryMenu + ":item:" + menuToken(key); }
	private @Nullable String activeMenuId() {
		SpatialController.@Nullable MenuView menu = activeMenu();
		return menu == null ? null : menu.menuId();
	}
	private SpatialController.@Nullable MenuView activeMenu() {
		@NotNull @Unmodifiable List<SpatialController.@NotNull MenuView> menus = radial.snapshot().menus();
		return menus.isEmpty() ? null : menus.get(menus.size() - 1);
	}
	private static boolean unavailable(Status status) {
		return status == Status.UNAVAILABLE || status == Status.INVALID || status == Status.EXPIRED;
	}
	private static double bearing(SpatialController.Point from, SpatialController.Point to) {
		return (Math.toDegrees(Math.atan2(to.x() - from.x(), from.y() - to.y())) + 360) % 360;
	}
	private static List<PingType> checkedTypes(List<PingType> types, PingType defaultType) {
		List<PingType> copy = List.copyOf(types);
		Set<String> ids = new HashSet<>();
		for (PingType type : copy) if (!ids.add(type.id())) throw new IllegalArgumentException("duplicate Ping Type");
		if (copy.isEmpty() ? defaultType != null : !copy.contains(defaultType)) throw new IllegalArgumentException("default must be allowed");
		return copy;
	}
	/** A precise map key names a fixed slot whose admissible canonical class may be broader than its own id. */
	private static PreciseTargetType preciseSlot(String targetTypeId) {
		for (PreciseTargetType type : PreciseTargetType.values())
			if (type.targetTypeId().equals(targetTypeId)) return type;
		throw new IllegalArgumentException("unknown precise allocation type");
	}
	private static void requireId(String id) {
		if (id == null || id.isBlank()) throw new IllegalArgumentException("blank identity");
	}
	/** UI keys are framed independently of opaque domain keys and action suffixes. */
	private static String menuToken(String value) {
		return java.util.Base64.getUrlEncoder().withoutPadding()
			.encodeToString(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}
	private static boolean positive(double value) { return Double.isFinite(value) && value > 0; }
	private static boolean nonNegative(double value) { return Double.isFinite(value) && value >= 0; }
	private static boolean startsWith(List<String> path, List<String> prefix) {
		return path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix);
	}
}
