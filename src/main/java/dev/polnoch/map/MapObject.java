package dev.polnoch.map;

import java.util.Optional;

import net.minecraft.core.BlockPos;

/**
 * A block of a map that objectives refer to by id: a switch, a fuse box, a crate, a button...
 * What it does is decided by the task that uses it, not by the map.
 *
 * @param id    id unique within the map, e.g. "fuse_box"
 * @param pos   relative position
 * @param label optional lang key shown to players (the colour of a button)
 */
public record MapObject(String id, BlockPos pos, Optional<String> label) {
}
