package com.nox.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.nox.client.Draw.Type;
import com.nox.client.Setting.Choice;
import com.nox.client.Setting.Colour;
import com.nox.client.Setting.Picks;
import com.nox.client.Setting.Range;
import net.minecraft.SharedConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Nox's menu: dark glass over the blurred game. Sizes below are design pixels. */
public final class Menu extends Screen {
	private static final int SIDE = 216, PAD = 26, HEAD = 130, TILE = 208, TILE_H = 136, STRIP = 38, GAP = 12, PANEL = 286, R = 8;
	private static final int MODULES = 0, KEYS = 1, SETTINGS = 2;
	static final int WAYS = 3, PACKS = 4;
	private static final String[] TITLES = { "Modules", "Keys", "Settings", "Waypoints", "Packs" }, SORTS = { "On first", "A to Z", "By category" };

	/** Something clickable, in screen pixels. `of` is the module it changes, if any. */
	private record Spot(int x, int y, int w, int h, Runnable click, Runnable rightClick, Drag drag, Module of) {
		boolean has(double mx, double my) {
			return mx >= x && my >= y && mx < x + w && my < y + h;
		}
	}

	private interface Drag {
		void to(double mx, double my);
	}

	/** How a tile looks right now, on its way to how it should look. */
	private static final class Look {
		float on, hover, x = -1, y, w;
	}

	// Kept while playing, so the menu opens where it was left.
	private static int tab, sort;
	private static float scroll;

	private final Map<Module, Look> looks = new HashMap<>();
	private List<Module> list = List.of();
	private List<Spot> spots = new ArrayList<>(), fresh = new ArrayList<>();
	/** The part of the screen that's drawn in and clickable: left, top, right, bottom. */
	private int[] clip;
	private boolean live;
	private int page;
	private Module opened, shown;
	String query = "";
	private final PackPage packs = new PackPage(this);
	private boolean typing, reveal;
	private KeyMapping binding;
	/** How far the lists of keys and waypoints are scrolled. */
	private float rows, rowsTo;
	private int rowsMax;
	private Waypoints.Point naming, deleting;
	private Field name;

	private boolean arranging;
	private Module moving;
	private double grabX, grabY;

	private Drag dragging;
	private Module dragged, trying, toTry;
	private double tryLeft;

	/** From 0 to 1: the menu is open, everything steps aside for the game, the HUD is being moved, the settings are open. */
	private float slide, peek, arrange, side;
	private float lineX = -1, lineW, scrollTo = scroll, panelScroll, panelScrollTo;
	private float blur;
	private int panelMax;
	/** False while the key that opened the menu is still held down. */
	private boolean armed = !Nox.MENU.isDown() && !Nox.WAY_LIST.isDown();
	double since;
	private long last = System.nanoTime();
	private double mx, my;

	public Menu() {
		this(MODULES);
	}

	Menu(int page) {
		super(Component.literal("Nox"));
		this.page = page;
		sorted();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}

	@Override
	public void renderBackground(GuiGraphics g, int x, int y, float delta) {
		if (blur > 0) g.blurBeforeThisStratum();
	}

	@Override
	public void removed() {
		named();
		packs.leaving = true;
		trying = toTry = moving = dragged = null;
		dragging = null;
		binding = null;
		opened = null;
		arranging = false;
		Hud.leaving = this;
		Config.save();
	}

	private static Menu current() {
		Screen s = Minecraft.getInstance().screen;
		return s instanceof Menu m ? m : s == null ? Hud.leaving : null;
	}

	/** How strongly the game is blurred behind the menu, in screen pixels; 0 without the menu. */
	static float blur() {
		Menu m = current();
		return m == null ? 0 : m.blur;
	}

	/** From 0 to 1: only the settings are visible, on the right. Things they'd cover move aside by this. */
	static float aside() {
		Menu m = current();
		return m == null ? 0 : m.peek;
	}

	/** How much of the right side the settings take. */
	static int panelWidth(Draw d) {
		return d.px(PANEL + PAD + GAP);
	}

	/** True while the settings' "Hold to try" button of a module is held. */
	public static boolean trying(Module m) {
		return Minecraft.getInstance().screen instanceof Menu b && b.trying == m;
	}

	/** True while the counters are being placed; the menu draws them itself then. */
	boolean arranging() {
		return arranging;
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

	/** Draws the menu fading away; false once it's gone. */
	boolean drawLeaving(Draw d) {
		mx = my = -1;
		d.g.nextStratum();
		if (blur > 0) d.g.blurBeforeThisStratum();
		draw(d, 0);
		return slide > 0.01f;
	}

	private void draw(Draw d, float to) {
		long now = System.nanoTime();
		float dt = Math.min(0.05f, (now - last) / 1e9f);
		last = now;
		since += dt;
		slide = near(slide, to, dt, 16);
		tryLeft -= dt;
		// While something is tried or dragged, the rest steps aside so the change is visible in the game.
		boolean show = trying != null || toTry != null || tryLeft > 0 || dragging != null && dragged != null && visible(dragged);
		peek = near(peek, show ? 1 : 0, dt, 18);
		arrange = near(arrange, arranging ? 1 : 0, dt, 18);
		side = near(side, opened != null ? 1 : 0, dt, 16);
		if (toTry != null && peek > 0.9f) {
			View.tryOut(toTry);
			toTry = null;
			tryLeft = 0.8;
		}

		// The list below is what clicks act on; it's rebuilt with every picture drawn.
		fresh = new ArrayList<>();
		clip = new int[] { 0, 0, d.width, d.height };
		float menu = slide * (1 - peek) * (1 - arrange);
		blur = Modules.MENU_BLUR.get() * d.u * menu;
		d.fill(0, 0, d.width, d.height, Draw.alpha(Draw.BLACK, Modules.MENU_DARK.get() / 100 * slide * (1 - peek) * (1 - arrange * 0.65f)));

		live = !arranging;
		d.fade = menu;
		if (menu > 0.004f) {
			sidebar(d);
			header(d);
			if (page == MODULES) {
				tabs(d, dt);
				grid(d, dt);
			} else if (page == KEYS) keys(d, dt);
			else if (page == WAYS) waypoints(d, dt);
			else if (page == PACKS) packs(d, dt);
			else settings(d);
		}
		if (opened != null) shown = opened;
		if (side > 0.004f && page == MODULES && shown != null) {
			d.fade = slide * (1 - arrange) * side;
			panel(d, dt);
		}
		if (arranging) {
			live = true;
			d.fade = slide * arrange;
			arrange(d);
		}
		d.fade = 1;
		spots = fresh;
	}

	/** Modules whose effect can be seen while their settings change. */
	private static boolean visible(Module m) {
		return m != Modules.MENU && !Modules.GROUPS.getLast().modules().contains(m);
	}

	/** Makes a place clickable, as far as it's inside the part that's shown. True while the mouse is on it. */
	private boolean spot(int x, int y, int w, int h, Runnable click, Runnable rightClick, Drag drag, Module of) {
		if (!live) return false;
		int left = Math.max(x, clip[0]), top = Math.max(y, clip[1]);
		Spot s = new Spot(left, top, Math.min(x + w, clip[2]) - left, Math.min(y + h, clip[3]) - top, click, rightClick, drag, of);
		fresh.add(s);
		return dragging == null && s.has(mx, my);
	}

	boolean spot(int x, int y, int w, int h, Runnable click) {
		return spot(x, y, w, h, click, null, null, null);
	}

	void clip(Draw d, int x, int y, int right, int bottom) {
		clip = new int[] { x, y, right, bottom };
		d.g.enableScissor(x, y, right, bottom);
	}

	void unclip(Draw d) {
		clip = new int[] { 0, 0, d.width, d.height };
		d.g.disableScissor();
	}

	private void sidebar(Draw d) {
		d.fill(0, 0, d.px(SIDE), d.height, Draw.alpha(Draw.BLACK, 0.3f));
		int logo = d.px(24);
		d.picture(Shapes.logo(logo), d.px(23), d.px(29), logo, logo, Draw.ACCENT);
		d.text("Nox", d.px(58), d.px(50), Draw.TEXT, Type.MID);
		int y = d.px(82);
		nav(d, y, "menu-mods", "Modules", page == MODULES, () -> open(MODULES));
		nav(d, y + d.px(46), "menu-hud", "Move HUD", false, () -> arranging = true);
		nav(d, y + d.px(92), "menu-keys", "Keys", page == KEYS, () -> open(KEYS));
		nav(d, y + d.px(138), "ways", "Waypoints", page == WAYS, () -> open(WAYS));
		nav(d, y + d.px(184), "map", "Map", false, () -> Nox.openMap(minecraft));
		nav(d, y + d.px(230), "packs", "Packs", page == PACKS, () -> open(PACKS));
		nav(d, y + d.px(276), "sliders", "Settings", page == SETTINGS, () -> open(SETTINGS));

		int face = d.px(34), top = d.height - d.px(16) - face;
		if (minecraft.player != null) PlayerFaceRenderer.draw(d.g, minecraft.player.getSkin(), d.px(22), top, face, Draw.alpha(0xFFFFFFFF, d.fade));
		d.text(minecraft.getUser().getName(), d.px(67), top + d.px(14), Draw.TEXT, Type.TEXT);
		d.text(SharedConstants.getCurrentVersion().name(), d.px(67), top + d.px(31), Draw.SOFT, Type.SMALL);
	}

	private void nav(Draw d, int y, String icon, String name, boolean on, Runnable click) {
		int x = d.px(12), w = d.px(SIDE - 24), h = d.px(42);
		boolean hover = spot(x, y, w, h, click);
		if (on || hover) d.round(x, y, w, h, d.px(R), on ? 0x24FFFFFF : 0x14FFFFFF);
		d.icon(icon, x + d.px(12), y, d.px(20), h, d.px(20), 1.7, on ? Draw.ACCENT : hover ? Draw.TEXT : Draw.SOFT);
		d.text(name, x + d.px(44), y + h / 2 + d.px(5), on || hover ? Draw.TEXT : Draw.SOFT, Type.TEXT);
	}

	private void open(int to) {
		if (to == page) return;
		if (page == PACKS) packs.close();
		page = to;
		lineX = -1;
		if (!query.isEmpty()) search("");
		opened = null;
		typing = false;
		binding = null;
		rows = rowsTo = 0;
		since = 0;
	}

	private void header(Draw d) {
		int y = d.px(24), h = d.px(38), r = d.px(R), right = d.width - d.px(PAD) - h;
		d.text(TITLES[page], d.px(SIDE + PAD), d.px(56), Draw.TEXT, Type.HEAD);
		boolean hover = spot(right, y, h, h, this::onClose);
		if (hover) d.round(right, y, h, h, r, 0x1FFFFFFF);
		d.icon("close", right, y, h, h, d.px(20), 1.7, hover ? Draw.TEXT : Draw.SOFT);
		if (page == WAYS && minecraft.player != null) {
			int w = d.textWidth("New", Type.TEXT) + d.px(50), x = right - d.px(10) - w;
			hover = spot(x, y, w, h, () -> minecraft.setScreen(new NewWaypoint(true)));
			d.round(x, y, w, h, r, hover ? 0xFFFFFFFF : Draw.ACCENT);
			d.icon("plus", x + d.px(12), y, d.px(17), h, d.px(17), 2, Draw.INK);
			d.text("New", x + d.px(36), y + d.px(24), Draw.INK, Type.TEXT);
		}
		if (page == PACKS) {
			int room = packs.buttons(d, right, y, h), title = d.px(SIDE + PAD) + d.textWidth(TITLES[page], Type.HEAD) + d.px(20);
			int w = Math.min(d.px(220), room - d.px(10) - title);
			if (w > d.px(80)) searchField(d, room - d.px(10) - w, y, w, h);
		}
		if (page != MODULES) return;

		int w = d.textWidth(SORTS[sort], Type.TEXT) + d.px(50), x = right - d.px(10) - w;
		hover = spot(x, y, w, h, () -> {
			sort = (sort + 1) % SORTS.length;
			refill();
		});
		d.round(x, y, w, h, r, Draw.alpha(Draw.BLACK, hover ? 0.6f : 0.38f));
		d.icon("sort", x + d.px(12), y, d.px(17), h, d.px(17), 1.7, Draw.SOFT);
		d.text(SORTS[sort], x + d.px(38), y + d.px(24), Draw.TEXT, Type.TEXT);

		w = d.px(220);
		searchField(d, x - d.px(10) - w, y, w, h);
	}

	private void searchField(Draw d, int x, int y, int w, int h) {
		int r = d.px(R);
		boolean hover = spot(x, y, w, h, () -> typing = true);
		d.round(x, y, w, h, r, Draw.alpha(Draw.BLACK, hover || typing ? 0.6f : 0.38f));
		if (typing) d.outline(x, y, w, h, r, d.px(2), Draw.ACCENT);
		d.icon("search", x + d.px(12), y, d.px(17), h, d.px(17), 1.7, Draw.SOFT);
		int left = x + d.px(38);
		d.text(query.isEmpty() && !typing ? "Search" : query, left, y + d.px(24), query.isEmpty() ? Draw.SOFT : Draw.TEXT, Type.TEXT);
		if (typing && System.currentTimeMillis() / 530 % 2 == 0) d.fill(left + d.textWidth(query, Type.TEXT) + d.px(1), y + d.px(10), Math.max(1, d.px(1.5)), d.px(18), Draw.TEXT);
	}

	private void tabs(Draw d, float dt) {
		var groups = Modules.GROUPS;
		tabs(d, dt, groups.stream().map(g -> g.name()).toArray(String[]::new), groups.stream().mapToInt(g -> g.modules().size()).toArray(), tab, i -> {
			tab = i;
			refill();
		});
	}

	void tabs(Draw d, float dt, String[] names, int[] counts, int chosen, java.util.function.IntConsumer pick) {
		int start = d.px(SIDE + PAD), left = start, y = d.px(80), h = d.px(36);
		int all = 0;
		for (int i = 0; i < names.length; i++) all += d.textWidth(names[i] + counts[i], Type.TEXT) + d.px(32);
		boolean narrow = start + all > d.width;
		for (int i = 0; i < names.length; i++) {
			String count = narrow ? "" : String.valueOf(counts[i]);
			int name = d.textWidth(names[i], Type.TEXT), w = name + d.px(6) + d.textWidth(count, Type.SMALL), index = i;
			boolean hover = spot(left - d.px(10), y, w + d.px(20), h, () -> {
				if (index != chosen) pick.accept(index);
			});
			if (i == chosen) {
				if (lineX < 0) {
					lineX = left - start;
					lineW = w;
				}
				lineX = near(lineX, left - start, dt, 18);
				lineW = near(lineW, w, dt, 18);
			}
			d.text(names[i], left, y + d.px(22), i == chosen || hover ? Draw.TEXT : Draw.SOFT, Type.TEXT);
			d.text(count, left + name + d.px(6), y + d.px(22), Draw.SOFT, Type.SMALL);
			left += w + d.px(26);
		}
		d.round(start + Math.round(lineX), y + h - d.px(3), Math.round(lineW), d.px(3), d.px(1.5), Draw.ACCENT);
	}

	/** The list in its new order, from the top. Switching a module doesn't move it until then. */
	private void refill() {
		scroll = scrollTo = 0;
		since = 0;
		looks.clear();
		sorted();
	}

	private void sorted() {
		var all = new ArrayList<>(Modules.GROUPS.get(tab).modules());
		String find = query.toLowerCase(Locale.ROOT).trim();
		all.removeIf(m -> !m.name.toLowerCase(Locale.ROOT).contains(find));
		if (sort == 0) all.sort(Comparator.comparing(m -> !m.on));
		if (sort == 1) all.sort(Comparator.comparing(m -> m.name));
		list = all;
		if (opened != null && !all.contains(opened)) opened = null;
	}

	private void grid(Draw d, float dt) {
		int left = d.px(SIDE + PAD), top = d.px(HEAD), gap = d.px(GAP), h = d.px(TILE_H), view = d.height - top;
		int w = Math.max(d.px(TILE), d.width - left - d.px(PAD) - (opened != null ? d.px(PANEL + GAP) : 0));
		int columns = Math.max(1, (w + gap) / (d.px(TILE) + gap)), tile = (w - gap * (columns - 1)) / columns;
		int content = (list.size() + columns - 1) / columns * (h + gap) + d.px(PAD) - gap, max = Math.max(0, content - view);
		if (reveal && opened != null) {
			// The list gets narrower beside the settings, which can push the chosen tile out of sight.
			int at = list.indexOf(opened) / columns * (h + gap);
			if (at < scrollTo) scrollTo = at;
			if (at + h + gap > scrollTo + view) scrollTo = at + h + gap - view;
		}
		reveal = false;
		scrollTo = Math.max(0, Math.min(max, scrollTo));
		scroll = near(scroll, scrollTo, dt, 20);

		clip(d, left, top, d.width, d.height);
		float menu = d.fade;
		for (int i = 0; i < list.size(); i++) {
			Module m = list.get(i);
			Look look = looks.computeIfAbsent(m, k -> new Look());
			float x = i % columns * (tile + gap), y = i / columns * (h + gap);
			if (look.x < 0) {
				look.on = m.on ? 1 : 0;
				look.x = x;
				look.y = y;
				look.w = tile;
			}
			look.x = near(look.x, x, dt, 18);
			look.y = near(look.y, y, dt, 18);
			look.w = near(look.w, tile, dt, 18);
			// New tiles rise into place one after another.
			float in = rise(i);
			d.fade = menu * in;
			tile(d, m, look, left + Math.round(look.x), top + Math.round(look.y - scroll) + d.px(10 * (1 - in)), Math.round(look.w), h, dt);
		}
		d.fade = menu;
		unclip(d);
		if (list.isEmpty()) d.centred("Nothing found", left, w, top + d.px(50), Draw.SOFT, Type.TEXT);
		if (max > 0) {
			int bar = Math.max(d.px(36), view * view / content), room = view - d.px(8) - bar;
			d.round(left + w + d.px(4), top + Math.round(room * scroll / max), d.px(3), bar, d.px(1.5), 0x4DFFFFFF);
		}
	}

	float rise(int i) {
		float in = (float) clamp((since - Math.min(i, 14) * 0.014) / 0.2);
		return 1 - (1 - in) * (1 - in) * (1 - in);
	}

	private void tile(Draw d, Module m, Look look, int x, int y, int w, int h, float dt) {
		if (y + h < clip[1] || y > clip[3]) return;
		boolean settings = !m.settings.isEmpty();
		int strip = d.px(STRIP), art = h - strip, r = d.px(R), more = d.px(40);
		Runnable open = settings ? () -> choose(m) : null;
		boolean hover = spot(x, y, w, h, () -> m.on = !m.on, open, null, m);
		boolean hoverMore = settings && spot(x + w - more, y + art, more, strip, open, open, null, m);
		look.on = near(look.on, m.on ? 1 : 0, dt, 18);
		look.hover = near(look.hover, hover ? 1 : 0, dt, 16);

		d.round(x, y, w, art, r, Draw.alpha(Draw.BLACK, 0.34f + 0.18f * look.hover), Draw.TOP);
		d.round(x, y + art, w, strip, r, Draw.mix(Draw.alpha(Draw.BLACK, 0.54f + 0.12f * look.hover), Draw.ACCENT, look.on), Draw.BOTTOM);
		// Even steps, so the icon stays in the middle while it grows.
		int size = d.px(44) + Math.round(d.px(4) * look.hover / 2) * 2;
		d.icon(m.id, x, y, w, art, size, 1.4, Draw.mix(0xCCFFFFFF, Draw.ACCENT, look.on));

		int ink = Draw.mix(Draw.TEXT, Draw.INK, look.on);
		d.text(m.name, x + d.px(12), y + art + d.px(25), ink, Type.TITLE);
		if (settings) {
			boolean lit = hoverMore || opened == m;
			if (lit) d.round(x + w - more, y + art, more, strip, r, m.on ? 0x2E0B0B11 : 0x38FFFFFF, Draw.BOTTOM_RIGHT);
			d.icon("sliders", x + w - more, y + art, more, strip, d.px(18), 1.7, Draw.alpha(ink, lit ? 1 : 0.75f));
		}
		var key = Nox.keyOf(m);
		if (key != null && !key.isUnbound()) {
			// Short, so it stays clear of the icon.
			String name = keyName(key).replace(" + ", "+").replace("LEFT ", "L ").replace("RIGHT ", "R ").replace("CONTROL", "CTRL");
			int kh = d.px(22), kw = Math.max(kh, d.textWidth(name, Type.SMALL) + d.px(14)), kx = x + w - kw - d.px(9), ky = y + d.px(9);
			d.round(kx, ky, kw, kh, d.px(5), Draw.alpha(Draw.BLACK, 0.62f));
			d.centred(name, kx, kw, ky + d.px(15.5), Draw.TEXT, Type.SMALL);
		}
		if (m.on && World.paused(m)) d.text("Paused by shaders", x + d.px(12), y + d.px(22), Draw.TEXT, Type.SMALL);
	}

	private void choose(Module m) {
		opened = opened == m ? null : m;
		reveal = opened != null;
		panelScroll = panelScrollTo = 0;
	}

	private static String keyName(KeyMapping key) {
		var o = Minecraft.getInstance().options;
		// Minecraft's debug keys only work together with F3.
		String with = key == o.keyDebugShowHitboxes ? o.keyDebugModifier.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT) + " + " : "";
		return key.isUnbound() ? "None" : with + key.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
	}

	// ---- settings of a module ----

	private void panel(Draw d, float dt) {
		Module m = shown;
		int w = d.px(PANEL), x = d.width - d.px(PAD) - w + d.px(16 * (1 - side)), top = d.px(HEAD), pad = d.px(16), inner = w - pad * 2;
		int content = d.px(62);
		for (Setting s : m.settings) if (s.useful()) content += height(d, s);
		if (m.tryLabel != null) content += d.px(54);
		int h = Math.min(content, d.height - top - d.px(PAD));
		panelMax = content - h;
		panelScrollTo = Math.max(0, Math.min(panelMax, panelScrollTo));
		panelScroll = near(panelScroll, panelScrollTo, dt, 20);
		boolean was = live;
		live &= opened != null;
		// While the rest steps aside the settings stand alone, so they get a darker back.
		d.round(x, top, w, h, d.px(R), Draw.alpha(Draw.BLACK, 0.5f + 0.2f * peek));
		spot(x, top, w, h, null);
		clip(d, x, top, x + w, top + h);
		int y = top + pad - Math.round(panelScroll), left = x + pad;

		d.text(m.name, left, y + d.px(21), Draw.TEXT, Type.MID);
		int sw = d.px(44), sh = d.px(24), knob = d.px(18), sx = left + inner - sw;
		float on = looks.containsKey(m) ? looks.get(m).on : m.on ? 1 : 0;
		d.round(sx, y, sw, sh, d.px(7), Draw.mix(0x40FFFFFF, Draw.ACCENT, on));
		d.round(sx + d.px(3) + Math.round((sw - knob - d.px(6)) * on), y + (sh - knob) / 2, knob, knob, d.px(5), Draw.mix(0xFFFFFFFF, Draw.INK, on));
		spot(sx - d.px(6), y - d.px(6), sw + d.px(12), sh + d.px(12), () -> m.on = !m.on);

		y += d.px(44);
		y = controls(d, m, left, y, inner);
		if (m.tryLabel != null) {
			int bh = d.px(38);
			boolean hover = spot(left, y, inner, bh, () -> {
				m.on = true;
				trying = toTry = m;
			}), held = trying == m;
			d.round(left, y, inner, bh, d.px(6), held ? Draw.ACCENT : hover ? 0x2EFFFFFF : 0x1AFFFFFF);
			d.centred(m.tryLabel, left, inner, y + d.px(24), held ? Draw.INK : Draw.TEXT, Type.TEXT);
		}
		unclip(d);
		live = was;
	}

	private static int height(Draw d, Setting s) {
		if (s instanceof Picks p) return d.px(34 + (p.count + 3) / 4 * 56);
		return d.px(s instanceof Range ? 62 : s instanceof Choice ? 74 : 104);
	}

	private int controls(Draw d, Module m, int left, int y, int inner) {
		for (Setting s : m.settings) {
			if (!s.useful()) continue;
			d.text(s.label, left, y + d.px(13), Draw.SOFT, Type.TEXT);
			int row = y + d.px(24);
			switch (s) {
				case Range r -> range(d, m, r, left, y, row, inner);
				case Picks p -> {
					int gap = d.px(6), cell = (inner - gap * 3) / 4, ch = d.px(50);
					for (int i = 0; i < p.count; i++) {
						int at = i, px = left + i % 4 * (cell + gap), py = row + i / 4 * (ch + gap);
						boolean on = p.chosen(i), hover = spot(px, py, cell, ch, () -> {
							p.pick(at);
							m.on = true;
						});
						d.round(px, py, cell, ch, d.px(6), on ? Draw.ACCENT : hover ? 0x2EFFFFFF : 0x1AFFFFFF);
						p.draw(d, i, px, py, cell, ch, on ? Draw.INK : Draw.TEXT);
					}
				}
				case Choice c -> {
					String note = c.note.get();
					d.text(note, left + inner - d.textWidth(note, Type.TEXT), y + d.px(13), Draw.TEXT, Type.TEXT);
					int gap = d.px(4), n = c.options.size(), bh = d.px(34);
					// All in one size: the smaller one if a word needs it.
					var type = c.options.stream().anyMatch(o -> d.textWidth(o, Type.TEXT) > (inner + gap) / n - gap - d.px(8)) ? Type.SMALL : Type.TEXT;
					for (int i = 0; i < n; i++) {
						String o = c.options.get(i);
						int bx = left + i * (inner + gap) / n, bw = left + (i + 1) * (inner + gap) / n - gap - bx;
						boolean hover = spot(bx, row, bw, bh, () -> {
							c.set(o);
							m.on = true;
						});
						d.round(bx, row, bw, bh, d.px(6), c.is(o) ? Draw.ACCENT : hover ? 0x2EFFFFFF : 0x1AFFFFFF);
						d.centred(o, bx, bw, row + d.px(22), c.is(o) ? Draw.INK : Draw.TEXT, type);
					}
				}
				case Colour c -> colours(d, m, c, left, row, inner);
			}
			y += height(d, s);
		}
		return y;
	}

	private void range(Draw d, Module m, Range r, int x, int y, int row, int w) {
		String value = r.format.apply(r.get());
		d.text(value, x + w - d.textWidth(value, Type.TEXT), y + d.px(13), Draw.TEXT, Type.TEXT);
		int knob = d.px(12), kh = d.px(20), full = w - knob, line = d.px(6), mid = row + d.px(11);
		int at = (int) Math.round(full * (r.get() - r.min) / (r.max - r.min));
		d.round(x, mid - line / 2, w, line, line / 2, 0x38FFFFFF);
		d.round(x, mid - line / 2, at + knob / 2, line, line / 2, Draw.ACCENT);
		d.round(x + at, mid - kh / 2, knob, kh, d.px(4), 0xFFFFFFFF);
		// Moving a slider switches its module on, so a change is always visible.
		spot(x - d.px(4), row - d.px(3), w + d.px(8), d.px(28), null, null, (px, py) -> {
			r.set(r.min + (px - x - knob / 2.0) / full * (r.max - r.min));
			m.on = true;
		}, m);
	}

	private void colours(Draw d, Module m, Colour c, int x, int row, int w) {
		int size = d.px(32), step = size + d.px(10), ring = d.px(4), line = d.px(2), r = d.px(6), at = x;
		boolean own = true;
		for (int rgb : c.swatches) {
			d.round(at, row, size, size, r, 0xFF000000 | rgb);
			if (c.rgb() == rgb) {
				own = false;
				d.outline(at - ring, row - ring, size + ring * 2, size + ring * 2, r + ring, line, 0xFFFFFFFF);
			}
			spot(at, row, size, size, () -> {
				c.set(rgb);
				m.on = true;
			});
			at += step;
		}
		// Any other colour: across for the colour, up and down for light and dark.
		int y = row + d.px(42), h = d.px(24);
		d.picture(Shapes.colours(w, h, r), x, y, w, h, 0xFFFFFFFF);
		if (own) {
			d.outline(x - ring, y - ring, w + ring * 2, h + ring * 2, r + ring, line, 0xFFFFFFFF);
			d.round(x + w - h, y, h, h, r, 0xFF000000 | c.rgb());
		}
		spot(x, y, w, h, null, null, (px, py) -> {
			c.set(Shapes.colour((float) clamp((px - x) / w), (float) clamp((py - y) / h)));
			m.on = true;
		}, m);
	}

	// ---- the other pages ----

	private void packs(Draw d, float dt) {
		packs.draw(d, dt, d.px(SIDE + PAD));
	}

	/** Starts a list of rows that can be scrolled, and says where the first one is. */
	private int list(Draw d, float dt, int count) {
		int top = d.px(82), view = d.height - top, content = count * d.px(66) + d.px(PAD);
		rowsMax = Math.max(0, content - view);
		rowsTo = Math.max(0, Math.min(rowsMax, rowsTo));
		rows = near(rows, rowsTo, dt, 20);
		clip(d, d.px(SIDE), top, d.width, d.height);
		return top + d.px(6) - Math.round(rows);
	}

	private void waypoints(Draw d, float dt) {
		var all = Waypoints.all();
		int left = d.px(SIDE + PAD), w = Math.min(d.px(620), d.width - left - d.px(PAD)), h = d.px(58), y = list(d, dt, all.size());
		float menu = d.fade;
		if (minecraft.player == null) all = List.of();
		else if (all.isEmpty()) d.text("No waypoints yet", left, d.px(108), Draw.SOFT, Type.TEXT);
		// The newest is on top.
		for (int i = 0; i < all.size(); i++) {
			var p = all.get(all.size() - 1 - i);
			float in = rise(i);
			d.fade = menu * in;
			int top = y + d.px(10 * (1 - in)), bh = d.px(36), by = top + (h - bh) / 2, x = left + w - d.px(11), size = d.px(26);
			d.round(left, top, w, h, d.px(R), Draw.alpha(Draw.BLACK, 0.34f));
			d.round(left + d.px(16), top + (h - size) / 2, size, size, d.px(6), (p.on ? 0xFF000000 : 0x59000000) | p.rgb);

			// Gone for good, so it takes a second click.
			boolean sure = deleting == p;
			int bw = sure ? d.textWidth("Delete", Type.TEXT) + d.px(24) : bh;
			x -= bw;
			int end = x - d.px(4) - bh;
			boolean hover = over(x, by, bw, bh);
			if (sure) d.round(x, by, bw, bh, d.px(6), hover ? 0xFFFF7A7A : 0xFFFF5C5C);
			else if (hover) d.round(x, by, bw, bh, d.px(6), 0x1FFFFFFF);
			if (sure) d.centred("Delete", x, bw, by + d.px(23), Draw.INK, Type.TEXT);
			else d.icon("close", x, by, bh, bh, d.px(16), 1.7, hover ? Draw.TEXT : Draw.SOFT);
			boolean eye = over(end, by, bh, bh);
			if (eye) d.round(end, by, bh, bh, d.px(6), 0x1FFFFFFF);
			d.icon(p.on ? "fov" : "hidden", end, by, bh, bh, d.px(20), 1.7, eye ? Draw.TEXT : Draw.SOFT);

			int text = left + d.px(56);
			if (naming == p) name.draw(d, text, top + d.px(26));
			else d.text(p.name, text, top + d.px(26), p.on ? Draw.TEXT : Draw.SOFT, Type.TEXT);
			d.text(Waypoints.about(minecraft, p), text, top + d.px(44), Draw.SOFT, Type.SMALL);

			spot(text - d.px(6), top, end - text, h, () -> name(p));
			spot(left + d.px(8), top, d.px(42), h, () -> Waypoints.nextColour(p));
			spot(end, by, bh, bh, () -> {
				p.on = !p.on;
				Waypoints.save();
			});
			spot(x, by, bw, bh, () -> {
				if (sure) Waypoints.remove(p);
				else deleting = p;
			});
			y += h + d.px(8);
		}
		d.fade = menu;
		unclip(d);
	}

	private boolean over(int x, int y, int w, int h) {
		return live && mx >= x && my >= Math.max(y, clip[1]) && mx < x + w && my < y + h;
	}

	/** Starts typing a waypoint's name in its row. */
	private void name(Waypoints.Point p) {
		naming = p;
		name = new Field(p.name);
	}

	private void named() {
		if (naming == null) return;
		// A death with its own name is there to stay.
		if (!name.text.isBlank() && !name.text.trim().equals(naming.name)) {
			naming.name = name.text.trim();
			naming.death = false;
		}
		naming = null;
		Waypoints.save();
	}

	private void keys(Draw d, float dt) {
		KeyMapping[] all = { Nox.MENU, Nox.ZOOM, Nox.SPRINT, minecraft.options.keyDebugShowHitboxes, Nox.WAY_NEW, Nox.WAY_LIST, Nox.WAY_SHOW, Nox.MAP_OPEN, Nox.MAP_SHOW, Nox.FREECAM };
		String[] names = { "Open Nox", "Zoom", "Toggle sprint", "Hitboxes", "New waypoint", "Waypoint list", "Show waypoints", "Open map", "Show minimap", "Freecam" }, icons = { "menu-mods", "zoom", "sprint", "boxes", "plus", "ways", "fov", "map", "fov", "free" };
		int left = d.px(SIDE + PAD), w = Math.min(d.px(620), d.width - left - d.px(PAD)), h = d.px(58), y = list(d, dt, all.length);
		float menu = d.fade;
		for (int i = 0; i < all.length; i++) {
			KeyMapping key = all[i];
			float in = rise(i);
			d.fade = menu * in;
			int top = y + d.px(10 * (1 - in)), bh = d.px(36), by = top + (h - bh) / 2, x = left + w - d.px(11);
			d.round(left, top, w, h, d.px(R), Draw.alpha(Draw.BLACK, 0.34f));
			d.icon(icons[i], left + d.px(16), top, d.px(22), h, d.px(22), 1.7, Draw.SOFT);
			String also = also(key);
			d.text(names[i], left + d.px(54), top + d.px(also == null ? 34 : 26), Draw.TEXT, Type.TEXT);
			if (also != null) d.text("Also " + also, left + d.px(54), top + d.px(44), 0xFFFFB4A8, Type.SMALL);

			// Without a key for the menu there'd be no way back in, so that one can only be changed.
			if (key != Nox.MENU && !key.isUnbound()) {
				x -= bh;
				boolean hover = spot(x, by, bh, bh, () -> bind(key, InputConstants.UNKNOWN));
				if (hover) d.round(x, by, bh, bh, d.px(6), 0x1FFFFFFF);
				d.icon("close", x, by, bh, bh, d.px(16), 1.7, hover ? Draw.TEXT : Draw.SOFT);
				x -= d.px(4);
			} else x -= bh + d.px(4);
			boolean waiting = binding == key;
			String name = waiting ? "Press a key" : keyName(key);
			int bw = Math.max(d.px(120), d.textWidth(name, Type.TEXT) + d.px(28));
			x -= bw;
			boolean hover = spot(x, by, bw, bh, () -> binding = waiting ? null : key);
			d.round(x, by, bw, bh, d.px(6), waiting ? Draw.ACCENT : hover ? 0x2EFFFFFF : 0x1AFFFFFF);
			d.centred(name, x, bw, by + d.px(23), waiting ? Draw.INK : Draw.TEXT, Type.TEXT);
			y += h + d.px(8);
		}
		d.fade = menu;
		unclip(d);
	}

	/** Something else in the game that uses the same key. */
	private String also(KeyMapping key) {
		if (key.isUnbound() || key == minecraft.options.keyDebugShowHitboxes) return null;
		for (KeyMapping k : minecraft.options.keyMappings) {
			// Debug keys only work together with F3, and the creative ones only in creative's inventory.
			// Toggle sprint takes over the game's own sprint key, so sharing it is fine.
			if (key == Nox.SPRINT && k == minecraft.options.keySprint) continue;
			if (k == key || !k.same(key) || k.getCategory() == KeyMapping.Category.DEBUG || k.getCategory() == KeyMapping.Category.CREATIVE) continue;
			return Component.translatable(k.getName()).getString();
		}
		return null;
	}

	private void bind(KeyMapping key, InputConstants.Key to) {
		key.setKey(to);
		KeyMapping.resetMapping();
		minecraft.options.save();
		binding = null;
	}

	private void settings(Draw d) {
		int left = d.px(SIDE + PAD), pad = d.px(18), w = Math.min(d.px(460), d.width - left - d.px(PAD)), y = d.px(88);
		float in = rise(0), menu = d.fade;
		d.fade = menu * in;
		y += d.px(10 * (1 - in));
		int h = pad;
		for (Setting s : Modules.MENU.settings) h += height(d, s);
		d.round(left, y, w, h, d.px(R), Draw.alpha(Draw.BLACK, 0.34f));
		controls(d, Modules.MENU, left + pad, y + pad, w - pad * 2);
		d.fade = menu;
	}

	/** Moving the counters: the game is sharp and nothing else is in the way. */
	private void arrange(Draw d) {
		if (!Hud.widgets(d, moving, mx, my)) d.centred("No counters are on", 0, d.width, d.height / 2, Draw.TEXT, Type.TEXT);
		int w = d.px(96), h = d.px(40), gap = d.px(8), x = d.width / 2 - w - gap / 2, y = d.height - d.px(130) - h;
		boolean hover = spot(x, y, w, h, Hud::reset);
		d.round(x, y, w, h, d.px(R), Draw.alpha(Draw.BLACK, hover ? 0.8f : 0.6f));
		d.centred("Reset", x, w, y + d.px(26), Draw.TEXT, Type.TITLE);
		x += w + gap;
		hover = spot(x, y, w, h, () -> arranging = false);
		d.round(x, y, w, h, d.px(R), hover ? 0xFFFFFFFF : Draw.ACCENT);
		d.centred("Done", x, w, y + d.px(26), Draw.INK, Type.TITLE);
	}

	private static double clamp(double v) {
		return Math.max(0, Math.min(1, v));
	}

	/** Moves towards a goal, fast at first, and really arrives. */
	static float near(float from, float to, float dt, float speed) {
		float next = from + (to - from) * (1 - (float) Math.exp(-dt * speed));
		return Math.abs(to - next) < 0.002f ? to : next;
	}

	// ---- mouse and keys ----

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
		mouse();
		if (slide < 0.5f) return true;
		if (binding != null) {
			// The extra mouse buttons can be used as keys too; the first two just stop waiting.
			if (e.button() > 1) bind(binding, InputConstants.Type.MOUSE.getOrCreate(e.button()));
			else binding = null;
			return true;
		}
		typing = false;
		named();
		deleting = null;
		// The last one drawn is on top.
		for (int i = spots.size() - 1; i >= 0; i--) {
			Spot s = spots.get(i);
			if (!s.has(mx, my)) continue;
			if (e.button() == 0 && s.drag != null) {
				dragging = s.drag;
				dragged = s.of;
				dragging.to(mx, my);
				return true;
			}
			Runnable act = e.button() == 0 ? s.click : e.button() == 1 ? s.rightClick : null;
			if (act == null) return true;
			act.run();
			minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.12f));
			return true;
		}
		if (arranging && e.button() == 0) {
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
				if (!moving.moved && Hud.inCorner(moving)) Hud.settle(d);
				int[] r = Hud.place(d, moving);
				moving.move((mx - grabX) / Math.max(1, d.width - r[2]), (my - grabY) / Math.max(1, d.height - r[3]));
				return null;
			});
		}
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		dragging = null;
		dragged = moving = trying = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		var w = minecraft.getWindow();
		float u = Draw.scale(w.getWidth(), w.getHeight()), by = (float) dy * 90 * u;
		mouse();
		if (opened != null && panelMax > 0 && mx >= w.getWidth() - (PANEL + PAD) * u) panelScrollTo -= by;
		else if (page == PACKS) packs.scroll(mx, by, u, w.getWidth());
		else if (page == MODULES) scrollTo -= by;
		else rowsTo -= by;
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		boolean escape = e.key() == GLFW.GLFW_KEY_ESCAPE;
		if (binding != null) {
			if (escape) binding = null;
			else bind(binding, InputConstants.getKey(e));
			// The new key is still down: it shouldn't close the menu by repeating.
			armed = false;
			return true;
		}
		if (naming != null) {
			if (escape || e.key() == GLFW.GLFW_KEY_ENTER || e.key() == GLFW.GLFW_KEY_KP_ENTER) named();
			else name.key(e);
			return true;
		}
		if (escape && arranging) {
			arranging = false;
			moving = null;
			return true;
		}
		if ((typing || searches() && !query.isEmpty()) && e.key() == GLFW.GLFW_KEY_BACKSPACE) {
			typing = true;
			if (!query.isEmpty()) search((e.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0 ? "" : query.substring(0, query.length() - 1));
			return true;
		}
		// A letter as the menu's key is a letter while searching.
		boolean letter = typing && e.key() >= GLFW.GLFW_KEY_SPACE && e.key() <= GLFW.GLFW_KEY_GRAVE_ACCENT;
		if ((Nox.MENU.matches(e) || page == WAYS && Nox.WAY_LIST.matches(e)) && !letter) {
			if (armed) onClose();
			return true;
		}
		return super.keyPressed(e);
	}

	@Override
	public boolean keyReleased(KeyEvent e) {
		armed = true;
		return super.keyReleased(e);
	}

	/** Typing anywhere in the list searches it. */
	@Override
	public boolean charTyped(CharacterEvent e) {
		if (naming != null) {
			name.typed(e);
			return true;
		}
		if (!searches() || arranging || !armed || !e.isAllowedChatCharacter() || query.length() >= 20) return true;
		String c = e.codepointAsString();
		if (query.isEmpty() && c.isBlank()) return true;
		typing = true;
		if (page == MODULES) tab = 0;
		search(query + c);
		return true;
	}

	private boolean searches() {
		return page == MODULES || page == PACKS;
	}

	private void search(String to) {
		query = to;
		if (page == PACKS) packs.refill();
		else refill();
		// Without the rising: that would flicker with every letter.
		since = 1;
	}
}
