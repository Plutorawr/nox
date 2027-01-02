package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.nox.client.Pvp;
import com.nox.client.ShieldTint;
import net.minecraft.client.renderer.item.SpecialModelWrapper;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SpecialModelWrapper.class)
abstract class SpecialModelWrapperMixin {
	@WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/special/SpecialModelRenderer;extractArgument(Lnet/minecraft/world/item/ItemStack;)Ljava/lang/Object;"))
	private Object nox$shield(SpecialModelRenderer<?> renderer, ItemStack stack, Operation<Object> normal, @Local(argsOnly = true) ItemDisplayContext where, @Local(argsOnly = true) ItemOwner owner) {
		Object from = normal.call(renderer, stack);
		if (!(renderer instanceof ShieldSpecialRenderer) || owner == null || !(from instanceof DataComponentMap map)) return from;
		boolean held = where.firstPerson() || where == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || where == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
		int row = held ? Pvp.shield(owner.asLivingEntity(), stack) : 0;
		float alpha = held ? Pvp.shieldAlpha(owner.asLivingEntity()) : 1;
		return row == 0 && alpha == 1 ? from : new ShieldTint(map, row, alpha);
	}
}
