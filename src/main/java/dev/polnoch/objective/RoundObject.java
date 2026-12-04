package dev.polnoch.objective;

import java.util.Optional;

import net.minecraft.core.BlockPos;

/**
 * An object of a running round, in world coordinates: a map object or one the round added
 * (items at slots get ids like {@code fuses#1}).
 *
 * @param id    object id
 * @param pos   world position
 * @param label lang key shown to players, if any
 */
public record RoundObject(String id, BlockPos pos, Optional<String> label) {
	public RoundObject withPos(BlockPos newPos) {
		return new RoundObject(this.id, newPos.immutable(), this.label);
	}
}
