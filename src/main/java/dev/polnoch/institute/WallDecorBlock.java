package dev.polnoch.institute;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.stealth.block.Shapes16;

/**
 * Something on a wall of the Institute (stage 23): a cast-iron radiator, pipes under the ceiling, a ventilation grille.
 * {@code facing} points away from the wall; the shape is given as drawn facing north (the wall to the south) and turned.
 * Whether one bumps into it is the block's properties (a radiator yes, pipes and grilles no).
 */
public class WallDecorBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	/** {@code box}: {x1, y1, z1, x2, y2, z2} in pixels, facing north. */
	public WallDecorBlock(Properties properties, double... box) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, Shapes16.box(facing, box[0], box[1], box[2], box[3], box[4], box[5]));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(FACING));
	}
}
