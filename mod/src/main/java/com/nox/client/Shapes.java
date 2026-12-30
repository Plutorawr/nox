package com.nox.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Makes round corners and line icons as small white pictures at the exact size they're shown, so they stay sharp. */
final class Shapes {
	private static final Map<String, Identifier> made = new HashMap<>();
	private static Map<String, float[][]> icons;

	interface Pixel {
		int at(int x, int y);
	}

	private Shapes() {}

	static Identifier get(String name, int w, int h, Pixel pixel) {
		return made.computeIfAbsent(name + "_" + w + "x" + h, key -> {
			NativeImage image = new NativeImage(w, h, false);
			for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) image.setPixel(x, y, pixel.at(x, y));
			Identifier id = Nox.id("shape/" + key);
			Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Nox " + key, image));
			return id;
		});
	}

	private static int white(double cover) {
		return (int) Math.round(Math.max(0, Math.min(1, cover)) * 255) << 24 | 0xFFFFFF;
	}

	/** How much of a pixel a circle covers. */
	private static double circle(double x, double y, double cx, double cy, double r) {
		return Math.max(0, Math.min(1, r + 0.5 - Math.hypot(x + 0.5 - cx, y + 0.5 - cy)));
	}

	static Identifier disc(int r) {
		return get("disc", r * 2, r * 2, (x, y) -> white(circle(x, y, r, r, r)));
	}

	static Identifier ring(int r, int line) {
		return get("ring" + line, r * 2, r * 2, (x, y) -> white(circle(x, y, r, r, r) - circle(x, y, r, r, r - line)));
	}

	/** A white copy of only the outer edge of a picture. Returns the picture's size, or 0 if it can't be used. */
	static int edge(Identifier to, Identifier picture) {
		try (var in = Minecraft.getInstance().getResourceManager().open(picture); NativeImage from = NativeImage.read(in)) {
			int size = from.getWidth();
			// An animated picture is a tall strip: the first one counts.
			if (from.getHeight() < size) return 0;
			NativeImage image = new NativeImage(size, size, true);
			for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
				if (solid(from, size, x, y) && !(solid(from, size, x - 1, y) && solid(from, size, x + 1, y) && solid(from, size, x, y - 1) && solid(from, size, x, y + 1))) image.setPixel(x, y, 0xFFFFFFFF);
			}
			Minecraft.getInstance().getTextureManager().register(to, new DynamicTexture(() -> "Nox " + to, image));
			return size;
		} catch (IOException e) {
			Nox.LOG.warn("Couldn't read {}", picture, e);
			return 0;
		}
	}

	private static boolean solid(NativeImage image, int size, int x, int y) {
		return x >= 0 && y >= 0 && x < size && y < size && image.getPixel(x, y) >>> 24 > 100;
	}

	/** Nox's logo: a ring that's thicker on the left. */
	static Identifier logo(int size) {
		double s = size / 24.0;
		return get("logo", size, size, (x, y) -> white(circle(x, y, 12 * s, 12 * s, 12 * s) - circle(x, y, 13.6 * s, 12 * s, 9.6 * s)));
	}

	/** Every colour: across for the colour, up and down for light and dark. */
	static Identifier colours(int w, int h, int r) {
		return get("colours", w, h, (x, y) -> {
			double cx = Math.max(r, Math.min(w - r, x + 0.5)), cy = Math.max(r, Math.min(h - r, y + 0.5));
			return Draw.alpha(colour((x + 0.5f) / w, (y + 0.5f) / h), (float) circle(x, y, cx, cy, r));
		});
	}

	static int colour(float across, float down) {
		int hue = java.awt.Color.HSBtoRGB(Math.min(across, 0.999f), 1, 1) | 0xFF000000;
		return down < 0.5f ? Draw.mix(0xFFFFFFFF, hue, down * 2) : Draw.mix(hue, 0xFF000000, down * 2 - 1);
	}

	/** A line icon from icons.txt (made by icons.mjs). The line's width is for an icon of 24 pixels. */
	static Identifier icon(String name, int size, double line) {
		return get(name + Math.round(line * 10), size, size, new Pixel() {
			private final float[] cover = lines(name, size, line);

			public int at(int x, int y) {
				return white(cover[y * size + x]);
			}
		});
	}

	private static float[] lines(String name, int size, double line) {
		float[] cover = new float[size * size];
		double s = size / 24.0, half = Math.max(0.5, line * s / 2), reach = half + 1;
		for (float[] p : icons().getOrDefault(name, new float[0][])) {
			for (int i = 0; i + 3 < p.length; i += 2) {
				double ax = p[i] * s, ay = p[i + 1] * s, bx = p[i + 2] * s, by = p[i + 3] * s, dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
				int x0 = (int) Math.max(0, Math.min(ax, bx) - reach), x1 = (int) Math.min(size - 1, Math.max(ax, bx) + reach);
				int y0 = (int) Math.max(0, Math.min(ay, by) - reach), y1 = (int) Math.min(size - 1, Math.max(ay, by) + reach);
				for (int y = y0; y <= y1; y++) {
					for (int x = x0; x <= x1; x++) {
						double px = x + 0.5 - ax, py = y + 0.5 - ay, t = len == 0 ? 0 : Math.max(0, Math.min(1, (px * dx + py * dy) / len));
						float c = (float) (half + 0.5 - Math.hypot(px - dx * t, py - dy * t));
						cover[y * size + x] = Math.max(cover[y * size + x], c);
					}
				}
			}
		}
		return cover;
	}

	private static Map<String, float[][]> icons() {
		if (icons != null) return icons;
		icons = new HashMap<>();
		try (var in = Shapes.class.getResourceAsStream("/assets/nox/icons.txt")) {
			for (String row : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
				String[] parts = row.trim().split("\\|");
				float[][] strokes = new float[parts.length - 1][];
				for (int i = 1; i < parts.length; i++) {
					String[] n = parts[i].split("[ ,]");
					strokes[i - 1] = new float[n.length];
					for (int k = 0; k < n.length; k++) strokes[i - 1][k] = Float.parseFloat(n[k]);
				}
				icons.put(parts[0], strokes);
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return icons;
	}
}
