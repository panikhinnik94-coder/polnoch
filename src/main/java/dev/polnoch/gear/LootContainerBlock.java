package dev.polnoch.gear;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
 * A container to search for loot (stage 5): «Ящик с припасами» on the floor, «Тумбочка» by a bed, «Аптечка» on a wall.
 * Searching it is a held interaction of the round ({@link Loot}); once searched it stays open (lid up, drawer out,
 * door open), so a player sees from afar what was searched. The front faces {@code facing}; a medicine cabinet hangs on
 * the wall behind it.
 */
public class LootContainerBlock extends Block {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

	private final ContainerKind kind;
	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	public LootContainerBlock(Properties properties, ContainerKind kind) {
		super(properties);
		this.kind = kind;
		registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(OPEN, false));

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, switch (kind) {
				case SUPPLY_BOX, STRONGBOX -> Shapes16.box(facing, 2, 0, 3, 14, 9, 13);
				case NIGHTSTAND -> Shapes16.box(facing, 1, 0, 2, 15, 14, 15);
				// Drawn facing north, hanging on the wall to the south of it.
				case MEDICINE_CABINET -> Shapes16.box(facing, 2, 3, 11, 14, 15, 16);
			});
		}
	}

	public ContainerKind kind() {
		return this.kind;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, OPEN);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(FACING));
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		// Searching is the round's held interaction; a click outside a round does nothing.
		return InteractionResult.CONSUME;
	}

	/** Opens (searched) or closes the container at {@code pos}. */
	public static void setOpen(Level level, BlockPos pos, boolean open) {
		BlockState state = level.getBlockState(pos);

		if (state.getBlock() instanceof LootContainerBlock && state.getValue(OPEN) != open) {
			level.setBlock(pos, state.setValue(OPEN, open), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
	}
}
