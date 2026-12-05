package dev.polnoch.body;

import java.util.Locale;

/**
 * A movement move that changes the player's pose. Every move except {@link #NONE} keeps the player low (the swimming
 * pose of vanilla, which on land is the crawl): the hitbox is 0.6 blocks high, so the player fits through gaps.
 */
public enum Motion {
	NONE,
	/** Проползание: lying down to crawl into a gap one block high. */
	PRONE,
	/** Перелезание: over a low obstacle along a planned path. */
	VAULT,
	/** Подкат: a slide on the floor after a sprint. */
	SLIDE;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public static Motion byOrdinal(int ordinal) {
		Motion[] values = values();
		return ordinal >= 0 && ordinal < values.length ? values[ordinal] : NONE;
	}
}
