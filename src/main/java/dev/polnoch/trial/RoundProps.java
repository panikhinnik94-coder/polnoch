package dev.polnoch.trial;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.Motion;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.institute.Tier;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.prop.CurtainBlock;
import dev.polnoch.prop.Gurneys;
import dev.polnoch.prop.IvStandBlock;
import dev.polnoch.sound.Sfx;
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
 * <li><b>Curtains and sheets</b> (v0.6.5, {@link CurtainBlock}): whoever goes through one — a player on their feet or
 *     not, an enemy — parts it with a rustle; it hangs gathered at its ends, letting the eyes through, until
 *     {@link #CURTAIN_OPEN_TICKS} after the last of them went through.</li>
 * </ul>
 * The map puts them where they stand; the next placement of the map puts them back.
 */
public final class RoundProps {
	/** The pole of a stand is this far from the middle of its block (its feet do not count). */
	static final double POLE = 0.15;
	/** v0.6.5: a curtain hangs parted this long after the last body went through it. */
	public static final int CURTAIN_OPEN_TICKS = 30;
	/** v0.6.5: a body this near the cloth (across it, its edge to the cloth's middle) is in it. */
	static final double CLOTH_REACH = 0.1;

	private final Round round;
	/** v0.6.5: the lower halves of the curtains that hang parted, and the tick until which they stay so. */
	private final Map<BlockPos, Integer> parted = new HashMap<>();
	private int knocked;
	private int pushed;
	private int curtainsParted;

	RoundProps(Round round) {
		this.round = round;
	}

	/** Every tick of the playing state: whoever walks into a standing IV stand knocks it over; curtains part and close. */
	void tick() {
		tickStands();
		tickCurtains();
	}

	private void tickStands() {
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

	// --- Curtains and sheets (v0.6.5) ----------------------------------------------------------------------------

	private void tickCurtains() {
		ServerLevel level = this.round.level();
		int now = this.round.playTicks();

		for (ServerPlayer player : this.round.playersAble()) {
			partAround(level, player, now);
		}

		for (EnemyBrain brain : this.round.enemies().brains()) {
			partAround(level, brain.mob(), now);
		}

		Iterator<Map.Entry<BlockPos, Integer>> open = this.parted.entrySet().iterator();

		while (open.hasNext()) {
			Map.Entry<BlockPos, Integer> entry = open.next();

			if (now >= entry.getValue()) {
				open.remove();
				hang(level, entry.getKey(), false);
			}
		}
	}

	/** Parts the curtains a body is in (or keeps them parted while it is). */
	private void partAround(ServerLevel level, LivingEntity body, int now) {
		AABB box = body.getBoundingBox();
		int top = Mth.floor(box.maxY - 0.01);

		for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX); x++) {
			for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ); z++) {
				for (int y = Mth.floor(box.minY); y <= top; y++) {
					BlockPos pos = new BlockPos(x, y, z);
					BlockState state = level.getBlockState(pos);

					if (!CurtainBlock.is(state) || !inCloth(box, pos, state.getValue(CurtainBlock.AXIS))) {
						continue;
					}

					BlockPos lower = state.getValue(CurtainBlock.HALF) == Tier.LOWER ? pos : pos.below();

					if (this.parted.put(lower, now + CURTAIN_OPEN_TICKS) == null) {
						hang(level, lower, true);
						Sfx.play(level, lower, Sfx.CURTAIN_RUSTLE, SoundSource.BLOCKS);
						this.curtainsParted++;
					}
				}
			}
		}
	}

	/** Whether a body reaches the cloth hung across the middle of the block along {@code axis}. */
	static boolean inCloth(AABB box, BlockPos pos, Direction.Axis axis) {
		double middle = axis == Direction.Axis.X ? pos.getZ() + 0.5 : pos.getX() + 0.5;
		double low = axis == Direction.Axis.X ? box.minZ : box.minX;
		double high = axis == Direction.Axis.X ? box.maxZ : box.maxX;
		return low <= middle + CLOTH_REACH && high >= middle - CLOTH_REACH;
	}

	/** Hangs the curtain whose lower half is at {@code lower} parted, or straight again (both its halves). */
	private static void hang(ServerLevel level, BlockPos lower, boolean parted) {
		for (BlockPos pos : new BlockPos[] {lower, lower.above()}) {
			BlockState state = level.getBlockState(pos);

			if (CurtainBlock.is(state) && state.getValue(CurtainBlock.PARTED) != parted) {
				level.setBlock(pos, state.setValue(CurtainBlock.PARTED, parted), BlockPlacer.FLAGS);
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
		Sfx.play(level, pos, Sfx.IV_STAND_CRASH, SoundSource.BLOCKS);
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

	/** v0.6.5: how many times a curtain or a sheet was parted in this round. */
	public int curtainsParted() {
		return this.curtainsParted;
	}

	/** v0.6.5: whether the curtain whose lower half is at {@code lower} hangs parted now. */
	public boolean parted(BlockPos lower) {
		return this.parted.containsKey(lower);
	}
}
