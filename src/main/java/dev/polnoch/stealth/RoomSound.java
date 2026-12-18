package dev.polnoch.stealth;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.core.LoadedBlocks;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.map.PortalHeap;
import dev.polnoch.map.RoomGraph;

/**
 * How far a noise gets on a map with rooms (stage 12): over the room graph, without a flood over the blocks. The
 * cheapest of two ways counts, with the costs of {@link SoundField}:
 *
 * <ul>
 *     <li><b>through the rooms</b> — straight across the room of the noise to one of its portals, from portal to
 *     portal across the rooms between them, then straight to the listener; a portal with closed doors costs
 *     {@code stealth.door_cost} more;</li>
 *     <li><b>straight through the walls</b> — the line from the noise to the listener, every solid block on it costing
 *     {@code stealth.wall_cost} more and every closed door, locker or crate {@code door_cost} more.</li>
 * </ul>
 * A listener hears the noise with strength {@code 1 − cost / radius}, as before. The way over the portals is found once
 * per noise (the first time someone listens), the line once per listener. So the alarm of the archive, 48 blocks loud,
 * costs a hundred portals and a ray per orderly instead of a flood of tens of thousands of blocks.
 *
 * <p>v0.6.3 (Issue #24, «займись плотно оптимизацией»): the way over the portals reads what the graph worked out once
 * (the portals each portal leads to and how far, {@link RoomGraph#next}) and looks at the doors of a portal once per
 * noise, not at every step — in the big hospital a loud noise went over 30 000 pairs of portals, a door looked up and an
 * object or two made at each, and took up to 85 ms of a tick. The line through the walls goes no farther than the way
 * over the rooms already reaches: it only counts where it is cheaper.
 *
 * <p>Stage 10: the players hear the world the same way. A client carries every sound of the pavilion over the same
 * rooms with the same costs ({@link #over}, {@link #arrival}): it learns not only how far the sound has come but which
 * way it comes in — from the sound itself, or from the last doorway on its way — and how much of the way was walls and
 * closed doors (what muffles it).
 */
public final class RoomSound extends SoundField {
	/** Blocks a line may cross before it gives up (louder noises do not exist: radii are at most 128). */
	private static final int MAX_RAY = 400;

	/** v0.6.3: the blocks of the doors and the rays, read straight from their chunks. */
	private final LoadedBlocks blocks;
	private final RoomGraph.Placed rooms;
	private final double doorCost;
	private final double wallCost;
	private final RoomGraph.Spot spot;
	/** The cost of getting out of a shut locker or crate the noise was made in. */
	private final double first;
	private double[] portals;
	/** What of the way to each portal is closed doors (the rest is distance). */
	private double[] shut;
	/** How many portals the way to each portal goes through, itself included. */
	private int[] hops;
	/** v0.6.3: what the doors of each portal add, looked at once (NaN: not yet). */
	private double[] doorCosts;
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	private int work;
	private int taken;

	private RoomSound(Level level, RoomGraph.Placed rooms, Vec3 source, double radius, double doorCost, double wallCost, RoomGraph.Spot spot) {
		super(source, radius);
		this.blocks = new LoadedBlocks(level);
		this.rooms = rooms;
		this.doorCost = doorCost;
		this.wallCost = wallCost;
		this.spot = spot;
		this.first = passage(this.blocks, BlockPos.containing(source)) == Passage.DOOR ? doorCost : 0.0;
	}

	/**
	 * How a sound gets to a listener.
	 *
	 * @param cost    the length of its way with what the doors and walls on it cost, blocks; infinite where it does not
	 *                reach
	 * @param from    where it comes in from: the sound itself when the way is straight, otherwise the last portal on it
	 * @param blocked what of the cost is closed doors and walls, blocks (0 — an open way)
	 * @param portals how many portals the way goes through (0 — the same room, or straight through the walls)
	 */
	public record Arrival(double cost, Vec3 from, double blocked, int portals) {
		public boolean reaches() {
			return Double.isFinite(this.cost);
		}
	}

	/** The noise over the rooms of the map, or empty when it was made off them (in a duct). */
	public static Optional<SoundField> spread(Level level, RoomGraph.Placed rooms, Vec3 source, double radius, BalanceDefinition.Stealth rules) {
		return over(level, rooms, source, radius, rules.doorCost(), rules.wallCost()).map(sound -> (SoundField) sound);
	}

	/**
	 * A sound over the rooms of the map with these costs of a closed door and of a wall, or empty when it was made off
	 * the rooms. The same as {@link #spread}; the client, which has no balance, asks with the costs its server sent.
	 */
	public static Optional<RoomSound> over(Level level, RoomGraph.Placed rooms, Vec3 source, double radius, double doorCost, double wallCost) {
		if (rooms.graph().isEmpty()) {
			return Optional.empty();
		}

		return rooms.locate(source).map(spot -> new RoomSound(level, rooms, source, radius, doorCost, wallCost, spot));
	}

	@Override
	public double cost(Vec3 at) {
		if (radius() <= 0) {
			return Double.POSITIVE_INFINITY;
		}

		double rooms = throughRooms(at);
		return Math.min(rooms, throughWalls(at, Math.min(radius(), rooms)));
	}

	/** How the sound gets to {@code at}: the cheaper of the two ways, with where it comes in from. */
	public Arrival arrival(Vec3 at) {
		Arrival none = new Arrival(Double.POSITIVE_INFINITY, source(), 0.0, 0);

		if (radius() <= 0) {
			return none;
		}

		Arrival rooms = arrivalThroughRooms(at);
		double walls = throughWalls(at, Math.min(radius(), rooms.cost()));

		if (!rooms.reaches() && Double.isInfinite(walls)) {
			return none;
		}

		if (walls <= rooms.cost()) {
			return new Arrival(walls, source(), Math.max(0.0, walls - source().distanceTo(at)), 0);
		}

		return rooms;
	}

	/** The way across rooms and portals, with the last portal on it. */
	private Arrival arrivalThroughRooms(Vec3 at) {
		Arrival none = new Arrival(Double.POSITIVE_INFINITY, source(), 0.0, 0);
		Optional<RoomGraph.Spot> listener = this.rooms.locate(at);

		if (listener.isEmpty()) {
			return none;
		}

		RoomGraph graph = this.rooms.graph();
		List<Integer> here = this.spot.areas(graph);
		List<Integer> there = listener.get().areas(graph);

		for (int area : there) {
			if (here.contains(area)) {
				return new Arrival(this.first + source().distanceTo(at), source(), this.first, 0);
			}
		}

		double[] costs = portalCosts();
		int last = -1;
		double best = Double.POSITIVE_INFINITY;

		for (int area : there) {
			for (int portal : graph.portalNumbersOf(area)) {
				double cost = costs[portal];

				if (Double.isFinite(cost)) {
					double whole = cost + this.rooms.distanceToCenter(portal, at);

					if (whole < best) {
						best = whole;
						last = portal;
					}
				}
			}
		}

		if (last < 0 || best > radius()) {
			return none;
		}

		// The doorway is heard at the height of the ears, not at its floor.
		Vec3 doorway = this.rooms.center(graph.portals().get(last)).add(0.0, 1.2, 0.0);
		return new Arrival(best, doorway, this.shut[last], this.hops[last]);
	}

	@Override
	public int size() {
		return this.work;
	}

	@Override
	public int takeWork() {
		int fresh = this.work - this.taken;
		this.taken = this.work;
		return fresh;
	}

	/** The way across rooms and portals. */
	private double throughRooms(Vec3 at) {
		Optional<RoomGraph.Spot> listener = this.rooms.locate(at);

		if (listener.isEmpty()) {
			return Double.POSITIVE_INFINITY;
		}

		RoomGraph graph = this.rooms.graph();
		List<Integer> here = this.spot.areas(graph);
		List<Integer> there = listener.get().areas(graph);

		for (int area : there) {
			if (here.contains(area)) {
				return this.first + source().distanceTo(at);
			}
		}

		double[] costs = portalCosts();
		double best = Double.POSITIVE_INFINITY;

		for (int area : there) {
			for (int portal : graph.portalNumbersOf(area)) {
				double cost = costs[portal];

				if (Double.isFinite(cost)) {
					best = Math.min(best, cost + this.rooms.distanceToCenter(portal, at));
				}
			}
		}

		return best;
	}

	/** The cost of the way to each portal (and through its doors): Dijkstra from the noise, no farther than its radius. */
	private double[] portalCosts() {
		if (this.portals != null) {
			return this.portals;
		}

		RoomGraph graph = this.rooms.graph();
		int count = graph.portals().size();
		double[] dist = new double[count];
		double[] closed = new double[count];
		int[] crossed = new int[count];
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		this.doorCosts = new double[count];
		Arrays.fill(this.doorCosts, Double.NaN);
		PortalHeap open = new PortalHeap(Math.min(count, 64));

		if (this.spot.portal() >= 0) {
			int portal = this.spot.portal();
			dist[portal] = this.first + doors(portal);
			closed[portal] = dist[portal];
			crossed[portal] = 1;
			open.push(dist[portal], portal);
		} else {
			for (int portal : graph.portalNumbersOf(this.spot.area())) {
				double doors = doors(portal);
				double cost = this.first + this.rooms.distanceToCenter(portal, source()) + doors;

				if (cost <= radius() && cost < dist[portal]) {
					dist[portal] = cost;
					closed[portal] = this.first + doors;
					crossed[portal] = 1;
					open.push(cost, portal);
				}
			}
		}

		while (!open.isEmpty()) {
			double key = open.topKey();
			int index = open.topValue();
			open.pop();

			if (key > dist[index]) {
				continue;
			}

			int[] next = graph.next(index);
			double[] gaps = graph.nextDistance(index);

			for (int k = 0; k < next.length; k++) {
				int to = next[k];
				this.work++;
				double doors = doors(to);
				double cost = dist[index] + gaps[k] + doors;

				if (cost <= radius() && cost < dist[to]) {
					dist[to] = cost;
					closed[to] = closed[index] + doors;
					crossed[to] = crossed[index] + 1;
					open.push(cost, to);
				}
			}
		}

		this.portals = dist;
		this.shut = closed;
		this.hops = crossed;
		return dist;
	}

	/**
	 * What the doors of a portal add: nothing when one of them is open, the cost of a closed door otherwise. Looked at once
	 * per noise (v0.6.3).
	 */
	private double doors(int index) {
		double known = this.doorCosts[index];

		if (!Double.isNaN(known)) {
			return known;
		}

		RoomGraph.Portal portal = this.rooms.graph().portals().get(index);
		double cost = portal.doors().isEmpty() ? 0.0 : this.doorCost;

		for (int i = 0; i < portal.doors().size(); i++) {
			if (passage(this.blocks, this.rooms.door(portal, i, this.cursor)) != Passage.DOOR) {
				cost = 0.0;
				break;
			}
		}

		this.doorCosts[index] = cost;
		return cost;
	}

	/**
	 * The straight line through the blocks between the noise and the listener (a 3D walk over the blocks it crosses);
	 * infinite when it costs more than {@code bound} (the radius, or what the way over the rooms costs: v0.6.3).
	 */
	private double throughWalls(Vec3 at, double bound) {
		int[] crossed = new int[1];
		double cost = ray(this.blocks, source(), at, bound, this.first, this.doorCost, this.wallCost, crossed);
		this.work += crossed[0];
		return cost;
	}

	/**
	 * A sound that goes straight to a listener, where there are no rooms to carry it (a map without rooms, a sound in a
	 * duct): the line between them, with what the walls and closed doors on it cost. Stage 10: the client's sounds off
	 * the room graph.
	 */
	public static Arrival straight(Level level, Vec3 source, Vec3 at, double radius, double doorCost, double wallCost) {
		LoadedBlocks blocks = new LoadedBlocks(level);
		double first = passage(blocks, BlockPos.containing(source)) == Passage.DOOR ? doorCost : 0.0;
		double cost = radius <= 0 ? Double.POSITIVE_INFINITY : ray(blocks, source, at, radius, first, doorCost, wallCost, new int[1]);
		return new Arrival(cost, source, Double.isFinite(cost) ? Math.max(0.0, cost - source.distanceTo(at)) : 0.0, 0);
	}

	/**
	 * The cost of the line from {@code from} to {@code at}: its length, {@code first}, and what every solid block and
	 * closed door it crosses costs; infinite when that is more than {@code radius}. {@code crossed[0]} counts the blocks
	 * looked at.
	 */
	private static double ray(LoadedBlocks blocks, Vec3 from, Vec3 at, double radius, double first, double doorCost, double wallCost, int[] crossed) {
		double cost = first + from.distanceTo(at);

		if (cost > radius) {
			return Double.POSITIVE_INFINITY;
		}

		int x = Mth.floor(from.x);
		int y = Mth.floor(from.y);
		int z = Mth.floor(from.z);
		int endX = Mth.floor(at.x);
		int endY = Mth.floor(at.y);
		int endZ = Mth.floor(at.z);
		double dx = at.x - from.x;
		double dy = at.y - from.y;
		double dz = at.z - from.z;
		int stepX = dx > 0 ? 1 : -1;
		int stepY = dy > 0 ? 1 : -1;
		int stepZ = dz > 0 ? 1 : -1;
		double deltaX = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
		double deltaY = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
		double deltaZ = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);
		double maxX = dx == 0 ? Double.POSITIVE_INFINITY : (stepX > 0 ? x + 1 - from.x : from.x - x) * deltaX;
		double maxY = dy == 0 ? Double.POSITIVE_INFINITY : (stepY > 0 ? y + 1 - from.y : from.y - y) * deltaY;
		double maxZ = dz == 0 ? Double.POSITIVE_INFINITY : (stepZ > 0 ? z + 1 - from.z : from.z - z) * deltaZ;
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		for (int steps = 0; steps < MAX_RAY && (x != endX || y != endY || z != endZ); steps++) {
			if (maxX < maxY && maxX < maxZ) {
				x += stepX;
				maxX += deltaX;
			} else if (maxY < maxZ) {
				y += stepY;
				maxY += deltaY;
			} else {
				z += stepZ;
				maxZ += deltaZ;
			}

			if (x == endX && y == endY && z == endZ) {
				break;
			}

			crossed[0]++;
			cost += switch (passage(blocks, cursor.set(x, y, z))) {
				case OPEN -> 0.0;
				case DOOR -> doorCost;
				case WALL -> wallCost;
			};

			if (cost > radius) {
				return Double.POSITIVE_INFINITY;
			}
		}

		return cost;
	}
}
