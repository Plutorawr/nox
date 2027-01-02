package com.nox.client;

import com.nox.client.Setting.Choice;
import com.nox.client.Setting.Colour;
import com.nox.client.Setting.Range;

import java.util.List;
import java.util.stream.Stream;

/** Every module, its settings and its category. */
public final class Modules {
	private static Range range(String key, String label, double min, double max, double step, double start, String format) {
		return new Range(key, label, min, max, step, start, v -> String.format(java.util.Locale.ROOT, format, v));
	}

	private static Range percent(String key, String label, double min, double max, double start) {
		return range(key, label, min, max, 1, start, "%.0f%%");
	}

	private static String clock(double hour) {
		return String.format(java.util.Locale.ROOT, "%02d:%02d", (int) hour % 24, (int) Math.round(hour % 1 * 60));
	}

	private static Choice shown(String key, String label, String start) {
		return new Choice(key, label, start, "Hide", "Show");
	}

	private static Colour text(String label) {
		return new Colour("text", label, 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0xFFC04D, 0xFF5C5C);
	}

	// ---- PvP ----
	public static final Choice SHAKE_STYLE = new Choice("style", "Style", "Old", "New", "Old");
	public static final Range SHAKE_AMOUNT = percent("shake", "Shake", 0, 200, 100);
	public static final Module SHAKE = new Module("shake", "Hurtcam", SHAKE_STYLE, SHAKE_AMOUNT).tried("Try it");
	public static final Colour HIT_COLOUR = new Colour("colour", "Colour", 0xB9B4FF, 0xFF5C5C, 0xFFFFFF, 0x57E0C2, 0xFFC04D);
	public static final Range HIT_STRENGTH = percent("amt", "Strength", 0, 100, 40);
	public static final Module HIT = new Module("hit", "Damage tint", HIT_COLOUR, HIT_STRENGTH);
	public static final Colour FOOD_COLOUR = new Colour("colour", "Colour", 0xFFC83D, 0xB9B4FF, 0xFFFFFF, 0x57E0C2, 0xFF5C5C);
	public static final Module FOOD = new Module("food", "Saturation", FOOD_COLOUR);
	public static final Choice SPRINT_STATUS = shown("show", "Status", "Show");
	public static final Colour SPRINT_TEXT = text("Text");
	public static final Module SPRINT = new Module("sprint", "Toggle sprint", SPRINT_STATUS, SPRINT_TEXT).on(new Back(null, 0));
	public static final Choice BOX_WHO = new Choice("who", "Around", "All", "Players", "Mobs too", "All");
	public static final Range BOX_WIDTH = range("w", "Thickness", 1, 8, 1, 2, "%.0f");
	public static final Range BOX_LINE = percent("line", "Line strength", 0, 100, 100);
	public static final Range BOX_FILL = percent("fill", "Fill strength", 0, 100, 0);
	public static final Colour BOX_COLOUR = new Colour("colour", "Colour", 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0xFF5C5C, 0xFFC04D);
	public static final Colour BOX_AIMED = new Colour("aimed", "Aimed at", 0xB9B4FF, 0xFFFFFF, 0xFF5C5C, 0x57E0C2, 0xFFC04D);
	public static final Choice BOX_EYES = shown("eyes", "Eye height", "Hide");
	public static final Choice BOX_LOOK = shown("look", "Looking at", "Hide");
	public static final Colour BOX_EXTRA = new Colour("extra", "Eyes and look", 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0xFF5C5C, 0xFFC04D);
	public static final Module BOXES = new Module("boxes", "Hitboxes", BOX_WHO, BOX_WIDTH, BOX_LINE, BOX_FILL, BOX_COLOUR, BOX_AIMED, BOX_EYES, BOX_LOOK, BOX_EXTRA);
	public static final Choice SHIELD_WHO = new Choice("who", "Shields of", "Everyone", "You", "Everyone");
	public static final Choice SHIELD_SHOW = new Choice("show", "Colour when", "Disabled", "Disabled", "Blocking too");
	public static final Range SHIELD_STRENGTH = percent("amt", "Colour strength", 10, 100, 45);
	public static final Colour SHIELD_DOWN = new Colour("down", "Disabled", 0xE8505B, 0xFFFFFF, 0xB9B4FF, 0x000000, 0xFFC04D);
	public static final Colour SHIELD_UP = new Colour("up", "Blocking", 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0x3FA9FF, 0xFFC04D);
	public static final Range SHIELD_ALPHA = percent("alpha", "Shield opacity", 0, 100, 100);
	public static final Module SHIELD = new Module("shield", "Shield status", SHIELD_WHO, SHIELD_ALPHA, SHIELD_SHOW, SHIELD_STRENGTH, SHIELD_DOWN, SHIELD_UP);
	public static final Range WIDE_FOV = range("fov", "Field of view", 30, 170, 1, 130, "%.0f");
	public static final Module WIDE = new Module("wide", "FOV", WIDE_FOV);

	// ---- Hud ----
	public static final Choice EFFECT_LEVEL = shown("level", "Level", "Hide");
	public static final Colour EFFECT_COLOUR = new Colour("colour", "Timer", 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0xFFC04D, 0xFF5C5C);
	public static final Module EFFECTS = new Module("effects", "Status effects", EFFECT_LEVEL, EFFECT_COLOUR).on(new Back("Minecraft", 40));
	public static final Choice ARMOUR_WAY = new Choice("way", "Direction", "Across", "Down", "Across");
	public static final Choice ARMOUR_VALUE = new Choice("value", "Durability", "Bar", "Bar", "Percent", "Points");
	public static final Choice ARMOUR_HELD = shown("held", "Held item", "Hide");
	public static final Range ARMOUR_SIZE = percent("size", "Size", 50, 200, 100);
	public static final Module ARMOUR = new Module("armour", "Armour status", ARMOUR_WAY, ARMOUR_VALUE, ARMOUR_HELD, ARMOUR_SIZE).on(new Back("Hotbar", 40));
	public static final Choice CROSS_LINES = new Choice("lines", "Lines", "Plus", "None", "Plus", "X", "T", "Arrow");
	public static final Range CROSS_SIZE = range("size", "Length", 1, 20, 1, 6, "%.0f");
	public static final Range CROSS_GAP = range("gap", "Gap", 0, 14, 1, 3, "%.0f");
	public static final Range CROSS_LINE = range("line", "Thickness", 1, 8, 1, 2, "%.0f");
	public static final Range CROSS_DOT = new Range("dot", "Dot", 0, 16, 1, 0, v -> v == 0 ? "None" : String.valueOf(Math.round(v)));
	public static final Choice CROSS_FRAME = new Choice("frame", "Frame", "None", "None", "Ring", "Square", "Diamond");
	public static final Range CROSS_ROUND = range("round", "Frame size", 2, 20, 1, 7, "%.0f");
	public static final Range CROSS_ALPHA = percent("alpha", "Strength", 10, 100, 100);
	public static final Choice CROSS_EDGE = shown("edge", "Dark edge", "Hide");
	public static final Colour CROSS_COLOUR = new Colour("colour", "Colour", 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0xFF5C5C, 0xFFC04D);
	public static final Module CROSSHAIR = new Module("cross", "Crosshair", Crosshair.presets(), CROSS_COLOUR, CROSS_ALPHA, CROSS_EDGE, CROSS_LINES, CROSS_SIZE, CROSS_GAP, CROSS_LINE, CROSS_DOT, CROSS_FRAME, CROSS_ROUND);

	public static final Range KEYS_SIZE = percent("size", "Size", 60, 200, 100);
	public static final Choice KEYS_CPS = shown("cps", "Clicks per second", "Show");
	public static final Choice KEYS_MOVE = shown("move", "Movement keys", "Show");
	public static final Choice KEYS_MOUSE = shown("mouse", "Mouse buttons", "Show");
	public static final Choice KEYS_SPACE = shown("space", "Jump", "Show");
	public static final Choice KEYS_SNEAK = shown("sneak", "Sneak", "Hide");
	public static final Choice KEYS_LABELS = new Choice("labels", "Labels", "Letters", "Letters", "Arrows");
	public static final Range KEYS_GAP = range("gap", "Spacing", 0, 12, 1, 4, "%.0f");
	public static final Range KEYS_FADE = range("fade", "Fade", 0, 500, 20, 80, "%.0f ms");
	public static final Choice KEYS_EDGE = shown("edge", "Outline", "Hide");
	public static final Colour KEYS_TEXT = text("Text");
	public static final Colour KEYS_PRESSED = new Colour("down", "Pressed", 0xB9B4FF, 0xFFFFFF, 0x57E0C2, 0xFFC04D, 0xFF5C5C);
	public static final Colour KEYS_PRESSED_TEXT = new Colour("downtext", "Pressed text", 0x0B0B11, 0xFFFFFF, 0xB9B4FF, 0x57E0C2, 0xFF5C5C);
	public static final Module KEYSTROKES = new Module("keys", "Keystrokes", KEYS_SIZE, KEYS_CPS, KEYS_MOVE, KEYS_MOUSE, KEYS_SPACE, KEYS_SNEAK, KEYS_LABELS, KEYS_GAP, KEYS_FADE, KEYS_EDGE, KEYS_TEXT, KEYS_PRESSED, KEYS_PRESSED_TEXT).on(new Back(null, 40));
	public static final Colour FPS_TEXT = text("Text");
	public static final Module FPS = new Module("fps", "FPS counter", FPS_TEXT).on(new Back(null, 35));
	public static final Colour PING_TEXT = text("Text");
	public static final Module PING = new Module("ping", "Ping counter", PING_TEXT).on(new Back(null, 35));
	public static final Choice COORDS_WAY = new Choice("way", "Direction", "Across", "Down", "Across");
	public static final Choice COORDS_FACING = shown("facing", "Facing", "Show");
	public static final Colour COORDS_TEXT = text("Text");
	public static final Module COORDS = new Module("coords", "Coordinates", COORDS_WAY, COORDS_FACING, COORDS_TEXT).on(new Back(null, 35));
	public static final Choice WAY_NAME = new Choice("name", "Name", "Aimed at", "Aimed at", "Always");
	public static final Choice WAY_FAR = shown("far", "Distance", "Show");
	public static final Range WAY_SIZE = percent("size", "Size", 60, 200, 100);
	public static final Range WAY_ALPHA = percent("alpha", "Strength", 20, 100, 100);
	public static final Range WAY_LINE = percent("line", "Block edges", 0, 100, 100);
	public static final Range WAY_FILL = percent("fill", "Block fill", 0, 100, 25);
	public static final Range WAY_DEATHS = new Range("deaths", "Deaths kept", 0, 10, 1, 3, v -> v == 0 ? "None" : String.valueOf(Math.round(v)));
	public static final Module WAYS = new Module("ways", "Waypoints", WAY_DEATHS, WAY_NAME, WAY_FAR, WAY_SIZE, WAY_ALPHA, WAY_LINE, WAY_FILL).on(new Back(null, 0)).standard();
	public static final Choice MAP_CORNER = shown("corner", "Minimap", "Show");
	public static final Range MAP_SIZE = range("size", "Size", 90, 300, 10, 150, "%.0f");
	public static final Range MAP_RANGE = range("range", "Zoom", 16, 128, 8, 48, "%.0f blocks");
	public static final Choice MAP_SHAPE = new Choice("shape", "Shape", "Round", "Round", "Square");
	public static final Choice MAP_TURN = new Choice("turn", "Turns with", "Nothing", "Nothing", "You");
	public static final Choice MAP_WHO = new Choice("who", "Show", "All", "None", "Players", "Mobs too", "All");
	public static final Range MAP_NEAR = range("near", "Within", 8, 128, 8, 64, "%.0f blocks");
	public static final Choice MAP_FACES = new Choice("faces", "Players as", "Heads", "Heads", "Dots");
	public static final Choice MAP_WAYS = shown("ways", "Waypoints", "Show");
	public static final Range MAP_ALPHA = percent("alpha", "Strength", 20, 100, 100);
	public static final Module MAP = new Module("map", "Map", MAP_CORNER, MAP_SIZE, MAP_RANGE, MAP_SHAPE, MAP_TURN, MAP_WHO, MAP_NEAR, MAP_FACES, MAP_WAYS, MAP_ALPHA);

	// ---- Camera and world ----
	public static final Range FREE_SPEED = range("speed", "Speed", 2, 120, 1, 30, "%.0f blocks/s");
	public static final Choice FREE_WAY = new Choice("way", "Forward", "Level", "Level", "Where you look");
	public static final Choice FREE_HIT = new Choice("hit", "When you get hit", "Go back", "Go back", "Stay");
	public static final Module FREECAM = new Module("free", "Freecam", FREE_SPEED, FREE_WAY, FREE_HIT);
	public static final Range SKIES_ALPHA = percent("alpha", "Strength", 10, 100, 100);
	public static final Module SKIES = new Module("skies", "Pack skies", SKIES_ALPHA).standard();
	public static final Range VIVID_AMOUNT = percent("amt", "Saturation", 0, 300, 125);
	public static final Module VIVID = new Module("vivid", "Colour saturation", VIVID_AMOUNT);
	public static final Range GAMMA_AMOUNT = range("amt", "Brightness", 0, 1500, 50, 1000, "%.0f%%");
	public static final Module GAMMA = new Module("gamma", "Gamma", GAMMA_AMOUNT);
	public static final Range TIME_HOUR = new Range("hour", "Hour", 0, 24, 0.25, 18, Modules::clock);
	public static final Module TIME = new Module("time", "Time of day", TIME_HOUR);
	public static final Choice WEATHER_KIND = new Choice("kind", "Weather", "Rain", "Clear", "Rain", "Thunder");
	public static final Module WEATHER = new Module("weather", "Weather", WEATHER_KIND);
	public static final Choice FOG_FAR = new Choice("far", "Distance fog", "Normal", "Custom", "Normal", "Off");
	public static final Choice FOG_WATER = shown("water", "Water fog", "Hide");
	public static final Choice FOG_LAVA = shown("lava", "Lava fog", "Hide");
	public static final Choice FOG_SNOW = shown("snow", "Powder snow fog", "Hide");
	public static final Range FOG_THICK = percent("thick", "Thickness", 0, 100, 45);
	public static final Colour FOG_COLOUR = new Colour("colour", "Colour", 0xDFE6F2, 0xF2B48C, 0xE8A9D8, 0x9FB4FF, 0x7D8A99);
	public static final Module FOG = new Module("fog", "Fog", FOG_WATER, FOG_LAVA, FOG_SNOW, FOG_FAR, FOG_THICK, FOG_COLOUR);
	public static final Colour SKY_COLOUR = new Colour("colour", "Colour", 0x7FA3DC, 0x8B7BFF, 0xFF9EC7, 0xFFB06B, 0x2B3A8C);
	public static final Colour SKY_HORIZON = new Colour("horizon", "Horizon", 0xC9D8EE, 0xFFB0D9, 0x8B7BFF, 0xFFB06B, 0x2B3A8C);
	public static final Choice SKY_STARS = new Choice("stars", "Stars", "Normal", "Normal", "Always", "Never");
	public static final Choice SKY_SUN = shown("sun", "Sun and moon", "Show");
	public static final Module SKY = new Module("sky", "Sky", SKY_COLOUR, SKY_HORIZON, SKY_STARS, SKY_SUN);
	public static final Range GRADE_CONTRAST = percent("con", "Contrast", 50, 150, 110);
	public static final Range GRADE_BRIGHTNESS = percent("bri", "Brightness", 70, 130, 100);
	public static final Range GRADE_TINT = percent("tint", "Tint strength", 0, 100, 0);
	public static final Colour GRADE_COLOUR = new Colour("colour", "Tint", 0xFF9A4D, 0xFF7AB8, 0x8B7BFF, 0x3FA9FF, 0x4DD6A0);
	public static final Module GRADING = new Module("grade", "Grading", GRADE_CONTRAST, GRADE_BRIGHTNESS, GRADE_TINT, GRADE_COLOUR);
	public static final Range OUTLINE_WIDTH = range("w", "Thickness", 1, 6, 1, 3, "%.0f");
	public static final Colour OUTLINE_COLOUR = new Colour("colour", "Colour", 0xFFFFFF, 0xB9B4FF, 0x000000, 0x57E0C2, 0xFFC04D);
	public static final Module OUTLINE = new Module("outline", "Block outline", OUTLINE_WIDTH, OUTLINE_COLOUR);
	public static final Choice BLUR_MODE = new Choice("mode", "Strength", "Auto", "Auto", "Manual");
	public static final Choice BLUR_LOOK = new Choice("look", "Look", "Light", "Light", "Medium", "Strong");
	public static final Range BLUR_STRENGTH = percent("trail", "Manual strength", 1, 100, 20);
	public static final Module BLUR = new Module("blur", "Motion blur", BLUR_MODE, BLUR_LOOK, BLUR_STRENGTH);
	public static final Range ZOOM_AMOUNT = range("amt", "Zoom", 2, 10, 0.5, 4, "%.1f×");
	public static final Choice ZOOM_EASE = new Choice("ease", "Movement", "Smooth", "Instant", "Smooth");
	public static final Module ZOOM = new Module("zoom", "Zoom", ZOOM_AMOUNT, ZOOM_EASE).tried("Hold to try");
	public static final Range CINEMATIC_AMOUNT = percent("amt", "Smoothness", 5, 100, 50);
	public static final Module CINEMATIC = new Module("cine", "Cinematic", CINEMATIC_AMOUNT);
	public static final Module STEADY_VIEW = new Module("fov", "Steady view");
	public static final Range ITEM_X = range("x", "Left / right", -50, 50, 1, 10, "%+.0f");
	public static final Range ITEM_Y = range("y", "Down / up", -50, 50, 1, -10, "%+.0f");
	public static final Range ITEM_SIZE = percent("size", "Size", 40, 150, 75);
	public static final Range ITEM_SWING = percent("swing", "Swing speed", 25, 200, 100);
	public static final Module ITEM = new Module("item", "Held item", ITEM_X, ITEM_Y, ITEM_SIZE, ITEM_SWING).tried("Try it");

	// ---- Performance ----
	public static final Range FAR_DISTANCE = range("dist", "Hide beyond", 8, 64, 4, 32, "%.0f blocks");
	public static final Module FAR_DETAILS = new Module("far", "Far details", FAR_DISTANCE);
	public static final Module FLAT_DROPS = new Module("flat", "Flat drops");
	public static final Range FLAT_DISTANCE = range("dist", "Flat beyond", 8, 64, 4, 16, "%.0f blocks");
	public static final Module FLAT_ITEMS = new Module("hands", "Flat far items", FLAT_DISTANCE).standard();
	public static final Range CALM_LIMIT = range("max", "Most at once", 500, 8000, 500, 2000, "%.0f");
	public static final Module CALM = new Module("calm", "Calm particles", CALM_LIMIT).standard();

	// ---- the menu itself: not in the list, but saved with the rest ----
	public static final Range MENU_DARK = percent("dark", "Darkness", 20, 95, 45);
	public static final Range MENU_BLUR = range("blur", "Blur", 0, 20, 1, 14, "%.0f");
	/** For everything modules show on the HUD; the menu keeps its own letters. */
	public static final Choice MENU_FONT = new Choice("font", "Module font", "Nox", "Nox", "Minecraft");
	public static final Module MENU = new Module("menu", "Menu", MENU_FONT, MENU_DARK, MENU_BLUR);

	public record Group(String name, List<Module> modules) {}

	public static final List<Group> GROUPS;
	public static final List<Module> ALL;

	static {
		BLUR_MODE.note = () -> BLUR.on && BLUR_MODE.is("Auto") ? Picture.autoBlur() + "%" : "";
		BLUR_LOOK.when(() -> BLUR_MODE.is("Auto"));
		BLUR_STRENGTH.when(() -> BLUR_MODE.is("Manual"));
		SPRINT_TEXT.when(() -> SPRINT_STATUS.is("Show"));
		SHIELD_UP.when(() -> !SHIELD_SHOW.is("Disabled"));
		FOG_THICK.when(() -> FOG_FAR.is("Custom"));
		FOG_COLOUR.when(() -> FOG_FAR.is("Custom"));
		for (Setting s : new Setting[] { MAP_SIZE, MAP_RANGE, MAP_SHAPE, MAP_TURN, MAP_WAYS, MAP_ALPHA }) s.when(() -> MAP_CORNER.is("Show"));
		MAP_NEAR.when(() -> !MAP_WHO.is("None"));
		MAP_FACES.when(() -> !MAP_WHO.is("None"));
		CROSS_SIZE.when(() -> !CROSS_LINES.is("None"));
		CROSS_GAP.when(() -> !CROSS_LINES.is("None") && !CROSS_LINES.is("Arrow"));
		CROSS_LINE.when(() -> !CROSS_LINES.is("None") || !CROSS_FRAME.is("None"));
		CROSS_ROUND.when(() -> !CROSS_FRAME.is("None"));
		KEYS_CPS.when(() -> KEYS_MOUSE.is("Show"));
		KEYS_LABELS.when(() -> KEYS_MOVE.is("Show"));

		List<Group> groups = List.of(
			new Group("PvP", List.of(SHAKE, HIT, FOOD, SPRINT, BOXES, SHIELD, WIDE)),
			new Group("Hud", List.of(EFFECTS, ARMOUR, CROSSHAIR, KEYSTROKES, FPS, PING, COORDS, WAYS, MAP)),
			new Group("Camera and world", List.of(FREECAM, VIVID, GAMMA, SKY, SKIES, BLUR, ZOOM, CINEMATIC, STEADY_VIEW, ITEM, TIME, WEATHER, FOG, GRADING, OUTLINE)),
			new Group("Performance", List.of(FAR_DETAILS, FLAT_DROPS, FLAT_ITEMS, CALM)));
		ALL = groups.stream().flatMap(g -> g.modules().stream()).toList();
		GROUPS = Stream.concat(Stream.of(new Group("All", ALL)), groups.stream()).toList();
	}

	private Modules() {}
}
