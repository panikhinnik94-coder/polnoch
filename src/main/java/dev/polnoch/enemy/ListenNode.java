package dev.polnoch.enemy;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Leaf {@code listen} («слушает», stage 7, «Слухач») of a behavior tree: on its patrol it stops wherever it is and
 * listens for {@code seconds}, its hearing {@code multiplier} times sharper — a crouching step it would not hear walking
 * it hears now. A noise worth a look sends it at once (with {@code investigate} that runs: it throws itself at the
 * sound); otherwise it goes on along its route. How often it listens is its guard's business: a {@code cooldown}.
 */
final class ListenNode {
	private ListenNode() {
	}

	/** Whether the leaf ran (the enemy listens). */
	static boolean tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.state == EnemyState.PATROL || brain.state == EnemyState.IDLE) {
			brain.setState(EnemyState.LISTEN, now);
			brain.listenUntil = now + node.listenTicks();
			brain.listenBoost = node.listenMultiplier();
			brain.nav.stop();
			EnemyEntity mob = brain.mob;
			brain.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WARDEN_TENDRIL_CLICKS, SoundSource.HOSTILE, 0.8F, 0.8F);
		}

		if (brain.state != EnemyState.LISTEN) {
			return false;
		}

		EnemyDefinition.Suspicion suspicion = brain.definition.suspicion();

		if (brain.noticesInterest() && brain.interestAt(suspicion.alert(), now)) {
			// It heard something: at it at once.
			if (brain.interest.level() >= PatrolNode.CHECK_AT_ONCE && brain.serves(EnemyState.INVESTIGATE)) {
				brain.startInvestigate(now);
			} else {
				brain.startAlert(now);
			}

			return true;
		}

		brain.nav.stop();
		brain.activity = EnemyActivity.LISTEN;

		if (now >= brain.listenUntil) {
			brain.resumePatrol(now);
		}

		return true;
	}
}
