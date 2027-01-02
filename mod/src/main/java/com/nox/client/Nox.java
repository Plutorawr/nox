package com.nox.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

public class Nox implements ClientModInitializer {
	public static final Logger LOG = LoggerFactory.getLogger("Nox");
	private static final KeyMapping.Category KEYS = KeyMapping.Category.register(id("keys"));
	public static final KeyMapping MENU = key("bar", GLFW.GLFW_KEY_RIGHT_SHIFT);
	public static final KeyMapping ZOOM = key("zoom", GLFW.GLFW_KEY_C);
	public static final KeyMapping SPRINT = key("sprint", GLFW.GLFW_KEY_LEFT_CONTROL);
	public static final KeyMapping WAY_NEW = key("waypoint", GLFW.GLFW_KEY_B);
	public static final KeyMapping WAY_LIST = key("waypoints", GLFW.GLFW_KEY_U);
	public static final KeyMapping WAY_SHOW = key("waypoints_show", GLFW.GLFW_KEY_H);
	public static final KeyMapping FREECAM = key("freecam", GLFW.GLFW_KEY_N);
	public static final KeyMapping MAP_SHOW = key("minimap", GLFW.GLFW_KEY_M);
	public static final KeyMapping MAP_OPEN = key("map", GLFW.GLFW_KEY_J);
	/** Keys that were already down in the last tick. */
	private static final Set<KeyMapping> held = new HashSet<>();

	/** True while Nox draws in its own pixels (see Draw). */
	public static boolean drawing;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("nox", path);
	}

	/** The key a module is used with, if it needs one. */
	static KeyMapping keyOf(Module m) {
		return m == Modules.ZOOM ? ZOOM : m == Modules.SPRINT ? SPRINT : m == Modules.WAYS ? WAY_NEW : m == Modules.FREECAM ? FREECAM : m == Modules.MAP ? MAP_OPEN : m == Modules.BOXES ? Minecraft.getInstance().options.keyDebugShowHitboxes : null;
	}

	private static KeyMapping key(String name, int code) {
		return new KeyMapping("key.nox." + name, InputConstants.Type.KEYSYM, code, KEYS);
	}

	public void onInitializeClient() {
		Config.load();
		for (KeyMapping k : new KeyMapping[] { MENU, ZOOM, SPRINT, WAY_NEW, WAY_LIST, WAY_SHOW, FREECAM, MAP_SHOW, MAP_OPEN }) KeyBindingHelper.registerKeyBinding(k);
		ClientTickEvents.END_CLIENT_TICK.register(Nox::tick);
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
			Config.save();
			Atlas.close();
		});
	}

	private static void tick(Minecraft mc) {
		while (MENU.consumeClick()) if (mc.level != null && mc.screen == null) mc.setScreen(new Menu());
		if (tapped(SPRINT) && Modules.SPRINT.on) Pvp.toggleSprint(mc);
		Waypoints.tick(mc);
		boolean add = tapped(WAY_NEW), list = tapped(WAY_LIST), show = tapped(WAY_SHOW), free = tapped(FREECAM), map = tapped(MAP_SHOW), big = tapped(MAP_OPEN);
		if (mc.player != null && mc.screen == null) {
			if (add) mc.setScreen(new NewWaypoint(false));
			else if (list) mc.setScreen(new Menu(Menu.WAYS));
			else if (show) flip(mc, Modules.WAYS);
			else if (map) {
				// Hidden, the map still remembers the ground for the big one.
				boolean appear = !Modules.MAP.on || Modules.MAP_CORNER.is("Hide");
				Modules.MAP.on = true;
				Modules.MAP_CORNER.set(appear ? "Show" : "Hide");
				mc.gui.setOverlayMessage(Component.literal("Minimap" + (appear ? " on" : " off")), false);
				Config.save();
			} else if (big) openMap(mc);
			else if (free) Freecam.toggle(mc);
		}
		Freecam.tick(mc);
		Minimap.tick(mc);
		Skies.tick(mc);
		if (Mixer.open() && !(mc.screen instanceof Menu) && (Hud.leaving == null || mc.level == null)) Mixer.free(mc);
		World.tick(mc);
		Pvp.tick(mc);
	}

	/** Switched on only for this, the small map stays away. */
	static void openMap(Minecraft mc) {
		if (!Modules.MAP.on) Modules.MAP_CORNER.set("Hide");
		mc.setScreen(new WorldMap());
	}

	private static void flip(Minecraft mc, Module m) {
		m.on = !m.on;
		mc.gui.setOverlayMessage(Component.literal(m.name + (m.on ? " on" : " off")), false);
		Config.save();
	}

	/** True once for each press. A key that's held down keeps reporting clicks, which would switch back and forth. */
	private static boolean tapped(KeyMapping k) {
		boolean click = false;
		while (k.consumeClick()) click = true;
		boolean fresh = k.isDown() ? held.add(k) : !held.remove(k);
		return click && fresh;
	}
}
