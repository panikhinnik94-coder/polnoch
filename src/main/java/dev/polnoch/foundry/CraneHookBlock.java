package dev.polnoch.foundry;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Stage 16: «Крюк крана» — the hook and its chains over a part the slinger has hooked, carried along with it. Nothing
 * collides with it.
 */
public final class CraneHookBlock extends Block {
	private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 16, 11);

	public CraneHookBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
