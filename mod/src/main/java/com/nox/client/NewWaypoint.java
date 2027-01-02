package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The small box for a new waypoint: a name, a colour, Enter. */
final class NewWaypoint extends Screen {
	private record Spot(int x, int y, int w, int h, Runnable click) {}

	private final Waypoints.Point point = Waypoints.here(Minecraft.getInstance());
	private final Field name = new Field(point.name);
	private List<Spot> spots = List.of();
	/** False while the key that opened this is still held down: it would be typed. */
	private boolean armed = !Nox.WAY_NEW.isDown();

	NewWaypoint() {
		super(Component.literal("New waypoint"));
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
	public void renderBackground(GuiGraphics g, int x, int y, float delta) {}

	private double mouseX() {
		var w = minecraft.getWindow();
		return minecraft.mouseHandler.xpos() * w.getWidth() / Math.max(1, w.getScreenWidth());
	}

	private double mouseY() {
		var w = minecraft.getWindow();
		return minecraft.mouseHandler.ypos() * w.getHeight() / Math.max(1, w.getScreenHeight());
	}

	@Override
	public void render(GuiGraphics g, int mx, int my, float delta) {
		Draw d = new Draw(g);
		var fresh = new ArrayList<Spot>();
		int w = d.px(286), h = d.px(196), x = (d.width - w) / 2, y = (d.height - h) / 2, pad = d.px(16), left = x + pad, inner = w - pad * 2, r = d.px(6);
		d.round(x, y, w, h, d.px(8), Draw.alpha(Draw.BLACK, 0.7f));
		d.text("New waypoint", left, y + d.px(36), Draw.TEXT, Draw.Type.MID);

		int row = y + d.px(54), high = d.px(36);
		d.round(left, row, inner, high, r, 0x1AFFFFFF);
		d.outline(left, row, inner, high, r, d.px(2), Draw.ACCENT);
		name.draw(d, left + d.px(12), row + d.px(23));

		row += high + d.px(12);
		int size = d.px(28), n = Waypoints.COLOURS.length, ring = d.px(3);
		for (int i = 0; i < n; i++) {
			int rgb = Waypoints.COLOURS[i], at = left + i * (inner - size) / (n - 1);
			d.round(at, row, size, size, r, 0xFF000000 | rgb);
			if (point.rgb == rgb) d.outline(at - ring, row - ring, size + ring * 2, size + ring * 2, r + ring, d.px(2), 0xFFFFFFFF);
			fresh.add(new Spot(at, row, size, size, () -> point.rgb = rgb));
		}

		row += size + d.px(14);
		boolean hover = mouseX() >= left && mouseX() < left + inner && mouseY() >= row && mouseY() < row + high;
		d.round(left, row, inner, high, r, hover ? 0xFFFFFFFF : Draw.ACCENT);
		d.centred("Save", left, inner, row + d.px(24), Draw.INK, Draw.Type.TITLE);
		fresh.add(new Spot(left, row, inner, high, this::save));
		spots = fresh;
		d.end();
	}

	private void save() {
		if (!name.text.isBlank()) point.name = name.text.trim();
		Waypoints.add(point);
		onClose();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
		double mx = mouseX(), my = mouseY();
		if (e.button() == 0) for (Spot s : spots) {
			if (mx < s.x || my < s.y || mx >= s.x + s.w || my >= s.y + s.h) continue;
			s.click.run();
			break;
		}
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.key() == GLFW.GLFW_KEY_ENTER || e.key() == GLFW.GLFW_KEY_KP_ENTER) {
			save();
			return true;
		}
		return name.key(e) || super.keyPressed(e);
	}

	@Override
	public boolean keyReleased(KeyEvent e) {
		armed = true;
		return super.keyReleased(e);
	}

	@Override
	public boolean charTyped(CharacterEvent e) {
		if (armed) name.typed(e);
		return true;
	}
}
