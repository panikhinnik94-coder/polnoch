package dev.polnoch.enemy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.HidingKind;

/**
 * A place on the map where a player may hide, as an enemy knows it: what it is, the block a hidden player's feet are in
 * ({@code spot}, the same as {@code Concealment.spot()}), where the enemy stands to look into it and the side it faces.
 *
 * @param kind  locker, crate, bed or dark niche
 * @param spot  world block of the hidden player
 * @param stand world block an enemy stands in to check it
 * @param front the side it opens to (for a niche: the open side)
 */
public record HidingSpot(HidingKind kind, BlockPos spot, BlockPos stand, Direction front) {
	public Vec3 standPos() {
		return Vec3.atBottomCenterOf(this.stand);
	}

	/** The point an enemy looks at when it checks the spot. */
	public Vec3 lookAt() {
		return Vec3.atCenterOf(this.spot);
	}
}
