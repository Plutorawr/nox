package com.nox.client;

import java.util.List;

/** Something that can be switched on in the menu. Switched off, it changes nothing. */
public final class Module {
	public final String id, name;
	public final List<Setting> settings;
	public boolean on;
	/** Where a HUD module sits, as a part of the free space (0 = left/top, 1 = right/bottom). */
	public float x, y;

	Module(String id, String name, Setting... settings) {
		this.id = id;
		this.name = name;
		this.settings = List.of(settings);
	}

	/** A button in the settings that shows the effect while the menu is open. */
	public String tryLabel;

	Module tried(String label) {
		tryLabel = label;
		return this;
	}

	/** On from the start, until the player switches it off. */
	Module standard() {
		on = true;
		return this;
	}

	Module at(float x, float y) {
		this.x = x;
		this.y = y;
		return this;
	}
}
