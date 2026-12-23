package com.nox.client.mixin;

import com.nox.client.Speed;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	/** Everything blocks and biomes give off by themselves starts here: torches, leaves, spores, drips, portals. */
	@Inject(method = "animateTick", at = @At("HEAD"))
	private void nox$scenery(CallbackInfo ci) {
		Speed.scenery = true;
	}

	@Inject(method = "animateTick", at = @At("RETURN"))
	private void nox$sceneryDone(CallbackInfo ci) {
		Speed.scenery = false;
	}
}
