package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

/** Draws in real screen pixels, whatever Minecraft's GUI scale is, so text and edges stay sharp. */
final class Draw {
	static final int ACCENT = 0xFFB9B4FF, INK = 0xFF0B0B11, TEXT = 0xFFECEAF6, MUTED = 0xFFA3A2B1;
	private static final float[] SIZES = { 1, 1.125f, 1.25f, 1.375f, 1.5f, 1.75f, 2, 2.5f, 3, 4 };

	final GuiGraphics g;
	final int width, height;
	/** Screen pixels per design pixel. */
	final float u;
	private final Style title, text;

	Draw(GuiGraphics g) {
		var window = Minecraft.getInstance().getWindow();
		this.g = g;
		width = window.getWidth();
		height = window.getHeight();
		u = scale(width, height);
		int size = (int) (u * 1000);
		title = Style.EMPTY.withFont(new FontDescription.Resource(Nox.id("title_" + size)));
		text = Style.EMPTY.withFont(new FontDescription.Resource(Nox.id("text_" + size)));
		g.pose().pushMatrix();
		g.pose().scale(1f / window.getGuiScale());
	}

	/** Must be called once when finished. */
	void end() {
		g.pose().popMatrix();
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
		if (argb >>> 24 != 0) g.fill(x, y, x + w, y + h, argb);
	}

	void frame(int x, int y, int w, int h, int line, int argb) {
		fill(x, y, w, line, argb);
		fill(x, y + h - line, w, line, argb);
		fill(x, y + line, line, h - line * 2, argb);
		fill(x + w - line, y + line, line, h - line * 2, argb);
	}

	/** Part of a picture: `zoom` 1 shows it whole, more moves closer to the middle. */
	void picture(Identifier id, int x, int y, int w, int h, float zoom, int argb) {
		int size = 1000, part = Math.round(size / zoom);
		float from = (size - part) / 2f;
		g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, from, from, w, h, part, part, size, size, argb);
	}

	private Component styled(String s, boolean big) {
		return Component.literal(s).withStyle(big ? title : text);
	}

	int textWidth(String s, boolean big) {
		return Minecraft.getInstance().font.width(styled(s, big));
	}

	/** Text by its baseline: the line the letters stand on. */
	void text(String s, int x, int baseline, int argb, boolean big, boolean shadow) {
		if (argb >>> 24 < 4) return;
		var font = Minecraft.getInstance().font;
		Component c = styled(s, big);
		// Minecraft always places a font's baseline 7 units below the given point.
		if (shadow) g.drawString(font, c, x + 1, baseline - 7 + Math.max(1, px(1)), (argb >>> 24) * 3 / 4 << 24, false);
		g.drawString(font, c, x, baseline - 7, argb, false);
	}

	void centred(String s, int x, int w, int baseline, int argb, boolean big) {
		text(s, x + (w - textWidth(s, big)) / 2, baseline, argb, big, false);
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
