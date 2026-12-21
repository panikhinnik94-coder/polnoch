package dev.polnoch.test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.map.WhiteAnnex;
import dev.polnoch.map.WhiteWing;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.TrialResults;

/**
 * «Пять прогонов ботов по маршрутам, доказывающих проходимость раунда» (stage 6): five rounds of the wing of Корпус
 * «Белый», each with its own seed — so with its own places of the fuses, the key card, the medical record and the
 * tripwires — and one to four {@link Bot}s that walk, open doors, crouch over tripwires and do every task with the real
 * interactions, to the exit and the results. The runs go without enemies (a bot knows nothing of stealth); the
 * orderlies get a run of their own, in which each walks every point of its patrol route — up and down the stairs too.
 *
 * <p>These tests are long (a round is minutes of game time), so they run in their own batch, after all the others.
 */
public class BotGameTests {
	static final String ENVIRONMENT = "polnoch-test:bots";
	private static final String ROOM = "map.polnoch.white_wing.room.";
	/** The wing as the bots play it. */
	static final Course WING = new Course(SliceGameTests.WING, ROOM, "door_archive", List.of("lamp_lower_1", "lamp_upper_4", "fuse_box"), 3,
			count -> 3 + count, bot -> new BlockPos(2, WhiteWing.GROUND_Y, 10 + bot % 3), BotGameTests::plan);
	/**
	 * Stage 12: the annex the generator made, as the bots play it — the key card opens the stairwell, the record lies in
	 * the archive upstairs, the exit is the vestibule west of the hall.
	 */
	static final Course ANNEX = new Course(Polnoch.id("white_annex"), "map.polnoch.white_annex.room.", "door_stairs", List.of("lamp_1", "lamp_2",
			"fuse_box"), 4, count -> 2 + count, bot -> new BlockPos(2, WhiteAnnex.GROUND_Y, 8 + bot % 4), BotGameTests::plan);

	/**
	 * What a bot run has to know about a trial with the scenario «питание — ключ-карта — история болезни — выход».
	 *
	 * @param trial     the trial
	 * @param rooms     the lang key of its rooms without the room's name
	 * @param cardDoor  the object of the door the key card opens
	 * @param lamps     objects the power lights up: the first is waited for, the others are checked
	 * @param stages    how many stages the trial has
	 * @param tripwires how many tripwires hang for a team of that size
	 * @param exit      the cell of the exit zone a bot (by its number) walks into, in map coordinates
	 * @param planner   who does what in a round of the trial ({@link #plan} for the scenario above; stage 15: the hospital
	 *                  has its own, {@link HospitalGameTests#plan})
	 */
	record Course(Identifier trial, String rooms, String cardDoor, List<String> lamps, int stages, IntUnaryOperator tripwires,
			IntFunction<BlockPos> exit, Planner planner) {
	}

	/** Shares the jobs of a round out among its bots. */
	@FunctionalInterface
	interface Planner {
		void plan(Round round, List<Bot> bots, Course course);
	}

	@GameTest(environment = ENVIRONMENT, maxTicks = 12000)
	public void botRunSolo(GameTestHelper helper) {
		run(helper, WING, 1, 6101L);
	}

	@GameTest(environment = ENVIRONMENT, maxTicks = 12000)
	public void botRunPair(GameTestHelper helper) {
		run(helper, WING, 2, 6102L);
	}

	@GameTest(environment = ENVIRONMENT, maxTicks = 12000)
	public void botRunTrio(GameTestHelper helper) {
		run(helper, WING, 3, 6103L);
	}

	@GameTest(environment = ENVIRONMENT, maxTicks = 12000)
	public void botRunFour(GameTestHelper helper) {
		run(helper, WING, 4, 6104L);
	}

	@GameTest(environment = ENVIRONMENT, maxTicks = 12000)
	public void botRunSoloOtherSeed(GameTestHelper helper) {
		run(helper, WING, 1, 6105L);
	}

	/** «Карту можно сгенерировать скриптом»: two bots play the annex the generator made, from the start to the results. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 12000)
	public void botRunGeneratedAnnex(GameTestHelper helper) {
		run(helper, ANNEX, 2, 1207L);
	}

	/** One round of a trial played to its end by {@code count} bots. */
	static void run(GameTestHelper helper, Course course, int count, long seed) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = IntStream.range(0, count).mapToObj(i -> TestPlayers.join(server, "bot" + seed + "_" + i)).toList();
		Round round = SliceGameTests.start(helper, course.trial(), players, RoundOptions.instant(seed));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		List<Bot> bots = new ArrayList<>();

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " tasks " + round.objectives().tasks().stream()
						.map(task -> task.id() + "=" + task.status()).collect(Collectors.joining(",")) + " bots: "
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
					helper.assertValueEqual(round.traps().hung(), course.tripwires().applyAsInt(count), "tripwires for " + count);

					for (ServerPlayer player : players) {
						bots.add(new Bot(player, round, interactions));
					}

					plan(round, bots, course);
				})
				.then("the power is on", () -> round.isStageDone("power"), () -> {
					helper.assertValueEqual(round.place(SliceGameTests.participant(round, players.getFirst())), course.rooms() + "switchboard",
							"whoever threw the switch stands in the switchboard room");
					helper.assertValueEqual(round.hud(SliceGameTests.participant(round, players.getFirst())).team().size(), count, "the whole team is on the panel");
				})
				.then("the lamps are lit", () -> SliceGameTests.lit(round, course.lamps().getFirst()), () -> {
					for (String lamp : course.lamps()) {
						helper.assertTrue(SliceGameTests.lit(round, lamp), "the power lights " + lamp);
					}
				})
				.then("the record is taken", () -> round.isTaskDone("record"), () -> {
					helper.assertValueEqual(round.place(SliceGameTests.participant(round, players.getFirst())), course.rooms() + "archive",
							"the record lies in the archive");
					helper.assertTrue(round.isTaskDone("keycard"), "the way to it was opened with the key card");
				})
				.then("everyone is out", () -> round.outcome() != RoundOutcome.NONE, () -> {
					helper.assertValueEqual(round.outcome(), RoundOutcome.SUCCESS, "the round is won");
					// Stage 11: the 2D replay of the results screen — every bot's path, the tasks and the stages where they
					// were done, the way out, a best moment, every bot's numbers.
					ReplayPayload replay = InterfaceGameTests.replay(helper, round, players, players.getLast());
					helper.assertTrue(replay.marks().stream().filter(mark -> mark.kind() == ReplayPayload.TASK).count() >= 3,
							"the tasks are marked: " + replay.marks());
					helper.assertTrue(replay.marks().stream().anyMatch(mark -> mark.kind() == ReplayPayload.STAGE), "the stages are marked");
					helper.assertTrue(replay.marks().stream().anyMatch(mark -> mark.kind() == ReplayPayload.ESCAPED), "the way out is marked");
					helper.assertTrue(replay.moment().isPresent(), "a round with tasks and an exit has a best moment");
					helper.assertTrue(replay.moment().get().key().startsWith("screen.polnoch.results.moment."), "the moment's text: " + replay.moment());
					int tasks = replay.tracks().stream().filter(track -> track.kind() == ReplayPayload.PLAYER)
							.mapToInt(track -> track.stat(ReplayPayload.Track.STAT_TASKS)).sum();
					helper.assertTrue(tasks >= 1, "the players' numbers count their tasks: " + tasks);

					for (ReplayPayload.Track track : replay.tracks()) {
						if (track.kind() == ReplayPayload.PLAYER) {
							helper.assertTrue(track.stat(ReplayPayload.Track.STAT_DISTANCE) > 20, track.name() + " walked: "
									+ track.stat(ReplayPayload.Track.STAT_DISTANCE));
						}
					}
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TrialResults results = round.results().orElseThrow(() -> helper.assertionException("no results"));
					helper.assertValueEqual(results.stagesDone(), course.stages(), "stages done");
					helper.assertValueEqual(results.tasksDone(), 6, "tasks done");
					helper.assertTrue(results.players().stream().allMatch(player -> player.role() == PlayerRole.ESCAPED), "everyone escaped: " + results.players());
					helper.assertValueEqual(round.traps().triggered(), 0, "a careful player sets no tripwire off");
					helper.assertValueEqual(results.detections(), 0, "nobody to be seen by");
					helper.assertTrue(results.rating() == Rating.S || results.rating() == Rating.A, "a clean run is rated S or A: " + results.rating()
							+ " in " + results.time());
					double walked = bots.stream().mapToDouble(Bot::walked).sum();
					int doors = bots.stream().mapToInt(Bot::doorsOpened).sum();
					int crouched = bots.stream().mapToInt(Bot::crouchedTicks).sum();
					Polnoch.LOGGER.info("Bot run of {}: seed {}, {} bot(s): {} in {} (rating {}), {} blocks walked, {} doors opened, {} ticks crouched over "
							+ "tripwires", course.trial(), seed, count, results.outcome().id(), results.time(), results.rating(), Math.round(walked), doors,
							crouched);
					players.forEach(player -> TestPlayers.leave(server, player));
				})
				.start();
	}

	/**
	 * Who does what. The first bot leads: it throws the switch and takes the record. The last one keeps the key card and
	 * opens the door it is for. The fuses are shared out; everyone leaves by the exit.
	 */
	static void plan(Round round, List<Bot> bots, Course course) {
		ServerLevel level = round.level();
		int count = bots.size();
		Bot leader = bots.getFirst();
		Bot keeper = bots.getLast();
		BooleanSupplier always = () -> true;
		List<BlockPos> fuses = round.objectives().pickupPositions("fuses");
		BlockPos fuseBox = SliceGameTests.object(round, "fuse_box");
		BlockPos archive = SliceGameTests.object(round, course.cardDoor());
		BlockPos exitDoor = SliceGameTests.object(round, "exit_door_left");
		BooleanSupplier archiveOpen = () -> Doors.lock(level, archive).orElse(DoorLock.NONE) == DoorLock.NONE;

		for (int i = 0; i < fuses.size(); i++) {
			BlockPos fuse = fuses.get(i);
			bots.get(i % count).use("fuse " + (i + 1), () -> fuse, always, () -> round.objectAt(fuse).isEmpty());
		}

		for (int i = 0; i < Math.min(count, fuses.size()); i++) {
			Bot bot = bots.get(i);
			bot.use("fuse box", () -> fuseBox, always, () -> count(bot.player(), PolnochItems.FUSE) == 0 || round.isTaskDone("fuse_box"));
		}

		leader.use("switch", () -> SliceGameTests.object(round, "switch"), () -> round.isTaskDone("fuse_box"), () -> round.isTaskDone("switch"));
		keeper.use("key card", () -> round.objectives().pickupPositions("keycard").getFirst(),
				() -> round.isStageDone("power") && !round.objectives().pickupPositions("keycard").isEmpty(), () -> round.isTaskDone("keycard"));
		keeper.use("card reader", () -> archive, always, archiveOpen);
		leader.use("medical record", () -> round.objectives().pickupPositions("record").getFirst(),
				() -> archiveOpen.getAsBoolean() && round.isTaskDone("keycard") && !round.objectives().pickupPositions("record").isEmpty(),
				() -> round.isTaskDone("record"));

		for (int i = 0; i < count; i++) {
			Bot bot = bots.get(i);
			BlockPos cell = round.toWorld(course.exit().apply(i));
			bot.go("exit", () -> cell, () -> round.isStageDone("record") && Doors.opening(level, exitDoor).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN,
					() -> round.role(bot.player().getUUID()).map(role -> !role.inPlay()).orElse(true));
		}
	}

	/**
	 * The orderlies' patrol routes can be walked by the orderlies themselves: each of the four reaches every point of its
	 * route — along the corridors, through the doors and up and down the half steps of the stairs — and never leaves its
	 * round for anything else.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 12000)
	public void orderliesWalkTheirRounds(GameTestHelper helper) {
		walkRounds(helper, SliceGameTests.wing(helper), SliceGameTests.WING, "bot_watcher", 6110L, new BlockPos(1, WhiteWing.GROUND_Y, 11));
	}

	/**
	 * Every orderly of a trial walks its patrol route to the last point, with nobody to distract it: the one player of
	 * the round stands at {@code watcher} (a cell of the map behind the sealed doors of the exit).
	 */
	static void walkRounds(GameTestHelper helper, TrialDefinition definition, Identifier trial, String name, long seed, BlockPos watcher) {
		walkRounds(helper, definition.enemies(), trial, name, seed, watcher);
	}

	/** The same with walkers of one's own choosing (stage 15: the host walks his routes too). */
	static void walkRounds(GameTestHelper helper, List<TrialDefinition.EnemySpawn> spawns, Identifier trial, String name, long seed, BlockPos watcher) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, name);
		Round round = SliceGameTests.start(helper, trial, List.of(player), RoundOptions.instant(seed));
		List<EnemyBrain> brains = new ArrayList<>();
		List<List<Vec3>> routes = new ArrayList<>();
		List<boolean[]> visited = new ArrayList<>();
		List<String> strayed = new ArrayList<>();
		// How each walk went, step by step: what a failure is read from.
		List<List<String>> walks = new ArrayList<>();

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " " + IntStream.range(0, brains.size()).mapToObj(i -> spawns.get(i).route()
						+ " " + brains.get(i).state() + " at " + shown(brains.get(i).mob().position().subtract(Vec3.atLowerCornerOf(round.toWorld(BlockPos.ZERO))))
						+ " missed " + IntStream.range(0, visited.get(i).length).filter(j -> !visited.get(i)[j]).boxed().toList() + " path "
						+ brains.get(i).path().stream().limit(4).map(point -> shown(point.subtract(Vec3.atLowerCornerOf(round.toWorld(BlockPos.ZERO))))).toList()
						+ (all(visited.get(i)) ? "" : " walk " + walks.get(i).stream().limit(90).toList()))
						.collect(Collectors.joining("; ")) + " strayed " + strayed)
				.everyTick(() -> {
					for (int i = 0; i < brains.size(); i++) {
						EnemyBrain brain = brains.get(i);
						Vec3 at = brain.mob().position();

						for (int j = 0; j < routes.get(i).size(); j++) {
							if (at.distanceTo(routes.get(i).get(j)) < 1.6) {
								visited.get(i)[j] = true;
							}
						}

						String walk = brain.walk();
						List<String> steps = walks.get(i);

						if (steps.isEmpty() || !steps.getLast().endsWith(" " + walk)) {
							steps.add(round.playTicks() + " " + shown(at.subtract(Vec3.atLowerCornerOf(round.toWorld(BlockPos.ZERO)))) + " " + walk);
						}

						// Stage 17: the Librarian stops to lay a book, that is a part of her round.
						if (brain.state() != EnemyState.PATROL && brain.state() != EnemyState.IDLE && brain.state() != EnemyState.SCATTER && strayed.isEmpty()) {
							strayed.add(spawns.get(i).route() + " went into " + brain.state() + " at " + brain.mob().blockPosition().toShortString());
						}
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					// The player waits behind the sealed doors of the exit: nobody sees or hears them there.
					SliceGameTests.stand(player, round, watcher.getX(), watcher.getY(), watcher.getZ());

					for (TrialDefinition.EnemySpawn spawn : spawns) {
						List<BlockPos> points = round.map().route(spawn.route()).orElseThrow().stream().map(round::toWorld).toList();
						brains.add(round.enemies().spawn(spawn.type(), points, Vec3.atBottomCenterOf(points.getFirst()), 0.0F)
								.orElseThrow(() -> helper.assertionException("no " + spawn.type() + " for the route " + spawn.route())));
						routes.add(points.stream().map(Vec3::atBottomCenterOf).toList());
						visited.add(new boolean[points.size()]);
						walks.add(new ArrayList<>());
					}
				})
				.then("every point of every route is reached", () -> !visited.isEmpty() && visited.stream().allMatch(BotGameTests::all), () -> {
					helper.assertTrue(strayed.isEmpty(), "an orderly left its round: " + strayed);
					Polnoch.LOGGER.info("Orderlies walked all {} routes of {} in {} ticks", brains.size(), trial, round.playTicks());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** A position to two decimals, for messages. */
	private static String shown(Vec3 pos) {
		return String.format(java.util.Locale.ROOT, "(%.2f %.2f %.2f)", pos.x, pos.y, pos.z);
	}

	private static boolean all(boolean[] flags) {
		for (boolean flag : flags) {
			if (!flag) {
				return false;
			}
		}

		return true;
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
