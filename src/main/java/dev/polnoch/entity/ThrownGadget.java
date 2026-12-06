package dev.polnoch.entity;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.trial.TrialManager;

/**
 * A thrown gadget of a module (stage 5): the smoke canister of «Туман» or the decoy of «Сверчок». It flies like a
 * snowball, bounces off walls and lies where it lands; the round's {@code Modules} then makes the smoke or the chirps
 * and removes it when they are over. Never saved: the round owns it.
 */
public final class ThrownGadget extends ThrowableItemProjectile {
	/** A wall takes this share of the speed. */
	static final double BOUNCE_KEEP = 0.3;

	private boolean landed;
	private int bounces;

	public ThrownGadget(EntityType<? extends ThrownGadget> type, Level level) {
		super(type, level);
	}

	public ThrownGadget(Level level, LivingEntity owner, ItemStack stack) {
		super(PolnochEntities.GADGET, owner, level, stack);
	}

	@Override
	protected Item getDefaultItem() {
		return PolnochItems.SMOKE_CANISTER;
	}

	/** It lies on the floor (its smoke or chirps go on until the round removes it). */
	public boolean landed() {
		return this.landed;
	}

	@Override
	public void tick() {
		if (this.landed) {
			// Lying still: no flight, no gravity, no more hits.
			baseTick();
			return;
		}

		super.tick();
	}

	@Override
	protected void onHitEntity(EntityHitResult hit) {
		// Flies past people and enemies.
	}

	@Override
	protected void onHit(HitResult hit) {
		super.onHit(hit);

		if (this.landed || !(level() instanceof ServerLevel level) || !(hit instanceof BlockHitResult block)) {
			return;
		}

		Direction face = block.getDirection();
		Vec3 at = hit.getLocation().add(face.getStepX() * 0.12, face.getStepY() * 0.05, face.getStepZ() * 0.12);

		if (face.getAxis().isHorizontal() && this.bounces < 2) {
			// Off a wall it drops down along it.
			this.bounces++;
			Vec3 motion = getDeltaMovement();
			setDeltaMovement(face.getAxis() == Direction.Axis.X ? new Vec3(-motion.x * BOUNCE_KEEP, Math.min(0.0, motion.y), motion.z * BOUNCE_KEEP)
					: new Vec3(motion.x * BOUNCE_KEEP, Math.min(0.0, motion.y), -motion.z * BOUNCE_KEEP));
			setPos(at);
			return;
		}

		this.landed = true;
		setNoGravity(true);
		setDeltaMovement(Vec3.ZERO);
		setPos(face == Direction.UP ? at : at.add(0.0, -0.05, 0.0));
		TrialManager.get(level.getServer()).flatMap(manager -> manager.roundIn(level)).ifPresent(round -> {
			round.gear().modules().landed(this);
			round.flush();
		});
	}
}
