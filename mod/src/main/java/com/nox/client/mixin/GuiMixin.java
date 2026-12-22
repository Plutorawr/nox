package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.nox.client.Hud;
import com.nox.client.Modules;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class GuiMixin {
	@Shadow @Final private Minecraft minecraft;

	@Shadow
	private void renderCrosshair(GuiGraphics g, DeltaTracker time) {}

	@Inject(method = "render", at = @At("TAIL"))
	private void nox$hud(GuiGraphics g, DeltaTracker time, CallbackInfo ci) {
		if (!minecraft.options.hideGui) Hud.render(g);
		else if (Modules.CLEAN.on && Modules.CLEAN_CROSS.is("Keep")) renderCrosshair(g, time);
	}

	@WrapOperation(method = "renderCrosshair", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V", ordinal = 0))
	private void nox$crosshair(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, Operation<Void> normal) {
		if (Modules.CROSSHAIR.on) Hud.crosshair(g);
		else normal.call(g, pipeline, sprite, x, y, w, h);
	}
}
