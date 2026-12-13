package dev.polnoch.sound;

import java.util.Locale;

/**
 * What a player's round sounds like right now (stage 10): the round decides it for every player from what the enemies
 * know of them ({@code trial.RoundSound}) and tells the client, whose music follows it ({@code client.sound.MusicDirector}).
 * One mood — one layer of the music, so the state of the game is heard without looking at anything:
 *
 * <ul>
 * <li>{@link #CALM} — nobody knows about the player: the hum of the building, one low string held;</li>
 * <li>{@link #TENSION} — an enemy is near, has heard something or has half seen the player: trembling strings, no rhythm;</li>
 * <li>{@link #SEARCH} — they are looked for (the target is lost, hiding spots are checked): a bass string struck now and then;</li>
 * <li>{@link #CHASE} — an enemy runs at them: the bass drum and the low strings;</li>
 * <li>{@link #GRABBED} — an enemy holds them: the chase goes on, choked;</li>
 * <li>{@link #DOWNED} — they lie unconscious: everything far away and under water.</li>
 * </ul>
 * The order is the order of danger: the round never shows a player a calmer mood than the worst that applies.
 */
public enum Mood {
	CALM,
	TENSION,
	SEARCH,
	CHASE,
	GRABBED,
	DOWNED;

	/** Tension at which a player's calm ends, 0–1 (see {@code trial.RoundSound}: how near the danger is). */
	public static final double TENSION_AT = 0.3;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	/** An enemy knows where the player is or looks for them. */
	public boolean hunted() {
		return this == SEARCH || this == CHASE || this == GRABBED;
	}

	public static Mood byOrdinal(int ordinal) {
		Mood[] values = values();
		return values[Math.floorMod(ordinal, values.length)];
	}
}
