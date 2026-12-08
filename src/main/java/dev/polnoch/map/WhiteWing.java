package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Корпус «Белый» — малое крыло» — the map of the vertical slice (stage 6): a small hospital wing of two floors.
 * It is planned and checked by {@code tools/gen_maps.py} (the plan, its picture and the rules are there) and read from
 * the map package that script writes ({@link MapPackage}).
 *
 * <pre>
 * Ground floor                                    Upper floor
 *  stairs  cloakroom  exam  switchboard  stairs    wards 1-2  stairs  ward 3  dressing  pharmacy  stairs
 *  hall ── corridor (two fire doors) ───────────   corridor (three fire doors) ──────────────────────────
 *  exit    registry  canteen  kitchen  storage     operating  doctors  nurses' post  isolation  office  archive
 *                                      showers
 * </pre>
 * The subjects come in through the hall («приёмный покой») and leave by it: its sealed door to the vestibule (zone
 * {@code exit}) opens at the end. The switchboard holds the fuse box and the switch; the archive behind a card reader
 * holds the medical record; a service ladder climbs from the locked storage into the archive. Ducts one block high run
 * behind the rooms of both floors; the two stairwells are made of half steps, so enemies walk them too.
 */
public final class WhiteWing {
	public static final Identifier ID = Polnoch.id("white_wing");

	/** Floors of the wing: the y of the blocks players stand on (the floor is the block below). */
	public static final int GROUND_Y = 1;
	public static final int UPPER_Y = 5;

	private WhiteWing() {
	}

	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
