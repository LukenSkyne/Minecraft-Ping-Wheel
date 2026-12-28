package nx.pingwheel.common.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import nx.pingwheel.common.util.WheelClickInput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Re-grab, modifier and debug shortcuts poll held keys independently of keyboard callbacks. */
@Mixin(InputConstants.class)
@NotNullByDefault
public abstract class InputConstantsMixin {
	@Inject(method = "isKeyDown(JI)Z", at = @At("HEAD"), cancellable = true)
	private static void pingforit$maskWheelKey(long window, int key, @NotNull CallbackInfoReturnable<@NotNull Boolean> result) {
		if (WheelClickInput.Claims.CLIENT.suppressKeyPoll(window, key)) result.setReturnValue(false);
	}
}
