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

import dev.polnoch.institute.InstituteEnums.WallMark;
import dev.polnoch.stealth.block.Shapes16;

/**
 * «След на стене» (stage 23): rust running down, a crack, damp with mould at its edge, soot, scratches — drawn on the
 * wall behind it ({@code facing} points away from the wall). No naturalism: nothing here is blood.
 */
public final class WallMarkBlock extends Block {
	public static final EnumProperty<WallMark> MARK = EnumProperty.create("mark", WallMark.class);
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public WallMarkBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(MARK, WallMark.DRIP).setValue(FACING, Direction.NORTH));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, Shapes16.box(facing, 0, 0, 15.5, 16, 16, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(MARK, FACING);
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
