package dev.polnoch.institute;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * «Линолеум» (stage 23): the floor of wards and offices, brown or grey; quiet underfoot (the surface tag
 * {@code polnoch:surface/linoleum}). Like every floor of the set, its underside is the whitewashed ceiling of the room
 * below.
 */
public final class LinoleumBlock extends Block {
	public static final EnumProperty<InstituteEnums.FloorColor> COLOR = EnumProperty.create("color", InstituteEnums.FloorColor.class);
	public static final EnumProperty<Wear> WEAR = WornBlock.WEAR;

	public LinoleumBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(COLOR, InstituteEnums.FloorColor.BROWN).setValue(WEAR, Wear.INTACT));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(COLOR, WEAR);
	}
}
