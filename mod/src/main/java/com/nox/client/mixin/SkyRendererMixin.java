package com.nox.client.mixin;

import com.nox.client.World;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.SkyRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void nox$sky(ClientLevel level, float part, Camera camera, SkyRenderState sky, CallbackInfo ci) {
		World.sky(sky);
	}

	@Inject(method = { "renderSun", "renderMoon" }, at = @At("HEAD"), cancellable = true)
	private void nox$sun(CallbackInfo ci) {
		if (World.sunHidden()) ci.cancel();
	}
}
