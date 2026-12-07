package dev.polnoch.gear;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * «Железный ящик»: a steel box with a padlock, the container a lock pick is for (the first playtest of v0.1.0: lock
 * picks open short cuts back and some boxes of supplies, never the way forward). Locked, it cannot be searched; a
 * player with a lock pick picks the padlock with the same little game as a door's, and then searches it like any
 * other container. Its loot table ({@code loot.tables.strongbox} of the trial) is the richest of a trial.
 */
public final class StrongboxBlock extends LootContainerBlock {
	public static final BooleanProperty LOCKED = BlockStateProperties.LOCKED;

	public StrongboxBlock(Properties properties) {
		super(properties, ContainerKind.STRONGBOX);
		registerDefaultState(defaultBlockState().setValue(LOCKED, true));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(LOCKED);
	}

	/** Whether the block at {@code pos} is a strongbox with its padlock still on. */
	public static boolean locked(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.getBlock() instanceof StrongboxBlock && state.getValue(LOCKED);
	}

	/** The padlock comes off. */
	public static void unlock(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);

		if (state.getBlock() instanceof StrongboxBlock && state.getValue(LOCKED)) {
			level.setBlock(pos, state.setValue(LOCKED, false), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
	}
}
