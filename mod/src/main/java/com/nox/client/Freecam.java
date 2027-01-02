package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import static com.nox.client.Modules.*;

/** The view flies off by itself, through blocks too. The player stays where they are and does nothing meanwhile. */
public final class Freecam {
	private static boolean active;
	private static ClientLevel level;
	private static Vec3 at = Vec3.ZERO, speed = Vec3.ZERO;
	private static float yaw, pitch;
	private static long last;

	private Freecam() {}

	public static boolean active() {
		return active;
	}

	static void toggle(Minecraft mc) {
		if (active) stop(mc);
		else if (FREECAM.on && mc.player != null) {
			var camera = mc.gameRenderer.getMainCamera();
			at = camera.position();
			yaw = camera.yRot();
			pitch = camera.xRot();
			speed = Vec3.ZERO;
			level = mc.level;
			last = System.nanoTime();
			active = true;
			mc.gui.setOverlayMessage(Component.literal("Freecam on"), false);
		}
	}

	private static void stop(Minecraft mc) {
		active = false;
		level = null;
		mc.gui.setOverlayMessage(Component.literal("Freecam off"), false);
	}

	static void tick(Minecraft mc) {
		if (!active) return;
		var p = mc.player;
		if (!FREECAM.on || p == null || mc.level != level || !p.isAlive() || FREE_HIT.is("Go back") && p.hurtTime > 0) stop(mc);
	}

	/** Once per picture. */
	static void frame() {
		if (!active) return;
		Minecraft mc = Minecraft.getInstance();
		long now = System.nanoTime();
		double dt = Math.min(0.1, (now - last) / 1e9);
		last = now;
		Vec3 to = Vec3.ZERO;
		if (mc.screen == null) {
			var o = mc.options;
			Vec3 ahead = Vec3.directionFromRotation(FREE_WAY.is("Level") ? 0 : pitch, yaw), right = Vec3.directionFromRotation(0, yaw + 90);
			to = ahead.scale(one(o.keyUp.isDown(), o.keyDown.isDown())).add(right.scale(one(o.keyRight.isDown(), o.keyLeft.isDown()))).add(0, one(o.keyJump.isDown(), o.keyShift.isDown()), 0);
			if (to.lengthSqr() > 1) to = to.normalize();
			to = to.scale(FREE_SPEED.get() * (o.keySprint.isDown() ? 3 : 1));
		}
		speed = speed.add(to.subtract(speed).scale(1 - Math.exp(-dt * 14)));
		at = at.add(speed.scale(dt));
	}

	private static int one(boolean plus, boolean minus) {
		return (plus ? 1 : 0) - (minus ? 1 : 0);
	}

	/** A mouse movement, in the units the player's own turning uses. */
	public static void turn(double x, double y) {
		yaw += (float) x * 0.15f;
		pitch = Mth.clamp(pitch + (float) y * 0.15f, -90, 90);
	}

	public static Vec3 position() {
		return at;
	}

	public static float yaw() {
		return yaw;
	}

	public static float pitch() {
		return pitch;
	}
}
