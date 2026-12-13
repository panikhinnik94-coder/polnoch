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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.institute.InstituteEnums.LampKind;
import dev.polnoch.institute.InstituteEnums.LampPower;

/**
 * «Лампа» (stage 23): the light of a room — a fluorescent fixture under the ceiling, a milk-glass plafond, a lamp of the
 * suspended ceiling, a red alarm lamp. It gives the block light of its {@code power} while {@code lit}; the trial's
 * script and the power sections light and put them out ({@code dev.polnoch.trial.RoundPower}), faulty ones flicker on
 * the clients ({@code dev.polnoch.client.atmosphere.LampFlicker}) — both through {@code lit}, as with any lamp. A lit
 * lamp is drawn at full brightness. Nothing collides with it.
 */
public final class LampBlock extends Block {
	public static final EnumProperty<LampKind> KIND = EnumProperty.create("kind", LampKind.class);
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	public static final EnumProperty<LampPower> POWER = EnumProperty.create("power", LampPower.class);
	public static final BooleanProperty LIT = BlockStateProperties.LIT;

	private static final Map<LampKind, VoxelShape> ALONG_X = new EnumMap<>(LampKind.class);
	private static final Map<LampKind, VoxelShape> ALONG_Z = new EnumMap<>(LampKind.class);

	static {
		ALONG_X.put(LampKind.TUBE, Block.box(1, 13, 3, 15, 16, 13));
		ALONG_Z.put(LampKind.TUBE, Block.box(3, 13, 1, 13, 16, 15));
		ALONG_X.put(LampKind.PLAFOND, Block.box(3, 13, 3, 13, 16, 13));
		ALONG_Z.put(LampKind.PLAFOND, Block.box(3, 13, 3, 13, 16, 13));
		ALONG_X.put(LampKind.PANEL, Block.box(0, 15, 0, 16, 16, 16));
		ALONG_Z.put(LampKind.PANEL, Block.box(0, 15, 0, 16, 16, 16));
		ALONG_X.put(LampKind.ALARM, Block.box(4, 12, 4, 12, 16, 12));
		ALONG_Z.put(LampKind.ALARM, Block.box(4, 12, 4, 12, 16, 12));
	}

	public LampBlock(Properties properties) {
		super(properties);
		registerDefaultState(this.stateDefinition.any().setValue(KIND, LampKind.TUBE).setValue(AXIS, Direction.Axis.X)
				.setValue(POWER, LampPower.NORMAL).setValue(LIT, false));
	}

	/** The block light of a lamp in this state. */
	public static int light(BlockState state) {
		return state.getValue(LIT) ? state.getValue(POWER).light() : 0;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(KIND, AXIS, POWER, LIT);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState placed = super.getStateForPlacement(context);
		return placed == null ? null : placed.setValue(AXIS, context.getHorizontalDirection().getAxis());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return (state.getValue(AXIS) == Direction.Axis.X ? ALONG_X : ALONG_Z).get(state.getValue(KIND));
	}

	@Override
	protected boolean useShapeForLightOcclusion(BlockState state) {
		return true;
	}
}
