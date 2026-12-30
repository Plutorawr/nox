package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nox.client.Pvp;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
	@ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;", ordinal = 0),
		slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;sprintWindow()Lnet/minecraft/client/OptionInstance;")))
	private Object nox$doubleTap(Object ticks) {
		return Pvp.doubleTap(ticks);
	}
}
