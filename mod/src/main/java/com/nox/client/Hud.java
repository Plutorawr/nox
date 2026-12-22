package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayDeque;
import java.util.Locale;

import static com.nox.client.Modules.*;

/** The counters, the keystrokes and the crosshair. */
public final class Hud {
	private static final int BACK = 0x990A0A0F;
	private static final Module[] MOVABLE = { FPS, CPS, KEYSTROKES };
	private static final ArrayDeque<Long> clicks = new ArrayDeque<>();
	/** The bar while it slides out after closing. */
	static Bar leaving;

	private Hud() {}

	public static void clicked() {
		clicks.add(System.currentTimeMillis());
		if (clicks.size() > 100) clicks.poll();
	}

	private static int cps() {
		long now = System.currentTimeMillis();
		while (!clicks.isEmpty() && now - clicks.peek() > 1000) clicks.poll();
		return clicks.size();
	}

	public static void render(GuiGraphics g) {
		Minecraft mc = Minecraft.getInstance();
		boolean open = mc.screen instanceof Bar;
		if (!FPS.on && !CPS.on && !KEYSTROKES.on && leaving == null) return;
		Draw d = new Draw(g);
		for (Module m : MOVABLE) {
			if (!m.on) continue;
			int[] r = place(d, m);
			if (m == KEYSTROKES) keys(d, mc, r[0], r[1]);
			else {
				d.fill(r[0], r[1], r[2], r[3], BACK);
				d.centred(label(mc, m), r[0], r[2], r[1] + d.px(20), Draw.TEXT, false);
			}
			if (open) d.frame(r[0] - d.px(4), r[1] - d.px(4), r[2] + d.px(8), r[3] + d.px(8), Math.max(1, d.px(1)), Draw.alpha(Draw.ACCENT, 0.8f));
		}
		if (leaving != null && !open && !leaving.drawLeaving(d)) leaving = null;
		d.end();
	}

	private static String label(Minecraft mc, Module m) {
		return m == FPS ? mc.getFps() + " FPS" : cps() + " CPS";
	}

	/** Where a counter is on screen: x, y, width, height. */
	static int[] place(Draw d, Module m) {
		int w, h;
		if (m == KEYSTROKES) {
			float s = KEYS_SIZE.get() / 100;
			w = d.px(116 * s);
			h = d.px((36 * 3 + 20 + 4 * 3) * s);
		} else {
			// Steady width: digits changing shouldn't make the box jump.
			w = Math.max(d.px(76), d.textWidth(label(Minecraft.getInstance(), m), false) + d.px(20));
			h = d.px(30);
		}
		// Counters under the open bar wait beside it, so they can still be seen and dragged.
		return new int[] { Math.min(Math.round(m.x * (d.width - w)), beside(d, w)), Math.round(m.y * (d.height - h)), w, h };
	}

	/** The furthest right a counter of this width can be: the screen's edge, or the bar's while that's open. */
	static int beside(Draw d, int w) {
		float open = Bar.openness();
		return d.width - w - Math.round((d.px(Bar.WIDTH) + d.px(12)) * open);
	}

	/** The counter under the mouse, if any. */
	static Module at(Draw d, double mx, double my) {
		for (int i = MOVABLE.length - 1; i >= 0; i--) {
			if (!MOVABLE[i].on) continue;
			int[] r = place(d, MOVABLE[i]);
			if (mx >= r[0] && my >= r[1] && mx < r[0] + r[2] && my < r[1] + r[3]) return MOVABLE[i];
		}
		return null;
	}

	private static void keys(Draw d, Minecraft mc, int x, int y) {
		float s = KEYS_SIZE.get() / 100;
		int size = d.px(36 * s), gap = d.px(4 * s), step = size + gap, all = d.px(116 * s), half = (all - gap) / 2;
		var o = mc.options;
		key(d, o.keyUp, x + step, y, size, size);
		key(d, o.keyLeft, x, y + step, size, size);
		key(d, o.keyDown, x + step, y + step, size, size);
		key(d, o.keyRight, x + step * 2, y + step, size, size);
		key(d, o.keyAttack, x, y + step * 2, half, size);
		key(d, o.keyUse, x + half + gap, y + step * 2, half, size);
		int bar = y + step * 3, h = d.px(20 * s);
		boolean down = o.keyJump.isDown();
		d.fill(x, bar, all, h, down ? Draw.ACCENT : BACK);
		d.fill(x + (all - d.px(40 * s)) / 2, bar + h / 2 - 1, d.px(40 * s), Math.max(2, d.px(2 * s)), down ? Draw.INK : Draw.TEXT);
	}

	private static void key(Draw d, KeyMapping k, int x, int y, int w, int h) {
		boolean down = k.isDown();
		d.fill(x, y, w, h, down ? Draw.ACCENT : BACK);
		String name = k.saveString().equals("key.mouse.left") ? "L" : k.saveString().equals("key.mouse.right") ? "R" : k.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
		if (name.length() > 3) name = name.substring(0, 3);
		d.centred(name, x, w, y + h / 2 + d.px(5), down ? Draw.INK : Draw.TEXT, false);
	}

	/** Draws the chosen crosshair in the middle of the screen. */
	public static void crosshair(GuiGraphics g) {
		Draw d = new Draw(g);
		int size = d.px(CROSS_SIZE.get()), line = Math.max(1, d.px(2)), c = CROSS_COLOUR.argb(1);
		// Even line widths sit exactly in the middle of an even-sized screen.
		if ((line & 1) != (d.width & 1)) line++;
		int x = (d.width - line) / 2, y = (d.height - line) / 2;
		if (CROSS_SHAPE.is("Dot")) {
			int dot = Math.max(line, size);
			if ((dot & 1) != (d.width & 1)) dot++;
			d.fill((d.width - dot) / 2, (d.height - dot) / 2, dot, dot, c);
		} else if (CROSS_SHAPE.is("Ring")) {
			double r = size + line / 2.0, cx = d.width / 2.0, cy = d.height / 2.0;
			for (int row = (int) -r - 1; row <= r; row++) {
				double mid = row + 0.5, outer = r * r - mid * mid, in = (r - line) * (r - line) - mid * mid;
				if (outer <= 0) continue;
				int o = (int) Math.round(Math.sqrt(outer)), i = in > 0 ? (int) Math.round(Math.sqrt(in)) : 0;
				if (o <= i) continue;
				d.fill((int) cx - o, (int) cy + row, o - i, 1, c);
				d.fill((int) cx + i, (int) cy + row, o - i, 1, c);
			}
		} else {
			int gap = CROSS_SHAPE.is("Gap") ? Math.max(2, size / 2) : 0;
			d.fill(x - gap - size, y, size, line, c);
			d.fill(x + line + gap, y, size, line, c);
			d.fill(x, y - gap - size, line, size, c);
			d.fill(x, y + line + gap, line, size, c);
			if (gap == 0) d.fill(x, y, line, line, c);
		}
		d.end();
	}
}
