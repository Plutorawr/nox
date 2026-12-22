package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.nox.client.World;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientLevel.ClientLevelData.class)
abstract class ClientLevelDataMixin {
	@ModifyReturnValue(method = "getDayTime", at = @At("RETURN"))
	private long nox$time(long real) {
		return World.time(real);
	}
}
