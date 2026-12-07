package dev.polnoch.enemy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.door.Doors;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.stealth.block.HidingBlock;

/**
 * The enemies' own way finding: A* over the blocks an enemy (two blocks tall) can stand in, with doors.
 *
 * <ul>
 *     <li>A cell is a block the enemy's feet can be in: its feet block and the block above let it through, and there is a
 *     floor (the top of the block below, or something low in the feet block itself: a carpet, a slab).</li>
 *     <li>It walks to the eight neighbours (diagonally only where both sides are free, so it never cuts a corner or a
 *     door frame), steps up at most {@value #MAX_STEP} of a block and drops at most {@value #MAX_DROP} blocks. It does
 *     not jump: a barricade a player vaults over is a wall to it, and so is a duct a player crawls through.</li>
 *     <li>A closed door of the Institute is a way with a cost (the enemy opens it, or bursts through when hunting); a
 *     boarded one only when the enemy may break boards (it is hunting); a door with a card reader and a sealed one never.
 *     Lockers, crates and beds are obstacles. Forbidden zones of the map (ducts) and everything outside the map are
 *     closed.</li>
 * </ul>
 *
 * The result is smoothed: straight stretches over flat floor become one segment, doors stay points of their own (the
 * enemy stops in front of them). One instance is one search: the floor heights it reads are cached for its duration.
 */
public final class EnemyPaths {
	/**
	 * A search gives up after expanding this many cells. Both floors of the large map of «Корпус «Белый»» are about
	 * 11 000 cells an enemy can stand in, and the way to a noise right overhead goes round by the far stairs.
	 */
	public static final int MAX_NODES = 24000;
	/** The highest step up an enemy walks, blocks (the step height of mobs). */
	public static final double MAX_STEP = 0.6;
	/** The deepest drop it walks off, blocks. */
	public static final int MAX_DROP = 3;
	/** A floor this much higher than its cell (a slab, not a carpet) lifts the head out of the cell above. */
	static final double LOW = 0.05;
	/** Floors that differ by no more than this are one flat stretch (a carpet's edge). */
	static final double FLAT = 0.1;
	static final double DOOR_COST = 3.0;
	static final double BOARDED_COST = 16.0;
	private static final double UNKNOWN = Double.NEGATIVE_INFINITY;
	private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
	private static final int SMOOTH_LOOKAHEAD = 8;

	private final Level level;
	private final Rules rules;
	private final Long2DoubleOpenHashMap heights = new Long2DoubleOpenHashMap();
	private int expanded;

	public EnemyPaths(Level level, Rules rules) {
		this.level = level;
		this.rules = rules;
		this.heights.defaultReturnValue(UNKNOWN);
	}

	/** What the way finding may use. */
	public interface Rules {
		/** Closed doors (not locked) can be opened. */
		boolean opensDoors();

		/** Boarded doors can be broken through (only while hunting). */
		boolean breaksBoards();

		/** A forbidden zone of the map (a duct). */
		boolean forbidden(BlockPos pos);

		/** Inside the area the enemy may walk (the map). */
		boolean inside(BlockPos pos);
	}

	/**
	 * A point of a path.
	 *
	 * @param pos  where the feet go (the middle of the cell, on its floor)
	 * @param cell the block of the feet
	 * @param door the lower half of a closed door in this cell to open on the way, or null
	 */
	public record Waypoint(Vec3 pos, BlockPos cell, BlockPos door) {
	}

	/** What a block does to an enemy walking through it. */
	enum Pass {
		OPEN,
		DOOR,
		BOARDED,
		BLOCKED
	}

	/** Cells expanded by the last search (for tests and the tick budget). */
	public int expanded() {
		return this.expanded;
	}

	/**
	 * A path from the cell nearest to {@code from} to the cell nearest to {@code to}. With a {@code tolerance}, any cell
	 * within that horizontal distance of the goal ends the path. With {@code partial}, an unreachable goal gives the path
	 * to the reachable cell closest to it.
	 */
	public Optional<List<Waypoint>> find(BlockPos from, BlockPos to, double tolerance, boolean partial) {
		this.expanded = 0;
		BlockPos start = nearestStandable(from, 1);

		if (start == null) {
			return Optional.empty();
		}

		BlockPos goal = nearestStandable(to, 2);

		if (goal == null) {
			if (!partial) {
				return Optional.empty();
			}

			goal = to;
		}

		long startKey = start.asLong();
		Long2DoubleOpenHashMap costs = new Long2DoubleOpenHashMap();
		costs.defaultReturnValue(Double.POSITIVE_INFINITY);
		Long2LongOpenHashMap parents = new Long2LongOpenHashMap();
		PriorityQueue<Node> open = new PriorityQueue<>();
		costs.put(startKey, 0.0);
		open.add(new Node(startKey, 0.0, heuristic(start, goal)));
		long best = startKey;
		double bestH = heuristic(start, goal);
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		while (!open.isEmpty() && this.expanded < MAX_NODES) {
			Node node = open.poll();

			if (node.cost() > costs.get(node.pos())) {
				continue;
			}

			this.expanded++;
			BlockPos cell = BlockPos.of(node.pos());

			if (reached(cell, goal, tolerance)) {
				return Optional.of(build(parents, startKey, node.pos()));
			}

			double h = heuristic(cell, goal);

			if (h < bestH) {
				bestH = h;
				best = node.pos();
			}

			double here = height(cell);

			for (int[] direction : DIRECTIONS) {
				int dx = direction[0];
				int dz = direction[1];
				boolean diagonal = dx != 0 && dz != 0;

				if (diagonal && (!clear(cursor.set(cell.getX() + dx, cell.getY(), cell.getZ())) || !clear(cursor.set(cell.getX(), cell.getY(), cell.getZ() + dz)))) {
					continue;
				}

				double step = diagonal ? Math.sqrt(2.0) : 1.0;
				BlockPos next = step(cell, here, dx, dz);

				if (next == null) {
					continue;
				}

				double cost = node.cost() + step + Math.max(0, cell.getY() - next.getY()) * 0.5 + passCost(next);
				long key = next.asLong();

				if (cost < costs.get(key)) {
					costs.put(key, cost);
					parents.put(key, node.pos());
					open.add(new Node(key, cost, cost + heuristic(next, goal)));
				}
			}
		}

		if (partial && best != startKey) {
			return Optional.of(build(parents, startKey, best));
		}

		return Optional.empty();
	}

	/** Where the feet stand in the cell {@code pos}, or NaN when an enemy cannot stand there. */
	public double height(BlockPos pos) {
		long key = pos.asLong();
		double cached = this.heights.get(key);

		if (cached != UNKNOWN) {
			return cached;
		}

		double value = computeHeight(pos);
		this.heights.put(key, value);
		return value;
	}

	/** The standable cell nearest to {@code pos} (itself, below it, or around it within {@code radius}), or null. */
	public BlockPos nearestStandable(BlockPos pos, int radius) {
		for (int dy : new int[] {0, -1, 1, -2}) {
			BlockPos candidate = pos.offset(0, dy, 0);

			if (!Double.isNaN(height(candidate))) {
				return candidate;
			}
		}

		BlockPos best = null;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (int r = 1; r <= radius; r++) {
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
						continue;
					}

					for (int dy : new int[] {0, -1, 1}) {
						BlockPos candidate = pos.offset(dx, dy, dz);
						double distance = dx * dx + dz * dz + dy * dy * 0.5;

						if (distance < bestDistance && !Double.isNaN(height(candidate))) {
							best = candidate;
							bestDistance = distance;
						}
					}
				}
			}

			if (best != null) {
				return best;
			}
		}

		return null;
	}

	private double computeHeight(BlockPos pos) {
		if (!this.rules.inside(pos) || this.rules.forbidden(pos)) {
			return Double.NaN;
		}

		BlockState feet = this.level.getBlockState(pos);
		Pass feetPass = pass(feet, pos, true);

		if (feetPass == Pass.BLOCKED) {
			return Double.NaN;
		}

		BlockPos headPos = pos.above();

		if (pass(this.level.getBlockState(headPos), headPos, false) == Pass.BLOCKED) {
			return Double.NaN;
		}

		if (feetPass == Pass.OPEN && !feet.isAir() && !(feet.getBlock() instanceof DoorBlock)) {
			VoxelShape shape = feet.getCollisionShape(this.level, pos);

			if (!shape.isEmpty()) {
				// Something low to stand on in the feet block (a carpet, a slab): the head needs the room above.
				double top = shape.max(Direction.Axis.Y);
				BlockPos above = pos.above(2);

				if (top > LOW && pass(this.level.getBlockState(above), above, false) == Pass.BLOCKED) {
					return Double.NaN;
				}

				return pos.getY() + top;
			}
		}

		BlockPos below = pos.below();
		VoxelShape floor = this.level.getBlockState(below).getCollisionShape(this.level, below);

		if (floor.isEmpty() || floor.max(Direction.Axis.Y) < 0.9) {
			return Double.NaN;
		}

		return pos.getY();
	}

	/** What the block {@code state} at {@code pos} does to an enemy's body (its feet block may hold something low). */
	Pass pass(BlockState state, BlockPos pos, boolean feet) {
		if (state.isAir()) {
			return Pass.OPEN;
		}

		Block block = state.getBlock();

		if (block instanceof HidingBlock) {
			return Pass.BLOCKED;
		}

		if (block instanceof InstituteDoorBlock) {
			if (state.getValue(DoorBlock.OPEN)) {
				return Pass.OPEN;
			}

			return switch (state.getValue(InstituteDoorBlock.LOCK)) {
				case NONE -> this.rules.opensDoors() ? Pass.DOOR : Pass.BLOCKED;
				case BOARDED -> this.rules.breaksBoards() ? Pass.BOARDED : Pass.BLOCKED;
				default -> Pass.BLOCKED;
			};
		}

		if (block instanceof DoorBlock) {
			return state.getValue(DoorBlock.OPEN) ? Pass.OPEN : Pass.BLOCKED;
		}

		VoxelShape shape = state.getCollisionShape(this.level, pos);

		if (shape.isEmpty()) {
			return Pass.OPEN;
		}

		return feet && shape.max(Direction.Axis.Y) <= MAX_STEP ? Pass.OPEN : Pass.BLOCKED;
	}

	/** Free for the whole body at feet and head, and not a doorway (diagonal moves need both sides clear). */
	private boolean clear(BlockPos pos) {
		BlockPos head = pos.above();
		return pass(this.level.getBlockState(pos), pos, true) == Pass.OPEN && pass(this.level.getBlockState(head), head, false) == Pass.OPEN
				&& !Double.isNaN(height(pos));
	}

	/** The cell reached by a step from {@code cell} (floor at {@code here}) in direction (dx, dz), or null. */
	private BlockPos step(BlockPos cell, double here, int dx, int dz) {
		BlockPos same = cell.offset(dx, 0, dz);
		double level = height(same);
		// Standing on something low (a slab), the head is higher than the two blocks of the cell: where the body comes
		// down from it, the block over the next cell's head must let it through as well (stage 6, stairs of half steps).
		boolean raised = here - cell.getY() > LOW;
		BlockPos overNext = same.above(2);

		if (!Double.isNaN(level)) {
			if (level - here > MAX_STEP + 1e-6) {
				return null;
			}

			if (raised && level < here - 1e-6 && pass(this.level.getBlockState(overNext), overNext, false) == Pass.BLOCKED) {
				return null;
			}

			// And the other way: stepping up onto something low, the head rises while the body is still in this cell.
			BlockPos overHere = cell.above(2);
			return level > here + 1e-6 && level - same.getY() > LOW && pass(this.level.getBlockState(overHere), overHere, false) == Pass.BLOCKED ? null : same;
		}

		BlockPos up = same.above();
		double upper = height(up);
		BlockPos overHead = cell.above(2);

		if (!Double.isNaN(upper) && upper - here <= MAX_STEP + 1e-6 && pass(this.level.getBlockState(overHead), overHead, false) == Pass.OPEN) {
			return up;
		}

		// Walking off an edge: the column ahead must let the body through, then it drops to the first floor.
		BlockPos head = same.above();

		if (pass(this.level.getBlockState(same), same, false) != Pass.OPEN || pass(this.level.getBlockState(head), head, false) != Pass.OPEN
				|| raised && pass(this.level.getBlockState(overNext), overNext, false) == Pass.BLOCKED) {
			return null;
		}

		for (int drop = 1; drop <= MAX_DROP; drop++) {
			BlockPos down = same.below(drop);

			if (!Double.isNaN(height(down))) {
				return down;
			}

			if (pass(this.level.getBlockState(down), down, false) != Pass.OPEN) {
				return null;
			}
		}

		return null;
	}

	/** Extra cost of entering a cell: a door to open, boards to break. */
	private double passCost(BlockPos cell) {
		BlockPos head = cell.above();
		Pass feet = pass(this.level.getBlockState(cell), cell, true);
		Pass top = pass(this.level.getBlockState(head), head, false);

		if (feet == Pass.BOARDED || top == Pass.BOARDED) {
			return BOARDED_COST;
		}

		return feet == Pass.DOOR || top == Pass.DOOR ? DOOR_COST : 0.0;
	}

	/** The lower half of a closed door in the cell, or null. */
	private BlockPos doorIn(BlockPos cell) {
		BlockPos head = cell.above();
		Pass feet = pass(this.level.getBlockState(cell), cell, true);
		Pass top = pass(this.level.getBlockState(head), head, false);

		if (feet == Pass.DOOR || feet == Pass.BOARDED) {
			return Doors.lowerHalf(this.level, cell).orElse(null);
		}

		if (top == Pass.DOOR || top == Pass.BOARDED) {
			return Doors.lowerHalf(this.level, head).orElse(null);
		}

		return null;
	}

	private static boolean reached(BlockPos cell, BlockPos goal, double tolerance) {
		if (cell.equals(goal)) {
			return true;
		}

		if (tolerance <= 0 || Math.abs(cell.getY() - goal.getY()) > 1) {
			return false;
		}

		double dx = cell.getX() - goal.getX();
		double dz = cell.getZ() - goal.getZ();
		return dx * dx + dz * dz <= tolerance * tolerance;
	}

	/** Octile distance plus the height difference. */
	private static double heuristic(BlockPos a, BlockPos b) {
		int dx = Math.abs(a.getX() - b.getX());
		int dz = Math.abs(a.getZ() - b.getZ());
		return Math.max(dx, dz) + (Math.sqrt(2.0) - 1.0) * Math.min(dx, dz) + Math.abs(a.getY() - b.getY());
	}

	private List<Waypoint> build(Long2LongOpenHashMap parents, long startKey, long endKey) {
		List<BlockPos> cells = new ArrayList<>();
		long key = endKey;
		cells.add(BlockPos.of(key));

		while (key != startKey && parents.containsKey(key)) {
			key = parents.get(key);
			cells.add(BlockPos.of(key));
		}

		Collections.reverse(cells);
		List<Waypoint> raw = new ArrayList<>(cells.size());

		for (BlockPos cell : cells) {
			double floor = height(cell);
			raw.add(new Waypoint(new Vec3(cell.getX() + 0.5, Double.isNaN(floor) ? cell.getY() : floor, cell.getZ() + 0.5), cell, doorIn(cell)));
		}

		return smooth(raw);
	}

	/**
	 * Drops the points of straight stretches: from each kept point, the farthest point (of the next few) that can be
	 * walked to in a straight line over flat floor becomes the next one. Doors are never skipped.
	 */
	private List<Waypoint> smooth(List<Waypoint> raw) {
		if (raw.size() <= 2) {
			return raw;
		}

		List<Waypoint> out = new ArrayList<>();
		out.add(raw.getFirst());
		int i = 0;

		while (i < raw.size() - 1) {
			int next = i + 1;

			for (int j = Math.min(raw.size() - 1, i + SMOOTH_LOOKAHEAD); j > i + 1; j--) {
				if (straight(raw, i, j)) {
					next = j;
					break;
				}
			}

			out.add(raw.get(next));
			i = next;
		}

		return out;
	}

	private boolean straight(List<Waypoint> raw, int from, int to) {
		Waypoint a = raw.get(from);
		int y = a.cell().getY();

		for (int k = from; k <= to; k++) {
			Waypoint point = raw.get(k);

			if (point.cell().getY() != y || (k > from && k < to && point.door() != null) || (k == from && point.door() != null && to > from + 1)) {
				return false;
			}
		}

		Vec3 start = a.pos();
		Vec3 end = raw.get(to).pos();
		double length = Math.hypot(end.x - start.x, end.z - start.z);
		int samples = Math.max(2, (int) Math.ceil(length / 0.25));
		double nx = length < 1e-6 ? 0 : -(end.z - start.z) / length;
		double nz = length < 1e-6 ? 0 : (end.x - start.x) / length;

		for (int s = 0; s <= samples; s++) {
			double t = s / (double) samples;
			double x = start.x + (end.x - start.x) * t;
			double z = start.z + (end.z - start.z) * t;

			for (double side : new double[] {-0.3, 0.0, 0.3}) {
				BlockPos cell = BlockPos.containing(x + nx * side, y + 0.5, z + nz * side);
				double floor = height(cell);

				// Flat floor only: a step up or down stays a point of its own, walked the way the search found it.
				if (Double.isNaN(floor) || Math.abs(floor - a.pos().y) > FLAT || doorIn(cell) != null) {
					return false;
				}
			}
		}

		return true;
	}

	private record Node(long pos, double cost, double estimate) implements Comparable<Node> {
		@Override
		public int compareTo(Node other) {
			return Double.compare(this.estimate, other.estimate);
		}
	}
}
