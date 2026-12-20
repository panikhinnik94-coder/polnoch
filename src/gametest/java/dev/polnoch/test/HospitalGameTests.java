package dev.polnoch.test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.core.TickBudget;
import dev.polnoch.data.ContentManager;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.BehaviorNode;
import dev.polnoch.enemy.BehaviorTree;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.institute.BarsBlock;
import dev.polnoch.institute.InstituteEnums;
import dev.polnoch.institute.InstituteEnums.PosterKind;
import dev.polnoch.institute.InstituteEnums.SignText;
import dev.polnoch.institute.PosterBlock;
import dev.polnoch.institute.RoomNumberBlock;
import dev.polnoch.institute.SignBlock;
import dev.polnoch.institute.Tier;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.map.WhiteHospital;
import dev.polnoch.net.AtmospherePayload;
import dev.polnoch.objective.StageDefinition;
import dev.polnoch.objective.TaskRuntime;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.prop.CurtainBlock;
import dev.polnoch.prop.GurneyBlock;
import dev.polnoch.prop.Gurneys;
import dev.polnoch.prop.IvStandBlock;
import dev.polnoch.prop.LiftBrakeBlock;
import dev.polnoch.prop.LiftDialBlock;
import dev.polnoch.prop.WinchBlock;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.LightField;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Sight;
import dev.polnoch.trial.Atmosphere;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundDoors;
import dev.polnoch.trial.RoundLift;
import dev.polnoch.trial.RoundListener;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundProps;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.Traps;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.TrialManager;
import dev.polnoch.trial.TrialResults;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TimerDefinition;
import dev.polnoch.trial.script.TrialEvent;

/**
 * Stage 15, «Корпус «Белый» и Доктор Шелест»: the whole hospital and its host. The trial and its map by the numbers; the
 * chain of the scenario (the floors light up one by one, the key card, the code of the head's office, the samples open
 * the wing, the lift); the blackout and the breakers, pushed by players and pulled by the host; the lamp that sees into a
 * locker; the ward round; gurneys and IV stands; the winch that takes two; the chase in the morgue. The bots play the
 * hospital to its end on three seeds, the enemies walk their routes, and the tick keeps its budget with four players and
 * ten enemies.
 */
public class HospitalGameTests {
	static final String ENVIRONMENT = "polnoch-test:hospital";
	/** The long runs (the bots, the walks, the tick budget): a batch of their own. */
	static final String BOTS = "polnoch-test:hospital_bots";
	static final Identifier HOSPITAL = WhiteHospital.ID;
	static final String ROOM = "map.polnoch.white_hospital.room.";
	/** The test's own host: Доктор Шелест with a breaker every 5 seconds (data/polnoch-test). */
	static final Identifier SURGEON = Identifier.fromNamespaceAndPath("polnoch-test", "surgeon");
	private static final int G = WhiteHospital.GROUND_Y;
	private static final int U = WhiteHospital.UPPER_Y;
	private static final int T = WhiteHospital.TOP_Y;
	private static final int B = WhiteHospital.BASEMENT_Y;
	private static final List<BlockPos> EXITS = List.of(new BlockPos(67, B, 48), new BlockPos(68, B, 48), new BlockPos(67, B, 47), new BlockPos(68, B, 49));
	/** The hospital as the night runs play it. */
	static final BotGameTests.Course COURSE = new BotGameTests.Course(HOSPITAL, ROOM, "door_stairs", List.of("lamp_g_1", "lamp_u_1", "lamp_t_1"), 4,
			count -> 20 + 6 * count, bot -> EXITS.get(bot % EXITS.size()), HospitalGameTests::plan);
	private static final float SOUTH = 0.0F;
	private static final float WEST = 90.0F;
	private static final float NORTH = 180.0F;
	private static final float EAST = -90.0F;
	/** How long the tick budget is measured. */
	private static final int BUDGET_TICKS = 600;

	/** «Три этажа и подвал-морг, палаты, операционные, вентиляция, лифт»: the shipped trial, its host and its map. */
	@GameTest(environment = ENVIRONMENT)
	public void hospitalContentLoads(GameTestHelper helper) {
		helper.assertTrue(ContentManager.lastReport().problems().isEmpty(), "content errors: " + ContentManager.lastReport().problems());
		TrialDefinition hospital = hospital(helper);
		helper.assertValueEqual(hospital.stages().stream().map(StageDefinition::id).toList(), List.of("rounds", "files", "procedure", "discharge"),
				"«Обход», «Картотека», «Процедура», «Выписка»");
		helper.assertValueEqual(hospital.allTasks().size(), 15, "tasks of the hospital");
		helper.assertTrue(!hospital.debug(), "the hospital is the trial for players");
		helper.assertValueEqual(hospital.power().stream().map(TrialDefinition.PowerSection::id).toList(), List.of("ground", "upper", "lab"),
				"a power section for each floor");
		helper.assertValueEqual(hospital.timings().timeLimitMinutes(), Optional.of(60.0), "an hour for the whole hospital");
		// Every stage has the announcer's reminder: «Процедура» had none, and the players of v0.3.0 did not know where to
		// take the samples.
		Set<String> timers = hospital.timers().stream().map(TimerDefinition::id).collect(Collectors.toSet());
		helper.assertTrue(timers.containsAll(Set.of("hint", "hint_card", "hint_code", "hint_samples", "hint_lab", "hint_lift")),
				"a reminder in every stage: " + timers);

		EnemyDefinition shelest = ContentManager.ENEMY.get(EnemyDefinition.SHELEST).orElseThrow(() -> helper.assertionException("Доктор Шелест is not loaded"));
		helper.assertValueEqual(shelest.body(), EnemyDefinition.SHELEST, "his own body");
		EnemyDefinition.Lamp lamp = shelest.lamp().orElseThrow(() -> helper.assertionException("Доктор Шелест has no lamp"));
		helper.assertTrue(lamp.level() == 15 && lamp.range() == 10.0 && lamp.halfAngle() == 25.0, "the lamp of the bible: " + lamp);
		helper.assertTrue(shelest.senses().darkHearingMultiplier() > 1.0, "in the dark he goes for the sound: " + shelest.senses());
		BehaviorTree tree = ContentManager.BEHAVIOR_TREE.get(shelest.tree()).orElseThrow(() -> helper.assertionException("no tree " + shelest.tree()));
		helper.assertTrue(tree.leafTypes().contains(BehaviorNode.Type.BREAKER) && tree.leafTypes().contains(BehaviorNode.Type.WARD_ROUND),
				"he puts out the lights and goes on ward rounds: " + tree.leafTypes());
		helper.assertTrue(hospital.enemies().stream().allMatch(spawn -> spawn.type().equals(EnemyDefinition.ORDERLY)),
				"the trial brings orderlies; the script brings Доктор Шелест");

		MapTemplate map = hospital.mapTemplate();
		helper.assertValueEqual(map.id(), HOSPITAL, "the map of the hospital");
		helper.assertTrue(map.sizeX() >= 130 && map.sizeZ() >= 60, "the size of the whole hospital: " + map.sizeX() + " x " + map.sizeZ());
		List<MapZone> rooms = map.zones().values().stream().filter(zone -> zone.id().startsWith(MapTemplate.ROOM_PREFIX)).toList();
		helper.assertTrue(rooms.size() >= 80, "about ninety rooms, got " + rooms.size());
		helper.assertValueEqual(rooms.stream().map(zone -> zone.min().getY()).collect(Collectors.toSet()), Set.of(B, G, U, T), "three floors and the basement");
		helper.assertTrue(map.forbidden().keySet().stream().anyMatch(id -> id.startsWith("duct_")), "ducts: " + map.forbidden().keySet());

		int gurneys = 0;
		int stands = 0;
		Set<String> numbers = new HashSet<>();
		int steelSteps = 0;
		int concreteSteps = 0;
		int redRails = 0;
		int curtains = 0;
		int sheets = 0;

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);
					gurneys += state.getBlock() instanceof GurneyBlock ? 1 : 0;
					stands += IvStandBlock.standing(state) ? 1 : 0;

					steelSteps += state.is(PolnochBlocks.STEEL_STEP) ? 1 : 0;
					concreteSteps += state.is(PolnochBlocks.CONCRETE_STEP) ? 1 : 0;
					redRails += state.is(PolnochBlocks.BARS) && state.getValue(BarsBlock.PAINT) == InstituteEnums.BarsPaint.RED ? 1 : 0;

					if (CurtainBlock.is(state) && state.getValue(CurtainBlock.HALF) == Tier.LOWER) {
						helper.assertTrue(!state.getValue(CurtainBlock.PARTED) && CurtainBlock.is(map.getState(x, y + 1, z))
								&& map.getState(x, y + 1, z).getValue(CurtainBlock.HALF) == Tier.UPPER, "a curtain hangs straight, two blocks high, at " + x + " " + y + " " + z);
						curtains += state.getValue(CurtainBlock.CLOTH) == CurtainBlock.Cloth.CURTAIN ? 1 : 0;
						sheets += state.getValue(CurtainBlock.CLOTH) == CurtainBlock.Cloth.SHEET ? 1 : 0;
					}

					if (state.is(PolnochBlocks.ROOM_NUMBER)) {
						helper.assertTrue(state.getValue(RoomNumberBlock.NUMBER) > 0, "a number plate without a number at " + x + " " + y + " " + z);
						numbers.add(state.getValue(RoomNumberBlock.DEPT).getSerializedName() + "-" + state.getValue(RoomNumberBlock.NUMBER));
					}
				}
			}
		}

		helper.assertTrue(gurneys >= 6 && stands >= 8, "gurneys in the corridors and IV stands by the beds: " + gurneys + ", " + stands);
		// v0.6.4 (stage 24): the fire stairs to the morgue on steel with red railings, the service stairs of the laboratory
		// on concrete — two stairs, not one in two places.
		helper.assertTrue(steelSteps >= 10 && concreteSteps >= 10 && redRails >= 7,
				"steel and concrete steps, red railings: " + steelSteps + ", " + concreteSteps + ", " + redRails);
		// v0.6.5 (stage 24, «занавеси и простыни, режущие обзор»): the beds of the wards, the intensive care, the recovery and
		// the dressing room behind curtains, the stalls of the showers too; rows of sheets on lines in the laundry.
		helper.assertTrue(curtains >= 80 && sheets >= 25, "curtains by the beds and sheets in the laundry: " + curtains + ", " + sheets);
		// v0.6.4 (stage 24, «номера комнат»): every room but the ways has its number on a plate by its door (tools/dress.py).
		helper.assertTrue(numbers.size() >= 60 && numbers.containsAll(Set.of("a-1", "b-1", "b-2", "b-3", "c-1", "c-2", "d-1", "e-1")),
				"the number plates of the rooms: " + numbers.size() + " " + numbers);

		for (String object : List.of("fuse_box_1", "fuse_box_2", "fuse_box_3", "breaker_ground", "breaker_upper", "breaker_lab", "gate_north", "door_stairs",
				"door_office", "duty_log", "office_button_red", "office_button_yellow", "door_wing_upper", "door_wing_lower", "analyzer", "winch", "lift_brake",
				"shaft_hatch", "lift_dial_machine", "lift_dial_top", "lift_dial_bottom", "lift_top_door", "lift_bottom_door", "shelest_morgue", "note_1",
				"note_4", "lamp_g_1", "lamp_u_1", "lamp_t_1")) {
			helper.assertTrue(map.object(object).isPresent(), "object " + object + " is missing on the hospital");
		}

		for (String route : List.of("shelest_wards", "shelest_upper", "shelest_lab", "shelest_morgue", "d_lab", "e_morgue")) {
			helper.assertTrue(map.route(route).map(points -> points.size() >= 4).orElse(false), "a route " + route);
		}

		MapZone top = map.zone("lift_top").orElseThrow(() -> helper.assertionException("no zone lift_top"));
		MapZone bottom = map.zone("lift_bottom").orElseThrow(() -> helper.assertionException("no zone lift_bottom"));
		helper.assertValueEqual(top.max().subtract(top.min()), bottom.max().subtract(bottom.min()), "the cabin is one size at the top and at the bottom");
		helper.assertTrue(map.zone("exit").isPresent(), "the exit zone");
		helper.assertValueEqual(map.slots().getOrDefault("office_record", List.of()).size(), 2, "the office record lies on one of two desks");
		helper.assertTrue(map.slots().getOrDefault("samples", List.of()).size() >= 3, "places of the sample case");
		helper.assertValueEqual(map.slots().getOrDefault("handwheel", List.of()).size(), 3, "v0.6.1: three places of the winch's hand wheel");
		helper.assertValueEqual(map.roomAt(128, T, 18), Optional.of(ROOM + "lift_machine"), "the machine room of the lift is by its shaft");
		helper.assertValueEqual(map.roomAt(128, B, 19), Optional.of(ROOM + "lift_pit"), "the pit is under it");
		helper.assertValueEqual(map.roomAt(8, G, 33), Optional.of(ROOM + "reception"), "the spawn is in the reception hall");
		helper.assertValueEqual(map.roomAt(112, T, 19), Optional.of(ROOM + "lab"), "the laboratory is on the third floor of the wing");
		helper.assertValueEqual(map.roomAt(110, B, 20), Optional.of(ROOM + "morgue"), "the morgue is in the basement");
		helper.assertValueEqual(map.roomAt(100, B, 44), Optional.of(ROOM + "freight_tunnel"), "the freight tunnel leads out");
		helper.assertValueEqual(map.roomAt(89, B, 44), Optional.of(ROOM + "boiler_room"), "past the boiler room");

		// The block of v0.2 left the lobby for developers: the hospital took its place.
		helper.assertTrue(BlockGameTests.block(helper).debug(), "the block of v0.2 is a developers' trial now");
		helper.succeed();
	}

	/**
	 * The chain of the scenario. In the dark only admission is open; each fuse box lights its own floor; all three open
	 * the gate into the wards and put the key card there; the card reader of stairwell B is the way up; two records lie in
	 * the archive and the third behind the code lock of the head's office, which the duty log's code opens; the sample
	 * case lies in the operating block, and taking it opens the passage into the wing; the samples in the analyzer open
	 * the lift; the morgue is reached only by the lift.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void zonesOpenInOrder(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_zones");
		Round round = start(helper, List.of(player), RoundOptions.instant(15001L));
		BlockPos hall = new BlockPos(9, G, 33);
		BlockPos ward = new BlockPos(60, G, 15);
		BlockPos archive = new BlockPos(35, U, 20);
		BlockPos office = new BlockPos(37, U, 42);
		BlockPos lab = new BlockPos(112, T, 19);
		BlockPos cabin = new BlockPos(123, T, 19);
		BlockPos morgue = new BlockPos(119, B, 30);

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					ServerLevel level = round.level();
					helper.assertValueEqual(round.place(SliceGameTests.participant(round, player)), ROOM + "reception", "the round starts in the reception hall");

					for (String door : List.of("gate_north", "gate_south", "door_office", "door_wing_upper", "door_wing_lower", "lift_top_door", "lift_bottom_door")) {
						helper.assertValueEqual(Doors.lock(level, object(round, door)), Optional.of(DoorLock.SEALED), door + " is sealed: the script opens it");
					}

					helper.assertValueEqual(Doors.lock(level, object(round, "door_stairs")), Optional.of(DoorLock.KEYCARD), "stairwell B has a card reader");

					for (String section : List.of("ground", "upper", "lab")) {
						helper.assertTrue(!round.power().lit(section) && !round.power().fused(section), "no power in " + section);
					}

					helper.assertTrue(!lit(round, "lamp_g_1") && !lit(round, "lamp_u_1") && !lit(round, "lamp_t_1"), "the hospital is dark");
					helper.assertTrue(powered(round, "breaker_ground"), "a breaker stands up: only its fuse is missing");
					List<BlockPos> fuses = round.objectives().pickupPositions("fuses");
					helper.assertValueEqual(fuses.size(), 3, "three fuses lie at their slots");

					for (BlockPos fuse : fuses) {
						BlockPos at = mapCell(round, fuse);
						// Admission is the ground floor west of the gate and, since stage 24, the mezzanine of its hall above it.
						helper.assertTrue(at.getX() < 45, "a fuse lies in admission: " + at);
					}

					for (String task : List.of("keycard", "records", "office_record", "samples")) {
						helper.assertTrue(round.objectives().pickupPositions(task).isEmpty(), "nothing of " + task + " lies anywhere before its stage");
					}

					helper.assertTrue(way(round, hall, ward).isEmpty(), "before the power nobody walks into the wards");
					helper.assertTrue(way(round, hall, archive).isEmpty(), "nor upstairs");
					helper.assertTrue(round.objectives().completeTask("fuse_box_1"), "the first fuse goes in");
				})
				.then("the ground floor is lit", () -> round.power().lit("ground"), () -> {
					helper.assertTrue(lit(round, "lamp_g_1") && lit(round, "fuse_box_1"), "the lamps of the ground floor and the fuse box");
					helper.assertTrue(!lit(round, "lamp_u_1") && !lit(round, "lamp_t_1"), "the other floors stay dark");
					helper.assertTrue(!round.isStageDone("rounds"), "two boxes to go");
					round.objectives().completeCurrentStage();
				})
				.then("the gate is open", () -> Doors.opening(round.level(), object(round, "gate_north")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					for (String lamp : round.map().objects().keySet()) {
						if (lamp.startsWith("lamp_g_") || lamp.startsWith("lamp_u_") || lamp.startsWith("lamp_t_")) {
							helper.assertTrue(lit(round, lamp), "the power lights " + lamp);
						}
					}

					List<BlockPos> card = round.objectives().pickupPositions("keycard");
					helper.assertValueEqual(card.size(), 1, "one key card lies at its slot");
					BlockPos at = mapCell(round, card.getFirst());
					helper.assertTrue(at.getX() > 45 && at.getX() < WhiteHospital.WING_X && at.getY() < U, "the key card lies in the wards: " + at);
					List<BlockPos> records = round.objectives().pickupPositions("records");
					helper.assertValueEqual(records.size(), 2, "two records lie in the archive");

					for (BlockPos record : records) {
						BlockPos slot = mapCell(round, record);
						helper.assertValueEqual(round.map().roomAt(slot.getX(), U, slot.getZ()), Optional.of(ROOM + "archive"), "a record in the archive: " + slot);
					}

					helper.assertTrue(round.objectives().pickupPositions("office_record").isEmpty(), "the third waits for the code");
					helper.assertTrue(way(round, hall, ward).isPresent(), "the wards are open");
					helper.assertTrue(way(round, hall, archive).isEmpty(), "the upper floor is not: the card reader");
					helper.assertValueEqual(round.onUseBlock(player, card.getFirst()), dev.polnoch.objective.UseResult.CONSUME, "the key card is picked up");
					// The card reader, as the one with the card opens it.
					Doors.setLock(round.level(), object(round, "door_stairs"), DoorLock.NONE);
					helper.assertTrue(way(round, hall, archive).isPresent(), "up stairwell B to the archive");
					helper.assertTrue(way(round, archive, office).isEmpty(), "the head's office is shut");

					// The code of the lock: the duty log has it, the buttons take it in its order.
					List<String> code = round.objectives().puzzleCode("office_code");
					helper.assertValueEqual(new HashSet<>(code), Set.of("office_button_red", "office_button_green", "office_button_blue", "office_button_yellow"),
							"a code of the four buttons");

					for (String button : code) {
						round.onUseBlock(player, object(round, button));
					}
				})
				.then("the office is open", () -> Doors.opening(round.level(), object(round, "door_office")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					helper.assertTrue(round.isTaskDone("office_code"), "the code is entered");
					List<BlockPos> third = round.objectives().pickupPositions("office_record");
					helper.assertValueEqual(third.size(), 1, "the third record lies in the office");
					BlockPos slot = mapCell(round, third.getFirst());
					helper.assertValueEqual(round.map().roomAt(slot.getX(), U, slot.getZ()), Optional.of(ROOM + "head_office"), "on the head's desk: " + slot);
					helper.assertTrue(way(round, archive, office).isPresent(), "the office is walked into");
					helper.assertTrue(round.objectives().completeTask("records") && round.objectives().completeTask("office_record"), "the files are complete");
				})
				.then("the samples lie in the operating block, the reminder where runs", () -> round.isStageDone("files")
						&& !round.objectives().pickupPositions("samples").isEmpty() && round.script().isTimerRunning("hint_samples"), () -> {
					BlockPos slot = mapCell(round, round.objectives().pickupPositions("samples").getFirst());
					helper.assertTrue(round.map().roomAt(slot.getX(), U, slot.getZ()).map(room -> List.of(ROOM + "operating_1", ROOM + "operating_2", ROOM + "icu",
							ROOM + "preop", ROOM + "sterilization").contains(room)).orElse(false), "the sample case lies in the operating block: " + slot);
					helper.assertValueEqual(Doors.lock(round.level(), object(round, "door_wing_upper")), Optional.of(DoorLock.SEALED), "the wing is still shut");
					helper.assertTrue(way(round, archive, lab).isEmpty(), "no way to the laboratory yet");
					helper.assertTrue(round.objectives().completeTask("samples"), "the sample case is taken");
				})
				.then("the passage into the wing is open",
						() -> Doors.opening(round.level(), object(round, "door_wing_upper")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
							helper.assertTrue(way(round, archive, lab).isPresent(), "through the security room and up the laboratory stairs");
							helper.assertTrue(round.script().isTimerRunning("hint_lab"), "the reminder of the way to the laboratory runs");
							helper.assertTrue(walk(round, lab, cabin).isEmpty(), "the lift is shut");
							helper.assertTrue(way(round, lab, morgue).isEmpty(), "the morgue is far below, shut");
							helper.assertTrue(round.objectives().completeTask("analyzer"), "the samples go into the analyzer");
						})
				.then("the lift is open", () -> Doors.opening(round.level(), object(round, "lift_top_door")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					helper.assertTrue(round.isStageDone("procedure"), "the procedure is done");
					helper.assertTrue(walk(round, lab, cabin).isPresent(), "the cabin is walked into");
					// v0.5.1 (the playtest of v0.5.0): the cabin is out of the enemies' ways, its doorway too.
					helper.assertTrue(way(round, lab, cabin).isEmpty(), "no enemy's way goes into the cabin");
					helper.assertTrue(walk(round, lab, morgue).isEmpty(), "only the lift goes down");
					helper.assertValueEqual(Doors.lock(round.level(), object(round, "door_wing_lower")), Optional.of(DoorLock.SEALED),
							"the service door of the wing opens when the lift is down");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «По пути случается блэкаут»: a breaker without its fuse only clicks; the samples taken, the whole hospital goes dark
	 * with every breaker down; a player who holds the use button on a breaker pushes it up and the floor has light again,
	 * and pulls it down the same way.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void blackoutAndBreakers(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_blackout");
		Round round = start(helper, List.of(player), RoundOptions.instant(15002L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<BlockPos> holding = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round) + " power " + power(round) + " holding " + holding.get())
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, new InteractionTarget.OfBlock(holding.get()));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					stand(player, round, 43, G, 27, EAST);
					noises.set((int) round.noiseCount());
					since.set(round.playTicks());
					holding.set(object(round, "breaker_ground"));
				})
				.then("the breaker clicks for nothing", () -> round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.BREAKER), () -> {
					interactions.release(player);
					holding.set(null);
					helper.assertTrue(!round.power().lit("ground") && powered(round, "breaker_ground"), "without a fuse a breaker changes nothing");
					round.objectives().completeCurrentStage();
				})
				.then("the power is on", () -> round.isStageDone("rounds") && round.power().lit("lab"), () -> round.objectives().completeCurrentStage())
				.then("the procedure", () -> round.isStageDone("files"), () -> {
					helper.assertTrue(round.objectives().completeTask("samples"), "the sample case is taken");
					since.set(round.playTicks());
				})
				.then("the blackout", () -> !round.power().lit("ground") && !round.power().lit("upper") && !round.power().lit("lab"), () -> {
					helper.assertTrue(round.playTicks() - since.get() >= 20 * 24, "on the way: some 25 seconds after the samples, at " + (round.playTicks() - since.get()));

					for (String breaker : List.of("breaker_ground", "breaker_upper", "breaker_lab")) {
						helper.assertTrue(!powered(round, breaker), breaker + " is down");
					}

					helper.assertTrue(!lit(round, "lamp_g_1") && !lit(round, "lamp_u_5") && !lit(round, "lamp_t_1"), "every floor is dark");
					helper.assertTrue(round.power().fused("lab"), "the fuses are in: only the breakers are down");
					// Stage 9: the floors that had light and lost it light their emergency lamps — every fourth lamp, a dim red
					// point source of the light field, so the light the players see is the light they are seen by.
					for (String section : List.of("ground", "upper", "lab")) {
						int lamps = round.objectsNamed(hospital(helper).power().stream().filter(power -> power.id().equals(section)).findFirst()
								.orElseThrow().lamps()).size();
						helper.assertValueEqual(round.atmosphere().emergency(section).size(), (lamps + 3) / 4, "emergency lamps of " + section + " (" + lamps + " lamps)");
					}

					LightField.Source emergency = round.light().sources().stream()
							.filter(source -> round.atmosphere().emergency("ground").contains(source.id())).findFirst()
							.orElseThrow(() -> helper.assertionException("no emergency source in the light field: " + round.light().sources()));
					helper.assertTrue(emergency.kind() == LightField.Kind.POINT && emergency.level() == 5 && emergency.color() == 0xFF2614,
							"a dim red point: " + emergency);
					helper.assertTrue(round.light().at(BlockPos.containing(emergency.pos())) >= 4, "the light under an emergency lamp: "
							+ round.light().at(BlockPos.containing(emergency.pos())));
					helper.assertTrue(round.atmosphere().lights().sources().stream().anyMatch(light -> light.id() == emergency.id() && light.color() == 0xFF2614),
							"the clients are sent the emergency lamps");
					// The laboratory's breaker, by hand.
					stand(player, round, 129, T, 35, EAST);
					holding.set(object(round, "breaker_lab"));
				})
				.then("the laboratory has light", () -> round.power().lit("lab"), () -> {
					interactions.release(player);
					holding.set(null);
					helper.assertTrue(powered(round, "breaker_lab") && lit(round, "lamp_t_1"), "the breaker is up and the lamps lit");
					helper.assertTrue(!round.power().lit("ground") && !round.power().lit("upper"), "the other floors stay dark");
					helper.assertTrue(round.atmosphere().emergency("lab").isEmpty() && !round.atmosphere().emergency("ground").isEmpty(),
							"the power back puts the laboratory's emergency lamps out; the dark floors keep theirs");
				})
				.then("a breath", () -> true, () -> holding.set(object(round, "breaker_lab")))
				.then("pulled down again", () -> !round.power().lit("lab"), () -> {
					interactions.release(player);
					holding.set(null);
					helper.assertTrue(!powered(round, "breaker_lab") && !lit(round, "lamp_t_1"), "a player puts a floor in the dark the same way");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Гасит свет рубильниками»: the host on his patrol sets out for the breaker of the lit floor where the player is,
	 * walks there and pulls it; the floor goes dark, the event names him, the other floors keep their light.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void hostPullsTheBreaker(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_breaker");
		Round round = start(helper, List.of(player), RoundOptions.instant(15003L));
		AtomicReference<EnemyBrain> host = new AtomicReference<>();
		AtomicBoolean setOut = new AtomicBoolean();
		AtomicBoolean pulledByHim = new AtomicBoolean();
		RoundListener listener = new RoundListener() {
			@Override
			public void event(Round from, TrialEvent event) {
				if (from == round && event.kind() == EventKind.POWER_OFF && event.id().equals("upper") && host.get() != null
						&& event.enemy() == host.get().mob().getId()) {
					pulledByHim.set(true);
				}
			}
		};
		TrialManager.addListener(listener);

		new Scenario(helper)
				.diagnostics(() -> round + " power " + power(round) + " host " + (host.get() == null ? "-" : host.get().state() + " " + host.get().walk()))
				.cleanup(() -> TrialManager.removeListener(listener))
				.everyTick(() -> {
					if (host.get() != null && host.get().state() == EnemyState.BREAKER) {
						setOut.set(true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeCurrentStage();
				})
				.then("the power is on", () -> round.power().lit("upper") && round.power().lit("ground"), () -> {
					// The player works in the archive upstairs; the host stands in the closet by the breaker of that floor.
					stand(player, round, 35, U, 20, NORTH);
					Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(100, U, 20)));
					host.set(round.enemies().spawn(SURGEON, List.of(), at, WEST).orElseThrow(() -> helper.assertionException("no host")));
					helper.assertTrue(host.get().lampPos().isPresent(), "he carries his lamp");
				})
				.then("the upper floor is dark", () -> !round.power().lit("upper"), () -> {
					helper.assertTrue(setOut.get(), "he set out for the breaker");
					helper.assertTrue(pulledByHim.get(), "the event names him");
					helper.assertTrue(!powered(round, "breaker_upper") && !lit(round, "lamp_u_1"), "the breaker is down, the lamps dark");
					helper.assertTrue(round.power().lit("ground") && round.power().lit("lab"), "the floors without players keep their light");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Луч лампы просвечивает укрытия под койками и ящики, но не шкафы» (v0.6.1, Issue #20): the rolls are forced so that
	 * a locker hides the player from anyone (99), and Доктор Шелест, his lamp on its door four blocks away for five
	 * seconds, does not make them out — the steel keeps the beam out. His lamp lights the blocks round it, is a cone of
	 * the round's light and goes out with him. The traps of the round are taken away: the test is about the lamp.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void lampLeavesALockerShut(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_lamp");
		Round round = start(helper, List.of(player), RoundOptions.instant(15004L));
		AtomicReference<EnemyBrain> host = new AtomicReference<>();
		AtomicLong lit = new AtomicLong();
		BlockPos locker = new BlockPos(50, G, 4);

		new Scenario(helper)
				.diagnostics(() -> round + " hiding " + SliceGameTests.participant(round, player).concealment().hiding() + " host "
						+ (host.get() == null ? "-" : host.get().state() + " awareness " + host.get().awareness(player.getUUID())))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					clearTraps(round);
					round.enemies().forceRolls(0.99);
					round.senses().getIn(player, HidingKind.LOCKER, round.toWorld(locker), Direction.SOUTH);
					helper.assertValueEqual(SliceGameTests.participant(round, player).concealment().hiding(), HidingKind.LOCKER, "shut in the locker");
					Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(50, G, 8)));
					host.set(round.enemies().spawn(EnemyDefinition.SHELEST, List.of(), at, NORTH).orElseThrow(() -> helper.assertionException("no host")));
				})
				.then("his lamp is lit", () -> !round.light().sources().isEmpty(), () -> {
					helper.assertTrue(round.light().sources().stream().anyMatch(source -> source.kind() == LightField.Kind.CONE), "a cone of light");
					helper.assertTrue(glowNear(round.level(), host.get().mob().getEyePosition()), "the blocks round the lamp head are lit");
					helper.assertTrue(host.get().mob().getMainHandItem().is(dev.polnoch.registry.PolnochItems.SURGICAL_LAMP), "the lamp is in his hands");
					lit.set(round.level().getGameTime());
				})
				.then("five seconds in the beam", () -> round.level().getGameTime() - lit.get() >= 100, () -> {
					helper.assertValueEqual(SliceGameTests.participant(round, player).concealment().hiding(), HidingKind.LOCKER, "still in the locker");
					helper.assertTrue(host.get().target().isEmpty(), "he has nobody: " + host.get().target());
					helper.assertTrue(host.get().awareness(player.getUUID()) < 1.0, "he is not sure of anyone: " + host.get().awareness(player.getUUID()));
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(round.light().sources().isEmpty(), "his light goes with him");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * The other half of the rule: under a bed, the lamp of Доктор Шелест four blocks away makes the player out (the rolls
	 * would hide them from anyone, 99) and he pulls them out. v0.6.5: the beds of the wards hang behind their curtains, and
	 * his lamp sees no more through a curtain than an eye does — so the bed is one of the recovery ward by its west door,
	 * which has none (a bed of ward № 1 until then).
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void lampSeesUnderABed(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_lamp_bed");
		Round round = start(helper, List.of(player), RoundOptions.instant(15014L));
		AtomicReference<EnemyBrain> host = new AtomicReference<>();
		BlockPos bed = new BlockPos(83, U, 7);

		new Scenario(helper)
				.diagnostics(() -> round + " hiding " + SliceGameTests.participant(round, player).concealment().hiding() + " host "
						+ (host.get() == null ? "-" : host.get().state() + " awareness " + host.get().awareness(player.getUUID())))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					clearTraps(round);
					round.enemies().forceRolls(0.99);
					round.senses().getIn(player, HidingKind.UNDER_BED, round.toWorld(bed), Direction.EAST);
					helper.assertValueEqual(SliceGameTests.participant(round, player).concealment().hiding(), HidingKind.UNDER_BED, "under the bed");
					Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(87, U, 7)));
					host.set(round.enemies().spawn(EnemyDefinition.SHELEST, List.of(), at, WEST).orElseThrow(() -> helper.assertionException("no host")));
				})
				.then("pulled out", () -> SliceGameTests.participant(round, player).concealment().hiding() == HidingKind.NONE, () -> {
					helper.assertValueEqual(host.get().target(), Optional.of(player.getUUID()), "he has the player");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * v0.6.4 (stage 24, «часть дверей заперта или заколочена по-разному, поэтому маршрут меняется от раунда к раунду»): a round
	 * of the hospital boards up and locks as many of the map's doors of the seed as its trial says, picked by its seed —
	 * another seed, other doors —; no bell or spring hangs over them, and round each of them goes a way both for the
	 * orderlies (who neither break boards nor open locks while calm) and for the players.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void doorsOfTheSeedChangeTheWay(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_doors");
		TrialDefinition.DoorVariants doors = hospital(helper).doors();
		int boarded = doors.boarded().of(1);
		int locked = doors.locked().of(1);
		helper.assertTrue(boarded > 0 && locked > 0, "the hospital boards up and locks doors of the seed: " + doors);
		Round first = start(helper, List.of(player), RoundOptions.instant(24201L));
		AtomicReference<Round> second = new AtomicReference<>();
		AtomicReference<Set<BlockPos>> shutFirst = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> first + " shut " + first.doors().shut() + (second.get() == null ? "" : " / " + second.get() + " shut " + second.get().doors().shut()))
				.then("the first round", () -> first.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					shutFirst.set(assertDoorsOfTheSeed(helper, first, boarded, locked));
					first.finish(RoundOutcome.ABORTED);
				})
				.then("the first closed", () -> first.state() == RoundState.CLOSED, () -> second.set(start(helper, List.of(player), RoundOptions.instant(24202L))))
				.then("the second round", () -> second.get().state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					Set<BlockPos> shut = assertDoorsOfTheSeed(helper, second.get(), boarded, locked);
					helper.assertTrue(!shut.equals(shutFirst.get()), "another seed, other doors: " + shut + " and " + shutFirst.get());
					second.get().finish(RoundOutcome.ABORTED);
				})
				.then("the second closed", () -> second.get().state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** The doors of the seed a round shut, checked, as cells of the map. */
	private static Set<BlockPos> assertDoorsOfTheSeed(GameTestHelper helper, Round round, int boarded, int locked) {
		ServerLevel level = round.level();
		Map<BlockPos, DoorLock> shut = round.doors().shut();
		helper.assertValueEqual(shut.values().stream().filter(lock -> lock == DoorLock.BOARDED).count(), (long) boarded, "boarded up: " + shut);
		helper.assertValueEqual(shut.values().stream().filter(lock -> lock == DoorLock.LOCKED).count(), (long) locked, "locked: " + shut);
		Set<BlockPos> places = round.map().objects().values().stream().filter(object -> object.id().startsWith(RoundDoors.PLACE_PREFIX))
				.map(object -> round.toWorld(object.pos())).collect(Collectors.toSet());
		helper.assertTrue(places.size() >= 10, "the hospital has ten doors of the seed or more: " + places.size());
		Set<BlockPos> cells = new HashSet<>();

		for (Map.Entry<BlockPos, DoorLock> entry : shut.entrySet()) {
			BlockPos door = entry.getKey();
			helper.assertTrue(places.contains(door), "a door the round shut is a door of the seed of the map: " + mapCell(round, door));
			helper.assertValueEqual(Doors.lock(level, door), Optional.of(entry.getValue()), "the door at " + mapCell(round, door));
			helper.assertTrue(round.traps().overDoor(door).isEmpty(), "no bell or spring over a door the seed shut: " + mapCell(round, door));
			Direction facing = level.getBlockState(door).getValue(BlockStateProperties.HORIZONTAL_FACING);
			BlockPos front = door.relative(facing);
			BlockPos back = door.relative(facing.getOpposite());

			for (Map.Entry<String, EnemyPaths> finder : Map.of("an orderly", round.enemies().paths(false), "a player", round.enemies().walkerPaths()).entrySet()) {
				List<EnemyPaths.Waypoint> way = finder.getValue().find(front, back, 0.0, false)
						.orElseThrow(() -> helper.assertionException(finder.getKey() + " finds no way round the door at " + mapCell(round, door)));
				helper.assertTrue(way.stream().noneMatch(point -> door.equals(point.cell()) || door.equals(point.door()) || door.above().equals(point.door())),
						"the way of " + finder.getKey() + " goes round the door at " + mapCell(round, door) + ", not through it");
			}

			cells.add(mapCell(round, door));
		}

		return cells;
	}

	/** The traps of stage 7 the round set: taken away, for a test about something else. */
	private static void clearTraps(Round round) {
		for (Traps.Trap trap : round.traps().standing()) {
			round.traps().removeAt(trap.pos());
		}
	}

	/**
	 * «Обход палат (проверяет кровати по очереди)»: ordered by the script, he walks from bed to bed of the general ward,
	 * the nearest first, looking under each; whoever lies under one is pulled out, however lucky the rolls.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void wardRoundChecksTheBeds(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_round");
		Round round = start(helper, List.of(player), RoundOptions.instant(15005L));
		AtomicReference<EnemyBrain> host = new AtomicReference<>();
		// Across the ward from the beds he looks under first: his lamp is on them, not on this one, until he turns to it.
		BlockPos bed = new BlockPos(72, G, 8);

		new Scenario(helper)
				.diagnostics(() -> round + " host " + (host.get() == null ? "-" : host.get().state() + " checked " + host.get().checkedSpots() + " " + host.get().walk()))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.enemies().forceRolls(0.99);
					round.senses().getIn(player, HidingKind.UNDER_BED, round.toWorld(bed), Direction.WEST);
					helper.assertValueEqual(SliceGameTests.participant(round, player).concealment().hiding(), HidingKind.UNDER_BED, "under a bed of the ward");
					Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(66, G, 15)));
					host.set(round.enemies().spawn(EnemyDefinition.SHELEST, List.of(), at, WEST).orElseThrow(() -> helper.assertionException("no host")));
					helper.assertTrue(round.enemyRound(EnemyDefinition.SHELEST, "room_ward"), "the round is ordered");
					helper.assertValueEqual(host.get().state(), EnemyState.ROUND, "«обход палат»");
					helper.assertValueEqual(host.get().plan().size(), 8, "the eight beds of the round ward");
					helper.assertValueEqual(host.get().plan().getFirst().spot(), round.toWorld(new BlockPos(64, G, 13)), "the nearest bed first");
				})
				.then("found", () -> host.get() != null && host.get().checkedSpots().contains(round.toWorld(bed)), () -> {
					List<BlockPos> checked = host.get().checkedSpots();
					helper.assertTrue(checked.contains(round.toWorld(bed)), "found under his bed: " + checked);
					helper.assertTrue(checked.size() >= 2 && !checked.getFirst().equals(round.toWorld(bed)), "beds before this one were looked under: " + checked);
					helper.assertValueEqual(host.get().target(), Optional.of(player.getUUID()), "and he has the player");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Каталки можно толкать и ставить поперёк прохода. Стойки капельниц громыхают, если их задеть»: a click pushes a
	 * gurney a block away (rattling), a wall stops it; an enemy shoves one aside; a crouching player edges past an IV
	 * stand, an upright one knocks it over with a clatter heard far off.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void gurneysAndIvStands(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_props");
		Round round = start(helper, List.of(player), RoundOptions.instant(15006L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " knocked " + round.props().knocked() + " pushed " + round.props().pushed())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					ServerLevel level = round.level();
					// A gurney in the gallery of the wards, pushed west from its east side (over the stripe on the floor).
					BlockPos gurney = round.toWorld(new BlockPos(79, G, 20));
					helper.assertTrue(Gurneys.is(level.getBlockState(gurney)), "a gurney stands in the gallery");
					stand(player, round, 80, G, 20, WEST);
					noises.set((int) round.noiseCount());
					interactions.use(player, new InteractionTarget.OfBlock(gurney));
					interactions.release(player);
					helper.assertTrue(level.getBlockState(gurney).isAir() && Gurneys.is(level.getBlockState(gurney.west())), "pushed a block west");
					helper.assertValueEqual(round.props().pushed(), 1, "one push");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.GURNEY), "it rattles");

					// Another one against the north wall of the wing's passage: it does not move.
					BlockPos stuck = round.toWorld(new BlockPos(112, G, 43));
					stand(player, round, 112, G, 44, NORTH);
					interactions.use(player, new InteractionTarget.OfBlock(stuck));
					interactions.release(player);
					helper.assertTrue(Gurneys.is(level.getBlockState(stuck)), "a wall stops it");
					helper.assertValueEqual(round.props().pushed(), 1, "no push");

					// An enemy coming from the north shoves the gurney of the east corridor aside.
					BlockPos east = round.toWorld(new BlockPos(94, G, 23));
					Gurneys.shove(level, east, Vec3.atBottomCenterOf(east.north(2)));
					helper.assertTrue(level.getBlockState(east).isAir() && Gurneys.is(level.getBlockState(east.west())), "shoved to its side");

					// IV stands of ward № 1: crouching past one, walking into another (v0.6.5: by the beds, behind their curtains).
					stand(player, round, 55, G, 5, SOUTH);
					player.setShiftKeyDown(true);
					since.set(round.playTicks());
					noises.set((int) round.noiseCount());
				})
				.then("crouched past", () -> round.playTicks() >= since.get() + 5, () -> {
					helper.assertTrue(IvStandBlock.standing(round.level().getBlockState(round.toWorld(new BlockPos(55, G, 5)))), "it still stands");
					helper.assertValueEqual(round.props().knocked(), 0, "nothing knocked over");
					player.setShiftKeyDown(false);
					stand(player, round, 61, G, 9, SOUTH);
					place(player, Vec3.atBottomCenterOf(round.toWorld(new BlockPos(61, G, 10))), SOUTH);
				})
				.then("knocked over", () -> round.props().knocked() == 1, () -> {
					BlockState state = round.level().getBlockState(round.toWorld(new BlockPos(61, G, 10)));
					helper.assertTrue(state.is(PolnochBlocks.IV_STAND) && state.getValue(IvStandBlock.FALLEN), "it lies on the floor: " + state);
					helper.assertValueEqual(state.getValue(IvStandBlock.FACING), Direction.SOUTH, "fallen the way the player walked");
					double radius = round.balance().noiseRadius().ivStand();
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.CLATTER && noise.radius() == radius),
							"a clatter heard " + radius + " blocks away");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * v0.6.5 (stage 24, «занавеси и простыни, режущие обзор»): a sheet on its line in the laundry stops the eye — no enemy
	 * sees a player behind it, while through a gap in the line they do — but not the feet: a player walks through it, it
	 * parts with a rustle and lets the eye through, and it hangs straight again a moment after they are out of it.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void sheetsCutTheView(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_sheets");
		Round round = start(helper, List.of(player), RoundOptions.instant(15024L));
		AtomicReference<BlockPos> sheet = new AtomicReference<>();
		AtomicReference<Vec3> eye = new AtomicReference<>();
		AtomicInteger out = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " sheet " + (sheet.get() == null ? "-" : round.level().getBlockState(sheet.get())) + " parted "
						+ round.props().curtainsParted() + " player " + player.position())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					clearTraps(round);
					ServerLevel level = round.level();
					sheet.set(round.toWorld(new BlockPos(73, G, 60)));
					BlockState state = level.getBlockState(sheet.get());
					helper.assertTrue(CurtainBlock.is(state) && state.getValue(CurtainBlock.CLOTH) == CurtainBlock.Cloth.SHEET && !state.getValue(CurtainBlock.PARTED),
							"a sheet hangs on its line in the laundry: " + state);
					helper.assertTrue(state.getCollisionShape(level, sheet.get()).isEmpty(), "nothing to bump into");
					// An eye north of the line, the player south of it: the sheet is between them.
					eye.set(Vec3.atBottomCenterOf(round.toWorld(new BlockPos(73, G, 58))).add(0.0, 1.7, 0.0));
					stand(player, round, 73, G, 62, NORTH);
					helper.assertTrue(!Sight.clear(level, eye.get(), player.getEyePosition(), 0.05), "the sheet stops the eye");
					helper.assertTrue(!round.senses().lineOfSight(eye.get(), player, SliceGameTests.participant(round, player).concealment()),
							"no enemy sees them behind it");
					// Through the gap in the line they are seen.
					stand(player, round, 78, G, 62, NORTH);
					Vec3 gap = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(78, G, 58))).add(0.0, 1.7, 0.0);
					helper.assertTrue(round.senses().lineOfSight(gap, player, SliceGameTests.participant(round, player).concealment()), "seen through the gap");
					// Through the sheet.
					place(player, Vec3.atBottomCenterOf(sheet.get()), SOUTH);
				})
				.then("parted", () -> round.props().parted(sheet.get()), () -> {
					ServerLevel level = round.level();
					helper.assertTrue(level.getBlockState(sheet.get()).getValue(CurtainBlock.PARTED) && level.getBlockState(sheet.get().above()).getValue(CurtainBlock.PARTED),
							"both halves are parted");
					helper.assertValueEqual(round.props().curtainsParted(), 1, "parted once");
					stand(player, round, 73, G, 62, NORTH);
					helper.assertTrue(Sight.clear(level, eye.get(), player.getEyePosition(), 0.05), "the eye goes through a parted sheet");
					out.set(round.playTicks());
				})
				.then("hangs again", () -> !round.props().parted(sheet.get()), () -> {
					helper.assertTrue(round.playTicks() - out.get() >= RoundProps.CURTAIN_OPEN_TICKS - 2, "it hung parted a while: " + (round.playTicks() - out.get()));
					helper.assertTrue(!round.level().getBlockState(sheet.get()).getValue(CurtainBlock.PARTED), "straight again");
					helper.assertTrue(!Sight.clear(round.level(), eye.get(), player.getEyePosition(), 0.05), "and it stops the eye again");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * v0.6.1 (Issue #20: «квест с лебёдкой переделать, сделать более продуманным»): the winch of the lift is in its
	 * machine room beside the shaft. The hand wheel lies at one of three places of the laboratory floor; the winch is
	 * locked until the wheel is on its shaft and the brake is let off (loud). The first turn shuts the cabin with its rider
	 * inside; alone the winch goes half as fast as with two; the dials follow the cabin and the machine turns while it
	 * moves; with nobody at the winch for ten seconds the cabin with a rider creeps on by itself; at the bottom the rider
	 * is in the cabin of the morgue, the two who turned are still upstairs, the doors below open and so does the hatch of
	 * the service shaft — their way down.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 4000)
	public void winchInTheMachineRoom(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer rider = TestPlayers.join(server, "hosp_winch_r");
		ServerPlayer first = TestPlayers.join(server, "hosp_winch_a");
		ServerPlayer second = TestPlayers.join(server, "hosp_winch_b");
		Round round = start(helper, List.of(rider, first, second), RoundOptions.instant(15007L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicBoolean firstTurns = new AtomicBoolean();
		AtomicBoolean secondTurns = new AtomicBoolean();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger stopped = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round) + " lift " + round.lifts().phase() + " " + round.lifts().progress() + " rider "
						+ rider.blockPosition())
				.everyTick(() -> {
					BlockPos winch = round.object("winch").map(object -> object.pos()).orElse(null);

					if (winch != null && firstTurns.get()) {
						interactions.use(first, new InteractionTarget.OfBlock(winch));
					}

					if (winch != null && secondTurns.get()) {
						interactions.use(second, new InteractionTarget.OfBlock(winch));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(rider);
					TestPlayers.acceptTeleport(first);
					TestPlayers.acceptTeleport(second);
					round.objectives().completeCurrentStage();
				})
				.then("files", () -> round.isStageDone("rounds"), () -> round.objectives().completeCurrentStage())
				.then("procedure", () -> round.isStageDone("files"), () -> round.objectives().completeCurrentStage())
				.then("the lift is open", () -> Doors.opening(round.level(), object(round, "lift_top_door")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					List<BlockPos> wheel = round.objectives().pickupPositions("handwheel");
					helper.assertValueEqual(wheel.size(), 1, "the hand wheel lies at one place");
					BlockPos at = mapCell(round, wheel.getFirst());
					helper.assertTrue(round.map().roomAt(at.getX(), T, at.getZ()).map(room -> List.of(ROOM + "lab_electrical", ROOM + "lab_staff",
							ROOM + "lab_office").contains(room)).orElse(false), "the hand wheel lies on the laboratory floor: " + at);
					BlockState drive = round.level().getBlockState(object(round, "winch"));
					helper.assertTrue(drive.getBlock() instanceof WinchBlock && !drive.getValue(WinchBlock.HANDLE) && !drive.getValue(WinchBlock.TURNING),
							"the winch stands without its wheel: " + drive);
					helper.assertTrue(!round.level().getBlockState(object(round, "lift_brake")).getValue(LiftBrakeBlock.RELEASED), "the brake is on");
					helper.assertTrue(!round.level().getBlockState(object(round, "shaft_hatch")).getValue(BlockStateProperties.OPEN), "the hatch is shut");
					assertDials(helper, round, LiftDialBlock.STEPS, LiftDialBlock.STEPS);
					helper.assertTrue(walk(round, new BlockPos(112, T, 19), new BlockPos(128, T, 18)).isPresent(), "the machine room is walked into from the laboratory");
					helper.assertTrue(round.objectives().crank("winch").isEmpty(), "the winch cannot be turned yet");
					helper.assertValueEqual(round.onUseBlock(first, wheel.getFirst()), dev.polnoch.objective.UseResult.CONSUME, "the hand wheel is picked up");
					helper.assertTrue(first.getInventory().contains(new net.minecraft.world.item.ItemStack(dev.polnoch.registry.PolnochItems.HANDWHEEL)),
							"the hand wheel is in hand");
					round.onUseBlock(first, object(round, "winch"));
				})
				.then("the wheel is on", () -> round.isTaskDone("mount"), () -> {
					helper.assertTrue(round.level().getBlockState(object(round, "winch")).getValue(WinchBlock.HANDLE), "the hand wheel is on the shaft");
					helper.assertTrue(round.objectives().crank("winch").isEmpty(), "the winch waits for its brake");
					noises.set((int) round.noiseCount());
					round.onUseBlock(second, object(round, "lift_brake"));
				})
				.then("the brake is off", () -> round.isTaskDone("brake"), () -> {
					helper.assertTrue(round.level().getBlockState(object(round, "lift_brake")).getValue(LiftBrakeBlock.RELEASED), "the lever is thrown forward");
					helper.assertTrue(round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.radius() >= 13.9), "the brake is heard: "
							+ round.noisesSince(noises.get()));
					helper.assertTrue(round.objectives().crank("winch").isPresent(), "the winch can be turned");
					stand(rider, round, 123, T, 19, EAST);
					stand(first, round, 128, T, 19, WEST);
					stand(second, round, 127, T, 18, SOUTH);
					firstTurns.set(true);
					since.set(round.playTicks());
				})
				.then("the cabin sets off", () -> round.lifts().phase().orElse(null) == RoundLift.Phase.RIDING, () -> {
					helper.assertValueEqual(Doors.opening(round.level(), object(round, "lift_top_door")), Optional.of(DoorOpening.CLOSED), "the first turn shut the doors");
					helper.assertTrue(round.lifts().sheltered(rider), "the rider is shut in, out of every enemy's reach");
				})
				.then("a quarter, alone", () -> progress(round, "winch") >= 25, () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= 140 && took <= 180, "alone a quarter of the way takes some 7.5 s, took " + took + " ticks");
					helper.assertTrue(round.level().getBlockState(object(round, "winch")).getValue(WinchBlock.TURNING), "the wheel turns");
					assertDials(helper, round, 8, 9);
					secondTurns.set(true);
					mark.set(round.playTicks());
				})
				.then("half, two of them", () -> progress(round, "winch") >= 50, () -> {
					int took = round.playTicks() - mark.get();
					helper.assertTrue(took >= 65 && took <= 95, "two turn it twice as fast, took " + took + " ticks");
					firstTurns.set(false);
					secondTurns.set(false);
					interactions.release(first);
					interactions.release(second);
					mark.set(round.playTicks());
					stopped.set(progress(round, "winch"));
				})
				.then("nobody at the winch", () -> round.playTicks() >= mark.get() + 100, () -> {
					helper.assertValueEqual(progress(round, "winch"), stopped.get(), "the cabin stands while nobody turns");
					helper.assertTrue(!round.level().getBlockState(object(round, "winch")).getValue(WinchBlock.TURNING), "the machine stands");
				})
				.then("it creeps", () -> progress(round, "winch") > stopped.get(), () -> {
					helper.assertTrue(round.playTicks() - mark.get() >= 200, "after ten seconds with nobody at the winch");
					helper.assertTrue(round.level().getBlockState(object(round, "winch")).getValue(WinchBlock.TURNING), "the wheel turns by itself");
					firstTurns.set(true);
					secondTurns.set(true);
				})
				.then("down", () -> round.isTaskDone("winch"), () -> {
					firstTurns.set(false);
					secondTurns.set(false);
					interactions.release(first);
					interactions.release(second);
					helper.assertTrue(round.playersInPlayIn("lift_bottom").contains(rider), "the rider came down with the cabin");
					helper.assertTrue(mapCell(round, first.blockPosition()).getY() == T && mapCell(round, second.blockPosition()).getY() == T,
							"the two who turned are still in the machine room");
					assertDials(helper, round, 0, 0);
				})
				.then("the doors below open", () -> Doors.opening(round.level(), object(round, "lift_bottom_door")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					helper.assertTrue(round.level().getBlockState(object(round, "shaft_hatch")).getValue(BlockStateProperties.OPEN),
							"the hatch of the service shaft is open: the way down for those who turned");
					helper.assertValueEqual(Doors.opening(round.level(), object(round, "door_wing_lower")), Optional.of(DoorOpening.OPEN),
							"the service door of the wing: the long way down");
					helper.assertValueEqual(Doors.opening(round.level(), object(round, "lift_top_door")), Optional.of(DoorOpening.CLOSED), "the top door stays shut");
					helper.assertTrue(!round.level().getBlockState(object(round, "winch")).getValue(WinchBlock.TURNING), "the machine stands");
					helper.assertTrue(round.isTaskDone("winch") && !round.isTaskDone("escape"), "only the way out is left");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, rider);
					TestPlayers.leave(server, first);
					TestPlayers.leave(server, second);
				})
				.start();
	}

	/** v0.6.1: every dial of the lift shows its needle between {@code low} and {@code high} (quarters of a floor). */
	private static void assertDials(GameTestHelper helper, Round round, int low, int high) {
		for (String dial : List.of("lift_dial_machine", "lift_dial_top", "lift_dial_top_cabin", "lift_dial_bottom", "lift_dial_bottom_cabin")) {
			BlockState state = round.level().getBlockState(object(round, dial));
			helper.assertTrue(state.getBlock() instanceof LiftDialBlock && state.getValue(LiftDialBlock.POS) >= low && state.getValue(LiftDialBlock.POS) <= high,
					dial + " shows " + low + ".." + high + ": " + state);
		}
	}

	/**
	 * The host in the scenario: the announcement brings him to the wards, the player going upstairs sends him up, the
	 * blackout to the laboratory; the lift down — «погоня в морге»: he is there before them and runs at the player.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 6000)
	public void hostFollowsTheScenario(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "hosp_host");
		Round round = start(helper, List.of(player), RoundOptions.instant(15008L).withEnemies(true));
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round) + " host " + host(round).map(brain -> brain.state() + " route " + brain.route().size()
						+ " at " + mapCell(round, brain.mob().blockPosition())).orElse("-"))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertValueEqual(round.enemies().brains().size(), 3, "two orderlies and one for the player");
					helper.assertTrue(host(round).isEmpty(), "Доктор Шелест is not here yet");
					// The player waits behind the sealed doors of the old main entrance: nobody sees or hears them there.
					stand(player, round, 2, G, 33, EAST);
					round.objectives().completeCurrentStage();
					since.set(round.playTicks());
				})
				.then("the announcement brings him", () -> host(round).isPresent(), () -> {
					EnemyBrain host = host(round).orElseThrow();
					int after = round.playTicks() - since.get();
					helper.assertTrue(after >= 20 * 15 && after <= 20 * 20, "after the announcement, " + after + " ticks after the power");
					List<BlockPos> wards = round.map().route("shelest_wards").orElseThrow().stream().map(round::toWorld).toList();
					helper.assertValueEqual(host.route(), wards, "he walks the wards");
					helper.assertTrue(host.mob().position().distanceTo(Vec3.atBottomCenterOf(wards.getFirst())) < 1.5, "from the first point of their route");
					helper.assertValueEqual(host.mob().getType(), dev.polnoch.registry.PolnochEntities.SHELEST, "his own body");
					// Up stairwell B: he follows.
					Doors.setLock(round.level(), object(round, "door_stairs"), DoorLock.NONE);
					stand(player, round, 97, U, 33, NORTH);
				})
				.then("he goes upstairs", () -> host(round).map(brain -> brain.route().equals(route(round, "shelest_upper"))).orElse(false), () -> {
					stand(player, round, 2, G, 33, EAST);
					round.objectives().completeCurrentStage();
				})
				.then("the samples", () -> round.isStageDone("files"), () -> {
					helper.assertTrue(round.objectives().completeTask("samples"), "the sample case is taken");
				})
				.then("the blackout sends him to the laboratory", () -> host(round).map(brain -> brain.route().equals(route(round, "shelest_lab"))).orElse(false), () -> {
					helper.assertTrue(!round.power().lit("lab"), "in the dark");
					helper.assertTrue(round.objectives().completeTask("analyzer"), "the samples are in the analyzer");
				})
				.then("the lift", () -> Doors.opening(round.level(), object(round, "lift_top_door")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					stand(player, round, 123, T, 19, EAST);
					helper.assertTrue(round.objectives().completeTask("winch"), "the winch is turned");
					since.set(round.playTicks());
				})
				.then("the chase in the morgue", () -> host(round).map(brain -> brain.state() == EnemyState.CHASE).orElse(false), () -> {
					EnemyBrain host = host(round).orElseThrow();
					helper.assertTrue(round.playersInPlayIn("lift_bottom").size() == 1 || mapCell(round, player.blockPosition()).getY() == B,
							"the player is down in the morgue: " + mapCell(round, player.blockPosition()));
					helper.assertValueEqual(host.target(), Optional.of(player.getUUID()), "he runs at the player");
					helper.assertTrue(mapCell(round, host.mob().blockPosition()).getY() == B, "he is in the morgue: " + mapCell(round, host.mob().blockPosition()));
					helper.assertTrue(round.playTicks() - since.get() >= 20 * 7, "after the lift went down");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- The long runs ---------------------------------------------------------------------------------------

	/** «Боты проходят раунд»: one bot plays the whole hospital — every stage, the winch alone — from the hall to the tunnel. */
	@GameTest(environment = BOTS, maxTicks = 24000)
	public void botRunSolo(GameTestHelper helper) {
		run(helper, 1, 15101L);
	}

	/** Two bots, another layout. */
	@GameTest(environment = BOTS, maxTicks = 24000)
	public void botRunPair(GameTestHelper helper) {
		run(helper, 2, 15102L);
	}

	/** Four bots, a third layout. */
	@GameTest(environment = BOTS, maxTicks = 24000)
	public void botRunFour(GameTestHelper helper) {
		run(helper, 4, 15104L);
	}

	/**
	 * Every route of the hospital is walked to its last point by whoever walks it: the orderlies of the trial, and Доктор
	 * Шелест his four (wards, upper floor, laboratory, morgue) with his lamp — through the doors and up and down the stairs.
	 */
	@GameTest(environment = BOTS, maxTicks = 20000)
	public void everyoneWalksTheirRoutes(GameTestHelper helper) {
		TrialDefinition hospital = hospital(helper);
		List<TrialDefinition.EnemySpawn> walkers = new ArrayList<>(hospital.enemies());

		for (String route : List.of("shelest_wards", "shelest_upper", "shelest_lab", "shelest_morgue")) {
			walkers.add(new TrialDefinition.EnemySpawn(EnemyDefinition.SHELEST, route));
		}

		BotGameTests.walkRounds(helper, walkers, HOSPITAL, "hosp_watcher", 15110L, new BlockPos(2, G, 33));
	}

	/**
	 * «Бюджет тика» on the hospital: four players, Доктор Шелест with his lamp and nine orderlies for {@value #BUDGET_TICKS}
	 * ticks, loud noises, the lamps going off and on; a tick keeps the budget of the large map.
	 */
	@GameTest(environment = BOTS, maxTicks = 4000)
	public void tickBudgetFourPlayersTenEnemies(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = new ArrayList<>();

		for (int i = 0; i < 4; i++) {
			players.add(TestPlayers.join(server, "hbudget_" + i));
		}

		Round round = start(helper, players, RoundOptions.instant(2215L));
		List<EnemyBrain> brains = new ArrayList<>();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " " + round.budget().report())
				.everyTick(() -> {
					if (brains.isEmpty() || round.state() != RoundState.PLAYING) {
						return;
					}

					direction.set(-direction.get());
					int tick = round.playTicks() - since.get();

					if (tick % 200 == 100) {
						round.power().set("*", false);
					} else if (tick % 200 == 0) {
						round.power().set("*", true);
					}

					for (ServerPlayer player : players) {
						player.setOnGround(true);
						player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());

						if (round.playTicks() % 10 == 0) {
							round.noise(player.position(), NoiseKind.RUN, 14.0, Optional.of(player.getUUID()));
						}

						if (round.playTicks() % 20 == 0 && round.role(player.getUUID()).orElse(PlayerRole.INTACT) != PlayerRole.INTACT
								&& !round.enemies().grabbed(player.getUUID())) {
							round.setRoleFromCommand(player, PlayerRole.INTACT);
						}
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					round.objectives().completeCurrentStage();
					List<String> names = new ArrayList<>(new TreeMap<>(round.map().routes()).keySet());
					names.removeIf(name -> name.startsWith("shelest_"));
					List<BlockPos> wards = route(round, "shelest_wards");
					brains.add(round.enemies().spawn(EnemyDefinition.SHELEST, wards, Vec3.atBottomCenterOf(wards.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no host")));

					for (int i = 0; i < 9; i++) {
						List<BlockPos> points = route(round, names.get(i % names.size()));
						brains.add(round.enemies().spawn(EnemyDefinition.ORDERLY, points, Vec3.atBottomCenterOf(points.getFirst()), 0.0F)
								.orElseThrow(() -> helper.assertionException("no orderly")));
					}

					for (int i = 0; i < players.size(); i++) {
						ServerPlayer player = players.get(i);
						TestPlayers.acceptTeleport(player);
						BlockPos spot = round.map().route(names.get(i)).orElseThrow().get(1);
						SliceGameTests.stand(player, round, spot.getX(), spot.getY(), spot.getZ());
					}

					since.set(round.playTicks());
				})
				.then("measured", () -> round.playTicks() >= since.get() + BUDGET_TICKS, () -> {
					TickBudget budget = round.budget();
					String report = budget.report();
					Polnoch.LOGGER.info("Tick budget with {} players and {} enemies on {}: {}", players.size(), brains.size(), HOSPITAL, report);
					helper.assertValueEqual(round.enemies().brains().size(), 10, "ten enemies all the time");
					helper.assertTrue(budget.total(TickBudget.Work.SIGHT_RAYS) > 0 && budget.total(TickBudget.Work.PATH_CELLS) > 0, "they looked and walked; " + report);
					helper.assertTrue(budget.total(TickBudget.Work.LIGHT_RAYS) > 0, "the lamp of the host lit; " + report);
					helper.assertTrue(budget.average(TickBudget.Work.PATH_CELLS) <= 8_000, "path cells on average; " + report);
					helper.assertTrue(budget.averageMillis() <= 15.0, "a tick takes at most 15 ms on average; " + report);
					helper.assertTrue(budget.percentileMillis(0.95) <= 15.0, "95 % of ticks take at most 15 ms; " + report);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> players.forEach(player -> TestPlayers.leave(server, player)))
				.start();
	}

	/** One round of the hospital played to its end by {@code count} bots. */
	static void run(GameTestHelper helper, int count, long seed) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = IntStream.range(0, count).mapToObj(i -> TestPlayers.join(server, "hbot" + seed + "_" + i)).toList();
		Round round = start(helper, players, RoundOptions.instant(seed));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		List<Bot> bots = new ArrayList<>();

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " tasks " + tasks(round) + " bots: "
						+ bots.stream().map(Bot::describe).collect(Collectors.joining("; ")))
				.everyTick(() -> {
					for (Bot bot : bots) {
						bot.tick();

						if (bot.failure() != null) {
							throw helper.assertionException("a bot gave up: " + bot.describe());
						}
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertValueEqual(round.traps().hung(), COURSE.tripwires().applyAsInt(count), "tripwires and traps for " + count);
					// v0.6.4 (stage 24, «боты в обход ловушек»): every trap of the round stands — the Bible's and the hospital's
					// own; the bots walk round them, go low by them, take the bells and springs off the doors.
					helper.assertTrue(round.traps().standing().size() >= 10, "traps stand for the bots: " + round.traps().standing());

					for (ServerPlayer player : players) {
						bots.add(new Bot(player, round, interactions));
					}

					plan(round, bots, COURSE);
				})
				.then("every floor is lit", () -> round.isStageDone("rounds"), () -> {
					helper.assertTrue(round.power().lit("ground") && round.power().lit("upper") && round.power().lit("lab"), "three fuses, three floors");
					helper.assertValueEqual(round.place(SliceGameTests.participant(round, players.getFirst())), ROOM + "switchboard",
							"whoever put in the last fuse stands in the switchboard room");
				})
				.then("the office is open", () -> round.isTaskDone("office_code"), () -> helper.assertTrue(round.isTaskDone("keycard"), "the way up was opened with the key card"))
				.then("the samples are in", () -> round.isTaskDone("analyzer"), () ->
						helper.assertValueEqual(round.place(SliceGameTests.participant(round, players.getFirst())), ROOM + "lab", "the analyzer is in the laboratory"))
				.then("the cabin is down", () -> round.isTaskDone("winch"), () ->
						helper.assertValueEqual(round.playersInPlayIn("lift_bottom").size(), Math.max(0, count - 2),
								"the cabin came down with the riders; the two who turned the winch stayed above"))
				.then("everyone is out", () -> round.outcome() != RoundOutcome.NONE, () ->
						helper.assertValueEqual(round.outcome(), RoundOutcome.SUCCESS, "the round is won"))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TrialResults results = round.results().orElseThrow(() -> helper.assertionException("no results"));
					helper.assertValueEqual(results.stagesDone(), 4, "stages done");
					helper.assertValueEqual(results.tasksDone(), 15, "tasks done");
					helper.assertTrue(results.players().stream().allMatch(player -> player.role() == PlayerRole.ESCAPED), "everyone escaped: " + results.players());
					// A careful player sets nothing off — but a bell or a spring hung over a door on its far side, where it cannot
					// be seen, when the door had no way round.
					Set<BlockPos> blind = bots.stream().flatMap(bot -> bot.blind().stream()).collect(Collectors.toSet());
					helper.assertValueEqual(round.traps().triggered(), blind.size(), "a careful player sets no trap off (but "
							+ blind.size() + " behind doors, unseen: " + blind + ")");
					helper.assertTrue(bots.stream().mapToInt(Bot::waysThroughTraps).sum() == 0, "a way round every trap");
					helper.assertValueEqual(results.detections(), 0, "nobody to be seen by");
					helper.assertTrue(results.rating() == Rating.S || results.rating() == Rating.A, "a clean run is rated S or A: " + results.rating()
							+ " in " + results.time());
					double walked = bots.stream().mapToDouble(Bot::walked).sum();
					int doors = bots.stream().mapToInt(Bot::doorsOpened).sum();
					int crouched = bots.stream().mapToInt(Bot::crouchedTicks).sum();
					Polnoch.LOGGER.info("Bot run of {}: seed {}, {} bot(s): {} in {} (rating {}), {} blocks walked, {} doors opened, {} ticks crouched over "
							+ "tripwires, {} IV stands knocked over", HOSPITAL, seed, count, results.outcome().id(), results.time(), results.rating(), Math.round(walked),
							doors, crouched, round.props().knocked());
					Polnoch.LOGGER.info("Bot run of {}: seed {}: {} traps stood, {} bells and springs taken down, {} ticks low by traps, {} set off unseen "
							+ "behind doors", HOSPITAL, seed, round.traps().hung(), bots.stream().mapToInt(Bot::takenDown).sum(),
							bots.stream().mapToInt(Bot::lowByTraps).sum(), blind.size());
					players.forEach(player -> TestPlayers.leave(server, player));
				})
				.start();
	}

	/**
	 * Who does what in the hospital. The fuses are shared out, each bot puts its own into the next box. The last bot
	 * keeps the key card and opens stairwell B; the first one takes the records, enters the code, takes the third record,
	 * carries the samples to the analyzer. The lift (v0.6.1): the first one puts the hand wheel on the winch, the last one
	 * lets its brake off, and the two turn it (alone when it is alone) while the others ride the cabin down; the two climb
	 * down the shaft after it; everyone walks out through the freight tunnel.
	 */
	static void plan(Round round, List<Bot> bots, BotGameTests.Course course) {
		ServerLevel level = round.level();
		int count = bots.size();
		Bot leader = bots.getFirst();
		Bot keeper = bots.getLast();
		BooleanSupplier always = () -> true;
		List<BlockPos> fuses = round.objectives().pickupPositions("fuses");
		BlockPos stairs = object(round, "door_stairs");
		BooleanSupplier stairsOpen = () -> Doors.lock(level, stairs).orElse(DoorLock.NONE) == DoorLock.NONE;

		for (int i = 0; i < fuses.size(); i++) {
			BlockPos fuse = fuses.get(i);
			String box = "fuse_box_" + (i + 1);
			Bot bot = bots.get(i % count);
			bot.use("fuse " + (i + 1), () -> fuse, always, () -> round.objectAt(fuse).isEmpty());
			bot.use(box, () -> object(round, box), always, () -> round.isTaskDone(box));
		}

		keeper.use("key card", () -> round.objectives().pickupPositions("keycard").getFirst(),
				() -> round.isStageDone("rounds") && !round.objectives().pickupPositions("keycard").isEmpty(), () -> round.isTaskDone("keycard"));
		keeper.use("card reader", () -> stairs, always, stairsOpen);

		// Stage 24: the upper floor is reached by stairwell B only (the arch from the gallery of the hall is walled up), so
		// the records and the buttons of the lock wait for the card reader; a record is done when the task has counted it
		// (before its stage nothing lies at the slots, and an empty list is not a record taken).
		for (int k = 0; k < 2; k++) {
			int taken = k;
			leader.use("record " + (k + 1), () -> round.objectives().pickupPositions("records").getFirst(),
					() -> stairsOpen.getAsBoolean() && round.isTaskDone("keycard") && !round.objectives().pickupPositions("records").isEmpty(),
					() -> round.isTaskDone("records") || progress(round, "records") > taken);
		}

		for (int i = 0; i < 4; i++) {
			int index = i;
			leader.use("button " + (i + 1), () -> object(round, round.objectives().puzzleCode("office_code").get(index)),
					() -> stairsOpen.getAsBoolean() && round.objectives().puzzleCode("office_code").size() == 4,
					() -> round.isTaskDone("office_code") || progress(round, "office_code") > index);
		}

		leader.use("office record", () -> round.objectives().pickupPositions("office_record").getFirst(),
				() -> round.isTaskDone("office_code") && !round.objectives().pickupPositions("office_record").isEmpty(), () -> round.isTaskDone("office_record"));
		leader.use("samples", () -> round.objectives().pickupPositions("samples").getFirst(),
				() -> round.isStageDone("files") && !round.objectives().pickupPositions("samples").isEmpty(), () -> round.isTaskDone("samples"));
		leader.use("analyzer", () -> object(round, "analyzer"), always, () -> round.isTaskDone("analyzer"));

		// v0.6.1, the lift: the first one fetches the hand wheel and puts it on the winch in the machine room, the last one
		// lets the brake off; those two turn the winch (alone when it is alone) once the others are in the cabin, and the
		// cabin goes down with the others; whoever turned climbs down the shaft when its hatch opens. Out through the
		// freight tunnel.
		BlockPos topDoor = object(round, "lift_top_door");
		BooleanSupplier liftOpen = () -> Doors.opening(level, topDoor).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN;
		BooleanSupplier discharge = () -> round.isStageDone("procedure");
		BooleanSupplier turned = () -> round.isTaskDone("winch");
		List<Bot> crankers = count == 1 ? List.of(leader) : List.of(leader, keeper);
		List<Bot> riders = bots.stream().filter(bot -> !crankers.contains(bot)).toList();
		BooleanSupplier ridersIn = () -> riders.stream().allMatch(bot -> round.playersInPlayIn("lift_top").contains(bot.player()));
		BooleanSupplier hatchOpen = () -> level.getBlockState(object(round, "shaft_hatch")).getValue(BlockStateProperties.OPEN);
		List<BlockPos> cells = List.of(new BlockPos(123, T, 19), new BlockPos(122, T, 18), new BlockPos(124, T, 20), new BlockPos(122, T, 20));

		leader.use("hand wheel", () -> round.objectives().pickupPositions("handwheel").getFirst(),
				() -> discharge.getAsBoolean() && !round.objectives().pickupPositions("handwheel").isEmpty(), () -> round.isTaskDone("handwheel"));
		leader.use("hand wheel on the shaft", () -> object(round, "winch"), always, () -> round.isTaskDone("mount"));
		keeper.use("brake", () -> object(round, "lift_brake"), discharge, () -> round.isTaskDone("brake"));

		for (int i = 0; i < riders.size(); i++) {
			Bot bot = riders.get(i);
			BlockPos cell = round.toWorld(cells.get(i));
			bot.go("cabin", () -> cell, () -> liftOpen.getAsBoolean() && discharge.getAsBoolean(), turned);
		}

		for (Bot bot : crankers) {
			bot.use("winch", () -> object(round, "winch"), () -> round.isTaskDone("mount") && round.isTaskDone("brake") && ridersIn.getAsBoolean(), turned);
			bot.climb("down the shaft", () -> round.toWorld(new BlockPos(129, T, 21)), () -> round.toWorld(new BlockPos(130, B, 21)), hatchOpen);
		}

		BlockPos bottomDoor = object(round, "lift_bottom_door");

		for (int i = 0; i < count; i++) {
			Bot bot = bots.get(i);
			BlockPos cell = round.toWorld(course.exit().apply(i));
			bot.go("exit", () -> cell, () -> Doors.opening(level, bottomDoor).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN,
					() -> round.role(bot.player().getUUID()).map(role -> !role.inPlay()).orElse(true));
		}
	}

	/**
	 * Stage 9, «свой туман и цвет неба в каждой зоне»: the hospital's own look — its fog, sky, the cold light of its
	 * lamps, the depth of its darkness, its grade, faulty lamps and emergency lights — what its clients are sent, the
	 * default of a trial without its own, and the checks of the field.
	 */
	@GameTest(environment = ENVIRONMENT)
	public void atmosphereOfTheZone(GameTestHelper helper) {
		TrialDefinition hospital = hospital(helper);
		Atmosphere atmosphere = hospital.atmosphere();
		helper.assertTrue(atmosphere.fogColor() == 0x090D10 && atmosphere.fogStart() == 6.0 && atmosphere.fogEnd() == 34.0,
				"the fog of the hospital: " + atmosphere);
		helper.assertTrue(atmosphere.skyColor().equals(Optional.of(0x020304)) && atmosphere.lightTint().equals(Optional.of(0xCFE2FF))
				&& atmosphere.ambient().equals(Optional.of(0x0E1418)), "the sky, the cold lamps and the dark (v0.5.1: lighter): " + atmosphere);
		helper.assertTrue(atmosphere.darkness() == 0.6 && atmosphere.tint() == 0xCBDED7 && atmosphere.saturation() == 0.72 && atmosphere.flicker() == 0.08,
				"the darkness, the grade, the faulty lamps: " + atmosphere);
		helper.assertValueEqual(atmosphere.emergency(), new Atmosphere.Emergency(4, 5, 6.0, 0xFF2614), "every fourth lamp a dim red emergency light");
		// v0.5.1 (the playtest of v0.5.0: the morgue was all but black): what the eyes still make out in the dark.
		helper.assertValueEqual(atmosphere.sight(), new Atmosphere.Sight(0.5, 0.65, 0.4), "silhouettes, glints and edges in the dark");
		// v0.6.1 (stage 24, «у отделения свой оттенок»): the lamps of each department in a colour of their own.
		helper.assertValueEqual(atmosphere.departmentLight(), java.util.Map.of("a", 0xD9ECD6, "b", 0xFFDCAE, "c", 0xCFE2FF, "d", 0xE9EFF2, "e", 0xC4EEE0),
				"greenish tubes in admission, warm bulbs over the wards, the cold of surgery, the white of the laboratory, the morgue's sickly green");
		helper.assertTrue(atmosphere.lightTintIn(Optional.of("b")) == 0xFFDCAE && atmosphere.lightTintIn(Optional.empty()) == 0xCFE2FF
				&& atmosphere.lightTintIn(Optional.of("exit")) == 0xCFE2FF, "a department's colour, the zone's out of every department");
		// v0.6.1: and its own sounds of the building — the wind at the doors of admission, the buzz of the laboratory.
		helper.assertValueEqual(atmosphere.departmentSounds().keySet(), Set.of("a", "b", "c", "d", "e"), "every department sounds its own way");
		helper.assertValueEqual(atmosphere.soundsIn(Optional.of("a")).get("wind"), 5, "the wind at the doors of admission");
		helper.assertValueEqual(atmosphere.soundsIn(Optional.of("d")).get("buzz"), 6, "the buzz of the laboratory's switch room");
		helper.assertTrue(atmosphere.soundsIn(Optional.of("e")).containsKey("drip") && !atmosphere.soundsIn(Optional.of("e")).containsKey("phone"),
				"no telephone rings in the morgue");
		helper.assertValueEqual(atmosphere.soundsIn(Optional.empty()), java.util.Map.of(), "out of every department, all of them");
		MapTemplate map = hospital.mapTemplate();
		helper.assertValueEqual(map.departmentAt(68, G, 10), Optional.of("b"), "the general ward is of the wards");
		helper.assertValueEqual(map.departmentAt(15, G, 30), Optional.of("a"), "the reception hall is of admission");
		helper.assertValueEqual(map.departmentAt(110, B, 20), Optional.of("e"), "the cold room is of the morgue");
		helper.assertValueEqual(map.departmentAt(128, T, 18), Optional.of("d"), "the machine room is of the laboratory");
		helper.assertValueEqual(map.departmentAt(0, 0, 0), Optional.empty(), "a wall is of no department");

		AtmospherePayload payload = AtmospherePayload.of(atmosphere);
		helper.assertTrue(payload.fogColor() == 0x090D10 && payload.fogEnd() == 34.0F && payload.skyColor() == 0x020304 && payload.lightTint() == 0xCFE2FF
				&& payload.ambient() == 0x0E1418 && Math.abs(payload.darkness() - 0.6F) < 1.0e-6F && Math.abs(payload.flicker() - 0.08F) < 1.0e-6F
				&& Math.abs(payload.floor() - 0.5F) < 1.0e-6F && Math.abs(payload.glints() - 0.65F) < 1.0e-6F && Math.abs(payload.edges() - 0.4F) < 1.0e-6F,
				"what the clients are sent: " + payload);

		TrialDefinition polygon = ContentManager.TRIAL.get(PolygonZero.ID).orElseThrow(() -> helper.assertionException("no Полигон-0"));
		helper.assertValueEqual(polygon.atmosphere(), Atmosphere.DEFAULT, "a trial without an atmosphere of its own gets the default");
		AtmospherePayload plain = AtmospherePayload.of(Atmosphere.DEFAULT);
		helper.assertTrue(plain.lightTint() == -1 && plain.ambient() == -1 && plain.skyColor() == -1 && !Atmosphere.DEFAULT.emergency().on(),
				"the default keeps the game's lamps, dark and sky and has no emergency lights");

		// Mistakes in the field name it (v0.6.1: a sound of the building that is not there too).
		JsonObject unknown = TrialDefinition.CODEC.encodeStart(JsonOps.INSTANCE, hospital).getOrThrow().getAsJsonObject();
		unknown.getAsJsonObject("atmosphere").getAsJsonObject("department_sounds").getAsJsonObject("e").addProperty("organ", 3);
		helper.assertTrue(ContentManager.TRIAL.decode(unknown).problems().stream().anyMatch(problem -> problem.contains("department_sounds.e.organ")),
				"an unknown sound of a department is named: " + ContentManager.TRIAL.decode(unknown).problems());

		JsonObject json = TrialDefinition.CODEC.encodeStart(JsonOps.INSTANCE, hospital).getOrThrow().getAsJsonObject();
		helper.assertTrue(ContentManager.TRIAL.decode(json).problems().isEmpty(), "the hospital re-encoded is valid: " + ContentManager.TRIAL.decode(json).problems());
		JsonObject wrong = json.deepCopy();
		JsonObject air = wrong.getAsJsonObject("atmosphere");
		air.addProperty("fog_start", 40.0);
		air.addProperty("fog_end", 10.0);
		air.addProperty("darkness", 2.0);
		air.getAsJsonObject("emergency").addProperty("level", 0);
		String problems = String.join(" | ", ContentManager.TRIAL.decode(wrong).problems());
		helper.assertTrue(problems.contains("atmosphere.fog_end") && problems.contains("atmosphere.darkness") && problems.contains("atmosphere.emergency.level"),
				"the problems name the fields: " + problems);
		JsonObject typo = json.deepCopy();
		typo.getAsJsonObject("atmosphere").addProperty("fog_color", "#zzzzzz");
		String colour = String.join(" | ", ContentManager.TRIAL.decode(typo).problems());
		helper.assertTrue(colour.contains("#rrggbb"), "a colour that is not one says so: " + colour);
		helper.succeed();
	}

	/**
	 * v0.6.1, Issue #20 («все таблички и прочее должно иметь смысл геймплейный либо лорный, но не просто быть филлером»):
	 * what hangs on the walls reads. A plan of evacuation, clicked on any of its four blocks, tells its reader alone where
	 * they are and where to go; a poster gives its whole text (the instruction of the lift is the way the winch works); the
	 * mechanic's note in the machine room says where the hand wheel is; a plate that names a room says all it has on its
	 * face and is nothing to click. Whoever did not read hears none of it.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 400)
	public void wallsSaySomething(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer reader = TestPlayers.join(server, "hosp_reader");
		ServerPlayer other = TestPlayers.join(server, "hosp_other");
		Round round = start(helper, List.of(reader, other), RoundOptions.instant(15008L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		Map<UUID, List<String>> told = new HashMap<>();
		RoundListener listener = new RoundListener() {
			@Override
			public void message(Round from, ServerPlayer player, Component message) {
				if (from == round && message.getContents() instanceof TranslatableContents contents) {
					told.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(contents.getKey());
				}
			}
		};
		TrialManager.addListener(listener);
		String plan = "trial.polnoch.white_hospital.evac.d";

		new Scenario(helper)
				.diagnostics(() -> round + " told " + told)
				.cleanup(() -> TrialManager.removeListener(listener))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(reader);
					TestPlayers.acceptTeleport(other);
					ServerLevel level = round.level();

					// Every plan of evacuation is a poster of its kind, and an object of the round.
					for (String id : List.of("evac_a", "evac_b", "evac_c", "evac_archive", "evac_d", "evac_e")) {
						BlockState state = level.getBlockState(object(round, id));
						helper.assertTrue(state.getBlock() instanceof PosterBlock && state.getValue(PosterBlock.KIND) == PosterKind.EVACUATION,
								id + " is a plan of evacuation: " + state);
					}

					// v0.6.1: the lamps are of the colour of the department one stands in.
					stand(reader, round, 68, G, 10, NORTH);
					helper.assertValueEqual(round.atmosphere().payload(reader).lightTint(), 0xFFDCAE, "warm bulbs in a ward");
					stand(reader, round, 110, B, 20, NORTH);
					helper.assertValueEqual(round.atmosphere().payload(reader).lightTint(), 0xC4EEE0, "the green of the morgue");
					helper.assertValueEqual(round.atmosphere().payload(reader).sounds().get("drip"), 5, "and its drips");

					// The plan of the laboratory corridor, read on its upper block (not the one the object is).
					stand(reader, round, 119, T, 20, EAST);
					helper.assertValueEqual(round.atmosphere().payload(reader).lightTint(), 0xE9EFF2, "the white of the laboratory");
					stand(other, round, 128, T, 19, EAST);
					BlockPos upper = object(round, "evac_d").above();
					helper.assertTrue(level.getBlockState(upper).getBlock() instanceof PosterBlock, "the plan is two blocks high");
					interactions.use(reader, new InteractionTarget.OfBlock(upper));
					interactions.release(reader);
				})
				.then("the plan is read", () -> told.getOrDefault(reader.getUUID(), List.of()).contains(plan), () -> {
					helper.assertTrue(!told.getOrDefault(other.getUUID(), List.of()).contains(plan), "only its reader is told: " + told);
					ServerLevel level = round.level();
					// In the machine room: the instruction of the lift, the mechanic's note; outside its door, its plate.
					BlockPos poster = find(helper, round, new BlockPos(125, T, 14), new BlockPos(131, T + 3, 22),
							state -> state.getBlock() instanceof PosterBlock && state.getValue(PosterBlock.KIND) == PosterKind.LIFT_MANUAL);
					BlockPos note = find(helper, round, new BlockPos(125, T, 14), new BlockPos(131, T + 3, 22),
							state -> state.getBlock() instanceof SignBlock && state.getValue(SignBlock.TEXT) == SignText.NOTE_LIFT);
					BlockPos plate = find(helper, round, new BlockPos(122, T, 8), new BlockPos(132, T + 4, 16),
							state -> state.getBlock() instanceof SignBlock && state.getValue(SignBlock.TEXT) == SignText.MACHINE_ROOM);

					Optional<Interaction> reading = interactions.find(reader, new InteractionTarget.OfBlock(poster));
					helper.assertTrue(reading.isPresent() && reading.get().hint().getContents() instanceof TranslatableContents hint
							&& hint.getKey().equals("hud.polnoch.hint.read_wall"), "the instruction reads: " + reading.map(Interaction::hint));
					interactions.use(reader, new InteractionTarget.OfBlock(poster));
					interactions.release(reader);
					interactions.use(reader, new InteractionTarget.OfBlock(note));
					interactions.release(reader);
					List<String> read = told.getOrDefault(reader.getUUID(), List.of());
					helper.assertTrue(read.contains("hud.polnoch.read.poster.lift_manual"), "the instruction of the lift: " + read);
					helper.assertTrue(read.contains("hud.polnoch.read.sign.note_lift"), "the mechanic's note: " + read);
					helper.assertTrue(interactions.find(reader, new InteractionTarget.OfBlock(plate)).isEmpty(), "a room's plate is nothing to click");
					helper.assertTrue(level.getBlockState(plate).getBlock() instanceof SignBlock, "the plate hangs there");
					helper.assertValueEqual(told.getOrDefault(other.getUUID(), List.of()), List.of(), "the other one was told nothing");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, reader);
					TestPlayers.leave(server, other);
				})
				.start();
	}

	/** The first block of a box of the map (corners inclusive) that is what the test looks for. */
	private static BlockPos find(GameTestHelper helper, Round round, BlockPos from, BlockPos to, Predicate<BlockState> what) {
		for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
			BlockPos world = round.toWorld(cell);

			if (what.test(round.level().getBlockState(world))) {
				return world.immutable();
			}
		}

		throw helper.assertionException("nothing of the kind between " + from + " and " + to);
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	static TrialDefinition hospital(GameTestHelper helper) {
		return ContentManager.TRIAL.get(HOSPITAL).orElseThrow(() -> helper.assertionException("trial " + HOSPITAL + " is not loaded"));
	}

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, RoundOptions options) {
		return SliceGameTests.start(helper, HOSPITAL, players, options);
	}

	private static BlockPos object(Round round, String id) {
		return SliceGameTests.object(round, id);
	}

	private static boolean lit(Round round, String object) {
		return SliceGameTests.lit(round, object);
	}

	/** Whether the lever of a breaker stands up (powered). */
	private static boolean powered(Round round, String breaker) {
		BlockState state = round.level().getBlockState(object(round, breaker));
		return state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED);
	}

	private static String power(Round round) {
		return round.power().sections().stream().map(section -> section + (round.power().lit(section) ? "+" : "-")).collect(Collectors.joining(","));
	}

	private static String tasks(Round round) {
		return round.objectives().tasks().stream().map(task -> task.id() + "=" + task.status()).collect(Collectors.joining(","));
	}

	private static int progress(Round round, String task) {
		return round.objectives().task(task).map(TaskRuntime::progress).orElse(0);
	}

	private static Optional<EnemyBrain> host(Round round) {
		return round.enemies().first(EnemyDefinition.SHELEST);
	}

	private static List<BlockPos> route(Round round, String name) {
		return round.map().route(name).orElseThrow().stream().map(round::toWorld).toList();
	}

	/** A position of the round's level as a cell of the map. */
	private static BlockPos mapCell(Round round, BlockPos world) {
		return world.subtract(round.toWorld(BlockPos.ZERO));
	}

	/** Puts the player on the floor of a cell of the map, looking along {@code yaw}. */
	private static void stand(ServerPlayer player, Round round, int x, int y, int z, float yaw) {
		place(player, Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, y, z))), yaw);
	}

	private static void place(ServerPlayer player, Vec3 pos, float yaw) {
		player.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
		player.setOnGround(true);
	}

	/** A block of light (the lamp's glow) within two blocks of a point. */
	private static boolean glowNear(ServerLevel level, Vec3 point) {
		BlockPos center = BlockPos.containing(point);

		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-2, -2, -2), center.offset(2, 2, 2))) {
			if (level.getBlockState(pos).is(Blocks.LIGHT)) {
				return true;
			}
		}

		return false;
	}

	/** The way a body two blocks tall walks between two cells of the map, through the doors anyone opens. */
	private static Optional<List<EnemyPaths.Waypoint>> way(Round round, BlockPos from, BlockPos to) {
		return round.enemies().paths(true).find(round.toWorld(from), round.toWorld(to), 0.0, false);
	}

	/** v0.5.1: the way a player walks (the lifts' cabins are in it, unlike the enemies' ways). */
	private static Optional<List<EnemyPaths.Waypoint>> walk(Round round, BlockPos from, BlockPos to) {
		return round.enemies().walkerPaths().find(round.toWorld(from), round.toWorld(to), 0.0, false);
	}
}
