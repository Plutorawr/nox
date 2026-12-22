package com.nox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

import static com.nox.client.Modules.*;

/** Performance modules. */
public final class Speed {
	/** How much of the normal view Auto distance shows, from 0 to 1. */
	private static float share = 1;
	private static float time, good;
	private static int frames;

	private Speed() {}

	static void frame(float dt) {
		if (!AUTO_DISTANCE.on) {
			share = 1;
			return;
		}
		time += dt;
		frames++;
		if (time < 0.5f) return;
		float fps = frames / time, target = AUTO_FPS.get();
		// A capped game sits a little under its limit, which isn't slow.
		if (fps < target * 0.93f) {
			share *= Math.max(0.8f, fps / target);
			good = 0;
		} else if (fps > target * 0.97f && (good += time) > 3) share = Math.min(1, share * 1.04f);
		share = Math.max(0.05f, share);
		time = 0;
		frames = 0;
	}

	/** Bringing the fog closer lets Sodium skip what's behind it, without reloading any chunks. */
	static float view(float distance) {
		return AUTO_DISTANCE.on ? Math.max(Math.min(distance, AUTO_MIN.get() * 16), distance * share) : distance;
	}

	private static boolean far(double x, double y, double z) {
		var camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		double max = FAR_DISTANCE.get();
		return camera.distanceToSqr(x, y, z) > max * max;
	}

	/** Only small decorations are hidden: never players or mobs. */
	public static boolean hidden(Entity e) {
		return FAR_DETAILS.on
			&& (e instanceof ItemEntity || e instanceof ExperienceOrb || e instanceof HangingEntity || e instanceof ArmorStand)
			&& far(e.getX(), e.getY(), e.getZ());
	}

	public static boolean hidden(BlockEntity e) {
		if (!FAR_DETAILS.on || !(e instanceof SignBlockEntity || e instanceof BannerBlockEntity || e instanceof SkullBlockEntity)) return false;
		var p = e.getBlockPos();
		return far(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
	}
}
