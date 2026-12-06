package dev.polnoch.stealth.block;


import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.stealth.HidingKind;

/**
 * «Ящик» — a big wooden crate with a lid, a hiding spot: a player curls up inside (lying low) and looks out between the
 * boards. Hollow like the locker: the walls are one pixel thick, the lid shuts it. Getting in and out
 * is a held interaction of the round; the lid is up only while someone does it.
 */
public final class CrateBlock extends Block implements HidingBlock {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

	/** The four walls; the player lies on the floor under the crate (the model draws a bottom). */
	private static final VoxelShape BOX = Shapes16.union(
			Block.box(0, 0, 0, 1, 15, 16),
			Block.box(15, 0, 0, 16, 15, 16),
			Block.box(0, 0, 0, 16, 15, 1),
			Block.box(0, 0, 15, 16, 15, 16));
	private static final VoxelShape SHUT = Shapes.or(BOX, Block.box(0, 15, 0, 16, 16, 16)).optimize();

	public CrateBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(OPEN, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, OPEN);
	}

	@Override
	public HidingKind kind() {
		return HidingKind.CRATE;
	}

	@Override
	public BlockPos spot(BlockState state, BlockPos pos) {
		return pos.immutable();
	}

	@Override
	public Direction front(BlockState state) {
		return state.getValue(FACING);
	}

	@Override
	public boolean closed(BlockState state) {
		return !state.getValue(OPEN);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	/**
	 * Shut, the outline is the hollow box: a player curled up inside aims at the inner side of the lid. Open (while
	 * someone gets in or out), the whole block.
	 */
	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(OPEN) ? Shapes.block() : SHUT;
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(OPEN) ? BOX : SHUT;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.CONSUME;
	}

	public static void setLid(Level level, BlockPos pos, boolean open) {
		BlockState state = level.getBlockState(pos);

		if (state.getBlock() instanceof CrateBlock && state.getValue(OPEN) != open) {
			level.setBlock(pos, state.setValue(OPEN, open), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
	}
}
