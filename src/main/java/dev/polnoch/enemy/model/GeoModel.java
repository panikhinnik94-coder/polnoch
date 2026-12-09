package dev.polnoch.enemy.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A model of an enemy as Blockbench writes it (stage 8): Bedrock geometry 1.12.0, {@code assets/<ns>/geo/<name>.geo.json}.
 * Bones with a pivot (pixels, y up from the ground; x and z those of the game's model space — the entity looks to -z, its
 * right side is -x), a rest rotation (degrees, as the game turns model parts) and cubes in box UV: min corner, size, the
 * texture offset; a cube may grow ({@code inflate}), mirror its texture, or turn about a pivot of its own.
 *
 * <p>The client builds the game's model parts from it ({@code client.enemy.EnemyModels}); the server reads it only to
 * check that the animations move bones the model has.
 */
public record GeoModel(String name, int textureWidth, int textureHeight, List<Bone> bones) {
	public record Bone(String name, String parent, float[] pivot, float[] rotation, List<Cube> cubes) {
	}

	/** A cube: min corner, size, texture offset; {@code pivot} and {@code rotation} are null unless the cube turns by itself. */
	public record Cube(float[] origin, float[] size, int[] uv, float inflate, boolean mirror, float[] pivot, float[] rotation) {
	}

	/** Bones by name, in file order. */
	public Map<String, Bone> byName() {
		Map<String, Bone> out = new LinkedHashMap<>();

		for (Bone bone : this.bones) {
			out.put(bone.name(), bone);
		}

		return out;
	}

	public static GeoModel parse(String name, JsonObject root) {
		JsonArray geometries = Json.array(root, "minecraft:geometry");

		if (geometries.isEmpty()) {
			throw new IllegalArgumentException("minecraft:geometry: no geometry");
		}

		JsonObject geometry = geometries.get(0).getAsJsonObject();
		JsonObject description = Json.object(geometry, "description");
		int width = description.has("texture_width") ? description.get("texture_width").getAsInt() : 64;
		int height = description.has("texture_height") ? description.get("texture_height").getAsInt() : 64;
		List<Bone> bones = new ArrayList<>();
		Map<String, Bone> seen = new LinkedHashMap<>();

		for (JsonElement element : Json.array(geometry, "bones")) {
			JsonObject bone = element.getAsJsonObject();
			String boneName = Json.string(bone, "name");
			String parent = bone.has("parent") ? bone.get("parent").getAsString() : null;

			if (seen.containsKey(boneName)) {
				throw new IllegalArgumentException("bones." + boneName + ": twice");
			}

			if (parent != null && !seen.containsKey(parent)) {
				throw new IllegalArgumentException("bones." + boneName + ".parent: " + parent + " is not a bone before it");
			}

			List<Cube> cubes = new ArrayList<>();

			if (bone.has("cubes")) {
				int index = 0;

				for (JsonElement cubeElement : bone.getAsJsonArray("cubes")) {
					JsonObject cube = cubeElement.getAsJsonObject();
					String where = "bones." + boneName + ".cubes[" + index++ + "]";
					float[] size = Json.vec3(cube, "size", where);
					JsonElement uv = cube.get("uv");

					if (uv == null || !uv.isJsonArray()) {
						throw new IllegalArgumentException(where + ".uv: only box UV ([u, v]) is supported");
					}

					int[] offset = {uv.getAsJsonArray().get(0).getAsInt(), uv.getAsJsonArray().get(1).getAsInt()};
					cubes.add(new Cube(Json.vec3(cube, "origin", where), size, offset, cube.has("inflate") ? cube.get("inflate").getAsFloat() : 0.0F,
							cube.has("mirror") && cube.get("mirror").getAsBoolean(), cube.has("rotation") ? Json.vec3(cube, "pivot", where) : null,
							cube.has("rotation") ? Json.vec3(cube, "rotation", where) : null));
				}
			}

			Bone parsed = new Bone(boneName, parent, Json.vec3(bone, "pivot", "bones." + boneName),
					bone.has("rotation") ? Json.vec3(bone, "rotation", "bones." + boneName) : new float[3], List.copyOf(cubes));
			seen.put(boneName, parsed);
			bones.add(parsed);
		}

		return new GeoModel(name, width, height, List.copyOf(bones));
	}
}
