package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import nx.pingwheel.common.client.marker.HudSource;
import nx.pingwheel.common.client.marker.MarkerOverlayState;
import nx.pingwheel.common.client.marker.MarkerView;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.ClientConfigBounds;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEgg.Frame;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.client.HudProperty;
import nx.pingwheel.common.render.InventoryTrackingRenderer.Line;
import nx.pingwheel.common.render.InventoryTrackingRenderer.MarkerLines;
import nx.pingwheel.common.render.MarkerHudLayout.ItemSource;
import nx.pingwheel.common.render.RenderColorPolicy.LabelColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/** One GUI invocation. Never write a row allocation or a tracking label back to a cached view. */
@NotNullByDefault
public final class MarkerHudFrame {
	@NotNullByDefault
	public record PropertyRow(@NotNull MarkerId sourceId, int markerArgb, @NotNull HudProperty property) {
		// Plain provider text has no selection identity, but remains ordinary colored content.
		private boolean isContent() { return property.explicit() || property.ref() == null; }
	}

	@NotNullByDefault
	public record TrackingRow(@NotNull MarkerId sourceId, int markerArgb, @NotNull Line line) {}

	@NotNullByDefault
	record EasterEggRow(@NotNull Frame frame, int row) {}

	@NotNullByDefault
	private record Plan(@NotNull @Unmodifiable List<@NotNull PropertyRow> properties,
		@Nullable PropertyRow itemName, @Nullable PropertyRow itemCount, boolean hasContent,
		@Nullable Target matchedTarget, @Nullable ItemSource matchedDrop, int firstTrackingRow,
		@NotNull @Unmodifiable List<@NotNull TrackingRow> trackingRows, @Nullable EasterEggRow easterEgg) {}

	private static final @NotNull Plan NO_ROWS = new Plan(List.of(), null, null, false, null, null, 0, List.of(), null);
	private static final @NotNull MarkerHudFrame EMPTY = new MarkerHudFrame();
	final @NotNull @Unmodifiable List<@NotNull MarkerView> views;
	final @NotNull @Unmodifiable List<@NotNull MarkerLines> tracking;
	private final @NotNull @Unmodifiable Map<@NotNull MarkerId,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> capturedSources;
	private final @NotNull @Unmodifiable Map<@NotNull MarkerId, @NotNull Plan> byId;
	private final boolean hasTrackingRows;
	private final int limit;
	private final boolean nameColor, contentColor, preserveColoredNames, showEasterEggs;

	public static @NotNull MarkerHudFrame capture(@NotNull @Unmodifiable List<@NotNull MarkerLines> tracking) {
		@NotNull @Unmodifiable List<@NotNull MarkerView> views = MarkerOverlayState.INSTANCE.renderViews();
		if (views.isEmpty() && tracking.isEmpty()) return EMPTY;
		try {
			return new MarkerHudFrame(views, tracking, ClientConfig.HANDLER.getConfig(), MarkerOverlayState.INSTANCE.propertySources());
		} catch (@NotNull RuntimeException | LinkageError | AssertionError failure) {
			if (views.isEmpty()) InventoryTrackingDiagnostics.layoutFailed("config", failure);
			else MarkerHudDraw.Preparation.HUD.failed(failure, () -> "views=" + views.size() + " tracking=" + tracking.size());
			return EMPTY;
		}
	}

	private MarkerHudFrame() {
		views = List.of();
		tracking = List.of();
		capturedSources = Map.of();
		byId = Map.of();
		hasTrackingRows = false;
		limit = 0;
		nameColor = contentColor = preserveColoredNames = showEasterEggs = false;
	}

	MarkerHudFrame(@NotNull @Unmodifiable List<@NotNull MarkerView> views,
		@NotNull @Unmodifiable List<@NotNull MarkerLines> tracking, @NotNull ClientConfig config) {
		this(views, tracking, config, Map.of());
	}

	MarkerHudFrame(@NotNull @Unmodifiable List<@NotNull MarkerView> views,
		@NotNull @Unmodifiable List<@NotNull MarkerLines> tracking, @NotNull ClientConfig config,
		@NotNull @Unmodifiable Map<@NotNull MarkerId, @NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> sources) {
		this.views = views;
		this.tracking = tracking;
		capturedSources = sources;
		limit = config.getMaxTargetInfoLines();
		nameColor = config.isMarkerNameColorEnabled();
		contentColor = config.isMarkerContentColorEnabled();
		preserveColoredNames = config.isPreserveColoredTargetNames();
		showEasterEggs = config.isShowEasterEggs();
		if (tracking.isEmpty() && sources.isEmpty()) {
			byId = Map.of();
			hasTrackingRows = false;
			return;
		}

		// Join once by primary ID without changing either pass's paint order. A missing
		// or mismatched ordinary view reserves no space in the independent tracking pass.
		@NotNull Map<@NotNull MarkerId, @NotNull MarkerLines> pending = HashMap.newHashMap(tracking.size());
		for (@NotNull MarkerLines marker : tracking) pending.put(marker.id(), marker);
		@NotNull Map<@NotNull MarkerId, @NotNull Plan> plans = HashMap.newHashMap(Math.max(sources.size(), tracking.size()));
		boolean allocated = false;
		for (@NotNull MarkerView view : views) {
			@NotNull MarkerId id = view.getId();
			@Nullable MarkerLines marker = pending.remove(id);
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> group = sources.getOrDefault(id, List.of());
			if (marker == null && group.isEmpty()) continue;
			@NotNull Plan plan = plan(view, group, marker);
			plans.put(id, plan);
			allocated |= !plan.trackingRows().isEmpty();
		}
		for (@NotNull MarkerLines marker : pending.values()) {
			@NotNull Plan plan = plan(null, List.of(), marker);
			plans.put(marker.id(), plan);
			allocated |= !plan.trackingRows().isEmpty();
		}
		byId = Collections.unmodifiableMap(plans);
		hasTrackingRows = allocated;
	}

	private @NotNull Plan plan(@Nullable MarkerView view,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources, @Nullable MarkerLines marker) {
		// Resolve each special position across all sources before bounding ordinary rows.
		@Nullable PropertyRow first = null;
		@Nullable PropertyRow itemName = null;
		@Nullable PropertyRow itemCount = null;
		@Nullable Frame egg = null;
		for (@NotNull HudSource<@NotNull HudProperty> source : sources) {
			if (showEasterEggs && egg == null) egg = source.easterEgg();
			boolean primary = view != null && view.getId().equals(source.sourceId());
			for (@NotNull HudProperty property : source.rows()) {
				switch (property.placement()) {
					case DEFAULT_ROW -> first = select(first, source, property, primary);
					case ITEM_NAME -> itemName = select(itemName, source, property, false);
					case ITEM_COUNT -> itemCount = select(itemCount, source, property, primary);
					case ROW -> { }
				}
			}
		}
		@NotNull @Unmodifiable List<@NotNull PropertyRow> properties = mergeProperties(first, sources);
		// Hidden content still affects name color. Neutral counts, like neutral defaults, do not.
		boolean hasContent = itemName != null || (itemCount != null && itemCount.isContent())
			|| properties.stream().anyMatch(PropertyRow::isContent);
		@Nullable Target matchedTarget = null;
		@Nullable ItemSource drop = null;
		int start = 0;
		if (view != null && marker != null && view.matchesTarget(marker.target(), marker.target().dimensionId())) {
			matchedTarget = marker.target();
			if (view.isDroppedItem()) drop = ItemSource.dropped(view.getItemStack());
			hasContent |= !marker.sources().isEmpty();
			start = propertyRows(properties.size());
		}
		// Replacement affects only this frame's ordinary rows, never the name, count, color decision or live sources.
		boolean replace = egg != null && egg.replacesInfo();
		if (replace) {
			properties = List.of();
			start = 0;
		}
		@NotNull @Unmodifiable List<@NotNull TrackingRow> tracking = replace && matchedTarget != null
			? List.of() : trackingRows(marker, start);
		// Tracking paints later. Reserve exactly its allocated rows here, not the full limit or its overflow.
		@Nullable EasterEggRow extra = egg == null ? null : new EasterEggRow(egg,
			propertyRows(properties.size()) + (matchedTarget == null ? 0 : tracking.size()));
		return new Plan(properties, itemName, itemCount, hasContent, matchedTarget, drop, start, tracking, extra);
	}

	/** Sources arrive newest first. Only an explicit selection can displace a neutral fallback. */
	private static @Nullable PropertyRow select(@Nullable PropertyRow selected, @NotNull HudSource<@NotNull HudProperty> source,
		@NotNull HudProperty property, boolean allowNeutral) {
		if (selected != null && selected.property().explicit()) return selected;
		if (!property.explicit() && !allowNeutral) return selected;
		return new PropertyRow(source.sourceId(), source.markerArgb(), property);
	}

	private static @NotNull @Unmodifiable List<@NotNull PropertyRow> mergeProperties(@Nullable PropertyRow first,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources) {
		if (sources.isEmpty()) return List.of();
		@NotNull List<@NotNull PropertyRow> rows = new ArrayList<>();
		@NotNull Set<@NotNull PresentationPropertyRef> seen = new HashSet<>();
		// Reserve the single closest slot before a newer source can fill the hard bound.
		if (first != null) {
			rows.add(first);
			@Nullable PresentationPropertyRef ref = first.property().ref();
			if (ref != null) seen.add(ref);
		}
		for (@NotNull HudSource<@NotNull HudProperty> source : sources) {
			for (@NotNull HudProperty property : source.rows()) {
				if (property.placement() != HudProperty.Placement.ROW) continue;
				@Nullable PresentationPropertyRef ref = property.ref();
				if (ref != null && (!property.explicit() || !seen.add(ref))) continue;
				rows.add(new PropertyRow(source.sourceId(), source.markerArgb(), property));
				if (rows.size() == ClientConfigBounds.MAX_TARGET_INFO_LINES) return List.copyOf(rows);
			}
		}
		return List.copyOf(rows);
	}

	private @NotNull @Unmodifiable List<@NotNull TrackingRow> trackingRows(@Nullable MarkerLines marker, int first) {
		if (marker == null || marker.sources().isEmpty() || first == limit) return List.of();
		@NotNull List<@NotNull TrackingRow> rows = new ArrayList<>();
		for (@NotNull HudSource<@NotNull Line> source : marker.sources()) {
			for (@NotNull Line line : source.rows()) {
				rows.add(new TrackingRow(source.sourceId(), source.markerArgb(), line));
				if (first + rows.size() == limit) return List.copyOf(rows);
			}
		}
		return List.copyOf(rows);
	}

	/** Bounded candidates, before applying the viewer's line limit. */
	public @NotNull @Unmodifiable List<@NotNull PropertyRow> properties(@NotNull MarkerView view) {
		return byId.getOrDefault(view.getId(), NO_ROWS).properties();
	}

	public @Nullable PropertyRow itemCount(@NotNull MarkerView view) {
		return byId.getOrDefault(view.getId(), NO_ROWS).itemCount();
	}

	@Nullable EasterEggRow easterEgg(@NotNull MarkerView view) {
		return byId.getOrDefault(view.getId(), NO_ROWS).easterEgg();
	}

	boolean hasItemCount(@NotNull MarkerLines marker) {
		@NotNull Plan plan = byId.getOrDefault(marker.id(), NO_ROWS);
		return plan.itemCount() != null && marker.target().equals(plan.matchedTarget());
	}

	@NotNull ItemSource trackingItem(@NotNull MarkerLines marker) {
		@NotNull Plan plan = byId.getOrDefault(marker.id(), NO_ROWS);
		@Nullable ItemSource drop = plan.matchedDrop();
		return drop != null && marker.target().equals(plan.matchedTarget()) ? drop : ItemSource.inPlace(marker.hasItemIcon());
	}

	int propertyRows(int candidates) {
		return Math.min(limit, candidates);
	}

	/** A reentrant refresh or removal in either projection retires the shared allocation. */
	public boolean usesTracking(@NotNull @Unmodifiable List<@NotNull MarkerLines> current) {
		return tracking == current && views == MarkerOverlayState.INSTANCE.renderViews()
			&& capturedSources == MarkerOverlayState.INSTANCE.propertySources();
	}

	public int firstTrackingRow(@NotNull MarkerLines marker) {
		return byId.getOrDefault(marker.id(), NO_ROWS).firstTrackingRow();
	}

	public @NotNull @Unmodifiable List<@NotNull TrackingRow> trackingRows(@NotNull MarkerLines marker) {
		return byId.getOrDefault(marker.id(), NO_ROWS).trackingRows();
	}

	boolean hasTrackingRows() {
		return hasTrackingRows;
	}

	boolean hasContent(@NotNull MarkerView view) {
		return byId.getOrDefault(view.getId(), NO_ROWS).hasContent();
	}

	@NotNull LabelColor targetText(@NotNull MarkerView view, int markerArgb) {
		@NotNull Plan plan = byId.getOrDefault(view.getId(), NO_ROWS);
		@Nullable PropertyRow emphasis = plan.itemName();
		return emphasis == null ? RenderColorPolicy.targetText(markerArgb, plan.hasContent(), nameColor, preserveColoredNames)
			: propertyText(emphasis);
	}

	@NotNull LabelColor propertyText(@NotNull PropertyRow row) {
		return RenderColorPolicy.contentText(row.markerArgb(), contentColor && row.isContent(), false);
	}

	@NotNull LabelColor contentText(int markerArgb, boolean grey) {
		return RenderColorPolicy.contentText(markerArgb, contentColor, grey);
	}
}
