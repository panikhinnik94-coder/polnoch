package dev.polnoch.trial;

import java.util.OptionalLong;

/**
 * How to start a round.
 *
 * @param seed    the seed; random when empty
 * @param instant every service state (waiting, briefing, finale, results) lasts one tick: for tests
 */
public record RoundOptions(OptionalLong seed, boolean instant) {
	public static final RoundOptions DEFAULT = new RoundOptions(OptionalLong.empty(), false);

	public static RoundOptions seeded(long seed) {
		return new RoundOptions(OptionalLong.of(seed), false);
	}

	public static RoundOptions instant(long seed) {
		return new RoundOptions(OptionalLong.of(seed), true);
	}
}
