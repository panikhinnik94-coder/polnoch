package dev.polnoch.test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;
import dev.polnoch.core.TickBudget;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.net.LightSourcesPayload;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.LightField;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.RoundSystem;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of the technological core of stage 22: the parts of a round in their order, the light field and the
 * test spotlight, the record of a round, and the tick budget with four test players and ten enemies on the large map.
 */
public class CoreGameTests {
	private static final float SOUTH = 0.0F;
	private static final float WEST = 90.0F;
	private static final float NORTH = 180.0F;
	private static final float EAST = -90.0F;
	/** At most three rays of sight from each enemy to each player in a tick (eyes, middle, feet; one through louvres). */
	private static final int RAYS_PER_PAIR = 3;
	/** Sound cells of the worst tick: a run of 14 blocks fills a few thousand blocks in the corridors of the block. */
	private static final int SOUND_CELLS_WORST = 60_000;
	private static final int SOUND_CELLS_AVERAGE = 10_000;
	/**
	 * Path cells: the round's way finders keep to 4000 a tick on average; since v0.6.2 a long search goes on over the next
	 * ticks, so the worst tick is the tick's allowance and the least steps of the other searches under way (200 each).
	 */
	private static final int PATH_CELLS_AVERAGE = 4_000;
	private static final int PATH_CELLS_WORST = 4_000 + 10 * 200;
	/** How long the budget is measured. */
	private static final int BUDGET_TICKS = 600;
	/** The roadmap's target (stage 12): a tick of the server takes at most 15 ms with 4 players and 10 enemies. */
	private static final double TICK_MILLIS = 15.0;
	/** Halfway through, the alarm of the archive rings, 48 blocks loud (before stage 12 a flood of tens of thousands of blocks). */
	private static final int ALARM_AT = 300;
	private static final double ALARM_RADIUS = 48.0;

	/**
	 * The parts of a round tick in the order of stage 6, with the record last; noises have their own log. Stage 15 put the
	 * hospital's things (IV stands, gurneys) after the traps; v0.5.1 the marks of the tasks' things after the objectives and
	 * the lifts after the director (the scenes send them); stage 16 the plant of the foundry (heat, belts, steam) after the
	 * things, stage 17 the archive (the scale of silence, the boards, the stacks) after it.
	 */
	@GameTest(maxTicks = 600)
	public void roundSystemsInOrder(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "core_systems_a");
		Round round = start(helper, List.of(player), 4300L);
		helper.assertValueEqual(round.systems().stream().map(RoundSystem::name).toList(),
				List.of("bodies", "zones", "objectives", "marks", "script", "director", "lift", "pings", "senses", "enemies", "gear", "doors", "traps", "cameras",
						"props", "foundry", "archive", "atmosphere", "threat", "sound", "record"),
				"the parts of a round");

		new Scenario(helper)
				.diagnostics(round::toString)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					long before = round.noiseCount();
					round.noise(at(round, 12, 15), NoiseKind.DOOR, 6.0, Optional.of(player.getUUID()));
					helper.assertValueEqual(round.noiseCount(), before + 1, "a noise gets the next number");
					helper.assertValueEqual(round.noisesSince(before).getFirst().kind(), NoiseKind.DOOR, "and goes into the log");
				})
				.then("ticks counted", () -> round.budget().ticks() >= 5, () -> {
					helper.assertTrue(round.budget().averageMillis() > 0.0, "the ticks of the round are timed");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Заметность растёт в луче тестового прожектора»: a player crouching in the dark loading bay is hard to see; the
	 * spotlight of {@code /polnoch light spot} lights them up (light 15), a wall between them puts them back into the
	 * dark, and {@code /polnoch light clear} takes the light away.
	 */
	@GameTest(maxTicks = 1200)
	public void spotlightRaisesVisibility(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "core_light_a");
		Round round = start(helper, List.of(player), 4301L);
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Double> dark = new AtomicReference<>(0.0);

		new Scenario(helper)
				.diagnostics(() -> round + " " + concealment(round, player).exposure() + " sources " + round.light().sources())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 30, 26), NORTH);
					player.setShiftKeyDown(true);
					since.set(round.playTicks());
				})
				.then("crouching in the dark", () -> round.playTicks() >= since.get() + 15, () -> {
					helper.assertTrue(concealment(round, player).exposure().light() <= round.balance().visibility().darkLightThreshold(),
							"the dock is dark: " + concealment(round, player).exposure());
					dark.set(concealment(round, player).exposure().value());
					// The spotlight stands 7 blocks north at the height of the eyes and looks at the player.
					Vec3 eye = at(round, 30, 19).add(0, 1.62, 0);
					Vec3 target = player.getBoundingBox().getCenter();
					float pitch = (float) -Math.toDegrees(Math.atan2(target.y - eye.y, Math.hypot(target.x - eye.x, target.z - eye.z)));
					int id = command(server, "polnoch light spot 15 24 30 " + round.id(),
							server.createCommandSourceStack().withPosition(eye).withRotation(new Vec2(pitch, SOUTH)).withSuppressedOutput());
					helper.assertTrue(id > 0, "the spotlight is a source of the round");
					helper.assertValueEqual(round.light().sources().size(), 1, "one source");
					helper.assertValueEqual(round.light().sources().getFirst().kind(), LightField.Kind.CONE, "a cone");
					// Stage 9: the clients get the source and light the world with it (the light the visibility is counted by).
					LightSourcesPayload.Light sent = round.atmosphere().lights().sources().getFirst();
					helper.assertTrue(sent.cone() && sent.level() == 15 && sent.range() == 24.0F && sent.halfAngle() == 15.0F && sent.color() == LightField.WHITE
							&& sent.pos().distanceTo(eye) < 1.0e-6, "the spotlight as the clients get it: " + sent);
					since.set(round.playTicks());
				})
				.then("in the beam", () -> concealment(round, player).exposure().light() == LightField.FULL, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 3, "lit at once");
					double lit = concealment(round, player).exposure().value();
					helper.assertTrue(lit > dark.get() * 2, "visibility grows in the beam: " + dark.get() + " -> " + lit);
					// Crouching and still in full light: 0.5 × 0.8.
					helper.assertTrue(Math.abs(lit - 0.4) < 0.01, "crouching and still in full light is seen from 0.4 of the range, got " + lit);
					// A wall between the spotlight and the player.
					round.level().setBlockAndUpdate(round.toWorld(new BlockPos(30, 1, 23)), Blocks.STONE.defaultBlockState());
					round.level().setBlockAndUpdate(round.toWorld(new BlockPos(30, 2, 23)), Blocks.STONE.defaultBlockState());
					since.set(round.playTicks());
				})
				.then("the wall shades", () -> concealment(round, player).exposure().light() <= round.balance().visibility().darkLightThreshold(), () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 3, "the wall stops the light at once");
					round.level().removeBlock(round.toWorld(new BlockPos(30, 1, 23)), false);
					round.level().removeBlock(round.toWorld(new BlockPos(30, 2, 23)), false);
				})
				.then("lit again", () -> concealment(round, player).exposure().light() == LightField.FULL, () -> {
					long changes = round.light().changes();
					int removed = command(server, "polnoch light clear " + round.id(), server.createCommandSourceStack().withSuppressedOutput());
					helper.assertValueEqual(removed, 1, "/polnoch light clear removes the spotlight");
					// v0.5.1: the strips of light under the doors go to the clients with the field (ids below zero); the
					// field itself has nothing left.
					helper.assertTrue(round.light().changes() > changes && round.atmosphere().lights().sources().stream().noneMatch(light -> light.id() > 0),
							"the change goes to the clients: the light is gone");
				})
				.then("dark again", () -> concealment(round, player).exposure().light() <= round.balance().visibility().darkLightThreshold(), () -> {
					helper.assertTrue(Math.abs(concealment(round, player).exposure().value() - dark.get()) < 1.0e-6, "as dark as before the spotlight");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «После раунда на диске лежит запись»: a round where an orderly spots a player is written into
	 * {@code polnoch/records/}: the header with the seed and the mod's version, the places four times a second, the
	 * events of the bus with their places (the detection, the chase), the noises with their radius, the results with
	 * the tick budget.
	 */
	@GameTest(maxTicks = 1200)
	public void roundIsRecorded(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "core_record_a");
		Round round = start(helper, List.of(player), 4302L);
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " " + (enemy.get() == null ? "" : enemy.get().state()))
				.everyTick(() -> {
					if (walking.get()) {
						direction.set(-direction.get());
						player.setOnGround(true);
						player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 12, 15), EAST);
					round.level().setBlockAndUpdate(round.toWorld(new BlockPos(12, 1, 15)), Blocks.LIGHT.defaultBlockState());
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("lit", () -> round.playTicks() >= since.get() + 3 && concealment(round, player).exposure().light() == 15, () -> {
					helper.assertTrue(round.recordFile().isPresent(), "the record is open since the play began");
					enemy.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), at(round, 20, 15), WEST).orElseThrow());
				})
				.then("spotted", () -> enemy.get().state() == EnemyState.CHASE, () -> {
					walking.set(false);
					since.set(round.playTicks());
				})
				.then("a few samples later", () -> round.playTicks() >= since.get() + 10, () -> {
					// Stage 11: the round in two dimensions for the results screen — the player's path, the orderly's, the
					// detection where it happened.
					ReplayPayload replay = InterfaceGameTests.replay(helper, round, List.of(player), player);
					helper.assertValueEqual(replay.tracks().stream().filter(track -> track.kind() == ReplayPayload.ENEMY).count(), 1L, "the orderly's track");
					helper.assertTrue(replay.marks().stream().anyMatch(mark -> mark.kind() == ReplayPayload.SPOTTED && mark.track() == replay.self()),
							"the detection is marked as the player's: " + replay.marks());
					helper.assertValueEqual(replay.tracks().get(replay.self()).stat(ReplayPayload.Track.STAT_SPOTTED), 1, "spotted once");
					round.finish(RoundOutcome.ABORTED);
				})
				// v0.6.3: the record is written off the server thread; the test reads it once all of it is on disk.
				.then("closed and written", () -> round.state() == RoundState.CLOSED && round.recordWritten(), () -> {
					TestPlayers.leave(server, player);
					Path file = round.recordFile().orElseThrow(() -> helper.assertionException("no record"));
					helper.assertTrue(file.startsWith(FabricLoader.getInstance().getGameDir().resolve("polnoch/records")), "under polnoch/records: " + file);
					helper.assertTrue(file.getFileName().toString().endsWith("_polygon_0_4302_r" + round.id() + ".jsonl.gz"), "named by trial and seed: " + file);
					List<JsonObject> lines = read(helper, file);
					JsonObject header = lines.getFirst();
					helper.assertValueEqual(header.get("type").getAsString(), "header", "the first line");
					helper.assertValueEqual(header.get("format").getAsInt(), 1, "format");
					helper.assertValueEqual(header.get("seed").getAsLong(), 4302L, "the seed");
					helper.assertValueEqual(header.get("trial").getAsString(), PolygonZero.ID.toString(), "the trial");
					helper.assertValueEqual(header.get("mod").getAsString(), Polnoch.modVersion(), "the mod's version");
					helper.assertValueEqual(header.getAsJsonArray("players").get(0).getAsJsonObject().get("name").getAsString(), "core_record_a", "the player");
					Map<String, Integer> types = new TreeMap<>();
					lines.forEach(line -> types.merge(line.get("type").getAsString(), 1, Integer::sum));
					int samples = types.getOrDefault("pos", 0);
					helper.assertTrue(Math.abs(samples - round.playTicks() / 5) <= 2, "places four times a second: " + samples + " in " + round.playTicks() + " ticks");
					helper.assertTrue(lines.stream().anyMatch(line -> "event".equals(line.get("type").getAsString()) && "detected".equals(line.get("kind").getAsString())
							&& line.has("pos") && line.has("e") && line.get("p").getAsInt() == 0), "the detection with its place and the enemy: " + types);
					helper.assertTrue(lines.stream().anyMatch(line -> "event".equals(line.get("type").getAsString()) && "enemy_state".equals(line.get("kind").getAsString())
							&& "chase".equals(line.get("id").getAsString())), "the chase");
					helper.assertTrue(lines.stream().anyMatch(line -> "noise".equals(line.get("type").getAsString()) && "shout".equals(line.get("kind").getAsString())
							&& line.get("r").getAsDouble() > 1.0), "the shout with its radius");
					helper.assertTrue(lines.stream().anyMatch(line -> "pos".equals(line.get("type").getAsString()) && line.getAsJsonArray("enemies").size() == 1),
							"the orderly's place");
					JsonObject results = lines.getLast();
					helper.assertValueEqual(results.get("type").getAsString(), "results", "the last line");
					helper.assertValueEqual(results.get("outcome").getAsString(), RoundOutcome.ABORTED.id(), "how it ended");
					helper.assertValueEqual(results.get("detections").getAsInt(), 1, "one detection");
					helper.assertTrue(results.getAsJsonObject("budget").get("ticks").getAsInt() > 0, "the tick budget");
				})
				.start();
	}

	/**
	 * «Бюджет работы за тик»: four test players and ten orderlies on «Корпус «Белый»» for {@value #BUDGET_TICKS} ticks —
	 * the players stand on the routes and make loud noises, two spotlights shine, and halfway through the alarm of the
	 * archive rings. The rays of sight, the cells of the way finders and of sound stay within their limits, and (stage
	 * 12) a tick takes at most {@value #TICK_MILLIS} ms; the time of a tick (and of each part of the round) goes into the
	 * log.
	 */
	@GameTest(environment = BlockGameTests.ENVIRONMENT, maxTicks = 4000)
	public void tickBudgetFourPlayersTenEnemies(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = new ArrayList<>();

		for (int i = 0; i < 4; i++) {
			players.add(TestPlayers.join(server, "budget_" + i));
		}

		Round round = SliceGameTests.start(helper, BlockGameTests.BLOCK, players, RoundOptions.instant(2201L));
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

					if (round.playTicks() == since.get() + ALARM_AT) {
						round.noise(Vec3.atCenterOf(SliceGameTests.object(round, "alarm")), NoiseKind.ALARM, ALARM_RADIUS,
								Optional.of(players.getFirst().getUUID()));
					}

					for (ServerPlayer player : players) {
						player.setOnGround(true);
						player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());

						if (round.playTicks() % 10 == 0) {
							round.noise(player.position(), NoiseKind.RUN, 14.0, Optional.of(player.getUUID()));
						}

						// Whoever the orderlies hurt stands up again: the load must last.
						if (round.playTicks() % 20 == 0 && round.role(player.getUUID()).orElse(PlayerRole.INTACT) != PlayerRole.INTACT
								&& !round.enemies().grabbed(player.getUUID())) {
							round.setRoleFromCommand(player, PlayerRole.INTACT);
						}
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					List<List<BlockPos>> routes = new ArrayList<>(new TreeMap<>(round.map().routes()).values());
					helper.assertTrue(routes.size() >= 9, "the routes of the block: " + routes.size());

					for (int i = 0; i < 10; i++) {
						List<BlockPos> points = routes.get(i % routes.size()).stream().map(round::toWorld).toList();
						brains.add(round.enemies().spawn(EnemyDefinition.ORDERLY, points, Vec3.atBottomCenterOf(points.getFirst()), 0.0F)
								.orElseThrow(() -> helper.assertionException("no orderly")));
					}

					for (int i = 0; i < players.size(); i++) {
						ServerPlayer player = players.get(i);
						TestPlayers.acceptTeleport(player);
						BlockPos spot = routes.get(i).get(1);
						SliceGameTests.stand(player, round, spot.getX(), spot.getY(), spot.getZ());
					}

					// Two spotlights over the first two players: rays of light every tick.
					for (int i = 0; i < 2; i++) {
						Vec3 eye = players.get(i).getEyePosition().add(0, 1.5, 0);
						round.light().addCone(eye, new Vec3(0, -1, 0), 30.0, 12.0, LightField.FULL);
					}

					since.set(round.playTicks());
				})
				.then("measured", () -> round.playTicks() >= since.get() + BUDGET_TICKS, () -> {
					TickBudget budget = round.budget();
					String report = budget.report();
					Polnoch.LOGGER.info("Tick budget with {} players and {} enemies on {}: {}", players.size(), brains.size(), BlockGameTests.BLOCK, report);
					helper.assertValueEqual(round.enemies().brains().size(), 10, "ten orderlies all the time");
					long rays = (long) RAYS_PER_PAIR * players.size() * brains.size();
					helper.assertTrue(budget.worst(TickBudget.Work.SIGHT_RAYS) <= rays, "rays of sight: at most " + rays + " a tick; " + report);
					helper.assertTrue(budget.total(TickBudget.Work.SIGHT_RAYS) > 0, "the orderlies looked at the players; " + report);
					helper.assertTrue(budget.average(TickBudget.Work.PATH_CELLS) <= PATH_CELLS_AVERAGE, "path cells on average; " + report);
					helper.assertTrue(budget.worst(TickBudget.Work.PATH_CELLS) <= PATH_CELLS_WORST, "path cells of the worst tick; " + report);
					helper.assertTrue(budget.total(TickBudget.Work.PATH_CELLS) > 0, "the orderlies found their ways; " + report);
					helper.assertTrue(budget.average(TickBudget.Work.SOUND_CELLS) <= SOUND_CELLS_AVERAGE, "sound cells on average; " + report);
					helper.assertTrue(budget.worst(TickBudget.Work.SOUND_CELLS) <= SOUND_CELLS_WORST, "sound cells of the worst tick; " + report);
					helper.assertTrue(budget.total(TickBudget.Work.SOUND_CELLS) > 0, "the noises spread; " + report);
					helper.assertTrue(budget.total(TickBudget.Work.LIGHT_RAYS) > 0, "the spotlights lit; " + report);
					helper.assertTrue(round.noisesSince(0).stream().anyMatch(noise -> noise.kind() == NoiseKind.ALARM), "the alarm rang");
					// Stage 12: the server keeps its tick. On average and for 95 ticks of 100 (the runners of CI stall now and then).
					helper.assertTrue(budget.averageMillis() <= TICK_MILLIS, "a tick takes at most " + TICK_MILLIS + " ms on average; " + report);
					helper.assertTrue(budget.percentileMillis(0.95) <= TICK_MILLIS, "95 % of ticks take at most " + TICK_MILLIS + " ms; " + report);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> players.forEach(player -> TestPlayers.leave(server, player)))
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, long seed) {
		TrialManager manager = TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));

		try {
			return manager.start(PolygonZero.ID, players, RoundOptions.instant(seed));
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + PolygonZero.ID + ": " + e.getMessage());
		}
	}

	private static Concealment concealment(Round round, ServerPlayer player) {
		return round.participant(player.getUUID()).orElseThrow().concealment();
	}

	private static void place(ServerPlayer player, Vec3 pos, float yaw) {
		player.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
	}

	private static Vec3 at(Round round, int x, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
	}

	private static int command(MinecraftServer server, String command, CommandSourceStack source) {
		try {
			return server.getCommands().getDispatcher().execute(command, source);
		} catch (CommandSyntaxException e) {
			throw new AssertionError("/" + command + " failed: " + e.getMessage(), e);
		}
	}

	private static List<JsonObject> read(GameTestHelper helper, Path file) {
		List<JsonObject> lines = new ArrayList<>();

		try (BufferedReader reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
			String line;

			while ((line = reader.readLine()) != null) {
				lines.add(JsonParser.parseString(line).getAsJsonObject());
			}
		} catch (IOException e) {
			throw helper.assertionException("cannot read the record " + file + ": " + e);
		}

		helper.assertTrue(!lines.isEmpty(), "the record is empty");
		return lines;
	}
}
