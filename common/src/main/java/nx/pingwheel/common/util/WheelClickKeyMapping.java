package nx.pingwheel.common.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.lwjgl.glfw.GLFW;

/** Native Controls and options storage, but only the wheel may act on this binding. */
@NotNullByDefault
public class WheelClickKeyMapping extends KeyMapping {
	public WheelClickKeyMapping(@NotNull String name, @NotNull String category) {
		super(name, InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_LEFT, category);
	}

	public boolean matchesWheelClick(InputConstants.@NotNull Key key) {
		return !isUnbound() && InputUtils.matches(this, key);
	}

	// setAll polls the name registry, but this passive binding won't receive a native release.
	@Override public void setDown(boolean down) {}
}
