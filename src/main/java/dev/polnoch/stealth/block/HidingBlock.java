package dev.polnoch.stealth.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.stealth.HidingKind;

/** A block a player can hide in or under: a locker, a crate, a bed. */
public interface HidingBlock {
	HidingKind kind();

	/**
	 * Where a hidden player's feet are: the block itself, or the lower half of a two-block locker.
	 */
	BlockPos spot(BlockState state, BlockPos pos);

	/** The side the player gets in and out by (the locker's door, the crate's front, the bed's long side). */
	Direction front(BlockState state);

	/** Shut: muffles sound like a closed door. */
	boolean closed(BlockState state);
}
