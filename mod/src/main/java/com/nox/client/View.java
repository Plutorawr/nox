package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;

import static com.nox.client.Modules.*;

/** Camera modules: zoom, smooth looking and the held item. */
public final class View {
	private static float zoom = 1;
	private static double restX, restY;
	private static long last = System.nanoTime();

	private View() {}

	/** Once per picture. */
	public static void frame() {
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		Freecam.frame();
		float to = ZOOM.on && (Nox.ZOOM.isDown() || Menu.trying(ZOOM)) ? ZOOM_AMOUNT.get() : 1;
		zoom = ZOOM_EASE.is("Instant") ? to : zoom + (to - zoom) * (1 - (float) Math.exp(-dt * 12));
		if (Math.abs(zoom - 1) < 0.002f && to == 1) zoom = 1;
	}

	/** The game's own setting stops at 110. */
	public static Object fovSetting(Object normal) {
		return WIDE.on ? (Object) Math.round(WIDE_FOV.get()) : normal;
	}

	public static float fov(float fov) {
		// Speed effects come on top, and at 180 the picture would turn inside out.
		if (WIDE.on) fov = Math.min(fov, 170);
		return zoom == 1 ? fov : (float) Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(fov) / 2) / zoom));
	}

	public static boolean handHidden() {
		return zoom > 1.6f || Freecam.active();
	}

	/** Changes a mouse movement: slower while zoomed, spread over time with Cinematic. */
	public static double[] turn(double x, double y, double seconds) {
		x /= zoom;
		y /= zoom;
		if (!CINEMATIC.on) {
			restX = restY = 0;
			return new double[] { x, y };
		}
		restX += x;
		restY += y;
		double part = 1 - Math.exp(-Math.min(seconds, 0.1) * (14 - CINEMATIC_AMOUNT.get() * 0.125));
		double[] out = { restX * part, restY * part };
		restX -= out[0];
		restY -= out[1];
		return out;
	}

	/** How far left the held item moves so a module's settings don't cover it. */
	public static float aside() {
		return Menu.aside() * 0.45f;
	}

	static void tryOut(Module m) {
		var p = Minecraft.getInstance().player;
		if (p == null) return;
		// A hit from the side, where the old and the new style differ.
		if (m == SHAKE) p.animateHurt(90);
		// Only the picture of a swing: nothing is sent to the server.
		if (m == ITEM) {
			p.swinging = true;
			p.swingTime = -1;
			p.swingingArm = InteractionHand.MAIN_HAND;
		}
	}
}
