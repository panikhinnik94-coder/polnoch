package dev.polnoch.institute;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

import dev.polnoch.institute.InstituteEnums.WindowKind;

/**
 * «Окно» (stage 23): a window two blocks high set in a wall — its glass painted over from inside with bars before it,
 * or boarded up. The pavilion is underground: there is nothing behind it, and it is a whole block of wall.
 */
public final class WindowBlock extends Block {
	public static final EnumProperty<WindowKind> KIND = EnumProperty.create("kind", WindowKind.class);
	public static final EnumProperty<Tier> PART = EnumProperty.create("part", Tier.class);

	public WindowBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(KIND, WindowKind.PAINTED).setValue(PART, Tier.LOWER));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(KIND, PART);
	}
}
