package nx.pingwheel.common.util;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** Client-thread ownership of native callbacks, independent of how long the wheel stays open. */
@NotNullByDefault
public final class WheelClickInput {
	@NotNullByDefault
	private record Press(long window, InputConstants.@NotNull Type type, int value) {}

	/** Polled before client bootstrap and potentially from other threads. Only native callbacks write. */
	@NotNullByDefault
	public static final class Claims {
		public static final @NotNull Claims CLIENT = new Claims();
		private final @NotNull Map<@NotNull Press, @NotNull Boolean> consumed = new ConcurrentHashMap<>();

		public boolean suppressKeyPoll(long window, int key) {
			// Never resolve or intern a Minecraft key on a polling thread.
			return !consumed.isEmpty() && consumed.containsKey(new Press(window, InputConstants.Type.KEYSYM, key));
		}
	}

	private final @NotNull Predicate<InputConstants.@NotNull Key> matches;
	private final @NotNull LongPredicate click;
	private final @NotNull LongPredicate escape;
	private final @NotNull Claims claims;

	public WheelClickInput(@NotNull Predicate<InputConstants.@NotNull Key> matches, @NotNull LongPredicate click) {
		this(new Claims(), matches, click);
	}

	public WheelClickInput(@NotNull Claims claims, @NotNull Predicate<InputConstants.@NotNull Key> matches,
		@NotNull LongPredicate click) {
		this(claims, matches, click, window -> false);
	}

	public WheelClickInput(@NotNull Claims claims, @NotNull Predicate<InputConstants.@NotNull Key> matches,
		@NotNull LongPredicate click, @NotNull LongPredicate escape) {
		this.claims = claims;
		this.matches = matches;
		this.click = click;
		this.escape = escape;
	}

	public boolean keyboard(long window, int key, int scanCode, int action) {
		return keyboard(window, key, scanCode, action, false);
	}

	public boolean keyboard(long window, int key, int scanCode, int action, boolean vanillaF3Down) {
		InputConstants.@NotNull Key physical = InputConstants.getKey(key, scanCode);
		return handle(new Press(window, physical.getType(), physical.getValue()), physical, action, vanillaF3Down);
	}

	/** Reset claims still mask polls and late releases, but cannot own a fresh press. */
	public boolean hasActiveKeyClaim(long window, int key) {
		return Boolean.TRUE.equals(claims.consumed.get(new Press(window, InputConstants.Type.KEYSYM, key)));
	}

	/** Filter the callback argument before either the wheel or vanilla normalizes a macOS click. */
	public int mouseModifiers(long window, int button, int action, int modifiers, boolean macOS) {
		return mouseModifiers(window, button, action, modifiers, macOS,
			key -> GLFW.glfwGetKey(window, key) == GLFW.GLFW_PRESS);
	}

	int mouseModifiers(long window, int button, int action, int modifiers, boolean macOS, @NotNull IntPredicate held) {
		if (action != GLFW.GLFW_PRESS || !macControlClick(button, modifiers, macOS)) return modifiers;
		// GLFW reports both Controls as one bit. Claims, not masked isKeyDown polls, identify the consumed side.
		boolean leftClaimed = suppressKeyPoll(window, GLFW.GLFW_KEY_LEFT_CONTROL);
		boolean rightClaimed = suppressKeyPoll(window, GLFW.GLFW_KEY_RIGHT_CONTROL);
		if (!leftClaimed && !rightClaimed) return modifiers;
		if (!leftClaimed && held.test(GLFW.GLFW_KEY_LEFT_CONTROL)) return modifiers;
		if (!rightClaimed && held.test(GLFW.GLFW_KEY_RIGHT_CONTROL)) return modifiers;
		return modifiers & ~GLFW.GLFW_MOD_CONTROL;
	}

	private static boolean macControlClick(int button, int modifiers, boolean macOS) {
		return macOS && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
	}

	public boolean mouse(long window, int button, int action, int effectiveModifiers, boolean macOS) {
		// Match vanilla's Ctrl-click, but pair by the original button even if Ctrl comes up first.
		// Consuming both edges before vanilla also leaves its fake-right and touch depth balanced.
		boolean right = macControlClick(button, effectiveModifiers, macOS);
		InputConstants.@NotNull Key physical = InputConstants.Type.MOUSE.getOrCreate(button);
		return handle(new Press(window, InputConstants.Type.MOUSE, button),
			right ? InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT) : physical, action, false);
	}

	private boolean handle(@NotNull Press press, InputConstants.@NotNull Key mapped, int action, boolean vanillaF3Down) {
		@NotNull Map<@NotNull Press, @NotNull Boolean> consumed = claims.consumed;
		if (action == GLFW.GLFW_RELEASE) return consumed.remove(press) != null;
		@Nullable Boolean down = consumed.get(press);
		if (action != GLFW.GLFW_PRESS) return down != null;
		if (Boolean.TRUE.equals(down)) return true;
		if (down != null) consumed.remove(press);
		if (press.type() == InputConstants.Type.KEYSYM && press.value() == GLFW.GLFW_KEY_ESCAPE) {
			if (vanillaF3Down) return false;
			if (claim(press, escape)) return true;
		}
		return matches.test(mapped) && claim(press, click);
	}

	private boolean claim(@NotNull Press press, @NotNull LongPredicate callback) {
		// Closing the wheel can synchronously grab the mouse and poll held keys via KeyMapping.setAll.
		claims.consumed.put(press, true);
		boolean claimed = false;
		try {
			claimed = callback.test(press.window());
			return claimed;
		} finally {
			if (!claimed) claims.consumed.remove(press);
		}
	}

	public boolean suppressKeyPoll(long window, int key) {
		return claims.suppressKeyPoll(window, key);
	}

	/** Still swallow a late repeat/release, but a missed release across focus loss cannot eat the next press. */
	public void reset() {
		claims.consumed.replaceAll((press, down) -> false);
	}
}
