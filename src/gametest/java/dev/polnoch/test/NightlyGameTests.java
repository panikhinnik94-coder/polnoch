package dev.polnoch.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.core.TickBudget;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundListener;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialManager;
import dev.polnoch.trial.TrialResults;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * Stage 12, «боты-испытуемые и ночная симуляция»: pairs of {@link Bot}s of each manner — quiet, runner, noisy — play
 * every map against its orderlies, seed after seed, and each round is written down: won or not, how often the team was
 * spotted, how long it took, what a tick of the round cost. The night workflow ({@code .github/workflows/nightly.yml})
 * sums the rounds up in the report of its job ({@code tools/nightly_report.py}).
 *
 * <p>The rounds are a measurement, not a test: a bot caught by an orderly is out of its round as a person would be, and a
 * round lost is a number of the report. What is tested is that every round comes to an end (won, lost, out of time, or
 * cut short when the bots left in play can do nothing more) and is written down. How many seeds and which maps: {@value
 * #SEEDS} and {@value #MAPS} (build.gradle passes {@code -Ppolnoch.nightly.seeds} and {@code -Ppolnoch.nightly.maps}); the
 * CI build plays one seed of the annex in each manner, the night every map. A batch of its own, after the others.
 */
public class NightlyGameTests {
	static final String ENVIRONMENT = "polnoch-test:nightly";
	/** Seeds of each map and manner (one when not given). */
	static final String SEEDS = "polnoch.nightly.seeds";
	/** Maps played: ids without the namespace, comma separated (the annex when not given). */
	static final String MAPS = "polnoch.nightly.maps";
	/** Where the rounds are written, a JSON object a line. */
	static final String REPORT = "polnoch.nightly.report";
	/** Bots of a round: the pair, the commonest team. */
	static final int BOTS = 2;
	static final long FIRST_SEED = 12_001L;
	/** Two minutes in which every bot left in play waits for what does not come (a task of a caught teammate): the round is cut. */
	private static final int STUCK_TICKS = 2400;
	private static final AtomicBoolean FRESH = new AtomicBoolean(true);
	/**
	 * Stage 24, part 3, «тепловая карта обнаружений»: where the bots of each round were spotted, in the cells of the map
	 * (its package's coordinates), written with the round for the heat map of the report (tools/nightly_report.py).
	 */
	private static final Map<Round, List<int[]>> SPOTTED = Collections.synchronizedMap(new IdentityHashMap<>());
	private static final AtomicBoolean LISTENING = new AtomicBoolean();

	@GameTest(environment = ENVIRONMENT, maxTicks = 2_000_000)
	public void nightWing(GameTestHelper helper) {
		night(helper, BotGameTests.WING);
	}

	@GameTest(environment = ENVIRONMENT, maxTicks = 2_000_000)
	public void nightBlock(GameTestHelper helper) {
		night(helper, BlockGameTests.COURSE);
	}

	@GameTest(environment = ENVIRONMENT, maxTicks = 2_000_000)
	public void nightAnnex(GameTestHelper helper) {
		night(helper, BotGameTests.ANNEX);
	}

	/** Stage 15: the whole hospital, against its orderlies and Доктор Шелест. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2_000_000)
	public void nightHospital(GameTestHelper helper) {
		night(helper, HospitalGameTests.COURSE);
	}

	/** Stage 16: the foundry, against its orderlies and the Stoker. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2_000_000)
	public void nightFoundry(GameTestHelper helper) {
		night(helper, FoundryGameTests.COURSE);
	}

	/** Stage 17: the archive, against its archivists and the Librarian, who hears every one of them. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 2_000_000)
	public void nightArchive(GameTestHelper helper) {
		night(helper, ArchiveGameTests.COURSE);
	}

	/** Every manner on every seed of the map: the manners side by side, the seeds one after another; nothing when the map is not on the list. */
	private static void night(GameTestHelper helper, BotGameTests.Course course) {
		if (!maps().contains(course.trial().getPath())) {
			helper.succeed();
			return;
		}

		listen();
		new Night(helper, course, seeds()).start();
	}

	/** Once a run of the game: every detection of a round with its place is kept for the line of the round. */
	private static void listen() {
		if (LISTENING.getAndSet(true)) {
			return;
		}

		TrialManager.addListener(new RoundListener() {
			@Override
			public void event(Round round, TrialEvent event) {
				if (event.kind() != EventKind.DETECTED || event.pos().isEmpty()) {
					return;
				}

				round.instance().ifPresent(instance -> {
					BlockPos at = BlockPos.containing(event.pos().get()).subtract(instance.origin());
					SPOTTED.computeIfAbsent(round, key -> Collections.synchronizedList(new ArrayList<>())).add(new int[] {at.getX(), at.getY(), at.getZ()});
				});
			}
		});
	}

	static int seeds() {
		return Math.max(1, Integer.getInteger(SEEDS, 1));
	}

	static List<String> maps() {
		return Arrays.stream(System.getProperty(MAPS, "white_annex").split(",")).map(String::trim).filter(map -> !map.isEmpty()).toList();
	}

	/** Writes a line of the report; the first line of a run of the game starts the file anew. */
	private static synchronized void append(String line) {
		Path file = Path.of(System.getProperty(REPORT, "nightly-results.jsonl"));

		try {
			if (FRESH.getAndSet(false)) {
				Files.deleteIfExists(file);
			}

			if (file.toAbsolutePath().getParent() != null) {
				Files.createDirectories(file.toAbsolutePath().getParent());
			}

			Files.writeString(file, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			throw new UncheckedIOException("cannot write the night report " + file, e);
		}
	}

	private static double rounded(double value) {
		return Math.round(value * 1000.0) / 1000.0;
	}

	/**
	 * The rounds of one map, a step a tick: a lane for each manner, side by side (each round takes a pavilion; a round
	 * that finds none waits in its briefing), each lane plays its seeds one after another, so every manner plays the same
	 * layouts.
	 */
	private static final class Night {
		private final GameTestHelper helper;
		private final MinecraftServer server;
		private final InteractionManager interactions;
		private final BotGameTests.Course course;
		private final int seeds;
		private final List<Lane> lanes = new ArrayList<>();
		private long lastTick = -1;
		private boolean over;
		private boolean failed;
		private int won;
		private int played;

		Night(GameTestHelper helper, BotGameTests.Course course, int seeds) {
			this.helper = helper;
			this.server = helper.getLevel().getServer();
			this.interactions = SliceGameTests.interactions(helper);
			this.course = course;
			this.seeds = seeds;

			for (Bot.Style style : Bot.Style.values()) {
				this.lanes.add(new Lane(style));
			}
		}

		void start() {
			// v0.6.3 (Issue #24): not onEachTick — two million timed callbacks (maxTicks) walked every tick took nine
			// tenths of the night's server thread.
			TestTicks.run(this.helper, this::tick, () -> {
				if (!this.over && !this.failed) {
					this.lanes.forEach(Lane::cleanUp);
					throw this.helper.assertionException("the night of " + this.course.trial() + " did not end: " + describe());
				}
			});
		}

		private String describe() {
			return this.lanes.stream().map(Lane::describe).collect(Collectors.joining(" | "));
		}

		private void tick() {
			long tick = this.helper.getTick();

			if (this.over || this.failed || tick == this.lastTick) {
				return;
			}

			this.lastTick = tick;

			try {
				for (Lane lane : this.lanes) {
					lane.step();
				}
			} catch (RuntimeException | Error e) {
				this.failed = true;
				Polnoch.LOGGER.info("The night of {} failed: {} | {}", this.course.trial(), e.getMessage(), describe());
				this.lanes.forEach(Lane::cleanUp);
				throw e;
			}

			if (this.lanes.stream().allMatch(Lane::done)) {
				this.over = true;
				Polnoch.LOGGER.info("The night of {}: {} rounds, {} won", this.course.trial(), this.played, this.won);
				this.helper.succeed();
			}
		}

		/** The rounds of one manner, seed after seed. */
		private final class Lane {
			private final Bot.Style style;
			private int index;
			private Phase phase = Phase.START;
			private Round round;
			private List<ServerPlayer> players = List.of();
			private List<Bot> bots = List.of();
			private String cut = "";

			Lane(Bot.Style style) {
				this.style = style;
			}

			boolean done() {
				return this.index >= Night.this.seeds;
			}

			long seed() {
				return FIRST_SEED + this.index;
			}

			String describe() {
				return this.style.id() + (done() ? " done" : " seed " + seed() + " " + this.phase + " " + this.round + " bots: "
						+ this.bots.stream().map(Bot::describe).collect(Collectors.joining("; ")));
			}

			void step() {
				if (done()) {
					return;
				}

				switch (this.phase) {
					case START -> {
						// Short names (a player name has 16 letters at most): the map's and the manner's first letters.
						String prefix = "nt" + Night.this.course.trial().getPath().replace("white_", "").charAt(0) + this.style.id().charAt(0);
						this.players = IntStream.range(0, BOTS).mapToObj(i -> TestPlayers.join(Night.this.server, prefix + i)).toList();
						this.round = SliceGameTests.start(Night.this.helper, Night.this.course.trial(), this.players,
								RoundOptions.instant(seed()).withEnemies(true));
						this.bots = List.of();
						this.cut = "";
						this.phase = Phase.BRIEFING;
					}
					case BRIEFING -> {
						if (this.round.state() == RoundState.PLAYING) {
							this.bots = this.players.stream().map(player -> new Bot(player, this.round, Night.this.interactions, this.style, true)).toList();
							Night.this.course.planner().plan(this.round, this.bots, Night.this.course);
							this.phase = Phase.PLAYING;
						} else if (this.round.state() == RoundState.CLOSED) {
							throw Night.this.helper.assertionException("the round closed before the play: " + this.round);
						}
					}
					case PLAYING -> {
						if (this.round.outcome() != RoundOutcome.NONE) {
							this.phase = Phase.ENDING;
							return;
						}

						for (Bot bot : this.bots) {
							bot.tick();
						}

						String stuck = stuck();

						if (stuck != null) {
							this.cut = stuck;
							this.round.finish(RoundOutcome.ABORTED);
							this.phase = Phase.ENDING;
						}
					}
					case ENDING -> {
						if (this.round.state() != RoundState.CLOSED) {
							return;
						}

						write();
						this.players.forEach(player -> TestPlayers.leave(Night.this.server, player));
						this.players = List.of();
						this.index++;
						this.phase = Phase.START;
					}
				}
			}

			/** Why the round cannot go on, or null: every bot still in play has given up, or waits for what does not come. */
			private String stuck() {
				List<Bot> playing = this.bots.stream().filter(bot -> !bot.out()).toList();

				if (playing.isEmpty()) {
					// Everyone is out: the round ends by itself.
					return null;
				}

				if (playing.stream().allMatch(bot -> bot.failure() != null || bot.idle() || bot.waitingTicks() > STUCK_TICKS)) {
					return playing.stream().map(bot -> bot.failure() != null ? "gave up: " + bot.failure() : bot.idle() ? "nothing left to do"
							: "waited " + bot.waitingTicks() + " ticks for '" + bot.job() + "' at " + bot.player().blockPosition().toShortString())
							.collect(Collectors.joining("; "));
				}

				return null;
			}

			private void write() {
				TrialResults results = this.round.results().orElseThrow(() -> Night.this.helper.assertionException("no results of " + this.round));
				TickBudget budget = this.round.budget();
				int escaped = (int) results.players().stream().filter(player -> player.role() == PlayerRole.ESCAPED).count();
				JsonObject line = new JsonObject();
				line.addProperty("map", Night.this.course.trial().toString());
				line.addProperty("style", this.style.id());
				line.addProperty("seed", seed());
				line.addProperty("bots", BOTS);
				line.addProperty("outcome", results.outcome().id());
				line.addProperty("cut", this.cut);
				line.addProperty("ticks", results.durationTicks());
				line.addProperty("rating", results.rating().name());
				line.addProperty("stages", results.stagesDone());
				line.addProperty("stages_total", results.stagesTotal());
				line.addProperty("detections", results.detections());
				line.addProperty("escaped", escaped);
				line.addProperty("tripwires", this.round.traps().triggered());
				line.addProperty("doors", this.bots.stream().mapToInt(Bot::doorsOpened).sum());
				line.addProperty("walked", Math.round(this.bots.stream().mapToDouble(Bot::walked).sum()));
				line.addProperty("held_ticks", this.bots.stream().mapToInt(Bot::heldTicks).sum());
				line.addProperty("ways", this.bots.stream().mapToInt(Bot::ways).sum());
				line.addProperty("ways_over_rooms", this.bots.stream().mapToInt(Bot::waysOverRooms).sum());
				JsonArray spotted = new JsonArray();
				List<int[]> places = SPOTTED.remove(this.round);

				if (places != null) {
					synchronized (places) {
						for (int[] at : places) {
							JsonArray cell = new JsonArray();
							cell.add(at[0]);
							cell.add(at[1]);
							cell.add(at[2]);
							spotted.add(cell);
						}
					}
				}

				line.add("spotted_at", spotted);
				line.addProperty("tick_ms", rounded(budget.averageMillis()));
				line.addProperty("tick_ms_p95", rounded(budget.percentileMillis(0.95)));
				line.addProperty("tick_ms_worst", rounded(budget.worstMillis()));
				// v0.6.3: the worst tick without the pause of the garbage collector in it, and the pauses in the ticks.
				line.addProperty("tick_ms_worst_own", rounded(budget.worstOwnMillis()));
				line.addProperty("gc_pause_ms", rounded(budget.pauseMillis()));
				line.addProperty("gc_paused_ticks", budget.pausedTicks());

				for (TickBudget.Work work : TickBudget.Work.values()) {
					String key = work.name().toLowerCase(Locale.ROOT);
					line.addProperty(key, rounded(budget.average(work)));
					line.addProperty(key + "_worst", budget.worst(work));
				}

				// v0.6.3 (Issue #24): the slowest ticks of the round with the parts that took them and their work.
				JsonArray slowest = new JsonArray();

				for (TickBudget.SlowTick slow : budget.slowest()) {
					JsonObject tick = new JsonObject();
					tick.addProperty("tick", slow.tick());
					tick.addProperty("ms", rounded(slow.millis()));
					tick.addProperty("gc_ms", rounded(slow.pauseMillis()));
					JsonObject parts = new JsonObject();
					slow.parts().forEach(parts::addProperty);
					tick.add("parts", parts);
					JsonObject work = new JsonObject();
					slow.work().forEach(work::addProperty);
					tick.add("work", work);
					slowest.add(tick);
				}

				line.add("slow_ticks", slowest);

				append(line.toString());
				Night.this.played++;
				Night.this.won += results.outcome().success() ? 1 : 0;
				Polnoch.LOGGER.info("Night run of {}: {} seed {}, {} bots: {}{} in {}, {} of {} stages, {} escaped, {} detections, {} tripwires set off, "
						+ "{} of {} ways over the room graph; a tick {} ms on average, {} ms for 95 %, {} ms at worst", Night.this.course.trial(),
						this.style.id(), seed(), BOTS, results.outcome().id(), this.cut.isEmpty() ? "" : " (" + this.cut + ")", results.time(),
						results.stagesDone(), results.stagesTotal(), escaped, results.detections(), this.round.traps().triggered(),
						line.get("ways_over_rooms").getAsInt(), line.get("ways").getAsInt(), line.get("tick_ms").getAsDouble(),
						line.get("tick_ms_p95").getAsDouble(), line.get("tick_ms_worst").getAsDouble());
			}

			void cleanUp() {
				if (this.round != null && this.round.outcome() == RoundOutcome.NONE) {
					this.round.finish(RoundOutcome.ABORTED);
				}

				this.players.forEach(player -> TestPlayers.leave(Night.this.server, player));
				this.players = List.of();
			}
		}
	}

	private enum Phase {
		START,
		BRIEFING,
		PLAYING,
		ENDING
	}
}
