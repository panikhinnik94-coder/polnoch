package dev.polnoch.archive;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import dev.polnoch.institute.Wear;
import dev.polnoch.institute.WornBlock;

/**
 * Stage 17, «Архив «Тишина»»: the parquet of the reading halls and the stacks. A board that {@code creaks} has risen and
 * lies askew — whoever looks where they step sees it and walks past; a foot on it is a noise of its own
 * ({@code dev.polnoch.trial.RoundArchive}).
 */
public final class ParquetBlock extends WornBlock {
	public static final BooleanProperty CREAKY = BooleanProperty.create("creaky");

	public ParquetBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(WEAR, Wear.INTACT).setValue(CREAKY, false));
	}

	/** Whether this is a board that creaks. */
	public static boolean creaks(BlockState state) {
		return state.getBlock() instanceof ParquetBlock && state.getValue(CREAKY);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(CREAKY);
	}
}
