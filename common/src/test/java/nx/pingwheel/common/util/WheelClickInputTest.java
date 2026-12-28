package nx.pingwheel.common.util;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntPredicate;
import net.minecraft.client.KeyMapping;
import nx.pingwheel.common.platform.IPlatformClientEventService;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

@NotNullByDefault
public class WheelClickInputTest {
	/** Use the common mapping factory without booting a loader or registering game events. */
	@NotNullByDefault
	public static final class ClientEvents implements IPlatformClientEventService {
		@Override public void registerTickStartEvent(@NotNull Runnable callback) {}
		@Override public void registerJoinServerEvent(@NotNull Runnable callback) {}
		@Override public void registerLeaveServerEvent(@NotNull Runnable callback) {}
	}

	private static final long WINDOW = 37;
	private final @NotNull WheelClickKeyMapping mapping = new WheelClickKeyMapping("test.wheel", "test.category");
	private final @NotNull WheelClickInput input = new WheelClickInput(mapping::matchesWheelClick, this::press);
	private boolean ownsWheel;
	private int attempts;
	private boolean polledDuringClick;

	private boolean press(long window) {
		attempts++;
		polledDuringClick = input.suppressKeyPoll(window, GLFW_KEY_W);
		return window == WINDOW && ownsWheel;
	}

	@Test void attackAndMouseBoundPingReleaseStayNativeUntilTheirOwnPressWasClaimed() {
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, 0, false));
		ownsWheel = true;
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, 0, false));
		assertTrue(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, 0, false));
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_5, GLFW_RELEASE, 0, false));
		assertFalse(input.mouse(WINDOW + 1, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, 0, false));
		ownsWheel = false;
		assertTrue(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, 0, false));
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, 0, false));
		assertEquals(3, attempts);
	}

	@Test void synchronousRegrabIsMaskedOnlyForTheClaimedKeyboardSequenceEvenAfterARebind() {
		mapping.setKey(InputConstants.getKey(GLFW_KEY_W, 17));
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_W, 17, GLFW_PRESS));
		assertFalse(input.suppressKeyPoll(WINDOW, GLFW_KEY_W), "rejected provisional claim must roll back");
		mapping.setDown(true);
		assertFalse(mapping.isDown(), "polling an ordinary held key cannot arm the passive wheel binding");
		ownsWheel = true;
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_W, 17, GLFW_REPEAT));
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_W, 17, GLFW_RELEASE));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_W, 17, GLFW_PRESS));
		assertTrue(polledDuringClick, "the callback can close the wheel and run setAll before returning");
		assertTrue(input.suppressKeyPoll(WINDOW, GLFW_KEY_W));
		assertFalse(input.suppressKeyPoll(WINDOW + 1, GLFW_KEY_W));
		assertFalse(input.suppressKeyPoll(WINDOW, GLFW_KEY_A));
		mapping.setKey(InputConstants.UNKNOWN);
		ownsWheel = false;
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_W, 17, GLFW_REPEAT));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_W, 17, GLFW_RELEASE));
		assertFalse(input.suppressKeyPoll(WINDOW, GLFW_KEY_W));
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_W, 17, GLFW_PRESS));
		assertEquals(2, attempts);
	}

	@Test void scanCodeIsDistinctFromAKeySymbolAndResetCannotStrandAConsumedPress() {
		mapping.setKey(InputConstants.getKey(GLFW_KEY_UNKNOWN, GLFW_KEY_W));
		ownsWheel = true;
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_W, GLFW_KEY_W, GLFW_PRESS));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_UNKNOWN, GLFW_KEY_W, GLFW_PRESS));
		assertFalse(input.suppressKeyPoll(WINDOW, GLFW_KEY_W));
		input.reset();
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_UNKNOWN, GLFW_KEY_W, GLFW_REPEAT));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_UNKNOWN, GLFW_KEY_W, GLFW_RELEASE));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_UNKNOWN, GLFW_KEY_W, GLFW_PRESS));
		input.reset(); // A lost release on focus loss must not suppress a new press outside the wheel.
		ownsWheel = false;
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_UNKNOWN, GLFW_KEY_W, GLFW_PRESS));
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_UNKNOWN, GLFW_KEY_W, GLFW_RELEASE));
		assertEquals(3, attempts);
	}

	@Test void nativePollCannotSeeConsumedShiftOrF3UntilEachPhysicalRelease() {
		WheelClickInput.@NotNull Claims nativeKeys = WheelClickInput.Claims.CLIENT;
		@NotNull WheelClickInput bridge = new WheelClickInput(nativeKeys, mapping::matchesWheelClick, this::press);
		mapping.setKey(InputConstants.getKey(GLFW_KEY_LEFT_SHIFT, 42));
		assertFalse(bridge.keyboard(WINDOW, GLFW_KEY_LEFT_SHIFT, 42, GLFW_PRESS));
		assertFalse(nativeKeys.suppressKeyPoll(WINDOW, GLFW_KEY_LEFT_SHIFT));
		assertFalse(bridge.keyboard(WINDOW, GLFW_KEY_LEFT_SHIFT, 42, GLFW_RELEASE));
		ownsWheel = true;
		try {
			assertTrue(bridge.keyboard(WINDOW, GLFW_KEY_LEFT_SHIFT, 42, GLFW_PRESS));
			mapping.setKey(InputConstants.getKey(GLFW_KEY_F3, 61));
			assertTrue(bridge.keyboard(WINDOW, GLFW_KEY_F3, 61, GLFW_PRESS));
			ownsWheel = false;
			assertTrue(CompletableFuture.supplyAsync(() -> nativeKeys.suppressKeyPoll(WINDOW, GLFW_KEY_LEFT_SHIFT)
				&& nativeKeys.suppressKeyPoll(WINDOW, GLFW_KEY_F3)).join());
			assertFalse(nativeKeys.suppressKeyPoll(WINDOW, GLFW_KEY_RIGHT_SHIFT));
			assertFalse(nativeKeys.suppressKeyPoll(WINDOW + 1, GLFW_KEY_F3));
			assertFalse(bridge.keyboard(WINDOW, GLFW_KEY_A, 30, GLFW_PRESS));
			assertTrue(bridge.keyboard(WINDOW, GLFW_KEY_F3, 61, GLFW_RELEASE));
			assertFalse(nativeKeys.suppressKeyPoll(WINDOW, GLFW_KEY_F3));
			assertTrue(nativeKeys.suppressKeyPoll(WINDOW, GLFW_KEY_LEFT_SHIFT));
			assertTrue(bridge.keyboard(WINDOW, GLFW_KEY_LEFT_SHIFT, 42, GLFW_RELEASE));
			assertFalse(nativeKeys.suppressKeyPoll(WINDOW, GLFW_KEY_LEFT_SHIFT));
		} finally {
			bridge.keyboard(WINDOW, GLFW_KEY_LEFT_SHIFT, 42, GLFW_RELEASE);
			bridge.keyboard(WINDOW, GLFW_KEY_F3, 61, GLFW_RELEASE);
		}
	}

	@Test void macControlClickMatchesRightButOwnsOnlyThePhysicalLeftButton() {
		ownsWheel = true;
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, GLFW_MOD_CONTROL, true));
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, 0, true));
		mapping.setKey(InputConstants.Type.MOUSE.getOrCreate(GLFW_MOUSE_BUTTON_RIGHT));
		assertTrue(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, GLFW_MOD_CONTROL, true));
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_RIGHT, GLFW_RELEASE, 0, true));
		assertTrue(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, 0, true));
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, GLFW_MOD_CONTROL, false));
		assertEquals(1, attempts);
	}

	@ParameterizedTest
	@ValueSource(ints = {GLFW_KEY_LEFT_CONTROL, GLFW_KEY_RIGHT_CONTROL})
	void macControlClaimSurvivesWheelCloseButAnUnclaimedOppositeControlStillMakesARightClick(int control) {
		int opposite = control == GLFW_KEY_LEFT_CONTROL ? GLFW_KEY_RIGHT_CONTROL : GLFW_KEY_LEFT_CONTROL;
		int otherFlags = GLFW_MOD_SHIFT | GLFW_MOD_ALT | GLFW_MOD_SUPER;
		int raw = GLFW_MOD_CONTROL | otherFlags;
		mapping.setKey(InputConstants.getKey(control, 0));
		ownsWheel = true;
		assertTrue(input.keyboard(WINDOW, control, 0, GLFW_PRESS));
		ownsWheel = false;

		int filtered = input.mouseModifiers(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, raw, true, key -> {
			assertEquals(opposite, key);
			return false;
		});
		assertEquals(otherFlags, filtered, "vanilla must still receive a left click after the wheel closes");
		mapping.setKey(InputConstants.Type.MOUSE.getOrCreate(GLFW_MOUSE_BUTTON_RIGHT));
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, filtered, true));
		assertEquals(1, attempts, "the wheel must not even try the right-button binding");
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, raw, true));

		ownsWheel = true;
		int bothHeld = input.mouseModifiers(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, raw, true, key -> key == opposite);
		assertEquals(raw, bothHeld);
		assertTrue(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, bothHeld, true));
		assertTrue(input.keyboard(WINDOW, control, 0, GLFW_RELEASE));
		assertFalse(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_RIGHT, GLFW_RELEASE, 0, true));
		assertTrue(input.mouse(WINDOW, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, 0, true));
	}

	@Test void macControlFilteringOnlyPollsForAnAmbiguousSameWindowLeftPress() {
		@NotNull IntPredicate noPoll = key -> fail("unexpected native key poll: " + key);
		int raw = GLFW_MOD_CONTROL | GLFW_MOD_SHIFT;
		int left = GLFW_MOUSE_BUTTON_LEFT;
		assertEquals(raw, input.mouseModifiers(WINDOW, left, GLFW_PRESS, raw, true, noPoll));
		ownsWheel = true;
		mapping.setKey(InputConstants.getKey(GLFW_KEY_LEFT_CONTROL, 0));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_LEFT_CONTROL, 0, GLFW_PRESS));
		assertEquals(raw, input.mouseModifiers(WINDOW + 1, left, GLFW_PRESS, raw, true, noPoll));
		assertEquals(raw, input.mouseModifiers(WINDOW, left, GLFW_PRESS, raw, false, noPoll));
		assertEquals(raw, input.mouseModifiers(WINDOW, GLFW_MOUSE_BUTTON_RIGHT, GLFW_PRESS, raw, true, noPoll));
		assertEquals(raw, input.mouseModifiers(WINDOW, left, GLFW_RELEASE, raw, true, noPoll));
		assertEquals(GLFW_MOD_SHIFT, input.mouseModifiers(WINDOW, left, GLFW_PRESS, GLFW_MOD_SHIFT, true, noPoll));

		mapping.setKey(InputConstants.getKey(GLFW_KEY_RIGHT_CONTROL, 0));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_RIGHT_CONTROL, 0, GLFW_PRESS));
		int filtered = input.mouseModifiers(WINDOW, left, GLFW_PRESS, raw, true, noPoll);
		assertEquals(GLFW_MOD_SHIFT, filtered);
		mapping.setKey(InputConstants.Type.MOUSE.getOrCreate(left));
		assertTrue(input.mouse(WINDOW, left, GLFW_PRESS, filtered, true));
		input.reset();
		ownsWheel = false;
		assertTrue(input.mouse(WINDOW, left, GLFW_RELEASE, raw, true));
		assertTrue(input.keyboard(WINDOW, GLFW_KEY_RIGHT_CONTROL, 0, GLFW_RELEASE));
		assertFalse(input.keyboard(WINDOW, GLFW_KEY_LEFT_CONTROL, 0, GLFW_PRESS), "fresh press after a missed release");
		assertEquals(raw, input.mouseModifiers(WINDOW, left, GLFW_PRESS, raw, true, noPoll));
	}

	@Test void conflictsFollowRebindingAndRequireTwoBoundPrimaryKeysOfTheSameType() {
		@NotNull KeyMapping ping = InputUtils.KEY_BINDING_PING;
		@NotNull WheelClickKeyMapping wheel = InputUtils.KEY_BINDING_WHEEL_LEFT_CLICK;
		InputConstants.@NotNull Key previousPing = InputConstants.getKey(ping.saveString());
		InputConstants.@NotNull Key previousWheel = InputConstants.getKey(wheel.saveString());
		try {
			ping.setKey(InputConstants.UNKNOWN);
			wheel.setKey(InputConstants.UNKNOWN);
			assertFalse(InputUtils.wheelClickConflictsWithPing());
			ping.setKey(InputConstants.getKey(GLFW_KEY_W, 17));
			wheel.setKey(InputConstants.getKey(GLFW_KEY_UNKNOWN, GLFW_KEY_W));
			assertFalse(InputUtils.wheelClickConflictsWithPing());
			wheel.setKey(InputConstants.getKey(GLFW_KEY_W, 17));
			assertTrue(InputUtils.wheelClickConflictsWithPing());
			wheel.setKey(wheel.getDefaultKey());
			assertFalse(InputUtils.wheelClickConflictsWithPing());
			ping.setKey(InputConstants.Type.MOUSE.getOrCreate(GLFW_MOUSE_BUTTON_LEFT));
			assertTrue(InputUtils.wheelClickConflictsWithPing());
		} finally {
			ping.setKey(previousPing);
			wheel.setKey(previousWheel);
		}
	}
}
