package dev.polnoch.door;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.enemy.EnemyEntity;

/**
 * The door of the Institute («дверь»): a painted wooden door that opens slowly, can stand ajar, be pushed open and
 * slammed. It ignores redstone and never opens by itself on a click: what a player does with it is decided by
 * {@link DoorInteractions} (hold to open quietly, click to push or slam). Two blocks high, like a vanilla door.
 *
 * <p>Extra properties: {@link #AJAR} — a gap of about 45° to look through (blocks the way); {@link #LOCK} — what holds it
 * shut. A door that is open has {@code open=true}; ajar and closed doors have {@code open=false}.
 */
public final class InstituteDoorBlock extends DoorBlock {
	public static final BooleanProperty AJAR = BooleanProperty.create("ajar");
	public static final EnumProperty<DoorLock> LOCK = EnumProperty.create("lock", DoorLock.class);

	private static final Map<Key, VoxelShape> AJAR_SHAPES = new HashMap<>();
	private static final Map<Direction, VoxelShape> CLOSED_SHAPES = new EnumMap<>(Direction.class);

	static {
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			for (DoorHingeSide hinge : DoorHingeSide.values()) {
				AJAR_SHAPES.put(new Key(facing, hinge), ajarShape(facing, hinge));
			}

			CLOSED_SHAPES.put(facing, shape(List.of(new int[] {0, 0, 3, 16}), facing, DoorHingeSide.LEFT));
		}
	}

	public InstituteDoorBlock(Properties properties) {
		super(BlockSetType.OAK, properties);
		registerDefaultState(defaultBlockState().setValue(AJAR, false).setValue(LOCK, DoorLock.NONE));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(AJAR, LOCK);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		if (state.getValue(OPEN)) {
			return super.getShape(state, level, pos, context);
		}

		if (state.getValue(AJAR)) {
			return AJAR_SHAPES.get(new Key(state.getValue(FACING), state.getValue(HINGE)));
		}

		return CLOSED_SHAPES.get(state.getValue(FACING));
	}

	/**
	 * v0.5.1: a shut door keeps the light of the room behind it — the light goes round its leaf no more (a vanilla door
	 * lets the light through); an open or ajar one lets it through. What gets out under a shut door is a strip of light
	 * the round puts there ({@code trial.RoundAtmosphere}).
	 */
	@Override
	protected boolean useShapeForLightOcclusion(BlockState state) {
		return shut(state);
	}

	@Override
	protected VoxelShape getOcclusionShape(BlockState state) {
		return shut(state) ? CLOSED_SHAPES.get(state.getValue(FACING)) : Shapes.empty();
	}

	/** Shut: neither open nor ajar. */
	public static boolean shut(BlockState state) {
		return !state.getValue(OPEN) && !state.getValue(AJAR);
	}

	/**
	 * The leaf of an open door does not stand in an enemy's way. A doorway is one block wide and the leaf takes three
	 * sixteenths of it: a body of 0.6 walking through the middle clears the leaf by a hair, and an orderly that came at
	 * the doorway a little off the middle hung on the end of the leaf until it gave the walk up (stage 6: the fire doors
	 * of a corridor, left open by the orderly before it). Players are stopped by the leaf as before.
	 */
	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		if (state.getValue(OPEN) && context instanceof EntityCollisionContext entity && entity.getEntity() instanceof EnemyEntity) {
			return Shapes.empty();
		}

		return super.getCollisionShape(state, level, pos, context);
	}

	/** A click never toggles the door: {@link DoorInteractions} handles every use (and the client predicts nothing). */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.CONSUME;
	}

	/** Redstone does not move these doors. */
	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean movedByPiston) {
	}

	/** Mobs (stage 4 brings our own enemies) open it the quiet way, fully. */
	@Override
	public void setOpen(Entity entity, Level level, BlockState state, BlockPos pos, boolean open) {
		if (state.is(this) && state.getValue(LOCK) == DoorLock.NONE) {
			Doors.set(level, pos, open ? DoorOpening.OPEN : DoorOpening.CLOSED);
		}
	}

	public static DoorOpening opening(BlockState state) {
		return state.getValue(OPEN) ? DoorOpening.OPEN : state.getValue(AJAR) ? DoorOpening.AJAR : DoorOpening.CLOSED;
	}

	/**
	 * The ajar door seen from above, for a door facing east with the hinge on the left: the panel turns 45° from the
	 * north-west corner. Built from small boxes along the diagonal, then turned and mirrored for the other doors.
	 */
	private static VoxelShape ajarShape(Direction facing, DoorHingeSide hinge) {
		return shape(List.of(new int[] {0, 0, 4, 4}, new int[] {3, 3, 7, 7}, new int[] {6, 6, 10, 10}, new int[] {9, 9, 13, 13}), facing, hinge);
	}

	/** Boxes {x1, z1, x2, z2} (pixels) of a door facing east with the left hinge, turned to {@code facing}, mirrored for the right hinge. */
	private static VoxelShape shape(List<int[]> boxes, Direction facing, DoorHingeSide hinge) {
		VoxelShape shape = Shapes.empty();
		int turns = switch (facing) {
			case SOUTH -> 1;
			case WEST -> 2;
			case NORTH -> 3;
			default -> 0;
		};

		for (int[] box : boxes) {
			double x1 = box[0];
			double z1 = hinge == DoorHingeSide.RIGHT ? 16 - box[3] : box[1];
			double x2 = box[2];
			double z2 = hinge == DoorHingeSide.RIGHT ? 16 - box[1] : box[3];

			for (int i = 0; i < turns; i++) {
				// A quarter turn clockwise seen from above: (x, z) -> (16 - z, x).
				double nx1 = 16 - z2;
				double nx2 = 16 - z1;
				double nz1 = x1;
				double nz2 = x2;
				x1 = nx1;
				x2 = nx2;
				z1 = nz1;
				z2 = nz2;
			}

			shape = Shapes.or(shape, Block.box(x1, 0, z1, x2, 16, z2));
		}

		return shape.optimize();
	}

	private record Key(Direction facing, DoorHingeSide hinge) {
	}
}
