package com.nox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.nox.client.Modules;
import com.nox.client.World;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Level.class)
abstract class LevelMixin {
	@Shadow protected float rainLevel;
	@Shadow protected float thunderLevel;

	@Shadow
	public abstract boolean canHaveWeather();

	private boolean nox$changed() {
		return Modules.WEATHER.on && (Object) this instanceof ClientLevel && canHaveWeather();
	}

	@ModifyReturnValue(method = "getRainLevel", at = @At("RETURN"))
	private float nox$rain(float real) {
		return nox$changed() ? World.rain() : real;
	}

	@ModifyReturnValue(method = "getThunderLevel", at = @At("RETURN"))
	private float nox$thunder(float real) {
		return nox$changed() ? World.thunder() : real;
	}

	// The game's rules keep using the real weather: only the picture changes.
	@ModifyReturnValue(method = "isRaining", at = @At("RETURN"))
	private boolean nox$reallyRaining(boolean shown) {
		return nox$changed() ? rainLevel > 0.2f : shown;
	}

	@ModifyReturnValue(method = "isThundering", at = @At("RETURN"))
	private boolean nox$reallyThundering(boolean shown) {
		return nox$changed() ? thunderLevel * rainLevel > 0.9f : shown;
	}
}
