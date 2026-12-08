package dev.polnoch.enemy;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * An enemy's behavior tree: content type {@code behavior_tree}, files
 * {@code data/<namespace>/polnoch/behavior_tree/<name>.json}, {@code {"root": {...}}} (nodes: {@link BehaviorNode}). An
 * enemy names its tree in the field {@code tree} of its file (by default {@value #DEFAULT_ID}); the tree is looked up
 * every tick, so {@code /reload} changes how the enemies of a running round behave.
 *
 * <p>Rules of a tree: the root is a composite; each leaf appears at most once (the leaf of a state is the only one
 * that does it; conditions and decorators may repeat); {@code stunned} and {@code patrol} are there, and {@code patrol} is
 * a child of the root (a guarded patrol would leave the enemy standing); a tree that spots players ({@code spot}) chases
 * them ({@code chase}). A state whose leaf is missing is skipped by the enemy: no {@code alert} — it goes to check at once;
 * no {@code investigate} — noises and glimpses do not draw it; no {@code search} — back to the route; no {@code lost} —
 * the target is lost at once; no {@code hiding_search} — it never looks into hiding spots; no {@code grab} — it only hits;
 * no {@code spot} and no {@code chase} (stage 7, «Шептун») — it never hunts anyone.
 */
public final class BehaviorTree {
	/** The tree of «Санитар», and of every enemy whose file names no tree. */
	public static final String DEFAULT_ID = "polnoch:orderly";
	public static final Identifier ORDERLY = Polnoch.id("orderly");

	public static final Codec<BehaviorTree> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<BehaviorTree>mapCodec(instance -> instance.group(
			PolnochCodecs.field("root", BehaviorNode.CODEC).forGetter(BehaviorTree::root)
	).apply(instance, BehaviorTree::new)));

	/**
	 * The tree of the orderly as it is in its file. An enemy file whose tree is not loaded is not loaded either
	 * ({@code ContentManager}); this one is for an enemy of a running round whose tree went with a reload.
	 */
	public static final BehaviorTree FALLBACK = new BehaviorTree(BehaviorNode.of(BehaviorNode.Type.SELECTOR, List.of(
			BehaviorNode.of(BehaviorNode.Type.STUNNED),
			BehaviorNode.of(BehaviorNode.Type.GRAB),
			BehaviorNode.of(BehaviorNode.Type.SPOT),
			BehaviorNode.of(BehaviorNode.Type.CHASE),
			BehaviorNode.of(BehaviorNode.Type.LOST),
			BehaviorNode.of(BehaviorNode.Type.HIDING_SEARCH),
			BehaviorNode.of(BehaviorNode.Type.ALERT),
			BehaviorNode.of(BehaviorNode.Type.INVESTIGATE),
			BehaviorNode.of(BehaviorNode.Type.SEARCH),
			BehaviorNode.of(BehaviorNode.Type.PATROL))));

	private final BehaviorNode root;
	private final Map<BehaviorNode.Type, BehaviorNode> leaves = new EnumMap<>(BehaviorNode.Type.class);

	public BehaviorTree(BehaviorNode root) {
		this.root = root;

		for (BehaviorNode node : root.flatten()) {
			if (!node.type().composite()) {
				this.leaves.putIfAbsent(node.type(), node);
			}
		}
	}

	public BehaviorNode root() {
		return this.root;
	}

	/** The leaf of this type, if the tree has one. */
	public Optional<BehaviorNode> leaf(BehaviorNode.Type type) {
		return Optional.ofNullable(this.leaves.get(type));
	}

	public boolean has(BehaviorNode.Type type) {
		return this.leaves.containsKey(type);
	}

	/** Whether a leaf of the tree does the state. */
	public boolean serves(EnemyState state) {
		for (BehaviorNode.Type type : this.leaves.keySet()) {
			if (type.serves(state)) {
				return true;
			}
		}

		return false;
	}

	/** Every leaf type, in the order of the tree (tests, the debug command). */
	public List<BehaviorNode.Type> leafTypes() {
		return this.root.flatten().stream().map(BehaviorNode::type).filter(type -> !type.composite()).toList();
	}

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.require(this.root.type().composite(), "root.type", "the root must be a selector or a sequence, got '" + this.root.type().id() + "'");
		this.root.validate("root", checks);
		Map<BehaviorNode.Type, Integer> counts = new EnumMap<>(BehaviorNode.Type.class);

		for (BehaviorNode node : this.root.flatten()) {
			if (!node.type().composite() && !node.type().decorator() && !node.type().condition()) {
				counts.merge(node.type(), 1, Integer::sum);
			}
		}

		counts.forEach((type, count) -> checks.require(count == 1, "root", "node '" + type.id() + "' appears " + count + " times, at most once"));

		for (BehaviorNode.Type required : List.of(BehaviorNode.Type.STUNNED, BehaviorNode.Type.PATROL)) {
			checks.require(counts.containsKey(required), "root", "a tree needs the node '" + required.id() + "'");
		}

		checks.require(!counts.containsKey(BehaviorNode.Type.SPOT) || counts.containsKey(BehaviorNode.Type.CHASE), "root",
				"a tree needs the node 'chase' to go after the players its node 'spot' spots");
		checks.require(!counts.containsKey(BehaviorNode.Type.PATROL) || !this.root.type().composite()
						|| this.root.children().stream().anyMatch(child -> child.type() == BehaviorNode.Type.PATROL), "root",
				"the node 'patrol' must be a child of the root: guarded, it would leave the enemy standing");
		return checks.problems();
	}
}
