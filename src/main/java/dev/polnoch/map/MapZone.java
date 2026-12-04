package dev.polnoch.map;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A named box of a map: a trigger zone, the area to hold, the exit.
 *
 * @param id  id unique within the map
 * @param min relative minimum block (inclusive)
 * @param max relative maximum block (inclusive)
 */
public record MapZone(String id, BlockPos min, BlockPos max) {
	/** World box of the zone when the map's minimum corner is at {@code origin}. */
	public AABB boxAt(BlockPos origin) {
		return new AABB(origin.getX() + this.min.getX(), origin.getY() + this.min.getY(), origin.getZ() + this.min.getZ(),
				origin.getX() + this.max.getX() + 1, origin.getY() + this.max.getY() + 1, origin.getZ() + this.max.getZ() + 1);
	}

	/** Centre of the zone's floor (bottom layer) in world coordinates. */
	public Vec3 floorCenterAt(BlockPos origin) {
		return new Vec3(origin.getX() + (this.min.getX() + this.max.getX() + 1) / 2.0,
				origin.getY() + this.min.getY(),
				origin.getZ() + (this.min.getZ() + this.max.getZ() + 1) / 2.0);
	}
}
