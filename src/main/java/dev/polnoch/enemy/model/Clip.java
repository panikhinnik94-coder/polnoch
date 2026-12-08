package dev.polnoch.enemy.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.resources.Identifier;

/**
 * One animation of a body (stage 8), as Blockbench writes it: Bedrock animation 1.8.0. Its length; whether it loops,
 * plays once, or stops on its last frame; whether its time is the distance walked in blocks ({@code anim_time_update}
 * {@code query.modified_distance_moved} — walking and running, so the feet never slide) or seconds; the channels of each
 * bone it moves; its sound keyframes (a sound event at a time: steps, creaks, clangs); and its markers — named moments of
 * the timeline ({@code "timeline": {"0.34": "strike"}}): {@code strike} is when a blow, a throw or a snatch lands, which
 * the game lines up with the moment it happens (the end of a windup, the throw of a grabbed player).
 *
 * @param name       the short name, the last part of {@code animation.<ns>.<set>.<name>}
 * @param length     seconds (or blocks)
 * @param loop       how it ends
 * @param byDistance its time is the distance walked
 * @param tracks     channels by bone
 * @param sounds     sound keyframes, by time
 * @param markers    named moments, seconds
 */
public record Clip(String name, float length, Loop loop, boolean byDistance, Map<String, Track> tracks, List<SoundKey> sounds,
		Map<String, Float> markers) {
	/** The marker of the moment a blow, a throw or a snatch lands. */
	public static final String STRIKE = "strike";

	public enum Loop {
		ONCE, LOOP, HOLD
	}

	/** A bone's channels; any may be null. */
	public record Track(Channel rotation, Channel position, Channel scale) {
	}

	public record SoundKey(float time, Identifier sound) {
	}

	/** When the named moment comes, or {@code fallback} when the clip does not mark it. */
	public float marker(String marker, float fallback) {
		Float time = this.markers.get(marker);
		return time == null ? fallback : time;
	}

	/** Where the clip is at {@code time} since it started: wrapped for a loop, held at the end otherwise. */
	public float localTime(float time) {
		if (this.length <= 0.0F) {
			return 0.0F;
		}

		if (this.loop == Loop.LOOP) {
			float wrapped = time % this.length;
			return wrapped < 0.0F ? wrapped + this.length : wrapped;
		}

		return Math.max(0.0F, Math.min(time, this.length));
	}

	/** A clip played once is over (a held one never is). */
	public boolean finished(float time) {
		return this.loop == Loop.ONCE && time >= this.length;
	}

	static Clip parse(String name, JsonObject json, String where) {
		JsonElement loopElement = json.get("loop");
		Loop loop = Loop.ONCE;

		if (loopElement != null && loopElement.isJsonPrimitive()) {
			if (loopElement.getAsJsonPrimitive().isBoolean()) {
				loop = loopElement.getAsBoolean() ? Loop.LOOP : Loop.ONCE;
			} else if ("hold_on_last_frame".equals(loopElement.getAsString())) {
				loop = Loop.HOLD;
			} else {
				throw new IllegalArgumentException(where + ".loop: true, false or hold_on_last_frame, got " + loopElement);
			}
		}

		boolean byDistance = false;

		if (json.has("anim_time_update")) {
			String update = json.get("anim_time_update").getAsString().replace(" ", "");

			if (!update.equals("query.modified_distance_moved") && !update.equals("q.modified_distance_moved")) {
				throw new IllegalArgumentException(where + ".anim_time_update: only query.modified_distance_moved is supported, got " + update);
			}

			byDistance = true;
		}

		Map<String, Track> tracks = new LinkedHashMap<>();
		float last = 0.0F;

		if (json.has("bones")) {
			for (Map.Entry<String, JsonElement> bone : json.getAsJsonObject("bones").entrySet()) {
				JsonObject channels = bone.getValue().getAsJsonObject();
				String boneWhere = where + ".bones." + bone.getKey();
				Channel rotation = channels.has("rotation") ? Channel.parse(channels.get("rotation"), boneWhere + ".rotation") : null;
				Channel position = channels.has("position") ? Channel.parse(channels.get("position"), boneWhere + ".position") : null;
				Channel scale = channels.has("scale") ? Channel.parse(channels.get("scale"), boneWhere + ".scale") : null;

				for (Channel channel : new Channel[] {rotation, position, scale}) {
					if (channel != null) {
						last = Math.max(last, channel.lastTime());
					}
				}

				tracks.put(bone.getKey(), new Track(rotation, position, scale));
			}
		}

		List<SoundKey> sounds = new ArrayList<>();

		if (json.has("sound_effects")) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("sound_effects").entrySet()) {
				float time = Float.parseFloat(entry.getKey());
				List<JsonElement> effects = new ArrayList<>();

				if (entry.getValue().isJsonArray()) {
					entry.getValue().getAsJsonArray().forEach(effects::add);
				} else {
					effects.add(entry.getValue());
				}

				for (JsonElement effect : effects) {
					String id = Json.string(effect.getAsJsonObject(), "effect");
					Identifier sound = Identifier.tryParse(id);

					if (sound == null) {
						throw new IllegalArgumentException(where + ".sound_effects." + entry.getKey() + ": '" + id + "' is not a sound event id");
					}

					sounds.add(new SoundKey(time, sound));
				}
			}
		}

		sounds.sort(Comparator.comparingDouble(SoundKey::time));
		Map<String, Float> markers = new LinkedHashMap<>();

		if (json.has("timeline")) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("timeline").entrySet()) {
				float time = Float.parseFloat(entry.getKey());
				List<JsonElement> names = new ArrayList<>();

				if (entry.getValue().isJsonArray()) {
					entry.getValue().getAsJsonArray().forEach(names::add);
				} else {
					names.add(entry.getValue());
				}

				for (JsonElement marker : names) {
					if (marker.isJsonPrimitive()) {
						// A Molang instruction of another tool is not a marker of ours: only plain names count.
						String text = marker.getAsString().trim();

						if (text.matches("[a-z_]+")) {
							markers.putIfAbsent(text, time);
						}
					}
				}
			}
		}

		float length = json.has("animation_length") ? json.get("animation_length").getAsFloat() : last;
		return new Clip(name, length, loop, byDistance, Map.copyOf(tracks), List.copyOf(sounds), Map.copyOf(markers));
	}
}
