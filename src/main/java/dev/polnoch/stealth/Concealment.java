package dev.polnoch.stealth;

import java.util.List;
import java.util.function.ToIntFunction;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.body.Body;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.Motion;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.player.Stat;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.stealth.block.CotBlock;

/**
 * The stealth of one player in a round, on the server: how visible they are ({@link Exposure}), their footsteps, where
 * they hide, their breath and whether an enemy is near their hiding spot. The round owns one per participant next to
 * the body, ticks it after the body and publishes it to the owner's client in the attachment {@code polnoch:stealth}.
 *
 * <ul>
 *     <li><b>Footsteps.</b> Every {@code stealth.step_blocks} blocks walked on the ground make a step noise: crouching
 *     or lying low {@code noise_radius.crouch_step}, walking {@code walk}, sprinting {@code run}, times the surface
 *     ({@link Surface}); «Лёгкий шаг» −30 % for crouching and walking. Broken glass crunches at
 *     {@code glass_underfoot} (half when crouching). Vaults and slides make their own noises.</li>
 *     <li><b>Hiding.</b> Shut in a locker or crate (the round's {@link Senses} puts the player in and lets them out),
 *     the player is held in place. Under a bed (lying low in the block of a bed) and in a dark niche (low, in the dark,
 *     walls on three sides at the feet and at the head) they are hidden as long as they stay.</li>
 *     <li><b>Breath.</b> A hidden player can hold the breath for {@code stealth.hold_breath_seconds} («Крепкие нервы»:
 *     ×1.5); then they gasp (a noise as loud as walking) and cannot hold it again until {@value #BREATH_AGAIN_PERCENT} %
 *     is back. The breath comes back in {@code stealth.breath_recovery_seconds}. While the breath is held, a search of
 *     the hiding spot finds the player with {@code hiding_search.hold_breath_find_chance}.</li>
 *     <li><b>Heartbeat.</b> While hidden, an enemy (any creature of the {@link Enemy} kind) within
 *     {@code stealth.heartbeat_range} makes the heart beat on the client, faster the closer it is.</li>
 * </ul>
 */
public final class Concealment {
	/** After an empty breath, it can be held again from this share. */
	public static final int BREATH_AGAIN_PERCENT = 30;
	/** Crouching over broken glass halves its crunch. */
	public static final double GLASS_CROUCH_SHARE = 0.5;
	/** A player who has not moved for this many ticks stands still. */
	static final int STILL_TICKS = 10;
	/** Farther than this from their hiding spot, a shut-in player is put back. */
	static final double HOLD_SLACK = 0.35;
	private static final int THREAT_EVERY = 10;
	/** Share of {@code stealth.heartbeat_range} within which a player in the open hears their heart (hidden: all of it). */
	public static final double OPEN_HEARTBEAT_SHARE = 2.0 / 3.0;

	private final Host host;
	private Exposure exposure = Exposure.NONE;
	private HidingKind hiding = HidingKind.NONE;
	private BlockPos spot;
	private Direction front;
	private Vec3 spotFeet;
	private Vec3 lastPos;
	private int stillTicks = STILL_TICKS;
	private double walked;
	private double breath = 1.0;
	private double breathScale = 1.0;
	private boolean holding;
	private boolean breathless;
	private int threat;
	private int ticks;
	private int noiseSerial;
	private double lastNoise;
	private boolean seenEntering;
	private boolean attached;

	public Concealment(Host host) {
		this.host = host;
	}

	/** What the concealment needs from the round it lives in. */
	public interface Host {
		BalanceDefinition balance();

		/** The player made a noise of this radius. */
		void noise(ServerPlayer player, NoiseKind kind, double radius, Vec3 pos);

		/** The light at the player, from the round's light field (stage 22): blocks and light sources. */
		int light(ServerPlayer player);

		/** The light in a block, from the round's light field. */
		int light(BlockPos pos);

		/**
		 * Stage 9: whether an enemy hunts the player now ({@link StealthState#HUNT_NONE}, {@code HUNT_SEARCH},
		 * {@code HUNT_CHASE}); the player's client closes the picture in while it does.
		 */
		default int hunted(ServerPlayer player) {
			return StealthState.HUNT_NONE;
		}
	}

	// --- State -------------------------------------------------------------------------------------------

	public Exposure exposure() {
		return this.exposure;
	}

	public HidingKind hiding() {
		return this.hiding;
	}

	/** The block a shut-in or hidden player's feet are in, or null. */
	public BlockPos spot() {
		return this.spot;
	}

	public Direction front() {
		return this.front;
	}

	public double breath() {
		return this.breath;
	}

	public boolean holdingBreath() {
		return this.holding;
	}

	public boolean breathless() {
		return this.breathless;
	}

	/** 0 when no enemy is near the hidden player, up to 3 when one is very close. */
	public int threat() {
		return this.threat;
	}

	/** Radius of the player's last noise. */
	public double lastNoise() {
		return this.lastNoise;
	}

	/** Whether someone saw the player get into their hiding spot (stage 4 enemies set it; a search is then likelier). */
	public boolean seenEntering() {
		return this.seenEntering;
	}

	public void setSeenEntering(boolean seen) {
		this.seenEntering = seen;
	}

	// --- Attaching ---------------------------------------------------------------------------------------

	public void attach(ServerPlayer player) {
		this.attached = true;
		this.lastPos = player.position();
		this.stillTicks = STILL_TICKS;
		this.walked = 0.0;
		publish(player);
	}

	/** The player leaves play: out of any hiding spot (without moving them), the attachment goes. */
	public void detach(ServerPlayer player, Body body) {
		this.attached = false;
		clearHiding(player, body);
		this.holding = false;
		player.removeAttached(PolnochAttachments.STEALTH);
	}

	public boolean attached() {
		return this.attached;
	}

	// --- Ticking -----------------------------------------------------------------------------------------

	/** One playing tick of a player in play, after the body's tick. */
	public void tick(ServerPlayer player, Body body) {
		if (!this.attached) {
			return;
		}

		this.ticks++;
		BalanceDefinition balance = this.host.balance();
		BodyState state = body.state();
		Vec3 pos = player.position();
		double moved = this.lastPos == null ? 0.0 : Math.hypot(pos.x - this.lastPos.x, pos.z - this.lastPos.z);
		boolean jumped = moved > 2.0;
		this.lastPos = pos;
		boolean moving = !jumped && moved > 0.01;
		this.stillTicks = moving ? 0 : Math.min(1000, this.stillTicks + 1);
		boolean low = state.prone() || player.isShiftKeyDown() || player.getPose() == Pose.CROUCHING || player.getPose() == Pose.SWIMMING;
		Exposure.Motion motion = this.stillTicks >= STILL_TICKS ? Exposure.Motion.STILL
				: player.isSprinting() ? Exposure.Motion.RUN : Exposure.Motion.WALK;

		if (this.hiding.enclosed()) {
			holdInPlace(player);
		} else {
			HidingKind passive = state.downed() ? HidingKind.NONE : passiveHiding(player.level(), pos, low, balance, this.host::light);

			if (passive != this.hiding) {
				setPassive(player, body, passive);
			}
		}

		int light = this.host.light(player);
		this.exposure = Exposure.of(light, low || this.hiding.prone(), motion, this.hiding, body.stat(Stat.DARK_VISIBILITY), balance);

		if (moving && player.onGround() && !this.hiding.enclosed() && (state.motion() == Motion.NONE || state.motion() == Motion.PRONE)) {
			this.walked += moved;

			if (this.walked >= balance.stealth().stepBlocks()) {
				this.walked = 0.0;
				step(player, body, low, motion);
			}
		}

		this.breathScale = body.stat(Stat.BREATH_TIME);
		tickBreath(player, balance);

		if (this.ticks % THREAT_EVERY == 0) {
			// Hidden, the heart is heard from the full range; in the open only when the enemy is closer (stage 6).
			this.threat = threat(player, balance.stealth().heartbeatRange() * (this.hiding.hidden() ? 1.0 : OPEN_HEARTBEAT_SHARE));
		}

		publish(player);
	}

	private void step(ServerPlayer player, Body body, boolean low, Exposure.Motion motion) {
		BalanceDefinition balance = this.host.balance();
		Surface surface = Surface.under(player.level(), player.position());
		NoiseKind kind;
		double radius;

		if (surface == Surface.BROKEN_GLASS) {
			kind = NoiseKind.GLASS;
			radius = balance.noiseRadius().glassUnderfoot() * (low ? GLASS_CROUCH_SHARE : 1.0);
		} else {
			kind = low ? NoiseKind.CROUCH_STEP : motion == Exposure.Motion.RUN ? NoiseKind.RUN : NoiseKind.WALK;
			radius = kind.radius(balance.noiseRadius()) * surface.multiplier(balance.stealth());

			if (kind != NoiseKind.RUN) {
				radius *= body.stat(Stat.STEP_NOISE);
			}
		}

		this.host.noise(player, kind, radius, player.position());
		surfaceSound(player, surface, low);
	}

	/** Loud floors sound under the feet for everyone near (the game's own footsteps play as well). */
	private static void surfaceSound(ServerPlayer player, Surface surface, boolean low) {
		SoundEvent sound;
		float volume;
		float pitch;

		switch (surface) {
			case BROKEN_GLASS -> {
				sound = SoundEvents.GLASS_BREAK;
				volume = low ? 0.25F : 0.5F;
				pitch = 1.7F + player.getRandom().nextFloat() * 0.2F;
			}
			case METAL -> {
				sound = SoundEvents.CHAIN_STEP;
				volume = low ? 0.4F : 0.8F;
				pitch = 0.8F;
			}
			case WATER -> {
				sound = SoundEvents.PLAYER_SPLASH;
				volume = low ? 0.08F : 0.18F;
				pitch = 1.4F + player.getRandom().nextFloat() * 0.2F;
			}
			default -> {
				return;
			}
		}

		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
	}

	// --- Hiding ------------------------------------------------------------------------------------------

	/** Shut the player in a locker or crate at {@code spot}, looking out of {@code front}. */
	public void shutIn(ServerPlayer player, Body body, HidingKind kind, BlockPos spot, Direction front, Vec3 feet) {
		this.hiding = kind;
		this.spot = spot.immutable();
		this.front = front;
		this.spotFeet = feet;
		this.holding = false;
		this.walked = 0.0;
		body.setHiding(player, kind);
		publish(player);
	}

	/**
	 * Under a bed at {@code spot}, lying low (the round has put the player there). The player stays hidden as long as
	 * they lie in the bed's block; crawling out ends it.
	 */
	public void tuckUnder(ServerPlayer player, Body body, BlockPos spot) {
		this.hiding = HidingKind.UNDER_BED;
		this.spot = spot.immutable();
		this.front = null;
		this.spotFeet = null;
		this.walked = 0.0;
		body.setHiding(player, HidingKind.UNDER_BED);
		publish(player);
	}

	/** Out of the hiding spot (the round moves the player out of a locker or crate). */
	public void clearHiding(ServerPlayer player, Body body) {
		this.hiding = HidingKind.NONE;
		this.spot = null;
		this.front = null;
		this.spotFeet = null;
		this.holding = false;
		this.seenEntering = false;
		body.setHiding(player, HidingKind.NONE);
	}

	private void setPassive(ServerPlayer player, Body body, HidingKind kind) {
		this.hiding = kind;
		this.spot = kind.hidden() ? player.blockPosition() : null;
		this.front = null;
		this.spotFeet = null;

		if (!kind.hidden()) {
			this.holding = false;
			this.seenEntering = false;
		}

		body.setHiding(player, kind);
	}

	/** A player shut in a locker or crate stays where they are. */
	private void holdInPlace(ServerPlayer player) {
		if (this.spotFeet != null && player.position().distanceTo(this.spotFeet) > HOLD_SLACK) {
			player.teleport(new TeleportTransition(player.level(), this.spotFeet, Vec3.ZERO, player.getYRot(), player.getXRot(),
					TeleportTransition.DO_NOTHING));
			this.lastPos = this.spotFeet;
		}
	}

	/**
	 * Hidden without being shut in: lying low in the block of a bed, or low in a dark niche (light at most
	 * {@code dark_light_threshold} — by the round's light field — and walls on at least three of the four sides both at
	 * the feet and a block up).
	 */
	static HidingKind passiveHiding(ServerLevel level, Vec3 pos, boolean low, BalanceDefinition balance, ToIntFunction<BlockPos> lightAt) {
		if (!low) {
			return HidingKind.NONE;
		}

		BlockPos feet = BlockPos.containing(pos.x, pos.y + 0.1, pos.z);

		if (level.getBlockState(feet).getBlock() instanceof CotBlock) {
			return HidingKind.UNDER_BED;
		}

		int light = Math.max(lightAt.applyAsInt(feet), lightAt.applyAsInt(feet.above()));

		if (light <= balance.visibility().darkLightThreshold() && walled(level, feet) >= 3 && walled(level, feet.above()) >= 3) {
			return HidingKind.NICHE;
		}

		return HidingKind.NONE;
	}

	/** How many of the four sides of the block are closed by a wall (a full block or a closed door). */
	static int walled(ServerLevel level, BlockPos pos) {
		int walls = 0;

		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos next = pos.relative(side);
			BlockState state = level.getBlockState(next);

			if (state.getBlock() instanceof DoorBlock ? !state.getValue(DoorBlock.OPEN) : Block.isShapeFullBlock(state.getCollisionShape(level, next))) {
				walls++;
			}
		}

		return walls;
	}

	// --- Breath ------------------------------------------------------------------------------------------

	/** The client pressed or let go of the «hold breath» key. Only a hidden player who has breath left can hold it. */
	public void setHoldingBreath(ServerPlayer player, boolean on) {
		boolean holding = on && this.hiding.hidden() && !this.breathless && this.breath > 0.0;

		if (holding != this.holding) {
			this.holding = holding;
			publish(player);
		}
	}

	private void tickBreath(ServerPlayer player, BalanceDefinition balance) {
		BalanceDefinition.Stealth rules = balance.stealth();

		if (this.holding && !this.hiding.hidden()) {
			this.holding = false;
		}

		if (this.holding) {
			double seconds = rules.holdBreathSeconds() * this.breathScale;
			this.breath = Math.max(0.0, this.breath - 1.0 / (seconds * 20));

			if (this.breath <= 0.0) {
				this.holding = false;
				this.breathless = true;
				this.host.noise(player, NoiseKind.GASP, NoiseKind.GASP.radius(balance.noiseRadius()), player.getEyePosition());
				player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_BREATH, SoundSource.PLAYERS, 1.0F, 0.8F);
			}
		} else {
			this.breath = Math.min(1.0, this.breath + 1.0 / (rules.breathRecoverySeconds() * 20));

			if (this.breathless && this.breath * 100 >= BREATH_AGAIN_PERCENT) {
				this.breathless = false;
			}
		}
	}

	// --- Threat ------------------------------------------------------------------------------------------

	/** How close the nearest enemy is: 0 out of range, 1 within it, 2 within two thirds, 3 within a third. */
	private static int threat(ServerPlayer player, double range) {
		AABB box = player.getBoundingBox().inflate(range);
		List<Mob> enemies = player.level().getEntitiesOfClass(Mob.class, box, mob -> mob instanceof Enemy && mob.isAlive());
		double nearest = Double.POSITIVE_INFINITY;

		for (Mob enemy : enemies) {
			nearest = Math.min(nearest, enemy.distanceTo(player));
		}

		if (nearest > range) {
			return 0;
		}

		return nearest <= range / 3 ? 3 : nearest <= range * 2 / 3 ? 2 : 1;
	}

	// --- Noises and publishing -----------------------------------------------------------------------------

	/** The round tells the concealment about every noise the player made (for the HUD mark). */
	public void noted(double radius) {
		this.lastNoise = radius;
		this.noiseSerial++;
	}

	private void publish(ServerPlayer player) {
		if (!this.attached) {
			return;
		}

		int facing = this.hiding.enclosed() && this.front != null ? this.front.get2DDataValue() : -1;
		player.setAttached(PolnochAttachments.STEALTH, new StealthState(this.exposure.percent(), this.exposure.light(), facing,
				(int) Math.round(this.breath * 100), this.holding, this.breathless, this.threat, (int) Math.round(this.lastNoise * 10),
				this.noiseSerial, this.host.hunted(player)));
	}
}
