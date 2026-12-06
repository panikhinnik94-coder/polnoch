package dev.polnoch.stealth.block;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.stealth.HidingKind;

/**
 * «Шкафчик» — a steel locker two blocks high, a hiding spot. It is a hollow box with walls one pixel thick: a player
 * stands inside, and the door at the front ({@code facing}) shuts them in. A click never opens it: getting in and out
 * is a held interaction of the round (see {@code dev.polnoch.stealth.Senses}), and the door only opens while someone gets
 * in or out.
 *
 * <p>Built on the vanilla door for its two halves (placing, breaking, {@code half}); {@code facing} is the side the
 * door faces, {@code open} whether it stands open. The hinge and redstone mean nothing here.
 */
public final class LockerBlock extends DoorBlock implements HidingBlock {
	private static final Map<Direction, VoxelShape> LOWER = new EnumMap<>(Direction.class);
	private static final Map<Direction, VoxelShape> UPPER = new EnumMap<>(Direction.class);
	private static final Map<Direction, VoxelShape> FRONT = new EnumMap<>(Direction.class);

	static {
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			VoxelShape walls = Shapes16.union(
					Shapes16.box(facing, 0, 0, 15, 16, 16, 16),
					Shapes16.box(facing, 0, 0, 0, 1, 16, 16),
					Shapes16.box(facing, 15, 0, 0, 16, 16, 16));
			// No floor in the shape (the model draws one): the player stands on the floor under the locker.
			LOWER.put(facing, walls);
			UPPER.put(facing, Shapes16.union(walls, Block.box(0, 15, 0, 16, 16, 16)));
			FRONT.put(facing, Shapes16.box(facing, 0, 0, 0, 16, 16, 1));
		}
	}

	public LockerBlock(Properties properties) {
		super(BlockSetType.IRON, properties);
	}

	@Override
	public HidingKind kind() {
		return HidingKind.LOCKER;
	}

	@Override
	public BlockPos spot(BlockState state, BlockPos pos) {
		return state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos.immutable() : pos.below();
	}

	@Override
	public Direction front(BlockState state) {
		return state.getValue(FACING);
	}

	@Override
	public boolean closed(BlockState state) {
		return !state.getValue(OPEN);
	}

	/** Placed with the door towards the player. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = super.getStateForPlacement(context);
		return state == null ? null : state.setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	/**
	 * Shut, the outline is the hollow box: a player shut inside aims at the inner side of the door (a full outline would
	 * catch their aim at its start, inside the block). Open (only while someone gets in or out), it is the whole block,
	 * so that the aim of a player getting in stays on the locker and does not fall through the open door onto the floor.
	 */
	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(OPEN) ? Shapes.block() : hollow(state);
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return hollow(state);
	}

	private static VoxelShape hollow(BlockState state) {
		Direction facing = state.getValue(FACING);
		VoxelShape walls = state.getValue(HALF) == DoubleBlockHalf.LOWER ? LOWER.get(facing) : UPPER.get(facing);
		return state.getValue(OPEN) ? walls : Shapes.or(walls, FRONT.get(facing));
	}

	/** A click never opens it: the round's hiding interactions do. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.CONSUME;
	}

	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean movedByPiston) {
	}

	@Override
	public void setOpen(Entity entity, Level level, BlockState state, BlockPos pos, boolean open) {
	}

	/** Opens or shuts the door of the locker whose lower half is at {@code lower}. */
	public static void setDoor(Level level, BlockPos lower, boolean open) {
		for (BlockPos half : new BlockPos[] {lower, lower.above()}) {
			BlockState state = level.getBlockState(half);

			if (state.getBlock() instanceof LockerBlock && state.getValue(OPEN) != open) {
				level.setBlock(half, state.setValue(OPEN, open), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			}
		}
	}
}
