package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Корпус «Белый»» — the large map, made after the first playtest of v0.1.0: a hospital block of 106 x 68 blocks and two
 * floors, about sixty rooms. It is planned and checked by {@code tools/gen_maps.py} (the plan and its rules are in
 * {@code tools/map_white_block.py}) and read from the map package that script writes ({@link MapPackage}).
 *
 * <p>The block is three zones a team goes through in a chain; the way forward is opened by the scenario only:
 * <pre>
 * ground floor                                               upper floor
 *  zone A «Приёмное отделение»  |  zone B «Стационар»         zone C «Оперблок и архив»
 *  the reception hall (two      |  the general ward, the      the archive, the operating rooms, intensive care,
 *  floors high), the            |  canteen, the kitchen, the  the laboratory, the pharmacy, a gallery over the
 *  switchboard, the way out     |  laundry, stairwell B       reception hall
 *                    the gate (x 45) opens                    stairwell B stands behind a card reader;
 *                    when the power comes on                  the key card lies somewhere in zone B
 * </pre>
 * A lock pick never opens the way forward: it opens the padlocks of strongboxes and two short cuts back — doors bolted
 * on their far side (objects {@code door_shortcut_b}: from zone B into the north corridor of zone A; {@code
 * door_shortcut_a}: from the south corridor of zone C down stairwell A to the way out). Four short ducts join
 * neighbouring rooms, each inside one zone. Both stairwells are made of half steps, so enemies walk them too.
 */
public final class WhiteBlock {
	public static final Identifier ID = Polnoch.id("white_block");

	/** Floors of the block: the y of the blocks players stand on (the floor is the block below). */
	public static final int GROUND_Y = 1;
	public static final int UPPER_Y = 6;
	/** The wall between the zones A and B of the ground floor: the gate and a bolted door stand in it. */
	public static final int ZONE_WALL_X = 45;

	private WhiteBlock() {
	}

	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
