package com.nox.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static com.nox.client.Modules.*;

/** The big map: everything seen so far in this dimension, north at the top. Dragged with the mouse, zoomed with the wheel. */
final class WorldMap extends Screen {
	private static final double NEAREST = 16, FARTHEST = 0.125;
	/** Design pixels for each block. Kept while playing. */
	private static double zoom = 2;

	private record Spot(int x, int y, int w, int h, Runnable click) {
		boolean has(double mx, double my) {
			return mx >= x && my >= y && mx < x + w && my < y + h;
		}
	}

	/** A region's picture, `halves` times halved. */
	private static final class Tile {
		DynamicTexture texture;
		CompletableFuture<int[]> coming;
		int changes;
		long asked, seen;
	}

	private record Which(long region, int halves) {}

	private final Map<Which, Tile> tiles = new HashMap<>();
	/** The block in the middle of the screen. Null while it stays with the player. */
	private double[] middle;
	private List<Spot> spots = List.of();
	private boolean held, dragged;
	private double downX, downY, fromX, fromZ;
	/** The place that was clicked on. */
	private int[] pin;
	/** False while the key that opened this is still held down. */
	private boolean armed = !Nox.MAP_OPEN.isDown();

	WorldMap() {
		super(Component.literal("Map"));
		MAP.on = true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void renderBackground(GuiGraphics g, int x, int y, float delta) {}

	private double mouseX() {
		var w = minecraft.getWindow();
		return minecraft.mouseHandler.xpos() * w.getWidth() / Math.max(1, w.getScreenWidth());
	}

	private double mouseY() {
		var w = minecraft.getWindow();
		return minecraft.mouseHandler.ypos() * w.getHeight() / Math.max(1, w.getScreenHeight());
	}

	/** Screen pixels for each block. */
	private double scale() {
		var w = minecraft.getWindow();
		return zoom * Draw.scale(w.getWidth(), w.getHeight());
	}

	private double[] middle() {
		if (middle != null) return middle;
		Vec3 me = minecraft.player.getPosition(minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(true));
		return new double[] { me.x, me.z };
	}

	/** The place on the map that's under a point of the screen. */
	private double[] at(double x, double y) {
		double[] m = middle();
		return new double[] { m[0] + (x - minecraft.getWindow().getWidth() / 2.0) / scale(), m[1] + (y - minecraft.getWindow().getHeight() / 2.0) / scale() };
	}

	@Override
	public void render(GuiGraphics g, int ignoredX, int ignoredY, float delta) {
		if (minecraft.player == null || minecraft.level == null) return;
		Draw d = new Draw(g);
		List<Spot> fresh = new ArrayList<>();
		double mx = mouseX(), my = mouseY(), s = scale();
		double[] m = middle();
		d.fill(0, 0, d.width, d.height, Minimap.EMPTY);
		ground(d, m, s);

		float part = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		Vec3 me = minecraft.player.getPosition(part);
		var view = new Minimap.View(d.width / 2.0, d.height / 2.0, d.width / 2.0, d.height / 2.0, 1 / s, false, m[0], m[1], 0, -1, 1, 0);
		Minimap.dots(d, minecraft, part, me, view);
		if (WAYS.on) waypoints(d, view, mx, my);
		Minimap.arrow(d, minecraft, view.x(me.x, me.z), view.y(me.x, me.z), Math.toRadians(minecraft.player.getViewYRot(part) + 180), 20);

		if (pin != null) {
			int px = (int) Math.round(view.x(pin[0] + 0.5, pin[1] + 0.5)), py = (int) Math.round(view.y(pin[0] + 0.5, pin[1] + 0.5)), dot = d.px(8), line = d.px(2);
			d.round(px - dot / 2 - line, py - dot / 2 - line, dot + line * 2, dot + line * 2, d.px(20), Draw.alpha(Draw.BLACK, 0.75f));
			d.round(px - dot / 2, py - dot / 2, dot, dot, d.px(20), Draw.ACCENT);
			int w = d.textWidth("New waypoint", Draw.Type.TEXT) + d.px(50), h = d.px(36), x = Math.clamp(px - w / 2, d.px(8), Math.max(d.px(8), d.width - w - d.px(8))), y = py + d.px(14) + h > d.height ? py - d.px(14) - h : py + d.px(14);
			Spot add = new Spot(x, y, w, h, () -> minecraft.setScreen(new NewWaypoint(pin[0], pin[1])));
			d.round(x, y, w, h, d.px(8), add.has(mx, my) ? 0xFFFFFFFF : Draw.ACCENT);
			d.icon("plus", x + d.px(12), y, d.px(17), h, d.px(17), 2, Draw.INK);
			d.text("New waypoint", x + d.px(36), y + d.px(24), Draw.INK, Draw.Type.TEXT);
			fresh.add(add);
		}

		int size = d.px(40), edge = d.px(18), x = d.width - edge - size, y = d.height - edge - size;
		button(d, fresh, mx, my, "minus", x, y, size, () -> zoom(0.5, d.width / 2.0, d.height / 2.0));
		button(d, fresh, mx, my, "plus", x, y - size - d.px(6), size, () -> zoom(2, d.width / 2.0, d.height / 2.0));
		if (middle != null) button(d, fresh, mx, my, "locate", x, y - (size + d.px(6)) * 2, size, () -> middle = null);
		button(d, fresh, mx, my, "close", x, edge, size, this::onClose);
		// Servers can hide coordinates. That counts here too.
		if (!minecraft.showOnlyReducedInfo()) {
			double[] over = at(mx, my);
			String where = "X " + (int) Math.floor(over[0]) + "   Z " + (int) Math.floor(over[1]);
			int h = d.px(34);
			d.round(edge, d.height - edge - h, d.textWidth(where, Draw.Type.TEXT) + d.px(28), h, d.px(8), Draw.alpha(Draw.BLACK, 0.7f));
			d.text(where, edge + d.px(14), d.height - edge - h + d.px(22), Draw.TEXT, Draw.Type.TEXT);
		}
		spots = fresh;
		d.end();
	}

	private void button(Draw d, List<Spot> fresh, double mx, double my, String icon, int x, int y, int size, Runnable click) {
		Spot s = new Spot(x, y, size, size, click);
		fresh.add(s);
		boolean hover = s.has(mx, my);
		d.round(x, y, size, size, d.px(8), Draw.alpha(Draw.BLACK, hover ? 0.9f : 0.7f));
		d.icon(icon, x, y, size, size, d.px(19), 1.9, hover ? Draw.ACCENT : Draw.TEXT);
	}

	// ---- the ground ----

	private void ground(Draw d, double[] m, double s) {
		long now = System.currentTimeMillis();
		int halves = Math.clamp((int) Math.floor(-Math.log(s) / Math.log(2) + 0.01), 0, 3), uploads = 4;
		int left = region(m[0] - d.width / 2.0 / s), right = region(m[0] + d.width / 2.0 / s), top = region(m[1] - d.height / 2.0 / s), bottom = region(m[1] + d.height / 2.0 / s);
		var sampler = RenderSystem.getSamplerCache().getClampToEdge(s < 1 ? FilterMode.LINEAR : FilterMode.NEAREST);
		for (int z = top; z <= bottom; z++) for (int x = left; x <= right; x++) {
			long key = Atlas.key(x, z);
			if (!Atlas.has(key)) continue;
			Tile t = tiles.computeIfAbsent(new Which(key, halves), k -> new Tile());
			t.seen = now;
			int changes = Atlas.changes(key);
			if (t.coming != null && t.coming.isDone() && uploads > 0) {
				uploads--;
				show(t, Atlas.SIDE >> halves);
			}
			if (t.coming == null && (t.texture == null || t.changes != changes && now - t.asked > 1000)) {
				t.changes = changes;
				t.asked = now;
				t.coming = Atlas.picture(key, halves);
			}
			DynamicTexture texture = t.texture;
			// Until it's there, one from before zooming does.
			for (int i = 0; i < 4 && texture == null; i++) if (tiles.get(new Which(key, i)) instanceof Tile other && other.texture != null) {
				other.seen = now;
				texture = other.texture;
			}
			if (texture == null) continue;
			double x0 = d.width / 2.0 + ((double) x * Atlas.SIDE - m[0]) * s, y0 = d.height / 2.0 + ((double) z * Atlas.SIDE - m[1]) * s, side = Atlas.SIDE * s;
			new Mesh().stamp(x0 + side / 2, y0 + side / 2, side, 0xFFFFFFFF).draw(d, texture, sampler);
		}
		tiles.values().removeIf(t -> {
			if (now - t.seen < 2000) return false;
			free(t);
			return true;
		});
	}

	private static int region(double block) {
		return Math.floorDiv((int) Math.floor(block), Atlas.SIDE);
	}

	private static void show(Tile t, int side) {
		int[] pixels = t.coming.join();
		t.coming = null;
		if (t.texture == null) t.texture = new DynamicTexture(() -> "Nox world map", side, side, false);
		NativeImage image = t.texture.getPixels();
		for (int i = 0; i < pixels.length; i++) image.setPixel(i % side, i / side, pixels[i]);
		t.texture.upload();
	}

	private static void free(Tile t) {
		// One that hasn't been started yet is skipped then.
		if (t.coming != null) t.coming.cancel(false);
		if (t.texture != null) t.texture.close();
	}

	@Override
	public void removed() {
		tiles.values().forEach(WorldMap::free);
		tiles.clear();
	}

	// ---- waypoints ----

	private void waypoints(Draw d, Minimap.View v, double mx, double my) {
		int size = d.px(18), high = d.px(20);
		String world = Waypoints.world(minecraft);
		List<Waypoints.Point> all = new ArrayList<>(Waypoints.all().stream().filter(p -> p.on && p.world.equals(world)).toList());
		Waypoints.Point over = null;
		for (var p : all) if (Math.max(Math.abs(v.x(p.middle().x, p.middle().z) - mx), Math.abs(v.y(p.middle().x, p.middle().z) - my)) <= size / 2.0 + d.px(2)) over = p;
		for (var p : all) Minimap.pin(d, p, v.x(p.middle().x, p.middle().z), v.y(p.middle().x, p.middle().z), size);
		// The names, as far as there's room. The one under the mouse always has it.
		if (over != null) {
			all.remove(over);
			all.addFirst(over);
		}
		List<int[]> taken = new ArrayList<>();
		for (var p : all) {
			String text = p == over ? p.name + "  ·  " + Waypoints.far(p.middle().distanceTo(minecraft.player.position())) : p.name;
			int w = d.textWidth(text, Draw.Type.SMALL) + d.px(12), x = (int) Math.round(v.x(p.middle().x, p.middle().z)) - w / 2, y = (int) Math.round(v.y(p.middle().x, p.middle().z)) + size / 2 + d.px(4);
			if (x > d.width || y > d.height || x + w < 0 || y + high < 0 || taken.stream().anyMatch(t -> x < t[0] + t[2] && t[0] < x + w && y < t[1] + high && t[1] < y + high)) continue;
			taken.add(new int[] { x, y, w });
			d.round(x, y, w, high, d.px(5), Draw.alpha(Draw.BLACK, 0.7f));
			d.text(text, x + d.px(6), y + d.px(14), Draw.TEXT, Draw.Type.SMALL);
		}
	}

	// ---- mouse and keys ----

	/** Keeps the place under the mouse where it is. */
	private void zoom(double by, double x, double y) {
		double to = Math.clamp(zoom * by, FARTHEST, NEAREST);
		if (to == zoom) return;
		double[] before = at(x, y);
		boolean centred = middle == null && Math.abs(x - minecraft.getWindow().getWidth() / 2.0) < 1;
		zoom = to;
		if (centred) return;
		double[] after = at(x, y), m = middle();
		middle = new double[] { m[0] + before[0] - after[0], m[1] + before[1] - after[1] };
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
		double mx = mouseX(), my = mouseY();
		if (e.button() != 0) return true;
		for (Spot s : spots) if (s.has(mx, my)) {
			s.click.run();
			return true;
		}
		held = true;
		dragged = false;
		downX = mx;
		downY = my;
		double[] m = middle();
		fromX = m[0];
		fromZ = m[1];
		return true;
	}

	@Override
	public void mouseMoved(double x, double y) {
		if (!held) return;
		double dx = mouseX() - downX, dy = mouseY() - downY;
		// A hand is never completely still.
		if (!dragged && Math.hypot(dx, dy) < 5) return;
		dragged = true;
		middle = new double[] { Math.clamp(fromX - dx / scale(), -3e7, 3e7), Math.clamp(fromZ - dy / scale(), -3e7, 3e7) };
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		if (held && !dragged) {
			double[] to = at(downX, downY);
			pin = pin == null ? new int[] { (int) Math.floor(to[0]), (int) Math.floor(to[1]) } : null;
		}
		held = false;
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		if (dy != 0 && !held) zoom(Math.pow(1.25, Math.clamp(dy, -4, 4)), mouseX(), mouseY());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (Nox.MAP_OPEN.matches(e)) {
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
}
