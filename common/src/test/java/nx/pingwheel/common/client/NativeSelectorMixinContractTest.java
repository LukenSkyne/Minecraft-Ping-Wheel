package nx.pingwheel.common.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import nx.pingwheel.common.CommonClient;
import nx.pingwheel.common.mixin.InputConstantsMixin;
import nx.pingwheel.common.mixin.KeyMappingMixin;
import nx.pingwheel.common.mixin.KeyboardHandlerMixin;
import nx.pingwheel.common.mixin.MouseHandlerMixin;
import nx.pingwheel.common.mixin.WindowMixin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import static org.junit.jupiter.api.Assertions.*;

/** Checks real mapped callback ABI and effective registration, not a live Mixin transformation. */
class NativeSelectorMixinContractTest {
	@Test void absoluteMoveAndRawScrollHooksMatchPrivateMinecraftCallbacks() throws Exception {
		ClassNode bridge = new ClassNode();
		try (var bytes = MouseHandlerMixin.class.getResourceAsStream("MouseHandlerMixin.class")) {
			assertNotNull(bytes); new ClassReader(bytes).accept(bridge, 0);
		}
		for (String callback : List.of("onMove", "onScroll")) {
			var method = MouseHandler.class.getDeclaredMethod(callback, long.class, double.class, double.class);
			assertTrue(Modifier.isPrivate(method.getModifiers())); assertEquals(void.class, method.getReturnType());
			var hook = bridge.methods.stream().filter(value -> value.name.equals("pingforit$selector" + (callback.equals("onMove") ? "Move" : "Scroll")))
				.findFirst().orElseThrow();
			assertEquals("(JDDLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", hook.desc);
			AnnotationNode inject = annotations(hook.visibleAnnotations, hook.invisibleAnnotations).stream()
				.filter(value -> value.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")).findFirst().orElseThrow();
			assertEquals(List.of(callback + "(JDD)V"), value(inject, "method"));
			var at = (AnnotationNode) ((List<?>) value(inject, "at")).getFirst();
			assertEquals(callback.equals("onMove") ? "TAIL" : "HEAD", value(at, "value"));
			assertEquals(callback.equals("onScroll") ? Boolean.TRUE : null, value(inject, "cancellable"), "vanilla absolute bookkeeping must not be cancelled");
		}
		for (String method : List.of("grabMouse", "releaseMouse", "cursorEntered", "setIgnoreFirstMove"))
			assertEquals(void.class, MouseHandler.class.getDeclaredMethod(method).getReturnType());
		for (@NotNull String field : List.of("accumulatedDX", "accumulatedDY", "xpos", "ypos")) {
			assertEquals(double.class, MouseHandler.class.getDeclaredField(field).getType());
			assertTrue(bridge.fields.stream().anyMatch(value -> value.name.equals(field) && value.desc.equals("D")));
		}
		for (@NotNull String coordinate : List.of("xpos", "ypos")) {
			@NotNull @Unmodifiable List<@NotNull String> writers = bridge.methods.stream()
				.filter(hook -> fieldReads(hook).stream().anyMatch(field -> field.getOpcode() == Opcodes.PUTFIELD
					&& field.owner.equals(bridge.name) && field.name.equals(coordinate)))
				.map(hook -> hook.name).toList();
			assertEquals(List.of("pingforit$syncAbsolutePosition"), writers,
				"only explicit system cursor synchronization may write vanilla's " + coordinate);
		}
		assertTrue(WheelMouseCapture.MouseState.class.isAssignableFrom(MouseHandlerMixin.class));
	}
	@Test void cursorEntryHookUsesOwnershipAwareDelegateWithoutCancellingVanillaIgnoreFirstMove() throws Exception {
		ClassNode bridge = readClass(MouseHandlerMixin.class, "MouseHandlerMixin.class");
		var entryHooks = bridge.methods.stream().filter(method -> annotations(method.visibleAnnotations, method.invisibleAnnotations).stream()
			.anyMatch(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")
				&& ((List<?>) value(annotation, "method")).contains("cursorEntered"))).toList();
		assertEquals(1, entryHooks.size()); var hook = entryHooks.getFirst();
		assertEquals("(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", hook.desc);
		var inject = annotations(hook.visibleAnnotations, hook.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")).findFirst().orElseThrow();
		assertEquals(List.of("cursorEntered"), value(inject, "method"));
		assertEquals("HEAD", value((AnnotationNode) ((List<?>) value(inject, "at")).getFirst(), "value"));
		assertNull(value(inject, "cancellable"), "vanilla must still set ignoreFirstMove");
		var calls = new ArrayList<MethodInsnNode>();
		for (var instruction : hook.instructions) if (instruction instanceof MethodInsnNode call) calls.add(call);
		assertTrue(calls.stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/client/ClientPingRuntime")
			&& call.name.equals("onMouseCursorEntered") && call.desc.equals("()V")));
		assertFalse(calls.stream().anyMatch(call -> call.name.equals("onMouseCaptureChanged")), "entry is not a capture reset");
		assertEquals(void.class, ClientPingRuntime.class.getDeclaredMethod("onMouseCursorEntered").getReturnType());
	}
	@Test void displayResizeAndRealGrabTransitionsUseSeparateSelectorResets() throws Exception {
		@NotNull ClassNode bridge = readClass(MouseHandlerMixin.class, "MouseHandlerMixin.class");
		@NotNull MethodNode resize = method(readClass(Minecraft.class, "Minecraft.class"), "resizeDisplay");
		assertTrue(calls(resize).stream().anyMatch(call -> call.owner.equals("net/minecraft/client/MouseHandler")
			&& call.name.equals("setIgnoreFirstMove") && call.desc.equals("()V")));
		@NotNull @Unmodifiable List<@NotNull MethodNode> resets = bridge.methods.stream()
			.filter(method -> annotations(method.visibleAnnotations, method.invisibleAnnotations).stream()
				.anyMatch(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")
					&& ((List<?>) value(annotation, "method")).contains("setIgnoreFirstMove"))).toList();
		assertEquals(1, resets.size());
		@NotNull MethodNode display = resets.getFirst();
		assertEquals("HEAD", atValue(display));
		assertNull(value(inject(display), "cancellable"));
		assertTrue(calls(display).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/client/ClientPingRuntime")
			&& call.name.equals("onMouseDisplayResized") && call.desc.equals("()V")));
		assertFalse(calls(display).stream().anyMatch(call -> call.name.equals("onMouseCaptureChanged")
			|| call.name.equals("rePrimeSelectorInput")), "display resize must not invalidate a stationary Wayland cursor");
		for (@NotNull String hook : List.of("pingforit$afterWarp", "pingforit$afterRelease")) {
			@NotNull MethodNode capture = method(bridge, hook);
			assertEquals(List.of(hook.equals("pingforit$afterWarp") ? "grabMouse" : "releaseMouse"), value(inject(capture), "method"));
			assertEquals("TAIL", atValue(capture));
			assertTrue(calls(capture).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/CommonClient")
				&& call.name.equals("onMouseCaptureChanged") && call.desc.equals("()V")));
		}
	}
	@Test void windowHooksObserveBothEntryEdgesAndPostVanillaFocusLossWithoutReplacingCallbacks() throws Exception {
		@NotNull ClassNode window = readClass(Window.class, "Window.class");
		@NotNull ClassNode bridge = readClass(WindowMixin.class, "WindowMixin.class");
		@NotNull AnnotationNode mixin = annotations(bridge.visibleAnnotations, bridge.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElseThrow();
		assertEquals(List.of(Type.getType(Window.class)), value(mixin, "value"));
		@NotNull ClassNode client = readClass(CommonClient.class, "CommonClient.class");
		for (@NotNull String name : List.of("onEnter", "onFocus")) {
			boolean entry = name.equals("onEnter");
			@NotNull MethodNode target = method(window, name);
			assertEquals("(JZ)V", target.desc);
			assertTrue(Modifier.isPrivate(target.access));
			assertTrue(calls(target).stream().anyMatch(call -> call.owner.equals("com/mojang/blaze3d/platform/WindowEventHandler")
				&& call.name.equals(entry ? "cursorEntered" : "setWindowActive") && call.desc.equals(entry ? "()V" : "(Z)V")));
			@NotNull MethodNode hook = method(bridge, entry ? "pingforit$cursorBoundary" : "pingforit$focusChanged");
			assertEquals("(JZLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", hook.desc);
			assertEquals(List.of(name + target.desc), value(inject(hook), "method"));
			assertEquals(entry ? "HEAD" : "TAIL", atValue(hook));
			assertNull(value(inject(hook), "cancellable"));
			@NotNull String delegate = entry ? "onMouseCursorBoundary" : "onMouseWindowFocusLost";
			@NotNull String descriptor = entry ? "(JZ)V" : "(J)V";
			assertTrue(calls(hook).stream().anyMatch(call -> call.owner.equals(client.name)
				&& call.name.equals(delegate) && call.desc.equals(descriptor)));
			assertTrue(calls(method(client, delegate)).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/client/ClientPingRuntime")
				&& call.name.equals(delegate) && call.desc.equals(descriptor)));
		}
		assertFalse(bridge.methods.stream().flatMap(hook -> calls(hook).stream()).anyMatch(call -> call.owner.equals("org/lwjgl/glfw/GLFW")
			&& (call.name.equals("glfwSetCursorEnterCallback") || call.name.equals("glfwSetWindowFocusCallback"))));
	}
	@Test void optionalEntryMoveCoversTheMiddleReturnOfTheThreeReturnVanillaVariant() throws Exception {
		@NotNull MethodNode entryMove = method(readClass(MouseHandlerMixin.class, "MouseHandlerMixin.class"), "pingforit$selectorEntryMove");
		assertEquals("(JDDLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", entryMove.desc);
		assertEquals(List.of("onMove(JDD)V"), value(inject(entryMove), "method"));
		assertEquals("RETURN", atValue(entryMove));
		assertEquals(1, value((AnnotationNode) ((List<?>) value(inject(entryMove), "at")).getFirst(), "ordinal"));
		assertEquals(0, value(inject(entryMove), "require"), "recompiled clients have a single shared return");
		assertNull(value(inject(entryMove), "cancellable"));
		assertTrue(calls(entryMove).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/CommonClient")
			&& call.name.equals("onMouseMove") && call.desc.equals("(JDD)V")));
	}
	@Test void grabRedirectCanSkipOnlyTheNativeWarpWhileRetainingVanillaGrabBookkeeping() throws Exception {
		@NotNull MethodNode grab = method(readClass(MouseHandler.class, "MouseHandler.class"), "grabMouse");
		assertEquals("()V", grab.desc);
		@NotNull String nativeTarget = "Lcom/mojang/blaze3d/platform/InputConstants;grabOrReleaseMouse(JIDD)V";
		assertEquals(1, calls(grab).stream().filter(call -> ("L" + call.owner + ";" + call.name + call.desc).equals(nativeTarget)).count());
		@NotNull MethodNode hook = method(readClass(MouseHandlerMixin.class, "MouseHandlerMixin.class"), "pingforit$restoreCursor");
		@NotNull AnnotationNode redirect = annotations(hook.visibleAnnotations, hook.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Redirect;")).findFirst().orElseThrow();
		assertEquals("(JIDD)V", hook.desc);
		assertEquals(List.of("grabMouse"), value(redirect, "method"));
		assertEquals(nativeTarget, value((AnnotationNode) value(redirect, "at"), "target"));
		assertTrue(calls(hook).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/client/WheelMouseCapture")
			&& call.name.equals("restoreWithoutWarp") && call.desc.equals("(JI)Z")));
		assertTrue(calls(hook).stream().anyMatch(call -> ("L" + call.owner + ";" + call.name + call.desc).equals(nativeTarget)));
	}
	@Test void releaseRedirectTargetsTheActualVanillaWarpThenModeCallAndGrabGuardKeepsRawPressDelivery() throws Exception {
		ClassNode vanilla = readClass(MouseHandler.class, "MouseHandler.class");
		ClassNode bridge = readClass(MouseHandlerMixin.class, "MouseHandlerMixin.class");
		var release = vanilla.methods.stream().filter(method -> method.name.equals("releaseMouse") && method.desc.equals("()V"))
			.findFirst().orElseThrow();
		var calls = new ArrayList<MethodInsnNode>();
		for (var instruction : release.instructions) if (instruction instanceof MethodInsnNode call
			&& call.owner.equals("com/mojang/blaze3d/platform/InputConstants") && call.name.equals("grabOrReleaseMouse")) calls.add(call);
		assertEquals(1, calls.size()); assertEquals("(JIDD)V", calls.getFirst().desc);
		var redirected = bridge.methods.stream().filter(method -> method.name.equals("pingforit$releaseCursor")).findFirst().orElseThrow();
		assertEquals("(JIDD)V", redirected.desc);
		var redirect = annotations(redirected.visibleAnnotations, redirected.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Redirect;")).findFirst().orElseThrow();
		assertEquals(List.of("releaseMouse"), value(redirect, "method"));
		var at = (AnnotationNode) value(redirect, "at");
		assertEquals("INVOKE", value(at, "value"));
		assertEquals("Lcom/mojang/blaze3d/platform/InputConstants;grabOrReleaseMouse(JIDD)V", value(at, "target"));

		ClassNode input = readClass(com.mojang.blaze3d.platform.InputConstants.class, "InputConstants.class");
		var modeAndWarp = input.methods.stream().filter(method -> method.name.equals("grabOrReleaseMouse")).findFirst().orElseThrow();
		var nativeCalls = new ArrayList<String>();
		for (var instruction : modeAndWarp.instructions) if (instruction instanceof MethodInsnNode call
			&& call.owner.equals("org/lwjgl/glfw/GLFW")) nativeCalls.add(call.name);
		assertEquals(List.of("glfwSetCursorPos", "glfwSetInputMode"), nativeCalls,
			"the scoped disabled release retains the actual 1.21.1 position-before-mode ordering");
		assertEquals(void.class, WheelMouseCapture.class.getDeclaredMethod("releaseCursor", long.class, int.class, double.class, double.class).getReturnType());
		for (String boundary : List.of("before", "after")) {
			var scopeHook = bridge.methods.stream().filter(method -> method.name.equals("pingforit$" + boundary + "Release")).findFirst().orElseThrow();
			var scopeInject = annotations(scopeHook.visibleAnnotations, scopeHook.invisibleAnnotations).stream()
				.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")).findFirst().orElseThrow();
			assertEquals(List.of("releaseMouse"), value(scopeInject, "method"));
			assertEquals(boundary.equals("before") ? "HEAD" : "TAIL", value((AnnotationNode) ((List<?>) value(scopeInject, "at")).getFirst(), "value"));
			assertTrue(java.util.stream.StreamSupport.stream(scopeHook.instructions.spliterator(), false)
				.anyMatch(instruction -> instruction instanceof MethodInsnNode call && call.owner.equals("nx/pingwheel/common/client/WheelMouseCapture")
					&& call.name.equals(boundary + "VanillaRelease")), "nested ordinary releases have their own call scope");
		}

		var guard = bridge.methods.stream().filter(method -> method.name.equals("pingforit$keepSelectorMouseFree")).findFirst().orElseThrow();
		var pressRedirect = annotations(guard.visibleAnnotations, guard.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Redirect;")).findFirst().orElseThrow();
		assertEquals(List.of("onPress(JIII)V"), value(pressRedirect, "method"));
		assertEquals("Lnet/minecraft/client/MouseHandler;grabMouse()V", value((AnnotationNode) value(pressRedirect, "at"), "target"));
		assertEquals("(Lnet/minecraft/client/MouseHandler;)V", guard.desc);
		var press = vanilla.methods.stream().filter(method -> method.name.equals("onPress") && method.desc.equals("(JIII)V"))
			.findFirst().orElseThrow();
		var pressCalls = new ArrayList<String>();
		for (var instruction : press.instructions) if (instruction instanceof MethodInsnNode call
			&& (call.owner.equals("net/minecraft/client/MouseHandler") && call.name.equals("grabMouse")
				|| call.owner.equals("net/minecraft/client/KeyMapping") && call.name.equals("set"))) pressCalls.add(call.name);
		assertEquals(List.of("grabMouse", "set"), pressCalls, "a vanilla auto-grab precedes raw key delivery");
	}

	@Test void regrabModifierAndDebugChecksShareTheGuardedNativeKeyPoll() throws Exception {
		@NotNull MethodNode poll = method(readClass(InputConstants.class, "InputConstants.class"), "isKeyDown");
		assertEquals("(JI)Z", poll.desc);
		assertTrue(Modifier.isStatic(poll.access));
		@NotNull ClassNode screen = readClass(Screen.class, "Screen.class");
		for (@NotNull MethodNode caller : List.of(method(readClass(KeyMapping.class, "KeyMapping.class"), "setAll"),
			method(readClass(KeyboardHandler.class, "KeyboardHandler.class"), "keyPress"),
			method(screen, "hasShiftDown"), method(screen, "hasControlDown"), method(screen, "hasAltDown"))) {
			assertTrue(calls(caller).stream().anyMatch(call -> call.owner.equals("com/mojang/blaze3d/platform/InputConstants")
				&& call.name.equals(poll.name) && call.desc.equals(poll.desc)), caller.name);
		}
		@NotNull MethodNode guard = method(readClass(InputConstantsMixin.class, "InputConstantsMixin.class"), "pingforit$maskWheelKey");
		assertEquals(List.of("isKeyDown(JI)Z"), value(inject(guard), "method"));
		assertEquals("HEAD", atValue(guard));
		assertEquals(Boolean.TRUE, value(inject(guard), "cancellable"));
		assertEquals("(JILorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V", guard.desc);
		assertTrue(Modifier.isStatic(guard.access));
		assertTrue(calls(guard).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/util/WheelClickInput$Claims")
			&& call.name.equals("suppressKeyPoll") && call.desc.equals("(JI)Z")));
	}

	@Test void unclaimedPressAndReleaseStillReachPing() throws Exception {
		@NotNull ClassNode bridge = readClass(KeyMappingMixin.class, "KeyMappingMixin.class");
		for (@NotNull String hook : List.of("pingforit$onClick", "pingforit$onSet")) {
			@NotNull MethodNode delivery = method(bridge, hook);
			assertEquals(List.of(hook.endsWith("Click") ? "click" : "set"), value(inject(delivery), "method"));
			assertEquals("TAIL", atValue(delivery));
			assertNull(value(inject(delivery), "cancellable"));
		}
	}

	@Test void selectionTogglesObserveThePhysicalActionAndPreserveTheNativeClickArgument() throws Exception {
		assertNativeToggleHooks(KeyboardHandler.class, KeyboardHandlerMixin.class, "keyPress", "(JIIII)V", 5);
		assertNativeToggleHooks(MouseHandler.class, MouseHandlerMixin.class, "onPress", "(JIII)V", 4);
	}

	private static void assertMouseModifierOrder(@NotNull ClassNode bridge, @NotNull MethodNode callback, @NotNull MethodNode begin) {
		@NotNull MethodNode filter = method(bridge, "pingforit$mouseModifiers");
		@NotNull AnnotationNode modify = annotations(filter.visibleAnnotations, filter.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/ModifyVariable;"))
			.findFirst().orElseThrow();
		assertEquals(List.of("onPress(JIII)V"), value(modify, "method"));
		assertEquals("HEAD", value((AnnotationNode) value(modify, "at"), "value"));
		assertEquals(Boolean.TRUE, value(modify, "argsOnly"));
		assertEquals(5, value(modify, "index"), "only rewrite modifiers, not button or action");
		assertEquals("(IJII)I", filter.desc);
		assertTrue(calls(filter).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/util/WheelClickInput")
			&& call.name.equals("mouseModifiers") && call.desc.equals("(JIIIZ)I")));

		// The wheel must see the rewritten argument without relying on the order of two HEAD injectors.
		@NotNull AnnotationNode at = (AnnotationNode) ((List<?>) value(inject(begin), "at")).getFirst();
		assertEquals("INVOKE", value(at, "value"));
		assertEquals(0, value(at, "ordinal"));
		@NotNull MethodInsnNode window = calls(callback).getFirst();
		assertEquals("L" + window.owner + ";" + window.name + window.desc, value(at, "target"));
		@NotNull FieldInsnNode macOS = fieldReads(callback).stream().filter(field -> field.name.equals("ON_OSX"))
			.findFirst().orElseThrow();
		assertTrue(callback.instructions.indexOf(window) < callback.instructions.indexOf(macOS));
		for (@NotNull MethodNode reader : List.of(begin, callback)) {
			assertTrue(java.util.stream.StreamSupport.stream(reader.instructions.spliterator(), false)
				.anyMatch(insn -> insn instanceof VarInsnNode load && load.getOpcode() == Opcodes.ILOAD && load.var == 5),
				reader.name + " must read the filtered modifier slot");
		}
	}

	private static void assertNativeToggleHooks(Class<?> handler, Class<?> mixin, String callbackName,
		String callbackSignature, int physicalActionSlot) throws Exception {
		String keyType = "Lcom/mojang/blaze3d/platform/InputConstants$Key;";
		String clickSignature = "(" + keyType + ")V";
		String keyMapping = "net/minecraft/client/KeyMapping";
		var callback = readClass(handler, handler.getSimpleName() + ".class").methods.stream()
			.filter(method -> method.name.equals(callbackName) && method.desc.equals(callbackSignature))
			.findFirst().orElseThrow();
		assertEquals(1, calls(callback).stream().filter(call -> call.owner.equals(keyMapping)
			&& call.name.equals("click") && call.desc.equals(clickSignature)).count());

		var bridge = readClass(mixin, mixin.getSimpleName() + ".class");
		@NotNull MethodNode begin = method(bridge, "pingforit$beginInput");
		assertEquals(List.of(callbackName + callbackSignature), value(inject(begin), "method"));
		assertEquals(Boolean.TRUE, value(inject(begin), "cancellable"));
		boolean mouse = handler == MouseHandler.class;
		if (mouse) assertMouseModifierOrder(bridge, callback, begin);
		else assertEquals("HEAD", atValue(begin), "the origin must be observed before any UI or loader consumes the event");
		assertTrue(calls(begin).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/util/WheelClickInput")
			&& call.name.equals(mouse ? "mouse" : "keyboard") && call.desc.equals(mouse ? "(JIIIZ)Z" : "(JIII)Z")),
			"only the wheel can claim a native sequence before the mapping sees it");
		assertTrue(calls(begin).stream().anyMatch(call -> call.owner.equals("org/spongepowered/asm/mixin/injection/callback/CallbackInfo")
			&& call.name.equals("cancel") && call.desc.equals("()V")));
		assertEquals(callbackSignature.replace(")V", "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V"), begin.desc);
		assertTrue(java.util.stream.StreamSupport.stream(begin.instructions.spliterator(), false)
			.anyMatch(insn -> insn instanceof VarInsnNode load && load.getOpcode() == Opcodes.ILOAD && load.var == physicalActionSlot),
			"observation must read GLFW's action parameter, not the button, key code, or modifiers");
		assertTrue(calls(begin).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/util/ToggleInputState")
			&& call.name.equals("beginCallback") && call.desc.equals("(IZZ)V")));

		var claim = method(bridge, "pingforit$claimToggleInput");
		var modify = annotations(claim.visibleAnnotations, claim.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/ModifyArg;"))
			.findFirst().orElseThrow();
		assertEquals(List.of(callbackName + callbackSignature), value(modify, "method"));
		assertEquals("(" + keyType + ")" + keyType, claim.desc);
		var click = (AnnotationNode) value(modify, "at");
		assertEquals("INVOKE", value(click, "value"));
		assertEquals("L" + keyMapping + ";click" + clickSignature, value(click, "target"));
		assertTrue(calls(claim).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/util/ToggleInputState")
			&& call.name.equals("claimMappingClick") && call.desc.equals("(Z)Z")));
		assertTrue(calls(claim).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/util/InputUtils")
			&& call.name.equals("handleTogglePress") && call.desc.equals(clickSignature)));
		// Pass through the native key, including scancodes and macOS mouse normalization.
		@Unmodifiable List<@Nullable AbstractInsnNode> returnSources = java.util.stream.StreamSupport.stream(claim.instructions.spliterator(), false)
			.filter(insn -> insn.getOpcode() == Opcodes.ARETURN).map(insn -> insn.getPrevious()).toList();
		assertFalse(returnSources.isEmpty());
		assertTrue(returnSources.stream().allMatch(insn -> insn instanceof VarInsnNode load
			&& load.getOpcode() == Opcodes.ALOAD && load.var == 1));
	}
	@Test void lookInputHooksReadPreUpdateCoordinatesAndBridgeOnlyAfterVanillaMove() throws Exception {
		ClassNode bridge = readClass(MouseHandlerMixin.class, "MouseHandlerMixin.class");
		var begin = method(bridge, "pingforit$lookInputBegin");
		var end = method(bridge, "pingforit$lookInputEnd");

		for (var hook : List.of(begin, end)) {
			assertEquals("(JDDLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", hook.desc);
			var inject = inject(hook);
			assertEquals(List.of("onMove(JDD)V"), value(inject, "method"));
			assertNull(value(inject, "cancellable"), "vanilla look bookkeeping must still run");
		}
		assertEquals("HEAD", atValue(begin));
		assertEquals("TAIL", atValue(end));

		var beginCalls = calls(begin);
		for (String accessor : List.of("xpos", "ypos")) {
			assertTrue(beginCalls.stream().anyMatch(call -> call.owner.equals("net/minecraft/client/MouseHandler")
				&& call.name.equals(accessor) && call.desc.equals("()D")),
				"the delta uses the coordinate before vanilla updates it: " + accessor);
		}
		assertTrue(beginCalls.stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/client/input/LookInputTracker")
			&& call.name.equals("degreesFromPixels") && call.desc.equals("(DDZ)D")));
		assertTrue(beginCalls.stream().anyMatch(call -> call.name.equals("onLookInputReset")),
			"a focus loss resets the look baseline");
		assertFalse(beginCalls.stream().anyMatch(call -> call.name.equals("onLookInput")),
			"nothing is published before the vanilla callback completes");

		for (var hook : List.of(begin, end)) {
			assertFalse(fieldReads(hook).stream().anyMatch(read -> read.name.equals("accumulatedDX")
				|| read.name.equals("accumulatedDY")),
				"one callback must not reuse the per-frame accumulated movement");
		}

		var endCalls = calls(end);
		assertTrue(endCalls.stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/CommonClient")
			&& call.name.equals("onLookInput") && call.desc.equals("(DD)V")));
		assertFalse(endCalls.stream().anyMatch(call -> call.name.equals("onMouseMove")),
			"the selector's absolute-position hook remains separate");

		var selector = method(bridge, "pingforit$selectorMove");
		assertEquals("TAIL", atValue(selector));
		assertTrue(calls(selector).stream().anyMatch(call -> call.owner.equals("nx/pingwheel/common/CommonClient")
			&& call.name.equals("onMouseMove") && call.desc.equals("(JDD)V")));

		for (String field : List.of("ignoreFirstMove", "mouseGrabbed")) {
			assertTrue(bridge.fields.stream().anyMatch(fieldNode -> fieldNode.name.equals(field)
				&& fieldNode.desc.equals("Z")), field);
		}
		for (String resetHook : List.of("pingforit$beforeCapture", "pingforit$reprime", "pingforit$cursorEntered")) {
			assertTrue(calls(method(bridge, resetHook)).stream().anyMatch(call -> call.name.equals("onLookInputReset")),
				resetHook + " starts a fresh look baseline");
		}
	}
	private static MethodNode method(ClassNode node, String name) {
		return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
	}
	private static AnnotationNode inject(MethodNode method) {
		return annotations(method.visibleAnnotations, method.invisibleAnnotations).stream()
			.filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;"))
			.findFirst().orElseThrow();
	}
	private static String atValue(MethodNode method) {
		return (String) value((AnnotationNode) ((List<?>) value(inject(method), "at")).getFirst(), "value");
	}
	private static List<MethodInsnNode> calls(MethodNode method) {
		var calls = new ArrayList<MethodInsnNode>();
		for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call) calls.add(call);
		return calls;
	}
	private static List<FieldInsnNode> fieldReads(MethodNode method) {
		var reads = new ArrayList<FieldInsnNode>();
		for (var instruction : method.instructions) if (instruction instanceof FieldInsnNode field) reads.add(field);
		return reads;
	}
	private static ClassNode readClass(Class<?> type, String name) throws Exception {
		ClassNode node = new ClassNode();
		try (var bytes = type.getResourceAsStream(name)) { assertNotNull(bytes); new ClassReader(bytes).accept(node, 0); }
		return node;
	}
	@Test void allEffectiveManifestsRegisterEachHookExactlyOnceOnItsCorrectSide() throws Exception {
		@NotNull Path root = Path.of("").toAbsolutePath();
		while (!Files.isRegularFile(root.resolve("settings.gradle")) && !Files.isRegularFile(root.resolve("settings.gradle.kts"))) {
			root = java.util.Objects.requireNonNull(root.getParent(), "project root not found");
		}
		@NotNull Path fabric = root.resolve("fabric/src/main/resources");
		@NotNull JsonObject metadata = JsonParser.parseString(Files.readString(fabric.resolve("fabric.mod.json"))
			.replace("${mod_id}", "pingforit")).getAsJsonObject();
		@NotNull String inputManifest = "pingforit.fabric-input.mixins.json";
		assertEquals(1, metadata.getAsJsonArray("mixins").asList().stream()
			.filter(entry -> inputManifest.equals(entry.getAsString())).count());
		@NotNull JsonObject input = JsonParser.parseString(Files.readString(fabric.resolve(inputManifest))).getAsJsonObject();
		assertEquals("Ping-For-It-refmap.json", input.get("refmap").getAsString());
		assertEquals(1, input.getAsJsonArray("client").asList().stream()
			.filter(entry -> "PassiveWheelClickMixin".equals(entry.getAsString())).count());
		assertFalse(input.has("mixins") && input.getAsJsonArray("mixins").asList().stream()
			.anyMatch(entry -> "PassiveWheelClickMixin".equals(entry.getAsString())));
		for (String module : List.of("common", "forge", "neoforge")) {
			var json = JsonParser.parseString(Files.readString(root.resolve(module + "/src/main/resources/pingforit.mixins.json"))).getAsJsonObject();
			var common = json.getAsJsonArray("mixins").asList().stream().map(value -> value.getAsString()).toList();
			var client = json.getAsJsonArray("client").asList().stream().map(value -> value.getAsString()).toList();
			assertEquals(1, common.stream().filter("BaseContainerLockAccessor"::equals).count());
			assertFalse(client.contains("BaseContainerLockAccessor"));
			for (@NotNull String entry : List.of("MouseHandlerMixin", "WindowMixin", "KeyboardHandlerMixin", "KeyMappingMixin", "InputConstantsMixin",
				"ClientLevelPreviewAccessor", "BlockStatePredictionPreviewAccessor")) {
				assertEquals(1, client.stream().filter(entry::equals).count(), module + " " + entry);
				assertFalse(common.contains(entry));
			}
		}
	}
	private static List<AnnotationNode> annotations(List<AnnotationNode> visible, List<AnnotationNode> invisible) {
		List<AnnotationNode> all = new ArrayList<>(); if (visible != null) all.addAll(visible); if (invisible != null) all.addAll(invisible); return all;
	}
	private static @Nullable Object value(AnnotationNode annotation, String key) {
		if (annotation.values == null) return null;
		for (int i = 0; i < annotation.values.size(); i += 2) if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
		return null;
	}
}
