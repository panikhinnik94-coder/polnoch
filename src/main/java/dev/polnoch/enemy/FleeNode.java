package dev.polnoch.enemy;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code flee} («бежит от света», stage 7, «Ползун») of a behavior tree: the light found it (its guard, the
 * condition {@code lit}, says when). It lets go of whoever it holds, forgets whom it hunted and runs for the darkest
 * point of its route — the duct it lives in — for at most {@code seconds}; there it goes back to its patrol.
 */
final class FleeNode {
	private FleeNode() {
	}

	/** Whether the leaf ran (the enemy flees). */
	static boolean tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.state != EnemyState.FLEE) {
			start(brain, node, now);
		}

		if (brain.fleeTo == null || now >= brain.fleeUntil) {
			brain.resumePatrol(now);
			return true;
		}

		brain.nav.moveTo(brain.fleeTo, brain.definition.speeds().chase(), 0.6, true, true);
		EnemyNavigator.Status status = brain.nav.status();

		if (brain.stateTicks > 2 && (status == EnemyNavigator.Status.ARRIVED || status == EnemyNavigator.Status.FAILED)) {
			brain.resumePatrol(now);
		}

		return true;
	}

	private static void start(EnemyBrain brain, BehaviorNode node, int now) {
		brain.enemies.letGo(brain);
		brain.setState(EnemyState.FLEE, now);
		brain.target = null;
		brain.interest = null;
		brain.mob.setAggressive(false);
		brain.fleeTo = darkest(brain);
		brain.fleeUntil = now + node.fleeTicks();
		EnemyEntity mob = brain.mob;
		brain.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.SPIDER_AMBIENT, SoundSource.HOSTILE, 1.0F, 0.6F);
	}

	/** The point of its route with the least light, the farther the better among equals; null without a route. */
	private static Vec3 darkest(EnemyBrain brain) {
		List<BlockPos> route = brain.route;
		Vec3 here = brain.mob.position();
		Vec3 best = null;
		double bestScore = Double.POSITIVE_INFINITY;

		for (BlockPos point : route) {
			double score = brain.enemies.host().light().at(point) * 100.0 - Vec3.atCenterOf(point).distanceTo(here);

			if (score < bestScore) {
				bestScore = score;
				best = Vec3.atBottomCenterOf(point);
			}
		}

		return best;
	}
}
