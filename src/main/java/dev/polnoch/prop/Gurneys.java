package dev.polnoch.prop;

import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.TrialManager;

/**
 * What happens to a gurney ({@link GurneyBlock}) in the world (stage 15): a player pushes it a block away, an enemy
 * shoves it out of its way. A gurney only rolls into an empty block with a floor under it; it never goes over a tripwire,
 * an item or another piece of furniture.
 */
public final class Gurneys {
	private static final int FLAGS = Block.UPDATE_CLIENTS;

	private Gurneys() {
	}

	public static boolean is(BlockState state) {
		return state.getBlock() instanceof GurneyBlock;
	}

	/** An empty block with a whole floor under it: a gurney may roll in. */
	public static boolean free(ServerLevel level, BlockPos pos) {
		BlockPos below = pos.below();
		return level.getBlockState(pos).isAir() && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
	}

	/** The direction a push from {@code from} sends the gurney at {@code pos}: along the axis it is pushed most. */
	public static Direction away(BlockPos pos, Vec3 from) {
		double dx = pos.getX() + 0.5 - from.x;
		double dz = pos.getZ() + 0.5 - from.z;
		return Math.abs(dx) >= Math.abs(dz) ? (dx >= 0 ? Direction.EAST : Direction.WEST) : (dz >= 0 ? Direction.SOUTH : Direction.NORTH);
	}

	/**
	 * A player pushes the gurney one block away from them, if that block is free: it rattles (a noise the enemies hear).
	 * False when it does not move.
	 */
	public static boolean push(ServerLevel level, BlockPos pos, ServerPlayer by) {
		BlockState state = level.getBlockState(pos);

		if (!is(state)) {
			return false;
		}

		BlockPos to = pos.relative(away(pos, by.position()));

		if (!free(level, to)) {
			level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.5F, 1.6F);
			return false;
		}

		move(level, pos, to, state);
		level.playSound(null, to, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8F, 1.3F);
		level.playSound(null, to, SoundEvents.CHAIN_STEP, SoundSource.BLOCKS, 1.0F, 0.8F);
		noise(level, to, NoiseKind.GURNEY, Optional.of(by), true);
		return true;
	}

	/**
	 * An enemy coming from {@code from} shoves the gurney at {@code pos} out of its way: to one side if there is room,
	 * otherwise ahead, otherwise it tips it over and the gurney is gone. Loud either way.
	 */
	public static void shove(ServerLevel level, BlockPos pos, Vec3 from) {
		BlockState state = level.getBlockState(pos);

		if (!is(state)) {
			return;
		}

		Direction ahead = away(pos, from);
		List<Direction> ways = List.of(ahead.getClockWise(), ahead.getCounterClockWise(), ahead);

		for (Direction way : ways) {
			BlockPos to = pos.relative(way);

			if (free(level, to)) {
				move(level, pos, to, state);
				level.playSound(null, to, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 1.4F);
				noise(level, to, NoiseKind.GURNEY, Optional.empty(), false);
				return;
			}
		}

		level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
		level.playSound(null, pos, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, SoundSource.BLOCKS, 1.0F, 1.5F);
		level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 1.0F, 0.8F);
		noise(level, pos, NoiseKind.GURNEY, Optional.empty(), false);
	}

	private static void move(ServerLevel level, BlockPos from, BlockPos to, BlockState state) {
		level.setBlock(to, state, FLAGS);
		level.setBlock(from, Blocks.AIR.defaultBlockState(), FLAGS);
	}

	/**
	 * The noise in the round of the level. A push of a player comes from outside the round's tick, so its events are
	 * handled at once ({@code flush}); a shove happens inside it (an enemy's walk), and the tick handles them at its end.
	 */
	private static void noise(ServerLevel level, BlockPos pos, NoiseKind kind, Optional<ServerPlayer> by, boolean flush) {
		TrialManager.get(level.getServer()).flatMap(manager -> manager.roundIn(level)).ifPresent(round -> {
			round.noise(Vec3.atCenterOf(pos), kind, by.map(ServerPlayer::getUUID));

			if (flush) {
				round.flush();
			}
		});
	}
}
