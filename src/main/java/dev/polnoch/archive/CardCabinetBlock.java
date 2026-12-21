package dev.polnoch.archive;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

import dev.polnoch.institute.FurnitureBlock;

/**
 * Stage 17: «Каталожный шкаф» — a cabinet of small drawers full of cards. A {@code plate} (1 «А–Г», 2 «Д–К», 3 «Л–П»,
 * 4 «Р–У», 5 «Ф–Я»; 0 — none) marks the big drawer of its letters: the drawers of the task «Каталог»
 * ({@code dev.polnoch.objective.CatalogTask}); pulled out, it is {@code open}.
 */
public final class CardCabinetBlock extends FurnitureBlock {
	/** The drawers with letters of one cabinet. */
	public static final int PLATES = 5;
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
	public static final IntegerProperty PLATE = IntegerProperty.create("plate", 0, PLATES);

	public CardCabinetBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(OPEN, false).setValue(PLATE, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(OPEN, PLATE);
	}
}
