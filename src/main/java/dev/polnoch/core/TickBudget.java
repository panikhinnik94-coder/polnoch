package dev.polnoch.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the ticks of a round cost (stage 22, «бюджет работы за тик»): rays of sight and of light, cells the way finders
 * expanded, cells the sound of noises filled, and how long each part of the round worked. The parts count into it as they
 * work; the round closes each playing tick. Kept since the play began: the total and the worst tick of each count, the
 * time of the whole tick and of each part. The tick budget test reads it and fails above its limits; the round prints it
 * into the log when the play ends. Since stage 12 the times of the ticks are kept in steps of a quarter of a millisecond as
 * well, for the share of ticks under a limit (the roadmap: a tick of 15 ms at most with 4 players and 10 enemies).
 * v0.6.3 (Issue #24, «займись плотно оптимизацией»): the {@value #SLOWEST_KEPT} slowest ticks are kept with what took them
 * (the parts that took the most of each, and its work) — the report, the round's record and the night runs name them —
 * and a tick of {@value #SLOW_EVENT_MILLIS} ms or more is marked in a Java Flight Recording, when one runs
 * ({@link FlightEvents}): what the server thread did in it is then told by {@code tools/ci/JfrReport.java}.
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

	/** v0.6.3: the slowest ticks kept with what took them. */
	public static final int SLOWEST_KEPT = 5;
	/** v0.6.3: a tick this long or longer is marked in a flight recording. */
	static final long SLOW_EVENT_MILLIS = 10;
	/** v0.6.3: the parts of a slow tick named, the slowest first. */
	private static final int SLOW_PARTS = 3;

	private final long[] now = new long[Work.values().length];
	private final long[] total = new long[Work.values().length];
	private final long[] worst = new long[Work.values().length];
	/** Each part: the time in all, the longest tick of it, the time in the current tick. */
	private final Map<String, long[]> parts = new LinkedHashMap<>();
	/** The slowest ticks, the slowest first. */
	private final List<SlowTick> slowest = new ArrayList<>();
	private String name = "round";
	/** The flight recorder's event of the current tick ({@code null} without JFR). */
	private Object flight;
	private long ticks;
	private long totalNanos;
	private long worstNanos;
	/** v0.6.3: the garbage collector's pauses so far when the tick began ({@link GcPauses}; -1: no tick begun). */
	private long pausesAtStart = -1L;
	/** v0.6.3: the worst tick without the pause of the garbage collector that fell into it; the pauses in the ticks. */
	private long worstOwnNanos;
	private long pauseNanos;
	private long pausedTicks;
	/** Ticks by their time: step {@value #STEP_NANOS} ns, the last step holds everything longer. */
	private final long[] histogram = new long[STEPS];
	private static final long STEP_NANOS = 250_000L;
	private static final int STEPS = 401;

	/**
	 * One of the slowest ticks of a round (v0.6.3): its number among the playing ticks, how long it took, how much of it the
	 * garbage collector stopped the server ({@link GcPauses}), the parts that took the most of it (ms, the slowest first;
	 * a pause is inside the part it fell into) and the work counted in it (by {@link Work#label()}, what there was).
	 */
	public record SlowTick(long tick, long nanos, long pauseNanos, Map<String, Double> parts, Map<String, Long> work) {
		public double millis() {
			return this.nanos / 1.0e6;
		}

		/** The pause of the garbage collector in the tick, ms (0: none). */
		public double pauseMillis() {
			return this.pauseNanos / 1.0e6;
		}

		/** {@code enemies 37.72, sound 0.41} */
		public String partsText() {
			StringBuilder text = new StringBuilder();
			this.parts.forEach((part, millis) -> text.append(text.isEmpty() ? "" : ", ").append(String.format(Locale.ROOT, "%s %.2f", part, millis)));
			return text.toString();
		}

		/** {@code sound cells 32830, path cells 4200} */
		public String workText() {
			StringBuilder text = new StringBuilder();
			this.work.forEach((work, amount) -> text.append(text.isEmpty() ? "" : ", ").append(work).append(' ').append(amount));
			return text.toString();
		}

		/** {@code #3401 85.54 ms (enemies 85.02, sound 0.31; sound cells 13478, path cells 4200; GC pause 19 ms)} */
		public String describe() {
			String work = workText();
			return String.format(Locale.ROOT, "#%d %.2f ms (%s%s%s)", this.tick, millis(), partsText(), work.isEmpty() ? "" : "; " + work,
					this.pauseNanos > 0L ? String.format(Locale.ROOT, "; GC pause %.0f ms", pauseMillis()) : "");
		}
	}

	/** What the budget is of, for the flight recorder's events ({@code Round #3 (polnoch:white_hospital)}). */
	public void name(String name) {
		this.name = name;
	}

	/**
	 * v0.6.3: a playing tick begins (a slow one is marked in a flight recording, when one runs; the pauses of the garbage
	 * collector are read, to tell the one that falls into the tick).
	 */
	public void beginTick() {
		this.flight = FlightEvents.beginTick();
		this.pausesAtStart = GcPauses.millis();
	}

	/** Counts {@code amount} of work in the current tick. */
	public void add(Work work, long amount) {
		this.now[work.ordinal()] += amount;
	}

	/** A part of the round worked {@code nanos} in this tick. */
	public void part(String name, long nanos) {
		long[] part = this.parts.computeIfAbsent(name, key -> new long[3]);
		part[0] += nanos;
		part[1] = Math.max(part[1], nanos);
		part[2] += nanos;
	}

	/** The playing tick is over: it took {@code nanos} in all. */
	public void endTick(long nanos) {
		// A pause stops this thread too: one counted between the start and the end of the tick fell into it (the counters
		// are whole milliseconds; never more than the tick).
		long pause = this.pausesAtStart < 0L ? 0L : Math.min(nanos, Math.max(0L, GcPauses.millis() - this.pausesAtStart) * 1_000_000L);
		this.pausesAtStart = -1L;
		this.ticks++;
		this.totalNanos += nanos;
		this.worstNanos = Math.max(this.worstNanos, nanos);
		this.worstOwnNanos = Math.max(this.worstOwnNanos, nanos - pause);

		if (pause > 0L) {
			this.pausedTicks++;
			this.pauseNanos += pause;
		}

		this.histogram[(int) Math.min(STEPS - 1, Math.max(0, nanos / STEP_NANOS))]++;

		for (Work work : Work.values()) {
			int i = work.ordinal();
			this.total[i] += this.now[i];
			this.worst[i] = Math.max(this.worst[i], this.now[i]);
		}

		boolean kept = this.slowest.size() < SLOWEST_KEPT || nanos > this.slowest.getLast().nanos();
		boolean marked = this.flight != null && nanos >= SLOW_EVENT_MILLIS * 1_000_000L;

		if (kept || marked) {
			SlowTick slow = slowTick(nanos, pause);

			if (kept) {
				int at = 0;

				while (at < this.slowest.size() && this.slowest.get(at).nanos() >= nanos) {
					at++;
				}

				this.slowest.add(at, slow);

				if (this.slowest.size() > SLOWEST_KEPT) {
					this.slowest.removeLast();
				}
			}

			if (marked) {
				FlightEvents.slowTick(this.flight, this.name, this.ticks, slow.partsText(), slow.workText());
			}
		}

		this.flight = null;
		Arrays.fill(this.now, 0L);

		for (long[] part : this.parts.values()) {
			part[2] = 0L;
		}
	}

	/** The tick just counted, as one of the slowest. */
	private SlowTick slowTick(long nanos, long pause) {
		List<Map.Entry<String, long[]>> busiest = new ArrayList<>(this.parts.entrySet());
		busiest.sort(Comparator.comparingLong((Map.Entry<String, long[]> entry) -> entry.getValue()[2]).reversed());
		Map<String, Double> parts = new LinkedHashMap<>();

		for (Map.Entry<String, long[]> part : busiest.subList(0, Math.min(SLOW_PARTS, busiest.size()))) {
			if (part.getValue()[2] > 0L) {
				parts.put(part.getKey(), Math.round(part.getValue()[2] / 1.0e3) / 1.0e3);
			}
		}

		Map<String, Long> work = new LinkedHashMap<>();

		for (Work kind : Work.values()) {
			if (this.now[kind.ordinal()] > 0L) {
				work.put(kind.label(), this.now[kind.ordinal()]);
			}
		}

		return new SlowTick(this.ticks, nanos, pause, Collections.unmodifiableMap(parts), Collections.unmodifiableMap(work));
	}

	/** v0.6.3: the slowest ticks so far, the slowest first (at most {@value #SLOWEST_KEPT}). */
	public List<SlowTick> slowest() {
		return List.copyOf(this.slowest);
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
	 * v0.6.3: the worst tick without the pause of the garbage collector that fell into it, ms — the round's own work (the
	 * pauses stop the whole server, for what everything in it allocates).
	 */
	public double worstOwnMillis() {
		return this.worstOwnNanos / 1.0e6;
	}

	/** v0.6.3: the pauses of the garbage collector that fell into the playing ticks, ms in all. */
	public double pauseMillis() {
		return this.pauseNanos / 1.0e6;
	}

	/** v0.6.3: playing ticks a pause of the garbage collector fell into. */
	public long pausedTicks() {
		return this.pausedTicks;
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

		if (this.pausedTicks > 0L) {
			line.append(String.format(Locale.ROOT, " (%.3f ms without the pauses of the garbage collector: %d ticks with one, %.0f ms in all)",
					worstOwnMillis(), this.pausedTicks, pauseMillis()));
		}

		for (Work work : Work.values()) {
			line.append(String.format(Locale.ROOT, "; %s %.1f / %d", work.label(), average(work), worst(work)));
		}

		line.append("; parts (ms, average / worst):");

		for (Map.Entry<String, long[]> part : this.parts.entrySet()) {
			double average = this.ticks == 0 ? 0.0 : part.getValue()[0] / 1.0e6 / this.ticks;
			line.append(String.format(Locale.ROOT, " %s %.3f / %.3f", part.getKey(), average, part.getValue()[1] / 1.0e6));
		}

		if (!this.slowest.isEmpty()) {
			line.append("; the slowest ticks:");

			for (SlowTick slow : this.slowest) {
				line.append(' ').append(slow.describe());
			}
		}

		return line.toString();
	}
}
