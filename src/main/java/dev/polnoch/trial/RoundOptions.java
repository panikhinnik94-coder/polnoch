package dev.polnoch.trial;

import java.util.OptionalLong;

/**
 * How to start a round.
 *
 * @param seed    the seed; random when empty
 * @param instant every service state (waiting, briefing, finale, results) lasts one tick: for tests
 * @param enemies the trial's enemies appear (stage 4); off for tests of other systems and for {@code no_enemies}
 */
public record RoundOptions(OptionalLong seed, boolean instant, boolean enemies) {
	public static final RoundOptions DEFAULT = new RoundOptions(OptionalLong.empty(), false, true);

	public static RoundOptions seeded(long seed) {
		return new RoundOptions(OptionalLong.of(seed), false, true);
	}

	/** For tests: every service state lasts a tick, and no enemy of the trial appears (a test brings its own). */
	public static RoundOptions instant(long seed) {
		return new RoundOptions(OptionalLong.of(seed), true, false);
	}

	public RoundOptions withEnemies(boolean value) {
		return new RoundOptions(this.seed, this.instant, value);
	}
}
