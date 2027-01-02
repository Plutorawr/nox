package com.nox.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.nox.client.mixin.OverlayTextureAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

import static com.nox.client.Modules.*;

/** PvP modules. They show what the game already knows and never change what you can reach, hit or do. */
public final class Pvp {
	/** Minecraft tints things with a row of a small picture: 3 is for hits. These rows are free. */
	private static final int UP = 5, DOWN = 6;
	private static final int NORMAL_HIT = 0xB2FF0000;
	/** The colours of the picture's first 8 rows, as they are now. */
	private static int[] painted = rows(NORMAL_HIT, NORMAL_HIT, NORMAL_HIT);

	private static boolean sprinting = true;
	/** Other players whose shield was just disabled, and until which of their ticks. */
	private static final Map<Entity, Integer> disabled = new WeakHashMap<>();

	private Pvp() {}

	static void tick(Minecraft mc) {
		int hit = HIT.on ? HIT_COLOUR.argb(1 - HIT_STRENGTH.get() / 100) : NORMAL_HIT;
		float keep = 1 - SHIELD_STRENGTH.get() / 100;
		int[] want = SHIELD.on ? rows(hit, SHIELD_UP.argb(keep), SHIELD_DOWN.argb(keep)) : rows(hit, hit, hit);
		if (Arrays.equals(want, painted)) return;
		DynamicTexture t = ((OverlayTextureAccessor) mc.gameRenderer.overlayTexture()).nox$texture();
		NativeImage image = t.getPixels();
		if (image == null) return;
		for (int y = 0; y < 8; y++) for (int x = 0; x < 16; x++) image.setPixel(x, y, want[y]);
		t.upload();
		painted = want;
	}

	private static int[] rows(int hit, int up, int down) {
		return new int[] { hit, hit, hit, hit, hit, up, down, hit };
	}

	// ---- hurtcam ----

	/** Minecraft's own setting goes from 0 to 1. */
	public static Object shake(Object normal) {
		return SHAKE.on ? (Object) (SHAKE_AMOUNT.get() / 100.0) : normal;
	}

	/** Before 1.19.4 the view tilted the same way whatever direction a hit came from. */
	public static float hurtDirection(float normal) {
		return SHAKE.on && SHAKE_STYLE.is("Old") ? 0 : normal;
	}

	// ---- sprint ----

	static void toggleSprint(Minecraft mc) {
		sprinting = !sprinting;
		if (!sprinting && mc.player != null) mc.player.setSprinting(false);
	}

	static boolean sprinting() {
		return sprinting;
	}

	/** The same as holding the sprint key, so the game's own rules decide when you can sprint. */
	public static boolean sprintKey(boolean down) {
		return SPRINT.on ? sprinting : down;
	}

	/** Switched off, tapping forward twice doesn't sprint either. */
	public static Object doubleTap(Object ticks) {
		return SPRINT.on && !sprinting ? (Object) 0 : ticks;
	}

	// ---- hitboxes ----

	/** F3+B. The game's own hitboxes may still be on from before; then this switches those off. */
	public static boolean toggleBoxes(DebugScreenEntryList list) {
		boolean own = list.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES);
		if (own) list.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.NEVER);
		BOXES.on = !BOXES.on && !own;
		Config.save();
		return BOXES.on;
	}

	/** Hidden behind walls like the entity itself, and never around invisible ones. */
	public static void boxes(Frustum view, float part) {
		Minecraft mc = Minecraft.getInstance();
		// Servers can switch off the game's own hitboxes. That counts here too.
		if (!BOXES.on || mc.level == null || mc.showOnlyReducedInfo()) return;
		float thick = BOX_WIDTH.get() * Math.max(1, mc.getWindow().getHeight() / 720f), line = BOX_LINE.get() / 100, fill = BOX_FILL.get() / 100;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (BOX_WHO.is("Players") && !(e instanceof Player) || BOX_WHO.is("Mobs too") && !(e instanceof LivingEntity)) continue;
			if (e.isInvisible() || Speed.hidden(e) || !view.isVisible(e.getBoundingBox())) continue;
			if (e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) continue;
			AABB box = e.getBoundingBox().move(e.getPosition(part).subtract(e.position()));
			var colour = e == mc.crosshairPickEntity ? BOX_AIMED : BOX_COLOUR;
			if (line > 0) Gizmos.cuboid(box, GizmoStyle.stroke(colour.argb(line), thick));
			if (fill > 0) Gizmos.cuboid(box, GizmoStyle.fill(colour.argb(fill)));
			if (!(e instanceof LivingEntity)) continue;
			Vec3 eyes = e.getEyePosition(part);
			int extra = BOX_EXTRA.argb(1);
			if (BOX_EYES.is("Show")) {
				Vec3[] c = { new Vec3(box.minX, eyes.y, box.minZ), new Vec3(box.maxX, eyes.y, box.minZ), new Vec3(box.maxX, eyes.y, box.maxZ), new Vec3(box.minX, eyes.y, box.maxZ) };
				for (int i = 0; i < 4; i++) Gizmos.line(c[i], c[(i + 1) % 4], extra, thick);
			}
			if (BOX_LOOK.is("Show")) Gizmos.line(eyes, eyes.add(e.getViewVector(part).scale(2)), extra, thick);
		}
	}

	// ---- shields ----

	/** Which row of the tint picture a held shield gets; 0 for none. */
	public static int shield(LivingEntity e, ItemStack stack) {
		if (!SHIELD.on || e == null) return 0;
		boolean me = e == Minecraft.getInstance().player;
		if (!me && SHIELD_WHO.is("You")) return 0;
		if (me && ((Player) e).getCooldowns().isOnCooldown(stack)) return DOWN;
		if (e.isUsingItem() && ItemStack.isSameItem(e.getUseItem(), stack)) return e.getItemBlockingWith() != null && !SHIELD_SHOW.is("Disabled") ? UP : 0;
		return !me && e.tickCount < disabled.getOrDefault(e, 0) ? DOWN : 0;
	}

	/** How visible a held shield is, from 0 to 1. */
	public static float shieldAlpha(LivingEntity e) {
		return SHIELD.on && e != null && (e == Minecraft.getInstance().player || SHIELD_WHO.is("Everyone")) ? SHIELD_ALPHA.get() / 100 : 1;
	}

	/** Servers don't say whose shield is disabled, but everyone nearby hears it break. An axe disables it for 5 seconds. */
	public static void shieldBroke(double x, double y, double z) {
		Minecraft mc = Minecraft.getInstance();
		if (!SHIELD.on || mc.level == null) return;
		LivingEntity nearest = null;
		double best = 1;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof LivingEntity l) || l == mc.player || !blocks(l.getMainHandItem()) && !blocks(l.getOffhandItem())) continue;
			double far = l.distanceToSqr(x, y, z);
			if (far >= best) continue;
			best = far;
			nearest = l;
		}
		if (nearest != null) disabled.put(nearest, nearest.tickCount + 100);
	}

	private static boolean blocks(ItemStack stack) {
		return stack.has(DataComponents.BLOCKS_ATTACKS);
	}
}
