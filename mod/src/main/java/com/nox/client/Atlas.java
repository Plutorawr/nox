package com.nox.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.nox.client.mixin.BiomeManagerAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** All ground the player has seen from above, kept on disk: a picture of 512 by 512 blocks for each region. */
final class Atlas {
	static final int SIDE = 512;
	/** Everything with files happens here, one after another, so the game never waits for the disk. */
	private static final ExecutorService DISK = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Nox map");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private static final class Region {
		/** Colours, 0 where nothing was seen yet. */
		final int[] pixels = new int[SIDE * SIDE];
		int changes, saved, used;
		/** What's in its file, until that's been read and added. */
		CompletableFuture<int[]> old;
	}

	/** The regions being walked through. All others are only on disk. */
	private static final Map<Long, Region> open = new HashMap<>();
	private static final Set<Long> known = new HashSet<>();
	/** Null where nothing can be saved, as in a replay. */
	private static Path folder;
	private static int ticks;

	private Atlas() {}

	static long key(int x, int z) {
		return (long) x << 32 | z & 0xFFFFFFFFL;
	}

	/** Another world or dimension, or none. */
	static void enter(Minecraft mc, ClientLevel level) {
		save();
		open.clear();
		known.clear();
		folder = level == null ? null : place(mc, level);
		if (folder == null || !Files.isDirectory(folder)) return;
		try (var files = Files.list(folder)) {
			files.forEach(f -> {
				String[] n = f.getFileName().toString().split("\\.");
				if (n.length == 3 && n[2].equals("png") && n[0].matches("-?\\d{1,6}") && n[1].matches("-?\\d{1,6}")) known.add(key(Integer.parseInt(n[0]), Integer.parseInt(n[1])));
			});
		} catch (IOException e) {
			Nox.LOG.warn("Couldn't look into {}", folder, e);
		}
	}

	private static Path place(Minecraft mc, ClientLevel level) {
		String name = level.dimension().identifier().toString().replaceAll("[^a-z0-9._-]", "_");
		if (mc.getSingleplayerServer() != null) return mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize().resolve("nox-map").resolve(name);
		String server = Waypoints.server(mc);
		// Big servers have many worlds that are all called "overworld". This number differs between them.
		return server == null ? null : Config.FILE.toAbsolutePath().resolveSibling("maps").resolve(server).resolve(name + "-" + Long.toHexString(((BiomeManagerAccessor) level.getBiomeManager()).nox$seed()));
	}

	/** The colours of one chunk, row by row. Where they're 0, what was there stays. */
	static void put(int cx, int cz, int[] colours) {
		long key = key(cx >> 5, cz >> 5);
		Region r = open.get(key);
		if (r == null) {
			open.put(key, r = new Region());
			if (known.contains(key)) {
				Path file = file(key);
				r.old = CompletableFuture.supplyAsync(() -> read(file), DISK);
			}
		}
		r.used = ticks;
		int from = (cz & 31) * 16 * SIDE + (cx & 31) * 16;
		boolean changed = false;
		for (int i = 0; i < 256; i++) {
			int at = from + (i >> 4) * SIDE + (i & 15);
			if (colours[i] == 0 || r.pixels[at] == colours[i]) continue;
			r.pixels[at] = colours[i];
			changed = true;
		}
		if (changed) r.changes++;
	}

	static void tick() {
		ticks++;
		for (Region r : open.values()) if (r.old != null && r.old.isDone()) {
			add(r.pixels, r.old.join());
			r.old = null;
			r.changes++;
		}
		if (ticks % 600 != 0) return;
		save();
		open.values().removeIf(r -> ticks - r.used > 1200);
	}

	/** Fills the places where nothing is known yet. */
	private static void add(int[] pixels, int[] old) {
		for (int i = 0; i < pixels.length; i++) if (pixels[i] == 0) pixels[i] = old[i];
	}

	private static Path file(long key) {
		return folder.resolve((int) (key >> 32) + "." + (int) key + ".png");
	}

	private static void save() {
		if (folder == null) return;
		for (var e : open.entrySet()) {
			Region r = e.getValue();
			if (r.changes == r.saved) continue;
			r.saved = r.changes;
			known.add(e.getKey());
			int[] pixels = r.pixels.clone();
			var old = r.old;
			Path file = file(e.getKey());
			DISK.execute(() -> {
				if (old != null) add(pixels, old.join());
				write(file, pixels);
			});
		}
	}

	/** When the game closes: waits until everything is written. */
	static void close() {
		save();
		DISK.shutdown();
		try {
			if (!DISK.awaitTermination(15, TimeUnit.SECONDS)) Nox.LOG.warn("The map wasn't saved completely");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static int[] read(Path file) {
		try (InputStream in = Files.newInputStream(file); NativeImage image = NativeImage.read(in)) {
			if (image.getWidth() == SIDE && image.getHeight() == SIDE) return image.getPixels();
			throw new IOException("wrong size");
		} catch (IOException | RuntimeException e) {
			Nox.LOG.warn("Couldn't read {}", file, e);
			// It will be written anew, so the damaged one is kept beside it.
			try {
				Files.move(file, file.resolveSibling(file.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException again) {
				Nox.LOG.warn("Couldn't keep a copy of {}", file, again);
			}
			return new int[SIDE * SIDE];
		}
	}

	private static void write(Path file, int[] pixels) {
		try (NativeImage image = new NativeImage(SIDE, SIDE, false)) {
			for (int i = 0; i < pixels.length; i++) image.setPixel(i % SIDE, i / SIDE, pixels[i]);
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			image.writeToFile(tmp);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			Nox.LOG.warn("Couldn't save {}", file, e);
		}
	}

	// ---- for the world map ----

	static boolean has(long key) {
		return open.containsKey(key) || known.contains(key);
	}

	/** Goes up whenever a region looks different. */
	static int changes(long key) {
		Region r = open.get(key);
		return r == null ? 0 : r.changes;
	}

	/** A region's colours, made smaller by halves. */
	static CompletableFuture<int[]> picture(long key, int halves) {
		Region r = open.get(key);
		if (r == null) {
			Path file = file(key);
			return CompletableFuture.supplyAsync(() -> smaller(read(file), halves), DISK);
		}
		int[] pixels = r.pixels.clone();
		var old = r.old;
		return CompletableFuture.supplyAsync(() -> {
			if (old != null) add(pixels, old.join());
			return smaller(pixels, halves);
		}, DISK);
	}

	private static int[] smaller(int[] from, int halves) {
		if (halves == 0) return from;
		int side = SIDE >> halves, step = 1 << halves;
		int[] out = new int[side * side];
		for (int i = 0; i < out.length; i++) {
			int n = 0, r = 0, g = 0, b = 0;
			for (int j = 0; j < step * step; j++) {
				int c = from[(i / side * step + j / step) * SIDE + i % side * step + j % step];
				if (c == 0) continue;
				n++;
				r += c >> 16 & 255;
				g += c >> 8 & 255;
				b += c & 255;
			}
			if (n > 0) out[i] = 0xFF000000 | r / n << 16 | g / n << 8 | b / n;
		}
		return out;
	}
}
