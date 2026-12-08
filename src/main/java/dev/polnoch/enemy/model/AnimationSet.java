package dev.polnoch.enemy.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The animations of a body (stage 8), {@code assets/<ns>/animations/<set>.animation.json}: Bedrock animations 1.8.0 as
 * Blockbench saves them, each named {@code animation.<anything>.<clip>}. The game asks for clips by their last part —
 * {@code idle}, {@code walk}, {@code attack} ... (docs/architecture/enemies.md, «Анимации»).
 */
public record AnimationSet(String name, Map<String, Clip> clips) {
	public Optional<Clip> clip(String clip) {
		return Optional.ofNullable(this.clips.get(clip));
	}

	public boolean has(String clip) {
		return this.clips.containsKey(clip);
	}

	public static AnimationSet parse(String name, JsonObject root) {
		JsonObject animations = Json.object(root, "animations");
		Map<String, Clip> clips = new LinkedHashMap<>();

		for (Map.Entry<String, JsonElement> entry : animations.entrySet()) {
			String key = entry.getKey();
			int dot = key.lastIndexOf('.');
			String clip = dot < 0 ? key : key.substring(dot + 1);

			if (clip.isEmpty()) {
				throw new IllegalArgumentException("animations." + key + ": the name ends with a dot");
			}

			if (clips.containsKey(clip)) {
				throw new IllegalArgumentException("animations." + key + ": a second animation named " + clip);
			}

			if (!entry.getValue().isJsonObject()) {
				throw new IllegalArgumentException("animations." + key + ": an object is needed");
			}

			clips.put(clip, Clip.parse(clip, entry.getValue().getAsJsonObject(), "animations." + key));
		}

		return new AnimationSet(name, Map.copyOf(clips));
	}
}
