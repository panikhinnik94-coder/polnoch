package dev.polnoch.institute;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Furniture of the Institute with a shape of its own and no state (stage 23): a bench (a low seat one stands on, like a
 * slab), an enamel bucket with a mop.
 */
public final class ShapedBlock extends Block {
	private final VoxelShape shape;

	/** {@code box}: {x1, y1, z1, x2, y2, z2} in pixels. */
	public ShapedBlock(Properties properties, double... box) {
		super(properties);
		this.shape = Block.box(box[0], box[1], box[2], box[3], box[4], box[5]);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shape;
	}
}
