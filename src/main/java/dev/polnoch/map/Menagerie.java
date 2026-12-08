package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Зверинец» (stage 7): the test arena of the enemies and traps of stage 7 — a pen for every enemy, a gallery of traps,
 * two surveillance cameras with their fuse panels, the orderly of every zone in a row (the plan:
 * {@code tools/map_menagerie.py}). Its trial is for debugging and for the server tests of stage 7; the game reads its
 * package ({@link MapPackage}).
 */
public final class Menagerie {
	public static final Identifier ID = Polnoch.id("menagerie");

	private Menagerie() {
	}

	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
