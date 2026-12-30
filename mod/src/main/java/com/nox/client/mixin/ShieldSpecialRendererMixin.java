package com.nox.client.mixin;

import com.nox.client.ShieldTint;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponentMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ShieldSpecialRenderer.class)
abstract class ShieldSpecialRendererMixin {
	@ModifyVariable(method = "submit(Lnet/minecraft/core/component/DataComponentMap;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IIZI)V", at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private int nox$tint(int overlay, DataComponentMap shield) {
		return shield instanceof ShieldTint t ? OverlayTexture.pack(0, t.row()) : overlay;
	}
}
