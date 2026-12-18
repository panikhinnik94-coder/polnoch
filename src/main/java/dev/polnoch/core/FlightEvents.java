package dev.polnoch.core;

import dev.polnoch.Polnoch;

/**
 * v0.6.3 (Issue #24): the mod's events for a Java Flight Recording ({@code -XX:StartFlightRecording}; the build records
 * one of its test runs with {@code -Ppolnoch.profile}). A runtime without the {@code jdk.jfr} module (a trimmed one)
 * gets none, and the event classes are never loaded there.
 */
public final class FlightEvents {
	private static final boolean AVAILABLE = ModuleLayer.boot().findModule("jdk.jfr").isPresent();
	private static boolean broken;

	private FlightEvents() {
	}

	/** A playing tick begins: the event that marks it when it turns out slow ({@code null} without JFR). */
	static Object beginTick() {
		if (!AVAILABLE || broken) {
			return null;
		}

		try {
			return SlowTickEvent.started();
		} catch (LinkageError e) {
			broken = true;
			Polnoch.LOGGER.warn("No flight recorder events: {}", e.toString());
			return null;
		}
	}

	/** The tick began with {@link #beginTick} was slow: it is written into the recording (if one runs). */
	static void slowTick(Object event, String round, long tick, String parts, String work) {
		if (event != null) {
			((SlowTickEvent) event).finish(round, tick, parts, work);
		}
	}
}
