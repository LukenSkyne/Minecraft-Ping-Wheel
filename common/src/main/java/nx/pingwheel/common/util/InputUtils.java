package nx.pingwheel.common.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.phys.HitResult;
import nx.pingwheel.common.client.SelectionToggleNoticeState;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.platform.IPlatformClientEventService;
import nx.pingwheel.common.resource.LanguageUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import static nx.pingwheel.common.CommonClient.Game;

public class InputUtils {
	InputUtils() {}

	private static final String SETTINGS_CATEGORY = LanguageUtils.keyOf("key.category", "name");
	public static final KeyMapping KEY_BINDING_PING = new KeyMapping(LanguageUtils.keyOf("key", "ping_location"), InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_5, SETTINGS_CATEGORY);
	public static final @NotNull WheelClickKeyMapping KEY_BINDING_WHEEL_LEFT_CLICK = IPlatformClientEventService.INSTANCE
		.createWheelClickMapping(LanguageUtils.keyOf("key", "wheel_left_click"), SETTINGS_CATEGORY);
	public static final KeyMapping KEY_BINDING_TOGGLE_MARK_TRANSPARENT_BLOCKS = new KeyMapping(
		LanguageUtils.keyOf("key", "toggle_mark_transparent_blocks"),
		InputConstants.Type.KEYSYM,
		InputConstants.UNKNOWN.getValue(),
		SETTINGS_CATEGORY);
	public static final KeyMapping KEY_BINDING_TOGGLE_MARK_BLACKLISTED_TARGETS = new KeyMapping(
		LanguageUtils.keyOf("key", "toggle_mark_blacklisted_targets"),
		InputConstants.Type.KEYSYM,
		InputConstants.UNKNOWN.getValue(),
		SETTINGS_CATEGORY);
	public static final KeyMapping KEY_BINDING_TOGGLE_MARK_FLUIDS = new KeyMapping(
		LanguageUtils.keyOf("key", "toggle_mark_fluids"),
		InputConstants.Type.KEYSYM,
		InputConstants.UNKNOWN.getValue(),
		SETTINGS_CATEGORY);
	public static final KeyMapping KEY_BINDING_SETTINGS = new KeyMapping(LanguageUtils.keyOf("key", "open_settings"), InputConstants.Type.KEYSYM, -1, SETTINGS_CATEGORY);

	/** The physical key and armed state of the current claimed hold. */
	private static final ClaimedInputState<ClaimedKey> PING_INPUT_STATE = new ClaimedInputState<>();

	/**
	 * Claims one raw {@link KeyMapping#click(InputConstants.Key)} edge.
	 *
	 * <p>For a dedicated binding only the custom mapping is consumed. When the
	 * mapping is shared with vanilla pick-item, the established MISS or
	 * non-creative ENTITY cases consume one queued click from both mappings and
	 * claim if either mapping received the raw event; in all other cases the
	 * vanilla click remains queued.
	 */
	public static boolean claimPingClick(@Nullable InputConstants.Key rawKey) {
		if (rawKey == null || !matchesPingBinding(rawKey)) {
			return false;
		}

		if (Game == null || Game.options == null) {
			return false;
		}

		boolean sharedWithPick = KEY_BINDING_PING.same(Game.options.keyPickItem);
		boolean currentlyEligible = !sharedWithPick || isSharedPickEligible();
		PingClickArbitration.Plan plan = PingClickArbitration.plan(sharedWithPick, currentlyEligible);

		// The plan is decided before either counter is consumed.  A shared
		// eligible event drains both counters and claims if either mapping got the
		// raw edge; an ineligible event deliberately leaves Pick Block untouched.
		boolean pickConsumed = plan.consumePick() && Game.options.keyPickItem.consumeClick();
		boolean customConsumed = plan.consumeCustom() && KEY_BINDING_PING.consumeClick();

		// Some loader input maps can expose the same physical edge through more
		// than one mapping entry. Drain the counters for each callback, but only
		// the first callback may arm one physical hold; otherwise a shared binding
		// would start two interactions for one press.
		return plan.claims(pickConsumed, customConsumed) && PING_INPUT_STATE.tryArm(ClaimedKey.from(rawKey));
	}

	/** Applies the persistent toggles matching a claimed physical press. */
	public static void handleTogglePress(InputConstants.Key rawKey) {
		boolean transparentBinding = matches(KEY_BINDING_TOGGLE_MARK_TRANSPARENT_BLOCKS, rawKey);
		boolean blacklistedBinding = matches(KEY_BINDING_TOGGLE_MARK_BLACKLISTED_TARGETS, rawKey);
		boolean fluidsBinding = matches(KEY_BINDING_TOGGLE_MARK_FLUIDS, rawKey);
		if (!(transparentBinding || blacklistedBinding || fluidsBinding)) {
			return;
		}

		long eventTimeMillis = monotonicMillis();
		if (transparentBinding) {
			toggleMarkTransparentBlocks(eventTimeMillis);
		}
		if (blacklistedBinding) {
			toggleMarkBlacklistedTargets(eventTimeMillis);
		}
		if (fluidsBinding) {
			toggleMarkFluids(eventTimeMillis);
		}
	}

	/** All three loaders save the primary key name separately from any modifier or context. */
	public static boolean wheelClickConflictsWithPing() {
		return !KEY_BINDING_PING.isUnbound() && !KEY_BINDING_WHEEL_LEFT_CLICK.isUnbound()
			&& KEY_BINDING_PING.saveString().equals(KEY_BINDING_WHEEL_LEFT_CLICK.saveString());
	}

	static boolean matches(@NotNull KeyMapping mapping, InputConstants.@NotNull Key rawKey) {
		return switch (rawKey.getType()) {
			case MOUSE -> mapping.matchesMouse(rawKey.getValue());
			case KEYSYM -> mapping.matches(rawKey.getValue(), InputConstants.UNKNOWN.getValue());
			case SCANCODE -> mapping.matches(InputConstants.UNKNOWN.getValue(), rawKey.getValue());
		};
	}

	private static void toggleMarkTransparentBlocks(long eventTimeMillis) {
		final ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setMarkTransparentBlocks(!config.isMarkTransparentBlocks());
		ClientConfig.HANDLER.saveSafely();
		SelectionToggleNoticeState.INSTANCE.show(
			SelectionToggleNoticeState.Kind.MARK_TRANSPARENT_BLOCKS,
			config.isMarkTransparentBlocks(),
			eventTimeMillis);
	}

	/** A committed local selector action shares persistence and feedback with hotkey toggles. */
	public static void applySelectorToggle(nx.pingwheel.common.client.spatial.SelectorIntent.CaptureToggle toggle,
		long eventTimeMillis) {
		switch (java.util.Objects.requireNonNull(toggle)) {
			case FLUIDS -> toggleMarkFluids(eventTimeMillis);
			case ENTITY_BLACKLIST -> toggleMarkBlacklistedTargets(eventTimeMillis);
			case TRANSPARENT_BLOCKS -> toggleMarkTransparentBlocks(eventTimeMillis);
		}
	}

	private static void toggleMarkBlacklistedTargets(long eventTimeMillis) {
		final ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setMarkBlacklistedTargets(!config.isMarkBlacklistedTargets());
		ClientConfig.HANDLER.saveSafely();
		SelectionToggleNoticeState.INSTANCE.show(
			SelectionToggleNoticeState.Kind.MARK_BLACKLISTED_TARGETS,
			config.isMarkBlacklistedTargets(),
			eventTimeMillis);
	}

	private static void toggleMarkFluids(long eventTimeMillis) {
		final ClientConfig config = ClientConfig.HANDLER.getConfig();
		config.setMarkFluids(!config.isMarkFluids());
		ClientConfig.HANDLER.saveSafely();
		SelectionToggleNoticeState.INSTANCE.show(
			SelectionToggleNoticeState.Kind.MARK_FLUIDS,
			config.isMarkFluids(),
			eventTimeMillis);
	}

	private static long monotonicMillis() {
		return System.nanoTime() / 1_000_000L;
	}

	private static boolean isSharedPickEligible() {
		if (Game.player == null || Game.hitResult == null) {
			return false;
		}

		return Game.hitResult.getType() == HitResult.Type.MISS
			|| (!Game.player.isCreative() && Game.hitResult.getType() == HitResult.Type.ENTITY);
	}

	private static boolean matchesPingBinding(InputConstants.Key rawKey) {
		return switch (rawKey.getType()) {
			case MOUSE -> KEY_BINDING_PING.matchesMouse(rawKey.getValue());
			case KEYSYM -> KEY_BINDING_PING.matches(rawKey.getValue(), InputConstants.UNKNOWN.getValue());
			case SCANCODE -> KEY_BINDING_PING.matches(InputConstants.UNKNOWN.getValue(), rawKey.getValue());
		};
	}

	/** A failed wheel is no longer held; GLFW repeat clicks still belong to its original physical press. */
	public static void interruptPingInteraction() {
		PING_INPUT_STATE.interrupt();
	}

	/** Observes a raw mapping state transition and claims only the matching release. */
	public static boolean observeKeyState(@Nullable InputConstants.Key rawKey, boolean isDown) {
		return PING_INPUT_STATE.observe(
			rawKey == null ? null : ClaimedKey.from(rawKey),
			isDown);
	}

	/**
	 * Reports the held state of the ping key.
	 *
	 * <p>The state is event-driven. It is deliberately not re-gated by the
	 * current hit result, creative mode, or the currently configured binding:
	 * those were arbitrated at the press edge, and a mid-hold camera change or
	 * rebinding must not fake a release.
	 */
	public static boolean isPingHotkeyDown() {
		return PING_INPUT_STATE.isArmed();
	}

	/**
	 * Disarms the ping interaction without touching the raw key state.
	 *
	 * <p>Called at a screen boundary, when leaving a server, or when Minecraft
	 * releases all mappings (for example on focus loss), so a held key cannot
	 * leak into the next connection or screen. The raw Minecraft mapping state is
	 * owned by {@link KeyMapping}; only this custom claim is cleared here.
	 */
	public static void resetPingInteraction() {
		PING_INPUT_STATE.reset();
	}

	/** Value identity avoids depending on loader-specific Key object interning. */
	private record ClaimedKey(InputConstants.Type type, int value) {
		private static ClaimedKey from(InputConstants.Key key) {
			return new ClaimedKey(key.getType(), key.getValue());
		}
	}
}
