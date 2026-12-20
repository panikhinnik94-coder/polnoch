package dev.polnoch.trap;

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
 * «Телефон на посту» (v0.6.4, the hospital's own trap): a black wall telephone of a nurses' post, the receiver on its
 * hook ({@code facing} points away from the wall). It rings when somebody comes near and calls an orderly
 * ({@code dev.polnoch.trial.Traps}); {@code ringing} draws the receiver jumping on the hook, {@code off_hook} the receiver
 * hanging down on its cord — taken off, the phone rings no more.
 */
public final class WallPhoneBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty RINGING = BooleanProperty.create("ringing");
	public static final BooleanProperty OFF_HOOK = BooleanProperty.create("off_hook");

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public WallPhoneBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(RINGING, false).setValue(OFF_HOOK, false));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			// Drawn facing north, the phone on the wall to the south.
			this.shapes.put(facing, Shapes16.box(facing, 4, 1, 11, 12, 13, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, RINGING, OFF_HOOK);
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
