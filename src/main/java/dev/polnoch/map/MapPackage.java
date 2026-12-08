package dev.polnoch.map;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.data.PolnochCodecs;

/**
 * The map package (stage 12): the format every map of the mod is read from, and what the editor in the game exports.
 * A package is a folder with two files:
 *
 * <ul>
 *     <li>{@value #META} — the markup: id, size, spawns, objects, slots, zones (rooms are zones {@code room_*}), patrol
 *     routes, search points, forbidden zones (ducts), tripwire places, the start and the exit zone, the room graph
 *     ({@code areas}, {@code portals}), and what the generator found and later stages use: hiding spots, loot
 *     containers, vents, cameras, zones of light, reverb and fog. See {@code docs/architecture/maps.md};</li>
 *     <li>{@value #BLOCKS} — the blocks, gzip-compressed: {@code "PLNB"}, a version byte, the size (varints), the section
 *     size (16), the palette (block states in command syntax), then every section of 16 x 16 x 16 in the order y, z, x —
 *     all air, one state, or runs of palette indices (the cells of a section in the order y, z, x).</li>
 * </ul>
 * The mod's packages are written by {@code tools/gen_maps.py} (the plans are in {@code tools/}); a package exported by
 * the editor goes back into the repository through {@code gen_maps.py --import}. A broken package is a bug of the build,
 * so every problem is an exception that names the package and the field.
 */
public final class MapPackage {
	public static final String META = "map.json";
	public static final String BLOCKS = "blocks.bin";
	/** The version of the markup ({@code format}) this reader knows. */
	public static final int FORMAT = 1;
	static final byte[] MAGIC = {'P', 'L', 'N', 'B'};
	static final int VERSION = 1;
	static final int SECTION = 16;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private MapPackage() {
	}

	/** The mod's package of the map {@code id}: {@code /<namespace>/maps/<path>/} on the class path. */
	public static MapTemplate load(Identifier id) {
		String folder = "/" + id.getNamespace() + "/maps/" + id.getPath() + "/";

		try (InputStream meta = MapPackage.class.getResourceAsStream(folder + META);
				InputStream blocks = MapPackage.class.getResourceAsStream(folder + BLOCKS)) {
			if (meta == null || blocks == null) {
				throw new IllegalStateException("map package " + folder + " is missing from the mod");
			}

			return read(id, parse(meta), blocks, folder);
		} catch (IOException | JsonParseException | IllegalArgumentException | UnsupportedOperationException | ClassCastException
				| IllegalStateException e) {
			throw new IllegalStateException("map package " + folder + " cannot be read: " + e.getMessage(), e);
		}
	}

	/** A package in a folder on the disk (the editor's import); its markup names the map. */
	public static MapTemplate load(Path folder) throws IOException {
		try (InputStream meta = Files.newInputStream(folder.resolve(META)); InputStream blocks = Files.newInputStream(folder.resolve(BLOCKS))) {
			JsonObject json = parse(meta);
			Identifier id = Identifier.parse(json.get("id").getAsString());
			return read(id, json, blocks, folder.toString());
		} catch (JsonParseException | IllegalArgumentException | UnsupportedOperationException | ClassCastException | IllegalStateException
				| NullPointerException e) {
			throw new IOException("map package " + folder + " cannot be read: " + e.getMessage(), e);
		}
	}

	private static JsonObject parse(InputStream meta) throws IOException {
		try (Reader reader = new InputStreamReader(meta, StandardCharsets.UTF_8)) {
			return JsonParser.parseReader(reader).getAsJsonObject();
		}
	}

	/** Builds a template from the markup and the blocks of a package ({@code name} is for messages). */
	public static MapTemplate read(Identifier id, JsonObject json, InputStream blocks, String name) throws IOException {
		int format = json.has("format") ? json.get("format").getAsInt() : -1;

		if (format != FORMAT) {
			throw new IllegalArgumentException(name + ": format " + format + ", this game reads " + FORMAT);
		}

		String declared = json.get("id").getAsString();

		if (!declared.equals(id.toString())) {
			throw new IllegalArgumentException(name + ": the package is map " + declared + ", not " + id);
		}

		int[] size = ints(json.getAsJsonArray("size"), 3, "size");
		MapTemplate.Builder map = MapTemplate.builder(id, size[0], size[1], size[2]);
		readBlocks(map, blocks, size, name);
		map.meta(json);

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

		for (String field : new String[] {"start", "exit"}) {
			if (json.has(field) && !json.get(field).isJsonNull()) {
				String zone = json.get(field).getAsString();

				if (!object(json, "zones").has(zone)) {
					throw new IllegalArgumentException(name + ": " + field + ": zone '" + zone + "' is not on the map");
				}

				if (field.equals("start")) {
					map.start(zone);
				} else {
					map.exit(zone);
				}
			}
		}

		for (JsonElement entry : array(json, "areas")) {
			JsonObject area = entry.getAsJsonObject();
			int[] box = ints(area.getAsJsonArray("box"), 6, "areas.box");
			map.area(area.get("room").getAsString(), box[0], box[1], box[2], box[3], box[4], box[5]);
		}

		JsonArray portals = array(json, "portals");

		for (int i = 0; i < portals.size(); i++) {
			JsonObject portal = portals.get(i).getAsJsonObject();
			List<Integer> joined = new ArrayList<>();

			for (JsonElement area : portal.getAsJsonArray("areas")) {
				joined.add(area.getAsInt());
			}

			map.portal(joined, portal.get("kind").getAsString(), positions(portal.getAsJsonArray("cells"), "portals[" + i + "].cells"),
					positions(array(portal, "doors"), "portals[" + i + "].doors"));
		}

		return map.build();
	}

	// --- Blocks ------------------------------------------------------------------------------------------------

	private static void readBlocks(MapTemplate.Builder map, InputStream raw, int[] size, String name) throws IOException {
		DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)));
		byte[] magic = new byte[4];
		in.readFully(magic);

		if (magic[0] != MAGIC[0] || magic[1] != MAGIC[1] || magic[2] != MAGIC[2] || magic[3] != MAGIC[3]) {
			throw new IllegalArgumentException(name + ": " + BLOCKS + " is not the blocks of a map package");
		}

		int version = in.readUnsignedByte();

		if (version != VERSION) {
			throw new IllegalArgumentException(name + ": " + BLOCKS + " of version " + version + ", this game reads " + VERSION);
		}

		int sx = varint(in);
		int sy = varint(in);
		int sz = varint(in);

		if (sx != size[0] || sy != size[1] || sz != size[2]) {
			throw new IllegalArgumentException(name + ": the blocks are " + sx + "x" + sy + "x" + sz + ", the markup says " + size[0] + "x" + size[1] + "x"
					+ size[2]);
		}

		int section = in.readUnsignedByte();
		int count = varint(in);
		List<BlockState> palette = new ArrayList<>(count);
		List<String> broken = new ArrayList<>();

		for (int i = 0; i < count; i++) {
			byte[] text = new byte[varint(in)];
			in.readFully(text);
			String entry = new String(text, StandardCharsets.UTF_8);
			BlockState state = PolnochCodecs.BLOCK_STATE.parse(JsonOps.INSTANCE, new JsonPrimitive(entry)).result().orElse(null);

			if (state == null) {
				broken.add(entry);
			} else {
				map.name(state, entry);
			}

			palette.add(state);
		}

		if (!broken.isEmpty()) {
			throw new IllegalArgumentException(name + ": the palette has block states the game does not know: " + String.join(", ", broken));
		}

		int sections = varint(in);
		int seen = 0;

		for (int oy = 0; oy < sy; oy += section) {
			for (int oz = 0; oz < sz; oz += section) {
				for (int ox = 0; ox < sx; ox += section) {
					seen++;
					int kind = in.readUnsignedByte();
					int ex = Math.min(ox + section, sx);
					int ey = Math.min(oy + section, sy);
					int ez = Math.min(oz + section, sz);

					if (kind == 0) {
						continue;
					}

					if (kind == 1) {
						BlockState state = state(palette, varint(in), name);

						if (!state.isAir()) {
							map.fill(ox, oy, oz, ex - 1, ey - 1, ez - 1, state);
						}

						continue;
					}

					if (kind != 2) {
						throw new IllegalArgumentException(name + ": section " + seen + " of kind " + kind);
					}

					int runs = varint(in);
					int cells = (ex - ox) * (ey - oy) * (ez - oz);
					int at = 0;

					for (int r = 0; r < runs; r++) {
						BlockState state = state(palette, varint(in), name);
						int length = varint(in);

						if (length < 1 || at + length > cells) {
							throw new IllegalArgumentException(name + ": section " + seen + ": a run of " + length + " at cell " + at + " of " + cells);
						}

						if (!state.isAir()) {
							for (int i = at; i < at + length; i++) {
								int width = ex - ox;
								int depth = ez - oz;
								map.set(ox + i % width, oy + i / (width * depth), oz + i / width % depth, state);
							}
						}

						at += length;
					}

					if (at != cells) {
						throw new IllegalArgumentException(name + ": section " + seen + " has " + at + " cells of " + cells);
					}
				}
			}
		}

		if (seen != sections) {
			throw new IllegalArgumentException(name + ": " + sections + " sections announced, " + seen + " in the map");
		}
	}

	private static BlockState state(List<BlockState> palette, int index, String name) {
		if (index < 0 || index >= palette.size()) {
			throw new IllegalArgumentException(name + ": palette index " + index + " of " + palette.size());
		}

		return palette.get(index);
	}

	private static int varint(DataInputStream in) throws IOException {
		int value = 0;

		for (int shift = 0; shift < 35; shift += 7) {
			int b = in.read();

			if (b < 0) {
				throw new EOFException("the blocks end in the middle of a number");
			}

			value |= (b & 0x7F) << shift;

			if ((b & 0x80) == 0) {
				return value;
			}
		}

		throw new IOException("a number of the blocks is too long");
	}

	// --- Writing (the editor's export) --------------------------------------------------------------------------

	/** What the blocks of an exported map are: the name of the block state of each cell. */
	@FunctionalInterface
	public interface Cells {
		String name(int x, int y, int z);
	}

	/** Writes a package into {@code folder}: the markup as given and the blocks named by {@code cells}. */
	public static void write(Path folder, JsonObject meta, int sizeX, int sizeY, int sizeZ, Cells cells) throws IOException {
		Files.createDirectories(folder);
		Files.writeString(folder.resolve(META), GSON.toJson(meta) + "\n", StandardCharsets.UTF_8);

		try (OutputStream out = new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(folder.resolve(BLOCKS))))) {
			out.write(encodeBlocks(sizeX, sizeY, sizeZ, cells));
		}
	}

	/** The raw blocks (before gzip) in the format of {@value #BLOCKS}. */
	public static byte[] encodeBlocks(int sizeX, int sizeY, int sizeZ, Cells cells) {
		List<String> palette = new ArrayList<>();
		Map<String, Integer> index = new HashMap<>();
		palette.add("minecraft:air");
		index.put("minecraft:air", 0);
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		int sections = 0;

		for (int oy = 0; oy < sizeY; oy += SECTION) {
			for (int oz = 0; oz < sizeZ; oz += SECTION) {
				for (int ox = 0; ox < sizeX; ox += SECTION) {
					sections++;
					List<int[]> runs = new ArrayList<>();

					for (int y = oy; y < Math.min(oy + SECTION, sizeY); y++) {
						for (int z = oz; z < Math.min(oz + SECTION, sizeZ); z++) {
							for (int x = ox; x < Math.min(ox + SECTION, sizeX); x++) {
								String name = cells.name(x, y, z);
								Integer value = index.get(name);

								if (value == null) {
									value = palette.size();
									palette.add(name);
									index.put(name, value);
								}

								if (!runs.isEmpty() && runs.getLast()[0] == value) {
									runs.getLast()[1]++;
								} else {
									runs.add(new int[] {value, 1});
								}
							}
						}
					}

					if (runs.size() == 1 && runs.getFirst()[0] == 0) {
						body.write(0);
					} else if (runs.size() == 1) {
						body.write(1);
						putVarint(body, runs.getFirst()[0]);
					} else {
						body.write(2);
						putVarint(body, runs.size());

						for (int[] run : runs) {
							putVarint(body, run[0]);
							putVarint(body, run[1]);
						}
					}
				}
			}
		}

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(MAGIC);
		out.write(VERSION);
		putVarint(out, sizeX);
		putVarint(out, sizeY);
		putVarint(out, sizeZ);
		out.write(SECTION);
		putVarint(out, palette.size());

		for (String name : palette) {
			byte[] text = name.getBytes(StandardCharsets.UTF_8);
			putVarint(out, text.length);
			out.writeBytes(text);
		}

		putVarint(out, sections);
		out.writeBytes(body.toByteArray());
		return out.toByteArray();
	}

	private static void putVarint(ByteArrayOutputStream out, int value) {
		while ((value & ~0x7F) != 0) {
			out.write((value & 0x7F) | 0x80);
			value >>>= 7;
		}

		out.write(value);
	}

	// --- JSON ---------------------------------------------------------------------------------------------------

	private static JsonArray array(JsonObject json, String field) {
		return json.has(field) && json.get(field).isJsonArray() ? json.getAsJsonArray(field) : new JsonArray();
	}

	private static JsonObject object(JsonObject json, String field) {
		return json.has(field) && json.get(field).isJsonObject() ? json.getAsJsonObject(field) : new JsonObject();
	}

	private static int[][] points(JsonArray array, String field) {
		int[][] points = new int[array.size()][];

		for (int i = 0; i < points.length; i++) {
			points[i] = ints(array.get(i).getAsJsonArray(), 3, field);
		}

		return points;
	}

	private static List<BlockPos> positions(JsonArray array, String field) {
		List<BlockPos> out = new ArrayList<>();

		for (int[] point : points(array, field)) {
			out.add(new BlockPos(point[0], point[1], point[2]));
		}

		return out;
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
