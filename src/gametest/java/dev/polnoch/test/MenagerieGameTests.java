package dev.polnoch.test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.camera.CameraBlock;
import dev.polnoch.command.TrialCommand;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.BehaviorNode;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trap.TrapKind;
import dev.polnoch.trial.DifficultyDefinition;
import dev.polnoch.trial.Lobby;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundCameras;
import dev.polnoch.trial.RoundListener;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.ThreatDirector;
import dev.polnoch.trial.TrialManager;
import dev.polnoch.trial.Traps;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * Server GameTests of stage 7 on «Зверинец» (polnoch:menagerie, tools/map_menagerie.py): every enemy plays its scenario
 * in its pen — «Громила», «Слухач», «Ползун», «Шептун», the orderly in every zone's dress — every trap does what the
 * Bible says, the cameras raise the alarm and go dark with their fuse, the players who dropped out watch them, the threat
 * director keeps lulls and peaks coming, and a difficulty scales the round. The coordinates are the plan's: keep them in
 * step. Every round is {@link RoundOptions#instant}: no enemy of the trial, a test brings its own.
 */
public class MenagerieGameTests {
	/** Batches of at most seven rounds, each with a pavilion of its own (there are eight). */
	static final String TRAPS = "polnoch-test:menagerie";
	static final String ENEMIES = "polnoch-test:menagerie_enemies";
	static final String SHOW = "polnoch-test:menagerie_show";
	/** v0.6.5: the traps that take an enemy out — a batch of their own (the batch of the traps has six rounds already). */
	static final String TURNED = "polnoch-test:menagerie_turned";
	static final Identifier MENAGERIE = Polnoch.id("menagerie");
	private static final float SOUTH = 0.0F;
	private static final float WEST = 90.0F;
	private static final float NORTH = 180.0F;
	private static final float EAST = -90.0F;

	/** The brute's hall: a locker on the north wall, the hall in front of it, the side room behind a gap one block wide. */
	private static final BlockPos LOCKER = new BlockPos(3, 1, 1);
	private static final BlockPos HALL = new BlockPos(10, 1, 3);
	private static final BlockPos SIDE_ROOM = new BlockPos(17, 1, 3);
	/** The crawler's way over the ceiling of its pen; its lair is the first point. */
	private static final int[][] CRAWL = {{49, 4, 1}, {38, 4, 1}, {38, 4, 10}, {49, 4, 10}};
	private static final BlockPos CLOSET_DOOR = new BlockPos(44, 1, 27);

	/** «Зверинец» sets one trap of every kind at one of its places, and hangs its cameras with their panels. */
	@GameTest(environment = SHOW, maxTicks = 2400)
	public void menagerieSetsEveryTrapAndCamera(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_setup");
		Round round = start(helper, List.of(player), RoundOptions.instant(7001L));

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " traps " + round.traps().standing() + " wires " + round.traps().wires())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					for (TrapKind kind : TrapKind.values()) {
						helper.assertValueEqual(round.traps().placed(kind), 1, "one trap of kind " + kind.id());
					}

					// v0.6.4: and the hospital's own, in the room south of the gallery.
					helper.assertValueEqual(round.traps().hung(), TrapKind.values().length, "one trap of every kind in all");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.TRAY).pos()).getValue(dev.polnoch.prop.GurneyBlock.TRAY), "a tray on a gurney");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.SPRING_DOOR).pos()).is(PolnochBlocks.DOOR_SPRING), "a spring over a door");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.MOTION_SENSOR).pos()).is(PolnochBlocks.MOTION_SENSOR), "a sensor on a wall");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.PHONE).pos()).is(PolnochBlocks.WALL_PHONE), "a phone on a wall");
					helper.assertTrue(trap(round, TrapKind.DOLL_LOCKER).mark().map(front -> round.level().getBlockState(front).is(PolnochBlocks.FLOOR_MARK)).orElse(false),
							"a doll's leg out from under a locker");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.NOISE_BOOK).pos()).is(PolnochBlocks.NOISE_BOOK), "a book on the floor");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.BEAR_TRAP).pos()).is(PolnochBlocks.BEAR_TRAP), "the jaws lie open");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.GAS).pos()).is(PolnochBlocks.GAS_VALVE), "the valve stands");
					helper.assertTrue(round.level().getBlockState(trap(round, TrapKind.DOLL).pos()).is(PolnochBlocks.SIGNAL_DOLL), "the doll sits");
					Traps.Trap bell = trap(round, TrapKind.BELL);
					helper.assertValueEqual(bell.pos(), round.toWorld(new BlockPos(43, 3, 27)), "the bell hangs over the closet's door");
					helper.assertTrue(round.level().getBlockState(bell.pos()).is(PolnochBlocks.DOOR_BELL), "the bell is there");
					helper.assertValueEqual(round.traps().wires().size(), 1, "one firecracker on its wire");
					helper.assertTrue(round.level().getBlockState(round.traps().wires().iterator().next()).is(PolnochBlocks.FIRECRACKER), "the firecracker");

					helper.assertValueEqual(round.cameras().cameras().size(), 2, "two cameras");

					for (RoundCameras.Camera camera : round.cameras().cameras()) {
						helper.assertTrue(camera.powered(), camera.id() + " has power");
						helper.assertTrue(camera.eye().map(eye -> !eye.isRemoved()).orElse(false), camera.id() + " has its eye");
						helper.assertTrue(round.level().getBlockState(camera.pos()).getValue(CameraBlock.POWERED), camera.id() + "'s lamp burns");
						helper.assertTrue(round.cameras().panel(camera.panel().orElseThrow()).map(RoundCameras.Panel::fuse).orElse(false),
								camera.id() + "'s panel has its fuse");
					}

					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(round.cameras().cameras().stream().allMatch(camera -> camera.eye().map(eye -> eye.isRemoved()).orElse(true)),
							"the eyes are taken down");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * «Капкан — держит, пока не освободит напарник»: the jaws snap on a player who steps in (a hurt, a noise), hold them in
	 * place, and open when a teammate holds the use key on the caught player.
	 */
	@GameTest(environment = TRAPS, maxTicks = 2400)
	public void bearTrapHoldsUntilATeammateOpensIt(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer caught = TestPlayers.join(server, "zoo_trap_a");
		ServerPlayer mate = TestPlayers.join(server, "zoo_trap_b");
		Round round = start(helper, List.of(caught, mate), RoundOptions.instant(7002L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<Traps.Trap> trap = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " trap " + trap.get() + " caught " + round.traps().caught(caught.getUUID()) + " at " + caught.position())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(mate, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(caught);
					TestPlayers.acceptTeleport(mate);
					trap.set(trap(round, TrapKind.BEAR_TRAP));
					noises.set((int) round.noiseCount());
					SliceGameTests.place(caught, Vec3.atBottomCenterOf(trap.get().pos()));
				})
				.then("snapped", () -> round.traps().caught(caught.getUUID()).isPresent(), () -> {
					helper.assertTrue(caught.getHealth() < caught.getMaxHealth(), "the jaws hurt");
					helper.assertTrue(!round.level().getBlockState(trap.get().pos()).getValue(dev.polnoch.trap.BearTrapBlock.OPEN), "the jaws are shut");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.TRAP
							&& noise.source().equals(Optional.of(caught.getUUID()))), "the snap is a noise of the player");
					helper.assertTrue(caught.getAttributeValue(Attributes.MOVEMENT_SPEED) < 1e-6, "the feet do not move");
					// A step away: the jaws hold.
					SliceGameTests.place(caught, Vec3.atBottomCenterOf(trap.get().pos()).add(1.5, 0, 0));
					mark.set(round.playTicks());
				})
				.then("held", () -> round.playTicks() >= mark.get() + 3, () -> {
					helper.assertTrue(caught.position().distanceTo(Vec3.atBottomCenterOf(trap.get().pos())) < 0.5, "held at the trap: " + caught.position());
					SliceGameTests.place(mate, caught.position().add(1.2, 0, 0));
					holding.set(new InteractionTarget.OfEntity(caught.getId()));
				})
				.then("opened", () -> round.traps().caught(caught.getUUID()).isEmpty(), () -> {
					holding.set(null);
					interactions.release(mate);
					helper.assertValueEqual(round.traps().disarmed(), 1, "a teammate opened it");
					helper.assertTrue(caught.getAttributeValue(Attributes.MOVEMENT_SPEED) > 0.01, "the feet are free");
					helper.assertTrue(round.level().getBlockState(trap.get().pos()).isAir(), "the trap is thrown aside");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, caught);
					TestPlayers.leave(server, mate);
				})
				.start();
	}

	/** «...или отмычка»: alone in the jaws, a player with a lock pick picks them open; without one, works them open by hand. */
	@GameTest(environment = TRAPS, maxTicks = 2400)
	public void bearTrapPickedOpenWithALockPick(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_pick");
		Round round = start(helper, List.of(player), RoundOptions.instant(7003L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<Traps.Trap> trap = new AtomicReference<>();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " trap " + trap.get())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					trap.set(trap(round, TrapKind.BEAR_TRAP));
					SliceGameTests.place(player, Vec3.atBottomCenterOf(trap.get().pos()));
				})
				.then("snapped", () -> round.traps().caught(player.getUUID()).isPresent(), () -> {
					for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
						if (player.getInventory().getItem(slot).is(PolnochItems.LOCKPICK)) {
							player.getInventory().setItem(slot, ItemStack.EMPTY);
						}
					}

					InteractionTarget target = new InteractionTarget.OfBlock(trap.get().pos());
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.trap.bear_trap.struggle",
							"alone and without a lock pick: the jaws are worked open by hand (v0.5.1)");
					player.getInventory().setItem(1, new ItemStack(PolnochItems.LOCKPICK));
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.trap.bear_trap.pick",
							"with a lock pick: pick it");
					holding.set(target);
				})
				.then("picked", () -> round.traps().caught(player.getUUID()).isEmpty(), () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertValueEqual(round.traps().disarmed(), 1, "picked open");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «Газ — вызывает помутнение»: a player at the valve lets the gas out; its cloud clouds whoever is in it. */
	@GameTest(environment = TRAPS, maxTicks = 2400)
	public void gasCloudsWhoeverComesNear(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_gas");
		Round round = start(helper, List.of(player), RoundOptions.instant(7004L));
		AtomicReference<Traps.Trap> gas = new AtomicReference<>();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " gas " + gas.get() + " clouded " + SliceGameTests.participant(round, player).gear().clouded())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					gas.set(trap(round, TrapKind.GAS));
					helper.assertTrue(!SliceGameTests.participant(round, player).gear().clouded(), "clear-headed at first");
					SliceGameTests.place(player, Vec3.atBottomCenterOf(gas.get().pos()).add(1.0, 0, 0));
				})
				.then("let out", () -> !gas.get().armed(), () -> {
					helper.assertValueEqual(round.traps().triggered(), 1, "set off");
					helper.assertTrue(gas.get().gassing(round.playTicks()), "the cloud hangs");
				})
				.then("clouded", () -> SliceGameTests.participant(round, player).gear().clouded(), () -> {
					// Stage 9: the clouding is the client's own picture (the time left goes to it), no vanilla nausea.
					helper.assertTrue(!player.hasEffect(MobEffects.NAUSEA) && player.getAttached(PolnochAttachments.GEAR).clouded() > 0,
							"the clouding shows on the client");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Сигнальная кукла — кричит, когда к ней подходят»: creeping up crouching within its crouch range is safe, walking up
	 * makes it scream (a loud noise of the player); then a hold silences it for good.
	 */
	@GameTest(environment = TRAPS, maxTicks = 2400)
	public void dollScreamsAtWalkersAndIsSilenced(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_doll");
		Round round = start(helper, List.of(player), RoundOptions.instant(7005L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<Traps.Trap> doll = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " doll " + doll.get() + " player " + player.position())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					doll.set(trap(round, TrapKind.DOLL));
					player.setShiftKeyDown(true);
					SliceGameTests.place(player, Vec3.atBottomCenterOf(doll.get().pos()).add(2.0, 0, 0));
					noises.set((int) round.noiseCount());
					mark.set(round.playTicks());
				})
				.then("crept up", () -> round.playTicks() >= mark.get() + 10, () -> {
					helper.assertValueEqual(round.traps().triggered(), 0, "crouching at two blocks: quiet");
					player.setShiftKeyDown(false);
				})
				.then("screamed", () -> round.traps().triggered() == 1, () -> {
					Noise scream = round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.TRAP).findFirst()
							.orElseThrow(() -> helper.assertionException("the doll made no noise"));
					helper.assertTrue(scream.radius() >= 20.0, "a scream heard far: " + scream);
					helper.assertValueEqual(scream.source(), Optional.of(player.getUUID()), "the noise is the player's");
					holding.set(new InteractionTarget.OfBlock(doll.get().pos()));
				})
				.then("silenced", () -> round.traps().disarmed() == 1, () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertTrue(round.level().getBlockState(doll.get().pos()).isAir(), "the doll is taken away");
					helper.assertTrue(!round.traps().isTrap(doll.get().pos()), "no trap there now");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «Дверь с колокольчиком»: the bell rings every time its door opens; a hold takes it down. */
	@GameTest(environment = TRAPS, maxTicks = 2400)
	public void bellRingsWhenItsDoorOpens(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_bell");
		Round round = start(helper, List.of(player), RoundOptions.instant(7006L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<Traps.Trap> bell = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " bell " + bell.get())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					bell.set(trap(round, TrapKind.BELL));
					SliceGameTests.place(player, Vec3.atBottomCenterOf(round.toWorld(CLOSET_DOOR.west())));
					noises.set((int) round.noiseCount());
					Doors.set(round.level(), round.toWorld(CLOSET_DOOR), DoorOpening.OPEN);
				})
				.then("rang", () -> round.traps().triggered() == 1, () -> {
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.TRAP
							&& noise.source().equals(Optional.of(player.getUUID()))), "the ring is the player's noise");
					helper.assertTrue(bell.get().armed(), "the bell stays");
					Doors.set(round.level(), round.toWorld(CLOSET_DOOR), DoorOpening.CLOSED);
					holding.set(new InteractionTarget.OfBlock(bell.get().pos()));
				})
				.then("taken down", () -> round.traps().disarmed() == 1, () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertTrue(round.level().getBlockState(bell.get().pos()).isAir(), "the bell is gone");
					noises.set((int) round.noiseCount());
					Doors.set(round.level(), round.toWorld(CLOSET_DOOR), DoorOpening.OPEN);
					helper.assertValueEqual(round.traps().triggered(), 1, "nothing rings any more");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «Хлопушка — громкий звук и оглушение»: crouching over its wire is safe; walking into it bangs and stuns. */
	@GameTest(environment = TRAPS, maxTicks = 2400)
	public void firecrackerBangsAndStuns(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_cracker");
		Round round = start(helper, List.of(player), RoundOptions.instant(7007L));
		AtomicReference<BlockPos> wire = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " wire " + wire.get() + " player " + player.position())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					wire.set(round.traps().wires().iterator().next());
					player.setShiftKeyDown(true);
					SliceGameTests.place(player, Vec3.atBottomCenterOf(wire.get()));
					noises.set((int) round.noiseCount());
					mark.set(round.playTicks());
				})
				.then("crouched over", () -> round.playTicks() >= mark.get() + 5, () -> {
					helper.assertValueEqual(round.traps().triggered(), 0, "crouching over it is safe");
					player.setShiftKeyDown(false);
				})
				.then("bang", () -> round.traps().triggered() == 1, () -> {
					Noise bang = round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.TRAP).findFirst()
							.orElseThrow(() -> helper.assertionException("no bang"));
					helper.assertTrue(bang.radius() > round.balance().noiseRadius().thrownItem(), "louder than a tripwire: " + bang);
					helper.assertTrue(player.hasEffect(MobEffects.SLOWNESS), "stunned: slowed");
					helper.assertTrue(player.hasEffect(MobEffects.DARKNESS), "stunned: the eyes go dark");
					helper.assertTrue(!round.traps().isWire(wire.get()), "the wire is gone");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * v0.6.5 (stage 24, «...а иногда и обратить против врага»): a calm enemy steps round an armed bear trap — but an enemy
	 * whose feet land in its jaws (one that rushes on runs straight in) is held there for the trap's {@code enemy_seconds};
	 * the snap is nobody's noise, the trap is spent, and nobody needs to step round it any more.
	 */
	@GameTest(environment = TURNED, maxTicks = 2400)
	public void bearTrapHoldsAnEnemy(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_jaws_enemy");
		Round round = start(helper, List.of(player), RoundOptions.instant(7021L));
		AtomicReference<Traps.Trap> trap = new AtomicReference<>();
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " trap " + trap.get() + " turned " + round.traps().turned() + " " + describe(orderly.get(), player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					trap.set(trap(round, TrapKind.BEAR_TRAP));
					helper.assertTrue(round.avoided(trap.get().pos()), "a calm enemy steps round an armed bear trap");
					noises.set((int) round.noiseCount());
					orderly.set(spawn(round, EnemyDefinition.ORDERLY, Vec3.atBottomCenterOf(trap.get().pos()), NORTH, Optional.empty()));
				})
				.then("caught", () -> orderly.get().immobilized(), () -> {
					BlockPos jaws = trap.get().pos();
					helper.assertTrue(!round.level().getBlockState(jaws).getValue(dev.polnoch.trap.BearTrapBlock.OPEN), "the jaws are shut");
					helper.assertTrue(!round.traps().standing().contains(trap.get()), "the trap is spent");
					helper.assertTrue(!round.avoided(jaws), "nothing to step round any more");
					helper.assertValueEqual(round.traps().turned(), 1, "a trap took an enemy out");
					helper.assertValueEqual(round.traps().triggered(), 0, "no player set it off");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.TRAP && noise.source().isEmpty()),
							"the snap is nobody's noise");
					mark.set(round.playTicks());
				})
				.then("held a while", () -> round.playTicks() >= mark.get() + trap.get().definition().enemyTicks() - 20, () ->
						helper.assertTrue(orderly.get().immobilized(), "still held, a second before its time"))
				.then("let go", () -> !orderly.get().immobilized(), () -> {
					helper.assertTrue(round.playTicks() - mark.get() <= trap.get().definition().enemyTicks() + 2, "let go in its time");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** v0.6.5: gas clouds an enemy too — in the cloud it loses everyone at once and goes at half its speed. */
	@GameTest(environment = TURNED, maxTicks = 2400)
	public void gasTakesAnEnemyOut(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_gas_enemy");
		Round round = start(helper, List.of(player), RoundOptions.instant(7022L));
		AtomicReference<Traps.Trap> gas = new AtomicReference<>();
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicReference<Vec3> away = new AtomicReference<>();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " gas " + gas.get() + " turned " + round.traps().turned() + " " + describe(orderly.get(), player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					away.set(player.position());
					gas.set(trap(round, TrapKind.GAS));
					SliceGameTests.place(player, Vec3.atBottomCenterOf(gas.get().pos()).add(1.0, 0, 0));
				})
				.then("let out", () -> !gas.get().armed(), () -> {
					// The player runs back where they came from; an orderly after them, held in the cloud where it stands.
					SliceGameTests.place(player, away.get());
					Vec3 at = Vec3.atBottomCenterOf(gas.get().pos()).add(1.0, 0, 0);
					orderly.set(spawn(round, EnemyDefinition.ORDERLY, at, NORTH, Optional.empty()));
					orderly.get().hunt(player, at);
					orderly.get().immobilize(200);
					helper.assertValueEqual(orderly.get().target(), Optional.of(player.getUUID()), "it is after the player");
				})
				.then("dazed", () -> orderly.get().slowed() && round.traps().turned() == 1, () -> {
					helper.assertTrue(orderly.get().target().isEmpty(), "in the cloud it lost everyone: " + orderly.get().target());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * v0.6.5: a calm enemy steps over a firecracker's wire, as over a tripwire; one that rushes on sets it off — the bang
	 * is nobody's, and the enemy is stunned for {@code stun_seconds}.
	 */
	@GameTest(environment = TURNED, maxTicks = 2400)
	public void firecrackerStunsARushingEnemy(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_cracker_enemy");
		Round round = start(helper, List.of(player), RoundOptions.instant(7023L));
		AtomicReference<BlockPos> wire = new AtomicReference<>();
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " wire " + wire.get() + " turned " + round.traps().turned() + " " + describe(orderly.get(), player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					wire.set(round.traps().wires().stream().filter(round.traps()::isFirecracker).findFirst()
							.orElseThrow(() -> helper.assertionException("no firecracker wire")));
					// The player where they came into the menagerie, well away; a calm orderly at its post on the wire.
					orderly.set(spawn(round, EnemyDefinition.ORDERLY, Vec3.atBottomCenterOf(wire.get()), NORTH, Optional.empty()));
					noises.set((int) round.noiseCount());
					mark.set(round.playTicks());
				})
				.then("stepped over", () -> round.playTicks() >= mark.get() + 10, () -> {
					helper.assertTrue(round.traps().isWire(wire.get()), "a calm enemy steps over the wire");
					helper.assertValueEqual(round.traps().turned(), 0, "nothing went off");
					// Now it rushes on from the wire, after the player.
					orderly.get().hunt(player, Vec3.atBottomCenterOf(wire.get()));
				})
				.then("bang", () -> round.traps().turned() == 1, () -> {
					helper.assertTrue(!round.traps().isWire(wire.get()), "the wire is gone");
					helper.assertTrue(orderly.get().stunned(), "the enemy is stunned");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.TRAP && noise.source().isEmpty()),
							"the bang is nobody's noise");
					helper.assertValueEqual(round.traps().triggered(), 0, "no player set it off");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Громила»: it does not fit through the gap one block wide into its side room (an orderly does), it smashes the
	 * locker it saw a player get into and takes the player out of the wreck; a stun only slows it and makes it let go.
	 * The player gets into the locker only once the brute has made them out in the open and turned to look at them: it
	 * must see them get in, and it remembers a sighting for {@code EnemyBrain.ENTER_MEMORY} ticks only. Getting in at
	 * once, the player was in the locker before the light of the block over them reached the brute's eyes on a fresh
	 * server (the release run of 0.4.0); getting in at its first glimpse, the brute at its post was still sweeping its
	 * head from side to side and sometimes looked away just as the door shut (a run of stage 8), and it never came.
	 */
	@GameTest(environment = ENEMIES, maxTicks = 2400)
	public void bruteSmashesLockersAndKeepsToWideWays(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_brute");
		Round round = start(helper, List.of(player), RoundOptions.instant(7008L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<EnemyBrain> brute = new AtomicReference<>();
		Set<EnemyState> states = EnumSet.noneOf(EnemyState.class);

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " " + describe(brute.get(), player) + " hiding " + SliceGameTests.participant(round, player).concealment().hiding())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}

					if (brute.get() != null) {
						states.add(brute.get().state());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.enemies().forceRolls(0.0);
					EnemyBrain orderly = spawn(round, EnemyDefinition.ORDERLY, at(round, HALL), EAST, Optional.empty());
					EnemyBrain wide = spawn(round, EnemyDefinition.BRUTE, at(round, new BlockPos(4, 1, 8)), NORTH, Optional.empty());
					helper.assertTrue(paths(orderly).find(round.toWorld(HALL), round.toWorld(SIDE_ROOM), 0.5, false).isPresent(),
							"an orderly squeezes through the gap");
					helper.assertTrue(paths(wide).find(round.toWorld(HALL), round.toWorld(SIDE_ROOM), 0.5, false).isEmpty(),
							"the brute does not fit through it");
					round.enemies().remove(orderly);
					brute.set(wide);
					round.level().setBlockAndUpdate(round.toWorld(LOCKER.south().above(2)), Blocks.LIGHT.defaultBlockState());
					SliceGameTests.place(player, at(round, LOCKER.south()));
					player.setYRot(NORTH);
				})
				.then("seen in the open", () -> {
					// It has made them out and turned to look at them (alert, or coming to check): it stares now, instead of
					// sweeping its head from side to side at its post — so it sees them get in.
					EnemyState state = brute.get().state();
					return state == EnemyState.ALERT || state == EnemyState.INVESTIGATE || state == EnemyState.CHASE;
				}, () -> holding.set(new InteractionTarget.OfBlock(round.toWorld(LOCKER).above())))
				.then("shut in", () -> SliceGameTests.participant(round, player).concealment().hiding() == HidingKind.LOCKER, () -> {
					holding.set(null);
					interactions.release(player);
				})
				.then("smashed", () -> round.level().getBlockState(round.toWorld(LOCKER)).isAir(), () -> {
					helper.assertTrue(states.contains(EnemyState.HIDING_SEARCH), "it came to search: " + states);
					helper.assertTrue(round.level().getBlockState(round.toWorld(LOCKER).above()).isAir(), "both halves are gone");
					helper.assertTrue(SliceGameTests.participant(round, player).concealment().hiding() == HidingKind.NONE, "the player is out in the open");
					helper.assertTrue(brute.get().mob().gestures(EnemyGesture.SMASH) >= 1, "stage 8: the fists came down on it");
				})
				.then("grabbed", () -> round.enemies().grabbed(player.getUUID()), () -> {
					brute.get().stun(100);
					helper.assertTrue(!brute.get().stunned(), "a stun does not stop it");
					helper.assertTrue(brute.get().slowed(), "a stun slows it");
					helper.assertTrue(!round.enemies().grabbed(player.getUUID()), "and it lets go");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «Громила — хватает и швыряет»: in its grip a player is thrown, hurt, after the grab's time. */
	@GameTest(environment = ENEMIES, maxTicks = 2400)
	public void bruteGrabsAndThrows(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_throw");
		Round round = start(helper, List.of(player), RoundOptions.instant(7009L));
		List<TrialEvent> events = new ArrayList<>();
		RoundListener listener = record(round, events);
		AtomicReference<EnemyBrain> brute = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(brute.get(), player) + " events " + events)
				.cleanup(() -> {
					TrialManager.removeListener(listener);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.level().setBlockAndUpdate(round.toWorld(new BlockPos(8, 3, 8)), Blocks.LIGHT.defaultBlockState());
					SliceGameTests.place(player, at(round, new BlockPos(8, 1, 7)));
					brute.set(spawn(round, EnemyDefinition.BRUTE, at(round, new BlockPos(8, 1, 10)), NORTH, Optional.empty()));
				})
				.then("grabbed", () -> round.enemies().grabbed(player.getUUID()), () -> {
				})
				.then("thrown", () -> events.stream().anyMatch(event -> event.kind() == EventKind.THROWN), () -> {
					helper.assertTrue(!round.enemies().grabbed(player.getUUID()), "out of its grip");
					helper.assertTrue(player.getHealth() < player.getMaxHealth(), "the throw hurts");
					helper.assertValueEqual(brute.get().mob().gestures(EnemyGesture.THROW), 1, "stage 8: the throw was played");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Слухач — слепой»: a player standing in the light in front of it is not seen; it stops and listens now and then; a
	 * quiet voice it hears from afar, and it rushes to look.
	 */
	@GameTest(environment = ENEMIES, maxTicks = 2400)
	public void listenerIsBlindButHearsTheVoice(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_listener");
		Round round = start(helper, List.of(player), RoundOptions.instant(7010L));
		AtomicReference<EnemyBrain> listener = new AtomicReference<>();
		Set<EnemyState> states = EnumSet.noneOf(EnemyState.class);
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " " + describe(listener.get(), player) + " states " + states)
				.everyTick(() -> {
					if (listener.get() != null) {
						states.add(listener.get().state());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.level().setBlockAndUpdate(round.toWorld(new BlockPos(29, 3, 6)), Blocks.LIGHT.defaultBlockState());
					SliceGameTests.place(player, at(round, new BlockPos(29, 1, 6)));
					listener.set(spawn(round, EnemyDefinition.LISTENER, at(round, new BlockPos(29, 1, 9)), NORTH,
							Optional.empty(), new int[] {24, 1, 9}, new int[] {33, 1, 9}));
					mark.set(round.playTicks());
				})
				.then("not seen", () -> round.playTicks() >= mark.get() + 80, () -> {
					helper.assertTrue(listener.get().awareness(player.getUUID()) < 0.05, "blind: it does not see a player 3 blocks away in the light");
					helper.assertTrue(!states.contains(EnemyState.CHASE), "no chase");
					SliceGameTests.place(player, at(round, new BlockPos(33, 1, 4)));
				})
				.then("listens", () -> listener.get().state() == EnemyState.LISTEN, () -> {
					helper.assertValueEqual(listener.get().activeNode(), Optional.of(BehaviorNode.Type.LISTEN), "its leaf 'listen' runs");
					// A quiet word across the room.
					round.noise(player.position().add(0, 1.6, 0), NoiseKind.VOICE, 10.0, Optional.of(player.getUUID()));
				})
				.then("rushes", () -> listener.get().state() == EnemyState.INVESTIGATE || listener.get().state() == EnemyState.ALERT, () -> {
					helper.assertTrue(listener.get().interest().map(point -> point.distanceTo(player.position()) < 4.0).orElse(false),
							"to the voice: " + listener.get().interest());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Ползун»: it crawls its way over the ceiling, drops on a player below it, grabs them and drags them to its lair; a
	 * lamp switched on at it sends it fleeing into the dark.
	 */
	@GameTest(environment = ENEMIES, maxTicks = 2400)
	public void crawlerCrawlsDropsAndFleesTheLight(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_crawler");
		Round round = start(helper, List.of(player), RoundOptions.instant(7011L));
		AtomicReference<EnemyBrain> crawler = new AtomicReference<>();
		Set<EnemyState> states = EnumSet.noneOf(EnemyState.class);
		AtomicBoolean ceiling = new AtomicBoolean();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger lamp = new AtomicInteger(-1);

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " " + describe(crawler.get(), player) + " states " + states + " climb "
						+ (crawler.get() == null ? "-" : crawler.get().mob().climb()))
				.everyTick(() -> {
					if (crawler.get() != null) {
						states.add(crawler.get().state());
						ceiling.compareAndSet(false, crawler.get().mob().climb() == dev.polnoch.enemy.EnemyEntity.CEILING);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					// The player waits in the corridor, out of its pen.
					SliceGameTests.place(player, at(round, new BlockPos(30, 1, 14)));
					Vec3 start = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(CRAWL[0][0], CRAWL[0][1], CRAWL[0][2])));
					crawler.set(spawn(round, EnemyDefinition.CRAWLER, start, WEST, Optional.empty(), CRAWL));
					mark.set(round.playTicks());
				})
				.then("crawled", () -> round.playTicks() >= mark.get() + 120, () -> {
					Vec3 at = crawler.get().mob().position();
					helper.assertTrue(ceiling.get(), "it clung to the ceiling");
					helper.assertTrue(at.y - round.toWorld(BlockPos.ZERO).getY() > 3.0, "it stays up: " + at);
					helper.assertTrue(at.distanceTo(Vec3.atBottomCenterOf(round.toWorld(new BlockPos(CRAWL[0][0], CRAWL[0][1], CRAWL[0][2])))) > 2.0,
							"it moved along its way: " + at);
					// The player walks in under it.
					Vec3 below = new Vec3(at.x, round.toWorld(BlockPos.ZERO).getY() + 1.0, at.z);
					SliceGameTests.place(player, below.add(1.0, 0, 0));
				})
				.then("dropped", () -> states.contains(EnemyState.AMBUSH), () -> {
				})
				.then("grabbed", () -> round.enemies().grabbed(player.getUUID()) || SliceGameTests.participant(round, player).role() == PlayerRole.DOWNED, () -> {
					helper.assertTrue(crawler.get().definition().behavior().drags(), "a crawler drags");
				})
				.then("let go", () -> !round.enemies().grabbed(player.getUUID()), () -> {
					round.level().setBlockAndUpdate(BlockPos.containing(crawler.get().mob().position()), Blocks.LIGHT.defaultBlockState());
					lamp.set(round.playTicks());
				})
				.then("fled", () -> states.contains(EnemyState.FLEE), () -> {
					helper.assertTrue(round.playTicks() - lamp.get() < 200, "the light sent it away at once");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Шептун — крадёт батарею, держаться вместе»: it leaves two players who stand together alone; when one of them is
	 * left alone, it creeps up and takes the charge of their night vision.
	 */
	@GameTest(environment = ENEMIES, maxTicks = 3600)
	public void whispererStealsFromTheLoneOnly(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer lone = TestPlayers.join(server, "zoo_whisper_a");
		ServerPlayer friend = TestPlayers.join(server, "zoo_whisper_b");
		Round round = start(helper, List.of(lone, friend), RoundOptions.instant(7012L));
		List<TrialEvent> events = new ArrayList<>();
		RoundListener listener = record(round, events);
		AtomicReference<EnemyBrain> whisperer = new AtomicReference<>();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(whisperer.get(), lone) + " battery " + SliceGameTests.participant(round, lone).gear().battery())
				.cleanup(() -> {
					TrialManager.removeListener(listener);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(lone);
					TestPlayers.acceptTeleport(friend);
					SliceGameTests.participant(round, lone).gear().setBattery(lone, 1.0);
					SliceGameTests.place(lone, at(round, new BlockPos(55, 1, 5)));
					SliceGameTests.place(friend, at(round, new BlockPos(56, 1, 5)));
					whisperer.set(spawn(round, EnemyDefinition.WHISPERER, at(round, new BlockPos(60, 1, 9)), NORTH, Optional.empty(),
							new int[] {54, 1, 3}, new int[] {60, 1, 3}, new int[] {60, 1, 9}, new int[] {54, 1, 9}));
					mark.set(round.playTicks());
				})
				.then("left the pair alone", () -> round.playTicks() >= mark.get() + 600, () -> {
					helper.assertTrue(events.stream().noneMatch(event -> event.kind() == EventKind.STOLEN), "two together: nothing stolen");
					SliceGameTests.place(friend, at(round, new BlockPos(10, 1, 14)));
				})
				.then("stolen", () -> events.stream().anyMatch(event -> event.kind() == EventKind.STOLEN), () -> {
					double battery = SliceGameTests.participant(round, lone).gear().battery();
					helper.assertTrue(Math.abs(battery - 0.6) < 0.05, "it took 40 percent of the charge: " + battery);
					helper.assertTrue(events.stream().filter(event -> event.kind() == EventKind.STOLEN).allMatch(event -> event.player()
							.equals(Optional.of(lone.getUUID()))), "from the one alone");
					helper.assertTrue(whisperer.get().mob().gestures(EnemyGesture.STEAL) >= 1, "stage 8: the snatch was played");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, lone);
					TestPlayers.leave(server, friend);
				})
				.start();
	}

	/** The orderly of every zone wears its dress ({@code look}); an unknown dress falls back to the file's. */
	@GameTest(environment = ENEMIES, maxTicks = 2400)
	public void orderliesWearTheirZonesDress(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_looks");
		Round round = start(helper, List.of(player), RoundOptions.instant(7013L));

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					int x = 53;

					for (String look : EnemyDefinition.LOOKS) {
						EnemyBrain orderly = spawn(round, EnemyDefinition.ORDERLY, at(round, new BlockPos(x, 1, 24)), NORTH, Optional.of(look),
								new int[] {x, 1, 24});
						helper.assertValueEqual(orderly.mob().look(), look, "the orderly in the dress " + look);
						x += 2;
					}

					EnemyBrain plain = spawn(round, EnemyDefinition.ORDERLY, at(round, new BlockPos(57, 1, 27)), NORTH, Optional.of("tuxedo"),
							new int[] {57, 1, 27});
					helper.assertValueEqual(plain.mob().look(), EnemyDefinition.DEFAULT_LOOK, "an unknown dress: the file's");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Камера наблюдения»: a player in its cone and in the light is spotted in about a second; the alarm calls the
	 * nearest orderly and counts as being spotted. With the fuse of its panel knocked out it is dark and sees nothing.
	 */
	@GameTest(environment = SHOW, maxTicks = 2400)
	public void cameraRaisesTheAlarmUntilItsFuseIsOut(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_camera");
		Round round = start(helper, List.of(player), RoundOptions.instant(7014L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " camera " + round.cameras().camera("cam_hall") + " meter "
						+ round.cameras().camera("cam_hall").map(camera -> camera.meter(player.getUUID())).orElse(-1) + " alarms " + round.cameras().alarms()
						+ " " + describe(orderly.get(), player))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					orderly.set(spawn(round, EnemyDefinition.ORDERLY, at(round, new BlockPos(20, 1, 27)), WEST, Optional.empty(), new int[] {20, 1, 27}));
					round.level().setBlockAndUpdate(round.toWorld(new BlockPos(12, 3, 22)), Blocks.LIGHT.defaultBlockState());
					SliceGameTests.place(player, at(round, new BlockPos(12, 1, 22)));
					mark.set(round.playTicks());
				})
				.then("alarm", () -> round.cameras().alarms() == 1, () -> {
					helper.assertTrue(round.playTicks() - mark.get() <= 200, "spotted within ten seconds of sweeping: " + (round.playTicks() - mark.get()));
					helper.assertTrue(round.enemies().detections() >= 1, "counts as being spotted");
				})
				.then("called", () -> orderly.get().state() != EnemyState.PATROL && orderly.get().state() != EnemyState.IDLE, () -> {
					round.enemies().remove(orderly.get());
					SliceGameTests.place(player, Vec3.atBottomCenterOf(round.toWorld(new BlockPos(23, 1, 28))));
					player.setYRot(SOUTH);
					player.setXRot(20.0F);
					holding.set(new InteractionTarget.OfBlock(round.toWorld(new BlockPos(23, 2, 29))));
				})
				.then("fuse out", () -> round.cameras().camera("cam_hall").map(camera -> !camera.powered()).orElse(false), () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertTrue(!round.level().getBlockState(round.toWorld(new BlockPos(12, 4, 17))).getValue(CameraBlock.POWERED), "its lamp is out");
					helper.assertTrue(round.cameras().camera("cam_gallery").map(RoundCameras.Camera::powered).orElse(false), "the other camera still works");
					SliceGameTests.place(player, at(round, new BlockPos(12, 1, 22)));
					mark.set(round.playTicks());
				})
				.then("dark", () -> round.playTicks() >= mark.get() + 300, () -> {
					helper.assertValueEqual(round.cameras().alarms(), 1, "a dark camera raises no alarm");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Выбывшие становятся операторами»: a player who dropped out switches between the cameras (the module key: the next),
	 * sees through the camera's eye, puts a mark for the team from there, and is moved on when the camera's fuse goes.
	 */
	@GameTest(environment = SHOW, maxTicks = 2400)
	public void operatorsWatchTheCameras(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer playing = TestPlayers.join(server, "zoo_op_a");
		ServerPlayer operator = TestPlayers.join(server, "zoo_op_b");
		Round round = start(helper, List.of(playing, operator), RoundOptions.instant(7015L));

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " operating " + round.cameras().operating(operator.getUUID()) + " camera " + operator.getCamera())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(playing);
					TestPlayers.acceptTeleport(operator);
					round.onGearKey(playing, GearKeyPayload.Key.CAMERA_NEXT);
					helper.assertTrue(!round.cameras().operating(playing.getUUID()), "a player in play watches no camera");
					round.setRoleFromCommand(operator, PlayerRole.OUT);
				})
				.then("out", () -> SliceGameTests.participant(round, operator).role() == PlayerRole.OUT, () -> {
					round.onGearKey(operator, GearKeyPayload.Key.CAMERA_NEXT);
					RoundCameras.Camera hall = round.cameras().camera("cam_hall").orElseThrow();
					helper.assertTrue(round.cameras().operating(operator.getUUID()), "at the cameras");
					helper.assertTrue(operator.getCamera() == hall.eye().orElseThrow(), "through the first camera's eye");
					round.onGearKey(operator, GearKeyPayload.Key.CAMERA_NEXT);
					RoundCameras.Camera gallery = round.cameras().camera("cam_gallery").orElseThrow();
					helper.assertTrue(operator.getCamera() == gallery.eye().orElseThrow(), "the next camera");
					Vec3 mark = gallery.eyePos().add(0, -3.0, 4.0);
					helper.assertTrue(round.pings().request(operator, mark, -1).isPresent(), "a mark from the camera");
					round.cameras().knockOut(playing, round.cameras().panel("panel_gallery").orElseThrow());
				})
				.then("moved on", () -> round.cameras().camera("cam_hall").flatMap(RoundCameras.Camera::eye).map(eye -> operator.getCamera() == eye).orElse(false),
						() -> {
							helper.assertTrue(round.cameras().operating(operator.getUUID()), "still at the cameras");
							round.finish(RoundOutcome.ABORTED);
						})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(operator.getCamera() == operator, "back in their own eyes");
					TestPlayers.leave(server, playing);
					TestPlayers.leave(server, operator);
				})
				.start();
	}

	/**
	 * «Режиссёр угрозы»: a lull (nobody tense for the trial's lull_seconds) costs rating and brings one of the director's
	 * enemies in, far from the team; a peak of tension raises the multiplier; after the peak and a relaxation the enemy
	 * nobody sees is taken away again. The results show the rating.
	 */
	@GameTest(environment = SHOW, maxTicks = 3000)
	public void threatDirectorKeepsLullsAndPeaksComing(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_director");
		Round round = start(helper, List.of(player), RoundOptions.instant(7016L));
		List<TrialEvent> events = new ArrayList<>();
		RoundListener listener = record(round, events);
		AtomicInteger rating = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " phase " + round.threat().phase() + " tension " + round.threat().team() + " rating " + round.threat().rating()
						+ " brought " + round.threat().brought() + " withdrawn " + round.threat().withdrawn())
				.cleanup(() -> {
					TrialManager.removeListener(listener);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertTrue(!round.threat().active(), "no director without the trial's enemies");
					// In the brute's side room: nobody sees the corridor from there.
					SliceGameTests.place(player, at(round, SIDE_ROOM));
					round.threat().force();
					helper.assertTrue(round.threat().active(), "forced on");
					helper.assertValueEqual(round.threat().rating(), 50, "the show starts at 50");
				})
				.then("lull", () -> round.threat().brought() == 1, () -> {
					helper.assertValueEqual(round.threat().lulls(), 1, "one lull");
					helper.assertTrue(round.threat().rating() < 40, "a lull costs rating: " + round.threat().rating());
					helper.assertTrue(events.stream().anyMatch(event -> event.kind() == EventKind.ON_AIR && event.id().equals("lull")), "«Диктор» spoke");
					EnemyBrain extra = round.threat().extras().getFirst();
					helper.assertTrue(extra.mob().position().distanceTo(player.position()) >= 12.0, "it came in far from the team");
					rating.set(round.threat().rating());
					round.threat().scare(player.getUUID(), 1.0);
				})
				.then("peak", () -> round.threat().phase() == ThreatDirector.Phase.PEAK, () -> {
					helper.assertTrue(events.stream().anyMatch(event -> event.kind() == EventKind.THREAT_PHASE && event.id().equals("peak")), "the phase is posted");
				})
				.then("withdrawn", () -> round.threat().withdrawn() == 1, () -> {
					helper.assertValueEqual(round.threat().phase(), ThreatDirector.Phase.RELAX, "it takes its enemy away while the team relaxes");
					helper.assertTrue(round.threat().multiplier() > 1.0, "risk raised the multiplier: " + round.threat().multiplier());
					helper.assertTrue(round.threat().extras().isEmpty(), "no extra enemy left");
					helper.assertTrue(SliceGameTests.participant(round, player) != null, "the player is still in");
					helper.assertTrue(round.resultsFor(SliceGameTests.participant(round, player)).onAir() >= 0, "the results show the rating");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Масштабирование под уровень сложности»: a hard round sets one and a half times the traps (rounded, as far as the
	 * map has places) and its enemies are faster and sharper; a lobby's host switches the difficulty while the room waits.
	 */
	@GameTest(environment = SHOW, maxTicks = 2400)
	public void difficultyScalesTheRound(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "zoo_hard");
		Round round = start(helper, List.of(player), RoundOptions.instant(7017L).withDifficulty(DifficultyDefinition.HARD));

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " traps " + round.traps().standing())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertValueEqual(round.difficultyId(), DifficultyDefinition.HARD, "a hard round");
					helper.assertValueEqual(round.traps().placed(TrapKind.BEAR_TRAP), 2, "two bear traps for one");
					helper.assertValueEqual(round.traps().placed(TrapKind.DOLL), 2, "two dolls for one");
					helper.assertValueEqual(round.traps().placed(TrapKind.BELL), 1, "one bell: one door");
					EnemyDefinition file = ContentManager.ENEMY.get(EnemyDefinition.ORDERLY).orElseThrow();
					EnemyBrain orderly = spawn(round, EnemyDefinition.ORDERLY, at(round, new BlockPos(55, 1, 24)), NORTH, Optional.empty(), new int[] {55, 1, 24});
					helper.assertTrue(orderly.definition().speeds().chase() > file.speeds().chase() * 1.05, "faster: " + orderly.definition().speeds());
					helper.assertTrue(orderly.definition().senses().sightMultiplier() > file.senses().sightMultiplier() * 1.1, "sharper sight");
					helper.assertTrue(Lobby.difficulties().containsAll(DifficultyDefinition.ORDER), "the lobby offers the three");
					helper.assertValueEqual(TrialCommand.difficultyId(Identifier.parse("hard")), DifficultyDefinition.HARD,
							"a command's «hard» is the mod's");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** The files of stage 7: the new nodes of the trees, the new enemies, the traps and the difficulties are checked. */
	@GameTest(environment = SHOW, maxTicks = 100)
	public void stageSevenContentIsChecked(GameTestHelper helper) {
		for (Identifier enemy : List.of(EnemyDefinition.BRUTE, EnemyDefinition.LISTENER, EnemyDefinition.CRAWLER, EnemyDefinition.WHISPERER)) {
			helper.assertTrue(ContentManager.ENEMY.get(enemy).isPresent(), "enemy " + enemy + " is loaded");
		}

		helper.assertTrue(ContentManager.ENEMY.get(EnemyDefinition.BRUTE).orElseThrow().behavior().wide(), "the brute is wide");
		helper.assertTrue(ContentManager.ENEMY.get(EnemyDefinition.CRAWLER).orElseThrow().behavior().climbs(), "the crawler climbs");
		helper.assertTrue(ContentManager.ENEMY.get(EnemyDefinition.WHISPERER).orElseThrow().steal().isPresent(), "the whisperer steals");
		helper.assertValueEqual(ContentManager.TRAP.entries().size(), TrapKind.values().length, "a file for every trap");
		helper.assertValueEqual(ContentManager.DIFFICULTY.entries().size(), 3, "three difficulties");

		String tree = """
				{"root": {"type": "selector", "children": [{"type": "stunned"}, {"type": "cooldown", "cooldown_seconds": 5, "children": [{"type": "listen"}]},
				{"type": "sequence", "children": [{"type": "lit", "level": 9}, {"type": "flee"}]}, {"type": "patrol"}]}}
				""";
		helper.assertTrue(ContentManager.decodeText(ContentManager.BEHAVIOR_TREE, tree).problems().isEmpty(),
				"decorators and conditions: " + ContentManager.decodeText(ContentManager.BEHAVIOR_TREE, tree).problems());
		assertProblem(helper, tree.replace("{\"type\": \"cooldown\", \"cooldown_seconds\": 5, \"children\": [{\"type\": \"listen\"}]}",
				"{\"type\": \"cooldown\", \"children\": [{\"type\": \"listen\"}, {\"type\": \"flee\"}]}"), "exactly one child");
		assertProblem(helper, tree.replace("{\"type\": \"patrol\"}]}}", "{\"type\": \"sequence\", \"children\": [{\"type\": \"lit\"}, {\"type\": \"patrol\"}]}]}}"),
				"must be a child of the root");
		assertProblem(helper, tree.replace("{\"type\": \"cooldown\", \"cooldown_seconds\": 5, \"children\": [{\"type\": \"listen\"}]}",
				"{\"type\": \"chance\", \"children\": [{\"type\": \"listen\"}]}"), "chance");
		helper.succeed();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------------------

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, RoundOptions options) {
		return SliceGameTests.start(helper, MENAGERIE, players, options);
	}

	private static Vec3 at(Round round, BlockPos cell) {
		return Vec3.atBottomCenterOf(round.toWorld(cell));
	}

	/** An enemy at a place, with a route of map cells (none: a post where it stands). */
	private static EnemyBrain spawn(Round round, Identifier type, Vec3 at, float yaw, Optional<String> look, int[]... route) {
		List<BlockPos> points = new ArrayList<>();

		for (int[] point : route) {
			points.add(round.toWorld(new BlockPos(point[0], point[1], point[2])));
		}

		if (points.isEmpty()) {
			points.add(BlockPos.containing(at));
		}

		return round.enemies().spawn(type, points, at, yaw, look).orElseThrow(() -> new IllegalStateException(type + " did not appear"));
	}

	private static EnemyPaths paths(EnemyBrain brain) {
		return brain.paths(false);
	}

	private static Traps.Trap trap(Round round, TrapKind kind) {
		return round.traps().standing().stream().filter(trap -> trap.kind() == kind).findFirst()
				.orElseThrow(() -> new IllegalStateException("no " + kind.id() + " in " + round.traps().standing()));
	}

	private static String key(net.minecraft.network.chat.Component component) {
		return component.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translatable ? translatable.getKey()
				: component.getString();
	}

	private static String describe(EnemyBrain brain, ServerPlayer player) {
		if (brain == null) {
			return "(no enemy)";
		}

		return brain.kind() + " " + brain.state() + "/" + brain.activity() + " node " + brain.activeNode() + " at " + brain.mob().position() + " aware "
				+ brain.awareness(player.getUUID()) + " target " + brain.target() + " interest " + brain.interest();
	}

	private static RoundListener record(Round round, List<TrialEvent> events) {
		RoundListener listener = new RoundListener() {
			@Override
			public void event(Round source, TrialEvent event) {
				if (source == round) {
					events.add(event);
				}
			}
		};
		TrialManager.addListener(listener);
		return listener;
	}

	private static void assertProblem(GameTestHelper helper, String json, String expected) {
		List<String> problems = ContentManager.decodeText(ContentManager.BEHAVIOR_TREE, json).problems();
		helper.assertTrue(problems.stream().anyMatch(problem -> problem.contains(expected)), "expected a problem with '" + expected + "', got " + problems);
	}
}
