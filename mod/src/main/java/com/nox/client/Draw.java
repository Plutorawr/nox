package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/** Draws in real screen pixels, whatever Minecraft's GUI scale is, so text and edges stay sharp. */
final class Draw {
	static final int ACCENT = 0xFFB9B4FF, INK = 0xFF0B0B11, TEXT = 0xFFFFFFFF, SOFT = 0xBDFFFFFF, BLACK = 0xFF07070A;
	private static final float[] SIZES = { 1, 1.125f, 1.25f, 1.375f, 1.5f, 1.75f, 2, 2.5f, 3, 4 };
	/** Corners for `round`. */
	static final int TOP = 3, BOTTOM = 12, BOTTOM_RIGHT = 8, ALL = 15;

	/** The letters: page titles, panel titles, module names, normal text and small text. */
	enum Type {
		HEAD(20), MID(14), TITLE(10), TEXT(10), SMALL(8);

		/** How high a capital letter is, in design pixels. */
		final int high;

		Type(int high) {
			this.high = high;
		}
	}

	final GuiGraphics g;
	final int width, height;
	/** Screen pixels per design pixel. */
	final float u;
	/** Everything drawn is this visible: 0 = not at all, 1 = fully. */
	float fade = 1;
	/** Text in Minecraft's own letters. */
	private boolean blocky;
	private final Style[] styles = new Style[Type.values().length];

	Draw(GuiGraphics g) {
		var window = Minecraft.getInstance().getWindow();
		this.g = g;
		width = window.getWidth();
		height = window.getHeight();
		u = scale(width, height);
		int size = (int) (u * 1000);
		for (Type t : Type.values()) styles[t.ordinal()] = Style.EMPTY.withFont(new FontDescription.Resource(Nox.id(t.name().toLowerCase(Locale.ROOT) + "_" + size)));
		g.pose().pushMatrix();
		g.pose().scale(1f / window.getGuiScale());
		Nox.drawing = true;
	}

	/** What follows belongs to a module on the HUD, so it gets the letters chosen for those. */
	void hud(boolean on) {
		blocky = on && Modules.MENU_FONT.is("Minecraft");
	}

	/** Screen pixels for each pixel of Minecraft's letters. Always whole ones, so they stay even; rather a bit big than too small to read. */
	private int pixel(Type t) {
		return Math.max(1, (int) (t.high * u / 7 + 0.6));
	}

	/** Must be called once when finished. */
	void end() {
		g.pose().popMatrix();
		Nox.drawing = false;
	}

	static float scale(int width, int height) {
		float ideal = Math.min(width / 1280f, height / 700f), best = SIZES[0];
		for (float s : SIZES) if (s <= ideal * 1.05f) best = s;
		return best;
	}

	int px(double design) {
		return (int) Math.round(design * u);
	}

	void fill(int x, int y, int w, int h, int argb) {
		argb = alpha(argb, fade);
		if (argb >>> 24 != 0 && w > 0 && h > 0) g.fill(x, y, x + w, y + h, argb);
	}

	/** A rectangle with round corners. */
	void round(int x, int y, int w, int h, int r, int argb) {
		round(x, y, w, h, r, argb, ALL);
	}

	/** As above with only some corners round: 1 left top, 2 right top, 4 left bottom, 8 right bottom. */
	void round(int x, int y, int w, int h, int r, int argb, int corners) {
		r = Math.min(r, Math.min(w, h) / 2);
		if (alpha(argb, fade) >>> 24 == 0 || w <= 0 || h <= 0) return;
		if (r < 1) {
			fill(x, y, w, h, argb);
			return;
		}
		corners(Shapes.disc(r), x, y, w, h, r, argb, corners);
		int a = (corners & 1) != 0 ? r : 0, b = (corners & 2) != 0 ? r : 0, c = (corners & 4) != 0 ? r : 0, e = (corners & 8) != 0 ? r : 0;
		fill(x + a, y, w - a - b, r, argb);
		fill(x, y + r, w, h - r * 2, argb);
		fill(x + c, y + h - r, w - c - e, r, argb);
	}

	/** Only the edge of a round rectangle. */
	void outline(int x, int y, int w, int h, int r, int line, int argb) {
		corners(Shapes.ring(r, line), x, y, w, h, r, argb, ALL);
		fill(x + r, y, w - r * 2, line, argb);
		fill(x + r, y + h - line, w - r * 2, line, argb);
		fill(x, y + r, line, h - r * 2, argb);
		fill(x + w - line, y + r, line, h - r * 2, argb);
	}

	private void corners(Identifier id, int x, int y, int w, int h, int r, int argb, int corners) {
		argb = alpha(argb, fade);
		if (argb >>> 24 == 0) return;
		for (int i = 0; i < 4; i++) {
			if ((corners & 1 << i) == 0) continue;
			int right = i & 1, low = i >> 1;
			g.blit(RenderPipelines.GUI_TEXTURED, id, x + right * (w - r), y + low * (h - r), right * r, low * r, r, r, r * 2, r * 2, argb);
		}
	}

	/** A dashed edge, for things that can be moved. */
	void dashes(int x, int y, int w, int h, int line, int argb) {
		int dash = px(5), step = px(9);
		for (int i = 0; i < w; i += step) {
			fill(x + i, y, Math.min(dash, w - i), line, argb);
			fill(x + i, y + h - line, Math.min(dash, w - i), line, argb);
		}
		for (int i = step; i < h - line; i += step) {
			fill(x, y + i, line, Math.min(dash, h - i), argb);
			fill(x + w - line, y + i, line, Math.min(dash, h - i), argb);
		}
	}

	void picture(Identifier id, int x, int y, int w, int h, int argb) {
		argb = alpha(argb, fade);
		if (argb >>> 24 != 0) g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0, 0, w, h, w, h, argb);
	}

	/** A line icon in the middle of a box. */
	void icon(String name, int x, int y, int w, int h, int size, double line, int argb) {
		picture(Shapes.icon(name, size, line), x + (w - size) / 2, y + (h - size) / 2, size, size, argb);
	}

	private Component styled(String s, Type t) {
		return Component.literal(s).withStyle(styles[t.ordinal()]);
	}

	int textWidth(String s, Type t) {
		// Without the gap after the last letter.
		if (blocky) return Math.max(0, Minecraft.getInstance().font.width(s) - 1) * pixel(t);
		return Minecraft.getInstance().font.width(styled(s, t));
	}

	/** Text by its baseline: the line the letters stand on. */
	void text(String s, int x, int baseline, int argb, Type t) {
		argb = alpha(argb, fade);
		if (argb >>> 24 < 4) return;
		if (blocky) {
			blocky(s, x, baseline, argb, t, false);
			return;
		}
		// Minecraft always places a font's baseline 7 units below the given point.
		g.drawString(Minecraft.getInstance().font, styled(s, t), x, baseline - 7, argb, false);
	}

	/** Text with a soft shadow, so it can be read on anything. */
	void label(String s, int x, int baseline, int argb, Type t) {
		if (blocky) {
			argb = alpha(argb, fade);
			if (argb >>> 24 >= 4) blocky(s, x, baseline, argb, t, true);
			return;
		}
		int by = Math.max(1, px(1));
		text(s, x + by, baseline + by, 0x80000000, t);
		text(s, x, baseline, argb, t);
	}

	/** These letters are 7 pixels high and rarely as high as Nox's, so they're put around the same middle. */
	private void blocky(String s, int x, int baseline, int argb, Type t, boolean shadow) {
		int by = pixel(t);
		g.pose().pushMatrix();
		g.pose().translate(x, baseline - Math.round((t.high * u + 7 * by) / 2));
		g.pose().scale(by);
		g.drawString(Minecraft.getInstance().font, s, 0, 0, argb, shadow);
		g.pose().popMatrix();
	}

	void centred(String s, int x, int w, int baseline, int argb, Type t) {
		text(s, x + (w - textWidth(s, t)) / 2, baseline, argb, t);
	}

	static int alpha(int argb, float a) {
		return Math.round((argb >>> 24) * Math.max(0, Math.min(1, a))) << 24 | argb & 0xFFFFFF;
	}

	static int mix(int a, int b, float t) {
		int out = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			int from = a >>> shift & 255, to = b >>> shift & 255;
			out |= Math.round(from + (to - from) * t) << shift;
		}
		return out;
	}
}
