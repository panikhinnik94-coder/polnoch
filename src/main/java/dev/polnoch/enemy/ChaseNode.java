package dev.polnoch.enemy;

import java.util.Optional;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.Concealment;

/**
 * Leaf {@code chase} («погоня») of a behavior tree: runs at {@code speeds.chase} where the target will be when it gets
 * there (a lead of at most {@code lead_seconds} of their motion and {@code lead_blocks}); closer than
 * {@code direct_range} it steps at them directly. In reach ({@code attacks.reach}) it swings: the first touch is a grab
 * (when its tree has {@code grab} and the pause allows it), then hits; a missed swing waits {@code miss_pause_seconds}.
 * Out of sight and unheard for {@code memory.chase_seconds}, the chase becomes the hunt for the last place (lost target).
 */
final class ChaseNode {
	private ChaseNode() {
	}

	static void tick(EnemyBrain brain, BehaviorNode node, int now) {
		Optional<ServerPlayer> found = brain.target == null ? Optional.empty() : brain.enemies.host().player(brain.target);

		if (found.isEmpty() || found.get().level() != brain.level() || !brain.enemies.host().onFeet(brain.target)) {
			// Down, out, gone: it looks around where it last had them.
			brain.target = null;
			brain.mob.setAggressive(false);
			brain.startSearch(brain.lastKnown != null ? brain.lastKnown : brain.mob.position(), (int) Math.round(brain.definition.memory().searchSeconds() * 10),
					now);
			return;
		}

		ServerPlayer player = found.get();
		EnemyBrain.Awareness a = brain.awareness.get(brain.target);
		boolean seen = a != null && a.seenNow;
		Concealment concealment = brain.enemies.host().concealment(brain.target).orElse(null);

		if (concealment != null && concealment.hiding().hidden() && concealment.spot() != null && seen && brain.searchesHidingSpots()) {
			// It sees them in their hiding spot (through the louvres, close): it goes to pull them out.
			brain.hiddenTargetGaveItselfAway(concealment, now);
			return;
		}

		if (seen) {
			brain.lastKnown = player.position();
			brain.lastVelocity = a.velocity;
			brain.lastSeenTick = now;
		} else if (now - Math.max(brain.lastSeenTick, brain.lastHeardTick) > Math.round(brain.definition.memory().chaseSeconds() * 20)) {
			// Where they were going: a little past the last place.
			Vec3 ahead = brain.lastVelocity.scale(Math.min(node.leadTicks(), 40));
			brain.lastKnown = brain.lastKnown.add(EnemyBrain.clampLength(ahead, 3.0));
			brain.startLost(now);
			return;
		}

		EnemyDefinition.Attacks attacks = brain.definition.attacks();
		double gap = gap(brain, player);

		if (brain.windup > 0) {
			brain.windup--;
			brain.activity = EnemyActivity.WINDUP;
			brain.lookAt = player.getEyePosition();

			if (brain.windup == 0) {
				land(brain, node, player, seen, attacks);
			}
		} else if (seen && brain.attackCooldown == 0 && gap <= attacks.reach() && !brain.enemies.grabbed(brain.target)
				&& brain.enemies.mayAttack(brain, brain.target)) {
			EnemyEntity mob = brain.mob;
			brain.windup = Math.max(1, (int) Math.round(attacks.windupSeconds() * 20));
			brain.windupGrab = brain.grabs() && brain.grabCooldown == 0 && brain.enemies.mayGrab(brain.target);
			brain.enemies.swingStarted(brain, brain.target, brain.windup);
			mob.swingForAttack(InteractionHand.MAIN_HAND);
			// Stage 8: the swing of its animation, stretched to the windup so it lands with the hit.
			mob.gesture(EnemyGesture.ATTACK, brain.windup);
			brain.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.CREAKING_ATTACK, SoundSource.HOSTILE, 1.0F, 0.8F);
			brain.activity = EnemyActivity.WINDUP;
		}

		if (seen) {
			brain.lookAt = player.getEyePosition();
		}

		double speed = brain.definition.speeds().chase();

		if (seen && brain.mob.position().distanceTo(player.position()) <= node.directRangeOrDefault()) {
			brain.direct = player.position();
			brain.aim = brain.direct;
		} else {
			brain.aim = seen ? lead(brain, node, player, a) : brain.lastKnown;
			brain.nav.moveTo(brain.aim, speed, 0.6, true, true);
		}
	}

	/** Where a running target will be when the enemy gets there. */
	private static Vec3 lead(EnemyBrain brain, BehaviorNode node, ServerPlayer player, EnemyBrain.Awareness a) {
		double distance = brain.mob.position().distanceTo(player.position());
		double ticks = Math.min(node.leadTicks(), distance / Math.max(0.01, brain.definition.speeds().chase() / 20.0));
		return player.position().add(EnemyBrain.clampLength(a.velocity.multiply(1, 0, 1).scale(ticks), node.leadBlocksOrDefault()));
	}

	/** Distance from the enemy to the player's body (not to their feet). */
	private static double gap(EnemyBrain brain, ServerPlayer player) {
		EnemyEntity mob = brain.mob;
		Vec3 centre = mob.position().add(0, mob.getBbHeight() / 2, 0);
		Vec3 nearest = new Vec3(Math.clamp(centre.x, player.getBoundingBox().minX, player.getBoundingBox().maxX),
				Math.clamp(centre.y, player.getBoundingBox().minY, player.getBoundingBox().maxY),
				Math.clamp(centre.z, player.getBoundingBox().minZ, player.getBoundingBox().maxZ));
		return Math.max(0.0, centre.distanceTo(nearest) - mob.getBbWidth() / 2);
	}

	/** The swing lands, if the target is still in reach: a grab (when it is ready) or a hit. */
	private static void land(EnemyBrain brain, BehaviorNode node, ServerPlayer player, boolean seen, EnemyDefinition.Attacks attacks) {
		if (!seen || gap(brain, player) > attacks.reach() + 0.6 || brain.enemies.grabbed(player.getUUID()) || !brain.enemies.mayAttack(brain, player.getUUID())) {
			brain.attackCooldown = node.missPauseTicks();
			return;
		}

		if (brain.windupGrab && brain.enemies.grab(brain, player)) {
			brain.grabCooldown = Math.max(1, (int) Math.round(attacks.grabCooldownSeconds() * 20));
			brain.grabsMade++;
			return;
		}

		brain.hits++;
		brain.attackCooldown = Math.max(1, (int) Math.round(attacks.hitCooldownSeconds() * 20));
		brain.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.HOSTILE, 1.0F, 0.7F);
		brain.enemies.hitLanded(brain, player);
		brain.enemies.host().hurt(player, attacks.hitDamagePercent());
	}
}
