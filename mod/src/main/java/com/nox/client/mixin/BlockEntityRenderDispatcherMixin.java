package com.nox.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.nox.client.Speed;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockEntityRenderDispatcherMixin {
	@Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true)
	private void nox$far(CallbackInfoReturnable<Object> ci, @Local(argsOnly = true) BlockEntity block) {
		if (Speed.hidden(block)) ci.setReturnValue(null);
	}
}
