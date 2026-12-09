package dev.polnoch.enemy.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One channel of a bone in an animation — its rotation, position or scale — as keyframes: time (seconds, or blocks for an
 * animation that goes by distance), the value arriving at the key ({@code pre}) and leaving it ({@code post}), and how the
 * value travels to the next key: straight ({@code linear}), smoothly through its neighbours ({@code catmullrom}) or not
 * at all until the next key ({@code step}). The same sampling as {@code tools/entitylib.py} (the previews).
 */
public final class Channel {
	public static final byte LINEAR = 0;
	public static final byte CATMULLROM = 1;
	public static final byte STEP = 2;

	private final float[] times;
	private final float[][] pre;
	private final float[][] post;
	private final byte[] lerp;

	Channel(float[] times, float[][] pre, float[][] post, byte[] lerp) {
		this.times = times;
		this.pre = pre;
		this.post = post;
		this.lerp = lerp;
	}

	public int size() {
		return this.times.length;
	}

	public float lastTime() {
		return this.times.length == 0 ? 0.0F : this.times[this.times.length - 1];
	}

	/** Writes the value at {@code time} into {@code out} (three numbers). */
	public void sample(float time, float[] out) {
		int n = this.times.length;

		if (n == 0) {
			out[0] = out[1] = out[2] = 0.0F;
			return;
		}

		if (time <= this.times[0]) {
			copy(this.pre[0], out);
			return;
		}

		if (time >= this.times[n - 1]) {
			copy(this.post[n - 1], out);
			return;
		}

		int i = 0;

		while (i < n - 2 && time > this.times[i + 1]) {
			i++;
		}

		float span = this.times[i + 1] - this.times[i];
		float t = span <= 0.0F ? 0.0F : (time - this.times[i]) / span;

		if (this.lerp[i] == STEP) {
			copy(this.post[i], out);
			return;
		}

		float[] a = this.post[i];
		float[] b = this.pre[i + 1];

		if (this.lerp[i] == CATMULLROM || this.lerp[i + 1] == CATMULLROM) {
			float[] p0 = i > 0 ? this.post[i - 1] : a;
			float[] p3 = i + 2 < n ? this.pre[i + 2] : b;

			for (int k = 0; k < 3; k++) {
				out[k] = catmullrom(t, p0[k], a[k], b[k], p3[k]);
			}

			return;
		}

		for (int k = 0; k < 3; k++) {
			out[k] = a[k] + (b[k] - a[k]) * t;
		}
	}

	static float catmullrom(float t, float p0, float p1, float p2, float p3) {
		return 0.5F * (2.0F * p1 + (-p0 + p2) * t + (2.0F * p0 - 5.0F * p1 + 4.0F * p2 - p3) * t * t + (-p0 + 3.0F * p1 - 3.0F * p2 + p3) * t * t * t);
	}

	private static void copy(float[] from, float[] to) {
		to[0] = from[0];
		to[1] = from[1];
		to[2] = from[2];
	}

	/** A channel from Bedrock JSON: one value for the whole animation, or keyframes by time. */
	static Channel parse(JsonElement element, String where) {
		if (element.isJsonArray() || (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber())) {
			float[] value = Json.vec3(element, where);
			return new Channel(new float[] {0.0F}, new float[][] {value}, new float[][] {value}, new byte[] {LINEAR});
		}

		if (!element.isJsonObject()) {
			throw new IllegalArgumentException(where + ": keyframes or a value are needed, got " + element);
		}

		Map<Float, JsonElement> keys = new TreeMap<>();

		for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
			float time;

			try {
				time = Float.parseFloat(entry.getKey());
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException(where + ": keyframe time '" + entry.getKey() + "' is not a number");
			}

			keys.put(time, entry.getValue());
		}

		List<Float> times = new ArrayList<>(keys.keySet());
		int n = times.size();
		float[] at = new float[n];
		float[][] pre = new float[n][];
		float[][] post = new float[n][];
		byte[] lerp = new byte[n];

		for (int i = 0; i < n; i++) {
			at[i] = times.get(i);
			JsonElement key = keys.get(times.get(i));
			String keyWhere = where + "." + times.get(i);

			if (key.isJsonObject()) {
				JsonObject object = key.getAsJsonObject();
				float[] postValue = object.has("post") ? Json.vec3(object.get("post"), keyWhere + ".post") : null;
				float[] preValue = object.has("pre") ? Json.vec3(object.get("pre"), keyWhere + ".pre") : null;

				if (postValue == null && preValue == null) {
					throw new IllegalArgumentException(keyWhere + ": a keyframe needs post or pre");
				}

				post[i] = postValue != null ? postValue : preValue;
				pre[i] = preValue != null ? preValue : postValue;
				String mode = object.has("lerp_mode") ? object.get("lerp_mode").getAsString() : "linear";
				lerp[i] = switch (mode) {
					case "linear" -> LINEAR;
					case "catmullrom" -> CATMULLROM;
					case "step" -> STEP;
					default -> throw new IllegalArgumentException(keyWhere + ".lerp_mode: linear, catmullrom or step, got " + mode);
				};
			} else {
				float[] value = Json.vec3(key, keyWhere);
				pre[i] = value;
				post[i] = value;
				lerp[i] = LINEAR;
			}
		}

		return new Channel(at, pre, post, lerp);
	}
}
