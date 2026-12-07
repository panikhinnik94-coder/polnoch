package dev.polnoch.enemy;

import java.util.List;
import java.util.Optional;

import net.minecraft.world.phys.Vec3;

import dev.polnoch.body.Body;

/**
 * Leaf {@code lost} («потеря цели») of a behavior tree: the target slipped out of sight; the enemy goes to the last place
 * it saw or heard them at {@code speeds.search} and looks around, following the target's fresh blood within
 * {@code blood_range} of that place. After {@code memory.lose_seconds} without seeing or hearing them the target is lost:
 * it checks the hiding spots around (or searches).
 */
final class LostNode {
	private LostNode() {
	}

	static void tick(EnemyBrain brain, BehaviorNode node, int now) {
		int since = now - Math.max(brain.lastSeenTick, brain.lastHeardTick);

		if (since >= Math.round(brain.definition.memory().loseSeconds() * 20)) {
			brain.loseTarget(now);
			return;
		}

		followBlood(brain, node, now);
		brain.nav.moveTo(brain.lastKnown, brain.definition.speeds().search(), 0.8, true, true);

		if (brain.nav.status() == EnemyNavigator.Status.ARRIVED || brain.nav.status() == EnemyNavigator.Status.FAILED) {
			brain.activity = EnemyActivity.LOOK_AROUND;
		}
	}

	/** Fresh blood of the target near where it lost them leads it on (and keeps the hunt going). */
	private static void followBlood(EnemyBrain brain, BehaviorNode node, int now) {
		if (!brain.definition.behavior().followsBlood() || brain.target == null) {
			return;
		}

		Optional<Body> body = brain.enemies.host().body(brain.target);

		if (body.isEmpty()) {
			return;
		}

		List<Vec3> trail = body.get().trail();

		if (trail.isEmpty()) {
			return;
		}

		Vec3 newest = trail.getLast();

		if (!newest.equals(brain.lastBlood) && newest.distanceTo(brain.lastKnown) <= node.bloodRangeOrDefault()) {
			brain.lastBlood = newest;
			brain.lastKnown = newest;
			brain.lastHeardTick = now;
		}
	}
}
