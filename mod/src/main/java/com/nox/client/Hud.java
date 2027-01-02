package com.nox.client;

import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.nox.client.Modules.*;

/** Everything on screen while playing: counters, keystrokes, armour, timers and the crosshair. */
public final class Hud {
	private static final Module[] MOVABLE = { MAP, FPS, PING, COORDS, SPRINT, ARMOUR, KEYSTROKES };
	/** These wait in the top left corner, below each other. */
	private static final List<Module> CORNER = List.of(FPS, PING, COORDS, KEYSTROKES);
	private static final EquipmentSlot[] ARMOUR_SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
	private static final Identifier HOTBAR = Identifier.withDefaultNamespace("hud/hotbar");
	/** The last clicks: left, right. */
	private static final List<ArrayDeque<Long>> clicks = List.of(new ArrayDeque<>(), new ArrayDeque<>());
	/** How far each key is on its way from normal to pressed. */
	private static final Map<KeyMapping, Float> pressed = new HashMap<>();
	private static long last;
	private static float passed;
	/** The menu while it fades away after closing. */
	static Menu leaving;

	private Hud() {}

	/** Whether there's something to show. While the counters are being moved, `moving` shows examples instead of nothing. */
	private static boolean shown(Module m, boolean moving) {
		if (!m.on) return false;
		// Minecraft's own F3 texts are in the same corner.
		if (!moving && CORNER.contains(m) && Minecraft.getInstance().getDebugOverlay().showDebugScreen()) return false;
		if (m == SPRINT) return SPRINT_STATUS.is("Show");
		if (m == MAP) return MAP_CORNER.is("Show");
		if (m == ARMOUR) return !worn(moving).isEmpty();
		if (m == KEYSTROKES) return KEYS_MOVE.is("Show") || KEYS_MOUSE.is("Show") || KEYS_SPACE.is("Show") || KEYS_SNEAK.is("Show");
		// Servers can hide coordinates. That counts here too.
		return m != COORDS || !Minecraft.getInstance().showOnlyReducedInfo();
	}

	/** Button 0 is left, 1 is right. */
	public static void clicked(int button) {
		var list = clicks.get(button);
		list.add(System.currentTimeMillis());
		if (list.size() > 100) list.poll();
	}

	private static int cps(int button) {
		var list = clicks.get(button);
		long now = System.currentTimeMillis();
		while (!list.isEmpty() && now - list.peek() > 1000) list.poll();
		return list.size();
	}

	public static void render(GuiGraphics g) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.screen != null) leaving = null;
		// While they're being moved, the menu draws the counters on top of itself.
		if (mc.screen instanceof Menu menu && menu.arranging()) return;
		if (leaving == null && !Waypoints.any() && Arrays.stream(MOVABLE).noneMatch(m -> m.on)) return;
		Draw d = new Draw(g);
		Waypoints.draw(d);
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
		d.hud(true);
		long now = System.nanoTime();
		passed = Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		Module over = held != null ? held : mx < 0 ? null : at(d, mx, my);
		for (Module m : MOVABLE) {
			if (!shown(m, mx >= 0)) continue;
			any = true;
			int[] r = place(d, m);
			if (m == MAP) Minimap.draw(d, mc, r[0], r[1], r[2]);
			else if (m == KEYSTROKES) keys(d, mc, r[0], r[1]);
			else if (m == ARMOUR) armour(d, mc, r[0], r[1], r[2], r[3], mx >= 0);
			else {
				m.back.draw(d, r[0], r[1], r[2], r[3]);
				String[] lines = lines(mc, m);
				int colour = (m == FPS ? FPS_TEXT : m == PING ? PING_TEXT : m == COORDS ? COORDS_TEXT : SPRINT_TEXT).argb(1);
				// Without a box the text is right at the edge, as if it stood alone.
				int in = m.back.argb() == 0 ? 0 : d.px(8);
				for (int i = 0; i < lines.length; i++) d.label(lines[i], r[0] + in, r[1] + d.px(17 + 18 * i), colour, Draw.Type.TEXT);
			}
			if (mx < 0) continue;
			int out = d.px(5), line = Math.max(1, d.px(1.5));
			if (m == over) d.outline(r[0] - out, r[1] - out, r[2] + out * 2, r[3] + out * 2, d.px(9), Math.max(2, line), Draw.ACCENT);
			else d.dashes(r[0] - out, r[1] - out, r[2] + out * 2, r[3] + out * 2, line, 0x8CFFFFFF);
		}
		d.hud(false);
		return any;
	}

	private static String[] lines(Minecraft mc, Module m) {
		if (m == COORDS) return coordinates(mc);
		return new String[] { m == FPS ? mc.getFps() + " FPS" : m == PING ? ping(mc) + " ms" : Pvp.sprinting() ? "Sprint on" : "Sprint off" };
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

	/** Screen pixels for each of the game's own: at 100% exactly as big as the hotbar. */
	private static float armourScale() {
		return Minecraft.getInstance().getWindow().getGuiScale() * ARMOUR_SIZE.get() / 100;
	}

	private static int valueWidth(Draw d, List<ItemStack> items) {
		if (ARMOUR_VALUE.is("Bar")) return 0;
		int w = 0;
		for (ItemStack s : items) w = Math.max(w, d.textWidth(durability(s), Draw.Type.TEXT));
		return w;
	}

	/** Slots are 20 of the game's pixels apart with one more around all of them, like in the hotbar. */
	private static int[] armourSize(Draw d) {
		var items = worn(true);
		int n = items.size(), value = valueWidth(d, items), across = Math.round((n * 20 + 2) * armourScale()), one = Math.round(22 * armourScale());
		if (ARMOUR_WAY.is("Down")) return new int[] { one + (value > 0 ? value + d.px(6) : 0), across };
		return new int[] { across, one + (value > 0 ? d.px(18) : 0) };
	}

	private static void armour(Draw d, Minecraft mc, int x, int y, int w, int h, boolean examples) {
		var items = worn(examples);
		boolean down = ARMOUR_WAY.is("Down"), text = !ARMOUR_VALUE.is("Bar");
		int n = items.size(), slots = n * 20;
		float s = armourScale();
		// Next to each other the numbers are above the items.
		int top = !down && text ? d.px(18) : 0;
		int wide = Math.round((down ? 22 : slots + 2) * s), high = Math.round((down ? slots + 2 : 22) * s);
		if (!ARMOUR.back.own()) ARMOUR.back.draw(d, x, y + top, wide, high);
		var pose = d.g.pose();
		pose.pushMatrix();
		pose.translate(x, y + top);
		pose.scale(s);
		if (ARMOUR.back.own() && down) {
			hotbar(d, 0, 0, 0, 0, 21, 1);
			hotbar(d, 181, 0, 21, 0, 1, 1);
			for (int i = 0; i < n; i++) {
				hotbar(d, 0, 1, 0, 1 + i * 20, 21, 20);
				hotbar(d, 181, 1, 21, 1 + i * 20, 1, 20);
			}
			hotbar(d, 0, 21, 0, slots + 1, 21, 1);
			hotbar(d, 181, 21, 21, slots + 1, 1, 1);
		} else if (ARMOUR.back.own()) {
			hotbar(d, 0, 0, 0, 0, slots + 1, 22);
			hotbar(d, 181, 0, slots + 1, 0, 1, 22);
		}
		for (int i = 0; i < n; i++) {
			int ix = down ? 3 : 3 + i * 20, iy = down ? 3 + i * 20 : 3;
			d.g.renderItem(items.get(i), ix, iy);
			d.g.renderItemDecorations(mc.font, items.get(i), ix, iy);
		}
		pose.popMatrix();
		if (!text) return;
		// In a small hotbar big numbers would run into each other.
		var type = !down && valueWidth(d, items) > 19 * s ? Draw.Type.SMALL : Draw.Type.TEXT;
		for (int i = 0; i < n; i++) {
			ItemStack item = items.get(i);
			String value = durability(item);
			// White, turning red over the last third.
			float left = item.isDamageableItem() ? 1 - (float) item.getDamageValue() / item.getMaxDamage() : 1;
			int colour = Draw.mix(0xFFFF5C5C, Draw.TEXT, Math.min(1, left * 3)), middle = Math.round((11 + i * 20) * s);
			if (down) d.label(value, x + wide + d.px(6), y + middle + d.px(5), colour, Draw.Type.TEXT);
			else d.label(value, x + middle - d.textWidth(value, type) / 2, y + d.px(13), colour, type);
		}
	}

	/** A piece of the game's hotbar picture, so resource packs change it too. */
	private static void hotbar(Draw d, int u, int v, int x, int y, int w, int h) {
		d.g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR, 182, 22, u, v, x, y, w, h);
	}

	private static int[] size(Draw d, Module m) {
		if (m == ARMOUR) return armourSize(d);
		if (m == MAP) return new int[] { Minimap.size(d), Minimap.size(d) };
		if (m == KEYSTROKES) return new int[] { keyUnit(d) * 3 + keyGap(d) * 2, keysHeight(d) };
		String[] lines = lines(Minecraft.getInstance(), m);
		int in = m.back.argb() == 0 ? 0 : d.px(8);
		// Steady width: digits changing shouldn't make the box jump.
		int w = m == FPS ? d.textWidth("000 FPS", Draw.Type.TEXT) : m == PING ? d.textWidth("000 ms", Draw.Type.TEXT) : 0;
		for (String s : lines) w = Math.max(w, d.textWidth(s, Draw.Type.TEXT));
		return new int[] { w + in * 2, d.px(6 + 18 * lines.length) };
	}

	/** Where a counter is on screen: x, y, width, height. */
	static int[] place(Draw d, Module m) {
		d.hud(true);
		int[] size = size(d, m), at = m.moved ? new int[] { Math.round(m.x * (d.width - size[0])), Math.round(m.y * (d.height - size[1])) } : start(d, m, size[0], size[1]);
		// Counters under a module's settings wait beside them while those are used, so they can still be seen.
		return new int[] { Math.min(at[0], beside(d, size[0])), at[1], size[0], size[1] };
	}

	/** Its place until the player moves it. */
	private static int[] start(Draw d, Module m, int w, int h) {
		int edge = d.px(8), gap = d.px(4), x = edge, y = edge;
		if (m == SPRINT) return new int[] { edge, d.height - edge - h };
		if (m == MAP) return new int[] { d.width - edge - w, Minimap.top(Minecraft.getInstance(), edge) };
		if (m == ARMOUR) return beforeHotbar(d, w, h, edge);
		if (m == PING && waits(FPS)) x += size(d, FPS)[0] + gap;
		if (m == FPS || m == PING) return new int[] { x, y };
		if (waits(FPS) || waits(PING)) y += size(d, FPS)[1] + gap;
		if (m == KEYSTROKES && waits(COORDS)) y += size(d, COORDS)[1] + gap;
		return new int[] { x, y };
	}

	private static boolean waits(Module m) {
		return !m.moved && shown(m, true);
	}

	/** On the right of the hotbar, or above it on the right where there's no room. */
	private static int[] beforeHotbar(Draw d, int w, int h, int edge) {
		Minecraft mc = Minecraft.getInstance();
		int gui = mc.getWindow().getGuiScale(), away = 91 + 6;
		boolean right = mc.options.mainHand().get() == HumanoidArm.RIGHT;
		// The other hand's slot or the attack bar can be there.
		if (!right) away += 29;
		else if (mc.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR) away += 24;
		int x = (mc.getWindow().getGuiScaledWidth() / 2 + away) * gui, y = mc.getWindow().getGuiScaledHeight() * gui - h;
		if (x + w <= d.width) return new int[] { x, y };
		return new int[] { d.width - edge - w, y - 52 * gui };
	}

	/** Before one is moved, the others get fixed where they are. Otherwise they'd move up into the free place. */
	static void settle(Draw d) {
		for (Module m : CORNER) {
			if (!waits(m)) continue;
			int[] r = place(d, m);
			toSettle.put(m, new double[] { (double) r[0] / Math.max(1, d.width - r[2]), (double) r[1] / Math.max(1, d.height - r[3]) });
		}
		toSettle.forEach((m, at) -> m.move(at[0], at[1]));
		toSettle.clear();
	}

	private static final Map<Module, double[]> toSettle = new HashMap<>();

	static void reset() {
		for (Module m : MOVABLE) m.moved = false;
	}

	static boolean inCorner(Module m) {
		return CORNER.contains(m);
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

	// ---- keystrokes ----

	private static float keyScale() {
		return KEYS_SIZE.get() / 100;
	}

	private static int keyUnit(Draw d) {
		return d.px(36 * keyScale());
	}

	private static int keyGap(Draw d) {
		return d.px(KEYS_GAP.get() * keyScale());
	}

	private static int keysHeight(Draw d) {
		int unit = keyUnit(d), gap = keyGap(d), bar = d.px(22 * keyScale()), h = -gap;
		if (KEYS_MOVE.is("Show")) h += (unit + gap) * 2;
		if (KEYS_MOUSE.is("Show")) h += unit + gap;
		if (KEYS_SPACE.is("Show")) h += bar + gap;
		if (KEYS_SNEAK.is("Show")) h += bar + gap;
		return h;
	}

	private static void keys(Draw d, Minecraft mc, int x, int y) {
		int unit = keyUnit(d), gap = keyGap(d), step = unit + gap, all = unit * 3 + gap * 2, half = (all - gap) / 2, bar = d.px(22 * keyScale());
		var o = mc.options;
		if (KEYS_MOVE.is("Show")) {
			boolean arrows = KEYS_LABELS.is("Arrows");
			key(d, o.keyUp, x + step, y, unit, unit, arrows ? "arrow-up" : null, -1);
			key(d, o.keyLeft, x, y + step, unit, unit, arrows ? "arrow-left" : null, -1);
			key(d, o.keyDown, x + step, y + step, unit, unit, arrows ? "arrow-down" : null, -1);
			key(d, o.keyRight, x + step * 2, y + step, unit, unit, arrows ? "arrow-right" : null, -1);
			y += step * 2;
		}
		if (KEYS_MOUSE.is("Show")) {
			boolean cps = KEYS_CPS.is("Show");
			key(d, o.keyAttack, x, y, half, unit, null, cps ? cps(0) : -1);
			key(d, o.keyUse, x + all - half, y, half, unit, null, cps ? cps(1) : -1);
			y += step;
		}
		if (KEYS_SPACE.is("Show")) {
			int text = key(d, o.keyJump, x, y, all, bar, "", -1), line = d.px(40 * keyScale());
			d.fill(x + (all - line) / 2, y + bar / 2 - 1, line, Math.max(2, d.px(2 * keyScale())), text);
			y += bar + gap;
		}
		if (KEYS_SNEAK.is("Show")) key(d, o.keyShift, x, y, all, bar, null, -1);
	}

	/** One key with its name, or an icon instead. Returns the colour for what's on it. */
	private static int key(Draw d, KeyMapping k, int x, int y, int w, int h, String icon, int cps) {
		float s = keyScale(), fade = KEYS_FADE.get() / 1000, was = pressed.getOrDefault(k, 0f), by = fade <= 0 ? 1 : passed / fade;
		float down = k.isDown() ? Math.min(1, was + by) : Math.max(0, was - by);
		pressed.put(k, down);
		int back = KEYSTROKES.back.argb(), full = KEYS_PRESSED.argb(1), corner = KEYSTROKES.back.corner(d, s), text = Draw.mix(KEYS_TEXT.argb(1), KEYS_PRESSED_TEXT.argb(1), down);
		// From nothing the pressed colour appears by itself, not by way of black.
		d.round(x, y, w, h, corner, Draw.mix(back >>> 24 == 0 ? full & 0xFFFFFF : back, full, down));
		if (KEYS_EDGE.is("Show")) {
			int line = Math.max(1, d.px(1.5 * s)), round = Math.min(corner, Math.min(w, h) / 2);
			d.outline(x, y, w, h, Math.max(line, round), line, Draw.mix(KEYS_TEXT.argb(0.55f), full, down));
		}
		if (icon != null) {
			if (!icon.isEmpty()) d.icon(icon, x, y, w, h, d.px(18 * s) / 2 * 2, 2.2, text);
			return text;
		}
		String name = k.saveString().equals("key.mouse.left") ? "L" : k.saveString().equals("key.mouse.right") ? "R" : k.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
		if (h == w && name.length() > 3) name = name.substring(0, 3);
		else if (name.startsWith("LEFT ") || name.startsWith("RIGHT ")) name = name.substring(name.indexOf(' ') + 1);
		// Letters grow with the keys, as far as there are sizes for them.
		var type = s < 0.8 || h < d.px(24) ? Draw.Type.SMALL : s < 1.25 ? Draw.Type.TEXT : Draw.Type.MID;
		int middle = y + h / 2, letter = d.px(type == Draw.Type.SMALL ? 4 : type == Draw.Type.TEXT ? 5 : 7);
		if (cps < 0 || s < 0.85) {
			// Small keys only have room for one of the two.
			if (cps >= 0) name = String.valueOf(cps);
			d.centred(name, x, w, middle + letter, text, type);
			return text;
		}
		var small = s < 1.4 ? Draw.Type.SMALL : Draw.Type.TEXT;
		String count = cps + " CPS";
		if (d.textWidth(count, small) > w - d.px(4)) count = String.valueOf(cps);
		d.centred(name, x, w, middle - d.px(1 * s), text, type);
		d.centred(count, x, w, middle + d.px(12 * s), Draw.alpha(text, 0.8f), small);
		return text;
	}

	/** Another box behind an effect instead of the game's. False for the game's own. */
	public static boolean effectBack(GuiGraphics g, int x, int y, int w, int h) {
		if (EFFECTS.back.own()) return false;
		int gui = Minecraft.getInstance().getWindow().getGuiScale();
		Draw d = new Draw(g);
		EFFECTS.back.draw(d, x * gui, y * gui, w * gui, h * gui);
		d.end();
		return true;
	}

	/** The time left inside the game's own box for an effect; x and y are the box's corner. Its edge is 2 thick, so there's room from 2 to 22. */
	public static void effect(GuiGraphics g, int x, int y, MobEffectInstance effect) {
		int scale = Minecraft.getInstance().getWindow().getGuiScale(), seconds = effect.getDuration() / 20;
		String time = effect.isInfiniteDuration() ? "" : seconds >= 3600 ? seconds / 3600 + "h" : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
		int colour = EFFECT_COLOUR.argb(1);
		small(g, time, x + 12, y + 21, 0.5f, scale, colour);
		if (EFFECT_LEVEL.is("Show") && effect.getAmplifier() > 0) small(g, String.valueOf(effect.getAmplifier() + 1), x + 19, y + 9, 0.5f, scale, colour);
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

	public static void crosshair(GuiGraphics g) {
		Draw d = new Draw(g);
		Crosshair.draw(d);
		d.end();
	}
}
