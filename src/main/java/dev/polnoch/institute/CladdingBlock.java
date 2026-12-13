package dev.polnoch.institute;

import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.institute.InstituteEnums.CladdingMark;
import dev.polnoch.institute.InstituteEnums.CladdingMaterial;

/**
 * «Облицовка» (stage 23): tiles, plaster or bare concrete laid over the inside of a room's walls — a plate on each side
 * of its block where a wall is ({@code north} … {@code west}: the wall is on that side). A wall block is shared by the
 * two rooms it parts, so the tiles of a morgue go on its own side and the corridor keeps its paint. Nothing stops a body
 * or light here: the plates are a picture on the wall, worn as the walls are, with damp, rust or a crack on them.
 */
public final class CladdingBlock extends Block {
	public static final EnumProperty<CladdingMaterial> MATERIAL = EnumProperty.create("material", CladdingMaterial.class);
	public static final EnumProperty<Wear> WEAR = WornBlock.WEAR;
	public static final EnumProperty<CladdingMark> MARK = EnumProperty.create("mark", CladdingMark.class);
	public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
	public static final BooleanProperty EAST = BlockStateProperties.EAST;
	public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
	public static final BooleanProperty WEST = BlockStateProperties.WEST;
	private static final Map<Direction, BooleanProperty> SIDES = Map.of(Direction.NORTH, NORTH, Direction.EAST, EAST, Direction.SOUTH, SOUTH,
			Direction.WEST, WEST);
	private static final Map<Direction, VoxelShape> PLATES = Map.of(
			Direction.NORTH, Block.box(0, 0, 0, 16, 16, 0.5),
			Direction.SOUTH, Block.box(0, 0, 15.5, 16, 16, 16),
			Direction.WEST, Block.box(0, 0, 0, 0.5, 16, 16),
			Direction.EAST, Block.box(15.5, 0, 0, 16, 16, 16));

	public CladdingBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(MATERIAL, CladdingMaterial.TILE).setValue(WEAR, Wear.INTACT)
				.setValue(MARK, CladdingMark.NONE).setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, true).setValue(WEST, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(MATERIAL, WEAR, MARK, NORTH, EAST, SOUTH, WEST);
	}

	/** Placed by hand: a plate on the wall the player looks at. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);

		if (placed == null) {
			return null;
		}

		Direction wall = context.getHorizontalDirection();
		return placed.setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false).setValue(WEST, false).setValue(SIDES.get(wall), true);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		VoxelShape shape = Shapes.empty();

		for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
			if (state.getValue(side.getValue())) {
				shape = Shapes.or(shape, PLATES.get(side.getKey()));
			}
		}

		return shape.isEmpty() ? PLATES.get(Direction.SOUTH) : shape;
	}
}
