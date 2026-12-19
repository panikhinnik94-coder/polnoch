package dev.polnoch.core;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;

/**
 * v0.6.3 (Issue #24): a playing tick of a round that took {@value TickBudget#SLOW_EVENT_MILLIS} ms or more, as a Java
 * Flight Recording sees it: its start and end on the server thread, so that {@code tools/ci/JfrReport.java} tells what
 * the thread was doing in the slow ticks (the samples of its stack inside them), and whether a pause of the garbage
 * collector fell into them. Nothing is written when no recording runs. Only {@link FlightEvents} touches this class: a
 * runtime without the {@code jdk.jfr} module never loads it.
 */
@Name("polnoch.SlowTick")
@Label("Slow round tick")
@Category("Polnoch")
@Description("A playing tick of a round that took long: the parts of the round that took the most of it, and their work")
@StackTrace(false)
final class SlowTickEvent extends Event {
	@Label("Round")
	String round;

	@Label("Play tick")
	long tick;

	@Label("Parts")
	@Description("The parts of the round that took the most of the tick, ms")
	String parts;

	@Label("Work")
	@Description("The work counted in the tick: rays of sight and light, path cells, sound cells")
	String work;

	static SlowTickEvent started() {
		SlowTickEvent event = new SlowTickEvent();
		event.begin();
		return event;
	}

	void finish(String round, long tick, String parts, String work) {
		end();

		if (shouldCommit()) {
			this.round = round;
			this.tick = tick;
			this.parts = parts;
			this.work = work;
			commit();
		}
	}
}
