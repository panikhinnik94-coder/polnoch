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
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.stealth.HidingKind;

/**
 * «Койка» — an iron hospital bed on legs, one block. Its frame is 10 pixels above the floor, high enough for a player
 * lying low (0.6 blocks) to crawl under it and hide. Two in a row make a long bed.
 */
public final class CotBlock extends Block implements HidingBlock {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

	/** The frame and mattress (10–14 px) on four legs in the corners. */
	private static final VoxelShape SHAPE = Shapes16.union(
			Block.box(0, 10, 0, 16, 14, 16),
			Block.box(1, 0, 1, 3, 10, 3),
			Block.box(13, 0, 1, 15, 10, 3),
			Block.box(1, 0, 13, 3, 10, 15),
			Block.box(13, 0, 13, 15, 10, 15));

	public CotBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	public HidingKind kind() {
		return HidingKind.UNDER_BED;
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
		return false;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.CONSUME;
	}
}
