package com.nox.client.mixin;

import com.nox.client.Freecam;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While the view is away, a click would hit what the player faces, which can't be seen. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void nox$attack(CallbackInfoReturnable<Boolean> ci) {
		if (Freecam.active()) ci.setReturnValue(false);
	}

	@ModifyVariable(method = "continueAttack", at = @At("HEAD"), argsOnly = true)
	private boolean nox$mine(boolean down) {
		return down && !Freecam.active();
	}

	@Inject(method = { "startUseItem", "pickBlock" }, at = @At("HEAD"), cancellable = true)
	private void nox$use(CallbackInfo ci) {
		if (Freecam.active()) ci.cancel();
	}
}
