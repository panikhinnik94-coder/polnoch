package dev.polnoch.objective;

import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.Polnoch;
import dev.polnoch.registry.PolnochBlocks;

/**
 * «Вещь для задания» (v0.5.1, the playtest of v0.5.0: the things the tasks want did not stand out of the clutter): what a
 * collect task puts at its slots — the thing itself lying flat (the same picture as the key item it gives), a paper tag
 * on a string («бирка») and a frame of red stencil paint round it on whatever it lies on, the way the Institute marks
 * what is evidence. Nothing to bump into; a click picks it up ({@code CollectTask}).
 */
public final class TaskItemBlock extends Block {
	public static final EnumProperty<Kind> KIND = EnumProperty.create("kind", Kind.class);

	/**
	 * What the eyes pick it by: higher than the flat thing itself (and its tag), so a player who looks at the shelf it
	 * lies on from a step away still has it under the crosshair.
	 */
	private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 10, 15);

	public TaskItemBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(KIND, Kind.GENERIC));
	}

	/** The thing a task item shows. */
	public enum Kind implements StringRepresentable {
		/** A fuse ({@code polnoch:fuse}). */
		FUSE("fuse"),
		/** A key card ({@code polnoch:keycard}). */
		KEYCARD("keycard"),
		/** A medical record ({@code polnoch:medical_record}). */
		RECORD("medical_record"),
		/** The sample case ({@code polnoch:sample_case}). */
		SAMPLES("sample_case"),
		/** v0.6.1: the hand wheel of the lift's winch ({@code polnoch:handwheel}). */
		HANDWHEEL("handwheel"),
		/** Stage 16: the key cast in the foundry ({@code polnoch:cast_key}). */
		CAST_KEY("cast_key"),
		/** Stage 17: a slip of the reading hall with a shelf mark ({@code polnoch:request_slip}). */
		REQUEST_SLIP("request_slip"),
		/** Stage 17: a file of the archive ({@code polnoch:case_file}). */
		CASE_FILE("case_file"),
		/** Anything else: a cardboard box with the tag. */
		GENERIC("");

		private final String item;

		Kind(String item) {
			this.item = item;
		}

		@Override
		public String getSerializedName() {
			return this.name().toLowerCase(Locale.ROOT);
		}

		/** The kind that shows this key item. */
		public static Kind of(Identifier item) {
			for (Kind kind : values()) {
				if (!kind.item.isEmpty() && item.equals(Polnoch.id(kind.item))) {
					return kind;
				}
			}

			return GENERIC;
		}
	}

	/** The task item that shows this key item. */
	public static BlockState forItem(Identifier item) {
		return PolnochBlocks.TASK_ITEM.defaultBlockState().setValue(KIND, Kind.of(item));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(KIND);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
