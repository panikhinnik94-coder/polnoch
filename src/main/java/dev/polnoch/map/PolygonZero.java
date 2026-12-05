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

/**
 * «Полигон-0» — the test map of stage 1, built by code. A low concrete block of the Institute with a
 * corridor and eight rooms; every kind of objective object is here:
 *
 * <pre>
 *  z  x→  1........10 12.......21 23.......32 34.......43
 *  1      Spawn room   Storage     Switchboard Radio room
 *         (4 spawns)   (fuse slots)(fuse box,  (zone "radio")
 *                                   switch)
 * 13      ── wall ── openings to every room ─────────────
 * 14-16   corridor
 * 17      ── wall ── openings; double iron door to the exit
 * 18      Control      Loading bay (crate, zone "dock")    Exit hall
 * 29      (4 buttons, note)                                (zone "exit")
 * </pre>
 *
 * Fuse slots: 8 positions on shelves and tables (group "fuse"); a round picks some of them by its seed.
 */
public final class PolygonZero {
	public static final Identifier ID = Polnoch.id("polygon_0");

	public static final int SIZE_X = 45;
	public static final int SIZE_Y = 6;
	public static final int SIZE_Z = 31;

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
		return map.build();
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

		int[][] rooms = {{5, 6}, {16, 6}, {27, 6}, {38, 6}, {5, 23}, {17, 23}, {27, 23}};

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

		// Work table with a fuse slot.
		map.set(24, 1, 10, SHELF);
		map.set(25, 1, 10, SHELF);
		map.slot("fuse", 24, 2, 10);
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

		// Side table with a fuse slot.
		map.set(42, 1, 11, SHELF);
		map.slot("fuse", 42, 2, 11);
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
		// Double iron door from the corridor: opens when the exit stage starts.
		door(map, "exit_door_left", 38, DoorHingeSide.LEFT);
		door(map, "exit_door_right", 39, DoorHingeSide.RIGHT);
		map.zone("exit", 35, 1, 25, 42, 4, 29);
		map.fill(35, 0, 25, 42, 0, 29, Blocks.CONCRETE.lime().defaultBlockState());
	}

	private static void door(MapTemplate.Builder map, String objectId, int x, DoorHingeSide hinge) {
		BlockState lower = Blocks.IRON_DOOR.defaultBlockState()
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
				.setValue(BlockStateProperties.DOOR_HINGE, hinge)
				.setValue(BlockStateProperties.OPEN, false)
				.setValue(BlockStateProperties.POWERED, false)
				.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
		map.object(objectId, x, 1, 17, lower);
		map.set(x, 2, 17, lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
	}
}
