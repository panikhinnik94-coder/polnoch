package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 11): the round in two dimensions, for the 2D replay of the results screen — the plan of the map
 * seen from above (a layer for every floor the round was played on), the paths of the players and the enemies a frame a
 * second or so, the marks of what happened (spotted, grabbed, down, helped up, tasks, traps…), the best moment of the
 * round and what every player did. Built from the round's record when the results are counted
 * ({@code trial.ReplayTrack}); sent once, after the results.
 *
 * @param step    game ticks between two frames
 * @param frames  how many frames every track has
 * @param sizeX   the map's size along x (the plan's width)
 * @param sizeZ   the map's size along z (the plan's height)
 * @param levels  the floors, lowest first
 * @param tracks  the players (first) and the enemies
 * @param marks   what happened where, in the order it happened
 * @param moment  the best moment of the round, if there was one
 * @param self    the track of the player who receives it, −1 for none
 */
public record ReplayPayload(int step, int frames, int sizeX, int sizeZ, List<Level> levels, List<Track> tracks, List<Mark> marks,
		Optional<Moment> moment, int self) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ReplayPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("replay"));
	public static final int MAX_FRAMES = 1200;
	public static final int MAX_TRACKS = 32;
	public static final int MAX_LEVELS = 8;
	public static final int MAX_MARKS = 512;
	/** The plan holds at most this many points along each side. */
	public static final int MAX_SIZE = 1023;

	/** A cell of the plan: nothing, floor, wall, door. */
	public static final int VOID = 0;
	public static final int FLOOR = 1;
	public static final int WALL = 2;
	public static final int DOOR = 3;

	public static final int PLAYER = 0;
	public static final int ENEMY = 1;

	/** Kinds of marks. */
	public static final int SPOTTED = 0;
	public static final int GRABBED = 1;
	public static final int BROKE_FREE = 2;
	public static final int HIT = 3;
	public static final int DOWNED = 4;
	public static final int REVIVED = 5;
	public static final int TASK = 6;
	public static final int STAGE = 7;
	public static final int TRAP = 8;
	public static final int MODULE = 9;
	public static final int POWER = 10;
	public static final int ESCAPED = 11;
	public static final int OUT = 12;
	public static final int MARK_KINDS = 13;

	public static final StreamCodec<ByteBuf, ReplayPayload> STREAM_CODEC = StreamCodec.of(ReplayPayload::write, ReplayPayload::read);

	/**
	 * A floor of the plan.
	 *
	 * @param y     the height of the feet on it (map coordinates)
	 * @param cells the plan of the floor, two bits a point ({@link #VOID}, {@link #FLOOR}, {@link #WALL}, {@link #DOOR}),
	 *              z after z, x after x within one z
	 */
	public record Level(int y, byte[] cells) {
		public int cell(int x, int z, int sizeX) {
			int index = z * sizeX + x;
			int at = index >> 2;
			return at < 0 || at >= this.cells.length ? VOID : (this.cells[at] >> ((index & 3) * 2)) & 3;
		}
	}

	/**
	 * Somebody's path.
	 *
	 * @param kind   {@link #PLAYER} or {@link #ENEMY}
	 * @param name   a player's name, or the lang key of an enemy's name
	 * @param frames a frame each: {@link #frame} packs where they were, on which floor and in what state
	 * @param stats  a player's numbers: blocks walked, seconds hidden, noises, times spotted, times helped up, grabs broken
	 *               free from, tasks; empty for an enemy
	 */
	public record Track(int kind, String name, int[] frames, int[] stats) {
		public static final int STAT_DISTANCE = 0;
		public static final int STAT_HIDDEN = 1;
		public static final int STAT_NOISES = 2;
		public static final int STAT_SPOTTED = 3;
		public static final int STAT_REVIVED = 4;
		public static final int STAT_FREED = 5;
		public static final int STAT_TASKS = 6;
		public static final int STATS = 7;

		public int stat(int which) {
			return which < this.stats.length ? this.stats[which] : 0;
		}
	}

	/**
	 * A frame of a track: present or not; x and z in half blocks (0–1023); the floor (0–7); a state (0–31: a player's role
	 * and +16 when hidden, an enemy's state).
	 */
	public static int frame(boolean present, int halfX, int halfZ, int level, int state) {
		if (!present) {
			return 0;
		}

		return 1 << 28 | (state & 31) << 23 | (level & 7) << 20 | (Math.clamp(halfZ, 0, MAX_SIZE) & 1023) << 10 | (Math.clamp(halfX, 0, MAX_SIZE) & 1023);
	}

	public static boolean present(int frame) {
		return (frame >>> 28 & 1) != 0;
	}

	public static float x(int frame) {
		return (frame & 1023) / 2.0F;
	}

	public static float z(int frame) {
		return (frame >>> 10 & 1023) / 2.0F;
	}

	public static int level(int frame) {
		return frame >>> 20 & 7;
	}

	public static int state(int frame) {
		return frame >>> 23 & 31;
	}

	/**
	 * Something that happened.
	 *
	 * @param frame the frame it happened at
	 * @param kind  {@link #SPOTTED}, {@link #GRABBED}… ({@link #MARK_KINDS} kinds)
	 * @param track whose it was (a player's track), −1 for nobody's
	 * @param x     where, half blocks
	 * @param z     where, half blocks
	 * @param level on which floor, {@link #NOWHERE} for something that happened nowhere in particular (a stage done, the
	 *              power): a mark of the timeline only
	 */
	public record Mark(int frame, int kind, int track, int x, int z, int level) {
		public static final int NOWHERE = -1;

		public boolean placed() {
			return this.level >= 0;
		}
	}

	/**
	 * The best moment of the round.
	 *
	 * @param frame when
	 * @param track whose (a player's track)
	 * @param key   the lang key of what happened; its argument is the player's name, the second (if any) an enemy's name
	 * @param enemy the lang key of the enemy's name ("" for none)
	 */
	public record Moment(int frame, int track, String key, String enemy) {
	}

	private static void write(ByteBuf buf, ReplayPayload payload) {
		ByteBufCodecs.VAR_INT.encode(buf, payload.step);
		int frames = Math.min(MAX_FRAMES, payload.frames);
		ByteBufCodecs.VAR_INT.encode(buf, frames);
		ByteBufCodecs.VAR_INT.encode(buf, payload.sizeX);
		ByteBufCodecs.VAR_INT.encode(buf, payload.sizeZ);
		int levels = Math.min(MAX_LEVELS, payload.levels.size());
		ByteBufCodecs.VAR_INT.encode(buf, levels);

		for (int i = 0; i < levels; i++) {
			Level level = payload.levels.get(i);
			ByteBufCodecs.VAR_INT.encode(buf, level.y());
			ByteBufCodecs.VAR_INT.encode(buf, level.cells().length);
			buf.writeBytes(level.cells());
		}

		int tracks = Math.min(MAX_TRACKS, payload.tracks.size());
		ByteBufCodecs.VAR_INT.encode(buf, tracks);

		for (int i = 0; i < tracks; i++) {
			Track track = payload.tracks.get(i);
			ByteBufCodecs.VAR_INT.encode(buf, track.kind());
			ByteBufCodecs.STRING_UTF8.encode(buf, track.name());

			for (int f = 0; f < frames; f++) {
				ByteBufCodecs.VAR_INT.encode(buf, f < track.frames().length ? track.frames()[f] : 0);
			}

			ByteBufCodecs.VAR_INT.encode(buf, track.stats().length);

			for (int stat : track.stats()) {
				ByteBufCodecs.VAR_INT.encode(buf, stat);
			}
		}

		int marks = Math.min(MAX_MARKS, payload.marks.size());
		ByteBufCodecs.VAR_INT.encode(buf, marks);

		for (int i = 0; i < marks; i++) {
			Mark mark = payload.marks.get(i);
			ByteBufCodecs.VAR_INT.encode(buf, mark.frame());
			ByteBufCodecs.VAR_INT.encode(buf, mark.kind());
			ByteBufCodecs.VAR_INT.encode(buf, mark.track() + 1);
			ByteBufCodecs.VAR_INT.encode(buf, mark.x());
			ByteBufCodecs.VAR_INT.encode(buf, mark.z());
			ByteBufCodecs.VAR_INT.encode(buf, mark.level());
		}

		ByteBufCodecs.BOOL.encode(buf, payload.moment.isPresent());
		payload.moment.ifPresent(moment -> {
			ByteBufCodecs.VAR_INT.encode(buf, moment.frame());
			ByteBufCodecs.VAR_INT.encode(buf, moment.track() + 1);
			ByteBufCodecs.STRING_UTF8.encode(buf, moment.key());
			ByteBufCodecs.STRING_UTF8.encode(buf, moment.enemy());
		});
		ByteBufCodecs.VAR_INT.encode(buf, payload.self + 1);
	}

	private static ReplayPayload read(ByteBuf buf) {
		int step = ByteBufCodecs.VAR_INT.decode(buf);
		int frames = Math.min(MAX_FRAMES, ByteBufCodecs.VAR_INT.decode(buf));
		int sizeX = ByteBufCodecs.VAR_INT.decode(buf);
		int sizeZ = ByteBufCodecs.VAR_INT.decode(buf);
		int levelCount = Math.min(MAX_LEVELS, ByteBufCodecs.VAR_INT.decode(buf));
		List<Level> levels = new ArrayList<>(levelCount);

		for (int i = 0; i < levelCount; i++) {
			int y = ByteBufCodecs.VAR_INT.decode(buf);
			int length = ByteBufCodecs.VAR_INT.decode(buf);

			if (length < 0 || length > buf.readableBytes()) {
				throw new IllegalArgumentException("replay plan of " + length + " bytes, " + buf.readableBytes() + " left");
			}

			byte[] cells = new byte[length];
			buf.readBytes(cells);
			levels.add(new Level(y, cells));
		}

		int trackCount = Math.min(MAX_TRACKS, ByteBufCodecs.VAR_INT.decode(buf));
		List<Track> tracks = new ArrayList<>(trackCount);

		for (int i = 0; i < trackCount; i++) {
			int kind = ByteBufCodecs.VAR_INT.decode(buf);
			String name = ByteBufCodecs.STRING_UTF8.decode(buf);
			int[] track = new int[frames];

			for (int f = 0; f < frames; f++) {
				track[f] = ByteBufCodecs.VAR_INT.decode(buf);
			}

			int statCount = Math.min(16, ByteBufCodecs.VAR_INT.decode(buf));
			int[] stats = new int[statCount];

			for (int s = 0; s < statCount; s++) {
				stats[s] = ByteBufCodecs.VAR_INT.decode(buf);
			}

			tracks.add(new Track(kind, name, track, stats));
		}

		int markCount = Math.min(MAX_MARKS, ByteBufCodecs.VAR_INT.decode(buf));
		List<Mark> marks = new ArrayList<>(markCount);

		for (int i = 0; i < markCount; i++) {
			marks.add(new Mark(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf) - 1,
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));
		}

		Optional<Moment> moment = Optional.empty();

		if (ByteBufCodecs.BOOL.decode(buf)) {
			moment = Optional.of(new Moment(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf) - 1, ByteBufCodecs.STRING_UTF8.decode(buf),
					ByteBufCodecs.STRING_UTF8.decode(buf)));
		}

		int self = ByteBufCodecs.VAR_INT.decode(buf) - 1;
		return new ReplayPayload(step, frames, sizeX, sizeZ, List.copyOf(levels), List.copyOf(tracks), List.copyOf(marks), moment, self);
	}

	/** The same replay as another player receives it. */
	public ReplayPayload forViewer(int track) {
		return new ReplayPayload(this.step, this.frames, this.sizeX, this.sizeZ, this.levels, this.tracks, this.marks, this.moment, track);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
