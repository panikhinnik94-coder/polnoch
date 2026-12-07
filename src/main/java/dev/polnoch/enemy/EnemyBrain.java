package dev.polnoch.enemy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Senses;

/**
 * The mind of one enemy (docs/ARCHITECTURE.md, «ИИ врагов»). Every tick it perceives, decides and moves its body.
 *
 * <p><b>Sight.</b> A cone of {@code senses.field_of_view} along the head. A player is seen in the cone, in line of sight
 * and no farther than their visibility allows ({@code Exposure} × 24 blocks × {@code senses.sight_multiplier}); anyone in
 * the open within {@code senses.touch_range} is noticed whatever the direction. Seeing fills the player's awareness
 * meter: at full speed in {@code visibility.full_detection_seconds} (1.2 s), faster close by (×1.5) and slower at the
 * edge of the range (×0.5), ×1.5 when the enemy is already on edge, ×3 for the target it hunts. Unseen, the meter fades
 * in {@code suspicion.forget_seconds}. Full — the player is spotted. Someone inside a locker or a crate is made out
 * through the louvres only straight ahead (± {@value #LOUVRE_HALF_ANGLE}°), and never while the enemy goes to open that
 * very spot (the roll of the check decides) or soon after an enemy looked into it (only a noise from inside counts).
 *
 * <p><b>Hearing.</b> Every noise a player makes that reaches the enemy through the blocks ({@link Senses#audibleAt}) with
 * a strength above {@code senses.hearing_threshold}. A noise is a point of interest of level 0.3 + strength. The noises
 * of enemies themselves (doors they open) mean nothing to it, except the alarm shout of another enemy.
 *
 * <p><b>States.</b> Patrol → (interest ≥ {@code suspicion.alert}) alert: stops and looks → (≥ {@code investigate})
 * check: goes there → search: looks at the search points around → back to patrol. A spotted player means a chase: it
 * shouts, runs at the player with a lead on where they are going, hits and grabs. Out of sight for
 * {@code memory.chase_seconds} the chase becomes a hunt for the last place it saw or heard them (lost target), following
 * fresh blood; after {@code memory.lose_seconds} without seeing or hearing them the target is lost and it checks the
 * hiding spots near the last place, then searches, then patrols. Seeing someone get into a hiding spot sends it to that
 * spot for sure.
 */
public final class EnemyBrain {
	/** A point of interest older than this is forgotten. */
	static final int INTEREST_TICKS = 100;
	/** Seeing a player get into a hiding spot counts if they were seen in the open this recently before. */
	static final int ENTER_MEMORY = 30;
	/** ...and no farther than this. */
	static final double ENTER_RANGE = 16.0;
	/** Standing and looking around at a search point. */
	static final int LOOK_TICKS = 40;
	/** A hiding spot: the door opens on this tick of the check... */
	static final int OPEN_TICK = 2;
	/** ...the enemy finds (or not) the player on this one... */
	static final int FIND_TICK = 14;
	/** ...and closes it and moves on at this one. */
	static final int CHECK_TICKS = 26;
	/** Closer than this to a target it sees, it steps at it directly instead of following a path. */
	static final double DIRECT_RANGE = 2.5;
	/** The lead on a running target is at most this many ticks of its motion. */
	static final int MAX_LEAD_TICKS = 20;
	/** A missed swing waits this long. */
	static final int MISS_COOLDOWN = 10;
	/** Blood farther than this from the last known place is not followed. */
	static final double BLOOD_RANGE = 10.0;
	/** Someone inside a locker or a crate is made out only when it looks straight at the louvres: ± this, degrees. */
	static final double LOUVRE_HALF_ANGLE = 25.0;

	private final Enemies enemies;
	private final EnemyEntity mob;
	private final Identifier kind;
	private final EnemyDefinition definition;
	private final EnemyNavigator nav;
	private List<BlockPos> route;
	private int routeIndex;
	private int pauseTicks;

	private EnemyState state;
	private EnemyActivity activity = EnemyActivity.NONE;
	private int stateTicks;
	private int stateStart;
	private final Map<UUID, Awareness> awareness = new HashMap<>();
	private Interest interest;
	private boolean hurry;
	private long heardSerial;

	private UUID target;
	private Vec3 lastKnown;
	private Vec3 lastVelocity = Vec3.ZERO;
	private int lastSeenTick;
	private int lastHeardTick;
	private Vec3 lastBlood;

	private Vec3 searchCenter;
	private int searchUntil;
	private BlockPos searchPoint;
	private final Set<BlockPos> visited = new HashSet<>();
	private int lookTicks;

	private List<HidingSpot> plan = List.of();
	private int planIndex;
	private HidingSpot certain;
	private int checkTicks;
	private boolean opened;
	private final List<BlockPos> checkedSpots = new ArrayList<>();

	private int attackCooldown;
	private int grabCooldown;
	private int windup;
	private boolean windupGrab;
	private int stunTicks;
	private int heldTicks;
	private int slowTicks;
	private double slowFactor = 1.0;
	private int hits;
	private int grabsMade;

	private Vec3 lookAt;
	private Vec3 direct;
	private Vec3 aim;
	private int lookPhase;

	EnemyBrain(Enemies enemies, EnemyEntity mob, Identifier kind, EnemyDefinition definition, List<BlockPos> route) {
		this.enemies = enemies;
		this.mob = mob;
		this.kind = kind;
		this.definition = definition;
		this.route = List.copyOf(route);
		this.nav = new EnemyNavigator(this);
		this.state = EnemyState.PATROL;
		this.heardSerial = enemies.host().noiseCount();
		int now = enemies.now();
		this.lastSeenTick = now - 100_000;
		this.lastHeardTick = now - 100_000;
		this.stateStart = now;
	}

	/** How aware the enemy is of one player. */
	private static final class Awareness {
		double level;
		boolean seenNow;
		int lastSeenTick = Integer.MIN_VALUE / 2;
		int lastOpenSeenTick = Integer.MIN_VALUE / 2;
		boolean wasHidden;
		Vec3 previous;
		Vec3 velocity = Vec3.ZERO;

		Awareness(Vec3 pos) {
			this.previous = pos;
		}

		void track(Vec3 pos) {
			Vec3 delta = pos.subtract(this.previous);
			this.previous = pos;

			if (delta.horizontalDistance() > 2.0) {
				// A teleport, not a run.
				this.velocity = Vec3.ZERO;
				return;
			}

			this.velocity = this.velocity.scale(0.5).add(delta.multiply(0.5, 0.0, 0.5));
		}
	}

	/** Something the enemy wants to look at: where, how sure (0–1), who made it, when. */
	private record Interest(Vec3 point, double level, UUID who, int tick) {
	}

	// --- What the round and tests may ask ---------------------------------------------------------------

	public EnemyEntity mob() {
		return this.mob;
	}

	public Identifier kind() {
		return this.kind;
	}

	public EnemyDefinition definition() {
		return this.definition;
	}

	public EnemyState state() {
		return this.state;
	}

	public EnemyActivity activity() {
		return this.activity;
	}

	/** The player it hunts (chase, lost target, a hiding spot search right after). */
	public Optional<UUID> target() {
		return Optional.ofNullable(this.target);
	}

	/** Where it last saw or heard the target. */
	public Optional<Vec3> lastKnown() {
		return Optional.ofNullable(this.lastKnown);
	}

	/** The point it is interested in (alert, check). */
	public Optional<Vec3> interest() {
		return Optional.ofNullable(this.interest).map(Interest::point);
	}

	/** How aware it is of the player, 0–1 (1: spotted). */
	public double awareness(UUID player) {
		Awareness a = this.awareness.get(player);
		return a == null ? 0.0 : a.level;
	}

	/** Whether it sees the player this tick. */
	public boolean sees(UUID player) {
		Awareness a = this.awareness.get(player);
		return a != null && a.seenNow;
	}

	/** The hiding spots it plans to check (a hiding spot search). */
	public List<HidingSpot> plan() {
		return List.copyOf(this.plan);
	}

	/** Every hiding spot it has looked into, in order. */
	public List<BlockPos> checkedSpots() {
		return List.copyOf(this.checkedSpots);
	}

	/** The spot it saw someone get into, while it goes to check it. */
	public Optional<HidingSpot> certainSpot() {
		return Optional.ofNullable(this.certain);
	}

	/** The search point it is going to. */
	public Optional<BlockPos> searchPoint() {
		return Optional.ofNullable(this.searchPoint);
	}

	/** Where its path goes from here. */
	public List<Vec3> path() {
		return this.nav.remaining().stream().map(EnemyPaths.Waypoint::pos).toList();
	}

	public List<BlockPos> route() {
		return this.route;
	}

	/** Where it is on its round, in words: the point of the route it goes to and how the walk goes (tests, messages). */
	public String walk() {
		return "point " + this.routeIndex + " " + this.nav.status() + (this.pauseTicks > 0 ? " pause" : "");
	}

	/** Gives it a new patrol route (world points; empty: stands where it is). */
	public void setRoute(List<BlockPos> points) {
		this.route = List.copyOf(points);
		this.routeIndex = 0;
		this.pauseTicks = 0;
	}

	/** Where it last ran during a chase: ahead of a running target (the lead), or the last known place. */
	public Optional<Vec3> aim() {
		return Optional.ofNullable(this.aim);
	}

	/**
	 * Checks the hiding spots around {@code center} as after losing a target there (the debug command and tests start it
	 * by hand). Does nothing when there are none within {@code memory.search_radius}.
	 */
	public void searchHidingSpotsAround(Vec3 center) {
		this.target = null;
		startHidingSearch(center, null, this.enemies.now());
	}

	/** Hits it landed. */
	public int hits() {
		return this.hits;
	}

	/** Players it grabbed. */
	public int grabsMade() {
		return this.grabsMade;
	}

	public boolean stunned() {
		return this.stunTicks > 0;
	}

	/** Held by a snare (stage 5): it sees, thinks and swings, but does not move. */
	public boolean immobilized() {
		return this.heldTicks > 0;
	}

	/** Slowed (stage 5, the smoke of «Туман»). */
	public boolean slowed() {
		return this.slowTicks > 0;
	}

	/**
	 * Stuns it for {@code ticks} (stage 5: «Искра», a shocker): it stands with its head down, does nothing and lets go of
	 * whoever it holds. A longer stun already running is kept.
	 */
	public void stun(int ticks) {
		this.stunTicks = Math.max(this.stunTicks, ticks);
		this.windup = 0;
		this.nav.stop();
	}

	/** A snare holds it for {@code ticks} (stage 5, «Капкан»). */
	public void immobilize(int ticks) {
		this.heldTicks = Math.max(this.heldTicks, ticks);
		this.nav.stop();
	}

	/** Moves at {@code factor} of its speed for {@code ticks} (stage 5, the smoke of «Туман»). */
	public void slow(double factor, int ticks) {
		this.slowFactor = Math.clamp(factor, 0.0, 1.0);
		this.slowTicks = Math.max(this.slowTicks, ticks);
	}

	/**
	 * Loses everyone (stage 5, the smoke of «Туман»): every player fades from its eyes, the target is gone, and a hunting
	 * or wary enemy searches around where it stands.
	 */
	public void blind() {
		int now = this.enemies.now();

		for (Awareness a : this.awareness.values()) {
			a.level = 0.0;
			a.seenNow = false;
		}

		this.target = null;
		this.interest = null;

		if (this.state != EnemyState.PATROL && this.state != EnemyState.IDLE && this.state != EnemyState.SEARCH) {
			startSearch(this.mob.position(), (int) Math.round(this.definition.memory().searchSeconds() * 10), now);
		}
	}

	EnemyNavigator navigator() {
		return this.nav;
	}

	Enemies enemies() {
		return this.enemies;
	}

	ServerLevel level() {
		return this.enemies.host().level();
	}

	EnemyPaths paths(boolean hunting) {
		EnemyDefinition.Behavior behavior = this.definition.behavior();
		EnemyPaths.Rules base = this.enemies.rules(hunting && behavior.breaksBoards(), hunting);
		return new EnemyPaths(level(), new EnemyPaths.Rules() {
			@Override
			public boolean opensDoors() {
				return behavior.opensDoors();
			}

			@Override
			public boolean breaksBoards() {
				return base.breaksBoards();
			}

			@Override
			public boolean forbidden(BlockPos pos) {
				return base.forbidden(pos);
			}

			@Override
			public boolean inside(BlockPos pos) {
				return base.inside(pos);
			}
		});
	}

	// --- Ticking -----------------------------------------------------------------------------------------

	void tick() {
		int now = this.enemies.now();
		this.stateTicks++;
		this.activity = EnemyActivity.NONE;

		if (this.attackCooldown > 0) {
			this.attackCooldown--;
		}

		if (this.grabCooldown > 0) {
			this.grabCooldown--;
		}

		if (this.heldTicks > 0) {
			this.heldTicks--;
		}

		if (this.slowTicks > 0 && --this.slowTicks == 0) {
			this.slowFactor = 1.0;
		}

		perceive(now);

		if (this.stunTicks > 0) {
			this.stunTicks--;
			this.activity = EnemyActivity.STUNNED;
			this.windup = 0;
			level().sendParticles(ParticleTypes.CRIT, this.mob.getX(), this.mob.getEyeY() + 0.4, this.mob.getZ(), 1, 0.2, 0.1, 0.2, 0.0);
			steer(Vec3.ZERO, now);
			return;
		}

		Optional<UUID> held = this.enemies.heldBy(this);

		if (held.isPresent()) {
			this.activity = EnemyActivity.GRAB;
			this.enemies.host().player(held.get()).ifPresent(player -> this.lookAt = player.getEyePosition());
			steer(Vec3.ZERO, now);
			return;
		}

		think(now);
		move(now);
	}

	/** A grabbed player broke free: stunned for {@code attacks.stun_seconds}. */
	void stun() {
		stun(Math.max(1, (int) Math.round(this.definition.attacks().stunSeconds() * 20)));
	}

	/** It threw the player it held: a pause before it hits again. */
	void thrown() {
		this.attackCooldown = Math.max(this.attackCooldown, (int) Math.round(this.definition.attacks().hitCooldownSeconds() * 20));
	}

	// --- Perception --------------------------------------------------------------------------------------

	private void perceive(int now) {
		Vec3 eye = this.mob.getEyePosition();
		Vec3 look = this.mob.lookDirection();
		EnemyDefinition.Senses senses = this.definition.senses();
		BalanceDefinition balance = this.enemies.host().balance();
		double cone = Math.cos(Math.toRadians(senses.fieldOfView() / 2.0));
		double wideCone = Math.cos(Math.toRadians(Math.min(180.0, senses.fieldOfView() / 2.0 + 15.0)));
		double louvreCone = Math.cos(Math.toRadians(Math.min(senses.fieldOfView() / 2.0, LOUVRE_HALF_ANGLE)));
		BlockPos opening = spotBeingChecked();
		double fullTicks = Math.max(1.0, balance.visibility().fullDetectionSeconds() * 20.0);
		double fade = 1.0 / Math.max(1.0, this.definition.suspicion().forgetSeconds() * 20.0);
		Senses roundSenses = this.enemies.host().senses();
		Set<UUID> present = new HashSet<>();

		for (ServerPlayer player : this.enemies.host().playersInPlay()) {
			UUID id = player.getUUID();
			present.add(id);
			Awareness a = this.awareness.computeIfAbsent(id, key -> new Awareness(player.position()));
			a.track(player.position());
			a.seenNow = false;
			Optional<Concealment> found = this.enemies.host().concealment(id);

			if (found.isEmpty() || !found.get().attached() || !this.enemies.host().onFeet(id) || this.enemies.grabbed(id)) {
				a.level = Math.max(0.0, a.level - fade);
				a.wasHidden = false;
				continue;
			}

			Concealment concealment = found.get();
			boolean hidden = concealment.hiding().hidden();
			double range = concealment.exposure().range(balance) * senses.sightMultiplier();
			double distance = eye.distanceTo(player.getEyePosition());
			boolean touch = !hidden && distance <= senses.touchRange();
			boolean louvres = hidden && concealment.hiding().enclosed();
			boolean inView = touch || distance <= range && inCone(eye, look, player.getBoundingBox().getCenter(), louvres ? louvreCone : cone);
			// Whoever is in the spot it is about to open is found or not by the roll of the check, not by a glimpse; nor is
			// a spot looked into a moment ago given away by one (only a noise from inside sends an enemy back).
			boolean byRoll = hidden && concealment.spot() != null
					&& (concealment.spot().equals(opening) || this.enemies.checkedRecently(concealment.spot()));
			boolean seen = inView && !byRoll && roundSenses.lineOfSight(eye, player, concealment);

			if (hidden && !a.wasHidden && now - a.lastOpenSeenTick <= ENTER_MEMORY && concealment.spot() != null && distance <= ENTER_RANGE
					&& inCone(eye, look, player.getBoundingBox().getCenter(), wideCone) && roundSenses.lineOfSight(eye, player, concealment)) {
				a.wasHidden = true;
				sawGetIn(player, concealment, now);
				continue;
			}

			a.wasHidden = hidden;

			if (seen) {
				a.seenNow = true;
				a.lastSeenTick = now;

				if (!hidden) {
					a.lastOpenSeenTick = now;
				}

				double proximity = touch ? 1.5 : Math.clamp(1.5 - distance / Math.max(range, 0.1), 0.5, 1.5);
				double boost = id.equals(this.target) ? 3.0 : this.state.alerted() ? 1.5 : 1.0;
				a.level = Math.min(1.0, a.level + proximity * boost / fullTicks);

				if (a.level < 1.0 && this.state != EnemyState.CHASE && !hidden) {
					// A glimpse draws it to look; someone made out inside a hiding spot is dealt with when it is sure.
					offerInterest(player.position(), a.level, id, now);
				}
			} else {
				a.level = Math.max(0.0, a.level - fade);
			}
		}

		this.awareness.keySet().retainAll(present);
		hear(now);
	}

	/** The hiding spot it is on its way to check or checking now, if any. */
	private BlockPos spotBeingChecked() {
		return this.state == EnemyState.HIDING_SEARCH && this.planIndex < this.plan.size() ? this.plan.get(this.planIndex).spot() : null;
	}

	/** Whether {@code point} lies within the horizontal cone {@code look} ± the angle whose cosine is {@code cosine}. */
	static boolean inCone(Vec3 eye, Vec3 look, Vec3 point, double cosine) {
		double dx = point.x - eye.x;
		double dz = point.z - eye.z;
		double length = Math.hypot(dx, dz);

		if (length < 0.6) {
			return true;
		}

		return (dx * look.x + dz * look.z) / length >= cosine;
	}

	private void hear(int now) {
		long count = this.enemies.host().noiseCount();

		if (count <= this.heardSerial) {
			return;
		}

		Vec3 ear = this.mob.getEyePosition();
		EnemyDefinition.Senses senses = this.definition.senses();

		for (Senses.Hearing hearing : this.enemies.host().senses().audibleAt(ear, this.heardSerial)) {
			Noise noise = hearing.noise();

			if (noise.kind() == NoiseKind.SHOUT) {
				this.enemies.alarm(noise.serial()).filter(alarm -> alarm.brain() != this).ifPresent(alarm -> onAlarm(alarm, now));
				continue;
			}

			if (noise.source().isEmpty()) {
				// Doors the enemies opened, the script: nothing to look into.
				continue;
			}

			UUID who = noise.source().get();
			double strength = hearing.strength() * senses.hearingMultiplier();

			if (!this.enemies.host().onFeet(who) || strength < senses.hearingThreshold()) {
				continue;
			}

			heard(noise, strength, who, now);
		}

		this.heardSerial = count;
	}

	private void heard(Noise noise, double strength, UUID who, int now) {
		Optional<Concealment> concealment = this.enemies.host().concealment(who);
		boolean fromHiding = concealment.map(c -> c.hiding().hidden() && c.spot() != null).orElse(false)
				&& noise.pos().distanceTo(Vec3.atCenterOf(concealment.get().spot())) < 2.5;

		if (who.equals(this.target) && this.state.hunting()) {
			if (fromHiding) {
				hiddenTargetGaveItselfAway(concealment.get(), now);
				return;
			}

			if (!sees(who)) {
				this.lastKnown = noise.pos();
				this.lastHeardTick = now;
			}

			return;
		}

		if (this.state == EnemyState.CHASE) {
			return;
		}

		if (fromHiding && this.definition.behavior().searchesHidingSpots()) {
			// A gasp or a knock from inside a hiding spot, however faint: it goes to look into that one.
			startHidingSearch(noise.pos(), spotOf(concealment.get()), now);
			return;
		}

		offerInterest(noise.pos(), Math.min(1.0, 0.3 + strength), who, now);
	}

	private void offerInterest(Vec3 point, double level, UUID who, int now) {
		if (this.interest == null || now - this.interest.tick() > INTEREST_TICKS || level >= this.interest.level() - 0.1) {
			this.interest = new Interest(point, level, who, now);
		}
	}

	private boolean interestAt(double threshold, int now) {
		return this.interest != null && now - this.interest.tick() <= INTEREST_TICKS && this.interest.level() >= threshold;
	}

	/** A new point of interest since this state began. */
	private boolean freshInterest(double threshold, int now) {
		return interestAt(threshold, now) && this.interest.tick() >= this.stateStart;
	}

	/** Another enemy shouted: it comes to where the target was, hurrying, half aware of them already. */
	private void onAlarm(Enemies.Alarm alarm, int now) {
		if (this.state == EnemyState.CHASE) {
			return;
		}

		Awareness a = this.awareness.get(alarm.target());

		if (a != null) {
			a.level = Math.max(a.level, 0.5);
		}

		this.interest = new Interest(alarm.position(), 1.0, alarm.target(), now);
		this.hurry = true;
		setState(EnemyState.INVESTIGATE, now);
	}

	/** It saw {@code player} get into a hiding spot: that spot is checked first and for sure. */
	private void sawGetIn(ServerPlayer player, Concealment concealment, int now) {
		concealment.setSeenEntering(true);
		Polnoch.LOGGER.debug("Enemy {} saw {} get into {} at {}", this.kind, player.getName().getString(), concealment.hiding().id(), concealment.spot());

		if (!this.definition.behavior().searchesHidingSpots()) {
			offerInterest(Vec3.atCenterOf(concealment.spot()), 1.0, player.getUUID(), now);
			return;
		}

		if (!player.getUUID().equals(this.target)) {
			this.target = player.getUUID();
		}

		this.lastKnown = Vec3.atBottomCenterOf(concealment.spot());
		this.lastSeenTick = now;
		startHidingSearch(this.lastKnown, spotOf(concealment), now);
	}

	/** The hunted player, hidden, made a noise from their spot (or was seen through its louvres). */
	private void hiddenTargetGaveItselfAway(Concealment concealment, int now) {
		this.lastKnown = Vec3.atBottomCenterOf(concealment.spot());
		this.lastHeardTick = now;

		if (this.state != EnemyState.HIDING_SEARCH || this.certain == null || !this.certain.spot().equals(concealment.spot())) {
			startHidingSearch(this.lastKnown, spotOf(concealment), now);
		}
	}

	private HidingSpot spotOf(Concealment concealment) {
		return this.enemies.spotAt(concealment.spot()).orElseGet(() -> {
			BlockPos spot = concealment.spot();
			Direction front = concealment.front() != null ? concealment.front() : Direction.NORTH;
			BlockPos stand = concealment.front() != null ? spot.relative(front) : this.mob.blockPosition();
			return new HidingSpot(concealment.hiding(), spot, stand, front);
		});
	}

	// --- Decisions ---------------------------------------------------------------------------------------

	private void setState(EnemyState next, int now) {
		if (next != this.state) {
			Polnoch.LOGGER.debug("Enemy {} #{}: {} -> {}", this.kind, this.mob.getId(), this.state, next);
		}

		if (this.state == EnemyState.HIDING_SEARCH && this.opened && this.plan.size() > this.planIndex) {
			this.enemies.host().senses().shutAfter(this.plan.get(this.planIndex).spot());
		}

		this.opened = false;
		this.state = next;
		this.stateTicks = 0;
		this.stateStart = now;
		this.windup = 0;

		if (next != EnemyState.SEARCH && next != EnemyState.HIDING_SEARCH) {
			this.enemies.releaseClaims(this);
		}

		switch (next) {
			case ALERT -> level().playSound(null, this.mob.getX(), this.mob.getY(), this.mob.getZ(), SoundEvents.WARDEN_LISTENING, SoundSource.HOSTILE, 0.7F, 1.3F);
			case LOST -> level().playSound(null, this.mob.getX(), this.mob.getY(), this.mob.getZ(), SoundEvents.WARDEN_SNIFF, SoundSource.HOSTILE, 0.8F, 1.2F);
			default -> {
			}
		}
	}

	/**
	 * A player in the open whose awareness is full and whom it sees now: the hunted one first, then the nearest. A
	 * player it sees inside a hiding spot is not chased but pulled out ({@link #spottedHidden}).
	 */
	private ServerPlayer spotted() {
		ServerPlayer best = null;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (Map.Entry<UUID, Awareness> entry : this.awareness.entrySet()) {
			Awareness a = entry.getValue();

			if (a.level < 1.0 || !a.seenNow || hidden(entry.getKey())) {
				continue;
			}

			Optional<ServerPlayer> player = this.enemies.host().player(entry.getKey());

			if (player.isEmpty()) {
				continue;
			}

			if (entry.getKey().equals(this.target)) {
				return player.get();
			}

			double distance = player.get().distanceTo(this.mob);

			if (distance < bestDistance) {
				best = player.get();
				bestDistance = distance;
			}
		}

		return best;
	}

	private boolean hidden(UUID player) {
		return this.enemies.host().concealment(player).map(concealment -> concealment.hiding().hidden()).orElse(false);
	}

	/** Someone it made out inside a hiding spot (close, through the louvres): that spot is checked for sure. */
	private boolean spottedHidden(int now) {
		if (!this.definition.behavior().searchesHidingSpots()) {
			return false;
		}

		for (Map.Entry<UUID, Awareness> entry : this.awareness.entrySet()) {
			Awareness a = entry.getValue();
			Optional<Concealment> concealment = this.enemies.host().concealment(entry.getKey());

			if (a.level >= 1.0 && a.seenNow && concealment.isPresent() && concealment.get().hiding().hidden() && concealment.get().spot() != null) {
				this.target = entry.getKey();
				hiddenTargetGaveItselfAway(concealment.get(), now);
				return true;
			}
		}

		return false;
	}

	private void think(int now) {
		ServerPlayer spotted = spotted();

		if (spotted != null && (this.state != EnemyState.CHASE || !spotted.getUUID().equals(this.target) && !sees(this.target))) {
			startChase(spotted, now);
		} else if (spotted == null && this.state != EnemyState.CHASE) {
			spottedHidden(now);
		}

		switch (this.state) {
			case IDLE, PATROL -> patrol(now);
			case ALERT -> alert(now);
			case INVESTIGATE -> investigate(now);
			case SEARCH -> search(now);
			case CHASE -> chase(now);
			case LOST -> lost(now);
			case HIDING_SEARCH -> hidingSearch(now);
		}
	}

	private void patrol(int now) {
		EnemyDefinition.Suspicion suspicion = this.definition.suspicion();

		if (interestAt(suspicion.alert(), now)) {
			if (this.interest.level() >= 0.75) {
				startInvestigate(now);
			} else {
				setState(EnemyState.ALERT, now);
			}

			return;
		}

		if (this.route.isEmpty()) {
			// A post, not a route: it stands and looks the way it faces.
			this.nav.stop();
			return;
		}

		if (this.pauseTicks > 0) {
			this.pauseTicks--;
			this.nav.stop();
			this.activity = EnemyActivity.LOOK_AROUND;

			if (this.pauseTicks == 0) {
				this.routeIndex = (this.routeIndex + 1) % this.route.size();
			}

			return;
		}

		this.routeIndex = Math.floorMod(this.routeIndex, this.route.size());
		this.nav.moveTo(Vec3.atBottomCenterOf(this.route.get(this.routeIndex)), this.definition.speeds().patrol(), 0.7, false, true);

		if (this.nav.status() == EnemyNavigator.Status.ARRIVED || this.nav.status() == EnemyNavigator.Status.FAILED) {
			this.pauseTicks = Math.max(1, (int) Math.round(this.definition.patrolPauseSeconds() * 20));
		}
	}

	private void alert(int now) {
		this.nav.stop();

		if (this.interest == null) {
			resumePatrol(now);
			return;
		}

		this.lookAt = this.interest.point().add(0, 1.2, 0);
		EnemyDefinition.Suspicion suspicion = this.definition.suspicion();

		if (this.interest.level() >= suspicion.investigate() && this.stateTicks >= 8) {
			startInvestigate(now);
		} else if (this.stateTicks >= Math.round(suspicion.alertSeconds() * 20)) {
			if (interestAt(suspicion.investigate(), now)) {
				startInvestigate(now);
			} else {
				resumePatrol(now);
			}
		}
	}

	private void startInvestigate(int now) {
		setState(EnemyState.INVESTIGATE, now);
	}

	private void investigate(int now) {
		if (this.interest == null) {
			startSearch(this.mob.position(), now);
			return;
		}

		double speed = this.hurry ? this.definition.speeds().chase() : this.definition.speeds().search();
		this.nav.moveTo(this.interest.point(), speed, 1.2, this.hurry, true);

		if (this.stateTicks < 6) {
			this.lookAt = this.interest.point().add(0, 1.2, 0);
		}

		EnemyNavigator.Status status = this.nav.status();

		if (this.stateTicks > 2 && (status == EnemyNavigator.Status.ARRIVED || status == EnemyNavigator.Status.FAILED) || this.stateTicks > 600) {
			startSearch(this.interest.point(), now);
		}
	}

	private void startSearch(Vec3 center, int now) {
		startSearch(center, (int) Math.round(this.definition.memory().searchSeconds() * 20), now);
	}

	private void startSearch(Vec3 center, int ticks, int now) {
		setState(EnemyState.SEARCH, now);
		this.searchCenter = center;
		this.searchUntil = now + ticks;
		this.searchPoint = null;
		this.visited.clear();
		this.lookTicks = LOOK_TICKS;
		this.interest = null;
		this.hurry = false;
	}

	private void search(int now) {
		if (freshInterest(this.definition.suspicion().investigate(), now)) {
			startInvestigate(now);
			return;
		}

		if (now >= this.searchUntil) {
			resumePatrol(now);
			return;
		}

		if (this.lookTicks > 0) {
			this.lookTicks--;
			this.nav.stop();
			this.activity = EnemyActivity.LOOK_AROUND;
			return;
		}

		if (this.searchPoint == null) {
			this.searchPoint = this.enemies.claimPoint(this, this.searchCenter, this.definition.memory().searchRadius(), this.visited).orElse(null);

			if (this.searchPoint == null) {
				this.searchPoint = randomPointNear(this.searchCenter);
			}

			if (this.searchPoint == null) {
				this.lookTicks = LOOK_TICKS;
				return;
			}
		}

		this.nav.moveTo(Vec3.atBottomCenterOf(this.searchPoint), this.definition.speeds().search(), 0.8, false, true);
		EnemyNavigator.Status status = this.nav.status();

		if (status == EnemyNavigator.Status.ARRIVED || status == EnemyNavigator.Status.FAILED) {
			this.visited.add(this.searchPoint);
			this.searchPoint = null;
			this.lookTicks = status == EnemyNavigator.Status.ARRIVED ? LOOK_TICKS : 1;
		}
	}

	/** A random standable block near {@code center}, from the round's seed. */
	private BlockPos randomPointNear(Vec3 center) {
		EnemyPaths paths = paths(false);
		double radius = Math.min(6.0, this.definition.memory().searchRadius());

		for (int attempt = 0; attempt < 6; attempt++) {
			double angle = this.enemies.random().nextDouble() * Math.PI * 2;
			double distance = 2.0 + this.enemies.random().nextDouble() * (radius - 2.0);
			BlockPos candidate = BlockPos.containing(center.x + Math.cos(angle) * distance, center.y + 0.1, center.z + Math.sin(angle) * distance);
			BlockPos standable = paths.nearestStandable(candidate, 1);

			if (standable != null && !this.visited.contains(standable)) {
				return standable;
			}
		}

		return null;
	}

	private void startChase(ServerPlayer player, int now) {
		boolean again = player.getUUID().equals(this.target) && this.state.hunting();

		if (!again) {
			this.enemies.detected(this, player);

			if (this.definition.behavior().shouts()) {
				this.enemies.alarm(this, player);
			}
		}

		this.target = player.getUUID();
		this.lastKnown = player.position();
		this.lastSeenTick = now;
		this.lastHeardTick = now;
		this.lastBlood = null;
		this.interest = null;
		this.hurry = false;
		this.certain = null;
		this.plan = List.of();
		setState(EnemyState.CHASE, now);
		this.mob.setAggressive(true);
		level().sendParticles(ParticleTypes.ANGRY_VILLAGER, this.mob.getX(), this.mob.getEyeY() + 0.5, this.mob.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
	}

	private void chase(int now) {
		Optional<ServerPlayer> found = this.target == null ? Optional.empty() : this.enemies.host().player(this.target);

		if (found.isEmpty() || found.get().level() != level() || !this.enemies.host().onFeet(this.target)) {
			// Down, out, gone: it looks around where it last had them.
			this.target = null;
			this.mob.setAggressive(false);
			startSearch(this.lastKnown != null ? this.lastKnown : this.mob.position(), (int) Math.round(this.definition.memory().searchSeconds() * 10), now);
			return;
		}

		ServerPlayer player = found.get();
		Awareness a = this.awareness.get(this.target);
		boolean seen = a != null && a.seenNow;
		Concealment concealment = this.enemies.host().concealment(this.target).orElse(null);

		if (concealment != null && concealment.hiding().hidden() && concealment.spot() != null && seen) {
			// It sees them in their hiding spot (through the louvres, close): it goes to pull them out.
			hiddenTargetGaveItselfAway(concealment, now);
			return;
		}

		if (seen) {
			this.lastKnown = player.position();
			this.lastVelocity = a.velocity;
			this.lastSeenTick = now;
		} else if (now - Math.max(this.lastSeenTick, this.lastHeardTick) > Math.round(this.definition.memory().chaseSeconds() * 20)) {
			// Where they were going: a little past the last place.
			Vec3 ahead = this.lastVelocity.scale(Math.min(MAX_LEAD_TICKS, 40));
			this.lastKnown = this.lastKnown.add(clampLength(ahead, 3.0));
			setState(EnemyState.LOST, now);
			return;
		}

		EnemyDefinition.Attacks attacks = this.definition.attacks();
		double gap = gap(player);

		if (this.windup > 0) {
			this.windup--;
			this.activity = EnemyActivity.WINDUP;
			this.lookAt = player.getEyePosition();

			if (this.windup == 0) {
				land(player, seen, attacks, now);
			}
		} else if (seen && this.attackCooldown == 0 && gap <= attacks.reach() && !this.enemies.grabbed(this.target)
				&& this.enemies.mayAttack(this, this.target)) {
			this.windup = Math.max(1, (int) Math.round(attacks.windupSeconds() * 20));
			this.windupGrab = this.definition.behavior().grabs() && this.grabCooldown == 0 && this.enemies.mayGrab(this.target);
			this.enemies.swingStarted(this, this.target, this.windup);
			this.mob.swingForAttack(InteractionHand.MAIN_HAND);
			level().playSound(null, this.mob.getX(), this.mob.getY(), this.mob.getZ(), SoundEvents.CREAKING_ATTACK, SoundSource.HOSTILE, 1.0F, 0.8F);
			this.activity = EnemyActivity.WINDUP;
		}

		if (seen) {
			this.lookAt = player.getEyePosition();
		}

		double speed = this.definition.speeds().chase();

		if (seen && this.mob.position().distanceTo(player.position()) <= DIRECT_RANGE) {
			this.direct = player.position();
			this.aim = this.direct;
		} else {
			this.aim = seen ? lead(player, a) : this.lastKnown;
			this.nav.moveTo(this.aim, speed, 0.6, true, true);
		}
	}

	/** Where a running target will be when the enemy gets there. */
	private Vec3 lead(ServerPlayer player, Awareness a) {
		double distance = this.mob.position().distanceTo(player.position());
		double ticks = Math.min(MAX_LEAD_TICKS, distance / Math.max(0.01, this.definition.speeds().chase() / 20.0));
		return player.position().add(clampLength(a.velocity.multiply(1, 0, 1).scale(ticks), 4.0));
	}

	private static Vec3 clampLength(Vec3 vector, double max) {
		double length = vector.length();
		return length > max ? vector.scale(max / length) : vector;
	}

	/** Distance from the enemy to the player's body (not to their feet). */
	private double gap(ServerPlayer player) {
		Vec3 centre = this.mob.position().add(0, this.mob.getBbHeight() / 2, 0);
		Vec3 nearest = new Vec3(Math.clamp(centre.x, player.getBoundingBox().minX, player.getBoundingBox().maxX),
				Math.clamp(centre.y, player.getBoundingBox().minY, player.getBoundingBox().maxY),
				Math.clamp(centre.z, player.getBoundingBox().minZ, player.getBoundingBox().maxZ));
		return Math.max(0.0, centre.distanceTo(nearest) - this.mob.getBbWidth() / 2);
	}

	/** The swing lands, if the target is still in reach: a grab (when it is ready) or a hit. */
	private void land(ServerPlayer player, boolean seen, EnemyDefinition.Attacks attacks, int now) {
		if (!seen || gap(player) > attacks.reach() + 0.6 || this.enemies.grabbed(player.getUUID()) || !this.enemies.mayAttack(this, player.getUUID())) {
			this.attackCooldown = MISS_COOLDOWN;
			return;
		}

		if (this.windupGrab && this.enemies.grab(this, player)) {
			this.grabCooldown = Math.max(1, (int) Math.round(attacks.grabCooldownSeconds() * 20));
			this.grabsMade++;
			return;
		}

		this.hits++;
		this.attackCooldown = Math.max(1, (int) Math.round(attacks.hitCooldownSeconds() * 20));
		level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.HOSTILE, 1.0F, 0.7F);
		this.enemies.hitLanded(this, player.getUUID());
		this.enemies.host().hurt(player, attacks.hitDamagePercent());
	}

	private void lost(int now) {
		int since = now - Math.max(this.lastSeenTick, this.lastHeardTick);

		if (since >= Math.round(this.definition.memory().loseSeconds() * 20)) {
			loseTarget(now);
			return;
		}

		followBlood(now);
		this.nav.moveTo(this.lastKnown, this.definition.speeds().search(), 0.8, true, true);

		if (this.nav.status() == EnemyNavigator.Status.ARRIVED || this.nav.status() == EnemyNavigator.Status.FAILED) {
			this.activity = EnemyActivity.LOOK_AROUND;
		}
	}

	/** Fresh blood of the target near where it lost them leads it on (and keeps the hunt going). */
	private void followBlood(int now) {
		if (!this.definition.behavior().followsBlood() || this.target == null) {
			return;
		}

		Optional<Body> body = this.enemies.host().body(this.target);

		if (body.isEmpty()) {
			return;
		}

		List<Vec3> trail = body.get().trail();

		if (trail.isEmpty()) {
			return;
		}

		Vec3 newest = trail.getLast();

		if (!newest.equals(this.lastBlood) && newest.distanceTo(this.lastKnown) <= BLOOD_RANGE) {
			this.lastBlood = newest;
			this.lastKnown = newest;
			this.lastHeardTick = now;
		}
	}

	/** Out of sight and unheard for {@code memory.lose_seconds}: the target is lost. */
	private void loseTarget(int now) {
		Vec3 where = this.lastKnown != null ? this.lastKnown : this.mob.position();
		Polnoch.LOGGER.debug("Enemy {} #{} lost its target", this.kind, this.mob.getId());
		this.target = null;
		this.mob.setAggressive(false);

		if (this.definition.behavior().searchesHidingSpots() && this.definition.memory().hidingSpots() > 0) {
			startHidingSearch(where, null, now);

			if (this.state == EnemyState.HIDING_SEARCH) {
				return;
			}
		}

		startSearch(where, now);
	}

	private void startHidingSearch(Vec3 center, HidingSpot sure, int now) {
		List<HidingSpot> spots = this.enemies.plan(this, center, this.definition.memory().searchRadius(), sure, this.definition.memory().hidingSpots());

		if (spots.isEmpty()) {
			return;
		}

		setState(EnemyState.HIDING_SEARCH, now);
		this.plan = spots;
		this.planIndex = 0;
		this.certain = sure;
		this.checkTicks = 0;
		this.searchCenter = center;
		this.interest = null;
	}

	private void hidingSearch(int now) {
		if (this.checkTicks == 0 && (this.certain == null || this.planIndex > 0) && freshInterest(this.definition.suspicion().investigate(), now)) {
			// A noise elsewhere draws it away (a bottle) — but a spot it saw someone get into it checks first.
			startInvestigate(now);
			return;
		}

		if (this.planIndex >= this.plan.size()) {
			this.target = null;
			this.certain = null;
			startSearch(this.searchCenter, (int) Math.round(this.definition.memory().searchSeconds() * 10), now);
			return;
		}

		HidingSpot spot = this.plan.get(this.planIndex);

		if (this.checkTicks == 0) {
			this.nav.moveTo(spot.standPos(), this.definition.speeds().search(), 0.45, true, true);
			EnemyNavigator.Status status = this.nav.status();

			if (status == EnemyNavigator.Status.ARRIVED && this.stateTicks > 1) {
				this.checkTicks = 1;
				this.nav.stop();
			} else if (status == EnemyNavigator.Status.FAILED) {
				this.planIndex++;
			}

			return;
		}

		this.activity = EnemyActivity.CHECK_SPOT;
		this.lookAt = spot.lookAt();
		this.checkTicks++;
		Senses senses = this.enemies.host().senses();

		if (this.checkTicks == OPEN_TICK && spot.kind().enclosed()) {
			senses.openFor(spot.spot());
			this.opened = true;
		}

		if (this.checkTicks == FIND_TICK) {
			Optional<ServerPlayer> inside = this.enemies.occupant(spot);
			boolean sure = this.certain != null && this.certain.spot().equals(spot.spot());

			if (inside.isPresent() && this.enemies.roll() < senses.findChance(inside.get(), sure)) {
				found(inside.get(), spot, now);
				return;
			}
		}

		if (this.checkTicks >= CHECK_TICKS) {
			if (this.opened) {
				senses.shutAfter(spot.spot());
				this.opened = false;
			}

			this.enemies.markChecked(spot);
			this.checkedSpots.add(spot.spot());
			this.planIndex++;
			this.checkTicks = 0;
		}
	}

	/** It found someone in a hiding spot: pulls them out and holds them. */
	private void found(ServerPlayer player, HidingSpot spot, int now) {
		Senses senses = this.enemies.host().senses();
		this.opened = false;
		this.enemies.markChecked(spot);
		this.checkedSpots.add(spot.spot());

		if (spot.kind().enclosed()) {
			senses.pullOut(player);
		} else {
			this.enemies.host().concealment(player.getUUID()).ifPresent(concealment -> concealment.setSeenEntering(false));
		}

		Polnoch.LOGGER.info("Enemy {} found {} in a {}", this.kind, player.getName().getString(), spot.kind().id());
		this.plan = List.of();
		startChase(player, now);

		if (this.definition.behavior().grabs() && this.enemies.grab(this, player)) {
			this.grabsMade++;
			this.grabCooldown = Math.max(1, (int) Math.round(this.definition.attacks().grabCooldownSeconds() * 20));
		}
	}

	/** Back to the route, at its point nearest to where it stands. */
	private void resumePatrol(int now) {
		this.target = null;
		this.interest = null;
		this.hurry = false;
		this.certain = null;
		this.plan = List.of();
		this.mob.setAggressive(false);
		this.pauseTicks = 0;
		this.nav.stop();

		if (!this.route.isEmpty()) {
			int nearest = 0;
			double best = Double.POSITIVE_INFINITY;

			for (int i = 0; i < this.route.size(); i++) {
				double distance = Vec3.atBottomCenterOf(this.route.get(i)).distanceTo(this.mob.position());

				if (distance < best) {
					best = distance;
					nearest = i;
				}
			}

			this.routeIndex = nearest;
		}

		setState(EnemyState.PATROL, now);
	}

	// --- Moving and looking ------------------------------------------------------------------------------

	private void move(int now) {
		Vec3 velocity;

		if (this.direct != null) {
			Vec3 to = this.direct.subtract(this.mob.position());
			double distance = Math.hypot(to.x, to.z);
			double step = Math.min(this.definition.speeds().chase() / 20.0, Math.max(0.0, distance - 0.9));
			velocity = distance < 1e-6 || step <= 0 ? Vec3.ZERO : new Vec3(to.x / distance * step, 0.0, to.z / distance * step);
			this.direct = null;
		} else {
			this.nav.tick();
			velocity = this.nav.velocity();

			if (this.nav.door() != null) {
				this.activity = this.nav.breakingDoor() ? EnemyActivity.BREAK_DOOR : EnemyActivity.OPEN_DOOR;
				this.lookAt = Vec3.atCenterOf(this.nav.door().above());
			}
		}

		if (this.heldTicks > 0) {
			velocity = Vec3.ZERO;
			this.activity = EnemyActivity.TRAPPED;
		} else if (this.slowTicks > 0) {
			velocity = velocity.scale(this.slowFactor);
		}

		steer(velocity, now);
	}

	/** Gives the body its orders for this tick: the velocity, and where body and head turn. */
	private void steer(Vec3 velocity, int now) {
		Vec3 eye = this.mob.getEyePosition();
		float bodyYaw = this.mob.getYRot();
		boolean moving = velocity.horizontalDistanceSqr() > 1e-6;

		if (moving) {
			bodyYaw = (float) Math.toDegrees(Math.atan2(-velocity.x, velocity.z));
		}

		float headYaw = bodyYaw;
		float pitch = 0.0F;

		if (this.lookAt != null) {
			headYaw = yawTo(eye, this.lookAt);
			pitch = pitchTo(eye, this.lookAt);

			if (!moving) {
				bodyYaw = headYaw;
			}
		} else if (this.activity == EnemyActivity.LOOK_AROUND) {
			this.lookPhase++;
			headYaw = bodyYaw + (float) (Math.sin(this.lookPhase * 0.09) * 70.0);
		}

		if (this.activity == EnemyActivity.STUNNED) {
			pitch = 35.0F;
		}

		this.mob.steer(velocity, bodyYaw, headYaw, pitch, level().getGameTime() + 2);
		this.lookAt = null;
	}

	/** The yaw (Minecraft's: 0 south, 90 west) that looks from {@code from} to {@code to}. */
	public static float yawTo(Vec3 from, Vec3 to) {
		return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
	}

	static float pitchTo(Vec3 from, Vec3 to) {
		double horizontal = Math.hypot(to.x - from.x, to.z - from.z);
		return (float) -Math.toDegrees(Math.atan2(to.y - from.y, Math.max(horizontal, 1e-3)));
	}

	// --- Debug overlay -----------------------------------------------------------------------------------

	EnemyDebugPayload.EnemyLine debugLine(int maxPoints) {
		double highest = 0.0;

		for (Awareness a : this.awareness.values()) {
			highest = Math.max(highest, a.level);
		}

		String targetName = this.target == null ? "" : this.enemies.host().player(this.target).map(player -> player.getName().getString()).orElse("?");
		List<Vec3> points = new ArrayList<>();

		for (Vec3 point : path()) {
			if (points.size() >= maxPoints) {
				break;
			}

			points.add(point);
		}

		Vec3 known = this.state.hunting() && this.lastKnown != null ? this.lastKnown : this.interest != null ? this.interest.point() : null;
		return new EnemyDebugPayload.EnemyLine(this.mob.getId(), this.definition.name(), this.state.ordinal(), this.activity.ordinal(),
				(int) Math.round(highest * 100), targetName, this.mob.getYHeadRot(), (float) this.definition.senses().fieldOfView(),
				(float) (this.enemies.host().balance().visibility().rangeFullLight() * this.definition.senses().sightMultiplier()), List.copyOf(points),
				Optional.ofNullable(known));
	}
}
