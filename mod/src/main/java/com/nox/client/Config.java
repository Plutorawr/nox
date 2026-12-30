package com.nox.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Saves the menu's choices. Nox passes one file for all profiles; without Nox it's in the config folder. */
final class Config {
	private static final Path FILE = System.getProperty("nox.modules") != null
		? Path.of(System.getProperty("nox.modules"))
		: FabricLoader.getInstance().getConfigDir().resolve("nox-modules.json");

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
		for (Module m : everything()) {
			// One damaged entry shouldn't lose the rest.
			try {
				if (!(all.get(m.id) instanceof JsonObject o)) continue;
				m.on = o.has("on") && o.get("on").getAsBoolean();
				if (o.has("at")) {
					m.x = Math.clamp(o.getAsJsonArray("at").get(0).getAsFloat(), 0, 1);
					m.y = Math.clamp(o.getAsJsonArray("at").get(1).getAsFloat(), 0, 1);
				}
				for (Setting s : m.settings) {
					JsonElement v = o.get(s.key);
					if (v != null) s.load(v);
				}
			} catch (RuntimeException e) {
				Nox.LOG.warn("Skipped the saved settings of {}", m.id, e);
			}
		}
	}

	static void save() {
		JsonObject all = new JsonObject();
		for (Module m : everything()) {
			JsonObject o = new JsonObject();
			o.addProperty("on", m.on);
			if (m == Modules.KEYSTROKES || m == Modules.FPS || m == Modules.CPS) {
				var at = new com.google.gson.JsonArray();
				at.add(m.x);
				at.add(m.y);
				o.add("at", at);
			}
			for (Setting s : m.settings) {
				if (s.save() instanceof Double d) o.addProperty(s.key, d);
				else o.addProperty(s.key, s.save().toString());
			}
			all.add(m.id, o);
		}
		try {
			Files.createDirectories(FILE.toAbsolutePath().getParent());
			Path tmp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
			Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(all));
			Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			Nox.LOG.warn("Couldn't save {}", FILE, e);
		}
	}
}
