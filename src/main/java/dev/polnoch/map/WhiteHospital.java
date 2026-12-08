package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Корпус «Белый»» of stage 15 — the whole hospital, the trial of Доктор Шелест: the block of v0.2.0 one level up, a
 * basement under it and a wing of three floors to its east, 132 x 21 x 68 blocks, 88 rooms. It is planned and checked by
 * {@code tools/gen_maps.py} (the plan and its rules are in {@code tools/map_white_hospital.py}) and read from the map
 * package that script writes ({@link MapPackage}).
 *
 * <pre>
 * level      floor y  what is there
 * basement   0        the morgue under the wing, the freight tunnel west under the block, the way out (zone exit)
 * ground     5        zones A «Приёмное отделение» and B «Стационар» of the block; the wing's service door
 * upper      10       zone C «Оперблок и архив»; the passage into the wing, the laboratory stairs
 * top        15       zone D «Лаборатория»: the third floor of the wing, the lift down to the morgue
 * </pre>
 * The scenario opens the way forward (the gate, the head's office, the passage into the wing, the lift); a lock pick
 * never does. Every floor has a breaker (objects {@code breaker_*}), its lamps a power section of the trial.
 */
public final class WhiteHospital {
	public static final Identifier ID = Polnoch.id("white_hospital");

	/** The levels: the y of the blocks players stand on (the floor is the block below). */
	public static final int BASEMENT_Y = 1;
	public static final int GROUND_Y = 6;
	public static final int UPPER_Y = 11;
	public static final int TOP_Y = 16;
	/** The block of v0.2.0 stands this much higher here than in its own map. */
	public static final int BLOCK_DY = 5;
	/** The wing: its west wall is the east wall of the block. */
	public static final int WING_X = 105;

	private WhiteHospital() {
	}

	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
