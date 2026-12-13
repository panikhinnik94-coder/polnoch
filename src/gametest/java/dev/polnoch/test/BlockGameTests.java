package dev.polnoch.test;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.gear.StrongboxBlock;
import dev.polnoch.institute.InstituteEnums.LampPower;
import dev.polnoch.institute.LampBlock;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.WhiteBlock;
import dev.polnoch.objective.StageDefinition;
import dev.polnoch.objective.UseResult;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.block.HidingBlock;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundGear;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialDefinition;

/**
 * Server GameTests of the large map, «Корпус «Белый»» (after the first playtest of v0.1.0): its content, the chain of
 * its zones — the way forward is opened by the scenario only, a lock pick opens short cuts back — the start of a round,
 * two bot runs that play the trial to its end and the orderlies' walk round their routes. They run in a batch of their
 * own (the environment {@value #ENVIRONMENT}): the rounds are long, and a round takes one of the eight instances.
 */
public class BlockGameTests {
	static final String ENVIRONMENT = "polnoch-test:block";
	static final Identifier BLOCK = Polnoch.id("white_block");
	private static final String ROOM = "map.polnoch.white_block.room.";
	/** The block as the bots play it: the key card opens stairwell B, the exit is the vestibule of the reception hall. */
	static final BotGameTests.Course COURSE = new BotGameTests.Course(BLOCK, ROOM, "door_stairs", List.of("lamp_gate", "lamp_1", "fuse_box"), 4,
			count -> 6 + 2 * count, bot -> new BlockPos(2, WhiteBlock.GROUND_Y, 31 + bot), BotGameTests::plan);
	private static final float EAST = -90.0F;

	/** «Карты должны быть приближены масштабом»: the shipped trial and its map, by the numbers. */
	@GameTest(environment = ENVIRONMENT)
	public void blockContentLoads(GameTestHelper helper) {
		helper.assertTrue(ContentManager.lastReport().problems().isEmpty(), "content errors: " + ContentManager.lastReport().problems());
		TrialDefinition block = block(helper);
		helper.assertValueEqual(block.stages().stream().map(StageDefinition::id).toList(), List.of("power", "pass", "record", "exit"), "the four stages");
		helper.assertValueEqual(block.allTasks().size(), 6, "tasks of the block");
		helper.assertTrue(block.debug(), "the block of v0.2 is kept for developers: the whole hospital took its place in the lobby (stage 15)");

		BalanceDefinition balance = ContentManager.BALANCE.get(block.balance()).orElseThrow(() -> helper.assertionException("no balance"));
		helper.assertValueEqual(List.of(block.enemiesFor(1, balance), block.enemiesFor(2, balance), block.enemiesFor(3, balance), block.enemiesFor(4, balance)),
				List.of(4, 5, 6, 7), "4–7 orderlies by the size of the team");
		helper.assertValueEqual(List.of(block.tripwiresFor(1), block.tripwiresFor(4)), List.of(8, 14), "tripwires by the size of the team");
		helper.assertValueEqual(block.timings().timeLimitMinutes(), Optional.of(45.0), "three quarters of an hour for the whole block");
		helper.assertValueEqual(block.timings().ratingSMinutes(), Optional.of(18.0), "its own minutes for the rating S");
		helper.assertValueEqual(block.timings().ratingAMinutes(), Optional.of(30.0), "and for A");
		helper.assertTrue(Rating.of(true, 17, 0, 4, 4, balance, 18, 30) == Rating.S && Rating.of(true, 17, 3, 4, 4, balance, 18, 30) == Rating.A
				&& Rating.of(true, 29, 0, 4, 4, balance, 18, 30) == Rating.A && Rating.of(true, 31, 0, 4, 4, balance, 18, 30) == Rating.B
				&& Rating.of(true, 17, 0, 4, 4, balance) == Rating.A, "the rating goes by the trial's minutes when it has its own");

		MapTemplate map = block.mapTemplate();
		helper.assertValueEqual(map.id(), WhiteBlock.ID, "the map of the block");
		helper.assertTrue(map.sizeX() >= 100 && map.sizeZ() >= 60, "the size of a real building: " + map.sizeX() + " x " + map.sizeZ());
		List<MapZone> rooms = map.zones().values().stream().filter(zone -> zone.id().startsWith(MapTemplate.ROOM_PREFIX)).toList();
		helper.assertTrue(rooms.size() >= 60, "about sixty rooms, got " + rooms.size());
		helper.assertValueEqual(rooms.stream().map(zone -> zone.min().getY()).collect(Collectors.toSet()), Set.of(WhiteBlock.GROUND_Y, WhiteBlock.UPPER_Y),
				"two floors");

		Set<BlockPos> spots = new HashSet<>();
		int strongboxes = 0;

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);

					if (state.getBlock() instanceof HidingBlock hiding) {
						spots.add(hiding.spot(state, new BlockPos(x, y, z)));
					}

					if (state.getBlock() instanceof StrongboxBlock) {
						helper.assertTrue(state.getValue(StrongboxBlock.LOCKED), "a strongbox of the map is padlocked: " + x + " " + y + " " + z);
						strongboxes++;
					}
				}
			}
		}

		helper.assertTrue(spots.size() > 150, "hiding spots all over the block, got " + spots.size());
		helper.assertTrue(strongboxes >= 6, "strongboxes for those who carry a lock pick, got " + strongboxes);
		long ducts = map.forbidden().keySet().stream().filter(id -> id.startsWith("duct_")).count();
		helper.assertValueEqual(ducts, 4L, "four short ducts, not one in every room: " + map.forbidden().keySet());
		helper.assertTrue(map.spawns().size() >= 4, "a spawn point for each of 4 players, has " + map.spawns().size());
		helper.assertTrue(map.slots().getOrDefault("fuse", List.of()).size() >= 9, "fuse slots: three times the three fuses, " + map.slots());
		helper.assertTrue(map.slots().getOrDefault("keycard", List.of()).size() >= 6, "key card slots: " + map.slots());
		helper.assertTrue(map.slots().getOrDefault("record", List.of()).size() >= 4, "slots of the medical record: " + map.slots());
		helper.assertTrue(map.tripwires().size() >= 28, "places for tripwires: twice the most a round hangs, " + map.tripwires().size());

		for (TrialDefinition.EnemySpawn spawn : block.enemies()) {
			helper.assertValueEqual(spawn.type(), EnemyDefinition.ORDERLY, "the block has orderlies only");
			helper.assertTrue(map.route(spawn.route()).map(route -> route.size() >= 4).orElse(false), "a patrol route " + spawn.route());
		}

		for (String object : List.of("fuse_box", "switch", "gate_north", "gate_south", "lamp_gate", "door_stairs", "door_shortcut_a", "door_shortcut_b",
				"door_isolation", "exit_door_left", "exit_door_right", "exit_lamp", "alarm", "alarm_lamp_1", "alarm_lamp_4", "lamp_1")) {
			helper.assertTrue(map.object(object).isPresent(), "object " + object + " is missing on the block");
		}

		long lamps = map.objects().keySet().stream().filter(id -> id.startsWith("lamp_")).count();
		helper.assertTrue(lamps >= 100, "lamps the power lights, got " + lamps);
		helper.assertTrue(map.zone("exit").isPresent(), "the exit zone");
		helper.assertValueEqual(map.roomAt(8, WhiteBlock.GROUND_Y, 33), Optional.of(ROOM + "reception"), "the spawn is in the reception hall");
		helper.assertValueEqual(map.roomAt(40, WhiteBlock.GROUND_Y, 24), Optional.of(ROOM + "switchboard"), "the switchboard is by the gate");
		helper.assertValueEqual(map.roomAt(60, WhiteBlock.GROUND_Y, 15), Optional.of(ROOM + "ward"), "the general ward is beyond the gate");
		helper.assertValueEqual(map.roomAt(35, WhiteBlock.UPPER_Y, 20), Optional.of(ROOM + "archive"), "the archive is upstairs");
		helper.assertValueEqual(map.roomAt(23, WhiteBlock.UPPER_Y, 30), Optional.of(ROOM + "gallery"), "the gallery over the hall is a room of its own");
		helper.assertValueEqual(map.roomAt(0, 0, 0), Optional.empty(), "a wall is no room");
		helper.succeed();
	}

	/**
	 * The chain of the zones (the first playtest of v0.1.0: a key card found before the fuses, and a locked door into the
	 * room behind the card reader, let a team skip stages). Before the power nobody leaves the admission department,
	 * and neither the key card nor the record lies anywhere; the power opens the gate and puts the key card somewhere in
	 * the wards; the card reader of stairwell B is the only way upstairs; the record appears when the card is found. The
	 * two bolted doors are picked from their far side only, and the one upstairs halves the way back to the exit. The
	 * record sets off the alarm and opens the way out.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void zonesOpenInOrder(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "block_zones");
		Round round = start(helper, List.of(player), RoundOptions.instant(7001L));
		AtomicInteger noises = new AtomicInteger();
		AtomicReference<Double> longWay = new AtomicReference<>(0.0);
		BlockPos hall = new BlockPos(9, WhiteBlock.GROUND_Y, 33);
		BlockPos ward = new BlockPos(60, WhiteBlock.GROUND_Y, 15);
		BlockPos archive = new BlockPos(35, WhiteBlock.UPPER_Y, 27);

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + round.objectives().tasks().stream().map(task -> task.id() + "=" + task.status())
						.collect(Collectors.joining(",")))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					ServerLevel level = round.level();
					BlockPos spawn = mapCell(round, player.blockPosition());
					helper.assertValueEqual(round.map().roomAt(spawn.getX(), spawn.getY(), spawn.getZ()), Optional.of(ROOM + "reception"),
							"the round starts in the reception hall");

					for (String gate : List.of("gate_north", "gate_south", "exit_door_left", "exit_door_right")) {
						helper.assertValueEqual(Doors.lock(level, object(round, gate)), Optional.of(DoorLock.SEALED), gate + " is sealed: the script opens it");
					}

					helper.assertValueEqual(Doors.lock(level, object(round, "door_stairs")), Optional.of(DoorLock.KEYCARD), "stairwell B has a card reader");
					helper.assertValueEqual(Doors.lock(level, object(round, "door_shortcut_a")), Optional.of(DoorLock.BOLTED), "the short cut upstairs is bolted");
					helper.assertValueEqual(Doors.lock(level, object(round, "door_shortcut_b")), Optional.of(DoorLock.BOLTED), "the short cut in the zone wall too");
					helper.assertValueEqual(Doors.lock(level, object(round, "door_isolation")), Optional.of(DoorLock.BOARDED), "the isolation ward is boarded up");
					helper.assertTrue(!lit(round, "lamp_gate") && !lit(round, "lamp_1") && !lit(round, "exit_lamp"), "the block is dark");

					List<BlockPos> fuses = round.objectives().pickupPositions("fuses");
					helper.assertValueEqual(fuses.size(), 3, "three fuses lie at their slots");

					for (BlockPos fuse : fuses) {
						BlockPos at = mapCell(round, fuse);
						helper.assertTrue(at.getX() < WhiteBlock.ZONE_WALL_X && at.getY() < WhiteBlock.UPPER_Y, "a fuse lies in the admission department: " + at);
					}

					helper.assertTrue(round.objectives().pickupPositions("keycard").isEmpty() && round.objectives().pickupPositions("record").isEmpty(),
							"neither the key card nor the record lies anywhere before its stage");
					helper.assertTrue(way(round, hall, ward).isEmpty(), "before the power nobody walks into the wards");
					helper.assertTrue(way(round, hall, archive).isEmpty(), "nor upstairs");

					// A lock pick is no way forward: the bolt of the door in the zone wall hangs on the far side.
					BlockPos shortcut = object(round, "door_shortcut_b");
					stand(player, round, 44, WhiteBlock.GROUND_Y, 15);
					helper.assertTrue(!RoundGear.pickable(player, shortcut), "from the admission department there is nothing to pick");
					stand(player, round, 46, WhiteBlock.GROUND_Y, 15);
					helper.assertTrue(RoundGear.pickable(player, shortcut), "from the wards it is a short cut back");
					stand(player, round, 9, WhiteBlock.GROUND_Y, 33);
					round.objectives().completeCurrentStage();
				})
				.then("the gate is open", () -> Doors.opening(round.level(), object(round, "gate_north")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					ServerLevel level = round.level();
					helper.assertValueEqual(Doors.opening(level, object(round, "gate_south")), Optional.of(DoorOpening.OPEN), "both leaves of the gate");
					helper.assertTrue(round.isStageDone("power"), "the power stage is done");

					for (String lamp : round.map().objects().keySet()) {
						if (lamp.startsWith("lamp_")) {
							BlockState state = level.getBlockState(object(round, lamp));
							helper.assertTrue(lit(round, lamp), "the power lights " + lamp);
							if (lamp.equals("lamp_gate")) {
								helper.assertTrue(state.is(PolnochBlocks.SIGNAL_LAMP), "the lamp over the gate stays a signal lamp");
							} else {
								helper.assertTrue(state.is(PolnochBlocks.LAMP), "a lamp of the Institute: " + lamp);
								helper.assertValueEqual(state.getValue(LampBlock.POWER), lamp.startsWith("lamp_bright_") ? LampPower.BRIGHT : LampPower.NORMAL,
										"the power of " + lamp + " stays the map's when the script lights it");
							}
						}
					}

					helper.assertTrue(!lit(round, "exit_lamp") && !lit(round, "alarm_lamp_1"), "the exit and the alarm stay dark");
					List<BlockPos> card = round.objectives().pickupPositions("keycard");
					helper.assertValueEqual(card.size(), 1, "one key card lies at its slot");
					BlockPos at = mapCell(round, card.getFirst());
					helper.assertTrue(at.getX() > WhiteBlock.ZONE_WALL_X && at.getY() < WhiteBlock.UPPER_Y, "the key card lies in the wards: " + at);
					helper.assertTrue(round.objectives().pickupPositions("record").isEmpty(), "the record waits for its stage");
					helper.assertTrue(way(round, hall, ward).isPresent(), "the wards are open");
					helper.assertTrue(way(round, hall, archive).isEmpty(), "the upper floor is not: the card reader");

					helper.assertValueEqual(round.onUseBlock(player, card.getFirst()), UseResult.CONSUME, "the key card is picked up");
					helper.assertTrue(round.isStageDone("pass"), "the pass stage is done");
					List<BlockPos> record = round.objectives().pickupPositions("record");
					helper.assertValueEqual(record.size(), 1, "the medical record lies at its slot");
					BlockPos slot = mapCell(round, record.getFirst());
					helper.assertValueEqual(round.map().roomAt(slot.getX(), WhiteBlock.UPPER_Y, slot.getZ()), Optional.of(ROOM + "archive"),
							"in the archive: " + slot);

					// The card reader, as the one with the card opens it.
					Doors.setLock(level, object(round, "door_stairs"), DoorLock.NONE);
					double there = length(way(round, archive, hall).orElseThrow(() -> helper.assertionException("no way from the archive to the hall")));
					longWay.set(there);
					helper.assertTrue(there > 160.0, "the way back round by stairwell B is long: " + there);

					// The short cut upstairs: bolted on the corridor's side, a blank door from the stairs.
					BlockPos shortcut = object(round, "door_shortcut_a");
					stand(player, round, 30, WhiteBlock.UPPER_Y, 54);
					helper.assertTrue(!RoundGear.pickable(player, shortcut), "from stairwell A there is nothing to pick");
					stand(player, round, 30, WhiteBlock.UPPER_Y, 52);
					helper.assertTrue(RoundGear.pickable(player, shortcut), "from the south corridor of the upper floor it is picked");
					Doors.setLock(level, shortcut, DoorLock.NONE);
					double back = length(way(round, archive, hall).orElseThrow(() -> helper.assertionException("no short way from the archive to the hall")));
					helper.assertTrue(back < there - 60.0, "down stairwell A the way back is far shorter: " + back + " against " + there);

					noises.set((int) round.noiseCount());
					helper.assertTrue(round.objectives().completeTask("record"), "the record is taken");
				})
				.then("the alarm rings", () -> round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.ALARM), () -> {
					Noise alarm = round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.ALARM).findFirst().orElseThrow();
					helper.assertTrue(Math.abs(alarm.radius() - 48.0) < 1e-6, "the alarm carries 48 blocks: " + alarm);
					helper.assertTrue(alarm.pos().distanceTo(Vec3.atCenterOf(object(round, "alarm"))) < 0.01, "it rings in the archive: " + alarm);

					for (int lamp = 1; lamp <= 4; lamp++) {
						helper.assertTrue(lit(round, "alarm_lamp_" + lamp), "the red lamp " + lamp + " of the archive");
					}
				})
				.then("the way out is open", () -> round.isStageDone("record")
						&& Doors.opening(round.level(), object(round, "exit_door_left")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					helper.assertValueEqual(Doors.opening(round.level(), object(round, "exit_door_right")), Optional.of(DoorOpening.OPEN), "both leaves of the exit");
					helper.assertTrue(lit(round, "exit_lamp"), "the lamp between them");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The start of a round with its enemies: four orderlies for one player, each at the first point of its route and
	 * none of them near the reception hall; eight tripwires hang.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 900)
	public void roundStartsFarFromOrderlies(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "block_start");
		Round round = start(helper, List.of(player), RoundOptions.instant(7002L).withEnemies(true));
		TrialDefinition block = block(helper);

		new Scenario(helper)
				.diagnostics(round::toString)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					List<EnemyBrain> brains = round.enemies().brains();
					helper.assertValueEqual(brains.size(), 4, "orderlies for one player");
					helper.assertValueEqual(round.traps().hung(), 8, "tripwires for one player");

					for (int i = 0; i < brains.size(); i++) {
						String name = block.enemies().get(i).route();
						List<BlockPos> route = round.map().route(name).orElseThrow();
						EnemyBrain brain = brains.get(i);
						helper.assertValueEqual(brain.route().size(), route.size(), "the route " + name + " of orderly " + i);
						helper.assertTrue(brain.mob().position().distanceTo(Vec3.atBottomCenterOf(round.toWorld(route.getFirst()))) < 1.0,
								"orderly " + i + " starts at the first point of " + name + ", is at " + brain.mob().position());
						helper.assertTrue(brain.mob().distanceTo(player) > 24.0, "the orderly of " + name + " starts " + brain.mob().distanceTo(player)
								+ " blocks from the player");
					}

					helper.assertValueEqual(block.enemies().stream().limit(4).map(TrialDefinition.EnemySpawn::route).toList(),
							List.of("a_north", "b_ward", "c_west", "b_east"), "every zone has an orderly before any has two");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** One bot plays the whole block to its end: the fuses, the switch, the key card, stairwell B, the record, the way out. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 20000)
	public void botRunSolo(GameTestHelper helper) {
		BotGameTests.run(helper, COURSE, 1, 7101L);
	}

	/** Four bots do, with another seed. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 20000)
	public void botRunFour(GameTestHelper helper) {
		BotGameTests.run(helper, COURSE, 4, 7104L);
	}

	/** Every orderly of the block walks its route to the last point: through the fire doors, the rooms, round its zone. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 20000)
	public void orderliesWalkTheirRounds(GameTestHelper helper) {
		BotGameTests.walkRounds(helper, block(helper), BLOCK, "block_watcher", 7110L, new BlockPos(2, WhiteBlock.GROUND_Y, 33));
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	static TrialDefinition block(GameTestHelper helper) {
		return ContentManager.TRIAL.get(BLOCK).orElseThrow(() -> helper.assertionException("trial " + BLOCK + " is not loaded"));
	}

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, RoundOptions options) {
		return SliceGameTests.start(helper, BLOCK, players, options);
	}

	private static BlockPos object(Round round, String id) {
		return SliceGameTests.object(round, id);
	}

	private static boolean lit(Round round, String object) {
		return SliceGameTests.lit(round, object);
	}

	/** A position of the round's level as a cell of the map. */
	private static BlockPos mapCell(Round round, BlockPos world) {
		return world.subtract(round.toWorld(BlockPos.ZERO));
	}

	/** Puts the player on the floor of a cell of the map, facing east. */
	private static void stand(ServerPlayer player, Round round, int x, int y, int z) {
		Vec3 pos = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, y, z)));
		player.snapTo(pos.x, pos.y, pos.z, EAST, 0.0F);
		player.setOnGround(true);
	}

	/** The way a body two blocks tall walks between two cells of the map, through the doors anyone opens. */
	private static Optional<List<EnemyPaths.Waypoint>> way(Round round, BlockPos from, BlockPos to) {
		return round.enemies().paths(true).find(round.toWorld(from), round.toWorld(to), 0.0, false);
	}

	private static double length(List<EnemyPaths.Waypoint> path) {
		double total = 0.0;

		for (int i = 1; i < path.size(); i++) {
			total += path.get(i).pos().distanceTo(path.get(i - 1).pos());
		}

		return total;
	}
}
