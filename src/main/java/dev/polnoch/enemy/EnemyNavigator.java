package dev.polnoch.enemy;

import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.prop.Gurneys;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Walks an enemy along a path of {@link EnemyPaths}: asks for a path when the goal changes, steers to the next point at
 * the speed it is given, notices when it is stuck and asks again, and deals with doors on the way.
 *
 * <p>A closed door in front of it is opened by hand ({@code doors.open_seconds}, a quiet creak) or, when hunting, burst
 * open at once with a bang; a boarded door is broken down ({@code doors.break_seconds}) only when hunting. A door a player
 * shut in front of it after the path was found is handled the same way: the next points are checked every tick.
 *
 * <p>Stage 7: a body that climbs («Ползун», {@code behavior.climbs}) goes by its own ways ({@link CrawlerPaths}) in all
 * three directions — over floors, walls, ceilings, through the ducts — and never touches a door.
 */
final class EnemyNavigator {
	/** Close enough to a point of the path, blocks. */
	static final double ARRIVE = 0.35;
	/** v0.6.4: how near the middle of a point's cell counts as on it (a corner not cut waits for this). */
	static final double ON_POINT = 0.1;
	/** On flat floor the enemy turns to the next point of its path this far from the one before it. */
	static final double CORNER = 0.6;
	/** The same where the path changes level. */
	static final double STEP_CORNER = 0.3;
	/** A point of the path this far above or below the enemy is on another level: not passed yet. */
	static final double LEVEL = 1.0;
	/** A goal that moved farther than this needs a new path. */
	static final double REPATH_DISTANCE = 1.0;
	/** The enemy deals with a closed door when it is this close to the door's block (horizontally). */
	static final double DOOR_REACH = 1.6;
	/** Every this many ticks it checks that it got somewhere. */
	static final int STUCK_EVERY = 20;
	/** Less than this in {@link #STUCK_EVERY} ticks counts as stuck. */
	static final double STUCK_MOVE = 0.25;
	/** Stuck this many times in a row: the goal cannot be reached. */
	static final int MAX_STUCK = 3;
	/** Stage 7: a climbing body has passed a point of its way this close to it. */
	static final double CLIMB_REACH = 0.3;
	/** Boards are knocked at this often while breaking a door. */
	static final int KNOCK_EVERY = 10;
	/** Stage 15: shoving a gurney out of the way takes this long; hunting, it barges it aside. */
	static final int GURNEY_TICKS = 16;
	static final int GURNEY_HUNTING_TICKS = 6;

	/** How the walk goes. */
	enum Status {
		IDLE,
		MOVING,
		DOOR,
		ARRIVED,
		FAILED
	}

	private final EnemyBrain brain;
	private Vec3 goal;
	private double tolerance;
	private double speed;
	private boolean hunting;
	private boolean partial;
	private boolean settled;
	private List<EnemyPaths.Waypoint> path = List.of();
	private int index;
	private boolean needPath;
	/** v0.6.2: the way being found, over as many ticks as it takes (null: none). */
	private EnemyPaths.Search search;
	private Status status = Status.IDLE;
	private Vec3 checkPos;
	private int checkTicks;
	private int stuck;
	private BlockPos door;
	private int doorTicks;
	private boolean breaking;
	private BlockPos gurney;
	private int gurneyTicks;
	private Vec3 velocity = Vec3.ZERO;

	EnemyNavigator(EnemyBrain brain) {
		this.brain = brain;
	}

	Status status() {
		return this.status;
	}

	/** v0.6.5: whether it walks as a hunter now — on its way somewhere with doors burst open and snares run over. */
	boolean rushing() {
		return this.hunting && this.goal != null && this.status == Status.MOVING;
	}

	/** Blocks per tick to move this tick. */
	Vec3 velocity() {
		return this.velocity;
	}

	/** The door being opened or broken, or null. */
	BlockPos door() {
		return this.door;
	}

	boolean breakingDoor() {
		return this.door != null && this.breaking;
	}

	/** The gurney being shoved out of the way (stage 15), or null. */
	BlockPos gurney() {
		return this.gurney;
	}

	Vec3 goal() {
		return this.goal;
	}

	/** The points still ahead. */
	List<EnemyPaths.Waypoint> remaining() {
		return this.index >= this.path.size() ? List.of() : this.path.subList(this.index, this.path.size());
	}

	/**
	 * Go to {@code target} at {@code speed} blocks per second; within {@code tolerance} blocks counts as there. When
	 * {@code hunting}, doors are burst open and boards broken. With {@code partial}, an unreachable goal is approached as
	 * close as possible (a target behind a locked door).
	 */
	void moveTo(Vec3 target, double speed, double tolerance, boolean hunting, boolean partial) {
		this.speed = speed;
		this.tolerance = tolerance;
		this.partial = partial;

		if (hunting != this.hunting) {
			this.hunting = hunting;
			// What it may do with doors changed: the old path may go another way.
			this.needPath = true;
		}

		if (this.goal == null || this.goal.distanceTo(target) > REPATH_DISTANCE) {
			boolean fresh = this.goal == null || this.status == Status.ARRIVED || this.status == Status.FAILED || this.status == Status.IDLE;
			this.goal = target;
			this.needPath = true;
			this.settled = false;

			if (fresh) {
				this.status = Status.MOVING;
				this.stuck = 0;
				this.checkPos = null;
			}
		}
	}

	void stop() {
		this.goal = null;
		this.settled = false;
		this.path = List.of();
		this.index = 0;
		this.needPath = false;
		this.search = null;
		this.status = Status.IDLE;
		this.door = null;
		this.gurney = null;
		this.velocity = Vec3.ZERO;
	}

	/** One tick of walking: works out {@link #velocity()}. */
	Status tick() {
		this.velocity = Vec3.ZERO;

		if (this.goal == null) {
			this.status = Status.IDLE;
			return this.status;
		}

		if (this.brain.climbs()) {
			return climbTick();
		}

		if (this.door != null) {
			return doorTick();
		}

		if (this.gurney != null) {
			return gurneyTick();
		}

		EnemyEntity mob = this.brain.mob();
		Vec3 pos = mob.position();

		if (horizontal(pos, this.goal) <= Math.max(this.tolerance, ARRIVE) && Math.abs(pos.y - this.goal.y) < 1.5) {
			this.status = Status.ARRIVED;
			this.path = List.of();
			this.needPath = false;
			this.search = null;
			return this.status;
		}

		if (this.status == Status.FAILED) {
			return this.status;
		}

		if (this.status == Status.ARRIVED) {
			if (this.settled) {
				// As close as it gets to a goal it cannot reach; a new goal starts a new walk.
				return this.status;
			}

			// Pushed away from where it arrived, or the goal moved a little: walk there again.
			this.status = Status.MOVING;
			this.needPath = true;
		}

		// v0.6.2 (stage 24, part 3): a way is found over as many ticks as it takes, as far as each tick allows
		// (Enemies#searchAllowance); the enemy keeps to the way it has meanwhile. A search under way is let finish even when
		// the goal moves on (a chase across the map would never get a way otherwise); the next one is for the new goal.
		if (this.needPath && this.search == null && this.brain.enemies().allowPath()) {
			this.needPath = false;
			EnemyPaths paths = this.brain.paths(this.hunting);
			this.search = paths.begin(standing(mob, paths), BlockPos.containing(this.goal), this.tolerance, this.partial);
		}

		if (this.search != null) {
			this.brain.enemies().pathSearched(this.search.step(this.brain.enemies().searchAllowance()));

			if (this.search.done()) {
				Optional<List<EnemyPaths.Waypoint>> found = this.search.result();
				this.search = null;

				if (found.isPresent()) {
					this.path = found.get();
					this.index = 0;
					this.status = Status.MOVING;
				} else if (!this.needPath) {
					this.path = List.of();
					this.status = Status.FAILED;
					return this.status;
				}

				// No way to a goal it no longer has (a new one came while it searched): the next search is for that.
			}
		}

		if (this.path.isEmpty()) {
			return this.status;
		}

		while (this.index < this.path.size() && passed(pos, this.path.get(this.index).pos(), reach(this.index)) && cuts(mob, pos, this.index)) {
			this.index++;
		}

		if (this.index >= this.path.size()) {
			// The end of the path: as close as it gets (a partial path, a goal inside a wall). A goal that moves on
			// starts a new walk (moveTo).
			this.status = Status.ARRIVED;
			this.settled = true;
			return this.status;
		}

		if (checkDoors(pos)) {
			return this.gurney != null ? gurneyTick() : doorTick();
		}

		Vec3 next = this.path.get(this.index).pos();
		double dx = next.x - pos.x;
		double dz = next.z - pos.z;
		double distance = Math.hypot(dx, dz);
		double step = Math.min(this.speed / 20.0, distance);
		this.velocity = distance < 1e-6 ? Vec3.ZERO : new Vec3(dx / distance * step, 0.0, dz / distance * step);
		this.status = Status.MOVING;
		checkStuck(pos);
		return this.status;
	}

	/** Stage 7: one tick of a climbing body, by its own ways and in all three directions; doors are walls to it. */
	private Status climbTick() {
		EnemyEntity mob = this.brain.mob();
		Vec3 pos = mob.position();

		if (pos.distanceTo(this.goal) <= Math.max(this.tolerance, ARRIVE) + 0.3) {
			this.status = Status.ARRIVED;
			this.path = List.of();
			this.needPath = false;
			return this.status;
		}

		if (this.status == Status.FAILED || this.status == Status.ARRIVED && this.settled) {
			return this.status;
		}

		if (this.status == Status.ARRIVED) {
			this.status = Status.MOVING;
			this.needPath = true;
		}

		if (this.needPath && this.brain.enemies().allowPath()) {
			this.needPath = false;
			CrawlerPaths paths = new CrawlerPaths(this.brain.level(), this.brain.enemies()::inside);
			Optional<List<EnemyPaths.Waypoint>> found = paths.find(pos, this.goal, this.tolerance, this.partial);
			this.brain.enemies().pathSearched(paths.expanded());

			if (found.isEmpty()) {
				this.path = List.of();
				this.status = Status.FAILED;
				return this.status;
			}

			this.path = found.get();
			this.index = 0;
			this.status = Status.MOVING;
		}

		if (this.path.isEmpty()) {
			return this.status;
		}

		while (this.index < this.path.size() && pos.distanceTo(this.path.get(this.index).pos()) <= CLIMB_REACH) {
			this.index++;
		}

		if (this.index >= this.path.size()) {
			this.status = Status.ARRIVED;
			this.settled = true;
			return this.status;
		}

		Vec3 to = this.path.get(this.index).pos().subtract(pos);
		double distance = to.length();
		double step = Math.min(this.speed / 20.0, distance);
		this.velocity = distance < 1e-6 ? Vec3.ZERO : to.scale(step / distance);
		this.status = Status.MOVING;
		checkStuck(pos);
		return this.status;
	}

	/** Starts dealing with a closed door on the next points of the path, if it is close. */
	private boolean checkDoors(Vec3 pos) {
		ServerLevel level = this.brain.level();

		for (int i = this.index; i < Math.min(this.path.size(), this.index + 2); i++) {
			EnemyPaths.Waypoint point = this.path.get(i);
			BlockPos cell = point.cell();

			if (Gurneys.is(level.getBlockState(cell))) {
				// A gurney in the way (stage 15): shove it aside once it is within reach.
				if (horizontal(pos, Vec3.atBottomCenterOf(cell)) > DOOR_REACH) {
					return false;
				}

				this.gurney = cell.immutable();
				this.gurneyTicks = this.hunting ? GURNEY_HUNTING_TICKS : GURNEY_TICKS;
				return true;
			}

			Optional<BlockPos> lower = Doors.lowerHalf(level, cell).or(() -> Doors.lowerHalf(level, cell.above()));

			if (lower.isEmpty() || Doors.opening(level, lower.get()).orElse(DoorOpening.OPEN) == DoorOpening.OPEN) {
				continue;
			}

			if (horizontal(pos, Vec3.atBottomCenterOf(lower.get())) > DOOR_REACH) {
				return false;
			}

			DoorLock lock = Doors.lock(level, lower.get()).orElse(DoorLock.NONE);
			EnemyDefinition.Behavior behavior = this.brain.definition().behavior();

			if (lock == DoorLock.BOARDED && this.hunting && behavior.breaksBoards()) {
				this.breaking = true;
				this.doorTicks = Math.max(1, (int) Math.round(this.brain.definition().doors().breakSeconds() * 20));
			} else if (lock == DoorLock.NONE && behavior.opensDoors()) {
				this.breaking = false;
				this.doorTicks = this.hunting ? 2 : Math.max(1, (int) Math.round(this.brain.definition().doors().openSeconds() * 20));
			} else {
				// Locked since the path was made (or it may not open it): find another way.
				this.needPath = true;
				this.path = List.of();
				return false;
			}

			this.door = lower.get();
			return true;
		}

		return false;
	}

	private Status doorTick() {
		ServerLevel level = this.brain.level();
		this.status = Status.DOOR;

		if (Doors.opening(level, this.door).orElse(DoorOpening.OPEN) == DoorOpening.OPEN) {
			// Someone opened it meanwhile.
			this.door = null;
			return this.status;
		}

		this.doorTicks--;

		if (this.breaking && this.doorTicks % KNOCK_EVERY == 0 && this.doorTicks > 0) {
			Doors.sound(level, this.door, Sfx.DOOR_BASH, NoiseKind.DOOR_SLAM, null);
		}

		if (this.doorTicks > 0) {
			return this.status;
		}

		if (this.breaking) {
			Doors.setLock(level, this.door, DoorLock.NONE);
			Doors.set(level, this.door, DoorOpening.OPEN);
			Doors.sound(level, this.door, Sfx.DOOR_BREAK, NoiseKind.DOOR_SLAM, null);
		} else if (this.hunting) {
			Doors.set(level, this.door, DoorOpening.OPEN);
			Doors.sound(level, this.door, Sfx.DOOR_SLAM, NoiseKind.DOOR_SLAM, null);
		} else {
			Doors.set(level, this.door, DoorOpening.OPEN);
			Doors.sound(level, this.door, Sfx.DOOR_OPEN, NoiseKind.DOOR, null);
		}

		this.door = null;
		this.breaking = false;
		this.checkPos = null;
		return this.status;
	}

	private Status gurneyTick() {
		ServerLevel level = this.brain.level();
		this.status = Status.DOOR;

		if (!Gurneys.is(level.getBlockState(this.gurney))) {
			// Someone moved it meanwhile.
			this.gurney = null;
			return this.status;
		}

		if (--this.gurneyTicks > 0) {
			return this.status;
		}

		Gurneys.shove(level, this.gurney, this.brain.mob().position());
		this.gurney = null;
		this.checkPos = null;
		return this.status;
	}

	private void checkStuck(Vec3 pos) {
		if (this.checkPos == null) {
			this.checkPos = pos;
			this.checkTicks = 0;
			return;
		}

		if (++this.checkTicks < STUCK_EVERY) {
			return;
		}

		double moved = this.brain.climbs() ? pos.distanceTo(this.checkPos) : horizontal(pos, this.checkPos);

		if (moved < STUCK_MOVE) {
			if (++this.stuck >= MAX_STUCK) {
				this.status = Status.FAILED;
				this.path = List.of();
			} else {
				this.needPath = true;
			}
		} else {
			this.stuck = 0;
		}

		this.checkPos = pos;
		this.checkTicks = 0;
	}

	/**
	 * The cell the enemy stands in: the block of its feet, or — when it stands on the edge of a step, its middle already
	 * over the lower one beside it — the cell whose floor it is on. A path starts from the floor under the enemy, not
	 * from the one it overhangs (stage 6, stairs).
	 */
	private static BlockPos standing(EnemyEntity mob, EnemyPaths paths) {
		BlockPos feet = mob.blockPosition();
		double y = mob.getY();
		double floor = paths.height(feet);
		BlockPos best = feet;
		double bestGap = Double.isNaN(floor) ? Double.POSITIVE_INFINITY : Math.abs(floor - y);

		if (bestGap < EnemyPaths.FLAT) {
			return feet;
		}

		AABB box = mob.getBoundingBox();

		for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX); x++) {
			for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ); z++) {
				for (int dy = -1; dy <= 0; dy++) {
					BlockPos cell = new BlockPos(x, feet.getY() + dy, z);
					double height = paths.height(cell);

					if (!Double.isNaN(height) && Math.abs(height - y) < bestGap - 1e-6) {
						best = cell;
						bestGap = Math.abs(height - y);
					}
				}
			}
		}

		return best;
	}

	/**
	 * How near the enemy comes to a point of its path before it turns to the next one: the last point is walked up to;
	 * on flat floor a corner is cut wide; where the path steps up or down (stairs, a drop) it is hardly cut at all, so the
	 * body is on the step, not beside it, when it turns (stage 6).
	 */
	/**
	 * v0.6.4: whether the body, within the reach of a point of its path, may leave it behind: right on it ({@link
	 * #ON_POINT}), or cutting the corner ({@link #CORNER}) only when the way on to the next point is straight from where it
	 * stands. A turn round a screen or between furniture, cut early, walked the body into the screen, and it stood there (the
	 * doors of the seed sent patrols round such turns: the recovery room, ward № 1).
	 */
	private boolean cuts(EnemyEntity mob, Vec3 pos, int point) {
		if (point + 1 >= this.path.size()) {
			return true;
		}

		Vec3 here = this.path.get(point).pos();
		Vec3 next = this.path.get(point + 1).pos();

		if (Math.abs(next.y - here.y) >= EnemyPaths.FLAT) {
			// A step up or down: as before.
			return true;
		}

		// Right on the point (the middle of its cell), or the way on is straight from here — the gap between a table and a
		// desk of ward № 1 is a block wide, and a body a third of a block off the middle stuck on the table's edge.
		return passed(pos, here, ON_POINT) || straightTo(mob, pos, next);
	}

	/** Whether the body walks straight from {@code pos} to {@code to} with nothing in its way (blocks only, a hair off the floor). */
	private static boolean straightTo(EnemyEntity mob, Vec3 pos, Vec3 to) {
		double dx = to.x - pos.x;
		double dz = to.z - pos.z;
		double length = Math.hypot(dx, dz);

		if (length < 1.0e-6) {
			return true;
		}

		AABB box = mob.getBoundingBox().deflate(0.02, 0.0, 0.02).move(0.0, 0.1, 0.0);
		int samples = (int) Math.ceil(length / 0.25);

		for (int i = 1; i <= samples; i++) {
			double t = i / (double) samples;

			if (mob.level().getBlockCollisions(mob, box.move(dx * t, 0.0, dz * t)).iterator().hasNext()) {
				return false;
			}
		}

		return true;
	}

	private double reach(int point) {
		if (point == this.path.size() - 1) {
			return ARRIVE;
		}

		double y = this.path.get(point).pos().y;
		boolean flat = Math.abs(this.path.get(point + 1).pos().y - y) < EnemyPaths.FLAT
				&& (point == 0 || Math.abs(this.path.get(point - 1).pos().y - y) < EnemyPaths.FLAT);
		return flat ? CORNER : STEP_CORNER;
	}

	/**
	 * Whether the enemy at {@code pos} has passed a point of its path: over it and on its level. A point one floor down
	 * (the foot of a drop, the stairs under a gallery) is not passed from above (stage 6, maps with floors).
	 */
	static boolean passed(Vec3 pos, Vec3 point, double within) {
		return horizontal(pos, point) <= within && Math.abs(pos.y - point.y) <= LEVEL;
	}

	static double horizontal(Vec3 a, Vec3 b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}
}
