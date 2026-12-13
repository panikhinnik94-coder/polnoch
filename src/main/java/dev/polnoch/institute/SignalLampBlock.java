package dev.polnoch.institute;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * «Сигнальная лампа» (stage 23): a panel with a signal lamp in a wall — the light of a fuse box that comes on with the
 * power. A whole block; while {@code lit} it gives {@link #LIGHT} and is drawn at full brightness.
 */
public final class SignalLampBlock extends Block {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	/** The block light of a lit signal lamp. */
	public static final int LIGHT = 10;

	public SignalLampBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(LIT, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LIT);
	}
}
