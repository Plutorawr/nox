package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static com.nox.client.Modules.*;

/** Everything on screen while playing: counters, keystrokes, armour, timers and the crosshair. */
public final class Hud {
	private static final int BACK = 0x8C07070A;
	private static final Module[] MOVABLE = { FPS, PING, CPS, COORDS, SPRINT, ARMOUR, KEYSTROKES };
	private static final EquipmentSlot[] ARMOUR_SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
	private static final ArrayDeque<Long> clicks = new ArrayDeque<>();
	/** The menu while it fades away after closing. */
	static Menu leaving;

	private Hud() {}

	/** Has its own place on the screen. */
	static boolean movable(Module m) {
		return Arrays.asList(MOVABLE).contains(m);
	}

	/** Whether there's something to show. While the counters are being moved, `moving` shows examples instead of nothing. */
	private static boolean shown(Module m, boolean moving) {
		if (!m.on) return false;
		if (m == SPRINT) return SPRINT_STATUS.is("Show");
		if (m == ARMOUR) return !worn(moving).isEmpty();
		// Servers can hide coordinates. That counts here too.
		return m != COORDS || !Minecraft.getInstance().showOnlyReducedInfo();
	}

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
		if (mc.screen != null) leaving = null;
		// While they're being moved, the menu draws the counters on top of itself.
		if (mc.screen instanceof Menu menu && menu.arranging()) return;
		if (leaving == null && Arrays.stream(MOVABLE).noneMatch(m -> m.on)) return;
		Draw d = new Draw(g);
		widgets(d, null, -1, -1);
		if (leaving != null && !leaving.drawLeaving(d)) {
			leaving = null;
			Glass.free();
		}
		d.end();
	}

	/** Draws the counters; with a mouse position also the edges to grab them by. False if none is on. */
	static boolean widgets(Draw d, Module held, double mx, double my) {
		Minecraft mc = Minecraft.getInstance();
		boolean any = false;
		Module over = held != null ? held : mx < 0 ? null : at(d, mx, my);
		for (Module m : MOVABLE) {
			if (!shown(m, mx >= 0)) continue;
			any = true;
			int[] r = place(d, m);
			if (m == KEYSTROKES) keys(d, mc, r[0], r[1]);
			else {
				d.round(r[0], r[1], r[2], r[3], d.px(5), BACK);
				String[] lines = lines(mc, m);
				if (m == ARMOUR) armour(d, mc, r[0], r[1], mx >= 0);
				else if (lines.length == 1) d.centred(lines[0], r[0], r[2], r[1] + d.px(20), Draw.TEXT, Draw.Type.TEXT);
				else for (int i = 0; i < lines.length; i++) d.text(lines[i], r[0] + d.px(10), r[1] + d.px(20 + 20 * i), Draw.TEXT, Draw.Type.TEXT);
			}
			if (mx < 0) continue;
			int out = d.px(5), line = Math.max(1, d.px(1.5));
			if (m == over) d.outline(r[0] - out, r[1] - out, r[2] + out * 2, r[3] + out * 2, d.px(9), Math.max(2, line), Draw.ACCENT);
			else d.dashes(r[0] - out, r[1] - out, r[2] + out * 2, r[3] + out * 2, line, 0x8CFFFFFF);
		}
		return any;
	}

	private static String[] lines(Minecraft mc, Module m) {
		if (m == COORDS) return coordinates(mc);
		String one = m == FPS ? mc.getFps() + " FPS" : m == PING ? ping(mc) + " ms" : m == SPRINT ? Pvp.sprinting() ? "Sprint on" : "Sprint off" : cps() + " CPS";
		return new String[] { one };
	}

	/** The same number as in the player list; the server sends a new one every half a minute. */
	private static int ping(Minecraft mc) {
		var info = mc.player == null || mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return info == null ? 0 : Math.max(0, info.getLatency());
	}

	private static String[] coordinates(Minecraft mc) {
		var e = mc.getCameraEntity();
		if (e == null) return new String[] { "" };
		var at = e.blockPosition();
		List<String> out = new ArrayList<>(List.of("X " + at.getX(), "Y " + at.getY(), "Z " + at.getZ()));
		if (COORDS_FACING.is("Show")) {
			String name = e.getDirection().getName();
			out.add(name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1));
		}
		return COORDS_WAY.is("Down") ? out.toArray(new String[0]) : new String[] { String.join("   ", out) };
	}

	// ---- armour ----

	private static List<ItemStack> worn(boolean examples) {
		Player p = Minecraft.getInstance().player;
		List<ItemStack> out = new ArrayList<>();
		if (p == null) return out;
		for (EquipmentSlot s : ARMOUR_SLOTS) if (!p.getItemBySlot(s).isEmpty()) out.add(p.getItemBySlot(s));
		if (ARMOUR_HELD.is("Show") && !p.getMainHandItem().isEmpty()) out.add(p.getMainHandItem());
		if (out.isEmpty() && examples) for (var i : List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS)) out.add(new ItemStack(i));
		return out;
	}

	private static String durability(ItemStack s) {
		if (!s.isDamageableItem()) return s.getCount() > 1 ? String.valueOf(s.getCount()) : "";
		int left = s.getMaxDamage() - s.getDamageValue();
		// Rounded up: 0% would look broken.
		return ARMOUR_VALUE.is("Points") ? String.valueOf(left) : (int) Math.ceil(left * 100.0 / s.getMaxDamage()) + "%";
	}

	/** At 100% as big as in the hotbar, where the pictures of items are sharpest. */
	private static int itemSize() {
		return Math.round(16 * Minecraft.getInstance().getWindow().getGuiScale() * ARMOUR_SIZE.get() / 100);
	}

	private static int valueWidth(Draw d, List<ItemStack> items) {
		if (ARMOUR_VALUE.is("Bar")) return 0;
		int w = d.textWidth("100%", Draw.Type.TEXT);
		for (ItemStack s : items) w = Math.max(w, d.textWidth(durability(s), Draw.Type.TEXT));
		return w;
	}

	private static int[] armourSize(Draw d) {
		var items = worn(true);
		int item = itemSize(), pad = d.px(7), gap = d.px(4), value = valueWidth(d, items), n = items.size();
		if (ARMOUR_WAY.is("Down")) return new int[] { pad * 2 + item + (value > 0 ? d.px(6) + value : 0), pad * 2 + n * item + (n - 1) * gap };
		return new int[] { pad * 2 + n * Math.max(item, value) + (n - 1) * d.px(8), pad * 2 + item + (value > 0 ? d.px(18) : 0) };
	}

	private static void armour(Draw d, Minecraft mc, int x, int y, boolean examples) {
		var items = worn(examples);
		int item = itemSize(), pad = d.px(7), value = valueWidth(d, items), cell = Math.max(item, value);
		x += pad;
		y += pad;
		for (ItemStack s : items) {
			boolean down = ARMOUR_WAY.is("Down");
			var pose = d.g.pose();
			pose.pushMatrix();
			pose.translate(down ? x : x + (cell - item) / 2, y);
			pose.scale(item / 16f);
			d.g.renderItem(s, 0, 0);
			if (value == 0) d.g.renderItemDecorations(mc.font, s, 0, 0);
			pose.popMatrix();
			if (value > 0) {
				String text = durability(s);
				// White, turning red over the last third.
				float left = s.isDamageableItem() ? 1 - (float) s.getDamageValue() / s.getMaxDamage() : 1;
				int colour = Draw.mix(0xFFFF5C5C, Draw.TEXT, Math.min(1, left * 3));
				if (down) d.text(text, x + item + d.px(6), y + item / 2 + d.px(5), colour, Draw.Type.TEXT);
				else d.centred(text, x, cell, y + item + d.px(15), colour, Draw.Type.TEXT);
			}
			if (down) y += item + d.px(4);
			else x += cell + d.px(8);
		}
	}

	/** Where a counter is on screen: x, y, width, height. */
	static int[] place(Draw d, Module m) {
		int w, h;
		if (m == KEYSTROKES) {
			float s = KEYS_SIZE.get() / 100;
			w = d.px(116 * s);
			h = d.px((36 * 3 + 20 + 4 * 3) * s);
		} else if (m == ARMOUR) {
			int[] size = armourSize(d);
			w = size[0];
			h = size[1];
		} else {
			String[] lines = lines(Minecraft.getInstance(), m);
			// Steady width: digits changing shouldn't make the box jump.
			w = d.px(76);
			for (String s : lines) w = Math.max(w, d.textWidth(s, Draw.Type.TEXT) + d.px(20));
			h = d.px(10 + 20 * lines.length);
		}
		// Counters under a module's settings wait beside them while those are used, so they can still be seen.
		return new int[] { Math.min(Math.round(m.x * (d.width - w)), beside(d, w)), Math.round(m.y * (d.height - h)), w, h };
	}

	/** The furthest right a counter of this width can be. */
	private static int beside(Draw d, int w) {
		return d.width - w - Math.round(Menu.panelWidth(d) * Menu.aside());
	}

	/** The counter under the mouse, if any. */
	static Module at(Draw d, double mx, double my) {
		for (int i = MOVABLE.length - 1; i >= 0; i--) {
			if (!shown(MOVABLE[i], true)) continue;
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
		d.round(x, bar, all, h, d.px(5 * s), down ? Draw.ACCENT : BACK);
		d.fill(x + (all - d.px(40 * s)) / 2, bar + h / 2 - 1, d.px(40 * s), Math.max(2, d.px(2 * s)), down ? Draw.INK : Draw.TEXT);
	}

	private static void key(Draw d, KeyMapping k, int x, int y, int w, int h) {
		boolean down = k.isDown();
		d.round(x, y, w, h, d.px(5 * KEYS_SIZE.get() / 100), down ? Draw.ACCENT : BACK);
		String name = k.saveString().equals("key.mouse.left") ? "L" : k.saveString().equals("key.mouse.right") ? "R" : k.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
		if (name.length() > 3) name = name.substring(0, 3);
		d.centred(name, x, w, y + h / 2 + d.px(5), down ? Draw.INK : Draw.TEXT, Draw.Type.TEXT);
	}

	/** The time left inside the game's own box for an effect; x and y are the box's corner. */
	public static void effect(GuiGraphics g, int x, int y, MobEffectInstance effect) {
		int scale = Minecraft.getInstance().getWindow().getGuiScale(), seconds = effect.getDuration() / 20;
		String time = effect.isInfiniteDuration() ? "" : seconds >= 3600 ? seconds / 3600 + "h" : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
		int colour = EFFECT_COLOUR.argb(1);
		small(g, time, x + 12, y + 23, 0.5f, scale, colour);
		if (EFFECT_LEVEL.is("Show") && effect.getAmplifier() > 0) small(g, String.valueOf(effect.getAmplifier() + 1), x + 20, y + 9, 0.5f, scale, colour);
	}

	/** Minecraft's own letters at about half their size, but always in whole screen pixels. Centred, by the bottom edge. */
	private static void small(GuiGraphics g, String s, int middle, int bottom, float part, int scale, int argb) {
		var font = Minecraft.getInstance().font;
		float size = (float) Math.max(1, Math.round(scale * part)) / scale;
		g.pose().pushMatrix();
		g.pose().translate(Math.round((middle - font.width(s) * size / 2) * scale) / (float) scale, bottom - 8 * size);
		g.pose().scale(size);
		g.drawString(font, s, 0, 0, argb, true);
		g.pose().popMatrix();
	}

	// ---- saturation ----

	private static final Identifier FOOD_EDGE = Nox.id("food_edge");
	private static java.util.Collection<String> packs;
	private static int edgeSize;

	/** Food that keeps hunger from dropping, as a coloured edge around as many hunger icons. */
	public static void saturation(GuiGraphics g, float amount, int right, int y) {
		Minecraft mc = Minecraft.getInstance();
		var now = mc.getResourcePackRepository().getSelectedIds();
		if (!now.equals(packs)) {
			packs = List.copyOf(now);
			edgeSize = Shapes.edge(FOOD_EDGE, Identifier.withDefaultNamespace("textures/gui/sprites/hud/food_empty.png"));
		}
		if (edgeSize == 0) return;
		for (int i = 0; i < 10; i++) {
			// The icons fill from the right, and so do parts of one.
			int part = Mth.ceil(Math.min(1, amount / 2 - i) * 9);
			if (part <= 0) break;
			int left = right - i * 8 - part;
			g.blit(RenderPipelines.GUI_TEXTURED, FOOD_EDGE, left, y, (9 - part) * edgeSize / 9f, 0, part, 9, part * edgeSize / 9, edgeSize, edgeSize, edgeSize, FOOD_COLOUR.argb(1));
		}
	}

	// ---- crosshair ----

	/** Draws the chosen crosshair in the middle of the screen. */
	public static void crosshair(GuiGraphics g) {
		Draw d = new Draw(g);
		float alpha = CROSS_ALPHA.get() / 100;
		int edge = Math.max(1, d.px(1));
		if (CROSS_EDGE.is("Show")) crosshair(d, edge, Math.round(alpha * 200) << 24);
		crosshair(d, 0, CROSS_COLOUR.argb(alpha));
		d.end();
	}

	/** `more` makes every part this much bigger on all sides. */
	private static void crosshair(Draw d, int more, int c) {
		int size = Math.max(1, d.px(CROSS_SIZE.get())), line = Math.max(1, d.px(CROSS_LINE.get()));
		// Even line widths sit exactly in the middle of an even-sized screen.
		if ((line & 1) != (d.width & 1)) line++;
		int x = (d.width - line) / 2, y = (d.height - line) / 2, wide = line + more * 2, far = size + more * 2;
		if (CROSS_SHAPE.is("Dot")) {
			int dot = Math.max(line, size);
			if ((dot & 1) != (d.width & 1)) dot++;
			dot += more * 2;
			d.fill((d.width - dot) / 2, (d.height - dot) / 2, dot, dot, c);
		} else if (CROSS_SHAPE.is("Ring")) {
			double r = size + line / 2.0 + more, hole = Math.max(0, r - wide), cx = d.width / 2.0, cy = d.height / 2.0;
			for (int row = (int) -r - 1; row <= r; row++) {
				double mid = row + 0.5, outer = r * r - mid * mid, in = hole * hole - mid * mid;
				if (outer <= 0) continue;
				int o = (int) Math.round(Math.sqrt(outer)), i = in > 0 ? (int) Math.round(Math.sqrt(in)) : 0;
				if (o <= i) continue;
				d.fill((int) cx - o, (int) cy + row, o - i, 1, c);
				d.fill((int) cx + i, (int) cy + row, o - i, 1, c);
			}
		} else if (CROSS_SHAPE.is("Cross")) {
			// Without overlaps, which would show when it's see-through.
			d.fill(x - size - more, y - more, size * 2 + wide, wide, c);
			d.fill(x - more, y - size - more, wide, size, c);
			d.fill(x - more, y + line + more, wide, size, c);
		} else {
			int gap = Math.max(1, d.px(CROSS_GAP.get()));
			d.fill(x - gap - size - more, y - more, far, wide, c);
			d.fill(x + line + gap - more, y - more, far, wide, c);
			d.fill(x - more, y - gap - size - more, wide, far, c);
			d.fill(x - more, y + line + gap - more, wide, far, c);
		}
	}
}
