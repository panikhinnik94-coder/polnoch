package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.objective.HandLift;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.prop.LiftDialBlock;
import dev.polnoch.sound.Sfx;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The lifts of a trial (v0.5.1, the playtest of v0.5.0: an orderly walked into the cabin of «Корпус «Белый»», and the
 * lift could not be turned or ridden). A lift ({@link TrialDefinition.Lift}) is a cabin — a zone with a door — and the
 * zone of the same size it goes to. It goes in one of two ways: the script sends it on a ride of {@code ride_seconds}
 * ({@code {"type": "lift", "zone": "lift_top"}}), or — v0.6.1, Issue #20 — a task moves it by hand ({@link #hand}: the
 * winch of the hospital), and it goes as far as it is turned. The rules no mechanism of a trial may break
 * (docs/CONVENTIONS.md, «Ни одна цель не становится невыполнимой»):
 * <ul>
 *     <li><b>Nobody else rides.</b> Enemies never go into a cabin or its doorway — they are out of their ways
 *     ({@link Round#keepOut()}) and put back outside if they are found there — and are put out once more as the doors
 *     shut.</li>
 *     <li><b>The doors shut first.</b> A player standing in the doorway holds them, and is told so. A mechanism stuck
 *     for {@code jam_seconds} resets itself: the doors shut, whoever was in their way is inside the cabin, and it
 *     goes.</li>
 *     <li><b>The ride is safe.</b> Players shut in a cabin on its way, and until its doors open, are out of every enemy's
 *     reach ({@link #sheltered}); nobody holds them as it goes.</li>
 *     <li><b>There is somewhere to go.</b> Before the doors open at the other end, enemies are put out of the cabin and of
 *     the landing in front of its door ({@value #LANDING_DEPTH} blocks out, {@value #LANDING_SIDE} to each side).</li>
 * </ul>
 * v0.6.1: the dials of a lift ({@code dials}, {@link LiftDialBlock}) follow its cabin quarter of a floor by quarter, and
 * a floor it passes is heard — in the cabin and on that floor. The events: {@link EventKind#LIFT_DEPARTED} (the id is
 * the cabin it left) and {@link EventKind#LIFT_ARRIVED} (the cabin it reached); the trial's triggers open the rest of the
 * way on the second.
 */
public final class RoundLift {
	/** The doors open this long after the cabin stops, ticks. */
	static final int ARRIVE_TICKS = 20;
	/** «The doors are held» is said this often, ticks. */
	static final int HELD_MESSAGE_EVERY = 40;
	/** The landing a cabin's doors open onto: this many blocks out of the doorway… */
	static final int LANDING_DEPTH = 3;
	/** …and this many to each side of it. */
	static final int LANDING_SIDE = 2;
	/** A body holds the doors when it is this far into the doorway, blocks. */
	static final double IN_DOORWAY = 0.2;
	/** The dials show quarters of a floor: a floor is passed every this many steps of the needle. */
	static final int FLOOR_STEPS = 4;

	private final Round round;
	private Ride ride;
	/** Where the cabin of each lift stands between rides (the zone), once it has gone somewhere. */
	private final Map<String, String> at = new HashMap<>();

	RoundLift(Round round) {
		this.round = round;
	}

	/** The phases of a ride. */
	public enum Phase {
		/** The doors shut (or are held). */
		CLOSING,
		/** On its way, the doors shut. */
		RIDING,
		/** Stopped at the other end; the doors open in a moment. */
		ARRIVING
	}

	/** A lift on its way. */
	private static final class Ride {
		final TrialDefinition.Lift lift;
		final String from;
		final String to;
		final String fromDoor;
		final String toDoor;
		/** v0.6.1: moved by hand — it goes as far as it is moved, not by the clock. */
		final boolean driven;
		Phase phase = Phase.CLOSING;
		int ticks;
		int held;
		/** How far it has gone, 0–1. */
		double progress;
		/** The needle the dials show now; -1 before the first. */
		int shown = -1;

		Ride(TrialDefinition.Lift lift, String from, String to, String fromDoor, String toDoor, boolean driven) {
			this.lift = lift;
			this.from = from;
			this.to = to;
			this.fromDoor = fromDoor;
			this.toDoor = toDoor;
			this.driven = driven;
		}
	}

	/**
	 * Sends the lift whose cabin (or the zone it goes to) is {@code zone} to its other end, on a ride of its
	 * {@code ride_seconds}. Nothing while a lift is on its way, or if the zone is no lift's. Whether it is sent.
	 */
	public boolean send(String zone) {
		if (this.ride != null) {
			Polnoch.LOGGER.warn("Round #{}: the lift is sent from {} while on its way from {}: ignored", this.round.id(), zone, this.ride.from);
			return false;
		}

		for (TrialDefinition.Lift lift : this.round.definition().lifts()) {
			if (lift.cabin().equals(zone) || lift.to().equals(zone)) {
				return start(lift, zone, false);
			}
		}

		Polnoch.LOGGER.warn("Round #{}: no lift has the zone {}", this.round.id(), zone);
		return false;
	}

	/** Sets a lift off from {@code from} (its cabin or the zone it goes to). */
	private boolean start(TrialDefinition.Lift lift, String from, boolean driven) {
		this.ride = lift.cabin().equals(from) ? new Ride(lift, lift.cabin(), lift.to(), lift.door(), lift.arrivalDoor(), driven)
				: new Ride(lift, lift.to(), lift.cabin(), lift.arrivalDoor(), lift.door(), driven);
		Polnoch.LOGGER.info("Round #{}: the lift goes from {} to {}{}", this.round.id(), this.ride.from, this.ride.to, driven ? ", turned by hand" : "");
		tick();
		return true;
	}

	/**
	 * v0.6.1: the lift of a zone (its cabin or the zone it goes to) as a task moves it by hand. Empty when no lift of the
	 * trial has the zone.
	 */
	public Optional<HandLift> hand(String zone) {
		for (TrialDefinition.Lift lift : this.round.definition().lifts()) {
			if (lift.cabin().equals(zone) || lift.to().equals(zone)) {
				return Optional.of(new Hand(lift));
			}
		}

		return Optional.empty();
	}

	/** Where the cabin of the lift stands now (the zone), when it is not on its way. */
	private String standing(TrialDefinition.Lift lift) {
		return this.at.getOrDefault(lift.cabin(), lift.cabin());
	}

	/** The phase of the lift on its way; empty when none is. */
	public Optional<Phase> phase() {
		return Optional.ofNullable(this.ride).map(ride -> ride.phase);
	}

	/** v0.6.1: how far the lift on its way has gone, 0–1; empty when none is. */
	public Optional<Double> progress() {
		return Optional.ofNullable(this.ride).map(ride -> ride.progress);
	}

	/** A player shut in a cabin on its way (or stopped, its doors still shut): out of every enemy's reach. */
	public boolean sheltered(ServerPlayer player) {
		if (this.ride == null || this.ride.phase == Phase.CLOSING) {
			return false;
		}

		String cabin = this.ride.phase == Phase.RIDING ? this.ride.from : this.ride.to;
		return this.round.zoneBox(cabin).contains(player.position().add(0.0, 0.1, 0.0));
	}

	public boolean sheltered(UUID player) {
		return this.round.player(player).map(this::sheltered).orElse(false);
	}

	/**
	 * The places enemies never go: every cabin and the zone it goes to, with the walls around them and the doorway
	 * (each zone one block wider to every side).
	 */
	public List<AABB> keepOut() {
		List<AABB> boxes = new ArrayList<>();

		for (TrialDefinition.Lift lift : this.round.definition().lifts()) {
			boxes.add(this.round.zoneBox(lift.cabin()).inflate(1.0, 0.0, 1.0));
			boxes.add(this.round.zoneBox(lift.to()).inflate(1.0, 0.0, 1.0));
		}

		return boxes;
	}

	void tick() {
		if (this.ride == null) {
			return;
		}

		Ride ride = this.ride;

		switch (ride.phase) {
			case CLOSING -> close(ride);
			case RIDING -> {
				if (!ride.driven) {
					ride.progress = Math.min(1.0, (double) ++ride.ticks / ride.lift.rideTicks());
					follow(ride);

					if (ride.progress >= 1.0) {
						stop(ride);
					}
				}
			}
			case ARRIVING -> {
				if (++ride.ticks >= ARRIVE_TICKS) {
					open(ride);
				}
			}
		}
	}

	/** The doors shut — unless somebody stands in them; a mechanism held too long resets itself. */
	private void close(Ride ride) {
		AABB doorway = doorway(ride.fromDoor).orElse(null);
		AABB cabin = this.round.zoneBox(ride.from);

		if (doorway == null) {
			depart(ride, cabin, List.of());
			return;
		}

		AABB core = doorway.deflate(IN_DOORWAY, 0.0, IN_DOORWAY);
		List<ServerPlayer> holding = this.round.playersInPlay().stream().filter(player -> player.getBoundingBox().intersects(core)).toList();

		if (holding.isEmpty()) {
			depart(ride, cabin, List.of(doorway));
			return;
		}

		ride.held++;

		if (ride.held >= ride.lift.jamTicks()) {
			// The mechanism resets itself: whoever is in the way is in the cabin, and it goes.
			for (ServerPlayer player : holding) {
				pullIn(player, cabin);
				this.round.actionBar(player, Component.translatable("message.polnoch.lift.reset").withStyle(ChatFormatting.GRAY));
			}

			Polnoch.LOGGER.info("Round #{}: the lift's doors at {} were held for {} ticks: the mechanism reset, {} player(s) pulled in", this.round.id(),
					ride.fromDoor, ride.held, holding.size());
			depart(ride, cabin, List.of(doorway));
			return;
		}

		if (ride.held % HELD_MESSAGE_EVERY == 1) {
			Component message = Component.translatable("message.polnoch.lift.held").withStyle(ChatFormatting.YELLOW);

			for (ServerPlayer player : this.round.playersInPlay()) {
				if (player.getBoundingBox().intersects(doorway) || cabin.contains(player.position().add(0.0, 0.1, 0.0))) {
					this.round.actionBar(player, message);
				}
			}
		}
	}

	/** The doors shut, enemies put out of the cabin and its doorway; nobody is held as the cabin goes. */
	private void depart(Ride ride, AABB cabin, List<AABB> doorway) {
		List<AABB> clear = new ArrayList<>(doorway);
		clear.add(cabin);
		this.round.enemies().putOut(clear);

		for (ServerPlayer player : this.round.playersInPlayIn(ride.from)) {
			this.round.enemies().free(player.getUUID());
		}

		this.round.setDoor(ride.fromDoor, false);
		this.round.object(ride.fromDoor).ifPresent(door -> Sfx.play(this.round.level(), door.pos(), Sfx.LIFT_START, SoundSource.BLOCKS));
		ride.phase = Phase.RIDING;
		ride.ticks = 0;
		follow(ride);
		this.round.post(TrialEvent.of(EventKind.LIFT_DEPARTED, ride.from));
	}

	/** v0.6.1: moves a ride turned by hand on; at the end of the way it stops. */
	private void move(Ride ride, double share) {
		if (ride.phase != Phase.RIDING || share <= 0.0) {
			return;
		}

		ride.progress = Math.min(1.0, ride.progress + share);
		follow(ride);

		if (ride.progress >= 1.0) {
			stop(ride);
		}
	}

	/**
	 * v0.6.1: the dials follow the cabin, and a floor it passes is heard — in the cabin (its riders) and on that floor, at
	 * the shaft.
	 */
	private void follow(Ride ride) {
		AABB from = this.round.zoneBox(ride.from);
		AABB to = this.round.zoneBox(ride.to);
		boolean down = from.minY > to.minY;
		double height = down ? 1.0 - ride.progress : ride.progress;
		int needle = (int) Math.round(height * LiftDialBlock.STEPS);

		if (needle == ride.shown) {
			return;
		}

		int before = ride.shown;
		ride.shown = needle;

		for (String dial : ride.lift.dials()) {
			this.round.object(dial).ifPresent(object -> LiftDialBlock.show(this.round.level(), object.pos(), needle));
		}

		// A floor passed between the two ends (not the end the cabin leaves or the one it reaches).
		if (before >= 0 && needle % FLOOR_STEPS == 0 && needle > 0 && needle < LiftDialBlock.STEPS) {
			AABB bottom = down ? to : from;
			AABB top = down ? from : to;
			double y = bottom.minY + (top.minY - bottom.minY) * needle / LiftDialBlock.STEPS;
			Vec3 shaft = new Vec3(from.getCenter().x, y + 1.0, from.getCenter().z);
			Sfx.play(this.round.level(), BlockPos.containing(shaft), Sfx.LIFT_PASS, SoundSource.BLOCKS);
			Sfx.play(this.round.level(), BlockPos.containing(from.getCenter()), Sfx.LIFT_PASS, SoundSource.BLOCKS);
		}
	}

	/** At the other end: the players are there, the doors open in a moment. */
	private void stop(Ride ride) {
		ride.progress = 1.0;
		follow(ride);
		this.round.enemies().putOut(clearing(ride));
		int moved = this.round.movePlayers(ride.from, ride.to);
		this.round.object(ride.toDoor).ifPresent(door -> Sfx.play(this.round.level(), door.pos(), Sfx.LIFT_STOP, SoundSource.BLOCKS));
		ride.phase = Phase.ARRIVING;
		ride.ticks = 0;
		this.at.put(ride.lift.cabin(), ride.to);
		Polnoch.LOGGER.info("Round #{}: the lift is down at {} with {} player(s)", this.round.id(), ride.to, moved);
	}

	/** The doors open onto a clear landing. */
	private void open(Ride ride) {
		int moved = this.round.enemies().putOut(clearing(ride));

		if (moved > 0) {
			Polnoch.LOGGER.info("Round #{}: {} enemy(ies) put out of the landing of {}", this.round.id(), moved, ride.to);
		}

		this.round.setDoor(ride.toDoor, true);
		this.ride = null;
		this.round.post(TrialEvent.of(EventKind.LIFT_ARRIVED, ride.to));
	}

	/** What must be clear when the doors open at the other end: the cabin, its doorway and the landing. */
	private List<AABB> clearing(Ride ride) {
		List<AABB> boxes = new ArrayList<>();
		AABB cabin = this.round.zoneBox(ride.to);
		boxes.add(cabin);
		doorway(ride.toDoor).ifPresent(doorway -> {
			boxes.add(doorway);
			landing(doorway, cabin).ifPresent(boxes::add);
		});
		return boxes;
	}

	/** The two cells of a door (its lower half is the object), as a box. */
	private Optional<AABB> doorway(String door) {
		return this.round.object(door).map(RoundObject::pos).map(pos -> new AABB(pos).expandTowards(0.0, 1.0, 0.0));
	}

	/**
	 * The landing in front of a door: {@value #LANDING_DEPTH} blocks out of the doorway (the side away from the cabin) and
	 * {@value #LANDING_SIDE} to each side of it, two blocks high.
	 */
	public static Optional<AABB> landing(AABB doorway, AABB cabin) {
		Vec3 centre = doorway.getCenter();

		for (Direction direction : Direction.Plane.HORIZONTAL) {
			Vec3 next = centre.add(direction.getStepX(), 0.0, direction.getStepZ());

			if (cabin.contains(next)) {
				Direction out = direction.getOpposite();
				AABB landing = doorway.expandTowards(out.getStepX() * LANDING_DEPTH, 0.0, out.getStepZ() * LANDING_DEPTH);
				return Optional.of(out.getAxis() == Direction.Axis.X ? landing.inflate(0.0, 0.0, LANDING_SIDE) : landing.inflate(LANDING_SIDE, 0.0, 0.0));
			}
		}

		return Optional.empty();
	}

	/** Puts a player who held the doors on the nearest cell of the cabin, facing the way they looked. */
	private void pullIn(ServerPlayer player, AABB cabin) {
		InteractionManager.get(this.round.server()).ifPresent(manager -> manager.interrupt(player, "message.polnoch.interaction.lost"));
		double x = Math.clamp(player.getX(), cabin.minX + 0.5, cabin.maxX - 0.5);
		double z = Math.clamp(player.getZ(), cabin.minZ + 0.5, cabin.maxZ - 0.5);
		BlockPos cell = BlockPos.containing(x, cabin.minY + 0.1, z);
		Vec3 at = new Vec3(cell.getX() + 0.5, cabin.minY, cell.getZ() + 0.5);
		player.teleport(new TeleportTransition(this.round.level(), at, Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
	}

	/** The round is over: no lift is on its way. */
	void clear() {
		this.ride = null;
		this.at.clear();
	}

	/** v0.6.1: one lift of the trial, as a task moves it by hand. */
	private final class Hand implements HandLift {
		private final TrialDefinition.Lift lift;

		Hand(TrialDefinition.Lift lift) {
			this.lift = lift;
		}

		private Optional<Ride> mine() {
			return RoundLift.this.ride != null && RoundLift.this.ride.lift == this.lift ? Optional.of(RoundLift.this.ride) : Optional.empty();
		}

		@Override
		public HandLift.Phase phase() {
			Optional<Ride> ride = mine();

			if (ride.isPresent()) {
				return switch (ride.get().phase) {
					case CLOSING -> HandLift.Phase.CLOSING;
					case RIDING -> HandLift.Phase.MOVING;
					case ARRIVING -> HandLift.Phase.ARRIVED;
				};
			}

			return standing(this.lift).equals(this.lift.cabin()) ? HandLift.Phase.WAITING : HandLift.Phase.ARRIVED;
		}

		@Override
		public boolean setOff() {
			if (RoundLift.this.ride != null || phase() != HandLift.Phase.WAITING) {
				return false;
			}

			return start(this.lift, standing(this.lift), true);
		}

		@Override
		public double progress() {
			return mine().map(ride -> ride.progress).orElse(phase() == HandLift.Phase.ARRIVED ? 1.0 : 0.0);
		}

		@Override
		public void move(double share) {
			mine().ifPresent(ride -> RoundLift.this.move(ride, share));
		}

		@Override
		public List<ServerPlayer> riders() {
			Optional<Ride> ride = mine();

			if (ride.isEmpty() || ride.get().phase == RoundLift.Phase.ARRIVING) {
				return List.of();
			}

			return RoundLift.this.round.playersInPlayIn(ride.get().from);
		}

		@Override
		public void finish() {
			if (phase() == HandLift.Phase.WAITING && RoundLift.this.ride == null) {
				// Nobody turned it: it goes the way the script sends a lift.
				start(this.lift, standing(this.lift), false);
				return;
			}

			mine().ifPresent(ride -> {
				if (ride.phase == RoundLift.Phase.CLOSING) {
					// The doors shut at once (whoever is in them is pulled in), and it goes.
					ride.held = ride.lift.jamTicks();
					close(ride);
				}

				if (ride.phase == RoundLift.Phase.RIDING) {
					RoundLift.this.move(ride, 1.0);
				}
			});
		}
	}
}
