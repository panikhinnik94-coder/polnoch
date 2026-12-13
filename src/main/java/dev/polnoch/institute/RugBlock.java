package dev.polnoch.institute;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;

import dev.polnoch.institute.InstituteEnums.RugColor;

/**
 * «Ковровая дорожка» (stage 23): a corridor runner, red, green or grey, its stripes along {@code axis}. Quiet underfoot
 * like any carpet (the surface tag {@code polnoch:surface/carpet}).
 */
public final class RugBlock extends CarpetBlock {
	public static final EnumProperty<RugColor> COLOR = EnumProperty.create("color", RugColor.class);
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;

	public RugBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(COLOR, RugColor.RED).setValue(AXIS, Direction.Axis.Z));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(COLOR, AXIS);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(AXIS, context.getHorizontalDirection().getAxis());
	}
}
