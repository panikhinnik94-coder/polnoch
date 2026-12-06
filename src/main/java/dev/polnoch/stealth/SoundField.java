package dev.polnoch.stealth;

import java.util.PriorityQueue;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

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
 */
public final class SoundField {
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
	private final Long2DoubleOpenHashMap costs;

	private SoundField(Vec3 source, double radius, Long2DoubleOpenHashMap costs) {
		this.source = source;
		this.radius = radius;
		this.costs = costs;
	}

	/** What a block does to sound passing through it. */
	public enum Passage {
		OPEN,
		DOOR,
		WALL
	}

	/** Fills the blocks around {@code source} up to {@code radius} blocks of way. */
	public static SoundField flood(Level level, Vec3 source, double radius, BalanceDefinition.Stealth rules) {
		Long2DoubleOpenHashMap costs = new Long2DoubleOpenHashMap();
		costs.defaultReturnValue(Double.POSITIVE_INFINITY);

		if (radius <= 0) {
			return new SoundField(source, radius, costs);
		}

		BlockPos start = BlockPos.containing(source);
		PriorityQueue<Node> queue = new PriorityQueue<>();
		// A noise made inside a shut locker or behind a closed door has to get through it first.
		double first = passage(level, start) == Passage.DOOR ? rules.doorCost() : 0.0;

		if (first > radius) {
			return new SoundField(source, radius, costs);
		}

		costs.put(start.asLong(), first);
		queue.add(new Node(start.asLong(), first));
		BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();

		while (!queue.isEmpty()) {
			Node node = queue.poll();

			if (node.cost() > costs.get(node.pos())) {
				continue;
			}

			int x = BlockPos.getX(node.pos());
			int y = BlockPos.getY(node.pos());
			int z = BlockPos.getZ(node.pos());

			for (int i = 0; i < NEIGHBOURS.length; i++) {
				int[] offset = NEIGHBOURS[i];
				next.set(x + offset[0], y + offset[1], z + offset[2]);
				double extra = switch (passage(level, next)) {
					case OPEN -> 0.0;
					case DOOR -> rules.doorCost();
					case WALL -> rules.wallCost();
				};
				double cost = node.cost() + STEP[i] + extra;

				if (cost > radius) {
					continue;
				}

				long key = next.asLong();

				if (cost < costs.get(key)) {
					costs.put(key, cost);
					queue.add(new Node(key, cost));
				}
			}
		}

		return new SoundField(source, radius, costs);
	}

	/** What sound passing through the block at {@code pos} meets. */
	public static Passage passage(Level level, BlockPos pos) {
		if (!level.hasChunkAt(pos)) {
			return Passage.WALL;
		}

		BlockState state = level.getBlockState(pos);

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

		return Block.isShapeFullBlock(state.getCollisionShape(level, pos)) ? Passage.WALL : Passage.OPEN;
	}

	public Vec3 source() {
		return this.source;
	}

	public double radius() {
		return this.radius;
	}

	/** Cost of the cheapest way from the noise to the block at {@code pos}, or infinity where it does not reach. */
	public double cost(BlockPos pos) {
		return this.costs.get(pos.asLong());
	}

	/** How strongly the noise is heard at {@code at}: 1 at the noise, 0 where it does not reach. */
	public double strength(Vec3 at) {
		double cost = cost(BlockPos.containing(at));
		return Double.isInfinite(cost) || this.radius <= 0 ? 0.0 : Math.max(0.0, 1.0 - cost / this.radius);
	}

	/** Blocks the noise reached. */
	public int size() {
		return this.costs.size();
	}

	private record Node(long pos, double cost) implements Comparable<Node> {
		@Override
		public int compareTo(Node other) {
			return Double.compare(this.cost, other.cost);
		}
	}
}
