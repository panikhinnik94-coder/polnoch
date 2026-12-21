package dev.polnoch.archive;

import java.util.Locale;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Stage 17: «Передвижной стеллаж» — a block of a carriage of the mobile stacks: a steel case on rails, one block thick,
 * running north and south; the carriages of a bay move west and east ({@code dev.polnoch.trial.RoundArchive}). Its
 * {@code end}s carry the wheel that moves it and the number of its {@code row}; {@code case} — a file with a red tag put out
 * of the shelf on that side: the one a team looks for.
 */
public final class MobileShelfBlock extends Block {
	/** The rows a plate can name. */
	public static final int MAX_ROW = 5;
	public static final EnumProperty<CaseSide> CASE = EnumProperty.create("case", CaseSide.class);
	public static final EnumProperty<End> END = EnumProperty.create("end", End.class);
	public static final IntegerProperty ROW = IntegerProperty.create("row", 0, MAX_ROW);

	public MobileShelfBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(CASE, CaseSide.NONE).setValue(END, End.NONE).setValue(ROW, 0));
	}

	/** The side of the carriage a file with a red tag is put out on. */
	public enum CaseSide implements StringRepresentable {
		NONE,
		WEST,
		EAST;

		@Override
		public String getSerializedName() {
			return this.name().toLowerCase(Locale.ROOT);
		}

		/** The way out of the shelf to whoever takes the file; null for {@link #NONE}. */
		public Direction direction() {
			return switch (this) {
				case NONE -> null;
				case WEST -> Direction.WEST;
				case EAST -> Direction.EAST;
			};
		}
	}

	/** The end of the carriage with the wheel, or none. */
	public enum End implements StringRepresentable {
		NONE,
		NORTH,
		SOUTH;

		@Override
		public String getSerializedName() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(CASE, END, ROW);
	}
}
