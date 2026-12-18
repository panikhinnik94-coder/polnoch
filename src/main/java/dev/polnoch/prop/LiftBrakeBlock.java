package dev.polnoch.prop;

import java.util.EnumMap;
import java.util.Map;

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

import dev.polnoch.stealth.block.Shapes16;

/**
 * «Рычаг растормаживания» (v0.6.1): the brake lever of the lift's winch, a steel lever with a red knob standing out of
 * the floor of the machine room. Thrown forward ({@code released}), it holds the shoes of the brake off the drum, and the
 * winch can be turned by hand; the scenario throws it (a task of the trial, a hold of the use button). Something to walk
 * round, not into.
 */
public final class LiftBrakeBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty RELEASED = BooleanProperty.create("released");

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public LiftBrakeBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(RELEASED, false));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			// The foot and the lever's own column (it leans either way inside it).
			this.shapes.put(facing, Shapes16.union(Shapes16.box(facing, 4, 0, 4, 12, 3, 12), Shapes16.box(facing, 5, 3, 3, 11, 15, 13)));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, RELEASED);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(FACING));
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.CONSUME;
	}
}
