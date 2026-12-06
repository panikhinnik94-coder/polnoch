package dev.polnoch.stealth.block;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Boxes in pixels for blocks drawn facing north, turned to another horizontal facing. */
public final class Shapes16 {
	private Shapes16() {
	}

	/**
	 * A box {x1, y1, z1, x2, y2, z2} (pixels) of a block whose front faces north, turned so that the front faces
	 * {@code facing}.
	 */
	public static VoxelShape box(Direction facing, double x1, double y1, double z1, double x2, double y2, double z2) {
		int turns = switch (facing) {
			case EAST -> 1;
			case SOUTH -> 2;
			case WEST -> 3;
			default -> 0;
		};

		for (int i = 0; i < turns; i++) {
			// A quarter turn clockwise seen from above: north -> east, (x, z) -> (16 - z, x).
			double nx1 = 16 - z2;
			double nx2 = 16 - z1;
			double nz1 = x1;
			double nz2 = x2;
			x1 = nx1;
			x2 = nx2;
			z1 = nz1;
			z2 = nz2;
		}

		return Block.box(x1, y1, z1, x2, y2, z2);
	}

	public static VoxelShape union(VoxelShape... shapes) {
		VoxelShape result = Shapes.empty();

		for (VoxelShape shape : shapes) {
			result = Shapes.or(result, shape);
		}

		return result.optimize();
	}
}
