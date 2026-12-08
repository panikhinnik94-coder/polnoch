package dev.polnoch.camera;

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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.stealth.block.Shapes16;

/**
 * «Щиток камер» (stage 7): a grey box on the wall with the fuse of a group of cameras in it ({@code fuse}). Holding the
 * use key on it knocks the fuse out ({@code dev.polnoch.trial.RoundCameras}): its cameras go dark — for the enemies and
 * for the players who watch them.
 */
public final class CameraPanelBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty FUSE = BooleanProperty.create("fuse");

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public CameraPanelBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(FUSE, true));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			// Drawn facing north, hanging on the wall to the south.
			this.shapes.put(facing, Shapes16.box(facing, 3, 2, 12, 13, 14, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, FUSE);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(FACING));
	}
}
