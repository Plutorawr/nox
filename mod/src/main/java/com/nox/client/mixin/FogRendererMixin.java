package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.nox.client.World;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
abstract class FogRendererMixin {
	// Under water and in lava the normal fog stays, unless it's hidden: then the camera says it's in air.
	@Inject(method = "setupFog", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/fog/FogData;renderDistanceEnd:F", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
	private void nox$fog(CallbackInfoReturnable<Vector4f> ci, @Local(argsOnly = true) Camera camera, @Local FogData fog, @Local(argsOnly = true) int chunks) {
		if (camera.getFluidInCamera() == FogType.NONE) World.fog(fog, chunks * 16, camera.entity());
	}

	@ModifyReturnValue(method = "computeFogColor", at = @At("RETURN"))
	private Vector4f nox$colour(Vector4f normal, @Local(argsOnly = true) Camera camera) {
		return camera.getFluidInCamera() == FogType.NONE ? World.fogColour(normal) : normal;
	}
}
