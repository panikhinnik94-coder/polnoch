package dev.polnoch.test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.enemy.BehaviorNode;
import dev.polnoch.enemy.BehaviorTree;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of the behavior trees of stage 22: the orderly's tree is read from its file, a broken tree names the
 * field, and a second enemy is put together from JSON only — the sentry of the test data pack
 * ({@code data/polnoch-test/polnoch/enemy/sentry.json} and {@code behavior_tree/sentry.json}): the orderly's numbers
 * and a tree without the grab, the lost target, the hiding spot search and the search. It checks a noise and goes
 * straight back to its post; it chases a player it spots and, out of sight, gives up at once.
 *
 * <p>Like {@link EnemyGameTests}, every test plays a round of Полигон-0 without the trial's enemies.
 */
public class BehaviorGameTests {
	/** The states of the enemies of stage 7 («слушает», «бежит от света», «бросок», «крадётся»): their own trees do them. */
	private static final Set<EnemyState> STAGE_7_STATES = EnumSet.of(EnemyState.LISTEN, EnemyState.FLEE, EnemyState.AMBUSH, EnemyState.STEAL);

	static final Identifier SENTRY = Identifier.fromNamespaceAndPath("polnoch-test", "sentry");
	private static final float WEST = 90.0F;
	private static final float NORTH = 180.0F;
	private static final float SOUTH = 0.0F;
	private static final float EAST = -90.0F;

	/** The trees from JSON: the orderly's in the order of its file, the sentry's without four leaves; broken trees. */
	@GameTest
	public void behaviorTreesFromJson(GameTestHelper helper) {
		helper.assertTrue(ContentManager.lastReport().problems().isEmpty(), "content errors: " + ContentManager.lastReport().problems());
		EnemyDefinition orderly = ContentManager.ENEMY.get(EnemyDefinition.ORDERLY).orElseThrow(() -> helper.assertionException("no orderly"));
		helper.assertValueEqual(orderly.tree(), BehaviorTree.ORDERLY, "the orderly names its tree");
		BehaviorTree tree = ContentManager.BEHAVIOR_TREE.get(BehaviorTree.ORDERLY).orElseThrow(() -> helper.assertionException("no tree of the orderly"));
		helper.assertValueEqual(tree.root().type(), BehaviorNode.Type.SELECTOR, "the root picks the first leaf that runs");
		helper.assertValueEqual(tree.leafTypes(), List.of(BehaviorNode.Type.STUNNED, BehaviorNode.Type.GRAB, BehaviorNode.Type.SPOT,
				BehaviorNode.Type.CHASE, BehaviorNode.Type.LOST, BehaviorNode.Type.HIDING_SEARCH, BehaviorNode.Type.ALERT, BehaviorNode.Type.INVESTIGATE,
				BehaviorNode.Type.SEARCH, BehaviorNode.Type.PATROL), "the leaves of the orderly");
		helper.assertValueEqual(tree.leafTypes(), BehaviorTree.FALLBACK.leafTypes(), "the fallback tree is the orderly's");

		for (EnemyState state : EnemyState.values()) {
			// The states of a host (stage 15: «гасит свет», «обход палат») and of the enemies of stage 7 are not an orderly's.
			boolean other = state == EnemyState.BREAKER || state == EnemyState.ROUND || state == EnemyState.SCATTER || STAGE_7_STATES.contains(state);
			helper.assertValueEqual(tree.serves(state), !other, "the orderly's tree does the state " + state);
		}

		BehaviorTree shelest = ContentManager.BEHAVIOR_TREE.get(Polnoch.id("shelest")).orElseThrow(() -> helper.assertionException("no tree of Доктор Шелест"));

		for (EnemyState state : EnemyState.values()) {
			helper.assertValueEqual(shelest.serves(state), state != EnemyState.SCATTER && !STAGE_7_STATES.contains(state),
					"Доктор Шелест's tree does the state " + state);
		}

		EnemyDefinition sentry = ContentManager.ENEMY.get(SENTRY).orElseThrow(() -> helper.assertionException("no sentry in the test data pack"));
		BehaviorTree sentryTree = ContentManager.BEHAVIOR_TREE.get(sentry.tree()).orElseThrow(() -> helper.assertionException("no tree " + sentry.tree()));
		helper.assertValueEqual(sentryTree.leafTypes(), List.of(BehaviorNode.Type.STUNNED, BehaviorNode.Type.SPOT, BehaviorNode.Type.CHASE,
				BehaviorNode.Type.ALERT, BehaviorNode.Type.INVESTIGATE, BehaviorNode.Type.PATROL), "the leaves of the sentry");

		for (EnemyState state : List.of(EnemyState.LOST, EnemyState.HIDING_SEARCH, EnemyState.SEARCH)) {
			helper.assertTrue(!sentryTree.serves(state), "the sentry's tree does not do " + state);
		}

		String valid = """
				{"root": {"type": "selector", "children": [{"type": "stunned"}, {"type": "spot"}, {"type": "chase"}, {"type": "patrol"}]}}
				""";
		helper.assertTrue(ContentManager.decodeText(ContentManager.BEHAVIOR_TREE, valid).problems().isEmpty(),
				"a valid tree: " + ContentManager.decodeText(ContentManager.BEHAVIOR_TREE, valid).problems());
		assertProblem(helper, valid.replace("\"spot\"", "\"spto\""), "did you mean 'spot'");
		assertProblem(helper, valid.replace(", {\"type\": \"patrol\"}", ""), "a tree needs the node 'patrol'");
		assertProblem(helper, valid.replace("{\"type\": \"patrol\"}", "{\"type\": \"patrol\"}, {\"type\": \"patrol\"}"),
				"node 'patrol' appears 2 times, at most once");
		assertProblem(helper, valid.replace("{\"type\": \"chase\"}", "{\"type\": \"chase\", \"lead_seconds\": 9}"),
				"root.children[2] (chase).lead_seconds: must be between 0 and 5");
		assertProblem(helper, valid.replace("{\"type\": \"patrol\"}", "{\"type\": \"patrol\", \"blood_range\": 3}"),
				"blood_range: is not used by node 'patrol'");
		assertProblem(helper, valid.replace("{\"type\": \"chase\"}", "{\"type\": \"chase\", \"children\": [{\"type\": \"search\"}]}"),
				"children: is not used by node 'chase'");
		assertProblem(helper, "{\"root\": {\"type\": \"patrol\"}}", "root.type: the root must be a selector or a sequence");
		assertProblem(helper, valid.replace("\"root\"", "\"rot\""), "did you mean 'root'");
		helper.succeed();
	}

	/**
	 * The sentry checks a noise like an orderly — it stops, goes to look — and then goes straight back to its post: its
	 * tree has no search. The AI overlay names the leaf that runs.
	 */
	@GameTest(maxTicks = 2400)
	public void sentryChecksAndGoesBack(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "tree_noise_a");
		Round round = start(helper, List.of(player), 4201L);
		AtomicReference<EnemyBrain> sentry = new AtomicReference<>();
		Set<EnemyState> states = EnumSet.noneOf(EnemyState.class);
		Set<BehaviorNode.Type> nodes = EnumSet.noneOf(BehaviorNode.Type.class);
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Vec3> knock = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(sentry.get()))
				.everyTick(() -> {
					if (sentry.get() != null) {
						states.add(sentry.get().state());
						sentry.get().activeNode().ifPresent(nodes::add);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					// Out of the way, out of sight: in the storage behind its closed door.
					place(player, at(round, 14, 6), SOUTH);
					sentry.set(spawnSentry(round, 8, 15, WEST));
					helper.assertValueEqual(sentry.get().kind(), SENTRY, "the sentry of the test data pack");
					helper.assertTrue(sentry.get().tree() == ContentManager.BEHAVIOR_TREE.get(SENTRY).orElseThrow(), "it runs its own tree");
					since.set(round.playTicks());
				})
				.then("at its post", () -> round.playTicks() >= since.get() + 10, () -> {
					helper.assertValueEqual(sentry.get().activeNode(), Optional.of(BehaviorNode.Type.PATROL), "the patrol leaf runs");
					EnemyDebugPayload.EnemyLine line = round.enemies().debugPayload().enemies().getFirst();
					helper.assertValueEqual(line.node(), BehaviorNode.Type.PATROL.ordinal(), "the overlay names the leaf");
					knock.set(at(round, 20, 15).add(0, 0.5, 0));
					round.noise(knock.get(), NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
					since.set(round.playTicks());
				})
				.then("it reacts", () -> sentry.get().state() == EnemyState.ALERT || sentry.get().state() == EnemyState.INVESTIGATE, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 5, "reacts at once");
				})
				.then("at the noise", () -> horizontal(sentry.get().mob().position(), knock.get()) < 2.5, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 200, "got there in time");
				})
				.then("back on its round", () -> sentry.get().state() == EnemyState.PATROL, () -> {
					helper.assertTrue(states.contains(EnemyState.INVESTIGATE), "it checked the noise: " + states);
					helper.assertTrue(!states.contains(EnemyState.SEARCH), "no search in its tree: " + states);
					helper.assertTrue(nodes.contains(BehaviorNode.Type.INVESTIGATE) && !nodes.contains(BehaviorNode.Type.SEARCH), "leaves that ran: " + nodes);
					since.set(round.playTicks());
				})
				.then("back at its post", () -> horizontal(sentry.get().mob().position(), at(round, 8, 15)) < 1.0, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 300, "walked back in time");
					helper.assertValueEqual(round.enemies().detections(), 0, "nobody was seen");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The sentry spots a player walking in full light and chases them; out of sight it gives up after
	 * {@code memory.chase_seconds} and goes back to its post — no lost target, no hiding spots, no search in its tree.
	 */
	@GameTest(maxTicks = 2400)
	public void sentryGivesUpAtOnce(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "tree_chase_a");
		Round round = start(helper, List.of(player), 4202L);
		AtomicReference<EnemyBrain> sentry = new AtomicReference<>();
		Set<EnemyState> states = EnumSet.noneOf(EnemyState.class);
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicInteger gone = new AtomicInteger(-1);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(sentry.get()))
				.everyTick(() -> {
					if (walking.get()) {
						direction.set(-direction.get());
						player.setOnGround(true);
						player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());
					}

					if (sentry.get() != null) {
						states.add(sentry.get().state());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 12, 15), EAST);
					round.level().setBlockAndUpdate(round.toWorld(new BlockPos(12, 1, 15)), Blocks.LIGHT.defaultBlockState());
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("lit", () -> round.playTicks() >= since.get() + 3 && round.participant(player.getUUID()).orElseThrow().concealment().exposure().light() == 15,
						() -> sentry.set(spawnSentry(round, 20, 15, WEST)))
				.then("spotted", () -> sentry.get().state() == EnemyState.CHASE, () -> {
					helper.assertValueEqual(sentry.get().activeNode(), Optional.of(BehaviorNode.Type.CHASE), "the chase leaf runs");
					helper.assertValueEqual(round.enemies().detections(), 1, "one detection");
					// Gone without a sound: behind the card reader door of the control room.
					walking.set(false);
					place(player, at(round, 3, 27), NORTH);
					gone.set(round.playTicks());
				})
				.then("gave up", () -> sentry.get().state() == EnemyState.PATROL, () -> {
					int took = round.playTicks() - gone.get();
					helper.assertTrue(took >= 45 && took <= 60, "gave up after 2.5 s out of sight, took " + took + " ticks");
					helper.assertTrue(states.contains(EnemyState.CHASE) && !states.contains(EnemyState.LOST) && !states.contains(EnemyState.HIDING_SEARCH)
							&& !states.contains(EnemyState.SEARCH), "only the states of its tree: " + states);
					helper.assertTrue(sentry.get().target().isEmpty(), "no target");
					helper.assertValueEqual(sentry.get().grabsMade(), 0, "no grab in its tree");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, long seed) {
		TrialManager manager = TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));

		try {
			return manager.start(PolygonZero.ID, players, RoundOptions.instant(seed));
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + PolygonZero.ID + ": " + e.getMessage());
		}
	}

	/** The sentry at map column (x, z) of Полигон-0, looking along {@code yaw}; its route is that one point: its post. */
	private static EnemyBrain spawnSentry(Round round, int x, int z, float yaw) {
		List<BlockPos> post = new ArrayList<>(List.of(round.toWorld(new BlockPos(x, 1, z))));
		return round.enemies().spawn(SENTRY, post, at(round, x, z), yaw).orElseThrow(() -> new IllegalStateException("the sentry did not appear"));
	}

	private static void place(ServerPlayer player, Vec3 pos, float yaw) {
		player.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
	}

	private static Vec3 at(Round round, int x, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
	}

	private static double horizontal(Vec3 a, Vec3 b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}

	private static String describe(EnemyBrain brain) {
		return brain == null ? "(no enemy)" : brain.state() + "/" + brain.activity() + " node " + brain.activeNode() + " at " + brain.mob().position()
				+ " target " + brain.target() + " interest " + brain.interest();
	}

	private static void assertProblem(GameTestHelper helper, String json, String expected) {
		List<String> problems = ContentManager.decodeText(ContentManager.BEHAVIOR_TREE, json).problems();
		helper.assertTrue(problems.stream().anyMatch(problem -> problem.contains(expected)), "expected a problem with '" + expected + "', got " + problems);
	}
}
