package dev.polnoch.enemy;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.Concealment;

/**
 * Leaf {@code ambush} («бросок», stage 7, «Ползун») of a behavior tree: on its patrol along a ceiling or in a duct it
 * waits for a player on their feet to pass below it — at least a block lower, within {@code range} blocks across, in
 * its line of sight. Then it drops straight on them and grabs; one who steps aside in time is chased along the floor.
 * Whether it may drop at all (not in the light) is its guards' business.
 */
final class AmbushNode {
	/** At least this much lower than the crawler, a player is below it. */
	static final double BELOW = 1.0;
	/** A drop that has not reached its player in this long turns into a chase. */
	static final int DROP_TICKS = 40;

	private AmbushNode() {
	}

	/** Whether the leaf ran (the enemy drops on someone). */
	static boolean tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.state == EnemyState.PATROL || brain.state == EnemyState.IDLE || brain.state == EnemyState.INVESTIGATE) {
			ServerPlayer prey = prey(brain, node);

			if (prey == null) {
				return false;
			}

			brain.enemies.detected(brain, prey);
			brain.target = prey.getUUID();
			brain.lastKnown = prey.position();
			brain.lastSeenTick = now;
			brain.lastHeardTick = now;
			brain.interest = null;
			brain.setState(EnemyState.AMBUSH, now);
			brain.mob.setAggressive(true);
			EnemyEntity mob = brain.mob;
			brain.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.SPIDER_AMBIENT, SoundSource.HOSTILE, 1.2F, 0.5F);
		}

		if (brain.state != EnemyState.AMBUSH) {
			return false;
		}

		Optional<ServerPlayer> found = brain.target == null ? Optional.empty() : brain.enemies.host().player(brain.target);

		if (found.isEmpty() || !brain.enemies.host().onFeet(brain.target) || hidden(brain, brain.target)) {
			brain.target = null;
			brain.resumePatrol(now);
			return true;
		}

		ServerPlayer prey = found.get();
		brain.lookAt = prey.getEyePosition();
		Vec3 chest = prey.position().add(0.0, 0.9, 0.0);
		brain.direct3d = chest;

		if (brain.mob.getBoundingBox().inflate(0.4).intersects(prey.getBoundingBox()) && brain.enemies.mayGrab(brain.target)
				&& brain.enemies.grab(brain, prey)) {
			brain.grabsMade++;
			brain.grabCooldown = Math.max(1, (int) Math.round(brain.definition.attacks().grabCooldownSeconds() * 20));
			brain.setState(EnemyState.CHASE, now);
			return true;
		}

		if (brain.stateTicks > DROP_TICKS) {
			// Stepped aside in time: now it is a chase like any other.
			brain.direct3d = null;
			brain.startChase(prey, now);
		}

		return true;
	}

	/** A player on their feet below it, in reach and in sight: the nearest. */
	private static ServerPlayer prey(EnemyBrain brain, BehaviorNode node) {
		Vec3 eye = brain.mob.getEyePosition();
		ServerPlayer best = null;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (ServerPlayer player : brain.enemies.host().playersInPlay()) {
			UUID id = player.getUUID();

			if (!brain.enemies.host().onFeet(id) || brain.enemies.grabbed(id) || hidden(brain, id) || !brain.enemies.mayGrab(id)) {
				continue;
			}

			double across = Math.hypot(player.getX() - brain.mob.getX(), player.getZ() - brain.mob.getZ());

			if (brain.mob.getY() - player.getY() < BELOW || across > node.ambushRange()) {
				continue;
			}

			Optional<Concealment> concealment = brain.enemies.host().concealment(id);

			if (concealment.isEmpty() || !brain.enemies.host().senses().lineOfSight(eye, player, concealment.get())) {
				continue;
			}

			if (across < bestDistance) {
				best = player;
				bestDistance = across;
			}
		}

		return best;
	}

	private static boolean hidden(EnemyBrain brain, UUID player) {
		return brain.enemies.host().concealment(player).map(concealment -> concealment.hiding().hidden()).orElse(false);
	}
}
