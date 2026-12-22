package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.nox.client.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	/** Only how your own arm looks. Attack speed is decided by the server and doesn't change. */
	@ModifyReturnValue(method = "getCurrentSwingDuration", at = @At("RETURN"))
	private int nox$swing(int ticks) {
		if (!Modules.SWING.on || (Object) this != Minecraft.getInstance().player) return ticks;
		return Math.max(1, Math.round(ticks * 100 / Modules.SWING_SPEED.get()));
	}
}
