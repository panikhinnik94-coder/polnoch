package dev.polnoch.prop;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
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
 * «Лебёдка лифта» (v0.6.1, Issue #20: the winch of the hospital's lift made anew): the machine of the lift in its machine
 * room, two blocks in a row, as a lift winch of the old kind is built. {@code part=drive}: the worm gearbox, its shaft
 * coming out of its front ({@code facing}) towards whoever turns it — the hand wheel («штурвал») is put on that end
 * ({@code handle}). {@code part=drum}: behind it, the drum on a shaft across, the cable going off its top into the wall
 * of the shaft. While the cabin moves ({@code turning}) the wheel, the drum and the cable turn: their textures are
 * animated and the client plays them as long as the state says so — the server only switches the state.
 * Cast iron: nothing walks through it.
 */
public final class WinchBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
	public static final BooleanProperty HANDLE = BooleanProperty.create("handle");
	public static final BooleanProperty TURNING = BooleanProperty.create("turning");

	private final Map<Part, Map<Direction, VoxelShape>> shapes = new EnumMap<>(Part.class);

	public WinchBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, Part.DRIVE).setValue(HANDLE, false)
				.setValue(TURNING, false));

		for (Part part : Part.values()) {
			Map<Direction, VoxelShape> turned = new EnumMap<>(Direction.class);

			for (Direction facing : Direction.Plane.HORIZONTAL) {
				// Drawn facing north (tools/gen_models.py): the gearbox and its foot; the drum between its two cheeks.
				turned.put(facing, part == Part.DRIVE
						? Shapes16.union(Shapes16.box(facing, 2, 0, 2, 14, 12, 14), Shapes16.box(facing, 1, 0, 1, 15, 2, 15))
						: Shapes16.box(facing, 1, 0, 2, 15, 14, 14));
			}

			this.shapes.put(part, turned);
		}
	}

	/** The two blocks of the machine. */
	public enum Part implements StringRepresentable {
		/** The worm gearbox with the shaft of the hand drive. */
		DRIVE,
		/** The drum with the cable. */
		DRUM;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, PART, HANDLE, TURNING);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(PART)).get(state.getValue(FACING));
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.CONSUME;
	}

	/** Whether the block is the drive of a winch with its wheel turning (the client poses whoever stands at it). */
	public static boolean wheelTurning(BlockState state) {
		return state.getBlock() instanceof WinchBlock && state.getValue(PART) == Part.DRIVE && state.getValue(HANDLE) && state.getValue(TURNING);
	}
}
