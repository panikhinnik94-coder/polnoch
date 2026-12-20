package dev.polnoch.foundry;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Stage 16: «Угли» — what the red-hot poker of the Stoker leaves on the floor behind him («раскалённая кочерга оставляет
 * горящие следы»): glowing embers that light whoever crosses them and burn whoever stands in them (a heat zone,
 * {@code dev.polnoch.trial.RoundHeat}), and die down: {@code age} 0 is fresh, 2 almost out; then they are gone.
 */
public final class EmbersBlock extends Block {
	public static final IntegerProperty AGE = IntegerProperty.create("age", 0, 2);
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 1, 16);

	public EmbersBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(AGE, 0));
	}

	/** The block light of embers by their age. */
	public static int light(BlockState state) {
		return switch (state.getValue(AGE)) {
			case 0 -> 8;
			case 1 -> 6;
			default -> 4;
		};
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AGE);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
