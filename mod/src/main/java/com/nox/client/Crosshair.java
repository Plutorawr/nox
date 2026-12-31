package com.nox.client;

import com.nox.client.Setting.Picks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.nox.client.Modules.*;

/** The crosshair: lines, a dot and a frame around them. Drawn as whole pixels, so it's always sharp. */
final class Crosshair {
	/** One crosshair; the sizes are design pixels. */
	private record Look(String lines, int size, int line, int gap, int dot, String frame, int round) {}

	private static final List<Look> PRESETS = List.of(
		new Look("Plus", 7, 2, 0, 0, "None", 7), new Look("Plus", 4, 2, 0, 0, "None", 7), new Look("Plus", 6, 2, 3, 0, "None", 7), new Look("Plus", 5, 2, 4, 2, "None", 7),
		new Look("None", 6, 2, 3, 4, "None", 7), new Look("None", 6, 2, 3, 0, "Ring", 7), new Look("None", 6, 2, 3, 2, "Ring", 7), new Look("Plus", 4, 2, 8, 2, "Ring", 6),
		new Look("Plus", 3, 2, 0, 0, "Ring", 9), new Look("None", 6, 2, 3, 2, "Square", 6), new Look("Plus", 9, 2, 0, 0, "Square", 6), new Look("None", 6, 2, 3, 2, "Diamond", 7),
		new Look("X", 7, 2, 0, 0, "None", 7), new Look("X", 5, 2, 4, 0, "None", 7), new Look("Arrow", 7, 2, 0, 0, "None", 7), new Look("T", 6, 2, 3, 2, "None", 7));

	/** Rectangles that together make a crosshair: left, top, width, height, from its middle. */
	private static final Map<String, List<int[]>> made = new HashMap<>();

	private Crosshair() {}

	static Picks presets() {
		return new Picks("Presets", PRESETS.size()) {
			@Override
			boolean chosen(int i) {
				return PRESETS.get(i).equals(now());
			}

			@Override
			void pick(int i) {
				Look k = PRESETS.get(i);
				CROSS_LINES.set(k.lines);
				CROSS_SIZE.set(k.size);
				CROSS_LINE.set(k.line);
				CROSS_GAP.set(k.gap);
				CROSS_DOT.set(k.dot);
				CROSS_FRAME.set(k.frame);
				CROSS_ROUND.set(k.round);
			}

			@Override
			void draw(Draw d, int i, int x, int y, int w, int h, int argb) {
				Crosshair.draw(d, PRESETS.get(i), x, y, w, h, 0, argb);
			}
		};
	}

	private static Look now() {
		return new Look(CROSS_LINES.get(), (int) CROSS_SIZE.get(), (int) CROSS_LINE.get(), (int) CROSS_GAP.get(), (int) CROSS_DOT.get(), CROSS_FRAME.get(), (int) CROSS_ROUND.get());
	}

	/** Settings files from before the presets had one shape instead. */
	static void old(String shape) {
		CROSS_LINES.set(shape.equals("Dot") || shape.equals("Ring") ? "None" : "Plus");
		if (shape.equals("Cross")) CROSS_GAP.set(0);
		if (shape.equals("Dot")) CROSS_DOT.set(CROSS_SIZE.get());
		if (!shape.equals("Ring")) return;
		CROSS_FRAME.set("Ring");
		CROSS_ROUND.set(CROSS_SIZE.get());
	}

	/** The chosen one in the middle of the screen. */
	static void draw(Draw d) {
		float alpha = CROSS_ALPHA.get() / 100;
		if (CROSS_EDGE.is("Show")) draw(d, now(), 0, 0, d.width, d.height, Math.max(1, d.px(1)), Math.round(alpha * 200) << 24);
		draw(d, now(), 0, 0, d.width, d.height, 0, CROSS_COLOUR.argb(alpha));
	}

	/** In the middle of a box. With an `edge` only the edge around it, this wide. */
	private static void draw(Draw d, Look k, int x, int y, int w, int h, int edge, int argb) {
		// The parts are exactly in the middle if they're even where the box is even.
		int odd = w & 1;
		if (made.size() > 200) made.clear();
		for (int[] r : made.computeIfAbsent(k + " " + d.u + " " + odd + " " + edge, key -> make(d, k, odd, edge))) d.fill(x + w / 2 + r[0], y + h / 2 + r[1], r[2], r[3], argb);
	}

	private static int part(Draw d, int design, int odd) {
		int n = Math.max(1, d.px(design));
		return (n & 1) == odd ? n : n + 1;
	}

	private static List<int[]> make(Draw d, Look k, int odd, int edge) {
		double line = part(d, k.line, odd) / 2.0, dot = k.dot == 0 ? 0 : part(d, k.dot, odd) / 2.0;
		double from = k.gap == 0 ? 0 : line + d.px(k.gap), to = line + d.px(k.gap) + Math.max(1, d.px(k.size)), round = d.px(k.round);
		int half = (int) Math.ceil(Math.max(to, round * 1.5 + line)) + edge + 2, n = half * 2 + odd;
		boolean[][] in = new boolean[n][n];
		for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) in[y][x] = inside(k, x + 0.5 - n / 2.0, y + 0.5 - n / 2.0, line, from, to, dot, round);
		if (edge > 0) in = around(in, n, edge);

		// Rows with the same pieces become one rectangle.
		List<int[]> out = new ArrayList<>();
		for (int y = 0; y < n; y++) {
			for (int x = 0; x < n; x++) {
				if (!in[y][x]) continue;
				int left = x;
				while (x < n && in[y][x]) x++;
				int l = left - half, w = x - left, row = y - half;
				var above = out.stream().filter(r -> r[0] == l && r[2] == w && r[1] + r[3] == row).findFirst();
				if (above.isPresent()) above.get()[3]++;
				else out.add(new int[] { l, row, w, 1 });
			}
		}
		return out;
	}

	private static boolean inside(Look k, double dx, double dy, double line, double from, double to, double dot, double round) {
		double x = Math.abs(dx), y = Math.abs(dy), slant = Math.sqrt(2);
		// Small dots are square: too few pixels for a circle.
		if (dot > 0 && (dot < 2.6 ? Math.max(x, y) < dot : Math.hypot(x, y) < dot)) return true;
		double out = switch (k.frame) {
			case "Ring" -> Math.hypot(x, y);
			case "Square" -> Math.max(x, y);
			case "Diamond" -> (x + y) / slant;
			default -> -1;
		};
		if (out >= round - line && out < round + line) return true;
		return switch (k.lines) {
			case "Plus" -> y < line && x >= from && x < to || x < line && y >= from && y < to;
			case "T" -> y < line && x >= from && x < to || x < line && dy >= from && dy < to;
			case "X" -> Math.abs(x - y) / slant < line && (x + y) / slant >= from && (x + y) / slant < to;
			case "Arrow" -> Math.abs(x - dy) / slant < line && x < to * 0.8;
			default -> false;
		};
	}

	private static boolean[][] around(boolean[][] in, int n, int edge) {
		boolean[][] out = new boolean[n][n];
		for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
			if (!in[y][x]) continue;
			for (int b = Math.max(0, y - edge); b <= Math.min(n - 1, y + edge); b++) for (int a = Math.max(0, x - edge); a <= Math.min(n - 1, x + edge); a++) if (!in[b][a]) out[b][a] = true;
		}
		return out;
	}
}
