package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nox.client.Pvp;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
	/** F3+B switches Nox's Hitboxes instead of the game's own. */
	@WrapOperation(method = "handleDebugKeys", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;toggleStatus(Lnet/minecraft/resources/Identifier;)Z"))
	private boolean nox$hitboxes(DebugScreenEntryList list, Identifier what, Operation<Boolean> normal) {
		return what.equals(DebugScreenEntries.ENTITY_HITBOXES) ? Pvp.toggleBoxes(list) : normal.call(list, what);
	}
}
