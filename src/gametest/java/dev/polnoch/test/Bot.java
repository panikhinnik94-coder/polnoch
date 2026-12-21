package dev.polnoch.test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.prop.IvStandBlock;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.Traps;

/**
 * A fake player that plays a round the way a careful person would (stage 6, the bot runs):
 *
 * <ul>
 * <li>it walks, cell by cell, the ways the enemies' own way finder gives — so it only goes where a body two blocks tall
 *     fits, by the stairs, never through a duct or over a barricade, and round a gurney (stage 15);</li>
 * <li>a closed door in its way it opens the quiet way, by holding the use button in front of it;</li>
 * <li>over a tripwire it crouches;</li>
 * <li>v0.6.4 (stage 24, «боты в обход ловушек»): round the traps of the round it walks as a careful player would — its
 *     ways keep out of a bear trap, the cloud of a gas valve, and (the quiet one) the creeping reach of a doll, a phone and
 *     a motion sensor ({@link Traps#avoided}); near a doll, a phone, in a sensor's sight or by a gurney with a tray the quiet
 *     one goes low ({@link Traps#wary}); the bell or the spring over a door on its own side it takes down before it opens
 *     the door, and a door whose bell or spring hangs on the far side, where it cannot be seen, it goes round when it
 *     can;</li>
 * <li>what it has to use (a fuse on a table, the fuse box, a card reader) it uses from the cell next to it, with the same
 *     interactions a client sends: a click or a hold.</li>
 * </ul>
 * Its ways are found over the room graph of the map first, as the enemies' are (stage 12). It knows nothing of stealth
 * but its manner ({@link Style}): the bot runs of the tests go without enemies and show that the trial can be played to
 * its end with every layout a seed gives, not that it is easy; the night runs ({@link NightlyGameTests}) put the three
 * manners against the orderlies and count how often each gets through.
 */
final class Bot {
	/** Blocks a tick: a player's walk, sprint and crouch, and down a ladder (v0.6.1). */
	static final double CLIMB = 0.15;
	static final double WALK = 0.2158;
	static final double SPRINT = 0.2806;
	static final double CROUCH = 0.0647;
	/** An orderly this near makes a quiet bot crouch. */
	static final double QUIET_RANGE = 12.0;
	/** Ticks a job may take once the bot has set about it (the long way back across the large map is some 2000). */
	static final int PATIENCE = 4000;
	/** How near a closed door the bot comes before it opens it. */
	private static final double DOOR_REACH = 1.45;
	/** v0.6.4: how many doors with a bell or a spring on the far side a way is planned round before the bot takes it as it is. */
	private static final int BLIND_TRIES = 6;
	private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

	/**
	 * How a bot plays (stage 12, «три манеры игры»): what it trades between time and noise.
	 */
	enum Style {
		/** «Тихий»: walks, crouches over tripwires and whenever an orderly is near, opens doors quietly by holding the button. */
		QUIET("quiet", true, false, false),
		/** «Бегун»: sprints everywhere, crouches over tripwires only, pushes doors open with a bang. */
		RUNNER("runner", true, true, true),
		/** «Шумный»: walks upright everywhere — over tripwires too, and they go off —, pushes doors open with a bang. */
		NOISY("noisy", false, false, true);

		private final String id;
		private final boolean mindsWires;
		private final boolean sprints;
		private final boolean pushesDoors;

		Style(String id, boolean mindsWires, boolean sprints, boolean pushesDoors) {
			this.id = id;
			this.mindsWires = mindsWires;
			this.sprints = sprints;
			this.pushesDoors = pushesDoors;
		}

		String id() {
			return this.id;
		}
	}

	private final ServerPlayer player;
	private final Round round;
	private final InteractionManager interactions;
	private final Style style;
	/** A night run: a bot out of play (caught) stops instead of failing its test. */
	private final boolean tolerant;
	private final Deque<Job> jobs = new ArrayDeque<>();
	private final List<String> done = new ArrayList<>();
	/** The block or cell of the job in hand, found when the bot sets about it. */
	private BlockPos target;
	private List<EnemyPaths.Waypoint> path;
	private int next;
	private BlockPos door;
	private boolean using;
	private int jobTicks;
	private String failure;
	private double walked;
	private int crouchedTicks;
	private int lowTicks;
	private int doorsOpened;
	private boolean doorPressed;
	private int waitingTicks;
	private int heldTicks;
	private int ways;
	private int waysOverRooms;
	/** v0.6.4: the bell or spring being taken down off the door in hand. */
	private BlockPos disarming;
	private int takenDown;
	private int waysThroughTraps;
	private int lowByTraps;
	/** v0.6.4: the bells and springs on the far side of doors it had no way round (each rings or slams once). */
	private final Set<BlockPos> blind = new HashSet<>();

	Bot(ServerPlayer player, Round round, InteractionManager interactions) {
		this(player, round, interactions, Style.QUIET, false);
	}

	Bot(ServerPlayer player, Round round, InteractionManager interactions, Style style, boolean tolerant) {
		this.player = player;
		this.round = round;
		this.interactions = interactions;
		this.style = style;
		this.tolerant = tolerant;
	}

	/**
	 * One thing to do.
	 *
	 * @param name   for the log
	 * @param target the block to use, or the cell to walk into
	 * @param use    use the block from the cell next to it (otherwise: walk into the cell)
	 * @param ready  the bot waits where it is until this holds
	 * @param done   the job is over when this holds
	 * @param foot   v0.6.1: the cell at the foot of a ladder the bot climbs down once it is in the cell of the job (null:
	 *               no ladder)
	 * @param again  stage 17: one more attempt at something: over already when its turn comes, it is passed over at once
	 */
	private record Job(String name, Supplier<BlockPos> target, boolean use, BooleanSupplier ready, BooleanSupplier done, Supplier<BlockPos> foot,
			boolean again) {
		Job(String name, Supplier<BlockPos> target, boolean use, BooleanSupplier ready, BooleanSupplier done) {
			this(name, target, use, ready, done, null, false);
		}

		Job asAgain() {
			return new Job(this.name, this.target, this.use, this.ready, this.done, this.foot, true);
		}
	}

	ServerPlayer player() {
		return this.player;
	}

	/** Walk to the block and use it (click or hold, whatever it takes) until {@code done}; wait for {@code ready} first. */
	Bot use(String name, Supplier<BlockPos> target, BooleanSupplier ready, BooleanSupplier done) {
		this.jobs.add(new Job(name, target, true, ready, done));
		return this;
	}

	/** Walk into the cell; over when {@code done} holds. */
	Bot go(String name, Supplier<BlockPos> target, BooleanSupplier ready, BooleanSupplier done) {
		this.jobs.add(new Job(name, target, false, ready, done));
		return this;
	}

	/**
	 * v0.6.1: climbs down a ladder: walks into the cell next to its top ({@code top}), steps over the open hatch and goes
	 * down at the speed a player climbs ({@value #CLIMB} blocks a tick) into the cell at its foot; over when it stands
	 * there. The enemies' way finder does not climb, so this is how the bots take the shaft of the lift.
	 */
	Bot climb(String name, Supplier<BlockPos> top, Supplier<BlockPos> foot, BooleanSupplier ready) {
		this.jobs.add(new Job(name, top, false, ready, () -> this.player.blockPosition().equals(foot.get()), foot, false));
		return this;
	}

	/** Stage 17: the job just added is one more attempt at something others were for: passed over when that is over. */
	Bot again() {
		this.jobs.add(this.jobs.pollLast().asAgain());
		return this;
	}

	/** Why the bot gave up, or null. */
	String failure() {
		return this.failure;
	}

	boolean idle() {
		return this.jobs.isEmpty();
	}

	/** Blocks walked so far. */
	double walked() {
		return this.walked;
	}

	int crouchedTicks() {
		return this.crouchedTicks;
	}

	int doorsOpened() {
		return this.doorsOpened;
	}

	Style style() {
		return this.style;
	}

	/** Ticks crouched near an orderly (a quiet bot). */
	int lowTicks() {
		return this.lowTicks;
	}

	/** Ticks in a row the job in hand has waited for its turn (another bot's task, a door the script opens). */
	int waitingTicks() {
		return this.waitingTicks;
	}

	/** The job in hand, for the log. */
	String job() {
		return this.jobs.isEmpty() ? "-" : this.jobs.peek().name();
	}

	/** Ticks held by an orderly or lying downed. */
	int heldTicks() {
		return this.heldTicks;
	}

	/** Ways found, and how many of them over the room graph. */
	int ways() {
		return this.ways;
	}

	int waysOverRooms() {
		return this.waysOverRooms;
	}

	/** v0.6.4: bells and springs taken down off doors. */
	int takenDown() {
		return this.takenDown;
	}

	/** v0.6.4: ways found only through the reach of a trap (no way round it). */
	int waysThroughTraps() {
		return this.waysThroughTraps;
	}

	/** v0.6.4: ticks gone low by a doll, a phone, a sensor or a tray. */
	int lowByTraps() {
		return this.lowByTraps;
	}

	/** v0.6.4: the bells and springs it had to set off from the far side of their doors. */
	Set<BlockPos> blind() {
		return Collections.unmodifiableSet(this.blind);
	}

	/** Out of play: caught, or out of the building. */
	boolean out() {
		return !inPlay();
	}

	String describe() {
		Job job = this.jobs.peek();
		return this.player.getName().getString() + " at " + this.player.blockPosition().toShortString() + (this.failure != null ? " FAILED: " + this.failure
				: job == null ? " idle" : " doing '" + job.name() + "' for " + this.jobTicks + " ticks") + " done " + this.done;
	}

	private boolean inPlay() {
		return this.round.role(this.player.getUUID()).map(role -> role.inPlay()).orElse(false);
	}

	/** One tick of the bot. */
	void tick() {
		while (this.jobTicks == 0 && !this.jobs.isEmpty() && this.jobs.peek().again() && this.jobs.peek().done().getAsBoolean()) {
			this.jobs.poll();
			this.waitingTicks = 0;
		}

		Job job = this.jobs.peek();

		if (this.failure != null || job == null) {
			return;
		}

		if (job.done().getAsBoolean()) {
			finish(job);
			return;
		}

		if (!inPlay()) {
			if (this.tolerant) {
				// Caught: the bot is out, as a person would be; its jobs stay undone.
				this.interactions.release(this.player);
				return;
			}

			fail("out of play in the middle of '" + job.name() + "'");
			return;
		}

		if (held()) {
			// An orderly holds it, or it lies downed: nothing to do but wait (a bot does not struggle).
			this.heldTicks++;
			this.player.setSprinting(false);
			return;
		}

		if (!job.ready().getAsBoolean()) {
			this.waitingTicks++;
			return;
		}

		this.waitingTicks = 0;

		if (++this.jobTicks > PATIENCE * (this.tolerant ? 3 : 1)) {
			fail("'" + job.name() + "' took more than " + PATIENCE * (this.tolerant ? 3 : 1) + " ticks");
			return;
		}

		ServerLevel level = this.round.level();

		if (this.door != null) {
			if (Doors.opening(level, this.door).orElse(DoorOpening.OPEN) == DoorOpening.OPEN) {
				this.interactions.release(this.player);
				this.door = null;
				this.doorPressed = false;
				this.doorsOpened++;
			} else if (takeDown()) {
				return;
			} else if (this.style.pushesDoors) {
				// A short click: pressed this tick, let go the next — the door is pushed open with a bang.
				if (this.doorPressed) {
					this.interactions.release(this.player);
				} else {
					this.interactions.use(this.player, new InteractionTarget.OfBlock(this.door));
				}

				this.doorPressed = !this.doorPressed;
				return;
			} else {
				this.interactions.use(this.player, new InteractionTarget.OfBlock(this.door));
				return;
			}
		}

		if (this.path == null) {
			this.target = job.target().get();
			this.path = route(job);
			this.next = 0;

			if (this.path == null) {
				return;
			}
		}

		if (this.next < this.path.size()) {
			step(level);
			return;
		}

		if (job.foot() != null) {
			climbDown(job.foot().get());
			return;
		}

		if (job.use()) {
			this.using = true;
			this.interactions.use(this.player, new InteractionTarget.OfBlock(this.target));
		}
	}

	private void finish(Job job) {
		if (this.using || this.door != null || this.disarming != null) {
			this.interactions.release(this.player);
		}

		this.using = false;
		this.door = null;
		this.disarming = null;
		this.doorPressed = false;
		this.path = null;
		this.target = null;
		this.jobTicks = 0;
		this.waitingTicks = 0;
		// Whoever stands in a wire stays down until they are out of it; v0.6.4: so does a quiet one by a trap that sees.
		this.player.setShiftKeyDown(stayLow(this.player.position()));
		this.player.setSprinting(false);
		this.done.add(job.name());
		this.jobs.poll();
	}

	private void fail(String why) {
		this.failure = why;
		this.interactions.release(this.player);
	}

	/** A way found and whether it went over the room graph. */
	private record Way(List<EnemyPaths.Waypoint> path, boolean overRooms) {
	}

	/**
	 * The way to the job: into its cell, or to the nearest of the cells next to the block to use. v0.6.4: round the traps
	 * a player of its manner minds and, for a quiet bot, round the doors whose bell or spring hangs on their far side; only
	 * when there is no such way, the plain one.
	 */
	private List<EnemyPaths.Waypoint> route(Job job) {
		BlockPos from = this.player.blockPosition();
		List<BlockPos> goals = job.use() ? besides(this.target) : List.of(this.target);
		Set<BlockPos> shunned = new HashSet<>();
		// Round the IV stands too, if there is a way; round the traps at least.
		boolean stands = true;
		Way best = shortest(from, goals, Care.STANDS, shunned);

		if (best == null) {
			stands = false;
			best = shortest(from, goals, Care.TRAPS, shunned);
		}

		for (int tries = 0; best != null && this.style == Style.QUIET && tries < BLIND_TRIES; tries++) {
			Optional<BlockPos> door = blindDoor(best.path());

			if (door.isEmpty()) {
				break;
			}

			shunned.add(door.get());
			Way other = shortest(from, goals, stands ? Care.STANDS : Care.TRAPS, shunned);

			if (other == null) {
				break;
			}

			best = other;
		}

		if (best == null) {
			best = shortest(from, goals, Care.NONE, Set.of());
			this.waysThroughTraps += best != null ? 1 : 0;
		}

		if (best != null) {
			this.ways++;
			this.waysOverRooms += best.overRooms() ? 1 : 0;
		}

		if (best == null) {
			fail("no way from " + from.toShortString() + " to '" + job.name() + "' at " + this.target.toShortString() + " (cells tried: " + goals + ")");
		}

		return best == null ? null : best.path();
	}

	/** What a way keeps out of: the traps and the IV stands, the traps only, nothing. */
	private enum Care {
		STANDS,
		TRAPS,
		NONE
	}

	/** The shortest way to one of the goals: round what {@code care} says and out of the shunned doors. */
	private Way shortest(BlockPos from, List<BlockPos> goals, Care care, Set<BlockPos> shunned) {
		Traps traps = this.round.traps();
		ServerLevel level = this.round.level();
		boolean noisy = this.style != Style.QUIET;
		// A quiet bot walks round a standing IV stand too, when it can (upright through it, it would knock it over).
		boolean stands = care == Care.STANDS && !noisy;
		Predicate<BlockPos> avoid = care == Care.NONE ? cell -> false : cell -> shunned.contains(cell) || traps.avoided(cell, noisy)
				|| stands && IvStandBlock.standing(level.getBlockState(cell));
		Way best = null;
		double bestLength = Double.POSITIVE_INFINITY;

		for (BlockPos goal : goals) {
			EnemyPaths paths = this.round.enemies().walkerPaths(avoid);
			Optional<List<EnemyPaths.Waypoint>> found = paths.find(from, goal, 0.0, false);

			if (found.isPresent() && length(found.get()) < bestLength) {
				best = new Way(found.get(), paths.corridorUsed());
				bestLength = length(found.get());
			}
		}

		return best;
	}

	/** v0.6.4: the first closed door of the way with an armed bell or spring hung on the side the way comes out on. */
	private Optional<BlockPos> blindDoor(List<EnemyPaths.Waypoint> path) {
		ServerLevel level = this.round.level();

		for (int i = 1; i < path.size(); i++) {
			BlockPos door = path.get(i).door();

			if (door == null || Doors.opening(level, door).orElse(DoorOpening.OPEN) == DoorOpening.OPEN) {
				continue;
			}

			Optional<Traps.Trap> hung = this.round.traps().overDoor(door);

			if (hung.isPresent() && !sameSide(hung.get(), door, path.get(i - 1).pos())) {
				return Optional.of(door);
			}
		}

		return Optional.empty();
	}

	/** Whether {@code at} is on the side of the door its bell or spring hangs on (where it can be seen and reached). */
	private static boolean sameSide(Traps.Trap trap, BlockPos door, Vec3 at) {
		double sideX = trap.pos().getX() - door.getX();
		double sideZ = trap.pos().getZ() - door.getZ();
		return sideX * (at.x - (door.getX() + 0.5)) + sideZ * (at.z - (door.getZ() + 0.5)) > 0.0;
	}

	/**
	 * v0.6.4: before it opens a door, a quiet bot takes down the bell or the spring hung over it on its own side (holding
	 * the use button on it, as a player would); the button is let go once it is down. One on the far side it cannot see:
	 * the door is opened and it goes off. True while the bot is busy with it.
	 */
	private boolean takeDown() {
		if (this.style != Style.QUIET) {
			return false;
		}

		Optional<Traps.Trap> hung = this.round.traps().overDoor(this.door);

		if (hung.isPresent() && !sameSide(hung.get(), this.door, this.player.position())) {
			this.blind.add(hung.get().pos().immutable());
			hung = Optional.empty();
		}

		if (hung.isEmpty()) {
			if (this.disarming != null) {
				// Down: the button is let go before the door is opened with it.
				this.interactions.release(this.player);
				this.disarming = null;
				return true;
			}

			return false;
		}

		BlockPos at = hung.get().pos();

		if (!at.equals(this.disarming)) {
			this.disarming = at.immutable();
			this.takenDown++;
		}

		this.interactions.use(this.player, new InteractionTarget.OfBlock(at));
		return true;
	}

	/**
	 * The cells a player uses a block from: next to it on one of its four sides, on its own level (a door) or a level
	 * lower (something on a table, a switch on the wall), where a body can stand.
	 */
	private List<BlockPos> besides(BlockPos target) {
		EnemyPaths paths = this.round.enemies().walkerPaths();
		List<BlockPos> cells = new ArrayList<>();

		for (int down = 0; down <= 1; down++) {
			for (int[] side : SIDES) {
				BlockPos cell = target.offset(side[0], -down, side[1]);

				if (!Double.isNaN(paths.height(cell))) {
					cells.add(cell);
				}
			}
		}

		return cells;
	}

	private static double length(List<EnemyPaths.Waypoint> path) {
		double total = 0.0;

		for (int i = 1; i < path.size(); i++) {
			total += path.get(i).pos().distanceTo(path.get(i - 1).pos());
		}

		return total;
	}

	/** Walks on towards the next point of the way: stops at a closed door to open it, crouches over a tripwire. */
	private void step(ServerLevel level) {
		EnemyPaths.Waypoint to = this.path.get(this.next);
		Vec3 pos = this.player.position();
		Vec3 delta = to.pos().subtract(pos);
		double distance = delta.length();

		if (to.door() != null && Doors.opening(level, to.door()).orElse(DoorOpening.OPEN) != DoorOpening.OPEN
				&& Math.hypot(delta.x, delta.z) <= DOOR_REACH) {
			this.door = to.door();
			this.player.setShiftKeyDown(stayLow(pos));
			this.player.setSprinting(false);
			return;
		}

		if (distance < 1e-6) {
			this.next++;
			return;
		}

		boolean wire = this.style.mindsWires && wireAhead(pos, delta, distance);
		// v0.6.4: by a doll, a phone, in a motion sensor's sight, by a gurney with a tray — here or a step ahead.
		boolean trapNear = !wire && this.style == Style.QUIET && (this.round.traps().wary(pos)
				|| this.round.traps().wary(pos.add(delta.scale(Math.min(1.0, distance) / Math.max(distance, 1.0e-6)))));
		boolean wary = !wire && !trapNear && this.style == Style.QUIET && orderlyNear(pos);
		boolean low = wire || trapNear || wary;
		boolean sprint = !low && this.style.sprints;
		this.player.setShiftKeyDown(low);
		this.player.setSprinting(sprint);
		double speed = low ? CROUCH : sprint ? SPRINT : WALK;

		if (wire) {
			this.crouchedTicks++;
		}

		if (trapNear) {
			this.lowByTraps++;
		}

		if (wary) {
			this.lowTicks++;
		}

		Vec3 moved = distance <= speed ? to.pos() : pos.add(delta.scale(speed / distance));
		float yaw = (float) (Math.toDegrees(Math.atan2(-delta.x, delta.z)));
		this.player.snapTo(moved.x, moved.y, moved.z, yaw, 0.0F);
		this.player.setOnGround(true);
		this.walked += Math.min(distance, speed);

		if (distance <= speed) {
			this.next++;
		}
	}

	/** Over to the ladder's column, then down it, as far as the cell at its foot. */
	private void climbDown(BlockPos foot) {
		Vec3 pos = this.player.position();
		Vec3 column = Vec3.atBottomCenterOf(foot);
		double dx = column.x - pos.x;
		double dz = column.z - pos.z;
		double across = Math.hypot(dx, dz);
		this.player.setShiftKeyDown(false);
		this.player.setSprinting(false);

		if (across > 1.0e-3) {
			double step = Math.min(across, WALK);
			this.player.snapTo(pos.x + dx / across * step, pos.y, pos.z + dz / across * step, this.player.getYRot(), 0.0F);
			this.walked += step;
			return;
		}

		double y = Math.max(column.y, pos.y - CLIMB);
		this.player.snapTo(column.x, y, column.z, this.player.getYRot(), 0.0F);
		this.player.setOnGround(y <= column.y + 1.0e-6);
		this.player.resetFallDistance();
		this.walked += pos.y - y;
	}

	/**
	 * v0.6.4: whether the bot keeps low where it stops (a door to open, a job done): in a wire, or — a quiet one — by a doll,
	 * a phone, in a motion sensor's sight. Standing up there for a tick, still counted as moving, a sensor saw it.
	 */
	private boolean stayLow(Vec3 pos) {
		return this.style.mindsWires && inWire(pos) || this.style == Style.QUIET && this.round.traps().wary(pos);
	}

	/** Held by an orderly or lying downed. */
	private boolean held() {
		return this.round.body(this.player.getUUID()).map(body -> body.state().grabbed() || body.state().downed()).orElse(false);
	}

	private boolean orderlyNear(Vec3 pos) {
		for (EnemyBrain brain : this.round.enemies().brains()) {
			if (brain.mob().position().distanceTo(pos) < QUIET_RANGE) {
				return true;
			}
		}

		return false;
	}

	private boolean inWire(Vec3 pos) {
		return this.round.traps().isWire(BlockPos.containing(pos.x, pos.y + 0.1, pos.z));
	}

	/** Whether the bot stands in a wire or is about to step into one. */
	private boolean wireAhead(Vec3 pos, Vec3 delta, double distance) {
		if (inWire(pos)) {
			return true;
		}

		// Every spot of the way up to 0.9 ahead, finely: a wire whose corner the way only clips is a wire too, and the next
		// step must not land the feet in it standing.
		for (double ahead = 0.05; ahead <= 0.9 && ahead <= distance + 0.3; ahead += 0.05) {
			Vec3 point = pos.add(delta.scale(ahead / distance));

			if (this.round.traps().isWire(BlockPos.containing(point.x, point.y + 0.1, point.z))) {
				return true;
			}
		}

		Vec3 step = pos.add(delta.scale(Math.min(WALK, distance) / distance));
		return this.round.traps().isWire(BlockPos.containing(step.x, step.y + 0.1, step.z));
	}
}
