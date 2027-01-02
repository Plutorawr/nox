package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.nox.client.ShieldTint;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.component.DataComponentMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShieldSpecialRenderer.class)
abstract class ShieldSpecialRendererMixin {
	private static final String SUBMIT = "submit(Lnet/minecraft/core/component/DataComponentMap;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IIZI)V";

	@Inject(method = SUBMIT, at = @At("HEAD"), cancellable = true)
	private void nox$alpha(DataComponentMap shield, net.minecraft.world.item.ItemDisplayContext where, PoseStack pose, SubmitNodeCollector to, int light, int overlay, boolean foil, int outline, CallbackInfo ci) {
		ShieldTint.drawing = shield instanceof ShieldTint t ? t.alpha() : 1;
		if (ShieldTint.drawing == 0) {
			ShieldTint.drawing = 1;
			ci.cancel();
		}
	}

	@Inject(method = SUBMIT, at = @At("RETURN"))
	private void nox$done(CallbackInfo ci) {
		ShieldTint.drawing = 1;
	}

	@ModifyVariable(method = SUBMIT, at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private int nox$tint(int overlay, DataComponentMap shield) {
		return shield instanceof ShieldTint t && t.row() > 0 ? OverlayTexture.pack(0, t.row()) : overlay;
	}

	@WrapOperation(method = SUBMIT, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModelPart(Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ZZILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;I)V"))
	private void nox$part(SubmitNodeCollector to, ModelPart part, PoseStack pose, RenderType type, int light, int overlay, TextureAtlasSprite sprite, boolean sheeted, boolean foil, int colour, ModelFeatureRenderer.CrumblingOverlay crumbling, int outline, Operation<Void> draw) {
		if (ShieldTint.drawing < 1) {
			type = RenderTypes.entityTranslucent(sprite.atlasLocation());
			colour = ShieldTint.seen(colour);
		}
		draw.call(to, part, pose, type, light, overlay, sprite, sheeted, foil, colour, crumbling, outline);
	}
}
