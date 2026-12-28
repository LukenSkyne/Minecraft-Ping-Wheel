package nx.pingwheel.neoforge.platform;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyModifier;
import nx.pingwheel.common.util.InputUtils;
import nx.pingwheel.common.util.WheelClickKeyMapping;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import static org.junit.jupiter.api.Assertions.*;

@NotNullByDefault
class WheelClickMappingTest {
	@Test void nativeLookupStaysPassiveAndModifiersDoNotHideAPrimaryKeyConflict() {
		@NotNull WheelClickKeyMapping wheel = InputUtils.KEY_BINDING_WHEEL_LEFT_CLICK;
		@NotNull KeyMapping ping = InputUtils.KEY_BINDING_PING;
		InputConstants.@NotNull Key left = InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		assertFalse(wheel.isActiveAndMatches(left));
		assertTrue(wheel.matchesWheelClick(left));
		try {
			InputConstants.@NotNull Key keyboard = InputConstants.getKey(GLFW.GLFW_KEY_W, 17);
			wheel.setKeyModifierAndCode(KeyModifier.SHIFT, keyboard);
			ping.setKeyModifierAndCode(KeyModifier.CONTROL, keyboard);
			assertFalse(wheel.isActiveAndMatches(keyboard));
			assertFalse(wheel.matchesWheelClick(left));
			assertTrue(InputUtils.wheelClickConflictsWithPing());
		} finally {
			wheel.setToDefault();
			ping.setToDefault();
		}
	}
}
