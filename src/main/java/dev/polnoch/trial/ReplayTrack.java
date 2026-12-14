package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.stealth.Noise;
import dev.polnoch.trial.instance.TrialInstance;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The round in two dimensions (stage 11), for the 2D replay of the results screen: while the round plays, the record
 * ({@link RoundRecorder}) hands it the places of everyone a second and the events of the bus; when the results are
 * counted it makes {@link ReplayPayload} — the plan of the map from above (a layer for every floor the round was played
 * on, from the map's own blocks), the paths, the marks, the best moment and what every player did.
 *
 * <p>It keeps everything in memory (an hour of a round with four players and twenty enemies is under a megabyte) and
 * thins the frames to {@link ReplayPayload#MAX_FRAMES} when it sends them. The best moment is the most dramatic thing
 * that happened, by a fixed order: broke free from a grab, helped up while an enemy hunted, helped up, a module used
 * while hunted, got out of the pavilion, the last task.
 */
final class ReplayTrack {
	/** A frame every this many ticks: a second. */
	static final int EVERY = 20;
	/** A floor holds at least this share of the samples (and three of them). */
	private static final double LEVEL_SHARE = 0.02;
	/** Heights within this many blocks are one floor (stairs, slabs). */
	private static final int LEVEL_MERGE = 2;
	/** «While an enemy hunted»: an enemy chased somebody within this many frames of it. */
	private static final int HUNT_WINDOW = 10;

	private final Round round;
	private final Map<UUID, Integer> players = new LinkedHashMap<>();
	private final Map<Integer, Integer> enemies = new HashMap<>();
	private final List<Integer> kinds = new ArrayList<>();
	private final List<String> names = new ArrayList<>();
	/** A track's samples, a long a frame: see {@link #sample}. */
	private final List<long[]> samples = new ArrayList<>();
	private final List<Event> events = new ArrayList<>();
	private final Map<UUID, Integer> noises = new HashMap<>();
	/** Frames in which some enemy hunted somebody. */
	private final List<Integer> huntFrames = new ArrayList<>();
	private int frames;

	ReplayTrack(Round round) {
		this.round = round;
	}

	private record Event(int frame, int kind, int track, Vec3 at, String id, int enemy) {
	}

	/** A frame of everyone, if this tick starts one. */
	void tick() {
		int tick = this.round.playTicks();

		if (tick % EVERY != 0) {
			return;
		}

		int frame = tick / EVERY;
		Optional<BlockPos> origin = this.round.instance().map(TrialInstance::origin);

		if (origin.isEmpty()) {
			return;
		}

		for (ServerPlayer player : this.round.playersInPlay()) {
			int track = playerTrack(player.getUUID(), player.getName().getString());
			PlayerRole role = this.round.role(player.getUUID()).orElse(PlayerRole.INTACT);
			boolean hidden = this.round.concealment(player.getUUID()).map(c -> c.hiding().hidden()).orElse(false);
			put(track, frame, local(player.position(), origin.get()), role.ordinal() + (hidden ? 16 : 0));
		}

		boolean hunting = false;

		for (EnemyBrain brain : this.round.enemies().brains()) {
			int track = this.enemies.computeIfAbsent(brain.mob().getId(), id -> newTrack(ReplayPayload.ENEMY, brain.definition().name()));
			put(track, frame, local(brain.mob().position(), origin.get()), brain.state().ordinal());
			hunting |= brain.state().hunting();
		}

		if (hunting) {
			this.huntFrames.add(frame);
		}

		this.frames = Math.max(this.frames, frame + 1);
	}

	/** The noises of this tick: the ones a player made count for them. */
	void noise(Noise noise) {
		noise.source().ifPresent(player -> this.noises.merge(player, 1, Integer::sum));
	}

	/** An event of the round's bus: what the replay marks. */
	void event(TrialEvent event) {
		int kind = switch (event.kind()) {
			case DETECTED -> ReplayPayload.SPOTTED;
			case GRABBED -> ReplayPayload.GRABBED;
			case BROKE_FREE -> ReplayPayload.BROKE_FREE;
			case HIT -> ReplayPayload.HIT;
			case REVIVED -> ReplayPayload.REVIVED;
			case TASK_COMPLETED -> ReplayPayload.TASK;
			case STAGE_COMPLETED -> ReplayPayload.STAGE;
			case TRAP -> ReplayPayload.TRAP;
			case MODULE_USED -> ReplayPayload.MODULE;
			case POWER_ON, POWER_OFF -> ReplayPayload.POWER;
			case ROLE_CHANGED -> event.id().equals(PlayerRole.DOWNED.id()) ? ReplayPayload.DOWNED
					: event.id().equals(PlayerRole.ESCAPED.id()) ? ReplayPayload.ESCAPED
					: event.id().equals(PlayerRole.OUT.id()) ? ReplayPayload.OUT : -1;
			default -> -1;
		};

		// The last one out ends the play: their way out may come in the same tick as the finale.
		if (kind < 0 || this.round.state() != RoundState.PLAYING && this.round.state() != RoundState.FINALE) {
			return;
		}

		// A player who has no frame yet (the first second of the play) gets a track now: the event is theirs.
		int track = event.player().map(id -> this.players.containsKey(id) ? this.players.get(id)
				: this.round.participant(id).map(participant -> playerTrack(id, participant.name())).orElse(-1)).orElse(-1);
		Vec3 at = event.pos().orElse(null);
		this.events.add(new Event(this.round.playTicks() / EVERY, kind, track, at, event.id(), event.enemy()));
	}

	private int playerTrack(UUID player, String name) {
		return this.players.computeIfAbsent(player, id -> newTrack(ReplayPayload.PLAYER, name));
	}

	private int newTrack(int kind, String name) {
		this.kinds.add(kind);
		this.names.add(name);
		this.samples.add(new long[64]);
		return this.kinds.size() - 1;
	}

	/**
	 * A sample: x and z in half blocks (10 bits each), the state (5 bits), «present» (bit 25), the height of the feet in
	 * tenths of a block plus 32768 (bits 32–47).
	 */
	private void put(int track, int frame, Vec3 local, int state) {
		long[] array = this.samples.get(track);

		if (frame >= array.length) {
			array = Arrays.copyOf(array, Math.max(frame + 1, array.length * 2));
			this.samples.set(track, array);
		}

		long halfX = Math.clamp(Math.round(local.x * 2.0), 0, ReplayPayload.MAX_SIZE);
		long halfZ = Math.clamp(Math.round(local.z * 2.0), 0, ReplayPayload.MAX_SIZE);
		long tenths = Math.clamp(Math.round(local.y * 10.0) + 32768L, 0L, 65535L);
		array[frame] = halfX | halfZ << 10 | (long) (state & 31) << 20 | 1L << 25 | tenths << 32;
	}

	private static Vec3 local(Vec3 world, BlockPos origin) {
		return world.subtract(origin.getX(), origin.getY(), origin.getZ());
	}

	private static boolean present(long sample) {
		return (sample >>> 25 & 1L) != 0;
	}

	private static double feet(long sample) {
		return ((sample >>> 32 & 0xFFFFL) - 32768L) / 10.0;
	}

	// --- The payload -------------------------------------------------------------------------------------------------------

	/** Everything the results screen of {@code viewer} needs (the same for everybody but «which track is mine»). */
	ReplayPayload build(UUID viewer) {
		MapTemplate map = this.round.map();
		int sizeX = Math.min(ReplayPayload.MAX_SIZE, map.sizeX());
		int sizeZ = Math.min(ReplayPayload.MAX_SIZE, map.sizeZ());
		List<Integer> floors = floors(map);
		int thin = Math.max(1, (this.frames + ReplayPayload.MAX_FRAMES - 1) / ReplayPayload.MAX_FRAMES);
		int count = (this.frames + thin - 1) / thin;
		List<ReplayPayload.Level> levels = new ArrayList<>();

		for (int y : floors) {
			levels.add(new ReplayPayload.Level(y, plan(map, y, sizeX, sizeZ)));
		}

		List<ReplayPayload.Track> tracks = new ArrayList<>();
		Map<Integer, Integer> order = new LinkedHashMap<>();

		// Players first, in the order the record met them; then the enemies.
		for (int kind : new int[] {ReplayPayload.PLAYER, ReplayPayload.ENEMY}) {
			for (int track = 0; track < this.kinds.size() && tracks.size() < ReplayPayload.MAX_TRACKS; track++) {
				if (this.kinds.get(track) != kind) {
					continue;
				}

				long[] array = this.samples.get(track);
				int[] packed = new int[count];

				for (int f = 0; f < count; f++) {
					int at = f * thin;
					long sample = at < array.length ? array[at] : 0L;

					if (present(sample)) {
						packed[f] = ReplayPayload.frame(true, (int) (sample & 1023L), (int) (sample >>> 10 & 1023L), nearest(floors, feet(sample)),
								(int) (sample >>> 20 & 31L));
					}
				}

				order.put(track, tracks.size());
				tracks.add(new ReplayPayload.Track(kind, this.names.get(track), packed, kind == ReplayPayload.PLAYER ? stats(track, array) : new int[0]));
			}
		}

		List<ReplayPayload.Mark> marks = new ArrayList<>();

		for (Event event : this.events) {
			if (marks.size() >= ReplayPayload.MAX_MARKS) {
				break;
			}

			int track = event.track() >= 0 ? order.getOrDefault(event.track(), -1) : -1;
			int frame = Math.min(Math.max(0, count - 1), Math.max(0, event.frame() / thin));
			Vec3 at = where(event);

			// What happened nowhere in particular (a stage done, the power) is a mark of the timeline only.
			if (at == null) {
				marks.add(new ReplayPayload.Mark(frame, event.kind(), track, 0, 0, ReplayPayload.Mark.NOWHERE));
				continue;
			}

			marks.add(new ReplayPayload.Mark(frame, event.kind(), track, (int) Math.clamp(Math.round(at.x * 2.0), 0, ReplayPayload.MAX_SIZE),
					(int) Math.clamp(Math.round(at.z * 2.0), 0, ReplayPayload.MAX_SIZE), nearest(floors, at.y)));
		}

		Optional<ReplayPayload.Moment> moment = moment().map(best -> new ReplayPayload.Moment(Math.min(count - 1, Math.max(0, best.event().frame() / thin)),
				order.getOrDefault(best.event().track(), -1), best.key(), best.enemy()));
		int self = Optional.ofNullable(this.players.get(viewer)).map(track -> order.getOrDefault(track, -1)).orElse(-1);
		return new ReplayPayload(EVERY * thin, Math.max(count, 0), sizeX, sizeZ, List.copyOf(levels), List.copyOf(tracks), List.copyOf(marks), moment, self);
	}

	/** Where an event happened, in map coordinates: its own place, or where its player was at that frame. */
	private Vec3 where(Event event) {
		Optional<BlockPos> origin = this.round.instance().map(TrialInstance::origin);

		if (event.at() != null && origin.isPresent()) {
			return local(event.at(), origin.get());
		}

		if (event.track() < 0) {
			return null;
		}

		long[] array = this.samples.get(event.track());

		for (int f = Math.min(event.frame(), array.length - 1); f >= 0; f--) {
			if (present(array[f])) {
				return new Vec3((array[f] & 1023L) / 2.0, feet(array[f]), (array[f] >>> 10 & 1023L) / 2.0);
			}
		}

		return null;
	}

	/** A player's numbers: blocks walked, seconds hidden, noises, spotted, helped teammates up, broke free, tasks. */
	private int[] stats(int track, long[] array) {
		double walked = 0.0;
		int hidden = 0;
		long last = 0L;

		for (int f = 0; f < Math.min(this.frames, array.length); f++) {
			long sample = array[f];

			if (!present(sample)) {
				last = 0L;
				continue;
			}

			if ((sample >>> 20 & 31L) >= 16) {
				hidden++;
			}

			if (present(last)) {
				double dx = ((sample & 1023L) - (last & 1023L)) / 2.0;
				double dz = ((sample >>> 10 & 1023L) - (last >>> 10 & 1023L)) / 2.0;
				walked += Math.sqrt(dx * dx + dz * dz);
			}

			last = sample;
		}

		UUID player = this.players.entrySet().stream().filter(entry -> entry.getValue() == track).map(Map.Entry::getKey).findFirst().orElse(null);
		int spotted = (int) this.events.stream().filter(e -> e.track() == track && e.kind() == ReplayPayload.SPOTTED).count();
		int freed = (int) this.events.stream().filter(e -> e.track() == track && e.kind() == ReplayPayload.BROKE_FREE).count();
		int revives = 0;
		int tasks = 0;

		for (Participant participant : this.round.participants()) {
			if (participant.id().equals(player)) {
				revives = participant.revives();
				tasks = participant.tasks();
			}
		}

		int[] stats = new int[ReplayPayload.Track.STATS];
		stats[ReplayPayload.Track.STAT_DISTANCE] = (int) Math.round(walked);
		stats[ReplayPayload.Track.STAT_HIDDEN] = hidden * EVERY / 20;
		stats[ReplayPayload.Track.STAT_NOISES] = player == null ? 0 : this.noises.getOrDefault(player, 0);
		stats[ReplayPayload.Track.STAT_SPOTTED] = spotted;
		stats[ReplayPayload.Track.STAT_REVIVED] = revives;
		stats[ReplayPayload.Track.STAT_FREED] = freed;
		stats[ReplayPayload.Track.STAT_TASKS] = tasks;
		return stats;
	}

	// --- The floors and the plan ------------------------------------------------------------------------------------------

	/**
	 * The heights of the floors the round was played on: the heights of feet that hold at least {@link #LEVEL_SHARE} of
	 * the samples (stairs and slabs within {@link #LEVEL_MERGE} blocks go with the floor), lowest first; the map's first
	 * spawn when nobody played.
	 */
	List<Integer> floors(MapTemplate map) {
		TreeMap<Integer, Integer> heights = new TreeMap<>();
		int total = 0;

		for (long[] array : this.samples) {
			for (int f = 0; f < Math.min(this.frames, array.length); f++) {
				if (present(array[f])) {
					heights.merge((int) Math.floor(feet(array[f]) + 0.25), 1, Integer::sum);
					total++;
				}
			}
		}

		List<Integer> chosen = new ArrayList<>();
		int least = Math.max(3, (int) Math.ceil(total * LEVEL_SHARE));
		heights.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).forEach(entry -> {
			boolean near = chosen.stream().anyMatch(y -> Math.abs(y - entry.getKey()) <= LEVEL_MERGE);

			if (entry.getValue() >= least && !near && chosen.size() < ReplayPayload.MAX_LEVELS) {
				chosen.add(entry.getKey());
			}
		});

		if (chosen.isEmpty()) {
			chosen.add(map.spawns().isEmpty() ? 1 : map.spawns().getFirst().pos().getY());
		}

		chosen.sort(Integer::compare);
		return chosen;
	}

	private static int nearest(List<Integer> floors, double y) {
		int best = 0;
		double distance = Double.MAX_VALUE;

		for (int i = 0; i < floors.size(); i++) {
			double d = Math.abs(floors.get(i) - y);

			if (d < distance) {
				distance = d;
				best = i;
			}
		}

		return best;
	}

	/**
	 * The plan of a floor whose feet stand at {@code y}, from the map's blocks: a wall where both the feet and the head
	 * are blocked, a door where a door stands, floor where something holds the feet up, nothing elsewhere.
	 */
	static byte[] plan(MapTemplate map, int y, int sizeX, int sizeZ) {
		byte[] cells = new byte[(sizeX * sizeZ + 3) / 4];

		for (int z = 0; z < sizeZ; z++) {
			for (int x = 0; x < sizeX; x++) {
				BlockState feet = map.getState(x, y, z);
				BlockState head = map.getState(x, y + 1, z);
				int cell;

				if (feet.getBlock() instanceof DoorBlock || head.getBlock() instanceof DoorBlock) {
					cell = ReplayPayload.DOOR;
				} else if (solid(feet) && solid(head)) {
					cell = ReplayPayload.WALL;
				} else if (solid(map.getState(x, y - 1, z)) || solid(feet)) {
					cell = ReplayPayload.FLOOR;
				} else {
					cell = ReplayPayload.VOID;
				}

				int index = z * sizeX + x;
				cells[index >> 2] |= (byte) (cell << ((index & 3) * 2));
			}
		}

		return cells;
	}

	private static boolean solid(BlockState state) {
		return !state.isAir() && !state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
	}

	// --- The best moment -----------------------------------------------------------------------------------------------------

	private record Best(Event event, String key, String enemy) {
	}

	/** The most dramatic thing a player did, by the order of the class comment; empty for a quiet round. */
	private Optional<Best> moment() {
		Best best = null;
		int bestScore = 0;
		int lastTask = -1;

		for (Event event : this.events) {
			if (event.kind() == ReplayPayload.TASK) {
				lastTask = Math.max(lastTask, event.frame());
			}
		}

		for (Event event : this.events) {
			if (event.track() < 0) {
				continue;
			}

			boolean hunted = this.huntFrames.stream().anyMatch(frame -> Math.abs(frame - event.frame()) <= HUNT_WINDOW);
			int score = 0;
			String key = "";
			String enemy = "";

			switch (event.kind()) {
				case ReplayPayload.BROKE_FREE -> {
					score = 100;
					key = "screen.polnoch.results.moment.broke_free";
					enemy = enemyName(event.enemy());
				}
				case ReplayPayload.REVIVED -> {
					score = hunted ? 90 : 70;
					key = event.id().equals("self") ? "screen.polnoch.results.moment.got_up"
							: hunted ? "screen.polnoch.results.moment.revived_hunted" : "screen.polnoch.results.moment.revived";
				}
				case ReplayPayload.MODULE -> {
					score = hunted ? 80 : 0;
					key = "screen.polnoch.results.moment.module";
				}
				case ReplayPayload.ESCAPED -> {
					score = 60;
					key = "screen.polnoch.results.moment.escaped";
				}
				case ReplayPayload.TASK -> {
					score = event.frame() == lastTask ? 50 : 0;
					key = "screen.polnoch.results.moment.last_task";
				}
				default -> {
				}
			}

			// A later moment of the same weight wins: the end of a round is remembered.
			if (score > 0 && score >= bestScore) {
				best = new Best(event, key, enemy);
				bestScore = score;
			}
		}

		return Optional.ofNullable(best);
	}

	private String enemyName(int entity) {
		for (EnemyBrain brain : this.round.enemies().brains()) {
			if (brain.mob().getId() == entity) {
				return brain.definition().name();
			}
		}

		return "";
	}

	int frames() {
		return this.frames;
	}
}
