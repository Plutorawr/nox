package com.nox.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
	/** The field of view as it's drawn right now, with zoom and speed effects. */
	@Invoker("getFov")
	float nox$fov(Camera camera, float part, boolean world);
}
