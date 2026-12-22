package com.nox.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.nox.client.mixin.OverlayTextureAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.joml.Vector4f;

import static com.nox.client.Modules.*;

/** World modules: time, weather, fog, sky and the colour of hits. All of it is only a picture for you. */
public final class World {
	private static final int NORMAL_HIT = 0xB2FF0000;
	private static int hit = NORMAL_HIT;
	/** An Iris shader pack draws its own fog and sky, so those two pause. */
	public static boolean shaders;
	private static int ticks;

	private World() {}

	static void tick(Minecraft mc) {
		if (ticks++ % 20 == 0) shaders = shaderPack();
		int want = HIT.on ? HIT_COLOUR.argb(1 - HIT_STRENGTH.get() / 100) : NORMAL_HIT;
		if (want != hit) paintHits(mc, want);
		if (mc.level != null && WEATHER.on && WEATHER_KIND.is("Thunder") && !mc.isPaused() && mc.level.random.nextInt(170) == 0) {
			mc.level.setSkyFlashTime(3);
			if (mc.player != null) mc.level.playLocalSound(mc.player.getX(), mc.player.getY() + 40, mc.player.getZ(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 3, 0.8f + mc.level.random.nextFloat() * 0.2f, false);
		}
	}

	/** Minecraft reads the red of a hit from the top half of a small picture. */
	private static void paintHits(Minecraft mc, int argb) {
		DynamicTexture t = ((OverlayTextureAccessor) mc.gameRenderer.overlayTexture()).nox$texture();
		NativeImage image = t.getPixels();
		if (image == null) return;
		for (int y = 0; y < 8; y++) for (int x = 0; x < 16; x++) image.setPixel(x, y, argb);
		t.upload();
		hit = argb;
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
		float amount = FOG.on ? 0.85f : 0.3f;
		var c = FOG.on ? FOG_COLOUR : SKY_COLOUR;
		return new Vector4f(
			normal.x + (c.r() * light - normal.x) * amount,
			normal.y + (c.g() * light - normal.y) * amount,
			normal.z + (c.b() * light - normal.z) * amount, normal.w);
	}

	public static int skyColour(int normal) {
		if (!SKY.on || shaders) return normal;
		float light = Math.min(1, Math.max(normal >> 16 & 255, Math.max(normal >> 8 & 255, normal & 255)) / 235f);
		return Draw.mix(normal, 0xFF000000 | Draw.mix(0, SKY_COLOUR.rgb(), Math.max(0.07f, light)), 0.88f);
	}
}
