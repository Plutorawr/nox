package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.nox.client.Freecam;
import com.nox.client.View;
import com.nox.client.World;
import net.minecraft.client.Camera;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraMixin {
	@Shadow private boolean detached;

	@Shadow protected abstract void setRotation(float yaw, float pitch);

	@Shadow protected abstract void setPosition(Vec3 to);

	@Inject(method = "setup", at = @At("TAIL"))
	private void nox$fly(CallbackInfo ci) {
		if (!Freecam.active()) return;
		// Detached, as in third person, so the player is drawn too.
		detached = true;
		setRotation(Freecam.yaw(), Freecam.pitch());
		setPosition(Freecam.position());
	}

	@ModifyReturnValue(method = "getFluidInCamera", at = @At("RETURN"))
	private FogType nox$clear(FogType in) {
		return World.without(in) ? FogType.NONE : in;
	}

	@ModifyExpressionValue(method = "getNearPlane", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;", ordinal = 0),
		slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;fov()Lnet/minecraft/client/OptionInstance;")))
	private Object nox$fov(Object fov) {
		return View.fovSetting(fov);
	}
}
