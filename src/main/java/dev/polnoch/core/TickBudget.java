package dev.polnoch.core;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What the ticks of a round cost (stage 22, «бюджет работы за тик»): rays of sight and of light, cells the way finders
 * expanded, cells the sound of noises filled, and how long each part of the round worked. The parts count into it as they
 * work; the round closes each playing tick. Kept since the play began: the total and the worst tick of each count, the
 * time of the whole tick and of each part. The tick budget test reads it and fails above its limits; the round prints it
 * into the log when the play ends. Since stage 12 the times of the ticks are kept in steps of a quarter of a millisecond as
 * well, for the share of ticks under a limit (the roadmap: a tick of 15 ms at most with 4 players and 10 enemies).
 */
public final class TickBudget {
	/** What is counted. */
	public enum Work {
		/** A ray of an enemy's sight to a player ({@code Senses.lineOfSight}). */
		SIGHT_RAYS("sight rays"),
		/** A ray from a light source to a place it may light ({@code LightField}). */
		LIGHT_RAYS("light rays"),
		/** A cell expanded by an enemy's way finder ({@code EnemyPaths}). */
		PATH_CELLS("path cells"),
		/** A block the sound of a noise reached ({@code SoundField}); since stage 12 also a portal or a block of a ray ({@code RoomSound}). */
		SOUND_CELLS("sound cells");

		private final String label;

		Work(String label) {
			this.label = label;
		}

		public String label() {
			return this.label;
		}
	}

	private final long[] now = new long[Work.values().length];
	private final long[] total = new long[Work.values().length];
	private final long[] worst = new long[Work.values().length];
	private final Map<String, long[]> parts = new LinkedHashMap<>();
	private long ticks;
	private long totalNanos;
	private long worstNanos;
	/** Ticks by their time: step {@value #STEP_NANOS} ns, the last step holds everything longer. */
	private final long[] histogram = new long[STEPS];
	private static final long STEP_NANOS = 250_000L;
	private static final int STEPS = 401;

	/** Counts {@code amount} of work in the current tick. */
	public void add(Work work, long amount) {
		this.now[work.ordinal()] += amount;
	}

	/** A part of the round worked {@code nanos} in this tick. */
	public void part(String name, long nanos) {
		long[] part = this.parts.computeIfAbsent(name, key -> new long[3]);
		part[0] += nanos;
		part[1] = Math.max(part[1], nanos);
	}

	/** The playing tick is over: it took {@code nanos} in all. */
	public void endTick(long nanos) {
		this.ticks++;
		this.totalNanos += nanos;
		this.worstNanos = Math.max(this.worstNanos, nanos);
		this.histogram[(int) Math.min(STEPS - 1, Math.max(0, nanos / STEP_NANOS))]++;

		for (Work work : Work.values()) {
			int i = work.ordinal();
			this.total[i] += this.now[i];
			this.worst[i] = Math.max(this.worst[i], this.now[i]);
		}

		Arrays.fill(this.now, 0L);
	}

	/** Playing ticks counted. */
	public long ticks() {
		return this.ticks;
	}

	/** The work of the current (unfinished) tick so far. */
	public long now(Work work) {
		return this.now[work.ordinal()];
	}

	public long total(Work work) {
		return this.total[work.ordinal()];
	}

	/** The most work of one tick. */
	public long worst(Work work) {
		return this.worst[work.ordinal()];
	}

	public double average(Work work) {
		return this.ticks == 0 ? 0.0 : (double) this.total[work.ordinal()] / this.ticks;
	}

	public double averageMillis() {
		return this.ticks == 0 ? 0.0 : this.totalNanos / 1.0e6 / this.ticks;
	}

	public double worstMillis() {
		return this.worstNanos / 1.0e6;
	}

	/**
	 * The time no more than {@code share} of the ticks took (0.95: the 95th percentile), ms, to a quarter of a millisecond
	 * (the upper edge of its step).
	 */
	public double percentileMillis(double share) {
		if (this.ticks == 0) {
			return 0.0;
		}

		long wanted = (long) Math.ceil(share * this.ticks);
		long seen = 0;

		for (int step = 0; step < STEPS; step++) {
			seen += this.histogram[step];

			if (seen >= wanted) {
				return step == STEPS - 1 ? worstMillis() : (step + 1) * STEP_NANOS / 1.0e6;
			}
		}

		return worstMillis();
	}

	/** One line for the log: the tick, each count and each part, average and worst. */
	public String report() {
		StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "%d ticks: %.3f ms a tick on average, %.2f ms for 95 %% of ticks, %.3f ms at worst",
				this.ticks, averageMillis(), percentileMillis(0.95), worstMillis()));

		for (Work work : Work.values()) {
			line.append(String.format(Locale.ROOT, "; %s %.1f / %d", work.label(), average(work), worst(work)));
		}

		line.append("; parts (ms, average / worst):");

		for (Map.Entry<String, long[]> part : this.parts.entrySet()) {
			double average = this.ticks == 0 ? 0.0 : part.getValue()[0] / 1.0e6 / this.ticks;
			line.append(String.format(Locale.ROOT, " %s %.3f / %.3f", part.getKey(), average, part.getValue()[1] / 1.0e6));
		}

		return line.toString();
	}
}
