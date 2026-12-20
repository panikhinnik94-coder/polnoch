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

import dev.polnoch.institute.InstituteEnums.BarsPaint;

/**
 * «Решётка» (stage 23): steel bars across their block along {@code axis} — over a window, a hatch, a cashier's window,
 * the railing of a stair. Nobody walks through them; light and sight pass between the rods. v0.6.4: {@code paint} — dark
 * steel, or red (the railings of the fire stairs, which differ from the service stairs at a glance).
 */
public class BarsBlock extends Block {
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	public static final EnumProperty<BarsPaint> PAINT = EnumProperty.create("paint", BarsPaint.class);
	protected static final VoxelShape ALONG_X = Block.box(0, 0, 7, 16, 16, 9);
	protected static final VoxelShape ALONG_Z = Block.box(7, 0, 0, 9, 16, 16);

	public BarsBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(PAINT, BarsPaint.STEEL));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AXIS, PAINT);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(AXIS, context.getHorizontalDirection().getClockWise().getAxis());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(AXIS) == Direction.Axis.X ? ALONG_X : ALONG_Z;
	}
}
