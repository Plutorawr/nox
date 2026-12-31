package com.nox.client;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleFunction;

/** One control of a module: a slider, a choice between words, or a colour. */
public abstract sealed class Setting {
	public final String key, label;
	private BooleanSupplier useful = () -> true;

	Setting(String key, String label) {
		this.key = key;
		this.label = label;
	}

	/** Only in the menu while this is true. */
	void when(BooleanSupplier useful) {
		this.useful = useful;
	}

	boolean useful() {
		return useful.getAsBoolean();
	}

	/** The value as saved in the settings file. */
	abstract Object save();

	abstract void load(com.google.gson.JsonElement value);

	public static final class Range extends Setting {
		public final double min, max, step;
		public final DoubleFunction<String> format;
		private double value;

		Range(String key, String label, double min, double max, double step, double start, DoubleFunction<String> format) {
			super(key, label);
			this.min = min;
			this.max = max;
			this.step = step;
			this.format = format;
			value = start;
		}

		public float get() {
			return (float) value;
		}

		public void set(double v) {
			double stepped = min + Math.round((v - min) / step) * step;
			value = Math.max(min, Math.min(max, stepped));
		}

		Object save() {
			return value;
		}

		void load(com.google.gson.JsonElement v) {
			double d = v.getAsDouble();
			if (Double.isFinite(d)) set(d);
		}
	}

	public static final class Choice extends Setting {
		public final List<String> options;
		private String value;
		/** Shown on the right of the name, for a choice that leads to a number. */
		java.util.function.Supplier<String> note = () -> "";

		Choice(String key, String label, String start, String... options) {
			super(key, label);
			this.options = List.of(options);
			value = start;
		}

		public String get() {
			return value;
		}

		public boolean is(String option) {
			return value.equals(option);
		}

		public void set(String v) {
			if (options.contains(v)) value = v;
		}

		Object save() {
			return value;
		}

		void load(com.google.gson.JsonElement v) {
			set(v.getAsString());
		}
	}

	/** Ready-made choices, shown as small pictures. Picking one changes other settings, so nothing is saved for it. */
	public static abstract non-sealed class Picks extends Setting {
		final int count;

		Picks(String label, int count) {
			super(null, label);
			this.count = count;
		}

		abstract boolean chosen(int i);

		abstract void pick(int i);

		abstract void draw(Draw d, int i, int x, int y, int w, int h, int argb);

		Object save() {
			return null;
		}

		void load(com.google.gson.JsonElement v) {}
	}

	public static final class Colour extends Setting {
		/** Ready-made colours, as 0xRRGGBB. */
		public final int[] swatches;
		private int value;

		Colour(String key, String label, int... swatches) {
			super(key, label);
			this.swatches = swatches;
			value = swatches[0];
		}

		public int rgb() {
			return value;
		}

		public int argb(float alpha) {
			return Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24 | value;
		}

		public float r() {
			return (value >> 16 & 255) / 255f;
		}

		public float g() {
			return (value >> 8 & 255) / 255f;
		}

		public float b() {
			return (value & 255) / 255f;
		}

		public void set(int rgb) {
			value = rgb & 0xFFFFFF;
		}

		Object save() {
			return String.format("#%06x", value);
		}

		void load(com.google.gson.JsonElement v) {
			set(Integer.parseInt(v.getAsString().substring(1), 16));
		}
	}
}
