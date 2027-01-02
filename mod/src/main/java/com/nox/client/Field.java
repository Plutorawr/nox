package com.nox.client;

import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

/** One line of text being typed. */
final class Field {
	String text;
	/** At first all of it is selected, so typing replaces it. */
	private boolean all = true;
	private final boolean number;

	Field(String text) {
		this(text, false);
	}

	/** With `number` only a whole number can be typed. */
	Field(String text, boolean number) {
		this.text = text;
		this.number = number;
	}

	void select() {
		all = true;
	}

	void typed(CharacterEvent e) {
		if (!e.isAllowedChatCharacter()) return;
		String c = e.codepointAsString();
		if (number && !c.matches("[0-9]") && !(c.equals("-") && (all || text.isEmpty()))) return;
		if (all) text = "";
		all = false;
		if (text.length() < (number ? 9 : 24)) text += c;
	}

	/** True if the key was for the text. */
	boolean key(KeyEvent e) {
		if (e.key() != GLFW.GLFW_KEY_BACKSPACE) return false;
		boolean word = all || (e.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
		text = word || text.isEmpty() ? "" : text.substring(0, text.offsetByCodePoints(text.length(), -1));
		all = false;
		return true;
	}

	void draw(Draw d, int x, int baseline) {
		draw(d, x, baseline, Draw.Type.TEXT, true);
	}

	void draw(Draw d, int x, int baseline, Draw.Type type, boolean active) {
		int w = d.textWidth(text, type);
		if (active && all) d.fill(x - d.px(2), baseline - d.px(14), w + d.px(4), d.px(19), Draw.alpha(Draw.ACCENT, 0.45f));
		d.text(text, x, baseline, Draw.TEXT, type);
		if (active && !all && System.currentTimeMillis() / 530 % 2 == 0) d.fill(x + w + d.px(1), baseline - d.px(14), Math.max(1, d.px(1.5)), d.px(18), Draw.TEXT);
	}
}
