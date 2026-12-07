package dev.polnoch.map;

import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

import dev.polnoch.Polnoch;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.gear.LootContainerBlock;
import dev.polnoch.registry.PolnochBlocks;

/**
 * «Полигон-0» — the test map of stages 1 and 2, built by code. A low concrete block of the Institute with a
 * corridor and eight rooms; every kind of objective object is here, and since stage 2 everything the body can do:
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
 * and a forbidden duct for enemies ({@link #enemyHints}).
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

	private static final BlockState FLOOR = Blocks.POLISHED_ANDESITE.defaultBlockState();
	private static final BlockState CORRIDOR_FLOOR = Blocks.CONCRETE.gray().defaultBlockState();
	private static final BlockState CEILING = Blocks.SMOOTH_STONE.defaultBlockState();
	private static final BlockState WALL_LOW = Blocks.DYED_TERRACOTTA.cyan().defaultBlockState();
	private static final BlockState WALL_HIGH = Blocks.DYED_TERRACOTTA.white().defaultBlockState();
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState SHELF = Blocks.SPRUCE_PLANKS.defaultBlockState();

	private PolygonZero() {
	}

	public static MapTemplate build() {
		MapTemplate.Builder map = MapTemplate.builder(ID, SIZE_X, SIZE_Y, SIZE_Z);
		int maxX = SIZE_X - 1;
		int maxZ = SIZE_Z - 1;

		map.fill(0, 0, 0, maxX, 0, maxZ, FLOOR);
		map.fill(0, 5, 0, maxX, 5, maxZ, CEILING);
		map.fill(1, 0, 14, maxX - 1, 0, 16, CORRIDOR_FLOOR);

		// Outer walls, corridor walls and room partitions.
		wall(map, 0, 0, maxX, 0);
		wall(map, 0, maxZ, maxX, maxZ);
		wall(map, 0, 0, 0, maxZ);
		wall(map, maxX, 0, maxX, maxZ);
		wall(map, 1, 13, maxX - 1, 13);
		wall(map, 1, 17, maxX - 1, 17);

		for (int x : new int[] {11, 22, 33}) {
			wall(map, x, 1, x, 12);
		}

		wall(map, 11, 18, 11, 29);
		wall(map, 33, 18, 33, 29);

		// Openings from the corridor into the rooms (3 blocks high).
		for (int x : new int[] {5, 16, 27, 38}) {
			map.fill(x, 1, 13, x + 1, 3, 13, AIR);
		}

		for (int x : new int[] {5, 16, 27}) {
			map.fill(x, 1, 17, x + 1, 3, 17, AIR);
		}

		lights(map);
		spawnRoom(map);
		storage(map);
		switchboard(map);
		radioRoom(map);
		controlRoom(map);
		loadingBay(map);
		exitHall(map);
		doors(map);
		barrier(map);
		stealth(map);
		gear(map);
		enemyHints(map);
		return map.build();
	}

	/**
	 * Doors of the Institute in the openings (stage 2): plain ones to the spawn room, the storage, the switchboard and
	 * the loading bay; the radio room is boarded up; the control room has a card reader. Each opening narrows to the door.
	 */
	private static void doors(MapTemplate.Builder map) {
		door(map, "door_spawn", 5, 13, Direction.SOUTH, DoorLock.NONE);
		door(map, "door_storage", 16, 13, Direction.SOUTH, DoorLock.NONE);
		door(map, "door_switchboard", 27, 13, Direction.SOUTH, DoorLock.NONE);
		door(map, "door_radio", 38, 13, Direction.SOUTH, DoorLock.BOARDED);
		door(map, "door_control", 5, 17, Direction.SOUTH, DoorLock.KEYCARD);
		door(map, "door_bay", 27, 17, Direction.SOUTH, DoorLock.NONE);
	}

	/** A single door at the left of a two-block opening; the right block becomes wall again. */
	private static void door(MapTemplate.Builder map, String objectId, int x, int z, Direction facing, DoorLock lock) {
		BlockState lower = PolnochBlocks.DOOR.defaultBlockState()
				.setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
				.setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT)
				.setValue(BlockStateProperties.OPEN, false)
				.setValue(BlockStateProperties.POWERED, false)
				.setValue(InstituteDoorBlock.AJAR, false)
				.setValue(InstituteDoorBlock.LOCK, lock)
				.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
		map.object(objectId, x, 1, z, lower);
		map.set(x, 2, z, lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
		map.set(x, 3, z, WALL_HIGH);
		map.fill(x + 1, 1, z, x + 1, 2, z, WALL_LOW);
		map.set(x + 1, 3, z, WALL_HIGH);
	}

	/**
	 * Across the corridor at x=24: a waist-high barricade (a block and a slab, 1.5 blocks: too high to jump, low enough
	 * to vault) over two thirds of the width, and a duct with a gap one block high to crawl under in the last third.
	 */
	private static void barrier(MapTemplate.Builder map) {
		BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
		map.fill(BARRIER_X, 1, 14, BARRIER_X, 1, 15, Blocks.POLISHED_ANDESITE.defaultBlockState());
		map.fill(BARRIER_X, 2, 14, BARRIER_X, 2, 15, slab);
		map.fill(BARRIER_X, 2, 16, BARRIER_X, 4, 16, Blocks.CONCRETE.gray().defaultBlockState());
		map.zone("barrier", BARRIER_X - 1, 1, 14, BARRIER_X + 1, 4, 16);
	}

	/**
	 * Stage 3: places to hide and floors that give a player away.
	 * <ul>
	 *     <li>two lockers against the north wall of the spawn room (lit by its lamp), doors to the south;</li>
	 *     <li>a crate to curl up in at the south wall of the storage;</li>
	 *     <li>two beds at the south wall of the spawn room, to crawl under;</li>
	 *     <li>a dark niche in the south-east corner of the loading bay, closed by a pillar (zone {@code niche});</li>
	 *     <li>in the east of the corridor, on the way to the exit: broken glass (x 30), a puddle (x 32) and a steel
	 *     floor grate (x 34–35); a carpet runner in the spawn room.</li>
	 * </ul>
	 */
	private static void stealth(MapTemplate.Builder map) {
		for (int x : new int[] {LOCKER_X, LOCKER_X + 1}) {
			BlockState lower = PolnochBlocks.LOCKER.defaultBlockState()
					.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
					.setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT)
					.setValue(BlockStateProperties.OPEN, false)
					.setValue(BlockStateProperties.POWERED, false)
					.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
			map.set(x, 1, LOCKER_Z, lower);
			map.set(x, 2, LOCKER_Z, lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
		}

		map.set(CRATE_X, 1, CRATE_Z, PolnochBlocks.CRATE.defaultBlockState()
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
				.setValue(BlockStateProperties.OPEN, false));

		for (int x : new int[] {COT_X, COT_X + 1}) {
			map.set(x, 1, COT_Z, PolnochBlocks.COT.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
		}

		// The niche: the corner of the bay behind a pillar, far from any lamp.
		map.fill(NICHE_X - 1, 1, NICHE_Z, NICHE_X - 1, 3, NICHE_Z, WALL_LOW);
		map.zone("niche", NICHE_X, 1, NICHE_Z, NICHE_X, 2, NICHE_Z);

		// Loud floors on the way to the exit.
		map.fill(GLASS_X, 1, 14, GLASS_X, 1, 16, PolnochBlocks.BROKEN_GLASS.defaultBlockState());
		map.fill(PUDDLE_X, 1, 14, PUDDLE_X, 1, 16, PolnochBlocks.PUDDLE.defaultBlockState());
		map.fill(GRATE_X, 0, 14, GRATE_X + 1, 0, 16, PolnochBlocks.FLOOR_GRATE.defaultBlockState());
		map.fill(4, 1, 7, 7, 1, 7, Blocks.CARPET.red().defaultBlockState());
	}

	/**
	 * Stage 4: hints for enemies. For an enemy the corridor is cut in two at the barricade (too high to step over, the
	 * duct too low to walk through), so the halves are joined only through the loading bay: the open way at x 16–17 and
	 * the bay door at x 27. Two patrol routes:
	 * <ul>
	 *     <li>{@code west}: the corridor by the barricade, the storage, the corridor by the spawn room, the west of the
	 *     bay;</li>
	 *     <li>{@code east}: the east of the corridor, the switchboard, the corridor by the broken glass, the bay by its
	 *     door.</li>
	 * </ul>
	 * Search points are in every room and along the corridor; the duct is forbidden.
	 */
	private static void enemyHints(MapTemplate.Builder map) {
		map.route("west", new int[] {20, 1, 15}, new int[] {16, 1, 6}, new int[] {8, 1, 15}, new int[] {16, 1, 22});
		map.route("east", new int[] {40, 1, 15}, new int[] {28, 1, 7}, new int[] {30, 1, 15}, new int[] {27, 1, 23});

		int[][] points = {
				// Spawn room, storage, switchboard, radio room.
				{5, 1, 5}, {9, 1, 10}, {2, 1, 11}, {14, 1, 5}, {19, 1, 6}, {17, 1, 11}, {25, 1, 6}, {30, 1, 10}, {39, 1, 6},
				// Corridor.
				{3, 1, 15}, {12, 1, 15}, {21, 1, 15}, {27, 1, 15}, {36, 1, 15}, {42, 1, 15},
				// Control room, loading bay, exit hall.
				{5, 1, 24}, {14, 1, 20}, {21, 1, 27}, {28, 1, 22}, {31, 1, 27}, {26, 1, 28}, {38, 1, 23}};

		for (int[] point : points) {
			map.searchPoint(point[0], point[1], point[2]);
		}

		map.forbid("duct", BARRIER_X, 1, 16, BARRIER_X, 1, 16);
	}

	/**
	 * Stage 5: containers to search for loot and a lock to pick.
	 * <ul>
	 *     <li>supply boxes: two in the storage, one by the north wall of the loading bay;</li>
	 *     <li>a nightstand by the beds of the spawn room, another in the control room;</li>
	 *     <li>a medicine cabinet on the north wall of the spawn room;</li>
	 *     <li>a strongbox with a padlock by the north wall of the loading bay: a lock pick opens it, then it is searched
	 *     like any box;</li>
	 *     <li>a side door between the control room and the loading bay (object {@code door_side}), bolted on the control
	 *     room's side: a lock pick opens it from there only — a short cut back to the bay, never a way round the card
	 *     reader (the first playtest of v0.1.0: lock picks open short cuts back and some boxes, not the way forward).</li>
	 * </ul>
	 * The radio room fills with gas from a broken pipe (the trial's script clouds whoever enters it).
	 */
	private static void gear(MapTemplate.Builder map) {
		container(map, PolnochBlocks.SUPPLY_BOX.defaultBlockState(), 13, 1, 6, Direction.EAST);
		container(map, PolnochBlocks.SUPPLY_BOX.defaultBlockState(), 20, 1, 5, Direction.WEST);
		container(map, PolnochBlocks.SUPPLY_BOX.defaultBlockState(), 25, 1, 18, Direction.SOUTH);
		container(map, PolnochBlocks.NIGHTSTAND.defaultBlockState(), 5, 1, COT_Z, Direction.NORTH);
		container(map, PolnochBlocks.NIGHTSTAND.defaultBlockState(), 10, 1, 19, Direction.WEST);
		container(map, PolnochBlocks.MEDICINE_CABINET.defaultBlockState(), 3, 2, 1, Direction.SOUTH);
		container(map, PolnochBlocks.STRONGBOX.defaultBlockState(), STRONGBOX_X, 1, STRONGBOX_Z, Direction.SOUTH);

		BlockState lower = PolnochBlocks.DOOR.defaultBlockState()
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
				.setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT)
				.setValue(BlockStateProperties.OPEN, false)
				.setValue(BlockStateProperties.POWERED, false)
				.setValue(InstituteDoorBlock.AJAR, false)
				.setValue(InstituteDoorBlock.LOCK, DoorLock.BOLTED)
				.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
		map.object("door_side", 11, 1, SIDE_DOOR_Z, lower);
		map.set(11, 2, SIDE_DOOR_Z, lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));

		// A broken pipe on the radio room's ceiling: the gas comes from here.
		map.set(40, 4, 6, Blocks.IRON_BARS.defaultBlockState());
	}

	private static void container(MapTemplate.Builder map, BlockState state, int x, int y, int z, Direction facing) {
		map.set(x, y, z, state.setValue(LootContainerBlock.FACING, facing).setValue(LootContainerBlock.OPEN, false));
	}

	/** A wall from (x1, z1) to (x2, z2): painted lower half, white upper half. */
	private static void wall(MapTemplate.Builder map, int x1, int z1, int x2, int z2) {
		map.fill(x1, 1, z1, x2, 2, z2, WALL_LOW);
		map.fill(x1, 3, z1, x2, 4, z2, WALL_HIGH);
	}

	private static void lights(MapTemplate.Builder map) {
		BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true);

		for (int x : new int[] {3, 10, 17, 24, 31, 38}) {
			map.set(x, 4, 15, lantern);
		}

		// The east half of the loading bay (the dock and the niche) has no lamp of its own: it is dark (stage 3).
		int[][] rooms = {{5, 6}, {16, 6}, {27, 6}, {38, 6}, {5, 23}, {17, 23}};

		for (int[] room : rooms) {
			map.set(room[0], 4, room[1], lantern);
		}

		// The exit hall is lit from the ceiling above the way out.
		map.set(38, 5, 27, Blocks.SEA_LANTERN.defaultBlockState());
		map.set(39, 5, 27, Blocks.SEA_LANTERN.defaultBlockState());
	}

	private static void spawnRoom(MapTemplate.Builder map) {
		map.spawn(3, 1, 5, 0.0F);
		map.spawn(8, 1, 5, 0.0F);
		map.spawn(3, 1, 9, 0.0F);
		map.spawn(8, 1, 9, 0.0F);

		// Benches along the west wall and a table with a "monitor".
		BlockState bench = Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);

		for (int z = 3; z <= 10; z++) {
			if (z != 7) {
				map.set(1, 1, z, bench);
			}
		}

		map.set(9, 1, 2, Blocks.SPRUCE_PLANKS.defaultBlockState());
		map.set(9, 2, 2, Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH));
	}

	private static void storage(MapTemplate.Builder map) {
		map.zone("storage", 12, 1, 1, 21, 4, 12);

		// Two shelf rows; the fuse slots are on top of them.
		map.fill(13, 1, 2, 20, 1, 2, SHELF);
		map.fill(13, 1, 9, 20, 1, 9, SHELF);
		map.fill(13, 3, 1, 20, 3, 1, Blocks.SPRUCE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP));

		for (int[] slot : new int[][] {{13, 2, 2}, {16, 2, 2}, {19, 2, 2}, {14, 2, 9}, {17, 2, 9}, {20, 2, 9}}) {
			map.slot("fuse", slot[0], slot[1], slot[2]);
		}

		// Boxes on the floor.
		map.set(12, 1, 12, Blocks.SPRUCE_LOG.defaultBlockState());
		map.set(12, 1, 11, Blocks.SPRUCE_LOG.defaultBlockState());
		map.set(12, 2, 12, Blocks.SPRUCE_LOG.defaultBlockState());

		// Crates stacked two high in the south-east corner, a ladder up their west side; a fuse and a key card may lie on top.
		map.fill(19, 1, 11, 21, 2, 12, Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
		BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
		map.set(18, 1, 12, ladder);
		map.set(18, 2, 12, ladder);
		map.slot("fuse", 20, 3, 11);
		map.slot("keycard", 21, 3, 12);
	}

	private static void switchboard(MapTemplate.Builder map) {
		// Fuse box on the north wall and the main switch next to it.
		// Waxed copper: the map must not change by itself (oxidation) during a round.
		map.object("fuse_box", 26, 2, 1, Blocks.COPPER_BULB.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.LIT, false));
		map.object("switch", 29, 2, 1, Blocks.LEVER.defaultBlockState()
				.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL)
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
				.setValue(BlockStateProperties.POWERED, false));

		// Cabinets along the wall.
		map.fill(23, 1, 1, 24, 3, 1, Blocks.IRON_BLOCK.defaultBlockState());
		map.fill(31, 1, 1, 32, 3, 1, Blocks.IRON_BLOCK.defaultBlockState());
		map.set(27, 1, 1, Blocks.IRON_BARS.defaultBlockState());

		// Work table with a fuse slot and a key card slot.
		map.set(24, 1, 10, SHELF);
		map.set(25, 1, 10, SHELF);
		map.slot("fuse", 24, 2, 10);
		map.slot("keycard", 25, 2, 10);

		// A broken panel with bare wires on the east wall: touching it gives a shock (the trial's script).
		map.set(32, 3, 6, Blocks.CONCRETE.red().defaultBlockState());
		map.object("shock_panel", 32, 2, 6, Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.WEST),
				"trial.polnoch.polygon_0.object.shock_panel");
	}

	private static void radioRoom(MapTemplate.Builder map) {
		map.zone("radio", 36, 1, 4, 41, 4, 9);
		map.fill(36, 0, 4, 41, 0, 9, Blocks.CONCRETE.orange().defaultBlockState());

		// Radio desk with "equipment".
		map.fill(37, 1, 1, 41, 1, 1, SHELF);
		map.set(37, 2, 1, Blocks.JUKEBOX.defaultBlockState());
		map.set(38, 2, 1, Blocks.NOTE_BLOCK.defaultBlockState());
		map.set(40, 2, 1, Blocks.NOTE_BLOCK.defaultBlockState());
		map.set(41, 2, 1, Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH));
		map.set(39, 2, 1, Blocks.SPRUCE_TRAPDOOR.defaultBlockState()
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
				.setValue(BlockStateProperties.HALF, Half.BOTTOM));

		// Side tables with a fuse slot and a key card slot.
		map.set(42, 1, 11, SHELF);
		map.slot("fuse", 42, 2, 11);
		map.set(35, 1, 11, SHELF);
		map.slot("keycard", 35, 2, 11);
	}

	private static void controlRoom(MapTemplate.Builder map) {
		// Four coloured buttons on the south wall; the colour plates are in the wall above them.
		String[] colours = {"red", "green", "blue", "yellow"};
		String[] labels = {"trial.polnoch.color.red", "trial.polnoch.color.green", "trial.polnoch.color.blue", "trial.polnoch.color.yellow"};
		Block[] plates = {Blocks.CONCRETE.red(), Blocks.CONCRETE.lime(), Blocks.CONCRETE.blue(), Blocks.CONCRETE.yellow()};
		BlockState button = Blocks.STONE_BUTTON.defaultBlockState()
				.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL)
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
				.setValue(BlockStateProperties.POWERED, false);

		for (int i = 0; i < colours.length; i++) {
			int x = 3 + i * 2;
			map.set(x, 3, SIZE_Z - 1, plates[i].defaultBlockState());
			map.object("button_" + colours[i], x, 2, SIZE_Z - 2, button, labels[i]);
		}

		// The note with the code lies on a lectern in the middle of the room.
		map.object("note", 5, 1, 23, Blocks.LECTERN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));

		// Desk with "monitors" along the west wall.
		map.fill(1, 1, 19, 1, 1, 21, SHELF);
		map.set(1, 2, 19, Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
		map.set(1, 2, 21, Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
	}

	private static void loadingBay(MapTemplate.Builder map) {
		map.object("crate", 14, 1, 26, Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
		map.zone("dock", 28, 1, 20, 31, 4, 27);
		map.fill(28, 0, 20, 31, 0, 27, Blocks.CONCRETE.yellow().defaultBlockState());

		// Stacks of logs: obstacles to carry the crate around.
		map.fill(19, 1, 20, 20, 2, 21, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
		map.fill(23, 1, 25, 24, 1, 28, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
		map.set(23, 2, 26, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
		map.fill(12, 1, 28, 13, 3, 29, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
	}

	private static void exitHall(MapTemplate.Builder map) {
		// Sealed double door from the corridor: the trial opens it when the exit stage starts.
		exitDoor(map, "exit_door_left", 38, DoorHingeSide.LEFT);
		exitDoor(map, "exit_door_right", 39, DoorHingeSide.RIGHT);
		map.zone("exit", 35, 1, 25, 42, 4, 29);
		map.fill(35, 0, 25, 42, 0, 29, Blocks.CONCRETE.lime().defaultBlockState());
	}

	private static void exitDoor(MapTemplate.Builder map, String objectId, int x, DoorHingeSide hinge) {
		BlockState lower = PolnochBlocks.DOOR.defaultBlockState()
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
				.setValue(BlockStateProperties.DOOR_HINGE, hinge)
				.setValue(BlockStateProperties.OPEN, false)
				.setValue(BlockStateProperties.POWERED, false)
				.setValue(InstituteDoorBlock.AJAR, false)
				.setValue(InstituteDoorBlock.LOCK, DoorLock.SEALED)
				.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
		map.object(objectId, x, 1, 17, lower);
		map.set(x, 2, 17, lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
	}
}
