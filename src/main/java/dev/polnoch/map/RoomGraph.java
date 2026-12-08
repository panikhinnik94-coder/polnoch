package dev.polnoch.map;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The rooms of a map as a graph (stage 12): what the enemies find their ways by and what noises spread over.
 *
 * <ul>
 *     <li>An <b>area</b> is a node: the cells of one room (a zone {@code room_*}) an enemy stands in that are joined
 *     without a door — a corridor cut by fire doors is two or three areas. The package gives each area its box; the
 *     area of a cell is the smallest area box around it ({@code tools/maplib.py} checks that boxes never claim the cells
 *     of another area).</li>
 *     <li>A <b>portal</b> is a way between areas: a doorway (with the door in it), an arch, the cells where two rooms
 *     meet without a wall; a portal of one area is an alcove of its room.</li>
 * </ul>
 * The generator builds the graph from the blocks and the rooms of a plan and writes it into the package ({@code
 * areas}, {@code portals}); a map without rooms (Полигон-0) has an empty graph, and its enemies find their ways and its
 * noises spread over the blocks as before. Coordinates are relative to the map's minimum corner; {@link Placed} is the
 * graph where a round put the map.
 */
public final class RoomGraph {
	public static final RoomGraph EMPTY = new RoomGraph(1, 1, 1, List.of(), List.of());
	/** How far below a point {@link Placed#locate} looks for the floor of its room. */
	static final int LOOK_DOWN = 4;

	private final int sizeX;
	private final int sizeY;
	private final int sizeZ;
	private final List<Area> areas;
	private final List<Portal> portals;
	private final List<List<Portal>> portalsOf;
	/** The area of each cell of the map (-1: none), by the rule of the smallest box. */
	private final int[] areaAt;
	private final Long2IntOpenHashMap portalAt = new Long2IntOpenHashMap();

	/**
	 * An area.
	 *
	 * @param index its number in the graph
	 * @param room  the zone {@code room_*} it is part of
	 * @param min   the minimum corner of the box of its cells
	 * @param max   the maximum corner (inclusive)
	 */
	public record Area(int index, String room, BlockPos min, BlockPos max) {
		public long volume() {
			return (long) (this.max.getX() - this.min.getX() + 1) * (this.max.getY() - this.min.getY() + 1) * (this.max.getZ() - this.min.getZ() + 1);
		}

		public boolean contains(int x, int y, int z) {
			return x >= this.min.getX() && x <= this.max.getX() && y >= this.min.getY() && y <= this.max.getY() && z >= this.min.getZ()
					&& z <= this.max.getZ();
		}
	}

	/**
	 * A portal.
	 *
	 * @param index  its number in the graph
	 * @param areas  the areas it joins (one for an alcove)
	 * @param kind   {@code door}, {@code open}, {@code stairs} or {@code alcove}
	 * @param cells  the cells of the way
	 * @param doors  the lower halves of the doors in it (a double door has two)
	 * @param center where the way is, on its floor (relative)
	 */
	public record Portal(int index, List<Integer> areas, String kind, List<BlockPos> cells, List<BlockPos> doors, Vec3 center) {
	}

	public RoomGraph(int sizeX, int sizeY, int sizeZ, List<Area> areas, List<Portal> portals) {
		this.sizeX = sizeX;
		this.sizeY = sizeY;
		this.sizeZ = sizeZ;
		this.areas = List.copyOf(areas);
		this.portals = List.copyOf(portals);
		this.portalAt.defaultReturnValue(-1);
		List<List<Portal>> of = new ArrayList<>();

		for (int i = 0; i < areas.size(); i++) {
			of.add(new ArrayList<>());
		}

		for (Portal portal : portals) {
			for (int area : portal.areas()) {
				if (area < 0 || area >= areas.size()) {
					throw new IllegalArgumentException("portal " + portal.index() + " joins area " + area + " of " + areas.size());
				}

				of.get(area).add(portal);
			}

			for (BlockPos cell : portal.cells()) {
				this.portalAt.putIfAbsent(cell.asLong(), portal.index());
			}
		}

		this.portalsOf = of.stream().map(Collections::unmodifiableList).toList();
		this.areaAt = new int[areas.isEmpty() ? 0 : sizeX * sizeY * sizeZ];
		Arrays.fill(this.areaAt, -1);
		// The largest boxes first: a smaller box inside a larger one wins its cells.
		List<Area> byVolume = new ArrayList<>(areas);
		byVolume.sort(Comparator.comparingLong(Area::volume).reversed());

		for (Area area : byVolume) {
			for (int y = Math.max(0, area.min().getY()); y <= Math.min(sizeY - 1, area.max().getY()); y++) {
				for (int z = Math.max(0, area.min().getZ()); z <= Math.min(sizeZ - 1, area.max().getZ()); z++) {
					for (int x = Math.max(0, area.min().getX()); x <= Math.min(sizeX - 1, area.max().getX()); x++) {
						this.areaAt[(y * sizeZ + z) * sizeX + x] = area.index();
					}
				}
			}
		}
	}

	public boolean isEmpty() {
		return this.areas.isEmpty();
	}

	public List<Area> areas() {
		return this.areas;
	}

	public List<Portal> portals() {
		return this.portals;
	}

	/** The portals of an area. */
	public List<Portal> portalsOf(int area) {
		return this.portalsOf.get(area);
	}

	/** The area of a relative cell, or -1. */
	public int areaAt(int x, int y, int z) {
		if (this.areaAt.length == 0 || x < 0 || y < 0 || z < 0 || x >= this.sizeX || y >= this.sizeY || z >= this.sizeZ) {
			return -1;
		}

		return this.areaAt[(y * this.sizeZ + z) * this.sizeX + x];
	}

	/** The portal a relative cell is a cell of, or -1. */
	public int portalAt(int x, int y, int z) {
		return this.portalAt.get(BlockPos.asLong(x, y, z));
	}

	/**
	 * The graph where a map stands: world coordinates in, the same answers out.
	 *
	 * @param graph  the graph of the map
	 * @param origin the world position of the map's minimum corner
	 */
	public record Placed(RoomGraph graph, BlockPos origin) {
		/** The area of a world cell, or -1. */
		public int area(BlockPos cell) {
			return this.graph.areaAt(cell.getX() - this.origin.getX(), cell.getY() - this.origin.getY(), cell.getZ() - this.origin.getZ());
		}

		/** The portal of a world cell, or -1. */
		public int portal(BlockPos cell) {
			return this.graph.portalAt(cell.getX() - this.origin.getX(), cell.getY() - this.origin.getY(), cell.getZ() - this.origin.getZ());
		}

		/** Where a portal is, in the world. */
		public Vec3 center(Portal portal) {
			return portal.center().add(this.origin.getX(), this.origin.getY(), this.origin.getZ());
		}

		/** The lower halves of the doors of a portal, in the world. */
		public List<BlockPos> doors(Portal portal) {
			return portal.doors().stream().map(this.origin::offset).toList();
		}

		/**
		 * Where in the graph a point of the world is: the portal or the area of its cell, of the cells below it (a point
		 * at eye height, a bell under the ceiling) or, failing that, of the cells around it. Empty off the graph.
		 */
		public Optional<Spot> locate(Vec3 point) {
			BlockPos cell = BlockPos.containing(point);
			Optional<Spot> spot = column(cell);

			if (spot.isPresent()) {
				return spot;
			}

			Spot best = null;
			double bestDistance = Double.POSITIVE_INFINITY;

			for (int dx = -1; dx <= 1; dx++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (dx == 0 && dz == 0) {
						continue;
					}

					Optional<Spot> near = column(cell.offset(dx, 0, dz));
					double distance = dx * dx + dz * dz;

					if (near.isPresent() && distance < bestDistance) {
						best = near.get();
						bestDistance = distance;
					}
				}
			}

			return Optional.ofNullable(best);
		}

		private Optional<Spot> column(BlockPos cell) {
			// A room is four blocks high: a bell under its ceiling is four cells over the floor the area is the cells of.
			for (int down = 0; down <= LOOK_DOWN; down++) {
				BlockPos at = cell.below(down);
				int portal = portal(at);

				if (portal >= 0) {
					return Optional.of(new Spot(-1, portal));
				}

				int area = area(at);

				if (area >= 0) {
					return Optional.of(new Spot(area, -1));
				}
			}

			return Optional.empty();
		}
	}

	/** Where a point is in the graph: in an area or in a portal (one of the two is -1). */
	public record Spot(int area, int portal) {
		/** The areas the point is in: its area, or every area its portal joins. */
		public List<Integer> areas(RoomGraph graph) {
			return this.area >= 0 ? List.of(this.area) : graph.portals().get(this.portal).areas();
		}
	}
}
