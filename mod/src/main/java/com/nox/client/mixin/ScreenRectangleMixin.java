package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.nox.client.Nox;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2fc;
import org.joml.Vector2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Minecraft decides from these edges what has to be drawn on top of what, but makes them a bit too small for things
 * between its own GUI pixels, as Nox's are. Only changed while Nox draws, which never turns anything.
 */
@Mixin(ScreenRectangle.class)
abstract class ScreenRectangleMixin {
	@ModifyReturnValue(method = "transformMaxBounds", at = @At("RETURN"))
	private ScreenRectangle nox$whole(ScreenRectangle normal, @Local(argsOnly = true) Matrix3x2fc pose) {
		if (!Nox.drawing) return normal;
		ScreenRectangle me = (ScreenRectangle) (Object) this;
		Vector2f a = pose.transformPosition(me.left(), me.top(), new Vector2f()), b = pose.transformPosition(me.right(), me.bottom(), new Vector2f());
		// Filled rectangles come with their corners the other way round.
		int x = Mth.floor(Math.min(a.x, b.x) + 0.001f), y = Mth.floor(Math.min(a.y, b.y) + 0.001f);
		return new ScreenRectangle(x, y, Mth.ceil(Math.max(a.x, b.x) - 0.001f) - x, Mth.ceil(Math.max(a.y, b.y) - 0.001f) - y);
	}
}
