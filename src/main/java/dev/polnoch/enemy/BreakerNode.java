package dev.polnoch.enemy;

import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code breaker} («гасит свет», stage 15) of a host's behavior tree: on its patrol, once {@code cooldown_seconds}
 * have passed since the last time, it sets out for the breaker of a lit floor where the players are (the most of them,
 * then the nearest breaker), walks there and pulls it ({@link #PULL_TICKS}): the floor goes dark, and in the dark it
 * goes to whatever it hears. A noise worth checking on the way sends it to check instead; then back to the patrol.
 */
final class BreakerNode {
	/** Pulling the breaker takes this long. */
	static final int PULL_TICKS = 20;
	/** A player this far above or below a breaker (its floor is a block under it) is on another floor. */
	static final double FLOOR = 2.5;

	private BreakerNode() {
	}

	/** Whether the leaf ran (the enemy is about the breaker). */
	static boolean tick(EnemyBrain brain, BehaviorNode node, int now) {
		if ((brain.state == EnemyState.PATROL || brain.state == EnemyState.IDLE) && !setOut(brain, node, now)) {
			return false;
		}

		if (brain.state != EnemyState.BREAKER) {
			return false;
		}

		if (brain.serves(EnemyState.INVESTIGATE) && brain.freshInterest(brain.definition.suspicion().investigate(), now)) {
			brain.lastBreaker = now;
			brain.startInvestigate(now);
			return true;
		}

		Enemies.Breaker breaker = brain.breaker;

		if (breaker == null || brain.breakerStand == null || !brain.enemies.host().breakers().contains(breaker)) {
			// Somebody threw it (or the light went out) on the way.
			brain.lastBreaker = now;
			brain.resumePatrol(now);
			return true;
		}

		if (brain.switchTicks == 0) {
			brain.nav.moveTo(Vec3.atBottomCenterOf(brain.breakerStand), brain.definition.speeds().search(), 0.5, false, true);
			EnemyNavigator.Status status = brain.nav.status();

			if (status == EnemyNavigator.Status.ARRIVED && brain.stateTicks > 1) {
				brain.switchTicks = 1;
				brain.nav.stop();
			} else if (status == EnemyNavigator.Status.FAILED) {
				brain.lastBreaker = now;
				brain.resumePatrol(now);
			}

			return true;
		}

		brain.activity = EnemyActivity.SWITCH;
		brain.lookAt = Vec3.atCenterOf(breaker.pos());

		if (++brain.switchTicks >= PULL_TICKS) {
			brain.enemies.host().pullBreaker(breaker.section(), brain.mob.getId());
			brain.lastBreaker = now;
			brain.resumePatrol(now);
		}

		return true;
	}

	/** On its patrol: is it time to put a floor in the dark? If so, it is on its way. */
	private static boolean setOut(EnemyBrain brain, BehaviorNode node, int now) {
		if (now - brain.lastBreaker < node.cooldownTicks()) {
			return false;
		}

		List<ServerPlayer> players = brain.enemies.host().playersInPlay();
		Enemies.Breaker best = null;
		int bestCount = 0;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (Enemies.Breaker breaker : brain.enemies.host().breakers()) {
			if (!breaker.lit()) {
				continue;
			}

			int count = 0;

			for (ServerPlayer player : players) {
				UUID id = player.getUUID();

				if (brain.enemies.host().exposed(id) && Math.abs(player.getY() - (breaker.pos().getY() - 1)) < FLOOR) {
					count++;
				}
			}

			double distance = brain.mob.position().distanceTo(Vec3.atCenterOf(breaker.pos()));

			if (count > bestCount || count == bestCount && count > 0 && distance < bestDistance) {
				best = breaker;
				bestCount = count;
				bestDistance = distance;
			}
		}

		if (best == null) {
			return false;
		}

		BlockPos stand = brain.paths(false).nearestStandable(best.pos().relative(best.facing()).below(), 2);

		if (stand == null) {
			brain.lastBreaker = now;
			return false;
		}

		brain.setState(EnemyState.BREAKER, now);
		brain.breaker = best;
		brain.breakerStand = stand;
		brain.switchTicks = 0;
		return true;
	}
}
