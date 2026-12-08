package dev.polnoch.trap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * «Капкан» (stage 7): steel jaws on the floor. Open ({@code open}), it waits; a player who steps in is held until a
 * teammate opens it or they pick it open with a lock pick ({@code dev.polnoch.trial.Traps}). Nothing to bump into.
 */
public final class BearTrapBlock extends Block {
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

	private static final VoxelShape OPEN_SHAPE = Block.box(1, 0, 1, 15, 2, 15);
	private static final VoxelShape SHUT_SHAPE = Block.box(3, 0, 5, 13, 5, 11);

	public BearTrapBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(OPEN, true));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(OPEN);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(OPEN) ? OPEN_SHAPE : SHUT_SHAPE;
	}
}
