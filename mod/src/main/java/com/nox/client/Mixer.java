package com.nox.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.util.Util;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * Takes single textures from any installed resource pack. What was chosen is copied into a pack of Nox's own, which
 * goes on top of the others; those are never changed.
 */
final class Mixer {
	private static final PackType ASSETS = PackType.CLIENT_RESOURCES;
	private static final String NOTES = "nox.json", VANILLA = "vanilla";

	enum Kind {
		ITEMS("Items"), BLOCKS("Blocks"), ARMOUR("Armour"), INTERFACE("Interface"), ENTITIES("Entities"), EFFECTS("Sky and effects");

		final String label;

		Kind(String label) {
			this.label = label;
		}
	}

	/** An installed pack, or Minecraft itself. `has` are its pictures and what belongs to them. */
	record Source(String id, String name, PackResources files, Set<Identifier> has) {
		boolean contains(Identifier file) {
			return has.contains(file) || files.getResource(ASSETS, file) != null;
		}
	}

	/** Pictures that belong together, such as a bow's while it's drawn. The one that stands for all is first. */
	record Group(Kind kind, String key, String base, String name, List<Identifier> files) {
		Identifier from(Source s) {
			for (Identifier f : files) if (f.getPath().endsWith(".png") && s.has.contains(f)) return f;
			return null;
		}
	}

	/** `active` are the packs that are switched on, the highest first. */
	record Library(List<Source> sources, List<Source> active, Source vanilla, List<Group> groups) {
		Source source(String id) {
			if (id == null) return null;
			if (id.equals(VANILLA)) return vanilla;
			for (Source s : sources) if (s.id.equals(id)) return s;
			return null;
		}

		/** Who has something for a group; Minecraft is last. */
		List<Source> of(Group g) {
			List<Source> out = new ArrayList<>();
			for (Source s : sources) if (g.from(s) != null) out.add(s);
			if (g.from(vanilla) != null) out.add(vanilla);
			return out;
		}

		/** Where it comes from without a choice. */
		Source usual(Group g) {
			for (Source s : active) if (g.from(s) != null) return s;
			return vanilla;
		}

		Source now(Group g) {
			Source s = source(chosen.get(g.key));
			return s != null && g.from(s) != null ? s : usual(g);
		}

		void close() {
			sources.forEach(s -> s.files.close());
		}
	}

	/** From a group's key to a pack's id. */
	private static final Map<String, String> chosen = new TreeMap<>(), applied = new TreeMap<>();
	private static CompletableFuture<Library> loading;
	private static CompletableFuture<?> busy;
	private static Path folder;

	private Mixer() {}

	// ---- choices ----

	static String choice(Group g) {
		return chosen.get(g.key);
	}

	/** Without a source the order of the packs decides again. */
	static void choose(Group g, Source s) {
		if (s == null) chosen.remove(g.key);
		else chosen.put(g.key, s.id);
	}

	static void reset() {
		chosen.clear();
	}

	static boolean any() {
		return !chosen.isEmpty();
	}

	static boolean changed() {
		return !chosen.equals(applied);
	}

	static boolean busy() {
		return busy != null;
	}

	// ---- reading the packs ----

	/** Null while the packs are still being read, which happens beside the game. */
	static Library library(Minecraft mc) {
		if (loading == null) {
			if (busy != null) return null;
			var repo = mc.getResourcePackRepository();
			repo.reload();
			Path home = home(mc);
			if (!home.equals(folder)) {
				folder = home;
				applied.clear();
				applied.putAll(notes(home).choices);
				chosen.clear();
				chosen.putAll(applied);
			}
			List<String> on = new ArrayList<>(repo.getSelectedIds());
			List<Source> sources = new ArrayList<>();
			for (var p : repo.getAvailablePacks()) {
				if (!p.getId().startsWith("file/") && !p.getId().equals("programmer_art") || p.getId().equals(id(home))) continue;
				try {
					String name = p.getTitle().getString().replaceAll("\u00a7.", "").replaceFirst("(?i)\\.zip$", "").trim();
					sources.add(new Source(p.getId(), name.isEmpty() ? p.getId() : name, p.open(), new HashSet<>()));
				} catch (RuntimeException e) {
					Nox.LOG.warn("Couldn't open {}", p.getId(), e);
				}
			}
			sources.sort(Comparator.<Source>comparingInt(s -> -on.indexOf(s.id)).thenComparing(s -> s.name.toLowerCase(Locale.ROOT)));
			Source vanilla = new Source(VANILLA, "Minecraft", mc.getVanillaPackResources(), new HashSet<>());
			loading = CompletableFuture.supplyAsync(() -> read(sources, sources.stream().filter(s -> on.contains(s.id)).toList(), vanilla), Util.ioPool());
		}
		try {
			return loading.getNow(null);
		} catch (RuntimeException e) {
			Nox.LOG.warn("Couldn't read the resource packs", e);
			loading = CompletableFuture.completedFuture(new Library(List.of(), List.of(), new Source(VANILLA, "Minecraft", mc.getVanillaPackResources(), Set.of()), List.of()));
			return loading.join();
		}
	}

	private static Library read(List<Source> sources, List<Source> active, Source vanilla) {
		list(vanilla, "textures");
		for (Source s : sources) {
			try {
				for (String where : List.of("textures", "optifine/sky", "mcpatcher/sky", "items", "models", "blockstates", "equipment")) list(s, where);
			} catch (RuntimeException e) {
				Nox.LOG.warn("Couldn't read {}", s.id, e);
			}
		}
		Map<String, Group> groups = new HashMap<>();
		Set<Identifier> seen = new HashSet<>();
		// Minecraft's own old pictures can be chosen too, but only for what the player's packs change.
		for (Source s : sources) if (s.id.startsWith("file/")) for (Identifier f : s.has) {
			// Names Minecraft doesn't know are for other versions, or extras that come along with what uses them.
			if (seen.add(f) && (vanilla.has.contains(f) && f.getPath().endsWith(".png") || sky(f))) sort(groups, f);
		}
		// What Minecraft has beside them, such as the other pictures of a bow.
		for (Identifier f : Set.copyOf(vanilla.has)) if (!seen.contains(f) && f.getPath().endsWith(".png")) {
			Group g = group(f);
			if (g != null && groups.containsKey(g.key)) sort(groups, f);
		}
		groups.values().forEach(g -> g.files.sort(Comparator.<Identifier>comparingInt(f -> rank(g, f)).thenComparing(Identifier::getPath)));
		// "Burn" is in every furnace: then the folder says which one.
		Map<String, Integer> names = new HashMap<>();
		for (Group g : groups.values()) names.merge(g.kind + g.name, 1, Integer::sum);
		List<Group> all = new ArrayList<>();
		for (Group g : groups.values()) {
			String[] p = g.files.getFirst().getPath().split("/");
			boolean twice = names.get(g.kind + g.name) > 1 && p.length > 3;
			all.add(twice ? new Group(g.kind, g.key, g.base, words(p[p.length - 2] + "_" + g.name.toLowerCase(Locale.ROOT)), g.files) : g);
		}
		all.sort(Comparator.comparing(Group::kind).thenComparing(g -> !g.base.equals("sky")).thenComparing(g -> g.name.toLowerCase(Locale.ROOT)).thenComparing(Group::key));
		return new Library(sources, active, vanilla, all);
	}

	private static void list(Source s, String where) {
		for (String space : s.id.equals(VANILLA) ? Set.of("minecraft") : s.files.getNamespaces(ASSETS)) s.files.listResources(ASSETS, space, where, (id, data) -> s.has.add(id));
	}

	private static void sort(Map<String, Group> groups, Identifier f) {
		Group g = group(f);
		if (g != null) groups.computeIfAbsent(g.key, k -> g).files.add(f);
	}

	private static boolean sky(Identifier f) {
		return f.getPath().startsWith("optifine/sky/") || f.getPath().startsWith("mcpatcher/sky/");
	}

	private static int rank(Group g, Identifier f) {
		String n = file(f);
		if (n.equals(g.base)) return 0;
		return n.endsWith("_standby") || n.endsWith("_front") || n.endsWith("_full") ? 1 : n.endsWith("_side") ? 2 : n.endsWith("_top") ? 3 : 4;
	}

	/** A file's name without its folders and ending. */
	private static String file(Identifier f) {
		String n = f.getPath().substring(f.getPath().lastIndexOf('/') + 1);
		return n.contains(".") ? n.substring(0, n.indexOf('.')) : n;
	}

	private static Group group(Identifier f) {
		if (sky(f)) return group(Kind.EFFECTS, "sky", "sky", "Sky");
		if (!f.getNamespace().equals("minecraft")) return null;
		String[] p = f.getPath().split("/");
		if (p.length < 3) return null;
		String n = file(f);
		switch (p[1]) {
			case "item" -> {
				String base = base(BuiltInRegistries.ITEM, n);
				return group(Kind.ITEMS, base, base, translated("item", base));
			}
			case "block" -> {
				String base = base(BuiltInRegistries.BLOCK, n);
				return group(Kind.BLOCKS, base, base, translated("block", base));
			}
			case "entity" -> {
				if (p[2].startsWith("shield")) return group(Kind.ITEMS, "shield", "shield", translated("item", "shield"));
				if (p[2].equals("equipment") && p.length > 4) {
					boolean worn = p[3].startsWith("humanoid") || p[3].equals("wings");
					// Leather's second layer belongs to the first.
					String base = n.replaceFirst("_overlay$", "");
					return worn ? group(Kind.ARMOUR, base, base, words(base)) : group(Kind.ENTITIES, p[3] + "/" + base, base, words(p[3] + "_" + base));
				}
				if (p.length == 3 || p[2].equals("projectiles")) return group(Kind.ENTITIES, plain(n), plain(n), words(plain(n)));
				return group(Kind.ENTITIES, p[2] + "/", p[2], words(p[2]));
			}
			case "gui", "font" -> {
				if (p[1].equals("font")) return group(Kind.INTERFACE, "font/", "ascii", "Letters");
				if (f.getPath().contains("/hud/heart/")) return group(Kind.INTERFACE, "hearts/", "full", "Hearts");
				String folder = f.getPath().substring("textures/gui/".length(), f.getPath().lastIndexOf('/') + 1).replaceFirst("^sprites/", "");
				return group(Kind.INTERFACE, folder + plain(n), plain(n), words(plain(n)));
			}
			case "particle", "misc", "environment", "colormap", "mob_effect", "painting", "map" -> {
				return group(Kind.EFFECTS, p[1] + "/" + plain(n), plain(n), words(plain(n)));
			}
			default -> {
				return null;
			}
		}
	}

	private static Group group(Kind kind, String key, String base, String name) {
		return new Group(kind, kind.name().toLowerCase(Locale.ROOT) + ":" + key, base, name, new ArrayList<>());
	}

	/** The item or block a picture is for: "bow_pulling_0" isn't one, "bow" is. */
	private static String base(Registry<?> known, String n) {
		for (String s = n; ; s = s.substring(0, s.lastIndexOf('_'))) {
			if (known.containsKey(Identifier.withDefaultNamespace(s))) return s;
			if (s.indexOf('_') < 1) return plain(n);
		}
	}

	/** Without what only tells apart the states of one thing. */
	private static String plain(String n) {
		for (String s = n; ; n = s) {
			s = n.replaceFirst("_?(?:_(?:highlighted|disabled|hovered|hover|selected|selection|empty|half|full|background|progress|blinking|hunger|pressed|focused|offhand_left|offhand_right)|(?<=[a-z_])\\d+)$", "");
			if (s.isEmpty() || s.equals(n)) return n;
		}
	}

	private static String translated(String kind, String base) {
		String key = kind + ".minecraft." + base;
		return I18n.exists(key) ? I18n.get(key) : words(base);
	}

	private static String words(String n) {
		String s = n.replace('_', ' ').replace('/', ' ').trim();
		return s.isEmpty() ? n : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
	}

	// ---- small pictures for the menu ----

	static final class Thumb {
		private CompletableFuture<NativeImage> loading;
		/** Null until it's there. */
		Identifier picture;
		int w, h;
	}

	private static final Map<String, Thumb> thumbs = new HashMap<>();
	private static int made;

	static Thumb thumb(Minecraft mc, Source s, Identifier file) {
		Thumb t = thumbs.computeIfAbsent(s.id + "|" + file, k -> {
			Thumb fresh = new Thumb();
			fresh.loading = CompletableFuture.supplyAsync(() -> small(s, file), Util.backgroundExecutor());
			return fresh;
		});
		NativeImage image = t.loading == null ? null : t.loading.getNow(null);
		if (image != null) {
			t.loading = null;
			t.w = image.getWidth();
			t.h = image.getHeight();
			t.picture = Nox.id("thumb/" + made++);
			mc.getTextureManager().register(t.picture, new DynamicTexture(() -> "Nox " + file, image));
		}
		return t;
	}

	/** Worn armour from the front, put together from its flat picture: head, body and arms. */
	private static NativeImage worn(NativeImage from, int s) {
		NativeImage to = new NativeImage(16 * s, 20 * s, true);
		int[][] parts = { { 8, 8, 8, 8, 4, 0 }, { 20, 20, 8, 12, 4, 8 }, { 44, 20, 4, 12, 0, 8 }, { 44, 20, 4, 12, 12, 8 } };
		for (int i = 0; i < parts.length; i++) {
			int[] p = parts[i];
			for (int y = 0; y < p[3] * s; y++) for (int x = 0; x < p[2] * s; x++) {
				// The other arm is the same one mirrored.
				to.setPixel((i == 3 ? p[4] * s + p[2] * s - 1 - x : p[4] * s + x), p[5] * s + y, from.getPixel(p[0] * s + x, p[1] * s + y));
			}
		}
		return to;
	}

	/** At most 64 pixels wide and high, and only the first picture of an animation. */
	private static NativeImage small(Source s, Identifier file) {
		var open = s.files.getResource(ASSETS, file);
		if (open == null) return null;
		try (var in = open.get(); NativeImage from = NativeImage.read(in)) {
			int w = from.getWidth(), h = from.getHeight();
			if (file.getPath().contains("/equipment/humanoid/") && w == h * 2 && w % 64 == 0) return worn(from, w / 64);
			if (h > w && h % w == 0 && s.files.getResource(ASSETS, file.withSuffix(".mcmeta")) != null) h = w;
			double by = Math.max(1, Math.max(w, h) / 64.0);
			NativeImage to = new NativeImage(Math.max(1, (int) (w / by)), Math.max(1, (int) (h / by)), false);
			for (int y = 0; y < to.getHeight(); y++) for (int x = 0; x < to.getWidth(); x++) {
				int x1 = Math.min(w, Math.max((int) (x * by) + 1, (int) ((x + 1) * by))), y1 = Math.min(h, Math.max((int) (y * by) + 1, (int) ((y + 1) * by)));
				long a = 0, r = 0, g = 0, b = 0, n = 0;
				for (int py = (int) (y * by); py < y1; py++) for (int px = (int) (x * by); px < x1; px++) {
					int c = from.getPixel(px, py), v = c >>> 24;
					a += v;
					r += (long) v * (c >> 16 & 255);
					g += (long) v * (c >> 8 & 255);
					b += (long) v * (c & 255);
					n++;
				}
				to.setPixel(x, y, a == 0 || n == 0 ? 0 : (int) (a / n) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a));
			}
			return to;
		} catch (IOException | RuntimeException e) {
			// Also when the menu is closed meanwhile.
			return null;
		}
	}

	static boolean open() {
		return loading != null;
	}

	/** Gives back the memory and lets go of the packs' files. */
	static void free(Minecraft mc) {
		for (Thumb t : thumbs.values()) {
			if (t.picture != null) mc.getTextureManager().release(t.picture);
			else if (t.loading != null) t.loading.thenAccept(i -> {
				if (i != null) i.close();
			});
		}
		thumbs.clear();
		var old = loading;
		loading = null;
		if (old == null) return;
		if (busy != null) busy.whenComplete((x, e) -> old.thenAccept(Library::close));
		else old.thenAccept(Library::close);
	}

	// ---- Nox's own pack ----

	private record Notes(Map<String, String> choices, Set<String> files) {}

	/** Its folder. One with the same name that isn't from Nox is left alone. */
	private static Path home(Minecraft mc) {
		for (int i = 1; ; i++) {
			Path p = mc.getResourcePackDirectory().resolve(i == 1 ? "Nox mix" : "Nox mix " + i).toAbsolutePath().normalize();
			if (!Files.exists(p) || Files.exists(p.resolve(NOTES))) return p;
		}
	}

	private static String id(Path home) {
		return "file/" + home.getFileName();
	}

	private static Notes notes(Path home) {
		Notes out = new Notes(new TreeMap<>(), new LinkedHashSet<>());
		if (!Files.exists(home.resolve(NOTES))) return out;
		try {
			JsonObject o = JsonParser.parseString(Files.readString(home.resolve(NOTES))).getAsJsonObject();
			o.getAsJsonObject("choices").entrySet().forEach(e -> out.choices.put(e.getKey(), e.getValue().getAsString()));
			o.getAsJsonArray("files").forEach(f -> out.files.add(f.getAsString()));
		} catch (IOException | RuntimeException e) {
			Nox.LOG.warn("Couldn't read the notes of {}", home, e);
		}
		return out;
	}

	private static void note(Path home, Map<String, String> choices, Collection<String> files) throws IOException {
		JsonObject o = new JsonObject(), c = new JsonObject();
		JsonArray f = new JsonArray();
		choices.forEach(c::addProperty);
		files.forEach(f::add);
		o.add("choices", c);
		o.add("files", f);
		Files.writeString(home.resolve(NOTES), new GsonBuilder().setPrettyPrinting().create().toJson(o));
	}

	static void apply(Minecraft mc) {
		Library l = library(mc);
		if (l == null || busy != null) return;
		Map<String, String> want = new TreeMap<>(chosen);
		// A pack that was deleted can't give anything any more.
		want.values().removeIf(id -> l.source(id) == null);
		Path home = folder;
		busy = CompletableFuture.supplyAsync(() -> {
			try {
				write(l, want, home);
				return true;
			} catch (IOException | RuntimeException e) {
				Nox.LOG.warn("Couldn't write {}", home, e);
				return false;
			}
		}, Util.ioPool()).thenAcceptAsync(done -> {
			busy = null;
			if (!done) return;
			chosen.keySet().retainAll(want.keySet());
			applied.clear();
			applied.putAll(want);
			var repo = mc.getResourcePackRepository();
			repo.reload();
			List<String> on = new ArrayList<>(repo.getSelectedIds()), before = List.copyOf(mc.options.resourcePacks);
			on.remove(id(home));
			if (!want.isEmpty()) on.add(id(home));
			repo.setSelected(on);
			mc.options.updateResourcePacks(repo);
			// The game only reloads by itself if the list is a different one.
			if (before.equals(mc.options.resourcePacks)) mc.reloadResourcePacks();
		}, mc);
	}

	private static void write(Library l, Map<String, String> want, Path home) throws IOException {
		Map<Identifier, Source> out = new LinkedHashMap<>();
		Map<String, Set<Identifier>> extra = new TreeMap<>();
		for (Group g : l.groups) {
			Source s = l.source(want.get(g.key));
			if (s != null) collect(l, g, s, out, extra);
		}
		Set<String> old = notes(home).files, now = new LinkedHashSet<>();
		Map<String, Identifier> paths = new LinkedHashMap<>();
		out.forEach((f, s) -> {
			add(home, paths, f);
			Identifier meta = f.withSuffix(".mcmeta");
			if (f.getPath().endsWith(".png") && s.files.getResource(ASSETS, meta) != null) add(home, paths, meta);
		});
		now.addAll(paths.keySet());
		extra.keySet().forEach(atlas -> now.add("assets/minecraft/atlases/" + atlas + ".json"));
		if (!want.isEmpty()) {
			Files.createDirectories(home);
			// Everything it could leave behind is noted first, in case this is interrupted.
			Set<String> both = new LinkedHashSet<>(old);
			both.addAll(now);
			note(home, want, both);
			var version = SharedConstants.getCurrentVersion().packVersion(ASSETS);
			String format = "[" + version.major() + ", " + version.minor() + "]";
			Files.writeString(home.resolve("pack.mcmeta"), "{\"pack\": {\"description\": \"Your mix from Nox\", \"pack_format\": " + version.major() + ", \"min_format\": " + format + ", \"max_format\": " + format + "}}\n");
			for (var e : paths.entrySet()) {
				Identifier f = e.getValue(), owner = f.getPath().endsWith(".mcmeta") ? f.withPath(f.getPath().substring(0, f.getPath().length() - 7)) : f;
				var open = out.get(owner).files.getResource(ASSETS, f);
				if (open == null) continue;
				Path to = home.resolve(e.getKey());
				Files.createDirectories(to.getParent());
				try (InputStream in = open.get()) {
					Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
				}
			}
			for (var e : extra.entrySet()) {
				JsonArray list = new JsonArray();
				for (Identifier t : e.getValue()) {
					JsonObject one = new JsonObject();
					one.addProperty("type", "minecraft:single");
					one.addProperty("resource", t.toString());
					list.add(one);
				}
				JsonObject atlas = new JsonObject();
				atlas.add("sources", list);
				Path to = home.resolve("assets/minecraft/atlases/" + e.getKey() + ".json");
				Files.createDirectories(to.getParent());
				Files.writeString(to, atlas.toString());
			}
		}
		// Only files Nox has put there itself, and folders that are empty then.
		for (String f : old) if (!now.contains(f)) delete(home, f);
		if (!want.isEmpty()) note(home, want, now);
		else if (Files.exists(home.resolve(NOTES))) {
			Files.deleteIfExists(home.resolve("pack.mcmeta"));
			delete(home, NOTES);
		}
	}

	/** Names come from other people's packs: none may lead out of the folder. */
	private static void add(Path home, Map<String, Identifier> paths, Identifier f) {
		String s = "assets/" + f.getNamespace() + "/" + f.getPath();
		if (home.resolve(s).normalize().equals(home.resolve(s)) && home.resolve(s).startsWith(home) && !s.contains("..")) paths.put(s, f);
	}

	private static void delete(Path home, String file) throws IOException {
		Path p = home.resolve(file).normalize();
		if (!p.startsWith(home) || p.equals(home)) return;
		Files.deleteIfExists(p);
		for (p = p.getParent(); p.startsWith(home) && Files.isDirectory(p); p = p.getParent()) {
			try (var inside = Files.list(p)) {
				if (inside.findAny().isPresent()) return;
			}
			Files.delete(p);
		}
	}

	/** Everything a group needs to look as if its pack was the only one. */
	private static void collect(Library l, Group g, Source s, Map<Identifier, Source> out, Map<String, Set<Identifier>> extra) {
		Set<Identifier> files = new LinkedHashSet<>(g.files);
		for (Source other : l.sources) for (Identifier f : other.has) if (f.getPath().endsWith(".json") && belongs(g, f)) files.add(f);
		for (Identifier f : files) {
			if (s.contains(f)) {
				out.put(f, s);
				if (f.getPath().endsWith(".json")) follow(l, g, s, f, out, extra);
			} else if (l.vanilla.contains(f) && l.sources.stream().anyMatch(o -> o.has.contains(f))) out.put(f, l.vanilla);
		}
	}

	/** Models and the like for the same thing. */
	private static boolean belongs(Group g, Identifier f) {
		if (!f.getNamespace().equals("minecraft")) return false;
		String p = f.getPath(), n = file(f);
		return switch (g.kind) {
			case ITEMS -> (p.startsWith("items/") || p.startsWith("models/item/")) && base(BuiltInRegistries.ITEM, n).equals(g.base);
			case BLOCKS -> (p.startsWith("blockstates/") || p.startsWith("models/block/")) && base(BuiltInRegistries.BLOCK, n).equals(g.base);
			case ARMOUR -> p.equals("equipment/" + g.base + ".json");
			default -> false;
		};
	}

	/** Models name other models and pictures. Those only this pack has come along. */
	private static void follow(Library l, Group g, Source s, Identifier json, Map<Identifier, Source> out, Map<String, Set<Identifier>> extra) {
		Set<String> names = new LinkedHashSet<>();
		var open = s.files.getResource(ASSETS, json);
		if (open == null) return;
		try (var in = new InputStreamReader(open.get(), StandardCharsets.UTF_8)) {
			strings(JsonParser.parseReader(in), names);
		} catch (IOException | RuntimeException e) {
			Nox.LOG.warn("Couldn't read {} in {}", json, s.id);
			return;
		}
		for (String name : names) {
			Identifier id = Identifier.tryParse(name);
			if (id == null) continue;
			List<Identifier> maybe = new ArrayList<>(List.of(id.withPath(p -> "models/" + p + ".json"), id.withPath(p -> "textures/" + p + ".png")));
			if (g.kind == Kind.ARMOUR) for (String layer : List.of("humanoid", "humanoid_leggings", "wings")) maybe.add(id.withPath(p -> "textures/entity/equipment/" + layer + "/" + p + ".png"));
			for (Identifier f : maybe) {
				if (out.containsKey(f) || !s.contains(f) || l.vanilla.contains(f)) continue;
				out.put(f, s);
				if (f.getPath().endsWith(".json")) follow(l, g, s, f, out, extra);
				// Minecraft looks for these two folders by itself.
				else if (g.kind != Kind.ARMOUR && !id.getPath().startsWith("item/") && !id.getPath().startsWith("block/")) extra.computeIfAbsent(g.kind == Kind.BLOCKS ? "blocks" : "items", k -> new LinkedHashSet<>()).add(id);
			}
		}
	}

	private static void strings(JsonElement e, Set<String> out) {
		if (e.isJsonObject()) e.getAsJsonObject().entrySet().forEach(x -> strings(x.getValue(), out));
		else if (e.isJsonArray()) e.getAsJsonArray().forEach(x -> strings(x, out));
		else if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) out.add(e.getAsString());
	}
}
