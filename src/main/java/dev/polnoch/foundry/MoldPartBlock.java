package dev.polnoch.foundry;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Stage 16: «Деталь литейной формы» — a heavy cast-iron flask with lifting lugs, too heavy to carry: the crane takes it
 * to the mould pit ({@code dev.polnoch.objective.CraneTask}). It stands in its cell like a crate.
 */
public final class MoldPartBlock extends Block {
	private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 13, 15);

	public MoldPartBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
