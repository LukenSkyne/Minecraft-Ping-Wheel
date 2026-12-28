package nx.pingwheel.forge.platform;

import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Method;
import net.minecraftforge.client.extensions.IForgeKeyMapping;
import nx.pingwheel.common.util.InputUtils;
import nx.pingwheel.common.util.WheelClickKeyMapping;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import static org.junit.jupiter.api.Assertions.*;

@NotNullByDefault
class WheelClickMappingTest {
	@Test void nativeLookupNeverClaimsTheWheelEvenWhenItSharesAnOrdinaryBinding() throws Exception {
		@NotNull WheelClickKeyMapping wheel = InputUtils.KEY_BINDING_WHEEL_LEFT_CLICK;
		// :forge:test puts vanilla KeyMapping first. Invoke the adapter's override directly there,
		// and exercise the inherited Forge matcher too on the patched native classpath.
		@NotNull Method active = wheel.getClass().getDeclaredMethod("isActiveAndMatches", InputConstants.Key.class);
		active.setAccessible(true);
		InputConstants.@NotNull Key left = InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		assertEquals(false, active.invoke(wheel, left));
		try {
			InputConstants.@NotNull Key keyboard = InputConstants.getKey(GLFW.GLFW_KEY_W, 17);
			wheel.setKey(keyboard);
			assertTrue(wheel.matches(GLFW.GLFW_KEY_W, 17));
			assertEquals(false, active.invoke(wheel, keyboard));
			if (IForgeKeyMapping.class.isInstance(wheel)) {
				assertTrue(wheel.matchesWheelClick(keyboard));
				assertFalse(wheel.matchesWheelClick(left));
			}
		} finally {
			wheel.setKey(wheel.getDefaultKey());
		}
	}
}
