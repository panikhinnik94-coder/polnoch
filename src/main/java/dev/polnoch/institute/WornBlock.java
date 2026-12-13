package dev.polnoch.institute;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * A surface of the Institute of one material (stage 23): tiled, plastered or concrete walls, tiled, terrazzo, concrete
 * and steel floors. Its only property is how worn it is; the block state picks one of several drawings of each wear
 * by position, so no pattern repeats block after block.
 */
public class WornBlock extends Block {
	public static final EnumProperty<Wear> WEAR = EnumProperty.create("wear", Wear.class);

	public WornBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(WEAR, Wear.INTACT));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(WEAR);
	}
}
