package dev.polnoch.institute;

import java.util.EnumMap;
import java.util.HashMap;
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
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.institute.InstituteEnums.FixtureKind;
import dev.polnoch.stealth.block.Shapes16;

/** Small things on a wall (stage 23): a light switch, a socket, a fire bell, a clock stopped at midnight. Nothing to bump into. */
public final class WallFixtureBlock extends Block {
	public static final EnumProperty<FixtureKind> KIND = EnumProperty.create("kind", FixtureKind.class);
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

	private final Map<FixtureKind, Map<Direction, VoxelShape>> shapes = new EnumMap<>(FixtureKind.class);

	public WallFixtureBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(KIND, FixtureKind.SWITCH).setValue(FACING, Direction.NORTH));
		Map<FixtureKind, double[]> boxes = new HashMap<>();
		boxes.put(FixtureKind.SWITCH, new double[] {5, 4, 15.5, 11, 12, 16});
		boxes.put(FixtureKind.SOCKET, new double[] {5, 4, 15.5, 11, 12, 16});
		boxes.put(FixtureKind.BELL, new double[] {4, 4, 14, 12, 12, 16});
		boxes.put(FixtureKind.CLOCK, new double[] {1, 1, 15, 15, 15, 16});

		for (FixtureKind kind : FixtureKind.values()) {
			double[] box = boxes.get(kind);
			Map<Direction, VoxelShape> turned = new EnumMap<>(Direction.class);

			for (Direction facing : Direction.Plane.HORIZONTAL) {
				turned.put(facing, Shapes16.box(facing, box[0], box[1], box[2], box[3], box[4], box[5]));
			}

			this.shapes.put(kind, turned);
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(KIND, FACING);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(KIND)).get(state.getValue(FACING));
	}
}
