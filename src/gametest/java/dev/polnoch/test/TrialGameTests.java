package dev.polnoch.test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.serialization.JsonOps;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.ContentReport;
import dev.polnoch.data.ContentType;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.map.TrialMaps;
import dev.polnoch.objective.SlotPicker;
import dev.polnoch.objective.TaskDefinition;
import dev.polnoch.objective.TaskType;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundListener;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;
import dev.polnoch.trial.TrialResults;
import dev.polnoch.trial.instance.BlockPlacer;
import dev.polnoch.trial.instance.TrialInstance;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * Server GameTests of stage 1: trials, rounds, instances, objectives, scripts. Rounds run with
 * {@link RoundOptions#instant}: every service state lasts one tick, the playing state is real. What happens to the
 * body of a player (wounds, falling unconscious, getting up, moves, doors) is in {@link BodyGameTests}.
 */
public class TrialGameTests {
	private static final Identifier POLYGON = Polnoch.id("polygon_0");

	/** The shipped trial and its map load without errors and use every task type. */
	@GameTest
	public void trialContentLoads(GameTestHelper helper) {
		ContentReport report = ContentManager.lastReport();
		helper.assertTrue(report.problems().isEmpty(), "content errors: " + report.problems());

		TrialDefinition definition = polygon(helper);
		helper.assertValueEqual(definition.stages().size(), 3, "stages of Полигон-0");
		helper.assertValueEqual(definition.allTasks().size(), 8, "tasks of Полигон-0");
		Set<TaskType> types = definition.allTasks().stream().map(TaskDefinition::type).collect(Collectors.toCollection(() -> EnumSet.noneOf(TaskType.class)));
		// Every kind of task but the winch of the hospital (stage 15, HospitalGameTests), the buckets, the crane and the
		// signal of the foundry (stage 16, FoundryGameTests) and the catalogue, the stacks and the post of the archive (stage
		// 17, ArchiveGameTests).
		helper.assertValueEqual(types, EnumSet.complementOf(EnumSet.of(TaskType.CRANK, TaskType.HAUL, TaskType.CRANE, TaskType.SIGNAL, TaskType.CATALOG,
				TaskType.SHELVES, TaskType.POST)), "task types of Полигон-0");

		MapTemplate map = definition.mapTemplate();
		helper.assertTrue(map.spawns().size() >= 4, "Полигон-0 needs a spawn point for each of 4 players, has " + map.spawns().size());
		helper.assertTrue(map.slots().getOrDefault("fuse", List.of()).size() >= 3, "fuse slots: " + map.slots());
		helper.assertTrue(map.slots().getOrDefault("keycard", List.of()).size() >= 3, "key card slots: " + map.slots());

		for (String object : List.of("fuse_box", "switch", "crate", "button_red", "button_green", "button_blue", "button_yellow", "note",
				"exit_door_left", "exit_door_right", "door_spawn", "door_storage", "door_switchboard", "door_radio", "door_control", "door_bay",
				"shock_panel", "door_side")) {
			helper.assertTrue(map.object(object).isPresent(), "object " + object + " is missing on Полигон-0");
		}

		for (String zone : List.of("storage", "dock", "radio", "exit", "barrier")) {
			helper.assertTrue(map.zone(zone).isPresent(), "zone " + zone + " is missing on Полигон-0");
		}

		helper.succeed();
	}

	/** Broken trials are rejected with messages that name the field. */
	@GameTest
	public void invalidTrialNamesTheField(GameTestHelper helper) {
		JsonObject valid = TrialDefinition.CODEC.encodeStart(JsonOps.INSTANCE, polygon(helper)).getOrThrow().getAsJsonObject();
		helper.assertTrue(ContentManager.TRIAL.decode(valid).problems().isEmpty(), "re-encoded Полигон-0 must be valid: " + ContentManager.TRIAL.decode(valid).problems());

		JsonObject typo = valid.deepCopy();
		task(typo, 0, 0).addProperty("type", "colect");
		expect(helper, typo, "unknown value 'colect'", "did you mean 'collect'");

		JsonObject noZone = valid.deepCopy();
		task(noZone, 1, 3).remove("zone");
		expect(helper, noZone, "radio", "needs field 'zone'");

		JsonObject badObject = valid.deepCopy();
		task(badObject, 0, 1).addProperty("object", "fuse_bx");
		expect(helper, badObject, "stages[0] (power).tasks[1] (fuse_box).object", "object 'fuse_bx' is not on map");

		JsonObject badRequires = valid.deepCopy();
		JsonArray requires = new JsonArray();
		requires.add("nope");
		task(badRequires, 0, 2).add("requires", requires);
		expect(helper, badRequires, "task 'nope' is not in stage 'power'");

		JsonObject loop = valid.deepCopy();
		JsonArray exit = new JsonArray();
		exit.add("exit");
		loop.getAsJsonArray("stages").get(0).getAsJsonObject().add("requires", exit);
		expect(helper, loop, "stages require each other in a loop");

		JsonObject unused = valid.deepCopy();
		task(unused, 0, 2).addProperty("seconds", 5);
		expect(helper, unused, "seconds", "is not used by type 'interact'");

		JsonObject badTimer = valid.deepCopy();
		JsonObject action = new JsonObject();
		action.addProperty("type", "start_timer");
		action.addProperty("timer", "nope");
		badTimer.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(action);
		expect(helper, badTimer, "timer 'nope' is not in the trial");

		// Stage 10: a line somebody says must be a voice line of the sound catalog, and a sound a sound of the game.
		JsonObject badLine = valid.deepCopy();
		JsonObject say = new JsonObject();
		say.addProperty("type", "say");
		say.addProperty("line", "announcer.no_such_line");
		badLine.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(say);
		expect(helper, badLine, "voice line 'announcer.no_such_line' is not in the sound catalog");

		JsonObject goodLine = valid.deepCopy();
		say = new JsonObject();
		say.addProperty("type", "say");
		say.addProperty("line", "polygon.polygon_0.hint");
		goodLine.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(say);
		helper.assertTrue(ContentManager.TRIAL.decode(goodLine).problems().isEmpty(), "a line of the catalog is said: " + ContentManager.TRIAL.decode(goodLine).problems());

		JsonObject lineWithText = valid.deepCopy();
		say = new JsonObject();
		say.addProperty("type", "say");
		say.addProperty("line", "polygon.polygon_0.hint");
		say.addProperty("text", "trial.polnoch.polygon_0.name");
		lineWithText.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(say);
		expect(helper, lineWithText, "text", "is not used by action 'say'");

		JsonObject badSound = valid.deepCopy();
		JsonObject sound = new JsonObject();
		sound.addProperty("type", "sound");
		sound.addProperty("sound", "polnoch:no.such.sound");
		badSound.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(sound);
		expect(helper, badSound, "sound polnoch:no.such.sound is not registered");

		// A sound at an object is a sound of the pavilion: the object must be on the map, and the sound must have a reach —
		// a signal of the catalog (the chime of the loudspeakers) has none.
		JsonObject placedSound = valid.deepCopy();
		sound = new JsonObject();
		sound.addProperty("type", "sound");
		sound.addProperty("sound", "polnoch:alarm.bell");
		sound.addProperty("object", "switch");
		placedSound.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(sound);
		helper.assertTrue(ContentManager.TRIAL.decode(placedSound).problems().isEmpty(), "a sound is played at an object: "
				+ ContentManager.TRIAL.decode(placedSound).problems());

		JsonObject soundNowhere = valid.deepCopy();
		sound = new JsonObject();
		sound.addProperty("type", "sound");
		sound.addProperty("sound", "polnoch:alarm.bell");
		sound.addProperty("object", "nope");
		soundNowhere.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(sound);
		expect(helper, soundNowhere, "object 'nope' is not on map");

		JsonObject placedSignal = valid.deepCopy();
		sound = new JsonObject();
		sound.addProperty("type", "sound");
		sound.addProperty("sound", "polnoch:pa.chime");
		sound.addProperty("object", "switch");
		placedSignal.getAsJsonArray("triggers").get(0).getAsJsonObject().getAsJsonArray("actions").add(sound);
		expect(helper, placedSignal, "sound 'pa.chime' has no reach in the sound catalog");

		JsonObject heldPuzzle = valid.deepCopy();
		task(heldPuzzle, 1, 2).addProperty("hold_seconds", 2);
		expect(helper, heldPuzzle, "(code).hold_seconds", "is not used by type 'puzzle'");

		JsonObject unknownField = valid.deepCopy();
		task(unknownField, 1, 1).addProperty("zones", "dock");
		expect(helper, unknownField, "unknown field 'zones'", "did you mean 'zone'");
		helper.succeed();
	}

	/** Seeded choices repeat for the same seed and differ between seeds. */
	@GameTest
	public void slotsPickedBySeed(GameTestHelper helper) {
		List<Integer> slots = IntStream.range(0, 8).boxed().toList();
		List<Integer> first = SlotPicker.pick(slots, 3, 42L, "collect:fuses");
		helper.assertValueEqual(SlotPicker.pick(slots, 3, 42L, "collect:fuses"), first, "the same seed must give the same slots");
		helper.assertValueEqual(Set.copyOf(first).size(), 3, "slots must not repeat: " + first);
		helper.assertTrue(slots.containsAll(first), "picked slots must come from the group: " + first);

		Set<List<Integer>> layouts = IntStream.range(0, 20).mapToObj(seed -> SlotPicker.pick(slots, 3, seed, "collect:fuses")).collect(Collectors.toSet());
		helper.assertTrue(layouts.size() > 5, "20 seeds gave only " + layouts.size() + " layouts");

		List<String> buttons = List.of("red", "green", "blue", "yellow");
		List<String> code = SlotPicker.pick(buttons, 4, 7L, "puzzle:code");
		helper.assertValueEqual(Set.copyOf(code), Set.copyOf(buttons), "a full code is a permutation of the buttons");
		helper.succeed();
	}

	/**
	 * Placing a map writes every block; the reset after a round writes back only what changed and clears items.
	 * The item is dropped after the chunks are loaded and waits until the world sees it, as in a real round:
	 * entities of a chunk that is still loading are hidden from searches by area. The test waits for a free pavilion:
	 * in the shared batch the rounds of other tests may hold all eight at first (stage 7: it once found none on tick 0).
	 */
	@GameTest(maxTicks = 600)
	public void mapResetRestoresBlocks(GameTestHelper helper) {
		TrialManager manager = manager(helper);
		AtomicReference<TrialInstance> instance = new AtomicReference<>();
		MapTemplate map = TrialMaps.get(PolygonZero.ID).orElseThrow();
		AtomicReference<ItemEntity> junk = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> "(instance " + instance.get() + ", item " + junk.get() + ")")
				.cleanup(() -> {
					if (instance.get() != null) {
						manager.instances().release(instance.get());
					}
				})
				.then("a free instance", () -> {
					if (instance.get() == null) {
						manager.instances().acquire(0).ifPresent(instance::set);
					}

					return instance.get() != null;
				}, () -> {
					BlockPlacer first = instance.get().startPlacing(map);
					first.runToCompletion();
					instance.get().placementDone();
					assertMapPlaced(helper, instance.get().level(), map, instance.get().origin(), "after placing");
				})
				.then("map damaged", () -> true, () -> {
					ServerLevel level = instance.get().level();
					BlockPos origin = instance.get().origin();
					level.setBlock(origin.offset(0, 1, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
					level.setBlock(origin.offset(5, 2, 6), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
					level.setBlock(origin.offset(20, 3, 15), Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
					ItemEntity item = new ItemEntity(level, origin.getX() + 5.5, origin.getY() + 1.5, origin.getZ() + 5.5, new ItemStack(Items.STICK));
					helper.assertTrue(level.addFreshEntity(item), "the item must be added to the instance");
					junk.set(item);
				})
				.then("item visible", () -> !instance.get().level().getEntitiesOfClass(ItemEntity.class, junk.get().getBoundingBox().inflate(1.0),
						item -> item == junk.get()).isEmpty(), () -> {
					BlockPlacer reset = instance.get().startPlacing(map);
					reset.runToCompletion();
					instance.get().placementDone();
					assertMapPlaced(helper, instance.get().level(), map, instance.get().origin(), "after reset");
					helper.assertTrue(reset.checked() >= map.volume(), "reset must check the whole map, checked " + reset.checked());
					helper.assertTrue(reset.changed() >= 3 && reset.changed() < 20, "reset must rewrite only the 3 changed blocks, wrote " + reset.changed());
					helper.assertTrue(junk.get().isRemoved(), "an item lying in the instance must be cleared by the reset");
				})
				.start();
	}

	/**
	 * A round of Полигон-0 with two players goes through every state, and the objectives are done the way
	 * players do them: picking up fuses, a locked switch, carrying the crate together, a wrong and then the
	 * right code, holding the radio room, escaping. Afterwards both are home with their own things.
	 */
	@GameTest(maxTicks = 900)
	public void roundPassesAllStates(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		TrialManager manager = manager(helper);
		ServerPlayer a = TestPlayers.join(server, "states_a");
		ServerPlayer b = TestPlayers.join(server, "states_b");
		a.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
		b.getInventory().setItem(3, new ItemStack(Items.GOLDEN_APPLE, 1));
		Vec3 homeA = a.position();
		Vec3 homeB = b.position();
		Round round = start(helper, manager, List.of(a, b), RoundOptions.instant(12345L));
		List<TrialEvent> events = new ArrayList<>();
		RoundListener listener = record(round, events);

		new Scenario(helper)
				.diagnostics(() -> describe(round))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					ServerLevel instance = round.level();
					helper.assertTrue(a.level() == instance && b.level() == instance, "both players must be in the instance");
					// The player's own things are put away; the default loadout (stage 5) gives a bottle, a brick and a
					// bandage and nothing else.
					for (ServerPlayer player : List.of(a, b)) {
						int items = 0;

						for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
							ItemStack stack = player.getInventory().getItem(slot);

							if (!stack.isEmpty()) {
								helper.assertTrue(stack.is(PolnochItems.BOTTLE) || stack.is(PolnochItems.BRICK) || stack.is(PolnochItems.BANDAGE),
										"the trial starts with only what the loadout gives: " + stack);
								items += stack.getCount();
							}
						}

						helper.assertValueEqual(items, 3, "a bottle, a brick and a bandage at the start");
					}
					helper.assertTrue(a.hasAttached(PolnochAttachments.RETURN_POINT), "the return point must be saved on the player");
					helper.assertTrue(round.participants().stream().allMatch(p -> p.role() == PlayerRole.INTACT), "everyone starts unhurt");

					List<BlockPos> fuses = round.objectives().pickupPositions("fuses");
					helper.assertValueEqual(fuses.size(), 3, "fuses lying at their slots");

					for (BlockPos fuse : fuses) {
						helper.assertValueEqual(round.onUseBlock(a, fuse), UseResult.CONSUME, "picking up a fuse");
					}

					helper.assertValueEqual(count(a, PolnochItems.FUSE), 3, "fuses in the inventory");
					helper.assertTrue(round.isTaskDone("fuses"), "collect task must be done");

					// The key card comes with the second stage: nothing of it lies around before the power is on (the first
					// playtest of v0.1.0: found early, it let a team skip ahead).
					helper.assertTrue(round.objectives().pickupPositions("keycard").isEmpty(), "no key card before the power is on");

					BlockPos lever = object(round, "switch");
					helper.assertValueEqual(round.onUseBlock(b, lever), UseResult.CONSUME, "the switch is locked until the fuse box is full");
					helper.assertTrue(!round.isTaskDone("switch"), "a locked switch must not count");

					round.onUseBlock(a, object(round, "fuse_box"));
					helper.assertTrue(round.isTaskDone("fuse_box"), "deliver task must be done");
					helper.assertValueEqual(count(a, PolnochItems.FUSE), 0, "the fuses went into the fuse box");
					helper.assertValueEqual(round.onUseBlock(b, lever), UseResult.PASS, "the switch flips when the fuse box is full");
					helper.assertTrue(round.isStageDone("power"), "stage power must be done");

					List<BlockPos> cards = round.objectives().pickupPositions("keycard");
					helper.assertValueEqual(cards.size(), 1, "one key card lies at its slot once the power is on");
					round.onUseBlock(b, cards.getFirst());
					helper.assertValueEqual(count(b, PolnochItems.KEYCARD), 1, "the key card is picked up");

					BlockPos crate = object(round, "crate");
					round.onUseBlock(a, crate);
					helper.assertTrue(round.objectives().carriers("crate").isEmpty(), "one player cannot lift the crate when two are in play");
					round.onUseBlock(b, crate);
					helper.assertValueEqual(round.objectives().carriers("crate").size(), 2, "two players lift the crate");
					helper.assertTrue(instance.getBlockState(crate).isAir(), "a lifted crate leaves its place");

					AABB dock = round.zoneBox("dock");
					TestPlayers.teleport(a, instance, new Vec3(dock.getCenter().x - 1, dock.minY, dock.getCenter().z));
					TestPlayers.teleport(b, instance, new Vec3(dock.getCenter().x + 1, dock.minY, dock.getCenter().z));
				})
				.then("crate delivered", () -> round.isTaskDone("crate"), () -> {
					ServerLevel instance = round.level();
					BlockPos crate = object(round, "crate");
					helper.assertTrue(round.zoneBox("dock").contains(Vec3.atCenterOf(crate)), "the crate must lie in the dock, lies at " + crate);
					helper.assertTrue(instance.getBlockState(crate).is(PolnochBlocks.DRUM), "the crate block must be back");
					helper.assertTrue(instance.getBlockState(object(round, "fuse_box")).getValue(BlockStateProperties.LIT), "the fuse box lamp is lit by a trigger");

					List<String> code = round.objectives().puzzleCode("code");
					helper.assertValueEqual(Set.copyOf(code).size(), 4, "the code uses every button once: " + code);
					String wrong = List.of("button_red", "button_green", "button_blue", "button_yellow").stream()
							.filter(button -> !button.equals(code.getFirst())).findFirst().orElseThrow();
					round.onUseBlock(b, object(round, wrong));
					helper.assertValueEqual(round.objectives().task("code").orElseThrow().progress(), 0, "a wrong button resets the code");

					for (String button : code) {
						round.onUseBlock(b, object(round, button));
					}

					helper.assertTrue(round.isTaskDone("code"), "the right order opens the code lock");
					AABB radio = round.zoneBox("radio");
					TestPlayers.teleport(a, instance, new Vec3(radio.getCenter().x, radio.minY, radio.getCenter().z));
				})
				.then("radio held", () -> round.isTaskDone("radio"), () -> {
					ServerLevel instance = round.level();
					helper.assertTrue(round.isStageDone("cargo"), "stage cargo must be done");
					helper.assertTrue(instance.getBlockState(object(round, "exit_door_left")).getValue(BlockStateProperties.OPEN), "the exit opens by a trigger");
					AABB exit = round.zoneBox("exit");
					TestPlayers.teleport(a, instance, new Vec3(exit.getCenter().x - 1, exit.minY, exit.getCenter().z));
					TestPlayers.teleport(b, instance, new Vec3(exit.getCenter().x + 1, exit.minY, exit.getCenter().z));
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TrialManager.removeListener(listener);
					helper.assertValueEqual(round.history(), List.of(RoundState.WAITING, RoundState.BRIEFING, RoundState.LOADING, RoundState.PLAYING,
							RoundState.FINALE, RoundState.RESULTS, RoundState.RETURNING, RoundState.CLOSED), "round states");
					helper.assertValueEqual(round.outcome(), RoundOutcome.SUCCESS, "outcome");
					TrialResults results = round.results().orElseThrow(() -> helper.assertionException("no results"));
					helper.assertValueEqual(results.stagesDone(), 3, "stages done");
					helper.assertValueEqual(results.tasksDone(), 8, "tasks done");
					helper.assertValueEqual(results.cooperative(), 1, "tasks done together");
					helper.assertValueEqual(results.rating(), Rating.S, "a fast clean run is rated S");
					helper.assertTrue(results.players().stream().allMatch(p -> p.role() == PlayerRole.ESCAPED), "both escaped: " + results.players());
					helper.assertTrue(events.stream().anyMatch(e -> e.kind() == EventKind.ZONE_ENTERED && e.id().equals("dock")), "zone events: " + events);
					for (String stage : List.of("power", "cargo", "exit")) {
						helper.assertTrue(indexOf(events, EventKind.STAGE_STARTED, stage) >= 0, "stage " + stage + " must have started: " + events);
					}

					helper.assertValueEqual((int) events.stream().filter(e -> e.kind() == EventKind.TASK_COMPLETED).count(), 8, "task_completed events");

					assertHome(helper, a, homeA);
					assertHome(helper, b, homeB);
					helper.assertTrue(a.getInventory().getItem(0).is(Items.DIAMOND) && a.getInventory().getItem(0).getCount() == 5, "diamonds back in slot 0");
					helper.assertTrue(b.getInventory().getItem(3).is(Items.GOLDEN_APPLE), "golden apple back in slot 3");
					helper.assertTrue(manager.roundOf(a.getUUID()).isEmpty(), "the round is forgotten");
					TestPlayers.leave(server, a);
					TestPlayers.leave(server, b);
				})
				.start();
	}

	/**
	 * A player who disconnects mid-round drops the key items, can come back into the running round, and gets
	 * their things back at the next login if the round ended while they were away.
	 */
	@GameTest(maxTicks = 600)
	public void playerLeavesMidRound(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		TrialManager manager = manager(helper);
		ServerPlayer c = TestPlayers.join(server, "leave_c");
		ServerPlayer d = TestPlayers.join(server, "leave_d");
		c.getInventory().setItem(5, new ItemStack(Items.EMERALD, 2));
		Vec3 homeC = c.position();
		Vec3 homeD = d.position();
		Round round = start(helper, manager, List.of(c, d), RoundOptions.instant(777L));
		AtomicReference<Vec3> where = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> describe(round) + (where.get() == null ? "" : " fuses on the floor: " + fusesAt(round.level(), where.get())))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					round.onUseBlock(c, round.objectives().pickupPositions("fuses").getFirst());
					helper.assertValueEqual(count(c, PolnochItems.FUSE), 1, "a fuse in hand");
					where.set(c.position());

					TestPlayers.leave(server, c);
					helper.assertValueEqual(round.state(), RoundState.PLAYING, "the round goes on without the player");
					Participant away = round.participant(c.getUUID()).orElseThrow();
					helper.assertTrue(!away.connected() && away.inside(), "the player is away but still in the round");
					helper.assertTrue(round.participant(d.getUUID()).orElseThrow().activeAndConnected(), "the other player plays on");
				})
				// The fuse of the player who left lies on the floor. In the first ticks after the map is placed the chunk may not
				// have its entities yet, and the level does not show the item at once (twice the test failed here on tick 3).
				.then("the fuse lies on the floor", () -> fusesAt(round.level(), where.get()) == 1, () -> {
					ServerLevel instance = round.level();
					ServerPlayer back = TestPlayers.join(server, "leave_c");
					helper.assertTrue(back.level() == instance, "a player who comes back is back in the instance");
					helper.assertTrue(round.participant(c.getUUID()).orElseThrow().connected(), "the player is connected again");
					helper.assertTrue(back.hasAttached(PolnochAttachments.RETURN_POINT), "the return point survives a logout");
					helper.assertValueEqual(count(back, PolnochItems.FUSE), 0, "the dropped fuse is not duplicated");

					TestPlayers.leave(server, back);
					round.objectives().completeAll();
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertValueEqual(round.outcome(), RoundOutcome.SUCCESS, "outcome");
					assertHome(helper, d, homeD);

					ServerPlayer again = TestPlayers.join(server, "leave_c");
					assertHome(helper, again, homeC);
					helper.assertTrue(again.getInventory().getItem(5).is(Items.EMERALD) && again.getInventory().getItem(5).getCount() == 2,
							"emeralds back in slot 5 after the round ended without the player");
					TestPlayers.leave(server, again);
					TestPlayers.leave(server, d);
				})
				.start();
	}

	/** Fuses lying on the floor within three blocks of {@code where}. */
	private static int fusesAt(ServerLevel level, Vec3 where) {
		return level.getEntitiesOfClass(ItemEntity.class, new AABB(BlockPos.containing(where)).inflate(3), item -> item.getItem().is(PolnochItems.FUSE)).size();
	}

	/** Two groups play at once, each in its own instance; ending one does not touch the other. */
	@GameTest(maxTicks = 600)
	public void twoGroupsAtOnce(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		TrialManager manager = manager(helper);
		ServerPlayer e = TestPlayers.join(server, "groups_e");
		ServerPlayer f = TestPlayers.join(server, "groups_f");
		Vec3 homeE = e.position();
		Vec3 homeF = f.position();
		Round first = start(helper, manager, List.of(e), RoundOptions.instant(1L));
		Round second = start(helper, manager, List.of(f), RoundOptions.instant(2L));

		new Scenario(helper)
				.diagnostics(() -> describe(first) + " / " + describe(second))
				.then("both playing", () -> first.state() == RoundState.PLAYING && second.state() == RoundState.PLAYING, () -> {
					TrialInstance one = first.instance().orElseThrow();
					TrialInstance two = second.instance().orElseThrow();
					helper.assertTrue(!one.key().equals(two.key()), "two rounds must not share an instance: " + one + " and " + two);
					helper.assertTrue(e.level() == one.level() && f.level() == two.level(), "each player is in the instance of their round");

					first.onUseBlock(e, first.objectives().pickupPositions("fuses").getFirst());
					helper.assertValueEqual(first.objectives().task("fuses").orElseThrow().progress(), 1, "progress of the first round");
					helper.assertValueEqual(second.objectives().task("fuses").orElseThrow().progress(), 0, "the second round is not affected");
					first.finish(RoundOutcome.ABORTED);
				})
				.then("first closed", () -> first.state() == RoundState.CLOSED, () -> {
					helper.assertValueEqual(second.state(), RoundState.PLAYING, "the second round keeps playing");
					assertHome(helper, e, homeE);
					helper.assertTrue(f.level() == second.level(), "the second group stays in its instance");
					second.finish(RoundOutcome.ABORTED);
				})
				.then("second closed", () -> second.state() == RoundState.CLOSED, () -> {
					helper.assertValueEqual(first.outcome(), RoundOutcome.ABORTED, "first outcome");
					assertHome(helper, f, homeF);
					TestPlayers.leave(server, e);
					TestPlayers.leave(server, f);
				})
				.start();
	}

	/** Timers, trigger zones, conditions and a director scene from a trial written for the test. */
	@GameTest(maxTicks = 600)
	public void scriptedEvents(GameTestHelper helper) {
		ContentType.Decoded<TrialDefinition> decoded = ContentManager.decodeText(ContentManager.TRIAL, SCRIPT_TRIAL);
		helper.assertTrue(decoded.problems().isEmpty(), "the test trial must be valid: " + decoded.problems());
		TrialDefinition definition = decoded.value().orElseThrow();
		MinecraftServer server = helper.getLevel().getServer();
		TrialManager manager = manager(helper);
		ServerPlayer g = TestPlayers.join(server, "script_g");
		Round round;

		try {
			round = manager.start(Polnoch.id("script_test"), definition, List.of(g), RoundOptions.instant(5L));
		} catch (TrialException e) {
			throw helper.assertionException("cannot start: " + e.getMessage());
		}

		List<TrialEvent> events = new ArrayList<>();
		RoundListener listener = record(round, events);

		new Scenario(helper)
				.diagnostics(() -> describe(round) + " events " + events)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					AABB storage = round.zoneBox("storage");
					TestPlayers.teleport(g, round.level(), new Vec3(storage.getCenter().x, storage.minY, storage.getCenter().z));
				})
				.then("scene done", () -> round.script().flag("scene_done"), () -> {
					for (String flag : List.of("soon_fired", "ticked", "in_storage", "step_0", "step_1")) {
						helper.assertTrue(round.script().flag(flag), "flag " + flag + " must be set; events " + events);
					}

					helper.assertTrue(!round.script().isTimerRunning("tick"), "the repeating timer was stopped by the scene_finished trigger");
					helper.assertTrue(round.level().getBlockState(object(round, "exit_door_left")).getValue(BlockStateProperties.OPEN), "the scene opened the door");
					int fired = indexOf(events, EventKind.TIMER_FIRED, "soon");
					int finished = indexOf(events, EventKind.SCENE_FINISHED, "show");
					helper.assertTrue(fired >= 0 && finished > fired, "the timer fired before the scene ended: " + events);
					helper.assertTrue(round.playTicks() >= 25, "the scene lasts a second after a half-second timer, play ticks " + round.playTicks());

					BlockPos spawn = round.toWorld(round.map().spawns().getFirst().pos());
					TestPlayers.teleport(g, round.level(), Vec3.atBottomCenterOf(spawn));
				})
				.then("left storage", () -> round.script().flag("left_storage"), () -> round.onUseBlock(g, object(round, "switch")))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TrialManager.removeListener(listener);
					helper.assertTrue(round.script().flag("switch_used"), "object_used trigger with conditions");
					helper.assertValueEqual(round.outcome(), RoundOutcome.SUCCESS, "outcome");
					TestPlayers.leave(server, g);
				})
				.start();
	}

	@GameTest
	public void trialCommand(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
		CommandNode<CommandSourceStack> trial = dispatcher.getRoot().getChild("polnoch").getChild("trial");
		helper.assertTrue(trial != null, "/polnoch trial is not registered");

		for (String child : List.of("start", "join", "spectate", "leave", "list", "status", "skip", "stop", "next_stage", "finish", "complete", "role",
				"habit", "loadout")) {
			helper.assertTrue(trial.getChild(child) != null, "/polnoch trial " + child + " is not registered");
		}

		CommandNode<CommandSourceStack> gear = dispatcher.getRoot().getChild("polnoch").getChild("gear");
		helper.assertTrue(gear != null, "/polnoch gear is not registered");

		for (String child : List.of("battery", "night_vision", "module", "recharge", "cloud")) {
			helper.assertTrue(gear.getChild(child) != null, "/polnoch gear " + child + " is not registered");
		}

		ServerPlayer player = TestPlayers.join(server, "command_j");

		try {
			dispatcher.execute("polnoch trial list", server.createCommandSourceStack());

			// As in the roadmap: the short id means polnoch:polygon_0.
			int id = dispatcher.execute("polnoch trial start polygon_0 command_j 3", server.createCommandSourceStack());
			Round round = manager(helper).round(id).orElseThrow(() -> helper.assertionException("/polnoch trial start polygon_0 started no round"));
			helper.assertValueEqual(round.trialId(), Polnoch.id("polygon_0"), "trial of the round");
			helper.assertValueEqual(round.seed(), 3L, "seed from the command");
			helper.assertValueEqual(round.state(), RoundState.WAITING, "a new round waits for the group");
			dispatcher.execute("polnoch trial stop " + id, server.createCommandSourceStack());
			helper.assertValueEqual(round.outcome(), RoundOutcome.ABORTED, "outcome after /polnoch trial stop");
		} catch (CommandSyntaxException e) {
			throw helper.assertionException("/polnoch trial failed: " + e.getMessage());
		} finally {
			TestPlayers.leave(server, player);
		}

		helper.succeed();
	}

	// --- Helpers -------------------------------------------------------------------------------------------

	private static final String SCRIPT_TRIAL = """
			{
				"map": "polnoch:polygon_0",
				"name": "trial.polnoch.polygon_0.name",
				"stages": [{"id": "only", "title": "trial.polnoch.polygon_0.stage.power", "tasks": [
					{"id": "switch", "type": "interact", "title": "trial.polnoch.polygon_0.task.switch", "object": "switch"}]}],
				"timers": [{"id": "soon", "seconds": 0.5, "autostart": true}, {"id": "tick", "seconds": 0.25, "repeat": true}],
				"triggers": [
					{"event": "timer_fired", "id": "soon", "actions": [{"type": "set_flag", "flag": "soon_fired"}, {"type": "play_scene", "scene": "show"},
						{"type": "start_timer", "timer": "tick"}]},
					{"event": "timer_fired", "id": "tick", "once": false, "actions": [{"type": "set_flag", "flag": "ticked"}]},
					{"event": "zone_entered", "id": "storage", "actions": [{"type": "set_flag", "flag": "in_storage"}]},
					{"event": "zone_left", "id": "storage", "conditions": [{"type": "flag", "flag": "in_storage"}],
						"actions": [{"type": "set_flag", "flag": "left_storage"}]},
					{"event": "scene_finished", "id": "show", "actions": [{"type": "set_flag", "flag": "scene_done"}, {"type": "stop_timer", "timer": "tick"}]},
					{"event": "object_used", "id": "switch", "conditions": [{"type": "flag", "flag": "scene_done"}, {"type": "elapsed", "seconds": 0.5}],
						"actions": [{"type": "set_flag", "flag": "switch_used"}]}
				],
				"scenes": {"show": {"steps": [
					{"at": 0, "actions": [{"type": "set_flag", "flag": "step_0"}]},
					{"at": 1, "actions": [{"type": "set_flag", "flag": "step_1"}, {"type": "door", "object": "exit_door_left"}]}
				]}}
			}
			""";

	private static TrialManager manager(GameTestHelper helper) {
		return TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));
	}

	private static TrialDefinition polygon(GameTestHelper helper) {
		return ContentManager.TRIAL.get(POLYGON).orElseThrow(() -> helper.assertionException("trial " + POLYGON + " is not loaded"));
	}

	private static Round start(GameTestHelper helper, TrialManager manager, List<ServerPlayer> players, RoundOptions options) {
		try {
			return manager.start(POLYGON, players, options);
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + POLYGON + ": " + e.getMessage());
		}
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

	private static BlockPos object(Round round, String id) {
		return round.object(id).orElseThrow(() -> new IllegalStateException("no object " + id + " in " + round)).pos();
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

	private static int indexOf(List<TrialEvent> events, EventKind kind, String id) {
		for (int i = 0; i < events.size(); i++) {
			if (events.get(i).kind() == kind && events.get(i).id().equals(id)) {
				return i;
			}
		}

		return -1;
	}

	private static void assertHome(GameTestHelper helper, ServerPlayer player, Vec3 home) {
		helper.assertTrue(player.level().dimension() == Level.OVERWORLD, player.getName().getString() + " must be back in the overworld, is in "
				+ player.level().dimension().identifier());
		helper.assertTrue(player.position().distanceTo(home) < 0.01, player.getName().getString() + " must be back at " + home + ", is at " + player.position());
		helper.assertTrue(!player.hasAttached(PolnochAttachments.RETURN_POINT), player.getName().getString() + " must have no return point left");
	}

	private static void assertMapPlaced(GameTestHelper helper, ServerLevel level, MapTemplate map, BlockPos origin, String when) {
		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState expected = map.getState(x, y, z);
					BlockState actual = level.getBlockState(origin.offset(x, y, z));

					if (expected != actual) {
						throw helper.assertionException(when + ": block " + x + " " + y + " " + z + " is " + actual + ", the map has " + expected);
					}
				}
			}
		}
	}

	private static JsonObject task(JsonObject trial, int stage, int task) {
		return trial.getAsJsonArray("stages").get(stage).getAsJsonObject().getAsJsonArray("tasks").get(task).getAsJsonObject();
	}

	private static void expect(GameTestHelper helper, JsonObject trial, String... parts) {
		String text = String.join(" | ", ContentManager.TRIAL.decode(trial).problems());

		for (String part : parts) {
			helper.assertTrue(text.contains(part), "expected '" + part + "' in: " + text);
		}
	}

	private static String describe(Round round) {
		AtomicReference<String> text = new AtomicReference<>(round + " history " + round.history() + " outcome " + round.outcome());
		round.placer().ifPresent(placer -> text.set(text.get() + " placed " + placer.checked() + "/" + placer.total()));
		round.objectives().tasks().forEach(task -> text.set(text.get() + " " + task.id() + "=" + task.status() + " " + task.progress() + "/" + task.target()));
		return text.get();
	}
}
