package dev.polnoch.stealth;

import java.util.Locale;

/**
 * Where a player hides. In a locker or a crate the player is shut in: they cannot move, see out through gaps and get
 * out by holding (quietly) or clicking (with a bang) the use button. Under a bed and in a dark niche nothing holds
 * them: they are hidden while they stay low there. Any hiding spot multiplies the player's visibility by
 * {@code visibility.cover_multiplier}.
 */
public enum HidingKind {
	NONE,
	/** «Шкафчик»: standing in a steel locker, looking out through its louvres. */
	LOCKER,
	/** «Ящик»: curled up in a wooden crate, looking out between its boards. */
	CRATE,
	/** Lying under a bed («койка»). */
	UNDER_BED,
	/** Crouching in a dark niche: walls on three sides, no light. */
	NICHE;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "hud.polnoch.hiding." + id();
	}

	/** The player is hidden at all. */
	public boolean hidden() {
		return this != NONE;
	}

	/** Shut in: cannot move until they get out. */
	public boolean enclosed() {
		return this == LOCKER || this == CRATE;
	}

	/** Lies low there (the crawling pose). */
	public boolean prone() {
		return this == CRATE || this == UNDER_BED;
	}

	/**
	 * A lamp shone on the spot sees who is in it (Доктор Шелест, stage 15; since v0.6.1 — Issue #20): the beam gets
	 * between the boards of a crate and under a bed, while the steel door of a locker keeps it out — a locker is opened
	 * or passed by. A dark niche is no spot of its own for the beam: the light of the lamp makes it no longer dark.
	 */
	public boolean lampSeesIn() {
		return this == CRATE || this == UNDER_BED;
	}

	public static HidingKind byOrdinal(int ordinal) {
		HidingKind[] values = values();
		return values[Math.floorMod(ordinal, values.length)];
	}
}
