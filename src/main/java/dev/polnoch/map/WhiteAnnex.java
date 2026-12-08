package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Корпус «Белый» — флигель» (stage 12): the first map the generator library makes ({@code tools/mapgen.py}, the spec
 * in {@code tools/map_white_annex.py}) — two floors of rooms along corridors, a stairwell behind a card reader, furnished,
 * lit and marked up by rules. Its trial is for debugging (the bots' third map); the game reads its package ({@link
 * MapPackage}).
 */
public final class WhiteAnnex {
	public static final Identifier ID = Polnoch.id("white_annex");

	/** Floors of the annex: the y of the blocks players stand on (the floor is the block below). */
	public static final int GROUND_Y = 1;
	public static final int UPPER_Y = 6;

	private WhiteAnnex() {
	}

	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
