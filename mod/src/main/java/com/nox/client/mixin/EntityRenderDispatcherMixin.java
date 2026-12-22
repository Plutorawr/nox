package com.nox.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.nox.client.Speed;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
abstract class EntityRenderDispatcherMixin {
	@Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
	private void nox$far(CallbackInfoReturnable<Boolean> ci, @Local(argsOnly = true) Entity entity) {
		if (Speed.hidden(entity)) ci.setReturnValue(false);
	}
}
