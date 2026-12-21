package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Архив «Тишина»» of stage 17 — the state archive of the Librarian: 112 x 16 x 66 blocks, 92 rooms in four departments on
 * three levels, built of the zone set {@code silence} by the norms of the hospital of stage 24. It is planned and checked by
 * {@code tools/gen_maps.py} (the plan and its rules are in {@code tools/map_silence_archive.py}) and read from the map
 * package that script writes ({@link MapPackage}).
 *
 * <pre>
 * level    floor y  what is there
 * lower    1        В «Хранилище» — the labyrinth of the main stacks, the mobile stacks (zones bay_1..3), the Librarian's
 *                   room; Г «Экспедиция» — the hall of the pneumatic post, the foot of the service stairs
 * middle   6        А «Читальня» — the vestibule (the start), the reading hall; Б «Каталог» — the catalogue, the workshops
 * upper    11       the gallery round the reading hall, the offices; the gatehouse and the tunnel out (zone exit)
 * </pre>
 * The scenario opens the way forward (the cards of the catalogue the vault, the files the dispatch, the last capsule the
 * service stairs); a lock pick never does. Each department is a power section of its own ({@code lamp_a_*} .. {@code
 * lamp_d_*}): they light with the vault, and at the end go out hall after hall.
 */
public final class SilenceArchive {
	public static final Identifier ID = Polnoch.id("silence_archive");

	/** The levels: the y of the blocks players stand on (the floor is the block below). */
	public static final int LOWER_Y = 1;
	public static final int MIDDLE_Y = 6;
	public static final int UPPER_Y = 11;

	private SilenceArchive() {
	}

	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
