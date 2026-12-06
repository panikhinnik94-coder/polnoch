package dev.polnoch.gear;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * «Капкан» on the floor (stage 5, the module «Капкан»): open steel jaws two pixels high, nothing to bump into. The round
 * ({@link Modules}) knows whose it is and holds the first enemy that steps in.
 */
public final class SnareBlock extends Block {
	private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 2, 14);

	public SnareBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
