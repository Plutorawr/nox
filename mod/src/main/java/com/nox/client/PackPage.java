package com.nox.client;

import com.nox.client.Draw.Type;
import com.nox.client.Mixer.Group;
import com.nox.client.Mixer.Kind;
import com.nox.client.Mixer.Library;
import com.nox.client.Mixer.Source;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The menu's page for taking single textures from the installed packs. */
final class PackPage {
	private static final int TILE = 132, TILE_H = 124, STRIP = 32, GAP = 10, PANEL = 286, PAD = 26, TOP = 130, ROW = 60;
	private final Menu menu;
	private final Minecraft mc = Minecraft.getInstance();
	private int tab;
	private Library from;
	private List<Group> list = List.of();
	private final int[] counts = new int[Kind.values().length + 1];
	private Group opened, shown;
	private float scroll, scrollTo, panelScroll, panelTo, side;
	private boolean reveal;
	/** The menu is fading away: what it shows stays as it was. */
	boolean leaving;

	PackPage(Menu menu) {
		this.menu = menu;
	}

	void refill() {
		scroll = scrollTo = 0;
		List<Group> all = from == null ? List.of() : from.groups();
		String find = menu.query.toLowerCase(Locale.ROOT).trim();
		List<Group> found = all.stream().filter(g -> g.name().toLowerCase(Locale.ROOT).contains(find)).toList();
		java.util.Arrays.fill(counts, 0);
		counts[0] = found.size();
		for (Group g : found) counts[g.kind().ordinal() + 1]++;
		list = new ArrayList<>(tab == 0 ? found : found.stream().filter(g -> g.kind().ordinal() == tab - 1).toList());
		if (opened != null && !list.contains(opened)) opened = null;
	}

	void close() {
		opened = null;
		from = null;
		list = List.of();
		Mixer.free(mc);
	}

	void scroll(double mx, float by, float u, int width) {
		if (opened != null && mx >= width - (PANEL + PAD) * u) panelTo -= by;
		else scrollTo -= by;
	}

	/** Left of the close button. Returns where there's room for the search. */
	int buttons(Draw d, int right, int y, int h) {
		boolean busy = Mixer.busy(), ready = Mixer.changed() && !busy;
		String label = busy ? "Applying" : "Apply";
		int w = d.textWidth(label, Type.TEXT) + d.px(32), x = right - d.px(10) - w, r = d.px(8);
		boolean hover = ready && menu.spot(x, y, w, h, () -> Mixer.apply(mc));
		d.round(x, y, w, h, r, ready ? hover ? 0xFFFFFFFF : Draw.ACCENT : Draw.alpha(Draw.BLACK, 0.38f));
		d.centred(label, x, w, y + d.px(24), ready ? Draw.INK : Draw.SOFT, Type.TEXT);
		if (!Mixer.any() || busy) return x;
		w = d.textWidth("Reset", Type.TEXT) + d.px(32);
		x -= d.px(10) + w;
		hover = menu.spot(x, y, w, h, Mixer::reset);
		d.round(x, y, w, h, r, Draw.alpha(Draw.BLACK, hover ? 0.6f : 0.38f));
		d.centred("Reset", x, w, y + d.px(24), Draw.TEXT, Type.TEXT);
		return x;
	}

	void draw(Draw d, float dt, int start) {
		Library now = leaving ? from : Mixer.library(mc);
		if (now != from) {
			from = now;
			refill();
			menu.since = 0;
		}
		if (from == null) {
			d.text("Reading your packs", start, d.px(108), Draw.SOFT, Type.TEXT);
			return;
		}
		if (from.groups().isEmpty()) {
			d.text("No resource packs yet", start, d.px(108), Draw.SOFT, Type.TEXT);
			return;
		}
		String[] names = new String[counts.length];
		names[0] = "All";
		for (Kind k : Kind.values()) names[k.ordinal() + 1] = k.label;
		menu.tabs(d, dt, names, counts, tab, i -> {
			tab = i;
			refill();
			menu.since = 0;
		});
		side = Menu.near(side, opened != null ? 1 : 0, dt, 16);
		if (opened != null) shown = opened;
		grid(d, dt, start);
		if (side > 0.004f && shown != null) {
			float was = d.fade;
			d.fade = was * side;
			panel(d, dt);
			d.fade = was;
		}
	}

	private void grid(Draw d, float dt, int left) {
		int top = d.px(TOP), gap = d.px(GAP), h = d.px(TILE_H), view = d.height - top;
		int w = Math.max(d.px(TILE), d.width - left - d.px(PAD) - (opened != null ? d.px(PANEL + 12) : 0));
		int columns = Math.max(1, (w + gap) / (d.px(TILE) + gap)), tile = (w - gap * (columns - 1)) / columns;
		int content = (list.size() + columns - 1) / columns * (h + gap) + d.px(PAD) - gap, max = Math.max(0, content - view);
		if (reveal && opened != null) {
			// The list gets narrower beside the choices, which moves the chosen one.
			int at = list.indexOf(opened) / columns * (h + gap);
			if (at < scrollTo || at + h + gap > scrollTo + view) scroll = scrollTo = Math.max(0, at - (view - h) / 2f);
		}
		reveal = false;
		scrollTo = Math.max(0, Math.min(max, scrollTo));
		scroll = Menu.near(scroll, scrollTo, dt, 20);
		menu.clip(d, left, top, d.width, d.height);
		float was = d.fade;
		// Only what's on screen: there can be thousands.
		int first = (int) (scroll / (h + gap)) * columns, last = Math.min(list.size(), first + (view / (h + gap) + 2) * columns);
		for (int i = first; i < last; i++) {
			float in = menu.rise(i - first);
			d.fade = was * in;
			tile(d, list.get(i), left + i % columns * (tile + gap), top + i / columns * (h + gap) - Math.round(scroll) + d.px(10 * (1 - in)), tile, h);
		}
		d.fade = was;
		menu.unclip(d);
		if (list.isEmpty()) d.centred("Nothing found", left, w, top + d.px(50), Draw.SOFT, Type.TEXT);
		if (max > 0) {
			int bar = (int) Math.max(d.px(36), (long) view * view / content), room = view - d.px(8) - bar;
			d.round(left + w + d.px(4), top + Math.round(room * scroll / max), d.px(3), bar, d.px(1.5), 0x4DFFFFFF);
		}
	}

	private void tile(Draw d, Group g, int x, int y, int w, int h) {
		int strip = d.px(STRIP), art = h - strip, r = d.px(8);
		boolean own = Mixer.choice(g) != null, hover = menu.spot(x, y, w, h, () -> {
			opened = opened == g ? null : g;
			reveal = opened != null;
			panelScroll = panelTo = 0;
		});
		d.round(x, y, w, art, r, Draw.alpha(Draw.BLACK, hover ? 0.52f : 0.34f), Draw.TOP);
		d.round(x, y + art, w, strip, r, own ? Draw.ACCENT : Draw.alpha(Draw.BLACK, hover ? 0.66f : 0.54f), Draw.BOTTOM);
		picture(d, from.now(g), g, x, y, w, art, d.px(56));
		d.text(cut(d, g.name(), w - d.px(20), Type.SMALL), x + d.px(10), y + art + d.px(20), own ? Draw.INK : Draw.TEXT, Type.SMALL);
		if (opened == g) d.outline(x, y, w, h, r, d.px(2), Draw.ACCENT);
	}

	/** As big as fits, in whole steps where possible, so the pixels stay even. */
	private void picture(Draw d, Source s, Group g, int x, int y, int w, int h, int size) {
		var file = g.from(s);
		if (file == null) return;
		var t = Mixer.thumb(mc, s, file);
		if (t.picture == null) return;
		double by = Math.min((double) size / t.h, Math.min((double) size * 1.6, w - d.px(16)) / t.w);
		if (by > 1) by = Math.floor(by);
		int pw = Math.max(1, (int) Math.round(t.w * by)), ph = Math.max(1, (int) Math.round(t.h * by));
		d.picture(t.picture, x + (w - pw) / 2, y + (h - ph) / 2, pw, ph, 0xFFFFFFFF);
	}

	private static String cut(Draw d, String s, int w, Type t) {
		if (d.textWidth(s, t) <= w) return s;
		int end = s.length();
		while (end > 1 && d.textWidth(s.substring(0, end).trim() + "...", t) > w) end = s.offsetByCodePoints(end, -1);
		return s.substring(0, end).trim() + "...";
	}

	private void panel(Draw d, float dt) {
		Group g = shown;
		List<Source> who = from.of(g);
		int w = d.px(PANEL), x = d.width - d.px(PAD) - w + d.px(16 * (1 - side)), top = d.px(TOP), pad = d.px(16), inner = w - pad * 2, step = d.px(ROW);
		int content = d.px(60) + (who.size() + 1) * step + d.px(8), h = Math.min(content, d.height - top - d.px(PAD));
		panelTo = Math.max(0, Math.min(content - h, panelTo));
		panelScroll = Menu.near(panelScroll, panelTo, dt, 20);
		d.round(x, top, w, h, d.px(8), Draw.alpha(Draw.BLACK, 0.5f));
		menu.spot(x, top, w, h, null);
		menu.clip(d, x, top, x + w, top + h);
		int y = top + pad - Math.round(panelScroll), left = x + pad;
		d.text(cut(d, g.name(), inner, Type.MID), left, y + d.px(21), Draw.TEXT, Type.MID);
		y += d.px(44);
		// First the way it is without a choice, then everyone who has one.
		for (int i = -1; i < who.size(); i++) {
			Source s = i < 0 ? null : who.get(i);
			boolean on = s == null ? from.source(Mixer.choice(g)) == null : s.id().equals(Mixer.choice(g));
			int rh = step - d.px(6), art = d.px(54);
			boolean hover = menu.spot(left, y, inner, rh, () -> Mixer.choose(g, s));
			d.round(left, y, inner, rh, d.px(6), on ? Draw.ACCENT : hover ? 0x2EFFFFFF : 0x1AFFFFFF);
			picture(d, s == null ? from.usual(g) : s, g, left + d.px(4), y, art, rh, d.px(40));
			d.text(cut(d, s == null ? "Pack order" : s.name(), inner - art - d.px(24), Type.TEXT), left + art + d.px(14), y + rh / 2 + d.px(5), on ? Draw.INK : Draw.TEXT, Type.TEXT);
			y += step;
		}
		menu.unclip(d);
	}
}
