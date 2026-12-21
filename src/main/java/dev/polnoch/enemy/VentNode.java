package dev.polnoch.enemy;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code vent} («пускает пар», stage 16) of the Stoker's behavior tree: on its patrol, once {@code cooldown_seconds}
 * have passed since the last time, it sets out for a shut steam valve near the players (the most of them within
 * {@link #RANGE}, then the nearest valve), walks there and turns it ({@link #TURN_TICKS}): the steam comes out and hides
 * everybody in it — the Stoker goes by his ears then, and they hear the pipes. A noise worth checking on the way sends it
 * to check instead; then back to the patrol. It keeps the state of a breaker ({@link EnemyState#BREAKER}): turning a
 * valve and pulling a breaker are the same work to a body.
 */
final class VentNode {
	/** Turning the wheel takes this long. */
	static final int TURN_TICKS = 24;
	/** A player this near a valve counts for it. */
	static final double RANGE = 14.0;
	/** A valve no player is this near is not worth the walk. */
	static final double FLOOR = 3.0;

	private VentNode() {
	}

	/** Whether the leaf ran (the enemy is about the valve). */
	static boolean tick(EnemyBrain brain, BehaviorNode node, int now) {
		if ((brain.state == EnemyState.PATROL || brain.state == EnemyState.IDLE) && !setOut(brain, node, now)) {
			return false;
		}

		if (brain.state != EnemyState.BREAKER || brain.valve == null) {
			return false;
		}

		if (brain.serves(EnemyState.INVESTIGATE) && brain.freshInterest(brain.definition.suspicion().investigate(), now)) {
			brain.lastBreaker = now;
			brain.valve = null;
			brain.startInvestigate(now);
			return true;
		}

		Enemies.Valve valve = current(brain);

		if (valve == null || valve.open() || brain.breakerStand == null) {
			// Somebody opened it before it came (or shut the line): back to the patrol.
			brain.lastBreaker = now;
			brain.valve = null;
			brain.resumePatrol(now);
			return true;
		}

		if (brain.switchTicks == 0) {
			brain.nav.moveTo(Vec3.atBottomCenterOf(brain.breakerStand), brain.definition.speeds().search(), 0.6, false, true);
			EnemyNavigator.Status status = brain.nav.status();

			if (status == EnemyNavigator.Status.ARRIVED && brain.stateTicks > 1) {
				brain.switchTicks = 1;
				brain.nav.stop();
			} else if (status == EnemyNavigator.Status.FAILED) {
				brain.lastBreaker = now;
				brain.valve = null;
				brain.resumePatrol(now);
			}

			return true;
		}

		brain.activity = EnemyActivity.SWITCH;
		brain.lookAt = Vec3.atCenterOf(valve.pos());

		if (++brain.switchTicks >= TURN_TICKS) {
			brain.enemies.host().openValve(valve.pos(), brain.mob.getId());
			brain.lastBreaker = now;
			brain.valve = null;
			brain.resumePatrol(now);
		}

		return true;
	}

	/** The valve it is going to, as it stands now. */
	private static Enemies.Valve current(EnemyBrain brain) {
		for (Enemies.Valve valve : brain.enemies.host().valves()) {
			if (valve.pos().equals(brain.valve.pos())) {
				return valve;
			}
		}

		return null;
	}

	/** On its patrol: is it time to fill a place with steam? If so, it is on its way. */
	private static boolean setOut(EnemyBrain brain, BehaviorNode node, int now) {
		if (now - brain.lastBreaker < node.cooldownTicks()) {
			return false;
		}

		List<ServerPlayer> players = brain.enemies.host().playersInPlay();
		Enemies.Valve best = null;
		int bestCount = 0;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (Enemies.Valve valve : brain.enemies.host().valves()) {
			if (valve.open()) {
				continue;
			}

			int count = 0;
			Vec3 at = Vec3.atCenterOf(valve.pos());

			for (ServerPlayer player : players) {
				if (brain.enemies.host().exposed(player.getUUID()) && Math.abs(player.getY() - (valve.pos().getY() - 1)) < FLOOR
						&& player.position().distanceTo(at) <= RANGE) {
					count++;
				}
			}

			double distance = brain.mob.position().distanceTo(at);

			if (count > bestCount || count == bestCount && count > 0 && distance < bestDistance) {
				best = valve;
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
		brain.valve = best;
		brain.breaker = null;
		brain.breakerStand = stand;
		brain.switchTicks = 0;
		return true;
	}
}
