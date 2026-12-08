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
 */
public final class RoomSound extends SoundField {
	/** Blocks a line may cross before it gives up (louder noises do not exist: radii are at most 128). */
	private static final int MAX_RAY = 400;

	private final Level level;
	private final RoomGraph.Placed rooms;
	private final BalanceDefinition.Stealth rules;
	private final RoomGraph.Spot spot;
	/** The cost of getting out of a shut locker or crate the noise was made in. */
	private final double first;
	private double[] portals;
	private int work;
	private int taken;

	private RoomSound(Level level, RoomGraph.Placed rooms, Vec3 source, double radius, BalanceDefinition.Stealth rules, RoomGraph.Spot spot) {
		super(source, radius);
		this.level = level;
		this.rooms = rooms;
		this.rules = rules;
		this.spot = spot;
		this.first = passage(level, BlockPos.containing(source)) == Passage.DOOR ? rules.doorCost() : 0.0;
	}

	/** The noise over the rooms of the map, or empty when it was made off them (in a duct). */
	public static Optional<SoundField> spread(Level level, RoomGraph.Placed rooms, Vec3 source, double radius, BalanceDefinition.Stealth rules) {
		if (rooms.graph().isEmpty()) {
			return Optional.empty();
		}

		return rooms.locate(source).map(spot -> new RoomSound(level, rooms, source, radius, rules, spot));
	}

	@Override
	public double cost(Vec3 at) {
		if (radius() <= 0) {
			return Double.POSITIVE_INFINITY;
		}

		return Math.min(throughRooms(at), throughWalls(at));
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
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));

		if (this.spot.portal() >= 0) {
			RoomGraph.Portal portal = graph.portals().get(this.spot.portal());
			dist[portal.index()] = this.first + doors(portal);
			open.add(new double[] {dist[portal.index()], portal.index()});
		} else {
			for (RoomGraph.Portal portal : graph.portalsOf(this.spot.area())) {
				double cost = this.first + source().distanceTo(this.rooms.center(portal)) + doors(portal);

				if (cost <= radius() && cost < dist[portal.index()]) {
					dist[portal.index()] = cost;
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
					double cost = dist[index] + at.distanceTo(this.rooms.center(next)) + doors(next);

					if (cost <= radius() && cost < dist[next.index()]) {
						dist[next.index()] = cost;
						open.add(new double[] {cost, next.index()});
					}
				}
			}
		}

		this.portals = dist;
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

		return this.rules.doorCost();
	}

	/** The straight line through the blocks between the noise and the listener (a 3D walk over the blocks it crosses). */
	private double throughWalls(Vec3 at) {
		Vec3 from = source();
		double cost = this.first + from.distanceTo(at);

		if (cost > radius()) {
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

			this.work++;
			cost += switch (passage(this.level, cursor.set(x, y, z))) {
				case OPEN -> 0.0;
				case DOOR -> this.rules.doorCost();
				case WALL -> this.rules.wallCost();
			};

			if (cost > radius()) {
				return Double.POSITIVE_INFINITY;
			}
		}

		return cost;
	}
}
