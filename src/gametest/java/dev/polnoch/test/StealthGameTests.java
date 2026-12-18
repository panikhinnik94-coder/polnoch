package dev.polnoch.test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.body.Body;
import dev.polnoch.body.BodyPoses;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.net.StealthDebugPayload;
import dev.polnoch.player.Habit;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.Exposure;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Senses;
import dev.polnoch.stealth.SoundField;
import dev.polnoch.stealth.StealthState;
import dev.polnoch.stealth.block.CrateBlock;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of stage 3, stealth: visibility from the Bible's table, noise through walls, footsteps on every
 * surface, hiding in a locker (visibility at most 0.2, held in place, breath, heartbeat, getting out), a crate, under a
 * bed and in a dark niche, thrown bottles and bricks, the voice hook, what enemies will ask ({@link Senses}) and the
 * numbers of the debug overlay. Rounds of Полигон-0 run with {@link RoundOptions#instant}.
 */
public class StealthGameTests {
	private static final double EPS = 1e-6;

	/**
	 * Visibility follows the Bible: 24 blocks walking in full light, ×0.35 in the dark (light 4 and below), ×0.5
	 * crouching, ×0.2 in a hiding spot; standing still ×0.8 and sprinting ×1.25 (stage 3), «Тёмная лошадка» ×0.7 in
	 * the dark; between dark and full light the factor rises in a straight line.
	 */
	@GameTest
	public void visibilityMatchesBible(GameTestHelper helper) {
		BalanceDefinition balance = balance(helper);
		Exposure walking = Exposure.of(15, false, Exposure.Motion.WALK, HidingKind.NONE, false, balance);
		assertClose(helper, walking.value(), 1.0, "walking in full light");
		assertClose(helper, walking.range(balance), 24.0, "seen from 24 blocks in full light");
		assertClose(helper, Exposure.of(4, false, Exposure.Motion.WALK, HidingKind.NONE, false, balance).range(balance), 24.0 * 0.35, "light 4 is dark");
		assertClose(helper, Exposure.of(0, false, Exposure.Motion.WALK, HidingKind.NONE, false, balance).value(), 0.35, "no light at all");
		assertClose(helper, Exposure.of(15, true, Exposure.Motion.WALK, HidingKind.NONE, false, balance).value(), 0.5, "crouching");
		assertClose(helper, Exposure.of(15, false, Exposure.Motion.STILL, HidingKind.NONE, false, balance).value(), 0.8, "standing still");
		assertClose(helper, Exposure.of(15, false, Exposure.Motion.RUN, HidingKind.NONE, false, balance).value(), 1.0, "sprinting in full light is capped at 1");
		assertClose(helper, Exposure.of(4, false, Exposure.Motion.RUN, HidingKind.NONE, false, balance).value(), 0.35 * 1.25, "sprinting in the dark");
		assertClose(helper, Exposure.of(0, true, Exposure.Motion.WALK, HidingKind.NONE, false, balance).range(balance), 24.0 * 0.35 * 0.5,
				"crouching in the dark: seen from 4.2 blocks");
		assertClose(helper, Exposure.of(0, false, Exposure.Motion.WALK, HidingKind.NONE, true, balance).value(), 0.35 * 0.7, "«Тёмная лошадка» in the dark");
		assertClose(helper, Exposure.of(15, false, Exposure.Motion.WALK, HidingKind.NONE, true, balance).value(), 1.0, "«Тёмная лошадка» in the light");
		assertClose(helper, Exposure.lightShare(10, balance.visibility(), false), 0.35 + 0.65 * 6 / 11.0, "light 10: a straight line between");

		for (HidingKind hiding : HidingKind.values()) {
			if (!hiding.hidden()) {
				continue;
			}

			for (Exposure.Motion motion : Exposure.Motion.values()) {
				Exposure hidden = Exposure.of(15, false, motion, hiding, false, balance);
				helper.assertTrue(hidden.value() <= 0.2 + EPS, "hidden in a " + hiding.id() + " in full light, " + motion + ": " + hidden.value());
			}
		}

		assertClose(helper, Exposure.of(15, false, Exposure.Motion.WALK, HidingKind.LOCKER, false, balance).value(), 0.8 * 0.2,
				"a hidden player counts as still: 0.16 in a locker in full light");
		helper.succeed();
	}

	/**
	 * A door slam in the corridor carries along it; the same distance behind the wall of the spawn room it is much
	 * weaker, a little stronger when the door is open; a step is not heard behind the wall at all.
	 */
	@GameTest(maxTicks = 600)
	public void noiseBehindWallIsWeaker(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "walls_a");
		Round round = start(helper, List.of(player), 3002L);

		new Scenario(helper)
				.diagnostics(() -> round.toString())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					// Park the player out of the way, standing still in the storage.
					player.snapTo(at(round, 14, 6));
					BalanceDefinition.Stealth rules = round.balance().stealth();
					ServerLevel level = round.level();
					Vec3 source = at(round, 8, 15).add(0, 1.0, 0);
					Vec3 corridor = at(round, 13, 15).add(0, 1.0, 0);
					Vec3 room = at(round, 8, 10).add(0, 1.0, 0);
					helper.assertTrue(Math.abs(source.distanceTo(corridor) - source.distanceTo(room)) < EPS, "the same distance, 5 blocks");

					SoundField slam = SoundField.flood(level, source, 16.0, rules);
					double inCorridor = slam.strength(corridor);
					double behindWall = slam.strength(room);
					// v0.6.3: the way searched to each listener costs what the whole fill of the blocks says.
					SoundField fill = SoundField.fill(level, source, 16.0, rules);
					helper.assertTrue(Math.abs(fill.strength(corridor) - inCorridor) < 1.0e-9 && Math.abs(fill.strength(room) - behindWall) < 1.0e-9,
							"the way to the listener costs what the fill says: " + inCorridor + " / " + behindWall + " against " + fill.strength(corridor)
									+ " / " + fill.strength(room));
					helper.assertTrue(Math.abs(inCorridor - (1.0 - 5.0 / 16.0)) < 0.01, "along the corridor a slam loses only the distance: " + inCorridor);
					helper.assertTrue(behindWall > 0.0 && behindWall < inCorridor / 2, "behind the wall the slam is much weaker: " + behindWall
							+ " (corridor " + inCorridor + ")");
					helper.assertValueEqual(SoundField.passage(level, round.toWorld(new BlockPos(8, 1, 13))), SoundField.Passage.WALL, "the room wall");
					helper.assertValueEqual(SoundField.passage(level, object(round, "door_spawn")), SoundField.Passage.DOOR, "the closed spawn door");

					SoundField step = SoundField.flood(level, source, 6.0, rules);
					helper.assertTrue(step.strength(corridor) > 0.0, "a step is heard 5 blocks along the corridor");
					helper.assertValueEqual(step.strength(room), 0.0, "a step is not heard behind the wall");

					Doors.set(level, object(round, "door_spawn"), DoorOpening.OPEN);
					double doorOpen = SoundField.flood(level, source, 16.0, rules).strength(room);
					helper.assertTrue(doorOpen > behindWall, "through the open door the slam is louder: " + doorOpen + " > " + behindWall);

					// The round's noises, as enemies will hear them.
					long from = round.noiseCount();
					Noise noise = round.noise(source, NoiseKind.DOOR_SLAM, 16.0, Optional.empty());
					List<Senses.Hearing> heardInCorridor = round.senses().audibleAt(corridor, from);
					helper.assertTrue(heardInCorridor.size() == 1 && heardInCorridor.getFirst().noise() == noise, "the corridor hears the slam: " + heardInCorridor);
					helper.assertTrue(round.senses().audibleAt(room, from).getFirst().strength() < heardInCorridor.getFirst().strength(),
							"the room hears it weaker");
					helper.assertTrue(round.senses().audibleAt(at(round, 40, 27).add(0, 1, 0), from).isEmpty(), "the exit hall far away hears nothing");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * Footsteps: one step noise every 1.6 blocks — walking 6, crouching 2, sprinting 14; on a carpet half, on a puddle
	 * and a grate ×1.5, on broken glass always 12 (crouching 6); «Лёгкий шаг» −30 % for walking.
	 */
	@GameTest(maxTicks = 900)
	public void stepsBySurface(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "steps_a");
		Round round = start(helper, List.of(player), 3003L);
		AtomicReference<Walk> walk = new AtomicReference<>();
		AtomicInteger cases = new AtomicInteger();
		// x, z from, z to (or a run along x when along = true), crouch, sprint, light step, expected kind, radius.
		List<StepCase> stepCases = List.of(
				new StepCase("plain floor", 10, 14, 17, false, false, false, false, NoiseKind.WALK, 6.0),
				new StepCase("crouching", 12, 14, 17, false, true, false, false, NoiseKind.CROUCH_STEP, 2.0),
				new StepCase("sprinting", 14, 14, 17, false, false, true, false, NoiseKind.RUN, 14.0),
				new StepCase("broken glass", PolygonZero.GLASS_X, 14, 17, false, false, false, false, NoiseKind.GLASS, 12.0),
				new StepCase("broken glass crouching", PolygonZero.GLASS_X, 14, 17, false, true, false, false, NoiseKind.GLASS, 6.0),
				new StepCase("puddle", PolygonZero.PUDDLE_X, 14, 17, false, false, false, false, NoiseKind.WALK, 9.0),
				new StepCase("floor grate", PolygonZero.GRATE_X, 14, 17, false, false, false, false, NoiseKind.WALK, 9.0),
				new StepCase("carpet", 7, 4, 8, true, false, false, false, NoiseKind.WALK, 3.0),
				new StepCase("«Лёгкий шаг»", 10, 14, 17, false, false, false, true, NoiseKind.WALK, 6.0 * 0.7));

		Scenario scenario = new Scenario(helper)
				.diagnostics(() -> round + " case " + cases.get() + " at " + player.position())
				.everyTick(() -> {
					Walk current = walk.get();

					if (current == null) {
						return;
					}

					player.setOnGround(true);
					player.setShiftKeyDown(current.step().crouch());
					player.setSprinting(current.step().sprint());
					Vec3 next = player.position().add(current.dx(), 0.0, current.dz());
					player.setPos(next.x, next.y, next.z);
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> TestPlayers.acceptTeleport(player));

		for (StepCase step : stepCases) {
			scenario.then("start " + step.name(), () -> true, () -> {
				body(round, player).setHabit(player, Habit.LIGHT_STEP, step.lightStep());
				Vec3 from = step.along()
						? at(round, step.from(), step.line()).add(0.1 - 0.5, 0, 0)
						: at(round, step.line(), step.from()).add(0, 0, 0.1 - 0.5);
				player.snapTo(from.x, from.y, from.z, 0.0F, 0.0F);
				walk.set(new Walk(step, round.noiseCount(), step.along() ? 0.2 : 0.0, step.along() ? 0.0 : 0.2, round.playTicks()));
			}).then(step.name(), () -> round.playTicks() >= walk.get().startTick() + (step.to() - step.from()) * 5 - 1, () -> {
				Walk done = walk.get();
				walk.set(null);
				player.setShiftKeyDown(false);
				player.setSprinting(false);
				List<Noise> made = round.noisesSince(done.since()).stream().filter(noise -> noise.source().isPresent()).toList();
				helper.assertTrue(!made.isEmpty(), step.name() + ": no step noise in " + (step.to() - step.from()) + " blocks");
				helper.assertTrue(made.stream().allMatch(noise -> noise.kind() == step.kind() && Math.abs(noise.radius() - step.radius()) < 1e-3),
						step.name() + ": expected " + step.kind() + " of radius " + step.radius() + ", got " + made);
				cases.incrementAndGet();
			});
		}

		scenario.then("all cases", () -> true, () -> {
			helper.assertValueEqual(cases.get(), stepCases.size(), "cases checked");
			round.finish(RoundOutcome.ABORTED);
		}).then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player)).start();
	}

	/**
	 * A locker: holding the use button for a second gets the player in (the door opens and shuts, a quiet noise); inside
	 * their visibility stays at most 0.2 even in the light, they cannot walk out, a search finds them with 25 % (10 %
	 * holding the breath, +50 % if seen getting in); an enemy near makes the heart beat; the breath runs out in 8 s with
	 * a gasp. A click bursts out with a bang; the door shuts again by itself.
	 */
	@GameTest(maxTicks = 700)
	public void lockerKeepsVisibilityLow(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "locker_a");
		ServerPlayer other = TestPlayers.join(server, "locker_b");
		Round round = start(helper, List.of(player, other), 3004L);
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<Double> highest = new AtomicReference<>(0.0);
		AtomicReference<Zombie> zombie = new AtomicReference<>();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + concealment(round, player).hiding() + " at " + player.position() + " breath "
						+ concealment(round, player).breath())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}

					if (concealment(round, player).hiding() == HidingKind.LOCKER) {
						highest.set(Math.max(highest.get(), concealment(round, player).exposure().value()));
					}
				})
				.cleanup(() -> {
					if (zombie.get() != null) {
						zombie.get().discard();
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(other);
					other.snapTo(at(round, 14, 6));
					BlockPos lower = locker(round);
					// In front of the locker, facing its door (it faces south), aiming at its upper half.
					Vec3 front = at(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z + 1);
					player.snapTo(front.x, front.y, front.z, 180.0F, 0.0F);
					mark.set((int) round.noiseCount());
					holding.set(new InteractionTarget.OfBlock(lower.above()));
				})
				.then("door opens", () -> round.level().getBlockState(locker(round)).getValue(DoorBlock.OPEN), () -> {
					helper.assertTrue(concealment(round, player).hiding() == HidingKind.NONE, "not in yet while the door opens");
				})
				.then("shut in", () -> concealment(round, player).hiding() == HidingKind.LOCKER, () -> {
					holding.set(null);
					interactions.release(player);
					BlockPos lower = locker(round);
					helper.assertTrue(!round.level().getBlockState(lower).getValue(DoorBlock.OPEN), "the door shuts behind the player");
					helper.assertTrue(player.position().distanceTo(Vec3.atBottomCenterOf(lower)) < 0.1, "inside the locker: " + player.position());
					helper.assertValueEqual(body(round, player).state().hiding(), HidingKind.LOCKER, "the body shows the hiding spot");
					helper.assertValueEqual(player.getAttached(PolnochAttachments.BODY).hiding(), HidingKind.LOCKER, "everyone sees it");
					assertNoise(helper, round, mark.get(), NoiseKind.DOOR, 6.0);
					// The other player cannot get in too.
					helper.assertTrue(round.senses().occupied(lower), "the locker is taken");
					// Trying to walk out.
					player.setPos(player.getX(), player.getY(), player.getZ() + 1.0);
					since.set(round.playTicks());
				})
				.then("held in place", () -> round.playTicks() >= since.get() + 3, () -> {
					helper.assertTrue(player.position().distanceTo(Vec3.atBottomCenterOf(locker(round))) < 0.1, "put back in the locker: " + player.position());
					Exposure exposure = concealment(round, player).exposure();
					helper.assertTrue(exposure.value() <= 0.2 + EPS, "visibility in a locker is at most 0.2, got " + exposure);
					helper.assertTrue(exposure.light() > round.balance().visibility().darkLightThreshold(), "the spawn room is lit: " + exposure.light());
					helper.assertTrue(player.getAttached(PolnochAttachments.STEALTH).visibility() <= 20, "the client is told the same");
					Senses senses = round.senses();
					assertClose(helper, senses.findChance(player, false), 0.25, "a search finds the player with 25 %");
					assertClose(helper, senses.findChance(player, true), 0.75, "+50 % if seen getting in");
					assertClose(helper, senses.findChance(other, false), 1.0, "a player in the open is simply found");
					concealment(round, player).setHoldingBreath(player, true);
					helper.assertTrue(concealment(round, player).holdingBreath(), "holding the breath");
					assertClose(helper, senses.findChance(player, false), 0.1, "holding the breath: 10 %");

					// Seen through the louvres right in front; farther, the low visibility hides the player; never through the wall.
					Vec3 eye = at(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z + 1).add(0, 1.6, 0);
					Senses.Sighting sighting = senses.sight(eye, player).orElseThrow();
					helper.assertTrue(sighting.lineOfSight() && sighting.seen(), "seen through the louvres from a block away: " + sighting);
					Vec3 far = at(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z + 5).add(0, 1.6, 0);
					Senses.Sighting farther = senses.sight(far, player).orElseThrow();
					helper.assertTrue(farther.lineOfSight() && !farther.seen() && farther.range() < farther.distance(),
							"in line of sight from 5 blocks but too hard to see: " + farther);
					Vec3 behind = at(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z - 2).add(0, 1.6, 0);
					helper.assertTrue(!senses.sight(behind, player).orElseThrow().lineOfSight(), "not seen through the wall behind the locker");

					Zombie creature = new Zombie(round.level());
					Vec3 near = at(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z + 4);
					creature.snapTo(near.x, near.y, near.z, 0.0F, 0.0F);
					creature.setNoAi(true);
					helper.assertTrue(round.level().addFreshEntity(creature), "the creature is added");
					zombie.set(creature);
					mark.set((int) round.noiseCount());
				})
				.then("heart beats", () -> concealment(round, player).threat() > 0, () -> {
					StealthState state = player.getAttached(PolnochAttachments.STEALTH);
					helper.assertTrue(state.threat() > 0 && state.holding(), "the client hears the heart and holds the breath: " + state);
					helper.assertTrue(concealment(round, player).threat() >= 2, "4 blocks of 12 is close: " + concealment(round, player).threat());
				})
				.then("out of breath", () -> concealment(round, player).breathless(), () -> {
					helper.assertTrue(round.playTicks() - since.get() >= 150, "the breath lasts 8 s: " + (round.playTicks() - since.get()));
					assertNoise(helper, round, mark.get(), NoiseKind.GASP, 6.0);
					helper.assertTrue(!concealment(round, player).holdingBreath(), "let go of the breath");
					concealment(round, player).setHoldingBreath(player, true);
					helper.assertTrue(!concealment(round, player).holdingBreath(), "cannot hold it again right away");
					zombie.get().discard();
					zombie.set(null);
					mark.set((int) round.noiseCount());
					// A click: burst out.
					interactions.use(player, InteractionTarget.Nothing.INSTANCE);
					interactions.release(player);
				})
				.then("burst out", () -> concealment(round, player).hiding() == HidingKind.NONE, () -> {
					assertNoise(helper, round, mark.get(), NoiseKind.DOOR_SLAM, 16.0);
					Vec3 out = at(round, PolygonZero.LOCKER_X, PolygonZero.LOCKER_Z + 1);
					helper.assertTrue(player.position().distanceTo(out) < 0.1, "out in front of the locker: " + player.position());
					helper.assertTrue(round.level().getBlockState(locker(round)).getValue(DoorBlock.OPEN), "the door stands open");
					helper.assertTrue(!round.senses().occupied(locker(round)), "the locker is free");
					helper.assertTrue(highest.get() <= 0.2 + EPS, "visibility never went above 0.2 in the locker: " + highest.get());
					since.set(round.playTicks());
				})
				.then("door shuts", () -> !round.level().getBlockState(locker(round)).getValue(DoorBlock.OPEN), () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 12, "the door shuts by itself");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, other);
				})
				.start();
	}

	/**
	 * A crate (in lying low, visibility at most 0.2, out quietly by holding), under a bed (the use button tucks the
	 * player under; crawling out ends it), a dark niche (crouching there hides the player; standing up does not).
	 */
	@GameTest(maxTicks = 500)
	public void crateBedAndNiche(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "crate_a");
		Round round = start(helper, List.of(player), 3005L);
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + concealment(round, player).hiding() + " at " + player.position() + " pose " + player.getPose())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					Vec3 front = at(round, PolygonZero.CRATE_X, PolygonZero.CRATE_Z - 1);
					player.snapTo(front.x, front.y, front.z, 0.0F, 30.0F);
					holding.set(new InteractionTarget.OfBlock(crate(round)));
				})
				.then("in the crate", () -> concealment(round, player).hiding() == HidingKind.CRATE, () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertValueEqual(player.getPose(), Pose.SWIMMING, "curled up in the crate");
					helper.assertTrue(!round.level().getBlockState(crate(round)).getValue(CrateBlock.OPEN), "the lid is shut");
					since.set(round.playTicks());
				})
				.then("hidden in the crate", () -> round.playTicks() >= since.get() + 2, () -> {
					Exposure exposure = concealment(round, player).exposure();
					helper.assertTrue(exposure.value() <= 0.2 + EPS, "visibility in a crate is at most 0.2: " + exposure);
					mark.set((int) round.noiseCount());
					holding.set(InteractionTarget.Nothing.INSTANCE);
				})
				.then("out of the crate", () -> concealment(round, player).hiding() == HidingKind.NONE, () -> {
					holding.set(null);
					interactions.release(player);
					assertNoise(helper, round, mark.get(), NoiseKind.DOOR, 6.0);
					helper.assertTrue(round.noisesSince(mark.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.DOOR_SLAM), "getting out by holding is quiet");
					// Under a bed: aim at it and hold.
					Vec3 beside = at(round, PolygonZero.COT_X, PolygonZero.COT_Z - 1);
					player.snapTo(beside.x, beside.y, beside.z, 0.0F, 45.0F);
					holding.set(new InteractionTarget.OfBlock(round.toWorld(new BlockPos(PolygonZero.COT_X, 1, PolygonZero.COT_Z))));
				})
				.then("under the bed", () -> concealment(round, player).hiding() == HidingKind.UNDER_BED, () -> {
					holding.set(null);
					interactions.release(player);
					since.set(round.playTicks());
				})
				.then("lying under the bed", () -> round.playTicks() >= since.get() + 3, () -> {
					helper.assertValueEqual(concealment(round, player).hiding(), HidingKind.UNDER_BED, "still under the bed");
					helper.assertValueEqual(player.getPose(), Pose.SWIMMING, "lying low under the bed");
					helper.assertTrue(concealment(round, player).exposure().value() <= 0.2 + EPS, "visibility under a bed: " + concealment(round, player).exposure());
					// Crawl out: the bed no longer covers the player.
					Vec3 out = at(round, PolygonZero.COT_X, PolygonZero.COT_Z - 2);
					player.setPos(out.x, out.y, out.z);
					since.set(round.playTicks());
				})
				.then("crawled out", () -> round.playTicks() >= since.get() + 2, () -> {
					helper.assertValueEqual(concealment(round, player).hiding(), HidingKind.NONE, "out from under the bed");
					// The dark niche: crouching hides, standing does not.
					Vec3 niche = at(round, PolygonZero.NICHE_X, PolygonZero.NICHE_Z);
					player.snapTo(niche.x, niche.y, niche.z, 180.0F, 0.0F);
					player.setShiftKeyDown(true);
					since.set(round.playTicks());
				})
				.then("in the niche", () -> concealment(round, player).hiding() == HidingKind.NICHE, () -> {
					Exposure exposure = concealment(round, player).exposure();
					helper.assertTrue(exposure.light() <= round.balance().visibility().darkLightThreshold(), "the niche is dark: " + exposure.light());
					helper.assertTrue(exposure.value() <= 0.2 + EPS, "visibility in a dark niche: " + exposure);
					player.setShiftKeyDown(false);
					// A test player has no tick of its own that would stand it up: recompute the pose now.
					BodyPoses.refresh(player);
					since.set(round.playTicks());
				})
				.then("stood up in the niche", () -> round.playTicks() >= since.get() + 2, () -> {
					helper.assertValueEqual(concealment(round, player).hiding(), HidingKind.NONE, "standing up in a niche hides nobody");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * Thrown things: a bottle shatters where it hits with a noise of 20 and leaves broken glass on the floor; a brick
	 * knocks (also 20) and ends up lying on the floor as an item to pick up again. The script gave both at the start.
	 */
	@GameTest(maxTicks = 300)
	public void throwablesMakeNoise(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "throw_a");
		Round round = start(helper, List.of(player), 3006L);
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " noises " + round.noisesSince(mark.get()))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertValueEqual(count(player, PolnochItems.BOTTLE), 1, "a bottle in the pocket from the start");
					helper.assertValueEqual(count(player, PolnochItems.BRICK), 1, "a brick in the pocket from the start");
					helper.assertTrue(player.getMainHandItem().isEmpty(), "the hand the player holds stays empty");
					// In the corridor, facing west towards its end wall, 9 blocks away.
					Vec3 from = at(round, 10, 15);
					player.snapTo(from.x, from.y, from.z, 90.0F, 0.0F);
					player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PolnochItems.BOTTLE));
					mark.set((int) round.noiseCount());
					PolnochItems.BOTTLE.use(round.level(), player, InteractionHand.MAIN_HAND);
					helper.assertTrue(player.getMainHandItem().isEmpty(), "the bottle has left the hand");
				})
				.then("bottle shattered", () -> round.noisesSince(mark.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.THROWN), () -> {
					assertNoise(helper, round, mark.get(), NoiseKind.THROWN, 20.0);
					Noise hit = round.noisesSince(mark.get()).stream().filter(noise -> noise.kind() == NoiseKind.THROWN).findFirst().orElseThrow();
					helper.assertTrue(hit.pos().x < player.getX() - 3, "the noise is where it hit, away from the player: " + hit.pos());
					BlockPos glass = BlockPos.containing(hit.pos());
					boolean found = false;

					for (int dy = 0; dy <= 4 && !found; dy++) {
						found = round.level().getBlockState(glass.below(dy)).is(PolnochBlocks.BROKEN_GLASS);
					}

					helper.assertTrue(found, "broken glass under the hit at " + glass);
					player.snapTo(player.getX(), player.getY(), player.getZ(), 90.0F, 10.0F);
					player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PolnochItems.BRICK));
					mark.set((int) round.noiseCount());
					PolnochItems.BRICK.use(round.level(), player, InteractionHand.MAIN_HAND);
				})
				.then("brick lies", () -> !round.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(16),
						item -> item.getItem().is(PolnochItems.BRICK)).isEmpty(), () -> {
					assertNoise(helper, round, mark.get(), NoiseKind.THROWN, 20.0);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * What stage 4 enemies will ask: which players an eye sees (in line of sight and within the range their visibility
	 * allows), the voice as a noise (4–24 blocks by loudness, also by command), and the numbers of the debug overlay,
	 * which match the Bible: walking in full light 100 % and 24.0 blocks, crouching 50 % and 12.0; in the dark 35 % and
	 * 8.4, crouching 18 % and 4.2.
	 */
	@GameTest(maxTicks = 300)
	public void perceptionAndOverlay(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "senses_a");
		ServerPlayer behind = TestPlayers.join(server, "senses_b");
		Round round = start(helper, List.of(player, behind), 3007L);
		AtomicReference<Boolean> walking = new AtomicReference<>(false);
		AtomicInteger since = new AtomicInteger();
		AtomicInteger direction = new AtomicInteger(1);

		new Scenario(helper)
				.diagnostics(() -> round + " " + concealment(round, player).exposure())
				.everyTick(() -> {
					if (walking.get()) {
						// Back and forth on the spot, a little each tick: walking, never far.
						direction.set(-direction.get());
						player.setOnGround(true);
						player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(behind);
					// A light of 15 at the player's feet in the corridor; the other player behind the spawn room wall.
					Vec3 spot = at(round, 12, 15);
					player.snapTo(spot.x, spot.y, spot.z, 90.0F, 0.0F);
					round.level().setBlockAndUpdate(BlockPos.containing(spot), Blocks.LIGHT.defaultBlockState());
					Vec3 room = at(round, 8, 9);
					behind.snapTo(room.x, room.y, room.z, 0.0F, 0.0F);
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("walking in full light", () -> round.playTicks() >= since.get() + 5 && concealment(round, player).exposure().light() == 15, () -> {
					StealthDebugPayload.PlayerLine line = line(round, player);
					helper.assertValueEqual(line.light(), 15, "light at the player");
					helper.assertValueEqual(line.visibility(), 100, "overlay visibility walking in full light");
					helper.assertValueEqual(line.range(), 240, "overlay range walking in full light (tenths)");

					Vec3 eye = at(round, 20, 15).add(0, 1.6, 0);
					List<Senses.Sighting> seen = round.senses().visibleFrom(eye);
					Senses.Sighting near = seen.stream().filter(s -> s.player() == player).findFirst().orElseThrow();
					helper.assertTrue(near.lineOfSight() && near.seen(), "seen along the corridor at 8 blocks: " + near);
					Senses.Sighting walled = seen.stream().filter(s -> s.player() == behind).findFirst().orElseThrow();
					helper.assertTrue(!walled.lineOfSight() && !walled.seen(), "not seen through the wall: " + walled);
					helper.assertTrue(seen.getFirst().player() == player, "nearest first");
					player.setShiftKeyDown(true);
					since.set(round.playTicks());
				})
				.then("crouching in full light", () -> round.playTicks() >= since.get() + 3, () -> {
					StealthDebugPayload.PlayerLine line = line(round, player);
					helper.assertValueEqual(line.visibility(), 50, "overlay visibility crouching in full light");
					helper.assertValueEqual(line.range(), 120, "overlay range crouching in full light");
					helper.assertTrue(line.low(), "shown as low");
					Vec3 dark = at(round, 30, 25);
					round.level().setBlockAndUpdate(BlockPos.containing(at(round, 12, 15)), Blocks.AIR.defaultBlockState());
					player.setShiftKeyDown(false);
					player.snapTo(dark.x, dark.y, dark.z, 90.0F, 0.0F);
					since.set(round.playTicks());
				})
				.then("walking in the dark", () -> round.playTicks() >= since.get() + 5, () -> {
					StealthDebugPayload.PlayerLine line = line(round, player);
					helper.assertTrue(line.light() <= 4, "the dock is dark: " + line.light());
					helper.assertValueEqual(line.visibility(), 35, "overlay visibility walking in the dark");
					helper.assertValueEqual(line.range(), 84, "overlay range walking in the dark");
					player.setShiftKeyDown(true);
					since.set(round.playTicks());
				})
				.then("crouching in the dark", () -> round.playTicks() >= since.get() + 3, () -> {
					StealthDebugPayload.PlayerLine line = line(round, player);
					helper.assertTrue(Math.abs(line.visibility() - 17.5) <= 0.5, "overlay visibility crouching in the dark (17.5 %): " + line.visibility());
					helper.assertValueEqual(line.range(), 42, "overlay range crouching in the dark");
					Vec3 eight = player.getEyePosition().add(-8.0, 0, 0);
					helper.assertTrue(!round.senses().sight(eight, player).orElseThrow().seen(), "not seen crouching in the dark from 8 blocks");
					walking.set(false);
					player.setShiftKeyDown(false);

					long from = round.noiseCount();
					Noise whisper = round.senses().voice(player, 0.0);
					Noise shout = round.senses().voice(player, 1.0);
					assertClose(helper, whisper.radius(), 4.0, "the quietest voice");
					assertClose(helper, shout.radius(), 24.0, "the loudest voice");
					command(helper, "polnoch trial voice senses_a 0.5");
					List<Noise> voices = round.noisesSince(from).stream().filter(noise -> noise.kind() == NoiseKind.VOICE).toList();
					helper.assertValueEqual(voices.size(), 3, "three voice noises");
					assertClose(helper, voices.getLast().radius(), 14.0, "the voice by command, half loud");
					StealthDebugPayload overlay = round.senses().debugPayload();
					helper.assertTrue(overlay.noises().stream().anyMatch(noise -> noise.kind() == NoiseKind.VOICE.ordinal() && noise.radius() == 240
							&& noise.source().equals("senses_a")), "the overlay shows the shout (24.0 blocks, by senses_a): " + overlay.noises());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, behind);
				})
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	private record StepCase(String name, int line, int from, int to, boolean along, boolean crouch, boolean sprint, boolean lightStep,
			NoiseKind kind, double radius) {
	}

	private record Walk(StepCase step, long since, double dx, double dz, int startTick) {
	}

	private static StealthDebugPayload.PlayerLine line(Round round, ServerPlayer player) {
		return round.senses().debugPayload().players().stream().filter(line -> line.entity() == player.getId()).findFirst()
				.orElseThrow(() -> new IllegalStateException("no overlay line for " + player.getName().getString()));
	}

	private static BalanceDefinition balance(GameTestHelper helper) {
		return ContentManager.BALANCE.get(BalanceDefinition.DEFAULT_ID).orElseThrow(() -> helper.assertionException("no balance"));
	}

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, long seed) {
		TrialManager manager = TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));

		try {
			return manager.start(PolygonZero.ID, players, RoundOptions.instant(seed));
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + PolygonZero.ID + ": " + e.getMessage());
		}
	}

	private static InteractionManager interactions(GameTestHelper helper) {
		return InteractionManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the interaction manager is not running"));
	}

	private static void command(GameTestHelper helper, String command) {
		MinecraftServer server = helper.getLevel().getServer();

		try {
			server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack());
		} catch (CommandSyntaxException e) {
			throw helper.assertionException("/" + command + " failed: " + e.getMessage());
		}
	}

	private static Participant participant(Round round, ServerPlayer player) {
		return round.participant(player.getUUID()).orElseThrow(() -> new IllegalStateException(player.getName().getString() + " is not in " + round));
	}

	private static Concealment concealment(Round round, ServerPlayer player) {
		return participant(round, player).concealment();
	}

	private static Body body(Round round, ServerPlayer player) {
		return participant(round, player).body();
	}

	private static BlockPos object(Round round, String id) {
		return round.object(id).orElseThrow(() -> new IllegalStateException("no object " + id + " in " + round)).pos();
	}

	/** The lower half of the first locker of the spawn room. */
	private static BlockPos locker(Round round) {
		return round.toWorld(new BlockPos(PolygonZero.LOCKER_X, 1, PolygonZero.LOCKER_Z));
	}

	private static BlockPos crate(Round round) {
		return round.toWorld(new BlockPos(PolygonZero.CRATE_X, 1, PolygonZero.CRATE_Z));
	}

	/** Where a player stands on the floor of Полигон-0 at map column (x, z). */
	private static Vec3 at(Round round, int x, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
	}

	private static void assertClose(GameTestHelper helper, double actual, double expected, String what) {
		helper.assertTrue(Math.abs(actual - expected) < 1e-6, what + ": expected " + expected + ", got " + actual);
	}

	private static void assertNoise(GameTestHelper helper, Round round, int from, NoiseKind kind, double radius) {
		List<Noise> made = round.noisesSince(from);
		helper.assertTrue(made.stream().anyMatch(noise -> noise.kind() == kind && Math.abs(noise.radius() - radius) < 1e-6),
				"expected a " + kind + " noise of radius " + radius + ", got " + made);
	}

	private static int count(ServerPlayer player, Item item) {
		int total = 0;

		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = player.getInventory().getItem(slot);

			if (stack.is(item)) {
				total += stack.getCount();
			}
		}

		return total;
	}
}
