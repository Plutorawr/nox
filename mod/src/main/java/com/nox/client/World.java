package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.SkyRenderState;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.joml.Vector4f;

import static com.nox.client.Modules.*;

/** World modules: time, weather, fog, sky and brightness. All of it is only a picture for you. */
public final class World {
	/** An Iris shader pack draws its own fog and sky, so those two pause. */
	public static boolean shaders;
	private static int ticks;

	private World() {}

	static void tick(Minecraft mc) {
		if (ticks++ % 20 == 0) shaders = shaderPack();
		if (mc.level != null && WEATHER.on && WEATHER_KIND.is("Thunder") && !mc.isPaused() && mc.level.random.nextInt(170) == 0) {
			mc.level.setSkyFlashTime(3);
			if (mc.player != null) mc.level.playLocalSound(mc.player.getX(), mc.player.getY() + 40, mc.player.getZ(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 3, 0.8f + mc.level.random.nextFloat() * 0.2f, false);
		}
	}

	private static java.lang.reflect.Method inUse;
	private static Object iris;
	private static boolean looked;

	private static boolean shaderPack() {
		try {
			if (!looked) {
				looked = true;
				if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")) return false;
				Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
				iris = api.getMethod("getInstance").invoke(null);
				inUse = api.getMethod("isShaderPackInUse");
			}
			return inUse != null && (boolean) inUse.invoke(iris);
		} catch (ReflectiveOperationException e) {
			inUse = null;
			return false;
		}
	}

	static boolean paused(Module m) {
		return shaders && (m == FOG || m == SKY);
	}

	public static long time(long real) {
		if (!TIME.on) return real;
		long day = Math.floorDiv(real, 24000L) * 24000L;
		// Minecraft's day starts at 6 in the morning.
		return day + Math.round((TIME_HOUR.get() + 18) % 24 * 1000);
	}

	public static float rain() {
		return WEATHER_KIND.is("Clear") ? 0 : 1;
	}

	public static float thunder() {
		return WEATHER_KIND.is("Thunder") ? 1 : 0;
	}

	/** Never thinner than normal: that would show more than other players see. */
	public static void fog(FogData f, float distance) {
		if (FOG.on && !shaders) {
			float t = FOG_THICK.get() / 100, end = distance * (float) Math.pow(Math.min(1, 14 / distance), t);
			f.environmentalStart = Math.min(f.environmentalStart, end * 0.5f * (1 - t));
			f.environmentalEnd = Math.min(f.environmentalEnd, end);
			f.skyEnd = Math.min(f.skyEnd, end);
			f.cloudEnd = Math.min(f.cloudEnd, end * 2);
		}
		float view = Speed.view(distance);
		if (view < distance) {
			f.renderDistanceEnd = view;
			f.renderDistanceStart = view - Math.max(4, Math.min(64, view / 5));
		}
	}

	public static Vector4f fogColour(Vector4f normal) {
		if (shaders || !FOG.on && !SKY.on) return normal;
		// The chosen colour gets darker at night, as real fog does.
		float light = Math.min(1, Math.max(normal.x, Math.max(normal.y, normal.z)) / 0.85f);
		float amount = FOG.on ? 0.85f : 0.6f;
		var c = FOG.on ? FOG_COLOUR : SKY_HORIZON;
		return new Vector4f(
			normal.x + (c.r() * light - normal.x) * amount,
			normal.y + (c.g() * light - normal.y) * amount,
			normal.z + (c.b() * light - normal.z) * amount, normal.w);
	}

	public static void sky(SkyRenderState sky) {
		if (!SKY.on || shaders) return;
		sky.skyColor = skyColour(sky.skyColor);
		if (!SKY_STARS.is("Normal")) sky.starBrightness = SKY_STARS.is("Always") ? Math.max(0.5f, sky.starBrightness) : 0;
	}

	public static boolean sunHidden() {
		return SKY.on && !shaders && SKY_SUN.is("Hide");
	}

	private static float lastBrightness = -1;

	/** True once after each change. Speed mods only watch the game's own setting and would keep the old brightness. */
	public static boolean brightnessChanged() {
		float now = GAMMA.on ? GAMMA_AMOUNT.get() : -1;
		if (now == lastBrightness) return false;
		lastBrightness = now;
		return true;
	}

	/** Minecraft's own brightness goes from 0 to 1. */
	public static Object brightness(Object normal) {
		return GAMMA.on ? (Object) (GAMMA_AMOUNT.get() / 100.0) : normal;
	}

	private static int skyColour(int normal) {
		float light = Math.min(1, Math.max(normal >> 16 & 255, Math.max(normal >> 8 & 255, normal & 255)) / 235f);
		return Draw.mix(normal, 0xFF000000 | Draw.mix(0, SKY_COLOUR.rgb(), Math.max(0.07f, light)), 0.88f);
	}
}
