package com.nox.client;

import com.google.common.collect.MapMaker;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.nox.client.Modules.*;

/** Performance modules. */
public final class Speed {
	/** How much of the normal view Auto distance shows, from 0 to 1. */
	private static float share = 1;
	private static float time, good;
	private static int frames;

	/** True while blocks and biomes give off their own particles. */
	public static boolean scenery;
	/** Scenery that starts elsewhere. */
	private static final Set<ParticleType<?>> DECORATION = Set.of(
		ParticleTypes.RAIN, ParticleTypes.CAMPFIRE_COSY_SMOKE, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, ParticleTypes.ENCHANT,
		ParticleTypes.MYCELIUM, ParticleTypes.UNDERWATER, ParticleTypes.NAUTILUS, ParticleTypes.NOTE);

	private Speed() {}

	/** Crits, potions, explosions, totems and broken blocks always stay. */
	public static boolean hidden(ParticleOptions kind) {
		return CALM.on && (scenery ? kind.getType() != ParticleTypes.BLOCK_MARKER : DECORATION.contains(kind.getType()));
	}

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

	/** From half the limit on, fewer and fewer new particles appear. A burst thins out instead of stopping. */
	public static boolean crowded(int alive, float random) {
		float half = CALM_LIMIT.get() / 2;
		return CALM.on && alive > half && random > (half * 2 - alive) / half;
	}

	private record Flat(int size, List<BakedQuad> quads) {}

	/** By an item's first face. Weak, so it empties itself when resource packs change. */
	private static final Map<BakedQuad, Flat> FLAT = new MapMaker().weakKeys().makeMap();

	/** Items in others' hands lose their thin edges when far away: a sword is 2 faces instead of dozens. */
	public static List<BakedQuad> flat(List<BakedQuad> quads, ItemDisplayContext where, PoseStack pose) {
		if (!FLAT_ITEMS.on || quads.size() < 7 || where != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND && where != ItemDisplayContext.THIRD_PERSON_LEFT_HAND) return quads;
		// Positions are counted from the camera here.
		var at = pose.last().pose();
		float max = FLAT_DISTANCE.get();
		if (at.m30() * at.m30() + at.m31() * at.m31() + at.m32() * at.m32() < max * max) return quads;
		Flat known = FLAT.get(quads.getFirst());
		if (known == null || known.size != quads.size()) FLAT.put(quads.getFirst(), known = new Flat(quads.size(), withoutEdges(quads)));
		return known.quads;
	}

	private static List<BakedQuad> withoutEdges(List<BakedQuad> quads) {
		for (BakedQuad q : quads) {
			for (int i = 0; i < 4; i++) {
				// Only pictures with a thickness of one pixel. Real 3D models stay whole.
				if (Math.abs(q.position(i).z() - 0.5f) > 0.04f) return List.copyOf(quads);
			}
		}
		return quads.stream().filter(q -> q.direction() == Direction.NORTH || q.direction() == Direction.SOUTH).toList();
	}
}
