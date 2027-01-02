package com.nox.client.mixin;

import com.nox.client.Pvp;
import com.nox.client.Waypoints;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	// Here it's certain that it's this player. Also reached where there's no death screen.
	@Inject(method = "handlePlayerCombatKill", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;shouldShowDeathScreen()Z"))
	private void nox$died(ClientboundPlayerCombatKillPacket died, CallbackInfo ci) {
		Waypoints.died();
	}

	@Inject(method = "handleSoundEvent", at = @At("TAIL"))
	private void nox$shield(ClientboundSoundPacket sound, CallbackInfo ci) {
		if (sound.getSound().value().location().equals(SoundEvents.SHIELD_BREAK.value().location())) Pvp.shieldBroke(sound.getX(), sound.getY(), sound.getZ());
	}
}
