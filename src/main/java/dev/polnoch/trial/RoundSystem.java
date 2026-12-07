package dev.polnoch.trial;

/**
 * A part of a round with work of its own (docs/architecture/trial.md, «Подсистемы раунда»): the round prepares it when
 * its map stands and before the players come in, starts it when the play begins, ticks it every playing tick and stops
 * it when the play ends (the finale). The parts do not call one another through the round: what one part does that
 * others care about goes onto the round's bus ({@link Round#post}). The list of the round
 * ({@link Round#systems()}) is the order of the work in a tick; the round times every part for the tick budget.
 *
 * @param name    short name: logs, the tick budget
 * @param prepare the map stands, the players are about to come in (zones, loot, tripwires)
 * @param start   the round plays now (objectives, timers, enemies, the record)
 * @param tick    one playing tick
 * @param stop    the play is over: scenes stop, enemies and modules leave the world
 */
public record RoundSystem(String name, Runnable prepare, Runnable start, Runnable tick, Runnable stop) {
	private static final Runnable NOTHING = () -> {
	};

	/** A part that only ticks. */
	public static RoundSystem of(String name, Runnable tick) {
		return new RoundSystem(name, NOTHING, NOTHING, tick, NOTHING);
	}

	public RoundSystem onPrepare(Runnable action) {
		return new RoundSystem(this.name, action, this.start, this.tick, this.stop);
	}

	public RoundSystem onStart(Runnable action) {
		return new RoundSystem(this.name, this.prepare, action, this.tick, this.stop);
	}

	public RoundSystem onStop(Runnable action) {
		return new RoundSystem(this.name, this.prepare, this.start, this.tick, action);
	}
}
