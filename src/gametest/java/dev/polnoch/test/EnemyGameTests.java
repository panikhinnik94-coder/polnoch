package dev.polnoch.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.body.HealthStage;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyActivity;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.enemy.HidingSpot;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.net.WatchersPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.StealthState;
import dev.polnoch.trap.TrapKind;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of stage 4, the enemies' AI: what an orderly sees and does not see (the cone, walls, light,
 * crouching in the dark), what it hears, its states from patrol to the hiding spot search, its paths and doors, the chase
 * with a lead, grabs, throws and hits, breaking free, a bottle that draws it away, the alarm and shared search points,
 * the definition in JSON, the commands and the debug overlay.
 *
 * <p>Every test runs a round of Полигон-0 with {@link RoundOptions#instant} (no enemies of the trial) and spawns its own
 * enemies where it needs them. Rounds wait for a free pavilion while other tests use them, so the limits are generous.
 * Directions: yaw 0 looks south (+z), 90 west (−x), 180 north, −90 east.
 */
public class EnemyGameTests {
	private static final float SOUTH = 0.0F;
	private static final float WEST = 90.0F;
	private static final float NORTH = 180.0F;
	private static final float EAST = -90.0F;

	/** «Замечает на свету»: a player walking in full light 8 blocks in front of an orderly is spotted in about a second. */
	@GameTest(maxTicks = 2400)
	public void spotsPlayerInLight(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_light_a");
		Round round = start(helper, List.of(player), 4001L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player))
				.everyTick(() -> wobble(player, walking, direction))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 12, 15), EAST);
					light(round, 12, 15);
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("lit", () -> round.playTicks() >= since.get() + 3 && concealment(round, player).exposure().light() == 15, () -> {
					helper.assertTrue(concealment(round, player).exposure().value() > 0.99, "walking in full light: visibility 1");
					helper.assertValueEqual(hunted(player), StealthState.HUNT_NONE, "stage 9: nobody hunts the player yet");
					noises.set((int) round.noiseCount());
					enemy.set(spawn(round, 20, 15, WEST));
					since.set(round.playTicks());
				})
				.then("spotted", () -> enemy.get().state() == EnemyState.CHASE, () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= 8 && took <= 50, "spotted in full light at 8 blocks in about a second, took " + took + " ticks");
					helper.assertTrue(enemy.get().target().map(player.getUUID()::equals).orElse(false), "the target is the player");
					helper.assertValueEqual(round.enemies().detections(), 1, "one detection");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.SHOUT),
							"the orderly shouted the alarm");
					helper.assertTrue(enemy.get().awareness(player.getUUID()) >= 1.0, "fully aware");
					// Stage 11: the «eyes» around the crosshair: the orderly hunts the player, at full awareness.
					WatchersPayload watchers = round.watchers(SliceGameTests.participant(round, player));
					helper.assertValueEqual(watchers.watchers(), List.of(new WatchersPayload.Watcher(enemy.get().mob().getId(), 100, WatchersPayload.HUNTS)),
							"the one who hunts the player is on their HUD");
				})
				// Stage 9: the player's client is told it is hunted (the picture closes in).
				.then("the player knows", () -> hunted(player) == StealthState.HUNT_CHASE, () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(enemy.get().mob().isRemoved(), "the round removed its enemy");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * v0.5.2, the playtest of v0.5.1 («враги нападают даже на спектатора»): a player an operator switched to the game's own
	 * spectator or creative mode — their role still «цел» — is out of the enemies' reach. An orderly an arm's length away
	 * in full light does not notice them and never swings, a loud noise of theirs is not heard, a bear trap under them does
	 * not shut. Back in adventure mode on the same spot, the trap shuts and the same orderly hunts them: the test would see
	 * an attack.
	 */
	@GameTest(maxTicks = 2400)
	public void leavesSpectatorsAlone(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_ghost_a");
		Round round = start(helper, List.of(player), 4021L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " mode " + player.gameMode() + " caught "
						+ round.traps().caught(player.getUUID()).isPresent())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					light(round, 12, 15);
					// As «/gamemode spectator» does: the round is not asked, the role stays «цел».
					player.setGameMode(GameType.SPECTATOR);
					place(player, at(round, 12, 15), EAST);
					// A post an arm's length east, facing the player; held to it, it still sees, thinks and swings.
					enemy.set(spawn(round, 13, 15, WEST));
					enemy.get().immobilize(2000);
					since.set(round.playTicks());
				})
				.then("a spectator at arm's length", () -> round.playTicks() >= since.get() + 60, () -> {
					unnoticed(helper, round, enemy.get(), player, "spectator");
					round.noise(at(round, 14, 15).add(0.0, 0.5, 0.0), NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
					since.set(round.playTicks());
				})
				.then("a spectator's noise", () -> round.playTicks() >= since.get() + 20, () -> {
					helper.assertTrue(enemy.get().interest().isEmpty() && !enemy.get().state().alerted(),
							"a spectator's noise is not heard: " + enemy.get().state());
					player.setGameMode(GameType.CREATIVE);
					place(player, at(round, 12, 15), EAST);
					since.set(round.playTicks());
				})
				.then("creative at arm's length", () -> round.playTicks() >= since.get() + 60, () -> {
					unnoticed(helper, round, enemy.get(), player, "creative");
					BlockPos trap = round.toWorld(new BlockPos(11, 1, 15));
					helper.assertTrue(round.traps().setAt(TrapKind.BEAR_TRAP, trap, Direction.NORTH, Optional.empty()).isPresent(), "a bear trap is set");
					player.setGameMode(GameType.SPECTATOR);
					place(player, at(round, 11, 15), EAST);
					since.set(round.playTicks());
				})
				.then("a spectator on a bear trap", () -> round.playTicks() >= since.get() + 20, () -> {
					helper.assertTrue(round.traps().caught(player.getUUID()).isEmpty(), "the trap does not shut on a spectator");
					unnoticed(helper, round, enemy.get(), player, "spectator");
					player.setGameMode(GameType.ADVENTURE);
					place(player, at(round, 11, 15), EAST);
					since.set(round.playTicks());
				})
				.then("caught when back", () -> round.traps().caught(player.getUUID()).isPresent(), () -> {
				})
				.then("hunted when back", () -> enemy.get().state() == EnemyState.CHASE && enemy.get().target().map(player.getUUID()::equals).orElse(false),
						() -> {
							helper.assertTrue(round.playTicks() - since.get() <= 200, "the same orderly hunts the player once back in adventure mode, took "
									+ (round.playTicks() - since.get()) + " ticks");
							round.finish(RoundOutcome.ABORTED);
						})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** v0.5.2: the enemy left the player alone — no target, not a trace of awareness, never held, still «цел». */
	private static void unnoticed(GameTestHelper helper, Round round, EnemyBrain enemy, ServerPlayer player, String mode) {
		helper.assertTrue(enemy.target().isEmpty(), "no target with the player in " + mode + " mode");
		helper.assertValueEqual(enemy.awareness(player.getUUID()), 0.0, "not noticed at all in " + mode + " mode");
		helper.assertTrue(!round.enemies().grabbed(player.getUUID()), "not held in " + mode + " mode");
		helper.assertValueEqual(enemy.grabsMade(), 0, "no grab in " + mode + " mode");
		helper.assertValueEqual(SliceGameTests.participant(round, player).role(), PlayerRole.INTACT, "still «цел» in " + mode + " mode");
	}

	/** Stage 9: whether an enemy hunts the player, as their client is told. */
	private static int hunted(ServerPlayer player) {
		StealthState state = player.getAttached(PolnochAttachments.STEALTH);
		return state == null ? -1 : state.hunted();
	}

	/**
	 * «Не замечает присевшего в темноте за 8 блоков»: crouching in the dark loading bay, the player is seen from 4.2 blocks
	 * at most; an orderly 8 blocks away looking right at them notices nothing in 5 seconds. Standing up and walking in the
	 * same dark (8.4 blocks) they are noticed.
	 */
	@GameTest(maxTicks = 2400)
	public void missesCrouchingPlayerInDark(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_dark_a");
		Round round = start(helper, List.of(player), 4002L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Double> highest = new AtomicReference<>(0.0);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " " + concealment(round, player).exposure())
				.everyTick(() -> {
					wobble(player, walking, direction);

					if (enemy.get() != null && player.isShiftKeyDown()) {
						highest.set(Math.max(highest.get(), enemy.get().awareness(player.getUUID())));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 30, 26), NORTH);
					player.setShiftKeyDown(true);
					since.set(round.playTicks());
				})
				.then("crouching in the dark", () -> round.playTicks() >= since.get() + 5, () -> {
					helper.assertTrue(concealment(round, player).exposure().light() <= round.balance().visibility().darkLightThreshold(),
							"the dock is dark: " + concealment(round, player).exposure());
					helper.assertTrue(concealment(round, player).exposure().range(round.balance()) < 4.3, "seen from 4.2 blocks at most");
					enemy.set(spawn(round, 30, 18, SOUTH));
					since.set(round.playTicks());
				})
				.then("five seconds", () -> round.playTicks() >= since.get() + 100, () -> {
					helper.assertValueEqual(highest.get(), 0.0, "never noticed at all");
					helper.assertValueEqual(enemy.get().state(), EnemyState.PATROL, "still at its post");
					helper.assertValueEqual(round.enemies().detections(), 0, "no detection");
					helper.assertTrue(enemy.get().mob().position().distanceTo(at(round, 30, 18)) < 0.5, "it did not move");
					// The same place, standing up and walking: seen from 8.4 blocks.
					player.setShiftKeyDown(false);
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("noticed standing", () -> enemy.get().awareness(player.getUUID()) > 0.0, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 40, "standing and walking in the dark at 8 blocks is noticed");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Идёт на шум»: a quiet step behind a wall goes unheard; a loud knock 12 blocks down the corridor stops the orderly,
	 * turns its head and sends it there, though it never saw anyone.
	 */
	@GameTest(maxTicks = 2400)
	public void goesToNoise(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_noise_a");
		Round round = start(helper, List.of(player), 4003L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Vec3> knock = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					// Out of the way, out of sight: in the storage behind its closed door.
					place(player, at(round, 14, 6), SOUTH);
					enemy.set(spawn(round, 8, 15, WEST));
					since.set(round.playTicks());
				})
				.then("settled", () -> round.playTicks() >= since.get() + 5, () -> {
					round.noise(at(round, 8, 10).add(0, 0.1, 0), NoiseKind.CROUCH_STEP, 2.0, Optional.of(player.getUUID()));
					since.set(round.playTicks());
				})
				.then("a quiet step behind the wall", () -> round.playTicks() >= since.get() + 20, () -> {
					helper.assertValueEqual(enemy.get().state(), EnemyState.PATROL, "a crouching step behind a wall is not heard");
					helper.assertTrue(enemy.get().interest().isEmpty(), "nothing to look at");
					knock.set(at(round, 20, 15).add(0, 0.5, 0));
					round.noise(knock.get(), NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
					since.set(round.playTicks());
				})
				.then("it reacts", () -> enemy.get().state() == EnemyState.ALERT || enemy.get().state() == EnemyState.INVESTIGATE, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 5, "reacts at once");
					helper.assertTrue(enemy.get().interest().map(point -> point.distanceTo(knock.get()) < 0.1).orElse(false), "interested in the knock");
				})
				.then("head turned", () -> Math.abs(wrap(enemy.get().mob().getYHeadRot() - EAST)) < 45.0, () -> {
				})
				.then("at the noise", () -> horizontal(enemy.get().mob().position(), knock.get()) < 2.5, () -> {
					helper.assertTrue(enemy.get().state() == EnemyState.INVESTIGATE || enemy.get().state() == EnemyState.SEARCH,
							"checking where the noise was: " + enemy.get().state());
					helper.assertValueEqual(round.enemies().detections(), 0, "nobody was seen");
					helper.assertTrue(round.playTicks() - since.get() <= 200, "got there in time");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** The state of one enemy's arc of «глаза» on the player's HUD (−1: it is not there). */
	private static int watcherState(Round round, ServerPlayer player, EnemyBrain enemy) {
		return round.watchers(SliceGameTests.participant(round, player)).watchers().stream().filter(watcher -> watcher.entity() == enemy.mob().getId())
				.mapToInt(WatchersPayload.Watcher::state).findFirst().orElse(-1);
	}

	/**
	 * «Проверяет шкаф, в который при нём залезли»: the player gets into a locker in front of an orderly; it marks the
	 * locker as the one it saw, goes straight to it, opens it, finds the player (+50 %) and pulls them out into its grip.
	 */
	@GameTest(maxTicks = 2400)
	public void checksLockerSeenEntering(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_locker_a");
		Round round = start(helper, List.of(player), 4004L);
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean opened = new AtomicBoolean();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " hiding " + concealment(round, player).hiding())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}

					if (concealment(round, player).hiding() == HidingKind.LOCKER && round.level().getBlockState(locker(round)).getValue(DoorBlock.OPEN)) {
						opened.set(true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.enemies().forceRolls(0.0);
					light(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z + 1);
					place(player, at(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z + 1), NORTH);
					enemy.set(spawn(round, PolygonZero.LOCKER_X, 9, NORTH));
					holding.set(new InteractionTarget.OfBlock(locker(round).above()));
				})
				.then("shut in", () -> concealment(round, player).hiding() == HidingKind.LOCKER, () -> {
					holding.set(null);
					interactions.release(player);
				})
				.then("seen getting in", () -> enemy.get().state() == EnemyState.HIDING_SEARCH, () -> {
					helper.assertTrue(concealment(round, player).seenEntering(), "the orderly saw the player get in");
					// v0.6.2 (Issue #22): it does not see them in there, but it knows the very locker: the «eyes» stay red.
					helper.assertTrue(enemy.get().knowsWhere(player.getUUID()), "it knows where the player is");
					helper.assertValueEqual(round.watchers(SliceGameTests.participant(round, player)).watchers(),
							List.of(new WatchersPayload.Watcher(enemy.get().mob().getId(), 100, WatchersPayload.HUNTS)), "red: it comes for this locker");
					helper.assertTrue(enemy.get().certainSpot().map(spot -> spot.spot().equals(locker(round))).orElse(false),
							"it goes to that locker for sure: " + enemy.get().certainSpot());
					helper.assertTrue(enemy.get().plan().getFirst().spot().equals(locker(round)), "that locker first");
					helper.assertTrue(Math.abs(round.senses().findChance(player, false) - 0.75) < 1e-6, "a search finds them with 25 + 50 percent");
				})
				.then("pulled out", () -> concealment(round, player).hiding() == HidingKind.NONE, () -> {
					helper.assertTrue(opened.get(), "it opened the locker");
					helper.assertTrue(enemy.get().checkedSpots().getFirst().equals(locker(round)), "the first spot it looked into: " + enemy.get().checkedSpots());
					helper.assertTrue(round.enemies().grabbed(player.getUUID()), "pulled out into its grip");
					helper.assertTrue(player.getAttached(PolnochAttachments.BODY).grabbed(), "the body shows the grip");
					helper.assertValueEqual(player.getAttached(PolnochAttachments.BODY).grabbedBy(), enemy.get().mob().getId(), "held by that orderly");
					helper.assertTrue(!round.senses().occupied(locker(round)), "the locker is free");
					helper.assertValueEqual(enemy.get().mob().gestures(EnemyGesture.PULL), 1, "stage 8: the pull out was played");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Теряет цель за 10 с вне видимости»: spotted, the player vanishes behind the locked control room door without a
	 * sound. The chase turns into a hunt for the last known place after 2.5 s, and the target is lost 10 s after the
	 * orderly last saw them; then it searches.
	 */
	@GameTest(maxTicks = 2400)
	public void losesTargetAfterTenSeconds(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_lose_a");
		Round round = start(helper, List.of(player), 4005L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicInteger gone = new AtomicInteger(-1);
		AtomicInteger lostAt = new AtomicInteger(-1);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player))
				.everyTick(() -> {
					wobble(player, walking, direction);

					if (enemy.get() != null && gone.get() >= 0 && lostAt.get() < 0 && enemy.get().state() == EnemyState.LOST) {
						lostAt.set(round.playTicks());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 12, 15), EAST);
					light(round, 12, 15);
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("lit", () -> round.playTicks() >= since.get() + 3 && concealment(round, player).exposure().light() == 15, () -> {
					enemy.set(spawn(round, 20, 15, WEST));
				})
				.then("spotted", () -> enemy.get().state() == EnemyState.CHASE, () -> {
					// Gone without a sound: behind the card reader door of the control room, which an orderly cannot pass.
					walking.set(false);
					place(player, at(round, 3, 27), NORTH);
					gone.set(round.playTicks());
				})
				.then("out of sight", () -> round.playTicks() >= gone.get() + 2, () -> {
					helper.assertTrue(!enemy.get().sees(player.getUUID()), "the player is out of sight");
					helper.assertTrue(enemy.get().target().isPresent(), "still hunting");
					// v0.6.2 (Issue #22): a moment out of sight is not a lost chase — a corner breaks the sight, not the chase.
					helper.assertTrue(enemy.get().knowsWhere(player.getUUID()), "a moment after the last sight it still knows");
					helper.assertValueEqual(watcherState(round, player, enemy.get()), WatchersPayload.HUNTS, "still red for a moment");
				})
				.then("a second out of sight", () -> round.playTicks() >= gone.get() + 20 + 1, () -> {
					// The chase goes on to where the player vanished, but the orderly no longer knows where they are: the
					// «eyes» are hollow, the picture closes in as for a search, not a chase.
					helper.assertValueEqual(enemy.get().state(), EnemyState.CHASE, "still running to where the player vanished");
					helper.assertTrue(!enemy.get().knowsWhere(player.getUUID()), "it no longer knows where the player is");
					helper.assertValueEqual(watcherState(round, player, enemy.get()), WatchersPayload.SEARCHES, "the arc is hollow, not red");
					helper.assertValueEqual(round.hunted(player), StealthState.HUNT_SEARCH, "the picture: a search, not a chase");
				})
				.then("still hunting at 9.5 s", () -> round.playTicks() >= gone.get() + 190, () -> {
					helper.assertTrue(enemy.get().target().isPresent(), "the target is not lost before 10 s: " + enemy.get().state());
					helper.assertTrue(lostAt.get() >= 0, "the chase became a hunt for the last known place");
					int after = lostAt.get() - gone.get();
					helper.assertTrue(after >= 45 && after <= 60, "after 2.5 s out of sight, took " + after + " ticks");
					helper.assertValueEqual(watcherState(round, player, enemy.get()), WatchersPayload.SEARCHES, "it searches: hollow");
					WatchersPayload.Watcher watcher = round.watchers(SliceGameTests.participant(round, player)).watchers().getFirst();
					helper.assertTrue(watcher.awareness() < 100, "what it still remembers of the player, not «spotted»: " + watcher);
				})
				.then("target lost", () -> enemy.get().target().isEmpty(), () -> {
					int took = round.playTicks() - gone.get();
					helper.assertTrue(took >= 195 && took <= 215, "lost 10 s after the last sight, took " + took + " ticks");
					helper.assertTrue(enemy.get().state() == EnemyState.HIDING_SEARCH || enemy.get().state() == EnemyState.SEARCH,
							"it searches: " + enemy.get().state());
					helper.assertValueEqual(round.role(player.getUUID()).orElseThrow(), PlayerRole.INTACT, "the player was never touched");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The cone of sight and walls: a lit player three blocks behind an orderly and another one behind a wall are not seen;
	 * one who steps right up behind it (within 1.5 blocks) is noticed, and it turns round.
	 */
	@GameTest(maxTicks = 2400)
	public void seesInItsConeOnly(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer behind = TestPlayers.join(server, "ai_cone_a");
		ServerPlayer walled = TestPlayers.join(server, "ai_cone_b");
		Round round = start(helper, List.of(behind, walled), 4006L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), behind))
				// Only the one behind the wall walks: steps three blocks behind the orderly would be heard (and should be).
				.everyTick(() -> wobble(walled, walking, direction))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(behind);
					TestPlayers.acceptTeleport(walled);
					place(behind, at(round, 19, 15), WEST);
					light(round, 19, 15);
					// In the spawn room, ahead of the orderly and well inside its cone, but behind the room's wall.
					place(walled, at(round, 8, 11), NORTH);
					light(round, 8, 11);
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("lit", () -> round.playTicks() >= since.get() + 3 && concealment(round, behind).exposure().light() == 15
						&& concealment(round, walled).exposure().light() == 15, () -> {
					enemy.set(spawn(round, 16, 15, WEST));
					since.set(round.playTicks());
				})
				.then("three seconds", () -> round.playTicks() >= since.get() + 60, () -> {
					helper.assertValueEqual(enemy.get().awareness(behind.getUUID()), 0.0, "three blocks behind it: not seen");
					helper.assertValueEqual(enemy.get().awareness(walled.getUUID()), 0.0, "ahead but behind the spawn room wall: not seen");
					helper.assertValueEqual(enemy.get().state(), EnemyState.PATROL, "nothing happened");
					// Right up behind it.
					place(behind, at(round, 17, 15).add(0.2, 0, 0), WEST);
					light(round, 17, 15);
					since.set(round.playTicks());
				})
				.then("felt behind it", () -> enemy.get().awareness(behind.getUUID()) > 0.0, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 10, "noticed within 1.5 blocks whatever the direction");
				})
				.then("turned round", () -> Math.abs(wrap(enemy.get().mob().getYHeadRot() - EAST)) < 60.0, () -> {
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, behind);
					TestPlayers.leave(server, walled);
				})
				.start();
	}

	/**
	 * A patrol route: from the corridor into the storage through its closed door, which the orderly opens by hand —
	 * quietly (a door noise, no slam), taking a moment.
	 */
	@GameTest(maxTicks = 2400)
	public void patrolsAndOpensDoors(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_patrol_a");
		Round round = start(helper, List.of(player), 4007L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean opening = new AtomicBoolean();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " door " + Doors.opening(round.level(), object(round, "door_storage")))
				.everyTick(() -> {
					if (enemy.get() != null && enemy.get().activity() == EnemyActivity.OPEN_DOOR) {
						opening.set(true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 3, 27), NORTH);
					helper.assertValueEqual(Doors.opening(round.level(), object(round, "door_storage")).orElseThrow(), DoorOpening.CLOSED, "the storage door is shut");
					noises.set((int) round.noiseCount());
					enemy.set(spawn(round, 20, 15, WEST, new int[] {20, 15}, new int[] {16, 6}));
					since.set(round.playTicks());
				})
				.then("in the storage", () -> enemy.get().mob().getZ() < round.toWorld(new BlockPos(0, 1, 10)).getZ(), () -> {
					helper.assertValueEqual(Doors.opening(round.level(), object(round, "door_storage")).orElseThrow(), DoorOpening.OPEN, "it opened the door");
					helper.assertTrue(opening.get(), "it stopped to open the door");
					List<Noise> made = round.noisesSince(noises.get());
					helper.assertTrue(made.stream().anyMatch(noise -> noise.kind() == NoiseKind.DOOR), "a quiet door noise: " + made);
					helper.assertTrue(made.stream().noneMatch(noise -> noise.kind() == NoiseKind.DOOR_SLAM), "no slam on a patrol: " + made);
					helper.assertValueEqual(enemy.get().state(), EnemyState.PATROL, "patrolling");
					helper.assertTrue(round.playTicks() - since.get() <= 300, "it got there");
				})
				.then("at the route point", () -> horizontal(enemy.get().mob().position(), at(round, 16, 6)) < 1.0, () -> {
				})
				.then("looks around", () -> enemy.get().activity() == EnemyActivity.LOOK_AROUND, () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * Paths of Полигон-0: the barricade and the duct cut the corridor for an orderly, so from one half to the other it
	 * goes through the loading bay; the control room (card reader) is closed to it; the boarded radio room opens only to
	 * a hunting orderly, which breaks the boards.
	 */
	@GameTest(maxTicks = 1200)
	public void pathsKnowDoorsAndDucts(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_paths_a");
		Round round = start(helper, List.of(player), 4008L);

		new Scenario(helper)
				.diagnostics(round::toString)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 3, 5), SOUTH);
					EnemyPaths calm = round.enemies().paths(false);
					BlockPos duct = round.toWorld(new BlockPos(PolygonZero.BARRIER_X, 1, 16));
					helper.assertTrue(Double.isNaN(calm.height(duct)), "nobody of an orderly's height stands in the duct");
					helper.assertTrue(Double.isNaN(calm.height(round.toWorld(new BlockPos(PolygonZero.BARRIER_X, 1, 14)))), "nor on the barricade");
					helper.assertTrue(!Double.isNaN(calm.height(round.toWorld(new BlockPos(20, 1, 15)))), "the corridor floor is fine");

					List<EnemyPaths.Waypoint> across = calm.find(cell(round, 20, 15), cell(round, 28, 15), 0, false).orElseThrow(() ->
							helper.assertionException("no way from one half of the corridor to the other"));
					helper.assertTrue(across.stream().anyMatch(point -> point.cell().getZ() >= round.toWorld(new BlockPos(0, 1, 18)).getZ()),
							"the way goes through the loading bay: " + across);
					helper.assertTrue(across.stream().anyMatch(point -> object(round, "door_bay").equals(point.door())), "and opens the bay door on the way");
					helper.assertTrue(length(across) > 14.0, "a long way round (8 blocks straight): " + length(across));

					helper.assertTrue(calm.find(cell(round, 6, 15), cell(round, 5, 24), 0, false).isEmpty(), "the control room is closed (card reader)");
					helper.assertTrue(round.enemies().paths(true).find(cell(round, 6, 15), cell(round, 5, 24), 0, false).isEmpty(),
							"even to a hunting orderly");
					helper.assertTrue(calm.find(cell(round, 36, 15), cell(round, 39, 6), 0, false).isEmpty(), "the boarded radio room is closed on a patrol");
					List<EnemyPaths.Waypoint> radio = round.enemies().paths(true).find(cell(round, 36, 15), cell(round, 39, 6), 0, false)
							.orElseThrow(() -> helper.assertionException("a hunting orderly breaks into the radio room"));
					helper.assertTrue(radio.stream().anyMatch(point -> object(round, "door_radio").equals(point.door())), "through the boarded door");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «Погоня с упреждением»: chasing a player who runs along the corridor, the orderly heads for where they will be. */
	@GameTest(maxTicks = 2400)
	public void chasesWithLead(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_lead_a");
		Round round = start(helper, List.of(player), 4009L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicBoolean running = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Double> bestLead = new AtomicReference<>(Double.NEGATIVE_INFINITY);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " aim " + enemy.get().aim() + " lead " + bestLead.get())
				.everyTick(() -> {
					wobble(player, walking, direction);

					if (running.get() && player.getX() < round.toWorld(new BlockPos(22, 1, 15)).getX()) {
						player.setOnGround(true);
						player.setPos(player.getX() + 0.2, player.getY(), player.getZ());
						enemy.get().aim().ifPresent(aim -> bestLead.set(Math.max(bestLead.get(), aim.x - player.getX())));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 14, 15), EAST);
					light(round, 14, 15);
					walking.set(true);
					enemy.set(spawn(round, 7, 15, EAST));
				})
				.then("spotted", () -> enemy.get().state() == EnemyState.CHASE, () -> {
					walking.set(false);
					running.set(true);
					since.set(round.playTicks());
				})
				.then("ran", () -> round.playTicks() >= since.get() + 25, () -> {
					helper.assertTrue(bestLead.get() >= 1.0, "it aimed at least a block ahead of the runner, best " + bestLead.get());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * Attacks: the first contact is a grab — the player is held in front of the orderly and cannot walk away; without a
	 * struggle they are thrown after 3 s (−35 %: wounded). Then hits (−35 %: badly wounded, then down). An unconscious
	 * player is left alone.
	 */
	@GameTest(maxTicks = 2400)
	public void grabsThrowsAndHits(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_grab_a");
		// A teammate on their feet far away: with everyone down the round would put the unconscious out after 3 s.
		ServerPlayer teammate = TestPlayers.join(server, "ai_grab_b");
		Round round = start(helper, List.of(player, teammate), 4010L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " health " + player.getHealth())
				.everyTick(() -> wobble(player, walking, direction))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(teammate);
					place(teammate, at(round, 3, 27), NORTH);
					place(player, at(round, 13, 15), EAST);
					light(round, 13, 15);
					walking.set(true);
					enemy.set(spawn(round, 16, 15, WEST));
				})
				.then("grabbed", () -> round.enemies().grabbed(player.getUUID()), () -> {
					walking.set(false);
					helper.assertValueEqual(enemy.get().state(), EnemyState.CHASE, "chasing");
					helper.assertValueEqual(enemy.get().grabsMade(), 1, "the first contact is a grab");
					helper.assertTrue(body(round, player).grabbed(), "held");
					helper.assertTrue(player.position().distanceTo(enemy.get().mob().position()) < 1.3, "held in front of it");
					helper.assertTrue(enemy.get().mob().gestures(EnemyGesture.ATTACK) >= 1, "stage 8: every client saw the swing of the grab");
					// Trying to walk away.
					player.setPos(player.getX() - 3.0, player.getY(), player.getZ());
					since.set(round.playTicks());
				})
				.then("held back", () -> round.playTicks() >= since.get() + 2, () -> {
					helper.assertTrue(player.position().distanceTo(enemy.get().mob().position()) < 1.3, "pulled back in front of it: " + player.position());
					helper.assertValueEqual(enemy.get().activity(), EnemyActivity.GRAB, "it holds the player");
					helper.assertValueEqual(enemy.get().mob().animationActivity(), EnemyActivity.GRAB, "stage 8: the clients see it hold the player");
					helper.assertValueEqual(enemy.get().mob().animationState(), EnemyState.CHASE, "stage 8: the clients see the chase");
					helper.assertValueEqual(enemy.get().mob().gestures(EnemyGesture.THROW), 0, "no throw yet");
				})
				.then("thrown", () -> !round.enemies().grabbed(player.getUUID()), () -> {
					int held = round.playTicks() - since.get();
					helper.assertTrue(held >= 55 && held <= 62, "held for 3 s, took " + held);
					helper.assertValueEqual(body(round, player).stage(), HealthStage.WOUNDED, "thrown: wounded");
					helper.assertTrue(Math.abs(player.getHealth() / player.getMaxHealth() - 0.65) < 0.02, "35 percent off: " + player.getHealth());
					helper.assertTrue(!body(round, player).grabbed(), "let go");
					helper.assertValueEqual(enemy.get().mob().gestures(EnemyGesture.THROW), 1, "stage 8: the throw was played, once");
				})
				.then("hit", () -> enemy.get().hits() >= 1, () -> {
					helper.assertValueEqual(body(round, player).stage(), HealthStage.BADLY_WOUNDED, "a hit: badly wounded");
					helper.assertTrue(enemy.get().mob().gestures(EnemyGesture.ATTACK) >= 2, "stage 8: the swing of the hit too");
				})
				.then("down", () -> body(round, player).stage() == HealthStage.DOWNED, () -> since.set(round.playTicks()))
				.then("left alone", () -> round.playTicks() >= since.get() + 60, () -> {
					helper.assertValueEqual(round.role(player.getUUID()).orElseThrow(), PlayerRole.DOWNED, "unconscious, not out: it does not finish them off");
					helper.assertTrue(enemy.get().state() != EnemyState.CHASE, "no longer chasing: " + enemy.get().state());
					helper.assertTrue(enemy.get().target().isEmpty(), "no target");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, teammate);
				})
				.start();
	}

	/** «Вырваться»: a grabbed player who presses jump fast enough breaks free unhurt and leaves the orderly stunned for 2 s. */
	@GameTest(maxTicks = 2400)
	public void breaksFreeAndStuns(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_free_a");
		Round round = start(helper, List.of(player), 4011L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicBoolean struggling = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicInteger presses = new AtomicInteger();
		AtomicInteger pressedOn = new AtomicInteger(-1);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " struggle " + round.enemies().struggleProgress(player.getUUID())
						+ " presses " + presses.get())
				.everyTick(() -> {
					wobble(player, walking, direction);

					// One press per tick of the round (the test framework may run several of its ticks in one).
					if (struggling.get() && round.enemies().grabbed(player.getUUID()) && pressedOn.get() != round.playTicks()) {
						pressedOn.set(round.playTicks());
						round.enemies().struggle(player);
						presses.incrementAndGet();
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 13, 15), EAST);
					light(round, 13, 15);
					walking.set(true);
					enemy.set(spawn(round, 16, 15, WEST));
				})
				.then("grabbed", () -> round.enemies().grabbed(player.getUUID()), () -> {
					walking.set(false);
					struggling.set(true);
					since.set(round.playTicks());
				})
				.then("broke free", () -> !round.enemies().grabbed(player.getUUID()), () -> {
					struggling.set(false);
					helper.assertTrue(presses.get() >= 6 && presses.get() <= 8, "7 presses of 15 percent free the player: " + presses.get());
					helper.assertTrue(round.playTicks() - since.get() < 20, "long before the throw");
					helper.assertValueEqual(body(round, player).stage(), HealthStage.INTACT, "unhurt");
					helper.assertTrue(enemy.get().stunned(), "the orderly is stunned");
					helper.assertValueEqual(player.getAttached(PolnochAttachments.BODY).grabbedBy(), -1, "the client is told");
					since.set(round.playTicks());
					// Run: out of its sight at once.
					place(player, at(round, 3, 27), NORTH);
				})
				.then("stunned", () -> round.playTicks() >= since.get() + 2, () -> {
					helper.assertValueEqual(enemy.get().activity(), EnemyActivity.STUNNED, "dazed");
				})
				.then("comes to", () -> !enemy.get().stunned(), () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= 38 && took <= 42, "stunned for 2 s, took " + took);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The respite (the first playtest of v0.1.0: several orderlies held a player in turns, and there was nothing to do
	 * about it). Two orderlies come at one player from both sides: only one of them swings at a time, and one grab is
	 * all they get — whoever was grabbed and got away is not grabbed again for 8 s and not hit for 1.5 s, whichever
	 * orderly stands next to them.
	 */
	@GameTest(maxTicks = 2400)
	public void respiteAfterGrab(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_respite_a");
		// A teammate on their feet far away keeps the round going whatever happens to the first.
		ServerPlayer teammate = TestPlayers.join(server, "ai_respite_b");
		Round round = start(helper, List.of(player, teammate), 4020L);
		AtomicReference<EnemyBrain> east = new AtomicReference<>();
		AtomicReference<EnemyBrain> west = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicBoolean struggling = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicInteger pressedOn = new AtomicInteger(-1);
		AtomicInteger together = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " east " + describe(east.get(), player) + " west " + describe(west.get(), player) + " respite "
						+ round.enemies().grabRespite(player.getUUID()) + " health " + player.getHealth())
				.everyTick(() -> {
					wobble(player, walking, direction);

					if (struggling.get() && round.enemies().grabbed(player.getUUID()) && pressedOn.get() != round.playTicks()) {
						pressedOn.set(round.playTicks());
						round.enemies().struggle(player);
					}

					if (east.get() != null && east.get().activity() == EnemyActivity.WINDUP && west.get().activity() == EnemyActivity.WINDUP) {
						together.incrementAndGet();
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(teammate);
					place(teammate, at(round, 3, 27), NORTH);
					place(player, at(round, 13, 15), EAST);
					light(round, 13, 15);
					walking.set(true);
					helper.assertTrue(round.enemies().mayGrab(player.getUUID()), "no respite to start with");
					helper.assertValueEqual(round.enemies().grabRespite(player.getUUID()), 0, "none at all");
					east.set(spawn(round, 16, 15, WEST));
					west.set(spawn(round, 10, 15, EAST));
				})
				.then("grabbed", () -> round.enemies().grabbed(player.getUUID()), () -> {
					walking.set(false);
					helper.assertValueEqual(east.get().grabsMade() + west.get().grabsMade(), 1, "one of them holds the player");
					struggling.set(true);
				})
				.then("broke free", () -> !round.enemies().grabbed(player.getUUID()), () -> {
					struggling.set(false);
					UUID id = player.getUUID();
					since.set(round.playTicks());
					helper.assertValueEqual(body(round, player).stage(), HealthStage.INTACT, "broke free unhurt");
					helper.assertTrue(!round.enemies().mayGrab(id), "nobody grabs them again at once");
					int respite = round.enemies().grabRespite(id);
					helper.assertTrue(respite >= 155 && respite <= 160, "8 s without a grab: " + respite);
					helper.assertTrue(!round.enemies().mayAttack(east.get(), id) && !round.enemies().mayAttack(west.get(), id), "nor hits them at once");
					helper.assertValueEqual(east.get().hits() + west.get().hits(), 0, "nobody has hit yet");
					// They stay where they are, in plain sight of the orderly that is not stunned.
					walking.set(true);
				})
				.then("still unhurt", () -> round.playTicks() >= since.get() + 26, () -> {
					helper.assertValueEqual(east.get().hits() + west.get().hits(), 0, "1.5 s without a hit");
					helper.assertTrue(!round.enemies().grabbed(player.getUUID()), "and without a grab");
					helper.assertValueEqual(body(round, player).stage(), HealthStage.INTACT, "still unhurt");
				})
				.then("hit", () -> east.get().hits() + west.get().hits() >= 1, () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= 30, "the first hit comes after the respite: " + took);
					helper.assertValueEqual(east.get().grabsMade() + west.get().grabsMade(), 1, "a hit, not a second grab");
					helper.assertTrue(!round.enemies().grabbed(player.getUUID()), "not grabbed");
					helper.assertValueEqual(body(round, player).stage(), HealthStage.WOUNDED, "one hit: wounded");
					helper.assertValueEqual(together.get(), 0, "the two never swing at the player at once");
					// Away, out of their sight.
					walking.set(false);
					place(player, at(round, 3, 27), NORTH);
				})
				.then("respite over", () -> round.enemies().mayGrab(player.getUUID()), () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= 156 && took <= 163, "the respite from grabs lasts 8 s: " + took);
					helper.assertValueEqual(east.get().grabsMade() + west.get().grabsMade(), 1, "one grab in all");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, teammate);
				})
				.start();
	}

	/**
	 * «Отвлечь бутылкой»: crouching in the dark, the player throws a bottle across the loading bay; the orderly near them
	 * goes to where it broke and never notices the thrower.
	 */
	@GameTest(maxTicks = 2400)
	public void bottleDrawsItAway(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_bottle_a");
		Round round = start(helper, List.of(player), 4012L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();
		AtomicReference<Vec3> hit = new AtomicReference<>();
		AtomicReference<Double> highest = new AtomicReference<>(0.0);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " hit " + hit.get())
				.everyTick(() -> {
					if (enemy.get() != null) {
						highest.set(Math.max(highest.get(), enemy.get().awareness(player.getUUID())));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 31, 26), WEST);
					player.setShiftKeyDown(true);
					enemy.set(spawn(round, 29, 20, SOUTH));
					since.set(round.playTicks());
				})
				.then("unnoticed", () -> round.playTicks() >= since.get() + 20, () -> {
					helper.assertTrue(concealment(round, player).exposure().light() <= round.balance().visibility().darkLightThreshold(), "dark");
					helper.assertValueEqual(enemy.get().awareness(player.getUUID()), 0.0, "the orderly does not see the crouching player");
					player.snapTo(player.getX(), player.getY(), player.getZ(), WEST, -5.0F);
					player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PolnochItems.BOTTLE));
					noises.set((int) round.noiseCount());
					PolnochItems.BOTTLE.use(round.level(), player, InteractionHand.MAIN_HAND);
				})
				.then("bottle broke", () -> round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.THROWN), () -> {
					hit.set(round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.THROWN).findFirst().orElseThrow().pos());
					since.set(round.playTicks());
				})
				.then("drawn to it", () -> enemy.get().interest().map(point -> point.distanceTo(hit.get()) < 0.1).orElse(false)
						&& (enemy.get().state() == EnemyState.ALERT || enemy.get().state() == EnemyState.INVESTIGATE), () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 5, "at once");
				})
				.then("at the bottle", () -> horizontal(enemy.get().mob().position(), hit.get()) < 2.5, () -> {
					helper.assertTrue(highest.get() < 1.0, "the thrower was never spotted: " + highest.get());
					helper.assertValueEqual(round.enemies().detections(), 0, "no detection");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Крик-тревога»: an orderly that spots a player shouts; another one in the loading bay, which saw nothing, comes
	 * hurrying to where the player was, already half aware of them.
	 */
	@GameTest(maxTicks = 2400)
	public void alarmCallsOthers(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_alarm_a");
		Round round = start(helper, List.of(player), 4013L);
		AtomicReference<EnemyBrain> spotter = new AtomicReference<>();
		AtomicReference<EnemyBrain> helperEnemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " spotter " + describe(spotter.get(), player) + " other " + describe(helperEnemy.get(), player))
				.everyTick(() -> wobble(player, walking, direction))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 4, 15), EAST);
					light(round, 4, 15);
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("lit", () -> round.playTicks() >= since.get() + 3 && concealment(round, player).exposure().light() == 15, () -> {
					helperEnemy.set(spawn(round, 16, 24, SOUTH));
					spotter.set(spawn(round, 10, 15, WEST));
				})
				.then("spotted", () -> spotter.get().state() == EnemyState.CHASE, () -> since.set(round.playTicks()))
				.then("the other comes", () -> helperEnemy.get().state() == EnemyState.INVESTIGATE || helperEnemy.get().state() == EnemyState.CHASE, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 5, "the shout reaches it at once");
					helper.assertTrue(helperEnemy.get().awareness(player.getUUID()) >= 0.5, "already half aware of the player");
					helper.assertTrue(helperEnemy.get().interest().map(point -> horizontal(point, player.position()) < 2.0).orElse(false),
							"it heads for where the player is: " + helperEnemy.get().interest());
					helper.assertTrue(round.noises().stream().anyMatch(noise -> noise.kind() == NoiseKind.SHOUT && noise.source().isEmpty()), "the shout");
					helper.assertTrue(spotter.get().mob().gestures(EnemyGesture.SCREAM) >= 1, "stage 8: the shout was played");
				})
				.then("on its way", () -> horizontal(helperEnemy.get().mob().position(), at(round, 16, 24)) > 2.0, () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** Two orderlies searching the same place take different search points. */
	@GameTest(maxTicks = 2400)
	public void searchPointsAreShared(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_share_a");
		Round round = start(helper, List.of(player), 4014L);
		AtomicReference<EnemyBrain> first = new AtomicReference<>();
		AtomicReference<EnemyBrain> second = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " first " + describe(first.get(), player) + " " + first.get().searchPoint() + " second "
						+ describe(second.get(), player) + " " + second.get().searchPoint())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 3, 27), NORTH);
					first.set(spawn(round, 6, 15, EAST));
					second.set(spawn(round, 14, 15, WEST));
					since.set(round.playTicks());
				})
				.then("settled", () -> round.playTicks() >= since.get() + 5, () -> {
					round.noise(at(round, 10, 15).add(0, 0.5, 0), NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
				})
				.then("both search", () -> first.get().searchPoint().isPresent() && second.get().searchPoint().isPresent()
						&& first.get().state() == EnemyState.SEARCH && second.get().state() == EnemyState.SEARCH, () -> {
					BlockPos a = first.get().searchPoint().orElseThrow();
					BlockPos b = second.get().searchPoint().orElseThrow();
					helper.assertTrue(!a.equals(b), "different search points: " + a + " and " + b);
					helper.assertTrue(round.enemies().claimedBy(a).orElse(null) == first.get(), "the first one's point is claimed for it");
					helper.assertTrue(round.enemies().claimedBy(b).orElse(null) == second.get(), "the second one's point is claimed for it");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Веса укрытий»: searching around a place by the lockers, an orderly checks the nearest spots first — both lockers,
	 * then a bed. Holding the breath (10 %) the player is not found; a gasp from inside sends it back to that locker for
	 * sure (+50 %), and then it pulls them out.
	 */
	@GameTest(maxTicks = 2400)
	public void searchesHidingSpotsByWeight(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_weight_a");
		Round round = start(helper, List.of(player), 4015L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicReference<BlockPos> certain = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " checked " + enemy.get().checkedSpots() + " hiding "
						+ concealment(round, player).hiding() + " breath " + concealment(round, player).breath() + " holding "
						+ concealment(round, player).holdingBreath() + " play tick " + round.playTicks())
				.everyTick(() -> {
					if (enemy.get() != null) {
						enemy.get().certainSpot().ifPresent(spot -> certain.set(spot.spot()));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.enemies().forceRolls(0.2);
					BlockPos second = locker(round).east();
					round.senses().getIn(player, HidingKind.LOCKER, second, Direction.SOUTH);
					helper.assertValueEqual(concealment(round, player).hiding(), HidingKind.LOCKER, "in the second locker");
					concealment(round, player).setHoldingBreath(player, true);
					enemy.set(spawn(round, PolygonZero.LOCKER_X, 8, SOUTH));
					enemy.get().searchHidingSpotsAround(at(round, PolygonZero.LOCKER_X, 3));
					List<HidingSpot> plan = enemy.get().plan();
					helper.assertValueEqual(enemy.get().state(), EnemyState.HIDING_SEARCH, "searching hiding spots");
					helper.assertTrue(plan.size() == enemy.get().definition().memory().hidingSpots(), "checks 3 spots: " + plan);
					helper.assertTrue(plan.get(0).spot().equals(locker(round)) && plan.get(1).spot().equals(second), "the two lockers first: " + plan);
					helper.assertValueEqual(plan.get(2).kind(), HidingKind.UNDER_BED, "then a bed");
				})
				.then("second locker checked", () -> enemy.get().checkedSpots().contains(locker(round).east()), () -> {
					helper.assertTrue(enemy.get().checkedSpots().getFirst().equals(locker(round)), "the nearest locker first");
					helper.assertValueEqual(concealment(round, player).hiding(), HidingKind.LOCKER, "holding the breath: not found (10 percent, rolled 20)");
					helper.assertTrue(!round.enemies().grabbed(player.getUUID()), "not grabbed");
					helper.assertTrue(!round.level().getBlockState(locker(round).east()).getValue(DoorBlock.OPEN), "the door is shut again");
					// Out of breath: a gasp from inside.
					concealment(round, player).setHoldingBreath(player, false);
					round.noise(player.getEyePosition(), NoiseKind.GASP, 6.0, Optional.of(player.getUUID()));
				})
				.then("pulled out", () -> round.enemies().grabbed(player.getUUID()), () -> {
					helper.assertTrue(locker(round).east().equals(certain.get()), "the gasp sent it to that locker for sure: " + certain.get());
					helper.assertValueEqual(concealment(round, player).hiding(), HidingKind.NONE, "out of the locker");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The orderly is a dummy that cannot be hurt or knocked back (only {@code /kill} removes it); a hidden player's heart
	 * beats when it comes near (it is an enemy); the AI overlay shows it; the commands list, clear and spawn enemies.
	 */
	@GameTest(maxTicks = 1200)
	public void enemyIsUnhurtableAndListed(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_dummy_a");
		Round round = start(helper, List.of(player), 4016L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(enemy.get(), player) + " threat " + concealment(round, player).threat())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.senses().getIn(player, HidingKind.CRATE, round.toWorld(new BlockPos(PolygonZero.CRATE_X, 1, PolygonZero.CRATE_Z)), Direction.NORTH);
					enemy.set(spawn(round, 14, 6, SOUTH));
					ServerLevel level = round.level();
					float health = enemy.get().mob().getHealth();
					helper.assertTrue(!enemy.get().mob().hurtServer(level, level.damageSources().generic(), 10.0F), "a hit does nothing");
					helper.assertValueEqual(enemy.get().mob().getHealth(), health, "health untouched");
					helper.assertTrue(enemy.get().mob().isInvulnerableTo(level, level.damageSources().generic()), "invulnerable");
					helper.assertValueEqual(enemy.get().mob().getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), 1.0, "never knocked back");
					helper.assertTrue(!enemy.get().mob().isPushable(), "players cannot shove it");

					EnemyDebugPayload overlay = round.enemies().debugPayload();
					helper.assertValueEqual(overlay.enemies().size(), 1, "the overlay shows the enemy");
					EnemyDebugPayload.EnemyLine line = overlay.enemies().getFirst();
					helper.assertValueEqual(line.entity(), enemy.get().mob().getId(), "its entity");
					helper.assertValueEqual(line.state(), EnemyState.PATROL.ordinal(), "its state");
					helper.assertValueEqual(line.fov(), 120.0F, "its cone");
					helper.assertValueEqual(line.sightRange(), 24.0F, "seen from 24 blocks in full light");
					since.set(round.playTicks());
				})
				.then("heart beats", () -> concealment(round, player).threat() > 0, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 12, "the heart beats with an orderly near");
					helper.assertValueEqual(command(helper, "polnoch enemy list " + round.id()), 1, "/polnoch enemy list");
					helper.assertValueEqual(command(helper, "polnoch enemy clear " + round.id()), 1, "/polnoch enemy clear");
					helper.assertTrue(round.enemies().brains().isEmpty(), "cleared");
					helper.assertValueEqual(command(helper, "polnoch enemy spawn polnoch:orderly east " + round.id()), 1, "/polnoch enemy spawn on a route");
					helper.assertValueEqual(round.enemies().brains().size(), 1, "spawned");
					EnemyBrain spawned = round.enemies().brains().getFirst();
					helper.assertTrue(spawned.mob().position().distanceTo(at(round, 40, 15)) < 0.5, "at the first point of the route");
					helper.assertValueEqual(spawned.route().size(), 4, "with the whole route");
					spawned.mob().kill(round.level());
					since.set(round.playTicks());
				})
				.then("killed by command", () -> round.enemies().brains().isEmpty(), () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 2, "/kill still removes it");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The enemy in JSON: «Санитар» has the numbers of the Bible; a broken file names the field; Полигон-0 brings two
	 * orderlies, one on each route, and a round with its enemies starts them on their routes. Detections lower the
	 * rating: more than two and there is no S.
	 */
	@GameTest(maxTicks = 1200)
	public void enemiesFromJson(GameTestHelper helper) {
		EnemyDefinition orderly = ContentManager.ENEMY.get(EnemyDefinition.ORDERLY).orElseThrow(() -> helper.assertionException("no orderly"));
		helper.assertValueEqual(orderly.name(), "entity.polnoch.orderly", "name");
		helper.assertValueEqual(orderly.senses().sightMultiplier(), 1.0, "senses.sight_multiplier");
		helper.assertValueEqual(orderly.senses().fieldOfView(), 120.0, "senses.field_of_view");
		helper.assertValueEqual(orderly.senses().touchRange(), 1.5, "senses.touch_range");
		helper.assertValueEqual(orderly.senses().hearingMultiplier(), 1.0, "senses.hearing_multiplier");
		helper.assertValueEqual(orderly.senses().hearingThreshold(), 0.1, "senses.hearing_threshold");
		helper.assertValueEqual(orderly.speeds().patrol(), 2.2, "speeds.patrol");
		helper.assertValueEqual(orderly.speeds().search(), 3.2, "speeds.search");
		helper.assertValueEqual(orderly.speeds().chase(), 4.9, "speeds.chase");
		helper.assertValueEqual(orderly.suspicion().alert(), 0.25, "suspicion.alert");
		helper.assertValueEqual(orderly.suspicion().investigate(), 0.5, "suspicion.investigate");
		helper.assertValueEqual(orderly.suspicion().alertSeconds(), 1.5, "suspicion.alert_seconds");
		helper.assertValueEqual(orderly.suspicion().forgetSeconds(), 6.0, "suspicion.forget_seconds");
		helper.assertValueEqual(orderly.memory().chaseSeconds(), 2.5, "memory.chase_seconds");
		helper.assertValueEqual(orderly.memory().loseSeconds(), 10.0, "memory.lose_seconds");
		helper.assertValueEqual(orderly.memory().searchSeconds(), 20.0, "memory.search_seconds");
		helper.assertValueEqual(orderly.memory().searchRadius(), 12.0, "memory.search_radius");
		helper.assertValueEqual(orderly.memory().hidingSpots(), 3, "memory.hiding_spots");
		helper.assertValueEqual(orderly.doors().openSeconds(), 0.75, "doors.open_seconds");
		helper.assertValueEqual(orderly.doors().breakSeconds(), 2.5, "doors.break_seconds");
		helper.assertValueEqual(orderly.attacks().reach(), 1.6, "attacks.reach");
		helper.assertValueEqual(orderly.attacks().windupSeconds(), 0.35, "attacks.windup_seconds");
		helper.assertValueEqual(orderly.attacks().hitDamagePercent(), 35.0, "attacks.hit_damage_percent");
		helper.assertValueEqual(orderly.attacks().hitCooldownSeconds(), 1.5, "attacks.hit_cooldown_seconds");
		helper.assertValueEqual(orderly.attacks().grabCooldownSeconds(), 10.0, "attacks.grab_cooldown_seconds");
		helper.assertValueEqual(orderly.attacks().grabSeconds(), 3.0, "attacks.grab_seconds");
		helper.assertValueEqual(orderly.attacks().strugglePerPress(), 0.15, "attacks.struggle_per_press");
		helper.assertValueEqual(orderly.attacks().throwSpeed(), 0.9, "attacks.throw_speed");
		helper.assertValueEqual(orderly.attacks().throwDamagePercent(), 35.0, "attacks.throw_damage_percent");
		helper.assertValueEqual(orderly.attacks().stunSeconds(), 2.0, "attacks.stun_seconds");
		helper.assertValueEqual(orderly.attacks().grabRespiteSeconds(), 8.0, "attacks.grab_respite_seconds");
		helper.assertValueEqual(orderly.attacks().hitRespiteSeconds(), 1.5, "attacks.hit_respite_seconds");
		helper.assertValueEqual(orderly.behavior(), EnemyDefinition.Behavior.ALL, "behavior: everything");
		helper.assertValueEqual(orderly.shoutRadius(), 24.0, "shout_radius");
		helper.assertValueEqual(orderly.patrolPauseSeconds(), 2.0, "patrol_pause_seconds");

		String valid = """
				{"name": "x", "senses": {"sight_multiplier": 1, "field_of_view": 120, "touch_range": 1.5, "hearing_multiplier": 1, "hearing_threshold": 0.1},
				 "speeds": {"patrol": 2, "search": 3, "chase": 5},
				 "suspicion": {"alert": 0.25, "investigate": 0.5, "alert_seconds": 1.5, "forget_seconds": 6},
				 "memory": {"chase_seconds": 2.5, "lose_seconds": 10, "search_seconds": 20, "search_radius": 12, "hiding_spots": 3},
				 "doors": {"open_seconds": 0.75, "break_seconds": 2.5},
				 "attacks": {"reach": 1.6, "windup_seconds": 0.35, "hit_damage_percent": 35, "hit_cooldown_seconds": 1.5, "grab_cooldown_seconds": 10,
				  "grab_seconds": 3, "struggle_per_press": 0.15, "throw_speed": 0.9, "throw_damage_percent": 35, "stun_seconds": 2},
				 "shout_radius": 24, "patrol_pause_seconds": 2}
				""";
		helper.assertTrue(ContentManager.decodeText(ContentManager.ENEMY, valid).problems().isEmpty(),
				"a valid enemy: " + ContentManager.decodeText(ContentManager.ENEMY, valid).problems());
		assertProblem(helper, valid.replace("sight_multiplier", "sight_multiplyer"), "did you mean 'sight_multiplier'");
		assertProblem(helper, valid.replace("\"field_of_view\": 120", "\"field_of_view\": 400"), "senses.field_of_view: must be between 10 and 360");
		assertProblem(helper, valid.replace("\"chase_seconds\": 2.5", "\"chase_seconds\": 12"), "memory.chase_seconds: must not be greater than memory.lose_seconds");
		assertProblem(helper, valid.replace("\"shout_radius\": 24, ", ""), "missing field 'shout_radius'");

		TrialDefinition polygon = ContentManager.TRIAL.get(PolygonZero.ID).orElseThrow(() -> helper.assertionException("no Полигон-0"));
		helper.assertValueEqual(polygon.enemies().size(), 2, "two orderlies on Полигон-0");
		helper.assertValueEqual(polygon.enemies().get(0).route(), "west", "the west route");
		helper.assertValueEqual(polygon.enemies().get(1).route(), "east", "the east route");
		helper.assertTrue(Rating.of(true, 5, 2, 3, 3, balance()) == Rating.S && Rating.of(true, 5, 3, 3, 3, balance()) == Rating.A,
				"two detections still allow S, three do not");

		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "ai_json_a");
		Round round = start(helper, List.of(player), new RoundOptions(OptionalLong.of(4017L), true, true));

		new Scenario(helper)
				.diagnostics(round::toString)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					List<EnemyBrain> brains = round.enemies().brains();
					helper.assertValueEqual(brains.size(), 2, "min(2 routes, 2 + 1 per player) orderlies");
					helper.assertTrue(brains.get(0).mob().position().distanceTo(at(round, 20, 15)) < 0.5, "the first on its route");
					helper.assertTrue(brains.get(1).mob().position().distanceTo(at(round, 40, 15)) < 0.5, "the second on its route");
					helper.assertTrue(brains.stream().allMatch(brain -> brain.state() == EnemyState.PATROL), "patrolling");
					helper.assertTrue(round.enemies().hidingSpots().size() == 6, "two lockers, a crate, two beds and the niche: " + round.enemies().hidingSpots());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertValueEqual(round.results().orElseThrow().detections(), round.enemies().detections(), "detections in the results");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, long seed) {
		return start(helper, players, RoundOptions.instant(seed));
	}

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, RoundOptions options) {
		TrialManager manager = TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));

		try {
			return manager.start(PolygonZero.ID, players, options);
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + PolygonZero.ID + ": " + e.getMessage());
		}
	}

	/** An orderly at map column (x, z), looking along {@code yaw}, with a patrol route of map columns (none: a post). */
	private static EnemyBrain spawn(Round round, int x, int z, float yaw, int[]... route) {
		List<BlockPos> points = new ArrayList<>();

		for (int[] point : route) {
			points.add(round.toWorld(new BlockPos(point[0], 1, point[1])));
		}

		return round.enemies().spawn(EnemyDefinition.ORDERLY, points, at(round, x, z), yaw)
				.orElseThrow(() -> new IllegalStateException("the orderly did not appear"));
	}

	private static void place(ServerPlayer player, Vec3 pos, float yaw) {
		player.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
	}

	/** A light of 15 in the block at map column (x, z). */
	private static void light(Round round, int x, int z) {
		round.level().setBlockAndUpdate(round.toWorld(new BlockPos(x, 1, z)), Blocks.LIGHT.defaultBlockState());
	}

	/** Back and forth on the spot, a little each tick: walking, never far. */
	private static void wobble(ServerPlayer player, AtomicBoolean walking, AtomicInteger direction) {
		if (walking.get()) {
			direction.set(-direction.get());
			player.setOnGround(true);
			player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());
		}
	}

	private static String describe(EnemyBrain brain, ServerPlayer player) {
		if (brain == null) {
			return "(no enemy)";
		}

		return brain.state() + "/" + brain.activity() + " at " + brain.mob().position() + " head " + brain.mob().getYHeadRot() + " aware "
				+ brain.awareness(player.getUUID()) + " target " + brain.target() + " interest " + brain.interest();
	}

	private static Concealment concealment(Round round, ServerPlayer player) {
		return participant(round, player).concealment();
	}

	private static dev.polnoch.body.Body body(Round round, ServerPlayer player) {
		return participant(round, player).body();
	}

	private static Participant participant(Round round, ServerPlayer player) {
		return round.participant(player.getUUID()).orElseThrow(() -> new IllegalStateException(player.getName().getString() + " is not in " + round));
	}

	private static InteractionManager interactions(GameTestHelper helper) {
		return InteractionManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the interaction manager is not running"));
	}

	private static BlockPos object(Round round, String id) {
		return round.object(id).orElseThrow(() -> new IllegalStateException("no object " + id + " in " + round)).pos();
	}

	/** The lower half of the first locker of the spawn room. */
	private static BlockPos locker(Round round) {
		return round.toWorld(new BlockPos(PolygonZero.LOCKER_X, 1, PolygonZero.LOCKER_Z));
	}

	private static BlockPos cell(Round round, int x, int z) {
		return round.toWorld(new BlockPos(x, 1, z));
	}

	/** Where a player stands on the floor of Полигон-0 at map column (x, z). */
	private static Vec3 at(Round round, int x, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
	}

	private static double horizontal(Vec3 a, Vec3 b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}

	private static double wrap(double degrees) {
		double wrapped = degrees % 360.0;

		if (wrapped >= 180.0) {
			wrapped -= 360.0;
		} else if (wrapped < -180.0) {
			wrapped += 360.0;
		}

		return wrapped;
	}

	private static double length(List<EnemyPaths.Waypoint> path) {
		double total = 0.0;

		for (int i = 1; i < path.size(); i++) {
			total += path.get(i).pos().distanceTo(path.get(i - 1).pos());
		}

		return total;
	}

	private static BalanceDefinition balance() {
		return ContentManager.BALANCE.get(BalanceDefinition.DEFAULT_ID).orElseThrow();
	}

	private static void assertProblem(GameTestHelper helper, String json, String expected) {
		List<String> problems = ContentManager.decodeText(ContentManager.ENEMY, json).problems();
		helper.assertTrue(problems.stream().anyMatch(problem -> problem.contains(expected)), "expected a problem with '" + expected + "', got " + problems);
	}

	private static int command(GameTestHelper helper, String command) {
		MinecraftServer server = helper.getLevel().getServer();

		try {
			return server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack());
		} catch (CommandSyntaxException e) {
			throw helper.assertionException("/" + command + " failed: " + e.getMessage());
		}
	}
}
