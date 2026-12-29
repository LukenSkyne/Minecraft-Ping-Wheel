package nx.pingwheel.common.marker;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.ResolvedTarget;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetMatchContext;
import nx.pingwheel.common.domain.TargetResolver;
import nx.pingwheel.common.domain.TargetType;
import nx.pingwheel.common.domain.TargetTypeCatalog;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.integration.externalblock.ExternalBlockServerProviderRegistry;
import nx.pingwheel.common.name.TargetNameJson;
import nx.pingwheel.common.presentation.PresentationBasic;
import nx.pingwheel.common.presentation.PresentationGrant;
import nx.pingwheel.common.presentation.PresentationPropertyIntent;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationPropertySelection;
import nx.pingwheel.common.presentation.PresentationValue;
import nx.pingwheel.common.presentation.TestContentGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class MarkerCreationEasterEggTest {
	private static final @NotNull String OVERWORLD = "minecraft:overworld";
	private static final @NotNull UUID OWNER = new UUID(0L, 100L);
	private static final @NotNull UUID RECIPIENT_A = new UUID(0L, 10L);
	private static final @NotNull UUID RECIPIENT_B = new UUID(0L, 20L);
	private static final @NotNull PingTypeCatalog PING_TYPES = PingTypeCatalog.builtIn();
	private static final @NotNull TargetTypeCatalog TARGET_TYPES = TargetTypeCatalog.builtIn();
	private static final @NotNull MarkerAnchor ANCHOR = new MarkerAnchor(1.0, 2.0, 3.0);
	private static final @NotNull TargetNameJson AUTHORITATIVE_NAME = new TargetNameJson("{\"text\":\"Target\"}");
	private static final @NotNull PresentationPropertyRef NAME_REF =
		PresentationPropertyRef.root(PresentationBasic.ID, PresentationBasic.NAME);

	@Test
	void ordinaryPropertyAndDedicatedCommitsEachRollOnceAndStoreTheSelectedScript() {
		@NotNull AtomicInteger draws = new AtomicInteger();
		@NotNull EasterEgg selected = EasterEgg.NEW_YEAR;
		@NotNull ServerMarkerStore store = new ServerMarkerStore(new MarkerIdSource(), () -> {
			draws.incrementAndGet();
			return selected;
		});
		@NotNull MarkerCreationService service = markerService(store, acceptingValidator(), blockEntityResolver());
		@NotNull Target target = blockTarget();

		@NotNull MarkerCreateOutcome ordinary = service.create(OWNER, target, "attention", 10L, 510L,
			List.of(OWNER, RECIPIENT_A, RECIPIENT_B));
		assertAcceptedWithScript(ordinary, selected);
		assertEquals(1, draws.get());

		@NotNull PresentationPropertyIntent intent = PresentationPropertyIntent.of(
			NAME_REF, new PresentationValue.Text("client claim"), "attention");
		@NotNull MarkerCreateOutcome property = service.create(null, OWNER, target, "attention", 20L, 520L,
			List.of(OWNER, RECIPIENT_A), List.of(intent), (committedTarget, targetTypeId, owner, audience, intents) ->
				MarkerCreationService.AdmissionResult.accepted(
					List.of(PresentationPropertySelection.of(NAME_REF, "attention")), Map.of()));
		assertAcceptedWithScript(property, selected);
		assertEquals(2, draws.get());

		@NotNull MarkerCreationService.DedicatedAdmission dedicatedAdmission =
			(committedTarget, targetKey, targetTypeId, owner, audience) ->
				MarkerCreationService.AdmissionResult.accepted(List.of(), Map.of());
		@NotNull MarkerCreateOutcome dedicated = service.createDedicated(null, OWNER, target, "attention", 30L, 530L,
			List.of(OWNER, RECIPIENT_A), dedicatedAdmission);
		assertAcceptedWithScript(dedicated, selected);
		assertEquals(3, draws.get());

		@NotNull @Unmodifiable List<@NotNull ServerMarker> stored = store.allMarkers();
		assertEquals(3, stored.size());
		for (@NotNull ServerMarker marker : stored) {
			assertEquals(selected, marker.easterEgg());
			assertEquals(marker.arrivalTick() + 500L, marker.expiresAtTick());
		}
	}

	@Test
	void rejectedCreatesNeverRollAndLeaveExistingMarkersUnchanged() {
		@NotNull AtomicInteger draws = new AtomicInteger();
		@NotNull EasterEgg selected = EasterEgg.NEW_YEAR_EARLY;
		@NotNull ServerMarkerStore store = new ServerMarkerStore(new MarkerIdSource(), () -> {
			draws.incrementAndGet();
			return selected;
		});
		@NotNull MarkerCreationService acceptedService = markerService(store, acceptingValidator(), blockEntityResolver());
		@NotNull Target target = blockTarget();
		@NotNull MarkerCreateOutcome accepted = acceptedService.create(OWNER, target, "attention", 10L, 510L,
			List.of(OWNER, RECIPIENT_A));
		assertAcceptedWithScript(accepted, selected);
		@NotNull ServerMarker committed = accepted.creation().orElseThrow().marker();
		assertEquals(1, draws.get());

		assertRejected(acceptedService.create(OWNER, target, "attention", 10L, 10L, List.of(OWNER, RECIPIENT_A)),
			MarkerRejectReason.INVALID_REQUEST);
		assertEquals(1, draws.get(), "invalid arguments must not roll");

		@NotNull MarkerCreationService validatorRejecting = markerService(store,
			(requester, requested) -> AuthoritativeTargetValidation.rejected(MarkerRejectReason.TARGET_GONE),
			blockEntityResolver());
		assertRejected(validatorRejecting.create(OWNER, target, "attention", 10L, 510L,
			List.of(OWNER, RECIPIENT_A)), MarkerRejectReason.TARGET_GONE);
		assertEquals(1, draws.get(), "replaced block validation rejection must not roll");

		assertRejected(acceptedService.create(OWNER, target, "unknown_ping_type", 10L, 510L,
			List.of(OWNER, RECIPIENT_A)), MarkerRejectReason.INVALID_PING_TYPE);
		assertEquals(1, draws.get(), "ping type rejection must not roll");

		@NotNull PresentationPropertyIntent intent = PresentationPropertyIntent.of(
			NAME_REF, new PresentationValue.Text("client claim"), "attention");
		assertRejected(acceptedService.create(null, OWNER, target, "attention", 10L, 510L,
			List.of(OWNER, RECIPIENT_A), List.of(intent),
			(committedTarget, targetTypeId, owner, audience, intents) ->
				MarkerCreationService.AdmissionResult.rejected(MarkerRejectReason.INVALID_REQUEST)),
			MarkerRejectReason.INVALID_REQUEST);
		assertEquals(1, draws.get(), "property admission rejection must not roll");

		assertRejected(acceptedService.createDedicated(null, OWNER, target, "attention", 10L, 510L,
			List.of(OWNER, RECIPIENT_A), (committedTarget, targetKey, targetTypeId, owner, audience) ->
				MarkerCreationService.AdmissionResult.rejected(MarkerRejectReason.INVALID_REQUEST)),
			MarkerRejectReason.INVALID_REQUEST);
		assertEquals(1, draws.get(), "dedicated admission rejection must not roll");

		@NotNull MarkerCreationService.DedicatedAdmission finishingRejection =
			new MarkerCreationService.DedicatedAdmission() {
				@Override
				public @NotNull MarkerCreationService.AdmissionResult admit(
					@NotNull Target committedTarget, @NotNull TargetKey targetKey, @NotNull String targetTypeId,
					@NotNull UUID owner, @NotNull @Unmodifiable List<@NotNull UUID> recipients) {
					return MarkerCreationService.AdmissionResult.accepted(List.of(), Map.of());
				}

				@Override
				public @Nullable MarkerRejectReason finishAuthorization(@NotNull PingAuthorization authorization) {
					return MarkerRejectReason.INVALID_REQUEST;
				}
			};
		assertRejected(acceptedService.createDedicated(null, OWNER, target, "attention", 10L, 510L,
			List.of(OWNER, RECIPIENT_A), finishingRejection), MarkerRejectReason.INVALID_REQUEST);
		assertEquals(1, draws.get(), "dedicated authorization rejection must not roll");

		assertEquals(1, store.size());
		@NotNull ServerMarker retained = store.find(committed.id()).orElseThrow();
		assertEquals(committed, retained);
	}

	private static @NotNull MarkerCreationService markerService(@NotNull ServerMarkerStore store,
		@NotNull AuthoritativeTargetValidator validator, @NotNull TargetResolver resolver) {
		return new MarkerCreationService(store, resolver, PING_TYPES, validator, MarkerCreationLogger.noop(),
			new ExternalBlockServerProviderRegistry(), null, TargetGroupingResolver.exact(),
			(target, targetTypeId, owner, audience) -> {
				@NotNull Map<@NotNull UUID, @NotNull PresentationGrant> grants = new LinkedHashMap<>();
				for (@NotNull UUID recipient : audience) grants.put(recipient, TestContentGrants.basicAll());
				return new PingAuthorization(grants);
			});
	}

	private static @NotNull AuthoritativeTargetValidator acceptingValidator() {
		return (requester, target) -> AuthoritativeTargetValidation.accepted(
			new ValidatedMarkerTarget(target, TargetMatchContext.blockEntityBlock(true), ANCHOR, AUTHORITATIVE_NAME));
	}

	private static @NotNull TargetResolver blockEntityResolver() {
		@NotNull TargetType entityBlock = TARGET_TYPES.findById("entity_block").orElseThrow();
		return (target, context) -> new ResolvedTarget(target, entityBlock);
	}

	private static @NotNull Target blockTarget() {
		return new Target.BlockTarget(OVERWORLD, 1, 64, 3, "minecraft:chest");
	}

	private static void assertAcceptedWithScript(@NotNull MarkerCreateOutcome outcome, @NotNull EasterEgg expected) {
		assertTrue(outcome.isAccepted());
		assertEquals(expected, outcome.creation().orElseThrow().marker().easterEgg());
	}

	private static void assertRejected(@NotNull MarkerCreateOutcome outcome, @NotNull MarkerRejectReason expected) {
		assertFalse(outcome.isAccepted());
		assertEquals(Optional.of(expected), outcome.rejectReason());
		assertTrue(outcome.creation().isEmpty());
	}
}
