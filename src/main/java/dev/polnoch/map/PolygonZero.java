package dev.polnoch.map;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * «Полигон-0» — the test map of stages 1 and 2. Until stage 12 it was built by this class; since then its plan is
 * {@code tools/map_polygon_0.py} (a server test compared the package with the old code block for block before the code
 * went) and the game reads its map package, like every other map ({@link MapPackage}). A low
 * concrete block of the Institute with a corridor and eight rooms; every kind of objective object is here, and since
 * stage 2 everything the body can do:
 *
 * <pre>
 *  z  x→  1........10 12.......21 23.......32 34.......43
 *  1      Spawn room   Storage     Switchboard Radio room
 *         (4 spawns)   (fuse slots,(fuse box,  (zone "radio")
 *                      crates with switch,
 *                      a ladder)   shock panel)
 * 13      ── wall ── doors to every room (the radio room's is boarded up) ──
 * 14-16   corridor; at x=24 a barricade to vault over (z 14–15) and a duct to crawl under (z 16)
 * 17      ── wall ── card-reader door to the control room, open way and door to the bay, sealed double door
 * 18      Control      Loading bay (crate, zone "dock")    Exit hall
 * 29      (4 buttons, note)                                (zone "exit")
 * </pre>
 *
 * Fuse slots: 8 positions on shelves and tables plus one on top of the crates (group "fuse"); key card slots: 3
 * (group "keycard"). A round picks some of them by its seed. Since stage 4 the map has patrol routes, search points
 * and a forbidden duct for enemies. It has no rooms: enemies find their way and noises spread over its blocks. The
 * constants below are the places the server tests use: keep them in step with the plan.
 */
public final class PolygonZero {
	public static final Identifier ID = Polnoch.id("polygon_0");

	public static final int SIZE_X = 45;
	public static final int SIZE_Y = 6;
	public static final int SIZE_Z = 31;
	/** The corridor barricade (vault) and duct (crawl) stand at this x. */
	public static final int BARRIER_X = 24;
	/** Two lockers stand against the north wall of the spawn room, at x and x + 1, doors to the south (stage 3). */
	public static final int LOCKER_X = 6;
	public static final int LOCKER_Z = 1;
	/** The crate to hide in, in the storage. */
	public static final int CRATE_X = 15;
	public static final int CRATE_Z = 11;
	/** Two beds at x and x + 1 in the spawn room. */
	public static final int COT_X = 3;
	public static final int COT_Z = 11;
	/** The dark niche in the loading bay. */
	public static final int NICHE_X = 32;
	public static final int NICHE_Z = 29;
	/** Loud floors in the corridor: broken glass, a puddle, a grate (two blocks wide). */
	public static final int GLASS_X = 30;
	public static final int PUDDLE_X = 32;
	public static final int GRATE_X = 34;
	/** The side door between the control room and the loading bay (stage 5), bolted on the control room's side: in the wall at x 11, at this z. */
	public static final int SIDE_DOOR_Z = 22;
	/** The strongbox of the loading bay (stage 6 playtest): against the north wall, its lid to the south. */
	public static final int STRONGBOX_X = 22;
	public static final int STRONGBOX_Z = 18;

	private PolygonZero() {
	}

	/** The map, from its package (stage 12; until then this class built it block by block). */
	public static MapTemplate build() {
		return MapPackage.load(ID);
	}
}
