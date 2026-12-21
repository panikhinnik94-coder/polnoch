package dev.polnoch.test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.core.TickBudget;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.BehaviorNode;
import dev.polnoch.enemy.BehaviorTree;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.foundry.ConveyorBlock;
import dev.polnoch.foundry.FurnaceBlock;
import dev.polnoch.foundry.SteamBlock;
import dev.polnoch.foundry.SteamValveBlock;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.RustFoundry;
import dev.polnoch.objective.CraneTask;
import dev.polnoch.objective.SignalTask;
import dev.polnoch.objective.StageDefinition;
import dev.polnoch.objective.TaskDefinition;
import dev.polnoch.objective.TaskType;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Sight;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundFoundry;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.TrialResults;

/**
 * Stage 16, «Цех «Ржавчина» и Кочегар»: the foundry and its host. The trial and its map by the numbers; the chain of the
 * scenario (the gates open when the boiler is fired, the airlock when the key goes into its lock); hauling coal by the
 * bucket and its clank; the crane that takes two; the pour on the signal and the splash before it; the heat of the
 * fires; the belts; the steam that hides everybody; the knock on a pipe the Stoker hears across the plant; his embers and
 * his valves; and no softlock when the one with the key drops out. The bots play the foundry to its end on three seeds
 * (three layouts of the flasks), everyone walks their routes, and the tick keeps its budget with four players.
 */
public class FoundryGameTests {
	static final String ENVIRONMENT = "polnoch-test:foundry";
	/** The long runs (the bots, the walks, the tick budget). */
	static final String BOTS = "polnoch-test:foundry_bots";
	static final Identifier FOUNDRY = RustFoundry.ID;
	static final String ROOM = "map.polnoch.rust_foundry.room.";
	/** The test's own Stoker: a valve every 5 seconds (data/polnoch-test). */
	static final Identifier FURNACEMAN = Identifier.fromNamespaceAndPath("polnoch-test", "furnaceman");
	private static final int G = RustFoundry.GROUND_Y;
	private static final int U = RustFoundry.UPPER_Y;
	private static final int T = RustFoundry.TOP_Y;
	private static final List<BlockPos> EXITS = List.of(new BlockPos(47, G, 63), new BlockPos(48, G, 63), new BlockPos(49, G, 63), new BlockPos(48, G, 62));
	/** Where the bots wait in the boiler hall once their buckets are in: out of the reach of the boilers' fire. */
	private static final List<BlockPos> AWAY = List.of(new BlockPos(17, G, 8), new BlockPos(27, G, 8), new BlockPos(33, G, 8), new BlockPos(35, G, 9));
	private static final int BUDGET_TICKS = 600;
	/** The foundry as the night runs play it. */
	static final BotGameTests.Course COURSE = new BotGameTests.Course(FOUNDRY, ROOM, "airlock_lock", List.of("lamp_p_1"), 4, count -> 5 + count,
			bot -> EXITS.get(bot % EXITS.size()), (round, bots, course) -> plan(round, bots));

	/** «Литейный цех с мостками в два уровня, котельная, склад, конвейерные линии»: the shipped trial, its host and its map. */
	@GameTest(environment = ENVIRONMENT)
	public void foundryContentLoads(GameTestHelper helper) {
		helper.assertTrue(ContentManager.lastReport().problems().isEmpty(), "content errors: " + ContentManager.lastReport().problems());
		TrialDefinition foundry = foundry(helper);
		helper.assertValueEqual(foundry.stages().stream().map(StageDefinition::id).toList(), List.of("firing", "mould", "pour", "airlock"),
				"«Растопка», «Форма», «Отливка», «Шлюз»");
		helper.assertValueEqual(foundry.allTasks().stream().map(TaskDefinition::type).toList(),
				List.of(TaskType.HAUL, TaskType.CRANE, TaskType.SIGNAL, TaskType.COLLECT, TaskType.DELIVER, TaskType.ESCAPE), "the tasks of the foundry");
		helper.assertTrue(!foundry.debug(), "the foundry is a trial for players");
		helper.assertValueEqual(foundry.power().stream().map(TrialDefinition.PowerSection::id).toList(), List.of("plant"), "one power section: the plant");
		helper.assertTrue(foundry.enemies().stream().allMatch(spawn -> spawn.type().equals(EnemyDefinition.ORDERLY)),
				"the trial brings orderlies; the script brings the Stoker");
		helper.assertTrue(foundry.enemies().stream().allMatch(spawn -> spawn.look().equals(Optional.of("rust"))),
				"«санитар — в каждой зоне свой облик»: the orderlies of the foundry are its workers");

		EnemyDefinition stoker = ContentManager.ENEMY.get(EnemyDefinition.STOKER).orElseThrow(() -> helper.assertionException("the Stoker is not loaded"));
		helper.assertValueEqual(stoker.body(), EnemyDefinition.STOKER, "his own body");
		helper.assertTrue(stoker.behavior().wide(), "«огромный, в узкие проходы не пролезает»");
		helper.assertTrue(stoker.behavior().hearsPipes(), "«слышит через трубы»");
		helper.assertTrue(stoker.behavior().embers(), "«раскалённая кочерга оставляет горящие следы»");
		EnemyDefinition orderly = ContentManager.ENEMY.get(EnemyDefinition.ORDERLY).orElseThrow();
		helper.assertTrue(stoker.speeds().chase() < orderly.speeds().chase() && stoker.speeds().patrol() < orderly.speeds().patrol(), "«медленный»");
		BehaviorTree tree = ContentManager.BEHAVIOR_TREE.get(stoker.tree()).orElseThrow(() -> helper.assertionException("no tree " + stoker.tree()));
		helper.assertTrue(tree.leafTypes().contains(BehaviorNode.Type.VENT), "he lets the steam out: " + tree.leafTypes());

		MapTemplate map = foundry.mapTemplate();
		helper.assertValueEqual(map.id(), FOUNDRY, "the map of the foundry");
		helper.assertTrue(map.sizeX() >= 110 && map.sizeZ() >= 60, "the size of the plant: " + map.sizeX() + " x " + map.sizeZ());
		List<MapZone> rooms = map.zones().values().stream().filter(zone -> zone.id().startsWith(MapTemplate.ROOM_PREFIX)).toList();
		helper.assertTrue(rooms.size() >= 50, "some sixty rooms, got " + rooms.size());
		helper.assertValueEqual(rooms.stream().map(zone -> zone.min().getY()).collect(Collectors.toSet()), Set.of(G, U, T), "three levels");

		int belts = 0;
		int fires = 0;
		int valves = 0;
		int pipes = 0;
		int vanilla = 0;
		Set<String> numbers = new HashSet<>();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);
					belts += state.getBlock() instanceof ConveyorBlock ? 1 : 0;
					fires += state.getBlock() instanceof FurnaceBlock ? 1 : 0;
					valves += state.getBlock() instanceof SteamValveBlock ? 1 : 0;
					pipes += state.is(PolnochBlocks.PIPES) ? 1 : 0;
					vanilla += !state.isAir() && "minecraft".equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())
							&& !state.is(net.minecraft.world.level.block.Blocks.LEVER) && !state.is(net.minecraft.world.level.block.Blocks.LECTERN) ? 1 : 0;

					if (state.is(PolnochBlocks.ROOM_NUMBER)) {
						numbers.add(state.getValue(dev.polnoch.institute.RoomNumberBlock.DEPT).getSerializedName() + "-"
								+ state.getValue(dev.polnoch.institute.RoomNumberBlock.NUMBER));
					}
				}
			}
		}

		helper.assertTrue(belts >= 60, "two conveyor lines along the gallery: " + belts);
		helper.assertValueEqual(fires, 3, "two boilers and the cupola");
		helper.assertTrue(valves >= 12, "steam valves on the walls: " + valves);
		helper.assertTrue(pipes >= 40, "pipes to knock on: " + pipes);
		helper.assertValueEqual(vanilla, 0, "built of the zone set: no vanilla block but the levers and the lecterns");
		helper.assertTrue(numbers.size() >= 30 && numbers.containsAll(Set.of("a-1", "b-1", "c-1", "d-1")), "the number plates of the rooms: " + numbers);

		for (String object : List.of("boiler_1", "boiler_2", "coal_1", "coal_4", "cupola", "pour_lever", "pour_lamp", "ladle", "crane_console", "crane_hook",
				"pit_1", "pit_2", "pit_3", "airlock_lock", "airlock_inner", "airlock_outer", "gate_a_1", "gate_b_1", "gate_g_1", "gate_d_1", "breaker_plant",
				"steam_1", "steam_12", "note_1", "note_4", "evac_a", "evac_d", "lamp_p_1", "stoker_hunt")) {
			helper.assertTrue(map.object(object).isPresent(), "object " + object + " is missing on the foundry");
		}

		for (String route : List.of("stoker_den", "stoker_hall", "stoker_boiler", "stoker_store", "ab_round", "c_floor", "d_store")) {
			helper.assertTrue(map.route(route).map(points -> points.size() >= 4).orElse(false), "a route " + route);
		}

		helper.assertValueEqual(map.slots().getOrDefault("flask", List.of()).size(), 6, "six places of the flasks: three of them by the seed");
		helper.assertValueEqual(map.slots().getOrDefault("key", List.of()).size(), 1, "the key is cast in the pit");
		helper.assertTrue(map.zone("exit").isPresent() && map.zone("mold_pit").isPresent(), "the exit and the pit");
		helper.assertValueEqual(map.roomAt(3, G, 42), Optional.of(ROOM + "checkpoint"), "the spawn is at the checkpoint");
		helper.assertValueEqual(map.roomAt(25, G, 8), Optional.of(ROOM + "boiler_hall"), "the boilers are in the boiler hall");
		helper.assertValueEqual(map.roomAt(60, G, 30), Optional.of(ROOM + "casting_hall"), "the casting hall");
		helper.assertValueEqual(map.roomAt(58, T, 22), Optional.of(ROOM + "crane_cab"), "the crane cab on the top catwalk");
		helper.assertValueEqual(map.departmentAt(25, G, 8), Optional.of("b"), "the boiler house is Б");
		helper.assertValueEqual(map.departmentAt(60, G, 30), Optional.of("c"), "the hall is В");
		helper.assertValueEqual(map.departmentAt(100, G, 25), Optional.of("d"), "the store is Г");
		helper.succeed();
	}

	/**
	 * The chain of the scenario: in the cold only А, Б and Г are open, the gates into the hall sealed and the plant dark;
	 * five buckets in the firebox light the boiler, give the plant its power (the lamps, the belts) and open the gates;
	 * the flasks lie at three of their six places; the cupola fires with the pour; the key opens the airlock.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void zonesOpenInOrder(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "rust_zones");
		Round round = start(helper, List.of(player), RoundOptions.instant(16001L));
		BlockPos gate = new BlockPos(12, G, 42);
		BlockPos hall = new BlockPos(60, G, 30);
		BlockPos tunnel = new BlockPos(48, G, 62);

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					ServerLevel level = round.level();
					helper.assertValueEqual(round.place(SliceGameTests.participant(round, player)), ROOM + "checkpoint", "the round starts at the checkpoint");

					for (String door : List.of("gate_a_1", "gate_a_2", "gate_a_upper", "gate_b_1", "gate_g_1", "gate_d_1", "airlock_inner", "airlock_outer")) {
						helper.assertValueEqual(Doors.lock(level, object(round, door)), Optional.of(DoorLock.SEALED), door + " is sealed: the script opens it");
					}

					helper.assertTrue(!round.power().lit("plant") && !SliceGameTests.lit(round, "lamp_p_1"), "the plant is dark");
					helper.assertTrue(round.foundry().active() && !round.foundry().running(), "the belts stand");
					helper.assertTrue(!level.getBlockState(object(round, "boiler_1")).getValue(FurnaceBlock.LIT), "the boiler is cold");
					helper.assertTrue(way(round, gate, hall).isEmpty(), "nobody walks into the hall before the boiler");
					helper.assertTrue(round.objectives().loadPositions("flasks").isEmpty(), "no flask lies anywhere before its stage");
					helper.assertTrue(round.objectives().completeTask("coal"), "the coal goes in");
				})
				.then("the boiler is lit", () -> round.power().lit("plant") && round.foundry().running(), () -> {
					helper.assertTrue(round.level().getBlockState(object(round, "boiler_1")).getValue(FurnaceBlock.LIT), "the boiler burns");
					helper.assertTrue(SliceGameTests.lit(round, "lamp_p_1"), "the lamps of the plant are lit");
					helper.assertValueEqual(SliceGameTests.darkLamps(round), List.of(), "every one of them, in the corridors too");
					BlockState belt = round.level().getBlockState(round.toWorld(new BlockPos(60, 0, 14)));
					helper.assertTrue(belt.getBlock() instanceof ConveyorBlock && belt.getValue(ConveyorBlock.RUNNING), "the belts run: " + belt);
				})
				.then("the gates are open", () -> Doors.opening(round.level(), object(round, "gate_b_1")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					helper.assertTrue(way(round, gate, hall).isPresent(), "the hall is open");
					List<BlockPos> flasks = round.objectives().loadPositions("flasks");
					helper.assertValueEqual(flasks.size(), 3, "three flasks lie at their places");
					List<BlockPos> places = round.map().slots().get("flask").stream().map(round::toWorld).toList();

					for (BlockPos flask : flasks) {
						helper.assertTrue(places.contains(flask) && round.level().getBlockState(flask).is(PolnochBlocks.MOLD_PART), "a flask at its place: " + flask);
					}

					helper.assertTrue(walk(round, hall, tunnel).isEmpty(), "the airlock is shut");
					round.objectives().completeCurrentStage();
				})
				.then("the cupola fires", () -> round.isStageDone("mould") && round.level().getBlockState(object(round, "cupola")).getValue(FurnaceBlock.LIT), () -> {
					for (String pit : List.of("pit_1", "pit_2", "pit_3")) {
						helper.assertTrue(round.level().getBlockState(object(round, pit)).is(PolnochBlocks.MOLD_PART), "a flask in the pit at " + pit);
					}

					helper.assertTrue(round.objectives().completeTask("tap"), "the metal is tapped");
				})
				.then("the key lies in the pit", () -> !round.objectives().pickupPositions("key").isEmpty(), () -> {
					BlockPos key = round.objectives().pickupPositions("key").getFirst();
					helper.assertValueEqual(key, round.toWorld(round.map().slots().get("key").getFirst()), "the key at its slot in the pit");
					helper.assertValueEqual(round.onUseBlock(player, key), UseResult.CONSUME, "the key is picked up");
					helper.assertTrue(player.getInventory().contains(new ItemStack(PolnochItems.CAST_KEY)), "the cast key is in the pocket");
				})
				.then("the steam comes and the airlock waits", () -> round.isStageDone("pour") && round.foundry().steam() > 0, () -> {
					helper.assertTrue(walk(round, hall, tunnel).isEmpty(), "the airlock is still shut");
					helper.assertValueEqual(round.onUseBlock(player, object(round, "airlock_lock")), UseResult.CONSUME, "the key goes into the lock");
				})
				.then("the airlock is open", () -> Doors.opening(round.level(), object(round, "airlock_outer")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					helper.assertTrue(walk(round, hall, tunnel).isPresent(), "out through the airlock and its tunnel");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Носить уголь вёдрами (шумно)»: a bucket is filled at a heap and tipped into the firebox — one in the hands at a time;
	 * it clanks as its carrier walks and not as they creep; five do the task, and the buckets still in hands go back.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void coalByTheBucket(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "rust_coal");
		ServerPlayer other = TestPlayers.join(server, "rust_coal2");
		Round round = start(helper, List.of(player, other), RoundOptions.instant(16002L));
		AtomicInteger walked = new AtomicInteger();
		AtomicInteger clanks = new AtomicInteger();
		AtomicInteger crept = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round) + " hauled " + round.objectives().hauled("coal"))
				.everyTick(() -> {
					if (walked.get() > 0 && walked.get() < 80) {
						// The carrier walks up and down the corridor of the boiler house.
						player.setOnGround(true);
						player.setShiftKeyDown(false);
						player.setPos(player.getX() + (walked.get() % 40 < 20 ? 0.2 : -0.2), player.getY(), player.getZ());
						walked.incrementAndGet();
					} else if (crept.get() > 0 && crept.get() < 80) {
						// Then creeps along it with the bucket.
						player.setOnGround(true);
						player.setShiftKeyDown(true);
						player.setPos(player.getX() + (crept.get() % 40 < 20 ? 0.07 : -0.07), player.getY(), player.getZ());
						crept.incrementAndGet();
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(other);
					BlockPos heap = object(round, "coal_1");
					BlockPos boiler = object(round, "boiler_1");
					helper.assertValueEqual(round.onUseBlock(player, boiler), UseResult.CONSUME, "nothing to tip in yet");
					helper.assertValueEqual(round.objectives().hauled("coal"), 0, "an empty bucket counts for nothing");
					round.onUseBlock(player, heap);
					helper.assertTrue(player.getInventory().contains(new ItemStack(PolnochItems.COAL_BUCKET)), "a bucket of coal in the hands");
					round.onUseBlock(player, heap);
					helper.assertValueEqual(count(player), 1, "one bucket at a time");
					long before = round.noiseCount();
					SliceGameTests.stand(player, round, 20, G, 13);
					clanks.set((int) before);
					walked.set(1);
				})
				.then("the carrier walked", () -> walked.get() >= 80, () -> {
					List<Noise> heard = round.noisesSince(clanks.get());
					long buckets = heard.stream().filter(noise -> noise.kind() == NoiseKind.BUCKET).count();
					helper.assertTrue(buckets >= 3, "a bucket clanks at a walk: " + buckets + " of " + heard.size());
					clanks.set((int) round.noiseCount());
					crept.set(1);
				})
				.then("the carrier crept", () -> crept.get() >= 80, () -> {
					helper.assertTrue(round.noisesSince(clanks.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.BUCKET), "creeping, the bucket is silent");
					player.setShiftKeyDown(false);
					BlockPos boiler = object(round, "boiler_1");
					BlockPos heap = object(round, "coal_2");
					round.onUseBlock(player, boiler);
					helper.assertValueEqual(round.objectives().hauled("coal"), 1, "one bucket in the firebox");

					for (int i = 0; i < 3; i++) {
						round.onUseBlock(player, heap);
						round.onUseBlock(player, boiler);
					}

					helper.assertValueEqual(round.objectives().hauled("coal"), 4, "four buckets");
					round.onUseBlock(other, heap);
					round.onUseBlock(player, heap);
					helper.assertValueEqual(count(other) + count(player), 2, "two buckets carried at once by two");
					round.onUseBlock(other, boiler);
				})
				.then("the boiler is fed", () -> round.isTaskDone("coal"), () -> {
					helper.assertValueEqual(count(player) + count(other), 0, "the buckets still in hands go back to the heap");
					helper.assertTrue(round.noises().stream().anyMatch(noise -> noise.kind() == NoiseKind.BUCKET), "the scoops and the throws were heard");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, other);
				})
				.start();
	}

	/**
	 * «Кран — задача на двоих»: one player hooks a flask, another holds the console; the load travels its way up, across
	 * and down into its place in the pit. Guided from below it goes three times as fast as alone; nothing moves while
	 * nobody holds the console; one flask on the hook at a time.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 6000)
	public void craneTakesTwo(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer slinger = TestPlayers.join(server, "rust_slinger");
		ServerPlayer driver = TestPlayers.join(server, "rust_driver");
		Round round = start(helper, List.of(slinger, driver), RoundOptions.instant(16003L));
		AtomicReference<CraneTask> crane = new AtomicReference<>();
		AtomicInteger started = new AtomicInteger();
		AtomicInteger guided = new AtomicInteger(-1);
		AtomicInteger alone = new AtomicInteger(-1);
		AtomicInteger phase = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round) + " phase " + phase.get() + " load " + crane.get().hookedPosition())
				.everyTick(() -> {
					CraneTask task = crane.get();

					if (task == null || phase.get() == 0 || !task.hooked()) {
						return;
					}

					task.drive(driver);

					if (phase.get() == 1) {
						// The slinger walks under the load, as a slinger does.
						task.hookedPosition().ifPresent(at -> {
							slinger.snapTo(at.getX() + 1.5, round.toWorld(new BlockPos(0, G, 0)).getY(), at.getZ() + 0.5, 0.0F, 0.0F);
							slinger.setOnGround(true);
						});
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(slinger);
					TestPlayers.acceptTeleport(driver);
					round.objectives().completeCurrentStage();
				})
				.then("the flasks lie", () -> round.objectives().loadPositions("flasks").size() == 3, () -> {
					crane.set((CraneTask) round.objectives().task("flasks").orElseThrow());
					BlockPos console = object(round, "crane_console");
					helper.assertValueEqual(round.onUseBlock(driver, console), UseResult.CONSUME, "the console without a load says so");
					helper.assertTrue(!crane.get().hooked(), "nothing on the hook");
					BlockPos first = round.objectives().loadPositions("flasks").getFirst();
					round.onUseBlock(slinger, first);
					helper.assertTrue(crane.get().hooked(), "the flask is on the hook");
					BlockPos hook = object(round, CraneTask.HOOK_OBJECT);
					helper.assertValueEqual(hook, first.above(), "the hook hangs over the flask");
					helper.assertTrue(round.level().getBlockState(hook).is(PolnochBlocks.CRANE_HOOK), "the hook block");
					BlockPos second = round.objectives().loadPositions("flasks").getFirst();
					round.onUseBlock(slinger, second);
					helper.assertValueEqual(round.objectives().loadPositions("flasks").size(), 2, "one flask on the hook at a time");
					started.set(round.playTicks());
					phase.set(1);
				})
				.then("guided, the first flask is in the pit", () -> crane.get().progress() == 1, () -> {
					guided.set(round.playTicks() - started.get());
					helper.assertTrue(round.level().getBlockState(object(round, "pit_1")).is(PolnochBlocks.MOLD_PART), "the first flask lies at pit_1");
					// Alone: the slinger goes away, the driver brings the next one unguided.
					slinger.snapTo(Vec3.atBottomCenterOf(round.toWorld(new BlockPos(30, G, 37))));
					round.onUseBlock(slinger, round.objectives().loadPositions("flasks").getFirst());
					SliceGameTests.stand(slinger, round, 29, G, 37);
					started.set(round.playTicks());
					phase.set(2);
				})
				.then("alone, the second flask is in the pit", () -> crane.get().progress() == 2, () -> {
					alone.set(round.playTicks() - started.get());
					helper.assertTrue(alone.get() > guided.get() * 2, "unguided it creeps: " + alone.get() + " ticks against " + guided.get());
					helper.assertTrue(round.noises().stream().anyMatch(noise -> noise.kind() == NoiseKind.WINCH), "the crane's motor is heard");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, slinger);
					TestPlayers.leave(server, driver);
				})
				.start();
	}

	/**
	 * «Отлить ключ по сигналу в нужный момент»: a pull before the lamp lights splashes the puller and is heard; the lamp
	 * lights after the roar; a pull while it is lit pours, and the key appears in the pit.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void pourOnTheSignal(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "rust_pour");
		Round round = start(helper, List.of(player), RoundOptions.instant(16004L));
		AtomicReference<Float> health = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeCurrentStage();
					round.objectives().completeCurrentStage();
				})
				.then("the pour waits", () -> round.objectives().task("tap").map(task -> task.status() == dev.polnoch.objective.TaskRuntime.Status.ACTIVE).orElse(false)
						&& !round.objectives().signalLit("tap"), () -> {
					SliceGameTests.stand(player, round, 83, G, 31);
					health.set(player.getHealth());
					long since = round.noiseCount();
					helper.assertValueEqual(round.onUseBlock(player, object(round, "pour_lever")), UseResult.CONSUME, "a pull too early");
					helper.assertTrue(player.getHealth() < health.get(), "the metal splashed the puller: " + player.getHealth() + " of " + health.get());
					helper.assertTrue(round.noisesSince(since).stream().anyMatch(noise -> noise.kind() == NoiseKind.ALARM), "the splash is heard");
					helper.assertValueEqual(((SignalTask) round.objectives().task("tap").orElseThrow()).misses(), 1, "one miss");
					helper.assertTrue(!round.isTaskDone("tap"), "no pour yet");
				})
				.then("the lamp lights", () -> round.objectives().signalLit("tap"), () -> {
					helper.assertTrue(SliceGameTests.lit(round, "pour_lamp"), "the lamp over the tap hole is lit");
					round.onUseBlock(player, object(round, "pour_lever"));
				})
				.then("the metal is poured", () -> round.isTaskDone("tap") && !round.objectives().pickupPositions("key").isEmpty(), () -> {
					helper.assertTrue(!SliceGameTests.lit(round, "pour_lamp"), "the lamp goes out");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Жар-зона дольше 5 с → ранение»: in front of the fired boiler a player is warned, then burnt after five seconds, and
	 * again after five more; a step away cools them; the cold boiler burns nobody.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void heatBurnsAfterFiveSeconds(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "rust_heat");
		Round round = start(helper, List.of(player), RoundOptions.instant(16005L));
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Float> health = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " heat " + round.foundry().heat(player.getUUID()) + " burns " + round.foundry().burns())
				.everyTick(() -> player.setOnGround(true))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					SliceGameTests.stand(player, round, 20, G, 4);
					since.set(round.playTicks());
				})
				.then("the cold boiler burns nobody", () -> round.playTicks() >= since.get() + RoundFoundry.HEAT_TICKS + 20, () -> {
					helper.assertValueEqual(round.foundry().burns(), 0, "a cold firebox");
					helper.assertValueEqual(round.foundry().heat(player.getUUID()), 0, "no heat");
					round.objectives().completeTask("coal");
				})
				.then("the boiler burns", () -> round.level().getBlockState(object(round, "boiler_1")).getValue(FurnaceBlock.LIT), () -> {
					SliceGameTests.stand(player, round, 20, G, 4);
					health.set(player.getHealth());
					since.set(round.playTicks());
				})
				.then("burnt", () -> round.foundry().burns() >= 1, () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= RoundFoundry.HEAT_TICKS - 5 && took <= RoundFoundry.HEAT_TICKS + 10, "burnt after five seconds: " + took + " ticks");
					helper.assertTrue(player.getHealth() < health.get(), "the burn hurts");
					SliceGameTests.stand(player, round, 25, G, 9);
					since.set(round.playTicks());
				})
				.then("cooled down away from the fire", () -> round.playTicks() >= since.get() + RoundFoundry.HEAT_TICKS, () -> {
					helper.assertValueEqual(round.foundry().burns(), 1, "nobody burns away from the fire");
					helper.assertValueEqual(round.foundry().heat(player.getUUID()), 0, "the heat is gone");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Пар закрывает обзор и ему, и игрокам»: an open valve fills the air in front of it with steam a ring at a time; no
	 * eye sees through it; shut, the cloud thins away. A click on the valve opens and shuts it.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void steamHidesEveryone(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "rust_steam");
		Round round = start(helper, List.of(player), RoundOptions.instant(16006L));
		InteractionManager interactions = SliceGameTests.interactions(helper);

		new Scenario(helper)
				.diagnostics(() -> round + " steam " + round.foundry().steam())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("coal");
					SliceGameTests.stand(player, round, 40, G, 24);
					helper.assertValueEqual(round.foundry().steam(), 0, "no steam yet");
					helper.assertTrue(Sight.clear(round.level(), eyes(round, 36, G, 23), eyes(round, 44, G, 23), 0.5), "the north aisle is seen through");
					helper.assertValueEqual(interactions.use(player, new dev.polnoch.interaction.InteractionTarget.OfBlock(object(round, "steam_1"))), UseResult.CONSUME,
							"the valve is turned by hand");
				})
				.then("the cloud is out", () -> round.foundry().steam() >= 30, () -> {
					interactions.release(player);
					helper.assertTrue(round.level().getBlockState(object(round, "steam_1")).getValue(SteamValveBlock.OPEN), "the valve stands open");
					helper.assertTrue(SteamBlock.is(round.level().getBlockState(round.toWorld(new BlockPos(40, 2, 22)))), "steam right in front of it");
					helper.assertTrue(!Sight.clear(round.level(), eyes(round, 36, G, 23), eyes(round, 44, G, 23), 0.5), "nobody sees through the steam");
					round.foundry().setValve(object(round, "steam_1"), false, Optional.empty());
				})
				.then("the cloud is gone", () -> round.foundry().steam() == 0, () -> {
					helper.assertTrue(Sight.clear(round.level(), eyes(round, 36, G, 23), eyes(round, 44, G, 23), 0.5), "seen through again");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Слышит через трубы: удар по трубе слышен ему по всей сети — можно заманить»: the Stoker in his den goes to a knock on
	 * a pipe at the far end of the boiler house, out of the reach of any other noise; a plain door there is not heard.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2400)
	public void theStokerHearsThePipes(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "rust_pipes");
		Round round = start(helper, List.of(player), RoundOptions.instant(16007L));
		AtomicReference<EnemyBrain> stoker = new AtomicReference<>();
		AtomicReference<BlockPos> pipe = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " stoker " + (stoker.get() == null ? "-" : stoker.get().state() + " at " + stoker.get().mob().blockPosition().toShortString()
						+ " interest " + stoker.get().interest()))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("coal");
					List<BlockPos> den = route(round, "stoker_den");
					stoker.set(round.enemies().spawn(EnemyDefinition.STOKER, den, Vec3.atBottomCenterOf(den.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no Stoker")));
					// The player at the far end of the store, by a pipe of the wall (the dressing hangs them along the ways).
					pipe.set(findPipe(round, 89, 0, 110, 37));
					helper.assertTrue(pipe.get() != null, "a pipe on a wall of the store");
					BlockPos at = pipe.get();
					player.snapTo(at.getX() + 0.5, round.toWorld(new BlockPos(0, G, 0)).getY(), at.getZ() + 0.5, 0.0F, 0.0F);
					player.setOnGround(true);
					round.noise(Vec3.atCenterOf(at), NoiseKind.DOOR, 6.0, Optional.of(player.getUUID()));
				})
				.then("a door far away is not heard", () -> round.playTicks() >= 60, () -> {
					helper.assertTrue(stoker.get().state() == EnemyState.PATROL || stoker.get().state() == EnemyState.IDLE, "the Stoker patrols: " + stoker.get().state());
					round.foundry().knock(player, pipe.get());
					helper.assertTrue(round.noises().stream().anyMatch(noise -> noise.kind() == NoiseKind.PIPE), "the knock is a noise of the pipes");
				})
				.then("the knock is heard", () -> stoker.get().state() != EnemyState.PATROL && stoker.get().state() != EnemyState.IDLE, () -> {
					helper.assertTrue(stoker.get().interest().map(point -> point.distanceTo(Vec3.atCenterOf(pipe.get())) < 3.0).orElse(true),
							"he goes to where it was knocked: " + stoker.get().interest());
					helper.assertValueEqual(round.foundry().knocks(), 1, "one knock");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Раскалённая кочерга оставляет горящие следы» and «пускает пар»: the Stoker walking his round leaves embers behind him,
	 * which are hot and die down; with players near a valve he goes and opens it (the test's Stoker: every 5 seconds).
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void theStokerLeavesEmbersAndOpensValves(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "rust_embers");
		Round round = start(helper, List.of(player), RoundOptions.instant(16008L));
		AtomicReference<EnemyBrain> stoker = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " embers " + round.foundry().embersLying() + " valves " + round.foundry().valvesOpened() + " stoker "
						+ (stoker.get() == null ? "-" : stoker.get().state() + " at " + stoker.get().mob().blockPosition().toShortString()))
				.everyTick(() -> player.setOnGround(true))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("coal");
					List<BlockPos> hall = route(round, "stoker_hall");
					stoker.set(round.enemies().spawn(FURNACEMAN, hall, Vec3.atBottomCenterOf(hall.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no Stoker")));
					// The player waits in the pattern store, out of his sight behind its walls, a valve of the hall near: he goes to fill
					// the north aisle with steam.
					SliceGameTests.stand(player, round, 31, G, 30);
				})
				.then("embers lie behind him", () -> round.foundry().embersLying() >= 3, () -> {
					helper.assertTrue(round.foundry().hot(Vec3.atBottomCenterOf(firstEmbers(round))), "embers are hot");
				})
				.then("a valve is opened", () -> round.foundry().valvesOpened() >= 1, () -> {
					helper.assertTrue(round.foundry().valves().stream().anyMatch(valve -> valve.open()), "a valve stands open");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * A softlock of the foundry: the one who carries the cast key drops out of the round — the key falls where they stood,
	 * another picks it up and opens the airlock.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void theKeyIsNotLostWithItsCarrier(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer carrier = TestPlayers.join(server, "rust_carrier");
		ServerPlayer other = TestPlayers.join(server, "rust_other");
		Round round = start(helper, List.of(carrier, other), RoundOptions.instant(16009L));
		AtomicReference<BlockPos> dropped = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(carrier);
					TestPlayers.acceptTeleport(other);
					round.objectives().completeCurrentStage();
					round.objectives().completeCurrentStage();
					round.objectives().completeTask("tap");
				})
				.then("the key lies", () -> !round.objectives().pickupPositions("key").isEmpty(), () -> {
					BlockPos key = round.objectives().pickupPositions("key").getFirst();
					SliceGameTests.stand(carrier, round, 74, G, 35);
					round.onUseBlock(carrier, key);
					helper.assertTrue(carrier.getInventory().contains(new ItemStack(PolnochItems.CAST_KEY)), "the carrier has the key");
					dropped.set(carrier.blockPosition());
					TestPlayers.leave(server, carrier);
				})
				.then("the key fell", () -> !round.level().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(dropped.get()).inflate(3),
						item -> item.getItem().is(PolnochItems.CAST_KEY)).isEmpty(), () -> {
					ItemEntity key = round.level().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(dropped.get()).inflate(3),
							item -> item.getItem().is(PolnochItems.CAST_KEY)).getFirst();
					other.getInventory().add(key.getItem().copy());
					key.discard();
					helper.assertValueEqual(round.onUseBlock(other, object(round, "airlock_lock")), UseResult.CONSUME, "the other one opens the lock");
				})
				.then("the airlock is open", () -> round.isTaskDone("lock"), () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, other))
				.start();
	}

	// --- The long runs ---------------------------------------------------------------------------------------

	/** «Боты проходят все варианты раскладки»: one bot plays the whole foundry, the crane alone, from the checkpoint to the tunnel. */
	@GameTest(environment = BOTS, maxTicks = 30000)
	public void botRunSolo(GameTestHelper helper) {
		run(helper, 1, 16101L);
	}

	/** Two bots, another layout of the flasks. */
	@GameTest(environment = BOTS, maxTicks = 30000)
	public void botRunPair(GameTestHelper helper) {
		run(helper, 2, 16102L);
	}

	/** Four bots, a third layout. */
	@GameTest(environment = BOTS, maxTicks = 30000)
	public void botRunFour(GameTestHelper helper) {
		run(helper, 4, 16104L);
	}

	/** Every route of the foundry is walked to its last point: the orderlies of the trial and the Stoker his four. */
	@GameTest(environment = BOTS, maxTicks = 20000)
	public void everyoneWalksTheirRoutes(GameTestHelper helper) {
		TrialDefinition foundry = foundry(helper);
		List<TrialDefinition.EnemySpawn> walkers = new ArrayList<>(foundry.enemies());

		for (String route : List.of("stoker_den", "stoker_hall", "stoker_boiler", "stoker_store")) {
			walkers.add(new TrialDefinition.EnemySpawn(EnemyDefinition.STOKER, route));
		}

		BotGameTests.walkRounds(helper, walkers, FOUNDRY, "rust_watcher", 16110L, new BlockPos(48, G, 63));
	}

	/** «Тик не больше 15 мс при 4 игроках»: four players, the Stoker and six orderlies, loud noises, the power off and on. */
	@GameTest(environment = BOTS, maxTicks = 4000)
	public void tickBudgetFourPlayers(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = new ArrayList<>();

		for (int i = 0; i < 4; i++) {
			players.add(TestPlayers.join(server, "rbudget_" + i));
		}

		Round round = start(helper, players, RoundOptions.instant(2216L));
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
					round.foundry().setValve(object(round, "steam_1"), true, Optional.empty());
					round.foundry().setValve(object(round, "steam_4"), true, Optional.empty());
					List<String> names = new ArrayList<>(new TreeMap<>(round.map().routes()).keySet());
					names.removeIf(name -> name.startsWith("stoker_"));
					List<BlockPos> hall = route(round, "stoker_hall");
					brains.add(round.enemies().spawn(EnemyDefinition.STOKER, hall, Vec3.atBottomCenterOf(hall.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no Stoker")));

					for (int i = 0; i < 6; i++) {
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
					Polnoch.LOGGER.info("Tick budget with {} players and {} enemies on {}: {}", players.size(), brains.size(), FOUNDRY, report);
					helper.assertValueEqual(round.enemies().brains().size(), 7, "seven enemies all the time");
					helper.assertTrue(budget.averageMillis() <= 15.0, "a tick takes at most 15 ms on average; " + report);
					helper.assertTrue(budget.percentileMillis(0.95) <= 15.0, "95 % of ticks take at most 15 ms; " + report);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> players.forEach(player -> TestPlayers.leave(server, player)))
				.start();
	}

	/** One round of the foundry played to its end by {@code count} bots. */
	static void run(GameTestHelper helper, int count, long seed) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = IntStream.range(0, count).mapToObj(i -> TestPlayers.join(server, "rbot" + seed + "_" + i)).toList();
		Round round = start(helper, players, RoundOptions.instant(seed));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		List<Bot> bots = new ArrayList<>();
		AtomicReference<List<BlockPos>> layout = new AtomicReference<>(List.of());

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " tasks " + tasks(round) + " hauled " + round.objectives().hauled("coal")
						+ " bots: " + bots.stream().map(Bot::describe).collect(Collectors.joining("; ")))
				.everyTick(() -> {
					for (Bot bot : bots) {
						bot.tick();

						if (bot.failure() != null) {
							throw helper.assertionException("a bot gave up: " + bot.describe());
						}
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertTrue(round.traps().standing().size() >= 8, "traps stand for the bots: " + round.traps().standing());

					for (ServerPlayer player : players) {
						bots.add(new Bot(player, round, interactions));
					}

					plan(round, bots);
				})
				.then("the boiler is lit", () -> round.isStageDone("firing"), () ->
						helper.assertTrue(round.power().lit("plant") && round.foundry().running(), "the plant has power"))
				.then("the flasks lie", () -> round.objectives().loadPositions("flasks").size() == 3, () ->
						layout.set(round.objectives().loadPositions("flasks").stream().map(pos -> pos.subtract(round.toWorld(BlockPos.ZERO))).sorted().toList()))
				.then("the mould is ready", () -> round.isStageDone("mould"), () -> {
					for (String pit : List.of("pit_1", "pit_2", "pit_3")) {
						helper.assertTrue(round.level().getBlockState(object(round, pit)).is(PolnochBlocks.MOLD_PART), "a flask at " + pit);
					}
				})
				.then("the key is cast", () -> round.isTaskDone("key"), () -> helper.assertTrue(round.isTaskDone("tap"), "on the signal"))
				.then("everyone is out", () -> round.outcome() != RoundOutcome.NONE, () ->
						helper.assertValueEqual(round.outcome(), RoundOutcome.SUCCESS, "the round is won"))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TrialResults results = round.results().orElseThrow(() -> helper.assertionException("no results"));
					helper.assertValueEqual(results.stagesDone(), 4, "stages done");
					helper.assertValueEqual(results.tasksDone(), 6, "tasks done");
					helper.assertTrue(results.players().stream().allMatch(player -> player.role() == PlayerRole.ESCAPED), "everyone escaped: " + results.players());
					helper.assertTrue(bots.stream().mapToInt(Bot::waysThroughTraps).sum() == 0, "a way round every trap");
					helper.assertValueEqual(results.detections(), 0, "nobody to be seen by");
					helper.assertTrue(results.rating() == Rating.S || results.rating() == Rating.A, "a clean run is rated S or A: " + results.rating()
							+ " in " + results.time());
					double walked = bots.stream().mapToDouble(Bot::walked).sum();
					Polnoch.LOGGER.info("Bot run of {}: seed {}, {} bot(s): {} in {} (rating {}), {} blocks walked, flasks at {}, {} burns, {} traps stood",
							FOUNDRY, seed, count, results.outcome().id(), results.time(), results.rating(), Math.round(walked), layout.get(), round.foundry().burns(),
							round.traps().hung());
					players.forEach(player -> TestPlayers.leave(server, player));
				})
				.start();
	}

	/**
	 * Who does what in the foundry. The buckets are shared out (each bot fills its own at the next heap and tips it in);
	 * the first bot hooks the flasks one by one and the last drives the crane (alone, the first does both: hook, climb to
	 * the cab, bring it over slowly); the first waits by the tap lever for the lamp and pulls it, takes the key and opens the
	 * airlock; everyone walks out through the tunnel.
	 */
	static void plan(Round round, List<Bot> bots) {
		int count = bots.size();
		Bot leader = bots.getFirst();
		Bot driver = bots.getLast();
		BooleanSupplier always = () -> true;
		BooleanSupplier fed = () -> round.isTaskDone("coal");

		for (int k = 0; k < 5; k++) {
			Bot bot = bots.get(k % count);
			String heap = "coal_" + (k % 4 + 1);
			BooleanSupplier carries = () -> bot.player().getInventory().contains(new ItemStack(PolnochItems.COAL_BUCKET));
			bot.use("scoop " + (k + 1), () -> object(round, heap), always, () -> fed.getAsBoolean() || carries.getAsBoolean());
			bot.use("tip " + (k + 1), () -> object(round, "boiler_1"), always, () -> fed.getAsBoolean() || !carries.getAsBoolean());
		}

		// Out of the heat of the fired boiler: whoever has tipped their last bucket waits a few steps away from its front,
		// not where they stood (in the first runs the bots that waited for the crane by the boiler were burnt every 5 s).
		for (int i = 0; i < count; i++) {
			Bot bot = bots.get(i);
			BlockPos cell = round.toWorld(AWAY.get(i % AWAY.size()));
			bot.go("away from the fire", () -> cell, always, () -> bot.player().blockPosition().closerThan(cell, 1.5) || round.isStageDone("mould"));
		}

		for (int k = 0; k < 3; k++) {
			int placed = k;
			BooleanSupplier set = () -> round.isStageDone("mould") || round.objectives().task("flasks").map(task -> task.progress() > placed).orElse(false);
			// The k-th flask is taken once the flasks in the pit and the one on the hook are more than k: the first bot's hooks
			// follow one another, and a hook must wait until the last flask has gone into the pit.
			BooleanSupplier taken = () -> round.isStageDone("mould") || round.objectives().task("flasks").map(task -> task.progress()).orElse(0)
					+ (round.objectives().craneHooked("flasks") ? 1 : 0) > placed;
			leader.use("hook " + (k + 1), () -> round.objectives().loadPositions("flasks").getFirst(),
					() -> round.isStageDone("firing") && !round.objectives().craneHooked("flasks") && !round.objectives().loadPositions("flasks").isEmpty(),
					taken);
			driver.use("drive " + (k + 1), () -> object(round, "crane_console"), () -> round.objectives().craneHooked("flasks") || set.getAsBoolean(), set);
		}

		BlockPos lever = object(round, "pour_lever");
		BlockPos byLever = lever.offset(0, 0, -1);
		leader.go("by the lever", () -> byLever, () -> round.isStageDone("mould"), () -> leader.player().blockPosition().equals(byLever) || round.isTaskDone("tap"));
		leader.use("pull on the signal", () -> lever, () -> round.objectives().signalLit("tap") || round.isTaskDone("tap"), () -> round.isTaskDone("tap"));
		leader.use("key", () -> round.objectives().pickupPositions("key").getFirst(),
				() -> round.isTaskDone("tap") && !round.objectives().pickupPositions("key").isEmpty(), () -> round.isTaskDone("key"));
		leader.use("lock", () -> object(round, "airlock_lock"), () -> round.isTaskDone("key"), () -> round.isTaskDone("lock"));
		BlockPos outer = object(round, "airlock_outer");

		for (int i = 0; i < count; i++) {
			Bot bot = bots.get(i);
			BlockPos cell = round.toWorld(EXITS.get(i % EXITS.size()));
			bot.go("exit", () -> cell, () -> Doors.opening(round.level(), outer).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN,
					() -> round.role(bot.player().getUUID()).map(role -> !role.inPlay()).orElse(true));
		}
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	static TrialDefinition foundry(GameTestHelper helper) {
		return ContentManager.TRIAL.get(FOUNDRY).orElseThrow(() -> helper.assertionException("trial " + FOUNDRY + " is not loaded"));
	}

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, RoundOptions options) {
		return SliceGameTests.start(helper, FOUNDRY, players, options);
	}

	private static BlockPos object(Round round, String id) {
		return SliceGameTests.object(round, id);
	}

	private static List<BlockPos> route(Round round, String name) {
		return round.map().route(name).orElseThrow().stream().map(round::toWorld).toList();
	}

	private static String tasks(Round round) {
		return round.objectives().tasks().stream().map(task -> task.id() + "=" + task.status()).collect(Collectors.joining(","));
	}

	private static int count(ServerPlayer player) {
		int total = 0;

		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			total += stack.is(PolnochItems.COAL_BUCKET) ? stack.getCount() : 0;
		}

		return total;
	}

	/** The eyes of somebody standing on the floor of a cell of the map. */
	private static Vec3 eyes(Round round, int x, int y, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, y, z))).add(0, 1.6, 0);
	}

	/** A pipe on a wall in a box of the map (x, z) on the ground floor, in the world; null if none. */
	private static BlockPos findPipe(Round round, int x1, int z1, int x2, int z2) {
		for (int x = x1; x <= x2; x++) {
			for (int z = z1; z <= z2; z++) {
				for (int y = G; y <= G + 3; y++) {
					BlockPos pos = round.toWorld(new BlockPos(x, y, z));

					if (round.level().getBlockState(pos).is(PolnochBlocks.PIPES)) {
						return pos;
					}
				}
			}
		}

		return null;
	}

	/** Where the first embers on the floor lie. */
	private static BlockPos firstEmbers(Round round) {
		BlockPos origin = round.toWorld(BlockPos.ZERO);

		for (int x = 0; x < round.map().sizeX(); x++) {
			for (int z = 0; z < round.map().sizeZ(); z++) {
				for (int y = G; y <= T; y++) {
					BlockPos pos = origin.offset(x, y, z);

					if (round.level().getBlockState(pos).is(PolnochBlocks.EMBERS)) {
						return pos;
					}
				}
			}
		}

		return origin;
	}

	private static Optional<List<dev.polnoch.enemy.EnemyPaths.Waypoint>> way(Round round, BlockPos from, BlockPos to) {
		return round.enemies().paths(true).find(round.toWorld(from), round.toWorld(to), 0.0, false);
	}

	private static Optional<List<dev.polnoch.enemy.EnemyPaths.Waypoint>> walk(Round round, BlockPos from, BlockPos to) {
		return round.enemies().walkerPaths().find(round.toWorld(from), round.toWorld(to), 0.0, false);
	}
}
