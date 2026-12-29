package nx.pingwheel.common.marker;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import nx.pingwheel.common.domain.PingType;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetType;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.easteregg.EasterEgg;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class ServerMarkerEasterEggTest {
	private static final @NotNull String OVERWORLD = "minecraft:overworld";
	private static final @NotNull UUID OWNER = new UUID(0L, 100L);
	private static final @NotNull UUID RECIPIENT_A = new UUID(0L, 10L);
	private static final @NotNull UUID RECIPIENT_B = new UUID(0L, 20L);
	private static final @NotNull PingTypeCatalog PING_TYPES = PingTypeCatalog.builtIn();
	private static final @NotNull TargetTypeCatalog TARGET_TYPES = TargetTypeCatalog.builtIn();

	@Test
	void committedCreateRollsOnceAndSharesTheFrozenScriptAcrossRecipients() {
		@NotNull AtomicInteger draws = new AtomicInteger();
		@NotNull ServerMarkerStore store = storeReturning(draws, EasterEgg.RICKROLL);
		@NotNull MarkerCreation creation = create(store, entityTarget(UUID.randomUUID()), "entity", 40L, 600L,
			List.of(RECIPIENT_A, RECIPIENT_B));

		assertEquals(1, draws.get());
		@NotNull ServerMarker marker = creation.marker();
		assertEquals(EasterEgg.RICKROLL, marker.easterEgg());
		assertEquals(40L, marker.arrivalTick());
		assertEquals(600L, marker.expiresAtTick(), "a longer configured lifetime is not shortened");
		assertEquals(2, creation.winnerChanges().size());
		@NotNull MarkerSnapshot stored = MarkerSnapshot.from(store.find(marker.id()).orElseThrow());
		assertEquals(EasterEgg.RICKROLL, stored.easterEgg());

		for (@NotNull UUID recipient : List.of(RECIPIENT_A, RECIPIENT_B)) {
			@NotNull ServerMarker visible = store.winnersFor(recipient, 100L).getFirst();
			assertEquals(marker.id(), visible.id());
			@NotNull MarkerSnapshot projected = MarkerSnapshot.from(visible);
			assertEquals(EasterEgg.RICKROLL, projected.easterEgg());
			assertEquals(stored.arrivalTick(), projected.arrivalTick());
			assertEquals(stored.expiresAtTick(), projected.expiresAtTick());
		}
		assertEquals(1, draws.get(), "recipient projection and resending must not consume another roll");
	}

	@ParameterizedTest
	@CsvSource({"NEW_YEAR_EARLY, 200", "NEW_YEAR, 200", "NEW_YEAR_LATE, 200", "UNDEFINED, 200", "RICKROLL, 160"})
	void shortMarkerExpiresAtTheSelectedScriptsTickDeadline(@NotNull EasterEgg script, long minimumTicks) {
		@NotNull AtomicInteger draws = new AtomicInteger();
		@NotNull ServerMarkerStore store = storeReturning(draws, script);
		@NotNull MarkerCreation extended = create(store, entityTarget(UUID.randomUUID()), "entity", 100L, 150L,
			List.of(RECIPIENT_A));
		long deadline = 100L + minimumTicks;
		assertEquals(script, extended.marker().easterEgg());
		assertEquals(deadline, extended.marker().expiresAtTick());
		assertTrue(store.expire(deadline - 1).removals().isEmpty());
		@NotNull MarkerBatchRemoval expired = store.expire(deadline);
		assertEquals(1, expired.removals().size());
		assertEquals(MarkerRemovalReason.EXPIRED, expired.removals().getFirst().reason());
		assertEquals(1, draws.get());
	}

	@Test
	void extensionPreservesLongerAndMissLifetimesAndSaturatesOnOverflow() {
		@NotNull AtomicInteger longerDraws = new AtomicInteger();
		@NotNull ServerMarkerStore longer = storeReturning(longerDraws, EasterEgg.UNDEFINED);
		@NotNull MarkerCreation keptLonger = create(longer, entityTarget(UUID.randomUUID()), "entity", 100L, 1000L,
			List.of(RECIPIENT_A));
		assertEquals(EasterEgg.UNDEFINED, keptLonger.marker().easterEgg());
		assertEquals(1000L, keptLonger.marker().expiresAtTick());
		assertEquals(1, longerDraws.get());

		@NotNull AtomicInteger missDraws = new AtomicInteger();
		@NotNull ServerMarkerStore miss = storeReturning(missDraws, EasterEgg.NONE);
		@NotNull MarkerCreation unchanged = create(miss, entityTarget(UUID.randomUUID()), "entity", 100L, 150L,
			List.of(RECIPIENT_A));
		assertEquals(EasterEgg.NONE, unchanged.marker().easterEgg());
		assertEquals(150L, unchanged.marker().expiresAtTick());
		assertEquals(1, missDraws.get());

		@NotNull AtomicInteger maxDraws = new AtomicInteger();
		@NotNull ServerMarkerStore saturatedStore = storeReturning(maxDraws, EasterEgg.NEW_YEAR);
		@NotNull MarkerCreation saturated = create(saturatedStore, entityTarget(UUID.randomUUID()), "entity",
			Long.MAX_VALUE - 100L, Long.MAX_VALUE - 50L, List.of(RECIPIENT_A));
		assertEquals(EasterEgg.NEW_YEAR, saturated.marker().easterEgg());
		assertEquals(Long.MAX_VALUE, saturated.marker().expiresAtTick());
	}

	@Test
	void refreshAudienceShrinkAndLateBaselinePreserveTheFrozenScriptWithoutAnotherRoll() {
		@NotNull AtomicInteger draws = new AtomicInteger();
		@NotNull EasterEgg selected = EasterEgg.NEW_YEAR_EARLY;
		@NotNull ServerMarkerStore store = storeReturning(draws, selected);
		@NotNull Target.ExternalBlockTarget before = Target.ExternalBlockTarget.committed(OVERWORLD, "provider:test",
			"tracking-id", "minecraft:chest", "locator-a", true);
		@NotNull Target.ExternalBlockTarget after = Target.ExternalBlockTarget.committed(OVERWORLD, "provider:test",
			"tracking-id", "minecraft:chest", "locator-b", true);
		@NotNull MarkerCreation created = create(store, before, "entity_block", 100L, 150L,
			List.of(RECIPIENT_A, RECIPIENT_B));
		@NotNull ServerMarker initial = created.marker();
		assertEquals(selected, initial.easterEgg());
		assertEquals(300L, initial.expiresAtTick());

		@NotNull ServerMarker refreshed = store.updateExternalTarget(
			initial.id(), after, new MarkerAnchor(1.0, 0.0, 0.0)).orElseThrow();
		assertEquals(1, draws.get());
		assertEquals(selected, refreshed.easterEgg());
		assertEquals(initial.arrivalTick(), refreshed.arrivalTick());
		assertEquals(initial.expiresAtTick(), refreshed.expiresAtTick());

		@NotNull ServerMarkerStore.MarkerPage baseline = store.pageAfter(-1L, store.highWaterId(), 10);
		@NotNull @Unmodifiable List<@NotNull ServerMarker> baselineMarkers = baseline.markers();
		assertEquals(1, baselineMarkers.size());
		@NotNull ServerMarker baselineMarker = baselineMarkers.getFirst();
		assertEquals(initial.id(), baselineMarker.id());
		assertEquals(selected, baselineMarker.easterEgg());
		assertEquals(initial.expiresAtTick(), baselineMarker.expiresAtTick());
		assertEquals(1, draws.get(), "a late-ready canonical baseline replay does not reroll");

		@NotNull @Unmodifiable List<@NotNull ServerMarker> dropped = store.forgetRecipient(RECIPIENT_A);
		assertTrue(dropped.isEmpty());
		@NotNull ServerMarker retained = store.find(initial.id()).orElseThrow();
		assertEquals(List.of(RECIPIENT_B), retained.recipients());
		@NotNull MarkerSnapshot resent = MarkerSnapshot.from(retained);
		assertEquals(selected, resent.easterEgg());
		assertEquals(initial.expiresAtTick(), resent.expiresAtTick());
		assertEquals(1, draws.get(), "audience shrink must not consume another roll");

		assertTrue(store.winnersFor(RECIPIENT_A, 200L).isEmpty());
		assertEquals(initial.id(), store.winnersFor(RECIPIENT_B, 200L).getFirst().id());
	}

	@Test
	void rejectedCreateConsumesNoRollAndActiveCancelStillRemovesTheHitMarker() {
		@NotNull AtomicInteger draws = new AtomicInteger();
		@NotNull ServerMarkerStore store = storeReturning(draws, EasterEgg.NEW_YEAR);
		@NotNull MarkerCreation created = create(store, entityTarget(UUID.randomUUID()), "entity", 100L, 150L,
			List.of(RECIPIENT_A));
		assertEquals(1, draws.get());

		assertThrows(IllegalArgumentException.class, () -> create(store, entityTarget(UUID.randomUUID()), "entity",
			100L, 100L, List.of(RECIPIENT_A)));
		assertEquals(1, draws.get(), "a rejected store create must not consume a roll");
		assertEquals(1, store.size());
		assertEquals(created.marker(), store.find(created.marker().id()).orElseThrow());

		@NotNull MarkerRemovalResult cancelled = store.removeOwned(OWNER, created.marker().id());
		assertEquals(MarkerRemovalResult.Status.REMOVED, cancelled.status());
		assertEquals(MarkerRemovalReason.CANCELLED, cancelled.removal().orElseThrow().reason());
		assertEquals(EasterEgg.NEW_YEAR, cancelled.removal().orElseThrow().marker().easterEgg());
		assertEquals(0, store.size());
		assertEquals(1, cancelled.winnerChanges().size());
		assertEquals(1, draws.get(), "cancellation must not consume another roll");
	}

	private static @NotNull ServerMarkerStore storeReturning(@NotNull AtomicInteger draws, @NotNull EasterEgg result) {
		return new ServerMarkerStore(new MarkerIdSource(), () -> {
			draws.incrementAndGet();
			return result;
		});
	}

	private static @NotNull MarkerCreation create(@NotNull ServerMarkerStore store, @NotNull Target target,
		@NotNull String targetTypeId, long arrival, long expires, @NotNull List<@NotNull UUID> recipients) {
		@NotNull TargetType type = TARGET_TYPES.findById(targetTypeId).orElseThrow();
		@NotNull PingType pingType = PING_TYPES.findById("attention").orElseThrow();
		return store.create(OWNER, target, type, pingType, new MarkerAnchor(0.0, 0.0, 0.0), arrival, expires,
			recipients);
	}

	private static @NotNull Target entityTarget(@NotNull UUID id) {
		return new Target.EntityTarget(OVERWORLD, id);
	}
}
