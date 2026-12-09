package dev.polnoch.enemy.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Small readers for the Blockbench files: every failure names the field. */
final class Json {
	private Json() {
	}

	static JsonObject object(JsonObject parent, String key) {
		JsonElement element = parent.get(key);

		if (element == null || !element.isJsonObject()) {
			throw new IllegalArgumentException(key + ": an object is needed");
		}

		return element.getAsJsonObject();
	}

	static JsonArray array(JsonObject parent, String key) {
		JsonElement element = parent.get(key);

		if (element == null || !element.isJsonArray()) {
			throw new IllegalArgumentException(key + ": a list is needed");
		}

		return element.getAsJsonArray();
	}

	static String string(JsonObject parent, String key) {
		JsonElement element = parent.get(key);

		if (element == null || !element.isJsonPrimitive()) {
			throw new IllegalArgumentException(key + ": a string is needed");
		}

		return element.getAsString();
	}

	static float[] vec3(JsonObject parent, String key, String where) {
		JsonElement element = parent.get(key);

		if (element == null) {
			throw new IllegalArgumentException(where + "." + key + ": missing");
		}

		return vec3(element, where + "." + key);
	}

	/** Three numbers, or one number for all three (as Bedrock allows for a scale). */
	static float[] vec3(JsonElement element, String where) {
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
			float value = element.getAsFloat();
			return new float[] {value, value, value};
		}

		if (!element.isJsonArray() || element.getAsJsonArray().size() != 3) {
			throw new IllegalArgumentException(where + ": three numbers are needed, got " + element);
		}

		JsonArray array = element.getAsJsonArray();
		float[] out = new float[3];

		for (int i = 0; i < 3; i++) {
			JsonElement item = array.get(i);

			if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber()) {
				throw new IllegalArgumentException(where + "[" + i + "]: a number is needed (expressions are not supported), got " + item);
			}

			out[i] = item.getAsFloat();
		}

		return out;
	}
}
