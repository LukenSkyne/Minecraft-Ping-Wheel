package nx.pingwheel.fabric.mixin.input;

import java.util.Map;
import net.minecraft.client.KeyMapping;
import nx.pingwheel.common.util.WheelClickKeyMapping;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Fabric's vanilla physical-key table has only one slot per key, including Attack. */
@Mixin(KeyMapping.class)
@NotNullByDefault
public abstract class PassiveWheelClickMixin {
	// The first put registers the name for Controls and key components. Leave it intact.
	@Redirect(method = "<init>(Ljava/lang/String;Lcom/mojang/blaze3d/platform/InputConstants$Type;ILjava/lang/String;)V",
		at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
			ordinal = 1, remap = false))
	private @Nullable Object pingforit$registerPhysicalKey(@NotNull Map<@NotNull Object, @NotNull Object> map,
		@NotNull Object key, @NotNull Object mapping) {
		return pingforit$putPhysicalKey(map, key, mapping);
	}

	@Redirect(method = "resetMapping()V", at = @At(value = "INVOKE",
		target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", remap = false))
	private static @Nullable Object pingforit$putPhysicalKey(@NotNull Map<@NotNull Object, @NotNull Object> map,
		@NotNull Object key, @NotNull Object mapping) {
		return mapping instanceof WheelClickKeyMapping ? null : map.put(key, mapping);
	}
}
