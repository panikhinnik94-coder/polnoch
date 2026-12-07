package dev.polnoch.map;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * A trial map: blocks in a box plus the markup the trial engine needs (spawn points, objects,
 * objective slots, zones) and, since stage 4, hints for enemies: patrol routes, search points and zones they never
 * enter (ducts). Since stage 6 a map also names its rooms (zones {@code room_*}, shown to the team) and the places
 * where a tripwire may hang. Coordinates are relative to the map's minimum corner.
 *
 * <p>Stage 1 maps are built by code ({@link TrialMaps}); stage 6 adds maps made by {@code tools/gen_maps.py} and read
 * from a file ({@link MapFile}); the map package format and an in-game editor come at stage 12.
 */
public final class MapTemplate {
	private final Identifier id;
	private final int sizeX;
	private final int sizeY;
	private final int sizeZ;
	private final List<BlockState> palette;
	private final short[] blocks;
	private final List<Spawn> spawns;
	private final Map<String, MapObject> objects;
	private final Map<String, List<BlockPos>> slots;
	private final Map<String, MapZone> zones;
	private final Map<String, List<BlockPos>> routes;
	private final List<BlockPos> searchPoints;
	private final Map<String, MapZone> forbidden;
	private final List<List<BlockPos>> tripwires;
	private final int nonAir;
	private final Optional<BoundingBox> nonAirBounds;

	private MapTemplate(Builder builder) {
		this.id = builder.id;
		this.sizeX = builder.sizeX;
		this.sizeY = builder.sizeY;
		this.sizeZ = builder.sizeZ;
		this.palette = List.copyOf(builder.palette);
		this.blocks = builder.blocks.clone();
		this.spawns = List.copyOf(builder.spawns);
		this.objects = Collections.unmodifiableMap(new LinkedHashMap<>(builder.objects));
		Map<String, List<BlockPos>> slotCopy = new LinkedHashMap<>();
		builder.slots.forEach((group, positions) -> slotCopy.put(group, List.copyOf(positions)));
		this.slots = Collections.unmodifiableMap(slotCopy);
		this.zones = Collections.unmodifiableMap(new LinkedHashMap<>(builder.zones));
		Map<String, List<BlockPos>> routeCopy = new LinkedHashMap<>();
		builder.routes.forEach((name, points) -> routeCopy.put(name, List.copyOf(points)));
		this.routes = Collections.unmodifiableMap(routeCopy);
		this.searchPoints = List.copyOf(builder.searchPoints);
		this.forbidden = Collections.unmodifiableMap(new LinkedHashMap<>(builder.forbidden));
		this.tripwires = builder.tripwires.stream().map(List::copyOf).toList();
		int count = 0;
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;

		for (int y = 0; y < this.sizeY; y++) {
			for (int z = 0; z < this.sizeZ; z++) {
				for (int x = 0; x < this.sizeX; x++) {
					if (this.blocks[index(x, y, z)] != 0) {
						count++;
						minX = Math.min(minX, x);
						minY = Math.min(minY, y);
						minZ = Math.min(minZ, z);
						maxX = Math.max(maxX, x);
						maxY = Math.max(maxY, y);
						maxZ = Math.max(maxZ, z);
					}
				}
			}
		}

		this.nonAir = count;
		this.nonAirBounds = count == 0 ? Optional.empty() : Optional.of(new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ));
	}

	/** Relative box around every block that is not air; empty for an all-air map. */
	public Optional<BoundingBox> nonAirBounds() {
		return this.nonAirBounds;
	}

	public static Builder builder(Identifier id, int sizeX, int sizeY, int sizeZ) {
		return new Builder(id, sizeX, sizeY, sizeZ);
	}

	public Identifier id() {
		return this.id;
	}

	public int sizeX() {
		return this.sizeX;
	}

	public int sizeY() {
		return this.sizeY;
	}

	public int sizeZ() {
		return this.sizeZ;
	}

	public int volume() {
		return this.sizeX * this.sizeY * this.sizeZ;
	}

	/** Blocks that are not air. */
	public int nonAirBlocks() {
		return this.nonAir;
	}

	/** Block at a relative position; air outside the map. */
	public BlockState getState(int x, int y, int z) {
		if (x < 0 || y < 0 || z < 0 || x >= this.sizeX || y >= this.sizeY || z >= this.sizeZ) {
			return Blocks.AIR.defaultBlockState();
		}

		return this.palette.get(this.blocks[index(x, y, z)]);
	}

	/** The map's box when its minimum corner is at {@code origin}. */
	public BoundingBox boundsAt(BlockPos origin) {
		return new BoundingBox(origin.getX(), origin.getY(), origin.getZ(),
				origin.getX() + this.sizeX - 1, origin.getY() + this.sizeY - 1, origin.getZ() + this.sizeZ - 1);
	}

	public List<Spawn> spawns() {
		return this.spawns;
	}

	public Map<String, MapObject> objects() {
		return this.objects;
	}

	public Optional<MapObject> object(String objectId) {
		return Optional.ofNullable(this.objects.get(objectId));
	}

	/** Groups of positions where objectives can appear; a round picks some of them by its seed. */
	public Map<String, List<BlockPos>> slots() {
		return this.slots;
	}

	public Map<String, MapZone> zones() {
		return this.zones;
	}

	public Optional<MapZone> zone(String zoneId) {
		return Optional.ofNullable(this.zones.get(zoneId));
	}

	/**
	 * Patrol routes for enemies (stage 4): named lists of points where an enemy's feet stand; an enemy walks them in a
	 * loop, from the first to the last and back to the first.
	 */
	public Map<String, List<BlockPos>> routes() {
		return this.routes;
	}

	public Optional<List<BlockPos>> route(String name) {
		return Optional.ofNullable(this.routes.get(name));
	}

	/** Places worth a look when enemies search an area (room corners, behind shelves). */
	public List<BlockPos> searchPoints() {
		return this.searchPoints;
	}

	/** Zones enemies never path through (ducts and other places only players use). */
	public Map<String, MapZone> forbidden() {
		return this.forbidden;
	}

	/**
	 * Places where a tripwire may hang (stage 6): each is a line of blocks across a corridor or a doorway. A round hangs
	 * some of them, chosen by its seed.
	 */
	public List<List<BlockPos>> tripwires() {
		return this.tripwires;
	}

	/** Zones whose id starts with this are rooms: the team's panel shows which one a player is in. */
	public static final String ROOM_PREFIX = "room_";
	/** A script action that names an object with this at the end means every object whose id starts with the rest. */
	public static final String GROUP_SUFFIX = "*";

	/**
	 * The room a relative position is in, as a lang key ({@code map.<namespace>.<map>.room.<name>} for the zone
	 * {@code room_<name>}); empty outside every room. Of rooms that overlap, the smallest wins.
	 */
	public Optional<String> roomAt(int x, int y, int z) {
		MapZone best = null;
		long bestVolume = Long.MAX_VALUE;

		for (MapZone zone : this.zones.values()) {
			if (!zone.id().startsWith(ROOM_PREFIX) || x < zone.min().getX() || x > zone.max().getX() || y < zone.min().getY() || y > zone.max().getY()
					|| z < zone.min().getZ() || z > zone.max().getZ()) {
				continue;
			}

			long volume = (long) (zone.max().getX() - zone.min().getX() + 1) * (zone.max().getY() - zone.min().getY() + 1)
					* (zone.max().getZ() - zone.min().getZ() + 1);

			if (volume < bestVolume) {
				best = zone;
				bestVolume = volume;
			}
		}

		return best == null ? Optional.empty() : Optional.of(roomKey(best.id()));
	}

	/** The lang key of a room zone of this map. */
	public String roomKey(String zoneId) {
		return "map." + this.id.getNamespace() + "." + this.id.getPath() + ".room." + zoneId.substring(ROOM_PREFIX.length());
	}

	private int index(int x, int y, int z) {
		return (y * this.sizeZ + z) * this.sizeX + x;
	}

	@Override
	public String toString() {
		return "MapTemplate[" + this.id + ", " + this.sizeX + "x" + this.sizeY + "x" + this.sizeZ + "]";
	}

	/**
	 * A spawn point.
	 *
	 * @param pos relative position of the block the player stands in
	 * @param yaw facing: 0 south, 90 west, 180 north, -90 east
	 */
	public record Spawn(BlockPos pos, float yaw) {
	}

	/** Builds a template block by block. Later calls overwrite earlier ones. */
	public static final class Builder {
		private final Identifier id;
		private final int sizeX;
		private final int sizeY;
		private final int sizeZ;
		private final List<BlockState> palette = new ArrayList<>();
		private final Map<BlockState, Short> paletteIndex = new HashMap<>();
		private final short[] blocks;
		private final List<Spawn> spawns = new ArrayList<>();
		private final Map<String, MapObject> objects = new LinkedHashMap<>();
		private final Map<String, List<BlockPos>> slots = new LinkedHashMap<>();
		private final Map<String, MapZone> zones = new LinkedHashMap<>();
		private final Map<String, List<BlockPos>> routes = new LinkedHashMap<>();
		private final List<BlockPos> searchPoints = new ArrayList<>();
		private final Map<String, MapZone> forbidden = new LinkedHashMap<>();
		private final List<List<BlockPos>> tripwires = new ArrayList<>();

		private Builder(Identifier id, int sizeX, int sizeY, int sizeZ) {
			if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
				throw new IllegalArgumentException("map size must be positive: " + sizeX + "x" + sizeY + "x" + sizeZ);
			}

			this.id = id;
			this.sizeX = sizeX;
			this.sizeY = sizeY;
			this.sizeZ = sizeZ;
			this.blocks = new short[sizeX * sizeY * sizeZ];
			paletteIndex(Blocks.AIR.defaultBlockState());
		}

		public int sizeX() {
			return this.sizeX;
		}

		public int sizeY() {
			return this.sizeY;
		}

		public int sizeZ() {
			return this.sizeZ;
		}

		public Builder set(int x, int y, int z, BlockState state) {
			checkInside(x, y, z);
			this.blocks[(y * this.sizeZ + z) * this.sizeX + x] = paletteIndex(state);
			return this;
		}

		public BlockState get(int x, int y, int z) {
			checkInside(x, y, z);
			return this.palette.get(this.blocks[(y * this.sizeZ + z) * this.sizeX + x]);
		}

		/** Fills the box between two corners (inclusive, any order). */
		public Builder fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockState state) {
			for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
				for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
					for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
						set(x, y, z, state);
					}
				}
			}

			return this;
		}

		/** Fills only the four vertical sides of a box. */
		public Builder walls(int x1, int y1, int z1, int x2, int y2, int z2, BlockState state) {
			int minX = Math.min(x1, x2);
			int maxX = Math.max(x1, x2);
			int minZ = Math.min(z1, z2);
			int maxZ = Math.max(z1, z2);
			fill(minX, y1, minZ, maxX, y2, minZ, state);
			fill(minX, y1, maxZ, maxX, y2, maxZ, state);
			fill(minX, y1, minZ, minX, y2, maxZ, state);
			fill(maxX, y1, minZ, maxX, y2, maxZ, state);
			return this;
		}

		public Builder spawn(int x, int y, int z, float yaw) {
			checkInside(x, y, z);
			this.spawns.add(new Spawn(new BlockPos(x, y, z), yaw));
			return this;
		}

		/** Places {@code state} and marks it as an object the objectives can refer to. */
		public Builder object(String objectId, int x, int y, int z, BlockState state) {
			return object(objectId, x, y, z, state, null);
		}

		/** Same, with a player-facing label (a lang key), e.g. the colour of a button. */
		public Builder object(String objectId, int x, int y, int z, BlockState state, String label) {
			set(x, y, z, state);

			if (this.objects.put(objectId, new MapObject(objectId, new BlockPos(x, y, z), Optional.ofNullable(label))) != null) {
				throw new IllegalArgumentException("duplicate object " + objectId + " in map " + this.id);
			}

			return this;
		}

		/** Adds a position to a slot group (where a round may place an objective). */
		public Builder slot(String group, int x, int y, int z) {
			checkInside(x, y, z);
			this.slots.computeIfAbsent(group, key -> new ArrayList<>()).add(new BlockPos(x, y, z));
			return this;
		}

		/** A named zone: the blocks between two corners, inclusive. */
		public Builder zone(String zoneId, int x1, int y1, int z1, int x2, int y2, int z2) {
			checkInside(x1, y1, z1);
			checkInside(x2, y2, z2);
			BlockPos min = new BlockPos(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2));
			BlockPos max = new BlockPos(Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));

			if (this.zones.put(zoneId, new MapZone(zoneId, min, max)) != null) {
				throw new IllegalArgumentException("duplicate zone " + zoneId + " in map " + this.id);
			}

			return this;
		}

		/** A patrol route for enemies: points {x, y, z} where an enemy's feet stand, walked in a loop. */
		public Builder route(String name, int[]... points) {
			if (points.length == 0) {
				throw new IllegalArgumentException("route " + name + " of map " + this.id + " has no points");
			}

			List<BlockPos> route = new ArrayList<>();

			for (int[] point : points) {
				checkInside(point[0], point[1], point[2]);
				route.add(new BlockPos(point[0], point[1], point[2]));
			}

			if (this.routes.put(name, route) != null) {
				throw new IllegalArgumentException("duplicate route " + name + " in map " + this.id);
			}

			return this;
		}

		/** A place enemies look at when they search the area around it. */
		public Builder searchPoint(int x, int y, int z) {
			checkInside(x, y, z);
			this.searchPoints.add(new BlockPos(x, y, z));
			return this;
		}

		/** A box enemies never path through (a duct, a crawlspace). */
		public Builder forbid(String zoneId, int x1, int y1, int z1, int x2, int y2, int z2) {
			checkInside(x1, y1, z1);
			checkInside(x2, y2, z2);
			BlockPos min = new BlockPos(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2));
			BlockPos max = new BlockPos(Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));

			if (this.forbidden.put(zoneId, new MapZone(zoneId, min, max)) != null) {
				throw new IllegalArgumentException("duplicate forbidden zone " + zoneId + " in map " + this.id);
			}

			return this;
		}

		/** A place where a tripwire may hang: the blocks of its line {x, y, z}, side by side (stage 6). */
		public Builder tripwire(int[]... cells) {
			if (cells.length == 0) {
				throw new IllegalArgumentException("a tripwire of map " + this.id + " has no blocks");
			}

			List<BlockPos> line = new ArrayList<>();

			for (int[] cell : cells) {
				checkInside(cell[0], cell[1], cell[2]);
				line.add(new BlockPos(cell[0], cell[1], cell[2]));
			}

			this.tripwires.add(line);
			return this;
		}

		public MapTemplate build() {
			if (this.spawns.isEmpty()) {
				throw new IllegalStateException("map " + this.id + " has no spawn points");
			}

			return new MapTemplate(this);
		}

		private short paletteIndex(BlockState state) {
			Short existing = this.paletteIndex.get(state);

			if (existing != null) {
				return existing;
			}

			if (this.palette.size() >= Short.MAX_VALUE) {
				throw new IllegalStateException("map " + this.id + " uses too many block states");
			}

			short index = (short) this.palette.size();
			this.palette.add(state);
			this.paletteIndex.put(state, index);
			return index;
		}

		private void checkInside(int x, int y, int z) {
			if (x < 0 || y < 0 || z < 0 || x >= this.sizeX || y >= this.sizeY || z >= this.sizeZ) {
				throw new IllegalArgumentException("position " + x + " " + y + " " + z + " is outside map " + this.id
						+ " (" + this.sizeX + "x" + this.sizeY + "x" + this.sizeZ + ")");
			}
		}
	}
}
