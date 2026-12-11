package dev.polnoch.client.fx;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import dev.polnoch.Polnoch;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.gear.GearState;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.registry.PolnochSounds;
import dev.polnoch.sound.SoundCatalog;

/**
 * The clouding of the gas on the client (stage 9) — what only the clouded player sees and hears, nobody else:
 *
 * <ul>
 * <li><b>steps and whispers that are not there</b>: an orderly's steps somewhere behind, a whisper at the ear;</li>
 * <li><b>enemies that are not there</b>: an orderly stands in the dark down a corridor, looks at the player, comes on —
 *     and is gone when it is close, or when the player looks away (an entity of this client only);</li>
 * <li><b>teammates as shadows</b>: other players are black figures without faces, names or things in their hands
 *     ({@code AvatarRendererMixin});</li>
 * <li><b>marks that drift</b>: team marks and the frames of «Эхо» float off where they are
 *     ({@link #drift(float, float)}, {@code PingHud}, {@code GearHud}).</li>
 * </ul>
 *
 * The picture swims and doubles in the post effect {@code polnoch:clouding}. An antidote (or «Бодрость» 3) ends it all
 * at once: the server sets the clouding to zero.
 */
public final class Clouding {
	/** Ids of this client's phantoms: far below any id the server gives. */
	private static final int PHANTOM_ID = -1_000_000;
	/** Ticks between two phantoms, from, to. */
	private static final int PHANTOM_PAUSE_MIN = 100;
	private static final int PHANTOM_PAUSE_MAX = 220;
	/** Ticks between two false sounds, from, to. */
	private static final int SOUND_PAUSE_MIN = 50;
	private static final int SOUND_PAUSE_MAX = 130;
	/** A phantom stands so long, then comes on; it is gone this close or after so long. */
	private static final int PHANTOM_STAND = 40;
	private static final int PHANTOM_LIFE = 160;
	private static final double PHANTOM_GONE = 4.0;
	private static final double PHANTOM_SPEED = 0.13;

	private static final RandomSource RANDOM = RandomSource.create();
	private static final List<Phantom> PHANTOMS = new ArrayList<>();
	private static int nextPhantom = 1;
	private static int phantomWait = 40;
	private static int soundWait = 30;
	private static int steps;
	private static Vec3 stepsFrom;
	private static int seen;
	private static int heard;
	private static float level;

	private Clouding() {
	}

	/** A phantom of this client. */
	private static final class Phantom {
		final EnemyEntity entity;
		int age;

		Phantom(EnemyEntity entity) {
			this.entity = entity;
		}
	}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(Clouding::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			PHANTOMS.clear();
			level = 0.0F;
		});
	}

	/** How clouded the player is now, 0..1: comes on over a second, fades over the last two. */
	public static float level() {
		return level;
	}

	/** The skin of a teammate seen by a clouded player: a black figure. */
	public static final Identifier SHADOW_SKIN = Polnoch.id("textures/misc/shadow_skin.png");

	/** Whether other players are shadows for this player now. */
	public static boolean shadows() {
		return level > 0.15F;
	}

	/** Whether this player is a shadow to the local player now: anyone else, while the local player is clouded. */
	public static boolean shadowed(Entity entity) {
		Minecraft minecraft = Minecraft.getInstance();
		return shadows() && minecraft.player != null && entity != minecraft.player;
	}

	/** Phantoms that have appeared to this player (the client test). */
	public static int seen() {
		return seen;
	}

	/** False sounds this player has heard (the client test). */
	public static int heard() {
		return heard;
	}

	/** Phantoms standing in the world now. */
	public static int phantoms() {
		return PHANTOMS.size();
	}

	/**
	 * How far a mark on the screen drifts while clouded, pixels of the GUI: {@code [dx, dy]}. Every mark has its own
	 * {@code seed}, so they do not all float together.
	 */
	public static float[] drift(float seed, float time) {
		if (level <= 0.0F) {
			return new float[] {0.0F, 0.0F};
		}

		float amount = 22.0F * level;
		return new float[] {amount * Mth.sin(time * 0.045F + seed * 1.7F), amount * 0.6F * Mth.sin(time * 0.061F + seed * 2.3F + 1.1F)};
	}

	private static void tick(Minecraft client) {
		LocalPlayer player = client.player;
		ClientLevel world = client.level;

		if (player == null || world == null || !ClientGear.inPlay(player)) {
			level = 0.0F;
			clear(world);
			return;
		}

		GearState gear = ClientGear.state(player);
		float target = gear.clouded() <= 0 ? 0.0F : Math.min(1.0F, gear.clouded() / 40.0F);
		// Comes on over a second, goes over two.
		level = target > level ? Math.min(target, level + 0.05F) : Math.max(target, level - 0.025F);

		if (level <= 0.0F) {
			clear(world);
			return;
		}

		tickPhantoms(world, player);
		tickSounds(world, player);
	}

	// --- Phantoms ------------------------------------------------------------------------------------------

	private static void tickPhantoms(ClientLevel world, LocalPlayer player) {
		for (int i = PHANTOMS.size() - 1; i >= 0; i--) {
			Phantom phantom = PHANTOMS.get(i);
			phantom.age++;
			EnemyEntity entity = phantom.entity;
			double distance = entity.position().distanceTo(player.position());
			Vec3 look = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
			Vec3 to = entity.position().add(0, 1.5, 0).subtract(player.getEyePosition()).normalize();
			boolean watched = look.dot(to) > 0.5;

			if (phantom.age > PHANTOM_LIFE || distance < PHANTOM_GONE || phantom.age > PHANTOM_STAND && !watched || level < 0.3F) {
				world.removeEntity(entity.getId(), Entity.RemovalReason.DISCARDED);
				PHANTOMS.remove(i);
				continue;
			}

			// It looks at the player; after a while it comes on, slowly.
			Vec3 toward = player.position().subtract(entity.position());
			float yaw = (float) (Mth.atan2(toward.z, toward.x) * Mth.RAD_TO_DEG) - 90.0F;
			entity.setYRot(yaw);
			entity.setYHeadRot(yaw);
			entity.yBodyRot = yaw;

			if (phantom.age > PHANTOM_STAND) {
				Vec3 step = new Vec3(toward.x, 0.0, toward.z).normalize().scale(PHANTOM_SPEED);
				entity.setPos(entity.getX() + step.x, entity.getY(), entity.getZ() + step.z);
			}
		}

		if (--phantomWait > 0 || level < 0.5F || !PHANTOMS.isEmpty()) {
			return;
		}

		phantomWait = PHANTOM_PAUSE_MIN + RANDOM.nextInt(PHANTOM_PAUSE_MAX - PHANTOM_PAUSE_MIN);
		Vec3 place = phantomPlace(world, player);

		if (place == null) {
			return;
		}

		EnemyEntity entity = PolnochEntities.ORDERLY.create(world, EntitySpawnReason.LOAD);

		if (entity == null) {
			return;
		}

		entity.setId(PHANTOM_ID - nextPhantom++);
		entity.noPhysics = true;
		entity.setNoGravity(true);
		entity.snapTo(place.x, place.y, place.z, 0.0F, 0.0F);
		world.addEntity(entity);
		PHANTOMS.add(new Phantom(entity));
		seen++;
	}

	/**
	 * Where a phantom stands: ahead of the player in the dark, 7 to 13 blocks away, on a floor the player can see; null
	 * when there is no such place this time.
	 */
	private static Vec3 phantomPlace(ClientLevel world, LocalPlayer player) {
		Vec3 eye = player.getEyePosition();

		for (int attempt = 0; attempt < 8; attempt++) {
			float yaw = player.getYRot() + (RANDOM.nextFloat() - 0.5F) * 70.0F;
			Vec3 direction = Vec3.directionFromRotation(0.0F, yaw);
			double distance = 7.0 + RANDOM.nextDouble() * 6.0;
			Vec3 target = eye.add(direction.scale(distance));
			BlockHitResult hit = world.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));

			if (hit.getType() != HitResult.Type.MISS && hit.getLocation().distanceTo(eye) < 6.0) {
				continue;
			}

			Vec3 stand = hit.getType() == HitResult.Type.MISS ? target : hit.getLocation().subtract(direction.scale(0.8));
			BlockPos column = BlockPos.containing(stand);

			// Down to a floor, at most four blocks.
			for (int down = 0; down < 5; down++) {
				BlockPos feet = column.below(down);

				if (world.getBlockState(feet).getCollisionShape(world, feet).isEmpty()
						&& !world.getBlockState(feet.below()).getCollisionShape(world, feet.below()).isEmpty()
						&& world.getBlockState(feet.above()).getCollisionShape(world, feet.above()).isEmpty()) {
					return new Vec3(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
				}
			}
		}

		return null;
	}

	private static void clear(ClientLevel world) {
		if (world != null) {
			for (Phantom phantom : PHANTOMS) {
				world.removeEntity(phantom.entity.getId(), Entity.RemovalReason.DISCARDED);
			}
		}

		PHANTOMS.clear();
		steps = 0;
	}

	// --- Steps and whispers --------------------------------------------------------------------------------

	private static void tickSounds(ClientLevel world, LocalPlayer player) {
		if (steps > 0) {
			// The steps of someone who is not there, every 9 ticks, a little closer each time.
			if (player.tickCount % 9 == 0) {
				SoundEvent step = PolnochSounds.get(Polnoch.id("enemy.step"));

				if (step != null) {
					stepsFrom = stepsFrom.add(player.position().subtract(stepsFrom).normalize().scale(0.35));
					world.playLocalSound(stepsFrom.x, stepsFrom.y, stepsFrom.z, step, SoundSource.HOSTILE, 0.9F, 0.85F + RANDOM.nextFloat() * 0.1F,
							false);
				}

				steps--;
			}

			return;
		}

		if (--soundWait > 0) {
			return;
		}

		soundWait = SOUND_PAUSE_MIN + RANDOM.nextInt(SOUND_PAUSE_MAX - SOUND_PAUSE_MIN);
		heard++;

		if (RANDOM.nextBoolean()) {
			// Steps behind the player.
			float yaw = player.getYRot() + 180.0F + (RANDOM.nextFloat() - 0.5F) * 90.0F;
			stepsFrom = player.position().add(Vec3.directionFromRotation(0.0F, yaw).scale(6.0 + RANDOM.nextDouble() * 3.0));
			steps = 3 + RANDOM.nextInt(3);
		} else {
			// A whisper at the ear.
			float yaw = player.getYRot() + (RANDOM.nextBoolean() ? 90.0F : -90.0F);
			Vec3 ear = player.getEyePosition().add(Vec3.directionFromRotation(0.0F, yaw).scale(1.2));
			// Stage 10: the voice of «Шептун», without a subtitle — it is not there.
			SoundCatalog.line("whisperer.whisper").map(line -> PolnochSounds.get(Polnoch.id(line.event(RANDOM.nextInt(line.variants())))))
					.ifPresent(whisper -> world.playLocalSound(ear.x, ear.y, ear.z, whisper, SoundSource.HOSTILE, 0.7F, 0.95F + RANDOM.nextFloat() * 0.1F,
							false));
		}
	}
}
