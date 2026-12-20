package dev.polnoch.prop;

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
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * «Каталка» (stage 15): a hospital gurney on wheels, one block, its sheet 14 pixels up. It stands in the way: a player
 * pushes it a block further (a click, it rattles) or vaults over it; an enemy has to shove it out of its way, which
 * takes a moment and is loud ({@link Gurneys}). Pushed into a doorway, it holds a chase back.
 *
 * <p>v0.6.4 (stage 24, the hospital's own traps): {@code tray} — a kidney dish of instruments on the edge of the sheet
 * («поднос с инструментами на краю каталки»). It is a trap of the round ({@code dev.polnoch.trial.Traps}): it clatters
 * down when the gurney is brushed upright, vaulted over, pushed or shoved; a moved gurney never carries it along.
 */
public final class GurneyBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty TRAY = BooleanProperty.create("tray");

	/** Up to the sheet: something to vault over (higher than a step, lower than 1.6). */
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 14, 16);

	public GurneyBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(TRAY, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, TRAY);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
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
