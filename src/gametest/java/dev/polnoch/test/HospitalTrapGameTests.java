package dev.polnoch.test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.institute.FloorMarkBlock;
import dev.polnoch.institute.InstituteEnums;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.prop.GurneyBlock;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trap.MotionSensorBlock;
import dev.polnoch.trap.TrapKind;
import dev.polnoch.trap.WallPhoneBlock;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.Traps;

/**
 * v0.6.4 (stage 24, «свои ловушки больницы»): the hospital's own traps on «Зверинец», in the room south of its trap gallery
 * (tools/map_menagerie.py — keep the coordinates in step): the tray on a gurney clatters when the gurney is brushed upright
 * and is lifted off quietly by hand; the spring slams its door once nobody stands in it, not when the door is closed in
 * time, and is unhooked; the motion sensor lights a lamp over whoever moves in front of it and never over a player right
 * under it; the phone of a post rings when somebody walks up and calls an orderly, and taken off its hook is silent; the
 * doll in a locker screams when somebody hides there and gives them away, and is pulled out by hand. A batch of its own:
 * every test is a round of the menagerie, instant, no enemies of the trial.
 */
public class HospitalTrapGameTests {
	static final String ENVIRONMENT = "polnoch-test:menagerie_hospital";
	private static final float SOUTH = 0.0F;
	private static final float NORTH = 180.0F;
	private static final float EAST = -90.0F;
	private static final float WEST = 90.0F;

	/** «Поднос с инструментами на краю каталки (гремит, если задеть)»: crouched past — quiet; upright — the tray clatters down. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void trayClattersWhenItsGurneyIsBrushed(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_tray");
		Round round = SliceGameTests.start(helper, MenagerieGameTests.MENAGERIE, List.of(player), RoundOptions.instant(24101L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<Traps.Trap> tray = new AtomicReference<>();
		AtomicReference<Traps.Trap> second = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();
		AtomicBoolean hands = new AtomicBoolean();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " tray " + tray.get() + " second " + second.get() + " player " + player.position())
				.everyTick(() -> {
					if (hands.get()) {
						interactions.hands(player, true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					tray.set(trap(round, TrapKind.TRAY));
					BlockState gurney = round.level().getBlockState(tray.get().pos());
					helper.assertTrue(gurney.is(PolnochBlocks.GURNEY) && gurney.getValue(GurneyBlock.TRAY), "the tray lies on the gurney");
					helper.assertValueEqual(SliceGameTests.key(interactions.find(player, new InteractionTarget.OfBlock(tray.get().pos())).orElseThrow().hint()),
							"hud.polnoch.hint.gurney", "the use key still pushes the gurney");
					// Crouched, right by its side: the gurney is not brushed.
					player.setShiftKeyDown(true);
					SliceGameTests.place(player, Vec3.atBottomCenterOf(tray.get().pos()).add(0.85, 0.0, 0.0));
					noises.set((int) round.noiseCount());
					mark.set(round.playTicks());
				})
				.then("crouched past", () -> round.playTicks() >= mark.get() + 10, () -> {
					helper.assertValueEqual(round.traps().triggered(), 0, "crouched past: the tray stays");
					player.setShiftKeyDown(false);
				})
				.then("clattered", () -> !tray.get().armed(), () -> {
					helper.assertValueEqual(round.traps().triggered(), 1, "set off");
					helper.assertTrue(!round.level().getBlockState(tray.get().pos()).getValue(GurneyBlock.TRAY), "the tray is off the gurney");
					Noise clatter = round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.TRAP).findFirst()
							.orElseThrow(() -> helper.assertionException("the tray made no noise"));
					helper.assertTrue(clatter.radius() >= tray.get().definition().noiseRadius() - 1e-6, "a clatter heard far: " + clatter);
					helper.assertValueEqual(clatter.source(), Optional.of(player.getUUID()), "the noise is the player's");
					BlockState spilled = round.level().getBlockState(tray.get().pos().west());
					helper.assertTrue(spilled.is(PolnochBlocks.FLOOR_MARK) && spilled.getValue(FloorMarkBlock.MARK) == InstituteEnums.FloorMark.TRAY,
							"the instruments lie on the floor on the far side: " + spilled);
					// The other gurney gets a tray, and the hands lift it off: slow, quiet.
					BlockPos other = other(round, tray.get().pos(), new BlockPos(31, 1, 36), new BlockPos(36, 1, 36));
					second.set(round.traps().setAt(TrapKind.TRAY, other, Direction.NORTH, Optional.empty())
							.orElseThrow(() -> helper.assertionException("no tray on the second gurney")));
					helper.assertTrue(round.level().getBlockState(other).getValue(GurneyBlock.TRAY), "the second tray lies");
					look(player, Vec3.atBottomCenterOf(other).add(0.0, 0.0, 1.6), other);
					player.setShiftKeyDown(true);
					noises.set((int) round.noiseCount());
					mark.set(round.playTicks());
					hands.set(true);
				})
				.then("lifted off", () -> !second.get().armed(), () -> {
					hands.set(false);
					interactions.hands(player, false);
					player.setShiftKeyDown(false);
					helper.assertTrue(round.playTicks() - mark.get() >= second.get().definition().handsTicks() - 3, "by hand it takes a while");
					helper.assertValueEqual(round.traps().disarmed(), 1, "lifted off");
					helper.assertTrue(round.noisesSince(noises.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.TRAP), "quietly");
					helper.assertTrue(!round.level().getBlockState(second.get().pos()).getValue(GurneyBlock.TRAY), "no tray on it now");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Дверь на пружине (хлопает сама)»: opened, its door slams shut by itself once nobody stands in it — a loud noise of
	 * whoever opened it; closed by hand in time, it stays quiet; a hold unhooks the spring.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void springDoorSlamsShutByItself(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_spring");
		Round round = SliceGameTests.start(helper, MenagerieGameTests.MENAGERIE, List.of(player), RoundOptions.instant(24102L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<Traps.Trap> spring = new AtomicReference<>();
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " spring " + spring.get() + " door " + spring.get().door().flatMap(door -> Doors.opening(round.level(), door)))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					spring.set(trap(round, TrapKind.SPRING_DOOR));
					helper.assertValueEqual(spring.get().pos(), round.toWorld(new BlockPos(43, 3, 38)), "the spring hangs over the closet's door");
					helper.assertTrue(round.level().getBlockState(spring.get().pos()).is(PolnochBlocks.DOOR_SPRING), "the spring is there");
					BlockPos door = spring.get().door().orElseThrow();
					SliceGameTests.place(player, Vec3.atBottomCenterOf(door.west()));
					noises.set((int) round.noiseCount());
					Doors.set(round.level(), door, DoorOpening.OPEN);
					mark.set(round.playTicks());
				})
				.then("slammed", () -> Doors.opening(round.level(), spring.get().door().orElseThrow()).orElse(DoorOpening.OPEN) == DoorOpening.CLOSED
						&& round.playTicks() > mark.get(), () -> {
					int took = round.playTicks() - mark.get();
					helper.assertTrue(took >= spring.get().definition().durationTicks() - 2, "the door stood open a moment first: " + took + " ticks");
					helper.assertValueEqual(round.traps().triggered(), 1, "set off");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.TRAP
							&& noise.source().equals(Optional.of(player.getUUID())) && noise.radius() >= spring.get().definition().noiseRadius() - 1e-6),
							"the slam is loud, a noise of whoever opened the door");
					// Opened again and shut by hand in time: no slam.
					Doors.set(round.level(), spring.get().door().orElseThrow(), DoorOpening.OPEN);
					noises.set((int) round.noiseCount());
					mark.set(round.playTicks());
				})
				.then("shut by hand", () -> round.playTicks() >= mark.get() + 10, () -> {
					Doors.set(round.level(), spring.get().door().orElseThrow(), DoorOpening.CLOSED);
					mark.set(round.playTicks());
				})
				.then("no slam", () -> round.playTicks() >= mark.get() + spring.get().definition().durationTicks() + 20, () -> {
					helper.assertTrue(round.noisesSince(noises.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.TRAP), "closed in time: quiet");
					helper.assertTrue(interactions.find(player, new InteractionTarget.OfBlock(spring.get().pos())).isPresent(), "the spring can be unhooked");
					holding.set(new InteractionTarget.OfBlock(spring.get().pos()));
				})
				.then("unhooked", () -> !spring.get().armed(), () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertValueEqual(round.traps().disarmed(), 1, "unhooked");
					helper.assertTrue(round.level().getBlockState(spring.get().pos()).isAir(), "the spring is taken away");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Датчик движения (включает свет над игроком)»: walking in front of it, a player gets its lamp lit over them — they are
	 * in the light; still for its seconds, the lamp goes out; right under it, creeping, it sees nothing; its wire cut, it is
	 * blind.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void motionSensorLightsWhoeverMoves(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_sensor");
		Round round = SliceGameTests.start(helper, MenagerieGameTests.MENAGERIE, List.of(player), RoundOptions.instant(24103L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<Traps.Trap> sensor = new AtomicReference<>();
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<Vec3> pace = new AtomicReference<>();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " sensor " + sensor.get() + " player " + player.position() + " light " + round.light().at(player))
				.everyTick(() -> {
					if (pace.get() != null) {
						// To and fro across the floor: a body that moves.
						double side = round.playTicks() % 2 == 0 ? 0.06 : -0.06;
						SliceGameTests.place(player, pace.get().add(side, 0.0, 0.0));
					}

					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					sensor.set(trap(round, TrapKind.MOTION_SENSOR));
					helper.assertValueEqual(sensor.get().facing(), Direction.SOUTH, "it looks out of the north wall");
					helper.assertTrue(round.level().getBlockState(sensor.get().pos()).is(PolnochBlocks.MOTION_SENSOR), "the sensor is on the wall");
					pace.set(Vec3.atBottomCenterOf(sensor.get().pos()).add(0.0, -2.0, 3.0));
				})
				.then("lit", () -> sensor.get().lit(), () -> {
					helper.assertValueEqual(round.traps().triggered(), 1, "set off");
					helper.assertTrue(round.level().getBlockState(sensor.get().pos()).getValue(MotionSensorBlock.LIT), "its lamp burns");
					helper.assertTrue(round.light().at(player) >= 12, "the player stands in its light: " + round.light().at(player));
					pace.set(null);
					mark.set(round.playTicks());
				})
				.then("out", () -> !sensor.get().lit(), () -> {
					int took = round.playTicks() - mark.get();
					helper.assertTrue(took >= sensor.get().definition().durationTicks() - 2, "it burns for its seconds after the last movement: " + took);
					helper.assertTrue(!round.level().getBlockState(sensor.get().pos()).getValue(MotionSensorBlock.LIT), "the lamp is out");
					// Right under it, creeping: it does not see.
					player.setShiftKeyDown(true);
					pace.set(Vec3.atBottomCenterOf(sensor.get().pos()).add(0.0, -2.0, 0.0));
					mark.set(round.playTicks());
				})
				.then("blind under it", () -> round.playTicks() >= mark.get() + 40, () -> {
					helper.assertTrue(!sensor.get().lit(), "nothing seen right under it");
					pace.set(null);
					Vec3 under = Vec3.atBottomCenterOf(sensor.get().pos()).add(0.0, -2.0, 0.6);
					player.snapTo(under.x, under.y, under.z, NORTH, -60.0F);
					player.setYHeadRot(NORTH);
					player.setYBodyRot(NORTH);
					player.setOnGround(true);
					holding.set(new InteractionTarget.OfBlock(sensor.get().pos()));
				})
				.then("cut", () -> !sensor.get().armed(), () -> {
					holding.set(null);
					interactions.release(player);
					player.setShiftKeyDown(false);
					helper.assertValueEqual(round.traps().disarmed(), 1, "its wire is cut");
					pace.set(Vec3.atBottomCenterOf(sensor.get().pos()).add(0.0, -2.0, 3.0));
					mark.set(round.playTicks());
				})
				.then("blind for good", () -> round.playTicks() >= mark.get() + 40, () -> {
					helper.assertTrue(!sensor.get().lit() && !round.level().getBlockState(sensor.get().pos()).getValue(MotionSensorBlock.LIT), "it stays dark");
					helper.assertValueEqual(round.traps().triggered(), 1, "set off once in all");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Телефон на посту (звонит и зовёт санитара)»: a player walks up, it rings — a noise of theirs — and an orderly comes
	 * running to look; the receiver taken off its hook, it falls silent for good.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void phoneRingsAndCallsAnOrderly(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_phone");
		Round round = SliceGameTests.start(helper, MenagerieGameTests.MENAGERIE, List.of(player), RoundOptions.instant(24104L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<Traps.Trap> phone = new AtomicReference<>();
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " phone " + phone.get() + " orderly " + (orderly.get() == null ? "-" : orderly.get().state() + " " + orderly.get().interest()))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					phone.set(trap(round, TrapKind.PHONE));
					helper.assertValueEqual(phone.get().facing(), Direction.EAST, "it hangs on the west wall");
					helper.assertTrue(round.level().getBlockState(phone.get().pos()).is(PolnochBlocks.WALL_PHONE), "the phone is on the wall");
					// An orderly on a post across the room, looking away.
					Vec3 post = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(47, 1, 32)));
					orderly.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(BlockPos.containing(post)), post, EAST)
							.orElseThrow(() -> helper.assertionException("no orderly")));
					noises.set((int) round.noiseCount());
					SliceGameTests.place(player, Vec3.atBottomCenterOf(phone.get().pos().below()).add(2.0, 0.0, 0.0));
				})
				.then("rings", () -> phone.get().ringing(), () -> {
					helper.assertValueEqual(round.traps().triggered(), 1, "set off");
					helper.assertTrue(round.level().getBlockState(phone.get().pos()).getValue(WallPhoneBlock.RINGING), "the receiver jumps on its hook");
				})
				.then("called", () -> orderly.get().state() == EnemyState.INVESTIGATE, () -> {
					helper.assertTrue(orderly.get().interest().map(point -> point.distanceTo(Vec3.atBottomCenterOf(phone.get().pos())) < 3.0).orElse(false),
							"the orderly comes to the phone: " + orderly.get().interest());
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.TRAP
							&& noise.source().equals(Optional.of(player.getUUID())) && noise.radius() >= phone.get().definition().noiseRadius() - 1e-6),
							"it rings loud, a noise of the player who walked up");
					helper.assertValueEqual(SliceGameTests.key(interactions.find(player, new InteractionTarget.OfBlock(phone.get().pos())).orElseThrow().hint()),
							"hud.polnoch.hint.trap.phone.ringing", "pick up the receiver");
					holding.set(new InteractionTarget.OfBlock(phone.get().pos()));
				})
				.then("hung up", () -> !phone.get().armed(), () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertValueEqual(round.traps().disarmed(), 1, "the receiver is off the hook");
					BlockState state = round.level().getBlockState(phone.get().pos());
					helper.assertTrue(state.getValue(WallPhoneBlock.OFF_HOOK) && !state.getValue(WallPhoneBlock.RINGING), "silent, the receiver hanging");
					helper.assertTrue(!phone.get().ringing(), "it rings no more");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Шкаф с сигнальной куклой внутри (укрытие, которое выдаёт)»: its doll's leg shows from under the door; whoever hides
	 * in it sets the doll screaming — a noise of theirs, and the hiding place gives them away; out again, a teammate pulls
	 * the doll out by hand, and the locker is a hiding place again.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void dollInALockerGivesTheHiderAway(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_locker");
		Round round = SliceGameTests.start(helper, MenagerieGameTests.MENAGERIE, List.of(player), RoundOptions.instant(24105L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<Traps.Trap> locker = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();
		AtomicBoolean hands = new AtomicBoolean();

		new Scenario(helper)
				.cleanup(() -> round.finish(RoundOutcome.ABORTED))
				.diagnostics(() -> round + " locker " + locker.get() + " hiding " + SliceGameTests.participant(round, player).concealment().hiding())
				.everyTick(() -> {
					if (hands.get()) {
						interactions.hands(player, true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					locker.set(trap(round, TrapKind.DOLL_LOCKER));
					BlockPos front = locker.get().mark().orElseThrow(() -> helper.assertionException("no doll's leg"));
					helper.assertValueEqual(front, locker.get().pos().north(), "the leg lies in front of the locker's door");
					BlockState mark = round.level().getBlockState(front);
					helper.assertTrue(mark.is(PolnochBlocks.FLOOR_MARK) && mark.getValue(FloorMarkBlock.MARK) == InstituteEnums.FloorMark.DOLL,
							"the doll's leg shows: " + mark);
					helper.assertTrue(round.level().getBlockState(locker.get().pos()).is(PolnochBlocks.LOCKER), "the locker is still a locker");
					noises.set((int) round.noiseCount());
					round.senses().getIn(player, HidingKind.LOCKER, locker.get().pos(), Direction.NORTH);
				})
				.then("screamed", () -> round.traps().triggered() == 1, () -> {
					Noise scream = round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.TRAP).findFirst()
							.orElseThrow(() -> helper.assertionException("the doll made no noise"));
					helper.assertTrue(scream.radius() >= 20.0, "a scream heard far: " + scream);
					helper.assertValueEqual(scream.source(), Optional.of(player.getUUID()), "the noise is the hider's");
					helper.assertTrue(SliceGameTests.participant(round, player).concealment().seenEntering(), "the hiding place gave them away");
					helper.assertTrue(round.senses().getOut(player, true), "out of the locker");
				})
				.then("out", () -> !SliceGameTests.participant(round, player).concealment().hiding().enclosed(), () -> {
					// In front of the locker, facing its door (south), looking at it.
					Vec3 before = Vec3.atBottomCenterOf(locker.get().pos().north());
					player.snapTo(before.x, before.y, before.z, SOUTH, 25.0F);
					player.setYHeadRot(SOUTH);
					player.setYBodyRot(SOUTH);
					player.setOnGround(true);
					hands.set(true);
				})
				.then("pulled out", () -> !locker.get().armed(), () -> {
					hands.set(false);
					interactions.hands(player, false);
					helper.assertValueEqual(round.traps().disarmed(), 1, "the doll is out");
					helper.assertTrue(round.level().getBlockState(locker.get().mark().orElseThrow()).isAir(), "its leg is gone from the floor");
					helper.assertTrue(round.level().getBlockState(locker.get().pos()).is(PolnochBlocks.LOCKER), "the locker stays");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------------------

	private static Traps.Trap trap(Round round, TrapKind kind) {
		return round.traps().standing().stream().filter(trap -> trap.kind() == kind).findFirst()
				.orElseThrow(() -> new IllegalStateException("no " + kind.id() + " in " + round.traps().standing()));
	}

	/** Of two cells of the map, the one whose world block is not {@code taken}. */
	private static BlockPos other(Round round, BlockPos taken, BlockPos first, BlockPos second) {
		BlockPos a = round.toWorld(first);
		return a.equals(taken) ? round.toWorld(second) : a;
	}

	/** Stands the player at {@code at}, looking at the middle of the block {@code target} (the server aims by the head). */
	private static void look(ServerPlayer player, Vec3 at, BlockPos target) {
		Vec3 aim = Vec3.atCenterOf(target).subtract(at.add(0.0, player.getEyeHeight(), 0.0));
		float yaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
		float pitch = (float) Math.toDegrees(-Math.atan2(aim.y, Math.hypot(aim.x, aim.z)));
		player.snapTo(at.x, at.y, at.z, yaw, pitch);
		player.setYHeadRot(yaw);
		player.setYBodyRot(yaw);
		player.setOnGround(true);
	}
}
