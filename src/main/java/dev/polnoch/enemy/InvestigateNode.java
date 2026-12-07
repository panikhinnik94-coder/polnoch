package dev.polnoch.enemy;

/**
 * Leaf {@code investigate} («проверка») of a behavior tree: goes to the point of interest at {@code speeds.search} (after
 * an alarm shout, running at {@code speeds.chase}); there, or when it cannot get there, it searches around.
 */
final class InvestigateNode {
	/** It turns its head to the point for this long after it set off. */
	static final int TURN_TICKS = 6;
	/** It gives up on a point it does not reach in this long (30 s). */
	static final int GIVE_UP_TICKS = 600;

	private InvestigateNode() {
	}

	static void tick(EnemyBrain brain, int now) {
		if (brain.interest == null) {
			brain.startSearch(brain.mob.position(), now);
			return;
		}

		double speed = brain.hurry ? brain.definition.speeds().chase() : brain.definition.speeds().search();
		brain.nav.moveTo(brain.interest.point(), speed, 1.2, brain.hurry, true);

		if (brain.stateTicks < TURN_TICKS) {
			brain.lookAt = brain.interest.point().add(0, 1.2, 0);
		}

		EnemyNavigator.Status status = brain.nav.status();

		if (brain.stateTicks > 2 && (status == EnemyNavigator.Status.ARRIVED || status == EnemyNavigator.Status.FAILED) || brain.stateTicks > GIVE_UP_TICKS) {
			brain.startSearch(brain.interest.point(), now);
		}
	}
}
