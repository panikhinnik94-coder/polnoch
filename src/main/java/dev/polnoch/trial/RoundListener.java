package dev.polnoch.trial;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.trial.script.TrialEvent;

/** Watches every round of the server (tests, future telemetry). Called on the server thread. */
public interface RoundListener {
	default void stateChanged(Round round, RoundState from, RoundState to) {
	}

	default void event(Round round, TrialEvent event) {
	}

	/** v0.6.1: a message for one player alone ({@link Round#message}) — what a poster, a note or a plan they read says, say. */
	default void message(Round round, ServerPlayer player, Component message) {
	}
}
