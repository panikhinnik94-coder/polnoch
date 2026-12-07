package dev.polnoch.door;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.TrialManager;

/** Reading and changing doors of the Institute ({@link InstituteDoorBlock}): both halves at once, with sounds and noise. */
public final class Doors {
	/** Send to clients, no neighbour updates: the two halves are written together. */
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	private Doors() {
	}

	/** The lower half of the door at {@code pos} (either half), if there is one of our doors. */
	public static Optional<BlockPos> lowerHalf(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);

		if (!(state.getBlock() instanceof InstituteDoorBlock)) {
			return Optional.empty();
		}

		return Optional.of(state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos.immutable() : pos.below());
	}

	public static boolean isDoor(Level level, BlockPos pos) {
		return lowerHalf(level, pos).isPresent();
	}

	public static Optional<DoorOpening> opening(Level level, BlockPos pos) {
		return lowerHalf(level, pos).map(lower -> InstituteDoorBlock.opening(level.getBlockState(lower)));
	}

	public static Optional<DoorLock> lock(Level level, BlockPos pos) {
		return lowerHalf(level, pos).map(lower -> level.getBlockState(lower).getValue(InstituteDoorBlock.LOCK));
	}

	/** Sets how far the door stands open (both halves); no sound. */
	public static void set(Level level, BlockPos pos, DoorOpening opening) {
		lowerHalf(level, pos).ifPresent(lower -> {
			for (BlockPos half : new BlockPos[] {lower, lower.above()}) {
				BlockState state = level.getBlockState(half);

				if (state.getBlock() instanceof InstituteDoorBlock) {
					level.setBlock(half, state.setValue(DoorBlock.OPEN, opening == DoorOpening.OPEN)
							.setValue(InstituteDoorBlock.AJAR, opening == DoorOpening.AJAR), FLAGS);
				}
			}
		});
	}

	/** Sets what holds the door shut (both halves). */
	public static void setLock(Level level, BlockPos pos, DoorLock lock) {
		lowerHalf(level, pos).ifPresent(lower -> {
			for (BlockPos half : new BlockPos[] {lower, lower.above()}) {
				BlockState state = level.getBlockState(half);

				if (state.getBlock() instanceof InstituteDoorBlock) {
					level.setBlock(half, state.setValue(InstituteDoorBlock.LOCK, lock), FLAGS);
				}
			}
		});
	}

	/** Centre of the door's doorway, between the two halves. */
	/**
	 * Whether {@code position} is on the side the door at {@code lower} faces: the side its closed panel looks at, where
	 * the lock of a {@link DoorLock#BOLTED} door hangs. (A door facing east has its panel on the west edge of its block:
	 * a player in front of it stands in the door's own block or east of it.)
	 */
	public static boolean inFront(Level level, BlockPos lower, Vec3 position) {
		BlockState state = level.getBlockState(lower);

		if (!(state.getBlock() instanceof InstituteDoorBlock)) {
			return false;
		}

		Direction facing = state.getValue(DoorBlock.FACING);
		double along = (position.x - (lower.getX() + 0.5)) * facing.getStepX() + (position.z - (lower.getZ() + 0.5)) * facing.getStepZ();
		// The panel's front is 0.31 behind the middle of the block; a body cannot be nearer to it than 0.3 on either side.
		return along > -0.4;
	}

	public static Vec3 centre(BlockPos lower) {
		return new Vec3(lower.getX() + 0.5, lower.getY() + 1.0, lower.getZ() + 0.5);
	}

	/**
	 * A sound at the door and, inside a round, a noise for the trial (its radius comes from the balance). Outside rounds
	 * doors are just quiet blocks.
	 */
	public static void sound(ServerLevel level, BlockPos lower, SoundEvent sound, float volume, float pitch, NoiseKind noise, ServerPlayer by) {
		level.playSound(null, lower, sound, SoundSource.BLOCKS, volume, pitch);

		if (noise != null) {
			TrialManager.get(level.getServer()).flatMap(manager -> manager.roundIn(level)).ifPresent(round -> {
				round.noise(centre(lower), noise, by == null ? Optional.empty() : Optional.of(by.getUUID()));
				round.flush();
			});
		}
	}

	/** The quiet creak of a door moved slowly by hand. */
	static void creak(ServerLevel level, BlockPos lower, ServerPlayer by) {
		sound(level, lower, SoundEvents.WOODEN_DOOR_OPEN, 0.6F, 0.65F, NoiseKind.DOOR, by);
	}

	/** A door pushed open or slammed shut: a bang the whole floor hears. */
	static void bang(ServerLevel level, BlockPos lower, boolean open, ServerPlayer by) {
		sound(level, lower, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, 0.8F, open ? 1.2F : 0.9F, NoiseKind.DOOR_SLAM, by);
		level.playSound(null, lower, open ? SoundEvents.WOODEN_DOOR_OPEN : SoundEvents.WOODEN_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 0.8F);
	}

	static void rattle(ServerLevel level, BlockPos lower) {
		level.playSound(null, lower, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 0.8F, 0.9F);
	}

	static SoundEvent quietClose() {
		return SoundEvents.WOODEN_DOOR_CLOSE;
	}

	/** Which way along the door the hinge pulls (for tests and debugging): the opening ends here. */
	static String describe(BlockState state) {
		return state.getValue(DoorBlock.FACING) + "/" + state.getValue(DoorBlock.HINGE) + "/" + InstituteDoorBlock.opening(state)
				+ "/" + state.getValue(InstituteDoorBlock.LOCK).id();
	}
}
