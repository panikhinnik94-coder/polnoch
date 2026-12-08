package dev.polnoch.trial;

import java.util.OptionalLong;

import net.minecraft.resources.Identifier;

/**
 * How to start a round.
 *
 * @param seed       the seed; random when empty
 * @param instant    every service state (waiting, briefing, finale, results) lasts one tick: for tests
 * @param enemies    the trial's enemies appear (stage 4); off for tests of other systems and for {@code no_enemies}
 * @param lobby      the round is a lobby room (stage 6): the wait for players has no timer and ends when the host starts
 *                   the round (see {@link Lobby})
 * @param difficulty the difficulty of the round (stage 7): a file of content type {@code difficulty}
 *                   ({@link DifficultyDefinition})
 */
public record RoundOptions(OptionalLong seed, boolean instant, boolean enemies, boolean lobby, Identifier difficulty) {
	public static final RoundOptions DEFAULT = new RoundOptions(OptionalLong.empty(), false, true);
	/** A lobby room: waits for its host, random seed, the trial's enemies. */
	public static final RoundOptions LOBBY = new RoundOptions(OptionalLong.empty(), false, true, true);

	public RoundOptions(OptionalLong seed, boolean instant, boolean enemies) {
		this(seed, instant, enemies, false);
	}

	public RoundOptions(OptionalLong seed, boolean instant, boolean enemies, boolean lobby) {
		this(seed, instant, enemies, lobby, DifficultyDefinition.NORMAL);
	}

	public static RoundOptions seeded(long seed) {
		return new RoundOptions(OptionalLong.of(seed), false, true);
	}

	/** For tests: every service state lasts a tick, and no enemy of the trial appears (a test brings its own). */
	public static RoundOptions instant(long seed) {
		return new RoundOptions(OptionalLong.of(seed), true, false);
	}

	public RoundOptions withEnemies(boolean value) {
		return new RoundOptions(this.seed, this.instant, value, this.lobby, this.difficulty);
	}

	public RoundOptions withLobby(boolean value) {
		return new RoundOptions(this.seed, this.instant, this.enemies, value, this.difficulty);
	}

	public RoundOptions withDifficulty(Identifier value) {
		return new RoundOptions(this.seed, this.instant, this.enemies, this.lobby, value);
	}
}
