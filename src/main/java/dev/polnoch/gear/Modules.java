package dev.polnoch.gear;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.entity.ThrownGadget;
import dev.polnoch.net.EchoPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * What the modules of a round do (stage 5, docs/BIBLE.md «Модули»), and what they leave in the world while it lasts:
 * smoke clouds, chirping decoys, snares on the floor.
 *
 * <ul>
 *     <li><b>«Искра»</b> stuns every enemy in a cone in front of the player (and the one that holds them).</li>
 *     <li><b>«Бодрость»</b> heals and speeds up the allies around; upgraded, helps the unconscious up and ends clouding.</li>
 *     <li><b>«Эхо»</b> shows enemies and things through walls to the player (upgraded: traps, the whole team).</li>
 *     <li><b>«Туман»</b> throws a canister; where it lands a smoke cloud stands: enemies in it lose everyone and see
 *     nothing through it ({@link #blocksSight}); upgraded, they are slowed in it, and the canister lands silently.</li>
 *     <li><b>«Сверчок»</b> throws a decoy that chirps — a noise enemies come to — until it runs down.</li>
 *     <li><b>«Капкан»</b> puts a snare on the floor; the first enemy that steps in is held. Calm enemies step around a
 *     snare they can see ({@link #avoided}); upgraded, they do not see it.</li>
 * </ul>
 */
public final class Modules {
	/** Particles of a cloud are sent this often. */
	static final int SMOKE_EVERY = 3;
	/** Trap marks «Эхо» shows at most. */
	static final int MAX_TRAPS = 64;

	private final Round round;
	private final Map<UUID, Thrown> thrown = new HashMap<>();
	private final List<Cloud> clouds = new ArrayList<>();
	private final List<Decoy> decoys = new ArrayList<>();
	private final Map<BlockPos, Snare> snares = new LinkedHashMap<>();
	private int uses;
	private EchoPayload lastEcho = new EchoPayload(0, List.of());
	private int lastEchoShown;

	public Modules(Round round) {
		this.round = round;
	}

	/** A gadget in flight: what it becomes when it lands. */
	private record Thrown(ModuleDefinition.Effect effect, ModuleDefinition.Level level, UUID owner) {
	}

	/** A smoke cloud: where, how big, until when, how much it slows. */
	public static final class Cloud {
		private final Vec3 center;
		private final double radius;
		private final int until;
		private final int slowPercent;
		private final ThrownGadget canister;
		private final Set<EnemyBrain> inside = new HashSet<>();

		Cloud(Vec3 center, double radius, int until, int slowPercent, ThrownGadget canister) {
			this.center = center;
			this.radius = radius;
			this.until = until;
			this.slowPercent = slowPercent;
			this.canister = canister;
		}

		public Vec3 center() {
			return this.center;
		}

		public double radius() {
			return this.radius;
		}

		public boolean contains(Vec3 point) {
			return point.distanceTo(this.center) <= this.radius;
		}
	}

	/** A decoy: who threw it, until when, how often and how loud it chirps. */
	private static final class Decoy {
		final ThrownGadget entity;
		final UUID owner;
		final int until;
		final int interval;
		final double noise;
		final boolean voice;
		int next;

		Decoy(ThrownGadget entity, UUID owner, int until, int interval, double noise, boolean voice, int next) {
			this.entity = entity;
			this.owner = owner;
			this.until = until;
			this.interval = interval;
			this.noise = noise;
			this.voice = voice;
			this.next = next;
		}
	}

	/** A snare on the floor: whose, how long it holds, whether enemies see it. */
	public record Snare(BlockPos pos, UUID owner, int ticks, boolean hidden) {
	}

	// --- What the round and tests ask ----------------------------------------------------------------------

	public List<Cloud> clouds() {
		return List.copyOf(this.clouds);
	}

	public List<Snare> snares() {
		return List.copyOf(this.snares.values());
	}

	/** Decoys chirping now. */
	public int decoys() {
		return this.decoys.size();
	}

	/** Modules used in this round. */
	public int uses() {
		return this.uses;
	}

	/** The marks of the last «Эхо» (tests). */
	public EchoPayload lastEcho() {
		return this.lastEcho;
	}

	/** How many players the last «Эхо» was shown to (tests). */
	public int lastEchoShown() {
		return this.lastEchoShown;
	}

	/** Whether smoke stands between two points (the line passes through a cloud): nothing is seen through it. */
	public boolean blocksSight(Vec3 from, Vec3 to) {
		for (Cloud cloud : this.clouds) {
			if (cloud.contains(from) || cloud.contains(to) || distanceToSegment(cloud.center, from, to) <= cloud.radius) {
				return true;
			}
		}

		return false;
	}

	/** A calm enemy steps around a snare it can see. */
	public boolean avoided(BlockPos pos) {
		Snare snare = this.snares.get(pos);
		return snare != null && !snare.hidden();
	}

	private static double distanceToSegment(Vec3 point, Vec3 a, Vec3 b) {
		Vec3 ab = b.subtract(a);
		double length = ab.lengthSqr();

		if (length < 1e-9) {
			return point.distanceTo(a);
		}

		double t = Math.clamp(point.subtract(a).dot(ab) / length, 0.0, 1.0);
		return point.distanceTo(a.add(ab.scale(t)));
	}

	// --- Using a module ------------------------------------------------------------------------------------

	/**
	 * The player pressed the module key: if a charge is ready, the module does its thing and takes the charge.
	 *
	 * @return whether it was used
	 */
	public boolean activate(ServerPlayer player, Participant participant) {
		Gear gear = participant.gear();
		Optional<ModuleDefinition> module = gear.moduleDefinition();

		if (module.isEmpty()) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.module.none"));
			return false;
		}

		if (!participant.role().able() || participant.concealment().hiding().enclosed()) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.gear.cannot_now"));
			return false;
		}

		if (gear.charges() <= 0) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.module.cooldown", Component.translatable(module.get().name()),
					(gear.cooldown() + 19) / 20));
			return false;
		}

		ModuleDefinition.Level level = module.get().level(gear.level());
		boolean used = switch (module.get().effect()) {
			case SPARK -> spark(player, level);
			case VIGOR -> vigor(player, level);
			case ECHO -> echo(player, level);
			case FOG, CRICKET -> throwGadget(player, module.get().effect(), level);
			case SNARE -> snare(player, level);
		};

		if (used) {
			gear.spendCharge(player);
			this.uses++;
			Polnoch.LOGGER.info("Round #{}: {} used module {} (level {})", this.round.id(), player.getName().getString(), gear.module().orElseThrow(),
					gear.level());
			this.round.post(TrialEvent.at(EventKind.MODULE_USED, gear.module().orElseThrow().toString(), player.getUUID(), player.position()));
		}

		return used;
	}

	/** «Искра»: every enemy in the cone (in sight) and the one holding the player are stunned. */
	private boolean spark(ServerPlayer player, ModuleDefinition.Level level) {
		ServerLevel world = player.level();
		Vec3 eye = player.getEyePosition();
		Vec3 look = look(player);
		double cosine = Math.cos(Math.toRadians(level.angle() / 2.0));
		Optional<EnemyBrain> holder = this.round.enemies().holder(player.getUUID());
		int stunned = 0;

		for (EnemyBrain brain : this.round.enemies().brains()) {
			Vec3 center = brain.mob().getBoundingBox().getCenter();
			Vec3 to = center.subtract(eye);
			double distance = to.length();
			boolean inCone = distance <= level.range() && (distance < 1.0 || to.normalize().dot(look) >= cosine) && clear(world, eye, center);

			if (inCone || holder.isPresent() && holder.get() == brain) {
				brain.stun(level.ticks());
				world.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y + 0.5, center.z, 16, 0.3, 0.5, 0.3, 0.1);
				stunned++;
			}
		}

		for (double d = 0.8; d <= level.range(); d += 0.6) {
			Vec3 at = eye.add(look.scale(d));
			world.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y - 0.2, at.z, 3, d * 0.12, d * 0.12, d * 0.12, 0.05);
		}

		world.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 0.45F, 1.9F);
		this.round.noise(eye, NoiseKind.GEAR, level.noise(), Optional.of(player.getUUID()));
		player.sendOverlayMessage(Component.translatable("message.polnoch.module.spark", stunned));
		return true;
	}

	/** «Бодрость»: allies around (the player too) are healed and sped up; upgraded, the unconscious get up, clouding ends. */
	private boolean vigor(ServerPlayer player, ModuleDefinition.Level level) {
		ServerLevel world = player.level();
		int helped = 0;

		for (ServerPlayer other : this.round.playersInPlay()) {
			if (other.distanceTo(player) > level.radius()) {
				continue;
			}

			Optional<Participant> participant = this.round.participant(other.getUUID());

			if (participant.isEmpty()) {
				continue;
			}

			if (participant.get().role() == PlayerRole.DOWNED) {
				if (level.has(ModuleDefinition.Perk.REVIVE)) {
					this.round.revive(other, player);
					helped++;
				}

				continue;
			}

			Body body = participant.get().body();

			if (level.healStages() > 0) {
				body.heal(other, level.healStages());
			}

			if (level.speedPercent() > 0 && level.seconds() > 0) {
				participant.get().gear().boost(other, level.speedPercent(), level.ticks());
			}

			if (level.has(ModuleDefinition.Perk.CURE_CLOUDING)) {
				participant.get().gear().cure(other);
			}

			world.sendParticles(ParticleTypes.HAPPY_VILLAGER, other.getX(), other.getY() + 1.0, other.getZ(), 10, 0.4, 0.6, 0.4, 0.0);
			helped++;
		}

		world.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.6F, 1.6F);
		player.sendOverlayMessage(Component.translatable("message.polnoch.module.vigor", helped));
		return true;
	}

	/** «Эхо»: marks of enemies and things (traps too, upgraded) around the player, for the player or the whole team. */
	private boolean echo(ServerPlayer player, ModuleDefinition.Level level) {
		ServerLevel world = player.level();
		Vec3 center = player.position();
		double radius = level.radius();
		List<EchoPayload.Mark> marks = new ArrayList<>();

		for (EnemyBrain brain : this.round.enemies().brains()) {
			if (brain.mob().position().distanceTo(center) <= radius) {
				marks.add(new EchoPayload.Mark(EchoPayload.ENEMY, brain.mob().getId(), brain.mob().blockPosition()));
			}
		}

		for (BlockPos pos : this.round.gear().loot().withLoot()) {
			if (Vec3.atCenterOf(pos).distanceTo(center) <= radius) {
				marks.add(new EchoPayload.Mark(EchoPayload.THING, -1, pos));
			}
		}

		for (ItemEntity item : world.getEntitiesOfClass(ItemEntity.class, new AABB(center, center).inflate(radius), ItemEntity::isAlive)) {
			marks.add(new EchoPayload.Mark(EchoPayload.THING, item.getId(), item.blockPosition()));
		}

		if (level.has(ModuleDefinition.Perk.SHOW_TRAPS)) {
			marks.addAll(traps(world, center, radius));
		}

		EchoPayload payload = new EchoPayload(level.ticks(), List.copyOf(marks));
		List<ServerPlayer> shown = level.has(ModuleDefinition.Perk.TEAM) ? this.round.playersInPlay() : List.of(player);

		for (ServerPlayer target : shown) {
			PolnochNetwork.send(target, payload);
		}

		this.lastEcho = payload;
		this.lastEchoShown = shown.size();

		world.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.8F, 0.6F);
		player.sendOverlayMessage(Component.translatable("message.polnoch.module.echo", marks.size()));
		return true;
	}

	/**
	 * Loud floors, snares, tripwires and the armed traps of stage 7 within the radius (the map's box), nearest first, at
	 * most {@value #MAX_TRAPS}.
	 */
	private List<EchoPayload.Mark> traps(ServerLevel world, Vec3 center, double radius) {
		List<EchoPayload.Mark> traps = new ArrayList<>();
		var bounds = this.round.mapBounds();
		int r = (int) Math.ceil(radius);
		BlockPos origin = BlockPos.containing(center);

		for (int x = Math.max(bounds.minX(), origin.getX() - r); x <= Math.min(bounds.maxX(), origin.getX() + r); x++) {
			for (int z = Math.max(bounds.minZ(), origin.getZ() - r); z <= Math.min(bounds.maxZ(), origin.getZ() + r); z++) {
				for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
					BlockPos pos = new BlockPos(x, y, z);
					BlockState state = world.getBlockState(pos);

					if ((state.is(PolnochBlocks.BROKEN_GLASS) || state.is(PolnochBlocks.PUDDLE) || state.is(PolnochBlocks.FLOOR_GRATE)
							|| state.is(PolnochBlocks.SNARE) || state.is(PolnochBlocks.TRIPWIRE) || this.round.traps().isTrap(pos))
							&& Vec3.atCenterOf(pos).distanceTo(center) <= radius) {
						traps.add(new EchoPayload.Mark(EchoPayload.TRAP, -1, pos));
					}
				}
			}
		}

		traps.sort((a, b) -> Double.compare(Vec3.atCenterOf(a.pos()).distanceTo(center), Vec3.atCenterOf(b.pos()).distanceTo(center)));
		return traps.size() > MAX_TRAPS ? List.copyOf(traps.subList(0, MAX_TRAPS)) : traps;
	}

	/** «Туман», «Сверчок»: the canister or the decoy flies along the look. */
	private boolean throwGadget(ServerPlayer player, ModuleDefinition.Effect effect, ModuleDefinition.Level level) {
		ServerLevel world = player.level();
		ItemStack stack = new ItemStack(effect == ModuleDefinition.Effect.FOG ? PolnochItems.SMOKE_CANISTER : PolnochItems.CRICKET);
		ThrownGadget gadget = Projectile.spawnProjectileFromRotation(ThrownGadget::new, world, stack, player, 0.0F, (float) level.throwSpeed(), 1.0F);
		this.thrown.put(gadget.getUUID(), new Thrown(effect, level, player.getUUID()));
		world.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.5F, 0.5F);
		return true;
	}

	/** A gadget lies on the floor: the smoke rises, or the decoy starts chirping. */
	public void landed(ThrownGadget gadget) {
		Thrown what = this.thrown.remove(gadget.getUUID());

		if (what == null) {
			gadget.discard();
			return;
		}

		ServerLevel world = (ServerLevel) gadget.level();
		Vec3 at = gadget.position();
		int now = this.round.playTicks();

		if (what.effect() == ModuleDefinition.Effect.FOG) {
			if (!what.level().has(ModuleDefinition.Perk.SILENT) && what.level().noise() > 0) {
				this.round.noise(at, NoiseKind.THROWN, what.level().noise(), Optional.of(what.owner()));
				world.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1.0F, 0.6F);
			}

			this.clouds.add(new Cloud(at.add(0.0, 1.0, 0.0), what.level().radius(), now + what.level().ticks(), what.level().slowPercent(), gadget));
			Polnoch.LOGGER.info("Round #{}: smoke at {} {} {} (radius {})", this.round.id(), Math.round(at.x), Math.round(at.y), Math.round(at.z),
					what.level().radius());
		} else {
			int interval = Math.max(1, (int) Math.round(what.level().intervalSeconds() * 20));
			this.decoys.add(new Decoy(gadget, what.owner(), now + what.level().ticks(), interval, what.level().noise(),
					what.level().has(ModuleDefinition.Perk.VOICE), now));
		}
	}

	/** «Капкан»: a snare on the floor where the player looks (within reach), or just in front of them. */
	private boolean snare(ServerPlayer player, ModuleDefinition.Level level) {
		ServerLevel world = player.level();
		Optional<BlockPos> spot = snareSpot(player, level.range());

		if (spot.isEmpty()) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.module.snare_nowhere"));
			return false;
		}

		BlockPos pos = spot.get();
		world.setBlock(pos, PolnochBlocks.SNARE.defaultBlockState(), Block.UPDATE_ALL);
		this.snares.put(pos, new Snare(pos, player.getUUID(), level.ticks(), level.has(ModuleDefinition.Perk.HIDDEN)));
		world.playSound(null, pos, SoundEvents.TRIPWIRE_ATTACH, SoundSource.PLAYERS, 1.0F, 0.6F);

		if (level.noise() > 0) {
			this.round.noise(Vec3.atCenterOf(pos), NoiseKind.GEAR, level.noise(), Optional.of(player.getUUID()));
		}

		return true;
	}

	private Optional<BlockPos> snareSpot(ServerPlayer player, double range) {
		ServerLevel world = player.level();
		Vec3 eye = player.getEyePosition();
		Vec3 look = look(player);
		BlockHitResult hit = world.clip(new ClipContext(eye, eye.add(look.scale(range)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		List<BlockPos> candidates = new ArrayList<>();

		if (hit.getType() == HitResult.Type.BLOCK && hit.getDirection() == Direction.UP) {
			candidates.add(hit.getBlockPos().above());
		}

		Vec3 flat = new Vec3(look.x, 0.0, look.z);
		Vec3 ahead = flat.lengthSqr() < 1e-6 ? player.position() : player.position().add(flat.normalize().scale(1.2));
		candidates.add(BlockPos.containing(ahead.x, player.getY() + 0.1, ahead.z));
		candidates.add(player.blockPosition());

		for (BlockPos pos : candidates) {
			BlockState there = world.getBlockState(pos);
			BlockPos below = pos.below();

			if ((there.isAir() || there.canBeReplaced()) && !there.is(PolnochBlocks.SNARE) && world.getBlockState(below).isFaceSturdy(world, below, Direction.UP)
					&& world.getBlockState(pos).getCollisionShape(world, pos, CollisionContext.empty()).isEmpty()) {
				return Optional.of(pos.immutable());
			}
		}

		return Optional.empty();
	}

	// --- Ticking -------------------------------------------------------------------------------------------

	public void tick() {
		int now = this.round.playTicks();
		ServerLevel world = this.round.level();
		tickClouds(world, now);
		tickDecoys(world, now);
		tickSnares(world);
	}

	private void tickClouds(ServerLevel world, int now) {
		Iterator<Cloud> iterator = this.clouds.iterator();

		while (iterator.hasNext()) {
			Cloud cloud = iterator.next();

			if (now >= cloud.until) {
				cloud.canister.discard();
				iterator.remove();
				continue;
			}

			if (now % SMOKE_EVERY == 0) {
				int count = (int) Math.round(cloud.radius * 4);
				world.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cloud.center.x, cloud.center.y, cloud.center.z, count, cloud.radius * 0.45,
						0.6, cloud.radius * 0.45, 0.004);
				world.sendParticles(ParticleTypes.LARGE_SMOKE, cloud.center.x, cloud.center.y - 0.6, cloud.center.z, count / 2, cloud.radius * 0.4, 0.3,
						cloud.radius * 0.4, 0.01);
			}

			for (EnemyBrain brain : this.round.enemies().brains()) {
				boolean in = cloud.contains(brain.mob().getEyePosition()) || cloud.contains(brain.mob().position());

				if (in && cloud.inside.add(brain)) {
					// Into the smoke: it loses everyone at once.
					brain.blind();
				} else if (!in) {
					cloud.inside.remove(brain);
				}

				if (in && cloud.slowPercent > 0) {
					brain.slow(1.0 - cloud.slowPercent / 100.0, 10);
				}
			}
		}
	}

	private void tickDecoys(ServerLevel world, int now) {
		Iterator<Decoy> iterator = this.decoys.iterator();

		while (iterator.hasNext()) {
			Decoy decoy = iterator.next();

			if (now >= decoy.until || decoy.entity.isRemoved()) {
				decoy.entity.discard();
				iterator.remove();
				continue;
			}

			if (now >= decoy.next) {
				decoy.next = now + decoy.interval;
				Vec3 at = decoy.entity.position().add(0.0, 0.2, 0.0);
				this.round.noise(at, decoy.voice ? NoiseKind.VOICE : NoiseKind.DECOY, decoy.noise, Optional.of(decoy.owner));

				if (decoy.voice) {
					world.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_BREATH, SoundSource.PLAYERS, 1.0F, 1.3F);
				} else {
					world.playSound(null, at.x, at.y, at.z, SoundEvents.SILVERFISH_AMBIENT, SoundSource.PLAYERS, 1.0F, 1.9F);
				}

				world.sendParticles(ParticleTypes.NOTE, at.x, at.y + 0.4, at.z, 1, 0.0, 0.0, 0.0, 0.5);
			}
		}
	}

	private void tickSnares(ServerLevel world) {
		Iterator<Map.Entry<BlockPos, Snare>> iterator = this.snares.entrySet().iterator();

		while (iterator.hasNext()) {
			Snare snare = iterator.next().getValue();

			if (!world.getBlockState(snare.pos()).is(PolnochBlocks.SNARE)) {
				iterator.remove();
				continue;
			}

			Vec3 center = Vec3.atBottomCenterOf(snare.pos());

			for (EnemyBrain brain : this.round.enemies().brains()) {
				Vec3 feet = brain.mob().position();

				if (Math.hypot(feet.x - center.x, feet.z - center.z) <= 0.65 && Math.abs(feet.y - center.y) < 1.0) {
					brain.immobilize(snare.ticks());
					world.setBlock(snare.pos(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
					world.playSound(null, snare.pos(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 1.0F, 0.6F);
					world.playSound(null, snare.pos(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 1.0F, 0.5F);
					world.sendParticles(ParticleTypes.CRIT, center.x, center.y + 0.3, center.z, 12, 0.3, 0.2, 0.3, 0.1);
					Polnoch.LOGGER.info("Round #{}: a snare at {} caught enemy {}", this.round.id(), snare.pos().toShortString(), brain.kind());
					iterator.remove();
					break;
				}
			}
		}
	}

	/** The round ends: gadgets go. Blocks of snares are reset with the map. */
	public void clear() {
		for (Cloud cloud : this.clouds) {
			cloud.canister.discard();
		}

		for (Decoy decoy : this.decoys) {
			decoy.entity.discard();
		}

		this.clouds.clear();
		this.decoys.clear();
		this.snares.clear();
		this.thrown.clear();
	}

	/** Where the player looks: by the rotation the client sends (the head's own yaw lags behind it on the server). */
	private static Vec3 look(ServerPlayer player) {
		return Vec3.directionFromRotation(player.getXRot(), player.getYRot());
	}

	private static boolean clear(ServerLevel world, Vec3 from, Vec3 to) {
		BlockHitResult hit = world.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
		return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(from) >= from.distanceTo(to) - 0.1;
	}
}
