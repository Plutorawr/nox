package com.nox.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nox.client.mixin.GameRendererAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.nox.client.Modules.*;

/** Places the player marked, each world and server with its own list. */
public final class Waypoints {
	static final int[] COLOURS = { 0xB9B4FF, 0xFFFFFF, 0x57E0C2, 0x3FA9FF, 0xFFC04D, 0xFF5C5C };

	static final class Point {
		String name, world;
		int x, y, z, rgb;
		boolean on = true;
		/** Where the player died. Older ones make room for new ones. */
		boolean death;
		/** The blocks that are highlighted. Call changed() after changing them. */
		final Set<BlockPos> blocks = new LinkedHashSet<>();
		private Shape shape;

		void changed() {
			shape = null;
		}

		/** Above its blocks, where its marker is. */
		Vec3 middle() {
			return shape().middle;
		}

		private Shape shape() {
			if (shape == null) shape = Shape.of(this);
			return shape;
		}
	}

	private record Face(Vec3 from, Vec3 to, Direction side) {}

	private record Line(Vec3 from, Vec3 to) {}

	/** An edge of one block: where it starts, and to which side of it there's nothing. */
	private record Edge(Direction.Axis along, BlockPos at, int u, int v) {}

	/** The blocks as one body, without the walls and edges between them. `middle` is where the marker goes. */
	private record Shape(Vec3 middle, AABB bounds, List<Face> faces, List<Line> lines) {
		/** Just outside the blocks, or both would flicker. */
		private static final double OUT = 0.01;

		static Shape of(Point p) {
			if (p.blocks.isEmpty()) return new Shape(new Vec3(p.x + 0.5, p.y + 1, p.z + 0.5), null, List.of(), List.of());
			List<Face> faces = new ArrayList<>();
			Set<Edge> edges = new HashSet<>();
			AABB bounds = null;
			double x = 0, z = 0;
			for (BlockPos b : p.blocks) {
				AABB box = new AABB(b);
				bounds = bounds == null ? box : bounds.minmax(box);
				x += b.getX() + 0.5;
				z += b.getZ() + 0.5;
				for (Direction side : Direction.values()) {
					if (p.blocks.contains(b.relative(side))) continue;
					Vec3 out = new Vec3(side.getStepX() * OUT, side.getStepY() * OUT, side.getStepZ() * OUT);
					faces.add(new Face(new Vec3(box.minX, box.minY, box.minZ).add(out), new Vec3(box.maxX, box.maxY, box.maxZ).add(out), side));
				}
				for (Direction.Axis along : Direction.Axis.values()) {
					Direction u = one(along, 1), v = one(along, 2);
					for (int i = 0; i < 4; i++) {
						BlockPos at = b.relative(u, i & 1).relative(v, i >> 1);
						int full = 0, su = 0, sv = 0;
						for (int j = 0; j < 4; j++) {
							if (p.blocks.contains(at.relative(u, -(j & 1)).relative(v, -(j >> 1)))) full++;
							else {
								su += (j & 1) == 0 ? 1 : -1;
								sv += j >> 1 == 0 ? 1 : -1;
							}
						}
						// In the middle of a flat side there's no edge.
						if (full < 4 && Math.abs(su) < 2 && Math.abs(sv) < 2) edges.add(new Edge(along, at, su, sv));
					}
				}
			}
			List<Line> lines = new ArrayList<>();
			for (Edge e : edges) {
				Direction on = one(e.along, 0), u = one(e.along, 1), v = one(e.along, 2);
				if (edges.contains(new Edge(e.along, e.at.relative(on, -1), e.u, e.v))) continue;
				int n = 1;
				while (edges.contains(new Edge(e.along, e.at.relative(on, n), e.u, e.v))) n++;
				Vec3 from = Vec3.atLowerCornerOf(e.at).add(u.getUnitVec3().scale(e.u * OUT)).add(v.getUnitVec3().scale(e.v * OUT));
				lines.add(new Line(from, from.add(on.getUnitVec3().scale(n))));
			}
			return new Shape(new Vec3(x / p.blocks.size(), bounds.maxY + 1, z / p.blocks.size()), bounds, faces, lines);
		}

		/** The direction along an axis, or along one of the other two. */
		private static Direction one(Direction.Axis axis, int next) {
			return Direction.fromAxisAndDirection(Direction.Axis.values()[(axis.ordinal() + next) % 3], Direction.AxisDirection.POSITIVE);
		}
	}

	private static List<Point> points = new ArrayList<>();
	private static Object connection;
	/** Null where nothing can be saved, as in a replay. */
	private static Path file;

	private Waypoints() {}

	static List<Point> all() {
		return points;
	}

	static void tick(Minecraft mc) {
		if (mc.getConnection() == connection) return;
		connection = mc.getConnection();
		points = new ArrayList<>();
		file = connection == null ? null : place(mc);
		if (file != null) load();
	}

	/** In a world's own folder, so they stay with it. For servers beside Nox's settings, shared by all profiles. */
	private static Path place(Minecraft mc) {
		if (mc.getSingleplayerServer() != null) return mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize().resolve("nox-waypoints.json");
		String name = server(mc);
		return name == null ? null : Config.FILE.toAbsolutePath().resolveSibling("waypoints").resolve(name + ".json");
	}

	/** The server's address as a file name, or null if there's none. */
	static String server(Minecraft mc) {
		var server = mc.getCurrentServer();
		return server == null ? null : server.ip.toLowerCase(Locale.ROOT).trim().replaceAll(":25565$", "").replaceAll("[^a-z0-9.-]", "_");
	}

	private static void load() {
		if (!Files.isRegularFile(file)) return;
		try {
			for (JsonElement e : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
				JsonObject o = e.getAsJsonObject();
				Point p = new Point();
				p.name = o.get("name").getAsString();
				p.world = o.get("world").getAsString();
				p.x = o.get("x").getAsInt();
				p.y = o.get("y").getAsInt();
				p.z = o.get("z").getAsInt();
				p.rgb = Integer.parseInt(o.get("colour").getAsString().substring(1), 16);
				p.on = o.get("on").getAsBoolean();
				p.death = o.has("death");
				// The first waypoints had no blocks yet: they get the one below.
				if (!o.has("blocks")) p.blocks.add(new BlockPos(p.x, p.y - 1, p.z));
				else for (JsonElement b : o.getAsJsonArray("blocks")) {
					String[] at = b.getAsString().split(" ");
					p.blocks.add(new BlockPos(Integer.parseInt(at[0]), Integer.parseInt(at[1]), Integer.parseInt(at[2])));
				}
				points.add(p);
			}
		} catch (IOException | RuntimeException e) {
			Nox.LOG.warn("Couldn't read all of {}", file, e);
			// The next change writes the file anew, so the damaged one is kept beside it.
			try {
				Files.copy(file, file.resolveSibling(file.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException again) {
				Nox.LOG.warn("Couldn't keep a copy of {}", file, again);
			}
		}
	}

	static void save() {
		if (file == null) return;
		JsonArray all = new JsonArray();
		for (Point p : points) {
			JsonObject o = new JsonObject();
			o.addProperty("name", p.name);
			o.addProperty("world", p.world);
			o.addProperty("x", p.x);
			o.addProperty("y", p.y);
			o.addProperty("z", p.z);
			o.addProperty("colour", String.format("#%06x", p.rgb));
			o.addProperty("on", p.on);
			if (p.death) o.addProperty("death", true);
			JsonArray blocks = new JsonArray();
			for (BlockPos b : p.blocks) blocks.add(b.getX() + " " + b.getY() + " " + b.getZ());
			o.add("blocks", blocks);
			all.add(o);
		}
		Config.write(file, all);
	}

	/** A new one where the player stands, not yet in the list. */
	static Point here(Minecraft mc) {
		Point p = new Point();
		int n = points.size() + 1;
		while (named("Waypoint " + n)) n++;
		p.name = "Waypoint " + n;
		p.world = world(mc);
		var at = mc.player.blockPosition();
		p.x = at.getX();
		p.y = at.getY();
		p.z = at.getZ();
		p.rgb = COLOURS[points.size() % COLOURS.length];
		return p;
	}

	/** The player just died. */
	public static void died() {
		Minecraft mc = Minecraft.getInstance();
		int keep = Math.round(WAY_DEATHS.get());
		if (!WAYS.on || keep == 0) return;
		Point p = here(mc);
		p.name = "Death " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
		// Out of the world, the marker waits at its lowest block.
		p.y = Math.max(p.y, mc.level.getMinY() + 1);
		p.rgb = 0xFF5C5C;
		p.death = true;
		p.blocks.add(new BlockPos(p.x, p.y - 1, p.z));
		points.add(p);
		List<Point> deaths = points.stream().filter(o -> o.death).toList();
		points.removeAll(deaths.subList(0, Math.max(0, deaths.size() - keep)));
		save();
	}

	private static boolean named(String name) {
		return points.stream().anyMatch(p -> p.name.equals(name));
	}

	static void add(Point p) {
		points.add(p);
		WAYS.on = true;
		save();
	}

	static void remove(Point p) {
		points.remove(p);
		save();
	}

	static void nextColour(Point p) {
		int i = 0;
		while (i < COLOURS.length && COLOURS[i] != p.rgb) i++;
		p.rgb = COLOURS[(i + 1) % COLOURS.length];
		save();
	}

	static String world(Minecraft mc) {
		return mc.level.dimension().identifier().toString();
	}

	/** The line below a name in the list: where it is and how far away. */
	static String about(Minecraft mc, Point p) {
		List<String> out = new ArrayList<>();
		boolean same = p.world.equals(world(mc));
		if (!same) out.add(worldName(p.world));
		// Servers can hide coordinates. That counts here too.
		if (!mc.showOnlyReducedInfo()) out.add("X " + p.x + "  Y " + p.y + "  Z " + p.z);
		if (same) out.add(far(p.shape().middle.distanceTo(mc.player.position())));
		return String.join("  ·  ", out);
	}

	private static String worldName(String id) {
		String s = id.substring(id.indexOf(':') + 1).replaceFirst("^the_", "").replace('_', ' ');
		return s.isEmpty() ? id : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
	}

	static String far(double blocks) {
		return blocks < 10000 ? Math.round(blocks) + " m" : Math.round(blocks / 1000) + " km";
	}

	static boolean any() {
		return WAYS.on && !points.isEmpty() || Minecraft.getInstance().screen instanceof NewWaypoint;
	}

	/** Draws the blocks of every waypoint in the world, and of a new one while it's being made. Walls hide them. */
	public static void blocks(Frustum view) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) return;
		String world = world(mc);
		if (WAYS.on) for (Point p : points) if (p.on && p.world.equals(world)) blocks(mc, view, p);
		if (mc.screen instanceof NewWaypoint making) blocks(mc, view, making.point);
	}

	private static void blocks(Minecraft mc, Frustum view, Point p) {
		Shape s = p.shape();
		float line = WAY_LINE.get() / 100, fill = WAY_FILL.get() / 100;
		if (s.bounds == null || !view.isVisible(s.bounds)) return;
		if (fill > 0) {
			var style = GizmoStyle.fill(Draw.alpha(0xFF000000 | p.rgb, fill));
			for (Face f : s.faces) Gizmos.rect(f.from, f.to, f.side, style);
		}
		float thick = 2 * Math.max(1, mc.getWindow().getHeight() / 720f);
		if (line > 0) for (Line l : s.lines) Gizmos.line(l.from, l.to, Draw.alpha(0xFF000000 | p.rgb, line), thick);
	}

	private record Seen(Point p, int x, int y, double far) {}

	/** The markers, where the places are on screen. */
	static void draw(Draw d) {
		Minecraft mc = Minecraft.getInstance();
		if (!any() || mc.level == null || mc.player == null) return;
		var camera = mc.gameRenderer.getMainCamera();
		float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		double pixels = d.height / 2.0 / Math.tan(Math.toRadians(((GameRendererAccessor) mc.gameRenderer).nox$fov(camera, part, true)) / 2);
		var ahead = new Vec3(camera.forwardVector());
		var up = new Vec3(camera.upVector());
		var left = new Vec3(camera.leftVector());
		String world = world(mc);
		List<Seen> seen = new ArrayList<>();
		List<Point> all = new ArrayList<>(WAYS.on ? points : List.of());
		if (mc.screen instanceof NewWaypoint making) all.add(making.point);
		for (Point p : all) {
			if (!p.on || !p.world.equals(world)) continue;
			Vec3 to = p.shape().middle.subtract(camera.position());
			double depth = to.dot(ahead);
			if (depth < 0.1) continue;
			double x = d.width / 2.0 - to.dot(left) / depth * pixels, y = d.height / 2.0 - to.dot(up) / depth * pixels;
			if (x > -d.width && x < d.width * 2 && y > -d.height && y < d.height * 2) seen.add(new Seen(p, (int) Math.round(x), (int) Math.round(y), to.length()));
		}
		// The one closest to the crosshair is the one being looked at.
		Seen aimed = seen.stream().filter(s -> off(d, s) < d.px(60)).min(Comparator.comparingDouble(s -> off(d, s))).orElse(null);
		seen.sort(Comparator.comparingDouble(s -> s == aimed ? 0 : -s.far));
		if (aimed != null) {
			seen.remove(aimed);
			seen.add(aimed);
		}
		d.hud(true);
		for (Seen s : seen) marker(d, s, s == aimed);
		d.hud(false);
	}

	private static double off(Draw d, Seen s) {
		return Math.hypot(s.x - d.width / 2.0, s.y - d.height / 2.0);
	}

	private static void marker(Draw d, Seen s, boolean aimed) {
		float size = WAY_SIZE.get() / 100;
		// Standing in it, it would only be in the way.
		d.fade = (float) Math.clamp((s.far - 2) / 3, 0, 1) * WAY_ALPHA.get() / 100;
		int dot = Math.max(4, d.px(9 * size)), edge = Math.max(1, d.px(2 * size)), x = s.x - dot / 2, y = s.y - dot / 2;
		d.round(x - edge, y - edge, dot + edge * 2, dot + edge * 2, d.px(20), 0x8007070A);
		d.round(x, y, dot, dot, d.px(20), 0xFF000000 | s.p.rgb);
		if (aimed || WAY_NAME.is("Always")) {
			var type = size < 0.8 ? Draw.Type.SMALL : size < 1.4 ? Draw.Type.TEXT : Draw.Type.MID;
			String far = WAY_FAR.is("Show") ? far(s.far) : "";
			int name = d.textWidth(s.p.name, type), gap = far.isEmpty() ? 0 : d.px(6), w = name + gap + (far.isEmpty() ? 0 : d.textWidth(far, type));
			int h = d.px(type == Draw.Type.MID ? 30 : 22), left = s.x - w / 2;
			// On the side away from the crosshair, so it's never on top of it.
			int top = s.y < d.height / 2 ? y - edge - d.px(5) - h : y + dot + edge + d.px(5);
			WAYS.back.draw(d, left - d.px(8), top, w + d.px(16), h);
			int baseline = top + h / 2 + d.px(type == Draw.Type.MID ? 7 : type == Draw.Type.TEXT ? 5 : 4);
			d.label(s.p.name, left, baseline, Draw.TEXT, type);
			if (!far.isEmpty()) d.label(far, left + name + gap, baseline, Draw.SOFT, type);
		}
		d.fade = 1;
	}
}
