package dev.polnoch.test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.entity.ThrownDistraction;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.map.WhiteHospital;
import dev.polnoch.net.ObjectiveMarksPayload;
import dev.polnoch.objective.TaskItemBlock;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trap.BearTrapBlock;
import dev.polnoch.trap.TrapKind;
import dev.polnoch.trial.DifficultyDefinition;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundLift;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.Traps;

/**
 * v0.5.1, «ни одна цель не становится невыполнимой» (docs/CONVENTIONS.md): the mechanisms of the hospital, from the
 * playtest of v0.5.0. The lift keeps the enemies out of its cabin and its doorway, shuts its doors on nobody, resets a
 * mechanism held too long on its own, carries its riders out of every enemy's reach and opens onto a clear landing; the
 * doors the script opens stay open for good; a wrong button of the code lock only starts the code over; a load dropped
 * with no floor round it goes back where it lay; a bear trap lets a player out alone (slowly, loudly), is sprung by a
 * thrown brick and disarmed by hand; an orderly's body lets a player squeeze through, «Громила»'s does not; the things
 * the tasks want are marked and the glow is weaker on «высокая». The breakers are pushed up by hand in
 * {@code HospitalGameTests.blackoutAndBreakers}; the key items of a player out of the round fall and stay in
 * {@code BodyGameTests} and {@code TrialGameTests}.
 */
public class SoftlockGameTests {
	static final String ENVIRONMENT = "polnoch-test:softlock";
	static final Identifier HOSPITAL = WhiteHospital.ID;
	static final Identifier MENAGERIE = Polnoch.id("menagerie");
	private static final int T = WhiteHospital.TOP_Y;
	private static final int B = WhiteHospital.BASEMENT_Y;
	private static final float SOUTH = 0.0F;
	private static final float EAST = -90.0F;

	/**
	 * «Враг попал в кабину — лифт встал» (the playtest of v0.5.0): an orderly put into the cabin is out of it at once and has
	 * no way back in; the cabin goes with both players shut in it, out of every enemy's reach, and opens below onto a
	 * landing the orderly waiting there is moved off; the way down for whoever stayed behind is open for good.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void liftKeepsEnemiesOutAndRidesSafe(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer first = TestPlayers.join(server, "soft_lift_a");
		ServerPlayer second = TestPlayers.join(server, "soft_lift_b");
		Round round = SliceGameTests.start(helper, HOSPITAL, List.of(first, second), RoundOptions.instant(15101L));
		AtomicReference<EnemyBrain> inside = new AtomicReference<>();
		AtomicReference<EnemyBrain> below = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " lift " + round.lifts().phase() + " first " + first.blockPosition() + " second " + second.blockPosition()
						+ " inside " + (inside.get() == null ? "-" : inside.get().mob().blockPosition()) + " below "
						+ (below.get() == null ? "-" : below.get().mob().blockPosition()))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(first);
					TestPlayers.acceptTeleport(second);
					round.objectives().completeCurrentStage();
				})
				.then("files", () -> round.isStageDone("rounds"), () -> round.objectives().completeCurrentStage())
				.then("procedure", () -> round.isStageDone("files"), () -> round.objectives().completeCurrentStage())
				.then("the lift is open", () -> opening(round, "lift_top_door") == DoorOpening.OPEN, () -> {
					inside.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), at(round, 123, T, 19), 0.0F)
							.orElseThrow(() -> helper.assertionException("the orderly did not appear")));
					since.set(round.playTicks());
				})
				.then("put out of the cabin", () -> !kept(round, inside.get()), () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 10, "an enemy in the cabin is put out at once, took " + (round.playTicks() - since.get()));
					BlockPos cabin = round.toWorld(new BlockPos(123, T, 19));
					helper.assertTrue(round.enemies().paths(true).find(inside.get().mob().blockPosition(), cabin, 0.0, false).isEmpty(),
							"no enemy's way goes into the cabin");
					HospitalStand.stand(first, round, 123, T, 19, EAST);
					HospitalStand.stand(second, round, 124, T, 18, SOUTH);
					below.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), at(round, 119, B, 19), 0.0F)
							.orElseThrow(() -> helper.assertionException("the orderly below did not appear")));
					helper.assertTrue(round.objectives().completeTask("winch"), "the winch is turned");
				})
				.then("riding", () -> round.lifts().phase().orElse(null) == RoundLift.Phase.RIDING, () -> {
					helper.assertValueEqual(opening(round, "lift_top_door"), DoorOpening.CLOSED, "the doors shut first");
					helper.assertTrue(round.lifts().sheltered(first) && round.lifts().sheltered(second), "both are shut in the cabin");
					helper.assertTrue(!round.exposed(first.getUUID()) && !round.exposed(second.getUUID()), "out of every enemy's reach as it goes");
					helper.assertTrue(!round.enemies().grabbed(first.getUUID()) && !round.enemies().grabbed(second.getUUID()), "nobody holds a rider");
					helper.assertTrue(!kept(round, inside.get()), "the orderly is not in the cabin");
				})
				.then("the doors below open", () -> opening(round, "lift_bottom_door") == DoorOpening.OPEN, () -> {
					helper.assertValueEqual(round.playersInPlayIn("lift_bottom").size(), 2, "both rode down");
					AABB cabin = round.zoneBox("lift_bottom");
					AABB doorway = new AABB(SliceGameTests.object(round, "lift_bottom_door")).expandTowards(0.0, 1.0, 0.0);
					AABB landing = RoundLift.landing(doorway, cabin).orElseThrow(() -> helper.assertionException("the cabin below has no landing"));
					helper.assertTrue(!below.get().mob().getBoundingBox().intersects(landing.deflate(0.3, 0.0, 0.3)) && !kept(round, below.get()),
							"the landing is clear when the doors open: the orderly is at " + below.get().mob().position());
					helper.assertTrue(round.exposed(first.getUUID()), "the doors open: the riders are in the hospital again");
					helper.assertValueEqual(opening(round, "door_wing_lower"), DoorOpening.OPEN, "the way down for whoever stayed behind");
					helper.assertValueEqual(Doors.lock(round.level(), SliceGameTests.object(round, "door_wing_lower")), Optional.of(DoorLock.NONE),
							"a door the script opens stays unlocked: shut again, it opens");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, first);
					TestPlayers.leave(server, second);
				})
				.start();
	}

	/**
	 * «Застрявший механизм сам сбрасывается через несколько секунд»: a player standing in the doorway holds the doors; the
	 * cabin waits for {@code jam_seconds}, then the mechanism resets on its own — the player is pulled in, the doors shut
	 * and the cabin goes down with both.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void liftDoorsHeldResetThemselves(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer first = TestPlayers.join(server, "soft_jam_a");
		ServerPlayer second = TestPlayers.join(server, "soft_jam_b");
		Round round = SliceGameTests.start(helper, HOSPITAL, List.of(first, second), RoundOptions.instant(15102L));
		AtomicInteger since = new AtomicInteger();
		int jam = round.definition().lifts().getFirst().jamTicks();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " lift " + round.lifts().phase() + " first " + first.position() + " second " + second.position())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(first);
					TestPlayers.acceptTeleport(second);
					round.objectives().completeCurrentStage();
				})
				.then("files", () -> round.isStageDone("rounds"), () -> round.objectives().completeCurrentStage())
				.then("procedure", () -> round.isStageDone("files"), () -> round.objectives().completeCurrentStage())
				.then("the lift is open", () -> opening(round, "lift_top_door") == DoorOpening.OPEN, () -> {
					HospitalStand.stand(first, round, 123, T, 19, EAST);
					HospitalStand.stand(second, round, 121, T, 19, EAST);
					helper.assertTrue(round.objectives().completeTask("winch"), "the winch is turned");
					since.set(round.playTicks());
				})
				.then("held", () -> round.playTicks() >= since.get() + jam / 2, () -> {
					helper.assertValueEqual(round.lifts().phase(), Optional.of(RoundLift.Phase.CLOSING), "a player in the doorway holds the doors");
					helper.assertValueEqual(opening(round, "lift_top_door"), DoorOpening.OPEN, "the doors stay open on the player");
				})
				.then("reset", () -> round.lifts().phase().orElse(null) == RoundLift.Phase.RIDING, () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= jam - 2 && took <= jam + 5, "the mechanism resets itself after jam_seconds, took " + took + " of " + jam);
					helper.assertTrue(round.zoneBox("lift_top").contains(second.position().add(0.0, 0.1, 0.0)), "the player in the doorway is inside");
					helper.assertValueEqual(opening(round, "lift_top_door"), DoorOpening.CLOSED, "the doors shut");
				})
				.then("down", () -> round.playersInPlayIn("lift_bottom").size() == 2, () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, first);
					TestPlayers.leave(server, second);
				})
				.start();
	}

	/**
	 * The code lock of the head's office: a wrong button starts the code over (never a lock-out), the right order opens
	 * it. The things the stage wants are marked for the glow: the items lying at their slots, wearing the paint and the
	 * tag of the Institute, and the buttons of the lock with its note.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void codeLockStartsOverAndTheThingsAreMarked(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "soft_code");
		Round round = SliceGameTests.start(helper, HOSPITAL, List.of(player), RoundOptions.instant(15103L));
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " marks " + round.marks().sent())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeCurrentStage();
					since.set(round.playTicks());
				})
				.then("marked", () -> round.isStageDone("rounds") && round.playTicks() >= since.get() + 25, () -> {
					List<BlockPos> records = round.objectives().pickupPositions("records");
					helper.assertTrue(!records.isEmpty(), "the medical records lie at their slots");

					for (BlockPos pos : records) {
						helper.assertTrue(round.level().getBlockState(pos).is(dev.polnoch.registry.PolnochBlocks.TASK_ITEM)
										&& round.level().getBlockState(pos).getValue(TaskItemBlock.KIND) == TaskItemBlock.Kind.RECORD,
								"a record lies as a task item with its paint and tag: " + round.level().getBlockState(pos));
					}

					List<ObjectiveMarksPayload.Mark> marks = round.marks().sent();
					helper.assertTrue(marks.stream().filter(mark -> mark.kind() == ObjectiveMarksPayload.ITEM).map(ObjectiveMarksPayload.Mark::pos).toList()
							.containsAll(records), "every record is marked: " + marks);
					BlockPos red = SliceGameTests.object(round, "office_button_red");
					helper.assertTrue(marks.contains(new ObjectiveMarksPayload.Mark(red, ObjectiveMarksPayload.OBJECT)), "the buttons of the lock are marked");
					helper.assertTrue(Math.abs(round.marks().payload().strength() - 1.0F) < 1e-6, "the glow is full on the normal difficulty");

					List<String> code = round.objectives().puzzleCode("office_code");
					// A button that is neither the next of the code nor its first (that one would start it again at once).
					String wrong = List.of("office_button_red", "office_button_green", "office_button_blue", "office_button_yellow").stream()
							.filter(button -> !button.equals(code.get(0)) && !button.equals(code.get(1))).findFirst().orElseThrow();
					round.onUseBlock(player, SliceGameTests.object(round, code.getFirst()));
					round.onUseBlock(player, SliceGameTests.object(round, wrong));
					helper.assertValueEqual(round.objectives().task("office_code").orElseThrow().progress(), 0, "a wrong button starts the code over");
					helper.assertTrue(!round.isTaskDone("office_code"), "and locks nothing out");

					for (String button : code) {
						round.onUseBlock(player, SliceGameTests.object(round, button));
					}

					helper.assertTrue(round.isTaskDone("office_code"), "the right order opens the office");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Переноска груза» on Полигон-0: the carriers are apart where there is no floor round them (in the air), the crate
	 * falls — and goes back where it lay when the task began, not into the air or a wall; it can be lifted again.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void strandedLoadGoesHome(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer first = TestPlayers.join(server, "soft_load_a");
		ServerPlayer second = TestPlayers.join(server, "soft_load_b");
		Round round = SliceGameTests.start(helper, PolygonZero.ID, List.of(first, second), RoundOptions.instant(2012L));
		AtomicReference<BlockPos> home = new AtomicReference<>();
		AtomicReference<BlockState> load = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " carriers " + round.objectives().carriers("crate") + " crate " + round.object("crate").map(object -> object.pos())
						+ " first " + first.position() + " second " + second.position())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(first);
					TestPlayers.acceptTeleport(second);
					round.objectives().completeCurrentStage();
					since.set(round.playTicks());
				})
				.then("lifted", () -> round.isStageDone("power") && round.playTicks() >= since.get() + 3, () -> {
					home.set(SliceGameTests.object(round, "crate"));
					load.set(round.level().getBlockState(home.get()));
					helper.assertTrue(!load.get().isAir(), "the crate lies at " + home.get());
					polygonStand(first, round, 15, 23);
					polygonStand(second, round, 17, 23);
					round.onUseBlock(first, home.get());
					round.onUseBlock(second, home.get());
					helper.assertValueEqual(round.objectives().carriers("crate").size(), 2, "two players lift the crate");
					// Apart, high above the map: no floor anywhere round where the crate would fall.
					Vec3 sky = Vec3.atBottomCenterOf(home.get()).add(0.0, 40.0, 0.0);
					TestPlayers.teleport(first, round.level(), sky.add(-3.0, 0.0, 0.0));
					TestPlayers.teleport(second, round.level(), sky.add(3.0, 0.0, 0.0));
				})
				.then("dropped", () -> round.objectives().carriers("crate").isEmpty(), () -> {
					helper.assertValueEqual(SliceGameTests.object(round, "crate"), home.get(), "the crate went back where it lay");
					helper.assertValueEqual(round.level().getBlockState(home.get()), load.get(), "and lies there as it did");
					polygonStand(first, round, 15, 23);
					polygonStand(second, round, 17, 23);
					round.onUseBlock(first, home.get());
					round.onUseBlock(second, home.get());
					helper.assertValueEqual(round.objectives().carriers("crate").size(), 2, "the crate is lifted again: the task can still be done");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, first);
					TestPlayers.leave(server, second);
				})
				.start();
	}

	/** «Высокая»: the glow round the things the tasks want is half as strong. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 600)
	public void glowIsWeakerOnHard(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "soft_hard");
		Round round = SliceGameTests.start(helper, HOSPITAL, List.of(player), RoundOptions.instant(15104L).withDifficulty(DifficultyDefinition.HARD));

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(round::toString)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertTrue(Math.abs(round.marks().payload().strength() - 0.5F) < 1e-6, "half the glow on «высокая»: " + round.marks().payload());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Капкан»: alone and without a lock pick, the player works the jaws open — three times as long as a teammate takes,
	 * and they rattle, a noise of the player's, every half second.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void bearTrapWorkedOpenAlone(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "soft_trap_alone");
		Round round = SliceGameTests.start(helper, MENAGERIE, List.of(player), RoundOptions.instant(7101L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<Traps.Trap> trap = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " trap " + trap.get() + " caught " + round.traps().caught(player.getUUID()))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					dropLockPicks(player);
					trap.set(bearTrap(round));
					SliceGameTests.place(player, Vec3.atBottomCenterOf(trap.get().pos()));
				})
				.then("snapped", () -> round.traps().caught(player.getUUID()).isPresent(), () -> {
					InteractionTarget target = new InteractionTarget.OfBlock(trap.get().pos());
					helper.assertValueEqual(SliceGameTests.key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.trap.bear_trap.struggle",
							"alone, the jaws are worked open by hand");
					noises.set((int) round.noiseCount());
					since.set(round.playTicks());
					holding.set(target);
				})
				.then("free", () -> round.traps().caught(player.getUUID()).isEmpty(), () -> {
					holding.set(null);
					interactions.release(player);
					int took = round.playTicks() - since.get();
					int teammate = trap.get().definition().holdTicks();
					helper.assertTrue(took >= 3 * teammate - 5, "three times as long as a teammate takes (" + teammate + " ticks): took " + took);
					long rattles = round.noisesSince(noises.get()).stream()
							.filter(noise -> noise.kind() == NoiseKind.TRAP && noise.source().equals(Optional.of(player.getUUID()))).count();
					helper.assertTrue(rattles >= took / 10 - 2, "the jaws rattle every half second: " + rattles + " noises in " + took + " ticks");
					helper.assertTrue(player.getAttributeValue(Attributes.MOVEMENT_SPEED) > 0.01, "the feet are free");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * An armed bear trap: a brick thrown on it springs the jaws with a loud clang (the thrower's noise); another one is
	 * disarmed by hand with the hands key — long and quiet, no noise at all.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void bearTrapSprungByABrickOrDisarmedByHand(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "soft_trap_brick");
		Round round = SliceGameTests.start(helper, MENAGERIE, List.of(player), RoundOptions.instant(7102L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<Traps.Trap> trap = new AtomicReference<>();
		AtomicReference<Traps.Trap> second = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Boolean> hands = new AtomicReference<>(false);

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " trap " + trap.get() + " second " + second.get() + " player " + player.position())
				.everyTick(() -> {
					if (hands.get()) {
						interactions.hands(player, true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					trap.set(bearTrap(round));
					noises.set((int) round.noiseCount());
					Vec3 over = Vec3.atBottomCenterOf(trap.get().pos()).add(0.0, 1.6, 0.0);
					ThrownDistraction brick = new ThrownDistraction(round.level(), player, new ItemStack(PolnochItems.BRICK));
					brick.setPos(over.x, over.y, over.z);
					brick.setDeltaMovement(0.0, -0.6, 0.0);
					round.level().addFreshEntity(brick);
				})
				.then("sprung", () -> !trap.get().armed(), () -> {
					helper.assertTrue(!round.level().getBlockState(trap.get().pos()).getValue(BearTrapBlock.OPEN), "the jaws slammed shut");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.TRAP
							&& noise.source().equals(Optional.of(player.getUUID())) && noise.radius() >= trap.get().definition().noiseRadius() - 1e-6),
							"the clang is loud, the thrower's noise");
					// The second trap, by hand: the player looks down at it from beside it.
					BlockPos pos = round.toWorld(new BlockPos(20, 1, 14));
					second.set(round.traps().setAt(TrapKind.BEAR_TRAP, pos, Direction.NORTH, Optional.empty())
							.orElseThrow(() -> helper.assertionException("the second trap is not set")));
					Vec3 beside = Vec3.atBottomCenterOf(pos).add(1.4, 0.0, 0.0);
					player.snapTo(beside.x, beside.y, beside.z, 90.0F, 50.0F);
					// The eyes look the way the head turns (the server aims by it): a fake player's head does not follow by itself.
					player.setYHeadRot(90.0F);
					player.setYBodyRot(90.0F);
					player.setOnGround(true);
					noises.set((int) round.noiseCount());
					since.set(round.playTicks());
					hands.set(true);
				})
				.then("disarmed by hand", () -> !second.get().armed(), () -> {
					hands.set(false);
					interactions.hands(player, false);
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= second.get().definition().handsTicks() - 3, "by hand it takes long: " + took + " ticks");
					helper.assertTrue(round.noisesSince(noises.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.TRAP), "and makes no noise");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Враг в узком проходе зажимает игрока»: a player squeezes through an orderly's body (slower, nobody shoves them back);
	 * «Громила»'s body is solid.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void playersSqueezeThroughSoftBodies(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "soft_squeeze");
		Round round = SliceGameTests.start(helper, MENAGERIE, List.of(player), RoundOptions.instant(7103L));
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicReference<Double> speed = new AtomicReference<>();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " player " + player.position() + " squeezing " + round.enemies().squeezing())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					speed.set(player.getAttributeValue(Attributes.MOVEMENT_SPEED));
					Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(12, 1, 4)));
					orderly.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), at, 0.0F)
							.orElseThrow(() -> helper.assertionException("the orderly did not appear")));
					EnemyBrain brute = round.enemies().spawn(EnemyDefinition.BRUTE, List.of(), Vec3.atBottomCenterOf(round.toWorld(new BlockPos(28, 1, 6))), 0.0F)
							.orElseThrow(() -> helper.assertionException("«Громила» did not appear"));
					helper.assertTrue(!orderly.get().mob().solid(), "an orderly's body is soft");
					helper.assertTrue(brute.mob().solid(), "«Громила»'s body is solid: he blocks a passage");
					SliceGameTests.place(player, at.add(0.15, 0.0, 0.0));
				})
				.then("squeezing", () -> round.enemies().squeezing().contains(player.getUUID()), () -> {
					double now = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
					helper.assertTrue(Math.abs(now - speed.get() * 0.6) < 1e-6, "squeezing through, at 60 % of the speed: " + now + " of " + speed.get());
					SliceGameTests.place(player, orderly.get().mob().position().add(2.5, 0.0, 0.0));
				})
				.then("through", () -> !round.enemies().squeezing().contains(player.getUUID()), () -> {
					helper.assertTrue(Math.abs(player.getAttributeValue(Attributes.MOVEMENT_SPEED) - speed.get()) < 1e-6, "the speed back once out of it");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- Helpers -------------------------------------------------------------------------------------------

	private static Vec3 at(Round round, int x, int y, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, y, z)));
	}

	/** On the floor of Полигон-0 at map column (x, z), facing east, out of any fall. */
	private static void polygonStand(ServerPlayer player, Round round, int x, int z) {
		Vec3 pos = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
		player.snapTo(pos.x, pos.y, pos.z, EAST, 0.0F);
		player.setDeltaMovement(Vec3.ZERO);
		player.resetFallDistance();
		player.setOnGround(true);
	}

	private static DoorOpening opening(Round round, String door) {
		return Doors.opening(round.level(), SliceGameTests.object(round, door)).orElse(DoorOpening.CLOSED);
	}

	/** Whether an enemy's body is in a place enemies keep out of (a cabin, its doorway). */
	private static boolean kept(Round round, EnemyBrain brain) {
		return round.lifts().keepOut().stream().anyMatch(box -> box.intersects(brain.mob().getBoundingBox()));
	}

	private static Traps.Trap bearTrap(Round round) {
		return round.traps().standing().stream().filter(trap -> trap.kind() == TrapKind.BEAR_TRAP).findFirst()
				.orElseThrow(() -> new IllegalStateException("no bear trap in " + round.traps().standing()));
	}

	private static void dropLockPicks(ServerPlayer player) {
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			if (player.getInventory().getItem(slot).is(PolnochItems.LOCKPICK)) {
				player.getInventory().setItem(slot, ItemStack.EMPTY);
			}
		}
	}

	/** Standing on the floor of a map cell of the hospital, looking along a direction. */
	static final class HospitalStand {
		private HospitalStand() {
		}

		static void stand(ServerPlayer player, Round round, int x, int y, int z, float yaw) {
			Vec3 pos = at(round, x, y, z);
			player.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
			player.setOnGround(true);
		}
	}
}
