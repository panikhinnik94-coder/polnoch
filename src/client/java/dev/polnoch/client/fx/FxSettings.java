package dev.polnoch.client.fx;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;

/**
 * The accessibility settings of the picture (stage 9), the player's own, in {@code config/polnoch-client.json}:
 *
 * <ul>
 * <li><b>strength</b> of the effects (100, 75, 50, 25 or 0 %): how strongly wounds, a chase, held breath, a blow, the
 *     clouding and the grain of the device show. The darkness of a zone and the night vision device itself are not
 *     effects: they are what the player plays with, and stay;</li>
 * <li><b>no flicker</b>: no flashes, no flickering lamps, no dropouts and tearing of the device on a low battery — the
 *     same news comes softer (the battery text stays);</li>
 * <li><b>no shake</b>: the camera does not shake at a blow or a grab, and the clouded picture does not swim;</li>
 * <li><b>simple effects</b>: the fallback without post effects — the overlays of the HUD — for a machine where the
 *     shaders do not work (it also comes on by itself under a shader pack of Iris).</li>
 * </ul>
 */
public final class FxSettings {
	public static final String FILE_NAME = "polnoch-client.json";
	/** The steps of the strength the settings screen goes through. */
	public static final float[] STRENGTHS = {1.0F, 0.75F, 0.5F, 0.25F, 0.0F};
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static float strength = 1.0F;
	private static boolean noFlicker;
	private static boolean noShake;
	private static boolean simple;

	private FxSettings() {
	}

	public static float strength() {
		return strength;
	}

	public static boolean noFlicker() {
		return noFlicker;
	}

	public static boolean noShake() {
		return noShake;
	}

	/** The player asked for the overlays of the HUD instead of post effects. */
	public static boolean simple() {
		return simple;
	}

	public static void setStrength(float value) {
		strength = Math.clamp(value, 0.0F, 1.0F);
		save();
	}

	public static void setNoFlicker(boolean value) {
		noFlicker = value;
		save();
	}

	public static void setNoShake(boolean value) {
		noShake = value;
		save();
	}

	public static void setSimple(boolean value) {
		simple = value;
		save();
	}

	/** The next step of the strength (100 → 75 → 50 → 25 → 0 → 100 %). */
	public static void cycleStrength() {
		for (int i = 0; i < STRENGTHS.length; i++) {
			if (Math.abs(STRENGTHS[i] - strength) < 0.01F) {
				setStrength(STRENGTHS[(i + 1) % STRENGTHS.length]);
				return;
			}
		}

		setStrength(1.0F);
	}

	/**
	 * Back to the defaults, and the file with them (the client test: a run of it never inherits the settings an earlier
	 * run left in the same folder).
	 */
	public static void reset() {
		strength = 1.0F;
		noFlicker = false;
		noShake = false;
		simple = false;
		save();
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	/** Reads the file; a missing or broken file leaves the defaults (a warning, never an error: the game starts). */
	public static void load() {
		Path file = path();

		if (Files.notExists(file)) {
			return;
		}

		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
			strength = json.has("strength") ? Math.clamp(json.get("strength").getAsFloat(), 0.0F, 1.0F) : 1.0F;
			noFlicker = json.has("no_flicker") && json.get("no_flicker").getAsBoolean();
			noShake = json.has("no_shake") && json.get("no_shake").getAsBoolean();
			simple = json.has("simple") && json.get("simple").getAsBoolean();
		} catch (IOException | JsonParseException | IllegalStateException | UnsupportedOperationException e) {
			Polnoch.LOGGER.warn("Could not read {} ({}); the effects keep their defaults", file, e.getMessage());
		}
	}

	private static void save() {
		JsonObject json = new JsonObject();
		json.addProperty("strength", strength);
		json.addProperty("no_flicker", noFlicker);
		json.addProperty("no_shake", noShake);
		json.addProperty("simple", simple);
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
