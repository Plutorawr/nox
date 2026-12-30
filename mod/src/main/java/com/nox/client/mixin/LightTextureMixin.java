package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nox.client.World;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LightTexture.class)
abstract class LightTextureMixin {
	@Shadow private boolean updateLightTexture;

	@Inject(method = "updateLightTexture", at = @At("HEAD"))
	private void nox$refresh(CallbackInfo ci) {
		if (World.brightnessChanged()) updateLightTexture = true;
	}

	@ModifyExpressionValue(method = "updateLightTexture", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;", ordinal = 0),
		slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;gamma()Lnet/minecraft/client/OptionInstance;")))
	private Object nox$gamma(Object gamma) {
		return World.brightness(gamma);
	}
}
