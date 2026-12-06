package dev.polnoch.stealth.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A thin layer on the floor that makes footsteps loud: «битое стекло» (broken glass, also left by a thrown bottle) and
 * «лужа» (a puddle). One pixel high, nothing to bump into; the footsteps read the layer under the feet
 * ({@code dev.polnoch.stealth.Surface}).
 */
public final class LayerBlock extends Block {
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 1, 16);

	public LayerBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
