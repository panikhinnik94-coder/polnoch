package dev.polnoch.client.sound;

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
 * The settings of the sound (stage 10), the player's own, in {@code config/polnoch-sound.json}:
 *
 * <ul>
 * <li><b>music</b> (100, 75, 50, 25 or 0 %): how loud the music of a round and its accents are. The music tells the
 *     state of the game — calm, tension, a search, a chase — so it does not hang on the game's own «Music» slider,
 *     which many keep at zero;</li>
 * <li><b>subtitles</b>: what the announcer, the loudspeakers and the enemies say, written at the bottom of the screen
 *     (on by default);</li>
 * <li><b>acoustics</b>: sound that goes through doorways and is muffled by walls, and the reverberation of each room.
 *     Off — every sound comes straight from where it is, as in the game itself;</li>
 * <li><b>microphone</b>: the client listens to the microphone and tells the server how loud the player speaks — the
 *     enemies hear a voice. Off by default: nothing is opened until the player turns it on. Only a loudness number
 *     leaves the computer, never the sound;</li>
 * <li><b>threshold</b> of the microphone, 0–1 on the scale of its meter: quieter than this is silence (the hum of the
 *     room, the keyboard). The calibration sets it just over what the room sounds like.</li>
 * </ul>
 */
public final class SoundSettings {
	public static final String FILE_NAME = "polnoch-sound.json";
	/** The steps of the music's volume the settings screen goes through. */
	public static final float[] VOLUMES = {1.0F, 0.75F, 0.5F, 0.25F, 0.0F};
	/** The steps of the microphone's threshold the settings screen goes through. */
	public static final float[] THRESHOLDS = {0.2F, 0.3F, 0.4F, 0.5F, 0.6F, 0.7F};
	public static final float DEFAULT_MUSIC = 0.75F;
	public static final float DEFAULT_THRESHOLD = 0.4F;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static float music = DEFAULT_MUSIC;
	private static boolean subtitles = true;
	private static boolean acoustics = true;
	private static boolean microphone;
	private static float threshold = DEFAULT_THRESHOLD;

	private SoundSettings() {
	}

	public static float music() {
		return music;
	}

	public static boolean subtitles() {
		return subtitles;
	}

	public static boolean acoustics() {
		return acoustics;
	}

	public static boolean microphone() {
		return microphone;
	}

	public static float threshold() {
		return threshold;
	}

	public static void setMusic(float value) {
		music = Math.clamp(value, 0.0F, 1.0F);
		save();
	}

	public static void setSubtitles(boolean value) {
		subtitles = value;
		save();
	}

	public static void setAcoustics(boolean value) {
		acoustics = value;
		save();
	}

	public static void setMicrophone(boolean value) {
		microphone = value;
		save();
	}

	public static void setThreshold(float value) {
		threshold = Math.clamp(value, 0.05F, 0.95F);
		save();
	}

	/** The next step of the music's volume (100 → 75 → 50 → 25 → 0 → 100 %). */
	public static void cycleMusic() {
		setMusic(next(VOLUMES, music));
	}

	/** The next step of the microphone's threshold; after the highest comes the lowest. */
	public static void cycleThreshold() {
		setThreshold(next(THRESHOLDS, threshold));
	}

	/** The step after the one nearest to {@code value}. */
	private static float next(float[] steps, float value) {
		int nearest = 0;

		for (int i = 1; i < steps.length; i++) {
			if (Math.abs(steps[i] - value) < Math.abs(steps[nearest] - value)) {
				nearest = i;
			}
		}

		return steps[(nearest + 1) % steps.length];
	}

	/**
	 * Back to the defaults, and the file with them (the client test: a run of it never inherits the settings an earlier
	 * run left in the same folder).
	 */
	public static void reset() {
		music = DEFAULT_MUSIC;
		subtitles = true;
		acoustics = true;
		microphone = false;
		threshold = DEFAULT_THRESHOLD;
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
			music = json.has("music") ? Math.clamp(json.get("music").getAsFloat(), 0.0F, 1.0F) : DEFAULT_MUSIC;
			subtitles = !json.has("subtitles") || json.get("subtitles").getAsBoolean();
			acoustics = !json.has("acoustics") || json.get("acoustics").getAsBoolean();
			microphone = json.has("microphone") && json.get("microphone").getAsBoolean();
			threshold = json.has("threshold") ? Math.clamp(json.get("threshold").getAsFloat(), 0.05F, 0.95F) : DEFAULT_THRESHOLD;
		} catch (IOException | JsonParseException | IllegalStateException | UnsupportedOperationException | NumberFormatException e) {
			Polnoch.LOGGER.warn("Could not read {} ({}); the sound keeps its defaults", file, e.getMessage());
		}
	}

	private static void save() {
		JsonObject json = new JsonObject();
		json.addProperty("music", music);
		json.addProperty("subtitles", subtitles);
		json.addProperty("acoustics", acoustics);
		json.addProperty("microphone", microphone);
		json.addProperty("threshold", threshold);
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
