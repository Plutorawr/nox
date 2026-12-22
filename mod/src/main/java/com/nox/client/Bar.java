package com.nox.client;

import com.nox.client.Setting.Choice;
import com.nox.client.Setting.Colour;
import com.nox.client.Setting.Range;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The bar on the right. Every module is a picture; lit up means on. Sizes below are design pixels. */
public final class Bar extends Screen {
	static final int WIDTH = 372;
	private static final int TOP = 60, TILE_W = 172, TILE_H = 100, GAP = 8, LEFT = 14;
	private static final int BACK = 0xFF07070A, PANEL = 0xFF15141E, FIELD = 0xFF24223A, TRACK = 0xFF34324A;
	/** How long the mouse rests on a category before it opens, so sweeping past doesn't open it. */
	private static final double REST = 0.09;

	/** Something clickable, in screen pixels. */
	private record Spot(int x, int y, int w, int h, Runnable click, Runnable rightClick, Drag drag) {
		boolean has(double mx, double my) {
			return mx >= x && my >= y && mx < x + w && my < y + h;
		}
	}

	private interface Drag {
		void to(double mx, double my);
	}

	// Kept while playing, so the bar opens where it was left.
	private static int tab;
	private static float scroll;

	private final Map<Module, float[]> glow = new HashMap<>();
	private final Map<Module, Identifier> pictures = new HashMap<>();
	private List<Spot> spots = new ArrayList<>();
	private Module opened, moving;
	private Drag dragging;
	private double grabX, grabY;
	private Module trying;
	private float slide, lineX = -1, lineW, scrollTo = scroll;
	private int hoverTab = -1, contentHeight;
	private boolean reveal;
	private double rested, since;
	private long last = System.nanoTime();
	private double mx, my;

	public Bar() {
		super(Component.literal("Nox"));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}

	/** The game stays fully visible: no blur and no dark layer. */
	@Override
	public void renderBackground(GuiGraphics g, int x, int y, float delta) {}

	@Override
	public void removed() {
		trying = null;
		moving = null;
		dragging = null;
		Hud.leaving = this;
		Config.save();
	}

	/** How far the bar is open, from 0 to 1. The held item moves aside by this. */
	public static float openness() {
		return net.minecraft.client.Minecraft.getInstance().screen instanceof Bar b ? b.slide : Hud.leaving != null ? Hud.leaving.slide : 0;
	}

	/** True while the settings' "Hold to try" button of a module is held. */
	public static boolean trying(Module m) {
		return net.minecraft.client.Minecraft.getInstance().screen instanceof Bar b && b.trying == m;
	}

	// ---- drawing ----

	private void mouse() {
		var w = minecraft.getWindow();
		mx = minecraft.mouseHandler.xpos() * w.getWidth() / Math.max(1, w.getScreenWidth());
		my = minecraft.mouseHandler.ypos() * w.getHeight() / Math.max(1, w.getScreenHeight());
	}

	@Override
	public void render(GuiGraphics g, int x, int y, float delta) {
		mouse();
		Draw d = new Draw(g);
		draw(d, 1);
		d.end();
	}

	/** Draws the bar sliding out; false once it's gone. */
	boolean drawLeaving(Draw d) {
		mx = my = -1;
		draw(d, 0);
		return slide > 0.002f;
	}

	private void draw(Draw d, float to) {
		long now = System.nanoTime();
		float dt = Math.min(0.05f, (now - last) / 1e9f);
		last = now;
		since += dt;
		slide = ease(slide, to, dt, 16);
		if (to == 1 && slide > 0.998f) slide = 1;

		// The list below is what clicks act on; it's rebuilt with every picture drawn.
		List<Spot> fresh = new ArrayList<>();
		int w = d.px(WIDTH), x = d.width - Math.round(w * slide);
		d.fill(x, 0, w, d.height, BACK);
		modules(d, x, dt, fresh);
		d.fill(x, 0, w, d.px(TOP), BACK);
		tabs(d, x, dt, fresh);
		spots = fresh;
	}

	private void tabs(Draw d, int x, float dt, List<Spot> out) {
		int left = x + d.px(LEFT), h = d.px(TOP), over = -1;
		for (int i = 0; i < Modules.GROUPS.size(); i++) {
			String name = Modules.GROUPS.get(i).name();
			int w = d.textWidth(name, true), index = i;
			Spot spot = new Spot(left - d.px(7), 0, w + d.px(14), h, () -> pick(index), null, null);
			boolean hover = spot.has(mx, my);
			if (hover) over = i;
			if (i == tab) {
				if (lineX < 0) lineX = left - x;
				if (lineW == 0) lineW = w;
				lineX = ease(lineX, left - x, dt, 18);
				lineW = ease(lineW, w, dt, 18);
			}
			d.text(name, left, d.px(36), i == tab ? Draw.ACCENT : hover ? Draw.TEXT : Draw.MUTED, true, false);
			out.add(spot);
			left += w + d.px(14);
		}
		d.fill(x + Math.round(lineX), d.px(45), Math.round(lineW), d.px(3), Draw.ACCENT);

		if (over != hoverTab) {
			hoverTab = over;
			rested = 0;
		}
		rested += dt;
		if (over >= 0 && over != tab && rested > REST && dragging == null) pick(over);

		Spot close = new Spot(x + d.px(WIDTH - 42), 0, d.px(42), h, this::onClose, null, null);
		int c = close.has(mx, my) ? 0xFFFFFFFF : Draw.MUTED, cx = close.x + close.w / 2, arm = d.px(5);
		for (int i = -arm; i <= arm; i++) {
			d.fill(cx + i - 1, h / 2 + i, d.px(2), 1, c);
			d.fill(cx - i - 1, h / 2 + i, d.px(2), 1, c);
		}
		out.add(close);
	}

	private void pick(int i) {
		if (i == tab) return;
		tab = i;
		opened = null;
		scroll = scrollTo = 0;
		since = 0;
	}

	private void modules(Draw d, int x, float dt, List<Spot> out) {
		List<Module> list = Modules.GROUPS.get(tab).modules();
		int top = d.px(TOP), view = d.height - top, max = Math.max(0, contentHeight - view);
		scrollTo = Math.max(0, Math.min(max, scrollTo));
		scroll = ease(scroll, scrollTo, dt, 20);
		int y = top + d.px(2) - Math.round(scroll), start = y;
		d.g.enableScissor(x, top, d.width, d.height);
		for (int i = 0; i < list.size(); i += 2) {
			Module open = null;
			for (int c = 0; c < 2 && i + c < list.size(); c++) {
				Module m = list.get(i + c);
				if (m == opened) open = m;
				// New tiles rise into place one after another.
				float in = (float) Math.max(0, Math.min(1, (since - Math.min(i + c, 9) * 0.016) / 0.18));
				in = 1 - (1 - in) * (1 - in);
				tile(d, m, x + d.px(LEFT + c * (TILE_W + GAP)), y + d.px(10 * (1 - in)), in, top, dt, out);
			}
			y += d.px(TILE_H + GAP);
			// Sliders sit under the row of the module they belong to.
			if (open != null) {
				int h = controls(d, open, x + d.px(LEFT), y, d.px(TILE_W * 2 + GAP), top, out);
				if (reveal) {
					reveal = false;
					int bottom = y + h + d.px(GAP) - start, first = y - d.px(TILE_H + GAP) - start;
					if (bottom - scrollTo > view) scrollTo = bottom - view;
					if (first < scrollTo) scrollTo = first;
				}
				y += h + d.px(GAP);
			}
		}
		contentHeight = y - start + d.px(8);
		d.g.disableScissor();
		if (max > 0) {
			int h = Math.max(d.px(30), view * view / contentHeight);
			d.fill(d.width - Math.round(d.px(WIDTH) * (slide - 1)) - d.px(4), top + Math.round((view - h) * (scroll / max)), d.px(3), h, TRACK);
		}
	}

	private void tile(Draw d, Module m, int x, int y, float in, int top, float dt, List<Spot> out) {
		int w = d.px(TILE_W), h = d.px(TILE_H);
		if (y + h < top || y > d.height) return;
		boolean settings = !m.settings.isEmpty(), inView = my >= top && dragging == null;
		int bw = d.px(36), bh = d.px(32);
		Runnable open = settings ? () -> {
			opened = opened == m ? null : m;
			reveal = opened != null;
		} : null;
		Spot more = new Spot(x + w - bw, y + h - bh, bw, bh, open, open, null);
		Spot all = new Spot(x, y, w, h, () -> m.on = !m.on, open, null);
		boolean hover = inView && all.has(mx, my), hoverMore = settings && inView && more.has(mx, my);
		float[] a = glow.computeIfAbsent(m, k -> new float[] { m.on ? 1 : 0.5f, 0 });
		a[0] = ease(a[0], m.on ? 1 : hover ? 0.85f : 0.5f, dt, 14);
		a[1] = ease(a[1], hover ? 1 : 0, dt, 9);

		int light = Math.round(a[0] * 255);
		d.picture(pictures.computeIfAbsent(m, k -> Nox.id("textures/tile/" + m.id + ".png")), x, y, w, h, 1 + a[1] * 0.07f,
			Draw.alpha(0xFF000000 | light << 16 | light << 8 | light, in));

		int label = m.on ? Draw.alpha(Draw.ACCENT, hover && !hoverMore ? 0.5f : 0.28f) : Draw.alpha(BACK, hover && !hoverMore ? 0.5f : 0.22f);
		int tw = d.textWidth(m.name, true) + d.px(20), th = d.px(30);
		d.fill(x, y + h - th, tw, th, Draw.alpha(label, in));
		d.text(m.name, x + d.px(10), y + h - d.px(9), Draw.alpha(0xFFFFFFFF, in), true, true);
		if (settings) {
			boolean lit = hoverMore || opened == m;
			d.fill(more.x, more.y, bw, bh, Draw.alpha(lit ? 0xFFFFFFFF : Draw.alpha(BACK, 0.22f), in));
			icon(d, more.x + d.px(9), more.y + d.px(7), Draw.alpha(lit ? Draw.INK : 0xFFFFFFFF, in), !lit);
		}
		var key = Nox.keyOf(m);
		if (key != null && !key.isUnbound()) {
			String name = key.getTranslatedKeyMessage().getString().toUpperCase(java.util.Locale.ROOT);
			int kw = Math.max(d.px(24), d.textWidth(name, false) + d.px(14)), kx = x + w - kw - d.px(8), ky = y + d.px(8);
			d.fill(kx, ky, kw, d.px(24), Draw.alpha(0xCC07070A, in));
			d.centred(name, kx, kw, ky + d.px(17), Draw.alpha(0xFFFFFFFF, in), false);
		}
		if (m.on && World.paused(m)) d.text("Paused by shaders", x + d.px(10), y + d.px(22), Draw.alpha(0xFFFFFFFF, in), false, true);
		if (m.on) d.frame(x, y, w, h, d.px(3), Draw.alpha(Draw.ACCENT, in));
		out.add(all);
		if (settings) out.add(more);
	}

	/** Two small sliders. */
	private static void icon(Draw d, int x, int y, int colour, boolean shadow) {
		int[][] parts = { { 1, 4, 7, 2 }, { 12, 4, 5, 2 }, { 8, 2, 3, 6 }, { 1, 12, 3, 2 }, { 8, 12, 9, 2 }, { 4, 10, 3, 6 } };
		for (int pass = shadow ? 0 : 1; pass < 2; pass++) {
			for (int[] p : parts) d.fill(x + d.px(p[0]), y + d.px(p[1]) + (pass == 0 ? 1 : 0), d.px(p[2]), d.px(p[3]), pass == 0 ? Draw.alpha(0xFF000000, 0.6f) : colour);
		}
	}

	private int controls(Draw d, Module m, int x, int y, int w, int top, List<Spot> out) {
		int pad = d.px(14), inner = w - pad * 2, h = pad;
		for (Setting s : m.settings) h += height(d, s) + d.px(12);
		if (m.tryLabel != null) h += d.px(38 + 12);
		h += d.px(2);
		d.fill(x, y, w, h, PANEL);
		int at = y + pad, left = x + pad;
		for (Setting s : m.settings) {
			d.text(s.label, left, at + d.px(14), 0xFFC9C8D6, false, false);
			int row = at + d.px(24);
			switch (s) {
				case Range r -> range(d, m, r, left, at, row, inner, out);
				case Choice c -> {
					int gap = d.px(4), n = c.options.size(), bw = (inner - gap * (n - 1)) / n;
					for (int i = 0; i < n; i++) {
						String o = c.options.get(i);
						Spot b = new Spot(left + i * (bw + gap), row, bw, d.px(34), () -> { c.set(o); m.on = true; }, null, null);
						d.fill(b.x, b.y, b.w, b.h, c.is(o) ? Draw.ACCENT : FIELD);
						d.centred(o, b.x, b.w, b.y + d.px(22), c.is(o) ? Draw.INK : b.has(mx, my) ? 0xFFFFFFFF : 0xFFC9C8D6, false);
						out.add(b);
					}
				}
				case Colour c -> colours(d, m, c, left, row, inner, out);
			}
			at += height(d, s) + d.px(12);
		}
		if (m.tryLabel != null) {
			Spot b = new Spot(left, at, inner, d.px(38), () -> { m.on = true; trying = m; View.tryOut(m); }, null, null);
			boolean held = trying == m;
			d.fill(b.x, b.y, b.w, b.h, held ? Draw.ACCENT : b.has(mx, my) ? 0xFF34324F : FIELD);
			d.centred(m.tryLabel, b.x, b.w, b.y + d.px(24), held ? Draw.INK : Draw.TEXT, false);
			out.add(b);
		}
		return h;
	}

	private static int height(Draw d, Setting s) {
		return d.px(s instanceof Range ? 52 : s instanceof Choice ? 58 : 54);
	}

	private void range(Draw d, Module m, Range r, int x, int y, int row, int w, List<Spot> out) {
		String value = r.format.apply(r.get());
		d.text(value, x + w - d.textWidth(value, false), y + d.px(14), Draw.TEXT, false, false);
		int knob = d.px(12), full = w - knob, mid = row + d.px(14);
		int at = (int) Math.round(full * (r.get() - r.min) / (r.max - r.min));
		d.fill(x, mid - d.px(3), w, d.px(6), TRACK);
		d.fill(x, mid - d.px(3), at + knob / 2, d.px(6), Draw.ACCENT);
		d.fill(x + at, mid - d.px(11), knob, d.px(22), 0xFFFFFFFF);
		// Moving a slider switches its module on, so a change is always visible.
		Drag drag = (px, py) -> {
			r.set(r.min + (px - x - knob / 2.0) / full * (r.max - r.min));
			m.on = true;
		};
		out.add(new Spot(x, row, w, d.px(28), null, null, drag));
	}

	private void colours(Draw d, Module m, Colour c, int x, int row, int w, List<Spot> out) {
		int size = d.px(30), step = size + d.px(8), at = x;
		for (int rgb : c.swatches) {
			d.fill(at, row, size, size, 0xFF000000 | rgb);
			if (c.rgb() == rgb) d.frame(at - d.px(3), row - d.px(3), size + d.px(6), size + d.px(6), d.px(2), 0xFFFFFFFF);
			out.add(new Spot(at, row, size, size, () -> { c.set(rgb); m.on = true; }, null, null));
			at += step;
		}
		// Any other colour: across for the colour, up and down for light and dark.
		int left = at, rest = x + w - at, cols = 48;
		for (int i = 0; i < cols; i++) {
			int from = left + rest * i / cols, to = left + rest * (i + 1) / cols, hue = java.awt.Color.HSBtoRGB((i + 0.5f) / cols, 1, 1) | 0xFF000000;
			d.g.fillGradient(from, row, to, row + size / 2, 0xFFFFFFFF, hue);
			d.g.fillGradient(from, row + size / 2, to, row + size, hue, 0xFF000000);
		}
		boolean own = true;
		for (int rgb : c.swatches) own &= rgb != c.rgb();
		if (own) {
			d.frame(left - d.px(3), row - d.px(3), rest + d.px(6), size + d.px(6), d.px(2), 0xFFFFFFFF);
			d.fill(left + rest - size, row, size, size, 0xFF000000 | c.rgb());
		}
		out.add(new Spot(left, row, rest, size, null, null, (px, py) -> {
			int hue = java.awt.Color.HSBtoRGB((float) clamp((px - left) / rest) * 0.999f, 1, 1) | 0xFF000000;
			float v = (float) clamp((py - row) / size);
			c.set(v < 0.5f ? Draw.mix(0xFFFFFFFF, hue, v * 2) : Draw.mix(hue, 0xFF000000, v * 2 - 1));
			m.on = true;
		}));
	}

	private static double clamp(double v) {
		return Math.max(0, Math.min(1, v));
	}

	private static float ease(float from, float to, float dt, float speed) {
		return from + (to - from) * (1 - (float) Math.exp(-dt * speed));
	}

	// ---- mouse and keys ----

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
		mouse();
		if (slide < 0.5f) return true;
		float u = Draw.scale(minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight());
		boolean inBar = mx >= minecraft.getWindow().getWidth() - WIDTH * u, inList = my >= TOP * u;
		if (inBar) {
			// The last one drawn is on top. Tiles scrolled under the categories can't be clicked there.
			for (int i = spots.size() - 1; i >= 0; i--) {
				Spot s = spots.get(i);
				if (!s.has(mx, my) || !inList && s.y != 0) continue;
				if (e.button() == 0 && s.drag != null) {
					dragging = s.drag;
					dragging.to(mx, my);
				} else {
					Runnable act = e.button() == 0 ? s.click : e.button() == 1 ? s.rightClick : null;
					if (act == null) return true;
					act.run();
					minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.12f));
				}
				return true;
			}
			return true;
		}
		if (e.button() == 0) {
			moving = withDraw(d -> {
				Module m = Hud.at(d, mx, my);
				if (m != null) {
					int[] r = Hud.place(d, m);
					grabX = mx - r[0];
					grabY = my - r[1];
				}
				return m;
			});
		}
		return true;
	}

	/** Measuring needs the same helper as drawing. */
	private <T> T withDraw(java.util.function.Function<Draw, T> f) {
		Draw d = new Draw(new GuiGraphics(minecraft, new net.minecraft.client.gui.render.state.GuiRenderState(), 0, 0));
		T out = f.apply(d);
		d.end();
		return out;
	}

	@Override
	public void mouseMoved(double x, double y) {
		mouse();
		if (dragging != null) dragging.to(mx, my);
		if (moving != null) {
			withDraw(d -> {
				int[] r = Hud.place(d, moving);
				// Dropped against the bar means the right edge of the screen, which the bar covers.
				boolean edge = mx - grabX >= Hud.beside(d, r[2]) - d.px(4);
				moving.x = edge ? 0.988f : (float) clamp((mx - grabX) / Math.max(1, d.width - r[2]));
				moving.y = (float) clamp((my - grabY) / Math.max(1, d.height - r[3]));
				return null;
			});
		}
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		dragging = null;
		moving = null;
		trying = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		scrollTo -= (float) dy * 70 * Draw.scale(minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (Nox.BAR.matches(e)) {
			onClose();
			return true;
		}
		return super.keyPressed(e);
	}
}
