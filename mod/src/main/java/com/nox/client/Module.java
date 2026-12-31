package com.nox.client;

import java.util.List;

/** Something that can be switched on in the menu. Switched off, it changes nothing. */
public final class Module {
	public final String id, name;
	public List<Setting> settings;
	public boolean on;
	/** Where the player moved a HUD module to, as a part of the free space (0 = left/top, 1 = right/bottom). */
	public float x, y;
	/** Otherwise it's where Hud puts it. */
	public boolean moved;
	/** What's behind it on the HUD. */
	public Back back;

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

	Module on(Back back) {
		this.back = back;
		settings = java.util.stream.Stream.concat(settings.stream(), back.settings().stream()).toList();
		return this;
	}

	void move(double x, double y) {
		this.x = (float) Math.clamp(x, 0, 1);
		this.y = (float) Math.clamp(y, 0, 1);
		moved = true;
	}
}
