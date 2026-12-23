package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.audio.Library;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft asks "are the speakers still connected?" on the game thread every tick. That question can get
 * stuck behind its own once-a-second list of sound devices, freezing the game for up to 150 ms.
 * Here the question is asked in the background, twice a second, and the game thread reads the last answer.
 */
@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
	@Unique private final AtomicBoolean nox$asking = new AtomicBoolean();
	@Unique private volatile boolean nox$lost;
	@Unique private volatile int nox$engine;
	@Unique private long nox$asked;

	@WrapOperation(method = "shouldChangeDevice", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/audio/Library;isCurrentDeviceDisconnected()Z"))
	private boolean nox$ask(Library library, Operation<Boolean> check) {
		long now = Util.getMillis();
		if (now - nox$asked >= 500 && nox$asking.compareAndSet(false, true)) {
			nox$asked = now;
			int engine = nox$engine;
			Util.ioPool().execute(() -> {
				try {
					boolean lost = check.call(library);
					if (engine == nox$engine) nox$lost = lost; // an answer about speakers already replaced doesn't count
				} finally {
					nox$asking.set(false);
				}
			});
		}
		return nox$lost;
	}

	@Inject(method = "reload", at = @At("HEAD"))
	private void nox$restart(CallbackInfo ci) {
		nox$engine++;
		nox$lost = false;
	}

	@Inject(method = "reload", at = @At("RETURN"))
	private void nox$ready(CallbackInfo ci) {
		nox$engine++;
		nox$lost = false;
	}
}
