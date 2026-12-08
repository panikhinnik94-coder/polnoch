package dev.polnoch.trial;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.Motion;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.prop.Gurneys;
import dev.polnoch.prop.IvStandBlock;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.instance.BlockPlacer;

/**
 * The hospital's things in a round (stage 15), a part of the round ({@code props}):
 *
 * <ul>
 * <li><b>IV stands</b> ({@link IvStandBlock}): a player on their feet who walks into one upright knocks it over — it
 *     clatters ({@code noise_radius.iv_stand}) and lies on the floor from then on. Crouching or crawling, they edge past.
 *     Enemies never knock them over.</li>
 * <li><b>Gurneys</b> ({@link Gurneys}): a click pushes one a block away from the player, if that block is free; an
 *     enemy shoves one out of its way (its navigator).</li>
 * </ul>
 * The map puts them where they stand; the next placement of the map puts them back.
 */
public final class RoundProps {
	/** The pole of a stand is this far from the middle of its block (its feet do not count). */
	static final double POLE = 0.15;

	private final Round round;
	private int knocked;
	private int pushed;

	RoundProps(Round round) {
		this.round = round;
	}

	/** Every tick of the playing state: whoever walks into a standing IV stand knocks it over. */
	void tick() {
		ServerLevel level = this.round.level();

		for (ServerPlayer player : this.round.playersAble()) {
			if (careful(this.round, player)) {
				continue;
			}

			AABB body = player.getBoundingBox();
			int y = Mth.floor(player.getY() + 0.1);

			for (int x = Mth.floor(body.minX); x <= Mth.floor(body.maxX); x++) {
				for (int z = Mth.floor(body.minZ); z <= Mth.floor(body.maxZ); z++) {
					BlockPos pos = new BlockPos(x, y, z);
					BlockState state = level.getBlockState(pos);

					if (IvStandBlock.standing(state) && body.intersects(new AABB(x + 0.5 - POLE, y, z + 0.5 - POLE, x + 0.5 + POLE, y + 1.8, z + 0.5 + POLE))) {
						knock(player, pos, state);
						return;
					}
				}
			}
		}
	}

	/** Crouching or crawling: a player edges past a stand. Sliding takes it along. */
	static boolean careful(Round round, ServerPlayer player) {
		Optional<BodyState> body = round.body(player.getUUID()).map(Body::state);

		if (body.map(state -> state.motion() == Motion.SLIDE).orElse(false)) {
			return false;
		}

		Pose pose = player.getPose();
		return body.map(BodyState::prone).orElse(false) || player.isShiftKeyDown() || pose == Pose.CROUCHING || pose == Pose.SWIMMING;
	}

	private void knock(ServerPlayer player, BlockPos pos, BlockState state) {
		ServerLevel level = this.round.level();
		level.setBlock(pos, state.setValue(IvStandBlock.FACING, player.getDirection()).setValue(IvStandBlock.FALLEN, true), BlockPlacer.FLAGS);
		level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 1.4F, 0.9F);
		level.playSound(null, pos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 1.6F);
		this.round.noise(player, NoiseKind.CLATTER, this.round.balance().noiseRadius().ivStand(), Vec3.atCenterOf(pos));
		this.round.actionBar(player, Component.translatable("message.polnoch.iv_stand.knocked"));
		this.knocked++;
		Polnoch.LOGGER.info("Round #{}: {} knocked over an IV stand at {}", this.round.id(), player.getName().getString(), pos.toShortString());
	}

	/** Pushing the gurney the player looks at: a click. Empty when the block is no gurney. */
	Optional<Interaction> interaction(ServerPlayer player, BlockPos pos) {
		if (!Gurneys.is(this.round.level().getBlockState(pos))) {
			return Optional.empty();
		}

		return Interaction.instant("gurney:" + pos.asLong(), Component.translatable("hud.polnoch.hint.gurney"), clicker -> {
			if (Gurneys.push(this.round.level(), pos, clicker)) {
				this.pushed++;
			} else {
				this.round.actionBar(clicker, Component.translatable("message.polnoch.gurney.stuck"));
			}

			return dev.polnoch.objective.UseResult.CONSUME;
		}).optional();
	}

	/** IV stands knocked over in this round. */
	public int knocked() {
		return this.knocked;
	}

	/** Gurneys pushed by players in this round. */
	public int pushed() {
		return this.pushed;
	}
}
