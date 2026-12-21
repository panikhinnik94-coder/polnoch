package dev.polnoch.enemy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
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
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.enemy.model.EntityModels;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Senses;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The mind of one enemy (docs/architecture/enemies.md). Every tick it perceives, then runs its behavior tree
 * ({@link BehaviorTree}, the enemy file's {@code tree}): the leaves of the tree decide and move the body. The brain is the
 * enemy's senses and memory — what it saw and heard, whom it hunts, where it searches — and the changes of state the
 * leaves ask for.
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
 * spot for sure. Each state is done by a leaf of the tree; a state the tree has no leaf for is skipped
 * ({@link BehaviorTree}).
 */
public final class EnemyBrain {
	/** A point of interest older than this is forgotten. */
	static final int INTEREST_TICKS = 100;
	/** Seeing a player get into a hiding spot counts if they were seen in the open this recently before. */
	static final int ENTER_MEMORY = 30;
	/**
	 * v0.6.2 (Issue #22: «маркер погони … горит, даже когда ты в укрытии и тебя не видно»): this long after its last sight
	 * of a player it still counts as seeing them — a corner, a doorframe or a lamp post breaks the sight for a moment, not
	 * the chase — ticks.
	 */
	public static final int SIGHT_HOLD = 10;
	/** ...and no farther than this. */
	static final double ENTER_RANGE = 16.0;
	/** Someone inside a locker or a crate is made out only when it looks straight at the louvres: ± this, degrees. */
	static final double LOUVRE_HALF_ANGLE = 25.0;
	/** Stage 7, «Шептун»: it whispers this often when a player is within {@link #WHISPER_RANGE}. */
	static final int WHISPER_EVERY = 140;
	/** Stage 16: the Stoker's poker leaves embers this often, in blocks walked. */
	static final double EMBER_STEP = 1.6;
	static final double WHISPER_RANGE = 10.0;
	/** Stage 17, «Библиотекарша»: she hushes whoever is within {@link #HUSH_RANGE} this often. */
	static final int HUSH_EVERY = 110;
	static final double HUSH_RANGE = 12.0;
	/** Stage 17: the share of her patrol speed she wanders at in silence, and how much of it the full scale adds. */
	static final double SILENT_PACE = 0.6;
	static final double LOUD_PACE = 0.9;

	final Enemies enemies;
	final EnemyEntity mob;
	final Identifier kind;
	final EnemyDefinition definition;
	final EnemyNavigator nav;
	List<BlockPos> route;
	int routeIndex;
	int pauseTicks;

	EnemyState state;
	EnemyActivity activity = EnemyActivity.NONE;
	int stateTicks;
	int stateStart;
	final Map<UUID, Awareness> awareness = new HashMap<>();
	/** v0.6.3: the players in play this tick ({@link #perceive}). */
	private final Set<UUID> present = new HashSet<>();
	Interest interest;
	boolean hurry;
	long heardSerial;

	UUID target;
	Vec3 lastKnown;
	Vec3 lastVelocity = Vec3.ZERO;
	int lastSeenTick;
	int lastHeardTick;
	Vec3 lastBlood;

	Vec3 searchCenter;
	int searchUntil;
	BlockPos searchPoint;
	final Set<BlockPos> visited = new HashSet<>();
	int lookTicks;

	List<HidingSpot> plan = List.of();
	int planIndex;
	HidingSpot certain;
	int checkTicks;
	boolean opened;
	final List<BlockPos> checkedSpots = new ArrayList<>();

	int attackCooldown;
	int grabCooldown;
	int windup;
	boolean windupGrab;
	int stunTicks;
	int heldTicks;
	int slowTicks;
	double slowFactor = 1.0;
	int hits;
	int grabsMade;

	Vec3 lookAt;
	Vec3 direct;
	Vec3 aim;
	int lookPhase;

	/** Stage 15: the lamp it pushes before it (its file's {@code lamp}), or null. */
	final EnemyLamp lamp;
	/** The hiding spot its lamp shone into: whoever is there it finds for sure. */
	BlockPos revealed;
	/** Stage 15, «гасит свет»: the breaker it goes to, where it stands to pull it, when it last pulled one. */
	Enemies.Breaker breaker;
	BlockPos breakerStand;
	int lastBreaker;
	int switchTicks;
	/** Stage 16, «Кочегар»: the steam valve it goes to open (it stands at {@link #breakerStand} and turns it like a breaker). */
	Enemies.Valve valve;
	/** Stage 16: where its poker last left embers. */
	private Vec3 lastEmbers;
	/** Stage 17, «Библиотекарша»: when she last left a book on the floor. */
	int lastScatter;

	/** The tree of the last tick (a reload may change it) and its leaf that ran. */
	private BehaviorTree tree;
	private BehaviorNode.Type node;

	/** Stage 7: when it appeared (decorators count from it) and what the decorators of its tree remember. */
	final int spawnTick;
	private final Map<BehaviorNode, int[]> nodeMemory = new IdentityHashMap<>();
	/** Stage 7, «Слухач»: its hearing while it listens, and when it stops listening. */
	double listenBoost = 1.0;
	int listenUntil;
	/** Stage 7, «Ползун»: where it runs from the light and until when; a straight move this tick (a drop). */
	Vec3 fleeTo;
	int fleeUntil;
	Vec3 direct3d;
	/** Stage 7, «Шептун»: it took what it wanted and runs; where to and until when. */
	boolean stealRunning;
	Vec3 stealTo;
	int stealUntil;
	private int whisperAt;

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
		this.lastBreaker = now;
		this.lastScatter = now;
		this.spawnTick = now;
		this.whisperAt = now + WHISPER_EVERY;
		this.tree = lookUpTree();
		this.lamp = definition.lamp().map(lamp -> new EnemyLamp(enemies, lamp)).orElse(null);
	}

	/** How aware the enemy is of one player. */
	static final class Awareness {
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
	record Interest(Vec3 point, double level, UUID who, int tick) {
	}

	// --- What the round and tests may ask ---------------------------------------------------------------

	public EnemyEntity mob() {
		return this.mob;
	}

	/** Stage 8: ticks from the start of its «throw» to the fling (the {@code strike} of the clip), to send the gesture ahead. */
	int throwLead() {
		return EntityModels.get().strikeTicks(PolnochEntities.bodyOf(this.mob.getType()), EnemyGesture.THROW.clip());
	}

	/** Stage 8: ticks from the start of its «smash» to the blow, to send the gesture ahead. */
	int smashLead() {
		return EntityModels.get().strikeTicks(PolnochEntities.bodyOf(this.mob.getType()), EnemyGesture.SMASH.clip());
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

	/** The behavior tree it runs (the one of its file, or the fallback when that is not loaded). */
	public BehaviorTree tree() {
		return this.tree;
	}

	/** The leaf of its tree that ran this tick (the debug overlay shows it); empty when none did. */
	public Optional<BehaviorNode.Type> activeNode() {
		return Optional.ofNullable(this.node);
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

	/** Who made what it is interested in (stage 10: the round tells that player an enemy has heard them). */
	public Optional<UUID> interestOf() {
		return Optional.ofNullable(this.interest).map(Interest::who);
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

	/**
	 * v0.6.2 (Issue #22): whether it knows where the player is right now, not only where they were: it sees them (or saw
	 * them under {@value #SIGHT_HOLD} ticks ago), holds them, drops on them from the ceiling, or goes to the very hiding
	 * spot it saw them get into (or heard them give away) and they are still in it. A chase it keeps up after losing sight
	 * of them — to where they were, then through the hiding spots around — is not knowing: the «eyes» and the closing
	 * picture of the hunted say so.
	 */
	public boolean knowsWhere(UUID player) {
		Awareness a = this.awareness.get(player);

		if (a != null && (a.seenNow || this.enemies.now() - a.lastSeenTick <= SIGHT_HOLD)) {
			return true;
		}

		if (this.enemies.holder(player).filter(holder -> holder == this).isPresent()) {
			return true;
		}

		if (!player.equals(this.target)) {
			return false;
		}

		return this.state == EnemyState.AMBUSH
				|| this.certain != null && this.enemies.host().senses().occupant(this.certain.spot()).filter(player::equals).isPresent();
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

	/**
	 * Stage 15, «обход палат»: checks these beds one by one (in this order), looking under each — whoever lies there is
	 * found. Ignored by an enemy whose tree has no {@code ward_round}, or that is hunting.
	 */
	public boolean orderRound(List<HidingSpot> beds) {
		int now = this.enemies.now();

		if (beds.isEmpty() || !serves(EnemyState.ROUND) || this.state.hunting()) {
			return false;
		}

		setState(EnemyState.ROUND, now);
		this.plan = List.copyOf(beds);
		this.planIndex = 0;
		this.checkTicks = 0;
		this.certain = null;
		this.interest = null;
		return true;
	}

	/** Stage 15, the chase of a scene: it is put at {@code at} and runs at {@code player} as if it had just spotted them. */
	public void hunt(ServerPlayer player, Vec3 at) {
		int now = this.enemies.now();
		teleport(at, yawTo(at, player.position()));
		Awareness a = this.awareness.computeIfAbsent(player.getUUID(), key -> new Awareness(player.position()));
		a.level = 1.0;
		this.stunTicks = 0;
		// Already its target and on the hunt: the scene is no detection of the rating, nor an alarm.
		this.target = player.getUUID();
		setState(EnemyState.CHASE, now);
		startChase(player, now);
	}

	/** Puts it somewhere at once, looking along {@code yaw}: whatever it was walking to is forgotten. */
	public void teleport(Vec3 at, float yaw) {
		this.nav.stop();
		this.mob.snapTo(at.x, at.y, at.z, yaw, 0.0F);
		this.mob.face(yaw);
	}

	/** Whether its lamp shone into this hiding spot (stage 15): whoever is there is found for sure. */
	public boolean revealedSpot(BlockPos spot) {
		return this.revealed != null && this.revealed.equals(spot);
	}

	/** The lamp of a host (stage 15): where it is and where it shines; empty without one. */
	public Optional<Vec3> lampPos() {
		return this.lamp == null ? Optional.empty() : Optional.of(this.lamp.pos());
	}

	/** The enemy leaves the round: its lamp goes out. */
	void dispose() {
		if (this.lamp != null) {
			this.lamp.remove();
		}
	}

	/** Hits it landed. */
	public int hits() {
		return this.hits;
	}

	/** Stage 7, «Слухач»: how much sharper its hearing is now (1 unless it listens). */
	public double listenBoost() {
		return this.listenBoost;
	}

	/** Stage 7, «Ползун»: where it runs from the light. */
	public Optional<Vec3> fleeTo() {
		return Optional.ofNullable(this.fleeTo);
	}

	/** Stage 7: crawls over walls and ceilings by its own ways («Ползун»). */
	public boolean climbs() {
		return this.definition.behavior().climbs();
	}

	/** What a decorator of its tree remembers (stage 7): at first the tick it appeared, the minimum, 0. */
	int[] nodeMemory(BehaviorNode node) {
		return this.nodeMemory.computeIfAbsent(node, key -> new int[] {this.spawnTick, Integer.MIN_VALUE, 0});
	}

	/** The light where its eyes are (stage 7: the condition {@code lit}; «Ползун» fears it). */
	int light() {
		return this.enemies.host().light().at(BlockPos.containing(this.mob.getEyePosition()));
	}

	/** The player it hunts is wounded or worse (stage 7: the condition {@code target_wounded}). */
	boolean targetWounded() {
		return this.target != null && this.enemies.host().body(this.target).map(body -> body.stage() != dev.polnoch.body.HealthStage.INTACT).orElse(false);
	}

	/** A player on their feet within {@code range} blocks (stage 7: the condition {@code player_near}). */
	boolean playerNear(double range) {
		for (ServerPlayer player : this.enemies.host().playersInPlay()) {
			if (this.enemies.host().exposed(player.getUUID()) && player.position().distanceTo(this.mob.position()) <= range) {
				return true;
			}
		}

		return false;
	}

	/** Players it grabbed. */
	public int grabsMade() {
		return this.grabsMade;
	}

	public boolean stunned() {
		return this.stunTicks > 0;
	}

	/**
	 * v0.6.5: whether it runs on without looking where it puts its feet — chasing, rushing to a noise, fleeing, searching
	 * hiding spots: it runs over snares, into the jaws of a bear trap and through the wire of a firecracker.
	 */
	public boolean rushing() {
		return this.nav.rushing();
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
		double factor = this.definition.attacks().stunSlowFactor();

		if (factor > 0.0) {
			// Stage 7, «Громила»: a stun only slows it — it lets go of whoever it holds and lumbers on.
			this.enemies.letGo(this);
			this.windup = 0;
			slow(factor, ticks);
			return;
		}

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

	public EnemyPaths paths(boolean hunting) {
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

			@Override
			public RoomGraph.Placed rooms() {
				return base.rooms();
			}

			@Override
			public boolean wide() {
				return behavior.wide();
			}
		});
	}

	// --- What the tree gives it ---------------------------------------------------------------------------

	/** The tree the enemy's file names, as loaded now; the fallback when it is not loaded. */
	private BehaviorTree lookUpTree() {
		return ContentManager.BEHAVIOR_TREE.get(this.definition.tree()).orElse(BehaviorTree.FALLBACK);
	}

	/** Whether a leaf of its tree does the state. */
	boolean serves(EnemyState next) {
		return this.tree.serves(next);
	}

	/** Checks hiding spots at all: its file lets it, and its tree has the leaf. */
	boolean searchesHidingSpots() {
		return this.definition.behavior().searchesHidingSpots() && this.tree.has(BehaviorNode.Type.HIDING_SEARCH);
	}

	/** Grabs at all: its file lets it, and its tree has the leaf that holds a grabbed player. */
	boolean grabs() {
		return this.definition.behavior().grabs() && this.tree.has(BehaviorNode.Type.GRAB);
	}

	/** A leaf ran this tick. */
	void ran(BehaviorNode.Type type) {
		this.node = type;
	}

	// --- Ticking -----------------------------------------------------------------------------------------

	void tick() {
		int now = this.enemies.now();
		this.stateTicks++;
		this.activity = EnemyActivity.NONE;
		this.node = null;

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

		BehaviorTree current = lookUpTree();

		if (current != this.tree) {
			// The tree was reloaded: a state the new tree has no leaf for ends here.
			this.tree = current;

			if (!serves(this.state)) {
				resumePatrol(now);
			}
		}

		if (this.lamp != null) {
			this.lamp.update(this.mob);
		}

		perceive(now);

		if (this.tree.root().tick(this, now) == BehaviorNode.Status.FAILURE) {
			// Nothing of the tree ran: the enemy stands.
			steer(Vec3.ZERO, now);
		}

		if (this.definition.steal().isPresent() && now >= this.whisperAt) {
			whisper(now);
		}

		if (this.definition.behavior().hearsSilence() && now >= this.whisperAt) {
			hush(now);
		}

		if (this.definition.behavior().embers()) {
			trail();
		}

		// Stage 8: what it did this tick, for the animations of every client.
		this.mob.syncAnimation(this.state, this.activity);
	}

	/**
	 * Stage 16, «раскалённая кочерга оставляет горящие следы»: every {@value #EMBER_STEP} blocks it walks its poker drags on
	 * the floor and leaves embers where it was.
	 */
	private void trail() {
		Vec3 now = this.mob.position();

		if (this.lastEmbers == null) {
			this.lastEmbers = now;
			return;
		}

		if (now.distanceToSqr(this.lastEmbers) >= EMBER_STEP * EMBER_STEP && this.mob.onGround()) {
			this.enemies.host().embers(BlockPos.containing(this.lastEmbers.x, this.lastEmbers.y + 0.1, this.lastEmbers.z));
			this.lastEmbers = now;
		}
	}

	/** Stage 7, «Шептун» «шепчет»: now and then, when a player is near, a whisper out of the dark. */
	private void whisper(int now) {
		this.whisperAt = now + WHISPER_EVERY + this.enemies.random().nextInt(WHISPER_EVERY / 2);

		if (playerNear(WHISPER_RANGE)) {
			this.enemies.host().bark(this, "whisper");
		}
	}

	/** Stage 17, «рядом слышно шиканье»: a player near her is hushed — a finger to her lips, whether she knows of them or not. */
	private void hush(int now) {
		this.whisperAt = now + HUSH_EVERY + this.enemies.random().nextInt(HUSH_EVERY / 2);

		if (this.state != EnemyState.SCATTER && !this.state.hunting() && playerNear(HUSH_RANGE)) {
			this.enemies.host().bark(this, "hush");
			this.mob.gesture(EnemyGesture.HUSH, 0);
		}
	}

	/**
	 * Stage 17, «если все замерли — бродит медленно»: the share of its patrol speed it goes its round at — one that hears the
	 * silence by the scale of the round, everybody else at all of it.
	 */
	double pace() {
		return this.definition.behavior().hearsSilence() ? SILENT_PACE + LOUD_PACE * this.enemies.host().silence() : 1.0;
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
		// v0.6.3: one set for every tick, emptied (a new one a tick and an enemy was most of what perceiving allocated).
		Set<UUID> present = this.present;
		present.clear();

		for (ServerPlayer player : this.enemies.host().playersInPlay()) {
			UUID id = player.getUUID();
			present.add(id);
			Awareness a = this.awareness.computeIfAbsent(id, key -> new Awareness(player.position()));
			a.track(player.position());
			a.seenNow = false;
			Optional<Concealment> found = this.enemies.host().concealment(id);

			if (found.isEmpty() || !found.get().attached() || !this.enemies.host().exposed(id) || this.enemies.grabbed(id)) {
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
			// Stage 15: a lamp sees into the hiding spot it shines on — under a bed, into a crate; not into a locker (v0.6.1).
			boolean beam = hidden && this.lamp != null && this.lamp.reveals(roundSenses, player, concealment);
			boolean seen = beam || inView && !byRoll && roundSenses.lineOfSight(eye, player, concealment);

			if (beam && concealment.spot() != null) {
				this.revealed = concealment.spot();
			}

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

				double proximity = touch || beam ? 1.5 : Math.clamp(1.5 - distance / Math.max(range, 0.1), 0.5, 1.5);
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
		Set<Long> throughPipes = new HashSet<>();

		if (this.definition.behavior().hearsPipes()) {
			// Stage 16, «слышит через трубы: удар по трубе слышен ему по всей сети»: a knock on a pipe, wherever it was.
			for (Noise noise : this.enemies.host().noisesSince(this.heardSerial)) {
				if (noise.kind() == NoiseKind.PIPE && noise.source().isPresent() && this.enemies.host().exposed(noise.source().get())) {
					throughPipes.add(noise.serial());
					heard(noise, 1.0, noise.source().get(), now);
				}
			}
		}

		for (Senses.Hearing hearing : this.enemies.host().senses().audibleAt(ear, this.heardSerial)) {
			Noise noise = hearing.noise();

			if (throughPipes.contains(noise.serial())) {
				continue;
			}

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

			if (senses.darkHearingMultiplier() != 1.0 && dark(noise.pos())) {
				// Stage 15: Доктор Шелест «в темноте идёт на звук».
				strength *= senses.darkHearingMultiplier();
			}

			if (noise.kind() == NoiseKind.VOICE) {
				// Stage 7: «Слухач» «реагирует на голос».
				strength *= senses.voiceMultiplier();
			}

			// Stage 7: listening, «Слухач» hears what it would never hear on the move.
			strength *= this.listenBoost;

			if (!this.enemies.host().exposed(who) || strength < senses.hearingThreshold()) {
				continue;
			}

			heard(noise, strength, who, now);
		}

		this.heardSerial = count;
	}

	/** A place in the dark: the light of its blocks no more than the balance's dark (its own lamp aside). */
	private boolean dark(Vec3 pos) {
		return level().getMaxLocalRawBrightness(BlockPos.containing(pos.x, pos.y + 0.1, pos.z)) <= this.enemies.host().balance().visibility().darkLightThreshold();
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

		if (fromHiding && searchesHidingSpots()) {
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

	boolean interestAt(double threshold, int now) {
		return this.interest != null && now - this.interest.tick() <= INTEREST_TICKS && this.interest.level() >= threshold;
	}

	/** A new point of interest since this state began. */
	boolean freshInterest(double threshold, int now) {
		return interestAt(threshold, now) && this.interest.tick() >= this.stateStart;
	}

	/**
	 * Something told it where a player is — the alarm shout of another enemy, or (stage 7) a camera: it comes to where the
	 * target was, hurrying, half aware of them already.
	 */
	void onAlarm(Enemies.Alarm alarm, int now) {
		if (this.state == EnemyState.CHASE || !serves(EnemyState.INVESTIGATE)) {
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

	/**
	 * Stage 7, the threat director: it goes to look at {@code at} as if it had heard something there — not when it hunts
	 * or holds someone.
	 */
	void hunch(Vec3 at, int now) {
		if (this.state.hunting() || this.state == EnemyState.CHASE || !serves(EnemyState.INVESTIGATE) || this.enemies.holding(this)) {
			return;
		}

		this.interest = new Interest(at, 0.8, null, now);
		this.hurry = false;
		setState(EnemyState.INVESTIGATE, now);
	}

	/** Stage 7, «Ползун»: where it drags the player it holds (the floor under the vent of its duct), and whether it is there. */
	Vec3 dragTo;
	private boolean dragArrived;

	/** The drag got its player to the vent (the round takes them away). */
	boolean dragged() {
		return this.dragArrived;
	}

	void dragDone() {
		this.dragArrived = false;
		this.dragTo = null;
	}

	void dragArrived() {
		this.dragArrived = true;
	}

	/** It saw {@code player} get into a hiding spot: that spot is checked first and for sure. */
	private void sawGetIn(ServerPlayer player, Concealment concealment, int now) {
		concealment.setSeenEntering(true);
		Polnoch.LOGGER.debug("Enemy {} saw {} get into {} at {}", this.kind, player.getName().getString(), concealment.hiding().id(), concealment.spot());

		if (!searchesHidingSpots()) {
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
	void hiddenTargetGaveItselfAway(Concealment concealment, int now) {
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

	/**
	 * A player in the open whose awareness is full and whom it sees now: the hunted one first, then the nearest. A
	 * player it sees inside a hiding spot is not chased but pulled out ({@link #spottedHidden}).
	 */
	ServerPlayer spotted() {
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
	boolean spottedHidden(int now) {
		if (!searchesHidingSpots()) {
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

	// --- Changes of state (the leaves ask for them) ---------------------------------------------------------

	void setState(EnemyState next, int now) {
		EnemyState previous = this.state;

		if (next != previous) {
			Polnoch.LOGGER.debug("Enemy {} #{}: {} -> {}", this.kind, this.mob.getId(), previous, next);
		}

		if (this.state == EnemyState.HIDING_SEARCH && this.opened && this.plan.size() > this.planIndex) {
			this.enemies.host().senses().shutAfter(this.plan.get(this.planIndex).spot());
		}

		this.opened = false;
		this.state = next;
		this.stateTicks = 0;
		this.stateStart = now;
		this.windup = 0;

		if (next != EnemyState.LISTEN) {
			this.listenBoost = 1.0;
		}

		if (next != EnemyState.AMBUSH) {
			this.direct3d = null;
		}

		if (next != EnemyState.SEARCH && next != EnemyState.HIDING_SEARCH) {
			this.enemies.releaseClaims(this);
		}

		if (next != previous) {
			// On the round's bus: the record of the round keeps what each enemy did and where (stage 22), and the enemy
			// says what its voice has for the new state (stage 10, {@code RoundSound}).
			this.enemies.host().post(TrialEvent.at(EventKind.ENEMY_STATE, next.id(), this.mob.position()).by(this.mob.getId()));
		}
	}

	/** Interest grew enough for the patrol to notice: stop and look («настороженность»), or check at once without it. */
	void startAlert(int now) {
		if (serves(EnemyState.ALERT)) {
			setState(EnemyState.ALERT, now);
		} else {
			startInvestigate(now);
		}
	}

	/** Whether a glimpse or a noise draws it at all: its tree looks at things or goes to check them. */
	boolean noticesInterest() {
		return serves(EnemyState.ALERT) || serves(EnemyState.INVESTIGATE);
	}

	void startInvestigate(int now) {
		if (serves(EnemyState.INVESTIGATE)) {
			setState(EnemyState.INVESTIGATE, now);
		} else {
			resumePatrol(now);
		}
	}

	void startSearch(Vec3 center, int now) {
		startSearch(center, (int) Math.round(this.definition.memory().searchSeconds() * 20), now);
	}

	void startSearch(Vec3 center, int ticks, int now) {
		if (!serves(EnemyState.SEARCH)) {
			// No search in its tree: back to the route.
			resumePatrol(now);
			return;
		}

		setState(EnemyState.SEARCH, now);
		this.searchCenter = center;
		this.searchUntil = now + ticks;
		this.searchPoint = null;
		this.visited.clear();
		this.lookTicks = this.tree.leaf(BehaviorNode.Type.SEARCH).map(BehaviorNode::lookTicks).orElse(0);
		this.interest = null;
		this.hurry = false;
	}

	void startChase(ServerPlayer player, int now) {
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

	/** Out of sight for {@code memory.chase_seconds}: the hunt goes on at the last place, or ends at once without it. */
	void startLost(int now) {
		if (serves(EnemyState.LOST)) {
			setState(EnemyState.LOST, now);
		} else {
			loseTarget(now);
		}
	}

	/** Out of sight and unheard for {@code memory.lose_seconds}: the target is lost. */
	void loseTarget(int now) {
		Vec3 where = this.lastKnown != null ? this.lastKnown : this.mob.position();
		Polnoch.LOGGER.debug("Enemy {} #{} lost its target", this.kind, this.mob.getId());
		this.target = null;
		this.mob.setAggressive(false);

		if (searchesHidingSpots() && this.definition.memory().hidingSpots() > 0) {
			startHidingSearch(where, null, now);

			if (this.state == EnemyState.HIDING_SEARCH) {
				return;
			}
		}

		startSearch(where, now);
	}

	void startHidingSearch(Vec3 center, HidingSpot sure, int now) {
		if (!serves(EnemyState.HIDING_SEARCH)) {
			return;
		}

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

	/** Back to the route, at its point nearest to where it stands. */
	void resumePatrol(int now) {
		this.target = null;
		this.revealed = null;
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

	/**
	 * Stage 17: on along the route, to the point it was going to — after a halt of its own between two points (it listened,
	 * the Librarian laid a book), not after a hunt that took it who knows where. Back to the nearest point it would turn
	 * round half of the times and walk the same stretch for ever.
	 */
	void goOn(int now) {
		this.nav.stop();
		setState(EnemyState.PATROL, now);
	}

	/**
	 * Stage 17: the carriages of the mobile stacks roll at it. Whatever it came into the aisle for, it lets it be and goes
	 * back to its route — unless it hunts somebody, or is on its route already.
	 */
	public void makeWay(int now) {
		if (!this.state.hunting() && this.state != EnemyState.PATROL && this.state != EnemyState.IDLE) {
			resumePatrol(now);
		}
	}

	// --- Moving and looking ------------------------------------------------------------------------------

	/** v0.5.1: a step straight at a target close by looks this far ahead for where the body would go. */
	static final double STEP_AHEAD = 0.6;

	/**
	 * v0.5.1: whether a step straight at a target close by may take the body into the cell at {@code next} — never into a
	 * place enemies keep out of (a lift's cabin, its doorway), and a wide body («Громила») only where it fits: a passage
	 * one block wide is a wall to it, as to its ways.
	 */
	private boolean mayStep(Vec3 next) {
		BlockPos cell = BlockPos.containing(next.x, this.mob.getY() + 0.1, next.z);

		if (this.enemies.keptOut(cell) || this.enemies.keptOut(cell.above())) {
			return false;
		}

		if (!this.definition.behavior().wide()) {
			return true;
		}

		EnemyPaths paths = paths(true);

		for (int dy : new int[] {0, 1, -1}) {
			if (!Double.isNaN(paths.height(cell.offset(0, dy, 0)))) {
				return true;
			}
		}

		return false;
	}

	/** v0.5.1: the body was put out of a place enemies keep out of (a lift's cabin): the way it walked is gone. */
	void putOut() {
		this.nav.stop();
		this.direct = null;
	}

	/** Moves the body along its path (or straight at a target close by) and turns the head. */
	void move(int now) {
		Vec3 velocity;

		if (this.direct3d != null) {
			// Stage 7, «Ползун»: a drop straight at a player below, through the air.
			Vec3 to = this.direct3d.subtract(this.mob.position());
			double distance = to.length();
			double step = Math.min(this.definition.speeds().chase() / 20.0, distance);
			velocity = distance < 1e-6 ? Vec3.ZERO : to.scale(step / distance);
			this.direct3d = null;
		} else if (this.direct != null) {
			Vec3 to = this.direct.subtract(this.mob.position());
			double distance = Math.hypot(to.x, to.z);
			double step = Math.min(this.definition.speeds().chase() / 20.0, Math.max(0.0, distance - 0.9));
			velocity = distance < 1e-6 || step <= 0 ? Vec3.ZERO : new Vec3(to.x / distance * step, 0.0, to.z / distance * step);

			if (!velocity.equals(Vec3.ZERO) && !mayStep(this.mob.position().add(to.x / distance * STEP_AHEAD, 0.0, to.z / distance * STEP_AHEAD))) {
				velocity = Vec3.ZERO;
			}

			this.direct = null;
		} else {
			this.nav.tick();
			velocity = this.nav.velocity();

			if (this.nav.door() != null) {
				this.activity = this.nav.breakingDoor() ? EnemyActivity.BREAK_DOOR : EnemyActivity.OPEN_DOOR;
				this.lookAt = Vec3.atCenterOf(this.nav.door().above());
			} else if (this.nav.gurney() != null) {
				this.activity = EnemyActivity.SHOVE;
				this.lookAt = Vec3.atCenterOf(this.nav.gurney());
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
	void steer(Vec3 velocity, int now) {
		Vec3 eye = this.mob.getEyePosition();
		float bodyYaw = this.mob.getYRot();
		boolean moving = velocity.horizontalDistanceSqr() > 1e-6;

		if (climbs()) {
			this.mob.setClimb(EnemyEntity.climbOf(level(), this.mob));
		}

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

	static Vec3 clampLength(Vec3 vector, double max) {
		double length = vector.length();
		return length > max ? vector.scale(max / length) : vector;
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
				this.node == null ? -1 : this.node.ordinal(), (int) Math.round(highest * 100), targetName, this.mob.getYHeadRot(),
				(float) this.definition.senses().fieldOfView(), (float) (this.enemies.host().balance().visibility().rangeFullLight()
				* this.definition.senses().sightMultiplier()), List.copyOf(points), Optional.ofNullable(known));
	}
}
