package dev.polnoch.enemy;

/**
 * Leaf {@code scatter} («раскидывает книги-шумелки», stage 17) of the Librarian's behavior tree: on her round, once
 * {@code cooldown_seconds} have passed since the last time and she is between two points of it, she stops, takes a book out
 * of her armful and leaves it on the floor beside her way ({@code Enemies.Host.scatter}: the round knows where one may
 * lie). A noise worth checking sends her to check instead; then back to her round.
 */
final class ScatterNode {
	/** The book lies on the floor this long after she stopped (the {@code strike} of the clip), and she goes on after this. */
	static final int DROP_TICKS = 16;
	static final int DONE_TICKS = 32;

	private ScatterNode() {
	}

	/** Whether the leaf ran (she is about a book). */
	static boolean tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.state == EnemyState.PATROL || brain.state == EnemyState.IDLE) {
			if (now - brain.lastScatter < node.cooldownTicks() || brain.route.isEmpty() || brain.pauseTicks > 0 || !brain.mob.onGround()) {
				return false;
			}

			brain.lastScatter = now;
			brain.setState(EnemyState.SCATTER, now);
			brain.nav.stop();
			brain.mob.gesture(EnemyGesture.SCATTER, 0);
		}

		if (brain.state != EnemyState.SCATTER) {
			return false;
		}

		if (brain.serves(EnemyState.INVESTIGATE) && brain.freshInterest(brain.definition.suspicion().investigate(), now)) {
			brain.startInvestigate(now);
			return true;
		}

		brain.nav.stop();
		brain.activity = EnemyActivity.SCATTER;

		if (brain.stateTicks == DROP_TICKS) {
			brain.enemies.host().scatter(brain.mob.blockPosition(), brain.mob.getId());
		}

		if (brain.stateTicks >= DONE_TICKS) {
			brain.resumePatrol(now);
		}

		return true;
	}
}
