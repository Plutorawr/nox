package com.nox.client.mixin;

import com.nox.client.Modules;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
	@Shadow @Final private RandomSource random;

	@Shadow
	public abstract void add(Particle particle);

	@Shadow
	private Particle makeParticle(ParticleOptions kind, double x, double y, double z, double dx, double dy, double dz) {
		return null;
	}

	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void nox$fewer(Particle particle, CallbackInfo ci) {
		if (Modules.PARTICLES.on && particle instanceof SingleQuadParticle && random.nextFloat() * 100 >= Modules.PARTICLE_AMOUNT.get()) ci.cancel();
	}

	@Inject(method = "createParticle", at = @At("RETURN"))
	private void nox$more(ParticleOptions kind, double x, double y, double z, double dx, double dy, double dz, CallbackInfoReturnable<Particle> ci) {
		if (!Modules.PARTICLES.on || !(ci.getReturnValue() instanceof SingleQuadParticle) || kind.getType() == ParticleTypes.BLOCK_MARKER) return;
		float extra = Modules.PARTICLE_AMOUNT.get() / 100 - 1;
		for (; extra > 0; extra--) {
			if (random.nextFloat() >= extra) return;
			Particle p = makeParticle(kind, x + (random.nextFloat() - 0.5) * 0.3, y + (random.nextFloat() - 0.5) * 0.3, z + (random.nextFloat() - 0.5) * 0.3, dx, dy, dz);
			if (p != null) add(p);
		}
	}
}
