package dev.polnoch.prop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * «Стойка капельницы» (stage 15): a thin steel pole on a cross of feet with a drip bag on its hook. Nothing to bump into
 * — whoever walks into it upright knocks it over with a clatter heard far off ({@code dev.polnoch.trial.RoundProps}); a
 * crouching player edges past it. Once it lies on the floor ({@code fallen}) it is quiet.
 */
public final class IvStandBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty FALLEN = BooleanProperty.create("fallen");

	private static final VoxelShape STANDING = Shapes.or(Block.box(7, 0, 7, 9, 16, 9), Block.box(4, 0, 4, 12, 1, 12));
	private static final VoxelShape FALLEN_ALONG_X = Block.box(0, 0, 6, 16, 3, 10);
	private static final VoxelShape FALLEN_ALONG_Z = Block.box(6, 0, 0, 10, 3, 16);

	public IvStandBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(FALLEN, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, FALLEN);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		if (!state.getValue(FALLEN)) {
			return STANDING;
		}

		return state.getValue(FACING).getAxis() == Direction.Axis.X ? FALLEN_ALONG_X : FALLEN_ALONG_Z;
	}

	/** Whether this block is an IV stand still on its feet. */
	public static boolean standing(BlockState state) {
		return state.getBlock() instanceof IvStandBlock && !state.getValue(FALLEN);
	}
}
