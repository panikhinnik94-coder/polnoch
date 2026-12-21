package dev.polnoch.archive;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Stage 17: «Читальная лампа» — a brass lamp with a green shade on a table of the reading halls. A click lights it or puts
 * it out ({@code dev.polnoch.trial.RoundArchive}): an island of light to read by — the Librarian does not see it, her
 * archivists do.
 */
public final class ReadingLampBlock extends Block {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	/** The block light of a lit lamp. */
	public static final int LIGHT = 10;
	private static final VoxelShape SHAPE = Block.box(2, 0, 4, 14, 11, 12);

	public ReadingLampBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(LIT, false));
	}

	public static int light(BlockState state) {
		return state.getValue(LIT) ? LIGHT : 0;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LIT);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
