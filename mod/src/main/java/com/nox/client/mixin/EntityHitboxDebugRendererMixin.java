package com.nox.client.mixin;

import com.nox.client.Modules;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityHitboxDebugRenderer.class)
abstract class EntityHitboxDebugRendererMixin {
	/** With Hitboxes on, F3+B would draw a second box over ours. */
	@Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true)
	private void nox$ownBoxes(CallbackInfo ci) {
		if (Modules.BOXES.on) ci.cancel();
	}
}
