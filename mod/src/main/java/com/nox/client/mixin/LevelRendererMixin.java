package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nox.client.Freecam;
import com.nox.client.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.BlockOutlineRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	/** Inside a block nothing around it would be drawn. For spectators the game looks further by itself. */
	@ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isSpectator()Z"))
	private boolean nox$through(boolean spectator) {
		return spectator || Freecam.active();
	}

	@WrapOperation(method = "renderBlockOutline", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;DDDLnet/minecraft/client/renderer/state/BlockOutlineRenderState;IF)V", ordinal = 1))
	private void nox$outline(LevelRenderer self, PoseStack pose, VertexConsumer lines, double x, double y, double z, BlockOutlineRenderState block, int colour, float width, Operation<Void> draw) {
		if (Modules.OUTLINE.on) {
			colour = Modules.OUTLINE_COLOUR.argb(1);
			width = Modules.OUTLINE_WIDTH.get() * Math.max(1, Minecraft.getInstance().getWindow().getHeight() / 720f);
		}
		draw.call(self, pose, lines, x, y, z, block, colour, width);
	}
}
