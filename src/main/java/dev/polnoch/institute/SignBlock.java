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

import dev.polnoch.institute.InstituteEnums.SignText;
import dev.polnoch.stealth.block.Shapes16;

/**
 * «Табличка» (stage 23): an enamel plate on a wall with an original text of the Institute — names of rooms, «ТИХИЙ ЧАС»,
 * «ТИШЕ! ИДЁТ ЭФИР», «ВЫХОД». A long text takes 2–5 blocks side by side ({@value #MAX_PARTS} at most, as
 * tools/gen_env_textures.py draws them): {@code part} 0 is on the reader's left.
 */
public final class SignBlock extends Block {
	public static final EnumProperty<SignText> TEXT = EnumProperty.create("text", SignText.class);
	public static final int MAX_PARTS = 5;
	public static final IntegerProperty PART = IntegerProperty.create("part", 0, MAX_PARTS - 1);
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public SignBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(TEXT, SignText.EXIT).setValue(PART, 0).setValue(FACING, Direction.NORTH));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, Shapes16.box(facing, 0, 4, 15, 16, 12, 16));
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(TEXT, PART, FACING);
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
