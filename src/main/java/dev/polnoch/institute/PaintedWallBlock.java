package dev.polnoch.institute;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * «Крашеная стена» (stage 23): the two-coloured wall of the Institute — oil paint up to 1.5 m with a baseboard at the
 * floor, a dark border line, whitewash above. A wall is three of these on top of each other: {@code low}, {@code band},
 * {@code high} and more {@code high}. Placed by hand (the map editor), a block takes its part and paint from the wall
 * under it, so a wall built up from the floor comes out right.
 */
public final class PaintedWallBlock extends Block {
	public static final EnumProperty<Paint> PAINT = EnumProperty.create("paint", Paint.class);
	public static final EnumProperty<WallPart> PART = EnumProperty.create("part", WallPart.class);
	public static final EnumProperty<Wear> WEAR = WornBlock.WEAR;

	public PaintedWallBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(PAINT, Paint.GREEN).setValue(PART, WallPart.LOW).setValue(WEAR, Wear.INTACT));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(PAINT, PART, WEAR);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);

		if (placed == null) {
			return null;
		}

		BlockPos below = context.getClickedPos().below();
		BlockState under = context.getLevel().getBlockState(below);

		if (under.getBlock() instanceof PaintedWallBlock) {
			return placed.setValue(PAINT, under.getValue(PAINT)).setValue(PART, under.getValue(PART).above());
		}

		return placed.setValue(PART, WallPart.LOW);
	}
}
