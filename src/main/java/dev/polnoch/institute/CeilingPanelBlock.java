package dev.polnoch.institute;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * «Подвесной потолок» (stage 23): a mineral panel one pixel thick at the top of its cell, in a grid of T-bars. A room
 * with a suspended ceiling has a row of these under its real ceiling; where a panel fell out there is a dark gap. The
 * panel shuts the light of the room off from the space above it (its shape occludes light upwards), so a gap looks
 * into the dark. Nothing collides with it.
 */
public final class CeilingPanelBlock extends Block {
	public static final EnumProperty<Wear> WEAR = WornBlock.WEAR;
	private static final VoxelShape SHAPE = Block.box(0, 15, 0, 16, 16, 16);

	public CeilingPanelBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(WEAR, Wear.INTACT));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(WEAR);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected boolean useShapeForLightOcclusion(BlockState state) {
		return true;
	}
}
