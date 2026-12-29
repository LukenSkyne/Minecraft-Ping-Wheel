package nx.pingwheel.common.client.marker;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import nx.pingwheel.common.client.marker.ClientMarkerStore.HudGroup;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.easteregg.EasterEgg.Frame;
import nx.pingwheel.common.interaction.cancel.WorldVector;
import nx.pingwheel.common.interaction.state.InteractionTimeSource;
import nx.pingwheel.common.name.ClientTargetNameDecoder;
import nx.pingwheel.common.name.ClientTargetNameStore;
import nx.pingwheel.common.name.TargetNameComposer;
import nx.pingwheel.common.name.TargetNameJson;
import nx.pingwheel.common.presentation.client.ClientPresentation;
import nx.pingwheel.common.presentation.client.HudProperty;
import nx.pingwheel.common.presentation.client.PresentationView;
import nx.pingwheel.common.render.WorldRenderContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static nx.pingwheel.common.CommonClient.Game;

/**
 * Main-thread-confined cache of per-marker {@link MarkerView}s backing the
 * world overlay renderers.
 *
 * <p>Every world render frame {@link #prepare} synchronizes the cached views
 * with the authoritative {@link ClientMarkerStore} and the authoritative
 * {@link ClientTargetNameStore}:
 * <ul>
 *   <li>a view is created for every newly seen {@link MarkerId};</li>
 *   <li>an existing view's payload is replaced in place when the same id is
 *       re-applied, so view instances survive across frames;</li>
 *   <li>views whose marker disappeared from the store are removed;</li>
 *   <li>every view's displayed target name is kept in step with the name
 *       store by marker id: the name JSON is decoded with the current level's
 *       registry access and applied without rebuilding the view, falling back
 *       to the unknown name when the store has no entry or the payload is
 *       malformed. The per-id {@code appliedNames} cache owns the
 *       reset/update decision: a name is only re-decoded when the stored
 *       payload for that id actually changed — the every-frame sync is a
 *       compare, never a forced re-decode — and replacing a view's payload
 *       in place never resets its displayed name;</li>
 *   <li>only views whose target dimension is the current dimension are
 *       updated (the renderers skip other dimensions anyway);</li>
 *   <li>the exposed render list carries at most one view per canonical target
 *       key — the store's HUD selection, which prefers the exposed
 *       authoritative winner and otherwise the latest same-target fallback —
 *       and is immutable and sorted by descending distance, exactly like the
 *       legacy ping repository. Non-selected views stay cached for name and
 *       presentation-position continuity. Their own property candidates can
 *       accompany the selected view without changing its projection.</li>
 * </ul>
 *
 * <p>Calling {@link #prepare} with a missing world or a {@code null} store or
 * name store (for example after leaving the server) clears every cached view.
 * Preparation errors invalidate only the affected frame or view, not the
 * underlying records or the last trusted entity points.
 *
 * <p>Thread safety: main-thread-confined, same as the {@link ClientMarkerStore}
 * it mirrors. Concurrent access is unsupported.
 */
public final class MarkerOverlayState {

	public static final MarkerOverlayState INSTANCE = new MarkerOverlayState();

	private final Map<MarkerId, MarkerView> views = new LinkedHashMap<>();
	private final Map<MarkerId, TargetNameJson> appliedNames = new LinkedHashMap<>();
	private @NotNull @Unmodifiable List<@NotNull MarkerView> renderViews = List.of();
	private @NotNull @Unmodifiable Map<@NotNull MarkerId,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> propertySources = Map.of();
	private boolean frameReady;

	private MarkerOverlayState() {}

	/**
	 * Synchronizes the cached views with {@code store} and their displayed
	 * names with {@code nameStore}, then recomputes the current-dimension
	 * views for this render frame.
	 *
	 * <p>With a {@code null} store, name store, or context — or without a live
	 * level — the state is cleared instead.
	 */
	public void prepare(
		@Nullable WorldRenderContext ctx,
		@Nullable ClientMarkerStore store,
		@Nullable ClientTargetNameStore nameStore
	) {
		prepare(ctx, store, nameStore, null);
	}

	public void prepare(
		@Nullable WorldRenderContext ctx,
		@Nullable ClientMarkerStore store,
		@Nullable ClientTargetNameStore nameStore,
		@Nullable ClientPresentation presentation
	) {
		prepare(ctx, store, nameStore, presentation, () -> {});
	}

	/** Standalone preparation for stores that use the system clock at receipt. */
	public @NotNull @Unmodifiable List<@NotNull HudGroup> prepare(@Nullable WorldRenderContext ctx,
		@Nullable ClientMarkerStore store, @Nullable ClientTargetNameStore nameStore,
		@Nullable ClientPresentation presentation, @NotNull Runnable refreshNames) {
		return prepare(ctx, store, nameStore, presentation, refreshNames, InteractionTimeSource.system());
	}

	/** Returns the same groups for inventory preparation, or none if the whole frame failed. */
	public @NotNull @Unmodifiable List<@NotNull HudGroup> prepare(@Nullable WorldRenderContext ctx,
		@Nullable ClientMarkerStore store, @Nullable ClientTargetNameStore nameStore,
		@Nullable ClientPresentation presentation, @NotNull Runnable refreshNames, @NotNull InteractionTimeSource clock) {
		invalidateFrame();
		try {
			refreshNames.run();
			@Nullable Minecraft game = Game;
			if (ctx == null || store == null || nameStore == null || game == null || game.level == null) {
				clear();
				return List.of();
			}
			return prepareViews(store, nameStore, game.level.registryAccess(), game.level.dimension().location().toString(), clock,
				(@NotNull MarkerId id, @NotNull MarkerView view) -> {
					@NotNull PresentationView projection = presentation == null ? PresentationView.empty() : presentation.view(id);
					view.replacePresentation(projection);
					view.replacePresentationLabels(presentation == null ? List.of() : presentation.hudProperties(projection));
					view.update(ctx);
				});
		} catch (@NotNull RuntimeException | LinkageError | AssertionError failure) {
			invalidateFrame();
			MarkerDisplayFailure.FRAME.report(failure, () -> "cachedViews=" + views.size());
			return List.of();
		}
	}

	@NotNull @Unmodifiable List<@NotNull HudGroup> prepareViews(@NotNull ClientMarkerStore store,
		@NotNull ClientTargetNameStore nameStore, @NotNull RegistryAccess registryAccess,
		@NotNull String currentDimension, @NotNull BiConsumer<@NotNull MarkerId, @NotNull MarkerView> update) {
		return prepareViews(store, nameStore, registryAccess, currentDimension, InteractionTimeSource.system(), update);
	}

	@NotNull @Unmodifiable List<@NotNull HudGroup> prepareViews(@NotNull ClientMarkerStore store,
		@NotNull ClientTargetNameStore nameStore, @NotNull RegistryAccess registryAccess,
		@NotNull String currentDimension, @NotNull InteractionTimeSource clock,
		@NotNull BiConsumer<@NotNull MarkerId, @NotNull MarkerView> update) {
		invalidateFrame();
		// The store retains hidden synchronized records and stale records for
		// packet/lifecycle handling. Only records inside their independent
		// display lifetime belong in the visual cache.
		@NotNull @Unmodifiable List<@NotNull ClientMarker> markers = store.renderMarkers();
		@NotNull @Unmodifiable List<@NotNull HudGroup> groups = store.hudGroups(markers);
		@NotNull SyncPlan plan = syncPlan(views.keySet(), markers);

		for (@NotNull MarkerId id : plan.toRemove()) {
			views.remove(id);
			appliedNames.remove(id);
		}

		@NotNull Set<@NotNull MarkerId> failedCreations = new HashSet<>();
		for (@NotNull ClientMarker marker : markers) {
			@NotNull MarkerId id = marker.id();
			if (!plan.toAdd().contains(id)) continue;
			try {
				views.put(id, new MarkerView(marker));
			} catch (@NotNull RuntimeException | LinkageError | AssertionError failure) {
				failedCreations.add(id);
				MarkerDisplayFailure.VIEW.report(failure, () -> "marker=" + id.value() + " stage=create");
			}
		}

		// The HUD draws at most one view per canonical target. Every view
		// stays cached so names and presentation positions survive a selection
		// change; only the store's selection is exported for this frame.
		@NotNull Map<@NotNull MarkerId, @NotNull HudGroup> byPrimary = HashMap.newHashMap(groups.size());
		for (@NotNull HudGroup group : groups) {
			byPrimary.put(group.primary().id(), group);
		}

		@NotNull List<@NotNull MarkerView> sorted = new ArrayList<>(groups.size());
		@NotNull Map<@NotNull MarkerId, @NotNull HudSource<@NotNull HudProperty>> prepared = new HashMap<>();
		boolean sampledTime = false;
		long nowMillis = 0;

		// A provider can synchronously forget a marker during an update. Walk
		// the frozen projection, not the live cache, and skip retired views.
		for (@NotNull ClientMarker marker : markers) {
			@NotNull MarkerId id = marker.id();
			@Nullable MarkerView view = views.get(id);
			if (view == null) continue;
			try {
				if (plan.toReplace().contains(id)) view.replacePayload(marker);
				syncName(id, view, registryAccess, nameStore);
				if (view.getDimension().equals(currentDimension)) {
					update.accept(id, view);
					@Nullable Frame egg = null;
					if (marker.easterEgg() != EasterEgg.NONE) {
						// All sources in this frame share one instant, independent of the visual lifetime's tick clock.
						if (!sampledTime) {
							nowMillis = clock.nowMillis();
							sampledTime = true;
						}
						egg = marker.easterEgg().frameAt(nowMillis - marker.easterEggStartedAtMillis());
					}
					@NotNull @Unmodifiable List<@NotNull HudProperty> rows = view.getPresentationLabels();
					if (egg != null || !rows.isEmpty()) prepared.put(id, new HudSource<>(id, view.getPingColor(), rows, egg));
				}
				if (byPrimary.containsKey(id)) sorted.add(view);
			} catch (@NotNull RuntimeException | LinkageError | AssertionError failure) {
				view.discardFrame();
				MarkerDisplayFailure.VIEW.report(failure, view::diagnosticContext);
			}
		}

		// All views were installed before callbacks began. Only a removal or
		// failed creation can leave a gap; inventory may still use the latter.
		if (views.size() != markers.size()) {
			sorted.removeIf((@NotNull MarkerView view) -> views.get(view.getId()) != view);
			prepared.keySet().retainAll(views.keySet());
			groups = survivingGroups(groups, (@NotNull ClientMarker marker) -> views.containsKey(marker.id())
				|| (failedCreations.contains(marker.id()) && store.marker(marker.id()).orElse(null) == marker));
		}
		sorted.sort((left, right) -> Double.compare(right.getDistance(), left.getDistance()));

		// A failed primary has no ordinary HUD body. It must neither reserve
		// property slots nor promote a sibling, even if that sibling updated.
		@NotNull Map<@NotNull MarkerId,
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> index = new HashMap<>();
		if (!prepared.isEmpty()) {
			@NotNull List<@NotNull HudSource<@NotNull HudProperty>> sources = new ArrayList<>();
			for (@NotNull MarkerView primary : sorted) {
				@NotNull HudGroup group = Objects.requireNonNull(byPrimary.get(primary.getId()));
				sources.clear();
				for (@NotNull ClientMarker marker : group.sources()) {
					@Nullable HudSource<@NotNull HudProperty> source = prepared.get(marker.id());
					if (source != null) sources.add(source);
				}
				if (!sources.isEmpty()) index.put(primary.getId(), List.copyOf(sources));
			}
		}
		propertySources = Map.copyOf(index);
		renderViews = List.copyOf(sorted);
		frameReady = true;
		return groups;
	}

	/** Keep the original primary or omit the group; selection runs only once per frame. */
	private static @NotNull @Unmodifiable List<@NotNull HudGroup> survivingGroups(
		@NotNull @Unmodifiable List<@NotNull HudGroup> groups, @NotNull Predicate<@NotNull ClientMarker> live) {
		@NotNull List<@NotNull HudGroup> retained = new ArrayList<>(groups.size());
		for (@NotNull HudGroup group : groups) {
			if (!live.test(group.primary())) continue;
			retained.add(group.sources().stream().allMatch(live) ? group
				: new HudGroup(group.primary(), group.sources().stream().filter(live).toList()));
		}
		return List.copyOf(retained);
	}

	/**
	 * Keeps every cached view's displayed target name in step with the name
	 * store. The per-id {@code appliedNames} cache owns the reset/update
	 * decision: the name JSON for a marker id is decoded (with the current
	 * level's registry access) and applied only when the stored payload for
	 * that id changed since the last sync, so running every frame merely
	 * compares and never forces a re-decode; a missing store entry or a
	 * malformed payload yields the unknown fallback. A payload replacement
	 * ({@link MarkerView#replacePayload}) never resets a name — this cache is
	 * the single authority for it. Views whose marker disappeared are
	 * forgotten, mirroring the marker-id-driven removal.
	 */
	private void syncName(MarkerId id, MarkerView view, RegistryAccess registryAccess, ClientTargetNameStore nameStore) {
		@Nullable TargetNameJson current = nameStore.find(id).orElse(null);
		if (Objects.equals(current, appliedNames.get(id))) return;
		view.replaceTargetName(current != null ? ClientTargetNameDecoder.decode(id, current, registryAccess)
			: TargetNameComposer.unknown());
		// A failed decode/application must be retried rather than marked as applied.
		if (current == null) appliedNames.remove(id);
		else appliedNames.put(id, current);
	}

	/**
	 * The immutable render list for this frame, sorted by descending distance.
	 */
	public @NotNull @Unmodifiable List<@NotNull MarkerView> renderViews() {
		return renderViews;
	}

	/** Sources with property candidates or an active Easter egg, newest first, independent of which marker won. */
	public @NotNull @Unmodifiable Map<@NotNull MarkerId,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> propertySources() {
		return propertySources;
	}

	/**
	 * Looks up the position presented by a marker view, if the cached payload is
	 * still the expected target in the expected dimension and the view has been
	 * rendered at least once.
	 *
	 * <p>This is main-thread-confined like {@link #prepare}. The target guard is
	 * intentional: a view is retained by marker id, so a same-id payload
	 * replacement must never expose the old entity's frozen position to
	 * cancellation.
	 */
	public Optional<WorldVector> lookupPresentationPosition(
		MarkerId markerId,
		Target expectedTarget,
		String expectedDimension
	) {
		@Nullable MarkerView view = views.get(Objects.requireNonNull(markerId, "markerId"));
		Objects.requireNonNull(expectedTarget, "expectedTarget");
		Objects.requireNonNull(expectedDimension, "expectedDimension");
		if (view == null || !view.matchesTarget(expectedTarget, expectedDimension)) return Optional.empty();
		return view.lastPosition().map(point -> new WorldVector(point.x, point.y, point.z));
	}

	/** Detached placement inputs from the same completed view. */
	@NotNullByDefault
	public record MarkerPresentation(@NotNull WorldVector position, boolean hasItemIcon) {}

	public Optional<MarkerPresentation> lookupPresentation(MarkerId markerId, Target expectedTarget, String expectedDimension) {
		Objects.requireNonNull(markerId, "markerId");
		Objects.requireNonNull(expectedTarget, "expectedTarget");
		Objects.requireNonNull(expectedDimension, "expectedDimension");

		@Nullable MarkerView view = views.get(markerId);

		if (!frameReady || view == null) {
			return Optional.empty();
		}

		return matchingPresentationPosition(view, expectedTarget, expectedDimension);
	}

	/**
	 * Applies the payload/dimension guard before exposing a cached view position.
	 * Kept package-private so the identity rule can be tested without a live
	 * client render context.
	 */
	static @NotNull Optional<@NotNull MarkerPresentation> matchingPresentationPosition(
		@NotNull MarkerView view,
		@NotNull Target expectedTarget,
		@NotNull String expectedDimension
	) {
		Objects.requireNonNull(view, "view");
		Objects.requireNonNull(expectedTarget, "expectedTarget");
		Objects.requireNonNull(expectedDimension, "expectedDimension");

		if (!view.matchesTarget(expectedTarget, expectedDimension)) {
			return Optional.empty();
		}

		return view.presentationPosition().map(position -> new MarkerPresentation(
			new WorldVector(position.x, position.y, position.z), view.getItemStack() != null));
	}

	private void invalidateFrame() {
		frameReady = false;
		renderViews = List.of();
		propertySources = Map.of();
	}

	/** Drops every cached view and both snapshots. */
	public void clear() {
		invalidateFrame();
		views.clear();
		appliedNames.clear();
	}

	/**
	 * Drops only this id, including its cached name and presentation point.
	 * A null id is a silent no-op, preserving the established public contract.
	 */
	public void forgetMarker(@Nullable MarkerId id) {
		if (id != null) forgetMarkers(List.of(id));
	}

	/**
	 * Retires a removed primary's entire group until the next preparation. For
	 * surviving primaries only the removed sources disappear. Publish each
	 * changed snapshot once, after consuming the whole batch.
	 */
	public void forgetMarkers(@NotNull Collection<@NotNull MarkerId> ids) {
		Objects.requireNonNull(ids, "ids");
		if (ids.isEmpty()) return;

		@NotNull Set<@NotNull MarkerId> removed = new HashSet<>();
		for (@NotNull MarkerId id : ids) {
			if (views.remove(id) != null) removed.add(id);
			appliedNames.remove(id);
		}
		if (removed.isEmpty()) return;

		if (renderViews.stream().anyMatch(view -> removed.contains(view.getId()))) {
			renderViews = renderViews.stream().filter(view -> !removed.contains(view.getId())).toList();
		}

		@Nullable Map<@NotNull MarkerId,
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>>> changed = null;
		for (@NotNull MarkerId primary : propertySources.keySet()) {
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> sources =
				Objects.requireNonNull(propertySources.get(primary));
			boolean retireGroup = removed.contains(primary);
			if (!retireGroup && sources.stream().noneMatch(source -> removed.contains(source.sourceId()))) continue;
			if (changed == null) changed = new HashMap<>(propertySources);
			@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull HudProperty>> retained = retireGroup ? List.of()
				: sources.stream().filter(source -> !removed.contains(source.sourceId())).toList();
			if (retained.isEmpty()) changed.remove(primary);
			else changed.put(primary, retained);
		}
		if (changed != null) propertySources = Map.copyOf(changed);
	}

	/**
	 * Computes the pure id-level synchronization plan between the cached view
	 * ids and the markers currently present in the store:
	 * <ul>
	 *   <li>{@code toAdd}: marker ids not yet cached;</li>
	 *   <li>{@code toReplace}: marker ids already cached whose payload must be
	 *       refreshed;</li>
	 *   <li>{@code toRemove}: cached ids whose marker no longer exists.</li>
	 * </ul>
	 *
	 * <p>Pure JDK logic with no Minecraft or config access, so it is unit
	 * tested directly.
	 */
	static SyncPlan syncPlan(Collection<MarkerId> knownIds, Collection<ClientMarker> markers) {
		Objects.requireNonNull(knownIds, "knownIds");
		Objects.requireNonNull(markers, "markers");

		Set<MarkerId> toAdd = new HashSet<>();
		Set<MarkerId> toReplace = new HashSet<>();
		Set<MarkerId> markerIds = new HashSet<>();

		for (ClientMarker marker : markers) {
			markerIds.add(marker.id());

			if (knownIds.contains(marker.id())) {
				toReplace.add(marker.id());
			} else {
				toAdd.add(marker.id());
			}
		}

		Set<MarkerId> toRemove = new HashSet<>(knownIds);
		toRemove.removeAll(markerIds);

		return new SyncPlan(toAdd, toReplace, toRemove);
	}

	/**
	 * The id-level changes required to sync cached views with the store.
	 */
	public record SyncPlan(Set<MarkerId> toAdd, Set<MarkerId> toReplace, Set<MarkerId> toRemove) {}
}
