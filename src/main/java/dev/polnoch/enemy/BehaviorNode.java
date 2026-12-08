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
 * children, or a leaf that does one thing the enemy can do. A leaf's numbers are its fields; a field the leaf does not
 * use is an error, as are leaves with children and composites without them.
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
 * {"type": "investigate"}                    «проверка»: goes to see what it was
 * {"type": "search", "look_seconds": 2}      «поиск»: looks around the search points of the area
 * {"type": "patrol"}                         «патруль»: walks its route, stops at its points
 * {"type": "breaker", "cooldown_seconds": 60} stage 15, «гасит свет»: from its patrol, now and then, goes to the breaker
 *                                            of a lit floor where the players are and pulls it
 * {"type": "ward_round", "look_seconds": 1.5} stage 15, «обход палат»: ordered by the script, checks the beds of a ward
 *                                            one by one, looking under each (whoever lies there is found)
 * </pre>
 *
 * Every leaf after {@code spot} does one state of the enemy ({@link EnemyState}): it runs (and moves the body) when the
 * enemy is in that state and fails otherwise, and when its work is done it puts the enemy into the next state — the next
 * tick the leaf of that state runs. That is the cycle of stage 4, tick for tick.
 *
 * @param type     what the node is
 * @param children the children of a composite
 */
public record BehaviorNode(Type type, List<BehaviorNode> children, Optional<Double> leadSeconds, Optional<Double> leadBlocks,
		Optional<Double> directRange, Optional<Double> missPauseSeconds, Optional<Double> bloodRange, Optional<Double> lookSeconds,
		Optional<Double> findAtSeconds, Optional<Double> cooldownSeconds) {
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
			PolnochCodecs.optional("cooldown_seconds", Codec.DOUBLE).forGetter(BehaviorNode::cooldownSeconds)
	).apply(instance, BehaviorNode::new)));

	public BehaviorNode {
		children = List.copyOf(children);
	}

	/** A leaf with the default numbers. */
	public static BehaviorNode of(Type type) {
		return new BehaviorNode(type, List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
				Optional.empty(), Optional.empty(), Optional.empty());
	}

	/** A composite. */
	public static BehaviorNode of(Type type, List<BehaviorNode> children) {
		return new BehaviorNode(type, children, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
				Optional.empty(), Optional.empty(), Optional.empty());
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
				for (BehaviorNode child : this.children) {
					Status status = child.tick(brain, now);

					if (status != Status.SUCCESS) {
						return status;
					}
				}

				return Status.SUCCESS;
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
			case BREAKER -> {
				// It may set out from its patrol: the leaf decides, then does the walk and the pull.
				if (!BreakerNode.tick(brain, this, now)) {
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
					case INVESTIGATE -> InvestigateNode.tick(brain, now);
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

	// --- Numbers of the leaves, in ticks ------------------------------------------------------------------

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

	/** Breaker: ticks between two pulls. */
	int cooldownTicks() {
		return ticks(this.cooldownSeconds.orElse(BREAKER_COOLDOWN_SECONDS));
	}

	/** Ward round: ticks it looks under a bed. */
	int bedLookTicks() {
		return ticks(this.lookSeconds.orElse(BED_LOOK_SECONDS));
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

		switch (this.type) {
			case SELECTOR, SEQUENCE -> {
				used.add("children");
				checks.require(!this.children.isEmpty(), path + ".children", "a " + this.type.id() + " needs at least one child");

				for (int i = 0; i < this.children.size(); i++) {
					BehaviorNode child = this.children.get(i);
					child.validate(path + ".children[" + i + "] (" + child.type.id() + ")", checks);
				}
			}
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
			case BREAKER -> {
				used.add("cooldown_seconds");
				this.cooldownSeconds.ifPresent(value -> checks.range(path + ".cooldown_seconds", value, 5, 600));
			}
			case WARD_ROUND -> {
				used.add("look_seconds");
				this.lookSeconds.ifPresent(value -> checks.range(path + ".look_seconds", value, 0.25, 10));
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
	}

	private void unused(String path, String field, boolean present, List<String> used, Checks checks) {
		if (present && !used.contains(field)) {
			checks.problem(path + "." + field, "is not used by node '" + this.type.id() + "'");
		}
	}

	/** What a node is: a composite, a guard (stunned, grab), the eyes (spot) or the leaf of a state. */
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
		WARD_ROUND(EnemyState.ROUND);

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

		/** The state this leaf does, or null (composites, guards, the eyes). */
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
