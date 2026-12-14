package dev.polnoch.client.ui;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;

/**
 * The settings of the interface (stage 11), the player's own, in {@code config/polnoch-ui.json}:
 *
 * <ul>
 * <li><b>grain</b> and <b>scan lines</b> on the panels and screens — the look of the control room; off, the glass is
 *     plain;</li>
 * <li><b>contrast</b> (accessibility): the panels are black and opaque, without grain or lines, the dim texts brighter —
 *     for a bright room, a weak eye or a small screen;</li>
 * <li><b>compass</b> at the top of the screen in a round;</li>
 * <li><b>glow</b> (v0.5.1): how strong the soft glow round the things the tasks want is, in percent ({@link #GLOWS}; the
 *     difficulty weakens it further);</li>
 * <li><b>hints</b>: the one-time tutorial hints ({@link Hints}) and which of them the player has already seen.</li>
 * </ul>
 */
public final class UiSettings {
	public static final String FILE_NAME = "polnoch-ui.json";
	/** The version of the file: a change that an older file cannot be read as raises it (and gets a migration). */
	public static final int SCHEMA = 1;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** v0.5.1: the strengths of the glow round the things the tasks want, in the order the setting goes through them. */
	public static final int[] GLOWS = {75, 100, 50, 25, 0};
	public static final int DEFAULT_GLOW = 75;

	private static boolean grain = true;
	private static boolean scanlines = true;
	private static boolean contrast;
	private static boolean compass = true;
	private static boolean hints = true;
	private static int glow = DEFAULT_GLOW;
	private static final Set<String> SEEN = new LinkedHashSet<>();

	private UiSettings() {
	}

	public static boolean grain() {
		return grain && !contrast;
	}

	public static boolean scanlines() {
		return scanlines && !contrast;
	}

	public static boolean contrast() {
		return contrast;
	}

	public static boolean compass() {
		return compass;
	}

	public static boolean hints() {
		return hints;
	}

	/** v0.5.1: the strength of the glow round the things the tasks want, percent (0 — off). */
	public static int glow() {
		return glow;
	}

	/** The next strength of the glow ({@link #GLOWS}). */
	public static void cycleGlow() {
		int index = 0;

		for (int i = 0; i < GLOWS.length; i++) {
			if (GLOWS[i] == glow) {
				index = i;
			}
		}

		glow = GLOWS[(index + 1) % GLOWS.length];
		save();
	}

	/** Whether the player has seen a hint (it is not shown again). */
	public static boolean seen(String hint) {
		return SEEN.contains(hint);
	}

	public static int seenCount() {
		return SEEN.size();
	}

	public static void setGrain(boolean value) {
		grain = value;
		save();
	}

	public static void setScanlines(boolean value) {
		scanlines = value;
		save();
	}

	public static void setContrast(boolean value) {
		contrast = value;
		save();
	}

	public static void setCompass(boolean value) {
		compass = value;
		save();
	}

	public static void setHints(boolean value) {
		hints = value;
		save();
	}

	public static void markSeen(String hint) {
		if (SEEN.add(hint)) {
			save();
		}
	}

	/** Every hint shows again, once. */
	public static void forgetHints() {
		SEEN.clear();
		save();
	}

	/** Back to the defaults, and the file with them (the client test starts from a new player's settings). */
	public static void reset() {
		grain = true;
		scanlines = true;
		contrast = false;
		compass = true;
		hints = true;
		glow = DEFAULT_GLOW;
		SEEN.clear();
		save();
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	/** Reads the file; a missing or broken one leaves the defaults (a warning, never an error: the game starts). */
	public static void load() {
		Path file = path();

		if (Files.notExists(file)) {
			return;
		}

		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
			grain = !json.has("grain") || json.get("grain").getAsBoolean();
			scanlines = !json.has("scanlines") || json.get("scanlines").getAsBoolean();
			contrast = json.has("contrast") && json.get("contrast").getAsBoolean();
			compass = !json.has("compass") || json.get("compass").getAsBoolean();
			hints = !json.has("hints") || json.get("hints").getAsBoolean();
			glow = json.has("glow") ? Math.clamp(json.get("glow").getAsInt(), 0, 100) : DEFAULT_GLOW;
			SEEN.clear();

			if (json.has("seen_hints")) {
				for (JsonElement hint : json.getAsJsonArray("seen_hints")) {
					SEEN.add(hint.getAsString());
				}
			}
		} catch (IOException | JsonParseException | IllegalStateException | UnsupportedOperationException | ClassCastException e) {
			Polnoch.LOGGER.warn("Could not read {} ({}); the interface keeps its defaults", file, e.getMessage());
		}
	}

	private static void save() {
		JsonObject json = new JsonObject();
		json.addProperty("schema_version", SCHEMA);
		json.addProperty("grain", grain);
		json.addProperty("scanlines", scanlines);
		json.addProperty("contrast", contrast);
		json.addProperty("compass", compass);
		json.addProperty("hints", hints);
		json.addProperty("glow", glow);
		JsonArray seen = new JsonArray();
		SEEN.forEach(seen::add);
		json.add("seen_hints", seen);
		Path file = path();

		try {
			Files.createDirectories(file.getParent());

			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(json, writer);
			}
		} catch (IOException e) {
			Polnoch.LOGGER.warn("Could not write {} ({})", file, e.getMessage());
		}
	}
}
