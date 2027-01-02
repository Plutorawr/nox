package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.MapColor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The box for a new waypoint: a name, a colour and the blocks around you that belong to it. */
final class NewWaypoint extends Screen {
	private record Spot(int x, int y, int w, int h, Runnable click) {}

	/** Blocks to each side of the middle one. */
	private static final int REACH = 4, SIDE = REACH * 2 + 1;

	/** A block of the grid, seen from above. */
	private record Cell(BlockPos at, int colour) {}

	final Waypoints.Point point = Waypoints.here(Minecraft.getInstance());
	private final Field name = new Field(point.name);
	private List<Spot> spots = List.of();
	/** False while the key that opened this is still held down: it would be typed. */
	private boolean armed = !Nox.WAY_NEW.isDown();

	/** Opened from the list, so it goes back there. */
	private final boolean fromList;
	private final List<Cell> cells = new ArrayList<>();
	private int gridX, gridY, step;
	/** While the mouse is held: whether blocks are being added or taken away. */
	private Boolean adding;

	NewWaypoint(boolean fromList) {
		super(Component.literal("New waypoint"));
		this.fromList = fromList;
		var mc = Minecraft.getInstance();
		BlockPos below = mc.player.getOnPos();
		// What's ahead of the player is at the top.
		Direction ahead = mc.player.getDirection(), right = ahead.getClockWise();
		for (int row = 0; row < SIDE; row++) for (int column = 0; column < SIDE; column++) {
			BlockPos at = surface(mc.level, below.relative(ahead, REACH - row).relative(right, column - REACH));
			var light = at.getY() > below.getY() ? MapColor.Brightness.HIGH : at.getY() < below.getY() ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
			int colour = mc.level.getBlockState(at).getMapColor(mc.level, at).calculateARGBColor(light);
			cells.add(new Cell(at, colour));
		}
		point.blocks.add(cells.get(cells.size() / 2).at);
	}

	/** The top block of a column, close to the height the player stands at. Of a high wall it's the block beside the player's feet. */
	private static BlockPos surface(Level level, BlockPos start) {
		if (solid(level, start)) {
			for (int i = 1; i <= REACH; i++) if (!solid(level, start.above(i))) return start.above(i - 1);
			return start.above();
		}
		for (int i = 1; i <= REACH; i++) if (solid(level, start.below(i))) return start.below(i);
		return start;
	}

	private static boolean solid(Level level, BlockPos at) {
		var state = level.getBlockState(at);
		return !state.getCollisionShape(level, at).isEmpty() || !state.getFluidState().isEmpty();
	}

	/** The block of the grid under the mouse, if any. */
	private Cell under(double mx, double my) {
		if (step == 0 || mx < gridX || my < gridY) return null;
		int column = (int) (mx - gridX) / step, row = (int) (my - gridY) / step;
		return column < SIDE && row < SIDE ? cells.get(row * SIDE + column) : null;
	}

	private void paint(Cell c) {
		if (c != null && (adding ? point.blocks.add(c.at) : point.blocks.remove(c.at))) point.changed();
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
		int w = d.px(286), h = d.px(468), x = Math.max(0, d.width - w - d.px(26)), y = Math.max(0, (d.height - h) / 2), pad = d.px(16), left = x + pad, inner = w - pad * 2, r = d.px(6);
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
		int gap = Math.max(1, d.px(2)), cell = (inner - gap * (SIDE - 1)) / SIDE;
		step = cell + gap;
		gridX = left + (inner - step * SIDE + gap) / 2;
		gridY = row;
		Cell over = under(mouseX(), mouseY());
		for (int i = 0; i < cells.size(); i++) {
			Cell c = cells.get(i);
			int cx = gridX + i % SIDE * step, cy = gridY + i / SIDE * step;
			boolean chosen = point.blocks.contains(c.at);
			d.round(cx, cy, cell, cell, d.px(4), chosen ? 0xFF000000 | point.rgb : Draw.alpha(0xFF000000 | c.colour, c == over ? 0.85f : 0.5f));
			// Where the player stands, looking up.
			if (i == cells.size() / 2) d.icon("arrow-up", cx, cy, cell, cell, d.px(14), 2.6, chosen ? Draw.INK : Draw.TEXT);
		}

		row += step * SIDE - gap + d.px(14);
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
	public void onClose() {
		minecraft.setScreen(fromList ? new Menu(Menu.WAYS) : null);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
		double mx = mouseX(), my = mouseY();
		if (e.button() != 0) return true;
		Cell c = under(mx, my);
		if (c != null) {
			adding = !point.blocks.contains(c.at);
			paint(c);
			return true;
		}
		for (Spot s : spots) {
			if (mx < s.x || my < s.y || mx >= s.x + s.w || my >= s.y + s.h) continue;
			s.click.run();
			break;
		}
		return true;
	}

	@Override
	public void mouseMoved(double x, double y) {
		if (adding != null) paint(under(mouseX(), mouseY()));
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		adding = null;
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
