package com.nox.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** Saves the menu's choices. Nox passes one file for all profiles; without Nox it's in the config folder. */
final class Config {
	static final Path FILE = System.getProperty("nox.modules") != null
		? Path.of(System.getProperty("nox.modules"))
		: FabricLoader.getInstance().getConfigDir().resolve("nox-modules.json");

	/** Goes up when standard settings change. */
	private static final int VERSION = 3;
	/** The standard settings before version 2. Files have every setting in them, also those the player never touched. */
	private static final Map<String, String> BEFORE = Map.ofEntries(
		Map.entry("hit.amt", "60.0"), Map.entry("boxes.who", "Players"), Map.entry("boxes.aimed", "#ff5c5c"), Map.entry("boxes.extra", "#57e0c2"),
		Map.entry("shield.amt", "60.0"), Map.entry("shield.up", "#4de07a"), Map.entry("shield.down", "#ff4d4d"), Map.entry("armour.way", "Down"), Map.entry("armour.value", "Percent"),
		Map.entry("vivid.amt", "140.0"), Map.entry("sky.colour", "#8b7bff"), Map.entry("sky.horizon", "#ffb0d9"), Map.entry("grade.tint", "25.0"),
		Map.entry("sprint.at", "[0.45,0.02]"), Map.entry("armour.at", "[0.99,0.75]"), Map.entry("keys.at", "[0.01,0.12]"), Map.entry("fps.at", "[0.01,0.02]"), Map.entry("ping.at", "[0.23,0.02]"), Map.entry("coords.at", "[0.01,0.5]"));

	/** The same for version 3. */
	private static final Map<String, String> BEFORE_3 = Map.of("free.speed", "12.0");

	private Config() {}

	private static Iterable<Module> everything() {
		return java.util.stream.Stream.concat(Modules.ALL.stream(), java.util.stream.Stream.of(Modules.MENU))::iterator;
	}

	static void load() {
		if (!Files.isRegularFile(FILE)) return;
		JsonObject all;
		try {
			all = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
		} catch (IOException | RuntimeException e) {
			Nox.LOG.warn("Couldn't read {}, using the standard settings", FILE, e);
			return;
		}
		int from = all.get("version") instanceof JsonPrimitive v && v.isNumber() ? v.getAsInt() : 1;
		for (Module m : everything()) {
			// One damaged entry shouldn't lose the rest.
			try {
				if (!(all.get(m.id) instanceof JsonObject o)) continue;
				m.on = o.has("on") && o.get("on").getAsBoolean();
				if (o.has("at") && !before(from, m, "at", o.get("at").toString())) m.move(o.getAsJsonArray("at").get(0).getAsDouble(), o.getAsJsonArray("at").get(1).getAsDouble());
				for (Setting s : m.settings) {
					JsonElement v = s.key == null ? null : o.get(s.key);
					if (v != null && !before(from, m, s.key, v.getAsString())) s.load(v);
				}
				if (m == Modules.CROSSHAIR && o.has("shape")) Crosshair.old(o.get("shape").getAsString());
			} catch (RuntimeException e) {
				Nox.LOG.warn("Skipped the saved settings of {}", m.id, e);
			}
		}
	}

	/** True for a standard setting of the version the file is from, if that has changed since. */
	private static boolean before(int from, Module m, String key, String value) {
		String name = m.id + "." + key;
		return from < 2 && value.equals(BEFORE.get(name)) || from < 3 && value.equals(BEFORE_3.get(name));
	}

	static void save() {
		JsonObject all = new JsonObject();
		all.addProperty("version", VERSION);
		for (Module m : everything()) {
			JsonObject o = new JsonObject();
			o.addProperty("on", m.on);
			if (m.moved) {
				var at = new com.google.gson.JsonArray();
				at.add(m.x);
				at.add(m.y);
				o.add("at", at);
			}
			for (Setting s : m.settings) {
				if (s.key == null) continue;
				if (s.save() instanceof Double d) o.addProperty(s.key, d);
				else o.addProperty(s.key, s.save().toString());
			}
			all.add(m.id, o);
		}
		write(FILE, all);
	}

	/** First beside the old file, so a crash can't leave half of one. */
	static void write(Path file, JsonElement what) {
		try {
			Files.createDirectories(file.toAbsolutePath().getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(what));
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			Nox.LOG.warn("Couldn't save {}", file, e);
		}
	}
}
