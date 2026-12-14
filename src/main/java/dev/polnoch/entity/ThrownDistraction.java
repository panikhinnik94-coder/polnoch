package dev.polnoch.entity;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.gear.ConsumableDefinition;
import dev.polnoch.gear.Kit;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.TrialManager;

/**
 * A thrown bottle or brick («бутылка», «кирпич»): flies like a snowball and makes a noise where it hits
 * ({@code noise_radius.thrown_item}), to lure enemies away; v0.5.1 — it springs an armed bear trap it comes down on
 * ({@code Traps.springAt}). A bottle shatters on the first hit and leaves broken
 * glass on the floor below; a brick knocks against a wall, bounces back and knocks again, and lies on the floor where
 * it stops — it can be picked up and thrown again.
 *
 * <p>A brick that hits an enemy stuns it ({@code stun_seconds} of the consumable). The first such hit cracks the brick:
 * «надколотый кирпич» falls at the enemy's feet and can be picked up and thrown once more; its hit stuns as well and
 * leaves nothing of it (the first playtest of v0.1.0).
 */
public final class ThrownDistraction extends ThrowableItemProjectile {
	/** Bounces of a brick off walls before it drops. */
	static final int MAX_BOUNCES = 2;
	/** A wall takes this share of a brick's speed. */
	static final double BOUNCE_KEEP = 0.35;
	/** How far down from a hit to look for the floor that gets the broken glass. */
	static final int GLASS_FALL = 4;

	private int bounces;
	/** It hit an enemy and stunned it: the brick cracks or crumbles instead of bouncing. */
	private boolean struck;

	public ThrownDistraction(EntityType<? extends ThrownDistraction> type, Level level) {
		super(type, level);
	}

	public ThrownDistraction(Level level, LivingEntity owner, ItemStack stack) {
		super(PolnochEntities.THROWN_ITEM, owner, level, stack);
	}

	@Override
	protected Item getDefaultItem() {
		return PolnochItems.BOTTLE;
	}

	private boolean bottle() {
		return getItem().is(PolnochItems.BOTTLE);
	}

	@Override
	protected void onHitEntity(EntityHitResult hit) {
		super.onHitEntity(hit);

		// Nobody gets hurt: the thing bounces off and makes its noise. An enemy hit by a brick is stunned.
		if (bottle() || !(level() instanceof ServerLevel level) || !(hit.getEntity() instanceof EnemyEntity mob)) {
			return;
		}

		double seconds = Kit.consumable(getItem().getItem()).map(ConsumableDefinition::stunSeconds).orElse(0.0);
		Optional<Round> round = TrialManager.get(level.getServer()).flatMap(manager -> manager.roundIn(level));

		if (seconds > 0 && round.isPresent()) {
			round.get().enemies().brain(mob).ifPresent(brain -> {
				brain.stun(Math.max(1, (int) Math.round(seconds * 20)));
				this.struck = true;
			});
		}
	}

	@Override
	protected void onHit(HitResult hit) {
		super.onHit(hit);

		if (!(level() instanceof ServerLevel level) || isRemoved()) {
			return;
		}

		Direction face = hit instanceof BlockHitResult block ? block.getDirection() : Direction.UP;
		// Just off the surface it hit, so the noise starts in the air in front of it, not inside the block.
		Vec3 at = hit.getLocation().add(face.getStepX() * 0.05, face.getStepY() * 0.05, face.getStepZ() * 0.05);
		noise(level, at);

		if (bottle()) {
			shatter(level, at);
			discard();
			return;
		}

		Sfx.play(level, at, Sfx.BRICK_HIT, SoundSource.NEUTRAL);

		if (this.struck) {
			crack(level, at);
			discard();
			return;
		}

		boolean wall = face.getAxis().isHorizontal() || hit.getType() == HitResult.Type.ENTITY;

		if (wall && this.bounces < MAX_BOUNCES) {
			this.bounces++;
			Vec3 motion = getDeltaMovement();
			Vec3 bounced = switch (face.getAxis()) {
				case X -> new Vec3(-motion.x, motion.y, motion.z);
				case Z -> new Vec3(motion.x, motion.y, -motion.z);
				case Y -> motion.reverse();
			};
			setDeltaMovement(bounced.scale(BOUNCE_KEEP));
			setPos(at);
			return;
		}

		lie(level, at, getItem().copyWithCount(1));
		discard();
	}

	/** The brick (or what is left of it) lies on the floor at {@code at}, to be picked up again. */
	private static void lie(ServerLevel level, Vec3 at, ItemStack stack) {
		ItemEntity brick = new ItemEntity(level, at.x, at.y + 0.1, at.z, stack);
		brick.setDeltaMovement(Vec3.ZERO);

		if (TrialManager.get(level.getServer()).flatMap(manager -> manager.roundIn(level)).isPresent()) {
			// In a round only the round picks consumables up, when the player has a free slot (stage 5).
			brick.setNeverPickUp();
		} else {
			brick.setPickUpDelay(10);
		}

		level.addFreshEntity(brick);
	}

	/** After a hit on an enemy: a whole brick cracks and falls where it hit, a cracked one crumbles. The thrower is told. */
	private void crack(ServerLevel level, Vec3 at) {
		boolean whole = getItem().is(PolnochItems.BRICK);
		level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, PolnochItems.BRICK), at.x, at.y, at.z, whole ? 6 : 16, 0.15, 0.15, 0.15, 0.1);
		Sfx.play(level, at, Sfx.BRICK_BREAK, SoundSource.NEUTRAL);

		if (whole) {
			lie(level, at, new ItemStack(PolnochItems.CRACKED_BRICK));
		}

		if (getOwner() instanceof ServerPlayer thrower) {
			thrower.sendOverlayMessage(Component.translatable(whole ? "message.polnoch.brick.cracked" : "message.polnoch.brick.crumbled"));
		}
	}

	/** The noise of the hit, in the round of the thrower (or of the level, if the thrower is gone). */
	private void noise(ServerLevel level, Vec3 at) {
		Entity owner = getOwner();
		Optional<UUID> source = Optional.ofNullable(owner).map(Entity::getUUID);
		Optional<Round> round = TrialManager.get(level.getServer()).flatMap(manager -> manager.roundIn(level));
		round.ifPresent(found -> {
			found.noise(at, NoiseKind.THROWN, found.balance().noiseRadius().thrownItem(), source);
			// v0.5.1: coming down on an armed bear trap, it springs the jaws (a clang of their own, the thrower's noise).
			found.traps().springAt(at, source);
			found.flush();
		});
	}

	/** The bottle breaks: the sound of glass, shards flying, broken glass on the floor below. */
	private void shatter(ServerLevel level, Vec3 at) {
		Sfx.play(level, at, Sfx.BOTTLE_SMASH, SoundSource.NEUTRAL);
		level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, PolnochItems.BOTTLE), at.x, at.y, at.z, 12, 0.15, 0.15, 0.15, 0.12);
		BlockPos pos = BlockPos.containing(at);

		for (int i = 0; i <= GLASS_FALL; i++) {
			BlockPos below = pos.below(i);
			BlockState state = level.getBlockState(below);
			BlockState floor = level.getBlockState(below.below());

			if (!state.isAir()) {
				if (state.is(PolnochBlocks.BROKEN_GLASS) || !state.canBeReplaced()) {
					return;
				}

				continue;
			}

			if (floor.isFaceSturdy(level, below.below(), Direction.UP)) {
				level.setBlock(below, PolnochBlocks.BROKEN_GLASS.defaultBlockState(), Block.UPDATE_ALL);
				return;
			}
		}
	}
}
