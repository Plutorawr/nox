package com.nox.client.mixin;

import com.nox.client.Modules;
import com.nox.client.Speed;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
	@Shadow @Final private RandomSource random;
	@Shadow @Final private Map<ParticleRenderType, ParticleGroup<?>> particles;
	@Unique private int nox$alive;

	@Shadow
	public abstract void add(Particle particle);

	@Shadow
	private Particle makeParticle(ParticleOptions kind, double x, double y, double z, double dx, double dy, double dz) {
		return null;
	}

	@Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
	private void nox$calm(ParticleOptions kind, double x, double y, double z, double dx, double dy, double dz, CallbackInfoReturnable<Particle> ci) {
		if (Speed.hidden(kind)) ci.setReturnValue(null);
	}

	@Inject(method = "tick", at = @At("RETURN"))
	private void nox$count(CallbackInfo ci) {
		nox$alive = 0;
		for (ParticleGroup<?> g : particles.values()) nox$alive += g.size();
	}

	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void nox$limit(Particle particle, CallbackInfo ci) {
		if (Speed.crowded(nox$alive, random.nextFloat())) ci.cancel();
		else nox$alive++;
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
