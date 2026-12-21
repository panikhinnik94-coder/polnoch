package dev.polnoch.foundry;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Stage 16: «Шлак» — a crust of slag still glowing under its cracks, by the cupola and the pouring pit, and where a pour
 * went wrong. A heat zone ({@code dev.polnoch.trial.RoundHeat}); nothing collides with it.
 */
public final class SlagBlock extends Block {
	/** The block light of glowing slag. */
	public static final int LIGHT = 9;
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 2, 16);

	public SlagBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
