package dev.polnoch.enemy;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code search} («поиск») of a behavior tree: for {@code memory.search_seconds} walks to the search points within
 * {@code memory.search_radius} of where it lost the trail (on that floor; another enemy's points are left to it), and at
 * each looks around for {@code look_seconds}; without points — random places close by. A new interest of
 * {@code suspicion.investigate} sends it to check; when the time is up it goes back to its route.
 */
final class SearchNode {
	private SearchNode() {
	}

	static void tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.serves(EnemyState.INVESTIGATE) && brain.freshInterest(brain.definition.suspicion().investigate(), now)) {
			brain.startInvestigate(now);
			return;
		}

		if (now >= brain.searchUntil) {
			brain.resumePatrol(now);
			return;
		}

		if (brain.lookTicks > 0) {
			brain.lookTicks--;
			brain.nav.stop();
			brain.activity = EnemyActivity.LOOK_AROUND;
			return;
		}

		if (brain.searchPoint == null) {
			brain.searchPoint = brain.enemies.claimPoint(brain, brain.searchCenter, brain.definition.memory().searchRadius(), brain.visited).orElse(null);

			if (brain.searchPoint == null) {
				brain.searchPoint = randomPointNear(brain, brain.searchCenter);
			}

			if (brain.searchPoint == null) {
				brain.lookTicks = node.lookTicks();
				return;
			}
		}

		brain.nav.moveTo(Vec3.atBottomCenterOf(brain.searchPoint), brain.definition.speeds().search(), 0.8, false, true);
		EnemyNavigator.Status status = brain.nav.status();

		if (status == EnemyNavigator.Status.ARRIVED || status == EnemyNavigator.Status.FAILED) {
			brain.visited.add(brain.searchPoint);
			brain.searchPoint = null;
			brain.lookTicks = status == EnemyNavigator.Status.ARRIVED ? node.lookTicks() : 1;
		}
	}

	/** A random standable block near {@code center}, from the round's seed. */
	private static BlockPos randomPointNear(EnemyBrain brain, Vec3 center) {
		EnemyPaths paths = brain.paths(false);
		double radius = Math.min(6.0, brain.definition.memory().searchRadius());

		for (int attempt = 0; attempt < 6; attempt++) {
			double angle = brain.enemies.random().nextDouble() * Math.PI * 2;
			double distance = 2.0 + brain.enemies.random().nextDouble() * (radius - 2.0);
			BlockPos candidate = BlockPos.containing(center.x + Math.cos(angle) * distance, center.y + 0.1, center.z + Math.sin(angle) * distance);
			BlockPos standable = paths.nearestStandable(candidate, 1);

			if (standable != null && !brain.visited.contains(standable)) {
				return standable;
			}
		}

		return null;
	}
}
