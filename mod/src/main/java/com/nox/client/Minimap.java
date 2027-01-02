package com.nox.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static com.nox.client.Modules.*;

/** A small map of what's around the player: the ground, everyone on it and the waypoints. Also draws the ground for the big one. */
final class Minimap {
	/**
	 * The ground as a picture with one pixel for each block. Every chunk has its fixed place in it, counted from the
	 * world's middle and starting over after SIDE chunks, so walking never moves anything.
	 */
	private static final int SIDE = 32, PIXELS = SIDE * 16;
	static final int EMPTY = 0xFF14141B;
	/** After how many ticks a chunk is looked at again: on the small map, and farther away. */
	private static final int SOON = 40, LATER = 600;
	private static DynamicTexture ground;
	private static ClientLevel level;
	/** Which chunk is drawn in each place, and when. */
	private static final long[] drawn = new long[SIDE * SIDE];
	private static final int[] when = new int[SIDE * SIDE];
	private static int ticks;
	/** Under a roof, as in the Nether, the map shows the floor around this height. */
	private static int floor;
	/** The chunk being looked at, row by row. */
	private static final int[] colours = new int[256];

	private Minimap() {}

	// ---- the ground ----

	private record Chunk(int x, int z, int place, boolean fresh, int far) {}

	static void tick(Minecraft mc) {
		if (mc.level == null && level != null) Atlas.enter(mc, level = null);
		if (!MAP.on || mc.level == null || mc.player == null) return;
		ticks++;
		if (ground == null) ground = new DynamicTexture(() -> "Nox map", PIXELS, PIXELS, false);
		if (level != mc.level) {
			level = mc.level;
			Atlas.enter(mc, level);
			Arrays.fill(drawn, Long.MAX_VALUE);
			ground.getPixels().fillRect(0, 0, PIXELS, PIXELS, EMPTY);
			ground.upload();
		}
		boolean roof = level.dimensionType().hasCeiling();
		int eyes = (int) Math.floor(mc.player.getEyeY()), cx = mc.player.getBlockX() >> 4, cz = mc.player.getBlockZ() >> 4;
		if (roof && Math.abs(eyes - floor) > 3) {
			floor = eyes;
			Arrays.fill(when, ticks - 1000);
		}
		Atlas.tick();
		int near = (int) Math.ceil(MAP_RANGE.get() * (MAP_SHAPE.is("Square") && MAP_TURN.is("You") ? 1.42 : 1) / 16) + 1;
		// The big map takes everything that's loaded.
		int reach = Math.max(near, Math.min(SIDE / 2 - 1, mc.options.getEffectiveRenderDistance()));
		List<Chunk> due = new ArrayList<>();
		for (int z = cz - reach; z <= cz + reach; z++) for (int x = cx - reach; x <= cx + reach; x++) {
			int place = (z & SIDE - 1) * SIDE + (x & SIDE - 1);
			boolean fresh = drawn[place] != key(x, z);
			boolean close = Math.max(Math.abs(x - cx), Math.abs(z - cz)) <= near;
			if (fresh || ticks - when[place] > (close ? SOON : LATER)) due.add(new Chunk(x, z, place, fresh, (x - cx) * (x - cx) + (z - cz) * (z - cz)));
		}
		// New ground first, from the middle outwards. Then what hasn't been looked at for the longest time.
		due.sort(Comparator.<Chunk, Boolean>comparing(c -> !c.fresh).thenComparing(c -> c.fresh ? c.far : when[c.place]));
		int left = 8;
		for (Chunk c : due) {
			if (left == 0) break;
			LevelChunk chunk = level.getChunkSource().getChunk(c.x, c.z, ChunkStatus.FULL, false);
			if (chunk == null) {
				// The place may still show ground from far away.
				if (c.fresh && drawn[c.place] != Long.MAX_VALUE) {
					ground.getPixels().fillRect((c.x & SIDE - 1) * 16, (c.z & SIDE - 1) * 16, 16, 16, EMPTY);
					drawn[c.place] = Long.MAX_VALUE;
					upload(c);
				}
				continue;
			}
			// Without the chunk to the north, its first row would get the wrong light. It's looked at again soon.
			boolean whole = paint(chunk, c, roof);
			if (whole) Atlas.put(c.x, c.z, colours);
			drawn[c.place] = key(c.x, c.z);
			when[c.place] = whole ? ticks : ticks - LATER + SOON;
			upload(c);
			left--;
		}
	}

	private static long key(int x, int z) {
		return (long) x << 32 | z & 0xFFFFFFFFL;
	}

	private static void upload(Chunk c) {
		int x = (c.x & SIDE - 1) * 16, y = (c.z & SIDE - 1) * 16;
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(ground.getTexture(), ground.getPixels(), 0, 0, x, y, 16, 16, x, y);
	}

	private static boolean paint(LevelChunk chunk, Chunk c, boolean roof) {
		NativeImage image = ground.getPixels();
		LevelChunk north = roof ? null : level.getChunkSource().getChunk(c.x, c.z - 1, ChunkStatus.FULL, false);
		var at = new BlockPos.MutableBlockPos();
		for (int x = 0; x < 16; x++) {
			int before = north == null ? Integer.MIN_VALUE : top(north, at, x, 15);
			for (int z = 0; z < 16; z++) {
				int y = roof ? under(chunk, at, x, z) : top(chunk, at, x, z), argb = 0;
				if (y > Integer.MIN_VALUE) {
					at.set(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
					BlockState state = chunk.getBlockState(at);
					MapColor colour = state.getMapColor(level, at);
					var light = MapColor.Brightness.NORMAL;
					if (!state.getFluidState().isEmpty() && !state.blocksMotion()) {
						// Deep water is darker.
						int deep = 0;
						while (deep < 10 && !chunk.getFluidState(at.move(0, -1, 0)).isEmpty()) deep++;
						light = deep < 2 ? MapColor.Brightness.HIGH : deep < 6 ? MapColor.Brightness.NORMAL : MapColor.Brightness.LOW;
					} else if (roof) light = y >= floor ? MapColor.Brightness.LOWEST : y > floor - 4 ? MapColor.Brightness.HIGH : y > floor - 12 ? MapColor.Brightness.NORMAL : MapColor.Brightness.LOW;
					else if (before > Integer.MIN_VALUE) light = y > before ? MapColor.Brightness.HIGH : y < before ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
					argb = 0xFF000000 | colour.calculateARGBColor(light);
				}
				colours[z * 16 + x] = argb;
				image.setPixel((c.x & SIDE - 1) * 16 + x, (c.z & SIDE - 1) * 16 + z, argb == 0 ? EMPTY : argb);
				before = y;
			}
		}
		return roof || north != null;
	}

	/** The highest block that has a colour on maps; glass and the like have none. */
	private static int top(LevelChunk chunk, BlockPos.MutableBlockPos at, int x, int z) {
		int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), lowest = level.getMinY();
		at.set(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
		while (y >= lowest && chunk.getBlockState(at).getMapColor(level, at) == MapColor.NONE) at.setY(--y);
		return y < lowest ? Integer.MIN_VALUE : y;
	}

	/** The ground below the player's height, or the wall at that height. */
	private static int under(LevelChunk chunk, BlockPos.MutableBlockPos at, int x, int z) {
		int y = floor, lowest = Math.max(level.getMinY(), floor - 40);
		at.set(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
		while (y >= lowest && chunk.getBlockState(at).getMapColor(level, at) == MapColor.NONE) at.setY(--y);
		return y < lowest ? Integer.MIN_VALUE : y;
	}

	// ---- on screen ----

	/**
	 * A part of the screen that shows a part of the world: its middle and half its size in pixels, how many blocks a pixel is,
	 * the place in the middle, and which way is up and right in the world.
	 */
	record View(double left, double top, double halfW, double halfH, double blocks, boolean round, double cx, double cz, double ux, double uz, double rx, double rz) {
		double x(double wx, double wz) {
			return left + ((wx - cx) * rx + (wz - cz) * rz) / blocks;
		}

		double y(double wx, double wz) {
			return top - ((wx - cx) * ux + (wz - cz) * uz) / blocks;
		}

		/** How far out a point is: 1 is `in` pixels from the edge. */
		double out(double x, double y, double in) {
			double ax = Math.abs(x - left) / (halfW - in), ay = Math.abs(y - top) / (halfH - in);
			return round ? Math.hypot(ax, ay) : Math.max(ax, ay);
		}
	}

	static int size(Draw d) {
		return d.px(MAP_SIZE.get());
	}

	/** Below the game's own effect icons, which are in the same corner. */
	static int top(Minecraft mc, int edge) {
		int rows = 0;
		if (mc.player != null) for (var e : mc.player.getActiveEffects()) if (e.showIcon()) rows = Math.max(rows, e.getEffect().value().isBeneficial() ? 1 : 2);
		return edge + rows * 26 * mc.getWindow().getGuiScale();
	}

	static void draw(Draw d, Minecraft mc, int left, int top, int size) {
		if (mc.player == null || level == null || ground == null) return;
		float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true), was = d.fade;
		Vec3 me = mc.player.getPosition(part);
		boolean round = MAP_SHAPE.is("Round"), turns = MAP_TURN.is("You");
		float look = mc.player.getViewYRot(part);
		double half = size / 2.0, mx = left + half, my = top + half, blocks = MAP_RANGE.get() / half;
		// Which way is up and right on the map, in the world.
		double yaw = turns ? Math.toRadians(look) : Math.PI, ux = -Math.sin(yaw), uz = Math.cos(yaw), rx = -uz, rz = ux;
		d.fade = was * MAP_ALPHA.get() / 100;

		// The ground: a fan of pieces from the middle to the edge.
		double[][] rim = round ? circle(half) : square(half, d.px(8));
		Mesh map = new Mesh();
		for (int i = 0; i < rim.length; i += 2) {
			double[][] p = { { 0, 0 }, rim[i], rim[(i + 1) % rim.length], rim[(i + 2) % rim.length] };
			for (double[] c : p) map.corner(mx + c[0], my + c[1], (me.x + (rx * c[0] - ux * c[1]) * blocks) / PIXELS, (me.z + (rz * c[0] - uz * c[1]) * blocks) / PIXELS, 0xFFFFFFFF);
		}
		map.draw(d, ground, RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
		d.fade = was;
		int line = Math.max(2, d.px(2));
		d.outline(left, top, size, size, round ? size / 2 : d.px(8), line, Draw.alpha(Draw.BLACK, 0.75f));

		View view = new View(mx, my, half, half, blocks, round, me.x, me.z, ux, uz, rx, rz);
		dots(d, mc, part, me, view);
		if (MAP_WAYS.is("Show") && WAYS.on) for (var p : Waypoints.all()) {
			if (!p.on || !p.world.equals(Waypoints.world(mc))) continue;
			double x = view.x(p.middle().x, p.middle().z), y = view.y(p.middle().x, p.middle().z), over = Math.max(1, view.out(x, y, d.px(8)));
			// One outside the map waits at its edge, in the right direction.
			pin(d, p, mx + (x - mx) / over, my + (y - my) / over, d.px(over > 1 ? 10 : 15));
		}

		arrow(d, mc, mx, my, turns ? 0 : Math.toRadians(look + 180), 15);
		if (turns) {
			double far = half - d.px(1), nx = -rz * far, ny = uz * far;
			if (!round) {
				double over = Math.max(Math.abs(nx), Math.abs(ny)) / far;
				nx /= over;
				ny /= over;
			}
			int n = d.px(16);
			d.round((int) Math.round(mx + nx) - n / 2, (int) Math.round(my + ny) - n / 2, n, n, n, 0xD907070A);
			d.centred("N", (int) Math.round(mx + nx) - n / 2, n, (int) Math.round(my + ny) + d.px(4), Draw.TEXT, Draw.Type.SMALL);
		}
	}

	/** A waypoint: its colour and, if there's room, its first letter. */
	static void pin(Draw d, Waypoints.Point p, double x, double y, int s) {
		int px = (int) Math.round(x - s / 2.0), py = (int) Math.round(y - s / 2.0), rim = Math.max(1, d.px(1.5));
		d.round(px - rim, py - rim, s + rim * 2, s + rim * 2, d.px(5), 0xB307070A);
		d.round(px, py, s, s, d.px(4), 0xFF000000 | p.rgb);
		if (s > d.px(11) && !p.name.isBlank()) d.centred(p.name.substring(0, p.name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT), px, s, py + s / 2 + d.px(4), Draw.INK, Draw.Type.SMALL);
	}

	/** The player, pointing where they look. */
	static void arrow(Draw d, Minecraft mc, double x, double y, double turn, double size) {
		double s = d.px(size) / 2.0, cos = Math.cos(turn) * s, sin = Math.sin(turn) * s;
		int white = 0xFFFFFFFF;
		new Mesh().corner(x - cos + sin, y - sin - cos, 0, 0, white).corner(x - cos - sin, y - sin + cos, 0, 1, white)
			.corner(x + cos - sin, y + sin + cos, 1, 1, white).corner(x + cos + sin, y + sin - cos, 1, 0, white)
			.draw(d, texture(mc, arrow(d.px(size))), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
	}

	/** Everyone within the chosen distance of the player. */
	static void dots(Draw d, Minecraft mc, float part, Vec3 me, View v) {
		if (MAP_WHO.is("None")) return;
		Mesh dots = new Mesh();
		List<Runnable> faces = new ArrayList<>();
		double near = MAP_NEAR.get(), big = d.px(8), small = d.px(6);
		for (Entity e : level.entitiesForRendering()) {
			boolean player = e instanceof Player, alive = e instanceof LivingEntity;
			if (e == mc.player || MAP_WHO.is("Players") && !player || MAP_WHO.is("Mobs too") && !alive) continue;
			Vec3 at = e.getPosition(part), to = at.subtract(me);
			if (to.x * to.x + to.z * to.z > near * near) continue;
			double x = v.x(at.x, at.z), y = v.y(at.x, at.z);
			if (v.out(x, y, d.px(5)) > 1) continue;
			// Someone far above or below is paler.
			float seen = Math.abs(to.y) > 10 ? 0.5f : 1;
			if (player && MAP_FACES.is("Heads") && e instanceof AbstractClientPlayer p) {
				int s = d.px(14), rim = Math.max(1, d.px(1.5)), px = (int) Math.round(x - s / 2.0), py = (int) Math.round(y - s / 2.0);
				faces.add(() -> {
					d.fill(px - rim, py - rim, s + rim * 2, s + rim * 2, Draw.alpha(0xFF07070A, 0.8f * seen));
					PlayerFaceRenderer.draw(d.g, p.getSkin(), px, py, s, Draw.alpha(0xFFFFFFFF, d.fade * seen));
				});
			} else {
				int rgb = player ? 0xFFFFFF : e instanceof Enemy ? 0xFF5C5C : alive ? 0x57E0C2 : 0xFFC04D;
				dots.stamp(x, y, alive ? big : small, Draw.alpha(0xFF000000 | rgb, seen));
			}
		}
		dots.draw(d, texture(mc, dot((int) big)), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		faces.forEach(Runnable::run);
	}

	private static net.minecraft.client.renderer.texture.AbstractTexture texture(Minecraft mc, Identifier id) {
		return mc.getTextureManager().getTexture(id);
	}

	/** Around the edge the way Minecraft expects it: anything the other way round counts as seen from behind. */
	private static double[][] circle(double r) {
		double[][] out = new double[72][];
		for (int i = 0; i < out.length; i++) out[i] = new double[] { Math.sin(i * Math.PI * 2 / out.length) * r, Math.cos(i * Math.PI * 2 / out.length) * r };
		return out;
	}

	private static double[][] square(double half, double r) {
		double[][] out = new double[32][];
		for (int i = 0; i < out.length; i++) {
			double a = (i / 8 + i % 8 / 7.0) * Math.PI / 2, x = Math.sin(a), y = Math.cos(a);
			int corner = i / 8;
			out[i] = new double[] { (corner < 2 ? 1 : -1) * (half - r) + x * r, (corner == 0 || corner == 3 ? 1 : -1) * (half - r) + y * r };
		}
		return out;
	}

	/** White with a dark edge, so its colour can be chosen when drawing. */
	private static Identifier dot(int size) {
		return Shapes.get("dot", size, size, (x, y) -> {
			double far = Math.hypot(x + 0.5 - size / 2.0, y + 0.5 - size / 2.0), r = size / 2.0, edge = Math.max(1, size / 6.0);
			int light = (int) Math.round(255 * Math.clamp(r - edge + 0.5 - far, 0, 1)), cover = (int) Math.round(255 * Math.clamp(r + 0.5 - far, 0, 1));
			return cover << 24 | light * 0x010101;
		});
	}

	private static Identifier arrow(int size) {
		return Shapes.get("here", size, size, (x, y) -> {
			int cover = 0, light = 0;
			for (int i = 0; i < 16; i++) {
				double px = (x + (i % 4 + 0.5) / 4) / size, py = (y + (i / 4 + 0.5) / 4) / size;
				if (pointer(px, py, 0)) cover++;
				if (pointer(px, py, 0.1)) light++;
			}
			return cover == 0 ? 0 : cover * 255 / 16 << 24 | light * 255 / cover * 0x010101;
		});
	}

	/** Inside an arrowhead that points up, with a notch below. */
	private static boolean pointer(double x, double y, double in) {
		double side = Math.abs(x - 0.5), down = (y - 0.02 - in * 1.9) / 0.94;
		return down > 0 && side < down * 0.44 - in * 0.15 && y < 0.96 - in * 0.9 - (0.44 - side) * 0.42 + in * 0.1;
	}
}
