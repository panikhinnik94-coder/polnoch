package dev.polnoch.enemy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * One node of an enemy's behavior tree (docs/architecture/enemies.md, «Дерево поведения»): a composite that runs its
 * children, a decorator that decides whether its one child may start, a condition that only answers yes or no, or a leaf
 * that does one thing the enemy can do. A leaf's numbers are its fields; a field the node does not use is an error, as
 * are leaves with children and composites without them.
 *
 * <pre>
 * {"type": "selector", "children": [...]}   runs the children in order until one does not fail (priority)
 * {"type": "sequence", "children": [...]}   runs the children in order while they succeed
 * {"type": "stunned"}                        stunned: stands with its head down («Искра», a shocker, a player broke free)
 * {"type": "grab"}                           «захват»: holds the player it grabbed; without it the enemy never grabs
 * {"type": "spot"}                           a player it spots is chased, one it makes out in a hiding spot is pulled
 *                                            out; never runs on its own (it fails), so the next node does
 * {"type": "chase", "lead_seconds": 1, "lead_blocks": 4, "direct_range": 2.5, "miss_pause_seconds": 0.5}
 *                                            «погоня»: runs at the target with a lead, swings, hits or grabs
 * {"type": "lost", "blood_range": 10}        «потеря цели»: goes where the target was last, follows fresh blood
 * {"type": "hiding_search", "look_seconds": 1.3, "find_at_seconds": 0.7}
 *                                            «обыск укрытий»: looks into the hiding spots near the last place
 * {"type": "alert"}                          «настороженность»: stops and looks at what caught its eye or ear
 * {"type": "investigate", "run": false}      «проверка»: goes to see what it was (stage 7: with run, rushes there)
 * {"type": "search", "look_seconds": 2}      «поиск»: looks around the search points of the area
 * {"type": "patrol"}                         «патруль»: walks its route, stops at its points
 * {"type": "breaker", "cooldown_seconds": 60} stage 15, «гасит свет»: from its patrol, now and then, goes to the breaker
 *                                            of a lit floor where the players are and pulls it
 * {"type": "ward_round", "look_seconds": 1.5} stage 15, «обход палат»: ordered by the script, checks the beds of a ward
 *                                            one by one, looking under each (whoever lies there is found)
 * </pre>
 *
 * Stage 7 adds what the new enemies need:
 *
 * <pre>
 * {"type": "cooldown", "cooldown_seconds": 10, "children": [one]}   decorator: its child may start once that long has passed
 *                                            since it last ran
 * {"type": "chance", "chance": 0.5, "seconds": 1, "children": [one]} decorator: every {@code seconds} a roll from the
 *                                            round's seed decides whether its child may start
 * {"type": "invert", "children": [one]}      decorator: success is failure and failure success
 * {"type": "lit", "level": 8}                condition: light where the enemy's eyes are is at least {@code level}
 * {"type": "hunting"}                        condition: it hunts a known target (chase, lost target, hiding spots, a drop)
 * {"type": "target_wounded"}                 condition: the player it hunts is wounded or worse
 * {"type": "player_near", "range": 4}        condition: a player on their feet is within {@code range} blocks
 * {"type": "listen", "seconds": 3, "multiplier": 2}  «слушает»: stands still, hearing × multiplier, then goes on
 * {"type": "flee", "seconds": 8}             «бежит от света»: back to the darkest point of its route, at a run
 * {"type": "ambush", "range": 5}             «бросок»: from the ceiling or a duct, drops on a player below and grabs them
 * {"type": "steal", "range": 12, "seconds": 8} «крадётся»: sneaks up on a player who is alone, takes something, runs
 * </pre>
 *
 * Stage 16 adds the Stoker's:
 *
 * <pre>
 * {"type": "vent", "cooldown_seconds": 45}   «пускает пар»: from its patrol, now and then, goes to a shut steam valve near
 *                                            the players and opens it (the state of a breaker)
 * </pre>
 *
 * Stage 17 adds the Librarian's:
 *
 * <pre>
 * {"type": "scatter", "cooldown_seconds": 20} «раскидывает книги-шумелки»: on its patrol, now and then, it stops and leaves a
 *                                            book with a clapper on the floor beside its way
 * </pre>
 *
 * Every leaf after {@code spot} does one state of the enemy ({@link EnemyState}): it runs (and moves the body) when the
 * enemy is in that state and fails otherwise, and when its work is done it puts the enemy into the next state — the next
 * tick the leaf of that state runs. That is the cycle of stage 4, tick for tick. Decorators and conditions decide only
 * whether a leaf starts: once the enemy is in the state of a leaf, that leaf runs whatever the guards before it say
 * ({@link #continues}), so a leaf is never cut off halfway with the enemy stuck in its state.
 *
 * @param type     what the node is
 * @param children the children of a composite, the one child of a decorator
 */
public record BehaviorNode(Type type, List<BehaviorNode> children, Optional<Double> leadSeconds, Optional<Double> leadBlocks,
		Optional<Double> directRange, Optional<Double> missPauseSeconds, Optional<Double> bloodRange, Optional<Double> lookSeconds,
		Optional<Double> findAtSeconds, Optional<Double> cooldownSeconds, Optional<Double> seconds, Optional<Double> chance,
		Optional<Double> multiplier, Optional<Double> level, Optional<Double> range, Optional<Boolean> run) {
	/** The lead on a running target, at most: seconds of its motion and blocks. */
	public static final double LEAD_SECONDS = 1.0;
	public static final double LEAD_BLOCKS = 4.0;
	/** Closer than this to a target it sees, it steps at it directly instead of following a path. */
	public static final double DIRECT_RANGE = 2.5;
	/** A missed swing waits this long. */
	public static final double MISS_PAUSE_SECONDS = 0.5;
	/** Blood farther than this from the last known place is not followed. */
	public static final double BLOOD_RANGE = 10.0;
	/** Standing and looking around at a search point. */
	public static final double SEARCH_LOOK_SECONDS = 2.0;
	/** Looking into a hiding spot, and the moment of it when the enemy finds (or not) whoever is inside. */
	public static final double SPOT_LOOK_SECONDS = 1.3;
	public static final double SPOT_FIND_AT_SECONDS = 0.7;
	/** Stage 15: a breaker pulled, the next one not before this; a bed of a ward round is looked under this long. */
	public static final double BREAKER_COOLDOWN_SECONDS = 60.0;
	public static final double BED_LOOK_SECONDS = 1.5;
	/** Stage 7: the defaults of the new nodes. */
	public static final double COOLDOWN_SECONDS = 10.0;
	public static final double CHANCE_EVERY_SECONDS = 1.0;
	public static final double LIT_LEVEL = 8.0;
	public static final double NEAR_RANGE = 4.0;
	public static final double LISTEN_SECONDS = 3.0;
	public static final double LISTEN_MULTIPLIER = 2.0;
	public static final double FLEE_SECONDS = 8.0;
	public static final double AMBUSH_RANGE = 5.0;
	public static final double STEAL_RANGE = 12.0;
	public static final double STEAL_FLEE_SECONDS = 8.0;

	/** The node itself, looked up when used: the codec of a node refers to the codec of its children. */
	private static final Codec<BehaviorNode> SELF = new Codec<>() {
		@Override
		public <T> DataResult<Pair<BehaviorNode, T>> decode(DynamicOps<T> ops, T input) {
			return CODEC.decode(ops, input);
		}

		@Override
		public <T> DataResult<T> encode(BehaviorNode input, DynamicOps<T> ops, T prefix) {
			return CODEC.encode(input, ops, prefix);
		}

		@Override
		public String toString() {
			return "behavior node";
		}
	};

	public static final Codec<BehaviorNode> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<BehaviorNode>mapCodec(instance -> instance.group(
			PolnochCodecs.field("type", Type.CODEC).forGetter(BehaviorNode::type),
			PolnochCodecs.optional("children", SELF.listOf(), List.of()).forGetter(BehaviorNode::children),
			PolnochCodecs.optional("lead_seconds", Codec.DOUBLE).forGetter(BehaviorNode::leadSeconds),
			PolnochCodecs.optional("lead_blocks", Codec.DOUBLE).forGetter(BehaviorNode::leadBlocks),
			PolnochCodecs.optional("direct_range", Codec.DOUBLE).forGetter(BehaviorNode::directRange),
			PolnochCodecs.optional("miss_pause_seconds", Codec.DOUBLE).forGetter(BehaviorNode::missPauseSeconds),
			PolnochCodecs.optional("blood_range", Codec.DOUBLE).forGetter(BehaviorNode::bloodRange),
			PolnochCodecs.optional("look_seconds", Codec.DOUBLE).forGetter(BehaviorNode::lookSeconds),
			PolnochCodecs.optional("find_at_seconds", Codec.DOUBLE).forGetter(BehaviorNode::findAtSeconds),
			PolnochCodecs.optional("cooldown_seconds", Codec.DOUBLE).forGetter(BehaviorNode::cooldownSeconds),
			PolnochCodecs.optional("seconds", Codec.DOUBLE).forGetter(BehaviorNode::seconds),
			PolnochCodecs.optional("chance", Codec.DOUBLE).forGetter(BehaviorNode::chance),
			PolnochCodecs.optional("multiplier", Codec.DOUBLE).forGetter(BehaviorNode::multiplier),
			PolnochCodecs.optional("level", Codec.DOUBLE).forGetter(BehaviorNode::level),
			PolnochCodecs.optional("range", Codec.DOUBLE).forGetter(BehaviorNode::range),
			PolnochCodecs.optional("run", Codec.BOOL).forGetter(BehaviorNode::run)
	).apply(instance, BehaviorNode::new)));

	public BehaviorNode {
		children = List.copyOf(children);
	}

	/** A leaf with the default numbers. */
	public static BehaviorNode of(Type type) {
		return of(type, List.of());
	}

	/** A composite or a decorator. */
	public static BehaviorNode of(Type type, List<BehaviorNode> children) {
		return new BehaviorNode(type, children, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
				Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
				Optional.empty(), Optional.empty());
	}

	/** What a node says after its tick. */
	public enum Status {
		/** Done what it was for. */
		SUCCESS,
		/** Not for now: the next node may run. */
		FAILURE,
		/** At work this tick (it moved the body). */
		RUNNING
	}

	/** Runs the node for one tick of the enemy. */
	public Status tick(EnemyBrain brain, int now) {
		switch (this.type) {
			case SELECTOR -> {
				for (BehaviorNode child : this.children) {
					Status status = child.tick(brain, now);

					if (status != Status.FAILURE) {
						return status;
					}
				}

				return Status.FAILURE;
			}
			case SEQUENCE -> {
				// A leaf of this sequence already at work goes on: the guards before it decided when it began.
				for (BehaviorNode child : this.children) {
					if (child.continues(brain)) {
						return child.tick(brain, now);
					}
				}

				for (BehaviorNode child : this.children) {
					Status status = child.tick(brain, now);

					if (status != Status.SUCCESS) {
						return status;
					}
				}

				return Status.SUCCESS;
			}
			case COOLDOWN -> {
				BehaviorNode child = this.children.getFirst();
				// memory[0]: the last tick its child ran (at first: when the enemy appeared).
				int[] memory = brain.nodeMemory(this);

				if (!child.continues(brain) && now - memory[0] < cooldownTicks()) {
					return Status.FAILURE;
				}

				Status status = child.tick(brain, now);

				if (status != Status.FAILURE) {
					memory[0] = now;
				}

				return status;
			}
			case CHANCE -> {
				BehaviorNode child = this.children.getFirst();

				if (child.continues(brain)) {
					return child.tick(brain, now);
				}

				// memory[1]: the tick of the last roll (none yet: the minimum); memory[2]: whether it let the child start.
				int[] memory = brain.nodeMemory(this);

				if (memory[1] == Integer.MIN_VALUE || now - memory[1] >= chanceEveryTicks()) {
					memory[2] = brain.enemies().random().nextDouble() < this.chance.orElse(1.0) ? 1 : 0;
					memory[1] = now;
				}

				return memory[2] == 1 ? child.tick(brain, now) : Status.FAILURE;
			}
			case INVERT -> {
				BehaviorNode child = this.children.getFirst();

				if (child.continues(brain)) {
					return child.tick(brain, now);
				}

				return switch (child.tick(brain, now)) {
					case SUCCESS -> Status.FAILURE;
					case FAILURE -> Status.SUCCESS;
					case RUNNING -> Status.RUNNING;
				};
			}
			case LIT -> {
				return brain.light() >= litLevel() ? Status.SUCCESS : Status.FAILURE;
			}
			case HUNTING -> {
				return brain.state().hunting() ? Status.SUCCESS : Status.FAILURE;
			}
			case TARGET_WOUNDED -> {
				return brain.targetWounded() ? Status.SUCCESS : Status.FAILURE;
			}
			case PLAYER_NEAR -> {
				return brain.playerNear(nearRange()) ? Status.SUCCESS : Status.FAILURE;
			}
			case STUNNED -> {
				return StunnedNode.tick(brain, now) ? ran(brain) : Status.FAILURE;
			}
			case GRAB -> {
				return GrabNode.tick(brain, now) ? ran(brain) : Status.FAILURE;
			}
			case SPOT -> {
				SpotNode.tick(brain, now);
				return Status.FAILURE;
			}
			case BREAKER, LISTEN, FLEE, AMBUSH, STEAL, VENT, SCATTER -> {
				// It may set out from its patrol: the leaf decides, then does its work.
				boolean works = switch (this.type) {
					case BREAKER -> BreakerNode.tick(brain, this, now);
					case VENT -> VentNode.tick(brain, this, now);
					case LISTEN -> ListenNode.tick(brain, this, now);
					case FLEE -> FleeNode.tick(brain, this, now);
					case AMBUSH -> AmbushNode.tick(brain, this, now);
					case STEAL -> StealNode.tick(brain, this, now);
					case SCATTER -> ScatterNode.tick(brain, this, now);
					default -> false;
				};

				if (!works) {
					return Status.FAILURE;
				}

				brain.move(now);
				return ran(brain);
			}
			default -> {
				// A leaf of a state: it runs when the enemy is in its state, then the body moves.
				if (!this.type.serves(brain.state())) {
					return Status.FAILURE;
				}

				switch (this.type) {
					case CHASE -> ChaseNode.tick(brain, this, now);
					case LOST -> LostNode.tick(brain, this, now);
					case HIDING_SEARCH -> HidingSearchNode.tick(brain, this, now);
					case ALERT -> AlertNode.tick(brain, now);
					case INVESTIGATE -> InvestigateNode.tick(brain, this, now);
					case SEARCH -> SearchNode.tick(brain, this, now);
					case PATROL -> PatrolNode.tick(brain, now);
					case WARD_ROUND -> WardRoundNode.tick(brain, this, now);
					default -> throw new IllegalStateException("not a leaf of a state: " + this.type);
				}

				brain.move(now);
				return ran(brain);
			}
		}
	}

	private Status ran(EnemyBrain brain) {
		brain.ran(this.type);
		return Status.RUNNING;
	}

	/**
	 * Whether a leaf of this subtree is at work: the enemy is in the state it does (patrol aside — every enemy returns to
	 * it, and the leaves that set out from it are decided anew every tick).
	 */
	boolean continues(EnemyBrain brain) {
		EnemyState state = brain.state();

		if (state == EnemyState.PATROL || state == EnemyState.IDLE) {
			return false;
		}

		if (this.type.state() != null) {
			return this.type.serves(state);
		}

		for (BehaviorNode child : this.children) {
			if (child.continues(brain)) {
				return true;
			}
		}

		return false;
	}

	// --- Numbers of the nodes, in ticks ---------------------------------------------------------------------------

	int leadTicks() {
		return ticks(this.leadSeconds.orElse(LEAD_SECONDS));
	}

	double leadBlocksOrDefault() {
		return this.leadBlocks.orElse(LEAD_BLOCKS);
	}

	double directRangeOrDefault() {
		return this.directRange.orElse(DIRECT_RANGE);
	}

	int missPauseTicks() {
		return ticks(this.missPauseSeconds.orElse(MISS_PAUSE_SECONDS));
	}

	double bloodRangeOrDefault() {
		return this.bloodRange.orElse(BLOOD_RANGE);
	}

	/** Search: how long it looks around at a point. Hiding spot search: how long it looks into a spot. */
	int lookTicks() {
		return ticks(this.lookSeconds.orElse(this.type == Type.HIDING_SEARCH ? SPOT_LOOK_SECONDS : SEARCH_LOOK_SECONDS));
	}

	int findAtTicks() {
		return ticks(this.findAtSeconds.orElse(SPOT_FIND_AT_SECONDS));
	}

	/** Breaker: ticks between two pulls. A cooldown decorator: ticks between two runs of its child. */
	int cooldownTicks() {
		return ticks(this.cooldownSeconds.orElse(this.type == Type.COOLDOWN ? COOLDOWN_SECONDS : BREAKER_COOLDOWN_SECONDS));
	}

	/** Ward round: ticks it looks under a bed. */
	int bedLookTicks() {
		return ticks(this.lookSeconds.orElse(BED_LOOK_SECONDS));
	}

	/** Chance: how often it rolls. */
	int chanceEveryTicks() {
		return ticks(this.seconds.orElse(CHANCE_EVERY_SECONDS));
	}

	double litLevel() {
		return this.level.orElse(LIT_LEVEL);
	}

	double nearRange() {
		return this.range.orElse(NEAR_RANGE);
	}

	/** Listen: how long it listens, and how much sharper its hearing is meanwhile. */
	int listenTicks() {
		return ticks(this.seconds.orElse(LISTEN_SECONDS));
	}

	double listenMultiplier() {
		return this.multiplier.orElse(LISTEN_MULTIPLIER);
	}

	/** Flee: how long it runs from the light at most. */
	int fleeTicks() {
		return ticks(this.seconds.orElse(FLEE_SECONDS));
	}

	/** Ambush: how far across from it a player below may be. */
	double ambushRange() {
		return this.range.orElse(AMBUSH_RANGE);
	}

	/** Steal: how far it notices a player who is alone; how long it runs away with what it took. */
	double stealRange() {
		return this.range.orElse(STEAL_RANGE);
	}

	int stealFleeTicks() {
		return ticks(this.seconds.orElse(STEAL_FLEE_SECONDS));
	}

	/** Investigate: rushes to the point at chase speed instead of walking (stage 7: «Слухач» throws itself at a sound). */
	boolean runs() {
		return this.run.orElse(false);
	}

	private static int ticks(double seconds) {
		return Math.max(1, (int) Math.round(seconds * 20));
	}

	// --- Checks -------------------------------------------------------------------------------------------

	/** Every node of this subtree, depth first (this one first). */
	public List<BehaviorNode> flatten() {
		List<BehaviorNode> all = new ArrayList<>();
		collect(all);
		return all;
	}

	private void collect(List<BehaviorNode> all) {
		all.add(this);

		for (BehaviorNode child : this.children) {
			child.collect(all);
		}
	}

	/** Rules of one node and of its children; {@code path} is the JSON path of the node. */
	void validate(String path, Checks checks) {
		List<String> used = new ArrayList<>();

		if (this.type.composite() || this.type.decorator()) {
			used.add("children");

			if (this.type.decorator()) {
				checks.require(this.children.size() == 1, path + ".children", "a " + this.type.id() + " needs exactly one child, got " + this.children.size());
			} else {
				checks.require(!this.children.isEmpty(), path + ".children", "a " + this.type.id() + " needs at least one child");
			}

			for (int i = 0; i < this.children.size(); i++) {
				BehaviorNode child = this.children.get(i);
				child.validate(path + ".children[" + i + "] (" + child.type.id() + ")", checks);
			}
		}

		switch (this.type) {
			case CHASE -> {
				used.addAll(List.of("lead_seconds", "lead_blocks", "direct_range", "miss_pause_seconds"));
				this.leadSeconds.ifPresent(value -> checks.range(path + ".lead_seconds", value, 0, 5));
				this.leadBlocks.ifPresent(value -> checks.range(path + ".lead_blocks", value, 0, 16));
				this.directRange.ifPresent(value -> checks.range(path + ".direct_range", value, 0, 8));
				this.missPauseSeconds.ifPresent(value -> checks.range(path + ".miss_pause_seconds", value, 0.05, 10));
			}
			case LOST -> {
				used.add("blood_range");
				this.bloodRange.ifPresent(value -> checks.range(path + ".blood_range", value, 0, 64));
			}
			case HIDING_SEARCH -> {
				used.addAll(List.of("look_seconds", "find_at_seconds"));
				this.lookSeconds.ifPresent(value -> checks.range(path + ".look_seconds", value, 0.25, 30));
				this.findAtSeconds.ifPresent(value -> checks.range(path + ".find_at_seconds", value, 0.15, 30));
				checks.lessThan(path + ".find_at_seconds", this.findAtSeconds.orElse(SPOT_FIND_AT_SECONDS), path + ".look_seconds",
						this.lookSeconds.orElse(SPOT_LOOK_SECONDS));
			}
			case SEARCH -> {
				used.add("look_seconds");
				this.lookSeconds.ifPresent(value -> checks.range(path + ".look_seconds", value, 0.05, 30));
			}
			case INVESTIGATE -> used.add("run");
			case BREAKER, VENT, SCATTER -> {
				used.add("cooldown_seconds");
				this.cooldownSeconds.ifPresent(value -> checks.range(path + ".cooldown_seconds", value, 5, 600));
			}
			case WARD_ROUND -> {
				used.add("look_seconds");
				this.lookSeconds.ifPresent(value -> checks.range(path + ".look_seconds", value, 0.25, 10));
			}
			case COOLDOWN -> {
				used.add("cooldown_seconds");
				this.cooldownSeconds.ifPresent(value -> checks.range(path + ".cooldown_seconds", value, 0.5, 600));
			}
			case CHANCE -> {
				used.addAll(List.of("chance", "seconds"));
				checks.require(this.chance.isPresent(), path + ".chance", "a chance needs its chance, 0 to 1");
				this.chance.ifPresent(value -> checks.range(path + ".chance", value, 0, 1));
				this.seconds.ifPresent(value -> checks.range(path + ".seconds", value, 0.05, 60));
			}
			case LIT -> {
				used.add("level");
				this.level.ifPresent(value -> checks.range(path + ".level", value, 0, 15));
			}
			case PLAYER_NEAR -> {
				used.add("range");
				this.range.ifPresent(value -> checks.range(path + ".range", value, 0.5, 32));
			}
			case LISTEN -> {
				used.addAll(List.of("seconds", "multiplier"));
				this.seconds.ifPresent(value -> checks.range(path + ".seconds", value, 0.5, 30));
				this.multiplier.ifPresent(value -> checks.range(path + ".multiplier", value, 1, 8));
			}
			case FLEE -> {
				used.add("seconds");
				this.seconds.ifPresent(value -> checks.range(path + ".seconds", value, 1, 60));
			}
			case AMBUSH -> {
				used.add("range");
				this.range.ifPresent(value -> checks.range(path + ".range", value, 1, 12));
			}
			case STEAL -> {
				used.addAll(List.of("range", "seconds"));
				this.range.ifPresent(value -> checks.range(path + ".range", value, 2, 32));
				this.seconds.ifPresent(value -> checks.range(path + ".seconds", value, 1, 60));
			}
			default -> {
			}
		}

		unused(path, "children", !this.children.isEmpty(), used, checks);
		unused(path, "lead_seconds", this.leadSeconds.isPresent(), used, checks);
		unused(path, "lead_blocks", this.leadBlocks.isPresent(), used, checks);
		unused(path, "direct_range", this.directRange.isPresent(), used, checks);
		unused(path, "miss_pause_seconds", this.missPauseSeconds.isPresent(), used, checks);
		unused(path, "blood_range", this.bloodRange.isPresent(), used, checks);
		unused(path, "look_seconds", this.lookSeconds.isPresent(), used, checks);
		unused(path, "find_at_seconds", this.findAtSeconds.isPresent(), used, checks);
		unused(path, "cooldown_seconds", this.cooldownSeconds.isPresent(), used, checks);
		unused(path, "seconds", this.seconds.isPresent(), used, checks);
		unused(path, "chance", this.chance.isPresent(), used, checks);
		unused(path, "multiplier", this.multiplier.isPresent(), used, checks);
		unused(path, "level", this.level.isPresent(), used, checks);
		unused(path, "range", this.range.isPresent(), used, checks);
		unused(path, "run", this.run.isPresent(), used, checks);
	}

	private void unused(String path, String field, boolean present, List<String> used, Checks checks) {
		if (present && !used.contains(field)) {
			checks.problem(path + "." + field, "is not used by node '" + this.type.id() + "'");
		}
	}

	/**
	 * What a node is: a composite, a decorator, a condition, a guard (stunned, grab), the eyes (spot) or the leaf of a
	 * state. New types go at the end: the debug overlay sends the ordinal.
	 */
	public enum Type {
		SELECTOR(null),
		SEQUENCE(null),
		STUNNED(null),
		GRAB(null),
		SPOT(null),
		CHASE(EnemyState.CHASE),
		LOST(EnemyState.LOST),
		HIDING_SEARCH(EnemyState.HIDING_SEARCH),
		ALERT(EnemyState.ALERT),
		INVESTIGATE(EnemyState.INVESTIGATE),
		SEARCH(EnemyState.SEARCH),
		PATROL(EnemyState.PATROL),
		BREAKER(EnemyState.BREAKER),
		WARD_ROUND(EnemyState.ROUND),
		COOLDOWN(null),
		CHANCE(null),
		INVERT(null),
		LIT(null),
		HUNTING(null),
		TARGET_WOUNDED(null),
		PLAYER_NEAR(null),
		LISTEN(EnemyState.LISTEN),
		FLEE(EnemyState.FLEE),
		AMBUSH(EnemyState.AMBUSH),
		STEAL(EnemyState.STEAL),
		/** Stage 16, «Кочегар» «пускает пар»: the work of a breaker — a valve turned instead of a lever pulled. */
		VENT(EnemyState.BREAKER),
		/** Stage 17, «Библиотекарша» «раскидывает книги-шумелки». */
		SCATTER(EnemyState.SCATTER);

		public static final Codec<Type> CODEC = PolnochCodecs.enumCodec(Type.class, Type::id);

		private final EnemyState state;

		Type(EnemyState state) {
			this.state = state;
		}

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}

		public String langKey() {
			return "hud.polnoch.enemy.node." + id();
		}

		public boolean composite() {
			return this == SELECTOR || this == SEQUENCE;
		}

		/** Stage 7: a decorator has one child and decides whether it may start. */
		public boolean decorator() {
			return this == COOLDOWN || this == CHANCE || this == INVERT;
		}

		/** Stage 7: a condition only answers (success or failure) and does nothing; it may appear more than once. */
		public boolean condition() {
			return this == LIT || this == HUNTING || this == TARGET_WOUNDED || this == PLAYER_NEAR;
		}

		/** The state this leaf does, or null (composites, decorators, conditions, guards, the eyes). */
		public EnemyState state() {
			return this.state;
		}

		/** Whether this leaf does the enemy's state ({@code idle}, an enemy at rest, is done by the patrol). */
		public boolean serves(EnemyState state) {
			return this.state != null && (this.state == state || this == PATROL && state == EnemyState.IDLE);
		}

		public static Type byOrdinal(int ordinal) {
			Type[] values = values();
			return values[Math.floorMod(ordinal, values.length)];
		}
	}
}
