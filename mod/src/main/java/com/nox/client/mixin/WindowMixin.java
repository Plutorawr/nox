package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Full screen is a window without a frame, as in newer Minecraft versions: switching to another program is instant. */
@Mixin(Window.class)
abstract class WindowMixin {
	@Shadow private int x;
	@Shadow private int y;
	@Shadow private int width;
	@Shadow private int height;
	@Unique private boolean nox$frameless;

	/** The game asks this to know whether to remember the window's size before going full screen. */
	@WrapOperation(method = "setMode", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwGetWindowMonitor(J)J"))
	private long nox$monitor(long window, Operation<Long> get) {
		return nox$frameless ? 1 : get.call(window);
	}

	@WrapOperation(method = "setMode", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSetWindowMonitor(JJIIIII)V"))
	private void nox$frameless(long window, long monitor, int left, int top, int w, int h, int rate, Operation<Void> set) {
		GLFWVidMode screen = monitor == 0 ? null : GLFW.glfwGetVideoMode(monitor);
		if (screen != null) {
			int[] mx = new int[1], my = new int[1];
			GLFW.glfwGetMonitorPos(monitor, mx, my);
			nox$frameless = true;
			GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
			x = left = mx[0];
			y = top = my[0];
			width = w = screen.width();
			// At exactly the screen's size, graphics drivers take the whole screen over after all. One row more prevents it.
			height = h = screen.height() + 1;
			monitor = 0;
			rate = GLFW.GLFW_DONT_CARE;
		} else if (nox$frameless) {
			nox$frameless = false;
			GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
		}
		set.call(window, monitor, left, top, w, h, rate);
	}
}
