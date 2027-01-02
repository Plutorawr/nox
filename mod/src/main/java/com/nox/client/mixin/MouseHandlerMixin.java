package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.nox.client.Freecam;
import com.nox.client.Hud;
import com.nox.client.View;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
	@Shadow @Final private Minecraft minecraft;

	@Inject(method = "onButton", at = @At("HEAD"))
	private void nox$countClicks(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
		if (action == 1 && button.button() < 2 && minecraft.screen == null) Hud.clicked(button.button());
	}

	@WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
	private void nox$turn(LocalPlayer player, double x, double y, Operation<Void> turn, @Local(argsOnly = true) double seconds) {
		double[] t = View.turn(x, y, seconds);
		if (Freecam.active()) Freecam.turn(t[0], t[1]);
		else turn.call(player, t[0], t[1]);
	}
}
