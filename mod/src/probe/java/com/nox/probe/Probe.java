package com.nox.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nox.client.Menu;
import com.nox.client.Module;
import com.nox.client.Modules;
import com.nox.client.Setting;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.nio.file.Files;
import java.nio.file.Path;

/** Reads steps from nox-probe.json in the game folder and does them one by one. Watches for new steps while running. */
public class Probe implements ClientModInitializer {
	private final Path file = Path.of("nox-probe.json"), out = Path.of("nox-probe.log");
	private JsonArray steps = new JsonArray();
	private int at, wait;
	private boolean opened;
	private long measuring;
	private final java.util.ArrayList<Long> frames = new java.util.ArrayList<>();
	private static Probe me;
	/** How far to turn in every picture. */
	private double spin;

	public void onInitializeClient() {
		me = this;
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
		net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(net.minecraft.resources.Identifier.fromNamespaceAndPath("nox-probe", "frames"), (g, t) -> {
			if (measuring > 0) frames.add(System.nanoTime());
			if (WATCH) frame();
			if (spin != 0 && Minecraft.getInstance().player != null) Minecraft.getInstance().player.turn(spin, 0);
		});
		if (WATCH) watch();
	}

	/** -Dnox.probe.watch=true: writes down what the game thread was doing during every frame over 40 ms. */
	private static final boolean WATCH = Boolean.getBoolean("nox.probe.watch");
	private volatile long last;
	private volatile Thread game;
	private final java.util.concurrent.ConcurrentLinkedQueue<String> seen = new java.util.concurrent.ConcurrentLinkedQueue<>();

	private void frame() {
		long now = System.nanoTime(), ms = (now - last) / 1000000;
		game = Thread.currentThread();
		if (last > 0 && ms > 40) {
			String at = java.time.Instant.now() + " " + ms + "ms";
			var stacks = new java.util.ArrayList<>(seen);
			Thread.ofVirtual().start(() -> log("SLOW " + at + "\n" + String.join("\n", stacks)));
		}
		seen.clear();
		last = now;
	}

	private void watch() {
		Thread t = new Thread(() -> {
			while (true) {
				try {
					Thread.sleep(8);
				} catch (InterruptedException e) {
					return;
				}
				long late = (System.nanoTime() - last) / 1000000;
				if (game == null || late < 25 || seen.size() > 12) continue;
				StringBuilder b = new StringBuilder("  +" + late + " " + game.getState());
				int n = 0;
				for (var e : game.getStackTrace()) if (n++ < 14) b.append(" < ").append(e.getClassName().replaceAll(".*\\.", "")).append('.').append(e.getMethodName()).append(':').append(e.getLineNumber());
				seen.add(b.toString());
			}
		}, "nox-probe-watch");
		t.setDaemon(true);
		t.setPriority(Thread.MAX_PRIORITY);
		t.start();
	}

	private void log(String s) {
		try {
			Files.writeString(out, s + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	private void tick(Minecraft mc) {
		if (mc.level == null) {
			if (!opened && !WATCH && mc.screen instanceof TitleScreen) {
				opened = true;
				if (mc.getLevelSource().levelExists("probe")) mc.createWorldOpenFlows().openWorld("probe", () -> {});
				else mc.createWorldOpenFlows().createFreshLevel("probe", new LevelSettings("probe", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures()), WorldDataConfiguration.DEFAULT), new WorldOptions(4242, true, false), WorldPresets::createNormalWorldDimensions, mc.screen);
			}
			return;
		}
		if (measuring > 0) {
			if (System.nanoTime() < measuring) return;
			measuring = 0;
			long[] d = new long[frames.size() - 1];
			for (int i = 0; i < d.length; i++) d[i] = frames.get(i + 1) - frames.get(i);
			double avg = java.util.Arrays.stream(d).average().orElse(1);
			double even = Math.sqrt(java.util.Arrays.stream(d).mapToDouble(v -> (v - avg) * (v - avg)).average().orElse(0)) / 1e6;
			java.util.Arrays.sort(d);
			int n = Math.max(1, d.length / 100);
			double worst = java.util.Arrays.stream(d, d.length - n, d.length).average().orElse(1);
			log(String.format("fps avg %.1f  1%%low %.1f  wobble %.2f ms  frames %d", 1e9 / avg, 1e9 / worst, even, d.length));
		}
		if (wait-- > 0) return;
		if (at >= steps.size()) {
			if (mc.level.getGameTime() % 5 != 0 || !Files.exists(file)) return;
			try {
				steps = JsonParser.parseString(Files.readString(file)).getAsJsonArray();
				Files.delete(file);
				at = 0;
			} catch (Exception e) {
				return;
			}
		}
		if (steps.isEmpty()) return;
		JsonObject s = steps.get(at++).getAsJsonObject();
		try {
			step(mc, s);
		} catch (Throwable t) {
			log("FAILED " + s + " " + t);
		}
		if (at >= steps.size()) log("done");
	}

	private void step(Minecraft mc, JsonObject s) throws Exception {
		if (s.has("off")) Nox.off();
		if (s.has("on")) for (var id : s.getAsJsonArray("on")) Nox.on(id.getAsString());
		if (s.has("set")) {
			for (var e : s.getAsJsonObject("set").entrySet()) {
				String[] k = e.getKey().split("\\.");
				Nox.set(k[0], k[1], e.getValue());
			}
		}
		if (s.has("cmd")) for (var c : s.getAsJsonArray("cmd")) mc.player.connection.sendCommand(c.getAsString());
		if (s.has("bar")) { if (s.get("bar").getAsBoolean()) Nox.bar(mc); else mc.setScreen(null); }
		if (s.has("mouse")) {
			var p = s.getAsJsonArray("mouse");
			// Works without the window being in front: the first two numbers in MouseHandler are the position.
			var spots = java.util.Arrays.stream(net.minecraft.client.MouseHandler.class.getDeclaredFields()).filter(f -> f.getType() == double.class).limit(2).toList();
			for (int i = 0; i < 2; i++) {
				spots.get(i).setAccessible(true);
				spots.get(i).setDouble(mc.mouseHandler, p.get(i).getAsDouble());
			}
			if (mc.screen != null) mc.screen.mouseMoved(0, 0);
		}
		if (s.has("press") && mc.screen != null) mc.screen.mouseClicked(button(mc, s.get("press").getAsInt()), false);
		if (s.has("release") && mc.screen != null) mc.screen.mouseReleased(button(mc, 0));
		if (s.has("scroll") && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, s.get("scroll").getAsDouble());
		if (s.has("hold")) for (var k : s.getAsJsonArray("hold")) net.minecraft.client.KeyMapping.get(k.getAsString()).setDown(true);
		if (s.has("letgo")) net.minecraft.client.KeyMapping.releaseAll();
		if (s.has("click")) net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.getKey(net.minecraft.client.KeyMapping.get(s.get("click").getAsString()).saveString()));
		if (s.has("cap")) mc.options.framerateLimit().set(s.get("cap").getAsInt());
		if (s.has("vsync")) mc.options.enableVsync().set(s.get("vsync").getAsBoolean());
		if (s.has("view")) mc.options.renderDistance().set(s.get("view").getAsInt());
		if (s.has("opt")) for (var e : s.getAsJsonObject("opt").entrySet()) option(mc.options, e.getKey(), e.getValue());
		if (s.has("full")) { mc.options.fullscreen().set(s.get("full").getAsBoolean()); log("fullscreen=" + mc.getWindow().isFullscreen()); }
		if (s.has("shot")) {
			String name = s.get("shot").getAsString();
			Screenshot.takeScreenshot(mc.getMainRenderTarget(), image -> {
				try (image) {
					image.writeToFile(Path.of(name + ".png"));
					log("shot " + name);
				} catch (Exception e) {
					log("shot failed " + e);
				}
			});
		}
		if (s.has("fps")) {
			frames.clear();
			measuring = System.nanoTime() + (long) (s.get("fps").getAsDouble() * 1e9);
			log("measure " + (s.has("name") ? s.get("name").getAsString() : ""));
		}
		if (s.has("say")) log(s.get("say").getAsString() + " pos=" + mc.player.position() + " screen=" + mc.screen + " time=" + mc.level.getDayTime() + " rain=" + mc.level.isRaining() + " window=" + mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight() + " gui=" + mc.getWindow().getGuiScale() + " particles=" + mc.particleEngine.countParticles() + " at=" + mc.getWindow().getX() + "," + mc.getWindow().getY() + " exclusive=" + (org.lwjgl.glfw.GLFW.glfwGetWindowMonitor(mc.getWindow().handle()) != 0) + " framed=" + org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(mc.getWindow().handle(), org.lwjgl.glfw.GLFW.GLFW_DECORATED));
		if (s.has("size")) {
			var p = s.getAsJsonArray("size");
			org.lwjgl.glfw.GLFW.glfwSetWindowPos(mc.getWindow().handle(), 0, 40);
			org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().handle(), p.get(0).getAsInt(), p.get(1).getAsInt());
			mc.options.pauseOnLostFocus = false;
		}
		if (s.has("key") && mc.screen != null) mc.screen.keyPressed(new net.minecraft.client.input.KeyEvent(s.get("key").getAsInt(), 0, 0));
		if (s.has("type") && mc.screen != null) for (int c : s.get("type").getAsString().codePoints().toArray()) mc.screen.charTyped(new net.minecraft.client.input.CharacterEvent(c, 0));
		// One mouse movement of 100, then where the view points after each of 40 pictures 1/60 s apart.
		if (s.has("look")) {
			Class<?> c = net.minecraft.client.MouseHandler.class;
			var turn = java.util.Arrays.stream(c.getDeclaredMethods()).filter(m -> java.util.Arrays.equals(m.getParameterTypes(), new Class<?>[] { double.class }) && m.getReturnType() == void.class).findFirst().orElseThrow();
			var dx = java.util.Arrays.stream(c.getDeclaredFields()).filter(f -> f.getType() == double.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())).toList().get(3);
			turn.setAccessible(true);
			dx.setAccessible(true);
			StringBuilder b = new StringBuilder("look");
			float from = mc.player.getYRot();
			for (int i = 0; i < 40; i++) {
				dx.setDouble(mc.mouseHandler, i == 0 ? 100 : 0);
				turn.invoke(mc.mouseHandler, 1 / 60.0);
				if (i < 6 || i % 6 == 0 || i == 39) b.append(String.format(" %d:%.2f", i, mc.player.getYRot() - from));
			}
			dx.setDouble(mc.mouseHandler, 0);
			log(b.toString());
		}
		if (s.has("swing")) mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
		if (s.has("anim")) log(String.format("anim %.2f", mc.player.getAttackAnim(1)));
		if (s.has("camera")) mc.options.setCameraType(net.minecraft.client.CameraType.values()[s.get("camera").getAsInt()]);
		if (s.has("slot")) mc.player.getInventory().setSelectedSlot(s.get("slot").getAsInt());
		if (s.has("cooldown")) mc.player.getCooldowns().addCooldown(mc.player.getOffhandItem(), s.get("cooldown").getAsInt());
		// A key pressed together with F3. The other method that takes a key is for chunks and ignores this one.
		if (s.has("f3")) {
			for (var m : net.minecraft.client.KeyboardHandler.class.getDeclaredMethods()) {
				if (m.getReturnType() != boolean.class || !java.util.Arrays.equals(m.getParameterTypes(), new Class<?>[] { net.minecraft.client.input.KeyEvent.class })) continue;
				m.setAccessible(true);
				m.invoke(mc.keyboardHandler, new net.minecraft.client.input.KeyEvent(s.get("f3").getAsInt(), 0, 0));
			}
			log("f3 hitboxes=" + Nox.module("boxes").on + " own=" + mc.debugEntries.isCurrentlyEnabled(net.minecraft.client.gui.components.debug.DebugScreenEntries.ENTITY_HITBOXES));
		}
		if (s.has("spin")) spin = s.get("spin").getAsDouble();
		if (s.has("own")) mc.debugEntries.setStatus(net.minecraft.client.gui.components.debug.DebugScreenEntries.ENTITY_HITBOXES, net.minecraft.client.gui.components.debug.DebugScreenEntryStatus.ALWAYS_ON);
		if (s.has("blur")) log("blur " + ((Setting.Choice) Nox.module("blur").settings.get(0)).get() + " " + Nox.note() + " fps=" + mc.getFps());
		if (s.has("font")) for (Setting x : Modules.MENU.settings) if (x instanceof Setting.Choice c) { c.set(s.get("font").getAsString()); log("font " + c.get()); }
		if (s.has("overlay")) mc.debugEntries.toggleDebugOverlay();
		if (s.has("clicks")) for (int i = 0; i < s.get("clicks").getAsInt(); i++) com.nox.client.Hud.clicked(i % 3 == 0 ? 1 : 0);
		if (s.has("reset")) net.minecraft.client.KeyMapping.releaseAll();
		if (s.has("state")) {
			var p = mc.player;
			log(String.format("state %s: sprinting=%s speed=%.3f food=%d sat=%.1f using=%s blocking=%s hurt=%d health=%.1f effects=%d gui=%s", s.get("state").getAsString(), p.isSprinting(), p.getDeltaMovement().horizontalDistance(), p.getFoodData().getFoodLevel(), p.getFoodData().getSaturationLevel(), p.isUsingItem(), p.isBlocking(), p.hurtTime, p.getHealth(), p.getActiveEffects().size(), mc.getWindow().getGuiScale()));
		}
		if (s.has("packs")) {
			var repo = mc.getResourcePackRepository();
			repo.reload();
			var ids = new java.util.ArrayList<>(repo.getSelectedIds());
			ids.removeIf(i -> i.startsWith("file/"));
			for (var p : s.getAsJsonArray("packs")) ids.add(p.getAsString());
			repo.setSelected(ids);
			mc.options.updateResourcePacks(repo);
			log("packs " + repo.getSelectedIds());
		}
		// Another player who only exists on this screen.
		if (s.has("friend")) {
			var p = s.getAsJsonArray("friend");
			var f = new net.minecraft.client.player.RemotePlayer(mc.level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Friend"));
			f.setId(900000 + steps.size() + at);
			f.snapTo(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble(), 180, 0);
			f.setYHeadRot(180);
			f.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHIELD));
			mc.level.addEntity(f);
		}
		if (s.has("where")) {
			var c = mc.gameRenderer.getMainCamera();
			log(s.get("where").getAsString() + " player=" + mc.player.position() + " yaw=" + mc.player.getYRot() + " camera=" + c.position() + " yaw=" + c.yRot() + " pitch=" + c.xRot() + " swinging=" + mc.player.swinging + " hurt=" + mc.player.hurtTime);
		}
		if (s.has("respawn")) mc.player.respawn();
		// The saved waypoints and map pictures.
		if (s.has("ways")) log("waypoints " + String.join(" ", Files.readAllLines(Path.of("saves/probe/nox-waypoints.json")).stream().map(String::trim).filter(l -> l.matches(".*(name|death|\"[xyz]\").*")).toList()));
		if (s.has("files")) try (var all = Files.walk(Path.of("saves/probe/nox-map"))) { for (Path p : all.filter(Files::isRegularFile).toList()) log("map file " + p + " " + Files.size(p)); }
		if (s.has("quit")) mc.stop();
		wait = s.has("wait") ? s.get("wait").getAsInt() : 0;
	}

	/** Game settings by name, so one start can compare them in turns. */
	private static void option(net.minecraft.client.Options o, String name, com.google.gson.JsonElement v) {
		switch (name) {
			case "entityShadows" -> o.entityShadows().set(v.getAsBoolean());
			case "clouds" -> o.cloudStatus().set(net.minecraft.client.CloudStatus.valueOf(v.getAsString()));
			case "simulation" -> o.simulationDistance().set(v.getAsInt());
			case "fade" -> o.chunkSectionFadeInTime().set(v.getAsDouble());
			case "blend" -> o.biomeBlendRadius().set(v.getAsInt());
			case "ao" -> o.ambientOcclusion().set(v.getAsBoolean());
			case "vignette" -> o.vignette().set(v.getAsBoolean());
			case "entityDistance" -> o.entityDistanceScaling().set(v.getAsDouble());
			case "cutoutLeaves" -> o.cutoutLeaves().set(v.getAsBoolean());
			case "mipmaps" -> o.mipmapLevels().set(v.getAsInt());
			case "filtering" -> o.textureFiltering().set(net.minecraft.client.TextureFilteringMethod.valueOf(v.getAsString()));
			default -> throw new IllegalArgumentException(name);
		}
	}

	private static MouseButtonEvent button(Minecraft mc, int b) {
		return new MouseButtonEvent(0, 0, new MouseButtonInfo(b, 0));
	}

	/** Everything that needs Nox's mod, apart, so FPS can also be measured without it. */
	private static class Nox {
		static Module module(String id) {
			for (Module m : Modules.ALL) if (m.id.equals(id)) return m;
			throw new IllegalArgumentException(id);
		}
		static String note() throws Exception {
			var f = Setting.Choice.class.getDeclaredField("note");
			f.setAccessible(true);
			return (String) ((java.util.function.Supplier<?>) f.get(module("blur").settings.get(0))).get();
		}
		static void off() { for (Module m : Modules.ALL) m.on = false; }
		static void on(String id) { module(id).on = true; }
		static void bar(Minecraft mc) { mc.setScreen(new Menu()); }
		static void set(String id, String key, com.google.gson.JsonElement v) {
			for (Setting x : module(id).settings) {
				if (!key.equals(x.key)) continue;
				if (x instanceof Setting.Range r) r.set(v.getAsDouble());
				if (x instanceof Setting.Choice c) c.set(v.getAsString());
				if (x instanceof Setting.Colour c) c.set(Integer.parseInt(v.getAsString(), 16));
			}
		}
	}
}
