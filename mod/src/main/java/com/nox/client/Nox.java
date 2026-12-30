package com.nox.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Nox implements ClientModInitializer {
	public static final Logger LOG = LoggerFactory.getLogger("Nox");
	private static final KeyMapping.Category KEYS = KeyMapping.Category.register(id("keys"));
	public static final KeyMapping MENU = key("bar", GLFW.GLFW_KEY_RIGHT_SHIFT);
	public static final KeyMapping ZOOM = key("zoom", GLFW.GLFW_KEY_C);
	public static final KeyMapping CLEAN = key("clean", GLFW.GLFW_KEY_H);

	/** True while Nox draws in its own pixels (see Draw). */
	public static boolean drawing;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("nox", path);
	}

	/** The key a module is used with, if it needs one. */
	static KeyMapping keyOf(Module m) {
		return m == Modules.ZOOM ? ZOOM : m == Modules.CLEAN ? CLEAN : null;
	}

	private static KeyMapping key(String name, int code) {
		return new KeyMapping("key.nox." + name, InputConstants.Type.KEYSYM, code, KEYS);
	}

	public void onInitializeClient() {
		Config.load();
		for (KeyMapping k : new KeyMapping[] { MENU, ZOOM, CLEAN }) KeyBindingHelper.registerKeyBinding(k);
		ClientTickEvents.END_CLIENT_TICK.register(Nox::tick);
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> Config.save());
	}

	private static void tick(Minecraft mc) {
		while (MENU.consumeClick()) if (mc.level != null && mc.screen == null) mc.setScreen(new Menu());
		while (CLEAN.consumeClick()) if (Modules.CLEAN.on) mc.options.hideGui = !mc.options.hideGui;
		World.tick(mc);
	}
}
