package nx.pingwheel.common.screen;

import nx.pingwheel.common.config.ChannelMode;
import nx.pingwheel.common.config.EasterEggFrequency;
import nx.pingwheel.common.config.InventoryConfigValues;
import nx.pingwheel.common.config.ServerConfigSnapshot;
import nx.pingwheel.common.config.ServerConfigUpdate;
import nx.pingwheel.common.diagnostics.LoggingProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotNullByDefault
class ServerSettingsEasterEggTest {
	private static @NotNull ServerSettingsModel loaded(boolean editable, @NotNull EasterEggFrequency frequency) {
		@NotNull ServerSettingsModel model = new ServerSettingsModel(editable);
		long request = model.beginExpansion();
		assertTrue(model.applySnapshot(request, snapshot(editable, frequency)));
		return model;
	}

	private static @NotNull ServerConfigSnapshot snapshot(boolean editable, @NotNull EasterEggFrequency frequency) {
		return new ServerConfigSnapshot(editable, ChannelMode.AUTO, true, 1000, 5, 23,
			InventoryConfigValues.defaults(), true, LoggingProfile.DEEP, false, false, frequency);
	}

	@Test
	void frequencyDraftTracksItsHighBitAndPlansOnlySelectedField() {
		@NotNull ServerSettingsModel model = loaded(true, EasterEggFrequency.OFF);
		assertEquals(EasterEggFrequency.OFF, model.easterEggFrequency());
		assertFalse(model.dirty());

		model.setEasterEggFrequency(EasterEggFrequency._DEBUG_FORCE_ALWAYS);
		assertEquals(EasterEggFrequency._DEBUG_FORCE_ALWAYS, model.easterEggFrequency());
		assertEquals(4294967296L, model.dirtyFields());
		assertEquals(0, model.invalidFieldMask());
		@NotNull ServerConfigUpdate plan = model.updatePlan().orElseThrow();
		assertTrue(plan.isValid());
		assertEquals(ServerConfigUpdate.EASTER_EGG_FREQUENCY, plan.changedFields());
		assertEquals(EasterEggFrequency._DEBUG_FORCE_ALWAYS, plan.easterEggFrequency());
		assertEquals(EasterEggFrequency._DEBUG_FORCE_ALWAYS,
			plan.appliedTo(model.authoritative()).orElseThrow().easterEggFrequency());

		model.setEasterEggFrequency(EasterEggFrequency.OFF);
		assertFalse(model.dirty());
		assertTrue(model.updatePlan().isEmpty());
	}

	@Test
	void highBitFrequencyDirtyStateCombinesWithNumericValidation() {
		@NotNull ServerSettingsModel model = loaded(true, EasterEggFrequency.SELDOM);
		model.setEasterEggFrequency(EasterEggFrequency.REALLY);
		model.setRateLimitText("invalid");
		assertEquals(ServerConfigUpdate.EASTER_EGG_FREQUENCY | ServerConfigUpdate.RATE_LIMIT, model.dirtyFields());
		assertEquals(ServerConfigUpdate.RATE_LIMIT, model.invalidFieldMask());
		assertTrue(model.updatePlan().isEmpty());

		model.setRateLimitText("19");
		@NotNull ServerConfigUpdate plan = model.updatePlan().orElseThrow();
		assertEquals(ServerConfigUpdate.EASTER_EGG_FREQUENCY | ServerConfigUpdate.RATE_LIMIT, plan.changedFields());
		assertEquals(EasterEggFrequency.REALLY, plan.easterEggFrequency());
		assertEquals(19, plan.rateLimit());

		model.markClean();
		assertEquals(EasterEggFrequency.REALLY, model.easterEggFrequency());
		assertFalse(model.dirty());
		assertTrue(model.updatePlan().isEmpty());
	}

	@Test
	void frequencyDraftIsIndependentOfLoggingProfileAndMonitorClear() {
		@NotNull ServerSettingsModel model = loaded(true, EasterEggFrequency.REALLY);
		model.setEasterEggFrequency(EasterEggFrequency.MORE_OFTEN);
		model.setLoggingProfile(LoggingProfile.DEBUG);
		model.setPreviewMonitorEnabled(true);
		@NotNull ServerConfigUpdate plan = model.updatePlan().orElseThrow();
		assertEquals(ServerConfigUpdate.EASTER_EGG_FREQUENCY | ServerConfigUpdate.LOGGING_PROFILE
			| ServerConfigUpdate.PREVIEW_MONITOR_ENABLED, plan.changedFields());
		assertEquals(EasterEggFrequency.MORE_OFTEN, plan.easterEggFrequency());

		model.setLoggingProfile(LoggingProfile.NORMAL);
		assertEquals(EasterEggFrequency.MORE_OFTEN, model.easterEggFrequency());
		@NotNull ServerConfigUpdate afterClear = model.updatePlan().orElseThrow();
		assertEquals(ServerConfigUpdate.EASTER_EGG_FREQUENCY | ServerConfigUpdate.LOGGING_PROFILE,
			afterClear.changedFields());
		assertEquals(EasterEggFrequency.MORE_OFTEN, afterClear.easterEggFrequency());
	}

	@Test
	void readOnlyAndSessionLifecycleFenceFrequencyDraft() {
		@NotNull ServerSettingsModel readOnly = loaded(false, EasterEggFrequency.REALLY);
		readOnly.setEasterEggFrequency(EasterEggFrequency.OFF);
		assertEquals(EasterEggFrequency.REALLY, readOnly.easterEggFrequency());
		assertFalse(readOnly.dirty());
		assertTrue(readOnly.updatePlan().isEmpty());

		@NotNull ServerSettingsModel model = loaded(true, EasterEggFrequency.REALLY);
		model.setEasterEggFrequency(EasterEggFrequency.MORE_OFTEN);
		assertEquals(ServerConfigUpdate.EASTER_EGG_FREQUENCY, model.dirtyFields());
		model.collapseAndDiscard();
		assertEquals(EasterEggFrequency.REALLY, model.easterEggFrequency());
		assertFalse(model.dirty());

		model.setEasterEggFrequency(EasterEggFrequency.OFF);
		model.setClientPermission(false);
		assertTrue(model.canView());
		assertEquals(EasterEggFrequency.REALLY, model.easterEggFrequency());
		assertFalse(model.dirty());
		model.setClientPermission(true);
		model.setEasterEggFrequency(EasterEggFrequency.OFF);
		assertEquals(ServerConfigUpdate.EASTER_EGG_FREQUENCY, model.dirtyFields());
		model.resetForDisconnect();
		assertEquals(EasterEggFrequency.SELDOM, model.easterEggFrequency());
		assertFalse(model.dirty());
		assertTrue(model.updatePlan().isEmpty());
	}
}
