package dev.polnoch.enemy.model;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.resources.Identifier;

/**
 * What an enemy body of the game wears (stage 8), {@code assets/polnoch/bodies/<body>.json}, written by
 * {@code tools/gen_entities.py}: its model, animations and textures, a model and textures for each look (the orderly's
 * dress of a zone), the radius of its shadow, and whether it is seen only through night vision («Шептун»).
 *
 * @param base            the model and textures without a look (or with an unknown one)
 * @param animations      the animation set, {@code assets/<ns>/animations/<path>.animation.json}
 * @param looks           a model and textures by look
 * @param shadow          the shadow's radius, blocks
 * @param nightVisionOnly nobody sees it without a night vision device
 */
public record BodyDefinition(Identifier id, Look base, Identifier animations, Map<String, Look> looks, float shadow, boolean nightVisionOnly) {
	/**
	 * A model and its textures.
	 *
	 * @param model   {@code assets/<ns>/geo/<path>.geo.json}
	 * @param texture the texture
	 * @param glow    what glows (eyes, lamps), drawn at full brightness over the model; null when nothing does
	 */
	public record Look(Identifier model, Identifier texture, Identifier glow) {
	}

	/** The model and textures of a look; the base for "" or a look the body does not have. */
	public Look look(String look) {
		return this.looks.getOrDefault(look, this.base);
	}

	static BodyDefinition parse(Identifier id, JsonObject json) {
		Look base = look(json, "");
		Map<String, Look> looks = new LinkedHashMap<>();

		if (json.has("looks")) {
			for (Map.Entry<String, JsonElement> entry : Json.object(json, "looks").entrySet()) {
				if (!entry.getValue().isJsonObject()) {
					throw new IllegalArgumentException("looks." + entry.getKey() + ": an object is needed");
				}

				looks.put(entry.getKey(), look(entry.getValue().getAsJsonObject(), "looks." + entry.getKey() + "."));
			}
		}

		float shadow = json.has("shadow") ? json.get("shadow").getAsFloat() : 0.5F;
		boolean nightVisionOnly = json.has("night_vision_only") && json.get("night_vision_only").getAsBoolean();
		return new BodyDefinition(id, base, identifier(json, "animations", ""), Map.copyOf(looks), shadow, nightVisionOnly);
	}

	private static Look look(JsonObject json, String where) {
		return new Look(identifier(json, "model", where), identifier(json, "texture", where),
				json.has("glow") ? identifier(json, "glow", where) : null);
	}

	private static Identifier identifier(JsonObject json, String key, String where) {
		String value;

		try {
			value = Json.string(json, key);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException(where + e.getMessage());
		}

		Identifier id = Identifier.tryParse(value);

		if (id == null) {
			throw new IllegalArgumentException(where + key + ": '" + value + "' is not an id");
		}

		return id;
	}
}
