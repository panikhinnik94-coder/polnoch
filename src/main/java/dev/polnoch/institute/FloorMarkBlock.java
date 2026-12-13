package dev.polnoch.institute;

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

import dev.polnoch.institute.InstituteEnums.FloorMark;

/**
 * «След на полу» (stage 23): dirt, a dark stain, drag marks, scratches, fallen plaster, papers — drawn over the floor,
 * nothing to bump into and no sound of its own (footsteps go by the floor under it). {@code facing} turns the marks
 * that have a direction (drag marks run along it).
 */
public final class FloorMarkBlock extends Block {
	public static final EnumProperty<FloorMark> MARK = EnumProperty.create("mark", FloorMark.class);
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 0.5, 16);

	public FloorMarkBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(MARK, FloorMark.DIRT).setValue(FACING, Direction.NORTH));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(MARK, FACING);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(FACING, context.getHorizontalDirection());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
