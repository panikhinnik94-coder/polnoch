package dev.polnoch.trial;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;
import dev.polnoch.core.TickBudget;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.Noise;
import dev.polnoch.trial.instance.TrialInstance;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The record of a round (stage 22, «запись раунда»): from the start of the play to the results, the server writes what
 * happened into {@code polnoch/records/<date>_<time>_<trial>_<seed>_r<round>.jsonl.gz} in the game folder (the world's
 * host's computer). One JSON object a line, gzipped:
 *
 * <ul>
 *     <li>{@code header} — format, mod and game versions, round, trial, map, seed, when, where the map stands and its
 *     size, the players (each gets a number), the enemies with their routes;</li>
 *     <li>{@code event} — every event of the round's bus ({@link TrialEvent}) but noises, as it comes: tick, kind, id,
 *     player number, place, enemy;</li>
 *     <li>{@code noise} — every noise with its radius and who made it;</li>
 *     <li>{@code pos} — four times a second the places of the players in play (with their role and their hiding spot,
 *     empty when they are not hidden) and of the enemies (with their state and the leaf of their tree);</li>
 *     <li>{@code results} — how it ended, and what its ticks cost (the tick budget).</li>
 * </ul>
 *
 * The host reads the path among the results in the chat. {@code tools/round_report.py} draws a map of the paths and the
 * places of the detections from the file and sums it up. The newest {@value #KEEP} records are kept (the system property
 * {@value #KEEP_PROPERTY} says otherwise: the build's GameTest server keeps them all).
 *
 * <p>v0.6.3 (Issue #24): the server thread only makes the lines; {@link RecordFiles} opens the file, keeps the newest
 * records, gzips and writes them on its own thread, the lines of a tick at a time ({@link #written()}: all of the
 * record is on disk).
 */
final class RoundRecorder {
	/** The version of the format: a change of the lines that breaks a reader raises it. */
	static final int FORMAT = 1;
	/** Places are written every this many ticks: four times a second. */
	static final int SAMPLE_EVERY = 5;
	/** Records kept in the folder; older ones go when a new round starts. */
	static final int KEEP = 100;
	/**
	 * Stage 7: the server GameTests of the build play more rounds than {@link #KEEP}, and CI draws the maps of two of the
	 * first ones (the bot run and the tick budget test in the block): the build sets this property to keep them all.
	 */
	static final String KEEP_PROPERTY = "polnoch.records.keep";
	private static final int KEPT = Math.max(1, Integer.getInteger(KEEP_PROPERTY, KEEP));
	static final String DIRECTORY = "polnoch/records";
	static final String SUFFIX = ".jsonl.gz";
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	private final Round round;
	private final Map<UUID, Integer> players = new LinkedHashMap<>();
	/** Stage 11: the round in two dimensions for the replay of the results screen (kept even when the file is not written). */
	private final ReplayTrack replay;
	/** The lines not yet handed to the writer's thread (the server thread's). */
	private final StringBuilder pending = new StringBuilder();
	private boolean recording;
	private Path file;
	private long noiseSerial;
	/** The open file: only the writer's thread touches it. */
	private Writer writer;
	/** The file could not be opened or written: the record stopped there. */
	private volatile boolean failed;
	/** The record is closed on disk, all of it written. */
	private volatile boolean written;

	RoundRecorder(Round round) {
		this.round = round;
		this.replay = new ReplayTrack(round);
	}

	/** The round in two dimensions (stage 11). */
	ReplayTrack replay() {
		return this.replay;
	}

	/** Where the record lies (since the play began, unless it could not be written). */
	Optional<Path> file() {
		return this.failed ? Optional.empty() : Optional.ofNullable(this.file);
	}

	boolean recording() {
		return this.recording;
	}

	/** v0.6.3: the record is closed and all of it is on disk (it is written off the server thread). */
	boolean written() {
		return this.written;
	}

	// --- Writing -------------------------------------------------------------------------------------------

	/** The play begins: the file opens with its header (on the writer's thread). */
	void start() {
		Path directory = FabricLoader.getInstance().getGameDir().resolve(DIRECTORY);
		String name = TIME.format(LocalDateTime.now()) + "_" + this.round.trialId().getPath().replace('/', '_') + "_" + this.round.seed() + "_r"
				+ this.round.id() + SUFFIX;
		Path target = directory.resolve(name);
		this.file = target;
		this.recording = true;
		this.noiseSerial = this.round.noiseCount();
		RecordFiles.run(() -> open(directory, target));
		write(header());
		flush();
		Polnoch.LOGGER.info("Round #{}: recording into {}", this.round.id(), target.toAbsolutePath().normalize());
	}

	/** The writer's thread: the folder, the newest records kept, the file opened. */
	private void open(Path directory, Path target) {
		try {
			Files.createDirectories(directory);
			prune(directory);
			this.writer = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(target), 1 << 16), 1 << 13),
					StandardCharsets.UTF_8), 1 << 14);
		} catch (IOException e) {
			Polnoch.LOGGER.warn("Round #{}: the round is not recorded, {} cannot be written: {}", this.round.id(), target, e.toString());
			this.writer = null;
			this.failed = true;
		}
	}

	/** The lines of this tick go to the writer's thread. */
	private void flush() {
		if (this.pending.isEmpty()) {
			return;
		}

		String lines = this.pending.toString();
		this.pending.setLength(0);
		RecordFiles.run(() -> writeNow(lines));
	}

	/** The writer's thread: lines into the file. */
	private void writeNow(String lines) {
		if (this.writer == null) {
			return;
		}

		try {
			this.writer.write(lines);
		} catch (IOException e) {
			Polnoch.LOGGER.warn("Round #{}: the record {} stops here: {}", this.round.id(), this.file, e.toString());
			this.failed = true;
			closeNow();
		}
	}

	/** The writer's thread: the file closed. */
	private void closeNow() {
		if (this.writer != null) {
			try {
				this.writer.close();
			} catch (IOException e) {
				Polnoch.LOGGER.warn("Round #{}: the record {} was not closed properly: {}", this.round.id(), this.file, e.toString());
			}

			this.writer = null;
		}

		this.written = true;
	}

	/** Keeps the newest records: the oldest go so that a new one makes {@value #KEEP} (or what {@value #KEEP_PROPERTY} says). */
	private static void prune(Path directory) throws IOException {
		List<Path> records;

		try (Stream<Path> files = Files.list(directory)) {
			records = files.filter(path -> path.getFileName().toString().endsWith(SUFFIX)).sorted().toList();
		}

		for (int i = 0; i <= records.size() - KEPT; i++) {
			Files.deleteIfExists(records.get(i));
		}
	}

	private JsonObject header() {
		Round r = this.round;
		JsonObject header = line("header");
		header.addProperty("format", FORMAT);
		header.addProperty("mod", Polnoch.modVersion());
		header.addProperty("minecraft", Polnoch.minecraftVersion());
		header.addProperty("round", r.id());
		header.addProperty("trial", r.trialId().toString());
		header.addProperty("map", r.map().id().toString());
		header.addProperty("seed", r.seed());
		header.addProperty("started", LocalDateTime.now().toString());
		r.instance().map(TrialInstance::origin).ifPresent(origin -> header.add("origin", point(origin)));
		JsonArray size = new JsonArray();
		size.add(r.map().sizeX());
		size.add(r.map().sizeY());
		size.add(r.map().sizeZ());
		header.add("size", size);
		JsonArray list = new JsonArray();

		for (Participant participant : r.participants()) {
			JsonObject player = new JsonObject();
			player.addProperty("i", index(participant.id()));
			player.addProperty("name", participant.name());
			player.addProperty("uuid", participant.id().toString());
			player.addProperty("role", participant.role().id());
			list.add(player);
		}

		header.add("players", list);
		JsonArray enemies = new JsonArray();

		for (EnemyBrain brain : r.enemies().brains()) {
			JsonObject enemy = new JsonObject();
			enemy.addProperty("id", brain.mob().getId());
			enemy.addProperty("kind", brain.kind().toString());
			JsonArray route = new JsonArray();
			brain.route().forEach(point -> route.add(point(point)));
			enemy.add("route", route);
			enemies.add(enemy);
		}

		header.add("enemies", enemies);
		return header;
	}

	/** An event of the round's bus. Noises come with their radius from the round's log instead. */
	void event(TrialEvent event) {
		if (event.kind() != EventKind.NOISE) {
			this.replay.event(event);
		}

		if (!this.recording || event.kind() == EventKind.NOISE) {
			return;
		}

		JsonObject line = line("event");
		line.addProperty("kind", event.kind().id());
		line.addProperty("id", event.id());
		event.player().ifPresent(player -> line.addProperty("p", index(player)));
		event.pos().ifPresent(pos -> line.add("pos", point(pos)));

		if (event.enemy() >= 0) {
			line.addProperty("e", event.enemy());
		}

		write(line);
	}

	/** One playing tick: the new noises, and four times a second the places of everyone. */
	void tick() {
		this.replay.tick();

		if (!this.recording) {
			for (Noise noise : this.round.noisesSince(this.noiseSerial)) {
				this.replay.noise(noise);
			}

			this.noiseSerial = this.round.noiseCount();
			return;
		}

		for (Noise noise : this.round.noisesSince(this.noiseSerial)) {
			this.replay.noise(noise);
			JsonObject line = new JsonObject();
			line.addProperty("t", noise.tick());
			line.addProperty("type", "noise");
			line.addProperty("kind", noise.kind().id());
			line.addProperty("r", round2(noise.radius()));
			line.add("pos", point(noise.pos()));
			noise.source().ifPresent(player -> line.addProperty("p", index(player)));
			write(line);
		}

		this.noiseSerial = this.round.noiseCount();

		if (this.round.playTicks() % SAMPLE_EVERY != 0) {
			return;
		}

		JsonObject line = line("pos");
		JsonArray players = new JsonArray();

		for (ServerPlayer player : this.round.playersInPlay()) {
			JsonArray entry = new JsonArray();
			entry.add(index(player.getUUID()));
			coordinates(entry, player.position());
			entry.add(this.round.role(player.getUUID()).map(role -> role.id()).orElse(""));
			entry.add(this.round.concealment(player.getUUID()).map(concealment -> concealment.hiding())
					.filter(HidingKind::hidden).map(HidingKind::id).orElse(""));
			players.add(entry);
		}

		line.add("players", players);
		JsonArray enemies = new JsonArray();

		for (EnemyBrain brain : this.round.enemies().brains()) {
			JsonArray entry = new JsonArray();
			entry.add(brain.mob().getId());
			coordinates(entry, brain.mob().position());
			entry.add(brain.state().id());
			entry.add(brain.activeNode().map(node -> node.id()).orElse(""));
			enemies.add(entry);
		}

		line.add("enemies", enemies);
		write(line);
		flush();
	}

	/** The results are counted: their line ends the record, and the file is closed. */
	void finish(TrialResults results) {
		if (!this.recording) {
			return;
		}

		JsonObject line = line("results");
		line.addProperty("outcome", results.outcome().id());
		line.addProperty("rating", results.rating().name());
		line.addProperty("seconds", results.durationTicks() / 20);
		line.add("stages", pair(results.stagesDone(), results.stagesTotal()));
		line.add("tasks", pair(results.tasksDone(), results.tasksTotal()));
		line.addProperty("detections", results.detections());
		line.addProperty("revives", results.revives());
		line.addProperty("cooperative", results.cooperative());
		JsonArray tripwires = new JsonArray();
		tripwires.add(this.round.traps().hung());
		tripwires.add(this.round.traps().triggered());
		tripwires.add(this.round.traps().disarmed());
		line.add("tripwires", tripwires);
		line.add("budget", budget(this.round.budget()));
		write(line);
		close();
	}

	/** The record ends here (the round closes or the server stops); a record without its results says so. */
	void close() {
		if (!this.recording) {
			return;
		}

		flush();
		this.recording = false;
		RecordFiles.run(this::closeNow);
	}

	private static JsonObject budget(TickBudget budget) {
		JsonObject json = new JsonObject();
		json.addProperty("ticks", budget.ticks());
		json.addProperty("average_ms", Math.round(budget.averageMillis() * 1000.0) / 1000.0);
		json.addProperty("worst_ms", Math.round(budget.worstMillis() * 1000.0) / 1000.0);
		// v0.6.3: without the pause of the garbage collector in it; the pauses that fell into the ticks.
		json.addProperty("worst_own_ms", Math.round(budget.worstOwnMillis() * 1000.0) / 1000.0);
		json.addProperty("gc_pause_ms", Math.round(budget.pauseMillis() * 1000.0) / 1000.0);

		for (TickBudget.Work work : TickBudget.Work.values()) {
			JsonArray values = new JsonArray();
			values.add(round2(budget.average(work)));
			values.add(budget.worst(work));
			json.add(work.name().toLowerCase(Locale.ROOT), values);
		}

		// v0.6.3: the slowest ticks with what took them.
		JsonArray slowest = new JsonArray();

		for (TickBudget.SlowTick slow : budget.slowest()) {
			JsonObject tick = new JsonObject();
			tick.addProperty("tick", slow.tick());
			tick.addProperty("ms", Math.round(slow.millis() * 1000.0) / 1000.0);
			tick.addProperty("gc_ms", Math.round(slow.pauseMillis() * 1000.0) / 1000.0);
			JsonObject parts = new JsonObject();
			slow.parts().forEach(parts::addProperty);
			tick.add("parts", parts);
			JsonObject work = new JsonObject();
			slow.work().forEach(work::addProperty);
			tick.add("work", work);
			slowest.add(tick);
		}

		json.add("slowest", slowest);
		return json;
	}

	private void write(JsonObject line) {
		this.pending.append(line).append('\n');
	}

	// --- Pieces of lines ----------------------------------------------------------------------------------------

	private JsonObject line(String type) {
		JsonObject line = new JsonObject();
		line.addProperty("t", this.round.playTicks());
		line.addProperty("type", type);
		return line;
	}

	/** The number of a player in the record (in the order they were first met). */
	private int index(UUID player) {
		return this.players.computeIfAbsent(player, key -> this.players.size());
	}

	private static JsonArray point(Vec3 pos) {
		JsonArray point = new JsonArray();
		coordinates(point, pos);
		return point;
	}

	private static JsonArray point(BlockPos pos) {
		JsonArray point = new JsonArray();
		point.add(pos.getX());
		point.add(pos.getY());
		point.add(pos.getZ());
		return point;
	}

	private static void coordinates(JsonArray into, Vec3 pos) {
		into.add(round2(pos.x));
		into.add(round2(pos.y));
		into.add(round2(pos.z));
	}

	private static JsonArray pair(int done, int total) {
		JsonArray pair = new JsonArray();
		pair.add(done);
		pair.add(total);
		return pair;
	}

	private static double round2(double value) {
		return Math.round(value * 100.0) / 100.0;
	}
}
