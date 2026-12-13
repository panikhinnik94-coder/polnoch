package dev.polnoch.sound;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * The catalog of the mod's sounds (stage 10): {@value #PATH} in the jar, written by {@code tools/gen_sounds.py} together
 * with the sound files and {@code assets/polnoch/sounds.json}. Both sides read it: the server registers the sound events
 * with the range each is heard at and knows how long a line lasts; the client plays the lines and their subtitles.
 *
 * <ul>
 * <li><b>events</b> — every sound event of the mod: how far it carries ({@code reach}, blocks; 0 — it is not in the
 *     world: music, accents, the interface) and how long its longest file plays ({@code ticks});</li>
 * <li><b>speakers</b> — whose a line is: how far the voice carries and whether it comes from the one who makes it;</li>
 * <li><b>lines</b> — the lines: the speaker, how long every variant lasts, whether it has words. Nobody speaks in the
 *     mod (the owner's playtest of 0.4.3 cut the synthesized speech): a line with words is a line of text that stays
 *     for as long as it takes to read, marked by a short sound of its speaker ({@code sound}); a line without words is
 *     a sound of an enemy's throat with a file for every variant.</li>
 * </ul>
 * A catalog that cannot be read is a bug of the build: the game does not start with it.
 */
public final class SoundCatalog {
	public static final String PATH = "/polnoch/sounds/catalog.json";

	private static Map<String, Event> events = Map.of();
	private static Map<String, Speaker> speakers = Map.of();
	private static Map<String, Line> lines = Map.of();

	private SoundCatalog() {
	}

	/**
	 * A sound event.
	 *
	 * @param name  its id without the namespace: {@code door.open}
	 * @param reach how far it is heard, blocks; 0 — it is not in the world
	 * @param ticks how long its longest file plays, game ticks (0 for an event that points at a sound of the game)
	 */
	public record Event(String name, float reach, int ticks) {
	}

	/**
	 * Whose a line is.
	 *
	 * @param id         {@code announcer}, {@code orderly}...
	 * @param reach      how far the voice carries, blocks; 0 — it is heard by everyone in the round wherever they are
	 * @param positional the voice comes from the enemy that speaks
	 */
	public record Speaker(String id, float reach, boolean positional) {
		/** The lang key of the speaker's name in subtitles. */
		public String nameKey() {
			return "voice.polnoch.speaker." + this.id;
		}
	}

	/**
	 * A line.
	 *
	 * @param id      {@code orderly.spotted}, {@code announcer.white_hospital.hint}
	 * @param speaker whose it is
	 * @param ticks   how long each of its variants lasts, game ticks: the time it takes to read a line of text, the
	 *                length of the file of a wordless one
	 * @param words   whether it has words: a line of text, shown as «Speaker: words» and written to the chat (a growl
	 *                has none: its text says what the sound means)
	 * @param sound   for a line of text — the sound event that marks it, a carrier of its speaker ({@code air.pa});
	 *                empty for a wordless line, which has a sound event of its own for every variant
	 */
	public record Line(String id, String speaker, List<Integer> ticks, boolean words, Optional<String> sound) {
		public int variants() {
			return this.ticks.size();
		}

		/** Whether every variant is a sound event of its own ({@code voice.orderly.spotted.2}), not a shared carrier. */
		public boolean ownEvents() {
			return this.sound.isEmpty();
		}

		/** The sound event of a variant, without the namespace: {@code voice.orderly.spotted.2}, or the line's carrier. */
		public String event(int variant) {
			return this.sound.orElse("voice." + this.id + "." + (variant + 1));
		}

		/** The lang key of a variant: its words, or what its sound means. */
		public String textKey(int variant) {
			return "voice.polnoch." + this.id + "." + (variant + 1);
		}
	}

	/** Reads the catalog from the jar. */
	public static synchronized void load() {
		try (InputStream stream = SoundCatalog.class.getResourceAsStream(PATH)) {
			if (stream == null) {
				throw new IllegalStateException("the sound catalog " + PATH + " is missing from the mod");
			}

			try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
				read(JsonParser.parseReader(reader).getAsJsonObject());
			}
		} catch (IOException | JsonParseException | IllegalStateException | UnsupportedOperationException | ClassCastException
				| NullPointerException e) {
			throw new IllegalStateException("the sound catalog " + PATH + " cannot be read: " + e.getMessage(), e);
		}
	}

	private static void read(JsonObject json) {
		Map<String, Event> newEvents = new LinkedHashMap<>();

		for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("events").entrySet()) {
			JsonObject event = entry.getValue().getAsJsonObject();
			newEvents.put(entry.getKey(), new Event(entry.getKey(), event.get("reach").getAsFloat(), event.has("ticks") ? event.get("ticks").getAsInt() : 0));
		}

		Map<String, Speaker> newSpeakers = new LinkedHashMap<>();

		for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("speakers").entrySet()) {
			JsonObject speaker = entry.getValue().getAsJsonObject();
			newSpeakers.put(entry.getKey(), new Speaker(entry.getKey(), speaker.get("reach").getAsFloat(), speaker.get("positional").getAsBoolean()));
		}

		Map<String, Line> newLines = new LinkedHashMap<>();

		for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("lines").entrySet()) {
			JsonObject line = entry.getValue().getAsJsonObject();
			String speaker = line.get("speaker").getAsString();

			if (!newSpeakers.containsKey(speaker)) {
				throw new IllegalStateException("line " + entry.getKey() + " has an unknown speaker '" + speaker + "'");
			}

			JsonArray array = line.getAsJsonArray("ticks");
			List<Integer> ticks = new ArrayList<>();

			for (JsonElement element : array) {
				ticks.add(element.getAsInt());
			}

			if (ticks.isEmpty()) {
				throw new IllegalStateException("line " + entry.getKey() + " has no variants");
			}

			Optional<String> sound = line.has("sound") ? Optional.of(line.get("sound").getAsString()) : Optional.empty();

			if (sound.isPresent() && !newEvents.containsKey(sound.get())) {
				throw new IllegalStateException("line " + entry.getKey() + " is marked by the sound '" + sound.get() + "', which is not in the catalog");
			}

			newLines.put(entry.getKey(), new Line(entry.getKey(), speaker, List.copyOf(ticks), line.get("words").getAsBoolean(), sound));
		}

		events = Collections.unmodifiableMap(newEvents);
		speakers = Collections.unmodifiableMap(newSpeakers);
		lines = Collections.unmodifiableMap(newLines);
	}

	public static Collection<Event> events() {
		return events.values();
	}

	public static Optional<Event> event(String name) {
		return Optional.ofNullable(events.get(name));
	}

	public static Collection<Speaker> speakers() {
		return speakers.values();
	}

	public static Optional<Speaker> speaker(String id) {
		return Optional.ofNullable(speakers.get(id));
	}

	public static Collection<Line> lines() {
		return lines.values();
	}

	public static Optional<Line> line(String id) {
		return Optional.ofNullable(lines.get(id));
	}

	/** The speaker of a line (a line without one is not in the catalog). */
	public static Speaker speakerOf(Line line) {
		return speakers.get(line.speaker());
	}

	/**
	 * How long what is heard of a variant lasts, game ticks: the whole of a wordless line, only the carrier of a line
	 * of text (the text itself stays for {@link Line#ticks}).
	 */
	public static int heardTicks(Line line, int variant) {
		return line.sound().flatMap(SoundCatalog::event).map(Event::ticks).orElse(line.ticks().get(variant));
	}
}
