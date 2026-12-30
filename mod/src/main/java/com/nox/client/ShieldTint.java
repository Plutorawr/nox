package com.nox.client;

import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;

import java.util.Set;

/** What a shield is drawn from, together with its tint: the drawing happens later, when the holder isn't known any more. */
public record ShieldTint(DataComponentMap shield, int row) implements DataComponentMap {
	@Override
	public <T> T get(DataComponentType<? extends T> type) {
		return shield.get(type);
	}

	@Override
	public Set<DataComponentType<?>> keySet() {
		return shield.keySet();
	}
}
