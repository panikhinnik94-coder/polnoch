package dev.polnoch.stealth;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.core.CellHeap;
import dev.polnoch.core.LoadedBlocks;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.stealth.block.HidingBlock;

/**
 * How far a noise gets through the blocks around it: a flood fill from the noise over the blocks, cheapest way first
 * (Dijkstra over the 26 neighbours of each block, a step costs its length). Air and anything that does not fill its
 * block (slabs, bars, open doors, ladders) costs nothing extra; a solid block costs {@code stealth.wall_cost} more, a
 * closed door, a shut locker or crate {@code stealth.door_cost} more. The fill stops where the cost reaches the noise's
 * radius: a listener hears the noise with strength {@code 1 − cost / radius} (1 at the noise, 0 at the edge).
 *
 * <p>So a noise in a corridor carries its whole radius along the corridor, round a corner the way is longer, and
 * behind a wall it is weaker by the cost of the wall, or reaches only through a door. Unloaded chunks count as walls.
 * A field is made once per noise and kept by the round's {@link Senses} while the noise is fresh.
 *
 * <p>Stage 12: on a map with rooms a noise spreads over the rooms and their portals instead ({@link RoomSound}), with
 * the same costs; the flood over blocks is what a map without rooms (Полигон-0) and a noise off the rooms (in a duct)
 * get.
 *
 * <p>v0.6.3 (Issue #24, «займись плотно оптимизацией»): the way to a listener is searched when the listener listens
 * ({@link #flood}: A*, towards the listener first, never farther than the noise carries) instead of filling the whole
 * sphere of the noise at once — a thrown bottle off the rooms of the hospital filled 33 000 blocks and took up to 55 ms
 * of a tick, the way to an orderly ten blocks off is a few hundred. The costs are those of the whole fill ({@link
 * #fill}, which the tests compare it with). Each block is looked at once (the fill asked again for each of its 26
 * neighbours), read straight from its chunk ({@link LoadedBlocks}), and the open list is kept in arrays ({@link
 * CellHeap}).
 */
public abstract class SoundField {
	private static final int[][] NEIGHBOURS;
	private static final double[] STEP;

	static {
		NEIGHBOURS = new int[26][];
		STEP = new double[26];
		int i = 0;

		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (dx == 0 && dy == 0 && dz == 0) {
						continue;
					}

					NEIGHBOURS[i] = new int[] {dx, dy, dz};
					STEP[i] = Math.sqrt(dx * dx + dy * dy + dz * dz);
					i++;
				}
			}
		}
	}

	private final Vec3 source;
	private final double radius;

	protected SoundField(Vec3 source, double radius) {
		this.source = source;
		this.radius = radius;
	}

	/** What a block does to sound passing through it. */
	public enum Passage {
		OPEN,
		DOOR,
		WALL
	}

	/**
	 * How the noise gets through the blocks to each listener, up to {@code radius} blocks of way: the way to a listener is
	 * searched when it listens (v0.6.3), with the costs of {@link #fill}. Once the ways to its listeners have cost more
	 * than {@value #FILL_AFTER} blocks (a loud noise many listen to through walls), the noise fills its blocks once and
	 * answers the rest from the fill.
	 */
	public static SoundField flood(Level level, Vec3 source, double radius, BalanceDefinition.Stealth rules) {
		return new Flood(level, source, radius, rules);
	}

	/** v0.6.3: the blocks the ways to the listeners of a noise may cost before it fills them all once instead. */
	static final int FILL_AFTER = 12_000;

	/**
	 * Fills the blocks around {@code source} up to {@code radius} blocks of way, all at once (Dijkstra over the blocks): what
	 * {@link #flood} gives a listener, for every block. The tests compare the two, and the room graph with it.
	 */
	public static SoundField fill(Level level, Vec3 source, double radius, BalanceDefinition.Stealth rules) {
		Long2DoubleOpenHashMap costs = new Long2DoubleOpenHashMap();
		costs.defaultReturnValue(Double.POSITIVE_INFINITY);

		if (radius <= 0) {
			return new Fill(source, radius, costs);
		}

		BlockPos start = BlockPos.containing(source);
		LoadedBlocks blocks = new LoadedBlocks(level);
		BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
		CellHeap queue = new CellHeap(256);
		// What each block met does to the sound (Passage's ordinal), looked at once.
		Long2ByteOpenHashMap passages = new Long2ByteOpenHashMap();
		passages.defaultReturnValue((byte) -1);
		double[] extras = {0.0, rules.doorCost(), rules.wallCost()};
		// A noise made inside a shut locker or behind a closed door has to get through it first.
		double first = passage(blocks, next.set(start)) == Passage.DOOR ? rules.doorCost() : 0.0;

		if (first > radius) {
			return new Fill(source, radius, costs);
		}

		costs.put(start.asLong(), first);
		queue.push(first, start.asLong());

		while (!queue.isEmpty()) {
			double here = queue.topKey();
			long pos = queue.topValue();
			queue.pop();

			if (here > costs.get(pos)) {
				continue;
			}

			int x = BlockPos.getX(pos);
			int y = BlockPos.getY(pos);
			int z = BlockPos.getZ(pos);

			for (int i = 0; i < NEIGHBOURS.length; i++) {
				int[] offset = NEIGHBOURS[i];
				double step = here + STEP[i];

				if (step > radius) {
					continue;
				}

				long key = BlockPos.asLong(x + offset[0], y + offset[1], z + offset[2]);
				byte passage = passages.get(key);

				if (passage < 0) {
					passage = (byte) passage(blocks, next.set(x + offset[0], y + offset[1], z + offset[2])).ordinal();
					passages.put(key, passage);
				}

				double cost = step + extras[passage];

				if (cost <= radius && cost < costs.get(key)) {
					costs.put(key, cost);
					queue.push(cost, key);
				}
			}
		}

		return new Fill(source, radius, costs);
	}

	/** What sound passing through the block at {@code pos} meets. */
	public static Passage passage(Level level, BlockPos pos) {
		if (!level.hasChunkAt(pos)) {
			return Passage.WALL;
		}

		return passage(level.getBlockState(pos), level, pos);
	}

	/** v0.6.3: the same, the block read by a reader of loaded chunks (not loaded: a wall). */
	public static Passage passage(LoadedBlocks blocks, BlockPos pos) {
		BlockState state = blocks.get(pos);
		return state == null ? Passage.WALL : passage(state, blocks.level(), pos);
	}

	/** What sound passing through a block meets. */
	public static Passage passage(BlockState state, BlockGetter level, BlockPos pos) {
		if (state.isAir()) {
			return Passage.OPEN;
		}

		if (state.getBlock() instanceof HidingBlock hiding) {
			return hiding.closed(state) ? Passage.DOOR : Passage.OPEN;
		}

		if (state.getBlock() instanceof DoorBlock) {
			boolean open = state.getValue(DoorBlock.OPEN) || state.getBlock() instanceof InstituteDoorBlock && state.getValue(InstituteDoorBlock.AJAR);
			return open ? Passage.OPEN : Passage.DOOR;
		}

		// v0.6.3: the state's own answer (worked out once per state), not the game's cache of shapes for each call.
		return state.isCollisionShapeFullBlock(level, pos) ? Passage.WALL : Passage.OPEN;
	}

	public Vec3 source() {
		return this.source;
	}

	public double radius() {
		return this.radius;
	}

	/** Cost of the cheapest way from the noise to the point {@code at}, or infinity where it does not reach. */
	public abstract double cost(Vec3 at);

	/** How strongly the noise is heard at {@code at}: 1 at the noise, 0 where it does not reach. */
	public double strength(Vec3 at) {
		double cost = cost(at);
		return Double.isInfinite(cost) || this.radius <= 0 ? 0.0 : Math.max(0.0, 1.0 - cost / this.radius);
	}

	/** The work the field has done: blocks the flood reached, or portals and blocks of rays (for the tick budget). */
	public abstract int size();

	/** Work done since the last call (the round's tick budget counts it as cells of sound). */
	public abstract int takeWork();

	/**
	 * v0.6.3: the way through the blocks to each listener, searched when it listens: A* from the noise to the block of the
	 * listener (the straight distance left is the guess: no way through the blocks is shorter, so the first way found is
	 * the cheapest), no way farther than the noise carries. The ways found are kept by block, and so is what each block met
	 * does to the sound.
	 */
	private static final class Flood extends SoundField {
		private final Level level;
		private final BalanceDefinition.Stealth rules;
		/** The fill of the blocks, once the searches cost more than it would ({@link #FILL_AFTER}). */
		private Fill fill;
		private final LoadedBlocks blocks;
		private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		/** What each block met does to the sound (the ordinal of its {@link Passage}). */
		private final Long2ByteOpenHashMap passages = new Long2ByteOpenHashMap();
		/** The cost to each listener's block found so far. */
		private final Long2DoubleOpenHashMap known = new Long2DoubleOpenHashMap();
		private final double[] extras;
		private final long start;
		/** Getting out of a shut locker or through the closed door the noise was made in. */
		private final double first;
		private int work;
		private int taken;

		Flood(Level level, Vec3 source, double radius, BalanceDefinition.Stealth rules) {
			super(source, radius);
			this.level = level;
			this.rules = rules;
			this.blocks = new LoadedBlocks(level);
			this.passages.defaultReturnValue((byte) -1);
			this.extras = new double[] {0.0, rules.doorCost(), rules.wallCost()};
			BlockPos cell = BlockPos.containing(source);
			this.start = cell.asLong();
			this.first = radius <= 0 ? Double.POSITIVE_INFINITY : passage(this.blocks, this.cursor.set(cell)) == Passage.DOOR ? rules.doorCost() : 0.0;
		}

		@Override
		public double cost(Vec3 at) {
			if (this.fill != null) {
				return this.fill.cost(at);
			}

			long goal = BlockPos.containing(at).asLong();

			if (this.known.containsKey(goal)) {
				return this.known.get(goal);
			}

			if (this.work > FILL_AFTER) {
				// Many listeners, far through walls: one fill costs less than more ways.
				this.fill = (Fill) fill(this.level, source(), radius(), this.rules);
				this.work += this.fill.size();
				return this.fill.cost(at);
			}

			double cost = search(goal);
			this.known.put(goal, cost);
			return cost;
		}

		private double search(long goal) {
			double radius = radius();

			if (!(this.first <= radius)) {
				return Double.POSITIVE_INFINITY;
			}

			int goalX = BlockPos.getX(goal);
			int goalY = BlockPos.getY(goal);
			int goalZ = BlockPos.getZ(goal);
			Long2DoubleOpenHashMap best = new Long2DoubleOpenHashMap();
			best.defaultReturnValue(Double.POSITIVE_INFINITY);
			CellHeap open = new CellHeap(64);
			best.put(this.start, this.first);
			open.push(this.first + guess(BlockPos.getX(this.start), BlockPos.getY(this.start), BlockPos.getZ(this.start), goalX, goalY, goalZ), this.start);

			while (!open.isEmpty()) {
				double estimate = open.topKey();
				long pos = open.topValue();
				open.pop();
				double here = best.get(pos);
				int x = BlockPos.getX(pos);
				int y = BlockPos.getY(pos);
				int z = BlockPos.getZ(pos);

				if (estimate > here + guess(x, y, z, goalX, goalY, goalZ)) {
					continue;
				}

				this.work++;

				if (pos == goal) {
					return here;
				}

				for (int i = 0; i < NEIGHBOURS.length; i++) {
					int[] offset = NEIGHBOURS[i];
					int nx = x + offset[0];
					int ny = y + offset[1];
					int nz = z + offset[2];
					double left = guess(nx, ny, nz, goalX, goalY, goalZ);
					double step = here + STEP[i];

					if (step + left > radius) {
						continue;
					}

					long key = BlockPos.asLong(nx, ny, nz);
					byte passage = this.passages.get(key);

					if (passage < 0) {
						passage = (byte) passage(this.blocks, this.cursor.set(nx, ny, nz)).ordinal();
						this.passages.put(key, passage);
					}

					double cost = step + this.extras[passage];

					if (cost + left <= radius && cost < best.get(key)) {
						best.put(key, cost);
						open.push(cost + left, key);
					}
				}
			}

			return Double.POSITIVE_INFINITY;
		}

		/** The straight distance between two blocks: no way through the blocks is shorter. */
		private static double guess(int x, int y, int z, int toX, int toY, int toZ) {
			double dx = toX - x;
			double dy = toY - y;
			double dz = toZ - z;
			return Math.sqrt(dx * dx + dy * dy + dz * dz);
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
	}

	/** The fill over blocks: the cost of every block the noise reaches. */
	private static final class Fill extends SoundField {
		private final Long2DoubleOpenHashMap costs;
		private boolean counted;

		Fill(Vec3 source, double radius, Long2DoubleOpenHashMap costs) {
			super(source, radius);
			this.costs = costs;
		}

		@Override
		public double cost(Vec3 at) {
			return this.costs.get(BlockPos.containing(at).asLong());
		}

		@Override
		public int size() {
			return this.costs.size();
		}

		@Override
		public int takeWork() {
			if (this.counted) {
				return 0;
			}

			this.counted = true;
			return this.costs.size();
		}
	}

}
