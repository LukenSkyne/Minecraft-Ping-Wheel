package nx.pingwheel.common.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import nx.pingwheel.common.CommonClient;
import nx.pingwheel.common.util.InputUtils;
import nx.pingwheel.common.util.ToggleInputState;
import nx.pingwheel.common.util.WheelClickInput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the physical action and screen origin before vanilla's GUI dispatch. */
@Mixin(KeyboardHandler.class)
@NotNullByDefault
public abstract class KeyboardHandlerMixin {
	@Shadow @Final private Minecraft minecraft;
	@Unique private final ToggleInputState pingforit$toggleInput = new ToggleInputState();

	@Inject(method = "keyPress(JIIII)V", at = @At("HEAD"), cancellable = true)
	private void pingforit$beginInput(long window, int key, int scancode, int action, int modifiers,
		@NotNull CallbackInfo callback) {
		boolean activeWindow = window == minecraft.getWindow().getWindow() && minecraft.isWindowActive();
		pingforit$toggleInput.beginCallback(action, activeWindow, minecraft.screen != null);
		@NotNull WheelClickInput wheelClicks = CommonClient.INSTANCE.wheelClicks;
		boolean vanillaF3Down = activeWindow && window != 0 && action == GLFW.GLFW_PRESS && key == GLFW.GLFW_KEY_ESCAPE
			&& !wheelClicks.hasActiveKeyClaim(window, key) && InputConstants.isKeyDown(window, GLFW.GLFW_KEY_F3);
		if (wheelClicks.keyboard(window, key, scancode, action, vanillaF3Down)) callback.cancel();
	}

	@ModifyArg(method = "keyPress(JIIII)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/KeyMapping;click(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V"))
	private InputConstants.Key pingforit$claimToggleInput(InputConstants.Key key) {
		if (pingforit$toggleInput.claimMappingClick(minecraft.screen != null)) InputUtils.handleTogglePress(key);
		return key;
	}
}
