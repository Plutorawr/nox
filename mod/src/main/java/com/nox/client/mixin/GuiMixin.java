package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.nox.client.Hud;
import com.nox.client.Modules;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class GuiMixin {
	@Shadow @Final private Minecraft minecraft;

	@Inject(method = "render", at = @At("TAIL"))
	private void nox$hud(GuiGraphics g, DeltaTracker time, CallbackInfo ci) {
		if (!minecraft.options.hideGui) Hud.render(g);
	}

	@WrapOperation(method = "renderEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
	private void nox$effectBack(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, Operation<Void> normal) {
		if (!Modules.EFFECTS.on || !Hud.effectBack(g, x, y, w, h)) normal.call(g, pipeline, sprite, x, y, w, h);
	}

	/** The icon moves up as far as the box's edge allows, to make room for its timer. */
	@WrapOperation(method = "renderEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
	private void nox$effect(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, int colour, Operation<Void> normal, @Local MobEffectInstance effect) {
		boolean timer = Modules.EFFECTS.on;
		normal.call(g, pipeline, sprite, x, timer ? y - 1 : y, w, h, colour);
		if (timer) Hud.effect(g, x - 3, y - 3, effect);
	}

	@Inject(method = "renderFood", at = @At("TAIL"))
	private void nox$saturation(GuiGraphics g, Player player, int y, int right, CallbackInfo ci) {
		if (Modules.FOOD.on) Hud.saturation(g, player.getFoodData().getSaturationLevel(), right, y);
	}

	@WrapOperation(method = "renderCrosshair", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V", ordinal = 0))
	private void nox$crosshair(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, Operation<Void> normal) {
		if (Modules.CROSSHAIR.on) Hud.crosshair(g);
		else normal.call(g, pipeline, sprite, x, y, w, h);
	}
}
