package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nox.client.Pvp;
import net.minecraft.client.player.KeyboardInput;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(KeyboardInput.class)
abstract class KeyboardInputMixin {
	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z", ordinal = 0),
		slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;keySprint:Lnet/minecraft/client/KeyMapping;", opcode = Opcodes.GETFIELD)))
	private boolean nox$sprint(boolean down) {
		return Pvp.sprintKey(down);
	}
}
