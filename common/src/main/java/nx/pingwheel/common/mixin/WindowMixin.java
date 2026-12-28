package nx.pingwheel.common.mixin;

import com.mojang.blaze3d.platform.Window;
import nx.pingwheel.common.CommonClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe both boundaries before vanilla forwards entry, and focus loss after it publishes window state. */
@NotNullByDefault
@Mixin(Window.class)
public abstract class WindowMixin {
	@Inject(method = "onEnter(JZ)V", at = @At("HEAD"))
	private void pingforit$cursorBoundary(long window, boolean entered, @NotNull CallbackInfo callback) {
		CommonClient.INSTANCE.onMouseCursorBoundary(window, entered);
	}

	@Inject(method = "onFocus(JZ)V", at = @At("TAIL"))
	private void pingforit$focusChanged(long window, boolean focused, @NotNull CallbackInfo callback) {
		if (!focused) CommonClient.INSTANCE.onMouseWindowFocusLost(window);
	}
}
