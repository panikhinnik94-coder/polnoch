package dev.polnoch.body;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Plans the moves of a player's body. Shared by the client (which moves its own player right away) and the server
 * (which checks the client's move and moves test players), so both compute the same path from the same position.
 *
 * <p>Every move is made lying low: a box {@value #PRONE_WIDTH} wide and {@value #PRONE_HEIGHT} high, the swimming pose of
 * vanilla that on land is the crawl.
 */
public final class MotionPlanner {
	public static final double PRONE_WIDTH = 0.6;
	public static final double PRONE_HEIGHT = 0.6;
	/** Obstacles not higher than this are simply walked up. */
	public static final double STEP = 0.6;
	/** A crouching player is this high: a gap lower than this needs crawling. */
	public static final double CROUCH_HEIGHT = 1.5;
	/** Farthest drop behind an obstacle a vault may land on. */
	public static final double MAX_DROP = 1.6;
	/** Thickest obstacle (in blocks along the way) a vault goes over. */
	public static final int MAX_THICKNESS = 2;

	private static final double HALF = PRONE_WIDTH / 2;
	private static final double GAP = 0.02;
	private static final double SAMPLE = 0.1;

	private MotionPlanner() {
	}

	/** Cardinal direction of a body yaw (0 south, 90 west, 180 north, -90 east). */
	public static Direction facing(float yaw) {
		return Direction.fromYRot(yaw);
	}

	/**
	 * A vault over the obstacle right in front of {@code feet} in direction {@code yaw}: an obstacle between
	 * {@value #STEP} and {@code maxHeight} blocks high, at most {@value #MAX_THICKNESS} blocks thick, with a floor behind it
	 * and room to cross lying low. Empty when there is nothing to vault over or no way through.
	 *
	 * @param entity    whose collisions count (the player)
	 * @param feet      where the player stands
	 * @param yaw       which way the player looks
	 * @param maxHeight highest obstacle
	 * @param ticks     how long the vault takes
	 */
	public static Optional<VaultPath> planVault(Level level, Entity entity, Vec3 feet, float yaw, double maxHeight, int ticks) {
		Direction dir = facing(yaw);
		Direction.Axis axis = dir.getAxis();
		int step = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
		double along = feet.get(axis);
		double across = feet.get(other(axis));
		double y0 = feet.y;
		int cell = Mth.floor(along);
		double bandTop = y0 + maxHeight + 0.5;

		double top = obstacleTop(level, entity, axis, cell + step, across, y0, bandTop);

		if (top - y0 <= STEP || top - y0 > maxHeight) {
			return Optional.empty();
		}

		int thickness = 1;

		while (thickness <= MAX_THICKNESS && obstacleTop(level, entity, axis, cell + step * (thickness + 1), across, y0, bandTop) - y0 > STEP) {
			top = Math.max(top, obstacleTop(level, entity, axis, cell + step * (thickness + 1), across, y0, bandTop));
			thickness++;
		}

		if (thickness > MAX_THICKNESS || top - y0 > maxHeight) {
			return Optional.empty();
		}

		int landingCell = cell + step * (thickness + 1);
		Optional<Double> floor = floorTop(level, entity, axis, landingCell, across, y0 + STEP, y0 - MAX_DROP);

		if (floor.isEmpty()) {
			return Optional.empty();
		}

		double nearFace = step > 0 ? cell + 1 : cell;
		double farFace = step > 0 ? cell + 1 + thickness : cell - thickness;
		double riseAt = step > 0 ? Math.max(along, nearFace - HALF - GAP) : Math.min(along, nearFace + HALF + GAP);
		double crossAt = farFace + step * (HALF + GAP);
		double endAt = landingCell + 0.5;
		double overY = top + 0.05;

		Vec3 start = feet;
		Vec3 rise = point(axis, riseAt, across, overY);
		Vec3 cross = point(axis, crossAt, across, overY);
		Vec3 end = point(axis, endAt, across, floor.get());

		if (!clear(level, entity, start, rise) || !clear(level, entity, rise, cross) || !clear(level, entity, cross, end)) {
			return Optional.empty();
		}

		return Optional.of(new VaultPath(start, rise, cross, end, dir, Math.max(4, ticks)));
	}

	/**
	 * Whether right in front of the player there is a gap to crawl into: room for a body lying low, but too low to
	 * crouch through.
	 */
	public static boolean lowGapAhead(Level level, Entity entity, Vec3 feet, float yaw) {
		Direction dir = facing(yaw);
		Direction.Axis axis = dir.getAxis();
		int step = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
		double along = feet.get(axis);
		double across = feet.get(other(axis));
		int cell = Mth.floor(along);
		double face = step > 0 ? cell + 1 : cell;
		// Check a little past the face of the next block: the player may still be a few pixels from it.
		double inside = face + step * (HALF + 0.1);

		if (Math.abs(face - along) > HALF + 0.45) {
			return false;
		}

		AABB low = box(point(axis, inside, across, feet.y + 0.01), PRONE_HEIGHT - 0.02);
		AABB crouching = box(point(axis, inside, across, feet.y + 0.01), CROUCH_HEIGHT - 0.02);
		return level.noCollision(entity, low) && !level.noCollision(entity, crouching);
	}

	/** Whether a body lying low fits at {@code feet}. */
	public static boolean proneFits(Level level, Entity entity, Vec3 feet) {
		return level.noCollision(entity, box(feet.add(0, 0.01, 0), PRONE_HEIGHT - 0.02));
	}

	/**
	 * Moves an entity one tick along a vault, with collisions. Used by the client for its own player and by the
	 * server for test players (real players are moved by their clients).
	 */
	public static void followVault(Entity entity, VaultPath path, int tick) {
		Vec3 target = path.at(tick + 1);
		entity.move(MoverType.SELF, target.subtract(entity.position()));
		entity.setDeltaMovement(Vec3.ZERO);
	}

	/**
	 * Moves an entity one tick of a slide: fast along {@code yaw}, slowing down to a third of {@code speed} (blocks per
	 * tick) at the end, with gravity and collisions.
	 */
	public static void followSlide(Entity entity, float yaw, double speed, int tick, int ticks) {
		double share = Math.clamp(1.0 - (double) tick / Math.max(1, ticks), 0.0, 1.0);
		double velocity = speed * (1.0 / 3.0 + 2.0 / 3.0 * share);
		double radians = Math.toRadians(yaw);
		double dx = -Math.sin(radians) * velocity;
		double dz = Math.cos(radians) * velocity;
		double fall = entity.onGround() ? -0.08 : entity.getDeltaMovement().y;
		entity.move(MoverType.SELF, new Vec3(dx, fall, dz));
		double nextFall = entity.onGround() ? 0.0 : (fall - 0.08) * 0.98;
		entity.setDeltaMovement(dx, nextFall, dz);
	}

	/** Whether a crouching body fits at {@code feet} (a crawl ends as soon as it does). */
	public static boolean crouchFits(Level level, Entity entity, Vec3 feet) {
		return level.noCollision(entity, box(feet.add(0, 0.01, 0), CROUCH_HEIGHT - 0.02));
	}

	// --- Helpers -----------------------------------------------------------------------------------------

	/** Highest collision top in a column of blocks ahead (the obstacle band between y0 and bandTop), or y0 if none. */
	private static double obstacleTop(Level level, Entity entity, Direction.Axis axis, int cell, double across, double y0, double bandTop) {
		double top = y0;
		CollisionContext context = CollisionContext.of(entity);

		for (int lateral : lateralCells(across)) {
			for (int y = Mth.floor(y0); y <= Mth.floor(bandTop); y++) {
				BlockPos pos = axis == Direction.Axis.X ? new BlockPos(cell, y, lateral) : new BlockPos(lateral, y, cell);
				BlockState state = level.getBlockState(pos);
				VoxelShape shape = state.getCollisionShape(level, pos, context);

				if (shape.isEmpty()) {
					continue;
				}

				for (AABB part : shape.toAabbs()) {
					double bottom = y + part.minY;
					double partTop = y + part.maxY;

					if (bottom < bandTop && partTop > y0 + 0.01) {
						top = Math.max(top, partTop);
					}
				}
			}
		}

		return top;
	}

	/** Highest floor in a column between {@code from} (inclusive) down to {@code to}. */
	private static Optional<Double> floorTop(Level level, Entity entity, Direction.Axis axis, int cell, double across, double from, double to) {
		CollisionContext context = CollisionContext.of(entity);
		double best = Double.NEGATIVE_INFINITY;

		for (int lateral : lateralCells(across)) {
			for (int y = Mth.floor(from); y >= Mth.floor(to) - 1; y--) {
				BlockPos pos = axis == Direction.Axis.X ? new BlockPos(cell, y, lateral) : new BlockPos(lateral, y, cell);
				VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos, context);

				for (AABB part : shape.toAabbs()) {
					double partTop = y + part.maxY;

					if (partTop <= from + 1e-6 && partTop >= to) {
						best = Math.max(best, partTop);
					}
				}
			}
		}

		return best == Double.NEGATIVE_INFINITY ? Optional.empty() : Optional.of(best);
	}

	/** Lateral block coordinates a body {@value #PRONE_WIDTH} wide at {@code across} overlaps. */
	private static int[] lateralCells(double across) {
		int low = Mth.floor(across - HALF + 1e-4);
		int high = Mth.floor(across + HALF - 1e-4);
		return low == high ? new int[] {low} : new int[] {low, high};
	}

	private static boolean clear(Level level, Entity entity, Vec3 from, Vec3 to) {
		double length = from.distanceTo(to);
		int samples = Math.max(1, (int) Math.ceil(length / SAMPLE));

		for (int i = 0; i <= samples; i++) {
			Vec3 at = from.lerp(to, (double) i / samples);

			if (!level.noCollision(entity, box(at.add(0, 0.001, 0), PRONE_HEIGHT - 0.002))) {
				return false;
			}
		}

		return true;
	}

	private static AABB box(Vec3 feet, double height) {
		return new AABB(feet.x - HALF + 0.001, feet.y, feet.z - HALF + 0.001, feet.x + HALF - 0.001, feet.y + height, feet.z + HALF - 0.001);
	}

	private static Direction.Axis other(Direction.Axis axis) {
		return axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
	}

	private static Vec3 point(Direction.Axis axis, double along, double across, double y) {
		return axis == Direction.Axis.X ? new Vec3(along, y, across) : new Vec3(across, y, along);
	}

	/**
	 * A planned vault: rise to the near face of the obstacle, cross over it, come down behind it.
	 *
	 * @param start where the player stood
	 * @param rise  above the near face
	 * @param cross above the far face
	 * @param end   where the player lands
	 * @param dir   the way over
	 * @param ticks how long it takes
	 */
	public record VaultPath(Vec3 start, Vec3 rise, Vec3 cross, Vec3 end, Direction dir, int ticks) {
		private static final double RISE = 0.35;
		private static final double CROSS = 0.7;

		/** Position after {@code tick} ticks (the end from {@link #ticks} on). */
		public Vec3 at(int tick) {
			double t = Math.clamp((double) tick / this.ticks, 0.0, 1.0);

			if (t <= RISE) {
				return this.start.lerp(this.rise, t / RISE);
			}

			if (t <= CROSS) {
				return this.rise.lerp(this.cross, (t - RISE) / (CROSS - RISE));
			}

			return this.cross.lerp(this.end, (t - CROSS) / (1.0 - CROSS));
		}

		/** Height of the obstacle above the starting floor. */
		public double height() {
			return this.rise.y - 0.05 - this.start.y;
		}
	}
}
