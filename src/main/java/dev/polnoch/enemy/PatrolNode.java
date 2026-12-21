package dev.polnoch.enemy;

import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code patrol} («патруль») of a behavior tree: walks the route at {@code speeds.patrol}, stands at each point for
 * {@code patrol_pause_seconds} looking around; without a route it stands at its post. A glimpse or a noise of interest
 * {@code suspicion.alert} stops it (alert), from 0.75 it goes to check at once. Stage 17: the Librarian goes hers at the
 * pace of the silence ({@link EnemyBrain#pace}).
 */
final class PatrolNode {
	/** Interest this sure skips the alert and sends it to check at once. */
	static final double CHECK_AT_ONCE = 0.75;

	private PatrolNode() {
	}

	static void tick(EnemyBrain brain, int now) {
		EnemyDefinition.Suspicion suspicion = brain.definition.suspicion();

		if (brain.noticesInterest() && brain.interestAt(suspicion.alert(), now)) {
			if (brain.interest.level() >= CHECK_AT_ONCE && brain.serves(EnemyState.INVESTIGATE)) {
				brain.startInvestigate(now);
			} else {
				brain.startAlert(now);
			}

			return;
		}

		if (brain.route.isEmpty()) {
			// A post, not a route: it stands and looks the way it faces.
			brain.nav.stop();
			return;
		}

		if (brain.pauseTicks > 0) {
			brain.pauseTicks--;
			brain.nav.stop();
			brain.activity = EnemyActivity.LOOK_AROUND;

			if (brain.pauseTicks == 0) {
				brain.routeIndex = (brain.routeIndex + 1) % brain.route.size();
			}

			return;
		}

		brain.routeIndex = Math.floorMod(brain.routeIndex, brain.route.size());
		brain.nav.moveTo(Vec3.atBottomCenterOf(brain.route.get(brain.routeIndex)), brain.definition.speeds().patrol() * brain.pace(), 0.7, false, true);

		if (brain.nav.status() == EnemyNavigator.Status.ARRIVED || brain.nav.status() == EnemyNavigator.Status.FAILED) {
			brain.pauseTicks = Math.max(1, (int) Math.round(brain.definition.patrolPauseSeconds() * 20));
		}
	}
}
