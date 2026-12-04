package dev.polnoch.trial;

import java.util.Locale;

/** How a round ended. */
public enum RoundOutcome {
	/** Still running. */
	NONE,
	/** Every stage done. */
	SUCCESS,
	/** No player left in play before the objectives were done. */
	ALL_OUT,
	/** The time limit ran out. */
	TIME_LIMIT,
	/** Every player in play disconnected and did not come back in time. */
	NO_PLAYERS,
	/** Lost by the trial's own script ({@code end_round} with value false). */
	FAILED,
	/** Stopped by a command or by the server shutting down. */
	ABORTED;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "trial.polnoch.outcome." + id();
	}

	public boolean success() {
		return this == SUCCESS;
	}
}
