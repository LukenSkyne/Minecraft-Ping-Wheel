package nx.pingwheel.fabric.mixin.input;

import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import nx.pingwheel.common.util.InputUtils;
import nx.pingwheel.common.util.WheelClickKeyMapping;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.injection.Redirect;

import static org.junit.jupiter.api.Assertions.*;

/** Exercise both actual redirect handlers without requiring a running Mixin environment. */
@NotNullByDefault
class PassiveWheelClickMixinTest extends PassiveWheelClickMixin {
	@Test void constructionAndRebindNeverReplaceAttackOrAnotherPhysicalMapping() throws Exception {
		@NotNull WheelClickKeyMapping wheel = InputUtils.KEY_BINDING_WHEEL_LEFT_CLICK;
		@NotNull KeyMapping attack = new KeyMapping("test.attack", InputConstants.Type.MOUSE,
			GLFW.GLFW_MOUSE_BUTTON_LEFT, KeyMapping.CATEGORY_GAMEPLAY);
		@NotNull KeyMapping other = new KeyMapping("test.other", GLFW.GLFW_KEY_W, KeyMapping.CATEGORY_MOVEMENT);
		@NotNull Set<@NotNull String> sites = new HashSet<>();
		for (@NotNull Method handler : PassiveWheelClickMixin.class.getDeclaredMethods()) {
			@Nullable Redirect redirect = handler.getAnnotation(Redirect.class);
			if (redirect == null) continue;
			assertEquals("Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", redirect.at().target());
			assertTrue(sites.add(redirect.method()[0]));
			if (redirect.method()[0].startsWith("<init>")) {
				assertEquals(1, redirect.at().ordinal(), "leave the first put (name registration) intact");
			}
			handler.setAccessible(true);
			@NotNull Map<InputConstants.@NotNull Key, @NotNull KeyMapping> physical = new HashMap<>();
			for (@NotNull KeyMapping ordinary : List.of(attack, other)) {
				InputConstants.@NotNull Key key = ordinary.getDefaultKey();
				wheel.setKey(key);
				try {
					handler.invoke(this, physical, key, ordinary);
					handler.invoke(this, physical, key, wheel);
					assertSame(ordinary, physical.get(key));
					assertTrue(wheel.matchesWheelClick(key));
				} finally {
					wheel.setKey(wheel.getDefaultKey());
				}
			}
		}
		assertEquals(Set.of("<init>(Ljava/lang/String;Lcom/mojang/blaze3d/platform/InputConstants$Type;ILjava/lang/String;)V",
			"resetMapping()V"), sites);
	}
}
