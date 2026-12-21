package dev.polnoch.archive;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.institute.FurnitureBlock;
import dev.polnoch.stealth.block.Shapes16;

/**
 * Stage 17: a thing of the archive that faces somewhere and has a shape of its own — a typewriter, a bust, a book cart, a
 * microfilm reader, a newspaper rack.
 */
public final class ArchiveThingBlock extends FurnitureBlock {
	private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

	/** {@code box}: {x1, y1, z1, x2, y2, z2} in pixels, as the thing faces north. */
	public ArchiveThingBlock(Properties properties, double... box) {
		super(properties);

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			this.shapes.put(facing, Shapes16.box(facing, box[0], box[1], box[2], box[3], box[4], box[5]));
		}
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return this.shapes.get(state.getValue(FACING));
	}
}
