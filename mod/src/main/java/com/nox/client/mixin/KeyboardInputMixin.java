package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nox.client.Freecam;
import com.nox.client.Pvp;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
abstract class KeyboardInputMixin extends ClientInput {
	/** The keys move the view meanwhile. */
	@Inject(method = "tick", at = @At("TAIL"))
	private void nox$stand(CallbackInfo ci) {
		if (!Freecam.active()) return;
		keyPresses = Input.EMPTY;
		moveVector = Vec2.ZERO;
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z", ordinal = 0),
		slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;keySprint:Lnet/minecraft/client/KeyMapping;", opcode = Opcodes.GETFIELD)))
	private boolean nox$sprint(boolean down) {
		return Pvp.sprintKey(down);
	}
}
