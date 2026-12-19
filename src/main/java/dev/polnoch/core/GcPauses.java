package dev.polnoch.core;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;

/**
 * The time the garbage collector has stopped the JVM so far, ms (v0.6.3, Issue #24): {@link TickBudget} reads it at the
 * start and the end of a playing tick, so a tick tells the pause that fell into it from its own work.
 *
 * <p>Why: once the nights stopped walking two million timed callbacks a tick (the test framework's {@code onEachTick}),
 * the young collections of the server — of everything it allocates: the game, the test harness, the mod — landed in the
 * rounds' parts and made their slowest ticks (a tick of 20 ms with no work in it, 19.6 ms of it a pause). The pause is the
 * JVM's; the work around it is the round's.
 *
 * <p>The JVM's own counters ({@link GarbageCollectorMXBean#getCollectionTime}): G1, Parallel and Serial count their
 * pauses (G1's «Concurrent GC» — the remark and cleanup pauses of its concurrent cycle); ZGC and Shenandoah count their
 * concurrent cycles apart from their pauses («ZGC Minor Pauses», «Shenandoah Pauses»), and then only the pauses are
 * read. In whole milliseconds; a pause is counted when it ends.
 */
public final class GcPauses {
	private static final List<GarbageCollectorMXBean> PAUSES = pauses(ManagementFactory.getGarbageCollectorMXBeans());

	private GcPauses() {
	}

	static List<GarbageCollectorMXBean> pauses(List<GarbageCollectorMXBean> collectors) {
		List<GarbageCollectorMXBean> pauses = collectors.stream().filter(collector -> collector.getName().contains("Pauses")).toList();
		return pauses.isEmpty() ? List.copyOf(collectors) : pauses;
	}

	/** Milliseconds of pauses since the JVM started. */
	public static long millis() {
		long sum = 0L;

		for (GarbageCollectorMXBean collector : PAUSES) {
			long time = collector.getCollectionTime();

			if (time > 0L) {
				sum += time;
			}
		}

		return sum;
	}
}
