package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Цех «Ржавчина»» of stage 16 — the foundry of the Stoker: 112 x 16 x 66 blocks, 57 rooms in four departments on three
 * levels, built of the zone set {@code rust} by the norms of the hospital of stage 24. It is planned and checked by
 * {@code tools/gen_maps.py} (the plan and its rules are in {@code tools/map_rust_foundry.py}) and read from the map
 * package that script writes ({@link MapPackage}).
 *
 * <pre>
 * level    floor y  what is there
 * ground   1        А «Проходная», Б «Котельная», Г «Склад», the floor of В «Литейный цех» with the mould pit and the
 *                   cupola; the airlock and its tunnel to the south (zone exit)
 * upper    6        the offices of А; in the hall the north catwalk, the bridge over the bay, the mezzanine
 * top      11       the top catwalk and the cab of the crane
 * </pre>
 * The scenario opens the way forward (the fired boiler opens the gates into the hall, the cast key the airlock); a lock
 * pick never does. The lamps of the whole plant are one power section ({@code lamp_p_*}): the boiler lit, they light.
 */
public final class RustFoundry {
	public static final Identifier ID = Polnoch.id("rust_foundry");

	/** The levels: the y of the blocks players stand on (the floor is the block below). */
	public static final int GROUND_Y = 1;
	public static final int UPPER_Y = 6;
	public static final int TOP_Y = 11;

	private RustFoundry() {
	}

	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
