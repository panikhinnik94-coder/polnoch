package dev.polnoch.map;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.data.PolnochCodecs;

/**
 * Reads a map made by {@code tools/gen_maps.py} (stage 6): the file {@code polnoch/maps/<name>.json} inside the mod.
 * This is the temporary format until the map packages and the editor of stage 12; the script that writes it is the
 * place to change a map, never the file.
 *
 * <pre>
 * {
 *   "id": "polnoch:white_wing", "size": [x, y, z],
 *   "palette": ["minecraft:air", "minecraft:calcite", "polnoch:door[facing=south,half=lower]", ...],   command syntax
 *   "blocks": "0*46 3 3 7*2 ...",       palette indices in the order y, z, x; "i*n" is a run of n
 *   "spawns": [[x, y, z, yaw], ...],
 *   "objects": [{"id": "fuse_box", "pos": [x, y, z], "label": "lang.key"}, ...],   the block is the one already there
 *   "slots": {"fuse": [[x, y, z], ...]}, "zones": {"exit": [x1, y1, z1, x2, y2, z2]},
 *   "routes": {"ground": [[x, y, z], ...]}, "search_points": [[x, y, z], ...],
 *   "forbidden": {"duct": [x1, y1, z1, x2, y2, z2]}, "tripwires": [[[x, y, z], ...], ...]
 * }
 * </pre>
 * A broken file is a bug of the build, so every problem is an exception that names the file and the field.
 */
public final class MapFile {
	private MapFile() {
	}

	/** The map {@code id}, read from {@code /<namespace>/maps/<path>.json} on the class path. */
	public static MapTemplate load(Identifier id) {
		String resource = "/" + id.getNamespace() + "/maps/" + id.getPath() + ".json";

		try (InputStream stream = MapFile.class.getResourceAsStream(resource)) {
			if (stream == null) {
				throw new IllegalStateException("map file " + resource + " is missing from the mod");
			}

			try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
				return read(id, JsonParser.parseReader(reader).getAsJsonObject(), resource);
			}
		} catch (IOException | JsonParseException | IllegalArgumentException | UnsupportedOperationException | ClassCastException e) {
			throw new IllegalStateException("map file " + resource + " cannot be read: " + e.getMessage(), e);
		}
	}

	/** Builds a template from the parsed file (tests read their own text). */
	public static MapTemplate read(Identifier id, JsonObject json, String name) {
		String declared = json.get("id").getAsString();

		if (!declared.equals(id.toString())) {
			throw new IllegalArgumentException(name + ": the file is map " + declared + ", not " + id);
		}

		int[] size = ints(json.getAsJsonArray("size"), 3, "size");
		MapTemplate.Builder map = MapTemplate.builder(id, size[0], size[1], size[2]);
		List<BlockState> palette = new ArrayList<>();
		List<String> broken = new ArrayList<>();

		for (JsonElement entry : json.getAsJsonArray("palette")) {
			String text = entry.getAsString();
			BlockState state = PolnochCodecs.BLOCK_STATE.parse(JsonOps.INSTANCE, new JsonPrimitive(text)).result().orElse(null);

			if (state == null) {
				broken.add(text);
			}

			palette.add(state);
		}

		if (!broken.isEmpty()) {
			throw new IllegalArgumentException(name + ": palette has block states the game does not know: " + String.join(", ", broken));
		}

		int volume = size[0] * size[1] * size[2];
		int position = 0;

		for (String token : json.get("blocks").getAsString().split(" ")) {
			if (token.isEmpty()) {
				continue;
			}

			int star = token.indexOf('*');
			int index = Integer.parseInt(star < 0 ? token : token.substring(0, star));
			int count = star < 0 ? 1 : Integer.parseInt(token.substring(star + 1));

			if (index < 0 || index >= palette.size() || count < 1 || position + count > volume) {
				throw new IllegalArgumentException(name + ": blocks: run '" + token + "' at block " + position + " does not fit (palette "
						+ palette.size() + ", volume " + volume + ")");
			}

			if (index != 0) {
				BlockState state = palette.get(index);

				for (int i = position; i < position + count; i++) {
					int x = i % size[0];
					int z = i / size[0] % size[2];
					int y = i / (size[0] * size[2]);
					map.set(x, y, z, state);
				}
			}

			position += count;
		}

		if (position != volume) {
			throw new IllegalArgumentException(name + ": blocks: " + position + " blocks for a volume of " + volume);
		}

		for (JsonElement entry : array(json, "spawns")) {
			JsonArray spawn = entry.getAsJsonArray();
			map.spawn(spawn.get(0).getAsInt(), spawn.get(1).getAsInt(), spawn.get(2).getAsInt(), spawn.get(3).getAsFloat());
		}

		for (JsonElement entry : array(json, "objects")) {
			JsonObject object = entry.getAsJsonObject();
			int[] pos = ints(object.getAsJsonArray("pos"), 3, "objects.pos");
			String label = object.has("label") ? object.get("label").getAsString() : null;
			map.object(object.get("id").getAsString(), pos[0], pos[1], pos[2], map.get(pos[0], pos[1], pos[2]), label);
		}

		for (Map.Entry<String, JsonElement> group : object(json, "slots").entrySet()) {
			for (JsonElement entry : group.getValue().getAsJsonArray()) {
				int[] pos = ints(entry.getAsJsonArray(), 3, "slots." + group.getKey());
				map.slot(group.getKey(), pos[0], pos[1], pos[2]);
			}
		}

		for (Map.Entry<String, JsonElement> zone : object(json, "zones").entrySet()) {
			int[] box = ints(zone.getValue().getAsJsonArray(), 6, "zones." + zone.getKey());
			map.zone(zone.getKey(), box[0], box[1], box[2], box[3], box[4], box[5]);
		}

		for (Map.Entry<String, JsonElement> route : object(json, "routes").entrySet()) {
			map.route(route.getKey(), points(route.getValue().getAsJsonArray(), "routes." + route.getKey()));
		}

		for (JsonElement entry : array(json, "search_points")) {
			int[] pos = ints(entry.getAsJsonArray(), 3, "search_points");
			map.searchPoint(pos[0], pos[1], pos[2]);
		}

		for (Map.Entry<String, JsonElement> zone : object(json, "forbidden").entrySet()) {
			int[] box = ints(zone.getValue().getAsJsonArray(), 6, "forbidden." + zone.getKey());
			map.forbid(zone.getKey(), box[0], box[1], box[2], box[3], box[4], box[5]);
		}

		for (JsonElement entry : array(json, "tripwires")) {
			map.tripwire(points(entry.getAsJsonArray(), "tripwires"));
		}

		return map.build();
	}

	private static JsonArray array(JsonObject json, String field) {
		return json.has(field) ? json.getAsJsonArray(field) : new JsonArray();
	}

	private static JsonObject object(JsonObject json, String field) {
		return json.has(field) ? json.getAsJsonObject(field) : new JsonObject();
	}

	private static int[][] points(JsonArray array, String field) {
		int[][] points = new int[array.size()][];

		for (int i = 0; i < points.length; i++) {
			points[i] = ints(array.get(i).getAsJsonArray(), 3, field);
		}

		return points;
	}

	private static int[] ints(JsonArray array, int count, String field) {
		if (array == null || array.size() != count) {
			throw new IllegalArgumentException(field + ": expected " + count + " numbers");
		}

		int[] values = new int[count];

		for (int i = 0; i < count; i++) {
			values[i] = array.get(i).getAsInt();
		}

		return values;
	}
}
