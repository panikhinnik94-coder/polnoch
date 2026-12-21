package dev.polnoch.stealth;

import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.foundry.SteamBlock;
import dev.polnoch.prop.CurtainBlock;

/**
 * What an eye sees through (v0.6.5): the test of every eye of a round — an enemy's, a camera's, a motion sensor's, the
 * flash of «Искра». It is {@code level.clip} with the shapes of collision and no fluids, over the same blocks in the same
 * order ({@link BlockGetter#traverseBlocks}), and one thing more: a curtain or a sheet that hangs stops the eye though no
 * body bumps into it ({@link CurtainBlock#sight}); stage 16: a cell of steam stops it whole ({@link SteamBlock}). Light is
 * no eye: {@code LightField} goes through cloth and steam.
 */
public final class Sight {
	private Sight() {
	}

	/**
	 * Whether nothing an eye does not see through stands between {@code from} and {@code to}. Something hit within
	 * {@code slack} of {@code to} does not count (the edge of the block the target stands in).
	 */
	public static boolean clear(BlockGetter level, Vec3 from, Vec3 to, double slack) {
		BlockHitResult hit = BlockGetter.traverseBlocks(from, to, level, (getter, pos) -> {
			BlockState state = getter.getBlockState(pos);
			VoxelShape shape = CurtainBlock.is(state) ? CurtainBlock.sight(state)
					: SteamBlock.is(state) ? Shapes.block() : state.getCollisionShape(getter, pos, CollisionContext.empty());
			return shape.isEmpty() ? null : shape.clip(from, to, pos);
		}, getter -> null);
		return hit == null || hit.getLocation().distanceTo(from) >= from.distanceTo(to) - slack;
	}
}
