package dev.polnoch.institute;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * «Ширма» (stage 23): a hospital screen two blocks high, grey-white cloth on a steel frame, its cloth across
 * {@code axis}; a block placed on top of a screen is its upper half. It fills its block like the wall of a niche (the
 * maps hide dark niches behind screens): nothing passes it, not even light.
 */
public final class ScreenBlock extends Block {
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	public static final EnumProperty<Tier> HALF = TallFurnitureBlock.HALF;

	public ScreenBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(HALF, Tier.LOWER));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AXIS, HALF);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);

		if (placed == null) {
			return null;
		}

		boolean onTop = context.getLevel().getBlockState(context.getClickedPos().below()).is(this);
		return placed.setValue(AXIS, context.getHorizontalDirection().getClockWise().getAxis()).setValue(HALF, onTop ? Tier.UPPER : Tier.LOWER);
	}
}
