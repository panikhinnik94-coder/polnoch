package dev.polnoch.archive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;

import dev.polnoch.institute.FurnitureBlock;
import dev.polnoch.institute.Tier;

/**
 * Stage 17: «Станция пневмопочты» — a desk of the pneumatic post with its brass mouth over it ({@code half}). While there
 * is pressure in the line its green lamp burns ({@code ready}) and a capsule can go
 * ({@code dev.polnoch.objective.PostTask}).
 */
public final class PostStationBlock extends FurnitureBlock {
	public static final EnumProperty<Tier> HALF = EnumProperty.create("half", Tier.class);
	public static final BooleanProperty READY = BooleanProperty.create("ready");
	/** The block light of the green lamp. */
	public static final int LIGHT = 4;

	public PostStationBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, Tier.LOWER).setValue(READY, false));
	}

	public static int light(BlockState state) {
		return state.getValue(READY) ? LIGHT : 0;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(HALF, READY);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);

		if (placed == null) {
			return null;
		}

		BlockPos below = context.getClickedPos().below();
		return placed.setValue(HALF, context.getLevel().getBlockState(below).is(this) ? Tier.UPPER : Tier.LOWER);
	}
}
