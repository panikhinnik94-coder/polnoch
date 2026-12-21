package dev.polnoch.archive;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Stage 17: «Труба пневмопочты» — a brass tube of the pneumatic post along {@code axis}; nothing to bump into. */
public final class PostTubeBlock extends RotatedPillarBlock {
	private static final Map<Direction.Axis, VoxelShape> SHAPES = new EnumMap<>(Map.of(
			Direction.Axis.X, Block.box(0, 5, 5, 16, 11, 11),
			Direction.Axis.Y, Block.box(5, 0, 5, 11, 16, 11),
			Direction.Axis.Z, Block.box(5, 5, 0, 11, 11, 16)));

	public PostTubeBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES.get(state.getValue(AXIS));
	}
}
