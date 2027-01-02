package com.nox.client.mixin;

import com.nox.client.Pvp;
import com.nox.client.Waypoints;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.debug.DebugRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DebugRenderer.class)
abstract class DebugRendererMixin {
	@Inject(method = "emitGizmos", at = @At("TAIL"))
	private void nox$boxes(Frustum view, double x, double y, double z, float part, CallbackInfo ci) {
		Pvp.boxes(view, part);
		Waypoints.blocks(view);
	}
}
