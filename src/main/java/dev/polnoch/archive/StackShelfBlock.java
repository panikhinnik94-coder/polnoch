package dev.polnoch.archive;

import java.util.Locale;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * Stage 17: «Стеллаж» — a block of a rack of the archive, its shelves along {@code axis}, full of folders, boxes or books.
 * A {@code cracked} one leans on a broken post: a noise beside it brings it down
 * ({@code dev.polnoch.trial.RoundArchive}, «обрушения стеллажей»).
 */
public final class StackShelfBlock extends Block {
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	public static final BooleanProperty CRACKED = BooleanProperty.create("cracked");
	public static final EnumProperty<Fill> FILL = EnumProperty.create("fill", Fill.class);

	public StackShelfBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(CRACKED, false).setValue(FILL, Fill.FOLDERS));
	}

	/** What stands on its shelves. */
	public enum Fill implements StringRepresentable {
		FOLDERS,
		BOXES,
		BOOKS,
		EMPTY;

		@Override
		public String getSerializedName() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AXIS, CRACKED, FILL);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(AXIS, context.getHorizontalDirection().getClockWise().getAxis());
	}
}
