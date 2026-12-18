package dev.polnoch.enemy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.core.LoadedBlocks;
import dev.polnoch.core.NodeHeap;
import dev.polnoch.door.Doors;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.prop.GurneyBlock;
import dev.polnoch.map.PortalHeap;
import dev.polnoch.map.RoomGraph;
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
 *
 * <p>Stage 12: on a map with rooms ({@link RoomGraph}) the way is first found over the rooms — from portal to portal,
 * through the doors this enemy may pass as they stand now — and the search over blocks then goes through the rooms and
 * portals of that way only. When the rooms have no way at all, there is none (unless a partial way or a way to near the
 * goal is asked for); when the search over the way's rooms fails (furniture blocks the portal it chose), the whole map
 * is searched, as before stage 12. A map without rooms (Полигон-0) is always searched whole.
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
	/** Stage 15: a gurney in the way is shoved aside, a little longer than a door is opened. */
	static final double GURNEY_COST = 4.0;
	private static final double UNKNOWN = Double.NEGATIVE_INFINITY;
	/** v0.6.3: no cell (a step that does not go), among packed cells ({@code BlockPos.asLong} never gives it). */
	private static final long NO_CELL = Long.MIN_VALUE;
	private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
	private static final int SMOOTH_LOOKAHEAD = 8;

	/** v0.6.3: a block of a chunk that is not loaded: solid (it is never loaded for a way, nor walked into). */
	private static final BlockState UNLOADED = Blocks.BARRIER.defaultBlockState();

	private final Level level;
	/** v0.6.3 (Issue #24): the blocks read straight from their chunks, not through the chunk source a block. */
	private final LoadedBlocks blocks;
	/** v0.6.3: where the shape of a block is asked ({@link #passAt}), and where the rules are asked, without an object. */
	private final BlockPos.MutableBlockPos shapeCursor = new BlockPos.MutableBlockPos();
	private final BlockPos.MutableBlockPos rulesCursor = new BlockPos.MutableBlockPos();
	private final Rules rules;
	/** v0.6.3: the maps of a search start big enough for a few hundred cells (they grew from 16, copying, cell by cell). */
	private static final int CELLS_EXPECTED = 512;

	private final Long2DoubleOpenHashMap heights = new Long2DoubleOpenHashMap(CELLS_EXPECTED);
	/** Stage 7: where a body of one block stands, before the rule of a wide body ({@link Rules#wide()}) is applied. */
	private final Long2DoubleOpenHashMap bases = new Long2DoubleOpenHashMap(CELLS_EXPECTED);
	private int expanded;
	private boolean corridorUsed;

	public EnemyPaths(Level level, Rules rules) {
		this.level = level;
		this.blocks = new LoadedBlocks(level);
		this.rules = rules;
		this.heights.defaultReturnValue(UNKNOWN);
		this.bases.defaultReturnValue(UNKNOWN);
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

		/** The rooms of the map where it stands (stage 12), or null: the search goes over the whole map. */
		default RoomGraph.Placed rooms() {
			return null;
		}

		/**
		 * Every door is a way, whatever its lock (stage 12: the map validator asks what a team reaches once the scenario has
		 * opened everything). Enemies never walk so.
		 */
		default boolean anyLock() {
			return false;
		}

		/**
		 * A gurney in the way is shoved aside (stage 15): enemies do it; a test bot, which cannot, walks round (the map
		 * checks keep a way round every gurney).
		 */
		default boolean shovesGurneys() {
			return true;
		}

		/**
		 * A wide body (stage 7, «Громила»): it stands only where it has a free square of two by two blocks, so a single door
		 * or a passage one block wide is a wall to it; of the portals of the rooms it takes only those two blocks wide.
		 */
		default boolean wide() {
			return false;
		}
	}

	/**
	 * A point of a path.
	 *
	 * @param pos  where the feet go (the middle of the cell, on its floor)
	 * @param cell the block of the feet
	 * @param door the lower half of a closed door in this cell to open on the way, or a gurney to shove aside (stage 15), or null
	 */
	public record Waypoint(Vec3 pos, BlockPos cell, BlockPos door) {
	}

	/** What a block does to an enemy walking through it. */
	enum Pass {
		OPEN,
		DOOR,
		BOARDED,
		/** A gurney to shove out of the way (stage 15). */
		GURNEY,
		BLOCKED
	}

	/** Cells expanded by the last search (for tests and the tick budget). */
	public int expanded() {
		return this.expanded;
	}

	/**
	 * A path from the cell nearest to {@code from} to the cell nearest to {@code to}. With a {@code tolerance}, any cell
	 * within that horizontal distance of the goal ends the path. With {@code partial}, an unreachable goal gives the path
	 * to the reachable cell closest to it. Found at once, however many cells it takes (the bots, the tests, the validator);
	 * an enemy finds its ways over several ticks when they are long ({@link #begin}).
	 */
	public Optional<List<Waypoint>> find(BlockPos from, BlockPos to, double tolerance, boolean partial) {
		Search search = begin(from, to, tolerance, partial);
		search.step(Integer.MAX_VALUE);
		this.expanded = search.expanded();
		this.corridorUsed = search.corridorUsed();
		return search.result();
	}

	/** Whether the last search went through the rooms of a way found over the room graph (for tests). */
	public boolean corridorUsed() {
		return this.corridorUsed;
	}

	/**
	 * v0.6.2 (stage 24, part 3, «тик сервера не больше 15 мс»): a search for the way that {@link Search#step} goes on with
	 * tick after tick, as far as each tick allows — a way across the hospital that needs twenty thousand cells no longer
	 * costs one tick 30 ms. Its result is the same as {@link #find} would give.
	 */
	public Search begin(BlockPos from, BlockPos to, double tolerance, boolean partial) {
		return new Search(from, to, tolerance, partial);
	}

	/**
	 * A way being found: first through the rooms of the way the room graph gives (the corridor), and when there is none
	 * through them, over every block, up to {@value #MAX_NODES} cells in all.
	 */
	public final class Search {
		private final double tolerance;
		private final boolean partial;
		private BlockPos start;
		private BlockPos goal;
		private Corridor corridor;
		private boolean corridorUsed;
		private boolean searchPartial;
		private long startKey;
		private Long2DoubleOpenHashMap costs;
		private Long2LongOpenHashMap parents;
		/** v0.6.3: the open list in arrays (the order of a PriorityQueue of nodes by their estimates). */
		private NodeHeap open;
		private long best;
		private double bestH;
		private int expanded;
		private boolean done;
		private Optional<List<Waypoint>> result = Optional.empty();

		private Search(BlockPos from, BlockPos to, double tolerance, boolean partial) {
			this.tolerance = tolerance;
			this.partial = partial;
			this.start = nearestStandable(from, 1);

			if (this.start == null) {
				this.done = true;
				return;
			}

			this.goal = nearestStandable(to, 2);
			boolean standable = this.goal != null;

			if (this.goal == null) {
				if (!partial) {
					this.done = true;
					return;
				}

				this.goal = to;
			}

			RoomGraph.Placed rooms = EnemyPaths.this.rules.rooms();

			if (standable && rooms != null && !rooms.graph().isEmpty()) {
				Corridor found = EnemyPaths.this.corridor(rooms, this.start, this.goal);

				if (found == Corridor.NONE) {
					// The rooms have no way: none over the blocks either, unless the caller takes a way to near the goal.
					if (!partial && tolerance <= 0) {
						this.done = true;
						return;
					}
				} else if (found != null) {
					this.corridorUsed = true;
					open(found, false);
					return;
				}
			}

			open(null, partial);
		}

		/** Starts the A* over again: through the corridor, or over every block. */
		private void open(Corridor through, boolean takePartial) {
			this.corridor = through;
			this.searchPartial = takePartial;
			this.startKey = this.start.asLong();
			this.costs = new Long2DoubleOpenHashMap(CELLS_EXPECTED);
			this.costs.defaultReturnValue(Double.POSITIVE_INFINITY);
			this.parents = new Long2LongOpenHashMap(CELLS_EXPECTED);
			this.open = new NodeHeap(256);
			this.costs.put(this.startKey, 0.0);
			this.open.push(heuristic(this.start, this.goal), this.startKey, 0.0);
			this.best = this.startKey;
			this.bestH = heuristic(this.start, this.goal);
		}

		/** Expands at most {@code budget} cells more; returns how many it expanded. */
		public int step(int budget) {
			int before = this.expanded;

			while (!this.done && this.expanded - before < budget) {
				if (this.open.isEmpty() || this.expanded >= MAX_NODES) {
					finishSearch();
					continue;
				}

				long nodePos = this.open.topValue();
				double nodeCost = this.open.topCost();
				this.open.pop();

				if (nodeCost > this.costs.get(nodePos)) {
					continue;
				}

				this.expanded++;
				BlockPos cell = BlockPos.of(nodePos);

				if (reached(cell, this.goal, this.tolerance)) {
					this.result = Optional.of(build(this.parents, this.startKey, nodePos));
					this.done = true;
					break;
				}

				double h = heuristic(cell, this.goal);

				if (h < this.bestH) {
					this.bestH = h;
					this.best = nodePos;
				}

				int cellX = cell.getX();
				int cellY = cell.getY();
				int cellZ = cell.getZ();
				double here = heightAt(cellX, cellY, cellZ);

				// v0.6.3 (Issue #24): the neighbours as packed cells, no object for each of them.
				for (int[] direction : DIRECTIONS) {
					int dx = direction[0];
					int dz = direction[1];
					boolean diagonal = dx != 0 && dz != 0;

					if (diagonal && (!clearAt(cellX + dx, cellY, cellZ) || !clearAt(cellX, cellY, cellZ + dz))) {
						continue;
					}

					double stepCost = diagonal ? Math.sqrt(2.0) : 1.0;
					long key = stepAt(cellX, cellY, cellZ, here, dx, dz);

					if (key == NO_CELL) {
						continue;
					}

					int nextX = BlockPos.getX(key);
					int nextY = BlockPos.getY(key);
					int nextZ = BlockPos.getZ(key);

					if (this.corridor != null && !this.corridor.allows(nextX, nextY, nextZ)) {
						continue;
					}

					double cost = nodeCost + stepCost + Math.max(0, cellY - nextY) * 0.5 + passCostAt(nextX, nextY, nextZ);

					if (cost < this.costs.get(key)) {
						this.costs.put(key, cost);
						this.parents.put(key, nodePos);
						this.open.push(cost + heuristic(nextX, nextY, nextZ, this.goal), key, cost);
					}
				}
			}

			return this.expanded - before;
		}

		/** The search ran out of cells to try (or of its allowance): through the corridor, try every block; else the end. */
		private void finishSearch() {
			if (this.corridor != null) {
				this.corridorUsed = false;
				open(null, this.partial);
				return;
			}

			if (this.searchPartial && this.best != this.startKey) {
				this.result = Optional.of(build(this.parents, this.startKey, this.best));
			}

			this.done = true;
		}

		/** Whether it is over: {@link #result} is the way, or empty when there is none. */
		public boolean done() {
			return this.done;
		}

		public Optional<List<Waypoint>> result() {
			return this.result;
		}

		/** Cells expanded so far. */
		public int expanded() {
			return this.expanded;
		}

		public boolean corridorUsed() {
			return this.corridorUsed;
		}
	}

	/**
	 * Every cell walked to from the cell nearest to {@code from}, as this way finder walks (stage 12: the map validator),
	 * at most {@code limit} of them; keys of {@link BlockPos#asLong}. Empty when nobody stands near {@code from}.
	 */
	public LongOpenHashSet reach(BlockPos from, int limit) {
		LongOpenHashSet seen = new LongOpenHashSet();
		BlockPos start = nearestStandable(from, 1);

		if (start == null) {
			return seen;
		}

		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		seen.add(start.asLong());
		queue.add(start);

		while (!queue.isEmpty() && seen.size() < limit) {
			BlockPos cell = queue.poll();
			double here = heightAt(cell.getX(), cell.getY(), cell.getZ());

			for (int[] direction : DIRECTIONS) {
				int dx = direction[0];
				int dz = direction[1];

				if (dx != 0 && dz != 0 && (!clearAt(cell.getX() + dx, cell.getY(), cell.getZ()) || !clearAt(cell.getX(), cell.getY(), cell.getZ() + dz))) {
					continue;
				}

				long next = stepAt(cell.getX(), cell.getY(), cell.getZ(), here, dx, dz);

				if (next != NO_CELL && seen.add(next)) {
					queue.add(BlockPos.of(next));
				}
			}
		}

		return seen;
	}

	/** Where the feet stand in the cell {@code pos}, or NaN when an enemy cannot stand there. */
	public double height(BlockPos pos) {
		return heightAt(pos.getX(), pos.getY(), pos.getZ());
	}

	/** v0.6.3: {@link #height} of a cell by its coordinates (no object). */
	private double heightAt(int x, int y, int z) {
		long key = BlockPos.asLong(x, y, z);
		double cached = this.heights.get(key);

		if (cached != UNKNOWN) {
			return cached;
		}

		double value = baseHeightAt(x, y, z);

		if (!Double.isNaN(value) && this.rules.wide() && !roomy(x, y, z, value)) {
			value = Double.NaN;
		}

		this.heights.put(key, value);
		return value;
	}

	/** Where a body of one block stands in the cell (the rule of a wide body aside). */
	private double baseHeightAt(int x, int y, int z) {
		long key = BlockPos.asLong(x, y, z);
		double cached = this.bases.get(key);

		if (cached != UNKNOWN) {
			return cached;
		}

		double value = computeHeightAt(x, y, z);
		this.bases.put(key, value);
		return value;
	}

	/**
	 * Stage 7, a wide body: the cell (its floor at {@code floor}) is one of a free square of two by two — in a doorway one
	 * block wide the walls on both sides leave no such square.
	 */
	private boolean roomy(int x, int y, int z, double floor) {
		for (int dx = -1; dx <= 1; dx += 2) {
			for (int dz = -1; dz <= 1; dz += 2) {
				if (standsBeside(x + dx, y, z, floor) && standsBeside(x, y, z + dz, floor) && standsBeside(x + dx, y, z + dz, floor)) {
					return true;
				}
			}
		}

		return false;
	}

	/** A body of one block stands in the cell beside (or a step above or below it) at about the same height. */
	private boolean standsBeside(int x, int y, int z, double floor) {
		for (int dy = 0; dy >= -1; dy--) {
			double other = baseHeightAt(x, y + dy, z);

			if (!Double.isNaN(other) && Math.abs(other - floor) <= MAX_STEP + 1e-6) {
				return true;
			}
		}

		double above = baseHeightAt(x, y + 1, z);
		return !Double.isNaN(above) && Math.abs(above - floor) <= MAX_STEP + 1e-6;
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

	private double computeHeightAt(int x, int y, int z) {
		this.rulesCursor.set(x, y, z);

		if (!this.rules.inside(this.rulesCursor) || this.rules.forbidden(this.rulesCursor)) {
			return Double.NaN;
		}

		BlockState feet = stateAt(x, y, z);
		Pass feetPass = passAt(feet, x, y, z, true);

		if (feetPass == Pass.BLOCKED) {
			return Double.NaN;
		}

		if (passAt(stateAt(x, y + 1, z), x, y + 1, z, false) == Pass.BLOCKED) {
			return Double.NaN;
		}

		if (feetPass == Pass.OPEN && !feet.isAir() && !(feet.getBlock() instanceof DoorBlock)) {
			VoxelShape shape = feet.getCollisionShape(this.level, this.shapeCursor.set(x, y, z));

			if (!shape.isEmpty()) {
				// Something low to stand on in the feet block (a carpet, a slab): the head needs the room above.
				double top = shape.max(Direction.Axis.Y);

				if (top > LOW && passAt(stateAt(x, y + 2, z), x, y + 2, z, false) == Pass.BLOCKED) {
					return Double.NaN;
				}

				return y + top;
			}
		}

		VoxelShape floor = stateAt(x, y - 1, z).getCollisionShape(this.level, this.shapeCursor.set(x, y - 1, z));

		if (floor.isEmpty() || floor.max(Direction.Axis.Y) < 0.9) {
			return Double.NaN;
		}

		return y;
	}

	/** v0.6.3: the block at a place; a chunk that is not loaded reads as solid. */
	private BlockState state(BlockPos pos) {
		return stateAt(pos.getX(), pos.getY(), pos.getZ());
	}

	private BlockState stateAt(int x, int y, int z) {
		BlockState state = this.blocks.get(x, y, z);
		return state == null ? UNLOADED : state;
	}

	/** {@link #pass} of the block at a place given by its coordinates (its shape asked at a cursor, no object). */
	private Pass passAt(BlockState state, int x, int y, int z, boolean feet) {
		return pass(state, this.shapeCursor.set(x, y, z), feet);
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

			if (this.rules.anyLock()) {
				return Pass.DOOR;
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

		if (block instanceof GurneyBlock) {
			return feet && (this.rules.shovesGurneys() || this.rules.anyLock()) ? Pass.GURNEY : Pass.BLOCKED;
		}

		VoxelShape shape = state.getCollisionShape(this.level, pos);

		if (shape.isEmpty()) {
			return Pass.OPEN;
		}

		return feet && shape.max(Direction.Axis.Y) <= MAX_STEP ? Pass.OPEN : Pass.BLOCKED;
	}

	/** Free for the whole body at feet and head, and not a doorway (diagonal moves need both sides clear). */
	private boolean clearAt(int x, int y, int z) {
		return passAt(stateAt(x, y, z), x, y, z, true) == Pass.OPEN && passAt(stateAt(x, y + 1, z), x, y + 1, z, false) == Pass.OPEN
				&& !Double.isNaN(heightAt(x, y, z));
	}

	/**
	 * The cell reached by a step from the cell (floor at {@code here}) in direction (dx, dz), packed ({@link
	 * BlockPos#asLong}), or {@link #NO_CELL}.
	 */
	private long stepAt(int x, int y, int z, double here, int dx, int dz) {
		int sameX = x + dx;
		int sameZ = z + dz;
		double level = heightAt(sameX, y, sameZ);
		// Standing on something low (a slab), the head is higher than the two blocks of the cell: where the body comes
		// down from it, the block over the next cell's head must let it through as well (stage 6, stairs of half steps).
		boolean raised = here - y > LOW;

		if (!Double.isNaN(level)) {
			if (level - here > MAX_STEP + 1e-6) {
				return NO_CELL;
			}

			if (raised && level < here - 1e-6 && passAt(stateAt(sameX, y + 2, sameZ), sameX, y + 2, sameZ, false) == Pass.BLOCKED) {
				return NO_CELL;
			}

			// And the other way: stepping up onto something low, the head rises while the body is still in this cell.
			return level > here + 1e-6 && level - y > LOW && passAt(stateAt(x, y + 2, z), x, y + 2, z, false) == Pass.BLOCKED ? NO_CELL
					: BlockPos.asLong(sameX, y, sameZ);
		}

		double upper = heightAt(sameX, y + 1, sameZ);

		if (!Double.isNaN(upper) && upper - here <= MAX_STEP + 1e-6 && passAt(stateAt(x, y + 2, z), x, y + 2, z, false) == Pass.OPEN) {
			return BlockPos.asLong(sameX, y + 1, sameZ);
		}

		// Walking off an edge: the column ahead must let the body through, then it drops to the first floor.
		if (passAt(stateAt(sameX, y, sameZ), sameX, y, sameZ, false) != Pass.OPEN || passAt(stateAt(sameX, y + 1, sameZ), sameX, y + 1, sameZ, false) != Pass.OPEN
				|| raised && passAt(stateAt(sameX, y + 2, sameZ), sameX, y + 2, sameZ, false) == Pass.BLOCKED) {
			return NO_CELL;
		}

		for (int drop = 1; drop <= MAX_DROP; drop++) {
			if (!Double.isNaN(heightAt(sameX, y - drop, sameZ))) {
				return BlockPos.asLong(sameX, y - drop, sameZ);
			}

			if (passAt(stateAt(sameX, y - drop, sameZ), sameX, y - drop, sameZ, false) != Pass.OPEN) {
				return NO_CELL;
			}
		}

		return NO_CELL;
	}

	/** Extra cost of entering a cell: a door to open, boards to break. */
	private double passCostAt(int x, int y, int z) {
		Pass feet = passAt(stateAt(x, y, z), x, y, z, true);
		Pass top = passAt(stateAt(x, y + 1, z), x, y + 1, z, false);

		if (feet == Pass.BOARDED || top == Pass.BOARDED) {
			return BOARDED_COST;
		}

		if (feet == Pass.GURNEY) {
			return GURNEY_COST;
		}

		return feet == Pass.DOOR || top == Pass.DOOR ? DOOR_COST : 0.0;
	}

	/** The lower half of a closed door in the cell, or null. */
	private BlockPos doorIn(BlockPos cell) {
		BlockPos head = cell.above();
		Pass feet = pass(state(cell), cell, true);
		Pass top = pass(state(head), head, false);

		if (feet == Pass.DOOR || feet == Pass.BOARDED) {
			return Doors.lowerHalf(this.level, cell).orElse(null);
		}

		if (feet == Pass.GURNEY) {
			return cell.immutable();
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
		return heuristic(a.getX(), a.getY(), a.getZ(), b);
	}

	private static double heuristic(int x, int y, int z, BlockPos b) {
		int dx = Math.abs(x - b.getX());
		int dz = Math.abs(z - b.getZ());
		return Math.max(dx, dz) + (Math.sqrt(2.0) - 1.0) * Math.min(dx, dz) + Math.abs(y - b.getY());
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

	// --- The way over the rooms (stage 12) -----------------------------------------------------------------------

	/**
	 * The rooms and portals a search may go through: the areas of a way over the room graph and its portals.
	 * {@link #NONE}: the rooms have no way.
	 */
	record Corridor(RoomGraph.Placed rooms, Set<Integer> areas, Set<Integer> portals, BitSet areaBits, BitSet portalBits) {
		static final Corridor NONE = new Corridor(null, Set.of(), Set.of());

		/** The areas and portals as bits too: a way asks of every cell it looks at (v0.6.3). */
		Corridor(RoomGraph.Placed rooms, Set<Integer> areas, Set<Integer> portals) {
			this(rooms, areas, portals, bits(areas), bits(portals));
		}

		private static BitSet bits(Set<Integer> numbers) {
			BitSet bits = new BitSet();
			numbers.forEach(bits::set);
			return bits;
		}

		boolean allows(BlockPos cell) {
			return allows(cell.getX(), cell.getY(), cell.getZ());
		}

		/** v0.6.3: the same for a cell by its coordinates (no object, no boxed number). */
		boolean allows(int x, int y, int z) {
			int portal = this.rooms.portal(x, y, z);

			if (portal >= 0 && this.portalBits.get(portal)) {
				return true;
			}

			int area = this.rooms.area(x, y, z);
			return area >= 0 && this.areaBits.get(area);
		}
	}

	/**
	 * The way from {@code start} to {@code goal} over the rooms: Dijkstra over the portals, a portal costing the way to
	 * it (straight across the room) and the door in it as it stands — open, to open, boards to break, or no way. Null when
	 * either cell is off the graph.
	 */
	private Corridor corridor(RoomGraph.Placed rooms, BlockPos start, BlockPos goal) {
		RoomGraph graph = rooms.graph();
		int startPortal = rooms.portal(start);
		int startArea = startPortal >= 0 ? -1 : rooms.area(start);
		int goalPortal = rooms.portal(goal);
		int goalArea = goalPortal >= 0 ? -1 : rooms.area(goal);

		if (startPortal < 0 && startArea < 0 || goalPortal < 0 && goalArea < 0) {
			return null;
		}

		List<Integer> startAreas = startPortal >= 0 ? graph.portals().get(startPortal).areas() : List.of(startArea);
		List<Integer> goalAreas = goalPortal >= 0 ? graph.portals().get(goalPortal).areas() : List.of(goalArea);
		Set<Integer> ends = new HashSet<>();

		if (startPortal >= 0) {
			ends.add(startPortal);
		}

		if (goalPortal >= 0) {
			ends.add(goalPortal);
		}

		for (int area : startAreas) {
			if (goalAreas.contains(area)) {
				return new Corridor(rooms, Set.of(area), ends);
			}
		}

		int count = graph.portals().size();
		double[] dist = new double[count];
		int[] previous = new int[count];
		int[] via = new int[count];
		double[] costs = new double[count];
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		Arrays.fill(previous, -1);
		Arrays.fill(via, -1);
		Arrays.fill(costs, Double.NaN);
		// v0.6.3 (Issue #24): over what the graph worked out once (the portals each leads to, how far), no object a step.
		PortalHeap open = new PortalHeap(Math.min(count, 64));
		Vec3 from = Vec3.atBottomCenterOf(start);
		Vec3 to = Vec3.atBottomCenterOf(goal);

		if (startPortal >= 0) {
			dist[startPortal] = 0.0;
			open.push(0.0, startPortal);
		} else {
			for (int portal : graph.portalNumbersOf(startArea)) {
				double cost = portalCost(rooms, portal, costs);

				if (Double.isFinite(cost)) {
					double d = rooms.distanceToCenter(portal, from) + cost;

					if (d < dist[portal]) {
						dist[portal] = d;
						via[portal] = startArea;
						open.push(d, portal);
					}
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
			int[] through = graph.nextVia(index);
			double[] gaps = graph.nextDistance(index);

			for (int k = 0; k < next.length; k++) {
				int portal = next[k];
				double cost = portalCost(rooms, portal, costs);

				if (!Double.isFinite(cost)) {
					continue;
				}

				double d = dist[index] + gaps[k] + cost;

				if (d < dist[portal]) {
					dist[portal] = d;
					previous[portal] = index;
					via[portal] = through[k];
					open.push(d, portal);
				}
			}
		}

		int best = -1;
		double bestDistance = Double.POSITIVE_INFINITY;

		if (goalPortal >= 0) {
			if (Double.isFinite(dist[goalPortal])) {
				best = goalPortal;
			}
		} else {
			for (int portal : graph.portalNumbersOf(goalArea)) {
				double d = dist[portal] + rooms.distanceToCenter(portal, to);

				if (d < bestDistance) {
					best = portal;
					bestDistance = d;
				}
			}
		}

		if (best < 0) {
			return Corridor.NONE;
		}

		Set<Integer> areas = new HashSet<>(goalAreas);
		Set<Integer> portals = new HashSet<>(ends);
		areas.addAll(startAreas);

		for (int portal = best; portal >= 0; portal = previous[portal]) {
			portals.add(portal);

			if (via[portal] >= 0) {
				areas.add(via[portal]);
			}
		}

		return new Corridor(rooms, areas, portals);
	}

	/** What passing a portal costs now: its doors as they stand (the cheapest of a double door); infinity when closed to this enemy. */
	private double portalCost(RoomGraph.Placed rooms, int index, double[] cache) {
		double cached = cache[index];

		if (!Double.isNaN(cached)) {
			return cached;
		}

		RoomGraph.Portal portal = rooms.graph().portals().get(index);
		double cost = 0.0;

		if (this.rules.wide() && narrow(portal)) {
			// Stage 7: a wide body does not go through a passage one block wide.
			cache[index] = Double.POSITIVE_INFINITY;
			return Double.POSITIVE_INFINITY;
		}

		if (!portal.doors().isEmpty()) {
			cost = Double.POSITIVE_INFINITY;
			BlockPos.MutableBlockPos door = new BlockPos.MutableBlockPos();

			for (int i = 0; i < portal.doors().size(); i++) {
				rooms.door(portal, i, door);
				double through = switch (pass(state(door), door, true)) {
					case OPEN -> 0.0;
					case DOOR -> DOOR_COST;
					case BOARDED -> BOARDED_COST;
					case GURNEY -> GURNEY_COST;
					case BLOCKED -> Double.POSITIVE_INFINITY;
				};
				cost = Math.min(cost, through);
			}
		}

		cache[index] = cost;
		return cost;
	}

	/** A portal one block wide: no two of its cells side by side on one level (stage 7, a wide body). */
	static boolean narrow(RoomGraph.Portal portal) {
		List<BlockPos> cells = portal.cells();

		for (int i = 0; i < cells.size(); i++) {
			for (int j = i + 1; j < cells.size(); j++) {
				BlockPos a = cells.get(i);
				BlockPos b = cells.get(j);

				if (a.getY() == b.getY() && Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) == 1) {
					return false;
				}
			}
		}

		return true;
	}
}
