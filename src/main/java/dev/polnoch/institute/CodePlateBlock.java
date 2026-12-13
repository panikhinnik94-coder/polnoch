package dev.polnoch.institute;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

import dev.polnoch.institute.InstituteEnums.PlateColor;

/** «Табличка кодового замка» (stage 23): a coloured steel plate by a button of a code lock; the colours are the code. */
public final class CodePlateBlock extends Block {
	public static final EnumProperty<PlateColor> COLOR = EnumProperty.create("color", PlateColor.class);

	public CodePlateBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(COLOR, PlateColor.RED));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(COLOR);
	}
}
