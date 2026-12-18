package dev.polnoch.objective;

import java.util.List;

import net.minecraft.server.level.ServerPlayer;

/**
 * A lift moved by hand, as a task sees it (v0.6.1, Issue #20: the winch of «Корпус «Белый»» made anew). Its cabin goes
 * as far as its winch is turned ({@link #move}): the first turn shuts its doors (a body in the doorway holds them, a
 * mechanism held too long resets itself — the rules of every lift, {@code dev.polnoch.trial.RoundLift}), and the end of
 * the way stops it and opens its doors at the other end. Implemented by the round.
 */
public interface HandLift {
	/** Where the lift is. */
	enum Phase {
		/** Standing at its first end with its doors open: nobody has turned the winch yet. */
		WAITING,
		/** The doors are shutting (or are held). */
		CLOSING,
		/** On its way, the doors shut: it goes as far as it is moved. */
		MOVING,
		/** At the other end (its doors open in a moment, or are open). */
		ARRIVED
	}

	Phase phase();

	/** Shuts the doors and sets off. Whether the lift left its {@link Phase#WAITING} for it. */
	boolean setOff();

	/** How far the cabin has gone, 0–1. */
	double progress();

	/** Moves the cabin on by this share of the way while it is {@link Phase#MOVING}; at the end it stops. */
	void move(double share);

	/** The players shut in the cabin on its way. */
	List<ServerPlayer> riders();

	/** Ends the ride at once, whatever it was doing (a forced completion of the task: a command, a test). */
	void finish();
}
