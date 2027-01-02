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
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** The box for a new waypoint: a name, where its middle is, a colour and the blocks that belong to it. */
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

	/** What it goes back to. */
	private final Supplier<Screen> back;
	private final List<Cell> cells = new ArrayList<>();
	/** X, Y and Z of the middle. Empty on servers that hide coordinates. */
	private final List<Field> numbers = new ArrayList<>();
	private Field active = name;
	/** What's at the top of the grid: where the player looks. */
	private final Direction ahead;
	private int gridX, gridY, step;
	/** While the mouse is held: whether blocks are being added or taken away. */
	private Boolean adding;

	/** Where the player is. */
	NewWaypoint(boolean fromList) {
		// On an edge, that's the block that carries the player.
		this(Minecraft.getInstance().player.getOnPos().getX(), Minecraft.getInstance().player.getBlockY(), Minecraft.getInstance().player.getOnPos().getZ(), Minecraft.getInstance().player.getDirection(), () -> fromList ? new Menu(Menu.WAYS) : null);
	}

	/** A place on the map. */
	NewWaypoint(int x, int z) {
		this(x, ground(x, z), z, Direction.NORTH, WorldMap::new);
	}

	private NewWaypoint(int x, int y, int z, Direction ahead, Supplier<Screen> back) {
		super(Component.literal("New waypoint"));
		this.back = back;
		this.ahead = ahead;
		var mc = Minecraft.getInstance();
		point.x = x;
		point.y = y;
		point.z = z;
		if (!mc.showOnlyReducedInfo()) for (int v : new int[] { point.x, point.y, point.z }) numbers.add(new Field(String.valueOf(v), true));
		grid(mc.level);
	}

	/** On top of the ground. Where that isn't loaded, or under a roof as in the Nether, it's the player's height. */
	private static int ground(int x, int z) {
		var mc = Minecraft.getInstance();
		if (mc.level.dimensionType().hasCeiling() || !mc.level.hasChunk(x >> 4, z >> 4)) return mc.player.getBlockY();
		return mc.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
	}

	/** Looks up the blocks around the middle. The chosen squares stay chosen; at first that's the one in the middle. */
	private void grid(Level level) {
		boolean[] chosen = new boolean[SIDE * SIDE];
		if (cells.isEmpty()) chosen[chosen.length / 2] = true;
		for (int i = 0; i < cells.size(); i++) chosen[i] = point.blocks.contains(cells.get(i).at);
		cells.clear();
		point.blocks.clear();
		BlockPos middle = middle(level, new BlockPos(point.x, point.y, point.z));
		for (int i = 0; i < chosen.length; i++) {
			int across = i % SIDE - REACH, up = REACH - i / SIDE;
			BlockPos at = across == 0 && up == 0 ? middle : surface(level, middle.relative(ahead, up).relative(ahead.getClockWise(), across));
			var light = at.getY() > middle.getY() ? MapColor.Brightness.HIGH : at.getY() < middle.getY() ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
			cells.add(new Cell(at, level.getBlockState(at).getMapColor(level, at).calculateARGBColor(light)));
			if (chosen[i]) point.blocks.add(at);
		}
		point.changed();
	}

	/** The block at these coordinates, or what someone there would stand on. */
	private static BlockPos middle(Level level, BlockPos at) {
		for (int i = 0; i <= REACH + 1; i++) if (solid(level, at.below(i))) return at.below(i);
		return at.below();
	}

	/** Takes over the numbers as far as they make sense. */
	private void moved() {
		int[] to = { point.x, point.y, point.z };
		for (int i = 0; i < 3; i++) {
			try {
				int far = i == 1 ? 2000 : 30_000_000;
				to[i] = Math.clamp(Integer.parseInt(numbers.get(i).text), -far, far);
			} catch (NumberFormatException e) {
				// Empty or only a minus so far.
			}
		}
		if (to[0] == point.x && to[1] == point.y && to[2] == point.z) return;
		point.x = to[0];
		point.y = to[1];
		point.z = to[2];
		grid(minecraft.level);
	}

	private void nudge(Field f, int by) {
		moved();
		int i = numbers.indexOf(f);
		f.text = String.valueOf((i == 0 ? point.x : i == 1 ? point.y : point.z) + by);
		moved();
	}

	private void use(Field f) {
		// What was left unfinished shows its real value again.
		for (int i = 0; i < numbers.size(); i++) numbers.get(i).text = String.valueOf(i == 0 ? point.x : i == 1 ? point.y : point.z);
		active = f;
		f.select();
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
		int w = d.px(286), gap = Math.max(1, d.px(2)), coords = numbers.isEmpty() ? 0 : d.px(48);
		// In a low window the squares are smaller.
		int inside = w - d.px(32), cell = Math.max(d.px(10), Math.min((inside - gap * (SIDE - 1)) / SIDE, (d.height - d.px(210) - coords) / SIDE - gap));
		step = cell + gap;
		int h = d.px(210) + coords + step * SIDE - gap, x = Math.max(0, d.width - w - d.px(26)), y = Math.max(0, (d.height - h) / 2), pad = d.px(16), left = x + pad, inner = w - pad * 2, r = d.px(6);
		d.round(x, y, w, h, d.px(8), Draw.alpha(Draw.BLACK, 0.7f));
		d.text("New waypoint", left, y + d.px(36), Draw.TEXT, Draw.Type.MID);

		int row = y + d.px(54), high = d.px(36);
		d.round(left, row, inner, high, r, 0x1AFFFFFF);
		if (active == name) d.outline(left, row, inner, high, r, d.px(2), Draw.ACCENT);
		name.draw(d, left + d.px(12), row + d.px(23), Draw.Type.TEXT, active == name);
		fresh.add(new Spot(left, row, inner, high, () -> use(name)));

		if (coords > 0) row += coords;
		for (int i = 0; i < numbers.size(); i++) {
			Field f = numbers.get(i);
			int between = d.px(8), nw = (inner - between * 2) / 3, nx = left + i * (nw + between), in = d.px(24);
			d.round(nx, row, nw, high, r, 0x1AFFFFFF);
			if (active == f) d.outline(nx, row, nw, high, r, d.px(2), Draw.ACCENT);
			// Very long numbers take the letter's place.
			var type = d.textWidth(f.text, Draw.Type.TEXT) > nw - in - d.px(6) ? Draw.Type.SMALL : Draw.Type.TEXT;
			if (d.textWidth(f.text, type) > nw - in - d.px(4)) in = d.px(8);
			else d.text("XYZ".substring(i, i + 1), nx + d.px(9), row + d.px(23), Draw.SOFT, Draw.Type.TEXT);
			f.draw(d, nx + in, row + d.px(23), type, active == f);
			fresh.add(new Spot(nx, row, nw, high, () -> use(f)));
		}

		row += high + d.px(12);
		int size = d.px(28), n = Waypoints.COLOURS.length, ring = d.px(3);
		for (int i = 0; i < n; i++) {
			int rgb = Waypoints.COLOURS[i], at = left + i * (inner - size) / (n - 1);
			d.round(at, row, size, size, r, 0xFF000000 | rgb);
			if (point.rgb == rgb) d.outline(at - ring, row - ring, size + ring * 2, size + ring * 2, r + ring, d.px(2), 0xFFFFFFFF);
			fresh.add(new Spot(at, row, size, size, () -> point.rgb = rgb));
		}

		row += size + d.px(14);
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
		minecraft.setScreen(back.get());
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

	/** The wheel moves the middle one block at a time. */
	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		double mx = mouseX(), my = mouseY();
		// The first spot is the name, then the numbers.
		for (int i = 0; i < numbers.size() && i + 1 < spots.size(); i++) {
			Spot s = spots.get(i + 1);
			if (dy != 0 && mx >= s.x && my >= s.y && mx < s.x + s.w && my < s.y + s.h) nudge(numbers.get(i), dy > 0 ? 1 : -1);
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
		int i = numbers.indexOf(active);
		if (e.key() == GLFW.GLFW_KEY_TAB && !numbers.isEmpty()) {
			boolean back = (e.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;
			int next = Math.floorMod(i + 1 + (back ? -1 : 1), 4);
			use(next == 0 ? name : numbers.get(next - 1));
			return true;
		}
		if (i >= 0 && (e.key() == GLFW.GLFW_KEY_UP || e.key() == GLFW.GLFW_KEY_DOWN)) {
			nudge(active, e.key() == GLFW.GLFW_KEY_UP ? 1 : -1);
			return true;
		}
		if (!active.key(e)) return super.keyPressed(e);
		if (i >= 0) moved();
		return true;
	}

	@Override
	public boolean keyReleased(KeyEvent e) {
		armed = true;
		return super.keyReleased(e);
	}

	@Override
	public boolean charTyped(CharacterEvent e) {
		if (!armed) return true;
		active.typed(e);
		if (active != name) moved();
		return true;
	}
}
