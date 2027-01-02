package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.nox.client.Freecam;
import com.nox.client.Glass;
import com.nox.client.Modules;
import com.nox.client.Picture;
import com.nox.client.Pvp;
import com.nox.client.View;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow private float fovModifier;
	@Shadow private float oldFovModifier;

	@Inject(method = "render", at = @At("HEAD"))
	private void nox$frame(DeltaTracker time, boolean world, CallbackInfo ci) {
		View.frame();
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;doEntityOutline()V", shift = At.Shift.AFTER))
	private void nox$picture(DeltaTracker time, boolean world, CallbackInfo ci) {
		Picture.draw();
	}

	@Inject(method = "processBlurEffect", at = @At("HEAD"), cancellable = true)
	private void nox$glass(CallbackInfo ci) {
		if (Glass.draw()) ci.cancel();
	}

	@ModifyExpressionValue(method = { "getFov", "getProjectionMatrixForCulling" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;", ordinal = 0),
		slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;fov()Lnet/minecraft/client/OptionInstance;")))
	private Object nox$fov(Object fov) {
		return View.fovSetting(fov);
	}

	@ModifyReturnValue(method = "getFov", at = @At("RETURN"))
	private float nox$zoom(float fov, Camera camera, float part, boolean world) {
		return world ? View.fov(fov) : fov;
	}

	@Inject(method = "tickFov", at = @At("HEAD"), cancellable = true)
	private void nox$steadyView(CallbackInfo ci) {
		// The spyglass works through the same value, so it keeps working.
		if (!Modules.STEADY_VIEW.on || minecraft.player != null && minecraft.player.isScoping()) return;
		fovModifier = oldFovModifier = 1;
		ci.cancel();
	}

	/** The player's steps and hits don't move a view that's somewhere else. */
	@Inject(method = { "bobView", "bobHurt" }, at = @At("HEAD"), cancellable = true)
	private void nox$still(CallbackInfo ci) {
		if (Freecam.active()) ci.cancel();
	}

	@ModifyReturnValue(method = "shouldRenderBlockOutline", at = @At("RETURN"))
	private boolean nox$aim(boolean shown) {
		return shown && !Freecam.active();
	}

	@ModifyExpressionValue(method = "bobHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
	private Object nox$shake(Object tilt) {
		return Pvp.shake(tilt);
	}

	@ModifyExpressionValue(method = "bobHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getHurtDir()F"))
	private float nox$shakeDirection(float direction) {
		return Pvp.hurtDirection(direction);
	}
}
