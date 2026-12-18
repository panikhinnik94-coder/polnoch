package dev.polnoch.test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.map.MapObject;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.map.TrialMaps;
import dev.polnoch.map.WhiteBlock;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.RoomSound;
import dev.polnoch.stealth.SoundField;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialDefinition;

/**
 * Stage 12: «навигация и звук по графу комнат» on the map the size of «Корпус «Белый»». The package carries the graph of
 * the rooms; enemies find their ways over it first and search the blocks of those rooms only; noises spread over the
 * rooms and portals instead of a flood over the blocks — as loud as the flood heard them, for a small part of the work.
 */
public class RoomGraphGameTests {
	private static final BlockPos SPAWN = new BlockPos(8, WhiteBlock.GROUND_Y, 33);
	private static final BlockPos CLOAKROOM = new BlockPos(15, WhiteBlock.GROUND_Y, 6);
	private static final BlockPos SWITCHBOARD = new BlockPos(40, WhiteBlock.GROUND_Y, 24);
	private static final BlockPos ARCHIVE = new BlockPos(35, WhiteBlock.UPPER_Y, 20);
	private static final BlockPos CORRIDOR_C = new BlockPos(35, WhiteBlock.UPPER_Y, 33);
	private static final BlockPos CORRIDOR_A_NORTH = new BlockPos(15, WhiteBlock.GROUND_Y, 15);

	/** The graph in the package: every room, every door in a portal; Полигон-0 has none. */
	@GameTest(environment = BlockGameTests.ENVIRONMENT)
	public void roomGraphIsInThePackage(GameTestHelper helper) {
		TrialDefinition block = ContentManager.TRIAL.get(BlockGameTests.BLOCK).orElseThrow(() -> helper.assertionException("no block"));
		MapTemplate map = block.mapTemplate();
		RoomGraph graph = map.rooms();
		helper.assertTrue(!graph.isEmpty(), "the block has a room graph");
		Set<String> rooms = map.zones().keySet().stream().filter(zone -> zone.startsWith(MapTemplate.ROOM_PREFIX)).collect(Collectors.toSet());
		Set<String> withAreas = graph.areas().stream().map(RoomGraph.Area::room).collect(Collectors.toSet());
		helper.assertValueEqual(withAreas, rooms, "every room is in the graph");
		helper.assertTrue(graph.portals().size() >= 100, "a portal for every doorway: " + graph.portals().size());

		for (MapObject object : map.objects().values()) {
			if (object.id().startsWith("door_") || object.id().startsWith("gate_") || object.id().startsWith("exit_door_")) {
				BlockPos pos = object.pos();
				int portal = graph.portalAt(pos.getX(), pos.getY(), pos.getZ());
				helper.assertTrue(portal >= 0 && graph.portals().get(portal).doors().contains(pos), "the door " + object.id() + " is a portal of the graph");
			}
		}

		int spawn = graph.areaAt(SPAWN.getX(), SPAWN.getY(), SPAWN.getZ());
		helper.assertTrue(spawn >= 0 && graph.areas().get(spawn).room().equals("room_reception"), "the spawn is in the reception hall's area");
		helper.assertValueEqual(graph.areaAt(0, 0, 0), -1, "a wall is in no area");
		helper.assertTrue(TrialMaps.get(PolygonZero.ID).orElseThrow().rooms().isEmpty(), "Полигон-0 has no rooms");
		helper.succeed();
	}

	/**
	 * «Путь врага ищется по графу комнат, по блокам — только внутри комнаты»: the way across zone A goes through the
	 * rooms of the way the graph found, never expanding more cells than the search of the whole map; where the scenario
	 * has not opened the way, the graph knows at once that there is none (before stage 12: a search of 24 000 cells).
	 */
	@GameTest(environment = BlockGameTests.ENVIRONMENT, maxTicks = 600)
	public void waysGoOverTheRooms(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "graph_ways");
		Round round = SliceGameTests.start(helper, BlockGameTests.BLOCK, List.of(player), RoundOptions.instant(1201L));

		new Scenario(helper)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					EnemyPaths rooms = round.enemies().paths(true);
					EnemyPaths blocks = round.enemies().pathsOverBlocks(true);
					List<EnemyPaths.Waypoint> way = rooms.find(round.toWorld(CLOAKROOM), round.toWorld(SWITCHBOARD), 0.0, false)
							.orElseThrow(() -> helper.assertionException("no way from the cloakroom to the switchboard"));
					helper.assertTrue(rooms.corridorUsed(), "the way went over the room graph");
					int overRooms = rooms.expanded();
					List<EnemyPaths.Waypoint> whole = blocks.find(round.toWorld(CLOAKROOM), round.toWorld(SWITCHBOARD), 0.0, false)
							.orElseThrow(() -> helper.assertionException("no way over the blocks"));
					int overBlocks = blocks.expanded();
					helper.assertTrue(overRooms <= overBlocks, "the rooms of the way are a part of the map: " + overRooms + " cells against " + overBlocks);
					helper.assertTrue(length(way) <= length(whole) * 1.1 + 1.0, "and the way is as short: " + length(way) + " against " + length(whole));

					// Before the power the gate is sealed and stairwell B has a card reader: no way upstairs, known at once.
					helper.assertTrue(rooms.find(round.toWorld(SPAWN), round.toWorld(ARCHIVE), 0.0, false).isEmpty(), "no way to the archive yet");
					helper.assertValueEqual(rooms.expanded(), 0, "the graph knew it without a search");
					helper.assertTrue(blocks.find(round.toWorld(SPAWN), round.toWorld(ARCHIVE), 0.0, false).isEmpty(), "the blocks agree");
					Polnoch.LOGGER.info("Ways over the room graph of {}: {} cells against {} over the blocks; no way upstairs: 0 cells against {}",
							BlockGameTests.BLOCK, overRooms, overBlocks, blocks.expanded());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Шум расходится по комнатам и проходам, без заливки по блокам»: the alarm of the archive spreads over the rooms —
	 * heard in the corridor about as loud as the flood heard it, for a fifth of the work at most —, and a closed door
	 * still muffles a noise.
	 */
	@GameTest(environment = BlockGameTests.ENVIRONMENT, maxTicks = 600)
	public void noisesSpreadOverTheRooms(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "graph_noise");
		Round round = SliceGameTests.start(helper, BlockGameTests.BLOCK, List.of(player), RoundOptions.instant(1202L));

		new Scenario(helper)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					ServerLevel level = round.level();
					Vec3 bell = Vec3.atCenterOf(SliceGameTests.object(round, "alarm"));
					Noise alarm = round.noise(bell, NoiseKind.ALARM, 48.0, Optional.of(player.getUUID()));
					SoundField field = round.senses().field(alarm);
					helper.assertTrue(field instanceof RoomSound, "the alarm spreads over the rooms: " + field.getClass().getSimpleName());
					Vec3 ear = Vec3.atBottomCenterOf(round.toWorld(CORRIDOR_C)).add(0, 1.6, 0);
					double overRooms = field.strength(ear);
					// The whole fill of the blocks: the work the rooms save. v0.6.3: the way searched to the listener alone (what the
					// round does off the rooms) costs the same.
					SoundField flood = SoundField.fill(level, bell, 48.0, round.balance().stealth());
					double overBlocks = flood.strength(ear);
					SoundField toTheEar = SoundField.flood(level, bell, 48.0, round.balance().stealth());
					helper.assertTrue(Math.abs(toTheEar.strength(ear) - overBlocks) < 1.0e-9, "the way to the listener costs what the fill says: "
							+ toTheEar.strength(ear) + " against " + overBlocks);
					int earWork = toTheEar.size();
					helper.assertTrue(earWork < flood.size(), "for less work: " + earWork + " against " + flood.size());
					// And anywhere around the bell, through floors and walls: the same costs as the fill, place by place.
					java.util.Random random = new java.util.Random(4801L);

					for (int i = 0; i < 60; i++) {
						Vec3 somewhere = bell.add(random.nextInt(61) - 30, random.nextInt(13) - 6, random.nextInt(61) - 30);
						double searched = toTheEar.cost(somewhere);
						double filled = flood.cost(somewhere);
						helper.assertTrue(Double.isInfinite(searched) ? Double.isInfinite(filled) : Math.abs(searched - filled) < 1.0e-9,
								"the way to " + somewhere + " costs what the fill says: " + searched + " against " + filled);
					}
					helper.assertTrue(overRooms > 0.3, "the corridor hears the alarm: " + overRooms);
					helper.assertTrue(Math.abs(overRooms - overBlocks) < 0.25, "about as loud as the flood: " + overRooms + " against " + overBlocks);
					helper.assertTrue(field.size() * 5 < flood.size(), "for a fraction of the work: " + field.size() + " against " + flood.size());
					helper.assertTrue(round.senses().audibleAt(ear, alarm.serial()).stream().anyMatch(hearing -> hearing.noise() == alarm),
							"an orderly there hears it");

					// A slam in the cloakroom heard from the corridor: louder through the open door than through the closed one.
					BlockPos door = round.toWorld(new BlockPos(15, WhiteBlock.GROUND_Y, 13));
					Vec3 slam = Vec3.atBottomCenterOf(round.toWorld(CLOAKROOM)).add(0, 1.0, 0);
					Vec3 outside = Vec3.atBottomCenterOf(round.toWorld(CORRIDOR_A_NORTH)).add(0, 1.6, 0);
					helper.assertValueEqual(Doors.opening(level, door), Optional.of(DoorOpening.CLOSED), "the cloakroom door is shut");
					double shut = RoomSound.spread(level, round.rooms().orElseThrow(), slam, 16.0, round.balance().stealth()).orElseThrow().strength(outside);
					Doors.set(level, door, DoorOpening.OPEN);
					double open = RoomSound.spread(level, round.rooms().orElseThrow(), slam, 16.0, round.balance().stealth()).orElseThrow().strength(outside);
					helper.assertTrue(open > shut && shut > 0.0, "a closed door muffles: " + shut + " shut, " + open + " open");
					Polnoch.LOGGER.info("The alarm over the rooms of {}: strength {} in the corridor ({} by the flood), {} cells of work against {} "
							+ "({} for the way to the listener alone)", BlockGameTests.BLOCK, overRooms, overBlocks, field.size(), flood.size(), earWork);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	private static double length(List<EnemyPaths.Waypoint> path) {
		double total = 0.0;

		for (int i = 1; i < path.size(); i++) {
			total += path.get(i).pos().distanceTo(path.get(i - 1).pos());
		}

		return total;
	}
}
