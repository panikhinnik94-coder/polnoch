package dev.polnoch.enemy;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * An enemy of a trial in the world: for now a faceless dummy in an orderly's coat («модель-манекен»; real models come at
 * stage 8). It cannot be killed or knocked back and never despawns or saves: a round spawns its enemies and removes
 * them. It is an {@link Enemy}, so a hidden player's heart beats when it comes near.
 *
 * <p>The entity is only the body. Its mind is an {@link EnemyBrain} that the round ticks: every tick the brain tells the
 * body where to go (a velocity) and where to look ({@link #steer}), and the body applies that in its own tick, before
 * the game moves it (collisions, steps, gravity are the game's). Vanilla goals, navigation and look control are off.
 * Without fresh orders (no round, the round ended) it stands still.
 *
 * <p>Stage 7: two things every client sees — its look (the orderly's dress of a zone, {@code look} of its file or of the
 * trial) and, for a body that climbs («Ползун», no gravity: the brain moves it in all three directions), whether it crawls
 * along the floor, a wall or the ceiling, so that it is drawn so.
 */
public final class EnemyEntity extends PathfinderMob implements Enemy {
	/** How fast the body turns towards where it goes, degrees per tick. */
	static final float BODY_TURN = 24.0F;
	/** How fast the head turns towards where it looks, degrees per tick. */
	static final float HEAD_TURN = 30.0F;
	/** How far the head turns from the body. */
	static final float HEAD_LIMIT = 80.0F;
	/** Stage 7: what it wears (the orderly's dress of a zone) and how a climbing body clings ({@link #STANDING} ...). */
	private static final EntityDataAccessor<String> LOOK = SynchedEntityData.defineId(EnemyEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Byte> CLIMB = SynchedEntityData.defineId(EnemyEntity.class, EntityDataSerializers.BYTE);
	public static final byte STANDING = 0;
	public static final byte FLOOR = 1;
	public static final byte CEILING = 2;
	public static final byte WALL = 3;

	private Identifier kind = EnemyDefinition.ORDERLY;
	private Vec3 steer = Vec3.ZERO;
	private long steerUntil = Long.MIN_VALUE;
	private float wantBodyYaw;
	private float wantHeadYaw;
	private float wantPitch;

	public EnemyEntity(EntityType<? extends EnemyEntity> type, Level level) {
		super(type, level);
		this.lookControl = new LookControl(this) {
			@Override
			public void tick() {
				// The brain turns the head itself.
			}
		};
		this.xpReward = 0;
		setPersistenceRequired();
		setCanPickUpLoot(false);
		this.wantBodyYaw = getYRot();
		this.wantHeadYaw = getYRot();
	}

	public static AttributeSupplier.Builder createAttributes() {
		return Mob.createMobAttributes()
				.add(Attributes.MAX_HEALTH, 20.0)
				.add(Attributes.MOVEMENT_SPEED, 0.25)
				.add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
				.add(Attributes.FOLLOW_RANGE, 32.0);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		super.defineSynchedData(builder);
		builder.define(LOOK, EnemyDefinition.DEFAULT_LOOK);
		builder.define(CLIMB, STANDING);
	}

	/** Stage 7: the orderly's dress ({@code EnemyDefinition.LOOKS}). */
	public String look() {
		return this.entityData.get(LOOK);
	}

	public void setLook(String look) {
		this.entityData.set(LOOK, look);
	}

	/** Stage 7: how a climbing body clings — standing, on the floor, on the ceiling, on a wall. */
	public byte climb() {
		return this.entityData.get(CLIMB);
	}

	public void setClimb(byte climb) {
		if (climb() != climb) {
			this.entityData.set(CLIMB, climb);
		}
	}

	/** How a climbing body clings where it is now: ceiling over it, floor under it, else a wall. */
	public static byte climbOf(Level level, EnemyEntity mob) {
		BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + 0.05, mob.getZ());
		// A body on its way along a ceiling hangs a little lower than it rests: the ceiling is within a third of a block.
		BlockPos head = BlockPos.containing(mob.getX(), mob.getBoundingBox().maxY + 0.3, mob.getZ());
		boolean floor = solid(level, feet.below()) && mob.getY() - feet.getY() < 0.25;
		boolean ceiling = solid(level, head) && !floor;

		if (floor) {
			return FLOOR;
		}

		return ceiling ? CEILING : WALL;
	}

	private static boolean solid(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return !state.getCollisionShape(level, pos).isEmpty();
	}

	/** Which enemy this is (content type {@code enemy}). */
	public Identifier kind() {
		return this.kind;
	}

	public void setKind(Identifier kind) {
		this.kind = kind;
	}

	/**
	 * Orders for the next ticks: walk with {@code velocity} (blocks per tick, horizontal), turn the body to
	 * {@code bodyYaw} and the head to {@code headYaw} and {@code pitch}. They hold until game time {@code until}.
	 */
	public void steer(Vec3 velocity, float bodyYaw, float headYaw, float pitch, long until) {
		this.steer = velocity;
		this.wantBodyYaw = bodyYaw;
		this.wantHeadYaw = headYaw;
		this.wantPitch = pitch;
		this.steerUntil = until;
	}

	/** Puts the body and head at a yaw at once (spawning). */
	public void face(float yaw) {
		setYRot(yaw);
		setYHeadRot(yaw);
		this.yBodyRot = yaw;
		this.yBodyRotO = yaw;
		this.yHeadRotO = yaw;
		this.wantBodyYaw = yaw;
		this.wantHeadYaw = yaw;
	}

	/** Where the head looks, as a horizontal unit vector. */
	public Vec3 lookDirection() {
		double yaw = Math.toRadians(getYHeadRot());
		return new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
	}

	@Override
	protected void registerGoals() {
	}

	@Override
	protected BodyRotationControl createBodyControl() {
		return new BodyRotationControl(this) {
			@Override
			public void clientTick() {
				// The body faces where the brain says.
			}
		};
	}

	@Override
	protected void customServerAiStep(ServerLevel level) {
		super.customServerAiStep(level);
		Vec3 motion = getDeltaMovement();
		boolean ordered = level.getGameTime() <= this.steerUntil;
		Vec3 wanted = ordered ? this.steer : Vec3.ZERO;
		// A body without gravity (stage 7, «Ползун») goes where the brain says, up and down too.
		setDeltaMovement(wanted.x, isNoGravity() ? wanted.y : motion.y, wanted.z);
		float body = turn(getYRot(), this.wantBodyYaw, BODY_TURN);
		setYRot(body);
		this.yBodyRot = body;
		float head = turn(getYHeadRot(), this.wantHeadYaw, HEAD_TURN);
		float offset = Mth.wrapDegrees(head - body);

		if (Math.abs(offset) > HEAD_LIMIT) {
			head = body + Math.copySign(HEAD_LIMIT, offset);
		}

		setYHeadRot(head);
		setXRot(turn(getXRot(), this.wantPitch, HEAD_TURN));
	}

	/** {@code from} turned towards {@code to} by at most {@code limit} degrees. */
	static float turn(float from, float to, float limit) {
		float difference = Mth.wrapDegrees(to - from);
		return from + Math.clamp(difference, -limit, limit);
	}

	@Override
	public boolean isInvulnerableTo(ServerLevel level, DamageSource source) {
		return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		// Nothing hurts it; only /kill (which bypasses invulnerability) removes it.
		return source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && super.hurtServer(level, source, amount);
	}

	@Override
	public boolean causeFallDamage(double distance, float multiplier, DamageSource source) {
		return false;
	}

	@Override
	public boolean removeWhenFarAway(double distance) {
		return false;
	}

	@Override
	public boolean canBeLeashed() {
		return false;
	}

	@Override
	public boolean isPushable() {
		// Players cannot shove it out of the way.
		return false;
	}

	@Override
	public boolean canBreatheUnderwater() {
		return true;
	}

	@Override
	public boolean shouldDropExperience() {
		return false;
	}
}
