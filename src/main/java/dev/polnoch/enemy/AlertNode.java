package dev.polnoch.enemy;

/**
 * Leaf {@code alert} («настороженность») of a behavior tree: stops and looks at the point of interest for
 * {@code suspicion.alert_seconds}; interest of {@code suspicion.investigate} sends it to check, otherwise it goes back to
 * its route.
 */
final class AlertNode {
	/** It looks at least this long before an interest high enough sends it to check. */
	static final int LOOK_FIRST_TICKS = 8;

	private AlertNode() {
	}

	static void tick(EnemyBrain brain, int now) {
		brain.nav.stop();

		if (brain.interest == null) {
			brain.resumePatrol(now);
			return;
		}

		brain.lookAt = brain.interest.point().add(0, 1.2, 0);
		EnemyDefinition.Suspicion suspicion = brain.definition.suspicion();

		if (brain.interest.level() >= suspicion.investigate() && brain.stateTicks >= LOOK_FIRST_TICKS) {
			brain.startInvestigate(now);
		} else if (brain.stateTicks >= Math.round(suspicion.alertSeconds() * 20)) {
			if (brain.interestAt(suspicion.investigate(), now)) {
				brain.startInvestigate(now);
			} else {
				brain.resumePatrol(now);
			}
		}
	}
}
