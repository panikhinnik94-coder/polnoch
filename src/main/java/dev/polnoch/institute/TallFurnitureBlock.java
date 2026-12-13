package dev.polnoch.institute;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * Furniture two blocks high (stage 23): open shelves of files, a steel cabinet with glass above. Each block is one half
 * ({@code half}); a block placed on top of the same furniture becomes its upper half.
 */
public final class TallFurnitureBlock extends FurnitureBlock {
	public static final EnumProperty<Tier> HALF = EnumProperty.create("half", Tier.class);

	public TallFurnitureBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.NORTH).setValue(HALF, Tier.LOWER));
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

		BlockPos below = context.getClickedPos().below();
		boolean onTop = context.getLevel().getBlockState(below).is(this);
		return placed.setValue(HALF, onTop ? Tier.UPPER : Tier.LOWER);
	}
}
