package dev.polnoch.trial;

import dev.polnoch.trial.script.TrialEvent;

/** Watches every round of the server (tests, future telemetry). Called on the server thread. */
public interface RoundListener {
	default void stateChanged(Round round, RoundState from, RoundState to) {
	}

	default void event(Round round, TrialEvent event) {
	}
}
