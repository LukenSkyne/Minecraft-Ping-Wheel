package nx.pingwheel.common.config;

import com.google.gson.Gson;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.IntUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpatialSelectorSettingsTest {

	@Test
	void backDwellKeepsTheFollowSentinelAndEveryExplicitLegalDuration() {
		var settings = new SpatialSelectorSettings();
		settings.setHoverMillis(-1);
		assertEquals(-1, settings.getHoverMillis());
		assertEquals(-1, settings.snapshot().hoverMillis());

		for (int millis = 50; millis <= 4000; millis++) {
			settings.setHoverMillis(millis);
			assertEquals(millis, settings.getHoverMillis());
			assertEquals(millis, settings.snapshot().effectiveBackDwellMillis());
		}
		for (int invalidLow : List.of(Integer.MIN_VALUE, -2, 0, 49)) {
			settings.setHoverMillis(invalidLow);
			assertEquals(50, settings.getHoverMillis());
		}
		for (int invalidHigh : List.of(4001, Integer.MAX_VALUE)) {
			settings.setHoverMillis(invalidHigh);
			assertEquals(4000, settings.getHoverMillis());
		}
	}

	@Test
	void nullAndOutOfRangeNestedValuesValidateWithoutThrowing() {
		SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setSubmenuRadiusScale(null);
		settings.setHoverMillis(Integer.MIN_VALUE);
		settings.setBackGestureAwarenessDisabled(true);

		settings.validate();

		assertEquals(SpatialSelectorSettings.DEFAULT_SUBMENU_RADIUS_SCALE, settings.getSubmenuRadiusScale());
		assertEquals(SpatialSelectorSettings.MIN_HOVER_MILLIS, settings.getHoverMillis());
		assertTrue(settings.isBackGestureAwarenessDisabled());
	}

	@Test
	void freshMissingAndNullBackPreferencesFollowEntryDwellWithoutTheException() {
		var fresh = new SpatialSelectorSettings();
		assertFalse(fresh.isBackGestureAwarenessDisabled());
		assertEquals(-1, fresh.getHoverMillis());
		assertEquals(fresh.getDwellMillis(), fresh.snapshot().effectiveBackDwellMillis());

		for (String json : List.of("{\"dwellMillis\":651}",
			"{\"dwellMillis\":651,\"hoverEnabled\":null,\"hoverMillis\":null}")) {
			var settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			settings.validate();
			assertFalse(settings.isBackGestureAwarenessDisabled(), json);
			assertFalse(settings.snapshot().backGestureAwarenessDisabled(), json);
			assertEquals(-1, settings.getHoverMillis(), json);
			assertEquals(-1, settings.snapshot().hoverMillis(), json);
			assertEquals(651, settings.snapshot().effectiveBackDwellMillis(), json);
		}
	}

	@Test
	void heldBackDwellResolvesAgainstItsOwnExactEntryDwellOrExplicitOverride() {
		var settings = new Gson().fromJson("{\"dwellMillis\":651,\"hoverMillis\":650,\"hoverEnabled\":true}",
			SpatialSelectorSettings.class);
		var explicit = settings.snapshot();
		settings.validate();
		assertEquals(650, settings.getHoverMillis());
		assertEquals(explicit, settings.snapshot());
		assertTrue(explicit.backGestureAwarenessDisabled());

		settings.setHoverMillis(SpatialSelectorSettings.FOLLOW_ENTRY_DWELL_MILLIS);
		var following = settings.snapshot();
		settings.setDwellMillis(1234);
		settings.setBackGestureAwarenessDisabled(false);
		assertEquals(650, explicit.hoverMillis());
		assertEquals(650, explicit.effectiveBackDwellMillis());
		assertEquals(-1, following.hoverMillis());
		assertEquals(651, following.effectiveBackDwellMillis());
		assertTrue(following.backGestureAwarenessDisabled());
		assertEquals(1234, settings.snapshot().effectiveBackDwellMillis());
		assertFalse(settings.snapshot().backGestureAwarenessDisabled());
	}

	@Test
	void contentIntentDefaultsToDisabledForFreshMissingAndNullValues() {
		assertFalse(SpatialSelectorSettings.DEFAULT_CONTENT_INTENT_ENABLED);
		assertFalse(new SpatialSelectorSettings().isContentIntentEnabled());
		assertFalse(new SpatialSelectorSettings().snapshot().contentIntentEnabled());

		SpatialSelectorSettings missing = new Gson().fromJson("{}", SpatialSelectorSettings.class);
		assertFalse(missing.isContentIntentEnabled());
		assertFalse(missing.snapshot().contentIntentEnabled());

		SpatialSelectorSettings explicitNull = new Gson().fromJson(
			"{\"contentIntentEnabled\":null}", SpatialSelectorSettings.class);
		explicitNull.validate();
		assertFalse(explicitNull.isContentIntentEnabled());
		assertFalse(explicitNull.snapshot().contentIntentEnabled());
	}

	@Test
	void explicitContentIntentChoicesAreRetainedAndFreezeIntoTheSnapshot() {
		for (boolean saved : List.of(false, true)) {
			SpatialSelectorSettings settings = new Gson().fromJson(
				"{\"contentIntentEnabled\":" + saved + "}", SpatialSelectorSettings.class);
			assertEquals(saved, settings.isContentIntentEnabled());
			SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
			assertEquals(saved, frozen.contentIntentEnabled());

			settings.setContentIntentEnabled(!saved);
			assertEquals(saved, frozen.contentIntentEnabled(),
				"a held snapshot keeps its frozen content-intent choice");
			assertEquals(!saved, settings.snapshot().contentIntentEnabled(),
				"snapshot() supplies the live content-intent choice");
		}
	}

	@Test
	void highContrastDefaultsToDisabledForFreshMissingAndNullValues() {
		assertFalse(new SpatialSelectorSettings().isHighContrastEnabled());
		assertFalse(new SpatialSelectorSettings().snapshot().highContrastEnabled());

		SpatialSelectorSettings missing = new Gson().fromJson("{}", SpatialSelectorSettings.class);
		assertFalse(missing.isHighContrastEnabled());
		assertFalse(missing.snapshot().highContrastEnabled());

		SpatialSelectorSettings explicitNull = new Gson().fromJson(
			"{\"highContrastEnabled\":null}", SpatialSelectorSettings.class);
		explicitNull.validate();
		assertFalse(explicitNull.isHighContrastEnabled());
		assertFalse(explicitNull.snapshot().highContrastEnabled());
	}

	@Test
	void explicitHighContrastChoicesAreRetainedAndFreezeIntoTheSnapshot() {
		for (boolean saved : List.of(false, true)) {
			SpatialSelectorSettings settings = new Gson().fromJson(
				"{\"highContrastEnabled\":" + saved + "}", SpatialSelectorSettings.class);
			assertEquals(saved, settings.isHighContrastEnabled());
			SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
			assertEquals(saved, frozen.highContrastEnabled());

			settings.setHighContrastEnabled(!saved);
			assertEquals(saved, frozen.highContrastEnabled(),
				"a held snapshot keeps its frozen high-contrast choice");
			assertEquals(!saved, settings.snapshot().highContrastEnabled(),
				"snapshot() supplies the live high-contrast choice");
		}
	}

	@Test
	void previousSnapshotConstructorFormsDefaultHighContrastDisabled() {
		SpatialSelectorSettings.Snapshot previous = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"), false, BigDecimal.ONE);
		assertFalse(previous.highContrastEnabled());

		SpatialSelectorSettings.Snapshot canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"), false, BigDecimal.ONE, true);
		assertTrue(canonical.highContrastEnabled());
	}

	@Test
	void previousSnapshotConstructorFormsDefaultTheContentIntentChoice() {
		SpatialSelectorSettings.Snapshot eight = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false);
		assertFalse(eight.contentIntentEnabled());

		SpatialSelectorSettings.Snapshot nine = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25);
		assertFalse(nine.contentIntentEnabled());

		SpatialSelectorSettings.Snapshot ten = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2.0"));
		assertFalse(ten.contentIntentEnabled());

		SpatialSelectorSettings.Snapshot twelve = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2.0"), 64, 0);
		assertFalse(twelve.contentIntentEnabled());

		SpatialSelectorSettings.Snapshot canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2.0"), 64, 0, true);
		assertTrue(canonical.contentIntentEnabled());
	}

	@Test
	void distanceAndTimingClampsKeepTheValidIntervalAndSaturateOnBothSides() {
		for (IntBound bound : List.of(
			new IntBound(SpatialSelectorSettings.MIN_STROKE, SpatialSelectorSettings.MAX_STROKE,
				SpatialSelectorSettings::clampStroke),
			new IntBound(SpatialSelectorSettings.MIN_DWELL_MILLIS, SpatialSelectorSettings.MAX_DWELL_MILLIS,
				SpatialSelectorSettings::clampDwellMillis),
			new IntBound(SpatialSelectorSettings.MIN_ROOT_DISTANCE, SpatialSelectorSettings.MAX_ROOT_DISTANCE,
				SpatialSelectorSettings::clampRootDistance),
			new IntBound(SpatialSelectorSettings.MIN_PRECISE_CAPTURE_PERIOD_TICKS,
				SpatialSelectorSettings.MAX_PRECISE_CAPTURE_PERIOD_TICKS,
				SpatialSelectorSettings::clampPreciseCapturePeriodTicks),
			new IntBound(SpatialSelectorSettings.MIN_TRAIL_LENGTH, SpatialSelectorSettings.MAX_TRAIL_LENGTH,
				SpatialSelectorSettings::clampTrailLength),
			new IntBound(SpatialSelectorSettings.MIN_TRAIL_OPACITY, SpatialSelectorSettings.MAX_TRAIL_OPACITY,
				SpatialSelectorSettings::clampTrailOpacity))) {
			assertEquals(bound.min(), bound.clamp().applyAsInt(bound.min() - 1));
			assertEquals(bound.max(), bound.clamp().applyAsInt(bound.max() + 1));
			assertEquals(bound.min(), bound.clamp().applyAsInt(Integer.MIN_VALUE));
			assertEquals(bound.max(), bound.clamp().applyAsInt(Integer.MAX_VALUE));
			for (int value = bound.min(); value <= bound.max(); value++) {
				assertEquals(value, bound.clamp().applyAsInt(value));
			}
		}
	}

	@Test
	void dwellMillisSaturatesOnlyOutsideTheConfirmedStopRangeAndKeepsManualValuesExact() {
		SpatialSelectorSettings settings = new SpatialSelectorSettings();

		settings.setDwellMillis(SpatialSelectorSettings.MIN_DWELL_MILLIS - 1);
		assertEquals(SpatialSelectorSettings.MIN_DWELL_MILLIS, settings.getDwellMillis(),
			"a value below the confirmed minimum saturates at the minimum");
		settings.setDwellMillis(SpatialSelectorSettings.MAX_DWELL_MILLIS + 1);
		assertEquals(SpatialSelectorSettings.MAX_DWELL_MILLIS, settings.getDwellMillis(),
			"a value above the confirmed maximum saturates at the maximum");

		// The editing stops are handle positions, not a quantization of a manual choice.
		for (int manual : List.of(SpatialSelectorSettings.MIN_DWELL_MILLIS + 1, 190, 999, 1001, 1234,
			SpatialSelectorSettings.MAX_DWELL_MILLIS - 1)) {
			settings.setDwellMillis(manual);
			assertEquals(manual, settings.getDwellMillis(), "stored dwell " + manual);
			assertEquals(manual, settings.snapshot().dwellMillis(), "frozen dwell " + manual);
		}

		SpatialSelectorSettings loaded = new Gson().fromJson("{\"dwellMillis\":190}",
			SpatialSelectorSettings.class);
		assertEquals(190, loaded.snapshot().dwellMillis(),
			"a loaded off-stop value survives the safe snapshot");
	}

	@Test
	void freshMissingAndNullDwellValuesUseTheConfirmedDefaultStop() {
		// The scale's own test pins the stops; the confirmed default is its eleventh one.
		int confirmedDefault = EntryDwellScale.valueAt(10);
		assertEquals(confirmedDefault, SpatialSelectorSettings.DEFAULT_DWELL_MILLIS);
		assertEquals(confirmedDefault, new SpatialSelectorSettings().getDwellMillis());
		assertEquals(confirmedDefault, new SpatialSelectorSettings().snapshot().dwellMillis());

		for (String json : List.of("{}", "{\"dwellMillis\":null}")) {
			SpatialSelectorSettings settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			assertEquals(confirmedDefault, settings.getDwellMillis(), json);
			settings.validate();
			assertEquals(confirmedDefault, settings.getDwellMillis(), json);
			assertEquals(confirmedDefault, settings.snapshot().dwellMillis(), json);
		}
	}

	@Test
	void entryDwellScaleKeepsTheConfirmedStopsAndProjectsExactMidpointsUpward() {
		assertEquals(31, EntryDwellScale.LAST_INDEX + 1, "the confirmed table has 31 editing stops");
		assertEquals(50, EntryDwellScale.valueAt(0), "the table starts at the confirmed minimum");
		assertEquals(4000, EntryDwellScale.valueAt(EntryDwellScale.LAST_INDEX),
			"the table ends at the confirmed maximum");
		assertEquals(450, EntryDwellScale.valueAt(10), "the confirmed default is the eleventh stop");

		// Representative stops across the comfortable range.
		assertEquals(75, EntryDwellScale.valueAt(1));
		assertEquals(170, EntryDwellScale.valueAt(4));
		assertEquals(250, EntryDwellScale.valueAt(6));
		assertEquals(700, EntryDwellScale.valueAt(13));
		assertEquals(1000, EntryDwellScale.valueAt(16));
		assertEquals(1250, EntryDwellScale.valueAt(18));
		assertEquals(2000, EntryDwellScale.valueAt(22));
		assertEquals(2750, EntryDwellScale.valueAt(25));

		int previousStep = 0;
		for (int index = 0; index <= EntryDwellScale.LAST_INDEX; index++) {
			int stop = EntryDwellScale.valueAt(index);
			assertEquals(index, EntryDwellScale.nearestIndex(stop),
				"stop " + stop + " must round-trip through its own index");
			if (index == 0) continue;

			int step = stop - EntryDwellScale.valueAt(index - 1);
			assertTrue(step > 0, "stops must ascend at index " + index);
			assertTrue(step >= previousStep, "the step to index " + index + " must not shrink");
			previousStep = step;
		}

		assertEquals(50, EntryDwellScale.valueAt(-1),
			"a position below the table saturates at the first stop");
		assertEquals(4000, EntryDwellScale.valueAt(EntryDwellScale.LAST_INDEX + 1),
			"a position above the table saturates at the last stop");
		for (int below : List.of(49, 0, Integer.MIN_VALUE)) {
			assertEquals(0, EntryDwellScale.nearestIndex(below), "value " + below + " selects the first stop");
		}
		for (int above : List.of(4001, Integer.MAX_VALUE)) {
			assertEquals(EntryDwellScale.LAST_INDEX, EntryDwellScale.nearestIndex(above),
				"value " + above + " selects the last stop");
		}

		// 62.5 ms is the midpoint of the first 25 ms gap, which has no whole-millisecond tie.
		assertEquals(0, EntryDwellScale.nearestIndex(62));
		assertEquals(1, EntryDwellScale.nearestIndex(63));
		// Every exactly representable midpoint selects the higher stop.
		for (int lowerIndex = 0; lowerIndex < EntryDwellScale.LAST_INDEX; lowerIndex++) {
			int lower = EntryDwellScale.valueAt(lowerIndex);
			int upper = EntryDwellScale.valueAt(lowerIndex + 1);
			if ((lower + upper) % 2 != 0) continue;

			assertEquals(lowerIndex + 1, EntryDwellScale.nearestIndex((lower + upper) / 2),
				"the exact midpoint between " + lower + " and " + upper + " selects the higher stop");
		}
	}

	@Test
	void rootDistanceSetterAndSnapshotKeepTheAbsoluteFloorWhenTheStrokeIsLower() {
		SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setStroke(SpatialSelectorSettings.MIN_STROKE);

		settings.setRootDistance(SpatialSelectorSettings.MIN_ROOT_DISTANCE - 1);
		assertEquals(SpatialSelectorSettings.MIN_ROOT_DISTANCE, settings.getRootDistance(),
			"the absolute root-menu floor remains when the stroke is lower");

		SpatialSelectorSettings loaded = new Gson().fromJson(
			"{\"stroke\":" + SpatialSelectorSettings.MIN_STROKE + ",\"rootDistance\":"
				+ (SpatialSelectorSettings.MIN_ROOT_DISTANCE - 1) + "}",
			SpatialSelectorSettings.class);
		assertEquals(SpatialSelectorSettings.MIN_ROOT_DISTANCE, loaded.snapshot().rootDistance(),
			"the safe snapshot applies the absolute floor without an explicit validate()");
	}

	@Test
	void legacyValidRootDistancesAreRaisedToTheLoadedEightyPixelStroke() {
		for (int savedRootDistance : List.of(32, 60, 80)) {
			SpatialSelectorSettings settings = new Gson().fromJson(
				"{\"deadzone\":60,\"stroke\":80,\"rootDistance\":" + savedRootDistance + "}",
				SpatialSelectorSettings.class);
			assertEquals(savedRootDistance, settings.getRootDistance(),
				"Gson keeps the raw saved value before validation");
			assertEquals(80, settings.snapshot().rootDistance(),
				"the safe snapshot applies the root/stroke floor without an explicit validate()");
			assertEquals(SpatialSelectorSettings.MAX_DEADZONE, settings.snapshot().deadzone());

			settings.validate();

			assertEquals(80, settings.getRootDistance(),
				"saved rootDistance=" + savedRootDistance + " must be raised to the current stroke");
			assertEquals(80, settings.snapshot().rootDistance());
			assertEquals(80, settings.getStroke());
			assertEquals(SpatialSelectorSettings.MAX_DEADZONE, settings.getDeadzone(),
				"the root/stroke floor must not change the still-legal deadzone");
			assertEquals(SpatialSelectorSettings.MAX_DEADZONE, settings.maxDeadzone(),
				"the deadzone keeps its own absolute cap");
		}
	}

	@Test
	void raisingTheStrokeRaisesTheRootDistanceWhileALegalHigherValueStays() {
		SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setStroke(SpatialSelectorSettings.MIN_STROKE);
		settings.setDeadzone(SpatialSelectorSettings.MIN_DEADZONE);
		settings.setRootDistance(40);

		settings.setStroke(80);
		assertEquals(80, settings.getRootDistance(),
			"raising the stroke raises the root distance to the entry stroke");
		assertEquals(SpatialSelectorSettings.MIN_DEADZONE, settings.getDeadzone(),
			"the root/stroke floor must not disturb the deadzone");

		settings.setRootDistance(40);
		assertEquals(80, settings.getRootDistance(),
			"setting a root distance below the stroke raises it to the stroke");

		settings.setRootDistance(90);
		settings.setStroke(SpatialSelectorSettings.MIN_STROKE);
		assertEquals(90, settings.getRootDistance(),
			"lowering the stroke retains an already-legal root distance");

		settings.setRootDistance(80);
		settings.setStroke(80);
		assertEquals(80, settings.getRootDistance(), "a root distance equal to the stroke is valid");

		settings.setStroke(SpatialSelectorSettings.MAX_STROKE);
		assertEquals(SpatialSelectorSettings.MAX_STROKE, settings.getRootDistance(),
			"another stroke increase raises the root distance again");
		assertEquals(SpatialSelectorSettings.MAX_STROKE, settings.snapshot().rootDistance());

		settings.setRootDistance(120);
		settings.setStroke(SpatialSelectorSettings.MIN_STROKE);
		assertEquals(120, settings.getRootDistance(),
			"a legal maximum root distance survives a later stroke decrease");
	}

	@Test
	void deadzoneUsesTheModelDefaultAndValidSavedValuesAreRetainedWithoutRescaling() {
		int defaultDeadzone = SpatialSelectorSettings.DEFAULT_DEADZONE;
		assertEquals(defaultDeadzone, new SpatialSelectorSettings().getDeadzone());
		assertEquals(defaultDeadzone, new SpatialSelectorSettings().snapshot().deadzone());

		SpatialSelectorSettings missing = new Gson().fromJson("{}", SpatialSelectorSettings.class);
		assertEquals(defaultDeadzone, missing.getDeadzone());
		assertEquals(defaultDeadzone, missing.snapshot().deadzone());

		SpatialSelectorSettings explicitNull = new Gson().fromJson("{\"deadzone\":null}", SpatialSelectorSettings.class);
		explicitNull.validate();
		assertEquals(defaultDeadzone, explicitNull.getDeadzone(), "an explicit JSON null keeps the initialized default");
		assertEquals(defaultDeadzone, explicitNull.snapshot().deadzone());

		for (int saved : List.of(18, SpatialSelectorSettings.MIN_DEADZONE,
			SpatialSelectorSettings.DEFAULT_STROKE)) {
			SpatialSelectorSettings explicit = new Gson().fromJson("{\"deadzone\":" + saved + "}",
				SpatialSelectorSettings.class);
			SpatialSelectorSettings.Snapshot frozen = explicit.snapshot();
			explicit.validate();
			assertEquals(saved, explicit.getDeadzone(), "a valid saved deadzone is retained without rescaling");
			assertEquals(saved, explicit.snapshot().deadzone());
			assertEquals(frozen, explicit.snapshot());
			explicit.setDeadzone(defaultDeadzone);
			assertEquals(saved, frozen.deadzone(), "a held snapshot keeps its frozen deadzone");
		}

		SpatialSelectorSettings wide = new Gson().fromJson(
			"{\"deadzone\":" + SpatialSelectorSettings.MAX_DEADZONE
				+ ",\"stroke\":" + SpatialSelectorSettings.MAX_STROKE + "}",
			SpatialSelectorSettings.class);
		wide.validate();
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, wide.getDeadzone(),
			"the absolute cap is retained when the stroke allows it");
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, wide.snapshot().deadzone());
	}

	@Test
	void loweringTheStrokeClampsTheCurrentDeadzoneAndRaisingItDoesNotRestore() {
		SpatialSelectorSettings settings = new SpatialSelectorSettings();
		assertEquals(SpatialSelectorSettings.DEFAULT_STROKE, settings.getStroke());
		assertEquals(SpatialSelectorSettings.DEFAULT_DEADZONE, settings.getDeadzone());
		assertEquals(SpatialSelectorSettings.DEFAULT_STROKE, settings.maxDeadzone());

		settings.setStroke(SpatialSelectorSettings.MAX_STROKE);
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, settings.maxDeadzone());
		settings.setDeadzone(SpatialSelectorSettings.MAX_DEADZONE);
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, settings.getDeadzone(),
			"the effective deadzone maximum is inclusive");

		settings.setStroke(SpatialSelectorSettings.MIN_STROKE);
		assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getStroke());
		assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getDeadzone(),
			"lowering the stroke clamps the current deadzone");
		assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.maxDeadzone());

		settings.setDeadzone(SpatialSelectorSettings.MIN_STROKE);
		assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getDeadzone(),
			"a deadzone equal to the stroke is valid");
		settings.setDeadzone(SpatialSelectorSettings.MIN_STROKE + 1);
		assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getDeadzone());

		settings.setStroke(SpatialSelectorSettings.MAX_STROKE);
		assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getDeadzone(),
			"raising the stroke does not restore a previously clamped deadzone");
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, settings.maxDeadzone());
	}

	@Test
	void maxDeadzoneUsesTheClampedStrokeBeforeAndAfterValidation() {
		SpatialSelectorSettings low = new Gson().fromJson("{\"stroke\":0}", SpatialSelectorSettings.class);
		assertEquals(SpatialSelectorSettings.MIN_STROKE, low.maxDeadzone());
		assertEquals(SpatialSelectorSettings.MIN_STROKE, low.snapshot().stroke());

		SpatialSelectorSettings high = new Gson().fromJson("{\"stroke\":1000}", SpatialSelectorSettings.class);
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, high.maxDeadzone());
		assertEquals(SpatialSelectorSettings.MAX_STROKE, high.snapshot().stroke());
	}

	@Test
	void readValidationClampsTheStrokeBeforeTheDeadzoneRegardlessOfJsonOrder() {
		for (String json : List.of(
			"{\"deadzone\":60,\"stroke\":30}",
			"{\"stroke\":30,\"deadzone\":60}")) {
			SpatialSelectorSettings settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			settings.validate();
			assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getStroke(), json);
			assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getDeadzone(), json);
		}

		SpatialSelectorSettings missingStroke = new Gson().fromJson("{\"deadzone\":60}",
			SpatialSelectorSettings.class);
		missingStroke.validate();
		assertEquals(SpatialSelectorSettings.DEFAULT_STROKE, missingStroke.getStroke(),
			"a missing stroke keeps the current model default");
		assertEquals(SpatialSelectorSettings.DEFAULT_STROKE, missingStroke.getDeadzone(),
			"the initialized default stroke still bounds a saved deadzone");

		SpatialSelectorSettings highStroke = new Gson().fromJson(
			"{\"deadzone\":60,\"stroke\":1000}", SpatialSelectorSettings.class);
		highStroke.validate();
		assertEquals(SpatialSelectorSettings.MAX_STROKE, highStroke.getStroke());
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, highStroke.getDeadzone(),
			"a high out-of-range stroke clamps to the absolute deadzone cap");
	}

	@Test
	void equalDeadzoneAndStrokeRemainValidThroughValidationAndSnapshots() {
		for (int shared : List.of(SpatialSelectorSettings.MIN_STROKE,
			SpatialSelectorSettings.MAX_DEADZONE)) {
			SpatialSelectorSettings settings = new Gson().fromJson(
				"{\"deadzone\":" + shared + ",\"stroke\":" + shared + "}",
				SpatialSelectorSettings.class);
			SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
			assertEquals(shared, frozen.deadzone());
			assertEquals(shared, frozen.stroke());

			settings.validate();
			assertEquals(shared, settings.getDeadzone());
			assertEquals(shared, settings.getStroke());
			assertEquals(frozen, settings.snapshot());
		}
	}

	@Test
	void frozenSnapshotAppliesTheStrokeBoundWithoutMutatingTheRawObject() {
		SpatialSelectorSettings settings = new Gson().fromJson(
			"{\"deadzone\":60,\"stroke\":30}", SpatialSelectorSettings.class);
		SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
		assertEquals(SpatialSelectorSettings.MIN_STROKE, frozen.deadzone());
		assertEquals(SpatialSelectorSettings.MIN_STROKE, frozen.stroke());
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, settings.getDeadzone(),
			"taking a snapshot must not write the clamp back");
		assertEquals(SpatialSelectorSettings.MIN_STROKE, settings.getStroke(),
			"taking a snapshot must not write the clamp back");

		settings.validate();
		assertEquals(frozen, settings.snapshot());

		SpatialSelectorSettings live = new SpatialSelectorSettings();
		live.setStroke(SpatialSelectorSettings.MAX_STROKE);
		live.setDeadzone(SpatialSelectorSettings.MAX_DEADZONE);
		SpatialSelectorSettings.Snapshot held = live.snapshot();
		live.setStroke(SpatialSelectorSettings.MIN_STROKE);
		assertEquals(SpatialSelectorSettings.MAX_DEADZONE, held.deadzone(),
			"a held snapshot keeps the pre-edit deadzone");
		assertEquals(SpatialSelectorSettings.MAX_STROKE, held.stroke());
		assertEquals(SpatialSelectorSettings.MIN_STROKE, live.getDeadzone());
	}

	@Test
	void rawJsonValidationAndSnapshotClampAllValuesWithoutResettingBooleanChoices() {
		SpatialSelectorSettings settings = new Gson().fromJson("""
			{"deadzone":-1,"stroke":2147483647,"dwellMillis":-1,"rootDistance":2147483647,
			 "hoverEnabled":true,"hoverMillis":-2,"showTrail":false,"reduceMotion":true,
			 "trailLength":-1,"trailOpacity":2147483647}
			""", SpatialSelectorSettings.class);
		SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
		settings.validate();
		assertEquals(frozen, settings.snapshot());
		assertEquals(SpatialSelectorSettings.MIN_DEADZONE, settings.getDeadzone());
		assertEquals(SpatialSelectorSettings.MAX_STROKE, settings.getStroke());
		assertEquals(SpatialSelectorSettings.MIN_DWELL_MILLIS, settings.getDwellMillis());
		assertEquals(SpatialSelectorSettings.MAX_ROOT_DISTANCE, settings.getRootDistance());
		assertEquals(SpatialSelectorSettings.MIN_HOVER_MILLIS, settings.getHoverMillis());
		assertTrue(settings.isBackGestureAwarenessDisabled());
		assertFalse(settings.isShowTrail());
		assertTrue(settings.isReduceMotion());
		assertEquals(SpatialSelectorSettings.MIN_TRAIL_LENGTH, settings.getTrailLength());
		assertEquals(SpatialSelectorSettings.MAX_TRAIL_OPACITY, settings.getTrailOpacity());
	}

	@Test
	void trailPreferencesNormalizeMissingNullAndExplicitValuesAndFreezeIntoTheSnapshot() {
		SpatialSelectorSettings missing = new Gson().fromJson("{}", SpatialSelectorSettings.class);
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, missing.getTrailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, missing.getTrailOpacity());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, missing.snapshot().trailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, missing.snapshot().trailOpacity());

		SpatialSelectorSettings explicitNull = new Gson().fromJson(
			"{\"trailLength\":null,\"trailOpacity\":null}", SpatialSelectorSettings.class);
		assertEquals(missing.snapshot(), explicitNull.snapshot(),
			"Gson must retain initialized primitive values for explicit JSON nulls");
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, explicitNull.getTrailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, explicitNull.getTrailOpacity());
		explicitNull.validate();
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, explicitNull.getTrailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, explicitNull.getTrailOpacity());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, explicitNull.snapshot().trailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, explicitNull.snapshot().trailOpacity());

		SpatialSelectorSettings explicit = new Gson().fromJson(
			"{\"trailLength\":64,\"trailOpacity\":0}", SpatialSelectorSettings.class);
		SpatialSelectorSettings.Snapshot frozen = explicit.snapshot();
		explicit.validate();
		assertEquals(frozen, explicit.snapshot());
		assertEquals(64, frozen.trailLength());
		assertEquals(0, frozen.trailOpacity());
		explicit.setTrailLength(SpatialSelectorSettings.MAX_TRAIL_LENGTH);
		explicit.setTrailOpacity(SpatialSelectorSettings.MAX_TRAIL_OPACITY);
		assertEquals(64, frozen.trailLength());
		assertEquals(0, frozen.trailOpacity());
		assertEquals(SpatialSelectorSettings.MAX_TRAIL_LENGTH, explicit.snapshot().trailLength());
		assertEquals(SpatialSelectorSettings.MAX_TRAIL_OPACITY, explicit.snapshot().trailOpacity());
	}

	@Test
	void trailOpacityZeroStaysAValidExplicitChoiceRatherThanBeingClampedAway() {
		SpatialSelectorSettings settings = new SpatialSelectorSettings();
		settings.setTrailOpacity(0);
		assertEquals(0, settings.getTrailOpacity());
		assertEquals(0, settings.snapshot().trailOpacity());
		settings.validate();
		assertEquals(0, settings.getTrailOpacity());
	}

	@Test
	void trailSettersClampIndependentlyAndKeepValuesOutsideTheUiStepGrid() {
		SpatialSelectorSettings settings = explicitSettings();
		settings.setTrailOpacity(73);
		settings.setTrailLength(Integer.MIN_VALUE);
		assertEquals(SpatialSelectorSettings.MIN_TRAIL_LENGTH, settings.getTrailLength());
		assertEquals(73, settings.getTrailOpacity());
		settings.setTrailLength(Integer.MAX_VALUE);
		assertEquals(SpatialSelectorSettings.MAX_TRAIL_LENGTH, settings.getTrailLength());
		settings.setTrailLength(64);
		settings.setTrailOpacity(Integer.MIN_VALUE);
		assertEquals(0, settings.getTrailOpacity());
		settings.setTrailOpacity(125);
		assertEquals(125, settings.getTrailOpacity(), "a legal off-step value above the old cap is retained");
		settings.setTrailOpacity(SpatialSelectorSettings.MAX_TRAIL_OPACITY);
		assertEquals(SpatialSelectorSettings.MAX_TRAIL_OPACITY, settings.getTrailOpacity());
		settings.setTrailOpacity(SpatialSelectorSettings.MAX_TRAIL_OPACITY + 1);
		assertEquals(SpatialSelectorSettings.MAX_TRAIL_OPACITY, settings.getTrailOpacity());
		assertEquals(64, settings.getTrailLength());
		assertEquals(90, settings.getRootDistance());
		assertTrue(settings.isShowTrail());
		assertFalse(settings.isReduceMotion());
	}

	@Test
	void frozenSessionPreferencesNeverFollowLaterConfigEdits() {
		SpatialSelectorSettings settings = explicitSettings();
		SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
		settings.setDeadzone(30);
		settings.setStroke(80);
		settings.setDwellMillis(250);
		settings.setRootDistance(100);
		settings.setBackGestureAwarenessDisabled(false);
		settings.setHoverMillis(1000);
		settings.setShowTrail(false);
		settings.setReduceMotion(true);
		settings.setSubmenuRadiusScale(new BigDecimal("4"));
		settings.setTrailLength(512);
		settings.setTrailOpacity(100);

		assertEquals(new SpatialSelectorSettings.Snapshot(28, 70, 200, 90,
			true, 750, true, false,
			SpatialSelectorSettings.DEFAULT_PRECISE_CAPTURE_PERIOD_TICKS,
			SpatialSelectorSettings.DEFAULT_SUBMENU_RADIUS_SCALE, 64, 25), frozen);
	}

	@Test
	void rootDistanceEditsDoNotDisturbGesturePreferencesAndALegalValueSurvivesStrokeEdits() {
		SpatialSelectorSettings settings = explicitSettings();
		settings.setRootDistance(Integer.MAX_VALUE);
		assertEquals(SpatialSelectorSettings.MAX_ROOT_DISTANCE, settings.getRootDistance());
		assertEquals(28, settings.getDeadzone());
		assertEquals(70, settings.getStroke());
		assertEquals(200, settings.getDwellMillis());
		assertEquals(750, settings.getHoverMillis());
		assertTrue(settings.isBackGestureAwarenessDisabled());

		settings.setRootDistance(90);
		settings.setDeadzone(Integer.MAX_VALUE);
		settings.setStroke(Integer.MIN_VALUE);
		settings.setDwellMillis(Integer.MAX_VALUE);
		settings.setHoverMillis(Integer.MAX_VALUE);
		settings.setBackGestureAwarenessDisabled(false);
		settings.validate();
		assertEquals(90, settings.getRootDistance(),
			"a legal root distance survives unrelated gesture edits and validation");
	}

	@Test
	void preciseCapturePeriodUsesTheModelDefaultAndFreezesIntoTheSnapshot() {
		int defaultPeriod = SpatialSelectorSettings.DEFAULT_PRECISE_CAPTURE_PERIOD_TICKS;

		SpatialSelectorSettings settings = new SpatialSelectorSettings();
		assertEquals(defaultPeriod, settings.getPreciseCapturePeriodTicks());
		assertEquals(defaultPeriod, settings.snapshot().preciseCapturePeriodTicks());

		settings.setPreciseCapturePeriodTicks(25);
		SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
		settings.setPreciseCapturePeriodTicks(SpatialSelectorSettings.MAX_PRECISE_CAPTURE_PERIOD_TICKS);
		assertEquals(25, frozen.preciseCapturePeriodTicks());

		settings.setPreciseCapturePeriodTicks(SpatialSelectorSettings.MIN_PRECISE_CAPTURE_PERIOD_TICKS - 1);
		assertEquals(SpatialSelectorSettings.MIN_PRECISE_CAPTURE_PERIOD_TICKS,
			settings.getPreciseCapturePeriodTicks());
		settings.setPreciseCapturePeriodTicks(SpatialSelectorSettings.MAX_PRECISE_CAPTURE_PERIOD_TICKS + 1);
		assertEquals(SpatialSelectorSettings.MAX_PRECISE_CAPTURE_PERIOD_TICKS,
			settings.getPreciseCapturePeriodTicks());
	}

	@Test
	void submenuRadiusScaleClampsToTheConfirmedRange() {
		assertEquals(0, SpatialSelectorSettings.MIN_SUBMENU_RADIUS_SCALE
			.compareTo(SpatialSelectorSettings.clampSubmenuRadiusScale(new BigDecimal("0.5"))));
		assertEquals(0, SpatialSelectorSettings.MAX_SUBMENU_RADIUS_SCALE
			.compareTo(SpatialSelectorSettings.clampSubmenuRadiusScale(new BigDecimal("9"))));
		assertEquals(0, new BigDecimal("2.5")
			.compareTo(SpatialSelectorSettings.clampSubmenuRadiusScale(new BigDecimal("2.5"))));
	}

	@Test
	void missingAndNullSubmenuRadiusScaleGainTheConfirmedDefault() {
		SpatialSelectorSettings missing = new Gson().fromJson("{}", SpatialSelectorSettings.class);
		assertEquals(0, SpatialSelectorSettings.DEFAULT_SUBMENU_RADIUS_SCALE
			.compareTo(missing.getSubmenuRadiusScale()));

		SpatialSelectorSettings explicitNull = new Gson().fromJson(
			"{\"submenuRadiusScale\":null}", SpatialSelectorSettings.class);
		explicitNull.validate();
		assertEquals(0, SpatialSelectorSettings.DEFAULT_SUBMENU_RADIUS_SCALE
			.compareTo(explicitNull.getSubmenuRadiusScale()));
		assertEquals(0, SpatialSelectorSettings.DEFAULT_SUBMENU_RADIUS_SCALE
			.compareTo(explicitNull.snapshot().submenuRadiusScale()));
	}

	@Test
	void outOfRangeSubmenuRadiusScaleClampsAndFreezesIntoTheSnapshot() {
		SpatialSelectorSettings settings = new Gson().fromJson(
			"{\"submenuRadiusScale\":0.5}", SpatialSelectorSettings.class);
		assertEquals(0, SpatialSelectorSettings.MIN_SUBMENU_RADIUS_SCALE
			.compareTo(settings.snapshot().submenuRadiusScale()));
		settings.validate();
		assertEquals(0, SpatialSelectorSettings.MIN_SUBMENU_RADIUS_SCALE
			.compareTo(settings.getSubmenuRadiusScale()));

		settings.setSubmenuRadiusScale(new BigDecimal("9"));
		assertEquals(0, SpatialSelectorSettings.MAX_SUBMENU_RADIUS_SCALE
			.compareTo(settings.getSubmenuRadiusScale()));

		settings.setSubmenuRadiusScale(new BigDecimal("2.5"));
		SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
		settings.setSubmenuRadiusScale(new BigDecimal("1.0"));
		assertEquals(0, new BigDecimal("2.5").compareTo(frozen.submenuRadiusScale()));
	}

	@Test
	void previousSnapshotConstructorFormsDefaultTheSubmenuRadiusScaleAndTrailPreferences() {
		SpatialSelectorSettings.Snapshot eight = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false);
		assertEquals(0, SpatialSelectorSettings.DEFAULT_SUBMENU_RADIUS_SCALE.compareTo(eight.submenuRadiusScale()));
		assertEquals(SpatialSelectorSettings.DEFAULT_PRECISE_CAPTURE_PERIOD_TICKS,
			eight.preciseCapturePeriodTicks());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, eight.trailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, eight.trailOpacity());

		SpatialSelectorSettings.Snapshot nine = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25);
		assertEquals(0, SpatialSelectorSettings.DEFAULT_SUBMENU_RADIUS_SCALE.compareTo(nine.submenuRadiusScale()));
		assertEquals(25, nine.preciseCapturePeriodTicks());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, nine.trailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, nine.trailOpacity());

		SpatialSelectorSettings.Snapshot ten = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2.0"));
		assertEquals(25, ten.preciseCapturePeriodTicks());
		assertEquals(0, new BigDecimal("2.0").compareTo(ten.submenuRadiusScale()));
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_LENGTH, ten.trailLength());
		assertEquals(SpatialSelectorSettings.DEFAULT_TRAIL_OPACITY, ten.trailOpacity());

		SpatialSelectorSettings.Snapshot canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2.0"), 64, 0);
		assertEquals(64, canonical.trailLength());
		assertEquals(0, canonical.trailOpacity());
	}

	@Test
	void freshDefaultsNeverAliasAnotherClientsMutablePreferences() {
		ClientConfig first = new ClientConfig();
		ClientConfig second = new ClientConfig();
		var untouched = second.getSpatialSelector().snapshot();
		first.getSpatialSelector().setRootDistance(90);
		first.getSpatialSelector().setBackGestureAwarenessDisabled(true);
		assertEquals(untouched, second.getSpatialSelector().snapshot());
	}

	@Test
	void inventoryPanelLimitsDefaultIndependentlyForMissingAndNullMembers() {
		SpatialSelectorSettings.Snapshot defaults = new SpatialSelectorSettings().snapshot();
		SpatialSelectorSettings missing = new Gson().fromJson("{}", SpatialSelectorSettings.class);
		assertEquals(defaults, missing.snapshot());

		SpatialSelectorSettings nullWidth = new Gson().fromJson(
			"{\"inventoryMaxWidthFraction\":null,\"inventoryMaxHeightFraction\":0.825}", SpatialSelectorSettings.class);
		assertNull(nullWidth.getInventoryMaxWidthFraction());
		assertEquals(defaults.inventoryMaxWidthFraction(), nullWidth.snapshot().inventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.825"), nullWidth.snapshot().inventoryMaxHeightFraction());
		assertNull(nullWidth.getInventoryMaxWidthFraction(), "taking a safe snapshot does not mutate loaded values");
		nullWidth.validate();
		assertEquals(defaults.inventoryMaxWidthFraction(), nullWidth.getInventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.825"), nullWidth.getInventoryMaxHeightFraction());

		SpatialSelectorSettings nullHeight = new Gson().fromJson(
			"{\"inventoryMaxWidthFraction\":0.475,\"inventoryMaxHeightFraction\":null}", SpatialSelectorSettings.class);
		assertNull(nullHeight.getInventoryMaxHeightFraction());
		assertEquals(new BigDecimal("0.475"), nullHeight.snapshot().inventoryMaxWidthFraction());
		assertEquals(defaults.inventoryMaxHeightFraction(), nullHeight.snapshot().inventoryMaxHeightFraction());
		nullHeight.validate();
		assertEquals(new BigDecimal("0.475"), nullHeight.getInventoryMaxWidthFraction());
		assertEquals(defaults.inventoryMaxHeightFraction(), nullHeight.getInventoryMaxHeightFraction());
	}

	@Test
	void inventoryPanelLimitsClampRawJsonAndSettersIndependentlyWithoutQuantizing() {
		SpatialSelectorSettings settings = new Gson().fromJson("""
			{"inventoryMaxWidthFraction":-1,"inventoryMaxHeightFraction":2,"rootDistance":90}
			""", SpatialSelectorSettings.class);
		SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
		assertEquals(new BigDecimal("0.2"), frozen.inventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.95"), frozen.inventoryMaxHeightFraction());
		settings.validate();
		assertEquals(frozen, settings.snapshot());
		assertEquals(new BigDecimal("0.2"), settings.getInventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.95"), settings.getInventoryMaxHeightFraction());

		settings.setInventoryMaxWidthFraction(new BigDecimal("0.47300"));
		settings.setInventoryMaxHeightFraction(new BigDecimal("-1"));
		assertEquals(new BigDecimal("0.473"), settings.getInventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.3"), settings.getInventoryMaxHeightFraction());
		settings.setInventoryMaxHeightFraction(new BigDecimal("0.8123400"));
		settings.setInventoryMaxWidthFraction(new BigDecimal("2"));
		assertEquals(new BigDecimal("0.8"), settings.getInventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.81234"), settings.getInventoryMaxHeightFraction());
		assertEquals(90, settings.getRootDistance());

		settings.setInventoryMaxWidthFraction(null);
		assertEquals(SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_WIDTH_FRACTION, settings.getInventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.81234"), settings.getInventoryMaxHeightFraction());
		settings.setInventoryMaxWidthFraction(new BigDecimal("0.473"));
		settings.setInventoryMaxHeightFraction(null);
		assertEquals(new BigDecimal("0.473"), settings.getInventoryMaxWidthFraction());
		assertEquals(SpatialSelectorSettings.DEFAULT_INVENTORY_MAX_HEIGHT_FRACTION, settings.getInventoryMaxHeightFraction());
	}

	@Test
	void customInventoryPanelLimitsStayExactThroughValidationAndFreezeIntoTheSnapshot() {
		SpatialSelectorSettings settings = new Gson().fromJson("""
			{"inventoryMaxWidthFraction":0.47300,"inventoryMaxHeightFraction":0.8123400}
			""", SpatialSelectorSettings.class);
		SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
		assertEquals(new BigDecimal("0.473"), frozen.inventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.81234"), frozen.inventoryMaxHeightFraction());
		settings.validate();
		assertEquals(frozen, settings.snapshot());
		assertEquals(new BigDecimal("0.473"), settings.getInventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.81234"), settings.getInventoryMaxHeightFraction());

		settings.setInventoryMaxWidthFraction(new BigDecimal("0.6"));
		settings.setInventoryMaxHeightFraction(new BigDecimal("0.5"));
		assertEquals(new BigDecimal("0.473"), frozen.inventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.81234"), frozen.inventoryMaxHeightFraction());
		assertEquals(new BigDecimal("0.6"), settings.snapshot().inventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.5"), settings.snapshot().inventoryMaxHeightFraction());
	}

	@Test
	void everyPreviousSnapshotConstructorUsesDefaultPanelLimitsWhileCanonicalCarriesCustomValues() {
		SpatialSelectorSettings.Snapshot defaults = new SpatialSelectorSettings().snapshot();
		for (SpatialSelectorSettings.Snapshot previous : List.of(
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false),
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false, 25),
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false, 25,
				new BigDecimal("2")),
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false, 25,
				new BigDecimal("2"), 64, 25),
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false, 25,
				new BigDecimal("2"), 64, 25, true),
			new SpatialSelectorSettings.Snapshot(18, 50, 180, 55, false, 500, true, false, 25,
				new BigDecimal("2"), 64, 25, true, true, 100))) {
			assertEquals(defaults.inventoryMaxWidthFraction(), previous.inventoryMaxWidthFraction());
			assertEquals(defaults.inventoryMaxHeightFraction(), previous.inventoryMaxHeightFraction());
			assertFalse(previous.inventorySelectionStayOpenEnabled());
		}

		SpatialSelectorSettings.Snapshot canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"));
		assertEquals(new BigDecimal("0.475"), canonical.inventoryMaxWidthFraction());
		assertEquals(new BigDecimal("0.825"), canonical.inventoryMaxHeightFraction());
		assertTrue(canonical.contentIntentEnabled());
		assertTrue(canonical.gestureSkipHoldEnabled());
		assertEquals(100, canonical.gestureSkipHoldMillis());
		assertEquals(InventoryInteractionMode.FREE, canonical.inventoryInteractionMode());
	}

	@Test
	void inventoryInteractionModeDefaultsToFreeForFreshMissingNullAndUnknownValues() {
		assertEquals(InventoryInteractionMode.FREE, SpatialSelectorSettings.DEFAULT_INVENTORY_INTERACTION_MODE);
		assertEquals(InventoryInteractionMode.FREE, new SpatialSelectorSettings().getInventoryInteractionMode());
		assertEquals(InventoryInteractionMode.FREE,
			new SpatialSelectorSettings().snapshot().inventoryInteractionMode());

		for (String json : List.of(
			"{}",
			"{\"inventoryInteractionMode\":null}",
			"{\"inventoryInteractionMode\":\"unknown\"}")) {
			SpatialSelectorSettings settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode(), json);
			assertEquals(InventoryInteractionMode.FREE, settings.snapshot().inventoryInteractionMode(), json);
			settings.validate();
			assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode(), json);
			assertEquals(InventoryInteractionMode.FREE, settings.snapshot().inventoryInteractionMode(), json);
		}

		var settings = new SpatialSelectorSettings();
		settings.setInventoryInteractionMode(InventoryInteractionMode.FULL_MAPPING);
		settings.setInventoryInteractionMode(null);
		assertEquals(InventoryInteractionMode.FREE, settings.getInventoryInteractionMode());
		assertEquals(InventoryInteractionMode.FREE, settings.snapshot().inventoryInteractionMode());
		assertEquals("full_mapping", InventoryInteractionMode.FULL_MAPPING.toString());
		assertEquals("free", InventoryInteractionMode.FREE.toString());
	}

	@Test
	void explicitInventoryInteractionModesPersistAndFreezeIntoTheSnapshot() {
		var gson = new Gson();
		for (@NotNull InventoryInteractionMode saved : InventoryInteractionMode.values()) {
			SpatialSelectorSettings settings = gson.fromJson(
				"{\"inventoryInteractionMode\":\"" + saved.name() + "\"}", SpatialSelectorSettings.class);
			assertEquals(saved, settings.getInventoryInteractionMode());
			SpatialSelectorSettings.Snapshot frozen = settings.snapshot();
			assertEquals(saved, frozen.inventoryInteractionMode());

			@NotNull InventoryInteractionMode next = saved == InventoryInteractionMode.FREE
				? InventoryInteractionMode.FULL_MAPPING : InventoryInteractionMode.FREE;
			settings.setInventoryInteractionMode(next);
			assertEquals(saved, frozen.inventoryInteractionMode(), "a held snapshot keeps its frozen interaction mode");
			assertEquals(next, settings.snapshot().inventoryInteractionMode());
			var serialized = gson.toJsonTree(settings).getAsJsonObject();
			assertEquals(next.name(), serialized.get("inventoryInteractionMode").getAsString());
		}
	}

	@Test
	void previousSnapshotConstructorFormsDefaultInventoryInteractionModeFree() {
		SpatialSelectorSettings.Snapshot previousFull = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"), true, new BigDecimal("0.63"),
			true, true);
		assertEquals(InventoryInteractionMode.FREE, previousFull.inventoryInteractionMode());

		SpatialSelectorSettings.Snapshot previousEight = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false);
		assertEquals(InventoryInteractionMode.FREE, previousEight.inventoryInteractionMode());

		SpatialSelectorSettings.Snapshot canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"), true, new BigDecimal("0.63"),
			true, true, InventoryInteractionMode.FULL_MAPPING);
		assertEquals(InventoryInteractionMode.FULL_MAPPING, canonical.inventoryInteractionMode());
	}

	@Test
	void inventorySelectionStayOpenDefaultsClosedAndFreezesIntoTheNextSnapshot() {
		var defaults = new SpatialSelectorSettings();
		assertFalse(defaults.isInventorySelectionStayOpenEnabled());
		assertFalse(defaults.snapshot().inventorySelectionStayOpenEnabled());

		for (String json : List.of("{}", "{\"inventorySelectionStayOpenEnabled\":null}")) {
			var settings = new Gson().fromJson(json, SpatialSelectorSettings.class);
			settings.validate();
			assertFalse(settings.isInventorySelectionStayOpenEnabled(), json);
			assertFalse(settings.snapshot().inventorySelectionStayOpenEnabled(), json);
		}

		var settings = new SpatialSelectorSettings();
		var frozen = settings.snapshot();
		settings.setInventorySelectionStayOpenEnabled(true);
		assertTrue(settings.isInventorySelectionStayOpenEnabled());
		assertFalse(frozen.inventorySelectionStayOpenEnabled(), "an existing hold keeps its frozen choice");
		assertTrue(settings.snapshot().inventorySelectionStayOpenEnabled());

		var canonical = new SpatialSelectorSettings.Snapshot(18, 50, 180, 55,
			false, 500, true, false, 25, new BigDecimal("2"), 64, 25, true, true, 100,
			new BigDecimal("0.475"), new BigDecimal("0.825"), true);
		assertTrue(canonical.inventorySelectionStayOpenEnabled());
	}

	private static SpatialSelectorSettings explicitSettings() {
		return new Gson().fromJson("""
			{"deadzone":28,"stroke":70,"dwellMillis":200,"rootDistance":90,
			 "hoverEnabled":true,"hoverMillis":750,"showTrail":true,"reduceMotion":false,
			 "trailLength":64,"trailOpacity":25}
			""", SpatialSelectorSettings.class);
	}

	private record IntBound(int min, int max, IntUnaryOperator clamp) {}
}
