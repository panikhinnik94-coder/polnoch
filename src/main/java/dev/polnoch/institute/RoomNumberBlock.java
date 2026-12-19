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

import dev.polnoch.institute.InstituteEnums.Department;
import dev.polnoch.stealth.block.Shapes16;

/**
 * «Номер комнаты» (v0.6.4, stage 24): a small enamel plate by the door of a room — the letter of its department on the
 * department's colour and the room's number, as the team's panel names the room («Б-12 · Процедурная»). The digits are
 * not textures of their own: the block state lays them over the plate (tools/env_models.py, {@code room_numbers}).
 * Number 0 is a plate without a number. tools/dress.py hangs one by a door of every numbered room
 * ({@code MapPlan.numbers}), from the side of the way.
 */
public final class RoomNumberBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final EnumProperty<Department> DEPT = EnumProperty.create("dept", Department.class);
	public static final int MAX_NUMBER = 99;
	public static final IntegerProperty NUMBER = IntegerProperty.create("number", 0, MAX_NUMBER);

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public RoomNumberBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(DEPT, Department.B).setValue(NUMBER, 0));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, Shapes16.box(facing, 0, 4, 15, 16, 12, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, DEPT, NUMBER);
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
}
