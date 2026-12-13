package dev.polnoch.institute;

import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * «Ширма» (stage 23): a hospital screen two blocks high, grey-white cloth on a steel frame, standing across its block
 * along {@code axis}; a block placed on top of a screen is its upper half.
 */
public final class ScreenBlock extends BarsBlock {
	public static final EnumProperty<Tier> HALF = TallFurnitureBlock.HALF;

	public ScreenBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(AXIS, net.minecraft.core.Direction.Axis.X).setValue(HALF, Tier.LOWER));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(HALF);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);

		if (placed == null) {
			return null;
		}

		boolean onTop = context.getLevel().getBlockState(context.getClickedPos().below()).is(this);
		return placed.setValue(HALF, onTop ? Tier.UPPER : Tier.LOWER);
	}
}
