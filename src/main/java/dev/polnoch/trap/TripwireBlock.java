package dev.polnoch.trap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * «Растяжка» (stage 6): a wire at ankle height with empty bottles on it, stretched across a corridor or a doorway
 * along {@code axis}. Nothing to bump into; the round ({@code dev.polnoch.trial.Traps}) knows where the wires hang,
 * rings the bottles when a player walks into one and takes the wire down. A crouching player steps over it.
 */
public final class TripwireBlock extends Block {
	/** The direction the wire runs in, from wall to wall. */
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;

	private static final VoxelShape ALONG_X = Block.box(0, 0, 6, 16, 6, 10);
	private static final VoxelShape ALONG_Z = Block.box(6, 0, 0, 10, 6, 16);

	public TripwireBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(AXIS, Direction.Axis.X));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AXIS);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(AXIS) == Direction.Axis.X ? ALONG_X : ALONG_Z;
	}
}
