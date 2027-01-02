package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.nox.client.ShieldTint;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BannerRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A shield with a banner's pattern is drawn here. */
@Mixin(BannerRenderer.class)
abstract class BannerRendererMixin {
	private static final String MODEL = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V";

	@WrapOperation(method = { "submitPatterns", "submitPatternLayer" }, at = @At(value = "INVOKE", target = MODEL))
	private static void nox$seen(SubmitNodeCollector to, Model<?> model, Object state, PoseStack pose, RenderType type, int light, int overlay, int colour, TextureAtlasSprite sprite, int outline, ModelFeatureRenderer.CrumblingOverlay crumbling, Operation<Void> draw) {
		if (ShieldTint.drawing < 1 && type != RenderTypes.entityGlint()) {
			type = RenderTypes.entityTranslucent(sprite.atlasLocation());
			colour = ShieldTint.seen(colour);
		}
		draw.call(to, model, state, pose, type, light, overlay, colour, sprite, outline, crumbling);
	}
}
