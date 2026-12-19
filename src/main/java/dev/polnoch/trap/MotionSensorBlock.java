package dev.polnoch.trap;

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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.stealth.block.Shapes16;

/**
 * «Датчик движения» (v0.6.4, the hospital's own trap): a plastic box with a ribbed lens under the ceiling, a caged lamp
 * under it ({@code facing} points away from the wall). Whoever moves in front of it gets the lamp lit over them
 * ({@code dev.polnoch.trial.Traps}: a source of the round's light field; {@code lit} only draws the lamp burning). Right
 * under it it sees nothing; a player can cut its wire from there.
 */
public final class MotionSensorBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty LIT = BlockStateProperties.LIT;

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public MotionSensorBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			// Drawn facing north, the box on the wall to the south.
			this.shapes.put(facing, Shapes16.box(facing, 4, 2, 10, 12, 15, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, LIT);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(FACING));
	}
}
