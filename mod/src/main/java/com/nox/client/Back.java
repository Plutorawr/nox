package com.nox.client;

import com.nox.client.Setting.Choice;
import com.nox.client.Setting.Colour;
import com.nox.client.Setting.Range;

import java.util.ArrayList;
import java.util.List;

/** What's behind something on the HUD: a box in any colour, nothing, or for some things Minecraft's own picture. */
public final class Back {
	private final Choice kind;
	private final Range strength;
	private final Colour colour = new Colour("backcolour", "Background colour", 0x07070A, 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0xFF5C5C);
	private final Range corners;

	/** With `own`, the name of Minecraft's picture, that one is used until the player picks another. */
	Back(String own, double start) {
		kind = own == null ? null : new Choice("back", "Background", own, own, "Box", "None");
		strength = new Range("backamt", own == null ? "Background" : "Box strength", 0, 100, 1, start, v -> v == 0 ? "None" : Math.round(v) + "%");
		corners = new Range("round", "Corners", 0, 18, 1, 5, v -> String.valueOf(Math.round(v)));
		if (own != null) strength.when(() -> kind.is("Box"));
		colour.when(this::box);
		corners.when(this::box);
	}

	private boolean box() {
		return (kind == null || kind.is("Box")) && strength.get() > 0;
	}

	/** Minecraft's own picture is wanted. */
	boolean own() {
		return kind != null && !kind.is("Box") && !kind.is("None");
	}

	List<Setting> settings() {
		List<Setting> out = new ArrayList<>(List.of(strength, colour, corners));
		if (kind != null) out.addFirst(kind);
		return out;
	}

	int argb() {
		return box() ? colour.argb(strength.get() / 100) : 0;
	}

	int corner(Draw d, float scale) {
		return d.px(corners.get() * scale);
	}

	void draw(Draw d, int x, int y, int w, int h) {
		if (box()) d.round(x, y, w, h, corner(d, 1), argb());
	}
}
