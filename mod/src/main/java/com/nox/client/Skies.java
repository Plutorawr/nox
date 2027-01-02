package com.nox.client;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Util;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.nox.client.Modules.*;

/** Skies from resource packs made for OptiFine or MCPatcher. Each is a stack of pictures around the world that come and go with the time of day. */
public final class Skies {
	private static final Pattern FILE = Pattern.compile("(?:optifine|mcpatcher)/sky/world(-?\\d+)/sky(\\d+)\\.properties");
	/** How far the sun has turned, in radians. */
	public static float angle;
	/** The layers of each world: 0 is the normal one, 1 the End. */
	private static final Map<Integer, List<Layer>> worlds = new HashMap<>();
	private static List<PackResources> known = List.of();
	private static boolean shown;
	private static final Map<String, RenderPipeline> pipelines = new HashMap<>();

	private Skies() {}

	/** How a layer is mixed with what's behind it, and which part of its strength goes into colour and opacity. */
	private enum Blend {
		ADD(SourceFactor.SRC_ALPHA, DestFactor.ONE, false, true),
		SUBTRACT(SourceFactor.ONE_MINUS_DST_COLOR, DestFactor.ZERO, true, false),
		MULTIPLY(SourceFactor.DST_COLOR, DestFactor.ONE_MINUS_SRC_ALPHA, true, true),
		DODGE(SourceFactor.ONE, DestFactor.ONE, true, false),
		BURN(SourceFactor.ZERO, DestFactor.ONE_MINUS_SRC_COLOR, true, false),
		SCREEN(SourceFactor.ONE, DestFactor.ONE_MINUS_SRC_COLOR, true, false),
		OVERLAY(SourceFactor.DST_COLOR, DestFactor.SRC_COLOR, true, false),
		REPLACE(SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA, false, true);

		final SourceFactor from;
		final DestFactor to;
		final boolean colour, opacity;

		Blend(SourceFactor from, DestFactor to, boolean colour, boolean opacity) {
			this.from = from;
			this.to = to;
			this.colour = colour;
			this.opacity = opacity;
		}

		static Blend named(String s) {
			s = s.trim().toUpperCase(Locale.ROOT);
			if (s.equals("ALPHA")) return REPLACE;
			for (Blend b : values()) if (b.name().equals(s)) return b;
			return ADD;
		}

		RenderPipeline pipeline() {
			return pipelines.computeIfAbsent(name(), k -> RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
				.withLocation(Nox.id("pipeline/sky_" + k.toLowerCase(Locale.ROOT)))
				.withVertexShader("core/position_tex_color").withFragmentShader("core/position_tex_color").withSampler("Sampler0")
				.withBlend(new BlendFunction(from, to, SourceFactor.ZERO, DestFactor.ONE))
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false).withCull(false)
				.withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS).build());
		}
	}

	private static final class Layer {
		Identifier picture;
		Blend blend;
		boolean turns;
		float speed;
		Vector3f axis;
		/** In ticks from the first one on: fully there, starting to go, gone. Negative `start` means always. */
		int start = -1, full, going, gone;
		List<String> weather, biomes;
		List<int[]> heights = List.of();
		List<Integer> days = List.of();
		int loop;
		/** How much its biomes and heights fit where the camera is; changes slowly. */
		float here = -1;

		private CompletableFuture<NativeImage> loading;
		private DynamicTexture texture;
		private GpuBuffer box;

		float at(long time) {
			if (start < 0) return 1;
			int t = (int) Math.floorMod(time - start, 24000L);
			if (!days.isEmpty() && !days.contains((int) Math.floorMod(Math.floorDiv(time - start, 24000L), (long) loop))) return 0;
			return t < full ? (float) t / full : t < going ? 1 : t < gone ? 1 - (float) (t - going) / (gone - going) : 0;
		}

		/** Big pictures take a moment, so they're read beside the game. False until it's there. */
		boolean ready(Minecraft mc) {
			if (texture != null) return true;
			if (loading == null) {
				Resource r = mc.getResourceManager().getResource(picture).orElse(null);
				if (r == null) return false;
				loading = CompletableFuture.supplyAsync(() -> {
					try (var in = r.open()) {
						return NativeImage.read(in);
					} catch (IOException e) {
						Nox.LOG.warn("Couldn't read {}", picture, e);
						return null;
					}
				}, Util.backgroundExecutor());
			}
			NativeImage image = loading.getNow(null);
			if (image == null) return false;
			texture = new DynamicTexture(() -> "Nox " + picture, image);
			box = box(image.getWidth(), image.getHeight());
			// It's on the graphics card now; several of these would fill a lot of memory.
			image.close();
			return true;
		}

		void free() {
			if (texture != null) {
				texture.close();
				box.close();
			} else if (loading != null) loading.thenAccept(i -> {
				if (i != null) i.close();
			});
			texture = null;
			loading = null;
		}
	}

	// ---- reading ----

	static void tick(Minecraft mc) {
		if (!SKIES.on) {
			free();
			return;
		}
		// Changed or reloaded packs are new objects; Minecraft's own and the mods' can stay the same.
		List<PackResources> now = mc.getResourceManager().listPacks().toList();
		if (now.equals(known)) return;
		free();
		known = now;
		read(mc);
	}

	private static void free() {
		worlds.values().forEach(l -> l.forEach(Layer::free));
		worlds.clear();
		known = List.of();
		shown = false;
	}

	private static void read(Minecraft mc) {
		// Two packs' skies on top of each other make no sense: the highest pack with one wins.
		List<String> order = mc.getResourceManager().listPacks().map(PackResources::packId).toList();
		Map<Integer, Integer> best = new HashMap<>();
		Map<Integer, Map<Integer, Layer>> found = new HashMap<>();
		for (String folder : List.of("mcpatcher/sky", "optifine/sky")) {
			mc.getResourceManager().listResources(folder, id -> id.getPath().endsWith(".properties")).forEach((id, file) -> {
				Matcher m = FILE.matcher(id.getPath());
				if (!m.matches()) return;
				int world = Integer.parseInt(m.group(1)), rank = order.lastIndexOf(file.sourcePackId());
				if (rank < best.getOrDefault(world, -1)) return;
				if (rank > best.getOrDefault(world, -1)) found.put(world, new HashMap<>());
				best.put(world, rank);
				Properties p = new Properties();
				try (var in = file.openAsReader()) {
					p.load(in);
					Layer l = layer(id, p, "sky" + m.group(2) + ".png");
					if (mc.getResourceManager().getResource(l.picture).isPresent()) found.get(world).put(Integer.parseInt(m.group(2)), l);
				} catch (IOException | RuntimeException e) {
					Nox.LOG.warn("Couldn't use {}: {}", id, e.toString());
				}
			});
		}
		found.forEach((world, layers) -> {
			if (!layers.isEmpty()) worlds.put(world, layers.entrySet().stream().sorted(Comparator.comparingInt(Map.Entry::getKey)).map(Map.Entry::getValue).toList());
		});
	}

	private static Layer layer(Identifier file, Properties p, String standard) {
		Layer l = new Layer();
		String source = p.getProperty("source", "./" + standard).trim().replace('\\', '/'), folder = file.getPath().substring(0, file.getPath().lastIndexOf('/') + 1), space = file.getNamespace();
		if (!source.endsWith(".png")) source += ".png";
		if (source.startsWith("~/")) source = "optifine/" + source.substring(2);
		else if (source.startsWith("./")) source = folder + source.substring(2);
		else if (source.startsWith("assets/")) {
			String[] parts = source.split("/", 3);
			space = parts[1];
			source = parts[2];
		} else if (source.contains(":")) {
			space = source.substring(0, source.indexOf(':'));
			source = source.substring(source.indexOf(':') + 1);
		} else if (!source.contains("/")) source = folder + source;
		l.picture = Identifier.fromNamespaceAndPath(space, source);
		l.blend = Blend.named(p.getProperty("blend", "add"));
		l.turns = !p.getProperty("rotate", "true").trim().equalsIgnoreCase("false");
		l.speed = Float.parseFloat(p.getProperty("speed", "1").trim());
		String[] a = p.getProperty("axis", "0 0 1").trim().split("\\s+");
		// In these files the axes are south, up and west.
		l.axis = new Vector3f(Float.parseFloat(a[2]), Float.parseFloat(a[1]), -Float.parseFloat(a[0]));
		if (l.axis.lengthSquared() < 1e-6f) l.axis.set(1, 0, 0);
		l.axis.normalize();
		l.weather = words(p, "weather", "clear");
		l.biomes = words(p, "biomes", "");
		for (String s : words(p, "heights", "")) {
			Matcher m = Pattern.compile("\\(?(-?\\d+)\\)?(?:-\\(?(-?\\d+)\\)?)?").matcher(s);
			if (!m.matches()) continue;
			if (l.heights.isEmpty()) l.heights = new ArrayList<>();
			int low = Integer.parseInt(m.group(1));
			l.heights.add(new int[] { low, m.group(2) == null ? low : Integer.parseInt(m.group(2)) });
		}
		l.loop = Math.max(1, Integer.parseInt(p.getProperty("daysLoop", "8").trim()));
		for (String s : words(p, "days", "")) {
			String[] d = s.split("-");
			if (l.days.isEmpty()) l.days = new ArrayList<>();
			for (int i = Integer.parseInt(d[0]); i <= Integer.parseInt(d[d.length - 1]); i++) l.days.add(i);
		}
		if (p.containsKey("startFadeIn") && p.containsKey("endFadeIn") && p.containsKey("endFadeOut")) {
			l.start = time(p, "startFadeIn");
			l.full = Math.floorMod(time(p, "endFadeIn") - l.start, 24000);
			l.gone = Math.floorMod(time(p, "endFadeOut") - l.start, 24000);
			l.going = Math.max(l.full, p.containsKey("startFadeOut") ? Math.floorMod(time(p, "startFadeOut") - l.start, 24000) : l.gone - l.full);
		}
		return l;
	}

	private static List<String> words(Properties p, String key, String standard) {
		String s = p.getProperty(key, standard).trim();
		return s.isEmpty() ? List.of() : List.of(s.toLowerCase(Locale.ROOT).split("[\\s,]+"));
	}

	/** From "18:30" to Minecraft's time, whose day starts at 6. */
	private static int time(Properties p, String key) {
		String[] t = p.getProperty(key).trim().split(":");
		return Math.floorMod(Integer.parseInt(t[0].trim()) * 1000 + Integer.parseInt(t[1].trim()) * 1000 / 60 - 6000, 24000);
	}

	// ---- drawing ----

	/** True while a pack's sky is visible. */
	public static boolean shown() {
		return shown;
	}

	public static void draw(int world) {
		shown = false;
		Minecraft mc = Minecraft.getInstance();
		List<Layer> layers = worlds.get(world);
		if (!SKIES.on || World.shaders || layers == null || mc.level == null) return;
		float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false), rain = mc.level.getRainLevel(part), thunder = mc.level.getThunderLevel(part);
		long time = mc.level.getDayTime();
		for (Layer l : layers) {
			float seen = l.at(time), fits = 0;
			if (l.weather.contains("clear")) fits += 1 - rain;
			if (l.weather.contains("rain")) fits += rain - thunder;
			if (l.weather.contains("thunder")) fits += thunder;
			seen *= Math.clamp(fits, 0, 1) * place(mc, l) * SKIES_ALPHA.get() / 100;
			if (seen < 0.004f || !l.ready(mc)) continue;
			shown = true;
			draw(mc, l, seen, time);
		}
	}

	private static float place(Minecraft mc, Layer l) {
		if (l.biomes.isEmpty() && l.heights.isEmpty()) return 1;
		var at = mc.gameRenderer.getMainCamera().blockPosition();
		boolean fits = l.heights.isEmpty() || l.heights.stream().anyMatch(h -> at.getY() >= h[0] && at.getY() <= h[1]);
		if (fits && !l.biomes.isEmpty()) {
			String biome = mc.level.getBiome(at).unwrapKey().map(k -> k.identifier().getPath()).orElse("");
			boolean not = l.biomes.getFirst().startsWith("!");
			fits = not != l.biomes.stream().anyMatch(b -> b.replaceFirst("^!", "").replaceFirst("^minecraft:", "").equals(biome));
		}
		l.here = l.here < 0 ? fits ? 1 : 0 : Math.clamp(l.here + (fits ? 1 : -1) * mc.getDeltaTracker().getRealtimeDeltaTicks() / 20, 0, 1);
		return l.here;
	}

	private static void draw(Minecraft mc, Layer l, float seen, long time) {
		// The pictures are made for a sky that's turned like the sun's path.
		Matrix4f turn = new Matrix4f(RenderSystem.getModelViewMatrix()).rotateY((float) -Math.PI / 2);
		if (l.turns) {
			// At other speeds than the sun's it goes on from where the last day ended.
			double rest = l.speed % 1, before = rest == 0 ? 0 : Math.floorDiv(time + 18000, 24000L) * rest % 1;
			turn.rotate((float) (angle * l.speed + before * Math.PI * 2), l.axis);
		}
		float c = l.blend.colour ? seen : 1;
		var values = RenderSystem.getDynamicUniforms().writeTransform(turn, new Vector4f(c, c, c, l.blend.opacity ? seen : 1), new Vector3f(), new Matrix4f());
		var indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		GpuBuffer index = indices.getBuffer(36);
		var main = mc.getMainRenderTarget();
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Nox sky", main.getColorTextureView(), OptionalInt.empty(), main.getDepthTextureView(), OptionalDouble.empty())) {
			pass.setPipeline(l.blend.pipeline());
			RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("DynamicTransforms", values);
			pass.bindTexture("Sampler0", l.texture.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			pass.setVertexBuffer(0, l.box);
			pass.setIndexBuffer(index, indices.type());
			pass.drawIndexed(0, 0, 36, 1);
		}
	}

	/** Each side of the box: its left top corner, then the ways to the right and down. In the picture there are three above three. */
	private static final int[][] SIDES = {
		{ -1, -1, 1, 0, 0, -1, 1, 0, 0 }, { 1, 1, 1, 0, 0, -1, -1, 0, 0 }, { 1, 1, -1, 0, 0, 1, 0, -1, 0 },
		{ 1, 1, 1, -1, 0, 0, 0, -1, 0 }, { -1, 1, 1, 0, 0, -1, 0, -1, 0 }, { -1, 1, -1, 1, 0, 0, 0, -1, 0 },
	};

	private static GpuBuffer box(int w, int h) {
		// Half a pixel in, or a thin line of the neighbour would show at the edges.
		float ix = 0.5f / w, iy = 0.5f / h, far = 100;
		try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize() * 24)) {
			BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
			for (int i = 0; i < 6; i++) {
				int[] s = SIDES[i];
				float u0 = i % 3 / 3f + ix, u1 = (i % 3 + 1) / 3f - ix, v0 = i / 3 / 2f + iy, v1 = (i / 3 + 1) / 2f - iy;
				for (int k = 0; k < 4; k++) {
					int right = k > 1 ? 2 : 0, down = k == 1 || k == 2 ? 2 : 0;
					b.addVertex((s[0] + s[3] * right + s[6] * down) * far, (s[1] + s[4] * right + s[7] * down) * far, (s[2] + s[5] * right + s[8] * down) * far)
						.setUv(right > 0 ? u1 : u0, down > 0 ? v1 : v0).setColor(-1);
				}
			}
			try (var mesh = b.buildOrThrow()) {
				return RenderSystem.getDevice().createBuffer(() -> "Nox sky", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
			}
		}
	}
}
