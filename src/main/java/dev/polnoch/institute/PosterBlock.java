package dev.polnoch.institute;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.institute.InstituteEnums.PosterKind;
import dev.polnoch.stealth.block.Shapes16;

/**
 * «Плакат» (stage 23): a poster of the Institute two blocks by two — «ТИХИЙ ЧАС», the rules for subjects, the rounds at
 * 00:00, «ВСЁ ХОРОШО», a plan of evacuation, the instruction of the lift. {@code part}: 0 top left, 1 top right, 2 bottom
 * left, 3 bottom right, as the reader sees it. Read with a click (v0.6.1, {@link Readings}).
 */
public final class PosterBlock extends Block {
	public static final EnumProperty<PosterKind> KIND = EnumProperty.create("kind", PosterKind.class);
	public static final IntegerProperty PART = IntegerProperty.create("part", 0, 3);
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public PosterBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(KIND, PosterKind.QUIET).setValue(PART, 0).setValue(FACING, Direction.NORTH));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, Shapes16.box(facing, 0, 0, 15.5, 16, 16, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(KIND, PART, FACING);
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
	 * v0.6.1: the bottom left block of the poster this block is a part of, as the reader sees it — where a map puts the
	 * object of a poster that is one (a plan of evacuation that says where one is).
	 */
	public static BlockPos corner(BlockState state, BlockPos pos) {
		int part = state.getValue(PART);
		// The reader's right is the facing turned counterclockwise (a poster facing south is read looking north: east).
		Direction right = state.getValue(FACING).getCounterClockWise();
		return pos.below(part < 2 ? 1 : 0).relative(right, -(part % 2));
	}
}
