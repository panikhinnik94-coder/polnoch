package dev.polnoch.stealth;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.data.balance.BalanceDefinition;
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
 * <p>Stage 10: the players hear the world the same way. A client carries every sound of the pavilion over the same
 * rooms with the same costs ({@link #over}, {@link #arrival}): it learns not only how far the sound has come but which
 * way it comes in — from the sound itself, or from the last doorway on its way — and how much of the way was walls and
 * closed doors (what muffles it).
 */
public final class RoomSound extends SoundField {
	/** Blocks a line may cross before it gives up (louder noises do not exist: radii are at most 128). */
	private static final int MAX_RAY = 400;

	private final Level level;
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
	private int work;
	private int taken;

	private RoomSound(Level level, RoomGraph.Placed rooms, Vec3 source, double radius, double doorCost, double wallCost, RoomGraph.Spot spot) {
		super(source, radius);
		this.level = level;
		this.rooms = rooms;
		this.doorCost = doorCost;
		this.wallCost = wallCost;
		this.spot = spot;
		this.first = passage(level, BlockPos.containing(source)) == Passage.DOOR ? doorCost : 0.0;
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

		return Math.min(throughRooms(at), throughWalls(at));
	}

	/** How the sound gets to {@code at}: the cheaper of the two ways, with where it comes in from. */
	public Arrival arrival(Vec3 at) {
		Arrival none = new Arrival(Double.POSITIVE_INFINITY, source(), 0.0, 0);

		if (radius() <= 0) {
			return none;
		}

		Arrival rooms = arrivalThroughRooms(at);
		double walls = throughWalls(at);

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
		RoomGraph.Portal last = null;
		double best = Double.POSITIVE_INFINITY;

		for (int area : there) {
			for (RoomGraph.Portal portal : graph.portalsOf(area)) {
				double cost = costs[portal.index()];

				if (Double.isFinite(cost) && cost + this.rooms.center(portal).distanceTo(at) < best) {
					best = cost + this.rooms.center(portal).distanceTo(at);
					last = portal;
				}
			}
		}

		if (last == null || best > radius()) {
			return none;
		}

		// The doorway is heard at the height of the ears, not at its floor.
		Vec3 doorway = this.rooms.center(last).add(0.0, 1.2, 0.0);
		return new Arrival(best, doorway, this.shut[last.index()], this.hops[last.index()]);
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
			for (RoomGraph.Portal portal : graph.portalsOf(area)) {
				double cost = costs[portal.index()];

				if (Double.isFinite(cost)) {
					best = Math.min(best, cost + this.rooms.center(portal).distanceTo(at));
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
		double[] dist = new double[graph.portals().size()];
		double[] closed = new double[graph.portals().size()];
		int[] crossed = new int[graph.portals().size()];
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));

		if (this.spot.portal() >= 0) {
			RoomGraph.Portal portal = graph.portals().get(this.spot.portal());
			dist[portal.index()] = this.first + doors(portal);
			closed[portal.index()] = dist[portal.index()];
			crossed[portal.index()] = 1;
			open.add(new double[] {dist[portal.index()], portal.index()});
		} else {
			for (RoomGraph.Portal portal : graph.portalsOf(this.spot.area())) {
				double doors = doors(portal);
				double cost = this.first + source().distanceTo(this.rooms.center(portal)) + doors;

				if (cost <= radius() && cost < dist[portal.index()]) {
					dist[portal.index()] = cost;
					closed[portal.index()] = this.first + doors;
					crossed[portal.index()] = 1;
					open.add(new double[] {cost, portal.index()});
				}
			}
		}

		while (!open.isEmpty()) {
			double[] entry = open.poll();
			int index = (int) entry[1];

			if (entry[0] > dist[index]) {
				continue;
			}

			RoomGraph.Portal portal = graph.portals().get(index);
			Vec3 at = this.rooms.center(portal);

			for (int area : portal.areas()) {
				for (RoomGraph.Portal next : graph.portalsOf(area)) {
					if (next.index() == index) {
						continue;
					}

					this.work++;
					double doors = doors(next);
					double cost = dist[index] + at.distanceTo(this.rooms.center(next)) + doors;

					if (cost <= radius() && cost < dist[next.index()]) {
						dist[next.index()] = cost;
						closed[next.index()] = closed[index] + doors;
						crossed[next.index()] = crossed[index] + 1;
						open.add(new double[] {cost, next.index()});
					}
				}
			}
		}

		this.portals = dist;
		this.shut = closed;
		this.hops = crossed;
		return dist;
	}

	/** What the doors of a portal add: nothing when one of them is open, the cost of a closed door otherwise. */
	private double doors(RoomGraph.Portal portal) {
		if (portal.doors().isEmpty()) {
			return 0.0;
		}

		for (BlockPos door : this.rooms.doors(portal)) {
			if (passage(this.level, door) != Passage.DOOR) {
				return 0.0;
			}
		}

		return this.doorCost;
	}

	/** The straight line through the blocks between the noise and the listener (a 3D walk over the blocks it crosses). */
	private double throughWalls(Vec3 at) {
		int[] crossed = new int[1];
		double cost = ray(this.level, source(), at, radius(), this.first, this.doorCost, this.wallCost, crossed);
		this.work += crossed[0];
		return cost;
	}

	/**
	 * A sound that goes straight to a listener, where there are no rooms to carry it (a map without rooms, a sound in a
	 * duct): the line between them, with what the walls and closed doors on it cost. Stage 10: the client's sounds off
	 * the room graph.
	 */
	public static Arrival straight(Level level, Vec3 source, Vec3 at, double radius, double doorCost, double wallCost) {
		double first = passage(level, BlockPos.containing(source)) == Passage.DOOR ? doorCost : 0.0;
		double cost = radius <= 0 ? Double.POSITIVE_INFINITY : ray(level, source, at, radius, first, doorCost, wallCost, new int[1]);
		return new Arrival(cost, source, Double.isFinite(cost) ? Math.max(0.0, cost - source.distanceTo(at)) : 0.0, 0);
	}

	/**
	 * The cost of the line from {@code from} to {@code at}: its length, {@code first}, and what every solid block and
	 * closed door it crosses costs; infinite when that is more than {@code radius}. {@code crossed[0]} counts the blocks
	 * looked at.
	 */
	private static double ray(Level level, Vec3 from, Vec3 at, double radius, double first, double doorCost, double wallCost, int[] crossed) {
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
			cost += switch (passage(level, cursor.set(x, y, z))) {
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
