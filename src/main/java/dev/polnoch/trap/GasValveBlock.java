package dev.polnoch.trap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * «Газ» (stage 7): a stub of pipe out of the floor with a red valve wheel. Whoever comes near lets the gas out
 * ({@code dev.polnoch.trial.Traps}): a cloud that clouds the mind; turned shut in time, it stays quiet. Nothing to bump
 * into. Its smoke and colours on the screen are stage 9's business.
 */
public final class GasValveBlock extends Block {
	private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 7, 11);

	public GasValveBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
