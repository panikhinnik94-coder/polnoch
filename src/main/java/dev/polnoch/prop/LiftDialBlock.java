package dev.polnoch.prop;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.stealth.block.Shapes16;

/**
 * «Указатель этажей» (v0.6.1): the half-round dial of an old lift with a needle over «П 1 2 3», two blocks wide on a wall
 * ({@code part} 0 on the reader's left). It hangs over the doors of the lift on its landings, in its cabins and in the
 * machine room; the needle ({@code pos}: the height of the cabin in quarters of a floor, 0 the basement, 12 the third
 * floor) follows the cabin as the winch turns ({@code dev.polnoch.trial.RoundLift}). Mechanical: it works in the dark.
 */
public final class LiftDialBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final IntegerProperty PART = IntegerProperty.create("part", 0, 1);
	/** Quarters of a floor: the dial shows four stops. */
	public static final int STEPS = 12;
	public static final IntegerProperty POS = IntegerProperty.create("pos", 0, STEPS);

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public LiftDialBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, 0).setValue(POS, STEPS));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, Shapes16.box(facing, 0, 4, 15, 16, 16, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, PART, POS);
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

	/**
	 * Sets the needle of the dial whose left part is at {@code pos} (both of its blocks). Nothing if no dial is there.
	 * Whether the needle moved.
	 */
	public static boolean show(Level level, BlockPos pos, int value) {
		BlockState left = level.getBlockState(pos);

		if (!(left.getBlock() instanceof LiftDialBlock)) {
			return false;
		}

		int needle = Math.clamp(value, 0, STEPS);
		boolean moved = false;
		// The reader faces the dial: its right hand is the facing turned counterclockwise (a dial facing south is read
		// looking north, and the right is east).
		Direction right = left.getValue(FACING).getCounterClockWise();

		for (BlockPos at : new BlockPos[] {pos, pos.relative(right)}) {
			BlockState state = level.getBlockState(at);

			if (state.getBlock() instanceof LiftDialBlock && state.getValue(POS) != needle) {
				level.setBlock(at, state.setValue(POS, needle), Block.UPDATE_CLIENTS);
				moved = true;
			}
		}

		return moved;
	}
}
