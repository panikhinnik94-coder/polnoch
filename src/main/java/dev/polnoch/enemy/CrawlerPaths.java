package dev.polnoch.enemy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.function.Predicate;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.door.InstituteDoorBlock;

/**
 * The ways of a body that climbs (stage 7, «Ползун»): its own A*, in three dimensions, over the cells its small body fits
 * in (nothing solid in the cell; an open door is a way, a closed one a wall) and can cling in — something solid beside,
 * under or over it. So it goes over floors, up walls, along ceilings and through the ducts the other enemies are kept out
 * of ({@code forbidden} zones of the map are no business of this way finder). It likes the ceiling best, the floor least,
 * and a lit cell ({@value #LIGHT_FEAR} and brighter, by the light of the blocks) costs it dearly.
 *
 * <p>A cell's place for the body ({@link #rest}): on the floor, pressed to the ceiling, or against the wall.
 */
public final class CrawlerPaths {
	/** A search gives up after this many cells. */
	public static final int MAX_NODES = 6000;
	/** The height of the body (its entity type): pressed to a ceiling, its feet are this much below it. */
	static final double BODY = 0.7;
	/** Cells this lit (block light) are where it would rather not go. */
	static final int LIGHT_FEAR = 9;
	private static final double LIT_COST = 4.0;
	private static final double CEILING_COST = 1.0;
	private static final double WALL_COST = 1.2;
	private static final double FLOOR_COST = 1.4;
	private static final int[][] STEPS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1},
			{1, 0, 1}, {1, 0, -1}, {-1, 0, 1}, {-1, 0, -1}};
	private static final byte UNKNOWN = 0;
	private static final byte BLOCKED = 1;
	private static final byte FREE = 2;

	private final Level level;
	private final Predicate<BlockPos> inside;
	private final Long2ByteOpenHashMap cells = new Long2ByteOpenHashMap();
	private int expanded;

	public CrawlerPaths(Level level, Predicate<BlockPos> inside) {
		this.level = level;
		this.inside = inside;
		this.cells.defaultReturnValue(UNKNOWN);
	}

	/** Cells expanded by the last search (the tick budget counts them as cells of ways). */
	public int expanded() {
		return this.expanded;
	}

	/** Whether the body fits in the cell and has something to cling to there. */
	public boolean passable(BlockPos pos) {
		long key = pos.asLong();
		byte cached = this.cells.get(key);

		if (cached != UNKNOWN) {
			return cached == FREE;
		}

		boolean free = this.inside.test(pos) && empty(pos) && clings(pos);
		this.cells.put(key, free ? FREE : BLOCKED);
		return free;
	}

	/** Nothing solid in the cell for the small body: air, a wire, a carpet's air above it, an open door. */
	private boolean empty(BlockPos pos) {
		BlockState state = this.level.getBlockState(pos);

		if (state.getBlock() instanceof InstituteDoorBlock || state.getBlock() instanceof DoorBlock) {
			return state.getValue(DoorBlock.OPEN);
		}

		return state.getCollisionShape(this.level, pos).isEmpty();
	}

	private boolean solid(BlockPos pos) {
		return !this.level.getBlockState(pos).getCollisionShape(this.level, pos).isEmpty();
	}

	private boolean clings(BlockPos pos) {
		for (int i = 0; i < 6; i++) {
			if (solid(pos.offset(STEPS[i][0], STEPS[i][1], STEPS[i][2]))) {
				return true;
			}
		}

		return false;
	}

	/** The passable cell nearest to {@code pos} (itself or around it within {@code radius}), or null. */
	public BlockPos nearest(BlockPos pos, int radius) {
		if (passable(pos)) {
			return pos;
		}

		BlockPos best = null;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -radius; dy <= radius; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					BlockPos candidate = pos.offset(dx, dy, dz);
					double distance = dx * dx + dy * dy + dz * dz;

					if (distance < bestDistance && passable(candidate)) {
						best = candidate;
						bestDistance = distance;
					}
				}
			}
		}

		return best;
	}

	/**
	 * A way from where the body is to {@code to}: within {@code tolerance} blocks of the goal's cell ends it; with
	 * {@code partial}, an unreachable goal gives the way to the cell closest to it.
	 */
	public Optional<List<EnemyPaths.Waypoint>> find(Vec3 from, Vec3 to, double tolerance, boolean partial) {
		this.expanded = 0;
		BlockPos start = nearest(BlockPos.containing(from.x, from.y + BODY / 2.0, from.z), 1);
		BlockPos goal = nearest(BlockPos.containing(to.x, to.y + 0.1, to.z), 2);

		if (start == null) {
			return Optional.empty();
		}

		if (goal == null) {
			if (!partial) {
				return Optional.empty();
			}

			goal = BlockPos.containing(to);
		}

		long startKey = start.asLong();
		Long2DoubleOpenHashMap costs = new Long2DoubleOpenHashMap();
		costs.defaultReturnValue(Double.POSITIVE_INFINITY);
		Long2LongOpenHashMap parents = new Long2LongOpenHashMap();
		PriorityQueue<Node> open = new PriorityQueue<>();
		costs.put(startKey, 0.0);
		open.add(new Node(startKey, 0.0, distance(start, goal)));
		long best = startKey;
		double bestH = distance(start, goal);

		while (!open.isEmpty() && this.expanded < MAX_NODES) {
			Node node = open.poll();

			if (node.cost() > costs.get(node.pos())) {
				continue;
			}

			this.expanded++;
			BlockPos cell = BlockPos.of(node.pos());
			double h = distance(cell, goal);

			if (h <= Math.max(0.5, tolerance)) {
				return Optional.of(build(parents, startKey, node.pos()));
			}

			if (h < bestH) {
				bestH = h;
				best = node.pos();
			}

			for (int[] step : STEPS) {
				BlockPos next = cell.offset(step[0], step[1], step[2]);
				boolean diagonal = step[0] != 0 && step[2] != 0;

				if (!passable(next) || diagonal && (!passable(cell.offset(step[0], 0, 0)) || !passable(cell.offset(0, 0, step[2])))) {
					continue;
				}

				double cost = node.cost() + (diagonal ? Math.sqrt(2.0) : 1.0) * surface(next) + (lit(next) ? LIT_COST : 0.0);
				long key = next.asLong();

				if (cost < costs.get(key)) {
					costs.put(key, cost);
					parents.put(key, node.pos());
					open.add(new Node(key, cost, cost + distance(next, goal)));
				}
			}
		}

		if (partial && best != startKey) {
			return Optional.of(build(parents, startKey, best));
		}

		return Optional.empty();
	}

	/** What crawling through a cell costs: the ceiling is its way, the floor the most exposed. */
	private double surface(BlockPos pos) {
		if (solid(pos.above())) {
			return CEILING_COST;
		}

		return solid(pos.below()) ? FLOOR_COST : WALL_COST;
	}

	private boolean lit(BlockPos pos) {
		return this.level.getMaxLocalRawBrightness(pos) >= LIGHT_FEAR;
	}

	/** Where the body rests in a cell: on its floor, pressed to its ceiling, or against a wall. */
	public static Vec3 rest(Level level, BlockPos cell) {
		boolean floor = !level.getBlockState(cell.below()).getCollisionShape(level, cell.below()).isEmpty();
		boolean ceiling = !level.getBlockState(cell.above()).getCollisionShape(level, cell.above()).isEmpty();

		if (floor || !ceiling) {
			return new Vec3(cell.getX() + 0.5, cell.getY() + (floor ? 0.0 : 0.15), cell.getZ() + 0.5);
		}

		return new Vec3(cell.getX() + 0.5, cell.getY() + 1.0 - BODY - 0.02, cell.getZ() + 0.5);
	}

	private List<EnemyPaths.Waypoint> build(Long2LongOpenHashMap parents, long startKey, long endKey) {
		List<BlockPos> cells = new ArrayList<>();
		long key = endKey;
		cells.add(BlockPos.of(key));

		while (key != startKey && parents.containsKey(key)) {
			key = parents.get(key);
			cells.add(BlockPos.of(key));
		}

		Collections.reverse(cells);
		List<EnemyPaths.Waypoint> points = new ArrayList<>();

		for (int i = 0; i < cells.size(); i++) {
			BlockPos cell = cells.get(i);

			// A point where the way keeps its direction (and its surface) is not needed.
			if (i > 0 && i < cells.size() - 1 && straight(cells.get(i - 1), cell, cells.get(i + 1))) {
				continue;
			}

			points.add(new EnemyPaths.Waypoint(rest(this.level, cell), cell, null));
		}

		return points;
	}

	private boolean straight(BlockPos before, BlockPos cell, BlockPos after) {
		return cell.getX() - before.getX() == after.getX() - cell.getX() && cell.getY() - before.getY() == after.getY() - cell.getY()
				&& cell.getZ() - before.getZ() == after.getZ() - cell.getZ() && surface(before) == surface(after);
	}

	private static double distance(BlockPos a, BlockPos b) {
		double dx = a.getX() - b.getX();
		double dy = a.getY() - b.getY();
		double dz = a.getZ() - b.getZ();
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private record Node(long pos, double cost, double estimate) implements Comparable<Node> {
		@Override
		public int compareTo(Node other) {
			return Double.compare(this.estimate, other.estimate);
		}
	}
}
