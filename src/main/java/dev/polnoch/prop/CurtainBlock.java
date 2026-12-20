package dev.polnoch.prop;

import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.institute.TallFurnitureBlock;
import dev.polnoch.institute.Tier;

/**
 * «Занавеска» and «простыня» (v0.6.5, stage 24: «занавеси и простыни, режущие обзор»): cloth two blocks high hung along
 * {@code axis} — a hospital curtain on its rail by the beds ({@link Cloth#CURTAIN}), or a sheet on a line in the laundry
 * ({@link Cloth#SHEET}). Nothing stops a body: players and enemies walk through it, and it parts as they do — for a moment
 * after the last of them went through it hangs gathered at its ends ({@code parted}, {@code dev.polnoch.trial.RoundProps}).
 * While it hangs, no eye sees through it ({@link #sight}, {@link dev.polnoch.stealth.Sight}): not an enemy's, not a camera's,
 * not a motion sensor's. Light goes through cloth. A block placed on top of a curtain is its upper half.
 */
public final class CurtainBlock extends Block {
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	public static final EnumProperty<Tier> HALF = TallFurnitureBlock.HALF;
	public static final EnumProperty<Cloth> CLOTH = EnumProperty.create("cloth", Cloth.class);
	public static final BooleanProperty PARTED = BooleanProperty.create("parted");

	/** The cloth of the lower half starts this many sixteenths over the floor; the upper half's ends under its rail. */
	static final double HEM = 3.0;
	static final double RAIL = 15.0;

	private static final VoxelShape LOWER_X = Block.box(0, HEM, 7.25, 16, 16, 8.75);
	private static final VoxelShape LOWER_Z = Block.box(7.25, HEM, 0, 8.75, 16, 16);
	private static final VoxelShape UPPER_X = Block.box(0, 0, 7.25, 16, RAIL, 8.75);
	private static final VoxelShape UPPER_Z = Block.box(7.25, 0, 0, 8.75, RAIL, 16);
	private static final VoxelShape RAIL_X = Block.box(0, RAIL, 7.5, 16, 16, 8.5);
	private static final VoxelShape RAIL_Z = Block.box(7.5, RAIL, 0, 8.5, 16, 16);
	private static final VoxelShape GATHERED_LOWER_X = Shapes.or(Block.box(0, HEM, 6.5, 3, 16, 9.5), Block.box(13, HEM, 6.5, 16, 16, 9.5));
	private static final VoxelShape GATHERED_LOWER_Z = Shapes.or(Block.box(6.5, HEM, 0, 9.5, 16, 3), Block.box(6.5, HEM, 13, 9.5, 16, 16));
	private static final VoxelShape GATHERED_UPPER_X = Shapes.or(Block.box(0, 0, 6.5, 3, RAIL, 9.5), Block.box(13, 0, 6.5, 16, RAIL, 9.5));
	private static final VoxelShape GATHERED_UPPER_Z = Shapes.or(Block.box(6.5, 0, 0, 9.5, RAIL, 3), Block.box(6.5, 0, 13, 9.5, RAIL, 16));

	public CurtainBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(HALF, Tier.LOWER).setValue(CLOTH, Cloth.CURTAIN)
				.setValue(PARTED, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AXIS, HALF, CLOTH, PARTED);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState below = context.getLevel().getBlockState(context.getClickedPos().below());

		if (below.is(this)) {
			// On top of a curtain: its upper half, the same cloth along the same line.
			return defaultBlockState().setValue(AXIS, below.getValue(AXIS)).setValue(CLOTH, below.getValue(CLOTH)).setValue(HALF, Tier.UPPER);
		}

		return defaultBlockState().setValue(AXIS, context.getHorizontalDirection().getClockWise().getAxis());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		VoxelShape cloth = sight(state);

		if (state.getValue(HALF) == Tier.UPPER) {
			return Shapes.or(cloth, state.getValue(AXIS) == Direction.Axis.X ? RAIL_X : RAIL_Z);
		}

		return cloth;
	}

	/**
	 * What of the block an eye does not see through: the cloth hanging across the middle of the block, or — parted —
	 * gathered at its two ends, so a ray through the middle passes.
	 */
	public static VoxelShape sight(BlockState state) {
		boolean x = state.getValue(AXIS) == Direction.Axis.X;
		boolean upper = state.getValue(HALF) == Tier.UPPER;

		if (state.getValue(PARTED)) {
			return upper ? x ? GATHERED_UPPER_X : GATHERED_UPPER_Z : x ? GATHERED_LOWER_X : GATHERED_LOWER_Z;
		}

		return upper ? x ? UPPER_X : UPPER_Z : x ? LOWER_X : LOWER_Z;
	}

	/** Whether this block is a curtain or a sheet. */
	public static boolean is(BlockState state) {
		return state.getBlock() instanceof CurtainBlock;
	}

	/** What the cloth is: a curtain of a ward on its rail, or a sheet drying on a line. */
	public enum Cloth implements StringRepresentable {
		CURTAIN,
		SHEET;

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}

		@Override
		public String getSerializedName() {
			return id();
		}
	}
}
